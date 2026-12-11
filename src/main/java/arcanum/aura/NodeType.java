package arcanum.aura;

import net.minecraft.util.RandomSource;

/**
 * Типы узлов силы (раздел 7.3 плана). В вехе 0.3 — три типа, которым не нужны посохи и Скверна; Безмолвный — с тиром 3;
 * Голодный и Порченый появятся вместе со своими системами. Веса генерации — из таблицы 7.3
 * (60 / 12 / 15 / 2), нормированные на эти типы.
 *
 * @param boost         бонус к базе ауры чанка
 * @param regenInterval тиков на восстановление 1 единицы эссенции; 0 — не восстанавливается сам
 * @param weight        вес при генерации
 */
public enum NodeType {
    ORDINARY("ordinary", 0.5f, 1200, 60),
    BRIGHT("bright", 1.0f, 600, 12),
    DIM("dim", 0.2f, 0, 15),
    /** Безмолвный (7.3, ~2 %): эссенций нет, гасит посохи в радиусе 8 блоков; удар откалывает Безмолвную пыль. */
    SILENT("silent", 0f, 0, 2);

    public final String id;
    public final float boost;
    public final int regenInterval;
    public final int weight;

    NodeType(String id, float boost, int regenInterval, int weight) {
        this.id = id;
        this.boost = boost;
        this.regenInterval = regenInterval;
        this.weight = weight;
    }

    public static NodeType byId(String id) {
        for (NodeType t : values()) if (t.id.equals(id)) return t;
        return ORDINARY;
    }

    public static NodeType random(RandomSource rnd) {
        int total = 0;
        for (NodeType t : values()) total += t.weight;
        int roll = rnd.nextInt(total);
        for (NodeType t : values()) {
            roll -= t.weight;
            if (roll < 0) return t;
        }
        return ORDINARY;
    }

    /** Яркость узла — множитель запаса эссенций (раздел 7.3, «Модификаторы узла»). */
    public enum Brightness {
        WEAK("weak", 0.6f, 30), NORMAL("normal", 1.0f, 50), STRONG("strong", 1.5f, 20);

        public final String id;
        public final float multiplier;
        public final int weight;

        Brightness(String id, float multiplier, int weight) {
            this.id = id;
            this.multiplier = multiplier;
            this.weight = weight;
        }

        public static Brightness byId(String id) {
            for (Brightness b : values()) if (b.id.equals(id)) return b;
            return NORMAL;
        }

        public static Brightness random(RandomSource rnd) {
            int roll = rnd.nextInt(100);
            for (Brightness b : values()) {
                roll -= b.weight;
                if (roll < 0) return b;
            }
            return NORMAL;
        }
    }
}
