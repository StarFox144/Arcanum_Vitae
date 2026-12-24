package arcanum.client;

import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import static arcanum.client.WorldFx.jitter;
import static arcanum.client.WorldFx.lighter;
import static arcanum.client.WorldFx.spawn;

/**
 * Эффекты печатей (п. 4.61): из частиц отклика мира (искры, знаки, кольца, клубы) и магических кругов. Цвет — эссенция
 * печати (Искра и Цепь — огонь, Разлом — земля, Порыв и Шаг — ветер, Огонёк и Оберег — порядок, Стазис — вода …).
 * Сервер шлёт одно сообщение ({@link Fx}), клиент рисует десятки частиц.
 */
final class SpellFx {
    private SpellFx() {}

    static void play(ClientLevel level, Fx.Kind kind, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        switch (kind) {
            case CIRCLE -> circle(level, at, dir, c, s, r);
            case ARC -> arc(level, at, dir, c, s, r);
            case BURST -> burst(level, at, c, s, r);
            case GUST -> gust(level, at, dir, c, r);
            case CAGE -> cage(level, at, c, s, r);
            case WARD -> ward(level, at, c, s, r);
            case DASH -> dash(level, at, dir, c, r);
            case TELEPORT -> teleport(level, at, c, r);
            case BLOCK -> block(level, at, dir, c, r);
            case BLOOM -> bloom(level, at, c, r);
            case LANCE -> lance(level, at, dir, c, s, r);
            case MEND -> mend(level, at, c, s, r);
            case SPIKE -> spike(level, at, c, s, r);
            case VORTEX -> vortex(level, at, dir, c, s, r);
            case FIREBURST -> fireburst(level, at, c, s, r);
            case CRAFT -> craft(level, at, c, s, r);
            case BLADE -> blade(level, at, dir, c, s, r);
            case QUAKE -> quake(level, at, dir, c, s, r);
            case DRAIN -> drain(level, at, dir, c, s, r);
            case METEOR -> meteor(level, at, dir, c, s, r);
            case IMPACT -> impact(level, at, c, s, r);
            case GROWTH -> growth(level, at, c, s, r);
            case SENSE -> sense(level, at, c, s, r);
            case LEVITATE -> levitate(level, at, c, s, r);
            case BRIDGE -> bridge(level, at, c, r);
            case ORE -> OreSight.add(level, net.minecraft.core.BlockPos.containing(at.add(0.5, 0.5, 0.5)), c, (int) dir.x);
            case WAVE -> wave(level, at, dir, c, s, r);
            case SHRIEK -> shriek(level, at, dir, c, r);
            case MARK -> mark(level, at, c, s, r);
            case SPLASH -> splash(level, at, c, s, r);
            case GEYSER -> geyser(level, at, c, s, r);
            case FISSURE -> fissure(level, at, dir, c, s, r);
            case GATE -> gate(level, at, c, s, r);
            case SHATTER -> shatter(level, at, c, s, r);
            case AIM -> aim(level, at, c, s, r);
            case PILLAR -> pillar(level, at, c, s, r);
            case FANFARE -> fanfare(level, at, dir, c, r);
            case BLOSSOM -> blossom(level, at, c, s, r);
            case TIDE -> tide(level, at, dir, c, r);
            case ORGAN -> organ(level, at, dir, c, s, r);
            case TOLL -> toll(level, at, dir, c, s, r);
            case LAMENT -> lament(level, at, dir, c, r);
            case REEL -> net.minecraft.client.Minecraft.getInstance().particleEngine.add(new FxParticles.Reel(level, at, dir.x, dir.y,
                    (int) dir.z / 256, (int) dir.z % 256, c));
            case CANOPY -> canopy(level, at, dir, c, s, r);
            case NEEDLE -> needle(level, at, dir, c, s, r);
            case COMB -> net.minecraft.client.Minecraft.getInstance().particleEngine.add(dir.y < 0 ? new FxParticles.Comb(level, at, (int) Math.round(dir.z), s, c)
                    : new FxParticles.Comb(level, at, (int) Math.round(dir.x), (int) Math.round(dir.y), (int) Math.round(dir.z), s, c));
            case SWARM -> swarm(level, at, dir, c, r);
            case WINGBEAT -> wingbeat(level, at, dir.x, c, s, r);
            default -> {
            }
        }
    }

    static Vec3 unit(Vec3 v, Vec3 fallback) {
        return v.lengthSqr() < 1e-6 ? fallback : v.normalize();
    }

