package arcanum.staff.logic;

/**
 * Формулы посоха (раздел 8.1 плана). Чистая логика без классов Minecraft.
 * <ul>
 *   <li>Навершие даёт скидку на эфир: медное 0 %, золотое 10 %.</li>
 *   <li>Сердечник — кристалл первичной эссенции: −25 % стоимости и +15 % силы печатей этой эссенции.</li>
 *   <li>Сбалансированный сердечник: −10 % ко всем печатям.</li>
 * </ul>
 */
public final class StaffMath {
    private StaffMath() {}

    public static final double CORE_MATCH_DISCOUNT = 0.25;
    public static final double CORE_MATCH_POWER = 0.15;
    public static final double BALANCED_DISCOUNT = 0.10;

    public enum CoreMatch { NONE, MATCH, BALANCED }

    /** Стоимость печати или крафта в эфире после всех скидок. */
    public static float cost(float base, double capDiscount, CoreMatch match) {
        double k = 1.0 - capDiscount;
        if (match == CoreMatch.MATCH) k *= 1.0 - CORE_MATCH_DISCOUNT;
        else if (match == CoreMatch.BALANCED) k *= 1.0 - BALANCED_DISCOUNT;
        return (float) Math.max(0, base * k);
    }

    /** Множитель силы печати. */
    public static float power(CoreMatch match) {
        return match == CoreMatch.MATCH ? (float) (1.0 + CORE_MATCH_POWER) : 1f;
    }

    /** Сколько раз можно оплатить cost из запаса ether (для Shift-крафта на руническом верстаке). */
    public static int affordable(float ether, float cost, int limit) {
        if (cost <= 0) return limit;
        return (int) Math.min(limit, Math.floor(ether / cost + 1e-4));
    }

    /** Скорость стойки (п. 4.147): 2 эфира в секунду, а большие посохи и батареи — быстрее, чтобы полный заряд занимал не больше 100 секунд. */
    public static float standRate(float capacity) {
        return Math.max(2f, capacity / 100f);
    }

    /** Зарядка на стойке: сколько эфира взять за шаг, не превышая ёмкость. */
    public static float chargeStep(float ether, float capacity, float rate) {
        return Math.max(0f, Math.min(rate, capacity - ether));
    }
}
