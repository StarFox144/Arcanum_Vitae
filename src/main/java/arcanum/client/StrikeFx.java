package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.core.WeaponStyle;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Удар оружием на глаз (п. 4.130): рисованный след клинка, вспышка попадания, осколки и крошка с пола — в стиле оружия
 * ({@link WeaponStyle}). Спрайты цветные, пиксельные ({@code tools/GenStrikeFx.py}); под ними — мягкий аддитивный ореол.
 * Всё живёт меньше полусекунды; вплотную к глазам тает.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
final class StrikeFx {
    private StrikeFx() {}

    /** Отладка: снимкам нужно дольше — во столько раз медленнее живут вспышка и след. */
    static int hold = 1;

    static TextureAtlasSprite sprite(String name) {
        var tex = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        return ((TextureAtlas) tex).getSprite(ArcanumMod.rl(name));
    }

    static TextureAtlasSprite art(String kind, WeaponStyle style, int frame) {
        return sprite("strike/" + kind + "_" + style.id() + "_" + frame);
    }

    /** База: неподвижна, без физики, светится сама. */
    abstract static class Drawn extends TextureSheetParticle {
        Drawn(ClientLevel level, Vec3 at, int life) {
            super(level, at.x, at.y, at.z);
            lifetime = Math.max(1, life) * hold;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) remove();
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        @Override
        public AABB getRenderBoundingBox(float partialTicks) {
            return getBoundingBox();
        }

        void tint(int rgb) {
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
        }
    }

    /** Рисунок ореола: поперёк гаснет от середины к краям, вдоль — к обоим концам. */
    static final String SOFT = "strike/soft";
    /** То же для сложения света: сила поделена между цветом и прозрачностью, край уходит в невидимое (п. 4.149). */
    static final String HALO = "strike/halo";

    /**
     * Кусок ореола от a до b; ta и tb — доли пути на его концах. Мягкость берётся из рисунка {@link #HALO}, а не из непрозрачности
     * вершин: наборы шейдеров часто не смешивают цвет вершин у частиц, и каждый кусок вставал бы сплошным треугольником (п. 4.148).
     * Сила — в цвете: всё, что прозрачнее 10 %, игра выбрасывает, и вокруг следа вставал овал с резким краем (п. 4.149).
     */
    static void glow(VertexConsumer buf, TextureAtlasSprite soft, Vec3 a, Vec3 b, Vec3 wa, Vec3 wb, double ta, double tb, float r, float g, float bl, float alpha) {
        float ua = soft.getU((float) Mth.clamp(ta, 0.004, 0.996)), ub = soft.getU((float) Mth.clamp(tb, 0.004, 0.996));
        for (int side = -1; side <= 1; side += 2) {
            Vec3[] q = {a, a.add(wa.scale(side)), b.add(wb.scale(side)), b};
            float mid = soft.getV(0.5f), edge = soft.getV(side < 0 ? 0.004f : 0.996f);
            float[] uu = {ua, ua, ub, ub}, vv = {mid, edge, edge, mid};
            for (int pass = 0; pass < 2; pass++) for (int i = 0; i < 4; i++) {
                int k = pass == 0 ? i : 3 - i;
                // чуть дальше от глаз, чем рисунок: в одной плоскости они мерцали бы треугольниками
                buf.addVertex((float) q[k].x * 1.02f, (float) q[k].y * 1.02f, (float) q[k].z * 1.02f).setUv(uu[k], vv[k])
                        .setColor(r * alpha, g * alpha, bl * alpha, Shaders.SOLID).setLight(0xF000F0);
            }
        }
    }

    // ---------- след клинка ----------

    /**
     * Серп вслед за клинком: рисунок стиля натянут на дугу — внешняя кромка всегда снаружи. Голова пробегает дугу за sweep
     * тиков, потом след рвётся (кадры 1 и 2). halo — тот же путь мягким светом под рисунком.
     */
    static final class Ribbon extends Drawn {
        private final Vec3 c, d, e, f;
        private final double from, span, window;
        private final float radius, half;
        private final int sweep;
        private final WeaponStyle style;
        private final boolean halo, own;
        /** Насколько дуга выгнута вбок (e) и вперёд (f): у удара сверху — вперёд, в плоскости замаха. */
        private double bulge = 0.42, depth = 0.3;
        /** Отладка: голова всех следов замерла на этой доле пути (−1 — нет). */
        static float freeze = -1f;

