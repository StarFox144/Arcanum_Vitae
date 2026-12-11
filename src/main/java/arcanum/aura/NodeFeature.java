package arcanum.aura;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Генерация узлов силы (раздел 7.3): узел появляется в 2–5 блоках над поверхностью, в которую указывает
 * placed_feature (heightmap). Частота задаётся в data/arcanum/worldgen/placed_feature/ (rarity_filter),
 * биомы — модификаторами в data/arcanum/neoforge/biome_modifier/: ~1 узел на 60 чанков везде в Верхнем мире
 * и дополнительно ~1 на 90 в лесах и горах (тег arcanum:rich_in_nodes).
 */
public class NodeFeature extends Feature<NoneFeatureConfiguration> {
    public NodeFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        var level = ctx.level();
        var rnd = ctx.random();
        BlockPos pos = ctx.origin().above(2 + rnd.nextInt(4));
        if (!level.getBlockState(pos).isAir() || pos.getY() >= level.getMaxBuildHeight() - 2) return false;
        AuraNode node = AuraNode.create(level.getLevel(), NodeType.random(rnd), NodeType.Brightness.random(rnd), rnd);
        node.moveTo(pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5, 0f, 0f);
        return level.addFreshEntity(node);
    }
}
