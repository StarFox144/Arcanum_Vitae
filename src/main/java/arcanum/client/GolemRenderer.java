package arcanum.client;

import arcanum.golem.GolemCore;
import arcanum.golem.GolemEntity;
import arcanum.golem.GolemMaterial;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.FastColor;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.BlockAndItemGeoLayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Голем (16, п. 4.113): у каждого из семи материалов своё тело ({@code geo/entity/golem_<материал>.geo.json}), а у каждого
 * ядра — свои вещи: топор и косынка дровосека, серп и шляпа жнеца, меч, щит и гребень стража, корзина подборщика, короб
 * носильщика, посох и овчина пастуха, колба и пояс алхимика, метла чистильщика. В модели лежат вещи всех ядер (кости
 * {@code kit_<ядро>…}), видна одна пара. Ядро и глаза светятся цветом ядра, без эфира — тускло; груз — в левой руке.
 */
public final class GolemRenderer extends BossGeoRenderer<GolemEntity> {
    /** Кости вещей в модели: не у каждого ядра есть все. */
    private static final String[] KIT_PARTS = {"", "_hat", "_belt", "_shield", "_fleece"};
    private static final Set<String> KITS = Set.of("kit_collector", "kit_porter", "kit_harvester", "kit_harvester_hat", "kit_guard", "kit_guard_hat",
            "kit_guard_shield", "kit_lumberjack", "kit_lumberjack_hat", "kit_shepherd", "kit_shepherd_fleece", "kit_alchemist", "kit_alchemist_belt",
            "kit_cleaner", "kit_cleaner_belt");

    public GolemRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, "golem_clay", "golem_clay", 1f, 0.45f);
        String[] names = new String[GolemMaterial.values().length];
        for (GolemMaterial m : GolemMaterial.values()) names[m.ordinal()] = model(m);
        textures(names);
        skinBy(e -> e.material().ordinal());
        modelBy(e -> model(e.material()));
        for (GolemCore core : GolemCore.values()) {
            List<String> bones = new ArrayList<>();
            for (String part : KIT_PARTS) if (KITS.contains("kit_" + core.id + part)) bones.add("kit_" + core.id + part);
            hideWhen(e -> e.core() != core, bones.toArray(String[]::new));
        }
        // головной убор ядра — вместо макушки тела (побег, антенна, бубон), короб и корзина — вместо спины (котёл, полумесяц)
        hideWhen(e -> e.core() == GolemCore.HARVESTER || e.core() == GolemCore.LUMBERJACK || e.core() == GolemCore.GUARD, "top");
        hideWhen(e -> e.core() == GolemCore.COLLECTOR || e.core() == GolemCore.PORTER, "pack");
        hideWhen(e -> e.carried().isEmpty(), "cargo");
        glowTint(e -> glow(e.core(), e.isDrained()));
        drowsy(e -> e.isDrained() ? 0.62 : 0);
        addRenderLayer(new Carried(this));
    }

    static String model(GolemMaterial material) {
        return "golem_" + material.name().toLowerCase(Locale.ROOT);
    }

    /** Цвет ядра; без эфира — на треть яркости. */
    static int glow(GolemCore core, boolean drained) {
        int c = switch (core) {
            case COLLECTOR -> 0x5AB4F0;
            case HARVESTER -> 0x9CD040;
            case GUARD -> 0xF05A44;
            case PORTER -> 0xE8B050;
            case LUMBERJACK -> 0xE08A3C;
            case SHEPHERD -> 0xF4E8C0;
            case ALCHEMIST -> 0xC070F0;
            case CLEANER -> 0x60E0C8;
        };
        float k = drained ? 0.3f : 1f;
        return FastColor.ARGB32.color(255, (int) ((c >> 16 & 255) * k), (int) ((c >> 8 & 255) * k), (int) ((c & 255) * k));
    }

    /** Груз на левой ладони (кость held): предмет — плашмя перед собой, блок — кубиком. */
    private static final class Carried extends BlockAndItemGeoLayer<GolemEntity> {
        Carried(GeoRenderer<GolemEntity> renderer) {
            super(renderer);
        }

        @Nullable
        @Override
        protected ItemStack getStackForBone(GeoBone bone, GolemEntity golem) {
            return bone.getName().equals("held") && !golem.carried().isEmpty() && !golem.isDeadOrDying() ? golem.carried() : null;
        }

        @Override
        protected ItemDisplayContext getTransformTypeForStack(GeoBone bone, ItemStack stack, GolemEntity golem) {
            return ItemDisplayContext.FIXED;
        }

        @Override
        protected void renderStackForBone(PoseStack pose, GeoBone bone, ItemStack stack, GolemEntity golem, MultiBufferSource buffers,
                                          float partialTick, int light, int overlay) {
            boolean block = stack.getItem() instanceof BlockItem;
            pose.translate(0, block ? 0.1 : 0.16, 0);
            pose.mulPose(Axis.YP.rotationDegrees(block ? 25f : 180f));
            float s = block ? 0.62f : 0.44f;
            pose.scale(s, s, s);
            super.renderStackForBone(pose, bone, stack, golem, buffers, partialTick, light, overlay);
        }
    }
}
