package arcanum.staff;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Стихийные печати (п. 4.68): Ледяное копьё, Исцеление, Каменные шипы, Воронка. Шипы и Воронка длятся несколько тиков —
 * их ведёт {@link SigilFields}. Как и прочие печати, игроков и чужих питомцев площадные удары обходят.
 */
public final class ElementSigils {
    private ElementSigils() {}

    public static final double LANCE_RANGE = 20;
    public static final float LANCE_DAMAGE = 5f;
    public static final int LANCE_SLOW_TICKS = 80;
    public static final double LANCE_SPLASH = 2.5;
    public static final float MEND_HEAL = 6f;
    public static final double MEND_RADIUS = 5;
    public static final double MEND_UNDEAD_RADIUS = 4;
    public static final float MEND_UNDEAD_DAMAGE = 4f;
    public static final int SPIKE_LENGTH = 8;
    public static final float SPIKE_DAMAGE = 5f;
    public static final int SPIKE_STEP_TICKS = 2;
    public static final double VORTEX_RANGE = 16;
    public static final double VORTEX_RADIUS = 6;
    public static final int VORTEX_TICKS = 80;
    public static final float VORTEX_DAMAGE = 6f;
    public static final double VORTEX_CORE = 2.5;

    static DamageSource source(ServerLevel level, @Nullable Entity caster, List<SigilMod> mods) {
        return mods.contains(SigilMod.SILENCE) || caster == null ? level.damageSources().magic()
                : level.damageSources().indirectMagic(caster, caster);
    }

    /** Цель площадного удара: не сам заклинатель, не игрок и не чей-то питомец. */
    static boolean foe(@Nullable Entity caster, LivingEntity e) {
        if (e == caster || e instanceof Player || !e.isAlive()) return false;
        return !(e instanceof OwnableEntity own && own.getOwnerUUID() != null);
    }

    // ---------- Ледяное копьё (тир 2) ----------