        /** Точка на угле th: c + d·sin + e·(изгиб) + f·(вглубь); у круга e — вперёд, f не нужен. */
        Ribbon(ClientLevel level, Vec3 c, Vec3 d, Vec3 e, Vec3 f, double from, double span, double window, float radius, float half,
               int sweep, WeaponStyle style, boolean halo, boolean own) {
            super(level, c, sweep + 5);
            this.c = c;
            this.d = d;
            this.e = e;
            this.f = f;
            this.from = from;
            this.span = span;
            this.window = window;
            this.radius = radius;
            this.half = half;
            this.sweep = Math.max(1, sweep);
            this.style = style;
            this.halo = halo;
            this.own = own;
            if (halo) {
                tint(style.color);
                setSprite(sprite(HALO));
            } else setSprite(art("slash", style, 0));
            setBoundingBox(new AABB(c, c).inflate(radius + 0.7));
        }

        Ribbon steep(double steep) {
            bulge = Mth.lerp(steep, 0.42, 0.2);
            depth = Mth.lerp(steep, 0.3, 0.62);
            return this;
        }

        private Vec3 point(double th, double grow) {
            double r = radius * grow;
            if (f == null) return d.scale(Math.sin(th) * r).add(e.scale(Math.cos(th) * r));
            return d.scale(Math.sin(th) * r).add(e.scale((Math.cos(th) - 0.3) * r * bulge)).add(f.scale(Math.cos(th) * r * depth));
        }

        private float head(float t) {
            if (freeze >= 0f) return freeze;
            float h = Mth.clamp(t / (sweep * hold), 0f, 1f);
            return 1f - (1f - h) * (1f - h);
        }

