package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongPredicate;

/**
 * Лабиринты Изнанки (18.2–18.3): поиск свободного лабиринта для Ключа, вход, Сундук потерь при смерти,
 * запрет обходить стены хорусом.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Labyrinths {
    private Labyrinths() {}

    public static final ResourceKey<Structure> STRUCTURE = ResourceKey.create(Registries.STRUCTURE, ArcanumMod.rl("labyrinth"));
    public static final ResourceKey<StructureSet> SET = ResourceKey.create(Registries.STRUCTURE_SET, ArcanumMod.rl("labyrinths"));
    /** Ищем в квадрате 2×24+1 регионов размещения (по 16 чанков) — около 6 км во все стороны. */
    public static final int SEARCH_REGIONS = 24;
    public static final int MAX_LOSS_CHESTS = 4;
    public static final net.minecraft.resources.ResourceLocation PUZZLES_RESEARCH = ArcanumMod.rl("underside/labyrinth_puzzles");

    // ---------- Хранилище головоломки ----------

    /**
     * Открыть хранилище комнаты-головоломки (18.4): убрать Печати хранилища в чанке комнаты на высоте ±3 от решённого
     * пьедестала или Светоча. Возвращает, сколько печатей снято.
     */
    public static int openVault(ServerLevel level, BlockPos solvedAt) {
        int x0 = solvedAt.getX() & ~15, z0 = solvedAt.getZ() & ~15;
        int opened = 0;
        for (BlockPos p : BlockPos.betweenClosed(x0, solvedAt.getY() - 1, z0, x0 + 15, solvedAt.getY() + 3, z0 + 15)) {
            if (!level.getBlockState(p).is(Reg.VAULT_SEAL.get())) continue;
            level.removeBlock(p, false);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 20, 0.3, 0.3, 0.3, 0.05);
            opened++;
        }
        if (opened > 0) level.playSound(null, solvedAt, net.minecraft.sounds.SoundEvents.IRON_DOOR_OPEN, net.minecraft.sounds.SoundSource.BLOCKS, 1.5f, 0.5f);
        return opened;
    }

    // ---------- Поиск ----------

    @Nullable
    public static RandomSpreadStructurePlacement placement(ServerLevel level) {
        var set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).getHolder(SET);
        return set.isPresent() && set.get().value().placement() instanceof RandomSpreadStructurePlacement p ? p : null;
    }

    /** Ближайший к (x, z) лабиринт, для которого free — истина; чанк его начала. */
    public static Optional<ChunkPos> locate(ChunkGeneratorStructureState state, RandomSpreadStructurePlacement placement,
                                            int blockX, int blockZ, LongPredicate free) {
        int rx = Math.floorDiv(blockX >> 4, placement.spacing());
        int rz = Math.floorDiv(blockZ >> 4, placement.spacing());
        for (int[] r : LabyrinthMath.regionsByDistance(rx, rz, SEARCH_REGIONS)) {
            ChunkPos c = placement.getPotentialStructureChunk(state.getLevelSeed(), r[0], r[1]);
            if (!placement.isStructureChunk(state, c.x, c.z)) continue;
            if (free.test(c.toLong())) return Optional.of(c);
        }
        return Optional.empty();
    }

    /** Ближайший незанятый лабиринт в Изнанке. */
    public static Optional<ChunkPos> locateFree(ServerLevel under, int blockX, int blockZ) {
        RandomSpreadStructurePlacement p = placement(under);
        if (p == null) return Optional.empty();
        LabyrinthData data = LabyrinthData.get(under.getServer());
        return locate(under.getChunkSource().getGeneratorState(), p, blockX, blockZ, start -> !data.claimed(start));
    }

    /** Точка прибытия во входной комнате лабиринта с началом в start. */
    public static BlockPos entrance(long worldSeed, long start) {
        ChunkPos c = new ChunkPos(start);
        LabyrinthLayout layout = LabyrinthLayout.generate(LabyrinthMath.layoutSeed(worldSeed, c.x, c.z));
        int[] p = LabyrinthMath.entrance(c.x, c.z, layout.entrance());
        return new BlockPos(p[0], p[1], p[2]);
    }

    public static long seed(ServerLevel level) {
        return level.getChunkSource().getGeneratorState().getLevelSeed();
    }

    // ---------- Сундук потерь ----------

    /**
     * Сложить вещи в Сундуки потерь у точки anchor: сначала в уже стоящие сундуки владельца, потом в новые на свободном
     * полу в 6 блоках (не ближе 2 к самой точке и не у Эфирного камня рамки). Возвращает то, что не поместилось.
     */
    public static List<ItemStack> storeLoss(ServerLevel level, BlockPos anchor, UUID owner, List<ItemStack> stacks) {
        List<ItemStack> rest = new ArrayList<>(stacks);
        rest.removeIf(ItemStack::isEmpty);
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-6, -1, -6), anchor.offset(6, 1, 6))) spots.add(p.immutable());
        spots.sort(Comparator.comparingDouble((BlockPos p) -> p.distSqr(anchor)).thenComparingLong(BlockPos::asLong));
        for (BlockPos p : spots) {
            if (rest.isEmpty()) return rest;
            if (level.getBlockEntity(p) instanceof LossChestBlockEntity chest && owner.equals(chest.owner()) && chest.freeSlots() > 0) {
                rest = chest.add(rest);
            }
        }
        int placed = 0;
        for (BlockPos p : spots) {
            if (rest.isEmpty() || placed >= MAX_LOSS_CHESTS) break;
            if (!freeSpot(level, p, anchor)) continue;
            level.setBlockAndUpdate(p, Reg.LOSS_CHEST.get().defaultBlockState());
            if (!(level.getBlockEntity(p) instanceof LossChestBlockEntity chest)) continue;
            chest.setOwner(owner);
            rest = chest.add(rest);
            placed++;
        }
        return rest;
    }

    private static boolean freeSpot(ServerLevel level, BlockPos p, BlockPos anchor) {
        if (p.distSqr(anchor) < 4 || !level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir()) return false;
        if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) return false;
        for (Direction d : Direction.values()) {
            var s = level.getBlockState(p.relative(d));
            if (s.is(Reg.ETHER_STONE.get()) || s.is(Reg.UNDERSIDE_PORTAL.get())) return false;
        }
        return true;
    }

    /** Смерть в Изнанке: вещи — в Сундук потерь у входа, которым игрок пришёл (а не в пустоту). */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !Underside.is(player.level()) || event.getDrops().isEmpty()) return;
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        ServerLevel level = player.serverLevel();
        BlockPos anchor = player.blockPosition();
        if (player.hasData(Reg.UNDERSIDE_ANCHOR.get())) {
            GlobalPos a = player.getData(Reg.UNDERSIDE_ANCHOR.get());
            if (a.dimension() == level.dimension()) anchor = a.pos();
        }
        if (anchor.getY() < level.getMinBuildHeight() + 1) anchor = new BlockPos(anchor.getX(), Underside.FLOATING_Y, anchor.getZ());
        // Ключ Изнанки остаётся при игроке: без него до Сундука потерь не добраться.
        List<ItemStack> keys = new ArrayList<>();
        event.getDrops().removeIf(e -> {
            if (!e.getItem().is(Reg.UNDERSIDE_KEY.get())) return false;
            keys.add(e.getItem().copy());
            return true;
        });
        if (!keys.isEmpty()) player.setData(Reg.UNDERSIDE_KEPT.get(), keys);
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemEntity e : event.getDrops()) stacks.add(e.getItem());
        if (stacks.isEmpty()) return;
        List<ItemStack> rest = storeLoss(level, anchor, player.getUUID(), stacks);
        if (rest.size() == stacks.size()) return;
        event.getDrops().removeIf(e -> !rest.contains(e.getItem()));
        player.sendSystemMessage(Component.translatable("message.arcanum.loss_chest_stored", anchor.getX(), anchor.getY(), anchor.getZ()));
    }

    /** Сохранённые при смерти Ключи — обратно в инвентарь. */
    @SubscribeEvent
    static void onRespawn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.hasData(Reg.UNDERSIDE_KEPT.get())) return;
        for (ItemStack key : player.getData(Reg.UNDERSIDE_KEPT.get())) {
            if (!player.getInventory().add(key.copy())) player.drop(key.copy(), false);
        }
        player.removeData(Reg.UNDERSIDE_KEPT.get());
    }

    /** Хорус переносит сквозь стены — внутри лабиринта он не работает (18.3: данжи не обойти). */
    @SubscribeEvent
    static void onChorus(EntityTeleportEvent.ChorusFruit event) {
        if (!(event.getEntityLiving().level() instanceof ServerLevel level) || !Underside.is(level)) return;
        if (insideLabyrinth(level, event.getEntityLiving().blockPosition())) event.setCanceled(true);
    }

    public static boolean insideLabyrinth(ServerLevel level, BlockPos pos) {
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolder(STRUCTURE);
        return holder.isPresent() && level.structureManager().getStructureWithPieceAt(pos, holder.get().value()).isValid();
    }
}
