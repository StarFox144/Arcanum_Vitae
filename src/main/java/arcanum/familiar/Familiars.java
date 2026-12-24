package arcanum.familiar;

import arcanum.ArcanumMod;
import arcanum.boss.ArenaBoss;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.familiar.logic.BondMath;
import arcanum.golem.GolemEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Общие правила фамильяров (п. 4.121): приручение угощением из рук крадущегося, приказы, приём по клавише, опыт,
 * переход за хозяином между мирами, гибель — возвращение в потускневший кулон. Свои друг друга не ранят.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Familiars {
    private Familiars() {}

    /** Открыть карточку зверя; ставит клиент (ClientSetup). */
    public static Consumer<Familiar> openCard = f -> {};

    public static final double LURE_RANGE = 12, CALL_RANGE = 24, ARENA_RANGE = 48;

    // ---------- клик ----------

    /** Чем седлают: скакуна — обычным седлом, ската — упряжью. */
    @Nullable
    public static Item saddleItem(FamiliarKind k) {
        return switch (k) {
            case FROST_STAG -> Items.SADDLE;
            case VOID_RAY -> Reg.RAY_HARNESS.get();
            default -> null;
        };
    }

    /** Клик по зверю: угощение, седло, карточка, приказ, посадка верхом. null — решает сам зверь. */
    @Nullable
    public static InteractionResult interact(Familiar f, Player p, InteractionHand hand) {
        Mob mob = f.beast();
        Bond b = f.bond();
        FamiliarKind k = f.familiarKind();
        ItemStack s = p.getItemInHand(hand);
        boolean client = mob.level().isClientSide;
        if (s.is(Reg.BOND_CHARM.get())) return InteractionResult.PASS; // дальше — сам кулон
        if (!b.tamed()) {
            if (!p.isShiftKeyDown() || !s.is(k.treats) || mob.isBaby()) return null;
            if (!client) {
                s.consume(1, p);
                feedWild(f, p);
            }
            return InteractionResult.sidedSuccess(client);
        }
        if (!b.ownedBy(p)) return InteractionResult.PASS;
        if (s.is(k.treats)) {
            if (client) return InteractionResult.SUCCESS;
            boolean hungry = mob.getHealth() < mob.getMaxHealth(), time = b.feedTime();
            if (!hungry && !time) return null; // сыт: олень может завести пару
            s.consume(1, p);
            feed(f, time);
            return InteractionResult.CONSUME;
        }
        Item saddle = saddleItem(k);
        if (saddle != null && !b.saddled() && s.is(saddle) && !mob.isBaby()) {
            if (!client) {
                s.consume(1, p);
                b.saddle(true);
                mob.playSound(SoundEvents.HORSE_SADDLE, 0.8f, 1.1f);
            }
            return InteractionResult.sidedSuccess(client);
        }
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (p.isShiftKeyDown()) {
            if (!s.isEmpty()) return InteractionResult.PASS;
            if (client) openCard.accept(f);
            return InteractionResult.sidedSuccess(client);
        }
        if (k.rideable && b.saddled()) {
            if (!client) mount(f, p);
            return InteractionResult.sidedSuccess(client);
        }
        if (!s.isEmpty()) return InteractionResult.PASS;
        if (!client) order(f, p, b.stays() ? Bond.Order.FOLLOW : Bond.Order.STAY);
        return InteractionResult.sidedSuccess(client);
    }

    /** Угостить дикого; возвращает, приручился ли. */
    public static boolean feedWild(Familiar f, Player p) {
        Mob mob = f.beast();
        int fed = f.bond().feedWild();
        mob.playSound(SoundEvents.GENERIC_EAT, 0.7f, 1.1f);
        boolean tamed = p.getAbilities().instabuild || BondMath.tamed(mob.getRandom().nextFloat(), fed, f.familiarKind().odds);
        if (mob instanceof arcanum.mob.MistHeron h && !h.giftedRecently() && !h.busy() && !h.isFlying()) h.bow(p); // за рыбу — поклон, как и прежде
        if (tamed) tame(f, p);
        else if (mob.level() instanceof ServerLevel level)
            level.sendParticles(Fx.mote(f.familiarKind().color, 0.5f), mob.getX(), mob.getY() + mob.getBbHeight() * 0.8, mob.getZ(), 8,
                    mob.getBbWidth() * 0.4, 0.2, mob.getBbWidth() * 0.4, 0.02);
        return tamed;
    }

    public static void tame(Familiar f, Player p) {
        Mob mob = f.beast();
        f.bond().adopt(p);
        mob.playSound(Reg.sfx("familiar.bond"), 1f, 1f);
        if (mob.level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.BLOOM, mob.position().add(0, 0.1, 0), f.familiarKind().color, 1.1f);
            hearts(level, mob, 9);
        }
        p.displayClientMessage(Component.translatable("message.arcanum.familiar.tamed", mob.getDisplayName()), true);
        arcanum.core.Milestones.award(p, "tame");
        arcanum.core.Milestones.step(p, "all_beasts", f.familiarKind().id);
    }

    private static void feed(Familiar f, boolean time) {
        Mob mob = f.beast();
        mob.heal(4 + f.bond().level());
        mob.playSound(SoundEvents.GENERIC_EAT, 0.7f, 1.1f);
        if (mob.level() instanceof ServerLevel level) hearts(level, mob, 4);
        if (time) gain(f, 5);
    }

    static void hearts(ServerLevel level, Mob mob, int n) {
        level.sendParticles(ParticleTypes.HEART, mob.getX(), mob.getY() + mob.getBbHeight() * 0.8 + 0.3, mob.getZ(), n,
                mob.getBbWidth() * 0.5, 0.25, mob.getBbWidth() * 0.5, 0.02);
    }

    /** Опыт; новый уровень — со звоном, искрами и сообщением хозяину. */
    public static void gain(Familiar f, int xp) {
        Mob mob = f.beast();
        if (!f.bond().gain(xp) || !(mob.level() instanceof ServerLevel level)) return;
        mob.playSound(Reg.sfx("familiar.level"), 1f, 1f);
        Fx.send(level, Fx.Kind.UNLOCK, mob.position().add(0, mob.getBbHeight() * 0.5, 0), f.familiarKind().color, 0.8f);
        if (f.getOwner() instanceof Player p) {
            int l = f.bond().level();
            p.displayClientMessage(Component.translatable("message.arcanum.familiar.level", mob.getDisplayName(), l), true);
        }
    }

    // ---------- приказы ----------

    public static void order(Familiar f, Player p, Bond.Order o) {
        f.bond().order(o);
        f.beast().playSound(Reg.sfx("familiar.order"), 0.6f, o == Bond.Order.FOLLOW ? 1.15f : o == Bond.Order.STAY ? 0.95f : 1.05f);
        p.displayClientMessage(Component.translatable("message.arcanum.familiar.order." + o.id(), f.beast().getDisplayName()), true);
    }

    /** Приказ из карточки: 0–2 — приказы, 3 — отпустить на волю, 4 — снять седло. Клиенту не верим: свой ли и рядом ли. */
    public static void onCard(ServerPlayer p, int entity, int action) {
        if (!(p.serverLevel().getEntity(entity) instanceof Familiar f) || !f.bond().ownedBy(p) || p.distanceToSqr(f.beast()) > 24 * 24) return;
        if (action >= 0 && action < Bond.Order.values().length) order(f, p, Bond.Order.of(action));
        else if (action == 3) {
            dropSaddle(f);
            p.displayClientMessage(Component.translatable("message.arcanum.familiar.released", f.beast().getDisplayName()), true);
            f.beast().ejectPassengers();
            f.bond().release();
        } else if (action == 4) {
            f.beast().ejectPassengers();
            dropSaddle(f);
        }
    }

    private static void dropSaddle(Familiar f) {
        Item saddle = saddleItem(f.familiarKind());
        if (saddle == null || !f.bond().saddled()) return;
        f.bond().saddle(false);
        f.beast().spawnAtLocation(new ItemStack(saddle), 0.6f);
    }

    // ---------- верхом ----------

    /** Рядом живой босс арены: там верхом нельзя — бой задуман для пешего. */
    public static boolean arenaNear(Entity e) {
        return !e.level().getEntitiesOfClass(LivingEntity.class, e.getBoundingBox().inflate(ARENA_RANGE),
                b -> (b instanceof ArenaBoss || b instanceof arcanum.boss.ThresholdGuardian) && b.isAlive()).isEmpty();
    }

    public static boolean mount(Familiar f, Player p) {
        Mob mob = f.beast();
        if (mob.isVehicle() || !f.bond().saddled()) return false;
        if (arenaNear(mob)) {
            p.displayClientMessage(Component.translatable("message.arcanum.familiar.arena", mob.getDisplayName()), true);
            return false;
        }
        if (!f.bond().follows()) f.bond().order(Bond.Order.FOLLOW);
        mob.getNavigation().stop();
        mob.setTarget(null);
        p.setYRot(mob.getYRot());
        p.setXRot(mob.getXRot());
        return p.startRiding(mob);
    }

    // ---------- приём ----------

    public static int cooldown(Familiar f) {
        return Math.round(f.familiarKind().cooldown * (1 - 0.06f * (f.bond().level() - 1)));
    }

    /** Следующие за хозяином поблизости, ближние первыми. */
    public static List<Familiar> followers(ServerPlayer p, double range) {
        List<Familiar> out = new ArrayList<>();
        for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(range),
                m -> m.isAlive() && m instanceof Familiar f && f.bond().ownedBy(p) && f.bond().follows())) out.add((Familiar) m);
        out.sort(Comparator.comparingDouble(f -> f.beast().distanceToSqr(p)));
        return out;
    }

    /** Клавиша «приём»: верхом — рывок; иначе — первый готовый из следующих рядом: против цели сначала бойцы. */
    public static boolean ability(ServerPlayer p, int targetId) {
        if (p.isSpectator()) return false;
        if (p.getVehicle() instanceof Familiar f && f.bond().ownedBy(p)) return use(f, p, null);
        LivingEntity target = p.serverLevel().getEntity(targetId) instanceof LivingEntity t && t.isAlive() && t != p
                && t.distanceToSqr(p) < 40 * 40 && p.hasLineOfSight(t) && !allied(p, t) ? t : null;
        List<Familiar> all = followers(p, CALL_RANGE);
        if (all.isEmpty()) {
            p.displayClientMessage(Component.translatable("message.arcanum.familiar.none"), true);
            return false;
        }
        if (target != null) all.sort(Comparator.comparingInt(f -> f.familiarKind() == FamiliarKind.MOON_LYNX ? 0
                : f.familiarKind() == FamiliarKind.FROST_STAG ? 1 : 2));
        boolean waiting = false;
        for (Familiar f : all) {
            if (f.bond().cooldown() > 0) waiting = true;
            else if (use(f, p, target)) return true;
        }
        if (waiting) p.displayClientMessage(Component.translatable("message.arcanum.familiar.waiting"), true);
        return false;
    }

    private static boolean use(Familiar f, ServerPlayer p, @Nullable LivingEntity target) {
        if (f.bond().cooldown() > 0 || !f.familiarAbility(p, target)) return false;
        f.bond().startCooldown(cooldown(f));
        return true;
    }

    // ---------- каждый тик ----------

    /** Игрок, крадущийся с лакомством этого зверя в руке, — к нему дикий подойдёт сам. */
    @Nullable
    public static Player lurer(Familiar f) {
        Player best = null;
        double bd = LURE_RANGE * LURE_RANGE;
        for (Player p : f.beast().level().players()) {
            if (p.isSpectator() || !p.isShiftKeyDown() || !p.getMainHandItem().is(f.familiarKind().treats) && !p.getOffhandItem().is(f.familiarKind().treats)) continue;
            double d = p.distanceToSqr(f.beast());
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Из customServerAiStep зверя. */
    public static void serverTick(Familiar f) {
        Mob mob = f.beast();
        Bond b = f.bond();
        if (!b.tamed()) {
            if (mob.tickCount % 5 == 0 && !mob.isBaby() && lurer(f) != null) b.calm(40);
            return;
        }
        ServerPlayer owner = f.getOwner() instanceof ServerPlayer p ? p : null;
        if (mob.tickCount % 100 == 0 && mob.getHealth() < mob.getMaxHealth() && mob.tickCount - mob.getLastHurtByMobTimestamp() > 200) mob.heal(1);
        if (mob.isVehicle()) {
            b.rideStep();
            if (mob.tickCount % 20 == 0 && arenaNear(mob)) {
                if (owner != null) {
                    owner.displayClientMessage(Component.translatable("message.arcanum.familiar.arena", mob.getDisplayName()), true);
                    if (!mob.onGround()) owner.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 200), mob); // ссаженный в воздухе не разобьётся
                }
                mob.ejectPassengers();
            }
        }
        f.bondTick(owner);
    }

    /** Перенести отставшего к хозяину: наземного — на твёрдое место, летуна — в воздух у плеча. */
    public static boolean catchUp(Mob mob, LivingEntity owner, boolean flyer) {
        RandomSource r = mob.getRandom();
        for (int i = 0; i < 16; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = 2 + r.nextDouble() * 2;
            BlockPos at = BlockPos.containing(owner.getX() + Math.cos(a) * d, owner.getY() + (flyer ? 1 + r.nextInt(2) : r.nextInt(3) - 1), owner.getZ() + Math.sin(a) * d);
            if (!flyer && net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getPathTypeStatic(mob, at) != net.minecraft.world.level.pathfinder.PathType.WALKABLE) continue;
            Vec3 to = Vec3.atBottomCenterOf(at);
            if (!mob.level().noCollision(mob, mob.getBoundingBox().move(to.subtract(mob.position())))) continue;
            mob.moveTo(to.x, to.y, to.z, mob.getYRot(), mob.getXRot());
            mob.getNavigation().stop();
            mob.setDeltaMovement(Vec3.ZERO);
            return true;
        }
        return false;
    }

    // ---------- свои ----------

    /** Чей: игрок — свой собственный, приручённый — хозяина. */
    @Nullable
    private static UUID side(@Nullable Entity e) {
        return e instanceof Player p ? p.getUUID() : e instanceof Familiar f ? f.getOwnerUUID() : null;
    }

    /** Свои: хозяин и его звери. */
    public static boolean allied(@Nullable Entity a, @Nullable Entity b) {
        if (a == null || b == null || a == b || !(a instanceof Familiar) && !(b instanceof Familiar)) return false;
        UUID s = side(a);
        return s != null && s.equals(side(b));
    }

    @SubscribeEvent
    static void onHurt(LivingIncomingDamageEvent event) {
        if (allied(event.getSource().getEntity(), event.getEntity())) event.setCanceled(true);
    }

    /** Добыча и опыт с убитых фамильяром — как с убитых хозяином. */
    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        if (event.getSource().getEntity() instanceof Familiar f && f.isBonded() && f.getOwner() instanceof Player p) event.getEntity().setLastHurtByPlayer(p);
    }

    @SubscribeEvent
    static void onTarget(LivingChangeTargetEvent event) {
        LivingEntity t = event.getNewAboutToBeSetTarget();
        if (t == null) return;
        LivingEntity who = event.getEntity();
        boolean golem = who instanceof AbstractGolem || who instanceof GolemEntity;
        if (allied(who, t) || golem && t instanceof Familiar f && f.isBonded()) event.setCanceled(true);
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) return;
        if (event.getSource().getEntity() instanceof Familiar f && f.isBonded() && !(dead instanceof Player))
            gain(f, Math.max(1, Math.min(40, Math.round(dead.getMaxHealth() / 5f))));
        if (dead instanceof Familiar f && f.isBonded()) fade(level, f);
    }

    /** Погиб — вернулся потускневшим кулоном: хозяину в руки, а нет его — лежит на месте и не пропадает. */
    private static void fade(ServerLevel level, Familiar f) {
        Mob mob = f.beast();
        ItemStack charm = BondCharmItem.capture(f, true);
        Player owner = level.getServer().getPlayerList().getPlayer(f.getOwnerUUID());
        level.playSound(null, mob.blockPosition(), Reg.sfx("familiar.store"), SoundSource.NEUTRAL, 1f, 0.7f);
        Fx.send(level, Fx.Kind.UNLOCK, mob.position().add(0, mob.getBbHeight() * 0.5, 0), f.familiarKind().color, 0.6f);
        if (owner != null) {
            owner.displayClientMessage(Component.translatable("message.arcanum.familiar.faded", mob.getDisplayName()), false);
            if (owner.isAlive() && owner.getInventory().add(charm)) return;
        }
        Vec3 at = owner != null && owner.level() == level ? owner.position() : mob.position();
        ItemEntity drop = new ItemEntity(level, at.x, Math.max(at.y, level.getMinBuildHeight() + 1) + 0.4, at.z, charm);
        drop.setUnlimitedLifetime();
        drop.setInvulnerable(true);
        level.addFreshEntity(drop);
    }

    @SubscribeEvent
    static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof Familiar f && f.isBonded()) event.setCanceled(true);
    }

    @SubscribeEvent
    static void onXp(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof Familiar f && f.isBonded()) event.setCanceled(true);
    }

    // ---------- за хозяином в другой мир ----------

    private static final Map<UUID, List<Mob>> LEAVING = new HashMap<>(), ARRIVED = new HashMap<>();

    @SubscribeEvent
    static void onLeave(EntityTravelToDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        List<Mob> with = new ArrayList<>();
        for (Familiar f : followers(p, CALL_RANGE)) with.add(f.beast());
        if (with.isEmpty()) LEAVING.remove(p.getUUID());
        else LEAVING.put(p.getUUID(), with);
    }

    @SubscribeEvent
    static void onArrive(PlayerEvent.PlayerChangedDimensionEvent event) {
        List<Mob> with = LEAVING.remove(event.getEntity().getUUID());
        if (with != null) ARRIVED.put(event.getEntity().getUUID(), with);
    }

    /** На следующем тике после перехода: сам переход к этому времени закончен. */
    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (ARRIVED.isEmpty() || !(event.getEntity() instanceof ServerPlayer p)) return;
        List<Mob> with = ARRIVED.remove(p.getUUID());
        if (with != null) bring(p, with);
    }

    /** Перенести зверей к хозяину в его мир; возвращает, скольких. Публичный — для игровых тестов. */
    public static int bring(ServerPlayer p, List<Mob> with) {
        int n = 0;
        for (Mob m : with) {
            if (!m.isAlive() || m.isRemoved() || m.level() == p.level()) continue;
            m.stopRiding();
            m.ejectPassengers();
            Entity there = m.changeDimension(new DimensionTransition(p.serverLevel(), p.position(), Vec3.ZERO, p.getYRot(), 0f, DimensionTransition.DO_NOTHING));
            if (there instanceof Mob moved) {
                catchUp(moved, p, moved instanceof arcanum.mob.VoidRay || moved instanceof arcanum.mob.EtherMoth);
                n++;
            }
        }
        return n;
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LEAVING.remove(event.getEntity().getUUID());
        ARRIVED.remove(event.getEntity().getUUID());
    }
}
