package arcanum.machine;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.core.ServerEvents;
import arcanum.machine.logic.BuildPlan;
import arcanum.research.PlayerKnowledge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Постройка большой машины (п. 4.136): её складывают в мире из разных блоков по узору {@link BuildPlan}, а удар Молотка зодчего
 * превращает блоки в машину. Поворот блоков не важен, важно только, какой блок где стоит.
 */
public final class MachinePattern {
    /** Что годится в клетку: look — как показывать (лицом на север), blocks и tag — что считать верным. */
    public record Cell(BlockState look, List<Block> blocks, @Nullable TagKey<Block> tag) {
        public boolean fits(BlockState s) {
            return blocks.contains(s.getBlock()) || tag != null && s.is(tag);
        }

        /** Чем это назвать в списке: у котла с водой своего предмета нет. */
        public ItemStack item() {
            ItemStack s = new ItemStack(look.getBlock());
            return s.isEmpty() ? new ItemStack(blocks.getLast()) : s;
        }
    }

    /** Клетка на своём месте: стоит верно, пусто, чужой блок, лишний блок там, где должно быть пусто. */
    public enum State { RIGHT, MISSING, WRONG, EXTRA }

    /** Сверка узора с миром: клетки по {@link BuildPlan#index}, сколько стоит верно и сколько мешает. */
    public record Fit(MachineKind kind, BlockPos master, Direction facing, State[] cells, int right, int bad) {
        public boolean whole() {
            return bad == 0 && right == of(kind).plan.blocks();
        }
    }

    private static final Map<MachineKind, MachinePattern> ALL = new EnumMap<>(MachineKind.class);

    public final MachineKind kind;
    public final BuildPlan plan;
    /** Запись журнала, без которой молоток молчит. */
    public final ResourceLocation research;
    private final Map<Character, Cell> key = new HashMap<>();

