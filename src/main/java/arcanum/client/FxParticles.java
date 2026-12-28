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

        /**
         * Вплотную к глазам частица тает (п. 4.120), иначе в бою вспышка в полушаге закрывала весь экран: видна целиком,
         * пока занимает меньше {@link #NEAR_FULL} (полуразмер к расстоянию), и пропадает к {@link #NEAR_GONE}.
         */
        float near(Camera camera, float partial, float half) {
            var eye = camera.getPosition();
            double dx = Mth.lerp(partial, xo, x) - eye.x, dy = Mth.lerp(partial, yo, y) - eye.y, dz = Mth.lerp(partial, zo, z) - eye.z;
            return nearFade(half, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float f = near(camera, partial, getQuadSize(partial)), was = alpha;
            if (f <= 0f) return;
            alpha = was * f;
            super.render(buffer, camera, partial);
            alpha = was;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** Полуразмер частицы к расстоянию до глаз: до NEAR_FULL видна вся, от NEAR_GONE не рисуется (п. 4.120). */
    static final float NEAR_FULL = 0.12f, NEAR_GONE = 0.42f;

    public static float nearFade(float half, double distance) {
        float k = Mth.clamp((float) (half / Math.max(1e-3, distance) - NEAR_FULL) / (NEAR_GONE - NEAR_FULL), 0f, 1f);
        return 1f - k * k * (3f - 2f * k);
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
            return size0 * 1.35f * (1f - 0.5f * life(partial));
        }

        /** В полёте искра вытягивается в штрих вдоль движения (п. 4.119), замедлившись — снова круглая. */
        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            org.joml.Vector3f v = new org.joml.Vector3f((float) (x - xo), (float) (y - yo), (float) (z - zo));
            org.joml.Vector3f look = camera.getLookVector();
            v.sub(new org.joml.Vector3f(look).mul(v.dot(look)));
            float speed = v.length(), size = getQuadSize(partial), stretch = 1f + Math.min(2.4f, speed * 16f);
            if (speed < 0.012f) {
                super.render(buffer, camera, partial);
                return;
            }
            v.div(speed);
            org.joml.Vector3f side = new org.joml.Vector3f(v).cross(look).normalize();
            var eye = camera.getPosition();
            float cx = (float) (Mth.lerp(partial, xo, x) - eye.x), cy = (float) (Mth.lerp(partial, yo, y) - eye.y), cz = (float) (Mth.lerp(partial, zo, z) - eye.z);
            float a = size * stretch, b = size / Mth.sqrt(stretch);
            float fade = nearFade(a, Math.sqrt(cx * cx + cy * cy + cz * cz)), was = alpha;
            if (fade <= 0f) return;
            alpha = was * fade;
            int light = getLightColor(partial);
            streak(buffer, cx, cy, cz, v, side, a, -b, getU1(), getV1(), light);
            streak(buffer, cx, cy, cz, v, side, a, b, getU1(), getV0(), light);
            streak(buffer, cx, cy, cz, v, side, -a, b, getU0(), getV0(), light);
            streak(buffer, cx, cy, cz, v, side, -a, -b, getU0(), getV1(), light);
            alpha = was;
        }

        private void streak(VertexConsumer buffer, float cx, float cy, float cz, org.joml.Vector3f v, org.joml.Vector3f s, float a, float b, float u, float w, int light) {
            buffer.addVertex(cx + v.x * a + s.x * b, cy + v.y * a + s.y * b, cz + v.z * a + s.z * b).setUv(u, w).setColor(rCol, gCol, bCol, alpha).setLight(light);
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
            sway = (random.nextFloat() - 0.5f) * 0.07f;
            roll = oRoll = (random.nextFloat() - 0.5f) * 0.7f;
            pickSprite(sprites);
        }

        /** Знак распускается с лёгким перелётом и к концу чуть вырастает, тая. */
        @Override
        public float getQuadSize(float partial) {
            float l = life(partial), in = Math.min(1f, l / 0.22f), back = 1f - (1f - in) * (1f - in) * (1f - in);
            return quadSize * 1.15f * (back + 0.18f * Mth.sin(in * Mth.PI) + 0.15f * l);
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

    private static int laid;

    /** Плоские круги ложатся стопкой: на одной высоте они спорили, кто выше, и волна из многих колец шла гребёнкой (п. 4.148). */
    private static double lift() {
        return (laid = (laid + 1) % 40) * 0.0015;
    }

    /** Ударная волна: кольцо лежит на земле (рисуется сверху и снизу), радиус растёт до dx. */
    public static final class Ring extends Colored {
        private static final Quaternionf FLAT = new Quaternionf().rotationX(-Mth.HALF_PI), FLAT_BACK = new Quaternionf().rotationX(Mth.HALF_PI);
        private final float radius;

        Ring(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y + lift(), z, 0, 0, 0, sprites, c);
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
            double up = lift();
            setPos(x + n.x * up, y + n.y * up, z + n.z * up);
            xo = this.x;
            yo = this.y;
            zo = this.z;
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
        private final float size0, spin;

        Puff(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            friction = 0.9f;
            gravity = -0.01f;
            lifetime = 18 + random.nextInt(14);
            size0 = quadSize = (0.25f + random.nextFloat() * 0.2f) * scale;
            roll = oRoll = (random.nextFloat() - 0.5f) * 1.2f; // свет на клубе сверху — вверх ногами его не переворачивать
            spin = (random.nextFloat() - 0.5f) * 0.05f;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            alpha = 0.85f * (1f - (float) age / lifetime);
            oRoll = roll;
            roll += spin;
        }

        @Override
        public float getQuadSize(float partial) {
            return size0 * (1f + 1.2f * life(partial));
        }

        /** Клуб, что зашёл в стену, светится как воздух рядом: внутри блока света нет, и он становился чёрным. */
        @Override
        public int getLightColor(float partial) {
            var pos = net.minecraft.core.BlockPos.containing(x, y, z);
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isSolidRender(level, pos)) return super.getLightColor(partial);
            int block = 0, sky = 0;
            for (var side : net.minecraft.core.Direction.values()) {
                int l = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, pos.relative(side));
                block = Math.max(block, l & 0xFFFF);
                sky = Math.max(sky, l >>> 16);
            }
            return sky << 16 | block;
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
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            if (!Shaders.on()) {
                super.render(buffer, camera, partial);
                return;
            }
            float r = rCol, g = gCol, b = bCol, a = alpha;
            setColor(r * Shaders.DIM, g * Shaders.DIM, b * Shaders.DIM);
            alpha = Math.min(a, Shaders.SOLID);
            super.render(buffer, camera, partial);
            setColor(r, g, b);
            alpha = a;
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

    /**
     * Вспышка света (п. 4.126) вместо ванильных FLASH и EXPLOSION: те рисовались белым квадратным куполом и серым пиксельным
     * диском. Аддитивное мягкое пятно своего цвета разгорается за тик и гаснет; half — полуразмер в блоках.
     */
    public static final class Flare extends TextureSheetParticle {
        private final float half;

        Flare(ClientLevel level, double x, double y, double z, int rgb, float half, int life) {
            super(level, x, y, z);
            this.half = half;
            lifetime = life;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            var tex = net.minecraft.client.Minecraft.getInstance().getTextureManager()
                    .getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_PARTICLES);
            setSprite(((net.minecraft.client.renderer.texture.TextureAtlas) tex).getSprite(arcanum.ArcanumMod.rl("flare_0")));
        }

        @Override
        public float getQuadSize(float partial) {
            float l = Mth.clamp((age + partial) / lifetime, 0f, 1f);
            return half * (0.6f + 0.4f * Mth.sqrt(l));
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float l = Mth.clamp((age + partial) / lifetime, 0f, 1f), size = getQuadSize(partial);
            alpha = (1f - l) * (1f - l) * nearFade(size, camera.getPosition().distanceTo(new net.minecraft.world.phys.Vec3(x, y, z)));
            if (alpha <= 0.01f) return;
            // сила — в цвете: по прозрачности игра отрезала бы слабый край, и гаснущая вспышка сжималась бы диском (п. 4.149)
            float r = rCol, g = gCol, b = bCol, f = alpha * (Shaders.on() ? Shaders.DIM : 1f);
            setColor(r * f, g * f, b * f);
            alpha = Shaders.SOLID;
            super.render(buffer, camera, partial);
            setColor(r, g, b);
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

    /** Цветной ореол и белое ядро; size — полуразмер ореола в блоках. */
    static void flare(ClientLevel level, int rgb, double x, double y, double z, float size) {
        var engine = net.minecraft.client.Minecraft.getInstance().particleEngine;
        engine.add(new Flare(level, x, y, z, rgb, size, 9));
        engine.add(new Flare(level, x, y, z, 0xFFFFFF, size * 0.45f, 6));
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
            net.minecraft.world.phys.Vec3 p = at((float) age / lifetime); // огонь, дым и угли рисует SigilFx (п. 4.131)
            x = p.x;
            y = p.y;
            z = p.z;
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
     * Росчерк укола (п. 4.129): тонкая полоса света бежит от руки к острию и гаснет с хвоста. Лента всегда повёрнута к
     * камере, к обоим концам сходит на нет.
     */
    public static final class Pierce extends TextureSheetParticle {
        private final net.minecraft.world.phys.Vec3 a, b;
        private final int run;

        public Pierce(ClientLevel level, net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b, int rgb, int run) {
            super(level, a.x, a.y, a.z);
            this.a = a;
            this.b = b;
            this.run = Math.max(1, run);
            lifetime = this.run + 5;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(Slash.sprite());
            setBoundingBox(new net.minecraft.world.phys.AABB(a, b).inflate(0.3));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) remove();
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float t = age + partial;
            float head = Mth.clamp(t / run, 0f, 1f);
            head = 1f - (1f - head) * (1f - head);
            float tail = Mth.clamp((t - run * 0.5f) / (lifetime - run * 0.5f), 0f, 1f);
            if (head - tail < 0.02f) return;
            net.minecraft.world.phys.Vec3 cam = camera.getPosition(), dir = b.subtract(a);
            int n = 8;
            float wr = Math.min(1f, rCol * 0.3f + 0.7f), wg = Math.min(1f, gCol * 0.3f + 0.7f), wb = Math.min(1f, bCol * 0.3f + 0.7f);
            float[][] layers = {{1.7f, 0.2f}, {0.9f, 0.5f}, {0.32f, 0.85f}};
            for (float[] layer : layers) {
                boolean core = layer == layers[2];
                net.minecraft.world.phys.Vec3 pp = null, pn = null;
                float pa = 0f;
                for (int i = 0; i <= n; i++) {
                    float q = (float) i / n, body = Mth.sin(q * Mth.PI) * (0.35f + 0.65f * q);
                    net.minecraft.world.phys.Vec3 at = a.add(dir.scale(Mth.lerp(q, tail, head))).subtract(cam);
                    net.minecraft.world.phys.Vec3 side = dir.cross(at);
                    side = side.lengthSqr() < 1e-8 ? net.minecraft.world.phys.Vec3.ZERO : side.normalize().scale(0.085 * body * layer[0]);
                    float alpha = body * layer[1] * (1f - tail * 0.6f);
                    if (pp != null) {
                        strip(buffer, pp.subtract(pn), pp.add(pn), at.add(side), at.subtract(side), getU0(), getU1(), getV0(), getV1(),
                                core ? wr : rCol, core ? wg : gCol, core ? wb : bCol, (alpha + pa) * 0.5f);
                    }
                    pp = at;
                    pn = side;
                    pa = alpha;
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
            this(level, c, f, d, radius, rgb, sweep, false);
        }

        /** under — дуга выгибается вниз: вторая половина оборота (п. 4.129). */
        public Slash(ClientLevel level, net.minecraft.world.phys.Vec3 c, net.minecraft.world.phys.Vec3 f, net.minecraft.world.phys.Vec3 d,
                     float radius, int rgb, int sweep, boolean under) {
            super(level, c.x, c.y, c.z);
            this.c = c;
            this.f = f;
            this.d = d;
            net.minecraft.world.phys.Vec3 bend = f.cross(d);
            bend = bend.lengthSqr() < 1e-6 ? new net.minecraft.world.phys.Vec3(0, 1, 0) : bend.normalize();
            // дуга выгибается вверх (у вертикального следа топора — вбок, в сторону удара)
            this.e = bend.y < -1e-3 != under ? bend.scale(-1) : bend;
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
        static net.minecraft.client.renderer.texture.TextureAtlasSprite sprite() {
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
            double th0 = 1.05, thh = th0 - 2.1 * head;   // п. 4.107: дуга короче
            int n = 18;
            net.minecraft.world.phys.Vec3[] pts = new net.minecraft.world.phys.Vec3[n + 1];
            float[] al = new float[n + 1], hw = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                double th = th0 + (thh - th0) * i / n;
                float q = (float) i / n;
                pts[i] = cc.add(d.scale(radius * Math.sin(th))).add(e.scale(radius * (Math.cos(th) - 0.3) * 0.38))
                        .add(f.scale(radius * Math.cos(th) * 0.3));
                al[i] = (float) Math.pow(q, 1.4);
                hw[i] = radius * 0.085f * (0.2f + 0.8f * q);   // п. 4.107: след тоньше — не лента, а росчерк
            }
            float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
            float wr = Math.min(1f, rCol * 0.3f + 0.7f), wg = Math.min(1f, gCol * 0.3f + 0.7f), wb = Math.min(1f, bCol * 0.3f + 0.7f);
            float[][] layers = {{1.8f, 0.2f}, {0.95f, 0.55f}, {0.32f, 0.9f}};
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

    /** Лента от a до b шириной 2·hw, повёрнутая к камере (камера — в нуле), сплошного цвета (середина спрайта). */
    static void band(VertexConsumer buf, net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b, double hw, float u, float v,
                     float r, float g, float bl, float al) {
        net.minecraft.world.phys.Vec3 n = b.subtract(a).cross(a.add(b).scale(0.5));
        if (n.lengthSqr() < 1e-9) return;
        n = n.normalize().scale(hw);
        strip(buf, a.subtract(n), a.add(n), b.add(n), b.subtract(n), u, u, v, v, r, g, bl, al);
    }

    /**
     * Стена звука органа (п. 4.97): светящийся лист поперёк дорожки — внизу ярко, кверху тает (прозрачность по вершинам,
     * без ступеней). Едет с фронтом волны ({@link arcanum.boss.logic.BossMath#ORGAN_SPEED} за тик) и живёт до
     * следующей посылки — стена одна. Раньше её рисовали ленты BEAM поперёк дорожки на трёх высотах: каждая жила 7
     * тиков, и за волной оставалась «лесенка» из перекладин.
     */
    public static final class OrganWall extends TextureSheetParticle {
        private final double half, ax, az;

        public OrganWall(ClientLevel level, net.minecraft.world.phys.Vec3 at, net.minecraft.world.phys.Vec3 d, double half, int rgb) {
            super(level, at.x, at.y, at.z);
            this.half = half;
            ax = d.z;
            az = -d.x;
            xd = d.x * arcanum.boss.logic.BossMath.ORGAN_SPEED;
            zd = d.z * arcanum.boss.logic.BossMath.ORGAN_SPEED;
            yd = 0;
            lifetime = 3;
            gravity = 0f;
            friction = 1f;
            hasPhysics = false;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(StrikeFx.sprite(StrikeFx.SOFT));
            setBoundingBox(new net.minecraft.world.phys.AABB(at, at).inflate(half + 5, 3, half + 5));
        }

        /** Свой шаг: Particle.move ставит y по низу рамки (а рамка у нас с запасом) — стена бы провалилась под пол. */
        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age++ >= lifetime) {
                remove();
                return;
            }
            x += xd;
            z += zd;
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, fade = Math.max(0f, 1f - t / (lifetime + 1));
            if (fade <= 0.01f) return;
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            double cx = Mth.lerp(partial, xo, x) - cam.x, cy = Mth.lerp(partial, yo, y) - cam.y, cz = Mth.lerp(partial, zo, z) - cam.z;
            float wr = Math.min(1f, rCol * 0.4f + 0.6f), wg = Math.min(1f, gCol * 0.4f + 0.6f), wb = Math.min(1f, bCol * 0.4f + 0.6f);
            // лист: от пола до 2,8, низ 0,55 → верх 0; у пола — светлая кромка 0,5 блока (тоже тает кверху)
            sheet(buf, cx, cy, cz, 2.8, rCol, gCol, bCol, 0.55f * fade);
            sheet(buf, cx, cy, cz, 0.6, wr, wg, wb, 0.8f * fade);
        }

        /** Лист от пола до up; кверху тает за счёт рисунка (верхняя половина ореола, {@link StrikeFx#glow}). */
        private void sheet(VertexConsumer buf, double cx, double cy, double cz, double up, float r, float g, float b, float a) {
            double[][] q = {{cx - ax * half, cy, cz - az * half}, {cx + ax * half, cy, cz + az * half},
                    {cx + ax * half, cy + up, cz + az * half}, {cx - ax * half, cy + up, cz - az * half}};
            float u = sprite.getU(0.5f), low = sprite.getV(0.5f), top = sprite.getV(0.996f);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < 4; i++) {
                    int k = pass == 0 ? i : 3 - i;
                    buf.addVertex((float) q[k][0], (float) q[k][1], (float) q[k][2]).setUv(u, k < 2 ? low : top).setColor(r, g, b, a).setLight(0xF000F0);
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

    /**
     * Нить прялки Ткача (п. 4.98): из середины по полу на длину len. warn тиков тлеет на стартовом угле (и чуть впереди
     * светится дуга — куда пойдёт), потом за sweep тиков обходит круг. Рисуется каждый кадр одна — веера лучей от
     * середины нет; за кончиком по краю тает дуга, на кончике — искры и огоньки.
     */
    public static final class Reel extends TextureSheetParticle {
        private final double a0, len;
        private final int warn, sweep;
        private final int rgb;

        public Reel(ClientLevel level, net.minecraft.world.phys.Vec3 c, double a0, double len, int warn, int sweep, int rgb) {
            super(level, c.x, c.y, c.z);
            this.a0 = a0;
            this.len = len;
            this.warn = warn;
            this.sweep = Math.max(1, sweep);
            this.rgb = rgb;
            lifetime = warn + this.sweep + 8;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(Slash.sprite());
            setBoundingBox(new net.minecraft.world.phys.AABB(c, c).inflate(len + 1, 2, len + 1));
        }

        private double angle(float t) {
            return t <= warn ? a0 : a0 + Mth.TWO_PI * Math.min(1f, (t - warn) / sweep);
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
            double a = angle(age);
            if (age > warn && age <= warn + sweep) {
                net.minecraft.world.phys.Vec3 tip = new net.minecraft.world.phys.Vec3(x + Math.cos(a) * len, y, z + Math.sin(a) * len);
                net.minecraft.world.phys.Vec3 along = new net.minecraft.world.phys.Vec3(-Math.sin(a), 0, Math.cos(a));
                for (int i = 0; i < 3; i++) {
                    WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), i == 0 ? 0xFFFFFF : rgb, tip,
                            along.scale(-0.15 - random.nextDouble() * 0.2).add(0, 0.08 + random.nextDouble() * 0.1, 0));
                }
                for (int i = 0; i < 3; i++) {
                    double k = 1.5 + random.nextDouble() * (len - 1.5);
                    MagicLight.glow(level, i == 0 ? 0xFFF2C0 : rgb, x + Math.cos(a) * k, y + 0.05, z + Math.sin(a) * k,
                            -along.x * 0.02, 0.02 + random.nextDouble() * 0.03, -along.z * 0.02, 0.9f);
                }
            } else if (age <= warn && age % 3 == 0) {
                double k = 1.5 + random.nextDouble() * (len - 1.5);
                MagicLight.glow(level, rgb, x + Math.cos(a) * k, y, z + Math.sin(a) * k, 0, 0.03, 0, 0.8f);
            }
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial;
            boolean early = t <= warn;
            float fade = t > warn + sweep ? Math.max(0f, 1f - (t - warn - sweep) / 8f) : 1f;
            if (fade <= 0.01f) return;
            double a = angle(t);
            net.minecraft.world.phys.Vec3 cam = camera.getPosition(), c = new net.minecraft.world.phys.Vec3(x - cam.x, y - cam.y, z - cam.z);
            net.minecraft.world.phys.Vec3 u = new net.minecraft.world.phys.Vec3(Math.cos(a), 0, Math.sin(a));
            net.minecraft.world.phys.Vec3 p0 = c, p1 = c.add(u.scale(len));
            float uu = (getU0() + getU1()) * 0.5f, vv = (getV0() + getV1()) * 0.5f;
            float pulse = early ? 0.5f + 0.25f * Mth.sin(t * 0.5f) : 1f, w = early ? 0.7f : 1f;
            float wr = Math.min(1f, rCol * 0.35f + 0.65f), wg = Math.min(1f, gCol * 0.35f + 0.65f), wb = Math.min(1f, bCol * 0.35f + 0.65f);
            // п. 4.98, по снимку: тонкая бледно-золотая нить терялась на золотой спирали пола — теперь фиолетовый ореол
            // (контраст и с золотом, и с тёмной кладкой), золотая середина и белое раскалённое ядро; из оси нить
            // поднимается к подолу Ткача (он над Матрицей) — видно, откуда она идёт
            band(buf, p0, p1, 0.85 * w, uu, vv, 0.55f, 0.3f, 1f, 0.2f * pulse * fade);
            band(buf, p0, p1, 0.4 * w, uu, vv, rCol, gCol, bCol, 0.45f * pulse * fade);
            band(buf, p0, p1, 0.17 * w, uu, vv, rCol, gCol, bCol, 0.9f * pulse * fade);
            band(buf, p0, p1, 0.07 * w, uu, vv, 1f, 1f, 0.95f, pulse * fade);
            net.minecraft.world.phys.Vec3 up = c.add(0, arcanum.boss.logic.WeaverMath.REEL_HOVER - arcanum.boss.logic.WeaverMath.REEL_HEIGHT - 0.2, 0);
            band(buf, c, up, 0.3, uu, vv, 0.55f, 0.3f, 1f, 0.2f * pulse * fade);
            band(buf, c, up, 0.1, uu, vv, rCol, gCol, bCol, 0.85f * pulse * fade);
            band(buf, c, up, 0.04, uu, vv, 1f, 1f, 0.95f, pulse * fade);
            // дуга по краю: при тлении — впереди (куда пойдёт), потом — тающий след за кончиком
            int n = 16;
            double span = early ? 0.5 : 1.1, rr = len - 0.15;
            for (int i = 0; i < n; i++) {
                double th0 = early ? a + span * i / n : a - span * i / n, th1 = early ? a + span * (i + 1) / n : a - span * (i + 1) / n;
                float q = 1f - (float) i / n;
                net.minecraft.world.phys.Vec3 s0 = c.add(Math.cos(th0) * rr, 0, Math.sin(th0) * rr), s1 = c.add(Math.cos(th1) * rr, 0, Math.sin(th1) * rr);
                float al = (float) Math.pow(q, 1.5) * (early ? 0.35f * pulse : 0.6f) * fade;
                band(buf, s0, s1, 0.35, uu, vv, 0.55f, 0.3f, 1f, al * 0.3f);
                band(buf, s0, s1, 0.16, uu, vv, rCol, gCol, bCol, al * 0.7f);
                band(buf, s0, s1, 0.06, uu, vv, wr, wg, wb, al);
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

    /**
     * Полог Ткача (п. 4.98): звёздное полотно радиуса radius опускается с высоты {@link arcanum.boss.logic.WeaverMath#CANOPY_HEIGHT}
     * почти до пола за warn тиков, всё быстрее, и колышется. Ткань — однотонные клетки (середина спрайта: узора и сетки
     * не видно), в прорехах — пусто, их края обведены золотом, под ними — кольца и столбы света на полу. По ткани мерцают
     * звёзды. Прорехи — по тому же зерну, что у сервера.
     */
    public static final class Canopy extends TextureSheetParticle {
        private final double radius;
        private final double[][] holes;
        private final int warn, rgb;
        private final float[][] stars;

        public Canopy(ClientLevel level, net.minecraft.world.phys.Vec3 c, long seed, int n, int warn, double radius, int rgb) {
            super(level, c.x, c.y, c.z);
            this.holes = arcanum.boss.logic.WeaverMath.canopyHoles(seed, n);
            this.warn = Math.max(1, warn);
            this.radius = radius;
            this.rgb = rgb;
            lifetime = this.warn + 1;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(Slash.sprite());
            net.minecraft.util.RandomSource r = net.minecraft.util.RandomSource.create(seed * 31 + 7);
            stars = new float[160][];
            for (int i = 0; i < stars.length; i++) {
                double d = radius * Math.sqrt(r.nextDouble()), a = r.nextDouble() * Mth.TWO_PI;
                stars[i] = new float[]{(float) (Math.cos(a) * d), (float) (Math.sin(a) * d), r.nextFloat() * Mth.TWO_PI, r.nextFloat()};
            }
            setBoundingBox(new net.minecraft.world.phys.AABB(c, c).inflate(radius + 1, 0, radius + 1).expandTowards(0, arcanum.boss.logic.WeaverMath.CANOPY_HEIGHT + 2, 0));
        }

        private double height(float t) {
            float f = Mth.clamp(t / warn, 0f, 1f);
            return arcanum.boss.logic.WeaverMath.CANOPY_HEIGHT * (1 - f * f) + 0.6 * f * f;
        }

        private static double wave(double px, double pz, float t) {
            return 0.32 * Math.sin(px * 0.45 + t * 0.16) * Math.cos(pz * 0.38 - t * 0.12);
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
            double hole = arcanum.boss.logic.WeaverMath.CANOPY_HOLE;
            for (double[] h : holes) {
                for (int i = 0; i < 2; i++) {
                    double a = random.nextDouble() * Mth.TWO_PI, d = Math.sqrt(random.nextDouble()) * hole * 0.9;
                    MagicLight.glow(level, i == 0 ? 0xFFF2C0 : 0xF8D860, x + h[0] + Math.cos(a) * d, y + 0.1, z + h[1] + Math.sin(a) * d,
                            0, 0.08 + random.nextDouble() * 0.06, 0, 1.1f);
                }
                if (age % 6 == 0) WorldFx.spawn(level, arcanum.core.Reg.RING_FX.get(), 0xF8D860,
                        new net.minecraft.world.phys.Vec3(x + h[0], y + 0.06, z + h[1]), new net.minecraft.world.phys.Vec3(hole, 0, 0));
            }
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial;
            double h = height(t);
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            double ox = x - cam.x, oy = y + h - cam.y, oz = z - cam.z;
            float uu = (getU0() + getU1()) * 0.5f, vv = (getV0() + getV1()) * 0.5f;
            float appear = Mth.clamp(t / 10f, 0f, 1f);
            double cell = 0.5, hole = arcanum.boss.logic.WeaverMath.CANOPY_HOLE;
            float dr = rCol * 0.7f, dg = gCol * 0.7f, db = bCol * 0.7f;
            for (double gx = -radius; gx < radius; gx += cell) {
                for (double gz = -radius; gz < radius; gz += cell) {
                    double mx = gx + cell / 2, mz = gz + cell / 2;
                    if (mx * mx + mz * mz > radius * radius) continue;
                    if (arcanum.boss.logic.WeaverMath.inHole(holes, mx, mz)) continue;
                    // клетки темнее к краю — у ткани есть объём; цвет без узора, сетки не видно
                    float edge = (float) Math.sqrt(mx * mx + mz * mz) / (float) radius, k = 1f - 0.25f * edge * edge;
                    strip(buf, v(ox, oy, oz, gx, gz, t), v(ox, oy, oz, gx, gz + cell, t), v(ox, oy, oz, gx + cell, gz + cell, t),
                            v(ox, oy, oz, gx + cell, gz, t), uu, uu, vv, vv, dr * k + 0.02f, dg * k + 0.02f, db * k + 0.04f, 0.86f * appear);
                }
            }
            // края прорех и кромка полотна — золотые нити
            for (double[] hh : holes) ring(buf, ox, oy, oz, hh[0], hh[1], hole, t, uu, vv, 0.09, appear);
            ring(buf, ox, oy, oz, 0, 0, radius - 0.1, t, uu, vv, 0.07, appear * 0.8f);
            // звёзды мерцают на ткани (чуть ниже — видны снизу)
            for (float[] s : stars) {
                if (arcanum.boss.logic.WeaverMath.inHole(holes, s[0], s[1])) continue;
                float tw = 0.45f + 0.55f * Mth.sin(t * 0.25f + s[2]);
                if (tw <= 0.05f) continue;
                double sy = oy + wave(s[0], s[1], t) - 0.04, sz = 0.06 + 0.06 * s[3];
                net.minecraft.world.phys.Vec3 a = new net.minecraft.world.phys.Vec3(ox + s[0] - sz, sy, oz + s[1]),
                        b = new net.minecraft.world.phys.Vec3(ox + s[0] + sz, sy, oz + s[1]);
                band(buf, a, b, sz, uu, vv, 1f, s[3] > 0.6f ? 1f : 0.88f, s[3] > 0.6f ? 1f : 0.55f, tw * appear);
            }
        }

        private static net.minecraft.world.phys.Vec3 v(double ox, double oy, double oz, double px, double pz, float t) {
            return new net.minecraft.world.phys.Vec3(ox + px, oy + wave(px, pz, t), oz + pz);
        }

        private void ring(VertexConsumer buf, double ox, double oy, double oz, double cx, double cz, double rad, float t, float uu, float vv,
                          double hw, float al) {
            int n = Math.max(20, (int) (rad * 6));
            for (int i = 0; i < n; i++) {
                double a0 = Mth.TWO_PI * i / n, a1 = Mth.TWO_PI * (i + 1) / n;
                double x0 = cx + Math.cos(a0) * rad, z0 = cz + Math.sin(a0) * rad, x1 = cx + Math.cos(a1) * rad, z1 = cz + Math.sin(a1) * rad;
                band(buf, v(ox, oy - 0.02, oz, x0, z0, t), v(ox, oy - 0.02, oz, x1, z1, t), hw, uu, vv, 0.97f, 0.85f, 0.38f, al);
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

    /**
     * «Хоровод печатей» (п. 4.140): клин пола цвета своей стихии. Показ — клин наливается от середины и гаснет; отсчёт —
     * кольцо бежит от мага к краю; удар — вспыхивает весь круг, кроме одного клина. Границы — по {@link arcanum.boss.logic.MageMath#sector}, те же, что у сервера.
     */
    public static final class Sector extends TextureSheetParticle {
        private static final int ARCS = 6;
        private final int sector;
        private final boolean blast, count;
        private final double radius;

        public Sector(ClientLevel level, net.minecraft.world.phys.Vec3 c, int sector, int mode, int ticks, double radius) {
            super(level, c.x, c.y, c.z);
            this.sector = sector;
            blast = mode == 1;
            count = mode == 2;
            this.radius = radius;
            lifetime = Math.max(6, ticks);
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setSprite(Slash.sprite());
            setBoundingBox(new net.minecraft.world.phys.AABB(c, c).inflate(radius + 1, 2, radius + 1));
        }

        @Override
        public void tick() {
            xo = x;
            yo = y;
            zo = z;
            if (age == 1 && blast) burst();
            if (age++ >= lifetime) {
                remove();
                return;
            }
            if (blast || count) return;
            int rgb = arcanum.boss.logic.MageMath.COLORS[sector];
            for (int i = 0; i < 3; i++) {
                double[] p = spot(sector);
                MagicLight.glow(level, rgb, x + p[0], y + 0.1, z + p[1], 0, 0.04 + random.nextDouble() * 0.05, 0, 0.9f);
            }
        }

        /** Случайная точка клина. */
        private double[] spot(int s) {
            double a = (s + 0.04 + random.nextDouble() * 0.92) * Math.PI * 2 / arcanum.boss.logic.MageMath.SECTORS;
            double d = arcanum.boss.logic.MageMath.HUB + Math.sqrt(random.nextDouble()) * (radius - arcanum.boss.logic.MageMath.HUB);
            return new double[]{Math.cos(a) * d, Math.sin(a) * d};
        }

        private void burst() {
            for (int s = 0; s < arcanum.boss.logic.MageMath.SECTORS; s++) {
                if (s == sector) continue;
                for (int i = 0; i < 16; i++) {
                    double[] p = spot(s);
                    net.minecraft.world.phys.Vec3 at = new net.minecraft.world.phys.Vec3(x + p[0], y + 0.1, z + p[1]);
                    WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : arcanum.boss.MadMage.VIOLET, at, new net.minecraft.world.phys.Vec3(0, 0.25 + random.nextDouble() * 0.4, 0), 1f);
                }
            }
            WorldFx.shake(new net.minecraft.world.phys.Vec3(x, y, z), 0.5f, 9, 24);
        }

        /** Клин s от радиуса r0 до r1. */
        private void wedge(VertexConsumer buf, net.minecraft.world.phys.Vec3 o, int s, double r0, double r1, float uu, float vv, float r, float g, float b, float a0) {
            wedge(buf, o, s, r0, r1, uu, vv, r, g, b, a0, 0.02);
        }

        private void wedge(VertexConsumer buf, net.minecraft.world.phys.Vec3 o, int s, double r0, double r1, float uu, float vv, float r, float g, float b, float a0, double gap) {
            double step = Math.PI * 2 / arcanum.boss.logic.MageMath.SECTORS;
            for (int i = 0; i < ARCS; i++) {
                double a = (s + gap + (1 - 2 * gap) * i / ARCS) * step, c = (s + gap + (1 - 2 * gap) * (i + 1) / ARCS) * step;
                strip(buf, o.add(Math.cos(a) * r0, 0, Math.sin(a) * r0), o.add(Math.cos(a) * r1, 0, Math.sin(a) * r1),
                        o.add(Math.cos(c) * r1, 0, Math.sin(c) * r1), o.add(Math.cos(c) * r0, 0, Math.sin(c) * r0), uu, uu, vv, vv, r, g, b, a0);
            }
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, in = Mth.clamp(t / 4f, 0f, 1f), out = Mth.clamp((lifetime - t) / 5f, 0f, 1f);
            net.minecraft.world.phys.Vec3 cam = camera.getPosition(), o = new net.minecraft.world.phys.Vec3(x - cam.x, y - cam.y + 0.05, z - cam.z);
            float uu = (getU0() + getU1()) * 0.5f, vv = (getV0() + getV1()) * 0.5f;
            double hub = arcanum.boss.logic.MageMath.HUB, reach = hub + (radius - hub) * (1 - (1 - in) * (1 - in));
            if (count) {
                double at = hub + (radius - hub) * Math.min(1, t / lifetime), tail = Math.max(hub, at - 1.6);
                for (int s = 0; s < arcanum.boss.logic.MageMath.SECTORS; s++) {
                    wedge(buf, o, s, tail, at, uu, vv, 0.62f, 0.4f, 0.95f, 0.22f * in, 0);
                    wedge(buf, o.add(0, 0.01, 0), s, Math.max(hub, at - 0.22), at, uu, vv, 0.93f, 0.85f, 1f, 0.75f * in, 0);
                }
                return;
            }
            int rgb = arcanum.boss.logic.MageMath.COLORS[sector];
            float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
            if (blast) {
                int v = arcanum.boss.MadMage.VIOLET;
                float k = in * out;
                for (int s = 0; s < arcanum.boss.logic.MageMath.SECTORS; s++)
                    if (s != sector) wedge(buf, o, s, 0, reach, uu, vv, (v >> 16 & 255) / 255f, (v >> 8 & 255) / 255f, (v & 255) / 255f, 0.62f * k);
            }
            wedge(buf, o.add(0, 0.01, 0), sector, hub, reach, uu, vv, r, g, b, (blast ? 0.3f : 0.55f) * in * out);
            // к краю ярче: видно, где клин кончается
            wedge(buf, o.add(0, 0.02, 0), sector, Math.max(hub, reach - 0.35), reach, uu, vv, 1f, 1f, 1f, 0.5f * in * out);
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

    /**
     * «Танец сот» (п. 4.125): большие шестиугольники пола наливаются мёдом от середины к краю и, налившись, выстреливают
     * воском. Какие ячейки горят — {@link arcanum.boss.logic.HiveMath#burns}, по тем же числам, что у сервера.
     */
    public static final class Comb extends TextureSheetParticle {
        private final java.util.List<double[]> cells = new java.util.ArrayList<>();
        private final int warn;
        /** Радиус ячейки до вершины; {@code single} — одна ячейка-метка (куда упадёт Королева), выстрел рисует сам удар. */
        private final double full;
        private final boolean single;

        /** Метка пике: одна большая ячейка наливается за {@code warn} тиков. */
        public Comb(ClientLevel level, net.minecraft.world.phys.Vec3 c, int warn, double radius, int rgb) {
            this(level, c, new double[]{0, 0}, warn, radius, rgb);
        }

        private Comb(ClientLevel level, net.minecraft.world.phys.Vec3 c, double[] only, int warn, double radius, int rgb) {
            super(level, c.x, c.y, c.z);
            cells.add(only);
            full = radius;
            single = true;
            this.warn = Math.max(1, warn);
            start(c, radius, rgb);
        }

        public Comb(ClientLevel level, net.minecraft.world.phys.Vec3 c, int safe, int wave, int warn, double radius, int rgb) {
            super(level, c.x, c.y, c.z);
            full = arcanum.boss.logic.HiveMath.COMB_CELL * 0.94;
            single = false;
            for (int[] q : arcanum.boss.logic.HiveMath.cells(radius))
                if (arcanum.boss.logic.HiveMath.burns(q[0], q[1], safe, wave)) cells.add(arcanum.boss.logic.HiveMath.centre(q[0], q[1]));
            this.warn = Math.max(1, warn);
            start(c, radius, rgb);
        }

        private void start(net.minecraft.world.phys.Vec3 c, double radius, int rgb) {
            lifetime = warn + 8;
            gravity = 0f;
            hasPhysics = false;
            xd = yd = zd = 0;
            setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f);
            setSprite(Slash.sprite());
            setBoundingBox(new net.minecraft.world.phys.AABB(c, c).inflate(radius + 3, 2, radius + 3));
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
            double size = full * 0.85;
            int glow = Mth.floor(rCol * 255) << 16 | Mth.floor(gCol * 255) << 8 | Mth.floor(bCol * 255);
            if (age < warn) { // мёд пузырится — тем гуще, чем ближе удар
                for (double[] q : cells) {
                    if (random.nextFloat() > 0.12f + 0.4f * age / warn) continue;
                    double a = random.nextDouble() * Mth.TWO_PI, d = Math.sqrt(random.nextDouble()) * size * age / warn;
                    MagicLight.glow(level, glow, x + q[0] + Math.cos(a) * d, y + 0.12, z + q[1] + Math.sin(a) * d, 0, 0.03 + random.nextDouble() * 0.05, 0, 0.8f);
                }
            } else if (age == warn && !single) {
                for (double[] q : cells) {
                    net.minecraft.world.phys.Vec3 m = new net.minecraft.world.phys.Vec3(x + q[0], y + 0.1, z + q[1]);
                    for (int i = 0; i < 9; i++) {
                        double a = random.nextDouble() * Mth.TWO_PI, d = Math.sqrt(random.nextDouble()) * size;
                        net.minecraft.world.phys.Vec3 p = m.add(Math.cos(a) * d, 0, Math.sin(a) * d);
                        if (i % 3 == 0) WorldFx.spawn(level, arcanum.core.Reg.PUFF_FX.get(), 0xF6E2AC, p, new net.minecraft.world.phys.Vec3(0, 0.12 + random.nextDouble() * 0.1, 0), 1.1f);
                        else WorldFx.spawn(level, arcanum.core.Reg.SPARK_FX.get(), i % 3 == 1 ? glow : 0xFFF0C0, p, new net.minecraft.world.phys.Vec3(0, 0.3 + random.nextDouble() * 0.45, 0), 1f);
                    }
                    MagicLight.glow(level, glow, m.x, m.y + 0.5, m.z, 0, 0.1, 0, 2.4f);
                }
                WorldFx.shake(new net.minecraft.world.phys.Vec3(x, y, z), 0.55f, 10, 26);
            }
        }

        /** Шестиугольник остриём к северу: две трапеции. */
        private void hex(VertexConsumer buf, double cx, double cy, double cz, double r, float uu, float vv, float cr, float cg, float cb, float al) {
            net.minecraft.world.phys.Vec3[] p = new net.minecraft.world.phys.Vec3[6];
            for (int i = 0; i < 6; i++) {
                double a = Math.PI / 3 * i;
                p[i] = new net.minecraft.world.phys.Vec3(cx + Math.sin(a) * r, cy, cz - Math.cos(a) * r);
            }
            strip(buf, p[0], p[1], p[2], p[3], uu, uu, vv, vv, cr, cg, cb, al);
            strip(buf, p[3], p[4], p[5], p[0], uu, uu, vv, vv, cr, cg, cb, al);
        }

        @Override
        public void render(VertexConsumer buf, Camera camera, float partial) {
            float t = age + partial, k = Mth.clamp(t / warn, 0f, 1f), out = Mth.clamp((warn + 8 - t) / 8f, 0f, 1f);
            net.minecraft.world.phys.Vec3 cam = camera.getPosition();
            double ox = x - cam.x, oy = y - cam.y + 0.075, oz = z - cam.z;
            float uu = (getU0() + getU1()) * 0.5f, vv = (getV0() + getV1()) * 0.5f, beat = 0.85f + 0.15f * Mth.sin(t * (0.5f + 0.6f * k));
            boolean hot = t >= warn;
            for (double[] q : cells) {
                double cx = ox + q[0], cz = oz + q[1];
                // пол улья сам медовый: сначала ячейка темнеет, и мёд в ней виден
                hex(buf, cx, oy, cz, full, uu, vv, 0.17f, 0.05f, 0.01f, (hot ? 0.3f : Math.min(1f, t / 5f) * (0.5f + 0.12f * k)) * out);
                hex(buf, cx, oy + 0.012, cz, full * Math.max(0.08, k * k * 0.98), uu, vv, hot ? 1f : rCol, hot ? 0.95f : gCol, hot ? 0.72f : bCol, (hot ? 0.8f : 0.5f * beat) * out);
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI / 3 * i, b = Math.PI / 3 * (i + 1);
                    band(buf, new net.minecraft.world.phys.Vec3(cx + Math.sin(a) * full, oy + 0.02, cz - Math.cos(a) * full),
                            new net.minecraft.world.phys.Vec3(cx + Math.sin(b) * full, oy + 0.02, cz - Math.cos(b) * full), 0.05, uu, vv, 1f, 0.88f, 0.5f, (0.45f + 0.4f * k) * out);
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
