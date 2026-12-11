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
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchLogic;
import arcanum.warp.Warp;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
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
 * Безмолвный Хор (19.3; переработан в п. 4.85). Три голоса, у каждого своя модель и своя песнь:
 * <ul>
 *   <li><b>Глушитель</b> гасит печати в 24 блоках; волна тишины — кольцо по полу от него: задетый — 5 урона и 5 сек
 *       без печатей (перепрыгни кольцо);</li>
 *   <li><b>Вестник</b> — вопль конусом к цели (7 урона, отброс, Тьма); шёпот — +1 Помутнения всем у арены и видение
 *       «Песни Хора» (подсказка порядка);</li>
 *   <li><b>Целитель</b> лечит остальных; покров — самая раненая фигура 3.5 сек неуязвима, если все целы —
 *       колыбельная (Замедление II и Слабость в 10 блоках).</li>
 * </ul>
 * Все бросают ноты — светящиеся сгустки, что доворачивают к цели ({@link ChoirNote}); ноту можно отбить ударом —
 * тогда она бьёт голос вдвое.
 * <p>
 * <b>Солист</b> (арена лабиринта): один голос, 170 HP (+50 % за лишнего игрока), роняет свой Отзвук — часть
 * Колокольчика Хора. <b>Полный Хор</b> (Собор Хора; командой — где угодно): трое по 180 HP, порядок
 * Глушитель → Вестник → Целитель, сражённый не в очередь встаёт снова; раз в 20 сек хорал — три кольца звука от
 * середины, их надо перепрыгнуть. Каждая фигура роняет Безмолвный осколок.
 */
