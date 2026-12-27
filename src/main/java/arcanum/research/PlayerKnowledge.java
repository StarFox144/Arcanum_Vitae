package arcanum.research;

import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Прогресс игрока (раздел 4.4 плана). Data attachment на игроке, копируется при смерти.
 * Помутнение — {@link #warp} (раздел 14).
 */
public final class PlayerKnowledge {
    public static final String OBSERVATION = "observation";
    public static final String THEORY = "theory";
    public static final String FORBIDDEN = "forbidden";

    private static final Codec<Set<ResourceLocation>> SET =
            ResourceLocation.CODEC.listOf().xmap(HashSet::new, List::copyOf);
    private static final Codec<Map<ResourceLocation, Integer>> INT_MAP =
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).xmap(HashMap::new, m -> m);

    public static final Codec<PlayerKnowledge> CODEC = RecordCodecBuilder.create(i -> i.group(
            SET.optionalFieldOf("scanned_items", new HashSet<>()).forGetter(k -> k.scannedItems),
            SET.optionalFieldOf("scanned_blocks", new HashSet<>()).forGetter(k -> k.scannedBlocks),
            SET.optionalFieldOf("scanned_entities", new HashSet<>()).forGetter(k -> k.scannedEntities),
            SET.optionalFieldOf("known_essences", new HashSet<>()).forGetter(k -> k.knownEssences),
            SET.optionalFieldOf("noticed_essences", new HashSet<>()).forGetter(k -> k.noticedEssences),
            SET.optionalFieldOf("crafted", new HashSet<>()).forGetter(k -> k.crafted),
            SET.optionalFieldOf("done_entries", new HashSet<>()).forGetter(k -> k.doneEntries),
            INT_MAP.optionalFieldOf("entry_stages", new HashMap<>()).forGetter(k -> k.entryStages),
            INT_MAP.optionalFieldOf("essence_pool", new HashMap<>()).forGetter(k -> k.essencePool),
            Codec.unboundedMap(Codec.STRING, Codec.INT).xmap(m -> (Map<String, Integer>) new HashMap<>(m), m -> m)
                    .optionalFieldOf("points", new HashMap<>()).forGetter(k -> k.points),
            arcanum.warp.WarpState.CODEC.optionalFieldOf("warp", new arcanum.warp.WarpState()).forGetter(k -> k.warp),
            Codec.unboundedMap(Codec.STRING, Codec.INT).xmap(m -> (Map<String, Integer>) new HashMap<>(m), m -> m)
                    .optionalFieldOf("weave_attempts", new HashMap<>()).forGetter(k -> k.weaveAttempts),
            Codec.STRING.listOf().xmap(l -> (Set<String>) new HashSet<>(l), List::copyOf)
                    .optionalFieldOf("weaves_solved", new HashSet<>()).forGetter(k -> k.weavesSolved)
    ).apply(i, PlayerKnowledge::new));

    public final Set<ResourceLocation> scannedItems;
    public final Set<ResourceLocation> scannedBlocks;
    public final Set<ResourceLocation> scannedEntities;
    public final Set<ResourceLocation> knownEssences;
    public final Set<ResourceLocation> noticedEssences;
    /** Предметы, которые игрок хотя бы раз скрафтил (для требований типа craft). */
    public final Set<ResourceLocation> crafted;
    public final Set<ResourceLocation> doneEntries;
    /** Сколько стадий записи уже пройдено (для записей «в процессе»). */
    public final Map<ResourceLocation, Integer> entryStages;
    /** «Запас разума»: копии эссенций для будущего Плетения. */
    public final Map<ResourceLocation, Integer> essencePool;
    /** Очки знаний: ключ — «категория#вид», например arcanum:alchemy#observation. */
    public final Map<String, Integer> points;
    /** Помутнение (раздел 14): три слоя и счётчики событий. */
    public final arcanum.warp.WarpState warp;
    /** Плетение (раздел 6): номер попытки по ключу «запись#стадия» — от него зависит поле (6.4.3). */
    public final Map<String, Integer> weaveAttempts;
    /** Решённые Плетения: ключи «запись#стадия». */
    public final Set<String> weavesSolved;

    public PlayerKnowledge() {
        this(new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(),
                new HashSet<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new arcanum.warp.WarpState(), new HashMap<>(), new HashSet<>());
    }

    private PlayerKnowledge(Set<ResourceLocation> scannedItems, Set<ResourceLocation> scannedBlocks,
                            Set<ResourceLocation> scannedEntities, Set<ResourceLocation> knownEssences,
                            Set<ResourceLocation> noticedEssences, Set<ResourceLocation> crafted,
                            Set<ResourceLocation> doneEntries, Map<ResourceLocation, Integer> entryStages,
                            Map<ResourceLocation, Integer> essencePool, Map<String, Integer> points, arcanum.warp.WarpState warp,
                            Map<String, Integer> weaveAttempts, Set<String> weavesSolved) {
        this.scannedItems = new HashSet<>(scannedItems);
        this.scannedBlocks = new HashSet<>(scannedBlocks);
        this.scannedEntities = new HashSet<>(scannedEntities);
        this.knownEssences = new HashSet<>(knownEssences);
        this.noticedEssences = new HashSet<>(noticedEssences);
        this.crafted = new HashSet<>(crafted);
        this.doneEntries = new HashSet<>(doneEntries);
        this.entryStages = new HashMap<>(entryStages);
        this.essencePool = new HashMap<>(essencePool);
        this.points = new HashMap<>(points);
        this.warp = warp.copy();
        this.weaveAttempts = new HashMap<>(weaveAttempts);
        this.weavesSolved = new HashSet<>(weavesSolved);
    }

    /** Снимок для отправки клиенту: в одиночной игре пакет не сериализуется, а делить изменяемый объект между потоками нельзя. */
    public PlayerKnowledge copy() {
        return new PlayerKnowledge(scannedItems, scannedBlocks, scannedEntities, knownEssences, noticedEssences, crafted,
                doneEntries, entryStages, essencePool, points, warp, weaveAttempts, weavesSolved);
    }

    public static PlayerKnowledge of(Player player) {
        return player.getData(Reg.KNOWLEDGE.get());
    }

    public static String pointsKey(ResourceLocation category, String kind) {
        return category + "#" + kind;
    }

    public int points(ResourceLocation category, String kind) {
        return points.getOrDefault(pointsKey(category, kind), 0);
    }

    public void addPoints(ResourceLocation category, String kind, int amount) {
        if (amount != 0) points.merge(pointsKey(category, kind), amount, (a, b) -> Math.max(0, a + b));
    }

    /** Теория Основ общая (п. 4.147): понимание магии вообще закрывает нехватку Теории в любом разделе. */
    public int theory(ResourceLocation tab) {
        int own = points(tab, THEORY);
        return tab.equals(Scanning.BASICS) ? own : own + points(Scanning.BASICS, THEORY);
    }

    /** Потратить Теорию раздела; чего не хватило — берётся из общей. */
    public void spendTheory(ResourceLocation tab, int amount) {
        int own = Math.min(amount, points(tab, THEORY));
        addPoints(tab, THEORY, -own);
        if (amount > own) addPoints(Scanning.BASICS, THEORY, own - amount);
    }

    public int scanCount() {
        return scannedItems.size() + scannedBlocks.size() + scannedEntities.size();
    }

    public boolean isDone(ResourceLocation entry) {
        return doneEntries.contains(entry);
    }

    public int stage(ResourceLocation entry) {
        return entryStages.getOrDefault(entry, 0);
    }
}
