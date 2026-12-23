package arcanum.client;

import java.util.HashMap;
import java.util.Map;

import arcanum.ArcanumMod;
import arcanum.gate.GateBlock;
import arcanum.gate.GateBlockEntity;
import arcanum.gate.GateShape;
import arcanum.gate.logic.GateMath;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;
import software.bernie.geckolib.util.RenderUtil;

/**
 * Врата (п. 4.124): каждый камень арки — своя кость st_i, её полёт при сборке и место на земле у разрушенных врат
 * считаются здесь, без ключевых кадров; руны и самоцветы красятся в цвета троп; завеса — сетка по форме проёма,
 * она раскрывается из середины и туда же схлопывается.
 */
public class GateRenderer extends GeoBlockRenderer<GateBlockEntity> {
    private static final ResourceLocation FILM = ArcanumMod.rl("textures/fx/gate_film.png"), FILM_HI = ArcanumMod.rl("textures/fx/gate_film_hi.png");
    /** Порядок костей st_i в path_gate_parts: 3 плиты порога, 5 ярусов столбов парами, 9 камней свода. */
    static final int STONES = 22;
    /** Кто лежит на земле у разрушенных врат и какой порцией поднимается: {кость, порция, x, y, z, наклон, разворот}. */
    private static final float[][] FALLEN = {
            {10, 0, 45, 5.5f, -17, 88, 35}, {12, 0, 29, 6.5f, -25, 74, -50}, {14, 1, 8, 6, -21, 80, 20}, {16, 1, -9, 5.5f, -30, 95, -70},
            {17, 2, -25, 5.5f, -19, 82, 130}, {18, 2, 17, 5.5f, 20, 78, 55}, {19, 2, -13, 5.5f, 23, 96, -25}, {20, 3, 37, 5.5f, 24, 84, 160}, {21, 3, 0, 6.5f, 34, 70, 15}};
    private static final int ARC = 72, RINGS = 7, FRAMES = 32, COLS = 8;
    private static final float MID = 33.5f;
    private static final float[] REACH = new float[ARC + 1], COS = new float[ARC + 1], SIN = new float[ARC + 1];

    static {
        for (int i = 0; i <= ARC; i++) {
            double a = Math.PI * 2 * i / ARC;
            REACH[i] = (float) GateMath.reach(a, MID);
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private static final Map<String, Integer> STONE = new HashMap<>(), RUNE = new HashMap<>();

    static {
        for (int i = 0; i < STONES; i++) STONE.put("st_" + i, i);
        for (int i = 0; i < GateMath.LINKS; i++) RUNE.put("rune_" + i, i);
    }

    private float partial;
    /** Окно врат рисует ту же арку: всегда стоит, завеса — цвета тропы под курсором. */
    private boolean gui;
    private int guiFilm;
    private float guiOpen;

    public GateRenderer() {
        super(new Model());
    }

    static final class Model extends GeoModel<GateBlockEntity> {
        private static final ResourceLocation GEO = ArcanumMod.rl("geo/entity/path_gate.geo.json"), ANIM = ArcanumMod.rl("animations/entity/path_gate.animation.json"),
                NEW = ArcanumMod.rl("textures/entity/path_gate.png"), OLD = ArcanumMod.rl("textures/entity/path_gate_old.png");

        @Override
        public ResourceLocation getModelResource(GateBlockEntity be) {
            return GEO;
        }

        @Override
        public ResourceLocation getTextureResource(GateBlockEntity be) {
            return be.old() ? OLD : NEW;
        }

        @Override
        public ResourceLocation getAnimationResource(GateBlockEntity be) {
            return ANIM;
        }
    }

    // ---------- камни ----------

    @Override
    public void render(GateBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        partial = partialTick;
        super.render(be, partialTick, pose, buffers, light, overlay);
        if (be.getLevel() == null) return;
        float yRot = gui ? 0 : switch (be.facing()) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-yRot));
        pose.translate(-0.5f, 0f, -0.5f);
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        DeviceFx.F f = new DeviceFx.F(pose, buffers, light, be.getLevel(), be.getBlockPos(), partialTick, yRot);
        light(be, f);
        pose.popPose();
    }

    @Override
    protected Direction getFacing(GateBlockEntity be) {
        return gui ? Direction.NORTH : super.getFacing(be);
    }

