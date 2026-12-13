package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.boss.WorldWeaver;
import arcanum.boss.logic.WeaverMath;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Сердце Изнанки (2.3, 19.4) — арена финала: парящий диск из Незыблемой кладки радиуса 16 над центром Изнанки,
 * в центре — алтарь для Великого ритуала (Матрица, 8 пьедесталов, свечи и кристаллы Порядка), на юге — рамка домой.
 * Строится кодом при первом входе: ни поиска, ни генерации — Сердце одно на мир. Попасть сюда — Ключом с Shift
 * (когда изучена запись «Сердце Изнанки»).
 */
public final class WorldHeart {
    private WorldHeart() {}

    /** Пол арены: блоки на этой высоте, игроки стоят на y + 1. */
    public static final int FLOOR_Y = 180;
    public static final BlockPos CENTER = new BlockPos(0, FLOOR_Y, 0);
    /** Цель портала «к Сердцу» (вместо чанка лабиринта). */
    public static final long TARGET = Long.MIN_VALUE;
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/world_heart");

    /** Внутри ли арены Сердца: только в Изнанке, в 20 блоках по плоскости от центра и в 15 по высоте. */
    public static boolean inside(Level level, BlockPos pos) {
        return Underside.is(level) && near(CENTER, pos);
    }

    public static boolean near(BlockPos center, BlockPos pos) {
        double dx = pos.getX() + 0.5 - (center.getX() + 0.5), dz = pos.getZ() + 0.5 - (center.getZ() + 0.5);
        return dx * dx + dz * dz <= 20 * 20 && Math.abs(pos.getY() - center.getY()) <= 15;
    }

    /** Готова ли арена с центром пола center: метка — руна в центре и кладка на краю (их не сломать). */
    public static boolean built(ServerLevel level, BlockPos center) {
        return level.getBlockState(center).is(Reg.STEADFAST_RUNE.get())
                && level.getBlockState(center.offset(WeaverMath.FLOOR_RADIUS, 0, 0)).is(Reg.STEADFAST_MASONRY.get());
    }

    /** Где стоит пришедший: перед рамкой домой, лицом на север. */
    public static BlockPos arrival(BlockPos center) {
        return center.offset(WeaverMath.ARRIVAL[0], 1, WeaverMath.ARRIVAL[1]);
    }

    /** Центральный пьедестал алтаря (на полу), Матрица — на 2 выше. */
    public static BlockPos altarCenter(BlockPos center) {
        return center.above();
    }

