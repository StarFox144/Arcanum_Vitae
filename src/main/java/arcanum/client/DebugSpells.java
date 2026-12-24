package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.core.SigilArt;
import arcanum.staff.Casting;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.WispLight;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Сцена {@code -PdebugScreen=spells} (п. 4.61, 4.131): каждая печать по очереди — сбоку и из глаз. Снимки — на точном
 * такте после отклика: «A3» — третий такт после действия, C — после выстрела, E — после конца, S — после побочного;
 * на время снимка мир замирает, как от {@code /tick freeze}, поэтому окно в фоне ничего не пропускает.
 * {@code -PdebugArg=}: печати через запятую, половины {@code first} и {@code second}, слова {@code eyes} (только из
 * глаз), {@code side} (только сбоку), {@code night}; у одной печати вид задаёт {@code vortex@side} или {@code vortex@eyes}.
 */
final class DebugSpells {
    private DebugSpells() {}

    /** look, from, cam (место и куда смотрит) — от середины площадки; shots — сбоку, eyes — из глаз. */
    private record Act(String name, Sigil sigil, double[] look, double[] from, double[] cam, String shots, String eyes, String flags) {}

    private static final double[] MIDDLE = {0, 0};

    private static Act act(Sigil sigil, double[] look, double[] cam, String shots, String eyes) {
        return new Act(sigil.id, sigil, look, MIDDLE, cam, shots, eyes, "");
    }

    private static double[] p(double... v) {
        return v;
    }

