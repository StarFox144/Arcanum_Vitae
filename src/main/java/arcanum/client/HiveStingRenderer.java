package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.HiveSting;
import net.minecraft.client.renderer.entity.ArrowRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** Жало Королевы (п. 4.125): форма ванильной стрелы, рисунок свой — тёмное гранёное жало с каплей мёда у основания. */
public class HiveStingRenderer extends ArrowRenderer<HiveSting> {
    private static final ResourceLocation TEXTURE = ArcanumMod.rl("textures/entity/hive_sting.png");

    public HiveStingRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(HiveSting sting) {
        return TEXTURE;
    }
}
