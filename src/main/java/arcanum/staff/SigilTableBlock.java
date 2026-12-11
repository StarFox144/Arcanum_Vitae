package arcanum.staff;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Стол печатей (п. 4.68): ПКМ открывает окно, где печати вставляются в посох и вынимаются перетаскиванием, а
 * активная выбирается правым щелчком. Посох в главной руке при открытии сам ложится на стол. Свой инвентарь стол не
 * хранит — как верстак: при закрытии посох и гнёзда возвращаются игроку.
 */
public class SigilTableBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<SigilTableBlock> CODEC = simpleCodec(SigilTableBlock::new);
    private static final Component TITLE = Component.translatable("container.arcanum.sigil_table");
    /** Каменная столешница на ножке и стойка посоха над ней. */
    private static final VoxelShape SHAPE = Shapes.or(box(2, 0, 2, 14, 3, 14), box(5, 3, 5, 11, 10, 11), box(0, 10, 0, 16, 13, 16));

    public SigilTableBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) open(sp, pos, -1);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** С посохом в руке — открыть стол и сразу положить посох на него. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof StaffItem) || hand != InteractionHand.MAIN_HAND) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && player instanceof ServerPlayer sp) open(sp, pos, sp.getInventory().selected);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Открыть стол; handSlot ≥ 0 — посох из этого слота хотбара сразу ложится на стол. */
    public static void open(ServerPlayer player, BlockPos pos, int handSlot) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new SigilTableMenu(id, inv,
                net.minecraft.world.inventory.ContainerLevelAccess.create(p.level(), pos)), TITLE));
        if (handSlot >= 0 && player.containerMenu instanceof SigilTableMenu menu) menu.takeFromHand(handSlot);
    }
}
