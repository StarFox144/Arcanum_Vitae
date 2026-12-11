package arcanum.client;

import arcanum.ritual.PedestalBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Предмет на пьедестале алтаря: парит над ним и медленно вращается. */
public class PedestalRenderer implements BlockEntityRenderer<PedestalBlockEntity> {
    public PedestalRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(PedestalBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // кольцо, искры, спираль над предметом и руны, слетающиеся к нему (п. 4.53)
        DeviceFx.render(be, partialTick, pose, buffers, light, DeviceFx::pedestal, DeviceFx::pedestalTick);
        ItemStack item = be.item();
        if (item.isEmpty() || be.getLevel() == null) return;
        float time = be.getLevel().getGameTime() + partialTick;
        pose.pushPose();
        pose.translate(0.5, 1.05 + Math.sin(time / 12.0) * 0.05, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(time * 2f));
        pose.scale(0.6f, 0.6f, 0.6f);
        Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.FIXED, light, overlay, pose, buffers,
                be.getLevel(), (int) be.getBlockPos().asLong());
        pose.popPose();
    }

    /** Искры и спираль поднимаются над блоком (п. 4.53): рисовать, пока видна и эта область. */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(PedestalBlockEntity be) {
        var p = be.getBlockPos();
        return new net.minecraft.world.phys.AABB(p.getX() - 1.5, p.getY(), p.getZ() - 1.5, p.getX() + 2.5, p.getY() + 2.5, p.getZ() + 2.5);
    }
}
