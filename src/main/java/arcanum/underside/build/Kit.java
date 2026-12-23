package arcanum.underside.build;

import arcanum.underside.logic.BuildMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Кисть построек Изнанки (п. 4.100): план в своих координатах (фасад — к −z, пол — y 0), поворот на четверти
 * и обрезка по коробке чанка. Состояния блоков задаются в плане и поворачиваются вместе с ним; заборы, стены,
 * стёкла и ступени помечаются на доводку формы, когда чанк дособерётся (соседи могут быть в соседнем чанке).
 */
public final class Kit {
    public final WorldGenLevel level;
    private final BoundingBox box;
    private final BlockPos origin;
    private final int rot;
    private final Rotation rotation;
    public final long seed;

    public Kit(WorldGenLevel level, BoundingBox box, BlockPos origin, int rot, long seed) {
        this.level = level;
        this.box = box;
        this.origin = origin;
        this.rot = Math.floorMod(rot, 4);
        this.rotation = Rotation.values()[this.rot];
        this.seed = seed;
    }

    /** Мировая точка клетки плана. */
    public BlockPos at(int x, int y, int z) {
        int[] r = BuildMath.rotate(x, z, rot);
        return origin.offset(r[0], y, r[1]);
    }

    public boolean inside(int x, int y, int z) {
        return box.isInside(at(x, y, z));
    }

    /** Не дальше margin блоков (по горизонтали) от своей коробки. */
    public boolean near(int x, int y, int z, int margin) {
        BlockPos p = at(x, y, z);
        return p.getX() >= box.minX() - margin && p.getX() <= box.maxX() + margin && p.getZ() >= box.minZ() - margin && p.getZ() <= box.maxZ() + margin;
    }

    public BlockState get(int x, int y, int z) {
        return level.getBlockState(at(x, y, z));
    }

    /** Поставить блок плана (состояние — в осях плана). */
    public void set(int x, int y, int z, BlockState state) {
        BlockPos p = at(x, y, z);
        if (!box.isInside(p)) return;
        BlockState s = state.rotate(rotation);
        level.setBlock(p, s, 2);
        Block b = s.getBlock();
        if (b instanceof CrossCollisionBlock || b instanceof WallBlock || b instanceof StairBlock) level.getChunk(p).markPosForPostprocessing(p);
    }

    public void set(int x, int y, int z, Block block) {
        set(x, y, z, block.defaultBlockState());
    }

