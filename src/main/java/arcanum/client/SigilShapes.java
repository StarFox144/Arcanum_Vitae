package arcanum.client;

import arcanum.core.SigilArt.Element;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Из чего сложены эффекты печатей (п. 4.131): рисунок на земле по рельефу ({@link Decal}), мультик лицом к камере
 * ({@link Flip}), рисунок в своей плоскости ({@link Plate}), текущая лента ({@link Flow}), гранёный кристалл
 * ({@link Crystal}), купол ({@link Dome}), серп ветра ({@link Cutter}) и осколки ({@link Bit}). Каждая фигура — одна
 * частица; время — такты с дробной частью, поэтому движение гладкое.
 */
final class SigilShapes {
    private SigilShapes() {}

    /** Величина от возраста t (такты) и остатка жизни left. */
    @FunctionalInterface
    interface Fn {
        float at(float t, float left);
    }

    /** Место в мире в момент t. */
    @FunctionalInterface
    interface Place {
        Vec3 at(float t);
    }

    static Place fixed(Vec3 at) {
        return t -> at;
    }

    /** За существом: дробная часть t — доля такта, по ней положение и сглаживается. */
    static Place on(Entity e, double up) {
        return t -> e.getPosition(Mth.frac(t)).add(0, up, 0);
    }

    static float easeOut(float x) {
        float k = 1f - Mth.clamp(x, 0f, 1f);
        return 1f - k * k * k;
    }

    /** Появление с лёгким перелётом: 0 → 1.12 → 1. */
    static float spring(float x) {
        float k = Mth.clamp(x, 0f, 1f);
        return easeOut(k) + 0.14f * Mth.sin(k * Mth.PI);
    }

    /** Проявиться за in тактов и растаять за последние out. */
    static Fn fade(float in, float out, float peak) {
        return (t, left) -> peak * Math.min(1f, Math.min(in <= 0 ? 1f : t / in, left / out));
    }

    /** Кадры один раз за всю жизнь. */
    static Fn once(int frames) {
        return (t, left) -> Math.min(frames - 1, (int) (t / Math.max(1f, t + left) * frames));
    }

    /** Кадры по кругу, каждый — every тактов. */
    static Fn loop(int frames, float every) {
        return (t, left) -> (int) (t / every) % frames;
    }

    /** Фигура, которую можно продлить, пока печать держат. */
    abstract static class Shape extends StrikeFx.Drawn {
        IntConsumer each;
        java.util.function.BooleanSupplier whileTrue;
        Runnable atEnd;
        float reach = 2f;
        Place place;

        Shape(ClientLevel level, Place place, int life) {
            super(level, place.at(0), life);
            this.place = place;
        }

        float left(float t) {
            return Math.max(0f, lifetime - t);
        }

        /** Мир сменился — частицы стёрты молча, фигура только числится живой. */
        boolean in(ClientLevel now) {
            return isAlive() && level == now;
        }

        void keep(int ticks) {
            lifetime = Math.max(lifetime, age + ticks);
        }

        /** Погаснуть за ticks тактов, не дожидаясь срока. */
        void end(int ticks) {
            lifetime = Math.min(lifetime, age + ticks);
        }

        void box() {
            setBoundingBox(new AABB(x, y, z, x, y, z).inflate(reach));
        }

        @Override
        public void tick() {
            super.tick();
            if (!isAlive()) {
                if (atEnd != null) atEnd.run();
                return;
            }
            if (whileTrue != null && !whileTrue.getAsBoolean()) {
                whileTrue = null;
                end(4);
            }
            Vec3 p = place.at(age);
            x = p.x;
            y = p.y;
            z = p.z;
            box();
            if (each != null) each.accept(age);
        }
    }

    static void vertex(VertexConsumer buf, Vec3 p, float u, float v, float r, float g, float b, float a) {
        buf.addVertex((float) p.x, (float) p.y, (float) p.z).setUv(u, v).setColor(r, g, b, a).setLight(0xF000F0);
    }

