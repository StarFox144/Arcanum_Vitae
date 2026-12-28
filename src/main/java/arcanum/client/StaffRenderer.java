package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * Посох в руке, на земле, в рамке и на стойке (п. 4.52). Модель предмета — {@code builtin/entity} (в инвентаре —
 * прежние слои), а здесь рисуются:
 * <ol>
 *   <li>3D-модель {@code staff3d_<древко>_<навершие>} (запечённый OBJ, п. 4.45) со своими трансформами вида;</li>
 *   <li>от третьего лица — наклон по позе ({@link HandAnimations#staffTilt}): при выпаде и удержании навершие
 *       смотрит вперёд, а не на плечо, как было бы при повороте руки;</li>
 *   <li>аура вокруг сердечника цвета его эссенции: кольцо из четырёх знаков кружит и покачивается, наклонное
 *       кольцо из трёх — навстречу, три искры поднимаются по древку к навершию и гаснут; при ударе аура
 *       вспыхивает, при удержании разрастается и пульсирует. Светится и в темноте (entityTranslucentEmissive: цвет
 *       не выгорает добела на светлом небе, как при сложении цветов у RenderType.eyes).</li>
 * </ol>
 */
public class StaffRenderer extends BlockEntityWithoutLevelRenderer {
    /** Белая текстура: цвет ауры целиком задаёт эссенция сердечника. */
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    /** Сердечник посоха — в (8, 23, 8) пикселях модели (GenArt, staff_model; п. 4.78 — навершие крупнее). */
    private static final float CX = 8f, CY = 23f, CZ = 8f;
    /** п. 4.78: ореол сердечника — мягкий свет (сложение цветов), текстура магического света п. 4.76. */
    private static final ResourceLocation HALO = ArcanumMod.rl("textures/fx/halo.png");
    /** Цвет лент под навершием — по навершию (порядок StaffParts.Cap): медь, золото, звёздное серебро, эфир, безмолвие. */
    static final int[] RIBBON = {0x8A2A1E, 0x1E3A8A, 0xDCE4F2, 0x2A7AB0, 0x2A1E36};
    private static final java.util.Map<LivingEntity, Long> MOTES = new java.util.WeakHashMap<>();
    /** От третьего лица посох наклонён верхом наружу (рад): крупное навершие (п. 4.78) иначе заслоняло лицо. */
    static final float LEAN = 0.16f;

    public StaffRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    static ModelResourceLocation model(StaffParts.Shaft shaft, StaffParts.Cap cap) {
        return ModelResourceLocation.standalone(ArcanumMod.rl("item/staff3d_" + shaft.id + "_" + cap.id));
    }

    /** Модели staff3d больше не родители моделей предмета — грузим их сами. */
    static void registerModels(ModelEvent.RegisterAdditional event) {
        for (var shaft : StaffParts.Shaft.values())
            for (var cap : StaffParts.Cap.values()) event.register(model(shaft, cap));
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        StaffData data = StaffItem.data(stack);
        BakedModel staff = mc.getModelManager().getModel(model(data.shaftType(), data.capType()));
        boolean left = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        float partial = HandAnimations.partial();
        LivingEntity holder = ctx.firstPerson() ? mc.player
                : ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND ? HandAnimations.rendering() : null;
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        if (holder != null && !ctx.firstPerson()) {
            // ход с посохом (п. 4.56): наклон гасит поворот руки, опускание держит острие на земле
            var side = left ? net.minecraft.world.entity.HumanoidArm.LEFT : net.minecraft.world.entity.HumanoidArm.RIGHT;
            pose.mulPose(Axis.YP.rotation(left ? -LEAN : LEAN)); // п. 4.78: верх наружу — навершие не перед лицом
            pose.mulPose(Axis.XP.rotation(HandAnimations.staffTilt(holder, side, partial)));
            pose.translate(0f, 0f, -HandAnimations.staffSlide(holder, side, partial) / 16f);
        }
        staff = staff.applyTransform(ctx, pose, left);
        pose.translate(-0.5f, -0.5f, -0.5f);
        for (BakedModel pass : staff.getRenderPasses(stack, true)) {
            for (RenderType type : pass.getRenderTypes(stack, true)) {
                mc.getItemRenderer().renderModelLists(pass, stack, light, overlay, pose, ItemRenderer.getFoilBufferDirect(buffers, type, true, stack.hasFoil()));
            }
        }
        if (mc.level != null) {
            float boost = holder == null ? 1f : HandAnimations.auraScale(holder, partial);
            int color = StaffItem.coreColor(stack, mc.level.registryAccess());
            float t = (mc.level.getGameTime() + partial) / 20f;
            aura(pose, buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE)), t, boost, color);
            // п. 4.78: ленты под навершием, кристаллы на орбите, мягкий свет сердечника, огоньки
            float sway = holder == null ? 0f : Math.min(1f, holder.walkAnimation.speed(partial));
            boolean weaver = data.shaftType() == StaffParts.Shaft.WEAVER;
            if (weaver) threads(pose, buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE)), t, sway);
            // обратная сторона отсекается: обе лежат в одной плоскости, и с шейдерами проступали друг сквозь друга точками (п. 4.149)
            else ribbons(pose, buffers.getBuffer(RenderType.entityCutout(WHITE)), t, sway, RIBBON[data.capType().ordinal() % RIBBON.length], light);
            orbit(pose, buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE)), t, boost, color, ctx.firstPerson() ? 0.55f : 1f, weaver);
            float pulse = 0.5f + 0.5f * Mth.sin(t * 2.2f);
            halo(pose, buffers, ctx.firstPerson(), color, (ctx.firstPerson() ? 0.14f : 0.34f) * (0.8f + 0.4f * pulse) * Math.min(2f, boost), 8.5f * boost);
            if (!ctx.firstPerson()) motes(mc, pose, holder, color, boost);
        }
        pose.popPose();
    }

    /**
     * Две ленты под навершием (п. 4.78): по четыре звена, вьются от времени и отлетают на ходу; у кончика — раздвоены.
     * Освещены миром (не светятся), цвет — по навершию.
     */
    static void ribbons(PoseStack pose, VertexConsumer out, float t, float sway, int rgb, int light) {
        int c = 0xFF000000 | rgb, dark = 0xFF000000 | mixRgb(rgb, 0x000000, 0.35f);
        for (int side = 0; side < 2; side++) {
            float x = side == 0 ? 6.3f : 9.7f, y = 16.8f, z = 9.3f;
            float th = side == 0 ? -0.06f : 0.06f, ph = 0.04f, len = 2.4f, w = 1.5f;
            for (int i = 0; i < 4; i++) {
                float k = i + 1;
                // висят: отклонение от вертикали — лёгкое колыхание (сильнее к кончику) и отлёт назад на ходу
                th = (side == 0 ? -0.06f : 0.06f) + Mth.sin(t * 2.1f + i * 0.8f + side * 1.7f) * 0.06f * k * (1f + sway);
                ph = 0.04f + sway * 0.12f * k + Mth.sin(t * 1.6f + i * 0.9f + side) * 0.035f * k;
                float nx = x + len * Mth.sin(th), ny = y - len * Mth.cos(th) * Mth.cos(ph), nz = z + len * Mth.sin(ph);
                float hw = w * (i == 3 ? 0.8f : 1f) / 2f, wx = hw * Mth.cos(th), wy = hw * Mth.sin(th);
                int col = i % 2 == 0 ? c : dark;
                ribbonQuad(pose, out, x - wx, y - wy, z, x + wx, y + wy, z, nx + wx, ny + wy, nz, nx - wx, ny - wy, nz, col, light);
                if (i == 3) { // раздвоенный кончик
                    float tx = nx + 0.9f * Mth.sin(th), ty = ny - 0.9f * Mth.cos(th);
                    ribbonQuad(pose, out, nx - wx, ny - wy, nz, nx, ny, nz, tx - wx * 1.4f, ty - wy * 1.4f, nz, tx - wx * 0.3f, ty - wy * 0.3f, nz, col, light);
                    ribbonQuad(pose, out, nx, ny, nz, nx + wx, ny + wy, nz, tx + wx * 1.4f, ty + wy * 1.4f, nz, tx + wx * 0.3f, ty + wy * 0.3f, nz, col, light);
                }
                x = nx;
                y = ny;
                z = nz;
            }
        }
    }

    /** Нить Мироздания — цвет свечения Ткацкого древка (GenArt, staff3d_glow_weaver). */
    static final int WEAVER_THREAD = 0xFFE89A;

    /**
     * У Посоха Ткача вместо лент — три светящиеся нити Мироздания (п. 4.79): с низа катушек на коромысле (п. 4.107) и из-под него
     * сзади; по пять звеньев, вьются и отлетают на ходу. Каждое звено — два скрещённых квадрата: нить видна с любой стороны.
     */
    static void threads(PoseStack pose, VertexConsumer out, float t, float sway) {
        int c = 0xFF000000 | WEAVER_THREAD, pale = 0xFF000000 | mixRgb(WEAVER_THREAD, 0xFFFFFF, 0.5f);
        float[][] from = {{3.4f, 18.6f, 8f}, {12.6f, 18.6f, 8f}, {8f, 17.9f, 9.6f}};
        for (int n = 0; n < 3; n++) {
            float x = from[n][0], y = from[n][1], z = from[n][2];
            float side = n == 0 ? -1f : n == 1 ? 1f : 0f;
            for (int i = 0; i < 5; i++) {
                float k = i + 1;
                float th = side * 0.1f + Mth.sin(t * 1.9f + i * 0.7f + n * 2.1f) * 0.07f * k * (1f + sway);
                float ph = 0.05f + sway * 0.12f * k + Mth.sin(t * 1.4f + i * 0.8f + n) * 0.04f * k;
                float len = 2.1f, hw = 0.22f;
                float nx = x + len * Mth.sin(th), ny = y - len * Mth.cos(th) * Mth.cos(ph), nz = z + len * Mth.sin(ph);
                float wx = hw * Mth.cos(th), wy = hw * Mth.sin(th);
                int col = i % 2 == 0 ? c : pale;
                ribbonQuad(pose, out, x - wx, y - wy, z, x + wx, y + wy, z, nx + wx, ny + wy, nz, nx - wx, ny - wy, nz, col, 0xF000F0);
                ribbonQuad(pose, out, x, y, z - hw, x, y, z + hw, nx, ny, nz + hw, nx, ny, nz - hw, col, 0xF000F0);
                x = nx;
                y = ny;
                z = nz;
            }
        }
    }

    static void ribbonQuad(PoseStack pose, VertexConsumer out, float x0, float y0, float z0, float x1, float y1, float z1,
                           float x2, float y2, float z2, float x3, float y3, float z3, int argb, int light) {
        PoseStack.Pose p = pose.last();
        float[][] v = {{x0, y0, z0}, {x1, y1, z1}, {x2, y2, z2}, {x3, y3, z3}};
        float[][] uv = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        for (int pass = 0; pass < 2; pass++) { // обе стороны
            for (int i = 0; i < 4; i++) {
                int k = pass == 0 ? i : 3 - i;
                out.addVertex(p, v[k][0] / 16f, v[k][1] / 16f, v[k][2] / 16f).setColor(argb).setUv(uv[k][0], uv[k][1])
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, pass == 0 ? 1 : -1);
            }
        }
    }

    /** Три кристалла кружат вокруг навершия по наклонной орбите, каждый вращается; при ударе орбита шире. */
    static void orbit(PoseStack pose, VertexConsumer out, float t, float boost, int rgb, float scale, boolean spindles) {
        int bright = 0xFF000000 | mixRgb(rgb, 0xFFFFFF, 0.25f), deep = 0xFF000000 | rgb;
        float r = 7.6f * (0.85f + 0.15f * boost) * scale; // от первого лица — теснее и мельче: навершие у самой камеры
        for (int i = 0; i < 3; i++) {
            float a = t * Mth.TWO_PI / 5f + i * Mth.TWO_PI / 3f;
            float x = r * Mth.cos(a), z = r * Mth.sin(a);
            pose.pushPose();
            pose.translate((CX + x) / 16f, (CY + 1.5f + z * 0.35f + Mth.sin(t * 1.7f + i) * 0.5f) / 16f, (CZ + z * 0.94f) / 16f);
            pose.mulPose(Axis.YP.rotationDegrees(t * 120f + i * 40f));
            if (spindles) { // у Посоха Ткача на орбите — веретёна с намотанной нитью, как у Ткача Миров (п. 4.79)
                pose.mulPose(Axis.ZP.rotationDegrees(18f));
                // намотка конусом (широкая снизу), ось чуть торчит: тонкая ось с поперечной намоткой читалась крестом
                box(pose, out, 0, 0.1f * scale, 0, 0.16f * scale, 1.2f * scale, 0xFFE8B828);
                box(pose, out, 0, -0.35f * scale, 0, 0.5f * scale, 0.45f * scale, 0xFF000000 | WEAVER_THREAD);
                box(pose, out, 0, 0.4f * scale, 0, 0.36f * scale, 0.35f * scale, 0xFF000000 | mixRgb(WEAVER_THREAD, 0xFFFFFF, 0.35f));
                box(pose, out, 0, 0.9f * scale, 0, 0.22f * scale, 0.2f * scale, 0xFF000000 | mixRgb(WEAVER_THREAD, 0xFFFFFF, 0.6f));
            } else {
                pose.mulPose(Axis.ZP.rotationDegrees(45f));
                box(pose, out, 0, 0, 0, 0.55f * scale, 0.55f * scale, deep);
                box(pose, out, 0, 0, 0, 0.3f * scale, 0.95f * scale, bright);
            }
            pose.popPose();
        }
    }

    /**
     * Мягкий свет вокруг сердечника (п. 4.78): квадрат с ореолом, всегда к камере, цвета складываются. От первого лица
     * посох рисуется в пространстве взгляда — там «к камере» значит без поворота; иначе — поворот камеры.
     */
    static void halo(PoseStack pose, MultiBufferSource buffers, boolean firstPerson, int rgb, float k, float size) {
        if (k <= 0.01f) return;
        pose.pushPose();
        pose.translate(CX / 16f, CY / 16f, CZ / 16f);
        // в матрице есть масштаб (стойка 0.7, рука 0.85): поворот — с нормировкой столбцов, иначе квадрат ложится боком
        org.joml.Quaternionf r = pose.last().pose().getUnnormalizedRotation(new org.joml.Quaternionf()).normalize();
        org.joml.Quaternionf target = firstPerson ? new org.joml.Quaternionf()
                : new org.joml.Quaternionf(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        pose.mulPose(r.conjugate().mul(target));
        k = Mth.clamp(k, 0f, 1f);
        int c = 0xFF000000 | ((int) (((rgb >> 16) & 255) * k) << 16) | ((int) (((rgb >> 8) & 255) * k) << 8) | (int) ((rgb & 255) * k);
        float s = size / 16f;
        PoseStack.Pose p = pose.last();
        VertexConsumer out = buffers.getBuffer(RenderType.eyes(HALO));
        float[][] v = {{-s, s}, {-s, -s}, {s, -s}, {s, s}}, uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int pass = 0; pass < 2; pass++) { // обе стороны: какой стороной квадрат повёрнут к камере — зависит от вида
            for (int i = 0; i < 4; i++) {
                int q = pass == 0 ? i : 3 - i;
                out.addVertex(p, v[q][0], v[q][1], 0).setColor(c).setUv(uv[q][0], uv[q][1]).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(0xF000F0).setNormal(p, 0, 0, pass == 0 ? 1 : -1);
            }
        }
        pose.popPose();
    }

    /** Огоньки с сердечника в мире (не от первого лица): раз в тик с шансом, при ударе — чаще. */
    static void motes(Minecraft mc, PoseStack pose, LivingEntity holder, int rgb, float boost) {
        if (mc.level == null || mc.isPaused() || holder == null) return;
        long now = mc.level.getGameTime();
        Long last = MOTES.get(holder);
        if (last != null && last == now) return;
        MOTES.put(holder, now);
        var rnd = mc.level.random;
        if (rnd.nextFloat() > (boost > 1.05f ? 0.8f : 0.22f)) return;
        org.joml.Vector3f v = pose.last().pose().transformPosition(CX / 16f, CY / 16f, CZ / 16f, new org.joml.Vector3f());
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        MagicLight.glow(mc.level, rnd.nextBoolean() ? rgb : mixRgb(rgb, 0xFFFFFF, 0.5f), cam.x + v.x + (rnd.nextDouble() - 0.5) * 0.3,
                cam.y + v.y + (rnd.nextDouble() - 0.5) * 0.3, cam.z + v.z + (rnd.nextDouble() - 0.5) * 0.3,
                (rnd.nextDouble() - 0.5) * 0.02, 0.012 + rnd.nextDouble() * 0.015, (rnd.nextDouble() - 0.5) * 0.02, 0.7f);
    }

    /** Аура вокруг сердечника; t — секунды, boost — размах (1 — покой). Координаты — пиксели модели посоха. */
    static void aura(PoseStack pose, VertexConsumer out, float t, float boost, int rgb) {
        int bright = 0xFF000000 | rgb, soft = 0xFF000000 | mixRgb(rgb, 0x000000, 0.35f);
        float bob = Mth.sin(t * Mth.TWO_PI / 4f) * 0.6f;
        // кольцо из четырёх знаков: оборот за 4 секунды, радиус растёт при ударе и удержании
        float r1 = 6.2f * boost;
        for (int i = 0; i < 4; i++) {
            float a = t * Mth.TWO_PI / 4f + i * Mth.HALF_PI;
            box(pose, out, CX + r1 * Mth.cos(a), CY + bob, CZ + r1 * Mth.sin(a), 0.45f, 0.7f, bright);
        }
        // наклонное кольцо из трёх знаков — навстречу
        float r2 = 4.6f * boost;
        for (int i = 0; i < 3; i++) {
            float a = -t * Mth.TWO_PI / 3f + i * Mth.TWO_PI / 3f;
            float x = r2 * Mth.cos(a), z = r2 * Mth.sin(a);
            box(pose, out, CX + x, CY + 0.5f + z * 0.45f, CZ + z * 0.9f, 0.3f, 0.3f, soft);
        }
        // искры поднимаются от рукояти к навершию и гаснут
        for (int i = 0; i < 3; i++) {
            float p = (t / 1.8f + i / 3f) % 1f;
            float s = 0.32f * Mth.sin(p * Mth.PI) * boost;
            float a = i * 2.1f;
            box(pose, out, CX + 2.2f * Mth.cos(a), 9f + 13f * p, CZ + 2.2f * Mth.sin(a), s, s, bright);
        }
    }

    static int mixRgb(int a, int b, float k) {
        int r = (int) Mth.lerp(k, (a >> 16) & 255, (b >> 16) & 255), g = (int) Mth.lerp(k, (a >> 8) & 255, (b >> 8) & 255),
                bl = (int) Mth.lerp(k, a & 255, b & 255);
        return (r << 16) | (g << 8) | bl;
    }

    /** Светящийся кубик: центр (x, y, z), полуширина hw и полувысота hh — в пикселях модели. */
    static void box(PoseStack pose, VertexConsumer out, float x, float y, float z, float hw, float hh, int argb) {
        if (hw <= 0.01f) return;
        float x0 = (x - hw) / 16f, x1 = (x + hw) / 16f, y0 = (y - hh) / 16f, y1 = (y + hh) / 16f, z0 = (z - hw) / 16f, z1 = (z + hw) / 16f;
        PoseStack.Pose p = pose.last();
        quad(p, out, argb, 0, 1, 0, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        quad(p, out, argb, 0, -1, 0, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
        quad(p, out, argb, 0, 0, -1, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
        quad(p, out, argb, 0, 0, 1, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1);
        quad(p, out, argb, -1, 0, 0, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0);
        quad(p, out, argb, 1, 0, 0, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
    }

    static void quad(PoseStack.Pose p, VertexConsumer out, int argb, float nx, float ny, float nz, float... v) {
        float[][] uv = {{0, 1}, {0, 0}, {1, 0}, {1, 1}};
        for (int i = 0; i < 4; i++) {
            out.addVertex(p, v[i * 3], v[i * 3 + 1], v[i * 3 + 2]).setColor(argb).setUv(uv[i][0], uv[i][1])
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(p, nx, ny, nz);
        }
    }
}
