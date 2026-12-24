package arcanum.brew;

import arcanum.ArcanumMod;
import arcanum.brew.logic.BrewMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.gear.Weapons;
import arcanum.staff.EtherStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Что делают выпитые настои (п. 4.126) и сытный эффект «Уют» от блюд. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class BrewEffects {
    private BrewEffects() {}

    // ---------- эффекты ----------

    /** Простой эффект: всё поведение — в событиях ниже, свойства — модификаторами. */
    public static class Plain extends MobEffect {
        public Plain(MobEffectCategory category, int color) {
            super(category, color);
        }
    }

    public static MobEffect create(Brew brew) {
        Plain e = new Plain(MobEffectCategory.BENEFICIAL, brew.color);
        if (brew == Brew.STONESKIN) {
            e.addAttributeModifier(Attributes.KNOCKBACK_RESISTANCE, ArcanumMod.rl("stoneskin"), 1.0, AttributeModifier.Operation.ADD_VALUE);
            e.addAttributeModifier(Attributes.MOVEMENT_SPEED, ArcanumMod.rl("stoneskin_slow"), -BrewMath.STONE_SLOW, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        }
        return e;
    }

    /** «Уют»: если тебя пять секунд не трогали, раны понемногу затягиваются. */
    public static class Cozy extends MobEffect {
        public Cozy() {
            super(MobEffectCategory.BENEFICIAL, 0xF0A860);
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
            return duration % 60 == 0;
        }

        @Override
        public boolean applyEffectTick(LivingEntity e, int amplifier) {
            if (e.tickCount - e.getLastHurtByMobTimestamp() > 100 && e.getHealth() < e.getMaxHealth()) e.heal(1);
            return true;
        }
    }

    public static Holder<MobEffect> effect(Brew brew) {
        return Reg.BREW_EFFECTS.get(brew);
    }

    public static MobEffectInstance instance(Brew brew) {
        return new MobEffectInstance(effect(brew), brew.ticks, 0, false, false, true);
    }

    public static boolean has(LivingEntity e, Brew brew) {
        return e.hasEffect(effect(brew));
    }

    /** Боссов настои не каменят, не тянут и не сбивают с цели. */
    static boolean boss(LivingEntity e) {
        return e.getType().is(net.neoforged.neoforge.common.Tags.EntityTypes.BOSSES);
    }

    public static void drink(LivingEntity e, Brew brew) {
        e.addEffect(instance(brew));
        if (brew == Brew.TRUESIGHT) e.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, brew.ticks, 0, false, false, true));
        if (brew == Brew.HONEYWARD) e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0, false, false, true));
        if (brew == Brew.UMBRAL) {
            e.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, brew.ticks, 0, false, false, true));
            if (e.level() instanceof ServerLevel level)
                for (Mob m : level.getEntitiesOfClass(Mob.class, e.getBoundingBox().inflate(32), m -> m.getTarget() == e)) m.setTarget(null);
        }
        if (e.level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.BLOOM, e.position().add(0, 0.05, 0), brew.color, 1f);
            level.playSound(null, e.blockPosition(), Reg.sfx("item.elixir.drink"), SoundSource.PLAYERS, 0.8f, 1f);
        }
    }

    // ---------- удары ----------

    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide) return;
        if (has(e, Brew.STONESKIN) && !event.getSource().is(DamageTypeTags.BYPASSES_RESISTANCE)) event.setAmount(BrewMath.stone(event.getAmount()));
        if (has(e, Brew.HONEYWARD) && event.getSource().getDirectEntity() instanceof LivingEntity foe && foe != e) {
            foe.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, BrewMath.WARD_STICK, 2), e);
            foe.addEffect(Fx.hex(MobEffects.WEAKNESS, BrewMath.WARD_STICK, 0), e);
            Fx.send((ServerLevel) e.level(), Fx.Kind.SPLASH, foe.position().add(0, foe.getBbHeight() * 0.5, 0), Brew.HONEYWARD.color, 0.6f);
        }
    }

    /** Искры сами бьют — и не должны плодить новые. */
    private static boolean arcing;

    /** Громовая жила: удар рукой перескакивает на двух врагов рядом. */
    @SubscribeEvent
    static void onDamaged(LivingDamageEvent.Post event) {
        if (arcing || !(event.getSource().getDirectEntity() instanceof LivingEntity by) || event.getSource().getEntity() != by) return;
        if (!(by.level() instanceof ServerLevel level)) return;
        if (has(by, Brew.UMBRAL)) reveal(by);
        if (has(by, Brew.STORMBLOOD) && event.getNewDamage() > 0) arc(level, by, event.getEntity(), BrewMath.STORM_JUMPS, BrewMath.STORM_DAMAGE, BrewMath.STORM_RANGE);
    }

    /** Молния от {@code first} по ближайшим врагам {@code by}: каждый следующий — ближайший к прошлому. */
    public static int arc(ServerLevel level, LivingEntity by, LivingEntity first, int jumps, float damage, double range) {
        List<LivingEntity> hit = new ArrayList<>(List.of(first));
        LivingEntity last = first;
        arcing = true;
        try {
            for (int i = 0; i < jumps; i++) {
                LivingEntity from = last, next = null;
                double best = range * range;
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, from.getBoundingBox().inflate(range), e -> !hit.contains(e) && Weapons.fair(by, e))) {
                    double d = e.distanceToSqr(from);
                    if (d < best) {
                        best = d;
                        next = e;
                    }
                }
                if (next == null) break;
                Vec3 a = from.getBoundingBox().getCenter(), b = next.getBoundingBox().getCenter();
                Fx.send(level, Fx.Kind.ARC, a, b.subtract(a), Brew.STORMBLOOD.color, 0.8f);
                next.invulnerableTime = 0;
                next.hurt(level.damageSources().indirectMagic(by, by), damage);
                hit.add(next);
                last = next;
            }
        } finally {
            arcing = false;
        }
        return hit.size() - 1;
    }

    /** Сумеречный плащ спадает с первым ударом. */
    public static void reveal(LivingEntity e) {
        if (!e.removeEffect(effect(Brew.UMBRAL))) return;
        e.removeEffect(MobEffects.INVISIBILITY);
        if (e.level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.GUST, e.position().add(0, 1, 0), new Vec3(0, 0.6, 0), Brew.UMBRAL.color, 0.8f);
    }

    /** Мобы не замечают укрытого плащом, пока он не подойдёт вплотную. */
    @SubscribeEvent
    static void onTarget(LivingChangeTargetEvent event) {
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (target != null && has(target, Brew.UMBRAL) && event.getEntity().distanceTo(target) > BrewMath.CLOAK_NEAR) event.setCanceled(true);
    }

    // ---------- Искра Феникса ----------

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onDeath(LivingDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (!(e.level() instanceof ServerLevel level) || !has(e, Brew.PHOENIX) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        event.setCanceled(true);
        e.removeEffect(effect(Brew.PHOENIX));
        arcanum.core.Milestones.award(e, "phoenix");
        e.setHealth(Math.min(e.getMaxHealth(), BrewMath.PHOENIX_HEALTH));
        e.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 300, 0, false, false, true));
        e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 160, 1, false, false, true));
        for (LivingEntity foe : level.getEntitiesOfClass(LivingEntity.class, e.getBoundingBox().inflate(BrewMath.PHOENIX_RADIUS), f -> Weapons.fair(e, f))) {
            foe.igniteForSeconds(5);
            foe.hurt(level.damageSources().indirectMagic(e, e), BrewMath.PHOENIX_BURN);
            Vec3 out = foe.position().subtract(e.position()).multiply(1, 0, 1).normalize().scale(0.9);
            foe.push(out.x, 0.35, out.z);
        }
        Fx.send(level, Fx.Kind.FIREBURST, e.position().add(0, 0.6, 0), Brew.PHOENIX.color, 2.2f);
        Fx.send(level, Fx.Kind.CRAFT, e.position().add(0, 0.1, 0), 0xFFC860, 1.6f);
        level.playSound(null, e.blockPosition(), Reg.sfx("item.elixir.phoenix"), SoundSource.PLAYERS, 1.2f, 1f);
    }

    // ---------- отскок и эфир ----------

    /** Толчок ждёт тика: сразу после падения игра обнуляет скорость. Своя таблица у клиента и у сервера. */
    private static final Map<LivingEntity, Double> HOPS = new WeakHashMap<>(), CLIENT_HOPS = new WeakHashMap<>();

    @SubscribeEvent
    static void onFall(LivingFallEvent event) {
        LivingEntity e = event.getEntity();
        if (!has(e, Brew.BOUNCE)) return;
        double v = e.isShiftKeyDown() ? 0 : BrewMath.bounce(event.getDistance());
        event.setCanceled(true);
        if (v <= 0) return;
        if (e instanceof Player) (e.level().isClientSide ? CLIENT_HOPS : HOPS).put(e, v);
        else e.setDeltaMovement(e.getDeltaMovement().x, v, e.getDeltaMovement().z);
        if (e.level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.SPLASH, e.position().add(0, 0.1, 0), Brew.BOUNCE.color, 0.8f);
            level.playSound(null, e.blockPosition(), Reg.sfx("item.elixir.bounce"), SoundSource.PLAYERS, 0.7f, 0.9f + e.getRandom().nextFloat() * 0.2f);
        }
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        Double hop = (p.level().isClientSide ? CLIENT_HOPS : HOPS).remove(p);
        if (hop != null) {
            p.setDeltaMovement(p.getDeltaMovement().x, hop, p.getDeltaMovement().z);
            p.setOnGround(false);
        }
        if (!p.level().isClientSide && p.tickCount % 20 == 0 && has(p, Brew.ETHER_TIDE)) tide(p);
    }

    /** Эфирный прилив: посохи и батареи при себе понемногу наполняются. */
    public static float tide(Player p) {
        float left = BrewMath.TIDE_RATE;
        for (int i = 0; i < p.getInventory().getContainerSize() && left > 0; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!EtherStore.holds(s)) continue;
            float add = Math.min(left, EtherStore.capacity(s) - EtherStore.ether(s));
            if (add <= 0) continue;
            EtherStore.set(s, EtherStore.ether(s) + add);
            left -= add;
        }
        return BrewMath.TIDE_RATE - left;
    }
}
