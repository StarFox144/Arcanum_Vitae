package arcanum.hive;

import arcanum.boss.HiveQueen;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Королевская сота (п. 4.125): помнит, чья Королева из неё вышла. Если Королева пропала, не проиграв (мирная сложность, команда),
 * сота сама запечатывается снова.
 */
public class RoyalCellBlockEntity extends BlockEntity {
    private static final int CHECK = 40, MISSING = 5;
    @Nullable
    private UUID queen;
    private boolean beaten;
    private int missing;

    public RoyalCellBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ROYAL_CELL_BE.get(), pos, state);
    }

    public boolean queenAlive(ServerLevel level) {
        return queen != null && level.getEntity(queen) instanceof HiveQueen q && q.isAlive();
    }

    public boolean beaten() {
        return beaten;
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, RoyalCellBlockEntity be) {
        if (be.beaten || !(level instanceof ServerLevel server) || level.getGameTime() % CHECK != 0) return;
        be.missing = be.queenAlive(server) ? 0 : be.missing + 1; // существа чанка грузятся позже блоков — ждём несколько проверок
        if (be.missing >= MISSING) be.seal(server);
    }

    /** Разбудить Королеву; {@code null}, если она уже здесь. */
    @Nullable
    public HiveQueen wake(ServerLevel level) {
        if (queenAlive(level)) return null;
        HiveQueen q = Reg.HIVE_QUEEN.get().create(level);
        if (q == null) return null;
        BlockPos at = worldPosition.above();
        q.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180f, 0f);
        q.setArena(at, worldPosition);
        level.addFreshEntity(q);
        q.arise();
        queen = q.getUUID();
        beaten = false;
        missing = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(RoyalCellBlock.SEALED, false));
        setChanged();
        for (Player p : level.players())
            if (p.distanceToSqr(Vec3.atCenterOf(at)) < 40 * 40) p.displayClientMessage(Component.translatable("message.arcanum.cell.wakes"), true);
        return q;
    }

    /** Королева повержена — сота пуста, пока её не запечатают. */
    public void defeated() {
        queen = null;
        beaten = true;
        setChanged();
    }

    /** Запечатать пустую соту. */
    public boolean seal(ServerLevel level) {
        if (queenAlive(level)) return false;
        queen = null;
        beaten = false;
        missing = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(RoyalCellBlock.SEALED, true));
        setChanged();
        Fx.send(level, Fx.Kind.BLOCK, Vec3.atCenterOf(worldPosition).add(0, 0.7, 0), new Vec3(0, 1, 0), HiveQueen.HONEY, 1f);
        level.playSound(null, worldPosition, Reg.sfx("block.royal_cell.seal"), SoundSource.BLOCKS, 1.2f, 1f);
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (queen != null) tag.putUUID("Queen", queen);
        tag.putBoolean("Beaten", beaten);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        queen = tag.hasUUID("Queen") ? tag.getUUID("Queen") : null;
        beaten = tag.getBoolean("Beaten");
    }
}
