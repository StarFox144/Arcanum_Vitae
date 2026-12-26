package arcanum.event;

import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import arcanum.staff.AuralStandBlockEntity;
import arcanum.staff.EtherStore;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Эфирная буря (п. 4.142): аура прибывает вчетверо быстрее, посохи под открытым небом заряжаются сами, а молнии бьют в узлы
 * силы. Узел от удара наполняется, роняет кристаллы своих эссенций и какое-то время искрит — тогда бурю можно набрать в бутылку.
 * Громоотвод притягивает молнию к себе; стойка под ним заряжает посох.
 */
public final class EtherStorm {
    private EtherStorm() {}

    public static final int COLOR = 0xB49CFF;
    private static final float DAMAGE = 5f;
    private static final double HIT = 2.6;
    /** Громоотвод ловит молнию с такого расстояния и отдаёт стойке в стольких блоках под собой. */
    private static final int ROD = 12, STAND = 5;
    private static final float STAND_CHARGE = 60f;

    static void tick(ServerLevel level, long age) {
        if (age < EventMath.FADE / 2) return;
        for (ServerPlayer p : List.copyOf(level.players())) {
            if (p.isSpectator()) continue;
            if (level.random.nextInt(EventMath.BOLT_EVERY) == 0) bolt(level, p);
            if (age % 20 == 0 && level.canSeeSky(p.blockPosition().above())) charge(p, EventMath.STORM_CHARGE);
        }
    }

    /** Молния где-то рядом с игроком: две из трёх — в узел силы, если он под открытым небом. */
    public static void bolt(ServerLevel level, ServerPlayer p) {
        RandomSource r = level.random;
        List<AuraNode> nodes = level.getEntitiesOfClass(AuraNode.class, p.getBoundingBox().inflate(EventMath.BOLT_REACH),
                n -> n.nodeType() != NodeType.SILENT && !n.charged() && level.canSeeSky(n.blockPosition()));
        if (!nodes.isEmpty() && r.nextInt(3) < 2) {
            strike(level, nodes.get(r.nextInt(nodes.size())));
            return;
        }
        double a = r.nextDouble() * Mth.TWO_PI, d = EventMath.BOLT_NEAR + r.nextDouble() * 22;
        BlockPos at = p.blockPosition().offset((int) (Math.cos(a) * d), 0, (int) (Math.sin(a) * d));
        if (level.hasChunkAt(at)) strike(level, level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, at));
    }

    /** Удар в узел: кристаллы, полный запас и заряд для бутылки. */
    public static void strike(ServerLevel level, AuraNode node) {
        flash(level, node.position().add(0, 0.4, 0), 1.2f);
        node.charge();
        hurt(level, node.position());
    }

    /** Удар в землю; громоотвод поблизости забирает его себе. */
    public static void strike(ServerLevel level, BlockPos at) {
        BlockPos rod = rod(level, at);
        Vec3 to = rod != null ? Vec3.atBottomCenterOf(rod).add(0, 1, 0) : Vec3.atBottomCenterOf(at);
        flash(level, to, 1f);
        if (rod == null) {
            hurt(level, to);
            return;
        }
        if (level.getBlockState(rod).getBlock() instanceof LightningRodBlock b) b.onLightningStrike(level.getBlockState(rod), level, rod);
        for (BlockPos p : BlockPos.betweenClosed(rod.offset(-2, -STAND, -2), rod.offset(2, 0, 2)))
            if (level.getBlockEntity(p) instanceof AuralStandBlockEntity stand && stand.infuse(STAND_CHARGE)) {
                Fx.send(level, Fx.Kind.ARC, to, Vec3.atCenterOf(p).subtract(to), COLOR, 1f);
                break;
            }
    }

    @Nullable
    private static BlockPos rod(ServerLevel level, BlockPos at) {
        BlockPos best = null;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-ROD, 0, -ROD), at.offset(ROD, 0, ROD))) {
            if (!level.hasChunkAt(p)) continue;
            BlockPos top = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, p).below();
            if (level.getBlockState(top).getBlock() instanceof LightningRodBlock && (best == null || top.distSqr(at) < best.distSqr(at))) best = top.immutable();
        }
        return best;
    }

    private static void flash(ServerLevel level, Vec3 to, float strength) {
        Fx.send(level, Fx.Kind.SKY_BOLT, to, COLOR, strength);
        level.playSound(null, to.x, to.y, to.z, Reg.sfx("event.ether_storm.bolt"), SoundSource.WEATHER, 4f, 0.9f + level.random.nextFloat() * 0.2f);
    }

    private static void hurt(ServerLevel level, Vec3 at) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(HIT)))
            if (e.position().distanceTo(at) <= HIT + 1) e.hurt(level.damageSources().lightningBolt(), DAMAGE);
    }

    /** Долить эфир посохам игрока, не больше amount на всех. */
    public static float charge(Player player, float amount) {
        float left = amount;
        for (int i = 0; i < player.getInventory().getContainerSize() && left > 1e-3f; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!(s.getItem() instanceof StaffItem)) continue;
            float ether = EtherStore.ether(s), add = Math.min(left, EtherStore.capacity(s) - ether);
            if (add <= 0) continue;
            EtherStore.set(s, ether + add);
            left -= add;
        }
        return amount - left;
    }
}
