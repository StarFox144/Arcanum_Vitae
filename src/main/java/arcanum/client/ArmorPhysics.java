package arcanum.client;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.model.GeoModel;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Физика висящих деталей брони (п. 4.73, упор в ноги и забрало — п. 4.77): плащ, табарды, набедренники, полы,
 * подвески и кушак отстают при беге, взлетают при падении и прыжке, отклоняются на поворотах, крадучись отходят
 * от тела — и раскачиваются по инерции.
 * <p>
 * Цели — как у ванильного плаща игрока (отстающая «точка плаща» xCloak/yCloak/zCloak, шаг, присед), поверх — пружина
 * с затуханием для каждого звена: нижние звенья мягче, поэтому запаздывают и болтаются сильнее.
 * <p>
 * Детали над ногами упираются в них ({@link Hanging}): угол ноги считается так же, как в {@link
 * net.minecraft.client.model.HumanoidModel} (cos шага × 1.4 × размах); деталь не может уйти за переднюю (у задних —
 * за заднюю) поверхность бедра. Нога на шаге толкает набедренник вперёд, он отлетает, падает обратно и отскакивает
 * от бедра — бьётся о ногу. Поднятое забрало не заперто и подпрыгивает на шагах.
 * <p>
 * Повороты задаются костям-обёрткам {@code phys_*} (GenArt {@code phys}): их не трогают анимации, поэтому значение
 * ставится целиком каждый кадр и не копится. Состояние — на сущность, шаг — раз в кадр (части брони рисуются по очереди).
 */
final class ArmorPhysics {
    private ArmorPhysics() {}

    /** Угол (градусы, как в ключевых кадрах) и его скорость. */
    static final class Spring {
        float a, v;

        void step(float target, float k, float c, float dt) {
            v += (k * (target - a) - c * v) * dt;
            a += v * dt;
        }

        void set(float target) {
            a = target;
            v = 0;
        }
    }

    /**
     * Маятник с упором: угол a — от тела наружу (градусы; у передних деталей — вперёд, у задних — назад). Упор — угол
     * поверхности ноги в той же мере: деталь не уходит за него, а налетев — отскакивает (bounce — доля скорости).
     */
    static final class Hanging {
        float a, v;
        /** Удар о ногу в этом кадре — скорость налёта (град/с), 0 — не было. */
        float hit;

        void step(float target, float k, float c, float dt, float stop, float stopVel, float bounce) {
            v += (k * (target - a) - c * v) * dt;
            a += v * dt;
            hit = 0f;
            if (a < stop) {
                a = stop;
                float rel = v - stopVel;
                if (rel < 0f) {
                    hit = -rel;
                    v = stopVel - rel * bounce;
                }
            }
        }

        void set(float target) {
            a = target;
            v = 0;
        }
    }

    static final class State {
        long nanos;
        long used;
        float legR, legL; // угол бёдер вперёд в прошлом кадре (градусы)
        final Spring backX = new Spring(), backZ = new Spring(), midX = new Spring(), midZ = new Spring(),
                lowX = new Spring(), lowZ = new Spring(), frontX = new Spring(), frontZ = new Spring(),
                pendX = new Spring(), pendZ = new Spring(), visor = new Spring(), flapLowR = new Spring(), flapLowL = new Spring();
        final Hanging tassetR = new Hanging(), tassetL = new Hanging(), tabard = new Hanging(), tabardB = new Hanging(),
                flapR = new Hanging(), flapL = new Hanging(), cape = new Hanging();
    }

    private static final Map<Integer, State> STATES = new HashMap<>();
    /** Предел скорости бедра (град/с): ванильный шаг бегом — около 400. */
    static final float LEG_SPEED = 500f;
    private static int calls;

    /** Поставить повороты костей-обёрток этой модели брони по движению носителя. */
    static void apply(GeoModel<?> model, LivingEntity e, float pt) {
        State s = update(e, pt);
        // назад — «+» (как у плаща), вперёд — «−» (у передних деталей «+» прижимает к ногам)
        set(model, "phys_cape", s.cape.a, s.backZ.a);
        set(model, "phys_cape_mid", s.midX.a, s.midZ.a);
        set(model, "phys_cape_low", s.lowX.a, s.lowZ.a);
        set(model, "phys_tabard_b", s.tabardB.a, 0.8f * s.backZ.a);
        set(model, "phys_tabard", -s.tabard.a, 0.5f * s.frontZ.a);
        set(model, "phys_tasset", -s.tabard.a, s.frontZ.a);
        set(model, "phys_tasset_r", -s.tassetR.a, 0.4f * s.frontZ.a);
        set(model, "phys_tasset_l", -s.tassetL.a, 0.4f * s.frontZ.a);
        set(model, "phys_flap_r", -s.flapR.a, 0.4f * s.frontZ.a);
        set(model, "phys_flap_l", -s.flapL.a, 0.4f * s.frontZ.a);
        set(model, "phys_flap_low_r", -s.flapLowR.a, 0);
        set(model, "phys_flap_low_l", -s.flapLowL.a, 0);
        set(model, "phys_talisman_r", s.pendX.a, s.pendZ.a);
        set(model, "phys_talisman_l", s.pendX.a, s.pendZ.a);
        set(model, "phys_sash", 0.7f * s.pendX.a, s.pendZ.a);
        // лапы шкуры на груди (Накидка Медовика, п. 4.115): грудь не пускает назад, вперёд — слабее пол; ноги до них не достают
        set(model, "phys_paw_r", -pawAngle(s.pendX.a, s.legL), 0.5f * s.pendZ.a);
        set(model, "phys_paw_l", -pawAngle(s.pendX.a, s.legR), 0.5f * s.pendZ.a);
        set(model, "phys_visor", s.visor.a, 0);
    }

