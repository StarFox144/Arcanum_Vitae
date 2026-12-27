package arcanum.research;

import arcanum.api.ResearchCompletedEvent;
import arcanum.core.Net;
import arcanum.essence.Essences;
import arcanum.essence.logic.EssenceTree;
import arcanum.research.ResearchEntry.Requirement;
import arcanum.staff.StaffItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Map;

/** Состояние записей и проверка требований. Работает на обеих сторонах; меняет данные только сервер. */
public final class ResearchLogic {
    private ResearchLogic() {}

    public enum State { HIDDEN, VISIBLE, AVAILABLE, DONE }

    public static State state(ResearchEntry entry, PlayerKnowledge k, Player player) {
        if (k.isDone(entry.id())) return State.DONE;
        for (ResourceLocation parent : entry.parents()) {
            if (!k.isDone(parent)) return State.HIDDEN;
        }
        if (entry.hidden() && k.stage(entry.id()) == 0 && !stageMet(entry, k, player)) return State.HIDDEN;
        return stageMet(entry, k, player) ? State.AVAILABLE : State.VISIBLE;
    }

    /** Выполнены ли все требования текущей стадии. */
    public static boolean stageMet(ResearchEntry entry, PlayerKnowledge k, Player player) {
        int stage = k.stage(entry.id());
        if (stage >= entry.stages().size()) return true;
        for (Requirement r : entry.stages().get(stage).requirements()) {
            if (!met(r, k, player)) return false;
        }
        return true;
    }

    public static boolean met(Requirement r, PlayerKnowledge k, Player player) {
        if (r.type().equals("warp")) {
            int max = r.target().isEmpty() ? -1 : Integer.parseInt(r.target());
            return arcanum.warp.logic.WarpMath.inRange(progress(r, k, player), r.amount(), max);
        }
        return progress(r, k, player) >= Math.max(1, r.amount());
    }

