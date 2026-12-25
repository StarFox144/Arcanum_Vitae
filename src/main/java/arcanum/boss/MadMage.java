package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.MageMath;
import arcanum.boss.logic.MageMath.Move;
import arcanum.boss.logic.MageMath.Spell;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.core.SigilArt;
import arcanum.staff.ElementSigils;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.core.BlockPos;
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
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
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
 * Безумный маг (п. 4.140) — хозяин Склепа, босс обычного мира между Королевой Улья и Стражем Порога. Парит над полом и держится
 * в семи шагах от цели:
 * <ul>
 *   <li><b>Листопад</b> — веера страниц-лезвий, их можно отбить; <b>руны</b> под ногами; <b>скачок</b> с рунной ловушкой;</li>
 *   <li><b>кража</b>: фиолетовая нить тянет активную печать из посоха. Порвать её — столбом, расстоянием или уроном — значит
 *       оглушить мага; не порвать — печать молчит двадцать секунд, а маг бьёт ею в ответ;</li>
 *   <li>фаза 2 (60 %): <b>зеркальные двойники</b> — у настоящего посох в правой руке; фаза 3 (30 %): <b>Хоровод печатей</b> —
 *       пол загорается секторами по порядку, и в том же порядке они спасают от ударов.</li>
 * </ul>
 */
public class MadMage extends Monster implements ArenaBoss, BossStage.Staged, BossAnims.Posed, GeoEntity {
    public static final ResourceLocation PASSED = ArcanumMod.rl("basics/mad_mage");
    public static final int VIOLET = 0xB07CFF, INK = 0x5A3A9C, PAPER = 0xEADFC0;
    private static final double HOVER = 0.35, KEEP = 7;
    /** Над пюпитром: выше, чем над голым полом. */
    public static final double REST = 1.3;
    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(MadMage.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ARRIVAL = SynchedEntityData.defineId(MadMage.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> STUNNED = SynchedEntityData.defineId(MadMage.class, EntityDataSerializers.BOOLEAN);
    /** Карты печатей вокруг мага: по 6 бит на карту, 0 — пусто, иначе номер печати + 1. */
    private static final EntityDataAccessor<Integer> CARDS = SynchedEntityData.defineId(MadMage.class, EntityDataSerializers.INT);

    /** Чем занят надолго: 0 — ничем, 1 — тянет нить, 2 — ведёт Хоровод (позы в анимациях, см. {@link #pose()}). */
    private static final EntityDataAccessor<Integer> MOOD = SynchedEntityData.defineId(MadMage.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, () -> "mad_mage");
    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.mad_mage"), BossEvent.BossBarColor.PINK,
            BossEvent.BossBarOverlay.NOTCHED_10);

    /** Отложенный удар: замах уже виден, на тике due — действие. */
    private record Pending(int due, Consumer<ServerLevel> act) {}

    /** Украденная печать: чья (null — из книги мага), до какого тика и сколько раз ещё ударит. */
    private record Card(Sigil sigil, @Nullable UUID owner, int until, int uses) {}

    private record Trap(Vec3 at, int start) {}

    /** Воронка: где, когда началась и когда схлопнется. */
    private record Pull(Vec3 at, int start, int end) {}

    private final List<Pending> pending = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<Trap> traps = new ArrayList<>();
    private final List<Pull> pulls = new ArrayList<>();
    @Nullable
    private BlockPos home, lectern;
    private boolean scaled;
    private int phase = 1, idle, busyUntil, moveIn = 40, stunUntil, danced;
    @Nullable
    private Move last;
    /** Кража: тик начала (−1 — нет), у кого, какую печать, сколько тиков цель не видна, сколько урона получил с начала. */
    private int theftStart = -1, blind;
    @Nullable
    private LivingEntity victim;
    @Nullable
    private Sigil prize;
    private float hurtSince;
    private int doublesUntil = -1;
    private Vec3 post = Vec3.ZERO;
    private int roundStart = -1;
    private int[] round = {};

    public MadMage(EntityType<? extends MadMage> type, Level level) {
        super(type, level);
        xpReward = 100;
        setPersistenceRequired();
        setNoGravity(true);
        bar.setPlayBossMusic(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, MageMath.HEALTH).add(Attributes.ATTACK_DAMAGE, MageMath.PAGE_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.3).add(Attributes.FLYING_SPEED, 0.5).add(Attributes.ARMOR, 3).add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, 1);
        builder.define(ARRIVAL, 0);
        builder.define(STUNNED, false);
        builder.define(CARDS, 0);
        builder.define(MOOD, 0);
    }