    /** Построить арену с центром пола center (если её там ещё нет); у старой арены — достроить убранство п. 4.87. */
    public static void ensure(ServerLevel level, BlockPos center) {
        for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) level.getChunk((center.getX() >> 4) + cx, (center.getZ() >> 4) + cz);
        if (!built(level, center)) build(level, center);
        else if (!decorated(level, center)) decorate(level, center);
    }

    /** Замковый камень Великого станка — золото на вершине кольца. */
    public static BlockPos loomKey(BlockPos center) {
        return center.offset(0, WeaverMath.LOOM_Y + WeaverMath.LOOM_R, WeaverMath.LOOM_Z);
    }

    /** Убрана ли арена: замковый камень станка (п. 4.87) и верх первой катушки (п. 4.98). */
    public static boolean decorated(ServerLevel level, BlockPos center) {
        return level.getBlockState(loomKey(center)).is(Blocks.GOLD_BLOCK) && level.getBlockState(spool(center, 0).above(SPOOL_H + 2)).is(Blocks.DARK_OAK_PLANKS);
    }

    /** п. 4.98: высота тела катушки (между щёчками). */
    static final int SPOOL_H = 3;

    /** п. 4.98: основание k-й катушки (0–3) — по диагоналям между колоннами, в 12,5 от середины. */
    public static BlockPos spool(BlockPos center, int k) {
        double a = Math.PI / 4 + k * Math.PI / 2;
        return center.offset((int) Math.round(Math.cos(a) * 12.5), 0, (int) Math.round(Math.sin(a) * 12.5));
    }

    /**
     * п. 4.87: Великий станок на севере — вертикальное кольцо из кладки (золото на вершине и в двух нижних третях —
     * треугольником, как три глаза Ткача), внутри — вертикальные цепи-нити основы (только параллельно), внизу —
     * полоса сотканного полотна (саржа: жёлтые нити по диагонали); золотые навершия колонн; под диском — цепи
     * с фонарями. п. 4.98: золотая нить спиралью по полу и четыре катушки с пряжей по диагоналям.
     */
    public static void decorate(ServerLevel level, BlockPos center) {
        BlockState masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState(), gold = Blocks.GOLD_BLOCK.defaultBlockState();
        BlockState chain = Blocks.CHAIN.defaultBlockState();
        int r = WeaverMath.LOOM_R, y0 = WeaverMath.LOOM_Y;
        for (int dx = -r - 1; dx <= r + 1; dx++) for (int dy = 1; dy <= y0 + r + 1; dy++) {
            BlockPos p = center.offset(dx, dy, WeaverMath.LOOM_Z);
            int cell = WeaverMath.loomCell(dx, dy);
            if (cell == 2) level.setBlock(p, masonry, 2);
            else if (cell == 1 && dy <= 3) level.setBlock(p, (dx + dy) % 3 == 0 ? Blocks.YELLOW_WOOL.defaultBlockState() : Blocks.PURPLE_WOOL.defaultBlockState(), 2);
            else if (cell == 1 && Math.abs(dx) % 2 == 1) level.setBlock(p, chain, 2);
        }
        level.setBlock(loomKey(center), gold, 2);
        for (int s = -1; s <= 1; s += 2) level.setBlock(center.offset(s * 4, y0 - 3, WeaverMath.LOOM_Z), gold, 2);
        // золотые навершия колонн (под фонарём)
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            level.setBlock(center.offset((int) Math.round(Math.cos(a) * 15), 6, (int) Math.round(Math.sin(a) * 15)), gold, 2);
        }
        // п. 4.98: золотая нить спиралью по полу — из-под алтаря к краю (только поверх кладки: руны, рамка, пьедесталы целы)
        BlockState plain = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        for (double t = 0; t <= Math.PI * 2 * 2.25; t += 0.02) {
            double rr = 6.2 + t / (Math.PI * 2) * 3.4;
            BlockPos p = center.offset((int) Math.round(Math.cos(t + 0.5) * rr), 0, (int) Math.round(Math.sin(t + 0.5) * rr));
            if (level.getBlockState(p).is(plain.getBlock())) level.setBlock(p, gold, 2);
        }
        // п. 4.98: катушки с пряжей по диагоналям — щёчки из тёмного дуба, пряжа цветов Ткача; за ними прячутся от челнока
        BlockState oak = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        BlockState[] yarn = {Blocks.PURPLE_WOOL.defaultBlockState(), Blocks.YELLOW_WOOL.defaultBlockState(), Blocks.MAGENTA_WOOL.defaultBlockState(),
                Blocks.LIGHT_BLUE_WOOL.defaultBlockState()};
        for (int k = 0; k < 4; k++) {
            BlockPos base = spool(center, k);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 2.3) continue;
                level.setBlock(base.offset(dx, 1, dz), oak, 2);
                level.setBlock(base.offset(dx, SPOOL_H + 2, dz), oak, 2);
                for (int dy = 2; dy <= SPOOL_H + 1; dy++) level.setBlock(base.offset(dx, dy, dz), d <= 1.5 ? yarn[k] : Blocks.AIR.defaultBlockState(), 2);
            }
        }
        // цепи с фонарями под диском — от низа корня вниз
        int fr = WeaverMath.FLOOR_RADIUS;
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3 + 0.4, d = 9 + (i % 2) * 2;
            int dx = (int) Math.round(Math.cos(a) * d), dz = (int) Math.round(Math.sin(a) * d);
            int depth = (int) Math.round((fr + 0.5 - Math.hypot(dx, dz)) * 0.6);
            int len = 3 + (i * 5) % 4;
            for (int k = 1; k <= len; k++) level.setBlock(center.offset(dx, -depth - k, dz), chain, 2);
            level.setBlock(center.offset(dx, -depth - len - 1, dz), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), 2);
        }
    }

    public static void build(ServerLevel level, BlockPos center) {
        BlockState masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        BlockState rune = Reg.STEADFAST_RUNE.get().defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        int r = WeaverMath.FLOOR_RADIUS;
        for (int dx = -r - 1; dx <= r + 1; dx++) for (int dz = -r - 1; dz <= r + 1; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > r + 1.5) continue;
            for (int dy = 1; dy <= WeaverMath.CLEAR_HEIGHT; dy++) level.setBlock(center.offset(dx, dy, dz), air, 2);
            if (d > r + 0.5) continue;
            boolean ring = (d >= 8.5 && d < 9.5) || (d >= 14.5 && d < 15.5);
            level.setBlock(center.offset(dx, 0, dz), ring ? rune : masonry, 2);
            // Корень под диском — опрокинутый конус из камня Изнанки.
            int depth = (int) Math.round((r + 0.5 - d) * 0.6);
            for (int dy = 1; dy <= depth; dy++) level.setBlock(center.offset(dx, -dy, dz), Reg.UNDERSIDE_STONE.get().defaultBlockState(), 2);
        }
        level.setBlock(center, rune, 2);
        // Алтарь: центральный пьедестал, 8 внешних, Матрица в 2 блоках над центром.
        BlockPos altar = altarCenter(center);
        level.setBlock(altar, Reg.PEDESTAL.get().defaultBlockState(), 3);
        for (int[] p : WeaverMath.PEDESTALS) level.setBlock(altar.offset(p[0], 0, p[1]), Reg.PEDESTAL.get().defaultBlockState(), 3);
        level.setBlock(altar.above(arcanum.ritual.logic.AltarMath.MATRIX_HEIGHT), Reg.RITUAL_MATRIX.get().defaultBlockState(), 3);
        // Стабилизаторы: 4 кристалла Порядка и 8 свечей в поле 11×11.
        var ordo = Reg.SHARDITE.get("ordo");
        BlockState crystal = ordo != null ? ordo.get().defaultBlockState() : Blocks.AMETHYST_CLUSTER.defaultBlockState();
        for (int[] p : new int[][]{{4, 4}, {4, -4}, {-4, 4}, {-4, -4}}) level.setBlock(altar.offset(p[0], 0, p[1]), crystal, 3);
        for (int[] p : new int[][]{{5, 0}, {-5, 0}, {0, 5}, {0, -5}, {5, 2}, {-5, -2}, {2, -5}, {-2, 5}}) {
            level.setBlock(altar.offset(p[0], 0, p[1]), Blocks.CANDLE.defaultBlockState(), 3);
        }
        // Колонны с фонарями по краю, между ними — проходы.
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            BlockPos base = center.offset((int) Math.round(Math.cos(a) * 15), 0, (int) Math.round(Math.sin(a) * 15));
            for (int dy = 1; dy <= 6; dy++) level.setBlock(base.above(dy), dy == 3 ? rune : masonry, 2);
            level.setBlock(base.above(7), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), 2);
        }
        // Рамка домой на юге: низ — Эфирный камень в полу, стойки на x −2 и 1, перекладина на высоте 4.
        BlockState stone = Reg.ETHER_STONE.get().defaultBlockState();
        int fz = WeaverMath.FRAME_Z;
        for (int dx = -1; dx <= 0; dx++) level.setBlock(center.offset(dx, 0, fz), stone, 2);
        for (int dy = 1; dy <= 3; dy++) {
            level.setBlock(center.offset(-2, dy, fz), stone, 2);
            level.setBlock(center.offset(1, dy, fz), stone, 2);
        }
        for (int dx = -2; dx <= 1; dx++) level.setBlock(center.offset(dx, 4, fz), stone, 2);
        decorate(level, center);
    }

    /** Ключ с Shift ведёт к Сердцу, если игрок знает о нём (запись «Сердце Изнанки»). */
    public static boolean knows(@Nullable Player player) {
        return player instanceof ServerPlayer sp && arcanum.research.PlayerKnowledge.of(sp).isDone(RESEARCH);
    }

    /** Вход в Сердце (в тестах — любой уровень): арена готова, точка возврата запомнена, Сундук потерь — у рамки. */
    public static DimensionTransition enter(ServerLevel under, ServerLevel from, Entity entity, BlockPos portal) {
        ensure(under, CENTER);
        BlockPos at = arrival(CENTER);
        entity.setData(Reg.UNDERSIDE_RETURN.get(), GlobalPos.of(from.dimension(), portal.immutable()));
        entity.setData(Reg.UNDERSIDE_ANCHOR.get(), GlobalPos.of(under.dimension(), at));
        return new DimensionTransition(under, Vec3.atBottomCenterOf(at), Vec3.ZERO, 180f, 0f,
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
    }

    /** Живой Ткач над этой ареной (null — нет). */
    @Nullable
    public static WorldWeaver weaver(ServerLevel level, BlockPos center) {
        List<WorldWeaver> found = level.getEntitiesOfClass(WorldWeaver.class, new AABB(center).inflate(40), WorldWeaver::isAlive);
        return found.isEmpty() ? null : found.get(0);
    }

    /** Великий ритуал (19.4): Ткач Миров является над алтарём; home — центр пола арены (уровень ног). */
    public static WorldWeaver summonWeaver(ServerLevel level, BlockPos floorCenter) {
        WorldWeaver w = Reg.WORLD_WEAVER.get().create(level);
        if (w == null) return null;
        w.setArena(floorCenter.above(), null);
        w.moveTo(floorCenter.getX() + 0.5, floorCenter.getY() + 5, floorCenter.getZ() + 0.5, 180f, 0f);
        w.scaleHealth(level);
        level.addFreshEntity(w);
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(floorCenter).inflate(48))) {
            if (p instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, WorldWeaver.RESEARCH);
        }
        return w;
    }
}