    /** Отклонение висящей лапы вперёд (градусы): на шаге чуть качается, в падении поднимается, назад не идёт. */
    static float pawAngle(float pend, float leg) {
        return Mth.clamp(2f - 0.5f * pend + 0.14f * leg, 0f, 25f);
    }

    /** GeckoLib при загрузке меняет знак поворотов x и y — так же и здесь, чтобы «+» значил то же, что в анимациях. */
    private static void set(GeoModel<?> model, String bone, float x, float z) {
        model.getBone(bone).ifPresent(b -> {
            b.setRotX((float) -Math.toRadians(x));
            b.setRotZ((float) Math.toRadians(z));
        });
    }

    /** Угол бедра вперёд (градусы) — как HumanoidModel.setupAnim: cos(шаг · 0.6662) · 1.4 · размах; верхом — вперёд. */
    static float legForward(LivingEntity e, float pt, boolean right) {
        if (e.isPassenger()) return 81f;
        float pos = e.walkAnimation.position(pt), speed = Math.min(1f, e.walkAnimation.speed(pt));
        float xRot = Mth.cos(pos * 0.6662f + (right ? 0f : Mth.PI)) * 1.4f * speed;
        return -xRot * Mth.RAD_TO_DEG;
    }

    static State update(LivingEntity e, float pt) {
        long now = System.nanoTime();
        if (++calls % 600 == 0) purge(now);
        State s = STATES.computeIfAbsent(e.getId(), id -> new State());
        s.used = now;
        boolean first = s.nanos == 0;
        float dt = first ? 0f : (now - s.nanos) / 1e9f;
        if (!first && dt < 0.002f) return s; // тот же кадр — другая часть брони
        s.nanos = now;
        float realDt = dt; // скорость ноги — по настоящему времени: при редких кадрах шаг интегрирования урезан
        dt = Math.min(dt, 0.05f);

        float back, side, lift, step = 0f, crouch = e.isCrouching() ? 25f : 0f;
        if (e instanceof Player p) {
            double cx = Mth.lerp(pt, p.xCloakO, p.xCloak) - Mth.lerp(pt, p.xo, p.getX());
            double cy = Mth.lerp(pt, p.yCloakO, p.yCloak) - Mth.lerp(pt, p.yo, p.getY());
            double cz = Mth.lerp(pt, p.zCloakO, p.zCloak) - Mth.lerp(pt, p.zo, p.getZ());
            float yaw = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot) * Mth.DEG_TO_RAD;
            double sin = Mth.sin(yaw), cos = -Mth.cos(yaw);
            lift = Mth.clamp((float) cy * 10f, -6f, 32f);
            back = Mth.clamp((float) (cx * sin + cz * cos) * 100f, 0f, 150f);
            side = Mth.clamp((float) (cx * cos - cz * sin) * 100f, -20f, 20f);
            step = Mth.sin(Mth.lerp(pt, p.walkDistO, p.walkDist) * 6f) * 32f * Mth.lerp(pt, p.oBob, p.bob);
        } else {
            // не игрок (стойка, моб): по скорости — без отстающей точки плаща
            Vec3 v = e.getDeltaMovement();
            float yaw = e.yBodyRot * Mth.DEG_TO_RAD;
            double fwd = -v.x * Mth.sin(yaw) + v.z * Mth.cos(yaw), lat = v.x * Mth.cos(yaw) + v.z * Mth.sin(yaw);
            back = Mth.clamp((float) fwd * 160f, 0f, 150f);
            side = Mth.clamp((float) lat * 100f, -20f, 20f);
            lift = Mth.clamp((float) -v.y * 20f, -6f, 32f);
        }
        float fall = Math.max(0f, lift);
        float cape = back / 2f + lift + step + crouch;
        float frontT = Math.min(8f, back * 0.08f) - fall * 0.7f - crouch * 0.6f;
        float pendT = Math.min(30f, back * 0.25f) - fall * 0.6f - crouch * 0.5f;
        // бёдра: угол вперёд и его скорость; упоры — передняя (у задних деталей — задняя) поверхность бедра
        float legR = legForward(e, pt, true), legL = legForward(e, pt, false);
        float velR = first ? 0f : Mth.clamp((legR - s.legR) / Math.max(realDt, 1e-3f), -LEG_SPEED, LEG_SPEED);
        float velL = first ? 0f : Mth.clamp((legL - s.legL) / Math.max(realDt, 1e-3f), -LEG_SPEED, LEG_SPEED);
        s.legR = legR;
        s.legL = legL;
        float front = -frontT; // вперёд — «+»
        if (first) {
            s.cape.set(cape);
            s.backZ.set(side / 2f);
            s.midX.set(0.3f * cape);
            s.lowX.set(0.3f * cape);
            s.tabardB.set(0.7f * cape);
            s.frontX.set(frontT);
            s.tabard.set(Math.max(2f + 0.6f * front, Math.max(legR, legL) * 0.8f + 1.5f));
            s.tassetR.set(Math.max(3f + front, legR + 2f));
            s.tassetL.set(Math.max(3f + front, legL + 2f));
            s.flapR.set(Math.max(2f + 0.8f * front, legR + 1.5f));
            s.flapL.set(Math.max(2f + 0.8f * front, legL + 1.5f));
            s.pendX.set(pendT);
            return s;
        }
        // звенья: верх плаща — тугой, ниже — мягче (запаздывают), подвески — самые мягкие и почти без затухания
        float legBack = Math.max(-legR, -legL);
        s.cape.step(cape, 70f, 12f, dt, legBack * 0.45f, 0f, 0.2f); // икры, уходя назад, подталкивают плащ
        s.backZ.step(side / 2f, 60f, 10f, dt);
        s.midX.step(0.3f * cape, 40f, 7f, dt);
        s.midZ.step(0.25f * side, 35f, 6f, dt);
        s.lowX.step(0.3f * cape, 26f, 5f, dt);
        s.lowZ.step(0.25f * side, 24f, 4.5f, dt);
        s.frontX.step(frontT, 50f, 9f, dt);
        s.frontZ.step(0.4f * side, 45f, 8f, dt);
        s.pendX.step(pendT, 22f, 3.2f, dt);
        s.pendZ.step(0.8f * side, 20f, 3f, dt);
        // п. 4.77: детали над ногами — маятники с упором в бедро; толчок ноги, отлёт, падение и отскок от неё
        s.tassetR.step(3f + front, 45f, 2.6f, dt, legR + 2f, velR, 0.35f);
        s.tassetL.step(3f + front, 45f, 2.6f, dt, legL + 2f, velL, 0.35f);
        boolean rightAhead = legR >= legL;
        s.tabard.step(2f + 0.6f * front, 32f, 2.2f, dt, Math.max(legR, legL) * 0.8f + 1.5f, (rightAhead ? velR : velL) * 0.8f, 0.3f);
        s.tabardB.step(0.7f * cape, 35f, 3f, dt, legBack * 0.8f + 1f, -(rightAhead ? velL : velR) * 0.8f, 0.3f);
        s.flapR.step(2f + 0.8f * front, 36f, 3.4f, dt, legR + 1.5f, velR, 0.2f);
        s.flapL.step(2f + 0.8f * front, 36f, 3.4f, dt, legL + 1.5f, velL, 0.2f);
        // нижнее звено полы — ткань: отстаёт от верхнего и догоняет волной, за голень не уходит
        s.flapLowR.step(-0.35f * s.flapR.v * 0.05f, 28f, 2.4f, dt);
        s.flapLowL.step(-0.35f * s.flapL.v * 0.05f, 28f, 2.4f, dt);
        if (s.flapR.a + s.flapLowR.a < legR + 1f) s.flapLowR.a = legR + 1f - s.flapR.a;
        if (s.flapL.a + s.flapLowL.a < legL + 1f) s.flapLowL.a = legL + 1f - s.flapL.a;
        // забрало: не заперто — подпрыгивает на шагах и при ударах набедренников, при падении задирается
        float kick = (s.tassetR.hit + s.tassetL.hit) * 0.004f;
        s.visor.v += kick * (e.tickCount % 2 == 0 ? 1 : -1);
        s.visor.step(0.6f * step - 0.5f * fall, 85f, 3.2f, dt);
        s.visor.a = Mth.clamp(s.visor.a, -18f, 12f);
        return s;
    }

    private static void purge(long now) {
        for (Iterator<State> it = STATES.values().iterator(); it.hasNext(); ) {
            if (now - it.next().used > 10_000_000_000L) it.remove();
        }
    }
}
