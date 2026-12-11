package arcanum.world;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Optional;

/** Серебрянник (раздел 17.2): саженец растёт в дерево из configured_feature {@code arcanum:silverwood}. */
public final class Silverwood {
    private Silverwood() {}

    public static final ResourceKey<ConfiguredFeature<?, ?>> TREE =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("silverwood"));
    public static final TreeGrower GROWER = new TreeGrower(ArcanumMod.ID + ":silverwood", Optional.empty(), Optional.of(TREE), Optional.empty());

    /** Горючесть как у ванильного дерева и саженец в цветочном горшке. Вызывается из общей настройки мода. */
    public static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            FireBlock fire = (FireBlock) Blocks.FIRE;
            fire.setFlammable(Reg.SILVERWOOD_LOG.get(), 5, 5);
            fire.setFlammable(Reg.SILVERWOOD_WOOD.get(), 5, 5);
            fire.setFlammable(Reg.STRIPPED_SILVERWOOD_LOG.get(), 5, 5);
            fire.setFlammable(Reg.STRIPPED_SILVERWOOD_WOOD.get(), 5, 5);
            fire.setFlammable(Reg.SILVERWOOD_PLANKS.get(), 5, 20);
            fire.setFlammable(Reg.SILVERWOOD_LEAVES.get(), 30, 60);
            ((FlowerPotBlock) Blocks.FLOWER_POT).addPlant(Reg.SILVERWOOD_SAPLING.getId(), Reg.POTTED_SILVERWOOD_SAPLING);
        });
    }
}
