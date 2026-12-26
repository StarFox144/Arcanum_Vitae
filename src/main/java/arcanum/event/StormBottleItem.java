package arcanum.event;

import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.Comparator;
import java.util.List;

/** Буря в бутылке (п. 4.142): откупорить — посохи заряжаются, а молнии бьют по ближайшим чудовищам. */
public class StormBottleItem extends Item {
    public static final float ETHER = 150f, DAMAGE = 12f;
    public static final int FOES = 5, COOLDOWN = 200;
    private static final double REACH = 10;

    public StormBottleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) {
            uncork(server, player);
            player.getCooldowns().addCooldown(this, COOLDOWN);
            player.awardStat(Stats.ITEM_USED.get(this));
        }
        return InteractionResultHolder.sidedSuccess(ItemUtils.createFilledResult(stack, player, new ItemStack(Items.GLASS_BOTTLE)), level.isClientSide);
    }

    /** Сколько чудовищ достали молнии. */
    public static int uncork(ServerLevel level, Player player) {
        EtherStorm.charge(player, ETHER);
        Fx.send(level, Fx.Kind.RITUAL, player.position().add(0, 0.6, 0), EtherStorm.COLOR, 0.8f);
        level.playSound(null, player.blockPosition(), Reg.sfx("item.storm_bottle.open"), SoundSource.PLAYERS, 1.2f, 1f);
        List<LivingEntity> foes = level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(REACH), e -> e instanceof Enemy && e.isAlive() && player.hasLineOfSight(e))
                .stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(FOES).toList();
        for (LivingEntity e : foes) {
            Fx.send(level, level.canSeeSky(e.blockPosition()) ? Fx.Kind.SKY_BOLT : Fx.Kind.ARC,
                    level.canSeeSky(e.blockPosition()) ? e.position().add(0, e.getBbHeight() * 0.6, 0) : player.getEyePosition(),
                    level.canSeeSky(e.blockPosition()) ? net.minecraft.world.phys.Vec3.ZERO : e.position().add(0, e.getBbHeight() * 0.6, 0).subtract(player.getEyePosition()), EtherStorm.COLOR, 0.8f);
            e.hurt(level.damageSources().indirectMagic(player, player), DAMAGE);
        }
        return foes.size();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.storm_bottle", (int) ETHER, FOES).withStyle(ChatFormatting.GRAY));
    }
}
