package arcanum.abyss;

import arcanum.abyss.logic.AbyssMath;
import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.entity.player.Player;

/** Глубже какого этажа игрок не бывал и какого последнего хозяина одолел (п. 4.145). Переживает смерть. */
public record AbyssRecord(int best, int mastered) {
    public static final AbyssRecord EMPTY = new AbyssRecord(0, 0);
    public static final Codec<AbyssRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("best", 0).forGetter(AbyssRecord::best),
            Codec.INT.optionalFieldOf("mastered", 0).forGetter(AbyssRecord::mastered)).apply(i, AbyssRecord::new));

    public static AbyssRecord of(Player player) {
        return player.getData(Reg.ABYSS_RECORD.get());
    }

    /** Игрок ступил на этаж; true — глубже, чем когда-либо. */
    static boolean reach(Player player, int floor) {
        AbyssRecord r = of(player);
        if (floor <= r.best) return false;
        player.setData(Reg.ABYSS_RECORD.get(), new AbyssRecord(floor, r.mastered));
        return true;
    }

    static void master(Player player, int floor) {
        AbyssRecord r = of(player);
        if (floor > r.mastered) player.setData(Reg.ABYSS_RECORD.get(), new AbyssRecord(Math.max(r.best, floor), floor));
    }

    /** Может ли начать с этого этажа. */
    public boolean unlocked(int floor) {
        return AbyssMath.starts(mastered).contains(floor);
    }
}
