package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Fx;
import arcanum.core.Net;
import arcanum.core.Reg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Отклик мира на клиенте (п. 4.55): по пакету {@link Net.WorldFx} — искры, знаки, ударные волны, пыль и тряска
 * камеры. Тряска убывает со временем и расстоянием и масштабируется настройкой «Эффекты искажения» (0 — без неё).
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class WorldFx {
    private WorldFx() {}

    /** «Травма» камеры 0…1: тряска ∝ квадрату, убывает за ~1 с. */
    private static float trauma;
    /** Сколько эффектов клиент уже показал — снимки (DebugShots) ждут, пока эффект дойдёт с сервера. */
    public static int played;
    /** Когда (мс) пришёл последний эффект. */
    public static long lastPlayed;

    /** Текущая «травма» камеры — для проверки тряски в снимках. */
    public static float trauma() {
        return trauma;
    }

    public static void play(Net.WorldFx p) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || p.kind() < 0 || p.kind() >= Fx.Kind.values().length) return;
        played++;
        DebugSpells.onFx(Fx.Kind.values()[p.kind()]);
        lastPlayed = net.minecraft.Util.getMillis();
        Vec3 at = new Vec3(p.x(), p.y(), p.z()), dir = new Vec3(p.dx(), p.dy(), p.dz());
        int c = p.color();
        float s = p.strength();
        RandomSource r = level.random;
        switch (Fx.Kind.values()[p.kind()]) {
            case CAST -> {
                Vec3 d = dir.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : dir.normalize();
                for (int i = 0; i < 16 * s; i++) {
                    Vec3 v = d.scale(0.25 + r.nextDouble() * 0.3).add(jitter(r, 0.12));
                    spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? lighter(c) : c, at, v);
                }
                for (int i = 0; i < 5; i++) {
                    double a = Mth.TWO_PI * i / 5 + r.nextDouble() * 0.4;
                    spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * 0.35, -0.1, Math.sin(a) * 0.35), new Vec3(0, 0.02, 0));
                }
                // вспышка у навершия: несколько крупных светлых искр почти на месте
                for (int i = 0; i < 4; i++) spawn(level, Reg.SPARK_FX.get(), lighter(c), at, d.scale(0.03).add(jitter(r, 0.03)), 2f);
                // п. 4.78: огоньки срываются с навершия вслед удару и кольцом вокруг него
                for (int i = 0; i < 10; i++) {
                    Vec3 v = d.scale(0.08 + r.nextDouble() * 0.14).add(jitter(r, 0.05));
                    MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : c, at.x, at.y, at.z, v.x, v.y, v.z, 1.1f);
                }
                Vec3[] b = SpellFx.basis(d);
                for (int i = 0; i < 8; i++) {
                    double a = Mth.TWO_PI * i / 8;
                    Vec3 o = b[0].scale(Math.cos(a) * 0.45).add(b[1].scale(Math.sin(a) * 0.45));
                    MagicLight.glow(level, lighter(c), at.x + o.x, at.y + o.y, at.z + o.z, o.x * 0.06, o.y * 0.06, o.z * 0.06, 0.8f);
                }
            }
            case FIZZLE -> {
                for (int i = 0; i < 5; i++) spawn(level, Reg.PUFF_FX.get(), 0x6E6E78, at.add(jitter(r, 0.15)), new Vec3(0, 0.03, 0).add(jitter(r, 0.02)));
                for (int i = 0; i < 4; i++) spawn(level, Reg.SPARK_FX.get(), 0x9A9AA6, at, jitter(r, 0.12).add(0, -0.05, 0));
            }
            case SLAM -> {
                Vec3 ground = at.add(0, 0.06, 0);
                spawn(level, Reg.RING_FX.get(), c, ground, new Vec3(4.5 * s, 0, 0));
                spawn(level, Reg.RING_FX.get(), lighter(c), ground.add(0, 0.02, 0), new Vec3(2.6 * s, 0, 0));
                for (int i = 0; i < 28 * s; i++) {
                    double a = r.nextDouble() * Mth.TWO_PI, d0 = 0.6 + r.nextDouble() * 2.4;
                    Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
                    spawn(level, Reg.PUFF_FX.get(), SpellFx.dust(c, 0x5E5866), ground.add(out.scale(d0)), out.scale(0.08 + r.nextDouble() * 0.1).add(0, 0.03, 0));
                }
                for (int i = 0; i < 16 * s; i++) spawn(level, Reg.SPARK_FX.get(), c, ground.add(jitter(r, 1.2)), new Vec3(0, 0.3 + r.nextDouble() * 0.3, 0).add(jitter(r, 0.12)));
                shake(at, 0.85f * s, 7, 26);
            }
            case DUST -> {
                for (int i = 0; i < 12; i++) spawn(level, Reg.PUFF_FX.get(), SpellFx.dust(c, 0x5E5866), at.add(jitter(r, 0.6)).add(0, 0.1, 0), jitter(r, 0.08).add(0, 0.02, 0));
                shake(at, 0.3f * s, 4, 14);
            }
            case BEAM -> {
                double len = dir.length();
                Vec3 d = len < 1e-4 ? Vec3.ZERO : dir.scale(1 / len);
                for (double k = 0; k < len; k += 0.3) {
                    spawn(level, Reg.SPARK_FX.get(), k % 0.9 < 0.3 ? lighter(c) : c, at.add(d.scale(k)), jitter(r, 0.03));
                }
                Vec3 end = at.add(dir);
                for (int i = 0; i < 8; i++) spawn(level, Reg.SPARK_FX.get(), c, end, jitter(r, 0.25));
                spawn(level, Reg.GLYPH_FX.get(), c, end, new Vec3(0, 0.03, 0));
                shake(end, 0.35f, 2, 6);
            }
            case RAY -> {
                double len = dir.length();
                if (len < 1e-4) return;
                Vec3 d = dir.scale(1 / len);
                spawn(level, Reg.BEAM_FX.get(), c, at, dir, 0.8f * s);
                Vec3 end = at.add(dir);
                for (int i = 0; i < 2 + (int) (4 * s); i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? lighter(c) : c, end, jitter(r, 0.2).add(0, 0.04, 0));
                if (s >= 1f) {
                    for (double k = 1.2; k < len; k += 1.6) spawn(level, Reg.GLOW_FX.get(), c, at.add(d.scale(k)).add(0, -0.5, 0), new Vec3(0, 0.01, 0));
                    shake(end, 0.2f, 3, 8);
                }
            }
            case CHORD -> {
                spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(3.2 * s, 0, 0));
                for (int i = 0; i < 10; i++) {
                    double a = Mth.TWO_PI * i / 10;
                    spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * 1.4, 0.4 + r.nextDouble(), Math.sin(a) * 1.4), new Vec3(0, 0.03, 0));
                }
            }
            case BOSS_DEATH -> {
                Vec3 ground = at.add(0, 0.06, 0);
                spawn(level, Reg.RING_FX.get(), c, ground, new Vec3(7 * s, 0, 0));
                spawn(level, Reg.RING_FX.get(), lighter(c), ground.add(0, 0.02, 0), new Vec3(4 * s, 0, 0));
                Vec3 mid = at.add(0, 1.2 * s, 0);
                for (int i = 0; i < 60; i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : lighter(c), mid, jitter(r, 0.45).add(0, 0.12, 0));
                for (int i = 0; i < 18; i++) {
                    double a = Mth.TWO_PI * i / 18;
                    spawn(level, Reg.GLYPH_FX.get(), c, mid.add(Math.cos(a) * 1.5, r.nextDouble() * 1.5 - 0.5, Math.sin(a) * 1.5), new Vec3(0, 0.05, 0));
                }
                // дым — в тон босса и по его размеру: у малых не заволакивает всю сцену (п. 4.118)
                int smoke = ((c >> 16 & 255) + 2 * 0x6E) / 3 << 16 | ((c >> 8 & 255) + 2 * 0x64) / 3 << 8 | ((c & 255) + 2 * 0x78) / 3;
                for (int i = 0; i < (int) (18 * s * s); i++) spawn(level, Reg.PUFF_FX.get(), smoke, ground.add(jitter(r, 1.5 * s)), jitter(r, 0.06).add(0, 0.04, 0));
                shake(at, 1f, 10, 40);
            }
            case HIT -> {
                // п. 4.81: росчерк поперёк удара, вспышка, кольцо к бьющему, искры по росчерку и вперёд, лёгкий толчок
                Vec3 d = dir.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : dir.normalize();
                Vec3[] b = SpellFx.basis(d);
                double tilt = (r.nextBoolean() ? 1 : -1) * (0.45 + r.nextDouble() * 0.5);
                Vec3 diag = b[0].scale(Math.cos(tilt)).add(b[1].scale(Math.sin(tilt))).normalize();
                mc.particleEngine.add(new FxParticles.Slash(level, at.subtract(d.scale(0.35)), d, diag, 0.62f * s, lighter(c), 2));
                MagicLight.glow(level, 0xFFFFFF, at.x, at.y, at.z, 0, 0, 0, 2.2f * s);
                MagicLight.glow(level, c, at.x, at.y, at.z, 0, 0.01, 0, 3.0f * s);
                SpellFx.ring(level, at.subtract(d.scale(0.25)), d, c, 0.42 * s, 0.75f);
                for (int i = 0; i < 16 * s; i++) {
                    double k = r.nextDouble() * 2 - 1;
                    spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 3 == 1 ? lighter(c) : c, at,
                            diag.scale(0.3 * k).add(d.scale(0.12 + r.nextDouble() * 0.12)).add(jitter(r, 0.05)), 1.4f);
                }
                // тёплые осколки во все стороны; ванильный крит — крестик, рядом с рунным кругом он лишний
                for (int i = 0; i < 5; i++) {
                    spawn(level, Reg.SPARK_FX.get(), 0xFFC070, at, new Vec3((r.nextDouble() - 0.5) * 0.3 + d.x * 0.15,
                            0.05 + r.nextDouble() * 0.2, (r.nextDouble() - 0.5) * 0.3 + d.z * 0.15), 1f);
                }
                shake(at, 0.1f * s, 3, 6);
            }
            case STRIKE -> StrikeFx.impact(level, at, dir, c, s);
            case RITUAL -> {
                spawn(level, Reg.RING_FX.get(), c, at.add(0, -0.45, 0), new Vec3(4.5, 0, 0));
                for (int i = 0; i < 24; i++) {
                    double a = Mth.TWO_PI * i / 12, h = i * 0.12;
                    spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * (1.6 - h * 0.3), h, Math.sin(a) * (1.6 - h * 0.3)), new Vec3(0, 0.04, 0));
                }
                for (int i = 0; i < 30; i++) spawn(level, Reg.SPARK_FX.get(), lighter(c), at, jitter(r, 0.2).add(0, 0.35, 0));
                for (int i = 0; i < 28; i++) { // п. 4.76: столб огоньков над матрицей
                    double a = r.nextDouble() * Mth.TWO_PI, rr = r.nextDouble() * 0.6;
                    MagicLight.glow(level, i % 4 == 0 ? 0xFFFFFF : c, at.x + Math.cos(a) * rr, at.y + r.nextDouble() * 0.5, at.z + Math.sin(a) * rr,
                            0, 0.08 + r.nextDouble() * 0.12, 0, 1.3f);
                }
                shake(at, 0.25f, 4, 12);
            }
            case EMBERS -> {
                Vec3 ground = at.add(0, 0.05, 0);
                for (int i = 0; i < 44; i++) {
                    double a = r.nextDouble() * Mth.TWO_PI, d = s * (0.6 + r.nextDouble() * 0.55);
                    double ox = Math.cos(a), oz = Math.sin(a);
                    Vec3 q = ground.add(ox * d, 0, oz * d);
                    level.addParticle(i % 2 == 0 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, true, q.x, q.y, q.z,
                            ox * 0.03, 0.03 + r.nextDouble() * 0.05, oz * 0.03);
                    if (i % 3 == 0) MagicLight.glow(level, i % 6 == 0 ? lighter(c) : c, q.x, q.y + 0.15, q.z,
                            ox * 0.02, 0.04 + r.nextDouble() * 0.07, oz * 0.02, 1.2f);
                    if (i % 4 == 0) spawn(level, Reg.SPARK_FX.get(), lighter(c), q, new Vec3(ox * 0.06, 0.22 + r.nextDouble() * 0.22, oz * 0.06));
                }
                spawn(level, Reg.RING_FX.get(), lighter(c), ground.add(0, 0.03, 0), new Vec3(s * 1.15, 0, 0));
            }
            case UNLOCK -> {
                boolean own = mc.options.getCameraType().isFirstPerson() && mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(at.add(0, 1.6, 0)) < 1.5;
                double wide = own ? 2.8 : 0.9;
                for (int i = 0; i < 12; i++) {
                    double a = Mth.TWO_PI * i / 12;
                    // от первого лица — кругом пошире и у ног: вплотную к глазам знаки закрывали бы весь экран (п. 4.118)
                    spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * wide, 0.2 + i * (own ? 0.05 : 0.12), Math.sin(a) * wide), new Vec3(0, 0.03, 0));
                }
                for (int i = 0; i < 10; i++) spawn(level, Reg.SPARK_FX.get(), lighter(c), at.add(0, own ? 0.2 : 1, 0), jitter(r, 0.15).add(0, 0.15, 0));
            }
            default -> SpellFx.play(level, Fx.Kind.values()[p.kind()], at, dir, c, s, r);
        }
    }

    static void spawn(ClientLevel level, ParticleType<ColorParticleOption> type, int rgb, Vec3 at, Vec3 v) {
        spawn(level, type, rgb, at, v, 1f);
    }

    /** size — множитель размера (0,1…2): передаётся в альфа-канале цвета, см. {@link FxParticles}. */
    static void spawn(ClientLevel level, ParticleType<ColorParticleOption> type, int rgb, Vec3 at, Vec3 v, float size) {
        int a = Mth.clamp(Math.round(size * 128f), 13, 255);
        level.addParticle(ColorParticleOption.create(type, a << 24 | rgb & 0xFFFFFF), true, at.x, at.y, at.z, v.x, v.y, v.z);
    }

    static Vec3 jitter(RandomSource r, double k) {
        return new Vec3((r.nextDouble() - 0.5) * 2 * k, (r.nextDouble() - 0.5) * 2 * k, (r.nextDouble() - 0.5) * 2 * k);
    }

    static int lighter(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        return ((r + 255) / 2 << 16) | ((g + 255) / 2 << 8) | (b + 255) / 2;
    }

    /** Тряска: amount на расстоянии ≤ near, плавно до нуля к far. */
    static void shake(Vec3 at, float amount, double near, double far) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        double d = player.position().distanceTo(at);
        float k = d <= near ? 1f : d >= far ? 0f : (float) (1 - (d - near) / (far - near));
        trauma = Math.min(1f, Math.max(trauma, amount * k));
    }

    /** Толчок камеры от своего попадания (п. 4.130): кивок вниз и крен (°), пружиной назад за четверть секунды. */
    private static float kickPitch, kickRoll, kickAge = 10f;

    static void kick(float pitch, float roll, float strength) {
        float k = Mth.clamp(strength, 0.4f, 1.5f);
        kickPitch = pitch * k;
        kickRoll = roll * k;
        kickAge = 0f;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        kickAge = Math.min(10f, kickAge + 1f);
        if (trauma > 0) trauma = Math.max(0f, trauma - 0.04f);
    }

    @SubscribeEvent
    static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        if (trauma <= 0 && kickAge >= 6f) return;
        Minecraft mc = Minecraft.getInstance();
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0) return;
        float ka = kickAge + (float) event.getPartialTick();
        if (ka < 6f && mc.options.getCameraType().isFirstPerson()) {
            float w = Mth.sin(ka / 6f * Mth.PI) * (1f - ka / 6f) * 1.6f * scale;
            event.setPitch(event.getPitch() + kickPitch * w);
            event.setRoll(event.getRoll() + kickRoll * w);
        }
        if (trauma <= 0) return;
        float t = (float) ((mc.level == null ? 0 : mc.level.getGameTime()) + event.getPartialTick());
        float k = trauma * trauma * scale;
        event.setYaw(event.getYaw() + k * 3.5f * wave(t * 1.7f));
        event.setPitch(event.getPitch() + k * 2.8f * wave(t * 1.9f + 10f));
        event.setRoll(event.getRoll() + k * 3.0f * wave(t * 2.3f + 20f));
    }

    private static float wave(float t) {
        return (Mth.sin(t) + 0.6f * Mth.sin(t * 2.37f + 1.3f) + 0.35f * Mth.sin(t * 4.1f + 2.1f)) / 1.95f;
    }
}
