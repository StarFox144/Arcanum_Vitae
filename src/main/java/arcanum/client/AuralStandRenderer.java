package arcanum.client;

import arcanum.staff.AuralStandBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Посох медленно вращается над Ауральной стойкой. */
public class AuralStandRenderer implements BlockEntityRenderer<AuralStandBlockEntity> {
    public AuralStandRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(AuralStandBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // искры вокруг чаши и спираль вдоль посоха (п. 4.53)
        DeviceFx.render(be, partialTick, pose, buffers, light, DeviceFx::aural, DeviceFx::auralTick);
        ItemStack staff = be.staff();
        if (staff.isEmpty() || be.getLevel() == null) return;
        float time = be.getLevel().getGameTime() + partialTick;
        pose.pushPose();
        // 3D-посох (веха «Арт», часть 4) стоит вертикально: без преобразований вида (NONE), нижний конец — над чашей.
        pose.translate(0.5, 1.62 + 0.04 * Math.sin(time * 0.08), 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(time * 1.5f));
        pose.scale(0.7f, 0.7f, 0.7f);
        Minecraft.getInstance().getItemRenderer().renderStatic(staff, ItemDisplayContext.NONE, light, overlay, pose, buffers,
                be.getLevel(), (int) be.getBlockPos().asLong());
        pose.popPose();
    }

    /** Искры и спираль поднимаются над блоком (п. 4.53): рисовать, пока видна и эта область. */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(AuralStandBlockEntity be) {
        var p = be.getBlockPos();
        return new net.minecraft.world.phys.AABB(p.getX() - 1.5, p.getY(), p.getZ() - 1.5, p.getX() + 2.5, p.getY() + 2.5, p.getZ() + 2.5);
    }
}
