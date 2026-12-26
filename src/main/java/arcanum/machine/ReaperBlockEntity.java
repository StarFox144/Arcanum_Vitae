package arcanum.machine;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.garden.EssenceFlowerBlock;
import arcanum.garden.EssenceFlowerBlockEntity;
import arcanum.garden.Garden;
import arcanum.machine.logic.ReaperMath;
import arcanum.machine.logic.RigMath;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Рунный жнец (п. 4.143): три летающих серпа обходят поле 11 на 11. Спелое срезают и тут же высаживают заново, пустые грядки
 * засевают семенами из гнёзд. Урожай складывается в лоток.
 */
public class ReaperBlockEntity extends MachineBlockEntity {
    private static final GameProfile REAPER = new GameProfile(UUID.nameUUIDFromBytes("arcanum:rune_reaper".getBytes(StandardCharsets.UTF_8)), "[Arcanum]");

    /** Что взять с растения и чем оно станет. */
    private record Cut(List<ItemStack> out, BlockState after, float ether) {}

    @Nullable
    private BlockPos target;
    private boolean sowing;
    /** С какой клетки продолжать обход: серпы идут по полю, а не возвращаются к ближней грядке. */
    private int cursor = ReaperMath.FIRST;
    /** Который серп летит. */
    private int turn;
    private final Set<BlockPos> refused = new HashSet<>();
    private long forgive;

