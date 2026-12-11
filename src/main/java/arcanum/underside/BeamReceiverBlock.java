package arcanum.underside;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Приёмник «Зеркального зала»: кристалл в стене; загорается, когда в него приходит луч Светоча. */
public class BeamReceiverBlock extends Block {
    public static final MapCodec<BeamReceiverBlock> CODEC = simpleCodec(BeamReceiverBlock::new);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public BeamReceiverBlock(Properties properties) {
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
