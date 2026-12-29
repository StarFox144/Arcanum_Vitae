package arcanum.underside.build;

import arcanum.angling.AquariumBlock;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Supplier;

/**
 * Быт края Изнанки (п. 4.162): два ремесла, из чего книжные шкафы, что растёт в горшках, что свисает с потолка,
 * из чего сокровище в замке и что берегут под стеклом.
 */
public enum Style {
    /** Моховые острова: травники и писари; светоносы в горшках, корни под потолком, люминит. */
    MOSS(Craft.HERBALIST, Craft.SCRIBE, () -> Reg.VEILWOOD_BOOKSHELF.get(), () -> Reg.POTTED_GLOWCAP.get(), () -> Blocks.POTTED_FERN,
            () -> Blocks.HANGING_ROOTS.defaultBlockState(), () -> Reg.LUMINITE_BLOCK.get(),
            () -> List.of(Reg.LUMINITE.get(), Reg.GLOWCAP.get(), Reg.STAR_FRAGMENT.get())),
    /** Вуальный лес: ткачи и лучники; саженцы вуальника, бахрома вуали, шёлк. */
    VEIL(Craft.WEAVER, Craft.FLETCHER, () -> Reg.VEILWOOD_BOOKSHELF.get(), () -> Reg.POTTED_VEILWOOD_SAPLING.get(), () -> Blocks.POTTED_WARPED_ROOTS,
            () -> Reg.VEIL_ROOTS.get().defaultBlockState(), () -> Blocks.GOLD_BLOCK,
            () -> List.of(Reg.VEIL_SILK.get(), Items.SPECTRAL_ARROW, Reg.STAR_FRAGMENT.get())),
    /** Кристальные шпили: гранильщики и звездочёты; серебрянник, аметист с потолка, призматит. */
    CRYSTAL(Craft.CUTTER, Craft.ASTRONOMER, () -> Reg.SILVERWOOD_BOOKSHELF.get(), () -> Reg.POTTED_SILVERWOOD_SAPLING.get(), () -> Blocks.POTTED_ALLIUM,
            () -> Kit.facing(Blocks.AMETHYST_CLUSTER, Direction.DOWN), () -> Reg.PRISMATITE_BLOCK.get(),
            () -> List.of(Reg.PRISMATITE.get(), Items.AMETHYST_SHARD, Reg.STAR_FRAGMENT.get())),
    /** Пепельная пустошь: кузнецы и оружейники; багровые грибы, цепи, пепельное железо. */
    ASH(Craft.SMITH, Craft.ARMORER, () -> Blocks.BOOKSHELF, () -> Blocks.POTTED_CRIMSON_FUNGUS, () -> Blocks.POTTED_CRIMSON_ROOTS,
            () -> Blocks.CHAIN.defaultBlockState(), () -> Reg.ASH_IRON_BLOCK.get(),
            () -> List.of(Reg.ASH_IRON_INGOT.get(), Items.BLAZE_POWDER, Reg.STAR_FRAGMENT.get())),
    /** Студенистая топь: варщики студня и рыбаки; мангровые ростки, корни, аквариумы. */
    MIRE(Craft.BREWER, Craft.FISHER, () -> Blocks.BOOKSHELF, () -> Blocks.POTTED_MANGROVE_PROPAGULE, () -> Blocks.POTTED_BROWN_MUSHROOM,
            () -> Blocks.HANGING_ROOTS.defaultBlockState(), () -> Blocks.EMERALD_BLOCK,
            () -> List.of(Reg.MIRE_KNOT.get(), Items.SLIME_BALL, Reg.STAR_FRAGMENT.get()));

    private final Craft first, second;
    /** Книжный шкаф, большой и малый горшок. */
    public final Supplier<Block> books, pot, sprig;
    /** Что свисает с потолка. */
    public final Supplier<BlockState> drape;
    /** Блок сокровища в замке и вещи под стеклом: главная, памятная, редкая. */
    public final Supplier<Block> hoard;
    public final Supplier<List<ItemLike>> relics;

    Style(Craft first, Craft second, Supplier<Block> books, Supplier<Block> pot, Supplier<Block> sprig, Supplier<BlockState> drape,
          Supplier<Block> hoard, Supplier<List<ItemLike>> relics) {
        this.first = first;
        this.second = second;
        this.books = books;
        this.pot = pot;
        this.sprig = sprig;
        this.drape = drape;
        this.hoard = hoard;
        this.relics = relics;
    }