    /** Текущее значение по требованию (для строки «3 / 5» в журнале). */
    public static int progress(Requirement r, PlayerKnowledge k, Player player) {
        switch (r.type()) {
            case "points":
                ResourceLocation tab = ResourceLocation.parse(r.target());
                return r.kind().equals(PlayerKnowledge.THEORY) ? k.theory(tab) : k.points(tab, r.kind());
            case "scan":
                return scanned(r.target(), k) ? 1 : 0;
            case "scan_count":
                return k.scanCount();
            case "essence":
                return k.knownEssences.contains(ResourceLocation.parse(r.target())) ? 1 : 0;
            case "essence_count": {
                int minTier = Integer.parseInt(r.kind());
                EssenceTree tree = Essences.tree(player.level().registryAccess());
                int n = 0;
                for (ResourceLocation id : k.knownEssences) if (tree.tier(id.toString()) >= minTier) n++;
                return n;
            }
            case "item": {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.target()));
                return player.getInventory().countItem(item);
            }
            case "craft": {
                // «#тег» — подходит любой созданный предмет тега (гейт тира 2: Тотем или Оберег).
                if (!r.target().startsWith("#")) return k.crafted.contains(ResourceLocation.parse(r.target())) ? 1 : 0;
                TagKey<Item> tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(r.target().substring(1)));
                for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                    if (k.crafted.contains(BuiltInRegistries.ITEM.getKey(h.value()))) return 1;
                }
                return 0;
            }
            case "weave":
                return k.weavesSolved.contains(r.target()) ? 1 : 0;
            case "warp":
                // Помутнение не меньше N (раздел 5: тип warp); kind — слой (temporary, sticky, permanent), иначе общее.
                return k.warp.layer(r.kind());
            case "staff_capacity": {
                // Гейт тира 1 (раздел 2.3): наибольшая ёмкость посоха в инвентаре игрока.
                int best = 0;
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    ItemStack s = player.getInventory().getItem(i);
                    if (s.getItem() instanceof StaffItem) best = Math.max(best, Math.round(StaffItem.data(s).capacity()));
                }
                return best;
            }
            default:
                return 0;
        }
    }

    private static boolean scanned(String target, PlayerKnowledge k) {
        if (target.startsWith("entity:#")) {
            // Любой изученный моб из тега типов сущностей (например, #arcanum:corrupted_mobs).
            TagKey<net.minecraft.world.entity.EntityType<?>> tag = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(target.substring("entity:#".length())));
            for (var h : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(tag)) {
                if (k.scannedEntities.contains(BuiltInRegistries.ENTITY_TYPE.getKey(h.value()))) return true;
            }
            return false;
        }
        if (target.startsWith("entity:")) {
            return k.scannedEntities.contains(ResourceLocation.parse(target.substring("entity:".length())));
        }
        if (target.startsWith("#")) {
            TagKey<Item> tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(target.substring(1)));
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(h.value());
                if (k.scannedItems.contains(id) || k.scannedBlocks.contains(id)) return true;
            }
            return false;
        }
        ResourceLocation id = ResourceLocation.parse(target);
        return k.scannedItems.contains(id) || k.scannedBlocks.contains(id);
    }

    /** Серверная обработка кнопки «Изучить». Клиенту не доверяем: всё проверяется заново. */
    public static void advance(ServerPlayer player, ResourceLocation id) {
        ResearchEntry entry = ResearchManager.serverEntries().get(id);
        if (entry == null) return;
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (state(entry, k, player) != State.AVAILABLE) return;
        advanceStage(player, entry, k, true);
    }

    /**
     * «Озарение» Плетения (6.6): текущая стадия открывается сразу, остальные её требования не нужны и не расходуются.
     * Запись должна быть видна (родители изучены).
     */
    public static void insight(ServerPlayer player, ResourceLocation id) {
        ResearchEntry entry = ResearchManager.serverEntries().get(id);
        if (entry == null) return;
        PlayerKnowledge k = PlayerKnowledge.of(player);
        State s = state(entry, k, player);
        if (s == State.HIDDEN || s == State.DONE) return;
        advanceStage(player, entry, k, false);
    }

    /**
     * Открыть запись целиком, без требований и видимости — например, за победу над боссом (19.1: «запись „Порог
     * пройден“»). Награды записи начисляются как обычно.
     */
    /** Вкладка «Запретное» (14.3). */
    public static final ResourceLocation FORBIDDEN_TAB = arcanum.ArcanumMod.rl("forbidden");

    public static void grant(ServerPlayer player, ResourceLocation id) {
        ResearchEntry entry = ResearchManager.serverEntries().get(id);
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (entry == null || k.isDone(id)) return;
        while (!k.isDone(id)) advanceStage(player, entry, k, false);
    }

    private static void advanceStage(ServerPlayer player, ResearchEntry entry, PlayerKnowledge k, boolean pay) {
        ResourceLocation id = entry.id();
        int stage = k.stage(id);
        if (stage < entry.stages().size()) {
            for (Requirement r : entry.stages().get(stage).requirements()) {
                if (!pay || !r.consume()) continue;
                if (r.type().equals("points")) {
                    ResourceLocation tab = ResourceLocation.parse(r.target());
                    if (r.kind().equals(PlayerKnowledge.THEORY)) k.spendTheory(tab, r.amount());
                    else k.addPoints(tab, r.kind(), -r.amount());
                } else if (r.type().equals("item")) {
                    Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.target()));
                    removeItems(player, item, r.amount());
                }
            }
            stage++;
            k.entryStages.put(id, stage);
        }
        if (stage >= entry.stages().size()) {
            k.doneEntries.add(id);
            k.entryStages.remove(id);
            // Запретные записи (14.1) оставляют постоянное Помутнение.
            if (FORBIDDEN_TAB.equals(entry.tab())) arcanum.warp.Warp.add(player, arcanum.warp.Warp.Layer.PERMANENT, arcanum.warp.logic.WarpMath.FORBIDDEN_ENTRY);
            for (Map.Entry<String, Integer> reward : entry.rewardPoints().entrySet()) {
                k.points.merge(reward.getKey(), reward.getValue(), Integer::sum);
            }
            player.displayClientMessage(Component.translatable("message.arcanum.research_done",
                    Component.translatable(entry.titleKey()).withStyle(ChatFormatting.GOLD)), false);
            player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("research.unlock"), SoundSource.PLAYERS, 0.6f, 1.4f);
            if (player.level() instanceof net.minecraft.server.level.ServerLevel sl)
                arcanum.core.Fx.send(sl, arcanum.core.Fx.Kind.UNLOCK, player.position(), 0x7FE0FF, 1f);
            NeoForge.EVENT_BUS.post(new ResearchCompletedEvent(player, id));
        } else {
            player.level().playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 1f);
        }
        Net.syncKnowledge(player);
    }

    private static void removeItems(ServerPlayer player, Item item, int amount) {
        int left = amount;
        for (int i = 0; i < player.getInventory().getContainerSize() && left > 0; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) {
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
            }
        }
        player.getInventory().setChanged();
    }
}