    /** Четырёхугольник с серединой c (от камеры): право — right, верх — up; виден с обеих сторон. */
    static void quad(VertexConsumer buf, Vec3 c, Vec3 right, Vec3 up, TextureAtlasSprite s, float alpha) {
        Vec3[] q = {c.subtract(right).subtract(up), c.add(right).subtract(up), c.add(right).add(up), c.subtract(right).add(up)};
        float[] u = {s.getU0(), s.getU1(), s.getU1(), s.getU0()}, v = {s.getV1(), s.getV1(), s.getV0(), s.getV0()};
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < 4; i++) {
            int k = pass == 0 ? i : 3 - i;
            vertex(buf, q[k], u[k], v[k], 1f, 1f, 1f, alpha);
        }
    }

    /** Крупное вплотную к глазам тает: виден весь, пока полуразмер меньше 0.45 расстояния, пропадает к 1.05. */
    static float near(double half, double distance) {
        return (float) Mth.clamp(1 - (half / Math.max(1e-3, distance) - 0.45) / 0.6, 0, 1);
    }

    // ---------- мультик ----------

    /** Мультик лицом к камере; upright — стоит вертикально; bottom — растёт от места вверх. */
    static final class Flip extends Shape {
        private final String name;
        private final Fn frame, size, alpha;
        private final float aspect;
        boolean upright, bottom;
        float turn;

        /** size — полуширина; aspect — высота к ширине. */
        Flip(ClientLevel level, Place place, int life, String name, float aspect, Fn frame, Fn size, Fn alpha) {
            super(level, place, life);
            this.name = name;
            this.aspect = aspect;
            this.frame = frame;
            this.size = size;
            this.alpha = alpha;
            reach = 1.5f * aspect * Math.max(size.at(life * 0.5f, life * 0.5f), size.at(life, 0)) + 0.3f;
            box();
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, left = left(t), half = size.at(t, left);
            Vec3 c = place.at(t).subtract(camera.getPosition());
            float a = alpha.at(t, left) * near(half, c.length());
            if (a < 0.02f || half < 0.01f) return;
            Vec3 look = new Vec3(camera.getLookVector()), up, right;
            if (upright) {
                Vec3 to = new Vec3(c.x, 0, c.z);
                up = new Vec3(0, 1, 0);
                right = to.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : to.normalize().cross(up);
            } else {
                up = new Vec3(camera.getUpVector());
                right = look.cross(up);
            }
            if (turn != 0f) {
                double s = Math.sin(turn), k = Math.cos(turn);
                Vec3 r2 = right.scale(k).add(up.scale(s));
                up = up.scale(k).subtract(right.scale(s));
                right = r2;
            }
            if (bottom) c = c.add(up.scale(half * aspect));
            quad(buf, c, right.scale(half), up.scale(half * aspect), StrikeFx.sprite("sigil/" + name + "_" + (int) frame.at(t, left)), Math.min(1f, a));
        }
    }

    // ---------- рисунок в плоскости ----------

    /** Рисунок в плоскости с нормалью n: метка на стене, вихрь, летящее кольцо ветра. */
    static final class Plate extends Shape {
        private final String name;
        private final Vec3[] basis;
        private final Fn frame, size, alpha, spin;
        private Map<BlockPos, Boolean> wall;

        Plate(ClientLevel level, Place place, Vec3 n, int life, String name, Fn frame, Fn size, Fn alpha, Fn spin) {
            super(level, place, life);
            this.name = name;
            this.basis = SpellFx.basis(n.normalize());
            this.frame = frame;
            this.size = size;
            this.alpha = alpha;
            this.spin = spin;
            reach = 1.5f * Math.max(size.at(life * 0.5f, life * 0.5f), size.at(life, 0)) + 0.3f;
            box();
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, left = left(t), half = size.at(t, left);
            Vec3 c = place.at(t).subtract(camera.getPosition());
            float a = alpha.at(t, left) * (float) Mth.clamp((c.length() - 0.5) / 0.9, 0, 1);
            if (a < 0.02f || half < 0.01f) return;
            if (wall != null) {
                patches(buf, place.at(t), camera.getPosition(), half, Math.min(1f, a), StrikeFx.sprite("sigil/" + name + "_" + (int) frame.at(t, left)));
                return;
            }
            double w = spin.at(t, left), s = Math.sin(w) * half, k = Math.cos(w) * half;
            Vec3 right = basis[0].scale(k).add(basis[1].scale(s)), up = basis[1].scale(k).subtract(basis[0].scale(s));
            quad(buf, c, right, up, StrikeFx.sprite("sigil/" + name + "_" + (int) frame.at(t, left)), Math.min(1f, a));
        }

        /** Рисунок на стене: только там, где за ним есть блок, — за край стены не свисает. */
        Plate onWall() {
            wall = new HashMap<>();
            return this;
        }

        private void patches(VertexConsumer buf, Vec3 at, Vec3 cam, float half, float a, TextureAtlasSprite s) {
            Vec3 right = basis[0], up = basis[1], n = right.cross(up);
            double cu = at.dot(right), cv = at.dot(up), cn = at.dot(n);
            // сторона, с которой стена: за рисунком твёрдо, перед ним — нет
            double back = solid(at.subtract(n.scale(0.3))) ? -0.3 : 0.3;
            for (int i = Mth.floor(cu - half); i <= Mth.floor(cu + half); i++) for (int j = Mth.floor(cv - half); j <= Mth.floor(cv + half); j++) {
                Vec3 cell = right.scale(i + 0.5).add(up.scale(j + 0.5)).add(n.scale(cn));
                if (!solid(cell.add(n.scale(back))) || solid(cell.subtract(n.scale(back)))) continue;
                double u0 = Math.max(i, cu - half), u1 = Math.min(i + 1, cu + half), v0 = Math.max(j, cv - half), v1 = Math.min(j + 1, cv + half);
                if (u1 - u0 < 1e-3 || v1 - v0 < 1e-3) continue;
                double[][] q = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}, {u0, v1}, {u1, v1}, {u1, v0}, {u0, v0}};
                for (double[] p : q) {
                    Vec3 w = right.scale(p[0]).add(up.scale(p[1])).add(n.scale(cn)).subtract(cam);
                    float fu = (float) ((p[0] - cu) / half * 0.5 + 0.5), fv = (float) (0.5 - (p[1] - cv) / half * 0.5);
                    vertex(buf, w, s.getU0() + (s.getU1() - s.getU0()) * fu, s.getV0() + (s.getV1() - s.getV0()) * fv, 1f, 1f, 1f, a);
                }
            }
        }

        private boolean solid(Vec3 p) {
            return wall.computeIfAbsent(BlockPos.containing(p), b -> !level.getBlockState(b).getCollisionShape(level, b).isEmpty());
        }
    }

    // ---------- рисунок на земле ----------

    /** Верх поверхности в столбце x, z около высоты y0 (на 1.3 выше … на 3.3 ниже); NaN — стена или обрыв. */
    static float surface(ClientLevel level, int x, int z, double y0) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int top = Mth.floor(y0 + 1.3);
        for (int y = top; y >= Mth.floor(y0 - 3.3); y--) {
            var state = level.getBlockState(p.set(x, y, z));
            var shape = state.getCollisionShape(level, p);
            if (!shape.isEmpty()) {
                double h = y + shape.max(Direction.Axis.Y);
                return y == top && h > y0 + 1.3 ? Float.NaN : (float) h;
            }
            var fluid = state.getFluidState();
            if (!fluid.isEmpty()) return y + fluid.getHeight(level, p);
        }
        return Float.NaN;
    }

    /**
     * Рисунок на земле: ложится по верху каждого блока, у стен и обрывов обрезан. spin — вращается (тогда ложится мягкой
     * тканью поверх рельефа). radius может расти: место проверено на весь reach.
     */
    static final class Decal extends Shape {
        private final String name;
        private final Fn frame, radius, alpha, spin;
        private final double max;
        private final int turn;
        private final Map<Long, Float> heights = new HashMap<>();
        private Vec3 mapped;

        Decal(ClientLevel level, Place place, double max, int life, String name, Fn frame, Fn radius, Fn alpha, Fn spin) {
            super(level, place, life);
            this.name = name;
            this.max = max;
            this.frame = frame;
            this.radius = radius;
            this.alpha = alpha;
            this.spin = spin;
            turn = random.nextInt(4);
            reach = (float) max + 1f;
            box();
            map(place.at(0));
        }

        private void map(Vec3 c) {
            heights.clear();
            mapped = c;
            int r = Mth.ceil(max) + 1, cx = Mth.floor(c.x), cz = Mth.floor(c.z);
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > (r + 1) * (r + 1)) continue;
                float h = surface(level, cx + dx, cz + dz, c.y);
                if (!Float.isNaN(h)) heights.put(BlockPos.asLong(cx + dx, 0, cz + dz), h);
            }
        }

        @Override
        public void tick() {
            super.tick();
            if (isAlive() && mapped.distanceToSqr(x, y, z) > 0.04) map(new Vec3(x, y, z));
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, left = left(t), r = Math.min((float) max, radius.at(t, left)), a = Math.min(1f, alpha.at(t, left));
            if (r < 0.05f || a < 0.02f) return;
            Vec3 c = place.at(t), cam = camera.getPosition();
            TextureAtlasSprite s = StrikeFx.sprite("sigil/mark_" + name + "_" + (int) frame.at(t, left));
            float lift = 0.02f + (float) c.distanceTo(cam) * 0.0016f;
            if (spin != null) {
                drape(buf, c, cam, s, r, a, spin.at(t, left), lift);
                return;
            }
            float u0 = s.getU0(), du = s.getU1() - u0, v0 = s.getV0(), dv = s.getV1() - v0;
            for (var e : heights.entrySet()) {
                int bx = BlockPos.getX(e.getKey()), bz = BlockPos.getZ(e.getKey());
                double x0 = Math.max(bx, c.x - r), x1 = Math.min(bx + 1, c.x + r), z0 = Math.max(bz, c.z - r), z1 = Math.min(bz + 1, c.z + r);
                if (x1 - x0 < 1e-3 || z1 - z0 < 1e-3) continue;
                double[][] q = {{x0, z0}, {x0, z1}, {x1, z1}, {x1, z0}};
                double h = e.getValue() + lift - cam.y;
                for (double[] p : q) {
                    double fu = (p[0] - c.x) / r * 0.5, fv = (p[1] - c.z) / r * 0.5, w;
                    for (int i = 0; i < turn; i++) {
                        w = fu;
                        fu = -fv;
                        fv = w;
                    }
                    buf.addVertex((float) (p[0] - cam.x), (float) h, (float) (p[1] - cam.z)).setUv(u0 + du * (float) (fu + 0.5), v0 + dv * (float) (fv + 0.5))
                            .setColor(1f, 1f, 1f, a).setLight(0xF000F0);
                }
            }
        }

        private void drape(VertexConsumer buf, Vec3 c, Vec3 cam, TextureAtlasSprite s, float r, float a, float w, float lift) {
            int n = Mth.clamp((int) (r * 4), 4, 18);
            double sin = Math.sin(w) * r, cos = Math.cos(w) * r;
            Vec3[] grid = new Vec3[(n + 1) * (n + 1)];
            for (int i = 0; i <= n; i++) for (int j = 0; j <= n; j++) {
                double p = 2.0 * i / n - 1, q = 2.0 * j / n - 1;
                double wx = c.x + p * cos - q * sin, wz = c.z + p * sin + q * cos;
                Float h = heights.get(BlockPos.asLong(Mth.floor(wx), 0, Mth.floor(wz)));
                grid[i * (n + 1) + j] = h == null ? null : new Vec3(wx - cam.x, h + lift - cam.y, wz - cam.z);
            }
            float u0 = s.getU0(), du = (s.getU1() - u0) / n, v0 = s.getV0(), dv = (s.getV1() - v0) / n;
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
                Vec3 p = grid[i * (n + 1) + j], q = grid[i * (n + 1) + j + 1], o = grid[(i + 1) * (n + 1) + j + 1], m = grid[(i + 1) * (n + 1) + j];
                if (p == null || q == null || o == null || m == null) continue;
                float ua = u0 + du * i, ub = ua + du, va = v0 + dv * j, vb = va + dv;
                vertex(buf, p, ua, va, 1f, 1f, 1f, a);
                vertex(buf, q, ua, vb, 1f, 1f, 1f, a);
                vertex(buf, o, ub, vb, 1f, 1f, 1f, a);
                vertex(buf, m, ub, va, 1f, 1f, 1f, a);
            }
        }
    }

    // ---------- течение ----------

    /** Точка течения: u — доля пути (0 — начало, 1 — конец), t — возраст. */
    @FunctionalInterface
    interface Path {
        Vec3 at(double u, float t);
    }

    /**
     * Лента с бегущим рисунком стихии вдоль пути: видна между tail и head (доли пути), к концам сходит на нет. glow — тот
     * же путь мягким аддитивным светом под рисунком.
     */
    static final class Flow extends Shape {
        private final Element el;
        private final Path path;
        private final Fn head, tail, alpha;
        private final float half, speed, repeat;
        private final int n;
        private final boolean glow;
        /** Свой рисунок вместо потока стихии (золотой шнур Узлов судьбы). */
        String art;

        /** repeat — сколько раз рисунок уложен на весь путь; speed — повторов за такт (к концу пути). */
        Flow(ClientLevel level, Place box, float reach, int life, Element el, Path path, int n, float half, float repeat, float speed,
             Fn head, Fn tail, Fn alpha, boolean glow) {
            super(level, box, life);
            this.el = el;
            this.path = path;
            this.n = n;
            this.half = half;
            this.repeat = repeat;
            this.speed = speed;
            this.head = head;
            this.tail = tail;
            this.alpha = alpha;
            this.glow = glow;
            this.reach = reach;
            if (glow) tint(el.color);
            box();
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, left = left(t), a = Math.min(1f, alpha.at(t, left));
            double h = Mth.clamp(head.at(t, left), 0f, 1f), q = Mth.clamp(tail.at(t, left), 0f, 1f);
            if (h - q < 0.01 || a < 0.02f) return;
            int m = Math.max(3, (int) Math.ceil(n * (h - q)));
            Vec3 cam = camera.getPosition();
            Vec3[] p = new Vec3[m + 1], w = new Vec3[m + 1];
            for (int i = 0; i <= m; i++) p[i] = path.at(Mth.lerp((double) i / m, q, h), t).subtract(cam);
            for (int i = 0; i <= m; i++) {
                Vec3 tan = p[Math.min(m, i + 1)].subtract(p[Math.max(0, i - 1)]), s = tan.cross(p[i]);
                double taper = Math.pow(Math.max(0, Math.sin(Math.PI * Mth.clamp((double) i / m, 0.02, 0.98))), 0.55);
                w[i] = s.lengthSqr() < 1e-9 ? Vec3.ZERO : s.normalize().scale(half * taper * (glow ? 2.1 : 1));
                if (i > 0 && w[i].dot(w[i - 1]) < 0 && tan.dot(p[Math.max(0, i - 1)]) != 0) w[i] = w[i].scale(-1);
            }
            TextureAtlasSprite s = StrikeFx.sprite(glow ? StrikeFx.HALO : art != null ? art : "sigil/flow_" + el.id() + "_" + (int) (t / 3) % 2);
            float u0 = s.getU0(), du = s.getU1() - u0, v0 = s.getV0(), v1 = s.getV1();
            for (int i = 0; i < m; i++) {
                float fa = a * (float) Mth.clamp((p[i].add(p[i + 1]).scale(0.5).length() - 0.45) / 0.9, 0, 1);
                if (fa < 0.02f) continue;
                if (glow) {
                    StrikeFx.glow(buf, s, p[i], p[i + 1], w[i], w[i + 1], (double) i / m, (i + 1.0) / m, rCol, gCol, bCol, 0.3f * fa);
                    continue;
                }
                double ua = Mth.lerp((double) i / m, q, h) * repeat - t * speed, ub = Mth.lerp((i + 1.0) / m, q, h) * repeat - t * speed;
                double fl = Math.floor(ua + 1e-6);
                if (ub - fl > 1 + 1e-6) { // кусок через стык рисунка — двумя частями
                    double k = (fl + 1 - ua) / (ub - ua);
                    Vec3 mp = p[i].lerp(p[i + 1], k), mw = w[i].lerp(w[i + 1], k);
                    strip(buf, p[i], w[i], mp, mw, u0 + du * (float) (ua - fl), u0 + du, v0, v1, fa);
                    strip(buf, mp, mw, p[i + 1], w[i + 1], u0, u0 + du * (float) Math.min(1, ub - fl - 1), v0, v1, fa);
                } else strip(buf, p[i], w[i], p[i + 1], w[i + 1], u0 + du * (float) Math.max(0, ua - fl), u0 + du * (float) Math.min(1, ub - fl), v0, v1, fa);
            }
        }

        private static void strip(VertexConsumer buf, Vec3 a, Vec3 wa, Vec3 b, Vec3 wb, float ua, float ub, float v0, float v1, float al) {
            FxParticles.strip(buf, a.add(wa), a.subtract(wa), b.subtract(wb), b.add(wb), ua, ub, v0, v1, 1f, 1f, 1f, al);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return glow ? FxParticles.ADDITIVE : ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    // ---------- кристалл ----------

    /** Гранёный кристалл: растёт с перелётом, стоит и в конце разлетается осколками. spear — заострён с обоих концов, летит. */
    static final class Crystal extends Shape {
        private final Element el;
        private final Vec3 axis;
        private final Vec3[] b;
        private final float len, rad, wait;
        private final double phase;
        boolean spear, shatter = true;

        Crystal(ClientLevel level, Place base, Vec3 axis, float len, float rad, int life, Element el, float wait) {
            super(level, base, life);
            this.axis = axis.normalize();
            this.b = SpellFx.basis(this.axis);
            this.len = len;
            this.rad = rad;
            this.el = el;
            this.wait = wait;
            phase = random.nextDouble();
            reach = len + 0.4f;
            box();
        }

        @Override
        public void tick() {
            super.tick();
            if (isAlive() || !shatter) return;
            Vec3 c = place.at(age);
            for (int i = 0; i < 4 + (int) (len * 3); i++) {
                Vec3 p = c.add(axis.scale(len * random.nextDouble()));
                bit(level, el, p, WorldFx.jitter(random, 0.11).add(0, 0.08, 0), 1f);
            }
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial - wait, k = spear ? 1f : spring(t / 4.5f);
            if (k <= 0.02f) return;
            Vec3 c = place.at(age + partial).subtract(camera.getPosition());
            float a = 0.9f * (float) Mth.clamp((c.add(axis.scale(len * 0.5)).length() - 0.35) / 0.7, 0, 1);
            if (a < 0.02f) return;
            TextureAtlasSprite s = StrikeFx.sprite("sigil/facet_" + el.id());
            float u0 = s.getU0(), u1 = s.getU1(), v0 = s.getV0(), dv = s.getV1() - v0;
            double L = len * k, R = rad * Math.min(1f, k);
            Vec3 foot = c.add(axis.scale(spear ? -0.45 * L : 0)), tip = c.add(axis.scale(L));
            double hs = spear ? 0.25 : 0.62, hb = spear ? 0.02 : 0;
            int n = 5;
            for (int i = 0; i < n; i++) {
                Vec3 oa = out(i, n), ob = out(i + 1, n), mid = oa.add(ob).normalize();
                float light = 0.7f + 0.3f * (float) Math.max(0, mid.dot(new Vec3(0.45, 0.8, 0.4)));
                Vec3 ba = c.add(axis.scale(L * hb)).add(oa.scale(R * (spear ? 0.9 : 0.72))), bb = c.add(axis.scale(L * hb)).add(ob.scale(R * (spear ? 0.9 : 0.72)));
                Vec3 sa = c.add(axis.scale(L * hs)).add(oa.scale(R)), sb = c.add(axis.scale(L * hs)).add(ob.scale(R));
                float vs = v0 + dv * 0.42f, vb = v0 + dv, um = (u0 + u1) / 2;
                face(buf, mid, ba, bb, sb, sa, u0, u1, u1, u0, vb, vs, light, a);
                face(buf, mid, sa, sb, tip, tip, u0, u1, um, um, vs, v0, Math.min(1f, light + 0.12f), a);
                if (spear) face(buf, mid, foot, foot, bb, ba, um, um, u1, u0, v0, vs, light, a);
            }
        }

        private Vec3 out(int i, int n) {
            double q = Mth.TWO_PI * (i + phase) / n;
            return b[0].scale(Math.cos(q)).add(b[1].scale(Math.sin(q)));
        }

        /** Грань видна только снаружи (out — наружу от оси): сквозь лёд задние грани не просвечивают. */
        private static void face(VertexConsumer buf, Vec3 out, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float ua, float ub, float uc, float ud,
                                 float vLow, float vHigh, float l, float a) {
            Vec3 nn = p1.subtract(p0).add(p2.subtract(p3)).cross(p3.subtract(p0).add(p2.subtract(p1)));
            boolean flip = nn.dot(out) < 0;
            if ((flip ? nn.scale(-1) : nn).dot(p0.add(p2)) >= 0) return;
            Vec3[] q = {p0, p1, p2, p3};
            float[] u = {ua, ub, uc, ud}, v = {vLow, vLow, vHigh, vHigh};
            for (int i = 0; i < 4; i++) {
                int k = flip ? 3 - i : i;
                vertex(buf, q[k], u[k], v[k], l, l, l, a);
            }
        }
    }

    // ---------- купол ----------

    /** Купол Оберега: плёнка светлее к краю, вырастает от земли; удар по нему пускает рябь. */
    static final class Dome extends Shape {
        private final float radius;
        private Vec3 hit;
        private float hitAt = -100f;

        Dome(ClientLevel level, Place place, float radius, int life) {
            super(level, place, life);
            this.radius = radius;
            reach = radius + 0.5f;
            box();
        }

        void ripple(Vec3 dir) {
            hit = dir.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : dir.normalize();
            hitAt = age;
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, left = left(t), up = easeOut(t / 8f), gone = Math.min(1f, left / 6f);
            Vec3 c = place.at(t).subtract(camera.getPosition());
            TextureAtlasSprite s = StrikeFx.sprite("sigil/veil");
            float u0 = s.getU0(), du = s.getU1() - u0, v0 = s.getV0(), dv = s.getV1() - v0;
            int rows = 9, cols = 24;
            float rr = radius * (1f + 0.05f * (1f - gone));
            float drift = t * 0.01f;
            for (int i = 0; i < rows; i++) for (int j = 0; j < cols; j++) {
                // плёнка на 24 столбца уложена 4 раза, на 9 рядов — 1,5: рисунок бесшовен по кругу
                int cell = j % 6;
                Vec3[] n = {n(i, j, rows, cols, up, drift), n(i, j + 1, rows, cols, up, drift), n(i + 1, j + 1, rows, cols, up, drift), n(i + 1, j, rows, cols, up, drift)};
                float ua = u0 + du * cell / 6f, ub = u0 + du * (cell + 1) / 6f, va = v0 + dv * (i % 6) / 6f, vb = v0 + dv * (i % 6 + 1) / 6f;
                float[] uu = {ua, ub, ub, ua}, vv = {va, va, vb, vb};
                for (int pass = 0; pass < 2; pass++) for (int q = 0; q < 4; q++) {
                    int k = pass == 0 ? q : 3 - q;
                    Vec3 p = c.add(n[k].scale(rr));
                    double face = Math.abs(p.normalize().dot(n[k]));
                    float rim = (float) Math.pow(1 - face, 2.2), a = 0.1f + 0.62f * rim;
                    int row = k < 2 ? i : i + 1;
                    if (row == 0) a += 0.25f; // светлее у земли — видна граница
                    if (hit != null && t - hitAt < 14f) {
                        double ang = Math.acos(Mth.clamp(n[k].dot(hit), -1, 1)), wave = ang - (t - hitAt) * 0.13;
                        a += (float) (0.75 * Math.exp(-wave * wave * 28) * (1 - (t - hitAt) / 14));
                    }
                    vertex(buf, p, uu[k], vv[k], 0.82f, 0.96f, 1f, Math.min(0.9f, a) * gone * Math.min(1f, t / 3f));
                }
            }
        }

        private static Vec3 n(int i, int j, int rows, int cols, float up, float drift) {
            double h = Mth.HALF_PI * i / rows * up, a = Mth.TWO_PI * j / cols + drift;
            return new Vec3(Math.cos(a) * Math.cos(h), Math.sin(h), Math.sin(a) * Math.cos(h));
        }
    }

    // ---------- вал студня ----------

    /**
     * Прилив Матери (п. 4.149): сплошной вал сжимается к середине вместе с границей удара. Радиус присылает сервер каждые два такта,
     * между ними вал идёт сам. Прежде каждый такт рождал своё кольцо, и среди двух десятков колец опасного было не разглядеть.
     */
    static final class Surge extends Shape {
        private static final int COLS = 80;
        private double radius;

        Surge(ClientLevel level, Vec3 at, double radius) {
            super(level, fixed(at), 8);
            this.radius = radius;
            reach = (float) radius + 3f;
            box();
        }

        /** Вал уже идёт здесь? Тогда поправить радиус и продлить. */
        boolean sync(ClientLevel now, Vec3 at, double r) {
            if (!in(now) || at.distanceToSqr(x, y, z) > 1) return false;
            radius = Math.abs(r - radius) > 1.5 ? r : Mth.lerp(0.5, radius, r);
            keep(6);
            return true;
        }

        @Override
        public void tick() {
            super.tick();
            radius = Math.max(0.6, radius - arcanum.boss.logic.BossMath.TIDE_SPEED);
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, a = Math.min(1f, Math.min(t / 6f, left(t) / 4f));
            double r = Math.max(0.6, radius - partial * arcanum.boss.logic.BossMath.TIDE_SPEED);
            double rise = Math.min(1, t / 8), h = (1.25 + 0.5 * Mth.clamp(1 - r / 9, 0, 1)) * rise; // к середине вал сдавлен и выше
            Vec3 c = place.at(t).subtract(camera.getPosition());
            TextureAtlasSprite wash = StrikeFx.sprite("sigil/surge_wash"), wall = StrikeFx.sprite("sigil/surge_" + (int) (t / 4) % 2);
            ring(buf, c, wash, tiles(r), r + 0.05, 0.03, r + 2.6, 0.02, a);
            // тело — чуть наружу от границы, гребень завивается к середине
            ring(buf, c, wall, tiles(r), r - 0.45, h, r + 0.3, 0, a);
        }

        /** Сколько раз рисунок уложен по кругу: круг сжимается, и повторов меньше, иначе гребень сжался бы в зубцы. Делит {@link #COLS} нацело. */
        private static int tiles(double r) {
            return r > 11.5 ? 20 : r > 8.5 ? 16 : r > 5.5 ? 10 : r > 4 ? 8 : r > 2.6 ? 5 : 4;
        }

        /** Пояс по кругу: верх рисунка — на радиусе r0 и высоте y0, низ — на r1 и y1. */
        private static void ring(VertexConsumer buf, Vec3 c, TextureAtlasSprite s, int tiles, double r0, double y0, double r1, double y1, float alpha) {
            int per = COLS / tiles;
            float u0 = s.getU0(), du = s.getU1() - u0;
            r0 = Math.max(0.05, r0);
            for (int j = 0; j < COLS; j++) {
                double a = Mth.TWO_PI * j / COLS, b = Mth.TWO_PI * (j + 1) / COLS;
                Vec3 da = new Vec3(Math.cos(a), 0, Math.sin(a)), db = new Vec3(Math.cos(b), 0, Math.sin(b));
                Vec3[] q = {c.add(da.scale(r0)).add(0, y0, 0), c.add(da.scale(r1)).add(0, y1, 0), c.add(db.scale(r1)).add(0, y1, 0), c.add(db.scale(r0)).add(0, y0, 0)};
                float fa = alpha * (float) Mth.clamp((q[0].add(q[2]).scale(0.5).length() - 0.6) / 1.2, 0, 1); // вплотную к глазам тает
                if (fa < 0.02f) continue;
                float ua = u0 + du * (j % per) / per, ub = u0 + du * (j % per + 1) / per;
                float[] uu = {ua, ua, ub, ub}, vv = {s.getV0(), s.getV1(), s.getV1(), s.getV0()};
                for (int pass = 0; pass < 2; pass++) for (int i = 0; i < 4; i++) {
                    int k = pass == 0 ? i : 3 - i;
                    vertex(buf, q[k], uu[k], vv[k], 1f, 1f, 1f, fa);
                }
            }
        }
    }

    // ---------- серп ветра ----------

    /** Серп Клинков ветра: летит вровень с серпом сервера ({@link arcanum.staff.BattleSigils#BLADE_SPEED}), у стены рвётся. */
    static final class Cutter extends Shape {
        private final Vec3 dir, side, up;
        private final float size;
        private final int fly;
        private final boolean glow;

        Cutter(ClientLevel level, Vec3 at, Vec3 span, float size, boolean glow) {
            super(level, along(at, span), Math.max(1, (int) Math.ceil(span.length() / arcanum.staff.BattleSigils.BLADE_SPEED)) + 5);
            fly = lifetime - 5;
            dir = span.normalize();
            Vec3 s = dir.cross(new Vec3(0, 1, 0));
            side = s.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : s.normalize();
            up = side.cross(dir).normalize();
            this.size = size;
            this.glow = glow;
            if (glow) tint(Element.WIND.color);
            reach = size * 1.6f;
            box();
        }

        private static Place along(Vec3 at, Vec3 span) {
            double len = span.length();
            Vec3 d = span.scale(1 / Math.max(1e-6, len));
            return t -> at.add(d.scale(Math.min(len, t * arcanum.staff.BattleSigils.BLADE_SPEED)));
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, after = Math.max(0f, t - fly) / 5f, a = Math.min(1f, t / 2f) * (1f - after);
            if (a < 0.02f) return;
            Vec3 c = place.at(t).subtract(camera.getPosition());
            a *= (float) Mth.clamp((c.length() - 0.5) / 1.2, 0, 1);
            float rr = 1.15f * size * (1f + after * 0.25f), w = 0.34f * size * (glow ? 2f : 1f);
            int n = 16;
            Vec3[] p = new Vec3[n + 1], q = new Vec3[n + 1];
            for (int i = 0; i <= n; i++) {
                double th = -1.25 + 2.5 * i / n;
                p[i] = c.add(side.scale(rr * Math.sin(th))).add(up.scale(rr * (Math.cos(th) - 1) * 0.45)).add(dir.scale(-rr * (1 - Math.cos(th)) * 0.7));
            }
            for (int i = 0; i <= n; i++) {
                Vec3 nn = p[Math.min(n, i + 1)].subtract(p[Math.max(0, i - 1)]).cross(p[i]);
                nn = nn.lengthSqr() < 1e-9 ? Vec3.ZERO : nn.normalize();
                q[i] = nn.scale(nn.dot(up.scale(0.6).add(dir)) < 0 ? -w : w); // кромка — вперёд и вверх
            }
            TextureAtlasSprite s = StrikeFx.sprite(glow ? StrikeFx.HALO : "sigil/blade_" + (after > 0f ? 1 : 0));
            float u0 = s.getU0(), du = s.getU1() - u0, v0 = s.getV0(), v1 = s.getV1();
            for (int i = 0; i < n; i++) {
                if (glow) {
                    StrikeFx.glow(buf, s, p[i], p[i + 1], q[i], q[i + 1], (double) i / n, (i + 1.0) / n, rCol, gCol, bCol, 0.3f * a);
                } else {
                    FxParticles.strip(buf, p[i].add(q[i]), p[i].subtract(q[i]), p[i + 1].subtract(q[i + 1]), p[i + 1].add(q[i + 1]),
                            u0 + du * i / n, u0 + du * (i + 1) / n, v0, v1, 1f, 1f, 1f, a);
                }
            }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return glow ? FxParticles.ADDITIVE : ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    // ---------- осколки ----------

    /** Осколок стихии: камень и лёд падают и кувыркаются, лепестки порхают, огонь всплывает; с целью — стягивается к ней. */
    static final class Bit extends TextureSheetParticle {
        private final Element el;
        private final float size0, spin;
        private final boolean flutter;
        private Place to;
        private float pull;

        Bit(ClientLevel level, Element el, Vec3 at, Vec3 v, float scale) {
            super(level, at.x, at.y, at.z);
            this.el = el;
            xd = v.x;
            yd = v.y;
            zd = v.z;
            setSprite(StrikeFx.sprite("sigil/bit_" + el.id() + "_" + random.nextInt(3)));
            flutter = el == Element.LIFE || el == Element.WIND;
            gravity = switch (el) {
                case STONE -> 0.9f;
                case FROST -> 0.6f;
                case BLOOD -> 0.55f;
                case GOLD, ETHER, STORM -> 0.14f;
                case LIFE -> 0.07f;
                case FIRE -> -0.05f;
                case LIGHT -> -0.02f;
                case WIND, VOID -> 0f;
            };
            friction = flutter ? 0.9f : 0.94f;
            hasPhysics = gravity > 0.5f;
            lifetime = (flutter ? 20 : 14) + random.nextInt(12);
            size0 = quadSize = (0.06f + random.nextFloat() * 0.04f) * scale;
            boolean drop = el == Element.BLOOD || el == Element.FIRE;
            spin = drop ? 0f : (random.nextFloat() - 0.5f) * (flutter ? 0.3f : 0.7f);
            roll = oRoll = drop ? 0f : random.nextFloat() * Mth.TWO_PI;
        }

        /** Стягиваться к месту: чем ближе, тем быстрее; у цели — исчезнуть. */
        Bit to(Place place, float pull, int life) {
            to = place;
            this.pull = pull;
            gravity = 0f;
            hasPhysics = false;
            lifetime = life;
            return this;
        }

        @Override
        public void tick() {
            super.tick();
            oRoll = roll;
            if (!onGround) roll += spin;
            if (flutter && to == null) {
                xd += Mth.sin(age * 0.6f + size0 * 90f) * 0.006;
                zd += Mth.cos(age * 0.5f + size0 * 130f) * 0.006;
            }
            if (to == null) return;
            Vec3 d = to.at(age).subtract(x, y, z);
            double len = d.length();
            if (len < 0.3) {
                remove();
                return;
            }
            Vec3 v = d.scale(pull * (1 + 1.2 / Math.max(0.6, len)) / len);
            xd = xd * 0.86 + v.x;
            yd = yd * 0.86 + v.y;
            zd = zd * 0.86 + v.z;
        }

        @Override
        public float getQuadSize(float partial) {
            float l = (age + partial) / lifetime;
            return size0 * (l < 0.6f ? 1f : Math.max(0f, 1f - (l - 0.6f) / 0.4f) * 0.7f + 0.3f);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            alpha = FxParticles.nearFade(getQuadSize(partial), camera.getPosition().distanceTo(new Vec3(x, y, z)))
                    * Mth.clamp((lifetime - age - partial) / 3f, 0f, 1f);
            if (alpha > 0.02f) super.render(buffer, camera, partial);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        public int getLightColor(float partialTick) {
            return el == Element.STONE ? super.getLightColor(partialTick) : 0xF000F0;
        }
    }

    static Bit bit(ClientLevel level, Element el, Vec3 at, Vec3 v, float scale) {
        Bit b = new Bit(level, el, at, v, scale);
        net.minecraft.client.Minecraft.getInstance().particleEngine.add(b);
        return b;
    }
}
