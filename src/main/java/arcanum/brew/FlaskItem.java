package arcanum.brew;

import arcanum.core.Reg;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Метательная колба с настоем (п. 4.126): бросают как снежок, разбивается и действует на всех вокруг. Умеет и раздатчик. */
public class FlaskItem extends Item implements ProjectileItem {
    public static final int COOLDOWN = 16;
    public final Brew brew;

    public FlaskItem(Brew brew, Properties properties) {
        super(properties);
        this.brew = brew;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), Reg.sfx("item.flask.throw"), SoundSource.PLAYERS, 0.6f, 0.9f + level.getRandom().nextFloat() * 0.2f);
        player.getCooldowns().addCooldown(this, COOLDOWN);
        if (!level.isClientSide) {
            ThrownFlask flask = new ThrownFlask(level, player);
            flask.setItem(stack);
            flask.shootFromRotation(player, player.getXRot(), player.getYRot(), -8f, 0.85f, 0.8f);
            level.addFreshEntity(flask);
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        stack.consume(1, player);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public Projectile asProjectile(Level level, Position pos, ItemStack stack, Direction direction) {
        ThrownFlask flask = new ThrownFlask(Reg.THROWN_FLASK.get(), level);
        flask.setPos(pos.x(), pos.y(), pos.z());
        flask.setItem(stack);
        return flask;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.flask." + brew.id).withStyle(ChatFormatting.GRAY));
    }
}
