package arcanum.gear;

import arcanum.ArcanumMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Трофеи зверей дальних земель (п. 4.110) — по одной вещи из добычи каждого зверя:
 * <ul>
 *   <li><b>Венец Инеевого оленя</b> (шлем, рога оленя): холод не берёт (тег {@code freeze_immune_wearables}), кто бьёт
 *   в ближнем бою — покрывается инеем: Медлительность II на 3 секунды.</li>
 *   <li><b>Капюшон Лунной рыси</b> (шлем): крадучись носящего замечают вдвое ближе, удар крадучись — +50 % урона.</li>
 *   <li><b>Накидка Медовика</b> (нагрудник, мех на плечах): пчёлы не нападают; когда здоровья остаётся меньше 30 % —
 *   Регенерация II на 5 секунд, не чаще раза в минуту.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class BeastTrophies {
    private BeastTrophies() {}

    public static final String FROST = "frost_antler_helm";
    public static final String LYNX = "lynx_hood";
    public static final String BRUIN = "bruin_mantle";
    public static final double LYNX_SNEAK_VISIBILITY = 0.5;
    public static final float LYNX_AMBUSH = 1.5f;
    public static final int CHILL_TICKS = 60;
    public static final float BRUIN_LOW = 0.3f;
    public static final int BRUIN_COOLDOWN = 1200;
    static final String BRUIN_TAG = "arcanum_bruin_mended";

    /** Иней на обидчике. */
    public static void chill(LivingEntity wearer, LivingEntity attacker) {
        if (attacker == wearer) return;
        attacker.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, CHILL_TICKS, 1));
        attacker.setTicksFrozen(Math.max(attacker.getTicksFrozen(), attacker.getTicksRequiredToFreeze()));
        if (wearer.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SNOWFLAKE, attacker.getX(), attacker.getY(0.6), attacker.getZ(), 12,
                    attacker.getBbWidth() * 0.4, attacker.getBbHeight() * 0.3, attacker.getBbWidth() * 0.4, 0.02);
            level.playSound(null, attacker.blockPosition(), SoundEvents.POWDER_SNOW_STEP, SoundSource.PLAYERS, 0.8f, 1.13f);
        }
    }

    /** Множитель удара: в капюшоне рыси крадучись — ×1,5. */
    public static float ambush(LivingEntity attacker) {
        return GeoArmorItem.wearing(attacker, EquipmentSlot.HEAD, LYNX) && attacker.isCrouching() ? LYNX_AMBUSH : 1f;
    }

    /**
     * Мех Медовика: здоровья меньше 30 % — Регенерация II на 5 секунд, если с прошлого раза прошла минута ({@code now} —
     * время мира в тиках). Возвращает, сработало ли.
     */
    public static boolean mend(LivingEntity e, long now) {
        if (!GeoArmorItem.wearing(e, EquipmentSlot.CHEST, BRUIN) || e.getHealth() <= 0f) return false;
        if (e.getHealth() >= e.getMaxHealth() * BRUIN_LOW) return false;
        var data = e.getPersistentData();
        if (data.contains(BRUIN_TAG) && now - data.getLong(BRUIN_TAG) < BRUIN_COOLDOWN) return false;
        data.putLong(BRUIN_TAG, now);
        e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        if (e.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.DRIPPING_HONEY, e.getX(), e.getY(0.8), e.getZ(), 10, 0.35, 0.3, 0.35, 0.0);
            level.playSound(null, e.blockPosition(), SoundEvents.HONEY_DRINK, SoundSource.PLAYERS, 0.8f, 0.9f);
        }
        return true;
    }

    @SubscribeEvent
    static void onDamage(LivingIncomingDamageEvent event) {
        DamageSource s = event.getSource();
        LivingEntity victim = event.getEntity();
        if (!(s.getDirectEntity() instanceof LivingEntity attacker) || s.getEntity() != attacker) return;
        float k = ambush(attacker);
        if (k != 1f) event.setAmount(event.getAmount() * k);
        if (!victim.level().isClientSide && GeoArmorItem.wearing(victim, EquipmentSlot.HEAD, FROST)) chill(victim, attacker);
    }

    @SubscribeEvent
    static void onHurt(LivingDamageEvent.Post event) {
        LivingEntity e = event.getEntity();
        if (!e.level().isClientSide) mend(e, e.level().getGameTime());
    }

    @SubscribeEvent
    static void onVisibility(LivingEvent.LivingVisibilityEvent event) {
        LivingEntity e = event.getEntity();
        if (e.isCrouching() && GeoArmorItem.wearing(e, EquipmentSlot.HEAD, LYNX)) event.modifyVisibility(LYNX_SNEAK_VISIBILITY);
    }

    @SubscribeEvent
    static void onTarget(LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof Bee && event.getNewAboutToBeSetTarget() instanceof LivingEntity t
                && GeoArmorItem.wearing(t, EquipmentSlot.CHEST, BRUIN)) event.setCanceled(true);
    }
}
