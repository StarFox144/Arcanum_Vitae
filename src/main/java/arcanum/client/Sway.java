package arcanum.client;

import arcanum.boss.logic.BossMath;
import arcanum.boss.logic.BossMotion;
import arcanum.boss.logic.BossMotion.Part;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Инерция мягких частей боссов (п. 4.118): волосы, вуали, подолы, ленты, цепи, крылья отстают от движения, качаются
 * после остановки и свисают вниз, как бы ни наклонилось тело.
 * <p>
 * Каждая часть — упругий маятник: её кончик в мире тянется пружиной туда, где он стоит по анимации, а воздух его тормозит;
 * поворот кости — от анимации к этому кончику. Родители считаются раньше детей, поэтому прядь хлещет: корень, потом кончик.
 * Шаг, поворот корпуса, взмах, вздрагивание — всё это двигает точку крепления, отдельно учитывать их не нужно.
 */
public final class Sway {
    private Sway() {}

    /** Кость с её свойствами; tip — вектор от точки крепления к середине части (в осях кости, в блоках). */
    private record Joint(GeoBone bone, Part part, Vector3f tip, float length) {}

    /** Все мягкие кости одной модели, родители раньше детей. */
    private record Rig(GeoBone anchor, List<Joint> joints) {}

    /** Состояние одного существа: кончики в мире, их скорость и где им полагалось быть кадр назад. */
    private static final class State {
        Rig rig;
        double[] at, want;
        float[] speed;
        float time = Float.NaN;
        /** Куда смотрело тело и где стояло кадр назад. */
        float yaw;
        Vec3 body = Vec3.ZERO;
    }

    private static final Map<String, Rig> RIGS = new HashMap<>();
    private static final Map<LivingEntity, State> STATES = new WeakHashMap<>();
    /** Отладочная сцена: без инерции (сравнить). */
    public static boolean off;

