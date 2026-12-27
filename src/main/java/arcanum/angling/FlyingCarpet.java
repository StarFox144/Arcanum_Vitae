package arcanum.angling;

import arcanum.ArcanumMod;
import arcanum.abyss.Abyss;
import arcanum.angling.logic.CarpetMath;
import arcanum.aura.ChunkAura;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.familiar.Familiars;
import arcanum.underside.Underside;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Ковёр-самолёт (п. 4.146): несёт двоих, летит туда, куда смотрит первый. Пьёт эфир чанков, над которыми пролетает;
 * над истощённой землёй теряет высоту. Без седока мягко опускается и лежит, пока его не свернут.
 */
public class FlyingCarpet extends VehicleEntity {
    private static final EntityDataAccessor<Integer> COLOR = SynchedEntityData.defineId(FlyingCarpet.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> HUNGRY = SynchedEntityData.defineId(FlyingCarpet.class, EntityDataSerializers.BOOLEAN);
    /** Звук ветра и искры — только у клиента. */
    public static Consumer<FlyingCarpet> onClient = c -> {};
    private static final double FAR = 1000;
    private static final float LOOK_BACK = 105;

    /** Для картинки: ход 0…1, крен в градусах, сколько ткань уже развёрнута. */
    public float pace, paceO, bank, bankO, unrolled, unrolledO;
    /** Клиент: 1 — лежит на земле без седока, кисти разметались по полу. */
    public float rest, restO;
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ, lerpYaw, lerpPitch;
    /** Сервер: где был в прошлый раз (absMoveTo стирает xo) и сколько пролетел с тех пор, как на него сели. */
    @Nullable
    private Vec3 was;
    private double flown;

    public FlyingCarpet(EntityType<? extends FlyingCarpet> type, Level level) {
        super(type, level);
        setNoGravity(true); // иначе сервер выгонит седока за «полёт»
        blocksBuilding = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(COLOR, DyeColor.BLUE.getId());
        b.define(HUNGRY, false);
    }

    public DyeColor color() {
        return DyeColor.byId(entityData.get(COLOR));
    }

    public void color(DyeColor c) {
        entityData.set(COLOR, c.getId());
    }

    public boolean hungry() {
        return entityData.get(HUNGRY);
    }

    // ---------- седоки ----------

    @Override
    public InteractionResult interact(Player p, InteractionHand hand) {
        ItemStack held = p.getItemInHand(hand);
        if (held.getItem() instanceof DyeItem dye && dye.getDyeColor() != color()) {
            if (!level().isClientSide) {
                color(dye.getDyeColor());
                held.consume(1, p);
                playSound(SoundEvents.DYE_USE, 1f, 1f);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (p.isSecondaryUseActive()) {
            if (isVehicle()) return InteractionResult.PASS;
            if (!level().isClientSide) roll(p);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (Familiars.arenaNear(this)) {
            p.displayClientMessage(Component.translatable("message.arcanum.carpet.arena"), true);
            return InteractionResult.CONSUME;
        }
        return p.startRiding(this) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    /** Свернуть и отдать игроку. */
    public void roll(@Nullable Player p) {
        if (level().isClientSide || isRemoved()) return;
        ItemStack s = stack();
        level().playSound(null, getX(), getY(), getZ(), Reg.sfx("carpet.roll"), getSoundSource(), 0.8f, 1f);
        ejectPassengers();
        discard();
        if (p == null || !p.getInventory().add(s)) spawnAtLocation(s);
    }

    public ItemStack stack() {
        ItemStack s = new ItemStack(getDropItem());
        s.set(DataComponents.BASE_COLOR, color());
        if (hasCustomName()) s.set(DataComponents.CUSTOM_NAME, getCustomName());
        return s;
    }

    @Override
    protected boolean canAddPassenger(Entity e) {
        return getPassengers().size() < 2;
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof Player p ? p : super.getControllingPassenger();
    }

    @Override
    protected void addPassenger(Entity e) {
        super.addPassenger(e);
        if (getPassengers().size() == 1) {
            flown = 0;
            was = position();
            if (isControlledByLocalInstance() && lerpSteps > 0) {
                lerpSteps = 0;
                absMoveTo(lerpX, lerpY, lerpZ, (float) lerpYaw, (float) lerpPitch);
            }
        }
        if (!level().isClientSide && e instanceof Player p) Milestones.award(p, "carpet_first");
    }

    /** Один сидит посередине, вдвоём — друг за другом; ткань под ними дышит. */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity e, EntityDimensions size, float scale) {
        boolean two = getPassengers().size() > 1;
        double along = !two ? 0.1 : getPassengers().indexOf(e) == 0 ? 0.55 : -0.5;
        double y = 0.1 + CarpetMath.wave(0.5 - along / CarpetMath.LENGTH, 0.5, tickCount, pace);
        return new Vec3(0, y, along).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Override
    protected void positionRider(Entity e, MoveFunction move) {
        super.positionRider(e, move);
        if (!(e instanceof LivingEntity l)) return;
        l.setYBodyRot(getYRot());
        if (e == getControllingPassenger()) return;
        float turn = Mth.wrapDegrees(getYRot() - yRotO);
        e.setYRot(e.getYRot() + turn);
        e.setYHeadRot(e.getYHeadRot() + turn);
        faceForward(e);
    }

    /** Второй седок оглядывается, но не как сова (п. 4.148): не дальше, чем пассажир лодки. */
    private void faceForward(Entity e) {
        float off = Mth.wrapDegrees(e.getYRot() - getYRot()), fix = Mth.clamp(off, -LOOK_BACK, LOOK_BACK) - off;
        if (fix == 0) return;
        e.yRotO += fix;
        e.setYRot(e.getYRot() + fix);
        e.setYHeadRot(e.getYRot());
    }

    @Override
    public void onPassengerTurned(Entity e) {
        if (e != getControllingPassenger()) faceForward(e);
    }

    /** Сидящий закрывает собой почти весь ковёр, поэтому щелчок по нему — то же, что по ковру: друг садится сзади (п. 4.148). */
    @EventBusSubscriber(modid = ArcanumMod.ID)
    static final class Boarding {
        private Boarding() {}

        @SubscribeEvent
        static void onInteract(PlayerInteractEvent.EntityInteract event) {
            Player p = event.getEntity();
            if (!(event.getTarget() instanceof Player rider) || !(rider.getVehicle() instanceof FlyingCarpet c)) return;
            if (p.getVehicle() != null || p.isSecondaryUseActive() || !c.canAddPassenger(p)) return;
            event.setCancellationResult(c.interact(p, event.getHand()));
            event.setCanceled(true);
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity rider) {
        Vec3 side = getCollisionHorizontalEscapeVector(getBbWidth(), rider.getBbWidth(), rider.getYRot());
        for (Vec3 v : new Vec3[]{position().add(side), position().subtract(side), position()}) {
            var at = net.minecraft.core.BlockPos.containing(v.x, getY() - 0.2, v.z);
            double floor = level().getBlockFloorHeight(at);
            if (!DismountHelper.isBlockFloorValid(floor)) continue;
            Vec3 spot = Vec3.upFromBottomCenterOf(at, floor);
            if (DismountHelper.canDismountTo(level(), rider, rider.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(spot))) return spot;
        }
        return new Vec3(getX(), getBoundingBox().maxY, getZ());
    }

    // ---------- полёт ----------

    @Override
    public void tick() {
        if (getHurtTime() > 0) setHurtTime(getHurtTime() - 1);
        if (getDamage() > 0) setDamage(getDamage() - 1);
        super.tick();
        tickLerp();
        if (isControlledByLocalInstance()) {
            if (getControllingPassenger() instanceof Player p) {
                if (level().isClientSide) fly(p);
            } else drift();
            move(MoverType.SELF, getDeltaMovement());
        } else setDeltaMovement(Vec3.ZERO);
        checkInsideBlocks();
        if (level().isClientSide) look();
        else feed();
    }

    private void tickLerp() {
        if (isControlledByLocalInstance()) {
            lerpSteps = 0;
            syncPacketPositionCodec(getX(), getY(), getZ());
        }
        if (lerpSteps > 0) lerpPositionAndRotationStep(lerpSteps--, lerpX, lerpY, lerpZ, lerpYaw, lerpPitch);
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpYaw = yaw;
        lerpPitch = pitch;
        lerpSteps = 10;
    }

    @Override
    public double lerpTargetX() {
        return lerpSteps > 0 ? lerpX : getX();
    }

    @Override
    public double lerpTargetY() {
        return lerpSteps > 0 ? lerpY : getY();
    }

    @Override
    public double lerpTargetZ() {
        return lerpSteps > 0 ? lerpZ : getZ();
    }

    @Override
    public float lerpTargetXRot() {
        return lerpSteps > 0 ? (float) lerpPitch : getXRot();
    }

    @Override
    public float lerpTargetYRot() {
        return lerpSteps > 0 ? (float) lerpYaw : getYRot();
    }

    /** По взгляду: вперёд — W, медленно назад — S, боком — A и D, вверх — пробел. Отпустил — висит. */
    private void fly(Player p) {
        double sp = CarpetMath.speed(Underside.is(level()), hungry());
        setYRot(getYRot() + Mth.wrapDegrees(p.getYRot() - getYRot()) * 0.2f);
        setXRot(Mth.clamp(getXRot() + (p.getXRot() * (p.zza > 0 ? 0.5f : 0f) - getXRot()) * 0.15f, -30f, 35f));
        Vec3 want = p.getLookAngle().scale(p.zza > 0 ? 1 : p.zza < 0 ? -0.4 : 0)
                .add(Vec3.directionFromRotation(0, p.getYRot() - 90).scale(Math.signum(p.xxa) * 0.45));
        if (p.jumping) want = want.add(0, 0.6, 0);
        if (want.lengthSqr() > 1) want = want.normalize();
        want = want.scale(sp);
        if (hungry()) want = new Vec3(want.x, Math.min(want.y, 0) - 0.07, want.z);
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.add(want.subtract(v).scale(0.11)));
    }

    /** Без седока: плавно вниз, пока не ляжет. */
    private void drift() {
        Vec3 v = getDeltaMovement();
        var hit = level().clip(new ClipContext(position().add(0, 0.3, 0), position().subtract(0, 4, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        double gap = hit.getType() == HitResult.Type.MISS ? 4 : getY() - hit.getLocation().y;
        double fall = Mth.clamp((0.02 - gap) * 0.12, -0.1, 0.1);
        setDeltaMovement(v.x * 0.85, v.y + (fall - v.y) * 0.2, v.z * 0.85);
        setXRot(getXRot() * 0.85f);
    }

    /** Сервер: пьёт из чанка, меряет дорогу, не пускает на арены. */
    private void feed() {
        if (tickCount % 10 == 0 && Abyss.is(level())) roll(getFirstPassenger() instanceof Player p ? p : null);
        if (isRemoved()) return;
        if (!(getControllingPassenger() instanceof Player p)) {
            was = null;
            if (tickCount % 20 == 0) entityData.set(HUNGRY, false);
            return;
        }
        if (was != null) flown += position().subtract(was).horizontalDistance();
        boolean moved = was == null || position().distanceToSqr(was) > 0.0025;
        was = position();
        if (flown >= FAR) {
            Milestones.award(p, "carpet_far");
            flown = 0;
        }
        if (tickCount % 10 == 0) entityData.set(HUNGRY, !p.isCreative() && !CarpetMath.fed(ChunkAura.get(level(), blockPosition()).ether()));
        if (moved && !hungry() && !p.isCreative() && tickCount % CarpetMath.SIP_TICKS == 0) ChunkAura.drain(level(), blockPosition(), CarpetMath.SIP);
        if (hungry() && tickCount % 60 == 0) p.displayClientMessage(Component.translatable("message.arcanum.carpet.hungry"), true);
        if (tickCount % 20 == 0 && Familiars.arenaNear(this)) {
            p.displayClientMessage(Component.translatable("message.arcanum.carpet.arena"), true);
            ejectPassengers();
        }
    }

    /** Клиент: ход, крен и разворачивание — плавно, для картинки. */
    private void look() {
        paceO = pace;
        bankO = bank;
        unrolledO = unrolled;
        restO = rest;
        rest += ((isVehicle() || level().noCollision(this, getBoundingBox().move(0, -0.25, 0)) ? 0 : 1) - rest) * 0.16f;
        double dx = getX() - xo, dy = getY() - yo, dz = getZ() - zo;
        pace += (Mth.clamp((float) Math.sqrt(dx * dx + dy * dy + dz * dz) / 0.6f, 0f, 1f) - pace) * 0.12f;
        bank += (Mth.clamp(Mth.wrapDegrees(getYRot() - yRotO) * 3.2f, -26f, 26f) * Math.min(1f, pace * 2f) - bank) * 0.12f;
        unrolled = Math.min(1f, unrolled + 0.09f);
        onClient.accept(this);
    }

    // ---------- остальное ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (hasPassenger(e -> e == source.getEntity())) return false; // свой удар с ковра его не сворачивает
        if (!level().isClientSide && !isRemoved() && source.getEntity() instanceof Player p && !isVehicle() && !p.isCreative()) {
            roll(p);
            return true;
        }
        return super.hurt(source, amount);
    }

    @Override
    protected void destroy(DamageSource source) {
        ItemStack s = stack();
        kill();
        if (level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOENTITYDROPS)) spawnAtLocation(s);
    }

    @Override
    protected Item getDropItem() {
        return Reg.FLYING_CARPET_ITEM.get();
    }

    @Nullable
    @Override
    public ItemStack getPickResult() {
        return stack();
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected double getDefaultGravity() {
        return 0;
    }

    @Override
    protected void checkFallDamage(double y, boolean ground, net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos) {
        resetFallDistance();
    }

    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.EVENTS;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        color(DyeColor.byName(t.getString("Color"), DyeColor.BLUE));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        t.putString("Color", color().getName());
    }
}
