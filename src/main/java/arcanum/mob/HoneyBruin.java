package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.ResetUniversalAngerTargetGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Медовик (п. 4.102): большой мохнатый медведь медового леса, золотистая шерсть, на загривке и лапах налипшие соты,
 * морда в мёде. Нейтральный. Идёт за игроком с бутылкой мёда или сотами; бутылка мёда — сядет лакомиться
 * (злой — тут же успокоится) и поделится 2–3 сотами, раз в минуту. Сам набегает на ульи и гнёзда в 10 блоках:
 * встаёт на дыбы, сбивает лапой — выедает мёд. Разозлённый встаёт на дыбы с рёвом, бьёт лапой с размаху
 * (6 урона, отброс) и издали швыряет ком мёда — 3 урона и Замедление. Обидели медвежонка — злятся все взрослые рядом.
 * Разводят сотами.
 */
public class HoneyBruin extends WildAnimal {
    public static final int ROAR_TICKS = 30, THROW_TICKS = 22, THROW_AT = 10, THROW_COOLDOWN = 90;
    public static final int RAID_TICKS = 50, RAID_AT = 26, RAID_COOLDOWN = 2400, FEAST_TICKS = 50, GIFT_AT = 12, FED_COOLDOWN = 1200;
    public static final double THROW_MIN = 5, THROW_MAX = 14, RAID_RADIUS = 10, CUB_ALERT = 12;
    public static final int HONEY = 0xF2A41E;

    private int throwCooldown, raidCooldown = 400, fedCooldown;
    @Nullable
    private BlockPos raidAt;