    /** Насколько камень на месте: 0 — лежит, 1 — в арке. */
    private float set(GateBlockEntity be, int stone) {
        if (gui) return 1;
        float born = be.bornAge(partial);
        if (born < GateMath.ASSEMBLE) return GateMath.stone(born / GateMath.ASSEMBLE, stone, STONES);
        float[] fallen = fallen(stone);
        if (fallen == null || !be.old() || fallen[1] < be.repair() - 1) return 1;
        if (fallen[1] >= be.repair()) return 0;
        float age = be.raisedAge(partial) - 3 * (stone % 3); // порция поднимается вразнобой
        return age <= 0 ? 0 : GateMath.stone(Math.min(1, age / 100f), 0, 1);
    }

    private static float[] fallen(int stone) {
        for (float[] s : FALLEN) if (s[0] == stone) return s;
        return null;
    }

    /** Где камень лежит до сборки: у разрушенных врат — по списку, у новых — кругом, по обе стороны арки. */
    private static float[] rest(GateBlockEntity be, int stone) {
        float[] s = be.old() ? fallen(stone) : null;
        if (s != null) return new float[]{s[2], s[3], s[4], s[5], s[6]};
        int h = Mth.murmurHash3Mixer(stone * 7919 + 17) & 0xFFFF;
        float a = (stone * 137.5f + (h & 31)) * Mth.DEG_TO_RAD, r = 26 + (h >> 5 & 15);
        float z = r * Mth.sin(a);
        return new float[]{(r + 12) * Mth.cos(a), 6, z + Math.copySign(12, z), 60 + (h >> 9 & 31), h >> 3 & 255};
    }

    @Override
    public void renderRecursively(PoseStack pose, GateBlockEntity be, GeoBone bone, RenderType type, MultiBufferSource buffers, VertexConsumer buffer,
                                  boolean reRender, float partialTick, int light, int overlay, int colour) {
        String name = bone.getName();
        if (name.startsWith("moss") && !be.old()) return;
        Integer rune = RUNE.get(name);
        if (rune != null) {
            float k = runeLight(be, rune);
            int c = rune < be.links().length ? be.links()[rune] : 0x9C98BC;
            if (k > 0) {
                colour = 0xFF000000 | DeviceFx.mix(DeviceFx.mix(0x2A2840, c, Math.min(1, 0.55f + 0.45f * k)), 0xFFFFFF, 0.35f * Math.max(0, k - 0.6f));
                light = DeviceFx.FULL;
            } else colour = 0xFF514E6C; // пустая: просто вырезана в камне
        } else if (name.equals("crystal") || name.startsWith("belt_")) {
            float k = be.whole() ? 0.25f + 0.75f * be.ether() / GateMath.CAPACITY : 0;
            colour = 0xFF000000 | DeviceFx.mix(DeviceFx.mix(0x4C4A60, be.color(), 0.35f + 0.65f * k), 0xFFFFFF, 0.12f * k);
            if (k > 0) light = DeviceFx.FULL;
        }
        Integer stone = STONE.get(name);
        if (stone != null) {
            float k = set(be, stone);
            if (k != 1f) {
                float[] s = rest(be, stone);
                float u = 1 - k, px = bone.getPivotX(), py = bone.getPivotY(), pz = bone.getPivotZ();
                float grow = be.bornAge(partial) < GateMath.ASSEMBLE ? Mth.clamp(be.bornAge(partial) / 7f - stone * 0.12f, 0f, 1f) : 1f;
                if (grow <= 0) return;
                pose.pushPose();
                float hop = 9 * Mth.sin((float) Math.PI * Mth.clamp(k, 0, 1)); // дугой, а не по прямой
                pose.translate((s[0] - px) * u / 16f, ((s[1] - py) * u + hop) / 16f, (s[2] - pz) * u / 16f);
                RenderUtil.translateToPivotPoint(pose, bone);
                pose.mulPose(Axis.YP.rotationDegrees(s[4] * u));
                pose.mulPose(Axis.XP.rotationDegrees(s[3] * u));
                pose.scale(grow, grow, grow);
                RenderUtil.translateAwayFromPivotPoint(pose, bone);
                super.renderRecursively(pose, be, bone, type, buffers, buffer, reRender, partialTick, light, overlay, colour);
                pose.popPose();
                return;
            }
        }
        super.renderRecursively(pose, be, bone, type, buffers, buffer, reRender, partialTick, light, overlay, colour);
    }

    /** Свет руны: пустая не горит, у тропы тлеет; при открытии вспыхивают по очереди. */
    private float runeLight(GateBlockEntity be, int i) {
        boolean path = i < be.links().length;
        float idle = path ? 0.42f + 0.12f * Mth.sin((be.getLevel().getGameTime() + partial) * 0.06f + i * 1.9f) : 0;
        float age = be.phaseAge(partial);
        return switch (be.phase()) {
            case OPENING -> Math.max(idle, Mth.clamp((age - i * 5) / 4f, 0, 1));
            case OPEN -> 0.85f + 0.15f * Mth.sin(age * 0.2f - i * 1.05f);
            case CLOSING -> Math.max(idle, 1 - age / GateMath.CLOSING);
            default -> idle;
        };
    }

