package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.CommonHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Печати тиров 2–3 (8.3): Замена, Стазис, Шаг ветра, Оберег, Цепь молний, Возведение, Перенос. Печати «за блок»
 * возвращают число блоков (столько раз списывается цена), остальные — 1 при успехе и 0 при неудаче.
 */
public final class AdvancedSigils {
    private AdvancedSigils() {}

    public static final double REACH = 8;
    public static final double STASIS_RANGE = 16;
    public static final int STASIS_TICKS = 30;
    public static final double WIND_STEP = 10;
    /** После Шага ветра падение не ранит 3 секунды. */
    public static final int WIND_GRACE = 60;
    public static final int WARD_TICKS = 25;
    public static final double WARD_RADIUS = 2.5;
    public static final double CHAIN_RANGE = 16;
    public static final double CHAIN_JUMP = 6;
    public static final int CHAIN_TARGETS = 5;
    public static final float CHAIN_DAMAGE = 6f;
    public static final int RAISE_LENGTH = 5;

    public static final String WARD_KEY = "arcanum_ward_until";
    public static final String WARD_RADIUS_KEY = "arcanum_ward_radius";
    public static final String WIND_KEY = "arcanum_wind_step_until";

    // ---------- Общее ----------

    @Nullable
    private static BlockHitResult pickBlock(Player player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));
        BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /** Живая цель под прицелом (не сам игрок), не дальше стены. */
    @Nullable
    public static LivingEntity pickEntity(Player player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));
        BlockHitResult wall = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (wall.getType() == HitResult.Type.BLOCK) end = wall.getLocation();
        AABB box = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, box,
                e -> e instanceof LivingEntity && e.isAlive() && e != player && !e.isSpectator() && mayTouch(player, e), eye.distanceToSqr(end));
        return hit != null && hit.getEntity() instanceof LivingEntity l ? l : null;
    }

    /**
     * Можно ли тронуть это существо магией (п. 4.148): другого игрока — только если бой между игроками разрешён миром и командой.
     * Ванильная проверка стоит на самом уроне и видит бьющего; у «тихих» печатей его нет, а замедление и толчок уроном не считаются.
     */
    public static boolean mayTouch(@Nullable Entity caster, Entity e) {
        return e == caster || !(caster instanceof Player p) || !(e instanceof Player other) || p.canHarmPlayer(other);
    }

    /** Блок для Замены и Возведения — из второй руки. */
    @Nullable
    private static BlockState offhandBlock(Player player) {
        ItemStack off = player.getOffhandItem();
        return off.getItem() instanceof BlockItem bi ? bi.getBlock().defaultBlockState() : null;
    }

    private static int offhandSupply(Player player) {
        return player.getAbilities().instabuild ? Integer.MAX_VALUE : player.getOffhandItem().getCount();
    }

    private static void takeOffhand(Player player) {
        if (!player.getAbilities().instabuild) player.getOffhandItem().shrink(1);
    }

    /** Плоскость поперёк оси: смещения (0,0) первым, дальше — по расстоянию от центра. */
    private static List<BlockPos> plane(BlockPos center, Direction.Axis axis, int radius) {
        List<BlockPos> out = new ArrayList<>();
        for (int a = -radius; a <= radius; a++) for (int b = -radius; b <= radius; b++) {
            out.add(switch (axis) {
                case X -> center.offset(0, a, b);
                case Y -> center.offset(a, 0, b);
                case Z -> center.offset(a, b, 0);
            });
        }
        out.sort(Comparator.comparingInt(p -> p.distManhattan(center)));
        return out;
    }

    private static ItemStack tool(ServerLevel level, List<SigilMod> mods) {
        ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
        var enchants = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        if (mods.contains(SigilMod.LUCK)) tool.enchant(enchants.getOrThrow(Enchantments.FORTUNE), 3);
        if (mods.contains(SigilMod.SILK_TOUCH)) tool.enchant(enchants.getOrThrow(Enchantments.SILK_TOUCH), 1);
        return tool;
    }

    // ---------- Замена (тир 2) ----------

    /**
     * Блоки того же вида, что под прицелом, — в блок из второй руки. Зона 1×1, с Расширением 3×3, с Расширением и Силой
     * 5×5 (8.3: «зона 1×1 … 5×5»). Снятые блоки — в инвентарь игрока. По силам — как у Разлома (железная кирка).
     */
    public static int exchange(ServerPlayer player, float power, List<SigilMod> mods, int limit) {
        ServerLevel level = player.serverLevel();
        BlockState into = offhandBlock(player);
        if (into == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.sigil_need_block"), true);
            return 0;
        }
        BlockHitResult hit = pickBlock(player, REACH + (mods.contains(SigilMod.PRECISION) ? 4 : 0));
        if (hit == null) return 0;
        Block target = level.getBlockState(hit.getBlockPos()).getBlock();
        if (target == into.getBlock()) return 0;
        int radius = mods.contains(SigilMod.WIDEN) ? (mods.contains(SigilMod.POWER) ? 2 : 1) : 0;
        ItemStack tool = tool(level, mods);
        int done = 0;
        for (BlockPos p : plane(hit.getBlockPos(), hit.getDirection().getAxis(), radius)) {
            if (done >= limit || offhandSupply(player) <= 0) break;
            BlockState state = level.getBlockState(p);
            if (state.getBlock() != target || !Casting.canRift(level, p, state, tool)) continue;
            if (CommonHooks.fireBlockBreak(level, player.gameMode.getGameModeForPlayer(), player, p, state).isCanceled()) continue;
            BlockEntity be = level.getBlockEntity(p);
            if (!player.isCreative()) {
                for (ItemStack drop : Block.getDrops(state, level, p, be, player, tool)) {
                    if (!player.getInventory().add(drop)) player.drop(drop, false);
                }
            }
            level.setBlockAndUpdate(p, into);
            takeOffhand(player);
            crumbs(level, p, state); // п. 4.74: прежний блок осыпается крошками
            arcanum.core.Fx.sigil(level, StaffParts.Sigil.EXCHANGE, arcanum.core.SigilArt.ACT, Vec3.atCenterOf(p), Vec3.atLowerCornerOf(hit.getDirection().getNormal()),
                    p.distManhattan(hit.getBlockPos()));
            done++;
        }
        if (done > 0) arcanum.core.Fx.sigil(level, StaffParts.Sigil.EXCHANGE, arcanum.core.SigilArt.END, Vec3.atCenterOf(hit.getBlockPos()),
                Vec3.atLowerCornerOf(hit.getDirection().getNormal()), done > 1 ? radius + 0.5f : 0.5f);
        if (done > 0 && !mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, hit.getBlockPos(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.4f, 1.18f);
        }
        return done;
    }

    // ---------- Стазис (тир 2, 5 эфира/сек) ----------

    /** Моб под прицелом (до 16, с Точностью — 24) замирает; эффект продлевается каждую секунду удержания. */
    public static int stasis(ServerPlayer player, float power, List<SigilMod> mods) {
        LivingEntity target = pickEntity(player, STASIS_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1));
        if (target == null || target instanceof Player) return 0;
        int ticks = Math.round(STASIS_TICKS * power);
        target.addEffect(new MobEffectInstance(Reg.STASIS, ticks, 0, false, true), player);
        arcanum.core.Fx.sigil(player.serverLevel(), StaffParts.Sigil.STASIS, arcanum.core.SigilArt.ACT, target.position(), new Vec3(target.getId(), target.getBbWidth(), ticks),
                target.getBbHeight());
        return 1;
    }

    // ---------- Шаг ветра (тир 2) ----------

    /** Рывок до 10 блоков (× сила) по взгляду — до первой преграды; падение после рывка 3 секунды не ранит. */
    public static int windStep(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        Vec3 dir = player.getLookAngle();
        double max = WIND_STEP * power;
        Vec3 from = player.position();
        Vec3 best = from;
        for (double d = 0.25; d <= max; d += 0.25) {
            Vec3 at = from.add(dir.scale(d));
            if (!level.noCollision(player, player.getBoundingBox().move(at.subtract(from)))) break;
            best = at;
        }
        if (best.distanceTo(from) < 1.0) return 0;
        arcanum.core.Fx.sigil(level, StaffParts.Sigil.WIND_STEP, arcanum.core.SigilArt.ACT, from, best.subtract(from), 1f);
        player.teleportTo(best.x, best.y, best.z);
        player.resetFallDistance();
        player.getPersistentData().putLong(WIND_KEY, level.getGameTime() + WIND_GRACE);
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, player.blockPosition(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.7f, 1.1f);
        return 1;
    }

    public static boolean windGrace(Player player) {
        return player.level().getGameTime() <= player.getPersistentData().getLong(WIND_KEY);
    }

    // ---------- Оберег (тир 2, 4 эфира/сек) ----------

    /** Пока держишь печать — снаряды, долетевшие до игрока, гаснут. С Расширением щит шире на блок. */
    public static int ward(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        player.getPersistentData().putLong(WARD_KEY, level.getGameTime() + WARD_TICKS);
        player.getPersistentData().putDouble(WARD_RADIUS_KEY, WARD_RADIUS + (mods.contains(SigilMod.WIDEN) ? 1 : 0));
        arcanum.core.Fx.sigil(level, StaffParts.Sigil.WARD, arcanum.core.SigilArt.ACT, player.position(), new Vec3(player.getId(), 0, 0),
                (float) player.getPersistentData().getDouble(WARD_RADIUS_KEY));
        return 1;
    }

    public static boolean warded(Player player) {
        return player.level().getGameTime() <= player.getPersistentData().getLong(WARD_KEY);
    }

    // ---------- Цепь молний (тир 3) ----------

    /**
     * Молния в цель под прицелом и дальше — в ближайших (до 6 блоков от прошлой) до 5 целей, с Расширением — до 7.
     * Урон 6 × сила. Игроков и чужих питомцев не трогает. С Тишиной цели не знают, кто ударил.
     */
    public static int chainLightning(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        LivingEntity first = pickEntity(player, CHAIN_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1));
        if (first == null || !chainable(player, first)) return 0;
        int max = CHAIN_TARGETS + (mods.contains(SigilMod.WIDEN) ? 2 : 0);
        DamageSource source = mods.contains(SigilMod.SILENCE) ? level.damageSources().magic()
                : level.damageSources().indirectMagic(player, player);
        Set<Entity> hit = new HashSet<>();
        Vec3 from = Casting.tip(player);
        LivingEntity current = first;
        while (current != null && hit.size() < max) {
            hit.add(current);
            Vec3 to = current.getBoundingBox().getCenter();
            arcanum.core.Fx.sigil(level, StaffParts.Sigil.CHAIN_LIGHTNING, arcanum.core.SigilArt.ACT, from, to.subtract(from), hit.size() - 1);
            current.hurt(source, CHAIN_DAMAGE * power);
            from = to;
            LivingEntity last = current;
            current = level.getEntitiesOfClass(LivingEntity.class, last.getBoundingBox().inflate(CHAIN_JUMP),
                            e -> e.isAlive() && !hit.contains(e) && chainable(player, e) && e.distanceTo(last) <= CHAIN_JUMP)
                    .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(last))).orElse(null);
        }
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, first.blockPosition(), Reg.sfx("fx.blast"), SoundSource.PLAYERS, 0.6f, 1.13f);
        }
        return 1;
    }

    static boolean chainable(Player caster, LivingEntity e) {
        if (e == caster || e instanceof Player) return false;
        return !(e instanceof OwnableEntity own && own.getOwnerUUID() != null);
    }

    // ---------- Возведение (тир 3, 1 эфир/блок) ----------

    /**
     * Столб из блока второй руки от грани под прицелом наружу — 5 блоков (× сила); с Расширением — стена в 3 блока
     * шириной. Ставит только в заменяемое место, где никто не стоит.
     */
    public static int raise(ServerPlayer player, float power, List<SigilMod> mods, int limit) {
        ServerLevel level = player.serverLevel();
        BlockState block = offhandBlock(player);
        if (block == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.sigil_need_block"), true);
            return 0;
        }
        BlockHitResult hit = pickBlock(player, REACH + (mods.contains(SigilMod.PRECISION) ? 4 : 0));
        if (hit == null) return 0;
        Direction out = hit.getDirection();
        Direction side = out.getAxis().isVertical() ? player.getDirection().getClockWise() : out.getClockWise();
        int half = mods.contains(SigilMod.WIDEN) ? 1 : 0;
        int length = Math.max(1, Math.round(RAISE_LENGTH * power));
        BlockPos start = hit.getBlockPos().relative(out);
        int done = 0, tall = 0;
        for (int w = -half; w <= half; w++) {
            for (int i = 0; i < length; i++) {
                if (done >= limit || offhandSupply(player) <= 0) break;
                BlockPos p = start.relative(out, i).relative(side, w);
                if (!level.getBlockState(p).canBeReplaced()) break;
                if (!level.isUnobstructed(block, p, CollisionContext.empty()) || !block.canSurvive(level, p)) break;
                level.setBlockAndUpdate(p, block);
                takeOffhand(player);
                crumbs(level, p, block); // п. 4.74: камень поднимается, осыпая крошки
                arcanum.core.Fx.sigil(level, StaffParts.Sigil.RAISE, arcanum.core.SigilArt.ACT, Vec3.atCenterOf(p), Vec3.atLowerCornerOf(out.getNormal()), i);
                done++;
                tall = Math.max(tall, i + 1);
            }
        }
        Vec3 up = Vec3.atLowerCornerOf(out.getNormal());
        if (done > 0) arcanum.core.Fx.sigil(level, StaffParts.Sigil.RAISE, arcanum.core.SigilArt.END, Vec3.atCenterOf(start).subtract(up.scale(0.5)), up.scale(tall), 1f);
        if (done > 0 && !mods.contains(SigilMod.SILENCE)) level.playSound(null, start, block.getSoundType().getPlaceSound(), SoundSource.PLAYERS, 1f, 0.8f);
        return done;
    }

    // ---------- Перенос (тир 3) ----------

    /** Телепорт на свой Якорь перемещения (ПКМ по якорю пустой рукой), в любом измерении. */
    public static int transfer(ServerPlayer player, float power, List<SigilMod> mods) {
        if (!player.hasData(Reg.ANCHOR.get())) {
            player.displayClientMessage(Component.translatable("message.arcanum.anchor_none"), true);
            return 0;
        }
        var anchor = player.getData(Reg.ANCHOR.get());
        ServerLevel target = player.server.getLevel(anchor.dimension());
        if (target == null || !target.getBlockState(anchor.pos()).is(Reg.TRAVEL_ANCHOR.get())) {
            player.displayClientMessage(Component.translatable("message.arcanum.anchor_missing"), true);
            return 0;
        }
        ServerLevel from = player.serverLevel();
        arcanum.core.Fx.sigil(from, StaffParts.Sigil.TRANSFER, arcanum.core.SigilArt.ACT, player.position(), Vec3.ZERO, 1f);
        BlockPos p = anchor.pos().above();
        player.teleportTo(target, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, player.getYRot(), player.getXRot());
        player.resetFallDistance();
        arcanum.core.Fx.sigil(target, StaffParts.Sigil.TRANSFER, arcanum.core.SigilArt.ACT, new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5), new Vec3(1, 0, 0), 1f);
        if (!mods.contains(SigilMod.SILENCE)) target.playSound(null, p, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 1f);
        return 1;
    }

    /** Крошки блока (п. 4.74) — частицы его разлома по объёму, без звука (звук у печати свой). */
    static void crumbs(ServerLevel level, BlockPos p, BlockState state) {
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, state),
                p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 16, 0.3, 0.3, 0.3, 0.1);
    }
}