        @Override
        public void tick() {
            if (freeze >= 0f) return;
            super.tick();
            if (halo || freeze >= 0f || !isAlive() || age > sweep * hold) return;
            // с головы следа срываются осколки: у своих глаз — реже и мельче
            float h = head(age);
            if (h > 0.97f) return;
            double th = from - span * h;
            Vec3 at = c.add(point(th, 1)), along = point(th - 0.05, 1).subtract(point(th, 1)).normalize(), out = point(th, 1).normalize();
            int n = own ? 1 : 2;
            for (int i = 0; i < n; i++) {
                Vec3 v = along.scale(0.05 + random.nextDouble() * 0.09).add(out.scale(0.03 + random.nextDouble() * 0.05)).add(WorldFx.jitter(random, 0.02));
                chip(level, style, at.add(out.scale((random.nextDouble() - 0.7) * half * 2)), v, own ? 0.7f : 1f);
            }
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float t = age + partial, run = sweep * hold, head = head(t);
            if (head < 0.03f) return;
            float after = freeze >= 0f ? 0f : Math.max(0f, t - run) / (lifetime - run);
            if (after >= 1f) return;
            double grow = 1 + after * 0.07;
            double thh = from - span * head, tht = Math.min(from, thh + window + (window < span ? 0 : span));
            if (window < span) tht -= window * after; // у круга хвост догоняет голову
            if (tht - thh < 0.02) return;
            int n = Math.max(8, (int) ((tht - thh) * 9));
            Vec3 cc = c.subtract(camera.getPosition());
            Vec3[] p = new Vec3[n + 1], w = new Vec3[n + 1];
            double side = 0;
            for (int i = 0; i <= n; i++) {
                double th = Mth.lerp((double) i / n, tht, thh);
                Vec3 q = point(th, grow);
                p[i] = cc.add(q);
                Vec3 tan = point(th - 0.02, grow).subtract(q), nn = tan.cross(p[i]);
                w[i] = nn.lengthSqr() < 1e-10 ? Vec3.ZERO : nn.normalize();
                side += w[i].dot(q);
            }
            double s = side < 0 ? -1 : 1, hw = half * (halo ? 2.1 : 1);
            if (!halo) {
                TextureAtlasSprite want = art("slash", style, after <= 0f ? 0 : after < 0.45f ? 1 : 2);
                if (sprite != want) setSprite(want);
            }
            float u0 = getU0(), du = getU1() - u0, v0 = getV0(), v1 = getV1();
            float al = halo ? 0.34f * (1f - after) * (1f - after) : after < 0.45f ? 1f : 1f - (after - 0.45f) * 1.2f;
            double real = Math.min(span, window);
            for (int i = 0; i < n; i++) {
                // рисунок привязан к голове: u = 1 — голова, хвост — сколько успели пройти
                double a0 = 1 - (n - i) * (tht - thh) / n / real, a1 = 1 - (n - i - 1) * (tht - thh) / n / real;
                float ua = u0 + du * (float) Mth.clamp(a0, 0.004, 0.996), ub = u0 + du * (float) Mth.clamp(a1, 0.004, 0.996);
                Vec3 wa = w[i].scale(hw * s), wb = w[i + 1].scale(hw * s);
                if (halo) {
                    glow(buffer, sprite, p[i], p[i + 1], wa, wb, (double) i / n, (i + 1.0) / n, rCol, gCol, bCol, al);
                    continue;
                }
                // кусок круга, проходящий у самой камеры, тает
                float fa = al * (float) Mth.clamp((p[i].length() - 0.7) / 0.9, own ? 0.35 : 0, 1);
                if (fa < 0.02f) continue;
                FxParticles.strip(buffer, p[i].add(wa), p[i].subtract(wa), p[i + 1].subtract(wb), p[i + 1].add(wb), ua, ub, v0, v1, rCol, gCol, bCol, fa);
            }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return halo ? FxParticles.ADDITIVE : ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** Росчерк укола рисунком стиля: бежит от руки к острию и рвётся с хвоста. */
    static final class Streak extends Drawn {
        private final Vec3 a, b;
        private final int run;
        private final float half;
        private final WeaponStyle style;
        private final boolean halo;

        Streak(ClientLevel level, Vec3 a, Vec3 b, int run, float half, WeaponStyle style, boolean halo) {
            super(level, a, run + 4);
            this.a = a;
            this.b = b;
            this.run = Math.max(1, run);
            this.half = half;
            this.style = style;
            this.halo = halo;
            if (halo) {
                tint(style.color);
                setSprite(sprite(HALO));
            } else setSprite(art("pierce", style, 0));
            setBoundingBox(new AABB(a, b).inflate(0.4));
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float t = (age + partial) / hold, h = Mth.clamp(t / run, 0f, 1f);
            h = 1f - (1f - h) * (1f - h);
            float after = Math.max(0f, t - run) / (lifetime / (float) hold - run);
            if (h < 0.05f || after >= 1f) return;
            if (!halo && after > 0.35f) setSprite(art("pierce", style, 1));
            Vec3 cam = camera.getPosition(), dir = b.subtract(a), from = a.add(dir.scale(after * 0.35)).subtract(cam), to = a.add(dir.scale(h)).subtract(cam);
            Vec3 side = dir.cross(from.add(to).scale(0.5));
            if (side.lengthSqr() < 1e-8) return;
            side = side.normalize().scale(half * (halo ? 1.9 : 1) * (1 - after * 0.4));
            if (halo) {
                Vec3 mid = from.lerp(to, 0.6);
                float a = 0.34f * (1f - after);
                glow(buffer, sprite, from, mid, side, side, 0, 0.5, rCol, gCol, bCol, a);
                glow(buffer, sprite, mid, to, side, side, 0.5, 1, rCol, gCol, bCol, a);
                return;
            }
            FxParticles.strip(buffer, from.add(side), from.subtract(side), to.subtract(side), to.add(side), getU0(), getU1(), getV0(), getV1(),
                    rCol, gCol, bCol, 1f - after * after);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return halo ? FxParticles.ADDITIVE : ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    // ---------- вспышка попадания ----------

    /** Рисованная вспышка: шесть кадров стиля лицом к камере, чуть повёрнута — каждая своя. */
    static final class Burst extends Drawn {
        private final WeaponStyle style;
        private final float half;

        Burst(ClientLevel level, Vec3 at, WeaponStyle style, float half, int life) {
            super(level, at, life);
            this.style = style;
            this.half = half;
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            setSprite(art("burst", style, 0));
            setBoundingBox(new AABB(at, at).inflate(half * 1.2));
        }

        @Override
        public float getQuadSize(float partial) {
            return half;
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float l = Mth.clamp((age + partial) / lifetime, 0f, 0.999f);
            setSprite(art("burst", style, (int) (l * 6)));
            double k = half / Math.max(1e-3, camera.getPosition().distanceTo(new Vec3(x, y, z)));
            alpha = (float) Mth.clamp(1 - (k - 0.34) / 0.4, 0, 1); // вплотную — тает, но дальше, чем обычная частица
            if (alpha > 0.02f) super.render(buffer, camera, partial);
        }
    }

    // ---------- осколки ----------

    /** Осколок стиля: летит, кувыркаясь, и падает, порхает или всплывает — как положено его веществу. */
    static final class Chip extends TextureSheetParticle {
        private final float size0, spin;
        private final boolean lit, flutter;

        Chip(ClientLevel level, WeaponStyle style, Vec3 at, Vec3 v, float scale) {
            super(level, at.x, at.y, at.z);
            xd = v.x;
            yd = v.y;
            zd = v.z;
            setSprite(art("chip", style, random.nextInt(3)));
            flutter = style == WeaponStyle.MINT || style == WeaponStyle.MOON || style == WeaponStyle.THREAD;
            lit = style != WeaponStyle.GATE && style != WeaponStyle.JELLY && style != WeaponStyle.HONEY;
            gravity = switch (style) {
                case MINT, MOON, THREAD -> 0.08f;
                case EMBER, STORM -> -0.03f;
                case VOID, BELL, PRISM -> 0.12f;
                default -> 0.75f;
            };
            friction = flutter ? 0.88f : 0.93f;
            hasPhysics = gravity > 0.5f;
            lifetime = (flutter ? 16 : 11) + random.nextInt(9);
            size0 = quadSize = (0.055f + random.nextFloat() * 0.035f) * scale;
            boolean drop = style == WeaponStyle.JELLY || style == WeaponStyle.HONEY || style == WeaponStyle.EMBER;
            spin = drop ? 0f : (random.nextFloat() - 0.5f) * (flutter ? 0.35f : 0.9f);
            roll = oRoll = drop ? 0f : random.nextFloat() * Mth.TWO_PI;
        }

        @Override
        public void tick() {
            super.tick();
            oRoll = roll;
            if (!onGround) roll += spin;
            if (flutter) {
                xd += Mth.sin(age * 0.6f + size0 * 90f) * 0.006;
                zd += Mth.cos(age * 0.5f + size0 * 130f) * 0.006;
            }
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
            return lit ? 0xF000F0 : super.getLightColor(partialTick);
        }
    }

    static void chip(ClientLevel level, WeaponStyle style, Vec3 at, Vec3 v, float scale) {
        Minecraft.getInstance().particleEngine.add(new Chip(level, style, at, v, scale));
    }

    // ---------- показ ----------

    /** След удара; big — коронный удар: шире и с эхом. part — номер из at (вторая половина оборота, следующий укол). */
    static void trail(Minecraft mc, LivingEntity e, WeaponStyle style, Strike.Trail t, int part, boolean leftHand, boolean big) {
        ClientLevel level = mc.level;
        boolean own = e == mc.player && mc.options.getCameraType().isFirstPerson();
        Vec3 eye = e.getEyePosition(1f), f = e.getViewVector(1f), up = new Vec3(0, 1, 0), r = f.cross(up);
        r = r.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : r.normalize();
        Vec3 u = r.cross(f).normalize();
        if (leftHand) r = r.scale(-1);
        float k = big ? 1.16f : 1f;
        if (t.length() > 0f) {
            double off = part % 2 == 0 ? 0.12 : -0.05; // левее клинка — росчерк не прячется за ним
            Vec3 from = eye.add(f.scale(0.85)).add(r.scale(off)).add(u.scale(-0.3 + 0.07 * (part % 3)));
            Vec3 to = eye.add(f.scale(t.length() * k)).add(u.scale(-0.08)).add(r.scale(off * 0.4));
            float half = (own ? 0.1f : 0.15f) * k;
            mc.particleEngine.add(new Streak(level, from, to, t.life(), half, style, true));
            mc.particleEngine.add(new Streak(level, from, to, t.life(), half, style, false));
            for (int i = 0; i < (own ? 2 : 4); i++) {
                Vec3 at = from.lerp(to, 0.5 + 0.5 * level.random.nextDouble());
                chip(level, style, at, f.scale(0.05 + level.random.nextDouble() * 0.1).add(WorldFx.jitter(level.random, 0.05)), own ? 0.7f : 1f);
            }
            return;
        }
        if (t.ring()) {
            Vec3 fwd = r.cross(up).scale(leftHand ? 1 : -1).normalize(), c = eye.add(0, t.tilt(), 0);
            float half = 0.105f * t.radius() * (big ? 1.1f : 0.95f);
            for (boolean halo : new boolean[]{true, false}) {
                mc.particleEngine.add(new Ribbon(level, c, r, fwd, null, 1.9, 6.1, 3.3, t.radius() * k, half, t.life(), style, halo, own));
            }
            return;
        }
        double tilt = Math.toRadians(t.tilt());
        Vec3 d = r.scale(Math.cos(tilt) * t.from()).add(u.scale(Math.sin(tilt))).normalize();
        Vec3 c = eye.add(f.scale(1.05)).add(u.scale(-0.12)).add(r.scale(0.05));
        boolean under = t.full() && part == 1;
        if (under) d = d.scale(-1);
        Vec3 bend = f.cross(d);
        bend = bend.lengthSqr() < 1e-6 ? up : bend.normalize();
        // дуга выгибается вверх (у вертикального следа — вбок, в сторону удара)
        Vec3 arc = bend.y < -1e-3 != under ? bend.scale(-1) : bend;
        float half = t.radius() * 0.17f * k;
        double steep = Mth.clamp((Math.abs(t.tilt()) - 45) / 35.0, 0, 1); // удар сверху или снизу: серп — в плоскости замаха
        mc.particleEngine.add(new Ribbon(level, c, d, arc, f, 1.12, 2.24, 2.24, t.radius() * k, half, t.life(), style, true, own).steep(steep));
        mc.particleEngine.add(new Ribbon(level, c, d, arc, f, 1.12, 2.24, 2.24, t.radius() * k, half, t.life(), style, false, own).steep(steep));
        if (big) { // эхо: второй, тоньше, чуть дальше от глаз и позже
            Vec3 far = c.add(f.scale(0.35));
            Vec3 dd = d;
            later(2, () -> mc.particleEngine.add(new Ribbon(level, far, dd, arc, f, 1.0, 2.0, 2.0, t.radius() * k * 1.12f, half * 0.6f, t.life() + 1, style, false, true).steep(steep)));
        }
    }

    /** Попадание (пакет {@link arcanum.core.Fx.Kind#STRIKE}): ждёт, пока клинок бьющего дойдёт до цели, — но не дольше трёх тиков. */
    static void impact(ClientLevel level, Vec3 at, Vec3 dir, int packed, float strength) {
        Minecraft mc = Minecraft.getInstance();
        WeaponStyle style = WeaponStyle.unpack(packed);
        boolean crit = (packed & WeaponStyle.CRIT) != 0, heavy = (packed & WeaponStyle.HEAVY) != 0, pierce = (packed & WeaponStyle.PIERCE) != 0;
        Player who = null;
        double best = 8 * 8;
        for (Player p : level.players()) {
            double q = p.getEyePosition().distanceToSqr(at);
            if (q < best && HandAnimations.currentStrike(p) != null) {
                best = q;
                who = p;
            }
        }
        boolean big = who != null && HandAnimations.finisher(who);
        int wait = who == null ? 0 : HandAnimations.untilContact(who);
        if (who != null) HandAnimations.hitStop(who, (heavy ? 2.5f : 1.2f) + (crit || big ? 1f : 0f));
        boolean own = who == mc.player && who != null;
        later(Math.min(3, wait), () -> show(mc, level, at, dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize(), style, crit, heavy, pierce, big, own, strength));
    }

    private static void show(Minecraft mc, ClientLevel level, Vec3 at, Vec3 d, WeaponStyle style, boolean crit, boolean heavy, boolean pierce,
                             boolean big, boolean own, float strength) {
        if (mc.level != level) return;
        RandomSource r = level.random;
        float s = strength * (crit ? 1.25f : 1f) * (big ? 1.2f : 1f);
        Vec3 front = at.subtract(d.scale(0.3)); // ближе к бьющему — не прячется в теле цели
        FxParticles.Flare flare = new FxParticles.Flare(level, front.x, front.y, front.z, style.color, 0.75f * s, 6 * hold);
        mc.particleEngine.add(flare);
        mc.particleEngine.add(new Burst(level, front, style, 0.55f * s, heavy || big ? 8 : 7));
        Vec3[] b = SpellFx.basis(d);
        int n = Math.round((heavy ? 9 : 6) * s) + (crit ? 5 : 0);
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, out = 0.08 + r.nextDouble() * 0.16;
            Vec3 v = b[0].scale(Math.cos(a) * out).add(b[1].scale(Math.sin(a) * out)).add(d.scale(pierce ? 0.16 : r.nextDouble() * 0.08)).add(0, 0.07, 0);
            chip(level, style, front, v, 1.15f);
        }
        if (heavy || crit || big) accent(mc, level, front, d, b, style, s, r);
        String sound = heavy ? "fx.impact_heavy" : pierce ? "fx.impact_pierce" : "fx.impact";
        level.playLocalSound(at.x, at.y, at.z, Reg.sfx(sound), SoundSource.PLAYERS, 0.6f, (crit ? 0.86f : 0.94f) + r.nextFloat() * 0.14f, false);
        if (own) WorldFx.kick(heavy ? 1.5f : 0.7f, (heavy ? 1.1f : 0.6f) * (r.nextBoolean() ? 1 : -1), s);
        WorldFx.shake(at, (heavy ? 0.3f : 0.12f) * s, 3, 7);
    }

    /** Коронный, тяжёлый или критический удар: добавка по стихии оружия. */
    private static void accent(Minecraft mc, ClientLevel level, Vec3 at, Vec3 d, Vec3[] b, WeaponStyle style, float s, RandomSource r) {
        switch (style) {
            case STORM -> {
                for (int i = 0; i < 3; i++) {
                    double a = r.nextDouble() * Mth.TWO_PI;
                    Vec3 to = b[0].scale(Math.cos(a) * 1.1 * s).add(b[1].scale(Math.sin(a) * 1.1 * s)).add(d.scale(0.4));
                    WorldFx.spawn(level, Reg.BOLT_FX.get(), style.color, at, to, 0.45f);
                }
            }
            case EMBER -> {
                for (int i = 0; i < 7; i++) WorldFx.spawn(level, Reg.PUFF_FX.get(), 0x5A4A44, at.add(WorldFx.jitter(r, 0.3)), new Vec3(0, 0.05, 0).add(WorldFx.jitter(r, 0.05)), 0.8f);
                for (int i = 0; i < 8; i++) WorldFx.spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFC060 : style.color, at, WorldFx.jitter(r, 0.2).add(0, 0.12, 0), 0.9f);
            }
            case GATE -> {
                for (int i = 0; i < 6; i++) WorldFx.spawn(level, Reg.PUFF_FX.get(), 0x8A8298, at.add(WorldFx.jitter(r, 0.3)), WorldFx.jitter(r, 0.07), 0.8f);
            }
            case BELL -> { // звон расходится ещё двумя волнами
                for (int i = 1; i <= 2; i++) {
                    float k = 0.62f + 0.3f * i;
                    later(i * 2, () -> mc.particleEngine.add(new Burst(level, at.subtract(d.scale(0.05)), style, k * s, 8)));
                }
            }
            case VOID -> { // искры стягиваются в прореху
                for (int i = 0; i < 12; i++) {
                    Vec3 o = WorldFx.jitter(r, 1).normalize().scale(0.9 * s);
                    MagicLight.glow(level, style.color, at.x + o.x, at.y + o.y, at.z + o.z, -o.x * 0.09, -o.y * 0.09, -o.z * 0.09, 0.8f);
                }
            }
            case MINT, MOON, PRISM, THREAD -> {
                for (int i = 0; i < 9; i++) {
                    Vec3 v = WorldFx.jitter(r, 0.07);
                    MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : style.color, at.x, at.y, at.z, v.x, v.y + 0.02, v.z, 0.9f);
                }
            }
            default -> {
                for (int i = 0; i < 6; i++) chip(level, style, at, WorldFx.jitter(r, 0.2).add(0, 0.16, 0), 1.6f);
            }
        }
    }