    // ---------- свет и завеса ----------

    private void light(GateBlockEntity be, DeviceFx.F f) {
        BlockState state = be.getBlockState();
        if (!be.whole() || !state.hasProperty(GateBlock.FACING)) return;
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Direction face = be.facing(), right = GateShape.right(face);
        Vec3 d = cam.subtract(Vec3.atBottomCenterOf(be.getBlockPos()));
        // камера в осях арки (px): x — вправо по модели, z — назад
        float cx = gui ? 0 : (float) -(d.x * right.getStepX() + d.z * right.getStepZ()) * 16, cz = gui ? -400 : (float) -(d.x * face.getStepX() + d.z * face.getStepZ()) * 16;
        float cy = gui ? MID : (float) d.y * 16, side = cz < 0 ? -1 : 1;
        if (be.bornAge(partial) < GateMath.ASSEMBLE && !gui) {
            float t = be.bornAge(partial) / GateMath.ASSEMBLE;
            f.halo(be.color(), 0.3f * Mth.sin((float) Math.PI * t), 8, MID, 8, 60);
            f.circle(be.color(), 0.55f * Mth.sin((float) Math.PI * t), 8, 0.6f, 8, 44, f.t * 40);
            return;
        }
        if (gui) { // в окне ореолы повернулись бы к камере мира, а не к экрану
            if (guiOpen > 0.01f) film(f, guiFilm, guiOpen, cx, cy, cz, side);
            return;
        }
        float full = be.ether() / GateMath.CAPACITY;
        f.halo(be.color(), 0.12f + 0.3f * full + 0.05f * Mth.sin(f.t * 1.6f), 8, 72.3f, 8 + side * 9.5f, 9);
        float age = be.phaseAge(partial);
        for (int i = 0; i < GateMath.LINKS; i++) {
            float k = runeLight(be, i);
            if (k <= 0) continue;
            int c = i < be.links().length ? be.links()[i] : be.targetColor();
            var bone = getGeoModel().getBone("rune_" + i);
            if (bone.isPresent()) f.halo(c, 0.42f * k, 8 + bone.get().getPivotX(), bone.get().getPivotY(), 8 + side * 8, 7.5f);
        }
        float open = switch (be.phase()) {
            case OPEN -> unfold(age / 12f);
            case CLOSING -> 1 - Mth.square(Math.min(1, age / GateMath.CLOSING));
            default -> 0f;
        };
        int color = be.targetColor();
        if (be.phase() == GateBlockEntity.Phase.OPENING) { // свет собирается в точку посреди проёма
            float k = Mth.clamp((age - 8) / (GateMath.OPENING - 8f), 0, 1);
            f.halo(color, k * k, 8, MID, 8, 4 + 16 * (1 - k) + 5 * k);
            f.halo(0xFFFFFF, k * k * k * 0.8f, 8, MID, 8, 3.5f);
        }
        if (open <= 0.01f) return;
        film(f, color, open, cx, cy, cz, side);
        f.wall(color, 0.34f * open, 8, MID, 8 + side * 1.6f, 58, side);
        if (be.phase() == GateBlockEntity.Phase.OPEN && age < 16) { // волна света в миг открытия
            float k = age / 16f;
            f.wall(DeviceFx.mix(color, 0xFFFFFF, 0.5f), (1 - k) * (1 - k), 8, MID, 8 + side * 2, 20 + 70 * k, side);
            f.ripple(color, 0.8f * (1 - k), 8, 0.7f, 8, 14 + 70 * k);
        }
        f.ripple(color, 0.3f * open, 8, 0.5f, 8, 40 + 3 * Mth.sin(f.t * 2)); // отсвет на земле
    }

    /** Раскрытие с небольшим перелётом. */
    private static float unfold(float t) {
        if (t >= 1) return 1;
        float u = 1 - t;
        return 1 - u * u * u * (1 - 1.4f * t);
    }

