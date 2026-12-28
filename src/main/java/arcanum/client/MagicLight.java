package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Магический свет (п. 4.76), клиент:
 * <ul>
 *   <li>после частиц возвращает обычное смешивание (огоньки {@link FxParticles#ADDITIVE} ставят сложение цветов);</li>
 *   <li>«жизнь» магических блоков: как ванильный animateTick — каждый тик несколько сотен случайных мест вокруг
 *       игрока; у рунных блоков из открытой грани всплывают огоньки, звёздная руда и Шардит искрятся, у Якоря
 *       перемещения огоньки вьются вверх, Ночной огнецвет ночью окружают светлячки, с листвы Серебрянника падают
 *       серебряные блёстки, со мха Изнанки поднимаются споры.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class MagicLight {
    private MagicLight() {}

    /** Сколько случайных мест в кубе ±16 блоков проверяется за тик (у ванилы — 667 и ещё 667 в ±32). */
    public static final int SAMPLES = 800;

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        BossGeoRenderer.onStage(event);
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(true);
        }
    }

    /** Огонёк цвета rgb размера size (1 — обычный) в точке со скоростью. */
    public static void glow(ClientLevel level, int rgb, double x, double y, double z, double vx, double vy, double vz, float size) {
        int a = Math.max(13, Math.min(255, Math.round(size * 128f)));
        level.addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), a << 24 | rgb & 0xFFFFFF), x, y, z, vx, vy, vz);
    }

    @FunctionalInterface
    interface Effect {
        void play(ClientLevel level, BlockPos pos, BlockState state, RandomSource r);
    }

    private static Map<Block, Effect> effects;

    static Map<Block, Effect> effects() {
        if (effects == null) effects = build();
        return effects;
    }

    private static Map<Block, Effect> build() {
        Map<Block, Effect> m = new IdentityHashMap<>();
        m.put(Reg.ETHER_STONE.get(), (l, p, s, r) -> { if (r.nextInt(2) == 0) faceMote(l, p, r, 0xB080FF, 0.7f, 0.006); });
        m.put(Reg.STEADFAST_RUNE.get(), (l, p, s, r) -> faceMote(l, p, r, 0xC8A8FF, 0.8f, 0.008));
        m.put(Reg.NODE_STONE.get(), (l, p, s, r) -> faceMote(l, p, r, 0xB080FF, 0.9f, 0.012));
        m.put(Reg.TRAP_RUNE.get(), (l, p, s, r) -> {
            if (s.getValue(arcanum.underside.TrapRuneBlock.LIT)) up(l, p, r, 0xD0B0FF, 1.0f, 0.03);
        });
        Effect weave = (l, p, s, r) -> {
            if (s.getValue(arcanum.underside.WeaveCellBlock.LIT)) up(l, p, r, 0xFFD870, 0.9f, 0.02);
        };
        m.put(Reg.WEAVE_ANCHOR.get(), weave);
        m.put(Reg.WEAVE_NODE.get(), weave);
        m.put(Reg.TRAVEL_ANCHOR.get(), (l, p, s, r) -> { // огоньки вьются вверх по спирали над якорем
            if (!l.getBlockState(p.above()).isAir()) return;
            double a = r.nextDouble() * Math.PI * 2;
            glow(l, r.nextBoolean() ? 0x7FE8FF : 0xFFE6A0, p.getX() + 0.5 + Math.cos(a) * 0.45, p.getY() + 1.05, p.getZ() + 0.5 + Math.sin(a) * 0.45,
                    -Math.sin(a) * 0.02, 0.035 + r.nextDouble() * 0.02, Math.cos(a) * 0.02, 1.0f);
        });
        m.put(Reg.STAR_ORE.get(), (l, p, s, r) -> twinkle(l, p, r, r.nextBoolean() ? 0xFFE8A0 : 0xFFFFFF, 0.55f));
        Reg.SHARDITE.forEach((essence, block) -> {
            int c = arcanum.mob.Shardback.COLORS[Math.max(0, arcanum.world.logic.SharditeMath.PRIMARY.indexOf(essence))];
            m.put(block.get(), (l, p, s, r) -> {
                if (r.nextInt(2) == 0) glow(l, c, p.getX() + 0.2 + r.nextDouble() * 0.6, p.getY() + 0.2 + r.nextDouble() * 0.6,
                        p.getZ() + 0.2 + r.nextDouble() * 0.6, 0, 0.004, 0, 0.6f);
            });
        });
        m.put(Reg.NIGHT_BLOOM.get(), (l, p, s, r) -> { // светлячки вокруг огнецвета ночью
            if (!s.getValue(arcanum.world.WorldFinds.NightBloom.LIT)) return;
            for (int i = 0; i < 2; i++) {
                glow(l, r.nextBoolean() ? 0xE8FF90 : 0xFFF2A0, p.getX() + 0.5 + (r.nextDouble() - 0.5) * 1.8, p.getY() + 0.3 + r.nextDouble() * 1.1,
                        p.getZ() + 0.5 + (r.nextDouble() - 0.5) * 1.8, 0, 0, 0, 0.7f);
            }
        });
        m.put(Reg.PURITY_FLOWER.get(), (l, p, s, r) -> glow(l, 0xF4FFF8, p.getX() + 0.3 + r.nextDouble() * 0.4, p.getY() + 0.5,
                p.getZ() + 0.3 + r.nextDouble() * 0.4, 0, 0.02, 0, 0.6f));
        m.put(Reg.SILVERWOOD_LEAVES.get(), (l, p, s, r) -> { // серебряные блёстки падают с листвы
            if (r.nextInt(6) != 0 || !l.getBlockState(p.below()).isAir()) return;
            glow(l, r.nextBoolean() ? 0xDFF6FF : 0xBFF4FF, p.getX() + r.nextDouble(), p.getY() - 0.05, p.getZ() + r.nextDouble(),
                    (r.nextDouble() - 0.5) * 0.01, -0.025, (r.nextDouble() - 0.5) * 0.01, 0.5f);
        });
        m.put(Reg.UNDERSIDE_MOSS.get(), (l, p, s, r) -> {
            if (r.nextInt(3) == 0 && l.getBlockState(p.above()).isAir()) {
                glow(l, 0x8FF0E0, p.getX() + r.nextDouble(), p.getY() + 1.05, p.getZ() + r.nextDouble(), 0, 0.012, 0, 0.5f);
            }
        });
        return m;
    }

    /** Огонёк из случайной открытой грани блока: всплывает от неё и чуть вверх. */
    static void faceMote(ClientLevel l, BlockPos p, RandomSource r, int rgb, float size, double speed) {
        Direction d = Direction.values()[r.nextInt(6)];
        if (l.getBlockState(p.relative(d)).isSolidRender(l, p.relative(d))) return;
        Vec3 n = Vec3.atLowerCornerOf(d.getNormal());
        double u = r.nextDouble() - 0.5, v = r.nextDouble() - 0.5;
        Vec3 c = Vec3.atCenterOf(p).add(n.scale(0.52));
        Vec3 at = switch (d.getAxis()) {
            case X -> c.add(0, u * 0.8, v * 0.8);
            case Y -> c.add(u * 0.8, 0, v * 0.8);
            case Z -> c.add(u * 0.8, v * 0.8, 0);
        };
        glow(l, rgb, at.x, at.y, at.z, n.x * speed, n.y * speed + 0.006, n.z * speed, size);
    }

    /** Огонёк поднимается с верха блока. */
    static void up(ClientLevel l, BlockPos p, RandomSource r, int rgb, float size, double speed) {
        if (l.getBlockState(p.above()).isSolidRender(l, p.above())) return;
        glow(l, rgb, p.getX() + 0.25 + r.nextDouble() * 0.5, p.getY() + 1.02, p.getZ() + 0.25 + r.nextDouble() * 0.5, 0, speed, 0, size);
    }

    /** Искорка на открытой грани (руда): почти неподвижна, вспыхивает и гаснет. */
    static void twinkle(ClientLevel l, BlockPos p, RandomSource r, int rgb, float size) {
        Direction d = Direction.values()[r.nextInt(6)];
        if (l.getBlockState(p.relative(d)).isSolidRender(l, p.relative(d))) return;
        Vec3 n = Vec3.atLowerCornerOf(d.getNormal());
        double u = r.nextDouble() - 0.5, v = r.nextDouble() - 0.5;
        Vec3 c = Vec3.atCenterOf(p).add(n.scale(0.53));
        Vec3 at = switch (d.getAxis()) {
            case X -> c.add(0, u * 0.85, v * 0.85);
            case Y -> c.add(u * 0.85, 0, v * 0.85);
            case Z -> c.add(u * 0.85, v * 0.85, 0);
        };
        glow(l, rgb, at.x, at.y, at.z, n.x * 0.002, n.y * 0.002, n.z * 0.002, size);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        Map<Block, Effect> map = effects();
        RandomSource r = level.random;
        BlockPos c = mc.player.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < SAMPLES; i++) {
            m.set(c.getX() + r.nextInt(33) - 16, c.getY() + r.nextInt(33) - 16, c.getZ() + r.nextInt(33) - 16);
            BlockState s = level.getBlockState(m);
            Effect fx = map.get(s.getBlock());
            if (fx != null) fx.play(level, m.immutable(), s, r);
        }
    }
}