    public ReaperBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.RUNE_REAPER_BE.get(), MachineKind.REAPER, pos, state);
    }

    @Nullable
    public BlockPos target() {
        return target;
    }

    public boolean sowing() {
        return sowing;
    }

    public int turn() {
        return turn;
    }

    @Override
    public Component line() {
        if (!working() || target == null) return status() == Status.IDLE ? Component.translatable("gui.arcanum.machine.field_rest") : super.line();
        return Component.translatable(sowing ? "gui.arcanum.machine.sowing" : helped() ? "gui.arcanum.machine.reaping_fast" : "gui.arcanum.machine.reaping");
    }

    /** Середина машины: от неё считается поле. */
    public BlockPos centre() {
        return MachineKind.cell(worldPosition, facing(), 0, 0, 1);
    }

    // ---------- семена ----------

    @Override
    public boolean accepts(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && seed(b.getBlock());
    }

    private static boolean seed(Block b) {
        return b instanceof EssenceFlowerBlock || b instanceof CropBlock || b instanceof StemBlock || b instanceof NetherWartBlock;
    }

    /** Каким встанет посев из этого семени; null — здесь ему не расти. */
    @Nullable
    private BlockState sown(ItemStack stack, BlockPos at) {
        if (!(stack.getItem() instanceof BlockItem b)) return null;
        var essence = stack.get(Reg.ESSENCE_COMPONENT.get());
        BlockState s = b.getBlock() instanceof EssenceFlowerBlock ? essence == null ? null : EssenceFlowerBlock.shaped(level, essence) : b.getBlock().defaultBlockState();
        return s != null && s.canSurvive(level, at) ? s : null;
    }

    // ---------- жатва ----------

    /** Готово ли растение; null — рано или не наше. */
    @Nullable
    private Cut cut(ServerLevel server, BlockPos p, BlockState s) {
        Block b = s.getBlock();
        if (b instanceof EssenceFlowerBlock) {
            EssenceFlowerBlockEntity be = Garden.flower(level, p);
            return be == null || !Garden.ripe(s) ? null : new Cut(List.of(Garden.crystals(be, level.random)), s, ReaperMath.FLOWER_ETHER);
        }
        if (b instanceof CropBlock c) return c.isMaxAge(s) ? replant(server, p, s, c.getStateForAge(0)) : null;
        if (b instanceof NetherWartBlock) return s.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE ? replant(server, p, s, b.defaultBlockState()) : null;
        if (b instanceof CocoaBlock) return s.getValue(CocoaBlock.AGE) >= CocoaBlock.MAX_AGE ? replant(server, p, s, s.setValue(CocoaBlock.AGE, 0)) : null;
        if (b instanceof SweetBerryBushBlock) return s.getValue(SweetBerryBushBlock.AGE) >= SweetBerryBushBlock.MAX_AGE
                ? new Cut(List.of(new ItemStack(net.minecraft.world.item.Items.SWEET_BERRIES, 2 + level.random.nextInt(2))), s.setValue(SweetBerryBushBlock.AGE, 1), ReaperMath.CROP_ETHER) : null;
        if ((s.is(Blocks.MELON) || s.is(Blocks.PUMPKIN)) && stem(p)) return new Cut(drops(server, p, s), Blocks.AIR.defaultBlockState(), ReaperMath.CROP_ETHER);
        if ((b instanceof SugarCaneBlock || b instanceof CactusBlock || b instanceof BambooStalkBlock) && level.getBlockState(p.below()).is(b) && !level.getBlockState(p.below(2)).is(b))
            return new Cut(drops(server, p, s), Blocks.AIR.defaultBlockState(), ReaperMath.CROP_ETHER);
        return null;
    }

    private boolean stem(BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = level.getBlockState(p.relative(d));
            if (n.getBlock() instanceof AttachedStemBlock && n.getValue(AttachedStemBlock.FACING) == d.getOpposite()) return true;
        }
        return false;
    }

    private List<ItemStack> drops(ServerLevel server, BlockPos p, BlockState s) {
        return new ArrayList<>(Block.getDrops(s, server, p, level.getBlockEntity(p)));
    }

    /** Урожай за вычетом одного семени: оно остаётся в земле. */
    private Cut replant(ServerLevel server, BlockPos p, BlockState s, BlockState after) {
        List<ItemStack> out = drops(server, p, s);
        for (ItemStack i : out) if (i.getItem() instanceof BlockItem b && b.getBlock() == s.getBlock()) {
            i.shrink(1);
            break;
        }
        out.removeIf(ItemStack::isEmpty);
        return new Cut(out, after, ReaperMath.CROP_ETHER);
    }

    // ---------- обход поля ----------

    @Override
    protected Found find() {
        if (!(level instanceof ServerLevel server)) return Found.NOTHING;
        if (level.getGameTime() > forgive) {
            refused.clear();
            forgive = level.getGameTime() + 1200;
        }
        if (target != null) {
            Job again = job(server, target);
            Found f = again == null ? null : check(again);
            if (f != null && f.why() != Status.FULL) return f;
        }
        BlockPos mid = centre();
        Found stuck = null; // лоток забит одним урожаем — другой ещё может поместиться
        for (int i = 0, n = ReaperMath.CELLS - ReaperMath.FIRST; i < n; i++) {
            int c = ReaperMath.FIRST + (cursor - ReaperMath.FIRST + i) % n;
            int[] d = RigMath.cell(c);
            for (int y = 1; y >= -1; y--) {
                BlockPos p = mid.offset(d[0], y, d[1]);
                if (refused.contains(p) || !level.isLoaded(p)) continue;
                Job j = job(server, p);
                if (j == null) continue;
                Found f = check(j);
                if (f.why() == Status.FULL) {
                    if (stuck == null) stuck = f;
                    continue;
                }
                target = p;
                cursor = c;
                return f;
            }
        }
        target = null;
        return stuck == null ? Found.NOTHING : stuck;
    }

    /** Работа на этой клетке: срезать спелое или засеять пустое. */
    @Nullable
    private Job job(ServerLevel server, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.isAir()) {
            for (int i = 0; i < input.getSlots(); i++) {
                ItemStack seed = input.getStackInSlot(i);
                if (seed.isEmpty() || sown(seed, p) == null) continue;
                int[] take = new int[input.getSlots()];
                take[i] = 1;
                sowing = true;
                return new Job("sow " + p.toShortString(), take, List.of(), List.of(), 1, ReaperMath.SOW_ETHER, ReaperMath.SOW_TICKS, EssenceList.EMPTY, 0);
            }
            return null;
        }
        Cut c = cut(server, p, s);
        if (c == null) return null;
        sowing = false;
        return new Job("reap " + p.toShortString(), new int[0], c.out, List.of(), 1, c.ether, ReaperMath.REAP_TICKS, EssenceList.EMPTY, 0);
    }

    /** Семя, снятое с гнезда: к {@link #finished} его там уже может не быть. */
    private ItemStack seed = ItemStack.EMPTY;

    @Override
    protected boolean allowed(Job job) {
        if (!(level instanceof ServerLevel server) || target == null) return false;
        BlockState s = level.getBlockState(target);
        if (!s.isAir() && CommonHooks.fireBlockBreak(server, GameType.SURVIVAL, FakePlayerFactory.get(server, REAPER), target, s).isCanceled()) {
            refused.add(target);
            target = null;
            return false;
        }
        seed = ItemStack.EMPTY;
        for (int i = 0; i < job.take().length; i++) if (job.take()[i] > 0) seed = input.getStackInSlot(i).copyWithCount(1);
        return true;
    }

    @Override
    protected void finished(Job job) {
        if (!(level instanceof ServerLevel server) || target == null) return;
        BlockPos p = target;
        BlockState s = level.getBlockState(p);
        if (!seed.isEmpty()) {
            BlockState grown = sown(seed, p);
            if (grown != null) {
                if (grown.getBlock() instanceof EssenceFlowerBlock) Garden.plant(level, p, seed.get(Reg.ESSENCE_COMPONENT.get()), arcanum.garden.EssenceSeedItem.quality(seed));
                else level.setBlock(p, grown, Block.UPDATE_ALL);
                level.playSound(null, p, grown.getSoundType(level, p, null).getPlaceSound(), SoundSource.BLOCKS, 0.7f, 1f);
            }
        } else if (s.getBlock() instanceof EssenceFlowerBlock) Garden.reaped(server, p, s);
        else {
            Cut c = cut(server, p, s);
            if (c != null) {
                level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, p, Block.getId(s));
                level.setBlock(p, c.after, Block.UPDATE_ALL);
            }
        }
        seed = ItemStack.EMPTY;
        target = null;
        cursor = ReaperMath.FIRST + (cursor + 1 - ReaperMath.FIRST) % (ReaperMath.CELLS - ReaperMath.FIRST);
        turn = (turn + 1) % ReaperMath.SICKLES;
    }

    /** Семена можно бросить прямо в ларь у подножия. */
    @Override
    protected double[] mouth() {
        return new double[]{-14, 5, 2, 14, 20, 30};
    }

    /** Цель в пикселях модели, как у {@link #point}, только обратно: {x, y середины растения, z}. */
    public double[] aim() {
        Direction r = MachineKind.right(facing()), b = facing().getOpposite();
        int dx = target.getX() - worldPosition.getX(), dz = target.getZ() - worldPosition.getZ();
        return new double[]{16.0 * (dx * r.getStepX() + dz * r.getStepZ()), 16.0 * (target.getY() - worldPosition.getY()) + 6, 16.0 * (dx * b.getStepX() + dz * b.getStepZ())};
    }

    /** Поле целиком: иначе улетевшие серпы пропадали бы, когда сама машина за краем экрана. */
    public AABB field() {
        return new AABB(centre()).inflate(ReaperMath.RADIUS + 1, 3, ReaperMath.RADIUS + 1);
    }

    // ---------- сохранение ----------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (target != null) tag.putLong("target", target.asLong());
        tag.putBoolean("sowing", sowing);
        tag.putInt("cursor", cursor);
        tag.putInt("turn", turn);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        target = tag.contains("target") ? BlockPos.of(tag.getLong("target")) : null;
        sowing = tag.getBoolean("sowing");
        cursor = Math.max(ReaperMath.FIRST, Math.min(ReaperMath.CELLS - 1, tag.getInt("cursor")));
        turn = Math.floorMod(tag.getInt("turn"), ReaperMath.SICKLES);
    }
}
