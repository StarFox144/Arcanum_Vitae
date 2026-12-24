package arcanum.staff;

import arcanum.core.Reg;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.logic.SigilMath;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Окно Стола печатей (п. 4.68). Посох лежит в середине рунного круга, вокруг — его гнёзда: занятые показывают печати,
 * свободные пусты, гнёзд сверх ёмкости посоха нет (на их месте — замки). Гнёзда не хранят предметов — это вид на
 * данные посоха ({@link StaffData}): положить печать в гнездо — вставить её (ряд без дыр: в первое свободное), взять —
 * вынуть с её модификаторами, правый щелчок по печати — сделать её активной. Гнездо печати из слота справа ставится
 * кнопкой.
 */
public class SigilTableMenu extends AbstractContainerMenu {
    public static final int STAFF = 0, SOCKET = 1, SIGIL0 = 2, SIGILS = StaffData.MAX_SLOTS, INV0 = SIGIL0 + SIGILS, INV_END = INV0 + 36;
    public static final int BUTTON_SOCKET = 0;
    /** Раскладка окна: середина круга, его радиус, слот гнезда печати, инвентарь. */
    public static final int CX = 62, CY = 70, RADIUS = 42, SOCKET_X = 130, SOCKET_Y = 104, INV_X = 34, INV_Y = 134, WIDTH = 230, HEIGHT = 218;

    private final Container table = new SimpleContainer(2) {
        @Override
        public int getMaxStackSize() {
            return 64;
        }
    };
    private final ContainerLevelAccess access;
    private final Player player;

    public SigilTableMenu(int id, Inventory inventory, RegistryFriendlyByteBuf ignored) {
        this(id, inventory, ContainerLevelAccess.NULL);
    }

