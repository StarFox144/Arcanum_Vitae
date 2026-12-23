package arcanum.underside.flora;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Вуаль-корни (п. 4.99): свисают с низа островов и с листвы вуальника. Нижний блок плети — светящийся кончик
 * ({@code tip}); плеть держится, пока над ней крепкая грань, листва или другая плеть.
 */
public class VeilRootsBlock extends Block {
    public static final MapCodec<VeilRootsBlock> CODEC = simpleCodec(VeilRootsBlock::new);
    public static final BooleanProperty TIP = BooleanProperty.create("tip");
    private static final VoxelShape BODY = Block.box(3, 0, 3, 13, 16, 13);
    private static final VoxelShape END = Block.box(4, 5, 4, 12, 16, 12);

    public VeilRootsBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(TIP, true));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(TIP);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(TIP) ? END : BODY;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos up = pos.above();
        BlockState above = level.getBlockState(up);
        return above.is(this) || above.is(BlockTags.LEAVES) || above.isFaceSturdy(level, up, Direction.DOWN);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState below = context.getLevel().getBlockState(context.getClickedPos().below());
        return defaultBlockState().setValue(TIP, !below.is(this));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (dir == Direction.UP && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
        if (dir == Direction.DOWN) return state.setValue(TIP, !other.is(this));
        return state;
    }

    /** С кончика изредка срывается светящаяся пылинка. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(TIP) || random.nextInt(18) != 0) return;
        level.addParticle(arcanum.core.Fx.mote(0x7FD0FF, 0.8f), pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, 0, -0.01, 0);
    }
}
