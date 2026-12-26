package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.garden.EssenceFlowerBlock;
import arcanum.garden.Garden;
import arcanum.garden.GreenhouseSunBlock;
import arcanum.garden.GreenhouseSunBlockEntity;
import arcanum.garden.logic.GardenMath;
import arcanum.garden.logic.RoomScan;
import arcanum.machine.MachineBlockEntity.Status;
import arcanum.machine.ReaperBlockEntity;
import arcanum.machine.logic.ReaperMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static arcanum.test.MachineGameTests.build;
import static arcanum.test.MachineGameTests.count;
import static arcanum.test.MachineGameTests.end;
import static arcanum.test.MachineGameTests.run;
import static arcanum.test.MachineGameTests.yard;

/** Магический сад (п. 4.143). Пакеты свои: соседний цветок в двух блоках испортил бы скрещивание. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class GardenGameTests {
    private GardenGameTests() {}

    private static final ResourceLocation IGNIS = ArcanumMod.rl("ignis"), AQUA = ArcanumMod.rl("aqua"), CHAOS = ArcanumMod.rl("chaos");

    private static void soil(ServerLevel level, BlockPos... beds) {
        for (BlockPos p : beds) level.setBlock(p, Reg.LIVING_SOIL.get().defaultBlockState(), Block.UPDATE_ALL);
    }

    /** Раскрывшийся цветок на своей грядке. */
    private static void bloom(ServerLevel level, BlockPos at, ResourceLocation essence, int quality) {
        soil(level, at.below());
        Garden.plant(level, at, essence, quality);
        level.setBlock(at, level.getBlockState(at).setValue(EssenceFlowerBlock.AGE, GardenMath.RIPE), Block.UPDATE_ALL);
    }

    private static void fill(ServerLevel level, BlockPos p) {
        ChunkAura.set(level, p, ChunkAura.get(level, p).withEther(200));
    }

    private static int age(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof EssenceFlowerBlock ? s.getValue(EssenceFlowerBlock.AGE) : -1;
    }

    private static void use(ServerLevel level, Player player, BlockPos p, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(p).add(0, 0.5, 0), Direction.UP, p, false);
        BlockState s = level.getBlockState(p);
        if (!s.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit).consumesAction()) s.useWithoutItem(level, player, hit);
    }

    /** Кристалл первичной прорастает, составной — нет; куст поднимается за эфир чанка и без него стоит; сорванный цветок даёт кристалл и живёт дальше. */
    @GameTest(template = "empty", batch = "garden1")
    public static void flowerGrowsAndGives(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos bed = helper.absolutePos(new BlockPos(1, 2, 1)), at = bed.above();
        soil(level, bed);
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var tree = arcanum.essence.Essences.tree(level.registryAccess());
        String compound = GardenMath.child(tree, "arcanum:ignis", "arcanum:aqua");
        if (compound != null) use(level, player, bed, EssenceCrystalItem.of(ResourceLocation.parse(compound)));
        helper.assertTrue(level.getBlockState(at).isAir(), "составная эссенция проросла из кристалла: " + compound);
        use(level, player, bed, EssenceCrystalItem.of(IGNIS));
        helper.assertTrue(age(level, at) == 0 && IGNIS.equals(Garden.flower(level, at).essence()), "кристалл не пророс: " + level.getBlockState(at));

        ChunkAura.drain(level, at, 100000);
        helper.assertTrue(!Garden.grow(level, at, level.getBlockState(at), true), "вырос без эфира");
        fill(level, at);
        for (int i = 1; i <= GardenMath.RIPE; i++) helper.assertTrue(Garden.grow(level, at, level.getBlockState(at), true) && age(level, at) == i, "стадия " + i + ": " + level.getBlockState(at));
        helper.assertTrue(!Garden.grow(level, at, level.getBlockState(at), true), "растёт дальше цветка");

        use(level, player, at, ItemStack.EMPTY);
        int got = level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2), e -> IGNIS.equals(EssenceCrystalItem.essenceOf(e.getItem()))).stream().mapToInt(e -> e.getItem().getCount()).sum();
        helper.assertTrue(got == 1 && age(level, at) == GardenMath.AFTER, "урожай " + got + ", стадия " + age(level, at));
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(3))) e.discard();
        List<ItemStack> drops = Block.getDrops(level.getBlockState(at), level, at, level.getBlockEntity(at));
        helper.assertTrue(drops.size() == 1 && drops.getFirst().is(Reg.ESSENCE_SEED.get()) && IGNIS.equals(drops.getFirst().get(Reg.ESSENCE_COMPONENT.get())), "куст отдал " + drops);
        level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        helper.succeed();
    }

    /** Кисть: два одинаковых цветка дают такой же, родители составной — её или копию, чужие — ничего; занятая почва и пустая аура отказывают. */
    @GameTest(template = "empty", batch = "garden2")
    public static void brushCrossesFlowers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = helper.absolutePos(new BlockPos(0, 3, 0)), b = a.offset(2, 0, 0), free = a.offset(1, -1, 0);
        fill(level, a);
        fill(level, b);
        var player = (net.minecraft.server.level.ServerPlayer) helper.makeMockServerPlayerInLevel();
        ItemStack brush = new ItemStack(Items.BRUSH);
        bloom(level, a, IGNIS, 2);
        bloom(level, b, IGNIS, 1);
        use(level, player, a, brush);
        helper.assertTrue(brush.get(Reg.POLLEN.get()) != null, "кисть не взяла пыльцу");
        use(level, player, b, brush);
        helper.assertTrue(brush.get(Reg.POLLEN.get()) != null && age(level, b) == GardenMath.RIPE, "скрестила без свободной почвы");
        soil(level, free);
        use(level, player, b, brush);
        var child = Garden.flower(level, free.above());
        helper.assertTrue(child != null && IGNIS.equals(child.essence()) && brush.get(Reg.POLLEN.get()) == null, "нет ростка: " + level.getBlockState(free.above()));
        helper.assertTrue(age(level, b) == GardenMath.RIPE - 1, "цветок не закрылся: " + age(level, b));

        var tree = arcanum.essence.Essences.tree(level.registryAccess());
        ResourceLocation other = null, made = null;
        for (String id : tree.ids()) {
            String c = GardenMath.child(tree, "arcanum:ignis", id);
            if (c == null || tree.tier(id) != 1) continue;
            other = ResourceLocation.parse(id);
            made = ResourceLocation.parse(c);
        }
        helper.assertTrue(other != null, "у огня нет пары среди первичных");
        boolean fresh = false;
        for (int i = 0; i < 40 && !fresh; i++) {
            level.setBlock(free.above(), Blocks.AIR.defaultBlockState(), 2);
            bloom(level, a, IGNIS, 3);
            bloom(level, b, other, 3);
            fill(level, b);
            use(level, player, a, brush);
            use(level, player, b, brush);
            child = Garden.flower(level, free.above());
            helper.assertTrue(child != null && (child.essence().equals(made) || child.essence().equals(IGNIS) || child.essence().equals(other)), "чужой росток: " + (child == null ? null : child.essence()));
            fresh = child.essence().equals(made);
        }
        helper.assertTrue(fresh, "за сорок скрещиваний ни одной " + made);

        ResourceLocation strange = null;
        for (String id : tree.ids()) if (!id.equals("arcanum:ignis") && GardenMath.child(tree, "arcanum:ignis", id) == null) strange = ResourceLocation.parse(id);
        level.setBlock(free.above(), Blocks.AIR.defaultBlockState(), 2);
        bloom(level, a, IGNIS, 1);
        bloom(level, b, strange, 1);
        use(level, player, a, brush);
        use(level, player, b, brush);
        helper.assertTrue(level.getBlockState(free.above()).isAir(), "чужие дали росток: " + strange);
        for (BlockPos p : List.of(a, b, free.above())) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        player.discard();
        helper.succeed();
    }

    /** Теплица: под стеклом горит и накрывает цветы, с дырой в стене и под глухой крышей гаснет. */
    @GameTest(template = "empty", batch = "garden3", timeoutTicks = 400)
    public static void greenhouseNeedsGlassRoof(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos o = helper.absolutePos(new BlockPos(0, 2, 0)).above(12); // над чужими постройками
        for (BlockPos p : BlockPos.betweenClosed(o, o.offset(6, 4, 6))) {
            int x = p.getX() - o.getX(), y = p.getY() - o.getY(), z = p.getZ() - o.getZ();
            boolean shell = x == 0 || x == 6 || z == 0 || z == 6 || y == 0;
            level.setBlock(p, (y == 4 ? Blocks.GLASS : shell ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        }
        BlockPos sun = o.offset(3, 3, 3), in = o.offset(1, 1, 1);
        level.setBlock(sun, Reg.GREENHOUSE_SUN.get().defaultBlockState().setValue(GreenhouseSunBlock.HANGING, true), Block.UPDATE_ALL);
        ArcanumGameTests.forceAround(helper, o, 16, true);
        int[] step = {0};
        helper.onEachTick(() -> {
            if (!(level.getBlockEntity(sun) instanceof GreenhouseSunBlockEntity be)) return;
            boolean lit = level.getBlockState(sun).getValue(GreenhouseSunBlock.LIT);
            if (step[0] == 0 && lit) {
                helper.assertTrue(GreenhouseSunBlockEntity.covers(level, in) && !GreenhouseSunBlockEntity.covers(level, o.offset(8, 1, 1)), "накрыло не то: воздуха " + be.room().air().size());
                level.setBlock(o.offset(0, 1, 3), Blocks.AIR.defaultBlockState(), 2);
                step[0] = 1;
            } else if (step[0] == 1 && !lit) {
                helper.assertTrue(be.room().verdict() == RoomScan.Verdict.OPEN && !GreenhouseSunBlockEntity.covers(level, in), "дыра: " + be.room().verdict());
                level.setBlock(o.offset(0, 1, 3), Blocks.STONE.defaultBlockState(), 2);
                for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) if (x != 3 || z != 3) level.setBlock(o.offset(x, 4, z), Blocks.STONE.defaultBlockState(), 2);
                step[0] = 2;
            } else if (step[0] == 2 && be.room().verdict() != RoomScan.Verdict.OPEN) {
                helper.assertTrue(be.room().verdict() == RoomScan.Verdict.DARK && !lit, "глухая крыша: " + be.room().verdict());
                for (BlockPos p : BlockPos.betweenClosed(o, o.offset(6, 4, 6))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                ArcanumGameTests.forceAround(helper, o, 16, false);
                helper.succeed();
            }
        });
    }

    /** Жнец: срезает спелый цветок и пшеницу, засевает пустую грядку семенем того же сорта, незрелое не трогает, без эфира стоит. */
    @GameTest(template = "empty", batch = "garden4")
    public static void reaperReapsAndSows(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        var be = (ReaperBlockEntity) build(helper, at, Reg.RUNE_REAPER.get());
        BlockPos c = be.centre(), flower = c.offset(3, 0, 0), wheat = c.offset(-3, 0, 1), green = c.offset(0, 0, 3), empty = c.offset(3, 0, 3);
        bloom(level, flower, AQUA, 3);
        level.setBlock(wheat.below(), Blocks.FARMLAND.defaultBlockState(), 2);
        level.setBlock(wheat, ((CropBlock) Blocks.WHEAT).getStateForAge(7), 2);
        soil(level, green.below());
        Garden.plant(level, green, CHAOS, 1);
        ChunkAura.drain(level, at, 100000);
        run(be, 60);
        helper.assertTrue(be.status() == Status.NO_ETHER && age(level, flower) == GardenMath.RIPE, "без эфира: " + be.status());
        be.add(100);
        run(be, 3 * ReaperMath.REAP_TICKS + 60);
        int crystals = 0, grain = count(be.output(), Items.WHEAT);
        for (int i = 0; i < be.output().getSlots(); i++) if (AQUA.equals(EssenceCrystalItem.essenceOf(be.output().getStackInSlot(i)))) crystals += be.output().getStackInSlot(i).getCount();
        helper.assertTrue(crystals >= 2 && age(level, flower) == GardenMath.AFTER, "с цветка " + crystals + ", стадия " + age(level, flower) + ", " + be.status());
        helper.assertTrue(grain == 1 && level.getBlockState(wheat).equals(Blocks.WHEAT.defaultBlockState()), "пшеницы " + grain + ", на грядке " + level.getBlockState(wheat));
        helper.assertTrue(age(level, green) == 0, "тронул росток");

        soil(level, empty.below());
        ItemStack seed = Garden.seed(IGNIS, 2);
        helper.assertTrue(be.accepts(seed) && be.accepts(new ItemStack(Items.WHEAT_SEEDS)) && !be.accepts(new ItemStack(Items.STICK)), "семена принимает не те");
        be.input().setStackInSlot(0, seed);
        run(be, ReaperMath.SOW_TICKS + 60);
        var grown = Garden.flower(level, empty);
        helper.assertTrue(grown != null && IGNIS.equals(grown.essence()) && grown.quality() == 2 && be.input().getStackInSlot(0).isEmpty(), "не посеял: " + level.getBlockState(empty) + ", " + be.status());
        for (BlockPos p : List.of(flower, wheat, green, empty)) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(p.below(), Blocks.AIR.defaultBlockState(), 2);
        }
        end(helper, at);
        helper.succeed();
    }
}
