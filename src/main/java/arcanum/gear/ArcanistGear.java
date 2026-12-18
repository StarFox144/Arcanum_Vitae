package arcanum.gear;

import net.minecraft.world.entity.LivingEntity;

/**
 * Мантия арканиста (п. 4.110): тканевая броня тира 2 для мага. Каждая надетая часть — печать на 5 % дешевле по эфиру
 * и откат на 8 % короче (полный набор: −20 % эфира, −32 % отката). Цену учитывает {@code Casting.cast}, откат —
 * {@code StaffItem.use}.
 */
public final class ArcanistGear {
    private ArcanistGear() {}

    public static final String MODEL = "arcanist_armor";
    public static final float COST_STEP = 0.05f;
    public static final float COOLDOWN_STEP = 0.08f;

    public static int pieces(LivingEntity e) {
        return GeoArmorItem.pieces(e, MODEL);
    }

    /** Множитель цены печати: 1 − 0,05 за часть. */
    public static float costFactor(LivingEntity e) {
        return costFactor(pieces(e));
    }

    public static float costFactor(int pieces) {
        return 1f - COST_STEP * pieces;
    }

    /** Откат печати в тиках: −8 % за часть, не меньше тика (печати без отката так и остаются без него). */
    public static int cooldown(LivingEntity e, int base) {
        return cooldown(pieces(e), base);
    }

    public static int cooldown(int pieces, int base) {
        if (base <= 0) return base;
        return Math.max(1, Math.round(base * (1f - COOLDOWN_STEP * pieces)));
    }
}
