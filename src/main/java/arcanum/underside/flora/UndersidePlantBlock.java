package arcanum.underside.flora;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Растение Изнанки (п. 4.99): куст крестом, который растёт только на своей почве (тег) и может испускать
 * частицы — споры светоноса, пузырьки студенистой луковицы, пепел чертополоха.
 */
public class UndersidePlantBlock extends BushBlock {
    public static final MapCodec<UndersidePlantBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            TagKey.codec(Registries.BLOCK).fieldOf("soil").forGetter(b -> b.soil),
            Codec.DOUBLE.fieldOf("height").forGetter(b -> b.height),
            Codec.STRING.fieldOf("motes").forGetter(b -> b.motes),
            propertiesCodec()).apply(i, UndersidePlantBlock::new));

    private final TagKey<Block> soil;
    private final double height;
    private final String motes;
    private final VoxelShape shape;

    /**
     * @param soil   тег почвы, на которой растение стоит
     * @param height высота рамки выделения в пикселях (1–16)
     * @param motes  частицы: {@code none}, {@code spores}, {@code bubbles}, {@code ash}
     */
    public UndersidePlantBlock(TagKey<Block> soil, double height, String motes, Properties properties) {
        super(properties);
        this.soil = soil;
        this.height = height;
        this.motes = motes;
        this.shape = Block.box(3, 0, 3, 13, height, 13);
    }

    public TagKey<Block> soil() {
        return soil;
    }

    @Override
    protected MapCodec<? extends BushBlock> codec() {
        return CODEC;
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(soil);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Vec3 off = state.getOffset(level, pos);
        return shape.move(off.x, off.y, off.z);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        ParticleOptions p;
        int chance;
        switch (motes) {
            case "spores" -> { p = arcanum.core.Fx.mote(0x6FD8E8, 0.7f); chance = 14; }
            case "bubbles" -> { p = ParticleTypes.BUBBLE_POP; chance = 10; }
            case "ash" -> { p = ParticleTypes.WHITE_ASH; chance = 6; }
            default -> { return; }
        }
        if (random.nextInt(chance) != 0) return;
        double x = pos.getX() + 0.3 + random.nextDouble() * 0.4;
        double y = pos.getY() + height / 16.0 * (0.5 + random.nextDouble() * 0.5);
        double z = pos.getZ() + 0.3 + random.nextDouble() * 0.4;
        level.addParticle(p, x, y, z, (random.nextDouble() - 0.5) * 0.01, 0.015 + random.nextDouble() * 0.02, (random.nextDouble() - 0.5) * 0.01);
    }
}
