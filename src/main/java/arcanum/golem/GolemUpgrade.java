package arcanum.golem;

/** Улучшения голема (16.5): до 2 на голема (у Эфирной стали — 3, вместе с её веткой). */
public enum GolemUpgrade {
    /** +25 % скорости. */
    SPEED("speed"),
    /** Носит вдвое больше: слотов инвентаря ×2. */
    STRENGTH("strength"),
    /** Радиус поиска ×2: квадрат вокруг дома и дальность печатей канала. */
    VISION("vision"),
    /** Не горит и не получает урона от огня и лавы. */
    FIRE_RESISTANCE("fire_resistance"),
    /** Держится на воде (и каменный) и не обходит воду стороной. */
    SWIMMING("swimming"),
    /** Добыча как с Удачей III (урожай, брёвна) и Добычей III (забой, бой). */
    LUCK("luck"),
    /** Добыча как с Шёлковым касанием (для Шахтёра тира 4 и будущих ядер). */
    SILK_TOUCH("silk_touch"),
    /** Голем не издаёт звуков. */
    SILENCE("silence"),
    /** «Самостоятельность»: при HP < 30 % идёт к Ауральной стойке и чинится эфиром ауры. */
    SELF_REPAIR("self_repair");

    public final String id;

    GolemUpgrade(String id) {
        this.id = id;
    }

    public static GolemUpgrade byId(String id) {
        for (GolemUpgrade u : values()) if (u.id.equals(id)) return u;
        return null;
    }
}
