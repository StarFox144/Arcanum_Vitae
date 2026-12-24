package arcanum.core;

import java.util.Locale;

/**
 * Стиль оружия (п. 4.130): из чего оно — так выглядят его след, осколки и попадание. Рисунки —
 * {@code textures/particle/strike/*_<стиль>_*.png} из {@code tools/GenStrikeFx.py}; на клиенте их показывает StrikeFx.
 * Без классов игры: проверяется обычными тестами.
 */
public enum WeaponStyle {
    /** Эфирная сталь: грани кристалла. */
    ETHER(0x9CF0FF, "ether_steel"),
    /** Пустота: рваная прореха, вихрь внутрь. */
    VOID(0xD090FF, "void_matter"),
    /** Звёздное серебро: полумесяц и звёздная пыль. */
    MOON(0xE6EEFF, "starsilver"),
    /** Люминит: светящиеся листья. */
    MINT(0x8CFFD0, "luminite"),
    /** Грозовой кварц: молнии. */
    STORM(0xB8DCFF, "storm_quartz"),
    /** Скверностекло: треугольные осколки. */
    GLASS(0xD87AE0, "blightglass"),
    /** Пепельное железо: пламя. */
    EMBER(0xFF8A3C, "ash_iron"),
    /** Призматит: радужные грани (лук — только попадание). */
    PRISM(0xD8E8FF, "prismatite"),
    /** Порог: камни свода и фиолетовый свет. */
    GATE(0xB070F0, "threshold"),
    /** Студень: брызги. */
    JELLY(0xFF8CD0, "jelly"),
    /** Набат: волна звона. */
    BELL(0xF4DC9A, "toll"),
    /** Нить Ткача: золотые нити. */
    THREAD(0xF8D860, "needle"),
    /** Улей: соты и мёд. */
    HONEY(0xFFB43C, "swarm"),
    /** Янтарь. */
    AMBER(0xFFB43C, "amber");

    /** Метки попадания — в пакете рядом с номером стиля (поле цвета): крит, тяжёлое, колющее. */
    public static final int CRIT = 0x100, HEAVY = 0x200, PIERCE = 0x400;

    public final int color;
    private final String prefix;

    WeaponStyle(int color, String prefix) {
        this.color = color;
        this.prefix = prefix;
    }

    /** Имя в файлах рисунков. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Стиль предмета по имени без пространства имён; null — не оружие мода. */
    public static WeaponStyle of(String item) {
        for (WeaponStyle s : values()) if (item.startsWith(s.prefix)) return s;
        return null;
    }

    /** Тяжёлое оружие: клинок вязнет в ударе дольше, попадание крупнее и глуше. */
    public static boolean heavy(String item) {
        return item.endsWith("_axe") || item.endsWith("_hammer") || item.endsWith("_scythe") || item.endsWith("_flail");
    }

    /** Колющее оружие. */
    public static boolean piercing(String item) {
        return item.endsWith("_dagger") || item.endsWith("_spear") || item.endsWith("_rapier");
    }

    public int pack(boolean crit, boolean heavy, boolean pierce) {
        return ordinal() | (crit ? CRIT : 0) | (heavy ? HEAVY : 0) | (pierce ? PIERCE : 0);
    }

    public static WeaponStyle unpack(int packed) {
        return values()[Math.floorMod(packed & 0xFF, values().length)];
    }
}
