package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.staff.Casting;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;


/**
 * Сцена {@code -PdebugScreen=spells} (п. 4.61): посох с 10 гнёздами и 10 печатями; сначала — ряд гнёзд в углу экрана,
 * затем со спины (F5) по очереди каждая печать: в стену, в пол, в трёх неподвижных зомби. Печати применяет сервер
 * ({@link Casting#cast}), как от ПКМ; снимки — сериями после кадра.
 */
final class DebugSpells {
    private DebugSpells() {}

    private static final StaffParts.Sigil[] SIGILS = {StaffParts.Sigil.SPARK, StaffParts.Sigil.RIFT, StaffParts.Sigil.GUST,
            StaffParts.Sigil.LANTERN, StaffParts.Sigil.EXCHANGE, StaffParts.Sigil.STASIS, StaffParts.Sigil.WARD,
            StaffParts.Sigil.CHAIN_LIGHTNING, StaffParts.Sigil.RAISE, StaffParts.Sigil.WIND_STEP};
    private static BlockPos base = BlockPos.ZERO;

    /** Шаги: тик → (печать или действие, куда смотреть: x, y, z от центра площадки). */
    private static final Object[][] PLAN = {
            // п. 4.74: по снимку на применение — через столько-то мс после того, как клиент получил отклик этого вида
            {0, "setup"}, {45, "series hud 1 0"}, {90, "view"},
            {100, "series spark_trail 1 110"}, {100, "cast spark 0 1.4 8.5"},
            {140, "after FIREBURST spark_burst 60"}, {140, "cast spark 0 1.4 8.5"},
            {180, "after ARC chain 40"}, {180, "cast chain_lightning 2.5 1 8.5"},
            {220, "after ARC chain_side 110"}, {220, "cast chain_lightning 2.5 1 8.5"}, {220, "move -6 1 3 0 1.4 6"},
            {260, "after ARC rift 40"}, {260, "cast rift 5 2.5 4"}, {260, "move 4.6 1 -0.8 2 2.4 2.2"},
            {300, "after BLOCK exchange 60"}, {300, "cast exchange 5 1.5 4"},
            {340, "after GUST gust 120"}, {340, "cast gust 0 1.2 8.5"},
            {380, "after CAGE stasis 250"}, {380, "cast stasis -2.5 1 8.5"},
            {420, "after WARD ward 250"}, {420, "cast ward 0 1.6 6"},
            {460, "after BLOOM lantern 80"}, {460, "cast lantern -2 0 3"},
            {500, "after BLOCK raise 120"}, {500, "cast raise -3 0 2.5"},
            {540, "after DASH wind_step 120"}, {540, "cast wind_step -8 3.2 1"},
            {580, "after LANCE frost_lance 100"}, {580, "cast frost_lance 0 1.4 8.5"}, {580, "move -5.5 1 2.5 0 1.4 5"},
            {620, "after MEND mend 250"}, {620, "cast mend 0 1 3"},
            {660, "after SPIKE stone_spikes 250"}, {660, "cast stone_spikes 0 0 8"}, {660, "move -5.5 1 2 0 0.6 5"},
            {700, "after VORTEX vortex 1500"}, {700, "cast vortex 0 1.6 8.5"},
            // п. 4.80: боевые печати и печати странника (жест посоха — взмах с сервера)
            {820, "after BLADE wind_blades 1200"}, {820, "cast wind_blades 0 1.3 8.5"},
            {880, "after QUAKE quake 420"}, {880, "cast quake 0 0 5"},
            {940, "series quake_slam 1 0"}, {940, "cast quake 0 0 5"},
            {1000, "after METEOR meteor_fall 2600"}, {1000, "cast meteor 0 0.05 8"},
            {1060, "after IMPACT meteor_impact 120"}, {1060, "cast meteor 0 0.05 8"},
            {1120, "after DRAIN drain 1500"}, {1120, "channel drain -5 1.45 8.0 70"},
            {1240, "after GROWTH growth 300"}, {1240, "cast growth -2 0.95 5"},
            {1280, "after SENSE ore_sense 3500"}, {1280, "cast ore_sense 0 0 4"},
            {1360, "after LEVITATE levitate 1400"}, {1360, "hold levitate 0 2.5 8 60"},
            {1460, "after BRIDGE ether_bridge 4000"}, {1460, "cast ether_bridge 9.5 0.4 -3 at 1 -3"},
            {1540, "series meteor_raise 1 0"}, {1540, "cast meteor 0 0.05 8"},
            {1600, "done"},
    };

