package arcanum.angling;

import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.entity.player.Player;

/** Книга улова (п. 4.146): сколько каких дивных рыб поймано и какая была самой большой. Переживает смерть. */
public record CatchLog(Map<String, Entry> fish) {
    public record Entry(int count, int best) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("count").forGetter(Entry::count),
                Codec.INT.fieldOf("best").forGetter(Entry::best)).apply(i, Entry::new));
    }

    /** Чем примечателен новый улов. */
    public enum Note { PLAIN, RECORD, FIRST }

    public static final CatchLog EMPTY = new CatchLog(Map.of());
    public static final Codec<CatchLog> CODEC = Codec.unboundedMap(Codec.STRING, Entry.CODEC).xmap(CatchLog::new, CatchLog::fish);

    public static CatchLog of(Player p) {
        return p.getData(Reg.CATCH_LOG.get());
    }

    public Entry of(Fish f) {
        return fish.getOrDefault(f.id, new Entry(0, 0));
    }

    /** Сколько видов уже поймано. */
    public int kinds() {
        int n = 0;
        for (Fish f : Fish.values()) if (of(f).count > 0) n++;
        return n;
    }

    static Note add(Player p, Fish f, int size) {
        CatchLog log = of(p);
        Entry e = log.of(f);
        Map<String, Entry> all = new HashMap<>(log.fish);
        all.put(f.id, new Entry(e.count + 1, Math.max(e.best, size)));
        p.setData(Reg.CATCH_LOG.get(), new CatchLog(Map.copyOf(all)));
        return e.count == 0 ? Note.FIRST : size > e.best ? Note.RECORD : Note.PLAIN;
    }
}
