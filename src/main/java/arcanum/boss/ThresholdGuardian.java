package arcanum.boss;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.core.Config;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Страж Порога (19.1; переработан в п. 4.86): живые врата — каменный исполин с аркой портала за спиной, ядром в груди
 * и парящими плитами доспеха. Босс тира 3 и вход в тир 4. 360 HP, +50 % за каждого лишнего игрока рядом.
 * <ul>
 *   <li>всегда: тяжёлый удар руками; <b>ударная волна</b> — кольцо по полу (перепрыгни); <b>Цепь Порога</b> — дальнего
 *       игрока притягивает к себе; <b>привратники</b> (по двое, на 100 % и 80 %) через связь забирают по 25 % урона;</li>
 *   <li>фаза 2 (60 %): 4 кристалла-якоря — пока цел хоть один, Страж неуязвим; руны арены жгут; <b>луч из ядра</b> низко
 *       над полом обходит арену за 3 сек (перепрыгни);</li>
 *   <li>фаза 3 (25 %): сбрасывает доспех (броня −8) и ярится (+50 % скорости), рывки, волна — двойная, <b>обвал</b> —
 *       камни падают на метки у игроков.</li>
 * </ul>
 * Дроп — Сердце Порога, +20 Теории и запись «Порог пройден».
 */
public class ThresholdGuardian extends Monster implements Construct, Echo, GeoEntity {
    // ---------- GeckoLib (п. 4.50): анимации — BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "threshold_guardian");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    private static final ResourceLocation RAGE_ID = ArcanumMod.rl("guardian_rage");
    private static final ResourceLocation SHED_ID = ArcanumMod.rl("guardian_shed");
    public static final ResourceLocation PASSED = ArcanumMod.rl("underside/threshold_passed");
    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(ThresholdGuardian.class, EntityDataSerializers.INT);
    public static final int VIOLET = 0xB070F0;

    /** Кольцо ударной волны по полу. */
    private record Ring(Vec3 center, int start, Set<UUID> hit) {}