    @Override
    protected void registerGoals() {
        targetSelector.addGoal(1, new HurtByTargetGoal(this, MageDouble.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    // ---------- арена ----------

    @Override
    public BlockPos home() {
        if (home == null) home = blockPosition();
        return home;
    }

    /** Пюпитр с гримуаром, который его разбудил (null — призван командой). */
    @Nullable
    @Override
    public BlockPos heart() {
        return lectern;
    }

    @Override
    public void setArena(BlockPos home, @Nullable BlockPos lectern) {
        this.home = home.immutable();
        this.lectern = lectern == null ? null : lectern.immutable();
    }

    public int phase() {
        return level().isClientSide ? entityData.get(PHASE) : phase;
    }

    public boolean stunned() {
        return entityData.get(STUNNED);
    }

    private double floor() {
        return home().getY();
    }

    private Vec3 middle() {
        return Vec3.atBottomCenterOf(home());
    }

    // ---------- появление и гибель ----------

    /** Соткаться из страниц гримуара на глазах у игроков. */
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
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("mad_mage")));
        if (t == 0) level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.arise"), SoundSource.HOSTILE, 2f, 1f);
        if (t < 40 && t % 2 == 0) { // страницы слетаются снизу вверх по спирали
            double a = t * 0.42, r = 2.6 - t * 0.05;
            level.sendParticles(Fx.puff(PAPER, 0.4f), getX() + Math.cos(a) * r, getY() + 0.2 + t * 0.045, getZ() + Math.sin(a) * r, 2, 0.1, 0.1, 0.1, 0.01);
            BossStage.motes(level, position().add(0, 0.6 + t * 0.03, 0), VIOLET, 2, 0.5, 0.02);
        }
        if (t == 42) { // открыл глаза
            level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.laugh"), SoundSource.HOSTILE, 2f, 1f);
            Fx.send(level, Fx.Kind.CHORD, position().add(0, 1.4, 0), VIOLET, 1.4f);
            BossStage.motes(level, position().add(0, 1.4, 0), VIOLET, 30, 1.0, 0.08);
        }
    }

    @Override
    protected void tickDeath() {
        BossStage.tickDeath(this, "mad_mage", this::dying);
    }

