package arcanum.garden;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Fx;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.essence.logic.EssenceTree;
import arcanum.event.WorldEvents;
import arcanum.garden.logic.GardenMath;
import arcanum.mob.EtherMoth;
import arcanum.research.Scanning;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Магический сад (п. 4.143). Цветок эссенции растёт на живой почве и пьёт эфир чанка; раскрывшись, даёт кристаллы своей
 * эссенции. Два цветка рядом опыляются — сами или кистью — и на свободной живой почве появляется росток: дитя двух эссенций
 * или сорт получше.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Garden {
    private Garden() {}

    public static final TagKey<Block> SOIL = TagKey.create(Registries.BLOCK, ArcanumMod.rl("living_soil"));
    /** Ниже этого запаса эфира в чанке цветы спят: сад не высушит ауру досуха. */
    public static final float RESERVE = 20;
    /** На каком расстоянии цветы опыляются и как далеко кисть ищет почву. */
    private static final int REACH = 2;

    /** Пыльца на кисти. */
    public record Pollen(ResourceLocation essence, int quality) {
        public static final Codec<Pollen> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("essence").forGetter(Pollen::essence), Codec.intRange(1, GardenMath.BEST).fieldOf("quality").forGetter(Pollen::quality)).apply(i, Pollen::new));
        public static final StreamCodec<ByteBuf, Pollen> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Pollen::essence, ByteBufCodecs.VAR_INT, Pollen::quality, Pollen::new);
    }

    /** «Пламя ★★»: имя эссенции её цветом и сорт звёздами. */
    public static MutableComponent title(Level level, ResourceLocation essence, int quality) {
        int color = Essences.color(level.registryAccess(), essence);
        return Essences.name(essence).withStyle(s -> s.withColor(readable(color))).append(Component.literal(" " + "★".repeat(quality)).withStyle(ChatFormatting.GOLD));
    }

    /** Тёмные эссенции на тёмной подсказке не прочесть: цвет подтягивается к светлому. */
    public static int readable(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        float lum = (0.3f * r + 0.59f * g + 0.11f * b) / 255f;
        if (lum >= 0.45f) return rgb;
        float k = (0.45f - lum) / (1 - lum);
        return (int) (r + (255 - r) * k) << 16 | (int) (g + (255 - g) * k) << 8 | (int) (b + (255 - b) * k);
    }

    @Nullable
    public static EssenceFlowerBlockEntity flower(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof EssenceFlowerBlockEntity be ? be : null;
    }

    public static boolean ripe(BlockState s) {
        return s.getBlock() instanceof EssenceFlowerBlock && s.getValue(EssenceFlowerBlock.AGE) == GardenMath.RIPE;
    }

    // ---------- Рост ----------

    static void tick(ServerLevel level, BlockPos pos, BlockState state, RandomSource r) {
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be == null) return;
        boolean house = GreenhouseSunBlockEntity.covers(level, pos);
        if (!ripe(state)) {
            boolean storm = WorldEvents.now(level) == arcanum.event.logic.EventMath.Kind.STORM && level.canSeeSky(pos);
            if (r.nextDouble() < GardenMath.growth(tier(level, be.essence()), house, storm)) grow(level, pos, state, house);
        } else if (r.nextDouble() < GardenMath.pollination(pollinators(level, pos), house)) spread(level, pos, state, house);
    }

    public static int tier(Level level, ResourceLocation essence) {
        return Math.max(1, Essences.tree(level.registryAccess()).tier(essence.toString()));
    }

    /** Подняться на стадию, если хватает света и эфира. */
    public static boolean grow(ServerLevel level, BlockPos pos, BlockState state, boolean house) {
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be == null || ripe(state) || !house && level.getRawBrightness(pos, 0) < GardenMath.LIGHT) return false;
        if (!pay(level, pos, GardenMath.cost(tier(level, be.essence()), house))) return false;
        int age = state.getValue(EssenceFlowerBlock.AGE) + 1;
        level.setBlock(pos, state.setValue(EssenceFlowerBlock.AGE, age), Block.UPDATE_ALL);
        if (age == GardenMath.RIPE) {
            pollen(level, pos, be.essence(), 9);
            level.playSound(null, pos, Reg.sfx("block.essence_flower.bloom"), SoundSource.BLOCKS, 0.8f, 0.9f + level.random.nextFloat() * 0.2f);
        }
        return true;
    }

    private static boolean pay(ServerLevel level, BlockPos pos, float ether) {
        if (ChunkAura.get(level, pos).ether() < ether + RESERVE) return false;
        ChunkAura.drain(level, pos, ether);
        return true;
    }

    /** Пчела или эфирный мотылёк рядом. */
    private static boolean pollinators(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos).inflate(8);
        return !level.getEntitiesOfClass(Bee.class, box).isEmpty() || !level.getEntitiesOfClass(EtherMoth.class, box).isEmpty();
    }

    static void pollen(ServerLevel level, BlockPos pos, ResourceLocation essence, int n) {
        level.sendParticles(Fx.mote(Essences.color(level.registryAccess(), essence), 0.7f), pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, n, 0.3, 0.2, 0.3, 0.02);
    }

    // ---------- Скрещивание ----------

    /** Опыление без садовника: ищет раскрывшегося соседа и пустую почву между ними. */
    public static boolean spread(ServerLevel level, BlockPos pos, BlockState state, boolean house) {
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be == null) return false;
        List<BlockPos> near = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-REACH, -1, -REACH), pos.offset(REACH, 1, REACH))) if (!p.equals(pos) && ripe(level.getBlockState(p))) near.add(p.immutable());
        net.minecraft.Util.shuffle(near, level.random);
        EssenceTree tree = Essences.tree(level.registryAccess());
        for (BlockPos p : near) {
            EssenceFlowerBlockEntity mate = flower(level, p);
            BlockPos bed = mate == null ? null : bed(level, pos, 1, p);
            if (bed == null) continue;
            GardenMath.Child c = GardenMath.cross(tree, be.essence().toString(), be.quality(), mate.essence().toString(), mate.quality(), level.random.nextDouble(), level.random.nextDouble());
            if (c == null || !pay(level, pos, GardenMath.WILD_COST)) continue;
            sprout(level, bed, c, pos, p);
            level.setBlock(pos, state.setValue(EssenceFlowerBlock.AGE, GardenMath.RIPE - 1), Block.UPDATE_ALL);
            return true;
        }
        return false;
    }

    /** Свободная живая почва не дальше reach от a (и вплотную к b, если он дан): место для ростка над ней. */
    @Nullable
    private static BlockPos bed(ServerLevel level, BlockPos a, int reach, @Nullable BlockPos b) {
        List<BlockPos> free = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(a.offset(-reach, -1, -reach), a.offset(reach, 1, reach))) {
            if (b != null && (Math.abs(p.getX() - b.getX()) > 1 || Math.abs(p.getZ() - b.getZ()) > 1 || Math.abs(p.getY() - b.getY()) > 1)) continue;
            if (level.getBlockState(p).isAir() && level.getBlockState(p.below()).is(SOIL)) free.add(p.immutable());
        }
        return free.isEmpty() ? null : free.get(level.random.nextInt(free.size()));
    }

    private static void sprout(ServerLevel level, BlockPos bed, GardenMath.Child child, BlockPos... from) {
        ResourceLocation id = ResourceLocation.parse(child.essence());
        plant(level, bed, id, child.quality());
        int color = Essences.color(level.registryAccess(), id);
        for (BlockPos p : from) Fx.send(level, Fx.Kind.POLLEN, p.getCenter().add(0, 0.35, 0), bed.getCenter().subtract(0, 0.3, 0).subtract(p.getCenter().add(0, 0.35, 0)), color, 1f);
        level.playSound(null, bed, Reg.sfx("block.essence_flower.sprout"), SoundSource.BLOCKS, 0.9f, 0.9f + level.random.nextFloat() * 0.2f);
    }

    /** Посадить росток: блок нужной формы и эссенция в нём. */
    public static void plant(Level level, BlockPos at, ResourceLocation essence, int quality) {
        level.setBlock(at, EssenceFlowerBlock.shaped(level, essence), Block.UPDATE_ALL);
        EssenceFlowerBlockEntity be = flower(level, at);
        if (be != null) be.set(essence, quality);
    }

    /** Кистью: с первого цветка взять пыльцу, на второй — нанести. */
    static boolean brush(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player, InteractionHand hand, ItemStack brush) {
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be == null) return false;
        if (!ripe(state)) return tell(player, "closed", ChatFormatting.GRAY);
        level.playSound(null, pos, Reg.sfx("block.essence_flower.brush"), SoundSource.PLAYERS, 0.9f, 0.9f + level.random.nextFloat() * 0.2f);
        Pollen has = brush.get(Reg.POLLEN.get());
        if (has == null) {
            brush.set(Reg.POLLEN.get(), new Pollen(be.essence(), be.quality()));
            pollen(level, pos, be.essence(), 6);
            player.displayClientMessage(Component.translatable("message.arcanum.garden.taken", title(level, be.essence(), be.quality())), true);
            return true;
        }
        GardenMath.Child c = GardenMath.cross(Essences.tree(level.registryAccess()), has.essence.toString(), has.quality, be.essence().toString(), be.quality(), level.random.nextDouble(), level.random.nextDouble());
        if (c == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.garden.strangers", Essences.name(has.essence), Essences.name(be.essence())).withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        BlockPos bed = bed(level, pos, REACH, null);
        if (bed == null) return tell(player, "no_soil", ChatFormatting.GOLD);
        if (!pay(level, pos, GardenMath.BRUSH_COST)) return tell(player, "no_ether", ChatFormatting.GOLD);
        sprout(level, bed, c, pos);
        level.setBlock(pos, state.setValue(EssenceFlowerBlock.AGE, GardenMath.RIPE - 1), Block.UPDATE_ALL);
        ResourceLocation id = ResourceLocation.parse(c.essence());
        player.displayClientMessage(Component.translatable("message.arcanum.garden.sprout", title(level, id, c.quality())), true);
        if (!id.equals(has.essence) && !id.equals(be.essence())) Milestones.award(player, "new_breed");
        if (c.quality() == GardenMath.BEST) Milestones.award(player, "wondrous_bloom");
        brush.remove(Reg.POLLEN.get());
        brush.hurtAndBreak(2, player, LivingEntity.getSlotForHand(hand));
        return true;
    }

    private static boolean tell(ServerPlayer player, String what, ChatFormatting color) {
        player.displayClientMessage(Component.translatable("message.arcanum.garden." + what).withStyle(color), true);
        return false;
    }

    // ---------- Урожай ----------

    /** Кристаллы с цветка; сам он не меняется. */
    public static ItemStack crystals(EssenceFlowerBlockEntity be, RandomSource r) {
        return EssenceCrystalItem.of(be.essence()).copyWithCount(GardenMath.harvest(be.quality(), r.nextDouble()));
    }

    /** Собрать: куст возвращается к листьям. */
    public static void reaped(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state.setValue(EssenceFlowerBlock.AGE, GardenMath.AFTER), Block.UPDATE_ALL);
        level.playSound(null, pos, Reg.sfx("block.essence_flower.harvest"), SoundSource.BLOCKS, 0.9f, 0.9f + level.random.nextFloat() * 0.2f);
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be != null) pollen(level, pos, be.essence(), 7);
    }

    static void harvest(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        EssenceFlowerBlockEntity be = flower(level, pos);
        if (be == null || !ripe(state)) return;
        Block.popResource(level, pos, crystals(be, level.random));
        reaped(level, pos, state);
        if (player instanceof ServerPlayer sp) {
            Milestones.award(sp, "first_bloom");
            Scanning.learn(sp, be.essence());
        }
    }

    public static ItemStack seed(ResourceLocation essence, int quality) {
        ItemStack s = new ItemStack(Reg.ESSENCE_SEED.get());
        s.set(Reg.ESSENCE_COMPONENT.get(), essence);
        s.set(Reg.QUALITY.get(), quality);
        return s;
    }

    @SubscribeEvent
    static void onTooltip(ItemTooltipEvent event) {
        Pollen p = event.getItemStack().get(Reg.POLLEN.get());
        Player who = event.getEntity();
        if (p == null || who == null || event.getItemStack().has(DataComponents.HIDE_TOOLTIP)) return;
        event.getToolTip().add(1, Component.translatable("tooltip.arcanum.pollen", title(who.level(), p.essence, p.quality)).withStyle(ChatFormatting.GRAY));
    }
}
