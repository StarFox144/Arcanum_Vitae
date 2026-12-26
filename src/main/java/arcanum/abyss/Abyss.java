package arcanum.abyss;

import arcanum.ArcanumMod;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.abyss.logic.AbyssMath.Curse;
import arcanum.core.Reg;
import arcanum.underside.Labyrinths;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Бездонный лабиринт (п. 4.145): измерение, в котором каждому спуску отведено своё место. Здесь — вход и выход, правила места
 * (стены не ломать, вещи погибшего ждут у колодца) и действие даров и проклятий; ход этажей — в {@link Descent}.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Abyss {
    private Abyss() {}

    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, ArcanumMod.rl("abyss"));
    public static final int FLOOR_Y = 64, SLOT = 1024;

    private static final List<Descent> LIVE = new ArrayList<>();

    public static boolean is(Level level) {
        return level.dimension() == LEVEL;
    }

    static List<Descent> live() {
        return LIVE;
    }

    static BlockPos base(int slot) {
        return new BlockPos(slot * SLOT, FLOOR_Y, 0);
    }

    /** Игровые тесты гоняют спуск в обычном мире: измерений из данных там нет. */
    static boolean testing(Level level) {
        return !is(level);
    }

    @Nullable
    public static Descent of(@Nullable Entity e) {
        if (e == null || LIVE.isEmpty()) return null;
        for (Descent d : LIVE) if (!d.over && d.holds(e)) return d;
        return null;
    }

    /** Спуск, начатый в этом колодце. */
    @Nullable
    public static Descent from(GlobalPos well) {
        for (Descent d : LIVE) if (!d.over && d.well.equals(well)) return d;
        return null;
    }

    /** Идёт ли спуск, начатый в колодце на этом месте, — для тестов. */
    public static boolean live(BlockPos well) {
        return LIVE.stream().anyMatch(d -> !d.over && d.well.pos().equals(well));
    }

    static void dirty(ServerLevel level) {
        if (is(level)) AbyssData.get(level.getServer()).setDirty();
    }

    // ---------- вход и выход ----------

    /** Начать спуск из колодца; место — первое свободное. {@code null} — измерения нет. */
    @Nullable
    public static Descent open(MinecraftServer server, GlobalPos well, int floor, long seed) {
        ServerLevel level = server.getLevel(LEVEL);
        if (level == null) return null;
        int slot = 0;
        for (boolean busy = true; busy; ) {
            busy = false;
            for (Descent d : LIVE) if (d.level == level && d.slot == slot) busy = true;
            if (busy) slot++;
        }
        Descent d = new Descent(level, slot, base(slot), well, seed, floor);
        LIVE.add(d);
        dirty(level);
        return d;
    }

    /** Спуск в любом уровне и месте — для игровых тестов и отладочной сцены. */
    public static Descent openAt(ServerLevel level, BlockPos base, GlobalPos well, int floor, long seed) {
        Descent d = new Descent(level, -1, base, well, seed, floor);
        LIVE.add(d);
        return d;
    }

    /** Забыть все спуски: игровой тест, упавший на полпути, не должен мешать следующему. */
    public static void reset() {
        List.copyOf(LIVE).forEach(Abyss::drop);
    }

    public static void drop(Descent d) {
        d.close();
        LIVE.remove(d);
    }

    /** Упасть в колодец: на нынешний этаж спуска. */
    public static void enter(ServerPlayer p, Descent d) {
        p.setData(Reg.ABYSS_RETURN.get(), d.well);
        Vec3 v = d.stage().landing();
        p.fallDistance = 0;
        p.stopRiding();
        p.changeDimension(new DimensionTransition(d.level, v, new Vec3(0, -0.1, 0), p.getYRot(), 20, DimensionTransition.DO_NOTHING));
        d.welcome(p);
        arcanum.research.ResearchLogic.grant(p, RESEARCH);
    }

    public static final net.minecraft.resources.ResourceLocation RESEARCH = ArcanumMod.rl("underside/abyss");

    /** Домой, к колодцу (или к точке возрождения, если его больше нет). */
    public static void leave(ServerPlayer p) {
        Descent.strip(p);
        Descent d = of(p);
        if (d != null) d.forget(p);
        ServerLevel level = p.server.overworld();
        BlockPos at = level.getSharedSpawnPos();
        if (p.hasData(Reg.ABYSS_RETURN.get())) {
            GlobalPos back = p.getData(Reg.ABYSS_RETURN.get());
            ServerLevel l = p.server.getLevel(back.dimension());
            if (l != null) {
                level = l;
                at = back.pos();
            }
        }
        Vec3 v;
        if (level.getBlockEntity(at) instanceof AbyssWellBlockEntity be) {
            be.sate(p);
            v = Vec3.atBottomCenterOf(at).add(0, AbyssWellBlock.HEIGHT / 16.0, 0);
        } else v = Vec3.atBottomCenterOf(level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at));
        p.fallDistance = 0;
        p.changeDimension(new DimensionTransition(level, v, Vec3.ZERO, p.getYRot(), 0, DimensionTransition.DO_NOTHING));
        AbyssFx.send(level, AbyssFx.HOME, v, Vec3.ZERO, 1);
        level.playSound(null, v.x, v.y, v.z, Reg.sfx("abyss.home"), SoundSource.PLAYERS, 1f, 1f);
    }

    // ---------- время ----------

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (LIVE.isEmpty()) return;
        for (Descent d : List.copyOf(LIVE)) if (!d.over) d.tick();
        LIVE.removeIf(d -> d.over);
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        LIVE.clear();
        ServerLevel level = event.getServer().getLevel(LEVEL);
        if (level == null) return;
        AbyssData data = AbyssData.get(event.getServer());
        for (var t : data.stored) {
            Descent d = Descent.load(level, t);
            if (d != null) LIVE.add(d);
        }
        data.stored.clear();
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        LIVE.clear();
    }

    /** Кто оказался в Бездне без спуска (сервер перезапустили, спуск закрылся) — того возвращает домой. */
    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !is(p.level()) || p.tickCount % 20 != 0 || p.isCreative() || p.isSpectator() || !p.isAlive()) return;
        if (of(p) == null) leave(p);
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Descent d = of(event.getEntity());
        if (d != null && event.getEntity().isAlive()) d.asleep.add(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getFrom() == LEVEL && event.getEntity() instanceof ServerPlayer p) Descent.strip(p);
    }

    // ---------- правила места ----------

    /** Ставить и ломать можно лишь то, что ломается с одного удара: факелы, свечи, цветы. */
    private static boolean guarded(Level level, BlockPos pos, BlockState state, @Nullable Entity who) {
        if (who instanceof Player p && p.isCreative() && !testing(level)) return false;
        if (!is(level) && !inside(level, pos)) return false;
        return state.getDestroySpeed(level, pos) != 0;
    }

    private static boolean inside(Level level, BlockPos pos) {
        for (Descent d : LIVE) if (d.level == level && (d.now.bounds().contains(Vec3.atCenterOf(pos)) || d.next != null && d.next.bounds().contains(Vec3.atCenterOf(pos)))) return true;
        return false;
    }

    @SubscribeEvent
    static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof Level level) || !guarded(level, event.getPos(), event.getState(), event.getPlayer())) return;
        event.setCanceled(true);
        event.getPlayer().displayClientMessage(Component.translatable("message.arcanum.abyss.unyielding"), true);
    }

    @SubscribeEvent
    static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof Player p) || !(event.getLevel() instanceof Level level) || !guarded(level, event.getPos(), event.getPlacedBlock(), p)) return;
        event.setCanceled(true);
        p.displayClientMessage(Component.translatable("message.arcanum.abyss.unyielding"), true);
    }

    @SubscribeEvent
    static void onExplode(ExplosionEvent.Detonate event) {
        if (LIVE.isEmpty()) return;
        event.getAffectedBlocks().removeIf(p -> is(event.getLevel()) || inside(event.getLevel(), p));
    }

    @SubscribeEvent
    static void onChorus(EntityTeleportEvent.ChorusFruit event) {
        if (of(event.getEntityLiving()) != null) event.setCanceled(true);
    }

    @SubscribeEvent
    static void onPearl(EntityTeleportEvent.EnderPearl event) {
        if (of(event.getPlayer()) instanceof Descent d && d.fighting()) event.setCanceled(true);
    }

    private static final String MARK = "ArcanumAbyssFloor";

    /** Прежние жильцы не возвращаются с диска: бой у печати начинается заново. Вещи — только на свой этаж того же спуска. */
    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!(event.getLevel() instanceof ServerLevel level) || !is(level) || e instanceof Player || Stage.pet(e)) return;
        Descent d = of(e);
        Stage s = d == null ? null : d.stageAt(e.position());
        if (!event.loadedFromDisk()) {
            if (s != null) e.getPersistentData().putLong(MARK, s.mark());
        } else if (e instanceof Enemy || e.getTags().contains(AbyssFoes.TAG) || s == null || e.getPersistentData().getLong(MARK) != s.mark()) event.setCanceled(true);
    }

    /** Смерть в Бездне: вещи ждут в Сундуке потерь у колодца. */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(of(p) instanceof Descent d) || event.getDrops().isEmpty()) return;
        if (p.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        ServerLevel home = p.server.getLevel(d.well.dimension());
        if (home != null && store(home, d.well.pos(), p, event.getDrops())) {
            p.sendSystemMessage(Component.translatable("message.arcanum.loss_chest_stored", d.well.pos().getX(), d.well.pos().getY(), d.well.pos().getZ()));
        }
    }

    /** Сложить у колодца; что не поместилось — рассыпать там же. */
    private static boolean store(ServerLevel home, BlockPos well, ServerPlayer p, Collection<ItemEntity> drops) {
        home.getChunk(well);
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemEntity e : drops) stacks.add(e.getItem());
        for (ItemStack s : Labyrinths.storeLoss(home, well, p.getUUID(), stacks)) {
            ItemEntity e = new ItemEntity(home, well.getX() + 0.5, well.getY() + 1.2, well.getZ() + 0.5, s);
            e.setUnlimitedLifetime();
            home.addFreshEntity(e);
        }
        drops.clear();
        return true;
    }

    // ---------- дары и проклятия ----------

    /** Цена печати посоха. */
    public static float costFactor(Player p) {
        return of(p) instanceof Descent d ? AbyssMath.etherCost(d.boon(Boon.THRIFT), d.has(Curse.DROUGHT)) : 1;
    }

    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (LIVE.isEmpty() || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        LivingEntity target = event.getEntity();
        if (target instanceof ServerPlayer p) {
            if (of(p) instanceof Descent d) event.setAmount(event.getAmount() * AbyssMath.taken(d.boon(Boon.SKIN), d.has(Curse.FRAGILE)));
        } else if (event.getSource().getEntity() instanceof ServerPlayer p && of(p) instanceof Descent d) event.setAmount(event.getAmount() * AbyssMath.dealt(d.boon(Boon.MIGHT)));
    }

    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        if (LIVE.isEmpty() || event.getEntity() instanceof Player || !(event.getSource().getEntity() instanceof ServerPlayer p)) return;
        if (of(p) instanceof Descent d && d.boon(Boon.THIRST) > 0) p.heal(Math.min(4, event.getNewDamage() * 0.06f * d.boon(Boon.THIRST)));
    }
}
