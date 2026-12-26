package arcanum.abyss.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Счёт Бездонного лабиринта (п. 4.145): какой этаж насколько велик, сколько на нём печатей и волн, чем он проклят и какие дары
 * предлагает алтарь. Без классов Minecraft.
 */
public final class AbyssMath {
    private AbyssMath() {}

    /** Каждый пятый этаж — хозяин; каждый десятый — великий босс, перевязанный Узлом судьбы. */
    public static final int STEP = 5, GRAND = 10;
    /** Сторона комнаты и высота её внутри. */
    public static final int CELL = 16, HEIGHT = 9;

    public enum Theme {
        VAULT, SUNKEN, ROOTS, EMBER, CRYSTAL, HOLLOW;

        public final String id = name().toLowerCase();
    }

    /** Проклятия этажа. */
    public enum Curse {
        DARK, DROUGHT, CROWD, FURY, FRAGILE, STORM;

        public final String id = name().toLowerCase();
    }

    /** Дары алтаря: действуют до конца спуска, складываются. */
    public enum Boon {
        MIGHT, SKIN, VIGOR, SPRING, THIRST, HASTE, THRIFT, GREED;

        public final String id = name().toLowerCase();
    }

    /** Хозяин этажа. */
    public enum Master { DAUGHTER, VOICE, GUARDIAN, QUEEN, MAGE }

    public static boolean master(int floor) {
        return floor % STEP == 0;
    }

    public static boolean grand(int floor) {
        return floor % GRAND == 0;
    }

    /** Кто ждёт на этаже хозяина: пятый, пятнадцатый… — дочери и голоса, десятый, двадцатый… — великие по очереди. */
    public static Master masterOf(int floor) {
        if (grand(floor)) return Master.values()[2 + Math.floorMod(floor / GRAND - 1, 3)];
        return floor / STEP / 2 % 2 == 0 ? Master.DAUGHTER : Master.VOICE;
    }

    /** Виток Узла судьбы у великого босса: на десятом этаже — первый, дальше по одному, до пятого. */
    public static int coil(int floor) {
        return Math.max(1, Math.min(5, floor / GRAND));
    }

    public static Theme theme(int floor) {
        return Theme.values()[Math.floorMod((floor - 1) / STEP, Theme.values().length)];
    }

    /** Сторона сетки комнат. */
    public static int size(int floor) {
        return floor <= 3 ? 3 : floor <= 9 ? 4 : 5;
    }

    /** Сколько печатей держат люк. */
    public static int seals(int floor) {
        return master(floor) ? 0 : floor <= 2 ? 2 : floor <= 9 ? 3 : floor <= 19 ? 4 : 5;
    }

    public static int waves(int floor) {
        return floor <= 2 ? 1 : floor <= 12 ? 2 : 3;
    }

    /** Сколько врагов в волне: растёт с глубиной и числом игроков, но не выше двенадцати. */
    public static int crowd(int floor, int players, boolean curse) {
        double n = 3 + Math.min(4, floor / 4.0) + 1.5 * (Math.max(1, players) - 1);
        return (int) Math.min(12, Math.round(curse ? n * 1.5 : n));
    }

    /** Во сколько раз живучее обычного. */
    public static double health(int floor) {
        return 1 + 0.08 * (floor - 1);
    }

    /** Во сколько раз больнее бьёт. */
    public static double damage(int floor) {
        return 1 + 0.045 * (floor - 1);
    }

    /** Страж печати — крупный враг в последней волне: с четвёртого этажа. */
    public static boolean elite(int floor, int wave) {
        return floor >= 4 && wave == waves(floor) - 1;
    }

    public static int curseCount(int floor) {
        return master(floor) || floor < 3 ? 0 : floor < 10 ? 1 : floor < 20 ? 2 : 3;
    }

    /** Проклятия этажа — по зерну спуска, без повторов. */
    public static List<Curse> curses(long seed, int floor) {
        List<Curse> all = new ArrayList<>(List.of(Curse.values()));
        Collections.shuffle(all, new Random(mix(seed, floor) ^ 0x51F0CAFEL));
        return List.copyOf(all.subList(0, curseCount(floor)));
    }

    /** Щедрый этаж: сокровищ вдвое. Чаще там, где проклятий больше. */
    public static boolean bounty(long seed, int floor) {
        return !master(floor) && new Random(mix(seed, floor) ^ 0xB0A7L).nextDouble() < 0.1 + 0.08 * curseCount(floor);
    }

    /** Есть ли на этаже алтарь дара: первый и третий из каждых пяти. */
    public static boolean shrine(int floor) {
        return floor % STEP == 1 || floor % STEP == 3;
    }

    /** Три разных дара на выбор. */
    public static List<Boon> offer(long seed, int floor) {
        List<Boon> all = new ArrayList<>(List.of(Boon.values()));
        Collections.shuffle(all, new Random(mix(seed, floor) ^ 0xD0A3L));
        return List.copyOf(all.subList(0, 3));
    }

    // ---------- сила даров и проклятий ----------

    public static float dealt(int might) {
        return 1 + 0.12f * might;
    }

    /** Доля урона, что доходит до игрока: каждая «Кожа» снимает десятую часть остатка. */
    public static float taken(int skin, boolean fragile) {
        return (float) Math.pow(0.9, skin) * (fragile ? 1.2f : 1);
    }

    /** Цена печатей посоха. */
    public static float etherCost(int thrift, boolean drought) {
        return (float) Math.pow(0.88, thrift) * (drought ? 1.4f : 1);
    }

    /** Осколков Бездны за сломанную печать. */
    public static int shards(int floor, int greed) {
        return 1 + floor / 8 + greed;
    }

    /** Разряд сокровищ: 0…2. */
    public static int tier(int floor) {
        return floor <= 5 ? 0 : floor <= 15 ? 1 : 2;
    }

    // ---------- откуда начинать ----------

    /** Этажи, с которых можно начать: первый и каждый сразу за побеждённым хозяином. */
    public static List<Integer> starts(int mastered) {
        List<Integer> out = new ArrayList<>(List.of(1));
        for (int f = STEP; f <= mastered; f += STEP) out.add(f + 1);
        return out;
    }

    /** Следующий вариант начала по кругу. */
    public static int nextStart(int current, int mastered) {
        List<Integer> all = starts(mastered);
        int i = all.indexOf(current);
        return all.get((i + 1) % all.size());
    }

    /** Дары, что полагаются начавшему глубже: по одному за каждую пропущенную пятёрку, но не больше четырёх. */
    public static int headStart(int floor) {
        return Math.min(4, (floor - 1) / STEP);
    }

    public static long mix(long seed, int floor) {
        long h = seed * 0x9E3779B97F4A7C15L + floor * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ h >>> 32;
    }
}
