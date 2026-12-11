package arcanum.accessory;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Аксессуары (п. 4.63): отдельная вкладка инвентаря рядом с бронёй — четыре гнезда: голова (Монокль, Корона
 * Безмолвия), шея (амулеты) и два кольца. Что куда можно надеть, задают теги {@code arcanum:accessories/<гнездо>}.
 * Надетый аксессуар действует так же, как в слоте шлема или в инвентаре, и виден на персонаже (AccessoryLayer).
 * Хранятся во вложении игрока; при смерти выпадают (с keepInventory — остаются); другим игрокам рассылаются,
 * чтобы те видели их на персонаже.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Accessories {
    private Accessories() {}

    public enum Kind {
        HEAD("head"), NECK("neck"), RING("ring");

        public final String id;
        public final TagKey<Item> tag;

        Kind(String id) {
            this.id = id;
            this.tag = TagKey.create(Registries.ITEM, ArcanumMod.rl("accessories/" + id));
        }
    }

    /** Гнёзда по порядку: голова, шея, кольцо, кольцо. */
    public static final List<Kind> SLOTS = List.of(Kind.HEAD, Kind.NECK, Kind.RING, Kind.RING);

    /** Гнёзда игрока; на клиенте — копия, присланная сервером. */
    public static Handler of(Player player) {
        return player.getData(Reg.ACCESSORIES.get());
    }

    /** Надет ли предмет в одно из гнёзд. */
    public static boolean wears(Player player, Item item) {
        Handler h = of(player);
        for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).is(item)) return true;
        return false;
    }

    /** Можно ли надеть предмет хоть в какое-то гнездо. */
    public static boolean isAccessory(ItemStack stack) {
        for (Kind k : Kind.values()) if (stack.is(k.tag)) return true;
        return false;
    }

    public static List<ItemStack> stacks(Player player) {
        Handler h = of(player);
        List<ItemStack> out = new ArrayList<>(h.getSlots());
        for (int i = 0; i < h.getSlots(); i++) out.add(h.getStackInSlot(i).copy());
        return out;
    }

    /** Гнёзда: по предмету в каждом, только своего вида. Изменение помечает гнёзда для рассылки. */
    public static final class Handler extends ItemStackHandler {
        private boolean dirty = true;

        public Handler() {
            super(SLOTS.size());
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < SLOTS.size() && stack.is(SLOTS.get(slot).tag);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            dirty = true;
        }

        @Override
        public void deserializeNBT(net.minecraft.core.HolderLookup.Provider provider, net.minecraft.nbt.CompoundTag nbt) {
            super.deserializeNBT(provider, nbt);
            if (stacks.size() != SLOTS.size()) { // на случай, если число гнёзд изменится
                var old = stacks;
                setSize(SLOTS.size());
                for (int i = 0; i < Math.min(old.size(), SLOTS.size()); i++) stacks.set(i, old.get(i));
            }
            dirty = true;
        }

        /** Содержимое целиком (с клиента — из пакета). */
        public void setAll(List<ItemStack> items) {
            for (int i = 0; i < getSlots(); i++) stacks.set(i, i < items.size() ? items.get(i).copy() : ItemStack.EMPTY);
        }

        public void clear() {
            for (int i = 0; i < getSlots(); i++) stacks.set(i, ItemStack.EMPTY);
            dirty = true;
        }

        boolean takeDirty() {
            boolean d = dirty;
            dirty = false;
            return d;
        }
    }

    // ---------- открыть вкладку ----------

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new AccessoryMenu(id, inv),
                Component.translatable("container.arcanum.accessories")));
    }

    // ---------- рассылка ----------

    static void sync(ServerPlayer player) {
        var payload = new Net.AccessorySync(player.getId(), stacks(player));
        Net.send(player, payload);
        for (ServerPlayer other : player.serverLevel().players()) {
            if (other != player && other.distanceToSqr(player) < 160 * 160) Net.send(other, payload);
        }
    }

    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer sp && of(sp).takeDirty()) sync(sp);
    }

    @SubscribeEvent
    static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer watcher) {
            Net.send(watcher, new Net.AccessorySync(target.getId(), stacks(target)));
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) of(sp).dirty = true;
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) of(sp).dirty = true;
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) of(sp).dirty = true;
    }

    // ---------- смерть: выпадают, как инвентарь ----------

    @SubscribeEvent
    static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        if (sp.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        Handler h = of(sp);
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack stack = h.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            ItemEntity drop = new ItemEntity(sp.level(), sp.getX(), sp.getEyeY() - 0.3, sp.getZ(), stack.copy());
            drop.setPickUpDelay(40);
            event.getDrops().add(drop);
        }
        h.clear();
    }

    @SubscribeEvent
    static void onClone(PlayerEvent.Clone event) {
        Player old = event.getOriginal(), now = event.getEntity();
        boolean keep = !event.isWasDeath() || now.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        if (keep) {
            of(now).setAll(stacks(old));
            of(now).dirty = true;
        }
    }
}
