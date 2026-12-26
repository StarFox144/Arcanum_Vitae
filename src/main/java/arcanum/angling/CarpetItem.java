package arcanum.angling;

import arcanum.abyss.Abyss;
import arcanum.core.Reg;
import arcanum.familiar.Familiars;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Свёрнутый ковёр-самолёт: расстелить перед собой, а в падении — прямо под собой. */
public class CarpetItem extends Item {
    public CarpetItem(Properties p) {
        super(p);
    }

    public static DyeColor color(ItemStack s) {
        return s.getOrDefault(DataComponents.BASE_COLOR, DyeColor.BLUE);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack s = p.getItemInHand(hand);
        if (p.isPassenger()) return InteractionResultHolder.pass(s);
        if (Abyss.is(level) || Familiars.arenaNear(p)) {
            if (!level.isClientSide) p.displayClientMessage(Component.translatable("message.arcanum.carpet." + (Abyss.is(level) ? "abyss" : "arena")), true);
            return InteractionResultHolder.fail(s);
        }
        boolean falling = !p.onGround() && !p.getAbilities().flying && !p.isInWater() && p.fallDistance > 0.5f;
        Vec3 at;
        if (falling) at = p.position().subtract(0, 0.2, 0);
        else {
            Vec3 eye = p.getEyePosition(), to = eye.add(p.getLookAngle().scale(p.blockInteractionRange()));
            var hit = level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, p));
            at = hit.getType() == HitResult.Type.MISS ? p.position().add(Vec3.directionFromRotation(0, p.getYRot()).scale(1.8)).add(0, 0.4, 0) : hit.getLocation().add(0, 0.12, 0);
        }
        FlyingCarpet c = Reg.FLYING_CARPET.get().create(level);
        if (c == null) return InteractionResultHolder.fail(s);
        c.moveTo(at.x, at.y, at.z, p.getYRot(), 0);
        if (!falling && !level.noCollision(c, c.getBoundingBox().deflate(0.15, 0, 0.15))) {
            if (!level.isClientSide) p.displayClientMessage(Component.translatable("message.arcanum.carpet.tight"), true);
            return InteractionResultHolder.fail(s);
        }
        if (!level.isClientSide) {
            c.color(color(s));
            if (s.has(DataComponents.CUSTOM_NAME)) c.setCustomName(s.getHoverName());
            level.addFreshEntity(c);
            level.playSound(null, at.x, at.y, at.z, Reg.sfx("carpet.unroll"), SoundSource.PLAYERS, 0.9f, 1f);
            if (falling) p.startRiding(c, true);
            s.consume(1, p);
        }
        p.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(this));
        return InteractionResultHolder.sidedSuccess(s, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        out.add(Component.translatable("color.minecraft." + color(s).getName()).withStyle(ChatFormatting.GRAY));
        out.add(Component.translatable("tooltip.arcanum.flying_carpet").withStyle(ChatFormatting.DARK_GRAY));
    }
}
