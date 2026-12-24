package arcanum.hive;

import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Пятно мёда (п. 4.125): остаётся от комьев и пике Королевы Улья. Вязнут в нём все, кто ходит по полу (скорость и прыжок —
 * в свойствах блока), улей летает. Через 10–16 секунд высыхает, рукой счищается сразу. Предмета нет.
 */
public class HoneyFilmBlock extends Block {
    public static final MapCodec<HoneyFilmBlock> CODEC = simpleCodec(HoneyFilmBlock::new);
    public static final int LIFE_MIN = 200, LIFE_MAX = 320;
    /** Есть ли пятно с этой стороны: соседние сливаются в одну лужу (п. 4.126). */
    private static final java.util.Map<Direction, net.minecraft.world.level.block.state.properties.BooleanProperty> SIDES =
            net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

    public HoneyFilmBlock(Properties properties) {
        super(properties);
        BlockState s = stateDefinition.any();
        for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(SIDES.get(d), false);
        registerDefaultState(s);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        for (Direction d : Direction.Plane.HORIZONTAL) builder.add(SIDES.get(d));
    }

    /** Положить пятно: только в воздух на крепкий пол. */
    public static boolean place(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false;
        BlockState s = Reg.HONEY_FILM.get().defaultBlockState();
        for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(SIDES.get(d), level.getBlockState(pos.relative(d)).is(s.getBlock()));
        return level.setBlockAndUpdate(pos, s);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide && !old.is(this)) level.scheduleTick(pos, this, LIFE_MIN + level.random.nextInt(LIFE_MAX - LIFE_MIN + 1));
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.removeBlock(pos, false);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(8) == 0)
            level.addParticle(ParticleTypes.LANDING_HONEY, pos.getX() + random.nextDouble(), pos.getY() + 0.08, pos.getZ() + random.nextDouble(), 0, 0, 0);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (dir.getAxis().isHorizontal()) return state.setValue(SIDES.get(dir), neighbor.is(this));
        return dir == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }
}
