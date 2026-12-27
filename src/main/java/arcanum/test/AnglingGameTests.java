package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.angling.Angling;
import arcanum.angling.AquariumBlock;
import arcanum.angling.CarpetItem;
import arcanum.angling.CatchLog;
import arcanum.angling.FishItem;
import arcanum.angling.FlyingCarpet;
import arcanum.angling.StarHook;
import arcanum.angling.logic.FishMath;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.decor.ShowBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Полёт и рыбалка (п. 4.146): ковёр носит и сворачивается, рыба ловится и записывается, аквариумы срастаются. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class AnglingGameTests {
    private AnglingGameTests() {}

    private static ServerPlayer player(GameTestHelper helper, ItemStack held, double x, double y, double z, float yaw, float pitch) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.getAbilities().instabuild = false;
        Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
        p.moveTo(at.x, at.y, at.z, yaw, pitch);
        p.setYHeadRot(yaw);
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        return p;
    }

    private static ItemStack rod() {
        return new ItemStack(Reg.SILVER_ROD.get());
    }

    /** Пруд 5×5 глубиной в блок, берег — у дальней стены. */
    private static void pond(GameTestHelper helper) {
        ArcanumGameTests.forceAround(helper, helper.absolutePos(new BlockPos(2, 2, 2)), 6, true);
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            boolean rim = x == 0 || z == 0 || x == 4 || z == 4;
            helper.setBlock(new BlockPos(x, 1, z), rim ? Blocks.STONE : Blocks.WATER);
        }
    }

    /** Поплавок игрока, уже на воде. */
    private static StarHook afloat(GameTestHelper helper, ServerPlayer p) {
        StarHook h = new StarHook(p, helper.getLevel(), 0, 0);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2.1, 2.5));
        h.moveTo(at.x, at.y, at.z);
        h.setDeltaMovement(0, -0.05, 0);
        helper.getLevel().addFreshEntity(h);
        return h;
    }

    /** Подсечка → борьба → рыба в руках, запись в книге улова, трофей помнит размер. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void fishIsLandedAndLogged(GameTestHelper helper) {
        pond(helper);
        ServerPlayer p = player(helper, rod(), 2.5, 2, 0.5, 0, 30);
        StarHook h = afloat(helper, p);
        int trophy = Fish.HONEY_CARP.trophy() + 1;
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(h.state() == StarHook.FLOAT, "поплавок не на воде: " + h.state()))
                .thenExecute(() -> {
                    helper.assertFalse(h.overVoid(), "вода принята за пустоту");
                    h.force(new Angling.Bite(Fish.HONEY_CARP, trophy, ItemStack.EMPTY));
                    Reg.SILVER_ROD.get().use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
                    helper.assertTrue(h.state() == StarHook.FIGHT && h.fish() == Fish.HONEY_CARP, "не подсеклась: " + h.state());
                    h.fight().progress = 1;
                })
                .thenWaitUntil(() -> helper.assertTrue(h.isRemoved(), "поплавок не вернулся: " + h.state()))
                .thenExecute(() -> {
                    ItemStack got = ItemStack.EMPTY;
                    for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).getItem() instanceof FishItem) got = p.getInventory().getItem(i);
                    helper.assertTrue(got.is(Reg.FISH.get(Fish.HONEY_CARP).get()) && FishItem.size(got) == trophy, "не тот улов: " + got);
                    CatchLog.Entry e = CatchLog.of(p).of(Fish.HONEY_CARP);
                    helper.assertTrue(e.count() == 1 && e.best() == trophy, "не записан: " + e);
                    helper.assertTrue(Milestones.has(p, "fish_first") && Milestones.has(p, "fish_trophy") && !Milestones.has(p, "fish_void"), "не те достижения");
                    helper.assertTrue(StarHook.of(p) == null, "поплавок ещё числится за игроком");
                    helper.succeed();
                });
    }

    /** Перетянул — леска лопнула, рыбы нет; убрал удочку — поплавок исчез; сорвавшаяся поклёвка ждёт снова. */
    @GameTest(template = "empty", timeoutTicks = 260)
    public static void lineSnapsAndRodMatters(GameTestHelper helper) {
        pond(helper);
        ServerPlayer p = player(helper, rod(), 2.5, 2, 0.5, 0, 30);
        StarHook[] h = {afloat(helper, p)};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(h[0].state() == StarHook.FLOAT, "не на воде"))
                .thenExecute(() -> h[0].force(new Angling.Bite(Fish.HONEY_CARP, 40, ItemStack.EMPTY)))
                .thenWaitUntil(() -> helper.assertTrue(h[0].state() == StarHook.FLOAT, "проспал поклёвку, а поплавок в состоянии " + h[0].state()))
                .thenExecute(() -> {
                    h[0].force(new Angling.Bite(Fish.HONEY_CARP, 40, ItemStack.EMPTY));
                    h[0].strike();
                    h[0].fight().tension = 1.2f;
                })
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(h[0].isRemoved(), "леска цела");
                    helper.assertTrue(CatchLog.of(p).kinds() == 0, "сорвавшаяся рыба записана");
                    helper.assertTrue(p.getMainHandItem().getDamageValue() >= 3, "обрыв не стоил прочности");
                    h[0] = afloat(helper, p);
                })
                .thenExecuteAfter(5, () -> {
                    helper.assertFalse(h[0].isRemoved(), "второй поплавок пропал сам");
                    p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                })
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(h[0].isRemoved(), "удочки нет, а поплавок плавает");
                    helper.succeed();
                });
    }

    /** Находки из воды и пустоты всегда что-то дают, обычная вода днём — только обычную рыбу. */
    @GameTest(template = "empty")
    public static void findsAreNeverEmpty(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = player(helper, rod(), 2.5, 2, 2.5, 0, 0);
        for (var key : new net.minecraft.resources.ResourceKey<?>[]{Angling.WATER_FINDS, Angling.VOID_FINDS}) {
            @SuppressWarnings("unchecked")
            var table = level.getServer().reloadableRegistries().getLootTable((net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable>) key);
            for (int i = 0; i < 20; i++) {
                var out = table.getRandomItems(new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, p.position()).withParameter(LootContextParams.TOOL, rod())
                        .withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.FISHING));
                helper.assertTrue(out.size() == 1 && !out.get(0).isEmpty(), key.location() + " дала " + out);
            }
        }
        helper.assertTrue(FishMath.school(FishMath.Haunt.WATER, false, false).isEmpty(), "днём в ясную погоду клюют дивные рыбы");
        for (Fish f : Fish.values()) helper.assertTrue(new ItemStack(Reg.FISH.get(f).get()).is(net.minecraft.tags.ItemTags.FISHES), f.id + " не рыба");
        helper.succeed();
    }

    /** Чужая рыба в аквариум не лезет, своих — три; соседние срастаются, пустая рука достаёт последнюю. */
    @GameTest(template = "empty")
    public static void aquariumHoldsThreeAndJoins(GameTestHelper helper) {
        BlockPos a = new BlockPos(1, 2, 2), b = new BlockPos(2, 2, 2);
        helper.setBlock(a, Reg.AQUARIUM.get());
        helper.setBlock(b, Reg.AQUARIUM.get());
        helper.getLevel().getBlockState(helper.absolutePos(a)).updateNeighbourShapes(helper.getLevel(), helper.absolutePos(a), 3);
        helper.getLevel().getBlockState(helper.absolutePos(b)).updateNeighbourShapes(helper.getLevel(), helper.absolutePos(b), 3);
        helper.assertBlockProperty(a, AquariumBlock.JOINED.get(Direction.EAST), true);
        helper.assertBlockProperty(b, AquariumBlock.JOINED.get(Direction.WEST), true);
        helper.assertBlockProperty(a, AquariumBlock.JOINED.get(Direction.WEST), false);
        ServerPlayer p = player(helper, FishItem.of(Fish.VEILTAIL, 20).copyWithCount(5), 1.5, 2, 4.2, 180, 0);
        ShowBlockEntity be = helper.getBlockEntity(a);
        for (int i = 0; i < 4; i++) click(helper, a, p);
        helper.assertTrue(be.filled() == 3 && p.getMainHandItem().getCount() == 2, "внутри " + be.filled() + ", в руке " + p.getMainHandItem().getCount());
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        click(helper, a, p);
        helper.assertTrue(be.filled() == 2 && !p.getInventory().isEmpty(), "рыбу не достать");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COD));
        click(helper, b, p);
        helper.assertTrue(helper.<ShowBlockEntity>getBlockEntity(b).filled() == 0, "треска в аквариуме для дивных рыб");
        helper.succeed();
    }

    private static void click(GameTestHelper helper, BlockPos pos, ServerPlayer p) {
        BlockPos abs = helper.absolutePos(pos);
        helper.useBlock(pos, p, new BlockHitResult(Vec3.atCenterOf(abs), Direction.SOUTH, abs, false));
    }

    /** Расстелил, перекрасил, сел вдвоём (третьему нет места), свернул — цвет остался. */
    @GameTest(template = "empty", timeoutTicks = 120)
    public static void carpetCarriesTwoAndKeepsColour(GameTestHelper helper) {
        ArcanumGameTests.forceAround(helper, helper.absolutePos(new BlockPos(2, 2, 2)), 6, true);
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        ServerPlayer p = player(helper, new ItemStack(Reg.FLYING_CARPET_ITEM.get()), 2.5, 2, 0.6, 0, 40);
        p.setOnGround(true);
        Reg.FLYING_CARPET_ITEM.get().use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        AABB box = new AABB(helper.absolutePos(new BlockPos(2, 2, 2))).inflate(4);
        var found = helper.getLevel().getEntitiesOfClass(FlyingCarpet.class, box);
        helper.assertTrue(found.size() == 1 && found.get(0).color() == DyeColor.BLUE, "ковёр не расстелился: " + found);
        FlyingCarpet c = found.get(0);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RED_DYE));
        c.interact(p, InteractionHand.MAIN_HAND);
        helper.assertTrue(c.color() == DyeColor.RED, "краска не взялась");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        ServerPlayer q = player(helper, ItemStack.EMPTY, 1.5, 2, 0.6, 0, 0), r = player(helper, ItemStack.EMPTY, 3.5, 2, 0.6, 0, 0);
        c.interact(p, InteractionHand.MAIN_HAND);
        q.interactOn(p, InteractionHand.MAIN_HAND); // щелчок по сидящему — то же, что по ковру (п. 4.148)
        c.interact(r, InteractionHand.MAIN_HAND);
        helper.assertTrue(p.getVehicle() == c && q.getVehicle() == c && r.getVehicle() == null, "расселись не так: " + c.getPassengers());
        helper.assertTrue(c.getControllingPassenger() == p && Milestones.has(p, "carpet_first"), "правит не первый");
        q.setYRot(c.getYRot() + 180);
        c.positionRider(q);
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(q.getYRot() - c.getYRot())) < 106, "второй седок вывернул шею: " + q.getYRot());
        p.stopRiding();
        q.stopRiding();
        c.roll(p);
        ItemStack got = ItemStack.EMPTY;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).getItem() instanceof CarpetItem) got = p.getInventory().getItem(i);
        helper.assertTrue(c.isRemoved() && got.get(DataComponents.BASE_COLOR) == DyeColor.RED, "свернулся не так: " + got);
        helper.succeed();
    }

    /** Без седока ковёр мягко ложится на землю, а не висит и не проваливается; падающего ловит в воздухе. */
    @GameTest(template = "empty_tall", timeoutTicks = 200)
    public static void carpetSettlesAndCatches(GameTestHelper helper) {
        ArcanumGameTests.forceAround(helper, helper.absolutePos(new BlockPos(2, 2, 2)), 6, true);
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        ServerPlayer p = player(helper, new ItemStack(Reg.FLYING_CARPET_ITEM.get()), 2.5, 7, 2.5, 0, 0);
        p.setOnGround(false);
        p.fallDistance = 4;
        Reg.FLYING_CARPET_ITEM.get().use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        helper.assertTrue(p.getVehicle() instanceof FlyingCarpet && p.getMainHandItem().isEmpty(), "ковёр не поймал: " + p.getVehicle());
        FlyingCarpet c = (FlyingCarpet) p.getVehicle();
        p.stopRiding();
        double floor = helper.absolutePos(new BlockPos(0, 2, 0)).getY();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(c.getY() - floor < 0.35, "висит: " + (c.getY() - floor)))
                .thenExecuteAfter(20, () -> {
                    helper.assertTrue(c.getY() - floor > -0.05 && c.getY() - floor < 0.35, "лежит на " + (c.getY() - floor));
                    helper.succeed();
                });
    }
}
