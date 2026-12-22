package arcanum.boss;

import arcanum.boss.logic.BossMath;
import arcanum.core.Config;
import arcanum.staff.SparkProjectile;
import arcanum.staff.WispLight;
import arcanum.underside.CorruptedOozeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Девы студня (п. 4.82): Матерь Слизи и её дочери — женщины из полупрозрачной порченой слизи. Общее: скользят к цели
 * по полу (подол — лужа студня), бьют рукой-хлыстом, мечут сгустки, оставляют за собой порченую слизь, боятся Пламени
 * (огонь и Искра — урон ×2) и Света (огонёк Фонаря рядом жжёт), не уходят со своей арены. Действие — по очереди:
 * анимация, в её кадр — удар, затем короткая пауза; что умеет каждая, решает {@link #chooseAction}.
 */
public abstract class SlimeMaiden extends Monster implements ArenaBoss, BossStage.Staged, GeoEntity {
    /**
     * Действия дев: удар хлыстом, сгустки, объятие, роды выводка, растворение в полу, слизистый дождь, тина; п. 4.88 —
     * пузыри, щупальца, зов, гейзеры и смена фазы (Матерь).
     */
    public enum Action { NONE, LASH, SPIT, EMBRACE, BIRTH, MELT, RAIN, PULL, BUBBLE, TENDRIL, LURE, GEYSER, PHASE,
        // п. 4.96: Матерь — прилив и зов колонн
        TIDE, COLUMNS,
        // п. 4.95: дочери
        LEAP, CRYSTALS, ACID, BOG, REEDS, EGGS, POLLEN }

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    protected final ServerBossEvent bar;
    @Nullable
    protected BlockPos home, heart;
    protected double leash = BossMath.ARENA_LEASH;
    protected boolean scaled;
    protected Action action = Action.NONE;
    protected int actionTick, rest = 30;
    /** Когда (тик существа) действие снова доступно. */
    protected final Map<Action, Integer> ready = new EnumMap<>(Action.class);

    protected SlimeMaiden(EntityType<? extends SlimeMaiden> type, Level level, BossEvent.BossBarColor color) {
        super(type, level);
        bar = new ServerBossEvent(type.getDescription(), color, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setPlayBossMusic(true);
        setPersistenceRequired();
        xpReward = 40;
    }

    /** Имя модели и анимаций (BossAnims, GenGeo). */
    protected abstract String modelName();

    /** Начальное здоровье для одного игрока. */
    protected abstract float baseHealth();

    protected abstract float lashDamage();

    /** Какое действие начать сейчас (NONE — продолжать скользить к цели). */
    protected abstract Action chooseAction(ServerLevel level, LivingEntity target, double distance);

    /** Ход действия: тик t от начала; базовые — хлыст и сгустки, остальное — у Матери и дочерей. */
    protected void perform(ServerLevel level, @Nullable LivingEntity target, Action a, int t) {
        if (a == Action.LASH && t == lashHit()) lash(level);
        if (a == Action.SPIT && t == 11 && target != null) spit(level, target, globs(), globAcid());
    }

    /** Длина действия, тиков. */
    protected int length(Action a) {
        return switch (a) {
            case LASH -> 22;
            case SPIT -> 20;
            case EMBRACE -> 24;
            case BIRTH -> 26;
            case MELT -> 18;
            case RAIN -> 30;
            case PULL -> 20;
            case BUBBLE -> 24;
            case TENDRIL -> 26;
            case LURE -> 10 + BossMath.LURE_TICKS + 8;
            case GEYSER -> 28;
            case PHASE -> 32;
            case TIDE -> 46;
            case COLUMNS -> 30;
            default -> 1;
        };
    }

    /** Перезарядка действия, тиков. */
    protected int cooldown(Action a) {
        return switch (a) {
            case LASH -> 40;
            case SPIT -> 70;
            case EMBRACE -> 280;
            case BIRTH -> 300;
            case MELT -> 360;
            case RAIN -> 320;
            case PULL -> 140;
            case BUBBLE -> BossMath.BUBBLE_COOLDOWN;
            case TENDRIL -> BossMath.TENDRIL_COOLDOWN;
            case LURE -> BossMath.LURE_COOLDOWN;
            case GEYSER -> BossMath.GEYSER_COOLDOWN;
            case TIDE -> BossMath.TIDE_COOLDOWN;
            case COLUMNS -> BossMath.COLUMNS_COOLDOWN;
            default -> 0;
        };
    }

    /** Цвет серпа хлыста (п. 4.88). */
    protected int lashColor() {
        return 0xB8F080;
    }

    /** Пауза после действия. */
    protected int pause() {
        return 20;
    }

    protected int lashHit() {
        return 10;
    }

    protected int globs() {
        return 3;
    }

    protected boolean globAcid() {
        return false;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, modelName());
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 20f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, SlimeMaiden.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    // ---------- арена и здоровье ----------

    @Override
    @Nullable
    public BlockPos heart() {
        return heart;
    }

    @Override
    public BlockPos home() {
        if (home == null) home = blockPosition();
        return home;
    }

    @Override
    public void setArena(BlockPos home, @Nullable BlockPos heart) {
        this.home = home.immutable();
        this.heart = heart == null ? null : heart.immutable();
    }

    /** Арена и как далеко от её середины можно уйти (у арены лабиринта — 9, у чертога — 14). */
    public void setArena(BlockPos home, @Nullable BlockPos heart, double leash) {
        setArena(home, heart);
        this.leash = leash;
    }

    /** Здоровье по игрокам у арены и множителю конфига, не выше предела атрибута (ванильно — 1024). */
    public void scaleHealth(ServerLevel level) {
        int players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.PLAYER_RADIUS), p -> !p.isSpectator()).size();
        setFixedHealth(BossMath.scaledHealth(baseHealth(), Math.max(1, players), Config.BOSS_HEALTH_MULTIPLIER.get()));
    }

    /** Задать здоровье (полное) — для эха и тестов. */
    public void setFixedHealth(float max) {
        scaled = true;
        AttributeInstance attr = getAttribute(Attributes.MAX_HEALTH);
        if (attr != null && attr.getAttribute().value() instanceof net.minecraft.world.entity.ai.attributes.RangedAttribute r) {
            max = (float) Math.min(max, r.getMaxValue());
        }
        if (attr != null) attr.setBaseValue(max);
        setHealth(max);
    }

    // ---------- тик ----------

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (isAlive()) clientFx();
            return;
        }
        if (!(level() instanceof ServerLevel level) || !isAlive()) return;
        if (!scaled) scaleHealth(level);
        Vec3 c = Vec3.atBottomCenterOf(home());
        double dx = getX() - c.x, dz = getZ() - c.z;
        if (dx * dx + dz * dz > leash * leash && !leashExempt()) teleportTo(c.x, c.y + 0.5, c.z);
        if (tickCount % 20 == 0) burnInLight(level);
        if (stage.tick(level, this::arising)) return;
        if (tickCount % 10 == 0) updateBar(level);
        if (tickCount % 40 == 0 && getDeltaMovement().horizontalDistanceSqr() > 1e-4) layOoze(level, blockPosition());
        tickActions(level);
    }

    /** Цвет светлячков вокруг девы (п. 4.84). */
    protected int fxColor() {
        return 0x9CF070;
    }

    /** Капли, что срываются с кистей и подола (п. 4.84). */
    protected net.minecraft.core.particles.ParticleOptions drip() {
        return ParticleTypes.ITEM_SLIME;
    }

    /** Клиент (п. 4.84): светлячки поднимаются от студня, с кистей и подола срываются капли. */
    protected void clientFx() {
        double w = getBbWidth(), h = getBbHeight();
        if (random.nextInt(3) == 0) {
            double a = random.nextDouble() * Math.PI * 2, d = w * (0.25 + random.nextDouble() * 0.5);
            level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), (140 << 24) | fxColor()),
                    getX() + Math.cos(a) * d, getY() + h * (0.1 + random.nextDouble() * 0.8), getZ() + Math.sin(a) * d,
                    0, 0.012 + random.nextDouble() * 0.012, 0);
        }
        if (random.nextInt(7) == 0) { // с кисти: правая — справа от взгляда, (−cos yaw, −sin yaw)
            float yaw = yBodyRot * Mth.DEG_TO_RAD;
            double lat = w * 0.62 * (random.nextBoolean() ? 1 : -1);
            level().addParticle(drip(), getX() - Math.cos(yaw) * lat, getY() + h * 0.26, getZ() - Math.sin(yaw) * lat, 0, -0.02, 0);
        }
        if (random.nextInt(5) == 0) { // с подола
            double a = random.nextDouble() * Math.PI * 2, d = w * 0.9;
            level().addParticle(drip(), getX() + Math.cos(a) * d, getY() + 0.15, getZ() + Math.sin(a) * d, 0, 0, 0);
        }
    }

    /** Не возвращать на арену (Матерь растворена в полу). */
    protected boolean leashExempt() {
        return false;
    }

    /** Занята чем-то своим (держит пойманного, плывёт под полом) — новых действий не начинать. */
    protected boolean busy() {
        return false;
    }

    protected void tickActions(ServerLevel level) {
        LivingEntity target = getTarget();
        if (target != null && (!target.isAlive() || target.distanceToSqr(this) > 40 * 40
                || target instanceof Player p && (p.isCreative() || p.isSpectator()))) {
            setTarget(null);
            target = null;
        }
        if (action != Action.NONE) {
            actionTick++;
            if (target != null && action != Action.EMBRACE) faceTo(target);
            perform(level, target, action, actionTick);
            if (actionTick >= length(action)) {
                action = Action.NONE;
                rest = pause();
            }
            return;
        }
        if (rest > 0) rest--;
        if (target == null || busy()) {
            if (target == null) getNavigation().stop();
            return;
        }
        double d = distanceTo(target);
        if (tickCount % 10 == 0) {
            if (d > 2.6) getNavigation().moveTo(target, 1.0);
            else getNavigation().stop();
        }
        if (rest == 0) {
            Action a = chooseAction(level, target, d);
            if (a != Action.NONE) start(a, target);
        }
    }

    protected boolean ready(Action a) {
        return tickCount >= ready.getOrDefault(a, 0);
    }

    protected void start(Action a, @Nullable LivingEntity target) {
        action = a;
        actionTick = 0;
        ready.put(a, tickCount + cooldown(a));
        getNavigation().stop();
        if (target != null) faceTo(target);
        BossAnims.play(this, animOf(a));
    }

    protected String animOf(Action a) {
        return a.name().toLowerCase();
    }

    protected void faceTo(LivingEntity target) {
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    /** Кого задевают её удары: игроки (кроме творческих и наблюдателей) и чужие существа — не девы и не слизи. */
    protected boolean foe(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof SlimeBubble || e instanceof SlimeTendril) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.isCreative();
        return !(e instanceof SlimeMaiden) && !(e instanceof Slime);
    }

    // ---------- удары ----------

    /** Хлыст: рука плетью на 5 блоков в дуге ±55° перед ней — урон, отброс, Замедление на 3 секунды. */
    public int lash(ServerLevel level) {
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.LASH_RANGE, 2, BossMath.LASH_RANGE), this::foe)) {
            if (Math.abs(e.getY() - getY()) > 3 || !BossMath.inLash(e.getX() - getX(), e.getZ() - getZ(), getYRot())) continue;
            e.hurt(damageSources().mobAttack(this), lashDamage());
            e.knockback(0.9, Mth.sin(getYRot() * Mth.DEG_TO_RAD), -Mth.cos(getYRot() * Mth.DEG_TO_RAD));
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0));
            hit++;
        }
        float yaw = getYRot() * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)); // п. 4.88: серп-след хлыста
        arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.BLADE, position().add(0, getBbHeight() * 0.42, 0).add(fwd.scale(0.6)), fwd.scale(BossMath.LASH_RANGE - 0.6),
                lashColor(), 1.7f);
        for (int i = 0; i < 10; i++) {
            double a = yaw + (i / 9.0 - 0.5) * Math.toRadians(BossMath.LASH_HALF_ANGLE * 2), r = 1.5 + (i % 3) * 1.1;
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX() - Math.sin(a) * r, getY() + 1.3, getZ() + Math.cos(a) * r, 3, 0.1, 0.1, 0.1, 0.05);
        }
        level.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1f, 0.6f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.HOSTILE, 1.2f, 0.6f);
        return hit;
    }

    /** Сгустки по дуге к цели (с разбросом): попадание — урон, на полу — порченая слизь. */
    public List<SlimeGlob> spit(ServerLevel level, LivingEntity target, int count, boolean acid) {
        List<SlimeGlob> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            SlimeGlob g = new SlimeGlob(level, this, BossMath.GLOB_DAMAGE, acid);
            g.setPos(getX(), getY() + getBbHeight() * 0.75, getZ());
            double tx = target.getX() + (i == 0 ? 0 : (random.nextDouble() - 0.5) * 3), tz = target.getZ() + (i == 0 ? 0 : (random.nextDouble() - 0.5) * 3);
            double dx = tx - g.getX(), dz = tz - g.getZ(), dy = target.getY() + 0.5 - g.getY(), d = Math.sqrt(dx * dx + dz * dz);
            g.shoot(dx, dy + d * 0.22, dz, (float) Math.min(1.4, 0.55 + d * 0.045), 2f);
            level.addFreshEntity(g);
            out.add(g);
        }
        level.playSound(null, blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.HOSTILE, 1.2f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.LLAMA_SPIT, SoundSource.HOSTILE, 1f, 0.6f);
        return out;
    }

    /** Порченая слизь на полу в клетке at — только в пределах арены. */
    public boolean layOoze(ServerLevel level, BlockPos at) {
        if (at.distToCenterSqr(Vec3.atCenterOf(home())) > leash * leash + 4) return false;
        return CorruptedOozeBlock.place(level, at);
    }

    /** Свет жжёт: огонёк Фонаря в 4 блоках — 2 урона раз в секунду. */
    public boolean burnInLight(ServerLevel level) {
        List<WispLight> wisps = level.getEntitiesOfClass(WispLight.class, getBoundingBox().inflate(BossMath.LIGHT_RADIUS));
        if (wisps.isEmpty()) return false;
        level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), getX(), getY() + getBbHeight() / 2, getZ(), 8, getBbWidth() / 3, getBbHeight() / 3, getBbWidth() / 3, 0.02);
        return hurt(damageSources().magic(), BossMath.LIGHT_DAMAGE);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL)) return false;
        if (source.is(DamageTypeTags.IS_FIRE) || source.getDirectEntity() instanceof SparkProjectile) amount *= BossMath.FIRE_MULTIPLIER;
        return super.hurt(source, amount);
    }

    /** Своя слизь её не держит. */
    @Override
    protected float getBlockSpeedFactor() {
        return 1f;
    }

    // ---------- полоса ----------

    protected void updateBar(ServerLevel level) {
        bar.setProgress(Mth.clamp(getHealth() / getMaxHealth(), 0f, 1f));
        bar.setName(getDisplayName());
        Vec3 c = Vec3.atCenterOf(home());
        for (ServerPlayer p : new ArrayList<>(bar.getPlayers())) {
            if (p.isRemoved() || p.level() != level || p.distanceToSqr(c) > 48 * 48) bar.removePlayer(p);
        }
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && p.distanceToSqr(c) <= 32 * 32) bar.addPlayer(p);
        }
    }

    public ServerBossEvent bar() {
        return bar;
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        bar.removePlayer(player);
    }

    // ---------- появление и гибель по ступеням (п. 4.118) ----------

    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> ARRIVAL =
            net.minecraft.network.syncher.SynchedEntityData.defineId(SlimeMaiden.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, this::modelName);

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
        BossStage.tickDeath(this, modelName(), this::dying);
    }

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ARRIVAL, 0);
    }

    /** Кадр появления (тик от начала). */
    protected abstract void arising(ServerLevel level, int t);

    /** Кадр гибели (тик от удара). */
    protected abstract void dying(ServerLevel level, int t);

    @Override
    public void die(DamageSource source) {
        super.die(source);
        BossStage.still(this);
        bar.removeAllPlayers();
    }

    @Override
    public void remove(RemovalReason reason) {
        bar.removeAllPlayers();
        super.remove(reason);
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** Для отладки и тестов: сейчас идёт действие. */
    public Action action() {
        return action;
    }

    /** Для тестов: начать действие сразу (без перезарядок и паузы). */
    public void forceAction(Action a) {
        start(a, getTarget());
    }

    // ---------- сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Scaled", scaled);
        tag.putDouble("Leash", leash);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        if (heart != null) tag.put("Heart", NbtUtils.writeBlockPos(heart));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        scaled = tag.getBoolean("Scaled");
        if (tag.contains("Leash")) leash = tag.getDouble("Leash");
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        heart = NbtUtils.readBlockPos(tag, "Heart").orElse(null);
    }

    /** Сообщение всем у арены (строка над панелью). */
    protected void tellArena(ServerLevel level, Component msg) {
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(32))) p.displayClientMessage(msg, true);
    }
}
