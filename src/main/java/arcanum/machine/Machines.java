package arcanum.machine;

import arcanum.core.Reg;
import arcanum.logistics.EssenceHandler;
import arcanum.logistics.Suction;
import arcanum.machine.logic.MachineMath;
import arcanum.staff.EtherStore;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.jetbrains.annotations.Nullable;

/** Общее для больших машин (п. 4.132): касания, заряд посохом, входы для воронок и трубок. */
public final class Machines {
    private Machines() {}

    /** Машина, которой принадлежит клетка: сам хозяин или невидимая часть. */
    @Nullable
    public static MachineBlockEntity at(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.is(Reg.MACHINE_PART.get())) pos = MachinePartBlock.master(s, pos);
        return level.getBlockEntity(pos) instanceof MachineBlockEntity be ? be : null;
    }

    /** Для Монокля: любая клетка машины — это вся машина. */
    public static BlockState whole(BlockGetter level, BlockPos pos, BlockState s) {
        return s.is(Reg.MACHINE_PART.get()) ? level.getBlockState(MachinePartBlock.master(s, pos)) : s;
    }

    static ItemInteractionResult useItem(ItemStack stack, Level level, BlockPos pos, Player player) {
        if (BlueprintItem.of(stack) != null && level.getBlockEntity(pos) instanceof AssemblyStandBlockEntity stand) {
            if (player instanceof ServerPlayer sp) swap(sp, stand, stack);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!(stack.getItem() instanceof StaffItem) || !(level.getBlockEntity(pos) instanceof MachineBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer sp) pour(sp, be, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Чертёж из руки ложится на пюпитр, прежний возвращается. */
    private static void swap(ServerPlayer player, AssemblyStandBlockEntity stand, ItemStack stack) {
        ItemStack old = stand.plan().getStackInSlot(0).copy();
        stand.plan().setStackInSlot(0, stack.copyWithCount(1));
        stack.consume(1, player);
        if (!old.isEmpty() && !player.getInventory().add(old)) player.drop(old, false);
        player.level().playSound(null, stand.getBlockPos(), SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.8f, 0.9f);
        player.displayClientMessage(Component.translatable("message.arcanum.machine.plan", stack.getItem().getName(stand.plan().getStackInSlot(0))), true);
    }

    static InteractionResult use(Level level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof MachineBlockEntity be)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) sp.openMenu(be, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void pour(ServerPlayer player, MachineBlockEntity be, ItemStack staff) {
        boolean free = player.getAbilities().instabuild;
        float room = MachineMath.CAPACITY - be.ether(), take = free ? room : Math.min(EtherStore.ether(staff), room);
        if (take >= 0.5f) {
            if (!free) EtherStore.set(staff, EtherStore.ether(staff) - take);
            be.add(take);
            player.level().playSound(null, be.getBlockPos(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.7f + 0.5f * be.ether() / MachineMath.CAPACITY);
        }
        player.displayClientMessage(Component.translatable("message.arcanum.machine.ether", (int) be.ether(), (int) MachineMath.CAPACITY), true);
    }

    /** Разбудить трубки вокруг всей машины: её тяга изменилась. */
    static void wake(MachineBlockEntity be) {
        Level level = be.getLevel();
        if (level == null || level.isClientSide) return;
        Direction f = be.facing();
        for (int y = 0; y < be.kind().height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
            if (x != 0 || z != 1) Suction.wakeAround(level, MachineKind.cell(be.getBlockPos(), f, x, y, z));
    }

    public static void register(RegisterCapabilitiesEvent event) {
        for (var type : java.util.List.of(Reg.MILLSTONES_BE.get(), Reg.ETHER_FURNACE_BE.get(), Reg.ASSEMBLY_STAND_BE.get(), Reg.ORE_CALLER_BE.get(), Reg.RUNE_REAPER_BE.get())) {
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, type, (be, side) -> be.io());
            event.registerBlockEntity(EssenceHandler.BLOCK, type, (be, side) -> be);
        }
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Reg.MACHINE_PART_BE.get(), (be, side) -> be.machine() == null ? null : be.machine().io());
        event.registerBlockEntity(EssenceHandler.BLOCK, Reg.MACHINE_PART_BE.get(), (be, side) -> be.machine());
    }
}
