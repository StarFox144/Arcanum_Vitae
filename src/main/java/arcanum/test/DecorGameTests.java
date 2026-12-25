package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.Seat;
import arcanum.decor.SeatBlock;
import arcanum.decor.ShowBlock;
import arcanum.decor.ShowBlockEntity;
import arcanum.decor.TelescopeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Мебель мага (п. 4.128): сидеть, красить, складывать ряды, выставлять вещи, зажигать, смотреть на звёзды. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class DecorGameTests {
    private DecorGameTests() {}

    private static final BlockPos P = new BlockPos(2, 2, 2);

    private static ServerPlayer player(GameTestHelper helper, ItemStack held) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.getAbilities().instabuild = false;
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 3.8));
        p.moveTo(at.x, at.y, at.z, 180, 0);
        p.setYHeadRot(180); // взгляд живого существа идёт от головы, а moveTo её не поворачивает
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        return p;
    }

    /** Щелчок по блоку в точку (x, y, z) внутри него. */
    private static void click(GameTestHelper helper, BlockPos pos, ServerPlayer player, Direction side, double x, double y, double z) {
        BlockPos abs = helper.absolutePos(pos);
        helper.useBlock(pos, player, new BlockHitResult(new Vec3(abs.getX() + x, abs.getY() + y, abs.getZ() + z), side, abs, false));
    }

    private static void click(GameTestHelper helper, BlockPos pos, ServerPlayer player) {
        click(helper, pos, player, Direction.UP, 0.5, 0.5, 0.5);
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
    }

    /** Сел — сиденье одно, второму места нет; встал — сиденье исчезло; сломали кресло — сидящий на ногах. */
    @GameTest(template = "empty")
    public static void armchairSeatsOne(GameTestHelper helper) {
        floor(helper);
        helper.setBlock(P, Reg.MAGE_ARMCHAIR.get().defaultBlockState().setValue(SeatBlock.Armchair.FACING, Direction.SOUTH));
        ServerPlayer a = player(helper, ItemStack.EMPTY), b = player(helper, ItemStack.EMPTY);
        click(helper, P, a);
        helper.assertTrue(a.getVehicle() instanceof Seat, "не сел");
        helper.assertTrue(Milestones.has(a, "rest"), "нет достижения за отдых");
        click(helper, P, b);
        helper.assertTrue(b.getVehicle() == null, "вдвоём в одном кресле");
        AABB box = new AABB(helper.absolutePos(P));
        a.stopRiding();
        helper.assertTrue(a.position().distanceTo(Vec3.atBottomCenterOf(helper.absolutePos(P))) < 2.5, "встал далеко от кресла");
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(Seat.class, box).isEmpty(), "пустое сиденье осталось");
            Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 3.8));
            b.moveTo(at.x, at.y, at.z, 180, 0);
            click(helper, P, b);
            helper.assertTrue(b.getVehicle() instanceof Seat, "второй не сел на освободившееся место");
            helper.setBlock(P, Blocks.AIR);
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(b.getVehicle() == null, "сидит на воздухе");
                helper.succeed();
            });
        });
    }

    /** Краситель меняет цвет и тратится; тот же цвет не тратится; сломанное кресло помнит цвет. */
    @GameTest(template = "empty")
    public static void furnitureKeepsItsColor(GameTestHelper helper) {
        floor(helper);
        ServerPlayer player = player(helper, new ItemStack(Items.RED_DYE, 3));
        for (var block : new net.minecraft.world.level.block.Block[]{Reg.MAGE_ARMCHAIR.get(), Reg.MAGE_BENCH.get(), Reg.STARRY_RUG.get()}) {
            helper.setBlock(P, block);
            click(helper, P, player);
            helper.assertBlockProperty(P, SeatBlock.COLOR, DyeColor.RED);
        }
        helper.assertTrue(player.getMainHandItem().isEmpty(), "краситель не потрачен: " + player.getMainHandItem().getCount());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RED_DYE));
        click(helper, P, player);
        helper.assertTrue(player.getMainHandItem().getCount() == 1, "тот же цвет потратил краситель");
        for (var block : new net.minecraft.world.level.block.Block[]{Reg.MAGE_ARMCHAIR.get(), Reg.MAGE_BENCH.get(), Reg.STARRY_RUG.get()}) {
            helper.setBlock(P, block.defaultBlockState().setValue(SeatBlock.COLOR, DyeColor.LIME));
            helper.getLevel().destroyBlock(helper.absolutePos(P), true);
            var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(P)).inflate(1));
            helper.assertTrue(drops.size() == 1, block + ": выпало " + drops.size());
            ItemStack stack = drops.getFirst().getItem();
            var kept = stack.get(DataComponents.BLOCK_STATE);
            helper.assertTrue(kept != null && kept.get(SeatBlock.COLOR) == DyeColor.LIME, block + ": цвет потерян");
            helper.assertTrue(((BlockItem) stack.getItem()).getBlock() == block, block + ": выпало не то");
            drops.forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /** Скамьи срастаются только с тем же лицом; ковёр — с тем же цветом, и поворот постройки уносит кайму с собой. */
    @GameTest(template = "empty")
    public static void benchesAndRugsJoin(GameTestHelper helper) {
        floor(helper);
        BlockState bench = Reg.MAGE_BENCH.get().defaultBlockState().setValue(SeatBlock.Bench.FACING, Direction.NORTH);
        for (int x = 1; x <= 3; x++) helper.setBlock(new BlockPos(x, 2, 1), bench);
        // лицом на север: левая рука сидящего — запад
        helper.assertBlockProperty(new BlockPos(1, 2, 1), SeatBlock.Bench.RIGHT, true);
        helper.assertBlockProperty(new BlockPos(1, 2, 1), SeatBlock.Bench.LEFT, false);
        helper.assertTrue(helper.getBlockState(new BlockPos(2, 2, 1)).getValue(SeatBlock.Bench.LEFT) && helper.getBlockState(new BlockPos(2, 2, 1)).getValue(SeatBlock.Bench.RIGHT), "середина не срослась");
        helper.setBlock(new BlockPos(3, 2, 1), bench.setValue(SeatBlock.Bench.FACING, Direction.EAST));
        helper.assertBlockProperty(new BlockPos(2, 2, 1), SeatBlock.Bench.RIGHT, false);
        BlockState rug = Reg.STARRY_RUG.get().defaultBlockState();
        helper.setBlock(new BlockPos(1, 2, 3), rug);
        helper.setBlock(new BlockPos(2, 2, 3), rug);
        helper.setBlock(new BlockPos(3, 2, 3), rug.setValue(SeatBlock.COLOR, DyeColor.WHITE));
        BlockState mid = helper.getBlockState(new BlockPos(2, 2, 3));
        helper.assertTrue(mid.getValue(PipeBlock.WEST) && !mid.getValue(PipeBlock.EAST), "ковёр: " + mid);
        helper.assertTrue(mid.rotate(helper.getLevel(), BlockPos.ZERO, Rotation.CLOCKWISE_90).getValue(PipeBlock.NORTH), "кайма не повернулась");
        ServerPlayer player = player(helper, new ItemStack(Items.WHITE_DYE));
        click(helper, new BlockPos(2, 2, 3), player);
        mid = helper.getBlockState(new BlockPos(2, 2, 3));
        helper.assertTrue(!mid.getValue(PipeBlock.WEST) && mid.getValue(PipeBlock.EAST), "после краски: " + mid);
        helper.assertBlockProperty(new BlockPos(3, 2, 3), PipeBlock.WEST, true);
        helper.assertBlockProperty(new BlockPos(1, 2, 3), PipeBlock.EAST, false);
        helper.setBlock(new BlockPos(2, 1, 3), Blocks.AIR);
        helper.assertBlockPresent(Blocks.AIR, new BlockPos(2, 2, 3));
        helper.succeed();
    }

    /** Витрина и полка: положить, обменять, забрать, место — куда показал; своя мебель в руке вещь не трогает; сломали — вещи выпали. */
    @GameTest(template = "empty")
    public static void shelvesHoldThings(GameTestHelper helper) {
        floor(helper);
        helper.setBlock(P, Reg.DISPLAY_CASE.get());
        ServerPlayer player = player(helper, new ItemStack(Items.DIAMOND, 2));
        ShowBlockEntity box = helper.getBlockEntity(P);
        click(helper, P, player);
        helper.assertTrue(box.item(0).is(Items.DIAMOND) && box.item(0).getCount() == 1 && player.getMainHandItem().getCount() == 1, "положил не одну вещь");
        helper.assertTrue(helper.getBlockState(P).getAnalogOutputSignal(helper.getLevel(), helper.absolutePos(P)) == 15, "компаратор витрины");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.DECOR_ITEMS.get("display_case").get()));
        click(helper, P, player, Direction.UP, 0.5, 1, 0.5);
        helper.assertTrue(box.item(0).is(Items.DIAMOND), "витрина в руке забрала вещь из витрины");
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
        click(helper, P, player);
        helper.assertTrue(box.item(0).is(Items.EMERALD) && player.getInventory().contains(new ItemStack(Items.DIAMOND)), "обмен не вышел");
        player.getInventory().clearContent();
        click(helper, P, player);
        helper.assertTrue(box.item(0).isEmpty() && player.getInventory().contains(new ItemStack(Items.EMERALD)), "не забрал");

        BlockPos s = new BlockPos(2, 2, 1);
        helper.setBlock(s.north(), Blocks.STONE);
        helper.setBlock(s, Reg.WALL_SHELF.get().defaultBlockState().setValue(ShowBlock.WallShelf.FACING, Direction.SOUTH));
        ShowBlockEntity shelf = helper.getBlockEntity(s);
        // смотрим с юга: слева — запад
        double[] at = {0.15, 0.5, 0.85};
        for (int i = 0; i < 3; i++) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(new net.minecraft.world.item.Item[]{Items.APPLE, Items.BREAD, Items.CARROT}[i]));
            click(helper, s, player, Direction.SOUTH, at[i], 0.6, 0.4);
        }
        helper.assertTrue(shelf.item(0).is(Items.APPLE) && shelf.item(1).is(Items.BREAD) && shelf.item(2).is(Items.CARROT), "места полки: " + shelf.items());
        helper.setBlock(s.north(), Blocks.AIR);
        helper.assertBlockPresent(Blocks.AIR, s);
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(s)).inflate(1.5));
        helper.assertTrue(drops.stream().filter(e -> e.getItem().is(Items.APPLE) || e.getItem().is(Items.BREAD) || e.getItem().is(Items.CARROT)).count() == 3, "вещи с полки пропали: " + drops);
        drops.forEach(ItemEntity::discard);
        helper.succeed();
    }

    /** Свечи: свечами по свечам — ещё одна (до четырёх), пустой рукой — гаснут; люстра без опоры падает, щелчок гасит. */
    @GameTest(template = "empty")
    public static void candlesAndChandelier(GameTestHelper helper) {
        floor(helper);
        helper.setBlock(P, Reg.FLOATING_CANDLES.get());
        ServerPlayer player = player(helper, new ItemStack(Reg.DECOR_ITEMS.get("floating_candles").get(), 8));
        for (int i = 2; i <= 4; i++) {
            click(helper, P, player);
            helper.assertBlockProperty(P, MovingBlock.FloatingCandles.CANDLES, i);
            helper.assertBlockProperty(P, MovingBlock.LIT, true);
        }
        helper.assertTrue(helper.getBlockState(P).getLightEmission(helper.getLevel(), helper.absolutePos(P)) == 14, "свет четырёх свечей");
        player.getInventory().clearContent();
        click(helper, P, player);
        helper.assertBlockProperty(P, MovingBlock.LIT, false);
        helper.assertTrue(helper.getBlockState(P).getLightEmission(helper.getLevel(), helper.absolutePos(P)) == 0, "погасшие светят");

        BlockPos lamp = new BlockPos(1, 3, 1);
        helper.setBlock(lamp.above(), Blocks.STONE);
        helper.setBlock(lamp, Reg.ETHER_CHANDELIER.get());
        click(helper, lamp, player);
        helper.assertBlockProperty(lamp, MovingBlock.LIT, false);
        click(helper, lamp, player);
        helper.assertBlockProperty(lamp, MovingBlock.LIT, true);
        helper.setBlock(lamp.above(), Blocks.AIR);
        helper.assertBlockPresent(Blocks.AIR, lamp);
        helper.succeed();
    }

    /** Свечи ставятся прямо в воздух перед собой. */
    @GameTest(template = "empty")
    public static void candlesFloatInTheAir(GameTestHelper helper) {
        ServerPlayer player = player(helper, new ItemStack(Reg.DECOR_ITEMS.get("floating_candles").get(), 2));
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 1, 4.5));
        player.moveTo(at.x, at.y, at.z, 180, 0);
        // площадка обнесена барьером: взгляд не должен до него доставать
        player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_INTERACTION_RANGE).setBaseValue(2.7);
        player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        BlockPos p = BlockPos.containing(player.getEyePosition().add(player.getLookAngle().scale(2.6)));
        helper.assertTrue(helper.getLevel().getBlockState(p).is(Reg.FLOATING_CANDLES.get()), "в воздухе пусто: " + helper.getLevel().getBlockState(p));
        helper.assertTrue(player.getMainHandItem().getCount() == 1, "свеча не потрачена");
        helper.succeed();
    }

    /** Шкафы из дерева мода питают стол зачарований; сфера показывает час суток. */
    @GameTest(template = "empty")
    public static void shelvesEnchantAndSphereTellsTime(GameTestHelper helper) {
        for (var b : java.util.List.of(Reg.SILVERWOOD_BOOKSHELF, Reg.HONEYWOOD_BOOKSHELF, Reg.VEILWOOD_BOOKSHELF)) {
            helper.setBlock(P, b.get());
            helper.assertTrue(helper.getBlockState(P).getEnchantPowerBonus(helper.getLevel(), helper.absolutePos(P)) == 1f, b.getId() + ": нет силы зачарования");
        }
        long[][] hours = {{0, 0}, {1499, 0}, {1500, 1}, {12000, 8}, {23999, 15}, {24000, 0}, {-1, 15}};
        for (long[] h : hours) helper.assertTrue(MovingBlock.ArmillarySphere.hour(h[0]) == h[1], "час " + h[0] + ": " + MovingBlock.ArmillarySphere.hour(h[0]));
        helper.setBlock(P, Reg.ARMILLARY_SPHERE.get());
        int out = helper.getBlockState(P).getAnalogOutputSignal(helper.getLevel(), helper.absolutePos(P));
        helper.assertTrue(out == MovingBlock.ArmillarySphere.hour(helper.getLevel().getDayTime()), "компаратор сферы: " + out);
        helper.succeed();
    }

    /** Щелчок раскручивает сферу (п. 4.139): толчок длится 80 тактов, на показания и состояние блока не влияет. */
    @GameTest(template = "empty")
    public static void clickSpinsTheSphere(GameTestHelper helper) {
        helper.setBlock(P, Reg.ARMILLARY_SPHERE.get());
        var level = helper.getLevel();
        BlockPos abs = helper.absolutePos(P);
        BlockState before = helper.getBlockState(P);
        var be = (arcanum.decor.DecorBlockEntity) level.getBlockEntity(abs);
        long now = level.getGameTime();
        helper.assertTrue(be.push(now) == 0, "нетронутая сфера уже крутится");
        var used = before.useWithoutItem(level, player(helper, ItemStack.EMPTY), new net.minecraft.world.phys.BlockHitResult(abs.getCenter(), Direction.UP, abs, false));
        helper.assertTrue(used.consumesAction(), "сфера не приняла щелчок");
        helper.assertTrue(before.triggerEvent(level, abs, 1, 0), "событие не дошло до сферы");
        helper.assertTrue(be.push(now) == 1 && be.push(now + 40) == 0.5f && be.push(now + 80) == 0, "толчок: " + be.push(now) + ", " + be.push(now + 40));
        helper.assertTrue(helper.getBlockState(P) == before, "щелчок сменил состояние блока");
        helper.succeed();
    }

    /** Телескоп: днём, под сплошной крышей и в дождь звёзды молчат, ясной ночью отвечают раз за ночь. */
    @GameTest(template = "empty", batch = "arcanum_stars", timeoutTicks = 200)
    public static void telescopeReadsTheSky(GameTestHelper helper) {
        var level = helper.getLevel();
        long day = level.getDayTime();
        BlockPos abs = helper.absolutePos(P);
        helper.setBlock(P, Reg.TELESCOPE.get().defaultBlockState().setValue(TelescopeBlock.FACING, Direction.NORTH));
        ServerPlayer player = player(helper, ItemStack.EMPTY);
        level.setDayTime(24000L * 5 + 6000);
        helper.runAfterDelay(20, () -> {
            helper.assertTrue("day".equals(TelescopeBlock.blind(level, abs)), "днём: " + TelescopeBlock.blind(level, abs));
            helper.assertTrue(TelescopeBlock.read(player, abs) == null && !Milestones.has(player, "stargazer"), "звёзды днём");
            level.setDayTime(24000L * 5 + 18000);
            for (int z = 0; z <= 2; z++) helper.setBlock(new BlockPos(2, 4, z), Blocks.STONE);
        });
        helper.runAfterDelay(50, () -> {
            helper.assertTrue("roof".equals(TelescopeBlock.blind(level, abs)), "под крышей: " + TelescopeBlock.blind(level, abs));
            helper.setBlock(new BlockPos(2, 4, 0), Blocks.AIR); // свес над головой, но впереди открыто — как на балконе башни
        });
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(TelescopeBlock.blind(level, abs) == null, "ясной ночью: " + TelescopeBlock.blind(level, abs));
            level.setRainLevel(1f);
            String rain = TelescopeBlock.blind(level, abs);
            level.setRainLevel(0f);
            helper.assertTrue("clouds".equals(rain), "в дождь: " + rain);
            TelescopeBlock.read(player, abs);
            helper.assertTrue(Milestones.has(player, "stargazer"), "нет достижения звездочёта");
            helper.assertTrue(player.getPersistentData().getLong("arcanum_stargazed") == level.getDayTime() / 24000L, "ночь не запомнилась");
            level.setDayTime(day);
            helper.succeed();
        });
    }
}
