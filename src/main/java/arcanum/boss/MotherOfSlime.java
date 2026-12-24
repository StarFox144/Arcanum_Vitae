package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.logistics.JarData;
import arcanum.mob.CreepingSlime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Матерь Слизи (19.2, п. 4.82) — женщина из порченого студня ростом в три с половиной блока: подол — лужа слизи,
 * в груди светится ядро, внутри плавают зародыши, на голове — венец. Живёт в своём чертоге в Изнанке и просыпается,
 * когда в колыбель вкладывают Сердце Выводка. 500 здоровья (+50 % за каждого лишнего игрока).
 * <ul>
 *   <li>всегда: хлыст рукой (8 урона в дуге перед ней), три сгустка слизи по дуге, <b>объятие</b> — бросается
 *       и поглощает игрока: держит в себе до 4 секунд, по 2 урона раз в полсекунды; вырваться — нанести ей 30 урона
 *       (бьют друзья снаружи или сам пойманный изнутри);</li>
 *   <li>ниже 60 %: <b>выводок</b> — рожает трёх Ползучих слизней и время от времени зовёт их к себе: добравшийся
 *       до неё ребёнок вливается обратно и лечит её на 15; <b>растворение</b> — уходит в пол (неуязвима), плывёт лужей
 *       под игрока и выныривает: 9 урона и подброс в 3 блоках, кольцо слизи;</li>
 *   <li>ниже 30 %: <b>слизистый дождь</b> — 3 секунды с потолка падают сгустки (за секунду до удара — круг на
 *       полу), паузы между действиями короче.</li>
 * </ul>
 * П. 4.88 — ещё четыре удара: <b>пузыри</b> (весь бой; ловят и поднимают, через 2 секунды лопаются; удар лопает
 * пузырь без вреда), <b>щупальца</b> (весь бой; пол под игроками пузырится, затем щупальце бьёт снизу и хлещет вокруг,
 * его можно срубить), <b>зов</b> (с 60 %; кто смотрит на неё, того тянет к ней в объятие — отвести взгляд),
 * <b>гейзеры</b> (с 30 %; лужи её слизи на полу взрываются по очереди). На смене фазы — поза и ударная волна.
 * Боится Пламени (урон ×2) и Света (огонёк Фонаря жжёт). Дроп — Банка 64 эссенции Скверны и Ядро Порчи (для
 * Великого ритуала). Эхо (фаза 3 Ткача) — ослабленная копия без выводка и дропа. Чертог пуст полминуты — Матерь
 * уходит в колыбель, Сердце Выводка возвращается.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public class MotherOfSlime extends SlimeMaiden implements Echo {
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/mother_of_slime");
    public static final ResourceLocation CORRUPTIO = ArcanumMod.rl("corruptio");
    /** Тег выводка: UUID матери в постоянных данных Ползучей слизи. */
    public static final String BROOD_TAG = "arcanum:brood_of";
    private static final EntityDataAccessor<Boolean> MELTED = SynchedEntityData.defineId(MotherOfSlime.class, EntityDataSerializers.BOOLEAN);

    private boolean echo;
    @Nullable
    private UUID held;
    private int heldTicks;
    private float heldDamage;
    private boolean releasing;
    private int meltTicks, rainLeft, idle;
    private final List<long[]> rainDrops = new ArrayList<>(); // [x, y, z (биты double), тик падения]
    /** п. 4.88: тиков зова осталось; тики рождения сходящихся колец зова; последняя замеченная фаза (0 — ещё нет). */
    private int lureLeft, lastPhase;
    private final List<Integer> lureRings = new ArrayList<>();
    /** Гейзер: где, лужа (уйдёт после удара, может не быть), когда метка и когда удар. */
    private record Geyser(Vec3 at, @Nullable BlockPos pool, int warnAt, int due) {
    }

    private final List<Geyser> geysers = new ArrayList<>();
    /** Цвета п. 4.88: опаловый розовый зова и фиолет студня. */
    private static final int PINK = 0xFF8CD0, JELLY = 0xC888E0;

    public MotherOfSlime(EntityType<? extends MotherOfSlime> type, Level level) {
        super(type, level, BossEvent.BossBarColor.GREEN);
        leash = BossMath.CHAMBER_LEASH;
        xpReward = 80;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.MOTHER_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, BossMath.LASH_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.85)
                .add(Attributes.FOLLOW_RANGE, 40)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MELTED, false);
    }

    @Override
    protected String modelName() {
        return "mother_of_slime";
    }

    @Override
    protected float baseHealth() {
        return BossMath.MOTHER_HEALTH;
    }

    @Override
    protected float lashDamage() {
        return BossMath.LASH_DAMAGE;
    }

    public int phase() {
        return BossMath.motherPhase(getHealth(), getMaxHealth());
    }

    @Override
    protected int pause() {
        return phase() >= 3 ? 10 : 20;
    }

    @Override
    protected int cooldown(Action a) {
        int c = super.cooldown(a);
        return phase() >= 3 ? Math.round(c * 0.7f) : c;
    }

    @Override
    protected int globs() {
        return phase() >= 3 ? 5 : 3;
    }

    /** Светлячки — бледно-зелёные, капли — фиолетовые слёзы; растворённая в полу — без них; у короны — искры. */
    @Override
    protected int fxColor() {
        return random.nextBoolean() ? 0xC8FF90 : 0xC888E0;
    }

    @Override
    protected int lashColor() {
        return 0xE890E8;
    }

    @Override
    protected net.minecraft.core.particles.ParticleOptions drip() {
        return net.minecraft.core.particles.ParticleTypes.FALLING_OBSIDIAN_TEAR;
    }

    @Override
    protected void clientFx() {
        if (melted()) return;
        super.clientFx();
        if (random.nextInt(16) == 0) { // редкая искра с капель венца (не фонтан над головой)
            double a = random.nextDouble() * Math.PI * 2;
            level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (110 << 24) | 0xFFC8EC),
                    getX() + Math.cos(a) * 0.3, getY() + getBbHeight() * 0.93, getZ() + Math.sin(a) * 0.3, 0, 0.008, 0);
        }
    }

    /** Растворена в полу: модель не видна, урон не проходит. */
    public boolean melted() {
        return entityData.get(MELTED);
    }

    @Override
    protected boolean leashExempt() {
        return melted();
    }

    @Override
    protected boolean busy() {
        return held != null || melted() || meltTicks > 0 || lureLeft > 0;
    }

    @Override
    protected Action chooseAction(ServerLevel level, LivingEntity target, double d) {
        int phase = phase();
        if (phase >= 3 && ready(Action.GEYSER) && random.nextFloat() < 0.7f) return Action.GEYSER;
        if (phase >= 3 && ready(Action.RAIN)) return Action.RAIN;
        if (phase >= 2 && ready(Action.TIDE) && random.nextFloat() < 0.55f) return Action.TIDE;
        if (phase >= 2 && !echo && ready(Action.BIRTH) && brood(level).size() < BossMath.BROOD_MAX) return Action.BIRTH;
        if (phase >= 2 && ready(Action.LURE) && d > 5 && target instanceof Player) return Action.LURE;
        if (phase >= 2 && ready(Action.MELT) && d > 4 && random.nextFloat() < 0.6f) return Action.MELT;
        if (ready(Action.COLUMNS) && d > 5 && random.nextFloat() < 0.5f) return Action.COLUMNS;
        if (ready(Action.TENDRIL) && d > 3 && random.nextFloat() < 0.5f) return Action.TENDRIL;
        if (d < 4.5 && ready(Action.LASH)) return Action.LASH;
        if (d < 7 && ready(Action.EMBRACE) && target instanceof Player) return Action.EMBRACE;
        if (d > 4 && ready(Action.BUBBLE) && bubbles(level).size() < BossMath.BUBBLE_MAX) return Action.BUBBLE;
        if (d > 3 && ready(Action.TENDRIL)) return Action.TENDRIL;
        if (d >= 3.5 && ready(Action.SPIT)) return Action.SPIT;
        return Action.NONE;
    }

    @Override
    protected void perform(ServerLevel level, @Nullable LivingEntity target, Action a, int t) {
        super.perform(level, target, a, t);
        switch (a) {
            case EMBRACE -> {
                if (t == 8 && target != null) { // бросок
                    Vec3 to = target.position().subtract(position()).multiply(1, 0, 1);
                    if (to.lengthSqr() > 1e-4) setDeltaMovement(to.normalize().scale(Math.min(1.1, to.length() * 0.28)).add(0, 0.15, 0));
                    hurtMarked = true;
                }
                if (t >= 10 && t <= 16 && held == null && target instanceof Player p && distanceTo(p) < 2.6) grab(level, p);
            }
            case BIRTH -> {
                if (t == 16) birth(level, 3);
            }
            case MELT -> {
                if (t == 14) {
                    entityData.set(MELTED, true);
                    meltTicks = 40;
                    level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.5f, 0.5f);
                }
            }
            case RAIN -> {
                if (t == 8) {
                    rainLeft = BossMath.RAIN_TICKS;
                    tellArena(level, Component.translatable("message.arcanum.mother_rain"));
                    Fx.send(level, Fx.Kind.GEYSER, position().add(0, getBbHeight(), 0), Vec3.ZERO, JELLY, 2.5f);
                }
            }
            case BUBBLE -> {
                if (t == 12) blowBubbles(level, target);
            }
            case TENDRIL -> {
                if (t == 6) level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.6f, 0.4f);
                if (t == 14) tendrils(level, target);
            }
            case LURE -> {
                if (t == 10) lure(level);
            }
            case GEYSER -> {
                if (t == 12) geysers(level);
            }
            case TIDE -> {
                if (t == 6) {
                    tellArena(level, Component.translatable("message.arcanum.mother_tide"));
                    level.playSound(null, blockPosition(), SoundEvents.ELDER_GUARDIAN_AMBIENT, SoundSource.HOSTILE, 2f, 0.6f);
                }
                if (t == 21) tide(level);
            }
            case COLUMNS -> {
                if (t == 6) columnsGlow(level);
                if (t == 14) columns(level, target);
            }
            case PHASE -> {
                if (t == 14) phaseShock(level);
                if (t >= 14 && t <= 30 && t % 2 == 0) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(1.2 + (t - 14) * 0.75, 0, 0), PINK, 1.3f);
            }
            default -> {
            }
        }
    }

    @Override
    protected String animOf(Action a) {
        return a == Action.BIRTH ? "birth" : super.animOf(a);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive() || arising()) return;
        tickPhase(level);
        tickHold(level);
        tickMelt(level);
        tickRain(level);
        tickLure(level);
        tickGeysers(level);
        tickTide(level);
        if (tickCount % 10 == 0) tickBrood(level);
        tickIdle(level);
    }

    // ---------- п. 4.88: смена фазы ----------

    /** Перешла в новую фазу: поза с ударной волной (если не растворена и не держит пойманного). */
    private void tickPhase(ServerLevel level) {
        int phase = phase();
        if (lastPhase == 0 || phase <= lastPhase) {
            lastPhase = Math.max(lastPhase, phase);
            return;
        }
        if (melted() || meltTicks > 0 || held != null) return; // дождётся
        lastPhase = phase;
        lureLeft = 0;
        start(Action.PHASE, getTarget());
        tellArena(level, Component.translatable(phase >= 3 ? "message.arcanum.mother_phase3" : "message.arcanum.mother_phase2"));
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.mother_of_slime.wail"), SoundSource.HOSTILE, 2f, 1f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.3f);
    }

    /** Ударная волна смены фазы: отбрасывает всех в 7 блоках, светится сердце. */
    public int phaseShock(ServerLevel level) {
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(7, 2, 7), this::foe)) {
            double dx = e.getX() - getX(), dz = e.getZ() - getZ(), d = Math.hypot(dx, dz);
            if (d > 7) continue;
            if (d < 1e-3) {
                dx = 1;
                d = 1;
            }
            e.setDeltaMovement(dx / d * 1.1, 0.45, dz / d * 1.1);
            e.hurtMarked = true;
            hit++;
        }
        Fx.send(level, Fx.Kind.SPLASH, position().add(0, 2.2, 0), Vec3.ZERO, PINK, 2.4f);
        Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, JELLY, 3f);
        level.sendParticles(ParticleTypes.HEART, getX(), getY() + 3.0, getZ(), 3, 0.4, 0.2, 0.4, 0);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_BLOCK_FALL, SoundSource.HOSTILE, 2f, 0.3f);
        return hit;
    }

    // ---------- п. 4.88: пузыри ----------

    /** Её пузыри у чертога. */
    public List<SlimeBubble> bubbles(ServerLevel level) {
        return level.getEntitiesOfClass(SlimeBubble.class, new AABB(home()).inflate(leash + 8, 12, leash + 8), b -> b.isAlive() && b.of(this));
    }

    /** Выдуть пузыри (по BUBBLE_COUNT, на арене не больше BUBBLE_MAX), каждый — к своему игроку, если их несколько. */
    public List<SlimeBubble> blowBubbles(ServerLevel level, @Nullable LivingEntity target) {
        List<SlimeBubble> out = new ArrayList<>();
        int n = Math.min(BossMath.BUBBLE_COUNT, BossMath.BUBBLE_MAX - bubbles(level).size());
        List<Player> players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 4, 6, leash + 4), this::foe);
        float yaw = getYRot() * Mth.DEG_TO_RAD;
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)), side = new Vec3(Mth.cos(yaw), 0, Mth.sin(yaw));
        for (int i = 0; i < n; i++) {
            Vec3 at = position().add(fwd.scale(1.1)).add(side.scale((i - (n - 1) / 2.0) * 1.1)).add(0, 2.6 + (i % 2) * 0.4, 0);
            LivingEntity to = players.isEmpty() ? target : players.get(i % players.size());
            SlimeBubble b = SlimeBubble.create(level, this, at, to);
            b.setDeltaMovement(fwd.scale(0.15).add(side.scale((i - (n - 1) / 2.0) * 0.08)));
            level.addFreshEntity(b);
            out.add(b);
        }
        Vec3 mouth = position().add(fwd.scale(0.6)).add(0, 2.8, 0);
        Fx.send(level, Fx.Kind.SPLASH, mouth, Vec3.ZERO, 0xD8A8F8, 0.8f);
        level.sendParticles(ParticleTypes.BUBBLE_POP, mouth.x, mouth.y, mouth.z, 10, 0.3, 0.2, 0.3, 0.02);
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.HOSTILE, 2f, 0.9f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 1.5f, 1.3f);
        return out;
    }

    // ---------- п. 4.88: щупальца ----------

    /** Её щупальца у чертога. */
    public List<SlimeTendril> tendrils(ServerLevel level) {
        return level.getEntitiesOfClass(SlimeTendril.class, new AABB(home()).inflate(leash + 8, 8, leash + 8), t -> t.isAlive() && t.of(this));
    }

    /**
     * Щупальца из пола: под каждым из TENDRIL_MAX ближних игроков; если цель одна — под ней и ещё два по сторонам
     * (на 2.5 блока), чтобы стоять было нельзя.
     */
    public List<SlimeTendril> tendrils(ServerLevel level, @Nullable LivingEntity target) {
        List<LivingEntity> foes = new ArrayList<>(level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 4, 6, leash + 4), this::foe));
        if (foes.isEmpty() && target != null) foes.add(target);
        foes.sort(java.util.Comparator.comparingDouble(this::distanceToSqr));
        List<Vec3> spots = new ArrayList<>();
        for (int i = 0; i < Math.min(BossMath.TENDRIL_MAX, foes.size()); i++) spots.add(foes.get(i).position());
        if (foes.size() == 1) {
            LivingEntity f = foes.get(0);
            double a = Mth.atan2(f.getZ() - getZ(), f.getX() - getX());
            for (int s : new int[]{-1, 1}) {
                double b = a + s * Math.PI / 2;
                spots.add(f.position().add(Math.cos(b) * 2.5, 0, Math.sin(b) * 2.5));
            }
        }
        List<SlimeTendril> out = new ArrayList<>();
        for (Vec3 s : spots) {
            Vec3 floor = floorAt(level, s);
            if (floor == null) continue;
            SlimeTendril t = SlimeTendril.create(level, this, floor);
            level.addFreshEntity(t);
            out.add(t);
        }
        Fx.send(level, Fx.Kind.MARK, position().add(0, 0.06, 0), Vec3.ZERO, JELLY, 2.2f);
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.3, getZ(), 30, 1.0, 0.1, 1.0, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_BLOCK_STEP, SoundSource.HOSTILE, 2f, 0.4f);
        return out;
    }

    /** Пол под точкой (до 5 блоков вниз): верх крепкого блока; нет пола — null. */
    @Nullable
    private Vec3 floorAt(ServerLevel level, Vec3 at) {
        BlockPos p = BlockPos.containing(at.x, at.y + 0.2, at.z);
        for (int i = 0; i < 6; i++, p = p.below()) {
            if (level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP) && !level.getBlockState(p).isSolid()) {
                return new Vec3(at.x, p.getY(), at.z);
            }
        }
        return null;
    }

    // ---------- п. 4.88: зов ----------

    /** Начать зов: LURE_TICKS тиков сходятся розовые кольца, кто смотрит на неё — тянется к ней. */
    public void lure(ServerLevel level) {
        lureLeft = BossMath.LURE_TICKS;
        lureRings.clear();
        tellArena(level, Component.translatable("message.arcanum.mother_lure"));
        level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.mother_of_slime.call"), SoundSource.HOSTILE, 2.5f, 1f);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 1.2f, 0.6f);
    }

    /** Идёт ли зов (для тестов и отладки). */
    public boolean luring() {
        return lureLeft > 0;
    }

    /** Смотрит ли e на неё (на грудь — сердце). */
    public boolean looksAtHer(LivingEntity e) {
        Vec3 eye = e.getEyePosition(), look = e.getViewVector(1f);
        Vec3 to = position().add(0, getBbHeight() * 0.6, 0).subtract(eye);
        return BossMath.lookingAt(look.x, look.y, look.z, to.x, to.y, to.z);
    }

    private void tickLure(ServerLevel level) {
        if (lureLeft <= 0) {
            lureRings.clear();
            return;
        }
        lureLeft--;
        if (lureLeft % 8 == 0) lureRings.add(tickCount);
        for (java.util.Iterator<Integer> it = lureRings.iterator(); it.hasNext(); ) { // кольца сходятся к ней
            int age = tickCount - it.next();
            if (age > 24) {
                it.remove();
                continue;
            }
            if (age % 2 == 0) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(Math.max(0.8, 11 * (1 - age / 24.0)), 0, 0), PINK, 1f);
        }
        if (lureLeft % 5 == 0) level.sendParticles(ParticleTypes.HEART, getX(), getY() + getBbHeight() * 0.75, getZ(), 1, 0.5, 0.3, 0.5, 0);
        Vec3 heartAt = position().add(0, getBbHeight() * 0.6, 0);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.LURE_RANGE, 6, BossMath.LURE_RANGE), this::foe)) {
            if (e.isPassenger() || e.distanceTo(this) > BossMath.LURE_RANGE || !looksAtHer(e)) continue;
            Vec3 to = position().subtract(e.position()).multiply(1, 0, 1);
            double d = to.length();
            if (d < BossMath.LURE_GRAB) {
                if (held == null && e instanceof Player p && grab(level, p)) { // дотянула — объятие, зов окончен
                    lureLeft = 0;
                    if (action == Action.LURE) actionTick = length(Action.LURE) - 1;
                    BossAnims.play(this, "embrace");
                    return;
                }
                continue;
            }
            Vec3 pull = to.scale(BossMath.LURE_PULL / d);
            e.setDeltaMovement(pull.x, Math.min(e.getDeltaMovement().y, 0.1), pull.z);
            e.hurtMarked = true;
            if (lureLeft % 3 == 0) { // розовая нить взгляда
                Vec3 eye = e.getEyePosition();
                Vec3 mid = eye.add(heartAt.subtract(eye).scale(random.nextDouble()));
                level.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (200 << 24) | PINK), mid.x, mid.y, mid.z, 1, 0, 0, 0, 0);
            }
        }
    }

    // ---------- п. 4.88: гейзеры ----------

    /** Лужи её слизи на арене. */
    public List<BlockPos> pools(ServerLevel level) {
        List<BlockPos> out = new ArrayList<>();
        BlockPos h = home();
        int r = (int) Math.ceil(leash);
        for (BlockPos p : BlockPos.betweenClosed(h.offset(-r, -2, -r), h.offset(r, 4, r))) {
            if (level.getBlockState(p).is(Reg.CORRUPTED_OOZE.get())) out.add(p.immutable());
        }
        return out;
    }

    /** Наметить гейзеры: лужи ближе к игрокам — первыми; луж меньше GEYSER_MIN_POOLS — ещё под самими игроками. */
    public int geysers(ServerLevel level) {
        List<BlockPos> pools = pools(level);
        List<LivingEntity> foes = new ArrayList<>(level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 4, 6, leash + 4), this::foe));
        if (foes.isEmpty() && getTarget() != null) foes.add(getTarget());
        double[][] pp = new double[pools.size()][], pl = new double[foes.size()][];
        for (int i = 0; i < pools.size(); i++) pp[i] = new double[]{pools.get(i).getX() + 0.5, pools.get(i).getZ() + 0.5};
        for (int i = 0; i < foes.size(); i++) pl[i] = new double[]{foes.get(i).getX(), foes.get(i).getZ()};
        int n = 0;
        for (int i : BossMath.geyserOrder(pp, pl, BossMath.GEYSER_MAX)) schedule(Vec3.atBottomCenterOf(pools.get(i)), pools.get(i), n++);
        if (pools.size() < BossMath.GEYSER_MIN_POOLS) {
            for (LivingEntity f : foes) {
                Vec3 floor = floorAt(level, f.position());
                if (floor != null && n < BossMath.GEYSER_MAX) schedule(floor, null, n++);
            }
        }
        tellArena(level, Component.translatable("message.arcanum.mother_geyser"));
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_INSIDE, SoundSource.HOSTILE, 2f, 0.5f);
        return n;
    }

    private void schedule(Vec3 at, @Nullable BlockPos pool, int i) {
        int warn = tickCount + i * BossMath.GEYSER_STEP;
        geysers.add(new Geyser(at, pool, warn, warn + BossMath.GEYSER_WARN));
    }

    /** Для тестов: сколько гейзеров ждут удара. */
    public int geysersPending() {
        return geysers.size();
    }

    private void tickGeysers(ServerLevel level) {
        for (java.util.Iterator<Geyser> it = geysers.iterator(); it.hasNext(); ) {
            Geyser g = it.next();
            if (tickCount == g.warnAt()) {
                Fx.send(level, Fx.Kind.MARK, g.at().add(0, 0.07, 0), Vec3.ZERO, JELLY, (float) BossMath.GEYSER_RADIUS);
                level.playSound(null, BlockPos.containing(g.at()), SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.HOSTILE, 1.2f, 0.6f);
            }
            if (tickCount < g.due()) {
                if (tickCount > g.warnAt() && (g.due() - tickCount) % 4 == 0) {
                    level.sendParticles(ParticleTypes.ITEM_SLIME, g.at().x, g.at().y + 0.1, g.at().z, 4, 0.4, 0.05, 0.4, 0.08);
                    level.sendParticles(ParticleTypes.BUBBLE_POP, g.at().x, g.at().y + 0.15, g.at().z, 3, 0.4, 0.05, 0.4, 0.01);
                }
                continue;
            }
            it.remove();
            erupt(level, g);
        }
    }

    /** Удар гейзера: столб студня, урон и подброс в GEYSER_RADIUS, лужа уходит. */
    private int erupt(ServerLevel level, Geyser g) {
        int hit = 0;
        Vec3 c = g.at();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(BossMath.GEYSER_RADIUS + 1, 3, BossMath.GEYSER_RADIUS + 1), this::foe)) {
            if (Math.hypot(e.getX() - c.x, e.getZ() - c.z) > BossMath.GEYSER_RADIUS + e.getBbWidth() / 2 || e.getY() - c.y > 3 || c.y - e.getY() > 1) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.GEYSER_DAMAGE);
            e.setDeltaMovement(e.getDeltaMovement().x * 0.4, 0.95, e.getDeltaMovement().z * 0.4);
            e.hurtMarked = true;
            hit++;
        }
        if (g.pool() != null && level.getBlockState(g.pool()).is(Reg.CORRUPTED_OOZE.get())) level.removeBlock(g.pool(), false);
        Fx.send(level, Fx.Kind.GEYSER, c, Vec3.ZERO, JELLY, 3.4f);
        level.sendParticles(ParticleTypes.ITEM_SLIME, c.x, c.y + 1.2, c.z, 24, 0.35, 1.0, 0.35, 0.15);
        level.playSound(null, BlockPos.containing(c), SoundEvents.SLIME_BLOCK_BREAK, SoundSource.HOSTILE, 1.6f, 0.5f);
        level.playSound(null, BlockPos.containing(c), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 1.2f, 0.8f);
        return hit;
    }

    // ---------- п. 4.96: прилив и зов колонн ----------

    private int tideStart = -1;
    private Vec3 tideCenter = Vec3.ZERO;
    private final java.util.Set<java.util.UUID> tideHit = new java.util.HashSet<>();

    /** Прилив: от стен к середине сходится вал студня. */
    public void tide(ServerLevel level) {
        tideStart = tickCount;
        tideCenter = Vec3.atBottomCenterOf(home());
        tideHit.clear();
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 3f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_INSIDE, SoundSource.HOSTILE, 3f, 0.5f);
    }

    /** Радиус вала прилива сейчас; −1 — прилива нет. */
    public double tideRadius() {
        return tideStart < 0 ? -1 : BossMath.tideRadius(tickCount - tideStart, leash);
    }

    private void tickTide(ServerLevel level) {
        if (tideStart < 0) return;
        int age = tickCount - tideStart;
        double r = BossMath.tideRadius(age, leash);
        if (r < BossMath.TIDE_END) {
            tideStart = -1;
            Fx.send(level, Fx.Kind.GEYSER, tideCenter, Vec3.ZERO, JELLY, 4f);
            level.playSound(null, BlockPos.containing(tideCenter), SoundEvents.SLIME_BLOCK_FALL, SoundSource.HOSTILE, 2f, 0.4f);
            return;
        }
        if (age % 2 == 0) Fx.send(level, Fx.Kind.TIDE, tideCenter, new Vec3(r, 0, 0), JELLY, 1f);
        if (age % 6 == 0) level.playSound(null, BlockPos.containing(tideCenter), SoundEvents.GENERIC_SWIM, SoundSource.HOSTILE, 1.6f, 0.5f);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(tideCenter, tideCenter).inflate(r + 2, 3, r + 2), this::foe)) {
            if (tideHit.contains(e.getUUID())) continue;
            double d = Math.hypot(e.getX() - tideCenter.x, e.getZ() - tideCenter.z);
            if (!BossMath.ringHits(d, r, e.getY() - tideCenter.y)) continue;
            tideHit.add(e.getUUID());
            e.hurt(damageSources().mobAttack(this), BossMath.TIDE_DAMAGE);
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 60, 2));
            Vec3 in = tideCenter.subtract(e.position()).multiply(1, 0, 1);
            if (in.lengthSqr() > 1e-4) in = in.normalize();
            e.setDeltaMovement(in.x * 0.7, 0.35, in.z * 0.7);
            e.hurtMarked = true;
        }
    }

    /** Откуда бьют колонны: колонны Чертога (если она в нём), иначе — шесть точек на краю арены, над полом. */
    public List<Vec3> columnTops() {
        BlockPos h = home();
        List<Vec3> out = new ArrayList<>();
        if (heart != null && !echo) {
            BlockPos center = h.below();
            for (BlockPos c : arcanum.underside.MotherChamber.columns(center)) {
                Vec3 in = Vec3.atBottomCenterOf(center).subtract(Vec3.atBottomCenterOf(c)).multiply(1, 0, 1).normalize();
                out.add(Vec3.atBottomCenterOf(c).add(in.scale(1.6)).add(0, BossMath.COLUMN_HEIGHT, 0));
            }
            if (!out.isEmpty()) return out;
        }
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 6 + i * Math.PI / 3;
            out.add(Vec3.atBottomCenterOf(h).add(Math.cos(a) * leash, BossMath.COLUMN_HEIGHT, Math.sin(a) * leash));
        }
        return out;
    }

    /** Колонны набухают светом — через 8 тиков ударят. */
    public void columnsGlow(ServerLevel level) {
        for (Vec3 top : columnTops()) {
            Fx.send(level, Fx.Kind.SPLASH, top, Vec3.ZERO, JELLY, 1.6f);
            level.sendParticles(ParticleTypes.ITEM_SLIME, top.x, top.y, top.z, 8, 0.4, 0.4, 0.4, 0.05);
        }
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.HOSTILE, 2f, 0.5f);
        tellArena(level, Component.translatable("message.arcanum.mother_columns"));
    }

    /** Зов колонн: каждая из ближних к игрокам колонн бросает сгусток по дуге в своего игрока. Сколько брошено. */
    public List<SlimeGlob> columns(ServerLevel level, @Nullable LivingEntity target) {
        List<LivingEntity> foes = new ArrayList<>(level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 4, 6, leash + 4), this::foe));
        if (foes.isEmpty() && target != null) foes.add(target);
        List<SlimeGlob> out = new ArrayList<>();
        if (foes.isEmpty()) return out;
        List<Vec3> tops = new ArrayList<>(columnTops());
        // каждая колонна целит в ближнего к ней игрока; первыми бьют ближние колонны
        tops.sort(java.util.Comparator.comparingDouble(t -> foes.stream().mapToDouble(f -> f.distanceToSqr(t)).min().orElse(1e9)));
        for (Vec3 top : tops) {
            if (out.size() >= BossMath.COLUMN_SHOTS) break;
            LivingEntity f = foes.stream().min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(top))).orElseThrow();
            Vec3 aim = f.position().add(f.getDeltaMovement().multiply(BossMath.COLUMN_FLIGHT * 0.5, 0, BossMath.COLUMN_FLIGHT * 0.5));
            SlimeGlob g = new SlimeGlob(level, this, BossMath.COLUMN_DAMAGE, false);
            g.setPos(top.x, top.y, top.z);
            double[] v = BossMath.lob(top.x, top.y, top.z, aim.x, aim.y + 0.3, aim.z, BossMath.COLUMN_FLIGHT, 0.04, 0.99);
            g.setDeltaMovement(v[0], v[1], v[2]);
            level.addFreshEntity(g);
            out.add(g);
            Fx.send(level, Fx.Kind.SPLASH, top, Vec3.ZERO, JELLY, 1.2f);
        }
        level.playSound(null, blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.HOSTILE, 2f, 0.4f);
        return out;
    }

    // ---------- объятие ----------

    /** Поглотить игрока: он внутри неё (едет на ней), не может выйти сам. */
    public boolean grab(ServerLevel level, Player p) {
        if (held != null || !p.isAlive() || p.isPassenger()) return false;
        if (!p.startRiding(this, true)) return false;
        held = p.getUUID();
        heldTicks = 0;
        heldDamage = 0;
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_FALL, SoundSource.HOSTILE, 1.5f, 0.5f);
        p.displayClientMessage(Component.translatable("message.arcanum.mother_embrace"), true);
        return true;
    }

    @Nullable
    public Player held() {
        return held == null ? null : level().getPlayerByUUID(held);
    }

    private void tickHold(ServerLevel level) {
        if (held == null) return;
        Player p = held();
        if (p == null || !p.isAlive() || p.getVehicle() != this) {
            held = null;
            return;
        }
        heldTicks++;
        if (heldTicks % 2 == 0) { // кокон: огоньки вьются спиралью вокруг пойманного
            for (int k = 0; k < 3; k++) {
                double a = heldTicks * 0.45 + k * Math.PI * 2 / 3, y = (heldTicks * 0.09 + k * 0.6) % 1.9;
                level.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (190 << 24) | (k == 0 ? PINK : JELLY)),
                        p.getX() + Math.cos(a) * 0.75, p.getY() + 0.1 + y, p.getZ() + Math.sin(a) * 0.75, 1, 0, 0, 0, 0);
            }
        }
        if (heldTicks % BossMath.EMBRACE_HURT_INTERVAL == 0) {
            p.hurt(damageSources().mobAttack(this), BossMath.EMBRACE_DAMAGE);
            level.sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY() + 1, p.getZ(), 8, 0.3, 0.4, 0.3, 0.05);
        }
        if (BossMath.embraceBroken(heldTicks, heldDamage)) release(level);
    }

    /** Отпустить пойманного: выплёвывает его прочь от себя. */
    public void release(ServerLevel level) {
        Player p = held();
        held = null;
        if (p == null) return;
        releasing = true;
        p.stopRiding();
        releasing = false;
        Vec3 out = p.position().subtract(position()).multiply(1, 0, 1);
        if (out.lengthSqr() < 1e-3) out = Vec3.directionFromRotation(0, getYRot());
        out = out.normalize().scale(1.1);
        p.setPos(getX() + out.x, getY() + 0.3, getZ() + out.z);
        p.setDeltaMovement(out.x, 0.55, out.z);
        p.hurtMarked = true;
        level.sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY() + 1, p.getZ(), 30, 0.5, 0.6, 0.5, 0.15);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.HOSTILE, 1.6f, 0.4f);
    }

    /** Пойманный — у неё в груди. */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity entity, EntityDimensions dimensions, float partialTick) {
        return new Vec3(0, 1.05, 0);
    }

    /** Пойманный может бить её изнутри. */
    @Override
    public boolean canRiderInteract() {
        return true;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && passenger instanceof Player;
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return null;
    }

    /** Сам не выберешься (Shift не помогает): только когда она отпустит. */
    @SubscribeEvent
    static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && event.getEntityBeingMounted() instanceof MotherOfSlime m && !m.releasing && m.isAlive()
                && m.held != null && m.held.equals(event.getEntityMounting().getUUID())) {
            event.setCanceled(true);
        }
    }

    // ---------- выводок ----------

    /** Родить детей — Ползучих слизней у подола. */
    public List<CreepingSlime> birth(ServerLevel level, int n) {
        List<CreepingSlime> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CreepingSlime c = Reg.CREEPING_SLIME.get().create(level);
            if (c == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            c.setSize(random.nextFloat() < 0.35f ? 2 : 1, true);
            Vec3 at = Footing.near(level, c, position(), position().add(Math.cos(a) * 1.4, 0, Math.sin(a) * 1.4)); // п. 4.120: не в стену
            c.moveTo(at.x, at.y + 0.3, at.z, random.nextFloat() * 360f, 0f);
            c.getPersistentData().putUUID(BROOD_TAG, getUUID());
            c.setDeltaMovement(Math.cos(a) * 0.35, 0.35, Math.sin(a) * 0.35);
            level.addFreshEntity(c);
            out.add(c);
        }
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 40, 0.8, 0.5, 0.8, 0.12);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.6f);
        tellArena(level, Component.translatable("message.arcanum.mother_brood"));
        return out;
    }

    public List<CreepingSlime> brood(ServerLevel level) {
        return level.getEntitiesOfClass(CreepingSlime.class, new AABB(home()).inflate(32),
                c -> c.isAlive() && c.getPersistentData().hasUUID(BROOD_TAG) && c.getPersistentData().getUUID(BROOD_TAG).equals(getUUID()));
    }

    /** Раз в полсекунды: добравшийся ребёнок вливается в неё и лечит; раз в 2 секунды она зовёт детей к себе. */
    private void tickBrood(ServerLevel level) {
        for (CreepingSlime c : brood(level)) {
            if (c.tickCount > 60 && c.distanceTo(this) < 1.9) {
                c.discard();
                heal(BossMath.BROOD_HEAL);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 2.4, getZ(), 2, 0.3, 0.2, 0.3, 0);
                level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1.2, getZ(), 16, 0.4, 0.5, 0.4, 0.05);
                level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 1.5f, 0.6f);
                continue;
            }
            if (tickCount % 40 == 0 && c.tickCount > 60 && c.onGround()) { // зов: прыжок к матери
                Vec3 to = position().subtract(c.position()).multiply(1, 0, 1);
                if (to.lengthSqr() > 1e-3) c.setDeltaMovement(to.normalize().scale(0.42).add(0, 0.42, 0));
                c.hurtMarked = true;
            }
        }
    }

    // ---------- растворение ----------

    private void tickMelt(ServerLevel level) {
        if (!melted()) return;
        LivingEntity target = getTarget();
        Vec3 goal = target != null ? target.position() : Vec3.atBottomCenterOf(home());
        Vec3 to = goal.subtract(position()).multiply(1, 0, 1);
        meltTicks--;
        if (to.length() > 0.8 && meltTicks > 0) {
            Vec3 step = to.normalize().scale(Math.min(0.42, to.length()));
            setPos(getX() + step.x, getY(), getZ() + step.z);
            setDeltaMovement(Vec3.ZERO);
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.1, getZ(), 5, 0.6, 0.02, 0.6, 0.02);
            level.sendParticles(Reg.CORRUPTION_PARTICLE.get(), getX(), getY() + 0.1, getZ(), 2, 0.5, 0.02, 0.5, 0.01);
            if (tickCount % 6 == 0) layOoze(level, blockPosition());
            return;
        }
        erupt(level);
    }

    /** Вынырнуть из пола: 9 урона и подброс в 3 блоках, кольцо слизи, волна. */
    public void erupt(ServerLevel level) {
        entityData.set(MELTED, false);
        meltTicks = 0;
        BossAnims.play(this, "rise");
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.ERUPT_RADIUS, 1.5, BossMath.ERUPT_RADIUS), this::foe)) {
            if (e.distanceTo(this) > BossMath.ERUPT_RADIUS + 0.5) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.ERUPT_DAMAGE);
            Vec3 out = e.position().subtract(position()).multiply(1, 0, 1);
            out = out.lengthSqr() < 1e-3 ? Vec3.ZERO : out.normalize().scale(0.5);
            e.setDeltaMovement(e.getDeltaMovement().add(out.x, 0.75, out.z));
            e.hurtMarked = true;
        }
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            layOoze(level, BlockPos.containing(getX() + Math.cos(a) * 2.2, getY() + 0.2, getZ() + Math.sin(a) * 2.2));
        }
        Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, JELLY, 4f);
        for (double r : new double[]{1.6, 2.6, BossMath.ERUPT_RADIUS}) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(r, 0, 0), PINK, 1.2f);
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 60, 1.2, 0.8, 1.2, 0.2);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_BLOCK_FALL, SoundSource.HOSTILE, 2f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 1.5f, 0.6f);
    }

    // ---------- слизистый дождь ----------

    private void tickRain(ServerLevel level) {
        if (rainLeft > 0) {
            rainLeft--;
            if (rainLeft % BossMath.RAIN_INTERVAL == 0) {
                List<Player> players = level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(leash + 2, 6, leash + 2), this::foe);
                Vec3 spot;
                if (!players.isEmpty() && random.nextFloat() < 0.75f) {
                    Player p = players.get(random.nextInt(players.size()));
                    spot = p.position().add((random.nextDouble() - 0.5) * 4, 0, (random.nextDouble() - 0.5) * 4);
                } else {
                    double a = random.nextDouble() * Math.PI * 2, r = random.nextDouble() * leash;
                    spot = Vec3.atBottomCenterOf(home()).add(Math.cos(a) * r, 0, Math.sin(a) * r);
                }
                Fx.send(level, Fx.Kind.MARK, spot.add(0, 0.08, 0), Vec3.ZERO, PINK, 1.1f);
                rainDrops.add(new long[]{Double.doubleToLongBits(spot.x), Double.doubleToLongBits(spot.y), Double.doubleToLongBits(spot.z), tickCount + 16});
            }
        }
        for (int i = rainDrops.size() - 1; i >= 0; i--) {
            long[] d = rainDrops.get(i);
            if (tickCount < d[3]) continue;
            rainDrops.remove(i);
            double x = Double.longBitsToDouble(d[0]), y = Double.longBitsToDouble(d[1]), z = Double.longBitsToDouble(d[2]);
            level.addFreshEntity(SlimeGlob.falling(level, this, x, y + 7, z, BossMath.RAIN_DAMAGE));
        }
    }

    // ---------- чертог пуст ----------

    /** Полминуты никого у чертога — Матерь уходит в колыбель, Сердце Выводка ложится у колыбели. */
    private void tickIdle(ServerLevel level) {
        if (echo || heart == null || tickCount % 20 != 0) return;
        boolean anyone = !level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(32), p -> !p.isSpectator()).isEmpty();
        idle = anyone ? 0 : idle + 20;
        if (idle < BossMath.CHAMBER_IDLE_RESET) return;
        for (CreepingSlime c : brood(level)) c.discard();
        for (SlimeBubble b : bubbles(level)) b.discard();
        for (SlimeTendril t : tendrils(level)) t.discard();
        net.minecraft.world.entity.item.ItemEntity back = new net.minecraft.world.entity.item.ItemEntity(level, heart.getX() + 0.5,
                heart.getY() + 1.2, heart.getZ() + 0.5, new ItemStack(Reg.BROOD_HEART.get()));
        level.addFreshEntity(back);
        discard();
    }

    // ---------- урон и смерть ----------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (melted() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        float before = getHealth();
        boolean hurt = super.hurt(source, amount);
        if (hurt && held != null) heldDamage += Math.max(0, before - getHealth());
        return hurt;
    }

    /** Кадры появления (п. 4.118): лужа закипает, из неё встаёт столб, из столба — она; руки раскрываются — всплеск. */
    @Override
    protected void arising(ServerLevel level, int t) {
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("mother_of_slime")));
        if (t == 0) level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.mother_of_slime.arise"), SoundSource.HOSTILE, 2f, 1f);
        if (t < 24 && t % 3 == 0) {
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.2, getZ(), 8, 1.0, 0.1, 1.0, 0.1);
            Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(2.8 - t * 0.09, 0, 0), JELLY, 1f); // студень стягивается к середине
        }
        if (t == 10) Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, JELLY, 3f);
        if (t == 24) Fx.send(level, Fx.Kind.SPLASH, position().add(0, 1.6, 0), Vec3.ZERO, JELLY, 1.8f);
        if (t > 24 && t % 3 == 0) BossStage.motes(level, position().add(0, 1.8, 0), t % 2 == 0 ? PINK : JELLY, 4, 0.8, 0.03);
        if (t == 42) {
            Fx.send(level, Fx.Kind.SPLASH, position().add(0, 2.4, 0), Vec3.ZERO, PINK, 2.2f);
            for (double r : new double[]{1.8, 3.0, 4.2}) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(r, 0, 0), PINK, 1.2f);
            level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.mother_of_slime.call"), SoundSource.HOSTILE, 1.6f, 1f);
        }
    }

    /** Кадры гибели: вскрик, сердце гаснет огоньками, подол расползается кругами — и она стекает в лужу. */
    @Override
    protected void dying(ServerLevel level, int t) {
        int fall = BossStage.at(2.35);
        Vec3 chest = position().add(0, getBbHeight() * 0.62, 0);
        if (t == 1) Fx.send(level, Fx.Kind.SPLASH, chest, Vec3.ZERO, PINK, 1.6f);
        if (t < fall && t % 3 == 0) {
            BossStage.motes(level, chest, PINK, 3, 0.3, 0.05);
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1.4, getZ(), 5, 0.6, 0.9, 0.6, 0.05);
        }
        if (t == BossStage.at(1.2)) {
            Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(1.8, 0, 0), JELLY, 1f);
            level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.4f);
        }
        if (t == BossStage.at(1.7)) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(2.6, 0, 0), JELLY, 1f);
        if (t == BossStage.at(2.05)) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(3.4, 0, 0), PINK, 1f);
        if (t == fall) {
            BossStage.finale(level, this, 0xB0FF80, 1.4f);
            Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, JELLY, 4f);
            Fx.send(level, Fx.Kind.SPLASH, position().add(0, 0.8, 0), Vec3.ZERO, PINK, 2.4f);
        }
        if (t > fall && t % 2 == 0) BossStage.motes(level, position().add(0, 0.3, 0), t % 4 == 0 ? PINK : JELLY, 4, 1.2, 0.04);
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        if (level() instanceof ServerLevel level) {
            release(level);
            for (CreepingSlime c : brood(level)) c.discard();
            for (SlimeBubble b : bubbles(level)) b.pop(level, false);
            for (SlimeTendril t : tendrils(level)) t.discard();
            geysers.clear();
        }
        super.die(source);
        if (!wasAlive || echo || !(level() instanceof ServerLevel level)) return;
        ItemStack jar = new ItemStack(Reg.ESSENCE_JAR_ITEM.get());
        jar.set(Reg.JAR_DATA.get(), new JarData(Optional.of(CORRUPTIO), BossMath.MOTHER_REWARD_ESSENCE, Optional.empty()));
        spawnAtLocation(jar);
        spawnAtLocation(new ItemStack(Reg.CORRUPTION_CORE.get()));
        spawnAtLocation(new ItemStack(Reg.JELLY_WHIP.get())); // п. 4.112: трофей
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(48))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            arcanum.research.ResearchLogic.grant(sp, RESEARCH);
            arcanum.core.Milestones.award(sp, "mother_of_slime");
            sp.displayClientMessage(Component.translatable("message.arcanum.mother_defeated"), false);
            arcanum.warp.Warp.bossReward(sp, arcanum.warp.logic.WarpMath.BOSS_PERMANENT_TIER4, arcanum.warp.logic.WarpMath.BOSS_FORBIDDEN_TIER4);
        }
    }

    @Override
    protected boolean shouldDropLoot() {
        return !echo;
    }

    // ---------- эхо ----------

    @Override
    public boolean echo() {
        return echo;
    }

    @Override
    public void setEcho(boolean echo) {
        this.echo = echo;
        if (echo) {
            Component name = Component.translatable("entity.arcanum.echo", Component.translatable("entity.arcanum.mother_of_slime"));
            setCustomName(name);
            bar.setName(name);
        }
    }

    // ---------- сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Echo", echo);
        tag.putInt("Phase", lastPhase);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.getBoolean("Echo")) setEcho(true);
        lastPhase = tag.getInt("Phase");
    }

    /** Для тестов: сколько урона уже нанесли, пока она держит пойманного. */
    public float heldDamage() {
        return heldDamage;
    }

    // голос (п. 4.101): дева из студня — напев сквозь пузыри, вскрик, тающий плач
    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.sfx("entity.mother_of_slime.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.mother_of_slime.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.mother_of_slime.death");
    }
}
