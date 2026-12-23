package arcanum.familiar;

import arcanum.ArcanumMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import javax.annotation.Nullable;

/** Кто может стать фамильяром (п. 4.121): лакомство, шанс приручить, прибавка сил, откат приёма. */
public enum FamiliarKind {
    /** Боец: дерётся рядом; прыжок по цели. */
    MOON_LYNX("moon_lynx", 0xCFE0FF, 4, 6, 5, 160, false),
    /** Проводник: светит, водит к узлам силы. */
    ETHER_MOTH("ether_moth", 0xFFE290, 2, 6, 2, 600, false),
    /** Рыбак: приносит улов, благословляет водой. */
    MIST_HERON("mist_heron", 0x9FD8F0, 3, 6, 3, 2400, false),
    /** Скакун: под седлом, рывок рогами. */
    FROST_STAG("frost_stag", 0xBFEFFF, 4, 8, 5, 120, true),
    /** Летун: под упряжью, рывок в полёте. */
    VOID_RAY("void_ray", 0xC8A8FF, 4, 8, 6, 160, true);

    public final String id;
    /** Цвет камня в кулоне и искр. */
    public final int color;
    /** Одно угощение приручает с вероятностью 1/odds. */
    public final int odds;
    public final double health, healthPerLevel;
    /** Откат приёма (клавиша), тиков. */
    public final int cooldown;
    public final boolean rideable;
    public final TagKey<Item> treats;

    FamiliarKind(String id, int color, int odds, double health, double healthPerLevel, int cooldown, boolean rideable) {
        this.id = id;
        this.color = color;
        this.odds = odds;
        this.health = health;
        this.healthPerLevel = healthPerLevel;
        this.cooldown = cooldown;
        this.rideable = rideable;
        this.treats = TagKey.create(Registries.ITEM, ArcanumMod.rl("familiar_treats/" + id));
    }

    @Nullable
    public static FamiliarKind byId(String id) {
        for (FamiliarKind k : values()) if (k.id.equals(id)) return k;
        return null;
    }

    public ResourceLocation entity() {
        return ArcanumMod.rl(id);
    }
}
