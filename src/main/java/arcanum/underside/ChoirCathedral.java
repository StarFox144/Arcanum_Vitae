package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.boss.ChoirSinger;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChainBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Собор Хора (п. 4.85) — где поёт полный Безмолвный Хор: каменный остров Изнанки, внутри — неф 19 блоков шириной и
 * 39 длиной под стрельчатым сводом с рёбрами из Эфирного камня; по сторонам — колонны из кальцита с аметистовыми
 * капителями и светящиеся витражи трёх цветов голосов (за стеклом — морские фонари); пол — Незыблемая кладка, под
 * кругом Хора — кольцо Эфирного камня, дальше — кольцо фонарей. На севере — алтарная часть на двух ступенях:
 * <b>Аналой Хора</b>, за ним — «трубы органа» из аметиста; под сводом над серединой — Безмолвный колокол на цепях.
 * На юге — проход в прихожую с рамкой домой. Строится кодом при первом входе — один на мир. Попасть сюда —
 * Колокольчиком Хора по рамке из Эфирного камня; разбудить Хор — позвонить в колокольчик у аналоя (он тратится).
 */
public final class ChoirCathedral {
    private ChoirCathedral() {}

    public static final int FLOOR_Y = 130;
    /** Далеко от Сердца Изнанки и от Чертога Матери, выше лабиринтов. */
    public static final BlockPos CENTER = new BlockPos(-640, FLOOR_Y, 640);
    /** Цель портала «к Собору». */
    public static final long TARGET = Long.MIN_VALUE + 2;
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/choir_cathedral");
    /** Неф: полуширина, северный и южный край; алтарная часть — к северу от APSE_Z. */
    public static final int NAVE_HALF = 9, NAVE_N = -22, NAVE_S = 16, APSE_Z = -15, VESTIBULE_Z = 20, FRAME_Z = 24;

    /** Аналой — на верхней ступени алтарной части. */
    public static BlockPos lectern(BlockPos center) {
        return center.offset(0, 3, -18);
    }

    public static BlockPos arrival(BlockPos center) {
        return center.offset(0, 1, VESTIBULE_Z);
    }

    /** Середина круга Хора (над полом нефа). */
    public static BlockPos hall(BlockPos center) {
        return center.offset(0, 1, -2);
    }

    /** Высота свода над полом на расстоянии |dx| от оси нефа: стрельчатая арка. */
    static int vault(int dx) {
        return 10 + (int) Math.floor((NAVE_HALF - Math.abs(dx)) * 0.75);
    }

