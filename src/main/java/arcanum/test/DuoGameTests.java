package arcanum.test;

import java.util.List;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.content.EssenceCrystalItem;
import arcanum.research.PlayerKnowledge;
import arcanum.runic.RunicCrafting;
import arcanum.runic.RunicWorkbenchBlockEntity;
import arcanum.runic.RunicWorkbenchMenu;
import arcanum.staff.Casting;
import arcanum.staff.ElementSigils;
import arcanum.staff.SigilMod;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Игра вдвоём (п. 4.148): общий верстак платит один раз, печати не трогают друга, которого бить нельзя. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class DuoGameTests {
    private DuoGameTests() {}

    private static ServerPlayer player(GameTestHelper helper, double x, double z, float yaw) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        p.moveTo(at.x, at.y, at.z, yaw, 0f);
        p.setYHeadRot(yaw);
        return p;
    }

    private static void away(ServerPlayer... ps) {
        for (ServerPlayer p : ps) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
    }

    /** Двое щёлкают по результату в один и тот же тик: посох один, вторая рука остаётся пустой. */
    @GameTest(template = "empty", batch = "duo_table")
    public static void runicTablePaysOnce(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Reg.RUNIC_WORKBENCH.get());
        RunicWorkbenchBlockEntity be = helper.getBlockEntity(at);
        ServerPlayer a = player(helper, 0.5, 1.5, 0), b = player(helper, 2.5, 1.5, 0);
        for (ServerPlayer p : List.of(a, b)) PlayerKnowledge.of(p).doneEntries.add(RunicCrafting.STAFF_RESEARCH);
        be.items().setStackInSlot(RunicCrafting.GRID + 1, new ItemStack(Reg.COPPER_CAP.get()));
        be.items().setStackInSlot(RunicCrafting.GRID + 4, EssenceCrystalItem.of(ArcanumMod.rl("ignis")));
        be.items().setStackInSlot(RunicCrafting.GRID + 7, new ItemStack(Reg.OAK_SHAFT.get()));
        RunicWorkbenchMenu ma = new RunicWorkbenchMenu(1, a.getInventory(), be), mb = new RunicWorkbenchMenu(2, b.getInventory(), be);
        ma.broadcastChanges();
        mb.broadcastChanges();
        helper.assertTrue(mb.getSlot(RunicWorkbenchMenu.RESULT_SLOT).getItem().is(Reg.STAFF.get()), "оба видят посох");
        ma.clicked(RunicWorkbenchMenu.RESULT_SLOT, 0, ClickType.PICKUP, a);
        mb.clicked(RunicWorkbenchMenu.RESULT_SLOT, 0, ClickType.PICKUP, b);
        helper.assertTrue(ma.getCarried().is(Reg.STAFF.get()), "первый взял посох");
        helper.assertTrue(mb.getCarried().isEmpty(), "второму ничего: " + mb.getCarried());
        mb.clicked(RunicWorkbenchMenu.RESULT_SLOT, 0, ClickType.QUICK_MOVE, b);
        helper.assertTrue(!b.getInventory().contains(new ItemStack(Reg.STAFF.get())) && b.getInventory().countItem(Reg.STAFF.get()) == 0, "и с Shift — тоже");
        away(a, b);
        helper.succeed();
    }

    /** Команда без огня по своим: тихое Ледяное копьё, порыв и искра проходят мимо друга, а зомби за ним получает своё. */
    @GameTest(template = "empty_tall", batch = "duo_friend", timeoutTicks = 60)
    public static void sigilsSpareFriends(GameTestHelper helper) {
        ServerPlayer a = player(helper, 1.5, 0.5, 0), b = player(helper, 1.5, 2.3, 180);
        Mob zombie = helper.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(1, 2, 4));
        Vec3 z = helper.absoluteVec(new Vec3(1.5, 2, 4.2));
        zombie.moveTo(z.x, z.y, z.z, 180, 0);
        var board = helper.getLevel().getScoreboard();
        PlayerTeam team = board.getPlayerTeam("arcanum_duo") != null ? board.getPlayerTeam("arcanum_duo") : board.addPlayerTeam("arcanum_duo");
        team.setAllowFriendlyFire(false);
        var server = helper.getLevel().getServer();
        boolean pvp = server.isPvpAllowed(); // на тестовом сервере бой между игроками выключен
        server.setPvpAllowed(true);
        board.addPlayerToTeam(a.getScoreboardName(), team);
        board.addPlayerToTeam(b.getScoreboardName(), team);
        Vec3 was = b.position();
        List<SigilMod> quiet = List.of(SigilMod.SILENCE);
        ElementSigils.frostLance(a, 1f, quiet);
        helper.assertTrue(!b.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && b.getHealth() == b.getMaxHealth(), "копьё друга не тронуло");
        helper.assertTrue(zombie.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "а зомби за ним — задело");
        Casting.perform(a, Sigil.GUST, 1f, List.of(), 1);
        helper.assertTrue(b.getDeltaMovement().horizontalDistance() < 0.05, "порыв друга не сдул: " + b.getDeltaMovement());
        team.setAllowFriendlyFire(true);
        ElementSigils.frostLance(a, 1f, quiet);
        helper.assertTrue(b.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "с разрешённым боем копьё бьёт и игрока");
        helper.assertTrue(b.position().distanceTo(was) < 0.01, "друг стоит, где стоял");
        board.removePlayerTeam(team);
        server.setPvpAllowed(pvp);
        away(a, b);
        zombie.discard();
        helper.succeed();
    }
}