    private static final Act[] ACTS = {
            act(Sigil.SPARK, p(0, 1.4, 8.5), p(-5, 2.4, 4.5, 0, 1.4, 5.5), "C2 A1 A3 A7", "C1 A2"),
            new Act("spark_floor", Sigil.SPARK, p(0, 0, 5), MIDDLE, p(-4, 3.2, 2.5, 0, 0.4, 5), "A2 A14", "A5", ""),
            new Act("rift", Sigil.RIFT, p(5, 2.5, 4), MIDDLE, p(1.6, 3, 0.4, 5, 2.3, 3.6), "S1 A3 A6 A11", "A4", ""),
            act(Sigil.GUST, p(0, 1.2, 8.5), p(-7.5, 3.2, 4, 0, 1.3, 4), "A3 A7 A12", "A4 A9"),
            act(Sigil.LANTERN, p(-2, 0.1, 4), p(-4.5, 2, 1.2, -2, 1, 4), "A2 A7", "A4"),
            new Act("exchange", Sigil.EXCHANGE, p(5, 1.5, 4), MIDDLE, p(3, 2.6, 0.5, 5, 1.5, 3.6), "A2 A6 A12", "A6", ""),
            act(Sigil.STASIS, p(-2.5, 1, 8.5), p(-5.5, 2.4, 5.5, -2.5, 1, 8.5), "A4 A18 A33", "A8"),
            new Act("ward", Sigil.WARD, p(0, 1.6, 6), MIDDLE, p(-5, 2.6, 3.8, 0, 1.2, 0), "A3 A10 S2 S6", "A10", "arrow"),
            act(Sigil.CHAIN_LIGHTNING, p(2.5, 1, 8.5), p(-6, 3.2, 3.6, 0.6, 1.2, 6.4), "A2 A4 A7", "A3"),
            new Act("raise", Sigil.RAISE, p(-3, 0, 2.5), MIDDLE, p(-6.5, 3.4, -1.5, -3, 2.2, 2.5), "A2 A5 A9", "A5", ""),
            new Act("wind_step", Sigil.WIND_STEP, p(7, 3.4, 0.5), p(-6, 0.5), p(-0.5, 3.2, -6, 0, 1.2, 0.5), "A2 A5 A10", "A4", ""),
            new Act("transfer", Sigil.TRANSFER, p(0, 1.6, 6), MIDDLE, p(0.5, 3.4, -5.5, -3.2, 1.2, 2), "A3 A7 A12", "A4", "anchor"),
            act(Sigil.FROST_LANCE, p(0, 1.4, 8.5), p(-5.5, 2.6, 3.6, 0, 1.4, 5.4), "A1 A3 A6", "A2 A5"),
            new Act("frost_wall", Sigil.FROST_LANCE, p(5, 1.6, 4), MIDDLE, p(2.6, 2.8, 0.2, 5, 1.6, 3.6), "A4 A12", "A6", ""),
            new Act("mend", Sigil.MEND, p(0, 1, 6), MIDDLE, p(-3.6, 2.6, 3.2, 0, 1, 0), "A4 A11 A22", "A8", "undead"),
            act(Sigil.STONE_SPIKES, p(0, 0, 8), p(-6, 2.8, 2, 0, 0.8, 4.5), "A4 A10 A18", "A9"),
            act(Sigil.VORTEX, p(0, 1.6, 8.5), p(-8, 4, 4, 0, 1.8, 8), "A12 A45 E1 E4 E9", "A30 E4"),
            act(Sigil.WIND_BLADES, p(0, 1.3, 8.5), p(-6, 3, 1.5, 0, 1.2, 5.5), "A2 A5 A9", "A3 A7"),
            act(Sigil.QUAKE, p(0, 0, 5), p(-7.5, 5, -4, 0, 0.4, 1), "A2 A5 A9 A22", "A4 A9"),
            act(Sigil.METEOR, p(0, 0.05, 8), p(-10, 4.5, 0, 0, 3, 8), "A6 A18 A24 E2 E6 E14 E60", "A14 E3 E10"),
            new Act("drain", Sigil.DRAIN, p(-5, 1.45, 8), MIDDLE, p(-7.5, 3, 1.5, -2, 1.2, 4), "A6 A16", "A14", "channel pig"),
            act(Sigil.GROWTH, p(-2, 0.95, 5), p(-6, 3.4, 1.6, -2, 0.6, 5), "A5 A14 A40", "A9"),
            new Act("levitate", Sigil.LEVITATE, p(0, 2.5, 8), MIDDLE, p(-4, 1.8, 2.6, 0, 1.4, 0), "A8 A22", "A16", "channel third"),
            new Act("ether_bridge", Sigil.ETHER_BRIDGE, p(9.5, 0.4, -3), p(1, -3), p(1.5, 3.4, -7.4, 5.5, 0, -3), "A2 A6 A14", "A5", ""),
            // последним: метки руд висят ещё долго
            act(Sigil.ORE_SENSE, p(0, 0, 4), p(-8, 5, -5, 0, 0.3, 1), "A2 A5 A9", "A4 A14"),
    };

    private static final int FIRST = 13;

    private static BlockPos base = BlockPos.ZERO;
    private static ArmorStand camera;
    private static List<Act> acts;
    private static List<Boolean> eyes;
    private static boolean night;
    private static int at = -1, wait, sinceCast;
    private static final int[] since = new int[4];
    private static final List<String> left = new ArrayList<>();
    private static boolean cast, frozen;

    /** Пришёл отклик печати: с этого такта считаются снимки его вида. */
    static void onSigil(int packed) {
        if (acts == null || at < 0 || at >= acts.size() || !cast || (packed & 255) != acts.get(at).sigil.ordinal()) return;
        int phase = packed >> 8 & 3;
        if (since[phase] < 0) since[phase] = 0;
    }

