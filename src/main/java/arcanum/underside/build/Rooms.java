package arcanum.underside.build;

import arcanum.core.Reg;
import arcanum.content.WideTable;
import arcanum.underside.build.Style.Row;
import arcanum.underside.logic.BuildMath;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Комнаты построек Изнанки (п. 4.162): дом хуторянина с ремеслом его края, этажи круглой башни, зал, кабинет и покои
 * замка, навесы во дворе и остатки быта в руинах. Стены и лестницы ставит {@link Builds}, здесь — только обстановка.
 */
final class Rooms {
    private Rooms() {}

    private static BlockState d(Block b) {
        return b.defaultBlockState();
    }

    // ---------- Дом ----------

    /**
     * Дом 5 блоков в ширину: слева от двери — стол со скамьёй у окна и постель в дальнем углу, справа — ремесло с
     * полками, в углу очаг под трубой (или плита с горшком), посередине ковёр; в длинном доме ещё кресло у огня.
     */
    static void house(Kit k, Palette p, RandomSource loot, int variant, int hz) {
        Style s = Style.of(p);
        boolean chimney = (variant & 2) == 0;
        int front = -hz + 1, back = hz - 1, seats = hz - 2;
        // стол у окна: горшок, свечи над столом, скамья лицом к нему, над столом полка с посудой
        for (int i = 1; i <= seats; i++) k.set(-2, 1, front + i, Furnish.table(p));
        k.set(-2, 2, front + 1, s.sprig.get());
        Furnish.candles(k, -2, 2, front + seats, 3, true);
        Furnish.bench(k, p, -1, 1, front + seats, Direction.WEST, seats);
        Furnish.shelf(k, -2, 3, 0, Direction.EAST, Items.BOWL, Items.BREAD, Items.FLOWER_POT);
        // постель, у изголовья — книги с фонарём
        Furnish.bed(k, p, -2, 1, back - 1, Direction.SOUTH);
        k.set(-1, 1, back, s.books.get());
        k.set(-1, 2, back, d(p.lantern.get()));
        k.chest(0, 1, back, Direction.NORTH, Builds.HOUSE_LOOT, loot);
        k.barrel(1, 1, back, null, loot);
        k.set(1, 2, back, s.pot.get());
        // очаг в углу под трубой — или плита
        if (chimney) {
            k.set(2, 1, back, Kit.fire(p.fire.get()));
            k.set(2, 2, back, Blocks.AIR);
            k.set(2, 3, back, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, true));
        } else {
            k.set(2, 1, back, Kit.facing(Blocks.SMOKER, Direction.NORTH));
            k.set(2, 2, back, s.sprig.get());
        }
        Furnish.rug(k, p, -1, 0, 1, back - 1, 1);
        // ремесло вдоль правой стены: первая клетка — под окном
        Row row = new Row(k, p, s, 2, 1, front + 1, Direction.SOUTH, Direction.WEST);
        Style.Craft craft = s.craft(variant);
        craft.place(row, 0, 1, 2, 3);
        craft.shelves(row, 1, 2);
        k.set(2, 1, front, Blocks.BARREL);
        if (hz == 5) k.set(2, 1, back - 2, Furnish.armchair(p, Direction.SOUTH));
        // свет и то, что сушится под потолком
        k.set(0, 4, 1, Kit.hanging(p.lantern.get()));
        if (hz == 5) k.set(0, 4, -3, Kit.hanging(p.lantern.get()));
        for (int[] c : new int[][]{{-2, back}, {-2, 1}, {2, front}, {2, front + 3}, {1, back}}) if (k.noise(c[0], 4, c[1]) < 0.75) k.set(c[0], 4, c[1], s.drape.get());
    }

    // ---------- Круглая башня ----------

    /**
     * Этаж круглой башни радиуса 4: середину занимает винтовая лестница, вокруг неё — обход в клетку, мебель только у
     * стен, по три клетки на сторону света (средняя — под бойницей).
     */
    record Floor(Kit k, Palette p, Style s, int cx, int cz, int floor, int ceiling) {
        Row side(Direction d) {
            Direction right = d.getClockWise();
            return new Row(k, p, s, cx + d.getStepX() * 3 - right.getStepX(), floor + 1, cz + d.getStepZ() * 3 - right.getStepZ(), right, d.getOpposite());
        }

        /** Бочки: в два яруса с краю, посередине одна. */
        void store(Direction d) {
            Row r = side(d);
            for (int i = 0; i < 3; i++) r.put(i, 0, Blocks.BARREL);
            r.put(0, 1, Blocks.BARREL);
            r.put(2, 1, d(p.lantern.get()));
        }

        void bench(Direction d) {
            Row r = side(d);
            // левое место сидящего — справа для того, кто смотрит на стену
            Furnish.bench(k, p, r.x() + r.along().getStepX() * 2, floor + 1, r.z() + r.along().getStepZ() * 2, d.getOpposite(), 3);
        }

        /** Постель вдоль стены и столик у изголовья. */
        void bed(Direction d) {
            Row r = side(d);
            Furnish.bed(k, p, r.x(), floor + 1, r.z(), r.along());
            r.put(2, 0, s.books.get());
            r.candles(2, 1, 2);
            r.shelf(0, Items.BOOK, Items.LANTERN, Items.LEATHER_BOOTS);
        }

        /** Кресло под окном, рядом столик с цветком и полка. */
        void nook(Direction d) {
            Row r = side(d);
            r.put(1, 0, Furnish.armchair(p, d.getOpposite()));
            r.table(0, d(s.pot.get()));
            r.table(2, d(s.sprig.get()));
        }

        /** Книжные шкафы по краям, между ними — пюпитр. */
        void books(Direction d) {
            Row r = side(d);
            for (int y = 0; y < 3; y++) for (int i : new int[]{0, 2}) r.put(i, y, s.books.get());
            for (int i : new int[]{0, 2}) r.put(i, 3, Kit.slab(p.plankSlab.get(), false));
            r.face(1, Blocks.LECTERN);
        }

        void craft(Direction d, Style.Craft c) {
            Row r = side(d);
            c.place(r, 1, 0, 2, -1); // четвёртого места в башне нет
            c.shelves(r, 0, 2);
        }

        void chest(Direction d, ResourceKey<LootTable> table, RandomSource loot) {
            Row r = side(d);
            k.chest(r.x() + r.along().getStepX(), floor + 1, r.z() + r.along().getStepZ(), d.getOpposite(), table, loot);
        }

        /** Ковёр кольцом вокруг лестницы. */
        void rug() {
            Furnish.rug(k, p, cx - 2, cz - 2, cx + 2, cz + 2, floor + 1, (x, z) -> Math.max(Math.abs(x - cx), Math.abs(z - cz)) == 2);
        }

        /** Два фонаря под потолком над стенами. */
        void lamps(Direction a) {
            for (Direction d : new Direction[]{a, a.getOpposite()}) k.set(cx + d.getStepX() * 3, ceiling - 1, cz + d.getStepZ() * 3, Kit.hanging(p.lantern.get()));
        }

        void candles(int x, int dy, int z, int count) {
            Furnish.candles(k, cx + x, floor + 1 + dy, cz + z, count, true);
        }
    }

    /** Сторожевая башня: внизу припасы, выше жильё, книги и мастерская; наверху — обсерватория или смотровая площадка. */
    static void tower(Kit k, Palette p, RandomSource loot, int variant, int[] floors, boolean cone) {
        Style s = Style.of(p);
        int n = floors.length;
        for (int i = 0; i < n; i++) {
            Floor f = new Floor(k, p, s, 0, 0, i == 0 ? 0 : floors[i - 1], floors[i]);
            f.lamps(i % 2 == 0 ? Direction.NORTH : Direction.EAST);
            if (i == 0) {
                f.store(Direction.EAST);
                f.chest(Direction.WEST, Builds.TOWER_LOOT, loot);
                f.side(Direction.WEST).put(0, 0, Blocks.GRINDSTONE);
                f.side(Direction.WEST).put(2, 0, Blocks.HAY_BLOCK);
                f.bench(Direction.SOUTH);
            } else if (i == 1) {
                f.rug();
                f.bed(Direction.WEST);
                f.nook(Direction.EAST);
                f.side(Direction.SOUTH).table(1, d(s.sprig.get()));
                f.side(Direction.SOUTH).shelf(0, Items.BREAD, Items.BOWL, Items.APPLE);
                f.side(Direction.NORTH).put(2, 0, Blocks.BARREL);
                f.side(Direction.NORTH).put(0, 0, Blocks.CRAFTING_TABLE);
            } else if (i == 2) {
                f.rug();
                f.books(Direction.WEST);
                f.books(Direction.EAST);
                f.craft(Direction.SOUTH, s.craft(variant));
                f.nook(Direction.NORTH);
                f.candles(2, 2, 2, 2);
                f.candles(-2, 3, -2, 1);
            } else {
                f.craft(Direction.EAST, s.craft(variant ^ 4));
                f.store(Direction.WEST);
                f.bench(Direction.SOUTH);
            }
        }
        int h = floors[n - 1];
        Floor top = new Floor(k, p, s, 0, 0, h, h + 4);
        top.side(Direction.NORTH).put(1, 0, Kit.facing(Reg.TELESCOPE.get(), Direction.NORTH));
        top.chest(Direction.WEST, Builds.TOWER_LOOT, loot);
        top.bench(Direction.SOUTH);
        if (cone) {
            top.rug();
            Row east = top.side(Direction.EAST);
            east.put(1, 0, Blocks.CARTOGRAPHY_TABLE);
            east.show(0, 0, d(Reg.DISPLAY_CASE.get()), s.relic(variant >> 1));
            east.put(2, 0, Reg.ARMILLARY_SPHERE.get());
        }
    }

    // ---------- Замок ----------

    /** Угловая башня замка: внизу кладовая и койки стражи, у хода по стене — своё дело, под шатром — сундучок сторожа. */
    static void cornerTower(Kit k, Palette p, int cx, int cz, int sx, int sz, int[] floors, int top) {
        Style s = Style.of(p);
        Direction a = sx > 0 ? Direction.EAST : Direction.WEST, b = sz > 0 ? Direction.SOUTH : Direction.NORTH;
        Floor low = new Floor(k, p, s, cx, cz, 0, floors[0]), mid = new Floor(k, p, s, cx, cz, floors[0], floors[1]), high = new Floor(k, p, s, cx, cz, floors[1], top);
        low.store(a);
        low.store(a.getOpposite());
        low.bed(b);
        low.lamps(b);
        mid.lamps(a);
        if (sz < 0) { // у ворот — караул
            mid.bed(b);
            mid.craft(a, sx < 0 ? Style.Craft.ARMORER : Style.Craft.FLETCHER);
        } else {
            mid.rug();
            mid.books(a);
            mid.craft(b, s.craft(sx < 0 ? 0 : 4));
        }
        for (Floor f : new Floor[]{low, mid}) { // бойницы узкие: без свечей в тёмном камне не видно углов
            f.candles(2, 2, 2, 2);
            f.candles(-2, 3, -2, 2);
        }
        high.bench(a);
        high.side(b).put(1, 0, Kit.facing(Reg.TELESCOPE.get(), b));
    }

    /** Донжон: тронный зал, кабинет с библиотекой, сокровищница и покои через стену. */
    static void keep(Kit k, Palette p, RandomSource loot) {
        Style s = Style.of(p);
        hall(k, p, s);
        library(k, p, s, loot);
        chambers(k, p, s, loot);
    }

    private static void hall(Kit k, Palette p, Style s) {
        Furnish.rug(k, p, -1, 2, 1, 3, 1);
        for (int z = 4; z <= 7; z++) k.set(0, 1, z, Furnish.table(p));
        Furnish.bench(k, p, -1, 1, 4, Direction.EAST, 4);
        Furnish.bench(k, p, 1, 1, 7, Direction.WEST, 4);
        Furnish.candles(k, 0, 2, 4, 3, true);
        k.set(0, 2, 5, s.pot.get());
        k.set(0, 2, 6, s.sprig.get());
        Furnish.candles(k, 0, 2, 7, 3, true);
        for (int x : new int[]{-3, 3}) // колонны зала
            for (int z : new int[]{3, 8}) {
                for (int y = 1; y <= 4; y++) k.set(x, y, z, d(p.frame.get()));
                k.set(x, 5, z, d(p.accent.get()));
            }
        // очаг в правой стене: огонь между щеками, полка-карниз, грудь трубы до потолка, у огня два кресла
        k.fill(6, 2, 6, 6, 3, 6, d(p.masonry.get()));
        for (int z : new int[]{5, 7}) k.fill(5, 1, z, 5, 2, z, d(p.masonry.get()));
        k.set(5, 1, 6, Kit.fire(p.fire.get()));
        k.set(5, 2, 6, Blocks.AIR);
        for (int z = 5; z <= 7; z++) k.set(5, 3, z, Kit.stairs(p.stoneStairs.get(), Direction.EAST, true));
        k.fill(5, 4, 6, 5, 5, 6, d(p.masonry.get()));
        for (int z : new int[]{5, 7}) Furnish.candles(k, 5, 4, z, 2, true);
        k.set(3, 1, 5, Furnish.armchair(p, Direction.EAST));
        k.set(3, 1, 7, Furnish.armchair(p, Direction.EAST));
        // помост: трон-кресло между светильниками, по краям сокровища края под стеклом, над троном знамёна
        for (int x = -2; x <= 2; x++) {
            k.set(x, 1, 8, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, false));
            for (int z = 9; z <= 10; z++) k.set(x, 1, z, d(p.floor.get()));
        }
        Furnish.rug(k, p, -2, 9, 2, 9, 2);
        k.set(0, 2, 10, Furnish.armchair(p, Direction.NORTH));
        for (int x : new int[]{-1, 1}) {
            k.set(x, 2, 10, d(p.accent.get()));
            Furnish.candles(k, x, 3, 10, 3, true);
        }
        Furnish.show(k, -2, 2, 10, d(Reg.DISPLAY_CASE.get()), s.relic(0));
        Furnish.show(k, 2, 2, 10, d(Reg.DISPLAY_CASE.get()), s.relic(1));
        for (int x : new int[]{-2, 0, 2}) k.banner(x, 5, 10, p.banner.get(), Direction.NORTH);
        for (int x : new int[]{-5, 5}) {
            k.set(x, 1, 10, s.books.get());
            k.set(x, 2, 10, s.pot.get());
        }
        Furnish.shelf(k, 5, 3, 4, Direction.WEST, Items.IRON_SWORD, Items.SHIELD, Items.IRON_AXE);
        for (int z : new int[]{4, 7}) Furnish.chandelier(k, 0, 6, z, true);
    }

    private static void library(Kit k, Palette p, Style s, RandomSource loot) {
        int y = 7;
        // шкафы по задней стене, в нише посередине — стол исследований
        for (int x = -4; x <= 4; x++) {
            boolean desk = x == 0 || x == 1;
            for (int dy = 0; dy <= 3; dy++) {
                if (desk && dy < 3) continue;
                k.set(x, y + dy, 10, dy == 3 ? Kit.slab(p.plankSlab.get(), false) : d(k.noise(x, y + dy, 10) < 0.25 ? Blocks.BOOKSHELF : s.books.get()));
            }
        }
        BlockState table = Reg.RESEARCH_TABLE.get().defaultBlockState().setValue(WideTable.FACING, Direction.NORTH);
        k.set(0, y, 10, table.setValue(WideTable.SIDE, false));
        k.set(1, y, 10, table.setValue(WideTable.SIDE, true));
        Furnish.shelf(k, 0, y + 2, 10, Direction.NORTH, Items.BOOK, Reg.QUILL.get(), Items.BOOK);
        Furnish.shelf(k, 1, y + 2, 10, Direction.NORTH, Reg.PARCHMENT.get(), Items.CLOCK, Items.MAP);
        k.set(0, y, 9, Furnish.armchair(p, Direction.SOUTH));
        for (int x : new int[]{-3, 3}) {
            k.set(x, y, 8, s.books.get());
            k.set(x, y + 1, 8, x < 0 ? d(Reg.ARMILLARY_SPHERE.get()) : d(s.pot.get()));
        }
        // стол чар на ковре, вокруг — парящие свечи
        Furnish.rug(k, p, -2, 3, 2, 7, y);
        k.set(0, y, 5, Blocks.ENCHANTING_TABLE);
        for (int x : new int[]{-2, 2}) {
            Furnish.candles(k, x, y + 2, 3, 2, true);
            Furnish.candles(k, x, y + 3, 7, 1, true);
        }
        // у окон фасада: сундук, пюпитр, скамья
        k.chest(-3, y, 2, Direction.SOUTH, Builds.CASTLE_LOOT, loot);
        k.set(3, y, 2, Kit.facing(Blocks.LECTERN, Direction.SOUTH));
        Furnish.bench(k, p, 0, y, 2, Direction.SOUTH, 2);
        Furnish.chandelier(k, 0, 12, 5, true);
    }

    /** Третий этаж: лестница снизу выходит в сокровищницу, за дверью — покои с лестницей на крышу. */
    private static void chambers(Kit k, Palette p, Style s, RandomSource loot) {
        int y = 13;
        for (int z = 2; z <= 10; z++)
            for (int dy = 0; dy < 5; dy++) k.set(0, y + dy, z, dy == 0 ? d(p.masonry.get()) : dy == 4 ? d(p.accent.get()) : z == 2 || z == 10 ? d(p.frame.get()) : d(p.upper.get()));
        k.door(0, y, 6, p.door.get(), Direction.WEST);
        // сокровищница
        k.chest(2, y, 10, Direction.NORTH, Builds.CASTLE_LOOT, loot);
        k.set(3, y, 10, s.hoard.get());
        Furnish.show(k, 3, y + 1, 10, d(Reg.DISPLAY_CASE.get()), s.relic(2));
        k.barrel(4, y, 10, null, loot);
        k.barrel(5, y, 10, null, loot);
        k.barrel(5, y + 1, 10, null, loot);
        k.set(1, y, 10, s.books.get());
        Furnish.candles(k, 1, y + 1, 10, 3, true);
        Furnish.show(k, 1, y, 2, d(Reg.DISPLAY_CASE.get()), s.relic(0));
        Furnish.shelf(k, 1, y + 2, 4, Direction.EAST, s.relic(1), Items.GOLD_NUGGET, s.relic(1));
        Furnish.shelf(k, 1, y + 2, 8, Direction.EAST, Items.GOLDEN_HELMET, Items.GOLD_NUGGET, Items.GOLDEN_SWORD);
        Furnish.rug(k, p, 1, 7, 3, 9, y);
        for (int x : new int[]{2, 4}) k.banner(x, y + 3, 10, p.banner.get(), Direction.NORTH);
        Furnish.chandelier(k, 3, 18, 7, true);
        // покои: широкая постель под знаменем, сундук, кресло у окна, полки-гардероб
        for (int x : new int[]{-3, -2}) Furnish.bed(k, p, x, y, 9, Direction.SOUTH);
        k.set(-1, y, 10, s.books.get());
        k.set(-1, y + 1, 10, s.pot.get());
        k.set(-4, y, 10, s.books.get());
        Furnish.candles(k, -4, y + 1, 10, 3, true);
        for (int x : new int[]{-3, -2}) k.banner(x, y + 3, 10, p.banner.get(), Direction.NORTH);
        k.chest(-1, y, 8, Direction.WEST, Builds.CASTLE_LOOT, loot);
        Furnish.rug(k, p, -3, 4, -1, 7, y);
        k.set(-3, y, 2, Furnish.armchair(p, Direction.SOUTH));
        k.set(-2, y, 2, Furnish.table(p));
        k.set(-2, y + 1, 2, s.sprig.get());
        Furnish.shelf(k, -1, y + 2, 4, Direction.WEST, Items.LEATHER_CHESTPLATE, Items.LEATHER_BOOTS, Items.LEATHER_HELMET);
        Furnish.shelf(k, -1, y + 2, 8, Direction.WEST, Items.BOOK, Items.CLOCK, Items.GLASS_BOTTLE);
        Furnish.chandelier(k, -2, 18, 6, true);
    }

    /** Комнатка в шпиле над донжоном (середина (0, tz), пол y0): звёздная сфера, карта и сундук. */
    static void spire(Kit k, Palette p, RandomSource loot, int y0, int tz) {
        k.chest(0, y0 + 1, tz + 2, Direction.NORTH, Builds.CASTLE_LOOT, loot);
        k.set(-2, y0 + 1, tz, Reg.ARMILLARY_SPHERE.get());
        k.set(2, y0 + 1, tz, Blocks.CARTOGRAPHY_TABLE);
        Furnish.rug(k, p, -1, tz - 1, 1, tz + 1, y0 + 1);
        Furnish.candles(k, 1, y0 + 3, tz + 1, 3, true);
        Furnish.candles(k, -1, y0 + 4, tz + 1, 1, true);
    }

    /** Двор: скамьи у фонтана и два навеса с ремёслами края вдоль боковых стен. */
    static void yard(Kit k, Palette p, int fountain) {
        Style s = Style.of(p);
        for (int sx : new int[]{-1, 1}) {
            for (int z = -1; z <= 1; z++) k.set(sx * 4, 0, fountain + z, d(p.floor.get()));
            Furnish.bench(k, p, sx * 4, 1, fountain + sx, sx < 0 ? Direction.EAST : Direction.WEST, 3);
            // навес: настил, столбы, кровля в два ската-ступени, фонари
            Direction in = sx < 0 ? Direction.EAST : Direction.WEST;
            for (int x = 10; x <= 12; x++)
                for (int z = 3; z <= 8; z++) {
                    k.set(sx * x, 0, z, d(p.floor.get()));
                    k.set(sx * x, 4, z, x == 12 ? d(p.roof.get()) : x == 11 ? Kit.stairs(p.roofStairs.get(), in.getOpposite(), false) : Kit.slab(p.roofSlab.get(), false));
                }
            for (int z : new int[]{3, 8}) for (int y = 1; y <= 3; y++) k.set(sx * 10, y, z, d(p.fence.get()));
            Row row = new Row(k, p, s, sx * 12, 1, 4, Direction.SOUTH, in);
            Style.Craft craft = s.craft(sx < 0 ? 0 : 4);
            craft.place(row, 0, 1, 2, 3);
            craft.shelves(row, 1, 2);
            k.set(sx * 12, 1, 3, Blocks.BARREL);
            k.set(sx * 12, 1, 8, Blocks.BARREL);
            k.set(sx * 12, 2, 8, Blocks.BARREL);
            k.set(sx * 11, 3, 5, Kit.hanging(p.lantern.get()));
        }
    }

    // ---------- Руины ----------

    /** Остатки быта вокруг полузасыпанного сундука: клочья ковра, шкаф в паутине, скамья, изредка — уцелевшая витрина. */
    static void ruins(Kit k, Palette p, RandomSource plan, int cx, int cz) {
        Style s = Style.of(p);
        Furnish.Cells scrap = (x, z) -> Math.abs(x - cx) <= 2 && Math.abs(z - cz) <= 2 && k.noise(x, 41, z) < 0.55
                && k.get(x, 1, z).isAir() && k.get(x, 0, z).is(p.floor.get());
        Furnish.rug(k, p, cx - 2, cz - 2, cx + 2, cz + 2, 1, scrap);
        int side = plan.nextBoolean() ? 1 : -1;
        int bx = cx + 3 * side, bz = cz - 1;
        boolean relic = plan.nextInt(5) < 2;
        int rare = plan.nextInt(4);
        if (free(k, bx, bz)) {
            k.set(bx, 1, bz, s.books.get());
            if (k.get(bx, 2, bz).isAir()) k.set(bx, 2, bz, Blocks.COBWEB);
        }
        if (free(k, bx, bz + 1)) {
            if (relic) Furnish.show(k, bx, 1, bz + 1, d(Reg.DISPLAY_CASE.get()), s.relic(rare == 0 ? 2 : rare & 1));
            else k.set(bx, 1, bz + 1, Blocks.COBWEB);
        }
        int sx = cx - 3 * side;
        if (free(k, sx, cz) && free(k, sx, cz + 1)) Furnish.bench(k, p, sx, 1, side > 0 ? cz : cz + 1, side > 0 ? Direction.EAST : Direction.WEST, 2);
    }

    private static boolean free(Kit k, int x, int z) {
        return k.get(x, 1, z).isAir() && !k.get(x, 0, z).isAir();
    }
}