    public static Style of(Palette p) {
        return switch (p) {
            case VEIL -> VEIL;
            case CRYSTAL -> CRYSTAL;
            case ASH -> ASH;
            case MIRE -> MIRE;
            default -> MOSS;
        };
    }

    /** Ремесло дома по его варианту. */
    public Craft craft(int variant) {
        return (variant & 4) == 0 ? first : second;
    }

    public ItemLike relic(int i) {
        List<ItemLike> all = relics.get();
        return all.get(Math.floorMod(i, all.size()));
    }

    /** Место у стены: клетки i подряд вдоль along, лицом в комнату (look); y — уровень пола комнаты + 1. */
    public record Row(Kit k, Palette p, Style s, int x, int y, int z, Direction along, Direction look) {
        /** Клетка −1 — «места нет»: у башни на стену три клетки, а не четыре. */
        void put(int i, int dy, BlockState state) {
            if (i < 0) return;
            k.set(x + along.getStepX() * i, y + dy, z + along.getStepZ() * i, state);
        }

        void put(int i, int dy, Block block) {
            put(i, dy, block.defaultBlockState());
        }

        /** Блок лицом в комнату. */
        void face(int i, Block block) {
            put(i, 0, Kit.facing(block, look));
        }

        /** Столик, на нём — вещь. */
        void table(int i, BlockState top) {
            put(i, 0, Furnish.table(p));
            put(i, 1, top);
        }

        void candles(int i, int dy, int count) {
            if (i < 0) return;
            Furnish.candles(k, x + along.getStepX() * i, y + dy, z + along.getStepZ() * i, count, true);
        }

        void show(int i, int dy, BlockState state, ItemLike... items) {
            Furnish.show(k, x + along.getStepX() * i, y + dy, z + along.getStepZ() * i, state, items);
        }

        void shelf(int i, ItemLike... items) {
            Furnish.shelf(k, x + along.getStepX() * i, y + 2, z + along.getStepZ() * i, look, items);
        }
    }

