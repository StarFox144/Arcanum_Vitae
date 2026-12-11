package arcanum.staff;

import arcanum.core.Fx;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Боевые печати (п. 4.80): Клинки ветра, Сотрясение, Иссушение, Звездопад. Длящееся ведёт {@link SigilFields};
 * площадные удары, как у прочих печатей, обходят игроков и чужих питомцев ({@link ElementSigils#foe}).
 */
public final class BattleSigils {
    private BattleSigils() {}

    public static final double BLADE_RANGE = 14;
    /** Скорость серпа, блоков за тик: клиент ведёт частицу с той же скоростью (FxParticles.Crescent). */
    public static final double BLADE_SPEED = 1.1;
    public static final float BLADE_DAMAGE = 5f;
    /** Удар посохом о землю: волна идёт, когда посох опустился (жест SLAM — около 4 тиков). */
    public static final int QUAKE_DELAY = 4;
    public static final double QUAKE_RADIUS = 6;
    public static final double QUAKE_STEP = 0.6;
    public static final float QUAKE_DAMAGE = 5f;
    public static final double DRAIN_RANGE = 12;
    public static final float DRAIN_DAMAGE = 3f;
    public static final double DRAIN_BRANCH = 4;
    public static final double METEOR_RANGE = 32;
    /** Полёт камня, тиков: клиент ведёт частицу столько же (FxParticles.Meteor). */
    public static final int METEOR_FALL = 26;
    public static final float METEOR_DAMAGE = 10f;
    public static final double METEOR_RADIUS = 4.5;

    /** Цвета: ветер-клинок, земля, кровь, пламя падающей звезды. */
    public static final int BLADE = 0xC8F8E4, QUAKE = 0xD8A060, DRAIN = 0xD02840, METEOR = 0xFF8A2A;

    // ---------- Клинки ветра (тир 2) ----------

    /**
     * Веер из трёх серпов ветра (с Расширением — пяти) по взгляду до 14 блоков (с Точностью — 21, веер уже): каждый
     * враг на пути получает 5 × сила урона один раз и отлетает; трава и цветы на пути срезаются. Серп летит 1.1 блока
     * за тик и гаснет у стены.
     */
    public static int windBlades(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        boolean widen = mods.contains(SigilMod.WIDEN), precise = mods.contains(SigilMod.PRECISION);
        int count = widen ? 5 : 3;
        double spread = precise ? 6 : 15, range = BLADE_RANGE * (precise ? 1.5 : 1);
        Vec3 look = player.getLookAngle();
        Vec3 start = player.getEyePosition().add(look.scale(0.7)).add(0, -0.3, 0);
        List<Vec3> dirs = new ArrayList<>();
        List<Double> lens = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Vec3 d = look.yRot((float) Math.toRadians((i - (count - 1) / 2.0) * spread));
            BlockHitResult hit = level.clip(new ClipContext(start, start.add(d.scale(range)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            double len = hit.getType() == HitResult.Type.BLOCK ? start.distanceTo(hit.getLocation()) : range;
            dirs.add(d);
            lens.add(len);
            Fx.send(level, Fx.Kind.BLADE, start, d.scale(len), BLADE, i == (count - 1) / 2 ? 1.15f : 0.95f);
        }
        SigilFields.add(level, new Blades(player.getUUID(), start, dirs, lens, BLADE_DAMAGE * power, mods));
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1f, 1.3f);
            level.playSound(null, player.blockPosition(), SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.8f, 1.2f);
        }
        return 1;
    }

    /** Серпы летят: каждый тик — отрезок пути каждого серпа; враг ранен один раз за весь веер. */
    static final class Blades implements SigilFields.Field {
        private final UUID caster;
        private final Vec3 start;
        private final List<Vec3> dirs;
        private final List<Double> lens;
        private final float damage;
        private final List<SigilMod> mods;
        private final Set<Entity> hit = new HashSet<>();
        private int tick;

        Blades(UUID caster, Vec3 start, List<Vec3> dirs, List<Double> lens, float damage, List<SigilMod> mods) {
            this.caster = caster;
            this.start = start;
            this.dirs = dirs;
            this.lens = lens;
            this.damage = damage;
            this.mods = mods;
        }

        @Override
        public boolean tick(ServerLevel level) {
            Entity owner = level.getPlayerByUUID(caster);
            double from = tick * BLADE_SPEED, to = (tick + 1) * BLADE_SPEED;
            tick++;
            boolean any = false;
            DamageSource src = ElementSigils.source(level, owner, mods);
            for (int i = 0; i < dirs.size(); i++) {
                double len = lens.get(i);
                if (from >= len) continue;
                any = true;
                Vec3 d = dirs.get(i), a = start.add(d.scale(from)), b = start.add(d.scale(Math.min(to, len)));
                AABB box = new AABB(a, b).inflate(0.7, 0.55, 0.7);
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> ElementSigils.foe(owner, e) && !hit.contains(e))) {
                    hit.add(e);
                    e.hurt(src, damage);
                    e.knockback(0.45, -d.x, -d.z);
                    Fx.send(level, Fx.Kind.BURST, e.getBoundingBox().getCenter(), BLADE, 0.45f);
                    if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.7f, 1.4f);
                }
                if (owner instanceof Player p) cutPlants(level, p, a, b);
            }
            return any;
        }

        /** Трава, папоротник и прочая «заменяемая» мелочь под серпом срезается (с добычей). */
        private static void cutPlants(ServerLevel level, Player player, Vec3 a, Vec3 b) {
            for (double k = 0; k <= 1.0; k += 0.34) {
                BlockPos p = BlockPos.containing(a.lerp(b, k));
                for (BlockPos q : new BlockPos[]{p, p.below()}) {
                    BlockState s = level.getBlockState(q);
                    if (s.isAir() || !s.canBeReplaced() || !s.getFluidState().isEmpty() || !level.mayInteract(player, q)) continue;
                    level.destroyBlock(q, true, player);
                }
            }
        }
    }

    // ---------- Сотрясение (тир 2) ----------

    /**
     * Удар посохом о землю: через 4 тика (посох опустился) от ног по земле расходится волна до 6 блоков (с Расширением —
     * 9): каждый враг, которого она накрыла, получает 5 × сила урона, подлетает и замедляется на 2 секунды; земля под
     * волной вздымается. Нужна земля под ногами.
     */
    public static int quake(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        BlockPos cell = ElementSigils.ground(level, player.position(), player.getBlockY());
        if (cell == null || cell.getY() < player.getBlockY() - 1) {
            player.displayClientMessage(Component.translatable("message.arcanum.quake_no_ground"), true);
            return 0;
        }
        double radius = QUAKE_RADIUS + (mods.contains(SigilMod.WIDEN) ? 3 : 0);
        SigilFields.add(level, new Quake(player.getUUID(), new Vec3(player.getX(), cell.getY(), player.getZ()), radius,
                QUAKE_DAMAGE * power, power, mods));
        return 1;
    }

    /** Волна Сотрясения: кольцо растёт на 0.6 блока за тик; земля в кольце вздымается, враги в нём подлетают. */
    static final class Quake implements SigilFields.Field {
        private static final int MAX_RIPPLES = 160;
        private final UUID caster;
        private final Vec3 center;
        private final double radius;
        private final float damage, power;
        private final List<SigilMod> mods;
        private final Set<Entity> hit = new HashSet<>();
        private final Set<Long> raised = new HashSet<>();
        private int tick, ripples;

        Quake(UUID caster, Vec3 center, double radius, float damage, float power, List<SigilMod> mods) {
            this.caster = caster;
            this.center = center;
            this.radius = radius;
            this.damage = damage;
            this.power = power;
            this.mods = mods;
        }

        @Override
        public boolean tick(ServerLevel level) {
            int t = tick++ - QUAKE_DELAY;
            if (t < 0) return true;
            Entity owner = level.getPlayerByUUID(caster);
            if (t == 0) {
                Fx.send(level, Fx.Kind.QUAKE, center, Vec3.ZERO, QUAKE, (float) radius);
                if (!mods.contains(SigilMod.SILENCE)) {
                    level.playSound(null, BlockPos.containing(center), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.2f, 0.7f);
                    level.playSound(null, BlockPos.containing(center), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.5f, 0.6f);
                }
            }
            double r0 = t * QUAKE_STEP, r1 = Math.min(radius, (t + 1) * QUAKE_STEP);
            if (t % 2 == 1) Fx.send(level, Fx.Kind.QUAKE, center, new Vec3(r1, 0, 0), QUAKE, (float) radius);
            DamageSource src = ElementSigils.source(level, owner, mods);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(r1 + 0.6, 2.5, r1 + 0.6),
                    e -> ElementSigils.foe(owner, e) && !hit.contains(e))) {
                double dx = e.getX() - center.x, dz = e.getZ() - center.z, d = Math.sqrt(dx * dx + dz * dz);
                if (d > r1 + 0.6 || Math.abs(e.getY() - center.y) > 2.2) continue;
                hit.add(e);
                e.hurt(src, damage);
                Vec3 out = d < 1e-3 ? Vec3.ZERO : new Vec3(dx / d, 0, dz / d).scale(0.35);
                e.setDeltaMovement(e.getDeltaMovement().add(out.x, 0.55 + 0.08 * power, out.z));
                e.hurtMarked = true;
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0));
            }
            raise(level, r0, r1);
            return r1 < radius;
        }

        /** Клетки земли в кольце r0…r1: копия верхнего блока подпрыгивает и опускается (не больше 160 за волну). */
        private void raise(ServerLevel level, double r0, double r1) {
            int R = Mth.ceil(r1) + 1;
            for (int dx = -R; dx <= R; dx++) for (int dz = -R; dz <= R; dz++) {
                double d = Math.sqrt((dx + 0.5 - (center.x - Math.floor(center.x))) * (dx + 0.5 - (center.x - Math.floor(center.x)))
                        + (dz + 0.5 - (center.z - Math.floor(center.z))) * (dz + 0.5 - (center.z - Math.floor(center.z))));
                if (d < Math.max(0.9, r0) || d >= r1 || ripples >= MAX_RIPPLES) continue;
                BlockPos column = BlockPos.containing(Math.floor(center.x) + dx, center.y, Math.floor(center.z) + dz);
                BlockPos cell = ElementSigils.ground(level, Vec3.atCenterOf(column), (int) Math.floor(center.y));
                // только там, где сущности тикают: в остальных чанках копия не опустилась бы и не исчезла
                if (cell == null || !raised.add(cell.asLong()) || !level.isPositionEntityTicking(cell)) continue;
                BlockState floor = level.getBlockState(cell.below());
                if (floor.getRenderShape() != RenderShape.MODEL || !floor.isCollisionShapeFullBlock(level, cell.below())
                        || floor.hasBlockEntity() || level.random.nextFloat() < 0.25f) continue;
                level.addFreshEntity(new Ripple(level, cell.below(), floor, 0.3f + level.random.nextFloat() * 0.25f));
                ripples++;
            }
        }
    }

    /**
     * Вздыбленная земля Сотрясения — показная копия блока (чуть меньше настоящего — без мерцания граней): подпрыгивает
     * на треть блока и опускается обратно, затем исчезает. Не сохраняется.
     */
    static final class Ripple extends Display.BlockDisplay {
        private final com.mojang.math.Transformation up, rest;
        private int age;

        Ripple(ServerLevel level, BlockPos pos, BlockState state, float lift) {
            super(EntityType.BLOCK_DISPLAY, level);
            setPos(pos.getX(), pos.getY(), pos.getZ());
            setBlockState(state);
            rest = at(0f);
            up = new com.mojang.math.Transformation(new Vector3f(0.02f, lift, 0.02f), new Quaternionf()
                    .rotateY((level.random.nextFloat() - 0.5f) * 0.3f).rotateX((level.random.nextFloat() - 0.5f) * 0.25f),
                    new Vector3f(0.96f, 0.96f, 0.96f), null);
            setTransformation(rest);
            setViewRange(0.5f);
        }

        private static com.mojang.math.Transformation at(float y) {
            return new com.mojang.math.Transformation(new Vector3f(0.02f, y, 0.02f), new Quaternionf(), new Vector3f(0.96f, 0.96f, 0.96f), null);
        }

        @Override
        public void tick() {
            super.tick();
            age++;
            if (age == 1) move(up, 2);
            else if (age == 4) move(rest, 5);
            else if (age >= 11) discard();
        }

        private void move(com.mojang.math.Transformation to, int ticks) {
            setTransformation(to);
            setTransformationInterpolationDuration(ticks);
            setTransformationInterpolationDelay(0);
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }
    }

    // ---------- Иссушение (тир 2, 4 эфира/сек) ----------

    /** Действующие лучи Иссушения: один на заклинателя, каждое применение продлевает его. */
    private static final Map<UUID, Drain> DRAINS = new HashMap<>();

    /**
     * Пока держите ПКМ, раз в секунду: цель под прицелом в 12 блоках (с Точностью — 18) получает 3 × сила урона, вы
     * лечитесь на половину отнятого. С Расширением луч ветвится ещё на двух врагов в 4 блоках от цели. Нежить жизни не
     * отдаёт — по ней печать не срабатывает (и эфир цел), как и в пустоту.
     */
    public static int drain(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        LivingEntity target = AdvancedSigils.pickEntity(player, DRAIN_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1));
        if (target != null && !ElementSigils.foe(player, target) && !(target instanceof Player)) target = null;
        if (target == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.drain_no_target"), true);
            return 0;
        }
        if (target.isInvertedHealAndHarm()) {
            player.displayClientMessage(Component.translatable("message.arcanum.drain_undead"), true);
            return 0;
        }
        List<LivingEntity> targets = new ArrayList<>(List.of(target));
        if (mods.contains(SigilMod.WIDEN)) {
            LivingEntity first = target;
            level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(DRAIN_BRANCH),
                            e -> e != first && ElementSigils.foe(player, e) && !e.isInvertedHealAndHarm() && e.distanceTo(first) <= DRAIN_BRANCH)
                    .stream().sorted(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(first))).limit(2).forEach(targets::add);
        }
        DamageSource src = ElementSigils.source(level, player, mods);
        float stolen = 0f;
        for (int i = 0; i < targets.size(); i++) {
            LivingEntity e = targets.get(i);
            float before = e.getHealth();
            e.hurt(src, DRAIN_DAMAGE * power * (i == 0 ? 1f : 0.5f));
            stolen += Math.max(0f, before - Math.max(0f, e.getHealth()));
        }
        if (stolen > 0f) player.heal(stolen * 0.5f);
        Drain beam = DRAINS.get(player.getUUID());
        if (beam == null || beam.done) {
            beam = new Drain(player.getUUID());
            DRAINS.put(player.getUUID(), beam);
            SigilFields.add(level, beam);
        }
        beam.targets = targets;
        beam.until = level.getGameTime() + 25;
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, target.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 0.9f, 1.4f);
            level.playSound(null, player.blockPosition(), SoundEvents.SCULK_BLOCK_CHARGE, SoundSource.PLAYERS, 0.6f, 1.6f);
        }
        return 1;
    }

    /** Луч Иссушения между применениями: пока ПКМ держат и цель жива — каждые 2 тика поток от цели к навершию. */
    static final class Drain implements SigilFields.Field {
        private final UUID caster;
        List<LivingEntity> targets = List.of();
        long until;
        boolean done;

        Drain(UUID caster) {
            this.caster = caster;
        }

        @Override
        public boolean tick(ServerLevel level) {
            Player p = level.getPlayerByUUID(caster);
            boolean holding = p != null && p.isAlive() && p.isUsingItem() && p.getUseItem().getItem() instanceof StaffItem
                    && StaffItem.data(p.getUseItem()).activeSigil() == StaffParts.Sigil.DRAIN;
            if (!holding || level.getGameTime() > until || targets.isEmpty() || !targets.get(0).isAlive()) {
                done = true;
                DRAINS.remove(caster, this);
                return false;
            }
            if (level.getGameTime() % 2 == 0) {
                Vec3 look = p.getLookAngle();
                Vec3 tip = p.getEyePosition().add(look.scale(1.1)).add(look.cross(new Vec3(0, 1, 0)).normalize().scale(0.3)).add(0, -0.3, 0);
                for (LivingEntity e : targets) {
                    if (!e.isAlive() || e.distanceTo(p) > DRAIN_RANGE * 2) continue;
                    Vec3 at = e.getBoundingBox().getCenter();
                    Fx.send(level, Fx.Kind.DRAIN, at, tip.subtract(at), DRAIN, e == targets.get(0) ? 1f : 0.6f);
                }
            }
            return true;
        }
    }

    // ---------- Звездопад (тир 3) ----------

    /**
     * В точку под прицелом (до 32 блоков, с Точностью — 48 и прямо в цель под прицелом) с неба за 1.3 секунды падает
     * пылающий камень: 10 × сила урона в середине, к краю (4.5 блока, с Расширением — 6.5) до 40 %; враги горят
     * 4 секунды и разлетаются. Блоков не ломает. Нужна земля или цель под прицелом.
     */
    public static int meteor(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        boolean precise = mods.contains(SigilMod.PRECISION);
        double range = METEOR_RANGE * (precise ? 1.5 : 1);
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Vec3 impact = null;
        if (precise) {
            LivingEntity t = AdvancedSigils.pickEntity(player, range);
            if (t != null && ElementSigils.foe(player, t)) impact = t.position();
        }
        if (impact == null) {
            BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(range)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK) {
                player.displayClientMessage(Component.translatable("message.arcanum.meteor_no_target"), true);
                return 0;
            }
            impact = hit.getLocation();
            if (hit.getDirection() != Direction.UP) { // в стену — на землю под точкой попадания
                Vec3 out = impact.add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.5));
                BlockPos cell = ElementSigils.ground(level, out, BlockPos.containing(out).getY());
                impact = cell != null ? new Vec3(out.x, cell.getY(), out.z) : out;
            }
        }
        Vec3 flat = new Vec3(look.x, 0, look.z);
        flat = flat.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        Vec3 start = impact.add(flat.yRot((float) Math.toRadians(20)).scale(10)).add(0, 18, 0); // из-за цели: виден в небе
        double radius = METEOR_RADIUS + (mods.contains(SigilMod.WIDEN) ? 2 : 0);
        Fx.circle(level, impact.add(0, 0.08, 0), new Vec3(0, 1, 0), METEOR, (float) radius);
        Fx.send(level, Fx.Kind.METEOR, start, impact.subtract(start), METEOR, (float) radius);
        SigilFields.add(level, new Meteor(player.getUUID(), impact, radius, METEOR_DAMAGE * power, mods));
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, player.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1f, 0.6f);
            level.playSound(null, BlockPos.containing(impact), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.2f, 0.5f);
        }
        return 1;
    }

    /** Камень в полёте: каждые 8 тиков круг на месте удара вспыхивает снова; на METEOR_FALL — удар. */
    static final class Meteor implements SigilFields.Field {
        private final UUID caster;
        private final Vec3 impact;
        private final double radius;
        private final float damage;
        private final List<SigilMod> mods;
        private int tick;

        Meteor(UUID caster, Vec3 impact, double radius, float damage, List<SigilMod> mods) {
            this.caster = caster;
            this.impact = impact;
            this.radius = radius;
            this.damage = damage;
            this.mods = mods;
        }

        @Override
        public boolean tick(ServerLevel level) {
            tick++;
            if (tick < METEOR_FALL) {
                if (tick % 8 == 0) Fx.circle(level, impact.add(0, 0.08, 0), new Vec3(0, 1, 0), METEOR, (float) (radius * (0.7 + 0.1 * tick / 8)));
                return true;
            }
            strike(level, level.getPlayerByUUID(caster));
            return false;
        }

        private void strike(ServerLevel level, @Nullable Entity owner) {
            DamageSource src = ElementSigils.source(level, owner, mods);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(impact, impact).inflate(radius),
                    e -> ElementSigils.foe(owner, e))) {
                double d = e.getBoundingBox().getCenter().distanceTo(impact.add(0, 0.5, 0));
                if (d > radius + e.getBbWidth() / 2) continue;
                float k = 1f - 0.6f * (float) Mth.clamp(d / radius, 0, 1);
                e.hurt(src, damage * k);
                e.igniteForSeconds(4);
                Vec3 out = e.position().subtract(impact);
                out = out.lengthSqr() < 1e-4 ? new Vec3(0, 0.6, 0) : new Vec3(out.x, 0, out.z).normalize().scale(0.9 * k).add(0, 0.45, 0);
                e.setDeltaMovement(e.getDeltaMovement().add(out));
                e.hurtMarked = true;
            }
            Fx.send(level, Fx.Kind.IMPACT, impact, METEOR, (float) radius);
            if (!mods.contains(SigilMod.SILENCE)) {
                BlockPos at = BlockPos.containing(impact);
                level.playSound(null, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.6f, 0.7f);
                level.playSound(null, at, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 1.0f, 0.8f);
                level.playSound(null, at, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.0f, 0.5f);
            }
        }
    }
}
