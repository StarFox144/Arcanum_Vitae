package arcanum.angling;

import arcanum.angling.logic.FishMath;
import arcanum.angling.logic.FishMath.Fight;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * Поплавок Серебряной удочки (п. 4.146): плавает на воде и висит в пустоте Изнанки. Всё считает сервер, клиенту
 * приходят состояние, натяжение лески и сколько осталось вытянуть.
 */
public class StarHook extends Projectile {
    /** Летит; ждёт; рыба подплывает; клюёт; тянет; летит в руки; лежит на земле. */
    public static final int FLY = 0, FLOAT = 1, NEAR = 2, BITE = 3, FIGHT = 4, LAND = 5, STUCK = 6;
    public static final int NEAR_TICKS = 40, BITE_TICKS = 28, LAND_TICKS = 16;
    private static final double REACH = 36;
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.INT);
    /** Номер вида рыбы или −1. */
    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> TENSION = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PROGRESS = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.FLOAT);
    /** 0 — спокойна, 1 — сейчас рванёт, 2 — рвётся. */
    private static final EntityDataAccessor<Integer> TEMPER = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> VOID = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<ItemStack> PRIZE = SynchedEntityData.defineId(StarHook.class, EntityDataSerializers.ITEM_STACK);
    /** Чей поплавок в мире. Карт две: в одиночной игре игрок сервера и игрок клиента равны (сравниваются по номеру) и путали бы поплавки. */
    private static final Map<Player, StarHook> OUT = Collections.synchronizedMap(new WeakHashMap<>()), CLIENT_OUT = Collections.synchronizedMap(new WeakHashMap<>());

    private static Map<Player, StarHook> out(Player p) {
        return p.level().isClientSide ? CLIENT_OUT : OUT;
    }

    /** Круги, брызги и звуки — только у клиента. */
    public static Consumer<StarHook> onClient = h -> {};

    private final int luck, lure;
    private int wait;
    /** Высота, на которой поплавок висит в пустоте. */
    private double hover;
    @Nullable
    private Angling.Bite bite;
    @Nullable
    private Fight fight;
    @Nullable
    private Vec3 from;
    private boolean given;

    /** Сколько тактов поплавок в этом состоянии (у каждой стороны свой счёт). */
    public int age;
    /** Клиент: сколько тактов длится рывок; 0 — рыба спокойна. */
    public int wild;
    private int seen = -1;
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;

    public StarHook(EntityType<? extends StarHook> type, Level level) {
        super(type, level);
        noCulling = true;
        luck = lure = 0;
    }

    public StarHook(Player p, Level level, int luck, int lure) {
        super(Reg.STAR_HOOK.get(), level);
        noCulling = true;
        this.luck = Math.max(0, luck);
        this.lure = Math.max(0, lure);
        setOwner(p);
        Vec3 look = p.getLookAngle(), side = Vec3.directionFromRotation(0, p.getYRot() + 90).scale(0.3);
        Vec3 at = p.getEyePosition().add(look.scale(0.4)).add(side.x, -0.1, side.z);
        moveTo(at.x, at.y, at.z, p.getYRot(), p.getXRot());
        setDeltaMovement(look.scale(1.15).add(0, 0.12, 0).add(p.getDeltaMovement().multiply(0.5, 0, 0.5)));
        out(p).put(p, this);
    }

    /** Заброшенный поплавок игрока или null. */
    @Nullable
    public static StarHook of(Player p) {
        StarHook h = out(p).get(p);
        return h == null || h.isRemoved() || h.level() != p.level() ? null : h;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(STATE, FLY);
        b.define(KIND, -1);
        b.define(TENSION, 0f);
        b.define(PROGRESS, 0f);
        b.define(TEMPER, 0);
        b.define(VOID, false);
        b.define(PRIZE, ItemStack.EMPTY);
    }

    public int state() {
        return entityData.get(STATE);
    }

    @Nullable
    public Fish fish() {
        int k = entityData.get(KIND);
        return k < 0 ? null : Fish.values()[k];
    }

    public float tension() {
        return entityData.get(TENSION);
    }

    public float progress() {
        return entityData.get(PROGRESS);
    }

    public int temper() {
        return entityData.get(TEMPER);
    }

    public boolean overVoid() {
        return entityData.get(VOID);
    }

    /** Что летит в руки. */
    public ItemStack prize() {
        return entityData.get(PRIZE);
    }

    @Nullable
    public Player angler() {
        return getOwner() instanceof Player p ? p : null;
    }

    private void state(int s) {
        entityData.set(STATE, s);
        age = 0;
        seen = s;
    }

    // ---------- такт ----------

    @Override
    public void tick() {
        super.tick();
        Player p = angler();
        if (p == null) {
            if (!level().isClientSide) discard();
            return;
        }
        if (seen != state()) {
            seen = state();
            age = 0;
        } else age++;
        if (level().isClientSide) {
            out(p).put(p, this);
            if (lerpSteps > 0) lerpPositionAndRotationStep(lerpSteps--, lerpX, lerpY, lerpZ, getYRot(), getXRot());
            wild = state() == FIGHT && temper() == 2 ? wild + 1 : 0;
            onClient.accept(this);
            return;
        }
        if (!p.isAlive() || p.isRemoved() || p.level() != level() || SilverRod.held(p).isEmpty() || distanceToSqr(p) > REACH * REACH) {
            discard();
            return;
        }
        switch (state()) {
            case FLY -> fly(p);
            case FLOAT -> {
                if (!hold()) return;
                if (--wait <= 0) state(NEAR);
            }
            case NEAR -> {
                if (!hold()) return;
                if (age >= NEAR_TICKS) {
                    bite = Angling.bite((ServerLevel) level(), this, SilverRod.held(p), luck + p.getLuck());
                    state(BITE);
                    sound("rod.bite", 0.8f);
                }
            }
            case BITE -> {
                if (!hold()) return;
                if (age >= BITE_TICKS) {
                    bite = null;
                    patience();
                    state(FLOAT);
                }
            }
            case FIGHT -> struggle(p);
            case LAND -> {
                if (age >= LAND_TICKS) {
                    deliver();
                    discard();
                }
            }
            case STUCK -> {
                if (!onGround() || inWater()) state(FLY);
                else if (age > 1200) discard();
            }
            default -> {}
        }
    }

    private boolean inWater() {
        return level().getFluidState(blockPosition()).is(FluidTags.WATER);
    }

    private void fly(Player p) {
        move(MoverType.SELF, getDeltaMovement());
        if (inWater()) {
            settle(false);
            return;
        }
        if (getDeltaMovement().y < 0 && getY() < p.getY() - 2.2 && Underside.is(level()) && Angling.overVoid(level(), blockPosition())) {
            hover = getY() - 0.4;
            settle(true);
            return;
        }
        if (onGround()) {
            setDeltaMovement(Vec3.ZERO);
            state(STUCK);
            return;
        }
        Vec3 v = getDeltaMovement().scale(0.94);
        setDeltaMovement(horizontalCollision ? v.multiply(0.1, 1, 0.1).add(0, -0.03, 0) : v.add(0, -0.03, 0));
    }

    private void settle(boolean over) {
        entityData.set(VOID, over);
        setDeltaMovement(getDeltaMovement().multiply(0.3, 0.25, 0.3));
        patience();
        state(FLOAT);
        if (!over) playSound(net.minecraft.sounds.SoundEvents.FISHING_BOBBER_SPLASH, 0.25f, 1f + random.nextFloat() * 0.3f);
    }

    private void patience() {
        wait = FishMath.patience(lure, !overVoid() && level().isRainingAt(blockPosition().above()), new java.util.Random(random.nextLong()));
    }

    /** Высота, на которой поплавку спокойно: гладь воды или место в пустоте; NaN — держаться не за что. */
    private double rest() {
        if (overVoid()) return hover;
        BlockPos pos = blockPosition();
        for (int dy = 1; dy >= -1; dy--) {
            BlockPos at = pos.above(dy);
            FluidState f = level().getFluidState(at);
            if (f.is(FluidTags.WATER)) return at.getY() + f.getHeight(level(), at) - 0.12;
        }
        return Double.NaN;
    }

    /** Покачаться на месте; false — вода из-под поплавка ушла. */
    private boolean hold() {
        double rest = rest();
        if (Double.isNaN(rest)) {
            state(FLY);
            return false;
        }
        if (state() == BITE) rest -= 0.28 + 0.12 * Math.sin(age * 1.1);
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.x * 0.86, v.y * 0.6 + (rest - getY()) * 0.18, v.z * 0.86);
        move(MoverType.SELF, getDeltaMovement());
        return true;
    }

    // ---------- вываживание ----------

    /** Подсечка: вовремя — рыба на крючке. */
    public void strike() {
        if (state() != BITE || bite == null) return;
        fight = new Fight(bite.power(), new java.util.Random(random.nextLong()));
        from = position();
        entityData.set(KIND, bite.fish() == null ? -1 : bite.fish().ordinal());
        entityData.set(TENSION, fight.tension);
        entityData.set(PROGRESS, fight.progress);
        state(FIGHT);
        sound("rod.hook", 0.7f);
    }

    private void struggle(Player p) {
        if (fight == null || bite == null || from == null) {
            discard();
            return;
        }
        boolean was = fight.bursting(), reel = SilverRod.reeling(p);
        int end = fight.tick(reel);
        entityData.set(TENSION, fight.tension);
        entityData.set(PROGRESS, Mth.clamp(fight.progress, 0, 1));
        entityData.set(TEMPER, fight.bursting() ? 2 : fight.warning() ? 1 : 0);
        if (!was && fight.bursting()) sound("rod.burst", 0.5f + 0.4f * fight.power);
        if (reel && age % 6 == 0) level().playSound(null, p.getX(), p.getY(), p.getZ(), Reg.sfx("rod.reel"), SoundSource.PLAYERS, 0.35f, 0.85f + 0.4f * fight.tension);
        if (end == 1) {
            land(p);
            return;
        }
        if (end < 0) {
            boolean snap = end == -2;
            p.displayClientMessage(Component.translatable("message.arcanum.angling." + (snap ? "snapped" : "slipped")), true);
            if (snap) {
                sound("rod.snap", 0.8f);
                wear(p, 3);
            }
            p.stopUsingItem();
            p.getCooldowns().addCooldown(SilverRod.held(p).getItem(), 16);
            discard();
            return;
        }
        swim(p);
    }

    /** Рыба ходит у конца лески: чем больше вытянуто, тем ближе к берегу; на рывке уходит вглубь. */
    private void swim(Player p) {
        double rest = rest();
        if (Double.isNaN(rest) || fight == null || from == null) rest = getY();
        Vec3 shore = new Vec3(p.getX(), rest, p.getZ());
        Vec3 away = new Vec3(from.x - shore.x, 0, from.z - shore.z);
        double len = Math.max(1, away.length());
        Vec3 dir = away.scale(1 / len), side = new Vec3(-dir.z, 0, dir.x);
        double pull = Mth.clamp((fight.progress - 0.3) / 0.7, -0.3, 1);
        double at = Math.max(Math.min(2.4, len), len * (1 - 0.72 * pull) + (fight.bursting() ? 1.6 * fight.power : 0));
        Vec3 want = shore.add(dir.scale(at)).add(side.scale(Math.sin(age * (0.07 + 0.06 * fight.power)) * (0.5 + 1.5 * fight.power)));
        double depth = fight.bursting() ? 0.3 : 0.1;
        Vec3 v = new Vec3((want.x - getX()) * 0.16, (rest - depth - getY()) * 0.3, (want.z - getZ()) * 0.16);
        double flat = v.horizontalDistance();
        if (flat > 0.42) v = v.multiply(0.42 / flat, 1, 0.42 / flat);
        if (!overVoid() && !level().getFluidState(BlockPos.containing(getX() + v.x * 2, rest - 0.1, getZ() + v.z * 2)).is(FluidTags.WATER)) v = new Vec3(0, v.y, 0);
        setDeltaMovement(v);
        move(MoverType.SELF, v);
    }

    private void land(Player p) {
        entityData.set(PRIZE, bite.stack());
        entityData.set(TEMPER, 0);
        setDeltaMovement(Vec3.ZERO);
        p.stopUsingItem();
        p.getCooldowns().addCooldown(SilverRod.held(p).getItem(), LAND_TICKS + 6);
        state(LAND);
        sound("rod.land", 0.9f);
    }

    /** Отдать улов — один раз, даже если поплавок исчез раньше срока. */
    private void deliver() {
        Player p = angler();
        if (given || p == null || bite == null) return;
        given = true;
        ItemStack s = bite.stack();
        boolean food = s.is(ItemTags.FISHES);
        if (bite.fish() != null) Angling.landed(p, bite.fish(), bite.size(), overVoid());
        if (!p.getInventory().add(s)) p.drop(s, false);
        level().addFreshEntity(new ExperienceOrb(level(), p.getX(), p.getY() + 0.5, p.getZ(), random.nextInt(6) + 1 + (bite.fish() == null ? 0 : Math.round(bite.fish().power * 6))));
        if (food) p.awardStat(Stats.FISH_CAUGHT, 1);
        wear(p, 1);
    }

    private void wear(Player p, int by) {
        ItemStack rod = SilverRod.held(p);
        if (!rod.isEmpty()) rod.hurtAndBreak(by, p, LivingEntity.getSlotForHand(rod == p.getMainHandItem() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND));
    }

    /** Смотать пустую леску. */
    public void retrieve() {
        Player p = angler();
        if (p != null) level().playSound(null, p.getX(), p.getY(), p.getZ(), Reg.sfx("rod.reel"), SoundSource.PLAYERS, 0.5f, 1.15f);
        discard();
    }

    private void sound(String name, float volume) {
        level().playSound(null, getX(), getY(), getZ(), Reg.sfx(name), SoundSource.NEUTRAL, volume, 0.95f + random.nextFloat() * 0.1f);
    }

    // ---------- сущность ----------

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (!level().isClientSide && state() == LAND) deliver();
        Player p = angler();
        if (p != null) out(p).remove(p, this);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpSteps = 3;
    }

    @Override
    public void lerpMotion(double x, double y, double z) {}

    @Override
    protected boolean canHitEntity(Entity e) {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double d) {
        return d < 64 * 64;
    }

    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.NONE;
    }

    @Override
    public boolean canUsePortal(boolean riders) {
        return false;
    }

    // ---------- для тестов и сцены ----------

    /** Клюнет сейчас же и именно это. */
    public void force(Angling.Bite b) {
        bite = b;
        state(BITE);
    }

    @Nullable
    public Fight fight() {
        return fight;
    }
}
