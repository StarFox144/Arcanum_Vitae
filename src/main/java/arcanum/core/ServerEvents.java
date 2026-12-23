package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.aura.AuraBiomes;
import arcanum.aura.ChunkAura;
import arcanum.aura.logic.CorruptionMath;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import arcanum.essence.Compositions;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchManager;
import arcanum.research.Scanning;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Серверные события: загрузка данных, синхронизация, учёт крафтов. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class ServerEvents {

    /** Шаг ветра (8.3): падение сразу после рывка не ранит. */
    @SubscribeEvent
    static void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player p && arcanum.staff.AdvancedSigils.windGrace(p)) {
            event.setDamageMultiplier(0f);
        }
    }

    /** Оберег (8.3): снаряд, долетевший до игрока под щитом, гаснет. */
    @SubscribeEvent
    static void onProjectile(net.neoforged.neoforge.event.entity.ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof net.minecraft.world.entity.player.Player p) || !arcanum.staff.AdvancedSigils.warded(p)) return;
        if (event.getProjectile().getOwner() == p) return;
        event.setCanceled(true);
        var proj = event.getProjectile();
        if (proj.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), proj.getX(), proj.getY(), proj.getZ(), 6, 0.1, 0.1, 0.1, 0.05);
            level.playSound(null, proj.blockPosition(), net.minecraft.sounds.SoundEvents.SHIELD_BLOCK, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.4f);
        }
        proj.discard();
    }
    private ServerEvents() {}

    @SubscribeEvent
    static void onReloadListeners(AddReloadListenerEvent event) {
        event.addListener(Compositions.INSTANCE);
        event.addListener(ResearchManager.INSTANCE);
        event.addListener(AuraBiomes.INSTANCE);
        event.addListener(arcanum.tower.errand.ErrandManager.INSTANCE);
    }

    @SubscribeEvent
    static void onCommands(RegisterCommandsEvent event) {
        Commands.register(event.getDispatcher());
    }

    /** Вход игрока и /reload: отправляем таблицу составов и записи журнала. */
    @SubscribeEvent
    static void onDatapackSync(OnDatapackSyncEvent event) {
        event.getRelevantPlayers().forEach(Net::syncData);
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Scanning.grantPrimals(player);
            Net.syncKnowledge(player);
            arcanum.content.GuideBookItem.giveOnce(player);
        }
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) Net.syncKnowledge(player);
    }

    @SubscribeEvent
    static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) Net.syncKnowledge(player);
    }

    /** Запоминаем созданные предметы для требований типа craft. */
    @SubscribeEvent
    static void onCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !event.getCrafting().isEmpty()) {
            markCrafted(player, BuiltInRegistries.ITEM.getKey(event.getCrafting().getItem()));
        }
    }

    public static void markCrafted(ServerPlayer player, ResourceLocation item) {
        PlayerKnowledge k = PlayerKnowledge.of(player);
        if (k.crafted.add(item)) {
            // «Первые крафты» дают Наблюдение (раздел 4.3) — только за предметы мода.
            if (item.getNamespace().equals(ArcanumMod.ID)) k.addPoints(Scanning.BASICS, PlayerKnowledge.OBSERVATION, 1);
            Net.syncKnowledge(player);
        }
    }

    /**
     * Раз в секунду отправляем ауру текущего чанка игрокам с Моноклем (для HUD).
     * Вода в чанке со стадией «Порча» мутная: купание даёт Тошноту (раздел 13.2).
     */
    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        // Помутнение (раздел 14): раз в секунду — убывание временного и проверка события.
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0 && !player.isSpectator()) {
            arcanum.warp.Warp.tickSecond(player);
        }
        // Наложенные свойства (11.5): починка от эфира ауры.
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % arcanum.infusion.Infusion.REPAIR_TICKS == 0) {
            arcanum.infusion.Infusions.repairTick(player);
        }
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 40 == 0 && player.isInWater()) {
            ChunkAura aura = ChunkAura.get(player.level(), player.blockPosition());
            if (CorruptionMath.stage(aura.corruption(), aura.capacity()).atLeast(CorruptionMath.Stage.ROT)) {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 140, 0, false, true));
            }
        }
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0 && Scanning.hasMonocle(player)) {
            ChunkAura aura = ChunkAura.get(player.level(), player.blockPosition());
            // В HUD — эффективная база (с бонусом узла): именно к ней стремится эфир.
            Net.send(player, new Net.AuraInfo(aura.ether(), aura.capacity(), aura.corruption()));
        }
    }
}
