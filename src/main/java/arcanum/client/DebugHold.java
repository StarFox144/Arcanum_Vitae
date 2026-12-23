package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Сцена {@code -PdebugScreen=hold} (п. 4.56): как держат посох, оружие и инструменты. От третьего лица снимается
 * клиентский «манекен» ({@link RemotePlayer}) — камера стоит в центре площадки, манекен в 2,6 блока от неё: стоит боком
 * или вполоборота либо идёт по кругу (тогда всегда виден сбоку). Затем — от первого лица: покой, ходьба, взмах.
 * Игра на ходьбе и взмахах замедляется до 5 тиков в секунду, чтобы снимки попадали в разные фазы шага.
 */
final class DebugHold {
    private DebugHold() {}

    private static final double SPEED = 0.2;
    /** Расстояние камеры до манекена (крупный план — ближе). */
    private static double R = 2.6;
    private static Vec3 center = Vec3.ZERO;
    private static RemotePlayer dummy;
    /** Режим манекена: 0 — стоит боком, 1 — вполоборота к камере, 2 — идёт по кругу, 3 — лицом к камере, 4 — спиной. */
    private static int mode;
    private static double angle;
    /** Подъём манекена над площадкой (вид снизу). */
    private static double lift;
    /** Куда смотрит камера: 0.75 — на грудь манекена, 1.42 — на ступни. */
    private static double aim = 0.75;
    private static boolean walkSelf;

