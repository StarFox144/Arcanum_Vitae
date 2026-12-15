package arcanum.world.honey;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Optional;

/**
 * Медовый лес (п. 4.102): биом обычного мира. Золотая трава и листва (цвета биома), медовые деревья двух видов — с
 * пчелиными гнёздами и янтарными натёками на стволах, — медовые лужи с каймой из сот, медовые колокольчики.
 * В генератор обычного мира биом встраивает {@link arcanum.mixin.OverworldBiomeBuilderMixin}; данные пишет
 * {@code tools/GenHoney.py}.
 */
public final class HoneyForest {
    private HoneyForest() {}

    public static final ResourceKey<Biome> BIOME = ResourceKey.create(Registries.BIOME, ArcanumMod.rl("honey_forest"));

    /** Где в таблице «средних» биомов обычного мира стоит медовый лес: тёплые края, средняя влажность, вариант. */
    public static final int TEMPERATURE = 3, HUMIDITY = 2;

    public static final ResourceKey<ConfiguredFeature<?, ?>> TREE =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("honeywood"));
    public static final ResourceKey<ConfiguredFeature<?, ?>> TREE_BEES =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("honeywood_bees"));
    public static final ResourceKey<ConfiguredFeature<?, ?>> BIG_TREE =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("honeywood_big"));
    public static final ResourceKey<ConfiguredFeature<?, ?>> BIG_TREE_BEES =
            ResourceKey.create(Registries.CONFIGURED_FEATURE, ArcanumMod.rl("honeywood_big_bees"));

    /** Саженец: обычно — круглое дерево, каждое десятое — большое; рядом с цветами — с пчелиным гнездом (как у дуба). */
    public static final TreeGrower GROWER = new TreeGrower(ArcanumMod.ID + ":honeywood", 0.1f, Optional.empty(), Optional.empty(),
            Optional.of(TREE), Optional.of(BIG_TREE), Optional.of(TREE_BEES), Optional.of(BIG_TREE_BEES));

    /**
     * Глубина вызовов VanillaRegistries.createLookup на этом потоке: там строятся только ванильные реестры из кода
     * (проверка при запуске из среды разработки, генераторы данных, фильтр ванильных клиентов), медового леса в них нет —
     * ключ, оставшийся без биома, роняет сборку реестров. В эти минуты таблица биомов — ванильная.
     */
    private static final ThreadLocal<int[]> VANILLA_LOOKUP = ThreadLocal.withInitial(() -> new int[1]);

    public static void vanillaLookup(boolean enter) {
        VANILLA_LOOKUP.get()[0] += enter ? 1 : -1;
    }

    /** Подходит ли место таблицы биомов медовому лесу (для миксина). */
    public static boolean replaces(int temperature, int humidity, long weirdnessMax) {
        return VANILLA_LOOKUP.get()[0] <= 0 && temperature == TEMPERATURE && humidity == HUMIDITY && weirdnessMax >= 0L;
    }

    /** Горючесть как у ванильного дерева, саженец и колокольчик в цветочном горшке. */
    public static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            FireBlock fire = (FireBlock) Blocks.FIRE;
            fire.setFlammable(Reg.HONEYWOOD_LOG.get(), 5, 5);
            fire.setFlammable(Reg.HONEYWOOD_PLANKS.get(), 5, 20);
            fire.setFlammable(Reg.HONEYWOOD_STAIRS.get(), 5, 20);
            fire.setFlammable(Reg.HONEYWOOD_SLAB.get(), 5, 20);
            fire.setFlammable(Reg.HONEY_LEAVES.get(), 30, 60);
            fire.setFlammable(Reg.HONEY_BELL.get(), 60, 100);
            ((FlowerPotBlock) Blocks.FLOWER_POT).addPlant(Reg.HONEYWOOD_SAPLING.getId(), Reg.POTTED_HONEYWOOD_SAPLING);
            ((FlowerPotBlock) Blocks.FLOWER_POT).addPlant(Reg.HONEY_BELL.getId(), Reg.POTTED_HONEY_BELL);
        });
    }
}
