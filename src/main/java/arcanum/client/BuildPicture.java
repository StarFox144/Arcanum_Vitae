package arcanum.client;

import arcanum.machine.MachineKind;
import arcanum.machine.MachinePattern;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Постройка машины объёмной картинкой (п. 4.136): складывается слой за слоем и поворачивается. Для журнала и JEI. */
public final class BuildPicture {
    private BuildPicture() {}

    private static final float LAYER = 0.85f, HOLD = 5f;

    /** size — сколько пикселей занимает блок. */
    public static void draw(GuiGraphics g, MachineKind kind, float cx, float cy, float size) {
        MachinePattern p = MachinePattern.of(kind);
        Minecraft mc = Minecraft.getInstance();
        int h = p.plan.height();
        float t = (Util.getMillis() / 1000f) % (h * LAYER + HOLD), turn = 180 + 42 * Mth.sin(Util.getMillis() / 1000f * 0.55f);
        PoseStack pose = g.pose();
        g.flush();
        pose.pushPose();
        pose.translate(cx, cy, 160);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(24));
        pose.mulPose(Axis.YP.rotationDegrees(turn));
        pose.translate(-1.5f, -h / 2f, -1.5f);
        Lighting.setupFor3DItems();
        for (int y = 0; y < h; y++) {
            float in = Mth.clamp((t - y * LAYER) / 0.45f, 0, 1), up = (1 - in) * (1 - in) * 0.9f;
            if (in <= 0) break;
            for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
                BlockState s = p.look(x, y, z, Direction.NORTH);
                if (s == null) continue;
                pose.pushPose();
                pose.translate(1 - x, y + up, z);
                float k = 0.4f + 0.6f * in;
                pose.translate(0.5f, 0.5f, 0.5f);
                pose.scale(k, k, k);
                pose.translate(-0.5f, -0.5f, -0.5f);
                mc.getBlockRenderer().renderSingleBlock(s, pose, g.bufferSource(), DeviceFx.FULL, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                pose.popPose();
            }
        }
        g.flush();
        pose.popPose();
    }
}
