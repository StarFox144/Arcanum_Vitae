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
public class ChoirSinger extends Monster implements ArenaBoss, Echo, BossStage.Staged, GeoEntity {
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

    /** п. 4.95: столп тишины — метка на полу, в fallAt обрушивается. */
    private record Pillar(Vec3 at, int fallAt) {}

    /** п. 4.95: цветущий круг Целителя — лечит, пока не растоптали. */
    private static final class Bloom {
        final Vec3 at;
        final int born;
        int trampled;

        Bloom(Vec3 at, int born) {
            this.at = at;
            this.born = born;
        }
    }

    private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.arcanum.choir_singer"),
            BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.NOTCHED_6);
    private UUID choir = UUID.randomUUID();
    @Nullable
    private BlockPos home, heart;
    private boolean scaled, cathedral;
    private int noteIn = BossMath.NOTE_INTERVAL, castIn, callIn, chorusIn = BossMath.CHORUS_INTERVAL / 2;
    private int noteAt = -1, castAt = -1, idle;
    /** п. 4.95: счёт нот (каждая третья — веер), особая песнь голоса, фанфара. */
    private int notes, songIn = BossMath.SONG_INTERVAL_SILENCER / 2, volleyAt = -1, songAt = -1, fanfareAt = -1;
    private final List<Pillar> pillars = new ArrayList<>();
    private final List<Bloom> blooms = new ArrayList<>();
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
        builder.define(ARRIVAL, 0);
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
            // п. 4.120: у ног, а не в глаза — души скалка вставали игроку во весь экран
            level.sendParticles(Fx.puff(0x3E7884, 0.9f), e.getX(), e.getY() + 0.35, e.getZ(), 8, 0.45, 0.15, 0.45, 0.01);
        }
    }

    /** Молчат ли ещё печати у задетого волной тишины. */
    public static boolean hushed(LivingEntity e) {
        return e.getPersistentData().getLong(HUSHED) > e.level().getGameTime();
    }

    // ---------- Полёт ----------

    /** Точка на круге над центром арены (в Соборе — на овале вдоль нефа): фигуры — через 120°, круг за 30 сек, лёгкое покачивание. */
    public Vec3 orbitPoint(int tick) {
        double a = 2 * Math.PI * (tick % BossMath.ORBIT_TICKS) / BossMath.ORBIT_TICKS + voice().ordinal() * 2 * Math.PI / 3;
        Vec3 c = Vec3.atBottomCenterOf(home());
        boolean nave = cathedral && !solo();
        double rx = nave ? BossMath.CATHEDRAL_ORBIT_X : BossMath.ORBIT_RADIUS, rz = nave ? BossMath.CATHEDRAL_ORBIT : BossMath.ORBIT_RADIUS;
        return new Vec3(c.x + Math.cos(a) * rx, c.y + BossMath.HOVER + Math.sin(tick * 0.08 + voice().ordinal()) * 0.3, c.z + Math.sin(a) * rz);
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
        if (level().isClientSide && isAlive() && arrival() != 2) clientFx();
        // кольца и покров идут и у неподвижной (без ИИ) фигуры — песня уже спета
        if (level() instanceof ServerLevel level && isAlive()) {
            stage.tick(level, this::arising);
            if (entityData.get(SHIELD) > 0) entityData.set(SHIELD, entityData.get(SHIELD) - 1);
            tickRings(level);
            tickPillars(level);
            tickFanfare(level);
            tickBlooms(level);
            tickOrgan(level);
            tickToll(level);
            tickShards(level);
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
                level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xE6FFFFFF), getX() + Math.cos(b) * 1.1, getY() + 1.3 + Math.sin(tickCount * 0.2) * 0.6,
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

    /** Особая песнь голоса (п. 4.95): в Соборе — в полтора раза реже. */
    private int songInterval() {
        int base = switch (voice()) {
            case SILENCER -> BossMath.SONG_INTERVAL_SILENCER;
            case HERALD -> BossMath.SONG_INTERVAL_HERALD;
            case HEALER -> BossMath.SONG_INTERVAL_HEALER;
        };
        return solo() || members().size() <= 1 ? base : (int) (base * BossMath.CATHEDRAL_SONG_SLOWER); // последний голос поёт чаще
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
            boolean singing = fanfareAt >= 0 || songAt > tickCount;
            if (--noteIn <= 0 && !singing) {
                noteIn = BossMath.NOTE_INTERVAL;
                noteTarget = player.getUUID();
                if (++notes % BossMath.VOLLEY_EVERY == 0) {
                    BossAnims.play(this, "volley");
                    volleyAt = tickCount + BossAnims.lead(this, 0.3);
                } else {
                    BossAnims.play(this, "note");
                    noteAt = tickCount + 6;
                }
            }
            if (--castIn <= 0 && !singing) {
                castIn = castInterval();
                BossAnims.play(this, "cast");
                castAt = tickCount + 10;
            }
            if (--songIn <= 0 && !singing && castAt < tickCount) {
                songIn = songInterval();
                song(level, player);
                castIn = Math.max(castIn, 50);
                noteIn = Math.max(noteIn, 30);
            }
        }
        if (tickCount == volleyAt && noteTarget != null && level.getPlayerByUUID(noteTarget) instanceof Player p && p.isAlive()) volley(level, p);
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
            level.sendParticles(Fx.puff(0x3E7884, 0.8f), getX(), getY() + 1.2, getZ(), 2, 0.4, 0.5, 0.4, 0.01);
        }
        if (cathedral && conductor() && tickCount % 20 == 0) tickIdle(level);
        if (cathedral && !solo() && conductor() && player != null) tickCathedral(level);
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
            e.addEffect(Fx.hex(MobEffects.DARKNESS, 60, 0));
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
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 80, 1));
            e.addEffect(Fx.hex(MobEffects.WEAKNESS, 80, 0));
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
        player.addEffect(Fx.hex(MobEffects.CONFUSION, 6 * 20, 0));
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

    // ---------- п. 4.95: веер нот и особые песни ----------

    /** Веер: пять нот разом через 24° (доворачивают к цели — сходятся на ней). Сколько выпущено. */
    public List<ChoirNote> volley(ServerLevel level, LivingEntity target) {
        List<ChoirNote> out = new ArrayList<>();
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        for (float a : BossMath.volleyYaws(0f, BossMath.VOLLEY_NOTES, BossMath.VOLLEY_SPREAD)) {
            ChoirNote n = new ChoirNote(level, this, target);
            n.setDeltaMovement(n.getDeltaMovement().yRot(a * Mth.DEG_TO_RAD));
            level.addFreshEntity(n);
            out.add(n);
        }
        Fx.send(level, Fx.Kind.CHORD, position().add(0, 1.2, 0), voice().tint & 0xFFFFFF, 1.1f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.6f, 0.4f + voice().ordinal() * 0.25f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1.2f, 0.6f);
        return out;
    }

    /** Особая песнь голоса: столпы тишины, фанфара или цветущие круги. */
    public void song(ServerLevel level, @Nullable Player target) {
        BossAnims.play(this, "song");
        switch (voice()) {
            case SILENCER -> pillars(level, BossAnims.lead(this, 1.5));
            case HERALD -> startFanfare(level, BossAnims.lead(this, 2.0));
            case HEALER -> later(BossAnims.lead(this, 0.6), () -> blooms(level));
        }
    }

    private Runnable pending;
    private int pendingAt = -1;

    private void later(int ticks, Runnable r) {
        pending = r;
        pendingAt = tickCount + ticks;
        songAt = pendingAt;
    }

    /** Глушитель: метки под каждым игроком у арены и рядом (всего до четырёх); через fallIn тиков — столпы. */
    public List<Vec3> pillars(ServerLevel level, int fallIn) {
        List<Vec3> spots = new ArrayList<>();
        Vec3 c = Vec3.atBottomCenterOf(home());
        double radius = solo() ? BossMath.LAIR_RADIUS : 12;
        for (ServerPlayer p : playersAtArena(level)) {
            if (spots.size() >= BossMath.PILLAR_COUNT) break;
            spots.add(new Vec3(p.getX(), c.y, p.getZ()));
        }
        Vec3 base = spots.isEmpty() ? c : spots.get(0);
        for (int guard = 0; spots.size() < BossMath.PILLAR_COUNT && guard < 20; guard++) {
            double a = random.nextDouble() * Math.PI * 2, d = 1.8 + random.nextDouble() * BossMath.PILLAR_SCATTER;
            double[] xz = BossMath.clampTo(base.x + Math.cos(a) * d, base.z + Math.sin(a) * d, c.x, c.z, radius);
            Vec3 s = new Vec3(xz[0], c.y, xz[1]);
            boolean apart = true;
            for (Vec3 o : spots) apart &= o.distanceToSqr(s) > 2.2 * 2.2;
            if (apart) spots.add(s);
        }
        songAt = tickCount + fallIn;
        for (Vec3 s : spots) pillars.add(new Pillar(s, tickCount + fallIn));
        level.playSound(null, blockPosition(), SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.HOSTILE, 1.4f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 2f, 0.7f);
        return spots;
    }

    /** Метки дрожат; в срок — столп: урон, тишина печатям, подбрасывает. */
    private void tickPillars(ServerLevel level) {
        if (pendingAt >= 0 && tickCount >= pendingAt) {
            Runnable r = pending;
            pending = null;
            pendingAt = -1;
            if (r != null) r.run();
        }
        int color = voice().tint & 0xFFFFFF;
        for (Iterator<Pillar> it = pillars.iterator(); it.hasNext(); ) {
            Pillar p = it.next();
            int left = p.fallAt() - tickCount;
            if (left > 0) {
                if (left % 5 == 0) Fx.send(level, Fx.Kind.AIM, p.at().add(0, 0.02, 0), Vec3.ZERO, color, (float) BossMath.PILLAR_RADIUS);
                if (left % 3 == 0) level.sendParticles(Fx.puff(0x3E7884, 0.8f), p.at().x, p.at().y + 0.2, p.at().z, 2, 0.5, 0.05, 0.5, 0.02);
                continue;
            }
            it.remove();
            Fx.send(level, Fx.Kind.PILLAR, p.at(), Vec3.ZERO, color, 7f);
            level.playSound(null, BlockPos.containing(p.at()), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.2f, 0.5f);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(p.at(), p.at()).inflate(BossMath.PILLAR_RADIUS + 0.5, 3, BossMath.PILLAR_RADIUS + 0.5), this::foe)) {
                if (Math.hypot(e.getX() - p.at().x, e.getZ() - p.at().z) > BossMath.PILLAR_RADIUS + e.getBbWidth() / 2) continue;
                if (e.getY() - p.at().y > 3) continue;
                e.hurt(damageSources().indirectMagic(this, this), BossMath.PILLAR_DAMAGE);
                hush(e, BossMath.PILLAR_SILENCE);
                e.setDeltaMovement(e.getDeltaMovement().multiply(0.2, 0, 0.2).add(0, 0.55, 0));
                e.hurtMarked = true;
            }
        }
    }

    /** Вестник: набирает воздух ticks тиков (искры стягиваются к раструбу) — потом фанфара. */
    public void startFanfare(ServerLevel level, int ticks) {
        fanfareAt = tickCount + ticks;
        songAt = fanfareAt;
        level.playSound(null, blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 2f, 0.5f);
        for (ServerPlayer p : playersAtArena(level)) p.displayClientMessage(Component.translatable("message.arcanum.choir_fanfare"), true);
    }

    public boolean charging() {
        return fanfareAt >= 0;
    }

    private void tickFanfare(ServerLevel level) {
        if (fanfareAt < 0) return;
        int left = fanfareAt - tickCount;
        Vec3 horn = getEyePosition().add(getLookAngle().scale(0.8));
        if (left > 0) {
            if (left % 3 == 0) Fx.send(level, Fx.Kind.FANFARE, horn, Vec3.ZERO, voice().tint & 0xFFFFFF, 1f);
            if (left % 10 == 0) level.playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), SoundSource.HOSTILE, 1.4f,
                    0.5f + (1 - left / 40f) * 0.5f);
            return;
        }
        fanfareAt = -1;
        fanfare(level);
    }

    /** Фанфара: всем в 18 блоках, кого Вестник видит (за колонной — цел), 9 урона, отброс и Тьма. Скольких задело. */
    public int fanfare(ServerLevel level) {
        int color = voice().tint & 0xFFFFFF;
        Vec3 eye = getEyePosition();
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.FANFARE_RANGE), this::foe)) {
            if (e.distanceTo(this) > BossMath.FANFARE_RANGE || !seen(level, eye, e)) continue;
            e.hurt(damageSources().indirectMagic(this, this), BossMath.FANFARE_DAMAGE);
            Vec3 away = e.position().subtract(position()).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.ZERO : away.normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(away.x * 1.1, 0.45, away.z * 1.1));
            e.hurtMarked = true;
            e.addEffect(Fx.hex(MobEffects.DARKNESS, 60, 0));
            Fx.send(level, Fx.Kind.RAY, eye, e.getEyePosition().subtract(eye), color, 0.9f); // звук бьёт лучом в того, кого видно
            hit++;
        }
        Vec3 floor = new Vec3(getX(), home().getY(), getZ());
        for (int k = 0; k < 2; k++) rings.add(new Ring(floor, tickCount + k * 5, 0.9, BossMath.FANFARE_RANGE, 0f, color, false, new HashSet<>()));
        Fx.send(level, Fx.Kind.FANFARE, eye, new Vec3(BossMath.FANFARE_RANGE, 0, 0), color, 1f);
        level.playSound(null, blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 3f, 1.1f);
        level.playSound(null, blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.4f, 1.4f);
        return hit;
    }

    /** Видна ли цель от глаз — до её глаз или середины тела не мешает ни один блок. */
    private boolean seen(ServerLevel level, Vec3 eye, LivingEntity e) {
        for (Vec3 to : new Vec3[]{e.getEyePosition(), e.position().add(0, e.getBbHeight() * 0.5, 0)}) {
            var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, this));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return true;
        }
        return false;
    }

    /** Целитель: три цветущих круга вокруг середины арены. */
    public List<Vec3> blooms(ServerLevel level) {
        List<Vec3> out = new ArrayList<>();
        Vec3 c = Vec3.atBottomCenterOf(home());
        double ring = solo() ? BossMath.BLOOM_RING : 8;
        for (double[] xz : BossMath.bloomSpots(c.x, c.z, BossMath.BLOOM_COUNT, ring, random.nextDouble() * Math.PI * 2)) {
            Vec3 at = new Vec3(xz[0], c.y, xz[1]);
            blooms.add(new Bloom(at, tickCount));
            out.add(at);
            Fx.send(level, Fx.Kind.BLOSSOM, at.add(0, 0.02, 0), Vec3.ZERO, voice().tint & 0xFFFFFF, (float) BossMath.BLOOM_RADIUS + 0.3f);
        }
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 2f, 1.2f);
        level.playSound(null, blockPosition(), SoundEvents.CHERRY_LEAVES_PLACE, SoundSource.HOSTILE, 2f, 0.8f);
        for (ServerPlayer p : playersAtArena(level)) p.displayClientMessage(Component.translatable("message.arcanum.choir_bloom"), true);
        return out;
    }

    public int bloomCount() {
        return blooms.size();
    }

    /** Круги цветут: раз в секунду лечат самую раненую фигуру Хора; кто простоял в круге секунду — растоптал. */
    private void tickBlooms(ServerLevel level) {
        int color = voice().tint & 0xFFFFFF;
        for (Iterator<Bloom> it = blooms.iterator(); it.hasNext(); ) {
            Bloom b = it.next();
            int age = tickCount - b.born;
            boolean stood = false;
            for (LivingEntity e : level.getEntitiesOfClass(Player.class, new AABB(b.at, b.at).inflate(BossMath.BLOOM_RADIUS + 0.5, 2, BossMath.BLOOM_RADIUS + 0.5), this::foe)) {
                if (Math.hypot(e.getX() - b.at.x, e.getZ() - b.at.z) <= BossMath.BLOOM_RADIUS + 0.3 && Math.abs(e.getY() - b.at.y) < 1.5) stood = true;
            }
            if (stood && ++b.trampled >= BossMath.BLOOM_TRAMPLE) {
                it.remove();
                Fx.send(level, Fx.Kind.BLOSSOM, b.at.add(0, 0.1, 0), Vec3.ZERO, color, -(float) BossMath.BLOOM_RADIUS);
                level.playSound(null, BlockPos.containing(b.at), SoundEvents.CHERRY_LEAVES_BREAK, SoundSource.HOSTILE, 2f, 0.7f);
                level.playSound(null, BlockPos.containing(b.at), SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.HOSTILE, 1.2f, 1.3f);
                continue;
            }
            if (age >= BossMath.BLOOM_TICKS) {
                it.remove();
                continue;
            }
            if (age % 8 == 0) Fx.send(level, Fx.Kind.BLOSSOM, b.at.add(0, 0.02, 0), Vec3.ZERO, color, (float) BossMath.BLOOM_RADIUS + 0.3f);
            if (age > 0 && age % BossMath.BLOOM_PULSE == 0) bloomHeal(level, b.at);
        }
    }

    private void bloomHeal(ServerLevel level, Vec3 from) {
        List<ChoirSinger> m = solo() ? List.of(this) : members();
        float[] hp = new float[m.size()], max = new float[m.size()];
        for (int i = 0; i < m.size(); i++) {
            hp[i] = m.get(i).getHealth();
            max[i] = m.get(i).getMaxHealth();
        }
        int k = BossMath.mostWounded(hp, max, 1.0);
        if (k < 0) return;
        ChoirSinger s = m.get(k);
        s.heal(BossMath.BLOOM_HEAL);
        Vec3 step = s.position().add(0, 1.2, 0).subtract(from);
        for (int i = 0; i <= 8; i++) {
            Vec3 at = from.add(step.scale(i / 8.0));
            level.sendParticles(i % 2 == 0 ? ParticleTypes.HEART : ParticleTypes.CHERRY_LEAVES, at.x, at.y + 0.3, at.z, 1, 0.05, 0.05, 0.05, 0);
        }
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
            if (ring.damage() <= 0) continue; // кольца фанфары — только вид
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

    // ---------- п. 4.97: Собор — орган, Безмолвный колокол, плач витражей ----------

    /** Волна органа: откуда (ось нефа у труб, на уровне ног), куда, длина нефа, чётность дорожек, начало, кого задела. */
    private static final class OrganWave {
        final Vec3 origin, dir;
        final double length;
        final int parity, start, lanes;
        final Set<UUID> hit = new HashSet<>();

        OrganWave(Vec3 origin, Vec3 dir, double length, int parity, int start, int lanes) {
            this.origin = origin;
            this.dir = dir;
            this.length = length;
            this.parity = parity;
            this.start = start;
            this.lanes = lanes;
        }
    }

    /** Осколок плача: когда вылетит, откуда, чьего цвета. */
    private record Shard(int at, Vec3 from, Voice voice) {
    }

    private final List<OrganWave> organ = new ArrayList<>();
    private final List<Shard> shards = new ArrayList<>();
    private int organIn = BossMath.ORGAN_INTERVAL * 3 / 4, tollIn = BossMath.TOLL_INTERVAL, tollStart = -1;
    @Nullable
    private Vec3 tollCenter;
    private double tollRadius;
    @Nullable
    private BlockPos tollBell;

    /** Катится ли звук органа (или светятся дорожки). */
    public boolean organPlaying() {
        return !organ.isEmpty();
    }

    /** Качается ли Безмолвный колокол (удар ещё впереди). */
    public boolean tolling() {
        return tollStart >= 0;
    }

    public int organWaves() {
        return organ.size();
    }

    public int shardsPending() {
        return shards.size();
    }

    /** Дирижёр в Соборе: орган и колокол по очереди, не поверх друг друга; хорал после них ждёт. */
    private void tickCathedral(ServerLevel level) {
        organIn--;
        tollIn--;
        if (organPlaying() || tolling() || heart == null) return;
        BlockPos c = arcanum.underside.ChoirCathedral.centerOf(heart);
        if (organIn <= 0) {
            organIn = BossMath.ORGAN_INTERVAL;
            tollIn = Math.max(tollIn, 160);
            chorusIn = Math.max(chorusIn, 120);
            organ(level, arcanum.underside.ChoirCathedral.organOrigin(c), new Vec3(0, 0, 1), arcanum.underside.ChoirCathedral.ORGAN_LENGTH);
        } else if (tollIn <= 0) {
            tollIn = BossMath.TOLL_INTERVAL;
            organIn = Math.max(organIn, 160);
            chorusIn = Math.max(chorusIn, 120);
            toll(level, Vec3.atBottomCenterOf(arcanum.underside.ChoirCathedral.hall(c)), BossMath.TOLL_RADIUS, arcanum.underside.ChoirCathedral.bell(c));
        }
    }

    /**
     * Орган: Хор поёт к своду, трубы набирают воздух, по чётным дорожкам (вдоль dir от origin) светятся полосы — и
     * катится звуковая стена; через ORGAN_GAP тиков — по нечётным.
     */
    public void organ(ServerLevel level, Vec3 origin, Vec3 dir, double length) {
        organ(level, origin, dir, length, BossMath.ORGAN_LANES);
    }

    /** Орган на lanes дорожек (в Соборе — ORGAN_LANES во всю ширину нефа). */
    public void organ(ServerLevel level, Vec3 origin, Vec3 dir, double length, int lanes) {
        Vec3 d = dir.multiply(1, 0, 1).normalize();
        organ.add(new OrganWave(origin, d, length, 0, tickCount, lanes));
        organ.add(new OrganWave(origin, d, length, 1, tickCount + BossMath.ORGAN_GAP, lanes));
        for (ChoirSinger s : members()) BossAnims.play(s, "chorus");
        level.playSound(null, BlockPos.containing(origin), SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), SoundSource.HOSTILE, 3f, 0.5f);
        level.playSound(null, BlockPos.containing(origin), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 2.5f, 0.5f);
        for (ServerPlayer p : playersAtArena(level)) p.displayClientMessage(Component.translatable("message.arcanum.choir_organ"), true);
    }

    private void tickOrgan(ServerLevel level) {
        for (Iterator<OrganWave> it = organ.iterator(); it.hasNext(); ) {
            OrganWave w = it.next();
            int age = tickCount - w.start;
            if (age < 0) continue;
            double front = BossMath.organFront(age);
            if (front > w.length + 1) {
                it.remove();
                continue;
            }
            Vec3 across = new Vec3(w.dir.z, 0, -w.dir.x);
            if (age == BossMath.ORGAN_WARN) {
                level.playSound(null, BlockPos.containing(w.origin), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2.5f, 0.6f);
                level.playSound(null, BlockPos.containing(w.origin), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.HOSTILE, 3f, 0.5f);
            }
            if (front >= 0 && age % 3 == 0) {
                Vec3 at = w.origin.add(w.dir.scale(Math.min(front, w.length)));
                level.playSound(null, BlockPos.containing(at), SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), SoundSource.HOSTILE, 2f,
                        0.5f + (float) (front / w.length) * 0.5f);
            }
            for (int lane = 0; lane < w.lanes; lane++) {
                if (!BossMath.organSounds(lane, w.parity)) continue;
                Vec3 start = w.origin.add(across.scale(BossMath.organOffset(lane, w.lanes)));
                int color = Voice.values()[lane % 3].tint & 0xFFFFFF;
                if (front < 0) {
                    if (age % 4 == 0) Fx.send(level, Fx.Kind.FISSURE, start.add(0, 0.02, 0), w.dir.scale(w.length), color, 1f);
                    if (age % 6 == 0) Fx.send(level, Fx.Kind.ORGAN, start.add(0, 2.5, 0), w.dir, color, -1f);
                    continue;
                }
                Vec3 at = start.add(w.dir.scale(Math.min(front, w.length)));
                if (age % 2 == 0) Fx.send(level, Fx.Kind.ORGAN, at, w.dir, color, (float) BossMath.ORGAN_LANE);
                double reach = Math.max(BossMath.ORGAN_LANE, BossMath.ORGAN_SPEED + 1.5);
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(reach, 4, reach), this::foe)) {
                    Vec3 rel = e.position().subtract(w.origin);
                    if (BossMath.organLane(rel.dot(across), w.lanes) != lane || Math.abs(rel.dot(w.dir) - front) > BossMath.ORGAN_SPEED * 0.5 + 0.9) continue;
                    if (Math.abs(e.getY() - w.origin.y) > 4 || !w.hit.add(e.getUUID())) continue;
                    e.hurt(damageSources().indirectMagic(this, this), BossMath.ORGAN_DAMAGE);
                    e.setDeltaMovement(w.dir.x * 0.9, 0.35, w.dir.z * 0.9);
                    e.hurtMarked = true;
                }
            }
        }
    }

    /**
     * Безмолвный колокол: Хор тянется к своду, колокол качается трижды, граница круга radius у center светится; на
     * TOLL_WARN — удар: всем в круге урон, отброс и немота. bell — сам колокол (качнуть его), может не быть.
     */
    public void toll(ServerLevel level, Vec3 center, double radius, @Nullable BlockPos bell) {
        tollStart = tickCount;
        tollCenter = center;
        tollRadius = radius;
        tollBell = bell == null ? null : bell.immutable();
        for (ChoirSinger s : members()) BossAnims.play(s, "toll");
        for (ServerPlayer p : playersAtArena(level)) p.displayClientMessage(Component.translatable("message.arcanum.choir_toll"), true);
    }

    private void tickToll(ServerLevel level) {
        if (tollStart < 0 || tollCenter == null) return;
        int age = tickCount - tollStart;
        int color = Voice.SILENCER.tint & 0xFFFFFF;
        Vec3 top = tollBell != null ? Vec3.atBottomCenterOf(tollBell) : tollCenter.add(0, 8, 0);
        if (age < BossMath.TOLL_WARN) {
            if (age % 20 == 0) knell(level, top, color);
            if (age % 4 == 0) Fx.send(level, Fx.Kind.TOLL, tollCenter, Vec3.ZERO, color, (float) tollRadius);
            return;
        }
        tollStart = -1;
        Fx.send(level, Fx.Kind.TOLL, tollCenter, new Vec3(1, top.y - tollCenter.y, 0), color, (float) tollRadius);
        level.playSound(null, BlockPos.containing(top), SoundEvents.BELL_RESONATE, SoundSource.HOSTILE, 3f, 0.5f);
        level.playSound(null, BlockPos.containing(tollCenter), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 3f, 0.5f);
        double h = top.y - tollCenter.y + 2;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(tollCenter, tollCenter).inflate(tollRadius + 1, h, tollRadius + 1), this::foe)) {
            Vec3 d = e.position().subtract(tollCenter);
            if (!BossMath.tollHits(d.horizontalDistance(), tollRadius) || d.y < -1.5) continue;
            e.hurt(damageSources().indirectMagic(this, this), BossMath.TOLL_DAMAGE);
            hush(e, BossMath.TOLL_HUSH);
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
            Vec3 out = d.horizontalDistanceSqr() > 1e-4 ? d.multiply(1, 0, 1).normalize() : new Vec3(1, 0, 0);
            e.setDeltaMovement(out.x * 0.9, 0.45, out.z * 0.9);
            e.hurtMarked = true;
        }
    }

    /** Удар колокола: качнуть настоящий колокол (если он есть), звон, кольца света вокруг него. */
    private void knell(ServerLevel level, Vec3 top, int color) {
        if (tollBell != null && level.getBlockState(tollBell).getBlock() instanceof net.minecraft.world.level.block.BellBlock bell) {
            bell.attemptToRing(level, tollBell, net.minecraft.core.Direction.NORTH);
        }
        level.playSound(null, BlockPos.containing(top), SoundEvents.BELL_BLOCK, SoundSource.HOSTILE, 3f, 0.5f);
        level.playSound(null, BlockPos.containing(top), SoundEvents.BELL_RESONATE, SoundSource.HOSTILE, 1.5f, 0.6f);
        Fx.send(level, Fx.Kind.TOLL, top, Vec3.ZERO, color, -1f);
    }

    /**
     * Плач витражей: пал голос — из каждой точки from (окна его цвета) по LAMENT_SHARDS осколков-нот его цвета в
     * ближнего, раз в LAMENT_GAP тиков. Сколько осколков полетит.
     */
    public int lament(ServerLevel level, Voice voice, List<Vec3> from) {
        Vec3 mid = Vec3.atCenterOf(home());
        for (Vec3 p : from) {
            for (int k = 0; k < BossMath.LAMENT_SHARDS; k++) shards.add(new Shard(tickCount + 8 + k * BossMath.LAMENT_GAP, p, voice));
            Vec3 in = mid.subtract(p).multiply(1, 0, 1);
            Fx.send(level, Fx.Kind.LAMENT, p, in.lengthSqr() > 1e-4 ? in.normalize() : Vec3.ZERO, voice.tint & 0xFFFFFF, 1f);
            level.playSound(null, BlockPos.containing(p), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 2f, 0.6f);
        }
        return from.size() * BossMath.LAMENT_SHARDS;
    }

    private void tickShards(ServerLevel level) {
        for (Iterator<Shard> it = shards.iterator(); it.hasNext(); ) {
            Shard s = it.next();
            if (tickCount < s.at()) continue;
            it.remove();
            LivingEntity t = null;
            double best = BossMath.CHOIR_RANGE * BossMath.CHOIR_RANGE;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(s.from(), s.from()).inflate(BossMath.CHOIR_RANGE), this::foe)) {
                double dd = e.distanceToSqr(s.from()); // ближний к окну
                if (dd < best) {
                    best = dd;
                    t = e;
                }
            }
            if (t == null) continue;
            level.addFreshEntity(new ChoirNote(level, this, s.from(), t, s.voice()));
            level.playSound(null, BlockPos.containing(s.from()), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1.5f, 0.8f);
        }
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
                level.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xE6FFFFFF), getX(), getY() + 1.3, getZ(), 6, 0.5, 0.6, 0.5, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.HOSTILE, 1.2f, 1.6f);
            }
            return false;
        }
        return super.hurt(source, amount);
    }

    // ---------- появление и гибель по ступеням (п. 4.118) ----------

    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> ARRIVAL =
            net.minecraft.network.syncher.SynchedEntityData.defineId(ChoirSinger.class, net.minecraft.network.syncher.EntityDataSerializers.INT);
    private final BossStage.Arrival stage = new BossStage.Arrival(this, ARRIVAL, () -> "choir_silencer");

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
        BossStage.tickDeath(this, "choir_silencer", this::dying);
    }

    /** Кадры появления: свет сходит столбом, крылья раскрываются, в руке загорается предмет. */
    private void arising(ServerLevel level, int t) {
        int c = voice().tint & 0xFFFFFF;
        Vec3 mid = position().add(0, getBbHeight() * 0.55, 0);
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("choir_singer")));
        if (t == 0) {
            level.playSound(null, blockPosition(), Reg.sfx("entity.choir_singer.arise"), SoundSource.HOSTILE, 1.8f, 1f + (voice().ordinal() - 1) * 0.06f);
            Fx.send(level, Fx.Kind.RAY, position().add(0, 9, 0), new Vec3(0, -9, 0), c, 1.2f);
        }
        if (t < 24 && t % 2 == 0) level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), 0xD0000000 | c), mid.x, mid.y + 2.6 - t * 0.09, mid.z, 5, 0.5, 0.15, 0.5, 0.01);
        if (t == 22) {
            Fx.send(level, Fx.Kind.CHORD, mid, c, 1.3f);
            BossStage.motes(level, mid, 0xFFFFFF, 14, 0.9, 0.05);
        }
        if (t == 33) BossStage.motes(level, mid.add(0, 0.4, 0), c, 12, 0.6, 0.06);
    }

    /** Кадры гибели: последняя нота, предмет гаснет — и фигура рассыпается столбом света и перьев. */
    private void dying(ServerLevel level, int t) {
        int c = voice().tint & 0xFFFFFF, fall = BossStage.at(1.55);
        Vec3 mid = position().add(0, getBbHeight() * 0.55, 0);
        if (t == 1) Fx.send(level, Fx.Kind.CHORD, mid, c, 1.2f);
        if (t < fall && t % 3 == 0) BossStage.motes(level, mid, t % 2 == 0 ? 0xFFFFFF : c, 4, 0.6, 0.04);
        if (t == BossStage.at(0.6)) {
            Fx.send(level, Fx.Kind.TOLL, position().add(0, getBbHeight() + 0.4, 0), Vec3.ZERO, c, -1f);
            level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.6f, 0.6f);
        }
        if (t == fall) {
            BossStage.finale(level, this, c, 1f);
            Fx.send(level, Fx.Kind.RAY, position(), new Vec3(0, 12, 0), c, 1.8f);
            Fx.send(level, Fx.Kind.CHORD, mid, c, 1.8f);
        }
        if (t >= fall) level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), 0xE0000000 | c), mid.x, mid.y, mid.z, 5, 0.5, 0.9, 0.5, 0.06);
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
        BossStage.still(this);
        bar.removeAllPlayers();
        if (!wasAlive || echo || !(level() instanceof ServerLevel level)) return;
        if (solo()) {
            spawnAtLocation(new ItemStack(voice().echo()));
            for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40))) {
                if (!(p instanceof ServerPlayer sp)) continue;
                ResearchLogic.grant(sp, VOICES);
                arcanum.core.Milestones.award(sp, "choir_voice");
                sp.displayClientMessage(Component.translatable("message.arcanum.voice_defeated", getDisplayName()), false);
            }
            return;
        }
        spawnAtLocation(new ItemStack(Reg.SILENT_SHARD.get()));
        List<ChoirSinger> rest = members();
        if (cathedral && heart != null && !rest.isEmpty()) { // п. 4.97: витражи павшего голоса плачут осколками
            rest.get(0).lament(level, voice(), arcanum.underside.ChoirCathedral.windows(arcanum.underside.ChoirCathedral.centerOf(heart), voice().ordinal()));
            for (ChoirSinger s : rest) BossAnims.play(s, "call");
            for (ServerPlayer p : playersAtArena(level)) {
                p.displayClientMessage(Component.translatable("message.arcanum.choir_lament", Component.translatable("entity.arcanum.choir_singer." + voice().id)), true);
            }
        }
        if (!rest.isEmpty()) return;
        spawnAtLocation(new ItemStack(Reg.TOLL_FLAIL.get())); // п. 4.112: трофей — с последнего голоса Хора
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            ResearchLogic.grant(sp, RESEARCH);
            arcanum.core.Milestones.award(sp, "silent_choir");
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
        return arcanum.core.Reg.sfx("entity.choir_singer.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 180;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.choir_singer.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.choir_singer.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.9f + voice().ordinal() * 0.08f; // три голоса хора: низкий, средний, высокий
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
