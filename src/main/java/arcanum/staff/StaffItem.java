package arcanum.staff;

import arcanum.aura.AuraNode;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Посох (раздел 8 плана). ПКМ — применить активную печать; ПКМ, удерживая взгляд на узле силы (в Монокле), —
 * вытягивать из него эссенции по 1 в секунду. Shift + ПКМ с печатью во второй руке — вставить её,
 * с пустой второй рукой — вынуть активную печать. Смена печати — клавиша R (раздел 2.11 v1.1).
 */
public class StaffItem extends Item {
    private static final int DRAIN_INTERVAL = 20;

    public StaffItem(Properties properties) {
        super(properties);
    }

    public static StaffData data(ItemStack stack) {
        StaffData d = stack.get(Reg.STAFF_DATA.get());
        return d == null ? StaffData.DEFAULT : d;
    }

    public static void setData(ItemStack stack, StaffData data) {
        stack.set(Reg.STAFF_DATA.get(), data);
    }

    public static ItemStack assemble(StaffParts.Shaft shaft, StaffParts.Cap cap, String core, float ether) {
        ItemStack stack = new ItemStack(Reg.STAFF.get());
        setData(stack, new StaffData(shaft.id, cap.id, core, 0f, List.of(), 0).withEther(ether));
        return stack;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack staff = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(staff);
        if (player.isShiftKeyDown()) return manageSigils(level, player, staff);

        if (Casting.targetNode(player) != null) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(staff);
        }
        // Печати удержания (Стазис, Оберег — «/ сек»): первая секунда сразу, дальше — пока держишь ПКМ.
        Sigil held = data(staff).activeSigil();
        if (held != null && held.mode == StaffParts.Mode.CHANNEL) {
            if (level.isClientSide) {
                player.startUsingItem(hand);
                return InteractionResultHolder.consume(staff);
            }
            if (!Casting.cast((ServerPlayer) player, staff)) return InteractionResultHolder.fail(staff);
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(staff);
        }
        if (level.isClientSide) return InteractionResultHolder.success(staff);
        StaffData data = data(staff);
        Sigil sigil = data.activeSigil();
        boolean cast = Casting.cast((ServerPlayer) player, staff);
        if (cast && sigil != null) player.getCooldowns().addCooldown(this, arcanum.gear.ArcanistGear.cooldown(player, sigil.cooldown));
        return cast ? InteractionResultHolder.success(staff) : InteractionResultHolder.fail(staff);
    }

    /** Результат установки гнезда печати (п. 4.61). */
    public enum SocketResult { ADDED, WEAK, FULL }

    /**
     * Гнездо печати в посох: +1 гнездо, если посох не дошёл до предела этого гнезда; гнездо тратится (не в творческом).
     * Звук, кольцо знаков и сообщение — у вызывающего.
     */
    public static SocketResult applySocket(Player player, ItemStack staff, ItemStack socket) {
        StaffData data = data(staff);
        int limit = ((SigilSocketItem) socket.getItem()).limit;
        if (data.slotCount() >= StaffData.MAX_SLOTS) return SocketResult.FULL;
        if (data.slotCount() >= limit) return SocketResult.WEAK;
        setData(staff, data.withSlots(data.slotCount() + 1));
        if (!player.getAbilities().instabuild) socket.shrink(1);
        return SocketResult.ADDED;
    }

    /** Shift + ПКМ: печать из второй руки — в посох; пустая вторая рука — активная печать обратно в инвентарь. */
    private InteractionResultHolder<ItemStack> manageSigils(Level level, Player player, ItemStack staff) {
        ItemStack off = player.getOffhandItem();
        StaffData data = data(staff);
        if (off.getItem() instanceof SigilSocketItem socket) {
            if (level.isClientSide) return InteractionResultHolder.success(staff);
            SocketResult r = applySocket(player, staff, off);
            int slots = data(staff).slotCount();
            switch (r) {
                case ADDED -> {
                    level.playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("research.unlock"), SoundSource.PLAYERS, 0.8f, 1.2f);
                    if (level instanceof net.minecraft.server.level.ServerLevel sl)
                        arcanum.core.Fx.send(sl, arcanum.core.Fx.Kind.UNLOCK, player.position(), 0xF8D870, 1f);
                    player.displayClientMessage(Component.translatable("message.arcanum.socket_added", slots, StaffData.MAX_SLOTS), true);
                }
                case WEAK -> player.displayClientMessage(Component.translatable("message.arcanum.socket_weak", socket.limit), true);
                case FULL -> player.displayClientMessage(Component.translatable("message.arcanum.socket_max", StaffData.MAX_SLOTS), true);
            }
            return r == SocketResult.ADDED ? InteractionResultHolder.success(staff) : InteractionResultHolder.fail(staff);
        }
        if (off.getItem() instanceof SigilItem sigilItem) {
            Sigil sigil = sigilItem.sigil();
            if (data.hasSigil(sigil)) {
                if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.arcanum.sigil_duplicate"), true);
                return InteractionResultHolder.fail(staff);
            }
            if (data.sigils().size() >= data.slotCount()) {
                if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.arcanum.sigil_full", data.slotCount()), true);
                return InteractionResultHolder.fail(staff);
            }
            if (!level.isClientSide) {
                setData(staff, data.withSigil(sigil, SigilItem.mods(off)));
                if (!player.getAbilities().instabuild) off.shrink(1);
                level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.7f, 1.1f);
                player.displayClientMessage(Component.translatable("message.arcanum.sigil_inserted", sigilItem.getDescription()), true);
            }
            return InteractionResultHolder.success(staff);
        }
        if (off.isEmpty() && data.activeSigil() != null) {
            if (!level.isClientSide) {
                Sigil sigil = data.activeSigil();
                ItemStack back = SigilItem.stack(sigil, data.activeAllMods());
                setData(staff, data.withoutActive());
                if (!player.getInventory().add(back)) player.drop(back, false);
                level.playSound(null, player.blockPosition(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.PLAYERS, 0.7f, 1.2f);
            }
            return InteractionResultHolder.success(staff);
        }
        return InteractionResultHolder.pass(staff);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (level.isClientSide || !(entity instanceof ServerPlayer player)) return;
        if ((getUseDuration(stack, entity) - remaining) % DRAIN_INTERVAL != DRAIN_INTERVAL - 1) return;
        Sigil held = data(stack).activeSigil();
        AuraNode node = Casting.targetNode(player);
        if (node == null && held != null && held.mode == StaffParts.Mode.CHANNEL) {
            if (!Casting.cast(player, stack)) player.stopUsingItem();
            return;
        }
        if (node == null || !Casting.drainNode(player, node)) player.stopUsingItem();
    }

    /** Древко Серебрянника (8.1): пока посох в руке, раз в секунду берёт немного эфира из ауры чанка. */
    @Override
    public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity, int slot, boolean selected) {
        if (level.isClientSide || level.getGameTime() % 20 != 0 || !(entity instanceof LivingEntity living)) return;
        boolean inHand = selected || living.getOffhandItem() == stack;
        // Амулет запаса (20.3) в инвентаре хозяина — +100 к ёмкости.
        if (living instanceof net.minecraft.world.entity.player.Player owner) arcanum.gear.Utilities.updateReserve(stack, owner);
        // Пустотная материя ест Скверну чанка где угодно в инвентаре.
        if (data(stack).shaftType().feedsOnCorruption()) feedOnCorruption(level, living.blockPosition(), stack);
        // Серебрянник заряжается только в руке, Ядро узла — где угодно в инвентаре.
        if (!inHand && !data(stack).nodeCore()) return;
        charge(level, living.blockPosition(), stack, 1f, inHand);
    }

    /**
     * Пустотное древко (8.1: «чинит себя за счёт Скверны вокруг, очищает 0.1/сек»): раз в секунду снимает 0.1 Скверны
     * с чанка и превращает её в 1 эфир, пока посох не полон. Возвращает, сколько эфира получено.
     */
    public static float feedOnCorruption(Level level, net.minecraft.core.BlockPos pos, ItemStack stack) {
        StaffData d = data(stack);
        if (d.ether() >= d.capacity() - 1e-4f) return 0f;
        arcanum.aura.ChunkAura aura = arcanum.aura.ChunkAura.get(level, pos);
        float take = Math.min(StaffParts.VOID_FEED_CORRUPTION, aura.corruption());
        if (take <= 1e-4f) return 0f;
        arcanum.aura.ChunkAura.set(level, pos, aura.withCorruption(aura.corruption() - take));
        float got = Math.min(d.capacity() - d.ether(), StaffParts.VOID_FEED_ETHER * take / StaffParts.VOID_FEED_CORRUPTION);
        setData(stack, d.withEther(d.ether() + got));
        return got;
    }

    /** Подзарядка в руке за {@code seconds} секунд; возвращает, сколько эфира взято из ауры. */
    public static float handCharge(Level level, net.minecraft.core.BlockPos pos, ItemStack stack, float seconds) {
        return charge(level, pos, stack, seconds, true);
    }

    /** Подзарядка от ауры: древко Серебрянника (только в руке) плюс сердечник из Ядра узла (8.1, всегда). */
    public static float charge(Level level, net.minecraft.core.BlockPos pos, ItemStack stack, float seconds, boolean inHand) {
        StaffData d = data(stack);
        float rate = ((inHand ? d.shaftType().handCharge : 0f) + (d.nodeCore() ? StaffParts.NODE_CORE_CHARGE : 0f)) * seconds;
        if (rate <= 0f) return 0f;
        float got = arcanum.aura.ChunkAura.drain(level, pos,
                arcanum.staff.logic.StaffMath.chargeStep(d.ether(), d.capacity(), rate));
        if (got > 0f) setData(stack, d.withEther(d.ether() + got));
        return got;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.CUSTOM; // позу удержания задают HandAnimations (п. 4.52), не лук
    }

    // ---------- Полоска эфира ----------

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        StaffData d = data(stack);
        return Math.round(13f * Mth.clamp(d.ether() / d.capacity(), 0f, 1f));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x7FC8FF;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        // Изменение эфира не должно «перезамахивать» посох в руке.
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    /** С Ткацким древком это уже не посох, а Посох Ткача (19.4). */
    @Override
    public Component getName(ItemStack stack) {
        if (data(stack).shaftType() == StaffParts.Shaft.WEAVER) return Component.translatable("item.arcanum.weaver_staff");
        return super.getName(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        StaffData d = data(stack);
        tooltip.add(Component.translatable("tooltip.arcanum.staff.ether", String.format("%.1f", d.ether()), Math.round(d.capacity()))
                .withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.arcanum.staff.parts",
                Component.translatable("item.arcanum." + d.shaftType().id + "_shaft"),
                Component.translatable("item.arcanum." + d.capType().id + "_cap")).withStyle(ChatFormatting.GRAY));
        Component core = d.balanced() ? Component.translatable("item.arcanum.balanced_core")
                : d.nodeCore() ? Component.translatable("item.arcanum.node_core")
                : d.coreEssence() == null ? Component.literal("?") : Essences.name(d.coreEssence());
        tooltip.add(Component.translatable("tooltip.arcanum.staff.core", core).withStyle(ChatFormatting.GRAY));
        if (d.capType().discount > 0) {
            tooltip.add(Component.translatable("tooltip.arcanum.staff.discount", Math.round(d.capType().discount * 100)).withStyle(ChatFormatting.GRAY));
        }
        if (d.shaftType().handCharge > 0) {
            tooltip.add(Component.translatable("tooltip.arcanum.staff.hand_charge",
                    String.format("%.2f", d.shaftType().handCharge)).withStyle(ChatFormatting.GRAY));
        }
        if (d.shaftType().feedsOnCorruption()) tooltip.add(Component.translatable("tooltip.arcanum.staff.void_feed").withStyle(ChatFormatting.DARK_PURPLE));
        if (d.capType() == StaffParts.Cap.SILENT) tooltip.add(Component.translatable("tooltip.arcanum.staff.silent_cap").withStyle(ChatFormatting.GRAY));
        if (d.nodeCore()) {
            tooltip.add(Component.translatable("tooltip.arcanum.staff.node_charge",
                    String.format("%.0f", StaffParts.NODE_CORE_CHARGE)).withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.arcanum.staff.slots", d.sigils().size(), d.slotCount(), StaffData.MAX_SLOTS)
                .withStyle(ChatFormatting.GRAY));
        if (d.sigils().isEmpty()) {
            tooltip.add(Component.translatable("tooltip.arcanum.staff.no_sigils").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            Sigil active = d.activeSigil();
            for (String id : d.sigils()) {
                Sigil s = Sigil.byId(arcanum.staff.logic.SigilMath.sigilOf(id));
                if (s == null) continue;
                Component line = Component.literal(s == active ? "▶ " : "  ").append(Component.translatable("sigil.arcanum." + s.id))
                        .append(Component.literal(" · ").append(Component.translatable("tooltip.arcanum.staff.cost", String.format("%.1f", d.cost(s)))));
                tooltip.add(line.copy().withStyle(s == active ? ChatFormatting.GOLD : ChatFormatting.GRAY));
                var mods = arcanum.staff.logic.SigilMath.modsOf(id);
                if (!mods.isEmpty()) tooltip.add(SigilItem.modsLine(mods, d.modSlots()).withStyle(ChatFormatting.DARK_AQUA));
            }
        }
        tooltip.add(Component.translatable("tooltip.arcanum.staff.hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Цвет сердечника для слоя модели (tintindex 2). */
    public static int coreColor(ItemStack stack, net.minecraft.core.RegistryAccess access) {
        StaffData d = data(stack);
        if (d.balanced()) return 0xFFFFFF;
        if (d.nodeCore()) return 0xB8E8FF;
        ResourceLocation essence = d.coreEssence();
        return essence == null ? 0xFFFFFF : Essences.color(access, essence);
    }
}
