package arcanum.brew;

import java.util.List;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

/**
 * Настои Тигля (п. 4.126). У каждого две формы: склянку пьют ({@code ticks} — сколько действует), метательную колбу
 * бросают — и действует настой иначе. Порядок записан в сохранениях по {@link #id}, а не по номеру.
 */
public enum Brew implements StringRepresentable {
    STONESKIN("stoneskin", 0xB09A7C, 3600),
    PHOENIX("phoenix", 0xFF6A1E, 6000),
    STORMBLOOD("stormblood", 0x7CC4FF, 2400),
    ETHER_TIDE("ether_tide", 0x74F0CE, 2400),
    TRUESIGHT("truesight", 0xC79CFF, 3600),
    HONEYWARD("honeyward", 0xFFB62E, 2400),
    BOUNCE("bounce", 0x86E05A, 3600),
    UMBRAL("umbral", 0x6A58B0, 1200);

    public static final List<Brew> ALL = List.of(values());

    public final String id;
    public final int color, ticks;

    Brew(String id, int color, int ticks) {
        this.id = id;
        this.color = color;
        this.ticks = ticks;
    }

    @Nullable
    public static Brew byId(String id) {
        for (Brew b : ALL) if (b.id.equals(id)) return b;
        return null;
    }

    @Override
    public String getSerializedName() {
        return id;
    }
}
