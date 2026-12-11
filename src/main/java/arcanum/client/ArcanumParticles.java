package arcanum.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Свои частицы мода (веха «Арт», п. 4.38) вместо ванильных: искра эссенции (была «стержнем Края»), спора Скверны
 * (была ведьминой частицей) и руна (была знаком стола зачарований — летит к точке так же). Текстуры —
 * {@code textures/particle/<имя>_<кадр>.png} из {@code tools/GenArt.py}.
 */
public final class ArcanumParticles {
    private ArcanumParticles() {}

    /** Искра эссенции: светится, медленно гаснет, мерцает кадрами; скорость — как у «стержня Края». */
    public static final class Essence extends TextureSheetParticle {
        private final SpriteSet sprites;

        Essence(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites) {
            super(level, x, y, z, dx, dy, dz);
            this.sprites = sprites;
            xd = dx;
            yd = dy;
            zd = dz;
            friction = 0.92f;
            gravity = -0.01f;
            lifetime = 30 + random.nextInt(20);
            quadSize = 0.09f + random.nextFloat() * 0.05f;
            setColor(0.78f, 0.96f, 1f);
            hasPhysics = false;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            alpha = 1f - Math.max(0f, (age - lifetime * 0.6f) / (lifetime * 0.4f));
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** Спора Скверны: дрейфует вверх, съёживается (кадры) и тускнеет. */
    public static final class Corruption extends TextureSheetParticle {
        private final SpriteSet sprites;

        Corruption(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites) {
            super(level, x, y, z, dx * 0.5, dy * 0.5 + 0.02, dz * 0.5);
            this.sprites = sprites;
            friction = 0.94f;
            gravity = -0.004f;
            lifetime = 24 + random.nextInt(20);
            quadSize = 0.06f + random.nextFloat() * 0.04f;
            hasPhysics = false;
            setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            setSpriteFromAge(sprites);
            alpha = 1f - (float) age / lifetime * 0.6f;
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xB000B0;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /**
     * Руна: как знак стола зачарований — рождается в (x + dx, y + dy, z + dz) и за жизнь стягивается к (x, y, z).
     * Знак выбирается случайно из рунного алфавита и не меняется.
     */
    public static final class Rune extends TextureSheetParticle {
        private final double xStart, yStart, zStart;

        Rune(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites) {
            super(level, x, y, z);
            xd = dx;
            yd = dy;
            zd = dz;
            xStart = x;
            yStart = y;
            zStart = z;
            xo = this.x = x + dx;
            yo = this.y = y + dy;
            zo = this.z = z + dz;
            quadSize = 0.1f * (random.nextFloat() * 0.5f + 0.4f);
            float k = random.nextFloat() * 0.3f + 0.7f;
            setColor(0.75f * k, 0.6f * k, 1f * k);
            hasPhysics = false;
            lifetime = (int) (random.nextFloat() * 10f) + 30;
            pickSprite(sprites);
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
            float f = 1f - (float) age / lifetime;
            float drop = 1f - f;
            x = xStart + xd * f;
            y = yStart + yd * f - drop * 1.2f * drop * drop;
            z = zStart + zd * f;
        }

        @Override
        public int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    public record Provider(SpriteSet sprites, Factory factory) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return factory.create(level, x, y, z, dx, dy, dz, sprites);
        }
    }

    public interface Factory {
        Particle create(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites);
    }
}
