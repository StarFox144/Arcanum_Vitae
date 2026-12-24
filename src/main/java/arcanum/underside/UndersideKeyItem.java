package arcanum.underside;

import arcanum.core.Reg;
import arcanum.underside.logic.FrameMath;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Ключ Изнанки (18.1): ПКМ по рамке из Эфирного камня открывает в ней портал на 60 секунд. Не тратится;
 * после открытия — перезарядка, пока портал не погаснет.
 */
public class UndersideKeyItem extends Item {
    public UndersideKeyItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos clicked = ctx.getClickedPos();
        if (!level.getBlockState(clicked).is(Reg.ETHER_STONE.get())) return InteractionResult.PASS;
        Player player = ctx.getPlayer();
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        if (!Underside.portalAllowed(level)) {
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_silent"), true);
            return InteractionResult.FAIL;
        }
        BlockPos inside = clicked.relative(ctx.getClickedFace());
        boolean frame = interior(server, inside, Direction.Axis.X) != null || interior(server, inside, Direction.Axis.Z) != null;
        if (!frame) {
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_no_frame"), true);
            return InteractionResult.FAIL;
        }
        // Из Изнанки портал ведёт домой; из мира — в лабиринт, который помнит Ключ (или в новый свободный).
        Long target = Underside.is(level) ? null : target(server, ctx.getItemInHand(), inside, player);
        open(server, inside, target);
        if (player != null) player.getCooldowns().addCooldown(this, Underside.PORTAL_TICKS);
        return InteractionResult.CONSUME;
    }

    /**
     * Куда ведёт портал из мира: с Shift — к Сердцу Изнанки (19.4), если игрок о нём знает; иначе — в лабиринт Ключа.
     */
    @Nullable
    public static Long target(ServerLevel from, ItemStack key, BlockPos near, @Nullable Player player) {
        if (player != null && player.isShiftKeyDown()) {
            if (WorldHeart.knows(player)) {
                player.displayClientMessage(Component.translatable("message.arcanum.key_heart"), true);
                return WorldHeart.TARGET;
            }
            player.displayClientMessage(Component.translatable("message.arcanum.key_heart_unknown"), true);
        }
        return bind(from, key, near, player);
    }

    /**
     * Лабиринт Ключа (18.2): помнит свой лабиринт, пока тот не закрылся (час после прохождения); иначе находит
     * ближайший свободный и занимает его. null — лабиринтов нет (портал поведёт к островам).
     */
    @Nullable
    public static Long bind(ServerLevel from, ItemStack key, BlockPos near, @Nullable Player player) {
        ServerLevel under = from.getServer().getLevel(Underside.LEVEL);
        if (under == null) return null;
        LabyrinthData data = LabyrinthData.get(from.getServer());
        Long start = key.get(Reg.KEY_LABYRINTH.get());
        if (start != null && data.closed(start, System.currentTimeMillis())) {
            key.remove(Reg.KEY_LABYRINTH.get());
            start = null;
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_labyrinth_closed"), false);
        }
        if (start == null) {
            var found = Labyrinths.locateFree(under, near.getX(), near.getZ());
            if (found.isEmpty()) return null;
            start = found.get().toLong();
            data.claim(start);
            key.set(Reg.KEY_LABYRINTH.get(), start);
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_labyrinth_found"), false);
        }
        return start;
    }

    /** Открыть портал в рамке, внутри которой клетка start. Возвращает число клеток портала (0 — рамки нет). */
    public static int open(ServerLevel level, BlockPos start) {
        return open(level, start, null);
    }

    /** То же, и каждая клетка помнит лабиринт target (null — к островам или, из Изнанки, домой). */
    public static int open(ServerLevel level, BlockPos start, @Nullable Long target) {
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
            List<int[]> cells = interior(level, start, axis);
            if (cells == null) continue;
            BlockState portal = Reg.UNDERSIDE_PORTAL.get().defaultBlockState().setValue(UndersidePortalBlock.AXIS, axis);
            for (int[] c : cells) {
                BlockPos p = axis == Direction.Axis.X ? new BlockPos(c[0], c[1], start.getZ()) : new BlockPos(start.getX(), c[1], c[0]);
                level.setBlock(p, portal, 2 | 16);
                level.scheduleTick(p, Reg.UNDERSIDE_PORTAL.get(), Underside.PORTAL_TICKS);
                if (level.getBlockEntity(p) instanceof UndersidePortalBlockEntity be) be.setStart(target);
            }
            level.playSound(null, start, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.6f, 1.13f);
            return cells.size();
        }
        return 0;
    }

    @Nullable
    static List<int[]> interior(ServerLevel level, BlockPos start, Direction.Axis axis) {
        FrameMath.Cell empty = (u, v) -> {
            BlockPos p = axis == Direction.Axis.X ? new BlockPos(u, v, start.getZ()) : new BlockPos(start.getX(), v, u);
            return level.getBlockState(p).isAir();
        };
        FrameMath.Cell frame = (u, v) -> {
            BlockPos p = axis == Direction.Axis.X ? new BlockPos(u, v, start.getZ()) : new BlockPos(start.getX(), v, u);
            return level.getBlockState(p).is(Reg.ETHER_STONE.get());
        };
        int u0 = axis == Direction.Axis.X ? start.getX() : start.getZ();
        return FrameMath.interior(u0, start.getY(), empty, frame);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.underside_key").withStyle(ChatFormatting.GRAY));
        Long start = stack.get(Reg.KEY_LABYRINTH.get());
        if (start == null) {
            tooltip.add(Component.translatable("tooltip.arcanum.underside_key_free").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            var c = new net.minecraft.world.level.ChunkPos(start);
            tooltip.add(Component.translatable("tooltip.arcanum.underside_key_bound", c.getMiddleBlockX(), c.getMiddleBlockZ())
                    .withStyle(ChatFormatting.DARK_PURPLE));
        }
    }
}
