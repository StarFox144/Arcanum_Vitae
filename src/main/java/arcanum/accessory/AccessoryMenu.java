package arcanum.accessory;

import arcanum.core.Reg;
import com.mojang.datafixers.util.Pair;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.neoforge.items.SlotItemHandler;

/**
 * Вкладка «Аксессуары» (п. 4.63): как экран инвентаря, только вместо сетки крафта — четыре гнезда аксессуаров.
 * Слоты: 0–3 — гнёзда, 4–7 — броня, 8–34 — рюкзак, 35–43 — панель, 44 — вторая рука. Координаты — как у ванильного
 * InventoryMenu, гнёзда стоят на месте сетки 2×2.
 */
public class AccessoryMenu extends AbstractContainerMenu {
    public static final int ACC = 0, ARMOR = 4, MAIN = 8, HOTBAR = 35, OFFHAND = 44, END = 45;
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final ResourceLocation[] ARMOR_ICONS = {InventoryMenu.EMPTY_ARMOR_SLOT_HELMET, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
            InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS};

    public AccessoryMenu(int id, Inventory inv, RegistryFriendlyByteBuf ignored) {
        this(id, inv);
    }

    public AccessoryMenu(int id, Inventory inv) {
        super(Reg.ACCESSORY_MENU.get(), id);
        Player owner = inv.player;
        Accessories.Handler acc = Accessories.of(owner);
        for (int i = 0; i < Accessories.SLOTS.size(); i++) {
            addSlot(new AccessorySlot(acc, i, 98 + (i % 2) * 18, 18 + (i / 2) * 18));
        }
        for (int k = 0; k < 4; k++) addSlot(new Armor(inv, owner, ARMOR_SLOTS[k], 39 - k, 8, 8 + k * 18, ARMOR_ICONS[k]));
        for (int l = 0; l < 3; l++) for (int j = 0; j < 9; j++) addSlot(new Slot(inv, j + (l + 1) * 9, 8 + j * 18, 84 + l * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 8 + i * 18, 142));
        addSlot(new Slot(inv, 40, 77, 62) {
            @Override
            public void setByPlayer(ItemStack now, ItemStack was) {
                owner.onEquipItem(EquipmentSlot.OFFHAND, was, now);
                super.setByPlayer(now, was);
            }

            @Override
            public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                return Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD);
            }
        });
    }

    /** Гнездо аксессуара: принимает только свой вид (тег), по одному предмету. */
    public static final class AccessorySlot extends SlotItemHandler {
        public final Accessories.Kind kind;

        AccessorySlot(Accessories.Handler h, int index, int x, int y) {
            super(h, index, x, y);
            kind = Accessories.SLOTS.get(index);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    /** Слот брони — как ванильный ArmorSlot (тот закрыт в своём пакете). */
    static final class Armor extends Slot {
        private final Player owner;
        private final EquipmentSlot slot;
        private final ResourceLocation icon;

        Armor(Inventory inv, Player owner, EquipmentSlot slot, int index, int x, int y, ResourceLocation icon) {
            super(inv, index, x, y);
            this.owner = owner;
            this.slot = slot;
            this.icon = icon;
        }

        @Override
        public void setByPlayer(ItemStack now, ItemStack was) {
            owner.onEquipItem(slot, was, now);
            super.setByPlayer(now, was);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.canEquip(slot, owner);
        }

        @Override
        public boolean mayPickup(Player player) {
            ItemStack stack = getItem();
            return (stack.isEmpty() || player.isCreative() || !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE))
                    && super.mayPickup(player);
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return Pair.of(InventoryMenu.BLOCK_ATLAS, icon);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        EquipmentSlot equip = player.getEquipmentSlotForItem(copy);
        if (index < MAIN || index == OFFHAND) {
            // из гнёзд, брони и второй руки — в рюкзак и панель
            if (!moveItemStackTo(stack, MAIN, OFFHAND, false)) return ItemStack.EMPTY;
        } else if (Accessories.isAccessory(stack) && moveToAccessory(stack)) {
            // надето
        } else if (equip.getType() == EquipmentSlot.Type.HUMANOID_ARMOR && !slots.get(ARMOR + 3 - equip.getIndex()).hasItem()) {
            int at = ARMOR + 3 - equip.getIndex();
            if (!moveItemStackTo(stack, at, at + 1, false)) return ItemStack.EMPTY;
        } else if (equip == EquipmentSlot.OFFHAND && !slots.get(OFFHAND).hasItem()) {
            if (!moveItemStackTo(stack, OFFHAND, OFFHAND + 1, false)) return ItemStack.EMPTY;
        } else if (index < HOTBAR) {
            if (!moveItemStackTo(stack, HOTBAR, OFFHAND, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, MAIN, HOTBAR, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, copy);
        else slot.setChanged();
        if (stack.getCount() == copy.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return copy;
    }

    private boolean moveToAccessory(ItemStack stack) {
        for (int i = ACC; i < ARMOR; i++) {
            Slot s = slots.get(i);
            if (!s.hasItem() && s.mayPlace(stack)) {
                s.setByPlayer(stack.split(1));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
