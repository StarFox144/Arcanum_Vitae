package arcanum.world;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchLogic;
import arcanum.warp.Warp;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import java.util.List;

/**
 * Растения и находки раздела 17: Ночной огнецвет и Трупник (17.2), обрывки журнала, звёздные карты и запретные
 * свитки из мест силы (17.3).
 */
public final class WorldFinds {
    private WorldFinds() {}

    // ---------- Ночной огнецвет (17.2): светится ночью; Свет и Магия ----------

    public static final class NightBloom extends FlowerBlock {
        public static final MapCodec<NightBloom> CODEC = simpleCodec(NightBloom::new);
        public static final BooleanProperty LIT = BlockStateProperties.LIT;

        public NightBloom(Properties p) {
            super(MobEffects.NIGHT_VISION, 5f, p);
            registerDefaultState(stateDefinition.any().setValue(LIT, false));
        }

        @Override
        public MapCodec<? extends FlowerBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(LIT);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(LIT, night(ctx.getLevel()));
        }

        @Override
        protected boolean isRandomlyTicking(BlockState state) {
            return true;
        }

        /** Раз в случайный тик — по времени суток: ночью горит, днём гаснет. */
        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            boolean lit = night(level);
            if (state.getValue(LIT) != lit) level.setBlock(pos, state.setValue(LIT, lit), 2);
        }
    }

    public static boolean night(Level level) {
        return level.dimensionType().hasSkyLight() ? level.isNight() : true;
    }

    // ---------- Трупник (17.2): растёт на порченой земле; Смерть и Скверна ----------

    public static final class CorpseFlower extends FlowerBlock {
        public static final MapCodec<CorpseFlower> CODEC = simpleCodec(CorpseFlower::new);

        public CorpseFlower(Properties p) {
            super(MobEffects.WITHER, 4f, p);
        }

        @Override
        public MapCodec<? extends FlowerBlock> codec() {
            return CODEC;
        }

        @Override
        protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
            return state.is(Reg.CORRUPTED_GRASS.get()) || state.is(BlockTags.DIRT);
        }
    }

    /** Шанс, что порченая трава за случайный тик прорастит Трупник (если над ней пусто и рядом его нет). */
    public static final int CORPSE_CHANCE = 400;

    /** Вызывается из случайного тика порченой травы. Возвращает true, если Трупник вырос. */
    public static boolean sproutCorpseFlower(ServerLevel level, BlockPos grass, RandomSource random) {
        if (random.nextInt(CORPSE_CHANCE) != 0) return false;
        return plantCorpseFlower(level, grass);
    }

    public static boolean plantCorpseFlower(ServerLevel level, BlockPos grass) {
        BlockPos above = grass.above();
        if (!level.getBlockState(above).isAir()) return false;
        for (BlockPos p : BlockPos.betweenClosed(above.offset(-2, -1, -2), above.offset(2, 1, 2))) {
            if (level.getBlockState(p).is(Reg.CORPSE_FLOWER.get())) return false;
        }
        return level.setBlockAndUpdate(above, Reg.CORPSE_FLOWER.get().defaultBlockState());
    }

    // ---------- Находки мест силы ----------

    /** Обрывки журнала (Хижина отшельника, 17.3: «Теория +5»): прочитать — +5 Теории во вкладку «Основы». */
    public static final int SCRAP_THEORY = 5;
    /** Звёздная карта (Затонувшая обсерватория): открывает запись «Звёздная руда» и +3 Теории Алхимии. */
    public static final ResourceLocation STAR_ORE_RESEARCH = ArcanumMod.rl("alchemy/star_ore");
    public static final int CHART_THEORY = 3;
    /** Запретный свиток (Склеп безумного мага): +3 Запретного знания и +1 липкого Помутнения. */
    public static final int SCROLL_FORBIDDEN = 3;

    public enum Lore { SCRAPS, STAR_CHART, FORBIDDEN_SCROLL }

    public static final class LoreItem extends Item {
        private final Lore lore;

        public LoreItem(Lore lore, Properties p) {
            super(p);
            this.lore = lore;
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (level.isClientSide || !(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
            read(sp, lore);
            if (!sp.getAbilities().instabuild) stack.shrink(1);
            return InteractionResultHolder.consume(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("tooltip.arcanum." + switch (lore) {
                case SCRAPS -> "journal_scraps";
                case STAR_CHART -> "star_chart";
                case FORBIDDEN_SCROLL -> "forbidden_scroll";
            }).withStyle(lore == Lore.FORBIDDEN_SCROLL ? ChatFormatting.DARK_PURPLE : ChatFormatting.GRAY));
        }
    }

    /** Прочитать находку. Публичный — для тестов. */
    public static void read(ServerPlayer player, Lore lore) {
        PlayerKnowledge k = PlayerKnowledge.of(player);
        switch (lore) {
            case SCRAPS -> {
                k.addPoints(arcanum.research.Scanning.BASICS, PlayerKnowledge.THEORY, SCRAP_THEORY);
                player.displayClientMessage(Component.translatable("message.arcanum.scraps_read", SCRAP_THEORY).withStyle(ChatFormatting.GOLD), false);
            }
            case STAR_CHART -> {
                k.addPoints(ArcanumMod.rl("alchemy"), PlayerKnowledge.THEORY, CHART_THEORY);
                ResearchLogic.grant(player, STAR_ORE_RESEARCH);
                player.displayClientMessage(Component.translatable("message.arcanum.star_chart_read", CHART_THEORY).withStyle(ChatFormatting.GOLD), false);
            }
            case FORBIDDEN_SCROLL -> {
                k.addPoints(Warp.FORBIDDEN_CATEGORY, PlayerKnowledge.FORBIDDEN, SCROLL_FORBIDDEN);
                Warp.add(player, Warp.Layer.STICKY, 1);
                player.displayClientMessage(Component.translatable("message.arcanum.scroll_read", SCROLL_FORBIDDEN).withStyle(ChatFormatting.DARK_PURPLE), false);
            }
        }
        Net.syncKnowledge(player);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 1f);
    }
}
