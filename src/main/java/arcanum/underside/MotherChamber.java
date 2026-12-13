package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.boss.MotherOfSlime;
import arcanum.boss.logic.BossMath;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Чертог Матери (п. 4.82) — её логово в Изнанке: каменный остров-грот, внутри купольный зал радиуса 16 с полом из
 * Незыблемой кладки, на севере — трон на двух ступенях с <b>Колыбелью Матери</b>, по кругу — колонны в слизи,
 * с купола свисают сосульки слизи и светятся лягушачьи фонари; на юге — проход в прихожую с рамкой домой. Строится
 * кодом при первом входе (как Сердце Изнанки) — один на мир. Попасть сюда — Сердцем Выводка по рамке из Эфирного
 * камня в обычном мире; разбудить Матерь — вложить Сердце в колыбель (оно тратится).
 */
public final class MotherChamber {
    private MotherChamber() {}

    public static final int FLOOR_Y = 120;
    /** Далеко от Сердца Изнанки (0, 180, 0) и выше лабиринтов (пол — 64). */
    public static final BlockPos CENTER = new BlockPos(640, FLOOR_Y, 640);
    /** Цель портала «к чертогу». */
    public static final long TARGET = Long.MIN_VALUE + 1;
    public static final ResourceLocation RESEARCH = ArcanumMod.rl("underside/mother_chamber");
    public static final int HALL_RADIUS = 16;
    /** Колыбель — на троне в северной части зала; прибывший — в прихожей на юге. */
    public static final int THRONE_Z = -13, VESTIBULE_Z = 21, FRAME_Z = 25;

    public static BlockPos cradle(BlockPos center) {
        return center.offset(0, 3, THRONE_Z);
    }

    public static BlockPos arrival(BlockPos center) {
        return center.offset(0, 1, VESTIBULE_Z);
    }

