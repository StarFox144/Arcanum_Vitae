package arcanum.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Частицы вещества (п. 4.155): капли студня и мёда, пузыри, лепестки, сердца, льдинки и осколки — вместо ванильных. Цвет и
 * размер, как у прочих частиц мода, в {@link ColorParticleOption}; создавать через {@code Fx.drop, bubble, petal…}. Спрайты —
 * tools/GenUi.py (matter_particles). Свет берут у мира, а не светятся сами.
 */
public final class MatterParticles {
    private MatterParticles() {}

    private abstract static class Matter extends FxParticles.Colored {
        float size0;

        Matter(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
        }

        /** Чуть разные оттенки: одинаковые капли слипались в пятно. */
        void vary(float k) {
            float f = 1f - random.nextFloat() * k;
            setColor(rCol * f, gCol * f, bCol * f);
        }

        void body(float w) {
            setSize(w, w);
            hasPhysics = true;
        }
    }

    /** Капля: летит по дуге и вытягивается вдоль полёта; на полу ложится лужицей, растекается и сохнет. */
    public static final class Drop extends Matter {
        private static final int WET = 26;
        private final int air;
        private int wet = -1;

        Drop(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            body(0.08f);
            vary(0.18f);
            friction = 0.985f;
            gravity = 0.75f;
            air = 40 + random.nextInt(20);
            lifetime = air + WET;
            size0 = quadSize = (0.055f + random.nextFloat() * 0.06f) * scale;
            setSprite(sprites.get(random.nextInt(2), 4));
        }

        @Override
        public void tick() {
            if (wet < 0) {
                super.tick();
                if (onGround) {
                    wet = 0;
                    age = 0;
                    lifetime = WET + random.nextInt(14);
                    xd = yd = zd = 0;
                    gravity = 0f;
                    hasPhysics = false;
                    y += 0.012 + random.nextInt(12) * 0.0012; // лужицы одна на другой не спорят, кто выше
                    yo = y;
                    xo = x;
                    zo = z;
                    roll = oRoll = random.nextFloat() * Mth.TWO_PI;
                } else if (age > air) alpha = Math.max(0f, 1f - (age - air) / 8f);
                return;
            }
            xo = x;
            yo = y;
            zo = z;
            if (++age >= lifetime) {
                remove();
                return;
            }
            wet++;
            setSprite(sprites.get(wet < 2 ? 2 : wet < 5 ? 3 : 4, 4));
            alpha = 1f - Mth.clamp((age - lifetime * 0.45f) / (lifetime * 0.55f), 0f, 1f);
        }

        @Override
        public float getQuadSize(float partial) {
            return wet < 0 ? size0 : size0 * 1.9f * Math.min(1f, 0.55f + (wet + partial) * 0.12f);
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            var eye = camera.getPosition();
            float cx = (float) (Mth.lerp(partial, xo, x) - eye.x), cy = (float) (Mth.lerp(partial, yo, y) - eye.y), cz = (float) (Mth.lerp(partial, zo, z) - eye.z);
            float size = getQuadSize(partial), fade = near(camera, partial, size), was = alpha;
            if (fade <= 0f) return;
            alpha = was * fade;
            int light = getLightColor(partial);
            if (wet >= 0) {
                float c = Mth.cos(roll) * size, s = Mth.sin(roll) * size;
                quad(buffer, cx, cy, cz, new Vector3f(c, 0, s), new Vector3f(-s, 0, c), light);
            } else {
                Vector3f v = new Vector3f((float) (x - xo), (float) (y - yo), (float) (z - zo)), look = camera.getLookVector();
                v.sub(new Vector3f(look).mul(v.dot(look)));
                float speed = v.length(), stretch = 1f + Math.min(1.1f, speed * 3.2f);
                if (speed < 0.02f) {
                    renderRotatedQuad(buffer, camera, camera.rotation(), partial);
                    alpha = was;
                    return;
                }
                v.div(speed);
                Vector3f side = new Vector3f(v).cross(look).normalize(size / Mth.sqrt(stretch));
                quad(buffer, cx, cy, cz, side, v.mul(size * stretch), light);
            }
            alpha = was;
        }

        private void quad(VertexConsumer buffer, float x, float y, float z, Vector3f a, Vector3f b, int light) {
            for (int i = 0; i < 4; i++) {
                float s = i < 2 ? 1 : -1, t = i == 0 || i == 3 ? -1 : 1;
                buffer.addVertex(x + a.x * s + b.x * t, y + a.y * s + b.y * t, z + a.z * s + b.z * t)
                        .setUv(s > 0 ? getU1() : getU0(), t > 0 ? getV0() : getV1()).setColor(rCol, gCol, bCol, alpha).setLight(light);
            }
        }
    }

    /** Пузырь: растёт, всплывает, покачиваясь, и лопается брызгами. */
    public static final class Bubble extends Matter {
        private static final int POP = 5;
        private final float phase;

        Bubble(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            friction = 0.9f;
            gravity = -0.012f;
            lifetime = 14 + random.nextInt(18);
            size0 = quadSize = (0.05f + random.nextFloat() * 0.07f) * scale;
            phase = random.nextFloat() * Mth.TWO_PI;
            setSprite(sprites.get(random.nextInt(2), 4));
        }

        @Override
        public void tick() {
            super.tick();
            xd += Mth.sin(age * 0.5f + phase) * 0.0016;
            zd += Mth.cos(age * 0.43f + phase) * 0.0016;
            int left = lifetime - age;
            if (left < POP) {
                setSprite(sprites.get(left > 3 ? 2 : left > 1 ? 3 : 4, 4));
                xd = yd = zd = 0;
            }
        }

