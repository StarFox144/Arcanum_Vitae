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
import arcanum.staff.ElementSigils;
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
import java.util.function.Consumer;

/**
 * Страж Порога (19.1; переработан в п. 4.86): живые врата — каменный исполин с аркой портала за спиной, ядром в груди
 * и парящими плитами доспеха. Босс тира 3 и вход в тир 4. 360 HP, +50 % за каждого лишнего игрока рядом.
 * <ul>
 *   <li>всегда: тяжёлый удар руками; <b>привратники</b> (по двое, на 100 % и 80 %, выходят из порталов) через связь
 *       забирают по 25 % урона. Большие удары (п. 4.94) не наслаиваются — раз в 3 сек Страж выбирает один:
 *       <b>ударная волна</b> — кольцо по полу (перепрыгни); <b>Цепь Порога</b> — дальнего притягивает к себе;
 *       <b>разлом</b> — к цели бежит трещина, из неё растут шипы с кристаллами (уйди в сторону); <b>валун</b> — глыба
 *       из пола летит по дуге на метку; <b>шаг сквозь Врата</b> — уходит в арку и выходит из портала за спиной цели
 *       с ударом;</li>
 *   <li>фаза 2 (60 %): Врата раскрываются — луч в небо и волна; 4 кристалла-якоря — пока цел хоть один, Страж
 *       неуязвим (лучи от них к нему); руны арены жгут; <b>луч из ядра</b> низко над полом обходит арену за 3 сек
 *       (перепрыгни), каждый второй раз — два луча навстречу; из больших — разлом и валун;</li>
 *   <li>фаза 3 (25 %): доспех взрывается — плиты падают по арене (броня −8), ярость (+50 % скорости), рывки, волна —
 *       двойная, разлом — тремя трещинами, <b>обвал</b> — камни на метки у игроков, <b>прыжок</b> — по высокой дуге на
 *       метку у цели, венец шипов и волна, <b>залп плит</b> — пять плит доспеха в игроков.</li>
 * </ul>
 * Дроп — Сердце Порога, +20 Теории и запись «Порог пройден».
 */
public class ThresholdGuardian extends Monster implements Construct, Echo, BossStage.Staged, GeoEntity {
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
    /** п. 4.94: держит валун над головой (для модели — кость boulder видна). */
    private static final EntityDataAccessor<Boolean> HOLD = SynchedEntityData.defineId(ThresholdGuardian.class, EntityDataSerializers.BOOLEAN);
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
    private int runeIn, dashIn = BossMath.DASH_INTERVAL, idle;
    private int chainAt = -1, sweepIn = 40, sweepAge = -1, rockIn = BossMath.ROCKFALL_INTERVAL / 2;
    private float sweepStart;
    /** п. 4.94: каждый второй луч фазы 2 — двойной (два луча навстречу, по полоборота). */
    private int sweeps;
    private boolean twinSweep;

    // ---------- п. 4.94: выбор больших ударов, отложенные удары, разлом, Врата, прыжок ----------

    /** Отложенный удар: на тике due — действие (замах уже виден в анимации). */
    private record Pending(int due, Consumer<ServerLevel> act) {}

    /** Трещина разлома: начало на полу, направление (yaw), тик, с которого растут шипы, где упёрлась, кого задела. */
    private static final class Fissure {
        final Vec3 start;
        final float yaw;
        final int grow;
        int stop = BossMath.FISSURE_LENGTH;
        final Set<UUID> hit = new HashSet<>();

        Fissure(Vec3 start, float yaw, int grow) {
            this.start = start;
            this.yaw = yaw;
            this.grow = grow;
        }
    }

    private final List<Pending> pending = new ArrayList<>();
    private final List<Fissure> fissures = new ArrayList<>();
    private int moveIn = BossMath.GUARDIAN_GAP / 2, busyUntil, rootedUntil, gateReadyAt;
    @Nullable
    private BossMath.GuardianMove lastMove;
    /** Портал, из которого выйдет Страж, и тик выхода. */
    @Nullable
    private Vec3 gateSpot;
    private int gateAt;
    /** Прыжок: откуда, куда, тики отрыва и приземления (leapStart < 0 — не прыгает). */
    private Vec3 leapFrom = Vec3.ZERO, leapTo = Vec3.ZERO;
    private int leapStart = -1, leapEnd;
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
        builder.define(ARRIVAL, 0);
        builder.define(HOLD, false);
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

    /** Держит валун над головой — от «вырвал из пола» до броска. */
    public boolean holding() {
        return entityData.get(HOLD);
    }

