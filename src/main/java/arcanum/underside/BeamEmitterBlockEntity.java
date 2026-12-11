package arcanum.underside;

import arcanum.core.Reg;
import arcanum.underside.logic.MirrorMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Светоч: раз в полсекунды ведёт луч по клеткам своей комнаты (чанка). Воздух и всё без коллизии луч пропускает,
 * призма поворачивает, о прочее он гаснет. Дошёл до Приёмника — зал решён: Приёмник горит, хранилище открывается.
 */
public class BeamEmitterBlockEntity extends BlockEntity {
    public static final int PERIOD = 10;
    private static final DustParticleOptions BEAM = new DustParticleOptions(new Vector3f(1f, 0.92f, 0.6f), 1.0f);
    private boolean solved;

    public BeamEmitterBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.BEAM_EMITTER_BE.get(), pos, state);
    }

    public boolean solved() {
        return solved;
    }

    /** Путь луча: клетки, по которым он прошёл, и Приёмник, если дошёл (иначе null). */
    public record Beam(List<BlockPos> cells, @Nullable BlockPos receiver) {}

    public static int dirIndex(Direction d) {
        return switch (d) {
            case EAST -> 0;
            case SOUTH -> 1;
            case WEST -> 2;
            default -> 3;
        };
    }

    public static Direction dirOf(int i) {
        return switch (i) {
            case 0 -> Direction.EAST;
            case 1 -> Direction.SOUTH;
            case 2 -> Direction.WEST;
            default -> Direction.NORTH;
        };
    }

    public static Beam trace(Level level, BlockPos emitter, Direction facing) {
        int cx = emitter.getX() >> 4, cz = emitter.getZ() >> 4;
        List<BlockPos> cells = new ArrayList<>();
        BlockPos p = emitter;
        int dir = dirIndex(facing);
        for (int step = 0; step < 96; step++) {
            p = p.relative(dirOf(dir));
            if (p.getX() >> 4 != cx || p.getZ() >> 4 != cz) break;
            BlockState s = level.getBlockState(p);
            if (s.is(Reg.BEAM_RECEIVER.get())) return new Beam(cells, p);
            cells.add(p);
            if (s.is(Reg.MIRROR.get())) {
                dir = MirrorMath.reflect(dir, s.getValue(MirrorBlock.SLASH));
                continue;
            }
            if (!s.getCollisionShape(level, p).isEmpty()) {
                cells.remove(cells.size() - 1);
                break;
            }
        }
        return new Beam(cells, null);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, BeamEmitterBlockEntity be) {
        if (!(level instanceof ServerLevel server) || level.getGameTime() % PERIOD != Math.floorMod(pos.asLong(), PERIOD)) return;
        if (server.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 24, false) == null) return;
        be.shine(server, state);
    }

    /** Один проход луча: частицы и проверка Приёмника. Возвращает true, если луч дошёл. */
    public boolean shine(ServerLevel level, BlockState state) {
        Beam beam = trace(level, worldPosition, state.getValue(BeamEmitterBlock.FACING));
        for (BlockPos c : beam.cells()) {
            level.sendParticles(BEAM, c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5, 2, 0.15, 0.05, 0.15, 0);
        }
        if (beam.receiver() == null) return false;
        if (!solved) {
            solved = true;
            setChanged();
            BlockState r = level.getBlockState(beam.receiver());
            level.setBlockAndUpdate(beam.receiver(), r.setValue(BeamReceiverBlock.LIT, true));
            level.playSound(null, beam.receiver(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.5f, 1.2f);
            Labyrinths.openVault(level, worldPosition);
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(worldPosition.getCenter()) < 24 * 24) arcanum.research.ResearchLogic.grant(p, Labyrinths.PUZZLES_RESEARCH);
            }
        }
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Solved", solved);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        solved = tag.getBoolean("Solved");
    }
}
