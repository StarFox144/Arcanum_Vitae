package arcanum.familiar;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.pathfinder.PathType;

import javax.annotation.Nullable;
import java.util.EnumSet;

/** Цели ИИ приручённого наземного зверя (п. 4.121): под седоком, ждать, идти следом, защищать; приманка — дикому. */
public final class FamiliarGoals {
    private FamiliarGoals() {}

    /** Цель, которая есть только у дикого: приручённому она не нужна. */
    public static Goal wild(Familiar f, Goal goal) {
        return new Gate(goal, () -> !f.isBonded());
    }

    /** Цель, которая есть только у приручённого. */
    public static Goal tame(Familiar f, Goal goal) {
        return new Gate(goal, f::isBonded);
    }

    private static final class Gate extends Goal {
        private final Goal goal;
        private final java.util.function.BooleanSupplier open;

        Gate(Goal goal, java.util.function.BooleanSupplier open) {
            this.goal = goal;
            this.open = open;
            setFlags(goal.getFlags());
        }

        @Override
        public boolean canUse() {
            return open.getAsBoolean() && goal.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return open.getAsBoolean() && goal.canContinueToUse();
        }

        @Override
        public boolean isInterruptable() {
            return goal.isInterruptable();
        }

        @Override
        public void start() {
            goal.start();
        }

        @Override
        public void stop() {
            goal.stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return goal.requiresUpdateEveryTick();
        }

        @Override
        public void tick() {
            goal.tick();
        }
    }

    /** Под седоком сам никуда не идёт. */
    public static final class Ridden extends Goal {
        private final Mob mob;

        public Ridden(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP, Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            return mob.getControllingPassenger() instanceof Player;
        }

        @Override
        public void start() {
            mob.getNavigation().stop();
        }
    }

    /** Ждёт, где велено; отогнали от места — возвращается. */
    public static final class Stay extends Goal {
        private final PathfinderMob mob;
        private final Familiar f;

        public Stay(PathfinderMob mob) {
            this.mob = mob;
            this.f = (Familiar) mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return f.bond().stays() && !mob.isInWater() && mob.getTarget() == null;
        }

        @Override
        public void start() {
            mob.getNavigation().stop();
        }

        @Override
        public void tick() {
            var home = f.bond().home();
            if (home == null) f.bond().home(mob.blockPosition());
            else if (mob.distanceToSqr(home.getCenter()) > 9) {
                if (mob.getNavigation().isDone()) mob.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 1);
            } else if (mob.distanceToSqr(home.getCenter()) < 1.5) mob.getNavigation().stop();
        }
    }

    /** Идёт за хозяином; отстал — переносится к нему. */
    public static final class Follow extends Goal {
        private final PathfinderMob mob;
        private final Familiar f;
        private final double speed;
        private final float from, to, jump;
        @Nullable
        private LivingEntity owner;
        private int recalc;
        private float water;

        /** from — дальше этого пошёл, to — ближе этого встал, jump — дальше этого переносится. */
        public Follow(PathfinderMob mob, double speed, float from, float to, float jump) {
            this.mob = mob;
            this.f = (Familiar) mob;
            this.speed = speed;
            this.from = from;
            this.to = to;
            this.jump = jump;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean free() {
            return f.bond().follows() && !mob.isPassenger() && !mob.isVehicle() && !mob.isLeashed();
        }

        @Override
        public boolean canUse() {
            if (!free()) return false;
            owner = f.getOwner();
            return owner != null && !owner.isSpectator() && mob.distanceToSqr(owner) > from * from;
        }

        @Override
        public boolean canContinueToUse() {
            return free() && owner != null && owner.isAlive() && owner.level() == mob.level() && !mob.getNavigation().isDone() && mob.distanceToSqr(owner) > to * to;
        }

        @Override
        public void start() {
            recalc = 0;
            water = mob.getPathfindingMalus(PathType.WATER);
            mob.setPathfindingMalus(PathType.WATER, 0);
        }

        @Override
        public void stop() {
            owner = null;
            mob.getNavigation().stop();
            mob.setPathfindingMalus(PathType.WATER, water);
        }

        @Override
        public void tick() {
            if (owner == null) return;
            mob.getLookControl().setLookAt(owner, 10f, mob.getMaxHeadXRot());
            if (--recalc > 0) return;
            recalc = adjustedTickDelay(10);
            if (mob.distanceToSqr(owner) > jump * jump) Familiars.catchUp(mob, owner, false);
            else mob.getNavigation().moveTo(owner, speed);
        }
    }

    /** Дикий, почуявший лакомство в руке крадущегося: подходит и стоит рядом. */
    public static final class Lured extends Goal {
        private final PathfinderMob mob;
        private final Familiar f;
        private final double speed;
        @Nullable
        private Player by;

        public Lured(PathfinderMob mob, double speed) {
            this.mob = mob;
            this.f = (Familiar) mob;
            this.speed = speed;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !f.isBonded() && !mob.isBaby() && (by = Familiars.lurer(f)) != null;
        }

        @Override
        public void tick() {
            if (by == null) return;
            mob.getLookControl().setLookAt(by, 30f, mob.getMaxHeadXRot());
            if (mob.distanceToSqr(by) < 5) mob.getNavigation().stop();
            else mob.getNavigation().moveTo(by, speed);
        }

        @Override
        public void stop() {
            by = null;
            mob.getNavigation().stop();
        }
    }

    /** Можно ли напустить: не свой, не чужой питомец, не крипер (подорвётся рядом с хозяином). */
    public static boolean prey(Mob mob, LivingEntity t) {
        return t.isAlive() && t != mob && !Familiars.allied(mob, t) && !(t instanceof Creeper) && !(t instanceof ArmorStand)
                && !(t instanceof OwnableEntity o && o.getOwnerUUID() != null);
    }

    /** Кто ударил хозяина или кого ударил хозяин — тот и цель. */
    public static final class Defend extends TargetGoal {
        private final Familiar f;
        @Nullable
        private LivingEntity found;
        private int by, to;

        public Defend(Mob mob) {
            super(mob, false);
            this.f = (Familiar) mob;
            setFlags(EnumSet.of(Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            if (!f.isBonded() || f.bond().stays()) return false;
            LivingEntity owner = f.getOwner();
            if (owner == null) return false;
            LivingEntity a = owner.getLastHurtByMob();
            if (a != null && owner.getLastHurtByMobTimestamp() != by && fit(a)) {
                found = a;
                return true;
            }
            a = owner.getLastHurtMob();
            if (a != null && owner.getLastHurtMobTimestamp() != to && fit(a)) {
                found = a;
                return true;
            }
            return false;
        }

        private boolean fit(LivingEntity a) {
            return prey(mob, a) && canAttack(a, TargetingConditions.DEFAULT);
        }

        @Override
        public void start() {
            mob.setTarget(found);
            LivingEntity owner = f.getOwner();
            if (owner != null) {
                by = owner.getLastHurtByMobTimestamp();
                to = owner.getLastHurtMobTimestamp();
            }
            super.start();
        }
    }
}
