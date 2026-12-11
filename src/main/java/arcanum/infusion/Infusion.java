package arcanum.infusion;

import arcanum.ArcanumMod;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * Свойства, которые накладывает алтарь (11.5, «наложение свойств»): свои «чары» мода через Data Component,
 * не трогая ванильные зачарования. Что подходит под свойство, решает рецепт (центр — тег предметов);
 * здесь — только действие. Каждое свойство накладывается на предмет один раз.
 */
public enum Infusion {
    /** «Эфирная заточка» (пример 11.5): +2 урона, прочность восстанавливается от эфира ауры. */
    AETHER_EDGE("aether_edge", true),
    /** «Защитная вязь»: +1 брони и +1 прочности брони. */
    WARDING("warding", false),
    /** «Неутомимость»: инструмент чинится от эфира ауры. */
    TIRELESS("tireless", true),
    /** «Безмолвие» (7.3): Безмолвное оружие — разрушает узел силы и даёт его Ядро. */
    SILENCE("silence", false);

    /** Сколько урона добавляет «Эфирная заточка». */
    public static final double EDGE_DAMAGE = 2;
    public static final double WARDING_ARMOR = 1, WARDING_TOUGHNESS = 1;
    /** Починка от эфира: раз в 5 секунд 1 прочность за 1 эфир чанка. */
    public static final int REPAIR_TICKS = 100;
    public static final float REPAIR_ETHER = 1f;

    public final String name;
    /** Чинится ли предмет от эфира ауры. */
    public final boolean repairs;

    Infusion(String name, boolean repairs) {
        this.name = name;
        this.repairs = repairs;
    }

    public ResourceLocation id() {
        return ArcanumMod.rl(name);
    }

    public String translationKey() {
        return "infusion.arcanum." + name;
    }

    @Nullable
    public static Infusion byId(ResourceLocation id) {
        for (Infusion i : values()) if (i.id().equals(id)) return i;
        return null;
    }
}
