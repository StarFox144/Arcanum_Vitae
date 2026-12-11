package arcanum.logistics.logic;

/**
 * Правила Банки эссенции (раздел 12.2) без классов Minecraft: одна эссенция, до {@link #CAPACITY} единиц,
 * ярлык разрешает только свою эссенцию даже в пустой банке.
 */
public final class JarMath {
    private JarMath() {}

    public static final int CAPACITY = 250;
    /** Ступени заполнения для модели: 0 — пусто, 8 — полно. */
    public static final int FILL_STEPS = 8;

    /**
     * Сколько единиц {@code incoming} банка примет из {@code offered}.
     *
     * @param stored эссенция в банке или null, если пусто
     * @param label  ярлык или null
     */
    public static int accepts(String stored, int amount, String label, String incoming, int offered) {
        if (offered <= 0 || incoming == null) return 0;
        if (label != null && !label.equals(incoming)) return 0;
        if (amount > 0 && stored != null && !stored.equals(incoming)) return 0;
        return Math.min(offered, CAPACITY - Math.max(0, amount));
    }

    /** Ступень заполнения для модели: любая непустая банка — хотя бы 1. */
    public static int fillStep(int amount) {
        if (amount <= 0) return 0;
        return Math.max(1, Math.min(FILL_STEPS, (int) Math.ceil(amount * (double) FILL_STEPS / CAPACITY)));
    }
}
