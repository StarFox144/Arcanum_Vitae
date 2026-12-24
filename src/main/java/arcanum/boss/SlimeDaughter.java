package arcanum.boss;

import arcanum.ArcanumMod;
import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Дочь Матери (п. 4.82) — мини-босс арены лабиринта: дева из студня поменьше Матери, 160 здоровья (+50 % за каждого
 * лишнего игрока). Все бьют хлыстом; у каждой своя сила и своя часть Сердца Выводка в добыче:
 * <ul>
 *   <li><b>Едкая</b> — мечет едкие сгустки (Отравление), роняет Едкую каплю;</li>
 *   <li><b>Тинная</b> — тянет всех в 9 блоках к себе и вязнет их (Замедление II), роняет Тинный узел;</li>
 *   <li><b>Плодовитая</b> — рожает Ползучих слизней (до 4) и вбирает вернувшихся (+10 здоровья), роняет Зародыш выводка.</li>
 * </ul>
 * Какая дочь у лабиринта — решает его начало ({@link BossMath#daughterVariant}). Боится огня и Света, как мать.
 * <p>
 * П. 4.95: у всех — прыжок к цели с кольцом брызг по полу; у Едкой ещё друзы (полосы кислотных кристаллов веером) и
 * кислотный дождь над врагами, у Тинной — трясина под ногами и камышовая волна кругом, у Плодовитой — кладка
 * яиц-пузырей и вихрь пыльцы. Ход выбирается случайно из доступных ({@link BossMath#daughterMoves}), не повторяя прошлый.
 */
public class SlimeDaughter extends SlimeMaiden {
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/slime_daughters");
    private static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(SlimeDaughter.class, EntityDataSerializers.INT);

    /** Три дочери: окрас (для частиц) и что роняет. */
    public enum Kind {
        CAUSTIC(0xC8E040), MIRE(0x8A7A40), BROOD(0xE070B0);

        public final int color;

        Kind(int color) {
            this.color = color;
        }

        public Item piece() {
            return switch (this) {
                case CAUSTIC -> Reg.CAUSTIC_DROP.get();
                case MIRE -> Reg.MIRE_KNOT.get();
                case BROOD -> Reg.BROOD_SEED.get();
            };
        }
    }

    // ---------- п. 4.95: прыжок, полосы кристаллов, зоны (кислота, трясина), кольца (брызги, камыш) ----------
    private Action last = Action.NONE;
    private int specialAt;
    @Nullable
    private Vec3 leapFrom, leapTo;
    private double leapArc = BossMath.DAUGHTER_LEAP_ARC;

    /** Полоса кристаллов: откуда, куда смотрит, когда легла, сколько выросло, где упёрлась. */
    private static final class Lane {
        final Vec3 start;
        final double yaw;
        final int born;
        int grown, stop = BossMath.CRYSTAL_LENGTH;
        final Set<UUID> hit = new HashSet<>();

        Lane(Vec3 start, double yaw, int born) {
            this.start = start;
            this.yaw = yaw;
            this.born = born;
        }
    }

    /** Зона на полу: кислотный дождь или трясина. */
    private record Zone(Vec3 at, boolean acid, int born) {
    }

    /** Кольцо по полу: брызги прыжка или камышовая волна. */
    private static final class Ring {
        final Vec3 at;
        final int born;
        final double max;
        final float damage;
        final boolean reeds;
        final Set<UUID> hit = new HashSet<>();

        Ring(Vec3 at, int born, double max, float damage, boolean reeds) {
            this.at = at;
            this.born = born;
            this.max = max;
            this.damage = damage;
            this.reeds = reeds;
        }
    }

    private final List<Lane> lanes = new ArrayList<>();
    private final List<Zone> zones = new ArrayList<>();
    private final List<Ring> rings = new ArrayList<>();

    public SlimeDaughter(EntityType<? extends SlimeDaughter> type, Level level) {
        super(type, level, BossEvent.BossBarColor.GREEN);
        leash = BossMath.ARENA_LEASH;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BossMath.DAUGHTER_HEALTH)
                .add(Attributes.ATTACK_DAMAGE, BossMath.DAUGHTER_LASH_DAMAGE)
                .add(Attributes.MOVEMENT_SPEED, 0.26)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
                .add(Attributes.FOLLOW_RANGE, 32)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(KIND, 0);
    }

    public Kind kind() {
        return Kind.values()[Math.floorMod(entityData.get(KIND), Kind.values().length)];
    }

    public void setKind(Kind kind) {
        entityData.set(KIND, kind.ordinal());
    }

    /** Имя — «Едкая дочь Матери» и т. п. */
    @Override
    protected net.minecraft.network.chat.Component getTypeName() {
        return Component.translatable("entity.arcanum.slime_daughter." + kind().name().toLowerCase());
    }

    /** Светлячки и капли — по виду (п. 4.84): едкие капли слизи, комья ила, лепестки. */
    @Override
    protected int fxColor() {
        return kind().color;
    }

    @Override
    protected net.minecraft.core.particles.ParticleOptions drip() {
        return switch (kind()) {
            case CAUSTIC -> ParticleTypes.ITEM_SLIME;
            case MIRE -> new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.MUD));
            case BROOD -> new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                    new ItemStack(net.minecraft.world.item.Items.PINK_PETALS));
        };
    }

    /** У каждой дочери своя модель (п. 4.83); ключи анимаций у всех трёх общие ({@link BossAnims#animName}). */
    @Override
    protected String modelName() {
        return "slime_daughter_" + kind().name().toLowerCase();
    }

    @Override
    protected float baseHealth() {
        return BossMath.DAUGHTER_HEALTH;
    }

    @Override
    protected float lashDamage() {
        return BossMath.DAUGHTER_LASH_DAMAGE;
    }

    @Override
    protected int lashHit() {
        return 9;
    }

    @Override
    protected int globs() {
        return 2;
    }

    @Override
    protected boolean globAcid() {
        return true;
    }

    @Override
    protected int cooldown(Action a) {
        return switch (a) {
            case SPIT -> 60;
            case BIRTH -> 160;
            case LEAP -> 180;
            case CRYSTALS -> 140;
            case ACID -> 200;
            case BOG -> 160;
            case REEDS -> 150;
            case EGGS -> 280;
            case POLLEN -> 180;
            default -> super.cooldown(a);
        };
    }

    @Override
    protected int length(Action a) {
        return switch (a) {
            case LEAP -> 36;
            case CRYSTALS, REEDS, EGGS -> 26;
            case ACID, BOG, POLLEN -> 28;
            default -> super.length(a);
        };
    }

    /** Анимации (п. 4.95): прыжок, удар в пол (друзы, камыш, кладка), призыв (дождь, трясина), вихрь (пыльца). */
    @Override
    protected String animOf(Action a) {
        return switch (a) {
            case SPIT, PULL, BIRTH -> "cast";
            case LEAP -> "leap";
            case CRYSTALS, REEDS, EGGS -> "slam";
            case ACID, BOG -> "rain";
            case POLLEN -> "twirl";
            default -> super.animOf(a);
        };
    }

    /**
     * Вблизи — хлыст; иначе раз в 50 тиков (не чаще) — случайный из доступных ходов ({@link BossMath#daughterMoves}),
     * не повторяя прошлый, если есть другой.
     */
    @Override
    protected Action chooseAction(ServerLevel level, LivingEntity target, double d) {
        if (d < 4.2 && ready(Action.LASH)) return Action.LASH;
        if (tickCount < specialAt) return Action.NONE;
        List<Action> ok = new ArrayList<>();
        int brood = kind() == Kind.BROOD ? brood(level).size() : 0;
        for (BossMath.DaughterMove m : BossMath.daughterMoves(kind().ordinal(), d, brood)) {
            Action a = Action.valueOf(m.name());
            if (ready(a)) ok.add(a);
        }
        if (ok.size() > 1) ok.remove(last);
        if (ok.isEmpty()) return Action.NONE;
        Action a = ok.get(random.nextInt(ok.size()));
        last = a;
        specialAt = tickCount + 50;
        return a;
    }

    @Override
    protected void perform(ServerLevel level, @Nullable LivingEntity target, Action a, int t) {
        super.perform(level, target, a, t);
        if (a == Action.PULL && t == 9) pull(level);
        if (a == Action.BIRTH && t == 14) birth(level, 2);
        switch (a) {
            case LEAP -> {
                if (t == 1) aimLeap(level, target);
                if (leapTo != null && t < 28 && t % 4 == 1) Fx.send(level, Fx.Kind.AIM, leapTo.add(0, 0.02, 0), Vec3.ZERO, kind().color,
                        (float) BossMath.DAUGHTER_LEAP_RADIUS);
                if (t == 12) leapFrom = position();
                if (t >= 12 && t <= 28 && leapFrom != null && leapTo != null) fly(level, (t - 12) / (double) BossMath.DAUGHTER_LEAP_FLIGHT);
                if (t == 28) land(level);
            }
            case CRYSTALS -> {
                if (t == 10) crystals(level, target);
            }
            case REEDS -> {
                if (t == 10) reeds(level);
            }
            case EGGS -> {
                if (t == 12) eggs(level, target);
            }
            case ACID -> {
                if (t == 8) zones(level, true);
            }
            case BOG -> {
                if (t == 8) zones(level, false);
            }
            case POLLEN -> {
                if (t >= 2 && t < 14) pollenGather(level, t);
                if (t == 14) pollen(level);
            }
            default -> {
            }
        }
    }

    // ---------- прыжок ----------

    /** Куда прыгнуть: к цели (или вперёд), не дальше LAIR_RADIUS от Сердца; метка на полу. */
    public Vec3 aimLeap(ServerLevel level, @Nullable LivingEntity target) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        Vec3 to = target != null ? target.position() : position().add(getLookAngle().multiply(1, 0, 1).scale(6));
        double[] xz = BossMath.clampTo(to.x, to.z, c.x, c.z, BossMath.LAIR_RADIUS);
        // п. 4.120: на пол или поверх груды слизи, а дуга — ниже потолка; раньше садилась внутрь груд у стен
        leapArc = 1;
        leapTo = Footing.near(level, this, position(), new Vec3(xz[0], getY(), xz[1]), at -> {
            for (double h = BossMath.DAUGHTER_LEAP_ARC; h >= 1; h -= 0.5) {
                if (!Footing.clear(level, this, position(), at, h)) continue;
                leapArc = h;
                return true;
            }
            return false;
        });
        level.playSound(null, blockPosition(), SoundEvents.SLIME_JUMP, SoundSource.HOSTILE, 1.6f, 0.5f);
        return leapTo;
    }

    /** В полёте: по дуге от места прыжка к метке. */
    private void fly(ServerLevel level, double f) {
        setNoGravity(f < 1);
        Vec3 p = leapFrom.lerp(leapTo, f).add(0, BossMath.arc(f, leapArc), 0);
        setPos(p.x, p.y, p.z);
        setDeltaMovement(Vec3.ZERO);
        if (f > 0 && random.nextInt(2) == 0) level.sendParticles(drip(), getX(), getY() + 0.4, getZ(), 2, 0.3, 0.2, 0.3, 0);
    }

    /** Шлепок: урон и отброс вокруг, брызги, кольцо по полу. */
    public int land(ServerLevel level) {
        setNoGravity(false);
        Vec3 at = leapTo != null ? leapTo : position();
        setPos(at.x, at.y, at.z);
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(BossMath.DAUGHTER_LEAP_RADIUS + 1, 3, BossMath.DAUGHTER_LEAP_RADIUS + 1), this::foe)) {
            Vec3 d = e.position().subtract(at);
            if (d.horizontalDistance() > BossMath.DAUGHTER_LEAP_RADIUS + e.getBbWidth() / 2 || Math.abs(d.y) > 2.5) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.DAUGHTER_LEAP_DAMAGE);
            Vec3 push = d.horizontalDistanceSqr() > 1e-4 ? d.multiply(1, 0, 1).normalize() : new Vec3(1, 0, 0);
            e.setDeltaMovement(push.x * 0.8, 0.45, push.z * 0.8);
            e.hurtMarked = true;
            n++;
        }
        rings.add(new Ring(at, tickCount, BossMath.SPLASH_RING_MAX, BossMath.SPLASH_RING_DAMAGE, false));
        Fx.send(level, Fx.Kind.SPLASH, at.add(0, 0.3, 0), Vec3.ZERO, kind().color, 2.2f);
        level.sendParticles(drip(), at.x, at.y + 0.3, at.z, 40, 1.4, 0.3, 1.4, 0.2);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 2f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 1.4f, 0.6f);
        layOoze(level, blockPosition());
        leapFrom = null;
        leapTo = null;
        return n;
    }

    // ---------- Едкая: друзы и кислотный дождь ----------

    /** Три полосы веером к цели (без цели — куда смотрит); через CRYSTAL_WARN тиков из них растут кислотные кристаллы. */
    public int crystals(ServerLevel level, @Nullable LivingEntity target) {
        double base = target == null ? getYRot() : Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG - 90;
        for (double off : new double[]{-BossMath.CRYSTAL_FAN, 0, BossMath.CRYSTAL_FAN}) lanes.add(new Lane(position(), base + off, tickCount));
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 2f, 0.6f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.HOSTILE, 1.4f, 0.5f);
        return lanes.size();
    }

    private void tickLanes(ServerLevel level) {
        lanes.removeIf(l -> tickCount - l.born > BossMath.CRYSTAL_WARN + BossMath.CRYSTAL_LENGTH + 4);
        for (Lane l : lanes) {
            int age = tickCount - l.born;
            Vec3 dir = new Vec3(-Math.sin(Math.toRadians(l.yaw)), 0, Math.cos(Math.toRadians(l.yaw)));
            if (age == 0) { // где упрётся: колонна, стена или край пола
                for (int k = 1; k <= BossMath.CRYSTAL_LENGTH; k++) {
                    BlockPos p = BlockPos.containing(l.start.add(dir.scale(k)).add(0, 0.5, 0));
                    var shape = level.getBlockState(p).getCollisionShape(level, p); // ковры, лепестки, свечи — не преграда
                    if (!shape.isEmpty() && shape.max(net.minecraft.core.Direction.Axis.Y) > 0.5 || level.getBlockState(p.below()).isAir()) {
                        l.stop = k - 1;
                        break;
                    }
                }
            }
            if (age < BossMath.CRYSTAL_WARN) {
                if (age % 4 == 0 && l.stop > 0) Fx.send(level, Fx.Kind.FISSURE, l.start.add(0, 0.02, 0), dir.scale(l.stop), Kind.CAUSTIC.color, 1f);
                continue;
            }
            int k = age - BossMath.CRYSTAL_WARN + 1;
            if (k > l.stop) continue;
            l.grown = k;
            Vec3 p = l.start.add(dir.scale(k));
            arcanum.staff.ElementSigils.raiseSpike(level, p.x, l.start.y, p.z, 0.9f + random.nextFloat() * 0.35f + k * 0.03f,
                    net.minecraft.world.level.block.Blocks.LIME_STAINED_GLASS.defaultBlockState(),
                    net.minecraft.world.level.block.Blocks.SLIME_BLOCK.defaultBlockState(), 18); // бледный фонарь на кончике читался свечкой
            if (k % 2 == 0) level.playSound(null, BlockPos.containing(p), SoundEvents.AMETHYST_CLUSTER_PLACE, SoundSource.HOSTILE, 1.2f, 0.7f + k * 0.05f);
            level.sendParticles(ParticleTypes.ITEM_SLIME, p.x, l.start.y + 0.4, p.z, 4, 0.3, 0.2, 0.3, 0.08);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(p, p).inflate(1.2, 2.5, 1.2), this::foe)) {
                if (l.hit.contains(e.getUUID()) || Math.abs(e.getY() - l.start.y) > 2) continue;
                if (!BossMath.onFissure(e.getX() - l.start.x, e.getZ() - l.start.z, l.yaw, k)) continue;
                l.hit.add(e.getUUID());
                e.hurt(damageSources().mobAttack(this), BossMath.CRYSTAL_DAMAGE);
                e.addEffect(Fx.hex(MobEffects.POISON, 60, 0));
                e.setDeltaMovement(e.getDeltaMovement().add(0, 0.5, 0));
                e.hurtMarked = true;
            }
        }
    }

    /** Зоны: кислотный дождь (acid) или трясина — под каждым врагом в 16 блоках, в пределах арены. */
    public int zones(ServerLevel level, boolean acid) {
        Vec3 c = Vec3.atBottomCenterOf(home());
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(16, 6, 16), this::foe)) {
            if (e instanceof net.minecraft.world.entity.monster.Slime) continue;
            double[] xz = BossMath.clampTo(e.getX(), e.getZ(), c.x, c.z, BossMath.LAIR_RADIUS + 0.5);
            zones.add(new Zone(new Vec3(xz[0], getY(), xz[1]), acid, tickCount));
            if (++n >= 4) break;
        }
        level.playSound(null, blockPosition(), acid ? SoundEvents.POINTED_DRIPSTONE_DRIP_WATER : SoundEvents.MUD_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
        return n;
    }

    private void tickZones(ServerLevel level) {
        zones.removeIf(z -> tickCount - z.born() > (z.acid() ? BossMath.ACID_WARN + BossMath.ACID_TICKS : BossMath.BOG_WARN));
        for (Zone z : zones) {
            int age = tickCount - z.born();
            Vec3 at = z.at();
            if (z.acid()) {
                if (age < BossMath.ACID_WARN) {
                    if (age % 4 == 0) Fx.send(level, Fx.Kind.AIM, at.add(0, 0.02, 0), Vec3.ZERO, Kind.CAUSTIC.color, (float) BossMath.ACID_RADIUS);
                    continue;
                }
                // капли сверху: светящиеся едкие и слизь, на полу — брызги
                for (int i = 0; i < 6; i++) {
                    double a = random.nextDouble() * Math.PI * 2, r = Math.sqrt(random.nextDouble()) * BossMath.ACID_RADIUS;
                    double x = at.x + Math.cos(a) * r, z2 = at.z + Math.sin(a) * r;
                    level.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (220 << 24) | Kind.CAUSTIC.color),
                            x, at.y + 4.5 + random.nextDouble(), z2, 0, 0, -1, 0, 0.45);
                    if (i < 2) level.sendParticles(ParticleTypes.ITEM_SLIME, x, at.y + 3.5, z2, 1, 0, 0, 0, 0);
                    if (i == 0) level.sendParticles(ParticleTypes.FALLING_DRIPSTONE_WATER, x, at.y + 4, z2, 1, 0, 0, 0, 0);
                }
                if (age % 3 == 0) level.sendParticles(ParticleTypes.ITEM_SLIME, at.x, at.y + 0.1, at.z, 4, BossMath.ACID_RADIUS / 2, 0.05, BossMath.ACID_RADIUS / 2, 0.05);
                if (age % 10 == 0) {
                    level.playSound(null, BlockPos.containing(at), SoundEvents.LAVA_EXTINGUISH, SoundSource.HOSTILE, 0.5f, 1.18f);
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(BossMath.ACID_RADIUS + 0.5, 4, BossMath.ACID_RADIUS + 0.5), this::foe)) {
                        if (e.position().subtract(at).horizontalDistance() > BossMath.ACID_RADIUS + e.getBbWidth() / 2) continue;
                        e.hurt(damageSources().magic(), BossMath.ACID_DAMAGE);
                        e.addEffect(Fx.hex(MobEffects.POISON, 40, 0));
                    }
                }
            } else {
                if (age < BossMath.BOG_WARN) { // ил бурлит
                    if (age % 4 == 0) Fx.send(level, Fx.Kind.AIM, at.add(0, 0.02, 0), Vec3.ZERO, Kind.MIRE.color, (float) BossMath.BOG_RADIUS);
                    level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.MUD.defaultBlockState()),
                            at.x, at.y + 0.1, at.z, 3, BossMath.BOG_RADIUS / 2, 0.05, BossMath.BOG_RADIUS / 2, 0.1);
                    if (age % 3 == 0) level.sendParticles(ParticleTypes.BUBBLE_POP, at.x, at.y + 0.15, at.z, 3, BossMath.BOG_RADIUS / 2, 0.05, BossMath.BOG_RADIUS / 2, 0.02);
                    continue;
                }
                bogErupt(level, at);
            }
        }
    }

    /** Выплеск трясины: урон, подброс и вязнет. */
    private int bogErupt(ServerLevel level, Vec3 at) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(BossMath.BOG_RADIUS + 0.5, 3, BossMath.BOG_RADIUS + 0.5), this::foe)) {
            if (e.position().subtract(at).horizontalDistance() > BossMath.BOG_RADIUS + e.getBbWidth() / 2) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.BOG_DAMAGE);
            e.setDeltaMovement(e.getDeltaMovement().x * 0.2, 0.55, e.getDeltaMovement().z * 0.2);
            e.hurtMarked = true;
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, BossMath.BOG_ROOT, 4));
            n++;
        }
        var mud = new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.MUD.defaultBlockState());
        for (int i = 0; i < 5; i++) level.sendParticles(mud, at.x, at.y + 0.3 + i * 0.5, at.z, 10, 0.5 - i * 0.07, 0.2, 0.5 - i * 0.07, 0.25);
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.MOSS_BLOCK)),
                at.x, at.y + 1.2, at.z, 16, 0.6, 0.6, 0.6, 0.15);
        Fx.send(level, Fx.Kind.SPLASH, at.add(0, 0.4, 0), Vec3.ZERO, Kind.MIRE.color, 1.8f);
        level.playSound(null, BlockPos.containing(at), SoundEvents.MUD_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_SPLASH, SoundSource.HOSTILE, 1.2f, 0.5f);
        return n;
    }

    // ---------- Тинная: камышовая волна; кольца ----------

    /** Камышовая волна: кольцо от неё до REED_MAX. */
    public void reeds(ServerLevel level) {
        rings.add(new Ring(position(), tickCount, BossMath.REED_MAX, BossMath.REED_DAMAGE, true));
        level.playSound(null, blockPosition(), SoundEvents.BIG_DRIPLEAF_TILT_DOWN, SoundSource.HOSTILE, 2f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.MUD_BREAK, SoundSource.HOSTILE, 1.5f, 0.6f);
    }

    /** Кольца бегут по полу RING_STEP блока за тик; кто внизу на кольце — получает урон (перепрыгни). */
    private void tickRings(ServerLevel level) {
        rings.removeIf(r -> 1 + (tickCount - r.born) * BossMath.RING_STEP > r.max);
        for (Ring r : rings) {
            int age = tickCount - r.born;
            double rad = 1 + age * BossMath.RING_STEP;
            int color = r.reeds ? Kind.MIRE.color : kind().color;
            if (age % 2 == 0) Fx.send(level, Fx.Kind.WAVE, r.at.add(0, 0.1, 0), new Vec3(rad, 0, 0), color, r.reeds ? 1.3f : 1f);
            if (r.reeds && age % 3 == 0) {
                for (int i = 0; i < 6; i++) {
                    double a = (i + age * 0.37) * Math.PI / 3;
                    Vec3 spot = new Vec3(r.at.x + Math.cos(a) * rad, r.at.y, r.at.z + Math.sin(a) * rad);
                    if (!sprouts(level, r.at, spot)) continue;
                    arcanum.staff.ElementSigils.raiseSpike(level, spot.x, spot.y, spot.z, 0.75f + random.nextFloat() * 0.25f,
                            net.minecraft.world.level.block.Blocks.MOSS_BLOCK.defaultBlockState(),
                            net.minecraft.world.level.block.Blocks.PACKED_MUD.defaultBlockState(), 8); // бурый початок рогоза: светлый читался свечкой
                }
            }
            if (r.damage <= 0) continue; // кольца лепестков вихря — только вид
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(r.at, r.at).inflate(rad + 1.5, 3, rad + 1.5), this::foe)) {
                if (r.hit.contains(e.getUUID())) continue;
                double dist = e.position().subtract(r.at).horizontalDistance();
                if (!BossMath.ringHits(dist, rad, e.getY() - r.at.y)) continue;
                r.hit.add(e.getUUID());
                e.hurt(damageSources().mobAttack(this), r.damage);
                Vec3 out = e.position().subtract(r.at).multiply(1, 0, 1);
                if (out.lengthSqr() > 1e-4) out = out.normalize();
                e.setDeltaMovement(out.x * 0.5, r.reeds ? 0.6 : 0.35, out.z * 0.5);
                e.hurtMarked = true;
                if (!r.reeds) e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
            }
        }
    }

    /** Камыш растёт только на полу и в прямой видимости от центра кольца — не за стенами и колоннами логова. */
    private static boolean sprouts(ServerLevel level, Vec3 from, Vec3 spot) {
        BlockPos p = BlockPos.containing(spot.x, spot.y + 0.2, spot.z);
        if (level.getBlockState(p).getCollisionShape(level, p).max(net.minecraft.core.Direction.Axis.Y) > 0.5) return false;
        BlockPos below = p.below();
        if (level.getBlockState(below).getCollisionShape(level, below).isEmpty()) return false;
        Vec3 a = from.add(0, 0.6, 0), b = spot.add(0, 0.6, 0);
        return level.clip(new net.minecraft.world.level.ClipContext(a, b, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty())).getType()
                == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    // ---------- Плодовитая: кладка и пыльца ----------

    /** Три яйца-пузыря с зародышем у неё по сторонам (к цели — не ближе 2 блоков к ней). */
    public List<SlimeBubble> eggs(ServerLevel level, @Nullable LivingEntity target) {
        List<SlimeBubble> out = new ArrayList<>();
        Vec3 c = Vec3.atBottomCenterOf(home());
        double base = target != null ? Math.atan2(target.getZ() - getZ(), target.getX() - getX()) : random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < BossMath.EGG_COUNT; i++) {
            double a = base + (i - 1) * 1.2;
            double[] xz = BossMath.clampTo(getX() + Math.cos(a) * 2.6, getZ() + Math.sin(a) * 2.6, c.x, c.z, BossMath.LAIR_RADIUS);
            SlimeBubble b = SlimeBubble.egg(level, this, new Vec3(xz[0], getY(), xz[1]));
            if (b != null) out.add(b);
        }
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.PINK_PETALS)),
                getX(), getY() + 0.6, getZ(), 20, 1.0, 0.3, 1.0, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.FROGSPAWN_PLACE, SoundSource.HOSTILE, 2f, 0.6f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.4f, 0.7f);
        return out;
    }

    /** Замах вихря: лепестки стягиваются к ней по спирали. */
    private void pollenGather(ServerLevel level, int t) {
        var petals = new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.PINK_PETALS));
        for (int i = 0; i < 4; i++) {
            double a = t * 0.5 + i * Math.PI / 2, r = BossMath.POLLEN_RADIUS * (1 - t / 16.0);
            level.sendParticles(petals, getX() + Math.cos(a) * r, getY() + 0.6 + i * 0.35, getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.CHERRY_LEAVES, getX() + Math.cos(a + 0.4) * r, getY() + 1.4, getZ() + Math.sin(a + 0.4) * r, 1, 0.1, 0.1, 0.1, 0);
        }
        if (t == 2) level.playSound(null, blockPosition(), SoundEvents.CHERRY_LEAVES_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
    }

    /** Вихрь пыльцы: урон, Слабость, Тошнота и отброс всем в POLLEN_RADIUS; кольцо лепестков. */
    public int pollen(ServerLevel level) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.POLLEN_RADIUS, 3, BossMath.POLLEN_RADIUS), this::foe)) {
            if (e instanceof net.minecraft.world.entity.monster.Slime || e.distanceTo(this) > BossMath.POLLEN_RADIUS) continue;
            e.hurt(damageSources().mobAttack(this), BossMath.POLLEN_DAMAGE);
            e.addEffect(Fx.hex(MobEffects.WEAKNESS, 100, 0));
            e.addEffect(Fx.hex(MobEffects.CONFUSION, 80, 0));
            Vec3 out = e.position().subtract(position()).multiply(1, 0, 1);
            out = out.lengthSqr() > 1e-4 ? out.normalize() : new Vec3(1, 0, 0);
            e.setDeltaMovement(out.x * 1.1, 0.4, out.z * 1.1);
            e.hurtMarked = true;
            n++;
        }
        var petals = new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.PINK_PETALS));
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12;
            level.sendParticles(petals, getX() + Math.cos(a) * 1.2, getY() + 0.8 + (i % 3) * 0.4, getZ() + Math.sin(a) * 1.2, 0,
                    Math.cos(a + 0.6), 0.08, Math.sin(a + 0.6), 0.6);
            level.sendParticles(ParticleTypes.CHERRY_LEAVES, getX() + Math.cos(a) * 1.6, getY() + 1.6, getZ() + Math.sin(a) * 1.6, 1, 0.2, 0.2, 0.2, 0);
        }
        for (int k = 0; k < 3; k++) rings.add(new Ring(position(), tickCount - k * 3, BossMath.POLLEN_RADIUS, 0f, false));
        Fx.send(level, Fx.Kind.SPLASH, position().add(0, 1.2, 0), Vec3.ZERO, Kind.BROOD.color, 2.0f);
        level.playSound(null, blockPosition(), SoundEvents.CHERRY_LEAVES_BREAK, SoundSource.HOSTILE, 2f, 0.7f);
        level.playSound(null, blockPosition(), SoundEvents.ALLAY_THROW, SoundSource.HOSTILE, 1.4f, 0.5f);
        return n;
    }

    public List<SlimeBubble> eggsAround(ServerLevel level) {
        return level.getEntitiesOfClass(SlimeBubble.class, new AABB(home()).inflate(16), b -> b.isEgg() && b.of(this));
    }

    /** Тинная: все в 9 блоках тянутся к ней по нитям тины и вязнут. */
    public int pull(ServerLevel level) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.MIRE_PULL_RADIUS), this::foe)) {
            if (e.distanceTo(this) > BossMath.MIRE_PULL_RADIUS) continue;
            Vec3 to = position().subtract(e.position());
            Vec3 h = to.multiply(1, 0, 1);
            if (h.lengthSqr() > 1e-3) e.setDeltaMovement(h.normalize().scale(Math.min(1.2, 0.35 + h.length() * 0.11)).add(0, 0.3, 0));
            e.hurtMarked = true;
            e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
            Vec3 from = position().add(0, getBbHeight() * 0.55, 0);
            Fx.send(level, Fx.Kind.BEAM, from, e.getBoundingBox().getCenter().subtract(from), Kind.MIRE.color, 1f);
            n++;
        }
        level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.5f, 0.4f);
        level.playSound(null, blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.HOSTILE, 1.2f, 0.5f);
        return n;
    }

    /** Плодовитая: дети у подола. */
    public List<CreepingSlime> birth(ServerLevel level, int n) {
        List<CreepingSlime> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CreepingSlime c = Reg.CREEPING_SLIME.get().create(level);
            if (c == null) continue;
            double a = random.nextDouble() * Math.PI * 2;
            c.setSize(1, true);
            Vec3 at = Footing.near(level, c, position(), position().add(Math.cos(a) * 1.2, 0, Math.sin(a) * 1.2)); // п. 4.120: не в стену
            c.moveTo(at.x, at.y + 0.3, at.z, random.nextFloat() * 360f, 0f);
            c.getPersistentData().putUUID(MotherOfSlime.BROOD_TAG, getUUID());
            level.addFreshEntity(c);
            out.add(c);
        }
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 24, 0.6, 0.4, 0.6, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.6f, 0.8f);
        return out;
    }

    public List<CreepingSlime> brood(ServerLevel level) {
        return level.getEntitiesOfClass(CreepingSlime.class, new AABB(home()).inflate(24), c -> c.isAlive()
                && c.getPersistentData().hasUUID(MotherOfSlime.BROOD_TAG) && c.getPersistentData().getUUID(MotherOfSlime.BROOD_TAG).equals(getUUID()));
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive() || arising()) return;
        if (!lanes.isEmpty()) tickLanes(level);
        if (!zones.isEmpty()) tickZones(level);
        if (!rings.isEmpty()) tickRings(level);
        if (action() != Action.LEAP && isNoGravity()) setNoGravity(false);
        if (kind() != Kind.BROOD || tickCount % 10 != 0) return;
        for (CreepingSlime c : brood(level)) {
            if (!c.isNoAi() && c.tickCount > 80 && c.distanceTo(this) < 1.6) {
                c.discard();
                heal(10f);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 1.8, getZ(), 1, 0.2, 0.2, 0.2, 0);
            }
        }
    }

    /** Кадры появления (п. 4.118): поднимается из лужи и показывает своё — кислоту, трясину или выводок. */
    @Override
    protected void arising(ServerLevel level, int t) {
        bar.setProgress(Math.min(1f, (t + 1f) / BossStage.ARISE.get("slime_daughter")));
        if (t == 0) level.playSound(null, blockPosition(), arcanum.core.Reg.sfx("entity.slime_daughter.arise"), SoundSource.HOSTILE, 1.6f, 1f);
        if (t < 14 && t % 3 == 0) {
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.15, getZ(), 6, 0.7, 0.05, 0.7, 0.08);
            Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(1.9 - t * 0.1, 0, 0), kind().color, 1f);
        }
        if (t == 7) Fx.send(level, Fx.Kind.SPLASH, position().add(0, 0.6, 0), Vec3.ZERO, kind().color, 1.4f);
        if (t == 23) {
            Vec3 c = position().add(0, getBbHeight() * 0.6, 0);
            Fx.send(level, Fx.Kind.SPLASH, c, Vec3.ZERO, kind().color, 1.8f);
            Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(2.4, 0, 0), kind().color, kind() == Kind.MIRE ? 1.3f : 1f);
            BossStage.motes(level, c, kind().color, 14, 0.7, 0.06);
        }
    }

    /** Кадры гибели: Едкая вскипает и лопается, Тинная уходит в трясину, Плодящая отпускает огоньки выводка. */
    @Override
    protected void dying(ServerLevel level, int t) {
        Vec3 c = position().add(0, getBbHeight() * 0.6, 0);
        int fall = BossStage.at(1.3);
        if (t == 1) Fx.send(level, Fx.Kind.SPLASH, c, Vec3.ZERO, kind().color, 1.1f);
        if (t < fall && t % 3 == 0) {
            BossStage.motes(level, c, kind().color, 3, 0.35, 0.05);
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1.0, getZ(), 4, 0.4, 0.6, 0.4, 0.05);
        }
        switch (kind()) {
            case CAUSTIC -> {
                if (t == BossStage.at(0.5) || t == BossStage.at(0.8) || t == BossStage.at(1.05)) { // вскипает
                    Fx.send(level, Fx.Kind.SPLASH, c.add(random.nextGaussian() * 0.3, random.nextGaussian() * 0.3, random.nextGaussian() * 0.3), Vec3.ZERO, kind().color, 0.8f);
                    level.playSound(null, blockPosition(), SoundEvents.BREWING_STAND_BREW, SoundSource.HOSTILE, 1.2f, 1.16f);
                }
            }
            case MIRE -> {
                if (t < fall && t % 6 == 2) Fx.send(level, Fx.Kind.WAVE, position().add(0, 0.1, 0), new Vec3(1.2 + t * 0.05, 0, 0), kind().color, 1.3f);
            }
            case BROOD -> {
                if (t >= BossStage.at(0.6) && t < fall + 8 && t % 3 == 0) { // выводок отпущен: огоньки уходят вверх
                    level.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), 0xE0FFB8E0), c.x, c.y, c.z, 0, 0.1 * random.nextGaussian(), 0.9, 0.1 * random.nextGaussian(), 0.16);
                }
            }
        }
        if (t == fall) {
            BossStage.finale(level, this, kind().color, 0.8f);
            if (kind() == Kind.CAUSTIC) Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, kind().color, 2.6f);
            Fx.send(level, Fx.Kind.SPLASH, position().add(0, 0.6, 0), Vec3.ZERO, kind().color, 1.8f);
        }
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        if (level() instanceof ServerLevel level) {
            for (SlimeBubble b : eggsAround(level)) b.pop(level, false);
            for (CreepingSlime c : brood(level)) c.discard();
        }
        super.die(source);
        if (!wasAlive || !(level() instanceof ServerLevel level)) return;
        spawnAtLocation(new ItemStack(kind().piece()));
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(home()).inflate(40))) {
            if (!(p instanceof ServerPlayer sp)) continue;
            arcanum.research.ResearchLogic.grant(sp, RESEARCH);
            arcanum.core.Milestones.award(sp, "slime_daughter");
            sp.displayClientMessage(Component.translatable("message.arcanum.daughter_defeated", getDisplayName()), false);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Kind", kind().name().toLowerCase());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        for (Kind k : Kind.values()) if (k.name().equalsIgnoreCase(tag.getString("Kind"))) setKind(k);
    }

    // голос (п. 4.101): дева из студня — напев сквозь пузыри, вскрик, тающий плач
    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.sfx("entity.slime_daughter.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 140;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.slime_daughter.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.slime_daughter.death");
    }
}
