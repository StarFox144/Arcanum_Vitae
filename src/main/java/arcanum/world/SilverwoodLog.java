package arcanum.world;

import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;

/**
 * Бревно и древесина Серебрянника (раздел 17.2): топор снимает серебристую кору, ось сохраняется.
 * Горючесть всех блоков дерева задаётся в {@code Silverwood.setup}.
 */
public class SilverwoodLog extends RotatedPillarBlock {
    public static final MapCodec<SilverwoodLog> CODEC = simpleCodec(SilverwoodLog::new);

    public SilverwoodLog(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends RotatedPillarBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockState getToolModifiedState(BlockState state, UseOnContext context, ItemAbility ability, boolean simulate) {
        if (ability != ItemAbilities.AXE_STRIP) return super.getToolModifiedState(state, context, ability, simulate);
        Block stripped = this == Reg.SILVERWOOD_LOG.get() ? Reg.STRIPPED_SILVERWOOD_LOG.get()
                : this == Reg.SILVERWOOD_WOOD.get() ? Reg.STRIPPED_SILVERWOOD_WOOD.get() : null;
        return stripped == null ? null : stripped.defaultBlockState().setValue(AXIS, state.getValue(AXIS));
    }
}
