package arcanum.angling;

import arcanum.angling.logic.FishMath;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Дивная рыба (п. 4.146): сырой её тоже едят — ненадолго передаётся её свойство. Трофейная помнит свой размер. */
public class FishItem extends Item {
    public final Fish fish;

    public FishItem(Fish fish, Properties p) {
        super(p.food(new FoodProperties.Builder().nutrition(fish.max >= 90 ? 4 : 2).saturationModifier(0.2f).alwaysEdible().build()));
        this.fish = fish;
    }

    /** Обычные рыбы одинаковы и складываются в стопку, трофейная — сама по себе. */
    public static ItemStack of(Fish f, int size) {
        ItemStack s = new ItemStack(Reg.FISH.get(f).get());
        if (size >= f.trophy()) s.set(Reg.FISH_SIZE.get(), size);
        return s;
    }

    /** Размер в сантиметрах; у обычной — средний. */
    public static int size(ItemStack s) {
        if (!(s.getItem() instanceof FishItem f)) return 0;
        Integer own = s.get(Reg.FISH_SIZE.get());
        return own != null ? own : (f.fish.min + f.fish.max) / 2;
    }

    private static MobEffectInstance effect(Fish f) {
        record Fx(net.minecraft.core.Holder<MobEffect> kind, int seconds) {}
        Fx e = switch (f) {
            case HONEY_CARP -> new Fx(MobEffects.REGENERATION, 6);
            case AMBER_PERCH -> new Fx(MobEffects.ABSORPTION, 30);
            case MOON_MINNOW, VEILTAIL -> new Fx(MobEffects.NIGHT_VISION, 60);
            case STORM_EEL -> new Fx(MobEffects.MOVEMENT_SPEED, 30);
            case STAR_PIKE -> new Fx(MobEffects.LUCK, 90);
            case BLIGHT_BARB -> new Fx(MobEffects.POISON, 6);
            case MOSS_TENCH -> new Fx(MobEffects.DAMAGE_RESISTANCE, 15);
            case JELLY_GOBY -> new Fx(MobEffects.JUMP, 45);
            case PRISM_CRUCIAN -> new Fx(MobEffects.DIG_SPEED, 45);
            case ASH_ANGLER -> new Fx(MobEffects.FIRE_RESISTANCE, 45);
            case VOID_STURGEON -> new Fx(MobEffects.SLOW_FALLING, 45);
        };
        return new MobEffectInstance(e.kind, e.seconds * 20, 0, false, false, true);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack s, Level level, LivingEntity e) {
        if (!level.isClientSide) e.addEffect(effect(fish));
        return super.finishUsingItem(s, level, e);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        Integer own = s.get(Reg.FISH_SIZE.get());
        if (own != null) out.add(Component.translatable("tooltip.arcanum.fish.trophy", own).withStyle(ChatFormatting.GOLD));
        out.add(Component.translatable("fish.arcanum." + fish.id + ".where").withStyle(ChatFormatting.DARK_GRAY));
        MobEffectInstance e = effect(fish);
        out.add(Component.translatable("potion.withDuration", Component.translatable(e.getDescriptionId()),
                net.minecraft.world.effect.MobEffectUtil.formatDuration(e, 1f, ctx.tickRate())).withStyle(fish == Fish.BLIGHT_BARB ? ChatFormatting.RED : ChatFormatting.BLUE));
    }

    /** Насколько рыба велика для своего вида: 0…1. */
    public static float share(ItemStack s) {
        return s.getItem() instanceof FishItem f ? (size(s) - f.fish.min) / (float) (f.fish.max - f.fish.min) : 0;
    }

    static float trophyShare() {
        return FishMath.TROPHY;
    }
}
