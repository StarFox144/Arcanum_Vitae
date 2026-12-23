package arcanum.underside.build;

import arcanum.core.Reg;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.function.Supplier;

/**
 * Материалы построек Изнанки по краю (п. 4.100): у каждого края свой камень, дерево, кровля, свет и сад.
 * Блоки — поставщики: блоки мода регистрируются позже, чем создаётся перечисление.
 */
public enum Palette {
    /** Моховые острова: кирпич и шлифованный камень Изнанки, каркас из вуальника, сланцевая кровля. */
    MOSS("underside",
            () -> Reg.UNDERSIDE_STONE_BRICKS.get(), () -> Reg.POLISHED_UNDERSIDE_STONE.get(), () -> Reg.CHISELED_UNDERSIDE_STONE.get(),
            () -> Reg.UNDERSIDE_STONE.get(), () -> Reg.VEILWOOD_LOG.get(), () -> Reg.POLISHED_UNDERSIDE_STONE.get(),
            () -> Reg.VEILWOOD_PLANKS.get(), () -> Reg.VEILWOOD_STAIRS.get(), () -> Reg.VEILWOOD_SLAB.get(),
            () -> Blocks.WARPED_FENCE, () -> Blocks.WARPED_DOOR,
            () -> Blocks.DEEPSLATE_TILE_STAIRS, () -> Blocks.DEEPSLATE_TILE_SLAB, () -> Blocks.DEEPSLATE_TILES,
            () -> Reg.UNDERSIDE_STONE_BRICK_STAIRS.get(), () -> Reg.UNDERSIDE_STONE_BRICK_SLAB.get(), () -> Reg.UNDERSIDE_STONE_BRICK_WALL.get(),
            () -> Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, () -> Blocks.LANTERN, () -> Blocks.CAMPFIRE, () -> Blocks.PURPLE_CARPET,
            () -> Blocks.PURPLE_WALL_BANNER, () -> Reg.UNDERSIDE_MOSS.get(), () -> Reg.GLOWCAP.get(), () -> Reg.GLIMMER_GRASS.get()),
    /** Вуальный лес: фахверк из вуальника на каменном цоколе, тёмно-бирюзовая кровля. */
    VEIL("underside_veil_forest",
            () -> Reg.UNDERSIDE_STONE_BRICKS.get(), () -> Reg.VEILWOOD_PLANKS.get(), () -> Reg.CHISELED_UNDERSIDE_STONE.get(),
            () -> Reg.UNDERSIDE_STONE.get(), () -> Reg.VEILWOOD_LOG.get(), () -> Reg.VEILWOOD_PLANKS.get(),
            () -> Reg.VEILWOOD_PLANKS.get(), () -> Reg.VEILWOOD_STAIRS.get(), () -> Reg.VEILWOOD_SLAB.get(),
            () -> Blocks.WARPED_FENCE, () -> Blocks.WARPED_DOOR,
            () -> Blocks.DARK_PRISMARINE_STAIRS, () -> Blocks.DARK_PRISMARINE_SLAB, () -> Blocks.DARK_PRISMARINE,
            () -> Reg.UNDERSIDE_STONE_BRICK_STAIRS.get(), () -> Reg.UNDERSIDE_STONE_BRICK_SLAB.get(), () -> Reg.UNDERSIDE_STONE_BRICK_WALL.get(),
            () -> Blocks.CYAN_STAINED_GLASS_PANE, () -> Blocks.LANTERN, () -> Blocks.CAMPFIRE, () -> Blocks.CYAN_CARPET,
            () -> Blocks.CYAN_WALL_BANNER, () -> Reg.UNDERSIDE_MOSS.get(), () -> Reg.GLOWCAP.get(), () -> Reg.GLIMMER_GRASS.get()),
    /** Кристальные шпили: белый кальцит и кварц, аметистовые вставки, пурпурная кровля. */
    CRYSTAL("underside_crystal_spires",
            () -> Blocks.CALCITE, () -> Blocks.QUARTZ_BRICKS, () -> Blocks.AMETHYST_BLOCK,
            () -> Blocks.CALCITE, () -> Blocks.QUARTZ_PILLAR, () -> Blocks.CALCITE,
            () -> Blocks.BIRCH_PLANKS, () -> Blocks.BIRCH_STAIRS, () -> Blocks.BIRCH_SLAB,
            () -> Blocks.BIRCH_FENCE, () -> Blocks.BIRCH_DOOR,
            () -> Blocks.PURPUR_STAIRS, () -> Blocks.PURPUR_SLAB, () -> Blocks.PURPUR_BLOCK,
            () -> Blocks.SMOOTH_QUARTZ_STAIRS, () -> Blocks.SMOOTH_QUARTZ_SLAB, () -> Blocks.DIORITE_WALL,
            () -> Blocks.MAGENTA_STAINED_GLASS_PANE, () -> Blocks.LANTERN, () -> Blocks.CAMPFIRE, () -> Blocks.MAGENTA_CARPET,
            () -> Blocks.MAGENTA_WALL_BANNER, () -> Blocks.CALCITE, () -> Blocks.SMALL_AMETHYST_BUD, () -> Blocks.MEDIUM_AMETHYST_BUD),
    /** Пепельная пустошь: чернокаменная крепость, базальтовые столбы, кровля из адского кирпича, огни душ. */
    ASH("underside_ash_waste",
            () -> Blocks.POLISHED_BLACKSTONE_BRICKS, () -> Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, () -> Blocks.GILDED_BLACKSTONE,
            () -> Blocks.BLACKSTONE, () -> Blocks.POLISHED_BASALT, () -> Blocks.POLISHED_BLACKSTONE_BRICKS,
            () -> Blocks.CRIMSON_PLANKS, () -> Blocks.CRIMSON_STAIRS, () -> Blocks.CRIMSON_SLAB,
            () -> Blocks.CRIMSON_FENCE, () -> Blocks.CRIMSON_DOOR,
            () -> Blocks.NETHER_BRICK_STAIRS, () -> Blocks.NETHER_BRICK_SLAB, () -> Blocks.NETHER_BRICKS,
            () -> Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, () -> Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, () -> Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
            () -> Blocks.ORANGE_STAINED_GLASS_PANE, () -> Blocks.SOUL_LANTERN, () -> Blocks.SOUL_CAMPFIRE, () -> Blocks.RED_CARPET,
            () -> Blocks.RED_WALL_BANNER, () -> Blocks.SOUL_SOIL, () -> Reg.ASH_THISTLE.get(), () -> Reg.ASH_THISTLE.get()),
    /** Студенистая топь: глиняный кирпич, мангровый каркас и красная мангровая кровля. */
    MIRE("underside_jelly_mire",
            () -> Blocks.MUD_BRICKS, () -> Blocks.PACKED_MUD, () -> Blocks.MOSSY_STONE_BRICKS,
            () -> Blocks.PACKED_MUD, () -> Blocks.MANGROVE_LOG, () -> Blocks.MUD_BRICKS,
            () -> Blocks.MANGROVE_PLANKS, () -> Blocks.MANGROVE_STAIRS, () -> Blocks.MANGROVE_SLAB,
            () -> Blocks.MANGROVE_FENCE, () -> Blocks.MANGROVE_DOOR,
            () -> Blocks.MANGROVE_STAIRS, () -> Blocks.MANGROVE_SLAB, () -> Blocks.MANGROVE_PLANKS,
            () -> Blocks.MUD_BRICK_STAIRS, () -> Blocks.MUD_BRICK_SLAB, () -> Blocks.MUD_BRICK_WALL,
            () -> Blocks.LIME_STAINED_GLASS_PANE, () -> Blocks.LANTERN, () -> Blocks.CAMPFIRE, () -> Blocks.GREEN_CARPET,
            () -> Blocks.GREEN_WALL_BANNER, () -> Blocks.MUD, () -> Reg.JELLY_BULB.get(), () -> Reg.JELLY_BULB.get()),
    /** Башня мага (п. 4.123), луга и леса: каменный кирпич со мхом, тёмный дуб; кровля у всех башен — чародейская черепица. */
    TOWER_GREEN("tower_green",
            () -> Blocks.STONE_BRICKS, () -> Blocks.MOSSY_STONE_BRICKS, () -> Blocks.CALCITE,
            () -> Blocks.COBBLESTONE, () -> Blocks.DARK_OAK_LOG, () -> Blocks.ANDESITE,
            () -> Blocks.SPRUCE_PLANKS, () -> Blocks.SPRUCE_STAIRS, () -> Blocks.SPRUCE_SLAB,
            () -> Blocks.DARK_OAK_FENCE, () -> Blocks.DARK_OAK_DOOR,
            () -> Reg.ARCANE_SHINGLE_STAIRS.get(), () -> Reg.ARCANE_SHINGLE_SLAB.get(), () -> Reg.ARCANE_SHINGLES.get(),
            () -> Blocks.STONE_BRICK_STAIRS, () -> Blocks.STONE_BRICK_SLAB, () -> Blocks.STONE_BRICK_WALL,
            () -> Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, () -> Reg.MAGE_LAMP.get(), () -> Blocks.CAMPFIRE, () -> Blocks.BLUE_CARPET,
            () -> Blocks.BLUE_WALL_BANNER, () -> Blocks.GRASS_BLOCK, () -> Blocks.ALLIUM, () -> Blocks.CORNFLOWER),
    /** Башня мага в снегах: сланцевый кирпич и ель. */
    TOWER_SNOW("tower_snow",
            () -> Blocks.DEEPSLATE_BRICKS, () -> Blocks.CRACKED_DEEPSLATE_BRICKS, () -> Blocks.CALCITE,
            () -> Blocks.COBBLED_DEEPSLATE, () -> Blocks.SPRUCE_LOG, () -> Blocks.TUFF_BRICKS,
            () -> Blocks.SPRUCE_PLANKS, () -> Blocks.SPRUCE_STAIRS, () -> Blocks.SPRUCE_SLAB,
            () -> Blocks.SPRUCE_FENCE, () -> Blocks.SPRUCE_DOOR,
            () -> Reg.ARCANE_SHINGLE_STAIRS.get(), () -> Reg.ARCANE_SHINGLE_SLAB.get(), () -> Reg.ARCANE_SHINGLES.get(),
            () -> Blocks.DEEPSLATE_BRICK_STAIRS, () -> Blocks.DEEPSLATE_BRICK_SLAB, () -> Blocks.DEEPSLATE_BRICK_WALL,
            () -> Blocks.CYAN_STAINED_GLASS_PANE, () -> Reg.MAGE_LAMP.get(), () -> Blocks.CAMPFIRE, () -> Blocks.LIGHT_BLUE_CARPET,
            () -> Blocks.LIGHT_BLUE_WALL_BANNER, () -> Blocks.PODZOL, () -> Blocks.FERN, () -> Blocks.SWEET_BERRY_BUSH),
    /** Башня мага в пустыне: песчаник и акация. */
    TOWER_SAND("tower_sand",
            () -> Blocks.CUT_SANDSTONE, () -> Blocks.SMOOTH_SANDSTONE, () -> Blocks.SMOOTH_RED_SANDSTONE,
            () -> Blocks.SANDSTONE, () -> Blocks.STRIPPED_ACACIA_LOG, () -> Blocks.SMOOTH_SANDSTONE,
            () -> Blocks.ACACIA_PLANKS, () -> Blocks.ACACIA_STAIRS, () -> Blocks.ACACIA_SLAB,
            () -> Blocks.ACACIA_FENCE, () -> Blocks.ACACIA_DOOR,
            () -> Reg.ARCANE_SHINGLE_STAIRS.get(), () -> Reg.ARCANE_SHINGLE_SLAB.get(), () -> Reg.ARCANE_SHINGLES.get(),
            () -> Blocks.SMOOTH_SANDSTONE_STAIRS, () -> Blocks.SMOOTH_SANDSTONE_SLAB, () -> Blocks.SANDSTONE_WALL,
            () -> Blocks.BLUE_STAINED_GLASS_PANE, () -> Reg.MAGE_LAMP.get(), () -> Blocks.CAMPFIRE, () -> Blocks.PURPLE_CARPET,
            () -> Blocks.PURPLE_WALL_BANNER, () -> Blocks.SAND, () -> Blocks.DEAD_BUSH, () -> Blocks.DEAD_BUSH);

