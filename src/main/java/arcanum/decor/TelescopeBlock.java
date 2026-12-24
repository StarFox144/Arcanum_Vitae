package arcanum.decor;

import arcanum.ArcanumMod;
import arcanum.core.Milestones;
import arcanum.warp.logic.WarpMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Телескоп (п. 4.128). Щелчок — смотреть в него (приближение рисует клиент, Shift — отойти). Ясной ночью под открытым небом
 * звёзды раз за ночь называют румб и расстояние до ближайшего большого места, и труба поворачивается туда.
 */
public class TelescopeBlock extends MovingBlock {
    public static final MapCodec<TelescopeBlock> CODEC = simpleCodec(TelescopeBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** Что видно по звёздам: башни, ульи, врата. */
    public static final TagKey<Structure> SIGNS = TagKey.create(Registries.STRUCTURE, ArcanumMod.rl("star_signs"));
    /** Радиус поиска в чанках: дальше звёзды молчат, зато игра не задумывается. */
    public static final int RADIUS = 48;
    private static final String NIGHT = "arcanum_stargazed";
    private static final VoxelShape SHAPE = box(2, 0, 2, 14, 16, 14);

    public TelescopeBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<TelescopeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            arcanum.client.Scope.look(pos);
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer sp) read(sp, pos);
        return InteractionResult.CONSUME;
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        return s.rotate(m.getRotation(s.getValue(FACING)));
    }

    /** Небо видно над телескопом или в двух шагах впереди: труба наклонена, и с балкона под свесом кровли в неё смотреть можно. */
    private static boolean openSky(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        for (int i = 0; i <= (s.hasProperty(FACING) ? 2 : 0); i++)
            if (level.canSeeSky(i == 0 ? pos.above() : pos.above().relative(s.getValue(FACING), i))) return true;
        return false;
    }

    /** Почему звёзды молчат: null — видно. */
    public static String blind(Level level, BlockPos pos) {
        if (!level.dimensionType().natural() || !level.dimensionType().hasSkyLight()) return "no_stars";
        if (!openSky(level, pos)) return "roof";
        if (!level.isNight()) return "day";
        return level.isRaining() ? "clouds" : null;
    }

    /** Прочитать звёзды. Возвращает место, на которое они указали. */
    public static BlockPos read(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        String why = blind(level, pos);
        if (why != null) {
            player.displayClientMessage(Component.translatable("message.arcanum.telescope." + why).withStyle(ChatFormatting.GRAY), true);
            return null;
        }
        long night = level.getDayTime() / 24000L;
        var data = player.getPersistentData();
        if (data.contains(NIGHT) && data.getLong(NIGHT) == night) {
            player.displayClientMessage(Component.translatable("message.arcanum.telescope.again").withStyle(ChatFormatting.GRAY), true);
            return null;
        }
        data.putLong(NIGHT, night);
        Milestones.award(player, "stargazer");
        BlockPos found = level.findNearestMapStructure(SIGNS, pos, RADIUS, false);
        if (found == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.telescope.none").withStyle(ChatFormatting.AQUA), false);
            return null;
        }
        double dx = found.getX() - pos.getX(), dz = found.getZ() - pos.getZ();
        if (level.getBlockEntity(pos) instanceof DecorBlockEntity be) be.aim((float) Math.toDegrees(Math.atan2(-dx, dz)));
        player.displayClientMessage(Component.translatable("message.arcanum.telescope.found",
                Component.translatable("warp.arcanum.compass." + WarpMath.compass(dx, dz)), (int) Math.round(Math.sqrt(dx * dx + dz * dz) / 10) * 10)
                .withStyle(ChatFormatting.AQUA), false);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.8f);
        return found;
    }
}
