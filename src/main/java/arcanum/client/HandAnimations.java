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
 *   <li>п. 4.81: удары оружием — плавная кривая от замаха к проводке ({@link Strike}), меч попеременно справа и слева,
 *       топор сверху; удар перетекает в следующий; перед бьющим — светящийся след клинка.</li>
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
            if (!(entity instanceof LivingEntity e) || !e.swinging || e.swingTime != 0) continue;
            ItemStack held = e.getItemInHand(e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
            if (held.getItem() instanceof StaffItem) GESTURE_START.put(e, now);
            else if (modWeapon(held)) trail(mc, e, held, startStrike(e, held, now)); // п. 4.81: удар оружием и след клинка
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
        // п. 4.107: удар — ванильный взмах руки (attackTime, его доигрывает HumanoidModel), у меча и топора — свой вес
        HumanoidArm attacking = handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        if (attacking != side) return;
        Strike st = currentStrike(e);
        if (debugP >= 0f && e == Minecraft.getInstance().player) {
            m.attackTime = debugP;
            st = debugStrike;
        }
        float t = m.attackTime;
        if (t <= 0f || st == null) return;
        switch (st) {
            case SWEEP -> { // поперёк: рука уходит вбок, а не вниз
                a.yRot += s * 0.95f * Mth.sin(t * Mth.PI);
                a.xRot += 0.55f * Mth.sin(t * Mth.PI);
                a.zRot -= s * 0.25f * Mth.sin(t * Mth.PI);
            }
            case CHOP -> a.xRot -= 0.75f * Mth.sin(Mth.clamp(t / 0.6f, 0f, 1f) * Mth.PI); // выше над головой — тяжёлый удар
            // п. 4.111: молот — ещё выше и тяжелее; коса — шире и ниже меча; укол и выпад — рука вперёд, а не сверху вниз
            case SLAM -> a.xRot -= 1.05f * Mth.sin(Mth.clamp(t / 0.62f, 0f, 1f) * Mth.PI);
            case REAP -> {
                a.yRot += s * 1.2f * Mth.sin(t * Mth.PI);
                a.xRot += 0.8f * Mth.sin(t * Mth.PI);
                a.zRot -= s * 0.32f * Mth.sin(t * Mth.PI);
            }
            case STAB, THRUST -> {
                float k = st == Strike.THRUST ? 1f : 0.7f;
                a.xRot += 0.55f * k * Mth.sin(t * Mth.PI);
                a.yRot -= s * 0.3f * k * Mth.sin(t * Mth.PI);
            }
            default -> { }
        }
    }

    // ---------- удары оружием (п. 4.81, переделано в п. 4.107): ванильная дуга, у каждого оружия свой вес ----------

    /**
     * Удар оружием (п. 4.107): путь — ванильный взмах (рука и предмет идут той же дугой, что у ванильного меча, — удар
     * не выбивается из игры), но у каждого оружия свой вес и ход. Меч: наискось сверху (SLASH), следующим в серии —
     * горизонтальный взмах справа налево (SWEEP); топор: короткий подъём, тяжёлый удар сверху и отдача (CHOP); кирка,
     * лопата и любая добыча блоков — ванильный взмах (TOOL), череда взмахов идёт ровно. ticks — длительность;
     * след — наклон к горизонту (°), сторона, откуда начинается (1 — справа), радиус (0 — без следа).
     */
    enum Strike {
        SLASH(8, 35, 1, 0.75f), SWEEP(8, 6, 1, 0.8f), CHOP(10, 90, 1, 0.8f), TOOL(6, 90, 1, 0f),
        // п. 4.111: кинжал — короткий укол (STAB) вперемежку с ударом наискось; копьё — выпад (THRUST); коса — широкий
        // низкий взмах справа налево (REAP), след шире; молот — высокий замах и удар сверху (SLAM)
        STAB(6, 0, 1, 0f), THRUST(10, 0, 1, 0f), REAP(12, 10, 1, 1.3f), SLAM(14, 90, 1, 0.95f),
        // п. 4.112: хлыст — тот же путь, что удар мечом наискось, но быстрее и с длинным следом (бьёт на 3 блока дальше)
        LASH(7, 40, 1, 1.45f);

        final int ticks;
        final float trailTilt, trailFrom, trailRadius;

        Strike(int ticks, float trailTilt, float trailFrom, float trailRadius) {
            this.ticks = ticks;
            this.trailTilt = trailTilt;
            this.trailFrom = trailFrom;
            this.trailRadius = trailRadius;
        }
    }

    static final Strike[] SWORD = {Strike.SLASH, Strike.SWEEP}, AXE = {Strike.CHOP}, TOOLS = {Strike.TOOL},
            DAGGER = {Strike.STAB, Strike.SLASH, Strike.STAB}, SPEAR = {Strike.THRUST}, SCYTHE = {Strike.REAP}, HAMMER = {Strike.SLAM},
            WHIP = {Strike.LASH, Strike.SWEEP}, RAPIER = {Strike.STAB, Strike.THRUST, Strike.STAB};
    /** Пауза дольше этого (тики) — серия меча начинается заново, с удара наискось. */
    static final int COMBO_RESET = 30;
    /** Сколько тиков недоигранный удар перетекает в новый (когда бьют чаще, чем удар кончается). */
    static final float BLEND_TICKS = 3f;
    /** Топор: ход, подъём (°, &gt; 0 — назад), подъём руки, вперёд, крен (°). Наверху — короткая задержка, внизу — отдача. */
    static final float[][] CHOP_KEYS = {{0f, 0f, 0f, 0f, 0f}, {0.24f, 4f, 0.1f, -0.14f, 8f}, {0.52f, -96f, -0.14f, -0.2f, -12f},
            {0.64f, -88f, -0.12f, -0.18f, -10f}, {1f, 0f, 0f, 0f, 0f}};
    /**
     * Меч, взмах поперёк (SWEEP): ход; сдвиг x (к центру экрана — минус), y, z (от камеры — минус); крен клинка в
     * плоскости экрана (°, &gt; 0 — кладёт клинок горизонтально); поворот вокруг вертикали (°, &lt; 0 — остриём от
     * камеры). Замах вправо с клинком «на себя», проход через экран, проводка влево и возврат.
     */
    static final float[][] SWEEP_KEYS = {{0f, 0f, 0f, 0f, 0f, 0f}, {0.18f, 0.16f, 0.12f, 0.02f, 46f, -30f},
            {0.45f, -0.32f, 0.1f, -0.14f, 54f, 0f}, {0.62f, -0.72f, 0.08f, -0.06f, 60f, 32f},
            {0.82f, -0.34f, 0.03f, 0f, 30f, 14f}, {1f, 0f, 0f, 0f, 0f, 0f}};

    /** Молот (п. 4.111): как топор, но замах выше и дольше, удар ниже, отдача сильнее. */
    static final float[][] HAMMER_KEYS = {{0f, 0f, 0f, 0f, 0f}, {0.34f, 16f, 0.16f, -0.08f, 10f}, {0.58f, -108f, -0.2f, -0.26f, -14f},
            {0.72f, -100f, -0.17f, -0.22f, -12f}, {1f, 0f, 0f, 0f, 0f}};
    /** Коса (п. 4.111): как взмах меча поперёк, но шире и ниже — лезвие проходит через весь экран у пояса. */
    static final float[][] REAP_KEYS = {{0f, 0f, 0f, 0f, 0f, 0f}, {0.2f, 0.24f, 0.08f, 0.04f, 52f, -36f},
            {0.46f, -0.36f, -0.02f, -0.16f, 62f, 0f}, {0.64f, -0.88f, -0.06f, -0.06f, 66f, 38f},
            {0.84f, -0.42f, -0.02f, 0f, 34f, 16f}, {1f, 0f, 0f, 0f, 0f, 0f}};
    /** Укол и выпад (п. 4.111): ход; сдвиг x, y, z (вперёд — минус); наклон острия вперёд (°). Короткий отвод, бросок, возврат. */
    static final float[][] STAB_KEYS = {{0f, 0f, 0f, 0f, 0f}, {0.22f, 0.02f, -0.03f, 0.08f, -10f}, {0.46f, -0.1f, 0.05f, -0.42f, -38f},
            {0.62f, -0.1f, 0.05f, -0.4f, -36f}, {1f, 0f, 0f, 0f, 0f}};

    /** Удар на сущность: номер в серии, начало (тик мира), предмет, рука; прошлый недоигранный — для перетекания. */
    static final class Swing {
        int index, item = -1;
        long start = -1000, blendStart;
        Strike strike, prev;
        float prevP;
        HumanoidArm arm = HumanoidArm.RIGHT, prevArm = HumanoidArm.RIGHT;
    }

    private static final Map<LivingEntity, Swing> SWINGS = new WeakHashMap<>();
    /** Отладка (сцена hands): поза удара своего игрока заморожена на ходе debugP (−1 — нет). */
    static Strike debugStrike = Strike.SLASH;
    static float debugP = -1f;

    /** Оружие и инструменты мода (у них свои удары и след). */
    static boolean modWeapon(ItemStack stack) {
        for (var t : GearRenderers.TOOLS) if (stack.is(t.get())) return true;
        return false;
    }

    static Strike[] strikesFor(ItemStack stack) {
        String name = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (name.endsWith("_dagger")) return DAGGER;
        if (name.endsWith("_spear")) return SPEAR;
        if (name.endsWith("_scythe")) return SCYTHE;
        if (name.endsWith("_hammer") || name.endsWith("_flail")) return HAMMER; // п. 4.112: кистень — тяжёлый удар сверху
        if (name.endsWith("_whip")) return WHIP;
        if (name.endsWith("_rapier")) return RAPIER;
        return name.endsWith("_sword") ? SWORD : name.endsWith("_axe") ? AXE : TOOLS;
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
            float oldP = (now - sw.start) / (float) sw.strike.ticks;
            if (oldP < 1f) {
                sw.prev = sw.strike;
                sw.prevP = oldP;
                sw.prevArm = sw.arm;
                sw.blendStart = now;
            }
        }
        boolean dig = mining(Minecraft.getInstance(), e);
        sw.index = now - sw.start > COMBO_RESET || item != sw.item || dig ? 0 : sw.index + 1;
        Strike[] set = dig ? TOOLS : strikesFor(stack);
        sw.strike = set[Math.floorMod(sw.index, set.length)];
        sw.start = now;
        sw.item = item;
        sw.arm = handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm);
        return sw.strike;
    }

    /** Какой удар сейчас идёт у сущности (null — никакого). */
    static Strike currentStrike(LivingEntity e) {
        Swing sw = SWINGS.get(e);
        if (sw == null || sw.strike == null) return null;
        return e.level().getGameTime() - sw.start <= sw.strike.ticks + 1 ? sw.strike : null;
    }

    /** Ход следа (отладка: голова следа замораживается на той же доле пути). */
    static float strikeTravel(float p) {
        return Mth.clamp(p * 1.6f, 0f, 1f);
    }

    /** Вес удара для удержания руки наверху: весь удар — 1, к концу — спад. */
    static float strikeWeight(float p) {
        if (p <= 0f || p >= 1f) return 0f;
        return p < 0.7f ? 1f : 1f - smooth((p - 0.7f) / 0.3f);
    }

    /**
     * Первое лицо: поза удара st на ходе p (0…1) с весом k — как у ванили: сдвиг руки, затем повороты вокруг кисти
     * (Y +45°, Z, X, Y −45°). TOOL — ровно ванильный взмах; SLASH — он же, но ход сглажен (мягче разгон и проводка)
     * и замах чуть шире; SWEEP — поперёк, справа налево; CHOP — по ключам {@link #CHOP_KEYS}.
     */
    static void applyStrike(PoseStack pose, Strike st, float p, float k, int s) {
        if (k <= 0f || p <= 0f || p >= 1f) return;
        switch (st) {
            case SWEEP -> { // клинок лёг горизонтально и прошёл через экран справа налево (у левши — зеркально)
                float[] c = spline(p, SWEEP_KEYS);
                pose.translate(s * c[0] * k, c[1] * k, c[2] * k);
                pose.mulPose(Axis.YP.rotationDegrees(s * c[4] * k));   // сначала крен в плоскости экрана, потом поворот
                pose.mulPose(Axis.ZP.rotationDegrees(s * c[3] * k));   // вокруг настоящей вертикали
            }
            case REAP -> {
                float[] c = spline(p, REAP_KEYS);
                pose.translate(s * c[0] * k, c[1] * k, c[2] * k);
                pose.mulPose(Axis.YP.rotationDegrees(s * c[4] * k));
                pose.mulPose(Axis.ZP.rotationDegrees(s * c[3] * k));
            }
            case STAB, THRUST -> { // острие вперёд: короткий отвод и бросок к цели; выпад копьём — длиннее
                float[] c = keys(p, STAB_KEYS);
                float big = st == Strike.THRUST ? 1.45f : 1f;
                pose.translate(s * c[0] * k, c[1] * k, c[2] * big * k);
                pose.mulPose(Axis.YP.rotationDegrees(s * 45f));
                pose.mulPose(Axis.XP.rotationDegrees(c[3] * big * k));
                pose.mulPose(Axis.YP.rotationDegrees(s * -45f));
            }
            case CHOP, SLAM -> {
                float[] c = keys(p, st == Strike.SLAM ? HAMMER_KEYS : CHOP_KEYS);
                pose.translate(s * -0.1f * Mth.sin(p * Mth.PI) * k, c[1] * k, c[2] * k);
                pose.mulPose(Axis.YP.rotationDegrees(s * 45f));
                pose.mulPose(Axis.ZP.rotationDegrees(s * c[3] * k));
                pose.mulPose(Axis.XP.rotationDegrees(c[0] * k));
                pose.mulPose(Axis.YP.rotationDegrees(s * -45f));
            }
            default -> {
                float e = st == Strike.TOOL ? p : 0.5f * p + 0.5f * smooth(p);
                float sq = Mth.sin(Mth.sqrt(e) * Mth.PI), f = Mth.sin(e * e * Mth.PI), big = st == Strike.SLASH || st == Strike.LASH ? 1.1f : 1f;
                pose.translate(s * -0.4f * sq * k, 0.2f * Mth.sin(Mth.sqrt(e) * Mth.TWO_PI) * k, -0.2f * Mth.sin(e * Mth.PI) * k);
                pose.mulPose(Axis.YP.rotationDegrees(s * (45f - 20f * f * k)));
                pose.mulPose(Axis.ZP.rotationDegrees(s * -20f * sq * k));
                pose.mulPose(Axis.XP.rotationDegrees(-80f * big * sq * k));
                pose.mulPose(Axis.YP.rotationDegrees(s * -45f));
            }
        }
    }

    /** Поза удара от первого лица сейчас — с перетеканием недоигранного прошлого. */
    static void strikePose(PoseStack pose, LivingEntity e, float partial, HumanoidArm side) {
        int s = sign(side);
        if (debugP >= 0f && e != null && e == Minecraft.getInstance().player) {
            if (side == e.getMainArm()) applyStrike(pose, debugStrike, debugP, 1f, s);
            return;
        }
        Swing sw = e == null ? null : SWINGS.get(e);
        if (sw == null || sw.strike == null) return;
        double now = e.level().getGameTime() + partial;
        if (sw.prev != null && sw.prevArm == side) {
            float k = 1f - smooth(Mth.clamp((float) (now - sw.blendStart) / BLEND_TICKS, 0f, 1f));
            if (k > 0f) applyStrike(pose, sw.prev, sw.prevP + (float) (now - sw.blendStart) / sw.prev.ticks, k, s);
        }
        if (sw.arm == side) applyStrike(pose, sw.strike, (float) (now - sw.start) / sw.strike.ticks, 1f, s);
    }

    /** Насколько рука сейчас в ударе 0…1 — пока удар идёт, ванильная просадка руки после атаки не видна. */
    static float strikeHold(LivingEntity e, float partial, HumanoidArm side) {
        if (debugP >= 0f && e != null && e == Minecraft.getInstance().player) return side == e.getMainArm() ? strikeWeight(debugP) : 0f;
        Swing sw = e == null ? null : SWINGS.get(e);
        if (sw == null || sw.strike == null || sw.arm != side || sw.strike == Strike.TOOL) return 0f;
        return strikeWeight((float) (e.level().getGameTime() + partial - sw.start) / sw.strike.ticks);
    }

    /** Цвет следа и отклика: Эфирная сталь — голубой, Пустота — фиолетовый. */
    static int weaponColor(ItemStack stack) {
        String name = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (name.startsWith("luminite")) return 0x8CFFD0;
        if (name.startsWith("storm_quartz")) return 0xB8DCFF;
        if (name.startsWith("blightglass")) return 0xD87AE0;
        if (name.startsWith("ash_iron")) return 0xFF8A3C;
        if (name.startsWith("amber")) return 0xFFB43C;
        // п. 4.112: трофеи — цвета хозяев
        if (name.startsWith("threshold")) return 0xB070F0;
        if (name.startsWith("jelly")) return 0xFF8CD0;
        if (name.startsWith("toll")) return 0xF4DC9A;
        if (name.startsWith("needle")) return 0xF8D860;
        return name.startsWith("void") ? 0xD090FF : name.startsWith("starsilver") ? 0xE6EEFF : 0x9CF0FF;
    }

    /**
     * След клинка: тонкая светящаяся дуга перед взглядом бьющего по ходу удара (меч — наискось или поперёк, топор —
     * сверху вниз), быстро гаснет. Не при добыче блоков — там взмахи идут чередой.
     */
    static void trail(Minecraft mc, LivingEntity e, ItemStack stack, Strike st) {
        if (st.trailRadius <= 0f || mc.level == null) return;
        if (mining(mc, e)) return;
        net.minecraft.world.phys.Vec3 eye = e.getEyePosition(1f), f = e.getViewVector(1f);
        net.minecraft.world.phys.Vec3 r = f.cross(new net.minecraft.world.phys.Vec3(0, 1, 0));
        r = r.lengthSqr() < 1e-4 ? new net.minecraft.world.phys.Vec3(1, 0, 0) : r.normalize();
        net.minecraft.world.phys.Vec3 u = r.cross(f).normalize();
        if (handArm(e, e.swingingArm == null ? InteractionHand.MAIN_HAND : e.swingingArm) == HumanoidArm.LEFT) r = r.scale(-1);
        double tilt = Math.toRadians(st.trailTilt);
        net.minecraft.world.phys.Vec3 d = r.scale(Math.cos(tilt) * st.trailFrom).add(u.scale(Math.sin(tilt))).normalize();
        net.minecraft.world.phys.Vec3 c = eye.add(f.scale(1.05)).add(u.scale(-0.12)).add(r.scale(0.05));
        int life = st == Strike.CHOP || st == Strike.SLAM || st == Strike.REAP ? 4 : 3;
        mc.particleEngine.add(new FxParticles.Slash(mc.level, c, f, d, st.trailRadius, weaponColor(stack), life));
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
        boolean tool = strikesFor(stack) == TOOLS;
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

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        RENDERING.push(event.getEntity());
    }

    @SubscribeEvent
    static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        if (!RENDERING.isEmpty()) RENDERING.pop();
    }

    @SubscribeEvent
    static void onFrame(RenderFrameEvent.Pre event) {
        RENDERING.clear();
    }
}
