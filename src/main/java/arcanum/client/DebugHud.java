package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.content.CrucibleBlock;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.JarData;
import arcanum.staff.SigilMod;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=hud} (п. 4.119): всё, что рисуется поверх мира. Игрок с посохом и в Монокле стоит перед
 * рядом приборов: кольцо изучения, плашки тигля, банки, Матрицы и тотема, трата эфира, перезарядка, нехватка эфира,
 * Искажение; в конце — переворот листа в путеводителе по фазам.
 */
final class DebugHud {
    private DebugHud() {}

    private static BlockPos base;
    private static int step = -1;
    private static long wait;

    /** Шаг: что сделать, через сколько снять (мс) и как назвать снимки. */
    private record Step(Runnable run, long[] after, String... names) {}

    private static List<Step> plan;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = false;
            server(mc, DebugHud::build);
            plan = plan(mc);
        }
        if (t < 100 && mc.player != null) mc.player.getInventory().selected = 0; // посох — в первой ячейке, а рука могла остаться на другой
        if (t < 160 || mc.level == null || DebugShots.pending() || net.minecraft.Util.getMillis() < wait) return;
        if (++step >= plan.size()) {
            UiMotion.slow = 1f;
            DebugShots.finish("hud");
            return;
        }
        Step s = plan.get(step);
        s.run.run();
        for (int i = 0; i < s.names.length; i++) DebugShots.shotAfter(s.names[i], s.after[i]);
        wait = net.minecraft.Util.getMillis() + 400;
    }

    private static List<Step> plan(Minecraft mc) {
        return List.of(
                new Step(() -> look(mc, 0, 6, 0), new long[]{2500}, "sky"),
                new Step(() -> {
                    ClientHooks.knowledge.scannedBlocks.remove(ArcanumMod.rl("crucible"));
                    look(mc, 0, 0, 0);
                }, new long[]{1000, 1350, 2100, 5000}, "scan_a", "scan_b", "scan_done", "crucible"),
                new Step(() -> look(mc, 3, 0, 0), new long[]{4000}, "jar"),
                new Step(() -> look(mc, 6, 0, 0), new long[]{4000}, "matrix"),
                new Step(() -> look(mc, 9, 0, 0), new long[]{4000}, "totem"),
                new Step(() -> ether(mc, 34f, 80), new long[]{260, 900, 2200}, "cast_a", "cast_b", "cast_c"),
                new Step(() -> select(mc, 1), new long[]{300, 2500}, "swap_a", "swap_b"),
                new Step(() -> ether(mc, 0.6f, 0), new long[]{3500}, "poor"),
                new Step(() -> server(mc, (sp, level) -> arcanum.warp.Warp.add(sp, arcanum.warp.Warp.Layer.STICKY, 12)), new long[]{3000}, "warp"),
                new Step(() -> server(mc, (sp, level) -> {
                    sp.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                    arcanum.warp.Warp.add(sp, arcanum.warp.Warp.Layer.STICKY, -12);
                    StaffItem.setData(sp.getMainHandItem(), StaffItem.data(sp.getMainHandItem()).withEther(500f));
                }), new long[]{3500}, "plain"),
                new Step(() -> mc.setScreen(GuideScreen.at(3)), new long[]{2500}, "book"),
                new Step(() -> turn(mc, 4), new long[]{1900, 3500, 5000, 6500, 9000}, "turn_20", "turn_36", "turn_52", "turn_68", "turn_end"),
                new Step(() -> turn(mc, 3), new long[]{2600, 6000}, "back_27", "back_62"));
    }

    private static void turn(Minecraft mc, int to) {
        UiMotion.slow = 28f; // переворот на 9,5 с: в фоновом окне кадры редкие
        if (mc.screen instanceof GuideScreen gs) gs.show(to);
    }

    private static void look(Minecraft mc, int dx, int up, int dz) {
        server(mc, (sp, level) -> DebugShots.lookFrom(sp, base.getX() + dx + 0.5, base.getY() + 2.62, base.getZ() + 3.4,
                base.getX() + dx + 0.5, base.getY() + (up > 0 ? up + 1.5 : 1.55), base.getZ() + 0.5));
    }

    private static void ether(Minecraft mc, float value, int cooldown) {
        server(mc, (sp, level) -> {
            ItemStack staff = sp.getMainHandItem();
            StaffItem.setData(staff, StaffItem.data(staff).withEther(value));
            if (cooldown > 0) sp.getCooldowns().addCooldown(staff.getItem(), cooldown);
        });
    }

    private static void select(Minecraft mc, int index) {
        server(mc, (sp, level) -> StaffItem.setData(sp.getMainHandItem(), StaffItem.data(sp.getMainHandItem()).withActive(index)));
    }

    private static void server(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> run) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) run.accept(sp, sp.serverLevel());
        });
    }

    private static void build(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(1000);
        level.setWeatherParameters(6000, 0, false, false);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        base = BlockPos.containing(sp.getX() + 60, 220, sp.getZ() + 200);
        for (int dx = -6; dx <= 15; dx++) for (int dz = -6; dz <= 6; dz++) for (int dy = 0; dy <= 5; dy++)
            level.setBlock(base.offset(dx, dy, dz), (dy == 0 ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlockAndUpdate(base.below(1), Blocks.LAVA_CAULDRON.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.MAGMA_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(base.above(), Reg.CRUCIBLE.get().defaultBlockState().setValue(CrucibleBlock.LEVEL, 3).setValue(CrucibleBlock.BOILING, true));
        if (level.getBlockEntity(base.above()) instanceof CrucibleBlockEntity c) {
            c.init(1000, null);
            c.addEssences(new EssenceList(Map.of(ArcanumMod.rl("aqua"), 14, ArcanumMod.rl("ignis"), 9, ArcanumMod.rl("terra"), 6)));
        }
        BlockPos jar = base.offset(3, 1, 0);
        level.setBlockAndUpdate(jar, Reg.ESSENCE_JAR.get().defaultBlockState());
        if (level.getBlockEntity(jar) instanceof EssenceJarBlockEntity j)
            j.setData(new JarData(Optional.of(ArcanumMod.rl("ignis")), 150, Optional.empty()));
        level.setBlockAndUpdate(base.offset(6, 1, 0), Reg.RITUAL_MATRIX.get().defaultBlockState());
        level.setBlockAndUpdate(base.offset(9, 1, 0), Reg.ABSORBER_TOTEM.get().defaultBlockState());
        if (level.getBlockEntity(base.offset(9, 1, 0)) instanceof arcanum.ward.AbsorberTotemBlockEntity a) a.setStored(38f, 0);
        sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.STARSILVER, StaffParts.Cap.GOLD, "arcanum:aqua", 500f);
        StaffItem.setData(staff, StaffItem.data(staff).withSlots(6).withSigil(StaffParts.Sigil.SPARK)
                .withSigil(StaffParts.Sigil.FROST_LANCE, List.of(SigilMod.POWER)).withSigil(StaffParts.Sigil.STONE_SPIKES)
                .withSigil(StaffParts.Sigil.ORE_SENSE).withActive(0).withEther(500f));
        sp.getInventory().selected = 0;
        sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, staff);
        DebugShots.lookFrom(sp, base.getX() + 0.5, base.getY() + 2.62, base.getZ() + 3.4, base.getX() + 0.5, base.getY() + 7, base.getZ() + 0.5);
    }
}
