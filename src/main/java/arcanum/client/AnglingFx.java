package arcanum.client;

import java.util.Map;
import java.util.WeakHashMap;

import arcanum.angling.FlyingCarpet;
import arcanum.angling.StarHook;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Круги на воде, брызги, звёздная пыль и ветер под ковром (п. 4.146). */
final class AnglingFx {
    private AnglingFx() {}

    private static final int STAR = 0x9ADFFF, GOLD = 0xFFE08A;

    static void init() {
        StarHook.onClient = AnglingFx::hook;
        FlyingCarpet.onClient = AnglingFx::carpet;
    }

    // ---------- рыбалка ----------

    private static void hook(StarHook h) {
        if (!(h.level() instanceof ClientLevel level)) return;
        RandomSource r = level.random;
        Vec3 at = h.position();
        boolean dry = h.overVoid();
        Fish f = h.fish();
        int c = f == null ? STAR : f.color;
        switch (h.state()) {
            case StarHook.FLY -> {
                if (h.age > 1) MagicLight.glow(level, STAR, at.x, at.y + 0.2, at.z, 0, 0, 0, 0.55f);
            }
            case StarHook.FLOAT -> {
                if (h.age == 0) {
                    ring(level, at, STAR, 1.3f);
                    splash(level, at, r, dry, STAR, 8);
                } else if (h.age % 46 == 20) ring(level, at, dry ? 0x7C8CFF : 0xCFE8FF, 0.65f);
                if (dry && r.nextInt(7) == 0) mote(level, at, r, STAR, 0.5);
            }
            case StarHook.NEAR -> { // кто-то подплывает: дорожка сходится к поплавку
                float k = Mth.clamp(h.age / (float) StarHook.NEAR_TICKS, 0, 1), a = h.getId() * 1.7f + 0.8f * Mth.sin(h.age * 0.22f);
                Vec3 on = at.add(Mth.cos(a) * 3.4 * (1 - k), dry ? -0.15 : 0.12, Mth.sin(a) * 3.4 * (1 - k));
                if (dry) for (int i = 0; i < 2; i++) MagicLight.glow(level, i == 0 ? 0x8C7CFF : STAR, on.x + rnd(r, 0.08), on.y + rnd(r, 0.08), on.z + rnd(r, 0.08), 0, 0.004, 0, 0.6f);
                else {
                    level.addParticle(ParticleTypes.FISHING, on.x, on.y, on.z, -Mth.cos(a) * 0.05, 0.01, -Mth.sin(a) * 0.05);
                    if (h.age % 3 == 0) level.addParticle(ParticleTypes.BUBBLE, on.x, on.y - 0.2, on.z, 0, 0.05, 0);
                }
            }
            case StarHook.BITE -> {
                if (h.age == 0) {
                    ring(level, at, GOLD, 1.8f);
                    splash(level, at, r, dry, GOLD, 16);
                } else if (h.age % 7 == 0) ring(level, at, GOLD, 0.9f);
            }
            case StarHook.FIGHT -> {
                if (h.age % 5 == 0) splash(level, at, r, dry, c, h.wild > 0 ? 7 : 2);
                if (h.wild == 1 || h.wild == 15) {
                    ring(level, at, c, 1.6f);
                    splash(level, at, r, dry, c, 18);
                }
            }
            case StarHook.LAND -> {
                if (h.age == 0) {
                    ring(level, at, c, 2.2f);
                    splash(level, at, r, dry, c, 26);
                    for (int i = 0; i < 12; i++) WorldFx.spawn(level, Reg.SPARK_FX.get(), WorldFx.lighter(c), at.add(0, 0.2, 0), WorldFx.jitter(r, 0.14).add(0, 0.2, 0), 0.8f);
                }
            }
            default -> {}
        }
    }

    private static double rnd(RandomSource r, double k) {
        return (r.nextDouble() - 0.5) * 2 * k;
    }

    private static void ring(ClientLevel level, Vec3 at, int rgb, float radius) {
        WorldFx.spawn(level, Reg.RING_FX.get(), rgb, at.add(0, 0.14, 0), new Vec3(radius, 0, 0));
    }

