package arcanum.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/**
 * Частицы отклика мира (п. 4.55): цветные (ColorParticleOption), с кадровой анимацией. Спрайты — белые/серые
 * {@code textures/particle/<имя>_<кадр>.png} из {@code tools/GenArt.py} (fx_particles), цвет даёт игра, размер — альфа-канал
 * цвета (128 — обычный; см. {@code WorldFx.spawn}).
 * <ul>
 *   <li>spark — мерцающая звезда: разлетается, тормозит, чуть падает, гаснет и съёживается; светится;</li>
 *   <li>glyph — знак: проявляется, поднимается, покачиваясь, и тает; светится;</li>
 *   <li>ring — ударная волна: плоское кольцо на земле, расходится до радиуса dx (быстро, затем медленнее);</li>
 *   <li>puff — клуб пыли или дыма: растёт, всплывает и редеет; освещён миром.</li>
 * </ul>
 */
public final class FxParticles {
    private FxParticles() {}

    abstract static class Colored extends TextureSheetParticle {
        final SpriteSet sprites;
        /** Размер: в альфа-канале цвета (128 — обычный, 255 — вдвое больше); прозрачность частица считает сама. */
        final float scale;

        Colored(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, 0, 0, 0);
            this.sprites = sprites;
            scale = Math.max(0.1f, c.getAlpha() * 255f / 128f);
            xd = dx;
            yd = dy;
            zd = dz;
            setColor(c.getRed(), c.getGreen(), c.getBlue());
            hasPhysics = false;
        }

