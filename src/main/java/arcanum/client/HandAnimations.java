package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.staff.StaffItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;
import net.neoforged.neoforge.client.IArmPoseTransformer;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Как держат посох и оружие (п. 4.52).
 * <ul>
 *   <li>от третьего лица — свои позы рук (расширение {@link HumanoidModel.ArmPose}, {@code META-INF/enumextensions.json}):
 *       посох у бедра древком вверх, при ударе (взмах руки с посохом = каст) — выпад к цели вместо ванильного
 *       замаха, при удержании (узел, Стазис, Оберег) — рука с посохом вперёд, свободная поднята ладонью к нему;
 *       оружие — «наготове»: рука чуть вперёд, клинок приподнят (наклон — в трансформах модели);</li>
 *   <li>от первого лица — {@code applyForgeHandTransform}: посох дышит, при касте выпад навершием вперёд,
 *       при удержании поднят к середине экрана и дрожит; меч рубит наискось, инструмент — сверху вниз.</li>
 *   <li>п. 4.80: жест удара посохом — по активной печати ({@link Gesture}): выпад, взмах, удар о землю, подъём над
 *       головой; длится дольше ванильного взмаха (свой таймер от начала взмаха).</li>
 *   <li>п. 4.81, 4.129: удары оружием — у каждого вида своя серия приёмов ({@link Strike}), свои — в падении и с разбега;
 *       недоигранный удар перетекает в следующий; перед бьющим — светящийся след клинка.</li>
 * </ul>
 * Взмах руки синхронизирует сама игра (пакет взмаха), поэтому выпад посохом видят и другие игроки.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class HandAnimations {
    private HandAnimations() {}

    public static final EnumProxy<HumanoidModel.ArmPose> STAFF = new EnumProxy<>(HumanoidModel.ArmPose.class, false,
            (IArmPoseTransformer) HandAnimations::staffPose);
    public static final EnumProxy<HumanoidModel.ArmPose> STAFF_CHANNEL = new EnumProxy<>(HumanoidModel.ArmPose.class, true,
            (IArmPoseTransformer) HandAnimations::channelPose);
    public static final EnumProxy<HumanoidModel.ArmPose> BLADE = new EnumProxy<>(HumanoidModel.ArmPose.class, false,
            (IArmPoseTransformer) HandAnimations::bladePose);

    static float partial() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    static int sign(HumanoidArm arm) {
        return arm == HumanoidArm.RIGHT ? 1 : -1;
    }

    static ModelPart arm(HumanoidModel<?> m, HumanoidArm arm) {
        return arm == HumanoidArm.RIGHT ? m.rightArm : m.leftArm;
    }

    static HumanoidArm handArm(LivingEntity e, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? e.getMainArm() : e.getMainArm().getOpposite();
    }

    /** Ход удара посохом 0…1 (п. 4.80 — ход жеста, см. {@link #gestureProgress}). */
    public static float castProgress(LivingEntity e, float partial) {
        return gestureProgress(e, partial);
    }

    // ---------- жесты удара посохом (п. 4.80) ----------

    /**
     * Жест удара посохом — по активной печати: выпад к цели (снаряды, лучи), взмах наискось перед собой (Порыв,
     * Клинки ветра), удар древком о землю (Шипы, Сотрясение, Чутьё недр), подъём над головой (Звездопад, Исцеление,
     * Фонарь, Воронка). ticks — длительность (ванильный взмах — 6 тиков, жесту нужно дольше).
     */
    public enum Gesture {
        THRUST(8), SWEEP(10), SLAM(14), RAISE(16);

        public final int ticks;

        Gesture(int ticks) {
            this.ticks = ticks;
        }
    }

    public static Gesture gestureOf(arcanum.staff.StaffParts.Sigil sigil) {
        if (sigil == null) return Gesture.THRUST;
        return switch (sigil) {
            case GUST, WIND_BLADES -> Gesture.SWEEP;
            case STONE_SPIKES, QUAKE, ORE_SENSE -> Gesture.SLAM;
            case METEOR, MEND, LANTERN, VORTEX -> Gesture.RAISE;
            default -> Gesture.THRUST;
        };
    }

    static ItemStack swingStaff(LivingEntity e) {
        ItemStack held = e.getItemInHand(e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        return held.getItem() instanceof StaffItem ? held : ItemStack.EMPTY;
    }

    public static Gesture gestureOf(LivingEntity e) {
        ItemStack staff = swingStaff(e);
        return staff.isEmpty() ? Gesture.THRUST : gestureOf(StaffItem.data(staff).activeSigil());
    }

    /** Когда (тик мира) начался последний взмах посохом — у каждого, кто взмахнул. */
    private static final Map<LivingEntity, Long> GESTURE_START = new WeakHashMap<>();

    /** Начало взмаха: игра ставит swingTime = −1, через тик — 0 при swinging; так видно и чужие взмахи (пакет). */
    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity e)) continue;
            Swing sw = SWINGS.get(e);
            if (sw != null && sw.strike != null) strikeFx(mc, e, sw, now);
            if (!e.swinging || e.swingTime != 0) continue;
            ItemStack held = e.getItemInHand(e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
            if (held.getItem() instanceof StaffItem) GESTURE_START.put(e, now);
            else if (modWeapon(held)) startStrike(e, held, now); // п. 4.81: удар оружием
        }
    }

    /** Ход жеста 0…1; 0 — жеста нет (не взмахивали посохом или жест кончился). */
    public static float gestureProgress(LivingEntity e, float partial) {
        if (e == null) return 0f;
        Long start = GESTURE_START.get(e);
        if (start == null || swingStaff(e).isEmpty()) return 0f;
        float t = (e.level().getGameTime() - start + partial) / gestureOf(e).ticks;
        return t <= 0f || t >= 1f ? 0f : t;
    }

    /** Вес жеста: нарастает до in, держится, спадает после out. */
    static float envelope(float p, float in, float out) {
        if (p < in) return smooth(p / in);
        if (p > out) return 1f - smooth((p - out) / (1f - out));
        return 1f;
    }

    /** Ключевые кадры {p, v1, v2, …} — плавно между соседними; возвращает v1, v2, … */
    static float[] keys(float p, float[][] k) {
        for (int i = 1; i < k.length; i++) {
            if (p <= k[i][0] || i == k.length - 1) {
                float t = smooth(Mth.clamp((p - k[i - 1][0]) / Math.max(1e-4f, k[i][0] - k[i - 1][0]), 0f, 1f));
                float[] out = new float[k[i].length - 1];
                for (int j = 1; j < k[i].length; j++) out[j - 1] = Mth.lerp(t, k[i - 1][j], k[i][j]);
                return out;
            }
        }
        return new float[k[0].length - 1];
    }

    /**
     * Как {@link #keys}, но гладко через ключи (кубический сплайн Эрмита, наклоны по соседям): движение не замирает
     * на каждом ключе, а проходит его; на первом и последнем ключе скорость нулевая — из покоя и в покой.
     */
    static float[] spline(float p, float[][] k) {
        int n = k.length, i = 1;
        while (i < n - 1 && p > k[i][0]) i++;
        float p0 = k[i - 1][0], p1 = k[i][0], dp = Math.max(1e-4f, p1 - p0);
        float t = Mth.clamp((p - p0) / dp, 0f, 1f), t2 = t * t, t3 = t2 * t;
        float h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t, h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
        float[] out = new float[k[i].length - 1];
        for (int j = 1; j < k[i].length; j++) {
            float m0 = i - 2 >= 0 ? (k[i][j] - k[i - 2][j]) / (k[i][0] - k[i - 2][0]) : 0f;
            float m1 = i + 1 < n ? (k[i + 1][j] - k[i - 1][j]) / (k[i + 1][0] - k[i - 1][0]) : 0f;
            out[j - 1] = h00 * k[i - 1][j] + h10 * dp * m0 + h01 * k[i][j] + h11 * dp * m1;
        }
        return out;
    }

    /**
     * Поза руки с посохом от третьего лица: углы руки, наклон посоха (рад, &gt; 0 — верх назад), опускание в кулаке
     * (пиксели), сила ауры и вес второй руки (берётся за древко над головой).
     */
    public record GesturePose(float armX, float armY, float armZ, float tilt, float slide, float aura, float other) {}

    static final float[][] SWEEP_YAW = {{0f, 0.9f}, {0.25f, 0.95f}, {0.55f, -0.75f}, {1f, -0.75f}};
    /** Удар о землю: p, рука (xRot), добавка к наклону, опускание, аура. */
    static final float[][] SLAM_KEYS = {{0f, -0.3f, 0f, 0f, 1f}, {0.35f, -2.75f, 0f, -2f, 1.3f}, {0.5f, -0.8f, -0.25f, 3.5f, 2.1f},
            {0.72f, -0.85f, -0.2f, 3f, 1.4f}, {1f, -0.3f, 0f, 0f, 1f}};
    /** Подъём над головой: p, рука, опускание (меньше нуля — выше в кулаке), аура. */
    static final float[][] RAISE_KEYS = {{0f, -0.3f, 0f, 1f}, {0.25f, -2.9f, -3f, 1.6f}, {0.75f, -2.85f, -3f, 1.9f}, {1f, -0.3f, 0f, 1f}};

    public static GesturePose gesturePose(LivingEntity e, HumanoidArm side, float partial) {
        Gait gait = staffGait(e, side, partial);
        int s = sign(side);
        float restY = -0.12f * s, restZ = 0.05f * s;
        HumanoidArm swinging = handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        float p = swinging == side ? gestureProgress(e, partial) : 0f;
        if (p <= 0f) return new GesturePose(gait.arm(), restY, restZ, gait.tilt(), gait.slide(), 1f, 0f);
        float pitch = e.getViewXRot(partial) * Mth.DEG_TO_RAD;
        float yaw = Mth.wrapDegrees(Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot) - Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot)) * Mth.DEG_TO_RAD;
        float drift = gait.arm() - STAFF_REST; // ход руки на шаге — у краёв жеста
        switch (gestureOf(e)) {
            case SWEEP -> {
                float w = envelope(p, 0.2f, 0.7f), yy = keys(p, SWEEP_YAW)[0];
                return new GesturePose(Mth.lerp(w, gait.arm(), -1.35f + pitch * 0.5f), Mth.lerp(w, restY, s * yy + yaw * 0.7f),
                        Mth.lerp(w, restZ, 0.1f * s), Mth.lerp(w, gait.tilt(), -1.25f + pitch * 0.5f), gait.slide() * (1f - w), 1f + 0.6f * w, 0f);
            }
            case SLAM -> {
                float w = envelope(p, 0.08f, 0.85f);
                float[] k = keys(p, SLAM_KEYS);
                float armX = k[0] + drift * (1f - w);
                return new GesturePose(armX, restY + yaw * 0.6f * w, restZ, Mth.lerp(w, gait.tilt(), armX - STAFF_REST + k[1]),
                        Mth.lerp(w, gait.slide(), k[2]), k[3], w);
            }
            case RAISE -> {
                float w = envelope(p, 0.08f, 0.85f);
                float[] k = keys(p, RAISE_KEYS);
                float armX = k[0] + drift * (1f - w) + Mth.sin((e.tickCount + partial) * 1.7f) * 0.03f * w;
                return new GesturePose(armX, restY + yaw * 0.4f * w, restZ + 0.1f * s * w, Mth.lerp(w, gait.tilt(), armX - STAFF_REST),
                        Mth.lerp(w, gait.slide(), k[1]), k[2], w);
            }
            default -> {
                float t = thrust(p);
                return new GesturePose(gait.arm() + (-1.2f + pitch * 0.6f) * t, restY + yaw * 0.8f * t, restZ,
                        gait.tilt() * (1f - t) + t * (-1.2f + pitch * 0.6f) - 0.45f * t, gait.slide() * (1f - t), 1f + 0.7f * t, 0f);
            }
        }
    }

    /** Удержание посоха 0…1 (нарастает за четверть секунды). */
    public static float channelProgress(LivingEntity e, float partial) {
        if (e == null || !e.isUsingItem() || !(e.getUseItem().getItem() instanceof StaffItem)) return 0f;
        return Mth.clamp((e.getTicksUsingItem() + partial) / 5f, 0f, 1f);
    }

    // ---------- ход с посохом-тростью (п. 4.56) ----------

    /** Рука с посохом в покое (наклон вперёд, рад): под неё настроены трансформы модели посоха. */
    static final float STAFF_REST = -0.3f;
    /** Сколько пикселей посоха ниже точки руки (от рукояти до острия × масштаб модели в руке). */
    static final float STAFF_BELOW = 13.2f;

    /**
     * Ход с посохом: arm — наклон руки (рад, как xRot), tilt — поворот посоха вокруг оси x предмета (рад; &gt; 0 — верх
     * назад), slide — на сколько пикселей посох опущен в кулаке. Рука ходит в фазе с другой ногой: выносит посох вперёд
     * (низ впереди, приподнят), ставит его, проходит мимо (низ уходит назад, посох упирается), снова поднимает.
     * Наклон гасит поворот руки — посох стоит, а не качается с ней; опускание держит острие на земле, пока посох упёрт.
     */
    public record Gait(float arm, float tilt, float slide) {}

    public static Gait staffGait(LivingEntity e, HumanoidArm side, float partial) {
        float amount = Math.min(1f, e.walkAnimation.speed(partial));
        float psi = e.walkAnimation.position(partial) * 0.6662f + (side == HumanoidArm.RIGHT ? Mth.PI : 0f);
        float u = Mth.cos(psi), lifted = Math.max(0f, Mth.sin(psi));
        float age = e.tickCount + partial;
        float arm = STAFF_REST + 0.24f * amount * u + Mth.sin(age * 0.067f) * 0.025f * (1f - amount);
        float lean = -0.3f * amount * u + 0.06f * (1f - amount); // в покое — чуть опирается, низ впереди
        float lift = 3.5f * amount * lifted;
        float rise = 10f * (Mth.cos(STAFF_REST) - Mth.cos(arm)); // рука поднялась — кулак выше
        float slide = rise + STAFF_BELOW * (1f - Mth.cos(lean)) - lift;
        return new Gait(arm, arm - STAFF_REST + lean, slide);
    }

    /** Выпад: быстро вперёд, медленнее назад. */
    static float thrust(float cast) {
        return cast <= 0f ? 0f : Mth.sin(Mth.sqrt(cast) * Mth.PI);
    }

    // ---------- третье лицо ----------

    static void staffPose(HumanoidModel<?> m, LivingEntity e, HumanoidArm side) {
        ModelPart a = arm(m, side);
        int s = sign(side);
        HumanoidArm attacking = handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        if (m.attackTime > 0f && attacking == side) m.attackTime = 0f; // ванильный замах не нужен — вместо него жест печати
        GesturePose g = gesturePose(e, side, partial());
        a.xRot = g.armX();
        a.yRot = g.armY();
        a.zRot = g.armZ();
        // над головой и при ударе о землю свободная рука берётся за древко рядом
        if (g.other() > 0f && e.getItemInHand(side == e.getMainArm() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty()) {
            ModelPart b = arm(m, side.getOpposite());
            b.xRot = Mth.lerp(g.other(), b.xRot, g.armX() + 0.2f);
            b.yRot = Mth.lerp(g.other(), b.yRot, s * 0.5f);
            b.zRot = Mth.lerp(g.other(), b.zRot, 0f);
        }
    }

    static void channelPose(HumanoidModel<?> m, LivingEntity e, HumanoidArm side) {
        ModelPart a = arm(m, side), b = arm(m, side.getOpposite());
        int s = sign(side);
        float p = channelProgress(e, partial());
        float age = e.tickCount + partial();
        float tremble = Mth.sin(age * 1.9f) * 0.035f * p;
        a.xRot = Mth.lerp(p, a.xRot * 0.4f - 0.3f, -1.25f + m.head.xRot) + tremble;
        a.yRot = Mth.lerp(p, -0.12f * s, m.head.yRot - 0.1f * s);
        b.xRot = Mth.lerp(p, b.xRot, -1.0f + m.head.xRot * 0.7f) - tremble;
        b.yRot = Mth.lerp(p, b.yRot, m.head.yRot + 0.55f * s);
        b.zRot = Mth.lerp(p, b.zRot, 0.15f * s);
    }

    static void bladePose(HumanoidModel<?> m, LivingEntity e, HumanoidArm side) {
        ModelPart a = arm(m, side);
        int s = sign(side);
        // «наготове» — как ванильная рука с предметом (xRot·½ − π/10), чуть приподнята
        a.xRot = a.xRot * 0.5f - 0.36f;
        a.yRot = -0.15f * s;
        // п. 4.129: удар ведём сами — рука, корпус, вторая рука на рукояти; кирка и добыча блоков — ванильный взмах
        float partial = partial();
        float[] k = strikeArm(e, side, partial);
        if (k == null) return;
        if (striking(e) == side) m.attackTime = 0f;
        a.xRot += k[0] + m.head.xRot * 0.55f * strikeHold(e, partial, side);
        a.yRot += s * k[1];
        a.zRot += s * k[2];
        // шаг в удар: опорная нога впереди, другая сзади (п. 4.130); на бегу ноги бегут
        float[] body = striking(e) == side ? strikeBody(e, partial) : null;
        if (body != null && !e.isPassenger()) {
            float w = 1f - 0.7f * Math.min(1f, e.walkAnimation.speed(partial));
            ModelPart front = side == HumanoidArm.RIGHT ? m.leftLeg : m.rightLeg, back = side == HumanoidArm.RIGHT ? m.rightLeg : m.leftLeg;
            front.xRot = Mth.lerp(w, front.xRot, -body[3]);
            back.xRot = Mth.lerp(w, back.xRot, body[3] * 0.8f);
        }
        // корпус доворачивается за рукой: плечо уходит назад на замахе и вперёд на ударе (как у ванильного взмаха)
        float turn = s * 0.32f * k[1], sin = Mth.sin(turn) * 5f, cos = Mth.cos(turn) * 5f;
        m.body.yRot = turn;
        m.rightArm.z = sin;
        m.rightArm.x = -cos;
        m.leftArm.z = -sin;
        m.leftArm.x = cos;
        if (k[4] > 0f && e.getItemInHand(side == e.getMainArm() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty()) {
            ModelPart b = arm(m, side.getOpposite());
            float w = Math.min(1f, k[4]);
            b.xRot = Mth.lerp(w, b.xRot, a.xRot * 0.92f - 0.12f);
            b.yRot = Mth.lerp(w, b.yRot, s * (0.62f + 0.55f * s * a.yRot));
            b.zRot = Mth.lerp(w, b.zRot, 0f);
        }
    }

    /** Какой рукой сущность сейчас бьёт (своим ударом); null — не бьёт. */
    static HumanoidArm striking(LivingEntity e) {
        if (debug(e) != null) return e.getMainArm();
        Swing sw = SWINGS.get(e);
        return sw == null || currentStrike(e) == null ? null : sw.arm;
    }

    /**
     * Третье лицо (п. 4.129): добавки к руке x, y, z (рад), наклон оружия в кулаке и вес второй руки сейчас; недоигранный
     * прошлый удар перетекает в новый. null — своего удара нет (машет ваниль).
     */
    static float[] strikeArm(LivingEntity e, HumanoidArm side, float partial) {
        Frozen debug = debug(e);
        if (debug != null) return side == e.getMainArm() && debug.strike.third != null ? spline(debug.strike.pace(debug.p), debug.strike.third) : null;
        Swing sw = SWINGS.get(e);
        if (sw == null || sw.strike == null) return null;
        double now = e.level().getGameTime() + partial;
        float p = (float) elapsed(sw, now) / sw.strike.ticks;
        float[] k = sw.arm == side && sw.strike.third != null && p > 0f && p < 1f ? spline(sw.strike.pace(p), sw.strike.third) : null;
        if (sw.prev != null && sw.prevArm == side && sw.prev.third != null) {
            float w = 1f - smooth(Mth.clamp((float) (now - sw.blendStart) / BLEND_TICKS, 0f, 1f));
            float q = sw.prevP + (float) (now - sw.blendStart) / sw.prev.ticks;
            if (w > 0f && q < 1f) {
                float[] old = spline(sw.prev.pace(q), sw.prev.third);
                old[3] = Mth.wrapDegrees(old[3] * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD; // после оборота — кратчайшим путём
                if (k == null) k = new float[old.length];
                for (int i = 0; i < k.length; i++) k[i] += old[i] * w;
            }
        }
        return k;
    }

    /** Тело в ударе (п. 4.130): поворот (°), наклон (°), шаг (блоки), вынос ноги (рад) — для правши; null — стоит. */
    static float[] strikeBody(LivingEntity e, float partial) {
        Frozen debug = debug(e);
        if (debug != null) return debug.strike.body == null ? null : spline(debug.strike.pace(debug.p), debug.strike.body);
        Swing sw = SWINGS.get(e);
        if (sw == null || sw.strike == null) return null;
        double now = e.level().getGameTime() + partial;
        float p = (float) elapsed(sw, now) / sw.strike.ticks;
        float[] k = sw.strike.body != null && p > 0f && p < 1f ? spline(sw.strike.pace(p), sw.strike.body) : null;
        if (sw.prev != null && sw.prev.body != null) {
            float w = 1f - smooth(Mth.clamp((float) (now - sw.blendStart) / BLEND_TICKS, 0f, 1f));
            float q = sw.prevP + (float) (now - sw.blendStart) / sw.prev.ticks;
            if (w > 0f && q < 1f) {
                float[] old = spline(sw.prev.pace(q), sw.prev.body);
                old[0] = Mth.wrapDegrees(old[0]);
                if (k == null) k = new float[old.length];
                for (int i = 0; i < k.length; i++) k[i] += old[i] * w;
            }
        }
        return k;
    }

    /** Наклон оружия в кулаке от третьего лица (рад, вокруг оси x кисти; &lt; 0 — остриём вперёд). Рисует {@link GearRenderers}. */
    static float itemTilt(LivingEntity e, HumanoidArm side, float partial) {
        float[] k = e == null ? null : strikeArm(e, side, partial);
        return k == null ? 0f : k[3];
    }

    // ---------- удары оружием (п. 4.81, 4.107, 4.129): приёмы и серии — в {@link Strike} ----------

    /** Пауза дольше этого (тики) — серия меча начинается заново, с удара наискось. */
    static final int COMBO_RESET = 30;
    /** Сколько тиков недоигранный удар перетекает в новый (когда бьют чаще, чем удар кончается). */
    static final float BLEND_TICKS = 3f;
    /** Удар на сущность: номер в серии, начало (тик мира), предмет, рука; прошлый недоигранный — для перетекания. */
    static final class Swing {
        int index, item = -1;
        long start = -1000, blendStart, fired;
        boolean dig, landed, finisher;
        arcanum.core.WeaponStyle style;
        /** Клинок вязнет в цели (п. 4.130): на stopAt тике удара замирает на stop тиков. */
        float stop, stopAt;
        Strike strike, prev;
        float prevP;
        HumanoidArm arm = HumanoidArm.RIGHT, prevArm = HumanoidArm.RIGHT;
    }

    private static final Map<LivingEntity, Swing> SWINGS = new WeakHashMap<>();

    /** Сколько тиков удара сыграно: пока клинок вязнет в цели, время удара стоит. */
    static double elapsed(Swing sw, double now) {
        double t = now - sw.start;
        return sw.stop <= 0f || t <= sw.stopAt ? t : Math.max(sw.stopAt, t - sw.stop);
    }

    /** Клинок попал: в миг касания удар замирает на ticks тиков (только от первой цели взмаха). */
    static void hitStop(LivingEntity e, float ticks) {
        Swing sw = SWINGS.get(e);
        if (sw == null || sw.strike == null || sw.stop > 0f || sw.dig) return;
        sw.stopAt = Math.max(sw.strike.contact(), e.level().getGameTime() - sw.start);
        sw.stop = ticks;
    }

    /** Сколько тиков до касания (0 — уже). */
    static int untilContact(LivingEntity e) {
        Swing sw = SWINGS.get(e);
        return sw == null || sw.strike == null ? 0 : Math.max(0, Math.round(sw.strike.contact() - (e.level().getGameTime() - sw.start)));
    }

    /** Идёт коронный удар серии. */
    static boolean finisher(LivingEntity e) {
        Swing sw = SWINGS.get(e);
        return sw != null && sw.finisher && currentStrike(e) != null;
    }

    /** Вспышка рун на клинке: нарастает к касанию и гаснет, 0…1 (у коронного ярче). */
    static float flash(LivingEntity e, HumanoidArm side, float partial) {
        Frozen debug = debug(e);
        Swing sw = e == null ? null : SWINGS.get(e);
        if (debug == null && (sw == null || sw.strike == null || sw.arm != side || sw.dig)) return 0f;
        Strike st = debug != null ? debug.strike : sw.strike;
        float t = debug != null ? debug.p * st.ticks : (float) elapsed(sw, e.level().getGameTime() + partial), c = st.contact();
        if (t <= 0f || t >= st.ticks) return 0f;
        float k = t < c ? t / c : Math.max(0f, 1f - (t - c) / (st.ticks - c) * 1.3f);
        return k * k * (sw != null && sw.finisher ? 1f : 0.7f);
    }
    /** Отладка (сцены hands, strikes): поза удара своего игрока или манекена заморожена на ходе debugP (−1 — нет). */
    static Strike debugStrike = Strike.SLASH;
    static float debugP = -1f;
    /** Отладка: следующий удар — этот и коронный. */
    static Strike debugNext;
    static final Map<LivingEntity, Frozen> DEBUG_STRIKES = new WeakHashMap<>();

    record Frozen(Strike strike, float p) {}

    static Frozen debug(LivingEntity e) {
        if (e == null) return null;
        Frozen own = DEBUG_STRIKES.isEmpty() ? null : DEBUG_STRIKES.get(e);
        return own != null || debugP < 0f || e != Minecraft.getInstance().player ? own : new Frozen(debugStrike, debugP);
    }

    /** Оружие и инструменты мода (у них свои удары и след). */
    static boolean modWeapon(ItemStack stack) {
        for (var t : GearRenderers.TOOLS) if (stack.is(t.get())) return true;
        return false;
    }

    static arcanum.core.WeaponStyle style(ItemStack stack) {
        return arcanum.core.WeaponStyle.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    static Strike.Set strikesFor(ItemStack stack) {
        return Strike.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    /** Следующий приём: в падении — удар сверху, с разбега — свой, иначе — по порядку серии. */
    private static Strike next(LivingEntity e, Strike.Set set, int index) {
        boolean falling = !e.onGround() && !e.isInWater() && !e.onClimbable() && !e.isPassenger() && e.getY() < e.yo - 0.02;
        if (falling) return set.air();
        if (index == 0 && e.isSprinting()) return set.rush();
        return set.combo()[Math.floorMod(index, set.combo().length)];
    }

    /** Бьёт ли сущность сейчас по блоку (добыча): тогда любое оружие машет ровно, по-ванильному. */
    static boolean mining(Minecraft mc, LivingEntity e) {
        // свой игрок: смотрит на блок и жмёт атаку (взмах после броска или удара молотом о землю — не добыча)
        return e == mc.player ? mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && mc.options.keyAttack.isDown()
                : e.pick(4.5, 1f, false).getType() == net.minecraft.world.phys.HitResult.Type.BLOCK;
    }

    /** Начался новый взмах оружием: следующий удар серии; недоигранный прошлый перетекает в него. */
    static Strike startStrike(LivingEntity e, ItemStack stack, long now) {
        Swing sw = SWINGS.computeIfAbsent(e, k -> new Swing());
        int item = net.minecraft.world.item.Item.getId(stack.getItem());
        sw.prev = null;
        if (sw.strike != null) {
            float oldP = (float) elapsed(sw, now) / sw.strike.ticks;
            if (oldP < 1f) {
                sw.prev = sw.strike;
                sw.prevP = oldP;
                sw.prevArm = sw.arm;
                sw.blendStart = now;
            }
        }
        boolean dig = mining(Minecraft.getInstance(), e);
        sw.index = now - sw.start > COMBO_RESET || item != sw.item || dig ? 0 : sw.index + 1;
        Strike.Set set = dig ? Strike.TOOLS : strikesFor(stack);
        sw.strike = next(e, set, sw.index);
        sw.finisher = set.finisher(sw.strike, sw.index);
        if (debugNext != null) {
            sw.strike = debugNext;
            sw.finisher = true;
            debugNext = null;
        }
        sw.stop = 0f;
        sw.landed = false;
        sw.start = now;
        sw.fired = 0;
        sw.dig = dig;
        sw.style = style(stack);
        sw.item = item;
        sw.arm = handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        return sw.strike;
    }

    /** Какой удар сейчас идёт у сущности (null — никакого). */
    static Strike currentStrike(LivingEntity e) {
        Swing sw = SWINGS.get(e);
        if (sw == null || sw.strike == null) return null;
        return elapsed(sw, e.level().getGameTime()) <= sw.strike.ticks + 1 ? sw.strike : null;
    }

    /** Ход следа (отладка: голова следа замораживается на той же доле пути). */
    static float strikeTravel(float p) {
        return Mth.clamp((p - 0.12f) * 2.2f, 0f, 1f);
    }

    /** Вес удара для удержания руки наверху: весь удар — 1, к концу — спад. */
    static float strikeWeight(float p) {
        if (p <= 0f || p >= 1f) return 0f;
        return p < 0.7f ? 1f : 1f - smooth((p - 0.7f) / 0.3f);
    }

    /**
     * Первое лицо: поза удара st на ходе p (0…1) с весом k: сдвиг руки, поворот вокруг вертикали, крен в плоскости экрана,
     * наклон вперёд вокруг кисти (оси — как у ванильного взмаха). Без кадров (TOOL, SLASH) — сам ванильный взмах.
     */
    static void applyStrike(PoseStack pose, Strike st, float p, float k, int s) {
        if (k <= 0f || p <= 0f || p >= 1f) return;
        if (st.first != null) {
            float[] c = spline(st.pace(p), st.first);
            float roll = k < 1f ? Mth.wrapDegrees(c[4]) : c[4]; // недоигранный оборот гаснет кратчайшим путём
            pose.translate(s * c[0] * k, c[1] * k, c[2] * k);
            pose.mulPose(Axis.YP.rotationDegrees(s * c[3] * k));
            pose.mulPose(Axis.ZP.rotationDegrees(s * roll * k));
            pose.mulPose(Axis.YP.rotationDegrees(s * 45f));
            pose.mulPose(Axis.XP.rotationDegrees(c[5] * k));
            pose.mulPose(Axis.YP.rotationDegrees(s * -45f));
            return;
        }
        float e = st == Strike.TOOL ? p : 0.5f * p + 0.5f * smooth(p);
        float sq = Mth.sin(Mth.sqrt(e) * Mth.PI), f = Mth.sin(e * e * Mth.PI), big = st == Strike.SLASH ? 1.1f : 1f;
        pose.translate(s * -0.4f * sq * k, 0.2f * Mth.sin(Mth.sqrt(e) * Mth.TWO_PI) * k, -0.2f * Mth.sin(e * Mth.PI) * k);
        pose.mulPose(Axis.YP.rotationDegrees(s * (45f - 20f * f * k)));
        pose.mulPose(Axis.ZP.rotationDegrees(s * -20f * sq * k));
        pose.mulPose(Axis.XP.rotationDegrees(-80f * big * sq * k));
        pose.mulPose(Axis.YP.rotationDegrees(s * -45f));
    }

    /** Поза удара от первого лица сейчас — с перетеканием недоигранного прошлого. */
    static void strikePose(PoseStack pose, LivingEntity e, float partial, HumanoidArm side) {
        int s = sign(side);
        Frozen debug = debug(e);
        if (debug != null) {
            if (side == e.getMainArm()) applyStrike(pose, debug.strike, debug.p, 1f, s);
            return;
        }
        Swing sw = e == null ? null : SWINGS.get(e);
        if (sw == null || sw.strike == null) return;
        double now = e.level().getGameTime() + partial;
        if (sw.prev != null && sw.prevArm == side) {
            float k = 1f - smooth(Mth.clamp((float) (now - sw.blendStart) / BLEND_TICKS, 0f, 1f));
            if (k > 0f) applyStrike(pose, sw.prev, sw.prevP + (float) (now - sw.blendStart) / sw.prev.ticks, k, s);
        }
        if (sw.arm != side) return;
        double t = now - sw.start;
        if (sw.stop > 0f && t > sw.stopAt && t < sw.stopAt + sw.stop) { // клинок дрожит в цели
            float w = (float) (1 - (t - sw.stopAt) / sw.stop) * 0.012f;
            pose.translate(Mth.sin((float) t * 9f) * w, Mth.cos((float) t * 11f) * w, 0f);
        }
        applyStrike(pose, sw.strike, (float) elapsed(sw, now) / sw.strike.ticks, 1f, s);
    }

    /** Насколько рука сейчас в ударе 0…1 — пока удар идёт, ванильная просадка руки после атаки не видна. */
    static float strikeHold(LivingEntity e, float partial, HumanoidArm side) {
        Frozen debug = debug(e);
        if (debug != null) return side == e.getMainArm() ? strikeWeight(debug.p) : 0f;
        Swing sw = e == null ? null : SWINGS.get(e);
        if (sw == null || sw.strike == null || sw.arm != side || sw.strike == Strike.TOOL) return 0f;
        return strikeWeight((float) elapsed(sw, e.level().getGameTime() + partial) / sw.strike.ticks);
    }

    /** Цвет искр и отклика — по стилю оружия. */
    static int weaponColor(ItemStack stack) {
        var st = style(stack);
        return st == null ? 0x9CF0FF : st.color;
    }

    /** След и звук взмаха — в свои тики удара (замах молчит, клинок свистит на броске); при добыче блоков — ничего. */
    private static void strikeFx(Minecraft mc, LivingEntity e, Swing sw, long now) {
        long age = now - sw.start;
        Strike.Trail t = sw.strike.trail;
        if (t == null || sw.dig || sw.style == null) return;
        if (!sw.landed && age >= sw.strike.contact()) {
            sw.landed = true;
            if (sw.strike.ground()) StrikeFx.ground(mc, e, sw.style, 1.1f + t.radius() * 0.75f);
        }
        if (age > sw.strike.ticks || age <= sw.fired) return;
        for (int i = 0; i < t.at().length; i++) {
            if (t.at()[i] <= sw.fired || t.at()[i] > age) continue;
            StrikeFx.trail(mc, e, sw.style, t, i, sw.arm == HumanoidArm.LEFT, sw.finisher);
            if (i == 0 || t.length() > 0f) swish(mc, e, sw.strike.sound);
        }
        sw.fired = age;
    }

    private static void swish(Minecraft mc, LivingEntity e, Strike.Sound sound) {
        if (sound.event == null) return;
        mc.level.playLocalSound(e.getX(), e.getEyeY() - 0.3, e.getZ(), arcanum.core.Reg.sfx(sound.event), net.minecraft.sounds.SoundSource.PLAYERS,
                e == mc.player ? 0.4f : 0.55f, 0.94f + e.getRandom().nextFloat() * 0.12f, false);
    }

    /** Отладка: след удара сразу, без самого удара. */
    static void debugTrail(Minecraft mc, LivingEntity e, ItemStack stack, Strike st, boolean finisher) {
        var style = style(stack);
        if (st.trail != null && style != null) StrikeFx.trail(mc, e, style, st.trail, 0, e.getMainArm() == HumanoidArm.LEFT, finisher);
    }

    static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    /**
     * Наклон посоха в руке от третьего лица (радианы, вокруг оси x предмета) — поворот руки при ударе или
     * удержании гасится, и посох смотрит навершием вперёд, а не на плечо. Рисует {@link StaffRenderer}.
     */
    public static float staffTilt(LivingEntity e, HumanoidArm side, float partial) {
        if (e == null) return 0f;
        float pitch = e.getViewXRot(partial) * Mth.DEG_TO_RAD;
        float p = channelProgress(e, partial);
        if (p > 0f) return p * (-0.95f + pitch) - 0.35f * p;
        return gesturePose(e, side, partial).tilt();
    }

    /** Опускание посоха в кулаке (пиксели): держит острие на земле на ходу; в жесте — по его кадрам; при удержании — нет. */
    public static float staffSlide(LivingEntity e, HumanoidArm side, float partial) {
        if (e == null || channelProgress(e, partial) > 0f) return 0f;
        return gesturePose(e, side, partial).slide();
    }

    /** Аура посоха: вспышка при ударе, усиление при удержании. */
    public static float auraScale(LivingEntity e, float partial) {
        if (e == null) return 1f;
        float p = channelProgress(e, partial);
        if (p > 0f) return 1f + 0.3f * p + 0.08f * p * Mth.sin((e.tickCount + partial) * 0.5f);
        return gesturePose(e, handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm), partial).aura();
    }

    // ---------- первое лицо ----------

    /** Удар о землю от первого лица: p, подъём, вперёд, наклон (°). */
    static final float[][] FP_SLAM = {{0f, 0f, 0f, 0f}, {0.35f, 0.34f, 0.06f, 16f}, {0.5f, -0.24f, -0.3f, -40f}, {0.72f, -0.2f, -0.27f, -36f},
            {1f, 0f, 0f, 0f}};
    /** Подъём над головой от первого лица: p, к середине, подъём, вперёд, наклон (°). */
    static final float[][] FP_RAISE = {{0f, 0f, 0f, 0f, 0f}, {0.25f, 0.2f, 0.45f, -0.12f, -10f}, {0.75f, 0.2f, 0.47f, -0.12f, -7f},
            {1f, 0f, 0f, 0f, 0f}};

    public static boolean staffHand(PoseStack pose, LocalPlayer p, HumanoidArm arm, ItemStack stack, float partial, float equip, float swing) {
        int s = sign(arm);
        float age = p.tickCount + partial;
        boolean using = p.isUsingItem() && handArm(p, p.getUsedItemHand()) == arm;
        float ch = using ? channelProgress(p, partial) : 0f;
        pose.translate(s * 0.56f, -0.52f + equip * -0.6f + Mth.sin(age * 0.07f) * 0.008f, -0.72f);
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(age * 0.045f) * 0.8f));
        // на ходу посох выносится вперёд и ставится в такт шагам (п. 4.56)
        float amount = Math.min(1f, p.walkAnimation.speed(partial)) * (1f - ch);
        if (amount > 0.01f) {
            float psi = p.walkAnimation.position(partial) * 0.6662f + (arm == HumanoidArm.RIGHT ? Mth.PI : 0f);
            float u = Mth.cos(psi), lifted = Math.max(0f, Mth.sin(psi));
            pose.translate(0f, 0.045f * lifted * amount - 0.02f * amount, 0.07f * u * amount);
            pose.mulPose(Axis.XP.rotationDegrees(-9f * u * amount));
        }
        // п. 4.80: жест печати — по своему таймеру (ванильный взмах короче)
        float g = handArm(p, p.swingingArm == null ? InteractionHand.MAIN_HAND : p.swingingArm) == arm ? gestureProgress(p, partial) : 0f;
        if (g > 0f) {
            switch (gestureOf(p)) {
                case SWEEP -> {
                    float w = envelope(g, 0.2f, 0.7f), yy = keys(g, SWEEP_YAW)[0];
                    pose.translate(-s * 0.14f * w + s * 0.16f * yy * w, 0.1f * w, -0.24f * w);
                    pose.mulPose(Axis.YP.rotationDegrees(-s * 38f * yy * w));
                    pose.mulPose(Axis.XP.rotationDegrees(-30f * w));
                    pose.mulPose(Axis.ZP.rotationDegrees(s * 18f * yy * w));
                }
                case SLAM -> {
                    float w = envelope(g, 0.08f, 0.85f);
                    float[] k = keys(g, FP_SLAM);
                    pose.translate(-s * 0.16f * w, k[0], k[1]);
                    pose.mulPose(Axis.XP.rotationDegrees(k[2]));
                }
                case RAISE -> {
                    float w = envelope(g, 0.08f, 0.85f);
                    float[] k = keys(g, FP_RAISE);
                    pose.translate(-s * k[0], k[1], k[2]);
                    pose.mulPose(Axis.XP.rotationDegrees(k[3]));
                    pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(age * 1.7f) * 1.2f * w));
                }
                default -> {
                    float t = thrust(g);
                    pose.translate(-s * 0.12f * t, 0.1f * t, -0.32f * t);
                    pose.mulPose(Axis.XP.rotationDegrees(-28f * t));
                }
            }
        }
        if (ch > 0f) {
            pose.translate(-s * 0.42f * ch, 0.16f * ch, -0.12f * ch);
            pose.mulPose(Axis.XP.rotationDegrees(-34f * ch));
            pose.mulPose(Axis.YP.rotationDegrees(-s * 14f * ch));
            pose.mulPose(Axis.ZP.rotationDegrees(s * 10f * ch + Mth.sin(age * 1.9f) * 1.5f * ch));
        }
        return true;
    }

    /**
     * Оружие от первого лица (п. 4.81, п. 4.107): удар — ванильная дуга со своим весом у каждого оружия ({@link Strike}).
     * Пока идёт удар меча или топора, ванильная просадка руки после атаки не видна — возвращается с концом удара, вдвое
     * мягче; у инструментов — как у ванили.
     */
    public static boolean weaponHand(PoseStack pose, LocalPlayer p, HumanoidArm arm, ItemStack stack, float partial, float equip,
                                     float swing, boolean sword) {
        if (p.isUsingItem() && handArm(p, p.getUsedItemHand()) == arm) return false; // своё действие предмета — по-ванильному
        int s = sign(arm);
        float age = p.tickCount + partial;
        float hold = strikeHold(p, partial, arm);
        boolean tool = strikesFor(stack) == Strike.TOOLS;
        float dip = tool ? -0.6f : -0.3f * (1f - hold);
        pose.translate(s * 0.56f, -0.52f + equip * dip + Mth.sin(age * 0.06f) * 0.006f, -0.72f);
        strikePose(pose, p, partial, arm);
        return true;
    }

    // ---------- кто сейчас рисуется (для посоха в руке от третьего лица) ----------

    private static final ArrayDeque<LivingEntity> RENDERING = new ArrayDeque<>();

    public static LivingEntity rendering() {
        return RENDERING.peek();
    }

    /** Что повернули у сущности на время рисования: поворот тела и головы (°); null — ничего. */
    private record Turned(LivingEntity entity, float body, float head) {}

    private static final ArrayDeque<java.util.Optional<Turned>> TURNED = new ArrayDeque<>();

    /** Удар всем телом (п. 4.130): поворот — углами самой сущности (имя над головой не крутится), наклон и шаг — позой. */
    private static java.util.Optional<Turned> turn(LivingEntity e, PoseStack pose, float partial) {
        float[] b = e.isPassenger() || e.isSleeping() || e.isFallFlying() || e.isSwimming() ? null : strikeBody(e, partial);
        if (b == null) return java.util.Optional.empty();
        int s = sign(debug(e) != null || SWINGS.get(e) == null ? e.getMainArm() : SWINGS.get(e).arm);
        Swing sw = SWINGS.get(e);
        Frozen debug = debug(e);
        boolean whole = debug != null ? debug.strike.turns() : sw != null && sw.strike.turns();
        float spin = -s * b[0], head = whole ? spin : 0f;
        e.yBodyRot += spin;
        e.yBodyRotO += spin;
        e.yHeadRot += head;
        e.yHeadRotO += head;
        float yaw = Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot) * Mth.DEG_TO_RAD, fx = -Mth.sin(yaw), fz = Mth.cos(yaw);
        if (whole) { // шаг и наклон — туда, куда смотрел, а не по кругу
            float y0 = yaw - head * Mth.DEG_TO_RAD;
            fx = -Mth.sin(y0);
            fz = Mth.cos(y0);
        }
        pose.pushPose();
        float sink = 0.72f * (1f - Mth.cos(b[3] * 0.9f)) * (1f - 0.7f * Math.min(1f, e.walkAnimation.speed(partial)));
        pose.translate(fx * b[2], -sink, fz * b[2]);
        pose.mulPose(new org.joml.Quaternionf().fromAxisAngleDeg(fz, 0f, -fx, b[1])); // ось — вправо от взгляда: верх идёт вперёд
        return java.util.Optional.of(new Turned(e, spin, head));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        RENDERING.push(event.getEntity());
        TURNED.push(turn(event.getEntity(), event.getPoseStack(), event.getPartialTick()));
    }

    @SubscribeEvent
    static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        if (!RENDERING.isEmpty()) RENDERING.pop();
        if (TURNED.isEmpty()) return;
        TURNED.pop().ifPresent(t -> {
            restore(t);
            event.getPoseStack().popPose();
        });
    }

    private static void restore(Turned t) {
        t.entity.yBodyRot -= t.body;
        t.entity.yBodyRotO -= t.body;
        t.entity.yHeadRot -= t.head;
        t.entity.yHeadRotO -= t.head;
    }

    @SubscribeEvent
    static void onFrame(RenderFrameEvent.Pre event) {
        RENDERING.clear();
        for (var t : TURNED) t.ifPresent(HandAnimations::restore); // рисование прервалось — вернуть углы
        TURNED.clear();
    }
}
