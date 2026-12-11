package arcanum.gear;

import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import arcanum.warp.Warp;
import arcanum.warp.logic.WarpMath;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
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
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.List;

/**
 * Снаряжение из Пустотной материи (тир 4, запретное; 20.1–20.2).
 * <ul>
 *   <li>Инструменты: прочность 2600, скорость 10, уровень незерита; «самопочинка» — +1 прочности раз в 4 сек где угодно
 *   в инвентаре; «+временное Помутнение, пока держишь» — +1 раз в минуту в руке (как событие: амулет режет вдвое).</li>
 *   <li>Облачение Пустоты: защита как у незерита; полный набор — +30 % урона ночью (в Изнанке ночь всегда) и −50 % урона
 *   в Изнанке; первое надевание — +3 постоянного Помутнения (один раз на игрока), в бою — +1 временного с шансом 10 %
 *   за удар.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class VoidGear {
    private VoidGear() {}

    public static final Tier TIER = new SimpleTier(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, 2600, 10.0f, 5.0f, 15,
            () -> Ingredient.of(Reg.VOID_MATTER_INGOT.get()));
    public static final int REPAIR_TICKS = 80;
    public static final int HELD_WARP_TICKS = 1200;
    public static final float NIGHT_DAMAGE = 1.3f;
    public static final float UNDERSIDE_PROTECTION = 0.5f;

    /** Общий тик инструмента: самопочинка и Помутнение в руке. Публичный — для тестов. */
    public static void toolTick(ItemStack stack, Level level, Entity entity, boolean selected) {
        if (!level.isClientSide) tick(stack, entity, selected, level.getGameTime());
    }

    /** То же по номеру игрового тика t. Возвращает true, если инструмент починился. */
    public static boolean tick(ItemStack stack, Entity entity, boolean selected, long t) {
        boolean repaired = false;
        if (t % REPAIR_TICKS == 0 && stack.isDamaged()) {
            stack.setDamageValue(stack.getDamageValue() - 1);
            repaired = true;
        }
        if (selected && t % HELD_WARP_TICKS == 0 && entity instanceof ServerPlayer p && !p.getAbilities().instabuild) {
            Warp.addEvent(p, 1);
        }
        return repaired;
    }

    private static void hint(List<Component> tooltip) {
        tooltip.add(Component.translatable("tooltip.arcanum.void_tool").withStyle(ChatFormatting.DARK_PURPLE));
    }

    public static final class Pickaxe extends PickaxeItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Pickaxe(Item.Properties p) {
            super(TIER, p.attributes(PickaxeItem.createAttributes(TIER, 1.0f, -2.8f)).fireResistant());
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            toolTick(stack, level, entity, selected);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip);
        }
    }

    public static final class Axe extends AxeItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Axe(Item.Properties p) {
            super(TIER, p.attributes(AxeItem.createAttributes(TIER, 5.0f, -3.0f)).fireResistant());
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            toolTick(stack, level, entity, selected);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip);
        }
    }

    public static final class Shovel extends ShovelItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Shovel(Item.Properties p) {
            super(TIER, p.attributes(ShovelItem.createAttributes(TIER, 1.5f, -3.0f)).fireResistant());
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            toolTick(stack, level, entity, selected);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip);
        }
    }

    public static final class Sword extends SwordItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.register(this, controllers, GearAnims.name(this));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Sword(Item.Properties p) {
            super(TIER, p.attributes(SwordItem.createAttributes(TIER, 3, -2.4f)).fireResistant());
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            toolTick(stack, level, entity, selected);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip);
        }
    }

    /** Предмет Облачения Пустоты (тег arcanum:forbidden — крафт даёт липкое Помутнение). */
    public static final class Armor extends ArmorItem implements GeoItem {
        // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
        private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            GearAnims.registerArmor(this, controllers, "void_armor");
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return geoCache;
        }

        public Armor(Holder<ArmorMaterial> material, Type type, Item.Properties properties) {
            super(material, type, properties.fireResistant());
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("tooltip.arcanum.void_attire").withStyle(ChatFormatting.DARK_PURPLE));
        }
    }

    // ---------- Облачение Пустоты ----------

    public static int pieces(LivingEntity e) {
        int n = 0;
        for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (e.getItemBySlot(s).getItem() instanceof Armor) n++;
        }
        return n;
    }

    public static boolean fullSet(LivingEntity e) {
        return pieces(e) == 4;
    }

    /** Ночь для Облачения: в обычном мире — ночное время, в Изнанке — всегда (неба нет). */
    public static boolean night(Level level) {
        return Underside.is(level) || level.isNight();
    }

    /** Первое надевание Облачения — +3 постоянного Помутнения, один раз на игрока (20.2). */
    public static boolean firstWear(ServerPlayer player) {
        if (player.getData(Reg.VOID_WORN.get())) return false;
        player.setData(Reg.VOID_WORN.get(), true);
        Warp.add(player, Warp.Layer.PERMANENT, WarpMath.VOID_FIRST_WEAR);
        player.displayClientMessage(Component.translatable("message.arcanum.void_first_wear").withStyle(ChatFormatting.DARK_PURPLE), false);
        return true;
    }

    @SubscribeEvent
    static void onEquip(LivingEquipmentChangeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTo().getItem() instanceof Armor
                && event.getSlot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            firstWear(player);
        }
    }

    /** Урон: полный набор — +30 % ночью у бьющего и −50 % в Изнанке у бьющегося; удар в Облачении — шанс Помутнения. */
    @SubscribeEvent
    static void onDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        Entity attacker = event.getSource().getEntity();
        if (attacker instanceof Player p && !victim.level().isClientSide) {
            if (fullSet(p) && night(p.level())) event.setAmount(event.getAmount() * NIGHT_DAMAGE);
            if (pieces(p) > 0 && p instanceof ServerPlayer sp && sp.getRandom().nextDouble() < WarpMath.VOID_COMBAT_CHANCE) Warp.addEvent(sp, 1);
        }
        if (victim instanceof Player p && fullSet(p) && Underside.is(p.level())) event.setAmount(event.getAmount() * UNDERSIDE_PROTECTION);
    }
}
