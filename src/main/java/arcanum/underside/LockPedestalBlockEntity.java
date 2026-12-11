package arcanum.underside;

import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.essence.logic.EssenceTree;
import arcanum.underside.logic.LockMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Пьедестал «Эссенциального замка» (18.4): номер в цепи (0–2), общее зерно замка и кристалл. Требование крайних
 * пьедесталов считается из зерна по дереву эссенций мира ({@link LockMath#chain}) — так оно совпадает у всех трёх.
 * Последний вставленный кристалл проверяет цепь: замкнулась — кристаллы впитываются, хранилище открывается; нет —
 * кристаллы выпадают, а вставившего бьёт откатом.
 */
public class LockPedestalBlockEntity extends BlockEntity {
    public static final float BACKLASH = 2f;
    private int index;
    private long seed;
    private boolean solved;
    private ItemStack item = ItemStack.EMPTY;

    public LockPedestalBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.LOCK_PEDESTAL_BE.get(), pos, state);
    }

    public void setup(int index, long seed) {
        this.index = index;
        this.seed = seed;
        setChanged();
    }

    public int index() {
        return index;
    }

    public long seed() {
        return seed;
    }

    public boolean solved() {
        return solved;
    }

    public ItemStack item() {
        return item;
    }

    @Nullable
    public String essence() {
        ResourceLocation id = item.isEmpty() ? null : EssenceCrystalItem.essenceOf(item);
        return id == null ? null : id.toString();
    }

    /** Концы цепи {A, C} для этого замка; null, если эссенций в мире нет. */
    @Nullable
    public String[] required() {
        if (level == null) return null;
        return LockMath.chain(Essences.tree(level.registryAccess()), seed);
    }

    /** Подпись требования для игрока. */
    public Component requirement() {
        String[] r = required();
        if (r == null) return Component.translatable("message.arcanum.lock_broken");
        return switch (index) {
            case 0 -> Component.translatable("message.arcanum.lock_wants", Essences.name(ResourceLocation.parse(r[0])));
            case 2 -> Component.translatable("message.arcanum.lock_wants", Essences.name(ResourceLocation.parse(r[1])));
            default -> Component.translatable("message.arcanum.lock_wants_link", Essences.name(ResourceLocation.parse(r[0])),
                    Essences.name(ResourceLocation.parse(r[1])));
        };
    }

    /** Вставить один кристалл; true — вставлен. */
    public boolean insert(ServerLevel level, ServerPlayer player, ItemStack held) {
        if (solved || !item.isEmpty() || !(held.getItem() instanceof EssenceCrystalItem) || EssenceCrystalItem.essenceOf(held) == null) return false;
        item = held.copyWithCount(1);
        if (!player.getAbilities().instabuild) held.shrink(1);
        changed();
        level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.BLOCKS, 1f, 1f);
        check(level, player);
        return true;
    }

    /** Забрать кристалл обратно. */
    public ItemStack take() {
        ItemStack out = item;
        item = ItemStack.EMPTY;
        changed();
        return out;
    }

    /** Три пьедестала замка в этой комнате (чанке) по номерам; null, если не все на месте. */
    @Nullable
    public LockPedestalBlockEntity[] group(ServerLevel level) {
        LockPedestalBlockEntity[] out = new LockPedestalBlockEntity[3];
        int x0 = worldPosition.getX() & ~15, z0 = worldPosition.getZ() & ~15;
        for (BlockPos p : BlockPos.betweenClosed(x0, worldPosition.getY(), z0, x0 + 15, worldPosition.getY(), z0 + 15)) {
            if (level.getBlockEntity(p) instanceof LockPedestalBlockEntity be && be.seed == seed && be.index >= 0 && be.index < 3) out[be.index] = be;
        }
        for (LockPedestalBlockEntity be : out) if (be == null) return null;
        return out;
    }

    /** Все три заполнены — проверить цепь. Возвращает true, если замок открылся. */
    public boolean check(ServerLevel level, @Nullable ServerPlayer player) {
        LockPedestalBlockEntity[] g = group(level);
        if (g == null) return false;
        for (LockPedestalBlockEntity be : g) if (be.item.isEmpty()) return false;
        EssenceTree tree = Essences.tree(level.registryAccess());
        if (LockMath.solved(tree, required(), g[0].essence(), g[1].essence(), g[2].essence())) {
            for (LockPedestalBlockEntity be : g) {
                be.item = ItemStack.EMPTY;
                be.solved = true;
                be.changed();
                level.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), be.worldPosition.getX() + 0.5, be.worldPosition.getY() + 1.3, be.worldPosition.getZ() + 0.5,
                        30, 0.3, 0.4, 0.3, 0.5);
            }
            level.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.lock_pedestal.solve"), SoundSource.BLOCKS, 1.5f, 0.8f);
            Labyrinths.openVault(level, worldPosition);
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(worldPosition.getCenter()) < 24 * 24) arcanum.research.ResearchLogic.grant(p, Labyrinths.PUZZLES_RESEARCH);
            }
            return true;
        }
        for (LockPedestalBlockEntity be : g) {
            ItemStack out = be.take();
            Containers.dropItemStack(level, be.worldPosition.getX() + 0.5, be.worldPosition.getY() + 1.2, be.worldPosition.getZ() + 0.5, out);
        }
        level.playSound(null, worldPosition, SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.BLOCKS, 1f, 0.6f);
        if (player != null) {
            player.hurt(level.damageSources().magic(), BACKLASH);
            player.displayClientMessage(Component.translatable("message.arcanum.lock_rejects"), true);
        }
        return false;
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Index", index);
        tag.putLong("Seed", seed);
        tag.putBoolean("Solved", solved);
        if (!item.isEmpty()) tag.put("Item", item.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        index = tag.getInt("Index");
        seed = tag.getLong("Seed");
        solved = tag.getBoolean("Solved");
        item = tag.contains("Item") ? ItemStack.parseOptional(registries, tag.getCompound("Item")) : ItemStack.EMPTY;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        CompoundTag tag = pkt.getTag();
        item = tag.contains("Item") ? ItemStack.parseOptional(registries, tag.getCompound("Item")) : ItemStack.EMPTY;
        solved = tag.getBoolean("Solved");
    }
}
