package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.golem.GolemEntity;
import arcanum.golem.GolemMaterial;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

/**
 * Голем (27: «одна модель, смена текстур»; веха «Арт», п. 4.37): своя модель {@code models/entity/golem.json} —
 * бочкообразная грудь с окном ядра, голова с забралом и антенной, наплечники, массивные предплечья, котёл на спине —
 * и по текстуре на материал. Глаз, ядро и лампа антенны светятся ({@link GlowLayer}).
 */
public final class GolemRenderer extends MobRenderer<GolemEntity, GolemRenderer.Model> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(ArcanumMod.rl("golem"), "main");

    public GolemRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new Model(ctx.bakeLayer(LAYER)), 0.45f);
        addLayer(new GlowLayer<>(this, e -> texture(e.material(), true)));
    }

    @Override
    public ResourceLocation getTextureLocation(GolemEntity entity) {
        return texture(entity.material(), false);
    }

    static ResourceLocation texture(GolemMaterial material, boolean glow) {
        return ArcanumMod.rl("textures/entity/golem_" + material.name().toLowerCase(java.util.Locale.ROOT) + (glow ? "_glow" : "") + ".png");
    }

    /** Части head, body, руки и ноги; анимация — шаг, взмах рук при ударе, покачивание антенны. */
    public static final class Model extends HierarchicalModel<GolemEntity> {
        private final ModelPart root;
        private final ModelPart head;
        private final ModelPart rightArm;
        private final ModelPart leftArm;
        private final ModelPart rightLeg;
        private final ModelPart leftLeg;
        private int tint = -1;

        public Model(ModelPart root) {
            this.root = root;
            this.head = root.getChild("head");
            this.rightArm = root.getChild("right_arm");
            this.leftArm = root.getChild("left_arm");
            this.rightLeg = root.getChild("right_leg");
            this.leftLeg = root.getChild("left_leg");
        }

        @Override
        public ModelPart root() {
            return root;
        }

        @Override
        public void prepareMobModel(GolemEntity entity, float limbSwing, float limbSwingAmount, float partialTick) {
            int attack = entity.attackAnimationTick();
            if (attack > 0) {
                float swing = -2.0f + 1.5f * Mth.triangleWave(attack - partialTick, 10.0f);
                rightArm.xRot = swing;
                leftArm.xRot = swing;
            } else {
                rightArm.xRot = (-0.2f + 1.5f * Mth.triangleWave(limbSwing, 13.0f)) * limbSwingAmount;
                leftArm.xRot = (-0.2f - 1.5f * Mth.triangleWave(limbSwing, 13.0f)) * limbSwingAmount;
            }
        }

        @Override
        public void setupAnim(GolemEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
            head.yRot = netHeadYaw * Mth.DEG_TO_RAD;
            head.xRot = headPitch * Mth.DEG_TO_RAD;
            rightLeg.xRot = -1.5f * Mth.triangleWave(limbSwing, 13.0f) * limbSwingAmount;
            leftLeg.xRot = 1.5f * Mth.triangleWave(limbSwing, 13.0f) * limbSwingAmount;
        }

        @Override
        public void renderToBuffer(PoseStack pose, VertexConsumer buffer, int light, int overlay, int color) {
            super.renderToBuffer(pose, buffer, light, overlay, FastColor.ARGB32.multiply(color, tint));
        }
    }
}
