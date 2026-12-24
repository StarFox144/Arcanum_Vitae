package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.gear.Weapons;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/**
 * Отклик на удары оружием мода (п. 4.55, 4.130): попадание — в точке, куда смотрит бьющий, со стилем оружия
 * ({@link WeaponStyle}) и силой по заряду удара. Вспышку, осколки, отдачу и звук показывает клиент (StrikeFx) — в миг,
 * когда клинок доходит до цели.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class FxEvents {
    private FxEvents() {}

    @SubscribeEvent
    static void onHit(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level) || !(event.getSource().getEntity() instanceof Player p)
                || event.getSource().getDirectEntity() != p) return;
        var held = p.getMainHandItem();
        String name = BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
        WeaponStyle style = arcanum.ArcanumMod.ID.equals(BuiltInRegistries.ITEM.getKey(held.getItem()).getNamespace()) ? WeaponStyle.of(name) : null;
        if (style == null) return;
        float charge = p.getAttackStrengthScale(0.5f);
        // условия крита — как у ванили; удар кинжалом в спину — тоже крит
        boolean crit = charge > 0.9f && p.fallDistance > 0f && !p.onGround() && !p.onClimbable() && !p.isInWater()
                && !p.hasEffect(MobEffects.BLINDNESS) && !p.isPassenger() && !p.isSprinting();
        boolean back = held.getItem() instanceof Weapons.Dagger && Weapons.behind(p, target);
        boolean heavy = WeaponStyle.heavy(name);
        Vec3 at = contact(p, target);
        strike(level, at, at.subtract(p.getEyePosition()), style, crit || back, heavy, WeaponStyle.piercing(name),
                (0.55f + 0.45f * charge) * (heavy ? 1.2f : 1f) * (back ? 1.3f : 1f));
    }

    /** Куда пришёлся удар: где взгляд входит в тело, а мимо — ближайшая к глазам точка середины тела. */
    public static Vec3 contact(LivingEntity attacker, LivingEntity target) {
        Vec3 eye = attacker.getEyePosition();
        AABB box = target.getBoundingBox();
        Vec3 look = box.clip(eye, eye.add(attacker.getLookAngle().scale(7))).orElse(null);
        if (look != null) return look;
        return new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY + target.getBbHeight() * 0.35, box.minY + target.getBbHeight() * 0.8),
                Math.clamp(eye.z, box.minZ, box.maxZ));
    }

    /** Попадание оружием: dir — откуда пришёлся удар. */
    public static void strike(ServerLevel level, Vec3 at, Vec3 dir, WeaponStyle style, boolean crit, boolean heavy, boolean pierce, float strength) {
        Fx.send(level, Fx.Kind.STRIKE, at, dir.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : dir.normalize(), style.pack(crit, heavy, pierce), strength);
    }
}
