package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.HiveMath;
import arcanum.boss.logic.HiveMath.Move;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.hive.HiveCenserBlock;
import arcanum.hive.HoneyFilmBlock;
import arcanum.hive.RoyalCellBlockEntity;
import arcanum.mob.HoneyGlob;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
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
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Королева Улья (п. 4.125) — босс обычного мира, до Порога. Спит в Королевской соте Великого улья в медовом лесу и просыпается
 * на подношение медового колокольчика. Парит над полом, держится в пяти-шести шагах от цели и бьёт по очереди:
 * <ul>
 *   <li><b>укол</b> жалом (яд), <b>веер жал</b>, <b>комья мёда</b> с липкими лужами, <b>пике</b> по метке с волной;</li>
 *   <li><b>зов роя</b> — стражи улья; <b>вихрь</b> крыльев, от которого спасают янтарные столбы; <b>танец сот</b> — пол горит
 *       ячейками, и всегда есть безопасная рядом;</li>
 *   <li>фаза 2 (60 %): <b>восковой покров</b> — урон вчетверо меньше, тает только в дыму дымарей, и тогда Королева падает
 *       оглушённая; фаза 3 (25 %): тройное пике, соты двумя волнами и <b>буря роя</b> — кольцо пчёл сжимается к середине.</li>
 * </ul>
 */
public class HiveQueen extends Monster implements ArenaBoss, BossStage.Staged, BossAnims.Posed, GeoEntity {
    public static final ResourceLocation PASSED = ArcanumMod.rl("basics/hive_queen");
    public static final int HONEY = 0xFFB62E, AMBER = 0xFF8A1E, WAX = 0xF6E2AC;
    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(HiveQueen.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ARRIVAL = SynchedEntityData.defineId(HiveQueen.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SHELL = SynchedEntityData.defineId(HiveQueen.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> STUNNED = SynchedEntityData.defineId(HiveQueen.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, () -> "hive_queen");
    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.hive_queen"), BossEvent.BossBarColor.RED,
            BossEvent.BossBarOverlay.NOTCHED_10);

    /** Отложенный удар: замах уже виден, на тике due — действие. */
    private record Pending(int due, Consumer<ServerLevel> act) {}

    private record Ring(Vec3 centre, int start, Set<UUID> hit) {}

    private final List<Pending> pending = new ArrayList<>();
    private final List<Ring> rings = new ArrayList<>();
    @Nullable
    private BlockPos home, cell;
    private boolean scaled;
    private int phase = 1, idle, busyUntil, moveIn = 40, stunUntil, melt, shellAt = -1;
    @Nullable
    private Move last;
    /** Подлетает для укола: до какого тика и к кому. */
    private int chaseUntil = -1;
    /** Пике: тик начала (−1 — нет), сколько осталось, откуда, метка на полу, куда бить обязательно (конец бури). */
    private int diveStart = -1, divesLeft;
    private Vec3 diveFrom = Vec3.ZERO, diveMark = Vec3.ZERO;
    @Nullable
    private Vec3 diveFixed;
    private double diveTop;
    private int galeFrom = -1, galeTo = -1, stormStart = -1;

    public HiveQueen(EntityType<? extends HiveQueen> type, Level level) {
        super(type, level);
        xpReward = 80;
        setPersistenceRequired();
        setNoGravity(true);
        bar.setPlayBossMusic(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, HiveMath.HEALTH).add(Attributes.ATTACK_DAMAGE, HiveMath.JAB_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.3).add(Attributes.FLYING_SPEED, 0.5).add(Attributes.ARMOR, 4).add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, 1);
        builder.define(ARRIVAL, 0);
        builder.define(SHELL, false);
        builder.define(STUNNED, false);
    }

    @Override
    protected void registerGoals() {
        targetSelector.addGoal(1, new HurtByTargetGoal(this, HiveGuard.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    // ---------- арена ----------

    @Override
    public BlockPos home() {
        if (home == null) home = blockPosition();
        return home;
    }

    /** Королевская сота, из которой вышла (null — призвана командой). */
    @Nullable
    @Override
    public BlockPos heart() {
        return cell;
    }

    @Override
    public void setArena(BlockPos home, @Nullable BlockPos cell) {
        this.home = home.immutable();
        this.cell = cell == null ? null : cell.immutable();
    }

    public int phase() {
        return level().isClientSide ? entityData.get(PHASE) : phase;
    }

    public boolean shell() {
        return entityData.get(SHELL);
    }

    public boolean stunned() {
        return entityData.get(STUNNED);
    }

    /** Для отладочной сцены и тестов. */
    public void setShell(boolean on) {
        entityData.set(SHELL, on);
        melt = 0;
        if (on) shellAt = -1;
    }

    private double floor() {
        return home().getY();
    }

    private Vec3 middle() {
        return Vec3.atBottomCenterOf(home());
    }

    // ---------- появление и гибель ----------

    /** Подняться из соты на глазах у игроков. */
    public void arise() {
        stage.begin(0);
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
        return super.isInvulnerableTo(source) || arising() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean isPickable() {
        return super.isPickable() && !isDeadOrDying();
    }

    private void arising(ServerLevel level, int t) {
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("hive_queen")));
        if (t == 0) level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.arise"), SoundSource.HOSTILE, 2.2f, 1f);
        if (t < 18 && t % 3 == 0) { // куколка бьётся под крышечкой
            BossStage.motes(level, position().add(0, 0.4, 0), HONEY, 3, 0.5, 0.02);
            level.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + 0.9, getZ(), 3, 0.5, 0.1, 0.5, 0);
        }
        if (t == 18) { // крышечка лопнула
            Fx.send(level, Fx.Kind.SPLASH, position().add(0, 0.5, 0), HONEY, 2.2f);
            Fx.send(level, Fx.Kind.GEYSER, position(), HONEY, 3.4f);
            level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_BREAK, SoundSource.HOSTILE, 2f, 0.6f);
        }
        if (t > 18 && t < 34) level.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + 1.6, getZ(), 5, 0.5, 0.8, 0.5, 0);
        if (t == 36) level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.wings"), SoundSource.HOSTILE, 1.8f, 0.9f);
        if (t == 44) BossStage.motes(level, position().add(0, 3, 0), 0xFFE9A0, 14, 0.4, 0.05); // венец раскрылся
        if (t == 52) {
            level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.roar"), SoundSource.HOSTILE, 2.2f, 1f);
            Fx.send(level, Fx.Kind.SHATTER, middle(), Vec3.ZERO, HONEY, 3f);
            BossStage.motes(level, position().add(0, 1.6, 0), HONEY, 40, 1.4, 0.09);
        }
    }

