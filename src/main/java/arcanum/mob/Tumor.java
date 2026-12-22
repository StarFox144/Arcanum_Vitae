package arcanum.mob;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.core.Reg;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Опухоль (13.4): появляется с событием «Пульс» «Прорыва». Неподвижный «блок-моб» — не ходит, не толкается, не
 * отбрасывается и не исчезает вдали от игрока; раз в 30 секунд выпускает маленькую ползучую слизь (не больше 4 рядом),
 * пока её не убьют. Дроп — Шлак Скверны.
 */
public class Tumor extends Monster implements GeoEntity, arcanum.boss.BossAnims.Posed {
    // ---------- GeckoLib (п. 4.54): анимации — arcanum.boss.BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        arcanum.boss.BossAnims.register(this, controllers, "tumor");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    // ---------- прорастает из земли (п. 4.114) ----------

    /** Столько тиков растёт, появившись (событие, яйцо, команда — но не загрузка чанка); хлыст ждёт, пока вырастет. */
    public static final int GROW_TICKS = 40;
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> GROWING =
            net.minecraft.network.syncher.SynchedEntityData.defineId(Tumor.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    private int growTimer;

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(GROWING, false);
    }

    public boolean isGrowing() {
        return entityData.get(GROWING);
    }

    @Override
    public String pose() {
        return isGrowing() ? "grow" : null;
    }

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level,
            net.minecraft.world.DifficultyInstance difficulty, net.minecraft.world.entity.MobSpawnType reason,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.SpawnGroupData data) {
        entityData.set(GROWING, true);
        growTimer = GROW_TICKS;
        lashCooldown = GROW_TICKS + 5;
        return super.finalizeSpawn(level, difficulty, reason, data);
    }

    public static final int SPAWN_TICKS = 600;
    public static final int MAX_SLIMES = 4;

    public Tumor(EntityType<? extends Tumor> type, Level level) {
        super(type, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30)
                .add(Attributes.ARMOR, 4)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.ATTACK_DAMAGE, 0);
    }

    @Override
    protected void registerGoals() {
        // Не ходит и не нападает: опасна слизью, которую выпускает.
    }

    // ---------- хлыст и споры (п. 4.101) ----------

    /** Хлыст: всех живых, кроме порченых, в 3.5 блоках — 4 урона и отбросить; раз в 2 секунды; кадр удара — 0.35 с. */
    public static final double LASH_RANGE = 3.5;
    public static final float LASH_DAMAGE = 4f;
    public static final int LASH_COOLDOWN = 40;
    /** Споры: ранили — через 0.9 с гнойники лопаются; облако 3 секунды травит (Яд, Тошнота) всех не порченых в 3 блоках. */
    public static final double SPORE_RADIUS = 3;
    public static final int SPORE_COOLDOWN = 120, SPORE_TICKS = 60;
    private static final int SPORE = 0xC8D860;
    private int lashCooldown = 20, lashTimer = -1, sporeCooldown, sporeTimer = -1, sporeCloud = -1;

    /** Кого хлещет и травит: живые не порченые (игроки, звери, жители); творческих и наблюдателей — нет. */
    public static boolean prey(Entity e) {
        return e instanceof net.minecraft.world.entity.LivingEntity l && l.isAlive() && !(e instanceof net.minecraft.world.entity.monster.Enemy)
                && !(e instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator()));
    }

    private java.util.List<net.minecraft.world.entity.LivingEntity> near(double r) {
        return level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, getBoundingBox().inflate(r, 1, r),
                e -> e != this && prey(e) && e.distanceToSqr(this) <= (r + 0.6) * (r + 0.6));
    }

    /** Замахнуться щупальцами; публичный — для игровых тестов. */
    public void startLash() {
        lashCooldown = LASH_COOLDOWN;
        lashTimer = arcanum.boss.BossAnims.lead(this, 0.35);
        arcanum.boss.BossAnims.play(this, "lash");
    }

    /** Ударить хлыстом сейчас; возвращает, скольких задело. Публичный — для игровых тестов. */
    public int lash(ServerLevel server) {
        int hit = 0;
        for (var e : near(LASH_RANGE)) {
            if (!e.hurt(damageSources().mobAttack(this), LASH_DAMAGE)) continue;
            e.knockback(0.9, getX() - e.getX(), getZ() - e.getZ());
            server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), e.getX(), e.getY() + 0.6, e.getZ(), 8, 0.25, 0.25, 0.25, 0.05);
            hit++;
        }
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.SPLASH, position().add(0, 0.3, 0), 0x8A3A48, 1.2f);
        playSound(arcanum.core.Reg.sfx("entity.tumor.lash"), 1.2f, 0.9f + random.nextFloat() * 0.2f);
        return hit;
    }

    /** Вздуть гнойники; через 0.9 с — облако спор. Публичный — для игровых тестов. */
    public void startSpores() {
        sporeCooldown = SPORE_COOLDOWN;
        sporeTimer = arcanum.boss.BossAnims.lead(this, 0.9);
        arcanum.boss.BossAnims.play(this, "quiver");
    }

    /** Лопнуть гнойники сейчас: облако на {@link #SPORE_TICKS}. Публичный — для игровых тестов. */
    public void burstSpores(ServerLevel server) {
        sporeCloud = SPORE_TICKS;
        playSound(arcanum.core.Reg.sfx("entity.tumor.spores"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.SPLASH, position().add(0, 1.0, 0), SPORE, 1.6f);
    }

    public boolean sporesAlive() {
        return sporeCloud > 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && isAlive() && sporeCooldown == 0 && sporeTimer < 0) startSpores();
        return hurt;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
        if (level() instanceof ServerLevel s && isAlive()) {
            if (growTimer > 0) {
                if (growTimer % 5 == 0) s.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getX(), getY() + 0.1, getZ(), 6, 0.5, 0.05, 0.5, 0.06);
                if (--growTimer == 0) entityData.set(GROWING, false);
            }
            if (lashCooldown > 0) lashCooldown--;
            if (sporeCooldown > 0) sporeCooldown--;
            if (lashTimer < 0 && lashCooldown == 0 && tickCount % 4 == 0 && !near(LASH_RANGE).isEmpty()) startLash();
            if (lashTimer > 0 && --lashTimer == 0) {
                lash(s);
                lashTimer = -1;
            }
            if (sporeTimer > 0 && --sporeTimer == 0) {
                burstSpores(s);
                sporeTimer = -1;
            }
            if (sporeCloud > 0) {
                sporeCloud--;
                if (sporeCloud % 4 == 0) s.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), (120 << 24) | SPORE),
                        getX(), getY() + 0.8, getZ(), 10, SPORE_RADIUS * 0.5, 0.5, SPORE_RADIUS * 0.5, 0.01);
                if (sporeCloud % 10 == 0) for (var e : near(SPORE_RADIUS)) {
                    e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.POISON, 60, 0), this);
                    e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.CONFUSION, 100, 0), this);
                }
            }
        }
        if (level() instanceof ServerLevel server && tickCount % SPAWN_TICKS == SPAWN_TICKS - 1) spawnSlime(server);
        if (level().isClientSide && random.nextInt(8) == 0) {
            level().addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getRandomX(0.6), getY() + getBbHeight(), getRandomZ(0.6), 0, 0.02, 0);
        }
    }

    /** Выпустить маленькую ползучую слизь рядом; публичный — для игровых тестов. null — рядом уже 4 или места нет. */
    public CreepingSlime spawnSlime(ServerLevel server) {
        int near = server.getEntitiesOfClass(CreepingSlime.class, new AABB(blockPosition()).inflate(8), Entity::isAlive).size();
        if (near >= MAX_SLIMES) return null;
        for (int attempt = 0; attempt < 6; attempt++) {
            Vec3 at = position().add(random.nextInt(5) - 2, 0.5, random.nextInt(5) - 2);
            if (CorruptedMobs.spawn(server, Reg.CREEPING_SLIME.get(), at, 1) instanceof CreepingSlime s) {
                arcanum.boss.BossAnims.play(this, "spawn"); // масса вздувается и выталкивает слизь
                server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getX(), getY() + 1, getZ(), 12, 0.4, 0.4, 0.4, 0.05);
                playSound(SoundEvents.SLIME_SQUISH, 1f, 0.5f);
                return s;
            }
        }
        return null;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.TUMOR_PULSE.get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.tumor.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.tumor.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.94f + random.nextFloat() * 0.12f; // п. 4.101: стон записан в своей высоте
    }

    /** Пульс записан выше — играет низко, как прежде. */
    @Override
    public void playAmbientSound() {
        playSound(getAmbientSound(), getSoundVolume(), 0.4f);
    }
}
