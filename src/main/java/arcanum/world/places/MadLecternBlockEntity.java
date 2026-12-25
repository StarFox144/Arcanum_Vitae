package arcanum.world.places;

import arcanum.boss.MadMage;
import arcanum.core.Fx;
import arcanum.core.Reg;
import java.util.UUID;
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

/**
 * Пюпитр безумца (п. 4.140): помнит, какой маг вышел из его книги. Если маг пропал, не проиграв (мирная сложность, команда),
 * гримуар сам возвращается на место.
 */
public class MadLecternBlockEntity extends BlockEntity {
    private static final int CHECK = 40, MISSING = 5;
    @Nullable
    private UUID mage;
    private boolean beaten;
    private int missing;

    public MadLecternBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.MAD_LECTERN_BE.get(), pos, state);
    }

    public boolean mageAlive(ServerLevel level) {
        return mage != null && level.getEntity(mage) instanceof MadMage m && m.isAlive();
    }

    public boolean beaten() {
        return beaten;
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, MadLecternBlockEntity be) {
        if (be.beaten || !(level instanceof ServerLevel server) || level.getGameTime() % CHECK != 0) return;
        be.missing = be.mageAlive(server) ? 0 : be.missing + 1; // существа чанка грузятся позже блоков — ждём несколько проверок
        if (be.missing >= MISSING) be.bind(server);
    }

    /** Разбудить мага; {@code null}, если он уже здесь. */
    @Nullable
    public MadMage wake(ServerLevel level) {
        if (mageAlive(level)) return null;
        MadMage m = Reg.MAD_MAGE.get().create(level);
        if (m == null) return null;
        Vec3 at = Vec3.atBottomCenterOf(worldPosition).add(0, MadMage.REST, 0);
        m.moveTo(at.x, at.y, at.z, 180f, 0f);
        m.setArena(worldPosition, worldPosition);
        level.addFreshEntity(m);
        m.arise();
        mage = m.getUUID();
        beaten = false;
        missing = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(MadLecternBlock.BOOK, false));
        setChanged();
        for (Player p : level.players())
            if (p.distanceToSqr(at) < 40 * 40) p.displayClientMessage(Component.translatable("message.arcanum.lectern.wakes"), true);
        return m;
    }

    /** Маг повержен — пюпитр пуст, пока на него не положат новую книгу. */
    public void defeated() {
        mage = null;
        beaten = true;
        setChanged();
    }

    /** Книга снова на пюпитре. */
    public boolean bind(ServerLevel level) {
        if (mageAlive(level)) return false;
        mage = null;
        beaten = false;
        missing = 0;
        level.setBlockAndUpdate(worldPosition, getBlockState().setValue(MadLecternBlock.BOOK, true));
        setChanged();
        Fx.send(level, Fx.Kind.BLOCK, Vec3.atCenterOf(worldPosition).add(0, 0.7, 0), new Vec3(0, 1, 0), MadMage.VIOLET, 1f);
        level.playSound(null, worldPosition, Reg.sfx("block.mad_lectern.bind"), SoundSource.BLOCKS, 1.2f, 1f);
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (mage != null) tag.putUUID("Mage", mage);
        tag.putBoolean("Beaten", beaten);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        mage = tag.hasUUID("Mage") ? tag.getUUID("Mage") : null;
        beaten = tag.getBoolean("Beaten");
    }
}