    private static arcanum.core.Fx.Kind pendingKind;
    private static String pendingShot;
    private static long pendingMs;

    /** Клиент получил отклик мира: если сцена ждёт этот вид — снимок через заданные мс (снимки пишутся ~1.5 с). */
    static void onFx(arcanum.core.Fx.Kind kind) {
        if (kind == arcanum.core.Fx.Kind.SPIKE && spikeLog < 0) spikeLog = 6;
        if (kind != pendingKind) return;
        pendingKind = null;
        DebugShots.shotAfter(pendingShot, pendingMs);
    }

    private static int spikeLog = -1;
    /** Удержание ПКМ для печатей удержания: с какого и до какого шага сцены клавиша нажата. */
    private static int holdFrom = -1, holdUntil = -1, channelStop = -1;
    /** Откуда применить печать (x, z от середины площадки) — для шага cast … at px pz. */
    private static double[] from;

    /** Шипы на клиенте: сколько показных моделей блоков рядом и где они (проверка, что их видно). */
    private static void logSpikes(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        int n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            if (!(e instanceof net.minecraft.world.entity.Display.BlockDisplay d) || e.distanceTo(mc.player) > 24) continue;
            var rs = d.renderState();
            var t = rs == null ? null : rs.transformation().get(1f);
            if (n++ < 3) ArcanumMod.LOG.info("Arcanum debug: spike {} at {} state {} render {} translation {} scale {}", n, d.position(),
                    d.blockRenderState() == null ? null : d.blockRenderState().blockState(), rs != null,
                    t == null ? null : t.getTranslation(), t == null ? null : t.getScale());
        }
        ArcanumMod.LOG.info("Arcanum debug: spikes on client: {}", n);
    }

    static void tick(Minecraft mc, int k) {
        if (spikeLog > 0 && --spikeLog == 0) {
            logSpikes(mc);
        }
        if (k == holdFrom) mc.options.keyUse.setDown(true);
        if (k == holdUntil) {
            mc.options.keyUse.setDown(false);
            ArcanumMod.LOG.info("Arcanum debug: hold released, using {}, ether {}", mc.player != null && mc.player.isUsingItem(),
                    mc.player == null ? -1 : StaffItem.data(mc.player.getMainHandItem()).ether());
        }
        if (k == holdFrom + 10) ArcanumMod.LOG.info("Arcanum debug: hold, using {}", mc.player != null && mc.player.isUsingItem());
        if (k == channelStop && mc.getSingleplayerServer() != null && mc.player != null) {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) sp.stopUsingItem();
            });
        }
        for (Object[] step : PLAN) if ((int) step[0] == k) {
            String[] a = ((String) step[1]).split(" ");
            if (a[0].equals("channel")) channelStop = k + Integer.parseInt(a[5]);
            if (a[0].equals("hold")) {
                // ПКМ — через секунду: окно в фоне обрабатывает пакеты редко, клиент должен успеть повернуться к цели
                holdFrom = k + 20;
                holdUntil = k + 20 + Integer.parseInt(a[5]);
            }
            run(mc, a);
        }
    }

    private static void run(Minecraft mc, String[] a) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        switch (a[0]) {
            case "setup" -> {
                FxParticles.Bolt.hold = 6; // окно в фоне рисует кадр в ~1,5 с — разряд должен дожить до снимка
                FxParticles.Crescent.hold = 8;
                FxParticles.Meteor.hold = 3;
                mc.options.pauseOnLostFocus = false; // окно в фоне — без меню паузы посреди сцены
                mc.options.hideGui = false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                server.execute(() -> setup(server.getPlayerList().getPlayer(uuid)));
            }
            case "view" -> {
                mc.options.hideGui = true;
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case "cast" -> { // cast <печать> x y z [at px pz] — смотреть на точку; at — откуда (иначе из середины площадки)
                StaffParts.Sigil sigil = StaffParts.Sigil.byId(a[1]);
                Vec3 look = Vec3.atBottomCenterOf(base).add(Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4]));
                from = a.length >= 8 && a[5].equals("at") ? new double[]{Double.parseDouble(a[6]), Double.parseDouble(a[7])} : null;
                server.execute(() -> cast(server.getPlayerList().getPlayer(uuid), sigil, look));
            }
            case "channel" -> { // печать удержания целиком на сервере: каст и удержание (клиентский ПКМ шлёт свой, ещё старый поворот)
                StaffParts.Sigil sigil = StaffParts.Sigil.byId(a[1]);
                Vec3 look = Vec3.atBottomCenterOf(base).add(Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4]));
                from = null;
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                    ItemStack staff = prepare(sp, sigil, look);
                    boolean ok = sp != null && Casting.cast(sp, staff);
                    if (ok) sp.startUsingItem(InteractionHand.MAIN_HAND);
                    ArcanumMod.LOG.info("Arcanum debug: spells channel {} → {}", sigil.id, ok);
                });
            }
            case "hold" -> { // печать удержания: на сервере — выбрать и прицелиться, клиент сам держит ПКМ (tick)
                StaffParts.Sigil sigil = StaffParts.Sigil.byId(a[1]);
                Vec3 look = Vec3.atBottomCenterOf(base).add(Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4]));
                server.execute(() -> prepare(server.getPlayerList().getPlayer(uuid), sigil, look));
            }
            case "move" -> { // после применения: отойти в сторону и смотреть на точку — волну и луч видно сбоку
                double[] v = new double[6];
                for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(a[i + 1]);
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                    if (sp == null) return;
                    Vec3 at = Vec3.atBottomCenterOf(base).add(v[0], v[1], v[2]);
                    Vec3 to = Vec3.atBottomCenterOf(base).add(v[3], v[4], v[5]).subtract(at.add(0, sp.getEyeHeight(), 0));
                    float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
                    float pitch = (float) (-Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * Mth.RAD_TO_DEG);
                    sp.teleportTo(sp.serverLevel(), at.x, at.y, at.z, yaw, pitch);
                    sp.setYHeadRot(yaw);
                });
            }
            case "after" -> {
                pendingKind = arcanum.core.Fx.Kind.valueOf(a[1]);
                pendingShot = a[2];
                pendingMs = Long.parseLong(a[3]);
            }
            case "series" -> {
                int n = Integer.parseInt(a[2]), step = Integer.parseInt(a[3]);
                for (int i = 0; i < n; i++) DebugShots.shotAfter(n == 1 ? a[1] : a[1] + i, (long) i * step);
            }
            case "done" -> {
                mc.options.keyUse.setDown(false);
                FxParticles.Bolt.hold = 1;
                FxParticles.Crescent.hold = 1;
                FxParticles.Meteor.hold = 1;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = false;
                DebugShots.finish("spells");
            }
            default -> ArcanumMod.LOG.warn("Arcanum debug: unknown spells step {}", String.join(" ", a));
        }
    }

    private static void setup(ServerPlayer sp) {
        if (sp == null) return;
        var level = sp.serverLevel();
        level.setDayTime(13200);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        base = BlockPos.containing(sp.getX() + 128, 240, sp.getZ() - 96);
        for (int dx = -9; dx <= 9; dx++) for (int dz = -6; dz <= 14; dz++) {
            level.setBlockAndUpdate(base.offset(dx, 0, dz), Math.floorMod(dx + dz, 3) == 0
                    ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.DEEPSLATE_TILES.defaultBlockState());
            for (int dy = 1; dy <= 7; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
        }
        for (int dx = 4; dx <= 6; dx++) for (int dy = 1; dy <= 3; dy++) level.setBlockAndUpdate(base.offset(dx, dy, 4), Blocks.STONE.defaultBlockState());
        // п. 4.80: грядка для Цветения, руды под полом для Чутья недр, яма слева для Эфирного моста
        for (int dx = -3; dx <= -1; dx++) for (int dz = 4; dz <= 6; dz++) {
            level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(base.offset(dx, 1, dz), Blocks.WHEAT.defaultBlockState());
        }
        net.minecraft.world.level.block.Block[] ores = {Blocks.DIAMOND_ORE, Blocks.GOLD_ORE, Blocks.IRON_ORE, Blocks.REDSTONE_ORE, Blocks.LAPIS_ORE,
                Blocks.EMERALD_ORE, Blocks.COPPER_ORE, Blocks.COAL_ORE};
        for (int i = 0; i < 16; i++) {
            BlockPos at = base.offset(-6 + (i * 5) % 13, -1 - i % 3, 1 + (i * 7) % 9);
            level.setBlockAndUpdate(at, ores[i % ores.length].defaultBlockState());
        }
        for (int dx = 3; dx <= 8; dx++) for (int dz = -4; dz <= -2; dz++) for (int dy = -3; dy <= 0; dy++)
            level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
        for (var pig : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Pig.class, new net.minecraft.world.phys.AABB(base).inflate(20))) pig.discard();
        var pig = EntityType.PIG.create(level);
        if (pig != null) {
            pig.moveTo(base.getX() - 4.5, base.getY() + 1, base.getZ() + 8.5, 180f, 0f);
            pig.setNoAi(true);
            pig.setInvulnerable(true);
            level.addFreshEntity(pig);
        }
        for (Zombie z : level.getEntitiesOfClass(Zombie.class, new net.minecraft.world.phys.AABB(base).inflate(20))) z.discard();
        for (int i = -1; i <= 1; i++) {
            Zombie z = EntityType.ZOMBIE.create(level);
            if (z == null) continue;
            z.moveTo(base.getX() + 0.5 + i * 2.5, base.getY() + 1, base.getZ() + 8.5, 180f, 0f);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.setInvulnerable(true);
            level.addFreshEntity(z);
        }
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
        StaffData d = StaffItem.data(staff).withSlots(StaffData.MAX_SLOTS);
        for (StaffParts.Sigil s : SIGILS) d = d.withSigil(s);
        StaffItem.setData(staff, d.withActive(0).withEther(d.capacity()));
        sp.getInventory().clearContent();
        sp.setItemInHand(InteractionHand.MAIN_HAND, staff);
        sp.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COBBLESTONE, 64));
        sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 0f, 12f);
    }

    private static void cast(ServerPlayer sp, StaffParts.Sigil sigil, Vec3 look) {
        if (sp == null) return;
        ItemStack staff = prepare(sp, sigil, look);
        // п. 4.80: взмах (как от ПКМ) — жест посоха виден в кадре
        if (sigil.mode != StaffParts.Mode.CHANNEL) sp.swing(InteractionHand.MAIN_HAND, true);
        boolean ok = Casting.cast(sp, staff);
        ArcanumMod.LOG.info("Arcanum debug: spells cast {} → {}", sigil.id, ok);
    }

    /** Печать — активной, эфир полон; игрок — в середине площадки (кроме Шага ветра), взгляд — на точку. */
    private static ItemStack prepare(ServerPlayer sp, StaffParts.Sigil sigil, Vec3 look) {
        if (sp == null) return ItemStack.EMPTY;
        ItemStack staff = sp.getMainHandItem();
        StaffData d = StaffItem.data(staff);
        if (!d.hasSigil(sigil)) d = d.withoutAt(d.sigils().size() - 1).withSigil(sigil);
        int idx = 0;
        for (int i = 0; i < d.sigils().size(); i++) if (d.sigilAt(i) == sigil) idx = i;
        StaffItem.setData(staff, d.withActive(idx).withEther(d.capacity()));
        if (sigil == StaffParts.Sigil.MEND) sp.setHealth(8f); // Исцелению нужен раненый
        if (sigil == StaffParts.Sigil.DRAIN) { // свинью могли утянуть Воронка и сбросить удары — новая под прицелом
            var pig = EntityType.PIG.create(sp.serverLevel());
            if (pig != null) {
                pig.moveTo(look.x, base.getY() + 1, look.z, 180f, 0f);
                pig.setNoAi(true);
                pig.setInvulnerable(true);
                sp.serverLevel().addFreshEntity(pig);
            }
        }
        if (sigil != StaffParts.Sigil.WIND_STEP) {
            // каждый раз — из середины площадки, лицом к цели
            Vec3 at = Vec3.atBottomCenterOf(base.above()).add(from == null ? 0 : from[0], 0, from == null ? 0 : from[1]);
            sp.teleportTo(sp.serverLevel(), at.x, at.y, at.z, sp.getYRot(), sp.getXRot());
        }
        Vec3 eye = sp.getEyePosition(), to = look.subtract(eye);
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * Mth.RAD_TO_DEG);
        sp.teleportTo(sp.serverLevel(), sp.getX(), sp.getY(), sp.getZ(), yaw, pitch);
        sp.setYHeadRot(yaw);
        return staff;
    }
}
