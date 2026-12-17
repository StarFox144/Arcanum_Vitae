package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.warp.Warp;
import arcanum.world.ores.BlightglassClusterBlock;
import arcanum.world.ores.GlowingOreBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Новые руды и материалы (п. 4.108): добыча, плавка, скверностекло, жилы в биомах. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class OreGameTests {
    private OreGameTests() {}

    private static ItemStack silkPick(ServerLevel level) {
        ItemStack silk = new ItemStack(Items.IRON_PICKAXE);
        silk.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        return silk;
    }

    private static boolean only(List<ItemStack> drops, Item item, int lo, int hi) {
        return drops.size() == 1 && drops.get(0).is(item) && drops.get(0).getCount() >= lo && drops.get(0).getCount() <= hi;
    }

    /** Руды: железная кирка — материал, каменная не добывает, шёлк — сама руда; друзы и блоки хранения. */
    @GameTest(template = "empty")
    public static void newOresDrop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        ItemStack pick = new ItemStack(Items.IRON_PICKAXE), stone = new ItemStack(Items.STONE_PICKAXE), silk = silkPick(level);
        Object[][] ores = {
                {Reg.LUMINITE_ORE.get(), Reg.LUMINITE.get(), 1, 2},
                {Reg.PRISMATITE_ORE.get(), Reg.PRISMATITE.get(), 1, 1},
                {Reg.ASH_IRON_ORE.get(), Reg.RAW_ASH_IRON.get(), 1, 1},
                {Reg.STORM_QUARTZ_ORE.get(), Reg.STORM_QUARTZ.get(), 1, 2},
        };
        for (Object[] o : ores) {
            BlockState s = ((Block) o[0]).defaultBlockState();
            helper.assertTrue(s.is(BlockTags.NEEDS_IRON_TOOL) && pick.isCorrectToolForDrops(s) && !stone.isCorrectToolForDrops(s),
                    o[0] + ": нужна железная кирка");
            for (int i = 0; i < 8; i++) {
                var drops = Block.getDrops(s, level, pos, null, null, pick);
                helper.assertTrue(only(drops, (Item) o[1], (int) o[2], (int) o[3]), o[0] + ": " + drops);
            }
            var whole = Block.getDrops(s, level, pos, null, null, silk);
            helper.assertTrue(only(whole, ((Block) o[0]).asItem(), 1, 1), o[0] + " шёлком: " + whole);
        }
        var shards = Block.getDrops(Reg.BLIGHTGLASS_CLUSTER.get().defaultBlockState(), level, pos, null, null, pick);
        helper.assertTrue(only(shards, Reg.BLIGHTGLASS_SHARD.get(), 2, 4), "друза скверностекла: " + shards);
        var amber = Block.getDrops(Reg.AMBER_CLUSTER.get().defaultBlockState(), level, pos, null, null, pick);
        helper.assertTrue(only(amber, Reg.AMBER.get(), 1, 3), "натёк янтаря: " + amber);
        var drip = Block.getDrops(Reg.AMBER_CLUSTER.get().defaultBlockState(), level, pos, null, null, silk);
        helper.assertTrue(only(drip, Reg.AMBER_CLUSTER_ITEM.get(), 1, 1), "натёк шёлком: " + drip);
        for (Block b : new Block[]{Reg.LUMINITE_BLOCK.get(), Reg.PRISMATITE_BLOCK.get(), Reg.ASH_IRON_BLOCK.get(),
                Reg.STORM_QUARTZ_BLOCK.get(), Reg.BLIGHTGLASS_BLOCK.get()}) {
            var d = Block.getDrops(b.defaultBlockState(), level, pos, null, null, pick);
            helper.assertTrue(only(d, b.asItem(), 1, 1), b + ": " + d);
        }
        helper.assertTrue(Reg.LUMINITE_BLOCK.get().defaultBlockState().getLightEmission() == 15
                && Reg.LUMINITE_ORE.get().defaultBlockState().getLightEmission() == 7, "люминит светится");
        helper.succeed();
    }

    /** Грозовой кварц: в грозу руда отдаёт 1–2 кристалла сверху; искры — только в грозу и (реже) в дождь. */
    @GameTest(template = "empty")
    public static void stormQuartzThunder(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
        BlockState ore = Reg.STORM_QUARTZ_ORE.get().defaultBlockState();
        float rain = level.getRainLevel(1f), thunder = level.getThunderLevel(1f) / Math.max(rain, 1e-3f);
        int clearMax = 0, stormMin = 99, stormMax = 0;
        try {
            level.setRainLevel(0f);
            level.setThunderLevel(0f);
            for (int i = 0; i < 20; i++) clearMax = Math.max(clearMax, total(Block.getDrops(ore, level, pos, null, null, pick)));
            level.setRainLevel(1f);
            level.setThunderLevel(1f);
            helper.assertTrue(level.isThundering(), "гроза включилась");
            for (int i = 0; i < 20; i++) {
                int n = total(Block.getDrops(ore, level, pos, null, null, pick));
                stormMin = Math.min(stormMin, n);
                stormMax = Math.max(stormMax, n);
            }
        } finally {
            level.setRainLevel(rain);
            level.setThunderLevel(thunder);
        }
        helper.assertTrue(clearMax <= 2, "в ясную погоду не больше двух: " + clearMax);
        helper.assertTrue(stormMin >= 2 && stormMax >= 3, "в грозу больше: " + stormMin + "…" + stormMax);
        helper.assertTrue(GlowingOreBlock.sparks(GlowingOreBlock.Mode.STORM, false, false) == 0
                && GlowingOreBlock.sparks(GlowingOreBlock.Mode.STORM, true, false) == 1
                && GlowingOreBlock.sparks(GlowingOreBlock.Mode.STORM, true, true) == 3
                && GlowingOreBlock.sparks(GlowingOreBlock.Mode.ALWAYS, false, false) == 1, "искры по погоде");
        helper.succeed();
    }

    private static int total(List<ItemStack> drops) {
        return drops.stream().mapToInt(ItemStack::getCount).sum();
    }

    /** Пепельное железо плавится в слиток (печь и плавильня); блоки хранения собираются и разбираются. */
    @GameTest(template = "empty")
    public static void ashIronSmeltsAndStorage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var rm = level.getRecipeManager();
        for (Item raw : new Item[]{Reg.RAW_ASH_IRON.get(), Reg.ASH_IRON_ORE_ITEM.get()}) {
            var in = new SingleRecipeInput(new ItemStack(raw));
            var smelt = rm.getRecipeFor(RecipeType.SMELTING, in, level);
            var blast = rm.getRecipeFor(RecipeType.BLASTING, in, level);
            helper.assertTrue(smelt.isPresent() && smelt.get().value().getResultItem(level.registryAccess()).is(Reg.ASH_IRON_INGOT.get()),
                    raw + " — в печи слиток");
            helper.assertTrue(blast.isPresent() && blast.get().value().getResultItem(level.registryAccess()).is(Reg.ASH_IRON_INGOT.get()),
                    raw + " — в плавильне слиток");
        }
        for (String id : new String[]{"luminite_block", "luminite_from_luminite_block", "prismatite_block", "storm_quartz_block",
                "blightglass_block", "amber_block", "amber_from_amber_block", "ash_iron_block", "ash_iron_ingot_from_ash_iron_block"}) {
            helper.assertTrue(rm.byKey(ArcanumMod.rl(id)).isPresent(), "рецепт " + id);
        }
        helper.succeed();
    }

    /** Скверностекло прорастает на поверхности чанка; разбитая без шёлка друза с шансом даёт временное Помутнение. */
    @GameTest(template = "empty")
    public static void blightglassGrowsAndTaints(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var chunk = level.getChunkAt(helper.absolutePos(new BlockPos(2, 1, 2)));
        BlockPos at = arcanum.aura.Breach.growBlightglass(level, chunk);
        helper.assertTrue(at != null && level.getBlockState(at).is(Reg.BLIGHTGLASS_CLUSTER.get()), "друза выросла: " + at);
        level.removeBlock(at, false);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        int before = Warp.of(player).temporary;
        helper.assertTrue(!BlightglassClusterBlock.taint(player, silkPick(level), 0f), "шёлк защищает");
        helper.assertTrue(!BlightglassClusterBlock.taint(player, ItemStack.EMPTY, 0.9f), "повезло");
        helper.assertTrue(BlightglassClusterBlock.taint(player, ItemStack.EMPTY, 0.1f), "не повезло");
        helper.assertTrue(Warp.of(player).temporary == before + 1, "временное Помутнение +1");
        helper.succeed();
    }

    /** Жилы: руды Изнанки — в своих краях, грозовой кварц — в горах, но не на равнинах. */
    @GameTest(template = "empty")
    public static void oreVeinsInBiomes(GameTestHelper helper) {
        var access = helper.getLevel().registryAccess();
        var biomes = access.registryOrThrow(Registries.BIOME);
        String[][] where = {{"underside", "ore_luminite"}, {"underside_veil_forest", "ore_luminite"}, {"underside_jelly_mire", "ore_luminite"},
                {"underside_crystal_spires", "ore_prismatite"}, {"underside_ash_waste", "ore_ash_iron"}};
        for (String[] w : where) {
            Biome b = biomes.get(ArcanumMod.rl(w[0]));
            helper.assertTrue(b != null && has(b, w[1]), w[0] + " — " + w[1]);
        }
        helper.assertTrue(!has(biomes.get(ArcanumMod.rl("underside_ash_waste")), "ore_luminite"), "в пустоши люминита нет");
        helper.assertTrue(has(biomes.getOrThrow(Biomes.JAGGED_PEAKS), "ore_storm_quartz")
                && has(biomes.getOrThrow(Biomes.MEADOW), "ore_storm_quartz"), "грозовой кварц — в горах");
        helper.assertTrue(!has(biomes.getOrThrow(Biomes.PLAINS), "ore_storm_quartz"), "на равнинах кварца нет");
        helper.succeed();
    }

    /** Блок люминита в мире светит: свет доходит до соседних блоков (не только эмиссия текстуры). */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void luminiteLightsUp(GameTestHelper helper) {
        BlockPos block = new BlockPos(1, 2, 1);
        helper.setBlock(block, Reg.LUMINITE_BLOCK.get());
        ServerLevel level = helper.getLevel();
        helper.succeedWhen(() -> {
            int nearBlock = level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, helper.absolutePos(block.above()));
            int side = level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, helper.absolutePos(block.east(2)));
            helper.assertTrue(nearBlock >= 14, "над блоком люминита свет " + nearBlock);
            helper.assertTrue(side >= 13, "в двух блоках от люминита свет " + side);
        });
    }

    private static boolean has(Biome biome, String placed) {
        ResourceKey<PlacedFeature> key = ResourceKey.create(Registries.PLACED_FEATURE, ArcanumMod.rl(placed));
        return biome.getGenerationSettings().features().stream().anyMatch(set -> set.stream().anyMatch(h -> h.is(key)));
    }
}
