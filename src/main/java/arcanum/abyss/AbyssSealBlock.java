package arcanum.abyss;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Печать Бездны (п. 4.145): держит люк этажа. Подойди — проснётся и выпустит стражу; одолел всех — ломается. */
public class AbyssSealBlock extends AbyssMarkBlock {
    public enum Mood implements StringRepresentable {
        SLEEPING, ACTIVE, BROKEN;

        @Override
        public String getSerializedName() {
            return name().toLowerCase();
        }
    }

    public static final EnumProperty<Mood> MOOD = EnumProperty.create("mood", Mood.class);
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 14, 13), RUBBLE = Block.box(2, 0, 2, 14, 3, 14);

    public AbyssSealBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(MOOD, Mood.SLEEPING));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MOOD);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MOOD) == Mood.BROKEN ? RUBBLE : SHAPE;
    }

    static void set(ServerLevel level, BlockPos pos, Mood mood) {
        BlockState s = level.getBlockState(pos);
        if (s.is(Reg.ABYSS_SEAL.get())) level.setBlock(pos, s.setValue(MOOD, mood), 3);
    }
}