    static void tick(Minecraft mc, int k) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null) return;
        if (k == 0) {
            begin(mc);
            return;
        }
        if (k < 60 || acts == null) return;
        if (frozen) { // мир стоит, пока снимок не сделан
            if (DebugShots.pending()) return;
            frozen = false;
            server.execute(() -> server.tickRateManager().setFrozen(false));
            return;
        }
        if (!mc.level.tickRateManager().runsNormally()) return;
        if (wait > 0) {
            wait--;
            return;
        }
        if (!cast) {
            if (++at >= acts.size()) {
                end(mc);
                return;
            }
            prepare(mc, acts.get(at), eyes.get(at));
            return;
        }
        Act a = acts.get(at);
        sinceCast++;
        String name = null;
        for (String shot : left) {
            int phase = "CAES".indexOf(shot.charAt(0));
            if (since[phase] == Integer.parseInt(shot.substring(1))) {
                name = shot;
                break;
            }
        }
        for (int i = 0; i < 4; i++) if (since[i] >= 0) since[i]++;
        if (name != null) {
            left.remove(name);
            frozen = true;
            mc.level.tickRateManager().setFrozen(true);
            server.execute(() -> server.tickRateManager().setFrozen(true));
            DebugShots.shotAfter(a.name + (eyes.get(at) ? "_eyes_" : "_") + name, 60);
        }
        if (left.isEmpty() || sinceCast > 200) {
            if (!left.isEmpty()) ArcanumMod.LOG.warn("Arcanum debug: spells {} missed {}", a.name, left);
            cast = false;
            wait = 12;
        }
    }

    private static void begin(Minecraft mc) {
        List<String> words = new ArrayList<>(Arrays.asList(System.getProperty("arcanum.debugArg", "").split("[,+]")));
        words.removeIf(String::isBlank);
        night = words.remove("night");
        boolean onlyEyes = words.remove("eyes"), onlySide = words.remove("side"), first = words.remove("first"), second = words.remove("second");
        acts = new ArrayList<>();
        eyes = new ArrayList<>();
        for (int i = 0; i < ACTS.length; i++) {
            Act a = ACTS[i];
            if (first && i >= FIRST || second && i < FIRST) continue;
            for (boolean e : new boolean[]{false, true}) {
                if (e ? onlySide : onlyEyes) continue;
                String view = e ? "@eyes" : "@side";
                if (!words.isEmpty() && !words.contains(a.name) && !words.contains(a.sigil.id) && !words.contains(a.name + view)) continue;
                acts.add(a);
                eyes.add(e);
            }
        }
        mc.options.pauseOnLostFocus = false; // окно в фоне — без меню паузы посреди сцены
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.execute(() -> setup(server.getPlayerList().getPlayer(uuid)));
        ArcanumMod.LOG.info("Arcanum debug: spells {} views", acts.size());
    }

    private static Vec3 spot(double x, double y, double z) {
        return Vec3.atBottomCenterOf(base).add(x, y, z);
    }

    private static void prepare(Minecraft mc, Act a, boolean own) {
        Arrays.fill(since, -1);
        left.clear();
        left.addAll(List.of((own ? a.eyes : a.shots).split(" ")));
        sinceCast = 0;
        mc.options.keyUse.setDown(false);
        mc.particleEngine.setLevel(mc.level); // следы прошлой печати не мешают
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        if (own) {
            mc.setCameraEntity(mc.player);
            mc.options.hideGui = false;
        } else if (a.flags.contains("third")) { // игрок движется, только когда смотрят его глазами или из-за его спины
            mc.setCameraEntity(mc.player);
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.options.hideGui = true;
        } else {
            if (camera == null || camera.level() != mc.level) camera = new ArmorStand(EntityType.ARMOR_STAND, mc.level);
            Vec3 from = spot(a.cam[0], a.cam[1], a.cam[2]);
            float[] turn = turn(from, spot(a.cam[3], a.cam[4], a.cam[5]));
            camera.moveTo(from.x, from.y - camera.getEyeHeight(), from.z, turn[0], turn[1]);
            camera.setYHeadRot(turn[0]);
            camera.yHeadRotO = camera.yRotO = turn[0];
            camera.xRotO = turn[1];
            mc.setCameraEntity(camera);
            mc.options.hideGui = true;
        }
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.execute(() -> stage(server.getPlayerList().getPlayer(uuid), a));
        // клиент должен увидеть новое место игрока и целей; потом — удар
        wait = 30;
        cast = true;
        // печать удержания — настоящей кнопкой: иначе игра сразу отпускает посох
        if (a.flags.contains("channel")) StrikeFx.later(24, () -> mc.options.keyUse.setDown(true));
        else StrikeFx.later(24, () -> server.execute(() -> strike(server.getPlayerList().getPlayer(uuid), a)));
        if (a.flags.contains("arrow")) StrikeFx.later(24 + 14, () -> server.execute(() -> arrow(server.getPlayerList().getPlayer(uuid))));
        wait = 0;
    }

    private static float[] turn(Vec3 eye, Vec3 to) {
        Vec3 d = to.subtract(eye);
        return new float[]{(float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f, (float) (-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG)};
    }

    private static void end(Minecraft mc) {
        acts = null;
        mc.options.keyUse.setDown(false);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(mc.player);
        mc.options.hideGui = false;
        DebugShots.finish("spells");
    }

    // ---------- на сервере ----------

    private static void setup(ServerPlayer sp) {
        if (sp == null) return;
        ServerLevel level = sp.serverLevel();
        level.setDayTime(night ? 15000 : 5000);
        level.setWeatherParameters(24000, 0, false, false);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        base = BlockPos.containing(sp.getX() + 128, 240, sp.getZ() - 96);
        // лужайка с каменной дорожкой: видно рисунки и на траве, и на камне
        for (int dx = -13; dx <= 13; dx++) for (int dz = -9; dz <= 18; dz++) {
            boolean path = Math.abs(dx) <= 1 && dz >= 0;
            level.setBlock(base.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 2);
            level.setBlock(base.offset(dx, 0, dz), path ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            for (int dy = 1; dy <= 8; dy++) level.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
        }
        for (int dx = -3; dx <= -1; dx++) for (int dz = 4; dz <= 6; dz++) level.setBlock(base.offset(dx, 0, dz), Blocks.FARMLAND.defaultBlockState(), 2);
        for (int dx = 3; dx <= 9; dx++) for (int dz = -4; dz <= -2; dz++) for (int dy = -1; dy <= 0; dy++) {
            level.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
        }
        var ores = new net.minecraft.world.level.block.Block[]{Blocks.DIAMOND_ORE, Blocks.GOLD_ORE, Blocks.IRON_ORE, Blocks.REDSTONE_ORE, Blocks.LAPIS_ORE, Blocks.EMERALD_ORE};
        for (int i = 0; i < 12; i++) level.setBlock(base.offset(-6 + (i * 5) % 13, -1, 1 + (i * 7) % 9), ores[i % ores.length].defaultBlockState(), 2);
        level.setBlock(base.offset(-7, 0, 4), Reg.TRAVEL_ANCHOR.get().defaultBlockState(), 2);
        sp.setData(Reg.ANCHOR.get(), GlobalPos.of(level.dimension(), base.offset(-7, 0, 4)));
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
        StaffItem.setData(staff, StaffItem.data(staff).withSlots(StaffData.MAX_SLOTS));
        sp.getInventory().clearContent();
        sp.setItemInHand(InteractionHand.MAIN_HAND, staff);
        sp.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.POLISHED_ANDESITE, 64));
        sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 0f, 12f);
    }

    private static <T extends Mob> void stand(ServerLevel level, EntityType<T> type, double x, double z) {
        T e = type.create(level);
        if (e == null) return;
        Vec3 v = spot(x, 1, z);
        e.moveTo(v.x, v.y, v.z, 180f, 0f);
        e.setYHeadRot(180f);
        e.setYBodyRot(180f);
        e.setNoAi(true);
        e.setPersistenceRequired();
        e.setInvulnerable(true);
        e.setSilent(true);
        level.addFreshEntity(e);
    }

    /** Площадка как новая, цели на местах, игрок с нужной печатью смотрит куда надо. */
    private static void stage(ServerPlayer sp, Act a) {
        if (sp == null) return;
        ServerLevel level = sp.serverLevel();
        sp.stopUsingItem();
        sp.removeAllEffects();
        for (var e : level.getEntities(sp, new AABB(base).inflate(24))) {
            if (e instanceof Mob || e instanceof WispLight || e instanceof Arrow || e instanceof net.minecraft.world.entity.item.ItemEntity) e.discard();
        }
        for (int dx = 4; dx <= 6; dx++) for (int dy = 1; dy <= 3; dy++) level.setBlockAndUpdate(base.offset(dx, dy, 4), Blocks.STONE.defaultBlockState());
        for (int dx = -5; dx <= -2; dx++) for (int dz = 1; dz <= 4; dz++) for (int dy = 1; dy <= 7; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
        boolean field = a.sigil == Sigil.GROWTH;
        for (int dx = -5; dx <= 1; dx++) for (int dz = 2; dz <= 8; dz++) {
            boolean crop = field && dx >= -3 && dx <= -1 && dz >= 4 && dz <= 6;
            level.setBlockAndUpdate(base.offset(dx, 1, dz), crop ? Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 1) : Blocks.AIR.defaultBlockState());
        }
        if (!field && a.sigil != Sigil.ORE_SENSE && !a.flags.contains("pig")) for (int i = -1; i <= 1; i++) stand(level, EntityType.HUSK, i * 2.5, 8.5);
        if (a.flags.contains("undead")) stand(level, EntityType.HUSK, 2.4, 1.2);
        if (a.flags.contains("pig")) stand(level, EntityType.PIG, a.look[0], a.look[2]);
        ItemStack staff = sp.getMainHandItem();
        StaffData d = StaffItem.data(staff);
        if (!d.hasSigil(a.sigil)) {
            if (d.sigils().size() >= StaffData.MAX_SLOTS) d = d.withoutAt(d.sigils().size() - 1);
            d = d.withSigil(a.sigil);
        }
        int idx = 0;
        for (int i = 0; i < d.sigils().size(); i++) if (d.sigilAt(i) == a.sigil) idx = i;
        StaffItem.setData(staff, d.withActive(idx).withEther(d.capacity()));
        Vec3 feet = spot(a.from[0], 1, a.from[1]);
        float[] turn = turn(feet.add(0, sp.getEyeHeight(), 0), spot(a.look[0], a.look[1], a.look[2]));
        sp.teleportTo(level, feet.x, feet.y, feet.z, turn[0], turn[1]);
        sp.setYHeadRot(turn[0]);
    }

    private static void strike(ServerPlayer sp, Act a) {
        if (sp == null) return;
        if (a.sigil == Sigil.MEND) sp.setHealth(8f); // Исцелению нужен раненый
        if (a.sigil.mode != StaffParts.Mode.CHANNEL) sp.swing(InteractionHand.MAIN_HAND, true);
        boolean ok = Casting.cast(sp, sp.getMainHandItem());
        ArcanumMod.LOG.info("Arcanum debug: spells cast {} → {}", a.name, ok);
    }

    /** Стрела в Оберег — чужая: гаснет о купол. */
    private static void arrow(ServerPlayer sp) {
        if (sp == null) return;
        ServerLevel level = sp.serverLevel();
        LivingEntity zombie = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, new AABB(base).inflate(20)).stream().findFirst().orElse(null);
        Arrow e = new Arrow(EntityType.ARROW, level);
        e.setOwner(zombie);
        Vec3 from = sp.position().add(-1.2, 1.6, 6);
        e.setPos(from);
        e.setDeltaMovement(sp.position().add(0, 1.2, 0).subtract(from).normalize().scale(1.6));
        level.addFreshEntity(e);
    }
}
