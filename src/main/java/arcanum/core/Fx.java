package arcanum.core;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;

/**
 * Отклик мира (п. 4.55): сервер говорит «эффект такого-то рода здесь, такого цвета, такой силы» одним маленьким
 * пакетом всем, кто рядом, — а клиент ({@code arcanum.client.WorldFx}) сам рисует десятки частиц, ударную волну
 * и трясёт камеру. На ход игры не влияет.
 */
public final class Fx {
    private Fx() {}

    public enum Kind {
        /** удар печатью из посоха: искры по взгляду, знаки вокруг навершия; dir — направление */
        CAST,
        /** осечка посоха: серый пшик */
        FIZZLE,
        /** удар Стража о землю: ударная волна, пыль, тряска; strength — сила */
        SLAM,
        /** рывок: пыль из-под ног */
        DUST,
        /** нить-хлыст Ткача: искры по линии от точки на dir */
        BEAM,
        /** песнь Хора: кольцо и поднимающиеся знаки */
        CHORD,
        /** гибель босса: две волны, вихрь искр и знаков, тряска */
        BOSS_DEATH,
        /** удар оружием Эфирной стали или Пустоты: сноп искр; dir — откуда пришёл удар */
        HIT,
        /** ритуал удался: волна, спираль знаков */
        RITUAL,
        /** запись изучена: знаки кружат вокруг игрока */
        UNLOCK,
        // ---------- печати (п. 4.61); dir — направление или вектор до конца, strength — размер ----------
        /** магический круг лицом по dir: два вложенных круга навстречу друг другу, искры по ободу */
        CIRCLE,
        /** дуга молнии от точки до точки + dir: ломаная из ярких искр с ответвлениями и вспышкой на конце */
        ARC,
        /** взрыв в точке попадания: сноп искр, вспышка, кольцо, дым */
        BURST,
        /** конус ветра по dir: клубы, полосы и витая спираль */
        GUST,
        /** клетка Стазиса вокруг цели (strength — её рост): три вращающихся круга, знаки, снежные искры */
        CAGE,
        /** купол Оберега вокруг игрока (strength — радиус): круг под ногами и три вертикальных — сфера, знаки */
        WARD,
        /** шлейф рывка от точки на dir: клубы, искры, круги на старте и финише */
        DASH,
        /** перенос: круг под ногами, спираль знаков, столб искр */
        TELEPORT,
        /** вспышка на блоке: искры стягиваются в середину, знаки, круг лицом к грани (dir) */
        BLOCK,
        /** огонёк появился: круг, знаки и искры вверх */
        BLOOM,
        // ---------- стихийные печати (п. 4.68) ----------
        /** шип вырос из земли (strength — его размер): пыль кольцом, искры, круг на земле */
        SPIKE,
        /** воронка (strength — радиус): искры и дым стягиваются по спирали к тёмному ядру; dir.x — доля прожитого */
        VORTEX,
        /** огненный взрыв Искры (п. 4.74): пламя врассыпную, искры лавы, дым, вспышка; strength > 1.2 — с взрывом */
        FIREBURST,
        /** устройство создало предмет (п. 4.76): рунный круг вспыхивает, огоньки взлетают спиралью, искры */
        CRAFT,
        // ---------- печати п. 4.80 ----------
        /** серп Клинков ветра: летит от точки на dir (весь путь до стены), strength — размер серпа */
        BLADE,
        /** поток Иссушения: от цели (точка) к навершию (точка + dir), strength — толщина */
        DRAIN,
        /** Цветение: круг на земле, лепестки, спираль зелёных огоньков; strength — радиус */
        GROWTH,
        /** руда под Чутьём недр: точка — угол блока, dir.x — срок метки в тиках, цвет — род руды (OreSight) */
        ORE,
        /** п. 4.85: кольцо звука Хора по полу — dir.x — нынешний радиус (сервер шлёт каждые 2 тика, пока кольцо растёт) */
        WAVE,
        /** п. 4.85: вопль Вестника — конус звука от точки по dir (длина — дальность) */
        SHRIEK,
        /**
         * п. 4.86: сплошной луч от точки на dir (без парящих знаков, как у BEAM): strength ≥ 1 — луч из ядра Стража
         * (светлые точки на полу под ним), меньше — цепь и нить связи привратников
         */
        RAY,
        /** п. 4.88: метка на полу перед ударом из-под пола (strength — радиус): тонкий круг без знаков, пузыри и капли */
        MARK,
        /** п. 4.88: всплеск студня — лопнул пузырь, срублено щупальце (strength — размер): капли врассыпную, блёстки, кольцо */
        SPLASH,
        /** п. 4.88: столб студня из пола (strength — высота, блоки): капли и огоньки вверх, кольцо у основания, брызги вокруг */
        GEYSER,
        /** п. 4.94: трещина разлома по полу от точки на dir (вся длина): светящаяся щель, крошки пола, пыль, огоньки */
        FISSURE,
        /** п. 4.94: портал Врат на полу (strength — радиус): кольца, вихрь частиц портала внутрь, огоньки по ободу */
        GATE,
        /** п. 4.94: камень разбился о пол (strength — радиус): осколки и крошки врассыпную, пыль кольцом, искры, тряска */
        SHATTER,
        /** п. 4.94: метка, куда упадёт камень или приземлится Страж (strength — радиус): кольца, пыль сверху, огоньки */
        AIM,
        /** п. 4.95: столп тишины Глушителя обрушился (strength — высота): огоньки и души падают столбом, кольца по нему, тряска */
        PILLAR,
        /** п. 4.95: фанфара Вестника: dir.x = 0 — набирает воздух (искры стягиваются к точке); иначе — удар на радиус dir.x */
        FANFARE,
        /** п. 4.95: цветущий круг Целителя (strength — радиус): кольца, лепестки, огоньки; strength &lt; 0 — круг растоптан */
        BLOSSOM,
        /** п. 4.96: вал прилива Матери на радиусе dir.x: стенка студня — кольца понизу и поверху, огоньки, брызги к середине */
        TIDE,
        /**
         * п. 4.97: орган Собора: strength &lt; 0 — труба набирает воздух (ноты и огоньки над точкой); иначе — звуковая стена
         * поперёк дорожки шириной strength, катится по dir: ноты, огоньки стеной, искры вперёд, кольцо у пола
         */
        ORGAN,
        /**
         * п. 4.97: Безмолвный колокол: strength &lt; 0 — удар колокола (кольца света вокруг точки, огоньки осыпаются);
         * dir.x = 0 — граница круга радиуса strength светится; иначе — удар: столб колец с высоты dir.y до пола, волна во весь круг
         */
        TOLL,
        /** п. 4.97: витраж плачет — осколки стекла цвета голоса в неф по dir, вспышка, огоньки */
        LAMENT,
        /**
         * п. 4.98: прялка Ткача — нить из точки по полу: dir.x — стартовый угол, dir.y — длина, dir.z — тление·256 + круг
         * (тики); клиент рисует весь ход одной частицей (нить и тающая дуга по краю, без лучей от середины)
         */
        REEL,
        /**
         * п. 4.98: полог Ткача над ареной радиуса |strength|: dir = (зерно прорех, их число, тики до падения);
         * strength &gt; 0 — полотно опускается, прорехи светятся; &lt; 0 — упало (волна, клочья, тряска)
         */
        CANOPY,
        /** п. 4.98: игла Ткача (|strength| — радиус): &lt; 0 — метка на полу и нить с неба (высота dir.y); &gt; 0 — удар */
        NEEDLE,
        /**
         * п. 4.111: удар молота о землю — пламя, огоньки и искры по кольцу радиуса strength вокруг точки; без дыма и
         * вспышек (у ног игрока они поднимались сквозь камеру от первого лица)
         */
        EMBERS,
        /**
         * п. 4.125: «Танец сот» Королевы Улья над полом радиуса strength: dir = (безопасная краска, волна, тики до удара);
         * клиент сам считает, какие шестиугольники горят ({@link arcanum.boss.logic.HiveMath#burns}), и сам их взрывает; волна −1 — одна ячейка-метка (пике)
         */
        COMB,
        /** п. 4.125: кольцо роя радиуса dir.x вокруг точки, dir.y — густота (0…1) */
        SWARM,
        /** п. 4.125: взмах огромных крыльев над полом: пыль и струи ветра кругом наружу до радиуса strength, dir.x — поворот */
        WINGBEAT,
        /**
         * п. 4.140: «Хоровод печатей» Безумного мага на полу радиуса strength: dir = (сектор, вид, тики). Вид 0 — сектор
         * загорелся (запомнить), 1 — ударил весь пол, кроме него, 2 — кольцо бежит к краю и доходит к удару ({@link arcanum.boss.logic.MageMath#sector})
         */
        SECTOR,
        /**
         * п. 4.130: попадание оружием мода: цвет — номер {@link WeaponStyle} и метки (крит, тяжёлое, колющее), strength — заряд
         * удара, dir — откуда он пришёл; вспышка, осколки, отдача и звук — в миг касания (StrikeFx)
         */
        STRIKE,
        /** п. 4.142: молния эфирной бури с неба в точку (strength — толщина и тряска); видна издалека и освещает небо */
        SKY_BOLT,
        /** п. 4.142: звезда ударилась о землю: вспышка, два кольца, комья земли, столб искр, тряска; видна издалека */
        STAR_FALL,
        /** п. 4.144: золотая нить судьбы — цвет: что рисовать ({@link arcanum.fate.Reweaving.FateFx}), остальное — там же */
        FATE,
        /** п. 4.145: Бездна — цвет: что рисовать ({@link arcanum.abyss.AbyssFx}), остальное — там же */
        ABYSS,
        /** п. 4.143: пыльца летит дугой от цветка в точке до грядки в точке + dir и ложится там кольцом */
        POLLEN,
        /** п. 4.131: печать посоха — цвет: номер печати и что с ней ({@link SigilArt}); остальное — у каждой своё ({@link #sigil}) */
        SIGIL
    }