    private MachinePattern(MachineKind kind) {
        this.kind = kind;
        this.plan = switch (kind) {
            case MILLSTONES -> BuildPlan.MILLSTONES;
            case FURNACE -> BuildPlan.FURNACE;
            case ASSEMBLY -> BuildPlan.ASSEMBLY;
            case CALLER -> BuildPlan.CALLER;
            case REAPER -> BuildPlan.REAPER;
        };
        this.research = ArcanumMod.rl("machines/" + (kind == MachineKind.MILLSTONES ? "millstones" : kind.id));
        Block[] copper = {Blocks.CUT_COPPER, Blocks.EXPOSED_CUT_COPPER, Blocks.WEATHERED_CUT_COPPER, Blocks.OXIDIZED_CUT_COPPER,
                Blocks.WAXED_CUT_COPPER, Blocks.WAXED_EXPOSED_CUT_COPPER, Blocks.WAXED_WEATHERED_CUT_COPPER, Blocks.WAXED_OXIDIZED_CUT_COPPER};
        switch (kind) {
            case MILLSTONES -> {
                put('a', Reg.MOON_MARBLE_BRICKS.get());
                put('b', Blocks.POLISHED_ANDESITE);
                put('s', copper[0].defaultBlockState(), copper);
                put('h', Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH), Blocks.HOPPER);
                put('g', Blocks.GRINDSTONE.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR), Blocks.GRINDSTONE);
                put('c', Reg.MOON_MARBLE_PILLAR.get());
                put('l', Reg.MAGE_LAMP.get());
            }
            case FURNACE -> {
                put('d', Blocks.POLISHED_DEEPSLATE);
                put('b', Blocks.BRICKS);
                put('m', Blocks.MAGMA_BLOCK);
                put('f', Blocks.BLAST_FURNACE);
                put('k', Blocks.CAULDRON.defaultBlockState(), Blocks.CAULDRON, Blocks.WATER_CAULDRON, Blocks.LAVA_CAULDRON);
                put('r', Reg.ARCANE_SHINGLES.get());
                put('t', Reg.ARCANE_SHINGLE_STAIRS.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH), Reg.ARCANE_SHINGLE_STAIRS.get());
                put('c', copper[0].defaultBlockState(), copper);
                put('p', Reg.HIVE_CENSER.get());
            }
            case ASSEMBLY -> {
                put('d', Blocks.POLISHED_DEEPSLATE);
                put('w', Reg.SILVERWOOD_PLANKS.get().defaultBlockState(), Reg.SILVERWOOD_PLANKS.get(), Reg.HONEYWOOD_PLANKS.get(), Reg.VEILWOOD_PLANKS.get()); // любое волшебное дерево
                put('s', Reg.MOON_MARBLE.get());
                put('n', Blocks.LECTERN);
                put('o', Reg.SILVERWOOD_LOG.get().defaultBlockState(), Reg.SILVERWOOD_LOG.get(), Reg.HONEYWOOD_LOG.get(), Reg.VEILWOOD_LOG.get(),
                        Reg.SILVERWOOD_WOOD.get(), Reg.STRIPPED_SILVERWOOD_LOG.get(), Reg.STRIPPED_SILVERWOOD_WOOD.get());
                put('i', Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP), Blocks.PISTON, Blocks.STICKY_PISTON);
                put('x', Blocks.CRAFTER);
                key.put('y', new Cell(Blocks.LIGHT_BLUE_WOOL.defaultBlockState(), List.of(Blocks.LIGHT_BLUE_WOOL), BlockTags.WOOL));
            }
            case CALLER -> {
                put('e', Blocks.MOSSY_STONE_BRICKS);
                put('b', Reg.MOON_MARBLE_BRICKS.get());
                put('q', Reg.CHISELED_MOON_MARBLE.get());
                put('v', Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3), Blocks.WATER_CAULDRON, Blocks.CAULDRON);
                put('p', Reg.MOON_MARBLE_PILLAR.get());
                put('j', Reg.MOON_MARBLE_BRICK_WALL.get());
                put('r', Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN), Blocks.POINTED_DRIPSTONE);
                put('u', Blocks.GOLD_BLOCK);
                put('z', Reg.STORM_QUARTZ_BLOCK.get().defaultBlockState(), Reg.STORM_QUARTZ_BLOCK.get(), Reg.AMBER_BLOCK.get(), Reg.LUMINITE_BLOCK.get(),
                        Reg.PRISMATITE_BLOCK.get(), Reg.BLIGHTGLASS_BLOCK.get()); // любая самоцветная глыба мода
            }
            case REAPER -> {
                put('t', Blocks.HAY_BLOCK);
                put('b', Reg.MOON_MARBLE_BRICKS.get());
                put('l', Reg.LIVING_SOIL.get());
                put('c', Reg.CHISELED_MOON_MARBLE.get());
                put('h', Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH), Blocks.HOPPER);
                key.put('f', new Cell(Blocks.OAK_FENCE.defaultBlockState(), List.of(Blocks.OAK_FENCE), BlockTags.WOODEN_FENCES));
                put('p', Reg.MOON_MARBLE_PILLAR.get());
                put('k', Blocks.STONECUTTER);
            }
        }
    }

    /** Клетки, куда годится не один блок: буква → чем её назвать в списке. */
    @Nullable
    private String any(char c) {
        return switch (kind) {
            case MILLSTONES -> c == 's' ? "copper" : null;
            case FURNACE -> c == 'c' ? "copper" : null;
            case ASSEMBLY -> switch (c) {
                case 'w' -> "planks";
                case 'o' -> "log";
                case 'i' -> "piston";
                case 'y' -> "wool";
                default -> null;
            };
            case CALLER -> c == 'z' ? "gem" : null;
            case REAPER -> c == 'f' ? "fence" : null;
        };
    }

    /** Имя клетки для списка: «Любая шерсть», а не «Голубая», если цвет не важен. */
    public Component name(char c) {
        String any = any(c);
        return any == null ? key.get(c).item().getHoverName() : Component.translatable("hud.arcanum.build.any." + any);
    }

    private void put(char c, Block b) {
        put(c, b.defaultBlockState(), b);
    }

    private void put(char c, BlockState look, Block... blocks) {
        key.put(c, new Cell(look, List.of(blocks), null));
    }

    public static synchronized MachinePattern of(MachineKind kind) { // зовут и клиент, и сервер
        return ALL.computeIfAbsent(kind, MachinePattern::new);
    }

    /** Блок и предмет самой машины. */
    public static MachineBlock block(MachineKind kind) {
        return switch (kind) {
            case MILLSTONES -> Reg.MILLSTONES.get();
            case FURNACE -> Reg.ETHER_FURNACE.get();
            case ASSEMBLY -> Reg.ASSEMBLY_STAND.get();
            case CALLER -> Reg.ORE_CALLER.get();
            case REAPER -> Reg.RUNE_REAPER.get();
        };
    }

    /** Клетка узора или null, если там должно быть пусто. */
    @Nullable
    public Cell cell(int x, int y, int z) {
        return plan.solid(x, y, z) ? key.get(plan.at(x, y, z)) : null;
    }

    static Rotation turn(Direction facing) {
        return switch (facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /** Каким показать блок клетки у машины, глядящей на facing. */
    @Nullable
    public BlockState look(int x, int y, int z, Direction facing) {
        Cell c = cell(x, y, z);
        return c == null ? null : c.look.rotate(turn(facing));
    }

    /** Блок из мира — в поворот модели, глядящей на север. */
    public static BlockState unturned(BlockState s, Direction facing) {
        return s.rotate(switch (turn(facing)) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            case CLOCKWISE_180 -> Rotation.CLOCKWISE_180;
            default -> Rotation.NONE;
        });
    }

    /** Список материалов: по предмету на букву, со счётом. */
    public List<ItemStack> materials() {
        List<ItemStack> out = new ArrayList<>();
        plan.count().forEach((c, n) -> out.add(key.get(c).item().copyWithCount(n)));
        return out;
    }

    /** Все предметы, годные на место материала i из {@link #materials()}. */
    public List<ItemStack> choices(int i) {
        Cell c = key.get(List.copyOf(plan.count().keySet()).get(i));
        int n = plan.count().get(List.copyOf(plan.count().keySet()).get(i));
        List<ItemStack> out = new ArrayList<>();
        out.add(c.item().copyWithCount(n));
        for (Block b : c.blocks) add(out, b, n);
        if (c.tag != null) for (var h : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTagOrEmpty(c.tag)) add(out, h.value(), n);
        return out;
    }

    private static void add(List<ItemStack> out, Block b, int n) {
        ItemStack s = new ItemStack(b, n);
        if (!s.isEmpty() && out.stream().noneMatch(o -> o.is(s.getItem()))) out.add(s);
    }

    // ---------- сверка с миром ----------

    public Fit fit(BlockGetter level, BlockPos master, Direction facing) {
        State[] cells = new State[plan.cells()];
        int right = 0, bad = 0;
        for (int y = 0; y < plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            BlockState s = level.getBlockState(MachineKind.cell(master, facing, x, y, z));
            Cell c = cell(x, y, z);
            boolean free = s.canBeReplaced();
            State st = c == null ? free ? State.RIGHT : State.EXTRA : c.fits(s) ? State.RIGHT : free ? State.MISSING : State.WRONG;
            cells[BuildPlan.index(x, y, z)] = st;
            if (c != null && st == State.RIGHT) right++;
            if (st == State.WRONG || st == State.EXTRA) bad++;
        }
        return new Fit(kind, master.immutable(), facing, cells, right, bad);
    }

    /** Блок бывает в каком-нибудь узоре: молоток бьёт по нему, а не открывает его окно. */
    public static boolean used(BlockState s) {
        for (MachineKind k : MachineKind.values()) for (Cell c : of(k).key.values()) if (c.fits(s)) return true;
        return false;
    }

    /** Лучшая сверка среди всех построек, в которых участвует эта клетка; готовая постройка — всегда первая. */
    @Nullable
    public static Fit nearest(BlockGetter level, BlockPos pos, Direction prefer) {
        BlockState s = level.getBlockState(pos);
        Fit best = null;
        double score = 0;
        for (MachineKind k : MachineKind.values()) {
            MachinePattern p = of(k);
            for (int i = 0; i < 4; i++) {
                Direction f = Direction.from2DDataValue(prefer.get2DDataValue() + i);
                for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
                    Cell c = p.cell(x, y, z);
                    if (c == null || !c.fits(s)) continue;
                    Fit fit = p.fit(level, MachineKind.cell(pos, f, -x, -y, -z), f);
                    if (fit.whole()) return fit;
                    double v = fit.right / (double) p.plan.blocks() - 0.03 * fit.bad;
                    if (v > score + 1e-6) {
                        score = v;
                        best = fit;
                    }
                }
            }
        }
        return best;
    }

    // ---------- удар ----------

    /** Собрать машину из готовой постройки. Возвращает её или null, если молоток не сработал (игроку сказано почему). */
    @Nullable
    public static MachineBlockEntity raise(ServerPlayer player, ServerLevel level, Fit fit) {
        MachinePattern p = of(fit.kind);
        MachineBlock block = block(fit.kind);
        if (!player.getAbilities().instabuild && !PlayerKnowledge.of(player).isDone(p.research)) {
            player.displayClientMessage(Component.translatable("message.arcanum.mallet.unknown", Component.translatable(block.getDescriptionId())), true);
            level.playSound(null, fit.master, Reg.sfx("item.mallet.dull"), SoundSource.PLAYERS, 0.8f, 1f);
            return null;
        }
        List<BlockPos> cells = new ArrayList<>();
        for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
            cells.add(MachineKind.cell(fit.master, fit.facing, x, y, z));
        for (BlockPos q : cells) if (!level.mayInteract(player, q)) return null;
        if (EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, fit.master), Direction.UP)) return null; // чужая земля
        BlockState[] husk = new BlockState[cells.size()];
        for (int i = 0; i < husk.length; i++) husk[i] = level.getBlockState(cells.get(i));
        // без отклика соседей: иначе отвес без опоры упал бы предметом раньше, чем станет машиной; вещи из воронки и печи высыпаются сами
        for (BlockPos q : cells) level.setBlock(q, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        level.setBlock(fit.master, block.defaultBlockState().setValue(MachineBlock.FACING, fit.facing), Block.UPDATE_ALL);
        block.raise(level, fit.master, fit.facing, Block.UPDATE_ALL);
        if (!(level.getBlockEntity(fit.master) instanceof MachineBlockEntity be)) return null;
        be.built(husk);
        ItemStack made = new ItemStack(block);
        player.awardStat(Stats.ITEM_CRAFTED.get(made.getItem()));
        ServerEvents.markCrafted(player, ArcanumMod.rl(fit.kind.id));
        net.minecraft.advancements.CriteriaTriggers.PLACED_BLOCK.trigger(player, fit.master, made); // достижения за машины считают поставленный блок
        player.displayClientMessage(Component.translatable("message.arcanum.mallet.done", made.getHoverName()), true);
        return be;
    }
}