    /** Палитры краёв Изнанки (хутора, башни, замки) — без палитр Башни мага. */
    public static final List<Palette> UNDERSIDE = List.of(MOSS, VEIL, CRYSTAL, ASH, MIRE);

    /** Путь биома без пространства имён (arcanum:...). */
    public final String biome;
    /** Каменный цоколь и стены крепостей; стены верхних этажей домов; вставки. */
    public final Supplier<Block> masonry, upper, accent;
    /** Фундамент-«подбрюшье» под постройкой; каркас (столбы, углы); пол. */
    public final Supplier<Block> base, frame, floor;
    public final Supplier<Block> planks, plankStairs, plankSlab, fence, door;
    public final Supplier<Block> roofStairs, roofSlab, roof;
    public final Supplier<Block> stoneStairs, stoneSlab, stoneWall;
    public final Supplier<Block> window, lantern, fire, carpet, banner;
    /** Почва сада и растения, которые на ней держатся. */
    public final Supplier<Block> soil, plant, plant2;

    Palette(String biome, Supplier<Block> masonry, Supplier<Block> upper, Supplier<Block> accent,
            Supplier<Block> base, Supplier<Block> frame, Supplier<Block> floor,
            Supplier<Block> planks, Supplier<Block> plankStairs, Supplier<Block> plankSlab, Supplier<Block> fence, Supplier<Block> door,
            Supplier<Block> roofStairs, Supplier<Block> roofSlab, Supplier<Block> roof,
            Supplier<Block> stoneStairs, Supplier<Block> stoneSlab, Supplier<Block> stoneWall,
            Supplier<Block> window, Supplier<Block> lantern, Supplier<Block> fire, Supplier<Block> carpet, Supplier<Block> banner,
            Supplier<Block> soil, Supplier<Block> plant, Supplier<Block> plant2) {
        this.biome = biome;
        this.masonry = masonry;
        this.upper = upper;
        this.accent = accent;
        this.base = base;
        this.frame = frame;
        this.floor = floor;
        this.planks = planks;
        this.plankStairs = plankStairs;
        this.plankSlab = plankSlab;
        this.fence = fence;
        this.door = door;
        this.roofStairs = roofStairs;
        this.roofSlab = roofSlab;
        this.roof = roof;
        this.stoneStairs = stoneStairs;
        this.stoneSlab = stoneSlab;
        this.stoneWall = stoneWall;
        this.window = window;
        this.lantern = lantern;
        this.fire = fire;
        this.carpet = carpet;
        this.banner = banner;
        this.soil = soil;
        this.plant = plant;
        this.plant2 = plant2;
    }

    /** Материалы края по пути биома; чужой биом — Моховые острова. */
    public static Palette forBiome(String path) {
        for (Palette p : values()) if (p.biome.equals(path)) return p;
        return MOSS;
    }

    public static Palette byId(int id) {
        return values()[Math.floorMod(id, values().length)];
    }
}
