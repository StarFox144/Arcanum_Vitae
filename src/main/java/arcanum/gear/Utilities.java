package arcanum.gear;

import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.underside.Underside;
import arcanum.warp.Warp;
import arcanum.warp.logic.WarpMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Безделушки и утилиты (20.3–20.4): Амулет запаса, Кольцо Шага, Карта Видений, Бездонный мешок, Эфирная лампа.
 * Слота безделушек нет (Curios в моде нет): безделушки работают из любого места инвентаря.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Utilities {
    private Utilities() {}

    private static void hint(List<Component> tooltip, String key) {
        tooltip.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
    }

    /** Предмет при игроке: в инвентаре или надет в гнездо аксессуаров (п. 4.63). */
    public static boolean carries(Player player, Item item) {
        return player.getInventory().contains(s -> s.is(item)) || arcanum.accessory.Accessories.wears(player, item);
    }

    // ---------- Амулет запаса (20.3): +100 к ёмкости посоха ----------

    public static final class ReserveAmulet extends Item {
        public ReserveAmulet(Properties p) {
            super(p);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "tooltip.arcanum.reserve_amulet");
        }
    }

    /**
     * Запас посоха — по Амулету в инвентаре его хозяина: есть Амулет — ёмкость +100, нет — запас уходит (эфир сверх
     * обычной ёмкости теряется). Вызывается из тика посоха. Возвращает true, если запас изменился.
     */
    public static boolean updateReserve(ItemStack staff, Player owner) {
        StaffData d = StaffItem.data(staff);
        float want = carries(owner, Reg.RESERVE_AMULET.get()) ? StaffData.RESERVE_BONUS : 0f;
        if (Math.abs(d.reserve() - want) < 1e-4f) return false;
        StaffItem.setData(staff, d.withReserve(want));
        return true;
    }

    // ---------- Кольцо Шага (20.3): ночное зрение в темноте Изнанки ----------

    public static final class StepRing extends Item {
        public StepRing(Properties p) {
            super(p);
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (!level.isClientSide && level.getGameTime() % 20 == 0 && entity instanceof Player p) see(p);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "tooltip.arcanum.step_ring");
        }
    }

    /** В Изнанке — ночное зрение (обновляется, пока Кольцо с собой); в обычном мире ничего. */
    public static boolean see(Player player) {
        if (!Underside.is(player.level())) return false;
        MobEffectInstance cur = player.getEffect(MobEffects.NIGHT_VISION);
        if (cur == null || cur.getDuration() < 260) player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, true, false));
        return true;
    }

    // ---------- Карта Видений (20.4): ближайшая структура мода, при Помутнении ≥ 5 ----------

    /** Структуры, которые показывает Карта Видений (и событие «Видение», 14.2); data-pack может дополнить. */
    public static final TagKey<Structure> VISION_STRUCTURES = TagKey.create(Registries.STRUCTURE, ArcanumMod.rl("vision_map"));
    public static final int VISION_WARP = 5;
    public static final int VISION_RADIUS_CHUNKS = 256;

    /** Ближайшая структура мода в радиусе (чанков) или null. */
    @Nullable
    public static BlockPos nearestStructure(ServerLevel level, BlockPos from, int radiusChunks) {
        return level.findNearestMapStructure(VISION_STRUCTURES, from, radiusChunks, false);
    }

    public static final class VisionMap extends Item {
        public VisionMap(Properties p) {
            super(p);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide || !(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
            read(sp);
            player.getCooldowns().addCooldown(this, 100);
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "tooltip.arcanum.vision_map");
        }
    }

    /** Прочитать Карту: при W < 5 она пуста; иначе — румб и расстояние до ближайшей структуры. Возвращает её место. */
    @Nullable
    public static BlockPos read(ServerPlayer player) {
        if (Warp.of(player).total() < VISION_WARP) {
            player.displayClientMessage(Component.translatable("message.arcanum.vision_map_blank", VISION_WARP).withStyle(ChatFormatting.GRAY), true);
            return null;
        }
        BlockPos found = nearestStructure(player.serverLevel(), player.blockPosition(), VISION_RADIUS_CHUNKS);
        if (found == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.vision_map_none").withStyle(ChatFormatting.DARK_PURPLE), true);
            return null;
        }
        double dx = found.getX() - player.getX(), dz = found.getZ() - player.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        player.displayClientMessage(Component.translatable("message.arcanum.vision_map",
                Component.translatable("warp.arcanum.compass." + WarpMath.compass(dx, dz)), dist).withStyle(ChatFormatting.DARK_PURPLE), false);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 0.6f);
        return found;
    }

    // ---------- Бездонный мешок (20.4): 54 слота, привязан к игроку, 5 эфира за открытие ----------

    public static final int BAG_SLOTS = 54;
    public static final float BAG_COST = 5f;

    public static final class BottomlessBag extends Item {
        public BottomlessBag(Properties p) {
            super(p);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide || !(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
            open(sp);
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            hint(tooltip, "tooltip.arcanum.bottomless_bag");
        }
    }

    /** Содержимое мешка игрока — контейнер, который сам сохраняется в данные игрока при каждом изменении. */
    public static SimpleContainer bag(ServerPlayer player) {
        List<ItemStack> saved = player.getData(Reg.BAG_CONTENTS.get());
        SimpleContainer c = new SimpleContainer(BAG_SLOTS) {
            @Override
            public void setChanged() {
                super.setChanged();
                List<ItemStack> out = new ArrayList<>(BAG_SLOTS);
                for (int i = 0; i < getContainerSize(); i++) out.add(getItem(i).copy());
                player.setData(Reg.BAG_CONTENTS.get(), out);
            }
        };
        for (int i = 0; i < Math.min(BAG_SLOTS, saved.size()); i++) c.setItem(i, saved.get(i).copy());
        return c;
    }

    /** Заплатить 5 эфира посохом из инвентаря (в творческом — бесплатно). */
    public static boolean pay(ServerPlayer player, float cost) {
        if (player.getAbilities().instabuild) return true;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!(s.getItem() instanceof StaffItem)) continue;
            StaffData d = StaffItem.data(s);
            if (d.ether() + 1e-4f < cost) continue;
            StaffItem.setData(s, d.withEther(d.ether() - cost));
            return true;
        }
        return false;
    }

    public static boolean open(ServerPlayer player) {
        if (!pay(player, BAG_COST)) {
            player.displayClientMessage(Component.translatable("message.arcanum.bag_no_ether", String.format("%.0f", BAG_COST)), true);
            return false;
        }
        SimpleContainer c = bag(player);
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> ChestMenu.sixRows(id, inv, c), Component.translatable("item.arcanum.bottomless_bag")));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.PLAYERS, 0.8f, 0.6f);
        return true;
    }

    // ---------- Эфирная лампа (20.4): свет и ни одного монстра в 16 блоках ----------

    public static final int LAMP_RADIUS = 16;
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LAMPS = new HashMap<>();

    public static boolean nearLamp(Level level, BlockPos pos) {
        Set<BlockPos> set = LAMPS.get(level.dimension());
        if (set == null) return false;
        for (BlockPos l : set) if (l.distSqr(pos) <= LAMP_RADIUS * LAMP_RADIUS) return true;
        return false;
    }

    public static final class EtherLampBlock extends BaseEntityBlock {
        public static final MapCodec<EtherLampBlock> CODEC = simpleCodec(EtherLampBlock::new);

        /** Форма фонаря из модели (веха «Арт»). */
        private static final VoxelShape SHAPE = box(4, 0, 4, 12, 14.5, 12);

        public EtherLampBlock(Properties p) {
            super(p);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Override
        protected MapCodec<? extends BaseEntityBlock> codec() {
            return CODEC;
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new EtherLampBlockEntity(pos, state);
        }
    }

    /** Блок-сущность лампы — только чтобы лампа была в списке, пока её чанк загружен. */
    public static final class EtherLampBlockEntity extends BlockEntity {
        public EtherLampBlockEntity(BlockPos pos, BlockState state) {
            super(Reg.ETHER_LAMP_BE.get(), pos, state);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level != null && !level.isClientSide) LAMPS.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(worldPosition.immutable());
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

        private void forget() {
            if (level == null || level.isClientSide) return;
            Set<BlockPos> set = LAMPS.get(level.dimension());
            if (set != null) set.remove(worldPosition);
        }
    }

    /** Естественное появление монстров рядом с лампой (и при генерации чанка) — нет. Рассадники и яйца работают. */
    @SubscribeEvent
    static void onSpawnCheck(MobSpawnEvent.PositionCheck event) {
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;
        if (event.getEntity().getType().getCategory() != MobCategory.MONSTER) return;
        if (nearLamp(event.getLevel().getLevel(), event.getEntity().blockPosition())) event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }
}