    @Override
    protected void tickDeath() {
        BossStage.tickDeath(this, "hive_queen", this::dying);
    }

    private void dying(ServerLevel level, int t) {
        if (t == 1) Fx.send(level, Fx.Kind.HIT, position().add(0, 1.6, 0), new Vec3(0, -1, 0), HONEY, 2f);
        if (t < BossStage.at(1.4) && t % 3 == 0) level.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + 1.4, getZ(), 4, 0.5, 0.8, 0.5, 0);
        if (t == BossStage.at(0.95)) level.playSound(null, blockPosition(), SoundEvents.AMETHYST_CLUSTER_FALL, SoundSource.HOSTILE, 1.6f, 0.6f);
        if (t == BossStage.at(1.4)) { // упала
            Fx.send(level, Fx.Kind.SHATTER, position(), Vec3.ZERO, HONEY, 2f);
            level.playSound(null, blockPosition(), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 0.8f, 1.1f);
        }
        if (t > BossStage.at(2.2) && t % 2 == 0) BossStage.motes(level, position().add(0, 0.6, 0), t % 4 == 0 ? 0xFFE9A0 : HONEY, 9, 0.7, 0.06);
        if (t == BossStage.at(3.3)) {
            BossStage.finale(level, this, HONEY, 1.1f);
            BossStage.motes(level, position().add(0, 1, 0), 0xFFE9A0, 60, 1.6, 0.12);
        }
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        BossStage.still(this);
        clearMoves();
        setShell(false);
        spawnAtLocation(new ItemStack(Reg.SWARM_SCEPTER.get()));
        spawnAtLocation(new ItemStack(Reg.ROYAL_JELLY.get(), 2 + random.nextInt(2)));
        Set<ServerPlayer> winners = new HashSet<>(bar.getPlayers());
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40))) if (p instanceof ServerPlayer sp) winners.add(sp);
        for (ServerPlayer p : winners) reward(p);
        for (HiveGuard g : guards(level)) g.scatter();
        if (cell != null && level.getBlockEntity(cell) instanceof RoyalCellBlockEntity be) be.defeated();
    }

    /** Награда: +15 Теории и запись «Королева Улья». */
    public static void reward(ServerPlayer player) {
        var k = arcanum.research.PlayerKnowledge.of(player);
        k.addPoints(arcanum.research.Scanning.BASICS, arcanum.research.PlayerKnowledge.THEORY, HiveMath.REWARD_THEORY);
        arcanum.research.ResearchLogic.grant(player, PASSED);
        arcanum.core.Milestones.award(player, "hive_queen");
        player.displayClientMessage(Component.translatable("message.arcanum.queen_defeated", HiveMath.REWARD_THEORY), false);
        arcanum.core.Net.syncKnowledge(player);
    }

    // ---------- ход боя ----------

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (level() instanceof ServerLevel level) tickFight(level);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive()) return;
        stage.tick(level, this::arising);
        tickPending(level);
        tickRings(level);
        tickDive(level);
        tickGale(level);
        tickStorm(level);
        tickShell(level);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        setNoGravity(!stunned() && !isDeadOrDying());
        if (!level().isClientSide || !isAlive() || arrival() == 2) return;
        if (random.nextInt(4) == 0) level().addParticle(Fx.mote(HONEY, 0.7f), getRandomX(0.6), getY(0.2 + random.nextDouble() * 0.5), getRandomZ(0.6), 0, -0.01, 0);
        if (random.nextInt(shell() ? 5 : 14) == 0) level().addParticle(ParticleTypes.FALLING_HONEY, getRandomX(0.7), getY(0.3), getRandomZ(0.7), 0, 0, 0);
    }

    /** Один тик боя. Удары, что уже начаты, идут в {@link #tick} и без ИИ. */
    public void tickFight(ServerLevel level) {
        if (!scaled) scaleHealth(level);
        bar.setProgress(getHealth() / getMaxHealth());
        if (arising()) return;
        LivingEntity target = getTarget();
        Vec3 c = middle();
        if (target != null) idle = 0;
        else if (++idle > HiveMath.RESET_IDLE && level.getNearestPlayer(c.x, c.y, c.z, 40, false) == null) {
            reset(level);
            return;
        }
        updatePhase(level);
        if (stunned() || diveStart >= 0) return;
        fly(target);
        if (chaseUntil >= 0) {
            chase(level, target);
            return;
        }
        if (moveIn > 0) moveIn--;
        if (target == null || !free() || moveIn > 0) return;
        if (phase >= 2 && !shell() && shellAt >= 0 && tickCount >= shellAt) {
            wax(level);
            return;
        }
        moveIn = HiveMath.GAP[phase - 1];
        begin(level, HiveMath.next(phase, last, target.distanceTo(this) < 5, guards(level).size(), random::nextInt), target);
    }

    private boolean free() {
        return tickCount >= busyUntil && diveStart < 0 && stormStart < 0 && galeTo < 0;
    }

    private void busy(int ticks) {
        busyUntil = Math.max(busyUntil, tickCount + ticks);
    }

    private void later(int ticks, Consumer<ServerLevel> act) {
        pending.add(new Pending(tickCount + ticks, act));
    }

    private void tickPending(ServerLevel level) {
        if (pending.isEmpty()) return;
        List<Pending> due = new ArrayList<>();
        for (Iterator<Pending> it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (tickCount < p.due()) continue;
            due.add(p);
            it.remove();
        }
        for (Pending p : due) if (isAlive()) p.act().accept(level);
    }

    /** Начать удар (и из тестов). */
    public void begin(ServerLevel level, Move move, LivingEntity target) {
        last = move;
        switch (move) {
            case JAB -> chaseUntil = tickCount + 50;
            case VOLLEY -> volley(level, target);
            case GLOBS -> globs(level, target);
            case DIVE -> dive(level, target, HiveMath.dives(phase), null);
            case SWARM -> call(level);
            case GALE -> gale(level);
            case COMB -> comb(level);
            case STORM -> storm(level);
        }
    }

    private void clearMoves() {
        pending.clear();
        rings.clear();
        chaseUntil = diveStart = galeFrom = galeTo = stormStart = -1;
        divesLeft = 0;
        diveFixed = null;
        busyUntil = 0;
    }

    public void updatePhase(ServerLevel level) {
        int p = HiveMath.phase(getHealth(), getMaxHealth());
        if (p <= phase || !free() || stunned()) return;
        phase = p;
        entityData.set(PHASE, p);
        BossAnims.play(this, "roar");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.roar"), SoundSource.HOSTILE, 2.2f, 1f);
        int at = BossAnims.lead(this, 0.5);
        later(at, l -> {
            Fx.send(l, Fx.Kind.SHATTER, new Vec3(getX(), floor(), getZ()), Vec3.ZERO, HONEY, 3f);
            for (LivingEntity e : foes(l, position(), 5)) push(e, 0.9, 0.3);
        });
        busy(38);
        if (!shell()) shellAt = tickCount + 40; // сразу за рёвом — покров
        moveIn = 0;
    }

    /** Больше игроков — крепче Королева. */
    public void scaleHealth(ServerLevel level) {
        scaled = true;
        int players = Math.max(1, level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(32), p -> !p.isSpectator()).size());
        float max = Math.min(1024f, arcanum.boss.logic.BossMath.scaledHealth(HiveMath.HEALTH, players, arcanum.core.Config.BOSS_HEALTH_MULTIPLIER.get()));
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(max);
        setHealth(max);
    }

    private void reset(ServerLevel level) {
        idle = 0;
        clearMoves();
        setShell(false);
        entityData.set(STUNNED, false);
        shellAt = -1;
        phase = 1;
        entityData.set(PHASE, 1);
        scaled = false;
        setHealth(getMaxHealth());
        for (HiveGuard g : guards(level)) g.scatter();
        Vec3 c = middle();
        teleportTo(c.x, c.y + HiveMath.HOVER, c.z);
    }

    /** Кого задевают удары: игроки (не в творческом) и чужие существа — не улей. */
    public static boolean foe(LivingEntity e) {
        if (!e.isAlive() || e instanceof HiveQueen || e instanceof HiveGuard || e instanceof net.minecraft.world.entity.animal.Bee) return false;
        return !(e instanceof Player p) || !p.isSpectator() && !p.getAbilities().invulnerable;
    }

    private static List<LivingEntity> foes(ServerLevel level, Vec3 at, double r) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r, 4, r), e -> foe(e) && e.position().subtract(at).horizontalDistance() <= r);
    }

    private void push(LivingEntity e, double out, double up) {
        Vec3 d = e.position().subtract(position()).multiply(1, 0, 1);
        d = d.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, getYRot()) : d.normalize();
        e.push(d.x * out, up, d.z * out);
        e.hurtMarked = true;
    }

    public List<HiveGuard> guards(ServerLevel level) {
        return level.getEntitiesOfClass(HiveGuard.class, new AABB(home()).inflate(32), g -> g.isAlive() && g.servesQueen(this));
    }

    // ---------- полёт ----------

    @Override
    public void travel(Vec3 input) {
        if (isControlledByLocalInstance()) {
            move(MoverType.SELF, getDeltaMovement());
            Vec3 v = getDeltaMovement();
            setDeltaMovement(isNoGravity() ? v.scale(0.86) : new Vec3(v.x * 0.8, (v.y - 0.08) * 0.98, v.z * 0.8));
        }
        calculateEntityAnimation(false);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** Держится в пяти-шести шагах от цели, медленно обходя её; без цели — над сотой. */
    private void fly(@Nullable LivingEntity target) {
        Vec3 want;
        if (target == null) want = middle().add(0, HiveMath.HOVER, 0);
        else {
            double a = Math.atan2(getZ() - target.getZ(), getX() - target.getX()) + 0.35 * (getId() % 2 == 0 ? 1 : -1);
            double r = chaseUntil >= 0 ? 2.5 : galeTo >= 0 || stormStart >= 0 ? 0 : 6;
            want = r == 0 ? middle().add(0, HiveMath.HOVER, 0) : new Vec3(target.getX() + Math.cos(a) * r, Math.max(floor(), Math.min(target.getY(), floor() + 6)) + HiveMath.HOVER, target.getZ() + Math.sin(a) * r);
            face(target.position());
        }
        Vec3 c = middle(), off = want.subtract(c);
        double d = off.horizontalDistance();
        if (cell != null && d > HiveMath.ROAM) want = c.add(off.x / d * HiveMath.ROAM, off.y, off.z / d * HiveMath.ROAM);
        want = want.add(0, Math.sin(tickCount * 0.09) * 0.25, 0);
        Vec3 v = want.subtract(position());
        double top = chaseUntil >= 0 ? 0.52 : 0.3, len = v.length();
        if (len > 1e-3) v = v.scale(Math.min(top, len * 0.14) / len);
        setDeltaMovement(getDeltaMovement().scale(0.7).add(v.scale(0.42)));
        if (len > 40) teleportTo(want.x, want.y, want.z);
    }

    private void face(Vec3 at) {
        double dx = at.x - getX(), dz = at.z - getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        float yaw = Mth.approachDegrees(getYRot(), (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f, 14f);
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    private Vec3 front(double ahead, double up) {
        return position().add(Vec3.directionFromRotation(0, yBodyRot).scale(ahead)).add(0, up, 0);
    }

    // ---------- укол ----------

    private void chase(ServerLevel level, @Nullable LivingEntity target) {
        if (target == null || tickCount > chaseUntil) {
            chaseUntil = -1;
            return;
        }
        if (distanceTo(target) > HiveMath.JAB_REACH || !free()) return;
        chaseUntil = -1;
        jab(level);
    }

    public void jab(ServerLevel level) {
        BossAnims.play(this, "attack");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.sting"), SoundSource.HOSTILE, 1.4f, 1f);
        later(BossAnims.lead(this, 0.45), this::stab);
        busy(24);
    }

    /** Жало вперёд: все перед Королевой в трёх шагах. */
    public void stab(ServerLevel level) {
        Vec3 f = Vec3.directionFromRotation(0, yBodyRot);
        for (LivingEntity e : foes(level, position(), HiveMath.JAB_REACH + 0.6)) {
            Vec3 d = e.position().subtract(position()).multiply(1, 0, 1);
            if (d.lengthSqr() > 1 && d.normalize().dot(f) < 0.35) continue;
            if (!e.hurt(damageSources().mobAttack(this), HiveMath.JAB_DAMAGE)) continue;
            e.addEffect(Fx.hex(MobEffects.POISON, HiveMath.JAB_POISON, 0));
            push(e, 0.5, 0.15);
        }
        Fx.send(level, Fx.Kind.HIT, front(2.4, 1.2), f.scale(-1), AMBER, 1.4f);
    }

    // ---------- веер жал и комья мёда ----------

    public void volley(ServerLevel level, LivingEntity target) {
        BossAnims.play(this, "volley");
        for (int i = 0; i < 3; i++) {
            later(BossAnims.lead(this, 0.5 + 0.3 * i), l -> {
                if (!target.isAlive()) return;
                Vec3 from = front(1.6, 1.1), d = target.getEyePosition().subtract(0, 0.4, 0).subtract(from);
                float yaw = (float) (Mth.atan2(-d.x, d.z) * Mth.RAD_TO_DEG), pitch = (float) (-Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
                for (float off : HiveMath.fan(HiveMath.stings(phase))) {
                    HiveSting s = new HiveSting(l, this);
                    s.setPos(from);
                    Vec3 dir = Vec3.directionFromRotation(pitch, yaw + off);
                    s.shoot(dir.x, dir.y + 0.02, dir.z, (float) HiveMath.STING_SPEED, 0.5f);
                    l.addFreshEntity(s);
                }
                Fx.send(l, Fx.Kind.HIT, from, d.normalize().scale(-1), HONEY, 0.8f);
                l.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.shoot"), SoundSource.HOSTILE, 1.5f, 0.95f + random.nextFloat() * 0.1f);
            });
        }
        busy(40);
    }

    public void globs(ServerLevel level, LivingEntity target) {
        BossAnims.play(this, "spit");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.spit"), SoundSource.HOSTILE, 1.6f, 1f);
        for (int i = 0; i < HiveMath.GLOBS; i++) {
            int k = i - 1;
            later(BossAnims.lead(this, 0.5 + 0.2 * i), l -> {
                Vec3 from = front(1.2, getBbHeight() * 0.76), side = Vec3.directionFromRotation(0, yBodyRot + 90).scale(k * 2.6);
                Vec3 to = target.position().add(side), d = to.subtract(from);
                double flat = d.horizontalDistance(), t = Math.max(9, flat / 0.62);
                HoneyGlob g = new HoneyGlob(l, this);
                g.setPos(from);
                g.setDeltaMovement(d.x / t, d.y / t + 0.015 * t, d.z / t);
                l.addFreshEntity(g);
                Fx.send(l, Fx.Kind.SPLASH, from, HONEY, 0.5f);
            });
        }
        busy(34);
    }

    // ---------- пике ----------

    /** {@code count} пике подряд; {@code fixed} — точка удара, если она не под целью (конец бури — середина арены). */
    public void dive(ServerLevel level, LivingEntity target, int count, @Nullable Vec3 fixed) {
        divesLeft = count;
        diveFixed = fixed;
        startDive(level, target);
    }

    private void startDive(ServerLevel level, @Nullable LivingEntity target) {
        divesLeft--;
        diveStart = tickCount;
        diveFrom = position();
        diveMark = target == null ? new Vec3(getX(), floor(), getZ()) : onFloor(diveFixed != null ? diveFixed : target.position());
        // под низким потолком взлёт ниже
        var up = level.clip(new ClipContext(new Vec3(getX(), floor() + 1, getZ()), new Vec3(getX(), floor() + HiveMath.DIVE_HEIGHT + getBbHeight(), getZ()),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        diveTop = up.getType() == HitResult.Type.MISS ? HiveMath.DIVE_HEIGHT : Math.max(1.5, up.getLocation().y - floor() - getBbHeight() - 0.3);
        BossAnims.play(this, "dive");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.dive"), SoundSource.HOSTILE, 1.8f, 1f);
        Fx.send(level, Fx.Kind.DUST, new Vec3(getX(), floor(), getZ()), Vec3.ZERO, WAX, 1f);
    }

    /** Точка на полу арены под целью, не ближе к стене, чем держится сама Королева. */
    private Vec3 onFloor(Vec3 at) {
        Vec3 c = middle(), off = at.subtract(c).multiply(1, 0, 1);
        double d = off.length();
        if (cell != null && d > HiveMath.ARENA - 2) off = off.scale((HiveMath.ARENA - 2) / d);
        return new Vec3(c.x + off.x, floor(), c.z + off.z);
    }

    private void tickDive(ServerLevel level) {
        if (diveStart < 0) return;
        int t = tickCount - diveStart;
        final int rise = HiveMath.DIVE_RISE, aim = rise + HiveMath.DIVE_AIM, hit = aim + HiveMath.DIVE_FALL;
        LivingEntity target = getTarget();
        if (t < rise && target != null && diveFixed == null) diveMark = onFloor(target.position());
        if (t == rise) {
            Fx.send(level, Fx.Kind.COMB, diveMark.add(0, 0.03, 0), new Vec3(0, -1, hit - rise), AMBER, (float) HiveMath.DIVE_RADIUS * 1.1f);
            level.playSound(null, BlockPos.containing(diveMark), Reg.sfx("entity.hive_queen.mark"), SoundSource.HOSTILE, 1.4f, 1f);
        }
        Vec3 above = diveMark.add(0, diveTop, 0), at;
        if (t <= rise) {
            double k = t / (double) rise, e = k * k * (3 - 2 * k);
            at = new Vec3(Mth.lerp(e, diveFrom.x, above.x), Mth.lerp(1 - (1 - k) * (1 - k), diveFrom.y, above.y), Mth.lerp(e, diveFrom.z, above.z));
        } else if (t <= aim) at = above.add(0, Math.sin(t * 0.8) * 0.12, 0);
        else {
            double k = Math.min(1, (t - aim) / (double) HiveMath.DIVE_FALL);
            at = above.lerp(diveMark.add(0, 0.05, 0), k * k);
        }
        if (t > hit) at = diveMark.add(0, Math.min(HiveMath.HOVER, Math.max(0, t - hit - 6) * 0.16), 0);
        setDeltaMovement(Vec3.ZERO);
        moveTo(at.x, at.y, at.z, getYRot(), 0);
        if (t < rise) face(diveMark);
        if (t > aim && t < hit) level.sendParticles(Fx.spark(HONEY, 1.2f), getX(), getY() + 1.2, getZ(), 6, 0.4, 0.6, 0.4, 0.02);
        if (t == hit) impact(level);
        if (t < hit + HiveMath.DIVE_REST) return;
        diveStart = -1;
        if (divesLeft > 0 && target != null) startDive(level, target);
        else {
            diveFixed = null;
            busy(8);
        }
    }

    public boolean diving() {
        return diveStart >= 0;
    }

    /** Жало в полу: удар под собой и волна вокруг. */
    private void impact(ServerLevel level) {
        for (LivingEntity e : foes(level, diveMark, HiveMath.DIVE_RADIUS)) {
            if (e.hurt(damageSources().mobAttack(this), HiveMath.DIVE_DAMAGE)) e.addEffect(Fx.hex(MobEffects.POISON, HiveMath.JAB_POISON, 0));
            push(e, 0.8, 0.45);
        }
        rings.add(new Ring(diveMark, tickCount, new HashSet<>()));
        Fx.send(level, Fx.Kind.SLAM, diveMark, HONEY, 1f);
        Fx.send(level, Fx.Kind.SHATTER, diveMark, Vec3.ZERO, WAX, 2f);
        level.playSound(null, BlockPos.containing(diveMark), Reg.sfx("fx.slam"), SoundSource.HOSTILE, 1.4f, 1f);
        for (int i = 0; i < 3 + phase; i++) { // брызги мёда на полу
            double a = random.nextDouble() * Math.PI * 2, r = 1 + random.nextDouble() * 1.6;
            HoneyFilmBlock.place(level, BlockPos.containing(diveMark.x + Math.cos(a) * r, floor() + 0.1, diveMark.z + Math.sin(a) * r));
        }
    }

    private void tickRings(ServerLevel level) {
        for (Iterator<Ring> it = rings.iterator(); it.hasNext(); ) {
            Ring ring = it.next();
            int age = tickCount - ring.start();
            double r = HiveMath.DIVE_WAVE_SPEED * age;
            if (r > HiveMath.DIVE_WAVE) {
                it.remove();
                continue;
            }
            if (age % 2 == 1) Fx.send(level, Fx.Kind.WAVE, ring.centre(), new Vec3(r, 0, 0), HONEY, 1.1f);
            for (LivingEntity e : foes(level, ring.centre(), r + 1)) {
                if (ring.hit().contains(e.getUUID()) || !arcanum.boss.logic.BossMath.ringHits(e.position().subtract(ring.centre()).horizontalDistance(), r, e.getY() - ring.centre().y)) continue;
                ring.hit().add(e.getUUID());
                e.hurt(damageSources().mobAttack(this), HiveMath.DIVE_WAVE_DAMAGE);
            }
        }
    }

    // ---------- рой ----------

    public void call(ServerLevel level) {
        BossAnims.play(this, "call");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.call"), SoundSource.HOSTILE, 1.8f, 1f);
        later(BossAnims.lead(this, 0.6), this::swarm);
        busy(34);
    }

    /** Стражи вылетают из-под потолка кольцом вокруг Королевы. Возвращает, сколько пришло. */
    public int swarm(ServerLevel level) {
        int n = HiveMath.swarm(phase, guards(level).size());
        Fx.send(level, Fx.Kind.CHORD, position().add(0, 2.6, 0), HONEY, 1.4f);
        for (int i = 0; i < n; i++) {
            HiveGuard g = Reg.HIVE_GUARD.get().create(level);
            if (g == null) continue;
            double a = Math.PI * 2 * i / n + 0.4;
            Vec3 at = new Vec3(getX() + Math.cos(a) * 3, getY() + 1.6, getZ() + Math.sin(a) * 3);
            g.moveTo(at.x, at.y, at.z, getYRot(), 0);
            if (!level.noCollision(g)) g.moveTo(getX(), getY() + 1.6, getZ(), getYRot(), 0);
            g.setQueen(this);
            g.setTarget(getTarget());
            level.addFreshEntity(g);
            BossStage.motes(level, g.position().add(0, 0.4, 0), HONEY, 10, 0.35, 0.05);
        }
        return n;
    }

    // ---------- вихрь ----------

    public void gale(ServerLevel level) {
        BossAnims.play(this, "gale");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.gale"), SoundSource.HOSTILE, 2f, 1f);
        galeFrom = tickCount + HiveMath.GALE_FROM;
        galeTo = tickCount + HiveMath.GALE_TO;
        busy(68);
    }

    private void tickGale(ServerLevel level) {
        if (galeTo < 0) return;
        if (tickCount > galeTo) {
            galeFrom = galeTo = -1;
            return;
        }
        if (tickCount < galeFrom) return;
        Vec3 from = position().add(0, 1.4, 0);
        if ((tickCount - galeFrom) % 5 == 0) Fx.send(level, Fx.Kind.WINGBEAT, new Vec3(getX(), floor(), getZ()), new Vec3(tickCount * 0.21, 0, 0), WAX, (float) HiveMath.GALE_RANGE);
        for (LivingEntity e : foes(level, middle(), HiveMath.GALE_RANGE)) {
            if (sheltered(level, from, e)) continue;
            Vec3 d = e.position().subtract(position()).multiply(1, 0, 1).normalize();
            e.push(d.x * HiveMath.GALE_PUSH, e.onGround() ? 0.02 : 0, d.z * HiveMath.GALE_PUSH);
            e.hurtMarked = true;
            if (e.horizontalCollision && tickCount % 10 == 0) e.hurt(damageSources().mobAttack(this), 3); // прижало к стене
        }
    }

    /** За столбом вихрь не достаёт. */
    public boolean sheltered(ServerLevel level, Vec3 from, LivingEntity e) {
        return level.clip(new ClipContext(from, e.position().add(0, e.getBbHeight() * 0.6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS;
    }

    // ---------- танец сот ----------

    public void comb(ServerLevel level) {
        BossAnims.play(this, "comb");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.comb"), SoundSource.HOSTILE, 1.8f, 1f);
        int safe = random.nextInt(3), hit = BossAnims.lead(this, 2.0);
        wave(level, safe, 0, hit);
        if (phase >= 3) later(hit, l -> wave(l, safe, 1, HiveMath.COMB_SECOND));
        busy(hit + (phase >= 3 ? HiveMath.COMB_SECOND : 0) + 12);
    }

    /** Волна сот: клиент сам рисует горящие ячейки (dir = краска, волна, тики до удара), удар — через {@code warn} тиков. */
    private void wave(ServerLevel level, int safe, int wave, int warn) {
        Vec3 c = middle().add(0, 0.02, 0);
        Fx.send(level, Fx.Kind.COMB, c, new Vec3(safe, wave, warn), wave == 0 ? HONEY : AMBER, (float) HiveMath.ARENA);
        later(warn, l -> burst(l, safe, wave));
    }

    public void burst(ServerLevel level, int safe, int wave) {
        Vec3 c = middle();
        level.playSound(null, home(), Reg.sfx("entity.hive_queen.burst"), SoundSource.HOSTILE, 2f, wave == 0 ? 1f : 1.12f);
        for (LivingEntity e : foes(level, c, HiveMath.ARENA)) {
            if (e.getY() - c.y > 2.2 || e.getY() - c.y < -1) continue;
            int[] q = HiveMath.cell(e.getX() - c.x, e.getZ() - c.z);
            if (!HiveMath.burns(q[0], q[1], safe, wave)) continue;
            if (e.hurt(damageSources().mobAttack(this), HiveMath.COMB_DAMAGE)) {
                e.push(0, 0.5, 0);
                e.hurtMarked = true;
            }
        }
    }

    // ---------- буря роя ----------

    public void storm(ServerLevel level) {
        BossAnims.play(this, "storm");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.storm"), SoundSource.HOSTILE, 2.2f, 1f);
        stormStart = tickCount;
        busy(HiveMath.STORM_TICKS + 4);
    }

    private void tickStorm(ServerLevel level) {
        if (stormStart < 0) return;
        int t = tickCount - stormStart;
        double r = HiveMath.stormRadius(t);
        Vec3 c = middle();
        if (t % 2 == 0) Fx.send(level, Fx.Kind.SWARM, c, new Vec3(r, t < HiveMath.STORM_WARN ? 0.35 : 1, 0), HONEY, 1f);
        if (t >= HiveMath.STORM_WARN && t % HiveMath.STORM_BITE == 0) {
            for (LivingEntity e : foes(level, c, HiveMath.ARENA + 3)) {
                if (e.position().subtract(c).horizontalDistance() < r) continue;
                if (e.hurt(damageSources().mobAttack(this), HiveMath.STORM_DAMAGE)) e.addEffect(Fx.hex(MobEffects.POISON, 30, 0));
            }
        }
        if (t < HiveMath.STORM_TICKS) return;
        stormStart = -1;
        dive(level, this, 1, c); // рой разлетелся — теперь опасна середина
    }

    // ---------- восковой покров ----------

    public void wax(ServerLevel level) {
        BossAnims.play(this, "wax");
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.wax"), SoundSource.HOSTILE, 1.8f, 1f);
        setShell(true);
        busy(44);
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.queen_shell"), true);
    }

    private void tickShell(ServerLevel level) {
        if (stunned()) {
            if (tickCount >= stunUntil) {
                entityData.set(STUNNED, false);
                shellAt = tickCount + HiveMath.SHELL_REGROW;
                moveIn = 10;
            }
            return;
        }
        if (!shell()) return;
        if (HiveCenserBlock.smoky(level, position())) {
            melt++;
            if (melt % 3 == 0) level.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + 1.6, getZ(), 8, 0.8, 0.8, 0.8, 0);
            if (melt % 10 == 1) level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.melt"), SoundSource.HOSTILE, 1.4f, 0.8f + melt * 0.012f);
            if (melt >= HiveMath.SHELL_MELT) breakShell(level);
        } else if (melt > 0 && tickCount % 5 == 0) melt--;
    }

    public int melt() {
        return melt;
    }

    /** Покров растаял: Королева падает и четыре секунды лежит, удары по ней в полтора раза больнее. */
    public void breakShell(ServerLevel level) {
        setShell(false);
        clearMoves();
        entityData.set(STUNNED, true);
        stunUntil = tickCount + HiveMath.STAGGER;
        setDeltaMovement(0, -0.1, 0);
        BossAnims.play(this, "stagger");
        Fx.send(level, Fx.Kind.SPLASH, position().add(0, 1.6, 0), HONEY, 2.4f);
        Fx.send(level, Fx.Kind.SHATTER, position(), Vec3.ZERO, WAX, 2.4f);
        level.playSound(null, blockPosition(), Reg.sfx("entity.hive_queen.crack"), SoundSource.HOSTILE, 2f, 1f);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (shell()) {
                amount *= HiveMath.SHELL_FACTOR;
                if (level() instanceof ServerLevel level && source.getEntity() != null) {
                    level.sendParticles(Fx.spark(WAX, 1.2f), getX(), getY() + 1.7, getZ(), 8, 0.8, 0.8, 0.8, 0.06);
                    level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_HIT, SoundSource.HOSTILE, 1.4f, 0.6f);
                }
            } else if (stunned()) amount *= HiveMath.STAGGER_FACTOR;
        }
        return super.hurt(source, amount);
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return !effect.is(MobEffects.POISON) && super.canBeAffected(effect);
    }

    // ---------- полоса, звуки, сохранение ----------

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

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.hive_queen.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 120;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.hive_queen.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.hive_queen.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.95f + random.nextFloat() * 0.1f;
    }

    @Override
    public SoundSource getSoundSource() {
        return SoundSource.HOSTILE;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        if (cell != null) tag.put("Cell", NbtUtils.writeBlockPos(cell));
        tag.putBoolean("Scaled", scaled);
        tag.putInt("Phase", phase);
        tag.putBoolean("Shell", shell());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        cell = NbtUtils.readBlockPos(tag, "Cell").orElse(null);
        scaled = tag.getBoolean("Scaled");
        phase = Math.max(1, tag.getInt("Phase"));
        entityData.set(PHASE, phase);
        setShell(tag.getBoolean("Shell"));
        if (phase >= 2 && !shell()) shellAt = 0;
        if (hasCustomName()) bar.setName(getDisplayName());
    }

    // ---------- GeckoLib ----------

    @Nullable
    @Override
    public String pose() {
        return null;
    }

    /** Один темп во всех фазах: пике и танец сот разыграны по тикам. */
    @Override
    public double pace() {
        return 1;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "hive_queen");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