    /** Рассыпается страницами: сперва подол, потом руки и книга, последней — улыбка. */
    private void dying(ServerLevel level, int t) {
        if (t == 1) Fx.send(level, Fx.Kind.HIT, position().add(0, 1.4, 0), new Vec3(0, -1, 0), VIOLET, 1.8f);
        if (t > BossStage.at(0.8) && t % 2 == 0) {
            level.sendParticles(Fx.puff(PAPER, 0.4f), getX(), getY() + 0.3 + t * 0.022, getZ(), 3, 0.4, 0.2, 0.4, 0.03);
            BossStage.motes(level, position().add(0, 0.8, 0), t % 4 == 0 ? PAPER : VIOLET, 5, 0.6, 0.05);
        }
        if (t == BossStage.at(2.9)) {
            BossStage.finale(level, this, VIOLET, 1.0f);
            BossStage.motes(level, position().add(0, 1.2, 0), PAPER, 50, 1.4, 0.12);
        }
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        BossStage.still(this);
        returnCards(level);
        clearMoves(level);
        spawnAtLocation(new ItemStack(Reg.MADMAN_GRIMOIRE.get()));
        spawnAtLocation(new ItemStack(Reg.FORBIDDEN_SCROLL.get()));
        Set<ServerPlayer> winners = new HashSet<>(bar.getPlayers());
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(32))) if (p instanceof ServerPlayer sp) winners.add(sp);
        for (ServerPlayer p : winners) reward(p);
        if (lectern != null && level.getBlockEntity(lectern) instanceof arcanum.world.places.MadLecternBlockEntity be) be.defeated();
    }

    /** Награда: Теория и запись «Безумный маг». */
    public static void reward(ServerPlayer player) {
        var k = arcanum.research.PlayerKnowledge.of(player);
        k.addPoints(arcanum.research.Scanning.BASICS, arcanum.research.PlayerKnowledge.THEORY, MageMath.REWARD_THEORY);
        arcanum.research.ResearchLogic.grant(player, PASSED);
        arcanum.core.Milestones.award(player, "mad_mage");
        player.displayClientMessage(Component.translatable("message.arcanum.mage_defeated", MageMath.REWARD_THEORY), false);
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
        tickCards(level);
        tickTheft(level);
        tickTraps(level);
        tickPulls(level);
        tickDoubles(level);
        tickRound(level);
        entityData.set(MOOD, theftStart >= 0 ? 1 : roundStart >= 0 ? 2 : 0);
        if (stunned() && tickCount >= stunUntil) {
            entityData.set(STUNNED, false);
            moveIn = 10;
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        setNoGravity(!stunned() && !isDeadOrDying());
        if (!level().isClientSide || !isAlive() || arrival() == 2) return;
        if (random.nextInt(5) == 0) level().addParticle(Fx.mote(VIOLET, 0.6f), getRandomX(0.6), getY(0.1 + random.nextDouble() * 0.5), getRandomZ(0.6), 0, 0.01, 0);
    }

    /** Один тик боя. Удары, что уже начаты, идут в {@link #tick} и без ИИ. */
    public void tickFight(ServerLevel level) {
        if (!scaled) scaleHealth(level);
        bar.setProgress(getHealth() / getMaxHealth());
        if (arising()) return;
        LivingEntity target = getTarget();
        Vec3 c = middle();
        if (target != null) idle = 0;
        else if (++idle > MageMath.RESET_IDLE && level.getNearestPlayer(c.x, c.y, c.z, 32, false) == null) {
            reset(level);
            return;
        }
        if (stunned()) return;
        updatePhase(level);
        fly(target);
        if (moveIn > 0) moveIn--;
        if (target == null || !free() || moveIn > 0) return;
        moveIn = MageMath.GAP[phase - 1];
        Move move = MageMath.next(phase, last, cards.size(), false, random::nextInt);
        if (target.distanceTo(this) < 3 && last != Move.BLINK && random.nextInt(3) > 0) move = Move.BLINK; // подошли вплотную — ускользает
        begin(level, move, target);
    }

    private boolean free() {
        return tickCount >= busyUntil && theftStart < 0 && doublesUntil < 0 && roundStart < 0;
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
            case PAGES -> pages(level, target);
            case THEFT -> theft(level, target);
            case CAST -> cast(level, target);
            case BLINK -> blink(level, target);
            case RUNES -> runes(level, target);
            case DOUBLES -> doubles(level);
            case ROUND -> round(level);
        }
    }

    private void clearMoves(ServerLevel level) {
        pending.clear();
        traps.clear();
        pulls.clear();
        dropThread();
        for (MageDouble d : mirrors(level)) d.vanish();
        doublesUntil = roundStart = -1;
        busyUntil = 0;
    }

    public void updatePhase(ServerLevel level) {
        int p = MageMath.phase(getHealth(), getMaxHealth());
        if (p <= phase || !free()) return;
        phase = p;
        entityData.set(PHASE, p);
        last = null;
        BossAnims.play(this, "roar");
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.laugh"), SoundSource.HOSTILE, 2.2f, p == 3 ? 0.88f : 1f);
        later(BossAnims.lead(this, 0.5), l -> {
            Fx.send(l, Fx.Kind.CHORD, position().add(0, 1.2, 0), VIOLET, 1.6f);
            for (LivingEntity e : foes(l, position(), 4.5)) push(e, position(), 0.9, 0.3);
        });
        busy(36);
        moveIn = 0;
    }

    /** Больше игроков — крепче маг. */
    public void scaleHealth(ServerLevel level) {
        scaled = true;
        int players = Math.max(1, level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(24), p -> !p.isSpectator()).size());
        float max = Math.min(1024f, arcanum.boss.logic.BossMath.scaledHealth(MageMath.HEALTH, players, arcanum.core.Config.BOSS_HEALTH_MULTIPLIER.get()));
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(max);
        setHealth(max);
    }

    private void reset(ServerLevel level) {
        idle = 0;
        returnCards(level);
        clearMoves(level);
        entityData.set(STUNNED, false);
        phase = 1;
        danced = 0;
        entityData.set(PHASE, 1);
        scaled = false;
        setHealth(getMaxHealth());
        Vec3 c = middle();
        teleportTo(c.x, c.y + (lectern == null ? HOVER : REST), c.z);
    }

    /** Кого задевают удары: игроки (не в творческом) и чужие существа — не сам маг и не двойники. */
    public static boolean foe(LivingEntity e) {
        if (!e.isAlive() || e instanceof MadMage || e instanceof MageDouble) return false;
        return !(e instanceof Player p) || !p.isSpectator() && !p.getAbilities().invulnerable;
    }

    private static List<LivingEntity> foes(ServerLevel level, Vec3 at, double r) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r, 4, r), e -> foe(e) && e.position().subtract(at).horizontalDistance() <= r);
    }

    private static void push(LivingEntity e, Vec3 from, double out, double up) {
        Vec3 d = e.position().subtract(from).multiply(1, 0, 1);
        d = d.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : d.normalize();
        e.push(d.x * out, up, d.z * out);
        e.hurtMarked = true;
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

    /** Держится в семи шагах, медленно обходя цель; среди двойников стоит на своём месте, в Хороводе — над серединой. */
    private void fly(@Nullable LivingEntity target) {
        Vec3 c = middle(), want;
        if (roundStart >= 0) want = c.add(0, 2.2, 0);
        else if (doublesUntil >= 0) want = post;
        else if (target == null) want = c.add(0, lectern == null ? HOVER : REST, 0);
        else {
            double a = Math.atan2(getZ() - target.getZ(), getX() - target.getX()) + 0.22 * (getId() % 2 == 0 ? 1 : -1);
            want = new Vec3(target.getX() + Math.cos(a) * KEEP, floor() + HOVER, target.getZ() + Math.sin(a) * KEEP);
        }
        if (target != null) face(target.position());
        want = inside(want).add(0, Math.sin(tickCount * 0.08) * 0.12, 0);
        Vec3 v = want.subtract(position());
        double len = v.length(), top = theftStart >= 0 ? 0.08 : 0.24; // пока тянет нить, почти стоит
        if (len > 1e-3) v = v.scale(Math.min(top, len * 0.14) / len);
        setDeltaMovement(getDeltaMovement().scale(0.7).add(v.scale(0.42)));
        if (len > 32) teleportTo(want.x, want.y, want.z);
    }

    /** В пределах круга, где маг держится: дальше — столбы и стены. */
    private Vec3 inside(Vec3 at) {
        Vec3 c = middle(), off = at.subtract(c);
        double d = off.horizontalDistance();
        return d <= MageMath.ROAM ? at : c.add(off.x / d * MageMath.ROAM, off.y, off.z / d * MageMath.ROAM);
    }

    private void face(Vec3 at) {
        double dx = at.x - getX(), dz = at.z - getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        float yaw = Mth.approachDegrees(getYRot(), (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f, 14f);
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    /** Кристалл посоха, выставленного вперёд (позы «cast» и «steal»; место посчитано по ключам): отсюда срываются заклинания. */
    private Vec3 tip() {
        return tip(null, 2.3);
    }

    /** То же, но не дальше цели, что подошла вплотную, и не сквозь стену. */
    private Vec3 tip(@Nullable LivingEntity target, double far) {
        double reach = target == null ? far : Mth.clamp(target.position().subtract(position()).horizontalDistance() - 1, 0.5, far);
        Vec3 f = Vec3.directionFromRotation(0, yBodyRot), from = position().add(0, 2, 0), to = from.add(f.scale(reach));
        HitResult wall = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return wall.getType() == HitResult.Type.MISS ? to : wall.getLocation().subtract(f.scale(0.15));
    }

    /** Раскрытый гримуар в левой руке: из него летят страницы. */
    static Vec3 book(LivingEntity mage) {
        Vec3 f = Vec3.directionFromRotation(0, mage.yBodyRot);
        return mage.position().add(f.scale(0.9)).add(f.yRot(Mth.HALF_PI).scale(0.6)).add(0, 1.5, 0);
    }

    private boolean sees(Vec3 from, LivingEntity e) {
        return level().clip(new ClipContext(from, e.position().add(0, e.getBbHeight() * 0.6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    // ---------- листопад ----------

    public void pages(ServerLevel level, LivingEntity target) {
        BossAnims.play(this, "pages");
        for (int i = 0; i < MageMath.PAGE_WAVES; i++) {
            later(BossAnims.lead(this, 0.45) + i * MageMath.PAGE_EVERY, l -> {
                if (target.isAlive()) fan(l, this, book(this), target, MageMath.pages(phase));
            });
        }
        busy(BossAnims.lead(this, 0.45) + MageMath.PAGE_WAVES * MageMath.PAGE_EVERY + 6);
    }

    static void fan(ServerLevel level, LivingEntity from, Vec3 at, LivingEntity target, int count) {
        Vec3 d = target.getEyePosition().subtract(0, 0.4, 0).subtract(at);
        float yaw = (float) (Mth.atan2(-d.x, d.z) * Mth.RAD_TO_DEG), pitch = (float) (-Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        for (float off : MageMath.fan(count)) level.addFreshEntity(new PageBlade(level, from, at, Vec3.directionFromRotation(pitch, yaw + off)));
        level.playSound(null, from.blockPosition(), Reg.sfx("entity.mad_mage.pages"), SoundSource.HOSTILE, 1.3f, 0.95f + level.random.nextFloat() * 0.1f);
    }

    // ---------- кража печати ----------

    public void theft(ServerLevel level, LivingEntity target) {
        Sigil sigil = SigilTheft.target(target);
        if (sigil == null) { // красть нечего — вырывает страницу из своей книги
            read(level);
            return;
        }
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.thread"), SoundSource.HOSTILE, 1.8f, 1f);
        theftStart = tickCount;
        blind = 0;
        hurtSince = 0;
        victim = target;
        prize = sigil;
        if (target instanceof ServerPlayer p) p.displayClientMessage(Component.translatable("message.arcanum.sigil_thread", SigilTheft.name(sigil)), true);
    }

    /** Печать из собственного гримуара — случайная, без хозяина. */
    private void read(ServerLevel level) {
        BossAnims.play(this, "cast");
        Sigil sigil = Sigil.byId(MageMath.BOOK[random.nextInt(MageMath.BOOK.length)]);
        later(BossAnims.lead(this, 0.4), l -> take(l, sigil, null));
        busy(24);
    }

    private void tickTheft(ServerLevel level) {
        if (theftStart < 0) return;
        if (victim == null || prize == null || !victim.isAlive() || victim.level() != level) {
            dropThread();
            return;
        }
        Vec3 hand = tip(victim, 1.8); // тянет нить на себя, посох ближе
        blind = sees(hand, victim) ? 0 : blind + 1;
        if (!MageMath.holds(distanceTo(victim), blind, hurtSince)) {
            Fx.send(level, Fx.Kind.HIT, hand, new Vec3(0, -1, 0), VIOLET, 1.4f);
            dropThread();
            stagger(level);
            return;
        }
        int t = tickCount - theftStart;
        Vec3 chest = victim.position().add(0, victim.getBbHeight() * 0.6, 0);
        // нить крепнет: по толщине видно, сколько осталось
        if (t % 2 == 0) Fx.send(level, Fx.Kind.RAY, chest, hand.subtract(chest), SigilArt.of(prize.id).color, 0.25f + 0.5f * t / MageMath.THEFT_TICKS);
        if (t < MageMath.THEFT_TICKS) return;
        Sigil sigil = prize;
        LivingEntity from = victim;
        dropThread();
        if (from instanceof Player p) SigilTheft.lock(p, sigil);
        take(level, sigil, from.getUUID());
        BossAnims.play(this, "snatch");
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.stolen"), SoundSource.HOSTILE, 1.8f, 1f);
        moveIn = 14; // и сразу бьёт ею
    }

    private void dropThread() {
        theftStart = -1;
        victim = null;
        prize = null;
    }

    public boolean stealing() {
        return theftStart >= 0;
    }

    private void take(ServerLevel level, Sigil sigil, @Nullable UUID owner) {
        if (cards.size() >= MageMath.CARDS_MAX) return;
        cards.add(new Card(sigil, owner, tickCount + MageMath.LOCK_TICKS, 2));
        syncCards();
        Fx.sigil(level, sigil, SigilArt.CAST, tip(), Vec3.directionFromRotation(0, yBodyRot), 1f);
    }

    private void tickCards(ServerLevel level) {
        if (cards.removeIf(c -> tickCount >= c.until() || c.uses() <= 0)) syncCards();
    }

    private void syncCards() {
        int packed = 0;
        for (int i = 0; i < Math.min(MageMath.CARDS_MAX, cards.size()); i++) packed |= cards.get(i).sigil().ordinal() + 1 << i * 6;
        entityData.set(CARDS, packed);
    }

    /** Печать на карте {@code i} (0…2); null — карты нет. На клиенте — для рисунка. */
    @Nullable
    public Sigil card(int i) {
        int k = entityData.get(CARDS) >> i * 6 & 63;
        return k == 0 || k > Sigil.values().length ? null : Sigil.values()[k - 1];
    }

    /** Все украденные печати — хозяевам. */
    private void returnCards(ServerLevel level) {
        for (Card c : cards) if (c.owner() != null && level.getPlayerByUUID(c.owner()) instanceof Player p) SigilTheft.giveBack(p, c.sigil());
        cards.clear();
        syncCards();
    }

    /** Оглушён: падает на пол, печати возвращаются, урон по нему в полтора раза больше. */
    public void stagger(ServerLevel level) {
        returnCards(level);
        clearMoves(level);
        entityData.set(STUNNED, true);
        stunUntil = tickCount + MageMath.STAGGER;
        setDeltaMovement(0, -0.1, 0);
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.stagger"), SoundSource.HOSTILE, 1.8f, 1f);
        level.sendParticles(Fx.puff(PAPER, 0.4f), getX(), getY() + 1.3, getZ(), 12, 0.5, 0.4, 0.5, 0.04);
    }

    // ---------- украденные заклинания ----------

    public void cast(ServerLevel level, LivingEntity target) {
        if (cards.isEmpty()) {
            read(level);
            return;
        }
        int i = random.nextInt(cards.size());
        Card c = cards.get(i);
        cards.set(i, new Card(c.sigil(), c.owner(), c.until(), c.uses() - 1));
        spell(level, c.sigil(), target);
    }

    /** Ударить печатью {@code sigil} (и из тестов): каким заклинанием — решает её стихия. */
    public void spell(ServerLevel level, Sigil sigil, LivingEntity target) {
        BossAnims.play(this, "cast");
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.cast"), SoundSource.HOSTILE, 1.6f, 1f);
        Fx.sigil(level, sigil, SigilArt.CAST, tip(), Vec3.directionFromRotation(0, yBodyRot), 1f);
        Spell spell = MageMath.spell(sigil.id);
        int from = BossAnims.lead(this, 0.4);
        switch (spell) {
            case METEOR -> meteors(target, from);
            case LANCE -> lances(target, from);
            case CHAIN -> chain(target, from);
            case GUST -> gust(target, from);
            case SPIKES -> spikes(target, from);
            case VORTEX -> later(from, l -> {
                Vec3 at = onFloor(target.position()).add(0, 1.1, 0);
                pulls.add(new Pull(at, tickCount, tickCount + Spell.VORTEX.warn + 16));
                l.playSound(null, BlockPos.containing(at), net.minecraft.sounds.SoundEvents.PORTAL_AMBIENT, SoundSource.HOSTILE, 0.6f, 1.18f);
            });
        }
        busy(from + spell.warn + 14);
    }

    /** Точка на полу зала под целью, не дальше стен. */
    private Vec3 onFloor(Vec3 at) {
        Vec3 c = middle(), off = at.subtract(c).multiply(1, 0, 1);
        double d = off.length();
        if (d > MageMath.ARENA - 1) off = off.scale((MageMath.ARENA - 1) / d);
        return new Vec3(c.x + off.x, floor(), c.z + off.z);
    }

    /** Первый камень — в цель, остальные — вокруг, один за другим. */
    private void meteors(LivingEntity target, int from) {
        for (int i = 0; i < 2 + phase; i++) {
            int k = i;
            later(from + i * 7, l -> {
                double a = random.nextDouble() * Math.PI * 2;
                Vec3 at = onFloor(target.position().add(k == 0 ? Vec3.ZERO : new Vec3(Math.cos(a), 0, Math.sin(a)).scale(3.5 + random.nextDouble() * 2)));
                // камень родится под сводом зала, а не в небе
                Fx.sigil(l, Sigil.METEOR, SigilArt.ACT, at, new Vec3(Math.cos(a) * 3, 8, Math.sin(a) * 3), 2.6f);
                later(Spell.METEOR.warn, s -> {
                    Fx.sigil(s, Sigil.METEOR, SigilArt.END, at, Vec3.ZERO, 2.6f);
                    s.playSound(null, BlockPos.containing(at), Reg.sfx("fx.blast"), SoundSource.HOSTILE, 1.1f, 0.9f);
                    for (LivingEntity e : foes(s, at, 2.6)) {
                        if (!e.hurt(damageSources().indirectMagic(this, this), Spell.METEOR.damage)) continue;
                        e.igniteForSeconds(2);
                        push(e, at, 0.5, 0.35);
                    }
                });
            });
        }
    }

    /** Веер ледяных копий: сперва видны тонкие лучи, по ним и бьёт. Столб закрывает. */
    private void lances(LivingEntity target, int from) {
        later(from, l -> {
            Vec3 hand = tip(target, 2.3), d = target.position().add(0, 0.9, 0).subtract(hand);
            int n = phase >= 3 ? 5 : 3;
            for (int i = 0; i < n; i++) {
                Vec3 dir = d.normalize().yRot((float) Math.toRadians((i - (n - 1) / 2.0) * 16));
                Vec3 end = level().clip(new ClipContext(hand, hand.add(dir.scale(20)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getLocation();
                for (int t = 0; t < Spell.LANCE.warn; t += 4) later(t + 1, s -> Fx.send(s, Fx.Kind.RAY, hand, end.subtract(hand), SigilArt.Element.FROST.color, 0.2f));
                later(Spell.LANCE.warn, s -> {
                    Fx.sigil(s, Sigil.FROST_LANCE, SigilArt.ACT, hand, end.subtract(hand), 1f);
                    s.playSound(null, BlockPos.containing(end), net.minecraft.sounds.SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 0.8f, 0.8f);
                    for (LivingEntity e : s.getEntitiesOfClass(LivingEntity.class, new AABB(hand, end).inflate(1), MadMage::foe)) {
                        if (e.getBoundingBox().inflate(0.35).clip(hand, end).isEmpty()) continue;
                        if (e.hurt(damageSources().indirectMagic(this, this), Spell.LANCE.damage)) e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
                    }
                });
            }
        });
    }

    /** Молния достаёт того, кого маг видит, и перескакивает на стоящих рядом. */
    private void chain(LivingEntity target, int from) {
        for (int t = 0; t < Spell.CHAIN.warn; t += 3) later(from + t, l -> l.sendParticles(Fx.spark(SigilArt.Element.STORM.color, 1.1f), tip().x, tip().y, tip().z, 5, 0.25, 0.25, 0.25, 0.08));
        later(from + Spell.CHAIN.warn, l -> {
            Vec3 at = tip(target, 2.3);
            if (!target.isAlive() || !sees(at, target)) { // спрятался — разряд уходит в столб
                Vec3 end = level().clip(new ClipContext(at, target.position().add(0, 1, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getLocation();
                Fx.sigil(l, Sigil.CHAIN_LIGHTNING, SigilArt.ACT, at, end.subtract(at), 0);
                return;
            }
            Set<LivingEntity> hit = new HashSet<>();
            LivingEntity e = target;
            while (e != null && hit.size() < 4) {
                Vec3 to = e.position().add(0, e.getBbHeight() * 0.6, 0);
                Fx.sigil(l, Sigil.CHAIN_LIGHTNING, SigilArt.ACT, at, to.subtract(at), hit.size());
                hit.add(e);
                if (foe(e)) e.hurt(damageSources().indirectMagic(this, this), Spell.CHAIN.damage);
                at = to;
                LivingEntity next = null;
                for (LivingEntity o : foes(l, e.position(), 5)) if (!hit.contains(o) && (next == null || o.distanceToSqr(e) < next.distanceToSqr(e))) next = o;
                e = next;
            }
        });
    }

    /** Порыв от мага: почти без урона, но сдувает на ловушки и к стене. */
    private void gust(LivingEntity target, int from) {
        later(from + Spell.GUST.warn, l -> {
            Vec3 at = position().add(0, 1.2, 0), d = target.position().subtract(position()).multiply(1, 0, 1);
            Vec3 n = d.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, yBodyRot) : d.normalize();
            Fx.sigil(l, Sigil.GUST, SigilArt.ACT, at, n.scale(11), 0.55f);
            l.playSound(null, blockPosition(), net.minecraft.sounds.SoundEvents.BREEZE_SHOOT, SoundSource.HOSTILE, 1.2f, 0.8f);
            for (LivingEntity e : foes(l, position(), 11)) {
                Vec3 to = e.position().subtract(position()).multiply(1, 0, 1);
                if (to.lengthSqr() > 1 && to.normalize().dot(n) < 0.8 || !sees(at, e)) continue;
                e.hurt(damageSources().indirectMagic(this, this), Spell.GUST.damage);
                push(e, position(), 1.7, 0.35);
            }
        });
    }

    /** Три борозды каменных шипов расходятся от мага. */
    private void spikes(LivingEntity target, int from) {
        later(from + Spell.SPIKES.warn / 2, l -> {
            Vec3 o = new Vec3(getX(), floor(), getZ()), d = target.position().subtract(o).multiply(1, 0, 1);
            Vec3 n = d.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, yBodyRot) : d.normalize();
            Set<UUID> hit = new HashSet<>();
            for (int lane = -1; lane <= 1; lane++) {
                Vec3 dir = n.yRot((float) Math.toRadians(lane * 24));
                Fx.send(l, Fx.Kind.FISSURE, o, dir.scale(12), SigilArt.Element.STONE.color, 1f);
                for (int step = 1; step <= 11; step++) {
                    Vec3 at = o.add(dir.scale(step + 0.5));
                    later(Spell.SPIKES.warn / 2 + step, s -> spike(s, at, hit));
                }
            }
        });
    }

    private void spike(ServerLevel level, Vec3 at, Set<UUID> hit) {
        if (at.subtract(middle()).horizontalDistance() > MageMath.ARENA || !level.getBlockState(BlockPos.containing(at)).getCollisionShape(level, BlockPos.containing(at)).isEmpty()) return;
        ElementSigils.raiseSpike(level, BlockPos.containing(at), at.x, at.z, 0.85f + random.nextFloat() * 0.3f);
        for (LivingEntity e : foes(level, at, 0.95)) {
            if (e.getY() - at.y > 1.6 || !hit.add(e.getUUID())) continue;
            if (!e.hurt(damageSources().indirectMagic(this, this), Spell.SPIKES.damage)) continue;
            e.push(0, 0.55, 0);
            e.hurtMarked = true;
        }
    }

    private void tickPulls(ServerLevel level) {
        for (Iterator<Pull> it = pulls.iterator(); it.hasNext(); ) {
            Pull p = it.next();
            int t = tickCount - p.start();
            if (tickCount >= p.end()) {
                it.remove();
                Fx.sigil(level, Sigil.VORTEX, SigilArt.END, p.at(), Vec3.ZERO, 5f);
                level.playSound(null, BlockPos.containing(p.at()), Reg.sfx("fx.blast"), SoundSource.HOSTILE, 0.8f, 1.1f);
                for (LivingEntity e : foes(level, p.at(), 2.4)) if (e.hurt(damageSources().indirectMagic(this, this), Spell.VORTEX.damage)) push(e, p.at(), 0.7, 0.4);
                continue;
            }
            if (t % 10 == 0) Fx.sigil(level, Sigil.VORTEX, SigilArt.ACT, p.at(), Vec3.ZERO, 5f);
            if (t < 8) continue; // дать отойти
            for (LivingEntity e : foes(level, p.at(), 5)) {
                Vec3 d = p.at().subtract(e.position()).multiply(1, 0, 1);
                double len = d.length();
                if (len < 0.4) continue;
                d = d.scale(0.055 / len);
                e.push(d.x, 0, d.z);
                e.hurtMarked = true;
            }
        }
    }

    // ---------- скачок и руны ----------

    public void blink(ServerLevel level, LivingEntity target) {
        BossAnims.play(this, "blink");
        later(BossAnims.lead(this, 0.3), l -> {
            Vec3 to = away(target);
            if (to == null) return;
            traps.add(new Trap(new Vec3(getX(), floor(), getZ()), tickCount));
            jump(l, to);
        });
        busy(18);
    }

    /** Свободное место подальше от цели; null — такого не нашлось. */
    @Nullable
    private Vec3 away(LivingEntity target) {
        Vec3 c = middle(), best = null;
        for (int i = 0; i < 16; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = 2 + random.nextDouble() * (MageMath.ROAM - 2);
            Vec3 at = new Vec3(c.x + Math.cos(a) * r, floor() + HOVER, c.z + Math.sin(a) * r);
            if (at.distanceTo(target.position()) < MageMath.BLINK_MIN || !level().noCollision(this, getDimensions(getPose()).makeBoundingBox(at))) continue;
            if (best == null || at.distanceToSqr(target.position()) > best.distanceToSqr(target.position())) best = at;
        }
        return best;
    }

    private void jump(ServerLevel level, Vec3 to) {
        Fx.sigil(level, Sigil.TRANSFER, SigilArt.ACT, position(), Vec3.ZERO, 1f);
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.blink"), SoundSource.HOSTILE, 1.4f, 1f);
        teleportTo(to.x, to.y, to.z);
        setDeltaMovement(Vec3.ZERO);
        Fx.sigil(level, Sigil.TRANSFER, SigilArt.ACT, to, new Vec3(1, 0, 0), 1f);
    }

    private void tickTraps(ServerLevel level) {
        for (Iterator<Trap> it = traps.iterator(); it.hasNext(); ) {
            Trap trap = it.next();
            int age = tickCount - trap.start();
            if (age % 16 == 0) Fx.send(level, Fx.Kind.MARK, trap.at().add(0, 0.03, 0), VIOLET, (float) MageMath.TRAP_RADIUS);
            if (age > MageMath.TRAP_LIFE) it.remove();
            else if (age >= MageMath.TRAP_ARM && !foes(level, trap.at(), MageMath.TRAP_RADIUS).isEmpty()) {
                it.remove();
                burst(level, trap.at(), MageMath.TRAP_RADIUS + 0.4, MageMath.TRAP_DAMAGE);
            }
        }
    }

    /** Руны загораются там, где цель сейчас, и рвутся через секунду с небольшим: надо не стоять. */
    public void runes(ServerLevel level, LivingEntity target) {
        BossAnims.play(this, "runes");
        int from = BossAnims.lead(this, 0.4), n = MageMath.runes(phase);
        for (int i = 0; i < n; i++) {
            later(from + i * MageMath.RUNE_EVERY, l -> {
                Vec3 at = onFloor(target.position());
                Fx.send(l, Fx.Kind.AIM, at.add(0, 0.03, 0), VIOLET, (float) MageMath.RUNE_RADIUS);
                l.playSound(null, BlockPos.containing(at), Reg.sfx("entity.mad_mage.rune"), SoundSource.HOSTILE, 1f, 1f);
                later(MageMath.RUNE_WARN, s -> burst(s, at, MageMath.RUNE_RADIUS, MageMath.RUNE_DAMAGE));
            });
        }
        busy(from + n * MageMath.RUNE_EVERY + 10);
    }

    private void burst(ServerLevel level, Vec3 at, double r, float damage) {
        Fx.send(level, Fx.Kind.GEYSER, at, VIOLET, 2.2f);
        level.playSound(null, BlockPos.containing(at), Reg.sfx("entity.mad_mage.rune_burst"), SoundSource.HOSTILE, 1.2f, 0.95f + random.nextFloat() * 0.1f);
        for (LivingEntity e : foes(level, at, r)) if (e.getY() - at.y < 2 && e.hurt(damageSources().indirectMagic(this, this), damage)) push(e, at, 0.35, 0.4);
    }

    // ---------- зеркальные двойники ----------

    public List<MageDouble> mirrors(ServerLevel level) {
        return level.getEntitiesOfClass(MageDouble.class, new AABB(home()).inflate(24), d -> d.isAlive() && d.serves(this));
    }

    /** Маг и ложные двойники встают кольцом; у настоящего посох в правой руке. */
    public void doubles(ServerLevel level) {
        BossAnims.play(this, "doubles");
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.doubles"), SoundSource.HOSTILE, 1.8f, 1f);
        int n = MageMath.doubles(phase) + 1, mine = random.nextInt(n);
        double turn = random.nextDouble() * Math.PI * 2;
        doublesUntil = tickCount + MageMath.DOUBLES_TICKS;
        Vec3 c = middle();
        for (int i = 0; i < n; i++) {
            double[] o = MageMath.ring(i, n, turn);
            Vec3 at = new Vec3(c.x + o[0], floor() + HOVER, c.z + o[1]);
            if (i == mine) {
                post = at;
                jump(level, at);
                continue;
            }
            MageDouble d = Reg.MAGE_DOUBLE.get().create(level);
            if (d == null) continue;
            d.moveTo(at.x, at.y, at.z, getYRot(), 0);
            d.setMage(this);
            level.addFreshEntity(d);
            Fx.sigil(level, Sigil.TRANSFER, SigilArt.ACT, at, new Vec3(1, 0, 0), 1f);
        }
    }

    public boolean mirrored() {
        return doublesUntil >= 0;
    }

    private void tickDoubles(ServerLevel level) {
        if (doublesUntil < 0) return;
        List<MageDouble> all = mirrors(level);
        int left = doublesUntil - tickCount;
        if (left <= 0 || all.isEmpty()) { // время вышло или все ложные разбиты
            for (MageDouble d : all) d.vanish();
            doublesUntil = -1;
            busy(12);
            return;
        }
        LivingEntity target = getTarget();
        if (target == null || left % 48 != 0) return;
        BossAnims.play(this, "pages"); // колдуют разом — по движению настоящего не узнать
        for (MageDouble d : all) BossAnims.play(d, "pages");
        later(BossAnims.lead(this, 0.45), l -> {
            if (!target.isAlive()) return;
            fan(l, this, book(this), target, 1);
            for (MageDouble d : mirrors(l)) fan(l, d, book(d), target, 1);
        });
    }

    // ---------- Хоровод печатей ----------

    public void round(ServerLevel level) {
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.round"), SoundSource.HOSTILE, 2f, 1f);
        round = MageMath.sequence(MageMath.steps(danced++), random::nextInt);
        roundStart = tickCount + 16;
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.mage_round"), true);
    }

    /** Порядок секторов нынешнего Хоровода (для тестов и отладочной сцены). */
    public int[] roundOrder() {
        return round.clone();
    }

    /** На каком тике Хоровод; −1 — его нет, отрицательные до −1 — замах. */
    public int roundAge() {
        return roundStart < 0 ? -1 : tickCount - roundStart;
    }

    private void tickRound(ServerLevel level) {
        if (roundStart < 0) return;
        int t = tickCount - roundStart;
        Vec3 c = middle().add(0, 0.04, 0);
        for (int i = 0; i < round.length; i++) {
            if (t == MageMath.showAt(i)) {
                Fx.send(level, Fx.Kind.SECTOR, c, new Vec3(round[i], 0, MageMath.SHOW_EVERY), 0xFFFFFF, (float) MageMath.ARENA);
                level.playSound(null, home(), Reg.sfx("entity.mad_mage.note"), SoundSource.HOSTILE, 1.8f, 0.7f + 0.12f * round[i]); // у каждого сектора своя высота
            }
            if (t == MageMath.beatAt(i, round.length) - MageMath.BEAT_EVERY) // отсчёт: кольцо дойдёт до края точно к удару; какой сектор — не подсказывает
                Fx.send(level, Fx.Kind.SECTOR, c, new Vec3(0, 2, MageMath.BEAT_EVERY), VIOLET, (float) MageMath.ARENA);
            if (t == MageMath.beatAt(i, round.length)) beat(level, round[i]);
        }
        if (t < MageMath.roundTicks(round.length)) return;
        roundStart = -1;
        busy(10);
    }

    /** Удар Хоровода: весь пол, кроме одного сектора. */
    public void beat(ServerLevel level, int safe) {
        Vec3 c = middle();
        Fx.send(level, Fx.Kind.SECTOR, c.add(0, 0.04, 0), new Vec3(safe, 1, 12), VIOLET, (float) MageMath.ARENA);
        level.playSound(null, home(), Reg.sfx("entity.mad_mage.round_burst"), SoundSource.HOSTILE, 2f, 1f);
        for (LivingEntity e : foes(level, c, MageMath.ARENA + 1)) {
            if (e.getY() - c.y > 3 || e.getY() - c.y < -1 || MageMath.sector(e.getX() - c.x, e.getZ() - c.z) == safe) continue;
            if (!e.hurt(damageSources().indirectMagic(this, this), MageMath.ROUND_DAMAGE)) continue;
            e.push(0, 0.45, 0);
            e.hurtMarked = true;
        }
    }

    // ---------- урон ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean real = !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
        if (!level().isClientSide && real && stunned()) amount *= MageMath.STAGGER_FACTOR;
        float before = getHealth();
        if (!super.hurt(source, amount)) return false;
        if (!(level() instanceof ServerLevel level) || !isAlive() || !real) return true;
        if (theftStart >= 0) hurtSince += Math.max(0, before - getHealth());
        if (mirrored() && source.getEntity() instanceof Player) stagger(level); // нашли настоящего
        return true;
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
        return Reg.sfx("entity.mad_mage.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 140;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.mad_mage.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.mad_mage.death");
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
        if (lectern != null) tag.put("Lectern", NbtUtils.writeBlockPos(lectern));
        tag.putBoolean("Scaled", scaled);
        tag.putInt("Phase", phase);
        tag.putInt("Danced", danced);
    }

    /** Карты не сохраняются: замок на печати игрока и так снимется сам. */
    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        lectern = NbtUtils.readBlockPos(tag, "Lectern").orElse(null);
        scaled = tag.getBoolean("Scaled");
        phase = Math.max(1, tag.getInt("Phase"));
        danced = tag.getInt("Danced");
        entityData.set(PHASE, phase);
        if (hasCustomName()) bar.setName(getDisplayName());
    }

    // ---------- GeckoLib ----------

    @Nullable
    @Override
    public String pose() {
        if (stunned()) return "dazed";
        return switch (entityData.get(MOOD)) {
            case 1 -> "steal";
            case 2 -> "dance";
            default -> null;
        };
    }

    /** Один темп во всех фазах: нить и Хоровод разыграны по тикам. */
    @Override
    public double pace() {
        return 1;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "mad_mage");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
