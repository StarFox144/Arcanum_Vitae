package arcanum.abyss;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Общее у воронки, нити, печати и алтаря Бездны: не ломаются, картинку рисует клиент ({@link AbyssMarkBlockEntity}). */
public class AbyssMarkBlock extends BaseEntityBlock {
    public static final MapCodec<AbyssMarkBlock> CODEC = simpleCodec(AbyssMarkBlock::new);

    public AbyssMarkBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AbyssMarkBlockEntity(pos, state);
    }
}