    /** Внутри ли Собора (неф и прихожая) — только в Изнанке. */
    public static boolean inside(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!Underside.is(level)) return false;
        double dx = pos.getX() - CENTER.getX(), dz = pos.getZ() - CENTER.getZ();
        return Math.abs(dx) <= 12 && dz >= NAVE_N - 2 && dz <= FRAME_Z + 1 && Math.abs(pos.getY() - CENTER.getY()) <= 20;
    }

    public static boolean built(ServerLevel level, BlockPos center) {
        return level.getBlockState(lectern(center)).is(Reg.CHOIR_LECTERN.get());
    }

    public static void ensure(ServerLevel level, BlockPos center) {
        for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) level.getChunk((center.getX() >> 4) + cx, (center.getZ() >> 4) + cz);
        if (!built(level, center)) build(level, center);
    }

    public static void build(ServerLevel level, BlockPos center) {
        RandomSource r = RandomSource.create(center.asLong() * 31 + 11);
        BlockState stone = Reg.UNDERSIDE_STONE.get().defaultBlockState(), masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        BlockState ether = Reg.ETHER_STONE.get().defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        BlockState calcite = Blocks.CALCITE.defaultBlockState(), amethyst = Blocks.AMETHYST_BLOCK.defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        // стены и свод — сплошной камень вокруг нефа (свод не выходит наружу), снаружи — остров, вытянутый вдоль нефа
        for (int dx = -12; dx <= 12; dx++) for (int dz = NAVE_N - 3; dz <= FRAME_Z + 1; dz++) for (int dy = -3; dy <= 18; dy++) {
            level.setBlock(center.offset(dx, dy, dz), stone, 2);
        }
        for (int dx = -15; dx <= 15; dx++) for (int dz = -30; dz <= 31; dz++) for (int dy = -8; dy <= 22; dy++) {
            double ox = dx / 15.0, oz = (dz + 0.5) / 31.0, oy = dy / (dy < 0 ? 8.0 : 22.0);
            if (ox * ox + oz * oz + oy * oy > 1.0 + (r.nextDouble() - 0.5) * 0.04) continue;
            level.setBlock(center.offset(dx, dy, dz), stone, 2);
        }
        // неф: пол — кладка, под стрельчатым сводом — воздух
        for (int dx = -NAVE_HALF; dx <= NAVE_HALF; dx++) for (int dz = NAVE_N; dz <= NAVE_S; dz++) {
            level.setBlock(center.offset(dx, 0, dz), masonry, 2);
            for (int dy = 1; dy <= vault(dx); dy++) level.setBlock(center.offset(dx, dy, dz), air, 2);
        }
        // под кругом Хора — кольцо Эфирного камня, дальше — кольцо фонарей в полу; проход — из кальцита
        BlockPos hall = hall(center).below();
        for (int dx = -NAVE_HALF; dx <= NAVE_HALF; dx++) for (int dz = -13; dz <= 9; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            BlockPos p = hall.offset(dx, 0, dz);
            if (d >= 6 && d < 7) level.setBlock(p, ether, 2);
            else if (d >= 8.5 && d < 9.5 && Math.floorMod(dx + dz, 3) == 0) level.setBlock(p, lantern, 2);
        }
        for (int dz = -8; dz <= NAVE_S; dz++) if (Math.abs(dz + 2) > 9) level.setBlock(center.offset(0, 0, dz), calcite, 2);
        // колонны: база — кладка, ствол — кальцит, капитель — аметист; по своду над ними — ребро из Эфирного камня
        for (int z = NAVE_N + 4; z <= NAVE_S - 2; z += 6) {
            for (int sx : new int[]{-7, 7}) {
                level.setBlock(center.offset(sx, 1, z), masonry, 2);
                for (int dy = 2; dy <= 8; dy++) level.setBlock(center.offset(sx, dy, z), calcite, 2);
                level.setBlock(center.offset(sx, 9, z), amethyst, 2);
            }
            for (int dx = -NAVE_HALF; dx <= NAVE_HALF; dx++) level.setBlock(center.offset(dx, vault(dx) + 1, z), ether, 2);
        }
        // витражи между колоннами: стекло в стене, за ним — морской фонарь; три цвета голосов по очереди
        BlockState[] glass = {Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState(), Blocks.PURPLE_STAINED_GLASS.defaultBlockState(),
                Blocks.LIME_STAINED_GLASS.defaultBlockState()};
        int k = 0;
        for (int z = NAVE_N + 7; z <= NAVE_S - 4; z += 6, k++) {
            for (int sx : new int[]{-1, 1}) {
                BlockState g = glass[(k + (sx > 0 ? 1 : 0)) % 3];
                for (int w = -1; w <= 1; w++) for (int dy = 3; dy <= 7; dy++) {
                    level.setBlock(center.offset(sx * (NAVE_HALF + 1), dy, z + w), g, 2);
                    level.setBlock(center.offset(sx * (NAVE_HALF + 2), dy, z + w), lantern, 2);
                }
                level.setBlock(center.offset(sx * (NAVE_HALF + 1), 8, z), g, 2);
                level.setBlock(center.offset(sx * (NAVE_HALF + 2), 8, z), lantern, 2);
            }
        }
        // алтарная часть: две ступени, аналой, «трубы органа» и свечи-стержни
        for (int dx = -8; dx <= 8; dx++) for (int dz = NAVE_N; dz <= APSE_Z; dz++) {
            level.setBlock(center.offset(dx, 1, dz), masonry, 2);
            if (Math.abs(dx) <= 5 && dz <= APSE_Z - 2) level.setBlock(center.offset(dx, 2, dz), masonry, 2);
        }
        for (int dx = -8; dx <= 8; dx += 1) {
            if (dx == 0) continue;
            int h = 4 + (8 - Math.abs(dx)) / 2 + (Math.abs(dx) % 2);
            int base = Math.abs(dx) <= 5 ? 3 : 2;
            for (int dy = base; dy < 3 + h; dy++) level.setBlock(center.offset(dx, dy, NAVE_N), Math.abs(dx) % 2 == 0 ? amethyst : calcite, 2);
            level.setBlock(center.offset(dx, 3 + h, NAVE_N), Blocks.END_ROD.defaultBlockState(), 2);
        }
        for (int dx : new int[]{-4, 4}) level.setBlock(center.offset(dx, 3, -18), Blocks.END_ROD.defaultBlockState(), 2);
        level.setBlock(lectern(center), Reg.CHOIR_LECTERN.get().defaultBlockState(), 3);
        // Безмолвный колокол на цепях над кругом Хора и люстры-фонари вдоль нефа
        BlockPos top = hall(center).above(vault(0) - 2);
        level.setBlock(top.above(), Blocks.CHAIN.defaultBlockState().setValue(ChainBlock.AXIS, Direction.Axis.Y), 2);
        level.setBlock(top, Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING), 2);
        for (int z : new int[]{-12, 8, 13}) {
            for (int dy = vault(0) - 3; dy <= vault(0); dy++) {
                level.setBlock(center.offset(0, dy, z), Blocks.CHAIN.defaultBlockState().setValue(ChainBlock.AXIS, Direction.Axis.Y), 2);
            }
            level.setBlock(center.offset(0, vault(0) - 4, z), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), 2);
        }
        // проход и прихожая на юге
        for (int dx = -4; dx <= 4; dx++) for (int dz = NAVE_S + 1; dz <= FRAME_Z; dz++) {
            boolean tunnel = Math.abs(dx) <= 2 && dz < VESTIBULE_Z - 2;
            boolean room = dz >= VESTIBULE_Z - 2;
            if (!tunnel && !room) continue;
            level.setBlock(center.offset(dx, 0, dz), masonry, 2);
            for (int dy = 1; dy <= (tunnel ? 4 : 6); dy++) level.setBlock(center.offset(dx, dy, dz), air, 2);
        }
        for (int dx : new int[]{-3, 3}) level.setBlock(center.offset(dx, 1, VESTIBULE_Z + 2), lantern, 2);
        // рамка домой: низ в полу, стойки на x −2 и 1, перекладина на высоте 4
        for (int dx = -1; dx <= 0; dx++) level.setBlock(center.offset(dx, 0, FRAME_Z), ether, 2);
        for (int dy = 1; dy <= 3; dy++) {
            level.setBlock(center.offset(-2, dy, FRAME_Z), ether, 2);
            level.setBlock(center.offset(1, dy, FRAME_Z), ether, 2);
        }
        for (int dx = -2; dx <= 1; dx++) level.setBlock(center.offset(dx, 4, FRAME_Z), ether, 2);
        for (int dx = -1; dx <= 0; dx++) for (int dy = 1; dy <= 3; dy++) level.setBlock(center.offset(dx, dy, FRAME_Z), air, 2);
    }

    /** Вход в Собор: построен, точка возврата запомнена (Сундук потерь и путь домой — как у Изнанки). */
    public static DimensionTransition enter(ServerLevel under, ServerLevel from, Entity entity, BlockPos portal) {
        ensure(under, CENTER);
        BlockPos at = arrival(CENTER);
        entity.setData(Reg.UNDERSIDE_RETURN.get(), GlobalPos.of(from.dimension(), portal.immutable()));
        entity.setData(Reg.UNDERSIDE_ANCHOR.get(), GlobalPos.of(under.dimension(), at));
        if (entity instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, RESEARCH);
        return new DimensionTransition(under, Vec3.atBottomCenterOf(at), Vec3.ZERO, 180f, 0f,
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
    }

    /** Живые фигуры Хора этого аналоя (не эхо). */
    public static List<ChoirSinger> choir(ServerLevel level, BlockPos lectern) {
        return level.getEntitiesOfClass(ChoirSinger.class, new AABB(lectern).inflate(48), s -> s.isAlive() && !s.echo() && lectern.equals(s.heart()));
    }

    /**
     * Разбудить Хор: три фигуры нисходят над кругом посреди нефа, арена — неф (Хор кружит шире). Всем рядом — запись
     * о Хоре (её можно прочесть посреди боя).
     */
    public static List<ChoirSinger> awaken(ServerLevel level, BlockPos lectern) {
        BlockPos hall = new BlockPos(lectern.getX(), lectern.getY() - 2, lectern.getZ() + 16);
        List<ChoirSinger> choir = ChoirSinger.summon(level, hall, lectern);
        for (ChoirSinger s : choir) {
            s.setCathedral(true);
            BossAnims.play(s, "rise");
        }
        level.playSound(null, lectern, SoundEvents.BELL_RESONATE, SoundSource.HOSTILE, 2f, 0.6f);
        level.playSound(null, hall, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 2f, 0.5f);
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(hall).inflate(40))) {
            p.displayClientMessage(Component.translatable("message.arcanum.choir_wakes"), true);
            if (p instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, ChoirSinger.RESEARCH);
        }
        return choir;
    }
}