    /** Внутри ли чертога (зал и прихожая) — только в Изнанке. */
    public static boolean inside(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!Underside.is(level)) return false;
        double dx = pos.getX() - CENTER.getX(), dz = pos.getZ() - CENTER.getZ();
        return Math.abs(dx) <= 20 && dz >= -20 && dz <= FRAME_Z + 1 && Math.abs(pos.getY() - CENTER.getY()) <= 14;
    }

    public static boolean built(ServerLevel level, BlockPos center) {
        return level.getBlockState(cradle(center)).is(Reg.MOTHER_CRADLE.get());
    }

    public static void ensure(ServerLevel level, BlockPos center) {
        for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) level.getChunk((center.getX() >> 4) + cx, (center.getZ() >> 4) + cz);
        if (!built(level, center)) build(level, center);
        else if (!decorated(level, center)) decorate(level, center); // чертог из мира до п. 4.96 — достроить убранство
    }

    /** п. 4.96: кувшинки-островы (от прилива), середина каждой — перламутровый фонарь. */
    public static final int[][] PADS = {{10, 0}, {-10, 0}, {6, 8}, {-6, 8}, {8, -7}, {-8, -7}};

    /** Колонны зала (середины, на уровне пола): по кругу r 13.5, кроме места у трона и у прохода. */
    public static List<BlockPos> columns(BlockPos center) {
        List<BlockPos> out = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            int px = (int) Math.round(Math.cos(a) * 13.5), pz = (int) Math.round(Math.sin(a) * 13.5);
            if (pz < -9 && Math.abs(px) < 7 || pz > 10 && Math.abs(px) < 5) continue;
            out.add(center.offset(px, 0, pz));
        }
        return out;
    }

    public static boolean decorated(ServerLevel level, BlockPos center) {
        return level.getBlockState(center.offset(PADS[0][0], 1, PADS[0][1])).is(Blocks.PEARLESCENT_FROGLIGHT);
    }

    public static void build(ServerLevel level, BlockPos center) {
        RandomSource r = RandomSource.create(center.asLong() * 31 + 7);
        BlockState stone = Reg.UNDERSIDE_STONE.get().defaultBlockState(), masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        // кольца пола и края спинки трона — Эфирный камень: фиолетовые прожилки светятся, знаков нет
        BlockState rune = Reg.ETHER_STONE.get().defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        BlockState slime = Blocks.SLIME_BLOCK.defaultBlockState(), frog = Blocks.VERDANT_FROGLIGHT.defaultBlockState();
        // оболочка — каменный остров (вытянут к прихожей), внутри — купол зала
        for (int dx = -27; dx <= 27; dx++) for (int dz = -24; dz <= 31; dz++) for (int dy = -11; dy <= 17; dy++) {
            double ox = dx / 27.0, oz = (dz - 3.5) / 28.0, oy = dy / (dy < 0 ? 11.0 : 17.0);
            double shell = ox * ox + oz * oz + oy * oy;
            if (shell > 1.0 + (r.nextDouble() - 0.5) * 0.04) continue;
            BlockPos p = center.offset(dx, dy, dz);
            double hd = Math.sqrt(dx * dx + dz * dz);
            boolean dome = dy >= 1 && (hd * hd) / (17.5 * 17.5) + (dy * dy) / (12.0 * 12.0) <= 1.0;
            level.setBlock(p, dome ? air : stone, 2);
        }
        // пол зала: кладка, два кольца Эфирного камня; во внешнее через блок вложены лягушачьи фонари — свет на весь зал
        for (int dx = -HALL_RADIUS - 1; dx <= HALL_RADIUS + 1; dx++) for (int dz = -HALL_RADIUS - 1; dz <= HALL_RADIUS + 1; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > HALL_RADIUS + 0.5) continue;
            boolean inner = d >= 6.5 && d < 7.5, outer = d >= 12.5 && d < 13.5;
            BlockState floor = outer && Math.floorMod(dx + dz, 2) == 0 ? frog : inner || outer ? rune : masonry;
            level.setBlock(center.offset(dx, 0, dz), floor, 2);
        }
        // трон: две ступени и спинка; колыбель — на верхней ступени
        for (int dx = -5; dx <= 5; dx++) for (int dz = -16; dz <= -9; dz++) {
            if (Math.abs(dx) <= 5 && dz <= -9) level.setBlock(center.offset(dx, 1, dz), masonry, 2);
            if (Math.abs(dx) <= 3 && dz <= -11) level.setBlock(center.offset(dx, 2, dz), masonry, 2);
        }
        for (int dx = -4; dx <= 4; dx++) for (int dy = 3; dy <= 8 - Math.abs(dx) / 2; dy++) {
            level.setBlock(center.offset(dx, dy, -16), Math.abs(dx) == 4 || dy == 8 - Math.abs(dx) / 2 ? rune : masonry, 2);
        }
        for (int dx = -3; dx <= 3; dx += 2) level.setBlock(center.offset(dx, 8 - Math.abs(dx) / 2 + 1, -16), slime, 2);
        level.setBlock(cradle(center), Reg.MOTHER_CRADLE.get().defaultBlockState(), 3);
        // сосульки слизи и огни на куполе
        for (int k = 0; k < 46; k++) {
            int dx = r.nextInt(31) - 15, dz = r.nextInt(31) - 15;
            if (dx * dx + dz * dz > 15 * 15 || dz < -8 && Math.abs(dx) <= 5) continue; // не над троном
            BlockPos ceil = center.offset(dx, 4, dz); // снизу вверх до камня купола
            while (ceil.getY() < center.getY() + 14 && level.getBlockState(ceil).isAir()) ceil = ceil.above();
            if (ceil.getY() >= center.getY() + 14) continue;
            int len = k % 5 == 0 ? 0 : 1 + r.nextInt(3);
            if (k % 5 == 0) level.setBlock(ceil, frog, 2);
            for (int j = 1; j <= len; j++) level.setBlock(ceil.below(j), slime, 2);
        }
        // проход и прихожая на юге
        for (int dx = -4; dx <= 4; dx++) for (int dz = 15; dz <= FRAME_Z; dz++) {
            boolean tunnel = Math.abs(dx) <= 2 && dz <= 18;
            boolean room = dz >= 18;
            if (!tunnel && !room) continue;
            level.setBlock(center.offset(dx, 0, dz), masonry, 2);
            for (int dy = 1; dy <= (tunnel ? 4 : 6); dy++) level.setBlock(center.offset(dx, dy, dz), air, 2);
        }
        for (int dx : new int[]{-4, 4}) level.setBlock(center.offset(dx, 4, 20), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, false), 2);
        for (int dx : new int[]{-3, 3}) level.setBlock(center.offset(dx, 1, 23), frog, 2);
        // рамка домой (как у Сердца Изнанки): низ в полу, стойки на x −2 и 1, перекладина на высоте 4
        BlockState ether = Reg.ETHER_STONE.get().defaultBlockState();
        for (int dx = -1; dx <= 0; dx++) level.setBlock(center.offset(dx, 0, FRAME_Z), ether, 2);
        for (int dy = 1; dy <= 3; dy++) {
            level.setBlock(center.offset(-2, dy, FRAME_Z), ether, 2);
            level.setBlock(center.offset(1, dy, FRAME_Z), ether, 2);
        }
        for (int dx = -2; dx <= 1; dx++) level.setBlock(center.offset(dx, 4, FRAME_Z), ether, 2);
        for (int dx = -1; dx <= 0; dx++) for (int dy = 1; dy <= 3; dy++) level.setBlock(center.offset(dx, dy, FRAME_Z), air, 2);
        decorate(level, center);
    }

    /**
     * п. 4.96: убранство зала — лужи студня в полу (лаймовое стекло над лягушачьими фонарями), шесть кувшинок-островов
     * (от прилива), студенистые колонны (стекло вокруг светящейся сердцевины), фонари-икринки над кувшинками, слизепады
     * по сторонам трона с лужами у подножия, яйца выводка и перламутровые фонари на троне, мох и слизь на стенах купола.
     */
    public static void decorate(ServerLevel level, BlockPos center) {
        RandomSource r = RandomSource.create(center.asLong() * 17 + 96);
        BlockState masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState(), stone = Reg.UNDERSIDE_STONE.get().defaultBlockState();
        BlockState glass = Blocks.LIME_STAINED_GLASS.defaultBlockState(), frog = Blocks.VERDANT_FROGLIGHT.defaultBlockState();
        BlockState pearl = Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState(), slime = Blocks.SLIME_BLOCK.defaultBlockState();
        BlockState moss = Blocks.MOSS_BLOCK.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        // лужи студня: пятна по шуму между кольцами, не у трона и не у прохода
        for (int dx = -HALL_RADIUS; dx <= HALL_RADIUS; dx++) for (int dz = -HALL_RADIUS; dz <= HALL_RADIUS; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < 8 || d > 15.2 || d >= 12.4 && d < 13.6) continue;
            if (dz < -7 && Math.abs(dx) <= 7 || dz > 12 && Math.abs(dx) <= 3) continue;
            double n = Math.sin(dx * 0.61 + 1.3) * Math.cos(dz * 0.53 - 0.7) + 0.6 * Math.sin((dx - dz) * 0.37 + 2.1) + 0.35 * Math.cos(d * 1.1);
            if (n < 0.82) continue;
            level.setBlock(center.offset(dx, -1, dz), frog, 2);
            level.setBlock(center.offset(dx, 0, dz), glass, 2);
        }
        // кувшинки: круглый остров в блок высотой — мох, кромкой — мох-ковёр и лепестки, в середине перламутровый фонарь
        for (int[] pad : PADS) {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                double d2 = dx * dx + dz * dz;
                if (d2 > 4.6) continue;
                BlockPos p = center.offset(pad[0] + dx, 1, pad[1] + dz);
                level.setBlock(p, dx == 0 && dz == 0 ? pearl : moss, 2);
                BlockState top = d2 > 2.5 ? (r.nextInt(3) == 0 ? Blocks.PINK_PETALS.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.PinkPetalsBlock.AMOUNT, 1 + r.nextInt(4))
                        .setValue(net.minecraft.world.level.block.PinkPetalsBlock.FACING, net.minecraft.core.Direction.Plane.HORIZONTAL.getRandomDirection(r))
                        : Blocks.MOSS_CARPET.defaultBlockState()) : air;
                level.setBlock(p.above(), top, 2);
            }
            // фонарь-икринка над кувшинкой: цепь с купола, под ней — перламутровый фонарь в студне
            BlockPos ceil = center.offset(pad[0], 6, pad[1]);
            while (ceil.getY() < center.getY() + 15 && level.getBlockState(ceil).isAir()) ceil = ceil.above();
            if (ceil.getY() < center.getY() + 15) {
                int bottom = center.getY() + 7;
                for (BlockPos q = ceil.below(); q.getY() > bottom + 1; q = q.below()) level.setBlock(q, Blocks.CHAIN.defaultBlockState(), 2);
                level.setBlock(new BlockPos(ceil.getX(), bottom + 1, ceil.getZ()), slime, 2);
                level.setBlock(new BlockPos(ceil.getX(), bottom, ceil.getZ()), pearl, 2);
            }
        }
        // студенистые колонны: подножие и капитель из кладки 3×3, ствол — крест из лаймового стекла вокруг светящейся
        // сердцевины (лягушачьи фонари через слизь), до купола
        for (BlockPos c : columns(center)) {
            // высота свода над внешним краем колонны (купол — эллипсоид 17.5 × 12); старый столб на её месте не мерило
            double hd = Math.sqrt(Math.pow(c.getX() - center.getX(), 2) + Math.pow(c.getZ() - center.getZ(), 2)) + 1;
            int top = Math.max(4, (int) Math.floor(12 * Math.sqrt(Math.max(0, 1 - hd * hd / (17.5 * 17.5)))));
            for (int dy = 1; dy <= top + 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    BlockPos p = c.offset(dx, dy, dz);
                    boolean core = dx == 0 && dz == 0, corner = dx != 0 && dz != 0;
                    BlockState s;
                    if (dy <= 2 || dy >= top) s = corner && dy == 2 ? air : masonry;
                    else if (core) s = dy % 3 == 0 ? slime : frog;
                    else s = corner ? air : glass;
                    if (dy > top && !level.getBlockState(p).isAir()) continue;
                    level.setBlock(p, s, 2);
                }
            }
            for (int k = 0; k < 2; k++) { // слизь стекает с капители
                BlockPos drip = c.offset(r.nextBoolean() ? -1 : 1, top - 1, r.nextBoolean() ? -1 : 1);
                if (level.getBlockState(drip).isAir()) level.setBlock(drip, slime, 2);
            }
        }
        // слизепады по сторонам трона: от купола до пола, у подножия — лужа студня
        for (int sx : new int[]{-7, 7}) {
            BlockPos base = center.offset(sx, 1, -12);
            BlockPos q = base;
            while (q.getY() < center.getY() + 14 && level.getBlockState(q).isAir()) {
                level.setBlock(q, (q.getY() - base.getY()) % 4 == 3 ? frog : slime, 2);
                q = q.above();
            }
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                level.setBlock(base.offset(dx, -2, dz), frog, 2);
                level.setBlock(base.offset(dx, -1, dz), glass, 2);
            }
        }
        // трон: перламутровые фонари по краям верхней ступени, яйца выводка у колыбели, лепестки на ступенях
        for (int sx : new int[]{-3, 3}) level.setBlock(center.offset(sx, 3, -11), pearl, 2);
        for (int sx : new int[]{-2, 2}) level.setBlock(center.offset(sx, 3, -14), Blocks.SNIFFER_EGG.defaultBlockState(), 2);
        for (int dx = -4; dx <= 4; dx++) {
            BlockPos p = center.offset(dx, 2, -9);
            if (level.getBlockState(p).isAir() && r.nextInt(2) == 0) level.setBlock(p, Blocks.PINK_PETALS.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.PinkPetalsBlock.AMOUNT, 1 + r.nextInt(4)), 2);
        }
        // стены купола: пятна мха и слизи, редкие светящиеся вкрапления
        for (int dx = -18; dx <= 18; dx++) for (int dz = -18; dz <= 18; dz++) for (int dy = 1; dy <= 13; dy++) {
            BlockPos p = center.offset(dx, dy, dz);
            if (!level.getBlockState(p).is(stone.getBlock())) continue;
            boolean faces = false;
            for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                BlockPos n = p.relative(dir);
                double hd = Math.sqrt(Math.pow(n.getX() - center.getX(), 2) + Math.pow(n.getZ() - center.getZ(), 2));
                if (hd < 18 && level.getBlockState(n).isAir() && n.getY() > center.getY()) faces = true;
            }
            if (!faces) continue;
            double n = Math.sin(dx * 0.4 + dy * 0.7) + Math.cos(dz * 0.45 - dy * 0.5);
            if (n > 1.1) level.setBlock(p, moss, 2);
            else if (n < -1.45) level.setBlock(p, slime, 2);
            else if (r.nextInt(60) == 0) level.setBlock(p, frog, 2);
        }
    }

    /** Вход в чертог: зал готов, точка возврата запомнена (Сундук потерь и путь домой — как у Изнанки). */
    public static DimensionTransition enter(ServerLevel under, ServerLevel from, Entity entity, BlockPos portal) {
        ensure(under, CENTER);
        BlockPos at = arrival(CENTER);
        entity.setData(Reg.UNDERSIDE_RETURN.get(), GlobalPos.of(from.dimension(), portal.immutable()));
        entity.setData(Reg.UNDERSIDE_ANCHOR.get(), GlobalPos.of(under.dimension(), at));
        if (entity instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, RESEARCH);
        return new DimensionTransition(under, Vec3.atBottomCenterOf(at), Vec3.ZERO, 180f, 0f,
                DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
    }

    /** Живая Матерь у колыбели (не эхо); null — нет. */
    @Nullable
    public static MotherOfSlime mother(ServerLevel level, BlockPos cradle) {
        List<MotherOfSlime> found = level.getEntitiesOfClass(MotherOfSlime.class, new AABB(cradle).inflate(48),
                m -> m.isAlive() && !m.echo() && cradle.equals(m.heart()));
        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * Разбудить Матерь: она поднимается из колыбели; арена — зал (середина — центр пола, круг радиуса 14 для неё).
     * Всем рядом — запись о Матери (её можно прочесть посреди боя).
     */
    @Nullable
    public static MotherOfSlime awaken(ServerLevel level, BlockPos cradle) {
        MotherOfSlime m = Reg.MOTHER_OF_SLIME.get().create(level);
        if (m == null) return null;
        BlockPos hall = new BlockPos(cradle.getX(), cradle.getY() - 2, cradle.getZ() - THRONE_Z);
        m.setArena(hall, cradle, BossMath.CHAMBER_LEASH);
        m.moveTo(cradle.getX() + 0.5, cradle.getY() - 1, cradle.getZ() + 3.5, 0f, 0f); // на нижней ступени трона
        m.scaleHealth(level);
        level.addFreshEntity(m);
        BossAnims.play(m, "rise");
        level.playSound(null, cradle, SoundEvents.WARDEN_EMERGE, SoundSource.HOSTILE, 1.2f, 1.4f);
        level.playSound(null, cradle, SoundEvents.SLIME_BLOCK_FALL, SoundSource.HOSTILE, 2f, 0.4f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ITEM_SLIME, cradle.getX() + 0.5, cradle.getY() + 1, cradle.getZ() + 0.5, 80, 1, 1, 1, 0.2);
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(hall).inflate(32))) {
            p.displayClientMessage(Component.translatable("message.arcanum.mother_wakes"), true);
            if (p instanceof ServerPlayer sp) arcanum.research.ResearchLogic.grant(sp, MotherOfSlime.RESEARCH);
        }
        return m;
    }
}
