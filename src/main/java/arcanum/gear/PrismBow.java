package arcanum.gear;

import arcanum.ArcanumMod;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Призматитовый лук (п. 4.111): стрелы на четверть сильнее. Если в инвентаре посох с эфиром (≥ {@link #ETHER_COST}),
 * лук берёт эфир и стрела летит заряженной стихией — по кругу огонь → лёд → гроза (какая следующая — в подсказке):
 * огонь поджигает на 5 с, лёд — Замедление II и иней, гроза — молния перескакивает на одного ближнего (3 урона).
 * В полёте за заряженной стрелой тянется след своей стихии.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public class PrismBow extends BowItem implements Weapons.Geo {
    public static final float ETHER_COST = 4f, DAMAGE_MULT = 1.25f, STORM_DAMAGE = 3f, STORM_RANGE = 4f;
    public static final int FIRE_SECONDS = 5, FROST_TICKS = 60;
    public static final String KEY = "arcanum_element";
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public enum Element {
        FIRE(0xFF7A30), FROST(0x9CE6FF), STORM(0xC4B4FF);

        public final int color;

        Element(int color) {
            this.color = color;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        ParticleOptions particle() {
            return switch (this) {
                case FIRE -> ParticleTypes.FLAME;
                case FROST -> ParticleTypes.SNOWFLAKE;
                case STORM -> arcanum.core.Fx.spark(0xBFE4FF, 1f);
            };
        }
    }

    public PrismBow(Properties properties) {
        super(properties);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    /** Следующая стихия лука (хранится в самом предмете). */
    public static Element next(ItemStack bow) {
        int i = bow.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("element");
        return Element.values()[Math.floorMod(i, Element.values().length)];
    }

    static void advance(ItemStack bow) {
        Element n = Element.values()[(next(bow).ordinal() + 1) % Element.values().length];
        CustomData.update(DataComponents.CUSTOM_DATA, bow, tag -> tag.putInt("element", n.ordinal()));
    }

    /** Берёт эфир из первого посоха в инвентаре, где его хватает. */
    public static boolean spendEther(Player p, float cost) {
        if (p.hasInfiniteMaterials()) return true;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(Reg.STAFF.get())) continue;
            var data = StaffItem.data(s);
            if (data != null && data.ether() >= cost) {
                StaffItem.setData(s, data.withEther(data.ether() - cost));
                return true;
            }
        }
        return false;
    }

    public static Element element(Entity arrow) {
        String id = arrow.getPersistentData().getString(KEY);
        for (Element e : Element.values()) if (e.id().equals(id)) return e;
        return null;
    }

    /** Заряжает стрелу стихией (без трат) — общая часть для лука и тестов. */
    public static void charge(AbstractArrow arrow, Element e) {
        arrow.getPersistentData().putString(KEY, e.id());
    }

    @Override
    public AbstractArrow customArrow(AbstractArrow arrow, ItemStack ammo, ItemStack weapon) {
        arrow.setBaseDamage(arrow.getBaseDamage() * DAMAGE_MULT);
        if (arrow.getOwner() instanceof Player p && !p.level().isClientSide && spendEther(p, ETHER_COST)) {
            charge(arrow, next(weapon));
            advance(weapon);
        }
        return arrow;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.prismatite_bow").withStyle(ChatFormatting.GRAY));
        Element e = next(stack);
        tooltip.add(Component.translatable("tooltip.arcanum.prismatite_bow.next",
                Component.translatable("element.arcanum.arrow." + e.id()).withColor(e.color)).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Попадание заряженной стрелы в живое: действие стихии. */
    public static void strike(ServerLevel level, Element e, LivingEntity target, Entity arrow, Entity owner) {
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
        switch (e) {
            case FIRE -> {
                target.igniteForSeconds(FIRE_SECONDS);
                Fx.send(level, Fx.Kind.FIREBURST, at, e.color, 0.6f);
            }
            case FROST -> {
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, FROST_TICKS, 1), owner);
                target.setTicksFrozen(Math.max(target.getTicksFrozen(), target.getTicksRequiredToFreeze() + 40));
                level.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y, at.z, 24, 0.35, 0.45, 0.35, 0.05);
                level.playSound(null, target.blockPosition(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.6f, 1.6f);
            }
            case STORM -> ThrownSpear.chain(level, target, owner, arrow, 1, STORM_DAMAGE, STORM_RANGE);
        }
    }

    @SubscribeEvent
    static void onArrowHurt(LivingDamageEvent.Post event) {
        Entity arrow = event.getSource().getDirectEntity();
        if (!(arrow instanceof AbstractArrow a) || !(arrow.level() instanceof ServerLevel level)) return;
        Element e = element(a);
        if (e != null) strike(level, e, event.getEntity(), a, a.getOwner());
    }

    /** В блок: вспышка своей стихии там, куда воткнулась. */
    @SubscribeEvent
    static void onImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof AbstractArrow a) || !(a.level() instanceof ServerLevel level)) return;
        Element e = element(a);
        if (e == null || event.getRayTraceResult().getType() != HitResult.Type.BLOCK) return;
        Vec3 at = event.getRayTraceResult().getLocation();
        level.sendParticles(e.particle(), at.x, at.y, at.z, 12, 0.15, 0.15, 0.15, 0.04);
        a.getPersistentData().remove(KEY);   // воткнулась — дальше обычная стрела (след гаснет)
    }

    @SubscribeEvent
    static void onArrowTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractArrow a) || !(a.level() instanceof ServerLevel level) || a.tickCount < 2) return;
        Element e = element(a);
        if (e == null || a.getDeltaMovement().lengthSqr() < 0.04) return;
        if (a.getOwner() != null && a.distanceToSqr(a.getOwner()) < 9) return; // у лица стрелка след заслоняет обзор
        level.sendParticles(e.particle(), a.getX(), a.getY(), a.getZ(), 2, 0.04, 0.04, 0.04, 0.01);
    }
}
