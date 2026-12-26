package arcanum.abyss;

import arcanum.ArcanumMod;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Theme;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/** Кто живёт на этажах Бездны (п. 4.145): по три вида на пятёрку этажей и по стражу печати; с глубиной крепче и злее. */
public final class AbyssFoes {
    private AbyssFoes() {}

    /** Метка своих существ: такие не сохраняются между запусками и исчезают вместе с этажом. */
    public static final String TAG = "arcanum.abyss";
    private static final ResourceLocation DEPTH = ArcanumMod.rl("abyss_depth"), ELITE = ArcanumMod.rl("abyss_elite"), FURY = ArcanumMod.rl("abyss_fury");

    public static List<EntityType<? extends Mob>> kinds(Theme t) {
        return switch (t) {
            case VAULT -> List.of(EntityType.SKELETON, Reg.LIVING_TOME.get(), Reg.WHISPERER.get());
            case SUNKEN -> List.of(EntityType.DROWNED, Reg.MIRE_LURKER.get(), Reg.CREEPING_SLIME.get());
            case ROOTS -> List.of(EntityType.SPIDER, EntityType.BOGGED, Reg.CORRUPTED_BEAST.get());
            case EMBER -> List.of(EntityType.WITHER_SKELETON, EntityType.MAGMA_CUBE, EntityType.BLAZE);
            case CRYSTAL -> List.of(EntityType.STRAY, Reg.SHARDBACK.get(), Reg.STORM_WISP.get());
            case HOLLOW -> List.of(Reg.VEIL_STALKER.get(), Reg.WHISPERER.get(), Reg.CORRUPTED_BEAST.get());
        };
    }

    /** Страж печати: крупнее своих и втрое живучее. */
    public static EntityType<? extends Mob> elite(Theme t) {
        return switch (t) {
            case VAULT -> Reg.THRESHOLD_SENTINEL.get();
            case SUNKEN -> Reg.MIRE_LURKER.get();
            case ROOTS, HOLLOW -> Reg.VEIL_STALKER.get();
            case EMBER -> Reg.ASH_REVENANT.get();
            case CRYSTAL -> Reg.SHARDBACK.get();
        };
    }

    @Nullable
    public static Mob spawn(ServerLevel level, EntityType<? extends Mob> type, Vec3 at, int floor, boolean elite, boolean fury, @Nullable LivingEntity target) {
        Mob m = type.create(level);
        if (m == null) return null;
        RandomSource r = level.random;
        m.moveTo(at.x, at.y, at.z, r.nextFloat() * 360, 0);
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(m, level, level.getCurrentDifficultyAt(BlockPos.containing(at)), MobSpawnType.STRUCTURE, null);
        m.addTag(TAG);
        m.setPersistenceRequired();
        toughen(m, AbyssMath.health(floor), AbyssMath.damage(floor));
        if (elite) {
            add(m, Attributes.SCALE, ELITE, 0.3);
            add(m, Attributes.MAX_HEALTH, ELITE, 2);
            add(m, Attributes.ATTACK_DAMAGE, ELITE, 0.25);
            add(m, Attributes.KNOCKBACK_RESISTANCE, ELITE, 0.6, AttributeModifier.Operation.ADD_VALUE);
        }
        if (fury) {
            add(m, Attributes.MOVEMENT_SPEED, FURY, 0.25);
            add(m, Attributes.FLYING_SPEED, FURY, 0.25);
        }
        m.setHealth(m.getMaxHealth());
        level.addFreshEntityWithPassengers(m);
        for (Entity p : m.getIndirectPassengers()) p.addTag(TAG);
        if (target != null) m.setTarget(target);
        return m;
    }

    /** Глубина: здоровье и урон во столько раз. */
    static void toughen(LivingEntity e, double health, double damage) {
        add(e, Attributes.MAX_HEALTH, DEPTH, health - 1);
        add(e, Attributes.ATTACK_DAMAGE, DEPTH, damage - 1);
        e.setHealth(e.getMaxHealth());
    }

    private static void add(LivingEntity e, Holder<Attribute> a, ResourceLocation id, double share) {
        add(e, a, id, share, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static void add(LivingEntity e, Holder<Attribute> a, ResourceLocation id, double v, AttributeModifier.Operation op) {
        var i = e.getAttribute(a);
        if (i != null) i.addOrReplacePermanentModifier(new AttributeModifier(id, v, op));
    }
}
