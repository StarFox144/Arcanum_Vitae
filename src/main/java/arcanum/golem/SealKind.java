package arcanum.golem;

/**
 * Печати-метки (16.4). Число печати — по виду: у отправки «оставлять N», у приёма приоритет 0–9, у запроса — сколько
 * штук держать в контейнере, у зоны — размер стада Пастуха. Две и больше печатей зоны одного канала задают углы
 * зоны, а их фильтр — с чем там работают големы (что подбирать, какой урожай собирать, что бросать в тигель).
 */
public enum SealKind {
    SEND("send", 0, 0, 999),
    RECEIVE("receive", 0, 0, 9),
    REQUEST("request", 16, 1, 999),
    /** Число зоны — размер стада для Пастуха; фильтр — с чем работают големы в зоне. */
    ZONE("zone", 8, 2, 64);

    public final String id;
    public final int defaultValue;
    public final int min;
    public final int max;

    SealKind(String id, int defaultValue, int min, int max) {
        this.id = id;
        this.defaultValue = defaultValue;
        this.min = min;
        this.max = max;
    }

    public int clamp(int value) {
        return Math.max(min, Math.min(max, value));
    }
}
