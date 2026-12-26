package arcanum.event;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Упавшая звезда (п. 4.142): горячая светит ярко, обжигает и даёт 2–4 звёздных осколка; за несколько минут остывает — тогда
 * осколок в ней один.
 */
public class FallenStarBlock extends Block {
    public static final BooleanProperty HOT = BlockStateProperties.LIT;
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 12, 14);
    /** Остывает случайным тиком с таким шансом: в среднем за шесть минут. */
    private static final int COOL = 5;

    public FallenStarBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(HOT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(HOT);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return state.getValue(HOT);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource r) {
        if (r.nextInt(COOL) == 0) cool(state, level, pos);
    }

    static void cool(BlockState state, ServerLevel level, BlockPos pos) {
        level.setBlock(pos, state.setValue(HOT, false), Block.UPDATE_ALL);
        level.playSound(null, pos, Reg.sfx("block.fallen_star.cool"), SoundSource.BLOCKS, 1f, 1f);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (state.getValue(HOT) && !entity.isSteppingCarefully() && entity instanceof LivingEntity) entity.hurt(level.damageSources().hotFloor(), 1f);
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public PathType getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Mob mob) {
        return state.getValue(HOT) ? PathType.DAMAGE_FIRE : null;
    }
}