    public void fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) set(x, y, z, s);
    }

    public void fill(int x0, int y0, int z0, int x1, int y1, int z1, Block b) {
        fill(x0, y0, z0, x1, y1, z1, b.defaultBlockState());
    }

    /** Расчистить объём (листва деревьев, трава, верх скал) — только непустые клетки. */
    public void clear(int x0, int y0, int z0, int x1, int y1, int z1) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++)
                for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                    BlockPos p = at(x, y, z);
                    if (box.isInside(p) && !level.getBlockState(p).isAir()) level.setBlock(p, air, 2);
                }
    }

    /**
     * Фундамент под клеткой (x, z): от y −1 вниз, пока пусто, но не глубже depth — если остров ушёл из-под
     * постройки, снизу остаётся каменное «подбрюшье».
     */
    public void foundation(int x, int z, int depth, BlockState fill) {
        for (int y = -1; y >= -depth; y--) {
            BlockState s = get(x, y, z);
            if (!s.isAir() && !s.canBeReplaced() && s.getFluidState().isEmpty()) return;
            set(x, y, z, fill);
        }
    }

    /** Фундамент под прямоугольником плана: к краям мельче (круглое «подбрюшье»). */
    public void plinth(int x0, int z0, int x1, int z1, int depth, BlockState fill) {
        double cx = (x0 + x1) / 2.0, cz = (z0 + z1) / 2.0, r = Math.hypot(Math.abs(x1 - x0) / 2.0, Math.abs(z1 - z0) / 2.0) + 0.5;
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++)
                foundation(x, z, BuildMath.plinthDepth(Math.hypot(x - cx, z - cz), r, depth), fill);
    }

    /** Направление плана → состояние в осях плана (поворот сделает set). */
    public static BlockState stairs(Block b, Direction facing, boolean upsideDown) {
        return b.defaultBlockState().setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, upsideDown ? Half.TOP : Half.BOTTOM);
    }

    public static BlockState slab(Block b, boolean top) {
        return b.defaultBlockState().setValue(SlabBlock.TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
    }

    public static BlockState hanging(Block lantern) {
        BlockState s = lantern.defaultBlockState();
        return s.hasProperty(LanternBlock.HANGING) ? s.setValue(LanternBlock.HANGING, true) : s;
    }

    public static BlockState fire(Block campfire) {
        BlockState s = campfire.defaultBlockState();
        return s.hasProperty(CampfireBlock.LIT) ? s.setValue(CampfireBlock.LIT, true).setValue(CampfireBlock.SIGNAL_FIRE, false) : s;
    }

    public static BlockState facing(Block b, Direction d) {
        BlockState s = b.defaultBlockState();
        if (s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return s.setValue(BlockStateProperties.HORIZONTAL_FACING, d);
        if (s.hasProperty(BlockStateProperties.FACING)) return s.setValue(BlockStateProperties.FACING, d);
        return s;
    }

    /** Дверь (две половины) в клетке (x, y..y+1, z), лицом в facing. */
    public void door(int x, int y, int z, Block door, Direction facing) {
        BlockState s = door.defaultBlockState().setValue(DoorBlock.FACING, facing);
        set(x, y, z, s.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(x, y + 1, z, s.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    /** Знамя на стене: висит на блоке за ним (по ходу facing назад). */
    public void banner(int x, int y, int z, Block wallBanner, Direction facing) {
        if (wallBanner instanceof WallBannerBlock) set(x, y, z, wallBanner.defaultBlockState().setValue(WallBannerBlock.FACING, facing));
    }

    /** Сундук с добычей; лицом в facing. */
    public void chest(int x, int y, int z, Direction facing, ResourceKey<LootTable> loot, RandomSource random) {
        BlockPos p = at(x, y, z);
        if (!box.isInside(p)) return;
        set(x, y, z, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
        RandomizableContainer.setBlockEntityLootTable(level, random, p, loot);
    }

    /** Бочка с добычей (стоит торцом вверх). */
    public void barrel(int x, int y, int z, ResourceKey<LootTable> loot, RandomSource random) {
        BlockPos p = at(x, y, z);
        if (!box.isInside(p)) return;
        set(x, y, z, Blocks.BARREL.defaultBlockState());
        if (loot != null) RandomizableContainer.setBlockEntityLootTable(level, random, p, loot);
    }

    /**
     * Конус кровли: по кругу радиуса r (центр (cx, cz)) — ступени лицом к середине, слой за слоем вверх от y0,
     * пока круг не сойдётся; на вершине — блок кровли и шпиль. Изнутри конус пустой (видно из верхней комнаты).
     */
    public void cone(int cx, int y0, int cz, double r, Palette p, boolean spire) {
        int y = y0;
        for (double rr = r; rr >= 0.6; rr -= 1.0, y++) {
            int ri = (int) Math.ceil(rr);
            for (int x = -ri; x <= ri; x++)
                for (int z = -ri; z <= ri; z++) {
                    double d = Math.sqrt(x * x + z * z);
                    if (d > rr + 0.35 || d <= rr - 1.25) continue;
                    Direction in = Math.abs(x) >= Math.abs(z) ? (x > 0 ? Direction.WEST : Direction.EAST) : (z > 0 ? Direction.NORTH : Direction.SOUTH);
                    set(cx + x, y, cz + z, stairs(p.roofStairs.get(), in, false));
                }
        }
        set(cx, y, cz, p.roof.get());
        if (spire) {
            set(cx, y + 1, cz, p.fence.get());
            set(cx, y + 2, cz, p.fence.get());
            set(cx, y + 3, cz, Blocks.END_ROD.defaultBlockState());
        }
    }

    /** Псевдослучайность клетки плана (одинакова во всех чанках). */
    public double noise(int x, int y, int z) {
        BlockPos p = at(x, y, z);
        return BuildMath.hash01(seed, p.getX(), p.getY(), p.getZ());
    }
}
