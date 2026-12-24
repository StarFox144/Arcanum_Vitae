package arcanum.brew;

import arcanum.ArcanumMod;
import arcanum.brew.logic.BrewMath;
import arcanum.core.Fx;
import arcanum.gear.Weapons;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

/** То, что остаётся на месте разбитой колбы: эфирная воронка и сумрак (п. 4.126). Живёт секунды, в мир не пишется. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class BrewCloud {
    private record Live(ServerLevel level, BrewCloud cloud) {}

    private static final List<Live> LIVE = new ArrayList<>();

    private final Brew brew;
    private final Vec3 at;
    @Nullable
    private final Entity owner;
    private int left;

    BrewCloud(Brew brew, Vec3 at, @Nullable Entity owner, int ticks) {
        this.brew = brew;
        this.at = at;
        this.owner = owner;
        this.left = ticks;
    }

    static void add(ServerLevel level, BrewCloud cloud) {
        LIVE.add(new Live(level, cloud));
    }

    private void tick(ServerLevel level) {
        left--;
        double r = brew == Brew.ETHER_TIDE ? BrewMath.PULL_RADIUS : BrewMath.SPLASH;
        List<LivingEntity> in = level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r), e -> e.position().distanceTo(at) <= r);
        if (brew == Brew.ETHER_TIDE) {
            for (LivingEntity e : in) {
                if (!Weapons.fair(owner, e) || BrewEffects.boss(e)) continue;
                Vec3 to = at.subtract(e.position());
                double k = BrewMath.pull(to.length());
                if (k <= 0) continue;
                e.setDeltaMovement(e.getDeltaMovement().scale(0.8).add(to.normalize().scale(k)).add(0, e.onGround() ? 0.06 : 0, 0));
                e.hurtMarked = true;
                e.resetFallDistance();
            }
            if (left % 10 == 0) Fx.send(level, Fx.Kind.VORTEX, at.add(0, 0.6, 0), brew.color, (float) BrewMath.PULL_RADIUS * 0.5f);
            return;
        }
        // сумрак: враги слепнут и теряют цель, хозяин и друзья в нём невидимы
        if (left % 5 == 0) {
            for (LivingEntity e : in) {
                if (Weapons.fair(owner, e)) {
                    e.addEffect(Fx.hex(MobEffects.BLINDNESS, 40, 0));
                    if (e instanceof Mob m && !BrewEffects.boss(e)) {
                        m.setTarget(null);
                        m.getNavigation().stop();
                    }
                } else e.addEffect(Fx.hex(MobEffects.INVISIBILITY, 60, 0));
            }
            for (int i = 0; i < 6; i++) {
                double a = level.random.nextDouble() * Math.PI * 2, d = Math.sqrt(level.random.nextDouble()) * r;
                level.sendParticles(Fx.puff(i % 2 == 0 ? 0x2A2244 : 0x4A3E78, 1.6f), at.x + Math.cos(a) * d, at.y + 0.3 + level.random.nextDouble() * 1.2, at.z + Math.sin(a) * d, 1, 0, 0, 0, 0);
            }
        }
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (LIVE.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) return;
        for (Iterator<Live> it = LIVE.iterator(); it.hasNext(); ) {
            Live l = it.next();
            if (l.level != level) continue;
            l.cloud.tick(level);
            if (l.cloud.left <= 0) it.remove();
        }
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        LIVE.clear();
    }
}
