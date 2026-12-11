package arcanum.golem;

/**
 * Тела големов (таблица 16.2 v1.0); урон в 16.2 не задан и принят по прочности тела.
 *
 * @param health здоровье
 * @param speed  множитель скорости (1.0 — 0.25 блока/тик, как у обычного моба)
 * @param slots  слотов инвентаря
 * @param armor  броня
 * @param damage урон Стража
 */
public enum GolemMaterial {
    STRAW("straw", 10, 1.2, 1, 0, 2),
    CLAY("clay", 20, 1.0, 2, 2, 3),
    WOOD("wood", 18, 1.1, 2, 1, 3),
    STONE("stone", 35, 0.8, 3, 6, 5),
    IRON("iron", 50, 0.9, 4, 10, 7),
    STARSILVER("starsilver", 40, 1.2, 6, 8, 6),
    ETHER_STEEL("ether_steel", 80, 1.0, 8, 14, 9);

    public final String id;
    public final float health;
    public final double speed;
    public final int slots;
    public final double armor;
    public final double damage;

    GolemMaterial(String id, float health, double speed, int slots, double armor, double damage) {
        this.id = id;
        this.health = health;
        this.speed = speed;
        this.slots = slots;
        this.armor = armor;
        this.damage = damage;
    }

    /** Соломенный голем горит сильнее (16.2: «Дешёвый, горит»). */
    public boolean flammable() {
        return this == STRAW;
    }

    /** Каменный не плавает (16.2). */
    public boolean sinks() {
        return this == STONE;
    }

    /** Эфирная сталь держит 3 улучшения вместо 2 (16.2). */
    public int upgradeSlots() {
        return this == ETHER_STEEL ? 3 : 2;
    }

    /** Звёздное серебро регенерирует от ауры (16.2). */
    public boolean auraRegen() {
        return this == STARSILVER;
    }

    public static GolemMaterial byId(String id) {
        for (GolemMaterial m : values()) if (m.id.equals(id)) return m;
        return CLAY;
    }
}
