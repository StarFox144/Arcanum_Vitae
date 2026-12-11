package arcanum.staff;

/**
 * Модификатор печати (8.3, Фокус-кузня). Цена в 8.3 дана для Силы (+25 %), Расширения (+40 %) и Экономии (−15 %);
 * для остальных она не задана и принята +10…20 %. Без классов Minecraft — для модульных тестов.
 *
 * @param costFactor  множитель цены печати
 * @param powerFactor множитель силы (урон, толчок, длительность, дальность Разлома)
 * @param maxStack    сколько раз можно поставить (Сила — до ×3)
 * @param essence     эссенция кристалла, которым модификатор наносится в кузне
 */
public enum SigilMod {
    POWER("power", 1.25, 1.30, 3, "potentia"),
    WIDEN("widen", 1.40, 1.0, 1, "iter"),
    ECONOMY("economy", 0.85, 0.90, 1, "ordo"),
    PRECISION("precision", 1.15, 1.0, 1, "sensus"),
    SILENCE("silence", 1.10, 1.0, 1, "vacuum"),
    LUCK("luck", 1.20, 1.0, 1, "avaritia"),
    SILK_TOUCH("silk_touch", 1.20, 1.0, 1, "pannus");

    public final String id;
    public final double costFactor;
    public final double powerFactor;
    public final int maxStack;
    public final String essence;

    SigilMod(String id, double costFactor, double powerFactor, int maxStack, String essence) {
        this.id = id;
        this.costFactor = costFactor;
        this.powerFactor = powerFactor;
        this.maxStack = maxStack;
        this.essence = essence;
    }

    /**
     * Подходит ли печати (по её id). Удача и Шёлковое касание — печатям, которые добывают блоки (8.3: «Удача (для
     * Разлома)»; Замена тоже ломает блоки). Расширения нет у Фонаря, Стазиса, Шага ветра, Переноса и Парения — им нечего
     * расширять. Точность не нужна Оберегу, Переносу, Исцелению, Сотрясению, Чутью недр и Парению — они не целятся.
     * Стихийные печати (п. 4.68) с Расширением бьют шире: осколки Копья, союзники Исцеления, три ряда Шипов, радиус
     * Воронки; печати п. 4.80 — пять Клинков, волна шире, луч ветвится, удар шире, круг Цветения, глубже Чутьё, мост
     * в три ряда.
     */
    public boolean appliesTo(String sigil) {
        return switch (this) {
            case LUCK, SILK_TOUCH -> sigil.equals("rift") || sigil.equals("exchange");
            case WIDEN -> !sigil.equals("lantern") && !sigil.equals("stasis") && !sigil.equals("wind_step") && !sigil.equals("transfer")
                    && !sigil.equals("levitate");
            case PRECISION -> !sigil.equals("ward") && !sigil.equals("transfer") && !sigil.equals("mend") && !sigil.equals("quake")
                    && !sigil.equals("ore_sense") && !sigil.equals("levitate");
            default -> true;
        };
    }

    public static SigilMod byId(String id) {
        for (SigilMod m : values()) if (m.id.equals(id)) return m;
        return null;
    }
}