    public HoneyBruin(EntityType<? extends HoneyBruin> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 34)
                .add(Attributes.ARMOR, 3)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 6)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5)
                .add(Attributes.FOLLOW_RANGE, 20);
    }

    @Override
    protected String beastName() {
        return "honey_bruin";
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new BusyGoal());
        goalSelector.addGoal(2, new ThrowGoal());
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.25, true));
        goalSelector.addGoal(4, new BreedGoal(this, 1.0));
        goalSelector.addGoal(5, new TemptGoal(this, 1.1, s -> s.is(Items.HONEY_BOTTLE) || s.is(Items.HONEYCOMB), false));
        goalSelector.addGoal(6, new FollowParentGoal(this, 1.1));
        goalSelector.addGoal(7, new RaidGoal());
        goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(10, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers());
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, this::isAngryAt));
        targetSelector.addGoal(3, new ResetUniversalAngerTargetGoal<>(this, false));
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return stack.is(Items.HONEYCOMB);
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return Reg.HONEY_BRUIN.get().create(level);
    }

    /** Первая цель — сперва встаёт на дыбы и ревёт (медвежата только пищат). */
    @Override
    public void setTarget(@Nullable LivingEntity target) {
        boolean fresh = target != null && getTarget() == null;
        super.setTarget(target);
        if (fresh && !level().isClientSide && !isBaby() && !busy()) roar();
    }

    public void roar() {
        startMove("roar", ROAR_TICKS);
        playVoice("roar", 2.0f);
        if (level() instanceof ServerLevel server)
            server.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + getBbHeight() * 1.3, getZ(), 12, 0.6, 0.3, 0.6, 0);
    }

    /** Удар лапой с размаху: анимация, звук, отброс сильнее обычного. */
    @Override
    public boolean doHurtTarget(Entity target) {
        BossAnims.play(this, "swipe");
        playVoice("swipe", 1.2f);
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity le) {
            Vec3 d = le.position().subtract(position()).normalize();
            le.knockback(0.9, -d.x, -d.z);
        }
        return hit;
    }

    /** Ком мёда издали: зачерпнул, замахнулся, бросил дугой. */
    final class ThrowGoal extends Goal {
        ThrowGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !busy() && !isBaby() && throwCooldown <= 0 && targetWithin(THROW_MIN, THROW_MAX);
        }

        @Override
        public void start() {
            startThrow();
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }
    }

    public void startThrow() {
        throwCooldown = THROW_COOLDOWN;
        startMove("throw", THROW_TICKS);
        playVoice("growl", 1.2f);
    }

    /** Бросить ком мёда в цель сейчас; публичный — для игровых тестов. */
    public HoneyGlob throwGlob(LivingEntity target) {
        HoneyGlob glob = new HoneyGlob(level(), this);
        Vec3 hand = position().add(0, getBbHeight() * 0.95, 0).add(getLookAngle().scale(0.6));
        glob.setPos(hand.x, hand.y, hand.z);
        double dx = target.getX() - hand.x, dz = target.getZ() - hand.z;
        double dy = target.getY(0.5) - hand.y;
        double flat = Math.sqrt(dx * dx + dz * dz);
        glob.shoot(dx, dy + flat * 0.16, dz, 1.15f, 3f);
        level().addFreshEntity(glob);
        playVoice("throw", 1.3f);
        return glob;
    }

    @Override
    protected void moveTick(String move, int t) {
        switch (move) {
            case "throw" -> {
                LivingEntity target = getTarget();
                if (t == THROW_AT && target != null) throwGlob(target);
            }
            case "raid" -> {
                if (raidAt != null) getLookControl().setLookAt(Vec3.atCenterOf(raidAt));
                if (t == RAID_AT && raidAt != null) lootNest(raidAt);
            }
            case "feast" -> {
                if (t == GIFT_AT) gift();
                if (t % 10 == 0 && level() instanceof ServerLevel server)
                    server.sendParticles(ParticleTypes.FALLING_HONEY, getX() + getLookAngle().x * 0.9, getY() + 1.0, getZ() + getLookAngle().z * 0.9,
                            3, 0.2, 0.1, 0.2, 0);
            }
            default -> {
            }
        }
    }

    // ---------- набег на улей ----------

    /** Улей или пчелиное гнездо с мёдом. */
    public static boolean hasHoney(BlockState s) {
        return s.is(BlockTags.BEEHIVES) && s.hasProperty(BeehiveBlock.HONEY_LEVEL) && s.getValue(BeehiveBlock.HONEY_LEVEL) > 0;
    }

    @Nullable
    public BlockPos findNest() {
        return BlockPos.findClosestMatch(blockPosition(), (int) RAID_RADIUS, 7, p -> hasHoney(level().getBlockState(p))).orElse(null);
    }

    /** Набег: на дыбы у улья, лапой по сотам (на RAID_AT — мёд выеден). */
    public void raid(BlockPos nest) {
        raidAt = nest.immutable();
        raidCooldown = RAID_COOLDOWN;
        startMove("raid", RAID_TICKS);
        playVoice("sniff", 1.0f);
    }

    /** Выесть мёд из улья: уровень мёда в 0, капли и крошки сот, сам подлечился. Возвращает, был ли мёд. */
    public boolean lootNest(BlockPos p) {
        BlockState s = level().getBlockState(p);
        if (!hasHoney(s)) return false;
        level().setBlock(p, s.setValue(BeehiveBlock.HONEY_LEVEL, 0), 3);
        if (level() instanceof ServerLevel server) {
            server.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.HONEYCOMB)), p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    16, 0.3, 0.3, 0.3, 0.12);
            server.sendParticles(ParticleTypes.FALLING_HONEY, p.getX() + 0.5, p.getY() + 0.2, p.getZ() + 0.5, 10, 0.3, 0.1, 0.3, 0);
        }
        level().playSound(null, p, net.minecraft.sounds.SoundEvents.BEEHIVE_SHEAR, getSoundSource(), 1f, 0.8f);
        playVoice("lick", 1.0f);
        heal(6);
        gameEvent(GameEvent.EAT);
        return true;
    }

    final class RaidGoal extends Goal {
        @Nullable
        private BlockPos nest;
        private int ticks;

        RaidGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (busy() || isBaby() || getTarget() != null || raidCooldown > 0 || getRandom().nextInt(80) != 0) return false;
            nest = findNest();
            return nest != null;
        }

        @Override
        public void start() {
            ticks = 0;
            getNavigation().moveTo(nest.getX() + 0.5, nest.getY(), nest.getZ() + 0.5, 1.0);
        }

        @Override
        public boolean canContinueToUse() {
            return nest != null && ticks < 240 && !busy() && getTarget() == null && hasHoney(level().getBlockState(nest));
        }

        @Override
        public void tick() {
            ticks++;
            double flat = Math.hypot(nest.getX() + 0.5 - getX(), nest.getZ() + 0.5 - getZ());
            if (flat < 2.2 && nest.getY() - getY() < 6) {
                raid(nest);
                nest = null;
            } else if (getNavigation().isDone()) getNavigation().moveTo(nest.getX() + 0.5, nest.getY(), nest.getZ() + 0.5, 1.0);
        }

        @Override
        public void stop() {
            nest = null;
        }
    }

    // ---------- мёд из рук ----------

    /** Бутылка мёда: сядет лакомиться (злой — успокоится), через полсекунды отдаст соты; раз в минуту. */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.is(Items.HONEY_BOTTLE) && !isBaby()) {
            if (fedCooldown > 0 || busy()) return InteractionResult.PASS;
            if (!level().isClientSide) {
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)));
                feast();
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    /** Лакомится мёдом: забывает обиду, лечится, через FEAST_TICKS − GIFT_AT тиков — соты. Публичный — для тестов. */
    public void feast() {
        stopBeingAngry();
        setTarget(null);
        fedCooldown = FED_COOLDOWN;
        heal(4);
        startMove("feast", FEAST_TICKS);
        playVoice("lick", 1.0f);
        if (level() instanceof ServerLevel server)
            server.sendParticles(ParticleTypes.HEART, getX(), getY() + getBbHeight() + 0.3, getZ(), 4, 0.4, 0.2, 0.4, 0);
        gameEvent(GameEvent.EAT);
    }

    public boolean fedRecently() {
        return fedCooldown > 0;
    }

    private void gift() {
        spawnAtLocation(new ItemStack(Items.HONEYCOMB, 2 + random.nextInt(2)), 0.8f);
        playVoice("content", 1.0f);
    }

    /** Обидели медвежонка — злятся все взрослые медовики рядом. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isBaby() && source.getEntity() instanceof Player p && !p.isCreative() && !p.isSpectator()) {
            for (HoneyBruin a : level().getEntitiesOfClass(HoneyBruin.class, new AABB(blockPosition()).inflate(CUB_ALERT), a -> !a.isBaby()))
                a.provoke(p);
        }
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (throwCooldown > 0) throwCooldown--;
        if (raidCooldown > 0) raidCooldown--;
        if (fedCooldown > 0) fedCooldown--;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // мёд капает с морды и лап
        if (level().isClientSide && random.nextInt(50) == 0)
            level().addParticle(ParticleTypes.DRIPPING_HONEY, getX() + getLookAngle().x * getBbWidth() * 0.7, getY() + getBbHeight() * 0.55,
                    getZ() + getLookAngle().z * getBbWidth() * 0.7, 0, 0, 0);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 260;
    }

    /** Естественное появление: на траве при свете, как у зверей (в биоме медового леса — спаунеры биома). */
    public static boolean checkSpawn(EntityType<HoneyBruin> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        return Animal.checkAnimalSpawnRules(type, level, reason, pos, rnd);
    }
}
