package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.AuraTicker;
import arcanum.aura.ChunkAura;
import arcanum.aura.NodeType;
import arcanum.aura.logic.AuraMath;
import arcanum.core.Config;
import arcanum.content.EssenceCrystalItem;
import arcanum.research.Scanning;
import arcanum.runic.RunicCrafting;
import arcanum.runic.RunicWorkbenchBlockEntity;
import arcanum.staff.AuralStandBlockEntity;
import arcanum.staff.Casting;
import arcanum.staff.SparkProjectile;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import arcanum.content.CrucibleBlock;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Reg;
import arcanum.underside.logic.LabyrinthLayout.Room;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchManager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import arcanum.world.SharditeBlock;
import arcanum.world.logic.SharditeMath;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Игровые тесты (раздел 26 плана). Запуск: gradlew runGameTestServer.
 * В обычной игре не выполняются: NeoForge включает их только для dev-запусков.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class ArcanumGameTests {
    private ArcanumGameTests() {}

    private static final BlockPos HEAT = new BlockPos(2, 1, 2);
    private static final BlockPos CRUCIBLE = new BlockPos(2, 2, 2);

    private static ResourceLocation e(String name) {
        return ArcanumMod.rl(name);
    }

    @GameTest(template = "empty")
    public static void dataIsLoaded(GameTestHelper helper) {
        var level = helper.getLevel();
        helper.assertTrue(Essences.registry(level.registryAccess()).orElseThrow().size() == 42, "должно быть 42 эссенции");
        helper.assertTrue(Essences.tree(level.registryAccess()).validate().isEmpty(), "дерево эссенций некорректно");
        helper.assertTrue(ResearchManager.serverEntries().size() >= 15, "записи журнала не загружены");

        // Ручное назначение из плана: железный слиток = Металл ×4, Земля ×1, Порядок ×1.
        EssenceList ingot = Compositions.get(level, Items.IRON_INGOT);
        helper.assertTrue(ingot.get(e("metallum")) == 4 && ingot.get(e("terra")) == 1 && ingot.get(e("ordo")) == 1, "состав слитка: " + ingot);
        // Авторасчёт по рецепту: блок железа = floor(0.75 × 9 × слиток).
        EssenceList block = Compositions.get(level, Items.IRON_BLOCK);
        helper.assertTrue(block.get(e("metallum")) == 27, "состав блока железа: " + block);
        // Тег-назначение: доски любого дерева.
        helper.assertTrue(Compositions.get(level, Items.CHERRY_PLANKS).get(e("herba")) == 1, "доски по тегу");
        // Крафт не должен создавать эссенции: 9 слитков из блока «стоят» не больше блока.
        helper.assertTrue(Compositions.get(level, Items.IRON_PICKAXE).total() <= 3 * ingot.total() + 2, "кирка дороже ингредиентов");
        helper.assertTrue(Compositions.INSTANCE.items(level.getServer()).size() > 400, "мало рассчитанных составов");
        helper.succeed();
    }

    /** PLAN v1.1, п. 3.2–3.3: кузнечные рецепты попадают в авторасчёт, тег-бонусы добавляют смысловые эссенции. */
    @GameTest(template = "empty")
    public static void smithingAndTagBonuses(GameTestHelper helper) {
        var level = helper.getLevel();
        EssenceList netherSword = Compositions.get(level, Items.NETHERITE_SWORD);
        EssenceList diamondSword = Compositions.get(level, Items.DIAMOND_SWORD);
        helper.assertTrue(netherSword.total() > 0, "незеритовый меч без состава");
        helper.assertTrue(netherSword.get(e("telum")) >= 2, "незеритовый меч без Оружия: " + netherSword);
        helper.assertTrue(diamondSword.get(e("telum")) >= 2, "алмазный меч без Оружия: " + diamondSword);
        helper.assertTrue(Compositions.get(level, Items.NETHERITE_CHESTPLATE).get(e("tutela")) >= 3, "нагрудник без Защиты");
        helper.assertTrue(Compositions.get(level, Items.IRON_PICKAXE).get(e("faber")) >= 2, "кирка без Ремесла");
        // Ручной состав бонусом не меняется.
        EssenceList ingot = Compositions.get(level, Items.IRON_INGOT);
        helper.assertTrue(ingot.get(e("telum")) == 0 && ingot.get(e("faber")) == 0, "бонус задел ручной состав: " + ingot);
        helper.succeed();
    }

    private static CrucibleBlockEntity placeCrucible(GameTestHelper helper, boolean heated) {
        helper.setBlock(HEAT, heated ? Blocks.MAGMA_BLOCK : Blocks.STONE);
        helper.setBlock(CRUCIBLE, Reg.CRUCIBLE.get());
        CrucibleBlockEntity be = (CrucibleBlockEntity) helper.getBlockEntity(CRUCIBLE);
        be.init(CrucibleBlockEntity.MAX_WATER, null);
        return be;
    }

    /** Брошенный в кипящий тигель предмет растворяется и отдаёт свои эссенции. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void crucibleDissolvesItems(GameTestHelper helper) {
        CrucibleBlockEntity be = placeCrucible(helper, true);
        helper.spawnItem(Items.IRON_INGOT, 2.5f, 2.6f, 2.5f);
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getBlockState(CRUCIBLE).getValue(CrucibleBlock.BOILING), "тигель ещё не кипит");
            helper.assertTrue(be.solution().getOrDefault(e("metallum"), 0) == 4, "слиток не растворился: " + be.solution());
            helper.assertTrue(be.water() == CrucibleBlockEntity.MAX_WATER - CrucibleBlockEntity.WATER_PER_ITEM, "вода не потрачена");
        });
    }

    /** Холодный тигель ничего не растворяет. */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void coldCrucibleDoesNothing(GameTestHelper helper) {
        CrucibleBlockEntity be = placeCrucible(helper, false);
        helper.spawnItem(Items.IRON_INGOT, 2.5f, 2.6f, 2.5f);
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(be.solution().isEmpty(), "холодный тигель растворил предмет");
            helper.assertItemEntityPresent(Items.IRON_INGOT, CRUCIBLE, 1.5);
            helper.succeed();
        });
    }

    /** Переполнение: всё сверх 500 единиц становится Скверной чанка, единица за единицу. */
    @GameTest(template = "empty")
    public static void overflowBecomesCorruption(GameTestHelper helper) {
        CrucibleBlockEntity be = placeCrucible(helper, false);
        BlockPos abs = helper.absolutePos(CRUCIBLE);
        float before = ChunkAura.get(helper.getLevel(), abs).corruption();
        be.addEssences(new EssenceList(Map.of(e("ignis"), 400, e("aqua"), 180)));
        helper.assertTrue(be.total() == 500, "раствор должен быть срезан до 500, а не " + be.total());
        float added = ChunkAura.get(helper.getLevel(), abs).corruption() - before;
        helper.assertTrue(Math.abs(added - 80f) < 0.01f, "Скверны добавилось " + added + ", ожидалось 80");

        // Слив: половина оставшегося раствора тоже уходит в Скверну.
        be.dump(null);
        float afterDump = ChunkAura.get(helper.getLevel(), abs).corruption() - before;
        helper.assertTrue(be.total() == 0 && Math.abs(afterDump - 330f) < 0.01f, "после слива Скверны " + afterDump);
        ChunkAura.set(helper.getLevel(), abs, ChunkAura.get(helper.getLevel(), abs).withCorruption(before));
        helper.succeed();
    }

    /** Рецепт тигля срабатывает только у игрока, изучившего запись, и забирает эссенции из раствора. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void crucibleRecipeNeedsResearch(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        CrucibleBlockEntity be = placeCrucible(helper, true);
        be.init(CrucibleBlockEntity.MAX_WATER, player.getUUID());
        be.addEssences(new EssenceList(Map.of(e("vita"), 10, e("herba"), 10)));
        helper.spawnItem(Items.BONE_MEAL, 2.5f, 2.6f, 2.5f);

        // Пока запись не изучена, катализатор растворяется как обычный предмет (Смерть + Жизнь).
        helper.runAfterDelay(250, () -> {
            helper.assertTrue(be.solution().getOrDefault(e("mors"), 0) == 1, "без исследования мука должна раствориться: " + be.solution());
            PlayerKnowledge.of(player).doneEntries.add(e("alchemy/fertilizer"));
            helper.spawnItem(Items.BONE_MEAL, 2.5f, 2.6f, 2.5f);
        });
        helper.succeedWhen(() -> {
            helper.assertItemEntityPresent(Reg.FERTILIZER.get(), CRUCIBLE.above(), 2.0);
            helper.assertTrue(be.solution().getOrDefault(e("vita"), 0) == 5, "Жизнь: " + be.solution());
            helper.assertTrue(be.solution().getOrDefault(e("herba"), 0) == 6, "Растение: " + be.solution());
        });
    }

    // ---------- Аура и узлы (веха 0.3) ----------

    /** Чанк получает базу по биому и шуму при первом обращении; эфир нового чанка — полный. */
    @GameTest(template = "empty")
    public static void auraInitializedFromBiome(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkAura aura = ChunkAura.get(level, helper.absolutePos(BlockPos.ZERO));
        double mult = Config.AURA_BASE_MULTIPLIER.get();
        helper.assertTrue(aura.version() == ChunkAura.VERSION, "аура не инициализирована");
        helper.assertTrue(aura.base() >= 50 * mult - 0.01 && aura.base() <= 500 * mult + 0.01, "база вне 50…500: " + aura.base());
        helper.assertTrue(aura.ether() > 0 && aura.ether() <= 2 * aura.capacity(), "эфир: " + aura);
        helper.assertTrue(AuraTicker.tracked(level) > 0, "тикер не видит загруженных чанков");
        helper.succeed();
    }

    /** Один шаг тикера: регенерация + обмен по ребрам. Обмен не создаёт эфир: сумма трёх чанков меняется только на регенерацию. */
    @GameTest(template = "empty")
    public static void auraTickerExchangesAlongEdges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos cp = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        LevelChunk a = level.getChunk(cp.x, cp.z);
        LevelChunk east = level.getChunk(cp.x + 1, cp.z);
        LevelChunk south = level.getChunk(cp.x, cp.z + 1);
        long now = level.getGameTime();

        ChunkAura auraA = ChunkAura.get(level, a);
        ChunkAura.set(a, new ChunkAura(0f, auraA.base(), 0f, 0f, now - AuraMath.CYCLE_TICKS, ChunkAura.VERSION));
        ChunkAura auraE = ChunkAura.get(level, east);
        ChunkAura.set(east, auraE.withEther(2 * auraE.capacity()));
        float southBefore = ChunkAura.get(level, south).ether();
        float eastBefore = ChunkAura.get(level, east).ether();

        AuraTicker.update(level, a, now);

        // Бонус узла в чанке A обнулён выше, поэтому эффективная база равна естественной.
        float regenOnly = (float) AuraMath.regen(0, auraA.base(), 0, Config.AURA_REGEN_MULTIPLIER.get(), 1);
        float etherA = ChunkAura.get(level, a).ether();
        float etherE = ChunkAura.get(level, east).ether();
        float etherS = ChunkAura.get(level, south).ether();
        helper.assertTrue(etherE < eastBefore, "восточный сосед должен отдать эфир");
        helper.assertTrue(etherA > regenOnly, "чанк должен получить эфир от соседей: " + etherA + " ≤ " + regenOnly);
        float drift = (etherA + etherE + etherS) - (regenOnly + eastBefore + southBefore);
        helper.assertTrue(Math.abs(drift) < 0.01f, "обмен изменил сумму эфира на " + drift);
        helper.assertTrue(ChunkAura.get(level, a).lastTick() == now, "время обработки не записано");
        helper.succeed();
    }

    /**
     * Генерация узлов: модификатор биомов NeoForge добавил placed_feature в биом Верхнего мира,
     * а сама фича ставит узел над поверхностью.
     */
    @GameTest(template = "empty")
    public static void nodeWorldgenIsWired(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, e("aura_node")));
        var biome = level.getBiome(origin);
        boolean inBiome = biome.value().getGenerationSettings().features().stream().anyMatch(set -> set.contains(placed));
        helper.assertTrue(inBiome, "узлов нет в генерации биома " + biome.unwrapKey().map(k -> k.location().toString()).orElse("?"));

        var configured = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, e("aura_node")));
        // Фича ставит узел в 2–5 блоках над точкой и только в воздух: расчищаем столб, чтобы соседние тесты не мешали.
        for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(origin.above(dy), Blocks.AIR.defaultBlockState());
        var box = new net.minecraft.world.phys.AABB(origin).inflate(1, 8, 1);
        int before = level.getEntitiesOfClass(AuraNode.class, box).size();
        boolean placedOk = configured.value().place(level, level.getChunkSource().getGenerator(), level.getRandom(), origin);
        helper.assertTrue(placedOk, "фича узла не сработала");
        helper.assertTrue(level.getEntitiesOfClass(AuraNode.class, box).size() == before + 1, "узел не появился");
        helper.succeed();
    }

    // ---------- Тир 1: посохи, стойка, верстак, печати (веха 0.4) ----------

    private static ItemStack staff(StaffParts.Shaft shaft, StaffParts.Cap cap, String core, float ether, StaffParts.Sigil... sigils) {
        ItemStack stack = StaffItem.assemble(shaft, cap, core, ether);
        StaffData d = StaffItem.data(stack);
        for (StaffParts.Sigil s : sigils) d = d.withSigil(s);
        StaffItem.setData(stack, d);
        return stack;
    }

    /**
     * Гнёзда печатей (п. 4.61): у нового посоха 3 гнезда; латунное гнездо доводит до 5, звёздное — до 7, эфирное — до 10;
     * гнездо слабее нужного не тратится; у посоха из старого сохранения (без поля slots) — 4 гнезда, как было.
     */
    @GameTest(template = "empty")
    public static void sigilSocketsUpgradeToTen(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 0f);
        helper.assertTrue(StaffItem.data(staff).slotCount() == StaffData.BASE_SLOTS, "у нового посоха — 3 гнезда");
        ItemStack brass = new ItemStack(Reg.BRASS_SOCKET.get(), 4), star = new ItemStack(Reg.STAR_SOCKET.get(), 4),
                ether = new ItemStack(Reg.ETHER_SOCKET.get(), 4);
        for (int i = 0; i < 2; i++) helper.assertTrue(StaffItem.applySocket(player, staff, brass) == StaffItem.SocketResult.ADDED, "латунное");
        helper.assertTrue(StaffItem.applySocket(player, staff, brass) == StaffItem.SocketResult.WEAK, "латунное — не выше 5");
        helper.assertTrue(brass.getCount() == 2, "слабое гнездо не тратится: " + brass.getCount());
        for (int i = 0; i < 2; i++) helper.assertTrue(StaffItem.applySocket(player, staff, star) == StaffItem.SocketResult.ADDED, "звёздное");
        helper.assertTrue(StaffItem.applySocket(player, staff, star) == StaffItem.SocketResult.WEAK, "звёздное — не выше 7");
        for (int i = 0; i < 3; i++) helper.assertTrue(StaffItem.applySocket(player, staff, ether) == StaffItem.SocketResult.ADDED, "эфирное");
        helper.assertTrue(StaffItem.applySocket(player, staff, ether) == StaffItem.SocketResult.FULL, "больше 10 гнёзд нельзя");
        helper.assertTrue(StaffItem.data(staff).slotCount() == StaffData.MAX_SLOTS, "гнёзд: " + StaffItem.data(staff).slotCount());
        StaffData full = StaffItem.data(staff);
        for (StaffParts.Sigil s : StaffParts.Sigil.values()) if (full.sigils().size() < full.slotCount()) full = full.withSigil(s);
        helper.assertTrue(full.sigils().size() == 10, "в посох с 10 гнёздами встаёт 10 печатей: " + full.sigils().size());
        var legacy = com.google.gson.JsonParser.parseString("{\"shaft\":\"oak\",\"cap\":\"copper\",\"core\":\"arcanum:ignis\"}");
        StaffData old = StaffData.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, legacy).getOrThrow();
        helper.assertTrue(old.slotCount() == StaffData.LEGACY_SLOTS, "старый посох сохраняет 4 гнезда: " + old.slotCount());
        helper.succeed();
    }

    /**
     * Аксессуары (п. 4.63): гнёзда принимают только свой вид (голова — Монокль и Корона, шея — амулеты, кольца — кольцо),
     * надетое действует как в слоте шлема или в инвентаре, Shift+клик из рюкзака надевает в свободное гнездо, а шлем
     * при этом остаётся свободным для брони.
     */
    @GameTest(template = "empty")
    public static void accessoriesWorkWhenWorn(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().clearContent();
        var acc = arcanum.accessory.Accessories.of(player);
        ItemStack monocle = new ItemStack(Reg.MONOCLE.get()), amulet = new ItemStack(Reg.SILENT_AMULET.get()), ring = new ItemStack(Reg.STEP_RING.get());
        helper.assertTrue(acc.isItemValid(0, monocle) && !acc.isItemValid(1, monocle) && !acc.isItemValid(2, monocle), "Монокль — только на голову");
        helper.assertTrue(acc.isItemValid(1, amulet) && !acc.isItemValid(0, amulet), "амулет — только на шею");
        helper.assertTrue(acc.isItemValid(2, ring) && acc.isItemValid(3, ring) && !acc.isItemValid(1, ring), "кольцо — в оба кольцевых гнезда");
        helper.assertTrue(!acc.isItemValid(0, new ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET)), "броня — не аксессуар");
        helper.assertTrue(!arcanum.research.Scanning.hasMonocle(player) && !arcanum.warp.Warp.hasAmulet(player), "без аксессуаров — ничего");
        // Shift+клик из рюкзака: Монокль надевается в гнездо головы, а не в слот шлема
        player.getInventory().setItem(9, monocle.copy());
        var menu = new arcanum.accessory.AccessoryMenu(0, player.getInventory());
        menu.quickMoveStack(player, arcanum.accessory.AccessoryMenu.MAIN);
        helper.assertTrue(acc.getStackInSlot(0).is(Reg.MONOCLE.get()), "Shift+клик надел Монокль: " + acc.getStackInSlot(0));
        helper.assertTrue(player.getInventory().getItem(9).isEmpty() && player.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "шлем свободен");
        helper.assertTrue(arcanum.research.Scanning.hasMonocle(player), "надетый Монокль работает");
        acc.setStackInSlot(1, amulet.copy());
        acc.setStackInSlot(2, ring.copy());
        helper.assertTrue(arcanum.warp.Warp.hasAmulet(player), "амулет на шее режет Помутнение");
        helper.assertTrue(arcanum.gear.Utilities.carries(player, Reg.STEP_RING.get()), "кольцо надето — действует");
        helper.assertTrue(player.getInventory().isEmpty(), "всё надето, инвентарь пуст");
        // снять: Shift+клик из гнезда — в рюкзак
        menu.quickMoveStack(player, arcanum.accessory.AccessoryMenu.ACC + 1);
        helper.assertTrue(acc.getStackInSlot(1).isEmpty() && player.getInventory().contains(s -> s.is(Reg.SILENT_AMULET.get())), "амулет снят в рюкзак");
        helper.succeed();
    }

    /** Стойка заряжает посох из ауры чанка: посох получает эфир, чанк его теряет. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void auralStandChargesStaff(GameTestHelper helper) {
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.AURAL_STAND.get());
        AuralStandBlockEntity stand = (AuralStandBlockEntity) helper.getBlockEntity(rel);
        stand.setStaff(staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 0f));
        helper.succeedWhen(() -> {
            float ether = StaffItem.data(stand.staff()).ether();
            helper.assertTrue(ether >= 6f, "посох зарядился только до " + ether);
        });
    }

    /** Сборка посоха и JSON-рецепт с эфиром и кристаллами на руническом верстаке. */
    @GameTest(template = "empty")
    public static void runicWorkbenchCrafts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(1, 1, 1), Reg.RUNIC_WORKBENCH.get());
        RunicWorkbenchBlockEntity bench = (RunicWorkbenchBlockEntity) helper.getBlockEntity(new BlockPos(1, 1, 1));
        var inv = bench.items();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge k = PlayerKnowledge.of(player);

        // Сборка: навершие, сердечник, древко в среднем столбце. Без изученной записи рецепта «не видно».
        inv.setStackInSlot(1, new ItemStack(Reg.COPPER_CAP.get()));
        inv.setStackInSlot(4, EssenceCrystalItem.of(e("ventus")));
        inv.setStackInSlot(7, new ItemStack(Reg.OAK_SHAFT.get()));
        helper.assertTrue(RunicCrafting.find(level, player, inv).status() == RunicCrafting.Status.NONE, "сборка видна без записи");
        k.doneEntries.add(RunicCrafting.STAFF_RESEARCH);
        RunicCrafting.Match assembly = RunicCrafting.find(level, player, inv);
        helper.assertTrue(assembly.canCraft() && assembly.result().is(Reg.STAFF.get()), "посох не собирается");
        helper.assertTrue("arcanum:ventus".equals(StaffItem.data(assembly.result()).core()), "сердечник не перенесён");
        RunicCrafting.consume(inv, assembly, player);
        for (int i = 0; i < 9; i++) helper.assertTrue(inv.getStackInSlot(i).isEmpty(), "сетка не очищена");

        // Печать Искры: 15 эфира и 2 кристалла Пламени.
        k.doneEntries.add(e("artifacts/sigils"));
        ItemStack flint = new ItemStack(Items.FLINT);
        inv.setStackInSlot(1, flint.copy());
        inv.setStackInSlot(3, flint.copy());
        inv.setStackInSlot(4, new ItemStack(Items.PAPER));
        inv.setStackInSlot(5, flint.copy());
        inv.setStackInSlot(7, flint.copy());
        ItemStack crystals = EssenceCrystalItem.of(e("ignis"));
        crystals.setCount(3);
        inv.setStackInSlot(RunicCrafting.CRYSTALS, crystals);
        inv.setStackInSlot(RunicCrafting.STAFF, staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 10f));
        helper.assertTrue(RunicCrafting.find(level, player, inv).status() == RunicCrafting.Status.NO_ETHER, "10 эфира не должно хватить");
        inv.setStackInSlot(RunicCrafting.STAFF, staff(StaffParts.Shaft.OAK, StaffParts.Cap.GOLD, "arcanum:ignis", 20f));
        RunicCrafting.Match spark = RunicCrafting.find(level, player, inv);
        helper.assertTrue(spark.canCraft() && spark.result().is(Reg.SIGIL_SPARK.get()), "печать не крафтится: " + spark.status());
        helper.assertTrue(Math.abs(spark.ether() - 13.5f) < 1e-3f, "золотое навершие: 15 × 0.9 = 13.5, а не " + spark.ether());
        RunicCrafting.consume(inv, spark, player);
        helper.assertTrue(Math.abs(StaffItem.data(inv.getStackInSlot(RunicCrafting.STAFF)).ether() - 6.5f) < 1e-3f, "эфир не списан");
        helper.assertTrue(inv.getStackInSlot(RunicCrafting.CRYSTALS).getCount() == 1, "кристаллы не списаны");
        helper.succeed();
    }

    /** Искра тратит эфир (со скидкой сердечника) и выпускает снаряд; без эфира не срабатывает. */
    @GameTest(template = "empty")
    public static void sparkCostsEther(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack staff = staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 10f, StaffParts.Sigil.SPARK);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, staff);
        helper.assertTrue(Casting.cast(player, staff), "Искра не сработала");
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 8.5f) < 1e-3f, "сердечник Пламени: 2 × 0.75 = 1.5, эфир " + StaffItem.data(staff).ether());
        var box = player.getBoundingBox().inflate(4);
        helper.assertTrue(!helper.getLevel().getEntitiesOfClass(SparkProjectile.class, box).isEmpty(), "снаряда нет");
        StaffItem.setData(staff, StaffItem.data(staff).withEther(1f));
        helper.assertTrue(!Casting.cast(player, staff), "печать сработала без эфира");
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 1f) < 1e-3f, "при неудаче эфир списан");
        helper.succeed();
    }

    /** Разлом добывает камень под прицелом, но не обсидиан. */
    @GameTest(template = "empty")
    public static void riftMinesWhatIronCan(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos target = helper.absolutePos(new BlockPos(2, 2, 4));
        BlockPos stand = helper.absolutePos(new BlockPos(2, 1, 1));
        player.moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(target));
        ItemStack staff = staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:terra", 10f, StaffParts.Sigil.RIFT);

        helper.getLevel().setBlockAndUpdate(target, Blocks.OBSIDIAN.defaultBlockState());
        helper.assertTrue(!Casting.cast(player, staff), "Разлом добыл обсидиан");
        helper.getLevel().setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
        helper.assertTrue(Casting.cast(player, staff), "Разлом не добыл камень");
        helper.assertTrue(helper.getLevel().getBlockState(target).isAir(), "камень остался на месте");
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 9.25f) < 1e-3f, "сердечник Земли: 1 × 0.75, эфир " + StaffItem.data(staff).ether());
        helper.succeed();
    }

    /** Посох вытягивает понятную эссенцию из узла в запас разума; гейт тира 1 видит ёмкость посоха. */
    @GameTest(template = "empty")
    public static void staffDrainsNodeAndGateSeesCapacity(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 3, 4));
        AuraNode node = AuraNode.create(level, NodeType.ORDINARY, NodeType.Brightness.NORMAL, level.getRandom());
        node.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(node);

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
        BlockPos stand = helper.absolutePos(new BlockPos(2, 1, 1));
        player.moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, node.position().add(0, 0.3, 0));
        helper.assertTrue(Casting.targetNode(player) == node, "узел не найден под прицелом");

        PlayerKnowledge k = PlayerKnowledge.of(player);
        k.knownEssences.addAll(node.stock().map().keySet());
        int before = node.stock().total();
        helper.assertTrue(Casting.drainNode(player, node), "вытягивание не сработало");
        helper.assertTrue(node.stock().total() == before - 1, "узел не потерял эссенцию");
        helper.assertTrue(k.essencePool.values().stream().mapToInt(Integer::intValue).sum() >= 1, "запас разума не пополнился");

        var gate = new arcanum.research.ResearchEntry.Requirement("staff_capacity", "", "", 50, false);
        helper.assertTrue(!arcanum.research.ResearchLogic.met(gate, k, player), "гейт выполнен без посоха");
        player.getInventory().add(staff(StaffParts.Shaft.BONE, StaffParts.Cap.COPPER, "arcanum:ordo", 0f));
        helper.assertTrue(arcanum.research.ResearchLogic.met(gate, k, player), "костяной посох (50) не проходит гейт");
        helper.succeed();
    }

    // ---------- Скверна и очищение (веха 0.6) ----------

    /** Порченая трава выделяет Скверну (с потолком в секунду), а при стадии «Порча» заражает соседнюю траву. */
    @GameTest(template = "empty")
    public static void corruptedBlocksGenerateAndSpread(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            level.setBlockAndUpdate(center.offset(dx, 0, dz), Blocks.GRASS_BLOCK.defaultBlockState());
        }
        level.setBlockAndUpdate(center, Reg.CORRUPTED_GRASS.get().defaultBlockState());

        ChunkAura aura = ChunkAura.get(level, center);
        ChunkAura.set(level, center, aura.withCorruption(0f));
        BlockState corrupted = level.getBlockState(center);
        corrupted.randomTick(level, center, level.getRandom());
        float once = ChunkAura.get(level, center).corruption();
        helper.assertTrue(once > 0f, "порченый блок не выделил Скверну");
        corrupted.randomTick(level, center, level.getRandom());
        helper.assertTrue(ChunkAura.get(level, center).corruption() <= 0.5f * Config.CORRUPTION_MULTIPLIER.get() + 1e-4,
                "потолок 0.5 в секунду не сработал: " + ChunkAura.get(level, center).corruption());

        // Стадия «Порча»: детерминированный генератор, 600 срабатываний — сосед заразится почти наверняка.
        ChunkAura.set(level, center, ChunkAura.get(level, center).withCorruption(0.8f * aura.capacity()));
        var rng = net.minecraft.util.RandomSource.create(42);
        for (int i = 0; i < 600; i++) corrupted.randomTick(level, center, rng);
        int infected = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if ((dx != 0 || dz != 0) && level.getBlockState(center.offset(dx, 0, dz)).is(Reg.CORRUPTED_GRASS.get())) infected++;
        }
        helper.assertTrue(infected > 0, "порча не распространилась на соседнюю траву");
        helper.succeed();
    }

    /** Соль возвращает порченые блоки (ось бревна сохраняется), Цветок Чистоты убирает Скверну чанка. */
    @GameTest(template = "empty")
    public static void saltAndFlowerPurify(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos log = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(log, Blocks.BIRCH_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
                net.minecraft.core.Direction.Axis.X));
        helper.assertTrue(arcanum.aura.Corruption.corrupt(level, log), "бревно не испортилось");
        helper.assertTrue(level.getBlockState(log).is(Reg.CORRUPTED_LOG.get()), "нет порченого бревна");
        helper.assertTrue(arcanum.aura.Corruption.cleanse(level, log), "соль не сработала");
        BlockState restored = level.getBlockState(log);
        helper.assertTrue(restored.is(Blocks.OAK_LOG)
                && restored.getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS) == net.minecraft.core.Direction.Axis.X,
                "ось бревна потерялась: " + restored);

        BlockPos ground = helper.absolutePos(new BlockPos(3, 1, 3));
        level.setBlockAndUpdate(ground, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(ground.above(), Reg.PURITY_FLOWER.get().defaultBlockState());
        ChunkAura.set(level, ground, ChunkAura.get(level, ground).withCorruption(10f));
        level.getBlockState(ground.above()).randomTick(level, ground.above(), level.getRandom());
        float left = ChunkAura.get(level, ground).corruption();
        float expected = 10f - (float) arcanum.aura.logic.CorruptionMath.flowerPerRandomTick();
        helper.assertTrue(Math.abs(left - expected) < 1e-3f, "цветок убрал не столько: " + left);
        helper.succeed();
    }

    /** Тикер: Скверна из чанка с r &gt; 0.3 уходит в соседний чистый чанк, сумма сохраняется. */
    @GameTest(template = "empty")
    public static void corruptionSpreadsBetweenChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos cp = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        LevelChunk a = level.getChunk(cp.x, cp.z);
        LevelChunk east = level.getChunk(cp.x + 1, cp.z);
        LevelChunk south = level.getChunk(cp.x, cp.z + 1);
        long now = level.getGameTime();
        ChunkAura auraA = ChunkAura.get(level, a);
        float heavy = 0.8f * auraA.capacity();
        ChunkAura.set(a, new ChunkAura(auraA.capacity(), auraA.base(), heavy, auraA.boost(), now - AuraMath.CYCLE_TICKS, ChunkAura.VERSION));
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(0f));
        ChunkAura.set(south, ChunkAura.get(level, south).withCorruption(0f));

        AuraTicker.update(level, a, now);

        float ca = ChunkAura.get(level, a).corruption(), ce = ChunkAura.get(level, east).corruption(), cs = ChunkAura.get(level, south).corruption();
        helper.assertTrue(ce > 0f && cs > 0f, "Скверна не ушла к соседям: " + ce + ", " + cs);
        helper.assertTrue(Math.abs(ca + ce + cs - heavy) < 0.01f, "распространение изменило сумму: " + (ca + ce + cs) + " ≠ " + heavy);
        helper.succeed();
    }

    // ---------- Мир: руды (веха 1.0) ----------

    /** Эссенции кластеров Шардита в тестовой площадке 5×5×5. */
    private static Set<String> sharditeIn(GameTestHelper helper) {
        Set<String> found = new HashSet<>();
        for (BlockPos p : BlockPos.betweenClosed(helper.absolutePos(BlockPos.ZERO), helper.absolutePos(new BlockPos(4, 4, 4)))) {
            if (helper.getLevel().getBlockState(p).getBlock() instanceof SharditeBlock b) found.add(b.essence());
        }
        return found;
    }

    /** Жила Шардита растёт на камне; без жидкостей стихия зависит от высоты, у лавы — всегда Пламя. */
    @GameTest(template = "empty")
    public static void sharditeGrowsByEnvironment(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            for (int y = 2; y < 5; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
        BlockPos spot = helper.absolutePos(new BlockPos(2, 2, 2));
        var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, e("shardite")));
        var generator = level.getChunkSource().getGenerator();

        helper.assertTrue(feature.value().place(level, generator, level.getRandom(), spot), "жила не выросла");
        Set<String> dry = sharditeIn(helper);
        String byHeight = SharditeMath.pick(false, false, spot.getY(), 0.0);
        boolean middle = byHeight.equals("terra") || byHeight.equals("ordo");
        helper.assertTrue(!dry.isEmpty() && (middle ? Set.of("terra", "ordo").containsAll(dry) : dry.equals(Set.of(byHeight))),
                "на высоте " + spot.getY() + " ожидался " + byHeight + ", выросло " + dry);

        for (BlockPos p : BlockPos.betweenClosed(helper.absolutePos(BlockPos.ZERO), helper.absolutePos(new BlockPos(4, 4, 4)))) {
            if (level.getBlockState(p).getBlock() instanceof SharditeBlock) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }
        // Лава в двух блоках от точки; убирается в том же тике, чтобы не растечься к соседним тестам.
        BlockPos lava = new BlockPos(4, 2, 2);
        helper.setBlock(lava, Blocks.LAVA);
        boolean grew = feature.value().place(level, generator, level.getRandom(), spot);
        Set<String> hot = sharditeIn(helper);
        helper.setBlock(lava, Blocks.AIR);
        helper.assertTrue(grew && hot.equals(Set.of("ignis")), "у лавы должен расти Шардит Пламени: " + hot);
        helper.succeed();
    }

    /** Добыча: кирка — 2 осколка, рука — 1, шёлковое касание — сам кластер; соляная руда даёт соль. */
    @GameTest(template = "empty")
    public static void oreLootTables(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockState cluster = Reg.SHARDITE.get("aqua").get().defaultBlockState();
        ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
        ItemStack silk = new ItemStack(Items.IRON_PICKAXE);
        silk.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH), 1);

        List<ItemStack> mined = Block.getDrops(cluster, level, pos, null, null, pick);
        helper.assertTrue(mined.size() == 1 && mined.get(0).is(Reg.SHARDS.get("aqua").get()) && mined.get(0).getCount() == 2,
                "кирка: " + mined);
        List<ItemStack> hand = Block.getDrops(cluster, level, pos, null, null, ItemStack.EMPTY);
        helper.assertTrue(hand.size() == 1 && hand.get(0).getCount() == 1, "рука: " + hand);
        List<ItemStack> whole = Block.getDrops(cluster, level, pos, null, null, silk);
        helper.assertTrue(whole.size() == 1 && whole.get(0).is(Reg.SHARDITE_ITEMS.get("aqua").get()), "шёлк: " + whole);

        for (Block ore : new Block[]{Reg.SALT_ORE.get(), Reg.DEEPSLATE_SALT_ORE.get()}) {
            List<ItemStack> salt = Block.getDrops(ore.defaultBlockState(), level, pos, null, null, pick);
            helper.assertTrue(salt.size() == 1 && salt.get(0).is(Reg.SALT.get()) && salt.get(0).getCount() >= 1, ore + ": " + salt);
        }
        helper.succeed();
    }

    /** Катализатор кристаллов — любой осколок Шардита (п. 2.5): осколок Земли превращает Пламя в кристалл Пламени. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void sharditeShardMakesCrystal(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        CrucibleBlockEntity be = placeCrucible(helper, true);
        be.init(CrucibleBlockEntity.MAX_WATER, player.getUUID());
        PlayerKnowledge.of(player).doneEntries.add(e("alchemy/essence_crystals"));
        be.addEssences(new EssenceList(Map.of(e("ignis"), 8, e("ordo"), 2)));
        helper.spawnItem(Reg.SHARDS.get("terra").get(), 2.5f, 2.6f, 2.5f);
        helper.succeedWhen(() -> {
            var items = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(helper.absolutePos(CRUCIBLE)).inflate(2));
            boolean crystal = items.stream().anyMatch(i -> i.getItem().is(Reg.ESSENCE_CRYSTAL.get())
                    && e("ignis").equals(EssenceCrystalItem.essenceOf(i.getItem())));
            helper.assertTrue(crystal, "нет кристалла Пламени, раствор: " + be.solution());
        });
    }

    /** Шардит и соль подключены к генерации биома тестового мира. */
    @GameTest(template = "empty")
    public static void oresAreInWorldgen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var biome = level.getBiome(helper.absolutePos(new BlockPos(1, 1, 1)));
        for (String id : new String[]{"shardite", "ore_salt"}) {
            var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                    .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, e(id)));
            boolean in = biome.value().getGenerationSettings().features().stream().anyMatch(set -> set.contains(placed));
            helper.assertTrue(in, id + ": нет в генерации биома " + biome.unwrapKey().map(k -> k.location().toString()).orElse("?"));
        }
        helper.succeed();
    }

    // ---------- Мир: Серебрянник (веха 1.0) ----------

    /** Саженец вырастает в дерево из configured_feature arcanum:silverwood (высокий шаблон: крона выше 5 блоков). */
    @GameTest(template = "empty_tall")
    public static void silverwoodSaplingGrows(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = new BlockPos(2, 1, 2);
        helper.setBlock(ground, Blocks.GRASS_BLOCK);
        helper.setBlock(ground.above(), Reg.SILVERWOOD_SAPLING.get());
        BlockPos sapling = helper.absolutePos(ground.above());
        String blocker = "—";
        for (BlockPos p : BlockPos.betweenClosed(sapling.offset(-1, 1, -1), sapling.offset(1, 10, 1))) {
            if (!level.getBlockState(p).isAir()) { blocker = level.getBlockState(p) + " @" + (p.getY() - sapling.getY()); break; }
        }
        boolean grew = arcanum.world.Silverwood.GROWER.growTree(level, level.getChunkSource().getGenerator(), sapling,
                level.getBlockState(sapling), level.getRandom());
        boolean log = level.getBlockState(sapling).is(Reg.SILVERWOOD_LOG.get());
        int leaves = 0;
        for (BlockPos p : BlockPos.betweenClosed(sapling.offset(-2, 0, -2), sapling.offset(2, 12, 2))) {
            if (level.getBlockState(p).is(Reg.SILVERWOOD_LEAVES.get())) leaves++;
        }
        helper.assertTrue(grew && log, "саженец не вырос в Серебрянник; над ним: " + blocker);
        helper.assertTrue(leaves >= 10, "у дерева нет кроны: " + leaves);
        helper.succeed();
    }

    /**
     * Топор снимает кору с сохранением оси; древко в руке берёт эфир из ауры чанка (дуб — нет); фильтр генерации
     * считает ту же базу, что и аура в игре.
     */
    @GameTest(template = "empty")
    public static void silverwoodStripsChargesAndFilters(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var axis = net.minecraft.world.level.block.RotatedPillarBlock.AXIS;
        BlockState log = Reg.SILVERWOOD_LOG.get().defaultBlockState().setValue(axis, net.minecraft.core.Direction.Axis.Z);
        BlockState stripped = Reg.SILVERWOOD_LOG.get().getToolModifiedState(log, null,
                net.neoforged.neoforge.common.ItemAbilities.AXE_STRIP, true);
        helper.assertTrue(stripped != null && stripped.is(Reg.STRIPPED_SILVERWOOD_LOG.get())
                && stripped.getValue(axis) == net.minecraft.core.Direction.Axis.Z, "кора не снялась: " + stripped);

        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(100f));
        ItemStack silver = StaffItem.assemble(StaffParts.Shaft.SILVERWOOD, StaffParts.Cap.COPPER, "arcanum:ignis", 0f);
        ItemStack oak = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 0f);
        float got = StaffItem.handCharge(level, pos, silver, 4f);
        helper.assertTrue(Math.abs(got - 1f) < 1e-4f && Math.abs(StaffItem.data(silver).ether() - 1f) < 1e-4f,
                "Серебрянник за 4 сек должен взять 1 эфир: " + got);
        helper.assertTrue(Math.abs(ChunkAura.get(level, pos).ether() - 99f) < 1e-3f, "аура не потратилась");
        helper.assertTrue(StaffItem.handCharge(level, pos, oak, 4f) == 0f, "дубовое древко не должно заряжаться само");

        var chunk = level.getChunkAt(pos);
        var cp = chunk.getPos();
        int surface = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 8, 8);
        var biome = level.getBiome(new BlockPos(cp.getMiddleBlockX(), Math.max(level.getMinBuildHeight(), surface), cp.getMiddleBlockZ()));
        float natural = ChunkAura.naturalBase(level.getSeed(), biome, cp.x, cp.z);
        float base = ChunkAura.get(level, pos).base();
        helper.assertTrue(Math.abs(natural - base) < 1e-3f, "генерация и аура считают базу по-разному: " + natural + " / " + base);
        var ctx = new net.minecraft.world.level.levelgen.placement.PlacementContext(level, level.getChunkSource().getGenerator(),
                java.util.Optional.empty());
        long below = new arcanum.world.AuraBaseFilter(base - 1).getPositions(ctx, level.getRandom(), pos).count();
        long above = new arcanum.world.AuraBaseFilter(base + 1).getPositions(ctx, level.getRandom(), pos).count();
        helper.assertTrue(below == 1 && above == 0, "фильтр aura_base: " + below + " / " + above);
        helper.succeed();
    }

    /** Посох с древком Серебрянника собирается на верстаке; дерево подключено к генерации леса. */
    @GameTest(template = "empty")
    public static void silverwoodStaffAndWorldgen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(1, 1, 1), Reg.RUNIC_WORKBENCH.get());
        RunicWorkbenchBlockEntity bench = (RunicWorkbenchBlockEntity) helper.getBlockEntity(new BlockPos(1, 1, 1));
        var inv = bench.items();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge.of(player).doneEntries.add(RunicCrafting.STAFF_RESEARCH);
        inv.setStackInSlot(1, new ItemStack(Reg.GOLD_CAP.get()));
        inv.setStackInSlot(4, EssenceCrystalItem.of(e("ordo")));
        inv.setStackInSlot(7, new ItemStack(Reg.SILVERWOOD_SHAFT.get()));
        RunicCrafting.Match assembly = RunicCrafting.find(level, player, inv);
        helper.assertTrue(assembly.canCraft() && StaffItem.data(assembly.result()).shaftType() == StaffParts.Shaft.SILVERWOOD
                && StaffItem.data(assembly.result()).capacity() == 75f, "посох из Серебрянника не собирается");

        var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, e("trees_silverwood")));
        var forest = level.registryAccess().registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(net.minecraft.world.level.biome.Biomes.FOREST);
        boolean inForest = forest.value().getGenerationSettings().features().stream().anyMatch(set -> set.contains(placed));
        boolean filtered = placed.value().placement().stream().anyMatch(m -> m instanceof arcanum.world.AuraBaseFilter);
        helper.assertTrue(inForest && filtered, "Серебрянник не подключён к лесу или без фильтра ауры");
        helper.succeed();
    }

    // ---------- Дистилляция и банки (веха 1.0) ----------

    /** Сумма эссенций в банках вокруг точки и в буфере дистиллятора. */
    private static Map<ResourceLocation, Integer> collected(ServerLevel level, BlockPos distiller) {
        Map<ResourceLocation, Integer> sum = new java.util.TreeMap<>();
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getBlockEntity(distiller.relative(d)) instanceof arcanum.logistics.EssenceJarBlockEntity jar) {
                jar.contents().map().forEach((k, v) -> sum.merge(k, v, Integer::sum));
            }
        }
        if (level.getBlockEntity(distiller) instanceof arcanum.logistics.DistillerBlockEntity be) {
            be.buffer().map().forEach((k, v) -> sum.merge(k, v, Integer::sum));
        }
        return sum;
    }

    /**
     * Дистиллятор разделяет слиток на эссенции и раздаёт их по банкам; платит 1 эфир ауры, 5 % единиц — Скверна.
     * С фильтр-колонной сверху — 1 %, а 4 % копятся в фильтре.
     */
    @GameTest(template = "empty")
    public static void distillerFillsJarsAndFilterCutsWaste(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.DISTILLER.get());
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) helper.setBlock(rel.relative(d), Reg.ESSENCE_JAR.get());
        helper.setBlock(rel.above(), Reg.FILTER_COLUMN.get());
        BlockPos pos = helper.absolutePos(rel);
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(100f).withCorruption(0f));
        var be = (arcanum.logistics.DistillerBlockEntity) level.getBlockEntity(pos);
        var filter = (arcanum.logistics.FilterColumnBlockEntity) level.getBlockEntity(pos.above());
        EssenceList comp = Compositions.get(level, Items.IRON_INGOT);
        helper.assertTrue(!comp.isEmpty(), "у железного слитка нет состава");
        helper.assertTrue(be.input().insertItem(0, new ItemStack(Items.IRON_INGOT), false).isEmpty(), "слиток не лёг в дистиллятор");
        // Тики вручную, в одном игровом тике: ни регенерация ауры, ни Скверна соседних тестов не вмешаются.
        for (int i = 0; i <= arcanum.logistics.logic.DistillMath.TICKS_PER_ITEM; i++) {
            arcanum.logistics.DistillerBlockEntity.serverTick(level, pos, level.getBlockState(pos), be);
        }
        helper.assertTrue(be.input().getStackInSlot(0).isEmpty(), "слиток не разделён за 3 секунды");
        helper.assertTrue(collected(level, pos).equals(comp.map()), "эссенции не сошлись: " + collected(level, pos) + " vs " + comp);
        helper.assertTrue(be.buffer().isEmpty() || comp.map().size() > 4, "эссенции застряли в буфере: " + be.buffer());
        ChunkAura aura = ChunkAura.get(level, pos);
        double waste = arcanum.logistics.logic.DistillMath.waste(comp.total(), true) * Config.CORRUPTION_MULTIPLIER.get();
        helper.assertTrue(Math.abs(aura.corruption() - waste) < 1e-3, "Скверна с фильтром: " + aura.corruption() + ", ждали " + waste);
        helper.assertTrue(Math.abs(filter.fill() - arcanum.logistics.logic.DistillMath.trapped(comp.total())) < 1e-6,
                "фильтр не задержал отходы: " + filter.fill());
        helper.assertTrue(Math.abs(aura.ether() - 99f) < 1e-3, "эфир ауры: " + aura.ether());
        helper.succeed();
    }

    /** Без эфира в ауре дистиллятор ждёт; забитый фильтр не фильтрует и вычищается в Шлак. */
    @GameTest(template = "empty")
    public static void distillerWaitsForEtherAndFilterClogs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.DISTILLER.get());
        helper.setBlock(rel.above(), Reg.FILTER_COLUMN.get());
        BlockPos pos = helper.absolutePos(rel);
        var be = (arcanum.logistics.DistillerBlockEntity) level.getBlockEntity(pos);
        be.input().insertItem(0, new ItemStack(Items.IRON_INGOT), false);
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(0f));
        // Тики вручную, в одном игровом тике: аура не успевает восстановиться.
        for (int i = 0; i <= arcanum.logistics.logic.DistillMath.TICKS_PER_ITEM; i++) {
            arcanum.logistics.DistillerBlockEntity.serverTick(level, pos, level.getBlockState(pos), be);
        }
        helper.assertTrue(be.status() == arcanum.logistics.DistillerBlockEntity.Status.NO_ETHER, "статус без эфира: " + be.status());
        helper.assertTrue(be.input().getStackInSlot(0).getCount() == 1, "без эфира слиток не должен тратиться");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(10f));
        arcanum.logistics.DistillerBlockEntity.serverTick(level, pos, level.getBlockState(pos), be);
        helper.assertTrue(be.input().getStackInSlot(0).isEmpty(), "с эфиром слиток должен разделиться");

        var filter = (arcanum.logistics.FilterColumnBlockEntity) level.getBlockEntity(pos.above());
        filter.addFill(1000);
        helper.assertTrue(!filter.filters() && level.getBlockState(pos.above()).getValue(arcanum.logistics.FilterColumnBlock.CLOGGED),
                "забитый фильтр должен перестать фильтровать");
        helper.assertTrue(filter.clean() == 10 && filter.fill() < 1e-9 && filter.filters(), "чистка: 10 Шлака и пустой фильтр");

        // Воронки кладут предметы через capability; предмет без эссенций дистиллятор не берёт.
        var items = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, net.minecraft.core.Direction.UP);
        helper.assertTrue(items != null && items.insertItem(0, new ItemStack(Items.GOLD_INGOT), false).isEmpty(), "воронка не кладёт в дистиллятор");
        if (Compositions.get(level, Items.BARRIER).isEmpty()) {
            be.input().extractItem(0, 64, false);
            helper.assertTrue(!items.insertItem(0, new ItemStack(Items.BARRIER), true).isEmpty(), "предмет без эссенций принят");
        }
        helper.succeed();
    }

    /** Банка: одна эссенция, ярлык, ступень модели; разбитая — уносит содержимое в предмете. */
    @GameTest(template = "empty")
    public static void essenceJarStoresLabelsAndKeepsContents(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.ESSENCE_JAR.get());
        BlockPos pos = helper.absolutePos(rel);
        var jar = level.getCapability(arcanum.logistics.EssenceHandler.BLOCK, pos, null);
        helper.assertTrue(jar != null, "у банки нет capability эссенций");
        helper.assertTrue(jar.insert(e("ignis"), 300, false) == 250, "банка вмещает 250");
        helper.assertTrue(jar.insert(e("aqua"), 5, false) == 0, "вторая эссенция в банку не лезет");
        helper.assertTrue(level.getBlockState(pos).getValue(arcanum.logistics.EssenceJarBlock.FILL) == 8, "полная банка — ступень 8");
        helper.assertTrue(jar.extract(e("ignis"), 250, false) == 250 && jar.contents().isEmpty(), "банка не опустела");
        helper.assertTrue(level.getBlockState(pos).getValue(arcanum.logistics.EssenceJarBlock.FILL) == 0, "пустая банка — ступень 0");

        var be = (arcanum.logistics.EssenceJarBlockEntity) level.getBlockEntity(pos);
        jar.insert(e("ordo"), 40, false);
        be.toggleLabel();
        jar.extract(e("ordo"), 40, false);
        helper.assertTrue(jar.insert(e("ignis"), 5, false) == 0 && jar.insert(e("ordo"), 30, false) == 30,
                "ярлык Порядка должен пускать только Порядок");

        List<ItemStack> drops = Block.getDrops(level.getBlockState(pos), level, pos, be);
        var data = drops.isEmpty() ? null : drops.get(0).get(Reg.JAR_DATA.get());
        helper.assertTrue(data != null && data.amount() == 30 && data.label().isPresent(), "разбитая банка потеряла содержимое: " + drops);
        helper.succeed();
    }

    // ---------- Ритуальный алтарь (веха 1.0) ----------

    private static final BlockPos ALTAR_CENTER = new BlockPos(2, 1, 2);

    /** Центр, пара внешних пьедесталов напротив друг друга и матрица в двух блоках над центром. */
    private static arcanum.ritual.RitualMatrixBlockEntity buildAltar(GameTestHelper helper, int candlePairs) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        helper.setBlock(ALTAR_CENTER, Reg.PEDESTAL.get());
        helper.setBlock(ALTAR_CENTER.west(2), Reg.PEDESTAL.get());
        helper.setBlock(ALTAR_CENTER.east(2), Reg.PEDESTAL.get());
        helper.setBlock(ALTAR_CENTER.above(2), Reg.RITUAL_MATRIX.get());
        BlockPos[][] candles = {{new BlockPos(1, 1, 1), new BlockPos(3, 1, 3)}, {new BlockPos(1, 1, 3), new BlockPos(3, 1, 1)},
                {new BlockPos(2, 1, 0), new BlockPos(2, 1, 4)}};
        for (int i = 0; i < candlePairs; i++) for (BlockPos c : candles[i]) helper.setBlock(c, Blocks.CANDLE);
        return (arcanum.ritual.RitualMatrixBlockEntity) helper.getBlockEntity(ALTAR_CENTER.above(2));
    }

    private static arcanum.ritual.PedestalBlockEntity pedestal(GameTestHelper helper, BlockPos rel) {
        return (arcanum.ritual.PedestalBlockEntity) helper.getBlockEntity(rel);
    }

    /**
     * Полный ритуал «навершие из Звёздного серебра»: стабильность 12 (10 + пара пьедесталов 2 + шесть парных свечей 3 − сложность 3) —
     * сбоев нет; эссенции вытягиваются из банок, посох платит 25 эфира, на центре появляется результат.
     */
    @GameTest(template = "empty", timeoutTicks = 500)
    public static void altarRitualCompletes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var matrix = buildAltar(helper, 3);
        BlockPos center = helper.absolutePos(ALTAR_CENTER);
        ChunkAura.set(level, center, ChunkAura.get(level, center).withCorruption(0f));
        helper.setBlock(new BlockPos(0, 1, 4), Reg.ESSENCE_JAR.get());
        helper.setBlock(new BlockPos(4, 1, 0), Reg.ESSENCE_JAR.get());
        var magia = (arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(new BlockPos(0, 1, 4));
        var ordo = (arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(new BlockPos(4, 1, 0));
        magia.insert(e("magia"), 8, false);
        ordo.insert(e("ordo"), 10, false);

        pedestal(helper, ALTAR_CENTER).setItem(new ItemStack(Reg.GOLD_CAP.get()));
        pedestal(helper, ALTAR_CENTER.west(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));
        pedestal(helper, ALTAR_CENTER.east(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack staff = staff(StaffParts.Shaft.BONE, StaffParts.Cap.COPPER, "arcanum:ordo", 30f);
        helper.assertTrue(matrix.start(player, staff) != null && matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE,
                "без изученной записи ритуал не должен начаться");
        PlayerKnowledge.of(player).doneEntries.add(e("artifacts/starsilver_parts"));
        var msg = matrix.start(player, staff);
        helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.RUNNING, "ритуал не начался: " + msg.getString());
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 5f) < 1e-4, "запуск должен стоить 25 эфира");
        helper.assertTrue(Math.abs(matrix.stability() - 12f) < 1e-3, "стабильность: " + matrix.stability());

        helper.succeedWhen(() -> {
            helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE, "ритуал ещё идёт");
            helper.assertTrue(pedestal(helper, ALTAR_CENTER).item().is(Reg.STARSILVER_CAP.get()), "нет результата: " + pedestal(helper, ALTAR_CENTER).item());
            helper.assertTrue(pedestal(helper, ALTAR_CENTER.west(2)).item().isEmpty() && pedestal(helper, ALTAR_CENTER.east(2)).item().isEmpty(),
                    "компоненты не израсходованы");
            helper.assertTrue(magia.amount() == 0 && ordo.amount() == 4, "эссенции не вытянуты: " + magia.amount() + " / " + ordo.amount());
            helper.assertTrue(PlayerKnowledge.of(player).crafted.contains(e("starsilver_cap")), "ритуал не засчитан игроку");
        });
    }

    /** Симметрия и стабилизаторы; сбои «Рассыпание», «Выброс», «Катастрофа»; ритуал срывается, если снять основу. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void altarStabilityFailuresAndCancel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(ALTAR_CENTER, Reg.PEDESTAL.get());
        helper.setBlock(ALTAR_CENTER.west(2), Reg.PEDESTAL.get());
        helper.setBlock(ALTAR_CENTER.above(2), Reg.RITUAL_MATRIX.get());
        BlockPos matrixPos = helper.absolutePos(ALTAR_CENTER.above(2));
        var lone = arcanum.ritual.AltarStructure.scan(level, matrixPos);
        helper.assertTrue(lone.symmetry() == -3, "одинокий пьедестал: " + lone.symmetry());
        var matrix = buildAltar(helper, 1);
        var paired = arcanum.ritual.AltarStructure.scan(level, matrixPos);
        helper.assertTrue(paired.symmetry() == 2 && paired.stabilizers() == 1.0, "пара и две свечи: " + paired.symmetry() + " / " + paired.stabilizers());
        helper.setBlock(new BlockPos(1, 1, 3), Reg.SHARDITE.get("ordo").get());
        helper.assertTrue(arcanum.ritual.AltarStructure.scan(level, matrixPos).stabilizers() == 1.0, "кристалл без пары не считается");

        pedestal(helper, ALTAR_CENTER).setItem(new ItemStack(Reg.GOLD_CAP.get()));
        pedestal(helper, ALTAR_CENTER.west(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));
        pedestal(helper, ALTAR_CENTER.east(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));
        var holder = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/starsilver_cap"))).findFirst().orElseThrow();
        matrix.begin(holder, null, arcanum.ritual.AltarStructure.scan(level, matrixPos));

        matrix.fail(arcanum.ritual.logic.AltarMath.Failure.SCATTER, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        boolean oneLeft = pedestal(helper, ALTAR_CENTER.west(2)).item().isEmpty() != pedestal(helper, ALTAR_CENTER.east(2)).item().isEmpty();
        helper.assertTrue(oneLeft, "рассыпание должно сбросить ровно один компонент");
        float before = ChunkAura.get(level, matrixPos).corruption();
        matrix.fail(arcanum.ritual.logic.AltarMath.Failure.BURST, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        helper.assertTrue(ChunkAura.get(level, matrixPos).corruption() >= before + 10f * Config.CORRUPTION_MULTIPLIER.get() - 1e-3,
                "выброс должен дать 10–30 Скверны");
        matrix.fail(arcanum.ritual.logic.AltarMath.Failure.CATASTROPHE, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE, "катастрофа срывает ритуал");
        helper.assertBlockPresent(Reg.PEDESTAL.get(), ALTAR_CENTER);
        helper.assertBlockPresent(Reg.RITUAL_MATRIX.get(), ALTAR_CENTER.above(2));

        matrix.begin(holder, null, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        pedestal(helper, ALTAR_CENTER).setItem(ItemStack.EMPTY);
        helper.succeedWhen(() -> helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE,
                "без основы ритуал должен сорваться"));
    }

    /** Узел поднимает базу своего чанка, изучение даёт Теорию +5, уничтожение снимает бонус. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nodeBoostsChunkAndIsStudied(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 3, 2));
        ChunkAura before = ChunkAura.get(level, pos);
        ChunkAura.set(level, pos, before.withBoost(0f));
        AuraNode node = AuraNode.create(level, NodeType.ORDINARY, NodeType.Brightness.NORMAL, level.getRandom());
        node.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(node);
        helper.assertTrue(node.stock().map().size() >= 3 && node.stock().map().size() <= 5, "в узле 3–5 эссенций: " + node.stock());

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
        player.moveTo(pos.getX() + 0.5, pos.getY() - 1, pos.getZ() + 2.5, 0f, 0f);
        PlayerKnowledge k = PlayerKnowledge.of(player);
        int theory = k.points(Scanning.BASICS, PlayerKnowledge.THEORY);
        Scanning.scanEntity(player, node.getId());
        helper.assertTrue(k.points(Scanning.BASICS, PlayerKnowledge.THEORY) >= theory + Scanning.NODE_THEORY, "за узел нет Теории");
        helper.assertTrue(k.scannedEntities.contains(e("aura_node")) && k.scannedEntities.contains(e("aura_node/ordinary")),
                "узел не отмечен изученным: " + k.scannedEntities);

        helper.succeedWhen(() -> {
            float boost = ChunkAura.get(level, pos).boost();
            helper.assertTrue(Math.abs(boost - NodeType.ORDINARY.boost) < 1e-4f, "бонус узла: " + boost);
            node.discard();
            helper.assertTrue(ChunkAura.get(level, pos).boost() == 0f, "бонус не снят после уничтожения узла");
        });
    }

    // ---------- Защита от Скверны и «Связывание» (веха 1.0, разделы 15 и 2.3) ----------

    /** Тотем: 0.5 Скверны в секунду с площади 3×3 пропорционально грязи; запас уходит с предметом; полный — лопается. */
    @GameTest(template = "empty")
    public static void totemAbsorbsAndBursts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(0, 1, 0);
        helper.setBlock(rel, Reg.ABSORBER_TOTEM.get());
        var totem = (arcanum.ward.AbsorberTotemBlockEntity) helper.getBlockEntity(rel);
        BlockPos abs = helper.absolutePos(rel);
        float original = ChunkAura.get(level, abs).corruption();
        ChunkAura.set(level, abs, ChunkAura.get(level, abs).withCorruption(40f));
        ChunkPos cp = new ChunkPos(abs);
        double sum = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            LevelChunk c = level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz);
            if (c != null) sum += ChunkAura.get(level, c).corruption();
        }
        double got = totem.absorb(level, 1.0);
        helper.assertTrue(Math.abs(got - 0.5) < 1e-4 && Math.abs(totem.stored() - 0.5f) < 1e-4, "тотем взял не 0.5: " + got);
        float own = ChunkAura.get(level, abs).corruption();
        helper.assertTrue(Math.abs(own - (40 - 0.5 * 40 / sum)) < 1e-3, "доля своего чанка не пропорциональна: " + own);

        Float carried = totem.collectComponents().get(Reg.ABSORBED.get());
        helper.assertTrue(carried != null && Math.abs(carried - 0.5f) < 1e-4, "снятый тотем должен уносить запас");
        totem.applyComponentsFromItemStack(arcanum.ward.AbsorberTotemItem.withAbsorbed(new ItemStack(Reg.ABSORBER_TOTEM_ITEM.get()), 123f));
        helper.assertTrue(Math.abs(totem.stored() - 123f) < 1e-4, "поставленный тотем не взял запас из предмета: " + totem.stored());

        totem.setStored((float) arcanum.ward.logic.WardMath.TOTEM_CAPACITY, arcanum.ward.logic.WardMath.BURST_TICKS - 1);
        helper.assertBlockProperty(rel, arcanum.ward.AbsorberTotemBlock.FULL, true);
        helper.assertTrue(totem.absorb(level, 1.0) == 0, "полный тотем не должен брать");
        float before = ChunkAura.get(level, abs).corruption();
        arcanum.ward.AbsorberTotemBlockEntity.serverTick(level, abs, level.getBlockState(abs), totem);
        helper.assertBlockNotPresent(Reg.ABSORBER_TOTEM.get(), rel);
        float after = ChunkAura.get(level, abs).corruption();
        helper.assertTrue(Math.abs(after - before - 500f) < 0.01f, "лопнувший тотем должен вернуть 500 Скверны: " + (after - before));
        ChunkAura.set(level, abs, ChunkAura.get(level, abs).withCorruption(original));
        helper.succeed();
    }

    /** Оберег: Скверна соседа с r &gt; 0.3 в защищённый чанк не идёт; без оберега — идёт. */
    @GameTest(template = "empty")
    public static void wardStopsIncomingBlight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos cp = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        LevelChunk a = level.getChunk(cp.x, cp.z);
        LevelChunk east = level.getChunk(cp.x + 1, cp.z);
        LevelChunk south = level.getChunk(cp.x, cp.z + 1);
        float origA = ChunkAura.get(level, a).corruption(), origE = ChunkAura.get(level, east).corruption(),
                origS = ChunkAura.get(level, south).corruption();
        long now = level.getGameTime();
        float heavy = 0.8f * ChunkAura.get(level, east).capacity();
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(heavy));
        ChunkAura.set(south, ChunkAura.get(level, south).withCorruption(0f));
        ChunkAura auraA = ChunkAura.get(level, a);
        ChunkAura.set(a, new ChunkAura(auraA.capacity(), auraA.base(), 0f, auraA.boost(), now - AuraMath.CYCLE_TICKS, ChunkAura.VERSION));

        helper.setBlock(BlockPos.ZERO.above(), Reg.PURITY_WARD.get());
        helper.assertTrue(arcanum.ward.Wards.isWarded(a), "оберег не найден в чанке");
        AuraTicker.update(level, a, now);
        helper.assertTrue(ChunkAura.get(level, a).corruption() < 1e-4f, "Скверна прошла через оберег: " + ChunkAura.get(level, a).corruption());
        helper.assertTrue(Math.abs(ChunkAura.get(level, east).corruption() - heavy) < 1e-3f, "сосед не должен терять Скверну");

        helper.setBlock(BlockPos.ZERO.above(), Blocks.AIR);
        helper.assertTrue(!arcanum.ward.Wards.isWarded(a), "сломанный оберег всё ещё защищает");
        auraA = ChunkAura.get(level, a);
        ChunkAura.set(a, new ChunkAura(auraA.ether(), auraA.base(), auraA.corruption(), auraA.boost(), now - AuraMath.CYCLE_TICKS, ChunkAura.VERSION));
        AuraTicker.update(level, a, now);
        helper.assertTrue(ChunkAura.get(level, a).corruption() > 0.1f, "без оберега Скверна должна прийти");

        ChunkAura.set(a, ChunkAura.get(level, a).withCorruption(origA));
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(origE));
        ChunkAura.set(south, ChunkAura.get(level, south).withCorruption(origS));
        helper.succeed();
    }

    /** Разрядка на алтаре: пустой тотем не подходит; полный — половина запаса эссенцией Скверны в банку, тотем пуст. */
    @GameTest(template = "empty", timeoutTicks = 500)
    public static void totemDischargesOnAltar(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var matrix = buildAltar(helper, 3);
        BlockPos center = helper.absolutePos(ALTAR_CENTER);
        ChunkAura.set(level, center, ChunkAura.get(level, center).withCorruption(0f));
        BlockPos[] jars = {new BlockPos(0, 1, 4), new BlockPos(4, 1, 0), new BlockPos(0, 1, 0)};
        for (BlockPos j : jars) helper.setBlock(j, Reg.ESSENCE_JAR.get());
        ((arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(jars[0])).insert(e("ordo"), 10, false);
        ((arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(jars[1])).insert(e("lux"), 6, false);

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge.of(player).doneEntries.add(e("alchemy/absorber_totem"));
        ItemStack staff = staff(StaffParts.Shaft.BONE, StaffParts.Cap.COPPER, "arcanum:ordo", 50f);
        pedestal(helper, ALTAR_CENTER).setItem(new ItemStack(Reg.ABSORBER_TOTEM_ITEM.get()));
        pedestal(helper, ALTAR_CENTER.west(2)).setItem(new ItemStack(Reg.PURIFYING_SALT.get()));
        pedestal(helper, ALTAR_CENTER.east(2)).setItem(new ItemStack(Reg.PURIFYING_SALT.get()));
        matrix.start(player, staff);
        helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE, "пустой тотем разряжать нечего");
        pedestal(helper, ALTAR_CENTER).setItem(arcanum.ward.AbsorberTotemItem.withAbsorbed(new ItemStack(Reg.ABSORBER_TOTEM_ITEM.get()), 300f));
        var msg = matrix.start(player, staff);
        helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.RUNNING, "разрядка не началась: " + msg.getString());

        helper.succeedWhen(() -> {
            helper.assertTrue(matrix.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE, "ритуал ещё идёт");
            ItemStack out = pedestal(helper, ALTAR_CENTER).item();
            helper.assertTrue(out.is(Reg.ABSORBER_TOTEM_ITEM.get()) && arcanum.ward.AbsorberTotemItem.absorbed(out) == 0f,
                    "на центре должен остаться пустой тотем: " + out);
            int blight = 0;
            for (BlockPos j : jars) {
                var jar = (arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(j);
                if (e("corruptio").equals(jar.essence())) blight += jar.amount();
            }
            helper.assertTrue(blight == 150, "в банках должно быть 150 эссенции Скверны: " + blight);
        });
    }

    /** «Связывание» собирается из своих компонентов; гейт тира 2 требует Пустое ядро и любую защиту от Скверны. */
    @GameTest(template = "empty")
    public static void bindingAndMasterGate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var binding = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/empty_core"))).findFirst().orElseThrow().value();
        var dust = new ItemStack(Reg.INSIGHT_DUST.get());
        var shard = new ItemStack(Reg.SHARDS.get("ordo").get());
        helper.assertTrue(binding.matches(new arcanum.ritual.AltarRecipe.Input(new ItemStack(Reg.STARSILVER_INGOT.get()),
                List.of(shard, dust, shard.copy(), dust.copy())), level), "«Связывание» не узнаёт свои компоненты");
        helper.assertTrue(binding.getResultItem(level.registryAccess()).is(Reg.EMPTY_CORE.get()), "итог «Связывания» — Пустое ядро");

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlayerKnowledge k = PlayerKnowledge.of(player);
        var gate = ResearchManager.serverEntries().get(e("basics/master"));
        helper.assertTrue(gate != null, "нет записи «Порог мастера»");
        helper.assertTrue(!arcanum.research.ResearchLogic.stageMet(gate, k, player), "гейт открыт без требований");
        k.crafted.add(e("empty_core"));
        helper.assertTrue(!arcanum.research.ResearchLogic.stageMet(gate, k, player), "без защиты от Скверны гейт не должен открыться");
        k.crafted.add(e("purity_ward"));
        helper.assertTrue(arcanum.research.ResearchLogic.stageMet(gate, k, player), "Оберег должен засчитываться как защита");
        helper.succeed();
    }

    // ---------- Трубки, насос и сифон (веха 1.0, раздел 12.2–12.3) ----------

    private static arcanum.logistics.EssenceJarBlockEntity jarAt(GameTestHelper helper, BlockPos rel, @javax.annotation.Nullable String essence,
                                                                  int amount, @javax.annotation.Nullable String label) {
        helper.setBlock(rel, Reg.ESSENCE_JAR.get());
        var jar = (arcanum.logistics.EssenceJarBlockEntity) helper.getBlockEntity(rel);
        jar.setData(new arcanum.logistics.JarData(java.util.Optional.ofNullable(essence == null ? null : e(essence)), amount,
                java.util.Optional.ofNullable(label == null ? null : e(label))));
        return jar;
    }

    private static List<arcanum.logistics.TubeBlockEntity> tubes(GameTestHelper helper, net.minecraft.world.level.block.Block block, BlockPos... at) {
        List<arcanum.logistics.TubeBlockEntity> out = new java.util.ArrayList<>();
        for (BlockPos p : at) {
            helper.setBlock(p, block);
            out.add((arcanum.logistics.TubeBlockEntity) helper.getBlockEntity(p));
        }
        return out;
    }

    private static void run(int steps, List<arcanum.logistics.TubeBlockEntity> tubes, arcanum.logistics.PumpBlockEntity... pumps) {
        for (int i = 0; i < steps; i++) {
            for (var t : tubes) t.step();
            for (var p : pumps) p.step();
        }
    }

    /** Трубки соединяются с банками; эссенция уходит в банку с ярлыком (48), а не в пустую рядом (32), и вытекает из обычной. */
    @GameTest(template = "empty")
    public static void tubesSortIntoLabeledJar(GameTestHelper helper) {
        var source = jarAt(helper, new BlockPos(0, 1, 2), "ignis", 40, null);
        var labeled = jarAt(helper, new BlockPos(4, 1, 2), null, 0, "ignis");
        var empty = jarAt(helper, new BlockPos(2, 1, 1), null, 0, null);
        var line = tubes(helper, Reg.TUBE.get(), new BlockPos(1, 1, 2), new BlockPos(2, 1, 2), new BlockPos(3, 1, 2));
        BlockState first = helper.getBlockState(new BlockPos(1, 1, 2));
        helper.assertTrue(arcanum.logistics.TubeBlock.connected(first, net.minecraft.core.Direction.WEST)
                && arcanum.logistics.TubeBlock.connected(first, net.minecraft.core.Direction.EAST)
                && !arcanum.logistics.TubeBlock.connected(first, net.minecraft.core.Direction.UP), "трубка не соединилась с банкой и соседкой");
        helper.assertTrue(arcanum.logistics.TubeBlock.connected(helper.getBlockState(new BlockPos(2, 1, 2)), net.minecraft.core.Direction.NORTH),
                "средняя трубка не видит пустую банку сбоку");
        run(300, line);
        helper.assertTrue(labeled.amount() == 40 && source.amount() == 0 && empty.amount() == 0,
                "ярлык: " + labeled.amount() + ", источник: " + source.amount() + ", пустая: " + empty.amount());
        helper.succeed();
    }

    /** Клапан под сигналом закрыт; фильтр пропускает только свою эссенцию; насос переливает обычную банку в обычную. */
    @GameTest(template = "empty")
    public static void valveFilterAndPump(GameTestHelper helper) {
        var srcA = jarAt(helper, new BlockPos(0, 1, 0), "aqua", 10, null);
        var dstA = jarAt(helper, new BlockPos(4, 1, 0), null, 0, "aqua");
        helper.setBlock(new BlockPos(2, 2, 0), Blocks.REDSTONE_BLOCK);
        var rowA = tubes(helper, Reg.TUBE.get(), new BlockPos(1, 1, 0), new BlockPos(3, 1, 0));
        rowA.addAll(tubes(helper, Reg.VALVE.get(), new BlockPos(2, 1, 0)));
        helper.assertTrue(arcanum.logistics.ValveBlock.closed(helper.getBlockState(new BlockPos(2, 1, 0))), "клапан под сигналом не закрылся");
        run(60, rowA);
        helper.assertTrue(dstA.amount() == 0, "через закрытый клапан прошло " + dstA.amount());
        helper.setBlock(new BlockPos(2, 2, 0), Blocks.AIR);
        helper.assertTrue(!arcanum.logistics.ValveBlock.closed(helper.getBlockState(new BlockPos(2, 1, 0))), "клапан без сигнала не открылся");
        run(200, rowA);
        helper.assertTrue(dstA.amount() == 10 && srcA.amount() == 0, "открытый клапан: " + dstA.amount());

        var srcB = jarAt(helper, new BlockPos(0, 1, 2), "ignis", 10, null);
        var dstB = jarAt(helper, new BlockPos(4, 1, 2), null, 0, "ignis");
        var rowB = tubes(helper, Reg.TUBE.get(), new BlockPos(1, 1, 2), new BlockPos(3, 1, 2));
        var filter = tubes(helper, Reg.FILTER_TUBE.get(), new BlockPos(2, 1, 2)).get(0);
        rowB.add(filter);
        filter.setFilter(e("aqua"));
        run(100, rowB);
        helper.assertTrue(dstB.amount() == 0, "фильтр Воды пропустил Пламя: " + dstB.amount());
        filter.setFilter(e("ignis"));
        run(200, rowB);
        helper.assertTrue(dstB.amount() == 10 && srcB.amount() == 0, "фильтр Пламени: " + dstB.amount());

        var srcC = jarAt(helper, new BlockPos(0, 1, 4), "lux", 10, null);
        var dstC = jarAt(helper, new BlockPos(4, 1, 4), null, 0, null);
        var rowC = tubes(helper, Reg.TUBE.get(), new BlockPos(1, 1, 4), new BlockPos(2, 1, 4), new BlockPos(3, 1, 4));
        run(60, rowC);
        helper.assertTrue(dstC.amount() == 0, "между двумя обычными банками эссенция течь не должна");
        helper.setBlock(new BlockPos(2, 1, 4), Reg.PUMP.get().defaultBlockState().setValue(arcanum.logistics.PumpBlock.FACING, net.minecraft.core.Direction.EAST));
        var pump = (arcanum.logistics.PumpBlockEntity) helper.getBlockEntity(new BlockPos(2, 1, 4));
        rowC.remove(1);
        run(300, rowC, pump);
        helper.assertTrue(dstC.amount() == 10 && srcC.amount() == 0, "насос: " + dstC.amount() + " / " + srcC.amount());
        helper.succeed();
    }

    /** Сифон переливает раствор тигля в дистиллятор по 5 единиц за цикл; дистиллятор отдаёт их в банку. */
    @GameTest(template = "empty")
    public static void siphonFeedsDistiller(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CrucibleBlockEntity crucible = placeCrucible(helper, false);
        crucible.addEssences(new EssenceList(Map.of(e("ignis"), 12)));
        helper.setBlock(new BlockPos(1, 2, 2), Reg.SIPHON.get());
        var siphon = (arcanum.logistics.SiphonBlockEntity) helper.getBlockEntity(new BlockPos(1, 2, 2));
        helper.assertTrue(siphon.cycle() == 0 && siphon.status() == arcanum.logistics.SiphonBlockEntity.Status.NO_DISTILLER, "без дистиллятора");
        helper.setBlock(new BlockPos(0, 2, 2), Reg.DISTILLER.get());
        BlockPos distiller = helper.absolutePos(new BlockPos(0, 2, 2));
        ChunkAura.set(level, distiller, ChunkAura.get(level, distiller).withEther(100f));
        var jar = jarAt(helper, new BlockPos(0, 2, 1), null, 0, null);
        int moved = siphon.cycle() + siphon.cycle() + siphon.cycle();
        helper.assertTrue(moved == 12 && crucible.total() == 0, "перелито " + moved + ", осталось " + crucible.total());
        helper.assertTrue(jar.amount() == 12 && e("ignis").equals(jar.essence()), "в банке " + jar.amount());
        helper.assertTrue(siphon.cycle() == 0 && siphon.status() == arcanum.logistics.SiphonBlockEntity.Status.EMPTY, "пустой тигель");
        helper.succeed();
    }

    /** Матрица во время ритуала тянет недостающие эссенции с силой 64: трубка берёт из обычной банки и несёт в Матрицу. */
    @GameTest(template = "empty")
    public static void altarPullsThroughTubes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var matrix = buildAltar(helper, 3);
        BlockPos matrixPos = helper.absolutePos(ALTAR_CENTER.above(2));
        var holder = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/starsilver_cap"))).findFirst().orElseThrow();
        helper.assertTrue(matrix.suction(net.minecraft.core.Direction.EAST).isEmpty(), "Матрица без ритуала не тянет");
        pedestal(helper, ALTAR_CENTER).setItem(new ItemStack(Reg.GOLD_CAP.get()));
        pedestal(helper, ALTAR_CENTER.west(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));
        pedestal(helper, ALTAR_CENTER.east(2)).setItem(new ItemStack(Reg.STARSILVER_INGOT.get()));
        matrix.begin(holder, null, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        helper.assertTrue(matrix.suction(net.minecraft.core.Direction.EAST).getOrDefault("arcanum:magia", 0) == 64, "тяга Матрицы к Магии");
        var jar = jarAt(helper, new BlockPos(4, 3, 2), "magia", 20, null);
        var tube = tubes(helper, Reg.TUBE.get(), new BlockPos(3, 3, 2));
        run(40, tube);
        helper.assertTrue(!matrix.need().map().containsKey(e("magia")) && jar.amount() == 12,
                "Магия должна прийти по трубке: банка " + jar.amount() + ", нужно ещё " + matrix.need().map());
        helper.succeed();
    }

    /** На обычном тикере: трубки переносят, без дела засыпают и просыпаются, когда в банке-источнике появилась эссенция. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void sleepingTubesWakeUp(GameTestHelper helper) {
        var source = jarAt(helper, new BlockPos(0, 1, 2), "ignis", 8, null);
        var labeled = jarAt(helper, new BlockPos(3, 1, 2), null, 0, "ignis");
        var line = tubes(helper, Reg.TUBE.get(), new BlockPos(1, 1, 2), new BlockPos(2, 1, 2));
        helper.runAfterDelay(200, () -> {
            helper.assertTrue(labeled.amount() == 8, "за 10 секунд перенесено " + labeled.amount());
            helper.assertTrue(!line.get(0).awake() && !line.get(1).awake(), "трубки без дела должны заснуть");
            source.insert(e("ignis"), 5, false);
        });
        helper.runAfterDelay(400, () -> {
            helper.assertTrue(labeled.amount() == 13, "трубки не проснулись: " + labeled.amount());
            helper.succeed();
        });
    }

    // ---------- Помутнение (веха 0.6, раздел 14) ----------

    /** Временное убывает раз в 5 минут, «Ясный разум» снимает 5 липкого, требование warp открывает запись. */
    @GameTest(template = "empty")
    public static void warpLayersDecayAndCure(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL); // в творческом склянка не возвращается
        var w = arcanum.warp.Warp.of(player);
        var entry = ResearchManager.serverEntries().get(e("basics/warp"));
        helper.assertTrue(entry != null && !arcanum.research.ResearchLogic.stageMet(entry, PlayerKnowledge.of(player), player),
                "запись «Помутнение» открыта без Помутнения");
        arcanum.warp.Warp.add(player, arcanum.warp.Warp.Layer.TEMPORARY, 2);
        arcanum.warp.Warp.add(player, arcanum.warp.Warp.Layer.STICKY, 7);
        helper.assertTrue(w.total() == 9 && arcanum.research.ResearchLogic.stageMet(entry, PlayerKnowledge.of(player), player),
                "слои или требование warp: " + w.total());
        for (int i = 0; i < arcanum.warp.logic.WarpMath.TEMPORARY_DECAY_SECONDS; i++) arcanum.warp.Warp.tickSecond(player);
        helper.assertTrue(w.temporary == 1, "за 5 минут временное должно убыть на 1: " + w.temporary);
        for (int i = 0; i < arcanum.warp.logic.WarpMath.TEMPORARY_DECAY_SECONDS; i++) arcanum.warp.Warp.tickSecond(player);
        helper.assertTrue(w.temporary == 0 && w.sticky == 7, "липкое само не уходит: " + w.temporary + " / " + w.sticky);
        ItemStack left = Reg.CLEAR_MIND.get().finishUsingItem(new ItemStack(Reg.CLEAR_MIND.get()), helper.getLevel(), player);
        helper.assertTrue(w.sticky == 2 && left.is(Items.GLASS_BOTTLE), "зелье: липкое " + w.sticky + ", осталось " + left);
        Reg.CLEAR_MIND.get().finishUsingItem(new ItemStack(Reg.CLEAR_MIND.get()), helper.getLevel(), player);
        helper.assertTrue(w.sticky == 0, "ниже нуля не опускается: " + w.sticky);
        helper.succeed();
    }

    /** События: голод разума, озарение, ярость дают свои эффекты; шёпот, тень и видение не падают. */
    @GameTest(template = "empty")
    public static void warpEventsApply(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.MIND_HUNGER);
        helper.assertTrue(player.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS)
                && player.hasEffect(net.minecraft.world.effect.MobEffects.HUNGER), "голод разума — слабость и голод");
        int before = PlayerKnowledge.of(player).points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN);
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.INSIGHT);
        int gained = PlayerKnowledge.of(player).points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN) - before;
        helper.assertTrue(gained >= 1 && gained <= 3, "озарение — 1…3 Запретного знания: " + gained);
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.BLIND_RAGE);
        helper.assertTrue(player.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST), "ярость — сила");
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.WHISPER);
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.FALSE_SHADOW);
        arcanum.warp.Warp.apply(player, arcanum.warp.logic.WarpMath.Event.VISION);
        helper.assertTrue(player.hasEffect(net.minecraft.world.effect.MobEffects.CONFUSION), "видение мутит экран");
        helper.succeed();
    }

    /** 8.4: до тира 2 пустой посох просто молчит; с тира 2 досасывает из ауры (0.2 Скверны за единицу), при пустой ауре — откат. */
    @GameTest(template = "empty")
    public static void sigilDrawsAuraOrBacklashes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        BlockPos pos = player.blockPosition();
        ItemStack staff = staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:aqua", 0f, StaffParts.Sigil.SPARK);
        float cost = StaffItem.data(staff).cost(StaffParts.Sigil.SPARK);
        float origEther = ChunkAura.get(level, pos).ether(), origCorruption = ChunkAura.get(level, pos).corruption();

        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(0f));
        helper.assertTrue(!Casting.cast(player, staff) && arcanum.warp.Warp.of(player).total() == 0, "до тира 2 — ни подсоса, ни отката");
        PlayerKnowledge.of(player).doneEntries.add(e("basics/adept"));
        helper.assertTrue(!Casting.cast(player, staff), "без эфира в ауре печать должна сорваться");
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == 1, "откат — 1 временное Помутнение");

        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(50f).withCorruption(0f));
        helper.assertTrue(Casting.cast(player, staff), "с эфиром в ауре печать срабатывает");
        float ether = ChunkAura.get(level, pos).ether(), corruption = ChunkAura.get(level, pos).corruption();
        helper.assertTrue(Math.abs(ether - (50f - cost)) < 1e-3, "аура должна отдать " + cost + ": " + ether);
        helper.assertTrue(Math.abs(corruption - cost * 0.2f * Config.CORRUPTION_MULTIPLIER.get()) < 1e-3, "Скверна 0.2 за единицу: " + corruption);
        helper.assertTrue(StaffItem.data(staff).ether() == 0f && arcanum.warp.Warp.of(player).temporary == 1, "посох пуст, отката нет");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(origEther).withCorruption(origCorruption));
        helper.succeed();
    }

    /** Сбой «Видение» даёт +2 временного ближайшему игроку; крафт кристалла Скверны — +1 липкого, другого кристалла — ничего. */
    @GameTest(template = "empty")
    public static void ritualVisionAndForbiddenCraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var matrix = buildAltar(helper, 0);
        BlockPos matrixPos = helper.absolutePos(ALTAR_CENTER.above(2));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(matrixPos.getCenter());
        matrix.fail(arcanum.ritual.logic.AltarMath.Failure.VISION, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == 2, "видение ритуала: " + arcanum.warp.Warp.of(player).temporary);

        arcanum.warp.Warp.crafted(player, EssenceCrystalItem.of(e("ignis")));
        helper.assertTrue(arcanum.warp.Warp.of(player).sticky == 0, "кристалл Пламени не запретный");
        arcanum.warp.Warp.crafted(player, EssenceCrystalItem.of(e("corruptio")));
        helper.assertTrue(arcanum.warp.Warp.of(player).sticky == 1, "кристалл Скверны — +1 липкого");
        helper.succeed();
    }

    // ---------- Плетение (веха 0.5, раздел 6) ----------

    /** Игрок, знающий все эссенции, у которого открыты родители записи «Сифон», рядом со Столом исследователя. */
    private static ServerPlayer weaver(GameTestHelper helper, BlockPos tableRel) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(tableRel).getCenter().add(1, 0, 0));
        PlayerKnowledge k = PlayerKnowledge.of(player);
        for (String id : Essences.tree(helper.getLevel().registryAccess()).ids()) k.knownEssences.add(ResourceLocation.parse(id));
        k.doneEntries.add(e("alchemy/distillation"));
        k.doneEntries.add(e("alchemy/essence_tubes"));
        helper.setBlock(tableRel, Reg.RESEARCH_TABLE.get());
        return player;
    }

    /** Решение стола проходит проверку сервера: записан «weave», потрачены пергамент и чернила, изящество даёт Теорию. */
    @GameTest(template = "empty")
    public static void weavingSolvesAndRewards(GameTestHelper helper) {
        BlockPos tableRel = new BlockPos(2, 1, 2);
        ServerPlayer player = weaver(helper, tableRel);
        BlockPos tablePos = helper.absolutePos(tableRel);
        var table = (arcanum.weave.ResearchTableBlockEntity) helper.getBlockEntity(tableRel);
        table.set(new ItemStack(Reg.PARCHMENT.get(), 2), new ItemStack(Reg.QUILL.get()));
        PlayerKnowledge k = PlayerKnowledge.of(player);
        ResourceLocation siphon = e("alchemy/siphon");
        var spec = arcanum.weave.Weaving.pending(player, siphon);
        helper.assertTrue(spec != null && spec.radius() == 3 && spec.anchors().equals(List.of(e("aqua"), e("metallum"))),
                "требование weave записи «Сифон»: " + spec);
        var g = arcanum.weave.WeaveData.graph(helper.getLevel().registryAccess());
        var field = arcanum.weave.Weaving.field(player, spec, g);
        helper.assertTrue(field != null && !field.solution.isEmpty(), "поле не построилось");
        var entry = ResearchManager.serverEntries().get(siphon);
        helper.assertTrue(!arcanum.research.ResearchLogic.stageMet(entry, k, player), "до Плетения требование не выполнено");
        int theory = k.points(e("alchemy"), PlayerKnowledge.THEORY);

        arcanum.weave.Weaving.action(player, arcanum.core.Net.WeaveAction.FINISH, tablePos, siphon, arcanum.weave.WeaveData.placed(field.solution, g));
        helper.assertTrue(k.weavesSolved.contains(spec.key()), "решение стола не принято");
        helper.assertTrue(k.isDone(siphon) || arcanum.research.ResearchLogic.stageMet(entry, k, player), "требование weave не засчитано");
        helper.assertTrue(table.parchment().getCount() == 1 && table.quill().getDamageValue() == field.solution.size(),
                "пергамент " + table.parchment().getCount() + ", чернил потрачено " + table.quill().getDamageValue());
        helper.assertTrue(k.points(e("alchemy"), PlayerKnowledge.THEORY) == theory + 1, "изящное решение — +1 Теория");
        helper.assertTrue(arcanum.weave.Weaving.pending(player, siphon) == null, "решённое Плетение больше не предлагается");
        helper.succeed();
    }

    /** Сервер не верит клиенту: выкладка на якорь и неизвестная эссенция отклоняются даром; незамкнутая сеть сжигает пергамент и даёт новое поле. */
    @GameTest(template = "empty")
    public static void weavingRejectsBadInput(GameTestHelper helper) {
        BlockPos tableRel = new BlockPos(2, 1, 2);
        ServerPlayer player = weaver(helper, tableRel);
        BlockPos tablePos = helper.absolutePos(tableRel);
        var table = (arcanum.weave.ResearchTableBlockEntity) helper.getBlockEntity(tableRel);
        PlayerKnowledge k = PlayerKnowledge.of(player);
        ResourceLocation siphon = e("alchemy/siphon");
        var spec = arcanum.weave.Weaving.pending(player, siphon);
        var g = arcanum.weave.WeaveData.graph(helper.getLevel().registryAccess());
        var field = arcanum.weave.Weaving.field(player, spec, g);
        int finish = arcanum.core.Net.WeaveAction.FINISH;

        // Без пергамента ничего не тратится и не решается.
        arcanum.weave.Weaving.action(player, finish, tablePos, siphon, arcanum.weave.WeaveData.placed(field.solution, g));
        helper.assertTrue(!k.weavesSolved.contains(spec.key()), "без пергамента решать нельзя");
        table.set(new ItemStack(Reg.PARCHMENT.get(), 3), new ItemStack(Reg.QUILL.get()));

        Map<Integer, Integer> onAnchor = new java.util.HashMap<>(field.solution);
        onAnchor.put(field.anchorCells[0], g.index("arcanum:ignis"));
        arcanum.weave.Weaving.action(player, finish, tablePos, siphon, arcanum.weave.WeaveData.placed(onAnchor, g));
        helper.assertTrue(!k.weavesSolved.contains(spec.key()) && table.parchment().getCount() == 3, "выкладка на якорь должна отклоняться даром");

        k.knownEssences.clear();
        k.knownEssences.add(e("aqua"));
        arcanum.weave.Weaving.action(player, finish, tablePos, siphon, arcanum.weave.WeaveData.placed(field.solution, g));
        helper.assertTrue(!k.weavesSolved.contains(spec.key()) && table.parchment().getCount() == 3, "непостигнутые эссенции класть нельзя");
        for (String id : Essences.tree(helper.getLevel().registryAccess()).ids()) k.knownEssences.add(ResourceLocation.parse(id));

        // Подсказка стоит 1 Теорию; без Теории — отказ.
        k.addPoints(e("alchemy"), PlayerKnowledge.THEORY, -k.points(e("alchemy"), PlayerKnowledge.THEORY));
        arcanum.weave.Weaving.action(player, arcanum.core.Net.WeaveAction.HINT, tablePos, siphon, arcanum.weave.WeaveData.placed(Map.of(), g));
        k.addPoints(e("alchemy"), PlayerKnowledge.THEORY, 1);
        arcanum.weave.Weaving.action(player, arcanum.core.Net.WeaveAction.HINT, tablePos, siphon, arcanum.weave.WeaveData.placed(Map.of(), g));
        helper.assertTrue(k.points(e("alchemy"), PlayerKnowledge.THEORY) == 0, "подсказка должна стоить 1 Теорию");

        long seedBefore = field.seed;
        arcanum.weave.Weaving.action(player, finish, tablePos, siphon, arcanum.weave.WeaveData.placed(Map.of(), g));
        helper.assertTrue(!k.weavesSolved.contains(spec.key()) && table.parchment().getCount() == 2, "незамкнутая сеть сжигает пергамент");
        helper.assertTrue(k.weaveAttempts.getOrDefault(spec.key(), 0) == 1, "попытка не засчитана");
        var next = arcanum.weave.Weaving.field(player, spec, g);
        helper.assertTrue(next != null && next.seed != seedBefore, "новая попытка — новое поле");
        helper.succeed();
    }

    // ---------- Наложение свойств (11.5) ----------

    private static boolean hasModifier(ItemStack stack, ResourceLocation id, double amount) {
        for (var e : stack.getAttributeModifiers().modifiers()) {
            if (e.modifier().id().equals(id) && Math.abs(e.modifier().amount() - amount) < 1e-6) return true;
        }
        return false;
    }

    /** Рецепт «Эфирной заточки»: любой меч + два кристалла Оружия + слиток → тот же меч со свойством; дважды — нельзя. */
    @GameTest(template = "empty")
    public static void infusionRecipeAddsProperty(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var edge = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/aether_edge"))).findFirst().orElseThrow();
        ItemStack telum = EssenceCrystalItem.of(e("telum"));
        List<ItemStack> outer = List.of(telum.copy(), new ItemStack(Reg.STARSILVER_INGOT.get()), telum.copy());
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(5);
        var input = new arcanum.ritual.AltarRecipe.Input(sword, outer);
        helper.assertTrue(edge.value().matches(input, level), "меч и кристаллы Оружия должны подходить");
        helper.assertTrue(!edge.value().matches(new arcanum.ritual.AltarRecipe.Input(sword,
                List.of(EssenceCrystalItem.of(e("ignis")), new ItemStack(Reg.STARSILVER_INGOT.get()), telum.copy())), level), "кристалл Пламени — не Оружия");
        ItemStack out = edge.value().assemble(input, level.registryAccess());
        helper.assertTrue(out.is(Items.DIAMOND_SWORD) && out.getDamageValue() == 5, "результат — тот же меч: " + out);
        helper.assertTrue(arcanum.infusion.InfusionData.has(out, arcanum.infusion.Infusion.AETHER_EDGE)
                && Boolean.TRUE.equals(out.get(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE)), "нет свойства или блеска");
        helper.assertTrue(hasModifier(out, e("aether_edge"), arcanum.infusion.Infusion.EDGE_DAMAGE), "нет +2 урона");
        helper.assertTrue(!hasModifier(sword, e("aether_edge"), arcanum.infusion.Infusion.EDGE_DAMAGE), "у обычного меча модификатора быть не должно");
        helper.assertTrue(!edge.value().matches(new arcanum.ritual.AltarRecipe.Input(out, outer), level), "второй раз то же свойство не ложится");
        helper.assertTrue(!edge.value().matches(new arcanum.ritual.AltarRecipe.Input(new ItemStack(Items.IRON_PICKAXE), outer), level), "кирка — не меч");

        var warding = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/warding"))).findFirst().orElseThrow();
        ItemStack tutela = EssenceCrystalItem.of(e("tutela"));
        ItemStack chest = warding.value().assemble(new arcanum.ritual.AltarRecipe.Input(new ItemStack(Items.IRON_CHESTPLATE),
                List.of(tutela, tutela.copy(), new ItemStack(Reg.STARSILVER_INGOT.get()))), level.registryAccess());
        helper.assertTrue(hasModifier(chest, e("warding_chest"), arcanum.infusion.Infusion.WARDING_ARMOR), "вязь нагрудника — +1 брони в слоте груди");
        helper.assertTrue(!warding.value().examples().isEmpty(), "JEI и журнал показывают примеры результата");

        // Матрица показывает в превью именно предмет с центра со свойством.
        var matrix = buildAltar(helper, 3);
        pedestal(helper, ALTAR_CENTER).setItem(sword.copy());
        matrix.begin(edge, null, arcanum.ritual.AltarStructure.scan(level, helper.absolutePos(ALTAR_CENTER.above(2))));
        helper.assertTrue(matrix.preview().is(Items.DIAMOND_SWORD) && arcanum.infusion.InfusionData.has(matrix.preview(), arcanum.infusion.Infusion.AETHER_EDGE),
                "превью ритуала: " + matrix.preview());
        // Иначе запущенный ритуал тянул бы Магию из банок соседних тестов (радиус 12).
        helper.setBlock(ALTAR_CENTER.above(2), Blocks.AIR);
        helper.succeed();
    }

    /** Неутомимый инструмент чинится на 1 за 1 эфир чанка; без свойства и без эфира — нет. */
    @GameTest(template = "empty")
    public static void infusedToolsMendFromEther(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        BlockPos pos = player.blockPosition();
        float origEther = ChunkAura.get(level, pos).ether();
        ItemStack tireless = arcanum.infusion.InfusionData.infuse(new ItemStack(Items.IRON_PICKAXE), arcanum.infusion.Infusion.TIRELESS);
        tireless.setDamageValue(10);
        ItemStack plain = new ItemStack(Items.IRON_PICKAXE);
        plain.setDamageValue(10);
        player.getInventory().clearContent();
        player.getInventory().setItem(0, tireless);
        player.getInventory().setItem(1, plain);

        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(50f));
        int repaired = arcanum.infusion.Infusions.repairTick(player);
        helper.assertTrue(repaired == 1 && player.getInventory().getItem(0).getDamageValue() == 9, "неутомимая кирка должна починиться на 1");
        helper.assertTrue(player.getInventory().getItem(1).getDamageValue() == 10, "обычная кирка не чинится");
        helper.assertTrue(Math.abs(ChunkAura.get(level, pos).ether() - 49f) < 1e-3, "починка стоит 1 эфир");

        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(0f));
        helper.assertTrue(arcanum.infusion.Infusions.repairTick(player) == 0 && player.getInventory().getItem(0).getDamageValue() == 9,
                "в пустом чанке не чинится");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(origEther));
        helper.succeed();
    }

    // ---------- Порченые мобы (13.4) ----------

    /** Корова становится порченым зверем с 15 здоровья (10 × 1.5); названная корова не трогается; смерть зверя — Скверна в чанк. */
    @GameTest(template = "empty")
    public static void beastFromAnimalAndBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var cow = helper.spawn(net.minecraft.world.entity.EntityType.COW, new BlockPos(1, 1, 1));
        var named = helper.spawn(net.minecraft.world.entity.EntityType.COW, new BlockPos(3, 1, 3));
        named.setCustomName(net.minecraft.network.chat.Component.literal("Бурёнка"));
        var beast = arcanum.mob.CorruptedMobs.convert(level, cow);
        helper.assertTrue(beast != null && !cow.isAlive() && Math.abs(beast.getMaxHealth() - 15f) < 1e-3, "корова → зверь с 15 здоровья: " + beast);
        arcanum.mob.CorruptedMobs.corruptAnimal(level, level.getChunkAt(named.blockPosition()), level.random);
        helper.assertTrue(named.isAlive(), "названных животных Скверна не трогает");
        BlockPos pos = beast.blockPosition();
        float before = ChunkAura.get(level, pos).corruption();
        beast.kill();
        float after = ChunkAura.get(level, pos).corruption();
        helper.assertTrue(after - before >= arcanum.mob.CorruptedBeast.CORRUPTION_ON_DEATH * Config.CORRUPTION_MULTIPLIER.get() - 1e-3,
                "смерть зверя должна дать Скверну: " + (after - before));
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withCorruption(before));
        named.discard();
        helper.succeed();
    }

    /** Удар Шепчущего — +1 временное Помутнение; ползучая слизь портит траву под собой и делится на две маленькие. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void whispererAndSlime(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        // Удар — после защиты нового игрока (60 тиков); на мирной сложности мобы урона не наносят.
        helper.runAfterDelay(70, () -> {
            var whisperer = helper.spawn(Reg.WHISPERER.get(), new BlockPos(2, 1, 3));
            boolean hit = whisperer.doHurtTarget(player);
            int warp = arcanum.warp.Warp.of(player).temporary;
            whisperer.discard();
            if (level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                helper.assertTrue(hit, "удар не прошёл");
                helper.assertTrue(warp == arcanum.mob.Whisperer.WARP_PER_HIT, "удар Шепчущего — временное Помутнение: " + warp);
            } else {
                helper.assertTrue(!hit && warp == 0, "без урона нет и Помутнения");
            }
            helper.succeed();
        });

        helper.setBlock(new BlockPos(0, 0, 0), Blocks.GRASS_BLOCK);
        var slime = (arcanum.mob.CreepingSlime) arcanum.mob.CorruptedMobs.spawn(level, Reg.CREEPING_SLIME.get(),
                helper.absolutePos(new BlockPos(0, 1, 0)).getBottomCenter(), 2);
        helper.assertTrue(slime != null && slime.getSize() == 2, "слизь размера 2 не появилась");
        helper.assertTrue(slime.corruptBelow(), "слизь должна испортить траву под собой");
        helper.assertBlockPresent(Reg.CORRUPTED_GRASS.get(), new BlockPos(0, 0, 0));
        slime.setHealth(0);
        slime.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        var small = level.getEntitiesOfClass(arcanum.mob.CreepingSlime.class, new net.minecraft.world.phys.AABB(slime.blockPosition()).inflate(3),
                s -> s.isAlive() && s.getSize() == 1);
        helper.assertTrue(small.size() >= 2, "слизь размера 2 должна разделиться на маленькие: " + small.size());
        small.forEach(net.minecraft.world.entity.Entity::discard);
    }

    /** Сбой «Призыв» приводит порченого моба; «Явление» уважает doMobSpawning (14.4). */
    @GameTest(template = "empty")
    public static void summonAndApparitionSpawnCorruptedMobs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean peaceful = level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL;
        ArcanumMod.LOG.info("Arcanum gametest: difficulty {}, doMobSpawning {}", level.getDifficulty(), level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING));
        var matrix = buildAltar(helper, 0);
        BlockPos matrixPos = helper.absolutePos(ALTAR_CENTER.above(2));
        var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE, e("corrupted_mobs"));
        var box = new net.minecraft.world.phys.AABB(matrixPos).inflate(6);
        int before = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box, m -> m.getType().is(tag)).size();
        matrix.fail(arcanum.ritual.logic.AltarMath.Failure.SUMMON, arcanum.ritual.AltarStructure.scan(level, matrixPos));
        var summoned = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box, m -> m.getType().is(tag));
        helper.assertTrue(peaceful || summoned.size() > before, "«Призыв» должен привести порченого моба");
        summoned.forEach(net.minecraft.world.entity.Entity::discard);

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        var rule = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean original = rule.get();
        rule.set(false, level.getServer());
        helper.assertTrue(arcanum.mob.CorruptedMobs.apparition(player) == null, "при doMobSpawning=false «Явление» не спавнит");
        rule.set(true, level.getServer());
        var w = arcanum.mob.CorruptedMobs.apparition(player);
        rule.set(original, level.getServer());
        helper.assertTrue(peaceful || (w != null && w.distanceTo(player) <= 12), "«Явление» — Шепчущий рядом с игроком: " + w);
        if (w != null) w.discard();
        helper.setBlock(ALTAR_CENTER.above(2), Blocks.AIR);
        helper.succeed();
    }

    // ---------- «Прорыв» (13.2): Пустошь Скверны, «Рана», «Пульс», Опухоль ----------

    /** Прорыв делает чанк Пустошью от поверхности (пещеры не трогает); очищенный чанк получает свой биом обратно. */
    @GameTest(template = "empty")
    public static void breachWastelandAndRestore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LevelChunk chunk = level.getChunkAt(helper.absolutePos(BlockPos.ZERO));
        var cp = chunk.getPos();
        int qx = (cp.getMinBlockX() >> 2) + 2, qz = (cp.getMinBlockZ() >> 2) + 2;
        // Под Пустошью (16 блоков от поверхности) — своя земля; в плоском тестовом мире под ней может не быть ничего.
        int surface = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 8, 8);
        int deepQ = ((surface - arcanum.aura.Breach.DEPTH) >> 2) - 1;
        boolean hasDeep = deepQ >= (level.getMinBuildHeight() >> 2);
        var deepBefore = chunk.getNoiseBiome(qx, deepQ, qz);
        helper.assertTrue(!arcanum.aura.Breach.isWasteland(chunk), "чанк уже Пустошь до Прорыва");
        arcanum.aura.Breach.tickChunk(level, chunk, arcanum.aura.logic.CorruptionMath.Stage.BREACH, 0);
        helper.assertTrue(arcanum.aura.Breach.isWasteland(chunk), "Прорыв должен сделать чанк Пустошью");
        helper.assertTrue(!hasDeep || chunk.getNoiseBiome(qx, deepQ, qz).equals(deepBefore), "глубоко под землёй биом не меняется");
        arcanum.aura.Breach.tickChunk(level, chunk, arcanum.aura.logic.CorruptionMath.Stage.POLLUTED, 0);
        helper.assertTrue(arcanum.aura.Breach.isWasteland(chunk), "загрязнённый чанк остаётся Пустошью");
        arcanum.aura.Breach.tickChunk(level, chunk, arcanum.aura.logic.CorruptionMath.Stage.CLEAN, 0);
        helper.assertTrue(!arcanum.aura.Breach.isWasteland(chunk), "очищенный чанк должен вернуть свой биом");
        helper.succeed();
    }

    /** «Рана» — Скверна соседей ×1.5 (пустых не трогает); «Пульс» уважает doMobSpawning и выращивает Опухоль, а та — слизь. */
    @GameTest(template = "empty")
    public static void breachWoundAndPulse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LevelChunk chunk = level.getChunkAt(helper.absolutePos(BlockPos.ZERO));
        var cp = chunk.getPos();
        LevelChunk east = level.getChunk(cp.x + 1, cp.z), west = level.getChunk(cp.x - 1, cp.z);
        float origE = ChunkAura.get(level, east).corruption(), origW = ChunkAura.get(level, west).corruption();
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(10f));
        ChunkAura.set(west, ChunkAura.get(level, west).withCorruption(0f));
        arcanum.aura.Breach.wound(level, chunk);
        helper.assertTrue(Math.abs(ChunkAura.get(level, east).corruption() - 15f) < 1e-3, "Рана: 10 → 15, а стало " + ChunkAura.get(level, east).corruption());
        helper.assertTrue(ChunkAura.get(level, west).corruption() == 0f, "чистый сосед остаётся чистым");
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(origE));
        ChunkAura.set(west, ChunkAura.get(level, west).withCorruption(origW));

        var rule = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean original = rule.get();
        rule.set(false, level.getServer());
        helper.assertTrue(arcanum.aura.Breach.pulse(level, chunk) == 0, "при doMobSpawning=false Пульс никого не выпускает");
        rule.set(true, level.getServer());
        int spawned = arcanum.aura.Breach.pulse(level, chunk);
        rule.set(original, level.getServer());
        var box = new net.minecraft.world.phys.AABB(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(),
                cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        var tumors = level.getEntitiesOfClass(arcanum.mob.Tumor.class, box);
        helper.assertTrue(spawned >= 2 && tumors.size() == 1, "Пульс: мобов " + spawned + ", опухолей " + tumors.size());
        var tumor = tumors.get(0);
        helper.assertTrue(!tumor.isPushable() && tumor.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE) >= 1,
                "Опухоль должна быть неподвижной");
        level.getEntitiesOfClass(arcanum.mob.CreepingSlime.class, box).forEach(net.minecraft.world.entity.Entity::discard);
        helper.assertTrue(tumor.spawnSlime(level) != null, "Опухоль должна выпускать слизь");
        level.getEntitiesOfClass(arcanum.mob.CreepingSlime.class, box).forEach(net.minecraft.world.entity.Entity::discard);
        tumor.discard();
        helper.succeed();
    }

    // ---------- Тир 3: Безмолвный узел, Безмолвие, Ядро узла, Ритуал Очищения ----------

    private static AuraNode node(ServerLevel level, BlockPos at, NodeType type) {
        AuraNode n = AuraNode.create(level, type, NodeType.Brightness.NORMAL, level.random);
        n.moveTo(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        level.addFreshEntity(n);
        return n;
    }

    /** Безмолвный узел гасит посохи и даёт пыль; Безмолвный меч разрушает обычный узел и даёт Ядро, тусклый — без ядра. */
    @GameTest(template = "empty")
    public static void silentNodeAndNodeCore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        var silent = node(level, helper.absolutePos(new BlockPos(0, 2, 0)), NodeType.SILENT);
        helper.assertTrue(silent.stock().isEmpty(), "у Безмолвного узла нет эссенций");
        ItemStack staff = staff(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 25f, StaffParts.Sigil.SPARK);
        helper.assertTrue(!Casting.cast(player, staff) && StaffItem.data(staff).ether() == 25f, "рядом с Безмолвным узлом посох молчит");
        silent.struck(player);
        var box = new net.minecraft.world.phys.AABB(silent.blockPosition()).inflate(3);
        helper.assertTrue(!level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box,
                i -> i.getItem().is(Reg.SILENT_DUST.get())).isEmpty(), "от Безмолвного узла должна отколоться пыль");
        silent.discard();

        var ordinary = node(level, helper.absolutePos(new BlockPos(4, 2, 4)), NodeType.ORDINARY);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        ordinary.struck(player);
        helper.assertTrue(ordinary.isAlive(), "обычный меч узлу ничего не делает");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                arcanum.infusion.InfusionData.infuse(new ItemStack(Items.IRON_SWORD), arcanum.infusion.Infusion.SILENCE));
        ordinary.struck(player);
        var box2 = new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(4, 2, 4))).inflate(3);
        helper.assertTrue(!ordinary.isAlive() && !level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box2,
                i -> i.getItem().is(Reg.NODE_CORE.get())).isEmpty(), "Безмолвный меч должен разрушить узел и дать Ядро");
        var dim = node(level, helper.absolutePos(new BlockPos(0, 2, 4)), NodeType.DIM);
        dim.struck(player);
        var box3 = new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(0, 2, 4))).inflate(1.5);
        helper.assertTrue(!dim.isAlive() && level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box3,
                i -> i.getItem().is(Reg.NODE_CORE.get())).isEmpty(), "тусклый узел рассыпается без ядра");
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8))
                .forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Ядро узла — сердечник посоха: посох сам берёт 1 эфир в секунду из ауры, даже не в руке. */
    @GameTest(template = "empty")
    public static void nodeCoreChargesStaff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ItemStack> grid = new java.util.ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        grid.set(1, new ItemStack(Reg.COPPER_CAP.get()));
        grid.set(4, new ItemStack(Reg.NODE_CORE.get()));
        grid.set(7, new ItemStack(Reg.OAK_SHAFT.get()));
        ItemStack staff = RunicCrafting.assembleStaff(grid);
        helper.assertTrue(!staff.isEmpty() && StaffItem.data(staff).nodeCore(), "посох с Ядром узла не собирается");
        BlockPos pos = helper.absolutePos(new BlockPos(2, 1, 2));
        float before = ChunkAura.get(level, pos).ether();
        float got = StaffItem.charge(level, pos, staff, 1f, false);
        helper.assertTrue(Math.abs(got - StaffParts.NODE_CORE_CHARGE) < 1e-4 && Math.abs(StaffItem.data(staff).ether() - 1f) < 1e-4,
                "за секунду не в руке — 1 эфир: " + got);
        helper.assertTrue(Math.abs(ChunkAura.get(level, pos).ether() - (before - 1f)) < 1e-3, "эфир берётся из ауры чанка");
        helper.succeed();
    }

    /** Ритуал Очищения: рецепт узнаёт Ядро и компоненты и ничего не создаёт; очищение −70 % в 3×3 и возвращает биом Пустоши. */
    @GameTest(template = "empty")
    public static void purificationRitual(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var purification = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/purification"))).findFirst().orElseThrow().value();
        ItemStack salt = new ItemStack(Reg.PURIFYING_SALT.get()), flower = new ItemStack(Reg.PURITY_FLOWER_ITEM.get());
        var input = new arcanum.ritual.AltarRecipe.Input(new ItemStack(Reg.NODE_CORE.get()),
                List.of(salt, flower, salt.copy(), salt.copy(), flower.copy(), salt.copy()));
        helper.assertTrue(purification.matches(input, level), "Ядро, 4 соли и 2 цветка должны подходить");
        helper.assertTrue(purification.assemble(input, level.registryAccess()).isEmpty() && purification.effect().isPresent(),
                "Очищение ничего не создаёт — Ядро сгорает");

        BlockPos center = helper.absolutePos(new BlockPos(2, 1, 2));
        LevelChunk chunk = level.getChunkAt(center);
        LevelChunk east = level.getChunk(chunk.getPos().x + 1, chunk.getPos().z);
        float origC = ChunkAura.get(level, chunk).corruption(), origE = ChunkAura.get(level, east).corruption();
        ChunkAura.set(chunk, ChunkAura.get(level, chunk).withCorruption(100f));
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(50f));
        arcanum.aura.Breach.convert(level, chunk);
        int n = arcanum.ritual.RitualEffects.purify(level, center);
        helper.assertTrue(n == 9, "очищено чанков: " + n);
        helper.assertTrue(Math.abs(ChunkAura.get(level, chunk).corruption() - 30f) < 1e-3
                && Math.abs(ChunkAura.get(level, east).corruption() - 15f) < 1e-3, "−70 % Скверны в 3×3");
        helper.assertTrue(!arcanum.aura.Breach.isWasteland(chunk), "Пустошь должна сразу вернуть свой биом");
        ChunkAura.set(chunk, ChunkAura.get(level, chunk).withCorruption(origC));
        ChunkAura.set(east, ChunkAura.get(level, east).withCorruption(origE));
        helper.succeed();
    }

    // ---------- Големы (раздел 16, п. 4.18) ----------

    /** Каменный пол 5×5 на y=0 — големам нужно по чему ходить. */
    private static void golemFloor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
    }

    /** Голем прямо из сущности, без хозяина; зона — 2 блока, чтобы не трогал соседние тесты. */
    private static arcanum.golem.GolemEntity golem(GameTestHelper helper, arcanum.golem.GolemMaterial material,
                                                   arcanum.golem.GolemCore core, BlockPos rel) {
        BlockPos pos = helper.absolutePos(rel);
        var g = Reg.GOLEM.get().create(helper.getLevel());
        g.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        g.setup(material, core, null, pos);
        g.setZone(2);
        helper.getLevel().addFreshEntity(g);
        return g;
    }

    /**
     * Сборка (16.1): Пыль без ядра не оживляет; ядро вставляется; при полном лимите golem.maxPerPlayer оболочка не
     * оживает; потом — голем из глины с ядром Сборщика, домом на месте оболочки и записью в индексе хозяина.
     * Сохранение и загрузка ничего не теряют; разбор хозяином возвращает оболочку, ядро и груз.
     */
    @GameTest(template = "empty")
    public static void golemAssembly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var clay = arcanum.golem.GolemMaterial.CLAY;
        var harvester = arcanum.golem.GolemCore.HARVESTER;
        Block shell = Reg.GOLEM_SHELLS.get(clay).get();
        BlockPos rel = new BlockPos(2, 1, 2), pos = helper.absolutePos(rel);
        helper.setBlock(rel, shell);
        var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        ItemStack dust = new ItemStack(Reg.INSIGHT_DUST.get(), 8);
        level.getBlockState(pos).useItemOn(dust, level, player, hand, hit);
        helper.assertBlockPresent(shell, rel);
        level.getBlockState(pos).useItemOn(new ItemStack(Reg.GOLEM_CORES.get(harvester).get()), level, player, hand, hit);
        helper.assertTrue(arcanum.golem.GolemShellBlock.core(level.getBlockState(pos)) == harvester, "ядро не вставилось");

        var index = arcanum.golem.GolemIndex.get(level.getServer());
        List<java.util.UUID> fake = new java.util.ArrayList<>();
        for (int i = 0; i < Config.GOLEM_MAX_PER_PLAYER.get(); i++) {
            fake.add(java.util.UUID.randomUUID());
            index.add(player.getUUID(), fake.get(i));
        }
        level.getBlockState(pos).useItemOn(dust, level, player, hand, hit);
        helper.assertBlockPresent(shell, rel);
        fake.forEach(u -> index.remove(player.getUUID(), u));

        level.getBlockState(pos).useItemOn(dust, level, player, hand, hit);
        helper.assertBlockNotPresent(shell, rel);
        var found = level.getEntitiesOfClass(arcanum.golem.GolemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(1));
        helper.assertTrue(found.size() == 1, "должен появиться один голем: " + found.size());
        var g = found.get(0);
        helper.assertTrue(g.material() == clay && g.core() == harvester && g.home().equals(pos), "материал, ядро и дом");
        helper.assertTrue(g.getMaxHealth() == 20f && g.getArmorValue() == 2
                && Math.abs(g.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) - 0.25) < 1e-6,
                "тело глины по 16.2: 20 HP, броня 2, скорость 1.0");
        helper.assertTrue(player.getUUID().equals(g.owner()) && index.count(player.getUUID()) == 1, "голем записан на хозяина");

        g.getInventory().addItem(new ItemStack(Items.WHEAT, 5));
        var copy = Reg.GOLEM.get().create(level);
        copy.load(g.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        helper.assertTrue(copy.material() == clay && copy.core() == harvester && copy.home().equals(pos)
                && copy.getInventory().getContainerSize() == 2 && copy.getInventory().countItem(Items.WHEAT) == 5
                && player.getUUID().equals(copy.owner()), "сохранение теряет данные голема");

        g.dismantle();
        helper.assertTrue(!g.isAlive() && index.count(player.getUUID()) == 0, "разобранный голем выписывается из индекса");
        var items = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2));
        java.util.function.Predicate<net.minecraft.world.item.Item> dropped = it -> items.stream().anyMatch(e -> e.getItem().is(it));
        helper.assertTrue(dropped.test(shell.asItem()) && dropped.test(Reg.GOLEM_CORES.get(harvester).get()) && dropped.test(Items.WHEAT),
                "разбор возвращает оболочку, ядро и груз");
        items.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Сборщик: срывает спелую пшеницу, сажает семя и относит урожай в сундук у дома. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void golemHarvester(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos crop = new BlockPos(3, 1, 3), chest = new BlockPos(1, 1, 1);
        var wheat = (net.minecraft.world.level.block.CropBlock) Blocks.WHEAT;
        helper.setBlock(crop.below(), Blocks.FARMLAND);
        helper.setBlock(crop, wheat.getStateForAge(wheat.getMaxAge()));
        helper.setBlock(chest, Blocks.CHEST);
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.HARVESTER, new BlockPos(2, 1, 2));
        helper.succeedWhen(() -> {
            helper.assertBlockState(crop, s -> s.is(Blocks.WHEAT) && wheat.getAge(s) < wheat.getMaxAge(), () -> "пшеница не пересажена");
            net.minecraft.world.Container box = helper.getBlockEntity(chest);
            helper.assertTrue(box.countItem(Items.WHEAT) >= 1, "урожай не в сундуке");
            g.discard();
        });
    }

    /** Подборщик: предмет на земле в зоне — в сундук у дома. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void golemCollector(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos chest = new BlockPos(0, 1, 2);
        helper.setBlock(chest, Blocks.CHEST);
        var g = golem(helper, arcanum.golem.GolemMaterial.STRAW, arcanum.golem.GolemCore.COLLECTOR, new BlockPos(2, 1, 2));
        helper.spawnItem(Items.APPLE, 4.5f, 1.2f, 4.5f);
        helper.succeedWhen(() -> {
            net.minecraft.world.Container box = helper.getBlockEntity(chest);
            helper.assertTrue(box.countItem(Items.APPLE) == 1 && g.getInventory().isEmpty(), "яблоко не в сундуке");
            g.discard();
        });
    }

    /** Страж: убивает враждебного моба в своей зоне (эндермит — не горит днём и не прячется в камень). */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void golemGuard(GameTestHelper helper) {
        if (helper.getLevel().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) {
            helper.succeed();
            return;
        }
        golemFloor(helper);
        var g = golem(helper, arcanum.golem.GolemMaterial.IRON, arcanum.golem.GolemCore.GUARD, new BlockPos(2, 1, 1));
        var mite = helper.spawn(net.minecraft.world.entity.EntityType.ENDERMITE, new BlockPos(2, 1, 3));
        mite.setPersistenceRequired();
        helper.succeedWhen(() -> {
            helper.assertTrue(mite.isDeadOrDying(), "Страж должен убить эндермита");
            g.discard();
        });
    }

    /** Эфир (16.6): 1 единица из ауры чанка; в пустой ауре голем истощён и ходит вдвое медленнее. */
    @GameTest(template = "empty")
    public static void golemEther(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.COLLECTOR, new BlockPos(2, 1, 2));
        g.setNoAi(true);
        var speed = net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED;
        LevelChunk chunk = level.getChunkAt(g.blockPosition());
        ChunkAura orig = ChunkAura.get(level, chunk);
        ChunkAura.set(chunk, orig.withEther(0f));
        helper.assertTrue(!g.feed() && g.isDrained() && Math.abs(g.getAttributeValue(speed) - 0.125) < 1e-6,
                "в пустой ауре — истощён, скорость 50 %: " + g.getAttributeValue(speed));
        ChunkAura.set(chunk, orig.withEther(10f));
        helper.assertTrue(g.feed() && !g.isDrained() && Math.abs(g.getAttributeValue(speed) - 0.25) < 1e-6, "эфир есть — полная скорость");
        helper.assertTrue(Math.abs(ChunkAura.get(level, chunk).ether() - 9f) < 1e-4, "голем берёт ровно 1 эфир");
        ChunkAura.set(chunk, orig);
        g.discard();
        helper.succeed();
    }

    /** Тела (16.2): солома горит вдвое сильнее, по лестнице лазает только деревянный. */
    @GameTest(template = "empty")
    public static void golemBodies(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        var straw = golem(helper, arcanum.golem.GolemMaterial.STRAW, arcanum.golem.GolemCore.GUARD, new BlockPos(3, 1, 3));
        straw.setNoAi(true);
        straw.hurt(level.damageSources().inFire(), 2f);
        helper.assertTrue(Math.abs(straw.getHealth() - 6f) < 1e-3, "огонь 2 по соломе — урон 4: " + straw.getHealth());
        helper.setBlock(new BlockPos(0, 1, 1), Blocks.STONE);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.LADDER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LadderBlock.FACING, net.minecraft.core.Direction.EAST));
        var wood = golem(helper, arcanum.golem.GolemMaterial.WOOD, arcanum.golem.GolemCore.GUARD, new BlockPos(1, 1, 1));
        var clay = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.GUARD, new BlockPos(1, 1, 1));
        wood.setNoAi(true);
        clay.setNoAi(true);
        helper.assertTrue(wood.onClimbable() && !clay.onClimbable(), "по лестнице лазает только деревянный");
        straw.discard();
        wood.discard();
        clay.discard();
        helper.succeed();
    }

    /** Звёздное серебро лечится от ауры (16.2). */
    @GameTest(template = "empty", timeoutTicks = 300)
    public static void golemStarsilverRegen(GameTestHelper helper) {
        golemFloor(helper);
        var g = golem(helper, arcanum.golem.GolemMaterial.STARSILVER, arcanum.golem.GolemCore.GUARD, new BlockPos(2, 1, 2));
        g.setHealth(30f);
        helper.succeedWhen(() -> {
            helper.assertTrue(g.getHealth() > 30f, "Звёздное серебро должно лечиться от ауры");
            g.discard();
        });
    }

    // ---------- Печати-метки и Носильщик (16.4, п. 4.19) ----------

    /** Печать лицом вверх над блоком rel.below(); хозяин и цвет — канал. */
    private static arcanum.golem.GolemSealBlockEntity seal(GameTestHelper helper, arcanum.golem.SealKind kind, BlockPos rel,
                                                          java.util.UUID owner, int color) {
        helper.setBlock(rel, Reg.GOLEM_SEALS.get(kind).get().defaultBlockState()
                .setValue(arcanum.golem.GolemSealBlock.FACING, net.minecraft.core.Direction.UP)
                .setValue(arcanum.golem.GolemSealBlock.COLOR, color));
        arcanum.golem.GolemSealBlockEntity be = helper.getBlockEntity(rel);
        be.setOwner(owner);
        return be;
    }

    private static void fill(GameTestHelper helper, BlockPos chest, net.minecraft.world.item.Item item, int count) {
        net.minecraft.world.Container box = helper.getBlockEntity(chest);
        box.setItem(0, new ItemStack(item, count));
    }

    private static int count(GameTestHelper helper, BlockPos chest, net.minecraft.world.item.Item item) {
        net.minecraft.world.Container box = helper.getBlockEntity(chest);
        return box.countItem(item);
    }

    /** Индекс каналов: новая печать — у NOBODY, хозяин переносит её; краситель меняет канал; без опоры печать отпадает. */
    @GameTest(template = "empty")
    public static void sealIndex(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var index = arcanum.golem.SealIndex.get(level);
        var kind = arcanum.golem.SealKind.SEND;
        java.util.UUID owner = java.util.UUID.randomUUID();
        BlockPos chest = new BlockPos(1, 1, 1), rel = chest.above(), pos = helper.absolutePos(rel);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(rel, Reg.GOLEM_SEALS.get(kind).get().defaultBlockState()
                .setValue(arcanum.golem.GolemSealBlock.FACING, net.minecraft.core.Direction.UP));
        helper.assertTrue(index.get(arcanum.golem.SealIndex.NOBODY, 0, kind).contains(pos), "новая печать должна попасть в индекс");
        arcanum.golem.GolemSealBlockEntity be = helper.getBlockEntity(rel);
        be.setOwner(owner);
        helper.assertTrue(!index.get(arcanum.golem.SealIndex.NOBODY, 0, kind).contains(pos) && index.get(owner, 0, kind).contains(pos),
                "печать переезжает к хозяину");
        helper.assertTrue(arcanum.golem.GolemSealBlock.container(level, pos, level.getBlockState(pos)) != null, "под печатью — сундук");

        var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
        level.getBlockState(pos).useItemOn(new ItemStack(Items.RED_DYE), level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        int red = net.minecraft.world.item.DyeColor.RED.getId();
        helper.assertTrue(level.getBlockState(pos).getValue(arcanum.golem.GolemSealBlock.COLOR) == red, "краситель меняет цвет");
        helper.assertTrue(!index.get(owner, 0, kind).contains(pos) && index.get(owner, red, kind).contains(pos), "и канал в индексе");

        helper.setBlock(chest, Blocks.AIR);
        helper.assertBlockNotPresent(Reg.GOLEM_SEALS.get(kind).get(), rel);
        helper.assertTrue(index.get(owner, red, kind).isEmpty(), "отпавшая печать выписывается из индекса");
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2))
                .forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Окно печати: клик предметом кладёт образец (1 шт.), кнопки меняют число и цвет; приоритет — не больше 9. */
    @GameTest(template = "empty")
    public static void sealMenu(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.CHEST);
        var be = seal(helper, arcanum.golem.SealKind.RECEIVE, new BlockPos(1, 2, 1), player.getUUID(), 0);
        var menu = new arcanum.golem.SealMenu(1, player.getInventory(), be);
        menu.setCarried(new ItemStack(Items.APPLE, 5));
        menu.clicked(0, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(be.filter().getItem(0).is(Items.APPLE) && be.filter().getItem(0).getCount() == 1
                && menu.getCarried().getCount() == 5, "образец — копия в 1 штуку, предмет остаётся в руке");
        helper.assertTrue(be.accepts(new ItemStack(Items.APPLE)) && !be.accepts(new ItemStack(Items.STONE)), "фильтр пропускает только яблоки");
        menu.clickMenuButton(player, arcanum.golem.SealMenu.BUTTON_VALUE + 3);
        helper.assertTrue(be.value() == 9, "приоритет упирается в 9: " + be.value());
        menu.clickMenuButton(player, 4);
        helper.assertTrue(be.color() == 4, "кнопка цвета меняет канал");
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(0, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(be.filter().isEmpty() && be.accepts(new ItemStack(Items.STONE)), "пустой рукой образец убирается; пустой фильтр — всё");
        helper.succeed();
    }

    /** Посох голема: ПКМ по голему привязывает его к каналу посоха, повторно — отвязывает; Shift+ПКМ по печати берёт её канал. */
    @GameTest(template = "empty")
    public static void golemStaffBinds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        ItemStack staff = new ItemStack(Reg.GOLEM_STAFF.get());
        player.setItemInHand(hand, staff);
        var be = seal(helper, arcanum.golem.SealKind.ZONE, new BlockPos(0, 1, 0), player.getUUID(), 11);
        BlockPos pos = be.getBlockPos();
        player.setShiftKeyDown(true);
        staff.useOn(new net.minecraft.world.item.context.UseOnContext(player, hand,
                new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false)));
        player.setShiftKeyDown(false);
        helper.assertTrue(arcanum.golem.GolemStaffItem.channel(staff) == 11, "посох берёт канал печати");
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.PORTER, new BlockPos(2, 1, 2));
        g.setNoAi(true);
        staff.interactLivingEntity(player, g, hand);
        helper.assertTrue(g.channel() == 11, "голем привязан к каналу 11");
        staff.interactLivingEntity(player, g, hand);
        helper.assertTrue(g.channel() == -1, "повторно — отвязан");
        g.discard();
        helper.succeed();
    }

    /** Печати зоны канала задают рамку зоны вместо квадрата вокруг дома; без канала — снова дом. */
    @GameTest(template = "empty")
    public static void zoneSeals(GameTestHelper helper) {
        golemFloor(helper);
        java.util.UUID owner = java.util.UUID.randomUUID();
        var g = Reg.GOLEM.get().create(helper.getLevel());
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        g.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0f, 0f);
        g.setup(arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.HARVESTER, owner, home);
        g.setNoAi(true);
        helper.getLevel().addFreshEntity(g);
        seal(helper, arcanum.golem.SealKind.ZONE, new BlockPos(0, 1, 0), owner, 5);
        seal(helper, arcanum.golem.SealKind.ZONE, new BlockPos(3, 1, 4), owner, 5);
        BlockPos outside = helper.absolutePos(new BlockPos(4, 1, 4)), inside = helper.absolutePos(new BlockPos(3, 1, 4));
        helper.assertTrue(g.inZone(outside), "без канала — квадрат 21×21 вокруг дома");
        g.setChannel(5);
        var zone = g.zone();
        helper.assertTrue(g.inZone(inside) && g.inZone(helper.absolutePos(new BlockPos(0, 1, 0))) && !g.inZone(outside),
                "зона — рамка печатей: " + zone);
        helper.assertTrue(zone.minY() == home.getY() - 2 && zone.maxY() == home.getY() + 3, "по высоте −2…+3 от печатей");
        g.setChannel(-1);
        helper.assertTrue(g.inZone(outside), "отвязанный голем снова работает у дома");
        g.discard();
        helper.succeed();
    }

    /**
     * Носильщик: из сундука с печатью отправки («оставлять 2») всё лишнее — в печать приёма с высшим приоритетом
     * (5, а не 0). В сундуке отправки остаётся 2.
     */
    @GameTest(template = "empty", timeoutTicks = 800)
    public static void porterCarries(GameTestHelper helper) {
        golemFloor(helper);
        java.util.UUID owner = java.util.UUID.randomUUID();
        BlockPos from = new BlockPos(0, 1, 0), high = new BlockPos(4, 1, 4), low = new BlockPos(4, 1, 0);
        for (BlockPos c : List.of(from, high, low)) helper.setBlock(c, Blocks.CHEST);
        seal(helper, arcanum.golem.SealKind.SEND, from.above(), owner, 2).setValue(2);
        seal(helper, arcanum.golem.SealKind.RECEIVE, high.above(), owner, 2).setValue(5);
        seal(helper, arcanum.golem.SealKind.RECEIVE, low.above(), owner, 2).setValue(0);
        fill(helper, from, Items.COBBLESTONE, 10);
        var g = Reg.GOLEM.get().create(helper.getLevel());
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        g.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0f, 0f);
        g.setup(arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.PORTER, owner, home);
        g.setChannel(2);
        helper.getLevel().addFreshEntity(g);
        helper.succeedWhen(() -> {
            helper.assertTrue(count(helper, high, Items.COBBLESTONE) == 8, "в приёме с приоритетом 5 должно быть 8");
            helper.assertTrue(count(helper, from, Items.COBBLESTONE) == 2 && count(helper, low, Items.COBBLESTONE) == 0
                    && g.getInventory().isEmpty(), "отправка оставляет 2, приоритет 0 пуст");
            g.discard();
        });
    }

    /** Печать запроса: Носильщик приносит ровно недостающее (3 яблока), остальное остаётся у отправки. */
    @GameTest(template = "empty", timeoutTicks = 800)
    public static void porterRequest(GameTestHelper helper) {
        golemFloor(helper);
        java.util.UUID owner = java.util.UUID.randomUUID();
        BlockPos from = new BlockPos(0, 1, 0), to = new BlockPos(4, 1, 4);
        helper.setBlock(from, Blocks.CHEST);
        helper.setBlock(to, Blocks.CHEST);
        seal(helper, arcanum.golem.SealKind.SEND, from.above(), owner, 9);
        var req = seal(helper, arcanum.golem.SealKind.REQUEST, to.above(), owner, 9);
        req.filter().setItem(0, new ItemStack(Items.APPLE));
        req.setValue(3);
        fill(helper, from, Items.APPLE, 10);
        var g = Reg.GOLEM.get().create(helper.getLevel());
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        g.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0f, 0f);
        g.setup(arcanum.golem.GolemMaterial.STRAW, arcanum.golem.GolemCore.PORTER, owner, home);
        g.setChannel(9);
        helper.getLevel().addFreshEntity(g);
        helper.succeedWhen(() -> {
            helper.assertTrue(count(helper, to, Items.APPLE) == 3 && g.getInventory().isEmpty(), "запрос: ровно 3 яблока");
            helper.assertTrue(count(helper, from, Items.APPLE) == 7, "у отправки — 7");
            g.discard();
        });
    }

    // ---------- Дровосек, Пастух, Чистильщик, Алхимик (16.3, п. 4.20) ----------

    /** Дровосек рубит дерево целиком (3 бревна на земле с живой листвой) и сажает на пень саженец. */
    @GameTest(template = "empty_tall", timeoutTicks = 800)
    public static void golemLumberjack(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos chest = new BlockPos(0, 1, 0), base = new BlockPos(3, 1, 3);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(base.below(), Blocks.DIRT);
        for (int y = 0; y < 3; y++) helper.setBlock(base.above(y), Blocks.OAK_LOG);
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 1);
        for (BlockPos l : List.of(base.above(3), base.above(2).west(), base.above(2).east(), base.above(2).north(), base.above(2).south())) {
            helper.setBlock(l, leaves);
        }
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.LUMBERJACK, new BlockPos(1, 1, 1));
        g.getInventory().addItem(new ItemStack(Items.OAK_SAPLING));
        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.OAK_SAPLING, base);
            helper.assertBlockNotPresent(Blocks.OAK_LOG, base.above());
            int logs = count(helper, chest, Items.OAK_LOG) + g.getInventory().countItem(Items.OAK_LOG);
            helper.assertTrue(logs == 3, "брёвен у голема и в сундуке: " + logs);
            g.discard();
        });
    }

    /** Брёвна без живой листвы — не дерево: Дровосек не тронет столб из брёвен. */
    @GameTest(template = "empty")
    public static void lumberjackSparesHouses(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos base = new BlockPos(2, 1, 2);
        helper.setBlock(base.below(), Blocks.DIRT);
        helper.setBlock(base, Blocks.OAK_LOG);
        helper.setBlock(base.above(), Blocks.OAK_LOG);
        helper.setBlock(base.above(2), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
        helper.assertTrue(arcanum.golem.GolemWork.tree(helper.getLevel(), helper.absolutePos(base)).isEmpty(),
                "поставленная игроком листва не делает столб деревом");
        helper.setBlock(base.above(2), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 1));
        helper.assertTrue(arcanum.golem.GolemWork.tree(helper.getLevel(), helper.absolutePos(base)).size() == 2,
                "с живой листвой — дерево из 2 брёвен");
        helper.succeed();
    }

    /** Пастух кормит пару коров пшеницей — обе влюблены (стадо 2 меньше нормы 8). */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void shepherdBreeds(GameTestHelper helper) {
        golemFloor(helper);
        var cows = List.of(helper.spawn(net.minecraft.world.entity.EntityType.COW, new BlockPos(3, 1, 3)),
                helper.spawn(net.minecraft.world.entity.EntityType.COW, new BlockPos(3, 1, 1)));
        cows.forEach(c -> c.setNoAi(true));
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.SHEPHERD, new BlockPos(1, 1, 2));
        g.getInventory().addItem(new ItemStack(Items.WHEAT, 4));
        helper.succeedWhen(() -> {
            helper.assertTrue(cows.stream().allMatch(net.minecraft.world.entity.animal.Animal::isInLove), "обе коровы должны быть влюблены");
            helper.assertTrue(g.getInventory().countItem(Items.WHEAT) == 2, "по пшенице на корову");
            cows.forEach(net.minecraft.world.entity.Entity::discard);
            g.discard();
        });
    }

    /** Пастух с забоем при норме 2 (число печати зоны) забивает третью корову. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void shepherdCulls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        java.util.UUID owner = java.util.UUID.randomUUID();
        seal(helper, arcanum.golem.SealKind.ZONE, new BlockPos(2, 1, 2), owner, 6).setValue(2);
        for (BlockPos p : List.of(new BlockPos(0, 1, 4), new BlockPos(2, 1, 4), new BlockPos(4, 1, 4))) {
            helper.spawn(net.minecraft.world.entity.EntityType.COW, p).setNoAi(true);
        }
        var g = Reg.GOLEM.get().create(level);
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 1));
        g.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0f, 0f);
        g.setup(arcanum.golem.GolemMaterial.IRON, arcanum.golem.GolemCore.SHEPHERD, owner, home);
        g.setZone(2);
        g.setChannel(6);
        g.setCull(true);
        level.addFreshEntity(g);
        var box = new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(5, 3, 5);
        helper.succeedWhen(() -> {
            helper.assertTrue(g.herdSize() == 2, "норма стада — из печати зоны");
            var alive = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, box, net.minecraft.world.entity.LivingEntity::isAlive);
            helper.assertTrue(alive.size() == 2, "коров должно остаться 2: " + alive.size());
            alive.forEach(net.minecraft.world.entity.Entity::discard);
            level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, box,
                    e -> e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.ExperienceOrb)
                    .forEach(net.minecraft.world.entity.Entity::discard);
            g.discard();
        });
    }

    /** Чистильщик берёт соль из сундука у дома и возвращает порченую траву. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void golemCleaner(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos chest = new BlockPos(0, 1, 0), dirty = new BlockPos(3, 0, 3);
        helper.setBlock(chest, Blocks.CHEST);
        fill(helper, chest, Reg.PURIFYING_SALT.get(), 4);
        helper.setBlock(dirty, Reg.CORRUPTED_GRASS.get());
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.CLEANER, new BlockPos(1, 1, 1));
        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.GRASS_BLOCK, dirty);
            helper.assertTrue(g.getInventory().countItem(Reg.PURIFYING_SALT.get()) == 3, "одна щепоть соли на блок");
            g.discard();
        });
    }

    /** Алхимик: доливает воду из ведра со склада и бросает булыжник в закипевший тигель. */
    @GameTest(template = "empty", timeoutTicks = 900)
    public static void golemAlchemist(GameTestHelper helper) {
        golemFloor(helper);
        BlockPos chest = new BlockPos(0, 1, 0), crucible = new BlockPos(3, 1, 3);
        helper.setBlock(chest, Blocks.CHEST);
        net.minecraft.world.Container box = helper.getBlockEntity(chest);
        box.setItem(0, new ItemStack(Items.WATER_BUCKET));
        box.setItem(1, new ItemStack(Items.COBBLESTONE, 8));
        helper.setBlock(crucible.below(), Blocks.MAGMA_BLOCK);
        helper.setBlock(crucible, Reg.CRUCIBLE.get());
        CrucibleBlockEntity be = helper.getBlockEntity(crucible);
        be.init(200, null);
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.ALCHEMIST, new BlockPos(1, 1, 1));
        helper.succeedWhen(() -> {
            helper.assertTrue(be.water() > 500, "воду должны долить: " + be.water());
            helper.assertTrue(be.total() >= 2, "булыжник должен раствориться: " + be.total());
            g.discard();
        });
    }

    // ---------- Улучшения големов (16.5, п. 4.21) ----------

    /** ПКМ улучшением: Скорость +25 %, Сила — слотов ×2, третье не встаёт; сохраняются; разбор возвращает их. */
    @GameTest(template = "empty")
    public static void golemUpgrades(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.COLLECTOR, new BlockPos(2, 1, 2));
        g.setNoAi(true);
        g.getInventory().addItem(new ItemStack(Items.APPLE, 3));
        ItemStack speed = new ItemStack(Reg.GOLEM_UPGRADES.get(arcanum.golem.GolemUpgrade.SPEED).get());
        ItemStack strength = new ItemStack(Reg.GOLEM_UPGRADES.get(arcanum.golem.GolemUpgrade.STRENGTH).get());
        ItemStack vision = new ItemStack(Reg.GOLEM_UPGRADES.get(arcanum.golem.GolemUpgrade.VISION).get());
        speed.interactLivingEntity(player, g, hand);
        strength.interactLivingEntity(player, g, hand);
        vision.interactLivingEntity(player, g, hand);
        var attr = net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED;
        helper.assertTrue(speed.isEmpty() && strength.isEmpty() && vision.getCount() == 1, "два улучшения встают, третье — нет");
        helper.assertTrue(Math.abs(g.getAttributeValue(attr) - 0.3125) < 1e-6, "Скорость: 0.25 × 1.25 = " + g.getAttributeValue(attr));
        helper.assertTrue(g.getInventory().getContainerSize() == 4 && g.getInventory().countItem(Items.APPLE) == 3,
                "Сила: 4 слота у глины, груз не теряется");
        var copy = Reg.GOLEM.get().create(level);
        copy.load(g.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        helper.assertTrue(copy.has(arcanum.golem.GolemUpgrade.SPEED) && copy.has(arcanum.golem.GolemUpgrade.STRENGTH)
                && copy.getInventory().getContainerSize() == 4 && Math.abs(copy.getAttributeValue(attr) - 0.3125) < 1e-6,
                "улучшения сохраняются");
        BlockPos pos = g.blockPosition();
        g.dismantle();
        var items = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2));
        helper.assertTrue(items.stream().anyMatch(e -> e.getItem().is(Reg.GOLEM_UPGRADES.get(arcanum.golem.GolemUpgrade.SPEED).get()))
                && items.stream().anyMatch(e -> e.getItem().is(Reg.GOLEM_UPGRADES.get(arcanum.golem.GolemUpgrade.STRENGTH).get())),
                "разбор возвращает улучшения");
        items.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Огнеупорность, Удача, Тишина, Плавание и Зрение. */
    @GameTest(template = "empty")
    public static void golemUpgradeEffects(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        var straw = golem(helper, arcanum.golem.GolemMaterial.STRAW, arcanum.golem.GolemCore.HARVESTER, new BlockPos(2, 1, 2));
        straw.setNoAi(true);
        straw.addUpgrade(arcanum.golem.GolemUpgrade.FIRE_RESISTANCE);
        straw.addUpgrade(arcanum.golem.GolemUpgrade.LUCK);
        straw.hurt(level.damageSources().inFire(), 4f);
        helper.assertTrue(straw.fireImmune() && straw.getHealth() == 10f, "Огнеупорность: соломе огонь не страшен");
        var enchants = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        int fortune = net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                enchants.getOrThrow(Enchantments.FORTUNE), straw.tool());
        int looting = net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                enchants.getOrThrow(Enchantments.LOOTING), straw.getMainHandItem());
        helper.assertTrue(fortune == 3 && looting == 3, "Удача: Удача III для добычи и Добыча III для забоя");

        var stone = golem(helper, arcanum.golem.GolemMaterial.STONE, arcanum.golem.GolemCore.GUARD, new BlockPos(2, 1, 2));
        stone.setNoAi(true);
        BlockPos far = stone.home().offset(4, 0, 0);
        helper.assertTrue(!stone.inZone(far), "без Зрения зона — 2 блока");
        stone.addUpgrade(arcanum.golem.GolemUpgrade.VISION);
        stone.addUpgrade(arcanum.golem.GolemUpgrade.SWIMMING);
        helper.assertTrue(stone.inZone(far), "Зрение удваивает зону");
        helper.assertTrue(stone.getPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.WATER) == 0f,
                "Плавание: вода не обходится");
        var quiet = golem(helper, arcanum.golem.GolemMaterial.IRON, arcanum.golem.GolemCore.GUARD, new BlockPos(2, 1, 2));
        quiet.setNoAi(true);
        quiet.addUpgrade(arcanum.golem.GolemUpgrade.SILENCE);
        helper.assertTrue(quiet.isSilent(), "Тишина");
        straw.discard();
        stone.discard();
        quiet.discard();
        helper.succeed();
    }

    /** Самостоятельность: голем с 5 HP из 20 идёт к Ауральной стойке и чинится эфиром ауры. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void golemSelfRepair(GameTestHelper helper) {
        golemFloor(helper);
        helper.setBlock(new BlockPos(3, 1, 3), Reg.AURAL_STAND.get());
        var g = golem(helper, arcanum.golem.GolemMaterial.CLAY, arcanum.golem.GolemCore.GUARD, new BlockPos(1, 1, 1));
        g.addUpgrade(arcanum.golem.GolemUpgrade.SELF_REPAIR);
        g.setHealth(5f);
        helper.succeedWhen(() -> {
            helper.assertTrue(g.getHealth() >= 13f, "голем должен подлечиться у стойки: " + g.getHealth());
            g.discard();
        });
    }

    // ---------- Эфирная сталь (8.1, 16.2, 20.1–20.2, п. 4.22) ----------

    /** Посох Эфирной стали: 250 эфира, печать на 30 % дешевле; пустой посох при пустой ауре молчит без отката. */
    @GameTest(template = "empty")
    public static void etherSteelStaff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        List<ItemStack> grid = new java.util.ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        grid.set(1, new ItemStack(Reg.ETHER_STEEL_CAP.get()));
        grid.set(4, new ItemStack(Reg.BALANCED_CORE.get()));
        grid.set(7, new ItemStack(Reg.ETHER_STEEL_SHAFT.get()));
        ItemStack built = RunicCrafting.assembleStaff(grid);
        helper.assertTrue(StaffItem.data(built).shaftType() == StaffParts.Shaft.ETHER_STEEL
                && StaffItem.data(built).capType() == StaffParts.Cap.ETHER_STEEL && StaffItem.data(built).capacity() == 250f,
                "детали Эфирной стали собираются в посох на 250");
        ItemStack staff = staff(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.ETHER_STEEL, "arcanum:aqua", 0f, StaffParts.Sigil.SPARK);
        helper.assertTrue(Math.abs(StaffItem.data(staff).cost(StaffParts.Sigil.SPARK) - 1.4f) < 1e-4, "Искра за 2 — за 1.4");
        BlockPos pos = player.blockPosition();
        float orig = ChunkAura.get(level, pos).ether();
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(0f));
        PlayerKnowledge.of(player).doneEntries.add(e("basics/adept"));
        helper.assertTrue(!Casting.cast(player, staff) && arcanum.warp.Warp.of(player).total() == 0, "сбой без отката и Помутнения");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(orig));
        helper.succeed();
    }

    /** Топор с Shift валит всё дерево; лопата копает 3×3 поперёк взгляда. */
    @GameTest(template = "empty_tall")
    public static void etherSteelAxeAndShovel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        BlockPos base = new BlockPos(1, 1, 1);
        helper.setBlock(base.below(), Blocks.DIRT);
        for (int y = 0; y < 3; y++) helper.setBlock(base.above(y), Blocks.OAK_LOG);
        helper.setBlock(base.above(3), Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, 1));
        player.setItemInHand(hand, new ItemStack(Reg.ETHER_STEEL_AXE.get()));
        player.setShiftKeyDown(true);
        player.gameMode.destroyBlock(helper.absolutePos(base));
        player.setShiftKeyDown(false);
        for (int y = 0; y < 3; y++) helper.assertBlockNotPresent(Blocks.OAK_LOG, base.above(y));

        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.DIRT);
        player.setItemInHand(hand, new ItemStack(Reg.ETHER_STEEL_SHOVEL.get()));
        player.setXRot(90f); // смотрит вниз — плоскость 3×3 горизонтальная
        player.gameMode.destroyBlock(helper.absolutePos(new BlockPos(3, 1, 3)));
        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) helper.assertBlockNotPresent(Blocks.DIRT, new BlockPos(x, 1, z));
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(5, 8, 5)).forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Волна меча бьёт тех, кто на линии взгляда, и не трогает стоящих в стороне. */
    @GameTest(template = "empty")
    public static void etherSteelSwordWave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 0));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 10f); // на юг, чуть вниз
        var line = List.of(helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 2)),
                helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 4)));
        var aside = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(4, 1, 2));
        line.forEach(p -> p.setNoAi(true));
        aside.setNoAi(true);
        int hit = arcanum.gear.EtherTools.Sword.wave(level, player, null);
        helper.assertTrue(hit == 2 && aside.getHealth() == aside.getMaxHealth(), "волна: 2 на линии, сбоку — никого (" + hit + ")");
        line.forEach(net.minecraft.world.entity.Entity::discard);
        aside.discard();
        helper.succeed();
    }

    /** Кирка берёт 10 эфира из посоха в инвентаре; без такого посоха — отказ. Шлем — Монокль, сапоги — шаг 1 блок. */
    @GameTest(template = "empty")
    public static void etherSteelPickaxeAndArmor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        ItemStack pick = new ItemStack(Reg.ETHER_STEEL_PICKAXE.get());
        player.setItemInHand(hand, pick);
        helper.assertTrue(!pick.use(level, player, hand).getResult().consumesAction(), "без посоха с эфиром — отказ");
        ItemStack staff = staff(StaffParts.Shaft.STARSILVER, StaffParts.Cap.COPPER, "arcanum:aqua", 25f, StaffParts.Sigil.SPARK);
        player.getInventory().add(staff);
        ItemStack held = player.getInventory().items.stream().filter(s -> s.getItem() instanceof StaffItem).findFirst().orElseThrow();
        helper.assertTrue(pick.use(level, player, hand).getResult().consumesAction(), "с посохом — подсветка руд");
        helper.assertTrue(Math.abs(StaffItem.data(held).ether() - 15f) < 1e-4 && player.getCooldowns().isOnCooldown(pick.getItem()),
                "10 эфира из посоха и перезарядка");

        var helmet = Reg.ETHER_STEEL_ARMOR_ITEMS.get(net.minecraft.world.item.ArmorItem.Type.HELMET).get();
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(helmet));
        helper.assertTrue(Scanning.hasMonocle(player), "шлем Эфирной стали — встроенный Монокль");
        var boots = Reg.ETHER_STEEL_ARMOR_ITEMS.get(net.minecraft.world.item.ArmorItem.Type.BOOTS).get();
        boolean step = boots.getDefaultAttributeModifiers().modifiers().stream()
                .anyMatch(m -> m.attribute().equals(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT));
        helper.assertTrue(step && helmet.getDefense() == 3 && boots.getDefense() == 3, "сапоги дают шаг, защита как у алмаза");
        helper.succeed();
    }

    /** Голем из Эфирной стали держит 3 улучшения. */
    @GameTest(template = "empty")
    public static void etherSteelGolem(GameTestHelper helper) {
        golemFloor(helper);
        var g = golem(helper, arcanum.golem.GolemMaterial.ETHER_STEEL, arcanum.golem.GolemCore.GUARD, new BlockPos(2, 1, 2));
        g.setNoAi(true);
        helper.assertTrue(g.getMaxHealth() == 80f && g.getArmorValue() == 14 && g.getInventory().getContainerSize() == 8, "тело 16.2");
        helper.assertTrue(g.addUpgrade(arcanum.golem.GolemUpgrade.SPEED) && g.addUpgrade(arcanum.golem.GolemUpgrade.VISION)
                && g.addUpgrade(arcanum.golem.GolemUpgrade.SILENCE) && !g.addUpgrade(arcanum.golem.GolemUpgrade.LUCK), "три улучшения, не четыре");
        g.discard();
        helper.succeed();
    }

    // ---------- Фокус-кузня и Эфирная батарея (8.2–8.3, п. 4.23) ----------

    private static ItemStack crystalOf(String essence, int count) {
        ItemStack c = EssenceCrystalItem.of(e(essence));
        c.setCount(count);
        return c;
    }

    /** Кузня: Сила по кристаллу Энергии за 20 эфира ауры; Удача Искре не встаёт; чужой кристалл — отказ; «снять все». */
    @GameTest(template = "empty")
    public static void focusForge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos rel = new BlockPos(2, 1, 2), pos = helper.absolutePos(rel);
        helper.setBlock(rel, Reg.FOCUS_FORGE.get());
        arcanum.staff.FocusForgeBlockEntity be = helper.getBlockEntity(rel);
        be.items().setStackInSlot(arcanum.staff.FocusForgeBlockEntity.SIGIL, new ItemStack(Reg.SIGIL_SPARK.get()));
        be.items().setStackInSlot(arcanum.staff.FocusForgeBlockEntity.CRYSTAL, crystalOf("potentia", 2));
        float orig = ChunkAura.get(level, pos).ether();
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(100f));
        helper.assertTrue(be.apply(player, arcanum.staff.SigilMod.POWER) == arcanum.staff.FocusForgeBlockEntity.Result.OK, "Сила должна встать");
        ItemStack sigil = be.items().getStackInSlot(arcanum.staff.FocusForgeBlockEntity.SIGIL);
        helper.assertTrue(arcanum.staff.SigilItem.mods(sigil).equals(List.of(arcanum.staff.SigilMod.POWER)), "на печати — Сила");
        helper.assertTrue(be.items().getStackInSlot(arcanum.staff.FocusForgeBlockEntity.CRYSTAL).getCount() == 1, "кристалл сгорает");
        helper.assertTrue(Math.abs(ChunkAura.get(level, pos).ether() - 80f) < 1e-3, "20 эфира из ауры");
        helper.assertTrue(be.apply(player, arcanum.staff.SigilMod.LUCK) == arcanum.staff.FocusForgeBlockEntity.Result.REFUSED, "Удача — не для Искры");
        helper.assertTrue(be.apply(player, arcanum.staff.SigilMod.WIDEN) == arcanum.staff.FocusForgeBlockEntity.Result.WRONG_CRYSTAL,
                "Расширению нужен кристалл Пути");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(5f));
        helper.assertTrue(be.apply(player, arcanum.staff.SigilMod.POWER) == arcanum.staff.FocusForgeBlockEntity.Result.NO_ETHER, "без эфира ауры — нет");
        be.clearMods();
        helper.assertTrue(arcanum.staff.SigilItem.mods(be.items().getStackInSlot(arcanum.staff.FocusForgeBlockEntity.SIGIL)).isEmpty(), "снять все");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withEther(orig));
        helper.succeed();
    }

    /** В посохе действуют первые 2 модификатора (у навершия Эфирной стали — 3); из посоха печать выходит со всеми. */
    @GameTest(template = "empty")
    public static void sigilModsInStaff(GameTestHelper helper) {
        var mods = List.of(arcanum.staff.SigilMod.POWER, arcanum.staff.SigilMod.POWER, arcanum.staff.SigilMod.WIDEN);
        var copper = StaffItem.data(StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:aqua", 0f))
                .withSigil(StaffParts.Sigil.SPARK, mods);
        helper.assertTrue(copper.modsFor(StaffParts.Sigil.SPARK).size() == 2, "у медного навершия — 2 слота");
        helper.assertTrue(Math.abs(copper.cost(StaffParts.Sigil.SPARK) - 2f * 1.25f * 1.25f) < 1e-4, "цена ×1.25²: " + copper.cost(StaffParts.Sigil.SPARK));
        helper.assertTrue(Math.abs(copper.power(StaffParts.Sigil.SPARK) - 1.69f) < 1e-4, "сила ×1.3²");
        var steel = StaffItem.data(StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.ETHER_STEEL, "arcanum:aqua", 0f))
                .withSigil(StaffParts.Sigil.SPARK, mods);
        helper.assertTrue(steel.modsFor(StaffParts.Sigil.SPARK).size() == 3, "у навершия Эфирной стали — 3");
        helper.assertTrue(steel.hasSigil(StaffParts.Sigil.SPARK) && steel.activeSigil() == StaffParts.Sigil.SPARK, "печать узнаётся с модификаторами");
        ItemStack back = arcanum.staff.SigilItem.stack(StaffParts.Sigil.SPARK, copper.activeAllMods());
        helper.assertTrue(arcanum.staff.SigilItem.mods(back).equals(mods), "из посоха печать выходит со всеми тремя");
        helper.succeed();
    }

    /** Разлом с Расширением добывает стену 3×3 одним применением. */
    @GameTest(template = "empty")
    public static void riftWidened(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        for (int x = 1; x <= 3; x++) for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE);
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 1));
        player.moveTo(at.getX() + 0.5, at.getY() - 0.12, at.getZ() + 0.5, 0f, 0f); // глаза (1.62) — на середине стены
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.STARSILVER, StaffParts.Cap.COPPER, "arcanum:aqua", 100f);
        StaffItem.setData(staff, StaffItem.data(staff).withSigil(StaffParts.Sigil.RIFT, List.of(arcanum.staff.SigilMod.WIDEN)));
        helper.assertTrue(Casting.cast(player, staff), "Разлом должен сработать");
        for (int x = 1; x <= 3; x++) for (int y = 1; y <= 3; y++) helper.assertBlockNotPresent(Blocks.STONE, new BlockPos(x, y, 4));
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - (100f - 1.4f)) < 1e-3, "цена Разлома ×1.4: " + StaffItem.data(staff).ether());
        helper.succeed();
    }

    /** Эфирная батарея: доливает посох по 10 в секунду, встаёт на стойку и в рунический верстак, платит за кирку. */
    @GameTest(template = "empty")
    public static void etherBattery(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemStack battery = new ItemStack(Reg.ETHER_BATTERY.get());
        arcanum.staff.EtherBatteryItem.setEther(battery, 25f);
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:aqua", 20f);
        helper.assertTrue(arcanum.staff.EtherBatteryItem.topUp(battery, staff) == 5f && StaffItem.data(staff).ether() == 25f
                && arcanum.staff.EtherBatteryItem.ether(battery) == 20f, "в дубовый посох влезает только 5");
        helper.assertTrue(arcanum.staff.EtherStore.holds(battery) && arcanum.staff.EtherStore.capacity(battery) == 500f, "батарея — хранилище эфира");
        helper.assertTrue(RunicWorkbenchBlockEntity.isValid(arcanum.runic.RunicCrafting.STAFF, battery), "встаёт в верстак вместо посоха");
        BlockPos stand = new BlockPos(1, 1, 1);
        helper.setBlock(stand, Reg.AURAL_STAND.get());
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos sp = helper.absolutePos(stand);
        var hit = new net.minecraft.world.phys.BlockHitResult(sp.getCenter(), net.minecraft.core.Direction.UP, sp, false);
        level.getBlockState(sp).useItemOn(battery, level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        AuralStandBlockEntity be = helper.getBlockEntity(stand);
        helper.assertTrue(be.staff().is(Reg.ETHER_BATTERY.get()), "батарея встаёт на Ауральную стойку");
        ItemStack paid = new ItemStack(Reg.ETHER_BATTERY.get());
        arcanum.staff.EtherBatteryItem.setEther(paid, 30f);
        player.getInventory().add(paid);
        helper.assertTrue(arcanum.gear.EtherTools.payFromStaff(player, 10f), "кирка берёт эфир из батареи");
        float left = player.getInventory().items.stream().filter(s -> s.is(Reg.ETHER_BATTERY.get()))
                .map(arcanum.staff.EtherBatteryItem::ether).findFirst().orElse(-1f);
        helper.assertTrue(left == 20f, "в батарее осталось 20: " + left);
        helper.succeed();
    }

    // ---------- Печати тиров 2–3 (8.3, п. 4.24) ----------

    private static ItemStack sigilStaff(StaffParts.Sigil sigil, List<arcanum.staff.SigilMod> mods, float ether) {
        // Сердечник — Ядро узла: ни одна печать не получает скидки «своей эссенции».
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.COPPER, StaffParts.NODE_CORE, ether);
        StaffItem.setData(staff, StaffItem.data(staff).withSigil(sigil, mods));
        return staff;
    }

    /** Игрок на клетке rel, взгляд — на точку target (относительные координаты). */
    private static void aim(GameTestHelper helper, ServerPlayer player, BlockPos rel, Vec3 target) {
        Vec3 feet = Vec3.atBottomCenterOf(helper.absolutePos(rel));
        Vec3 to = helper.absoluteVec(target).subtract(feet.add(0, player.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)));
        player.moveTo(feet.x, feet.y, feet.z, yaw, pitch);
    }

    /** Замена с Расширением: стена 3×3 из камня — в землю из второй руки; 1.4 эфира за блок; земля расходуется. */
    @GameTest(template = "empty")
    public static void sigilExchange(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        for (int x = 1; x <= 3; x++) for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(Items.DIRT, 20));
        aim(helper, player, new BlockPos(2, 1, 1), new Vec3(2.5, 2.5, 4.0));
        ItemStack staff = sigilStaff(StaffParts.Sigil.EXCHANGE, List.of(arcanum.staff.SigilMod.WIDEN), 100f);
        helper.assertTrue(Casting.cast(player, staff), "Замена должна сработать");
        for (int x = 1; x <= 3; x++) for (int y = 1; y <= 3; y++) helper.assertBlockPresent(Blocks.DIRT, new BlockPos(x, y, 4));
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - (100f - 9 * 1.4f)) < 1e-3, "9 блоков × 1.4: " + StaffItem.data(staff).ether());
        // Добычу не проверить: у тестового игрока GameTest isCreative() всегда true, а творческим она не кладётся.
        helper.assertTrue(player.getOffhandItem().getCount() == 11, "потрачено 9 земли: осталось " + player.getOffhandItem().getCount());
        helper.succeed();
    }

    /** Стазис — печать удержания: ПКМ посохом сразу накладывает эффект и начинает «держать». */
    @GameTest(template = "empty")
    public static void sigilStasis(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 4));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 1), new Vec3(2.5, 1.45, 4.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.STASIS, List.of(), 50f);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, staff);
        staff.use(helper.getLevel(), player, net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(pig.hasEffect(Reg.STASIS) && player.isUsingItem(), "свинья в Стазисе, печать держится");
        helper.assertTrue(pig.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) == 0.0, "скорость 0");
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 45f) < 1e-3, "первая секунда — 5 эфира");
        pig.discard();
        helper.succeed();
    }

    /** Шаг ветра: рывок вперёд (не больше 10 блоков) и защита от падения. */
    @GameTest(template = "empty")
    public static void sigilWindStep(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 2.62, 10));
        Vec3 before = player.position();
        ItemStack staff = sigilStaff(StaffParts.Sigil.WIND_STEP, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "рывок должен случиться");
        double moved = player.position().distanceTo(before);
        // Площадка теста — 5 блоков: рывок упирается в её край, поэтому проверяется «больше 3 и не дальше 10».
        helper.assertTrue(moved > 3 && moved <= 10.01 && arcanum.staff.AdvancedSigils.windGrace(player), "рывок на " + moved);
        helper.succeed();
    }

    /** Оберег: стрела, долетевшая до игрока под щитом, гаснет. */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void sigilWard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 1))));
        ItemStack staff = sigilStaff(StaffParts.Sigil.WARD, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff) && arcanum.staff.AdvancedSigils.warded(player), "щит поднят");
        var arrow = new net.minecraft.world.entity.projectile.Arrow(level, player.getX(), player.getY() + 1, player.getZ() + 3,
                new ItemStack(Items.ARROW), null);
        arrow.setDeltaMovement(0, 0, -1.5);
        level.addFreshEntity(arrow);
        helper.succeedWhen(() -> helper.assertTrue(arrow.isRemoved(), "стрела должна погаснуть о щит"));
    }

    /** Цепь молний: три свиньи рядом — все ранены одним применением. */
    @GameTest(template = "empty")
    public static void sigilChainLightning(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var pigs = List.of(helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 3)),
                helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(4, 1, 3)),
                helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 1, 4)));
        pigs.forEach(p -> p.setNoAi(true));
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.45, 3.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.CHAIN_LIGHTNING, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "молния должна ударить");
        helper.assertTrue(pigs.stream().allMatch(p -> p.getHealth() < p.getMaxHealth() || !p.isAlive()), "цепь задела всех троих");
        pigs.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Возведение: столб из 5 блоков камня из второй руки на грани пола под прицелом. */
    @GameTest(template = "empty_tall")
    public static void sigilRaise(GameTestHelper helper) {
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(Items.STONE, 16));
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.0, 3.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.RAISE, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "Возведение должно сработать");
        for (int y = 1; y <= 5; y++) helper.assertBlockPresent(Blocks.STONE, new BlockPos(2, y, 3));
        helper.assertTrue(player.getOffhandItem().getCount() == 11 && Math.abs(StaffItem.data(staff).ether() - 45f) < 1e-3, "5 блоков и 5 эфира");
        helper.succeed();
    }

    /** Перенос: к своему Якорю; разрушенный якорь — отказ. */
    @GameTest(template = "empty")
    public static void sigilTransfer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack staff = sigilStaff(StaffParts.Sigil.TRANSFER, List.of(), 100f);
        helper.assertTrue(!Casting.cast(player, staff), "без якоря — отказ");
        BlockPos rel = new BlockPos(1, 1, 1), pos = helper.absolutePos(rel);
        helper.setBlock(rel, Reg.TRAVEL_ANCHOR.get());
        level.getBlockState(pos).useWithoutItem(level, player,
                new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false));
        player.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 4))));
        helper.assertTrue(Casting.cast(player, staff), "Перенос должен сработать");
        helper.assertTrue(player.blockPosition().equals(pos.above()), "игрок — на якоре: " + player.blockPosition());
        helper.setBlock(rel, Blocks.AIR);
        helper.assertTrue(!Casting.cast(player, staff), "якорь разрушен — отказ");
        helper.succeed();
    }

    // ---------- Стол печатей и стихийные печати (п. 4.68) ----------

    /**
     * Стол печатей: у посоха 3 гнезда — 4-е под замком; Shift+ЛКМ вставляет печати по порядку, дубль отклоняется; ПКМ
     * по печати делает её активной; взятая печать уходит на курсор со своими модификаторами, активная не теряется;
     * положенная в любое свободное гнездо встаёт в конец ряда; кнопка ставит гнездо; при закрытии посох — в пустую руку.
     */
    @GameTest(template = "empty")
    public static void sigilTableMenu(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos rel = new BlockPos(1, 1, 1);
        helper.setBlock(rel, Reg.SIGIL_TABLE.get());
        var menu = new arcanum.staff.SigilTableMenu(0, player.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(rel)));
        int s0 = arcanum.staff.SigilTableMenu.SIGIL0, hot = arcanum.staff.SigilTableMenu.INV0 + 27;
        helper.assertTrue(!menu.getSlot(s0).isActive(), "без посоха гнёзд нет");
        menu.getSlot(arcanum.staff.SigilTableMenu.STAFF).set(StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 10f));
        helper.assertTrue(menu.getSlot(s0 + 2).isActive() && !menu.getSlot(s0 + 3).isActive(), "3 гнезда, 4-е — под замком");
        player.getInventory().setItem(0, arcanum.staff.SigilItem.stack(StaffParts.Sigil.SPARK, List.of(arcanum.staff.SigilMod.POWER)));
        player.getInventory().setItem(1, arcanum.staff.SigilItem.stack(StaffParts.Sigil.GUST, List.of()));
        player.getInventory().setItem(2, arcanum.staff.SigilItem.stack(StaffParts.Sigil.SPARK, List.of()));
        menu.quickMoveStack(player, hot);
        menu.quickMoveStack(player, hot + 1);
        StaffData d = StaffItem.data(menu.staff());
        helper.assertTrue(d.sigils().size() == 2 && d.sigilAt(0) == StaffParts.Sigil.SPARK && d.sigilAt(1) == StaffParts.Sigil.GUST,
                "Shift+ЛКМ вставляет по порядку: " + d.sigils());
        helper.assertTrue(d.modsFor(StaffParts.Sigil.SPARK).contains(arcanum.staff.SigilMod.POWER), "модификатор печати сохранён");
        helper.assertTrue(player.getInventory().getItem(0).isEmpty() && player.getInventory().getItem(1).isEmpty(), "печати ушли из инвентаря");
        menu.quickMoveStack(player, hot + 2);
        helper.assertTrue(StaffItem.data(menu.staff()).sigils().size() == 2 && !player.getInventory().getItem(2).isEmpty(), "дубль не встаёт");
        menu.clicked(s0 + 1, 1, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(StaffItem.data(menu.staff()).activeSigil() == StaffParts.Sigil.GUST, "ПКМ — активная печать");
        menu.clicked(s0, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        d = StaffItem.data(menu.staff());
        helper.assertTrue(menu.getCarried().getItem() instanceof arcanum.staff.SigilItem si && si.sigil() == StaffParts.Sigil.SPARK
                && arcanum.staff.SigilItem.mods(menu.getCarried()).contains(arcanum.staff.SigilMod.POWER), "печать на курсоре — с модификатором");
        helper.assertTrue(d.sigils().size() == 1 && d.activeSigil() == StaffParts.Sigil.GUST, "активная — та же: " + d.activeSigil());
        menu.clicked(s0 + 2, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        d = StaffItem.data(menu.staff());
        helper.assertTrue(menu.getCarried().isEmpty() && d.sigilAt(1) == StaffParts.Sigil.SPARK, "в свободное гнездо — в конец ряда: " + d.sigils());
        menu.getSlot(arcanum.staff.SigilTableMenu.SOCKET).set(new ItemStack(Reg.BRASS_SOCKET.get(), 2));
        helper.assertTrue(menu.clickMenuButton(player, arcanum.staff.SigilTableMenu.BUTTON_SOCKET)
                && StaffItem.data(menu.staff()).slotCount() == 4 && menu.getSlot(s0 + 3).isActive(), "кнопка ставит гнездо");
        player.getInventory().selected = 5;
        menu.removed(player);
        helper.assertTrue(player.getInventory().getItem(5).getItem() instanceof StaffItem, "посох вернулся в руку");
        helper.assertTrue(player.getInventory().countItem(Reg.BRASS_SOCKET.get()) >= 1, "гнёзда вернулись в инвентарь");
        helper.succeed();
    }

    /** Путеводитель арканиста (п. 4.69): при первом входе в инвентаре ровно одна книга; повторная выдача ничего не даёт. */
    @GameTest(template = "empty")
    public static void guideBookGivenOnce(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        arcanum.content.GuideBookItem.giveOnce(player); // вход уже выдал книгу — второй раз не выдаст
        arcanum.content.GuideBookItem.giveOnce(player);
        int books = player.getInventory().countItem(Reg.GUIDE_BOOK.get());
        helper.assertTrue(books == 1, "путеводителей: " + books);
        helper.assertTrue(player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG)
                .getBoolean(arcanum.content.GuideBookItem.GIVEN_KEY), "метка выдачи сохранена");
        helper.succeed();
    }

    /** Ледяное копьё: свинья ранена и замедлена, вода у места удара замёрзла. */
    @GameTest(template = "empty")
    public static void sigilFrostLance(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.setBlock(new BlockPos(3, 0, 4), Blocks.WATER);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 4));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.45, 4.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.FROST_LANCE, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "копьё должно сработать");
        helper.assertTrue(pig.getHealth() < pig.getMaxHealth() && pig.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),
                "свинья ранена и замедлена");
        helper.assertBlockPresent(Blocks.FROSTED_ICE, new BlockPos(3, 0, 4));
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 44f) < 1e-3, "6 эфира: " + StaffItem.data(staff).ether());
        pig.discard();
        helper.succeed();
    }

    /** Исцеление: раненого лечит на 6; целого рядом без нежити — отказ без траты эфира; нежить рядом обжигает. */
    @GameTest(template = "empty")
    public static void sigilMend(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        ItemStack staff = sigilStaff(StaffParts.Sigil.MEND, List.of(), 50f);
        player.setHealth(10f);
        helper.assertTrue(Casting.cast(player, staff) && player.getHealth() >= 15.9f, "вылечено до " + player.getHealth());
        player.setHealth(player.getMaxHealth());
        float ether = StaffItem.data(staff).ether();
        helper.assertTrue(!Casting.cast(player, staff) && StaffItem.data(staff).ether() == ether, "лечить некого — эфир цел");
        var zombie = helper.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(3, 1, 3));
        zombie.setNoAi(true);
        helper.assertTrue(Casting.cast(player, staff) && zombie.getHealth() < zombie.getMaxHealth(), "нежить обожжена");
        zombie.discard();
        helper.succeed();
    }

    /** Каменные шипы: волна идёт по земле и ранит свинью на пути; шипы-модели исчезают сами. Площадной — своя партия. */
    @GameTest(template = "empty", batch = "sigil_spikes", timeoutTicks = 120)
    public static void sigilStoneSpikes(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // стена обрывает волну на площадке; площадка бывает на стыке чанков — соседние держим тикающими, иначе шипы там не исчезнут
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        forceAround(helper, home, 10, true);
        for (int x = 0; x <= 4; x++) for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, 5), Blocks.STONE);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 3));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.0, 4.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.STONE_SPIKES, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "шипы должны пойти");
        helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) > 0, "волна шипов идёт");
        var area = new net.minecraft.world.phys.AABB(Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(-1, -1, -1))),
                Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(6, 5, 6))));
        helper.runAfterDelay(8, () -> helper.assertTrue(!helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, area).isEmpty(),
                "шипы выросли"));
        helper.succeedWhen(() -> {
            helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "свинья на пути ранена");
            helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "волна кончилась");
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, area).isEmpty(), "шипы ушли");
            pig.discard();
            forceAround(helper, home, 10, false);
        });
    }

    /** Воронка: предмет в радиусе стягивается к центру (у стены под прицелом); через 4 секунды воронка гаснет. */
    @GameTest(template = "empty_tall", batch = "sigil_vortex", timeoutTicks = 140)
    public static void sigilVortex(GameTestHelper helper) {
        golemFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        for (int y = 1; y <= 3; y++) for (int x = 0; x <= 4; x++) helper.setBlock(new BlockPos(x, y, 5), Blocks.STONE);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 2.0, 5.0));
        ItemStack staff = sigilStaff(StaffParts.Sigil.VORTEX, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "воронка должна открыться");
        Vec3 core = helper.absoluteVec(new Vec3(2.5, 2.1, 4.25));
        var item = new net.minecraft.world.entity.item.ItemEntity(helper.getLevel(), core.x - 2.5, core.y - 0.8, core.z - 1.2, new ItemStack(Items.STICK));
        item.setPickUpDelay(200);
        helper.getLevel().addFreshEntity(item);
        double before = item.position().distanceTo(core);
        helper.runAfterDelay(30, () -> helper.assertTrue(item.position().distanceTo(core) < before - 0.8,
                "предмет стянут: " + before + " → " + item.position().distanceTo(core)));
        helper.runAfterDelay(95, () -> {
            helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "воронка погасла");
            item.discard();
            helper.succeed();
        });
    }

    // ---------- печати п. 4.80 ----------

    /** Клинки ветра: серпы долетают до свиньи и ранят её; у стены гаснут. Площадной — своя партия. */
    @GameTest(template = "empty", batch = "sigil_blades", timeoutTicks = 60)
    public static void sigilWindBlades(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        for (int x = 0; x <= 4; x++) for (int y = 1; y <= 3; y++) helper.setBlock(new BlockPos(x, y, 5), Blocks.STONE);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 3));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.3, 4.9));
        ItemStack staff = sigilStaff(StaffParts.Sigil.WIND_BLADES, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "клинки должны сорваться");
        helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) > 0, "серпы летят");
        helper.succeedWhen(() -> {
            helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "свинья на пути ранена");
            helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "серпы погасли у стены");
            pig.discard();
        });
    }

    /** Сотрясение: волна накрывает свинью в двух блоках — урон и подброс; земля вздымается и опускается сама. */
    @GameTest(template = "empty", batch = "sigil_quake", timeoutTicks = 80)
    public static void sigilQuake(GameTestHelper helper) {
        // волна и вздыбленная земля (BlockDisplay) тянутся на 11 блоков: при случайном месте теста часть — в соседнем
        // чанке, где сущности не тикают и не исчезают; держим чанки вокруг
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        forceAround(helper, home, 13, true);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 4));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 2), new Vec3(2.5, 1.0, 4.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.QUAKE, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "сотрясение должно пойти");
        var area = new net.minecraft.world.phys.AABB(Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(-8, -2, -8))),
                Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(13, 4, 13))));
        helper.runAfterDelay(9, () -> helper.assertTrue(!helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class,
                area).isEmpty(), "земля вздыбилась"));
        helper.succeedWhen(() -> {
            helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "свинья ранена волной");
            helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "волна кончилась");
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, area).isEmpty(),
                    "земля опустилась");
            pig.discard();
            forceAround(helper, home, 13, false);
        });
    }

    /** Иссушение: свинья теряет здоровье, раненый заклинатель лечится; по нежити печать молчит и эфир цел. */
    @GameTest(template = "empty")
    public static void sigilDrain(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 3));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.45, 3.5));
        player.setHealth(10f);
        ItemStack staff = sigilStaff(StaffParts.Sigil.DRAIN, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "иссушение должно сработать");
        helper.assertTrue(pig.getHealth() < pig.getMaxHealth() && player.getHealth() > 10f, "свинья " + pig.getHealth() + ", игрок " + player.getHealth());
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 46f) < 1e-3, "4 эфира: " + StaffItem.data(staff).ether());
        pig.discard();
        var zombie = helper.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, new BlockPos(2, 1, 3));
        zombie.setNoAi(true);
        float ether = StaffItem.data(staff).ether();
        helper.assertTrue(!Casting.cast(player, staff) && StaffItem.data(staff).ether() == ether, "нежить жизни не отдаёт — эфир цел");
        zombie.discard();
        helper.succeed();
    }

    /** Звездопад: камень падает через METEOR_FALL тиков — свинья у точки удара ранена; поле удара гаснет. */
    @GameTest(template = "empty", batch = "sigil_meteor", timeoutTicks = 80)
    public static void sigilMeteor(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 1, 3));
        pig.setNoAi(true);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.0, 3.6));
        ItemStack staff = sigilStaff(StaffParts.Sigil.METEOR, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "звезда должна упасть");
        helper.runAfterDelay(arcanum.staff.BattleSigils.METEOR_FALL - 4, () -> helper.assertTrue(pig.getHealth() == pig.getMaxHealth(),
                "до удара свинья цела"));
        helper.succeedWhen(() -> {
            helper.assertTrue(pig.isDeadOrDying() || pig.getHealth() < pig.getMaxHealth(), "свинья ранена ударом");
            helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "удар случился");
            pig.discard();
        });
    }

    /** Цветение: пшеница на грядке подросла; 3 эфира. */
    @GameTest(template = "empty")
    public static void sigilGrowth(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.setBlock(new BlockPos(2, 0, 3), Blocks.FARMLAND);
        helper.setBlock(new BlockPos(2, 1, 3), Blocks.WHEAT);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.0, 3.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.GROWTH, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "цветение должно сработать");
        BlockState wheat = helper.getBlockState(new BlockPos(2, 1, 3));
        helper.assertTrue(wheat.is(Blocks.WHEAT) && wheat.getValue(net.minecraft.world.level.block.CropBlock.AGE) > 0, "пшеница подросла: " + wheat);
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 47f) < 1e-3, "3 эфира: " + StaffItem.data(staff).ether());
        helper.succeed();
    }

    /** Чутьё недр: волна находит железо и алмаз в полу и проходит до конца (метки рисует клиент). */
    @GameTest(template = "empty")
    public static void sigilOreSense(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.setBlock(new BlockPos(2, 0, 4), Blocks.IRON_ORE);
        helper.setBlock(new BlockPos(4, 0, 0), Blocks.DIAMOND_ORE);
        aim(helper, player, new BlockPos(2, 1, 1), new Vec3(2.5, 0.5, 3.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.ORE_SENSE, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "чутьё должно сработать");
        helper.assertTrue(arcanum.staff.UtilitySigils.lastOreCount >= 2, "руд найдено: " + arcanum.staff.UtilitySigils.lastOreCount);
        helper.succeedWhen(() -> helper.assertTrue(arcanum.staff.SigilFields.active(helper.getLevel()) == 0, "волна дошла до всех руд"));
    }

    /** Парение: Левитация и Медленное падение; 3 эфира за секунду. */
    @GameTest(template = "empty")
    public static void sigilLevitate(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack staff = sigilStaff(StaffParts.Sigil.LEVITATE, List.of(), 50f);
        helper.assertTrue(Casting.cast(player, staff), "парение должно сработать");
        helper.assertTrue(player.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)
                && player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING), "подъём и мягкое падение");
        helper.assertTrue(Math.abs(StaffItem.data(staff).ether() - 47f) < 1e-3, "3 эфира: " + StaffItem.data(staff).ether());
        player.removeAllEffects();
        helper.succeed();
    }

    /**
     * Эфирный мост: над ямой в полу встают три плиты (эфира — ровно на три), земля у начала пропущена; плиты не дают
     * добычи и предмета.
     */
    @GameTest(template = "empty")
    public static void sigilEtherBridge(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // в шаблоне пола нет: земля — две клетки у ног, дальше яма
        for (int z = 0; z <= 1; z++) helper.setBlock(new BlockPos(2, 0, z), Blocks.STONE);
        aim(helper, player, new BlockPos(2, 1, 0), new Vec3(2.5, 1.0, 4.5));
        ItemStack staff = sigilStaff(StaffParts.Sigil.ETHER_BRIDGE, List.of(), 1.5f);
        helper.assertTrue(Casting.cast(player, staff), "мост должен лечь");
        helper.assertTrue(StaffItem.data(staff).ether() < 1e-3, "по 0.5 эфира за плиту: " + StaffItem.data(staff).ether());
        helper.runAfterDelay(4, () -> {
            for (int z = 2; z <= 4; z++) helper.assertBlockPresent(Reg.ETHER_BRIDGE.get(), new BlockPos(2, 0, z));
            helper.assertBlockNotPresent(Reg.ETHER_BRIDGE.get(), new BlockPos(2, 0, 1));
            helper.assertTrue(Reg.ETHER_BRIDGE.get().asItem() == Items.AIR, "у плиты нет предмета");
            for (int z = 0; z <= 4; z++) helper.setBlock(new BlockPos(2, 0, z), Blocks.AIR);
            helper.succeed();
        });
    }

    // ---------- Страж Порога и Ключ Изнанки (19.1, 11.5, п. 4.25) ----------

    /** Страж без ИИ в центре площадки; стражи, которых он зовёт, сразу убираются, чтобы не тронули соседние тесты. */
    private static arcanum.boss.ThresholdGuardian guardian(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var g = Reg.THRESHOLD_GUARDIAN.get().create(level);
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 2));
        g.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        g.setHome(at, null);
        g.setNoAi(true);
        level.addFreshEntity(g);
        return g;
    }

    private static void clearSentinels(GameTestHelper helper) {
        helper.getLevel().getEntitiesOfClass(arcanum.boss.ThresholdSentinel.class,
                new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(2, 1, 2))).inflate(8)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    /** Фазы: на 60 % — 4 кристалла-якоря и неуязвимость; якоря разбиты — урон проходит; на 25 % — ярость. */
    @GameTest(template = "empty")
    public static void guardianPhases(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var g = guardian(helper);
        g.setHealth(g.getMaxHealth() * 0.5f);
        g.updatePhase(level);
        clearSentinels(helper);
        helper.assertTrue(g.phase() == 2 && g.anchors().size() == 4, "фаза 2 и 4 якоря: " + g.phase() + ", " + g.anchors().size());
        float hp = g.getHealth();
        helper.assertTrue(!g.hurt(level.damageSources().playerAttack(player), 5f) && g.getHealth() == hp, "под якорями Страж неуязвим");
        for (var id : List.copyOf(g.anchors())) {
            var a = (arcanum.boss.RuneAnchor) level.getEntity(id);
            for (int i = 0; i < arcanum.boss.logic.BossMath.ANCHOR_HITS; i++) a.hurt(level.damageSources().playerAttack(player), 1f);
            helper.assertTrue(a.isRemoved(), "якорь разбивается тремя ударами");
        }
        helper.assertTrue(!g.shielded() && g.hurt(level.damageSources().playerAttack(player), 5f), "без якорей урон проходит");
        g.setHealth(g.getMaxHealth() * 0.2f);
        g.updatePhase(level);
        var speed = g.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        helper.assertTrue(g.phase() == 3 && speed.getValue() > speed.getBaseValue(), "фаза 3 — быстрее");
        var armor = g.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR);
        helper.assertTrue(g.shed() && armor.getValue() < armor.getBaseValue(), "и без доспеха: броня " + armor.getValue());
        g.reset(level);
        helper.assertTrue(!g.shed() && armor.getValue() == armor.getBaseValue() && g.phase() == 1, "сброс — доспех снова на месте");
        g.discard();
        helper.succeed();
    }

    /** Ядро будит Стража; Страж повержен — Сердце, +20 Теории, запись, Ядро засыпает; Око Края будит его снова. */
    @GameTest(template = "empty")
    public static void guardianCoreAndReward(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos rel = new BlockPos(2, 0, 2), pos = helper.absolutePos(rel);
        helper.setBlock(rel, Reg.THRESHOLD_CORE.get());
        arcanum.boss.ThresholdCoreBlockEntity core = helper.getBlockEntity(rel);
        var g = core.summon(level);
        helper.assertTrue(g != null && core.guardianAlive(level), "Ядро будит Стража");
        g.setNoAi(true);
        player.moveTo(Vec3.atBottomCenterOf(pos.above()));
        int theory = PlayerKnowledge.of(player).points(Scanning.BASICS, PlayerKnowledge.THEORY);
        g.kill();
        clearSentinels(helper);
        helper.assertTrue(PlayerKnowledge.of(player).isDone(arcanum.boss.ThresholdGuardian.PASSED), "запись «Порог пройден»");
        helper.assertTrue(PlayerKnowledge.of(player).points(Scanning.BASICS, PlayerKnowledge.THEORY) == theory + 20, "Теория +20");
        var hearts = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(4),
                e -> e.getItem().is(Reg.THRESHOLD_HEART.get()));
        helper.assertTrue(hearts.size() == 1, "Сердце Порога выпало");
        helper.assertTrue(level.getBlockState(pos).getValue(arcanum.boss.ThresholdCoreBlock.DORMANT), "Ядро засыпает");
        var hit = new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.UP, pos, false);
        level.getBlockState(pos).useItemOn(new ItemStack(Items.ENDER_EYE), level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(!level.getBlockState(pos).getValue(arcanum.boss.ThresholdCoreBlock.DORMANT), "Око Края будит Ядро");
        helper.setBlock(rel, Blocks.AIR); // чтобы проснувшееся Ядро не позвало Стража к соседним тестам
        hearts.forEach(net.minecraft.world.entity.Entity::discard);
        level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new net.minecraft.world.phys.AABB(pos).inflate(6))
                .forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** п. 4.86: ударная волна — кольцо по полу (стоящий ранен), Цепь Порога тянет дальнего к Стражу. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "guardian_slam")
    public static void guardianSlamAndChain(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        var g = guardian(helper);
        var near = pig(helper, new BlockPos(4, 1, 2));
        g.slam(level);
        helper.assertTrue(g.rings() == 1, "волна пошла");
        var far = pig(helper, new BlockPos(2, 1, 4));
        far.moveTo(far.getX(), far.getY(), far.getZ() + 6);
        double before = far.distanceTo(g);
        g.chain(level, far);
        helper.assertTrue(far.getDeltaMovement().z < 0 && far.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),
                "цепь тянет к Стражу: " + far.getDeltaMovement() + " с " + before);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(near.getHealth() < near.getMaxHealth(), "волна задела стоящего"))
                .thenExecute(() -> {
                    near.discard();
                    far.discard();
                    g.discard();
                })
                .thenSucceed();
    }

    /** Луч из ядра (фаза 2) обходит арену и ранит стоящего; обвал (фаза 3) падает на метки; привратники забирают урон. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "guardian_sweep")
    public static void guardianSweepRockfallLink(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        var g = guardian(helper);
        var victim = pig(helper, new BlockPos(2, 1, 0));
        g.startSweep(level);
        helper.assertTrue(g.sweeping(), "луч пошёл");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(victim.getHealth() < victim.getMaxHealth(), "луч задел"))
                .thenExecute(() -> {
                    victim.discard();
                    helper.assertTrue(g.rockfall(level) == arcanum.boss.logic.BossMath.ROCKFALL_COUNT && g.rocks() == arcanum.boss.logic.BossMath.ROCKFALL_COUNT,
                            "обвал — метки");
                })
                .thenWaitUntil(() -> helper.assertTrue(g.rocks() == 0, "камни упали"))
                .thenExecute(() -> {
                    var src = level.damageSources().magic(); // магия — мимо брони, считается только связь
                    float hp = g.getHealth();
                    strike(g, src, 20f);
                    float full = hp - g.getHealth();
                    var s1 = Reg.THRESHOLD_SENTINEL.get().create(level);
                    var s2 = Reg.THRESHOLD_SENTINEL.get().create(level);
                    for (var s : List.of(s1, s2)) {
                        s.moveTo(g.getX() + 2, g.getY(), g.getZ());
                        s.setNoAi(true);
                        level.addFreshEntity(s);
                    }
                    hp = g.getHealth();
                    strike(g, src, 20f);
                    float linked = hp - g.getHealth();
                    helper.assertTrue(Math.abs(full - 20f) < 0.01f && Math.abs(linked - 10f) < 0.01f, "двое привратников забирают половину: " + full + " → " + linked);
                    s1.discard();
                    s2.discard();
                    g.discard();
                })
                .thenSucceed();
    }

    /** Горящая руна ранит того, кто на ней стоит (после защиты нового игрока). */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void guardianRune(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var g = guardian(helper);
        helper.runAfterDelay(70, () -> {
            BlockPos rune = helper.absolutePos(new BlockPos(3, 1, 3));
            player.moveTo(Vec3.atBottomCenterOf(rune));
            int hit = level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL ? 1 : g.burnRune(level, rune);
            helper.assertTrue(hit == 1, "руна должна ранить стоящего: " + hit);
            BlockPos far = helper.absolutePos(new BlockPos(0, 1, 0));
            player.moveTo(Vec3.atBottomCenterOf(far));
            helper.assertTrue(g.burnRune(level, rune) == 0, "в стороне от руны — не ранит");
            g.discard();
            helper.succeed();
        });
    }

    /**
     * Шаблон «Порога» (п. 4.94 — 41×24×41): одно Ядро в центре, 8 рун, 4 вершины столбов под якоря, пол круглый радиуса 17
     * (удары Стража — в пределах арены), над полом в центре — воздух.
     */
    @GameTest(template = "empty")
    public static void thresholdStructure(GameTestHelper helper) {
        var template = helper.getLevel().getStructureManager().get(e("threshold"));
        helper.assertTrue(template.isPresent(), "шаблон arcanum:threshold должен грузиться");
        var t = template.get();
        helper.assertTrue(t.getSize().equals(new net.minecraft.core.Vec3i(41, 24, 41)), "размер " + t.getSize());
        var settings = new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings();
        var cores = t.filterBlocks(BlockPos.ZERO, settings, Reg.THRESHOLD_CORE.get());
        helper.assertTrue(cores.size() == 1 && cores.get(0).pos().equals(new BlockPos(20, 0, 20)), "Ядро — в центре пола");
        helper.assertTrue(t.filterBlocks(BlockPos.ZERO, settings, Blocks.CHISELED_DEEPSLATE).size() == 8, "8 рун");
        var tops = t.filterBlocks(BlockPos.ZERO, settings, Blocks.CRYING_OBSIDIAN).stream().filter(b -> b.pos().getY() == arcanum.boss.logic.BossMath.ANCHOR_HEIGHT - 1
                && Math.abs(b.pos().getX() - 20) == arcanum.boss.logic.BossMath.ANCHOR_OFFSET && Math.abs(b.pos().getZ() - 20) == arcanum.boss.logic.BossMath.ANCHOR_OFFSET).count();
        helper.assertTrue(tops == 4, "4 вершины столбов под якоря: " + tops);
        // пол — до радиуса удара: точка на ARENA_RADIUS от центра в любую сторону стоит на полу
        var floor = new java.util.HashSet<Long>();
        var air = new java.util.HashSet<Long>();
        t.filterBlocks(BlockPos.ZERO, settings, Blocks.AIR).forEach(b -> air.add(b.pos().asLong()));
        for (var b : List.of(Blocks.DEEPSLATE_TILES, Blocks.CRACKED_DEEPSLATE_TILES, Blocks.COBBLED_DEEPSLATE, Blocks.MOSS_BLOCK, Blocks.DEEPSLATE_BRICKS,
                Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.POLISHED_DEEPSLATE, Blocks.CALCITE, Blocks.SMOOTH_BASALT, Blocks.AMETHYST_BLOCK, Blocks.TUFF_BRICKS)) {
            t.filterBlocks(BlockPos.ZERO, settings, b).forEach(i -> {
                if (i.pos().getY() == 0) floor.add(i.pos().asLong());
            });
        }
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16, r = arcanum.boss.logic.BossMath.ARENA_RADIUS;
            BlockPos p = new BlockPos(20 + (int) Math.round(Math.cos(a) * r), 0, 20 + (int) Math.round(Math.sin(a) * r));
            helper.assertTrue(floor.contains(p.asLong()), "пол на краю удара: " + p);
        }
        helper.assertTrue(air.contains(new BlockPos(20, 1, 20).asLong()) && air.contains(new BlockPos(20, 20, 20).asLong()), "над Ядром — воздух");
        helper.succeed();
    }

    // ---------- п. 4.94: разлом, валун, Врата, прыжок, плиты ----------

    /** Каменный пол полосой от Стража (2, 0, 2) на юг до z = 12 — по нему бежит трещина и катится волна. */
    private static void guardianFloor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z <= 12; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        guardianChunks(helper, true);
    }

    /**
     * Пол Стража уходит за площадку теста, а сущности обновляются только в загруженных тестом чанках:
     * валун над соседним чанком висел бы в воздухе — держим чанки под всем полом.
     */
    private static void guardianChunks(GameTestHelper helper, boolean on) {
        BlockPos a = helper.absolutePos(new BlockPos(-3, 0, -3)), b = helper.absolutePos(new BlockPos(7, 0, 15));
        for (int cx = Math.min(a.getX(), b.getX()) >> 4; cx <= Math.max(a.getX(), b.getX()) >> 4; cx++)
            for (int cz = Math.min(a.getZ(), b.getZ()) >> 4; cz <= Math.max(a.getZ(), b.getZ()) >> 4; cz++)
                hold(helper.getLevel(), cx, cz, on);
    }

    private static void clearGuardianFx(GameTestHelper helper) {
        var area = new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(2, 1, 2))).inflate(20);
        helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, area).forEach(net.minecraft.world.entity.Entity::discard);
        helper.getLevel().getEntitiesOfClass(arcanum.boss.GuardianBoulder.class, area).forEach(net.minecraft.world.entity.Entity::discard);
        for (int x = 0; x < 5; x++) for (int z = 0; z <= 12; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.AIR);
        guardianChunks(helper, false);
    }

    /**
     * Разлом: трещина бежит к мишени, из неё растут шипы (показные блоки) — мишень ранена и подброшена; в стороне — цела.
     * Площадка теста обнесена барьером — трещина упирается в него, как в стену арены: Страж у северного края.
     */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "guardian_fissure")
    public static void guardianFissure(GameTestHelper helper) {
        guardianFloor(helper);
        ServerLevel level = helper.getLevel();
        var g = guardian(helper);
        g.moveTo(g.getX(), g.getY(), g.getZ() - 2);
        var target = pig(helper, new BlockPos(2, 1, 4));
        var aside = pig(helper, new BlockPos(4, 1, 3));
        helper.assertTrue(g.fissure(level, target.position()) == 1 && g.fissures() == 1, "одна трещина");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(target.getHealth() < target.getMaxHealth(), "шипы задели мишень"))
                .thenExecute(() -> {
                    helper.assertTrue(!level.getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class,
                            new net.minecraft.world.phys.AABB(target.blockPosition()).inflate(12)).isEmpty(), "шипы выросли");
                    helper.assertTrue(aside.getHealth() == aside.getMaxHealth(), "в стороне от трещины — цел");
                })
                .thenWaitUntil(() -> helper.assertTrue(g.fissures() == 0, "трещина отжила"))
                .thenExecute(() -> {
                    target.discard();
                    aside.discard();
                    g.discard();
                    clearGuardianFx(helper);
                })
                .thenSucceed();
    }

    /** Валун летит по дуге на метку и бьёт там; плита доспеха — тоже (слабее). */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "guardian_boulder")
    public static void guardianBoulderAndPlate(GameTestHelper helper) {
        guardianFloor(helper);
        ServerLevel level = helper.getLevel();
        var g = guardian(helper);
        var far = pig(helper, new BlockPos(2, 1, 11));
        far.setHealth(far.getMaxHealth()); // не умрёт от 10 — проверяем, что ранена
        var boulder = g.throwBoulder(level, far.position());
        helper.assertTrue(boulder.target().distanceTo(far.position()) < 0.6 && !boulder.plate(), "валун летит на мишень");
        var near = pig(helper, new BlockPos(0, 1, 5));
        var plate = g.launchPlate(level, near.position(), 0);
        helper.assertTrue(plate.plate(), "плита доспеха");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boulder.isRemoved() && plate.isRemoved(), "камни упали"))
                .thenExecute(() -> {
                    helper.assertTrue(far.isDeadOrDying() || far.getHealth() < far.getMaxHealth(), "валун ранил мишень");
                    helper.assertTrue(near.getHealth() < near.getMaxHealth(), "плита ранила мишень");
                    far.discard();
                    near.discard();
                    g.discard();
                    clearGuardianFx(helper);
                })
                .thenSucceed();
    }

    /** Шаг сквозь Врата: Страж уходит (неуязвим), выходит из портала у мишени и бьёт; прыжок — по дуге, удар при приземлении. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "guardian_gate")
    public static void guardianGateAndLeap(GameTestHelper helper) {
        guardianFloor(helper);
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var g = guardian(helper);
        // в 2 блоках от выхода: вплотную тело Стража выталкивало мишень за край удара
        var first = pig(helper, new BlockPos(2, 1, 6));
        Vec3 spot = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 8)));
        g.gateTo(level, spot);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(g.inGate(), "ушёл во Врата"))
                .thenExecute(() -> helper.assertTrue(!g.hurt(level.damageSources().playerAttack(player), 5f), "во Вратах — неуязвим"))
                .thenWaitUntil(() -> helper.assertTrue(!g.inGate() && g.position().distanceTo(spot) < 0.5, "вышел у мишени: " + g.position()))
                .thenWaitUntil(() -> helper.assertTrue(first.getHealth() < first.getMaxHealth(), "выход из Врат ранил мишень"))
                .thenExecute(() -> {
                    first.discard();
                    var second = pig(helper, new BlockPos(2, 1, 3));
                    second.addTag("leap");
                    g.leapTo(level, Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 3))));
                    helper.assertTrue(g.leaping(), "прыгает");
                })
                .thenWaitUntil(() -> helper.assertTrue(!g.leaping(), "приземлился"))
                .thenExecute(() -> {
                    var second = level.getEntitiesOfClass(net.minecraft.world.entity.animal.Pig.class,
                            new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(2, 1, 3))).inflate(6), p -> p.getTags().contains("leap"));
                    helper.assertTrue(!second.isEmpty() && second.get(0).getHealth() < second.get(0).getMaxHealth(), "прыжок ранил мишень");
                    helper.assertTrue(g.position().distanceTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 3)))) < 1.0, "приземлился на метку");
                    second.forEach(net.minecraft.world.entity.Entity::discard);
                    g.discard();
                    clearGuardianFx(helper);
                })
                .thenSucceed();
    }

    /** Ключ Изнанки (11.5): Око Края + 2 Ядра узла + 4 Пустотные пыли + 2 кристалла Тьмы + Сердце Порога. */
    @GameTest(template = "empty")
    public static void undersideKeyRecipe(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var key = level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()).stream()
                .filter(h -> h.id().equals(e("altar/underside_key"))).findFirst().orElseThrow().value();
        ItemStack core = new ItemStack(Reg.NODE_CORE.get()), dust = new ItemStack(Reg.VOID_DUST.get()),
                umbra = EssenceCrystalItem.of(e("umbra")), heart = new ItemStack(Reg.THRESHOLD_HEART.get());
        var input = new arcanum.ritual.AltarRecipe.Input(new ItemStack(Items.ENDER_EYE),
                List.of(core, dust, umbra, dust.copy(), heart, core.copy(), dust.copy(), umbra.copy(), dust.copy()));
        helper.assertTrue(key.matches(input, level), "компоненты Ключа должны подходить");
        helper.assertTrue(key.assemble(input, level.registryAccess()).is(Reg.UNDERSIDE_KEY.get()), "результат — Ключ Изнанки");
        var noHeart = new arcanum.ritual.AltarRecipe.Input(new ItemStack(Items.ENDER_EYE),
                List.of(core, dust, umbra, dust.copy(), core.copy(), dust.copy(), umbra.copy(), dust.copy()));
        helper.assertTrue(!key.matches(noHeart, level), "без Сердца Порога — нельзя");
        helper.succeed();
    }

    // ---------- Изнанка (18, п. 4.26) ----------

    /** Рамка 4×5 из Эфирного камня вдоль X на z = 2: внутри x 1–2, y 2–4. */
    private static void etherFrame(GameTestHelper helper) {
        Block stone = Reg.ETHER_STONE.get();
        for (int x = 1; x <= 2; x++) {
            helper.setBlock(new BlockPos(x, 1, 2), stone);
            helper.setBlock(new BlockPos(x, 5, 2), stone);
        }
        for (int y = 2; y <= 4; y++) {
            helper.setBlock(new BlockPos(0, y, 2), stone);
            helper.setBlock(new BlockPos(3, y, 2), stone);
        }
    }

    /** Ключ по рамке открывает портал 2×3, не тратится, уходит на перезарядку; портал гаснет через 60 с. */
    @GameTest(template = "empty_tall")
    public static void undersideKeyOpensPortal(GameTestHelper helper) {
        etherFrame(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack key = new ItemStack(Reg.UNDERSIDE_KEY.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, key);
        BlockPos bottom = helper.absolutePos(new BlockPos(1, 1, 2));
        var hit = new net.minecraft.world.phys.BlockHitResult(bottom.getCenter(), net.minecraft.core.Direction.UP, bottom, false);
        var result = key.useOn(new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
        helper.assertTrue(result.consumesAction(), "Ключ должен сработать: " + result);
        ServerLevel level = helper.getLevel();
        for (int x = 1; x <= 2; x++) for (int y = 2; y <= 4; y++) {
            BlockPos p = helper.absolutePos(new BlockPos(x, y, 2));
            BlockState st = level.getBlockState(p);
            helper.assertTrue(st.is(Reg.UNDERSIDE_PORTAL.get()), "портал в " + x + "," + y + ": " + st);
            helper.assertTrue(st.getValue(arcanum.underside.UndersidePortalBlock.AXIS) == net.minecraft.core.Direction.Axis.X, "ось X");
            helper.assertTrue(level.getBlockTicks().hasScheduledTick(p, Reg.UNDERSIDE_PORTAL.get()), "закрытие через 60 с запланировано");
        }
        helper.assertTrue(!key.isEmpty() && player.getMainHandItem().is(Reg.UNDERSIDE_KEY.get()), "Ключ не тратится");
        helper.assertTrue(player.getCooldowns().isOnCooldown(Reg.UNDERSIDE_KEY.get()), "перезарядка");
        helper.assertTrue(arcanum.underside.UndersideKeyItem.open(level, helper.absolutePos(new BlockPos(1, 7, 2))) == 0, "без рамки портала нет");
        helper.succeed();
    }

    /** Сломали камень рамки — весь портал гаснет. */
    @GameTest(template = "empty_tall")
    public static void undersidePortalCollapses(GameTestHelper helper) {
        etherFrame(helper);
        int cells = arcanum.underside.UndersideKeyItem.open(helper.getLevel(), helper.absolutePos(new BlockPos(2, 3, 2)));
        helper.assertTrue(cells == 6, "внутри 2×3, а не " + cells);
        helper.setBlock(new BlockPos(3, 3, 2), Blocks.AIR);
        helper.succeedWhen(() -> {
            for (int x = 1; x <= 2; x++) for (int y = 2; y <= 4; y++) helper.assertBlockNotPresent(Reg.UNDERSIDE_PORTAL.get(), new BlockPos(x, y, 2));
        });
    }

    /** Рамка вдоль Z тоже работает. */
    @GameTest(template = "empty_tall")
    public static void undersidePortalAxisZ(GameTestHelper helper) {
        Block stone = Reg.ETHER_STONE.get();
        for (int z = 1; z <= 2; z++) {
            helper.setBlock(new BlockPos(2, 1, z), stone);
            helper.setBlock(new BlockPos(2, 5, z), stone);
        }
        for (int y = 2; y <= 4; y++) {
            helper.setBlock(new BlockPos(2, y, 0), stone);
            helper.setBlock(new BlockPos(2, y, 3), stone);
        }
        int cells = arcanum.underside.UndersideKeyItem.open(helper.getLevel(), helper.absolutePos(new BlockPos(2, 2, 1)));
        helper.assertTrue(cells == 6, "вдоль Z тоже 2×3, а не " + cells);
        helper.assertTrue(helper.getBlockState(new BlockPos(2, 3, 2)).getValue(arcanum.underside.UndersidePortalBlock.AXIS)
                == net.minecraft.core.Direction.Axis.Z, "ось Z");
        helper.succeed();
    }


    /*
     * Тест-сервер собирает измерения только из пресета FLAT с пустым реестром LevelStem, поэтому самой Изнанки в нём
     * нет. Вход и выход проверяются на обычном мире (enter/leave принимают любой уровень), реестры мира — напрямую,
     * а острова — тем же генератором шума, что у измерения.
     */

    /** Вход ставит площадку с рамкой и запоминает, откуда вошли; выход возвращает туда же. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void undersideTravel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // Далеко от остальных тестов: площадка 5×5 строится на земле вокруг точки.
        BlockPos portal = helper.absolutePos(new BlockPos(2, 2, 2)).offset(4000, 0, 4000);
        var in = arcanum.underside.Underside.enter(level, level, player, portal);
        BlockPos arrival = BlockPos.containing(in.pos());
        helper.assertTrue(level.getBlockState(arrival.below()).is(Reg.ETHER_STONE.get()), "под ногами — площадка");
        helper.assertTrue(level.getBlockState(arrival).isAir() && level.getBlockState(arrival.above()).isAir(), "место для игрока свободно");
        BlockPos center = arrival.offset(0, -1, -1);
        int cells = arcanum.underside.UndersideKeyItem.open(level, center.offset(-1, 1, -2));
        helper.assertTrue(cells == 6, "у площадки — рамка с внутренностью 2×3, а не " + cells);
        arcanum.underside.Underside.buildPlatform(level, center);
        helper.assertTrue(level.getBlockState(center.offset(-1, 1, -2)).is(Reg.UNDERSIDE_PORTAL.get()), "готовую площадку не перестраивают");
        var saved = player.getData(Reg.UNDERSIDE_RETURN.get());
        helper.assertTrue(saved.dimension() == level.dimension() && saved.pos().equals(portal), "запомнено, откуда вошли: " + saved);

        var back = arcanum.underside.Underside.leave(level.getServer(), player, center);
        helper.assertTrue(back.newLevel() == level && BlockPos.containing(back.pos()).equals(portal), "обратно — туда, откуда вошли: " + back.pos());
        player.removeData(Reg.UNDERSIDE_RETURN.get());
        var fallback = arcanum.underside.Underside.leave(level.getServer(), player, portal);
        helper.assertTrue(fallback.newLevel() == level.getServer().overworld(), "без записи — в обычный мир");
        helper.succeed();
    }

    /** Правила (18.3) и данные измерения: ×3 эфир, ×2 Скверна, аура 600, свой тип измерения и биом. */
    @GameTest(template = "empty")
    public static void undersideRules(GameTestHelper helper) {
        var under = arcanum.underside.Underside.LEVEL;
        var over = net.minecraft.world.level.Level.OVERWORLD;
        helper.assertTrue(arcanum.underside.Underside.regenFactor(under) == 3.0 && arcanum.underside.Underside.regenFactor(over) == 1.0, "регенерация ×3");
        helper.assertTrue(arcanum.underside.Underside.corruptionFactor(under) == 2.0 && arcanum.underside.Underside.corruptionFactor(over) == 1.0, "Скверна ×2");
        helper.assertTrue(arcanum.underside.Underside.portalAllowed(under) && arcanum.underside.Underside.portalAllowed(over)
                && !arcanum.underside.Underside.portalAllowed(net.minecraft.world.level.Level.NETHER), "Ключ работает только в мире и в Изнанке");
        var reg = helper.getLevel().registryAccess();
        var biome = reg.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, e("underside")));
        helper.assertTrue(arcanum.aura.AuraBiomes.INSTANCE.baseFor(biome) == 600, "база ауры 600");
        var type = reg.registryOrThrow(Registries.DIMENSION_TYPE).get(e("underside"));
        helper.assertTrue(type != null && !type.hasSkyLight() && type.effectsLocation().equals(e("underside")) && type.ambientLight() > 0,
                "тип измерения: без неба, свои эффекты, ровный свет");
        helper.succeed();
    }

    /** Генерация: шум парящих островов даёт сушу из камня Изнанки. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void undersideIslands(GameTestHelper helper) {
        var reg = helper.getLevel().registryAccess();
        var key = ResourceKey.create(Registries.NOISE_SETTINGS, e("underside"));
        var settings = reg.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(key);
        helper.assertTrue(settings.value().defaultBlock().is(Reg.UNDERSIDE_STONE.get()) && settings.value().defaultFluid().isAir(), "камень и без воды");
        var biome = reg.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, e("underside")));
        var gen = new net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator(new net.minecraft.world.level.biome.FixedBiomeSource(biome), settings);
        var random = net.minecraft.world.level.levelgen.RandomState.create(settings.value(), reg.lookupOrThrow(Registries.NOISE), 1818L);
        var height = net.minecraft.world.level.LevelHeightAccessor.create(0, 256);
        int land = 0, columns = 0;
        for (int x = 0; x < 512; x += 16) for (int z = 0; z < 512; z += 16) {
            columns++;
            int h = gen.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, height, random);
            if (h <= 0) continue;
            land++;
            var column = gen.getBaseColumn(x, z, height, random);
            helper.assertTrue(column.getBlock(h - 1).is(Reg.UNDERSIDE_STONE.get()), "суша — камень Изнанки");
        }
        helper.assertTrue(land > 0 && land < columns, "острова, а не сплошная земля: " + land + " из " + columns);
        helper.succeed();
    }

    // ---------- Изнанка: биомы и декор (п. 4.99) ----------

    private static final String[] UNDERSIDE_BIOMES = {"underside", "underside_veil_forest", "underside_crystal_spires",
            "underside_ash_waste", "underside_jelly_mire"};

    /** Источник биомов из настоящего dimension/underside.json: все пять биомов делят Изнанку, у каждого — аура 600 и лабиринты. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void undersideBiomes(GameTestHelper helper) {
        var level = helper.getLevel();
        var reg = level.registryAccess();
        var res = level.getServer().getResourceManager().getResource(e("dimension/underside.json")).orElseThrow();
        com.google.gson.JsonElement json;
        try (var reader = res.openAsReader()) {
            json = com.google.gson.JsonParser.parseReader(reader);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        var stem = net.minecraft.world.level.dimension.LevelStem.CODEC.parse(
                net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, reg), json).getOrThrow();
        var gen = (net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator) stem.generator();
        var random = net.minecraft.world.level.levelgen.RandomState.create(gen.generatorSettings().value(), reg.lookupOrThrow(Registries.NOISE), 1818L);
        java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        int n = 0;
        for (int x = 0; x < 96; x++) {
            for (int z = 0; z < 96; z++) {
                var b = gen.getBiomeSource().getNoiseBiome(x * 24, 30, z * 24, random.sampler());
                counts.merge(b.unwrapKey().orElseThrow().location().getPath(), 1, Integer::sum);
                n++;
            }
        }
        var biomes = reg.registryOrThrow(Registries.BIOME);
        var labyrinth = net.minecraft.tags.TagKey.create(Registries.BIOME, e("has_labyrinth"));
        for (String name : UNDERSIDE_BIOMES) {
            int c = counts.getOrDefault(name, 0);
            helper.assertTrue(c >= n * 0.05, "биом " + name + " занимает " + c + " из " + n + ": " + counts);
            var holder = biomes.getHolderOrThrow(ResourceKey.create(Registries.BIOME, e(name)));
            helper.assertTrue(holder.is(labyrinth), name + ": лабиринты");
            helper.assertTrue(arcanum.aura.AuraBiomes.INSTANCE.baseFor(holder) == 600, name + ": аура 600");
        }
        helper.assertTrue(counts.size() == UNDERSIDE_BIOMES.length, "чужих биомов нет: " + counts.keySet());
        helper.succeed();
    }

    private static boolean placeFeature(GameTestHelper helper, String id, BlockPos rel, long seed) {
        var level = helper.getLevel();
        var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, e(id)));
        return feature.value().place(level, level.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(seed), helper.absolutePos(rel));
    }

    private static int countAround(GameTestHelper helper, BlockPos rel, int r, int down, int up, java.util.function.Predicate<BlockState> what) {
        int c = 0;
        for (BlockPos p : BlockPos.betweenClosed(rel.offset(-r, -down, -r), rel.offset(r, up, r)))
            if (what.test(helper.getLevel().getBlockState(helper.absolutePos(p)))) c++;
        return c;
    }

    /** Декор высоко над тестом (там пусто и чанк загружен): шпиль на кальците, парящий островок, вуальник на мху, плеть корней. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void undersideFeatures(GameTestHelper helper) {
        BlockPos spire = new BlockPos(2, 70, 2);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            helper.setBlock(spire.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.CALCITE);
        helper.assertTrue(placeFeature(helper, "crystal_spire", spire, 7), "шпиль встал");
        int crystal = countAround(helper, spire, 6, 0, 34, s -> s.is(net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK)
                || s.is(net.minecraft.world.level.block.Blocks.CALCITE));
        helper.assertTrue(crystal >= 16, "шпиль из аметиста и кальцита: " + crystal);
        helper.assertTrue(countAround(helper, spire, 7, 0, 36, s -> s.getBlock() instanceof arcanum.world.SharditeBlock) == 1, "на острие — Шардит");

        BlockPos islet = new BlockPos(2, 120, 2);
        helper.assertTrue(placeFeature(helper, "islet_moss", islet, 11), "островок встал");
        int top = countAround(helper, islet, 5, 0, 0, s -> s.is(Reg.UNDERSIDE_MOSS.get()));
        int body = countAround(helper, islet, 5, 12, 0, s -> s.is(Reg.UNDERSIDE_STONE.get()));
        helper.assertTrue(top >= 9 && body > top, "мох сверху (" + top + "), камень под ним (" + body + ")");
        helper.assertTrue(!placeFeature(helper, "islet_moss", islet.offset(1, 0, 0), 12), "в занятое место островок не встаёт");

        BlockPos tree = new BlockPos(2, 150, 2);
        helper.setBlock(tree.below(), Reg.UNDERSIDE_MOSS.get());
        helper.assertTrue(placeFeature(helper, "veilwood", tree, 3), "вуальник вырос на мху");
        helper.assertTrue(countAround(helper, tree, 0, 0, 5, s -> s.is(Reg.VEILWOOD_LOG.get())) >= 3, "ствол");
        helper.assertTrue(countAround(helper, tree, 8, 0, 14, s -> s.is(Reg.VEIL_LEAVES.get())) > 20, "крона");

        BlockPos ceiling = new BlockPos(2, 190, 2);
        helper.setBlock(ceiling, Reg.UNDERSIDE_STONE.get());
        helper.assertTrue(placeFeature(helper, "veil_roots_hanging", ceiling.below(), 5), "плеть повисла");
        BlockPos p = ceiling.below();
        int len = 0;
        while (helper.getBlockState(p).is(Reg.VEIL_ROOTS.get())) {
            p = p.below();
            len++;
        }
        helper.assertTrue(len >= 1, "длина плети " + len);
        helper.assertTrue(helper.getBlockState(p.above()).getValue(arcanum.underside.flora.VeilRootsBlock.TIP), "внизу — светящийся кончик");
        if (len > 1) helper.assertTrue(!helper.getBlockState(ceiling.below()).getValue(arcanum.underside.flora.VeilRootsBlock.TIP), "выше кончика — плеть");
        helper.succeed();
    }

    /** Растения стоят только на своей почве; корни держатся за потолок, кончик — снизу; саженец вуальника растёт на мху Изнанки. */
    @GameTest(template = "empty_tall", timeoutTicks = 100)
    public static void undersideFlora(GameTestHelper helper) {
        var level = helper.getLevel();
        record Case(net.minecraft.world.level.block.Block plant, net.minecraft.world.level.block.Block soil, boolean ok) {}
        Case[] cases = {new Case(Reg.GLOWCAP.get(), Reg.UNDERSIDE_MOSS.get(), true), new Case(Reg.GLOWCAP.get(), Reg.UNDERSIDE_STONE.get(), false),
                new Case(Reg.GLIMMER_GRASS.get(), Reg.UNDERSIDE_MOSS.get(), true), new Case(Reg.ASH_THISTLE.get(), net.minecraft.world.level.block.Blocks.SOUL_SOIL, true),
                new Case(Reg.ASH_THISTLE.get(), Reg.UNDERSIDE_MOSS.get(), false), new Case(Reg.JELLY_BULB.get(), net.minecraft.world.level.block.Blocks.MUD, true),
                new Case(Reg.JELLY_BULB.get(), net.minecraft.world.level.block.Blocks.CALCITE, false)};
        for (Case c : cases) {
            helper.setBlock(new BlockPos(1, 1, 1), c.soil());
            boolean ok = c.plant().defaultBlockState().canSurvive(level, helper.absolutePos(new BlockPos(1, 2, 1)));
            helper.assertTrue(ok == c.ok(), c.plant().getDescriptionId() + " на " + c.soil().getDescriptionId() + ": " + ok);
        }
        BlockPos top = new BlockPos(3, 10, 3);
        helper.setBlock(top, Reg.UNDERSIDE_STONE.get());
        helper.setBlock(top.below(), Reg.VEIL_ROOTS.get());
        helper.setBlock(top.below(2), Reg.VEIL_ROOTS.get());
        helper.assertTrue(!helper.getBlockState(top.below()).getValue(arcanum.underside.flora.VeilRootsBlock.TIP)
                && helper.getBlockState(top.below(2)).getValue(arcanum.underside.flora.VeilRootsBlock.TIP), "кончик — нижний блок");
        helper.setBlock(top, net.minecraft.world.level.block.Blocks.AIR);
        BlockPos soil = new BlockPos(2, 40, 2); // над коробкой теста: кроне нужен простор
        helper.setBlock(soil, Reg.UNDERSIDE_MOSS.get());
        helper.setBlock(soil.above(), Reg.VEILWOOD_SAPLING.get());
        var sapling = (net.minecraft.world.level.block.SaplingBlock) Reg.VEILWOOD_SAPLING.get();
        for (int i = 0; i < 2; i++)
            sapling.advanceTree(level, helper.absolutePos(soil.above()), helper.getBlockState(soil.above()), net.minecraft.util.RandomSource.create(9));
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getBlockState(top.below()).isAir() && helper.getBlockState(top.below(2)).isAir(), "без потолка корни осыпались");
            helper.assertTrue(helper.getBlockState(soil.above()).is(Reg.VEILWOOD_LOG.get()), "саженец стал вуальником");
        });
    }

    // ---------- п. 4.100: постройки Изнанки ----------

    /** Построить часть целиком (по своей коробке) над площадкой теста. */
    private static arcanum.underside.build.UndersideBuildPiece buildPart(GameTestHelper helper, arcanum.underside.build.UndersideBuildPiece.Part part,
                                                                        arcanum.underside.build.Palette palette, BlockPos rel, int rot, long seed, int variant) {
        var piece = new arcanum.underside.build.UndersideBuildPiece(part, palette, helper.absolutePos(rel), rot, seed, variant);
        piece.build(helper.getLevel(), piece.getBoundingBox(), net.minecraft.util.RandomSource.create(seed));
        return piece;
    }

    /** Убрать постройку, чтобы не мешала следующим тестам. */
    private static void wipe(GameTestHelper helper, arcanum.underside.build.UndersideBuildPiece piece) {
        var b = piece.getBoundingBox();
        var level = helper.getLevel();
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()))
            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
    }

    private static BlockState at(GameTestHelper helper, arcanum.underside.build.UndersideBuildPiece piece, int x, int y, int z) {
        return helper.getLevel().getBlockState(piece.at(x, y, z));
    }

    private static boolean chestWith(GameTestHelper helper, arcanum.underside.build.UndersideBuildPiece piece, int x, int y, int z,
                                     ResourceKey<net.minecraft.world.level.storage.loot.LootTable> loot) {
        return helper.getLevel().getBlockEntity(piece.at(x, y, z)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest
                && loot.equals(chest.getLootTable());
    }

    private static int countIn(GameTestHelper helper, arcanum.underside.build.UndersideBuildPiece piece, java.util.function.Predicate<BlockPos> what) {
        var b = piece.getBoundingBox();
        int c = 0;
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) if (what.test(p)) c++;
        return c;
    }

    /** Дома хутора во всех пяти палитрах и поворотах: дверь по повороту, сундук с добычей, конёк, пустая комната, труба, подбрюшье. */
    @GameTest(template = "empty", batch = "underside_build_house", timeoutTicks = 60)
    public static void undersideHouses(GameTestHelper helper) {
        var palettes = arcanum.underside.build.Palette.UNDERSIDE.toArray(arcanum.underside.build.Palette[]::new);
        List<arcanum.underside.build.UndersideBuildPiece> built = new java.util.ArrayList<>();
        for (int i = 0; i < palettes.length; i++) {
            var p = palettes[i];
            int rot = i % 4, variant = i;
            var h = buildPart(helper, arcanum.underside.build.UndersideBuildPiece.Part.HOUSE, p, new BlockPos(1 + i * 18, 90, 1), rot, 1000 + i, variant);
            built.add(h);
            int hz = arcanum.underside.build.Builds.houseHalf(variant);
            BlockState door = at(helper, h, 0, 1, -hz);
            helper.assertTrue(door.getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                    && door.getValue(net.minecraft.world.level.block.DoorBlock.FACING) == net.minecraft.world.level.block.Rotation.values()[rot].rotate(net.minecraft.core.Direction.SOUTH),
                    p + ": дверь в фасаде, повёрнута с домом: " + door);
            helper.assertTrue(chestWith(helper, h, 0, 1, hz - 1, arcanum.underside.build.Builds.HOUSE_LOOT), p + ": сундук у задней стены");
            helper.assertTrue(at(helper, h, 0, 8, 0).is(p.roof.get()), p + ": конёк кровли");
            helper.assertTrue(at(helper, h, 0, 2, 0).isAir() && at(helper, h, 0, 3, 0).isAir(), p + ": в комнате можно стоять");
            helper.assertTrue(at(helper, h, -3, 1, -1).is(p.masonry.get()), p + ": каменный цоколь");
            if ((variant & 2) == 0) helper.assertTrue(at(helper, h, 2, 11, hz - 1).getBlock() instanceof net.minecraft.world.level.block.CampfireBlock, p + ": дымок над трубой");
            helper.assertTrue(at(helper, h, 0, -3, 0).is(p.base.get()), p + ": подбрюшье под домом");
        }
        built.forEach(h -> wipe(helper, h));
        helper.succeed();
    }

    /** Сторожевые башни: винтовая лестница с местом над головой до верхнего пола, площадка с жаровней или шатёр со шпилем. */
    @GameTest(template = "empty", batch = "underside_build_tower", timeoutTicks = 60)
    public static void undersideTowers(GameTestHelper helper) {
        var kinds = new arcanum.underside.build.Palette[]{arcanum.underside.build.Palette.CRYSTAL, arcanum.underside.build.Palette.ASH};
        for (int v = 0; v <= 1; v++) {
            var p = kinds[v];
            long seed = 2000 + v;
            var t = buildPart(helper, arcanum.underside.build.UndersideBuildPiece.Part.TOWER, p, new BlockPos(1 + v * 20, 90, 1), v * 3, seed, v);
            int h = arcanum.underside.build.Builds.towerHeight(seed);
            helper.assertTrue(at(helper, t, 0, 1, -4).getBlock() instanceof net.minecraft.world.level.block.DoorBlock, p + ": дверь");
            for (int i = 0; i < h; i++) {
                int[] s = arcanum.underside.logic.BuildMath.spiralStep(i);
                helper.assertTrue(at(helper, t, s[0], 1 + i, s[1]).getBlock() instanceof net.minecraft.world.level.block.StairBlock, p + ": ступень " + i);
                helper.assertTrue(at(helper, t, s[0], 2 + i, s[1]).isAir() && at(helper, t, s[0], 3 + i, s[1]).isAir(), p + ": над ступенью " + i + " есть место");
            }
            helper.assertTrue(chestWith(helper, t, -2, 1, 2, arcanum.underside.build.Builds.TOWER_LOOT), p + ": сундук внизу");
            if (v == 0) helper.assertTrue(at(helper, t, 0, h + 1, 0).getBlock() instanceof net.minecraft.world.level.block.CampfireBlock, p + ": жаровня на площадке");
            else helper.assertTrue(at(helper, t, 0, h + 12, 0).is(Blocks.END_ROD), p + ": шпиль над шатром (в коробке постройки)");
            wipe(helper, t);
        }
        helper.succeed();
    }

    /** Замок целиком: проход в воротах, лестницы на стену, фонтан, донжон с троном, библиотекой и сокровищницей, шпили башен. */
    @GameTest(template = "empty", batch = "underside_build_castle", timeoutTicks = 100)
    public static void undersideCastle(GameTestHelper helper) {
        var p = arcanum.underside.build.Palette.MOSS;
        var c = buildPart(helper, arcanum.underside.build.UndersideBuildPiece.Part.CASTLE, p, new BlockPos(1, 90, 1), 1, 3000, 0);
        for (int y = 1; y <= 3; y++)
            for (int z = -14; z <= -13; z++) helper.assertTrue(at(helper, c, 0, y, z).isAir(), "проход в воротах y=" + y + " z=" + z);
        helper.assertTrue(at(helper, c, -9, 6, -12).getBlock() instanceof net.minecraft.world.level.block.StairBlock
                && at(helper, c, 9, 6, -12).getBlock() instanceof net.minecraft.world.level.block.StairBlock, "лестницы на стену");
        helper.assertTrue(!at(helper, c, -9, 6, -13).isAir() && at(helper, c, -9, 7, -13).isAir() && at(helper, c, -9, 8, -13).isAir(), "ход по стене");
        helper.assertTrue(at(helper, c, 1, 0, -6).is(Blocks.WATER), "вода в фонтане");
        helper.assertTrue(at(helper, c, 0, 1, 1).getBlock() instanceof net.minecraft.world.level.block.DoorBlock, "дверь донжона");
        helper.assertTrue(at(helper, c, 0, 2, 10).getBlock() instanceof net.minecraft.world.level.block.StairBlock && !at(helper, c, 0, 1, 10).isAir(), "трон на помосте");
        helper.assertTrue(at(helper, c, 0, 1, 6).getBlock() instanceof net.minecraft.world.level.block.SlabBlock && at(helper, c, 0, 2, 6).isAir(), "стол в зале цел");
        helper.assertTrue(chestWith(helper, c, -3, 7, 2, arcanum.underside.build.Builds.CASTLE_LOOT), "сундук в библиотеке");
        helper.assertTrue(chestWith(helper, c, -2, 13, 10, arcanum.underside.build.Builds.CASTLE_LOOT)
                && chestWith(helper, c, 2, 13, 10, arcanum.underside.build.Builds.CASTLE_LOOT), "два сундука в сокровищнице");
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1})
                helper.assertTrue(at(helper, c, sx * 14, 23, sz * 14).is(Blocks.END_ROD), "шпиль угловой башни " + sx + "," + sz);
        helper.assertTrue(at(helper, c, 0, 32, 6).is(Blocks.END_ROD), "шпиль над донжоном");
        helper.assertTrue(at(helper, c, 0, 25, 6).is(Blocks.CHAIN) && at(helper, c, 0, 24, 6).is(Blocks.LANTERN), "фонарь на цепи в башенке");
        wipe(helper, c);
        helper.succeed();
    }

    /** Руины: обломки стен из камня края и один полузасыпанный сундук с добычей руин. */
    @GameTest(template = "empty", batch = "underside_build_ruins", timeoutTicks = 60)
    public static void undersideRuins(GameTestHelper helper) {
        var kinds = new arcanum.underside.build.Palette[]{arcanum.underside.build.Palette.MIRE, arcanum.underside.build.Palette.CRYSTAL};
        for (int v = 0; v <= 1; v++) {
            var p = kinds[v];
            var r = buildPart(helper, arcanum.underside.build.UndersideBuildPiece.Part.RUINS, p, new BlockPos(1 + v * 24, 90, 1), v, 4000 + v, v);
            var level = helper.getLevel();
            int stone = countIn(helper, r, q -> level.getBlockState(q).is(p.masonry.get()) || level.getBlockState(q).is(p.upper.get()));
            helper.assertTrue(stone >= 25, p + ": обломки стен: " + stone);
            int chests = countIn(helper, r, q -> level.getBlockEntity(q) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity ch
                    && arcanum.underside.build.Builds.RUINS_LOOT.equals(ch.getLootTable()));
            helper.assertTrue(chests == 1, p + ": сундук руин: " + chests);
            wipe(helper, r);
        }
        helper.succeed();
    }

    /** Четыре вида построек есть в реестре структур и в наборах размещения. */
    @GameTest(template = "empty")
    public static void undersideBuildsRegistered(GameTestHelper helper) {
        var reg = helper.getLevel().registryAccess();
        var structures = reg.registryOrThrow(Registries.STRUCTURE);
        var sets = reg.registryOrThrow(Registries.STRUCTURE_SET);
        for (var kind : arcanum.underside.build.UndersideBuildStructure.Kind.values()) {
            var s = structures.get(e("underside_" + kind.getSerializedName()));
            helper.assertTrue(s instanceof arcanum.underside.build.UndersideBuildStructure b && b.kind() == kind, "структура " + kind);
        }
        for (String set : new String[]{"underside_hamlets", "underside_towers", "underside_castles", "underside_ruins"})
            helper.assertTrue(sets.containsKey(e(set)), "набор " + set);
        helper.succeed();
    }

    // ---------- Лабиринты Изнанки (18.2–18.3, п. 4.27) ----------

    /** Комнаты лабиринта: строятся где угодно, поэтому — в обычном мире далеко от остальных тестов. */
    private static List<arcanum.underside.LabyrinthRoomPiece> labyrinthFar(GameTestHelper helper, long seed) {
        BlockPos far = helper.absolutePos(BlockPos.ZERO).offset(9000, 0, 9000);
        return arcanum.underside.LabyrinthStructure.pieces(seed, new ChunkPos(far));
    }

    private static arcanum.underside.LabyrinthRoomPiece room(List<arcanum.underside.LabyrinthRoomPiece> pieces,
                                                            arcanum.underside.logic.LabyrinthLayout.Room type) {
        return pieces.stream().filter(p -> p.room() == type).findFirst().orElseThrow();
    }

    /** Вход: рамка домой открывается Ключом, проёмы — по планировке; арена — Сердце; сокровищница — сундук; «Тишина». */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void labyrinthRooms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long seed = 1818L;
        var pieces = labyrinthFar(helper, seed);
        helper.assertTrue(pieces.size() == 81, "9×9 комнат: " + pieces.size());
        var start = new ChunkPos(helper.absolutePos(BlockPos.ZERO).offset(9000, 0, 9000));
        for (var p : pieces) {
            var box = p.getBoundingBox();
            helper.assertTrue(Math.abs((box.minX() >> 4) - start.x) <= 8 && Math.abs((box.minZ() >> 4) - start.z) <= 8,
                    "комнаты не дальше 8 чанков от начала");
        }
        Room[] built = {Room.ENTRANCE, Room.BOSS, Room.TREASURY, Room.PUZZLE, Room.TRAP};
        for (Room r : built) {
            var piece = room(pieces, r);
            piece.build(level, piece.getBoundingBox(), level.random);
        }
        var entrance = room(pieces, Room.ENTRANCE);
        BlockPos at = arcanum.underside.Labyrinths.entrance(seed, start.toLong());
        helper.assertTrue(entrance.getBoundingBox().isInside(at), "точка входа — во входной комнате");
        helper.assertTrue(level.getBlockState(at.below()).is(Reg.STEADFAST_MASONRY.get()) && level.getBlockState(at).isAir(), "пол и место для игрока");
        var min = new BlockPos(entrance.getBoundingBox().minX(), entrance.getBoundingBox().minY(), entrance.getBoundingBox().minZ());
        int cells = arcanum.underside.UndersideKeyItem.open(level, min.offset(7, 1, 14));
        helper.assertTrue(cells == 6, "рамка домой у южной стены — 2×3, а не " + cells);
        int[] dirs = {arcanum.underside.logic.LabyrinthLayout.N, arcanum.underside.logic.LabyrinthLayout.E,
                arcanum.underside.logic.LabyrinthLayout.S, arcanum.underside.logic.LabyrinthLayout.W};
        BlockPos[] doorAt = {min.offset(7, 2, 0), min.offset(15, 2, 7), min.offset(7, 2, 15), min.offset(0, 2, 7)};
        for (int i = 0; i < 4; i++) {
            boolean open = (entrance.doors() & dirs[i]) != 0;
            var state = level.getBlockState(doorAt[i]);
            helper.assertTrue(open ? state.isAir() : state.is(Reg.STEADFAST_MASONRY.get()) || state.is(Reg.STEADFAST_RUNE.get()),
                    "проём " + i + (open ? " открыт" : " закрыт") + ": " + state);
        }
        var boss = room(pieces, Room.BOSS);
        BlockPos heart = new BlockPos(boss.getBoundingBox().minX() + 8, boss.getBoundingBox().minY() + 1, boss.getBoundingBox().minZ() + 8);
        helper.assertTrue(level.getBlockEntity(heart) instanceof arcanum.underside.LabyrinthHeartBlockEntity h && h.start() == start.toLong(),
                "Сердце лабиринта на арене помнит свой лабиринт");
        helper.assertTrue(boss.getBoundingBox().getYSpan() == arcanum.underside.logic.LabyrinthMath.ARENA_HEIGHT, "арена выше обычных комнат");
        var treasury = room(pieces, Room.TREASURY);
        BlockPos chest = new BlockPos(treasury.getBoundingBox().minX() + 8, treasury.getBoundingBox().minY() + 1, treasury.getBoundingBox().minZ() + 8);
        helper.assertTrue(level.getBlockEntity(chest) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity c
                && arcanum.underside.LabyrinthRoomPiece.TREASURY.equals(c.getLootTable()), "сундук сокровищницы с добычей");
        var puzzle = pieces.stream().filter(p -> p.puzzle() == arcanum.underside.logic.LabyrinthLayout.Puzzle.SILENCE).findFirst().orElseThrow();
        if (puzzle != room(pieces, Room.PUZZLE)) puzzle.build(level, puzzle.getBoundingBox(), level.random);
        var nodes = level.getEntitiesOfClass(AuraNode.class, net.minecraft.world.phys.AABB.of(puzzle.getBoundingBox()));
        helper.assertTrue(nodes.size() == 1 && nodes.get(0).nodeType() == NodeType.SILENT, "в «Тишине» — Безмолвный узел");
        BlockPos spawner = new BlockPos(puzzle.getBoundingBox().minX() + 3, puzzle.getBoundingBox().minY() + 1, puzzle.getBoundingBox().minZ() + 12);
        helper.assertTrue(level.getBlockState(spawner).is(Blocks.SPAWNER), "рассадник порченых");
        var trap = room(pieces, Room.TRAP);
        int runes = 0;
        for (BlockPos p : BlockPos.betweenClosed(trap.getBoundingBox().minX(), trap.getBoundingBox().minY(), trap.getBoundingBox().minZ(),
                trap.getBoundingBox().maxX(), trap.getBoundingBox().minY(), trap.getBoundingBox().maxZ())) {
            if (level.getBlockState(p).is(Reg.TRAP_RUNE.get())) runes++;
        }
        helper.assertTrue(runes >= 5, "в ловушке — руны в полу: " + runes);
        nodes.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Незыблемая кладка: не ломается ни рукой, ни Разломом, не взрывается, не двигается поршнем. */
    @GameTest(template = "empty")
    public static void steadfastMasonry(GameTestHelper helper) {
        BlockPos rel = new BlockPos(2, 2, 2);
        for (Block b : new Block[]{Reg.STEADFAST_MASONRY.get(), Reg.STEADFAST_RUNE.get(), Reg.TRAP_RUNE.get(), Reg.LABYRINTH_HEART.get()}) {
            helper.setBlock(rel, b);
            BlockPos pos = helper.absolutePos(rel);
            BlockState state = helper.getLevel().getBlockState(pos);
            helper.assertTrue(state.getDestroySpeed(helper.getLevel(), pos) < 0, b + " ломается");
            helper.assertTrue(b.getExplosionResistance() >= 3600000f, b + " взрывается");
            helper.assertTrue(state.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK, b + " двигается");
            helper.assertTrue(!Casting.canRift(helper.getLevel(), pos, state, ItemStack.EMPTY), b + " берёт Разлом");
            helper.assertTrue(state.is(net.minecraft.tags.BlockTags.WITHER_IMMUNE), b + " ломает Иссушитель");
        }
        helper.succeed();
    }

    /** Руна-ловушка: игрок встал — через секунду вспышка бьёт стоящих рядом и гаснет. */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void trapRuneBursts(GameTestHelper helper) {
        BlockPos rune = new BlockPos(2, 1, 2);
        helper.setBlock(rune, Reg.TRAP_RUNE.get());
        var pig = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 2, 2));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos pos = helper.absolutePos(rune);
        Reg.TRAP_RUNE.get().stepOn(helper.getLevel(), pos, helper.getLevel().getBlockState(pos), player);
        helper.assertTrue(helper.getBlockState(rune).getValue(arcanum.underside.TrapRuneBlock.LIT), "руна загорелась");
        float before = pig.getHealth();
        helper.runAfterDelay(arcanum.underside.TrapRuneBlock.FUSE + 2, () -> {
            helper.assertTrue(pig.getHealth() < before, "вспышка ранила стоящего рядом");
            helper.assertTrue(!helper.getBlockState(rune).getValue(arcanum.underside.TrapRuneBlock.LIT), "руна погасла");
            Reg.TRAP_RUNE.get().stepOn(helper.getLevel(), pos, helper.getLevel().getBlockState(pos), player);
            helper.assertTrue(!helper.getBlockState(rune).getValue(arcanum.underside.TrapRuneBlock.LIT), "остывает — снова не взводится");
            pig.discard();
            helper.succeed();
        });
    }

    /** Сердце лабиринта будит босса арены; пали все части — пройдено: сундук, отметка времени, через час закрыт. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void labyrinthHeartBoss(GameTestHelper helper) {
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.LABYRINTH_HEART.get());
        ServerLevel level = helper.getLevel();
        long start = new ChunkPos(helper.absolutePos(rel)).toLong() ^ 0x5A5AL;
        var heart = (arcanum.underside.LabyrinthHeartBlockEntity) helper.getBlockEntity(rel);
        heart.setStart(start);
        heart.setBoss(arcanum.underside.logic.LabyrinthLayout.Boss.DAUGHTER);
        heart.wake(level);
        var bosses = heart.bosses(level);
        helper.assertTrue(bosses.size() == 1 && bosses.get(0) instanceof arcanum.boss.SlimeDaughter, "проснулась дочь Матери: " + bosses);
        var mother = (arcanum.boss.SlimeDaughter) bosses.get(0);
        helper.assertTrue(mother.kind() == arcanum.boss.SlimeDaughter.Kind.values()[arcanum.boss.logic.BossMath.daughterVariant(start)],
                "какая дочь — по началу лабиринта: " + mother.kind());
        helper.assertTrue(helper.absolutePos(rel).equals(mother.heart()) && mother.getHealth() >= arcanum.boss.logic.BossMath.DAUGHTER_HEALTH,
                "дочь помнит Сердце, здоровье 160+: " + mother.getHealth());
        helper.assertTrue(helper.getBlockState(rel).getValue(arcanum.underside.LabyrinthHeartBlock.PHASE) == arcanum.underside.LabyrinthHeartBlock.Phase.AWAKE, "проснулось");
        mother.discard();
        helper.assertTrue(heart.bossesAlive(level) == 0, "босс пал");
        heart.pass(level);
        helper.assertTrue(helper.getBlockState(rel).getValue(arcanum.underside.LabyrinthHeartBlock.PHASE) == arcanum.underside.LabyrinthHeartBlock.Phase.PASSED, "пройдено");
        helper.assertTrue(helper.getBlockEntity(rel.north(2)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity c
                && arcanum.underside.LabyrinthHeartBlockEntity.REWARD.equals(c.getLootTable()), "сундук с наградой");
        var data = arcanum.underside.LabyrinthData.get(level.getServer());
        long at = data.passedAt(start);
        helper.assertTrue(at > 0, "время прохождения записано");
        helper.assertTrue(!data.closed(start, at + arcanum.underside.LabyrinthData.resetMs() - 1) && data.closed(start, at + arcanum.underside.LabyrinthData.resetMs()),
                "закрывается через час");
        // Второе Сердце — с голосом Хора (п. 4.85): один солист, голос — по началу лабиринта; без игроков сброс уносит его.
        BlockPos rel2 = new BlockPos(2, 1, 4);
        helper.setBlock(rel2, Reg.LABYRINTH_HEART.get());
        var heart2 = (arcanum.underside.LabyrinthHeartBlockEntity) helper.getBlockEntity(rel2);
        heart2.setStart(start + 17);
        heart2.setBoss(arcanum.underside.logic.LabyrinthLayout.Boss.CHOIR);
        heart2.wake(level);
        var choir = heart2.bosses(level);
        helper.assertTrue(choir.size() == 1 && choir.get(0) instanceof arcanum.boss.ChoirSinger s && s.solo() && s.voice() == heart2.voice()
                && s.getHealth() >= arcanum.boss.logic.BossMath.SOLO_HEALTH, "голос-солист: " + choir);
        heart2.reset(level);
        helper.assertTrue(heart2.bossesAlive(level) == 0, "сброс уносит голос");
        helper.assertTrue(helper.getBlockState(rel2).getValue(arcanum.underside.LabyrinthHeartBlock.PHASE) == arcanum.underside.LabyrinthHeartBlock.Phase.DORMANT, "Сердце снова спит");
        helper.succeed();
    }

    /** Поиск лабиринта для Ключа: тем же генератором, что у Изнанки; занятый пропускается — находится следующий. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void labyrinthLocate(GameTestHelper helper) {
        var reg = helper.getLevel().registryAccess();
        var key = ResourceKey.create(Registries.NOISE_SETTINGS, e("underside"));
        var settings = reg.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(key);
        var biome = reg.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, e("underside")));
        var source = new net.minecraft.world.level.biome.FixedBiomeSource(biome);
        var random = net.minecraft.world.level.levelgen.RandomState.create(settings.value(), reg.lookupOrThrow(Registries.NOISE), 1818L);
        var state = net.minecraft.world.level.chunk.ChunkGeneratorStructureState.createForNormal(random, 1818L, source,
                reg.lookupOrThrow(Registries.STRUCTURE_SET));
        helper.assertTrue(state.possibleStructureSets().stream().anyMatch(s -> s.is(arcanum.underside.Labyrinths.SET)),
                "набор лабиринтов возможен в биоме Изнанки");
        var placement = (net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement)
                reg.registryOrThrow(Registries.STRUCTURE_SET).get(arcanum.underside.Labyrinths.SET).placement();
        var first = arcanum.underside.Labyrinths.locate(state, placement, 0, 0, s -> true);
        helper.assertTrue(first.isPresent(), "лабиринт найден");
        helper.assertTrue(placement.isStructureChunk(state, first.get().x, first.get().z), "в найденном чанке — начало лабиринта");
        long taken = first.get().toLong();
        var second = arcanum.underside.Labyrinths.locate(state, placement, 0, 0, s -> s != taken);
        helper.assertTrue(second.isPresent() && second.get().toLong() != taken, "занятый пропущен");
        int dist = Math.max(Math.abs(first.get().x), Math.abs(first.get().z));
        helper.assertTrue(dist <= 40, "ближайший — рядом: " + first.get());
        var a = first.get();
        var b = second.get();
        helper.assertTrue(Math.max(Math.abs(a.x - b.x), Math.abs(a.z - b.z)) >= 9, "лабиринты не налезают друг на друга");
        helper.succeed();
    }

    /** Клетки портала помнят лабиринт Ключа. */
    @GameTest(template = "empty_tall")
    public static void portalRemembersLabyrinth(GameTestHelper helper) {
        etherFrame(helper);
        int cells = arcanum.underside.UndersideKeyItem.open(helper.getLevel(), helper.absolutePos(new BlockPos(1, 2, 2)), 4242L);
        helper.assertTrue(cells == 6, "портал открыт");
        helper.assertTrue(helper.getBlockEntity(new BlockPos(2, 4, 2)) instanceof arcanum.underside.UndersidePortalBlockEntity be
                && be.start() != null && be.start() == 4242L, "клетка помнит лабиринт");
        helper.succeed();
    }

    /** Сундук потерь: вещи у точки входа, по 54 слота, сначала в свой же сундук; чужой не откроет; пустой исчезает. */
    @GameTest(template = "empty")
    public static void lossChest(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(new BlockPos(2, 2, 2));
        java.util.UUID owner = java.util.UUID.randomUUID();
        List<ItemStack> stacks = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) stacks.add(new ItemStack(Items.COBBLESTONE, 1 + i % 64));
        var rest = arcanum.underside.Labyrinths.storeLoss(level, anchor, owner, stacks);
        helper.assertTrue(rest.isEmpty(), "всё поместилось: осталось " + rest.size());
        List<arcanum.underside.LossChestBlockEntity> chests = new java.util.ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-3, -1, -3), anchor.offset(3, 1, 3))) {
            if (level.getBlockEntity(p) instanceof arcanum.underside.LossChestBlockEntity c) {
                chests.add(c);
                helper.assertTrue(p.distSqr(anchor) >= 4, "не на самой точке входа");
            }
        }
        helper.assertTrue(chests.size() == 2, "60 стопок — 2 сундука, а не " + chests.size());
        int total = chests.stream().mapToInt(c -> 54 - c.freeSlots()).sum();
        helper.assertTrue(total == 60, "все 60 стопок на месте: " + total);
        arcanum.underside.Labyrinths.storeLoss(level, anchor, owner, List.of(new ItemStack(Items.DIAMOND, 3)));
        int after = 0;
        for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-3, -1, -3), anchor.offset(3, 1, 3))) {
            if (level.getBlockEntity(p) instanceof arcanum.underside.LossChestBlockEntity) after++;
        }
        helper.assertTrue(after == 2, "новая потеря — в свой же сундук");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var chest = chests.get(0);
        helper.assertTrue(chest.canOpen(player) == player.hasPermissions(2), "чужой сундук не открыть");
        chest.setOwner(player.getUUID());
        helper.assertTrue(chest.canOpen(player), "свой — можно");
        var view = chest.view();
        for (int i = 0; i < view.getContainerSize(); i++) view.removeItemNoUpdate(i);
        BlockPos chestPos = chest.getBlockPos();
        view.stopOpen(player);
        helper.assertTrue(!level.getBlockState(chestPos).is(Reg.LOSS_CHEST.get()), "опустевший сундук исчезает");
        helper.succeed();
    }

    // ---------- Боссы тира 4, головоломки 18.4, Безмолвный амулет (п. 4.28) ----------

    private static arcanum.boss.MotherOfSlime mother(GameTestHelper helper, BlockPos rel) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        var m = Reg.MOTHER_OF_SLIME.get().create(level);
        BlockPos at = helper.absolutePos(rel);
        m.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        m.setArena(at, null);
        m.setNoAi(true);
        m.scaleHealth(level);
        level.addFreshEntity(m);
        return m;
    }

    private static void strike(net.minecraft.world.entity.LivingEntity e, net.minecraft.world.damagesource.DamageSource source, float amount) {
        e.invulnerableTime = 0;
        e.hurt(source, amount);
    }

    private static net.minecraft.world.entity.animal.Pig pig(GameTestHelper helper, BlockPos rel) {
        var p = helper.spawn(net.minecraft.world.entity.EntityType.PIG, rel);
        p.setNoAi(true);
        return p;
    }

    /** Хлыст бьёт в дуге перед ней (за спиной — нет) и вязнет; сгустки летят к цели, упавший — оставляет слизь. */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void motherLashAndGlobs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 1));
        m.setYRot(0f); // смотрит на юг (+z)
        var front = pig(helper, new BlockPos(2, 1, 4));
        var back = pig(helper, new BlockPos(2, 1, 0));
        float hf = front.getHealth(), hb = back.getHealth();
        helper.assertTrue(m.lash(level) == 1, "хлыст задел одного — того, что впереди");
        helper.assertTrue(front.getHealth() < hf && back.getHealth() == hb, "впереди ранен, сзади цел");
        helper.assertTrue(front.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "и вязнет");
        var globs = m.spit(level, front, 3, true);
        helper.assertTrue(globs.size() == 3 && globs.stream().allMatch(g -> g.getOwner() == m), "три сгустка, её");
        for (var g : globs) g.discard();
        BlockPos spot = helper.absolutePos(new BlockPos(0, 1, 4));
        level.addFreshEntity(arcanum.boss.SlimeGlob.falling(level, m, spot.getX() + 0.5, spot.getY() + 4, spot.getZ() + 0.5, 5f));
        helper.succeedWhen(() -> helper.assertTrue(level.getBlockState(spot).is(Reg.CORRUPTED_OOZE.get()), "упавший сгусток растёкся слизью"));
    }

    /** Объятие: пойманный внутри неё и сам не выйдет; 30 урона по ней — выплёвывает. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void motherEmbrace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 2));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 3));
        player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(m.grab(level, player), "поймала");
        helper.assertTrue(player.getVehicle() == m && m.held() == player, "пойманный — в ней");
        player.stopRiding();
        helper.assertTrue(player.getVehicle() == m, "сам не выбрался");
        strike(m, level.damageSources().generic(), 18f);
        strike(m, level.damageSources().generic(), 14f);
        helper.assertTrue(m.heldDamage() >= arcanum.boss.logic.BossMath.EMBRACE_BREAK, "урон по ней копится: " + m.heldDamage());
        helper.succeedWhen(() -> helper.assertTrue(player.getVehicle() == null && m.held() == null, "выплюнула"));
    }

    /** п. 4.88: пузырь ловит и через 2 сек лопается с уроном и Тошнотой; удар лопает пузырь; на арене не больше пяти. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "mother_bubble")
    public static void motherBubble(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 0));
        var victim = pig(helper, new BlockPos(2, 1, 4));
        float hp = victim.getHealth();
        var b = arcanum.boss.SlimeBubble.create(level, m, victim.position().add(0, 1.0, 0), victim);
        level.addFreshEntity(b);
        var spare = arcanum.boss.SlimeBubble.create(level, m, victim.position().add(-2, 3, 0), null);
        level.addFreshEntity(spare);
        strike(spare, level.damageSources().generic(), 1f);
        helper.assertTrue(spare.isRemoved(), "удар лопает пузырь");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(b.holds(victim), "поймал"))
                .thenWaitUntil(() -> helper.assertTrue(b.isRemoved(), "лопнул"))
                .thenExecute(() -> {
                    helper.assertTrue(victim.getHealth() <= hp - arcanum.boss.logic.BossMath.BUBBLE_DAMAGE + 0.01f, "с уроном: " + victim.getHealth());
                    helper.assertTrue(victim.hasEffect(net.minecraft.world.effect.MobEffects.CONFUSION), "и мутит");
                    var blown = m.blowBubbles(level, victim);
                    helper.assertTrue(blown.size() == arcanum.boss.logic.BossMath.BUBBLE_COUNT, "выдула " + blown.size());
                    var more = m.blowBubbles(level, victim);
                    helper.assertTrue(more.size() == arcanum.boss.logic.BossMath.BUBBLE_MAX - arcanum.boss.logic.BossMath.BUBBLE_COUNT,
                            "не больше пяти: ещё " + more.size());
                    for (var x : m.bubbles(level)) x.discard();
                    victim.discard();
                })
                .thenSucceed();
    }

    /** п. 4.88: щупальце — пока пол пузырится, не задеть; вырывается (урон тому, кто над ним), хлещет вокруг; Пламя срубает. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "mother_tendril")
    public static void motherTendril(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(0, 1, 0));
        var victim = pig(helper, new BlockPos(3, 1, 3));
        var side = pig(helper, new BlockPos(3, 1, 1));
        float hv = victim.getHealth(), hs = side.getHealth();
        var t = arcanum.boss.SlimeTendril.create(level, m, victim.position());
        level.addFreshEntity(t);
        float th = t.getHealth();
        strike(t, level.damageSources().generic(), 5f);
        helper.assertTrue(t.getHealth() == th, "пока пол пузырится — не задеть");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(t.risen(), "вырвалось"))
                .thenExecute(() -> {
                    helper.assertTrue(victim.getHealth() <= hv - arcanum.boss.logic.BossMath.TENDRIL_RISE_DAMAGE + 0.01f, "удар снизу: " + victim.getHealth());
                    helper.assertTrue(side.getHealth() == hs, "в двух блоках — цел");
                })
                .thenWaitUntil(() -> helper.assertTrue(side.getHealth() < hs, "хлещет вокруг"))
                .thenExecute(() -> {
                    strike(t, level.damageSources().inFire(), arcanum.boss.logic.BossMath.TENDRIL_HEALTH / 2);
                    helper.assertTrue(t.isDeadOrDying(), "Пламя срубает вдвое быстрее");
                    victim.discard();
                    side.discard();
                })
                .thenSucceed();
    }

    /** п. 4.88: зов тянет к ней того, кто на неё смотрит; отвернувшегося — нет. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "mother_lure")
    public static void motherLure(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 0));
        var looking = pig(helper, new BlockPos(2, 1, 4));
        var away = pig(helper, new BlockPos(4, 1, 4));
        looking.setYRot(180f);
        looking.setYHeadRot(180f);
        looking.setXRot(-15f);
        away.setYRot(0f);
        away.setYHeadRot(0f);
        helper.assertTrue(m.looksAtHer(looking) && !m.looksAtHer(away), "один смотрит на неё, другой — нет");
        m.lure(level);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(looking.getDeltaMovement().z < -0.05, "смотрящего тянет: " + looking.getDeltaMovement()))
                .thenExecute(() -> {
                    helper.assertTrue(away.getDeltaMovement().horizontalDistance() < 0.05, "отвернувшегося — нет: " + away.getDeltaMovement());
                    helper.assertTrue(m.luring(), "зов идёт");
                    looking.discard();
                    away.discard();
                })
                .thenSucceed();
    }

    /** п. 4.88: гейзеры — лужа её слизи под свиньёй взрывается: урон, лужа уходит. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "mother_geyser")
    public static void motherGeyser(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(0, 1, 0));
        // п. 4.101: только своя площадка — лужи соседних тестов (сгустки колонн) не в счёт
        m.setArena(helper.absolutePos(new BlockPos(0, 1, 0)), null, 5.0);
        var victim = pig(helper, new BlockPos(3, 1, 3));
        BlockPos pool = helper.absolutePos(new BlockPos(3, 1, 3));
        helper.assertTrue(m.layOoze(level, pool), "лужа под свиньёй");
        float hp = victim.getHealth();
        int n = m.geysers(level);
        helper.assertTrue(n == 1 && m.geysersPending() == 1, "один гейзер — из лужи: " + n);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(m.geysersPending() == 0, "ударил"))
                .thenExecute(() -> {
                    helper.assertTrue(victim.getHealth() <= hp - arcanum.boss.logic.BossMath.GEYSER_DAMAGE + 0.01f, "столб ранит: " + victim.getHealth());
                    helper.assertTrue(!level.getBlockState(pool).is(Reg.CORRUPTED_OOZE.get()), "лужа ушла в гейзер");
                    victim.discard();
                })
                .thenSucceed();
    }

    /** п. 4.96: прилив — вал сходится к середине: кто на полу — ранен, кто на кувшинке (блок выше) — цел. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "mother_tide")
    public static void motherTide(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 2));
        m.setArena(helper.absolutePos(new BlockPos(2, 1, 2)), null, 4.0);
        helper.setBlock(new BlockPos(0, 1, 0), Blocks.MOSS_BLOCK);
        var ground = pig(helper, new BlockPos(4, 1, 4));
        var pad = pig(helper, new BlockPos(0, 2, 0));
        m.tide(level);
        helper.assertTrue(m.tideRadius() > 4, "вал начинается у стен: " + m.tideRadius());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(m.tideRadius() < 0, "вал сошёлся"))
                .thenExecute(() -> {
                    helper.assertTrue(ground.getHealth() < ground.getMaxHealth(), "на полу — ранен");
                    helper.assertTrue(pad.getHealth() == pad.getMaxHealth(), "на кувшинке — цел");
                    ground.discard();
                    pad.discard();
                    m.discard();
                })
                .thenSucceed();
    }

    /** п. 4.96: зов колонн — вне Чертога шесть точек на краю арены бросают сгустки по дуге в цель. */
    @GameTest(template = "empty_tall", timeoutTicks = 120, batch = "mother_columns")
    public static void motherColumns(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        guardianChunks(helper, true);
        // площадка обнесена барьером (и сверху) — точки бросков внутри неё: поводок 2, высокий шаблон
        var m = mother(helper, new BlockPos(2, 1, 2));
        m.setArena(helper.absolutePos(new BlockPos(2, 1, 2)), null, 2.0);
        var victim = pig(helper, new BlockPos(4, 1, 0));
        helper.assertTrue(m.columnTops().size() == 6, "вне Чертога — шесть точек");
        var globs = m.columns(level, victim);
        helper.assertTrue(globs.size() == arcanum.boss.logic.BossMath.COLUMN_SHOTS, "сгустков: " + globs.size());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(globs.stream().allMatch(net.minecraft.world.entity.Entity::isRemoved), "сгустки упали"))
                .thenExecute(() -> {
                    helper.assertTrue(victim.getHealth() < victim.getMaxHealth(), "мишень ранена");
                    victim.discard();
                    m.discard();
                    for (BlockPos p : BlockPos.betweenClosed(helper.absolutePos(new BlockPos(-2, 0, -2)), helper.absolutePos(new BlockPos(6, 3, 6)))) {
                        if (level.getBlockState(p).is(Reg.CORRUPTED_OOZE.get())) level.removeBlock(p, false);
                    }
                    guardianChunks(helper, false);
                })
                .thenSucceed();
    }

    /** Растворение: в полу урон не проходит, у цели — выныривает с ударом; дети вливаются в неё и лечат (своя партия: Матерь велика, соседние тесты задевали её). */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "mother_melt")
    public static void motherMeltAndBrood(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 0));
        var target = pig(helper, new BlockPos(2, 1, 4));
        float before = target.getHealth();
        m.setTarget(target);
        m.forceAction(arcanum.boss.SlimeMaiden.Action.MELT);
        float[] hp0 = new float[1];
        net.minecraft.world.entity.Entity[] kid = new net.minecraft.world.entity.Entity[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(m.melted(), "растворилась"))
                .thenExecute(() -> {
                    float hp = m.getHealth();
                    strike(m, level.damageSources().generic(), 10f);
                    helper.assertTrue(m.getHealth() == hp, "в полу урон не проходит");
                })
                .thenWaitUntil(() -> helper.assertTrue(!m.melted(), "вынырнула"))
                .thenExecute(() -> {
                    helper.assertTrue(target.getHealth() <= before - arcanum.boss.logic.BossMath.ERUPT_DAMAGE + 0.01f, "удар из-под пола: " + target.getHealth());
                    helper.assertTrue(m.distanceTo(target) < 2.5, "вынырнула у цели");
                    target.discard();
                    m.setTarget(null);
                    strike(m, level.damageSources().generic(), 40f);
                    var kids = m.birth(level, 2);
                    helper.assertTrue(kids.size() == 2 && m.brood(level).size() == 2, "родила двоих");
                    kids.get(0).discard();
                    kids.get(1).setNoAi(true);
                    kids.get(1).setPersistenceRequired(); // п. 4.101: без игрока в 128 блоках слизень деспавнится, а не вливается
                    kids.get(1).tickCount = 100;
                    kid[0] = kids.get(1);
                    kids.get(1).moveTo(m.getX(), m.getY(), m.getZ());
                    hp0[0] = m.getHealth();
                })
                .thenWaitUntil(() -> helper.assertTrue(m.brood(level).isEmpty(), "ребёнок влился в неё"))
                .thenExecute(() -> helper.assertTrue(m.getHealth() - hp0[0] >= arcanum.boss.logic.BossMath.BROOD_HEAL - 0.01f,
                        "и вылечил: " + hp0[0] + " → " + m.getHealth() + " из " + m.getMaxHealth() + ", ребёнок: " + kid[0].getRemovalReason()
                                + " в " + String.format("%.1f", kid[0].distanceTo(m))))
                .thenSucceed();
    }

    /** Пламя — урон ×2, Свет жжёт, на полу — порченая слизь; фазы по здоровью; Матерь роняет Банку Скверны ×64 и Ядро Порчи. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void motherWeaknessesAndReward(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var m = mother(helper, new BlockPos(2, 1, 2));
        float hp = m.getHealth();
        strike(m, level.damageSources().inFire(), 5f);
        helper.assertTrue(Math.abs(hp - m.getHealth() - 10f) < 0.01f, "огонь бьёт вдвое: " + (hp - m.getHealth()));
        hp = m.getHealth();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        var wisp = arcanum.staff.WispLight.create(level, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 1f);
        level.addFreshEntity(wisp);
        m.invulnerableTime = 0;
        helper.assertTrue(m.burnInLight(level) && hp - m.getHealth() >= arcanum.boss.logic.BossMath.LIGHT_DAMAGE - 0.01f, "огонёк Фонаря жжёт");
        wisp.discard();
        BlockPos ooze = helper.absolutePos(new BlockPos(0, 1, 0));
        helper.assertTrue(m.layOoze(level, ooze), "слизь ложится на пол");
        helper.assertTrue(!arcanum.underside.CorruptedOozeBlock.place(level, ooze.above(3)), "в воздухе не ложится");
        helper.assertTrue(!m.layOoze(level, ooze.offset(30, 0, 0)), "за пределами зала — нет");
        helper.assertTrue(Reg.CORRUPTED_OOZE.get().getSpeedFactor() < 0.5f, "слизь замедляет");
        helper.assertTrue(level.getBlockTicks().hasScheduledTick(ooze, Reg.CORRUPTED_OOZE.get()), "и сама высохнет");
        helper.assertTrue(m.phase() == 1, "первая фаза");
        m.setHealth(m.getMaxHealth() * 0.5f);
        helper.assertTrue(m.phase() == 2, "на половине — вторая");
        m.setHealth(m.getMaxHealth() * 0.2f);
        helper.assertTrue(m.phase() == 3, "у края — третья");
        m.kill();
        var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(6));
        boolean jar = false, core = false;
        for (var d : drops) {
            ItemStack s = d.getItem();
            var j = s.get(Reg.JAR_DATA.get());
            if (s.is(Reg.ESSENCE_JAR_ITEM.get()) && j != null && j.amount() == 64 && j.essence().map(e("corruptio")::equals).orElse(false)) jar = true;
            if (s.is(Reg.CORRUPTION_CORE.get())) core = true;
            d.discard();
        }
        helper.assertTrue(jar && core, "дроп: Банка Скверны ×64 и Ядро Порчи — " + drops.size());
        helper.succeed();
    }

    private static arcanum.boss.SlimeDaughter daughter(GameTestHelper helper, BlockPos rel, arcanum.boss.SlimeDaughter.Kind kind) {
        ServerLevel level = helper.getLevel();
        var d = Reg.SLIME_DAUGHTER.get().create(level);
        BlockPos at = helper.absolutePos(rel);
        d.setKind(kind);
        d.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        d.setArena(at, null);
        d.setNoAi(true);
        level.addFreshEntity(d);
        return d;
    }

    private static void daughterFloor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
    }

    private static final arcanum.boss.SlimeDaughter.Kind CAUSTIC = arcanum.boss.SlimeDaughter.Kind.CAUSTIC,
            MIRE = arcanum.boss.SlimeDaughter.Kind.MIRE, BROOD = arcanum.boss.SlimeDaughter.Kind.BROOD;

    /** п. 4.95: прыжок — метка у цели, шлепок бьёт рядом, кольцо брызг докатывается до дальнего. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "daughter_leap")
    public static void daughterLeapAndSplash(GameTestHelper helper) {
        daughterFloor(helper);
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, new BlockPos(0, 1, 0), CAUSTIC);
        var target = pig(helper, new BlockPos(3, 1, 3));
        var far = pig(helper, new BlockPos(0, 1, 4));
        var to = d.aimLeap(level, target);
        helper.assertTrue(to.distanceTo(target.position()) < 0.01, "метка — у цели: " + to);
        helper.assertTrue(d.land(level) == 1 && target.getHealth() < target.getMaxHealth(), "шлепок задел цель");
        helper.assertTrue(far.getHealth() == far.getMaxHealth(), "дальний цел до волны");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(far.getHealth() < far.getMaxHealth(), "кольцо брызг докатилось"))
                .thenExecute(() -> {
                    for (var e : List.of(d, target, far)) e.discard();
                })
                .thenSucceed();
    }

    /** п. 4.120: цель стоит за грудой слизи — дочь приземляется на груду или рядом, но не внутрь неё. */
    @GameTest(template = "empty_tall", timeoutTicks = 60, batch = "daughter_leap_pile")
    public static void daughterLandsOutsidePiles(GameTestHelper helper) {
        daughterFloor(helper);
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, new BlockPos(1, 1, 1), CAUSTIC);
        var target = pig(helper, new BlockPos(3, 1, 3));
        for (int x = 2; x < 5; x++) for (int z = 2; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.SLIME_BLOCK);
        var low = d.aimLeap(level, target);
        helper.assertTrue(level.noCollision(d, d.getBoundingBox().move(low.subtract(d.position())).deflate(0.06)), "место свободно: " + low);
        helper.assertTrue(Math.abs(low.y - d.getY() - 1) < 0.01, "встанет на груду: " + low);
        for (int x = 2; x < 5; x++) for (int z = 2; z < 5; z++) for (int y = 2; y < 5; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.SLIME_BLOCK);
        var high = d.aimLeap(level, target);
        helper.assertTrue(level.noCollision(d, d.getBoundingBox().move(high.subtract(d.position())).deflate(0.06)), "у высокой груды — рядом: " + high);
        d.discard();
        target.discard();
        helper.succeed();
    }

    /** п. 4.95: Едкая — кристаллы бегут к цели и травят; кислотный дождь над другим. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "daughter_caustic")
    public static void causticCrystalsAndAcid(GameTestHelper helper) {
        daughterFloor(helper);
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, new BlockPos(0, 1, 2), CAUSTIC);
        var target = pig(helper, new BlockPos(4, 1, 2));
        var other = pig(helper, new BlockPos(1, 1, 4));
        helper.assertTrue(d.crystals(level, target) == 3, "три полосы веером");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(target.getHealth() < target.getMaxHealth()
                        && target.hasEffect(net.minecraft.world.effect.MobEffects.POISON), "кристаллы задели и отравили"))
                .thenExecute(() -> {
                    helper.assertTrue(other.getHealth() == other.getMaxHealth(), "в стороне от полос — цел");
                    helper.assertTrue(d.zones(level, true) == 2, "круги кислоты над обоими");
                })
                .thenWaitUntil(() -> helper.assertTrue(other.getHealth() < other.getMaxHealth()
                        && other.hasEffect(net.minecraft.world.effect.MobEffects.POISON), "кислотный дождь"))
                .thenExecute(() -> {
                    for (var e : List.of(d, target, other)) e.discard();
                    clearGuardianFx(helper);
                })
                .thenSucceed();
    }

    /** п. 4.95: Тинная — кольцо камыша задевает стоящего рядом, трясина под ним держит (Замедление V). */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "daughter_mire")
    public static void mireReedsAndBog(GameTestHelper helper) {
        daughterFloor(helper);
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, new BlockPos(2, 1, 2), MIRE);
        var near = pig(helper, new BlockPos(2, 1, 4));
        d.reeds(level);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(near.getHealth() < near.getMaxHealth(), "камыш задел"))
                .thenExecute(() -> helper.assertTrue(d.zones(level, false) == 1, "трясина под ним"))
                .thenWaitUntil(() -> {
                    var slow = near.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN);
                    helper.assertTrue(slow != null && slow.getAmplifier() == 4, "трясина держит");
                })
                .thenExecute(() -> {
                    for (var e : List.of(d, near)) e.discard();
                    clearGuardianFx(helper);
                })
                .thenSucceed();
    }

    /** п. 4.95: Плодовитая — вихрь пыльцы отбрасывает и ослабляет; яйца: лопнутое губит зародыша, целое вылупляется. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "daughter_brood")
    public static void broodEggsAndPollen(GameTestHelper helper) {
        daughterFloor(helper);
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, new BlockPos(2, 1, 2), BROOD);
        var pig = pig(helper, new BlockPos(4, 1, 2));
        helper.assertTrue(d.pollen(level) == 1 && pig.hasEffect(net.minecraft.world.effect.MobEffects.WEAKNESS), "пыльца ослабила");
        helper.assertTrue(pig.getDeltaMovement().x > 0, "и отбросила от неё");
        pig.discard();
        var e1 = arcanum.boss.SlimeBubble.egg(level, d, net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 1, 0))));
        var e2 = arcanum.boss.SlimeBubble.egg(level, d, net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 0))));
        helper.assertTrue(e1 != null && e2 != null && e1.isEgg() && d.brood(level).size() == 2, "два яйца с зародышами её выводка");
        e2.hurt(level.damageSources().generic(), 1f);
        helper.assertTrue(e2.isRemoved() && d.brood(level).size() == 1, "лопнутое яйцо — зародыш гибнет");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(e1.isRemoved(), "яйцо вылупилось"))
                .thenExecute(() -> {
                    var kids = d.brood(level);
                    helper.assertTrue(kids.size() == 1 && !kids.get(0).isNoAi(), "детёныш ожил: " + kids);
                    d.kill();
                    helper.assertTrue(d.brood(level).isEmpty(), "с ней уходят и дети");
                    for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8))) item.discard();
                })
                .thenSucceed();
    }

    /** Дочери: Тинная тянет, Плодовитая рожает; каждая роняет свою часть Сердца Выводка; из трёх частей — Сердце. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void slimeDaughters(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        var mire = daughter(helper, new BlockPos(1, 1, 1), arcanum.boss.SlimeDaughter.Kind.MIRE);
        var victim = pig(helper, new BlockPos(1, 1, 4));
        helper.assertTrue(mire.pull(level) == 1, "Тинная тянет");
        helper.assertTrue(victim.getDeltaMovement().z < 0 && victim.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),
                "к себе и вязнет: " + victim.getDeltaMovement());
        victim.discard();
        var brood = daughter(helper, new BlockPos(3, 1, 3), arcanum.boss.SlimeDaughter.Kind.BROOD);
        var kids = brood.birth(level, 2);
        helper.assertTrue(kids.size() == 2 && brood.brood(level).size() == 2, "Плодовитая родила двоих");
        var caustic = daughter(helper, new BlockPos(3, 1, 1), arcanum.boss.SlimeDaughter.Kind.CAUSTIC);
        java.util.Set<net.minecraft.world.item.Item> pieces = new java.util.HashSet<>();
        for (var d : List.of(mire, brood, caustic)) d.kill();
        helper.assertTrue(brood.brood(level).isEmpty(), "с ней уходят и дети");
        for (var drop : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8))) {
            pieces.add(drop.getItem().getItem());
            drop.discard();
        }
        helper.assertTrue(pieces.containsAll(List.of(Reg.CAUSTIC_DROP.get(), Reg.MIRE_KNOT.get(), Reg.BROOD_SEED.get())), "три части: " + pieces);
        var recipe = level.getRecipeManager().byKey(e("brood_heart"));
        helper.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(level.registryAccess()).is(Reg.BROOD_HEART.get()), "рецепт Сердца Выводка");
        helper.succeed();
    }

    /** Чертог Матери: зал с троном и колыбелью, рамка домой, прибытие в прихожей, проход в зал свободен. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void motherChamberBuilt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(9000, 0, -9000).atY(arcanum.underside.MotherChamber.FLOOR_Y);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 3; dz++) level.getChunk((c.getX() >> 4) + dx, (c.getZ() >> 4) + dz);
        arcanum.underside.MotherChamber.build(level, c);
        helper.assertTrue(arcanum.underside.MotherChamber.built(level, c), "колыбель на троне");
        helper.assertTrue(level.getBlockState(c).is(Reg.STEADFAST_MASONRY.get()) && level.getBlockState(c.offset(7, 0, 0)).is(Reg.ETHER_STONE.get()),
                "пол — кладка с кольцом Эфирного камня");
        helper.assertTrue(level.getBlockState(c.offset(0, 6, 0)).isAir(), "над залом — купол");
        int cells = arcanum.underside.UndersideKeyItem.open(level, c.offset(-1, 1, arcanum.underside.MotherChamber.FRAME_Z));
        helper.assertTrue(cells == 6, "рамка домой — 2×3: " + cells);
        BlockPos at = arcanum.underside.MotherChamber.arrival(c);
        helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir() && level.getBlockState(at.below()).is(Reg.STEADFAST_MASONRY.get()),
                "место прибытия");
        for (int dz = arcanum.underside.MotherChamber.VESTIBULE_Z; dz >= 0; dz--) {
            helper.assertTrue(level.getBlockState(c.offset(0, 1, dz)).isAir() && level.getBlockState(c.offset(0, 2, dz)).isAir(), "проход в зал свободен: " + dz);
        }
        helper.succeed();
    }

    /** Сердце Выводка в колыбели будит Матерь (Сердце тратится); пока она жива — второе не примет. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void broodHeartWakesMother(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 1);
        helper.setBlock(rel, Reg.MOTHER_CRADLE.get());
        BlockPos cradle = helper.absolutePos(rel);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack heart = new ItemStack(Reg.BROOD_HEART.get(), 2);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, heart);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(cradle), net.minecraft.core.Direction.UP, cradle, false);
        var r = level.getBlockState(cradle).useItemOn(heart, level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(r.consumesAction() && heart.getCount() == 1, "Сердце легло в колыбель: " + r);
        var m = arcanum.underside.MotherChamber.mother(level, cradle);
        helper.assertTrue(m != null && cradle.equals(m.heart()), "Матерь проснулась у колыбели");
        var r2 = level.getBlockState(cradle).useItemOn(heart, level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(!r2.consumesAction() && heart.getCount() == 1, "пока она жива — второе не берёт");
        m.discard();
        helper.succeed();
    }

    /**
     * Хор в тестах — у своей площадки, но каждый тест Хора в своей партии (batch): Глушитель гасит печати в 24 блоках,
     * и соседние тесты не должны идти одновременно с ним. Уносить Хор за 9 км нельзя: свежесгенерированный чанк
     * не сразу становится «полным», и сущности в нём иногда не видны getEntitiesOfClass.
     */
    private static BlockPos choirHome(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(2, 1, 2));
    }

    /** Безмолвный Хор: порядок Глушитель → Вестник → Целитель; не в очередь — встаёт снова; осколков — три. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "choir_order")
    public static void choirOrder(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = choirHome(helper);
        var choir = arcanum.boss.ChoirSinger.summon(level, home, null);
        helper.assertTrue(choir.size() == 3, "три фигуры");
        var by = new java.util.EnumMap<arcanum.boss.ChoirSinger.Voice, arcanum.boss.ChoirSinger>(arcanum.boss.ChoirSinger.Voice.class);
        for (var s : choir) by.put(s.voice(), s);
        var silencer = by.get(arcanum.boss.ChoirSinger.Voice.SILENCER);
        var herald = by.get(arcanum.boss.ChoirSinger.Voice.HERALD);
        var healer = by.get(arcanum.boss.ChoirSinger.Voice.HEALER);
        var src = level.damageSources().generic();
        helper.assertTrue(arcanum.boss.ChoirSinger.silences(level, Vec3.atCenterOf(home)), "Глушитель гасит печати");
        strike(herald, src, 20f);
        float before = herald.getHealth();
        helper.assertTrue(healer.heal(level) >= 1 && herald.getHealth() > before, "Целитель лечит остальных");
        strike(healer, src, 10000f);
        helper.assertTrue(healer.isAlive() && healer.getHealth() == healer.getMaxHealth(), "Целитель не в очередь — Хор подхватил");
        strike(herald, src, 10000f);
        helper.assertTrue(herald.isAlive(), "Вестник раньше Глушителя не умолкает");
        strike(silencer, src, 10000f);
        helper.assertTrue(!silencer.isAlive(), "Глушитель умолк первым");
        helper.assertTrue(!arcanum.boss.ChoirSinger.silences(level, Vec3.atCenterOf(home)), "без Глушителя печати снова работают");
        strike(healer, src, 10000f);
        helper.assertTrue(healer.isAlive(), "Целитель — только последним");
        strike(herald, src, 10000f);
        helper.assertTrue(!herald.isAlive(), "вторым — Вестник");
        strike(healer, src, 10000f);
        helper.assertTrue(!healer.isAlive(), "последним — Целитель");
        var shards = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(home).inflate(10),
                i -> i.getItem().is(Reg.SILENT_SHARD.get()));
        int n = 0;
        for (var s : shards) {
            n += s.getItem().getCount();
            s.discard();
        }
        helper.assertTrue(n == 3, "Безмолвный осколок ×3: " + n);
        helper.succeed();
    }

    /** Вестник: +1 временного Помутнения и видение — запись «Песнь Хора»; рядом с Глушителем посох молчит. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "choir_herald")
    public static void choirHerald(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos home = choirHome(helper);
        player.moveTo(home.getX() + 3.5, home.getY(), home.getZ() + 0.5); // мок-игрок появляется на точке спавна мира
        var choir = arcanum.boss.ChoirSinger.summon(level, home, null);
        var near = level.getEntitiesOfClass(arcanum.boss.ChoirSinger.class, new net.minecraft.world.phys.AABB(home).inflate(30));
        helper.assertTrue(Casting.silenced(player), "в 24 блоках от Глушителя печати молчат: фигур " + near.size() + " summon " + choir.size()
                + " игрок " + player.position() + " в " + player.level().dimension().location() + " голоса " + near.stream().map(x -> x.voice() + "@" + x.blockPosition()).toList());
        var herald = choir.stream().filter(s -> s.voice() == arcanum.boss.ChoirSinger.Voice.HERALD).findFirst().orElseThrow();
        int warp = arcanum.warp.Warp.of(player).temporary;
        helper.assertTrue(herald.herald(level) >= 1, "Вестник дотянулся до игрока");
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == warp + 1, "+1 временного");
        helper.assertTrue(PlayerKnowledge.of(player).isDone(arcanum.boss.ChoirSinger.SONG), "видение открыло «Песнь Хора»");
        for (var s : choir) s.discard();
        helper.assertTrue(!Casting.silenced(player), "Хора нет — печати работают");
        helper.succeed();
    }

    /** п. 4.85: голос-солист. Глушитель: волна тишины — кольцо по полу, задетый на земле ранен и без печатей; солист роняет отзвук. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "choir_hush")
    public static void choirHushWave(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.SILENCER);
        helper.assertTrue(s != null && s.solo(), "солист призван");
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 1.5, home.getZ() + 0.5);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.teleportTo(level, home.getX() + 3.5, home.getY(), home.getZ() + 0.5, 0f, 0f);
        var pig = pig(helper, new BlockPos(0, 1, 2));
        s.hushWave(level);
        helper.assertTrue(s.rings() == 1, "волна пошла");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(arcanum.boss.ChoirSinger.hushed(player) && Casting.silenced(player), "волна заглушила игрока"))
                .thenWaitUntil(() -> helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "и задела свинью"))
                .thenExecute(() -> {
                    s.kill();
                    var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(home).inflate(6),
                            i -> i.getItem().is(Reg.HUSH_ECHO.get()));
                    helper.assertTrue(!drops.isEmpty(), "Глушитель-солист роняет Отзвук тишины");
                    for (var d : drops) d.discard();
                    pig.discard();
                })
                .thenSucceed();
    }

    /** п. 4.95: столпы тишины — метка под игроком (и ещё рядом), через срок столп: игрок без печатей, свинья под столпом ранена. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "choir_pillar")
    public static void choirPillars(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.SILENCER);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 1.5, home.getZ() + 0.5);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.teleportTo(level, home.getX() + 2.5, home.getY(), home.getZ() + 2.5, 0f, 0f);
        var pig = pig(helper, new BlockPos(4, 1, 4));
        var spots = s.pillars(level, 12);
        // в списке могут оказаться и mock-игроки прошлых партий (они не исчезают) — ищем метку под своим
        Vec3 under = new Vec3(player.getX(), home.getY(), player.getZ());
        helper.assertTrue(spots.size() >= 2 && spots.stream().anyMatch(v -> v.distanceTo(under) < 0.1),
                "метка под игроком и ещё рядом: " + spots);
        helper.assertTrue(!arcanum.boss.ChoirSinger.hushed(player), "до удара — печати работают");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(arcanum.boss.ChoirSinger.hushed(player), "столп заглушил игрока"))
                .thenExecute(() -> {
                    helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "свинья под столпом ранена");
                    pig.discard();
                    s.discard();
                })
                .thenSucceed();
    }

    /** п. 4.95: фанфара — Вестник набирает воздух, потом бьёт всех, кого видит; за стеной — цел. Веер — пять нот разом. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "choir_fanfare")
    public static void choirFanfareAndVolley(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        for (int y = 1; y <= 4; y++) for (int[] p : new int[][]{{1, 1}, {1, 0}, {0, 1}}) helper.setBlock(new BlockPos(p[0], y, p[1]), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(3, 1, 3));
        var herald = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HERALD);
        herald.setNoAi(true);
        herald.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        var open = pig(helper, new BlockPos(4, 1, 1));
        var hidden = pig(helper, new BlockPos(0, 1, 0));
        herald.startFanfare(level, 8);
        helper.assertTrue(herald.charging(), "набирает воздух");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!herald.charging(), "протрубил"))
                .thenExecute(() -> {
                    helper.assertTrue(open.getHealth() < open.getMaxHealth() && open.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS),
                            "на виду — ранен и во Тьме");
                    helper.assertTrue(hidden.getHealth() == hidden.getMaxHealth(), "за стеной — цел");
                    var notes = herald.volley(level, open);
                    helper.assertTrue(notes.size() == arcanum.boss.logic.BossMath.VOLLEY_NOTES, "веер — пять нот");
                    // по горизонтали: ноты летят и вниз, к цели, а веер раскрыт поворотом вокруг вертикали
                    var a = notes.get(0).getDeltaMovement().multiply(1, 0, 1).normalize();
                    var b = notes.get(notes.size() - 1).getDeltaMovement().multiply(1, 0, 1).normalize();
                    helper.assertTrue(a.dot(b) < Math.cos(Math.toRadians(arcanum.boss.logic.BossMath.VOLLEY_SPREAD * 3)), "крайние ноты разошлись веером");
                    notes.forEach(net.minecraft.world.entity.Entity::discard);
                    open.discard();
                    hidden.discard();
                    herald.discard();
                })
                .thenSucceed();
    }

    /** п. 4.95: цветущие круги лечат Целителя; кто простоял в круге секунду — растоптал его. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "choir_bloom")
    public static void choirBloom(GameTestHelper helper) {
        for (int x = -3; x < 8; x++) for (int z = -3; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HEALER);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 1.5, home.getZ() + 0.5);
        strike(s, level.damageSources().generic(), 40f);
        float hurt = s.getHealth();
        var spots = s.blooms(level);
        helper.assertTrue(spots.size() == arcanum.boss.logic.BossMath.BLOOM_COUNT && s.bloomCount() == arcanum.boss.logic.BossMath.BLOOM_COUNT, "три круга");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(s.getHealth() >= hurt + arcanum.boss.logic.BossMath.BLOOM_HEAL * 2, "круги лечат: " + s.getHealth()))
                .thenExecute(() -> player.teleportTo(level, spots.get(0).x, spots.get(0).y, spots.get(0).z, 0f, 0f))
                .thenWaitUntil(() -> helper.assertTrue(s.bloomCount() == arcanum.boss.logic.BossMath.BLOOM_COUNT - 1, "круг растоптан"))
                .thenExecute(() -> {
                    s.discard();
                    for (int x = -3; x < 8; x++) for (int z = -3; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.AIR);
                })
                .thenSucceed();
    }

    // ---------- п. 4.97: Собор — орган, колокол, плач витражей ----------

    /** Орган: первая волна — по чётным дорожкам (мишень на ней ранена, на соседней — цела), вторая — по нечётным. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "choir_organ")
    public static void choirOrgan(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        // не Глушитель: живой Глушитель глушит печати соседних тестов
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HERALD);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 2.5, home.getZ() + 0.5);
        // две дорожки (шесть доставали до соседних тестов), ось — x 2.5: дорожка 0 (первая волна) — x −0.5…2.5, 1 (вторая) — 2.5…5.5
        var origin = net.minecraft.world.phys.Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(2, 1, 0))).add(0.5, 0, 0.2);
        var first = pig(helper, new BlockPos(1, 1, 3));
        var second = pig(helper, new BlockPos(4, 1, 3));
        s.organ(level, origin, new net.minecraft.world.phys.Vec3(0, 0, 1), 4.6, 2);
        helper.assertTrue(s.organWaves() == 2, "две волны");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(first.getHealth() < first.getMaxHealth(), "первая волна задела свою дорожку"))
                .thenExecute(() -> helper.assertTrue(second.getHealth() == second.getMaxHealth(), "соседняя дорожка пока цела"))
                .thenWaitUntil(() -> helper.assertTrue(second.getHealth() < second.getMaxHealth(), "вторая волна — по соседней"))
                .thenWaitUntil(() -> helper.assertTrue(!s.organPlaying(), "орган отзвучал"))
                .thenExecute(s::discard)
                .thenSucceed();
    }

    /** Колокол: три удара — потом в круге ранен и нем, за кругом — цел. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "choir_toll")
    public static void choirToll(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HERALD);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 2.5, home.getZ() + 0.5);
        var in = pig(helper, new BlockPos(2, 1, 2));
        var out = pig(helper, new BlockPos(4, 1, 4));
        s.toll(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(home), 1.6, null);
        helper.assertTrue(s.tolling(), "колокол качается");
        helper.startSequence()
                .thenExecuteAfter(arcanum.boss.logic.BossMath.TOLL_WARN - 5, () -> helper.assertTrue(in.getHealth() == in.getMaxHealth(), "до удара цел"))
                .thenWaitUntil(() -> helper.assertTrue(!s.tolling(), "колокол ударил"))
                .thenExecute(() -> {
                    helper.assertTrue(in.getHealth() < in.getMaxHealth() && arcanum.boss.ChoirSinger.hushed(in), "в круге — ранен и нем");
                    helper.assertTrue(out.getHealth() == out.getMaxHealth(), "за кругом — цел");
                    s.discard();
                })
                .thenSucceed();
    }

    /** Плач витражей: из каждого окна — по два осколка-ноты цвета павшего голоса, летят в ближнего. */
    @GameTest(template = "empty", timeoutTicks = 160, batch = "choir_lament")
    public static void choirLament(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HEALER);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 2.5, home.getZ() + 0.5);
        var target = pig(helper, new BlockPos(2, 1, 4));
        var area = new net.minecraft.world.phys.AABB(home).inflate(8);
        var windows = java.util.List.of(net.minecraft.world.phys.Vec3.atCenterOf(helper.absolutePos(new BlockPos(0, 3, 0))),
                net.minecraft.world.phys.Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 3, 0))));
        int n = s.lament(level, arcanum.boss.ChoirSinger.Voice.HERALD, windows);
        helper.assertTrue(n == 2 * arcanum.boss.logic.BossMath.LAMENT_SHARDS && s.shardsPending() == n, "осколков: " + n);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(s.shardsPending() == 0, "осколки вылетели"))
                .thenWaitUntil(() -> helper.assertTrue(target.getHealth() < target.getMaxHealth(), "осколок попал"))
                .thenExecute(() -> {
                    level.getEntitiesOfClass(arcanum.boss.ChoirNote.class, area).forEach(net.minecraft.world.entity.Entity::discard);
                    s.discard();
                })
                .thenSucceed();
    }

    /** Вестник: вопль конусом бьёт того, кто впереди, и не трогает того, кто сзади. Целитель: покров и колыбельная. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "choir_songs")
    public static void choirShriekAndSanctuary(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        var herald = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HERALD);
        herald.setNoAi(true);
        herald.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        var front = pig(helper, new BlockPos(2, 1, 5));
        var back = pig(helper, new BlockPos(2, 1, 0));
        helper.assertTrue(herald.shriek(level, front) == 1, "вопль задел одного");
        helper.assertTrue(front.getHealth() < front.getMaxHealth() && back.getHealth() == back.getMaxHealth()
                && front.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS), "впереди ранен и во Тьме, сзади цел");
        herald.discard();
        var choir = arcanum.boss.ChoirSinger.summon(level, home, null);
        var healer = choir.stream().filter(c -> c.voice() == arcanum.boss.ChoirSinger.Voice.HEALER).findFirst().orElseThrow();
        var silencer = choir.stream().filter(c -> c.voice() == arcanum.boss.ChoirSinger.Voice.SILENCER).findFirst().orElseThrow();
        helper.assertTrue(healer.sanctuary(level) == null, "все целы — покрова нет");
        helper.assertTrue(healer.lullaby(level) >= 1 && back.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "колыбельная");
        strike(silencer, level.damageSources().generic(), silencer.getMaxHealth() * 0.5f);
        helper.assertTrue(healer.sanctuary(level) == silencer && silencer.shielded(), "покров — на самого раненого");
        float hp = silencer.getHealth();
        strike(silencer, level.damageSources().generic(), 30f);
        helper.assertTrue(silencer.getHealth() == hp, "под покровом урон не проходит");
        for (var c : choir) c.discard();
        front.discard();
        back.discard();
        helper.succeed();
    }

    /** Нота: летит к цели и ранит её; отбитая ударом — летит обратно и бьёт голос вдвое. */
    @GameTest(template = "empty", timeoutTicks = 140, batch = "choir_note")
    public static void choirNote(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 0));
        var s = arcanum.boss.ChoirSinger.summonSolo(level, home, null, arcanum.boss.ChoirSinger.Voice.HEALER);
        s.setNoAi(true);
        s.moveTo(home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5);
        var target = pig(helper, new BlockPos(2, 1, 4));
        var note = s.note(level, target);
        helper.assertTrue(note.isAlive() && !note.deflected(), "нота летит");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(target.getHealth() < target.getMaxHealth(), "нота попала"))
                .thenExecute(() -> {
                    ServerPlayer player = helper.makeMockServerPlayerInLevel();
                    var n2 = s.note(level, target);
                    player.teleportTo(level, n2.getX(), n2.getY() - 1, n2.getZ() + 1, 180f, 0f);
                    player.attack(n2); // ноты — в теге redirectable_projectile: удар отбивает их
                    helper.assertTrue(n2.deflected(), "отбита игроком");
                    target.discard();
                })
                .thenSucceed();
    }

    /** Хорал: кольца звука от середины арены; кто стоит на полу — ранен. */
    @GameTest(template = "empty", timeoutTicks = 140, batch = "choir_chorus")
    public static void choirChorus(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        // фигуры кружат в 4 блоках от середины — это бывает уже соседний чанк, где без пометки сущности стоят без тиков
        forceAround(helper, home, 6, true);
        var choir = arcanum.boss.ChoirSinger.summon(level, home, null);
        for (var c : choir) c.setNoAi(true);
        var conductor = choir.stream().filter(arcanum.boss.ChoirSinger::conductor).findFirst().orElseThrow();
        helper.assertTrue(conductor.voice() == arcanum.boss.ChoirSinger.Voice.SILENCER, "хорал ведёт Глушитель");
        var victim = pig(helper, new BlockPos(4, 1, 2));
        conductor.chorus(level);
        helper.assertTrue(conductor.rings() == arcanum.boss.logic.BossMath.CHORUS_RINGS, "три кольца");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(victim.getHealth() < victim.getMaxHealth(), "кольцо задело стоящего (тиков у Глушителя: " + conductor.tickCount + ")"))
                .thenExecute(() -> {
                    for (var c : choir) c.discard();
                    victim.discard();
                    forceAround(helper, home, 6, false);
                })
                .thenSucceed();
    }

    /**
     * Держит чанк, чтобы в нём всё обновлялось. Отпускать раньше времени нельзя (п. 4.132): счётчика у удержания нет,
     * и тест, закончившись, останавливал бы соседей в том же чанке. Всё отпускает сама игра, когда кончается пакет.
     * Возвращается, только когда чанк уже обновляется (п. 4.138): пометка сама по себе лишь ставит его в очередь.
     */
    static void hold(ServerLevel level, int cx, int cz, boolean on) {
        if (!on) return;
        level.setChunkForced(cx, cz, true);
        level.getChunkSource().pollTask(); // прошлый пакет мог только что отпустить этот чанк: сначала учесть это, иначе ответ старый
        BlockPos at = new BlockPos(cx << 4, 0, cz << 4);
        long until = System.nanoTime() + 20_000_000_000L;
        while (!level.isPositionEntityTicking(at)) {
            if (System.nanoTime() > until) throw new IllegalStateException("чанк " + cx + ", " + cz + " не начал обновляться за 20 с");
            if (!level.getChunkSource().pollTask()) java.util.concurrent.locks.LockSupport.parkNanos(100_000);
        }
    }

    /** Держит чанки в радиусе r блоков от точки: сущности обновляются лишь в помеченных чанках. */
    static void forceAround(GameTestHelper helper, BlockPos at, int r, boolean on) {
        for (int cx = (at.getX() - r) >> 4; cx <= (at.getX() + r) >> 4; cx++)
            for (int cz = (at.getZ() - r) >> 4; cz <= (at.getZ() + r) >> 4; cz++)
                hold(helper.getLevel(), cx, cz, on);
    }

    /** Собор Хора: неф с аналоем, рамка домой, прибытие; Колокольчик у аналоя будит Хор (тратится), второй не примет. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "choir_cathedral")
    public static void choirCathedral(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(-9000, 0, -9000).atY(arcanum.underside.ChoirCathedral.FLOOR_Y);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -3; dz <= 3; dz++) level.getChunk((c.getX() >> 4) + dx, (c.getZ() >> 4) + dz);
        arcanum.underside.ChoirCathedral.build(level, c);
        helper.assertTrue(arcanum.underside.ChoirCathedral.built(level, c), "аналой на алтарной части");
        helper.assertTrue(level.getBlockState(c.offset(0, 0, 4)).is(Reg.ETHER_STONE.get()), "под кругом Хора — кольцо Эфирного камня");
        helper.assertTrue(level.getBlockState(arcanum.underside.ChoirCathedral.hall(c).above(6)).isAir(), "над кругом — свод");
        int cells = arcanum.underside.UndersideKeyItem.open(level, c.offset(-1, 1, arcanum.underside.ChoirCathedral.FRAME_Z));
        helper.assertTrue(cells == 6, "рамка домой — 2×3: " + cells);
        BlockPos at = arcanum.underside.ChoirCathedral.arrival(c);
        helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.below()).is(Reg.STEADFAST_MASONRY.get()), "место прибытия");
        for (int dz = arcanum.underside.ChoirCathedral.VESTIBULE_Z; dz >= arcanum.underside.ChoirCathedral.APSE_Z + 1; dz--) {
            var floor = level.getBlockState(c.offset(0, 1, dz)); // п. 4.97: по проходу — ковровая дорожка
            helper.assertTrue((floor.isAir() || floor.is(Blocks.PURPLE_CARPET)) && level.getBlockState(c.offset(0, 2, dz)).isAir(), "проход по нефу свободен: " + dz);
        }
        // п. 4.97: убран; витражи каждого голоса — свои светящиеся стёкла, точки плача — у них, внутри нефа этого Собора
        helper.assertTrue(arcanum.underside.ChoirCathedral.decorated(level, c), "Собор убран (роза)");
        Block[] glass = {Reg.CHOIR_GLASS_SILENCE.get(), Reg.CHOIR_GLASS_WHISPER.get(), Reg.CHOIR_GLASS_HYMN.get()};
        for (int v = 0; v < 3; v++) {
            var points = arcanum.underside.ChoirCathedral.windows(c, v);
            helper.assertTrue(points.size() >= 2, "витражей голоса " + v + ": " + points.size());
            for (var p : points) {
                double rx = p.x - c.getX() - 0.5, rz = p.z - c.getZ();
                helper.assertTrue(Math.abs(rx) < arcanum.underside.ChoirCathedral.NAVE_HALF + 1 && rz > arcanum.underside.ChoirCathedral.NAVE_N
                        && rz < arcanum.underside.ChoirCathedral.NAVE_S, "точка плача в нефе: " + rx + ", " + rz);
                var behind = level.getBlockState(BlockPos.containing(p.add(Math.signum(rx) * 0.7, 0, 0)));
                helper.assertTrue(behind.is(glass[v]), "за точкой плача — витраж голоса " + v + ": " + behind);
            }
        }
        var pipe = level.getBlockState(c.offset(0, 10, arcanum.underside.ChoirCathedral.NAVE_N + 1));
        helper.assertTrue(pipe.is(Blocks.QUARTZ_PILLAR), "труба органа: " + pipe);
        helper.succeed();
    }

    /** Колокольчик Хора у аналоя: Хор из трёх голосов нисходит (колокольчик тратится); пока поёт — второй не примет. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "choir_lectern")
    public static void choirBellWakesChoir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 1);
        helper.setBlock(rel, Reg.CHOIR_LECTERN.get());
        BlockPos lectern = helper.absolutePos(rel);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack bell = new ItemStack(Reg.CHOIR_BELL.get(), 2);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, bell);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(lectern), net.minecraft.core.Direction.UP, lectern, false);
        var r = level.getBlockState(lectern).useItemOn(bell, level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(r.consumesAction() && bell.getCount() == 1, "колокольчик прозвенел: " + r);
        var choir = arcanum.underside.ChoirCathedral.choir(level, lectern);
        helper.assertTrue(choir.size() == 3 && choir.stream().noneMatch(arcanum.boss.ChoirSinger::solo), "Хор из трёх: " + choir.size());
        var r2 = level.getBlockState(lectern).useItemOn(bell, level, player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(!r2.consumesAction() && bell.getCount() == 1, "пока поёт — второй не берёт");
        for (var s : choir) s.discard();
        var recipe = level.getRecipeManager().byKey(e("choir_bell"));
        helper.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(level.registryAccess()).is(Reg.CHOIR_BELL.get()), "рецепт Колокольчика");
        helper.succeed();
    }

    /** Безмолвный амулет: Помутнение от событий — вполовину, фон Изнанки не действует; рецепт на алтаре. */
    @GameTest(template = "empty")
    public static void silentAmulet(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var w = arcanum.warp.Warp.of(player);
        w.temporary = 0;
        helper.assertTrue(arcanum.underside.Underside.background(player) && w.temporary == 1, "без амулета фон Изнанки +1");
        player.getInventory().add(new ItemStack(Reg.SILENT_AMULET.get()));
        helper.assertTrue(arcanum.warp.Warp.hasAmulet(player), "амулет в инвентаре");
        helper.assertTrue(!arcanum.underside.Underside.background(player) && w.temporary == 1, "с амулетом фона нет");
        arcanum.warp.Warp.addEvent(player, 1);
        helper.assertTrue(w.temporary == 1, "первое событие — в половинку");
        arcanum.warp.Warp.addEvent(player, 1);
        helper.assertTrue(w.temporary == 2, "второе — +1");
        arcanum.warp.Warp.backlash(player);
        arcanum.warp.Warp.backlash(player);
        helper.assertTrue(w.temporary == 3, "откат печати тоже вполовину: " + w.temporary);
        var recipe = helper.getLevel().getRecipeManager().byKey(e("altar/silent_amulet"));
        helper.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(helper.getLevel().registryAccess()).is(Reg.SILENT_AMULET.get()),
                "рецепт амулета на алтаре");
        helper.succeed();
    }

    private static arcanum.underside.LabyrinthRoomPiece puzzleRoom(List<arcanum.underside.LabyrinthRoomPiece> pieces,
                                                                   arcanum.underside.logic.LabyrinthLayout.Puzzle kind) {
        return pieces.stream().filter(p -> p.puzzle() == kind).findFirst().orElseThrow();
    }

    /** «Эссенциальный замок»: неверная цепь — кристаллы выпадают; верная — хранилище открыто, кристаллы впитаны. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void labyrinthLock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var pieces = labyrinthFar(helper, 1818L);
        var piece = puzzleRoom(pieces, arcanum.underside.logic.LabyrinthLayout.Puzzle.LOCK);
        piece.build(level, piece.getBoundingBox(), level.random);
        var b = piece.getBoundingBox();
        BlockPos min = new BlockPos(b.minX(), b.minY(), b.minZ());
        var p0 = (arcanum.underside.LockPedestalBlockEntity) level.getBlockEntity(min.offset(4, 1, 5));
        var group = p0.group(level);
        helper.assertTrue(group != null, "три пьедестала замка");
        String[] req = p0.required();
        helper.assertTrue(req != null, "у замка есть концы цепи");
        BlockPos seal = min.offset(12, 1, 11);
        helper.assertTrue(level.getBlockState(seal).is(Reg.VAULT_SEAL.get()), "хранилище запечатано");
        var tree = Essences.tree(level.registryAccess());
        String link = arcanum.underside.logic.LockMath.links(tree, req[0], req[1]).get(0);
        // Неверно: в середине — сам конец цепи.
        group[0].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(req[0])));
        group[1].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(req[0])));
        group[2].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(req[1])));
        helper.assertTrue(group[0].item().isEmpty() && group[1].item().isEmpty() && group[2].item().isEmpty(), "неверная цепь — кристаллы выпали");
        helper.assertTrue(level.getBlockState(seal).is(Reg.VAULT_SEAL.get()), "хранилище закрыто");
        group[1].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(link)));
        group[0].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(req[0])));
        group[2].insert(level, player, EssenceCrystalItem.of(ResourceLocation.parse(req[1])));
        helper.assertTrue(group[0].solved() && group[1].item().isEmpty(), "цепь замкнулась: " + req[0] + " — " + link + " — " + req[1]);
        helper.assertTrue(level.getBlockState(seal).isAir() && level.getBlockState(seal.above()).isAir(), "печати сняты");
        helper.assertTrue(level.getBlockEntity(min.offset(12, 1, 12)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity, "в хранилище сундук");
        for (var i : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, net.minecraft.world.phys.AABB.of(b))) i.discard();
        helper.succeed();
    }

    /** «Зеркальный зал»: сразу луч не доходит; призмы по решению — Приёмник горит, хранилище открыто. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void labyrinthMirrors(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pieces = labyrinthFar(helper, 1818L);
        var piece = puzzleRoom(pieces, arcanum.underside.logic.LabyrinthLayout.Puzzle.MIRRORS);
        piece.build(level, piece.getBoundingBox(), level.random);
        var b = piece.getBoundingBox();
        BlockPos min = new BlockPos(b.minX(), b.minY(), b.minZ());
        var layout = arcanum.underside.logic.MirrorMath.generate(piece.seed());
        BlockPos emitter = min.offset(0, 1, layout.emitterZ());
        var be = (arcanum.underside.BeamEmitterBlockEntity) level.getBlockEntity(emitter);
        helper.assertTrue(be != null, "Светоч в западной стене");
        BlockState state = level.getBlockState(emitter);
        helper.assertTrue(!be.shine(level, state), "путаные призмы — луч не доходит");
        BlockPos seal = min.offset(12, 1, 11);
        helper.assertTrue(level.getBlockState(seal).is(Reg.VAULT_SEAL.get()), "хранилище запечатано");
        for (var m : layout.mirrors()) {
            BlockPos p = min.offset(m.x(), 1, m.z());
            BlockState s = level.getBlockState(p);
            helper.assertTrue(s.is(Reg.MIRROR.get()), "призма на месте: " + m);
            if (s.getValue(arcanum.underside.MirrorBlock.SLASH) != m.solution()) level.setBlockAndUpdate(p, s.cycle(arcanum.underside.MirrorBlock.SLASH));
        }
        helper.assertTrue(be.shine(level, state) && be.solved(), "призмы по решению — луч дошёл");
        BlockPos receiver = min.offset(layout.receiverX(), 1, layout.receiverZ());
        helper.assertTrue(level.getBlockState(receiver).getValue(arcanum.underside.BeamReceiverBlock.LIT), "Приёмник горит");
        helper.assertTrue(level.getBlockState(seal).isAir(), "хранилище открыто");
        helper.succeed();
    }

    // ---------- Финал: Сердце Изнанки, Великий ритуал, Ткач Миров, Корона Безмолвия (п. 4.29) ----------

    /** Арена Сердца для тестов — в 9 км к северо-востоку от остальных, высоко над землёй. */
    private static BlockPos heartFar(GameTestHelper helper) {
        BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(-9000, 0, 9000).atY(150);
        ServerLevel level = helper.getLevel();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.getChunk((c.getX() >> 4) + dx, (c.getZ() >> 4) + dz);
        arcanum.underside.WorldHeart.build(level, c);
        return c;
    }

    /** Сердце Изнанки: диск из кладки, алтарь (8 пьедесталов, Матрица, стабилизаторы), рамка домой, точка прибытия. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void worldHeartBuilt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartFar(helper);
        helper.assertTrue(arcanum.underside.WorldHeart.built(level, c), "метка готовой арены на месте");
        helper.assertTrue(level.getBlockState(c.offset(12, 0, 0)).is(Reg.STEADFAST_MASONRY.get()), "пол — Незыблемая кладка");
        BlockPos matrix = arcanum.underside.WorldHeart.altarCenter(c).above(arcanum.ritual.logic.AltarMath.MATRIX_HEIGHT);
        helper.assertTrue(level.getBlockState(matrix).is(Reg.RITUAL_MATRIX.get()), "Матрица над центром");
        var st = arcanum.ritual.AltarStructure.scan(level, matrix);
        helper.assertTrue(st.centerPedestal() != null && st.outer().size() == 8, "центральный и 8 внешних пьедесталов: " + st.outer().size());
        helper.assertTrue(st.symmetry() > 0 && st.stabilizers() > 0, "алтарь симметричен и со стабилизаторами: " + st.symmetry() + " / " + st.stabilizers());
        int cells = arcanum.underside.UndersideKeyItem.open(level, c.offset(-1, 1, arcanum.boss.logic.WeaverMath.FRAME_Z));
        helper.assertTrue(cells == 6, "рамка домой — 2×3: " + cells);
        BlockPos at = arcanum.underside.WorldHeart.arrival(c);
        helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.below()).is(Reg.STEADFAST_MASONRY.get()), "место прибытия");
        helper.assertTrue(level.getBlockState(c.offset(0, 10, 0)).isAir(), "над ареной — воздух");
        // п. 4.87: Великий станок на севере — кольцо, цепи-нити внутри, золотой замковый камень; навершия колонн
        helper.assertTrue(arcanum.underside.WorldHeart.decorated(level, c), "станок с замковым камнем");
        int z = arcanum.boss.logic.WeaverMath.LOOM_Z;
        helper.assertTrue(level.getBlockState(c.offset(1, 7, z)).is(Blocks.CHAIN) && level.getBlockState(c.offset(-3, 6, z)).is(Blocks.CHAIN),
                "нити основы — цепи");
        helper.assertTrue(level.getBlockState(c.offset(0, 7, z)).isAir(), "нити только через одну — не стена");
        helper.assertTrue(level.getBlockState(c.offset(5, 6, z)).is(Reg.STEADFAST_MASONRY.get()), "кольцо станка");
        level.setBlock(arcanum.underside.WorldHeart.loomKey(c), Blocks.AIR.defaultBlockState(), 2);
        arcanum.underside.WorldHeart.ensure(level, c);
        helper.assertTrue(arcanum.underside.WorldHeart.decorated(level, c), "у старой арены станок достраивается");
        // п. 4.98: катушки с пряжей по диагоналям и золотая спираль по полу
        BlockPos sp = arcanum.underside.WorldHeart.spool(c, 1);
        helper.assertTrue(level.getBlockState(sp.above(1)).is(Blocks.DARK_OAK_PLANKS) && level.getBlockState(sp.above(5)).is(Blocks.DARK_OAK_PLANKS),
                "щёчки катушки");
        helper.assertTrue(level.getBlockState(sp.above(3)).is(Blocks.YELLOW_WOOL) && level.getBlockState(sp.offset(2, 3, 0)).isAir(), "пряжа внутри щёчек");
        int spiral = 0;
        for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) if (level.getBlockState(c.offset(dx, 0, dz)).is(Blocks.GOLD_BLOCK)) spiral++;
        helper.assertTrue(spiral > 100, "золотая нить по полу: " + spiral);
        helper.succeed();
    }

    /** Великий ритуал: рецепт-действие; вне Сердца Изнанки алтарь отказывает. Корона Безмолвия — рецепт на алтаре. */
    @GameTest(template = "empty")
    public static void greatRitualRules(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var great = level.getRecipeManager().byKey(e("altar/great_ritual"));
        helper.assertTrue(great.isPresent() && great.get().value() instanceof arcanum.ritual.AltarRecipe r
                && r.effect().map(arcanum.ritual.RitualEffects.GREAT_RITUAL::equals).orElse(false), "Великий ритуал — ритуал-действие");
        helper.assertTrue(arcanum.ritual.RitualEffects.known(arcanum.ritual.RitualEffects.GREAT_RITUAL), "действие известно");
        helper.assertTrue(arcanum.ritual.RitualEffects.refuse(arcanum.ritual.RitualEffects.GREAT_RITUAL, level, helper.absolutePos(BlockPos.ZERO)) != null,
                "вне Сердца — отказ");
        helper.assertTrue(arcanum.ritual.RitualEffects.refuse(arcanum.ritual.RitualEffects.PURIFICATION, level, helper.absolutePos(BlockPos.ZERO)) == null,
                "Очищение где угодно");
        helper.assertTrue(!arcanum.underside.WorldHeart.inside(level, arcanum.underside.WorldHeart.CENTER), "в обычном мире Сердца нет");
        var crown = level.getRecipeManager().byKey(e("altar/crown_of_silence"));
        helper.assertTrue(crown.isPresent() && crown.get().value().getResultItem(level.registryAccess()).is(Reg.CROWN_OF_SILENCE.get()), "рецепт Короны");
        helper.succeed();
    }

    /** Ткач: щит ловит удар на 60 %, поле из трёх нитей; связали все — щит пал; на 30 % — эхо; победа — Нить. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void weaverFight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartFar(helper);
        var w = arcanum.underside.WorldHeart.summonWeaver(level, c);
        helper.assertTrue(w != null && w.getMaxHealth() >= arcanum.boss.logic.WeaverMath.HEALTH, "Ткач явился, 800+ HP");
        float max = w.getMaxHealth();
        var src = level.damageSources().generic();
        strike(w, src, max * 0.5f);
        helper.assertTrue(Math.abs(w.getHealth() - max * 0.6f) < 0.01f && w.phase() == 2, "щит поля поймал удар на 60 %: " + w.getHealth());
        helper.assertTrue(w.links().size() == 3 && w.shielded(), "три нити, Ткач под щитом");
        for (var l : w.links()) {
            helper.assertTrue(level.getBlockState(l.a).is(Reg.WEAVE_ANCHOR.get()) && level.getBlockState(l.node).is(Reg.WEAVE_NODE.get()), "якоря и узел в полу");
        }
        strike(w, src, 50f);
        helper.assertTrue(Math.abs(w.getHealth() - max * 0.6f) < 0.01f, "под щитом урон не проходит");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var tree = Essences.tree(level.registryAccess());
        var first = w.links().get(0);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, EssenceCrystalItem.of(ResourceLocation.parse(first.ea)));
        helper.assertTrue(!w.tryLink(level, player, first) && !first.done, "конец цепи в узел не годится");
        for (var l : w.links()) {
            String link = arcanum.underside.logic.LockMath.links(tree, l.ea, l.ec).get(0);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, EssenceCrystalItem.of(ResourceLocation.parse(link)));
            helper.assertTrue(w.tryLink(level, player, l) && l.done, "звено " + link + " связало " + l.ea + " — " + l.ec);
            helper.assertTrue(level.getBlockState(l.node).getValue(arcanum.underside.WeaveCellBlock.LIT), "узел горит");
        }
        helper.assertTrue(!w.shielded(), "все нити связаны — щита нет");
        strike(w, src, max * 0.35f);
        w.updatePhase(level);
        helper.assertTrue(w.phase() == 3, "на 25 % — фаза 3");
        var echoes = w.echoEntities();
        helper.assertTrue(echoes.size() == 3, "эхо Стража, Матери и Глушителя: " + echoes.size());
        var guardian = echoes.stream().filter(x -> x instanceof arcanum.boss.ThresholdGuardian).findFirst().orElseThrow();
        helper.assertTrue(Math.abs(guardian.getMaxHealth() - arcanum.boss.logic.BossMath.GUARDIAN_HEALTH * 0.3f) < 0.01f, "эхо — 30 % здоровья");
        strike(guardian, src, guardian.getMaxHealth() * 0.7f);
        ((arcanum.boss.ThresholdGuardian) guardian).updatePhase(level);
        helper.assertTrue(((arcanum.boss.ThresholdGuardian) guardian).phase() == 1 && ((arcanum.boss.ThresholdGuardian) guardian).anchors().isEmpty(),
                "эхо Стража без якорей и рун");
        w.kill();
        helper.assertTrue(w.echoEntities().isEmpty(), "эхо уходит вместе с Ткачом");
        for (int k = 0; k < 3; k++) {
            int[][] off = arcanum.boss.logic.WeaverMath.linkCells(k);
            helper.assertTrue(level.getBlockState(c.offset(off[1][0], 0, off[1][1])).is(Reg.STEADFAST_MASONRY.get()), "поле снова кладка");
        }
        var thread = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(c).inflate(16),
                i -> i.getItem().is(Reg.WORLD_THREAD.get()));
        helper.assertTrue(thread.size() == 1, "дроп — Нить Мироздания");
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(c).inflate(20)).forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    /** Нити Ткача: стоящего на нити задевает (+1 временного Помутнения), перепрыгнувшего — нет. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void weaverThreads(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartFar(helper);
        var w = arcanum.underside.WorldHeart.summonWeaver(level, c);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos home = w.home();
        player.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        int warp = arcanum.warp.Warp.of(player).temporary;
        var t = new arcanum.boss.WorldWeaver.Thread(arcanum.boss.logic.WeaverMath.chord(0, Math.PI));
        t.age = arcanum.boss.logic.WeaverMath.THREAD_WARN;
        w.threads().add(t);
        w.tickThreads(level);
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == warp + 1, "нить задела: +1 временного");
        w.tickThreads(level);
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == warp + 1, "одна нить задевает один раз");
        var jumped = new arcanum.boss.WorldWeaver.Thread(arcanum.boss.logic.WeaverMath.chord(0, Math.PI));
        jumped.age = arcanum.boss.logic.WeaverMath.THREAD_WARN;
        w.threads().add(jumped);
        player.moveTo(home.getX() + 0.5, home.getY() + 0.8, home.getZ() + 0.5);
        w.tickThreads(level);
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == warp + 1, "в прыжке нить не задевает");
        w.discard();
        player.teleportTo(player.getX() + 4000, 300, player.getZ() + 4000); // у тестового игрока нет каналов модов: соседний тест с Ткачом упал бы на нём
        helper.succeed();
    }

    /** Арена Сердца, где сущности тикают: чанки держатся принудительно (снять — {@link #heartRelease}). */
    private static BlockPos heartTicking(GameTestHelper helper) {
        BlockPos c = heartFar(helper);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) hold(helper.getLevel(), (c.getX() >> 4) + dx, (c.getZ() >> 4) + dz, true);
        return c;
    }

    private static void heartRelease(GameTestHelper helper, BlockPos c) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) hold(helper.getLevel(), (c.getX() >> 4) + dx, (c.getZ() >> 4) + dz, false);
    }

    /** Ткач без ИИ над ареной Сердца (атаки зовём сами; опасности тикают у него в tick()). */
    private static arcanum.boss.WorldWeaver idleWeaver(GameTestHelper helper, BlockPos c) {
        var w = arcanum.underside.WorldHeart.summonWeaver(helper.getLevel(), c);
        w.setNoAi(true);
        return w;
    }

    /** Свинья на арене Сердца: смещение от центра пола, ноги на полу. */
    private static net.minecraft.world.entity.animal.Pig heartPig(GameTestHelper helper, BlockPos c, double dx, double dz, boolean ai) {
        var p = net.minecraft.world.entity.EntityType.PIG.create(helper.getLevel());
        p.moveTo(c.getX() + 0.5 + dx, c.getY() + 1, c.getZ() + 0.5 + dz, 0f, 0f);
        p.setNoAi(!ai);
        helper.getLevel().addFreshEntity(p);
        return p;
    }

    /** Челнок: летит в цель и ранит (Замедление), возвращается к Ткачу; отбитый ударом — бьёт Ткача мимо щита и сбивает плетение. */
    @GameTest(template = "empty", timeoutTicks = 300, batch = "weaver_shuttle")
    public static void weaverShuttle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var pig = heartPig(helper, c, 0, 9, false);
        var s = w.throwShuttle(level, java.util.List.of(pig));
        helper.assertTrue(s != null && !s.deflected() && !s.returning(), "челнок брошен");
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "челнок попал"))
                .thenExecute(() -> {
                    helper.assertTrue(pig.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "Замедление");
                    helper.assertTrue(s.returning(), "попав, челнок летит назад");
                })
                .thenWaitUntil(() -> helper.assertTrue(s.isRemoved(), "вернулся в руку Ткача"))
                .thenExecute(() -> {
                    float before = w.getHealth();
                    ServerPlayer player = helper.makeMockServerPlayerInLevel();
                    player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    var s2 = w.throwShuttle(level, java.util.List.of(pig));
                    player.teleportTo(level, s2.getX(), s2.getY() - 1, s2.getZ() + 1, 180f, 0f);
                    player.attack(s2); // челнок — в теге redirectable_projectile: удар отбивает его
                    helper.assertTrue(s2.deflected(), "отбит игроком");
                    w.getPersistentData().putFloat("test_hp", before);
                })
                .thenWaitUntil(() -> helper.assertTrue(w.stagger() > 0, "отбитый челнок сбил плетение"))
                .thenExecute(() -> {
                    helper.assertTrue(w.getHealth() <= w.getPersistentData().getFloat("test_hp") - arcanum.boss.logic.WeaverMath.SHUTTLE_REFLECT_DAMAGE + 0.01f,
                            "и ранил Ткача: " + w.getHealth());
                    w.discard();
                    heartRelease(helper, c);
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Петля: через 1.5 сек затягивается — кто внутри, ранен и стоит на месте; кто в стороне — цел. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "weaver_snare")
    public static void weaverSnare(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var caught = heartPig(helper, c, 6, 0, false);
        var free = heartPig(helper, c, 9.5, 0, false);
        helper.assertTrue(w.snare(level, java.util.List.of(caught)) == 1 && w.snares().size() == 1, "петля под целью");
        helper.startSequence()
                .thenExecute(() -> helper.assertTrue(caught.getHealth() == caught.getMaxHealth(), "петля ещё не затянулась"))
                .thenWaitUntil(() -> helper.assertTrue(caught.getHealth() < caught.getMaxHealth(), "петля затянулась"))
                .thenExecute(() -> {
                    var slow = caught.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN);
                    helper.assertTrue(slow != null && slow.getAmplifier() >= 5, "стоит на месте");
                    helper.assertTrue(free.getHealth() == free.getMaxHealth(), "в стороне — цел");
                    helper.assertTrue(w.snares().isEmpty(), "петля ушла");
                    w.discard();
                    heartRelease(helper, c);
                    caught.discard();
                    free.discard();
                })
                .thenSucceed();
    }

    /** Основа: полосы через 3 блока; стоящего на полосе жжёт, между полосами — нет. */
    @GameTest(template = "empty", timeoutTicks = 120, batch = "weaver_stripes")
    public static void weaverStripes(GameTestHelper helper) {
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var on = heartPig(helper, c, 3, 5, false);
        var between = heartPig(helper, c, -1.5, -4, false);
        w.warpStripes(Math.PI / 2, 0, 10); // полосы с севера на юг: смещения поперёк — по x
        helper.startSequence()
                .thenExecute(() -> helper.assertTrue(on.getHealth() == on.getMaxHealth(), "пока тлеют — не жгут"))
                .thenWaitUntil(() -> helper.assertTrue(on.getHealth() < on.getMaxHealth(), "на полосе — ожог"))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(between.getHealth() == between.getMaxHealth(), "между полосами — цел");
                    w.discard();
                    heartRelease(helper, c);
                    on.discard();
                    between.discard();
                })
                .thenSucceed();
    }

    /**
     * Разрыв: тянет к себе, у самого разрыва ранит. Чанки, удержанные принудительно, начинают тикать сущности не сразу,
     * а разрыв живёт 6 с: открываем его, только когда и свинья, и Ткач уже тикают (п. 4.97–4.98: тест падал через раз).
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "weaver_rift")
    public static void weaverRift(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var pig = heartPig(helper, c, 2.8, 4, true);
        var at = new net.minecraft.world.phys.Vec3(c.getX() + 0.5, c.getY() + 2.2, c.getZ() + 4.5);
        double start = Math.hypot(pig.getX() - at.x, pig.getZ() - at.z);
        int[] born = {0};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(pig.tickCount > 3 && w.tickCount > 3, "сущности на арене тикают"))
                .thenExecute(() -> {
                    w.openRift(level, at);
                    born[0] = w.tickCount;
                })
                .thenWaitUntil(() -> helper.assertTrue(Math.hypot(pig.getX() - at.x, pig.getZ() - at.z) < start - 1,
                        "тянет к себе: " + start + " → " + Math.hypot(pig.getX() - at.x, pig.getZ() - at.z)))
                .thenWaitUntil(() -> {
                    // ядро бьёт раз в секунду; не попал за жизнь разрыва (свинья вывернулась) — новый разрыв
                    if (w.tickCount - born[0] > arcanum.boss.logic.WeaverMath.RIFT_LIFE) {
                        w.openRift(level, at);
                        born[0] = w.tickCount;
                    }
                    helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "у разрыва — урон");
                })
                .thenExecute(() -> {
                    w.discard();
                    heartRelease(helper, c);
                    pig.discard();
                })
                .thenSucceed();
    }

    /** П. 4.98: прялка — нить по полу обходит круг: стоящего на полу сбивает, стоящего выше нити не трогает. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "weaver_reel")
    public static void weaverReel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var floor = heartPig(helper, c, 6, 0, false);
        level.setBlock(c.offset(-6, 1, 0), Blocks.STONE.defaultBlockState(), 3);
        var raised = heartPig(helper, c, -6, 0, false);
        raised.moveTo(raised.getX(), c.getY() + 2, raised.getZ());
        w.startReel(level, -0.4);
        helper.assertTrue(w.reeling(), "прялка пошла");
        helper.startSequence()
                .thenIdle(arcanum.boss.logic.WeaverMath.REEL_WARN - 2)
                .thenExecute(() -> helper.assertTrue(floor.getHealth() == floor.getMaxHealth(), "пока тлеет — не бьёт"))
                .thenWaitUntil(() -> helper.assertTrue(floor.getHealth() < floor.getMaxHealth(), "нить по полу — сбила"))
                .thenWaitUntil(() -> helper.assertTrue(!w.reeling(), "круг пройден"))
                .thenExecute(() -> {
                    helper.assertTrue(raised.getHealth() == raised.getMaxHealth(), "кто выше нити — цел");
                    w.discard();
                    heartRelease(helper, c);
                    level.setBlock(c.offset(-6, 1, 0), Blocks.AIR.defaultBlockState(), 3);
                    floor.discard();
                    raised.discard();
                })
                .thenSucceed();
    }

    /** П. 4.98: полог — падает на всю арену; кто в прорехе, цел, кто под полотном — ранен и ослеплён. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "weaver_canopy")
    public static void weaverCanopy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        double[][] holes = arcanum.boss.logic.WeaverMath.canopyHoles(4242, 3);
        // в прорехе, но не дальше 9,5 (катушки) и не ближе 7 (кристаллы алтаря): сдвиг меньше радиуса прорехи
        double hr = Math.hypot(holes[0][0], holes[0][1]), k = Math.max(7, Math.min(9.5, hr)) / hr;
        var safe = heartPig(helper, c, holes[0][0] * k, holes[0][1] * k, false);
        double[] out = null;
        for (double[] p : new double[][]{{12, 0}, {0, 12}, {-12, 0}, {0, -12}})
            if (!arcanum.boss.logic.WeaverMath.inHole(holes, p[0], p[1])) { out = p; break; }
        helper.assertTrue(out != null, "есть место под полотном");
        var covered = heartPig(helper, c, out[0], out[1], false);
        double[][] got = w.startCanopy(level, 4242, 3);
        helper.assertTrue(got.length == 3 && got[0][0] == holes[0][0], "прорехи по зерну");
        helper.startSequence()
                .thenIdle(arcanum.boss.logic.WeaverMath.CANOPY_WARN - 5)
                .thenExecute(() -> helper.assertTrue(covered.getHealth() == covered.getMaxHealth(), "пока падает — не бьёт"))
                .thenWaitUntil(() -> helper.assertTrue(covered.getHealth() < covered.getMaxHealth(), "полотно накрыло"))
                .thenExecute(() -> {
                    helper.assertTrue(covered.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS), "ослеплён");
                    helper.assertTrue(safe.getHealth() == safe.getMaxHealth(), "в прорехе — цел");
                    helper.assertTrue(!w.canopyFalling(), "полог упал");
                    w.discard();
                    heartRelease(helper, c);
                    safe.discard();
                    covered.discard();
                })
                .thenSucceed();
    }

    /** П. 4.98: иглы — метка под целью, через задержку — удар с неба. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "weaver_needles")
    public static void weaverNeedles(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = heartTicking(helper);
        var w = idleWeaver(helper, c);
        var pig = heartPig(helper, c, 0, 8, false);
        helper.assertTrue(w.needles(level, java.util.List.of(pig)) == 1 && w.needlesPending() > 0, "серия игл");
        helper.startSequence()
                .thenIdle(arcanum.boss.logic.WeaverMath.NEEDLE_DELAY - 4)
                .thenExecute(() -> helper.assertTrue(pig.getHealth() == pig.getMaxHealth(), "сначала только метка"))
                .thenWaitUntil(() -> helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), "игла попала"))
                .thenExecute(() -> {
                    w.discard();
                    heartRelease(helper, c);
                    pig.discard();
                })
                .thenSucceed();
    }

    /** Ключ с Shift: к Сердцу — только тому, кто изучил «Сердце Изнанки»; вход в Сердце строит арену и запоминает путь. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void keyToTheHeart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var key = new ItemStack(Reg.UNDERSIDE_KEY.get());
        player.setShiftKeyDown(true);
        Long before = arcanum.underside.UndersideKeyItem.target(level, key, helper.absolutePos(BlockPos.ZERO), player);
        helper.assertTrue(before == null || before != arcanum.underside.WorldHeart.TARGET, "без записи Ключ не слышит Сердца");
        arcanum.research.ResearchLogic.grant(player, arcanum.underside.WorldHeart.RESEARCH);
        helper.assertTrue(PlayerKnowledge.of(player).isDone(arcanum.underside.WorldHeart.RESEARCH), "запись изучена");
        Long target = arcanum.underside.UndersideKeyItem.target(level, key, helper.absolutePos(BlockPos.ZERO), player);
        helper.assertTrue(target != null && target == arcanum.underside.WorldHeart.TARGET, "с Shift — к Сердцу");
        player.setShiftKeyDown(false);
        BlockPos portal = helper.absolutePos(new BlockPos(1, 1, 1));
        var tr = arcanum.underside.WorldHeart.enter(level, level, player, portal);
        BlockPos at = arcanum.underside.WorldHeart.arrival(arcanum.underside.WorldHeart.CENTER);
        helper.assertTrue(BlockPos.containing(tr.pos()).equals(at), "прибытие перед рамкой: " + tr.pos());
        helper.assertTrue(arcanum.underside.WorldHeart.built(level, arcanum.underside.WorldHeart.CENTER), "арена построена");
        helper.assertTrue(player.getData(Reg.UNDERSIDE_RETURN.get()).pos().equals(portal), "путь домой запомнен");
        helper.succeed();
    }

    /** Корона Безмолвия: на голове — событий Помутнения нет и печати сильнее на 30 %. */
    @GameTest(template = "empty")
    public static void crownOfSilence(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.assertTrue(!arcanum.warp.Warp.hasCrown(player) && Casting.powerFactor(player) == 1f, "без Короны");
        player.getInventory().add(new ItemStack(Reg.CROWN_OF_SILENCE.get()));
        helper.assertTrue(!arcanum.warp.Warp.hasCrown(player), "в рюкзаке Корона не действует");
        player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Reg.CROWN_OF_SILENCE.get()));
        helper.assertTrue(arcanum.warp.Warp.hasCrown(player), "на голове");
        helper.assertTrue(Math.abs(Casting.powerFactor(player) - 1.3f) < 1e-6, "печати +30 %");
        var w = arcanum.warp.Warp.of(player);
        w.temporary = 200;
        int happened = 0;
        for (int i = 0; i < 20; i++) {
            w.timer = 100000; // проверка события — прямо сейчас
            if (arcanum.warp.Warp.tickSecond(player) != null) happened++;
        }
        helper.assertTrue(happened == 0, "в Короне при W = 200 событий нет: " + happened);
        player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, ItemStack.EMPTY);
        for (int i = 0; i < 20; i++) {
            w.timer = 100000;
            if (arcanum.warp.Warp.tickSecond(player) != null) happened++;
        }
        helper.assertTrue(happened > 0, "без Короны события случаются");
        w.temporary = 0;
        helper.succeed();
    }

    // ---------- Запретное, Провал и Зов, Пустотная материя (п. 4.30) ----------

    /** Запретная вкладка: корень — с постоянного 10; запись оставляет +1 постоянного; Пустотная материя — W от 20 до 80. */
    @GameTest(template = "empty")
    public static void forbiddenEntries(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var k = PlayerKnowledge.of(player);
        var w = k.warp;
        var root = ResearchManager.serverEntries().get(e("forbidden/forbidden_knowledge"));
        helper.assertTrue(root != null && root.tab().equals(arcanum.research.ResearchLogic.FORBIDDEN_TAB), "корень вкладки «Запретное»");
        w.permanent = 9;
        helper.assertTrue(!arcanum.research.ResearchLogic.stageMet(root, k, player), "при постоянном 9 — рано");
        w.permanent = 10;
        helper.assertTrue(arcanum.research.ResearchLogic.stageMet(root, k, player), "при 10 — можно");
        arcanum.research.ResearchLogic.grant(player, root.id());
        helper.assertTrue(w.permanent == 11, "запретная запись оставила +1 постоянного: " + w.permanent);
        var voidEntry = ResearchManager.serverEntries().get(e("forbidden/void_matter"));
        var range = voidEntry.stages().get(0).requirements().stream().filter(r -> r.type().equals("warp")).findFirst().orElseThrow();
        w.temporary = 0;
        w.sticky = 0;
        helper.assertTrue(!arcanum.research.ResearchLogic.met(range, k, player), "W = 11 — слишком ясный ум");
        w.temporary = 20;
        helper.assertTrue(arcanum.research.ResearchLogic.met(range, k, player), "W = 31 — в диапазоне");
        w.temporary = 80;
        helper.assertTrue(!arcanum.research.ResearchLogic.met(range, k, player), "W = 91 — слишком безумный");
        w.temporary = 0;
        int before = w.permanent;
        arcanum.warp.Warp.bossReward(player, 3, 3);
        helper.assertTrue(w.permanent == before + 3 && k.points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN) >= 3,
                "босс: +3 постоянного и +3 Запретного знания");
        arcanum.warp.Warp.call(player);
        helper.assertTrue(k.isDone(arcanum.warp.Warp.CALL_RESEARCH), "Зов открыл скрытую запись");
        helper.succeed();
    }

    /** Провал: сон в кармане (у тест-сервера Изнанки нет — карман в обычном мире), с островка не упасть, проснулся на месте. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void lapseDream(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos home = helper.absolutePos(new BlockPos(2, 1, 2));
        player.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 45f, 10f);
        helper.assertTrue(arcanum.warp.Lapse.begin(player, level), "сон начался");
        BlockPos pocket = arcanum.warp.Lapse.pocket(player);
        helper.assertTrue(arcanum.warp.Lapse.dreaming(player) && player.blockPosition().equals(pocket.above()), "игрок на островке: " + player.blockPosition());
        helper.assertTrue(level.getBlockState(pocket).is(Reg.UNDERSIDE_MOSS.get()), "островок сна построен");
        helper.assertTrue(PlayerKnowledge.of(player).isDone(arcanum.warp.Lapse.RESEARCH), "запись «Провал»");
        helper.assertTrue(!arcanum.warp.Lapse.begin(player, level), "второй сон во сне не начинается");
        player.moveTo(pocket.getX() + 0.5, pocket.getY() - 10, pocket.getZ() + 0.5);
        arcanum.warp.Lapse.tick(player);
        helper.assertTrue(player.blockPosition().equals(pocket.above()), "сорвался — снова на островке");
        var d = player.getData(Reg.WARP_DREAM.get());
        player.setData(Reg.WARP_DREAM.get(), new arcanum.warp.Lapse.Dream(d.back(), d.yaw(), d.pitch(), level.getGameTime()));
        arcanum.warp.Lapse.tick(player);
        helper.assertTrue(!arcanum.warp.Lapse.dreaming(player) && player.blockPosition().equals(home), "проснулся там же: " + player.blockPosition());
        helper.assertTrue(Math.abs(player.getYRot() - 45f) < 0.01f, "и смотрит туда же");
        helper.succeed();
    }

    /** Пустотное древко ест Скверну чанка; Посох Ткача собирается на верстаке; Безмолвное навершие −40 %. */
    @GameTest(template = "empty")
    public static void tierFourStaff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        var staff = StaffItem.assemble(StaffParts.Shaft.VOID, StaffParts.Cap.SILENT, StaffParts.BALANCED, 0f);
        ChunkAura aura = ChunkAura.get(level, pos);
        ChunkAura.set(level, pos, aura.withCorruption(5f));
        float got = StaffItem.feedOnCorruption(level, pos, staff);
        helper.assertTrue(Math.abs(got - 1f) < 1e-4 && Math.abs(StaffItem.data(staff).ether() - 1f) < 1e-4, "0.1 Скверны — 1 эфир: " + got);
        helper.assertTrue(Math.abs(ChunkAura.get(level, pos).corruption() - 4.9f) < 1e-3, "Скверны стало меньше");
        ChunkAura.set(level, pos, ChunkAura.get(level, pos).withCorruption(0f));
        helper.assertTrue(StaffItem.feedOnCorruption(level, pos, staff) == 0f, "чистый чанк — нечего есть");
        helper.assertTrue(StaffItem.data(staff).capacity() >= 500f, "ёмкость 500");
        java.util.List<ItemStack> grid = new java.util.ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        grid.set(1, new ItemStack(Reg.SILENT_CAP.get()));
        grid.set(4, new ItemStack(Reg.BALANCED_CORE.get()));
        grid.set(7, new ItemStack(Reg.WEAVER_SHAFT.get()));
        var weaver = RunicCrafting.assembleStaff(grid);
        helper.assertTrue(!weaver.isEmpty() && StaffItem.data(weaver).shaftType() == StaffParts.Shaft.WEAVER
                && StaffItem.data(weaver).capType() == StaffParts.Cap.SILENT, "Посох Ткача собран");
        helper.assertTrue(weaver.getHoverName().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getKey().equals("item.arcanum.weaver_staff"), "и называется Посохом Ткача");
        var rm = level.getRecipeManager();
        for (String id : new String[]{"altar/void_shaft", "altar/silent_cap", "altar/weaver_shaft", "crucible/void_matter_ingot", "runic/void_chestplate"}) {
            helper.assertTrue(rm.byKey(e(id)).isPresent(), "рецепт " + id);
        }
        helper.succeed();
    }

    /** Инструменты Пустоты чинятся сами и в руке дают Помутнение; Облачение: +3 постоянного один раз; всё — запретное. */
    @GameTest(template = "empty")
    public static void voidGear(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var pick = new ItemStack(Reg.VOID_PICKAXE.get());
        helper.assertTrue(pick.getMaxDamage() == 2600, "прочность 2600: " + pick.getMaxDamage());
        pick.setDamageValue(10);
        helper.assertTrue(arcanum.gear.VoidGear.tick(pick, player, false, arcanum.gear.VoidGear.REPAIR_TICKS * 5L) && pick.getDamageValue() == 9, "самопочинка");
        helper.assertTrue(!arcanum.gear.VoidGear.tick(pick, player, false, arcanum.gear.VoidGear.REPAIR_TICKS * 5L + 1), "не чаще раза в 4 сек");
        int warp = arcanum.warp.Warp.of(player).temporary;
        arcanum.gear.VoidGear.tick(pick, player, true, arcanum.gear.VoidGear.HELD_WARP_TICKS * 3L);
        helper.assertTrue(arcanum.warp.Warp.of(player).temporary == warp + 1, "в руке — +1 временного");
        helper.assertTrue(arcanum.warp.Warp.forbidden(pick) && arcanum.warp.Warp.forbidden(new ItemStack(Reg.VOID_ARMOR_ITEMS.get(net.minecraft.world.item.ArmorItem.Type.CHESTPLATE).get())),
                "инструменты и Облачение — запретные");
        helper.assertTrue(!arcanum.warp.Warp.forbidden(new ItemStack(Reg.VOID_MATTER_INGOT.get())), "слиток — нет");
        for (var e2 : Reg.VOID_ARMOR_ITEMS.entrySet()) {
            player.setItemSlot(e2.getValue().get().getEquipmentSlot(), new ItemStack(e2.getValue().get()));
        }
        helper.assertTrue(arcanum.gear.VoidGear.fullSet(player), "полный набор");
        int perm = arcanum.warp.Warp.of(player).permanent;
        player.setData(Reg.VOID_WORN.get(), false);
        helper.assertTrue(arcanum.gear.VoidGear.firstWear(player) && arcanum.warp.Warp.of(player).permanent == perm + 3, "первое надевание: +3 постоянного");
        helper.assertTrue(!arcanum.gear.VoidGear.firstWear(player) && arcanum.warp.Warp.of(player).permanent == perm + 3, "второй раз — ничего");
        helper.assertTrue(arcanum.gear.VoidGear.night(helper.getLevel()) == helper.getLevel().isNight(), "ночь в обычном мире — по времени суток");
        helper.succeed();
    }

    // ---------- Безделушки и утилиты 20.3–20.4 (п. 4.31) ----------

    /** Посох из инвентаря (Inventory.add кладёт копию, а исходный стек опустошает). */
    private static ItemStack staffIn(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i).getItem() instanceof StaffItem) return player.getInventory().getItem(i);
        }
        return ItemStack.EMPTY;
    }

    /** Амулет запаса: посох в инвентаре вмещает на 100 больше; без Амулета запас уходит вместе с лишним эфиром. */
    @GameTest(template = "empty")
    public static void reserveAmulet(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var staff = StaffItem.assemble(StaffParts.Shaft.STARSILVER, StaffParts.Cap.GOLD, StaffParts.BALANCED, 0f);
        player.getInventory().add(staff);
        staff = staffIn(player);
        helper.assertTrue(!arcanum.gear.Utilities.updateReserve(staff, player) && StaffItem.data(staff).capacity() == 120f, "без Амулета — 120");
        player.getInventory().add(new ItemStack(Reg.RESERVE_AMULET.get()));
        helper.assertTrue(arcanum.gear.Utilities.updateReserve(staff, player) && StaffItem.data(staff).capacity() == 220f, "с Амулетом — 220");
        StaffItem.setData(staff, StaffItem.data(staff).withEther(220f));
        helper.assertTrue(StaffItem.data(staff).ether() == 220f, "запас заполняется");
        player.getInventory().clearOrCountMatchingItems(s -> s.is(Reg.RESERVE_AMULET.get()), 64, player.inventoryMenu.getCraftSlots());
        helper.assertTrue(arcanum.gear.Utilities.updateReserve(staff, player) && StaffItem.data(staff).ether() == 120f, "Амулет снят — эфир сверх 120 ушёл");
        helper.succeed();
    }

    /** Кольцо Шага в обычном мире молчит; Карта Видений пуста при W < 5 и молчит, если структур нет. */
    @GameTest(template = "empty")
    public static void ringAndMap(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.assertTrue(!arcanum.gear.Utilities.see(player) && !player.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION),
                "Кольцо Шага — только в Изнанке");
        var w = arcanum.warp.Warp.of(player);
        w.temporary = 0;
        helper.assertTrue(arcanum.gear.Utilities.read(player) == null, "ясный ум карту не читает");
        w.temporary = 6;
        helper.assertTrue(arcanum.gear.Utilities.read(player) == null, "в плоском мире тест-сервера структур мода нет");
        w.temporary = 0;
        var tag = helper.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE).getTag(arcanum.gear.Utilities.VISION_STRUCTURES);
        helper.assertTrue(tag.isPresent() && tag.get().size() >= 2, "Карта знает Порог и лабиринт");
        helper.succeed();
    }

    /** Бездонный мешок: 5 эфира за открытие, содержимое — у игрока, а не у мешка. */
    @GameTest(template = "empty")
    public static void bottomlessBag(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var staff = StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, StaffParts.BALANCED, 9f);
        player.getInventory().add(staff);
        helper.assertTrue(arcanum.gear.Utilities.open(player), "открылся");
        var held = staffIn(player);
        helper.assertTrue(Math.abs(StaffItem.data(held).ether() - 4f) < 1e-4, "−5 эфира: " + StaffItem.data(held).ether());
        player.closeContainer();
        var bag = arcanum.gear.Utilities.bag(player);
        bag.setItem(0, new ItemStack(Items.DIAMOND, 3));
        helper.assertTrue(arcanum.gear.Utilities.bag(player).getItem(0).getCount() == 3, "мешок помнит вещи игрока");
        helper.assertTrue(!arcanum.gear.Utilities.open(player), "4 эфира — не открыть");
        player.setData(Reg.BAG_CONTENTS.get(), java.util.List.of());
        helper.succeed();
    }

    /** Эфирная лампа: монстру рядом естественно не появиться, в стороне — можно; сломанная лампа не мешает. */
    @GameTest(template = "empty", timeoutTicks = 60)
    public static void etherLamp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.ETHER_LAMP.get());
        BlockPos lamp = helper.absolutePos(rel);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(arcanum.gear.Utilities.nearLamp(level, lamp.offset(10, 0, 0)) && !arcanum.gear.Utilities.nearLamp(level, lamp.offset(20, 0, 0)),
                    "радиус 16");
            var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
            zombie.moveTo(lamp.getX() + 5.5, lamp.getY(), lamp.getZ() + 0.5);
            var near = new net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck(zombie, level, net.minecraft.world.entity.MobSpawnType.NATURAL, null);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(near);
            helper.assertTrue(near.getResult() == net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.FAIL, "у лампы зомби не появится");
            var egg = new net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck(zombie, level, net.minecraft.world.entity.MobSpawnType.SPAWN_EGG, null);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(egg);
            helper.assertTrue(egg.getResult() != net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.FAIL, "яйцо призыва работает");
            helper.setBlock(rel, Blocks.AIR);
            helper.assertTrue(!arcanum.gear.Utilities.nearLamp(level, lamp.offset(5, 0, 0)), "лампы нет — защиты нет");
            helper.succeed();
        });
    }

    // ---------- Мир, раздел 17: места силы, растения, руды (п. 4.32) ----------

    /**
     * Стол в два блока (п. 4.42): вторая половина ставится справа и ведёт к главной; если её уничтожить не руками
     * (взрыв, команда), главная тоже ломается и стол выпадает ровно один раз.
     */
    @GameTest(template = "empty")
    public static void wideTableHalves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (var block : java.util.List.of(arcanum.core.Reg.RESEARCH_TABLE.get(), arcanum.core.Reg.RUNIC_WORKBENCH.get())) {
            BlockPos main = helper.absolutePos(new BlockPos(1, 2, block == arcanum.core.Reg.RESEARCH_TABLE.get() ? 1 : 3));
            BlockState state = block.defaultBlockState().setValue(arcanum.content.WideTable.FACING, net.minecraft.core.Direction.NORTH);
            level.setBlock(main, state, 3);
            arcanum.content.WideTable.placeSide(level, main, state);
            BlockPos side = main.east();
            helper.assertTrue(level.getBlockState(side).is(block) && level.getBlockState(side).getValue(arcanum.content.WideTable.SIDE),
                    "вторая половина справа: " + level.getBlockState(side));
            helper.assertTrue(arcanum.content.WideTable.main(side, level.getBlockState(side)).equals(main), "вторая ведёт к главной");
            helper.assertTrue(level.getBlockEntity(main) != null && level.getBlockEntity(side) == null, "хранилище только у главной");
            level.destroyBlock(side, true);
            helper.assertTrue(level.getBlockState(main).isAir() && level.getBlockState(side).isAir(), "стол сломан целиком");
            int drops = 0;
            for (var item : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(main).inflate(2)))
                if (item.getItem().is(block.asItem())) drops += item.getItem().getCount();
            helper.assertTrue(drops == 1, block + ": выпало " + drops + " столов вместо одного");
        }
        helper.succeed();
    }

    /** Места силы строятся целиком (в 9 км от остальных тестов — они больше площадки): что в каждом. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void placesOfPower(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        int i = 0;
        for (var kind : arcanum.world.PlacesOfPower.Kind.values()) {
            var s = reg.get(e(kind.id));
            helper.assertTrue(s instanceof arcanum.world.PlacesOfPower.MagicStructure m && m.kind() == kind, "структура " + kind.id);
            helper.assertTrue(level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(e(kind.id)) != null, "набор " + kind.id);
            BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(9000 + 80 * i++, 0, -9000).atY(kind == arcanum.world.PlacesOfPower.Kind.CRYPT ? -20 : -61); // Склеп уходит вниз на 27
            var piece = new arcanum.world.PlacesOfPower.MagicPiece(kind, c, 1717L + i);
            piece.build(level, piece.getBoundingBox(), level.random);
            helper.assertTrue(piece.getBeardifierBox().minY() + piece.getGroundLevelDelta() == c.getY() + 1, "рельеф подводится к полу, а не к низу фундамента");
            switch (kind) {
                case HUT -> {
                    helper.assertTrue(level.getBlockState(c.offset(-2, 1, -2)).is(Reg.CRUCIBLE.get()), "в хижине — тигель");
                    helper.assertTrue(level.getBlockEntity(c.offset(2, 1, -2)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity ch
                            && kind.loot().equals(ch.getLootTable()), "и сундук отшельника");
                    helper.assertTrue(level.getBlockState(c.offset(0, 1, 3)).isAir(), "дверной проём");
                }
                case CIRCLE -> {
                    helper.assertTrue(level.getBlockState(c).is(Reg.NODE_STONE.get()), "в центре круга — Узловой камень");
                    int stones = 0;
                    for (int k = 0; k < 8; k++) {
                        double a = Math.PI * 2 * k / 8;
                        if (!level.getBlockState(c.offset((int) Math.round(Math.cos(a) * 5), 1, (int) Math.round(Math.sin(a) * 5))).isAir()) stones++;
                    }
                    helper.assertTrue(stones == 8, "8 камней по кругу: " + stones);
                }
                case OBSERVATORY -> {
                    var chest = level.getBlockState(c.offset(2, 1, -2));
                    helper.assertTrue(chest.is(Blocks.CHEST) && chest.getValue(net.minecraft.world.level.block.ChestBlock.WATERLOGGED), "сундук под водой");
                    helper.assertTrue(level.getBlockState(c.offset(0, 2, 0)).is(Blocks.LIGHTNING_ROD), "телескоп");
                    helper.assertTrue(level.getBlockState(c.offset(0, 8, 2)).is(Blocks.GLASS) || level.getBlockState(c.offset(3, 7, 0)).is(Blocks.GLASS), "купол");
                }
                case CRYPT -> {
                    // п. 4.140; проходимость и бой — в MageGameTests
                    int f = -arcanum.world.places.logic.CryptMath.DEPTH + 1, runes = 0, chests = 0, spawners = 0;
                    helper.assertTrue(level.getBlockState(piece.at(0, f, arcanum.world.places.logic.CryptMath.HALL_Z)).is(Reg.MAD_LECTERN.get()), "пюпитр посреди зала");
                    for (BlockPos p : BlockPos.betweenClosed(piece.at(-16, f - 1, -14), piece.at(16, f + 2, 43))) {
                        if (level.getBlockState(p).is(Reg.TRAP_RUNE.get())) runes++;
                        if (level.getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity ch && kind.loot().equals(ch.getLootTable())) chests++;
                        if (level.getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.SpawnerBlockEntity) spawners++;
                    }
                    helper.assertTrue(runes >= 4 && chests == 3 && spawners == 1, "ловушек " + runes + ", сундуков " + chests + ", рассадников Шепчущих " + spawners);
                }
                case GATE -> {
                    var gate = level.getBlockState(c.above());
                    helper.assertTrue(gate.is(Reg.GATE.get()) && gate.getValue(arcanum.gate.GateBlock.BROKEN), "в центре — разрушенные врата");
                    var facing = gate.getValue(arcanum.gate.GateBlock.FACING);
                    for (int[] p : arcanum.gate.GateShape.PARTS) helper.assertTrue(level.getBlockState(arcanum.gate.GateShape.cell(c.above(), facing, p[0], p[1])).is(Reg.GATE_PART.get()), "арка занимает все клетки");
                    helper.assertTrue(level.getBlockEntity(c.above()) instanceof arcanum.gate.GateBlockEntity be && be.old() && !be.whole(), "камни свода лежат");
                    int chests = 0, lamps = 0;
                    for (BlockPos p : BlockPos.betweenClosed(c.offset(-6, 1, -6), c.offset(6, 5, 6))) {
                        if (level.getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity ch && kind.loot().equals(ch.getLootTable())) chests++;
                        if (level.getBlockState(p).is(Reg.MAGE_LAMP.get())) lamps++;
                    }
                    helper.assertTrue(chests == 1 && lamps == 1, "сундук путника и лампа на целом столбе: " + chests + ", " + lamps);
                }
            }
        }
        var vision = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getTag(arcanum.gear.Utilities.VISION_STRUCTURES);
        helper.assertTrue(vision.isPresent() && vision.get().size() >= 7, "Карта Видений знает все места силы");
        helper.succeed();
    }

    /** Узловой камень рождает над собой узел силы один раз. */
    @GameTest(template = "empty")
    public static void nodeStone(GameTestHelper helper) {
        BlockPos rel = new BlockPos(2, 1, 2);
        helper.setBlock(rel, Reg.NODE_STONE.get());
        var be = (arcanum.world.PlacesOfPower.NodeStoneBlockEntity) helper.getBlockEntity(rel);
        var node = be.awaken(helper.getLevel());
        helper.assertTrue(node != null && node.nodeType() == NodeType.ORDINARY, "узел родился");
        helper.assertTrue(node.position().y > helper.absolutePos(rel).getY() + 2, "над камнем");
        helper.assertTrue(be.done() && be.awaken(helper.getLevel()) == null, "второй раз — нет");
        node.discard();
        helper.succeed();
    }

    /** Находки: обрывки журнала — Теория, звёздная карта — запись о руде, запретный свиток — знание и липкое Помутнение. */
    @GameTest(template = "empty")
    public static void worldLore(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var k = PlayerKnowledge.of(player);
        int theory = k.points(Scanning.BASICS, PlayerKnowledge.THEORY);
        arcanum.world.WorldFinds.read(player, arcanum.world.WorldFinds.Lore.SCRAPS);
        helper.assertTrue(k.points(Scanning.BASICS, PlayerKnowledge.THEORY) == theory + 5, "обрывки: +5 Теории");
        arcanum.world.WorldFinds.read(player, arcanum.world.WorldFinds.Lore.STAR_CHART);
        helper.assertTrue(k.isDone(arcanum.world.WorldFinds.STAR_ORE_RESEARCH), "звёздная карта открыла «Звёздную руду»");
        int sticky = arcanum.warp.Warp.of(player).sticky;
        int forbidden = k.points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN);
        arcanum.world.WorldFinds.read(player, arcanum.world.WorldFinds.Lore.FORBIDDEN_SCROLL);
        helper.assertTrue(arcanum.warp.Warp.of(player).sticky == sticky + 1
                && k.points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN) == forbidden + 3, "свиток: +3 Запретного, +1 липкого");
        helper.succeed();
    }

    /** Растения и руды: Трупник — на порченой траве и не гуще, огнецвет — по времени суток; добыча руд; рецепты. */
    @GameTest(template = "empty")
    public static void worldPlantsAndOres(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(1, 0, 1), Reg.CORRUPTED_GRASS.get());
        helper.setBlock(new BlockPos(2, 0, 1), Reg.CORRUPTED_GRASS.get());
        helper.assertTrue(arcanum.world.WorldFinds.plantCorpseFlower(level, helper.absolutePos(new BlockPos(1, 0, 1))), "Трупник вырос на порченой траве");
        helper.assertTrue(!arcanum.world.WorldFinds.plantCorpseFlower(level, helper.absolutePos(new BlockPos(2, 0, 1))), "рядом второй не растёт");
        helper.assertTrue(Reg.CORPSE_FLOWER.get().defaultBlockState().canSurvive(level, helper.absolutePos(new BlockPos(1, 1, 1))), "держится на порченой траве");
        helper.assertTrue(arcanum.world.WorldFinds.night(level) == level.isNight(), "огнецвет ждёт ночи");
        var bloom = Reg.NIGHT_BLOOM.get().defaultBlockState().setValue(arcanum.world.WorldFinds.NightBloom.LIT, true);
        helper.assertTrue(bloom.getLightEmission() == 9 && Reg.NIGHT_BLOOM.get().defaultBlockState().getLightEmission() == 0, "ночью светится");
        BlockPos at = helper.absolutePos(new BlockPos(3, 1, 3));
        var pick = new ItemStack(Items.IRON_PICKAXE);
        var star = net.minecraft.world.level.block.Block.getDrops(Reg.STAR_ORE.get().defaultBlockState(), level, at, null, null, pick);
        helper.assertTrue(star.stream().anyMatch(s -> s.is(Reg.STAR_FRAGMENT.get())), "Звёздная руда — осколок: " + star);
        var mercury = net.minecraft.world.level.block.Block.getDrops(Reg.MERCURY_STONE.get().defaultBlockState(), level, at, null, null, pick);
        helper.assertTrue(mercury.stream().anyMatch(s -> s.is(Reg.QUICKSILVER.get())), "Ртутный камень — ртуть: " + mercury);
        var rm = level.getRecipeManager();
        var stars = rm.byKey(e("crucible/starsilver_from_stars"));
        helper.assertTrue(stars.isPresent() && stars.get().value().getResultItem(level.registryAccess()).getCount() == 2, "осколок — два слитка");
        for (String id : new String[]{"crucible/transmute_gold", "crucible/transmute_iron", "crucible/transmute_copper"}) {
            helper.assertTrue(rm.byKey(e(id)).isPresent(), "трансмутация " + id);
        }
        var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        for (String id : new String[]{"ore_star", "ore_mercury", "night_bloom"}) helper.assertTrue(placed.get(e(id)) != null, "генерация " + id);
        helper.succeed();
    }
}
