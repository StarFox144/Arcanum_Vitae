package arcanum.client;

import arcanum.ArcanumMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Чутьё недр (п. 4.80): руды, до которых дошла волна, видны сквозь камень — рамка цвета руды и мягкая заливка,
 * без проверки глубины; проявляются, пульсируют и гаснут к концу срока. Метки приходят откликом мира
 * ({@code Fx.Kind.ORE}: точка — угол блока, dir.x — срок в тиках, цвет — род руды) и живут только на клиенте.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class OreSight {
    private OreSight() {}

    record Mark(BlockPos pos, int rgb, long born, long until) {}

    private static final List<Mark> MARKS = new ArrayList<>();

    static void add(ClientLevel level, BlockPos pos, int rgb, int ticks) {
        long now = level.getGameTime();
        MARKS.removeIf(m -> m.pos().equals(pos));
        MARKS.add(new Mark(pos.immutable(), rgb, now, now + Math.max(20, ticks)));
        Vec3 c = Vec3.atCenterOf(pos);
        for (int i = 0; i < 3; i++) {
            MagicLight.glow(level, i == 0 ? 0xFFFFFF : rgb, c.x + (level.random.nextDouble() - 0.5) * 0.6, c.y + 0.3, c.z + (level.random.nextDouble() - 0.5) * 0.6,
                    0, 0.02, 0, 0.9f);
        }
    }

    /** Сколько меток сейчас видно (для отладочных снимков). */
    public static int count() {
        return MARKS.size();
    }

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        // после всего мира: метки и так видны сквозь камень, а шейдеры к этому времени отработали и не гасят их цвет (п. 4.148)
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || MARKS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            MARKS.clear();
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = mc.level.getGameTime() + partial;
        MARKS.removeIf(m -> now >= m.until() || m.until() - m.born() > 20 * 120);
        if (MARKS.isEmpty()) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = new PoseStack();
        RenderSystem.getModelViewStack().pushMatrix().mul(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        // мягкая заливка
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder fill = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Mark m : MARKS) {
            float a = alpha(m, now) * 0.16f;
            box(fill, pose, new AABB(m.pos()).deflate(0.04).move(-cam.x, -cam.y, -cam.z), m.rgb(), a);
        }
        BufferUploader.drawWithShader(fill.buildOrThrow());
        // рамка
        RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
        RenderSystem.lineWidth(2.5f);
        BufferBuilder lines = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
        for (Mark m : MARKS) {
            float a = alpha(m, now);
            float r = ((m.rgb() >> 16) & 255) / 255f, g = ((m.rgb() >> 8) & 255) / 255f, b = (m.rgb() & 255) / 255f;
            LevelRenderer.renderLineBox(pose, lines, new AABB(m.pos()).inflate(0.004).move(-cam.x, -cam.y, -cam.z), r, g, b, a);
        }
        BufferUploader.drawWithShader(lines.buildOrThrow());
        RenderSystem.lineWidth(1f);
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    /** Проявляется за 6 тиков, пульсирует, гаснет за последние 30. */
    private static float alpha(Mark m, double now) {
        float in = Mth.clamp((float) (now - m.born()) / 6f, 0f, 1f), out = Mth.clamp((float) (m.until() - now) / 30f, 0f, 1f);
        float pulse = 0.8f + 0.2f * Mth.sin((float) now * 0.25f + m.pos().hashCode() * 0.37f);
        return Math.min(in, out) * pulse;
    }

    static void box(BufferBuilder b, PoseStack pose, AABB a, int rgb, float alpha) {
        int c = ((int) (alpha * 255) << 24) | (rgb & 0xFFFFFF);
        var p = pose.last();
        float x0 = (float) a.minX, y0 = (float) a.minY, z0 = (float) a.minZ, x1 = (float) a.maxX, y1 = (float) a.maxY, z1 = (float) a.maxZ;
        float[][] q = {{x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0}, {x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1},
                {x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1}, {x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0},
                {x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1}, {x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0}};
        for (float[] f : q) {
            for (int i = 0; i < 4; i++) b.addVertex(p, f[i * 3], f[i * 3 + 1], f[i * 3 + 2]).setColor(c);
        }
    }
}