    /** Дополнить позу, уже расставленную анимацией. {@code scale} — размер модели (блоков на 16 пикселей). */
    static void apply(LivingEntity e, String model, Function<String, java.util.Optional<GeoBone>> bones, float partial, float scale) {
        if (off || !BossMotion.PARTS.containsKey(model)) return;
        GeoBone root = bones.apply("root").orElse(null);
        if (root == null) return;
        Rig rig = RIGS.get(model);
        if (rig == null || rig.anchor != root) { // модели перечитаны — кости уже другие
            rig = new Rig(root, new ArrayList<>());
            collect(root, model, rig.joints);
            RIGS.put(model, rig);
        }
        State s = STATES.computeIfAbsent(e, k -> new State());
        int n = rig.joints.size();
        if (s.rig != rig) {
            s.rig = rig;
            s.at = new double[n * 3];
            s.want = new double[n * 3];
            s.speed = new float[n * 3];
            s.time = Float.NaN;
        }
        float now = e.tickCount + partial, dt = now - s.time;
        boolean fresh = !(dt >= 0f && dt < 12f);
        s.time = now;
        int steps = fresh ? 0 : Mth.ceil(dt / 0.5f);
        float h = steps == 0 ? 0f : dt / steps;
        Vec3 at = e.getPosition(partial);
        float yaw = Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot), spin = fresh ? 0f : Mth.wrapDegrees(s.yaw - yaw) * Mth.DEG_TO_RAD;
        Quaternionf turn = new Quaternionf().rotationY((180f - yaw) * Mth.DEG_TO_RAD), back = turn.conjugate(new Quaternionf());
        Vec3 was = s.body;
        s.yaw = yaw;
        s.body = at;
        Vector3f pivot = new Vector3f(), rest = new Vector3f(), aim = new Vector3f(), want = new Vector3f(), out = new Vector3f();
        for (int i = 0; i < n; i++) {
            Joint j = rig.joints.get(i);
            GeoBone b = j.bone;
            Part p = j.part;
            Matrix4f m = new Matrix4f();
            Quaternionf parent = new Quaternionf();
            if (b.getParent() != null) frame(b.getParent(), m, parent);
            float size = m.getColumn(1, new Vector3f()).length() * 0.5f + m.getColumn(0, new Vector3f()).length() * 0.5f;
            Quaternionf local = new Quaternionf().rotationZYX(b.getRotZ(), b.getRotY(), b.getRotX());
            m.transformPosition(pivot.set((b.getPivotX() - b.getPosX()) / 16f, (b.getPivotY() + b.getPosY()) / 16f, (b.getPivotZ() + b.getPosZ()) / 16f));
            // куда смотрит часть по анимации; тяжёлую тянет к отвесу
            parent.transform(local.transform(rest.set(j.tip))).normalize();
            aim.set(rest);
            if (p.hang() > 0f) aim.mul(1f - p.hang()).add(0f, -p.hang(), 0f);
            if (aim.lengthSquared() < 1e-4f) aim.set(rest);
            aim.normalize();
            float reach = j.length * scale;
            turn.transform(want.set(pivot).mul(scale).fma(reach, aim));
            double[] to = {at.x + want.x, at.y + want.y, at.z + want.z};
            int q = i * 3;
            if (p.turn() > 0f && spin != 0f) { // эта часть поворачивается вместе с телом
                float c = Mth.cos(spin * p.turn()), d = Mth.sin(spin * p.turn());
                spin(s.at, q, was, c, d);
                spin(s.want, q, was, c, d);
                float vx = s.speed[q], vz = s.speed[q + 2];
                s.speed[q] = vx * c + vz * d;
                s.speed[q + 2] = vz * c - vx * d;
            }
            double jump = fresh ? 1e9 : Math.abs(to[0] - s.want[q]) + Math.abs(to[1] - s.want[q + 1]) + Math.abs(to[2] - s.want[q + 2]);
            if (jump > 3.0 + 1.5 * dt) { // только что увидели или телепорт — всё на своих местах
                for (int k = 0; k < 3; k++) {
                    s.at[q + k] = to[k];
                    s.speed[q + k] = 0f;
                }
            } else {
                for (int st = 1; st <= steps; st++) {
                    double f = (double) st / steps;
                    for (int k = 0; k < 3; k++) {
                        double goal = s.want[q + k] + (to[k] - s.want[q + k]) * f;
                        s.speed[q + k] += (float) (p.stiff() * p.stiff() * (goal - s.at[q + k]) - 2f * p.damp() * p.stiff() * s.speed[q + k]) * h;
                        s.at[q + k] += s.speed[q + k] * h;
                    }
                }
            }
            for (int k = 0; k < 3; k++) s.want[q + k] = to[k];
            float live = Mth.clamp((size - 0.35f) / 0.3f, 0f, 1f); // сплющенного (появление, гибель) не качаем
            if (live <= 0f) continue;
            back.transform(want.set((float) (s.at[q] - to[0]), (float) (s.at[q + 1] - to[1]), (float) (s.at[q + 2] - to[2])));
            // внутрь тела — слабее, чем наружу
            out.set(pivot.x + aim.x * j.length, 0f, pivot.z + aim.z * j.length);
            if (out.lengthSquared() > 1e-4f) {
                out.normalize();
                float in = want.dot(out);
                if (in < 0f) want.fma(-0.7f * in, out);
            }
            // отклонение от нынешнего направления — плавно до предела
            want.fma(-want.dot(aim), aim);
            float off = want.length();
            if (off > 1e-5f) {
                float max = p.max() * Mth.DEG_TO_RAD, angle = max * (float) Math.tanh(Math.atan2(off, reach) / max);
                aim.mul(Mth.cos(angle)).fma(Mth.sin(angle) / off, want).normalize();
            }
            Quaternionf swing = new Quaternionf().rotationTo(rest, aim);
            if (live < 1f) swing.slerp(new Quaternionf(), 1f - live);
            Quaternionf r = parent.conjugate(new Quaternionf()).mul(swing).mul(parent).mul(local).normalize();
            double[] angles = BossMath.angles(r.x, r.y, r.z, r.w, b.getRotZ());
            if (!Double.isFinite(angles[0] + angles[1] + angles[2])) continue;
            b.setRotX((float) angles[0]);
            b.setRotY((float) angles[1]);
            b.setRotZ((float) angles[2]);
            b.resetStateChanges(); // иначе GeckoLib примет поворот за анимацию и не вернёт кость на место в следующем кадре
        }
    }

    /** Повернуть точку вокруг вертикали через тело. */
    private static void spin(double[] p, int q, Vec3 body, float cos, float sin) {
        double x = p[q] - body.x, z = p[q + 2] - body.z;
        p[q] = body.x + x * cos + z * sin;
        p[q + 2] = body.z + z * cos - x * sin;
    }

    /** Матрица кости (как RenderUtil.prepMatrixForBone по всей цепочке) и отдельно её поворот без масштабов. */
    private static void frame(GeoBone b, Matrix4f m, Quaternionf q) {
        if (b.getParent() != null) frame(b.getParent(), m, q);
        float px = b.getPivotX() / 16f, py = b.getPivotY() / 16f, pz = b.getPivotZ() / 16f;
        Quaternionf r = new Quaternionf().rotationZYX(b.getRotZ(), b.getRotY(), b.getRotX());
        m.translate(-b.getPosX() / 16f + px, b.getPosY() / 16f + py, b.getPosZ() / 16f + pz).rotate(r)
                .scale(b.getScaleX(), b.getScaleY(), b.getScaleZ()).translate(-px, -py, -pz);
        q.mul(r);
    }

    private static void collect(GeoBone b, String model, List<Joint> to) {
        Part p = BossMotion.part(model, b.getName());
        if (p != null) {
            float[] sum = new float[4];
            middle(b, sum);
            if (sum[3] > 0f) {
                Vector3f tip = new Vector3f(sum[0] / sum[3] - b.getPivotX() / 16f, sum[1] / sum[3] - b.getPivotY() / 16f, sum[2] / sum[3] - b.getPivotZ() / 16f);
                // юбка-колокол, шлейф: середина сбоку от крепления не важна — часть с серединой в самой точке крепления не качается
                float len = tip.length();
                if (len > 0.03f) to.add(new Joint(b, p, tip.normalize(), Math.max(0.12f, len * 1.5f)));
            }
        }
        for (GeoBone c : b.getChildBones()) collect(c, model, to);
    }

    /** Сумма вершин кости и всего, что на ней висит. */
    private static void middle(GeoBone b, float[] sum) {
        for (GeoCube c : b.getCubes()) {
            for (GeoQuad quad : c.quads()) {
                if (quad == null) continue;
                for (GeoVertex v : quad.vertices()) {
                    sum[0] += v.position().x();
                    sum[1] += v.position().y();
                    sum[2] += v.position().z();
                    sum[3]++;
                }
            }
        }
        for (GeoBone c : b.getChildBones()) middle(c, sum);
    }
}
