package arcanum.client;

import arcanum.ArcanumMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Только для разработки: с {@code -Darcanum.debugScreen=weave} (gradlew runClient -PdebugScreen=weave) после входа
 * в мир открывает экран Плетения с пробным полем и сохраняет снимок в run/screenshots — так GUI проверяется без рук.
 * Без свойства ничего не делает.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class DebugShots {
    private DebugShots() {}

    private static final String SCREEN = System.getProperty("arcanum.debugScreen", "");
    private static int ticks;
    private static boolean done;

    /** Снимки отклика мира по времени: имя → момент (мс); снимаются сразу после кадра, а не в тике (п. 4.55). */
    private static final java.util.Map<String, Long> fxQueue = new java.util.LinkedHashMap<>();
    /** Отрисованных кадров всего: в фоне кадр идёт 1,5–4 с, и сцена по часам обгоняет камеру (п. 4.113). */
    static long frames;

    @SubscribeEvent
    static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        frames++;
        if (fxQueue.isEmpty()) return;
        long now = net.minecraft.Util.getMillis();
        var it = fxQueue.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (now < e.getValue()) continue;
            ArcanumMod.LOG.info("Arcanum debug: fx shot {} at +{} ms, trauma {}, ore marks {}", e.getKey(), now - WorldFx.lastPlayed,
                    String.format("%.2f", WorldFx.trauma()), OreSight.count());
            shot(Minecraft.getInstance(), e.getKey());
            it.remove();
            break;
        }
    }

    private static boolean leaving;

    private static void goHome(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (leaving || server == null) return;
        leaving = true;
        server.execute(() -> {
            var p = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (p == null) return;
            if (p.level().dimension() == arcanum.abyss.Abyss.LEVEL) {
                arcanum.abyss.Abyss.leave(p);
                return;
            }
            var home = server.overworld();
            var at = home.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, home.getSharedSpawnPos());
            p.changeDimension(new net.minecraft.world.level.portal.DimensionTransition(home, at.getBottomCenter(), net.minecraft.world.phys.Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING));
        });
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (SCREEN.isEmpty() || done) return;
        Minecraft mc = Minecraft.getInstance();
        if (SCREEN.equals("duo_guest")) { // п. 4.148: второй клиент стучится к хозяину и ждёт его указаний
            DebugDuo.knock(mc);
            DebugDuo.guestTick(mc);
            return;
        }
        if (mc.player == null || mc.level == null) return;
        if (ticks == 0 && mc.level.dimension() != net.minecraft.world.level.Level.OVERWORLD) { // прошлая сцена осталась в другом измерении
            goHome(mc);
            return;
        }
        if (hold(mc)) return;
        ticks++;
        // п. 4.104: окно в фоне иначе ставит игру на паузу — все снимки сцены выходят с меню (настройку в run/options.txt
        // клиент мог вернуть сам)
        if (ticks == 1) mc.options.pauseOnLostFocus = false;
        if (ticks == 60 && SCREEN.equals("weave")) WeaveScreen.openDemo(mc.player.blockPosition());
        if (ticks == 60 && SCREEN.equals("mobs")) showMobs(mc);
        if (ticks == 60 && SCREEN.equals("breach")) showBreach(mc);
        if (SCREEN.equals("atlas")) { // п. 4.113: сколько стоит тик атласа — со всеми значками и только с видимыми
            if (ticks < 100) return;
            for (int k = 0; k < 2; k++) {
                IconMotion.off = k == 0;
                IconMotion.moved = IconMotion.still = 0;
                long t0 = System.nanoTime();
                for (int i = 0; i < 20; i++) mc.getTextureManager().tick();
                ArcanumMod.LOG.info("Arcanum debug: atlas {} — {} ms per tick, icons moved {} still {}", k == 0 ? "vanilla" : "seen only",
                        String.format("%.2f", (System.nanoTime() - t0) / 20e6), IconMotion.moved / 20, IconMotion.still / 20);
            }
            IconMotion.off = false;
            finish("atlas");
            return;
        }
        if (SCREEN.equals("bench")) {
            if (ticks == 100) DebugBench.run(mc);
            if (ticks == 120) finish("bench");
            return;
        }
        if (SCREEN.equals("beast")) {
            if (ticks >= 60) DebugBeast.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("motion")) {
            if (ticks >= 60) DebugMotion.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("gates")) {
            if (ticks >= 60) DebugGates.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("machines")) {
            if (ticks >= 60) DebugMachines.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("brews")) {
            if (ticks >= 60) DebugBrews.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("decor")) {
            if (ticks >= 60) DebugDecor.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("strikes")) { // п. 4.129: удары оружием
            if (ticks >= 60) DebugStrikes.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("milestones")) {
            if (ticks >= 60) DebugMilestones.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("mage")) {
            if (ticks >= 60) DebugMage.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("fate")) { // п. 4.144: узлы судьбы
            if (ticks >= 60) DebugFate.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("duo")) { // п. 4.148: игра вдвоём
            if (ticks >= 60) DebugDuo.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("angling")) { // п. 4.146: полёт и рыбалка
            if (ticks >= 60) DebugAngling.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("abyss")) { // п. 4.145: Бездонный лабиринт
            if (ticks >= 60) DebugAbyss.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("garden")) { // п. 4.143: магический сад
            if (ticks >= 60) DebugGarden.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("events")) { // п. 4.142: события мира
            if (ticks >= 60) DebugEvents.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("sites")) {
            if (ticks >= 60) DebugPlaces.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("hive")) {
            if (ticks >= 60) DebugHive.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("rooms")) {
            if (ticks >= 60) DebugRooms.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("tower")) {
            if (ticks >= 60) DebugTower.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("arcanist")) {
            if (ticks >= 60) DebugArcanist.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("familiars")) {
            if (ticks >= 60) DebugFamiliars.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("windows")) {
            if (ticks >= 60) DebugWindows.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("hud")) {
            if (ticks >= 60) DebugHud.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("bossarena")) {
            if (ticks >= 60) DebugBossArena.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("bossmotion")) {
            if (ticks >= 60) DebugBossMotion.tick(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("golems")) {
            if (ticks >= 60) DebugGolems.tick(mc, ticks - 60);
            return;
        }
        if (ticks == 60 && SCREEN.startsWith("seal")) showSeals(mc, SCREEN.equals("seal_menu"));
        if (ticks == 60 && SCREEN.equals("ores")) showOres(mc);
        if (ticks == 60 && SCREEN.equals("forge")) showForge(mc);
        // Путеводитель арканиста (п. 4.69): титул с оглавлением, оглавление, главы с предметами и советом, конец книги.
        if (SCREEN.equals("guide")) {
            String[][] plan = {{"title", ""}, {"contents", "#1"}, {"staff", "staff"}, {"sigils", "sigils"}, {"golems", "golems"},
                    {"underside", "underside"}, {"end", "#end"}};
            int step = (ticks - 60) / 45, phase = (ticks - 60) % 45;
            if (ticks == 60) mc.setScreen(GuideScreen.at(0));
            if (step >= 0 && step < plan.length && mc.screen instanceof GuideScreen gs) {
                if (phase == 0 && step > 0) {
                    String to = plan[step][1];
                    gs.show(to.equals("#1") ? 1 : to.equals("#end") ? gs.spreads() - 1 : gs.spreadOf(to));
                }
                if (phase == 30) shot(mc, "guide_" + plan[step][0]);
                if (step == 0 && phase == 1) ArcanumMod.LOG.info("Arcanum debug: guide pages {}, spreads {}", gs.pageCount(), gs.spreads());
            }
            if (step == plan.length) finish("guide");
            return;
        }
        // Стол печатей (п. 4.68): окно с посохом, затем — с печатью-дублем на курсоре, затем сам стол в мире.
        if (SCREEN.equals("sigil_table")) {
            if (ticks == 60) sigilTable(mc, 0);
            if (ticks == 110) shot(mc, "sigil_table");
            if (ticks == 120) sigilTable(mc, 1);
            if (ticks == 160) shot(mc, "sigil_table_carry");
            if (ticks == 170) sigilTable(mc, 2);
            if (ticks == 230) shot(mc, "sigil_table_block");
            if (ticks == 240) sigilTable(mc, 3);
            if (ticks == 290) {
                shot(mc, "sigil_table_side");
                done = true;
            }
            return;
        }
        if (ticks == 60 && SCREEN.equals("boss")) showBoss(mc);
        if (ticks == 60 && SCREEN.equals("bosses")) showBosses(mc);
        if (ticks == 60 && SCREEN.equals("locate")) locateThreshold(mc);
        boolean labyrinth = SCREEN.startsWith("labyrinth") || SCREEN.equals("weaver_portal");
        if (ticks == 60 && (SCREEN.equals("portal") || SCREEN.startsWith("underside") || labyrinth)) {
            showPortal(mc, SCREEN.startsWith("underside") || labyrinth);
        }
        if (ticks == 300 && (SCREEN.startsWith("underside") || labyrinth)) undersideArrived(mc);
        // Обход лабиринта: зритель с ночным зрением в комнатах разных типов, снимок через 80 тиков после переноса.
        if (SCREEN.equals("labyrinth_tour") && ticks >= 400) {
            int step = (ticks - 400) / 120, phase = (ticks - 400) % 120;
            if (phase == 0 && step < TOUR.length) tourStep(mc, TOUR[step]);
            if (phase == 80 && step < TOUR.length) {
                shot(mc, "tour_" + TOUR[step].id);
            }
            if (phase == 100 && step == TOUR.length - 1) finish("labyrinth_tour");
            return;
        }
        // Места силы в настоящем мире: найти каждое, долететь, проверить ключевой блок, снять.
        if (SCREEN.equals("places") && ticks >= 100) {
            int step = (ticks - 100) / 900, phase = (ticks - 100) % 900;
            var kinds = arcanum.world.PlacesOfPower.Kind.values();
            if (step >= kinds.length) {
                done = true;
                return;
            }
            if (phase == 0) placeStep(mc, kinds[step], false);
            if (phase == 500) placeStep(mc, kinds[step], true);
            if (phase == 840) placeStep(mc, kinds[step], true);
            if (phase == 860) shot(mc, kinds[step].id);
            return;
        }
        // Безделушки и утилиты: лампы ночью, посох с Амулетом запаса, Карта Видений, Бездонный мешок.
        if (SCREEN.equals("utilities")) {
            if (ticks == 60) utilityStep(mc, 0);
            if (ticks == 100) utilityStep(mc, 1);
            if (ticks == 160) shot(mc, "items");
            if (ticks == 180) utilityStep(mc, 2);
            if (ticks == 220) {
                shot(mc, "bag");
                done = true;
            }
            return;
        }
        // Запретное: снаряжение Пустоты и Посох Ткача, вкладка журнала, чужая пометка после Зова, сон Провала.
        if (SCREEN.equals("forbidden")) {
            if (ticks == 60) forbiddenStep(mc, 0);
            if (ticks == 140) shot(mc, "gear");
            if (ticks == 160) mc.setScreen(JournalScreen.demo(arcanum.research.ResearchLogic.FORBIDDEN_TAB, null));
            if (ticks == 200) shot(mc, "journal");
            if (ticks == 220) openAlienPage(mc);
            if (ticks == 260) shot(mc, "alien");
            if (ticks == 280) {
                mc.setScreen(null);
                forbiddenStep(mc, 1);
            }
            if (ticks == 400) shot(mc, "lapse");
            if (ticks == 420) forbiddenStep(mc, 2);
            if (ticks == 460) {
                shot(mc, "woke");
                done = true;
            }
            return;
        }
        // Интерфейсы «старая бумага + чернила», узел силы и частицы (веха «Арт», часть 6).
        // Только страницы рецептов журнала (п. 4.119): -PdebugArg=recipes, запись и сколько щелчков прокрутить.
        if (SCREEN.equals("gui") && System.getProperty("arcanum.debugArg", "").equals("recipes")) {
            String[] entries = RECIPE_ENTRIES;
            if (ticks == 60) iconsKnowledge(mc);
            int k = ticks - 100, i = k / 60;
            if (k >= 0 && i < entries.length) {
                if (k % 60 == 0) mc.setScreen(JournalScreen.demo(ArcanumMod.rl(entries[i].split("/")[0]), ArcanumMod.rl(entries[i])));
                if (k % 60 == 10 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, -6);
                if (k % 60 == 25) shot(mc, "recipe" + i + "_a");
                if (k % 60 == 35 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, -100);
                if (k % 60 == 50) shot(mc, "recipe" + i + "_b");
            }
            if (i == entries.length) {
                ArcanumMod.LOG.info("Arcanum debug: gui done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("gui")) {
            if (ticks == 60) iconsKnowledge(mc);
            if (ticks == 100) mc.setScreen(JournalScreen.demo(ArcanumMod.rl("alchemy"), null));
            if (ticks == 140) shot(mc, "journal_tree");
            if (ticks == 150) mc.setScreen(JournalScreen.demo(ArcanumMod.rl("alchemy"), ArcanumMod.rl("alchemy/transmutation")));
            if (ticks == 190) shot(mc, "journal_page");
            if (ticks == 200) WeaveScreen.openDemo(mc.player.blockPosition());
            if (ticks == 240) shot(mc, "weave");
            if (ticks == 250) {
                mc.setScreen(null);
                showForge(mc);
            }
            if (ticks == 300) shot(mc, "forge");
            if (ticks == 305) {
                mc.setScreen(null);
                showWorkbench(mc);
            }
            if (ticks == 345) shot(mc, "workbench");
            if (ticks == 350) {
                mc.setScreen(null);
                guiNodeStep(mc);
            }
            if (ticks > 380 && ticks < 440) guiParticles(mc);
            if (ticks == 440) shot(mc, "node");
            // Страницы бестиария (п. 4.43): запись о порченых мобах, прокрутка к витринам (между шагами — запас
            // тиков: отстающий клиент прогоняет несколько тиков за кадр).
            if (ticks == 450) mc.setScreen(JournalScreen.demo(ArcanumMod.rl("basics"), ArcanumMod.rl("basics/corrupted_mobs")));
            if (ticks == 470 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, -100);
            if (ticks == 480 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, 12);
            if (ticks == 500) shot(mc, "bestiary_page");
            if (ticks == 510 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, -100);
            if (ticks == 530) shot(mc, "bestiary_end");
            // Витрины боссов и голема: запись, прокрутка на 8 щелчков, снимок.
            int b = (ticks - 540) / 30, phase = (ticks - 540) % 30;
            if (ticks >= 540 && b < BESTIARY_ENTRIES.length) {
                if (phase == 0) mc.setScreen(JournalScreen.demo(ArcanumMod.rl(BESTIARY_ENTRIES[b].split("/")[0]), ArcanumMod.rl(BESTIARY_ENTRIES[b])));
                if (phase == 10 && mc.screen != null) mc.screen.mouseScrolled(0, 0, 0, -8);
                if (phase == 25) shot(mc, "bestiary_" + BESTIARY_ENTRIES[b].replace('/', '_'));
            }
            if (ticks >= 540 && b == BESTIARY_ENTRIES.length) {
                ArcanumMod.LOG.info("Arcanum debug: gui done");
                done = true;
            }
            return;
        }
        // Бестиарий: все мобы мода (веха «Арт», часть 5).
        if (SCREEN.equals("bestiary")) {
            if (ticks == 60) bestiaryStep(mc, 0);
            if (ticks == 120) shot(mc, "all");
            if (ticks >= 130 && (ticks - 130) % 30 == 0 && (ticks - 130) / 30 < bestiarySpots.size()) bestiaryStep(mc, 2 + (ticks - 130) / 30);
            if (ticks >= 155 && (ticks - 155) % 30 == 0) {
                int i = (ticks - 155) / 30;
                if (i < bestiarySpots.size()) shot(mc, "mob" + i);
                else {
                    ArcanumMod.LOG.info("Arcanum debug: bestiary done");
                    done = true;
                }
            }
            return;
        }
        // Посох и Монокль в 3D (веха «Арт», часть 4).
        // Оружие, инструменты и броня из Blender (п. 4.44): стойки, общий вид, от первого лица.
        if (SCREEN.equals("gear")) {
            if (ticks == 60) gearStep(mc, 0);
            if (ticks == 120) shot(mc, "front");
            if (ticks == 130) gearStep(mc, 1);
            if (ticks == 160) shot(mc, "diag");
            if (ticks == 170) gearStep(mc, 2);
            if (ticks == 200) shot(mc, "back");
            if (ticks >= 210 && (ticks - 210) % 50 == 0 && (ticks - 210) / 50 < 5) gearStep(mc, 3 + (ticks - 210) / 50);
            if (ticks >= 255 && (ticks - 255) % 50 == 0 && (ticks - 255) / 50 < 5) shot(mc, "first" + (ticks - 255) / 50);
            // крупные планы брони на GeckoLib (п. 4.51): спереди и сзади, по два кадра — видно, что части движутся
            for (int k = 0; k < 4; k++) {
                if (ticks == 470 + k * 50) gearStep(mc, 8 + k);
                if (ticks == 500 + k * 50) shot(mc, "close" + k + "a");
                if (ticks == 512 + k * 50) shot(mc, "close" + k + "b");
            }
            if (ticks == 680) {
                ArcanumMod.LOG.info("Arcanum debug: gear done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("staffs")) {
            // Посохи (п. 4.78): пять наверший на ауральных стойках — ночью вплотную каждый и все вместе, днём вместе;
            // затем посох в руке от первого лица (в руке у манекена — сцена staffhold)
            if (ticks == 60) {
                mc.options.hideGui = true;
                staffsStep(mc, -1);
            }
            int k = ticks - 120;
            if (k >= 0 && k % 30 == 0 && k / 30 < STAFF_VIEWS.length) staffsStep(mc, k / 30);
            if (k >= 0 && k % 30 == 22 && k / 30 < STAFF_VIEWS.length) shot(mc, "view_" + k / 30);
            if (k == STAFF_VIEWS.length * 30 + 10) {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                ArcanumMod.LOG.info("Arcanum debug: staffs done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("blocks")) {
            // Магический свет (п. 4.76): ночью ряд рунных блоков, руд и растений — светящиеся слои и «жизнь» блоков;
            // в конце над тиглем — отклик создания предмета. Кадр — через 30 тиков после перестановки камеры.
            if (ticks == 60) {
                mc.options.hideGui = true;
                blocksStep(mc, -1);
            }
            int k = ticks - 120;
            if (k >= 0 && k % 40 == 0 && k / 40 < BLOCK_VIEWS.length) blocksStep(mc, k / 40);
            if (k >= 0 && k % 40 == 30 && k / 40 < BLOCK_VIEWS.length) shot(mc, "view_" + k / 40);
            if (k == BLOCK_VIEWS.length * 40 + 10) {
                ArcanumMod.LOG.info("Arcanum debug: blocks done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("blocks2")) {
            // п. 4.116: стены из всех блоков мира, объёмные растения днём и ночью, горшки, друзы Шардита, свисающие корни
            if (ticks == 60) {
                mc.options.hideGui = true;
                blocks2Step(mc, -1);
            }
            for (int i = 0; i < BLOCKS2_VIEWS.length; i++) {
                int t0 = 300 + i * 50;
                if (ticks == t0) blocks2Step(mc, i);
                if (ticks == t0 + 40) shot(mc, BLOCKS2_NAMES[i]);
            }
            if (ticks == 310 + BLOCKS2_VIEWS.length * 50) {
                ArcanumMod.LOG.info("Arcanum debug: blocks2 done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("ores2")) {
            // п. 4.108: новые руды, блоки хранения и друзы — ночью общим планом и вплотную, в грозу (искры кварца), днём
            if (ticks == 60) {
                mc.options.hideGui = true;
                ores2Step(mc, -1);
            }
            for (int i = 0; i < ORES2_AT.length; i++) {
                if (ticks == ORES2_AT[i]) ores2Step(mc, i);
                if (ticks == ORES2_AT[i] + ORES2_WAIT[i]) shot(mc, ORES2_NAMES[i]);
            }
            if (ticks == ORES2_AT[ORES2_AT.length - 1] + ORES2_WAIT[ORES2_AT.length - 1] + 10) {
                ArcanumMod.LOG.info("Arcanum debug: ores2 done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("devices2")) {
            // п. 4.106: устройства вплотную — ночью вполоборота, сбоку, сверху и днём (выбор: -PdebugArg=crucible,jar)
            if (ticks == 60) {
                mc.options.hideGui = true;
                devicesStep(mc, -1);
            }
            if (ticks == 100) devicesClient(mc);
            int[] pick = devicesPick();
            // игрок заранее у первого устройства: после дальнего прыжка чанки прорисовываются не сразу
            if (ticks == 120 && pick.length > 0) devicesView(mc, pick[0], -1.35, 0.85, -1.55, 18000);
            int k = ticks - 220;   // первый вид — когда площадка уже прорисована
            if (k >= 0 && k / 110 < pick.length) {
                int i = pick[k / 110], s = k % 110;
                String n = DEVICES[i];
                if (s == 0) devicesView(mc, i, -1.35, 0.85, -1.55, 18000);
                if (s == 24) shot(mc, n + "_n1");
                if (s == 26) devicesView(mc, i, 1.7, 0.15, -0.55, 18000);
                if (s == 50) shot(mc, n + "_n2");
                if (s == 52) devicesView(mc, i, -0.35, 1.75, -0.7, 18000);
                if (s == 76) shot(mc, n + "_top");
                if (s == 78) devicesView(mc, i, -1.35, 0.85, -1.55, 6000);
                if (s == 104) shot(mc, n + "_d1");
            }
            if (k == pick.length * 110 + 10) {
                ArcanumMod.LOG.info("Arcanum debug: devices2 done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("devices")) {
            // Живые устройства (п. 4.53): ряд устройств в «рабочих» состояниях, каждое вплотную, по два кадра —
            // видно, что детали двигаются. Состояния (идёт ритуал, работает перегонка) ставятся клиентской копии.
            if (ticks == 60) {
                mc.options.hideGui = true;
                devicesStep(mc, -1);
            }
            if (ticks == 100) devicesClient(mc);
            int k = ticks - 120;
            if (k >= 0 && k % 40 == 0 && k / 40 < DEVICES.length) devicesStep(mc, k / 40);
            if (k >= 0 && k % 40 == 28 && k / 40 < DEVICES.length) shot(mc, DEVICES[k / 40] + "_a");
            if (k >= 0 && k % 40 == 36 && k / 40 < DEVICES.length) shot(mc, DEVICES[k / 40] + "_b");
            if (k == DEVICES.length * 40 + 10) {
                ArcanumMod.LOG.info("Arcanum debug: devices done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("weapons")) { // п. 4.111: новое оружие — хват, удары по фазам, лук, бросок копья, удар молота
            if (ticks == 60) weaponsSetup(mc);
            int k = ticks - 100;
            for (String[] step : WEAPONS) if (Integer.parseInt(step[0]) == k) weaponsStep(mc, step[1]);
            return;
        }
        if (SCREEN.equals("hands")) {
            // Как держат и бьют посохом и оружием (п. 4.52): от первого лица и спереди (F5), игра замедлена до 2 тиков
            // в секунду — взмах (6 тиков) снимается покадрово.
            if (ticks == 60) handsSetup(mc);
            int k = ticks - 100;
            for (String[] step : HANDS) if (Integer.parseInt(step[0]) == k) handsStep(mc, step[1]);
            return;
        }
        // Отклик мира и интерфейс (п. 4.55): эффекты идут настоящим путём (сервер → пакет world_fx → клиент), снимки
        // через 2–10 тиков после каждого; затем журнал — появление окна, наведение на вкладку, перелистывание.
        // Как держат посох, оружие и инструменты (п. 4.56): манекен от третьего лица, затем первое лицо.
        if (SCREEN.equals("fxtest")) { // п. 4.80: серп и камень Звездопада прямо перед камерой, без сервера
            if (ticks == 40 && mc.level != null && mc.player != null) {
                mc.options.hideGui = true;
                FxParticles.Crescent.hold = 8;
                FxParticles.Meteor.hold = 8;
                net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
                net.minecraft.world.phys.Vec3 at = eye.add(look.scale(2.5));
                WorldFx.spawn(mc.level, arcanum.core.Reg.CRESCENT_FX.get(), 0xC8F8E4, at, look.scale(12), 1.15f);
                net.minecraft.world.phys.Vec3 m = eye.add(look.scale(6)).add(0, 3, 0);
                WorldFx.spawn(mc.level, arcanum.core.Reg.METEOR_FX.get(), 0xFF8A2A, m, look.scale(4).add(0, -3, 0), 1f);
                net.minecraft.core.BlockPos ore = net.minecraft.core.BlockPos.containing(eye.add(look.scale(4))).below(2);
                WorldFx.play(new arcanum.core.Net.WorldFx(arcanum.core.Fx.Kind.ORE.ordinal(), ore.getX(), ore.getY(), ore.getZ(), 200f, 0f, 0f, 0x6AF0F0, 1f));
                WorldFx.play(new arcanum.core.Net.WorldFx(arcanum.core.Fx.Kind.ORE.ordinal(), ore.getX() + 2, ore.getY(), ore.getZ() + 1, 200f, 0f, 0f, 0xFFD040, 1f));
                ArcanumMod.LOG.info("Arcanum debug: fxtest spawned at {} look {}, ore marks {}", at, look, OreSight.count());
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                if (server != null) server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(uuid);
                    if (sp == null) return;
                    sp.serverLevel().setBlockAndUpdate(sp.blockPosition().below(2).offset(1, 0, 3), net.minecraft.world.level.block.Blocks.GOLD_ORE.defaultBlockState());
                    for (int k = 0; k < 3; k++) {
                        var bp = sp.blockPosition().offset(-5 + k, 0, 3);
                        sp.serverLevel().setBlockAndUpdate(bp, arcanum.core.Reg.ETHER_BRIDGE.get().defaultBlockState());
                        ArcanumMod.LOG.info("Arcanum debug: fxtest bridge at {} → {}", bp, sp.serverLevel().getBlockState(bp));
                    }
                    sp.serverLevel().setBlockAndUpdate(sp.blockPosition().offset(-2, 0, 3), arcanum.core.Reg.ETHER_BRIDGE.get().defaultBlockState()
                            .setValue(arcanum.staff.EtherBridgeBlock.FADING, true));
                    var staff = arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.ETHER_STEEL, arcanum.staff.StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
                    arcanum.staff.StaffItem.setData(staff, arcanum.staff.StaffItem.data(staff).withSigil(arcanum.staff.StaffParts.Sigil.ORE_SENSE));
                    boolean ok = false; // каст заслоняет кадр знаками — здесь не нужен
                    // мост: яма впереди, взгляд вперёд и чуть вниз — мост должен лечь над ямой
                    var lvl = sp.serverLevel();
                    var feet = sp.blockPosition();
                    for (int dz = 5; dz <= 8; dz++) for (int dy = -3; dy <= -1; dy++) lvl.setBlockAndUpdate(feet.offset(0, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    sp.teleportTo(lvl, sp.getX(), sp.getY(), sp.getZ(), 0f, 12f);
                    var bridge = arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.ETHER_STEEL, arcanum.staff.StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
                    arcanum.staff.StaffItem.setData(bridge, arcanum.staff.StaffItem.data(bridge).withSigil(arcanum.staff.StaffParts.Sigil.ETHER_BRIDGE));
                    ArcanumMod.LOG.info("Arcanum debug: fxtest bridge cast {}", arcanum.staff.Casting.cast(sp, bridge));
                    ArcanumMod.LOG.info("Arcanum debug: fxtest ore sense {} found {}", ok, arcanum.staff.UtilitySigils.lastOreCount);
                });
            }
            if (ticks >= 40 && ticks <= 52 && ticks % 2 == 0 && mc.player != null) { // луч Иссушения: от точки впереди слева к навершию
                net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
                net.minecraft.world.phys.Vec3 side = look.cross(new net.minecraft.world.phys.Vec3(0, 1, 0)).normalize();
                net.minecraft.world.phys.Vec3 from = eye.add(look.scale(5)).add(side.scale(-2.5)).add(0, 0.6, 0);
                net.minecraft.world.phys.Vec3 tip = eye.add(look.scale(1.1)).add(side.scale(0.35)).add(0, -0.3, 0);
                WorldFx.play(new arcanum.core.Net.WorldFx(arcanum.core.Fx.Kind.DRAIN.ordinal(), from.x, from.y, from.z, (float) (tip.x - from.x),
                        (float) (tip.y - from.y), (float) (tip.z - from.z), 0xD02840, 1f));
            }
            if (ticks == 52) shot(mc, "fx_a");
            if (ticks == 60) ArcanumMod.LOG.info("Arcanum debug: fxtest ore marks now {}", OreSight.count());
            if (ticks == 75) shot(mc, "fx_b");
            if (ticks == 90) {
                ArcanumMod.LOG.info("Arcanum debug: fxtest done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("gestures")) {
            DebugHold.tickGestures(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("staffhold")) {
            DebugHold.tickStaff(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("hold")) {
            DebugHold.tick(mc, ticks - 60);
            return;
        }
        // Печати (п. 4.61): ряд гнёзд, затем каждая печать со спины.
        if (SCREEN.equals("spells")) {
            DebugSpells.tick(mc, ticks - 60);
            return;
        }
        // Вкладка аксессуаров (п. 4.63): обычный инвентарь с вкладками сверху, затем вкладка с надетыми вещами.
        if (SCREEN.equals("accessories")) {
            if (ticks == 40) accessoriesSetup(mc);
            if (ticks == 70) mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            if (ticks == 95) shotAfter("inventory", 0);
            if (ticks == 100) net.neoforged.neoforge.network.PacketDistributor.sendToServer(new arcanum.core.Net.OpenAccessories());
            if (ticks == 130) shotAfter("tab", 0);
            if (ticks == 145) finish("accessories");
            return;
        }
        // Броня на манекене (п. 4.59): со всех сторон, крупно, на ходу.
        if (SCREEN.equals("armor")) {
            DebugHold.tickArmor(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("skinfit")) { // п. 4.122: детали скина на внешнем слое под каждой бронёй
            DebugHold.tickSkinFit(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("starsilver")) {
            DebugHold.tickStar(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("weapons_tp")) { // п. 4.111: манекен с новым оружием рядом с ванильным, сбоку и вполоборота
            DebugHold.tickWeapons(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("armor110")) {
            DebugHold.tickArmor110(mc, ticks - 60);
            return;
        }
        if (SCREEN.equals("fx")) {
            if (ticks == 60) {
                iconsKnowledge(mc);
                fxSetup(mc);
            }
            if (ticks >= 120) fxStep(mc, ticks - 120);
            return;
        }
        if (SCREEN.equals("faces") || SCREEN.equals("faces_b")) {
            // п. 4.105: лица вплотную — спереди, вполоборота, с закрытыми глазами и нахмуренными бровями
            if (ticks == 60) {
                mc.options.hideGui = true;
                facesSetup(mc);
            }
            // faces_b — только хвост списка (фоновое окно не успевает все 19 за 10 минут)
            int[] order = SCREEN.equals("faces_b") ? FACES_B : java.util.stream.IntStream.range(0, FACES.length).toArray();
            for (int k = 0; k < order.length; k++) {
                int i = order[k];
                int b = 140 + k * 104;
                if (ticks == b) {  // глаза открыты и спокойны: случайное моргание не должно попасть в кадр
                    BossGeoRenderer.debugShut = 0f;
                    BossGeoRenderer.debugAnger = 0f;
                    facesView(mc, i, FACES[i].around);
                }
                if (ticks == b + 30) shot(mc, FACES[i].name + "_front");
                if (ticks == b + 34) facesView(mc, i, FACES[i].around + (FACES[i].around > 0 ? -45 : 40));
                if (ticks == b + 64) shot(mc, FACES[i].name + "_34");
                if (ticks == b + 68) {
                    BossGeoRenderer.debugShut = 1f;
                    BossGeoRenderer.debugAnger = 1f;
                    facesView(mc, i, FACES[i].around);
                }
                if (ticks == b + 98) shot(mc, FACES[i].name + "_shut");
                if (ticks == b + 100) BossGeoRenderer.debugShut = BossGeoRenderer.debugAnger = -1f;
            }
            if (ticks == 140 + order.length * 104 + 10) {
                ArcanumMod.LOG.info("Arcanum debug: faces done");
                done = true;
            }
            return;
        }
        if (SCREEN.equals("geo") || SCREEN.equals("geo_mobs") || SCREEN.equals("geo_fauna")) {
            // Боссы на GeckoLib (п. 4.50): ряд из пяти, два набора действий и смерть. Сервер может отставать от
            // клиента, поэтому кадры отсчитываются от тика, когда клиент увидел событие (действие пошло, босс умирает).
            if (ticks == 60) {
                mc.options.hideGui = true;
                geoStep(mc, 0);
            }
            if (ticks == 150) shot(mc, "idle");
            // п. 4.101: мобы и существа мира — ещё и вплотную спереди и сзади (из ряда деталей не разглядеть)
            int views = SCREEN.equals("geo_mobs") ? 8 : SCREEN.equals("geo_fauna") ? 12 : 0;
            for (int v = 0; v < views; v++) {
                if (ticks == 152 + v * 40) geoClose(mc, v);
                if (ticks == 152 + v * 40 + 32) shot(mc, "close" + v / 2 + (v % 2 == 0 ? "_front" : "_back"));
            }
            int first = 160 + views * 40;
            if (views > 0 && ticks == first - 6) geoClose(mc, -1);
            if (ticks == first) {
                geoWait = 1;
                geoAsked = ticks;
                geoStep(mc, 1);
            }
            if (geoWait > 0 && geoSeen < 0 && (geoObserved(mc, geoWait) || ticks - geoAsked > 200)) {
                geoSeen = ticks;
                ArcanumMod.LOG.info("Arcanum debug: geo step {} seen after {} ticks", geoWait, ticks - geoAsked);
            }
            if (geoSeen >= 0) {
                for (int i = 0; i < GEO_SHOTS.length; i++) if (ticks == geoSeen + GEO_SHOTS[i]) shot(mc, "abd".charAt(geoWait - 1) + "" + i);
                if (ticks == geoSeen + 40) {
                    geoSeen = -1;
                    if (geoWait == 3) {
                        var server = mc.getSingleplayerServer();
                        if (server != null) server.execute(() -> server.tickRateManager().setTickRate(20f));
                        ArcanumMod.LOG.info("Arcanum debug: geo done");
                        done = true;
                    } else {
                        geoWait++;
                        geoAsked = ticks;
                        geoStep(mc, geoWait);
                    }
                }
            }
            return;
        }
        // Матерь Слизи и дочери (п. 4.82): ряд, Матерь вплотную со всех сторон, дочери вплотную; действия — игра
        // замедлена до 1 тика в секунду, анимацию запускает клиент, кадры снимаются по часам от запуска (ключевой кадр
        // t — через 3 + 20·t тиков); затем Чертог: прихожая, зал, колыбель, пробуждение Матери.
        if (SCREEN.equals("maidens")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                maidensStep(mc, 0);
            }
            if (ticks == 170) shot(mc, "lineup");
            for (int v = 1; v < MAIDEN_VIEWS.length; v++) {
                if (ticks == 150 + v * 40) maidensStep(mc, v);
                if (ticks == 150 + v * 40 + 32) shot(mc, MAIDEN_VIEWS[v].name());
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 150 + MAIDEN_VIEWS.length * 40 && System.getProperty("arcanum.debugArg", "").equals("views")) { // только виды, без приёмов и Чертога
                finish("maidens");
                return;
            }
            if (ticks == 150 + MAIDEN_VIEWS.length * 40) {
                maidensStep(mc, 100);
                maidenAct = 0;
                maidenNext = now + 4000;
            }
            if (maidenAct >= 0 && maidenAct < MAIDEN_ACTS.length && now >= maidenNext) {
                MaidenAct act = MAIDEN_ACTS[maidenAct];
                if (act.view() > 0) maidensStep(mc, act.view());
                long delay = act.view() > 0 ? 3000 : 0;
                if (delay == 0 && mc.level.getEntity(MAIDEN_IDS.get(act.who())) instanceof software.bernie.geckolib.animatable.GeoEntity g) {
                    g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    for (double t : act.at()) shotAfter(new String[]{"caustic", "mother", "mire", "brood"}[act.who()] + "_" + act.anim() + "_"
                            + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: maidens act {} {}", act.who(), act.anim());
                    double last = act.at()[act.at().length - 1];
                    maidenNext = now + Math.round((5 + 20 * last) * 1000);
                    maidenAct++;
                } else if (delay > 0) {
                    MAIDEN_ACTS[maidenAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    maidenNext = now + delay;
                }
            }
            if (maidenAct == MAIDEN_ACTS.length && now >= maidenNext) {
                maidenAct = -2;
                maidensStep(mc, 200);
                maidenChamber = ticks;
            }
            if (maidenChamber > 0) {
                int k = ticks - maidenChamber;
                if (k == 220) shot(mc, "chamber_vestibule");
                if (k == 230) maidensStep(mc, 201);
                if (k == 280) shot(mc, "chamber_hall");
                if (k == 290) maidensStep(mc, 202);
                if (k == 330) shot(mc, "chamber_cradle");
                if (k == 340) maidensStep(mc, 203);
                if (k == 430) shot(mc, "chamber_mother");
                if (k == 440) maidensStep(mc, 204);
                if (k == 480) shot(mc, "chamber_top");
                if (k == 490) finish("maidens");
            }
            return;
        }
        // п. 4.97: Собор — убранство с разных сторон, затем на деле (игра 1 тик в секунду): орган, колокол, плач витражей.
        // Собор строится, когда зритель уже висит над ним (чанки у клиента — свет он досчитает сам).
        if (SCREEN.equals("choir_fx")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                cathStep(mc, 0);
            }
            if (ticks == 200) cathStep(mc, 1);
            for (int v = 0; v < CATH_VIEWS.length; v++) {
                if (ticks == 300 + v * 40) cathStep(mc, 10 + v);
                if (ticks == 300 + v * 40 + 34) shot(mc, CATH_VIEWS[v]);
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 300 + CATH_VIEWS.length * 40) {
                cathStep(mc, 100);
                cathAct = 0;
                cathNext = now + 3000;
            }
            if (cathAct >= 0 && cathAct < CATH_ACTS.length && now >= cathNext) {
                MaidenAct act = CATH_ACTS[cathAct];
                if (act.view() > 0) {
                    cathStep(mc, act.view());
                    CATH_ACTS[cathAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    cathNext = now + 3000;
                } else {
                    cathStep(mc, 150 + cathAct);
                    for (double t : act.at()) shotAfter("cath_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: cathedral act {}", act.anim());
                    cathNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    cathAct++;
                }
            }
            if (cathAct == CATH_ACTS.length && now >= cathNext) {
                cathAct = -2;
                finish("choir_fx");
            }
            return;
        }
        // Безмолвный Хор (п. 4.85): три голоса в ряд, каждый вплотную; жесты — игра замедлена до 1 тика в секунду,
        // анимацию запускает клиент; песни на деле (волна тишины, вопль, ноты); затем Собор: прихожая, неф, аналой, Хор.
        if (SCREEN.equals("choir")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                choirStep(mc, 0);
            }
            if (ticks == 170) shot(mc, "lineup");
            for (int v = 0; v < CHOIR_VIEWS.length; v++) {
                if (ticks == 190 + v * 40) choirStep(mc, 1 + v);
                if (ticks == 190 + v * 40 + 32) shot(mc, CHOIR_VIEWS[v].name());
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 190 + CHOIR_VIEWS.length * 40) {
                choirStep(mc, 100);
                choirAct = 0;
                choirNext = now + 4000;
            }
            if (choirAct >= 0 && choirAct < CHOIR_ACTS.length && now >= choirNext) {
                MaidenAct act = CHOIR_ACTS[choirAct];
                if (act.view() > 0) {
                    choirStep(mc, act.view());
                    CHOIR_ACTS[choirAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    choirNext = now + 3000;
                } else {
                    if (act.anim().equals("fx")) choirStep(mc, 150);
                    else for (int i = 0; i < CHOIR_IDS.size(); i++) {
                        if ((act.who() < 0 || act.who() == i) && mc.level.getEntity(CHOIR_IDS.get(i)) instanceof software.bernie.geckolib.animatable.GeoEntity g) {
                            g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                        }
                    }
                    String who = act.who() < 0 ? "all" : new String[]{"silencer", "herald", "healer"}[act.who()];
                    for (double t : act.at()) shotAfter(who + "_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: choir act {} {}", who, act.anim());
                    choirNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    choirAct++;
                }
            }
            if (choirAct == CHOIR_ACTS.length && now >= choirNext) {
                choirAct = -2;
                choirStep(mc, 200);
                choirHall = ticks;
            }
            if (choirHall > 0) {
                int k = ticks - choirHall;
                if (k == 220) shot(mc, "cathedral_vestibule");
                if (k == 230) choirStep(mc, 201);
                if (k == 280) shot(mc, "cathedral_nave");
                if (k == 290) choirStep(mc, 202);
                if (k == 330) shot(mc, "cathedral_lectern");
                if (k == 340) choirStep(mc, 203);
                if (k == 440) shot(mc, "cathedral_choir");
                if (k == 450) choirStep(mc, 204);
                if (k == 500) shot(mc, "cathedral_top");
                if (k == 510) finish("choir");
            }
            return;
        }
        // Страж Порога (п. 4.86): арена из шаблона, Страж и двое Привратников; вплотную со всех сторон; действия —
        // игра 1 тик в секунду, анимацию запускает клиент; удары на деле (волна, цепь, луч, обвал); фазы 2 и 3.
        // п. 4.94 — две части (каждая меньше 10 минут): «guardian» — арена, Страж вплотную и все движения; «guardian_fx» —
        // арена с разных сторон и удары на деле (разлом, валун, Врата, прыжок, залп, луч, обвал), фазы 2 и 3.
        // п. 4.95: арены лабиринта — шесть комнат в ряд с убранством по хозяйке (сверху из угла и от входа), затем удары
        // дочерей на деле (игра замедлена до 1 тика в секунду, кадр t — через 3 + 20·t секунд)
        if (SCREEN.equals("lairs") || SCREEN.equals("lairs_mire") || SCREEN.equals("lairs_choir")) {
            // вся сцена не укладывается в 10 минут фонового запуска: «lairs» — арены и Едкая, «lairs_mire» — Тинная и
            // Плодовитая, «lairs_choir» — голоса-солисты; первые 20 сек зритель висит над комнатами — мир прогружается
            boolean choirOnly = !SCREEN.equals("lairs");
            if (ticks == 60) {
                mc.options.hideGui = true;
                lairStep(mc, 0);
            }
            if (ticks == 200) lairStep(mc, 1);
            for (int i = 0; i < LAIR_NAMES.length && !choirOnly; i++) {
                int at = 400 + i * 80;
                if (ticks == at) lairStep(mc, 10 + i);
                if (ticks == at + 36) shot(mc, "lair_" + LAIR_NAMES[i]);
                if (ticks == at + 40) lairStep(mc, 20 + i);
                if (ticks == at + 76) shot(mc, "lair_" + LAIR_NAMES[i] + "_door");
            }
            long now = net.minecraft.Util.getMillis();
            int base = choirOnly ? 400 : 400 + LAIR_NAMES.length * 80;
            if (ticks == base) {
                lairStep(mc, 100);
                lairAct = 0;
                lairNext = now + 3000;
            }
            while (lairAct >= 0 && lairAct < LAIR_ACTS.length && !lairWants(lairAct)) lairAct++;
            if (lairAct >= 0 && lairAct < LAIR_ACTS.length && now >= lairNext) {
                MaidenAct act = LAIR_ACTS[lairAct];
                if (act.view() > 0) {
                    lairStep(mc, act.view());
                    LAIR_ACTS[lairAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    lairNext = now + 3000;
                } else {
                    lairStep(mc, 150 + lairAct);
                    for (double t : act.at()) shotAfter(LAIR_NAMES[act.who()] + "_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: lairs act {} {}", LAIR_NAMES[act.who()], act.anim());
                    lairNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    lairAct++;
                }
            }
            if (lairAct == LAIR_ACTS.length && now >= lairNext) {
                lairAct = -2;
                finish(SCREEN);
            }
            return;
        }
        if (SCREEN.equals("guardian") || SCREEN.equals("guardian_fx")) {
            boolean fx = SCREEN.equals("guardian_fx");
            MaidenAct[] acts = fx ? GUARD_FX_ACTS : GUARD_ACTS;
            int views = fx ? 0 : GUARD_VIEWS.length;
            if (ticks == 60) {
                mc.options.hideGui = true;
                guardStep(mc, 0);
            }
            if (ticks == 170) shot(mc, "arena");
            if (ticks == 180) guardStep(mc, fx ? 120 : 1);
            if (ticks == 215) shot(mc, fx ? "arena_gate" : "lineup");
            if (fx && ticks == 225) guardStep(mc, 121);
            if (fx && ticks == 260) shot(mc, "arena_colonnade");
            if (fx && ticks == 270) guardStep(mc, 122);
            if (fx && ticks == 305) shot(mc, "arena_floor");
            int base = fx ? 320 : 230;
            for (int v = 0; v < views; v++) {
                if (ticks == base + v * 40) guardStep(mc, 2 + v);
                if (ticks == base + v * 40 + 32) shot(mc, GUARD_VIEWS[v].name());
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == base + views * 40) {
                guardStep(mc, 100);
                guardAct = 0;
                guardNext = now + 4000;
            }
            if (guardAct >= 0 && guardAct < acts.length && now >= guardNext) {
                MaidenAct act = acts[guardAct];
                if (act.view() > 0) {
                    guardStep(mc, act.view());
                    acts[guardAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    guardNext = now + 3000;
                } else {
                    String who = new String[]{"guardian", "sentinel"}[Math.max(0, act.who())];
                    if (act.anim().startsWith("fx_")) {
                        guardStep(mc, switch (act.anim()) {
                            case "fx_slam" -> 150;
                            case "fx_sweep" -> 151;
                            case "fx_rocks" -> 152;
                            case "fx_phase2" -> 153;
                            case "fx_fissure" -> 155;
                            case "fx_boulder" -> 156;
                            case "fx_gate" -> 157;
                            case "fx_leap" -> 158;
                            case "fx_volley" -> 159;
                            case "fx_twin" -> 160;
                            default -> 154;
                        });
                    } else if (mc.level.getEntity(GUARD_IDS.get(act.who())) instanceof software.bernie.geckolib.animatable.GeoEntity g) {
                        // п. 4.94: валун в руках виден, только пока Страж его держит — на время броска держит
                        guardStep(mc, act.anim().equals("throw") ? 161 : 162);
                        g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    }
                    for (double t : act.at()) shotAfter(who + "_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: guardian act {} {}", who, act.anim());
                    guardNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    guardAct++;
                }
            }
            if (guardAct == acts.length && now >= guardNext) {
                guardAct = -2;
                guardStep(mc, fx ? 200 : 199);
                guardEnd = ticks;
            }
            if (guardEnd > 0) {
                int k = ticks - guardEnd;
                if (!fx && k == 10) finish("guardian");
                if (fx && k == 40) shot(mc, "shed_front");
                if (fx && k == 50) guardStep(mc, 201);
                if (fx && k == 85) shot(mc, "shed_34");
                if (fx && k == 95) guardStep(mc, 202);
                if (fx && k == 130) shot(mc, "shed_back");
                if (fx && k == 140) finish("guardian_fx");
            }
            return;
        }
        // п. 4.99: Изнанка — пять биомов (остров сверху и низ островов) и витрина новых блоков — «underside_tour».
        // п. 4.149: сила рассеянного света Изнанки для шейдеров — одно место, разные доли (яркость экрана обычная)
        if (SCREEN.equals("gloom")) {
            float[] tries = {0f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f};
            if (ticks == 60) {
                mc.options.hideGui = true;
                mc.options.gamma().set(0.5);
                tourStep(mc, 0);
            }
            for (int b = 0; b < 2; b++) {
                int t0 = 70 + b * 400;
                if (ticks == t0) tourStep(mc, 10 + b * 2);
                if (ticks == t0 + 160) tourStep(mc, 20 + b * 2);
                for (int i = 0; i < tries.length; i++) {
                    if (ticks == t0 + 200 + i * 30) Shaders.gloom = tries[i];
                    if (ticks == t0 + 220 + i * 30) shot(mc, TOUR_BIOMES[b * 2] + "_" + Math.round(tries[i] * 100));
                }
            }
            if (ticks == 900) finish("gloom");
            return;
        }
        if (SCREEN.equals("underside_tour")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                mc.options.gamma().set(1.0);
                tourStep(mc, 0);
            }
            if (ticks == 70) tourStep(mc, 10); // сначала долететь: витрина строится над первым краем, его чанки должны прогрузиться
            if (ticks == 150) tourStep(mc, 50);
            if (ticks == 300) shot(mc, "blocks");
            if (ticks == 305) tourStep(mc, 51);
            if (ticks == 350) shot(mc, "plants");
            for (int b = 0; b < TOUR_BIOMES.length; b++) {
                int t0 = 380 + b * 320;
                if (ticks == t0) tourStep(mc, 10 + b);
                if (ticks == t0 + 160) tourStep(mc, 20 + b);
                if (ticks == t0 + 220) shot(mc, TOUR_BIOMES[b] + "_over");
                if (ticks == t0 + 225) tourStep(mc, 30 + b);
                if (ticks == t0 + 290) shot(mc, TOUR_BIOMES[b] + "_under");
            }
            if (ticks == 380 + TOUR_BIOMES.length * 320) finish("underside_tour");
            return;
        }
        // п. 4.102: Медовый лес — найти биом в нетронутых чанках обычного мира, снять обзор, дерево, лужу, колокольчики, лес
        // изнутри и витрину блоков — «honey_forest».
        if (SCREEN.equals("honey_forest")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                mc.options.gamma().set(1.0);
                honeyStep(mc, 0);
            }
            if (ticks == 70) honeyStep(mc, 10);
            for (int v = 0; v < HONEY_VIEWS.length; v++) {
                int t0 = 240 + v * 80;
                if (ticks == t0) honeyStep(mc, 20 + v);
                if (ticks == t0 + (v == 0 ? 75 : 60)) shot(mc, HONEY_VIEWS[v]);
            }
            int tb = 240 + HONEY_VIEWS.length * 80;
            if (ticks == tb) honeyStep(mc, 50);
            // витрину строим далеко от прежнего места: фоновое окно рисует ~1 кадр в 1,5 с, сетке чанков нужно время
            if (ticks == tb + 160) shot(mc, "blocks");
            if (ticks == tb + 165) honeyStep(mc, 51);
            if (ticks == tb + 215) shot(mc, "plants");
            if (ticks == tb + 225) finish("honey_forest");
            return;
        }
        // п. 4.100: постройки Изнанки — найти ближайшие в нетронутых чанках, снять снаружи и изнутри. Фоновый запуск живёт
        // ~10 минут, а игра тут идёт ~4 тика в секунду — две сцены: «underside_builds» (хутор, башня) и «underside_builds_b»
        // (замок, руины).
        if (SCREEN.equals("underside_builds") || SCREEN.equals("underside_builds_b")) {
            int from = SCREEN.equals("underside_builds") ? 0 : 2;
            if (ticks == 60) {
                mc.options.hideGui = true;
                mc.options.gamma().set(1.0);
                buildsStep(mc, 0);
            }
            for (int k = from; k < from + 2; k++) {
                int t0 = 100 + (k - from) * 520;
                if (ticks == t0) buildsStep(mc, 10 + k);
                if (ticks == t0 + 140) buildsStep(mc, 20 + k);
                for (int v = 0; v < BUILD_VIEWS[k].length; v++) {
                    // первый вид — дальний, ему нужно больше времени на отрисовку чанков
                    int tv = t0 + 140 + (v == 0 ? 0 : 50 + v * 75);
                    if (v > 0 && ticks == tv) buildsStep(mc, 40 + v);
                    if (ticks == tv + (v == 0 ? 115 : 65)) shot(mc, BUILD_KINDS[k] + "_" + BUILD_VIEWS[k][v]);
                }
            }
            if (ticks == 100 + 2 * 520) finish(SCREEN);
            return;
        }
        // п. 4.100: все пять палитр рядом — дом и за ним башня каждого края на площадке в небе — «underside_builds_c».
        if (SCREEN.equals("underside_builds_c")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                mc.options.gamma().set(1.0);
                buildsStep(mc, 60);
            }
            if (ticks == 160) buildsStep(mc, 61);
            for (int v = 0; v < 7; v++) {
                int tv = 160 + (v == 0 ? 0 : 50 + v * 75);
                if (v > 0 && ticks == tv) buildsStep(mc, 70 + v);
                if (ticks == tv + (v == 0 ? 115 : 65))
                    shot(mc, v < 5 ? "palette_" + arcanum.underside.build.Palette.byId(v).name().toLowerCase(java.util.Locale.ROOT)
                            : v == 5 ? "towers_veil_crystal" : "towers_ash_mire");
            }
            if (ticks == 160 + 50 + 7 * 75) finish("underside_builds_c");
            return;
        }
        // п. 4.98: новые удары Ткача (прялка, полог, иглы) и убранство Сердца (спираль, катушки) — «weaver_moves».
        // Движения — игра 4 тика в секунду (в 5 раз медленнее), удары на деле — 5 тиков в секунду; план — по часам.
        if (SCREEN.equals("weaver_moves")) {
            if (ticks == 60) {
                mc.options.hideGui = true;
                weaveStep(mc, 0);
            }
            if (ticks == 200) shot(mc, "arena");
            String[] views = {"heart_top", "heart_spool", "heart_spiral"};
            for (int v = 0; v < views.length; v++) {
                if (ticks == 210 + v * 40) weaveStep(mc, 120 + v);
                if (ticks == 210 + v * 40 + 32) shot(mc, views[v]);
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 340) {
                movesAt = now;
                movesStep = 0;
            }
            while (movesStep >= 0 && movesStep < WEAVE_MOVES.length && now - movesAt >= WEAVE_MOVES[movesStep].ms()) {
                WeaveMove m = WEAVE_MOVES[movesStep++];
                if (m.step() > 0) weaveStep(mc, m.step());
                if (m.anim() != null && mc.level.getEntity(weaveId) instanceof software.bernie.geckolib.animatable.GeoEntity g)
                    g.triggerAnim(arcanum.boss.BossAnims.ACTION, m.anim());
                for (int i = 0; i < m.shots().length; i++) shotAfter(m.shots()[i], m.after()[i]);
                if (m.step() == 200) movesEnd = ticks;
            }
            if (movesEnd > 0 && ticks - movesEnd == 40) finish("weaver_moves");
            return;
        }
        // Ткач Миров (п. 4.87): арена Сердца на высоте, Ткач без ИИ; станок, низ диска, вплотную со всех сторон;
        // действия — игра 1 тик в секунду; атаки на деле (нити и хлыст, челнок, петли, Основа, фаза 2, разрывы и эхо).
        // Две части (каждая — меньше 10 минут): «weaver» — арена, станок, Ткач вплотную и движения; «weaver_fx» —
        // атаки на деле, фазы 2 и 3.
        if (SCREEN.equals("weaver") || SCREEN.equals("weaver_fx")) {
            boolean fxOnly = SCREEN.equals("weaver_fx");
            int nv = fxOnly ? 0 : WEAVE_VIEWS.length, last = fxOnly ? WEAVE_ACTS.length : WEAVE_FX_FROM;
            if (ticks == 60) {
                mc.options.hideGui = true;
                weaveStep(mc, 0);
            }
            if (ticks == 200) shot(mc, "arena");
            if (!fxOnly) {
                if (ticks == 210) weaveStep(mc, 1);
                if (ticks == 245) shot(mc, "loom");
                if (ticks == 255) weaveStep(mc, 2);
                if (ticks == 290) shot(mc, "underside");
            }
            for (int v = 0; v < nv; v++) {
                if (ticks == 300 + v * 40) weaveStep(mc, 10 + v);
                if (ticks == 300 + v * 40 + 32) shot(mc, WEAVE_VIEWS[v].name());
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 300 + nv * 40) {
                weaveStep(mc, 100);
                weaveAct = fxOnly ? WEAVE_FX_FROM : 0;
                weaveNext = now + 4000;
            }
            if (weaveAct >= 0 && weaveAct < last && now >= weaveNext) {
                MaidenAct act = WEAVE_ACTS[weaveAct];
                if (act.view() > 0) {
                    weaveStep(mc, act.view());
                    WEAVE_ACTS[weaveAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    weaveNext = now + 3000;
                } else {
                    if (act.anim().startsWith("fx_")) {
                        weaveStep(mc, switch (act.anim()) {
                            case "fx_threads" -> 150;
                            case "fx_shuttle" -> 151;
                            case "fx_snare" -> 152;
                            case "fx_stripes" -> 153;
                            case "fx_phase2" -> 154;
                            default -> 155;
                        });
                    } else if (mc.level.getEntity(weaveId) instanceof software.bernie.geckolib.animatable.GeoEntity g) {
                        g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    }
                    for (double t : act.at()) shotAfter("weaver_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: weaver act {}", act.anim());
                    weaveNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    weaveAct++;
                }
            }
            if (weaveAct == last && now >= weaveNext) {
                weaveAct = -2;
                weaveStep(mc, 200);
                weaveEnd = ticks;
            }
            if (weaveEnd > 0) {
                int k = ticks - weaveEnd;
                if (fxOnly) {
                    if (k == 40) shot(mc, "final_front");
                    if (k == 50) weaveStep(mc, 201);
                    if (k == 85) shot(mc, "final_arena");
                    if (k == 95) finish("weaver_fx");
                } else if (k == 30) {
                    finish("weaver");
                }
            }
            return;
        }
        // Матерь Слизи (п. 4.88). «mother» — площадка днём: Матерь вплотную со всех сторон, пузырь и щупальце, движения
        // (игра — 1 тик в секунду, анимацию запускает клиент); «mother_fx» — Чертог: удары на деле (игра — 5 тиков
        // в секунду): пузыри, щупальца, фаза 2, зов, всплытие, фаза 3, гейзеры, дождь. Каждая часть — меньше 10 минут.
        // п. 4.101: обитатели Изнанки — «fauna» (площадка: виды со всех сторон, позы, ночь) и «fauna_moves» (удары, игра 1 тик в секунду)
        if (SCREEN.equals("fauna") || SCREEN.equals("fauna_moves")) {
            boolean moves = SCREEN.equals("fauna_moves");
            if (ticks == 60) {
                mc.options.hideGui = true;
                faunaStep(mc, 0);
            }
            if (ticks == 200) shot(mc, "lineup");
            if (!moves) {
                for (int v = 0; v < FAUNA_VIEWS.length; v++) {
                    if (ticks == 210 + v * 40) faunaStep(mc, 10 + v);
                    if (ticks == 210 + v * 40 + 32) shot(mc, FAUNA_VIEWS[v].name());
                }
                int t0 = 210 + FAUNA_VIEWS.length * 40;
                for (int p = 0; p < FAUNA_POSES.length; p++) {
                    if (ticks == t0 + p * 50) faunaStep(mc, 60 + p);
                    if (ticks == t0 + p * 50 + 42) shot(mc, FAUNA_POSES[p]);
                }
                if (ticks == t0 + FAUNA_POSES.length * 50 + 10) finish("fauna");
                return;
            }
            long now = net.minecraft.Util.getMillis();
            if (ticks == 210) {
                faunaStep(mc, 100);
                faunaAct = 0;
                faunaWho = -1;
                faunaNext = now + 3000;
            }
            if (faunaAct >= 0 && faunaAct < FAUNA_ACTS.length && now >= faunaNext) {
                MaidenAct act = FAUNA_ACTS[faunaAct];
                if (act.who() != faunaWho) { // сначала камера к следующему существу
                    faunaWho = act.who();
                    faunaStep(mc, 110 + act.who());
                    faunaNext = now + 3000;
                } else {
                    if (mc.level.getEntity(FAUNA_IDS[act.who()]) instanceof software.bernie.geckolib.animatable.GeoEntity g)
                        g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    for (double t : act.at()) shotAfter(FAUNA_NAMES[act.who()] + "_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: fauna act {} {}", FAUNA_NAMES[act.who()], act.anim());
                    faunaNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    faunaAct++;
                }
            }
            if (faunaAct == FAUNA_ACTS.length && now >= faunaNext) {
                faunaAct = -2;
                faunaStep(mc, 200);
                faunaEnd = ticks;
            }
            if (faunaEnd > 0 && ticks - faunaEnd == 30) finish("fauna_moves");
            return;
        }
        // п. 4.102: звери дальних земель — «beasts» (площадка: виды со всех сторон, позы, ночь), «beasts_moves» (медовик, скарабей,
        // олень) и «beasts_moves_b» (цапля, рысь): удары и причуды, игра 1 тик в секунду; каждая часть — меньше 10 минут
        if (SCREEN.equals("beasts") || SCREEN.startsWith("beasts_moves")) {
            boolean moves = SCREEN.startsWith("beasts_moves");
            int w = 400; // площадка в 96 блоках: её чанки доходят до клиента ~300 тиков — раньше первые кадры были пустым небом
            if (ticks == 60) {
                mc.options.hideGui = true;
                beastStep(mc, 0);
            }
            if (ticks == 200 + w) shot(mc, "lineup");
            if (!moves) {
                for (int v = 0; v < BEAST_VIEWS.length; v++) {
                    if (ticks == 210 + w + v * 40) beastStep(mc, 10 + v);
                    if (ticks == 210 + w + v * 40 + 32) shot(mc, BEAST_VIEWS[v].name());
                }
                int t0 = 210 + w + BEAST_VIEWS.length * 40;
                for (int p = 0; p < BEAST_POSES.length; p++) {
                    if (ticks == t0 + p * 50) beastStep(mc, 60 + p);
                    if (ticks == t0 + p * 50 + 42) shot(mc, BEAST_POSES[p]);
                }
                if (ticks == t0 + BEAST_POSES.length * 50 + 10) finish("beasts");
                return;
            }
            boolean partA = SCREEN.equals("beasts_moves");
            int from = partA ? 0 : BEAST_ACTS_B, to = partA ? BEAST_ACTS_B : BEAST_ACTS.length;
            long now = net.minecraft.Util.getMillis();
            if (ticks == 210 + w) {
                beastStep(mc, 100);
                beastAct = from;
                beastWho = -1;
                beastNext = now + 3000;
            }
            if (beastAct >= from && beastAct < to && now >= beastNext) {
                MaidenAct act = BEAST_ACTS[beastAct];
                if (act.who() != beastWho) { // сначала камера к следующему зверю
                    beastWho = act.who();
                    beastStep(mc, 110 + act.who());
                    beastNext = now + 3000;
                } else {
                    if (mc.level.getEntity(BEAST_IDS[act.who()]) instanceof software.bernie.geckolib.animatable.GeoEntity g)
                        g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    for (double t : act.at()) shotAfter(BEAST_NAMES[act.who()] + "_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * 1000));
                    ArcanumMod.LOG.info("Arcanum debug: beast act {} {}", BEAST_NAMES[act.who()], act.anim());
                    beastNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * 1000);
                    beastAct++;
                }
            }
            if (beastAct == to && now >= beastNext) {
                beastAct = -2;
                beastStep(mc, 200);
                beastEnd = ticks;
            }
            if (beastEnd > 0 && ticks - beastEnd == 30) finish(SCREEN);
            return;
        }
        if (SCREEN.equals("mother") || SCREEN.equals("mother_fx")) {
            boolean fxOnly = SCREEN.equals("mother_fx");
            int nv = fxOnly ? 0 : MOTHER_VIEWS.length, last = fxOnly ? MOTHER_ACTS.length : MOTHER_FX_FROM;
            long tick = fxOnly ? 200 : 1000; // длина тика, мс (5 или 1 тик в секунду)
            if (ticks == 60) {
                mc.options.hideGui = true;
                motherStep(mc, fxOnly ? 1 : 0);
            }
            if (ticks == 200) shot(mc, fxOnly ? "chamber" : "platform");
            if (fxOnly) { // п. 4.96: зал сверху и трон
                if (ticks == 205) motherStep(mc, 114);
                if (ticks == 240) shot(mc, "chamber_hall");
                if (ticks == 245) motherStep(mc, 115);
                if (ticks == 280) shot(mc, "chamber_throne");
            }
            for (int v = 0; v < nv; v++) {
                if (ticks == 210 + v * 40) motherStep(mc, 10 + v);
                if (ticks == 210 + v * 40 + 32) shot(mc, MOTHER_VIEWS[v].name());
            }
            int extra = fxOnly ? 0 : 3;
            for (int s = 0; s < extra; s++) { // пузырь и щупальце вплотную
                if (ticks == 210 + nv * 40 + s * 40) motherStep(mc, 30 + s);
                if (ticks == 210 + nv * 40 + s * 40 + 30 && s > 0) shot(mc, s == 1 ? "tendril" : "bubble");
            }
            long now = net.minecraft.Util.getMillis();
            int actsAt = 210 + nv * 40 + extra * 40 + (fxOnly ? 80 : 0);
            if (ticks == actsAt) {
                motherStep(mc, 100);
                motherAct = fxOnly ? MOTHER_FX_FROM : 0;
                motherNext = now + 4000;
            }
            if (motherAct >= 0 && motherAct < last && now >= motherNext) {
                MaidenAct act = MOTHER_ACTS[motherAct];
                String only = System.getProperty("arcanum.debugArg", ""); // п. 4.149: один приём — -PdebugArg=tide
                if (fxOnly && !only.isEmpty() && !act.anim().equals("fx_" + only)) {
                    motherAct++;
                    return;
                }
                if (act.view() > 0) {
                    motherStep(mc, act.view());
                    MOTHER_ACTS[motherAct] = new MaidenAct(act.who(), act.anim(), act.at(), 0);
                    motherNext = now + 3000;
                } else {
                    if (act.anim().startsWith("fx_")) {
                        motherStep(mc, switch (act.anim()) {
                            case "fx_bubble" -> 150;
                            case "fx_tendril" -> 151;
                            case "fx_phase2" -> 152;
                            case "fx_lure" -> 153;
                            case "fx_erupt" -> 154;
                            case "fx_phase3" -> 155;
                            case "fx_geyser" -> 156;
                            case "fx_tide" -> 158;
                            case "fx_columns" -> 159;
                            default -> 157;
                        });
                    } else if (mc.level.getEntity(motherId) instanceof software.bernie.geckolib.animatable.GeoEntity g) {
                        g.triggerAnim(arcanum.boss.BossAnims.ACTION, act.anim());
                    }
                    for (double t : act.at()) shotAfter("mother_" + act.anim() + "_" + Math.round(t * 100), Math.round((3 + 20 * t) * tick));
                    ArcanumMod.LOG.info("Arcanum debug: mother act {}", act.anim());
                    motherNext = now + Math.round((5 + 20 * act.at()[act.at().length - 1]) * tick);
                    motherAct++;
                }
            }
            if (motherAct == last && now >= motherNext) {
                motherAct = -2;
                motherStep(mc, 200);
                motherEnd = ticks;
            }
            if (motherEnd > 0) {
                int k = ticks - motherEnd;
                if (fxOnly) {
                    if (k == 40) shot(mc, "final_front");
                    if (k == 50) motherStep(mc, 201);
                    if (k == 85) shot(mc, "final_hall");
                    if (k == 95) finish("mother_fx");
                } else if (k == 30) {
                    finish("mother");
                }
            }
            return;
        }
        if (SCREEN.equals("staff")) {
            if (ticks == 60) staffStep(mc, 0);
            if (ticks == 120) shot(mc, "front");
            if (ticks == 130) staffStep(mc, 1);
            if (ticks == 155) shot(mc, "diag");
            if (ticks == 160) staffStep(mc, 2);
            if (ticks == 185) shot(mc, "monocle");
            if (ticks >= 190 && (ticks - 190) % 30 == 0 && ticks < 310) staffStep(mc, 3 + (ticks - 190) / 30);
            if (ticks >= 215 && (ticks - 215) % 30 == 0 && ticks < 335) shot(mc, "first" + (ticks - 215) / 30);
            if (ticks == 340) done = true;
            return;
        }
        // Все предметы мода сеткой (веха «Арт»), две страницы.
        if (SCREEN.equals("items")) {
            if (ticks == 60) mc.setScreen(new ItemSheet(0));
            if (ticks == 90) shot(mc, "page0");
            if (ticks == 100) mc.setScreen(new ItemSheet(1));
            if (ticks == 130) shot(mc, "page1");
            if (ticks == 140) mc.setScreen(new ItemSheet(2));
            if (ticks == 170) shot(mc, "page2");
            // витрина значков (п. 4.56): крупно, два снимка с разницей в полсекунды — видна анимация
            if (ticks == 180) mc.setScreen(new ItemSheet(3));
            if (ticks == 215) shotAfter("show_a", 0);
            if (ticks == 216) shotAfter("show_b", 450);
            if (ticks == 240) finish("items");
            return;
        }
        // Модели блоков (веха «Арт»): обзор ряда спереди и сверху, потом каждый блок вплотную.
        if (SCREEN.equals("models")) {
            if (ticks == 60) modelsStep(mc, 0);
            if (ticks == 120) shot(mc, "front");
            if (ticks == 130) modelsStep(mc, 1);
            if (ticks == 155) shot(mc, "above");
            if (ticks == 160) modelsStep(mc, 99);
            if (ticks == 185) shot(mc, "wall");
            if (ticks >= 200 && (ticks - 200) % 30 == 0) {
                int i = (ticks - 200) / 30;
                if (i < modelsCount) modelsStep(mc, 2 + i);
            }
            if (ticks >= 220 && (ticks - 220) % 30 == 0) {
                int i = (ticks - 220) / 30;
                if (i < modelsCount) shot(mc, "close" + i);
                else {
                    ArcanumMod.LOG.info("Arcanum debug: models done");
                    done = true;
                }
            }
            return;
        }
        // Знаки эссенций (веха «Арт»): лист всех знаков с подсказкой монокля, рецепт в журнале, поле Плетения.
        if (SCREEN.equals("icons")) {
            if (ticks == 60) iconsKnowledge(mc);
            if (ticks == 100) mc.setScreen(new IconSheet());
            if (ticks == 140) shot(mc, "sheet");
            if (ticks == 160) mc.setScreen(JournalScreen.demo(ArcanumMod.rl("alchemy"), ArcanumMod.rl("alchemy/transmutation")));
            if (ticks == 200) shot(mc, "journal");
            if (ticks == 220) WeaveScreen.openDemo(mc.player.blockPosition());
            if (ticks == 260) {
                shot(mc, "weave");
                done = true;
            }
            return;
        }
        // Сердце Изнанки и Ткач: прибытие, поле Плетения (фаза 2), эхо боссов (фаза 3).
        if (SCREEN.equals("weaver_portal") && ticks >= 400) {
            if (ticks == 420) shot(mc, "heart");
            if (ticks == 440) weaverStep(mc, 0);
            if (ticks == 560) shot(mc, "weaver_field");
            if (ticks == 580) weaverStep(mc, 1);
            if (ticks == 700) {
                shot(mc, "weaver_echoes");
                done = true;
            }
            return;
        }
        // Головоломки и арена: замок, зеркальный зал до и после решения, Сердце будит босса.
        if (SCREEN.equals("labyrinth_puzzles") && ticks >= 400) {
            int step = (ticks - 400) / 120, phase = (ticks - 400) % 120;
            if (phase == 0 && step < PUZZLE_TOUR.length) puzzleStep(mc, step);
            if (phase == 70 && step == PUZZLE_TOUR.length - 1) logArena(mc);
            if (phase == 80 && step < PUZZLE_TOUR.length) {
                Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                        msg -> ArcanumMod.LOG.info("Arcanum debug: screenshot puzzles {} — {}", PUZZLE_TOUR[step], msg.getString()));
                if (step == PUZZLE_TOUR.length - 1) done = true;
            }
            return;
        }
        if (ticks == 130 && SCREEN.equals("ores")) ArcanumMod.LOG.info("Arcanum debug: ores state {}", OreRevealClient.debugState());
        if (ticks == 100 && SCREEN.equals("ores") && mc.player != null) {
            OreRevealClient.reveal(new arcanum.core.Net.OreReveal(mc.player.blockPosition(), 8, 400));
            // Руды лежат где придётся — камера смотрит на их середину, чтобы контуры попали в кадр.
            var c = OreRevealClient.centroid();
            if (c != null) {
                double dx = c.x - mc.player.getX(), dy = c.y - mc.player.getEyeY(), dz = c.z - mc.player.getZ();
                mc.player.setYRot((float) Math.toDegrees(Math.atan2(dz, dx)) - 90f);
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
            }
            ArcanumMod.LOG.info("Arcanum debug: ores revealed {}", OreRevealClient.count());
        }
        if (ticks == (SCREEN.equals("weave") ? 90 : SCREEN.equals("locate") ? 1100 : SCREEN.startsWith("underside") || labyrinth ? 420 : 140)) {
            Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                    msg -> ArcanumMod.LOG.info("Arcanum debug: screenshot {} — {}", SCREEN, msg.getString()));
            done = true;
        }
    }

    /**
     * «Прорыв» в чанке игрока: Скверна ×2 базы, Пустошь, Пульс (мобы видны с Моноклем). В лог — биом на поверхности
     * и на 32 блока глубже (там должен остаться прежний).
     */
    private static void showBreach(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(true, server);
            level.setDayTime(6000);
            sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
            var chunk = level.getChunkAt(sp.blockPosition());
            var aura = arcanum.aura.ChunkAura.get(level, chunk);
            arcanum.aura.ChunkAura.set(chunk, aura.withCorruption(aura.capacity() * 2));
            arcanum.aura.Breach.convert(level, chunk);
            arcanum.aura.Breach.pulse(level, chunk);
            int surface = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 8, 8);
            int qx = (chunk.getPos().getMinBlockX() >> 2) + 2, qz = (chunk.getPos().getMinBlockZ() >> 2) + 2;
            ArcanumMod.LOG.info("Arcanum debug: breach surface {} = {}, deep {} = {}", surface,
                    chunk.getNoiseBiome(qx, surface >> 2, qz).getRegisteredName(), surface - 32,
                    chunk.getNoiseBiome(qx, (surface - 32) >> 2, qz).getRegisteredName());
        });
    }

    /**
     * Порченые мобы перед игроком (на сервере одиночной игры): каменная площадка на высоте 240 под крышей из светокамня
     * (крыша закрывает небо — иначе Шепчущий днём растворится — и светит), день, Монокль на голове (иначе Шепчущего не видно),
     * мобы без ИИ, чтобы стояли на месте.
     */
    @SuppressWarnings("unchecked")
    private static void showMobs(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(6000);
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true); // в мирной сложности монстры исчезают сразу
            var base = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
            for (int dx = -5; dx <= 5; dx++) for (int dz = -6; dz <= 5; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(base.offset(dx, 5, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            }
            sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() - 4.5, 0f, 15f);
            net.minecraft.world.entity.EntityType<?>[] types = {arcanum.core.Reg.CORRUPTED_BEAST.get(), arcanum.core.Reg.WHISPERER.get(), arcanum.core.Reg.CREEPING_SLIME.get()};
            for (int i = 0; i < types.length; i++) {
                var at = new net.minecraft.world.phys.Vec3(base.getX() + 0.5 + (1 - i) * 2.5, base.getY() + 1, base.getZ() + 1.5);
                var mob = arcanum.mob.CorruptedMobs.spawn(level, (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>) types[i], at, 2);
                if (mob != null) {
                    mob.setNoAi(true);
                    mob.setPersistenceRequired();
                    mob.setYRot(180f);
                    mob.setYHeadRot(180f);
                    mob.setYBodyRot(180f);
                }
            }
        });
    }

    /**
     * Печати-метки на сундуках (отправка сверху, приём на боку, запрос сверху), печати зоны на полу и Носильщик.
     * С {@code seal_menu} ещё и открывает окно печати приёма с двумя образцами в фильтре.
     */
    static void showSeals(Minecraft mc, boolean menu) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(6000);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 5; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(base.offset(dx, 5, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            }
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() - 3.5, 0f, 30f);
            var up = net.minecraft.core.Direction.UP;
            var north = net.minecraft.core.Direction.NORTH;
            Object[][] layout = {
                    {arcanum.golem.SealKind.SEND, 2, up, 1},
                    {arcanum.golem.SealKind.RECEIVE, 0, north, 3},
                    {arcanum.golem.SealKind.REQUEST, -2, up, 4},
            };
            arcanum.golem.GolemSealBlockEntity receive = null;
            for (Object[] row : layout) {
                var kind = (arcanum.golem.SealKind) row[0];
                var chest = base.offset((int) row[1], 1, 1);
                level.setBlockAndUpdate(chest, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
                var dir = (net.minecraft.core.Direction) row[2];
                var at = chest.relative(dir);
                level.setBlockAndUpdate(at, arcanum.core.Reg.GOLEM_SEALS.get(kind).get().defaultBlockState()
                        .setValue(arcanum.golem.GolemSealBlock.FACING, dir).setValue(arcanum.golem.GolemSealBlock.COLOR, (int) row[3]));
                if (level.getBlockEntity(at) instanceof arcanum.golem.GolemSealBlockEntity be) {
                    be.setOwner(uuid);
                    if (kind == arcanum.golem.SealKind.RECEIVE) receive = be;
                }
            }
            for (int dx : new int[]{-3, 3}) {
                var at = base.offset(dx, 1, -1);
                level.setBlockAndUpdate(at, arcanum.core.Reg.GOLEM_SEALS.get(arcanum.golem.SealKind.ZONE).get().defaultBlockState()
                        .setValue(arcanum.golem.GolemSealBlock.FACING, up).setValue(arcanum.golem.GolemSealBlock.COLOR, 5));
            }
            var golem = arcanum.core.Reg.GOLEM.get().create(level);
            if (golem != null) {
                golem.moveTo(base.getX() + 0.5, base.getY() + 1, base.getZ() + 3.5, 180f, 0f);
                golem.setup(arcanum.golem.GolemMaterial.WOOD, arcanum.golem.GolemCore.PORTER, uuid, base.above());
                golem.setNoAi(true);
                golem.setYHeadRot(180f);
                golem.setYBodyRot(180f);
                level.addFreshEntity(golem);
            }
            if (menu && receive != null) {
                receive.filter().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WHEAT));
                receive.filter().setItem(1, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CARROT));
                receive.setValue(5);
                sp.getInventory().add(new net.minecraft.world.item.ItemStack(arcanum.core.Reg.GOLEM_STAFF.get()));
                sp.openMenu(receive, receive.getBlockPos());
            }
        });
    }

    /**
     * Подсветка руд киркой Эфирной стали: карман 5×3×5 на высоте 12 (светокамень в потолке), перед игроком —
     * стойка для брони в латах Эфирной стали. Через 40 тиков клиент подсвечивает руды в радиусе 8.
     */
    private static void showOres(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            var base = net.minecraft.core.BlockPos.containing(sp.getX(), 12, sp.getZ());
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 2; dy++) {
                level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(base.offset(0, 3, 0), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            level.setBlockAndUpdate(base.offset(0, 3, -2), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            sp.teleportTo(level, base.getX() + 0.5, base.getY(), base.getZ() - 1.5, 0f, 10f);
            var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
            if (stand != null) {
                stand.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 1.5, 180f, 0f);
                arcanum.core.Reg.ETHER_STEEL_ARMOR_ITEMS.forEach((type, item) ->
                        stand.setItemSlot(type.getSlot(), new net.minecraft.world.item.ItemStack(item.get())));
                level.addFreshEntity(stand);
            }
            sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_PICKAXE.get()));
        });
    }

    /** Фокус-кузня рядом с игроком: Искра с Силой и Расширением, кристаллы Энергии; окно открыто. */
    /** Рунический верстак (в два блока) рядом с игроком, его окно открыто — для снимка оформления (п. 4.43). */
    static void showWorkbench(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            var pos = sp.blockPosition().relative(sp.getDirection(), 3).above(2);
            var state = arcanum.core.Reg.RUNIC_WORKBENCH.get().defaultBlockState();
            level.setBlockAndUpdate(pos, state);
            arcanum.content.WideTable.placeSide(level, pos, state);
            if (level.getBlockEntity(pos) instanceof arcanum.runic.RunicWorkbenchBlockEntity be) sp.openMenu(be, pos);
        });
    }

    private static net.minecraft.core.BlockPos tablePos = net.minecraft.core.BlockPos.ZERO;

    /** Шаги сцены стола: 0 — стол, посох в руке, печати в инвентаре, окно; 1 — дубль на курсоре; 2, 3 — стол в мире. */
    static void sigilTable(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        if (step >= 2) {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            switch (step) {
                case 0 -> {
                    level.setDayTime(6000);
                    sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    tablePos = sp.blockPosition().relative(sp.getDirection(), 2);
                    level.setBlockAndUpdate(tablePos, arcanum.core.Reg.SIGIL_TABLE.get().defaultBlockState()
                            .setValue(arcanum.staff.SigilTableBlock.FACING, sp.getDirection().getOpposite()));
                    var staff = arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.ETHER_STEEL, arcanum.staff.StaffParts.Cap.STARSILVER,
                            "arcanum:aqua", 180f);
                    var d = arcanum.staff.StaffItem.data(staff).withSlots(6)
                            .withSigil(arcanum.staff.StaffParts.Sigil.SPARK)
                            .withSigil(arcanum.staff.StaffParts.Sigil.FROST_LANCE, java.util.List.of(arcanum.staff.SigilMod.POWER, arcanum.staff.SigilMod.WIDEN))
                            .withSigil(arcanum.staff.StaffParts.Sigil.STONE_SPIKES)
                            .withSigil(arcanum.staff.StaffParts.Sigil.MEND);
                    arcanum.staff.StaffItem.setData(staff, d.withActive(1));
                    sp.getInventory().clearContent();
                    sp.getInventory().selected = 0;
                    sp.getInventory().setItem(0, staff);
                    sp.getInventory().setItem(1, arcanum.staff.SigilItem.stack(arcanum.staff.StaffParts.Sigil.VORTEX, java.util.List.of()));
                    sp.getInventory().setItem(2, arcanum.staff.SigilItem.stack(arcanum.staff.StaffParts.Sigil.WARD, java.util.List.of()));
                    sp.getInventory().setItem(3, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.STAR_SOCKET.get(), 2));
                    sp.getInventory().setItem(10, arcanum.staff.SigilItem.stack(arcanum.staff.StaffParts.Sigil.CHAIN_LIGHTNING, java.util.List.of()));
                    arcanum.staff.SigilTableBlock.open(sp, tablePos, 0);
                    if (sp.containerMenu instanceof arcanum.staff.SigilTableMenu menu) {
                        menu.getSlot(arcanum.staff.SigilTableMenu.SOCKET).set(new net.minecraft.world.item.ItemStack(arcanum.core.Reg.STAR_SOCKET.get(), 1));
                        menu.broadcastChanges();
                    }
                }
                case 1 -> {
                    if (sp.containerMenu instanceof arcanum.staff.SigilTableMenu menu) {
                        menu.setCarried(arcanum.staff.SigilItem.stack(arcanum.staff.StaffParts.Sigil.SPARK, java.util.List.of()));
                        menu.broadcastChanges();
                    }
                }
                case 2, 3 -> {
                    if (sp.containerMenu instanceof arcanum.staff.SigilTableMenu menu) menu.setCarried(net.minecraft.world.item.ItemStack.EMPTY);
                    sp.closeContainer();
                    var c = net.minecraft.world.phys.Vec3.atBottomCenterOf(tablePos);
                    var facing = level.getBlockState(tablePos).getValue(arcanum.staff.SigilTableBlock.FACING);
                    var front = net.minecraft.world.phys.Vec3.atLowerCornerOf(facing.getNormal());
                    var side = net.minecraft.world.phys.Vec3.atLowerCornerOf(facing.getClockWise().getNormal());
                    var eye = step == 2 ? c.add(front.scale(1.9)).add(side.scale(0.6)) : c.add(front.scale(1.1)).add(side.scale(1.7));
                    var to = c.add(0, 0.8, 0).subtract(eye.add(0, 1.4, 0));
                    float yaw = (float) (Math.toDegrees(Math.atan2(to.z, to.x)) - 90);
                    float pitch = (float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)));
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                    sp.teleportTo(level, eye.x, eye.y + 1.4 - sp.getEyeHeight(), eye.z, yaw, pitch);
                }
                default -> {
                }
            }
        });
    }

    static void showForge(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            var pos = sp.blockPosition().relative(sp.getDirection(), 2);
            level.setBlockAndUpdate(pos, arcanum.core.Reg.FOCUS_FORGE.get().defaultBlockState());
            if (!(level.getBlockEntity(pos) instanceof arcanum.staff.FocusForgeBlockEntity be)) return;
            var sigil = arcanum.staff.SigilItem.stack(arcanum.staff.StaffParts.Sigil.SPARK,
                    java.util.List.of(arcanum.staff.SigilMod.POWER, arcanum.staff.SigilMod.WIDEN));
            be.items().setStackInSlot(arcanum.staff.FocusForgeBlockEntity.SIGIL, sigil);
            var crystal = arcanum.content.EssenceCrystalItem.of(ArcanumMod.rl("potentia"));
            crystal.setCount(5);
            be.items().setStackInSlot(arcanum.staff.FocusForgeBlockEntity.CRYSTAL, crystal);
            sp.openMenu(be, pos);
        });
    }

    /** Арена «Порога» из шаблона на высоте 200, Страж из Ядра на половине здоровья (фаза 2: якоря, полоса босса). */
    private static void showBoss(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(13000);
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            var template = level.getStructureManager().get(ArcanumMod.rl("threshold"));
            if (template.isEmpty()) return;
            var corner = net.minecraft.core.BlockPos.containing(sp.getX() + 40, 200, sp.getZ() - 11);
            template.get().placeInWorld(level, corner, corner, new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(),
                    level.random, 2);
            var corePos = corner.offset(11, 0, 11);
            sp.teleportTo(level, corePos.getX() + 0.5, corePos.getY() + 1, corePos.getZ() - 9.5, 0f, 8f);
            if (!(level.getBlockEntity(corePos) instanceof arcanum.boss.ThresholdCoreBlockEntity core)) return;
            var g = core.summon(level);
            if (g == null) return;
            g.setNoAi(true);
            g.setYRot(180f);
            g.setYHeadRot(180f);
            g.setYBodyRot(180f);
            g.setHealth(g.getMaxHealth() * 0.5f);
            g.updatePhase(level);
            level.getEntitiesOfClass(arcanum.boss.ThresholdSentinel.class, g.getBoundingBox().inflate(8)).forEach(s -> s.setNoAi(true));
        });
    }

    /**
     * Портал Изнанки: площадка на y=230, рамка из Эфирного камня, портал открыт Ключом. С enter игрок встаёт прямо
     * в портал — дальше его переносит сам портал, как в игре.
     */
    private static void showPortal(Minecraft mc, boolean enter) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            // Прошлая сцена могла сохранить игрока зрителем, а зрители порталов не касаются.
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            level.setDayTime(6000);
            var base = net.minecraft.core.BlockPos.containing(sp.getX(), 230, sp.getZ() + 6);
            var stone = arcanum.core.Reg.ETHER_STONE.get().defaultBlockState();
            for (int dx = -3; dx <= 4; dx++) for (int dz = -2; dz <= 6; dz++) {
                level.setBlockAndUpdate(base.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                for (int dy = 0; dy <= 6; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            for (int dx = 0; dx <= 1; dx++) {
                level.setBlockAndUpdate(base.offset(dx, 0, 0), stone);
                level.setBlockAndUpdate(base.offset(dx, 4, 0), stone);
            }
            for (int dy = 1; dy <= 3; dy++) {
                level.setBlockAndUpdate(base.offset(-1, dy, 0), stone);
                level.setBlockAndUpdate(base.offset(2, dy, 0), stone);
            }
            Long target = null;
            if (SCREEN.equals("weaver_portal")) {
                // Как в игре: Ключ с Shift у того, кто изучил «Сердце Изнанки», ведёт к Сердцу.
                arcanum.research.ResearchLogic.grant(sp, arcanum.underside.WorldHeart.RESEARCH);
                var key = new net.minecraft.world.item.ItemStack(arcanum.core.Reg.UNDERSIDE_KEY.get());
                sp.setShiftKeyDown(true);
                target = arcanum.underside.UndersideKeyItem.target(level, key, base, sp);
                sp.setShiftKeyDown(false);
                ArcanumMod.LOG.info("Arcanum debug: key target heart {}", target != null && target == arcanum.underside.WorldHeart.TARGET);
                sp.getInventory().add(key);
            } else if (SCREEN.startsWith("labyrinth")) {
                // Как в игре: Ключ ищет свободный лабиринт и запоминает его.
                var key = new net.minecraft.world.item.ItemStack(arcanum.core.Reg.UNDERSIDE_KEY.get());
                target = arcanum.underside.UndersideKeyItem.bind(level, key, base, sp);
                tourStart = target;
                sp.getInventory().add(key);
            }
            int cells = arcanum.underside.UndersideKeyItem.open(level, base.offset(0, 1, 0), target);
            ArcanumMod.LOG.info("Arcanum debug: portal cells {} at {} labyrinth {}", cells, base,
                    target == null ? "none" : new net.minecraft.world.level.ChunkPos(target));
            if (enter) sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 180f, 5f);
            else sp.teleportTo(level, base.getX() + 1.0, base.getY(), base.getZ() + 4.5, 180f, 5f);
        });
    }

    private static Long tourStart;
    private static final arcanum.underside.logic.LabyrinthLayout.Room[] TOUR = {
            arcanum.underside.logic.LabyrinthLayout.Room.BOSS, arcanum.underside.logic.LabyrinthLayout.Room.TREASURY,
            arcanum.underside.logic.LabyrinthLayout.Room.TRAP, arcanum.underside.logic.LabyrinthLayout.Room.PUZZLE,
            arcanum.underside.logic.LabyrinthLayout.Room.HALL};

    /** Зритель с ночным зрением у южной стены первой комнаты типа room, взгляд на север. */
    private static void tourStep(Minecraft mc, arcanum.underside.logic.LabyrinthLayout.Room room) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || tourStart == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null || !arcanum.underside.Underside.is(sp.level())) return;
            var level = sp.serverLevel();
            var c = new net.minecraft.world.level.ChunkPos(tourStart);
            var layout = arcanum.underside.logic.LabyrinthLayout.generate(
                    arcanum.underside.logic.LabyrinthMath.layoutSeed(arcanum.underside.Labyrinths.seed(level), c.x, c.z));
            for (int i = 0; i < 81; i++) {
                if (layout.room(i) != room) continue;
                int x = arcanum.underside.logic.LabyrinthMath.roomMin(c.x, arcanum.underside.logic.LabyrinthLayout.col(i));
                int z = arcanum.underside.logic.LabyrinthMath.roomMin(c.z, arcanum.underside.logic.LabyrinthLayout.row(i));
                int y = arcanum.underside.logic.LabyrinthMath.FLOOR_Y + (room == arcanum.underside.logic.LabyrinthLayout.Room.BOSS ? 6 : 4);
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 2400, 0, false, false));
                sp.teleportTo(level, x + 8.5, y, z + 14.5, 180f, 25f);
                ArcanumMod.LOG.info("Arcanum debug: tour {} room {} doors {} at {},{},{}", room.id, i, layout.doors(i), x, y, z);
                return;
            }
        });
    }

    private static net.minecraft.core.BlockPos lapseFrom;

    /**
     * Сцена «Запретное»: 0 — площадка на y=240, Помутнение 12/20, изучены «Запретное знание», «Пустотная материя»
     * и Зов, в руке Посох Ткача, на стойке — Облачение Пустоты; 1 — Провал (сон в кармане Изнанки); 2 — сон кончился.
     */
    private static void forbiddenStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(6000);
                var base = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
                for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
                    level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                    level.setBlockAndUpdate(base.offset(dx, 5, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
                    for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() - 2.5, 0f, 20f);
                var w = arcanum.warp.Warp.of(sp);
                w.permanent = 12;
                w.temporary = 20;
                var k = arcanum.research.PlayerKnowledge.of(sp);
                k.addPoints(arcanum.warp.Warp.FORBIDDEN_CATEGORY, arcanum.research.PlayerKnowledge.FORBIDDEN, 20);
                arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl("forbidden/forbidden_knowledge"));
                arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl("forbidden/void_matter"));
                arcanum.warp.Warp.call(sp);
                arcanum.core.Net.syncKnowledge(sp);
                sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.WEAVER, arcanum.staff.StaffParts.Cap.SILENT,
                                arcanum.staff.StaffParts.BALANCED, 1000f));
                var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
                if (stand != null) {
                    stand.moveTo(base.getX() + 0.5, base.getY() + 1, base.getZ() + 1.5, 180f, 0f);
                    for (var e : arcanum.core.Reg.VOID_ARMOR_ITEMS.values()) {
                        stand.setItemSlot(e.get().getEquipmentSlot(), new net.minecraft.world.item.ItemStack(e.get()));
                    }
                    stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.VOID_SWORD.get()));
                    level.addFreshEntity(stand);
                }
                ArcanumMod.LOG.info("Arcanum debug: forbidden warp {} points {} call {}", w.total(),
                        k.points(arcanum.warp.Warp.FORBIDDEN_CATEGORY, arcanum.research.PlayerKnowledge.FORBIDDEN),
                        k.isDone(arcanum.warp.Warp.CALL_RESEARCH));
            } else if (step == 1) {
                lapseFrom = sp.blockPosition();
                arcanum.warp.Warp.apply(sp, arcanum.warp.logic.WarpMath.Event.LAPSE);
                ArcanumMod.LOG.info("Arcanum debug: lapse dreaming {} in {} at {} pocket {}", arcanum.warp.Lapse.dreaming(sp),
                        sp.level().dimension().location(), sp.blockPosition(), arcanum.warp.Lapse.pocket(sp));
            } else {
                if (arcanum.warp.Lapse.dreaming(sp)) {
                    var d = sp.getData(arcanum.core.Reg.WARP_DREAM.get());
                    sp.setData(arcanum.core.Reg.WARP_DREAM.get(), new arcanum.warp.Lapse.Dream(d.back(), d.yaw(), d.pitch(), sp.serverLevel().getGameTime()));
                    arcanum.warp.Lapse.tick(sp);
                }
                ArcanumMod.LOG.info("Arcanum debug: lapse woke {} in {} at {} (was {})", !arcanum.warp.Lapse.dreaming(sp),
                        sp.level().dimension().location(), sp.blockPosition(), lapseFrom);
            }
        });
    }

    /** Открыть изученную запись, на странице которой есть чужая пометка (после Зова). */
    private static void openAlienPage(Minecraft mc) {
        var k = ClientHooks.knowledge;
        if (k == null || mc.level == null) return;
        for (var e : arcanum.research.ResearchManager.entries(mc.level).values()) {
            if (!k.isDone(e.id())) continue;
            for (var stage : e.stages()) for (var page : stage.pages()) {
                if (page.type() == arcanum.research.ResearchEntry.PageType.TEXT && arcanum.warp.logic.WarpMath.alienMark(page.id().toString()) >= 0) {
                    ArcanumMod.LOG.info("Arcanum debug: alien mark on {} page {}", e.id(), page.id());
                    mc.setScreen(JournalScreen.demo(e.tab(), e.id()));
                    return;
                }
            }
        }
    }

    /**
     * Сцена «Утилиты»: 0 — площадка на y=240 ночью, две Эфирные лампы, в руке посох Звёздного серебра, в инвентаре
     * Амулет запаса, Кольцо, Карта и мешок; 1 — Карта Видений читает ближайший Порог (в лог); 2 — открыт мешок.
     */
    private static void utilityStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(18000);
                var base = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
                for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                    level.setBlockAndUpdate(base.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                level.setBlockAndUpdate(base.offset(-3, 1, 3), arcanum.core.Reg.ETHER_LAMP.get().defaultBlockState());
                level.setBlockAndUpdate(base.offset(3, 1, 3), arcanum.core.Reg.ETHER_LAMP.get().defaultBlockState());
                sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() - 3.5, 0f, 25f);
                sp.getInventory().clearContent();
                sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.STARSILVER,
                        arcanum.staff.StaffParts.Cap.GOLD, arcanum.staff.StaffParts.BALANCED, 60f));
                for (var item : new net.minecraft.world.item.Item[]{arcanum.core.Reg.RESERVE_AMULET.get(), arcanum.core.Reg.STEP_RING.get(),
                        arcanum.core.Reg.VISION_MAP.get(), arcanum.core.Reg.BOTTOMLESS_BAG.get(), arcanum.core.Reg.ETHER_LAMP_ITEM.get()}) {
                    sp.getInventory().add(new net.minecraft.world.item.ItemStack(item));
                }
                arcanum.warp.Warp.of(sp).temporary = Math.max(6, arcanum.warp.Warp.of(sp).temporary);
                ArcanumMod.LOG.info("Arcanum debug: utilities lamp near {} far {}", arcanum.gear.Utilities.nearLamp(level, base.offset(0, 1, 0)),
                        arcanum.gear.Utilities.nearLamp(level, base.offset(40, 1, 0)));
            } else if (step == 1) {
                var found = arcanum.gear.Utilities.read(sp);
                var staff = sp.getMainHandItem();
                ArcanumMod.LOG.info("Arcanum debug: utilities map {} staff capacity {}", found,
                        arcanum.staff.StaffItem.data(staff).capacity());
            } else {
                arcanum.gear.Utilities.bag(sp).setItem(13, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
                boolean opened = arcanum.gear.Utilities.open(sp);
                ArcanumMod.LOG.info("Arcanum debug: utilities bag opened {} staff ether {}", opened, arcanum.staff.StaffItem.data(sp.getMainHandItem()).ether());
            }
        });
    }

    private static net.minecraft.core.BlockPos placeAt;

    /**
     * Шаг обхода мест силы: сначала ближайшее место этого вида через генератор (как /locate) и зритель над ним;
     * потом (verify) — где в нём ключевой блок; в обсерваторию и склеп зритель ныряет внутрь.
     */
    private static void placeStep(Minecraft mc, arcanum.world.PlacesOfPower.Kind kind, boolean verify) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 2400, 0, false, false));
            level.setDayTime(6000);
            if (!verify) {
                var reg = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
                var holder = reg.getHolderOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE, ArcanumMod.rl(kind.id)));
                var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, net.minecraft.core.HolderSet.direct(holder),
                        net.minecraft.core.BlockPos.ZERO, 100, false);
                placeAt = found == null ? null : found.getFirst();
                ArcanumMod.LOG.info("Arcanum debug: place {} at {}", kind.id, placeAt);
                if (placeAt == null) return;
                sp.teleportTo(level, placeAt.getX() + 0.5, 150, placeAt.getZ() + 12.5, 180f, 40f);
                return;
            }
            if (placeAt == null) return;
            net.minecraft.world.level.block.Block key = switch (kind) {
                case HUT -> arcanum.core.Reg.CRUCIBLE.get();
                case CIRCLE -> arcanum.core.Reg.NODE_STONE.get();
                case OBSERVATORY -> net.minecraft.world.level.block.Blocks.LIGHTNING_ROD;
                case CRYPT -> arcanum.core.Reg.MAD_LECTERN.get();
                case GATE -> arcanum.core.Reg.GATE.get();
            };
            net.minecraft.core.BlockPos hit = null;
            int far = kind == arcanum.world.PlacesOfPower.Kind.CRYPT ? 48 : 16; // зал Склепа — в стороне от входа
            for (var p : net.minecraft.core.BlockPos.betweenClosed(placeAt.getX() - far, level.getMinBuildHeight(), placeAt.getZ() - far,
                    placeAt.getX() + far, level.getMaxBuildHeight() - 1, placeAt.getZ() + far)) {
                if (level.getBlockState(p).is(key)) {
                    hit = p.immutable();
                    break;
                }
            }
            int nodes = level.getEntitiesOfClass(arcanum.aura.AuraNode.class, new net.minecraft.world.phys.AABB(placeAt).inflate(16, 256, 16)).size();
            String biome = level.getBiome(placeAt).unwrapKey().map(k -> k.location().toString()).orElse("?");
            ArcanumMod.LOG.info("Arcanum debug: place {} key {} at {} biome {} nodes {}", kind.id, key.getDescriptionId(), hit, biome, nodes);
            if (hit == null) return;
            switch (kind) {
                case OBSERVATORY -> sp.teleportTo(level, hit.getX() + 0.5, hit.getY() + 2, hit.getZ() + 3.5, 180f, 25f);
                case CRYPT -> sp.teleportTo(level, hit.getX() + 0.5, hit.getY() + 1.5, hit.getZ() + 4.5, 180f, 15f);
                default -> sp.teleportTo(level, hit.getX() + 2.5, hit.getY() + 9, hit.getZ() + 11.5, 170f, 38f);
            }
        });
    }

    /** Игрок знает все эссенции, кроме Скверны и Чужого (их рисуют серым «?»), и прошёл записи с рецептами тигля. */
    private static final String[] BESTIARY_ENTRIES = {"underside/threshold", "underside/mother_of_slime", "underside/silent_choir",
            "underside/world_weaver", "golems/golemancy"};

    private static final String[] RECIPE_ENTRIES = {"artifacts/staff", "basics/weaving", "forbidden/void_matter", "underside/underside_key"};

    static void iconsKnowledge(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var k = arcanum.research.PlayerKnowledge.of(sp);
            for (String id : arcanum.essence.EssenceArt.ORDER) {
                var rl = ArcanumMod.rl(id);
                if (id.equals("corruptio") || id.equals("alienum")) k.knownEssences.remove(rl);
                else k.knownEssences.add(rl);
            }
            arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl("alchemy/essence_crystals"));
            arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl("alchemy/transmutation"));
            arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl("basics/corrupted_mobs"));
            for (String id : BESTIARY_ENTRIES) arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl(id));
            for (String id : RECIPE_ENTRIES) arcanum.research.ResearchLogic.grant(sp, ArcanumMod.rl(id));
            arcanum.core.Net.syncKnowledge(sp);
        });
    }

    /** Лист знаков: слева на пергаменте — фишки рецепта всех 42 эссенций, справа — подсказка монокля. */
    private static final class IconSheet extends net.minecraft.client.gui.screens.Screen {
        IconSheet() {
            super(net.minecraft.network.chat.Component.literal("icons"));
        }

        @Override
        public void render(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY, float partial) {
            var k = ClientHooks.knowledge;
            int x0 = 10, y0 = 10, colW = 44, rowH = 12;
            g.fill(x0 - 4, y0 - 4, x0 + 6 * colW + 2, y0 + 8 * rowH + 2, 0xFFE8DCC0);
            var order = arcanum.essence.EssenceArt.ORDER;
            for (int i = 0; i < order.size(); i++) {
                EssenceChips.draw(g, font, ArcanumMod.rl(order.get(i)), i + 1, x0 + (i % 6) * colW, y0 + 1 + (i / 6) * rowH, k, 0xFF3B2F20);
            }
            // Те же знаки в 2× — так видна форма каждого.
            int bx = x0, by = y0 + 8 * rowH + 10;
            g.fill(bx - 4, by - 4, bx + 14 * 20, by + 4 * 22, 0xFFE8DCC0);
            for (int i = 0; i <= arcanum.essence.EssenceArt.UNKNOWN; i++) {
                g.pose().pushPose();
                g.pose().translate(bx + (i % 14) * 20, by + (i / 14) * 22, 0);
                g.pose().scale(2f, 2f, 1f);
                EssenceIcons.draw(g, i < order.size() ? ArcanumMod.rl(order.get(i)) : null, 0, 0);
                g.pose().popPose();
            }
            java.util.List<net.minecraft.network.chat.Component> tip = new java.util.ArrayList<>();
            for (String id : java.util.List.of("ignis", "aqua", "umbra", "mors", "magia", "metallum", "corruptio", "alienum"))
                tip.add(MonocleHud.essenceLine(minecraft, k, ArcanumMod.rl(id), 3));
            g.renderComponentTooltip(font, tip, x0 + 6 * colW + 16, y0 + 60);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    private static net.minecraft.core.BlockPos modelsBase;
    private static final java.util.List<net.minecraft.core.BlockPos> modelsSpots = new java.util.ArrayList<>();
    private static int modelsCount;
    private static net.minecraft.core.BlockPos modelsWall;

    /**
     * Модели блоков (веха «Арт»): три ряда блоков на платформе в небе. Шаг 0 строит ряды и ставит зрителя спереди,
     * 1 — сверху сбоку, 2+i — вплотную к i-му месту из modelsSpots.
     */
    private static void modelsStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(6000);
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                modelsBase = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
                for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(modelsBase).inflate(24, 12, 24),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) e.discard();
                for (int dx = -12; dx <= 12; dx++) for (int dz = -10; dz <= 13; dz++) {
                    level.setBlockAndUpdate(modelsBase.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(modelsBase.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                modelsSpots.clear();
                // Ряд 1: устройства тиров 0–1.
                java.util.List<net.minecraft.world.level.block.state.BlockState> row = java.util.List.of(
                        arcanum.core.Reg.CRUCIBLE.get().defaultBlockState(),
                        arcanum.core.Reg.CRUCIBLE.get().defaultBlockState().setValue(arcanum.content.CrucibleBlock.LEVEL, 3),
                        arcanum.core.Reg.RUNIC_WORKBENCH.get().defaultBlockState(),
                        arcanum.core.Reg.AURAL_STAND.get().defaultBlockState(),
                        arcanum.core.Reg.PEDESTAL.get().defaultBlockState(),
                        arcanum.core.Reg.RITUAL_MATRIX.get().defaultBlockState(),
                        arcanum.core.Reg.RESEARCH_TABLE.get().defaultBlockState());
                for (int i = 0; i < row.size(); i++) {
                    var pos = modelsBase.offset(-row.size() + 1 + i * 2, 1, 0);
                    level.setBlockAndUpdate(pos, row.get(i));
                    if (row.get(i).hasProperty(arcanum.content.WideTable.SIDE)) arcanum.content.WideTable.placeSide(level, pos, row.get(i));
                    modelsSpots.add(pos);
                    if (level.getBlockEntity(pos) instanceof arcanum.content.CrucibleBlockEntity c && i == 1) c.init(1000, null);
                    if (level.getBlockEntity(pos) instanceof arcanum.staff.AuralStandBlockEntity s)
                        s.setStaff(arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.values()[1], arcanum.staff.StaffParts.Cap.values()[1],
                                arcanum.staff.StaffParts.BALANCED, 50f));
                    if (level.getBlockEntity(pos) instanceof arcanum.ritual.PedestalBlockEntity p)
                        p.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
                }
                // Ряд 2: дистилляция и логистика.
                var r2 = modelsBase.offset(-9, 1, 4);
                level.setBlockAndUpdate(r2, arcanum.core.Reg.DISTILLER.get().defaultBlockState());
                level.setBlockAndUpdate(r2.above(), arcanum.core.Reg.FILTER_COLUMN.get().defaultBlockState());
                modelsSpots.add(r2);
                level.setBlockAndUpdate(r2.east(2), arcanum.core.Reg.FILTER_COLUMN.get().defaultBlockState()
                        .setValue(arcanum.logistics.FilterColumnBlock.CLOGGED, true));
                modelsSpots.add(r2.east(2));
                var line = r2.east(4);
                net.minecraft.world.level.block.Block[] chain = {arcanum.core.Reg.ESSENCE_JAR.get(), arcanum.core.Reg.TUBE.get(),
                        arcanum.core.Reg.VALVE.get(), arcanum.core.Reg.FILTER_TUBE.get(), arcanum.core.Reg.ESSENCE_JAR.get()};
                for (int i = 0; i < chain.length; i++) level.setBlockAndUpdate(line.east(i), chain[i].defaultBlockState());
                for (int i = 0; i < chain.length; i++) {
                    var p = line.east(i);
                    level.setBlockAndUpdate(p, net.minecraft.world.level.block.Block.updateFromNeighbourShapes(level.getBlockState(p), level, p));
                }
                if (level.getBlockEntity(line) instanceof arcanum.logistics.EssenceJarBlockEntity j)
                    j.setData(new arcanum.logistics.JarData(java.util.Optional.of(ArcanumMod.rl("aqua")), 150, java.util.Optional.empty()));
                if (level.getBlockEntity(line.east(4)) instanceof arcanum.logistics.EssenceJarBlockEntity j)
                    j.setData(new arcanum.logistics.JarData(java.util.Optional.of(ArcanumMod.rl("ignis")), 60, java.util.Optional.empty()));
                modelsSpots.add(line.east(1));
                modelsSpots.add(line.east(3));
                level.setBlockAndUpdate(line.east(6), arcanum.core.Reg.PUMP.get().defaultBlockState());
                modelsSpots.add(line.east(6));
                level.setBlockAndUpdate(line.east(8), arcanum.core.Reg.SIPHON.get().defaultBlockState());
                modelsSpots.add(line.east(8));
                // Ряд 2, продолжение: устройства тиров 2–3.
                net.minecraft.world.level.block.Block[] more = {arcanum.core.Reg.FOCUS_FORGE.get(), arcanum.core.Reg.ETHER_LAMP.get(),
                        arcanum.core.Reg.PURITY_WARD.get(), arcanum.core.Reg.ABSORBER_TOTEM.get()};
                for (int i = 0; i < more.length; i++) {
                    var p = modelsBase.offset(-9 + i * 2, 1, -4);
                    level.setBlockAndUpdate(p, more[i].defaultBlockState());
                    modelsSpots.add(p);
                }
                level.setBlockAndUpdate(modelsBase.offset(-1, 1, -4), arcanum.core.Reg.ABSORBER_TOTEM.get().defaultBlockState()
                        .setValue(arcanum.ward.AbsorberTotemBlock.FULL, true));
                modelsSpots.add(modelsBase.offset(-1, 1, -4));
                // Броня на стойках: Эфирная сталь и Пустота.
                for (int i = 0; i < 2; i++) {
                    var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
                    if (stand == null) continue;
                    var p = modelsBase.offset(3 + i * 2, 1, -4);
                    stand.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 180f, 0f);
                    (i == 0 ? arcanum.core.Reg.ETHER_STEEL_ARMOR_ITEMS : arcanum.core.Reg.VOID_ARMOR_ITEMS).forEach((type, item) ->
                            stand.setItemSlot(type.getSlot(), new net.minecraft.world.item.ItemStack(item.get())));
                    stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(
                            i == 0 ? arcanum.core.Reg.ETHER_STEEL_SWORD.get() : arcanum.core.Reg.VOID_SWORD.get()));
                    stand.setShowArms(true);
                    level.addFreshEntity(stand);
                    modelsSpots.add(p);
                }
                // Стена из блоков мира (часть 3): по два в высоту, чтобы видеть стык текстур.
                net.minecraft.world.level.block.Block[] wall = {arcanum.core.Reg.SILVERWOOD_LOG.get(), arcanum.core.Reg.STRIPPED_SILVERWOOD_LOG.get(),
                        arcanum.core.Reg.SILVERWOOD_PLANKS.get(), arcanum.core.Reg.SILVERWOOD_LEAVES.get(), arcanum.core.Reg.CORRUPTED_GRASS.get(),
                        arcanum.core.Reg.CORRUPTED_LOG.get(), arcanum.core.Reg.CORRUPTED_LEAVES.get(), arcanum.core.Reg.SALT_ORE.get(),
                        arcanum.core.Reg.DEEPSLATE_SALT_ORE.get(), arcanum.core.Reg.STAR_ORE.get(), arcanum.core.Reg.MERCURY_STONE.get(),
                        arcanum.core.Reg.UNDERSIDE_STONE.get(), arcanum.core.Reg.UNDERSIDE_MOSS.get(), arcanum.core.Reg.ETHER_STONE.get(),
                        arcanum.core.Reg.NODE_STONE.get()};
                for (int i = 0; i < wall.length; i++) {
                    var p = modelsBase.offset(7 - i, 1, 12);
                    level.setBlockAndUpdate(p, wall[i].defaultBlockState());
                    level.setBlockAndUpdate(p.above(), wall[i].defaultBlockState());
                }
                level.setBlockAndUpdate(modelsBase.offset(-9, 1, 12), arcanum.core.Reg.CORRUPTED_OOZE.get().defaultBlockState());
                modelsWall = modelsBase.offset(0, 1, 12);
                // Зеркало Изнанки и оболочка голема (п. 4.42).
                level.setBlockAndUpdate(modelsBase.offset(1, 1, -4), arcanum.core.Reg.MIRROR.get().defaultBlockState());
                modelsSpots.add(modelsBase.offset(1, 1, -4));
                level.setBlockAndUpdate(modelsBase.offset(-11, 1, -4), arcanum.core.Reg.GOLEM_SHELLS.get(arcanum.golem.GolemMaterial.IRON).get().defaultBlockState());
                modelsSpots.add(modelsBase.offset(-11, 1, -4));
                // Устройства Изнанки (п. 4.42): Сердце лабиринта спящее и пробуждённое, пьедестал замка.
                var heartState = arcanum.core.Reg.LABYRINTH_HEART.get().defaultBlockState();
                level.setBlockAndUpdate(modelsBase.offset(7, 1, -4), heartState);
                modelsSpots.add(modelsBase.offset(7, 1, -4));
                for (var prop : heartState.getProperties())
                    if (prop.getName().equals("phase")) level.setBlockAndUpdate(modelsBase.offset(9, 1, -4),
                            heartState.cycle(prop));
                modelsSpots.add(modelsBase.offset(9, 1, -4));
                level.setBlockAndUpdate(modelsBase.offset(11, 1, -4), arcanum.core.Reg.LOCK_PEDESTAL.get().defaultBlockState());
                modelsSpots.add(modelsBase.offset(11, 1, -4));
                // Банки из Blender (п. 4.44) с разными эссенциями и уровнями — проверка оттенка и стекла.
                String[] jarEss = {"ignis", "aqua", "herba"};
                for (int i = 0; i < 3; i++) {
                    var p = modelsBase.offset(-3 + i * 2, 1, -7);
                    level.setBlockAndUpdate(p, arcanum.core.Reg.ESSENCE_JAR.get().defaultBlockState());
                    if (level.getBlockEntity(p) instanceof arcanum.logistics.EssenceJarBlockEntity jar)
                        jar.insert(ArcanumMod.rl(jarEss[i]), arcanum.logistics.logic.JarMath.CAPACITY * (i + 1) / 3, false);
                    modelsSpots.add(p);
                }
                // Сундук потерь и светоч зеркального зала (п. 4.43), светоч смотрит на камеру.
                level.setBlockAndUpdate(modelsBase.offset(13, 1, -4), arcanum.core.Reg.LOSS_CHEST.get().defaultBlockState());
                modelsSpots.add(modelsBase.offset(13, 1, -4));
                level.setBlockAndUpdate(modelsBase.offset(15, 1, -4), arcanum.core.Reg.BEAM_EMITTER.get().defaultBlockState()
                        .setValue(arcanum.underside.BeamEmitterBlock.FACING, net.minecraft.core.Direction.NORTH));
                modelsSpots.add(modelsBase.offset(15, 1, -4));
                // Ряд 3: кластеры Шардита.
                int k = 0;
                for (var block : arcanum.core.Reg.SHARDITE.values()) {
                    var p = modelsBase.offset(-5 + k * 2, 1, 8);
                    level.setBlockAndUpdate(p, block.get().defaultBlockState());
                    if (k % 2 == 0) modelsSpots.add(p);
                    k++;
                }
                modelsCount = modelsSpots.size();
                sp.teleportTo(level, modelsBase.getX() + 0.5, modelsBase.getY() + 3.2, modelsBase.getZ() - 8.5, 0f, 16f);
                return;
            }
            if (step == 1) {
                sp.teleportTo(level, modelsBase.getX() + 12.5, modelsBase.getY() + 7.5, modelsBase.getZ() - 6.5, 50f, 32f);
                return;
            }
            if (step == 99) {
                sp.teleportTo(level, modelsWall.getX() + 0.5, modelsWall.getY() + 1.4, modelsWall.getZ() + 7.5, 180f, 6f);
                return;
            }
            var pos = modelsSpots.get(step - 2);
            sp.teleportTo(level, pos.getX() + 1.85, pos.getY() + 1.55, pos.getZ() - 1.35, 52f, 33f);
        });
    }

    /** Выживание, надетые Монокль, амулет и кольцо; в рюкзаке — ещё аксессуары и шлем (п. 4.63). */
    static void accessoriesSetup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        mc.options.hideGui = false;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            sp.getInventory().clearContent();
            var acc = arcanum.accessory.Accessories.of(sp);
            acc.setStackInSlot(0, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
            acc.setStackInSlot(1, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.SILENT_AMULET.get()));
            acc.setStackInSlot(2, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.STEP_RING.get()));
            acc.setStackInSlot(3, net.minecraft.world.item.ItemStack.EMPTY);
            sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
                    new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_ARMOR_ITEMS.get(net.minecraft.world.item.ArmorItem.Type.HELMET).get()));
            sp.getInventory().setItem(9, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.RESERVE_AMULET.get()));
            sp.getInventory().setItem(10, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.CROWN_OF_SILENCE.get()));
            sp.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_SWORD.get()));
        });
    }

    /** Все предметы мода сеткой, как в инвентаре (веха «Арт»): страница page по 96 штук, масштаб 1.5. */
    private static final class ItemSheet extends net.minecraft.client.gui.screens.Screen {
        private final int page;

        ItemSheet(int page) {
            super(net.minecraft.network.chat.Component.literal("items"));
            this.page = page;
        }

        @Override
        public void render(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY, float partial) {
            g.fill(0, 0, width, height, 0xFF8B8B8B);
            var items = net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
                    .filter(i -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).getNamespace().equals(ArcanumMod.ID)).toList();
            int cols = 16, per = 96;
            if (page == 3) {
                showcase(g);
                return;
            }
            g.pose().pushPose();
            g.pose().scale(1.5f, 1.5f, 1f);
            for (int n = page * per; n < Math.min(items.size(), (page + 1) * per); n++) {
                int k = n - page * per;
                g.renderItem(new net.minecraft.world.item.ItemStack(items.get(n)), 6 + (k % cols) * 18, 6 + (k / cols) * 18);
            }
            g.pose().popPose();
        }

        /** Значки из 3D-моделей и анимированные (п. 4.56): посохи с разными эссенциями, оружие, броня, кристаллы. */
        private void showcase(net.minecraft.client.gui.GuiGraphics g) {
            var S = arcanum.staff.StaffParts.Shaft.values();
            var C = arcanum.staff.StaffParts.Cap.values();
            String[] cores = {"ignis", "aqua", "terra", "ventus", "ordo", "chaos", "gelum"};
            java.util.List<net.minecraft.world.item.ItemStack> list = new java.util.ArrayList<>();
            for (int i = 0; i < S.length; i++) list.add(arcanum.staff.StaffItem.assemble(S[i], C[i % C.length], "arcanum:" + cores[i], 50f));
            for (int i = 0; i < C.length; i++) list.add(arcanum.staff.StaffItem.assemble(S[(i + 2) % S.length], C[i], "arcanum:" + cores[(i + 3) % cores.length], 50f));
            for (var it : java.util.List.of(arcanum.core.Reg.ETHER_STEEL_SWORD, arcanum.core.Reg.ETHER_STEEL_PICKAXE, arcanum.core.Reg.ETHER_STEEL_AXE,
                    arcanum.core.Reg.ETHER_STEEL_SHOVEL, arcanum.core.Reg.VOID_SWORD, arcanum.core.Reg.VOID_PICKAXE, arcanum.core.Reg.VOID_AXE,
                    arcanum.core.Reg.VOID_SHOVEL)) list.add(new net.minecraft.world.item.ItemStack(it.get()));
            for (var it : arcanum.core.Reg.ETHER_STEEL_ARMOR_ITEMS.values()) list.add(new net.minecraft.world.item.ItemStack(it.get()));
            for (var it : arcanum.core.Reg.VOID_ARMOR_ITEMS.values()) list.add(new net.minecraft.world.item.ItemStack(it.get()));
            for (String id : new String[]{"aqua_shard", "ignis_shard", "essence_crystal", "star_fragment", "crown_of_silence",
                    "sigil_spark", "alchemist_core", "ether_steel_ingot", "void_matter_ingot", "threshold_heart", "world_thread", "monocle"}) {
                list.add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ArcanumMod.rl(id))));
            }
            // п. 4.62: кристаллы с меткой своей эссенции и детали посоха
            for (String id : new String[]{"ignis", "aqua", "terra", "ventus", "ordo", "chaos", "vita", "umbra", "mors", "magia", "metallum", "mens"})
                list.add(arcanum.content.EssenceCrystalItem.of(ArcanumMod.rl(id)));
            for (String id : new String[]{"oak_shaft", "bone_shaft", "silverwood_shaft", "starsilver_shaft", "ether_steel_shaft", "void_shaft",
                    "weaver_shaft", "copper_cap", "gold_cap", "starsilver_cap", "ether_steel_cap", "silent_cap"})
                list.add(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ArcanumMod.rl(id))));
            g.pose().pushPose();
            g.pose().scale(3f, 3f, 1f);
            for (int n = 0; n < list.size(); n++) g.renderItem(list.get(n), 4 + (n % 12) * 18, 4 + (n / 12) * 18);
            g.pose().popPose();
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    private static net.minecraft.core.BlockPos staffBase;

    /**
     * Посох и Монокль в 3D (веха «Арт», часть 4). 0 — четыре стойки с посохами (варианты поворота в руке), ауральная
     * стойка, посох на земле, стойка в Монокле; 1 — вид по диагонали; 2 — Монокль вплотную; 3 — посох в руке от первого лица.
     */
    private static void staffStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(6000);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true); // иначе зомби в Монокле исчезнет сразу
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                staffBase = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ() + 40);
                for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(staffBase).inflate(16, 8, 16),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) e.discard();
                for (int dx = -9; dx <= 9; dx++) for (int dz = -8; dz <= 8; dz++) {
                    level.setBlockAndUpdate(staffBase.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(staffBase.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                var caps = arcanum.staff.StaffParts.Cap.values();
                var shafts = arcanum.staff.StaffParts.Shaft.values();
                // Все семь древков, у каждого своё навершие (п. 4.46): видно все силуэты сразу.
                for (int i = 0; i < shafts.length; i++) {
                    var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
                    if (stand == null) continue;
                    stand.moveTo(staffBase.getX() - 8.5 + i * 2.5, staffBase.getY() + 1, staffBase.getZ() + 0.5, 180f, 0f);
                    stand.setShowArms(true);
                    stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, arcanum.staff.StaffItem.assemble(
                            shafts[i], caps[i % caps.length], arcanum.staff.StaffParts.BALANCED, 50f));
                    level.addFreshEntity(stand);
                }
                var standPos = staffBase.offset(-7, 1, 0);
                level.setBlockAndUpdate(standPos, arcanum.core.Reg.AURAL_STAND.get().defaultBlockState());
                if (level.getBlockEntity(standPos) instanceof arcanum.staff.AuralStandBlockEntity s)
                    s.setStaff(arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.WEAVER, arcanum.staff.StaffParts.Cap.GOLD,
                            arcanum.staff.StaffParts.BALANCED, 500f));
                var drop = new net.minecraft.world.entity.item.ItemEntity(level, staffBase.getX() + 7.5, staffBase.getY() + 1.1, staffBase.getZ() + 0.5,
                        arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.VOID, arcanum.staff.StaffParts.Cap.SILENT,
                                arcanum.staff.StaffParts.BALANCED, 50f));
                drop.setNeverPickUp();
                drop.setUnlimitedLifetime();
                drop.setDeltaMovement(0, 0, 0);
                level.addFreshEntity(drop);
                var head = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
                if (head != null) {
                    head.setNoAi(true);
                    head.setPersistenceRequired();
                    head.moveTo(staffBase.getX() + 0.5, staffBase.getY() + 1, staffBase.getZ() + 5.5, 180f, 0f);
                    head.setYHeadRot(180f);
                    head.setYBodyRot(180f);
                    head.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
                    level.addFreshEntity(head);
                }
                sp.teleportTo(level, staffBase.getX() + 0.5, staffBase.getY() + 2.2, staffBase.getZ() - 5.5, 0f, 8f);
                return;
            }
            if (step == 1) {
                sp.teleportTo(level, staffBase.getX() + 7.5, staffBase.getY() + 2.6, staffBase.getZ() - 4.5, 55f, 14f);
                return;
            }
            if (step == 2) {
                sp.teleportTo(level, staffBase.getX() + 0.5, staffBase.getY() + 1.1, staffBase.getZ() + 4.3, 0f, 0f);
                return;
            }
            // 3+i — от первого лица с посохом Дуб + i-е навершие.
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var S = arcanum.staff.StaffParts.Shaft.class;
            arcanum.staff.StaffParts.Shaft[] fs = {arcanum.staff.StaffParts.Shaft.BONE, arcanum.staff.StaffParts.Shaft.ETHER_STEEL,
                    arcanum.staff.StaffParts.Shaft.VOID, arcanum.staff.StaffParts.Shaft.WEAVER};
            arcanum.staff.StaffParts.Cap[] fc = {arcanum.staff.StaffParts.Cap.GOLD, arcanum.staff.StaffParts.Cap.ETHER_STEEL,
                    arcanum.staff.StaffParts.Cap.SILENT, arcanum.staff.StaffParts.Cap.STARSILVER};
            sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, arcanum.staff.StaffItem.assemble(fs[step - 3],
                    fc[step - 3], arcanum.staff.StaffParts.BALANCED, 200f));
            sp.teleportTo(level, staffBase.getX() + 0.5, staffBase.getY() + 1, staffBase.getZ() - 6.5, 0f, 10f);
        });
    }

    private static net.minecraft.core.BlockPos gearBase;

    private static net.minecraft.world.item.Item[] gearItems() {
        var R = arcanum.core.Reg.class;
        return new net.minecraft.world.item.Item[]{arcanum.core.Reg.ETHER_STEEL_SWORD.get(), arcanum.core.Reg.ETHER_STEEL_PICKAXE.get(),
                arcanum.core.Reg.ETHER_STEEL_AXE.get(), arcanum.core.Reg.ETHER_STEEL_SHOVEL.get(), arcanum.core.Reg.VOID_SWORD.get(),
                arcanum.core.Reg.VOID_PICKAXE.get(), arcanum.core.Reg.VOID_AXE.get(), arcanum.core.Reg.VOID_SHOVEL.get()};
    }

    /** Сцена «gear»: 0 — площадка, 8 стоек (ряд Эфирной стали в её латах, ряд Пустоты в своих), меч на земле;
     *  1 — вид сбоку, 2 — со спины; 3+i — от первого лица с i-м предметом (меч, кирка, топор, лопата, меч Пустоты). */
    private static void gearStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            var items = gearItems();
            if (step == 0) {
                level.setDayTime(6000);
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                gearBase = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ() - 40);
                for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(gearBase).inflate(16, 8, 16),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) e.discard();
                for (int dx = -9; dx <= 9; dx++) for (int dz = -8; dz <= 8; dz++) {
                    level.setBlockAndUpdate(gearBase.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(gearBase.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                for (int i = 0; i < 8; i++) {
                    var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
                    if (stand == null) continue;
                    stand.moveTo(gearBase.getX() - 4.5 + (i % 4) * 3, gearBase.getY() + 1, gearBase.getZ() + 0.5 + (i / 4) * 3.5, 180f, 0f);
                    stand.setShowArms(true);
                    stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(items[i]));
                    (i < 4 ? arcanum.core.Reg.ETHER_STEEL_ARMOR_ITEMS : arcanum.core.Reg.VOID_ARMOR_ITEMS).forEach((type, item) ->
                            stand.setItemSlot(type.getSlot(), new net.minecraft.world.item.ItemStack(item.get())));
                    level.addFreshEntity(stand);
                }
                var drop = new net.minecraft.world.entity.item.ItemEntity(level, gearBase.getX() + 7.5, gearBase.getY() + 1.1, gearBase.getZ() + 0.5,
                        new net.minecraft.world.item.ItemStack(items[0]));
                drop.setNeverPickUp();
                drop.setUnlimitedLifetime();
                drop.setDeltaMovement(0, 0, 0);
                level.addFreshEntity(drop);
                sp.teleportTo(level, gearBase.getX() + 0.5, gearBase.getY() + 2.4, gearBase.getZ() - 5.0, 0f, 12f);
                return;
            }
            if (step == 1) {
                sp.teleportTo(level, gearBase.getX() + 7.0, gearBase.getY() + 2.4, gearBase.getZ() - 3.0, 50f, 12f);
                return;
            }
            if (step == 2) {
                sp.teleportTo(level, gearBase.getX() + 0.5, gearBase.getY() + 2.4, gearBase.getZ() + 9.0, 180f, 12f);
                return;
            }
            if (step >= 8) {
                // 8, 9 — Эфирная сталь спереди и сзади; 10, 11 — Пустота (стойки 1 и 5)
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                int i = step < 10 ? 1 : 5;
                double sx = gearBase.getX() - 4.5 + (i % 4) * 3, sz = gearBase.getZ() + 0.5 + (i / 4) * 3.5;
                boolean back = step % 2 == 1;
                sp.teleportTo(level, sx, gearBase.getY() + 2.0, sz + (back ? 2.4 : -2.4), back ? 180f : 0f, 14f);
                return;
            }
            if (step == 3) {
                sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                for (int k = 0; k < 5; k++) sp.getInventory().setItem(k, new net.minecraft.world.item.ItemStack(items[k]));
                sp.teleportTo(level, gearBase.getX() + 0.5, gearBase.getY() + 1, gearBase.getZ() - 7.5, 0f, 10f);
            }
        });
        // Выбранный слот — на стороне клиента (в творческом режиме инвентарь ведёт клиент).
        if (step >= 3 && step < 8) mc.player.getInventory().selected = step - 3;
    }

    private static net.minecraft.core.BlockPos bestiaryBase;
    private static final java.util.List<double[]> bestiarySpots = new java.util.ArrayList<>();

    /** Бестиарий (веха «Арт», часть 5): все мобы мода в ряд без ИИ; 0 — построить, 1 — общий вид, 2+i — i-й вплотную. */
    private static void bestiaryStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(6000);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
                bestiaryBase = net.minecraft.core.BlockPos.containing(sp.getX() - 64, 240, sp.getZ() + 40);
                for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(bestiaryBase).inflate(40, 12, 16),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) e.discard();
                for (int dx = -36; dx <= 36; dx++) for (int dz = -8; dz <= 8; dz++) {
                    level.setBlockAndUpdate(bestiaryBase.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(bestiaryBase.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                bestiarySpots.clear();
                java.util.List<net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>> types = java.util.List.of(
                        arcanum.core.Reg.GOLEM.get(), arcanum.core.Reg.THRESHOLD_SENTINEL.get(), arcanum.core.Reg.THRESHOLD_GUARDIAN.get(),
                        arcanum.core.Reg.CORRUPTED_BEAST.get(), arcanum.core.Reg.WHISPERER.get(), arcanum.core.Reg.TUMOR.get(),
                        arcanum.core.Reg.CREEPING_SLIME.get(), arcanum.core.Reg.MOTHER_OF_SLIME.get(), arcanum.core.Reg.SLIME_DAUGHTER.get(),
                        arcanum.core.Reg.CHOIR_SINGER.get(),
                        arcanum.core.Reg.WORLD_WEAVER.get());
                double x = bestiaryBase.getX() - 30;
                for (var type : types) {
                    var mob = type.create(level);
                    if (mob == null) continue;
                    double w = Math.max(2.5, mob.getBbWidth() * 2.5);
                    if (mob instanceof net.minecraft.world.entity.monster.Slime s) {
                        s.setSize(2, true);
                        w = 4;
                    }
                    x += w / 2;
                    mob.moveTo(x, bestiaryBase.getY() + 1, bestiaryBase.getZ() + 0.5, 180f, 0f);
                    mob.setNoAi(true);
                    mob.setPersistenceRequired();
                    mob.setYHeadRot(180f);
                    mob.setYBodyRot(180f);
                    if (mob instanceof arcanum.golem.GolemEntity g)
                        g.setup(arcanum.golem.GolemMaterial.IRON, arcanum.golem.GolemCore.values()[0], null, bestiaryBase.above());
                    // Шепчущий растворяется днём под открытым небом — ему крыша.
                    if (mob instanceof arcanum.mob.Whisperer)
                        for (int rx = -1; rx <= 1; rx++) for (int rz = -1; rz <= 1; rz++)
                            level.setBlockAndUpdate(net.minecraft.core.BlockPos.containing(x + rx, bestiaryBase.getY() + 6, bestiaryBase.getZ() + rz),
                                    net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                    level.addFreshEntity(mob);
                    bestiarySpots.add(new double[]{x, mob.getBbHeight()});
                    x += w / 2 + 1;
                }
                sp.teleportTo(level, bestiaryBase.getX() + 0.5, bestiaryBase.getY() + 6, bestiaryBase.getZ() - 22, 0f, 10f);
                return;
            }
            if (step == 1) {
                sp.teleportTo(level, bestiaryBase.getX() + 0.5, bestiaryBase.getY() + 6, bestiaryBase.getZ() - 22, 0f, 10f);
                return;
            }
            double[] s = bestiarySpots.get(step - 2);
            double h = s[1], d = 1.6 + h * 1.1;
            sp.teleportTo(level, s[0] + d * 0.5, bestiaryBase.getY() + 1 + h * 0.65, bestiaryBase.getZ() + 0.5 - d, 25f, 12f);
        });
    }

    /** Узел силы и все три частицы мода на платформе в небе ночью (веха «Арт», часть 6). */
    private static void guiNodeStep(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(18000);
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
            var base = net.minecraft.core.BlockPos.containing(sp.getX() - 64, 240, sp.getZ() - 40);
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState());
                for (int dy = 1; dy <= 5; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withPosition(
                    net.minecraft.world.phys.Vec3.atCenterOf(base.above(2))).withSuppressedOutput(), "arcanum node bright strong");
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1.6, base.getZ() - 3.5, 0f, 8f);
        });
    }

    /** Каждый кадр — по горсти каждой частицы у узла: искры слева, споры справа, руны летят к центру. */
    private static void guiParticles(Minecraft mc) {
        var level = mc.level;
        if (level == null || mc.player == null) return;
        var c = mc.player.position().add(0, 0.4, 3.5);
        var r = level.random;
        for (int i = 0; i < 3; i++) {
            level.addParticle(arcanum.core.Reg.ESSENCE_PARTICLE.get(), c.x - 1.6 + r.nextGaussian() * 0.2, c.y + r.nextGaussian() * 0.2, c.z, 0, 0.02, 0);
            level.addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), c.x + 1.6 + r.nextGaussian() * 0.2, c.y + r.nextGaussian() * 0.2, c.z, 0, 0.01, 0);
            level.addParticle(arcanum.core.Reg.RUNE_PARTICLE.get(), c.x, c.y - 0.6, c.z, r.nextGaussian() * 0.8, r.nextDouble() * 0.6, r.nextGaussian() * 0.8);
        }
    }

    // после смены предмета ванильная рука опущена, пока не восстановится удар (меч — 12.5 тиков, кирка — 17)
    private static final String[] DEVICES = {"crucible", "jar", "matrix", "pedestal", "aural", "table", "workbench", "forge",
            "distiller", "filter", "ward", "totem", "lamp", "siphon", "pump", "heart", "magelamp", "sigils", "labheart", "labpassed", "lock", "mirror", "emitter"};
    private static net.minecraft.core.BlockPos devicesBase;

    private static net.minecraft.core.BlockPos devicePos(int i) {
        return devicesBase.offset(-20 + i * 3, 1, 0);
    }

    /** -1 — построить ряд (на сервере); i — встать перед i-м устройством. */
    /** Камера сцены staffs: x, y, z от основы и взгляд (yaw, pitch), время суток; 6 — в руке, 7 — спереди (F5). */
    private static final double[][] STAFF_VIEWS = {{5.5, 1.5, -4.6, 0, 8, 18000}, {0.5, 1.9, -1.4, 0, 22, 6000},
            {2.5, 1.9, -1.4, 0, 22, 6000}, {4.5, 1.9, -1.4, 0, 22, 6000}, {6.5, 1.9, -1.4, 0, 22, 6000},
            {8.5, 1.9, -1.4, 0, 22, 6000}, {10.5, 1.9, -1.4, 0, 22, 6000}, {5.5, 2.4, -4.6, 0, 16, 6000},
            {5.5, 1, -6, 0, 0, 6000}, {5.5, 1, -6, 180, 0, 6000}, {5.5, 1, -6, 0, 0, 6000}, {5.5, 1, -6, 180, 0, 6000}, {5.5, 1, -6, 0, 0, 6000}};
    /** Кто в руке в видах с 8-го (п. 4.149): посох Ткача и для сравнения два других, лицом на юг и на север. */
    private static final arcanum.staff.StaffParts.Shaft[] STAFF_HELD = {arcanum.staff.StaffParts.Shaft.WEAVER, arcanum.staff.StaffParts.Shaft.WEAVER,
            arcanum.staff.StaffParts.Shaft.OAK, arcanum.staff.StaffParts.Shaft.OAK, arcanum.staff.StaffParts.Shaft.VOID};
    private static net.minecraft.core.BlockPos staffsBase = net.minecraft.core.BlockPos.ZERO;

    private static void staffsStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        if (step >= 8) mc.options.hideGui = false; // от первого лица интерфейс не прячем: F1 прячет и руку
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step >= 0) {
                double[] v = STAFF_VIEWS[step];
                level.setDayTime((long) v[5]);
                if (step >= 8) {
                    sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    sp.getInventory().selected = 0;
                    var held = STAFF_HELD[step - 8];
                    sp.getInventory().setItem(0, arcanum.staff.StaffItem.assemble(held, held == arcanum.staff.StaffParts.Shaft.OAK
                            ? arcanum.staff.StaffParts.Cap.COPPER : arcanum.staff.StaffParts.Cap.SILENT, arcanum.staff.StaffParts.BALANCED, 1000f));
                }
                sp.teleportTo(level, staffsBase.getX() + v[0], staffsBase.getY() + v[1], staffsBase.getZ() + v[2], (float) v[3], (float) v[4]);
                return;
            }
            level.setDayTime(18000);
            level.setWeatherParameters(6000, 0, false, false); // п. 4.107: без дождя — он затемнял кадры
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            staffsBase = net.minecraft.core.BlockPos.containing(sp.getX() - 60, 240, sp.getZ() + 200);
            var deep = net.minecraft.world.level.block.Blocks.POLISHED_DIORITE.defaultBlockState(); // светлый пол: посохи видны на нём
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            for (int dx = -4; dx <= 14; dx++) for (int dz = -9; dz <= 6; dz++) {
                for (int dy = 6; dy >= 1; dy--) level.setBlock(staffsBase.offset(dx, dy, dz), air, 2 | 16);
                level.setBlockAndUpdate(staffsBase.offset(dx, 0, dz), deep);
            }
            Object[][] staffs = {{arcanum.staff.StaffParts.Shaft.OAK, arcanum.staff.StaffParts.Cap.COPPER, "arcanum:ignis"},
                    {arcanum.staff.StaffParts.Shaft.SILVERWOOD, arcanum.staff.StaffParts.Cap.GOLD, "arcanum:lux"},
                    {arcanum.staff.StaffParts.Shaft.STARSILVER, arcanum.staff.StaffParts.Cap.STARSILVER, "arcanum:aqua"},
                    {arcanum.staff.StaffParts.Shaft.ETHER_STEEL, arcanum.staff.StaffParts.Cap.ETHER_STEEL, "arcanum:ordo"},
                    {arcanum.staff.StaffParts.Shaft.VOID, arcanum.staff.StaffParts.Cap.SILENT, "arcanum:alienum"},
                    {arcanum.staff.StaffParts.Shaft.WEAVER, arcanum.staff.StaffParts.Cap.SILENT, arcanum.staff.StaffParts.BALANCED}};
            for (int i = 0; i < staffs.length; i++) {
                var at = staffsBase.offset(i * 2, 1, 0);
                level.setBlockAndUpdate(at, arcanum.core.Reg.AURAL_STAND.get().defaultBlockState());
                if (level.getBlockEntity(at) instanceof arcanum.staff.AuralStandBlockEntity st)
                    st.setStaff(arcanum.staff.StaffItem.assemble((arcanum.staff.StaffParts.Shaft) staffs[i][0],
                            (arcanum.staff.StaffParts.Cap) staffs[i][1], (String) staffs[i][2], 60f));
            }
            // посохи прошлых запусков выпали из снесённых стоек — убрать
            for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(staffsBase).inflate(24))) e.discard();
            sp.teleportTo(level, staffsBase.getX() + 5.5, staffsBase.getY() + 1.5, staffsBase.getZ() - 4.6, 0f, 8f);
        });
    }

    /** Камера сцены blocks: x, y, z от основы ряда и взгляд (yaw, pitch); последний вид — отклик создания над тиглем. */
    // п. 4.108: вид — x, y, z от основания, поворот, наклон, время суток, гроза
    private static final double[][] ORES2_VIEWS = {{7.0, 3.0, -6.5, 0, 16, 18000, 0}, {1.5, 1.7, -2.6, 0, 14, 18000, 0},
            {7.0, 1.6, -2.8, 0, 10, 18000, 0}, {12.5, 1.7, -2.3, 0, 24, 18000, 0}, {1.5, 1.7, -2.6, 0, 14, 18000, 1},
            {7.0, 3.0, -6.5, 0, 16, 6000, 0}, {12.5, 1.7, -2.3, 0, 24, 6000, 0}};
    private static final String[] ORES2_NAMES = {"ores_night", "ores_close", "storage_close", "clusters_close", "storm_sparks",
            "ores_day", "clusters_day"};
    // первый кадр — не раньше чем через ~250 тиков после переноса: дальняя площадка прорисовывается не сразу
    private static final int[] ORES2_AT = {300, 350, 400, 450, 500, 680, 730};
    private static final int[] ORES2_WAIT = {35, 35, 35, 35, 150, 35, 35};
    private static net.minecraft.core.BlockPos ores2Base = net.minecraft.core.BlockPos.ZERO;

    private static void ores2Step(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step >= 0) {
                double[] v = ORES2_VIEWS[step];
                level.setDayTime((long) v[5]);
                if (v[6] > 0) level.setWeatherParameters(0, 6000, true, true);
                else {
                    level.setWeatherParameters(6000, 0, false, false);
                    level.setRainLevel(0);
                    level.setThunderLevel(0);
                    mc.execute(() -> { if (mc.level != null) { mc.level.setRainLevel(0); mc.level.setThunderLevel(0); } });
                }
                sp.teleportTo(level, ores2Base.getX() + v[0], ores2Base.getY() + v[1], ores2Base.getZ() + v[2], (float) v[3], (float) v[4]);
                return;
            }
            level.setDayTime(18000);
            level.setWeatherParameters(6000, 0, false, false);
            level.setRainLevel(0);
            level.setThunderLevel(0);
            mc.execute(() -> { if (mc.level != null) { mc.level.setRainLevel(0); mc.level.setThunderLevel(0); } });
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            ores2Base = net.minecraft.core.BlockPos.containing(sp.getX() + 60, 200, sp.getZ() - 160);
            var deep = net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState();
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            for (int dx = -4; dx <= 18; dx++) for (int dz = -8; dz <= 6; dz++) {
                for (int dy = 6; dy >= 1; dy--) level.setBlock(ores2Base.offset(dx, dy, dz), air, 2 | 16);
                level.setBlockAndUpdate(ores2Base.offset(dx, 0, dz), deep);
            }
            net.minecraft.world.level.block.Block[] ores = {arcanum.core.Reg.LUMINITE_ORE.get(), arcanum.core.Reg.PRISMATITE_ORE.get(),
                    arcanum.core.Reg.ASH_IRON_ORE.get(), arcanum.core.Reg.STORM_QUARTZ_ORE.get()};
            for (int i = 0; i < ores.length; i++) {
                level.setBlockAndUpdate(ores2Base.offset(i, 1, 1), ores[i].defaultBlockState());
                level.setBlockAndUpdate(ores2Base.offset(i, 2, 1), ores[i].defaultBlockState());
            }
            net.minecraft.world.level.block.Block[] storage = {arcanum.core.Reg.LUMINITE_BLOCK.get(), arcanum.core.Reg.PRISMATITE_BLOCK.get(),
                    arcanum.core.Reg.ASH_IRON_BLOCK.get(), arcanum.core.Reg.STORM_QUARTZ_BLOCK.get(), arcanum.core.Reg.BLIGHTGLASS_BLOCK.get()};
            for (int i = 0; i < storage.length; i++) level.setBlockAndUpdate(ores2Base.offset(5 + i, 1, 1), storage[i].defaultBlockState());
            var cluster = arcanum.core.Reg.BLIGHTGLASS_CLUSTER.get().defaultBlockState();
            var facing = net.minecraft.world.level.block.AmethystClusterBlock.FACING;
            level.setBlockAndUpdate(ores2Base.offset(11, 1, 1), cluster);
            level.setBlockAndUpdate(ores2Base.offset(12, 1, 2), deep);
            level.setBlockAndUpdate(ores2Base.offset(12, 1, 1), cluster.setValue(facing, net.minecraft.core.Direction.NORTH));
            level.setBlockAndUpdate(ores2Base.offset(13, 1, 1), arcanum.core.Reg.BLIGHTGLASS_CLUSTER.get().defaultBlockState());
            level.setBlockAndUpdate(ores2Base.offset(14, 1, 1), arcanum.core.Reg.AMBER_CLUSTER.get().defaultBlockState());
            sp.teleportTo(level, ores2Base.getX() + 7, ores2Base.getY() + 3, ores2Base.getZ() - 6.5, 0f, 16f);
        });
    }

    // п. 4.116: вид — x, y, z от основания, поворот, наклон, время суток
    private static final double[][] BLOCKS2_VIEWS = {{6, 2.6, -1.6, 0, 10, 6000}, {18, 2.6, -1.6, 0, 10, 6000}, {30, 2.6, -1.6, 0, 10, 6000},
            {6, 2.6, 12.4, 0, 10, 6000}, {18, 2.6, 12.4, 0, 10, 6000}, {30, 2.6, 12.4, 0, 10, 6000},
            {5, 2.7, 26.6, 0, 26, 6000}, {12, 2.7, 26.6, 0, 26, 6000}, {19.5, 2.4, 26.8, 0, 20, 6000}, {27, 3.0, 26.0, 0, 4, 6000},
            {5, 2.7, 26.6, 0, 26, 18000}, {12, 2.7, 26.6, 0, 26, 18000}, {19.5, 2.4, 26.8, 0, 20, 18000}, {27, 3.0, 26.0, 0, 4, 18000},
            {18, 2.6, 12.4, 0, 10, 18000}, {30, 2.6, 12.4, 0, 10, 18000}};
    private static final String[] BLOCKS2_NAMES = {"wall_ground", "wall_wood", "wall_veil", "wall_ores", "wall_storage", "wall_labyrinth",
            "plants_a", "plants_b", "shardite", "roots", "night_plants_a", "night_plants_b", "night_shardite", "night_roots",
            "night_storage", "night_labyrinth"};
    private static net.minecraft.core.BlockPos blocks2Base = net.minecraft.core.BlockPos.ZERO;

    private static void blocks2Step(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step >= 0) {
                double[] v = BLOCKS2_VIEWS[step];
                level.setDayTime((long) v[5]);
                sp.teleportTo(level, blocks2Base.getX() + v[0], blocks2Base.getY() + v[1] - 1.62, blocks2Base.getZ() + v[2], (float) v[3], (float) v[4]);
                return;
            }
            level.setWeatherParameters(6000, 0, false, false);
            level.setRainLevel(0);
            level.setThunderLevel(0);
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            blocks2Base = net.minecraft.core.BlockPos.containing(sp.getX() + 60, 200, sp.getZ() + 60);
            var b = blocks2Base;
            java.util.function.BiConsumer<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> put =
                    (at, state) -> level.setBlock(at, state, 2 | 16); // без проверки опоры: порядок постройки не важен
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            var deep = net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState();
            for (int dx = -2; dx <= 38; dx++) for (int dz = -4; dz <= 36; dz++) {
                for (int dy = 7; dy >= 1; dy--) put.accept(b.offset(dx, dy, dz), air);
                put.accept(b.offset(dx, 0, dz), deep);
            }
            var lit = arcanum.underside.TrapRuneBlock.LIT;
            net.minecraft.world.level.block.state.BlockState[][] walls = {
                    {arcanum.core.Reg.UNDERSIDE_STONE.get().defaultBlockState(), arcanum.core.Reg.UNDERSIDE_MOSS.get().defaultBlockState(),
                            arcanum.core.Reg.CORRUPTED_GRASS.get().defaultBlockState(), arcanum.core.Reg.CORRUPTED_LEAVES.get().defaultBlockState(),
                            arcanum.core.Reg.SILVERWOOD_LOG.get().defaultBlockState(), arcanum.core.Reg.SILVERWOOD_PLANKS.get().defaultBlockState(),
                            arcanum.core.Reg.SILVERWOOD_LEAVES.get().defaultBlockState(), arcanum.core.Reg.HONEYWOOD_LOG.get().defaultBlockState(),
                            arcanum.core.Reg.HONEYWOOD_PLANKS.get().defaultBlockState(), arcanum.core.Reg.HONEY_LEAVES.get().defaultBlockState(),
                            arcanum.core.Reg.VEILWOOD_LOG.get().defaultBlockState(), arcanum.core.Reg.VEIL_LEAVES.get().defaultBlockState()},
                    {arcanum.core.Reg.SALT_ORE.get().defaultBlockState(), arcanum.core.Reg.STAR_ORE.get().defaultBlockState(),
                            arcanum.core.Reg.LUMINITE_ORE.get().defaultBlockState(), arcanum.core.Reg.PRISMATITE_ORE.get().defaultBlockState(),
                            arcanum.core.Reg.LUMINITE_BLOCK.get().defaultBlockState(), arcanum.core.Reg.PRISMATITE_BLOCK.get().defaultBlockState(),
                            arcanum.core.Reg.AMBER_BLOCK.get().defaultBlockState(), arcanum.core.Reg.BLIGHTGLASS_BLOCK.get().defaultBlockState(),
                            arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState(), arcanum.core.Reg.TRAP_RUNE.get().defaultBlockState().setValue(lit, true),
                            arcanum.core.Reg.ETHER_STONE.get().defaultBlockState(), arcanum.core.Reg.UNDERSIDE_STONE_BRICKS.get().defaultBlockState()}};
            for (int w = 0; w < walls.length; w++) for (int i = 0; i < 12; i++) for (int dx = 0; dx < 3; dx++) {
                var s = walls[w][i];
                for (int dy = 1; dy <= 3; dy++) put.accept(b.offset(i * 3 + dx, dy, 4 + w * 14), s);
                for (int dz = 1; dz <= 2; dz++) put.accept(b.offset(i * 3 + dx, 0, 4 + w * 14 - dz), s);
            }
            // в стену Лабиринта — по одному камню со знаком
            net.minecraft.world.level.block.state.BlockState[] signs = {arcanum.core.Reg.STEADFAST_RUNE.get().defaultBlockState(),
                    arcanum.core.Reg.TRAP_RUNE.get().defaultBlockState(), arcanum.core.Reg.TRAVEL_ANCHOR.get().defaultBlockState(),
                    arcanum.core.Reg.VAULT_SEAL.get().defaultBlockState(), arcanum.core.Reg.WEAVE_ANCHOR.get().defaultBlockState(),
                    arcanum.core.Reg.WEAVE_NODE.get().defaultBlockState(), arcanum.core.Reg.NODE_STONE.get().defaultBlockState(),
                    arcanum.core.Reg.CHISELED_UNDERSIDE_STONE.get().defaultBlockState(), arcanum.core.Reg.THRESHOLD_CORE.get().defaultBlockState()};
            for (int i = 0; i < signs.length; i++) put.accept(b.offset(25 + i, 2, 18), signs[i]);
            // растения: грядка на своей почве, за ней — горшки
            var moss = arcanum.core.Reg.UNDERSIDE_MOSS.get().defaultBlockState();
            for (int dx = -2; dx <= 15; dx++) for (int dz = 28; dz <= 33; dz++) put.accept(b.offset(dx, 0, dz), dx < 9 ? moss : net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            net.minecraft.world.level.block.Block[] row = {arcanum.core.Reg.GLIMMER_GRASS.get(), arcanum.core.Reg.GLOWCAP.get(), arcanum.core.Reg.JELLY_BULB.get(),
                    arcanum.core.Reg.ASH_THISTLE.get(), arcanum.core.Reg.VEILWOOD_SAPLING.get(), null, null, arcanum.core.Reg.CORPSE_FLOWER.get(), arcanum.core.Reg.PURITY_FLOWER.get(),
                    arcanum.core.Reg.NIGHT_BLOOM.get(), arcanum.core.Reg.HONEY_BELL.get(), arcanum.core.Reg.SILVERWOOD_SAPLING.get(), arcanum.core.Reg.HONEYWOOD_SAPLING.get()};
            for (int i = 0; i < row.length; i++) if (row[i] != null) for (int k = 0; k < 3; k++) put.accept(b.offset(2 + i + (k == 1 ? 1 : 0) - (k == 2 ? 1 : 0), 1, 29 + k), row[i].defaultBlockState());
            put.accept(b.offset(10, 1, 28), arcanum.core.Reg.NIGHT_BLOOM.get().defaultBlockState().setValue(arcanum.world.WorldFinds.NightBloom.LIT, true));
            net.minecraft.world.level.block.Block[] pots = {arcanum.core.Reg.POTTED_GLOWCAP.get(), arcanum.core.Reg.POTTED_VEILWOOD_SAPLING.get(),
                    arcanum.core.Reg.POTTED_HONEY_BELL.get(), arcanum.core.Reg.POTTED_SILVERWOOD_SAPLING.get(), arcanum.core.Reg.POTTED_HONEYWOOD_SAPLING.get()};
            for (int i = 0; i < pots.length; i++) {
                int x = i < 2 ? 4 + i * 2 : 7 + i * 2;
                put.accept(b.offset(x, 1, 33), deep);
                put.accept(b.offset(x, 2, 33), pots[i].defaultBlockState());
            }
            // друзы: на полу и на стене
            int x = 17;
            for (var e : arcanum.core.Reg.SHARDITE.values()) {
                put.accept(b.offset(x, 1, 30), e.get().defaultBlockState());
                for (int dy = 1; dy <= 3; dy++) put.accept(b.offset(x, dy, 32), net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState());
                put.accept(b.offset(x, 2, 31), e.get().defaultBlockState().setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, net.minecraft.core.Direction.NORTH));
                x++;
            }
            // корни: плети разной длины под каменным сводом
            for (int dx = 24; dx <= 30; dx++) for (int dz = 29; dz <= 32; dz++) {
                put.accept(b.offset(dx, 6, dz), arcanum.core.Reg.UNDERSIDE_STONE.get().defaultBlockState());
                int len = (dx * 7 + dz * 5) % 5;
                for (int k = 0; k < len; k++) put.accept(b.offset(dx, 5 - k, dz), arcanum.core.Reg.VEIL_ROOTS.get().defaultBlockState()
                        .setValue(arcanum.underside.flora.VeilRootsBlock.TIP, k == len - 1));
            }
            sp.teleportTo(level, b.getX() + 18, b.getY() + 3, b.getZ() + 10, 0f, 16f);
        });
    }

    private static final double[][] BLOCK_VIEWS = {{6.5, 2.6, -5.0, 0, 18}, {2.5, 1.4, -2.2, 0, 16}, {9.5, 1.4, -2.2, 0, 16},
            {15.5, 1.4, -2.2, 0, 16}, {20.5, 1.6, -2.4, 0, 24}};
    private static net.minecraft.core.BlockPos blocksBase = net.minecraft.core.BlockPos.ZERO;

    private static void blocksStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step >= 0) {
                double[] v = BLOCK_VIEWS[step];
                sp.teleportTo(level, blocksBase.getX() + v[0], blocksBase.getY() + v[1], blocksBase.getZ() + v[2], (float) v[3], (float) v[4]);
                if (step == BLOCK_VIEWS.length - 1) {
                    var c = blocksBase.offset(20, 1, 1);
                    arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.CRAFT, net.minecraft.world.phys.Vec3.atCenterOf(c).add(0, 0.45, 0), 0xB070F0, 1f);
                }
                return;
            }
            level.setDayTime(18000);
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            blocksBase = net.minecraft.core.BlockPos.containing(sp.getX() + 60, 240, sp.getZ() + 160);
            var deep = net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState();
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            for (int dx = -4; dx <= 26; dx++) for (int dz = -8; dz <= 6; dz++) { // сверху вниз: опора — после того, что на ней
                for (int dy = 6; dy >= 1; dy--) level.setBlock(blocksBase.offset(dx, dy, dz), air, 2 | 16);
                level.setBlockAndUpdate(blocksBase.offset(dx, 0, dz), deep);
            }
            // рунные блоки — столбиками по два
            net.minecraft.world.level.block.state.BlockState[] runes = {arcanum.core.Reg.ETHER_STONE.get().defaultBlockState(),
                    arcanum.core.Reg.STEADFAST_RUNE.get().defaultBlockState(),
                    arcanum.core.Reg.TRAP_RUNE.get().defaultBlockState().setValue(arcanum.underside.TrapRuneBlock.LIT, true),
                    arcanum.core.Reg.NODE_STONE.get().defaultBlockState(), arcanum.core.Reg.TRAVEL_ANCHOR.get().defaultBlockState(),
                    arcanum.core.Reg.WEAVE_ANCHOR.get().defaultBlockState().setValue(arcanum.underside.WeaveCellBlock.LIT, true)};
            for (int i = 0; i < runes.length; i++) {
                level.setBlockAndUpdate(blocksBase.offset(i, 1, 1), runes[i]);
                if (i != 2 && i != 4) level.setBlockAndUpdate(blocksBase.offset(i, 2, 1), runes[i]);
            }
            // руды и Шардит на камне
            level.setBlockAndUpdate(blocksBase.offset(7, 1, 1), arcanum.core.Reg.STAR_ORE.get().defaultBlockState());
            level.setBlockAndUpdate(blocksBase.offset(7, 2, 1), arcanum.core.Reg.STAR_ORE.get().defaultBlockState());
            int x = 8;
            for (var e : arcanum.core.Reg.SHARDITE.values()) {
                level.setBlockAndUpdate(blocksBase.offset(x, 1, 1), net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState());
                level.setBlockAndUpdate(blocksBase.offset(x, 2, 1), e.get().defaultBlockState());
                x++;
            }
            // растения: огнецвет ночью, Цветок Чистоты, листва Серебрянника над головой, мох Изнанки
            var grass = net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState();
            for (int dx = 14; dx <= 18; dx++) level.setBlockAndUpdate(blocksBase.offset(dx, 0, 1), grass);
            level.setBlockAndUpdate(blocksBase.offset(14, 1, 1), arcanum.core.Reg.NIGHT_BLOOM.get().defaultBlockState()
                    .setValue(arcanum.world.WorldFinds.NightBloom.LIT, true));
            level.setBlockAndUpdate(blocksBase.offset(15, 1, 1), arcanum.core.Reg.PURITY_FLOWER.get().defaultBlockState());
            for (int dx = 16; dx <= 17; dx++) for (int dz = 0; dz <= 2; dz++)
                level.setBlockAndUpdate(blocksBase.offset(dx, 3, dz), arcanum.core.Reg.SILVERWOOD_LEAVES.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
            level.setBlockAndUpdate(blocksBase.offset(18, 0, 1), arcanum.core.Reg.UNDERSIDE_MOSS.get().defaultBlockState());
            // тигель с раствором — для отклика создания
            level.setBlockAndUpdate(blocksBase.offset(20, 1, 1), arcanum.core.Reg.CRUCIBLE.get().defaultBlockState()
                    .setValue(arcanum.content.CrucibleBlock.LEVEL, 2).setValue(arcanum.content.CrucibleBlock.BOILING, true));
            if (level.getBlockEntity(blocksBase.offset(20, 1, 1)) instanceof arcanum.content.CrucibleBlockEntity c) c.init(1000, null);
            sp.teleportTo(level, blocksBase.getX() + 6.5, blocksBase.getY() + 2.6, blocksBase.getZ() - 5, 0f, 18f);
        });
    }

    private static void devicesStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step >= 0) {
                var at = devicePos(step);
                boolean wide = DEVICES[step].equals("table") || DEVICES[step].equals("workbench");
                // широкий стол: середина — на стыке половин (вторая половина — на востоке, слева в кадре)
                sp.teleportTo(level, at.getX() + (wide ? 1.0 : 0.5), at.getY() + (wide ? 0.55 : 0.1), at.getZ() - (wide ? 2.0 : 1.45), 0f, 24f);
                return;
            }
            level.setDayTime(18000); // ночь: свечение видно
            level.setWeatherParameters(6000, 0, false, false);
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            devicesBase = net.minecraft.core.BlockPos.containing(sp.getX() + 40, 240, sp.getZ() + 120);
            for (int dx = -24; dx <= 50; dx++) for (int dz = -6; dz <= 8; dz++) {
                level.setBlockAndUpdate(devicesBase.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(devicesBase.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            net.minecraft.world.level.block.Block[] blocks = {arcanum.core.Reg.CRUCIBLE.get(), arcanum.core.Reg.ESSENCE_JAR.get(),
                    arcanum.core.Reg.RITUAL_MATRIX.get(), arcanum.core.Reg.PEDESTAL.get(), arcanum.core.Reg.AURAL_STAND.get(),
                    arcanum.core.Reg.RESEARCH_TABLE.get(), arcanum.core.Reg.RUNIC_WORKBENCH.get(), arcanum.core.Reg.FOCUS_FORGE.get(),
                    arcanum.core.Reg.DISTILLER.get(), arcanum.core.Reg.FILTER_COLUMN.get(), arcanum.core.Reg.PURITY_WARD.get(),
                    arcanum.core.Reg.ABSORBER_TOTEM.get(), arcanum.core.Reg.ETHER_LAMP.get(), arcanum.core.Reg.SIPHON.get(),
                    arcanum.core.Reg.PUMP.get(), arcanum.core.Reg.TOWER_HEART.get(), arcanum.core.Reg.MAGE_LAMP.get(), arcanum.core.Reg.SIGIL_TABLE.get(),
                    arcanum.core.Reg.LABYRINTH_HEART.get(), arcanum.core.Reg.LABYRINTH_HEART.get(), arcanum.core.Reg.LOCK_PEDESTAL.get(),
                    arcanum.core.Reg.MIRROR.get(), arcanum.core.Reg.BEAM_EMITTER.get()};
            for (int i = 0; i < blocks.length; i++) {
                var at = devicePos(i);
                var state = blocks[i].defaultBlockState();
                if (DEVICES[i].equals("crucible")) state = state.setValue(arcanum.content.CrucibleBlock.LEVEL, 2).setValue(arcanum.content.CrucibleBlock.BOILING, true);
                if (DEVICES[i].equals("pump")) state = state.setValue(arcanum.logistics.PumpBlock.FACING, net.minecraft.core.Direction.SOUTH);
                if (DEVICES[i].equals("heart")) state = state.setValue(arcanum.tower.TowerHeartBlock.LIT, true);
                if (DEVICES[i].equals("magelamp")) state = state.setValue(arcanum.tower.MageLampBlock.LIT, true);
                if (DEVICES[i].startsWith("lab")) state = state.setValue(arcanum.underside.LabyrinthHeartBlock.PHASE, DEVICES[i].equals("labheart")
                        ? arcanum.underside.LabyrinthHeartBlock.Phase.AWAKE : arcanum.underside.LabyrinthHeartBlock.Phase.PASSED);
                level.setBlockAndUpdate(at, state);
                if (DEVICES[i].equals("table") || DEVICES[i].equals("workbench")) arcanum.content.WideTable.placeSide(level, at, state);
                var be = level.getBlockEntity(at);
                if (be instanceof arcanum.content.CrucibleBlockEntity c) c.init(1000, null);
                if (be instanceof arcanum.logistics.EssenceJarBlockEntity j)
                    j.setData(new arcanum.logistics.JarData(java.util.Optional.of(ArcanumMod.rl("ignis")), 120, java.util.Optional.empty()));
                if (be instanceof arcanum.ritual.PedestalBlockEntity ped) ped.setItem(new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_INGOT.get()));
                if (be instanceof arcanum.staff.AuralStandBlockEntity st)
                    st.setStaff(arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.SILVERWOOD, arcanum.staff.StaffParts.Cap.GOLD, "arcanum:aqua", 40f));
                if (be instanceof arcanum.weave.ResearchTableBlockEntity rt) {
                    rt.insert(new net.minecraft.world.item.ItemStack(arcanum.core.Reg.PARCHMENT.get(), 4));
                    rt.insert(new net.minecraft.world.item.ItemStack(arcanum.core.Reg.QUILL.get()));
                }
                if (be instanceof arcanum.ward.AbsorberTotemBlockEntity tot) tot.setStored(300f, 0);
            }
            // п. 4.139: за насосом — трубки с вентилем и банка, рядом с проснувшимся сердцем — спящее
            var pump = devicePos(14);
            level.setBlockAndUpdate(pump.south(4), arcanum.core.Reg.ESSENCE_JAR.get().defaultBlockState());
            for (int k = 1; k <= 3; k++) level.setBlockAndUpdate(pump.south(k), (k == 2 ? arcanum.core.Reg.VALVE.get() : arcanum.core.Reg.TUBE.get()).defaultBlockState());
            level.setBlockAndUpdate(pump.south(1).east(), arcanum.core.Reg.FILTER_TUBE.get().defaultBlockState());
            level.setBlockAndUpdate(devicePos(15).south(2), arcanum.core.Reg.TOWER_HEART.get().defaultBlockState());
            level.setBlockAndUpdate(devicePos(18).south(2), arcanum.core.Reg.LABYRINTH_HEART.get().defaultBlockState());
            // банки вокруг Матрицы — источники эссенций для нитей ритуала
            var m = devicePos(2);
            for (var off : new net.minecraft.core.BlockPos[]{m.offset(-1, 0, 3), m.offset(1, 0, 3), m.offset(0, 0, 4)}) {
                level.setBlockAndUpdate(off, arcanum.core.Reg.ESSENCE_JAR.get().defaultBlockState());
                if (level.getBlockEntity(off) instanceof arcanum.logistics.EssenceJarBlockEntity j)
                    j.setData(new arcanum.logistics.JarData(java.util.Optional.of(ArcanumMod.rl("aqua")), 200, java.util.Optional.empty()));
            }
        });
    }

    /** Индексы устройств из -PdebugArg (через запятую); без него — все. */
    private static int[] devicesPick() {
        String arg = System.getProperty("arcanum.debugArg", "");
        if (arg.isBlank()) return java.util.stream.IntStream.range(0, DEVICES.length).toArray();
        var names = java.util.List.of(arg.split(","));
        return java.util.stream.IntStream.range(0, DEVICES.length).filter(i -> names.contains(DEVICES[i])).toArray();
    }

    /** Камера на (dx, dy, dz) блоков от середины i-го устройства, взгляд — на середину; время суток. */
    private static void devicesView(Minecraft mc, int i, double dx, double dy, double dz, long time) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || devicesBase == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(time);
            var at = devicePos(i);
            if (DEVICES[i].equals("labheart")) level.setBlockAndUpdate(at, arcanum.core.Reg.LABYRINTH_HEART.get().defaultBlockState() // без игроков рядом Сердце засыпает
                    .setValue(arcanum.underside.LabyrinthHeartBlock.PHASE, arcanum.underside.LabyrinthHeartBlock.Phase.AWAKE));
            boolean wide = DEVICES[i].equals("table") || DEVICES[i].equals("workbench");
            double tall = DEVICES[i].equals("aural") || DEVICES[i].equals("distiller") || DEVICES[i].equals("filter") ? 0.9 : 0.5;
            double cx = at.getX() + (wide ? 1.0 : 0.5), cy = at.getY() + tall, cz = at.getZ() + 0.5;
            double k = wide ? 1.5 : 1.0;
            double ex = cx + dx * k, ey = cy + dy * k, ez = cz + dz * k;
            double vx = cx - ex, vy = cy - ey, vz = cz - ez;
            float yaw = (float) Math.toDegrees(Math.atan2(-vx, vz));
            float pitch = (float) -Math.toDegrees(Math.atan2(vy, Math.sqrt(vx * vx + vz * vz)));
            sp.teleportTo(level, ex, ey - sp.getEyeHeight(), ez, yaw, pitch);
        });
    }

    /** Клиентские копии: идёт ритуал, работает перегонка и сифон, в котле растворены эссенции. */
    private static void devicesClient(Minecraft mc) {
        if (mc.level == null || devicesBase == null) return;
        var reg = mc.level.registryAccess();
        for (int i = 0; i < DEVICES.length; i++) {
            var be = mc.level.getBlockEntity(devicePos(i));
            if (be == null) continue;
            var tag = be.saveWithoutMetadata(reg);
            switch (DEVICES[i]) {
                case "matrix" -> {
                    tag.putString("phase", "RUNNING");
                    tag.putInt("elapsed", 40);
                    tag.putInt("duration", 100);
                }
                case "distiller", "siphon" -> tag.putString("status", "WORKING");
                case "pump" -> {
                    tag.putString("essence", "arcanum:aqua");
                    tag.putInt("amount", 4);
                }
                case "heart" -> {
                    tag.putBoolean("awake", true);
                    tag.putInt("shards", 63);
                }
                case "crucible" -> {
                    var sol = new net.minecraft.nbt.CompoundTag();
                    sol.putInt("arcanum:ignis", 20);
                    tag.put("solution", sol);
                    tag.putFloat("temperature", 100f);
                }
                default -> {}
            }
            be.loadWithComponents(tag, reg);
        }
        for (int k = 1; k <= 3; k++) if (mc.level.getBlockEntity(devicePos(14).south(k)) instanceof arcanum.logistics.TubeBlockEntity tube) {
            var tag = tube.saveWithoutMetadata(reg);
            tag.putString("essence", "arcanum:aqua");
            tag.putInt("amount", 4);
            tag.putString("top", "arcanum:aqua");
            tag.putInt("top_value", 10 + k);
            tube.loadWithComponents(tag, reg);
        }
        ArcanumMod.LOG.info("Arcanum debug: devices client states set");
    }

    // п. 4.77: серии ударов мечом и топором от первого лица, затем мечом спереди (F5)
    /** п. 4.81: удары оружием покадрово при 2 тиках в секунду — меч справа и слева, топор, попадание, спереди. */
    private static final String[][] HANDS = handsPlan();

    /**
     * Сцена hands (п. 4.81): удары покадрово — поза своего игрока заморожена на доле хода (pose), след — на той же доле
     * пути (trail); затем настоящий удар по кадавру (отклик попадания) и спереди. Шаги — через 4 тика при 2 тиках в секунду.
     */
    private static String[][] handsPlan() {
        java.util.List<String[]> plan = new java.util.ArrayList<>();
        int t = 0;
        String[][] sets = {{"1", "SLASH", "sword_a"}, {"1", "SWEEP", "sword_b"}, {"3", "CHOP", "axe"}, {"2", "TOOL", "pick"}};
        float[] ps = {0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.65f, 0.85f};
        for (String[] set : sets) {
            plan.add(new String[]{String.valueOf(t), "slot " + set[0]});
            t += 6;
            for (int i = 0; i < ps.length; i++) {
                plan.add(new String[]{String.valueOf(t), "pose " + set[1] + " " + ps[i]});
                t += 3;
                plan.add(new String[]{String.valueOf(t), "shot fp_" + set[2] + i});
                t += 1;
            }
            plan.add(new String[]{String.valueOf(t), "unpose"});
            t += 3;
        }
        String[][] rest = {{"0", "target"}, {"6", "slot 1"}, {"20", "hit"}, {"21", "shot fp_hit1"}, {"22", "shot fp_hit2"}, {"24", "shot fp_hit3"},
                {"34", "untarget"}, {"36", "front"}, {"50", "shot tp_sword_idle"}, {"52", "pose SLASH 0.25"}, {"55", "shot tp_sword_a1"},
                {"57", "pose SLASH 0.5"}, {"60", "shot tp_sword_a2"}, {"62", "pose SWEEP 0.25"}, {"65", "shot tp_sword_b1"},
                {"67", "pose SWEEP 0.5"}, {"70", "shot tp_sword_b2"}, {"72", "slot 3"}, {"74", "pose CHOP 0.24"}, {"78", "shot tp_axe_a1"},
                {"80", "pose CHOP 0.5"}, {"84", "shot tp_axe_a2"}, {"86", "unpose"}, {"90", "done"}};
        for (String[] r : rest) plan.add(new String[]{String.valueOf(t + Integer.parseInt(r[0])), r[1]});
        return plan.toArray(new String[0][]);
    }

    /** Площадка, посох (Серебрянник, звёздное серебро), меч и кирка Эфирной стали; игра замедляется. */
    private static void handsSetup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        // интерфейс не прячем: F1 прячет и руку с предметом от первого лица
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = server.overworld();
            level.setDayTime(6000);
            level.setWeatherParameters(1200000, 0, false, false);
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() - 96, 240, sp.getZ() - 64);
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState());
                for (int dy = 1; dy <= 4; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 0f, 0f);
            sp.getInventory().clearContent();
            sp.getInventory().setItem(0, arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.SILVERWOOD,
                    arcanum.staff.StaffParts.Cap.STARSILVER, "arcanum:ignis", 60f));
            sp.getInventory().setItem(1, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_SWORD.get()));
            sp.getInventory().setItem(2, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_PICKAXE.get()));
            sp.getInventory().setItem(3, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.ETHER_STEEL_AXE.get()));
            server.tickRateManager().setTickRate(2f);
        });
    }

    private static void handsStep(Minecraft mc, String step) {
        if (mc.player == null) return;
        var use = mc.options.keyUse.getKey();
        if (step.startsWith("slot ")) mc.player.getInventory().selected = Integer.parseInt(step.substring(5));
        else if (step.startsWith("shot ")) {
            ArcanumMod.LOG.info("Arcanum debug: hands {} swinging {} swingTime {} attack {} using {}", step.substring(5), mc.player.swinging,
                    mc.player.swingTime, mc.player.getAttackAnim(1f), mc.player.isUsingItem());
            shot(mc, step.substring(5));
        }
        else if (step.equals("swing")) mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        else if (step.startsWith("pose ")) { // поза удара — заморожена на доле хода; след — на той же доле пути
            String[] a = step.split(" ");
            Strike st = Strike.valueOf(a[1]);
            boolean fresh = HandAnimations.debugP < 0f || HandAnimations.debugStrike != st;
            HandAnimations.debugStrike = st;
            HandAnimations.debugP = Float.parseFloat(a[2]);
            StrikeFx.Ribbon.freeze = Math.max(0.02f, HandAnimations.strikeTravel(HandAnimations.debugP));
            if (fresh) HandAnimations.debugTrail(mc, mc.player, mc.player.getMainHandItem(), st, false);
        } else if (step.equals("unpose")) {
            HandAnimations.debugP = -1f;
            StrikeFx.Ribbon.freeze = -1f;
        }
        else if (step.equals("target") || step.equals("untarget")) { // п. 4.81: зомби без ИИ перед игроком — для отклика попадания
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            boolean add = step.equals("target");
            if (server != null) server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) return;
                var level = sp.serverLevel();
                level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, sp.getBoundingBox().inflate(8)).forEach(net.minecraft.world.entity.Entity::discard);
                if (!add) return;
                var z = net.minecraft.world.entity.EntityType.HUSK.create(level); // кадавр днём не горит
                if (z == null) return;
                z.moveTo(sp.getX(), sp.getY(), sp.getZ() + 2.2, 180f, 0f);
                z.setNoAi(true);
                z.setPersistenceRequired();
                level.addFreshEntity(z);
            });
        } else if (step.equals("hit")) { // удар по зомби, как ЛКМ: атака на сервер и взмах
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.monster.Zombie z && z.distanceTo(mc.player) < 5 && mc.gameMode != null) {
                    mc.gameMode.attack(mc.player, z);
                    mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                    break;
                }
            }
        }
        else if (step.equals("use")) {
            // удержание только на клиенте: клавиша «нажата», чтобы игра не отпустила предмет на следующем тике
            net.minecraft.client.KeyMapping.set(use, true);
            mc.player.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
        } else if (step.equals("stop")) {
            net.minecraft.client.KeyMapping.set(use, false);
            mc.player.stopUsingItem();
        } else if (step.equals("front")) {
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            mc.options.hideGui = true;
        }
        else if (step.equals("done")) {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            var server = mc.getSingleplayerServer();
            if (server != null) server.execute(() -> server.tickRateManager().setTickRate(20f));
            ArcanumMod.LOG.info("Arcanum debug: hands done");
            done = true;
        }
    }

    /** -PdebugArg=trophies (п. 4.112): вместо оружия п. 4.111 — трофеи боссов, их удары и приёмы (объявлен до WEAPONS). */
    private static final boolean TROPHIES = System.getProperty("arcanum.debugArg", "").equals("trophies");
    private static final String[][] WEAPONS = weaponsPlan();

    /**
     * Сцена weapons (п. 4.111): в слотах 0–8 кинжал, копьё, коса, молот, лук, янтарные кирка, топор, лопата и железный
     * меч для сравнения. Каждый — в руке и удар покадрово (поза заморожена); лук натянут на половину и полностью;
     * затем настоящие действия (клавиша «использовать» зажата — сервер тоже их видит): выстрел, бросок, удар о землю;
     * брошенные копья — висящее сбоку и воткнутое; от третьего лица спереди.
     */
    private static String[][] weaponsPlan() {
        if (TROPHIES) return trophiesPlan();
        java.util.List<String[]> plan = new java.util.ArrayList<>();
        int t = 0;
        String[][] items = {{"0", "STAB", "dagger"}, {"1", "THRUST", "spear"}, {"2", "REAP", "scythe"}, {"3", "SLAM", "hammer"},
                {"4", "", "bow"}, {"5", "TOOL", "amber_pick"}, {"6", "CHOP", "amber_axe"}, {"7", "", "amber_shovel"}, {"8", "", "iron_sword"}};
        float[] ps = {0.15f, 0.35f, 0.55f, 0.8f};
        // -PdebugArg=actions — только настоящие действия (лук, бросок, удар о землю) и вид спереди, без покадровых поз
        if (System.getProperty("arcanum.debugArg", "").equals("actions")) items = new String[0][];
        for (String[] it : items) {
            plan.add(new String[]{String.valueOf(t), "slot " + it[0]});
            t += 14; // предмет поднимается в руку (при 2 тиках в секунду — дольше)
            plan.add(new String[]{String.valueOf(t), "shot wfp_" + it[2]});
            t += 1;
            if (it[1].isEmpty()) continue;
            for (int i = 0; i < ps.length; i++) {
                plan.add(new String[]{String.valueOf(t), "pose " + it[1] + " " + ps[i]});
                t += 3;
                plan.add(new String[]{String.valueOf(t), "shot wfp_" + it[2] + "_" + i});
                t += 1;
            }
            plan.add(new String[]{String.valueOf(t), "unpose"});
            t += 3;
        }
        String[][] rest = {
                {"0", "slot 4"}, {"4", "bowpull 0.5"}, {"7", "shot wfp_bow_half"}, {"8", "bowpull 1"}, {"11", "shot wfp_bow_full"},
                {"12", "bowpull -1"},
                {"14", "hold"}, {"22", "shot wfp_bow_draw_a"}, {"36", "shot wfp_bow_draw_b"}, {"37", "release"}, {"39", "shot wfp_bow_arrow_a"},
                {"41", "shot wfp_bow_arrow_b"},
                {"46", "slot 1"}, {"52", "hold"}, {"62", "shot wfp_spear_aim"}, {"63", "release"}, {"65", "shot wfp_spear_fly_a"},
                {"68", "shot wfp_spear_fly_b"},
                {"74", "slot 3"}, {"80", "hold"}, {"92", "shot wfp_hammer_charge"}, {"93", "release"}, {"94", "shot wfp_slam_a"},
                {"96", "shot wfp_slam_b"}, {"99", "shot wfp_slam_c"},
                {"104", "spears"}, {"110", "shot wspears_a"}, {"111", "look_down"}, {"114", "shot wspears_b"}, {"115", "look_level"}, {"116", "unspears"},
                {"118", "front"}, {"119", "slot 0"}, {"125", "shot wtp_dagger"}, {"126", "pose STAB 0.4"}, {"129", "shot wtp_dagger_stab"},
                {"130", "unpose"}, {"131", "slot 1"}, {"137", "shot wtp_spear"}, {"138", "pose THRUST 0.45"}, {"141", "shot wtp_spear_thrust"},
                {"142", "unpose"}, {"143", "slot 2"}, {"149", "shot wtp_scythe"}, {"150", "pose REAP 0.45"}, {"153", "shot wtp_scythe_reap"},
                {"154", "unpose"}, {"155", "slot 3"}, {"161", "shot wtp_hammer"}, {"162", "pose SLAM 0.3"}, {"165", "shot wtp_hammer_raise"},
                {"166", "pose SLAM 0.6"}, {"169", "shot wtp_hammer_slam"}, {"170", "unpose"}, {"171", "slot 4"}, {"177", "shot wtp_bow"},
                {"178", "slot 6"}, {"184", "shot wtp_amber_axe"}, {"186", "done"}};
        for (String[] r : rest) plan.add(new String[]{String.valueOf(t + Integer.parseInt(r[0])), r[1]});
        return plan.toArray(new String[0][]);
    }

    /**
     * Трофеи боссов (п. 4.112): копьё, хлыст, кистень, игла в слотах 0–3 — каждый в руке и удар покадрово; затем
     * настоящие приёмы (клавиша «использовать»): разлом копья, рывок хлыста к стене, набат кистеня, стежок иглы сквозь
     * свиней; от третьего лица спереди.
     */
    private static String[][] trophiesPlan() {
        java.util.List<String[]> plan = new java.util.ArrayList<>();
        int t = 0;
        String[][] items = {{"0", "THRUST", "t_spear"}, {"1", "LASH", "t_whip"}, {"2", "SLAM", "t_flail"}, {"3", "STAB", "t_rapier"}};
        float[] ps = {0.15f, 0.35f, 0.55f, 0.8f};
        for (String[] it : items) {
            plan.add(new String[]{String.valueOf(t), "slot " + it[0]});
            t += 14;
            plan.add(new String[]{String.valueOf(t), "shot wfp_" + it[2]});
            t += 1;
            for (int i = 0; i < ps.length; i++) {
                plan.add(new String[]{String.valueOf(t), "pose " + it[1] + " " + ps[i]});
                t += 3;
                plan.add(new String[]{String.valueOf(t), "shot wfp_" + it[2] + "_" + i});
                t += 1;
            }
            plan.add(new String[]{String.valueOf(t), "unpose"});
            t += 3;
        }
        String[][] rest = {
                {"0", "slot 0"}, {"6", "look_down"}, {"7", "hold"}, {"20", "shot wfp_t_spear_charge"}, {"21", "release"},
                {"22", "shot wfp_t_rift_a"}, {"24", "shot wfp_t_rift_b"}, {"28", "shot wfp_t_rift_c"}, {"30", "look_level"},
                {"34", "slot 1"}, {"40", "hold"}, {"41", "release"}, {"42", "shot wfp_t_lash_a"}, {"44", "shot wfp_t_lash_b"},
                {"50", "pigs"}, {"52", "slot 2"}, {"58", "hold"}, {"70", "shot wfp_t_flail_charge"}, {"71", "release"},
                {"72", "shot wfp_t_toll_a"}, {"74", "shot wfp_t_toll_b"}, {"77", "shot wfp_t_toll_c"},
                {"82", "pigs"}, {"84", "slot 3"}, {"90", "hold"}, {"91", "release"}, {"92", "shot wfp_t_stitch_a"},
                {"93", "look_back"}, {"95", "shot wfp_t_stitch_b"}, {"98", "shot wfp_t_stitch_c"},
                {"102", "home"}, {"104", "front"}, {"105", "slot 0"}, {"111", "shot wtp_t_spear"}, {"112", "pose THRUST 0.45"}, {"115", "shot wtp_t_spear_thrust"},
                {"116", "unpose"}, {"117", "slot 1"}, {"123", "shot wtp_t_whip"}, {"124", "pose LASH 0.45"}, {"127", "shot wtp_t_whip_lash"},
                {"128", "unpose"}, {"129", "slot 2"}, {"135", "shot wtp_t_flail"}, {"136", "pose SLAM 0.3"}, {"139", "shot wtp_t_flail_raise"},
                {"140", "unpose"}, {"141", "slot 3"}, {"147", "shot wtp_t_rapier"}, {"148", "pose STAB 0.4"}, {"151", "shot wtp_t_rapier_stab"},
                {"152", "unpose"}, {"154", "done"}};
        for (String[] r : rest) plan.add(new String[]{String.valueOf(t + Integer.parseInt(r[0])), r[1]});
        return plan.toArray(new String[0][]);
    }

    private static net.minecraft.core.BlockPos trophyBase;

    /**
     * Игрок — обратно на исходную точку лицом вперёд (хлыст и стежок уносят его к стене), прежние свиньи убираются;
     * pigs — две новые свиньи без ИИ впереди.
     */
    private static void trophyPigs(Minecraft mc, boolean pigs) {
        mc.player.setYRot(0f);
        mc.player.yRotO = 0f;
        mc.player.setXRot(0f);
        mc.player.xRotO = 0f;
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (trophyBase != null) {
                sp.teleportTo(level, trophyBase.getX() + 0.5, trophyBase.getY() + 1, trophyBase.getZ() + 0.5, 0f, 0f);
                sp.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            }
            level.getEntitiesOfClass(net.minecraft.world.entity.animal.Pig.class, sp.getBoundingBox().inflate(30))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            if (pigs) for (double dz : new double[]{3.0, 5.0}) {
                var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                if (pig == null) continue;
                pig.setNoAi(true);
                pig.moveTo(sp.getX() + (dz > 4 ? 0.8 : -0.6), sp.getY(), sp.getZ() + dz, 180f, 0f);
                level.addFreshEntity(pig);
            }
        });
    }

    /** Площадка, оружие п. 4.111 в слотах 0–8, посох с эфиром (для стрел лука) и стрелы; игра — 2 тика в секунду. */
    private static void weaponsSetup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE); // подсказки управления заслоняют кадр
        mc.getToasts().clear();
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = server.overworld();
            level.setDayTime(6000);
            level.setWeatherParameters(1200000, 0, false, false);
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() - 96, 240, sp.getZ() - 64);
            for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 16; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), Math.floorMod(dx + dz, 4) == 0
                        ? net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                        : net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());
                for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 0f, 0f);
            var inv = sp.getInventory();
            inv.clearContent();
            if (TROPHIES) { // стена в 9 блоках впереди — хлыст тянет к ней игрока
                trophyBase = base;
                for (int dx = -3; dx <= 3; dx++) for (int dy = 1; dy <= 5; dy++)
                    level.setBlockAndUpdate(base.offset(dx, dy, 9), net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                net.minecraft.world.item.Item[] tr = {arcanum.core.Reg.THRESHOLD_SPEAR.get(), arcanum.core.Reg.JELLY_WHIP.get(),
                        arcanum.core.Reg.TOLL_FLAIL.get(), arcanum.core.Reg.NEEDLE_RAPIER.get()};
                for (int i = 0; i < tr.length; i++) inv.setItem(i, new net.minecraft.world.item.ItemStack(tr[i]));
                server.tickRateManager().setTickRate(2f);
                return;
            }
            net.minecraft.world.item.Item[] items = {arcanum.core.Reg.LUMINITE_DAGGER.get(), arcanum.core.Reg.STORM_QUARTZ_SPEAR.get(),
                    arcanum.core.Reg.BLIGHTGLASS_SCYTHE.get(), arcanum.core.Reg.ASH_IRON_HAMMER.get(), arcanum.core.Reg.PRISMATITE_BOW.get(),
                    arcanum.core.Reg.AMBER_PICKAXE.get(), arcanum.core.Reg.AMBER_AXE.get(), arcanum.core.Reg.AMBER_SHOVEL.get(),
                    net.minecraft.world.item.Items.IRON_SWORD};
            for (int i = 0; i < items.length; i++) inv.setItem(i, new net.minecraft.world.item.ItemStack(items[i]));
            inv.setItem(9, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, 64));
            inv.setItem(10, arcanum.staff.StaffItem.assemble(arcanum.staff.StaffParts.Shaft.SILVERWOOD,
                    arcanum.staff.StaffParts.Cap.STARSILVER, "arcanum:ignis", 200f));
            server.tickRateManager().setTickRate(2f);
        });
    }

    private static void weaponsStep(Minecraft mc, String step) {
        if (mc.player == null) return;
        var use = mc.options.keyUse.getKey();
        if (step.startsWith("bowpull ")) BowPose.debugPull = Float.parseFloat(step.substring(8));
        else if (step.equals("hold")) net.minecraft.client.KeyMapping.set(use, true); // игра сама начнёт «использовать» и сообщит серверу
        else if (step.equals("release")) net.minecraft.client.KeyMapping.set(use, false);
        else if (step.equals("pigs")) trophyPigs(mc, true);
        else if (step.equals("home")) trophyPigs(mc, false);
        else if (step.equals("look_back")) { // после стежка — назад: золотая нить и связанные свиньи
            mc.player.setYRot(180f);
            mc.player.yRotO = 180f;
            mc.player.setXRot(10f);
            mc.player.xRotO = 10f;
        }
        else if (step.equals("look_down") || step.equals("look_level")) {
            float pitch = step.equals("look_down") ? 35f : 0f;
            mc.player.setXRot(pitch);
            mc.player.xRotO = pitch;
        } else if (step.equals("spears")) { // висящее в воздухе копьё боком (видно в профиль) и воткнутое в пол наискось
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            if (server != null) server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) return;
                var level = sp.serverLevel();
                var stack = new net.minecraft.world.item.ItemStack(arcanum.core.Reg.STORM_QUARTZ_SPEAR.get());
                var hover = new arcanum.gear.ThrownSpear(level, sp, stack);
                hover.setNoGravity(true);
                hover.moveTo(sp.getX() + 0.6, sp.getEyeY() - 0.1, sp.getZ() + 3.2, 0f, 0f);
                hover.setDeltaMovement(-0.002, 0.0006, 0);
                level.addFreshEntity(hover);
                var stuck = new arcanum.gear.ThrownSpear(level, sp, stack.copy());
                stuck.moveTo(sp.getX() - 1.2, sp.getY() + 1.6, sp.getZ() + 3.0, 0f, 0f);
                stuck.setDeltaMovement(0.35, -1.2, 0.5);
                level.addFreshEntity(stuck);
            });
        } else if (step.equals("unspears")) {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            if (server != null) server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) sp.serverLevel().getEntitiesOfClass(arcanum.gear.ThrownSpear.class, sp.getBoundingBox().inflate(40))
                        .forEach(net.minecraft.world.entity.Entity::discard);
            });
        } else if (step.equals("done")) {
            net.minecraft.client.KeyMapping.set(use, false);
            BowPose.debugPull = -1f;
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            var server = mc.getSingleplayerServer();
            if (server != null) server.execute(() -> server.tickRateManager().setTickRate(20f));
            ArcanumMod.LOG.info("Arcanum debug: weapons done");
            done = true;
        } else handsStep(mc, step);
    }

    private static final int[] GEO_SHOTS = {4, 9, 14, 20, 28};
    private static final java.util.List<java.util.UUID> GEO = new java.util.ArrayList<>();
    private static int geoWait = -1, geoAsked, geoSeen = -1;

    /** Клиент уже видит шаг: у Стража идёт действие (1, 2) или он умирает (3). */
    private static boolean geoObserved(Minecraft mc, int step) {
        if (mc.level == null || GEO.isEmpty()) return false;
        for (var e : mc.level.entitiesForRendering()) {
            if (!e.getUUID().equals(GEO.get(0)) || !(e instanceof net.minecraft.world.entity.Mob g)
                    || !(e instanceof software.bernie.geckolib.animatable.GeoEntity geo)) continue;
            if (step == 3) return g.isDeadOrDying();
            var action = geo.getAnimatableInstanceCache().getManagerForId(g.getId()).getAnimationControllers().get(arcanum.boss.BossAnims.ACTION);
            return action != null && action.isPlayingTriggeredAnimation();
        }
        return false;
    }

    /**
     * Боссы на GeckoLib (п. 4.50): 0 — Страж, часовой, Мать, хорист и Ткач в ряд на площадке (без ИИ, лицом к зрителю);
     * 1 — удар о землю, удар, деление, песнь, хлыст; 2 — рывок, удар, деление, нота, новая нить; 3 — смерть.
     */
    private static double[] geoCam = new double[5];

    // ---------- Лица (п. 4.105) ----------

    /** Кто, кем (вид, голос), где глаза над ногами (блоки), насколько впереди центра, расстояние камеры, угол. */
    private record Face(String name, java.util.function.Supplier<net.minecraft.world.entity.EntityType<?>> type, String kind,
                        double aim, double fwd, double dist, int around) {}

    private static final int[] FACES_B = {6, 9, 13, 14, 15, 16, 17, 18};
    private static final Face[] FACES = {
            new Face("mother", arcanum.core.Reg.MOTHER_OF_SLIME::get, "", 2.62, 0.3, 1.5, 0),
            new Face("caustic", arcanum.core.Reg.SLIME_DAUGHTER::get, "CAUSTIC", 1.76, 0.19, 1.2, 0),
            new Face("mire", arcanum.core.Reg.SLIME_DAUGHTER::get, "MIRE", 1.8, 0.2, 1.2, 0),
            new Face("brood", arcanum.core.Reg.SLIME_DAUGHTER::get, "BROOD", 1.76, 0.19, 1.2, 0),
            new Face("healer", arcanum.core.Reg.CHOIR_SINGER::get, "HEALER", 2.28, 0.24, 1.3, 0),
            new Face("herald", arcanum.core.Reg.CHOIR_SINGER::get, "HERALD", 2.31, 0.24, 1.3, 0),
            new Face("silencer", arcanum.core.Reg.CHOIR_SINGER::get, "SILENCER", 2.42, 0.29, 1.4, 0),
            new Face("bruin", arcanum.core.Reg.HONEY_BRUIN::get, "", 1.2, 1.38, 1.6, 0),
            new Face("lynx", arcanum.core.Reg.MOON_LYNX::get, "", 0.8, 0.86, 1.1, 0),
            new Face("stag", arcanum.core.Reg.FROST_STAG::get, "", 1.62, 0.91, 1.4, 50),
            new Face("heron", arcanum.core.Reg.MIST_HERON::get, "", 1.54, 0.36, 1.0, 70),
            new Face("mossback", arcanum.core.Reg.MOSSBACK::get, "", 1.07, 1.21, 1.9, 55),
            new Face("beast", arcanum.core.Reg.CORRUPTED_BEAST::get, "", 1.02, 1.22, 1.4, 0),
            new Face("whisperer", arcanum.core.Reg.WHISPERER::get, "", 1.6, 0.27, 1.3, 0),
            new Face("stalker", arcanum.core.Reg.VEIL_STALKER::get, "", 1.93, 0.21, 1.2, 0),
            new Face("keeper", arcanum.core.Reg.GROVE_KEEPER::get, "", 2.05, 0.31, 1.6, 0),
            new Face("slime", arcanum.core.Reg.CREEPING_SLIME::get, "", 0.62, 0.52, 1.6, 0),
            new Face("wisp", arcanum.core.Reg.STORM_WISP::get, "", 0.86, 0.41, 1.9, 0),
            new Face("lurker", arcanum.core.Reg.MIRE_LURKER::get, "", 0.84, 0.36, 1.6, 0)};
    private static final java.util.List<java.util.UUID> FACE_IDS = new java.util.ArrayList<>();

    /** Ряд существ на площадке под крышей (Шепчущий тает под небом), каждое в своих 7 блоках, лицом на юг. */
    private static void facesSetup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(6000);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
            level.setWeatherParameters(6000, 0, false, false);
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() - 140, 230, sp.getZ());
            for (int dx = -4; dx <= FACES.length * 7 + 4; dx++) for (int dz = -6; dz <= 8; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                for (int dy = 1; dy <= 9; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(base.offset(dx, 10, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            }
            sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 4.5, 180f, 0f);
            FACE_IDS.clear();
            for (int i = 0; i < FACES.length; i++) {
                Face f = FACES[i];
                if (!(f.type.get().create(level) instanceof net.minecraft.world.entity.Mob e)) continue;
                if (e instanceof arcanum.boss.SlimeDaughter d) d.setKind(arcanum.boss.SlimeDaughter.Kind.valueOf(f.kind));
                if (e instanceof arcanum.boss.ChoirSinger c) c.setVoice(arcanum.boss.ChoirSinger.Voice.valueOf(f.kind));
                if (e instanceof arcanum.mob.CreepingSlime sl) sl.setSize(2, true);
                double x = base.getX() + 0.5 + i * 7, z = base.getZ() + 0.5;
                if (e instanceof arcanum.boss.MotherOfSlime m) m.setArena(net.minecraft.core.BlockPos.containing(x, base.getY() + 1, z), null);
                e.moveTo(x, base.getY() + 1, z, 0f, 0f);
                e.setNoAi(true);
                e.setNoGravity(true);
                e.setYHeadRot(0f);
                e.setYBodyRot(0f);
                level.addFreshEntity(e);
                FACE_IDS.add(e.getUUID());
            }
            ArcanumMod.LOG.info("Arcanum debug: faces — {} существ", FACE_IDS.size());
        });
    }

    /** Камера перед лицом i-го существа: точка взгляда — глаза (fwd блоков вперёд от центра), сбоку на around°. */
    private static void facesView(Minecraft mc, int i, int around) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || i >= FACE_IDS.size()) return;
        var uuid = mc.player.getUUID();
        Face f = FACES[i];
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null || !(sp.serverLevel().getEntity(FACE_IDS.get(i)) instanceof net.minecraft.world.entity.Mob e)) return;
            double yaw = Math.toRadians(e.getYRot()), a = Math.toRadians(e.getYRot() + around);
            double tx = e.getX() - Math.sin(yaw) * f.fwd, tz = e.getZ() + Math.cos(yaw) * f.fwd, ty = e.getY() + f.aim;
            double x = tx - Math.sin(a) * f.dist, z = tz + Math.cos(a) * f.dist, y = ty + 0.08;
            float camYaw = (float) Math.toDegrees(Math.atan2(-(tx - x), tz - z));
            float pitch = (float) Math.toDegrees(Math.atan2(y - ty, f.dist));
            sp.teleportTo(sp.serverLevel(), x, y - sp.getEyeHeight(), z, camYaw, pitch);
        });
    }

    /** Кадр вплотную (п. 4.101): v/2 — кто в ряду, чётный — спереди вполоборота, нечётный — сзади; v < 0 — назад в центр дуги. */
    private static void geoClose(Minecraft mc, int v) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        boolean mobs = SCREEN.equals("geo_mobs");
        double[] dist = mobs ? new double[]{3.4, 3.0, 3.0, 2.4} : new double[]{2.6, 3.0, 2.6, 3.6, 4.4, 3.0};
        double[] aim = mobs ? new double[]{0.8, 1.3, 0.7, 0.5} : new double[]{1.6, 0.6, 1.6, 1.3, 2.0, 0.6};
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            if (v < 0) {
                sp.teleportTo(sp.serverLevel(), geoCam[0], geoCam[1], geoCam[2], (float) geoCam[3], (float) geoCam[4]);
                return;
            }
            int who = v / 2;
            if (who < GEO.size() && sp.serverLevel().getEntity(GEO.get(who)) instanceof net.minecraft.world.entity.Mob e)
                view(sp, e, v % 2 == 0 ? 28 : 160, dist[who], aim[who]);
        });
    }

    private static void geoStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            if (step == 0) {
                level.setDayTime(6000);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var base = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 240, sp.getZ());
                for (int dx = -16; dx <= 16; dx++) for (int dz = -9; dz <= 9; dz++) {
                    level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                    for (int dy = 1; dy <= 13; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(base.offset(dx, 14, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState()); // крыша: Шепчущий тает под небом
                }
                // зритель в центре дуги, существа на ней лицом к нему; Монокль — чтобы видеть Шепчущего.
                // geo — пятеро боссов в 10 блоках, geo_mobs — порченые мобы в 4.5 блока
                // geo_fauna (п. 4.75) — существа мира в 7 блоках: мотылёк, Друзник Воды, Грозовик, Хранитель, скат, Друзник Пламени
                boolean mobs = SCREEN.equals("geo_mobs"), fauna = SCREEN.equals("geo_fauna");
                double cx = base.getX() + 0.5, cz = base.getZ() - 7.5, radius = mobs ? 6 : fauna ? 6 : 10;
                sp.teleportTo(level, cx, base.getY() + (mobs ? 0.4 : fauna ? 3.2 : 1.8), cz, 0f, mobs ? 18f : fauna ? 26f : 4f);
                geoCam = new double[]{cx, base.getY() + (mobs ? 0.4 : fauna ? 3.2 : 1.8), cz, 0, mobs ? 18 : fauna ? 26 : 4};
                sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(arcanum.core.Reg.MONOCLE.get()));
                net.minecraft.world.entity.EntityType<?>[] types = mobs
                        ? new net.minecraft.world.entity.EntityType<?>[]{arcanum.core.Reg.CORRUPTED_BEAST.get(), arcanum.core.Reg.WHISPERER.get(),
                                arcanum.core.Reg.TUMOR.get(), arcanum.core.Reg.CREEPING_SLIME.get()}
                        : fauna ? new net.minecraft.world.entity.EntityType<?>[]{arcanum.core.Reg.ETHER_MOTH.get(), arcanum.core.Reg.SHARDBACK.get(),
                                arcanum.core.Reg.STORM_WISP.get(), arcanum.core.Reg.GROVE_KEEPER.get(), arcanum.core.Reg.VOID_RAY.get(),
                                arcanum.core.Reg.SHARDBACK.get()}
                        : new net.minecraft.world.entity.EntityType<?>[]{arcanum.core.Reg.THRESHOLD_GUARDIAN.get(), arcanum.core.Reg.THRESHOLD_SENTINEL.get(),
                                arcanum.core.Reg.MOTHER_OF_SLIME.get(), arcanum.core.Reg.CHOIR_SINGER.get(), arcanum.core.Reg.WORLD_WEAVER.get()};
                int[] angles = mobs ? new int[]{45, 15, -15, -45} : fauna ? new int[]{50, 30, 10, -10, -30, -50} : new int[]{40, 20, 0, -20, -40};
                for (int i = 0; i < types.length; i++) {
                    if (!(types[i].create(level) instanceof net.minecraft.world.entity.Mob e)) continue;
                    double a = Math.toRadians(angles[i]), x = cx + radius * Math.sin(a), z = cz + radius * Math.cos(a);
                    float yaw = (float) Math.toDegrees(Math.atan2(x - cx, -(z - cz)));
                    if (e instanceof arcanum.mob.EtherMoth) yaw += 65f; // вполоборота: спереди плоские крылья видны ребром
                    boolean floats = e instanceof arcanum.boss.ChoirSinger || e instanceof arcanum.boss.WorldWeaver;
                    double lift = floats ? 1.0 : e instanceof arcanum.mob.EtherMoth ? 1.3 : e instanceof arcanum.mob.StormWisp ? 1.2
                            : e instanceof arcanum.mob.VoidRay ? 1.8 : 0.0;
                    e.moveTo(x, base.getY() + 1 + lift, z, yaw, 0f);
                    if (e instanceof arcanum.mob.Shardback sb) sb.setElement(i == 1 ? "aqua" : "ignis");
                    if (e instanceof arcanum.boss.MotherOfSlime m) m.setArena(net.minecraft.core.BlockPos.containing(x, base.getY() + 1, z), null);
                    if (e instanceof arcanum.mob.CreepingSlime sl) sl.setSize(2, true);
                    e.setNoAi(true);
                    e.setYHeadRot(yaw);
                    e.setYBodyRot(yaw);
                    level.addFreshEntity(e);
                    GEO.add(e.getUUID());
                }
                return;
            }
            // замедленная съёмка: фоновое окно рисует мало кадров, при 3 тиках в секунду каждый снимок — свой кадр
            server.tickRateManager().setTickRate(3f);
            // 1 — удары и заклинания, 2 — причуды (вой, обнюхивание, разминка, хорал, намотка нити…), 3 — смерть
            String[][] actions = SCREEN.equals("geo_mobs")
                    ? new String[][]{{}, {"attack", "attack", "lash", "jiggle"}, {"howl", "whisper", "spawn", "jiggle"}}
                    : SCREEN.equals("geo_fauna")
                    ? new String[][]{{}, {"flutter", "hide", "charge", "slam", "dive", "charge"}, {"flutter", "graze", "rumble", "snare", "roll", "shake"}}
                    : new String[][]{{}, {"slam", "attack", "lash", "cast", "whip"}, {"flex", "flex", "preen", "hymn", "spin"}};
            for (int i = 0; i < GEO.size(); i++) {
                if (!(level.getEntity(GEO.get(i)) instanceof net.minecraft.world.entity.Mob e)) continue;
                if (step == 3) e.setHealth(0f);
                else if (e instanceof software.bernie.geckolib.animatable.GeoEntity g) arcanum.boss.BossAnims.play(g, actions[step][i]);
            }
            ArcanumMod.LOG.info("Arcanum debug: geo step {} — {} боссов", step, GEO.size());
        });
    }

    // ---------- Матерь Слизи и дочери (п. 4.82) ----------

    /** Кто (номер в MAIDEN_IDS: 0 — Едкая, 1 — Матерь, 2 — Тинная, 3 — Плодовитая), что, кадры (с), куда встать (0 — где стоим). */
    private record MaidenAct(int who, String anim, double[] at, int view) {}

    /** Кадр вплотную: кто (как в MaidenAct), угол к её взгляду, расстояние, высота точки взгляда над её ногами. */
    private record MaidenView(String name, int who, double around, double dist, double aim) {}

    /** п. 4.83: подол Матери — дважды с промежутком (видно, что он движется); дочери — ещё и со спины. */
    private static final MaidenView[] MAIDEN_VIEWS = {new MaidenView("lineup", 1, 0, 0, 0),
            new MaidenView("mother_front", 1, 0, 5.4, 2.0), new MaidenView("mother_34", 1, 40, 5.4, 2.0),
            new MaidenView("mother_side", 1, 90, 5.4, 2.0), new MaidenView("mother_back", 1, 180, 5.4, 2.0),
            new MaidenView("mother_skirt", 1, 25, 3.6, 0.7), new MaidenView("mother_skirt2", 1, 25, 3.6, 0.7),
            new MaidenView("caustic", 0, 0, 3.8, 1.4), new MaidenView("caustic_back", 0, 150, 3.8, 1.4),
            new MaidenView("caustic_34", 0, -45, 3.6, 1.3), new MaidenView("caustic_head", 0, 20, 2.0, 1.9),
            new MaidenView("mire", 2, 0, 3.8, 1.4), new MaidenView("mire_back", 2, 150, 3.8, 1.4),
            new MaidenView("mire_34", 2, -45, 3.6, 1.3), new MaidenView("mire_head", 2, 20, 2.1, 1.85),
            new MaidenView("brood", 3, 0, 3.8, 1.4), new MaidenView("brood_back", 3, 150, 3.8, 1.4),
            new MaidenView("brood_34", 3, -45, 3.6, 1.3), new MaidenView("brood_head", 3, 20, 2.0, 1.9)};
    private static final MaidenAct[] MAIDEN_ACTS = {
            new MaidenAct(1, "lash", new double[]{0.2, 0.35, 0.55}, 0), new MaidenAct(1, "spit", new double[]{0.25, 0.4}, 0),
            new MaidenAct(1, "embrace", new double[]{0.25, 0.5}, 0), new MaidenAct(1, "birth", new double[]{0.4, 0.65}, 0),
            new MaidenAct(1, "rain", new double[]{0.45}, 0), new MaidenAct(1, "melt", new double[]{0.15, 0.4}, 0),
            new MaidenAct(1, "rise", new double[]{0.15, 0.45}, 0), new MaidenAct(1, "preen", new double[]{0.7}, 0),
            new MaidenAct(0, "lash", new double[]{0.17, 0.3}, 120), new MaidenAct(2, "cast", new double[]{0.3}, 121)};
    private static final java.util.List<Integer> MAIDEN_IDS = new java.util.ArrayList<>();
    private static net.minecraft.core.BlockPos maidenBase = net.minecraft.core.BlockPos.ZERO, maidenHall = net.minecraft.core.BlockPos.ZERO;
    private static int maidenAct = -1, maidenChamber = -1;
    private static long maidenNext;

    /**
     * 0 — площадка и ряд (Едкая, Матерь, Тинная, Плодовитая лицом к зрителю); 1…N — кадры вплотную по MAIDEN_VIEWS;
     * 100 — Матерь вполоборота для действий, игра — 1 тик в секунду; 120, 121 — Едкая и Тинная для их действий;
     * 200 — Чертог построен, зритель в прихожей; 201 — зал от входа; 202 — колыбель; 203 — Матерь проснулась;
     * 204 — зал сверху.
     */
    private static void maidensStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0) {
                level.setDayTime(6000);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var base = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 240, sp.getZ());
                maidenBase = base;
                for (int dx = -14; dx <= 14; dx++) for (int dz = -6; dz <= 14; dz++) {
                    level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                    // до самого верха мира: площадки других сцен висят выше и заслоняют солнце
                    for (int dy = 1; base.getY() + dy < level.getMaxBuildHeight(); dy++) {
                        if (!level.getBlockState(base.offset(dx, dy, dz)).isAir()) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    }
                }
                // Матерь — в середине дальше, дочери — дугой справа ближе: виды сбоку и вполоборота (слева от неё) свободны
                double cx = base.getX() + 0.5, cz = base.getZ() - 2.5;
                int[] angles = {-18, 0, -36, -54};
                double[] radii = {6.5, 9.5, 6.5, 6.5};
                arcanum.boss.SlimeDaughter.Kind[] kinds = {arcanum.boss.SlimeDaughter.Kind.CAUSTIC, null,
                        arcanum.boss.SlimeDaughter.Kind.MIRE, arcanum.boss.SlimeDaughter.Kind.BROOD};
                MAIDEN_IDS.clear();
                for (int i = 0; i < 4; i++) {
                    arcanum.boss.SlimeMaiden e = kinds[i] == null ? arcanum.core.Reg.MOTHER_OF_SLIME.get().create(level)
                            : arcanum.core.Reg.SLIME_DAUGHTER.get().create(level);
                    if (e == null) continue;
                    if (e instanceof arcanum.boss.SlimeDaughter d) d.setKind(kinds[i]);
                    double a = Math.toRadians(angles[i]), x = cx + radii[i] * Math.sin(a), z = cz + radii[i] * Math.cos(a);
                    float yaw = (float) Math.toDegrees(Math.atan2(x - cx, -(z - cz)));
                    e.moveTo(x, base.getY() + 1, z, yaw, 0f);
                    e.setArena(net.minecraft.core.BlockPos.containing(x, base.getY() + 1, z), null);
                    e.setNoAi(true);
                    e.setYHeadRot(yaw);
                    e.setYBodyRot(yaw);
                    level.addFreshEntity(e);
                    MAIDEN_IDS.add(e.getId());
                }
                sp.teleportTo(level, cx, base.getY() + 1.6, cz, 27f, 10f);
                return;
            }
            if (step < MAIDEN_VIEWS.length || step == 100 || step == 120 || step == 121) {
                MaidenView v = step < MAIDEN_VIEWS.length ? MAIDEN_VIEWS[step] : step == 100 ? new MaidenView("act", 1, 35, 6.5, 2.0)
                        : step == 120 ? new MaidenView("act", 0, 35, 5.0, 1.4) : new MaidenView("act", 2, 25, 5.0, 1.4);
                var e = level.getEntity(MAIDEN_IDS.get(v.who()));
                if (e == null) return;
                view(sp, e, v.around(), v.dist(), v.aim());
                if (step == 100) server.tickRateManager().setTickRate(1f);
                return;
            }
            if (step == 200) {
                server.tickRateManager().setTickRate(20f);
                var c = new net.minecraft.core.BlockPos(maidenBase.getX() + 160, arcanum.underside.MotherChamber.FLOOR_Y, maidenBase.getZ());
                maidenHall = c;
                arcanum.underside.MotherChamber.ensure(level, c);
                var at = arcanum.underside.MotherChamber.arrival(c);
                sp.teleportTo(level, at.getX() + 0.5, at.getY() + 0.3, at.getZ() + 0.5, 180f, 6f);
                ArcanumMod.LOG.info("Arcanum debug: maidens chamber at {} built {}", c, arcanum.underside.MotherChamber.built(level, c));
                return;
            }
            var c = maidenHall;
            var cradle = arcanum.underside.MotherChamber.cradle(c);
            switch (step) {
                case 201 -> sp.teleportTo(level, c.getX() + 0.5, c.getY() + 2.2, c.getZ() + 13.5, 180f, 8f);
                case 202 -> sp.teleportTo(level, cradle.getX() + 0.5, cradle.getY() - 0.6, cradle.getZ() + 4.5, 180f, 12f);
                case 203 -> {
                    var m = arcanum.underside.MotherChamber.awaken(level, cradle);
                    if (m != null) m.setNoAi(true);
                    sp.teleportTo(level, c.getX() + 0.5, c.getY() + 1.6, c.getZ() - 2.5, 180f, 4f);
                }
                case 204 -> sp.teleportTo(level, c.getX() + 0.5, c.getY() + 6.8, c.getZ() + 9.5, 180f, 30f);
                default -> {
                }
            }
        });
    }

    /** Встать в dist блоках от существа под углом around к его взгляду (0 — прямо перед ним), смотреть на высоту aim над его ногами. */
    private static void view(net.minecraft.server.level.ServerPlayer sp, net.minecraft.world.entity.Entity e, double around, double dist, double aim) {
        double a = Math.toRadians(e.getYRot() + around);
        double x = e.getX() - Math.sin(a) * dist, z = e.getZ() + Math.cos(a) * dist;
        double eye = e.getY() + aim + dist * Math.tan(Math.toRadians(6));
        float yaw = (float) Math.toDegrees(Math.atan2(-(e.getX() - x), e.getZ() - z));
        float pitch = (float) Math.toDegrees(Math.atan2(eye - (e.getY() + aim), dist));
        sp.teleportTo(sp.serverLevel(), x, eye - sp.getEyeHeight(), z, yaw, pitch);
    }

    // ---------- Безмолвный Хор (п. 4.85) ----------

    /** Кадры вплотную: кто (0 — Глушитель, 1 — Вестник, 2 — Целитель), угол к взгляду, расстояние, высота точки взгляда. */
    private static final MaidenView[] CHOIR_VIEWS = {new MaidenView("silencer", 0, 0, 4.6, 1.8), new MaidenView("silencer_34", 0, 40, 4.8, 1.8),
            new MaidenView("herald", 1, 0, 5.0, 2.0), new MaidenView("herald_34", 1, 40, 5.6, 2.0), new MaidenView("herald_back", 1, 180, 5.6, 2.0),
            new MaidenView("healer", 2, 0, 4.6, 1.8), new MaidenView("healer_34", 2, -40, 4.8, 1.8)};
    /** Жесты (кадры по времени от запуска) и песни на деле («fx» — волна тишины, вопль и ноты, игра — 1 тик в секунду). */
    private static final MaidenAct[] CHOIR_ACTS = {
            new MaidenAct(0, "cast", new double[]{0.2, 0.35}, 110), new MaidenAct(1, "cast", new double[]{0.2, 0.35}, 111),
            new MaidenAct(1, "call", new double[]{0.4}, 0), new MaidenAct(2, "cast", new double[]{0.3}, 112),
            new MaidenAct(2, "note", new double[]{0.15}, 0), new MaidenAct(-1, "chorus", new double[]{0.45, 0.9}, 113),
            new MaidenAct(-1, "fx", new double[]{0.15, 0.3, 0.45}, 113)};
    private static final java.util.List<Integer> CHOIR_IDS = new java.util.ArrayList<>();
    private static int choirPig = -1, choirAct = -1, choirHall = -1;
    private static long choirNext;
    private static net.minecraft.core.BlockPos choirBase = net.minecraft.core.BlockPos.ZERO, choirCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — площадка, три голоса в ряд лицом к зрителю (без ИИ), свинья-мишень; 1…N — кадры вплотную по CHOIR_VIEWS;
     * 100 — игра 1 тик в секунду; 110–112 — Глушитель, Вестник, Целитель вполоборота; 113 — все трое издали;
     * 150 — песни на деле: волна тишины Глушителя, вопль Вестника, ноты Целителя в свинью; 200 — Собор построен,
     * зритель в прихожей (игра снова 20 тиков); 201 — неф от входа; 202 — аналой; 203 — Хор нисходит; 204 — неф сверху.
     */
    private static void choirStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0) {
                level.setDayTime(6000);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var base = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 240, sp.getZ());
                choirBase = base;
                for (int dx = -14; dx <= 14; dx++) for (int dz = -6; dz <= 14; dz++) {
                    level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                    for (int dy = 1; dy <= 10; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                double cx = base.getX() + 0.5, cz = base.getZ() - 2.5;
                int[] angles = {24, 0, -24};
                CHOIR_IDS.clear();
                var id = java.util.UUID.randomUUID();
                for (int i = 0; i < 3; i++) {
                    var e = arcanum.core.Reg.CHOIR_SINGER.get().create(level);
                    if (e == null) continue;
                    e.setChoir(id);
                    e.setVoice(arcanum.boss.ChoirSinger.Voice.values()[i]);
                    double a = Math.toRadians(angles[i]), x = cx + 8 * Math.sin(a), z = cz + 8 * Math.cos(a);
                    float yaw = (float) Math.toDegrees(Math.atan2(x - cx, -(z - cz)));
                    e.moveTo(x, base.getY() + 1.6, z, yaw, 0f);
                    e.setArena(net.minecraft.core.BlockPos.containing(x, base.getY() + 1, z), null);
                    e.setNoAi(true);
                    e.setYHeadRot(yaw);
                    e.setYBodyRot(yaw);
                    level.addFreshEntity(e);
                    CHOIR_IDS.add(e.getId());
                }
                var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                if (pig != null) {
                    pig.moveTo(cx + 1.5, base.getY() + 1, cz + 3.5, 180f, 0f);
                    pig.setNoAi(true);
                    pig.setInvulnerable(true);
                    level.addFreshEntity(pig);
                    choirPig = pig.getId();
                }
                sp.teleportTo(level, cx, base.getY() + 2.2, cz, 0f, 8f);
                return;
            }
            if (step <= CHOIR_VIEWS.length || (step >= 110 && step <= 113)) {
                MaidenView v = step <= CHOIR_VIEWS.length ? CHOIR_VIEWS[step - 1] : step == 113 ? new MaidenView("wide", 1, 0, 11, 1.8)
                        : new MaidenView("act", step - 110, 35, 6.2, 1.9);
                var e = level.getEntity(CHOIR_IDS.get(v.who()));
                if (e == null) return;
                view(sp, e, v.around(), v.dist(), v.aim());
                return;
            }
            if (step == 100) {
                server.tickRateManager().setTickRate(1f);
                return;
            }
            if (step == 150) {
                var pig = level.getEntity(choirPig);
                for (int i = 0; i < CHOIR_IDS.size(); i++) {
                    if (!(level.getEntity(CHOIR_IDS.get(i)) instanceof arcanum.boss.ChoirSinger c) || !(pig instanceof net.minecraft.world.entity.LivingEntity t)) continue;
                    switch (c.voice()) {
                        case SILENCER -> c.hushWave(level);
                        case HERALD -> c.shriek(level, t);
                        case HEALER -> {
                            c.note(level, t);
                            c.lullaby(level);
                        }
                    }
                }
                return;
            }
            if (step == 200) {
                server.tickRateManager().setTickRate(20f);
                var c = new net.minecraft.core.BlockPos(choirBase.getX() + 160, arcanum.underside.ChoirCathedral.FLOOR_Y, choirBase.getZ());
                choirCenter = c;
                arcanum.underside.ChoirCathedral.ensure(level, c);
                var at = arcanum.underside.ChoirCathedral.arrival(c);
                sp.teleportTo(level, at.getX() + 0.5, at.getY() + 0.3, at.getZ() + 0.5, 180f, 4f);
                ArcanumMod.LOG.info("Arcanum debug: choir cathedral at {} built {}", c, arcanum.underside.ChoirCathedral.built(level, c));
                return;
            }
            var c = choirCenter;
            var lectern = arcanum.underside.ChoirCathedral.lectern(c);
            switch (step) {
                case 201 -> sp.teleportTo(level, c.getX() + 0.5, c.getY() + 2.4, c.getZ() + 15.5, 180f, 6f);
                case 202 -> sp.teleportTo(level, lectern.getX() + 0.5, lectern.getY() - 0.4, lectern.getZ() + 4.5, 180f, 14f);
                case 203 -> {
                    arcanum.underside.ChoirCathedral.awaken(level, lectern);
                    sp.teleportTo(level, c.getX() + 0.5, c.getY() + 2.0, c.getZ() + 9.5, 180f, -4f);
                }
                case 204 -> sp.teleportTo(level, c.getX() + 0.5, c.getY() + 9.0, c.getZ() + 13.5, 180f, 28f);
                default -> {
                }
            }
        });
    }

    // ---------- п. 4.97: Собор — убранство и совместные песни Хора ----------

    private static final String[] CATH_VIEWS = {"cath_nave", "cath_organ", "cath_rose", "cath_columns", "cath_pews", "cath_top", "cath_window"};
    /** Совместные песни на деле: орган (две волны), колокол (три удара и удар), плач витражей Вестника. */
    private static final MaidenAct[] CATH_ACTS = {
            new MaidenAct(-1, "organ", new double[]{0.6, 1.45, 1.9, 3.2, 3.6}, 120),
            new MaidenAct(-1, "toll", new double[]{0.5, 1.6, 2.55, 2.75}, 121),
            new MaidenAct(-1, "lament", new double[]{0.45, 0.8, 1.2}, 122)};
    private static final java.util.List<Integer> CATH_IDS = new java.util.ArrayList<>();
    private static int cathAct = -1;
    private static long cathNext;
    private static net.minecraft.core.BlockPos cathCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — зритель над местом Собора; 1 — Собор построен, Хор (без ИИ) по кругу, свиньи на дорожках органа и в круге;
     * 10… — виды (CATH_VIEWS); 100 — игра 1 тик в секунду; 120–122 — камеры к органу, колоколу, витражам; 150… — песни.
     */
    private static void cathStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            var c = cathCenter;
            if (step == 0) {
                level.setDayTime(6000);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                c = new net.minecraft.core.BlockPos((int) sp.getX() + 160, arcanum.underside.ChoirCathedral.FLOOR_Y, (int) sp.getZ());
                cathCenter = c;
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 34, c.getZ() + 0.5, 0f, 90f);
                return;
            }
            if (step == 1) {
                arcanum.underside.ChoirCathedral.ensure(level, c);
                arcanum.underside.ChoirCathedral.decorate(level, c); // мир сцены живёт между запусками — убранство заново
                var lectern = arcanum.underside.ChoirCathedral.lectern(c);
                CATH_IDS.clear();
                var choir = arcanum.underside.ChoirCathedral.awaken(level, lectern);
                var hall = net.minecraft.world.phys.Vec3.atBottomCenterOf(arcanum.underside.ChoirCathedral.hall(c));
                for (int i = 0; i < choir.size(); i++) {
                    var s = choir.get(i);
                    s.setNoAi(true);
                    double a = Math.toRadians(150 + i * 120);
                    double x = hall.x + Math.sin(a) * 5.5, z = hall.z + Math.cos(a) * 5.5;
                    float yaw = (float) Math.toDegrees(Math.atan2(-(hall.x - x), hall.z - z));
                    s.moveTo(x, hall.y + 1.5, z, yaw, 0f);
                    s.setYHeadRot(yaw);
                    s.setYBodyRot(yaw);
                    CATH_IDS.add(s.getId());
                }
                // свиньи: на дорожках органа (через одну — первая и вторая волна) и в круге колокола
                double[][] pigs = {{-4.5, 3}, {-1.5, 5}, {1.5, 3}, {4.5, 5}, {0.5, -6}, {7.5, 9}};
                for (double[] q : pigs) {
                    var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                    if (pig == null) continue;
                    pig.moveTo(c.getX() + 0.5 + q[0], c.getY() + 1, c.getZ() + 0.5 + q[1], 180f, 0f);
                    pig.setNoAi(true);
                    pig.setInvulnerable(false);
                    level.addFreshEntity(pig);
                }
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 2.4, c.getZ() + 15.5, 180f, 6f);
                ArcanumMod.LOG.info("Arcanum debug: cathedral at {} decorated {}", c, arcanum.underside.ChoirCathedral.decorated(level, c));
                return;
            }
            double cx = c.getX() + 0.5, cy = c.getY(), cz = c.getZ() + 0.5;
            switch (step) {
                case 10 -> lookFrom(sp, cx, cy + 2.6, cz + 15.5, cx, cy + 4, cz - 10); // неф от входа
                case 11 -> lookFrom(sp, cx, cy + 4.5, cz - 7, cx, cy + 6.5, cz - 22); // орган и аналой
                case 12 -> lookFrom(sp, cx, cy + 3.5, cz - 6, cx, cy + 8.5, cz + 17); // роза над входом
                case 13 -> lookFrom(sp, cx - 3.5, cy + 2.2, cz - 2, cx + 7, cy + 6, cz + 1); // колонна пучком
                case 14 -> lookFrom(sp, cx + 6, cy + 5, cz + 6, cx - 1, cy + 1, cz + 13); // скамьи и дорожка
                case 15 -> lookFrom(sp, cx, cy + 13, cz + 15, cx, cy + 1, cz - 6); // неф сверху
                case 16 -> lookFrom(sp, cx + 1, cy + 4.5, cz + 5, cx + 10, cy + 5.5, cz + 3); // витраж шёпота вблизи
                case 100 -> server.tickRateManager().setTickRate(1f);
                case 120 -> lookFrom(sp, cx + 1.5, cy + 11, cz + 15.5, cx, cy + 1, cz - 10); // орган: дорожки вдоль нефа
                case 121 -> lookFrom(sp, cx, cy + 12, cz + 15.5, cx, cy + 2, cz - 3); // колокол и круг
                case 122 -> lookFrom(sp, cx + 1, cy + 4.5, cz + 7, cx + 10, cy + 5.5, cz + 3); // витраж шёпота плачет
                default -> {
                    if (step < 150 || step - 150 >= CATH_ACTS.length) return;
                    var lectern = arcanum.underside.ChoirCathedral.lectern(c);
                    var choir = arcanum.underside.ChoirCathedral.choir(level, lectern);
                    if (choir.isEmpty()) return;
                    var s = choir.get(0);
                    switch (CATH_ACTS[step - 150].anim()) {
                        case "organ" -> s.organ(level, arcanum.underside.ChoirCathedral.organOrigin(c), new net.minecraft.world.phys.Vec3(0, 0, 1),
                                arcanum.underside.ChoirCathedral.ORGAN_LENGTH);
                        case "toll" -> s.toll(level, net.minecraft.world.phys.Vec3.atBottomCenterOf(arcanum.underside.ChoirCathedral.hall(c)),
                                arcanum.boss.logic.BossMath.TOLL_RADIUS, arcanum.underside.ChoirCathedral.bell(c));
                        case "lament" -> s.lament(level, arcanum.boss.ChoirSinger.Voice.HERALD, arcanum.underside.ChoirCathedral.windows(c, 1));
                        default -> {
                        }
                    }
                }
            }
        });
    }

    // ---------- Страж Порога (п. 4.86) ----------

    /** Кадры вплотную: кто (0 — Страж, 1 — Привратник), угол к взгляду, расстояние, высота точки взгляда. */
    private static final MaidenView[] GUARD_VIEWS = {new MaidenView("guardian", 0, 0, 8.5, 2.2), new MaidenView("guardian_34", 0, 40, 8.5, 2.2),
            new MaidenView("guardian_side", 0, 90, 8.5, 2.2), new MaidenView("guardian_back", 0, 180, 8.5, 2.6),
            new MaidenView("guardian_back34", 0, 145, 8.0, 2.6), new MaidenView("guardian_head", 0, 20, 4.6, 3.2),
            new MaidenView("guardian_legs", 0, 25, 5.2, 0.9), new MaidenView("sentinel", 1, 0, 4.2, 1.1),
            new MaidenView("sentinel_34", 1, 40, 4.2, 1.1), new MaidenView("sentinel_back", 1, 160, 4.2, 1.1)};
    /** Движения Стража и Привратника (кадры по времени от запуска), затем удары на деле: «fx_…», игра — 1 тик в секунду. */
    private static final MaidenAct[] GUARD_ACTS = {
            new MaidenAct(0, "attack", new double[]{0.2, 0.35}, 110), new MaidenAct(0, "slam", new double[]{0.35, 0.6, 0.85}, 0),
            new MaidenAct(0, "chain", new double[]{0.15, 0.3, 0.5}, 0), new MaidenAct(0, "roar", new double[]{0.35, 0.8}, 0),
            new MaidenAct(0, "dash", new double[]{0.2, 0.4}, 0), new MaidenAct(0, "sweep", new double[]{0.4, 1.4}, 0),
            // п. 4.94
            new MaidenAct(0, "fissure", new double[]{0.3, 0.5}, 0), new MaidenAct(0, "throw", new double[]{0.3, 0.55, 0.75, 0.95, 1.05}, 0),
            new MaidenAct(0, "gate", new double[]{0.35, 0.95, 1.15}, 0), new MaidenAct(0, "emerge", new double[]{0.2, 0.35, 0.55}, 0),
            new MaidenAct(0, "leap", new double[]{0.6, 1.0, 1.6}, 0), new MaidenAct(0, "volley", new double[]{0.3, 0.6}, 0),
            new MaidenAct(1, "attack", new double[]{0.2, 0.32}, 111), new MaidenAct(1, "guard", new double[]{0.35}, 0)};
    /** п. 4.94: удары на деле по свинье-мишени (кадры — секунды игры при 20 тиках в секунду; игра — 1 тик в секунду). */
    private static final MaidenAct[] GUARD_FX_ACTS = {
            new MaidenAct(0, "fx_fissure", new double[]{0.65, 1.0, 1.5, 2.1, 2.8}, 115), new MaidenAct(0, "fx_boulder", new double[]{0.5, 0.9, 1.4, 2.2}, 0),
            new MaidenAct(0, "fx_gate", new double[]{0.5, 1.2, 1.6, 2.0}, 0), new MaidenAct(0, "fx_leap", new double[]{0.5, 1.1, 1.65, 1.85}, 0),
            new MaidenAct(0, "fx_volley", new double[]{0.55, 0.85, 1.25}, 0), new MaidenAct(0, "fx_slam", new double[]{0.1, 0.25, 0.45}, 112),
            new MaidenAct(0, "fx_rocks", new double[]{0.15, 1.05}, 0), new MaidenAct(0, "fx_phase2", new double[]{0.15, 0.6}, 0),
            new MaidenAct(0, "fx_twin", new double[]{0.3, 0.9}, 114)};
    // ---------- п. 4.95: арены лабиринта ----------
    private static final String[] LAIR_NAMES = {"caustic", "mire", "brood", "silencer", "herald", "healer"};
    /** Удары дочерей: who — комната (0–2), anim — действие, view — камера (130 + комната). */
    private static final MaidenAct[] LAIR_ACTS = {
            new MaidenAct(0, "leap", new double[]{0.3, 0.75, 1.1, 1.4, 1.7}, 130), new MaidenAct(0, "crystals", new double[]{0.5, 0.9, 1.3, 1.8}, 0),
            new MaidenAct(0, "acid", new double[]{0.45, 1.0, 1.6, 2.6}, 130),
            new MaidenAct(1, "reeds", new double[]{0.5, 0.7, 0.9, 1.15}, 131), new MaidenAct(1, "bog", new double[]{0.4, 1.0, 1.55, 1.9}, 0),
            new MaidenAct(2, "eggs", new double[]{0.6, 1.4, 3.0, 5.7}, 132), new MaidenAct(2, "pollen", new double[]{0.3, 0.6, 0.75, 1.0}, 0),
            // п. 4.95: голоса-солисты (комнаты 3–5): веер нот и особая песнь
            new MaidenAct(3, "volley", new double[]{0.35, 0.6, 0.9}, 133), new MaidenAct(3, "song", new double[]{0.4, 1.0, 1.45, 1.6, 1.9}, 0),
            new MaidenAct(4, "song", new double[]{0.5, 1.2, 1.9, 2.1, 2.3}, 134), new MaidenAct(4, "volley", new double[]{0.35, 0.6}, 0),
            new MaidenAct(5, "song", new double[]{0.5, 0.75, 1.5, 3.0}, 135), new MaidenAct(5, "volley", new double[]{0.35, 0.6}, 0)};
    private static final java.util.List<Integer> LAIR_IDS = new java.util.ArrayList<>(), LAIR_PIGS = new java.util.ArrayList<>();
    private static net.minecraft.core.BlockPos lairOrigin = net.minecraft.core.BlockPos.ZERO;
    private static int lairAct = -1;
    private static long lairNext;

    /** Чьи удары снимает эта часть сцены. */
    /** Какие действия (по номеру в LAIR_ACTS) снимает эта часть сцены: кислотный дождь Едкой — с Тинной и Плодовитой. */
    private static boolean lairWants(int act) {
        int who = LAIR_ACTS[act].who();
        return switch (SCREEN) {
            case "lairs" -> who == 0 && !LAIR_ACTS[act].anim().equals("acid");
            case "lairs_mire" -> who == 1 || who == 2 || LAIR_ACTS[act].anim().equals("acid");
            default -> who >= 3;
        };
    }

    /** Начало лабиринта, у которого хозяйка арены — нужная дочь или голос. */
    static long lairStart(int theme) {
        for (long s = 1; s < 10000; s++) {
            int v = theme < 3 ? arcanum.boss.logic.BossMath.daughterVariant(s) : arcanum.boss.logic.BossMath.voiceVariant(s);
            if (v == theme % 3) return s;
        }
        return 0;
    }

    private static void lairStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0) {
                level.setDayTime(6000);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var o = net.minecraft.core.BlockPos.containing(sp.getX() + 100, 200, sp.getZ());
                lairOrigin = o;
                sp.teleportTo(level, o.getX() + 58, o.getY() + 40, o.getZ() + 8, 0f, 90f); // над серединой ряда комнат
                return;
            }
            if (step == 1) { // комнаты — когда чанки уже у клиента: свет он досчитает сам (дальние комнаты оставались тёмными)
                var o = lairOrigin;
                LAIR_IDS.clear();
                LAIR_PIGS.clear();
                for (int i = 0; i < LAIR_NAMES.length; i++) {
                    var min = o.offset(i * 20, 0, 0);
                    var box = new net.minecraft.world.level.levelgen.structure.BoundingBox(min.getX(), min.getY(), min.getZ(), min.getX() + 15,
                            min.getY() + arcanum.underside.logic.LabyrinthMath.ARENA_HEIGHT - 1, min.getZ() + 15);
                    var piece = new arcanum.underside.LabyrinthRoomPiece(arcanum.underside.logic.LabyrinthLayout.Room.BOSS,
                            arcanum.underside.logic.LabyrinthLayout.N | arcanum.underside.logic.LabyrinthLayout.S, 0, 4242 + i, lairStart(i), box, i < 3 ? 0 : 1);
                    piece.build(level, box, level.random);
                    if (i < 3) {
                        var d = arcanum.core.Reg.SLIME_DAUGHTER.get().create(level);
                        if (d != null) {
                            d.setKind(arcanum.boss.SlimeDaughter.Kind.values()[i]);
                            d.setArena(min.offset(8, 1, 8), null);
                            d.moveTo(min.getX() + 8.5, min.getY() + 1, min.getZ() + 5.5, 0f, 0f);
                            d.setNoAi(true);
                            level.addFreshEntity(d);
                            LAIR_IDS.add(d.getId());
                        }
                        var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                        if (pig != null) {
                            pig.moveTo(min.getX() + 8.5, min.getY() + 1, min.getZ() + 11.5, 180f, 0f);
                            pig.setNoAi(true);
                            pig.setInvulnerable(true);
                            level.addFreshEntity(pig);
                            LAIR_PIGS.add(pig.getId());
                        }
                    } else {
                        var s = arcanum.boss.ChoirSinger.summonSolo(level, min.offset(8, 1, 8), null, arcanum.boss.ChoirSinger.Voice.values()[i - 3]);
                        if (s != null) {
                            s.setNoAi(true);
                            s.moveTo(min.getX() + 8.5, min.getY() + 2.5, min.getZ() + 5.5, 0f, 0f);
                            LAIR_IDS.add(s.getId());
                        }
                        var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                        if (pig != null) {
                            pig.moveTo(min.getX() + 8.5, min.getY() + 1, min.getZ() + 11.5, 180f, 0f);
                            pig.setNoAi(true);
                            pig.setInvulnerable(true);
                            level.addFreshEntity(pig);
                            LAIR_PIGS.add(pig.getId());
                        }
                    }
                }
                return;
            }
            var o = lairOrigin;
            if (step >= 10 && step < 10 + LAIR_NAMES.length) { // сверху от южной стены (из угла вид закрывала колонна)
                var m = o.offset((step - 10) * 20, 0, 0);
                lookFrom(sp, m.getX() + 8, m.getY() + 9.5, m.getZ() + 14.5, m.getX() + 8, m.getY() + 1, m.getZ() + 6);
                return;
            }
            if (step >= 20 && step < 20 + LAIR_NAMES.length) { // от южного входа
                var m = o.offset((step - 20) * 20, 0, 0);
                lookFrom(sp, m.getX() + 8, m.getY() + 3.2, m.getZ() + 16.5, m.getX() + 8, m.getY() + 2.2, m.getZ() + 4);
                return;
            }
            if (step == 100) {
                server.tickRateManager().setTickRate(1f);
                return;
            }
            if (step >= 130 && step < 136) { // удары: с востока, вдоль оси дочь (голос) — мишень
                var m = o.offset((step - 130) * 20, 0, 0);
                lookFrom(sp, m.getX() + 14.2, m.getY() + 5.2, m.getZ() + 8.5, m.getX() + 7.5, m.getY() + 1.2, m.getZ() + 8.5);
                return;
            }
            if (step >= 150 && step < 150 + LAIR_ACTS.length) {
                MaidenAct act = LAIR_ACTS[step - 150];
                var m = o.offset(act.who() * 20, 0, 0);
                if (act.who() >= 3) {
                    if (!(level.getEntity(LAIR_IDS.get(act.who())) instanceof arcanum.boss.ChoirSinger s)) return;
                    s.moveTo(m.getX() + 8.5, m.getY() + 2.5, m.getZ() + 5.5, 0f, 0f);
                    s.setYHeadRot(0f);
                    s.setYBodyRot(0f);
                    if (act.anim().equals("song")) s.song(level, null);
                    else if (level.getEntity(LAIR_PIGS.get(act.who())) instanceof net.minecraft.world.entity.LivingEntity pig) {
                        arcanum.boss.BossAnims.play(s, "volley");
                        s.volley(level, pig);
                    }
                    return;
                }
                if (!(level.getEntity(LAIR_IDS.get(act.who())) instanceof arcanum.boss.SlimeDaughter d)) return;
                d.moveTo(m.getX() + 8.5, m.getY() + 1, m.getZ() + 5.5, 0f, 0f);
                d.setYHeadRot(0f);
                d.setYBodyRot(0f);
                if (level.getEntity(LAIR_PIGS.get(act.who())) instanceof net.minecraft.world.entity.LivingEntity pig) {
                    pig.moveTo(m.getX() + 8.5, m.getY() + 1, m.getZ() + 11.5, 180f, 0f);
                    pig.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                }
                d.forceAction(arcanum.boss.SlimeMaiden.Action.valueOf(act.anim().toUpperCase()));
            }
        });
    }

    private static final java.util.List<Integer> GUARD_IDS = new java.util.ArrayList<>();
    private static int guardPig = -1, guardAct = -1, guardEnd = -1;
    private static long guardNext;
    private static net.minecraft.core.BlockPos guardCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — арена «Порога» из шаблона на высоте, Страж в центре лицом к зрителю, Привратники по бокам (без ИИ), свинья-мишень,
     * зритель над ареной; 1 — ряд вблизи; 2…N+1 — кадры вплотную по GUARD_VIEWS; 100 — игра 1 тик в секунду; 110 — Страж
     * вполоборота, 111 — Привратник, 112 — арена сверху наискосок; 113 — Страж издали; 150 — волна и цепь в свинью;
     * 151 — луч из ядра; 152 — обвал; 153 — фаза 2 (кристаллы-якоря на столбах); 200 — фаза 3, доспех сброшен
     * (игра снова 20 тиков), Страж спереди; 201 — вполоборота; 202 — со спины.
     */
    private static void guardStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            var c = guardCenter;
            if (step == 0) {
                level.setDayTime(6000);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                c = net.minecraft.core.BlockPos.containing(sp.getX() + 120, 200, sp.getZ());
                guardCenter = c;
                for (int dx = -24; dx <= 24; dx++) for (int dz = -24; dz <= 24; dz++) {
                    level.setBlockAndUpdate(c.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState());
                    for (int dy = 0; dy <= 24; dy++) level.setBlockAndUpdate(c.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                var t = level.getStructureManager().get(ArcanumMod.rl("threshold"));
                if (t.isPresent()) {
                    var at = c.offset(-20, 0, -20);
                    t.get().placeInWorld(level, at, at, new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(), level.random, 2);
                }
                // Ядро разбудило бы второго Стража — гасим его
                if (level.getBlockState(c).hasProperty(arcanum.boss.ThresholdCoreBlock.DORMANT)) {
                    level.setBlockAndUpdate(c, level.getBlockState(c).setValue(arcanum.boss.ThresholdCoreBlock.DORMANT, true));
                }
                GUARD_IDS.clear();
                var g = arcanum.core.Reg.THRESHOLD_GUARDIAN.get().create(level);
                if (g != null) {
                    g.moveTo(c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5, 0f, 0f);
                    g.setHome(c.above(), null);
                    g.setNoAi(true);
                    g.setYHeadRot(0f);
                    g.setYBodyRot(0f);
                    level.addFreshEntity(g);
                    GUARD_IDS.add(g.getId());
                }
                for (int side : new int[]{-1, 1}) {
                    var s = arcanum.core.Reg.THRESHOLD_SENTINEL.get().create(level);
                    if (s == null) continue;
                    s.moveTo(c.getX() + 0.5 + side * 3.6, c.getY() + 1, c.getZ() + 1.5, 0f, 0f);
                    s.setNoAi(true);
                    s.setPersistenceRequired();
                    s.setYHeadRot(0f);
                    s.setYBodyRot(0f);
                    level.addFreshEntity(s);
                    GUARD_IDS.add(s.getId());
                }
                var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                if (pig != null) {
                    pig.moveTo(c.getX() + 2.5, c.getY() + 1, c.getZ() + 10.5, 180f, 0f);
                    pig.setNoAi(true);
                    pig.setInvulnerable(true);
                    level.addFreshEntity(pig);
                    guardPig = pig.getId();
                }
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 19, c.getZ() + 33.5, 180f, 27f);
                return;
            }
            var g = level.getEntity(GUARD_IDS.isEmpty() ? -1 : GUARD_IDS.get(0)) instanceof arcanum.boss.ThresholdGuardian tg ? tg : null;
            if (g == null) return;
            if (step == 1) {
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 3.2, c.getZ() + 12.5, 180f, 8f);
                return;
            }
            if (step <= GUARD_VIEWS.length + 1 || step == 110 || step == 111 || step == 113) {
                MaidenView v = step <= GUARD_VIEWS.length + 1 ? GUARD_VIEWS[step - 2] : step == 113 ? new MaidenView("wide", 0, 20, 14, 2.4)
                        : step == 110 ? new MaidenView("act", 0, 35, 9.5, 2.2) : new MaidenView("act", 1, 35, 5.0, 1.1);
                var e = level.getEntity(GUARD_IDS.get(v.who()));
                if (e == null) return;
                view(sp, e, v.around(), v.dist(), v.aim());
                return;
            }
            if (step == 112) {
                lookFrom(sp, c.getX() + 7.5, c.getY() + 6.5, c.getZ() + 10.5, c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5);
                return;
            }
            // п. 4.94: арена — Врата с юга вдоль оси, колоннада изнутри, пол сверху; удары сбоку с востока
            if (step == 120) {
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 5, c.getZ() + 9.5, 180f, -6f);
                return;
            }
            if (step == 121) {
                sp.teleportTo(level, c.getX() - 6.5, c.getY() + 4, c.getZ() + 6.5, 125f, 2f);
                return;
            }
            if (step == 122) {
                sp.teleportTo(level, c.getX() + 0.5, c.getY() + 34, c.getZ() + 0.5, 180f, 90f);
                return;
            }
            if (step == 115) { // внутри кольца колонн (на r 15 камера попадала в колонну)
                sp.teleportTo(level, c.getX() + 7.5, c.getY() + 4.5, c.getZ() + 5.0, 90f, 22f);
                return;
            }
            if (step == 114) { // луч по полу — низко, вполоборота
                sp.teleportTo(level, c.getX() + 7.5, c.getY() + 3.2, c.getZ() + 9.5, 142f, 16f);
                return;
            }
            if (step == 100) {
                server.tickRateManager().setTickRate(1f);
                return;
            }
            var pig = level.getEntity(guardPig) instanceof net.minecraft.world.entity.LivingEntity l ? l : null;
            // п. 4.94: перед каждым ударом — Страж в центре лицом к мишени, мишень на месте
            if (step >= 155 && step <= 160) {
                g.teleportTo(c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5);
                g.setYRot(0f);
                g.setYBodyRot(0f);
                g.setYHeadRot(0f);
                if (pig != null) pig.teleportTo(c.getX() + 2.5, c.getY() + 1, c.getZ() + 10.5);
            }
            switch (step) {
                case 155 -> {
                    if (pig != null) g.perform(level, arcanum.boss.logic.BossMath.GuardianMove.FISSURE, pig);
                }
                case 156 -> {
                    if (pig != null) g.perform(level, arcanum.boss.logic.BossMath.GuardianMove.BOULDER, pig);
                }
                case 157 -> {
                    if (pig != null) g.perform(level, arcanum.boss.logic.BossMath.GuardianMove.GATE, pig);
                }
                case 158 -> {
                    if (pig != null) g.perform(level, arcanum.boss.logic.BossMath.GuardianMove.LEAP, pig);
                }
                case 159 -> {
                    if (pig != null) g.perform(level, arcanum.boss.logic.BossMath.GuardianMove.VOLLEY, pig);
                }
                case 160 -> {
                    g.startSweep(level); // фаза 2 уже идёт: второй луч — двойной
                    g.startSweep(level);
                }
                case 161 -> g.setHolding(true);
                case 162 -> g.setHolding(false);
                case 199 -> {
                    for (var s : level.getEntitiesOfClass(arcanum.boss.GuardianBoulder.class, g.getBoundingBox().inflate(30))) s.discard();
                }
                case 150 -> {
                    g.slam(level);
                    if (pig != null) g.chain(level, pig);
                }
                case 151 -> g.startSweep(level);
                case 152 -> g.rockfall(level);
                case 153 -> {
                    g.setHealth(g.getMaxHealth() * 0.5f);
                    g.updatePhase(level);
                    for (var s : level.getEntitiesOfClass(arcanum.boss.ThresholdSentinel.class, g.getBoundingBox().inflate(24))) {
                        if (!GUARD_IDS.contains(s.getId())) s.discard();
                    }
                }
                case 200 -> {
                    server.tickRateManager().setTickRate(20f);
                    g.setHealth(g.getMaxHealth() * 0.2f);
                    g.updatePhase(level);
                    // фаза 2/3 зовёт новых Привратников с ИИ — убираем их, в кадре только наши
                    for (var s : level.getEntitiesOfClass(arcanum.boss.ThresholdSentinel.class, g.getBoundingBox().inflate(24))) {
                        if (!GUARD_IDS.contains(s.getId())) s.discard();
                    }
                    view(sp, g, 0, 8.5, 2.2);
                }
                case 201 -> view(sp, g, 40, 8.5, 2.2);
                case 202 -> view(sp, g, 160, 8.5, 2.6);
                default -> {
                }
            }
        });
    }

    // ---------- Обитатели Изнанки (п. 4.101) ----------

    private static final String[] FAUNA_NAMES = {"mossback", "stalker", "jelly", "revenant", "lurker"};
    /** Кадры вплотную: кто (0 — Мохоспин, 1 — ловчий, 2 — медуза, 3 — ревенант, 4 — тинник), угол, расстояние, высота взгляда. */
    private static final MaidenView[] FAUNA_VIEWS = {
            new MaidenView("mossback", 0, 0, 4.6, 1.0), new MaidenView("mossback_34", 0, 40, 4.6, 1.1),
            new MaidenView("mossback_side", 0, 90, 4.8, 1.0), new MaidenView("mossback_back", 0, 150, 4.8, 1.3),
            new MaidenView("mossback_garden", 0, 60, 3.2, 2.0),
            new MaidenView("stalker", 1, 0, 4.0, 1.3), new MaidenView("stalker_34", 1, 40, 4.0, 1.3),
            new MaidenView("stalker_side", 1, 90, 4.0, 1.3), new MaidenView("stalker_back", 1, 150, 4.2, 1.4),
            new MaidenView("stalker_face", 1, 15, 2.2, 1.8),
            new MaidenView("jelly", 2, 0, 3.8, 0.5), new MaidenView("jelly_34", 2, 40, 3.8, 0.9),
            new MaidenView("jelly_low", 2, 30, 3.4, -0.8),
            new MaidenView("revenant", 3, 0, 4.8, 1.4), new MaidenView("revenant_34", 3, 40, 4.8, 1.4),
            new MaidenView("revenant_side", 3, 90, 4.8, 1.4), new MaidenView("revenant_back", 3, 150, 5.0, 1.5),
            new MaidenView("revenant_helm", 3, 20, 2.4, 2.1),
            new MaidenView("lurker", 4, 0, 3.6, 0.5), new MaidenView("lurker_34", 4, 40, 3.6, 0.6),
            new MaidenView("lurker_side", 4, 90, 3.6, 0.5), new MaidenView("lurker_back", 4, 150, 3.8, 0.7)};
    private static final String[] FAUNA_POSES = {"stalker_hang", "lurker_submerged", "revenant_ash", "mossback_sheared", "lineup_night"};
    /** Удары и причуды: кадры по времени анимации (игра 1 тик в секунду). */
    private static final MaidenAct[] FAUNA_ACTS = {
            new MaidenAct(0, "graze", new double[]{0.45, 1.0}, 0), new MaidenAct(0, "bellow", new double[]{0.35, 0.9}, 0),
            new MaidenAct(0, "shake", new double[]{0.3}, 0),
            new MaidenAct(1, "attack", new double[]{0.15, 0.3}, 0), new MaidenAct(1, "pounce", new double[]{0.2, 0.6}, 0),
            new MaidenAct(1, "veil", new double[]{0.45}, 0), new MaidenAct(1, "listen", new double[]{1.0}, 0),
            new MaidenAct(2, "charge", new double[]{0.9}, 0), new MaidenAct(2, "shoot", new double[]{0.1}, 0),
            new MaidenAct(2, "pulse", new double[]{0.5, 0.62}, 0),
            new MaidenAct(3, "cleave", new double[]{0.5, 0.78}, 0), new MaidenAct(3, "sweep", new double[]{0.3, 0.47}, 0),
            new MaidenAct(3, "reform", new double[]{0.6, 0.95}, 0), new MaidenAct(3, "salute", new double[]{0.9}, 0),
            new MaidenAct(4, "tongue", new double[]{0.36}, 0), new MaidenAct(4, "bite", new double[]{0.12}, 0),
            new MaidenAct(4, "spit", new double[]{0.22, 0.32}, 0), new MaidenAct(4, "emerge", new double[]{0.3}, 0)};
    private static final int[] FAUNA_IDS = {-1, -1, -1, -1, -1};
    private static int faunaAct = -1, faunaWho = -1, faunaEnd = -1;
    private static long faunaNext;
    private static net.minecraft.core.BlockPos faunaCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — площадка днём (высота 200, в 96 блоках к востоку): пять стоянок через 10 блоков — мох, лес с кроной на высоте 6,
     * аметист, почва душ, ил; существа без ИИ лицом на юг; 10… — кадры вплотную по FAUNA_VIEWS; 60 — ловчий повис под кроной;
     * 61 — тинник зарылся; 62 — ревенант рассыпался; 63 — Мохоспин острижен, рядом детёныш; 64 — ночь, все сверху;
     * 100 — игра 1 тик в секунду; 110… — существо наискосок; 200 — игра снова 20 тиков.
     */
    private static java.util.List<net.minecraft.core.BlockPos> faunaLights(net.minecraft.core.BlockPos c) {
        var out = new java.util.ArrayList<net.minecraft.core.BlockPos>();
        for (int i = 0; i < 5; i++)
            for (int[] o : new int[][]{{-3, 4, -3}, {3, 4, -3}, {-3, 4, 3}, {3, 4, 3}, {0, 2, 4}})
                out.add(c.offset(10 * i + o[0], o[1], o[2]));
        return out;
    }

    private static void faunaStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0) {
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var c = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 200, sp.getZ());
                faunaCenter = c;
                net.minecraft.world.level.block.state.BlockState[] floors = {arcanum.core.Reg.UNDERSIDE_MOSS.get().defaultBlockState(),
                        net.minecraft.world.level.block.Blocks.MOSS_BLOCK.defaultBlockState(), net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK.defaultBlockState(),
                        net.minecraft.world.level.block.Blocks.SOUL_SOIL.defaultBlockState(), net.minecraft.world.level.block.Blocks.MUD.defaultBlockState()};
                for (int dx = -5; dx <= 45; dx++) for (int dz = -7; dz <= 7; dz++) {
                    int st = net.minecraft.util.Mth.clamp((dx + 5) / 10, 0, 4);
                    level.setBlockAndUpdate(c.offset(dx, 0, dz), floors[st]);
                    for (int dy = 1; dy <= 9; dy++) level.setBlockAndUpdate(c.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                var leaves = arcanum.core.Reg.VEIL_LEAVES.get().defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                    if (Math.abs(dx) + Math.abs(dz) < 4) level.setBlockAndUpdate(c.offset(10 + dx, 6, dz), leaves);
                for (int[] p : new int[][]{{22, -2}, {18, 2}, {23, 3}})
                    level.setBlockAndUpdate(c.offset(p[0], 1, p[1]), net.minecraft.world.level.block.Blocks.AMETHYST_CLUSTER.defaultBlockState());
                // невидимый свет над станциями: в мире без неба при свете 0 бока моделей чёрные — снимаем «у костра», ночь — без него
                for (var p : faunaLights(c))
                    level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState());
                net.minecraft.world.entity.EntityType<?>[] types = {arcanum.core.Reg.MOSSBACK.get(), arcanum.core.Reg.VEIL_STALKER.get(),
                        arcanum.core.Reg.PRISM_JELLY.get(), arcanum.core.Reg.ASH_REVENANT.get(), arcanum.core.Reg.MIRE_LURKER.get()};
                for (int i = 0; i < types.length; i++) {
                    if (!(types[i].create(level) instanceof net.minecraft.world.entity.Mob e)) continue;
                    e.moveTo(c.getX() + 10 * i + 0.5, c.getY() + 1 + (i == 2 ? 1.6 : 0), c.getZ() + 0.5, 0f, 0f);
                    e.setYHeadRot(0f);
                    e.setYBodyRot(0f);
                    e.setNoAi(true);
                    e.setPersistenceRequired();
                    if (i == 2) e.setNoGravity(true);
                    level.addFreshEntity(e);
                    FAUNA_IDS[i] = e.getId();
                }
                lookFrom(sp, c.getX() + 20.5, c.getY() + 9, c.getZ() + 19, c.getX() + 20.5, c.getY() + 1.5, c.getZ());
                return;
            }
            if (step >= 10 && step < 10 + FAUNA_VIEWS.length) {
                MaidenView v = FAUNA_VIEWS[step - 10];
                if (level.getEntity(FAUNA_IDS[v.who()]) instanceof net.minecraft.world.entity.Mob e) view(sp, e, v.around(), v.dist(), v.aim());
                return;
            }
            if (step >= 110 && step < 115) {
                double[] dist = {4.8, 4.4, 4.0, 5.2, 4.0}, aim = {1.0, 1.3, 0.6, 1.4, 0.6};
                int w = step - 110;
                if (level.getEntity(FAUNA_IDS[w]) instanceof net.minecraft.world.entity.Mob e) view(sp, e, 35, dist[w], aim[w]);
                return;
            }
            switch (step) {
                case 60 -> {
                    if (level.getEntity(FAUNA_IDS[1]) instanceof arcanum.mob.VeilStalker s) {
                        s.hangNow();
                        lookFrom(sp, s.getX() + 2.6, faunaCenter.getY() + 2.6, s.getZ() + 3.4, s.getX(), s.getY() + 1.0, s.getZ());
                    }
                }
                case 61 -> {
                    if (level.getEntity(FAUNA_IDS[4]) instanceof arcanum.mob.MireLurker m) {
                        m.submerge();
                        view(sp, m, 35, 3.0, 0.1);
                    }
                }
                case 62 -> {
                    if (level.getEntity(FAUNA_IDS[3]) instanceof arcanum.mob.AshRevenant r) {
                        r.collapse();
                        view(sp, r, 35, 4.0, 0.5);
                    }
                }
                case 63 -> {
                    if (level.getEntity(FAUNA_IDS[0]) instanceof arcanum.mob.Mossback m) {
                        m.setSheared(true);
                        var baby = arcanum.core.Reg.MOSSBACK.get().create(level);
                        if (baby != null) {
                            baby.setBaby(true);
                            baby.moveTo(m.getX() + 2.2, m.getY(), m.getZ() + 1.4, 20f, 0f);
                            baby.setYHeadRot(20f);
                            baby.setYBodyRot(20f);
                            baby.setNoAi(true);
                            level.addFreshEntity(baby);
                        }
                        view(sp, m, 35, 5.2, 0.8);
                    }
                }
                case 64 -> {
                    level.setDayTime(18000);
                    var c = faunaCenter;
                    for (var p : faunaLights(c)) level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    lookFrom(sp, c.getX() + 20.5, c.getY() + 9, c.getZ() + 19, c.getX() + 20.5, c.getY() + 1.5, c.getZ());
                }
                case 100 -> server.tickRateManager().setTickRate(1f);
                case 200 -> server.tickRateManager().setTickRate(20f);
                default -> {
                }
            }
        });
    }

    // ---------- Звери дальних земель (п. 4.102) ----------

    private static final String[] BEAST_NAMES = {"bruin", "scarab", "stag", "heron", "lynx"};
    /** Кадры вплотную: кто (0 — медовик, 1 — скарабей, 2 — олень, 3 — цапля, 4 — рысь), угол, расстояние, высота взгляда. */
    private static final MaidenView[] BEAST_VIEWS = {
            new MaidenView("bruin", 0, 0, 5.2, 1.0), new MaidenView("bruin_34", 0, 40, 5.2, 1.0),
            new MaidenView("bruin_side", 0, 90, 5.4, 1.0), new MaidenView("bruin_back", 0, 150, 5.4, 1.2),
            new MaidenView("bruin_face", 0, 15, 2.8, 1.2),
            new MaidenView("scarab", 1, 0, 3.6, 0.5), new MaidenView("scarab_34", 1, 40, 3.6, 0.6),
            new MaidenView("scarab_side", 1, 90, 3.8, 0.5), new MaidenView("scarab_back", 1, 150, 3.8, 0.7),
            new MaidenView("scarab_top", 1, 30, 2.6, 1.6),
            new MaidenView("stag", 2, 0, 5.0, 1.2), new MaidenView("stag_34", 2, 40, 5.0, 1.3),
            new MaidenView("stag_side", 2, 90, 5.2, 1.2), new MaidenView("stag_back", 2, 150, 5.2, 1.3),
            new MaidenView("stag_head", 2, 20, 2.8, 1.9),
            new MaidenView("heron", 3, 0, 4.0, 1.0), new MaidenView("heron_34", 3, 40, 4.0, 1.0),
            new MaidenView("heron_side", 3, 90, 4.2, 1.0), new MaidenView("heron_back", 3, 150, 4.2, 1.1),
            new MaidenView("heron_head", 3, 20, 2.2, 1.5),
            new MaidenView("lynx", 4, 0, 3.4, 0.5), new MaidenView("lynx_34", 4, 40, 3.4, 0.55),
            new MaidenView("lynx_side", 4, 90, 3.6, 0.5), new MaidenView("lynx_back", 4, 150, 3.6, 0.6),
            new MaidenView("lynx_face", 4, 15, 1.9, 0.7)};
    private static final String[] BEAST_POSES = {"scarab_sleep", "heron_fly", "bruin_cub", "lineup_night", "lynx_veiled"};
    /** Удары и причуды: кадры по времени анимации (игра 1 тик в секунду); с BEAST_ACTS_B — вторая часть. */
    private static final MaidenAct[] BEAST_ACTS = {
            new MaidenAct(0, "roar", new double[]{0.35, 0.8}, 0), new MaidenAct(0, "swipe", new double[]{0.25}, 0),
            new MaidenAct(0, "throw", new double[]{0.3, 0.5}, 0), new MaidenAct(0, "raid", new double[]{0.6, 1.4}, 0),
            new MaidenAct(0, "feast", new double[]{0.8}, 0), new MaidenAct(0, "scratch", new double[]{0.8}, 0),
            new MaidenAct(0, "sniff", new double[]{0.6}, 0),
            new MaidenAct(1, "flare", new double[]{0.5, 0.75}, 0), new MaidenAct(1, "ram", new double[]{0.3, 0.9}, 0),
            new MaidenAct(1, "jab", new double[]{0.15}, 0), new MaidenAct(1, "polish", new double[]{0.8}, 0),
            new MaidenAct(1, "wiggle", new double[]{0.4}, 0),
            new MaidenAct(2, "breath", new double[]{0.5, 1.0}, 0), new MaidenAct(2, "ram", new double[]{0.3}, 0),
            new MaidenAct(2, "toss", new double[]{0.2}, 0), new MaidenAct(2, "bugle", new double[]{0.9}, 0),
            new MaidenAct(2, "paw", new double[]{0.6}, 0),
            new MaidenAct(3, "fish", new double[]{1.0, 1.15}, 0), new MaidenAct(3, "bow", new double[]{0.8}, 0),
            new MaidenAct(3, "preen", new double[]{0.8}, 0), new MaidenAct(3, "stretch", new double[]{0.8}, 0),
            new MaidenAct(4, "swipe", new double[]{0.2}, 0), new MaidenAct(4, "maul", new double[]{0.3}, 0),
            new MaidenAct(4, "pounce", new double[]{0.35, 0.7}, 0), new MaidenAct(4, "hiss", new double[]{0.4}, 0),
            new MaidenAct(4, "groom", new double[]{0.9}, 0), new MaidenAct(4, "stalk", new double[]{1.0}, 0)};
    private static final int BEAST_ACTS_B = 17;
    private static final int[] BEAST_IDS = {-1, -1, -1, -1, -1};
    private static int beastAct = -1, beastWho = -1, beastEnd = -1;
    private static long beastNext;
    private static net.minecraft.core.BlockPos beastCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — площадка днём (высота 200, в 96 блоках к востоку): пять стоянок через 10 блоков — трава с медовым деревом, песок,
     * снег, трава с прудиком, подзол; звери без ИИ лицом на юг; 10… — кадры вплотную по BEAST_VIEWS; 60 — скарабей спит;
     * 61 — цапля взлетела; 62 — у медовика детёныш; 63 — ночь, все сверху; 64 — рысь под пеленой (ночь);
     * 100 — игра 1 тик в секунду; 110… — зверь наискосок; 200 — игра снова 20 тиков.
     */
    private static void beastStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0) {
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var c = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 200, sp.getZ());
                beastCenter = c;
                net.minecraft.world.level.block.state.BlockState[] floors = {net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(),
                        net.minecraft.world.level.block.Blocks.SAND.defaultBlockState(), net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState(),
                        net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), net.minecraft.world.level.block.Blocks.PODZOL.defaultBlockState()};
                for (int dx = -5; dx <= 45; dx++) for (int dz = -7; dz <= 7; dz++) {
                    int st = net.minecraft.util.Mth.clamp((dx + 5) / 10, 0, 4);
                    level.setBlockAndUpdate(c.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState());
                    level.setBlockAndUpdate(c.offset(dx, 0, dz), floors[st]);
                    for (int dy = 1; dy <= 9; dy++) level.setBlockAndUpdate(c.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
                // медовое дерево за медовиком: ствол, крона, гнездо и янтарь
                var log = arcanum.core.Reg.HONEYWOOD_LOG.get().defaultBlockState();
                var leaves = arcanum.core.Reg.HONEY_LEAVES.get().defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
                for (int dy = 1; dy <= 5; dy++) level.setBlockAndUpdate(c.offset(-3, dy, -4), log);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 5; dy <= 7; dy++)
                    if (Math.abs(dx) + Math.abs(dz) + Math.abs(dy - 6) < 4 && !(dx == 0 && dz == 0 && dy == 5))
                        level.setBlockAndUpdate(c.offset(-3 + dx, dy, -4 + dz), leaves);
                level.setBlockAndUpdate(c.offset(-3, 3, -3), net.minecraft.world.level.block.Blocks.BEE_NEST.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.BeehiveBlock.FACING, net.minecraft.core.Direction.SOUTH));
                level.setBlockAndUpdate(c.offset(-2, 2, -4), arcanum.core.Reg.AMBER_CLUSTER.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, net.minecraft.core.Direction.EAST));
                level.setBlockAndUpdate(c.offset(2, 1, -2), arcanum.core.Reg.HONEY_BELL.get().defaultBlockState());
                level.setBlockAndUpdate(c.offset(-1, 1, 3), arcanum.core.Reg.HONEY_BELL.get().defaultBlockState());
                for (int[] p : new int[][]{{12, -3}, {8, 3}, {13, 4}})
                    level.setBlockAndUpdate(c.offset(p[0], 1, p[1]), net.minecraft.world.level.block.Blocks.DEAD_BUSH.defaultBlockState());
                for (int[] p : new int[][]{{17, -3}, {23, 2}, {18, 4}})
                    level.setBlockAndUpdate(c.offset(p[0], 1, p[1]), net.minecraft.world.level.block.Blocks.SNOW.defaultBlockState());
                for (int dx = 32; dx <= 34; dx++) for (int dz = -1; dz <= 1; dz++)
                    level.setBlockAndUpdate(c.offset(dx, 0, dz), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                level.setBlockAndUpdate(c.offset(33, 1, 1), net.minecraft.world.level.block.Blocks.LILY_PAD.defaultBlockState());
                for (int[] p : new int[][]{{43, -3}, {37, 3}, {44, 2}})
                    level.setBlockAndUpdate(c.offset(p[0], 1, p[1]), net.minecraft.world.level.block.Blocks.FERN.defaultBlockState());
                net.minecraft.world.entity.EntityType<?>[] types = {arcanum.core.Reg.HONEY_BRUIN.get(), arcanum.core.Reg.SUN_SCARAB.get(),
                        arcanum.core.Reg.FROST_STAG.get(), arcanum.core.Reg.MIST_HERON.get(), arcanum.core.Reg.MOON_LYNX.get()};
                for (int i = 0; i < types.length; i++) {
                    if (!(types[i].create(level) instanceof net.minecraft.world.entity.Mob e)) continue;
                    e.moveTo(c.getX() + 10 * i + 0.5, c.getY() + 1, c.getZ() + 0.5, 0f, 0f);
                    e.setYHeadRot(0f);
                    e.setYBodyRot(0f);
                    e.setNoAi(true);
                    e.setPersistenceRequired();
                    level.addFreshEntity(e);
                    BEAST_IDS[i] = e.getId();
                }
                lookFrom(sp, c.getX() + 20.5, c.getY() + 9, c.getZ() + 19, c.getX() + 20.5, c.getY() + 1.5, c.getZ());
                return;
            }
            if (step >= 10 && step < 10 + BEAST_VIEWS.length) {
                level.setDayTime(6000); // виды вплотную — в полдень (сцена идёт ~5 минут, к рыси наступали сумерки)
                MaidenView v = BEAST_VIEWS[step - 10];
                if (level.getEntity(BEAST_IDS[v.who()]) instanceof net.minecraft.world.entity.Mob e) view(sp, e, v.around(), v.dist(), v.aim());
                return;
            }
            if (step >= 110 && step < 115) {
                double[] dist = {5.6, 3.8, 5.4, 4.4, 3.8}, aim = {1.0, 0.5, 1.2, 1.0, 0.5};
                int w = step - 110;
                level.setDayTime(6000);
                if (level.getEntity(BEAST_IDS[w]) instanceof net.minecraft.world.entity.Mob e) view(sp, e, 35, dist[w], aim[w]);
                return;
            }
            switch (step) {
                case 60 -> {
                    if (level.getEntity(BEAST_IDS[1]) instanceof arcanum.mob.SunScarab s) {
                        s.setSleeping(true);
                        view(sp, s, 35, 3.4, 0.5);
                    }
                }
                case 61 -> {
                    if (level.getEntity(BEAST_IDS[3]) instanceof arcanum.mob.MistHeron h) {
                        h.takeOff(null);
                        view(sp, h, 35, 5.5, 2.5);
                    }
                }
                case 62 -> {
                    if (level.getEntity(BEAST_IDS[0]) instanceof arcanum.mob.HoneyBruin b) {
                        var cub = arcanum.core.Reg.HONEY_BRUIN.get().create(level);
                        if (cub != null) {
                            cub.setBaby(true);
                            cub.moveTo(b.getX() + 2.2, b.getY(), b.getZ() + 1.6, 25f, 0f);
                            cub.setYHeadRot(25f);
                            cub.setYBodyRot(25f);
                            cub.setNoAi(true);
                            level.addFreshEntity(cub);
                        }
                        view(sp, b, 30, 6.0, 0.8);
                    }
                }
                case 63 -> {
                    level.setDayTime(18000);
                    var c = beastCenter;
                    lookFrom(sp, c.getX() + 20.5, c.getY() + 9, c.getZ() + 19, c.getX() + 20.5, c.getY() + 1.5, c.getZ());
                }
                case 64 -> {
                    if (level.getEntity(BEAST_IDS[4]) instanceof arcanum.mob.MoonLynx l) {
                        l.veil();
                        view(sp, l, 35, 3.4, 0.5);
                    }
                }
                case 100 -> server.tickRateManager().setTickRate(1f);
                case 200 -> server.tickRateManager().setTickRate(20f);
                default -> {
                }
            }
        });
    }

    // ---------- Матерь Слизи (п. 4.88) ----------

    /** Кадры вплотную: угол к взгляду, расстояние, высота точки взгляда над её ногами (Матерь — 3.6 блока). */
    private static final MaidenView[] MOTHER_VIEWS = {new MaidenView("mother", 0, 0, 7.5, 1.9), new MaidenView("mother_34", 0, 40, 7.5, 1.9),
            new MaidenView("mother_side", 0, 90, 7.5, 1.9), new MaidenView("mother_back34", 0, 140, 7.5, 1.9),
            new MaidenView("mother_back", 0, 180, 8.0, 1.9), new MaidenView("mother_face", 0, 8, 2.6, 2.6),
            new MaidenView("mother_bust", 0, 25, 3.6, 2.1), new MaidenView("mother_crown", 0, 30, 2.6, 3.3),
            new MaidenView("mother_skirt", 0, 30, 5.6, 0.7), new MaidenView("mother_hem", 0, 60, 5.0, 0.1)};
    /** Движения (кадры по времени от запуска, игра 1 тик в секунду), затем удары на деле («fx_…», 5 тиков в секунду). */
    private static final MaidenAct[] MOTHER_ACTS = {
            new MaidenAct(0, "lash", new double[]{0.35, 0.5}, 110), new MaidenAct(0, "embrace", new double[]{0.25, 0.45}, 0),
            new MaidenAct(0, "birth", new double[]{0.4, 0.65}, 0), new MaidenAct(0, "rain", new double[]{0.25}, 0),
            new MaidenAct(0, "bubble", new double[]{0.3, 0.45}, 0), new MaidenAct(0, "tendril", new double[]{0.3, 0.55}, 0),
            new MaidenAct(0, "lure", new double[]{0.35, 1.2}, 0), new MaidenAct(0, "geyser", new double[]{0.25, 0.45}, 0),
            new MaidenAct(0, "phase", new double[]{0.4, 0.55, 0.9}, 0), new MaidenAct(0, "preen", new double[]{0.7}, 0),
            new MaidenAct(0, "cradle", new double[]{0.6, 1.5}, 0), new MaidenAct(0, "twirl", new double[]{0.5, 1.1}, 0),
            new MaidenAct(0, "tide", new double[]{0.6, 0.9, 1.6}, 0), new MaidenAct(0, "columns", new double[]{0.3, 0.55}, 0),
            new MaidenAct(0, "fx_bubble", new double[]{0.3, 2.4, 4.4}, 112), new MaidenAct(0, "fx_tendril", new double[]{0.5, 1.15, 1.9, 4.6}, 0),
            new MaidenAct(0, "fx_phase2", new double[]{0.65, 0.9}, 110), new MaidenAct(0, "fx_lure", new double[]{0.4, 1.0, 1.9}, 112),
            new MaidenAct(0, "fx_erupt", new double[]{0.1, 0.35}, 110), new MaidenAct(0, "fx_phase3", new double[]{0.75}, 0),
            new MaidenAct(0, "fx_geyser", new double[]{0.4, 1.25, 1.8}, 113), new MaidenAct(0, "fx_rain", new double[]{0.9, 2.0}, 112),
            // п. 4.96: прилив (вал от стен к середине) и зов колонн — сверху над залом
            new MaidenAct(0, "fx_tide", new double[]{0.6, 1.2, 1.6, 2.0, 2.4}, 114), new MaidenAct(0, "fx_columns", new double[]{0.4, 0.8, 1.2, 1.7, 2.2}, 0)};
    /** С какого действия начинаются удары на деле (часть «mother_fx»). */
    private static final int MOTHER_FX_FROM = 14;
    private static int motherId = -1, motherAct = -1, motherEnd = -1;
    private static final java.util.List<Integer> MOTHER_PIGS = new java.util.ArrayList<>();
    private static long motherNext;
    private static net.minecraft.core.BlockPos motherCenter = net.minecraft.core.BlockPos.ZERO;

    /**
     * 0 — площадка днём (высота 200), Матерь без ИИ лицом на юг; 1 — Чертог (Колыбель вскрыта, Матерь без ИИ),
     * три свиньи-мишени перед ней (лицом к ней); 10… — кадры вплотную по MOTHER_VIEWS; 30 — рядом пузырь и
     * вырвавшееся щупальце; 31 — щупальце вплотную; 32 — пузырь вплотную; 100 — игра медленнее (1 или 5 тиков в
     * секунду); 110 — Матерь наискосок; 112 — Матерь и мишени сверху; 113 — пол Чертога сверху; 150… — удары на деле;
     * 200 — игра снова 20 тиков, Матерь спереди; 201 — зал Чертога.
     */
    private static void motherStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            if (step == 0 || step == 1) {
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                arcanum.boss.MotherOfSlime m;
                net.minecraft.core.BlockPos c;
                if (step == 0) {
                    c = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 200, sp.getZ());
                    for (int dx = -16; dx <= 16; dx++) for (int dz = -16; dz <= 16; dz++) {
                        level.setBlockAndUpdate(c.offset(dx, 0, dz), Math.floorMod(dx + dz, 5) == 0
                                ? net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                                : net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES.defaultBlockState());
                        for (int dy = 1; dy <= 8; dy++) level.setBlockAndUpdate(c.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    }
                    c = c.above();
                    m = arcanum.core.Reg.MOTHER_OF_SLIME.get().create(level);
                    if (m == null) return;
                    m.setArena(c, null);
                    m.moveTo(c.getX() + 0.5, c.getY(), c.getZ() + 0.5, 0f, 0f);
                    level.addFreshEntity(m);
                } else {
                    c = new net.minecraft.core.BlockPos(net.minecraft.util.Mth.floor(sp.getX()) + 200, arcanum.underside.MotherChamber.FLOOR_Y, net.minecraft.util.Mth.floor(sp.getZ()));
                    arcanum.underside.MotherChamber.ensure(level, c);
                    m = arcanum.underside.MotherChamber.awaken(level, arcanum.underside.MotherChamber.cradle(c));
                    if (m == null) return;
                    c = m.blockPosition();
                }
                motherCenter = c;
                m.setNoAi(true);
                m.setYRot(0f);
                m.setYHeadRot(0f);
                m.setYBodyRot(0f);
                motherId = m.getId();
                MOTHER_PIGS.clear();
                if (step == 1) {
                    for (double[] p : new double[][]{{1.5, 7.0}, {-4.0, 8.5}, {5.0, 10.0}}) {
                        var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                        if (pig == null) continue;
                        pig.moveTo(m.getX() + p[0], m.getY() + 0.2, m.getZ() + p[1], 180f, 0f);
                        pig.setYHeadRot(180f);
                        pig.setNoAi(true);
                        pig.setInvulnerable(true);
                        level.addFreshEntity(pig);
                        MOTHER_PIGS.add(pig.getId());
                    }
                }
                lookFrom(sp, m.getX() + 6, m.getY() + 4.5, m.getZ() + 12, m.getX(), m.getY() + 1.8, m.getZ());
                return;
            }
            var m = level.getEntity(motherId) instanceof arcanum.boss.MotherOfSlime mm ? mm : null;
            if (m == null) return;
            java.util.List<net.minecraft.world.entity.LivingEntity> pigs = new java.util.ArrayList<>();
            for (int id : MOTHER_PIGS) if (level.getEntity(id) instanceof net.minecraft.world.entity.LivingEntity l) pigs.add(l);
            var pig = pigs.isEmpty() ? null : pigs.get(0);
            if (step >= 10 && step < 10 + MOTHER_VIEWS.length || step == 110) {
                MaidenView v = step == 110 ? new MaidenView("act", 0, 25, 8.0, 1.9) : MOTHER_VIEWS[step - 10];
                view(sp, m, v.around(), v.dist(), v.aim());
                return;
            }
            switch (step) {
                case 30 -> lookFrom(sp, m.getX() - 2.0, m.getY() + 2.5, m.getZ() + 6.0, m.getX() - 5.5, m.getY() + 1.4, m.getZ() - 1.0);
                case 31 -> { // щупальце справа от неё (стоит 3.5 сек — снимок через 1.5)
                    var t = arcanum.boss.SlimeTendril.create(level, m, m.position().add(-6.0, 0, -3.0));
                    level.addFreshEntity(t);
                    t.rise(level);
                    lookFrom(sp, m.getX() - 5.0, m.getY() + 2.2, m.getZ() + 3.5, m.getX() - 6.0, m.getY() + 1.4, m.getZ() - 3.0);
                }
                case 32 -> {
                    var b = arcanum.boss.SlimeBubble.create(level, m, m.position().add(-5.0, 2.2, 1.0), null);
                    level.addFreshEntity(b);
                    lookFrom(sp, m.getX() - 3.0, m.getY() + 2.4, m.getZ() + 3.8, m.getX() - 5.0, m.getY() + 1.8, m.getZ() + 1.0);
                }
                case 100 -> {
                    server.tickRateManager().setTickRate(MOTHER_PIGS.isEmpty() ? 1f : 5f);
                    view(sp, m, 25, 8.0, 1.9);
                }
                case 112 -> lookFrom(sp, m.getX() + 9, m.getY() + 7, m.getZ() + 15, m.getX() + 0.5, m.getY() + 1, m.getZ() + 5);
                case 113 -> lookFrom(sp, m.getX() + 2, m.getY() + 6.5, m.getZ() + 15, m.getX() + 0.5, m.getY(), m.getZ() + 6);
                // середина зала Чертога — в 9.5 блока перед Матерью (она на нижней ступени трона), пол — на 1 ниже её ног
                case 114 -> lookFrom(sp, m.getX() + 0.5, m.getY() + 7, m.getZ() + 19, m.getX() + 0.5, m.getY() - 1, m.getZ() + 7);
                case 115 -> lookFrom(sp, m.getX() + 6.5, m.getY() + 4, m.getZ() + 6, m.getX() + 0.5, m.getY() + 1.5, m.getZ() - 3.5);
                case 158 -> m.forceAction(arcanum.boss.SlimeMaiden.Action.TIDE);
                case 159 -> {
                    if (pig != null) m.setTarget(pig);
                    m.forceAction(arcanum.boss.SlimeMaiden.Action.COLUMNS);
                }
                case 150 -> {
                    arcanum.boss.BossAnims.play(m, "bubble");
                    m.blowBubbles(level, pig);
                }
                case 151 -> {
                    arcanum.boss.BossAnims.play(m, "tendril");
                    m.tendrils(level, pig);
                }
                case 152 -> m.setHealth(m.getMaxHealth() * 0.55f);
                case 153 -> {
                    arcanum.boss.BossAnims.play(m, "lure");
                    m.lure(level);
                }
                case 154 -> m.erupt(level);
                case 155 -> m.setHealth(m.getMaxHealth() * 0.25f);
                case 156 -> {
                    for (var p : pigs) {
                        for (int[] o : new int[][]{{0, 0}, {2, 1}, {-2, -1}}) m.layOoze(level, p.blockPosition().offset(o[0], 0, o[1]));
                    }
                    for (int[] o : new int[][]{{3, 3}, {-3, 4}, {0, 5}}) m.layOoze(level, m.blockPosition().offset(o[0], 0, o[1]));
                    arcanum.boss.BossAnims.play(m, "geyser");
                    m.geysers(level);
                }
                case 157 -> m.forceAction(arcanum.boss.SlimeMaiden.Action.RAIN);
                case 200 -> {
                    server.tickRateManager().setTickRate(20f);
                    view(sp, m, 0, 8.0, 1.9);
                }
                case 201 -> lookFrom(sp, m.getX() + 7, m.getY() + 8, m.getZ() + 18, m.getX(), m.getY() + 1, m.getZ() + 2);
                default -> {
                }
            }
        });
    }

    // ---------- Ткач Миров (п. 4.87) ----------

    /** Кадры вплотную: угол к взгляду, расстояние, высота точки взгляда (who не нужен — Ткач один). */
    private static final MaidenView[] WEAVE_VIEWS = {new MaidenView("weaver", 0, 0, 7.0, 2.6), new MaidenView("weaver_34", 0, 40, 7.0, 2.6),
            new MaidenView("weaver_side", 0, 90, 7.0, 2.6), new MaidenView("weaver_back", 0, 180, 7.5, 2.8),
            new MaidenView("weaver_back34", 0, 140, 7.0, 2.8), new MaidenView("weaver_head", 0, 15, 3.6, 4.2),
            new MaidenView("weaver_hands", 0, 30, 4.4, 2.0), new MaidenView("weaver_hem", 0, 20, 4.4, 0.4)};
    /** Движения (кадры по времени от запуска), затем атаки на деле: «fx_…», игра — 1 тик в секунду. */
    private static final MaidenAct[] WEAVE_ACTS = {
            new MaidenAct(0, "weave", new double[]{0.4, 0.75}, 110), new MaidenAct(0, "whip", new double[]{0.22, 0.42}, 0),
            new MaidenAct(0, "throw", new double[]{0.15, 0.3}, 0), new MaidenAct(0, "snare", new double[]{0.35}, 0),
            new MaidenAct(0, "warp", new double[]{0.2, 0.4}, 0), new MaidenAct(0, "rend", new double[]{0.25, 0.5}, 0),
            new MaidenAct(0, "roar", new double[]{0.3, 1.2}, 0), new MaidenAct(0, "spin", new double[]{0.5}, 0),
            new MaidenAct(0, "fx_threads", new double[]{0.3}, 112), new MaidenAct(0, "fx_shuttle", new double[]{0.35, 0.75}, 0),
            new MaidenAct(0, "fx_snare", new double[]{0.3, 1.55}, 0), new MaidenAct(0, "fx_stripes", new double[]{0.5, 1.6}, 0),
            new MaidenAct(0, "fx_phase2", new double[]{0.3}, 0), new MaidenAct(0, "fx_rift", new double[]{0.3, 1.0}, 0)};
    /** Шаг «weaver_moves»: через ms от начала — шаг weaveStep (0 — нет), движение (или null), снимки через after мс. */
    private record WeaveMove(long ms, int step, String anim, String[] shots, long[] after) {}

    /** Движения: игра в 5 раз медленнее, кадр анимации t — через 1 + 5t с; удары: тик — 200 мс. */
    private static final WeaveMove[] WEAVE_MOVES = {
            new WeaveMove(0, 103, null, new String[0], new long[0]),
            new WeaveMove(2000, 0, "reel", new String[]{"move_reel_40", "move_reel_200", "move_reel_350"}, new long[]{3000, 11000, 18500}),
            new WeaveMove(26000, 0, "canopy", new String[]{"move_canopy_100", "move_canopy_260", "move_canopy_305"}, new long[]{6000, 14000, 16250}),
            new WeaveMove(46000, 0, "needles", new String[]{"move_needles_30", "move_needles_70", "move_needles_130"}, new long[]{2500, 4500, 7500}),
            new WeaveMove(57000, 115, null, new String[0], new long[0]),
            new WeaveMove(59000, 160, null, new String[]{"fx_reel_warn", "fx_reel_quarter", "fx_reel_three"}, new long[]{3400, 9400, 15400}),
            new WeaveMove(80000, 161, null, new String[]{"fx_canopy_high", "fx_canopy_low", "fx_canopy_hit", "fx_canopy_after"},
                    new long[]{1800, 9200, 12400, 13600}),
            new WeaveMove(97000, 162, null, new String[]{"fx_needle_marks", "fx_needle_strike", "fx_needle_rain"}, new long[]{1400, 4000, 8200}),
            new WeaveMove(108000, 200, null, new String[]{"final_front"}, new long[]{1500})};
    private static int movesStep = -1, movesEnd = -1;
    private static long movesAt;

    /** С какого действия начинаются атаки на деле (часть «weaver_fx»). */
    private static final int WEAVE_FX_FROM = 8;
    private static int weaveId = -1, weaveAct = -1, weaveEnd = -1;
    private static final java.util.List<Integer> WEAVE_PIGS = new java.util.ArrayList<>();
    private static long weaveNext;
    private static net.minecraft.core.BlockPos weaveCenter = net.minecraft.core.BlockPos.ZERO;

    /** Зритель в точке (x, y, z) глаз смотрит на (tx, ty, tz). */
    private static final String[] TOUR_BIOMES = {"underside", "underside_veil_forest", "underside_crystal_spires",
            "underside_ash_waste", "underside_jelly_mire"};
    private static final net.minecraft.core.BlockPos[] tourAt = new net.minecraft.core.BlockPos[TOUR_BIOMES.length];
    private static net.minecraft.core.BlockPos tourGround, tourShow;

    /**
     * Тур по Изнанке (п. 4.99): 0 — поиск ближайшей точки каждого биома от (−5200, 3600); 10+b — зритель высоко над биомом b
     * (чанки грузятся); 20+b — остров биома сверху наискосок; 30+b — тот же остров снизу; 50 — витрина блоков на высоте
     * 215 над первым биомом; 51 — растения витрины вплотную.
     */
    private static void tourStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            var u = server.getLevel(arcanum.underside.Underside.LEVEL);
            if (sp == null || u == null) return;
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            // мир отладки копит эффекты и Помутнение между запусками: Тьма гасит туман краёв почти до чёрного
            if (!sp.getActiveEffects().isEmpty()) ArcanumMod.LOG.info("Arcanum debug: tour clears effects {}", sp.getActiveEffects());
            sp.removeAllEffects();
            if (step == 0) {
                // погода не трогается нарочно: в грозу туман краёв должен оставаться своего цвета (UndersideEffects)
                ArcanumMod.LOG.info("Arcanum debug: tour weather rain={} thunder={}", u.getRainLevel(1f), u.getThunderLevel(1f));
                var from = new net.minecraft.core.BlockPos(-6400, 120, -6400); // нетронутые чанки: мир отладки живёт между запусками
                for (int b = 0; b < TOUR_BIOMES.length; b++) {
                    var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME, ArcanumMod.rl(TOUR_BIOMES[b]));
                    var found = u.findClosestBiome3d(h -> h.is(key), from, 6400, 32, 64);
                    tourAt[b] = found == null ? null : found.getFirst();
                    ArcanumMod.LOG.info("Arcanum debug: tour biome {} at {}", TOUR_BIOMES[b], tourAt[b]);
                }
                return;
            }
            if (step >= 10 && step < 20) {
                var p = tourAt[step - 10];
                if (p != null) sp.teleportTo(u, p.getX() + 0.5, 200, p.getZ() + 0.5, 0f, 70f);
                return;
            }
            if (step >= 20 && step < 30) {
                int b = step - 20;
                var p = tourAt[b];
                tourGround = null;
                if (p == null) return;
                var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME, ArcanumMod.rl(TOUR_BIOMES[b]));
                // сперва — земля большого острова (высоко), лишь потом любая: низкие островки малы, кадр пустой
                for (int pass = 0; pass < 2 && tourGround == null; pass++)
                for (int r = 0; r <= 48 && tourGround == null; r += 4) {
                    for (int dx = -r; dx <= r && tourGround == null; dx += 4) {
                        for (int dz = -r; dz <= r && tourGround == null; dz += 4) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                            int x = p.getX() + dx, z = p.getZ() + dz;
                            int y = u.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                            if (y <= u.getMinBuildHeight() + 2 || (pass == 0 && y < 130)) continue;
                            var g = new net.minecraft.core.BlockPos(x, y, z);
                            if (!u.getBiome(g).is(key) || !u.getBlockState(g.below()).is(arcanum.underside.flora.UndersideTags.GROUND)) continue;
                            for (int[] o : TOUR_CAMS) {
                                var cam = new net.minecraft.world.phys.Vec3(x + o[0] + 0.5, y + o[1], z + o[2] + 0.5);
                                var target = new net.minecraft.world.phys.Vec3(x + 0.5, y - 1, z + 0.5);
                                if (clearView(u, cam, target)) {
                                    tourGround = g;
                                    lookFrom(sp, cam.x, cam.y, cam.z, target.x, target.y, target.z);
                                    break;
                                }
                            }
                        }
                    }
                }
                ArcanumMod.LOG.info("Arcanum debug: tour {} ground {}", TOUR_BIOMES[b], tourGround);
                return;
            }
            if (step >= 30 && step < 40) {
                if (tourGround == null) return;
                // низ острова: первый воздух под землёй, под ним хотя бы 14 блоков пустоты; камера — сбоку внизу с чистым обзором
                for (int r = 0; r <= 24; r += 4) {
                    for (int dx = -r; dx <= r; dx += 4) {
                        for (int dz = -r; dz <= r; dz += 4) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                            int x = tourGround.getX() + dx, z = tourGround.getZ() + dz;
                            int y = u.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                            int top = y;
                            while (y > top - 40 && !u.getBlockState(new net.minecraft.core.BlockPos(x, y, z)).isAir()) y--;
                            if (top - y >= 40) continue;
                            boolean open = true;
                            for (int k = 1; k <= 14 && open; k++) open = u.getBlockState(new net.minecraft.core.BlockPos(x, y - k, z)).isAir();
                            if (!open) continue;
                            var target = new net.minecraft.world.phys.Vec3(x + 0.5, y + 0.5, z + 0.5);
                            for (int[] o : TOUR_CAMS) {
                                var cam = new net.minecraft.world.phys.Vec3(x + o[0] * 0.7 + 0.5, y - 9, z + o[2] * 0.7 + 0.5);
                                if (clearView(u, cam, target)) {
                                    ArcanumMod.LOG.info("Arcanum debug: tour {} island bottom {}", TOUR_BIOMES[step - 30], y);
                                    lookFrom(sp, cam.x, cam.y, cam.z, target.x, target.y, target.z);
                                    return;
                                }
                            }
                        }
                    }
                }
                ArcanumMod.LOG.info("Arcanum debug: tour {} no island bottom", TOUR_BIOMES[step - 30]);
                return;
            }
            if (step == 50) {
                var p = tourAt[0] != null ? tourAt[0] : sp.blockPosition();
                // в стороне от края: иначе поиск земли и низа острова находит саму витрину
                var c = new net.minecraft.core.BlockPos(p.getX(), 215, p.getZ() - 90);
                tourShow = c;
                buildShowcase(u, c);
                lookFrom(sp, c.getX() + 0.5, c.getY() + 3.2, c.getZ() + 12.5, c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 2);
                return;
            }
            if (step == 51 && tourShow != null) {
                var c = tourShow;
                lookFrom(sp, c.getX() + 0.5, c.getY() + 1.8, c.getZ() + 9.0, c.getX() + 0.5, c.getY() + 0.6, c.getZ() + 4);
            }
        });
    }

    private static final String[] HONEY_VIEWS = {"overview", "tree", "puddle", "bells", "forest", "canopy"};
    private static net.minecraft.core.BlockPos honeyAt, honeyShow;

    /**
     * Медовый лес (п. 4.102): 0 — ближайшая точка биома от далёкой точки (каждый запуск — новая: в созданных чанках лес
     * прежней версии); 10 — зритель высоко над ней (чанки грузятся); 20+v — вид v из HONEY_VIEWS; 50 — витрина блоков на
     * высоте 200; 51 — растения витрины вплотную. Всегда полдень и ясно.
     */
    /** Сцены, где зрителя переносят по миру: их время стоит, пока сервер занят поиском места, а клиент не дорисовал чанки (п. 4.149). */
    private static final java.util.Set<String> TRAVEL = java.util.Set.of("honey_forest", "underside_tour", "underside_builds",
            "underside_builds_b", "underside_builds_c", "labyrinth_tour", "weaver_portal", "portal", "breach");
    private static java.util.concurrent.CompletableFuture<?> ping;
    private static long heldFrom;

    private static boolean hold(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (ticks < 61 || server == null || mc.level == null || mc.player == null || !TRAVEL.contains(SCREEN)) return false;
        if (ping == null) ping = server.submit(() -> {});
        boolean drawn = ping.isDone();
        if (drawn) {
            ping = null;
            int x = mc.player.getBlockX() >> 4, z = mc.player.getBlockZ() >> 4;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) drawn &= mc.level.getChunkSource().hasChunk(x + dx, z + dz);
            drawn = drawn && mc.levelRenderer.hasRenderedAllSections();
        }
        long now = net.minecraft.Util.getMillis();
        if (drawn) {
            heldFrom = 0;
            return false;
        }
        if (heldFrom == 0) heldFrom = now;
        return now < heldFrom + 90000; // мир так и не дорисовался — сцена идёт дальше
    }

    private static void honeyStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            var o = server.overworld();
            if (sp == null) return;
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            sp.removeAllEffects();
            o.setDayTime(6000);
            o.setWeatherParameters(12000, 0, false, false);
            if (step == 0) {
                long t = System.currentTimeMillis() / 1000;
                var from = new net.minecraft.core.BlockPos(20000 + (int) (t % 97) * 2048, 80, 20000 + (int) (t / 97 % 97) * 2048);
                var found = o.findClosestBiome3d(h -> h.is(arcanum.world.honey.HoneyForest.BIOME), from, 12800, 32, 64);
                honeyAt = found == null ? null : found.getFirst();
                ArcanumMod.LOG.info("Arcanum debug: honey forest search from {} found {}", from, honeyAt);
                if (honeyAt != null) {
                    // найденная точка — край биома; взять самую «глубокую» точку сетки 33×33 (шаг 16): больше всего медовых соседей в ±48
                    int N = 33;
                    boolean[][] in = new boolean[N][N];
                    for (int i = 0; i < N; i++)
                        for (int j = 0; j < N; j++)
                            in[i][j] = o.getBiome(honeyAt.offset((i - N / 2) * 16, 0, (j - N / 2) * 16)).is(arcanum.world.honey.HoneyForest.BIOME);
                    int best = -1, bi = N / 2, bj = N / 2;
                    for (int i = 0; i < N; i++)
                        for (int j = 0; j < N; j++) {
                            if (!in[i][j]) continue;
                            int k = 0;
                            for (int a = Math.max(0, i - 3); a <= Math.min(N - 1, i + 3); a++)
                                for (int b = Math.max(0, j - 3); b <= Math.min(N - 1, j + 3); b++) if (in[a][b]) k++;
                            if (k > best) { best = k; bi = i; bj = j; }
                        }
                    honeyAt = honeyAt.offset((bi - N / 2) * 16, 0, (bj - N / 2) * 16);
                    ArcanumMod.LOG.info("Arcanum debug: honey forest centre {} ({} of 49)", honeyAt, best);
                }
                return;
            }
            if (honeyAt == null) return;
            if (step == 10) {
                // в глубь биома: найденная точка — его край
                sp.teleportTo(o, honeyAt.getX() + 0.5, 180, honeyAt.getZ() + 0.5, 0f, 90f);
                return;
            }
            if (step >= 20 && step < 20 + HONEY_VIEWS.length) {
                String view = HONEY_VIEWS[step - 20];
                var c = honeyAt;
                var R = new Object() {
                    int top(int x, int z) {
                        return o.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                    }
                    int ground(int x, int z) {
                        return o.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    }
                    boolean honey(net.minecraft.core.BlockPos p) {
                        return o.getBiome(p).is(arcanum.world.honey.HoneyForest.BIOME);
                    }
                    /** Ближайший к центру блок по условию в столбцах до 56 блоков, по высоте от земли −2 до верха кроны. */
                    net.minecraft.core.BlockPos find(java.util.function.Predicate<net.minecraft.core.BlockPos> ok) {
                        return find(ok, 2);
                    }
                    /** То же с шагом по столбцам step (1 — для редкого и мелкого: цветы). */
                    net.minecraft.core.BlockPos find(java.util.function.Predicate<net.minecraft.core.BlockPos> ok, int step) {
                        return find(ok, step, 56);
                    }
                    net.minecraft.core.BlockPos find(java.util.function.Predicate<net.minecraft.core.BlockPos> ok, int step, int radius) {
                        for (int r = 0; r <= radius; r += step)
                            for (int dx = -r; dx <= r; dx += step)
                                for (int dz = -r; dz <= r; dz += step) {
                                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                                    int x = c.getX() + dx, z = c.getZ() + dz;
                                    for (int y = top(x, z); y >= ground(x, z) - 2; y--) {
                                        var p = new net.minecraft.core.BlockPos(x, y, z);
                                        if (ok.test(p) && honey(p) && (want == null || camFor(net.minecraft.world.phys.Vec3.atCenterOf(p), want[0], want[1]) != null)) return p;
                                    }
                                }
                        return null;
                    }
                    /** Если задано — find берёт только цели, на которые есть чистый обзор с круга {d, h} (первая попавшаяся могла быть зажата). */
                    double[] want;
                    /** Первая точка круга (радиус d, высота h над целью) с чистым обзором или null. */
                    net.minecraft.world.phys.Vec3 camFor(net.minecraft.world.phys.Vec3 target, double d, double h) {
                        for (int a = 0; a < 16; a++) {
                            double ang = a * Math.PI / 8 + 0.4;
                            var cam = new net.minecraft.world.phys.Vec3(target.x + Math.cos(ang) * d, target.y + h, target.z + Math.sin(ang) * d);
                            var bp = net.minecraft.core.BlockPos.containing(cam);
                            if (o.getBlockState(bp).isAir() && clearView(o, cam, target)) return cam;
                        }
                        return null;
                    }
                    /** Встать на первую точку круга (радиус d, высота h над целью) с чистым обзором. */
                    boolean aim(net.minecraft.world.phys.Vec3 target, double d, double h) {
                        var cam = camFor(target, d, h);
                        if (cam == null) return false;
                        lookFrom(sp, cam.x, cam.y, cam.z, target.x, target.y, target.z);
                        return true;
                    }
                };
                boolean ok = false;

                switch (view) {
                    case "overview" -> {
                        var t = new net.minecraft.world.phys.Vec3(c.getX() + 0.5, R.top(c.getX(), c.getZ()), c.getZ() + 0.5);
                        ok = R.aim(t, 42, 26);
                    }
                    case "tree" -> {
                        R.want = new double[]{5.5, 0.6};
                        var p = R.find(q -> o.getBlockState(q).is(arcanum.core.Reg.AMBER_CLUSTER.get()));
                        if (p != null) ok = R.aim(net.minecraft.world.phys.Vec3.atCenterOf(p), 5.5, 0.6);
                    }
                    case "puddle" -> {
                        R.want = new double[]{8, 6};
                        var p = R.find(q -> o.getBlockState(q).is(net.minecraft.world.level.block.Blocks.HONEY_BLOCK)
                                && o.getBlockState(q.above()).canBeReplaced(), 2, 120);
                        if (p != null) ok = R.aim(net.minecraft.world.phys.Vec3.atCenterOf(p), 8, 6);
                    }
                    case "bells" -> {
                        R.want = new double[]{3.2, 1.2};
                        var p = R.find(q -> o.getBlockState(q).is(arcanum.core.Reg.HONEY_BELL.get()), 1, 80);
                        if (p != null) ok = R.aim(net.minecraft.world.phys.Vec3.atCenterOf(p), 3.2, 1.2);
                    }
                    case "forest" -> {
                        // лес изнутри: на земле, взгляд вдаль на высоте груди
                        var p = R.find(q -> o.getBlockState(q.below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                                && q.getY() == R.ground(q.getX(), q.getZ()) && o.getBlockState(q.above(3)).isAir());
                        if (p != null) {
                            for (int a = 0; a < 8 && !ok; a++) {
                                double ang = a * Math.PI / 4;
                                var cam = new net.minecraft.world.phys.Vec3(p.getX() + 0.5, p.getY() + 1.7, p.getZ() + 0.5);
                                var t = cam.add(Math.cos(ang) * 14, 1.5, Math.sin(ang) * 14);
                                if (clearView(o, cam, cam.lerp(t, 0.5))) {
                                    lookFrom(sp, cam.x, cam.y, cam.z, t.x, t.y, t.z);
                                    ok = true;
                                }
                            }
                        }
                    }
                    case "canopy" -> {
                        // кроны снизу: с земли под кроной (над головой воздух на 3 блока), вверх наискосок на листву
                        var p = R.find(q -> o.getBlockState(q).is(arcanum.core.Reg.HONEY_LEAVES.get())
                                && o.getBlockState(q.below()).isAir() && o.getBlockState(q.below(2)).isAir());
                        if (p != null) {
                            for (int a = 0; a < 12 && !ok; a++) {
                                double ang = a * Math.PI / 6;
                                int x = p.getX() + (int) Math.round(Math.cos(ang) * 4), z = p.getZ() + (int) Math.round(Math.sin(ang) * 4);
                                int g = R.ground(x, z);
                                var cam = new net.minecraft.world.phys.Vec3(x + 0.5, g + 1.6, z + 0.5);
                                var bp = net.minecraft.core.BlockPos.containing(cam);
                                if (!o.getBlockState(bp).isAir() || !o.getBlockState(bp.above()).isAir()) continue;
                                var t = net.minecraft.world.phys.Vec3.atCenterOf(p.below());
                                if (!clearView(o, cam, t)) continue;
                                lookFrom(sp, cam.x, cam.y, cam.z, t.x, t.y + 0.5, t.z);
                                ok = true;
                            }
                        }
                    }
                    default -> { }
                }
                ArcanumMod.LOG.info("Arcanum debug: honey view {} {}", view, ok ? "ok" : "NOT FOUND");
                return;
            }
            if (step == 50) {
                var c = new net.minecraft.core.BlockPos(honeyAt.getX(), 200, honeyAt.getZ() - 80);
                honeyShow = c;
                buildHoneyShowcase(o, c);
                lookFrom(sp, c.getX() + 0.5, c.getY() + 3.2, c.getZ() + 11.5, c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 2);
                return;
            }
            if (step == 51 && honeyShow != null) {
                var c = honeyShow;
                lookFrom(sp, c.getX() + 0.5, c.getY() + 1.8, c.getZ() + 8.5, c.getX() + 0.5, c.getY() + 0.6, c.getZ() + 4);
            }
        });
    }

    /** Витрина медового леса: ряд полных блоков, ступени и плита, ряд трав на дёрне, ствол с янтарём по бокам. */
    private static void buildHoneyShowcase(net.minecraft.server.level.ServerLevel o, net.minecraft.core.BlockPos c) {
        var R = new Object() {
            void set(int dx, int dy, int dz, net.minecraft.world.level.block.state.BlockState s) {
                o.setBlock(c.offset(dx, dy, dz), s, 3);
            }
        };

        for (int dx = -7; dx <= 7; dx++) for (int dz = -2; dz <= 6; dz++) {
            R.set(dx, -1, dz, arcanum.core.Reg.HONEYWOOD_PLANKS.get().defaultBlockState());
            for (int dy = 0; dy <= 6; dy++) R.set(dx, dy, dz, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
        net.minecraft.world.level.block.Block[] full = {arcanum.core.Reg.HONEYWOOD_LOG.get(), arcanum.core.Reg.HONEYWOOD_PLANKS.get(),
                arcanum.core.Reg.HONEY_LEAVES.get(), arcanum.core.Reg.AMBER_BLOCK.get(), net.minecraft.world.level.block.Blocks.HONEY_BLOCK,
                net.minecraft.world.level.block.Blocks.HONEYCOMB_BLOCK, net.minecraft.world.level.block.Blocks.BEE_NEST};
        for (int i = 0; i < full.length; i++) {
            var s = full[i].defaultBlockState();
            if (s.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) s = s.setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
            if (s.hasProperty(net.minecraft.world.level.block.BeehiveBlock.FACING)) s = s.setValue(net.minecraft.world.level.block.BeehiveBlock.FACING, net.minecraft.core.Direction.SOUTH);
            R.set(i * 2 - 6, 0, 0, s);
        }
        var north = net.minecraft.core.Direction.NORTH;
        R.set(-3, 0, 2, arcanum.core.Reg.HONEYWOOD_STAIRS.get().defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, north));
        R.set(-1, 0, 2, arcanum.core.Reg.HONEYWOOD_SLAB.get().defaultBlockState());
        // ствол с янтарём: друзы на трёх сторонах
        for (int dy = 0; dy <= 2; dy++) R.set(3, dy, 2, arcanum.core.Reg.HONEYWOOD_LOG.get().defaultBlockState());
        R.set(3, 3, 2, arcanum.core.Reg.HONEY_LEAVES.get().defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
        for (var d : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST})
            R.set(3 + d.getStepX(), 1, 2 + d.getStepZ(), arcanum.core.Reg.AMBER_CLUSTER.get().defaultBlockState()
                    .setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, d));
        net.minecraft.world.level.block.Block[] plants = {arcanum.core.Reg.HONEYWOOD_SAPLING.get(), arcanum.core.Reg.HONEY_BELL.get(),
                arcanum.core.Reg.HONEY_BELL.get(), net.minecraft.world.level.block.Blocks.SUNFLOWER};
        for (int i = 0; i < plants.length; i++) {
            R.set(i * 2 - 4, -1, 4, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            var s = plants[i].defaultBlockState();
            if (plants[i] == net.minecraft.world.level.block.Blocks.SUNFLOWER) {
                R.set(i * 2 - 4, 0, 4, s);
                R.set(i * 2 - 4, 1, 4, s.setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            } else R.set(i * 2 - 4, 0, 4, s);
        }
        R.set(-6, 0, 4, arcanum.core.Reg.POTTED_HONEY_BELL.get().defaultBlockState());
        R.set(5, 0, 4, arcanum.core.Reg.POTTED_HONEYWOOD_SAPLING.get().defaultBlockState());
    }

    private static final String[] BUILD_KINDS = {"hamlet", "tower", "castle", "ruins"};
    private static final String[][] BUILD_VIEWS = {{"wide", "front", "inside"}, {"front", "top", "inside"},
            {"wide", "gate", "yard", "hall"}, {"wide", "close", "side"}};
    private static final net.minecraft.core.BlockPos[] buildAt = new net.minecraft.core.BlockPos[BUILD_KINDS.length];
    private static java.util.List<arcanum.underside.build.UndersideBuildPiece> buildPieces = java.util.List.of();
    private static int buildKind;

    /**
     * Постройки (п. 4.100): 0 — поиск ближайшей постройки каждого вида от (6400, 9600) в нетронутых чанках; 10+k — зритель
     * высоко над постройкой k (чанки грузятся и строятся); 20+k — найти её части и встать на первый вид; 40+v — вид v.
     */
    private static void buildsStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            var u = server.getLevel(arcanum.underside.Underside.LEVEL);
            if (sp == null || u == null) return;
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            sp.removeAllEffects();
            var reg = u.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
            if (step == 0) {
                // каждый запуск — новое место: в уже созданных чанках стоят постройки прежней версии
                long t = System.currentTimeMillis() / 1000;
                var from = new net.minecraft.core.BlockPos(12000 + (int) (t % 89) * 1024, 120, -12000 - (int) (t / 89 % 89) * 1024);
                ArcanumMod.LOG.info("Arcanum debug: builds search from {}", from);
                for (int k = 0; k < BUILD_KINDS.length; k++) {
                    var holder = reg.getHolderOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
                            ArcanumMod.rl("underside_" + BUILD_KINDS[k])));
                    var found = u.getChunkSource().getGenerator().findNearestMapStructure(u, net.minecraft.core.HolderSet.direct(holder), from, 60, false);
                    buildAt[k] = found == null ? null : found.getFirst();
                    ArcanumMod.LOG.info("Arcanum debug: builds {} at {}", BUILD_KINDS[k], buildAt[k]);
                }
                return;
            }
            if (step >= 10 && step < 20) {
                var p = buildAt[step - 10];
                if (p != null) sp.teleportTo(u, p.getX() + 0.5, 230, p.getZ() + 0.5, 0f, 90f);
                return;
            }
            if (step >= 20 && step < 30) {
                buildKind = step - 20;
                var p = buildAt[buildKind];
                buildPieces = java.util.List.of();
                if (p == null) return;
                var structure = reg.get(ArcanumMod.rl("underside_" + BUILD_KINDS[buildKind]));
                var start = u.getChunk(p.getX() >> 4, p.getZ() >> 4).getStartForStructure(structure);
                if (start == null) {
                    ArcanumMod.LOG.info("Arcanum debug: builds {} no start", BUILD_KINDS[buildKind]);
                    return;
                }
                java.util.List<arcanum.underside.build.UndersideBuildPiece> list = new java.util.ArrayList<>();
                for (var piece : start.getPieces())
                    if (piece instanceof arcanum.underside.build.UndersideBuildPiece b) list.add(b);
                buildPieces = list;
                for (var b : list)
                    ArcanumMod.LOG.info("Arcanum debug: builds {} piece {} {} at {} rot {} variant {}", BUILD_KINDS[buildKind], b.part(), b.palette(),
                            b.center(), b.rot(), b.variant());
                buildView(sp, 0);
                return;
            }
            if (step == 60) {
                long t = System.currentTimeMillis() / 1000;
                showBase = new net.minecraft.core.BlockPos(-12000 - (int) (t % 89) * 1024, 205, 12000 + (int) (t / 89 % 89) * 1024);
                sp.teleportTo(u, showBase.getX() + 0.5, 240, showBase.getZ() - 40.5, 0f, 30f);
                return;
            }
            if (step == 61 && showBase != null) {
                var b = showBase;
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int x = -54; x <= 54; x++)
                    for (int z = -16; z <= 46; z++) {
                        for (int y = -3; y <= -1; y++) u.setBlock(b.offset(x, y, z), arcanum.core.Reg.UNDERSIDE_STONE.get().defaultBlockState(), 2);
                        u.setBlock(b.offset(x, 0, z), arcanum.core.Reg.UNDERSIDE_MOSS.get().defaultBlockState(), 2);
                        // над площадкой — пусто: шпили и островки края не заслоняют постройки
                        for (int y = 1; y <= 48; y++) {
                            var q = b.offset(x, y, z);
                            if (!u.getBlockState(q).isAir()) u.setBlock(q, air, 2);
                        }
                    }
                var palettes = arcanum.underside.build.Palette.UNDERSIDE.toArray(arcanum.underside.build.Palette[]::new);
                for (int i = 0; i < palettes.length; i++) {
                    int cx = (i - 2) * 21;
                    var house = new arcanum.underside.build.UndersideBuildPiece(arcanum.underside.build.UndersideBuildPiece.Part.HOUSE, palettes[i],
                            b.offset(cx, 0, 0), 0, 500 + i, i);
                    house.build(u, house.getBoundingBox(), net.minecraft.util.RandomSource.create(i));
                    var tower = new arcanum.underside.build.UndersideBuildPiece(arcanum.underside.build.UndersideBuildPiece.Part.TOWER, palettes[i],
                            b.offset(cx, 0, 34), 0, 600 + i, i);
                    tower.build(u, tower.getBoundingBox(), net.minecraft.util.RandomSource.create(i));
                }
                ArcanumMod.LOG.info("Arcanum debug: builds palettes at {}", b);
                showView(sp, 0);
                return;
            }
            if (step >= 70) {
                showView(sp, step - 70);
                return;
            }
            if (step >= 40) buildView(sp, step - 40);
        });
    }

    private static net.minecraft.core.BlockPos showBase;

    /** Вид v площадки палитр: 0…4 — дом и башня палитры v наискосок спереди; 5, 6 — башни парами (Вуаль и Кристалл, Пепел и Топь). */
    private static void showView(net.minecraft.server.level.ServerPlayer sp, int v) {
        var b = showBase;
        if (b == null) return;
        if (v < 5) {
            int cx = b.getX() + (v - 2) * 21;
            lookFrom(sp, cx + 11.5, b.getY() + 9, b.getZ() - 23.5, cx + 0.5, b.getY() + 8, b.getZ() + 14);
        } else {
            double mid = b.getX() + 0.5 + (v == 5 ? -10.5 : 31.5);
            lookFrom(sp, mid, b.getY() + 13, b.getZ() + 12.5, mid, b.getY() + 15, b.getZ() + 34.5);
        }
    }

    /** Точка плана постройки в мире (план повёрнут на rot четвертей, как в Kit). */
    private static net.minecraft.world.phys.Vec3 planPoint(arcanum.underside.build.UndersideBuildPiece p, double x, double y, double z) {
        double rx, rz;
        switch (p.rot()) {
            case 1 -> { rx = -z; rz = x; }
            case 2 -> { rx = -x; rz = -z; }
            case 3 -> { rx = z; rz = -x; }
            default -> { rx = x; rz = z; }
        }
        return new net.minecraft.world.phys.Vec3(p.center().getX() + 0.5 + rx, p.center().getY() + y, p.center().getZ() + 0.5 + rz);
    }

    private static void planLook(net.minecraft.server.level.ServerPlayer sp, arcanum.underside.build.UndersideBuildPiece p,
                                 double x, double y, double z, double tx, double ty, double tz) {
        var a = planPoint(p, x, y, z);
        var b = planPoint(p, tx, ty, tz);
        lookFrom(sp, a.x, a.y, a.z, b.x, b.y, b.z);
    }

    /**
     * Наружный вид: камера (x, y, z) плана на цель (tx, ty, tz); если обзор чем-то закрыт (крона, скала), та же камера
     * поворачивается вокруг цели на четверть, половину, три четверти.
     */
    private static void planLookClear(net.minecraft.server.level.ServerPlayer sp, arcanum.underside.build.UndersideBuildPiece p,
                                      double x, double y, double z, double tx, double ty, double tz) {
        var target = planPoint(p, tx, ty, tz);
        for (int q = 0; q < 4; q++) {
            double dx = x - tx, dz = z - tz;
            for (int i = 0; i < q; i++) {
                double t = dx;
                dx = -dz;
                dz = t;
            }
            var cam = planPoint(p, tx + dx, y, tz + dz);
            if (clearNear(sp.serverLevel(), cam, target) || q == 3) {
                if (q > 0) ArcanumMod.LOG.info("Arcanum debug: builds view turned {} quarters", q);
                lookFrom(sp, cam.x, cam.y, cam.z, target.x, target.y, target.z);
                return;
            }
        }
    }

    private static void buildView(net.minecraft.server.level.ServerPlayer sp, int v) {
        if (buildPieces.isEmpty()) return;
        var p = buildPieces.get(0);
        switch (BUILD_KINDS[buildKind] + "_" + BUILD_VIEWS[buildKind][Math.min(v, BUILD_VIEWS[buildKind].length - 1)]) {
            case "hamlet_wide" -> {
                // середина хутора по всем домам
                double cx = 0, cz = 0;
                for (var b : buildPieces) {
                    cx += b.center().getX() + 0.5;
                    cz += b.center().getZ() + 0.5;
                }
                cx /= buildPieces.size();
                cz /= buildPieces.size();
                double y = p.center().getY();
                var target = new net.minecraft.world.phys.Vec3(cx, y + 3, cz);
                int[][] cams = {{-26, -32}, {32, -26}, {26, 32}, {-32, 26}};
                for (int[] c : cams) {
                    var cam = new net.minecraft.world.phys.Vec3(cx + c[0], y + 22, cz + c[1]);
                    if (clearNear(sp.serverLevel(), cam, target) || c == cams[3]) {
                        lookFrom(sp, cam.x, cam.y, cam.z, target.x, target.y, target.z);
                        break;
                    }
                }
            }
            case "hamlet_front" -> planLookClear(sp, p, 6, 4.5, -15, 0, 4, 0);
            case "hamlet_inside" -> {
                int hz = arcanum.underside.build.Builds.houseHalf(p.variant());
                planLook(sp, p, 2.2, 2.9, -hz + 1.4, -1, 1.6, hz - 1);
            }
            case "tower_front" -> planLookClear(sp, p, 12, 9, -24, 0, 12, 0);
            case "tower_top" -> {
                int h = arcanum.underside.build.Builds.towerHeight(p.seed());
                planLookClear(sp, p, 9, h + 12, -11, 0, h + 2, 0);
            }
            case "tower_inside" -> planLook(sp, p, 2.4, 2.4, -2.6, -0.5, 6, 1.5);
            case "castle_wide" -> planLookClear(sp, p, -28, 26, -34, 0, 6, 0);
            case "castle_gate" -> planLookClear(sp, p, 7, 5, -27, 0, 6, -12);
            case "castle_yard" -> planLook(sp, p, 0.5, 11.5, -12, 0, 3, 6);
            case "castle_hall" -> planLook(sp, p, 0.5, 3.6, 1.8, 0, 2.2, 10);
            case "ruins_wide" -> planLookClear(sp, p, 13, 9, -15, 0, 2, 0);
            case "ruins_close" -> planLookClear(sp, p, -8, 4, 9, 0, 1.5, 0);
            case "ruins_side" -> planLookClear(sp, p, 15, 5, 4, 0, 2, 0);
            default -> { }
        }
    }

    /** Обзор чист на первой половине пути от камеры: дальше — сама постройка, её стены цель и закрывают. */
    private static boolean clearNear(net.minecraft.server.level.ServerLevel u, net.minecraft.world.phys.Vec3 cam, net.minecraft.world.phys.Vec3 target) {
        for (int i = 0; i <= 32; i++) {
            var s = u.getBlockState(net.minecraft.core.BlockPos.containing(cam.lerp(target, i / 32.0 * 0.5)));
            if (!s.isAir() && !s.canBeReplaced()) return false;
        }
        return true;
    }

    private static final int[][] TOUR_CAMS = {{15, 9, 19}, {-15, 9, 19}, {15, 9, -19}, {-15, 9, -19}, {19, 7, 0}, {-19, 7, 0}};

    /** Обзор чист: на отрезке от камеры к цели нет твёрдых блоков и листвы (трава и цветы не мешают). */
    private static boolean clearView(net.minecraft.server.level.ServerLevel u, net.minecraft.world.phys.Vec3 cam, net.minecraft.world.phys.Vec3 target) {
        int blocked = 0;
        for (int i = 0; i <= 48; i++) {
            var p = net.minecraft.core.BlockPos.containing(cam.lerp(target, i / 48.0 * 0.9));
            var s = u.getBlockState(p);
            if (!s.isAir() && !s.canBeReplaced()) blocked++;
        }
        return blocked == 0;
    }

    /** Витрина: ряд полных блоков, ряд ступеней и плит, ряд почв с растениями и балка с вуаль-корнями. */
    private static void buildShowcase(net.minecraft.server.level.ServerLevel u, net.minecraft.core.BlockPos c) {
        var R = new Object() {
            void set(int dx, int dy, int dz, net.minecraft.world.level.block.state.BlockState s) {
                u.setBlock(c.offset(dx, dy, dz), s, 3);
            }
        };
        for (int dx = -7; dx <= 7; dx++) for (int dz = -2; dz <= 6; dz++) {
            R.set(dx, -1, dz, arcanum.core.Reg.POLISHED_UNDERSIDE_STONE.get().defaultBlockState());
            for (int dy = 0; dy <= 6; dy++) R.set(dx, dy, dz, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
        net.minecraft.world.level.block.Block[] full = {arcanum.core.Reg.VEILWOOD_LOG.get(), arcanum.core.Reg.VEILWOOD_PLANKS.get(),
                arcanum.core.Reg.VEIL_LEAVES.get(), arcanum.core.Reg.POLISHED_UNDERSIDE_STONE.get(), arcanum.core.Reg.UNDERSIDE_STONE_BRICKS.get(),
                arcanum.core.Reg.CHISELED_UNDERSIDE_STONE.get(), arcanum.core.Reg.UNDERSIDE_STONE.get(), arcanum.core.Reg.UNDERSIDE_MOSS.get(),
                net.minecraft.world.level.block.Blocks.CALCITE, net.minecraft.world.level.block.Blocks.SOUL_SOIL, net.minecraft.world.level.block.Blocks.MUD};
        for (int i = 0; i < full.length; i++) {
            var s = full[i].defaultBlockState();
            if (s.hasProperty(net.minecraft.world.level.block.LeavesBlock.PERSISTENT)) s = s.setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
            R.set(i - 5, 0, 0, s);
        }
        var south = net.minecraft.core.Direction.NORTH;
        R.set(-4, 0, 2, arcanum.core.Reg.VEILWOOD_STAIRS.get().defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, south));
        R.set(-2, 0, 2, arcanum.core.Reg.VEILWOOD_SLAB.get().defaultBlockState());
        R.set(0, 0, 2, arcanum.core.Reg.UNDERSIDE_STONE_BRICK_STAIRS.get().defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, south));
        R.set(2, 0, 2, arcanum.core.Reg.UNDERSIDE_STONE_BRICK_SLAB.get().defaultBlockState());
        R.set(4, 0, 2, arcanum.core.Reg.UNDERSIDE_STONE_BRICK_WALL.get().defaultBlockState());
        R.set(5, 0, 2, arcanum.core.Reg.UNDERSIDE_STONE_BRICK_WALL.get().defaultBlockState());
        net.minecraft.world.level.block.Block[][] beds = {
                {arcanum.core.Reg.UNDERSIDE_MOSS.get(), arcanum.core.Reg.GLIMMER_GRASS.get()},
                {arcanum.core.Reg.UNDERSIDE_MOSS.get(), arcanum.core.Reg.GLOWCAP.get()},
                {net.minecraft.world.level.block.Blocks.SOUL_SOIL, arcanum.core.Reg.ASH_THISTLE.get()},
                {net.minecraft.world.level.block.Blocks.MUD, arcanum.core.Reg.JELLY_BULB.get()},
                {arcanum.core.Reg.UNDERSIDE_MOSS.get(), arcanum.core.Reg.VEILWOOD_SAPLING.get()}};
        for (int i = 0; i < beds.length; i++) {
            R.set(i * 2 - 4, -1, 4, beds[i][0].defaultBlockState());
            R.set(i * 2 - 4, 0, 4, beds[i][1].defaultBlockState());
        }
        R.set(-5, 0, 4, arcanum.core.Reg.POTTED_GLOWCAP.get().defaultBlockState());
        for (int dx = -6; dx <= 6; dx++) R.set(dx, 4, 5, arcanum.core.Reg.UNDERSIDE_STONE_BRICKS.get().defaultBlockState());
        for (int dx : new int[]{-5, -1, 3, 5}) {
            int len = dx == -1 ? 3 : 2;
            for (int k = 1; k <= len; k++)
                R.set(dx, 4 - k, 5, arcanum.core.Reg.VEIL_ROOTS.get().defaultBlockState().setValue(arcanum.underside.flora.VeilRootsBlock.TIP, k == len));
        }
    }

    static void lookFrom(net.minecraft.server.level.ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - y, dz = tz - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        sp.teleportTo(sp.serverLevel(), x, y - sp.getEyeHeight(), z, yaw, pitch);
    }

    /**
     * 0 — арена Сердца в 120 блоках к востоку и 140 к северу на высоте 200, Ткач без ИИ лицом на юг в 2 блоках над полом, три
     * свиньи-мишени; зритель над ареной с юга; 1 — Великий станок изнутри арены; 2 — низ диска (цепи с фонарями);
     * 10… — кадры вплотную по WEAVE_VIEWS; 100 — игра 1 тик в секунду; 110 — Ткач целиком спереди; 112 — арена сверху
     * наискосок; 150 — нити и хлыст; 151 — челнок; 152 — петли; 153 — полосы Основы; 154 — фаза 2 (поле Плетения,
     * рёв); 155 — фаза 3 (эхо) и разрывы; 200 — игра снова 20 тиков, Ткач спереди; 201 — арена со станком.
     */
    private static void weaveStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            var c = weaveCenter;
            if (step == 0) {
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.setWeatherParameters(12000, 0, false, false);
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                // в 140 к северу: на 120 к востоку на высоте 200 сцены Стража и логов строят свои арены (мир отладки
                // живёт между запусками — их стены заслоняли кадры)
                c = net.minecraft.core.BlockPos.containing(sp.getX() + 120, 200, sp.getZ() - 140);
                weaveCenter = c;
                arcanum.underside.WorldHeart.build(level, c);
                var w = arcanum.core.Reg.WORLD_WEAVER.get().create(level);
                if (w != null) {
                    w.setArena(c.above(), null);
                    w.moveTo(c.getX() + 0.5, c.getY() + 3, c.getZ() + 6.5, 0f, 0f);
                    w.setNoAi(true);
                    w.setYHeadRot(0f);
                    w.setYBodyRot(0f);
                    level.addFreshEntity(w);
                    weaveId = w.getId();
                }
                WEAVE_PIGS.clear();
                for (double[] p : new double[][]{{3.5, 13.0}, {-6.5, 11.5}, {9.5, 8.5}}) {
                    var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
                    if (pig == null) continue;
                    pig.moveTo(c.getX() + 0.5 + p[0], c.getY() + 1, c.getZ() + 0.5 + p[1], 180f, 0f);
                    pig.setNoAi(true);
                    pig.setInvulnerable(true);
                    level.addFreshEntity(pig);
                    WEAVE_PIGS.add(pig.getId());
                }
                lookFrom(sp, c.getX() + 0.5, c.getY() + 15, c.getZ() + 27, c.getX() + 0.5, c.getY() + 3, c.getZ() - 2);
                return;
            }
            var w = level.getEntity(weaveId) instanceof arcanum.boss.WorldWeaver ww ? ww : null;
            if (w == null) return;
            java.util.List<net.minecraft.world.entity.LivingEntity> pigs = new java.util.ArrayList<>();
            for (int id : WEAVE_PIGS) if (level.getEntity(id) instanceof net.minecraft.world.entity.LivingEntity l) pigs.add(l);
            if (step == 1) { // станок изнутри арены, чуть сбоку
                lookFrom(sp, c.getX() + 4.5, c.getY() + 5.5, c.getZ() - 3.5, c.getX() + 0.5, c.getY() + 6, c.getZ() - 14.5);
                return;
            }
            if (step == 2) { // низ диска: цепи с фонарями
                lookFrom(sp, c.getX() + 24.5, c.getY() - 6, c.getZ() + 8.5, c.getX() + 0.5, c.getY() - 5, c.getZ() + 0.5);
                return;
            }
            if (step >= 10 && step < 10 + WEAVE_VIEWS.length || step == 110) {
                MaidenView v = step == 110 ? new MaidenView("act", 0, 25, 7.5, 2.6) : WEAVE_VIEWS[step - 10];
                view(sp, w, v.around(), v.dist(), v.aim());
                return;
            }
            // п. 4.98 («weaver_moves»): 103 — игра 4 тика в секунду, Ткач спереди; 115 — 5 тиков, арена наискосок сверху;
            // 120–122 — арена сверху, катушка, спираль; 160 — прялка из середины; 161 — полог; 162 — иглы по свиньям
            if (step == 103) {
                server.tickRateManager().setTickRate(4f);
                view(sp, w, 25, 7.5, 2.6);
                return;
            }
            if (step == 115) { // с юга, между катушками (с юго-востока середину заслоняла катушка)
                server.tickRateManager().setTickRate(5f);
                lookFrom(sp, c.getX() + 3.5, c.getY() + 12.5, c.getZ() + 19.5, c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5);
                return;
            }
            if (step >= 120 && step <= 122) {
                arcanum.underside.WorldHeart.decorate(level, c); // мир отладки живёт между запусками — убранство заново
                switch (step) {
                    case 120 -> lookFrom(sp, c.getX() + 0.5, c.getY() + 26, c.getZ() + 14.5, c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
                    case 121 -> lookFrom(sp, c.getX() + 4.5, c.getY() + 4.5, c.getZ() + 5, c.getX() + 9.5, c.getY() + 3.5, c.getZ() + 9.5);
                    default -> lookFrom(sp, c.getX() - 7.5, c.getY() + 9, c.getZ() + 12.5, c.getX() + 1.5, c.getY(), c.getZ() - 1.5);
                }
                return;
            }
            if (step == 160) {
                w.moveTo(c.getX() + 0.5, c.getY() + 1 + arcanum.boss.logic.WeaverMath.REEL_HOVER, c.getZ() + 0.5, 0f, 0f);
                w.startReel(level, -Math.PI / 2);
                return;
            }
            if (step == 161) {
                w.startCanopy(level, 4242, 3);
                return;
            }
            if (step == 162) {
                w.moveTo(c.getX() + 0.5, c.getY() + 3, c.getZ() + 6.5, 0f, 0f);
                w.needles(level, pigs);
                return;
            }
            if (step == 112) {
                lookFrom(sp, c.getX() + 14.5, c.getY() + 13, c.getZ() + 18.5, c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5);
                return;
            }
            if (step == 100) {
                server.tickRateManager().setTickRate(1f);
                return;
            }
            switch (step) {
                case 150 -> {
                    for (int k = 0; k < 3; k++) w.weaveThread(level).age = arcanum.boss.logic.WeaverMath.THREAD_WARN;
                    if (!pigs.isEmpty()) w.whip(level, pigs.subList(0, 1));
                }
                case 151 -> {
                    if (!pigs.isEmpty()) w.throwShuttle(level, pigs.subList(0, 1));
                }
                case 152 -> w.snare(level, pigs);
                case 153 -> w.warpStripes(level);
                case 154 -> {
                    w.setHealth(w.getMaxHealth() * 0.55f);
                    w.updatePhase(level);
                }
                case 155 -> {
                    for (var l : w.links()) l.done = true;
                    w.setHealth(w.getMaxHealth() * 0.25f);
                    w.updatePhase(level);
                    for (int k = 0; k < 2; k++) w.rend(level, pigs);
                }
                case 200 -> {
                    server.tickRateManager().setTickRate(20f);
                    view(sp, w, 0, 8.0, 2.6);
                }
                // сверху изнутри круга колонн — фонари на колоннах кадр не загораживают
                case 201 -> lookFrom(sp, c.getX() + 8.5, c.getY() + 12, c.getZ() + 7.5, c.getX() + 0.5, c.getY() + 3, c.getZ() - 6.5);
                default -> {
                }
            }
        });
    }

    private static net.minecraft.core.BlockPos fxBase = net.minecraft.core.BlockPos.ZERO;

    private static void fxSetup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        mc.options.hideGui = true;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = server.overworld();
            level.setDayTime(6000);
            level.setWeatherParameters(1200000, 0, false, false);
            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() + 96, 240, sp.getZ() + 64);
            for (int dx = -10; dx <= 10; dx++) for (int dz = -3; dz <= 16; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), Math.floorMod(dx + dz, 5) == 0
                        ? net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                        : net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES.defaultBlockState());
                for (int dy = 1; dy <= 6; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            fxBase = base.above();
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5, 0f, 24f);
            sp.getInventory().clearContent();
        });
    }

    /** Эффект с сервера в точке (ox, oy, oz) от центра площадки (игрок смотрит на +Z) и звук, если указан. */
    private static void fxAt(Minecraft mc, arcanum.core.Fx.Kind kind, double ox, double oy, double oz, net.minecraft.world.phys.Vec3 dir,
                             int rgb, float strength, String sound) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.level == null) return;
        var dim = mc.level.dimension();
        server.execute(() -> {
            var level = server.getLevel(dim);
            if (level == null) return;
            var at = net.minecraft.world.phys.Vec3.atBottomCenterOf(fxBase).add(ox, oy, oz);
            arcanum.core.Fx.send(level, kind, at, dir, rgb, strength);
            if (sound != null) level.playSound(null, net.minecraft.core.BlockPos.containing(at), arcanum.core.Reg.sfx(sound),
                    net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1f);
        });
    }

    /** Курсор в точку интерфейса (для снимка наведения). */
    private static void mouseAt(Minecraft mc, double guiX, double guiY) {
        double k = mc.getWindow().getGuiScale();
        net.neoforged.fml.util.ObfuscationReflectionHelper.setPrivateValue(net.minecraft.client.MouseHandler.class, mc.mouseHandler, guiX * k, "xpos");
        net.neoforged.fml.util.ObfuscationReflectionHelper.setPrivateValue(net.minecraft.client.MouseHandler.class, mc.mouseHandler, guiY * k, "ypos");
    }

    private static PaperButton fxButton;

    /** Один эффект плана: род, смещение от центра площадки, направление, цвет, сила, звук (или null). */
    private record FxEff(arcanum.core.Fx.Kind kind, double ox, double oy, double oz, double dx, double dy, double dz, int rgb, float s, String sound) {}

    /** Шаг плана: эффекты и снимки через at[i] тиков после того, как клиент увидел первый эффект. */
    private record FxPlan(String[] shots, int[] at, FxEff... effs) {}

    private static final FxPlan[] FX_PLAN = {
            new FxPlan(new String[]{"cast_a", "cast_b"}, new int[]{1, 4},
                    new FxEff(arcanum.core.Fx.Kind.CAST, -0.8, 1.3, 3.2, 1, 0.3, 0.4, 0x7FE0FF, 1f, "staff.cast")),
            new FxPlan(new String[]{"slam_a", "slam_b", "slam_c"}, new int[]{1, 4, 9},
                    new FxEff(arcanum.core.Fx.Kind.SLAM, 0, 0, 7, 0, 0, 0, 0xB070F0, 1.3f, "fx.slam")),
            new FxPlan(new String[]{"beam"}, new int[]{2},
                    new FxEff(arcanum.core.Fx.Kind.BEAM, -4, 1.4, 6, 8, -0.6, 0, 0xF8D860, 1f, null)),
            new FxPlan(new String[]{"chord_a", "chord_b"}, new int[]{3, 10},
                    new FxEff(arcanum.core.Fx.Kind.CHORD, 0, 0, 6, 0, 0, 0, 0x80C8FF, 1f, null)),
            new FxPlan(new String[]{"hit"}, new int[]{2},
                    new FxEff(arcanum.core.Fx.Kind.HIT, -1.2, 1.2, 4, 0, 0, 1, 0x7FE0FF, 1f, "fx.impact"),
                    new FxEff(arcanum.core.Fx.Kind.HIT, 1.2, 1.2, 4, 0, 0, 1, 0xD070FF, 1f, null)),
            new FxPlan(new String[]{"ritual_a", "ritual_b"}, new int[]{3, 12},
                    new FxEff(arcanum.core.Fx.Kind.RITUAL, 0, 0.5, 6, 0, 0, 0, 0xC49CFF, 1f, "ritual.success")),
            new FxPlan(new String[]{"unlock"}, new int[]{8},
                    new FxEff(arcanum.core.Fx.Kind.UNLOCK, 0, 0, 4.5, 0, 0, 0, 0x7FE0FF, 1f, "research.unlock")),
            new FxPlan(new String[]{"boss_death_a", "boss_death_b", "boss_death_c"}, new int[]{2, 8, 18},
                    new FxEff(arcanum.core.Fx.Kind.BOSS_DEATH, 0, 0, 9, 0, 0, 0, 0xF8D860, 1.3f, "fx.boss_death")),
            new FxPlan(new String[]{"fizzle_dust"}, new int[]{3},
                    new FxEff(arcanum.core.Fx.Kind.FIZZLE, -1, 1.3, 3, 0, 0, 0, 0x7A7A84, 1f, "staff.fizzle"),
                    new FxEff(arcanum.core.Fx.Kind.DUST, 1.5, 0, 5, 0, 0, 0, 0x5E5866, 1f, null)),
    };
    private static int fxIndex, fxAsked = -1, fxSeen = -1, fxPlayed, fxUiStart = -1;

    private static void fxStep(Minecraft mc, int k) {
        if (fxIndex < FX_PLAN.length) {
            FxPlan plan = FX_PLAN[fxIndex];
            if (fxAsked < 0) {
                fxPlayed = WorldFx.played;
                fxAsked = k;
                for (FxEff e : plan.effs()) fxAt(mc, e.kind(), e.ox(), e.oy(), e.oz(), new net.minecraft.world.phys.Vec3(e.dx(), e.dy(), e.dz()), e.rgb(), e.s(), e.sound());
                return;
            }
            if (fxSeen < 0) {
                if (WorldFx.played <= fxPlayed && k - fxAsked < 200) return;
                fxSeen = k;
                ArcanumMod.LOG.info("Arcanum debug: fx {} seen after {} ticks", plan.shots()[0], k - fxAsked);
                // at — в тиках по 50 мс от прихода эффекта; снимает onFrame после ближайшего кадра
                for (int i = 0; i < plan.at().length; i++) fxQueue.put(plan.shots()[i], WorldFx.lastPlayed + plan.at()[i] * 50L);
            }
            int t = k - fxSeen;
            if (fxQueue.isEmpty() && t >= 30) {
                fxIndex++;
                fxAsked = fxSeen = -1;
            }
            return;
        }
        // Интерфейс: анимации замедлены впятеро (UiMotion.slow), иначе за тик (50 мс) они почти заканчиваются.
        if (fxUiStart < 0) fxUiStart = k;
        int t = k - fxUiStart;
        switch (t) {
            case 0 -> {
                UiMotion.slow = 5f;
                mc.options.hideGui = false;
                mouseAt(mc, 2, 2);
                mc.setScreen(JournalScreen.demo(ArcanumMod.rl("alchemy"), null));
            }
            case 3 -> shot(mc, "ui_open_a");
            case 9 -> shot(mc, "ui_open_b");
            case 30 -> shot(mc, "ui_journal");
            case 35 -> {
                fxButton = null;
                if (mc.screen != null) for (var c : mc.screen.children()) {
                    if (c instanceof PaperButton b && b.active && fxButton == null) fxButton = b;
                }
                if (fxButton != null) mouseAt(mc, fxButton.getX() + fxButton.getWidth() / 2.0, fxButton.getY() + fxButton.getHeight() / 2.0);
            }
            case 40 -> shot(mc, "ui_hover_a");
            case 52 -> shot(mc, "ui_hover");
            case 60 -> {
                if (fxButton != null) {
                    fxButton.playDownSound(mc.getSoundManager());
                    fxButton.onPress();
                }
            }
            case 64 -> shot(mc, "ui_turn_a");
            case 70 -> shot(mc, "ui_turn_b");
            case 88 -> shot(mc, "ui_after");
            // узел «Основ» в центре холста: наведение — узел приподнимается, ореол ярче
            case 92 -> mouseAt(mc, mc.getWindow().getGuiScaledWidth() / 2.0, mc.getWindow().getGuiScaledHeight() / 2.0 + 10);
            case 106 -> shot(mc, "ui_node");
            case 112 -> {
                UiMotion.slow = 1f;
                mc.setScreen(null);
                done = true;
                ArcanumMod.LOG.info("Arcanum debug: fx done");
            }
            default -> {
            }
        }
    }

    /** Есть ещё не снятые кадры: сцене рано двигать камеру. */
    static boolean pending() {
        return !fxQueue.isEmpty();
    }

    /** Снимок через ms миллисекунд — сразу после ближайшего отрисованного кадра (onFrame), а не в тике. */
    static void shotAfter(String name, long ms) {
        fxQueue.put(name, net.minecraft.Util.getMillis() + ms);
    }

    /** Сцена закончена: больше не тикать и написать в лог «<сцена> done». */
    static void finish(String scene) {
        done = true;
        ArcanumMod.LOG.info("Arcanum debug: {} done", scene);
    }

    static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                msg -> ArcanumMod.LOG.info("Arcanum debug: screenshot {} {} — {}", SCREEN, name, msg.getString()));
    }

    /**
     * Ткач в Сердце: 0 — игрок в выживании (с сопротивлением) на смотровом блоке за южным краем, Ткач явился и сразу
     * ранен до 59 % — поле Плетения; 1 — все нити связаны настоящими кристаллами звеньев, удар до 25 % — эхо.
     */
    private static void weaverStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null || !arcanum.underside.Underside.is(sp.level())) return;
            var level = sp.serverLevel();
            var c = arcanum.underside.WorldHeart.CENTER;
            if (step == 0) {
                server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                var view = c.offset(0, 9, 19);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(view.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                }
                // Удар нитью отбрасывает: для снимка игрок стоит намертво.
                var kb = sp.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
                if (kb != null) kb.setBaseValue(1.0);
                sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 1200, 4, false, false));
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 1200, 0, false, false));
                sp.teleportTo(level, view.getX() + 0.5, view.getY() + 1, view.getZ() + 0.5, 180f, 32f);
                var w = arcanum.underside.WorldHeart.summonWeaver(level, c);
                if (w == null) return;
                w.invulnerableTime = 0;
                w.hurt(level.damageSources().generic(), w.getMaxHealth() * 0.41f);
                StringBuilder sb = new StringBuilder();
                for (var l : w.links()) sb.append(String.format(" %s—%s at %s", l.ea, l.ec, l.node));
                ArcanumMod.LOG.info("Arcanum debug: weaver hp {}/{} phase {} shielded {} links{}", w.getHealth(), w.getMaxHealth(),
                        w.phase(), w.shielded(), sb);
                return;
            }
            var w = arcanum.underside.WorldHeart.weaver(level, c);
            if (w == null) return;
            var tree = arcanum.essence.Essences.tree(level.registryAccess());
            var held = sp.getMainHandItem().copy();
            for (var l : w.links()) {
                String link = arcanum.underside.logic.LockMath.links(tree, l.ea, l.ec).get(0);
                sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        arcanum.content.EssenceCrystalItem.of(net.minecraft.resources.ResourceLocation.parse(link)));
                w.tryLink(level, sp, l);
            }
            sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
            w.invulnerableTime = 0;
            w.hurt(level.damageSources().generic(), w.getMaxHealth() * 0.35f);
            w.updatePhase(level);
            StringBuilder sb = new StringBuilder();
            for (var e : w.echoEntities()) sb.append(' ').append(e.getType().toShortString()).append(String.format("(%.0f)", e.getHealth()));
            ArcanumMod.LOG.info("Arcanum debug: weaver hp {} phase {} shielded {} echoes{}", w.getHealth(), w.phase(), w.shielded(), sb);
        });
    }

    private static final String[] PUZZLE_TOUR = {"lock", "mirrors", "mirrors_solved", "arena"};

    /** Комната лабиринта tourStart: первая с типом room (и видом головоломки kind, если задан); {индекс, x, z} или null. */
    private static int[] findRoom(net.minecraft.server.level.ServerLevel level, arcanum.underside.logic.LabyrinthLayout.Room room,
                                  arcanum.underside.logic.LabyrinthLayout.Puzzle kind) {
        var c = new net.minecraft.world.level.ChunkPos(tourStart);
        var layout = arcanum.underside.logic.LabyrinthLayout.generate(
                arcanum.underside.logic.LabyrinthMath.layoutSeed(arcanum.underside.Labyrinths.seed(level), c.x, c.z));
        for (int i = 0; i < 81; i++) {
            if (layout.room(i) != room || (kind != null && layout.puzzle(i) != kind)) continue;
            return new int[]{i, arcanum.underside.logic.LabyrinthMath.roomMin(c.x, arcanum.underside.logic.LabyrinthLayout.col(i)),
                    arcanum.underside.logic.LabyrinthMath.roomMin(c.z, arcanum.underside.logic.LabyrinthLayout.row(i))};
        }
        return null;
    }

    private static arcanum.underside.logic.MirrorMath.Layout mirrorLayout(net.minecraft.server.level.ServerLevel level, int cell) {
        var c = new net.minecraft.world.level.ChunkPos(tourStart);
        long layoutSeed = arcanum.underside.logic.LabyrinthMath.layoutSeed(arcanum.underside.Labyrinths.seed(level), c.x, c.z);
        return arcanum.underside.logic.MirrorMath.generate(layoutSeed * 31 + cell);
    }

    /**
     * Шаг обхода головоломок. Летим в творческом (зритель не считается игроком рядом — Светоч бы не светил):
     * 0 — замок (в лог — что просят пьедесталы); 1 — зеркальный зал сверху (потолок снят для снимка, в лог —
     * повороты призм); 2 — призмы по решению; 3 — арена: игрок в выживании у Сердца, оно будит босса.
     */
    private static void puzzleStep(Minecraft mc, int step) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || tourStart == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null || !arcanum.underside.Underside.is(sp.level())) return;
            var level = sp.serverLevel();
            int floor = arcanum.underside.logic.LabyrinthMath.FLOOR_Y;
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 2400, 0, false, false));
            if (step < 3) {
                sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
            }
            if (step == 0) {
                int[] r = findRoom(level, arcanum.underside.logic.LabyrinthLayout.Room.PUZZLE, arcanum.underside.logic.LabyrinthLayout.Puzzle.LOCK);
                if (r == null) return;
                sp.teleportTo(level, r[1] + 8.5, floor + 2, r[2] + 13.5, 180f, 20f);
                var be = level.getBlockEntity(new net.minecraft.core.BlockPos(r[1] + 4, floor + 1, r[2] + 5));
                if (be instanceof arcanum.underside.LockPedestalBlockEntity p && p.required() != null) {
                    String[] req = p.required();
                    ArcanumMod.LOG.info("Arcanum debug: lock room {} wants {} … {} links {} seal {}", r[0], req[0], req[1],
                            arcanum.underside.logic.LockMath.links(arcanum.essence.Essences.tree(level.registryAccess()), req[0], req[1]),
                            level.getBlockState(new net.minecraft.core.BlockPos(r[1] + 12, floor + 1, r[2] + 11)).getBlock());
                } else {
                    ArcanumMod.LOG.info("Arcanum debug: lock room {} has no pedestal: {}", r[0], be);
                }
                return;
            }
            if (step == 1 || step == 2) {
                int[] r = findRoom(level, arcanum.underside.logic.LabyrinthLayout.Room.PUZZLE, arcanum.underside.logic.LabyrinthLayout.Puzzle.MIRRORS);
                if (r == null) return;
                var layout = mirrorLayout(level, r[0]);
                if (step == 1) {
                    // Над лабиринтом могут быть острова — для снимка расчищаем столб над залом.
                    for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 7; y <= 26; y++) {
                        level.setBlock(new net.minecraft.core.BlockPos(r[1] + x, floor + y, r[2] + z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                    }
                    StringBuilder sb = new StringBuilder();
                    for (var m : layout.mirrors()) {
                        var s = level.getBlockState(new net.minecraft.core.BlockPos(r[1] + m.x(), floor + 1, r[2] + m.z()));
                        sb.append(String.format(" (%d,%d) world=%s init=%s sol=%s", m.x(), m.z(),
                                s.hasProperty(arcanum.underside.MirrorBlock.SLASH) ? s.getValue(arcanum.underside.MirrorBlock.SLASH) : "?", m.initial(), m.solution()));
                    }
                    ArcanumMod.LOG.info("Arcanum debug: mirrors room {} emitter z {} receiver {},{} mirrors{}", r[0], layout.emitterZ(),
                            layout.receiverX(), layout.receiverZ(), sb);
                } else {
                    for (var m : layout.mirrors()) {
                        var p = new net.minecraft.core.BlockPos(r[1] + m.x(), floor + 1, r[2] + m.z());
                        var s = level.getBlockState(p);
                        if (s.is(arcanum.core.Reg.MIRROR.get())) level.setBlockAndUpdate(p, s.setValue(arcanum.underside.MirrorBlock.SLASH, m.solution()));
                    }
                }
                // Сверху, лицом на север: восток — справа, север — вверху кадра.
                sp.teleportTo(level, r[1] + 8.5, floor + 20, r[2] + 8.5, 180f, 90f);
                return;
            }
            int[] m = findRoom(level, arcanum.underside.logic.LabyrinthLayout.Room.PUZZLE, arcanum.underside.logic.LabyrinthLayout.Puzzle.MIRRORS);
            if (m != null) {
                var layout = mirrorLayout(level, m[0]);
                var emitter = level.getBlockEntity(new net.minecraft.core.BlockPos(m[1], floor + 1, m[2] + layout.emitterZ()));
                ArcanumMod.LOG.info("Arcanum debug: mirrors solved {} receiver {} seal {}",
                        emitter instanceof arcanum.underside.BeamEmitterBlockEntity e && e.solved(),
                        level.getBlockState(new net.minecraft.core.BlockPos(m[1] + layout.receiverX(), floor + 1, m[2] + layout.receiverZ())),
                        level.getBlockState(new net.minecraft.core.BlockPos(m[1] + 12, floor + 1, m[2] + 11)).getBlock());
            }
            int[] a = findRoom(level, arcanum.underside.logic.LabyrinthLayout.Room.BOSS, null);
            if (a == null) return;
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 600, 4, false, false));
            sp.teleportTo(level, a[1] + 8.5, floor + 1, a[2] + 12.5, 180f, -5f);
        });
    }

    /** Арена после пробуждения: фаза Сердца и кто проснулся. */
    private static void logArena(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || tourStart == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            int[] a = findRoom(level, arcanum.underside.logic.LabyrinthLayout.Room.BOSS, null);
            if (a == null) return;
            var heartPos = new net.minecraft.core.BlockPos(a[1] + 8, arcanum.underside.logic.LabyrinthMath.FLOOR_Y + 1, a[2] + 8);
            if (level.getBlockEntity(heartPos) instanceof arcanum.underside.LabyrinthHeartBlockEntity h) {
                StringBuilder sb = new StringBuilder();
                for (var e : h.bosses(level)) sb.append(' ').append(e.getType().toShortString()).append(String.format("(%.0f/%.0f)", e.getHealth(), e.getMaxHealth()));
                ArcanumMod.LOG.info("Arcanum debug: arena boss {} phase {} bosses{}", h.boss(),
                        level.getBlockState(heartPos).getValue(arcanum.underside.LabyrinthHeartBlock.PHASE), sb);
            }
        });
    }

    /**
     * Оба босса тира 4 на площадке y=240 (без ИИ): Матерь Слизи уже поделилась надвое, вокруг — порченая слизь;
     * справа — Безмолвный Хор. Полосы боссов вверху экрана.
     */
    private static void showBosses(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(6000);
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
            var base = net.minecraft.core.BlockPos.containing(sp.getX() + 64, 240, sp.getZ());
            for (int dx = -9; dx <= 9; dx++) for (int dz = -8; dz <= 8; dz++) {
                level.setBlockAndUpdate(base.offset(dx, 0, dz), arcanum.core.Reg.STEADFAST_MASONRY.get().defaultBlockState());
                level.setBlockAndUpdate(base.offset(dx, 9, dz), net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
            }
            sp.teleportTo(level, base.getX() + 0.5, base.getY() + 1, base.getZ() - 7.5, 0f, 10f);
            var home = base.offset(-4, 1, 3);
            var mother = arcanum.core.Reg.MOTHER_OF_SLIME.get().create(level);
            if (mother != null) {
                mother.moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 180f, 0f);
                mother.setArena(home, null);
                mother.scaleHealth(level);
                level.addFreshEntity(mother);
                mother.hurt(level.damageSources().generic(), mother.getMaxHealth() * 0.3f);
                for (var part : mother.birth(level, 3)) part.setNoAi(true);
                for (int i = 0; i < 6; i++) mother.layOoze(level, home.offset(i - 3, 0, 2));
            }
            var choirHome = base.offset(5, 1, 3);
            for (var s : arcanum.boss.ChoirSinger.summon(level, choirHome, null)) {
                s.setNoAi(true);
                s.setYRot(180f);
                s.setYHeadRot(180f);
                s.setYBodyRot(180f);
            }
        });
    }

    /** После перехода: где игрок, на чём стоит, и портал домой в рамке площадки — для снимка. */
    private static void undersideArrived(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            var feet = sp.blockPosition();
            // Рамка домой: у площадки — в 3 блоках к северу, во входной комнате лабиринта — в 4 к югу.
            // В Сердце Изнанки рамка — в 2 блоках к югу от места прибытия.
            var frame = SCREEN.equals("weaver_portal") ? feet.offset(-1, 0, 2) : SCREEN.startsWith("labyrinth") ? feet.offset(-1, 0, 4) : feet.offset(-1, 0, -3);
            int cells = arcanum.underside.Underside.is(level) ? arcanum.underside.UndersideKeyItem.open(level, frame) : -1;
            if (SCREEN.startsWith("labyrinth")) {
                ArcanumMod.LOG.info("Arcanum debug: labyrinth inside {} anchor {}", arcanum.underside.Labyrinths.insideLabyrinth(level, feet),
                        sp.getData(arcanum.core.Reg.UNDERSIDE_ANCHOR.get()));
            }
            int land = 0, moss = 0;
            java.util.Map<String, Integer> tops = new java.util.TreeMap<>();
            for (int dx = -64; dx <= 64; dx += 8) for (int dz = -64; dz <= 64; dz += 8) {
                int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, feet.getX() + dx, feet.getZ() + dz);
                if (h <= 1) continue;
                land++;
                var top = level.getBlockState(new net.minecraft.core.BlockPos(feet.getX() + dx, h - 1, feet.getZ() + dz));
                if (top.is(arcanum.core.Reg.UNDERSIDE_MOSS.get())) moss++;
                tops.merge(top.getBlock().getDescriptionId(), 1, Integer::sum);
            }
            ArcanumMod.LOG.info("Arcanum debug: underside dim {} feet {} below {} return cells {} land {}/289 moss {} tops {} return {}",
                    level.dimension().location(), feet, level.getBlockState(feet.below()).getBlock(), cells, land, moss, tops,
                    sp.getData(arcanum.core.Reg.UNDERSIDE_RETURN.get()));
            if (SCREEN.equals("labyrinth_death")) {
                // Смерть в Изнанке: вещи должны лечь в Сундук потерь у входа, а не выпасть на пол.
                sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                sp.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 7));
                sp.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TORCH, 32));
                var anchor = sp.getData(arcanum.core.Reg.UNDERSIDE_ANCHOR.get()).pos();
                sp.kill();
                server.execute(() -> {
                    int chests = 0, stacks = 0;
                    for (var p : net.minecraft.core.BlockPos.betweenClosed(anchor.offset(-6, -1, -6), anchor.offset(6, 1, 6))) {
                        if (level.getBlockEntity(p) instanceof arcanum.underside.LossChestBlockEntity c) {
                            chests++;
                            stacks += 54 - c.freeSlots();
                            ArcanumMod.LOG.info("Arcanum debug: loss chest at {} owner {} stacks {}", p, c.owner(), 54 - c.freeSlots());
                        }
                    }
                    int dropped = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(anchor).inflate(16)).size();
                    ArcanumMod.LOG.info("Arcanum debug: death chests {} stacks {} items on floor {}", chests, stacks, dropped);
                    var reborn = server.getPlayerList().respawn(sp, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                    ArcanumMod.LOG.info("Arcanum debug: respawned in {} keys {}", reborn.level().dimension().location(),
                            reborn.getInventory().countItem(arcanum.core.Reg.UNDERSIDE_KEY.get()));
                });
                return;
            }
            if (SCREEN.equals("underside_view")) {
                // Вид на острова: зритель в 30 блоках над площадкой, взгляд вдаль и чуть вниз.
                sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                sp.teleportTo(level, sp.getX() + 20, sp.getY() + 30, sp.getZ() + 20, 135f, 25f);
            } else {
                sp.teleportTo(level, sp.getX(), sp.getY(), sp.getZ(), 180f, 5f);
            }
        });
    }

    /**
     * Генерация «Порога» в настоящем мире: ближайшая структура (до 100 чанков) — в лог; игрок переносится над неё,
     * снимок — через 20 сек, когда чанки догенерируются.
     */
    private static void locateThreshold(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp == null) return;
            var level = sp.serverLevel();
            level.setDayTime(6000);
            var reg = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
            var holder = reg.getHolder(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
                    ArcanumMod.rl("threshold")));
            if (holder.isEmpty()) {
                ArcanumMod.LOG.info("Arcanum debug: threshold structure not registered");
                return;
            }
            var found = level.getChunkSource().getGenerator().findNearestMapStructure(level,
                    net.minecraft.core.HolderSet.direct(holder.get()), sp.blockPosition(), 100, false);
            if (found == null) {
                ArcanumMod.LOG.info("Arcanum debug: threshold nearest none within 100 chunks of {}", sp.blockPosition());
                return;
            }
            var at = found.getFirst();
            ArcanumMod.LOG.info("Arcanum debug: threshold nearest {} ({} blocks), biome {}", at,
                    (int) Math.sqrt(at.distSqr(sp.blockPosition().atY(at.getY()))),
                    level.getBiome(at.atY(100)).getRegisteredName());
            // Сначала камеру — к структуре (клиенту нужно время на чанки), потом ищем Ядро у поверхности вокруг начала.
            var startChunk = level.getChunk(at.getX() >> 4, at.getZ() >> 4);
            int surface = startChunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, at.getX() & 15, at.getZ() & 15);
            sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            sp.teleportTo(level, at.getX() + 11.5, surface + 14, at.getZ() - 6.5, 0f, 40f);
            net.minecraft.core.BlockPos core = null;
            for (var p : net.minecraft.core.BlockPos.betweenClosed(at.getX() - 24, surface - 16, at.getZ() - 24, at.getX() + 24, surface + 16, at.getZ() + 24)) {
                if (level.getBlockState(p).is(arcanum.core.Reg.THRESHOLD_CORE.get())) {
                    core = p.immutable();
                    break;
                }
            }
            ArcanumMod.LOG.info("Arcanum debug: threshold core {}", core == null ? "not found near start" : core);
            if (core != null) sp.teleportTo(level, core.getX() + 0.5, core.getY() + 14, core.getZ() - 15.5, 0f, 40f);
        });
    }
}
