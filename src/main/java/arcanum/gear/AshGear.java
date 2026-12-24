package arcanum.gear;

import arcanum.ArcanumMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Пепельные латы (п. 4.110): тяжёлая броня из пепельного железа Изнанки — защита как у алмаза, прочность 2,5, стойкость
 * к отбрасыванию 0,1 за часть (её даёт материал). Огонь: каждая часть гасит 25 % урона от огня и лавы, полный набор —
 * весь. Угли-шипы: кто бьёт носящего в ближнем бою, вспыхивает на секунду за часть и получает 0,5 урона за часть.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class AshGear {
    private AshGear() {}

    public static final String MODEL = "ash_armor";
    public static final float FIRE_STEP = 0.25f;
    public static final float EMBER_DAMAGE = 0.5f;

    public static int pieces(LivingEntity e) {
        return GeoArmorItem.pieces(e, MODEL);
    }

    /** Доля огненного урона, которая проходит сквозь латы. */
    public static float fireFactor(int pieces) {
        return Math.max(0f, 1f - FIRE_STEP * pieces);
    }

    /** Угли-шипы: обидчик вспыхивает и обжигается (урон — «шипы» носящего, чтобы два пепельных рыцаря не жгли друг друга вечно). */
    public static void ember(LivingEntity wearer, LivingEntity attacker, int pieces) {
        if (pieces <= 0 || attacker == wearer) return;
        attacker.igniteForSeconds(pieces);
        attacker.hurt(wearer.damageSources().thorns(wearer), EMBER_DAMAGE * pieces);
        if (wearer.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.FLAME, attacker.getX(), attacker.getY(0.5), attacker.getZ(), 6 + 2 * pieces,
                    attacker.getBbWidth() * 0.4, attacker.getBbHeight() * 0.3, attacker.getBbWidth() * 0.4, 0.02);
            level.sendParticles(ParticleTypes.SMALL_FLAME, wearer.getX(), wearer.getY(0.6), wearer.getZ(), 4 + pieces,
                    0.35, 0.4, 0.35, 0.01);
            level.playSound(null, attacker.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.35f, 1.18f);
        }
    }

    @SubscribeEvent
    static void onDamage(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        int n = pieces(e);
        if (n == 0) return;
        DamageSource s = event.getSource();
        if (s.is(DamageTypeTags.IS_FIRE)) {
            float f = fireFactor(n);
            if (f <= 0f) event.setCanceled(true);
            else event.setAmount(event.getAmount() * f);
            return;
        }
        if (e.level().isClientSide || s.is(DamageTypes.THORNS)) return;
        if (s.getDirectEntity() instanceof LivingEntity attacker && s.getEntity() == attacker) ember(e, attacker, n);
    }
}