    /** Для отладочной сцены: показать валун в руках без броска. */
    public void setHolding(boolean hold) {
        entityData.set(HOLD, hold);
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
            stage.tick(level, this::arising);
            tickPending(level);
            tickRings(level);
            tickSweep(level);
            tickRocks(level);
            tickFissures(level);
            tickGate(level);
            tickLeap(level);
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
        if (tickCount < rootedUntil) getNavigation().stop();
        // п. 4.94: большие удары по очереди — замах виден заранее, кадр удара анимации совпадает с ударом (п. 4.50)
        if (moveIn > 0) moveIn--;
        if (moveIn <= 0 && target != null && free()) {
            moveIn = phase == 3 ? BossMath.GUARDIAN_GAP_RAGE : phase == 2 ? BossMath.GUARDIAN_GAP_SHIELD : BossMath.GUARDIAN_GAP;
            chooseMove(level, target);
        }
        if (tickCount == chainAt && chainTarget != null && level.getEntity(chainTarget) instanceof LivingEntity t && t.isAlive()) chain(level, t);
        if (phase == 2 && --runeIn <= 0) {
            runeIn = BossMath.RUNE_INTERVAL;
            int[] o = BossMath.runeOffset(random.nextInt(BossMath.RUNE_COUNT));
            runes.add(new long[]{home().offset(o[0], 0, o[1]).asLong(), 0});
        }
        if (phase == 2 && sweepAge < 0 && --sweepIn <= 0 && shielded()) {
            if (free()) {
                sweepIn = BossMath.SWEEP_INTERVAL;
                startSweep(level);
            } else {
                sweepIn = 10;
            }
        }
        if (phase == 3 && --dashIn <= 0 && target != null && free()) {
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
            openGates(level);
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
            burstArmor(level);
            announce(level, "message.arcanum.guardian_phase3");
        }
    }

