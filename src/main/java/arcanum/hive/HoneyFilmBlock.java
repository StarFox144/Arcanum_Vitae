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
    /** Высота слоя: у соседних пятен разная — картинка шире клетки, и слои не спорят друг с другом. */
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty LAYER =
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("layer", 0, 3);
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

    public HoneyFilmBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LAYER, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LAYER);
    }

    /** Положить пятно: только в воздух на крепкий пол. */
    public static boolean place(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false;
        return level.setBlockAndUpdate(pos, Reg.HONEY_FILM.get().defaultBlockState().setValue(LAYER, (pos.getX() & 1) + 2 * (pos.getZ() & 1)));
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
        return dir == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }
}