    /** Тяжёлый удар сверху пришёл в пол: крошка блока, пыль, осколки стиля. Нет пола под клинком — нет и крошки. */
    static void ground(Minecraft mc, LivingEntity e, WeaponStyle style, float reach) {
        ClientLevel level = mc.level;
        Vec3 look = Vec3.directionFromRotation(0f, e.getViewYRot(1f)), eye = e.getEyePosition();
        Vec3 over = eye.add(look.scale(reach));
        BlockHitResult hit = level.clip(new ClipContext(over, over.add(0, -e.getEyeHeight() - 1.1, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP || hit.isInside()) return;
        var state = level.getBlockState(hit.getBlockPos());
        Vec3 at = hit.getLocation().add(0, 0.03, 0);
        RandomSource r = level.random;
        if (state.getRenderShape() != RenderShape.INVISIBLE) {
            var crumbs = new BlockParticleOption(ParticleTypes.BLOCK, state).setPos(hit.getBlockPos());
            for (int i = 0; i < 22; i++) {
                double a = r.nextDouble() * Mth.TWO_PI, q = r.nextDouble() * 0.6;
                level.addParticle(crumbs, at.x + Math.cos(a) * q, at.y, at.z + Math.sin(a) * q, Math.cos(a) * 0.12, 0.16 + r.nextDouble() * 0.16, Math.sin(a) * 0.12);
            }
            var sound = state.getSoundType(level, hit.getBlockPos(), e);
            level.playLocalSound(at.x, at.y, at.z, sound.getHitSound(), SoundSource.PLAYERS, sound.getVolume() * 0.5f, sound.getPitch() * 0.7f, false);
        }
        for (int i = 0; i < 9; i++) {
            double a = Mth.TWO_PI * i / 9 + r.nextDouble() * 0.5;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            WorldFx.spawn(level, Reg.PUFF_FX.get(), SpellFx.dust(style.color, 0x78706A), at.add(out.scale(0.35)), out.scale(0.09).add(0, 0.015, 0), 0.75f);
            chip(level, style, at.add(out.scale(0.25)), out.scale(0.07 + r.nextDouble() * 0.08).add(0, 0.16 + r.nextDouble() * 0.14, 0), 1.25f);
        }
        WorldFx.spawn(level, Reg.RING_FX.get(), style.color, at.add(0, 0.02, 0), new Vec3(1.5, 0, 0));
        WorldFx.shake(at, 0.32f, 3, 9);
    }

    // ---------- отложенное ----------

    private record Later(long at, Runnable run) {}

    private static final List<Later> LATER = new ArrayList<>();

    /** Через ticks тиков мира (0 — сразу). */
    static void later(int ticks, Runnable run) {
        ClientLevel level = Minecraft.getInstance().level;
        if (ticks <= 0 || level == null) run.run();
        else LATER.add(new Later(level.getGameTime() + ticks, run));
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (LATER.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            LATER.clear();
            return;
        }
        long now = level.getGameTime();
        for (Later l : List.copyOf(LATER)) {
            if (l.at > now && l.at - now < 100) continue; // время мира могли перевести назад
            LATER.remove(l);
            l.run.run();
        }
    }
}
