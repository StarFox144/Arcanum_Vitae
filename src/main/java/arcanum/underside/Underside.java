package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import javax.annotation.Nullable;

/**
 * Изнанка (раздел 18): своё измерение из парящих островов. Портал открывает Ключ Изнанки в рамке Эфирного камня
 * на 60 секунд. Входящий попадает на площадку с рамкой у ближайшего острова; путь домой — тем же Ключом из этой рамки.
 * Особые правила (18.3): эфир восстанавливается ×3, Скверна от действий ×2, раз в 2 минуты +1 временного Помутнения.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Underside {
    private Underside() {}

    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, ArcanumMod.rl("underside"));
    public static final double REGEN_FACTOR = 3.0;
    public static final double CORRUPTION_FACTOR = 2.0;
    /** «+1 каждые 2 минуты» (18.3). */
    public static final int WARP_INTERVAL = 2400;
    /** Портал открыт 60 секунд (18.1). */
    public static final int PORTAL_TICKS = 1200;
    /** Площадка прибытия без острова рядом — на этой высоте. */
    public static final int FLOATING_Y = 96;
    public static final int SEARCH = 16;

    public static boolean is(Level level) {
        return level.dimension() == LEVEL;
    }

    public static double regenFactor(Level level) {
        return regenFactor(level.dimension());
    }

    public static double regenFactor(ResourceKey<Level> dimension) {
        return dimension == LEVEL ? REGEN_FACTOR : 1.0;
    }

    public static double corruptionFactor(Level level) {
        return corruptionFactor(level.dimension());
    }

    public static double corruptionFactor(ResourceKey<Level> dimension) {
        return dimension == LEVEL ? CORRUPTION_FACTOR : 1.0;
    }

    /** Ключ открывает порталы только в обычном мире и в самой Изнанке. */
    public static boolean portalAllowed(Level level) {
        return portalAllowed(level.dimension());
    }

    public static boolean portalAllowed(ResourceKey<Level> dimension) {
        return dimension == Level.OVERWORLD || dimension == LEVEL;
    }

    // ---------- Переходы ----------

    /** Куда ведёт портал: в Изнанку (запоминая, откуда вошли) или обратно — туда, откуда пришли. */
    @Nullable
    public static DimensionTransition destination(ServerLevel from, Entity entity, BlockPos portal) {
        if (is(from)) return leave(from.getServer(), entity, portal);
        ServerLevel under = from.getServer().getLevel(LEVEL);
        if (under == null) return null;
        if (from.getBlockEntity(portal) instanceof UndersidePortalBlockEntity be && be.start() != null && be.start() == MotherChamber.TARGET) {
            return MotherChamber.enter(under, from, entity, portal);
        }
        if (from.getBlockEntity(portal) instanceof UndersidePortalBlockEntity be && be.start() != null && be.start() == ChoirCathedral.TARGET) {
            return ChoirCathedral.enter(under, from, entity, portal);
        }
        if (from.getBlockEntity(portal) instanceof UndersidePortalBlockEntity be && be.start() != null && be.start() == WorldHeart.TARGET) {
            return WorldHeart.enter(under, from, entity, portal);
        }
        if (from.getBlockEntity(portal) instanceof UndersidePortalBlockEntity be && be.start() != null) {
            DimensionTransition labyrinth = enterLabyrinth(under, from, entity, portal, be.start());
            if (labyrinth != null) return labyrinth;
        }
        return enter(under, from, entity, portal);
    }

    /**
     * Вход в лабиринт, который помнит Ключ (18.2): точка у рамки во входной комнате. Чанк входа генерируется сразу;
     * если комнаты там нет (старый мир, сбой генерации) — null, и портал ведёт к островам.
     */
    @Nullable
    public static DimensionTransition enterLabyrinth(ServerLevel under, ServerLevel from, Entity entity, BlockPos portal, long start) {
        BlockPos at = Labyrinths.entrance(Labyrinths.seed(under), start);
        under.getChunk(at);
        if (!under.getBlockState(at.below()).is(Reg.STEADFAST_MASONRY.get())) return null;
        entity.setData(Reg.UNDERSIDE_RETURN.get(), GlobalPos.of(from.dimension(), portal.immutable()));
        entity.setData(Reg.UNDERSIDE_ANCHOR.get(), GlobalPos.of(under.dimension(), at));
        if (entity instanceof ServerPlayer player) arcanum.research.ResearchLogic.grant(player, LabyrinthHeartBlockEntity.RESEARCH);
        return new DimensionTransition(under, Vec3.atBottomCenterOf(at), Vec3.ZERO, 180f, 0f, POST);
    }

    private static final DimensionTransition.PostDimensionTransition POST =
            DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET);

    /** Вход: запомнить, откуда вошли, и поставить площадку прибытия в under (в тестах — любой уровень). */
    public static DimensionTransition enter(ServerLevel under, ServerLevel from, Entity entity, BlockPos portal) {
        entity.setData(Reg.UNDERSIDE_RETURN.get(), GlobalPos.of(from.dimension(), portal.immutable()));
        BlockPos arrival = arrival(under, portal.getX(), portal.getZ());
        entity.setData(Reg.UNDERSIDE_ANCHOR.get(), GlobalPos.of(under.dimension(), arrival));
        return new DimensionTransition(under, Vec3.atBottomCenterOf(arrival), Vec3.ZERO, entity.getYRot(), entity.getXRot(), POST);
    }

    /** Выход: туда, откуда вошли; без записи — на поверхность обычного мира над порталом. */
    public static DimensionTransition leave(MinecraftServer server, Entity entity, BlockPos portal) {
        ServerLevel home = server.overworld();
        Vec3 at = null;
        if (entity.hasData(Reg.UNDERSIDE_RETURN.get())) {
            GlobalPos back = entity.getData(Reg.UNDERSIDE_RETURN.get());
            ServerLevel level = server.getLevel(back.dimension());
            if (level != null) {
                home = level;
                at = Vec3.atBottomCenterOf(back.pos());
            }
        }
        if (at == null) {
            int y = home.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, portal.getX(), portal.getZ());
            at = Vec3.atBottomCenterOf(new BlockPos(portal.getX(), y, portal.getZ()));
        }
        return new DimensionTransition(home, at, Vec3.ZERO, entity.getYRot(), entity.getXRot(), POST);
    }

    /**
     * Точка прибытия: ближайший остров в 16 блоках (верх его земли), иначе — висящая площадка на высоте 96. На месте
     * всегда стоит площадка 5×5 из Эфирного камня с рамкой 4×5 на северном краю — домой тем же Ключом.
     */
    public static BlockPos arrival(ServerLevel under, int x, int z) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -SEARCH; dx <= SEARCH; dx += 4) {
            for (int dz = -SEARCH; dz <= SEARCH; dz += 4) {
                // Level.getHeight у незагруженного чанка отвечает «пусто», поэтому чанк грузится явно.
                int h = under.getChunk((x + dx) >> 4, (z + dz) >> 4)
                        .getHeight(Heightmap.Types.MOTION_BLOCKING, (x + dx) & 15, (z + dz) & 15) + 1;
                if (h <= under.getMinBuildHeight() + 1) continue;
                double d = dx * dx + dz * dz;
                if (d < bestDist) {
                    bestDist = d;
                    best = new BlockPos(x + dx, h - 1, z + dz);
                }
            }
        }
        BlockPos center = best != null ? best : new BlockPos(x, FLOATING_Y, z);
        buildPlatform(under, center);
        return center.offset(0, 1, 1);
    }

    /** Площадка 5×5 из Эфирного камня, воздух над ней и рамка (внутри 2×3) на северном краю. Готовую не трогает. */
    public static void buildPlatform(ServerLevel level, BlockPos c) {
        BlockState stone = Reg.ETHER_STONE.get().defaultBlockState();
        if (level.getBlockState(c).is(Reg.ETHER_STONE.get()) && level.getBlockState(c.offset(-2, 4, -2)).is(Reg.ETHER_STONE.get())) return;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            level.setBlockAndUpdate(c.offset(dx, 0, dz), stone);
            for (int dy = 1; dy <= 4; dy++) {
                BlockPos p = c.offset(dx, dy, dz);
                if (!level.getBlockState(p).is(Reg.UNDERSIDE_PORTAL.get())) level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
        }
        // Рамка вдоль X по ряду dz = −2: стойки dx = −2 и 1 (высота 1–3), перекладина dy = 4; низ — сама площадка.
        for (int dy = 1; dy <= 3; dy++) {
            level.setBlockAndUpdate(c.offset(-2, dy, -2), stone);
            level.setBlockAndUpdate(c.offset(1, dy, -2), stone);
        }
        for (int dx = -2; dx <= 1; dx++) level.setBlockAndUpdate(c.offset(dx, 4, -2), stone);
    }

    /** Запись журнала «Изнанка» — открывается при первом входе. */
    public static final net.minecraft.resources.ResourceLocation RESEARCH = ArcanumMod.rl("underside/underside");

    @SubscribeEvent
    static void onChangeDimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getTo() == LEVEL && event.getEntity() instanceof ServerPlayer player) {
            arcanum.research.ResearchLogic.grant(player, RESEARCH);
        }
    }

    // ---------- Фон Помутнения (18.3) ----------

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !is(player.level())) return;
        if (player.tickCount % WARP_INTERVAL != 0) return;
        background(player);
    }

    /** +1 временного Помутнения (18.3) — если игрок не неуязвим и при нём нет Безмолвного амулета. */
    public static boolean background(ServerPlayer player) {
        if (player.getAbilities().invulnerable || arcanum.warp.Warp.hasAmulet(player)) return false;
        return arcanum.warp.Warp.add(player, arcanum.warp.Warp.Layer.TEMPORARY, arcanum.warp.logic.WarpMath.UNDERSIDE_BACKGROUND) > 0;
    }
}
