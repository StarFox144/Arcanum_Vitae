package arcanum.angling;

import arcanum.core.Reg;
import arcanum.decor.ShowBlockEntity;
import com.mojang.serialization.MapCodec;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** Аквариум (п. 4.146): до трёх дивных рыб, соседние срастаются в один большой. */
public class AquariumBlock extends BaseEntityBlock implements ShowBlockEntity.Shows {
    public static final MapCodec<AquariumBlock> CODEC = simpleCodec(AquariumBlock::new);
    /** С какой стороны вода продолжается в соседнем аквариуме. */
    public static final Map<Direction, BooleanProperty> JOINED = PipeBlock.PROPERTY_BY_DIRECTION;
    public static final int FISH = 3;

    public AquariumBlock(Properties p) {
        super(p);
        BlockState s = stateDefinition.any();
        for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(JOINED.get(d), false);
        registerDefaultState(s);
    }

    @Override
    protected MapCodec<AquariumBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        for (Direction d : Direction.Plane.HORIZONTAL) b.add(JOINED.get(d));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState();
        for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(JOINED.get(d), ctx.getLevel().getBlockState(ctx.getClickedPos().relative(d)).is(this));
        return s;
    }

    @Override
    protected BlockState updateShape(BlockState s, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
        return dir.getAxis().isHorizontal() ? s.setValue(JOINED.get(dir), other.is(this)) : s;
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        BlockState out = s;
        for (Direction d : Direction.Plane.HORIZONTAL) out = out.setValue(JOINED.get(r.rotate(d)), s.getValue(JOINED.get(d)));
        return out;
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        BlockState out = s;
        for (Direction d : Direction.Plane.HORIZONTAL) out = out.setValue(JOINED.get(m.mirror(d)), s.getValue(JOINED.get(d)));
        return out;
    }

    @Override
    public int slots() {
        return FISH;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShowBlockEntity(pos, state);
    }

    /** Рыбу — внутрь, если есть место. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player p, InteractionHand hand, BlockHitResult hit) {
        if (stack.is(asItem())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (!(stack.getItem() instanceof FishItem) || !p.mayBuild() || !(level.getBlockEntity(pos) instanceof ShowBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        for (int i = 0; i < FISH; i++)
            if (be.item(i).isEmpty()) {
                be.swap(i, p, stack);
                if (!level.isClientSide) level.playSound(null, pos, SoundEvents.BUCKET_EMPTY_FISH, SoundSource.BLOCKS, 0.7f, 1.1f);
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        if (!level.isClientSide) p.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.aquarium.full"), true);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Пустой рукой — забрать последнюю. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player p, BlockHitResult hit) {
        if (!p.mayBuild() || !(level.getBlockEntity(pos) instanceof ShowBlockEntity be)) return InteractionResult.PASS;
        for (int i = FISH - 1; i >= 0; i--)
            if (!be.item(i).isEmpty()) {
                be.swap(i, p, ItemStack.EMPTY);
                if (!level.isClientSide) level.playSound(null, pos, SoundEvents.BUCKET_FILL_FISH, SoundSource.BLOCKS, 0.7f, 1.1f);
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        return InteractionResult.PASS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!state.is(now.getBlock()) && level.getBlockEntity(pos) instanceof ShowBlockEntity be) {
            Containers.dropContents(level, pos, be.items());
            level.updateNeighbourForOutputSignal(pos, this);
        }
        super.onRemove(state, level, pos, now, moved);
    }

    /** Между сросшимися аквариумами граней нет. */
    @Override
    protected boolean skipRendering(BlockState state, BlockState other, Direction dir) {
        return dir.getAxis().isHorizontal() && other.is(this) || super.skipRendering(state, other, dir);
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1f;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof ShowBlockEntity be ? be.filled() * 5 : 0;
    }
}
