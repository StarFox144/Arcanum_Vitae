package arcanum.boss;

import arcanum.boss.logic.BossMotion;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.function.ObjIntConsumer;
import java.util.function.Supplier;

/**
 * Появление и гибель боссов по ступеням (п. 4.118).
 * <ul>
 *   <li><b>Появление</b> ({@link Arrival}): арена будит босса — он собирается, вырастает, сплетается (анимация «arise»);
 *       всё это время он неуязвим и ничего не делает. Запускают только места призыва в игре ({@code arise()}), сам по
 *       себе созданный босс (команда ванили, тест) готов к бою сразу.</li>
 *   <li><b>Гибель</b>: вместо ванильных 20 тиков — столько, сколько длится сцена «death»; добыча и награды — сразу, в die(),
 *       а кадры (колени, рвущиеся нити, последний взрыв) отсчитывает {@link #tickDeath}.</li>
 * </ul>
 * Кадр анимации T секунд — это тик {@link #at}: контроллер сначала 5 тиков переходит к первому кадру.
 */
public final class BossStage {
    private BossStage() {}

    /** Босс, который гибнет и появляется по ступеням. */
    public interface Staged {
        /** 0 — в бою, 1 — появляется, 2 — ждёт своей очереди и ещё не виден. */
        default int arrival() {
            return 0;
        }

        default boolean arising() {
            return arrival() != 0;
        }
    }

    /** Длины сцен в тиках — в чистом классе, их сверяет с анимациями модульный тест. */
    public static final Map<String, Integer> DEATH = BossMotion.DEATH, ARISE = BossMotion.ARISE;

    public static int deathTicks(String model) {
        return BossMotion.deathTicks(model);
    }

    public static int ariseTicks(String model) {
        return BossMotion.ariseTicks(model);
    }

    /** Тик гибели, на который приходится кадр анимации «death» (секунды). */
    public static int at(double seconds) {
        return BossMotion.at(seconds);
    }

    /** Замена LivingEntity.tickDeath: своя длина, на каждом тике сервера — кадр сцены. */
    static void tickDeath(LivingEntity e, String model, @Nullable ObjIntConsumer<ServerLevel> frame) {
        e.deathTime++;
        if (!(e.level() instanceof ServerLevel level) || e.isRemoved()) return;
        if (frame != null) frame.accept(level, e.deathTime);
        if (e.deathTime < deathTicks(model)) return;
        // без ванильного белого облачка: у каждого босса свой последний кадр
        e.remove(Entity.RemovalReason.KILLED);
    }

    /** Последний взрыв гибели (волны, вихрь искр, тряска) — в кадр, где тело рушится, а не в миг удара. */
    static void finale(ServerLevel level, LivingEntity e, int color, float strength) {
        Fx.send(level, Fx.Kind.BOSS_DEATH, e.position(), color, strength);
        level.playSound(null, e.blockPosition(), Reg.sfx("fx.boss_death"), SoundSource.HOSTILE, 1.5f * strength, 1f);
    }

    /** Огоньки цвета {@code rgb} облаком вокруг точки. */
    static void motes(ServerLevel level, Vec3 at, int rgb, int n, double spread, double speed) {
        level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), 0xD0000000 | rgb & 0xFFFFFF), at.x, at.y, at.z, n, spread, spread * 0.8, spread, speed);
    }

    /** Сражён: больше не скользит по инерции. */
    static void still(LivingEntity e) {
        e.setDeltaMovement(0, Math.min(0, e.getDeltaMovement().y), 0);
        e.hurtMarked = true;
    }

    /** Появление одного босса: состояние для клиентов — в синхронизированных данных, счёт — на сервере. */
    static final class Arrival {
        private final LivingEntity boss;
        private final EntityDataAccessor<Integer> data;
        private final Supplier<String> model;
        private int wait, age, length;

        Arrival(LivingEntity boss, EntityDataAccessor<Integer> data, Supplier<String> model) {
            this.boss = boss;
            this.data = data;
            this.model = model;
        }

        /** Начать; {@code wait} — столько тиков босс ещё не виден (голоса Хора вступают по очереди). */
        void begin(int wait) {
            this.length = ARISE.get(BossAnims.animName(model.get()));
            this.wait = wait;
            this.age = 0;
            boss.getEntityData().set(data, wait > 0 ? 2 : 1);
            Player near = boss.level().getNearestPlayer(boss.getX(), boss.getY(), boss.getZ(), 40, false);
            if (near == null) return;
            float yaw = (float) (Mth.atan2(near.getZ() - boss.getZ(), near.getX() - boss.getX()) * Mth.RAD_TO_DEG) - 90f;
            boss.setYRot(yaw);
            boss.yRotO = yaw;
            boss.setYBodyRot(yaw);
            boss.yBodyRotO = yaw;
            boss.setYHeadRot(yaw);
            boss.yHeadRotO = yaw;
        }

        boolean active() {
            return boss.getEntityData().get(data) != 0;
        }

        /** Раз в тик на сервере; {@code frame} — кадр сцены (тик от начала). true — ещё появляется. */
        boolean tick(ServerLevel level, ObjIntConsumer<ServerLevel> frame) {
            if (!active()) return false;
            boss.setDeltaMovement(0, boss.isNoGravity() ? 0 : boss.getDeltaMovement().y, 0);
            if (wait > 0) {
                if (--wait == 0) boss.getEntityData().set(data, 1);
                return true;
            }
            frame.accept(level, age);
            if (++age < length) return true;
            boss.getEntityData().set(data, 0);
            return false;
        }
    }
}