public class ChoirSinger extends Monster implements ArenaBoss, Echo, GeoEntity {
    // ---------- GeckoLib (п. 4.50; у каждого голоса своя модель — п. 4.85, ключи анимаций общие) ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, voice().model());
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/silent_choir");
    public static final ResourceLocation SONG = ArcanumMod.rl("underside/choir_song");
    /** п. 4.85: голоса-солисты лабиринтов. */
    public static final ResourceLocation VOICES = ArcanumMod.rl("underside/choir_voices");
    private static final String HUSHED = "arcanum:hushed_until";
    private static final EntityDataAccessor<Integer> VOICE = SynchedEntityData.defineId(ChoirSinger.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SHIELD = SynchedEntityData.defineId(ChoirSinger.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SOLO = SynchedEntityData.defineId(ChoirSinger.class, EntityDataSerializers.BOOLEAN);

    /** Голоса в порядке, в котором их нужно заставить умолкнуть. */
    public enum Voice {
        SILENCER("silencer", 0xFFB8C4E0), HERALD("herald", 0xFFB070E0), HEALER("healer", 0xFF8EE0B0);

        public final String id;
        public final int tint;

        Voice(String id, int tint) {
            this.id = id;
            this.tint = tint;
        }

        /** Модель голоса (п. 4.85). */
        public String model() {
            return "choir_" + id;
        }

        /** Отзвук, который роняет солист этого голоса. */
        public Item echo() {
            return switch (this) {
                case SILENCER -> Reg.HUSH_ECHO.get();
                case HERALD -> Reg.WHISPER_ECHO.get();
                case HEALER -> Reg.HYMN_ECHO.get();
            };
        }
    }

    /** Кольцо звука по полу: середина, тик начала, скорость, предел, урон, цвет, глушит ли, кого уже задело. */
    private record Ring(Vec3 center, int start, double speed, double max, float damage, int color, boolean hush, Set<UUID> hit) {}

    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.choir_singer"),
            BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.NOTCHED_6);
    private UUID choir = UUID.randomUUID();
    @Nullable
    private BlockPos home, heart;
    private boolean scaled, cathedral;
    private int noteIn = BossMath.NOTE_INTERVAL, castIn, callIn, chorusIn = BossMath.CHORUS_INTERVAL / 2;
    private int noteAt = -1, castAt = -1, idle;
    @Nullable
    private UUID noteTarget;
    private final List<Ring> rings = new ArrayList<>();
    /** Эхо голоса (фаза 3 Ткача): одинокая фигура без осколка. */
    private boolean echo;

    public ChoirSinger(EntityType<? extends ChoirSinger> type, Level level) {
        super(type, level);
        xpReward = 50;
        setPersistenceRequired();
        setNoGravity(true);
        noPhysics = true;
        bar.setPlayBossMusic(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.CHOIR_HEALTH)
                .add(Attributes.ARMOR, 4)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.FOLLOW_RANGE, BossMath.CHOIR_RANGE);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VOICE, 0);
        builder.define(SHIELD, 0);
        builder.define(SOLO, false);
    }

    public Voice voice() {
        return Voice.values()[Math.floorMod(entityData.get(VOICE), Voice.values().length)];
    }

    public void setVoice(Voice voice) {
        entityData.set(VOICE, voice.ordinal());
        bar.setName(getTypeName());
        castIn = castInterval() / 2 + voice.ordinal() * 25;
        callIn = callInterval();
        noteIn = BossMath.NOTE_INTERVAL / 3 * (1 + voice.ordinal());
    }

    public boolean solo() {
        return entityData.get(SOLO);
    }

    /** Солист лабиринта (п. 4.85): один голос, своё здоровье и свой Отзвук в добыче. */
    public void setSolo(boolean solo) {
        entityData.set(SOLO, solo);
        bar.setName(getTypeName());
    }

    /** Хор в Соборе (п. 4.85): кружит шире, уходит, если Собор опустел. */
    public void setCathedral(boolean cathedral) {
        this.cathedral = cathedral;
    }

    public boolean shielded() {
        return entityData.get(SHIELD) > 0;
    }

    /** «Голос Хора — Глушитель» у солиста, «Безмолвный Хор — Глушитель» у Хора. */
    @Override
    protected Component getTypeName() {
        return Component.translatable("entity.arcanum.choir_singer." + (solo() ? "solo." : "") + voice().id);
    }

    public UUID choir() {
        return choir;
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
            xpReward = 0;
            bar.setName(Component.translatable("entity.arcanum.echo", Component.translatable("entity.arcanum.choir_singer." + voice().id)));
        }
    }

    /** Эхо: задать здоровье вместо масштаба по игрокам. */
    public void setFixedHealth(float max) {
        scaled = true;
        AttributeInstance hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(max);
        setHealth(max);
    }

    public void setChoir(UUID choir) {
        this.choir = choir;
    }

    /** Призвать весь Хор: три фигуры над центром арены. */
    public static List<ChoirSinger> summon(ServerLevel level, BlockPos home, @Nullable BlockPos heart) {
        List<ChoirSinger> out = new ArrayList<>();
        UUID id = UUID.randomUUID();
        for (Voice v : Voice.values()) {
            ChoirSinger s = Reg.CHOIR_SINGER.get().create(level);
            if (s == null) continue;
            s.setArena(home, heart);
            s.setChoir(id);
            s.setVoice(v);
            Vec3 p = s.orbitPoint(0);
            s.moveTo(p.x, p.y, p.z, 0f, 0f);
            level.addFreshEntity(s);
            out.add(s);
        }
        return out;
    }

    /** Солист: один голос над Сердцем лабиринта (п. 4.85). */
    @Nullable
    public static ChoirSinger summonSolo(ServerLevel level, BlockPos home, @Nullable BlockPos heart, Voice voice) {
        ChoirSinger s = Reg.CHOIR_SINGER.get().create(level);
        if (s == null) return null;
        s.setArena(home, heart);
        s.setVoice(voice);
        s.setSolo(true);
        Vec3 p = s.orbitPoint(0);
        s.moveTo(p.x, p.y, p.z, 0f, 0f);
        s.scaleHealth(level);
        level.addFreshEntity(s);
        return s;
    }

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

    /** Живые фигуры этого Хора рядом (вместе с этой). */
    public List<ChoirSinger> members() {
        return level().getEntitiesOfClass(ChoirSinger.class, new AABB(home()).inflate(48), s -> s.isAlive() && s.choir.equals(choir));
    }

    /** Может ли этот голос умолкнуть: все раньше него в порядке Хора уже умолкли. */
    public boolean mayFall() {
        boolean[] alive = new boolean[Voice.values().length];
        for (ChoirSinger s : members()) if (s != this) alive[s.voice().ordinal()] = true;
        return BossMath.mayFall(voice().ordinal(), alive);
    }

    /** Глушит ли живой Глушитель печати в этой точке (19.3). */
    public static boolean silences(Level level, Vec3 at) {
        double r = BossMath.CHOIR_SILENCE_RADIUS;
        for (ChoirSinger s : level.getEntitiesOfClass(ChoirSinger.class, new AABB(at, at).inflate(r))) {
            if (s.isAlive() && s.voice() == Voice.SILENCER && s.position().distanceToSqr(at) <= r * r) return true;
        }
        return false;
    }

    /** Волна тишины задела (п. 4.85): ticks тиков печати молчат. */
    public static void hush(LivingEntity e, int ticks) {
        long until = e.level().getGameTime() + ticks;
        if (e.getPersistentData().getLong(HUSHED) < until) e.getPersistentData().putLong(HUSHED, until);
        if (e instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable("message.arcanum.choir_hushed"), true);
        if (e.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SCULK_SOUL, e.getX(), e.getY() + 1.2, e.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
        }
    }

    /** Молчат ли ещё печати у задетого волной тишины. */
    public static boolean hushed(LivingEntity e) {
        return e.getPersistentData().getLong(HUSHED) > e.level().getGameTime();
    }

    // ---------- Полёт ----------

    private double orbitRadius() {
        return cathedral && !solo() ? BossMath.CATHEDRAL_ORBIT : BossMath.ORBIT_RADIUS;
    }

    /** Точка на круге над центром арены: фигуры — через 120°, круг за 30 сек, лёгкое покачивание. */
    public Vec3 orbitPoint(int tick) {
        double a = 2 * Math.PI * (tick % BossMath.ORBIT_TICKS) / BossMath.ORBIT_TICKS + voice().ordinal() * 2 * Math.PI / 3;
        Vec3 c = Vec3.atBottomCenterOf(home());
        double r = orbitRadius();
        return new Vec3(c.x + Math.cos(a) * r, c.y + BossMath.HOVER + Math.sin(tick * 0.08 + voice().ordinal()) * 0.3, c.z + Math.sin(a) * r);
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
        if (level().isClientSide && isAlive()) clientFx();
        // кольца и покров идут и у неподвижной (без ИИ) фигуры — песня уже спета
        if (level() instanceof ServerLevel level && isAlive()) {
            if (entityData.get(SHIELD) > 0) entityData.set(SHIELD, entityData.get(SHIELD) - 1);
            tickRings(level);
        }
    }

    /** Клиент: огоньки цвета голоса вокруг, у укрытого покровом — искры по кругу. */
    private void clientFx() {
        int c = voice().tint & 0xFFFFFF;
        if (random.nextInt(3) == 0) {
            double a = random.nextDouble() * Math.PI * 2, d = 0.4 + random.nextDouble() * 0.6;
            level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (150 << 24) | c), getX() + Math.cos(a) * d,
                    getY() + 0.4 + random.nextDouble() * 2.0, getZ() + Math.sin(a) * d, 0, 0.015, 0);
        }
        if (shielded()) {
            double a = tickCount * 0.35;
            for (int k = 0; k < 2; k++) {
                double b = a + Math.PI * k;
                level().addParticle(ParticleTypes.END_ROD, getX() + Math.cos(b) * 1.1, getY() + 1.3 + Math.sin(tickCount * 0.2) * 0.6,
                        getZ() + Math.sin(b) * 1.1, 0, 0, 0);
            }
        }
    }

    private int castInterval() {
        return switch (voice()) {
            case SILENCER -> BossMath.HUSH_INTERVAL;
            case HERALD -> BossMath.SHRIEK_INTERVAL;
            case HEALER -> BossMath.SANCTUARY_INTERVAL;
        };
    }

    private int callInterval() {
        return voice() == Voice.HEALER ? BossMath.HEAL_INTERVAL : BossMath.HERALD_INTERVAL;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level)) return;
        if (!scaled) scaleHealth(level);
        Vec3 target = orbitPoint(tickCount);
        Vec3 d = target.subtract(position());
        if (d.lengthSqr() > 64) teleportTo(target.x, target.y, target.z);
        else setDeltaMovement(d.scale(0.12));
        Player player = nearestPlayer(level);
        if (player != null) {
            getLookControl().setLookAt(player, 30f, 30f);
            if (--noteIn <= 0) {
                noteIn = BossMath.NOTE_INTERVAL;
                BossAnims.play(this, "note");
                noteAt = tickCount + 6;
                noteTarget = player.getUUID();
            }
            if (--castIn <= 0) {
                castIn = castInterval();
                BossAnims.play(this, "cast");
                castAt = tickCount + 10;
            }
        }
        if (voice() != Voice.SILENCER && --callIn <= 0) {
            callIn = callInterval();
            int done = voice() == Voice.HEALER ? heal(level) : herald(level);
            if (done > 0) BossAnims.play(this, "call");
        }
        if (tickCount == noteAt && noteTarget != null && level.getPlayerByUUID(noteTarget) instanceof Player p && p.isAlive()) note(level, p);
        if (tickCount == castAt) cast(level, player);
        if (!solo() && conductor() && --chorusIn <= 0) {
            chorusIn = BossMath.CHORUS_INTERVAL;
            if (members().size() >= 2) chorus(level);
        }
        if (voice() == Voice.SILENCER && tickCount % 10 == 0) {
            level.sendParticles(ParticleTypes.SCULK_SOUL, getX(), getY() + 1.2, getZ(), 2, 0.4, 0.5, 0.4, 0.01);
        }
        if (cathedral && conductor() && tickCount % 20 == 0) tickIdle(level);
    }

    /** Ведёт хорал и следит за Собором — живая фигура Хора с наименьшим номером голоса. */
    public boolean conductor() {
        for (ChoirSinger s : members()) if (s != this && s.voice().ordinal() < voice().ordinal()) return false;
        return true;
    }

    @Nullable
    private Player nearestPlayer(ServerLevel level) {
        Player best = null;
        double bestD = BossMath.CHOIR_RANGE * BossMath.CHOIR_RANGE;
        for (Player p : level.players()) {
            if (p.isSpectator() || p.getAbilities().invulnerable) continue;
            double dd = p.distanceToSqr(Vec3.atCenterOf(home()));
            if (dd < bestD && p.distanceToSqr(this) < bestD) {
                bestD = dd;
                best = p;
            }
        }
        return best;
    }

    private List<ServerPlayer> playersAtArena(ServerLevel level) {
        List<ServerPlayer> out = new ArrayList<>();
        Vec3 c = Vec3.atCenterOf(home());
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && !p.getAbilities().invulnerable && p.distanceToSqr(c) <= BossMath.CHOIR_RANGE * BossMath.CHOIR_RANGE) out.add(p);
        }
        return out;
    }

    /** Кого задевают песни Хора: игроки (кроме творческих и наблюдателей) и чужие существа. */
    private boolean foe(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof ChoirSinger) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.getAbilities().invulnerable;
        return true;
    }

    // ---------- Песни ----------

    /** Нота: светящийся сгусток к цели (доворачивает, отбивается ударом). */
    public ChoirNote note(ServerLevel level, LivingEntity target) {
        ChoirNote n = new ChoirNote(level, this, target);
        level.addFreshEntity(n);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.2f, 0.5f + voice().ordinal() * 0.25f);
        return n;
    }

    private void cast(ServerLevel level, @Nullable Player target) {
        switch (voice()) {
            case SILENCER -> hushWave(level);
            case HERALD -> {
                if (target != null) shriek(level, target);
            }
            case HEALER -> {
                if (sanctuary(level) == null) lullaby(level);
            }
        }
    }

    /** Глушитель: волна тишины — кольцо по полу от него. */
    public void hushWave(ServerLevel level) {
        Vec3 c = new Vec3(getX(), home().getY(), getZ());
        rings.add(new Ring(c, tickCount, BossMath.HUSH_SPEED, BossMath.HUSH_RADIUS, BossMath.HUSH_DAMAGE, voice().tint & 0xFFFFFF, true, new HashSet<>()));
        level.playSound(null, blockPosition(), SoundEvents.SCULK_CLICKING, SoundSource.HOSTILE, 1.6f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 1.2f, 0.6f);
    }

    /** Вестник: вопль конусом к цели — урон, отброс, Тьма. Сколько задело. */
    public int shriek(ServerLevel level, LivingEntity target) {
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.SHRIEK_RANGE, 4, BossMath.SHRIEK_RANGE), this::foe)) {
            if (Math.abs(e.getY() - getY()) > 4 || !BossMath.inCone(e.getX() - getX(), e.getZ() - getZ(), yaw, BossMath.SHRIEK_RANGE, BossMath.SHRIEK_HALF_ANGLE)) continue;
            e.hurt(damageSources().indirectMagic(this, this), BossMath.SHRIEK_DAMAGE);
            e.knockback(1.2, Mth.sin(yaw * Mth.DEG_TO_RAD), -Mth.cos(yaw * Mth.DEG_TO_RAD));
            e.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 60));
            hit++;
        }
        Vec3 dir = Vec3.directionFromRotation(10f, yaw).scale(BossMath.SHRIEK_RANGE);
        Fx.send(level, Fx.Kind.SHRIEK, getEyePosition(), dir, voice().tint & 0xFFFFFF, 1f);
        level.playSound(null, blockPosition(), SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.HOSTILE, 1.6f, 1.3f);
        level.playSound(null, blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 0.8f, 1.6f);
        return hit;
    }

    /** Целитель: покров на самую раненую фигуру (у солиста — на себя). Кого укрыл (null — все целы). */
    @Nullable
    public ChoirSinger sanctuary(ServerLevel level) {
        List<ChoirSinger> m = solo() ? List.of(this) : members();
        float[] hp = new float[m.size()], max = new float[m.size()];
        for (int i = 0; i < m.size(); i++) {
            hp[i] = m.get(i).getHealth();
            max[i] = m.get(i).getMaxHealth();
        }
        int k = BossMath.mostWounded(hp, max, solo() ? BossMath.SOLO_SANCTUARY : BossMath.SANCTUARY_BELOW);
        if (k < 0) return null;
        ChoirSinger s = m.get(k);
        s.entityData.set(SHIELD, BossMath.SANCTUARY_TICKS);
        Fx.send(level, Fx.Kind.WARD, s.position().add(0, 1.2, 0), voice().tint & 0xFFFFFF, 1.4f);
        level.playSound(null, s.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 1.4f, 1.4f);
        for (ServerPlayer p : playersAtArena(level)) {
            p.displayClientMessage(Component.translatable("message.arcanum.choir_sanctuary", s.getDisplayName()), true);
        }
        return s;
    }

    /** Целитель: колыбельная — Замедление II и Слабость всем в 10 блоках. Сколько уснуло. */
    public int lullaby(ServerLevel level) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.LULLABY_RADIUS), this::foe)) {
            if (e.distanceTo(this) > BossMath.LULLABY_RADIUS) continue;
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1));
            e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0));
            n++;
        }
        Fx.send(level, Fx.Kind.CHORD, position(), voice().tint & 0xFFFFFF, 1.6f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 2f, 0.5f);
        return n;
    }

    /** Целитель: +6 HP каждой другой живой фигуре Хора; солист — сам себе +4. Сколько вылечил. */
    public int heal(ServerLevel level) {
        int healed = 0;
        if (solo()) {
            if (getHealth() < getMaxHealth()) {
                heal(BossMath.SOLO_HEAL);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 2.2, getZ(), 2, 0.3, 0.2, 0.3, 0);
                healed = 1;
            }
        } else {
            for (ChoirSinger s : members()) {
                if (s == this || s.getHealth() >= s.getMaxHealth()) continue;
                s.heal(BossMath.HEAL_AMOUNT);
                healed++;
                Vec3 step = s.position().subtract(position());
                for (int i = 0; i <= 8; i++) {
                    Vec3 at = position().add(step.scale(i / 8.0)).add(0, 1.2, 0);
                    level.sendParticles(ParticleTypes.HEART, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                }
            }
        }
        if (healed > 0) level.playSound(null, blockPosition(), SoundEvents.ALLAY_ITEM_GIVEN, SoundSource.HOSTILE, 1f, 0.6f);
        if (healed > 0) Fx.send(level, Fx.Kind.CHORD, position(), voice().tint, 1f);
        return healed;
    }

    /** Вестник: +1 временного Помутнения всем у арены; кто ещё не знает песни — видит её (подсказка 19.3). */
    public int herald(ServerLevel level) {
        int touched = 0;
        for (ServerPlayer p : playersAtArena(level)) {
            Warp.addEvent(p, BossMath.HERALD_WARP);
            touched++;
            if (!PlayerKnowledge.of(p).isDone(SONG)) vision(p);
        }
        if (touched > 0) level.playSound(null, blockPosition(), SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.HOSTILE, 0.6f, 1.4f);
        if (touched > 0) Fx.send(level, Fx.Kind.CHORD, position(), voice().tint, 1.3f);
        return touched;
    }

    /** Видение (19.3: «подсказка в журнале через видение»): тошнота, строка в чате и запись «Песнь Хора». */
    public static void vision(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 6 * 20));
        player.sendSystemMessage(Component.translatable("message.arcanum.choir_vision").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
        ResearchLogic.grant(player, SONG);
    }

    /** Хорал (п. 4.85): все фигуры поют, от середины арены по полу расходятся три кольца звука. */
    public void chorus(ServerLevel level) {
        for (ChoirSinger s : members()) BossAnims.play(s, "chorus");
        Vec3 c = Vec3.atBottomCenterOf(home());
        for (int k = 0; k < BossMath.CHORUS_RINGS; k++) {
            int color = Voice.values()[k % Voice.values().length].tint & 0xFFFFFF;
            rings.add(new Ring(c, tickCount + BossMath.CHORUS_LEAD + k * BossMath.CHORUS_GAP, BossMath.CHORUS_SPEED, BossMath.CHORUS_RADIUS,
                    BossMath.CHORUS_DAMAGE, color, false, new HashSet<>()));
        }
        level.playSound(null, blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE, 2f, 0.6f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 2f, 0.4f);
        for (ServerPlayer p : playersAtArena(level)) p.displayClientMessage(Component.translatable("message.arcanum.choir_chorus"), true);
    }

    /** Кольца растут; кто на полу в кольце — урон (волна тишины ещё и глушит печати). */
    private void tickRings(ServerLevel level) {
        for (Iterator<Ring> it = rings.iterator(); it.hasNext(); ) {
            Ring ring = it.next();
            int age = tickCount - ring.start();
            if (age < 0) continue;
            double r = BossMath.ringRadius(age, ring.speed());
            if (r > ring.max()) {
                it.remove();
                continue;
            }
            if (age % 2 == 0) Fx.send(level, Fx.Kind.WAVE, ring.center(), new Vec3(r, 0, 0), ring.color(), 1f);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(ring.center(), ring.center()).inflate(r + 2, 3, r + 2), this::foe)) {
                if (ring.hit().contains(e.getUUID())) continue;
                double d = Math.hypot(e.getX() - ring.center().x, e.getZ() - ring.center().z);
                if (!BossMath.ringHits(d, r, e.getY() - ring.center().y)) continue;
                ring.hit().add(e.getUUID());
                if (ring.hush()) hush(e, BossMath.HUSH_SILENCE);
                e.hurt(damageSources().indirectMagic(this, this), ring.damage());
                e.setDeltaMovement(e.getDeltaMovement().add(0, 0.35, 0));
                e.hurtMarked = true;
            }
        }
    }

    /** Колец звука сейчас (для тестов и отладки). */
    public int rings() {
        return rings.size();
    }

    /** Собор пуст полминуты — Хор уходит, Колокольчик ложится у аналоя (п. 4.85). */
    private void tickIdle(ServerLevel level) {
        if (heart == null || echo) return;
        boolean anyone = !level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40), p -> !p.isSpectator()).isEmpty();
        idle = anyone ? 0 : idle + 20;
        if (idle < BossMath.CHAMBER_IDLE_RESET) return;
        level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, heart.getX() + 0.5, heart.getY() + 1.2, heart.getZ() + 0.5,
                new ItemStack(Reg.CHOIR_BELL.get())));
        for (ChoirSinger s : members()) s.discard();
    }

    public void scaleHealth(ServerLevel level) {
        scaled = true;
        int players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(BossMath.PLAYER_RADIUS), p -> !p.isSpectator()).size();
        float base = solo() ? BossMath.SOLO_HEALTH : BossMath.CHOIR_HEALTH;
        float max = Math.min(1024f, BossMath.scaledHealth(base, Math.max(1, players), Config.BOSS_HEALTH_MULTIPLIER.get()));
        AttributeInstance hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(max);
        setHealth(max);
    }

    // ---------- Урон и смерть ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)) return false;
        if (shielded() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 1.3, getZ(), 6, 0.5, 0.6, 0.5, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.HOSTILE, 1.2f, 1.6f);
            }
            return false;
        }
        return super.hurt(source, amount);
    }

    /** Сражён раньше своей очереди — Хор подхватывает голос: полное здоровье. /kill и пустота — по-настоящему. */
    @Override
    public void die(DamageSource source) {
        if (!solo() && !mayFall() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && !isRemoved()) {
            setHealth(getMaxHealth());
            BossAnims.play(this, "rise");
            if (level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.SONIC_BOOM, getX(), getY() + 1, getZ(), 1, 0, 0, 0, 0);
                level.playSound(null, blockPosition(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.HOSTILE, 1.2f, 0.8f);
                for (ServerPlayer p : playersAtArena(level)) {
                    p.displayClientMessage(Component.translatable("message.arcanum.choir_resung",
                            Component.translatable("entity.arcanum.choir_singer." + voice().id)), true);
                }
            }
            return;
        }
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        bar.removeAllPlayers();
        if (!wasAlive || echo || !(level() instanceof ServerLevel level)) return;
        if (solo()) {
            spawnAtLocation(new ItemStack(voice().echo()));
            for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40))) {
                if (!(p instanceof ServerPlayer sp)) continue;
                ResearchLogic.grant(sp, VOICES);
                sp.displayClientMessage(Component.translatable("message.arcanum.voice_defeated", getDisplayName()), false);
            }
            return;
        }
        spawnAtLocation(new ItemStack(Reg.SILENT_SHARD.get()));
        if (!members().isEmpty()) return;
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            ResearchLogic.grant(sp, RESEARCH);
            sp.displayClientMessage(Component.translatable("message.arcanum.choir_defeated"), false);
            Warp.bossReward(sp, arcanum.warp.logic.WarpMath.BOSS_PERMANENT_TIER4, arcanum.warp.logic.WarpMath.BOSS_FORBIDDEN_TIER4);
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
    protected boolean shouldDropLoot() {
        return !echo;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    // ---------- Полоса, звуки ----------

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
    public void aiStep() {
        super.aiStep();
        bar.setProgress(getHealth() / getMaxHealth());
    }

    public ServerBossEvent bar() {
        return bar;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ALLAY_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ALLAY_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.45f + voice().ordinal() * 0.1f;
    }

    // ---------- Сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Voice", voice().id);
        tag.putUUID("Choir", choir);
        tag.putBoolean("Scaled", scaled);
        tag.putBoolean("Echo", echo);
        tag.putBoolean("Solo", solo());
        tag.putBoolean("Cathedral", cathedral);
        tag.put("Home", NbtUtils.writeBlockPos(home()));
        if (heart != null) tag.put("Heart", NbtUtils.writeBlockPos(heart));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        for (Voice v : Voice.values()) if (v.id.equals(tag.getString("Voice"))) setVoice(v);
        if (tag.hasUUID("Choir")) choir = tag.getUUID("Choir");
        scaled = tag.getBoolean("Scaled");
        if (tag.getBoolean("Echo")) setEcho(true);
        setSolo(tag.getBoolean("Solo"));
        cathedral = tag.getBoolean("Cathedral");
        NbtUtils.readBlockPos(tag, "Home").ifPresent(p -> home = p);
        heart = NbtUtils.readBlockPos(tag, "Heart").orElse(null);
    }
}
