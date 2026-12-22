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

    /** Середина Собора по его аналою (обратное к {@link #lectern}). */
    public static BlockPos centerOf(BlockPos lectern) {
        return lectern.offset(0, -3, 18);
    }

    /** п. 4.97: Безмолвный колокол на цепи над кругом Хора. */
    public static BlockPos bell(BlockPos center) {
        return hall(center).above(vault(0) - 2);
    }

    /** п. 4.97: откуда катится звук органа — ось нефа у труб, на уровне ног; длина — до южного края нефа. */
    public static Vec3 organOrigin(BlockPos center) {
        return new Vec3(center.getX() + 0.5, center.getY() + 1, center.getZ() + NAVE_N + 1.5);
    }

    public static final double ORGAN_LENGTH = NAVE_S - NAVE_N - 1;

    /**
     * п. 4.97: витражи цвета голоса voice (0 — голубой Глушителя, 1 — фиолетовый Вестника, 2 — лаймовый Целителя):
     * точки в нефе у середины каждого окна.
     */
    public static List<Vec3> windows(BlockPos center, int voice) {
        List<Vec3> out = new java.util.ArrayList<>();
        int k = 0;
        for (int z = NAVE_N + 7; z <= NAVE_S - 4; z += 6, k++) {
            for (int sx : new int[]{-1, 1}) {
                if ((k + (sx > 0 ? 1 : 0)) % 3 != voice) continue;
                double face = sx > 0 ? center.getX() + NAVE_HALF + 1 : center.getX() - NAVE_HALF;
                out.add(new Vec3(face - sx * 0.4, center.getY() + 5.5, center.getZ() + z + 0.5));
            }
        }
        return out;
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
        else if (!decorated(level, center)) decorate(level, center); // Собор из мира до п. 4.97
    }

    /** п. 4.97: убран ли Собор по-новому — в середине розы над входом витраж шёпота. */
    public static boolean decorated(ServerLevel level, BlockPos center) {
        return level.getBlockState(center.offset(0, 9, NAVE_S + 1)).is(Reg.CHOIR_GLASS_WHISPER.get());
    }

    /** Витражи голосов по номеру голоса (0 — тишина, 1 — шёпот, 2 — гимн). */
    private static BlockState voiceGlass(int voice) {
        return (voice == 0 ? Reg.CHOIR_GLASS_SILENCE : voice == 1 ? Reg.CHOIR_GLASS_WHISPER : Reg.CHOIR_GLASS_HYMN).get().defaultBlockState();
    }

    /** Верх труб органа по |dx| от оси: башня в середине, плоскости ниже, боковые башни, низкие края — всё под сводом. */
    private static final int[] ORGAN_TOP = {14, 13, 11, 10, 10, 11, 10, 8, 7};

    /**
     * п. 4.97: убранство Собора. Колонны — пучком (база 3×3, ствол из пяти, аметистовая капитель 3×3, пята — до ребра
     * свода): за ними прячутся от фанфары. Орган — трубы из кварцевых столбов башнями перед корпусом тёмного дуба; у
     * аналоя — костры душ. Витражи по стенам и роза над входом — свои светящиеся стёкла голосов (мозаика без рамки на
     * блоке). Граница круга Хора (её не переступить под ударом колокола) — белая кайма с фонарями. К югу от круга —
     * скамьи по обе стороны прохода с дорожкой. Невидимый свет у органа и под сводом.
     */
    public static void decorate(ServerLevel level, BlockPos center) {
        BlockState air = Blocks.AIR.defaultBlockState(), calcite = Blocks.CALCITE.defaultBlockState(), amethyst = Blocks.AMETHYST_BLOCK.defaultBlockState();
        BlockState deep = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        // колонны пучком
        for (int z = NAVE_N + 4; z <= NAVE_S - 2; z += 6) {
            for (int sx : new int[]{-7, 7}) {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    int x = sx + dx;
                    level.setBlock(center.offset(x, 1, z + dz), deep, 2);
                    for (int dy = 2; dy <= 9; dy++) level.setBlock(center.offset(x, dy, z + dz), Math.abs(dx) + Math.abs(dz) <= 1 ? calcite : air, 2);
                    level.setBlock(center.offset(x, 10, z + dz), amethyst, 2);
                    for (int dy = 11; dy <= vault(x); dy++) level.setBlock(center.offset(x, dy, z + dz), deep, 2);
                }
            }
        }
        // орган: у стены — корпус тёмного дуба (на ступень выше труб, по верху — золото над башнями, плиты над плоскостями),
        // перед ним — трубы из кварцевых столбов: тёмная подошва, резной пояс губ, ствол; каждая вторая выдвинута на блок —
        // по стыкам тени, трубы не сливаются в стену (а зазоры между ними читались бы прутьями); у аналоя — костры душ
        BlockState oak = Blocks.DARK_OAK_PLANKS.defaultBlockState(), pipe = Blocks.QUARTZ_PILLAR.defaultBlockState();
        for (int dx = -8; dx <= 8; dx++) {
            int a = Math.abs(dx), base = a <= 5 ? 3 : 2, top = ORGAN_TOP[a];
            boolean tower = a <= 1 || a == 5;
            for (int dy = base; dy <= vault(dx); dy++) for (int dz = 0; dz <= 2; dz++) level.setBlock(center.offset(dx, dy, NAVE_N + dz), air, 2);
            int pz = NAVE_N + 1 + a % 2;
            for (int dy = base; dy <= top + 1; dy++) level.setBlock(center.offset(dx, dy, NAVE_N), oak, 2);
            if (top + 2 <= vault(dx)) {
                level.setBlock(center.offset(dx, top + 2, NAVE_N), tower ? Blocks.GOLD_BLOCK.defaultBlockState() : Blocks.DARK_OAK_SLAB.defaultBlockState(), 2);
            }
            if (pz > NAVE_N + 1) for (int dy = base; dy <= top; dy++) level.setBlock(center.offset(dx, dy, NAVE_N + 1), oak, 2);
            level.setBlock(center.offset(dx, base, pz), Blocks.POLISHED_BLACKSTONE.defaultBlockState(), 2);
            level.setBlock(center.offset(dx, base + 1, pz), Blocks.CHISELED_QUARTZ_BLOCK.defaultBlockState(), 2);
            for (int dy = base + 2; dy <= top; dy++) level.setBlock(center.offset(dx, dy, pz), pipe, 2);
        }
        for (int dx : new int[]{-4, 4}) level.setBlock(center.offset(dx, 3, -18), Blocks.SOUL_CAMPFIRE.defaultBlockState(), 3);
        // витражи между колоннами: стекло голоса, верх стрельчатый — светлое стекло; три цвета голосов по очереди
        BlockState pale = Reg.CHOIR_GLASS_PALE.get().defaultBlockState();
        int k = 0;
        for (int z = NAVE_N + 7; z <= NAVE_S - 4; z += 6, k++) {
            for (int sx : new int[]{-1, 1}) {
                BlockState g = voiceGlass((k + (sx > 0 ? 1 : 0)) % 3);
                for (int w = -1; w <= 1; w++) for (int dy = 3; dy <= 7; dy++) {
                    level.setBlock(center.offset(sx * (NAVE_HALF + 1), dy, z + w), dy == 7 && w != 0 ? pale : g, 2);
                }
                level.setBlock(center.offset(sx * (NAVE_HALF + 1), 8, z), pale, 2);
            }
        }
        // роза над входом: кольца витражей (шёпот, тишина, гимн, светлая кайма)
        for (int dx = -5; dx <= 5; dx++) for (int dy = -5; dy <= 5; dy++) {
            double d = Math.sqrt(dx * dx + dy * dy);
            if (d > 4.6) continue;
            level.setBlock(center.offset(dx, 9 + dy, NAVE_S + 1), d < 1.3 ? voiceGlass(1) : d < 2.4 ? voiceGlass(0) : d < 3.5 ? voiceGlass(2) : pale, 2);
        }
        // невидимый свет: у органа и вдоль нефа под сводом (в Соборе было темно)
        BlockState light = Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, 12);
        for (int sx : new int[]{-3, 3}) level.setBlock(center.offset(sx, 7, NAVE_N + 3), light, 2);
        level.setBlock(center.offset(0, 12, NAVE_N + 3), light, 2);
        for (int z = -10; z <= 10; z += 10) for (int sx : new int[]{-4, 4}) level.setBlock(center.offset(sx, 9, z), light, 2);
        // граница круга Хора — белая кайма, фонари остаются
        BlockPos hall = hall(center).below();
        for (int dx = -NAVE_HALF; dx <= NAVE_HALF; dx++) for (int dz = -13; dz <= 9; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d >= 8.5 && d < 9.5 && Math.floorMod(dx + dz, 3) != 0) level.setBlock(hall.offset(dx, 0, dz), Blocks.SMOOTH_QUARTZ.defaultBlockState(), 2);
        }
        // скамьи лицом к алтарю и дорожка по проходу
        BlockState pew = Blocks.DARK_OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, Direction.SOUTH);
        for (int z = 9; z <= 15; z += 2) {
            for (int x = 2; x <= 5; x++) {
                level.setBlock(center.offset(x, 1, z), pew, 2);
                level.setBlock(center.offset(-x, 1, z), pew, 2);
            }
        }
        for (int z = 8; z <= NAVE_S; z++) for (int x = -1; x <= 1; x++) level.setBlock(center.offset(x, 1, z), Blocks.PURPLE_CARPET.defaultBlockState(), 2);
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
        // алтарная часть: две ступени и аналой (витражи, орган и костры — в decorate)
        for (int dx = -8; dx <= 8; dx++) for (int dz = NAVE_N; dz <= APSE_Z; dz++) {
            level.setBlock(center.offset(dx, 1, dz), masonry, 2);
            if (Math.abs(dx) <= 5 && dz <= APSE_Z - 2) level.setBlock(center.offset(dx, 2, dz), masonry, 2);
        }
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
        decorate(level, center);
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
            s.arise(s.voice().ordinal() * 10); // п. 4.118: голоса нисходят один за другим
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
