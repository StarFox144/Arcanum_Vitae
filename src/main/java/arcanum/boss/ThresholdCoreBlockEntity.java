package arcanum.boss;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Ядро Порога в центре арены: когда рядом (12 блоков) появляется игрок в выживании, будит Стража Порога; пока Страж
 * жив, второго не будит. После победы засыпает (DORMANT) — разбудить снова можно Оком Края.
 */
public class ThresholdCoreBlockEntity extends BlockEntity {
    public static final double WAKE_RADIUS = 12;
    @Nullable
    private UUID guardian;

    public ThresholdCoreBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.THRESHOLD_CORE_BE.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ThresholdCoreBlockEntity be) {
        if (level.getGameTime() % 20 != Math.floorMod(pos.asLong(), 20) || !(level instanceof ServerLevel server)) return;
        if (state.getValue(ThresholdCoreBlock.DORMANT)) return;
        if (be.guardianAlive(server)) return;
        Player near = level.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, WAKE_RADIUS,
                p -> !p.isSpectator() && !((Player) p).isCreative());
        if (near == null) return;
        ThresholdGuardian g = be.summon(server);
        if (g != null) g.arise(); // п. 4.118: собирается из камней у них на глазах
    }

    public boolean guardianAlive(ServerLevel level) {
        return guardian != null && level.getEntity(guardian) instanceof ThresholdGuardian g && g.isAlive();
    }

    @Nullable
    public ThresholdGuardian summon(ServerLevel level) {
        ThresholdGuardian g = Reg.THRESHOLD_GUARDIAN.get().create(level);
        if (g == null) return null;
        BlockPos at = worldPosition.above();
        g.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        g.setHome(at, worldPosition);
        level.addFreshEntity(g);
        guardian = g.getUUID();
        setChanged();
        level.playSound(null, worldPosition, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE, 1.4f, 0.6f);
        for (Player p : level.players()) {
            if (p.distanceToSqr(at.getCenter()) < 48 * 48) p.displayClientMessage(Component.translatable("message.arcanum.guardian_wakes"), true);
        }
        return g;
    }

    /** Страж повержен — ядро засыпает. */
    public void defeated() {
        guardian = null;
        setChanged();
        if (level != null) level.setBlockAndUpdate(worldPosition, getBlockState().setValue(ThresholdCoreBlock.DORMANT, true));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (guardian != null) tag.putUUID("Guardian", guardian);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        guardian = tag.hasUUID("Guardian") ? tag.getUUID("Guardian") : null;
    }
}
