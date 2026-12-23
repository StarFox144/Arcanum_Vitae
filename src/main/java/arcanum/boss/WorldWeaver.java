package arcanum.boss;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.boss.logic.WeaverMath;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Config;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.essence.logic.EssenceTree;
import arcanum.research.ResearchLogic;
import arcanum.underside.WeaveCellBlock;
import arcanum.underside.logic.LockMath;
import arcanum.warp.Warp;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ткач Миров (19.4) — финальный босс. 800 HP (+50 % за каждого лишнего игрока). Парит над ареной Сердца Изнанки.
 * <ul>
 *   <li>Фаза 1 (100–60 %): плетёт нити — хорды через арену на высоте голени; касание — 4 урона и +1 временного
 *   Помутнения, перепрыгнуть можно.</li>
 *   <li>Фаза 2 (60–30 %): арена становится полем Плетения — три нити из пар якорей на полу; встань на узел между
 *   якорями с кристаллом звена, родственного обоим, — нить связана. Пока не связаны все три, Ткача держит щит.
 *   Эссенции падают на арену во время боя.</li>
 *   <li>Фаза 3 (30–0 %): рвёт реальность — эхо Стража Порога, Матери Слизи и Глушителя Хора.</li>
 * </ul>
 * п. 4.87: всю битву — челнок (летит в дальнего и возвращается; отбитый ударом бьёт Ткача и сбивает плетение) и
 * петли под ногами; с фазы 2 — полосы Основы поперёк арены; в фазе 3 — разрывы, что тянут к себе. Нити, петли,
 * полосы и разрывы тикают в {@link #tick()} — идут и у Ткача без ИИ (тесты, отладка).
 * Дроп — Нить Мироздания, достижение и финальная запись журнала.
 */
public class WorldWeaver extends Monster implements ArenaBoss, BossStage.Staged, GeoEntity {
    // ---------- GeckoLib (п. 4.50): анимации — BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "world_weaver");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/world_weaver");
    public static final ResourceLocation FINALE = ArcanumMod.rl("underside/world_thread");
    public static final ResourceLocation ADVANCEMENT = ArcanumMod.rl("world_weaver");
    private static final DustParticleOptions THREAD_WARN = new DustParticleOptions(new Vector3f(0.6f, 0.5f, 0.8f), 0.7f);
    private static final DustParticleOptions THREAD_LIVE = new DustParticleOptions(new Vector3f(1f, 0.85f, 0.4f), 1.1f);

    /** п. 4.87: челнок в полёте — в руке модели его нет. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> SHUTTLE_OUT =
            net.minecraft.network.syncher.SynchedEntityData.defineId(WorldWeaver.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);

    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.world_weaver"),
            BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_10);
    @Nullable
    private BlockPos home;
    private boolean scaled;
    private int phase = 1;
    private boolean echoes;
    private long seed = 0x7EA7E5L;
    private int threadIn = WeaverMath.THREAD_INTERVAL[0], whipIn = WeaverMath.WHIP_INTERVAL, dropIn = 60, idle;
    private int shuttleIn = 100, snareIn = 150, warpIn = 60, riftIn = 80, stagger;
    /** Ось плетения (радианы): нити и полосы Основы ложатся вдоль неё, она медленно поворачивается. */
    private double weaveAngle;
    /** Удар отбитым челноком — мимо щита поля. */
    private boolean piercing;
    private static final int GOLD = 0xF8D860, DIM_GOLD = 0x9A7A3A, RIFT = 0x8A5AD0, CLOTH = 0x3A2A6E;

    /** Нить поля Плетения: якоря A и C, узел между ними; done — связана. */
    public static final class Link {
        public final BlockPos a, node, c;
        public final String ea, ec;
        public boolean done;

        Link(BlockPos a, String ea, BlockPos node, BlockPos c, String ec, boolean done) {
            this.a = a;
            this.ea = ea;
            this.node = node;
            this.c = c;
            this.ec = ec;
            this.done = done;
        }
    }

    /** Нить: хорда на высоте над полом, её смещение поперёк оси плетения; кого уже задела. */
    public static final class Thread {
        public final double[] chord;
        public final double offset;
        public int age;
        final Set<UUID> hit = new HashSet<>();

        public Thread(double[] chord) {
            this(chord, 0);
        }

        public Thread(double[] chord, double offset) {
            this.chord = chord;
            this.offset = offset;
        }
    }

    /** Петля: центр на полу, когда затянется; кого уже поймала. */
    public record Snare(Vec3 at, int due) {}

    /** Полосы Основы: направление (радианы, как у нитей), сдвиг поперёк, когда жгут; кого уже обожгли. */
    public record Stripes(double angle, double shift, int burn, Set<UUID> hit) {}

    /** Разрыв: центр (на высоте груди), когда исчезнет. */
    public record Rift(Vec3 at, int end) {}

    private final List<Snare> snares = new ArrayList<>();
    private final List<Stripes> stripes = new ArrayList<>();
    private final List<Rift> rifts = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    /** Что лежало на месте клеток поля (вернуть после боя). */
    private final List<BlockPos> cells = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private final java.util.Map<UUID, Long> zapped = new java.util.HashMap<>();

    // п. 4.98: прялка, полог, иглы
    private int reelIn = WeaverMath.REEL_FIRST, canopyIn = WeaverMath.CANOPY_FIRST, needleIn = WeaverMath.NEEDLE_FIRST;
    /** Прялка: тик хода (−1 — нет), стартовый угол нити; кого уже задела. */
    private int reelAge = -1;
    private double reelStart;
    private final Set<UUID> reelHit = new HashSet<>();
    /** Полог: тик хода (−1 — нет), зерно прорех и их число. */
    private int canopyAge = -1, canopyCount;
    private long canopySeed;

    /** Метка иглы: за кем следит, на каком тике ставится. */
    public record NeedleMark(UUID target, int at) {}

    /** Игла: куда падает (пол), на каком тике. */
    public record Needle(Vec3 at, int due) {}

    private final List<NeedleMark> needleMarks = new ArrayList<>();
    private final List<Needle> needles = new ArrayList<>();

    public WorldWeaver(EntityType<? extends WorldWeaver> type, Level level) {
        super(type, level);
        xpReward = 500;
        setPersistenceRequired();
        setNoGravity(true);
        noPhysics = true;
        bar.setPlayBossMusic(true);
    }

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SHUTTLE_OUT, false);
        builder.define(ARRIVAL, 0);
    }

    public boolean shuttleOut() {
        return entityData.get(SHUTTLE_OUT);
    }

    public void setShuttleOut(boolean out) {
        entityData.set(SHUTTLE_OUT, out);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, WeaverMath.HEALTH)
                .add(Attributes.ARMOR, 10)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.FOLLOW_RANGE, WeaverMath.RANGE);
    }

    // ---------- Арена ----------

    /** Ткача призывает ритуал, а не Сердце лабиринта. */
    @Override
    @Nullable
    public BlockPos heart() {
        return null;
    }

    /** Центр арены на уровне ног игроков (над центральным блоком пола). */
    @Override
    public BlockPos home() {
        if (home == null) home = blockPosition();
        return home;
    }

    @Override
    public void setArena(BlockPos home, @Nullable BlockPos heart) {
        this.home = home.immutable();
    }

    public int phase() {
        return phase;
    }

    public List<Link> links() {
        return links;
    }

    public List<Thread> threads() {
        return threads;
    }

    public List<Snare> snares() {
        return snares;
    }

    public List<Stripes> stripes() {
        return stripes;
    }

    public List<Rift> rifts() {
        return rifts;
    }

    /** Сбит отбитым челноком: тиков до конца оглушения. */
    public int stagger() {
        return stagger;
    }

    public boolean shielded() {
        if (phase != 2) return false;
        for (Link l : links) if (!l.done) return true;
        return false;
    }

    public void scaleHealth(ServerLevel level) {
        scaled = true;
        int players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.PLAYER_RADIUS), p -> !p.isSpectator()).size();
        float max = BossMath.scaledHealth(WeaverMath.HEALTH, Math.max(1, players), Config.BOSS_HEALTH_MULTIPLIER.get());
        AttributeInstance hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(max);
        setHealth(max);
    }

    // ---------- Полёт ----------

    public Vec3 orbitPoint(int tick) {
        double a = 2 * Math.PI * (tick % WeaverMath.ORBIT_TICKS) / WeaverMath.ORBIT_TICKS;
        Vec3 c = Vec3.atBottomCenterOf(home());
        return new Vec3(c.x + Math.cos(a) * WeaverMath.ORBIT_RADIUS, c.y + WeaverMath.HOVER + Math.sin(tick * 0.05) * 0.4,
                c.z + Math.sin(a) * WeaverMath.ORBIT_RADIUS);
    }

    @Override
    public void travel(Vec3 input) {
        if (isControlledByLocalInstance()) {
            move(MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(0.8));
        }
        calculateEntityAnimation(false);
    }

    @Override
    public void tick() {
        noPhysics = true;
        super.tick();
        noPhysics = true;
        setNoGravity(true);
        if (level() instanceof ServerLevel level && isAlive()) {
            stage.tick(level, this::arising);
            tickHazards(level);
            if (tickCount % 10 == 0 && shuttleOut() && level.getEntitiesOfClass(WeaverShuttle.class, getBoundingBox().inflate(48), s -> s.thrownBy(this)).isEmpty()) {
                setShuttleOut(false);
            }
        }
    }

    /** Нити, петли, полосы и разрывы — уже сотканы, идут сами (и у Ткача без ИИ). */
    public void tickHazards(ServerLevel level) {
        tickThreads(level);
        tickSnares(level);
        tickStripes(level);
        tickRifts(level);
        tickReel(level);
        tickCanopy(level);
        tickNeedles(level);
    }

    /** Где рука с челноком (правая верхняя): перед грудью и чуть вправо. */
    public Vec3 handPos() {
        float yaw = yBodyRot * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), right = new Vec3(-fwd.z, 0, fwd.x);
        return position().add(0, getBbHeight() * 0.68, 0).add(fwd.scale(0.7)).subtract(right.scale(0.9));
    }

    /** Повернуться к цели (не больше 10° за тик). */
    private void face(Vec3 at) {
        double dx = at.x - getX(), dz = at.z - getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        float want = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        float yaw = Mth.approachDegrees(getYRot(), want, 10f);
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    /** Кого задевают сотканные опасности: игроки (не в творческом) и мобы, кроме эха и самого Ткача. */
    private boolean foe(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof WorldWeaver || (e instanceof Echo x && x.echo())) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.getAbilities().invulnerable;
        return true;
    }

    private List<LivingEntity> foesNear(ServerLevel level, Vec3 at, double r) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r, 3, r), this::foe);
    }

    // ---------- Ход боя ----------

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level)) return;
        tickFight(level);
    }

    public void tickFight(ServerLevel level) {
        if (!scaled) scaleHealth(level);
        bar.setProgress(getHealth() / getMaxHealth());
        // п. 4.98: на время прялки — в середину арены, над Матрицей (нить идёт из-под неё)
        Vec3 target = reelAge >= 0 ? Vec3.atBottomCenterOf(home()).add(0, WeaverMath.REEL_HOVER, 0) : orbitPoint(tickCount);
        Vec3 d = target.subtract(position());
        if (d.lengthSqr() > 100) teleportTo(target.x, target.y, target.z);
        else setDeltaMovement(d.scale(0.1));
        List<ServerPlayer> players = playersAtArena(level);
        if (players.isEmpty()) {
            if (++idle > WeaverMath.RESET_IDLE) reset(level);
            return;
        }
        idle = 0;
        updatePhase(level);
        ServerPlayer near = null;
        for (ServerPlayer p : players) if (near == null || p.distanceToSqr(this) < near.distanceToSqr(this)) near = p;
        if (reelAge >= 0) {
            double a = WeaverMath.reelAngle(reelStart, reelAge);
            face(position().add(Math.cos(a) * 4, 0, Math.sin(a) * 4)); // смотрит вдоль нити
        } else if (near != null) face(near.position());
        // п. 4.87: отбитый челнок сбил плетение — Ткач оседает, атаки ждут
        if (stagger > 0) {
            stagger--;
            if (tickCount % 4 == 0) level.sendParticles(Fx.spark(0xFFF4C0, 1.2f), getX(), getY() + 2.4, getZ(), 4, 0.6, 0.6, 0.6, 0.05);
            return;
        }
        // руки начинают движение заранее: нить и хлыст появляются в кадр анимации (п. 4.50)
        if (threadIn == BossAnims.lead(this, 0.4) + 1) BossAnims.play(this, "weave");
        if (--threadIn <= 0) {
            threadIn = WeaverMath.THREAD_INTERVAL[phase - 1];
            weaveThread(level);
        }
        // п. 4.98: прялка (все фазы), полог (с фазы 2), иглы (фаза 3); прялка и полог — не вместе
        if (--reelIn <= 0 && reelAge < 0 && canopyAge < 0) {
            reelIn = WeaverMath.REEL_INTERVAL;
            reel(level, near);
        }
        if (phase >= 2 && --canopyIn <= 0 && reelAge < 0 && canopyAge < 0) {
            canopyIn = WeaverMath.CANOPY_INTERVAL;
            canopy(level, players.size());
        }
        if (phase == 3 && --needleIn <= 0) {
            needleIn = WeaverMath.NEEDLE_INTERVAL;
            needles(level, players);
        }
        // пока идут прялка и полог, руки заняты: хлыст, челнок и петли ждут
        if (reelAge < 0 && canopyAge < 0) {
            if (whipIn == BossAnims.lead(this, 0.42) + 1) BossAnims.play(this, "whip");
            if (--whipIn <= 0) {
                whipIn = WeaverMath.WHIP_INTERVAL;
                whip(level, players);
            }
            if (shuttleIn == BossAnims.lead(this, 0.3) + 1) BossAnims.play(this, "throw");
            if (--shuttleIn <= 0) {
                shuttleIn = WeaverMath.SHUTTLE_INTERVAL;
                throwShuttle(level, players);
            }
            if (snareIn == BossAnims.lead(this, 0.35) + 1) BossAnims.play(this, "snare");
            if (--snareIn <= 0) {
                snareIn = WeaverMath.SNARE_INTERVAL;
                snare(level, players);
            }
        }
        if (phase >= 2) {
            if (warpIn == BossAnims.lead(this, 0.4) + 1) BossAnims.play(this, "warp");
            if (--warpIn <= 0) {
                warpIn = WeaverMath.WARP_INTERVAL;
                warpStripes(level);
            }
        }
        if (phase == 3) {
            if (riftIn == BossAnims.lead(this, 0.5) + 1) BossAnims.play(this, "rend");
            if (--riftIn <= 0) {
                riftIn = WeaverMath.RIFT_INTERVAL;
                rend(level, players);
            }
        }
        if (phase == 2 && shielded()) {
            if (tickCount % 10 == 0) tickField(level, players);
            if (--dropIn <= 0) {
                dropIn = WeaverMath.DROP_INTERVAL;
                dropEssences(level);
            }
            if (tickCount % 5 == 0) level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), getX(), getY() + 1.6, getZ(), 6, 0.8, 1.2, 0.8, 0.01);
        }
    }

    public List<ServerPlayer> playersAtArena(ServerLevel level) {
        List<ServerPlayer> out = new ArrayList<>();
        Vec3 c = Vec3.atCenterOf(home());
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && !p.getAbilities().invulnerable && p.distanceToSqr(c) <= WeaverMath.RANGE * WeaverMath.RANGE) out.add(p);
        }
        return out;
    }

    public void updatePhase(ServerLevel level) {
        int p = WeaverMath.phase(getHealth(), getMaxHealth());
        if (p <= phase) return;
        if (phase == 1) {
            phase = 2;
            raiseField(level);
            warpIn = 50;
            BossAnims.play(this, "roar");
            announce(level, "message.arcanum.weaver_phase2");
        } else if (phase == 2 && !shielded()) {
            phase = 3;
            if (!echoes) summonEchoes(level);
            riftIn = 60;
            BossAnims.play(this, "roar");
            announce(level, "message.arcanum.weaver_phase3");
        }
    }

    private void announce(ServerLevel level, String key) {
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GOLD), true);
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.world_weaver.roar"), SoundSource.HOSTILE, 2f, 1f);
    }

    // ---------- Фаза 1: нити ----------

    /** Новая нить — хорда через арену (концы на окружности радиуса 14). */
    public Thread weaveThread(ServerLevel level) {
        // п. 4.87: нити параллельны — ось поворачивается понемногу, смещение — свободное от живых нитей
        weaveAngle += WeaverMath.THREAD_TURN * (random.nextBoolean() ? 1 : 0.6);
        double[] used = new double[threads.size()];
        for (int i = 0; i < used.length; i++) used[i] = threads.get(i).offset;
        double offset = WeaverMath.freeOffset(used, random.nextDouble());
        Thread t = new Thread(WeaverMath.parallelChord(weaveAngle, offset), offset);
        threads.add(t);
        level.playSound(null, blockPosition(), SoundEvents.CROSSBOW_LOADING_MIDDLE.value(), SoundSource.HOSTILE, 1f, 0.6f);
        return t;
    }

    /** Нити живут 4 сек: секунду тлеют, потом режут; касание — урон и Помутнение. */
    public void tickThreads(ServerLevel level) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        double y = c.y + WeaverMath.THREAD_HEIGHT;
        for (var it = threads.iterator(); it.hasNext(); ) {
            Thread t = it.next();
            int age = t.age++;
            if (age >= WeaverMath.THREAD_LIFE) {
                it.remove();
                continue;
            }
            boolean live = age >= WeaverMath.THREAD_WARN;
            if (age % 4 == 0) {
                double len = Math.hypot(t.chord[2] - t.chord[0], t.chord[3] - t.chord[1]);
                int n = (int) (len * (live ? 0.5 : 0.8));
                for (int i = 0; i <= n; i++) {
                    double f = i / (double) n;
                    level.sendParticles(live ? THREAD_LIVE : THREAD_WARN, c.x + t.chord[0] + (t.chord[2] - t.chord[0]) * f, y,
                            c.z + t.chord[1] + (t.chord[3] - t.chord[1]) * f, 1, 0, 0, 0, 0);
                }
                // п. 4.87: натянутая нить — тонкий сплошной луч (видно, где перепрыгивать)
                if (live) Fx.send(level, Fx.Kind.RAY, new Vec3(c.x + t.chord[0], y, c.z + t.chord[1]),
                        new Vec3(t.chord[2] - t.chord[0], 0, t.chord[3] - t.chord[1]), GOLD, 0.3f);
            }
            if (!live) continue;
            for (LivingEntity p : foesNear(level, c, WeaverMath.THREAD_RING + 1)) {
                if (t.hit.contains(p.getUUID())) continue;
                if (!WeaverMath.touches(t.chord, p.getX() - c.x, p.getZ() - c.z, p.getY() - c.y)) continue;
                t.hit.add(p.getUUID());
                p.hurt(damageSources().indirectMagic(this, this), WeaverMath.THREAD_DAMAGE);
                if (p instanceof ServerPlayer pl) Warp.addEvent(pl, WeaverMath.THREAD_WARP);
            }
        }
    }

    /** Удар нитью по ближайшему игроку, если его видно. */
    public boolean whip(ServerLevel level, List<? extends LivingEntity> players) {
        LivingEntity best = null;
        for (LivingEntity p : players) if (best == null || p.distanceToSqr(this) < best.distanceToSqr(this)) best = p;
        if (best == null || !hasLineOfSight(best)) return false;
        Vec3 from = handPos(), step = best.getBoundingBox().getCenter().subtract(from);
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_RIPTIDE_1.value(), SoundSource.HOSTILE, 1f, 1.4f);
        // п. 4.87: хлыст — сплошной луч (у BEAM на конце знак-глиф)
        Fx.send(level, Fx.Kind.RAY, from, step, GOLD, 0.6f);
        return best.hurt(damageSources().indirectMagic(this, this), WeaverMath.WHIP_DAMAGE);
    }

    // ---------- п. 4.87: челнок, петля, основа, разрыв ----------

    /** Челнок — в самого дальнего игрока, которого видно (никого — в ближнего). */
    @Nullable
    public WeaverShuttle throwShuttle(ServerLevel level, List<? extends LivingEntity> targets) {
        LivingEntity best = null;
        for (LivingEntity p : targets) {
            if (!hasLineOfSight(p)) continue;
            if (best == null || p.distanceToSqr(this) > best.distanceToSqr(this)) best = p;
        }
        if (best == null) return null;
        WeaverShuttle s = new WeaverShuttle(level, this, best);
        level.addFreshEntity(s);
        setShuttleOut(true);
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_THROW.value(), SoundSource.HOSTILE, 1.4f, 0.7f);
        return s;
    }

    /** Отбитый челнок вернулся в Ткача: урон мимо щита и 3 сек без плетения. */
    public void struckByShuttle(ServerLevel level, WeaverShuttle shuttle, @Nullable net.minecraft.world.entity.Entity by) {
        stagger = WeaverMath.STAGGER;
        BossAnims.play(this, "stagger"); // п. 4.118: руки повисли, станок перекосился
        invulnerableTime = 0;
        piercing = true;
        hurt(damageSources().indirectMagic(shuttle, by), WeaverMath.SHUTTLE_REFLECT_DAMAGE);
        piercing = false;
        threads.clear();
        Fx.send(level, Fx.Kind.HIT, position().add(0, getBbHeight() * 0.6, 0), GOLD, 2f);
        level.playSound(null, blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 1.2f, 1.6f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 2f, 0.5f);
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.weaver_stagger").withStyle(ChatFormatting.GOLD), true);
    }

    /** Петли под ногами (до 4 целей): через 1.5 сек затягиваются. */
    public int snare(ServerLevel level, List<? extends LivingEntity> targets) {
        int n = 0;
        for (LivingEntity p : targets) {
            if (n >= WeaverMath.SNARE_MAX) break;
            Vec3 at = new Vec3(p.getX(), Vec3.atBottomCenterOf(home()).y + 0.05, p.getZ());
            snares.add(new Snare(at, tickCount + WeaverMath.SNARE_WARN));
            n++;
        }
        if (n > 0) level.playSound(null, blockPosition(), SoundEvents.CROSSBOW_QUICK_CHARGE_3.value(), SoundSource.HOSTILE, 1.6f, 0.6f);
        return n;
    }

    private void tickSnares(ServerLevel level) {
        for (Iterator<Snare> it = snares.iterator(); it.hasNext(); ) {
            Snare s = it.next();
            int left = s.due() - tickCount;
            if (left > 0) {
                if (left % 4 == 0) Fx.send(level, Fx.Kind.WAVE, s.at(), new Vec3(WeaverMath.SNARE_RADIUS, 0, 0), left > 10 ? DIM_GOLD : GOLD, 1f);
                continue;
            }
            it.remove();
            for (double r : new double[]{1.1, 0.6}) Fx.send(level, Fx.Kind.WAVE, s.at(), new Vec3(r, 0, 0), GOLD, 1f);
            level.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xE6FFF4C0), s.at().x, s.at().y + 0.3, s.at().z, 10, 0.5, 0.2, 0.5, 0.05);
            level.playSound(null, BlockPos.containing(s.at()), SoundEvents.CHAIN_PLACE, SoundSource.HOSTILE, 1.6f, 1.4f);
            for (LivingEntity e : foesNear(level, s.at(), WeaverMath.SNARE_RADIUS + 0.5)) {
                if (!WeaverMath.inSnare(e.getX() - s.at().x, e.getZ() - s.at().z, e.getY() - s.at().y)) continue;
                e.hurt(damageSources().indirectMagic(this, this), WeaverMath.SNARE_DAMAGE);
                e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, WeaverMath.SNARE_ROOT, 6));
                e.setDeltaMovement(0, Math.min(0, e.getDeltaMovement().y), 0);
                e.hurtMarked = true;
                if (e instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.weaver_snare"), true);
            }
        }
    }

    /** Полосы Основы поперёк арены — по очереди в двух направлениях. */
    public Stripes warpStripes(ServerLevel level) {
        Stripes s = new Stripes(weaveAngle, (random.nextDouble() - 0.5) * 2.4, tickCount + WeaverMath.WARP_WARN, new HashSet<>());
        stripes.clear();
        stripes.add(s);
        level.playSound(null, blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.6f, 1.6f);
        return s;
    }

    /** Полосы для тестов и отладки: заданное направление и сдвиг, жгут через warn тиков. */
    public Stripes warpStripes(double angle, double shift, int warn) {
        Stripes s = new Stripes(angle, shift, tickCount + warn, new HashSet<>());
        stripes.clear();
        stripes.add(s);
        return s;
    }

    private void tickStripes(ServerLevel level) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        for (Iterator<Stripes> it = stripes.iterator(); it.hasNext(); ) {
            Stripes s = it.next();
            int age = tickCount - s.burn();
            if (age >= WeaverMath.WARP_BURN) {
                it.remove();
                continue;
            }
            boolean burning = age >= 0;
            if (burning ? age % 3 == 0 : (-age) % 5 == 0) {
                double ux = Math.cos(s.angle()), uz = Math.sin(s.angle());
                for (double o : WeaverMath.stripeOffsets(s.shift())) {
                    double h = WeaverMath.stripeHalfLength(o);
                    if (h <= 0) continue;
                    Vec3 from = new Vec3(c.x - uz * o - ux * h, c.y + 0.12, c.z + ux * o - uz * h);
                    Vec3 dir = new Vec3(2 * h * ux, 0, 2 * h * uz);
                    Fx.send(level, Fx.Kind.RAY, from, dir, burning ? GOLD : DIM_GOLD, burning ? 0.9f : 0.3f);
                    if (burning && age == 0) {
                        for (double k = 0; k <= 2 * h; k += 1.5) {
                            Vec3 p = from.add(dir.normalize().scale(k));
                            level.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xE6FFF4C0), p.x, p.y + 0.1, p.z, 1, 0.1, 0.2, 0.1, 0.03);
                        }
                    }
                }
            }
            if (age == 0) level.playSound(null, blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 1.4f, 1.3f);
            if (!burning) continue;
            for (LivingEntity e : foesNear(level, c, WeaverMath.FLOOR_RADIUS + 1)) {
                if (s.hit().contains(e.getUUID())) continue;
                double across = WeaverMath.across(e.getX() - c.x, e.getZ() - c.z, s.angle());
                if (!WeaverMath.onStripe(across, s.shift(), e.getY() - c.y)) continue;
                s.hit().add(e.getUUID());
                e.hurt(damageSources().indirectMagic(this, this), WeaverMath.WARP_DAMAGE);
                e.igniteForSeconds(2);
            }
        }
    }

    /** Разрыв рядом с одним из игроков (не дальше 12 от центра), не больше двух сразу. */
    @Nullable
    public Rift rend(ServerLevel level, List<? extends LivingEntity> targets) {
        if (rifts.size() >= WeaverMath.RIFT_MAX || targets.isEmpty()) return null;
        LivingEntity t = targets.get(random.nextInt(targets.size()));
        Vec3 c = Vec3.atBottomCenterOf(home());
        double a = random.nextDouble() * Math.PI * 2, r = 2.5 + random.nextDouble() * 2;
        Vec3 at = new Vec3(t.getX() + Math.cos(a) * r, c.y + 1.2, t.getZ() + Math.sin(a) * r);
        Vec3 off = at.subtract(c).multiply(1, 0, 1);
        if (off.length() > 12) at = c.add(off.normalize().scale(12)).add(0, 1.2, 0);
        return openRift(level, at);
    }

    public Rift openRift(ServerLevel level, Vec3 at) {
        Rift rift = new Rift(at, tickCount + WeaverMath.RIFT_LIFE);
        rifts.add(rift);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y, at.z, 40, 0.4, 0.8, 0.4, 0.1);
        level.playSound(null, BlockPos.containing(at), SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, BlockPos.containing(at), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.4f, 0.6f);
        return rift;
    }

    private void tickRifts(ServerLevel level) {
        for (Iterator<Rift> it = rifts.iterator(); it.hasNext(); ) {
            Rift r = it.next();
            int left = r.end() - tickCount;
            if (left <= 0) {
                it.remove();
                level.sendParticles(ParticleTypes.REVERSE_PORTAL, r.at().x, r.at().y, r.at().z, 30, 0.3, 0.5, 0.3, 0.2);
                continue;
            }
            if (left % 3 == 0) Fx.send(level, Fx.Kind.VORTEX, r.at(), new Vec3(1 - left / (double) WeaverMath.RIFT_LIFE, 0, 0), RIFT, 2.2f);
            if (left % 20 == 0) level.playSound(null, BlockPos.containing(r.at()), SoundEvents.PORTAL_AMBIENT, SoundSource.HOSTILE, 0.6f, 1.6f);
            for (LivingEntity e : foesNear(level, r.at(), WeaverMath.RIFT_PULL)) {
                double dx = r.at().x - e.getX(), dz = r.at().z - e.getZ(), d = Math.sqrt(dx * dx + dz * dz);
                double pull = WeaverMath.riftPull(d);
                if (pull > 0) {
                    Vec3 v = new Vec3(dx / d * pull, 0, dz / d * pull);
                    // у игрока сервер не ведёт скорость — задаём её, а не прибавляем (иначе копится)
                    if (e instanceof Player) {
                        if (tickCount % 2 == 0) {
                            e.setDeltaMovement(v.x * 2, e.onGround() ? 0 : -0.04, v.z * 2);
                            e.hurtMarked = true;
                        }
                    } else {
                        e.setDeltaMovement(e.getDeltaMovement().add(v));
                        e.hurtMarked = true;
                    }
                }
                if (d <= WeaverMath.RIFT_CORE && (r.end() - tickCount) % 20 == 0) {
                    e.hurt(damageSources().indirectMagic(this, this), WeaverMath.RIFT_DAMAGE);
                    if (e instanceof ServerPlayer pl) Warp.addEvent(pl, 1);
                }
            }
        }
    }

    // ---------- п. 4.98: прялка, полог, иглы ----------

    public boolean reeling() {
        return reelAge >= 0;
    }

    public boolean canopyFalling() {
        return canopyAge >= 0;
    }

    public int needlesPending() {
        return needleMarks.size() + needles.size();
    }

    /** Прялка: нить начинает напротив ближнего игрока (успеет её увидеть и перепрыгнуть) и обходит круг. */
    public void reel(ServerLevel level, @Nullable LivingEntity near) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        startReel(level, near == null ? random.nextDouble() * Math.PI * 2 : Math.atan2(near.getZ() - c.z, near.getX() - c.x) + Math.PI * 0.6);
    }

    /** Прялка с заданного угла (тесты, отладка): клиент рисует весь ход сам по одному сообщению. */
    public void startReel(ServerLevel level, double start) {
        reelAge = 0;
        reelStart = start;
        reelHit.clear();
        Vec3 c = Vec3.atBottomCenterOf(home());
        Fx.send(level, Fx.Kind.REEL, new Vec3(c.x, c.y + WeaverMath.REEL_HEIGHT, c.z),
                new Vec3(start, WeaverMath.REEL_LENGTH, WeaverMath.REEL_WARN * 256 + WeaverMath.REEL_SWEEP), GOLD, 1f);
        BossAnims.play(this, "reel");
        level.playSound(null, blockPosition(), SoundEvents.CROSSBOW_LOADING_START.value(), SoundSource.HOSTILE, 1.8f, 0.5f);
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.weaver_reel"), true);
    }

    private void tickReel(ServerLevel level) {
        if (reelAge < 0) return;
        int age = reelAge++;
        if (age > WeaverMath.REEL_WARN + WeaverMath.REEL_SWEEP) {
            reelAge = -1;
            return;
        }
        Vec3 c = Vec3.atBottomCenterOf(home());
        if (age == WeaverMath.REEL_WARN) level.playSound(null, BlockPos.containing(c), SoundEvents.TRIDENT_RIPTIDE_2.value(), SoundSource.HOSTILE, 2f, 1.3f);
        if (age <= WeaverMath.REEL_WARN) return;
        double from = WeaverMath.reelAngle(reelStart, age - 1), to = WeaverMath.reelAngle(reelStart, age);
        if (age % 8 == 0) {
            Vec3 tip = c.add(Math.cos(to) * WeaverMath.REEL_LENGTH, 0.5, Math.sin(to) * WeaverMath.REEL_LENGTH);
            level.playSound(null, BlockPos.containing(tip), SoundEvents.PHANTOM_FLAP, SoundSource.HOSTILE, 1.2f, 1.7f);
        }
        for (LivingEntity e : foesNear(level, c, WeaverMath.REEL_LENGTH + 1)) {
            if (reelHit.contains(e.getUUID())) continue;
            if (!WeaverMath.reelSweeps(from, to, e.getX() - c.x, e.getZ() - c.z, e.getY() - c.y)) continue;
            reelHit.add(e.getUUID());
            e.hurt(damageSources().indirectMagic(this, this), WeaverMath.REEL_DAMAGE);
            // нить сбивает с ног по ходу вращения
            e.setDeltaMovement(-Math.sin(to) * 0.9, 0.35, Math.cos(to) * 0.9);
            e.hurtMarked = true;
            Fx.send(level, Fx.Kind.HIT, e.position().add(0, 0.4, 0), GOLD, 1f);
        }
    }

    /** Полог: число прорех — по игрокам на арене. */
    public void canopy(ServerLevel level, int players) {
        startCanopy(level, random.nextInt(1 << 20), WeaverMath.canopyCount(players));
    }

    /** Полог с заданным зерном (тесты, отладка): прорехи считает и клиент — по тому же зерну. */
    public double[][] startCanopy(ServerLevel level, long seed, int n) {
        canopyAge = 0;
        canopySeed = seed;
        canopyCount = n;
        Vec3 c = Vec3.atBottomCenterOf(home());
        Fx.send(level, Fx.Kind.CANOPY, c, new Vec3(seed, n, WeaverMath.CANOPY_WARN), CLOTH, WeaverMath.FLOOR_RADIUS);
        BossAnims.play(this, "canopy");
        level.playSound(null, blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.ELYTRA_FLYING, SoundSource.HOSTILE, 0.8f, 0.6f);
        for (ServerPlayer p : bar.getPlayers()) p.displayClientMessage(Component.translatable("message.arcanum.weaver_canopy").withStyle(ChatFormatting.GOLD), true);
        return WeaverMath.canopyHoles(seed, n);
    }

    private void tickCanopy(ServerLevel level) {
        if (canopyAge < 0) return;
        int age = canopyAge++;
        Vec3 c = Vec3.atBottomCenterOf(home());
        if (age < WeaverMath.CANOPY_WARN) {
            if (age % 15 == 0) level.playSound(null, BlockPos.containing(c).above(8), SoundEvents.WOOL_PLACE, SoundSource.HOSTILE, 2f, 0.5f);
            return;
        }
        canopyAge = -1;
        double[][] holes = WeaverMath.canopyHoles(canopySeed, canopyCount);
        Fx.send(level, Fx.Kind.CANOPY, c, new Vec3(canopySeed, canopyCount, 0), CLOTH, -WeaverMath.FLOOR_RADIUS);
        level.playSound(null, BlockPos.containing(c), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.4f, 0.5f);
        level.playSound(null, BlockPos.containing(c), SoundEvents.WOOL_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
        for (LivingEntity e : foesNear(level, c, WeaverMath.FLOOR_RADIUS + 1)) {
            double feet = e.getY() - c.y;
            if (feet > 3.5 || feet < -1 || WeaverMath.inHole(holes, e.getX() - c.x, e.getZ() - c.z)) continue;
            e.hurt(damageSources().indirectMagic(this, this), WeaverMath.CANOPY_DAMAGE);
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
            e.addEffect(Fx.hex(MobEffects.BLINDNESS, 30, 0));
            if (e instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.weaver_wrapped"), true);
        }
    }

    /** Иглы: каждому (до четырёх) — серия игл туда, где он окажется; бегущего догоняют, стоящего — бьют. */
    public int needles(ServerLevel level, List<? extends LivingEntity> targets) {
        int n = 0;
        for (LivingEntity t : targets) {
            if (n >= WeaverMath.NEEDLE_MAX) break;
            n++;
            for (int k = 0; k < WeaverMath.NEEDLE_COUNT; k++) needleMarks.add(new NeedleMark(t.getUUID(), tickCount + k * WeaverMath.NEEDLE_GAP));
        }
        if (n > 0) {
            BossAnims.play(this, "needles");
            level.playSound(null, blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.HOSTILE, 2f, 1.6f);
            level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 2f, 1.4f);
        }
        return n;
    }

    private void tickNeedles(ServerLevel level) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        for (Iterator<NeedleMark> it = needleMarks.iterator(); it.hasNext(); ) {
            NeedleMark m = it.next();
            if (m.at() > tickCount) continue;
            it.remove();
            if (!(level.getEntity(m.target()) instanceof LivingEntity t) || !t.isAlive()) continue;
            Vec3 off = new Vec3(t.getX() - c.x, 0, t.getZ() - c.z);
            if (off.length() > WeaverMath.FLOOR_RADIUS) off = off.normalize().scale(WeaverMath.FLOOR_RADIUS);
            Vec3 at = c.add(off);
            needles.add(new Needle(at, tickCount + WeaverMath.NEEDLE_DELAY));
            Fx.send(level, Fx.Kind.NEEDLE, at, new Vec3(0, WeaverMath.NEEDLE_HEIGHT, 0), GOLD, (float) -WeaverMath.NEEDLE_RADIUS);
            level.playSound(null, BlockPos.containing(at), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 1.6f, 1.8f);
        }
        for (Iterator<Needle> it = needles.iterator(); it.hasNext(); ) {
            Needle n = it.next();
            if (n.due() > tickCount) continue;
            it.remove();
            Fx.send(level, Fx.Kind.NEEDLE, n.at(), new Vec3(0, WeaverMath.NEEDLE_HEIGHT, 0), GOLD, (float) WeaverMath.NEEDLE_RADIUS);
            level.playSound(null, BlockPos.containing(n.at()), SoundEvents.TRIDENT_HIT_GROUND, SoundSource.HOSTILE, 1.6f, 1.5f);
            level.playSound(null, BlockPos.containing(n.at()), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1.2f, 1.2f);
            for (LivingEntity e : foesNear(level, n.at(), WeaverMath.NEEDLE_RADIUS + 1)) {
                if (!WeaverMath.needleHits(e.getX() - n.at().x, e.getZ() - n.at().z, e.getY() - n.at().y)) continue;
                e.hurt(damageSources().indirectMagic(this, this), WeaverMath.NEEDLE_DAMAGE);
                if (e instanceof ServerPlayer pl) Warp.addEvent(pl, 1);
            }
        }
    }

    // ---------- Фаза 2: поле Плетения ----------

    /** Три нити: концы — как у Эссенциального замка (уровни 1–2, не родственны), клетки — по WeaverMath.linkCells. */
    public void raiseField(ServerLevel level) {
        clearField(level);
        EssenceTree tree = Essences.tree(level.registryAccess());
        BlockPos floor = home().below();
        Set<String> used = new HashSet<>();
        for (int k = 0; k < WeaverMath.LINKS; k++) {
            String[] chain = null;
            for (int tries = 0; tries < 20 && (chain == null || used.contains(chain[0] + chain[1])); tries++) {
                chain = LockMath.chain(tree, seed * 31 + k * 977L + tries);
            }
            if (chain == null) continue;
            used.add(chain[0] + chain[1]);
            int[][] off = WeaverMath.linkCells(k);
            BlockPos a = floor.offset(off[0][0], 0, off[0][1]), n = floor.offset(off[1][0], 0, off[1][1]), c = floor.offset(off[2][0], 0, off[2][1]);
            for (BlockPos p : new BlockPos[]{a, c}) level.setBlockAndUpdate(p, Reg.WEAVE_ANCHOR.get().defaultBlockState());
            level.setBlockAndUpdate(n, Reg.WEAVE_NODE.get().defaultBlockState());
            cells.add(a);
            cells.add(n);
            cells.add(c);
            links.add(new Link(a, chain[0], n, c, chain[1], false));
        }
    }

    /** Убрать поле: на месте клеток снова кладка. */
    public void clearField(ServerLevel level) {
        for (BlockPos p : cells) {
            BlockState s = level.getBlockState(p);
            if (s.is(Reg.WEAVE_ANCHOR.get()) || s.is(Reg.WEAVE_NODE.get())) level.setBlockAndUpdate(p, Reg.STEADFAST_MASONRY.get().defaultBlockState());
        }
        cells.clear();
        links.clear();
    }

    /** Подсветка якорей цветом их эссенций; кто стоит на якоре — видит его эссенцию, на узле — пытается связать. */
    public void tickField(ServerLevel level, List<ServerPlayer> players) {
        for (Link l : links) {
            for (Object[] e : new Object[][]{{l.a, l.ea}, {l.c, l.ec}}) {
                BlockPos p = (BlockPos) e[0];
                int rgb = Essences.color(level.registryAccess(), ResourceLocation.parse((String) e[1]));
                var dust = new DustParticleOptions(new Vector3f(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f), 1.2f);
                level.sendParticles(dust, p.getX() + 0.5, p.getY() + 1.3, p.getZ() + 0.5, 3, 0.2, 0.3, 0.2, 0);
            }
        }
        for (ServerPlayer p : players) {
            BlockPos under = p.blockPosition().below();
            for (Link l : links) {
                if (under.equals(l.a)) p.displayClientMessage(Component.translatable("message.arcanum.weave_anchor", Essences.name(ResourceLocation.parse(l.ea))), true);
                if (under.equals(l.c)) p.displayClientMessage(Component.translatable("message.arcanum.weave_anchor", Essences.name(ResourceLocation.parse(l.ec))), true);
                if (under.equals(l.node) && !l.done) tryLink(level, p, l);
            }
        }
    }

    /** Игрок на узле нити l: кристалл звена в руке — нить связана; не тот — откат. Возвращает true, если связал. */
    public boolean tryLink(ServerLevel level, ServerPlayer player, Link l) {
        ItemStack held = player.getMainHandItem();
        ResourceLocation ess = held.getItem() instanceof EssenceCrystalItem ? EssenceCrystalItem.essenceOf(held) : null;
        if (ess == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.lock_wants_link", Essences.name(ResourceLocation.parse(l.ea)),
                    Essences.name(ResourceLocation.parse(l.ec))), true);
            return false;
        }
        EssenceTree tree = Essences.tree(level.registryAccess());
        if (!LockMath.solved(tree, new String[]{l.ea, l.ec}, l.ea, ess.toString(), l.ec)) {
            long now = level.getGameTime();
            if (now - zapped.getOrDefault(player.getUUID(), -100L) < 20) return false;
            zapped.put(player.getUUID(), now);
            player.hurt(damageSources().magic(), WeaverMath.WRONG_LINK_DAMAGE);
            player.displayClientMessage(Component.translatable("message.arcanum.weave_wrong"), true);
            return false;
        }
        if (!player.getAbilities().instabuild) held.shrink(1);
        l.done = true;
        for (BlockPos p : new BlockPos[]{l.a, l.node, l.c}) {
            BlockState s = level.getBlockState(p);
            if (s.hasProperty(WeaveCellBlock.LIT)) level.setBlockAndUpdate(p, s.setValue(WeaveCellBlock.LIT, true));
        }
        Vec3 from = Vec3.atCenterOf(l.node).add(0, 0.6, 0), step = position().add(0, 1.5, 0).subtract(from);
        for (int i = 0; i <= 24; i++) {
            Vec3 at = from.add(step.scale(i / 24.0));
            level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
        int done = 0;
        for (Link x : links) if (x.done) done++;
        level.playSound(null, l.node, SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 1.5f, 1.2f);
        for (ServerPlayer p : bar.getPlayers()) {
            p.displayClientMessage(Component.translatable(done >= links.size() ? "message.arcanum.weaver_unshielded" : "message.arcanum.weave_linked",
                    done, links.size()).withStyle(ChatFormatting.GOLD), true);
        }
        return true;
    }

    /** Эссенции на арену: звено для несвязанной нити и обманка, родственная только одному концу. */
    public int dropEssences(ServerLevel level) {
        int loose = level.getEntitiesOfClass(ItemEntity.class, new AABB(home()).inflate(18), e -> e.getItem().getItem() instanceof EssenceCrystalItem).size();
        if (loose >= WeaverMath.MAX_LOOSE_CRYSTALS) return 0;
        List<Link> open = new ArrayList<>();
        for (Link l : links) if (!l.done) open.add(l);
        if (open.isEmpty()) return 0;
        Link l = open.get(random.nextInt(open.size()));
        EssenceTree tree = Essences.tree(level.registryAccess());
        List<String> right = LockMath.links(tree, l.ea, l.ec);
        List<String> decoys = new ArrayList<>();
        for (String id : tree.ids()) if (!id.equals(l.ea) && tree.related(l.ea, id) && !tree.related(id, l.ec)) decoys.add(id);
        decoys.sort(String::compareTo);
        int n = 0;
        for (String id : new String[]{right.isEmpty() ? null : right.get(random.nextInt(right.size())),
                decoys.isEmpty() ? null : decoys.get(random.nextInt(decoys.size()))}) {
            if (id == null) continue;
            double a = random.nextDouble() * Math.PI * 2, r = 3 + random.nextDouble() * 8;
            Vec3 c = Vec3.atBottomCenterOf(home());
            ItemEntity item = new ItemEntity(level, c.x + Math.cos(a) * r, c.y + 2, c.z + Math.sin(a) * r, EssenceCrystalItem.of(ResourceLocation.parse(id)));
            item.setDeltaMovement(0, 0.1, 0);
            level.addFreshEntity(item);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, item.getX(), item.getY(), item.getZ(), 12, 0.2, 0.2, 0.2, 0.05);
            n++;
        }
        return n;
    }

    // ---------- Фаза 3: эхо ----------

    /** Ткач рвёт реальность: эхо Стража Порога, Матери Слизи и Глушителя — 30 % их здоровья, без дропа. */
    public List<LivingEntity> summonEchoes(ServerLevel level) {
        echoes = true;
        List<LivingEntity> out = new ArrayList<>();
        BlockPos c = home();
        ThresholdGuardian g = Reg.THRESHOLD_GUARDIAN.get().create(level);
        if (g != null) {
            g.setEcho(true);
            g.moveTo(c.getX() + 0.5, c.getY(), c.getZ() - 6.5, 0f, 0f);
            g.setHome(c, null);
            setMax(g, BossMath.GUARDIAN_HEALTH * WeaverMath.ECHO_FRACTION);
            level.addFreshEntity(g);
            out.add(g);
        }
        MotherOfSlime m = Reg.MOTHER_OF_SLIME.get().create(level);
        if (m != null) {
            m.setArena(c, null, BossMath.CHAMBER_LEASH);
            m.setEcho(true);
            m.setFixedHealth(BossMath.MOTHER_HEALTH * WeaverMath.ECHO_FRACTION);
            m.moveTo(c.getX() + 6.5, c.getY(), c.getZ() + 4.5, 0f, 0f);
            level.addFreshEntity(m);
            out.add(m);
        }
        ChoirSinger s = Reg.CHOIR_SINGER.get().create(level);
        if (s != null) {
            s.setArena(c, null);
            s.setVoice(ChoirSinger.Voice.SILENCER);
            s.setEcho(true);
            s.setFixedHealth(BossMath.CHOIR_HEALTH * WeaverMath.ECHO_FRACTION);
            Vec3 p = s.orbitPoint(0);
            s.moveTo(p.x, p.y, p.z, 0f, 0f);
            level.addFreshEntity(s);
            out.add(s);
        }
        for (LivingEntity e : out) level.sendParticles(ParticleTypes.REVERSE_PORTAL, e.getX(), e.getY() + 1, e.getZ(), 60, 0.6, 1, 0.6, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.END_PORTAL_SPAWN, SoundSource.HOSTILE, 1f, 0.7f);
        return out;
    }

    private static void setMax(LivingEntity e, float max) {
        AttributeInstance hp = e.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(max);
        e.setHealth(max);
    }

    /** Эхо этого боя (рядом с ареной). */
    public List<LivingEntity> echoEntities() {
        return level().getEntitiesOfClass(LivingEntity.class, new AABB(home()).inflate(40), e -> e instanceof Echo x && x.echo());
    }

    /** Все ушли — бой сначала: полное здоровье, поле и эхо убраны. */
    public void reset(ServerLevel level) {
        idle = 0;
        phase = 1;
        echoes = false;
        stagger = 0;
        threads.clear();
        snares.clear();
        stripes.clear();
        rifts.clear();
        reelAge = canopyAge = -1;
        needleMarks.clear();
        needles.clear();
        reelIn = WeaverMath.REEL_FIRST;
        canopyIn = WeaverMath.CANOPY_FIRST;
        needleIn = WeaverMath.NEEDLE_FIRST;
        for (WeaverShuttle s : level.getEntitiesOfClass(WeaverShuttle.class, new AABB(home()).inflate(40))) s.discard();
        clearField(level);
        for (LivingEntity e : echoEntities()) e.discard();
        setHealth(getMaxHealth());
    }

    // ---------- Урон и смерть ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)) return false;
        if (!level().isClientSide && shielded() && !piercing && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (level() instanceof ServerLevel level && source.getEntity() instanceof Player) {
                level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), getX(), getY() + 1.6, getZ(), 12, 0.8, 1, 0.8, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 1f, 0.5f);
            }
            return false;
        }
        boolean hurt = super.hurt(source, amount);
        // Щит поля ловит удар: из фазы 1 сразу ниже 60 % не провалиться.
        if (hurt && isAlive() && phase == 1 && getHealth() < getMaxHealth() * WeaverMath.PHASE_2) {
            setHealth(getMaxHealth() * WeaverMath.PHASE_2);
            if (level() instanceof ServerLevel level) updatePhase(level);
        }
        return hurt;
    }

    // ---------- появление и гибель по ступеням (п. 4.118) ----------

    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> ARRIVAL =
            net.minecraft.network.syncher.SynchedEntityData.defineId(WorldWeaver.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, () -> "world_weaver");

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
        BossStage.tickDeath(this, "world_weaver", this::dying);
    }

    /** Кадры появления: с неба падает нить, вокруг неё свивается Ткач, раскатывается станок, руки выходят парами, вспыхивает нимб. */
    private void arising(ServerLevel level, int t) {
        Vec3 mid = position().add(0, getBbHeight() * 0.55, 0);
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("world_weaver")));
        if (t == 0) level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.world_weaver.arise"), SoundSource.HOSTILE, 2.4f, 1f);
        if (t < 28 && t % 4 == 0) Fx.send(level, Fx.Kind.RAY, position().add(0, 16, 0), new Vec3(0, -16, 0), GOLD, 1.0f);
        if (t < 40) {
            double a = t * 0.55, r = 2.6 * (1 - t / 48.0); // виток стягивается к середине
            for (int k = 0; k < 2; k++) {
                double b = a + Math.PI * k;
                BossStage.motes(level, mid.add(Math.cos(b) * r, (t / 40.0 - 0.5) * 2.4, Math.sin(b) * r), GOLD, 2, 0.06, 0.005);
            }
        }
        if (t == 26) Fx.send(level, Fx.Kind.HIT, mid, Vec3.directionFromRotation(0, yBodyRot).scale(-1), GOLD, 1.8f);
        if (t == 36 || t == 44) level.playSound(null, blockPosition(), SoundEvents.CROSSBOW_QUICK_CHARGE_3.value(), SoundSource.HOSTILE, 1.8f, t == 36 ? 0.7f : 0.9f);
        if (t == 56) {
            Fx.send(level, Fx.Kind.CHORD, position(), GOLD, 2f);
            for (double r : new double[]{2, 3.5, 5}) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.2, 0), new Vec3(r, 0, 0), GOLD, 1f);
            level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.world_weaver.roar"), SoundSource.HOSTILE, 2f, 1f);
        }
    }

    /** Кадры гибели: нити рвутся одна за другой, Ткач расплетается вихрем — и остаётся одна нить, уходящая в небо. */
    private void dying(ServerLevel level, int t) {
        Vec3 mid = position().add(0, getBbHeight() * 0.55, 0);
        int end = BossStage.at(3.25);
        if (t >= 2 && t <= 48 && t * 10 % 34 < 10) { // струна лопнула (в звуке гибели — каждые 0,17 с)
            double a = random.nextDouble() * Math.PI * 2, up = random.nextDouble() * 0.9 - 0.2;
            Vec3 dir = new Vec3(Math.cos(a), up, Math.sin(a)).scale(3 + random.nextDouble() * 3);
            Fx.send(level, Fx.Kind.RAY, mid, dir, t % 3 == 0 ? 0xC090FF : GOLD, 0.35f);
            level.sendParticles(Fx.spark(0xFFF4C0, 1.2f), mid.x + dir.x * 0.6, mid.y + dir.y * 0.6, mid.z + dir.z * 0.6, 5, 0.15, 0.15, 0.15, 0.1);
        }
        if (t == 1 || t == BossStage.at(0.55) || t == BossStage.at(1.1)) Fx.send(level, Fx.Kind.HIT, mid, Vec3.directionFromRotation(0, yBodyRot).scale(-1), GOLD, 1.8f);
        if (t >= BossStage.at(1.4) && t < end) { // расплетается: витки расходятся и поднимаются
            double k = (t - BossStage.at(1.4)) / (double) (end - BossStage.at(1.4)), a = t * 0.7, r = 0.6 + 2.2 * k;
            for (int i = 0; i < 3; i++) {
                double b = a + Math.PI * 2 / 3 * i;
                BossStage.motes(level, mid.add(Math.cos(b) * r, -1.2 + 3.4 * k, Math.sin(b) * r), i == 1 ? 0xC090FF : GOLD, 2, 0.08, 0.01);
            }
        }
        if (t == end) {
            BossStage.finale(level, this, 0xF8D860, 1.3f);
            for (int i = 0; i < 3; i++) Fx.send(level, Fx.Kind.RAY, position().add(0, -1, 0), new Vec3(0, 24, 0), GOLD, 1.6f - 0.3f * i);
            Fx.send(level, Fx.Kind.CHORD, mid, GOLD, 2.4f);
        }
        if (t > end) BossStage.motes(level, mid.add(0, (t - end) * 0.35, 0), GOLD, 8, 0.25, 0.03);
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        BossStage.still(this);
        bar.removeAllPlayers();
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        spawnAtLocation(new ItemStack(Reg.WORLD_THREAD.get()));
        spawnAtLocation(new ItemStack(Reg.NEEDLE_RAPIER.get())); // п. 4.112: трофей
        clearField(level);
        threads.clear();
        snares.clear();
        stripes.clear();
        rifts.clear();
        for (LivingEntity e : echoEntities()) e.discard();
        var advancement = level.getServer().getAdvancements().get(ADVANCEMENT);
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            ResearchLogic.grant(sp, FINALE);
            Warp.bossReward(sp, arcanum.warp.logic.WarpMath.BOSS_PERMANENT_WEAVER, arcanum.warp.logic.WarpMath.BOSS_FORBIDDEN_WEAVER);
            if (advancement != null) sp.getAdvancements().award(advancement, "defeated");
            sp.displayClientMessage(Component.translatable("message.arcanum.weaver_defeated").withStyle(ChatFormatting.GOLD), false);
        }
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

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

    public ServerBossEvent bar() {
        return bar;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.sfx("entity.world_weaver.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.world_weaver.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.world_weaver.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.96f + random.nextFloat() * 0.08f;
    }

    // ---------- Сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        tag.putBoolean("Scaled", scaled);
        tag.putInt("Phase", phase);
        tag.putBoolean("Echoes", echoes);
        tag.putLong("Seed", seed);
        ListTag list = new ListTag();
        for (Link l : links) {
            CompoundTag e = new CompoundTag();
            e.put("A", NbtUtils.writeBlockPos(l.a));
            e.put("Node", NbtUtils.writeBlockPos(l.node));
            e.put("C", NbtUtils.writeBlockPos(l.c));
            e.putString("EssA", l.ea);
            e.putString("EssC", l.ec);
            e.putBoolean("Done", l.done);
            list.add(e);
        }
        tag.put("Links", list);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        scaled = tag.getBoolean("Scaled");
        phase = Math.max(1, tag.getInt("Phase"));
        echoes = tag.getBoolean("Echoes");
        if (tag.contains("Seed")) seed = tag.getLong("Seed");
        links.clear();
        cells.clear();
        for (Tag t : tag.getList("Links", Tag.TAG_COMPOUND)) {
            CompoundTag e = (CompoundTag) t;
            BlockPos a = NbtUtils.readBlockPos(e, "A").orElse(BlockPos.ZERO), n = NbtUtils.readBlockPos(e, "Node").orElse(BlockPos.ZERO),
                    c = NbtUtils.readBlockPos(e, "C").orElse(BlockPos.ZERO);
            links.add(new Link(a, e.getString("EssA"), n, c, e.getString("EssC"), e.getBoolean("Done")));
            cells.add(a);
            cells.add(n);
            cells.add(c);
        }
    }

    /** Для тестов: зерно поля. */
    public void setSeed(long seed) {
        this.seed = seed;
    }
}
