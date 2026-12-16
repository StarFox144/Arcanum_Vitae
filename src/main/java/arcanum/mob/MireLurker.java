package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Тинник (п. 4.101): засадник Студенистой топи. Приземистая тварь из зелёного студня с тёмным ядром, широкой пастью,
 * глазами-пузырями на макушке и светящейся приманкой на стебельке. Без добычи зарывается в мягкую землю — наружу
 * торчат лишь глаза и приманка. Кто подойдёт ближе 8 блоков, не крадучись (или ближе 3), — тот вынырнет и:
 * <ul>
 *   <li>с 3,5–9 блоков — выстрелит языком и подтянет к себе (3 урона);</li>
 *   <li>вблизи — укусит (6 урона и Замедление);</li>
 *   <li>с 4–12 блоков — плюнет липкой тиной (сильное Замедление).</li>
 * </ul>
 * Зарывшийся получает вдвое меньше урона; удар выбивает его наружу.
 */
public class MireLurker extends Monster implements GeoEntity, BossAnims.Posed {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Boolean> SUBMERGED = SynchedEntityData.defineId(MireLurker.class, EntityDataSerializers.BOOLEAN);

    public static final float TONGUE_DAMAGE = 3f, BITE_DAMAGE = 6f, SUBMERGED_DAMAGE = 0.5f;
    public static final double TONGUE_MIN = 3.5, TONGUE_MAX = 9, BITE_RANGE = 2.3, SPIT_MIN = 4, SPIT_MAX = 12, NOTICE = 8, NOTICE_SNEAK = 3;
    public static final int TONGUE_COOLDOWN = 90, BITE_COOLDOWN = 22, SPIT_COOLDOWN = 70, CALM_TO_SUBMERGE = 100;
    public static final int SLIME = 0x7AE0A0;

    private enum Move { TONGUE, BITE, SPIT }

    @Nullable
    private Move pending;
    private int pendingTicks, tongueCooldown = 20, biteCooldown, spitCooldown = 40, calm;

