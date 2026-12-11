package arcanum.underside;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Клетка поля Плетения на арене Ткача (19.4): якорь эссенции или узел нити; горит, когда нить связана. */
public class WeaveCellBlock extends Block {
    public static final MapCodec<WeaveCellBlock> CODEC = simpleCodec(WeaveCellBlock::new);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public WeaveCellBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }
}