    private static ItemStack gestureStaff(StaffParts.Sigil sigil) {
        ItemStack s = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.ETHER_STEEL, "arcanum:ordo", 100f);
        StaffItem.setData(s, StaffItem.data(s).withSigil(sigil));
        return s;
    }

    private static ItemStack staff() {
        return StaffItem.assemble(StaffParts.Shaft.SILVERWOOD, StaffParts.Cap.STARSILVER, "arcanum:ignis", 60f);
    }

    /** Шаги: тик от начала сцены → действие. */
    private static final Object[][] PLAN = {
            {0, "setup"},
            // от третьего лица, сбоку: наш предмет и ванильный того же рода — размер и хват должны совпадать
            {40, "dummy vanilla_sword"}, {41, "mode 0"}, {55, "series tp_vanilla_sword 1 0"},
            {57, "dummy sword"}, {72, "series tp_sword 1 0"}, {74, "mode 1"}, {88, "series tp_sword_34 1 0"},
            {90, "dummy vanilla_sword"}, {104, "series tp_vanilla_sword_34 1 0"}, {106, "mode 0"},
            {108, "dummy vanilla_pickaxe"}, {122, "series tp_vanilla_pick 1 0"}, {124, "dummy pickaxe"}, {138, "series tp_pick 1 0"},
            {140, "dummy vanilla_axe"}, {154, "series tp_vanilla_axe 1 0"}, {156, "dummy axe"}, {170, "series tp_axe 1 0"},
            {172, "dummy shovel"}, {186, "series tp_shovel 1 0"}, {188, "dummy staff"}, {202, "series tp_staff 1 0"},
            // топор спереди (п. 4.63): лезвие должно смотреть наружу и вперёд, как у ванильного, а не на игрока
            {204, "dummy vanilla_axe"}, {205, "mode 3"}, {225, "series tp_vanilla_axe_front 1 0"},
            {235, "dummy axe"}, {255, "series tp_axe_front 1 0"}, {262, "mode 0"},
            // от первого лица
            {265, "remove"}, {267, "self vanilla_sword"}, {300, "series fp_vanilla_sword 1 0"},
            {302, "self sword"}, {335, "series fp_sword 1 0"}, {337, "swing"}, {337, "series fp_sword_swing 4 60"},
            {350, "self vanilla_pickaxe"}, {383, "series fp_vanilla_pick 1 0"}, {385, "self pickaxe"}, {418, "series fp_pick 1 0"},
            {420, "self vanilla_axe"}, {453, "series fp_vanilla_axe 1 0"}, {455, "self axe"}, {488, "series fp_axe 1 0"},
            {490, "self shovel"}, {523, "series fp_shovel 1 0"}, {525, "self void_sword"}, {558, "series fp_void_sword 1 0"},
            {560, "self staff"}, {593, "series fp_staff 1 0"},
            {600, "done"},
    };

    /**
     * Сцена {@code -PdebugScreen=armor} (п. 4.59): манекен в полном комплекте — спереди, вполоборота, сбоку, со спины,
     * крупно (кадры анимации через полсекунды), на ходу; сначала Эфирная сталь, затем Пустота.
     */
    private static final Object[][] ARMOR = {
            {0, "setup"},
            {40, "dummy none"}, {41, "wear ether_steel"}, {42, "mode 3"}, {56, "series ar_ether_front 1 0"},
            {58, "mode 1"}, {72, "series ar_ether_34 1 0"}, {74, "mode 0"}, {88, "series ar_ether_side 1 0"},
            {90, "mode 4"}, {104, "series ar_ether_back 1 0"}, {106, "radius 1.7"}, {107, "mode 1"},
            {121, "series ar_ether_close 3 500"}, {140, "radius 2.6"}, {141, "mode 2"}, {156, "series ar_ether_walk 4 150"},
            {175, "mode 0"}, {176, "wear void"}, {177, "mode 3"}, {191, "series ar_void_front 1 0"},
            {193, "mode 1"}, {207, "series ar_void_34 1 0"}, {209, "mode 0"}, {223, "series ar_void_side 1 0"},
            {225, "mode 4"}, {239, "series ar_void_back 1 0"}, {241, "radius 1.7"}, {242, "mode 1"},
            {256, "series ar_void_close 3 500"}, {275, "radius 2.6"}, {276, "mode 2"}, {291, "series ar_void_walk 4 150"},
            // аксессуары на персонаже (п. 4.63): без брони — Монокль и амулет; в кирасе мода амулета не видно
            {310, "mode 0"}, {311, "unwear"}, {312, "acc"}, {313, "mode 3"}, {327, "series acc_front 1 0"},
            {329, "radius 1.7"}, {330, "mode 1"}, {344, "series acc_close 1 0"}, {346, "mode 0"}, {360, "series acc_side 1 0"},
            {362, "radius 2.6"}, {363, "wear_vanilla"}, {364, "mode 3"}, {378, "series acc_iron 1 0"},
            // второй набор (п. 4.67): Корона, амулет запаса, кольца на обеих руках — спереди, вполоборота, крупно
            {379, "unwear"}, {380, "acc2"}, {381, "mode 3"}, {395, "series acc2_front 1 0"}, {397, "mode 1"},
            {411, "series acc2_34 1 0"}, {413, "radius 1.3"}, {414, "mode 3"}, {428, "series acc2_close 1 0"},
            {430, "mode 0"}, {444, "series acc2_side 1 0"}, {446, "radius 2.6"},
            // снизу (п. 4.65): манекен над камерой — видны подошвы и низ наплечников
            {450, "radius 2.0"}, {451, "lift 2.6"}, {452, "wear ether_steel"}, {453, "mode 1"}, {468, "series ar_ether_below 1 0"},
            {470, "wear void"}, {485, "series ar_void_below 1 0"}, {488, "lift 0"},
            // сапоги крупно (п. 4.71): манекен приподнят, камера смотрит на ступни — вполоборота и сбоку
            {489, "radius 1.4"}, {490, "lift 0.9"}, {491, "aim 1.42"}, {492, "wear ether_steel"}, {493, "mode 1"},
            {508, "series ar_ether_feet 1 0"}, {510, "mode 0"}, {525, "series ar_ether_feet_side 1 0"},
            {527, "wear void"}, {528, "mode 1"}, {543, "series ar_void_feet 1 0"}, {545, "mode 0"}, {560, "series ar_void_feet_side 1 0"},
            {562, "aim 0.75"}, {563, "lift 0"}, {564, "radius 2.6"},
            {566, "done"},
    };

    static void tick(Minecraft mc, int k) {
        tick(mc, k, PLAN);
    }

    /**
     * Сцена {@code -PdebugScreen=staffhold} (п. 4.78): манекен держит каждый из пяти посохов — спереди, вполоборота,
     * сбоку; крупно и выпад. Навершие не должно заслонять лицо.
     */
    private static final Object[][] STAFF = {
            {0, "setup"},
            {40, "dummy staff_gold"}, {41, "mode 3"}, {55, "series sh_gold_front 1 0"}, {57, "mode 1"}, {71, "series sh_gold_34 1 0"},
            {73, "mode 0"}, {87, "series sh_gold_side 1 0"}, {89, "mode 3"},
            {90, "dummy staff_copper"}, {104, "series sh_copper_front 1 0"},
            {106, "dummy staff_star"}, {120, "series sh_star_front 1 0"},
            {122, "dummy staff_ether"}, {136, "series sh_ether_front 1 0"},
            {138, "dummy staff_silent"}, {152, "series sh_silent_front 1 0"},
            // Посох Ткача (п. 4.79): спереди, сбоку, крупно; с золотым навершием — рама станка золотая
            {154, "dummy staff_weaver"}, {168, "series sh_weaver_front 1 0"}, {170, "mode 0"}, {184, "series sh_weaver_side 1 0"},
            {186, "radius 1.7"}, {187, "mode 1"}, {202, "series sh_weaver_close 1 0"},
            {204, "dummy staff_weaver_gold"}, {218, "series sh_weaver_gold_close 1 0"},
            {220, "dummy staff_silent"}, {234, "series sh_silent_close 1 0"},
            {236, "dummy staff_ether"}, {250, "series sh_ether_close 1 0"},
            {252, "swing"}, {253, "series sh_ether_cast 3 120"},
            {270, "done"},
    };

    static void tickStaff(Minecraft mc, int k) {
        tick(mc, k, STAFF);
    }

    /**
     * Сцена {@code -PdebugScreen=gestures} (п. 4.80): жесты удара посохом — манекен сбоку (удар о землю, подъём, взмах,
     * выпад), затем то же от первого лица. Игра замедлена до 2 тиков в секунду: жест длится 4–8 секунд — успевает
     * попасть в несколько кадров (окно в фоне рисует кадр в ~1.5 с).
     */
    private static final Object[][] GESTURES = {
            {0, "setup"}, {30, "dummy staff_slam"}, {31, "mode 0"}, {32, "radius 2.2"}, {40, "rate 2"},
            {44, "swing"}, {44, "series g_slam 6 900"},
            {64, "dummy staff_raise"}, {66, "swing"}, {66, "series g_raise 6 900"},
            {88, "dummy staff_sweep"}, {90, "swing"}, {90, "series g_sweep 5 800"},
            {106, "dummy staff_thrust"}, {108, "swing"}, {108, "series g_thrust 4 800"},
            {124, "remove"}, {125, "self staff_slam"}, {130, "swing"}, {130, "series fp_slam 6 900"},
            {150, "self staff_raise"}, {154, "swing"}, {154, "series fp_raise 6 900"},
            {176, "self staff_sweep"}, {180, "swing"}, {180, "series fp_sweep 5 800"},
            {196, "fast"}, {200, "done"},
    };

    static void tickGestures(Minecraft mc, int k) {
        tick(mc, k, GESTURES);
    }

    static void tickArmor(Minecraft mc, int k) {
        tick(mc, k, ARMOR);
    }

    /**
     * Сцена {@code -PdebugScreen=starsilver} (п. 4.109): латы Звёздного серебра со всех сторон, крупно и на ходу; в руке
     * манекена — меч, кирка, топор и лопата рядом с ванильными; от первого лица — каждый инструмент и взмах меча; ночью.
     */
    private static final Object[][] STAR = {
            {0, "setup"},
            {40, "dummy none"}, {41, "wear starsilver"}, {42, "mode 3"}, {56, "series st_front 1 0"},
            {58, "mode 1"}, {72, "series st_34 1 0"}, {74, "mode 0"}, {88, "series st_side 1 0"},
            {90, "mode 4"}, {104, "series st_back 1 0"}, {106, "radius 1.5"}, {107, "mode 1"},
            {121, "series st_close 3 500"}, {140, "mode 3"}, {154, "series st_close_front 1 0"}, {156, "radius 2.6"},
            {157, "mode 2"}, {172, "series st_walk 4 150"},
            {191, "mode 0"}, {192, "dummy star_sword"}, {206, "series st_tp_sword 1 0"}, {208, "dummy vanilla_sword"},
            {222, "series st_tp_vanilla_sword 1 0"}, {224, "dummy star_pickaxe"}, {238, "series st_tp_pick 1 0"},
            {240, "dummy star_axe"}, {254, "series st_tp_axe 1 0"}, {256, "dummy star_shovel"}, {270, "series st_tp_shovel 1 0"},
            {272, "mode 1"}, {273, "dummy star_sword"}, {287, "series st_tp_sword_34 1 0"},
            {289, "night"}, {290, "mode 3"}, {305, "series st_night_front 1 0"}, {307, "mode 1"}, {321, "series st_night_34 1 0"},
            {323, "day"}, {325, "mode 0"},
            {327, "remove"}, {329, "self star_sword"}, {362, "series st_fp_sword 1 0"}, {364, "swing"},
            {364, "series st_fp_sword_swing 4 60"}, {377, "self star_pickaxe"}, {410, "series st_fp_pick 1 0"},
            {412, "self star_axe"}, {445, "series st_fp_axe 1 0"}, {447, "self star_shovel"}, {480, "series st_fp_shovel 1 0"},
            {490, "done"},
    };

    static void tickStar(Minecraft mc, int k) {
        tick(mc, k, STAR);
    }

    /**
     * Сцена {@code -PdebugScreen=armor110} (п. 4.110): Мантия арканиста и Пепельные латы со всех сторон, крупно и на ходу;
     * трофеи — Венец Инеевого оленя с Накидкой Медовика и Капюшон Лунной рыси.
     */
    private static final Object[][] ARMOR110 = plan110();

    private static Object[][] plan110() {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        out.add(new Object[]{0, "setup"});
        out.add(new Object[]{40, "dummy none"});
        String[][] looks = {{"arc", "wear arcanist"}, {"ash", "wear ash"}, {"fb", "wear_item frost_antler_helm;wear_item bruin_mantle"},
                {"lynx", "wear_item lynx_hood"}};
        int t = 41;
        for (String[] look : looks) {
            out.add(new Object[]{t, "unwear"});
            for (String cmd : look[1].split(";")) out.add(new Object[]{t + 1, cmd});
            String n = "a110_" + look[0];
            Object[][] steps = {{"mode 3", "_front"}, {"mode 1", "_34"}, {"mode 0", "_side"}, {"mode 4", "_back"}};
            int s = t + 2;
            for (Object[] st : steps) {
                out.add(new Object[]{s, st[0]});
                out.add(new Object[]{s + 14, "series " + n + st[1] + " 1 0"});
                s += 16;
            }
            out.add(new Object[]{s, "radius 1.5"});
            out.add(new Object[]{s + 1, "mode 1"});
            out.add(new Object[]{s + 15, "series " + n + "_close 1 0"});
            out.add(new Object[]{s + 17, "radius 2.6"});
            out.add(new Object[]{s + 18, "mode 2"});
            out.add(new Object[]{s + 33, "series " + n + "_walk 3 150"});
            out.add(new Object[]{s + 40, "mode 3"});
            t = s + 42;
        }
        out.add(new Object[]{t + 4, "done"});
        return out.toArray(new Object[0][]);
    }

    /**
     * Сцена {@code -PdebugScreen=skinfit -PdebugSkin=wide:<png>} (п. 4.122): скин с глазами, очками и перчатками на
     * внешнем слое — без брони, в каждом комплекте, в трофейных уборах, отдельно в сапогах и в поножах.
     */
    private static final Object[][] SKIN_FIT = plan122();

    private static Object[][] plan122() {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        out.add(new Object[]{0, "setup"});
        out.add(new Object[]{5, "day"});
        out.add(new Object[]{40, "dummy none"});
        String[][] looks = {{"bare", ""}, {"ether", "wear ether_steel"}, {"void", "wear void"}, {"star", "wear starsilver"},
                {"arc", "wear arcanist"}, {"ash", "wear ash"}, {"frost", "wear_item frost_antler_helm;wear_item bruin_mantle"},
                {"lynx", "wear_item lynx_hood"}, {"boots", "wear_item ether_steel_boots"}, {"legs", "wear_item void_leggings"}};
        int t = 41;
        for (String[] look : looks) {
            out.add(new Object[]{t, "unwear"});
            for (String cmd : look[1].split(";")) if (!cmd.isEmpty()) out.add(new Object[]{t + 1, cmd});
            out.add(new Object[]{t + 2, "radius 1.9"});
            out.add(new Object[]{t + 3, "mode 3"});
            out.add(new Object[]{t + 16, "series sf_" + look[0] + "_front 1 0"});
            out.add(new Object[]{t + 18, "mode 1"});
            out.add(new Object[]{t + 31, "series sf_" + look[0] + "_34 1 0"});
            t += 34;
        }
        out.add(new Object[]{t, "radius 2.6"});
        out.add(new Object[]{t + 2, "done"});
        return out.toArray(new Object[0][]);
    }

    static void tickSkinFit(Minecraft mc, int k) {
        tick(mc, k, SKIN_FIT);
    }

    static void tickArmor110(Minecraft mc, int k) {
        tick(mc, k, ARMOR110);
    }

    /**
     * Сцена {@code -PdebugScreen=weapons_tp} (п. 4.111): манекен держит кинжал, копьё, косу, молот, лук и янтарные
     * инструменты — сбоку и вполоборота; рядом ванильные железный меч, трезубец и лук для сравнения размера и хвата.
     * С {@code -PdebugArg=имя,имя} (п. 4.122) — вблизи предметы мода с этими id.
     */
    private static final Object[][] WEAPONS = plan111();

    private static Object[][] plan111() {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        out.add(new Object[]{0, "setup"});
        String pick = System.getProperty("arcanum.debugArg", "");
        if (!pick.isEmpty()) {
            int t = 40;
            out.add(new Object[]{t, "radius 1.9"});
            for (String it : pick.split(",")) {
                out.add(new Object[]{t + 1, "dummy " + it});
                out.add(new Object[]{t + 2, "mode 0"});
                out.add(new Object[]{t + 28, "series w_" + it + "_side 1 0"});
                out.add(new Object[]{t + 32, "mode 1"});
                out.add(new Object[]{t + 56, "series w_" + it + "_34 1 0"});
                t += 60;
            }
            out.add(new Object[]{t + 4, "done"});
            return out.toArray(new Object[0][]);
        }
        String[] items = {"vanilla_sword", "dagger111", "vanilla_trident", "spear111", "scythe111", "hammer111", "vanilla_bow",
                "bow111", "amber_pickaxe", "amber_axe", "amber_shovel"};
        int t = 40;
        for (String it : items) {
            out.add(new Object[]{t, "dummy " + it});
            out.add(new Object[]{t + 1, "mode 0"});
            out.add(new Object[]{t + 15, "series w_" + it + "_side 1 0"});
            out.add(new Object[]{t + 17, "mode 1"});
            out.add(new Object[]{t + 31, "series w_" + it + "_34 1 0"});
            t += 34;
        }
        out.add(new Object[]{t, "radius 1.6"});
        for (String it : new String[]{"hammer111", "bow111", "dagger111"}) {
            out.add(new Object[]{t + 1, "dummy " + it});
            out.add(new Object[]{t + 2, "mode 1"});
            out.add(new Object[]{t + 16, "series w_" + it + "_close 1 0"});
            t += 18;
        }
        out.add(new Object[]{t + 1, "radius 2.6"});
        out.add(new Object[]{t + 4, "done"});
        return out.toArray(new Object[0][]);
    }

    static void tickWeapons(Minecraft mc, int k) {
        tick(mc, k, WEAPONS);
    }

    private static void tick(Minecraft mc, int k, Object[][] plan) {
        if (dummy != null) moveDummy();
        if (walkSelf && mc.player != null) mc.options.keyUp.setDown(true);
        for (Object[] step : plan) if ((int) step[0] == k) run(mc, (String) step[1]);
    }

    private static ItemStack item(String name) {
        return switch (name) {
            case "staff" -> staff();
            case "staff_copper" -> StaffItem.assemble(StaffParts.Shaft.OAK, StaffParts.Cap.COPPER, "arcanum:ignis", 60f);
            case "staff_gold" -> StaffItem.assemble(StaffParts.Shaft.SILVERWOOD, StaffParts.Cap.GOLD, "arcanum:lux", 60f);
            case "staff_star" -> StaffItem.assemble(StaffParts.Shaft.STARSILVER, StaffParts.Cap.STARSILVER, "arcanum:aqua", 60f);
            case "staff_ether" -> StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.ETHER_STEEL, "arcanum:ordo", 60f);
            case "staff_silent" -> StaffItem.assemble(StaffParts.Shaft.VOID, StaffParts.Cap.SILENT, "arcanum:alienum", 60f);
            case "staff_weaver" -> StaffItem.assemble(StaffParts.Shaft.WEAVER, StaffParts.Cap.SILENT, StaffParts.BALANCED, 1000f);
            case "staff_weaver_gold" -> StaffItem.assemble(StaffParts.Shaft.WEAVER, StaffParts.Cap.GOLD, "arcanum:lux", 1000f);
            // п. 4.80: посох с активной печатью под каждый жест — выпад, взмах, удар о землю, подъём
            case "staff_thrust" -> gestureStaff(StaffParts.Sigil.SPARK);
            case "staff_sweep" -> gestureStaff(StaffParts.Sigil.WIND_BLADES);
            case "staff_slam" -> gestureStaff(StaffParts.Sigil.QUAKE);
            case "staff_raise" -> gestureStaff(StaffParts.Sigil.METEOR);
            case "sword" -> new ItemStack(Reg.ETHER_STEEL_SWORD.get());
            case "pickaxe" -> new ItemStack(Reg.ETHER_STEEL_PICKAXE.get());
            case "axe" -> new ItemStack(Reg.ETHER_STEEL_AXE.get());
            case "shovel" -> new ItemStack(Reg.ETHER_STEEL_SHOVEL.get());
            case "void_sword" -> new ItemStack(Reg.VOID_SWORD.get());
            case "star_sword" -> new ItemStack(Reg.STARSILVER_SWORD.get());
            case "star_pickaxe" -> new ItemStack(Reg.STARSILVER_PICKAXE.get());
            case "star_axe" -> new ItemStack(Reg.STARSILVER_AXE.get());
            case "star_shovel" -> new ItemStack(Reg.STARSILVER_SHOVEL.get());
            case "vanilla_sword" -> new ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
            case "vanilla_pickaxe" -> new ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
            case "vanilla_axe" -> new ItemStack(net.minecraft.world.item.Items.IRON_AXE);
            case "vanilla_trident" -> new ItemStack(net.minecraft.world.item.Items.TRIDENT);
            case "vanilla_bow" -> new ItemStack(net.minecraft.world.item.Items.BOW);
            case "dagger111" -> new ItemStack(Reg.LUMINITE_DAGGER.get());
            case "spear111" -> new ItemStack(Reg.STORM_QUARTZ_SPEAR.get());
            case "scythe111" -> new ItemStack(Reg.BLIGHTGLASS_SCYTHE.get());
            case "hammer111" -> new ItemStack(Reg.ASH_IRON_HAMMER.get());
            case "bow111" -> new ItemStack(Reg.PRISMATITE_BOW.get());
            case "amber_pickaxe" -> new ItemStack(Reg.AMBER_PICKAXE.get());
            case "amber_axe" -> new ItemStack(Reg.AMBER_AXE.get());
            case "amber_shovel" -> new ItemStack(Reg.AMBER_SHOVEL.get());
            default -> new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ArcanumMod.rl(name))); // нет такого — пусто
        };
    }

    private static void run(Minecraft mc, String action) {
        String[] a = action.split(" ");
        var server = mc.getSingleplayerServer();
        switch (a[0]) {
            case "setup" -> setup(mc);
            case "dummy" -> {
                if (dummy == null) {
                    dummy = new RemotePlayer(mc.level, new GameProfile(UUID.nameUUIDFromBytes("arcanum-mannequin".getBytes()), "Mannequin")) {
                        @Override
                        public net.minecraft.client.resources.PlayerSkin getSkin() {
                            var skin = debugSkin();
                            return skin != null ? skin : super.getSkin();
                        }

                        /** Внешний слой скина у манекена включён, как у живых игроков (п. 4.122). */
                        @Override
                        public boolean isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart part) {
                            return true;
                        }
                    };
                    angle = 0;
                    place(true);
                    mc.level.addEntity(dummy);
                }
                dummy.setItemInHand(InteractionHand.MAIN_HAND, item(a[1]));
            }
            case "mode" -> mode = Integer.parseInt(a[1]);
            case "radius" -> R = Double.parseDouble(a[1]);
            case "lift" -> lift = Double.parseDouble(a[1]);
            case "aim" -> aim = Double.parseDouble(a[1]);
            case "unwear" -> {
                for (var s : new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,
                        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS,
                        net.minecraft.world.entity.EquipmentSlot.FEET}) dummy.setItemSlot(s, ItemStack.EMPTY);
            }
            case "acc" -> arcanum.accessory.Accessories.of(dummy).setAll(java.util.List.of(new ItemStack(Reg.MONOCLE.get()),
                    new ItemStack(Reg.SILENT_AMULET.get()), new ItemStack(Reg.STEP_RING.get()), ItemStack.EMPTY));
            case "acc2" -> arcanum.accessory.Accessories.of(dummy).setAll(java.util.List.of(new ItemStack(Reg.CROWN_OF_SILENCE.get()),
                    new ItemStack(Reg.RESERVE_AMULET.get()), new ItemStack(Reg.STEP_RING.get()), new ItemStack(Reg.STEP_RING.get())));
            case "wear_vanilla" -> dummy.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,
                    new ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
            case "wear" -> {
                java.util.Map<net.minecraft.world.item.ArmorItem.Type, ? extends java.util.function.Supplier<? extends net.minecraft.world.item.Item>> set =
                        switch (a[1]) {
                            case "void" -> Reg.VOID_ARMOR_ITEMS;
                            case "starsilver" -> Reg.STARSILVER_ARMOR_ITEMS;
                            case "arcanist" -> Reg.ARCANIST_ARMOR_ITEMS;
                            case "ash" -> Reg.ASH_ARMOR_ITEMS;
                            default -> Reg.ETHER_STEEL_ARMOR_ITEMS;
                        };
                for (var e : set.entrySet()) dummy.setItemSlot(e.getKey().getSlot(), new ItemStack(e.getValue().get()));
            }
            case "wear_item" -> {
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(arcanum.ArcanumMod.ID, a[1]));
                if (item instanceof net.minecraft.world.item.ArmorItem armor)
                    dummy.setItemSlot(armor.getEquipmentSlot(), new ItemStack(item));
            }
            case "night", "day" -> {
                long time = a[0].equals("night") ? 18000L : 6000L;
                if (server != null) server.execute(() -> server.overworld().setDayTime(time));
            }
            case "swing" -> {
                if (dummy != null) dummy.swing(InteractionHand.MAIN_HAND);
                else if (mc.player != null) mc.player.swing(InteractionHand.MAIN_HAND);
            }
            case "slow", "fast", "rate" -> {
                float rate = a[0].equals("slow") ? 5f : a[0].equals("rate") ? Float.parseFloat(a[1]) : 20f;
                if (server != null) server.execute(() -> server.tickRateManager().setTickRate(rate));
            }
            case "remove" -> {
                if (dummy != null) dummy.discard();
                dummy = null;
                mc.options.hideGui = false;
                if (mc.player != null) {
                    mc.player.setYRot(0f);
                    mc.player.setXRot(10f);
                }
            }
            case "self" -> {
                ItemStack stack = item(a[1]);
                if (server != null && mc.player != null) {
                    var uuid = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(uuid);
                        if (sp == null) return;
                        sp.getInventory().setItem(sp.getInventory().selected, stack.copy());
                        sp.teleportTo(sp.serverLevel(), center.x, center.y, center.z - 6, 0f, 10f);
                    });
                }
            }
            case "walk" -> walkSelf = true;
            case "stop" -> {
                walkSelf = false;
                mc.options.keyUp.setDown(false);
            }
            case "shot" -> DebugShots.shot(mc, a[1]);
            case "series" -> {
                int n = Integer.parseInt(a[2]), step = Integer.parseInt(a[3]);
                for (int i = 0; i < n; i++) DebugShots.shotAfter(n == 1 ? a[1] : a[1] + i, (long) i * step);
            }
            case "done" -> {
                mc.options.keyUp.setDown(false);
                if (server != null) server.execute(() -> server.tickRateManager().setTickRate(20f));
                DebugShots.finish("hold");
            }
            default -> ArcanumMod.LOG.warn("Arcanum debug: unknown hold step {}", action);
        }
    }

    /** Площадка на высоте 240, день, камера (сам игрок) — в центре; манекен будет в 2,6 блока. */
    private static void setup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        mc.options.hideGui = true;
        var uuid = mc.player.getUUID();
        var base = net.minecraft.core.BlockPos.containing(mc.player.getX() - 64, 240, mc.player.getZ() + 96);
        center = Vec3.atBottomCenterOf(base.above());
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = server.overworld(); // после съёмок Изнанки игрок остаётся там, а в ней нет дневного света
            level.setDayTime(6000);
            level.setWeatherParameters(1200000, 0, false, false); // гроза прошлых съёмок затемняет кадр
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), Math.floorMod(dx + dz, 4) == 0
                        ? net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                        : net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());
                for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            sp.getInventory().clearContent();
            sp.teleportTo(level, center.x, center.y, center.z, 0f, 10f);
        });
    }

    /** Поставить манекена на окружность по углу angle; walking — лицом по касательной. */
    private static void place(boolean jump) {
        Vec3 p = center.add(R * Math.cos(angle), lift, R * Math.sin(angle));
        // касательная (направление обхода) и взгляд камеры из центра на манекена
        float tangent = (float) (Mth.atan2(Math.cos(angle), -Math.sin(angle)) * Mth.RAD_TO_DEG) - 90f;
        float yaw = mode == 1 ? tangent + 60f : mode == 3 ? tangent + 90f : mode == 4 ? tangent - 90f : tangent;
        if (jump) {
            dummy.moveTo(p.x, p.y, p.z, yaw, 0f);
            dummy.setOldPosAndRot();
        } else {
            dummy.lerpTo(p.x, p.y, p.z, yaw, 0f, 1);
        }
        dummy.setYHeadRot(yaw);
        dummy.yBodyRot = yaw;
        dummy.yBodyRotO = yaw;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            double dx = p.x - mc.player.getX(), dz = p.z - mc.player.getZ();
            float look = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
            float pitch = (float) (Math.atan2(aim - lift, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
            mc.player.setYRot(look);
            mc.player.yRotO = look;
            mc.player.setXRot(pitch);
            mc.player.xRotO = pitch;
        }
    }

    private static void moveDummy() {
        if (mode == 2) angle += SPEED / R;
        if (mode == 2 && dummy != null) dummy.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        place(false);
    }

    static Entity dummy() {
        return dummy;
    }

    private static net.minecraft.client.resources.PlayerSkin skin;
    private static boolean skinTried;

    /**
     * Скин манекена из {@code -PdebugSkin=<путь>} (п. 4.63): проверить броню и хват на чужом скине — тонкие руки
     * и второй слой. {@code wide:<путь>} — широкие руки. Без свойства — скин по умолчанию.
     */
    static net.minecraft.client.resources.PlayerSkin debugSkin() {
        if (skinTried) return skin;
        skinTried = true;
        String prop = System.getProperty("arcanum.debugSkin");
        if (prop == null || prop.isBlank()) return null;
        boolean wide = prop.startsWith("wide:");
        String path = wide ? prop.substring(5) : prop;
        try (var in = java.nio.file.Files.newInputStream(java.nio.file.Path.of(path))) {
            var image = com.mojang.blaze3d.platform.NativeImage.read(in);
            var id = ArcanumMod.rl("debug/mannequin_skin");
            Minecraft.getInstance().getTextureManager().register(id, new net.minecraft.client.renderer.texture.DynamicTexture(image));
            skin = new net.minecraft.client.resources.PlayerSkin(id, null, null, null,
                    wide ? net.minecraft.client.resources.PlayerSkin.Model.WIDE : net.minecraft.client.resources.PlayerSkin.Model.SLIM, false);
        } catch (Exception e) {
            ArcanumMod.LOG.warn("Arcanum debug: no mannequin skin {}", path, e);
        }
        return skin;
    }
}
