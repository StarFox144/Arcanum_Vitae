package arcanum.brew;

import arcanum.core.Reg;
import arcanum.warp.Warp;
import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Медовая кухня (п. 4.126): блюда с понятными эффектами и пирог на шестерых. */
public final class Kitchen {
    private Kitchen() {}

    /** Блюдо: сытость, что даёт и сколько тиков. */
    public enum Dish {
        GINGERBREAD("honey_gingerbread", 5, 0.6f),
        SALMON("glazed_salmon", 8, 0.9f),
        STEW("forest_stew", 10, 0.8f),
        SOUP("glowcap_soup", 7, 0.7f),
        JELLY("jelly_treat", 4, 0.3f),
        COMB("caramel_comb", 4, 0.5f),
        TEA("evening_tea", 2, 0.4f),
        FRIED("fried_wonder_fish", 7, 0.9f),
        CHOWDER("fisher_chowder", 11, 0.9f);

        public final String id;
        final int nutrition;
        final float saturation;

        Dish(String id, int nutrition, float saturation) {
            this.id = id;
            this.nutrition = nutrition;
            this.saturation = saturation;
        }

        /** Что даёт блюдо (эффекты создаются заново на каждую порцию). */
        public List<MobEffectInstance> effects() {
            return switch (this) {
                case GINGERBREAD -> List.of(fx(MobEffects.MOVEMENT_SPEED, 60, 0));
                case SALMON -> List.of(fx(MobEffects.WATER_BREATHING, 90, 0), fx(MobEffects.DOLPHINS_GRACE, 30, 0));
                case STEW -> List.of(fx(Reg.COZY, 300, 0));
                case SOUP -> List.of(fx(MobEffects.NIGHT_VISION, 240, 0));
                case JELLY -> List.of(fx(BrewEffects.effect(Brew.BOUNCE), 30, 0));
                case COMB -> List.of(fx(MobEffects.ABSORPTION, 90, 0));
                case TEA -> List.of(fx(Reg.COZY, 120, 0));
                case FRIED -> List.of(fx(MobEffects.LUCK, 90, 0));
                case CHOWDER -> List.of(fx(Reg.COZY, 180, 0), fx(MobEffects.LUCK, 240, 1));
            };
        }

        boolean drink() {
            return this == TEA;
        }

        private static MobEffectInstance fx(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> e, int seconds, int level) {
            return new MobEffectInstance(e, seconds * 20, level, false, false, true);
        }
    }

    /** Сколько временного Помутнения снимает Вечерний настой. */
    public static final int TEA_WARP = 3;

    public static class DishItem extends Item {
        public final Dish dish;

        public DishItem(Dish dish, Properties p, Item left) {
            super(p.food(food(dish, left)));
            this.dish = dish;
        }

        private static FoodProperties food(Dish d, Item left) {
            var b = new FoodProperties.Builder().nutrition(d.nutrition).saturationModifier(d.saturation).alwaysEdible();
            if (left != null) b.usingConvertsTo(left);
            return b.build();
        }

        @Override
        public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            if (!level.isClientSide) {
                for (MobEffectInstance e : dish.effects()) entity.addEffect(e);
                if (dish == Dish.TEA && entity instanceof ServerPlayer p) calm(p);
            }
            return super.finishUsingItem(stack, level, entity);
        }

        @Override
        public UseAnim getUseAnimation(ItemStack stack) {
            return dish.drink() ? UseAnim.DRINK : UseAnim.EAT;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            describe(dish.effects(), context, tooltip::add);
            if (dish == Dish.TEA) tooltip.add(Component.translatable("tooltip.arcanum.evening_tea", TEA_WARP).withStyle(ChatFormatting.BLUE));
        }
    }

    /** Строки «Скорость (1:00)» — как у зелий. */
    static void describe(List<MobEffectInstance> effects, Item.TooltipContext context, Consumer<Component> out) {
        for (MobEffectInstance e : effects) {
            MutableComponent name = Component.translatable(e.getDescriptionId());
            out.accept(Component.translatable("potion.withDuration", name, MobEffectUtil.formatDuration(e, 1f, context.tickRate())).withStyle(ChatFormatting.BLUE));
        }
    }

    static void calm(ServerPlayer p) {
        Warp.add(p, Warp.Layer.TEMPORARY, -TEA_WARP);
    }

    // ---------- медовый пирог ----------

    /** Круглый пирог на шесть кусков: каждый — немного сытости и две минуты Уюта. */
    public static class HoneyCake extends Block {
        public static final int SLICES = 6;
        public static final IntegerProperty EATEN = IntegerProperty.create("eaten", 0, SLICES - 1);
        private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 8, 15);

        public HoneyCake(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(EATEN, 0));
        }

        @Override
        protected MapCodec<? extends Block> codec() {
            return simpleCodec(HoneyCake::new);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(EATEN);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!player.canEat(false)) return InteractionResult.PASS;
            if (level.isClientSide) return InteractionResult.SUCCESS;
            eat((ServerLevel) level, pos, state, player);
            return InteractionResult.CONSUME;
        }

        public static void eat(ServerLevel level, BlockPos pos, BlockState state, Player player) {
            player.getFoodData().eat(4, 0.4f);
            player.addEffect(new MobEffectInstance(Reg.COZY, 2400, 0, false, false, true));
            level.playSound(null, pos, SoundEvents.GENERIC_EAT, SoundSource.PLAYERS, 0.6f, 0.95f + level.random.nextFloat() * 0.1f);
            int n = state.getValue(EATEN);
            if (n + 1 < SLICES) level.setBlockAndUpdate(pos, state.setValue(EATEN, n + 1));
            else level.removeBlock(pos, false);
        }

        @Override
        protected BlockState updateShape(BlockState state, Direction dir, BlockState near, LevelAccessor level, BlockPos pos, BlockPos nearPos) {
            return dir == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : super.updateShape(state, dir, near, level, pos, nearPos);
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return level.getBlockState(pos.below()).isSolid();
        }

        @Override
        protected boolean hasAnalogOutputSignal(BlockState state) {
            return true;
        }

        @Override
        protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
            return (SLICES - state.getValue(EATEN)) * 2;
        }

        @Override
        protected boolean isPathfindable(BlockState state, PathComputationType type) {
            return false;
        }
    }
}