    /** Метка обвала: где и на каком тике падают камни. */
    private record Rock(Vec3 at, int due) {}

    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.threshold_guardian"),
            BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_10);
    @Nullable
    private BlockPos home;
    @Nullable
    private BlockPos core;
    private boolean scaled;
    private int phase = 1;
    private boolean summonedFirst, summonedSecond;
    private final List<UUID> anchors = new ArrayList<>();
    /** Горящие руны: позиция и возраст в тиках. */
    private final List<long[]> runes = new ArrayList<>();
    private final List<Ring> rings = new ArrayList<>();
    private final List<Rock> rocks = new ArrayList<>();
    private final Set<UUID> sweepHit = new HashSet<>();
    private int slamIn = BossMath.SLAM_INTERVAL, runeIn, dashIn = BossMath.DASH_INTERVAL, idle;
    private int chainIn = BossMath.CHAIN_INTERVAL / 2, chainAt = -1, sweepIn = 40, sweepAge = -1, rockIn = BossMath.ROCKFALL_INTERVAL / 2;
    private float sweepStart;
    @Nullable
    private UUID chainTarget;
    private int attackAnim;
    /** Эхо Стража (фаза 3 Ткача Миров): без стражей, якорей и рун, без дропа и наград. */
    private boolean echo;

    public ThresholdGuardian(EntityType<? extends ThresholdGuardian> type, Level level) {
        super(type, level);
        xpReward = 100;
        setPersistenceRequired();
        bar.setPlayBossMusic(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.GUARDIAN_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, 10)
                .add(Attributes.ATTACK_KNOCKBACK, 1.5)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ARMOR, 8)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, 1);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 12f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, ThresholdSentinel.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    /** Центр арены и Ядро Порога, которое его разбудило (может не быть, если призван командой). */
    public void setHome(BlockPos home, @Nullable BlockPos core) {
        this.home = home.immutable();
        this.core = core == null ? null : core.immutable();
    }

    public BlockPos home() {
        if (home == null) home = blockPosition();
        return home;
    }

    public int phase() {
        return phase;
    }

    /** Доспех сброшен (фаза 3) — для модели: плиты разлетаются по орбите. */
    public boolean shed() {
        return entityData.get(PHASE) >= 3;
    }

    private void setPhase(int p) {
        phase = p;
        entityData.set(PHASE, p);
    }

    @Override
    public boolean echo() {
        return echo;
    }

    @Override
    public void setEcho(boolean echo) {
        this.echo = echo;
        if (echo) {
            scaled = true;
            summonedFirst = summonedSecond = true;
            xpReward = 0;
            setCustomName(Component.translatable("entity.arcanum.echo", Component.translatable("entity.arcanum.threshold_guardian")));
        }
    }

    public List<UUID> anchors() {
        return anchors;
    }

    // ---------- Ход боя ----------

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level)) return;
        tickFight(level);
    }

    /** Волны, луч и обвал идут и у неподвижного (без ИИ) Стража — удар уже нанесён. */
    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel level && isAlive()) {
            tickRings(level);
            tickSweep(level);
            tickRocks(level);
            if (tickCount % 10 == 0) tickLinks(level);
        }
    }

    /** Один тик боя (вызывается из ИИ; тесты зовут по частям). */
    public void tickFight(ServerLevel level) {
        if (!scaled) scaleHealth(level);
        bar.setProgress(getHealth() / getMaxHealth());
        Vec3 center = Vec3.atBottomCenterOf(home());
        if (distanceToSqr(center) > BossMath.LEASH * BossMath.LEASH) {
            teleportTo(center.x, center.y, center.z);
            getNavigation().stop();
        }
        updatePhase(level);
        LivingEntity target = getTarget();
        if (target != null) {
            idle = 0;
            if (!summonedFirst) {
                summonedFirst = true;
                summonSentinels(level);
            }
        } else if (++idle > BossMath.RESET_IDLE && level.getNearestPlayer(center.x, center.y, center.z, 40, false) == null) {
            reset(level);
        }
        // замах виден заранее: кадр удара анимации совпадает с ударом (п. 4.50)
        if (phase != 2 && slamIn == BossAnims.lead(this, 0.6) + 1 && target != null && onGround()) BossAnims.play(this, "slam");
        if (phase != 2 && --slamIn <= 0) {
            slamIn = phase == 3 ? BossMath.SLAM_INTERVAL_RAGE : BossMath.SLAM_INTERVAL;
            if (target != null && onGround()) slam(level);
        }
        if (phase != 2 && --chainIn <= 0 && target != null) {
            chainIn = BossMath.CHAIN_INTERVAL;
            double d = distanceTo(target);
            if (d > BossMath.CHAIN_MIN && d <= BossMath.CHAIN_RANGE && hasLineOfSight(target)) {
                BossAnims.play(this, "chain");
                chainAt = tickCount + BossMath.CHAIN_LEAD;
                chainTarget = target.getUUID();
            }
        }
        if (tickCount == chainAt && chainTarget != null && level.getEntity(chainTarget) instanceof LivingEntity t && t.isAlive()) chain(level, t);
        if (phase == 2 && --runeIn <= 0) {
            runeIn = BossMath.RUNE_INTERVAL;
            int[] o = BossMath.runeOffset(random.nextInt(BossMath.RUNE_COUNT));
            runes.add(new long[]{home().offset(o[0], 0, o[1]).asLong(), 0});
        }
        if (phase == 2 && sweepAge < 0 && --sweepIn <= 0 && shielded()) {
            sweepIn = BossMath.SWEEP_INTERVAL;
            startSweep(level);
        }
        if (phase == 3 && --dashIn <= 0 && target != null) {
            dashIn = BossMath.DASH_INTERVAL;
            dash(level, target);
        }
        if (phase == 3 && --rockIn <= 0) {
            rockIn = BossMath.ROCKFALL_INTERVAL;
            rockfall(level);
        }
        tickRunes(level);
    }

    public void updatePhase(ServerLevel level) {
        if (echo) return; // эхо помнит только первую фазу: удары по земле и цепь
        if (!summonedSecond && getHealth() <= getMaxHealth() * BossMath.SECOND_SUMMON) {
            summonedSecond = true;
            summonSentinels(level);
        }
        int p = BossMath.phase(getHealth(), getMaxHealth());
        if (p <= phase) return;
        setPhase(p);
        BossAnims.play(this, "roar");
        if (p == 2) {
            spawnAnchors(level);
            announce(level, "message.arcanum.guardian_phase2");
        } else if (p == 3) {
            AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null && !speed.hasModifier(RAGE_ID)) {
                speed.addPermanentModifier(new AttributeModifier(RAGE_ID, BossMath.RAGE_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            }
            AttributeInstance armor = getAttribute(Attributes.ARMOR);
            if (armor != null && !armor.hasModifier(SHED_ID)) {
                armor.addPermanentModifier(new AttributeModifier(SHED_ID, -BossMath.SHED_ARMOR, AttributeModifier.Operation.ADD_VALUE));
            }
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()),
                    getX(), getY() + 2.5, getZ(), 80, 1.2, 1.5, 1.2, 0.3);
            level.playSound(null, blockPosition(), SoundEvents.ANVIL_DESTROY, SoundSource.HOSTILE, 1.5f, 0.5f);
            announce(level, "message.arcanum.guardian_phase3");
        }
    }

    private void announce(ServerLevel level, String key) {
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable(key), true);
        level.playSound(null, blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 1.5f, 0.6f);
    }

    /** Масштаб здоровья по игрокам у арены (19, «Все боссы») и множителю конфига. */
    public void scaleHealth(ServerLevel level) {
        scaled = true;
        int players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.PLAYER_RADIUS),
                p -> !p.isSpectator()).size();
        float max = Math.min(1024f, BossMath.scaledHealth(BossMath.GUARDIAN_HEALTH, Math.max(1, players), Config.BOSS_HEALTH_MULTIPLIER.get()));
        AttributeInstance hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(max);
        setHealth(max);
    }

    public void summonSentinels(ServerLevel level) {
        for (int i = 0; i < 2; i++) {
            ThresholdSentinel s = Reg.THRESHOLD_SENTINEL.get().create(level);
            if (s == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            s.moveTo(getX() + Math.cos(a) * 3, getY(), getZ() + Math.sin(a) * 3, random.nextFloat() * 360f, 0f);
            s.setPersistenceRequired();
            level.addFreshEntity(s);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE.defaultBlockState()),
                    s.getX(), s.getY() + 0.5, s.getZ(), 30, 0.4, 0.5, 0.4, 0.1);
        }
        level.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.HOSTILE, 1.2f, 0.5f);
    }

    public void spawnAnchors(ServerLevel level) {
        anchors.clear();
        for (int dx : new int[]{-BossMath.ANCHOR_OFFSET, BossMath.ANCHOR_OFFSET}) {
            for (int dz : new int[]{-BossMath.ANCHOR_OFFSET, BossMath.ANCHOR_OFFSET}) {
                RuneAnchor a = Reg.RUNE_ANCHOR.get().create(level);
                if (a == null) continue;
                BlockPos p = home().offset(dx, BossMath.ANCHOR_HEIGHT - 2, dz);
                a.moveTo(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5); // на вершине столба (он высотой ANCHOR_HEIGHT − 1)
                level.addFreshEntity(a);
                anchors.add(a.getUUID());
            }
        }
    }

    /** Пока в фазе 2 цел хоть один якорь, урон не проходит. */
    public boolean shielded() {
        if (phase != 2 || !(level() instanceof ServerLevel level)) return false;
        anchors.removeIf(id -> !(level.getEntity(id) instanceof RuneAnchor a) || !a.isAlive());
        return !anchors.isEmpty();
    }

    /** Кого задевают удары Стража: игроки (кроме творческих и наблюдателей) и чужие существа — не конструкты. */
    private boolean foe(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof Construct) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.getAbilities().invulnerable;
        return true;
    }

    /** Живые привратники рядом — каждый забирает часть урона по Стражу. */
    public List<ThresholdSentinel> linked() {
        return level().getEntitiesOfClass(ThresholdSentinel.class, getBoundingBox().inflate(BossMath.LINK_RANGE),
                s -> s.isAlive() && s.distanceTo(this) <= BossMath.LINK_RANGE);
    }

    // ---------- Удары ----------

    /** Ударная волна: кольцо от Стража по полу (в ярости — второе следом). */
    public void slam(ServerLevel level) {
        swingArms();
        Vec3 c = new Vec3(getX(), Math.floor(getY() + 0.01), getZ());
        rings.add(new Ring(c, tickCount, new HashSet<>()));
        if (phase == 3) rings.add(new Ring(c, tickCount + BossMath.SLAM_SECOND, new HashSet<>()));
        Fx.send(level, Fx.Kind.SLAM, position(), VIOLET, phase == 3 ? 1.3f : 1f);
        level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 1.6f, 0.9f);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1f, 0.6f);
        level.sendParticles(ParticleTypes.EXPLOSION, getX(), getY() + 0.2, getZ(), 3, 1, 0, 1, 0);
    }

    /** Колец волны сейчас (для тестов и отладки). */
    public int rings() {
        return rings.size();
    }

    private void tickRings(ServerLevel level) {
        for (Iterator<Ring> it = rings.iterator(); it.hasNext(); ) {
            Ring ring = it.next();
            int age = tickCount - ring.start();
            if (age < 0) continue;
            double r = BossMath.ringRadius(age, BossMath.SLAM_SPEED);
            if (r > BossMath.SLAM_RADIUS) {
                it.remove();
                continue;
            }
            if (age % 2 == 1) Fx.send(level, Fx.Kind.WAVE, ring.center(), new Vec3(r, 0, 0), VIOLET, 1.3f);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(ring.center(), ring.center()).inflate(r + 2, 3, r + 2), this::foe)) {
                if (ring.hit().contains(e.getUUID())) continue;
                double d = Math.hypot(e.getX() - ring.center().x, e.getZ() - ring.center().z);
                if (!BossMath.ringHits(d, r, e.getY() - ring.center().y)) continue;
                ring.hit().add(e.getUUID());
                e.hurt(damageSources().mobAttack(this), BossMath.SLAM_DAMAGE);
                Vec3 away = e.position().subtract(ring.center()).multiply(1, 0, 1);
                away = away.lengthSqr() < 1e-4 ? Vec3.ZERO : away.normalize();
                e.setDeltaMovement(e.getDeltaMovement().add(away.x * 0.7, 0.55, away.z * 0.7));
                e.hurtMarked = true;
            }
        }
    }

    /** Цепь Порога: цепь из руки к цели — притянуть к себе, Замедление. */
    public void chain(ServerLevel level, LivingEntity target) {
        Vec3 from = position().add(0, getBbHeight() * 0.55, 0);
        Fx.send(level, Fx.Kind.RAY, from, target.getBoundingBox().getCenter().subtract(from), 0x6A4A8A, 0.7f);
        Vec3 to = position().subtract(target.position()).multiply(1, 0, 1);
        if (to.lengthSqr() > 1e-3) target.setDeltaMovement(to.normalize().scale(Math.min(1.6, 0.4 + to.length() * 0.12)).add(0, 0.35, 0));
        target.hurtMarked = true;
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
        level.playSound(null, blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.HOSTILE, 1.6f, 0.5f);
        level.playSound(null, target.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.HOSTILE, 1.6f, 0.6f);
        if (target instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.guardian_chain"), true);
    }

    /** Луч из ядра (фаза 2): Страж поворачивается на месте, луч низко над полом обходит арену. */
    public void startSweep(ServerLevel level) {
        sweepAge = 0;
        sweepStart = getYRot();
        sweepHit.clear();
        getNavigation().stop();
        BossAnims.play(this, "sweep");
        level.playSound(null, blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.6f, 0.5f);
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.guardian_sweep"), true);
    }

    public boolean sweeping() {
        return sweepAge >= 0;
    }

    private void tickSweep(ServerLevel level) {
        if (sweepAge < 0) return;
        if (sweepAge > BossMath.SWEEP_TICKS) {
            sweepAge = -1;
            return;
        }
        float yaw = (float) (sweepStart + BossMath.sweepAngle(sweepAge));
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        setDeltaMovement(Vec3.ZERO);
        double floor = Math.floor(getY() + 0.01);
        Vec3 dir = Vec3.directionFromRotation(0f, yaw);
        Vec3 from = new Vec3(getX(), floor + 0.6, getZ()).add(dir.scale(0.8));
        if (sweepAge % 2 == 0) Fx.send(level, Fx.Kind.RAY, from, dir.scale(BossMath.SWEEP_LENGTH), VIOLET, 1.4f);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.SWEEP_LENGTH, 2, BossMath.SWEEP_LENGTH), this::foe)) {
            if (sweepHit.contains(e.getUUID())) continue;
            if (!BossMath.inSweep(e.getX() - getX(), e.getZ() - getZ(), yaw, e.getY() - floor)) continue;
            sweepHit.add(e.getUUID());
            e.hurt(damageSources().indirectMagic(this, this), BossMath.SWEEP_DAMAGE);
            e.knockback(0.8, -dir.z, dir.x);
            e.hurtMarked = true;
        }
        sweepAge++;
    }

    /** Обвал (фаза 3): метки у игроков (и одна-две наугад), через секунду падают камни. */
    public int rockfall(ServerLevel level) {
        List<Vec3> spots = new ArrayList<>();
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.LEASH, 6, BossMath.LEASH), this::foe)) {
            if (spots.size() >= BossMath.ROCKFALL_COUNT) break;
            spots.add(new Vec3(p.getX(), Math.floor(p.getY() + 0.01), p.getZ()));
        }
        while (spots.size() < BossMath.ROCKFALL_COUNT) {
            double a = random.nextDouble() * Math.PI * 2, r = 2 + random.nextDouble() * 8;
            Vec3 c = Vec3.atBottomCenterOf(home());
            spots.add(new Vec3(c.x + Math.cos(a) * r, c.y, c.z + Math.sin(a) * r));
        }
        for (Vec3 s : spots) {
            rocks.add(new Rock(s, tickCount + BossMath.ROCKFALL_WARN));
            Fx.circle(level, s.add(0, 0.08, 0), new Vec3(0, 1, 0), 0x8A7A64, (float) BossMath.ROCKFALL_RADIUS);
        }
        level.playSound(null, blockPosition(), SoundEvents.POINTED_DRIPSTONE_FALL, SoundSource.HOSTILE, 2f, 0.5f);
        return spots.size();
    }

    private void tickRocks(ServerLevel level) {
        for (Iterator<Rock> it = rocks.iterator(); it.hasNext(); ) {
            Rock rock = it.next();
            if (tickCount < rock.due()) {
                if ((rock.due() - tickCount) % 5 == 0) {
                    level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, Blocks.DEEPSLATE.defaultBlockState()),
                            rock.at().x, rock.at().y + 6, rock.at().z, 6, 0.6, 0.2, 0.6, 0);
                }
                continue;
            }
            it.remove();
            Vec3 at = rock.at();
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(BossMath.ROCKFALL_RADIUS, 2.5, BossMath.ROCKFALL_RADIUS), this::foe)) {
                if (Math.hypot(e.getX() - at.x, e.getZ() - at.z) > BossMath.ROCKFALL_RADIUS + 0.3) continue;
                e.hurt(damageSources().mobAttack(this), BossMath.ROCKFALL_DAMAGE);
            }
            Fx.send(level, Fx.Kind.QUAKE, at, Vec3.ZERO, 0x8A7A64, 1.2f);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()), at.x, at.y + 0.5, at.z,
                    40, 0.6, 0.4, 0.6, 0.2);
            level.playSound(null, BlockPos.containing(at), SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 2f, 0.6f);
            level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.6f, 1.4f);
        }
    }

    /** Меток обвала сейчас (для тестов и отладки). */
    public int rocks() {
        return rocks.size();
    }

    /** Связь привратников — видна: лучи от них к ядру Стража. */
    private void tickLinks(ServerLevel level) {
        Vec3 core = position().add(0, getBbHeight() * 0.5, 0);
        for (ThresholdSentinel s : linked()) {
            Vec3 from = s.position().add(0, s.getBbHeight() * 0.6, 0);
            Fx.send(level, Fx.Kind.RAY, from, core.subtract(from), 0x9A6CE0, 0.35f);
        }
    }

    private void tickRunes(ServerLevel level) {
        for (var it = runes.iterator(); it.hasNext(); ) {
            long[] r = it.next();
            BlockPos p = BlockPos.of(r[0]);
            int age = (int) r[1]++;
            if (age < BossMath.RUNE_WARN) {
                if (age % 5 == 0) level.sendParticles(Reg.CORRUPTION_PARTICLE.get(), p.getX() + 0.5, p.getY() + 0.2, p.getZ() + 0.5, 6, 0.4, 0.05, 0.4, 0);
            } else if (age < BossMath.RUNE_WARN + BossMath.RUNE_BURN) {
                if (age % 4 == 0) level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.getX() + 0.5, p.getY() + 0.3, p.getZ() + 0.5, 8, 0.5, 0.2, 0.5, 0.01);
                if ((age - BossMath.RUNE_WARN) % 20 == 0) burnRune(level, p);
            } else {
                it.remove();
            }
        }
    }

    /** Стоящий на горящей руне получает урон (19.1, фаза 2). */
    public int burnRune(ServerLevel level, BlockPos rune) {
        int hit = 0;
        AABB box = new AABB(rune).inflate(BossMath.RUNE_SIZE - 0.5, 1, BossMath.RUNE_SIZE - 0.5).expandTowards(0, 1, 0);
        for (Player p : level.getEntitiesOfClass(Player.class, box, p -> !p.isSpectator() && !p.getAbilities().invulnerable)) {
            if (p.hurt(damageSources().magic(), BossMath.RUNE_DAMAGE)) hit++;
        }
        return hit;
    }

    private void dash(ServerLevel level, LivingEntity target) {
        Vec3 dir = target.position().subtract(position()).normalize();
        setDeltaMovement(dir.x * 1.6, 0.3, dir.z * 1.6);
        hurtMarked = true;
        swingArms();
        BossAnims.play(this, "dash");
        Fx.send(level, Fx.Kind.DUST, position(), 0x5E5866, 1f);
        level.playSound(null, blockPosition(), SoundEvents.RAVAGER_ROAR, SoundSource.HOSTILE, 1f, 0.8f);
    }

    /** Без игроков — бой сбрасывается: полное здоровье, фаза 1, якоря, руны, волны и метки убраны, доспех на месте. */
    public void reset(ServerLevel level) {
        idle = 0;
        setPhase(1);
        summonedFirst = summonedSecond = false;
        for (UUID id : anchors) if (level.getEntity(id) instanceof RuneAnchor a) a.discard();
        anchors.clear();
        runes.clear();
        rings.clear();
        rocks.clear();
        sweepAge = -1;
        AttributeInstance speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(RAGE_ID);
        AttributeInstance armor = getAttribute(Attributes.ARMOR);
        if (armor != null) armor.removeModifier(SHED_ID);
        setHealth(getMaxHealth());
    }

    // ---------- Урон и смерть ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL)) return false;
        if (!level().isClientSide && shielded() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (level() instanceof ServerLevel level && source.getEntity() instanceof Player) {
                level.sendParticles(Reg.ESSENCE_PARTICLE.get(), getX(), getY() + 1.5, getZ(), 10, 0.6, 0.8, 0.6, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 1f, 0.6f);
            }
            return false;
        }
        if (!level().isClientSide && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            int n = linked().size();
            if (n > 0) {
                amount *= BossMath.linkFactor(n);
                if (level() instanceof ServerLevel level) {
                    level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), (200 << 24) | 0x9A6CE0), getX(), getY() + 2, getZ(), 6, 0.6, 0.6, 0.6, 0.02);
                }
            }
        }
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (!wasAlive || echo || !(level() instanceof ServerLevel level)) return;
        spawnAtLocation(new ItemStack(Reg.THRESHOLD_HEART.get()));
        Set<ServerPlayer> winners = new HashSet<>(bar.getPlayers());
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (p instanceof ServerPlayer sp) winners.add(sp);
        }
        for (ServerPlayer p : winners) reward(p);
        for (UUID id : anchors) if (level.getEntity(id) instanceof RuneAnchor a) a.discard();
        for (ThresholdSentinel s : level.getEntitiesOfClass(ThresholdSentinel.class, new AABB(home()).inflate(32))) s.kill();
        if (core != null && level.getBlockEntity(core) instanceof ThresholdCoreBlockEntity be) be.defeated();
    }

    /** Награда (19.1): +20 Теории и запись «Порог пройден» (с её наградами). */
    public static void reward(ServerPlayer player) {
        var k = arcanum.research.PlayerKnowledge.of(player);
        k.addPoints(arcanum.research.Scanning.BASICS, arcanum.research.PlayerKnowledge.THEORY, BossMath.REWARD_THEORY);
        arcanum.research.ResearchLogic.grant(player, PASSED);
        arcanum.warp.Warp.bossReward(player, arcanum.warp.logic.WarpMath.BOSS_PERMANENT_THRESHOLD, 0);
        player.displayClientMessage(Component.translatable("message.arcanum.guardian_defeated", BossMath.REWARD_THEORY), false);
        arcanum.core.Net.syncKnowledge(player);
    }

    // ---------- Полоса здоровья, анимация, звуки ----------

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        bar.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        bar.removePlayer(player);
    }

    @Override
    public void setCustomName(@Nullable Component name) {
        super.setCustomName(name);
        bar.setName(getDisplayName());
    }

    public ServerBossEvent bar() {
        return bar;
    }

    public void swingArms() {
        attackAnim = 10;
        level().broadcastEntityEvent(this, (byte) 4);
    }

    @Override
    public boolean doHurtTarget(Entity entity) {
        if (sweeping()) return false;
        swingArms();
        BossAnims.play(this, "attack");
        return super.doHurtTarget(entity);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 4) attackAnim = 10;
        else super.handleEntityEvent(id);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (attackAnim > 0) attackAnim--;
        if (level().isClientSide && isAlive() && random.nextInt(shed() ? 2 : 4) == 0) {
            // ядро тлеет: искры из груди; без доспеха — сильнее
            Vec3 f = Vec3.directionFromRotation(0f, yBodyRot);
            level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (170 << 24) | VIOLET), getX() + f.x * 1.1,
                    getY() + getBbHeight() * 0.48, getZ() + f.z * 1.1, f.x * 0.02, 0.02, f.z * 0.02);
        }
    }

    @Override
    public int attackAnimationTick() {
        return attackAnim;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return !echo;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.IRON_GOLEM_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.5f;
    }

    // ---------- Сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        if (core != null) tag.put("Core", NbtUtils.writeBlockPos(core));
        tag.putBoolean("Scaled", scaled);
        tag.putInt("Phase", phase);
        tag.putBoolean("Echo", echo);
        tag.putBoolean("SummonedFirst", summonedFirst);
        tag.putBoolean("SummonedSecond", summonedSecond);
        ListTag list = new ListTag();
        for (UUID id : anchors) list.add(NbtUtils.createUUID(id));
        tag.put("Anchors", list);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        core = NbtUtils.readBlockPos(tag, "Core").orElse(null);
        scaled = tag.getBoolean("Scaled");
        setPhase(Math.max(1, tag.getInt("Phase")));
        echo = tag.getBoolean("Echo");
        summonedFirst = tag.getBoolean("SummonedFirst");
        summonedSecond = tag.getBoolean("SummonedSecond");
        anchors.clear();
        for (Tag t : tag.getList("Anchors", Tag.TAG_INT_ARRAY)) anchors.add(NbtUtils.loadUUID(t));
        if (hasCustomName()) bar.setName(getDisplayName());
    }
}