    public SigilTableMenu(int id, Inventory inventory, ContainerLevelAccess access) {
        super(Reg.SIGIL_TABLE_MENU.get(), id);
        this.access = access;
        this.player = inventory.player;
        addSlot(new Slot(table, STAFF, CX - 8, CY - 8) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof StaffItem;
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });
        addSlot(new Slot(table, SOCKET, SOCKET_X, SOCKET_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof SigilSocketItem;
            }
        });
        Container sigils = new StaffSigils();
        for (int i = 0; i < SIGILS; i++) {
            int[] at = sigilPos(i);
            addSlot(new SigilSlot(sigils, i, at[0], at[1]));
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, INV_X + c * 18, INV_Y + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, INV_X + c * 18, INV_Y + 58));
    }

    /** Гнездо i — на круге по часовой стрелке от верхней точки. */
    public static int[] sigilPos(int i) {
        double a = -Math.PI / 2 + Mth.TWO_PI * i / SIGILS;
        return new int[]{(int) Math.round(CX + RADIUS * Math.cos(a)) - 8, (int) Math.round(CY + RADIUS * Math.sin(a)) - 8};
    }

    public ItemStack staff() {
        return table.getItem(STAFF);
    }

    public ItemStack socket() {
        return table.getItem(SOCKET);
    }

    /** Данные посоха на столе; null — посоха нет. */
    @Nullable
    public StaffData data() {
        ItemStack s = staff();
        return s.getItem() instanceof StaffItem ? StaffItem.data(s) : null;
    }

    private void setData(StaffData d) {
        ItemStack s = staff();
        if (s.getItem() instanceof StaffItem) StaffItem.setData(s, d);
    }

    /** Посох из руки — на стол (стол открыт ПКМ с посохом). */
    public void takeFromHand(int slot) {
        ItemStack hand = player.getInventory().getItem(slot);
        if (!(hand.getItem() instanceof StaffItem) || !staff().isEmpty()) return;
        table.setItem(STAFF, hand.copy());
        player.getInventory().setItem(slot, ItemStack.EMPTY);
        broadcastChanges();
    }

    /** Почему печать не встанет в посох (null — встанет). */
    @Nullable
    public Component refusal(ItemStack sigil) {
        StaffData d = data();
        if (d == null) return Component.translatable("gui.arcanum.sigil_table.need_staff");
        if (!(sigil.getItem() instanceof SigilItem item)) return null;
        if (d.hasSigil(item.sigil())) return Component.translatable("message.arcanum.sigil_duplicate");
        if (d.sigils().size() >= d.slotCount()) return Component.translatable("message.arcanum.sigil_full", d.slotCount());
        return null;
    }

    /** Можно ли сейчас поставить гнездо из слота справа. */
    public boolean canSocket() {
        StaffData d = data();
        return d != null && socket().getItem() instanceof SigilSocketItem s && d.slotCount() < Math.min(s.limit, StaffData.MAX_SLOTS);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id != BUTTON_SOCKET || data() == null || !(socket().getItem() instanceof SigilSocketItem item)) return false;
        StaffItem.SocketResult r = StaffItem.applySocket(player, staff(), socket());
        int slots = StaffItem.data(staff()).slotCount();
        switch (r) {
            case ADDED -> {
                player.displayClientMessage(Component.translatable("message.arcanum.socket_added", slots, StaffData.MAX_SLOTS), true);
                access.execute((level, pos) -> {
                    level.playSound(null, pos, Reg.sfx("research.unlock"), SoundSource.BLOCKS, 0.8f, 1.2f);
                    if (level instanceof ServerLevel sl) arcanum.core.Fx.send(sl, arcanum.core.Fx.Kind.UNLOCK, Vec3.atCenterOf(pos).add(0, 0.4, 0), 0xF8D870, 1f);
                });
            }
            case WEAK -> player.displayClientMessage(Component.translatable("message.arcanum.socket_weak", item.limit), true);
            case FULL -> player.displayClientMessage(Component.translatable("message.arcanum.socket_max", StaffData.MAX_SLOTS), true);
        }
        table.setChanged();
        return r == StaffItem.SocketResult.ADDED;
    }

    /** Правый щелчок пустой рукой по печати — сделать её активной (не взять половину, как у обычного слота). */
    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        if (slotId >= SIGIL0 && slotId < SIGIL0 + SIGILS && type == ClickType.PICKUP && button == 1 && getCarried().isEmpty()) {
            StaffData d = data();
            int i = slotId - SIGIL0;
            if (d != null && i < d.sigils().size()) {
                setData(d.withActive(i));
                Sigil s = d.sigilAt(i);
                access.execute((level, pos) -> {
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4f, 1.18f);
                    if (s != null && player instanceof ServerPlayer sp) {
                        sp.displayClientMessage(Component.translatable("message.arcanum.sigil_selected", Component.translatable("sigil.arcanum." + s.id)), true);
                    }
                });
            }
            return;
        }
        super.clicked(slotId, button, type, player);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !(slot instanceof SigilSlot) && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return !(slot instanceof SigilSlot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < INV0) {
            if (!moveItemStackTo(stack, INV0, INV_END, true)) return ItemStack.EMPTY;
        } else if (stack.getItem() instanceof StaffItem) {
            if (!moveItemStackTo(stack, STAFF, STAFF + 1, false)) return ItemStack.EMPTY;
        } else if (stack.getItem() instanceof SigilSocketItem) {
            if (!moveItemStackTo(stack, SOCKET, SOCKET + 1, false)) return ItemStack.EMPTY;
        } else if (stack.getItem() instanceof SigilItem) {
            Component why = refusal(stack);
            if (why != null) {
                if (!player.level().isClientSide) player.displayClientMessage(why, true);
                return ItemStack.EMPTY;
            }
            if (!moveItemStackTo(stack, SIGIL0, SIGIL0 + SIGILS, false)) return ItemStack.EMPTY;
        } else if (index < INV0 + 27) {
            if (!moveItemStackTo(stack, INV0 + 27, INV_END, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, INV0, INV0 + 27, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, Reg.SIGIL_TABLE.get());
    }

    /** Посох — обратно в руку, если она пуста; остальное — в инвентарь (или под ноги). */
    @Override
    public void removed(Player player) {
        super.removed(player);
        access.execute((level, pos) -> {
            boolean present = player.isAlive() && !(player instanceof ServerPlayer sp && sp.hasDisconnected());
            if (present && player.getInventory().getSelected().isEmpty() && !staff().isEmpty()) {
                player.getInventory().setItem(player.getInventory().selected, table.removeItemNoUpdate(STAFF));
            }
            clearContainer(player, table);
        });
    }

    /** Звук и круг над столом: печать вставлена (цвет печати) или вынута. */
    private void feedback(Sigil sigil, boolean in) {
        access.execute((level, pos) -> {
            if (in) {
                level.playSound(null, pos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 0.7f, 1.1f);
                if (level instanceof ServerLevel sl) {
                    arcanum.core.Fx.circle(sl, Vec3.atCenterOf(pos).add(0, 0.35, 0), new Vec3(0, 1, 0), Casting.sigilColor(sl, sigil), 0.45f);
                }
            } else {
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 1.2f);
            }
        });
    }

    /** Гнёзда посоха как контейнер: чтение и запись идут прямо в данные посоха на столе. */
    private final class StaffSigils implements Container {
        @Override
        public int getContainerSize() {
            return SIGILS;
        }

        @Override
        public boolean isEmpty() {
            StaffData d = data();
            return d == null || d.sigils().isEmpty();
        }

        @Override
        public ItemStack getItem(int i) {
            StaffData d = data();
            Sigil s = d == null ? null : d.sigilAt(i);
            return s == null ? ItemStack.EMPTY : SigilItem.stack(s, SigilMath.modsOf(d.sigils().get(i)));
        }

        @Override
        public ItemStack removeItem(int i, int count) {
            if (count <= 0) return ItemStack.EMPTY;
            ItemStack out = getItem(i);
            if (!out.isEmpty()) {
                setData(data().withoutAt(i));
                feedback(((SigilItem) out.getItem()).sigil(), false);
            }
            return out;
        }

        @Override
        public ItemStack removeItemNoUpdate(int i) {
            return removeItem(i, 1);
        }

        @Override
        public void setItem(int i, ItemStack stack) {
            StaffData d = data();
            if (d == null) return;
            if (stack.isEmpty()) {
                if (i < d.sigils().size()) setData(d.withoutAt(i));
                return;
            }
            if (!(stack.getItem() instanceof SigilItem item)) return;
            StaffData next = d.withSigilAt(i, item.sigil(), SigilItem.mods(stack));
            if (next.equals(d)) return; // синхронизация с сервера: то же, что уже в посохе
            setData(next);
            feedback(item.sigil(), true);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
        }
    }

    /** Гнездо посоха на круге: есть, пока на столе посох и гнездо в пределах его ёмкости. */
    public final class SigilSlot extends Slot {
        public final int index;

        SigilSlot(Container sigils, int index, int x, int y) {
            super(sigils, index, x, y);
            this.index = index;
        }

        @Override
        public boolean isActive() {
            StaffData d = data();
            return d != null && index < d.slotCount();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            StaffData d = data();
            return d != null && index < d.slotCount() && stack.getItem() instanceof SigilItem item
                    && !d.hasSigilElsewhere(item.sigil(), index) && (index < d.sigils().size() || d.sigils().size() < d.slotCount());
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return 1;
        }
    }
}
