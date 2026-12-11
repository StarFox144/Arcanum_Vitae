package arcanum.weave;

import arcanum.core.Net;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchLogic;
import arcanum.research.ResearchManager;
import arcanum.warp.Warp;
import arcanum.weave.logic.WeaveMath;
import arcanum.weave.logic.WeaveMath.Field;
import arcanum.weave.logic.WeaveMath.Graph;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Плетение на сервере (раздел 6). Поле детерминировано (6.4.3): зерно = хэш(UUID игрока, «запись#стадия», номер
 * попытки), поэтому выход из экрана его не меняет. Клиент только рисует: сервер сам строит поле заново, проверяет, что
 * клетки свободны, эссенции постигнуты, на столе есть пергамент и чернила, и считает итог (6.5–6.6).
 */
public final class Weaving {
    private Weaving() {}

    /** С какого расстояния до стола можно плести. */
    public static final double TABLE_RANGE = 8;

    public static Set<Integer> pool(PlayerKnowledge k, Graph g) {
        Set<Integer> pool = new HashSet<>();
        for (ResourceLocation id : k.knownEssences) {
            int i = g.index(id.toString());
            if (i >= 0) pool.add(i);
        }
        return pool;
    }

    /** Нерешённое Плетение текущей стадии записи, если запись видна игроку; иначе null. */
    @Nullable
    public static ResearchEntry.WeaveSpec pending(ServerPlayer player, ResourceLocation entryId) {
        ResearchEntry entry = ResearchManager.serverEntries().get(entryId);
        if (entry == null) return null;
        PlayerKnowledge k = PlayerKnowledge.of(player);
        ResearchLogic.State s = ResearchLogic.state(entry, k, player);
        if (s == ResearchLogic.State.HIDDEN || s == ResearchLogic.State.DONE) return null;
        ResearchEntry.WeaveSpec spec = entry.weave(k.stage(entryId));
        return spec == null || k.weavesSolved.contains(spec.key()) ? null : spec;
    }

    public static int attempt(ServerPlayer player, ResearchEntry.WeaveSpec spec) {
        return PlayerKnowledge.of(player).weaveAttempts.getOrDefault(spec.key(), 0);
    }

    /** Поле этой попытки для эссенций, которые игрок знает сейчас; null — их не хватает. */
    @Nullable
    public static Field field(ServerPlayer player, ResearchEntry.WeaveSpec spec, Graph g) {
        int[] anchors = anchors(spec, g);
        if (anchors == null) return null;
        long seed = WeaveMath.seed(player.getUUID(), spec.key(), attempt(player, spec));
        return WeaveMath.generate(seed, spec.radius(), anchors, pool(PlayerKnowledge.of(player), g),
                arcanum.core.Config.WEAVE_DIFFICULTY.get(), g);
    }

    @Nullable
    private static int[] anchors(ResearchEntry.WeaveSpec spec, Graph g) {
        int[] a = new int[spec.anchors().size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = g.index(spec.anchors().get(i).toString());
            if (a[i] < 0) return null;
        }
        return a.length >= WeaveMath.MIN_ANCHORS ? a : null;
    }

    @Nullable
    public static ResearchTableBlockEntity table(ServerPlayer player, BlockPos pos) {
        if (!player.level().isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > TABLE_RANGE * TABLE_RANGE) return null;
        return player.level().getBlockEntity(pos) instanceof ResearchTableBlockEntity t ? t : null;
    }

    // ---------- Пакеты ----------

    public static void open(ServerPlayer player, BlockPos pos, ResourceLocation entryId) {
        if (table(player, pos) == null) {
            error(player, Component.translatable("message.arcanum.weave_no_table"));
            return;
        }
        ResearchEntry.WeaveSpec spec = pending(player, entryId);
        if (spec == null) {
            error(player, Component.translatable("message.arcanum.weave_nothing"));
            return;
        }
        Graph g = WeaveData.graph(player.registryAccess());
        Field f = field(player, spec, g);
        if (f == null) {
            error(player, missing(player, spec, g));
            return;
        }
        Net.send(player, new Net.WeaveReply(WeaveData.field(entryId.toString(), spec.key(), f, g, attempt(player, spec))));
    }

    /** Каких эссенций не хватает: решение на полном дереве минус постигнутые. */
    private static Component missing(ServerPlayer player, ResearchEntry.WeaveSpec spec, Graph g) {
        int[] anchors = anchors(spec, g);
        Set<Integer> all = new HashSet<>();
        for (int i = 0; i < g.size(); i++) all.add(i);
        Field full = anchors == null ? null : WeaveMath.generate(WeaveMath.seed(player.getUUID(), spec.key(), attempt(player, spec)),
                spec.radius(), anchors, all, arcanum.core.Config.WEAVE_DIFFICULTY.get(), g);
        Set<Integer> known = pool(PlayerKnowledge.of(player), g);
        Set<String> need = new TreeSet<>();
        if (full != null) for (int e : full.solution.values()) if (!known.contains(e)) need.add(g.ids.get(e));
        MutableComponent names = Component.empty();
        int i = 0;
        for (String id : need) {
            if (i++ > 0) names.append(", ");
            names.append(Essences.name(ResourceLocation.parse(id)));
        }
        return Component.translatable("message.arcanum.weave_unknown", names);
    }

