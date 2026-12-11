package arcanum.staff;

import arcanum.aura.ChunkAura;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.staff.logic.SigilMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Фокус-кузня (8.3, тир 3): печать + кристалл эссенции модификатора + 20 эфира ауры чанка → модификатор на печати.
 * На одну печать — до 3 (действуют в посохе столько, сколько у него слотов: 2 + бонус навершия).
 */
public class FocusForgeBlockEntity extends BlockEntity implements MenuProvider {
    public static final int SIGIL = 0, CRYSTAL = 1;

    private final ItemStackHandler items = new ItemStackHandler(2) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == SIGIL ? stack.getItem() instanceof SigilItem : stack.getItem() instanceof EssenceCrystalItem;
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == SIGIL ? 1 : 64;
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    public FocusForgeBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.FOCUS_FORGE_BE.get(), pos, state);
    }

    public ItemStackHandler items() {
        return items;
    }

    public enum Result { OK, NO_SIGIL, WRONG_CRYSTAL, REFUSED, NO_ETHER }

    /** Кристалл какой эссенции нужен модификатору. */
    public static ResourceLocation essenceFor(SigilMod mod) {
        return arcanum.ArcanumMod.rl(mod.essence);
    }

    /** Проверка без побочных эффектов: подходит ли сейчас этот модификатор (используют и сервер, и окно). */
    public static Result check(ItemStack sigil, ItemStack crystal, SigilMod mod) {
        if (!(sigil.getItem() instanceof SigilItem item)) return Result.NO_SIGIL;
        if (SigilMath.check(SigilItem.mods(sigil), mod, item.sigil().id) != SigilMath.Refusal.NONE) return Result.REFUSED;
        ResourceLocation e = EssenceCrystalItem.essenceOf(crystal);
        if (crystal.isEmpty() || e == null || !e.equals(essenceFor(mod))) return Result.WRONG_CRYSTAL;
        return Result.OK;
    }

    /** Наложить модификатор: тратит кристалл и 20 эфира ауры. */
    public Result apply(Player player, SigilMod mod) {
        ItemStack sigil = items.getStackInSlot(SIGIL);
        ItemStack crystal = items.getStackInSlot(CRYSTAL);
        Result r = check(sigil, crystal, mod);
        if (r == Result.OK && level != null && ChunkAura.get(level, worldPosition).ether() + 1e-4f < SigilMath.FORGE_ETHER) r = Result.NO_ETHER;
        if (r != Result.OK) {
            player.displayClientMessage(Component.translatable("message.arcanum.forge." + r.name().toLowerCase()), true);
            return r;
        }
        ChunkAura.drain(level, worldPosition, SigilMath.FORGE_ETHER);
        ItemStack out = sigil.copy();
        List<SigilMod> mods = new ArrayList<>(SigilItem.mods(out));
        mods.add(mod);
        SigilItem.setMods(out, mods);
        items.setStackInSlot(SIGIL, out);
        items.extractItem(CRYSTAL, 1, false);
        if (level instanceof ServerLevel server) {
            server.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1.2, worldPosition.getZ() + 0.5,
                    24, 0.3, 0.3, 0.3, 0.6);
            server.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.focus_forge.imbue"), SoundSource.BLOCKS, 1f, 1.3f);
            arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.CRAFT, net.minecraft.world.phys.Vec3.atCenterOf(worldPosition).add(0, 0.45, 0), 0xF0CC5A, 1f);
        }
        return r;
    }

    /** Снять все модификаторы (кристаллы не возвращаются). */
    public void clearMods() {
        ItemStack sigil = items.getStackInSlot(SIGIL);
        if (sigil.isEmpty()) return;
        ItemStack out = sigil.copy();
        SigilItem.setMods(out, List.of());
        items.setStackInSlot(SIGIL, out);
        if (level != null) level.playSound(null, worldPosition, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.8f, 1.1f);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Items", items.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Items")) items.deserializeNBT(registries, tag.getCompound("Items"));
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.arcanum.focus_forge");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new FocusForgeMenu(id, inventory, this);
    }
}