    /** Ремесло: что стоит под окном, что рядом (три места) и что лежит на двух полках. */
    public enum Craft {
        HERBALIST(() -> List.of(Reg.GLOWCAP.get(), Items.GLOW_BERRIES, Items.FERN, Items.GLASS_BOTTLE, Items.SUGAR, Items.BOWL)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.table(window, r.s.pot.get().defaultBlockState());
                r.table(a, Blocks.BREWING_STAND.defaultBlockState());
                r.put(b, 0, Blocks.COMPOSTER);
                r.put(c, 0, water());
            }
        },
        SCRIBE(() -> List.of(Items.BOOK, Reg.QUILL.get(), Reg.PARCHMENT.get(), Items.INK_SAC, Items.FEATHER, Items.MAP)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.face(window, Blocks.LECTERN);
                r.put(a, 0, Blocks.CARTOGRAPHY_TABLE);
                r.put(b, 0, r.s.books.get());
                r.table(c, r.s.sprig.get().defaultBlockState());
            }
        },
        WEAVER(() -> List.of(Items.STRING, Reg.VEIL_SILK.get(), Items.SHEARS, Items.CYAN_DYE, Items.WHITE_DYE, Items.PURPLE_DYE)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.face(window, Blocks.LOOM);
                r.put(a, 0, Furnish.dyed(Furnish.color(r.p), "wool"));
                r.face(b, Blocks.LOOM);
                r.put(c, 0, Blocks.WHITE_WOOL);
                r.put(c, 1, Furnish.dyed(Furnish.color(r.p), "carpet"));
            }
        },
        FLETCHER(() -> List.of(Items.ARROW, Items.FEATHER, Items.FLINT, Items.BOW, Items.STICK, Items.ARROW)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.put(window, 0, Blocks.FLETCHING_TABLE);
                BlockState log = r.p.frame.get().defaultBlockState();
                if (log.hasProperty(RotatedPillarBlock.AXIS)) log = log.setValue(RotatedPillarBlock.AXIS, r.look.getAxis());
                r.put(a, 0, log);
                r.put(a, 1, log);
                r.put(b, 0, Blocks.CRAFTING_TABLE);
                r.put(c, 0, Blocks.BARREL);
            }
        },
        CUTTER(() -> List.of(Items.AMETHYST_SHARD, Items.QUARTZ, Items.AMETHYST_SHARD, Items.FLINT, Items.GLASS_BOTTLE, Items.QUARTZ)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.face(window, Blocks.STONECUTTER);
                r.show(a, 0, Reg.DISPLAY_CASE.get().defaultBlockState(), r.s.relic(0));
                r.put(b, 0, Blocks.AMETHYST_BLOCK);
                r.put(b, 1, Blocks.AMETHYST_CLUSTER);
                r.face(c, Blocks.GRINDSTONE);
            }
        },
        ASTRONOMER(() -> List.of(Items.SPYGLASS, Items.CLOCK, Items.COMPASS, Items.BOOK, Reg.PARCHMENT.get(), Reg.QUILL.get())) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.put(window, 0, Kit.facing(Reg.TELESCOPE.get(), r.look.getOpposite()));
                r.put(a, 0, Reg.ARMILLARY_SPHERE.get());
                r.put(b, 0, Blocks.CARTOGRAPHY_TABLE);
                r.put(c, 0, Furnish.table(r.p));
                r.candles(c, 1, 3);
            }
        },
        SMITH(() -> List.of(Items.IRON_INGOT, Items.COAL, Items.IRON_NUGGET, Items.IRON_PICKAXE, Items.FLINT_AND_STEEL, Items.IRON_SHOVEL)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.put(window, 0, Kit.facing(Blocks.ANVIL, r.along));
                r.face(a, Blocks.BLAST_FURNACE);
                r.put(b, 0, Blocks.LAVA_CAULDRON);
                r.face(c, Blocks.GRINDSTONE);
            }
        },
        ARMORER(() -> List.of(Items.IRON_SWORD, Items.IRON_HELMET, Items.IRON_AXE, Items.LEATHER, Items.IRON_BOOTS, Items.CHAINMAIL_HELMET)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.put(window, 0, Blocks.SMITHING_TABLE);
                r.show(a, 0, Reg.DISPLAY_CASE.get().defaultBlockState(), Items.IRON_CHESTPLATE);
                r.face(b, Blocks.GRINDSTONE);
                r.put(c, 0, Blocks.BARREL);
            }
        },
        BREWER(() -> List.of(Items.SLIME_BALL, Items.GLASS_BOTTLE, Items.SLIME_BALL, Items.BOWL, Items.HONEY_BOTTLE, Items.BROWN_MUSHROOM)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                r.put(window, 0, Reg.CRUCIBLE.get());
                r.table(a, Blocks.BREWING_STAND.defaultBlockState());
                r.put(b, 0, Blocks.SLIME_BLOCK);
                r.put(c, 0, water());
            }
        },
        FISHER(() -> List.of(Items.FISHING_ROD, Items.STRING, Items.KELP, Items.NAUTILUS_SHELL, Items.BUCKET, Items.LILY_PAD)) {
            @Override
            void place(Row r, int window, int a, int b, int c) {
                Direction next = a > window ? r.along : r.along.getOpposite(); // соседний аквариум: вода общая
                BlockState tank = Reg.AQUARIUM.get().defaultBlockState();
                r.show(window, 0, tank.setValue(AquariumBlock.JOINED.get(next), true), fish(Fish.JELLY_GOBY), fish(Fish.JELLY_GOBY));
                r.show(a, 0, tank.setValue(AquariumBlock.JOINED.get(next.getOpposite()), true), fish(Fish.VEILTAIL));
                r.put(b, 0, Blocks.BARREL);
                r.put(c, 0, Blocks.DRIED_KELP_BLOCK);
            }
        };

        private final Supplier<List<ItemLike>> wares;

        Craft(Supplier<List<ItemLike>> wares) {
            this.wares = wares;
        }

        abstract void place(Row r, int window, int a, int b, int c);

        /** Полки ремесла над клетками i и j. */
        void shelves(Row r, int i, int j) {
            List<ItemLike> w = wares.get();
            r.shelf(i, w.get(0), w.get(1), w.get(2));
            r.shelf(j, w.get(3), w.get(4), w.get(5));
        }

        static BlockState water() {
            return Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3);
        }

        static ItemLike fish(Fish f) {
            return Reg.FISH.get(f).get();
        }
    }
}
