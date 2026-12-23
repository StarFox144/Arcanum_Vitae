package arcanum.familiar;

import arcanum.mob.EtherMoth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Свет приручённого мотылька (п. 4.121): невидимый блок света там, где он летит. Мотылёк переносит его за собой, а
 * оставшийся без хозяина гаснет сам — по запланированному тику.
 */
public class MothLightBlock extends Block {
    public static final int CHECK = 30;
    /** Дальше стольких блоков от мотылька свет переставляется. */
    public static final double REACH = 2.2;

    public MothLightBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void onPlace(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, BlockState old, boolean moved) {
        level.scheduleTick(pos, this, CHECK);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getEntitiesOfClass(EtherMoth.class, new AABB(pos).inflate(REACH + 1), m -> m.isAlive() && pos.equals(m.lightPos())).isEmpty())
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        else level.scheduleTick(pos, this, CHECK);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1f;
    }
}