    private void announce(ServerLevel level, String key) {
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable(key), true);
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.threshold_guardian.roar"), SoundSource.HOSTILE, 2f, 1f);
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
            Vec3 at = Footing.near(level, s, position(), position().add(Math.cos(a) * 3, 0, Math.sin(a) * 3)); // п. 4.120: не в колонну
            s.moveTo(at.x, at.y, at.z, random.nextFloat() * 360f, 0f);
            s.setPersistenceRequired();
            level.addFreshEntity(s);
            // п. 4.94: привратник выходит из портала на полу
            Fx.send(level, Fx.Kind.GATE, s.position().add(0, 0.02, 0), Vec3.ZERO, VIOLET, 1.3f);
            Fx.send(level, Fx.Kind.GATE, s.position().add(0, 0.02, 0), Vec3.ZERO, VIOLET, 1.2f); // TELEPORT рисует рунные круги со звездой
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
                Fx.send(level, Fx.Kind.GATE, a.position().add(0, 0.02, 0), Vec3.ZERO, VIOLET, 1.2f);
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
        target.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 50, 1));
        level.playSound(null, blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.HOSTILE, 1.6f, 0.5f);
        level.playSound(null, target.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.HOSTILE, 1.6f, 0.6f);
        if (target instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.guardian_chain"), true);
    }

    /** Луч из ядра (фаза 2): Страж поворачивается на месте, луч низко над полом обходит арену. */
    public void startSweep(ServerLevel level) {
        sweepAge = 0;
        sweepStart = getYRot();
        sweepHit.clear();
        twinSweep = ++sweeps % 2 == 0;
        busyUntil = Math.max(busyUntil, tickCount + BossMath.SWEEP_TICKS + 10);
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
        // двойной луч — два навстречу, каждый на полоборота (вместе — тот же полный круг)
        float yaw = (float) (sweepStart + BossMath.sweepAngle(sweepAge) * (twinSweep ? 0.5 : 1));
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        setDeltaMovement(Vec3.ZERO);
        double floor = Math.floor(getY() + 0.01);
        for (float beam : twinSweep ? new float[]{yaw, yaw + 180f} : new float[]{yaw}) {
            Vec3 dir = Vec3.directionFromRotation(0f, beam);
            Vec3 from = new Vec3(getX(), floor + 0.6, getZ()).add(dir.scale(0.8));
            if (sweepAge % 2 == 0) Fx.send(level, Fx.Kind.RAY, from, dir.scale(BossMath.SWEEP_LENGTH), VIOLET, 1.4f);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.SWEEP_LENGTH, 2, BossMath.SWEEP_LENGTH), this::foe)) {
                if (sweepHit.contains(e.getUUID())) continue;
                if (!BossMath.inSweep(e.getX() - getX(), e.getZ() - getZ(), beam, e.getY() - floor)) continue;
                sweepHit.add(e.getUUID());
                e.hurt(damageSources().indirectMagic(this, this), BossMath.SWEEP_DAMAGE);
                e.knockback(0.8, -dir.z, dir.x);
                e.hurtMarked = true;
            }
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
            Fx.send(level, Fx.Kind.SHATTER, at, Vec3.ZERO, 0x8A7A64, (float) BossMath.ROCKFALL_RADIUS); // QUAKE рисует рунный круг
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
        // п. 4.94: щит фазы 2 виден — от каждого якоря к ядру тянется луч
        if (phase == 2) {
            for (UUID id : anchors) {
                if (!(level.getEntity(id) instanceof RuneAnchor a) || !a.isAlive()) continue;
                Vec3 from = a.position().add(0, 0.9, 0);
                Fx.send(level, Fx.Kind.RAY, from, core.subtract(from), 0xC090FF, 0.5f);
            }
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
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.threshold_guardian.roar"), SoundSource.HOSTILE, 1.2f, 1.15f);
    }

    // ---------- п. 4.94: выбор удара и новые удары ----------

    /** Свободен ли для нового большого удара: прошлый закончен, не прыгает, не во Вратах, луч не идёт. */
    public boolean free() {
        return tickCount >= busyUntil && leapStart < 0 && gateSpot == null && sweepAge < 0;
    }

    private void later(int ticks, Consumer<ServerLevel> act) {
        pending.add(new Pending(tickCount + Math.max(0, ticks), act));
    }

    private void tickPending(ServerLevel level) {
        if (pending.isEmpty()) return;
        List<Pending> due = new ArrayList<>();
        for (Pending p : pending) if (p.due() <= tickCount) due.add(p);
        pending.removeAll(due);
        for (Pending p : due) if (isAlive()) p.act().accept(level);
    }

    /** Занят ударом ещё ticks тиков (и стоит на месте, если rooted). */
    private void busy(int ticks, boolean rooted) {
        busyUntil = Math.max(busyUntil, tickCount + ticks);
        if (rooted) rootedUntil = Math.max(rootedUntil, tickCount + ticks);
    }

    private Vec3 center() {
        return Vec3.atBottomCenterOf(home());
    }

    private double floorY() {
        return Math.floor(getY() + 0.01);
    }

    private void chooseMove(ServerLevel level, LivingEntity target) {
        double d = distanceTo(target);
        List<BossMath.GuardianMove> moves = new ArrayList<>(BossMath.guardianMoves(echo ? 1 : phase, d, hasLineOfSight(target),
                !echo && tickCount >= gateReadyAt));
        if (!onGround()) moves.removeIf(m -> m == BossMath.GuardianMove.SLAM || m == BossMath.GuardianMove.LEAP || m == BossMath.GuardianMove.GATE);
        if (moves.size() > 1) moves.remove(lastMove);
        if (moves.isEmpty()) return;
        perform(level, moves.get(random.nextInt(moves.size())), target);
    }

    /** Начать большой удар по цели — с анимацией замаха; сам удар — по её ключевому кадру. */
    public void perform(ServerLevel level, BossMath.GuardianMove move, LivingEntity target) {
        lastMove = move;
        switch (move) {
            case SLAM -> {
                BossAnims.play(this, "slam");
                int at = BossAnims.lead(this, 0.6);
                later(at, this::slam);
                busy(at + 12, false);
            }
            case CHAIN -> {
                BossAnims.play(this, "chain");
                chainAt = tickCount + BossMath.CHAIN_LEAD;
                chainTarget = target.getUUID();
                busy(BossMath.CHAIN_LEAD + 10, true);
            }
            case FISSURE -> {
                BossAnims.play(this, "fissure");
                int at = BossAnims.lead(this, 0.5);
                UUID id = target.getUUID();
                Vec3 aim = target.position();
                later(at, l -> fissure(l, l.getEntity(id) instanceof LivingEntity t && t.isAlive() ? t.position() : aim));
                busy(at + BossMath.FISSURE_WARN + 8, true);
            }
            case BOULDER -> {
                BossAnims.play(this, "throw");
                int release = BossAnims.lead(this, 1.05);
                later(BossAnims.lead(this, 0.3), l -> {
                    tear(l);
                    entityData.set(HOLD, true);
                });
                UUID id = target.getUUID();
                Vec3 aim = target.position();
                later(release, l -> {
                    entityData.set(HOLD, false);
                    throwBoulder(l, l.getEntity(id) instanceof LivingEntity t && t.isAlive() ? t.position() : aim);
                });
                busy(release + 12, true);
            }
            case GATE -> {
                double[] xz = BossMath.gateSpot(getX(), getZ(), target.getX(), target.getZ(), center().x, center().z);
                gateTo(level, Footing.near(level, this, position(), new Vec3(xz[0], Math.floor(target.getY() + 0.01), xz[1])));
            }
            case LEAP -> {
                double[] xz = BossMath.clampToArena(target.getX(), target.getZ(), center().x, center().z);
                leapTo(level, Footing.near(level, this, position(), new Vec3(xz[0], Math.floor(target.getY() + 0.01), xz[1])));
            }
            case VOLLEY -> {
                BossAnims.play(this, "volley");
                int first = BossAnims.lead(this, 0.4);
                for (int i = 0; i < BossMath.VOLLEY_COUNT; i++) {
                    int n = i;
                    later(first + i * BossMath.VOLLEY_GAP, l -> volleyPlate(l, n));
                }
                busy(first + BossMath.VOLLEY_COUNT * BossMath.VOLLEY_GAP + 10, true);
            }
        }
    }

    /**
     * Разлом: топот — к точке aim по полу бежит трещина (в ярости — три веером), через FISSURE_WARN тиков из неё по
     * блоку за тик растут шипы. Возвращает число трещин.
     */
    public int fissure(ServerLevel level, Vec3 aim) {
        double floor = floorY();
        float yaw = (float) Math.toDegrees(Math.atan2(-(aim.x - getX()), aim.z - getZ()));
        int lanes = 0;
        for (double off : BossMath.fissureLanes(echo ? 1 : phase)) {
            float y = (float) (yaw + off);
            Vec3 dir = Vec3.directionFromRotation(0f, y);
            fissures.add(new Fissure(new Vec3(getX(), floor, getZ()).add(dir.scale(1.0)), y, tickCount + BossMath.FISSURE_WARN));
            lanes++;
        }
        swingArms();
        Fx.send(level, Fx.Kind.DUST, position(), VIOLET, 1.2f);
        level.playSound(null, blockPosition(), SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.WARDEN_DIG, SoundSource.HOSTILE, 1.4f, 0.7f);
        return lanes;
    }

    /** Трещин разлома сейчас (для тестов и отладки). */
    public int fissures() {
        return fissures.size();
    }

    private void tickFissures(ServerLevel level) {
        for (Iterator<Fissure> it = fissures.iterator(); it.hasNext(); ) {
            Fissure f = it.next();
            int age = tickCount - f.grow;
            Vec3 dir = Vec3.directionFromRotation(0f, f.yaw);
            if (age < 0) {
                if (age % 4 == 0) Fx.send(level, Fx.Kind.FISSURE, f.start.add(0, 0.02, 0), dir.scale(f.stop), VIOLET, 1f);
                if (age == -BossMath.FISSURE_WARN + 1) {
                    // трещина упирается в стену или колонну — дальше не растёт
                    for (int k = 1; k <= BossMath.FISSURE_LENGTH; k++) {
                        Vec3 p = f.start.add(dir.scale(k));
                        BlockPos at = BlockPos.containing(p.x, f.start.y + 0.5, p.z);
                        var shape = level.getBlockState(at).getCollisionShape(level, at); // мох-ковёр — не преграда
                        if (!shape.isEmpty() && shape.max(net.minecraft.core.Direction.Axis.Y) > 0.5 || level.getBlockState(at.below()).isAir()) {
                            f.stop = k - 1;
                            break;
                        }
                    }
                }
                continue;
            }
            if (age > f.stop + 1) {
                it.remove();
                continue;
            }
            if (age >= 1 && age <= f.stop) {
                Vec3 p = f.start.add(dir.scale(age));
                double j = (random.nextDouble() - 0.5) * 0.5;
                // гребень: крупный шип по оси и через шаг — шип поменьше сбоку (п. 4.94: мелкие терялись на арене)
                ElementSigils.raiseSpike(level, p.x - dir.z * j, f.start.y, p.z + dir.x * j, 1.5f + random.nextFloat() * 0.45f + age * 0.02f,
                        (age % 3 == 0 ? Blocks.COBBLED_DEEPSLATE : Blocks.DEEPSLATE).defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState(), 22);
                if (age % 2 == 0) {
                    double side = (age % 4 == 0 ? 0.85 : -0.85) + j;
                    ElementSigils.raiseSpike(level, p.x - dir.z * side, f.start.y, p.z + dir.x * side, 0.95f + random.nextFloat() * 0.3f,
                            Blocks.TUFF.defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState(), 18);
                }
                if (age % 2 == 1) {
                    BlockPos at = BlockPos.containing(p);
                    level.playSound(null, at, SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.HOSTILE, 1.4f, 0.6f + random.nextFloat() * 0.3f);
                    level.playSound(null, at, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1f, 0.7f);
                }
            }
            double reach = Math.min(age, f.stop);
            AABB box = new AABB(f.start, f.start.add(dir.scale(reach))).inflate(1.5, 2.5, 1.5);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, this::foe)) {
                if (f.hit.contains(e.getUUID()) || e.getY() - f.start.y > 2.2) continue;
                if (!BossMath.onFissure(e.getX() - f.start.x, e.getZ() - f.start.z, f.yaw, reach)) continue;
                f.hit.add(e.getUUID());
                e.hurt(damageSources().mobAttack(this), BossMath.FISSURE_DAMAGE);
                e.setDeltaMovement(e.getDeltaMovement().add(dir.x * 0.2, 0.75, dir.z * 0.2));
                e.hurtMarked = true;
            }
        }
    }

    /** Вырвать глыбу из пола (кадр анимации «бросок»): крошки и пыль у рук, треск. */
    private void tear(ServerLevel level) {
        Vec3 f = Vec3.directionFromRotation(0f, yBodyRot);
        Vec3 at = new Vec3(getX() + f.x * 1.4, floorY(), getZ() + f.z * 1.4);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()), at.x, at.y + 0.3, at.z,
                40, 0.6, 0.2, 0.6, 0.2);
        Fx.send(level, Fx.Kind.DUST, at, VIOLET, 1f);
        level.playSound(null, BlockPos.containing(at), SoundEvents.DEEPSLATE_TILES_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, BlockPos.containing(at), SoundEvents.ROOTED_DIRT_BREAK, SoundSource.HOSTILE, 1.5f, 0.6f);
    }

    /** Валун: из-над головы по дуге на точку aim (в пределах арены); там всё время полёта видна метка. */
    public GuardianBoulder throwBoulder(ServerLevel level, Vec3 aim) {
        double[] xz = BossMath.clampToArena(aim.x, aim.z, center().x, center().z);
        Vec3 to = new Vec3(xz[0], Math.floor(aim.y + 0.01), xz[1]);
        Vec3 f = Vec3.directionFromRotation(0f, yBodyRot);
        Vec3 from = position().add(f.x * 0.6, getBbHeight() + 0.9, f.z * 0.6);
        swingArms();
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.threshold_guardian.roar"), SoundSource.HOSTILE, 1.4f, 1.05f);
        level.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.5f, 0.5f);
        return GuardianBoulder.launch(level, this, from, to, BossMath.BOULDER_FLIGHT, BossMath.BOULDER_ARC, false);
    }

    /**
     * Шаг сквозь Врата: арка за спиной вспыхивает, Страж уходит в неё (неуязвим), в точке spot открывается портал;
     * через анимацию «уход» он выходит оттуда и бьёт (8 урона в 3 блока, волна по полу).
     */
    public void gateTo(ServerLevel level, Vec3 spot) {
        gateReadyAt = tickCount + BossMath.GATE_COOLDOWN;
        BossAnims.play(this, "gate");
        gateSpot = spot;
        gateAt = tickCount + BossAnims.lead(this, 1.2);
        getNavigation().stop();
        busy(gateAt - tickCount + BossAnims.lead(this, 0.55) + 12, true);
        level.playSound(null, blockPosition(), SoundEvents.PORTAL_TRIGGER, SoundSource.HOSTILE, 1.2f, 0.6f);
        level.playSound(null, BlockPos.containing(spot), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE, 1.6f, 0.5f);
    }

    /** Ушёл во Врата и ещё не вышел. */
    public boolean inGate() {
        return gateSpot != null && tickCount >= gateAt - 10;
    }

    private void tickGate(ServerLevel level) {
        if (gateSpot == null) return;
        if (tickCount < gateAt) {
            setDeltaMovement(0, getDeltaMovement().y, 0);
            if ((gateAt - tickCount) % 4 == 0) {
                Fx.send(level, Fx.Kind.GATE, gateSpot.add(0, 0.02, 0), Vec3.ZERO, VIOLET, (float) BossMath.GATE_RADIUS);
                Fx.send(level, Fx.Kind.GATE, new Vec3(getX(), floorY() + 0.02, getZ()), Vec3.ZERO, VIOLET, 1.8f);
            }
            return;
        }
        Vec3 spot = gateSpot;
        gateSpot = null;
        Fx.send(level, Fx.Kind.GATE, position().add(0, 0.02, 0), Vec3.ZERO, VIOLET, 1.5f);
        teleportTo(spot.x, spot.y, spot.z);
        getNavigation().stop();
        Fx.send(level, Fx.Kind.GATE, spot.add(0, 0.02, 0), Vec3.ZERO, VIOLET, (float) BossMath.GATE_RADIUS + 0.5f);
        level.playSound(null, BlockPos.containing(spot), SoundEvents.PORTAL_TRAVEL, SoundSource.HOSTILE, 0.6f, 0.7f);
        BossAnims.play(this, "emerge");
        later(BossAnims.lead(this, 0.55), this::gateStrike);
    }

    /** Выход из Врат: удар о пол — 8 урона в 3 блока с отбросом и волна по полу. */
    private void gateStrike(ServerLevel level) {
        Vec3 c = new Vec3(getX(), floorY(), getZ());
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(BossMath.GATE_RADIUS + 0.5, 3, BossMath.GATE_RADIUS + 0.5), this::foe)) {
            if (Math.hypot(e.getX() - c.x, e.getZ() - c.z) > BossMath.GATE_RADIUS + 0.3) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.GATE_DAMAGE);
            Vec3 away = e.position().subtract(c).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.ZERO : away.normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(away.x * 0.9, 0.6, away.z * 0.9));
            e.hurtMarked = true;
        }
        rings.add(new Ring(c, tickCount, new HashSet<>()));
        Fx.send(level, Fx.Kind.SLAM, position(), VIOLET, 1.1f);
        Fx.send(level, Fx.Kind.SHATTER, c, Vec3.ZERO, VIOLET, (float) BossMath.GATE_RADIUS);
        swingArms();
        level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 1.6f, 0.8f);
    }

    /**
     * Прыжок (фаза 3): присед — по высокой дуге на точку spot (метка видна весь прыжок) — удар: 12 урона в 4 блока,
     * отброс, венец шипов и волна по полу.
     */
    public void leapTo(ServerLevel level, Vec3 spot) {
        BossAnims.play(this, "leap");
        int launch = BossAnims.lead(this, 0.6), land = BossAnims.lead(this, 1.6);
        leapTo = spot;
        leapStart = tickCount + launch;
        leapEnd = tickCount + land;
        getNavigation().stop();
        busy(land + 14, true);
        Fx.send(level, Fx.Kind.AIM, spot.add(0, 0.02, 0), Vec3.ZERO, VIOLET, (float) BossMath.LEAP_RADIUS);
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.threshold_guardian.roar"), SoundSource.HOSTILE, 1.6f, 0.92f);
    }

    /** В прыжке (от замаха до приземления). */
    public boolean leaping() {
        return leapStart >= 0;
    }

    private void tickLeap(ServerLevel level) {
        if (leapStart < 0) return;
        if ((leapEnd - tickCount) % 4 == 0) Fx.send(level, Fx.Kind.AIM, leapTo.add(0, 0.02, 0), Vec3.ZERO, VIOLET, (float) BossMath.LEAP_RADIUS);
        if (tickCount < leapStart) {
            setDeltaMovement(0, getDeltaMovement().y, 0);
            return;
        }
        if (tickCount == leapStart) {
            leapFrom = position();
            setNoGravity(true);
            Fx.send(level, Fx.Kind.SHATTER, new Vec3(getX(), floorY(), getZ()), Vec3.ZERO, 0x9A8A74, 1.6f);
            level.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 0.8f, 1.2f);
        }
        double t = (double) (tickCount - leapStart) / Math.max(1, leapEnd - leapStart);
        Vec3 p = leapFrom.lerp(leapTo, Math.min(1, t)).add(0, BossMath.arc(t, BossMath.LEAP_HEIGHT), 0);
        setPos(p.x, p.y, p.z);
        setDeltaMovement(Vec3.ZERO);
        if (t < 1) return;
        leapStart = -1;
        setNoGravity(false);
        land(level);
    }

    private void land(ServerLevel level) {
        Vec3 c = new Vec3(getX(), floorY(), getZ());
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(BossMath.LEAP_RADIUS + 0.5, 3, BossMath.LEAP_RADIUS + 0.5), this::foe)) {
            if (Math.hypot(e.getX() - c.x, e.getZ() - c.z) > BossMath.LEAP_RADIUS + 0.3) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.LEAP_DAMAGE);
            Vec3 away = e.position().subtract(c).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.ZERO : away.normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(away.x * 1.1, 0.7, away.z * 1.1));
            e.hurtMarked = true;
        }
        // венец шипов вокруг места удара и волна по полу
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * 2 * i / 12 + random.nextDouble() * 0.2;
            double r = BossMath.LEAP_CROWN + (random.nextDouble() - 0.5) * 0.4;
            ElementSigils.raiseSpike(level, c.x + Math.cos(a) * r, c.y, c.z + Math.sin(a) * r, 1.2f + random.nextFloat() * 0.4f,
                    Blocks.DEEPSLATE.defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState(), 26);
        }
        rings.add(new Ring(c, tickCount + 4, new HashSet<>()));
        swingArms();
        Fx.send(level, Fx.Kind.SLAM, position(), VIOLET, 1.4f);
        Fx.send(level, Fx.Kind.SHATTER, c, Vec3.ZERO, VIOLET, (float) BossMath.LEAP_RADIUS);
        level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 2f, 0.7f);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.4f, 0.6f);
    }

    /** Плита залпа n: в игрока по очереди (с упреждением), из кольца над плечами. */
    private void volleyPlate(ServerLevel level, int n) {
        List<Player> foes = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.LEASH, 8, BossMath.LEASH), this::foe);
        LivingEntity t = foes.isEmpty() ? getTarget() : foes.get(n % foes.size());
        if (t == null) return;
        Vec3 aim = t.position().add(t.getDeltaMovement().multiply(1, 0, 1).scale(BossMath.PLATE_FLIGHT * 0.6));
        launchPlate(level, aim, n);
    }

    /** Плита доспеха летит из кольца над плечами (место n из пяти) на точку aim (в пределах арены). */
    public GuardianBoulder launchPlate(ServerLevel level, Vec3 aim, int n) {
        double[] xz = BossMath.clampToArena(aim.x, aim.z, center().x, center().z);
        Vec3 to = new Vec3(xz[0], Math.floor(aim.y + 0.01), xz[1]);
        double a = Math.toRadians(yBodyRot) + Math.PI * 2 * n / BossMath.VOLLEY_COUNT;
        Vec3 from = position().add(Math.cos(a) * 2.0, getBbHeight() * 0.85, Math.sin(a) * 2.0);
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_THROW.value(), SoundSource.HOSTILE, 1.2f, 0.5f);
        return GuardianBoulder.launch(level, this, from, to, BossMath.PLATE_FLIGHT, BossMath.PLATE_ARC, true);
    }

    /** Фаза 2: Врата раскрываются — луч из ядра в небо, вспышка, волна по полу отбрасывает всех. */
    private void openGates(ServerLevel level) {
        Vec3 core = position().add(0, getBbHeight() * 0.55, 0);
        for (int i = 0; i < 4; i++) later(i * 5, l -> Fx.send(l, Fx.Kind.RAY, core, new Vec3(0, 16, 0), 0xC090FF, 1.8f));
        Fx.send(level, Fx.Kind.GATE, new Vec3(getX(), floorY() + 0.02, getZ()), Vec3.ZERO, VIOLET, 4f);
        rings.add(new Ring(new Vec3(getX(), floorY(), getZ()), tickCount + 6, new HashSet<>()));
        level.playSound(null, blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 2f, 0.5f);
    }

    /** Фаза 3: доспех взрывается — восемь плит разлетаются по арене и падают на метки. */
    private void burstArmor(ServerLevel level) {
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * (i + random.nextDouble() * 0.5) / 8, r = 5 + random.nextDouble() * 4;
            Vec3 c = center();
            Vec3 to = new Vec3(getX() + Math.cos(a) * r, floorY(), getZ() + Math.sin(a) * r);
            double[] xz = BossMath.clampToArena(to.x, to.z, c.x, c.z);
            Vec3 from = position().add(Math.cos(a) * 1.2, getBbHeight() * 0.6, Math.sin(a) * 1.2);
            GuardianBoulder.launch(level, this, from, new Vec3(xz[0], to.y, xz[1]), BossMath.PLATE_FLIGHT + 4, 3.5, true);
        }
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
        pending.clear();
        fissures.clear();
        entityData.set(HOLD, false);
        gateSpot = null;
        if (leapStart >= 0) setNoGravity(false);
        leapStart = -1;
        busyUntil = rootedUntil = 0;
        moveIn = BossMath.GUARDIAN_GAP / 2;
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
        // п. 4.94: ушёл во Врата — удары проходят сквозь пустоту
        if (inGate() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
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

    // ---------- появление и гибель по ступеням (п. 4.118) ----------

    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> ARRIVAL =
            net.minecraft.network.syncher.SynchedEntityData.defineId(ThresholdGuardian.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, () -> "threshold_guardian");

    /** Появиться на глазах у игроков: пока босс собирается, он неуязвим и не нападает. */
    public void arise() {
        arise(0);
    }

    /** То же, но сначала {@code wait} тиков босса ещё не видно. */
    public void arise(int wait) {
        stage.begin(wait);
    }

    @Override
    public int arrival() {
        return entityData.get(ARRIVAL);
    }

    @Override
    protected boolean isImmobile() {
        return super.isImmobile() || arising();
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return super.isInvulnerableTo(source) || arising() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean isPickable() {
        return super.isPickable() && !isDeadOrDying() && arrival() != 2;
    }

    @Override
    protected void tickDeath() {
        BossStage.tickDeath(this, "threshold_guardian", this::dying);
    }

    /** Середина груди — ядро. */
    private Vec3 corePos() {
        return position().add(0, getBbHeight() * 0.55, 0).add(Vec3.directionFromRotation(0, yBodyRot).scale(0.6));
    }

    /** Кадры появления: ядро загорается, камни встают в арку, встаёт — топнул и взревел. */
    private void arising(ServerLevel level, int t) {
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("threshold_guardian")));
        if (t == 0) level.playSound(null, blockPosition(), Reg.sfx("entity.threshold_guardian.arise"), SoundSource.HOSTILE, 2.2f, 1f);
        if (t == 11) {
            Fx.send(level, Fx.Kind.HIT, corePos(), Vec3.directionFromRotation(0, yBodyRot).scale(-1), VIOLET, 1.6f);
            BossStage.motes(level, corePos(), 0xD8A8FF, 24, 0.3, 0.05);
        }
        if (t >= 15 && t <= 35 && (t - 15) % 5 == 0) { // камень встал на место
            Vec3 back = position().add(0, getBbHeight() * 1.1, 0).subtract(Vec3.directionFromRotation(0, yBodyRot).scale(0.7));
            BossStage.motes(level, back, VIOLET, 10, 0.9, 0.03);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()), back.x, back.y, back.z, 10, 0.8, 0.4, 0.8, 0.05);
            level.playSound(null, blockPosition(), SoundEvents.DEEPSLATE_BRICKS_PLACE, SoundSource.HOSTILE, 1.6f, 0.55f + t * 0.008f);
        }
        if (t == 48) {
            Fx.send(level, Fx.Kind.SHATTER, position(), Vec3.ZERO, VIOLET, 2f);
            level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 1.2f, 0.9f);
        }
        if (t == 54) {
            level.playSound(null, blockPosition(), Reg.sfx("entity.threshold_guardian.roar"), SoundSource.HOSTILE, 2f, 1f);
            Fx.send(level, Fx.Kind.SLAM, position(), VIOLET, 1.1f);
        }
        if (t >= 48) sweepSnow(level, home(), (t - 48) * SNOW_WAVE, (t - 47) * SNOW_WAVE);
    }

    /** Блоков за тик проходит волна, что сметает снег: к концу появления (18 тиков) — до края амфитеатра. */
    private static final double SNOW_WAVE = 1.3;

    /**
     * «Порог» стоит в горах, и снег лежит на всём полу: рун и узора не видно (п. 4.120). Вставая, Страж топает — волна
     * от ядра сметает снег кольцом от {@code from} до {@code to} блоков; на верхушках колонн он остаётся. Возвращает,
     * сколько клеток очищено.
     */
    public static int sweepSnow(ServerLevel level, BlockPos center, double from, double to) {
        int n = 0, r = Mth.ceil(to);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < from || d >= to) continue;
            for (int dy = -1; dy <= 3; dy++) {
                p.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                if (!level.getBlockState(p).is(Blocks.SNOW)) continue;
                level.removeBlock(p, false);
                if (n++ % 3 != 0) continue;
                double out = d < 0.5 ? 0 : 0.35 / d;
                level.sendParticles(ParticleTypes.SNOWFLAKE, p.getX() + 0.5, p.getY() + 0.3, p.getZ() + 0.5, 0, dx * out, 0.22, dz * out, 1);
                level.sendParticles(ParticleTypes.CLOUD, p.getX() + 0.5, p.getY() + 0.2, p.getZ() + 0.5, 0, dx * out, 0.05, dz * out, 0.6);
            }
        }
        if (n > 0) level.playSound(null, center, SoundEvents.SNOW_BREAK, SoundSource.HOSTILE, 1.6f, 0.6f);
        return n;
    }

    /** Кадры гибели: колено и кулак в пол, арка осыпается по камню, второе колено — и Страж рушится грудой камней. */
    private void dying(ServerLevel level, int t) {
        Vec3 f = Vec3.directionFromRotation(0, yBodyRot);
        int fall = BossStage.at(2.35);
        if (t == 1) Fx.send(level, Fx.Kind.HIT, corePos(), f.scale(-1), VIOLET, 2f);
        if (t < fall && t % 4 == 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()), getX(), getY() + 2.4, getZ(), 6, 0.9, 1.0, 0.9, 0.02);
            BossStage.motes(level, corePos(), VIOLET, 3, 0.35, 0.04);
        }
        if (t == BossStage.at(0.6)) {
            Fx.send(level, Fx.Kind.SHATTER, position().add(f.scale(1.3)), Vec3.ZERO, VIOLET, 1.6f);
            level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 1f, 0.8f);
        }
        int first = BossStage.at(0.9);
        if (t >= first && t <= BossStage.at(2.0) && (t - first) % 4 == 0) { // камень арки упал
            double side = ((t - first) / 4 % 2 == 0 ? 1 : -1) * (0.6 + random.nextDouble() * 0.9);
            Vec3 at = position().subtract(f.scale(1.0)).add(-f.z * side, 0.15, f.x * side);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DEEPSLATE_TILES.defaultBlockState()), at.x, at.y, at.z, 14, 0.25, 0.1, 0.25, 0.1);
            BossStage.motes(level, at, VIOLET, 5, 0.25, 0.03);
            level.playSound(null, blockPosition(), SoundEvents.DEEPSLATE_BRICKS_BREAK, SoundSource.HOSTILE, 1.5f, 0.5f + random.nextFloat() * 0.2f);
        }
        if (t == BossStage.at(1.5)) {
            Fx.send(level, Fx.Kind.SHATTER, position(), Vec3.ZERO, VIOLET, 1.4f);
            level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 0.9f, 0.7f);
        }
        if (t == fall) {
            // п. 4.94: Врата гаснут — вспышка, обломки доспеха и арки разлетаются, пол вздрагивает
            BossStage.finale(level, this, 0xC860F0, 1.4f);
            Fx.send(level, Fx.Kind.SHATTER, position().add(f.scale(0.8)), Vec3.ZERO, VIOLET, 4f);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OBSIDIAN.defaultBlockState()), getX(), getY() + 1.2, getZ(), 60, 1.3, 0.8, 1.3, 0.25);
            level.playSound(null, blockPosition(), SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.HOSTILE, 2f, 0.5f);
        }
        if (t > fall && t % 2 == 0) BossStage.motes(level, position().add(0, 0.6, 0), 0xC090FF, 6, 1.1, 0.05);
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        BossStage.still(this);
        if (echo) return;
        spawnAtLocation(new ItemStack(Reg.THRESHOLD_HEART.get()));
        spawnAtLocation(new ItemStack(Reg.THRESHOLD_SPEAR.get())); // п. 4.112: трофей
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
        arcanum.core.Milestones.award(player, "guardian");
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
        if (sweeping() || inGate() || leaping()) return false;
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

    // голос (п. 4.101): свои звуки вместо голема и равагера — каменный рык с отзвуком тела, гул ядра, тяжкий шаг
    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.sfx("entity.threshold_guardian.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 160;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.threshold_guardian.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.threshold_guardian.death");
    }

    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        playSound(arcanum.core.Reg.sfx("entity.threshold_guardian.step"), 0.9f, 0.9f + random.nextFloat() * 0.2f);
    }

    @Override
    public float getVoicePitch() {
        return 0.95f + random.nextFloat() * 0.1f;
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
