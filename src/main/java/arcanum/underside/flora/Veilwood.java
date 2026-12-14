package arcanum.underside.flora;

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

/** Вуальник (п. 4.99): дерево Изнанки с раскидистой светящейся кроной и свисающими вуаль-корнями. */
public final class Veilwood {
    private Veilwood() {}

    public static final ResourceKey<ConfiguredFeature<?, ?>> TREE =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("veilwood"));
    public static final TreeGrower GROWER = new TreeGrower(ArcanumMod.ID + ":veilwood", Optional.empty(), Optional.of(TREE), Optional.empty());

    /** Горючесть как у ванильного дерева и саженец в цветочном горшке. */
    public static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            FireBlock fire = (FireBlock) Blocks.FIRE;
            fire.setFlammable(Reg.VEILWOOD_LOG.get(), 5, 5);
            fire.setFlammable(Reg.VEILWOOD_PLANKS.get(), 5, 20);
            fire.setFlammable(Reg.VEIL_LEAVES.get(), 30, 60);
            fire.setFlammable(Reg.VEIL_ROOTS.get(), 60, 100);
            fire.setFlammable(Reg.GLIMMER_GRASS.get(), 60, 100);
            ((FlowerPotBlock) Blocks.FLOWER_POT).addPlant(Reg.VEILWOOD_SAPLING.getId(), Reg.POTTED_VEILWOOD_SAPLING);
            ((FlowerPotBlock) Blocks.FLOWER_POT).addPlant(Reg.GLOWCAP.getId(), Reg.POTTED_GLOWCAP);
        });
    }
}