        float life(float partial) {
            return Mth.clamp((age + partial) / lifetime, 0f, 1f);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    public static final class Spark extends Colored {
        private final float size0;

        Spark(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            friction = 0.86f;
            gravity = 0.12f;
            lifetime = 12 + random.nextInt(12);
            size0 = quadSize = (0.06f + random.nextFloat() * 0.07f) * scale;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            float l = (float) age / lifetime;
            alpha = l < 0.6f ? 1f : 1f - (l - 0.6f) / 0.4f;
        }

        @Override
        public float getQuadSize(float partial) {
            return size0 * (1f - 0.5f * life(partial));
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    public static final class Glyph extends Colored {
        private final float sway;

        Glyph(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            friction = 0.9f;
            gravity = -0.004f;
            lifetime = 28 + random.nextInt(16);
            quadSize = (0.1f + random.nextFloat() * 0.06f) * scale;
            sway = (random.nextFloat() - 0.5f) * 0.12f;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            oRoll = roll;
            roll += sway;
            float l = (float) age / lifetime;
            alpha = l < 0.2f ? l / 0.2f : l > 0.6f ? 1f - (l - 0.6f) / 0.4f : 1f;
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    /** Ударная волна: кольцо лежит на земле (рисуется сверху и снизу), радиус растёт до dx. */
    public static final class Ring extends Colored {
        private static final Quaternionf FLAT = new Quaternionf().rotationX(-Mth.HALF_PI), FLAT_BACK = new Quaternionf().rotationX(Mth.HALF_PI);
        private final float radius;

        Ring(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, 0, 0, 0, sprites, c);
            radius = (float) Math.max(0.5, dx);
            lifetime = 12 + (int) (radius * 2);
            gravity = 0f;
            friction = 1f;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            alpha = 1f - (float) age / lifetime;
        }

        @Override
        public float getQuadSize(float partial) {
            float l = life(partial);
            return radius * (1f - (1f - l) * (1f - l)) * 1.12f + 0.1f;
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            renderRotatedQuad(buffer, camera, FLAT, partial);
            renderRotatedQuad(buffer, camera, FLAT_BACK, partial);
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    /**
     * Магический круг (п. 4.61): рунный круг, повёрнутый лицом по направлению (dx, dy, dz) — длина задаёт радиус.
     * Раскрывается за треть жизни, медленно вращается (у каждого — в свою сторону) и тает; виден с обеих сторон.
     */
    public static final class Circle extends Colored {
        private final Quaternionf facing;
        private final float radius, spin, opacity;

        Circle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, 0, 0, 0, sprites, c);
            org.joml.Vector3f n = new org.joml.Vector3f((float) dx, (float) dy, (float) dz);
            float len = n.length();
            radius = Math.max(0.2f, len);
            if (len < 1e-4f) n.set(0, 1, 0);
            else n.div(len);
            facing = new Quaternionf().rotationTo(new org.joml.Vector3f(0, 0, 1), n);
            lifetime = 20 + (int) (radius * 8);
            spin = (random.nextBoolean() ? 1 : -1) * (0.05f + random.nextFloat() * 0.04f);
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            gravity = 0f;
            friction = 1f;
            opacity = Math.min(1f, scale); // у круга альфа-канал цвета — непрозрачность
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            oRoll = roll;
            roll += spin;
            float l = (float) age / lifetime;
            alpha = opacity * (l < 0.12f ? l / 0.12f : l > 0.55f ? 1f - (l - 0.55f) / 0.45f : 1f);
        }

        @Override
        public float getQuadSize(float partial) {
            float l = life(partial), g = Math.min(1f, l / 0.3f);
            return radius * (1f - (1f - g) * (1f - g) * (1f - g)) * (1f + 0.1f * l);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            Quaternionf q = new Quaternionf(facing).rotateZ(Mth.lerp(partial, oRoll, roll));
            renderRotatedQuad(buffer, camera, q, partial);
            renderRotatedQuad(buffer, camera, q.rotateY(Mth.PI), partial);
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    public static final class Puff extends Colored {
        private final float size0;

        Puff(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            friction = 0.9f;
            gravity = -0.01f;
            lifetime = 18 + random.nextInt(14);
            size0 = quadSize = (0.25f + random.nextFloat() * 0.2f) * scale;
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            alpha = 0.85f * (1f - (float) age / lifetime);
        }

        @Override
        public float getQuadSize(float partial) {
            return size0 * (1f + 1.2f * life(partial));
        }
    }

    /**
     * Разряд и луч (п. 4.74): от точки до точки + (dx, dy, dz). Разряд — ломаная (середины смещаются поперёк, каждый
     * уровень вдвое меньше) с ответвлениями, каждые 2 такта бьёт заново — мерцает; луч — прямой. Рисуется лентами,
     * повёрнутыми к камере: широкое цветное свечение и узкое белое ядро, спрайт bolt гасит края. Размер в альфа-канале
     * цвета — толщина. Светится, живёт 8 тактов (луч — 7), к концу тает.
     */
    public static final class Bolt extends Colored {
        private final net.minecraft.world.phys.Vec3 span;
        private final boolean jagged;
        private final float width;
        private long seed;
        /** Отладка: во столько раз дольше живёт (сцена spells — окно в фоне рисует редко). */
        static int hold = 1;

        record Seg(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b, float w) {}

        public Bolt(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites,
                    ColorParticleOption c, boolean jagged) {
            super(level, x, y, z, 0, 0, 0, sprites, c);
            span = new net.minecraft.world.phys.Vec3(dx, dy, dz);
            this.jagged = jagged;
            xd = yd = zd = 0;
            width = scale;
            lifetime = (jagged ? 8 : 7) * hold;
            gravity = 0f;
            friction = 1f;
            seed = random.nextLong();
            pickSprite(sprites);
            setBoundingBox(new net.minecraft.world.phys.AABB(x, y, z, x + dx, y + dy, z + dz).inflate(1.0));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) {
                remove();
                return;
            }
            if (jagged && age % (2 * hold) == 0) seed = random.nextLong(); // молния бьёт заново
            float l = (float) age / lifetime;
            alpha = (1f - l * l) * (jagged ? 0.7f + 0.3f * random.nextFloat() : 1f);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            net.minecraft.world.phys.Vec3 a = new net.minecraft.world.phys.Vec3(x - cam.x, y - cam.y, z - cam.z), b = a.add(span);
            java.util.List<Seg> segs = new java.util.ArrayList<>();
            if (jagged) {
                net.minecraft.util.RandomSource r = net.minecraft.util.RandomSource.create(seed);
                split(a, b, Math.min(span.length() * 0.1, 0.9), 5, 1f, segs, r);
            } else {
                segs.add(new Seg(a, b, 1f));
            }
            // три слоя: широкий слабый ореол, цветное свечение, узкое почти белое ядро
            float halo = 0.42f * width, glow = 0.15f * width, core = 0.045f * width;
            float wr = Math.min(1f, rCol * 0.35f + 0.65f), wg = Math.min(1f, gCol * 0.35f + 0.65f), wb = Math.min(1f, bCol * 0.35f + 0.65f);
            for (Seg s : segs) ribbon(buffer, s.a(), s.b(), halo * s.w(), rCol, gCol, bCol, alpha * (jagged ? 0.16f : 0.22f));
            for (Seg s : segs) ribbon(buffer, s.a(), s.b(), glow * s.w(), rCol, gCol, bCol, alpha * (jagged ? 0.55f : 0.7f));
            for (Seg s : segs) ribbon(buffer, s.a(), s.b(), core * s.w(), wr, wg, wb, alpha);
        }

        /** Смещение середины (не дальше off поперёк), depth — уровни, каждый вдвое мельче; редкие ответвления потоньше. */
        private static void split(net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b, double off, int depth, float w,
                                  java.util.List<Seg> out, net.minecraft.util.RandomSource r) {
            if (depth == 0) {
                out.add(new Seg(a, b, w));
                return;
            }
            net.minecraft.world.phys.Vec3 d = b.subtract(a);
            net.minecraft.world.phys.Vec3[] p = SpellFx.basis(SpellFx.unit(d, new net.minecraft.world.phys.Vec3(0, 1, 0)));
            net.minecraft.world.phys.Vec3 mid = a.lerp(b, 0.5 + (r.nextDouble() - 0.5) * 0.2)
                    .add(p[0].scale((r.nextDouble() * 2 - 1) * off)).add(p[1].scale((r.nextDouble() * 2 - 1) * off));
            split(a, mid, off * 0.5, depth - 1, w, out, r);
            split(mid, b, off * 0.5, depth - 1, w, out, r);
            if (w >= 0.99f && depth >= 2 && depth <= 4 && r.nextFloat() < 0.4f) { // ответвление — вперёд, вбок не дальше 35°
                double len = d.length() * (0.3 + r.nextDouble() * 0.3);
                net.minecraft.world.phys.Vec3 dir = SpellFx.unit(b.subtract(mid), d).add(p[0].scale((r.nextDouble() * 2 - 1) * 0.7))
                        .add(p[1].scale((r.nextDouble() * 2 - 1) * 0.7));
                split(mid, mid.add(SpellFx.unit(dir, d).scale(len)), off * 0.4, depth - 2, w * 0.45f, out, r);
            }
        }

        /** Лента от a до b шириной 2·hw, повёрнутая к камере (камера — в нуле), с обеих сторон. */
        private void ribbon(VertexConsumer buf, net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b, float hw,
                            float r, float g, float bl, float al) {
            net.minecraft.world.phys.Vec3 seg = b.subtract(a), mid = a.add(b).scale(0.5);
            net.minecraft.world.phys.Vec3 n = seg.cross(mid);
            if (n.lengthSqr() < 1e-9) return;
            n = n.normalize().scale(hw);
            float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
            int light = 0xF000F0;
            vertex(buf, a.subtract(n), u0, v0, r, g, bl, al, light);
            vertex(buf, a.add(n), u0, v1, r, g, bl, al, light);
            vertex(buf, b.add(n), u1, v1, r, g, bl, al, light);
            vertex(buf, b.subtract(n), u1, v0, r, g, bl, al, light);
            vertex(buf, b.subtract(n), u1, v0, r, g, bl, al, light);
            vertex(buf, b.add(n), u1, v1, r, g, bl, al, light);
            vertex(buf, a.add(n), u0, v1, r, g, bl, al, light);
            vertex(buf, a.subtract(n), u0, v0, r, g, bl, al, light);
        }

        private static void vertex(VertexConsumer buf, net.minecraft.world.phys.Vec3 p, float u, float v, float r, float g, float b,
                                   float a, int light) {
            buf.addVertex((float) p.x, (float) p.y, (float) p.z).setUv(u, v).setColor(r, g, b, a).setLight(light);
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        /** Отсечение по видимости — по всему разряду, а не по точке начала (у квадратных частиц — квадрат вокруг неё). */
        @Override
        public net.minecraft.world.phys.AABB getRenderBoundingBox(float partialTicks) {
            return getBoundingBox().inflate(span.length() * 0.15);
        }
    }

    /**
     * Аддитивное смешивание (п. 4.76): цвет частицы прибавляется к фону — огонёк светится в темноте и не темнит
     * то, что за ним. Смешивание возвращает {@link MagicLight} после частиц.
     */
    public static final ParticleRenderType ADDITIVE = new ParticleRenderType() {
        @Override
        public com.mojang.blaze3d.vertex.BufferBuilder begin(com.mojang.blaze3d.vertex.Tesselator tesselator,
                                                             net.minecraft.client.renderer.texture.TextureManager textures) {
            com.mojang.blaze3d.systems.RenderSystem.depthMask(false);
            com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(0, net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_PARTICLES);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
            return tesselator.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.PARTICLE);
        }

        @Override
        public String toString() {
            return "ARCANUM_ADDITIVE";
        }
    };

    /**
     * Огонёк (п. 4.76): мягкое светящееся пятно с ярким ядром, аддитивно. Проявляется, летит со своей скоростью,
     * чуть дышит размером и мерцает (меняет кадр), гаснет. С нулевой скоростью — бродит, как светлячок.
     */
    public static final class Glow extends Colored {
        private final float size0, phase;
        private final boolean wander;

        Glow(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            wander = Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 1e-3;
            friction = wander ? 0.92f : 0.95f;
            gravity = 0f;
            lifetime = (int) ((28 + random.nextInt(26)) * Math.min(2f, 0.7f + scale * 0.35f) * (wander ? 1.8f : 1f));
            size0 = quadSize = (0.06f + random.nextFloat() * 0.05f) * scale;
            phase = random.nextFloat() * Mth.TWO_PI;
            alpha = 0f;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            if (wander) {
                xd += Mth.sin(age * 0.13f + phase) * 0.0035;
                yd += Mth.cos(age * 0.11f + phase * 1.7f) * 0.0025;
                zd += Mth.cos(age * 0.12f + phase * 0.6f) * 0.0035;
            }
            float l = (float) age / lifetime;
            alpha = l < 0.2f ? l / 0.2f : l > 0.6f ? (1f - l) / 0.4f : 1f;
            quadSize = size0 * (0.85f + 0.15f * Mth.sin(age * 0.45f + phase));
            if (random.nextInt(10) == 0) pickSprite(sprites);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ADDITIVE;
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }
    }

    /** Тонкий четырёхугольник a0-a1-b1-b0 (обе стороны) для лент частиц, своей шириной на каждом конце. */
    static void strip(VertexConsumer buf, net.minecraft.world.phys.Vec3 a0, net.minecraft.world.phys.Vec3 a1, net.minecraft.world.phys.Vec3 b1,
                      net.minecraft.world.phys.Vec3 b0, float u0, float u1, float v0, float v1, float r, float g, float b, float al) {
        net.minecraft.world.phys.Vec3[] q = {a0, a1, b1, b0};
        float[][] uv = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 4; i++) {
                int k = pass == 0 ? i : 3 - i;
                buf.addVertex((float) q[k].x, (float) q[k].y, (float) q[k].z).setUv(uv[k][0], uv[k][1]).setColor(r, g, b, al).setLight(0xF000F0);
            }
        }
    }

    /**
     * Серп Клинков ветра (п. 4.80): светящаяся дуга поперёк полёта — концы отогнуты назад и сужаются, как у месяца;
     * летит от точки на (dx, dy, dz) со скоростью {@link arcanum.staff.BattleSigils#BLADE_SPEED} (как серп на сервере),
     * оставляя искры у кончиков и клубы ветра, в конце рассыпается. Три слоя: ореол, цвет, светлое ядро.
     */
    public static final class Crescent extends Colored {
        private final net.minecraft.world.phys.Vec3 origin, dir, side, up;
        private final double len;
        private boolean popped;
        /** Отладка: во столько раз медленнее летит (сцена spells — окно в фоне рисует редко). */
        static int hold = 1;

        Crescent(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, 0, 0, 0, sprites, c);
            origin = new net.minecraft.world.phys.Vec3(x, y, z);
            net.minecraft.world.phys.Vec3 span = new net.minecraft.world.phys.Vec3(dx, dy, dz);
            len = span.length();
            dir = len < 1e-4 ? new net.minecraft.world.phys.Vec3(0, 0, 1) : span.scale(1 / len);
            net.minecraft.world.phys.Vec3 s = dir.cross(new net.minecraft.world.phys.Vec3(0, 1, 0));
            side = s.lengthSqr() < 1e-4 ? new net.minecraft.world.phys.Vec3(1, 0, 0) : s.normalize();
            up = side.cross(dir).normalize();
            xd = yd = zd = 0;
            gravity = 0f;
            friction = 1f;
            lifetime = (int) Math.ceil(len / arcanum.staff.BattleSigils.BLADE_SPEED * hold) + 5 * hold;
            alpha = 0f;
            pickSprite(sprites);
            setBoundingBox(new net.minecraft.world.phys.AABB(x, y, z, x + dx, y + dy, z + dz).inflate(1.6));
        }

        private net.minecraft.world.phys.Vec3 at(double d) {
            return origin.add(dir.scale(Math.min(len, d)));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) {
                remove();
                return;
            }
            double d = age * arcanum.staff.BattleSigils.BLADE_SPEED / hold;
            net.minecraft.world.phys.Vec3 p = at(d);
            x = p.x;
            y = p.y;
            z = p.z;
            boolean flying = d < len;
            alpha = flying ? Math.min(1f, age / 2f) : Math.max(0f, alpha - 0.25f);
            float rr = 0.95f * scale;
            if (flying) {
                for (int k = -1; k <= 1; k += 2) { // искры срываются с кончиков
                    net.minecraft.world.phys.Vec3 tip = p.add(side.scale(k * rr * 0.92)).add(up.scale(-rr * 0.3)).add(dir.scale(-rr * 0.5));
                    WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), WorldFx.lighter(colorRgb()), tip, dir.scale(-0.05).add(WorldFx.jitter(random, 0.02)), 0.9f);
                }
                if (age % 2 == 0) WorldFx.spawn(level, arcanum.core.Reg.PUFF_FX.get(), 0xE8F6EE, p.add(dir.scale(-0.6)), dir.scale(0.02), 0.6f);
            } else if (!popped) {
                popped = true;
                for (int i = 0; i < 10; i++) WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : colorRgb(), p, WorldFx.jitter(random, 0.18), 1.2f);
                for (int i = 0; i < 3; i++) WorldFx.spawn(level, arcanum.core.Reg.PUFF_FX.get(), 0xE8F6EE, p.add(WorldFx.jitter(random, 0.3)), WorldFx.jitter(random, 0.03), 0.8f);
                level.addParticle(net.minecraft.core.particles.ParticleTypes.SMALL_GUST, p.x, p.y, p.z, 0, 0, 0);
            }
        }

        private int colorRgb() {
            return ((int) (rCol * 255) << 16) | ((int) (gCol * 255) << 8) | (int) (bCol * 255);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            if (alpha <= 0.01f) return;
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            net.minecraft.world.phys.Vec3 c = new net.minecraft.world.phys.Vec3(Mth.lerp(partial, xo, x) - cam.x, Mth.lerp(partial, yo, y) - cam.y,
                    Mth.lerp(partial, zo, z) - cam.z);
            float rr = 1.1f * scale, w = 0.3f * scale;
            int n = 16;
            double max = 1.25;
            net.minecraft.world.phys.Vec3[] pts = new net.minecraft.world.phys.Vec3[n + 1];
            float[] hw = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                double th = -max + 2 * max * i / n;
                pts[i] = c.add(side.scale(rr * Math.sin(th))).add(up.scale(rr * (Math.cos(th) - 1) * 0.45))
                        .add(dir.scale(-rr * (1 - Math.cos(th)) * 0.7));
                double f = th / max;
                hw[i] = (float) (w * Math.pow(Math.max(0, 1 - f * f), 0.8));
            }
            float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
            float wr = Math.min(1f, rCol * 0.3f + 0.7f), wg = Math.min(1f, gCol * 0.3f + 0.7f), wb = Math.min(1f, bCol * 0.3f + 0.7f);
            float[][] layers = {{2.4f, 0.3f}, {1.1f, 0.85f}, {0.5f, 1f}};
            for (int L = 0; L < layers.length; L++) {
                for (int i = 0; i < n; i++) {
                    net.minecraft.world.phys.Vec3 a = pts[i], b = pts[i + 1], seg = b.subtract(a);
                    net.minecraft.world.phys.Vec3 nn = seg.cross(a.add(b).scale(0.5));
                    if (nn.lengthSqr() < 1e-9) continue;
                    nn = nn.normalize();
                    net.minecraft.world.phys.Vec3 na = nn.scale(hw[i] * layers[L][0]), nb = nn.scale(hw[i + 1] * layers[L][0]);
                    boolean core = L == 2;
                    strip(buffer, a.subtract(na), a.add(na), b.add(nb), b.subtract(nb), u0, u1, v0, v1, core ? wr : rCol, core ? wg : gCol,
                            core ? wb : bCol, alpha * layers[L][1]);
                }
            }
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        @Override
        public net.minecraft.world.phys.AABB getRenderBoundingBox(float partialTicks) {
            return getBoundingBox();
        }
    }

    /**
     * Камень Звездопада (п. 4.80): вращающийся куб с текстурой блока магмы летит от точки на (dx, dy, dz) за
     * {@link arcanum.staff.BattleSigils#METEOR_FALL} тиков с разгоном; за ним — пламя, дым, искры лавы и огненный
     * ореол из аддитивных огоньков. Удар рисует отклик IMPACT, который сервер шлёт в тот же тик.
     */
    public static final class Meteor extends Particle {
        private final net.minecraft.world.phys.Vec3 origin, span;
        private final net.minecraft.client.renderer.texture.TextureAtlasSprite rock;
        private final org.joml.Vector3f axis;
        private final int glow;
        /** Отладка: во столько раз медленнее падает. */
        static int hold = 1;

        Meteor(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z);
            origin = new net.minecraft.world.phys.Vec3(x, y, z);
            span = new net.minecraft.world.phys.Vec3(dx, dy, dz);
            lifetime = arcanum.staff.BattleSigils.METEOR_FALL * hold;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            rock = net.minecraft.client.Minecraft.getInstance().getBlockRenderer().getBlockModelShaper()
                    .getParticleIcon(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK.defaultBlockState());
            axis = new org.joml.Vector3f(random.nextFloat() - 0.5f, 1f, random.nextFloat() - 0.5f).normalize();
            glow = ((int) (c.getRed() * 255) << 16) | ((int) (c.getGreen() * 255) << 8) | (int) (c.getBlue() * 255);
            setBoundingBox(new net.minecraft.world.phys.AABB(origin, origin.add(span)).inflate(3));
        }

        private net.minecraft.world.phys.Vec3 at(float t) {
            float f = (float) Math.pow(Mth.clamp(t, 0f, 1f), 1.35);
            return origin.add(span.scale(f));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) {
                remove();
                return;
            }
            net.minecraft.world.phys.Vec3 p = at((float) age / lifetime), back = span.normalize().scale(-1);
            x = p.x;
            y = p.y;
            z = p.z;
            for (int i = 0; i < 3; i++) {
                net.minecraft.world.phys.Vec3 j = p.add(WorldFx.jitter(random, 0.35));
                level.addParticle(net.minecraft.core.particles.ParticleTypes.FLAME, j.x, j.y, j.z, back.x * 0.08, back.y * 0.08, back.z * 0.08);
            }
            net.minecraft.world.phys.Vec3 tail = p.add(back.scale(0.8));
            level.addParticle(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, tail.x, tail.y, tail.z, back.x * 0.05, 0.02, back.z * 0.05);
            if (age % 2 == 0) level.addParticle(net.minecraft.core.particles.ParticleTypes.LAVA, p.x, p.y, p.z, 0, 0, 0);
            MagicLight.glow(level, glow, p.x, p.y, p.z, 0, 0, 0, 2.6f);
            MagicLight.glow(level, 0xFFE070, tail.x, tail.y, tail.z, back.x * 0.03, back.y * 0.03, back.z * 0.03, 1.8f);
            WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), 0xFFD070, p, back.scale(0.12).add(WorldFx.jitter(random, 0.08)), 1.3f);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            float cx = (float) (Mth.lerp(partial, xo, x) - cam.x), cy = (float) (Mth.lerp(partial, yo, y) - cam.y),
                    cz = (float) (Mth.lerp(partial, zo, z) - cam.z);
            Quaternionf q = new Quaternionf().rotateAxis((age + partial) * 0.32f, axis.x, axis.y, axis.z);
            float s = 0.5f;
            float u0 = rock.getU0(), u1 = rock.getU1(), v0 = rock.getV0(), v1 = rock.getV1();
            float[][][] faces = {
                    {{-1, -1, -1}, {-1, 1, -1}, {1, 1, -1}, {1, -1, -1}}, {{1, -1, 1}, {1, 1, 1}, {-1, 1, 1}, {-1, -1, 1}},
                    {{-1, -1, 1}, {-1, 1, 1}, {-1, 1, -1}, {-1, -1, -1}}, {{1, -1, -1}, {1, 1, -1}, {1, 1, 1}, {1, -1, 1}},
                    {{-1, 1, -1}, {-1, 1, 1}, {1, 1, 1}, {1, 1, -1}}, {{-1, -1, 1}, {-1, -1, -1}, {1, -1, -1}, {1, -1, 1}}};
            float[][] uv = {{u0, v1}, {u0, v0}, {u1, v0}, {u1, v1}};
            org.joml.Vector3f v = new org.joml.Vector3f();
            for (float[][] f : faces) {
                for (int pass = 0; pass < 2; pass++) {
                    for (int i = 0; i < 4; i++) {
                        int k = pass == 0 ? i : 3 - i;
                        q.transform(v.set(f[k][0] * s, f[k][1] * s, f[k][2] * s));
                        buffer.addVertex(cx + v.x, cy + v.y, cz + v.z).setUv(uv[k][0], uv[k][1]).setColor(1f, 1f, 1f, 1f).setLight(0xF000F0);
                    }
                }
            }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.TERRAIN_SHEET;
        }

        @Override
        public net.minecraft.world.phys.AABB getRenderBoundingBox(float partialTicks) {
            return getBoundingBox();
        }
    }

    /**
     * След клинка (п. 4.81): светящаяся дуга, которая за sweep тиков проходит от одного края до другого — у головы ярче
     * и шире, к началу тает, — затем гаснет целиком. Неподвижна в мире; добавляется прямо в движок частиц (без типа).
     * Точки дуги: середина c, вдоль d — радиус · sin, поперёк d в плоскости экрана (к верху) — дуга, вперёд по f —
     * немного вглубь (дуга обнимает цель): от первого лица след виден дугой, а не ребром.
     */
    public static final class Slash extends TextureSheetParticle {
        private final net.minecraft.world.phys.Vec3 c, f, d, e;
        private final float radius;
        private final int sweep;
        /** Отладка (сцена hands): голова последнего следа заморожена на этой доле пути (−1 — нет), он не гаснет. */
        static float freeze = -1f;
        private static Slash frozen;

        public Slash(ClientLevel level, net.minecraft.world.phys.Vec3 c, net.minecraft.world.phys.Vec3 f, net.minecraft.world.phys.Vec3 d,
                     float radius, int rgb, int sweep) {
            super(level, c.x, c.y, c.z);
            this.c = c;
            this.f = f;
            this.d = d;
            net.minecraft.world.phys.Vec3 bend = f.cross(d);
            bend = bend.lengthSqr() < 1e-6 ? new net.minecraft.world.phys.Vec3(0, 1, 0) : bend.normalize();
            // дуга выгибается вверх (у вертикального следа топора — вбок, в сторону удара)
            this.e = bend.y < -1e-3 ? bend.scale(-1) : bend;
            this.radius = radius;
            this.sweep = Math.max(1, sweep);
            if (freeze >= 0f) frozen = this;
            lifetime = this.sweep + 6;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(sprite());
            setBoundingBox(new net.minecraft.world.phys.AABB(c, c).inflate(radius + 0.6));
        }

        /** Спрайт ленты — из атласа частиц (он не в наборе атласов моделей: берём у менеджера текстур). */
        private static net.minecraft.client.renderer.texture.TextureAtlasSprite sprite() {
            var tex = net.minecraft.client.Minecraft.getInstance().getTextureManager()
                    .getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_PARTICLES);
            return ((net.minecraft.client.renderer.texture.TextureAtlas) tex).getSprite(arcanum.ArcanumMod.rl("bolt_0"));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (freeze >= 0f && frozen == this) return;
            if (age++ >= lifetime) remove();
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float t = age + partial;
            float head = Mth.clamp(t / sweep, 0f, 1f);
            head = 1f - (1f - head) * (1f - head);
            float fade = t <= sweep ? 1f : Math.max(0f, 1f - (t - sweep) / (lifetime - sweep));
            if (freeze >= 0f && frozen == this) {
                head = freeze;
                fade = 1f;
            }
            if (fade <= 0.01f || head <= 0.01f) return;
            net.minecraft.world.phys.Vec3 cc = c.subtract(camera.getPosition());
            double th0 = 1.3, thh = th0 - 2.6 * head;
            int n = 18;
            net.minecraft.world.phys.Vec3[] pts = new net.minecraft.world.phys.Vec3[n + 1];
            float[] al = new float[n + 1], hw = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                double th = th0 + (thh - th0) * i / n;
                float q = (float) i / n;
                pts[i] = cc.add(d.scale(radius * Math.sin(th))).add(e.scale(radius * (Math.cos(th) - 0.3) * 0.38))
                        .add(f.scale(radius * Math.cos(th) * 0.3));
                al[i] = (float) Math.pow(q, 1.4);
                hw[i] = radius * 0.16f * (0.25f + 0.75f * q);
            }
            float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
            float wr = Math.min(1f, rCol * 0.3f + 0.7f), wg = Math.min(1f, gCol * 0.3f + 0.7f), wb = Math.min(1f, bCol * 0.3f + 0.7f);
            float[][] layers = {{1.9f, 0.3f}, {1.0f, 0.75f}, {0.35f, 1f}};
            for (int L = 0; L < layers.length; L++) {
                boolean core = L == 2;
                for (int i = 0; i < n; i++) {
                    net.minecraft.world.phys.Vec3 a = pts[i], b = pts[i + 1], nn = b.subtract(a).cross(a.add(b).scale(0.5));
                    if (nn.lengthSqr() < 1e-9) continue;
                    nn = nn.normalize();
                    net.minecraft.world.phys.Vec3 na = nn.scale(hw[i] * layers[L][0]), nb = nn.scale(hw[i + 1] * layers[L][0]);
                    float alpha = (al[i] + al[i + 1]) * 0.5f * fade * layers[L][1];
                    strip(buffer, a.subtract(na), a.add(na), b.add(nb), b.subtract(nb), u0, u1, v0, v1, core ? wr : rCol, core ? wg : gCol,
                            core ? wb : bCol, alpha);
                }
            }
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
        public net.minecraft.world.phys.AABB getRenderBoundingBox(float partialTicks) {
            return getBoundingBox();
        }
    }

    @FunctionalInterface
    public interface Factory {
        Particle create(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c);
    }

    public record Provider(SpriteSet sprites, Factory factory) implements ParticleProvider<ColorParticleOption> {
        @Override
        public Particle createParticle(ColorParticleOption type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return factory.create(level, x, y, z, dx, dy, dz, sprites, type);
        }
    }
}
