package arcanum.machine;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.machine.logic.RigMath;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Рудный зов (п. 4.134): слушает породу под собой слой за слоем и тянет из неё руду целыми глыбами. На месте руды остаётся
 * такая же порода, как вокруг, — ямы нет. Образцы в гнёздах говорят, что звать; без образцов идёт всё.
 */
public class OreCallerBlockEntity extends MachineBlockEntity {
    private static final GameProfile CALLER = new GameProfile(UUID.nameUUIDFromBytes("arcanum:ore_caller".getBytes(StandardCharsets.UTF_8)), "[Arcanum]");
    private static final int TOP = Integer.MAX_VALUE;

    @Nullable
    private BlockPos target;
    @Nullable
    private BlockState ore;
    /** Слой, который слушаем сейчас; до какого времени отдыхаем, если порода пуста. */
    private int layer = TOP;
    private long rest;
    /** Что трогать не дали (чужая земля): до следующего обхода. */
    private final Set<BlockPos> refused = new HashSet<>();
    /** Клиент: последняя глыба — она ещё летит на лоток, когда цель уже сменилась. */
    @Nullable
    public BlockState shown;

    public OreCallerBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ORE_CALLER_BE.get(), MachineKind.CALLER, pos, state);
    }

    @Nullable
    public BlockPos target() {
        return target;
    }

    @Nullable
    public BlockState ore() {
        return ore;
    }

    /** На сколько блоков ниже колодца лежит нынешняя руда. */
    public int depth() {
        return target == null ? 0 : worldPosition.getY() - target.getY();
    }

    @Override
    public Component line() {
        return working() && ore != null ? Component.translatable(helped() ? "gui.arcanum.machine.calling_fast" : "gui.arcanum.machine.calling", ore.getBlock().getName(), depth()) : super.line();
    }

    // ---------- образцы ----------

    private static Set<String> matters(ResourceLocation id, Stream<? extends TagKey<?>> tags) {
        Set<String> out = new HashSet<>();
        out.add(RigMath.matter(id.getPath()));
        tags.filter(t -> t.location().getNamespace().equals("c")).map(t -> RigMath.matterOfTag(t.location().getPath())).filter(java.util.Objects::nonNull).forEach(out::add);
        return out;
    }

    /** Одно ли вещество — образец и руда: та же руда, её слиток, самоцвет, сырой кусок. */
    @SuppressWarnings("deprecation")
    static boolean same(ItemStack sample, BlockState ore) {
        if (sample.getItem() instanceof BlockItem b && b.getBlock() == ore.getBlock()) return true;
        Set<String> a = matters(BuiltInRegistries.ITEM.getKey(sample.getItem()), sample.getTags());
        a.retainAll(matters(BuiltInRegistries.BLOCK.getKey(ore.getBlock()), ore.getTags()));
        return !a.isEmpty();
    }

    @Override
    public boolean accepts(ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (var h : BuiltInRegistries.BLOCK.getTagOrEmpty(Tags.Blocks.ORES)) if (same(stack, h.value().defaultBlockState())) return true;
        return false;
    }

    /** Образцы кладут руками: воронка их не трогает. */
    @Override
    protected boolean room(ItemStack stack) {
        return false;
    }

    @Override
    protected int slotLimit() {
        return 1;
    }

    @Override
    protected void inputChanged() {
        layer = TOP;
        rest = 0;
        refused.clear();
        super.inputChanged();
    }

    private boolean wants(BlockState s) {
        boolean any = false;
        for (int i = 0; i < input.getSlots(); i++) {
            ItemStack sample = input.getStackInSlot(i);
            if (sample.isEmpty()) continue;
            any = true;
            if (same(sample, s)) return true;
        }
        return !any;
    }

    private static boolean isOre(BlockState s) {
        return s.is(Tags.Blocks.ORES) && !s.hasBlockEntity();
    }

    // ---------- слушать породу ----------

    @Override
    public void serverTick() {
        super.serverTick();
        if (target == null && !stopped() && level.getGameTime() >= rest) listen();
    }

    /** За такт — один слой; куски чанков, где руды нет вовсе, пропускаются сразу по шестнадцать слоёв. */
    private void listen() {
        if (layer >= worldPosition.getY()) {
            layer = worldPosition.getY() - 1;
            refused.clear();
        }
        if (layer < level.getMinBuildHeight()) {
            layer = TOP;
            rest = level.getGameTime() + RigMath.REST;
            touch();
            return;
        }
        int cx = SectionPos.blockToSectionCoord(worldPosition.getX() - RigMath.RADIUS), cz = SectionPos.blockToSectionCoord(worldPosition.getZ() - RigMath.RADIUS);
        LevelChunk[] near = new LevelChunk[9];
        boolean any = false;
        for (int i = 0; i < 9; i++) {
            LevelChunk c = level.getChunkSource().getChunkNow(cx + i % 3, cz + i / 3);
            if (c == null || !c.getSection(c.getSectionIndex(layer)).maybeHas(OreCallerBlockEntity::isOre)) continue;
            near[i] = c;
            any = true;
        }
        if (!any) {
            layer = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(layer)) - 1;
            return;
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < RigMath.cells(); i++) {
            int[] d = RigMath.cell(i);
            p.set(worldPosition.getX() + d[0], layer, worldPosition.getZ() + d[1]);
            LevelChunk c = near[SectionPos.blockToSectionCoord(p.getX()) - cx + 3 * (SectionPos.blockToSectionCoord(p.getZ()) - cz)];
            if (c == null) continue;
            BlockState s = c.getBlockState(p);
            if (!isOre(s) || s.getDestroySpeed(level, p) < 0 || refused.contains(p) || !wants(s)) continue;
            target = p.immutable();
            ore = s;
            touch();
            return;
        }
        layer--;
    }

    @Override
    protected Found find() {
        if (target != null) {
            BlockState s = level.isLoaded(target) ? level.getBlockState(target) : Blocks.AIR.defaultBlockState();
            if (isOre(s) && wants(s)) {
                ore = s;
                float hard = s.getDestroySpeed(level, target);
                return check(new Job("ore " + target.toShortString(), new int[0], List.of(new ItemStack(s.getBlock())), List.of(), 1, RigMath.cost(hard), RigMath.time(hard, depth()), EssenceList.EMPTY, 0));
            }
            target = null;
            ore = null;
        }
        return new Found(null, level.getGameTime() < rest ? Status.DRY : Status.LISTENING);
    }

    /** Чужую землю защищают моды и сам сервер: спрашиваем так же, как кирка. */
    @Override
    protected boolean allowed(Job job) {
        if (!(level instanceof ServerLevel server) || target == null || ore == null) return false;
        if (!CommonHooks.fireBlockBreak(server, GameType.SURVIVAL, FakePlayerFactory.get(server, CALLER), target, ore).isCanceled()) return true;
        refused.add(target);
        target = null;
        ore = null;
        return false;
    }

    @Override
    protected void finished(Job job) {
        if (target == null || ore == null) return;
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, target, Block.getId(ore));
        level.setBlock(target, rock(level, target, ore), Block.UPDATE_ALL);
        target = null;
        ore = null;
    }

    /** Чем заполнить пустоту: той породой, которой больше вокруг. */
    static BlockState rock(Level level, BlockPos pos, BlockState ore) {
        java.util.Map<Block, Integer> count = new java.util.HashMap<>();
        for (Direction d : Direction.values()) {
            BlockState s = level.getBlockState(pos.relative(d));
            if (s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER) || s.is(Tags.Blocks.END_STONES) || s.is(Reg.UNDERSIDE_STONE.get())) count.merge(s.getBlock(), 1, Integer::sum);
        }
        Block best = count.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).orElse(null);
        if (best == null) best = level.dimension() == Level.NETHER ? Blocks.NETHERRACK : ore.getDestroySpeed(level, pos) >= 4.5f ? Blocks.DEEPSLATE : Blocks.STONE;
        return best.defaultBlockState();
    }

    /** Бросать сюда нечего: колодец отдаёт, а не берёт. */
    @Override
    protected double[] mouth() {
        return new double[]{0, 0, 16, 0, 0, 16};
    }

    // ---------- сохранение ----------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (target != null && ore != null) {
            tag.putLong("target", target.asLong());
            tag.put("ore", NbtUtils.writeBlockState(ore));
        }
        if (layer != TOP) tag.putInt("layer", layer);
        tag.putLong("rest", rest);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        boolean has = tag.contains("target") && tag.contains("ore");
        target = has ? BlockPos.of(tag.getLong("target")) : null;
        ore = has ? NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("ore")) : null;
        if (ore != null) shown = ore;
        layer = tag.contains("layer") ? tag.getInt("layer") : TOP;
        rest = tag.getLong("rest");
    }
}