    public static void action(ServerPlayer player, int action, BlockPos pos, ResourceLocation entryId, CompoundTag placedTag) {
        ResearchTableBlockEntity table = table(player, pos);
        ResearchEntry.WeaveSpec spec = pending(player, entryId);
        if (table == null || spec == null) {
            error(player, Component.translatable(table == null ? "message.arcanum.weave_no_table" : "message.arcanum.weave_nothing"));
            return;
        }
        Graph g = WeaveData.graph(player.registryAccess());
        Field f = field(player, spec, g);
        if (f == null) {
            error(player, missing(player, spec, g));
            return;
        }
        Map<Integer, Integer> chosen = WeaveData.placed(placedTag, g);
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (chosen.containsValue(-1) || WeaveMath.invalid(f, chosen, pool(k, g)) != null) {
            error(player, Component.translatable("message.arcanum.weave_invalid"));
            return;
        }
        Map<Integer, Integer> actual = new HashMap<>();
        chosen.forEach((c, e) -> actual.put(c, WeaveMath.actual(f, c, e, g)));
        ResourceLocation tab = ResearchManager.serverEntries().get(entryId).tab();
        if (action == Net.WeaveAction.HINT) {
            hint(player, k, tab, f, actual, g);
            return;
        }
        finish(player, k, table, spec, entryId, tab, f, chosen.size(), actual, g);
    }

    /** Подсказка (6.7): одна правильная клетка за 1 очко Теории категории записи. */
    private static void hint(ServerPlayer player, PlayerKnowledge k, ResourceLocation tab, Field f, Map<Integer, Integer> actual, Graph g) {
        if (k.points(tab, PlayerKnowledge.THEORY) < 1) {
            error(player, Component.translatable("message.arcanum.weave_hint_no_theory"));
            return;
        }
        int[] h = WeaveMath.hint(f, actual, g);
        if (h == null) {
            error(player, Component.translatable("message.arcanum.weave_hint_none"));
            return;
        }
        k.addPoints(tab, PlayerKnowledge.THEORY, -1);
        Net.syncKnowledge(player);
        CompoundTag t = new CompoundTag();
        t.putString("kind", "hint");
        t.putInt("cell", h[0]);
        t.putString("ess", g.ids.get(h[1]));
        Net.send(player, new Net.WeaveReply(t));
    }

    private static void finish(ServerPlayer player, PlayerKnowledge k, ResearchTableBlockEntity table, ResearchEntry.WeaveSpec spec,
                               ResourceLocation entryId, ResourceLocation tab, Field f, int cells, Map<Integer, Integer> actual, Graph g) {
        if (!table.canAfford(cells)) {
            error(player, Component.translatable("message.arcanum.weave_no_supplies", cells));
            return;
        }
        table.consume(cells);
        WeaveMath.Result r = WeaveMath.check(f, actual, g);
        CompoundTag t = new CompoundTag();
        t.putString("kind", "result");
        t.putBoolean("solved", r.solved());
        if (!r.solved()) {
            // Неудача стоит пергамента и чернил; следующая попытка — новое поле (6.4.3).
            k.weaveAttempts.merge(spec.key(), 1, Integer::sum);
            Net.syncKnowledge(player);
            t.putInt("missing", r.missing().size());
            Net.send(player, new Net.WeaveReply(t));
            return;
        }
        k.weavesSolved.add(spec.key());
        if (r.elegant()) k.addPoints(tab, PlayerKnowledge.THEORY, 1);
        if (r.resonances() > 0) k.addPoints(tab, PlayerKnowledge.OBSERVATION, r.resonances());
        if (r.distortedUsed() > 0) {
            Warp.addEvent(player, 1);
            k.addPoints(Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN, 2);
        }
        boolean insight = player.getRandom().nextDouble() < r.insightChance();
        t.putInt("used", r.used());
        t.putInt("min_len", r.minLen());
        t.putBoolean("elegant", r.elegant());
        t.putInt("repeats", r.repeats());
        t.putInt("resonances", r.resonances());
        t.putInt("distorted", r.distortedUsed());
        t.putBoolean("insight", insight);
        t.putInt("chance", (int) Math.round(r.insightChance() * 100));
        Net.syncKnowledge(player);
        Net.send(player, new Net.WeaveReply(t));
        player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("weave.complete"), SoundSource.PLAYERS, 1f, 0.8f);
        if (insight) {
            player.displayClientMessage(Component.translatable("message.arcanum.weave_insight").withStyle(ChatFormatting.GOLD), false);
            ResearchLogic.insight(player, entryId);
        }
    }

    private static void error(ServerPlayer player, Component message) {
        CompoundTag t = new CompoundTag();
        t.putString("kind", "error");
        t.putString("text", Component.Serializer.toJson(message, player.registryAccess()));
        Net.send(player, new Net.WeaveReply(t));
        player.displayClientMessage(message.copy().withStyle(ChatFormatting.RED), true);
    }
}
