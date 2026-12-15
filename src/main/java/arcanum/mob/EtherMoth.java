package arcanum.mob;

import arcanum.aura.AuraNode;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * Эфирный мотылёк (п. 4.75): мирный ночной летун лесов и равнин. Порхает невысоко над землёй, а с шансом летит
 * к свету — к узлу силы или самому яркому месту рядом (фонари, светящиеся блоки) — и вьётся вокруг него. С крыльев
 * сыплется светящаяся пыльца цвета окраса. Окрасы (золотой, лазурный, фиалковый) — по UUID.
 */
public class EtherMoth extends AmbientCreature implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    /** Цвет пыльцы — в том же порядке, что окрасы в рендере. */
    public static final int[] DUST = {0xFFE290, 0x9CF0FF, 0xE0A8FF};
    /** Скорость полёта, блоков за тик (у летучей мыши — 0.5). */
    public static final double SPEED = 0.22;
    /** С этим шансом новая цель — свет (узел силы, светлое место), иначе — случайная точка невысоко над землёй. */
    public static final float LIGHT_CHANCE = 0.55f;

    @Nullable
    private BlockPos target;
    private int retarget;

    public EtherMoth(EntityType<? extends EtherMoth> type, Level level) {
        super(type, level);
        setNoGravity(true);
        xpReward = 1;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 4).add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "ether_moth");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Nullable
    public BlockPos flightTarget() {
        return target;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {}

    @Override
    protected void pushEntities() {}

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (isDeadOrDying()) setNoGravity(false); // падает со сложенными крыльями
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && isAlive() && random.nextInt(3) == 0) {
            int c = DUST[BossAnims.variant(this, 1, DUST.length)];
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x50 << 24 | c), getRandomX(0.6), getY() + 0.3 + random.nextDouble() * 0.2,
                    getRandomZ(0.6), 0, -0.015, 0);
        }
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (tickCount % POLLEN_INTERVAL == 0) {
            var lamp = lampBearer();
            if (lamp != null && lamp.distanceToSqr(this) < 9) {
                lamp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, POLLEN_TICKS, 0, true, true), this);
                BossAnims.play(this, "flutter");
            }
        }
        if (target != null && !level().isEmptyBlock(target)) target = null;
        if (target == null || --retarget <= 0 || target.closerToCenterThan(position(), 1.2)) pickTarget();
        Vec3 to = Vec3.atCenterOf(target).subtract(position());
        Vec3 v = getDeltaMovement();
        Vec3 want = to.lengthSqr() < 1e-4 ? Vec3.ZERO : to.normalize().scale(SPEED);
        want = want.add(0, Math.sin(tickCount * 0.55) * 0.05, 0); // порхание вверх-вниз
        Vec3 nv = v.add(want.subtract(v).scale(0.12));
        setDeltaMovement(nv);
        if (nv.horizontalDistanceSqr() > 1e-4) {
            float yaw = (float) (Mth.atan2(nv.z, nv.x) * Mth.RAD_TO_DEG) - 90f;
            setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * 0.3f);
        }
        yBodyRot = getYRot();
        yHeadRot = getYRot();
    }

    // ---------- мотылёк на огонёк (п. 4.101) ----------

    /** Игрок в 12 блоках с огнём в руке (факел, фонарь — блок, светящийся от 10) притягивает мотылька: вьётся у головы. */
    public static final double LAMP_RANGE = 12;
    /** Кто вьётся рядом (до 3 блоков) — раз в 10 секунд осыпает пыльцой: Ночное зрение на 15 секунд. */
    public static final int POLLEN_INTERVAL = 200, POLLEN_TICKS = 300;

    public static boolean holdsLight(net.minecraft.world.entity.player.Player p) {
        for (var stack : new net.minecraft.world.item.ItemStack[]{p.getMainHandItem(), p.getOffhandItem()})
            if (stack.getItem() instanceof net.minecraft.world.item.BlockItem bi && bi.getBlock().defaultBlockState().getLightEmission() >= 10) return true;
        return false;
    }

    /** Ближайший игрок с огнём в руке или null. */
    public net.minecraft.world.entity.player.Player lampBearer() {
        net.minecraft.world.entity.player.Player best = null;
        double bd = LAMP_RANGE * LAMP_RANGE;
        for (var p : level().players()) {
            if (p.isSpectator() || !holdsLight(p)) continue;
            double d = p.distanceToSqr(this);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Новая цель полёта: огонёк в руке игрока, свет рядом (с шансом) или точка в 1–6 блоках над землёй. */
    public void pickTarget() {
        retarget = 60 + random.nextInt(60);
        BlockPos here = blockPosition();
        var lamp = lampBearer();
        if (lamp != null) for (int i = 0; i < 6; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = 0.8 + random.nextDouble() * 0.8;
            BlockPos p = BlockPos.containing(lamp.getX() + Math.cos(a) * r, lamp.getEyeY() + 0.3 + random.nextDouble() * 0.8, lamp.getZ() + Math.sin(a) * r);
            if (level().isEmptyBlock(p)) {
                target = p;
                retarget = 15 + random.nextInt(15);
                return;
            }
        }
        if (random.nextFloat() < LIGHT_CHANCE) {
            var nodes = level().getEntitiesOfClass(AuraNode.class, getBoundingBox().inflate(16));
            if (!nodes.isEmpty()) {
                BlockPos p = nodes.get(random.nextInt(nodes.size())).blockPosition().offset(random.nextInt(5) - 2, random.nextInt(3), random.nextInt(5) - 2);
                if (level().isEmptyBlock(p)) {
                    target = p;
                    return;
                }
            }
            BlockPos best = null;
            int bestLight = 9;
            for (int i = 0; i < 24; i++) {
                BlockPos p = here.offset(random.nextInt(21) - 10, random.nextInt(9) - 4, random.nextInt(21) - 10);
                int light = level().getBrightness(LightLayer.BLOCK, p);
                if (light > bestLight && level().isEmptyBlock(p)) {
                    best = p;
                    bestLight = light;
                }
            }
            if (best != null) {
                target = best;
                return;
            }
        }
        for (int i = 0; i < 8; i++) {
            BlockPos p = here.offset(random.nextInt(13) - 6, random.nextInt(5) - 2, random.nextInt(13) - 6);
            int ground = level().getHeight(Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ());
            if (p.getY() > ground + 6) p = p.atY(ground + 2 + random.nextInt(4));
            if (p.getY() <= ground) p = p.atY(ground + 1 + random.nextInt(2));
            if (level().isEmptyBlock(p)) {
                target = p;
                return;
            }
        }
        target = here.above();
    }

    /** Естественное появление: ночью под открытым небом (с яйца, спавнера и команды — где угодно). */
    public static boolean checkSpawn(EntityType<EtherMoth> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return level.getLevel().isNight() && level.canSeeSky(pos) && level.getFluidState(pos).isEmpty();
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.ether_moth.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.ether_moth.death");
    }

    @Override
    protected float getSoundVolume() {
        return 0.4f;
    }
}
