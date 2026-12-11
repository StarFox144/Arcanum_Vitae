package arcanum.client;

import arcanum.underside.LockPedestalBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Кристалл на пьедестале «Эссенциального замка»: парит и вращается, как на пьедесталах алтаря. */
public class LockPedestalRenderer implements BlockEntityRenderer<LockPedestalBlockEntity> {
    public LockPedestalRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(LockPedestalBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        ItemStack item = be.item();
        if (item.isEmpty() || be.getLevel() == null) return;
        float time = be.getLevel().getGameTime() + partialTick;
        pose.pushPose();
        pose.translate(0.5, 1.15 + Math.sin(time / 10.0) * 0.05, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(time * 3f));
        pose.scale(0.55f, 0.55f, 0.55f);
        Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.FIXED, light, overlay, pose, buffers,
                be.getLevel(), (int) be.getBlockPos().asLong());
        pose.popPose();
    }
}