    /** Эффект печати (п. 4.131): что значат dir и s — у каждой печати своё, рядом с её рисунком в client/SigilFx. */
    public static void sigil(ServerLevel level, arcanum.staff.StaffParts.Sigil sigil, int phase, Vec3 at, Vec3 dir, float s) {
        send(level, Kind.SIGIL, at, dir, sigil.ordinal() | phase << 8, s);
    }

    /** Магический круг печати перед навершием (каждый удачный каст) — радиус по ступени печати. */
    public static void circle(ServerLevel level, Vec3 at, Vec3 normal, int rgb, float radius) {
        send(level, Kind.CIRCLE, at, normal, rgb, radius);
    }

    /** Радиус, в котором игроки видят отклик. */
    public static final double RANGE = 48;
    /** То же для того, что падает с неба. */
    public static final double FAR = 160;

    /** Искра своего рисунка (п. 4.120): ванильные electric_spark и glow — крестики, вблизи крупные. size 1 — обычная. */
    public static net.minecraft.core.particles.ColorParticleOption spark(int rgb, float size) {
        return own(Reg.SPARK_FX.get(), rgb, size);
    }

    /** Мягкий светящийся огонёк (п. 4.120); с нулевой скоростью бродит, как светлячок. */
    public static net.minecraft.core.particles.ColorParticleOption mote(int rgb, float size) {
        return own(Reg.GLOW_FX.get(), rgb, size);
    }