        @Override
        public float getQuadSize(float partial) {
            float t = age + partial, grow = Math.min(1f, 0.35f + t * 0.13f);
            return size0 * grow * (lifetime - age < POP ? 1.25f : 1f + 0.05f * Mth.sin(t * 0.7f + phase));
        }
    }

    /** Лепесток или листок: кружит и планирует боком, на полу лежит и тает. */
    public static final class Petal extends Matter {
        private final float phase, spin, sway;

        Petal(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            body(0.06f);
            vary(0.14f);
            friction = 0.94f;
            gravity = 0.045f;
            lifetime = 50 + random.nextInt(40);
            size0 = quadSize = (0.065f + random.nextFloat() * 0.045f) * scale;
            phase = random.nextFloat() * Mth.TWO_PI;
            sway = 0.003f + random.nextFloat() * 0.003f;
            spin = (random.nextBoolean() ? 1 : -1) * (0.05f + random.nextFloat() * 0.09f);
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            oRoll = roll;
            if (onGround) {
                xd *= 0.6;
                zd *= 0.6;
            } else {
                xd += Mth.cos(age * 0.14f + phase) * sway;
                zd += Mth.sin(age * 0.11f + phase) * sway;
                roll += spin * (0.6f + 0.4f * Mth.sin(age * 0.2f + phase));
            }
            alpha = 1f - Mth.clamp((age - lifetime * 0.7f) / (lifetime * 0.3f), 0f, 1f);
        }

        /** Переворачивается в полёте: ширина дышит, ребром лепесток почти не виден. */
        @Override
        public void render(VertexConsumer buffer, Camera camera, float partial) {
            float f = near(camera, partial, size0), was = alpha;
            if (f <= 0f) return;
            alpha = was * f;
            float turn = onGround ? 0.6f : (age + partial) * 0.17f + phase;
            Quaternionf q = new Quaternionf(camera.rotation()).rotateZ(Mth.lerp(partial, oRoll, roll)).rotateY(0.95f * Mth.sin(turn));
            renderRotatedQuad(buffer, camera, q, partial);
            alpha = was;
        }
    }

    /** Сердечко: выпрыгивает, бьётся и тает, всплывая. */
    public static final class Heart extends Matter {
        private final float phase;

        Heart(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy + 0.05, dz, sprites, c);
            friction = 0.88f;
            gravity = -0.02f;
            lifetime = 22 + random.nextInt(12);
            size0 = quadSize = (0.11f + random.nextFloat() * 0.05f) * scale;
            phase = random.nextFloat() * Mth.TWO_PI;
            setSprite(sprites.get(0, 1));
        }

        @Override
        public void tick() {
            super.tick();
            setSprite(sprites.get(age % 8 < 3 ? 1 : 0, 1));
            oRoll = roll;
            roll = 0.22f * Mth.sin(age * 0.22f + phase);
            alpha = 1f - Mth.clamp((age - lifetime * 0.6f) / (lifetime * 0.4f), 0f, 1f);
        }

        @Override
        public float getQuadSize(float partial) {
            float in = Math.min(1f, (age + partial) / 5f);
            return size0 * (1f - (1f - in) * (1f - in)) * (1f + 0.25f * Mth.sin(in * Mth.PI));
        }

        @Override
        public int getLightColor(float partial) {
            return net.minecraft.client.renderer.LightTexture.pack(13, 13);
        }
    }

    /** Льдинка или хлопок пепла: медленно падает, поблёскивает гранью. */
    public static final class Flake extends Matter {
        private final float phase, spin;

        Flake(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            body(0.05f);
            friction = 0.93f;
            gravity = 0.05f;
            lifetime = 26 + random.nextInt(24);
            size0 = quadSize = (0.05f + random.nextFloat() * 0.05f) * scale;
            phase = random.nextFloat() * Mth.TWO_PI;
            spin = (random.nextFloat() - 0.5f) * 0.16f;
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            oRoll = roll;
            if (!onGround) roll += spin;
            float l = (float) age / lifetime;
            alpha = (l > 0.55f ? (1f - l) / 0.45f : 1f) * (0.78f + 0.22f * Mth.sin(age * 0.6f + phase));
        }
    }

    /** Осколок стекла или кристалла: летит, кувыркаясь, отскакивает от пола и тает. */
    public static final class Shard extends Matter {
        private final float spin;
        private boolean rang;

        Shard(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, ColorParticleOption c) {
            super(level, x, y, z, dx, dy, dz, sprites, c);
            body(0.08f);
            vary(0.25f);
            friction = 0.98f;
            gravity = 0.7f;
            lifetime = 30 + random.nextInt(24);
            size0 = quadSize = (0.06f + random.nextFloat() * 0.08f) * scale;
            spin = (random.nextBoolean() ? 1 : -1) * (0.15f + random.nextFloat() * 0.35f);
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            pickSprite(sprites);
        }

        @Override
        public void tick() {
            double fall = yd;
            super.tick();
            oRoll = roll;
            if (onGround) {
                if (!rang && fall < -0.12) {
                    rang = true;
                    onGround = false;
                    yd = -fall * 0.35;
                } else {
                    xd *= 0.5;
                    zd *= 0.5;
                }
            } else roll += spin;
            alpha = 1f - Mth.clamp((age - lifetime * 0.65f) / (lifetime * 0.35f), 0f, 1f);
        }
    }
}