    private static void film(DeviceFx.F f, int rgb, float open, float cx, float cy, float cz, float side) {
        int frame = (int) (f.t * 11) % FRAMES;
        PoseStack.Pose p = f.pose.last();
        int deep = 0xFF000000 | DeviceFx.mix(0, rich(rgb), 0.88f), glow = DeviceFx.scaled(DeviceFx.mix(rgb, 0xFFFFFF, 0.25f), 0.85f * Math.min(1, open));
        // завеса непрозрачна: сквозь полупрозрачную просвечивали небо и облака, а рисунок тумана пропадал
        VertexConsumer base = f.buffers.getBuffer(RenderType.entityCutoutNoCull(FILM));
        mesh(p, base, f.t, frame, open, 0, side, deep, 0, 0);
        // блики — на вид глубже самой завесы: чуть отстают от взгляда
        float far = 5f / Math.max(24, Math.abs(cz)), sx = Mth.clamp(-cx * far, -4, 4), sy = Mth.clamp(-(cy - MID) * far, -4, 4);
        VertexConsumer hi = f.buffers.getBuffer(RenderType.eyes(FILM_HI));
        mesh(p, hi, f.t, frame, open, side * 0.35f, side, glow, sx, sy);
    }

    /** Насыщеннее: у завесы тон важнее белизны. */
    private static int rich(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        float m = (r + g + b) / 3f;
        return Mth.clamp(Math.round(m + (r - m) * 1.45f), 0, 255) << 16 | Mth.clamp(Math.round(m + (g - m) * 1.45f), 0, 255) << 8 | Mth.clamp(Math.round(m + (b - m) * 1.45f), 0, 255);
    }

    private static void mesh(PoseStack.Pose p, VertexConsumer vc, float t, int frame, float open, float dz, float side, int argb, float sx, float sy) {
        for (int j = 0; j < ARC; j++) {
            // лицом к камере: у аддитивного слоя обратная сторона отсекается
            int a = side < 0 ? j + 1 : j, b = side < 0 ? j : j + 1;
            for (int r = 0; r < RINGS; r++) {
                float q0 = r / (float) RINGS, q1 = (r + 1) / (float) RINGS;
                vertex(p, vc, t, frame, open, dz, side, argb, a, q0, sx, sy);
                vertex(p, vc, t, frame, open, dz, side, argb, a, q1, sx, sy);
                vertex(p, vc, t, frame, open, dz, side, argb, b, q1, sx, sy);
                vertex(p, vc, t, frame, open, dz, side, argb, b, q0, sx, sy);
            }
        }
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer vc, float t, int frame, float open, float dz, float side, int argb, int i, float q, float sx, float sy) {
        float r = REACH[i] * q, x = COS[i] * r, y = MID + SIN[i] * r, calm = 1 - q * q;
        float bend = 0.75f * calm * Mth.sin(q * 11 - t * 3.2f), twist = (1 - Math.min(1, open)) * 2.4f * (1 - q);
        float co = Mth.cos(twist), si = Mth.sin(twist), ex = x * co - (y - MID) * si, ey = x * si + (y - MID) * co;
        float u = Mth.clamp((x + sx * calm + 24) / 48f, 0.006f, 0.994f), v = Mth.clamp((64 - y - sy * calm) / 64f, 0.005f, 0.995f);
        vc.addVertex(p, 8 + ex * open, MID + ey * open, 8 + dz + bend).setColor(argb).setUv((frame % COLS + u) / COLS, (frame / COLS + v) / (FRAMES / COLS))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(DeviceFx.FULL).setNormal(p, 0, 1, 0); // нормаль вверх — ровный полный свет с любой стороны
    }

    // ---------- арка в окне ----------

    private static GateRenderer window;

    /** Нарисовать врата в окне: x, y — середина порога, size — экранных пикселей в блоке, yaw — поворот арки. */
    static void inGui(net.minecraft.client.gui.GuiGraphics g, GateBlockEntity be, float x, float y, float size, float yaw, int film, float open) {
        if (window == null) window = new GateRenderer();
        GateRenderer r = window;
        r.gui = true;
        r.guiFilm = film;
        r.guiOpen = open;
        PoseStack pose = g.pose();
        g.flush();
        pose.pushPose();
        pose.translate(x, y, 160);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(9));
        pose.mulPose(Axis.YP.rotationDegrees(180 + yaw));
        pose.translate(-0.5f, 0, -0.5f);
        com.mojang.blaze3d.platform.Lighting.setupForEntityInInventory();
        try {
            r.render(be, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), pose, g.bufferSource(), DeviceFx.FULL, OverlayTexture.NO_OVERLAY);
        } finally {
            g.flush();
            pose.popPose();
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        }
    }

    // ---------- видимость ----------

    @Override
    public AABB getRenderBoundingBox(GateBlockEntity be) {
        return GateShape.bounds(be.getBlockPos(), be.facing()).inflate(2.5);
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}