    /**
     * Эффект от удара босса или зверя (п. 4.120): значок есть, а клубов зелья нет — у самых глаз они закрывали пол-экрана
     * посреди боя. Так же накладывает Тьму ванильный хранитель глубин.
     */
    public static net.minecraft.world.effect.MobEffectInstance hex(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,
                                                                   int ticks, int amplifier) {
        return new net.minecraft.world.effect.MobEffectInstance(effect, ticks, amplifier, false, false, true);
    }

    /** Клуб дыма своего цвета (п. 4.120). */
    public static net.minecraft.core.particles.ColorParticleOption puff(int rgb, float size) {
        return own(Reg.PUFF_FX.get(), rgb, size);
    }

    /** Капля студня, мёда или ила (п. 4.155): летит по дуге, на полу растекается лужицей. С нулевой скоростью у пола — сразу лужица. */
    public static net.minecraft.core.particles.ColorParticleOption drop(int rgb, float size) {
        return own(Reg.DROP_FX.get(), rgb, size);
    }

    /** Пузырь (п. 4.155): всплывает и лопается. */
    public static net.minecraft.core.particles.ColorParticleOption bubble(int rgb, float size) {
        return own(Reg.BUBBLE_FX.get(), rgb, size);
    }

    /** Лепесток или листок (п. 4.155): кружит и планирует. */
    public static net.minecraft.core.particles.ColorParticleOption petal(int rgb, float size) {
        return own(Reg.PETAL_FX.get(), rgb, size);
    }

    /** Сердечко (п. 4.155). */
    public static net.minecraft.core.particles.ColorParticleOption heart(int rgb, float size) {
        return own(Reg.HEART_FX.get(), rgb, size);
    }

    /** Льдинка, хлопок пепла или крупинка соли (п. 4.155). */
    public static net.minecraft.core.particles.ColorParticleOption flake(int rgb, float size) {
        return own(Reg.FLAKE_FX.get(), rgb, size);
    }

    /** Осколок стекла, воска или кристалла (п. 4.155): кувыркается и отскакивает. */
    public static net.minecraft.core.particles.ColorParticleOption shard(int rgb, float size) {
        return own(Reg.SHARD_FX.get(), rgb, size);
    }

    /** Знак (п. 4.155): проявляется, всплывает и тает — вместо букв стола чар. */
    public static net.minecraft.core.particles.ColorParticleOption glyph(int rgb, float size) {
        return own(Reg.GLYPH_FX.get(), rgb, size);
    }

    private static net.minecraft.core.particles.ColorParticleOption own(
            net.minecraft.core.particles.ParticleType<net.minecraft.core.particles.ColorParticleOption> type, int rgb, float size) {
        int a = Math.max(13, Math.min(255, Math.round(size * 128f)));
        return net.minecraft.core.particles.ColorParticleOption.create(type, a << 24 | rgb & 0xFFFFFF);
    }

    /** Всем игрокам рядом — только тем, у кого есть канал мода (у ванильных клиентов и тестовых игроков его нет). */
    public static void send(ServerLevel level, Kind kind, Vec3 at, Vec3 dir, int rgb, float strength) {
        Net.WorldFx payload = new Net.WorldFx(kind.ordinal(), at.x, at.y, at.z, (float) dir.x, (float) dir.y, (float) dir.z, rgb & 0xFFFFFF, strength);
        double range = kind == Kind.SKY_BOLT || kind == Kind.STAR_FALL ? FAR : RANGE;
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(at) <= range * range) Net.send(player, payload);
        }
    }

    public static void send(ServerLevel level, Kind kind, Vec3 at, int rgb, float strength) {
        send(level, kind, at, Vec3.ZERO, rgb, strength);
    }
}
