package arcanum.gear;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Набор Звёздного серебра (п. 4.109) — тир 2, между железом и алмазом (алмаз добывает, незерит — нет). Серебро сильнее
 * ночью: инструменты копают на 30 % быстрее, каждая часть лат даёт +4 % к скорости шага, шлем — ночное зрение. Меч бьёт
 * нежить и порченых на 50 % сильнее, ночью — ещё +1. Ночь — тёмное время суток в мире с небом; в Изнанке она вечная.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class StarsilverGear {
    private StarsilverGear() {}

    /** Прочность 750 (железо 250, алмаз 1561), скорость 7 (железо 6, алмаз 8), урон +2.5, чары 20 (как у серебра — высокие). */
    public static final Tier TIER = new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, 750, 7.0f, 2.5f, 20,
            () -> Ingredient.of(Reg.STARSILVER_INGOT.get()));
    public static final float NIGHT_DIG = 1.3f;
    public static final double NIGHT_STEP = 0.04;
    public static final float SMITE = 0.5f;
    public static final float NIGHT_EDGE = 1.0f;
    /** Ночное зрение шлема: 15 с, обновляется, пока осталось меньше 11 с, — значок не мигает (мигает с 10 с). */
    public static final int VISION_TICKS = 300, VISION_REFRESH = 220;
    static final ResourceLocation NIGHT_STEP_ID = ArcanumMod.rl("starsilver_night_step");
    static final TagKey<EntityType<?>> CORRUPTED = TagKey.create(Registries.ENTITY_TYPE, ArcanumMod.rl("corrupted_mobs"));

    /** Ночь для серебра: в Изнанке — всегда; в мире с небом и сменой суток — с 13000 до 23000; в Незере и Энде — нет. */
    public static boolean isNight(Level level) {
        if (level.dimension() == Underside.LEVEL) return true;
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime()) return false;
        return nightTime(level.getDayTime());
    }

    /** Время суток (тики) — ночь ли: от заката (13000) до рассвета (23000). */
    public static boolean nightTime(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        return t >= 13000L && t < 23000L;
    }

    /** Сколько частей лат Звёздного серебра надето. */
    public static int pieces(LivingEntity e) {
        int n = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (e.getItemBySlot(slot).getItem() instanceof Armor) n++;
        }
        return n;
    }

    public static boolean isTool(ItemStack stack) {
        var item = stack.getItem();
        return item instanceof Pickaxe || item instanceof Axe || item instanceof Shovel || item instanceof Sword;
    }

    /**
     * Ночные свойства лат (раз в полсекунды): шаг быстрее на 4 % за часть, под шлемом — ночное зрение. Днём модификатор
     * снимается, а своё (тихое, без частиц) ночное зрение — гасится. Возвращает число действующих частей.
     */
    public static int apply(LivingEntity e) {
        return apply(e, isNight(e.level()));
    }

    public static int apply(LivingEntity e, boolean night) {
        int n = night ? pieces(e) : 0;
        var speed = e.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            if (n > 0) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(NIGHT_STEP_ID, NIGHT_STEP * n,
                        AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            } else if (speed.hasModifier(NIGHT_STEP_ID)) {
                speed.removeModifier(NIGHT_STEP_ID);
            }
        }
        boolean helmet = e.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof Armor;
        MobEffectInstance cur = e.getEffect(MobEffects.NIGHT_VISION);
        boolean ours = cur != null && cur.isAmbient() && !cur.isVisible() && cur.getDuration() <= VISION_TICKS;
        if (night && helmet) {
            if (cur == null || (ours && cur.getDuration() < VISION_REFRESH)) {
                e.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, VISION_TICKS, 0, true, false, true));
            }
        } else if (ours) {
            e.removeEffect(MobEffects.NIGHT_VISION);
        }
        return n;
    }

    /** Прибавка к удару меча: нежить и порченые — +50 % урона, ночью — ещё +1. */
    public static float swordBonus(Entity target, float base, Level level) {
        return swordBonus(target, base, isNight(level));
    }

    public static float swordBonus(Entity target, float base, boolean night) {
        float bonus = 0f;
        if (target.getType().is(EntityTypeTags.UNDEAD) || target.getType().is(CORRUPTED)) bonus += base * SMITE;
        if (night) bonus += NIGHT_EDGE;
        return bonus;
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        if (!p.level().isClientSide && p.tickCount % 10 == 0) apply(p);
    }

    @SubscribeEvent
    static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        Player p = event.getEntity();
        if (isTool(p.getMainHandItem()) && isNight(p.level())) event.setNewSpeed(event.getNewSpeed() * NIGHT_DIG);
    }

    private static void tooltip(List<Component> tooltip, String key) {
        tooltip.add(Component.translatable("tooltip.arcanum." + key).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static class Sword extends SwordItem implements GeoItem {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public Sword(Properties properties) {
            super(TIER, properties.attributes(SwordItem.createAttributes(TIER, 3, -2.4f)));
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public float getAttackDamageBonus(Entity target, float damage, DamageSource source) {
            return swordBonus(target, damage, target.level());
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "starsilver_sword");
        }
    }

    public static class Pickaxe extends PickaxeItem implements GeoItem {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public Pickaxe(Properties properties) {
            super(TIER, properties.attributes(PickaxeItem.createAttributes(TIER, 1.0f, -2.8f)));
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "starsilver_tool");
        }
    }

    public static class Axe extends AxeItem implements GeoItem {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public Axe(Properties properties) {
            super(TIER, properties.attributes(AxeItem.createAttributes(TIER, 5.5f, -3.05f)));
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "starsilver_tool");
        }
    }

    public static class Shovel extends ShovelItem implements GeoItem {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public Shovel(Properties properties) {
            super(TIER, properties.attributes(ShovelItem.createAttributes(TIER, 1.5f, -3.0f)));
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "starsilver_tool");
        }
    }

    /** Латы: защита 2/7/5/2 (между железом и алмазом), прочность 1; ночью — шаг и ночное зрение (см. apply). */
    public static class Armor extends ArmorItem implements GeoItem {
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        public Armor(Holder<ArmorMaterial> material, Type type, Properties properties) {
            super(material, type, properties);
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.registerArmor(this, controllers, "starsilver_armor");
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip(tooltip, "starsilver_armor");
            if (getType() == Type.HELMET) tooltip(tooltip, "starsilver_helmet");
        }
    }
}