    /** Два вектора, перпендикулярных n, — для обода круга и смещений поперёк. */
    static Vec3[] basis(Vec3 n) {
        Vec3 up = Math.abs(n.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 a = n.cross(up).normalize();
        return new Vec3[]{a, n.cross(a).normalize()};
    }

    static void ring(ClientLevel level, Vec3 at, Vec3 normal, int c, double radius) {
        spawn(level, Reg.CIRCLE_FX.get(), c, at, normal.scale(radius));
    }

    /** Круг с непрозрачностью opacity (0…1). */
    static void ring(ClientLevel level, Vec3 at, Vec3 normal, int c, double radius, float opacity) {
        spawn(level, Reg.CIRCLE_FX.get(), c, at, normal.scale(radius), opacity);
    }

    static void circle(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        Vec3 n = unit(dir, new Vec3(0, 1, 0));
        ring(level, at, n, c, s);
        ring(level, at.add(n.scale(0.18)), n, lighter(c), s * 0.62);
        Vec3[] b = basis(n);
        for (int i = 0; i < 12; i++) {
            double a = Mth.TWO_PI * i / 12 + r.nextDouble() * 0.3;
            Vec3 rim = b[0].scale(Math.cos(a) * s).add(b[1].scale(Math.sin(a) * s));
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : lighter(c), at.add(rim), rim.scale(0.04).add(n.scale(0.05)), 1.2f);
        }
        for (int i = 0; i < 4; i++) {
            double a = Mth.TWO_PI * i / 4 + r.nextDouble();
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(b[0].scale(Math.cos(a) * s * 0.55)).add(b[1].scale(Math.sin(a) * s * 0.55)), n.scale(0.03));
        }
    }

    /**
     * Молния (п. 4.74): настоящий разряд — частица bolt (ломаная с ответвлениями, мерцает), рядом второй, тоньше;
     * электрические искры по пути, на конце — вспышка, сноп искр и толчок камеры. s < 0.9 — тонкая трещина (Разлом).
     */
    static void arc(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double len = dir.length();
        if (len < 1e-3) return;
        boolean thin = s < 0.9f;
        spawn(level, Reg.BOLT_FX.get(), c, at, dir, thin ? 0.85f : 1.2f);
        if (!thin) spawn(level, Reg.BOLT_FX.get(), lighter(c), at, dir, 0.6f);
        for (int i = 0; i < (thin ? 3 : 9); i++) {
            Vec3 p = at.add(dir.scale(r.nextDouble()));
            level.addParticle(arcanum.core.Fx.spark(lighter(c), 1f), p.x, p.y, p.z, (r.nextDouble() - 0.5) * 0.4, (r.nextDouble() - 0.5) * 0.4,
                    (r.nextDouble() - 0.5) * 0.4);
        }
        Vec3 end = at.add(dir);
        if (thin) {
            for (int i = 0; i < 5; i++) spawn(level, Reg.SPARK_FX.get(), lighter(c), end, jitter(r, 0.15), 1.1f);
            return;
        }
        FxParticles.flare(level, c, end.x, end.y, end.z, 1.8f);
        for (int i = 0; i < 12; i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : lighter(c), end, jitter(r, 0.3), 1.6f);
        for (int i = 0; i < 6; i++) {
            level.addParticle(arcanum.core.Fx.spark(lighter(c), 1f), end.x, end.y, end.z, (r.nextDouble() - 0.5) * 0.8, r.nextDouble() * 0.5,
                    (r.nextDouble() - 0.5) * 0.8);
        }
        WorldFx.shake(end, 0.3f, 3, 12);
    }

    /**
     * Создание на устройстве (п. 4.76): рунный круг под устройством вспыхивает и гаснет, огоньки взлетают спиралью
     * из круга к предмету, светлые искры разлетаются — видно, что «сработало».
     */
    static void craft(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        Vec3 floor = at.add(0, -0.95, 0);
        ring(level, floor.add(0, 0.05, 0), new Vec3(0, 1, 0), c, 1.1 * s, 0.85f);
        ring(level, at.add(0, 0.1, 0), new Vec3(0, 1, 0), lighter(c), 0.55 * s, 0.6f);
        for (int i = 0; i < 18; i++) {
            double a = Mth.TWO_PI * i / 18, rr = 0.9 * s;
            Vec3 p = floor.add(Math.cos(a) * rr, 0.1, Math.sin(a) * rr);
            MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : c, p.x, p.y, p.z, -Math.sin(a) * 0.04 - Math.cos(a) * 0.02, 0.06 + r.nextDouble() * 0.04,
                    Math.cos(a) * 0.04 - Math.sin(a) * 0.02, 1.1f);
        }
        for (int i = 0; i < 12; i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : lighter(c), at, jitter(r, 0.15).add(0, 0.12, 0), 1.0f);
    }

    /** Огненный взрыв Искры (п. 4.74): пламя врассыпную, лава, дым, вспышка; с Расширением (s > 1.2) — взрыв. */
    static void fireburst(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        burst(level, at, c, s, r);
        for (int i = 0; i < 18 * s; i++) {
            Vec3 v = jitter(r, 0.18);
            level.addParticle(ParticleTypes.FLAME, at.x, at.y, at.z, v.x, v.y + 0.04, v.z);
        }
        for (int i = 0; i < 3; i++) level.addParticle(ParticleTypes.LAVA, at.x, at.y, at.z, 0, 0, 0);
        for (int i = 0; i < 5; i++) {
            level.addParticle(ParticleTypes.LARGE_SMOKE, at.x + (r.nextDouble() - 0.5) * 0.6, at.y + r.nextDouble() * 0.4,
                    at.z + (r.nextDouble() - 0.5) * 0.6, 0, 0.03, 0);
        }
        FxParticles.flare(level, c, at.x, at.y, at.z, 1.1f + 0.5f * s);
        WorldFx.shake(at, 0.15f * s, 3, 10);
    }

    /** Отрезок молнии: белое ядро частыми искрами и цветное свечение вокруг — крупнее и реже. */
    static void segment(ClientLevel level, Vec3 a, Vec3 b, int c, RandomSource r) {
        double len = a.distanceTo(b);
        int i = 0;
        for (double k = 0; k <= len; k += 0.06, i++) {
            Vec3 p = a.lerp(b, k / Math.max(1e-6, len));
            spawn(level, Reg.SPARK_FX.get(), 0xFFFFFF, p, jitter(r, 0.005), 1.3f);
            if (i % 3 == 0) spawn(level, Reg.SPARK_FX.get(), c, p.add(jitter(r, 0.04)), jitter(r, 0.01), 2f);
        }
    }

    static void burst(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        for (int i = 0; i < 22 * s; i++) spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? lighter(c) : c, at, jitter(r, 0.35), 1.4f);
        spawn(level, Reg.SPARK_FX.get(), lighter(c), at, Vec3.ZERO, 2f);
        spawn(level, Reg.RING_FX.get(), c, at.add(0, -0.1, 0), new Vec3(1.6 * s, 0, 0));
        ring(level, at, new Vec3(0, 1, 0), c, 0.8 * s);
        for (int i = 0; i < 5; i++) spawn(level, Reg.PUFF_FX.get(), 0x5A4A44, at.add(jitter(r, 0.3)), jitter(r, 0.04).add(0, 0.03, 0));
        for (int i = 0; i < 3; i++) spawn(level, Reg.GLYPH_FX.get(), c, at.add(jitter(r, 0.5)), new Vec3(0, 0.04, 0));
    }

    static void gust(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        Vec3 n = unit(dir, new Vec3(0, 0, 1));
        Vec3[] b = basis(n);
        ring(level, at.add(n.scale(0.9)), n, c, 0.9);
        for (int i = 0; i < 26; i++) {
            double d = 0.6 + r.nextDouble() * 1.4, spread = 0.15 + d * 0.25;
            Vec3 p = at.add(n.scale(d)).add(b[0].scale((r.nextDouble() - 0.5) * spread)).add(b[1].scale((r.nextDouble() - 0.5) * spread));
            spawn(level, Reg.PUFF_FX.get(), 0xE8F4EC, p, n.scale(0.25 + r.nextDouble() * 0.2).add(jitter(r, 0.04)));
        }
        for (int i = 0; i < 18; i++) {
            Vec3 p = at.add(n.scale(0.5)).add(b[0].scale((r.nextDouble() - 0.5) * 0.6)).add(b[1].scale((r.nextDouble() - 0.5) * 0.6));
            spawn(level, Reg.SPARK_FX.get(), lighter(c), p, n.scale(0.7 + r.nextDouble() * 0.4).add(jitter(r, 0.08)), 1.1f);
        }
        // п. 4.74: ванильные вихри ветра — видно, что это ветер
        for (int i = 0; i < 3; i++) {
            Vec3 p = at.add(n.scale(1.2 + i * 1.4)).add(b[0].scale((r.nextDouble() - 0.5) * 0.8)).add(b[1].scale((r.nextDouble() - 0.5) * 0.6));
            level.addParticle(ParticleTypes.GUST, p.x, p.y, p.z, 0, 0, 0);
        }
        for (int i = 0; i < 8; i++) {
            double d = 0.8 + r.nextDouble() * 4;
            Vec3 p = at.add(n.scale(d)).add(b[0].scale((r.nextDouble() - 0.5) * d * 0.6)).add(b[1].scale((r.nextDouble() - 0.5) * d * 0.5));
            level.addParticle(ParticleTypes.SMALL_GUST, p.x, p.y, p.z, 0, 0, 0);
        }
        for (int i = 0; i < 24; i++) { // витая спираль ветра
            double t = i / 24.0, a = t * Mth.TWO_PI * 2.5;
            Vec3 p = at.add(n.scale(0.6 + t * 4)).add(b[0].scale(Math.cos(a) * (0.3 + t))).add(b[1].scale(Math.sin(a) * (0.3 + t)));
            spawn(level, Reg.SPARK_FX.get(), c, p, n.scale(0.15), 0.9f);
        }
    }

    private static final net.minecraft.core.particles.ParticleOptions STONE_CRUMB = new net.minecraft.core.particles.BlockParticleOption(
            ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());

    static void cage(ClientLevel level, Vec3 at, int c, float h, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        double rad = 0.55 + h * 0.2;
        // п. 4.74: снег кружит, огоньки застыли в воздухе — время остановилось
        for (int i = 0; i < 10; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            // п. 4.126: Каменная кожа держит не холодом, а камнем — вместо снега крошка
            level.addParticle(c == arcanum.brew.Brew.STONESKIN.color ? STONE_CRUMB : ParticleTypes.SNOWFLAKE, at.x + Math.cos(a) * rad,
                    at.y + r.nextDouble() * h, at.z + Math.sin(a) * rad, -Math.sin(a) * 0.03, 0.0, Math.cos(a) * 0.03);
        }
        for (int i = 0; i < 4; i++) {
            double a = Mth.TWO_PI * i / 4 + r.nextDouble();
            spawn(level, Reg.SPARK_FX.get(), 0xFFFFFF, at.add(Math.cos(a) * rad, r.nextDouble() * h, Math.sin(a) * rad), Vec3.ZERO);
        }
        ring(level, at.add(0, 0.08, 0), up, c, rad * 1.25);
        ring(level, at.add(0, h * 0.5, 0), up, lighter(c), rad);
        ring(level, at.add(0, h + 0.05, 0), up, c, rad * 0.85);
        for (int i = 0; i < 8; i++) {
            double a = Mth.TWO_PI * i / 8 + r.nextDouble() * 0.4;
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * rad, r.nextDouble() * h, Math.sin(a) * rad), new Vec3(0, 0.01, 0));
        }
        for (int i = 0; i < 12; i++) {
            spawn(level, Reg.SPARK_FX.get(), 0xF0FAFF, at.add((r.nextDouble() - 0.5) * rad * 2, h + 0.3, (r.nextDouble() - 0.5) * rad * 2),
                    new Vec3(0, -0.05, 0), 0.9f);
        }
    }

    /**
     * Оберег (каждую секунду удержания): яркий круг под ногами на весь радиус щита и две полупрозрачные вертикальные дуги
     * вокруг тела — иначе от первого лица купол слепил; знаки — по краю щита.
     */
    static void ward(ClientLevel level, Vec3 at, int c, float radius, RandomSource r) {
        Vec3 mid = at.add(0, 1.0, 0);
        ring(level, at.add(0, 0.06, 0), new Vec3(0, 1, 0), c, radius);
        double rr = Math.min(1.6, radius * 0.75);
        for (int i = 0; i < 2; i++) {
            double a = Mth.HALF_PI * i + level.getGameTime() * 0.05;
            ring(level, mid, new Vec3(Math.cos(a), 0, Math.sin(a)), i == 1 ? lighter(c) : c, rr, 0.35f);
        }
        for (int i = 0; i < 6; i++) {
            double a = Mth.TWO_PI * i / 6 + r.nextDouble() * 0.4;
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * radius, 0.1 + r.nextDouble() * 0.5, Math.sin(a) * radius), new Vec3(0, 0.03, 0));
        }
        // п. 4.74: по куполу оберега вспыхивают светлые огоньки — видна граница защиты
        for (int i = 0; i < 6; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, h = r.nextDouble() * Mth.HALF_PI;
            Vec3 p = at.add(Math.cos(a) * Math.cos(h) * radius, 0.1 + Math.sin(h) * radius * 0.9, Math.sin(a) * Math.cos(h) * radius);
            spawn(level, Reg.SPARK_FX.get(), 0xFFFFFF, p, new Vec3(0, 0.005, 0));
        }
    }

    static void dash(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        double len = dir.length();
        Vec3 n = unit(dir, new Vec3(0, 0, 1));
        // п. 4.74: малые вихри ветра у ног на старте и чуть позади финиша, по следу — облачка у земли;
        // всё ниже взгляда, иначе камера (и от третьего лица — на следе) окажется внутри вихря
        Vec3 fin = at.add(dir).subtract(n.scale(1.2));
        for (int i = 0; i < 3; i++) {
            level.addParticle(ParticleTypes.SMALL_GUST, at.x + (r.nextDouble() - 0.5) * 0.8, at.y + 0.15 + r.nextDouble() * 0.35,
                    at.z + (r.nextDouble() - 0.5) * 0.8, 0, 0, 0);
        }
        for (int i = 0; i < 2; i++) {
            level.addParticle(ParticleTypes.SMALL_GUST, fin.x + (r.nextDouble() - 0.5) * 0.6, fin.y + 0.1 + r.nextDouble() * 0.2,
                    fin.z + (r.nextDouble() - 0.5) * 0.6, 0, 0, 0);
        }
        for (double k = 0.4; k < len - 5.5; k += 0.7) {
            Vec3 p = at.add(n.scale(k));
            level.addParticle(ParticleTypes.CLOUD, p.x, p.y + 0.1 + r.nextDouble() * 0.2, p.z, n.x * 0.05, 0.01, n.z * 0.05);
        }
        ring(level, at.add(0, 1, 0), n, c, 1.0);
        ring(level, at.add(dir).add(0, 1, 0), n, lighter(c), 0.8);
        for (double k = 0; k <= len; k += 0.35) {
            // в последних шагах — у земли и мельче: от третьего лица там стоит камера
            boolean nearCam = k > len - 5.5;
            Vec3 p = at.add(n.scale(k)).add(0, nearCam ? 0.15 + r.nextDouble() * 0.35 : 0.4 + r.nextDouble() * 1.2, 0);
            spawn(level, Reg.PUFF_FX.get(), 0xE4F0E8, p, jitter(r, 0.03), nearCam ? 0.5f : 0.8f);
            spawn(level, Reg.SPARK_FX.get(), r.nextBoolean() ? c : lighter(c), p, n.scale(0.25).add(jitter(r, 0.05)), 1.1f);
        }
    }

    static void teleport(ClientLevel level, Vec3 at, int c, RandomSource r) {
        // п. 4.74: частицы портала стягиваются к телу, обратный портал поднимается столбом, вспышка
        for (int i = 0; i < 30; i++) {
            level.addParticle(ParticleTypes.PORTAL, at.x, at.y + 1.0, at.z, (r.nextDouble() - 0.5) * 2.4, (r.nextDouble() - 0.5) * 2.0,
                    (r.nextDouble() - 0.5) * 2.4);
        }
        for (int i = 0; i < 18; i++) {
            level.addParticle(ParticleTypes.REVERSE_PORTAL, at.x + (r.nextDouble() - 0.5) * 0.7, at.y + r.nextDouble() * 2, at.z + (r.nextDouble() - 0.5) * 0.7,
                    0, 0.06, 0);
        }
        FxParticles.flare(level, c, at.x, at.y + 1.0, at.z, 1.8f);
        ring(level, at.add(0, 0.06, 0), new Vec3(0, 1, 0), c, 1.4);
        ring(level, at.add(0, 2.1, 0), new Vec3(0, 1, 0), lighter(c), 0.8);
        for (int i = 0; i < 18; i++) {
            double t = i / 18.0, a = t * Mth.TWO_PI * 2;
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * 0.9, t * 2.2, Math.sin(a) * 0.9), new Vec3(0, 0.04, 0));
        }
        for (int i = 0; i < 26; i++) {
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : lighter(c), at.add((r.nextDouble() - 0.5) * 0.8, r.nextDouble() * 0.5, (r.nextDouble() - 0.5) * 0.8),
                    new Vec3(0, 0.25 + r.nextDouble() * 0.25, 0), 1.2f);
        }
        for (int i = 0; i < 8; i++) spawn(level, Reg.PUFF_FX.get(), c, at.add(jitter(r, 0.6)).add(0, 0.3, 0), new Vec3(0, 0.03, 0));
    }

    static void block(ClientLevel level, Vec3 at, Vec3 face, int c, RandomSource r) {
        Vec3 n = unit(face, new Vec3(0, 1, 0));
        for (int i = 0; i < 8; i++) { // п. 4.74: знаки чар слетаются к блоку, как к столу зачарования
            level.addParticle(ParticleTypes.ENCHANT, at.x, at.y, at.z, n.x * 1.2 + (r.nextDouble() - 0.5) * 1.4,
                    n.y * 1.2 + (r.nextDouble() - 0.5) * 1.4, n.z * 1.2 + (r.nextDouble() - 0.5) * 1.4);
        }
        ring(level, at.add(n.scale(0.52)), n, c, 0.6);
        for (int i = 0; i < 12; i++) {
            Vec3 off = jitter(r, 1).normalize().scale(0.9);
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : lighter(c), at.add(off), off.scale(-0.09), 1.1f);
        }
        for (int i = 0; i < 2; i++) spawn(level, Reg.GLYPH_FX.get(), c, at.add(n.scale(0.6)).add(jitter(r, 0.3)), n.scale(0.03));
        spawn(level, Reg.PUFF_FX.get(), 0x6A5A50, at, jitter(r, 0.03), 0.9f);
    }

    // ---------- стихийные печати (п. 4.68) ----------

    /**
     * Ледяное копьё: белое ядро частыми искрами, вокруг — витая нить инея цвета печати и редкий снег; в конце — осколки
     * врассыпную, круг поперёк луча и облачко морозного пара. s > 1 — Расширение: осколков больше, круг шире.
     */
    static void lance(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double len = dir.length();
        if (len < 1e-3) return;
        Vec3 n = dir.scale(1 / len);
        Vec3[] b = basis(n);
        spawn(level, Reg.BEAM_FX.get(), c, at, dir, 1.3f); // п. 4.74: сплошной ледяной луч
        Vec3 tip = at.add(dir);
        var ice = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.ICE.defaultBlockState());
        for (int j = 0; j < 12; j++) level.addParticle(ice, tip.x, tip.y, tip.z, (r.nextDouble() - 0.5) * 0.4, r.nextDouble() * 0.3, (r.nextDouble() - 0.5) * 0.4);
        for (int j = 0; j < 6; j++) level.addParticle(ParticleTypes.ITEM_SNOWBALL, tip.x, tip.y, tip.z, 0, 0, 0);
        int i = 0;
        for (double k = 0; k <= len; k += 0.25, i++) {
            Vec3 p = at.add(n.scale(k));
            double a = k * 5.5; // два витка на блок
            Vec3 helix = b[0].scale(Math.cos(a) * 0.16).add(b[1].scale(Math.sin(a) * 0.16));
            spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? lighter(c) : c, p.add(helix), helix.scale(0.08), 1.3f);
            if (r.nextFloat() < 0.18f) level.addParticle(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE, p.x, p.y, p.z,
                    (r.nextDouble() - 0.5) * 0.04, -0.02, (r.nextDouble() - 0.5) * 0.04);
        }
        Vec3 end = at.add(dir);
        ring(level, end.subtract(n.scale(0.1)), n, c, 0.55 * s);
        for (int j = 0; j < 16 * s; j++) {
            Vec3 v = jitter(r, 0.3).subtract(n.scale(0.08));
            spawn(level, Reg.SPARK_FX.get(), j % 3 == 0 ? 0xFFFFFF : j % 3 == 1 ? lighter(c) : c, end, v, 1.5f);
        }
        for (int j = 0; j < 8 * s; j++) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE, end.x, end.y, end.z,
                    (r.nextDouble() - 0.5) * 0.2, r.nextDouble() * 0.12, (r.nextDouble() - 0.5) * 0.2);
        }
        for (int j = 0; j < 4; j++) spawn(level, Reg.PUFF_FX.get(), 0xEAF8FF, end.add(jitter(r, 0.25)), jitter(r, 0.02).add(0, 0.015, 0));
        for (int j = 0; j < 2; j++) spawn(level, Reg.GLYPH_FX.get(), c, end.add(jitter(r, 0.4)), new Vec3(0, 0.03, 0));
    }

    /**
     * Исцеление: круг у ног (s — его радиус; с Расширением — во всю зону, со знаками по ободу), вокруг тела поднимается
     * спираль живого света, над головой — сердца.
     */
    static void mend(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        ring(level, at.add(0, 0.06, 0), up, c, Math.min(s, 1.2));
        if (s > 2) {
            ring(level, at.add(0, 0.05, 0), up, lighter(c), s, 0.5f);
            for (int i = 0; i < 8; i++) {
                double a = Mth.TWO_PI * i / 8;
                spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * s, 0.15, Math.sin(a) * s), new Vec3(0, 0.02, 0));
            }
        }
        int motes = s < 1 ? 12 : 26;
        double rad = s < 1 ? 0.45 : 0.7;
        for (int i = 0; i < motes; i++) {
            double t = i / (double) motes, a = t * Mth.TWO_PI * 2.5 + r.nextDouble() * 0.3;
            Vec3 p = at.add(Math.cos(a) * rad, t * 1.9, Math.sin(a) * rad);
            int col = i % 3 == 0 ? 0xFFFFFF : i % 3 == 1 ? lighter(c) : c;
            spawn(level, Reg.SPARK_FX.get(), col, p, new Vec3(-Math.sin(a) * 0.03, 0.05 + r.nextDouble() * 0.04, Math.cos(a) * 0.03), 1.2f);
        }
        for (int i = 0; i < 3; i++) {
            double a = Mth.TWO_PI * i / 3 + r.nextDouble();
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * rad, 0.4 + r.nextDouble() * 1.2, Math.sin(a) * rad), new Vec3(0, 0.04, 0));
        }
        for (int i = 0; i < (s < 1 ? 4 : 10); i++) { // п. 4.74: зелёные искорки жизни вокруг тела
            level.addParticle(ParticleTypes.HAPPY_VILLAGER, at.x + (r.nextDouble() - 0.5) * 1.0, at.y + 0.2 + r.nextDouble() * 1.7,
                    at.z + (r.nextDouble() - 0.5) * 1.0, 0, 0.02, 0);
        }
        for (int i = 0; i < (s < 1 ? 1 : 3); i++) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.HEART, at.x + (r.nextDouble() - 0.5) * 0.8, at.y + 2.0 + r.nextDouble() * 0.3,
                    at.z + (r.nextDouble() - 0.5) * 0.8, 0, 0.05, 0);
        }
    }

    /** Шип вырос: кольцо пыли по земле, искры цвета печати вверх вдоль шипа, тусклый круг под ним, лёгкий толчок. */
    static void spike(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        ring(level, at.add(0, 0.03, 0), new Vec3(0, 1, 0), c, 0.55 * s, 0.6f);
        // п. 4.74: шип вырывается из земли — крошки того блока, на котором стоит, и клуб пыли
        var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z));
        if (!ground.isAir()) {
            var crumbs = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground);
            for (int i = 0; i < 14; i++) {
                level.addParticle(crumbs, at.x + (r.nextDouble() - 0.5) * 0.8, at.y + 0.1, at.z + (r.nextDouble() - 0.5) * 0.8,
                        (r.nextDouble() - 0.5) * 0.3, 0.2 + r.nextDouble() * 0.3, (r.nextDouble() - 0.5) * 0.3);
            }
            level.addParticle(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.DUST_PILLAR, ground), at.x, at.y + 0.1, at.z, 0, 0.3, 0);
        }
        for (int i = 0; i < 5; i++) {
            double a = Mth.TWO_PI * i / 5 + r.nextDouble() * 0.5;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.PUFF_FX.get(), 0x9A8A74, at.add(out.scale(0.45)).add(0, 0.05, 0), out.scale(0.07).add(0, 0.01, 0), 0.75f);
        }
        for (int i = 0; i < 6; i++) {
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : lighter(c), at.add((r.nextDouble() - 0.5) * 0.4, 0.2 + r.nextDouble() * 1.2 * s,
                    (r.nextDouble() - 0.5) * 0.4), new Vec3(0, 0.08 + r.nextDouble() * 0.06, 0), 1.1f);
        }
        WorldFx.shake(at, 0.12f, 3, 8);
    }

    /**
     * Воронка (каждые 3 тика): два полупрозрачных кольца — большое и малое; искры и клубы рождаются по краю и летят к
     * центру по спирали; в центре — тёмное ядро в светлом ободке. К концу (dir.x → 1) всё стягивается теснее.
     */
    static void vortex(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double life = Mth.clamp(dir.x, 0, 1);
        double edge = s * (1 - 0.35 * life);
        Vec3 up = new Vec3(0, 1, 0);
        ring(level, at.add(0, -0.4, 0), up, c, edge * 0.85, 0.35f);
        ring(level, at, up, lighter(c), Math.max(0.6, edge * 0.35), 0.6f);
        for (int i = 0; i < 14; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, h = (r.nextDouble() - 0.5) * 2.0;
            Vec3 p = at.add(Math.cos(a) * edge, h, Math.sin(a) * edge);
            Vec3 in = at.subtract(p).normalize();
            Vec3 tangent = new Vec3(-Math.sin(a), 0, Math.cos(a));
            spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? lighter(c) : c, p, in.scale(0.16 + edge * 0.02).add(tangent.scale(0.14)), 1.2f);
        }
        for (int i = 0; i < 5; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            Vec3 p = at.add(Math.cos(a) * edge * 0.7, (r.nextDouble() - 0.5) * 1.2, Math.sin(a) * edge * 0.7);
            spawn(level, Reg.PUFF_FX.get(), 0x2A1A3A, p, at.subtract(p).scale(0.06).add(-Math.sin(a) * 0.08, 0, Math.cos(a) * 0.08), 1.2f);
        }
        // п. 4.74: частицы портала стягиваются с края к ядру, у ядра — клубы тьмы
        for (int i = 0; i < 8; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            level.addParticle(ParticleTypes.PORTAL, at.x, at.y, at.z, Math.cos(a) * edge, (r.nextDouble() - 0.5) * 1.6, Math.sin(a) * edge);
        }
        if (r.nextBoolean()) level.addParticle(ParticleTypes.SQUID_INK, at.x, at.y, at.z, (r.nextDouble() - 0.5) * 0.05, 0.0, (r.nextDouble() - 0.5) * 0.05);
        spawn(level, Reg.SPARK_FX.get(), 0x120818, at, Vec3.ZERO, 2.4f);
        spawn(level, Reg.SPARK_FX.get(), lighter(c), at.add(jitter(r, 0.15)), Vec3.ZERO, 1.6f);
        if (r.nextFloat() < 0.5f) {
            Vec3 g = at.add(jitter(r, 0.6));
            spawn(level, Reg.GLYPH_FX.get(), c, g, at.subtract(g).scale(0.04));
        }
    }

    // ---------- печати п. 4.80 ----------

    /** Серп Клинков ветра: летит сам (частица crescent); у навершия — клуб ветра и искры. */
    static void blade(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        spawn(level, Reg.CRESCENT_FX.get(), c, at, dir, s);
        Vec3 n = unit(dir, new Vec3(0, 0, 1));
        spawn(level, Reg.PUFF_FX.get(), 0xE8F6EE, at.add(n.scale(0.3)), n.scale(0.08).add(jitter(r, 0.02)), 0.7f);
        for (int i = 0; i < 4; i++) spawn(level, Reg.SPARK_FX.get(), lighter(c), at, n.scale(0.3 + r.nextDouble() * 0.2).add(jitter(r, 0.06)), 1f);
    }

    /**
     * Сотрясение. dir.x = 0 — посох ударил о землю: столб пыли, крошки земли, рунный круг, вспышка искр, сильная тряска.
     * Иначе — кольцо волны на радиусе dir.x: крошки того блока, по которому идёт, клубы пыли у земли, тонкий круг.
     */
    static void quake(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        double rad = dir.x;
        if (rad <= 1e-3) {
            var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z));
            if (!ground.isAir()) {
                var crumbs = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground);
                for (int i = 0; i < 30; i++) {
                    double a = r.nextDouble() * Mth.TWO_PI;
                    level.addParticle(crumbs, at.x + Math.cos(a) * 0.6, at.y + 0.1, at.z + Math.sin(a) * 0.6, Math.cos(a) * 0.3, 0.3 + r.nextDouble() * 0.4,
                            Math.sin(a) * 0.3);
                }
                for (int i = 0; i < 3; i++) {
                    level.addParticle(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.DUST_PILLAR, ground), at.x + (r.nextDouble() - 0.5),
                            at.y + 0.1, at.z + (r.nextDouble() - 0.5), 0, 0.4, 0);
                }
            }
            ring(level, at.add(0, 0.06, 0), up, c, 1.6, 0.9f);
            ring(level, at.add(0, 0.05, 0), up, lighter(c), s * 0.5, 0.45f);
            spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
            for (int i = 0; i < 16; i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : lighter(c), at.add(0, 0.2, 0),
                    jitter(r, 0.3).multiply(1, 0.4, 1).add(0, 0.25, 0), 1.3f);
            for (int i = 0; i < 8; i++) {
                double a = Mth.TWO_PI * i / 8;
                spawn(level, Reg.PUFF_FX.get(), 0x8A7A64, at.add(Math.cos(a) * 0.7, 0.1, Math.sin(a) * 0.7), new Vec3(Math.cos(a) * 0.12, 0.02, Math.sin(a) * 0.12), 1.1f);
            }
            WorldFx.shake(at, 0.7f, 5, 18);
            return;
        }
        int n = (int) Math.max(10, Math.round(rad * 7));
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.2;
            Vec3 p = at.add(Math.cos(a) * rad, 0.05, Math.sin(a) * rad);
            var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(p.x, p.y - 0.5, p.z));
            if (!ground.isAir() && i % 2 == 0) {
                level.addParticle(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground), p.x, p.y + 0.1, p.z,
                        Math.cos(a) * 0.12, 0.25 + r.nextDouble() * 0.25, Math.sin(a) * 0.12);
            }
            if (i % 3 == 0) spawn(level, Reg.PUFF_FX.get(), 0x9A8A74, p.add(0, 0.1, 0), new Vec3(Math.cos(a) * 0.06, 0.015, Math.sin(a) * 0.06), 0.8f);
        }
        ring(level, at.add(0, 0.07, 0), up, c, rad, 0.35f);
        WorldFx.shake(at, 0.18f, rad + 1, rad + 8);
    }

    /**
     * Кольцо звука Хора (п. 4.85): лежит на полу на нынешнем радиусе, светлое внутреннее кольцо, по ободу вверх летят
     * искры цвета голоса. Сервер шлёт его каждые 2 тика — кольцо будто растёт.
     */
    /** п. 4.88: метка под ударом из-под пола — тонкий круг (без знаков), огоньки и капли слизи вверх. */
    static void mark(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        // гладкие кольца, не рунный круг (CIRCLE_FX — с узором, п. 4.88 — без знаков)
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(s * 0.55, 0, 0));
        for (int i = 0; i < 12; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = Math.sqrt(r.nextDouble()) * s;
            Vec3 p = at.add(Math.cos(a) * d, 0.05, Math.sin(a) * d);
            spawn(level, Reg.GLOW_FX.get(), i % 3 == 0 ? lighter(c) : c, p, new Vec3(0, 0.02 + r.nextDouble() * 0.03, 0));
            if (i % 2 == 0) level.addParticle(ParticleTypes.ITEM_SLIME, p.x, p.y, p.z, 0, 0.15, 0);
        }
    }

    /** Цвет пыли от удара: в улье — восковая, в остальных местах — {@code stone}. */
    static int dust(int c, int stone) {
        return c == arcanum.boss.HiveQueen.WAX || c == arcanum.boss.HiveQueen.HONEY ? 0xE8CE94 : stone;
    }

    private static final net.minecraft.core.particles.ParticleOptions HONEY_CRUMB = new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.HONEYCOMB));

    /** Брызги всплеска: у мёда — янтарные крошки, у студня — слизь. */
    static net.minecraft.core.particles.ParticleOptions goo(int c) {
        return dust(c, 0) != 0 ? HONEY_CRUMB : ParticleTypes.ITEM_SLIME;
    }

    /** п. 4.88: всплеск студня — капли врассыпную, блёстки трёх цветов (опал), вспышка и кольцо. */
    static void splash(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        int[] opal = dust(c, 0) != 0 ? new int[]{0xFFFFFF, lighter(c), c, 0xFFE0A0, c} : new int[]{0xFFFFFF, lighter(c), c, 0xB8FFE8, 0xFFC8E8};
        for (int i = 0; i < 18 * s; i++) spawn(level, Reg.GLOW_FX.get(), opal[i % opal.length], at.add(jitter(r, 0.3 * s)),
                jitter(r, 0.1 * s).add(0, 0.03, 0));
        for (int i = 0; i < 12 * s; i++) level.addParticle(goo(c), at.x, at.y, at.z,
                (r.nextDouble() - 0.5) * 0.5 * s, 0.1 + r.nextDouble() * 0.3 * s, (r.nextDouble() - 0.5) * 0.5 * s);
        spawn(level, Reg.SPARK_FX.get(), 0xFFFFFF, at, Vec3.ZERO, 1.8f);
        spawn(level, Reg.RING_FX.get(), c, at, new Vec3(0.55 * s, 0, 0));
    }

    /**
     * п. 4.94: трещина разлома — по полу от точки на dir светится тонкая щель (лента луча у самого пола), из неё сыплются
     * крошки пола, вдоль неё поднимаются огоньки и клубы пыли. Сервер шлёт её каждые 4 тика, пока трещина «бежит».
     */
    static void fissure(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double len = dir.length();
        if (len < 1e-3) return;
        Vec3 d = dir.scale(1 / len), side = new Vec3(-d.z, 0, d.x);
        spawn(level, Reg.BEAM_FX.get(), c, at.add(0, 0.04, 0), dir, 0.32f * s);
        for (double k = 0.3; k < len; k += 0.45) {
            double w = (r.nextDouble() - 0.5) * 0.35;
            Vec3 p = at.add(d.scale(k)).add(side.scale(w));
            var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(p.x, p.y - 0.5, p.z));
            if (!ground.isAir() && r.nextInt(3) == 0) level.addParticle(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground),
                    p.x, p.y + 0.05, p.z, w * 0.2, 0.12 + r.nextDouble() * 0.15, 0);
            if (r.nextInt(3) == 0) MagicLight.glow(level, r.nextInt(3) == 0 ? lighter(c) : c, p.x, p.y + 0.08, p.z, 0, 0.02 + r.nextDouble() * 0.02, 0, 0.9f);
            if (r.nextInt(7) == 0) spawn(level, Reg.PUFF_FX.get(), 0x8A7E90, p.add(0, 0.1, 0), new Vec3(side.x * w * 0.1, 0.015, side.z * w * 0.1), 0.7f);
        }
        WorldFx.shake(at, 0.1f, len * 0.6, len + 6);
    }

    /**
     * п. 4.94: портал Врат на полу — кольца (наружное тёмное, внутреннее светлое), вихрь частиц портала к середине,
     * обратный портал поднимается столбом, огоньки бегут по ободу. Сервер шлёт его каждые 4 тика, пока портал открыт.
     */
    static void gate(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(s * 0.6, 0, 0));
        spawn(level, Reg.RING_FX.get(), 0x2A1A3A, at.add(0, 0.04, 0), new Vec3(s * 0.85, 0, 0));
        double spin = (level.getGameTime() % 40) / 40.0 * Mth.TWO_PI;
        for (int i = 0; i < 10; i++) {
            double a = spin + Mth.TWO_PI * i / 10;
            Vec3 rim = new Vec3(Math.cos(a) * s, 0.12, Math.sin(a) * s);
            MagicLight.glow(level, i % 2 == 0 ? lighter(c) : c, at.x + rim.x, at.y + rim.y, at.z + rim.z, -Math.sin(a) * 0.05, 0.02, Math.cos(a) * 0.05, 1.1f);
            level.addParticle(ParticleTypes.PORTAL, at.x + rim.x, at.y + 0.3, at.z + rim.z, -rim.x * 0.9, 0.1, -rim.z * 0.9);
        }
        for (int i = 0; i < 4; i++) {
            level.addParticle(ParticleTypes.REVERSE_PORTAL, at.x + (r.nextDouble() - 0.5) * s, at.y + 0.1, at.z + (r.nextDouble() - 0.5) * s,
                    0, 0.08 + r.nextDouble() * 0.06, 0);
        }
    }

    /**
     * п. 4.94: камень разбился о пол — вспышка, осколки сланца и крошки пола врассыпную, клубы пыли кольцом на весь
     * радиус, светлое кольцо, искры цвета удара вверх, тряска по силе.
     */
    static void shatter(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        boolean wax = dust(c, 0) != 0; // в улье летят соты и восковая пыль, а не сланец
        var slate = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK,
                (wax ? net.minecraft.world.level.block.Blocks.HONEYCOMB_BLOCK : net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES).defaultBlockState());
        var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z));
        var crumbs = ground.isAir() ? slate : new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground);
        for (int i = 0; i < 24 + 12 * s; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, v = 0.12 + r.nextDouble() * 0.25 * s;
            level.addParticle(i % 2 == 0 ? slate : crumbs, at.x, at.y + 0.4, at.z, Math.cos(a) * v, 0.25 + r.nextDouble() * 0.45, Math.sin(a) * v);
        }
        int n = (int) (8 + 4 * s);
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.3;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.PUFF_FX.get(), dust(c, 0x6E6672), at.add(out.scale(0.4 * s)).add(0, 0.15, 0), out.scale(0.06 + 0.03 * s).add(0, 0.02, 0), 0.8f + 0.25f * s);
        }
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(s * 0.55, 0, 0));
        for (int i = 0; i < 10 + 4 * s; i++) spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, at.add(0, 0.3, 0),
                jitter(r, 0.3).multiply(1, 0.5, 1).add(0, 0.3, 0), 1.3f);
        if (s >= 2.5f) for (int i = 0; i < 7; i++) // большой удар: столб пыли (ванильный взрыв вблизи — плоское серое пятно)
            spawn(level, Reg.PUFF_FX.get(), dust(c, 0x6E6672), at.add(jitter(r, 0.5)).add(0, 0.3 + i * 0.12, 0), jitter(r, 0.05).add(0, 0.07 + r.nextDouble() * 0.06, 0), 1.7f);
        WorldFx.shake(at, Math.min(1f, 0.25f + 0.15f * s), s + 4, s + 18);
    }

    /**
     * п. 4.94: метка, куда упадёт камень или приземлится Страж (strength — радиус): гладкие кольца (не рунный круг),
     * сверху сыплется каменная пыль, по ободу — огоньки. Сервер шлёт её каждые 4 тика, пока камень летит.
     */
    static void aim(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(s * 0.45, 0, 0));
        var dust = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.FALLING_DUST, net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState());
        for (int i = 0; i < 3 + s; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = Math.sqrt(r.nextDouble()) * s;
            level.addParticle(dust, at.x + Math.cos(a) * d, at.y + 4 + r.nextDouble() * 2, at.z + Math.sin(a) * d, 0, 0, 0);
        }
        for (int i = 0; i < 6; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            MagicLight.glow(level, i % 2 == 0 ? lighter(c) : c, at.x + Math.cos(a) * s, at.y + 0.1, at.z + Math.sin(a) * s, 0, 0.03, 0, 0.8f);
        }
    }

    /** п. 4.88: столб студня из пола — капли и огоньки летят вверх на strength блоков, кольца у основания, брызги вокруг. */
    static void geyser(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(1.1, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.08, 0), new Vec3(1.9, 0, 0));
        double v = 0.2 + 0.06 * s;
        boolean jelly = c == arcanum.brew.Brew.BOUNCE.color; // п. 4.126: зелёный студень — без лиловой дымки Матери
        for (int i = 0; i < 30; i++) {
            Vec3 p = at.add((r.nextDouble() - 0.5) * 0.7, r.nextDouble() * 0.5, (r.nextDouble() - 0.5) * 0.7);
            spawn(level, Reg.GLOW_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, p,
                    new Vec3((r.nextDouble() - 0.5) * 0.05, v * (0.6 + r.nextDouble() * 0.7), (r.nextDouble() - 0.5) * 0.05), 1.3f);
        }
        for (int i = 0; i < 26; i++) level.addParticle(goo(c), at.x + (r.nextDouble() - 0.5) * 0.6, at.y + 0.3,
                at.z + (r.nextDouble() - 0.5) * 0.6, (r.nextDouble() - 0.5) * 0.25, 0.45 + r.nextDouble() * 0.12 * s, (r.nextDouble() - 0.5) * 0.25);
        for (int i = 0; i < 8; i++) {
            double a = Mth.TWO_PI * i / 8 + r.nextDouble() * 0.4;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.PUFF_FX.get(), jelly ? 0xBFE8A0 : dust(c, 0x6A3A8A), at.add(out.scale(0.5)).add(0, 0.1, 0), out.scale(0.08).add(0, 0.02, 0), 0.9f);
            if (!jelly) level.addParticle(dust(c, 0) != 0 ? ParticleTypes.FALLING_HONEY : ParticleTypes.FALLING_OBSIDIAN_TEAR, at.x + out.x * 1.2, at.y + s * 0.8, at.z + out.z * 1.2, 0, 0, 0);
        }
        WorldFx.shake(at, 0.18f, 3, 9);
    }

    static void wave(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double rad = Math.max(0.4, dir.x);
        int n = (int) Math.max(10, Math.round(rad * 6));
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.15;
            Vec3 p = at.add(Math.cos(a) * rad, 0.2, Math.sin(a) * rad);
            spawn(level, Reg.GLOW_FX.get(), i % 4 == 0 ? lighter(c) : c, p, new Vec3(0, 0.01, 0));
            if (i % 3 == 0) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : c, p,
                    new Vec3(Math.cos(a) * 0.02, 0.06 + r.nextDouble() * 0.05, Math.sin(a) * 0.02), 0.9f);
            // п. 4.86: каменная волна Стража (strength > 1) — ещё и крошка пола и пыль по ободу
            if (s > 1.05f && i % 2 == 0) {
                var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(p.x, at.y - 0.5, p.z));
                if (!ground.isAir()) level.addParticle(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground), p.x, at.y + 0.1, p.z,
                        Math.cos(a) * 0.1, 0.2 + r.nextDouble() * 0.2, Math.sin(a) * 0.1);
                if (i % 6 == 0) spawn(level, Reg.PUFF_FX.get(), 0x9A8A74, p.add(0, -0.1, 0), new Vec3(Math.cos(a) * 0.05, 0.015, Math.sin(a) * 0.05), 0.8f);
            }
        }
    }

    /** Вопль Вестника (п. 4.85): кольца звука расходятся по оси конуса, по краям — искры, у рта — вспышка. */
    static void shriek(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        double len = dir.length();
        if (len < 1e-3) return;
        Vec3 n = dir.scale(1 / len);
        Vec3[] b = basis(n);
        double tan = Math.tan(Math.toRadians(35));
        for (int i = 1; i <= 4; i++) {
            double d = len * i / 5.0;
            ring(level, at.add(n.scale(d)), n, i % 2 == 0 ? lighter(c) : c, Math.max(0.3, d * tan * 0.5), 0.45f - i * 0.06f);
        }
        for (int i = 0; i < 24; i++) {
            double d = len * r.nextDouble(), a = r.nextDouble() * Mth.TWO_PI, w = d * tan;
            Vec3 p = at.add(n.scale(d)).add(b[0].scale(Math.cos(a) * w)).add(b[1].scale(Math.sin(a) * w));
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, p, n.scale(0.25), 1.2f);
        }
        WorldFx.shake(at, 0.35f, 4, 14);
    }

    /**
     * Иссушение (каждые 2 тика, пока держат): тёмно-красный луч от цели к навершию, по нему к заклинателю текут
     * огоньки жизни; у цели — тёмные клубы, у навершия — алая вспышка.
     */
    static void drain(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double len = dir.length();
        if (len < 1e-3) return;
        Vec3 n = dir.scale(1 / len);
        spawn(level, Reg.BEAM_FX.get(), c, at, dir, 0.55f * s);
        for (int i = 0; i < 3; i++) {
            Vec3 p = at.add(dir.scale(r.nextDouble() * 0.8));
            MagicLight.glow(level, i == 0 ? 0xFF8090 : c, p.x, p.y, p.z, n.x * 0.22, n.y * 0.22, n.z * 0.22, 0.9f * s);
        }
        spawn(level, Reg.SPARK_FX.get(), 0x5A0A14, at.add(jitter(r, 0.3)), n.scale(0.15), 1.2f);
        if (r.nextFloat() < 0.5f) spawn(level, Reg.PUFF_FX.get(), 0x2A0A10, at.add(jitter(r, 0.35)), new Vec3(0, 0.02, 0), 0.7f);
        Vec3 end = at.add(dir);
        if (r.nextFloat() < 0.6f) MagicLight.glow(level, c, end.x, end.y, end.z, 0, 0.01, 0, 1.4f);
        if (r.nextFloat() < 0.25f) level.addParticle(ParticleTypes.DAMAGE_INDICATOR, at.x, at.y + 0.3, at.z, 0, 0.1, 0);
    }

    /** Звездопад: камень летит сам (частица meteor); на земле уже горит круг (CIRCLE). */
    static void meteor(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        spawn(level, Reg.METEOR_FX.get(), c, at, dir, 1f);
        FxParticles.flare(level, c, at.x, at.y, at.z, 1.8f);
        for (int i = 0; i < 10; i++) MagicLight.glow(level, i % 2 == 0 ? 0xFFE070 : c, at.x, at.y, at.z, (r.nextDouble() - 0.5) * 0.2,
                (r.nextDouble() - 0.5) * 0.2, (r.nextDouble() - 0.5) * 0.2, 1.6f);
    }

    /**
     * Удар Звездопада: вспышка и взрывы, пламя и лава врассыпную, ударная волна по земле на весь радиус, вздыбленные
     * крошки земли, рунный круг, высокий столб дыма, сильная тряска.
     */
    static void impact(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        FxParticles.flare(level, c, at.x, at.y + 0.5, at.z, 1.8f);
        level.addParticle(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 0.5, at.z, 0, 0, 0);
        for (int i = 0; i < 4; i++) level.addParticle(ParticleTypes.EXPLOSION, at.x + (r.nextDouble() - 0.5) * s, at.y + 0.4,
                at.z + (r.nextDouble() - 0.5) * s, 0, 0, 0);
        for (int i = 0; i < 40; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, v = 0.15 + r.nextDouble() * 0.35;
            level.addParticle(ParticleTypes.FLAME, at.x, at.y + 0.3, at.z, Math.cos(a) * v, 0.05 + r.nextDouble() * 0.3, Math.sin(a) * v);
        }
        for (int i = 0; i < 12; i++) level.addParticle(ParticleTypes.LAVA, at.x, at.y + 0.3, at.z, 0, 0, 0);
        for (int i = 0; i < 8; i++) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, at.x + (r.nextDouble() - 0.5) * 1.2, at.y + 0.3, at.z + (r.nextDouble() - 0.5) * 1.2,
                    0, 0.07 + r.nextDouble() * 0.04, 0);
        }
        var ground = level.getBlockState(net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z));
        if (!ground.isAir()) {
            var crumbs = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, ground);
            for (int i = 0; i < 50; i++) {
                double a = r.nextDouble() * Mth.TWO_PI, d = r.nextDouble() * s;
                level.addParticle(crumbs, at.x + Math.cos(a) * d, at.y + 0.1, at.z + Math.sin(a) * d, Math.cos(a) * 0.2, 0.3 + r.nextDouble() * 0.5,
                        Math.sin(a) * 0.2);
            }
        }
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s * 1.1, 0, 0));
        spawn(level, Reg.RING_FX.get(), 0xFFE070, at.add(0, 0.06, 0), new Vec3(s * 0.6, 0, 0));
        ring(level, at.add(0, 0.07, 0), up, c, s * 0.85, 0.8f);
        for (int i = 0; i < 30; i++) spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 3 == 1 ? 0xFFD070 : c, at.add(0, 0.4, 0),
                jitter(r, 0.5).add(0, 0.25, 0), 1.6f);
        for (int i = 0; i < 16; i++) MagicLight.glow(level, i % 2 == 0 ? 0xFFE070 : c, at.x, at.y + 0.5, at.z, (r.nextDouble() - 0.5) * 0.4,
                r.nextDouble() * 0.3, (r.nextDouble() - 0.5) * 0.4, 2.2f);
        for (int i = 0; i < 10; i++) spawn(level, Reg.PUFF_FX.get(), 0x3A3030, at.add(jitter(r, s * 0.4)).add(0, 0.3, 0), new Vec3(0, 0.05, 0), 1.6f);
        WorldFx.shake(at, 1f, s + 2, s + 22);
    }

    /** Цветение: круг на земле во весь радиус, спираль зелёных огоньков вверх, лепестки, искорки жизни, знаки. */
    /** п. 4.95: столп тишины — сверху вниз падают огоньки и души, по столпу — кольца, у основания — тёмная пыль. */
    static void pillar(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(1.7, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(0.9, 0, 0));
        for (int k = 1; k <= 5; k++) {
            spawn(level, Reg.RING_FX.get(), k % 2 == 0 ? lighter(c) : c, at.add(0, s * k / 5.5, 0), new Vec3(0.75 - k * 0.07, 0, 0));
        }
        for (int i = 0; i < 46; i++) {
            double h = r.nextDouble() * s, a = r.nextDouble() * Mth.TWO_PI, w = 0.2 + r.nextDouble() * 0.45;
            Vec3 p = at.add(Math.cos(a) * w, h, Math.sin(a) * w);
            spawn(level, Reg.GLOW_FX.get(), i % 4 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, p,
                    new Vec3(0, -0.3 - r.nextDouble() * 0.25, 0), 1.3f);
            if (i % 2 == 0) level.addParticle(Fx.puff(0x3E7884, 0.8f), p.x, p.y, p.z, 0, -0.12, 0);
        }
        for (int i = 0; i < 12; i++) {
            double a = Mth.TWO_PI * i / 12 + r.nextDouble() * 0.3;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.PUFF_FX.get(), 0x1E2A36, at.add(out.scale(0.6)).add(0, 0.1, 0), out.scale(0.12).add(0, 0.015, 0), 1.1f);
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, at.add(out.scale(0.4)).add(0, 0.2, 0), out.scale(0.25).add(0, 0.08, 0), 1f);
        }
        level.addParticle(ParticleTypes.SONIC_BOOM, at.x, at.y + 1.0, at.z, 0, 0, 0);
        WorldFx.shake(at, 0.3f, 4, 12);
    }

    /** п. 4.95: фанфара — вдох (искры к раструбу) или удар: кольца вширь, сноп золотых искр во все стороны, тряска. */
    static void fanfare(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        if (dir.x <= 0) {
            for (int i = 0; i < 14; i++) {
                Vec3 off = new Vec3(r.nextGaussian(), r.nextGaussian() * 0.6, r.nextGaussian());
                if (off.lengthSqr() < 1e-4) continue;
                off = off.normalize().scale(2.4 + r.nextDouble() * 1.6);
                spawn(level, Reg.GLOW_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, at.add(off), off.scale(-0.085), 1.1f);
            }
            MagicLight.glow(level, lighter(c), at.x, at.y, at.z, 0, 0, 0, 1.6f);
            return;
        }
        double range = dir.x;
        for (int i = 0; i < 72; i++) {
            double a = Mth.TWO_PI * i / 72 + r.nextDouble() * 0.05;
            Vec3 out = new Vec3(Math.cos(a), (r.nextDouble() - 0.4) * 0.25, Math.sin(a));
            spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, at, out.scale(0.9 + r.nextDouble() * 0.5), 1.5f);
            if (i % 4 == 0) spawn(level, Reg.GLOW_FX.get(), c, at, out.scale(0.5), 1.4f);
        }
        for (int k = 1; k <= 3; k++) spawn(level, Reg.RING_FX.get(), k == 2 ? 0xFFFFFF : c, at.add(0, -1.0 + k * 0.5, 0), new Vec3(0.8 + k * 0.6, 0, 0));
        FxParticles.flare(level, c, at.x, at.y, at.z, 1.8f);
        WorldFx.shake(at, 0.6f, 6, range + 6);
    }

    /** п. 4.95: цветущий круг — кольца, лепестки сверху, огоньки вверх; растоптан (s &lt; 0) — лепестки врассыпную. */
    static void blossom(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        if (s < 0) {
            double rad = -s;
            for (int i = 0; i < 40; i++) {
                double a = r.nextDouble() * Mth.TWO_PI, v = 0.1 + r.nextDouble() * 0.2;
                level.addParticle(ParticleTypes.CHERRY_LEAVES, at.x + Math.cos(a) * rad * 0.5, at.y + 0.3, at.z + Math.sin(a) * rad * 0.5,
                        Math.cos(a) * v, 0.15 + r.nextDouble() * 0.2, Math.sin(a) * v);
                if (i % 3 == 0) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, at.add(0, 0.2, 0),
                        new Vec3(Math.cos(a) * v * 2, 0.1, Math.sin(a) * v * 2), 1f);
            }
            spawn(level, Reg.RING_FX.get(), 0xFFFFFF, at.add(0, 0.05, 0), new Vec3(rad, 0, 0));
            return;
        }
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.07, 0), new Vec3(s * 0.5, 0, 0));
        for (int i = 0; i < 5; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = Math.sqrt(r.nextDouble()) * s;
            level.addParticle(ParticleTypes.CHERRY_LEAVES, at.x + Math.cos(a) * d, at.y + 1.6 + r.nextDouble(), at.z + Math.sin(a) * d, 0, 0, 0);
            MagicLight.glow(level, i % 2 == 0 ? 0xFFFFFF : c, at.x + Math.cos(a) * d * 0.8, at.y + 0.1, at.z + Math.sin(a) * d * 0.8,
                    0, 0.04 + r.nextDouble() * 0.03, 0, 1f);
        }
        if (r.nextInt(2) == 0) level.addParticle(ParticleTypes.SPORE_BLOSSOM_AIR, at.x, at.y + 0.4, at.z, 0, 0, 0);
    }

    /** п. 4.96: вал прилива — стенка студня по кольцу: кольца у пола и на высоте, огоньки в толще, брызги и пена к середине. */
    static void tide(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        double rad = Math.max(0.6, dir.x);
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.08, 0), new Vec3(rad, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.55, 0), new Vec3(rad - 0.15, 0, 0));
        int n = (int) Math.max(14, Math.round(rad * 5));
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.2;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            Vec3 p = at.add(out.scale(rad + (r.nextDouble() - 0.5) * 0.5));
            spawn(level, Reg.GLOW_FX.get(), i % 4 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, p.add(0, 0.15 + r.nextDouble() * 0.75, 0),
                    out.scale(-0.06).add(0, 0.02, 0), 1.3f);
            if (i % 2 == 0) level.addParticle(ParticleTypes.ITEM_SLIME, p.x, at.y + 0.6 + r.nextDouble() * 0.5, p.z, -out.x * 0.18, 0.2 + r.nextDouble() * 0.15, -out.z * 0.18);
            if (i % 5 == 0) spawn(level, Reg.PUFF_FX.get(), 0xD8F0C0, p.add(0, 0.9, 0), out.scale(-0.05).add(0, 0.02, 0), 0.9f);
        }
    }

    /** п. 4.97: орган — вдох трубы (ноты вверх) или звуковая стена поперёк дорожки: ноты, огоньки стеной, искры вперёд. */
    static void organ(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        if (s < 0) {
            for (int i = 0; i < 4; i++) {
                level.addParticle(ParticleTypes.NOTE, at.x + (r.nextDouble() - 0.5) * 1.6, at.y + r.nextDouble(), at.z + (r.nextDouble() - 0.5) * 0.6,
                        r.nextInt(25) / 24.0, 0, 0);
            }
            for (int i = 0; i < 6; i++) MagicLight.glow(level, i % 2 == 0 ? lighter(c) : c, at.x + (r.nextDouble() - 0.5) * 2, at.y + r.nextDouble() * 2,
                    at.z + (r.nextDouble() - 0.5) * 0.8, 0, 0.05 + r.nextDouble() * 0.04, 0, 1.2f);
            return;
        }
        Vec3 d = dir.lengthSqr() > 1e-4 ? dir.normalize() : new Vec3(0, 0, 1);
        Vec3 across = new Vec3(d.z, 0, -d.x);
        double half = s / 2;
        for (int i = 0; i < 16; i++) {
            double a = (r.nextDouble() * 2 - 1) * half, h = 0.1 + r.nextDouble() * 2.6;
            Vec3 p = at.add(across.scale(a)).add(0, h, 0);
            spawn(level, Reg.GLOW_FX.get(), i % 4 == 0 ? 0xFFFFFF : i % 2 == 0 ? lighter(c) : c, p, d.scale(0.25 + r.nextDouble() * 0.2), 1.4f);
            if (i % 3 == 0) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : c, p, d.scale(0.6).add(0, 0.05, 0), 1f);
        }
        for (int i = 0; i < 3; i++) {
            double a = (r.nextDouble() * 2 - 1) * half;
            level.addParticle(ParticleTypes.NOTE, at.x + across.x * a, at.y + 0.5 + r.nextDouble() * 2, at.z + across.z * a, r.nextInt(25) / 24.0, 0, 0);
        }
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.06, 0), new Vec3(half * 0.9, 0, 0));
        spawn(level, Reg.PUFF_FX.get(), 0xC8C0D8, at.add(0, 0.2, 0), d.scale(0.15).add(0, 0.02, 0), 1.2f);
        // сама стена звука — светящийся лист поперёк дорожки, едет с фронтом (не ленты: те оставляли «лесенку»)
        net.minecraft.client.Minecraft.getInstance().particleEngine.add(new FxParticles.OrganWall(level, at, d, half, c));
    }

    /** п. 4.97: Безмолвный колокол — удар (кольца у колокола), граница круга или волна во весь круг со столбом колец сверху. */
    static void toll(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        if (s < 0) {
            for (int k = 0; k < 3; k++) spawn(level, Reg.RING_FX.get(), k == 1 ? 0xFFFFFF : c, at.add(0, -0.4 - k * 0.5, 0), new Vec3(0.9 + k * 0.7, 0, 0));
            for (int i = 0; i < 24; i++) {
                double a = r.nextDouble() * Mth.TWO_PI, w = 0.4 + r.nextDouble() * 1.4;
                spawn(level, Reg.GLOW_FX.get(), i % 3 == 0 ? 0xFFFFFF : c, at.add(Math.cos(a) * w, -0.5, Math.sin(a) * w),
                        new Vec3(Math.cos(a) * 0.05, -0.12 - r.nextDouble() * 0.1, Math.sin(a) * 0.05), 1.3f);
            }
            MagicLight.glow(level, lighter(c), at.x, at.y - 0.5, at.z, 0, 0, 0, 2.4f);
            return;
        }
        double rad = s;
        if (dir.x == 0) { // граница: тонкое кольцо по полу и огоньки по ободу вверх
            spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.06, 0), new Vec3(rad, 0, 0));
            int n = (int) Math.round(rad * 3);
            for (int i = 0; i < n; i++) {
                double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.2;
                MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : c, at.x + Math.cos(a) * rad, at.y + 0.1, at.z + Math.sin(a) * rad, 0,
                        0.05 + r.nextDouble() * 0.05, 0, 1.1f);
            }
            return;
        }
        double h = Math.max(2, dir.y);
        for (int k = 0; k <= 8; k++) {
            double y = h * (1 - k / 8.0);
            spawn(level, Reg.RING_FX.get(), k % 2 == 0 ? c : 0xFFFFFF, at.add(0, y, 0), new Vec3(1.2 + k * 0.25, 0, 0));
        }
        for (int k = 1; k <= 4; k++) spawn(level, Reg.RING_FX.get(), k % 2 == 0 ? 0xFFFFFF : c, at.add(0, 0.05 + k * 0.02, 0), new Vec3(rad * k / 4, 0, 0));
        for (int i = 0; i < 90; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = Math.sqrt(r.nextDouble()) * rad;
            Vec3 p = at.add(Math.cos(a) * d, 0.2 + r.nextDouble() * 0.6, Math.sin(a) * d);
            spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : c, p, new Vec3(Math.cos(a) * 0.35, 0.15 + r.nextDouble() * 0.2, Math.sin(a) * 0.35), 1.2f);
            if (i % 3 == 0) level.addParticle(Fx.puff(0x3E7884, 0.8f), p.x, p.y, p.z, Math.cos(a) * 0.05, 0.05, Math.sin(a) * 0.05);
        }
        for (int i = 0; i < 40; i++) {
            double y = r.nextDouble() * h;
            spawn(level, Reg.GLOW_FX.get(), i % 2 == 0 ? 0xFFFFFF : c, at.add((r.nextDouble() - 0.5) * 1.2, y, (r.nextDouble() - 0.5) * 1.2),
                    new Vec3(0, -0.6, 0), 1.6f);
        }
        level.addParticle(ParticleTypes.SONIC_BOOM, at.x, at.y + 1, at.z, 0, 0, 0);
        FxParticles.flare(level, c, at.x, at.y + 1, at.z, 1.8f);
        WorldFx.shake(at, 0.9f, rad + 2, rad + 20);
    }

    /** п. 4.97: плач витража — осколки стекла (того, что за точкой) и огоньки цвета голоса летят в неф, вспышка. */
    static void lament(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        Vec3 in = dir.lengthSqr() > 1e-4 ? dir.normalize() : new Vec3(0, 0, 0);
        var glass = level.getBlockState(net.minecraft.core.BlockPos.containing(at.subtract(in.scale(0.7))));
        if (glass.isAir()) glass = net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState();
        var shards = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, glass);
        for (int i = 0; i < 40; i++) {
            Vec3 p = at.add(0, (r.nextDouble() - 0.5) * 3, (r.nextDouble() - 0.5) * 2.4);
            Vec3 v = in.scale(0.2 + r.nextDouble() * 0.3).add(jitter(r, 0.12));
            level.addParticle(shards, p.x, p.y, p.z, v.x, v.y + 0.1, v.z);
            if (i % 2 == 0) spawn(level, Reg.GLOW_FX.get(), i % 4 == 0 ? 0xFFFFFF : c, p, v.scale(0.6), 1.3f);
        }
        MagicLight.glow(level, lighter(c), at.x, at.y, at.z, 0, 0, 0, 3f);
        FxParticles.flare(level, c, at.x, at.y, at.z, 1.8f);
    }

    /** п. 4.98: полог Ткача — опускается (своя частица-полотно) или упал: клочья ткани у пола, золотые искры, волны, тряска. */
    static void canopy(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        long seed = Math.round(dir.x);
        int n = (int) Math.round(dir.y);
        if (s > 0) {
            net.minecraft.client.Minecraft.getInstance().particleEngine.add(new FxParticles.Canopy(level, at, seed, n, (int) Math.round(dir.z), s, c));
            return;
        }
        double rad = -s;
        double[][] holes = arcanum.boss.logic.WeaverMath.canopyHoles(seed, n);
        for (int i = 0; i < 220; i++) {
            double d = rad * Math.sqrt(r.nextDouble()), a = r.nextDouble() * Mth.TWO_PI, px = Math.cos(a) * d, pz = Math.sin(a) * d;
            if (arcanum.boss.logic.WeaverMath.inHole(holes, px, pz)) continue;
            Vec3 p = at.add(px, 0.3 + r.nextDouble() * 0.5, pz);
            if (i % 2 == 0) spawn(level, Reg.PUFF_FX.get(), i % 6 == 0 ? lighter(c) : c, p, new Vec3(Math.cos(a) * 0.06, 0.02, Math.sin(a) * 0.06), 2.2f);
            else if (i % 5 == 1) spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : 0xF8D860, p, new Vec3(0, 0.15 + r.nextDouble() * 0.2, 0).add(jitter(r, 0.08)));
        }
        for (int k = 0; k < 3; k++) spawn(level, Reg.RING_FX.get(), k == 1 ? 0xF8D860 : lighter(c), at.add(0, 0.08 + k * 0.02, 0), new Vec3(rad * (0.45 + k * 0.28), 0, 0));
        for (double[] h : holes) {
            for (int i = 0; i < 10; i++) MagicLight.glow(level, 0xFFF2C0, at.x + h[0] + (r.nextDouble() - 0.5) * 2, at.y + 0.2, at.z + h[1] + (r.nextDouble() - 0.5) * 2,
                    0, 0.12 + r.nextDouble() * 0.1, 0, 1.3f);
        }
        WorldFx.shake(at, 0.8f, rad, rad + 16);
    }

    /** п. 4.98: игла Ткача — метка (кольца, пыль сверху, тонкая нить с неба) или удар (луч с неба, искры, кольцо, тряска). */
    static void needle(ClientLevel level, Vec3 at, Vec3 dir, int c, float s, RandomSource r) {
        double h = dir.y > 0 ? dir.y : 14;
        Vec3 top = at.add(0, h, 0);
        if (s < 0) {
            aim(level, at, c, -s, r);
            spawn(level, Reg.BEAM_FX.get(), lighter(c), top, new Vec3(0, -h + 0.2, 0), 0.25f);
            for (int i = 0; i < 6; i++) MagicLight.glow(level, c, at.x, at.y + h * r.nextDouble(), at.z, 0, -0.1, 0, 0.8f);
            return;
        }
        spawn(level, Reg.BEAM_FX.get(), lighter(c), top, new Vec3(0, -h, 0), 1.6f);
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.07, 0), new Vec3(s + 0.4, 0, 0));
        spawn(level, Reg.RING_FX.get(), 0xFFFFFF, at.add(0, 0.09, 0), new Vec3(s * 0.5, 0, 0));
        for (int i = 0; i < 18; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            spawn(level, Reg.SPARK_FX.get(), i % 3 == 0 ? 0xFFFFFF : c, at.add(0, 0.2, 0),
                    new Vec3(Math.cos(a) * 0.25, 0.2 + r.nextDouble() * 0.3, Math.sin(a) * 0.25));
        }
        for (int i = 0; i < 6; i++) spawn(level, Reg.PUFF_FX.get(), 0x5E5866, at.add(jitter(r, 0.5)).add(0, 0.1, 0), jitter(r, 0.06).add(0, 0.03, 0));
        MagicLight.glow(level, lighter(c), at.x, at.y + 0.5, at.z, 0, 0, 0, 2.4f);
        FxParticles.flare(level, c, at.x, at.y + 0.4, at.z, 1.8f);
        WorldFx.shake(at, 0.35f, 3, 10);
    }

    /**
     * Ветер от крыльев Королевы: длинные тёплые струи летят от неё чуть по спирали и обрываются у столба или стены,
     * по полу стелется светлая восковая позёмка, над ней искры.
     */
    static void wingbeat(ClientLevel level, Vec3 at, double turn, int c, float s, RandomSource r) {
        for (int i = 0; i < 20; i++) {
            double a = turn + Mth.TWO_PI * (i + r.nextDouble()) / 20, d = 1.6 + r.nextDouble() * s * 0.5;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), eye = at.add(0, 0.35 + r.nextDouble() * r.nextDouble() * 3, 0), p = eye.add(out.scale(d));
            Vec3 to = p.add(out.add(new Vec3(-out.z, 0, out.x).scale(0.3)).scale(2.4 + r.nextDouble() * 2.6));
            var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if (hit.getLocation().distanceTo(eye) <= d + 0.4) continue; // за столбом тихо
            spawn(level, Reg.BEAM_FX.get(), i % 4 == 0 ? 0xFFD070 : 0xFFF0CC, p, hit.getLocation().subtract(p), 0.2f + r.nextFloat() * 0.16f);
        }
        for (int i = 0; i < 26; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.PUFF_FX.get(), i % 2 == 0 ? 0xFFF6E0 : c, at.add(out.scale(1.4 + r.nextDouble() * s * 0.4)).add(0, 0.02 + r.nextDouble() * 0.1, 0), out.scale(0.55 + r.nextDouble() * 0.35), 0.7f + r.nextFloat() * 0.5f);
        }
        for (int i = 0; i < 22; i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            spawn(level, Reg.SPARK_FX.get(), 0xFFD070, at.add(out.scale(1.5)).add(0, 0.4 + r.nextDouble() * 2.4, 0), out.scale(0.7 + r.nextDouble() * 0.4), 0.8f);
        }
    }

    /** п. 4.125: рой — тёмные и золотые точки несутся по кольцу на разной высоте; у пола — тонкий обод, чтобы видеть границу. */
    static void swarm(ClientLevel level, Vec3 at, Vec3 dir, int c, RandomSource r) {
        double rad = dir.x;
        int n = (int) Math.round(rad * 5.5 * dir.y);
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = rad + (r.nextDouble() - 0.35) * 1.6, h = 0.15 + r.nextDouble() * r.nextDouble() * 4.2, v = 0.34 + r.nextDouble() * 0.16;
            Vec3 p = at.add(Math.cos(a) * d, h, Math.sin(a) * d), run = new Vec3(-Math.sin(a) * v, (r.nextDouble() - 0.5) * 0.05, Math.cos(a) * v);
            if (i % 3 == 0) spawn(level, Reg.PUFF_FX.get(), 0x3A2208, p, run, 0.45f);
            else spawn(level, Reg.SPARK_FX.get(), i % 3 == 1 ? c : 0xFFE9A0, p, run, 0.8f);
        }
        if (level.getGameTime() % 4 < 2) spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.07, 0), new Vec3(rad, 0, 0), (float) dir.y);
    }

    static void growth(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        ring(level, at.add(0, 0.05, 0), up, c, s + 0.5, 0.7f);
        ring(level, at.add(0, 0.06, 0), up, lighter(c), 0.8, 0.9f);
        for (int i = 0; i < 24; i++) {
            double t = i / 24.0, a = t * Mth.TWO_PI * 2 + r.nextDouble() * 0.3, rr = 0.3 + t * (s * 0.5);
            MagicLight.glow(level, i % 3 == 0 ? 0xFFFFFF : c, at.x + Math.cos(a) * rr, at.y + 0.1 + t * 0.6, at.z + Math.sin(a) * rr,
                    -Math.sin(a) * 0.03, 0.05 + r.nextDouble() * 0.04, Math.cos(a) * 0.03, 1.1f);
        }
        for (int i = 0; i < 14 + 4 * s; i++) {
            level.addParticle(ParticleTypes.CHERRY_LEAVES, at.x + (r.nextDouble() - 0.5) * s * 2, at.y + 1.2 + r.nextDouble() * 1.2,
                    at.z + (r.nextDouble() - 0.5) * s * 2, 0, 0, 0);
        }
        for (int i = 0; i < 10 + 4 * s; i++) {
            level.addParticle(ParticleTypes.HAPPY_VILLAGER, at.x + (r.nextDouble() - 0.5) * s * 2, at.y + 0.2 + r.nextDouble() * 0.8,
                    at.z + (r.nextDouble() - 0.5) * s * 2, 0, 0.02, 0);
        }
        for (int i = 0; i < 6; i++) {
            double a = Mth.TWO_PI * i / 6;
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * (s + 0.3), 0.15, Math.sin(a) * (s + 0.3)), new Vec3(0, 0.03, 0));
        }
    }

    /**
     * Чутьё недр: волна уходит в землю — круги расходятся по земле, знаки чар и искры стягиваются вниз, в камень.
     */
    static void sense(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        Vec3 up = new Vec3(0, 1, 0);
        spawn(level, Reg.RING_FX.get(), c, at.add(0, 0.05, 0), new Vec3(s, 0, 0));
        spawn(level, Reg.RING_FX.get(), lighter(c), at.add(0, 0.06, 0), new Vec3(s * 0.55, 0, 0));
        ring(level, at.add(0, 0.06, 0), up, c, 1.3, 0.9f);
        ring(level, at.add(0, 0.05, 0), up, lighter(c), 2.4, 0.4f);
        for (int i = 0; i < 20; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = 0.4 + r.nextDouble() * 1.6;
            level.addParticle(ParticleTypes.ENCHANT, at.x + Math.cos(a) * d, at.y + 1.2 + r.nextDouble(), at.z + Math.sin(a) * d,
                    -Math.cos(a) * d * 0.4, -1.4, -Math.sin(a) * d * 0.4);
        }
        for (int i = 0; i < 18; i++) {
            double a = Mth.TWO_PI * i / 18;
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, at.add(Math.cos(a) * 0.9, 0.3, Math.sin(a) * 0.9),
                    new Vec3(Math.cos(a) * 0.15, -0.2, Math.sin(a) * 0.15), 1.1f);
        }
        for (int i = 0; i < 4; i++) spawn(level, Reg.GLYPH_FX.get(), c, at.add(jitter(r, 0.8)).add(0, 0.4, 0), new Vec3(0, -0.02, 0));
        WorldFx.shake(at, 0.12f, 2, 6);
    }

    /** Парение: круг ветра под ногами, клубы уходят вниз и в стороны, искры спиралью вокруг тела; s < 1 — лёгкий. */
    static void levitate(ClientLevel level, Vec3 at, int c, float s, RandomSource r) {
        boolean light = s < 1f;
        if (!light) {
            ring(level, at.add(0, -0.05, 0), new Vec3(0, 1, 0), c, 0.9, 0.6f);
            level.addParticle(ParticleTypes.SMALL_GUST, at.x, at.y - 0.1, at.z, 0, 0, 0);
            for (int i = 0; i < 8; i++) {
                double t = i / 8.0, a = t * Mth.TWO_PI * 1.5;
                spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, at.add(Math.cos(a) * 0.55, t * 1.8, Math.sin(a) * 0.55),
                        new Vec3(-Math.sin(a) * 0.05, 0.04, Math.cos(a) * 0.05), 1f);
            }
        }
        for (int i = 0; i < (light ? 2 : 5); i++) {
            double a = r.nextDouble() * Mth.TWO_PI;
            spawn(level, Reg.PUFF_FX.get(), 0xEEF4FF, at.add(Math.cos(a) * 0.3, -0.1, Math.sin(a) * 0.3),
                    new Vec3(Math.cos(a) * 0.05, -0.04, Math.sin(a) * 0.05), light ? 0.5f : 0.7f);
        }
        if (light) {
            double a = r.nextDouble() * Mth.TWO_PI;
            MagicLight.glow(level, c, at.x + Math.cos(a) * 0.5, at.y + r.nextDouble() * 1.6, at.z + Math.sin(a) * 0.5, 0, -0.02, 0, 0.7f);
        }
    }

    /** Плита моста встала: искры стягиваются к ней, огонёк вспыхивает, круг на верхней грани. */
    static void bridge(ClientLevel level, Vec3 at, int c, RandomSource r) {
        for (int i = 0; i < 6; i++) {
            Vec3 off = jitter(r, 1).normalize().scale(0.8);
            spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? c : 0xFFFFFF, at.add(off), off.scale(-0.12), 1f);
        }
        ring(level, at.add(0, 0.53, 0), new Vec3(0, 1, 0), c, 0.45, 0.7f);
        MagicLight.glow(level, c, at.x, at.y + 0.5, at.z, 0, 0.02, 0, 1.2f);
    }

    static void bloom(ClientLevel level, Vec3 at, int c, RandomSource r) {
        FxParticles.flare(level, c, at.x, at.y, at.z, 1.8f); // п. 4.74: огонёк вспыхивает светом
        for (int i = 0; i < 8; i++) spawn(level, Reg.SPARK_FX.get(), 0xFFFFFF, at, new Vec3((r.nextDouble() - 0.5) * 0.12, 0.04 + r.nextDouble() * 0.06,
                (r.nextDouble() - 0.5) * 0.12));
        ring(level, at.add(0, -0.25, 0), new Vec3(0, 1, 0), c, 0.9);
        for (int i = 0; i < 8; i++) {
            double a = Mth.TWO_PI * i / 8;
            spawn(level, Reg.GLYPH_FX.get(), c, at.add(Math.cos(a) * 0.6, -0.1, Math.sin(a) * 0.6), new Vec3(0, 0.05, 0));
        }
        for (int i = 0; i < 16; i++) spawn(level, Reg.SPARK_FX.get(), i % 2 == 0 ? 0xFFFFFF : lighter(c), at, jitter(r, 0.12).add(0, 0.2, 0), 1.2f);
    }
}