    private static void mote(ClientLevel level, Vec3 at, RandomSource r, int rgb, double k) {
        MagicLight.glow(level, rgb, at.x + rnd(r, k), at.y + rnd(r, k) * 0.5, at.z + rnd(r, k), 0, 0.008, 0, 0.45f);
    }

    /** Брызги: вода — каплями, пустота — огоньками. */
    private static void splash(ClientLevel level, Vec3 at, RandomSource r, boolean dry, int rgb, int n) {
        for (int i = 0; i < n; i++) {
            double x = at.x + rnd(r, 0.28), z = at.z + rnd(r, 0.28);
            if (dry) MagicLight.glow(level, i % 3 == 0 ? rgb : 0x8C7CFF, x, at.y + 0.1, z, rnd(r, 0.05), 0.03 + r.nextDouble() * 0.07, rnd(r, 0.05), 0.5f + r.nextFloat() * 0.4f);
            else level.addParticle(i % 3 == 0 ? ParticleTypes.BUBBLE : ParticleTypes.SPLASH, x, at.y + 0.18, z, rnd(r, 0.12), 0.12 + r.nextDouble() * 0.2, rnd(r, 0.12));
        }
    }

    // ---------- ковёр ----------

    private static final Map<FlyingCarpet, Wind> WINDS = new WeakHashMap<>();

    private static void carpet(FlyingCarpet c) {
        if (!(c.level() instanceof ClientLevel level)) return;
        RandomSource r = level.random;
        if (c.isVehicle() && c.pace > 0.02f && !WINDS.containsKey(c)) {
            Wind w = new Wind(c);
            WINDS.put(c, w);
            Minecraft.getInstance().getSoundManager().play(w);
        }
        if (c.unrolled < 1) { // раскатывается — пыль из-под рулона
            Vec3 side = Vec3.directionFromRotation(0, c.getYRot() + 90).scale(rnd(r, 0.7)), on = Vec3.directionFromRotation(0, c.getYRot()).scale(1.2 - 2.4 * c.unrolled);
            Vec3 at = c.position().add(side).add(on);
            MagicLight.glow(level, GOLD, at.x, at.y + 0.1, at.z, rnd(r, 0.02), 0.03, rnd(r, 0.02), 0.6f);
        }
        if (!c.isVehicle()) return;
        // след из-под задних кистей: чем быстрее, тем гуще; голодный ковёр роняет тусклую пыль
        int n = c.hungry() ? (r.nextInt(3) == 0 ? 1 : 0) : r.nextFloat() < c.pace * 1.5f ? 2 : r.nextInt(12) == 0 ? 1 : 0;
        Vec3 back = Vec3.directionFromRotation(0, c.getYRot()).scale(-1.25), side = Vec3.directionFromRotation(0, c.getYRot() + 90);
        for (int i = 0; i < n; i++) {
            Vec3 at = c.position().add(back).add(side.scale(i == 0 ? 0.72 : -0.72)).add(rnd(r, 0.08), -0.05 + rnd(r, 0.06), rnd(r, 0.08));
            MagicLight.glow(level, c.hungry() ? 0x6A6078 : r.nextInt(3) == 0 ? 0xFFFFFF : GOLD, at.x, at.y, at.z, rnd(r, 0.008), -0.012, rnd(r, 0.008), 0.45f + r.nextFloat() * 0.35f);
        }
    }

    /** Ветер в ткани: громче на ходу, стихает, когда сошли. */
    private static final class Wind extends AbstractTickableSoundInstance {
        private final FlyingCarpet carpet;

        private Wind(FlyingCarpet c) {
            super(Reg.sfx("carpet.wind"), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            carpet = c;
            looping = true;
            delay = 0;
            volume = 0.01f;
            move();
        }

        private void move() {
            x = carpet.getX();
            y = carpet.getY();
            z = carpet.getZ();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (carpet.isRemoved() || !carpet.isVehicle() && carpet.pace < 0.03f) {
                WINDS.remove(carpet);
                stop();
                return;
            }
            move();
            volume += (0.02f + 0.5f * carpet.pace * carpet.pace - volume) * 0.15f;
            pitch = 0.85f + 0.3f * carpet.pace;
        }
    }
}