    /**
     * Ледяной луч до 20 блоков (с Точностью — 30) по взгляду: цель получает 5 × сила урона, Замедление II на 4 секунды
     * (× сила) и покрывается инеем; вода на пути и у места удара замерзает тающим льдом. С Расширением лёд разлетается
     * осколками — половина урона всем врагам в 2.5 блока от удара. Луч всегда срабатывает — даже в пустоту.
     */
    public static int frostLance(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        double range = LANCE_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1);
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(range));
        BlockHitResult wall = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (wall.getType() == HitResult.Type.BLOCK) end = wall.getLocation();
        LivingEntity target = AdvancedSigils.pickEntity(player, range);
        if (target != null && target instanceof OwnableEntity own && player.getUUID().equals(own.getOwnerUUID())) target = null;
        Vec3 impact = target != null ? target.getBoundingBox().getCenter() : end;
        freezePath(level, eye, impact);
        DamageSource src = source(level, player, mods);
        if (target != null) chill(target, src, LANCE_DAMAGE * power, power, 1);
        if (mods.contains(SigilMod.WIDEN)) {
            LivingEntity hit = target;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(impact, impact).inflate(LANCE_SPLASH),
                    e -> e != hit && foe(player, e) && e.getBoundingBox().getCenter().distanceTo(impact) <= LANCE_SPLASH)) {
                chill(e, src, LANCE_DAMAGE * power * 0.5f, power, 0);
                arcanum.core.Fx.sigil(level, StaffParts.Sigil.FROST_LANCE, arcanum.core.SigilArt.SIDE, e.getBoundingBox().getCenter(), Vec3.ZERO, 1f);
            }
        }
        Vec3 tip = Casting.tip(player);
        arcanum.core.Fx.sigil(level, StaffParts.Sigil.FROST_LANCE, arcanum.core.SigilArt.ACT, tip, impact.subtract(tip), mods.contains(SigilMod.WIDEN) ? 1.5f : 1f);
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.9f, 1.23f);
            level.playSound(null, BlockPos.containing(impact), arcanum.core.Reg.sfx("fx.shatter"), SoundSource.PLAYERS, 0.6f, 1.15f);
            if (target != null) level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 0.8f, 1.2f);
        }
        return 1;
    }

    private static void chill(LivingEntity e, DamageSource src, float damage, float power, int amplifier) {
        e.hurt(src, damage);
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, Math.round(LANCE_SLOW_TICKS * power), amplifier));
        e.setTicksFrozen(Math.max(e.getTicksFrozen(), 160));
    }

    /** Вода под лучом и вокруг места удара — тающий лёд, как от Ледохода: только у поверхности. */
    static int freezePath(ServerLevel level, Vec3 from, Vec3 to) {
        Set<BlockPos> spots = new HashSet<>();
        double len = from.distanceTo(to);
        for (double k = 0; k <= len; k += 0.5) spots.add(BlockPos.containing(from.lerp(to, k / Math.max(1e-6, len))));
        BlockPos at = BlockPos.containing(to);
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 0; dy++) for (int dz = -1; dz <= 1; dz++) spots.add(at.offset(dx, dy, dz));
        int frozen = 0;
        for (BlockPos p : spots) {
            BlockState s = level.getBlockState(p);
            if (!s.is(Blocks.WATER) || !s.getFluidState().isSource() || level.getFluidState(p.above()).is(Fluids.WATER)) continue;
            level.setBlockAndUpdate(p, Blocks.FROSTED_ICE.defaultBlockState());
            level.scheduleTick(p, Blocks.FROSTED_ICE, Mth.nextInt(level.random, 60, 120));
            frozen++;
        }
        return frozen;
    }

    // ---------- Исцеление (тир 2) ----------

    /**
     * Лечит заклинателя на 6 × сила и снимает Яд и Иссушение; с Расширением — ещё союзников в 5 блоках (игроков, своих
     * питомцев, жителей) на три четверти. Нежить в 4 блоках (с Расширением — в 6) обжигает на 4 × сила. Если лечить и
     * жечь некого — печать не срабатывает и эфир не тратится.
     */
    public static int mend(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        boolean widen = mods.contains(SigilMod.WIDEN);
        float heal = MEND_HEAL * power;
        List<LivingEntity> healed = new ArrayList<>();
        if (hurt(player)) healed.add(player);
        if (widen) {
            healed.addAll(level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(MEND_RADIUS),
                    e -> e != player && e.isAlive() && ally(player, e) && hurt(e) && e.distanceTo(player) <= MEND_RADIUS));
        }
        double ur = MEND_UNDEAD_RADIUS + (widen ? 2 : 0);
        List<LivingEntity> undead = level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(ur),
                e -> e.isAlive() && e.isInvertedHealAndHarm() && !(e instanceof Player) && e.distanceTo(player) <= ur);
        if (healed.isEmpty() && undead.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.arcanum.mend_nothing"), true);
            return 0;
        }
        for (LivingEntity e : healed) {
            e.heal(e == player ? heal : heal * 0.75f);
            e.removeEffect(MobEffects.POISON);
            e.removeEffect(MobEffects.WITHER);
            if (e != player) arcanum.core.Fx.sigil(level, StaffParts.Sigil.MEND, arcanum.core.SigilArt.ACT, e.position(), new Vec3(e.getId(), 0, 0), 0.8f);
        }
        DamageSource src = source(level, player, mods);
        for (LivingEntity u : undead) {
            u.hurt(src, MEND_UNDEAD_DAMAGE * power);
            arcanum.core.Fx.sigil(level, StaffParts.Sigil.MEND, arcanum.core.SigilArt.SIDE, u.getBoundingBox().getCenter(), Vec3.ZERO, 1f);
        }
        arcanum.core.Fx.sigil(level, StaffParts.Sigil.MEND, arcanum.core.SigilArt.ACT, player.position(), new Vec3(player.getId(), 0, 0), widen ? (float) MEND_RADIUS : 1.2f);
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.5f, 1.23f);
            level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1f, 0.7f);
        }
        return 1;
    }

    private static boolean hurt(LivingEntity e) {
        return e.getHealth() < e.getMaxHealth() - 1e-3f || e.hasEffect(MobEffects.POISON) || e.hasEffect(MobEffects.WITHER);
    }

    /** Союзник Исцеления: игрок (не наблюдатель), свой питомец, житель или железный голем. */
    static boolean ally(Player caster, LivingEntity e) {
        if (e instanceof Player p) return !p.isSpectator();
        if (e instanceof OwnableEntity own && caster.getUUID().equals(own.getOwnerUUID())) return true;
        return e instanceof net.minecraft.world.entity.npc.AbstractVillager || e instanceof net.minecraft.world.entity.animal.IronGolem;
    }

    // ---------- Каменные шипы (тир 2) ----------

    /**
     * Волна каменных шипов от ног по взгляду (по земле, вверх и вниз по склону на блок): 8 шипов (× сила, с Точностью
     * ещё 4), по шипу в 2 тика. Каждый враг на пути получает 5 × сила урона один раз и подлетает. С Расширением — три
     * ряда веером. Нужна земля перед игроком; волна обрывается у стены и обрыва.
     */
    public static int stoneSpikes(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1e-3) flat = Vec3.directionFromRotation(0, player.getYRot());
        flat = flat.normalize();
        int length = Math.max(2, Math.round(SPIKE_LENGTH * power)) + (mods.contains(SigilMod.PRECISION) ? 4 : 0);
        List<Vec3> lanes = new ArrayList<>();
        lanes.add(flat);
        if (mods.contains(SigilMod.WIDEN)) {
            lanes.add(flat.yRot((float) Math.toRadians(25)));
            lanes.add(flat.yRot((float) Math.toRadians(-25)));
        }
        Vec3 origin = player.position();
        if (ground(level, origin.add(flat.scale(1.5)), player.getBlockY()) == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.spikes_no_ground"), true);
            return 0;
        }
        SigilFields.add(level, new Spikes(player.getUUID(), origin, lanes, player.getBlockY(), length, SPIKE_DAMAGE * power,
                mods, power));
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, player.blockPosition(), SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 1f, 0.6f);
        return 1;
    }

    /** Клетка над землёй в столбце точки at — от y0+1 вниз до y0−3; null — стена или обрыв. */
    @Nullable
    static BlockPos ground(ServerLevel level, Vec3 at, int y0) {
        int bx = Mth.floor(at.x), bz = Mth.floor(at.z);
        for (int y = y0 + 1; y >= y0 - 3; y--) {
            BlockPos p = new BlockPos(bx, y, bz);
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
            BlockPos below = p.below();
            if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return p;
        }
        return null;
    }

    /** Волна шипов: каждые 2 тика — следующий шип в каждом ряду. */
    static final class Spikes implements SigilFields.Field {
        private final UUID caster;
        private final Vec3 origin;
        private final List<Vec3> lanes;
        private final int[] laneY;
        private final boolean[] dead;
        private final int length;
        private final float damage;
        private final List<SigilMod> mods;
        private final float power;
        private final Set<Entity> hit = new HashSet<>();
        private int tick, step;

        Spikes(UUID caster, Vec3 origin, List<Vec3> lanes, int y0, int length, float damage, List<SigilMod> mods, float power) {
            this.caster = caster;
            this.origin = origin;
            this.lanes = lanes;
            this.laneY = new int[lanes.size()];
            java.util.Arrays.fill(laneY, y0);
            this.dead = new boolean[lanes.size()];
            this.length = length;
            this.damage = damage;
            this.mods = mods;
            this.power = power;
        }

        @Override
        public boolean tick(ServerLevel level) {
            if (tick++ % SPIKE_STEP_TICKS != 0) return true;
            step++;
            Entity owner = level.getPlayerByUUID(caster);
            boolean any = false;
            for (int i = 0; i < lanes.size(); i++) {
                if (dead[i]) continue;
                Vec3 at = origin.add(lanes.get(i).scale(0.5 + step));
                BlockPos p = ground(level, at, laneY[i]);
                if (p == null) {
                    dead[i] = true;
                    continue;
                }
                laneY[i] = p.getY();
                any = true;
                erupt(level, owner, p, at, i);
            }
            return any && step < length;
        }

        private void erupt(ServerLevel level, @Nullable Entity owner, BlockPos p, Vec3 at, int lane) {
            RandomSource r = level.random;
            double x = Mth.clamp(at.x, p.getX() + 0.2, p.getX() + 0.8), z = Mth.clamp(at.z, p.getZ() + 0.2, p.getZ() + 0.8);
            float size = 0.85f + r.nextFloat() * 0.3f + Math.min(0.3f, step * 0.03f);
            Quaternionf lean = new Quaternionf().rotateY(r.nextFloat() * Mth.TWO_PI).rotateX((r.nextFloat() - 0.5f) * 0.45f);
            raiseSpike(level, p, x, z, size, lean);
            DamageSource src = source(level, owner, mods);
            AABB box = new AABB(p.getX() - 0.3, p.getY(), p.getZ() - 0.3, p.getX() + 1.3, p.getY() + 1.8, p.getZ() + 1.3);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> foe(owner, e) && !hit.contains(e))) {
                hit.add(e);
                e.hurt(src, damage);
                Vec3 push = lanes.get(lane).scale(0.25);
                e.setDeltaMovement(e.getDeltaMovement().add(push.x, 0.55 + 0.1 * power, push.z));
                e.hurtMarked = true;
            }
            if (!mods.contains(SigilMod.SILENCE) && step % 2 == 1 && lane == 0) {
                level.playSound(null, p, SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.PLAYERS, 0.9f, 0.7f + r.nextFloat() * 0.4f);
                level.playSound(null, p, SoundEvents.BASALT_BREAK, SoundSource.PLAYERS, 0.7f, 0.6f);
            }
        }
    }

    /** Шип, вырастающий из пола клетки {@code p}, без урона: им же бьёт Безумный маг (п. 4.140). */
    public static void raiseSpike(ServerLevel level, BlockPos p, double x, double z, float size) {
        RandomSource r = level.random;
        raiseSpike(level, p, x, z, size, new Quaternionf().rotateY(r.nextFloat() * Mth.TWO_PI).rotateX((r.nextFloat() - 0.5f) * 0.45f));
    }

    private static void raiseSpike(ServerLevel level, BlockPos p, double x, double z, float size, Quaternionf lean) {
        for (int seg = 0; seg < SpikeDisplay.SEGMENTS.length; seg++) {
            level.addFreshEntity(new SpikeDisplay(level, x, p.getY(), z, lean, size, seg, level.random.nextFloat() * 0.6f - 0.3f));
        }
        BlockState floor = level.getBlockState(p.below());
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, floor), x, p.getY() + 0.1, z, 14, 0.35, 0.05, 0.35, 0.15);
        arcanum.core.Fx.sigil(level, StaffParts.Sigil.STONE_SPIKES, arcanum.core.SigilArt.ACT, new Vec3(x, p.getY() + 0.02, z), Vec3.ZERO, size);
    }

    /**
     * Сегмент каменного шипа — ванильная показная модель блока капельника. Шип — четыре сужающихся сегмента, повёрнутых
     * на 45° (гранёный, как кристалл), с общим наклоном: вырастает из земли за 3 тика, стоит, уходит обратно и пропадает
     * сам. Не сохраняется в мире — после перезапуска не останется. (Плоский крест сталактита при увеличении читался
     * бурыми карточками — п. 4.68.)
     */
    static final class SpikeDisplay extends Display.BlockDisplay {
        static final int RISE = 2, SINK = 16, GONE = 23;
        private final int sink, gone;
        /** Сегменты: ширина, высота и низ над основанием шипа (в долях его размера). */
        static final float[][] SEGMENTS = {{0.8f, 0.6f, 0f}, {0.56f, 0.55f, 0.5f}, {0.34f, 0.5f, 0.95f}, {0.15f, 0.42f, 1.36f}};
        static final float HEIGHT = 1.8f;
        private final Transformation up, down;
        private int age;

        SpikeDisplay(ServerLevel level, double x, double y, double z, Quaternionf lean, float size, int seg, float twist) {
            this(level, x, y, z, lean, size, seg, twist, Blocks.DRIPSTONE_BLOCK.defaultBlockState(), SINK);
        }

        SpikeDisplay(ServerLevel level, double x, double y, double z, Quaternionf lean, float size, int seg, float twist, BlockState block, int sink) {
            super(EntityType.BLOCK_DISPLAY, level);
            this.sink = sink;
            this.gone = sink + GONE - SINK;
            setPos(x, y, z);
            setBlockState(block);
            float[] s = SEGMENTS[seg];
            Quaternionf rot = new Quaternionf(lean).rotateY((float) Math.PI / 4 + twist * seg);
            up = place(rot, lean, s[0] * size, s[1] * size, s[2] * size, -0.18f * size);
            down = place(rot, lean, s[0] * size, s[1] * size, s[2] * size, -HEIGHT * size - 0.3f);
            setTransformation(down);
            setViewRange(0.6f);
        }

        /**
         * Сегмент: куб 0…1, ужатый до (w, h, w), серединой основания — на ось шипа на высоте y0 (ось наклонена lean),
         * основание шипа — в (0, base, 0) от места сущности.
         */
        private static Transformation place(Quaternionf rot, Quaternionf lean, float w, float h, float y0, float base) {
            Vector3f axis = lean.transform(new Vector3f(0, y0, 0));
            Vector3f c = rot.transform(new Vector3f(0.5f * w, 0, 0.5f * w));
            return new Transformation(new Vector3f(axis.x - c.x, base + axis.y - c.y, axis.z - c.z), new Quaternionf(rot),
                    new Vector3f(w, h, w), null);
        }

        @Override
        public void tick() {
            super.tick();
            age++;
            if (age == RISE) move(up, 3);
            else if (age == sink) move(down, 6);
            else if (age >= gone) discard();
        }

        private void move(Transformation to, int ticks) {
            setTransformation(to);
            setTransformationInterpolationDuration(ticks);
            setTransformationInterpolationDelay(0);
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }
    }

    /**
     * п. 4.94: каменный шип для ударов босса (разлом и прыжок Стража Порога) — те же четыре сегмента, но из своих блоков:
     * нижние три — body, острие — tip (у Стража — кристалл аметиста); стоит hold тиков. Вид и урон — у того, кто зовёт.
     */
    public static void raiseSpike(ServerLevel level, double x, double y, double z, float size, BlockState body, BlockState tip, int hold) {
        RandomSource r = level.random;
        Quaternionf lean = new Quaternionf().rotateY(r.nextFloat() * Mth.TWO_PI).rotateX((r.nextFloat() - 0.5f) * 0.4f);
        float twist = r.nextFloat() * 0.6f - 0.3f;
        for (int seg = 0; seg < SpikeDisplay.SEGMENTS.length; seg++) {
            level.addFreshEntity(new SpikeDisplay(level, x, y, z, lean, size, seg, twist, seg == SpikeDisplay.SEGMENTS.length - 1 ? tip : body,
                    SpikeDisplay.RISE + hold));
        }
    }

    // ---------- Воронка (тир 3) ----------

    /**
     * Воронка в точке под прицелом (до 16 блоков, с Точностью — 24; в пустоту — в 10 блоках): 4 секунды тянет врагов,
     * выпавшие предметы и опыт в радиусе 6 (с Расширением — 9), сила тяги растёт с силой печати; в конце схлопывается —
     * 6 × сила урона всем врагам в 2.5 блока. Боссов не сдвигает.
     */
    public static int vortex(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        double range = VORTEX_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1);
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(look.scale(range)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 center;
        if (hit.getType() == HitResult.Type.BLOCK) {
            center = hit.getLocation().subtract(look.scale(0.8));
            if (hit.getDirection() == Direction.UP) center = center.add(0, 1.0, 0);
        } else {
            center = eye.add(look.scale(Math.min(range, 10)));
        }
        double radius = VORTEX_RADIUS + (mods.contains(SigilMod.WIDEN) ? 3 : 0);
        SigilFields.add(level, new Vortex(player.getUUID(), center, radius, power, mods));
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, BlockPos.containing(center), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1f, 0.6f);
        return 1;
    }

    /** Воронка: тянет к центру по сужающейся спирали, раз в 10 тиков продлевает рисунок у клиентов, в конце — схлопывание. */
    static final class Vortex implements SigilFields.Field {
        private final UUID caster;
        final Vec3 center;
        private final double radius;
        private final float power;
        private final List<SigilMod> mods;
        private int tick;

        Vortex(UUID caster, Vec3 center, double radius, float power, List<SigilMod> mods) {
            this.caster = caster;
            this.center = center;
            this.radius = radius;
            this.power = power;
            this.mods = mods;
        }

        @Override
        public boolean tick(ServerLevel level) {
            Entity owner = level.getPlayerByUUID(caster);
            if (tick >= VORTEX_TICKS) {
                collapse(level, owner);
                return false;
            }
            for (Entity e : level.getEntities((Entity) null, new AABB(center, center).inflate(radius), e -> pulled(owner, e))) {
                Vec3 to = center.subtract(e.position().add(0, e.getBbHeight() * 0.5, 0));
                double d = to.length();
                if (d > radius || d < 0.25) continue;
                Vec3 n = to.scale(1 / d);
                Vec3 swirl = new Vec3(-n.z, 0, n.x).scale(0.05);
                double k = (0.07 + 0.13 * (1 - d / radius)) * power;
                e.setDeltaMovement(e.getDeltaMovement().scale(0.75).add(n.scale(k)).add(swirl).add(0, 0.03, 0));
                e.fallDistance = 0;
                e.hurtMarked = true;
            }
            if (tick % 10 == 0) arcanum.core.Fx.sigil(level, StaffParts.Sigil.VORTEX, arcanum.core.SigilArt.ACT, center, Vec3.ZERO, (float) radius);
            if (tick % 20 == 10 && !mods.contains(SigilMod.SILENCE)) {
                level.playSound(null, BlockPos.containing(center), SoundEvents.PORTAL_AMBIENT, SoundSource.PLAYERS, 0.35f, 1.18f);
            }
            tick++;
            return true;
        }

        private boolean pulled(@Nullable Entity owner, Entity e) {
            if (e instanceof ItemEntity || e instanceof ExperienceOrb) return true;
            if (!(e instanceof LivingEntity l) || !foe(owner, l)) return false;
            return !l.getType().is(net.neoforged.neoforge.common.Tags.EntityTypes.BOSSES) && l.getMaxHealth() < 150;
        }

        private void collapse(ServerLevel level, @Nullable Entity owner) {
            DamageSource src = source(level, owner, mods);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(VORTEX_CORE),
                    e -> foe(owner, e) && e.getBoundingBox().getCenter().distanceTo(center) <= VORTEX_CORE + e.getBbWidth() / 2)) {
                e.hurt(src, VORTEX_DAMAGE * power);
                Vec3 out = e.position().subtract(center);
                out = out.lengthSqr() < 1e-4 ? new Vec3(0, 0.5, 0) : out.normalize().scale(0.6).add(0, 0.35, 0);
                e.setDeltaMovement(out);
                e.hurtMarked = true;
            }
            arcanum.core.Fx.sigil(level, StaffParts.Sigil.VORTEX, arcanum.core.SigilArt.END, center, Vec3.ZERO, (float) radius);
            if (!mods.contains(SigilMod.SILENCE)) {
                level.playSound(null, BlockPos.containing(center), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 0.5f);
                level.playSound(null, BlockPos.containing(center), arcanum.core.Reg.sfx("fx.blast"), SoundSource.PLAYERS, 0.4f, 1.15f);
            }
        }
    }
}