    public MireLurker(EntityType<? extends MireLurker> type, Level level) {
        super(type, level);
        xpReward = 8;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 28)
                .add(Attributes.ARMOR, 3)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.ATTACK_DAMAGE, BITE_DAMAGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.3)
                .add(Attributes.FOLLOW_RANGE, 20);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "mire_lurker");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SUBMERGED, false);
    }

    public boolean isSubmerged() {
        return entityData.get(SUBMERGED);
    }

    @Nullable
    @Override
    public String pose() {
        return isSubmerged() ? "submerged" : null;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new LurkGoal());
        goalSelector.addGoal(2, new FightGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.7));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                p -> !isSubmerged() || p.distanceTo(this) < (p.isShiftKeyDown() ? NOTICE_SNEAK : NOTICE)));
    }

    /** Мягкая земля, в которую можно зарыться. */
    public static boolean isSoft(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(Blocks.MUD) || s.is(Blocks.CLAY) || s.is(Blocks.SLIME_BLOCK) || s.is(Blocks.SAND)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Reg.UNDERSIDE_MOSS.get());
    }

    /** Зарылся: стоит, ждёт, всплывает, когда цель рядом. */
    final class LurkGoal extends Goal {
        LurkGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isSubmerged();
        }

        @Override
        public void tick() {
            getNavigation().stop();
            setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
            if (getTarget() != null) emerge();
        }
    }

    public void submerge() {
        if (isSubmerged()) return;
        entityData.set(SUBMERGED, true);
        getNavigation().stop();
        pending = null;
        playSound(Reg.sfx("entity.mire_lurker.submerge"), 1f, 0.9f + random.nextFloat() * 0.2f);
        if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.SPLASH, position(), SLIME, 0.8f);
    }

    public void emerge() {
        if (!isSubmerged()) return;
        entityData.set(SUBMERGED, false);
        calm = 0;
        BossAnims.play(this, "emerge");
        playSound(Reg.sfx("entity.mire_lurker.emerge"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
        if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.SPLASH, position(), SLIME, 1.2f);
        tongueCooldown = Math.min(tongueCooldown, 8);
    }

    /** Бой: язык издалека, укус вблизи, плевок с середины; удар — с задержкой под замах анимации. */
    final class FightGoal extends Goal {
        FightGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && !isSubmerged();
        }

        @Override
        public void stop() {
            pending = null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            getLookControl().setLookAt(t, 30f, 30f);
            if (pending != null) {
                getNavigation().stop();
                if (--pendingTicks <= 0) {
                    switch (pending) {
                        case TONGUE -> tongue(t);
                        case BITE -> bite(t);
                        case SPIT -> spit(t);
                    }
                    pending = null;
                }
                return;
            }
            double d = distanceTo(t);
            boolean sees = hasLineOfSight(t);
            if (d < BITE_RANGE && biteCooldown <= 0) {
                start(Move.BITE, "bite", 0.25);
            } else if (d >= TONGUE_MIN && d <= TONGUE_MAX && tongueCooldown <= 0 && sees) {
                start(Move.TONGUE, "tongue", 0.35);
            } else if (d >= SPIT_MIN && d <= SPIT_MAX && spitCooldown <= 0 && sees && getRandom().nextInt(3) == 0) {
                start(Move.SPIT, "spit", 0.3);
            } else if (d > 1.6) {
                getNavigation().moveTo(t, 1.1);
            }
        }

        private void start(Move move, String anim, double keySeconds) {
            pending = move;
            pendingTicks = BossAnims.lead(MireLurker.this, keySeconds);
            getNavigation().stop();
            BossAnims.play(MireLurker.this, anim);
        }
    }

    /** Язык: подтянуть цель к себе. Сработал, если цель ещё в досягаемости и на виду. */
    public boolean tongue(LivingEntity t) {
        tongueCooldown = TONGUE_COOLDOWN;
        playSound(Reg.sfx("entity.mire_lurker.tongue"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
        Vec3 mouth = position().add(0, getBbHeight() * 0.55, 0);
        Vec3 to = t.getBoundingBox().getCenter().subtract(mouth);
        double d = to.length();
        if (level() instanceof ServerLevel level) {
            Vec3 dir = to.normalize();
            for (double k = 0; k < Math.min(d, TONGUE_MAX + 1); k += 0.35) {
                Vec3 p = mouth.add(dir.scale(k));
                level.sendParticles(ParticleTypes.ITEM_SLIME, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            }
        }
        if (d > TONGUE_MAX + 1 || !hasLineOfSight(t)) return false;
        t.hurt(damageSources().mobAttack(this), TONGUE_DAMAGE);
        Vec3 pull = to.normalize().scale(-(0.45 + 0.09 * d)).add(0, 0.3, 0);
        t.setDeltaMovement(pull);
        t.hurtMarked = true;
        biteCooldown = 0;
        return true;
    }

    /** Укус: урон и Замедление, если цель рядом. */
    public boolean bite(LivingEntity t) {
        biteCooldown = BITE_COOLDOWN;
        playSound(Reg.sfx("entity.mire_lurker.bite"), 1.2f, 0.9f + random.nextFloat() * 0.2f);
        if (distanceTo(t) > BITE_RANGE + 0.6) return false;
        boolean hit = t.hurt(damageSources().mobAttack(this), BITE_DAMAGE);
        if (hit) t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), this);
        return hit;
    }

    /** Плевок тиной в цель (дугой, с упреждением на подъём). */
    public MireSpit spit(LivingEntity t) {
        spitCooldown = SPIT_COOLDOWN + random.nextInt(30);
        playSound(Reg.sfx("entity.mire_lurker.spit"), 1.2f, 0.9f + random.nextFloat() * 0.2f);
        MireSpit s = new MireSpit(level(), this);
        Vec3 mouth = position().add(0, getBbHeight() * 0.6, 0).add(getLookAngle().multiply(1, 0, 1).scale(0.7));
        s.setPos(mouth);
        double dx = t.getX() - mouth.x, dz = t.getZ() - mouth.z, dy = t.getY(0.5) - mouth.y;
        double flat = Math.sqrt(dx * dx + dz * dz);
        s.shoot(dx, dy + flat * 0.2, dz, 1.0f, 2f);
        level().addFreshEntity(s);
        return s;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isSubmerged()) amount *= SUBMERGED_DAMAGE;
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isAlive()) emerge();
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (tongueCooldown > 0) tongueCooldown--;
        if (biteCooldown > 0) biteCooldown--;
        if (spitCooldown > 0) spitCooldown--;
        if (isSubmerged() || getTarget() != null || !onGround()) {
            calm = 0;
            return;
        }
        if (++calm > CALM_TO_SUBMERGE && isSoft(level().getBlockState(blockPosition().below()))) submerge();
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!level().isClientSide) return;
        if (isSubmerged()) { // пузыри и свет приманки над тиной
            if (random.nextInt(8) == 0) level().addParticle(ParticleTypes.BUBBLE_POP, getRandomX(0.6), getY() + 0.1, getRandomZ(0.6), 0, 0.02, 0);
        } else if (random.nextInt(10) == 0) {
            level().addParticle(ParticleTypes.ITEM_SLIME, getRandomX(0.6), getY() + 0.1, getRandomZ(0.6), 0, 0, 0);
        }
        if (random.nextInt(12) == 0) { // огонёк приманки
            double a = yBodyRot * Mth.DEG_TO_RAD;
            // свой мягкий огонёк (п. 4.76): ванильный GLOW — четырёхлучевая звёздочка, над тиной читалась крестиком
            // п. 4.103: у луковицы на новой дуге-стебле (≈1 блок вверх, треть блока вперёд); прежнее место — блоком выше
            // и дальше — огонёк висел над тинником отдельным белым «яйцом»
            level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), (140 << 24) | 0xD8FF80), getX() - Mth.sin((float) a) * 0.35, getY() + (isSubmerged() ? 0.32 : 1.02), getZ() + Mth.cos((float) a) * 0.35,
                    0, 0.01, 0);
        }
    }

    @Override
    public boolean isPushable() {
        return !isSubmerged() && super.isPushable();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("submerged", isSubmerged());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(SUBMERGED, tag.getBoolean("submerged"));
    }

    /** Естественное появление: Изнанка, в темноте, как обычные чудища; сразу зарывается, если земля мягкая. */
    public static boolean checkSpawn(EntityType<MireLurker> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return Underside.is(level.getLevel()) && Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 180;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx(isSubmerged() ? "entity.mire_lurker.bubble" : "entity.mire_lurker.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.mire_lurker.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.mire_lurker.death");
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(Reg.sfx("entity.mire_lurker.step"), 0.4f, 0.9f + random.nextFloat() * 0.2f);
    }
}
