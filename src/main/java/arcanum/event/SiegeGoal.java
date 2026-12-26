package arcanum.event;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.event.logic.EventMath;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.EnumSet;

/** Порченый багровой ночи идёт к башне и, если рядом нет никого из защитников, тянет силу из её сердца. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class SiegeGoal extends Goal {
    /** Защитник ближе этого важнее сердца. */
    private static final double FOE = 14;
    private final Mob mob;
    private final BlockPos heart;
    private int repath, gnaw;
    /** Ближе всего к сердцу за эту дорогу и сколько тактов назад; столько без толку — и порченый выбирается сам. */
    private double best = Double.MAX_VALUE;
    private int stalled;
    private static final int STUCK = 200;

    private SiegeGoal(Mob mob, BlockPos heart) {
        this.mob = mob;
        this.heart = heart;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    static void give(Mob mob) {
        NbtUtils.readBlockPos(mob.getPersistentData(), "arcanum_siege").ifPresent(h -> mob.goalSelector.addGoal(0, new SiegeGoal(mob, h)));
    }

    /** Цели мобов не сохраняются: после загрузки мира осаждающим напоминают, куда они шли. */
    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() && event.getEntity() instanceof Mob m && !event.getLevel().isClientSide && m.getPersistentData().contains("arcanum_siege")) give(m);
    }

    @Override
    public boolean canUse() {
        LivingEntity t = mob.getTarget();
        if (t != null && t.isAlive() && mob.distanceToSqr(t) < FOE * FOE) {
            if (defends(t)) return false;
            mob.setTarget(null); // олень в стороне — не повод бросить осаду
        }
        return mob.level() instanceof ServerLevel level && WorldEvents.now(level) == EventMath.Kind.CRIMSON && siege(level) != null;
    }

    /** Игрок, голем или чей-то питомец; дикое зверьё — нет. */
    private static boolean defends(LivingEntity t) {
        return !(t instanceof Animal) || t instanceof OwnableEntity own && own.getOwnerUUID() != null;
    }

    private CrimsonNight.Siege siege(ServerLevel level) {
        CrimsonNight.Siege s = WorldEvents.of(level).crimson.siege(heart);
        return s == null || s.over() ? null : s;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        double dx = heart.getX() + 0.5 - mob.getX(), dz = heart.getZ() + 0.5 - mob.getZ(), d = Math.sqrt(dx * dx + dz * dz);
        mob.getLookControl().setLookAt(heart.getX() + 0.5, heart.getY() + 0.5, heart.getZ() + 0.5, 30, 60);
        if (d <= CrimsonNight.DRAIN) {
            mob.getNavigation().stop();
            CrimsonNight.Siege s = siege(level);
            if (++gnaw >= EventMath.GNAW && s != null) {
                gnaw = 0;
                if (mob instanceof software.bernie.geckolib.animatable.GeoEntity g) BossAnims.play(g, "attack");
                s.drain(level, mob);
            }
            return;
        }
        if (d < best - 1) {
            best = d;
            stalled = 0;
        } else if (++stalled >= STUCK) { // овраг, вода, чужая стена: из-за одного застрявшего волна бы не кончилась
            stalled = 0;
            best = Double.MAX_VALUE;
            CrimsonNight.dig(level, mob, heart);
            repath = 0;
        }
        if (--repath > 0) return;
        repath = 20 + mob.getRandom().nextInt(10);
        // к подножию: своя точка в кольце, чтобы не толпиться
        double a = Math.atan2(-dz, -dx) + (mob.getId() % 7 - 3) * 0.12, r = CrimsonNight.DRAIN - 1;
        int x = Mth.floor(heart.getX() + 0.5 + Math.cos(a) * r), z = Mth.floor(heart.getZ() + 0.5 + Math.sin(a) * r);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        mob.getNavigation().moveTo(x + 0.5, y, z + 0.5, 1.15);
    }
}
