package arcanum.event;

import arcanum.ArcanumMod;
import arcanum.core.Config;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import arcanum.tower.TowerHeartBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Звездопад (п. 4.142): небо чертят звёзды, и время от времени одна долетает до земли недалеко от игрока. Звезда выбивает
 * кратер — только в природной земле, не у построек и не у проснувшейся башни — и остывает в нём, пока её не забрали.
 */
public final class Starfall {
    private Starfall() {}

    /** Что звезда вправе выбить и рядом с чем вообще упасть. */
    public static final TagKey<Block> GROUND = TagKey.create(Registries.BLOCK, ArcanumMod.rl("star_crater"));
    /** Ближе к проснувшейся башне звёзды не падают. */
    private static final int TOWER = 40;
    private static final float DAMAGE = 8f;

    static void tick(ServerLevel level, WorldEvents w, long age) {
        if (age < EventMath.FADE) return;
        RandomSource r = level.random;
        for (ServerPlayer p : List.copyOf(level.players())) {
            if (p.isSpectator()) continue;
            int left = w.stars.getOrDefault(p.getUUID(), EventMath.STAR_MIN / 3) - 1;
            if (left <= 0) {
                BlockPos at = spot(level, p.blockPosition(), r);
                if (at != null) launch(level, at, r);
                left = at == null ? 40 : EventMath.STAR_MIN + r.nextInt(EventMath.STAR_MAX - EventMath.STAR_MIN);
            }
            w.stars.put(p.getUUID(), left);
        }
    }

    /** Место для звезды вокруг around: верхний блок природной земли; null — вокруг постройки, вода или скалы. */
    @Nullable
    public static BlockPos spot(ServerLevel level, BlockPos around, RandomSource r) {
        for (int i = 0; i < 16; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = EventMath.STAR_NEAR + r.nextDouble() * (EventMath.STAR_FAR - EventMath.STAR_NEAR);
            BlockPos c = around.offset((int) (Math.cos(a) * d), 0, (int) (Math.sin(a) * d));
            if (!level.hasChunksAt(c.offset(-8, 0, -8), c.offset(8, 0, 8))) continue;
            BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c).below();
            if (Math.abs(at.getY() - around.getY()) <= 32 && fits(level, at)) return at;
        }
        return null;
    }

    /** Вся земля под кратером природная, без воды, строений и ящиков; рядом нет проснувшейся башни. */
    public static boolean fits(ServerLevel level, BlockPos at) {
        if (TowerHeartBlockEntity.near(level, at, TOWER) != null) return false;
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++) {
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.offset(x, 0, z)).below();
                if (Math.abs(top.getY() - at.getY()) > 4 || !level.getBlockState(top).is(GROUND) || !level.getFluidState(top.above()).isEmpty()) return false;
            }
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-6, -4, -6), at.offset(6, 6, 6))) if (level.getBlockEntity(p) != null) return false;
        return true;
    }

    public static FallingStar launch(ServerLevel level, BlockPos at, RandomSource r) {
        FallingStar star = FallingStar.create(level, at, r.nextDouble() * Mth.TWO_PI);
        level.addFreshEntity(star);
        level.playSound(null, at, Reg.sfx("event.starfall.whistle"), SoundSource.WEATHER, 5f, 0.9f + r.nextFloat() * 0.2f);
        return star;
    }

    /** Звезда долетела: кратер и сама она на дне. */
    public static void land(ServerLevel level, BlockPos at) {
        Vec3 mid = Vec3.atCenterOf(at);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(mid, mid).inflate(4.5)))
            if (e.position().distanceTo(mid) <= 5) e.hurt(level.damageSources().explosion(null, null), DAMAGE);
        BlockPos bottom = at;
        if (Config.STAR_CRATERS.get() && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING) && fits(level, at)) bottom = crater(level, at);
        BlockPos star = bottom.above();
        if (level.getBlockState(star).canBeReplaced()) level.setBlock(star, Reg.FALLEN_STAR.get().defaultBlockState(), Block.UPDATE_ALL);
        Vec3 fx = Vec3.atBottomCenterOf(star);
        Fx.send(level, Fx.Kind.STAR_FALL, fx, 0xFFE9B8, 1f);
        level.playSound(null, star, Reg.sfx("event.starfall.impact"), SoundSource.WEATHER, 4f, 0.9f + level.random.nextFloat() * 0.2f);
    }

    /** Выбить чашу; возвращает блок дна посередине. */
    static BlockPos crater(ServerLevel level, BlockPos at) {
        RandomSource r = level.random;
        BlockPos bottom = at.below((int) Math.ceil(EventMath.CRATER_DEPTH) - 1);
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++) {
                double d = Math.sqrt(x * x + z * z);
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.offset(x, 0, z)).below();
                int deep = EventMath.crater(d, r.nextDouble());
                if (deep == 0) { // опалённый край
                    if (d < EventMath.CRATER_R + 1.4 && r.nextInt(3) > 0 && level.getBlockState(top).is(GROUND)) {
                        clearPlant(level, top.above());
                        level.setBlock(top, (r.nextInt(3) == 0 ? Blocks.TUFF : Blocks.COARSE_DIRT).defaultBlockState(), Block.UPDATE_ALL);
                    }
                    continue;
                }
                int floor = Math.min(top.getY(), at.getY()) - deep;
                for (int y = top.getY() + 1; y > floor; y--) {
                    BlockPos p = new BlockPos(at.getX() + x, y, at.getZ() + z);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir() || !s.is(GROUND) && !s.canBeReplaced() && !s.is(BlockTags.FLOWERS)) continue;
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                BlockPos p = new BlockPos(at.getX() + x, floor, at.getZ() + z);
                int n = r.nextInt(10);
                if (level.getBlockState(p).is(GROUND) || level.getBlockState(p).isAir())
                    level.setBlock(p, (d < 1.6 && n < 3 ? Blocks.MAGMA_BLOCK : n < 5 ? Blocks.BLACKSTONE : n < 8 ? Blocks.SMOOTH_BASALT : Blocks.TUFF).defaultBlockState(), Block.UPDATE_ALL);
                if (x == 0 && z == 0) bottom = p;
            }
        return bottom;
    }

    private static void clearPlant(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).isAir() && level.getBlockState(p).canBeReplaced()) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }
}
