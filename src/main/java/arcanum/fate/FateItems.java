package arcanum.fate;

import arcanum.boss.WorldWeaver;
import arcanum.core.Reg;
import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Boss;
import arcanum.research.PlayerKnowledge;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Узел судьбы и Нить судьбы (п. 4.144). */
public final class FateItems {
    private FateItems() {}

    private static void hint(List<Component> tooltip, String key, Object... args) {
        tooltip.add(Component.translatable("tooltip.arcanum." + key, args).withStyle(ChatFormatting.GRAY));
    }

    /** Бросить в босса, пока бой не начался: его судьба перевязана, виток — на один выше лучшей победы. */
    public static final class Knot extends Item {
        public static final double RANGE = 24;

        public Knot(Properties p) {
            super(p);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel server)) return InteractionResultHolder.consume(stack);
            LivingEntity boss = aim(server, player);
            String no = refuse(sp, boss);
            if (no != null) {
                sp.displayClientMessage(Component.translatable("message.arcanum.fate." + no), true);
                return InteractionResultHolder.fail(stack);
            }
            Boss kind = Reweaving.bossOf(boss);
            int coil = FateMath.nextCoil(FateRecord.of(sp).best(kind), sp.isShiftKeyDown());
            Vec3 from = sp.getEyePosition().add(sp.getLookAngle().scale(0.8)).add(0, -0.3, 0);
            Reweaving.fx(server, Reweaving.FateFx.KNOT, from, boss.position().add(0, boss.getBbHeight() * 0.55, 0).subtract(from), 1);
            Reweaving.weave(server, boss, coil, server.random.nextLong(), true);
            for (ServerPlayer p : server.getEntitiesOfClass(ServerPlayer.class, boss.getBoundingBox().inflate(Reweaving.FIELD))) {
                p.displayClientMessage(Component.translatable("message.arcanum.fate.woven", boss.getDisplayName(), FateMath.roman(coil)).withStyle(ChatFormatting.GOLD), false);
            }
            stack.consume(1, sp);
            sp.getCooldowns().addCooldown(this, 20);
            sp.swing(hand, true);
            return InteractionResultHolder.consume(stack);
        }

        /** Почему узел не ляжет: ключ сообщения или null. */
        @Nullable
        public static String refuse(ServerPlayer player, @Nullable LivingEntity boss) {
            if (boss == null) return "no_boss";
            if (!PlayerKnowledge.of(player).isDone(WorldWeaver.FINALE)) return "not_yet";
            if (Reweaving.woven(boss)) return "already";
            for (LivingEntity e : Reweaving.group(boss)) if (e.getHealth() < e.getMaxHealth() * FateMath.FRESH) return "late";
            return null;
        }

        /** Босс на линии взгляда; целиться точно не нужно. */
        @Nullable
        static LivingEntity aim(ServerLevel level, Player player) {
            Vec3 eye = player.getEyePosition(), end = eye.add(player.getLookAngle().scale(RANGE));
            LivingEntity best = null;
            double near = Double.MAX_VALUE;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(RANGE), e -> e.isAlive() && Reweaving.bossOf(e) != null)) {
                var box = e.getBoundingBox().inflate(0.8);
                var hit = box.contains(eye) ? java.util.Optional.of(eye) : box.clip(eye, end);
                if (hit.isEmpty() || !player.hasLineOfSight(e)) continue;
                double d = hit.get().distanceToSqr(eye);
                if (d < near) {
                    near = d;
                    best = e;
                }
            }
            return best;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "fate_knot");
            hint(tooltip, "fate_knot.coil");
            hint(tooltip, "fate_knot.lower");
        }
    }

    /** Нить: взять в курсор и щёлкнуть правой кнопкой по оружию, броне или посоху в инвентаре. */
    public static final class Thread extends Item {
        public Thread(Properties p) {
            super(p);
        }

        @Override
        public boolean overrideStackedOnOther(ItemStack thread, Slot slot, ClickAction action, Player player) {
            if (action != ClickAction.SECONDARY || !slot.allowModification(player) || !Fated.takes(slot.getItem())) return false;
            boolean ok = Fated.sew(slot.getItem(), thread);
            if (ok) slot.setChanged();
            if (ok && player instanceof ServerPlayer sp) {
                arcanum.core.Milestones.award(sp, "fate_sewn");
                Reweaving.fx(sp.serverLevel(), Reweaving.FateFx.SPOOL, sp.position(), new Vec3(sp.getId(), 0, 0), 0.7f);
            }
            player.playSound(Reg.sfx(ok ? "fate.sew" : "fate.snap"), 0.8f, ok ? 1f : 0.8f);
            return true;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "fate_thread");
            hint(tooltip, "fate_thread.cost");
        }
    }
}
