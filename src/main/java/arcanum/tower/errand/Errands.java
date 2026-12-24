package arcanum.tower.errand;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.mob.WanderingArcanist;
import arcanum.research.PlayerKnowledge;
import arcanum.tower.logic.ErrandMath;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Поручения арканиста на сервере (п. 4.123): что предложить, взять, сдать; счёт охоты; разговор. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Errands {
    private Errands() {}

    /** Действия с экрана разговора. */
    public static final int TRADE = 0, ACCEPT = 1, TURN_IN = 2, ABANDON = 3, CLOSE = 4;
    public enum State {OFFER, ACTIVE, READY}

    /** Одно поручение на экране: клиенту данных не нужно — всё в пакете. */
    public record View(ResourceLocation id, Errand.Kind kind, String target, int count, int progress, State state,
                       List<ItemStack> rewards, int observation, int theory) {
        public static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.of((buf, v) -> {
            buf.writeResourceLocation(v.id);
            buf.writeEnum(v.kind);
            buf.writeUtf(v.target);
            buf.writeVarInt(v.count);
            buf.writeVarInt(v.progress);
            buf.writeEnum(v.state);
            ItemStack.LIST_STREAM_CODEC.encode(buf, v.rewards);
            buf.writeVarInt(v.observation);
            buf.writeVarInt(v.theory);
        }, buf -> new View(buf.readResourceLocation(), buf.readEnum(Errand.Kind.class), buf.readUtf(), buf.readVarInt(), buf.readVarInt(),
                buf.readEnum(State.class), ItemStack.LIST_STREAM_CODEC.decode(buf), buf.readVarInt(), buf.readVarInt()));
        public static final StreamCodec<RegistryFriendlyByteBuf, List<View>> LIST = CODEC.apply(ByteBufCodecs.list());
    }

    public static ErrandLog log(ServerPlayer player) {
        return player.getData(Reg.ERRAND_LOG.get());
    }

    public static void setLog(ServerPlayer player, ErrandLog log) {
        player.setData(Reg.ERRAND_LOG.get(), log);
    }

    /** Предложения этого гостя игроку: по известности и записям журнала, без уже взятых и выполненных у него же. */
    public static List<ResourceLocation> offers(ServerPlayer player, long visit) {
        ErrandLog log = log(player);
        PlayerKnowledge knowledge = PlayerKnowledge.of(player);
        Map<String, Integer> weights = new TreeMap<>();
        ErrandManager.INSTANCE.all().forEach((id, e) -> {
            if (log.renown() >= e.renown() && e.research().map(knowledge::isDone).orElse(true)) weights.put(id.toString(), e.weight());
        });
        return ErrandMath.offers(visit, weights, ErrandMath.OFFERS).stream().map(ResourceLocation::parse)
                .filter(id -> !log.has(id) && !Long.valueOf(visit).equals(log.done().get(id))).toList();
    }

    /** Сколько уже есть: для охоты — счёт из журнала, для сбора — предметы в инвентаре. */
    public static int progress(ServerPlayer player, ResourceLocation id, Errand e) {
        if (e.kind() == Errand.Kind.HUNT) return Math.min(e.count(), log(player).progress(id));
        int n = 0;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (e.wants(inv.getItem(i))) n += inv.getItem(i).getCount();
        return Math.min(e.count(), n);
    }

    public static List<View> views(ServerPlayer player, long visit) {
        List<View> out = new ArrayList<>();
        Map<ResourceLocation, Errand> all = ErrandManager.INSTANCE.all();
        for (ErrandLog.Active a : log(player).active()) {
            Errand e = all.get(a.id());
            if (e == null) continue; // запись убрали из данных — просто не показываем
            int p = progress(player, a.id(), e);
            out.add(view(a.id(), e, p, p >= e.count() ? State.READY : State.ACTIVE));
        }
        for (ResourceLocation id : offers(player, visit)) out.add(view(id, all.get(id), 0, State.OFFER));
        return out;
    }

    private static View view(ResourceLocation id, Errand e, int progress, State state) {
        return new View(id, e.kind(), e.target(), e.count(), progress, state, e.rewards(), e.observation(), e.theory());
    }

    public static void show(ServerPlayer player, WanderingArcanist who) {
        Net.send(player, new Net.ArcanistTalk(who.getId(), log(player).renown(), views(player, who.visit())));
    }

    /** Действие с экрана: клиенту не верим — арканист рядом и говорит именно с этим игроком. */
    public static void onAction(ServerPlayer player, int entity, int action, ResourceLocation id) {
        if (!(player.level().getEntity(entity) instanceof WanderingArcanist who) || !who.isAlive()) return;
        if (action == CLOSE) {
            if (who.talkingWith(player)) who.endTalk();
            return;
        }
        if (!who.talkingWith(player) || player.distanceToSqr(who) > 100 || player.isSpectator()) return;
        switch (action) {
            case TRADE -> who.trade(player);
            case ACCEPT -> {
                boolean ok = accept(player, who.visit(), id);
                who.answer(ok);
                show(player, who);
            }
            case TURN_IN -> {
                boolean ok = turnIn(player, who, id);
                who.answer(ok);
                if (ok) BossAnims.play(who, "present");
                show(player, who);
            }
            case ABANDON -> {
                setLog(player, log(player).drop(id));
                show(player, who);
            }
            default -> {}
        }
    }

    public static boolean accept(ServerPlayer player, long visit, ResourceLocation id) {
        ErrandLog log = log(player);
        if (log.active().size() >= ErrandMath.MAX_ACTIVE || !offers(player, visit).contains(id)) return false;
        setLog(player, log.accept(id));
        return true;
    }

    public static boolean turnIn(ServerPlayer player, WanderingArcanist who, ResourceLocation id) {
        Errand e = ErrandManager.INSTANCE.all().get(id);
        if (e == null || !log(player).has(id) || progress(player, id, e) < e.count()) return false;
        if (e.kind() == Errand.Kind.BRING) {
            int left = e.count();
            Inventory inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack s = inv.getItem(i);
                if (!e.wants(s)) continue;
                int n = Math.min(left, s.getCount());
                s.shrink(n);
                left -= n;
            }
        }
        int before = ErrandMath.tier(log(player).renown());
        setLog(player, log(player).finish(id, who.visit()));
        for (ItemStack r : e.rewards()) player.getInventory().placeItemBackInInventory(r.copy());
        if (e.observation() + e.theory() > 0) {
            PlayerKnowledge k = PlayerKnowledge.of(player);
            k.addPoints(ArcanumMod.rl("basics"), PlayerKnowledge.OBSERVATION, e.observation());
            k.addPoints(ArcanumMod.rl("basics"), PlayerKnowledge.THEORY, e.theory());
            Net.syncKnowledge(player);
        }
        ExperienceOrb.award((ServerLevel) player.level(), who.position().add(0, 0.8, 0), 12 + 4 * e.renown());
        int tier = ErrandMath.tier(log(player).renown());
        arcanum.core.Milestones.award(player, "errand");
        if (tier >= ErrandMath.LAST_TIER) arcanum.core.Milestones.award(player, "renown");
        if (tier > before) player.displayClientMessage(Component.translatable("message.arcanum.arcanist.tier." + tier).withStyle(ChatFormatting.GOLD), false);
        return true;
    }

    /** Охота засчитывается тому, кому игра приписала победу (и за удар фамильяра хозяина тоже). */
    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        ServerPlayer player = event.getEntity().getKillCredit() instanceof ServerPlayer p ? p
                : event.getSource().getEntity() instanceof arcanum.familiar.Familiar f && f.bond().owner() != null
                && event.getEntity().level().getPlayerByUUID(f.bond().owner()) instanceof ServerPlayer o ? o : null;
        if (player != null) hunted(player, event.getEntity().getType());
    }

    public static void hunted(ServerPlayer player, net.minecraft.world.entity.EntityType<?> type) {
        for (ErrandLog.Active a : log(player).active()) {
            Errand e = ErrandManager.INSTANCE.all().get(a.id());
            if (e == null || !e.hunts(type) || a.progress() >= e.count()) continue;
            setLog(player, log(player).advance(a.id(), e.count()));
            int n = a.progress() + 1;
            player.displayClientMessage(Component.translatable(n >= e.count() ? "message.arcanum.errand.done" : "message.arcanum.errand.progress",
                    Component.translatable(Errand.key(a.id())), n, e.count()), true);
        }
    }
}
