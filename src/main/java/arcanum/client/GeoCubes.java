package arcanum.client;

import arcanum.ArcanumMod;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.util.RenderUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Вывод кубов GeckoLib без лишней работы (п. 4.153): у боссов по три-четыре тысячи брусков, а обычный путь на каждую
 * вершину создаёт объекты и рисует слой свечения второй раз целиком. Здесь грани кости один раз сложены в массивы, и:
 * <ul>
 *   <li>в слое свечения выводятся только грани, на которых в текстуре _glow что-то нарисовано;</li>
 *   <li>у непрозрачных моделей не выводятся грани, отвёрнутые от камеры ({@code cull}): их закрывает сам брусок.</li>
 * </ul>
 * Форма та же, что у GeckoLib, а свет мягче: округлые детали сложены из ступеней, и у каждой ступени своя яркость —
 * на щеках и юбках выходили полосы. Поэтому нормаль для света — средняя по граням вокруг ({@link #soften}). Живёт вместе со своим рендерером — при перезагрузке ресурсов создаётся заново.
 */
final class GeoCubes {
    /** Грани кости: по 12 чисел положения, 8 — развёртки, 3 — нормали, 12 — нормали для света (по углам); boxes — сами бруски; back — можно ли не рисовать грань со
     * спины: 0 — нельзя (плоскость, дыры), 1 — брусок непрозрачный, 2 — брусок просвечивает. */
    private record Quads(int n, float[] pos, float[] uv, float[] normal, float[] shade, byte[] flat, byte[] back, List<Box> boxes, boolean below) {}

    /** Брусок кости: положение (поворот вокруг своей точки) и границы до поворота. */
    private record Box(Matrix4f at, Vector3f lo, Vector3f hi) {}

    private final Map<GeoBone, Quads> cache = new IdentityHashMap<>();
    private final Mask mask;
    private final ResourceLocation texture;
    private final boolean glow, shell;

    /**
     * @param glow  текстура — слой свечения: пустые грани не нужны; иначе — основная: по ней видно, где модель сквозная
     * @param shell у просвечивающих деталей оставить только наружную стенку ({@link #open})
     */
    GeoCubes(ResourceLocation texture, boolean glow, boolean shell) {
        this.mask = Mask.read(texture, glow);
        this.texture = texture;
        this.glow = glow;
        this.shell = shell && !glow;
    }

    ResourceLocation texture() {
        return texture;
    }

    /** Есть ли что рисовать в кости или в её детях. */
    boolean any(GeoBone bone) {
        Quads q = quads(bone);
        return q.n > 0 || q.below;
    }

    private Quads quads(GeoBone bone) {
        Quads q = cache.get(bone);
        if (q != null) return q;
        GeoBone top = bone;
        while (top.getParent() != null) top = top.getParent();
        List<Quads> parts = new ArrayList<>();
        List<Matrix4f> rest = new ArrayList<>();
        gather(top, new Matrix4f(), parts, rest);
        // счёт долгий (у Матери — полсекунды), поэтому в стороне: до его конца у граней обычные нормали, разница едва видна
        if (!glow) net.minecraft.Util.backgroundExecutor().execute(() -> soften(parts, rest));
        return cache.get(bone);
    }

    /** Сложить грани всех костей дерева и запомнить, где каждая кость стоит в исходной позе модели. */
    private boolean gather(GeoBone bone, Matrix4f parent, List<Quads> parts, List<Matrix4f> rest) {
        BoneSnapshot at = bone.getInitialSnapshot();
        float px = bone.getPivotX() / 16f, py = bone.getPivotY() / 16f, pz = bone.getPivotZ() / 16f;
        Matrix4f m = new Matrix4f(parent).translate(px, py, pz)
                .rotateZ(at == null ? bone.getRotZ() : at.getRotZ()).rotateY(at == null ? bone.getRotY() : at.getRotY()).rotateX(at == null ? bone.getRotX() : at.getRotX())
                .translate(-px, -py, -pz);
        boolean below = false;
        for (GeoBone c : bone.getChildBones()) below |= gather(c, m, parts, rest);
        Quads q = bake(bone, below);
        cache.put(bone, q);
        if (q.n > 0) {
            parts.add(q);
            rest.add(m);
        }
        return q.n > 0 || below;
    }

    private Quads bake(GeoBone bone, boolean below) {
        int max = 0;
        for (GeoCube c : bone.getCubes()) max += c.quads().length;
        float[] pos = new float[max * 12], uv = new float[max * 8], normal = new float[max * 3];
        byte[] flat = new byte[max];
        byte[] back = new byte[max];
        List<Box> boxes = new ArrayList<>();
        List<Veil> veils = shell ? veils(bone) : List.of();
        int n = 0;
        for (GeoCube cube : bone.getCubes()) {
            PoseStack pose = new PoseStack();
            RenderUtil.translateToPivotPoint(pose, cube);
            RenderUtil.rotateMatrixAroundCube(pose, cube);
            RenderUtil.translateAwayFromPivotPoint(pose, cube);
            Matrix4f m = pose.last().pose();
            Matrix3f mn = pose.last().normal();
            boolean solid = !glow; // все шесть граней на месте и без дыр — изнанку не увидеть
            int faces = 0;
            for (GeoQuad quad : cube.quads()) {
                if (quad == null) continue;
                faces++;
                solid &= mask.full(quad);
            }
            byte closed = (byte) (glow || faces < 6 || cube.size().x() * cube.size().y() * cube.size().z() == 0 ? 0 : solid ? 1 : 2);
            byte bits = (byte) ((cube.size().x() == 0 ? 1 : 0) | (cube.size().y() == 0 ? 2 : 0) | (cube.size().z() == 0 ? 4 : 0));
            if (closed != 0) {
                Vector3f lo = new Vector3f(Float.MAX_VALUE), hi = new Vector3f(-Float.MAX_VALUE);
                for (GeoQuad quad : cube.quads()) for (GeoVertex vertex : quad.vertices()) {
                    lo.min(vertex.position());
                    hi.max(vertex.position());
                }
                boxes.add(new Box(m, lo, hi));
            }
            for (GeoQuad quad : cube.quads()) {
                if (quad == null || glow && !mask.any(quad)) continue;
                Vector3f q = mn.transform(new Vector3f(quad.normal()));
                for (float[] part : closed == 2 && shell ? open(quad, cube, veils) : WHOLE) {
                    if (n == max) {
                        max = max * 3 / 2 + 8;
                        pos = Arrays.copyOf(pos, max * 12);
                        uv = Arrays.copyOf(uv, max * 8);
                        normal = Arrays.copyOf(normal, max * 3);
                        flat = Arrays.copyOf(flat, max);
                        back = Arrays.copyOf(back, max);
                    }
                    GeoVertex[] c = quad.vertices();
                    for (int v = 0; v < 4; v++) {
                        float s = part[v == 1 || v == 2 ? 2 : 0], t = part[v >= 2 ? 3 : 1];
                        Vector4f p = m.transform(new Vector4f(at(c, s, t), 1f));
                        pos[n * 12 + v * 3] = p.x();
                        pos[n * 12 + v * 3 + 1] = p.y();
                        pos[n * 12 + v * 3 + 2] = p.z();
                        uv[n * 8 + v * 2] = mix(c[0].texU(), c[1].texU(), c[2].texU(), c[3].texU(), s, t);
                        uv[n * 8 + v * 2 + 1] = mix(c[0].texV(), c[1].texV(), c[2].texV(), c[3].texV(), s, t);
                    }
                    normal[n * 3] = q.x();
                    normal[n * 3 + 1] = q.y();
                    normal[n * 3 + 2] = q.z();
                    flat[n] = bits;
                    back[n] = closed;
                    n++;
                }
            }
        }
        float[] shade = new float[glow ? 0 : max * 12];
        for (int i = 0; i < shade.length; i++) shade[i] = normal[i / 12 * 3 + i % 3];
        return new Quads(n, pos, uv, normal, shade, flat, back, boxes, below);
    }

    private static final List<float[]> WHOLE = List.of(new float[]{0f, 0f, 1f, 1f});

    private static float mix(float a, float b, float c, float d, float s, float t) {
        return (a * (1 - s) + b * s) * (1 - t) + (d * (1 - s) + c * s) * t;
    }

    /** Точка грани: s — доля пути от угла 0 к углу 1, t — от угла 0 к углу 3. */
    private static Vector3f at(GeoVertex[] c, float s, float t) {
        Vector3f a = c[0].position(), b = c[1].position(), e = c[2].position(), d = c[3].position();
        return new Vector3f(mix(a.x(), b.x(), e.x(), d.x(), s, t), mix(a.y(), b.y(), e.y(), d.y(), s, t), mix(a.z(), b.z(), e.z(), d.z(), s, t));
    }

    /** Просвечивающий брусок кости: границы и наименьшая непрозрачность его граней. */
    private record Veil(GeoCube cube, Vector3f lo, Vector3f hi, int alpha) {}

    private List<Veil> veils(GeoBone bone) {
        List<Veil> all = new ArrayList<>();
        for (GeoCube cube : bone.getCubes()) {
            if (cube.rotation().lengthSqr() > 1e-8) continue;
            Vector3f lo = new Vector3f(Float.MAX_VALUE), hi = new Vector3f(-Float.MAX_VALUE);
            int alpha = 255;
            for (GeoQuad quad : cube.quads()) {
                if (quad == null) continue;
                alpha = Math.min(alpha, mask.alpha(quad));
                for (GeoVertex vertex : quad.vertices()) {
                    lo.min(vertex.position());
                    hi.max(vertex.position());
                }
            }
            if (alpha < 255) all.add(new Veil(cube, lo, hi, alpha));
        }
        return all;
    }

    /**
     * Какие куски грани просвечивающего бруска видны снаружи (п. 4.158). Округлый студень сложен из десятков брусков, и сквозь стенку
     * проступали все их внутренние грани: слизь выглядела стопкой пластин и почти не просвечивала. Закрывают грань только бруски
     * той же кости и той же прозрачности: ядро внутри студня остаётся видно.
     *
     * @return куски в долях сторон грани: s0, t0, s1, t1
     */
    private static List<float[]> open(GeoQuad quad, GeoCube own, List<Veil> veils) {
        Veil self = null;
        for (Veil v : veils) if (v.cube == own) self = v;
        if (self == null) return WHOLE;
        GeoVertex[] c = quad.vertices();
        Vector3f a = c[0].position(), b = c[1].position(), d = c[3].position(), n = quad.normal();
        int k = Math.abs(n.x()) > 0.5f ? 0 : Math.abs(n.y()) > 0.5f ? 1 : 2, i = (k + 1) % 3, j = (k + 2) % 3;
        if (Math.abs(b.get(i) - a.get(i)) < Math.abs(b.get(j) - a.get(j))) {
            int swap = i;
            i = j;
            j = swap;
        }
        float ls = b.get(i) - a.get(i), lt = d.get(j) - a.get(j), plane = a.get(k);
        if (Math.abs(ls) < 1e-5f || Math.abs(lt) < 1e-5f) return WHOLE;
        List<float[]> parts = new ArrayList<>(WHOLE);
        for (Veil v : veils) {
            if (v == self || Math.abs(v.alpha - self.alpha) > SAME || v.lo.get(k) >= plane || v.hi.get(k) <= plane) continue;
            float s0 = (v.lo.get(i) - a.get(i)) / ls, s1 = (v.hi.get(i) - a.get(i)) / ls, t0 = (v.lo.get(j) - a.get(j)) / lt, t1 = (v.hi.get(j) - a.get(j)) / lt;
            parts = without(parts, Math.min(s0, s1), Math.min(t0, t1), Math.max(s0, s1), Math.max(t0, t1), SLIVER / Math.abs(ls), SLIVER / Math.abs(lt));
            if (parts.isEmpty()) break;
        }
        return parts;
    }

    /** Насколько может отличаться непрозрачность деталей одного студня. */
    private static final int SAME = 14;
    /** Полоски тоньше этого (в блоках) не рисуются: их и так не видно. */
    private static final float SLIVER = 0.02f / 16f;

    /** Вычесть из кусков прямоугольник. */
    private static List<float[]> without(List<float[]> parts, float s0, float t0, float s1, float t1, float ds, float dt) {
        List<float[]> out = new ArrayList<>();
        for (float[] p : parts) {
            if (s0 >= p[2] || s1 <= p[0] || t0 >= p[3] || t1 <= p[1]) {
                out.add(p);
                continue;
            }
            float lo = Math.max(t0, p[1]), hi = Math.min(t1, p[3]);
            if (t0 - p[1] > dt) out.add(new float[]{p[0], p[1], p[2], t0});
            if (p[3] - t1 > dt) out.add(new float[]{p[0], t1, p[2], p[3]});
            if (s0 - p[0] > ds) out.add(new float[]{p[0], lo, s0, hi});
            if (p[2] - s1 > ds) out.add(new float[]{s1, lo, p[2], hi});
        }
        return out;
    }

    /** Клетка над моделью при сглаживании нормалей — один пиксель модели. */
    private static final float CELL = 1f / 16f;
    /** Доля сглаженной нормали: у ступеней округлых деталей свет почти ровный, но грани остаются различимы. */
    private static final float SOFT = 0.86f;

    /**
     * Нормали для света: площади граней вокруг складываются отдельно для шести сторон, и каждая грань берёт среднее
     * ({@link Points}). Ступени округлой детали получают нормаль той поверхности, которую они изображают, а у
     * большой плоской грани рядом только она сама, поэтому камни и ящики остаются гранёными. Считается по всей модели в
     * исходной позе: внутри одной кости торцы звеньев (лепесток юбки — три кости) давали полосу на каждом стыке.
     * <p>В счёт идут только открытые участки: бруски головы проходят её насквозь, наружу торчит край в треть пикселя, и по
     * спрятанной середине бок ступеньки выходил тёмной чертой на щеке. У такой грани нормаль своя в каждом углу.
     */
    private static void soften(List<Quads> parts, List<Matrix4f> rest) {
        int all = parts.size();
        float[][] where = new float[all][], look = new float[all][], open = new float[all][];
        float[] lo = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, hi = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Vector3f t = new Vector3f();
        for (int k = 0; k < all; k++) {
            Quads q = parts.get(k);
            where[k] = new float[q.n * 12];
            look[k] = new float[q.n * 3];
            open[k] = new float[q.n];
            for (int i = 0; i < q.n * 12; i += 3) {
                rest.get(k).transformPosition(t.set(q.pos[i], q.pos[i + 1], q.pos[i + 2]));
                for (int a = 0; a < 3; a++) {
                    float v = where[k][i + a] = t.get(a);
                    lo[a] = Math.min(lo[a], v);
                    hi[a] = Math.max(hi[a], v);
                }
            }
            for (int i = 0; i < q.n * 3; i += 3) {
                rest.get(k).transformDirection(t.set(q.normal[i], q.normal[i + 1], q.normal[i + 2]));
                for (int a = 0; a < 3; a++) look[k][i + a] = t.get(a);
            }
        }
        float cell = Math.max(CELL, (float) Math.cbrt((hi[0] - lo[0]) * (hi[1] - lo[1]) * (hi[2] - lo[2]) / 500_000f));
        int[] d = new int[3];
        for (int a = 0; a < 3; a++) {
            lo[a] -= 1.5f * cell;
            d[a] = Mth.ceil((hi[a] - lo[a]) / cell) + 3;
        }
        Grid grid = new Grid(d, lo, cell);
        Solid solid = new Solid(grid);
        Points near = new Points(grid);
        for (int k = 0; k < all; k++) for (Box b : parts.get(k).boxes) solid.add(new Matrix4f(rest.get(k)).mul(b.at), b.lo, b.hi);
        // 1: собрать точки открытых участков
        for (int k = 0; k < all; k++) {
            for (int i = 0; i < parts.get(k).n; i++) if (parts.get(k).flat[i] == 0) open[k][i] = near.patch(where[k], look[k], i, solid, null);
        }
        // 2: собрать среднее вокруг грани и вокруг каждого её угла
        float[] whole = new float[6], corner = new float[6];
        Vector3f flat = new Vector3f();
        for (int k = 0; k < all; k++) {
            Quads q = parts.get(k);
            Matrix4f back = rest.get(k).invert(new Matrix4f());
            for (int i = 0; i < q.n; i++) {
                if (q.flat[i] != 0) continue;
                float nx = look[k][i * 3], ny = look[k][i * 3 + 1], nz = look[k][i * 3 + 2];
                Arrays.fill(whole, 0f);
                if (open[k][i] > 0f) near.patch(where[k], look[k], i, solid, whole);
                boolean seen = mean(whole, nx, ny, nz, flat);
                float own = 1f - Mth.clamp((open[k][i] - 0.4f) / 0.3f, 0f, 1f); // грань почти вся внутри — нормаль у каждого угла своя
                for (int v = 0; v < 4; v++) {
                    t.set(flat);
                    if (own > 0f) {
                        Arrays.fill(corner, 0f);
                        int p = i * 12 + v * 3;
                        near.take(where[k][p], where[k][p + 1], where[k][p + 2], 1f, corner);
                        Vector3f c = new Vector3f();
                        if (mean(corner, nx, ny, nz, c)) t.lerp(c, seen ? own : 1f);
                        else if (!seen) continue;
                    }
                    t.lerp(new Vector3f(nx, ny, nz), 1f - SOFT);
                    float len = t.length();
                    if (len < 1e-3f) continue;
                    back.transformDirection(t.div(len));
                    q.shade[i * 12 + v * 3] = t.x();
                    q.shade[i * 12 + v * 3 + 1] = t.y();
                    q.shade[i * 12 + v * 3 + 2] = t.z();
                }
            }
        }
    }

    /** Направление по суммам шести сторон; встречные грани не в счёт: у тонкой пластины лицо и спина иначе гасили бы друг друга. */
    private static boolean mean(float[] sum, float nx, float ny, float nz, Vector3f to) {
        float under = LOW + (1f - LOW) * Mth.clamp(-2f * ny, 0f, 1f); // подошва лапы не должна темнить её бока
        to.set(around(sum, 0, nx, 1f), around(sum, 1, ny, under), around(sum, 2, nz, 1f));
        float len = to.length();
        if (len < 1e-7f) {
            to.set(nx, ny, nz);
            return false;
        }
        to.div(len);
        return true;
    }

    private static float around(float[] sum, int axis, float n, float minus) {
        return sum[axis * 2] * Mth.clamp(1f + 2f * n, 0f, 1f) - minus * sum[axis * 2 + 1] * Mth.clamp(1f - 2f * n, 0f, 1f);
    }

    /** Докуда грань берёт соседей и насколько глубоко за спиной соседа ещё можно быть, чтобы он шёл в счёт (в блоках). */
    private static final float REACH = 2.1f / 16f, NEAR = 0.4f / 16f, DEEP = 1.1f / 16f;
    /** Доля нижних граней в свете боковых. */
    private static final float LOW = 0.2f;

    /** Клетки над моделью. */
    private record Grid(int[] d, float[] lo, float cell) {
        int size() {
            return d[0] * d[1] * d[2];
        }

        int at(float v, int axis) {
            return Mth.clamp(Mth.floor((v - lo[axis]) / cell), 0, d[axis] - 1);
        }
    }

    /**
     * Точки открытых участков граней (п. 4.160). Раньше площади складывались в сетку с шагом в пиксель, и у тонких деталей
     * противоположные бока гасили друг друга: верх каждой ступени на пальцах и рогах оставался ярким, бок тёмным — лапа рыси
     * выглядела контурной картой. Здесь у точки спрашивают соседей: те, за чьей спиной она глубоко, — это другая сторона
     * детали, их свет её не касается.
     */
    private static final class Points {
        private final Grid grid;
        private final int[] head;
        /** По 7 чисел: место, нормаль, площадь. */
        private float[] item = new float[7 << 13];
        private int[] next = new int[1 << 13];
        private int count;

        Points(Grid grid) {
            this.grid = grid;
            head = new int[grid.size()];
            Arrays.fill(head, -1);
        }

        /**
         * Обойти открытые точки грани (не реже чем через полпикселя): запомнить их или, если дан {@code sum}, собрать свет соседей.
         * Открыта ли точка, проверяется у каждой, а в счёт идут группы два на два: соседей у каждой сотни, и без групп босс
         * считался три-четыре секунды.
         *
         * @return какая доля грани открыта
         */
        float patch(float[] pos, float[] normal, int i, Solid solid, float[] sum) {
            int p = i * 12;
            float ux = pos[p + 3] - pos[p], uy = pos[p + 4] - pos[p + 1], uz = pos[p + 5] - pos[p + 2];
            float vx = pos[p + 9] - pos[p], vy = pos[p + 10] - pos[p + 1], vz = pos[p + 11] - pos[p + 2];
            float lu = Mth.sqrt(ux * ux + uy * uy + uz * uz), lv = Mth.sqrt(vx * vx + vy * vy + vz * vz);
            int nu = Mth.clamp(Mth.ceil(lu / grid.cell * 2f), 1, 48), nv = Mth.clamp(Mth.ceil(lv / grid.cell * 2f), 1, 48);
            float area = lu * lv / (nu * nv), nx = normal[i * 3], ny = normal[i * 3 + 1], nz = normal[i * 3 + 2];
            int open = 0;
            for (int a0 = 0; a0 < nu; a0 += 2) for (int b0 = 0; b0 < nv; b0 += 2) {
                int seen = 0;
                float gx = 0f, gy = 0f, gz = 0f;
                for (int a = a0; a < Math.min(nu, a0 + 2); a++) for (int b = b0; b < Math.min(nv, b0 + 2); b++) {
                    float s = (a + 0.5f) / nu, t = (b + 0.5f) / nv;
                    float x = pos[p] + ux * s + vx * t, y = pos[p + 1] + uy * s + vy * t, z = pos[p + 2] + uz * s + vz * t;
                    if (solid.inside(x + nx * PEEK, y + ny * PEEK, z + nz * PEEK)) continue;
                    seen++;
                    gx += x;
                    gy += y;
                    gz += z;
                }
                if (seen == 0) continue;
                open += seen;
                if (sum != null) take(gx / seen, gy / seen, gz / seen, seen, sum);
                else put(gx / seen, gy / seen, gz / seen, nx, ny, nz, area * seen);
            }
            return (float) open / (nu * nv);
        }

        private void put(float px, float py, float pz, float nx, float ny, float nz, float area) {
            if (count == next.length) {
                next = Arrays.copyOf(next, count * 2);
                item = Arrays.copyOf(item, count * 14);
            }
            int at = count * 7, cell = (grid.at(px, 0) * grid.d[1] + grid.at(py, 1)) * grid.d[2] + grid.at(pz, 2);
            item[at] = px;
            item[at + 1] = py;
            item[at + 2] = pz;
            item[at + 3] = nx;
            item[at + 4] = ny;
            item[at + 5] = nz;
            item[at + 6] = area;
            next[count] = head[cell];
            head[cell] = count++;
        }

        void take(float px, float py, float pz, float weight, float[] sum) {
            int x1 = grid.at(px + REACH, 0), y1 = grid.at(py + REACH, 1), z0 = grid.at(pz - REACH, 2), z1 = grid.at(pz + REACH, 2);
            for (int x = grid.at(px - REACH, 0); x <= x1; x++) for (int y = grid.at(py - REACH, 1); y <= y1; y++) for (int z = z0; z <= z1; z++) {
                for (int l = head[(x * grid.d[1] + y) * grid.d[2] + z]; l >= 0; l = next[l]) {
                    int at = l * 7;
                    float dx = item[at] - px, dy = item[at + 1] - py, dz = item[at + 2] - pz;
                    float k = 1f - (dx * dx + dy * dy + dz * dz) / (REACH * REACH);
                    if (k <= 0f) continue;
                    float nx = item[at + 3], ny = item[at + 4], nz = item[at + 5];
                    float behind = (DEEP - (dx * nx + dy * ny + dz * nz)) / (DEEP - NEAR);
                    if (behind <= 0f) continue;
                    float w = k * k * item[at + 6] * Math.min(1f, behind) * weight;
                    if (nx != 0f) sum[nx > 0f ? 0 : 1] += Math.abs(nx) * w;
                    if (ny != 0f) sum[ny > 0f ? 2 : 3] += Math.abs(ny) * w;
                    if (nz != 0f) sum[nz > 0f ? 4 : 5] += Math.abs(nz) * w;
                }
            }
        }
    }

    /** На сколько перед гранью смотреть, не закрыта ли она соседним бруском. */
    private static final float PEEK = 0.03f / 16f;

    /** Бруски модели по клеткам сетки: проверить, лежит ли точка внутри какого-нибудь. */
    private static final class Solid {
        private final Grid grid;
        private final int[] head;
        private int[] next = new int[1 << 16], item = new int[1 << 16];
        private int links;
        /** По 18 чисел на брусок: матрица в его оси (12) и границы (6). */
        private float[] box = new float[18 * 1024];
        private int count;

        Solid(Grid grid) {
            this.grid = grid;
            head = new int[grid.size()];
            Arrays.fill(head, -1);
        }

        void add(Matrix4f at, Vector3f lo, Vector3f hi) {
            Vector3f a = new Vector3f(Float.MAX_VALUE), b = new Vector3f(-Float.MAX_VALUE), c = new Vector3f();
            for (int i = 0; i < 8; i++) {
                at.transformPosition(c.set((i & 1) == 0 ? lo.x : hi.x, (i & 2) == 0 ? lo.y : hi.y, (i & 4) == 0 ? lo.z : hi.z));
                a.min(c);
                b.max(c);
            }
            if (box.length < (count + 1) * 18) box = Arrays.copyOf(box, box.length * 2);
            Matrix4f in = at.invert(new Matrix4f());
            float[] put = {in.m00(), in.m10(), in.m20(), in.m30(), in.m01(), in.m11(), in.m21(), in.m31(), in.m02(), in.m12(), in.m22(), in.m32(),
                    lo.x, lo.y, lo.z, hi.x, hi.y, hi.z};
            System.arraycopy(put, 0, box, count * 18, 18);
            int[] from = new int[3], to = new int[3];
            for (int k = 0; k < 3; k++) {
                from[k] = Mth.clamp(Mth.floor((a.get(k) - grid.lo[k]) / grid.cell), 0, grid.d[k] - 1);
                to[k] = Mth.clamp(Mth.floor((b.get(k) - grid.lo[k]) / grid.cell), 0, grid.d[k] - 1);
            }
            for (int x = from[0]; x <= to[0]; x++) for (int y = from[1]; y <= to[1]; y++) for (int z = from[2]; z <= to[2]; z++) {
                if (links == next.length) {
                    next = Arrays.copyOf(next, links * 2);
                    item = Arrays.copyOf(item, links * 2);
                }
                int cell = (x * grid.d[1] + y) * grid.d[2] + z;
                item[links] = count * 18;
                next[links] = head[cell];
                head[cell] = links++;
            }
            count++;
        }

        boolean inside(float x, float y, float z) {
            int cx = (int) ((x - grid.lo[0]) / grid.cell), cy = (int) ((y - grid.lo[1]) / grid.cell), cz = (int) ((z - grid.lo[2]) / grid.cell);
            for (int l = head[(cx * grid.d[1] + cy) * grid.d[2] + cz]; l >= 0; l = next[l]) {
                int b = item[l];
                float u = box[b] * x + box[b + 1] * y + box[b + 2] * z + box[b + 3];
                if (u <= box[b + 12] || u >= box[b + 15]) continue;
                float v = box[b + 4] * x + box[b + 5] * y + box[b + 6] * z + box[b + 7];
                if (v <= box[b + 13] || v >= box[b + 16]) continue;
                float w = box[b + 8] * x + box[b + 9] * y + box[b + 10] * z + box[b + 11];
                if (w > box[b + 14] && w < box[b + 17]) return true;
            }
            return false;
        }
    }

    /**
     * На сколько (в блоках, до масштаба модели) втянуть округлые детали в карте теней шейдеров (п. 4.157): каждая ступенька
     * бросала тень на соседнюю, и щёки с рукавами шли тёмными полосами. Тень на земле от этого тоньше меньше чем на пиксель.
     */
    private static final float SHRINK = 0.6f / 16f;

    /** Во сколько раз при шейдерах приподнять нормали, которые смотрят вниз. */
    private static final float UNDER = 0.4f;
    private static final int[] QUAD = {0, 1, 2, 3}, TRIANGLES = {0, 1, 2, 2, 3, 0};

    /**
     * Тот же вид вывода, но треугольниками (п. 4.157): у четырёхугольников Iris заменяет нормали плоскими, по граням, и
     * сглаженный свет пропадает, а у треугольников оставляет те, что дали.
     */
    static final class Triangles extends RenderType {
        private static final Map<RenderType, Triangles> ALL = new IdentityHashMap<>();

        private Triangles(RenderType of) {
            super("arcanum_triangles", of.format(), VertexFormat.Mode.TRIANGLES, of.bufferSize(), false, of.sortOnUpload(), of::setupRenderState, of::clearRenderState);
        }

        static RenderType of(RenderType type) {
            return ALL.computeIfAbsent(type, Triangles::new);
        }
    }

    /**
     * @param cull      какие отвёрнутые от камеры (она в начале координат) грани не нужны: 0 — нужны все, 1 — кроме непрозрачных, 2 — ни у кого
     * @param triangles буфер ждёт треугольники ({@link Triangles})
     */
    void render(PoseStack.Pose pose, GeoBone bone, VertexConsumer out, int light, int overlay, int colour, int cull, boolean triangles) {
        Quads q = quads(bone);
        if (q.n == 0) return;
        Matrix4f m = pose.pose();
        Matrix3f k = pose.normal();
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(),
                m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
        float k00 = k.m00(), k01 = k.m01(), k02 = k.m02(), k10 = k.m10(), k11 = k.m11(), k12 = k.m12(), k20 = k.m20(), k21 = k.m21(), k22 = k.m22();
        float[] pos = q.pos, uv = q.uv, normal = q.normal, shade = q.shade;
        float shrink = Shaders.shadow() ? SHRINK : 0f;
        int[] order = triangles ? TRIANGLES : QUAD;
        for (int i = 0; i < q.n; i++) {
            float ax = normal[i * 3], ay = normal[i * 3 + 1], az = normal[i * 3 + 2];
            float nx = k00 * ax + k10 * ay + k20 * az, ny = k01 * ax + k11 * ay + k21 * az, nz = k02 * ax + k12 * ay + k22 * az;
            int p = i * 12;
            if (q.back[i] != 0 && q.back[i] <= cull) {
                float x = pos[p], y = pos[p + 1], z = pos[p + 2];
                if (nx * (m00 * x + m10 * y + m20 * z + m30) + ny * (m01 * x + m11 * y + m21 * z + m31) + nz * (m02 * x + m12 * y + m22 * z + m32) > 0f) continue;
            }
            int f = q.flat[i];
            boolean soft = f == 0 && !glow;
            if (!soft) { // как RenderUtil.fixInvertedFlatCube: у плоских деталей свет с обеих сторон одинаковый
                if (nx < 0 && (f & 6) != 0) nx = -nx;
                if (ny < 0 && (f & 5) != 0) ny = -ny;
                if (nz < 0 && (f & 3) != 0) nz = -nz;
            }
            for (int v : order) {
                p = i * 12 + v * 3;
                int t = i * 8 + v * 2;
                float x = pos[p], y = pos[p + 1], z = pos[p + 2];
                if (soft) {
                    ax = shade[p];
                    ay = shade[p + 1];
                    az = shade[p + 2];
                    nx = k00 * ax + k10 * ay + k20 * az;
                    ny = k01 * ax + k11 * ay + k21 * az;
                    nz = k02 * ax + k12 * ay + k22 * az;
                    if (triangles && ny < 0f) { // у шейдеров всё, что смотрит вниз, почти чёрное: подбородок в полдень казался небритым
                        ny *= UNDER;
                        float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
                        if (len > 0.05f) {
                            nx /= len;
                            ny /= len;
                            nz /= len;
                        } else ny = -1f;
                    }
                    x -= ax * shrink;
                    y -= ay * shrink;
                    z -= az * shrink;
                }
                out.addVertex(m00 * x + m10 * y + m20 * z + m30, m01 * x + m11 * y + m21 * z + m31, m02 * x + m12 * y + m22 * z + m32,
                        colour, uv[t], uv[t + 1], overlay, light, nx, ny, nz);
            }
        }
    }

    /** Точки текстуры: в слое свечения — светящиеся, в основной — полностью непрозрачные. */
    private record Mask(int w, int h, BitSet bits, byte[] alphas) {
        static Mask read(ResourceLocation texture, boolean glow) {
            var res = Minecraft.getInstance().getResourceManager().getResource(texture);
            if (res.isPresent()) try (var in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                int w = img.getWidth(), h = img.getHeight();
                BitSet bits = new BitSet(w * h);
                byte[] alphas = new byte[w * h];
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int c = img.getPixelRGBA(x, y), a = c >>> 24;
                    alphas[y * w + x] = (byte) a;
                    if (glow ? a > 0 && (c & 0xFFFFFF) != 0 : a == 255) bits.set(y * w + x);
                }
                return new Mask(w, h, bits, alphas);
            } catch (java.io.IOException e) {
                ArcanumMod.LOG.warn("Cannot read {}", texture, e);
            }
            return new Mask(0, 0, null, null);
        }

        boolean any(GeoQuad quad) {
            return bits == null || scan(quad, true);
        }

        boolean full(GeoQuad quad) {
            return bits != null && !scan(quad, false);
        }

        /** Наименьшая непрозрачность на грани. */
        int alpha(GeoQuad quad) {
            if (bits == null) return 255;
            int[] r = area(quad);
            int least = 255;
            for (int y = r[1]; y < r[3]; y++) for (int x = r[0]; x < r[2]; x++) least = Math.min(least, alphas[y * w + x] & 255);
            return least;
        }

        /** Есть ли на грани точка с таким значением. */
        private boolean scan(GeoQuad quad, boolean want) {
            int[] r = area(quad);
            for (int y = r[1]; y < r[3]; y++) for (int x = r[0]; x < r[2]; x++) if (bits.get(y * w + x) == want) return true;
            return false;
        }

        /** Точки грани на текстуре: x0, y0, x1, y1. */
        private int[] area(GeoQuad quad) {
            float u0 = 1f, u1 = 0f, v0 = 1f, v1 = 0f;
            for (GeoVertex p : quad.vertices()) {
                u0 = Math.min(u0, p.texU());
                u1 = Math.max(u1, p.texU());
                v0 = Math.min(v0, p.texV());
                v1 = Math.max(v1, p.texV());
            }
            int x0 = Mth.clamp(Mth.floor(u0 * w + 1e-3f), 0, w - 1), x1 = Mth.clamp(Mth.ceil(u1 * w - 1e-3f), x0 + 1, w);
            int y0 = Mth.clamp(Mth.floor(v0 * h + 1e-3f), 0, h - 1), y1 = Mth.clamp(Mth.ceil(v1 * h - 1e-3f), y0 + 1, h);
            return new int[]{x0, y0, x1, y1};
        }
    }
}
