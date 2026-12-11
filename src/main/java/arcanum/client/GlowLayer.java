package arcanum.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.function.Function;

/**
 * Светящиеся части мобов (веха «Арт», п. 4.37): глаза, ядра, руны. Текстура {@code <имя>_glow.png} с той же развёрткой,
 * что и основная, рисуется поверх в полную яркость (как глаза паука), поэтому видна и в темноте.
 */
public class GlowLayer<T extends Entity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    private final Function<T, ResourceLocation> texture;

    public GlowLayer(RenderLayerParent<T, M> parent, Function<T, ResourceLocation> texture) {
        super(parent);
        this.texture = texture;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (entity.isInvisible()) return;
        getParentModel().renderToBuffer(pose, buffers.getBuffer(RenderType.eyes(texture.apply(entity))), 0xF00000,
                OverlayTexture.NO_OVERLAY, -1);
    }
}
