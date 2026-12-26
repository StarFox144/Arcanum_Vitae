package arcanum.world.ores;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Supplier;

/**
 * Руда или блок материала с искрами у открытых граней (п. 4.108): люминит светится и роняет мятные блёстки,
 * грозовой кварц искрит в грозу (в дождь — изредка, в ясную погоду — нет).
 */
public class GlowingOreBlock extends DropExperienceBlock {
    public enum Mode { ALWAYS, STORM }

    private final Supplier<? extends ParticleOptions> particle;
    private final Mode mode;
    private final int chance;

    public GlowingOreBlock(IntProvider xp, Properties properties, Supplier<? extends ParticleOptions> particle, Mode mode, int chance) {
        super(xp, properties);
        this.particle = particle;
        this.mode = mode;
        this.chance = chance;
    }

    /** Сколько попыток искры за тик клиента: 0 — нет. */
    public static int sparks(Mode mode, boolean raining, boolean thundering) {
        if (mode == Mode.ALWAYS) return 1;
        if (thundering) return 3;
        return raining ? 1 : 0;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int n = sparks(mode, level.isRaining(), arcanum.event.WorldEvents.stormy(level));
        int odds = mode == Mode.STORM && !arcanum.event.WorldEvents.stormy(level) ? chance * 4 : chance;
        for (int i = 0; i < n; i++) {
            if (random.nextInt(odds) != 0) continue;
            Direction d = Direction.getRandom(random);
            BlockPos side = pos.relative(d);
            if (level.getBlockState(side).isSolidRender(level, side)) continue;
            double x = pos.getX() + 0.5 + d.getStepX() * 0.55 + (d.getStepX() == 0 ? random.nextDouble() - 0.5 : 0);
            double y = pos.getY() + 0.5 + d.getStepY() * 0.55 + (d.getStepY() == 0 ? random.nextDouble() - 0.5 : 0);
            double z = pos.getZ() + 0.5 + d.getStepZ() * 0.55 + (d.getStepZ() == 0 ? random.nextDouble() - 0.5 : 0);
            level.addParticle(particle.get(), x, y, z, d.getStepX() * 0.02, d.getStepY() * 0.02 + 0.01, d.getStepZ() * 0.02);
        }
    }
}
