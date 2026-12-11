package arcanum.warp.logic;

import java.util.Set;

/**
 * Помутнение (раздел 14 v1.0, решения п. 4.11 плана v1.1). Чистая математика без классов Minecraft.
 * Общее Помутнение W = временное + липкое + постоянное.
 */
public final class WarpMath {
    private WarpMath() {}

    /** Временное убывает на 1 каждые 5 минут (14.1). */
    public static final int TEMPORARY_DECAY_SECONDS = 300;
    /** Сбой ритуала «Видение» (11.4). */
    public static final int RITUAL_VISION = 2;
    /** Откат печати, когда эфира нет ни в посохе, ни в ауре (8.4). */
    public static final int BACKLASH = 1;
    public static final float BACKLASH_DAMAGE = 2f;
    /** Скверна за единицу эфира, «дососанную» из ауры (8.4). */
    public static final double AURA_DRAW_CORRUPTION = 0.2;
    /** Крафт запретного предмета — липкое (14.1). */
    public static final int FORBIDDEN_CRAFT = 1;
    /** Зелье «Ясный разум» (15). */
    public static final int CLEAR_MIND = 5;
    /** Запретная вкладка журнала видна с постоянного Помутнения 10 (14.3). Каждая её изученная запись — +1 постоянного (14.1). */
    public static final int FORBIDDEN_TAB = 10;
    public static final int FORBIDDEN_ENTRY = 1;
    /** «Убийство боссов» (14.1) — постоянное Помутнение и Запретное знание: Страж Порога, Матерь и Хор, Ткач. */
    public static final int BOSS_PERMANENT_THRESHOLD = 2, BOSS_PERMANENT_TIER4 = 3, BOSS_PERMANENT_WEAVER = 5;
    public static final int BOSS_FORBIDDEN_TIER4 = 3, BOSS_FORBIDDEN_WEAVER = 5;
    /** Облачение Пустоты: +3 постоянного при первом надевании (20.2), в бою — +1 временного с шансом 10 % за удар. */
    public static final int VOID_FIRST_WEAR = 3;
    public static final double VOID_COMBAT_CHANCE = 0.1;
    /** Провал (14.2): 30 сек сна в кармане Изнанки. */
    public static final int LAPSE_TICKS = 600;

    /**
     * «Чужие» пометки на страницах журнала после Зова (14.2): номер пометки 0–7 для страницы key или −1 —
     * пометка примерно на каждой третьей странице, всегда одна и та же.
     */
    public static int alienMark(String key) {
        int h = key.hashCode() * 0x9E3779B1;
        h ^= h >>> 15;
        if (Math.floorMod(h, 3) != 0) return -1;
        return Math.floorMod(h >>> 3, 8);
    }

    /** Подходит ли W под требование записи: не меньше min и, если задан max, не больше (14.3: «в диапазоне 20–40»). */
    public static boolean inRange(int w, int min, int max) {
        return w >= min && (max < 0 || w <= max);
    }

    /** Фон Изнанки (18.3): +1 временного раз в 2 мин — если нет Безмолвного амулета. */
    public static final int UNDERSIDE_BACKGROUND = 1;

    /**
     * Безмолвный амулет (15, 20.3): «−50 % Помутнения от событий» — временное от событий идёт вполовину. Половинки
     * копятся: {@code half} — сколько их уже накоплено (0 или 1). Возвращает {прибавка, новый half}.
     */
    public static int[] dampen(int amount, int half) {
        if (amount <= 0) return new int[]{amount, half};
        int sum = amount + Math.max(0, Math.min(1, half));
        return new int[]{sum / 2, sum % 2};
    }

    public static int total(int temporary, int sticky, int permanent) {
        return Math.max(0, temporary) + Math.max(0, sticky) + Math.max(0, permanent);
    }

    /** Как часто проверяется событие, сек: t = max(300, 2400 − W · 30) — от 40 до 5 минут (14.2). */
    public static int interval(int w) {
        return Math.max(300, 2400 - Math.max(0, w) * 30);
    }

    /** Шанс события при проверке: W / (W + 50). */
    public static double chance(int w) {
        return w <= 0 ? 0 : w / (w + 50.0);
    }

    /**
     * События 14.2: порог W и вес. Веса в v1.0 не заданы — частые лёгкие события весят больше.
     * {@code ready = false} — событию нужна ещё не сделанная система (моб-Шепчущий, Изнанка, скрытые записи), оно не выпадает.
     */
    public enum Event {
        WHISPER(5, 30, true),
        FALSE_SHADOW(5, 25, true),
        VISION(15, 15, true),
        MIND_HUNGER(15, 15, true),
        APPARITION(30, 10, true),
        INSIGHT(30, 10, true),
        BLIND_RAGE(50, 8, true),
        LAPSE(50, 5, true),
        CALL(80, 2, true);

        public final int threshold;
        public final int weight;
        public final boolean ready;

        Event(int threshold, int weight, boolean ready) {
            this.threshold = threshold;
            this.weight = weight;
            this.ready = ready;
        }

        public boolean available(int w) {
            return ready && w >= threshold;
        }

        /** Взвешенный выбор среди доступных при этом W; roll ∈ [0, 1). null — ничего не доступно. */
        public static Event pick(double roll, int w) {
            return pick(roll, w, null);
        }

        /** То же, но только из {@code only} (для тестов и команды); null — из всех. */
        public static Event pick(double roll, int w, Set<Event> only) {
            int sum = 0;
            for (Event e : values()) if (e.available(w) && (only == null || only.contains(e))) sum += e.weight;
            if (sum <= 0) return null;
            double target = Math.max(0, Math.min(0.999999, roll)) * sum;
            for (Event e : values()) {
                if (!e.available(w) || (only != null && !only.contains(e))) continue;
                target -= e.weight;
                if (target < 0) return e;
            }
            return null;
        }
    }

    /** Румб на 8 направлений по смещению (dx на восток, dz на юг): 0 — север, 1 — северо-восток … 7 — северо-запад. */
    public static int compass(double dx, double dz) {
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        return (int) Math.floorMod(Math.round(angle / 45.0), 8);
    }
}
