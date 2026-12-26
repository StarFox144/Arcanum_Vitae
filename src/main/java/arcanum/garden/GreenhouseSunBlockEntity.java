package arcanum.garden;

import arcanum.aura.ChunkAura;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.garden.logic.RoomScan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Обходит комнату раз в пять секунд; пока она закрыта и крыша стеклянная, растения в ней растут вдвое быстрее. */
public class GreenhouseSunBlockEntity extends BlockEntity {
    private static final Map<ResourceKey<Level>, Map<BlockPos, Set<Integer>>> ROOMS = new ConcurrentHashMap<>();
    private static final int RESCAN = 100;

    private RoomScan.Room room = new RoomScan.Room(RoomScan.Verdict.OPEN, Set.of(), 0);
    private int[] cells = {};
    private boolean scanned;

    public GreenhouseSunBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.GREENHOUSE_SUN_BE.get(), pos, state);
    }

    public RoomScan.Room room() {
        return room;
    }

    /** Стоит ли место в чьей-то теплице. */
    public static boolean covers(Level level, BlockPos pos) {
        Map<BlockPos, Set<Integer>> map = ROOMS.get(level.dimension());
        if (map == null) return false;
        for (var e : map.entrySet()) {
            BlockPos d = pos.subtract(e.getKey());
            if (Math.abs(d.getX()) < 500 && Math.abs(d.getY()) < 500 && Math.abs(d.getZ()) < 500 && e.getValue().contains(RoomScan.pack(d.getX(), d.getY(), d.getZ()))) return true;
        }
        return false;
    }

    private static RoomScan.Cell cell(Level level, BlockPos p) {
        if (!level.isLoaded(p)) return RoomScan.Cell.OPEN;
        BlockState s = level.getBlockState(p);
        if (s.isAir()) return RoomScan.Cell.OPEN;
        Block b = s.getBlock();
        if (s.is(Tags.Blocks.GLASS_BLOCKS) || s.is(Tags.Blocks.GLASS_PANES) || b instanceof IronBarsBlock) return RoomScan.Cell.GLASS;
        boolean wall = s.isCollisionShapeFullBlock(level, p) || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof SlabBlock || b instanceof StairBlock || s.is(BlockTags.LEAVES);
        return wall ? RoomScan.Cell.WALL : RoomScan.Cell.OPEN;
    }

    void scan() {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        room = RoomScan.scan((x, y, z) -> cell(level, p.setWithOffset(worldPosition, x, y, z)));
        boolean fine = room.verdict() == RoomScan.Verdict.FINE;
        cells = fine ? room.air().stream().mapToInt(Integer::intValue).toArray() : new int[0];
        Map<BlockPos, Set<Integer>> map = ROOMS.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>());
        if (fine) map.put(worldPosition.immutable(), room.air());
        else map.remove(worldPosition);
        BlockState s = getBlockState();
        if (s.getValue(GreenhouseSunBlock.LIT) != fine) {
            level.setBlock(worldPosition, s.setValue(GreenhouseSunBlock.LIT, fine), Block.UPDATE_ALL);
            if (scanned || fine) level.playSound(null, worldPosition, Reg.sfx(fine ? "block.greenhouse_sun.light" : "block.greenhouse_sun.fade"), SoundSource.BLOCKS, 1f, 1f);
        }
        if (fine && !scanned) for (Player pl : level.players()) if (pl instanceof ServerPlayer sp && sp.distanceToSqr(worldPosition.getCenter()) < 12 * 12) Milestones.award(sp, "greenhouse");
        scanned = true;
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, GreenhouseSunBlockEntity be) {
        long beat = level.getGameTime() + Math.floorMod(pos.asLong(), RESCAN);
        if (!be.scanned || beat % RESCAN == 0) be.scan();
        if (beat % 20 == 0 && be.cells.length > 0) be.warm((ServerLevel) level, level.random);
    }

    /** Ещё столько же случайных тактов, сколько комната получает и так, — обычным растениям; эссенцвет считает теплицу сам. */
    private void warm(ServerLevel level, RandomSource r) {
        if (ChunkAura.get(level, worldPosition).ether() < Garden.RESERVE) return;
        double want = cells.length * 3 * 20 / 4096.0;
        int n = (int) want + (r.nextDouble() < want - (int) want ? 1 : 0);
        for (int i = 0; i < n; i++) {
            int[] c = RoomScan.unpack(cells[r.nextInt(cells.length)]);
            BlockPos p = worldPosition.offset(c[0], c[1], c[2]);
            BlockState s = level.getBlockState(p);
            if (!s.isRandomlyTicking() || !(s.getBlock() instanceof BonemealableBlock) || s.getBlock() instanceof EssenceFlowerBlock) continue;
            s.randomTick(level, p, r);
        }
    }

    void describe(Player player) {
        scan();
        Component text = switch (room.verdict()) {
            case FINE -> Component.translatable("message.arcanum.greenhouse.fine", room.air().size(), Math.round(room.glass() * 100)).withStyle(ChatFormatting.GREEN);
            case DARK -> Component.translatable("message.arcanum.greenhouse.dark", Math.round(room.glass() * 100), Math.round(RoomScan.GLASS * 100)).withStyle(ChatFormatting.GOLD);
            case OPEN -> Component.translatable("message.arcanum.greenhouse.open", RoomScan.MAX).withStyle(ChatFormatting.GOLD);
            case SMALL -> Component.translatable("message.arcanum.greenhouse.small", RoomScan.MIN).withStyle(ChatFormatting.GOLD);
        };
        player.displayClientMessage(text, true);
    }

    static void clientTick(Level level, BlockPos pos, BlockState state, GreenhouseSunBlockEntity be) {
        if (state.getValue(GreenhouseSunBlock.LIT)) arcanum.client.GardenFx.sun(level, pos);
    }

    private void forget() {
        if (level == null || level.isClientSide) return;
        Map<BlockPos, Set<Integer>> map = ROOMS.get(level.dimension());
        if (map != null) map.remove(worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        forget();
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        forget();
    }
}
