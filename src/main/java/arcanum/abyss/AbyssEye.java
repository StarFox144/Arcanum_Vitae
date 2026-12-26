package arcanum.abyss;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;

/** Око Бездны (п. 4.145) — амулет с десятого этажа: в темноте видно, а крадучись видишь врагов сквозь стены. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class AbyssEye extends Item {
    public static final double RANGE = 24;

    public AbyssEye(Properties p) {
        super(p.stacksTo(1).rarity(Rarity.EPIC).fireResistant());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.abyss_eye").withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 10 != 0 || !Accessories.wears(p, Reg.ABYSS_EYE.get())) return;
        look(p);
    }

    public static void look(ServerPlayer p) {
        MobEffectInstance night = p.getEffect(MobEffects.NIGHT_VISION);
        if (night == null || !night.isInfiniteDuration() && night.getDuration() < 230) p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 260, 0, true, false, true));
        if (!p.isShiftKeyDown()) return;
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(RANGE), e -> e instanceof Enemy && e.isAlive() && e.distanceTo(p) <= RANGE)) {
            e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 30, 0, true, false), p);
        }
    }
}
