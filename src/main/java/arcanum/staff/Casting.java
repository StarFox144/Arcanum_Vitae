package arcanum.staff;

import arcanum.aura.AuraNode;
import arcanum.aura.ChunkAura;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Действие печатей тира 1 (раздел 8.3) и вытягивание эссенций из узла (раздел 7.3). Всё — на сервере.
 * Печати тира 1 Скверны не оставляют: по разделу 13.1 её даёт только «подсос» ауры при нехватке эфира (тир 2+).
 */
public final class Casting {
    private Casting() {}

    public static final double RIFT_RANGE = 8;
    public static final double GUST_RANGE = 6;
    public static final double LANTERN_RANGE = 16;
    public static final double NODE_RANGE = 6;
    /** Узел, опустошённый до нуля, гибнет с этим шансом и выбрасывает Скверну (раздел 7.3). */
    public static final float NODE_DEATH_CHANCE = 0.25f;
    public static final float NODE_DEATH_CORRUPTION = 10f;

    /** Корона Безмолвия (20.3): +30 % к силе всех печатей. */
    public static final float CROWN_POWER = 1.3f;

    public static float powerFactor(net.minecraft.world.entity.player.Player player) {
        return arcanum.warp.Warp.hasCrown(player) ? CROWN_POWER : 1f;
    }

    /** Печати молчат: рядом Безмолвный узел (7.3) или Глушитель Безмолвного Хора (19.3). */
    public static boolean silenced(net.minecraft.world.entity.player.Player player) {
        return AuraNode.silenced(player.level(), player.position()) || arcanum.boss.ChoirSinger.silences(player.level(), player.position())
                || arcanum.boss.ChoirSinger.hushed(player);
    }

    /**
     * Применяет активную печать. Эфир списывается только при успехе.
     *
     * @return false — печати нет, эфира не хватает или применить некуда
     */
    public static boolean cast(ServerPlayer player, ItemStack staff) {
        StaffData data = StaffItem.data(staff);
        Sigil sigil = data.activeSigil();
        if (sigil == null) {
            player.displayClientMessage(Component.translatable("message.arcanum.staff_no_sigil"), true);
            return false;
        }
        // Безмолвный узел (7.3) гасит посохи в радиусе 8 блоков.
        if (silenced(player)) {
            player.displayClientMessage(Component.translatable("message.arcanum.staff_silenced"), true);
            player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("staff.fizzle"), SoundSource.PLAYERS, 0.4f, 0.6f);
            castFx(player, staff, false);
            return false;
        }
        // Мантия арканиста (п. 4.110): −5 % цены за каждую надетую часть
        float cost = data.cost(sigil) * arcanum.gear.ArcanistGear.costFactor(player);
        float missing = cost - data.ether();
        boolean fromAura = false;
        if (missing > 1e-4f) {
            if (!canDrawAura(player)) {
                player.displayClientMessage(Component.translatable("message.arcanum.staff_empty",
                        String.format("%.1f", cost), String.format("%.1f", data.ether())), true);
                player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("staff.fizzle"), SoundSource.PLAYERS, 0.4f, 1.8f);
                castFx(player, staff, false);
                return false;
            }
            // 8.4: с тира 2 посох «досасывает» недостающее из ауры; если и аура пуста — откат.
            if (arcanum.aura.ChunkAura.get(player.level(), player.blockPosition()).ether() + 1e-4f < missing) {
                if (data.shaftType().steady()) {
                    // Эфирная сталь (8.1): сбоя нет — посох просто молчит.
                    player.displayClientMessage(Component.translatable("message.arcanum.staff_steady"), true);
                    player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("staff.fizzle"), SoundSource.PLAYERS, 0.4f, 1.8f);
                    castFx(player, staff, false);
                    return false;
                }
                player.displayClientMessage(Component.translatable("message.arcanum.staff_backlash"), true);
                arcanum.warp.Warp.backlash(player);
                return false;
            }
            fromAura = true;
        }
        float power = data.power(sigil) * powerFactor(player);
        java.util.List<SigilMod> mods = data.modsFor(sigil);
        // «За блок» (8.3: «1 / блок»): сколько блоков оплатит эфир посоха; при подсосе из ауры — один.
        int limit = sigil.mode == StaffParts.Mode.PER_BLOCK && !fromAura ? Math.max(1, (int) Math.floor(data.ether() / cost + 1e-4)) : 1;
        int units = switch (sigil) {
            case SPARK -> spark(player, power, mods) ? 1 : 0;
            case RIFT -> rift(player, power, mods) ? 1 : 0;
            case GUST -> gust(player, power, mods) ? 1 : 0;
            case LANTERN -> lantern(player, power, mods) ? 1 : 0;
            case EXCHANGE -> AdvancedSigils.exchange(player, power, mods, limit);
            case STASIS -> AdvancedSigils.stasis(player, power, mods);
            case WIND_STEP -> AdvancedSigils.windStep(player, power, mods);
            case WARD -> AdvancedSigils.ward(player, power, mods);
            case CHAIN_LIGHTNING -> AdvancedSigils.chainLightning(player, power, mods);
            case RAISE -> AdvancedSigils.raise(player, power, mods, limit);
            case TRANSFER -> AdvancedSigils.transfer(player, power, mods);
            case FROST_LANCE -> ElementSigils.frostLance(player, power, mods);
            case MEND -> ElementSigils.mend(player, power, mods);
            case STONE_SPIKES -> ElementSigils.stoneSpikes(player, power, mods);
            case VORTEX -> ElementSigils.vortex(player, power, mods);
            case WIND_BLADES -> BattleSigils.windBlades(player, power, mods);
            case QUAKE -> BattleSigils.quake(player, power, mods);
            case DRAIN -> BattleSigils.drain(player, power, mods);
            case METEOR -> BattleSigils.meteor(player, power, mods);
            case GROWTH -> UtilitySigils.growth(player, power, mods);
            case ORE_SENSE -> UtilitySigils.oreSense(player, power, mods);
            case LEVITATE -> UtilitySigils.levitate(player, power, mods);
            case ETHER_BRIDGE -> UtilitySigils.etherBridge(player, power, mods, limit);
        };
        if (units <= 0) return false;
        cost *= units;
        if (fromAura) {
            float got = arcanum.aura.ChunkAura.drain(player.level(), player.blockPosition(), missing);
            // Безмолвное навершие (8.1): «печати не дают Скверну».
            if (data.capType() != StaffParts.Cap.SILENT) {
                arcanum.aura.ChunkAura.addCorruption(player.level(), player.blockPosition(), (float) (got * arcanum.warp.logic.WarpMath.AURA_DRAW_CORRUPTION));
            }
            StaffItem.setData(staff, data.withEther(0f));
            player.displayClientMessage(Component.translatable("message.arcanum.staff_aura_draw", String.format("%.1f", got)), true);
        } else {
            StaffItem.setData(staff, data.withEther(data.ether() - cost));
        }
        player.level().playSound(null, player.blockPosition(), arcanum.core.Reg.sfx("staff.cast"), net.minecraft.sounds.SoundSource.PLAYERS, 0.5f, 0.9f + player.getRandom().nextFloat() * 0.2f);
        castFx(player, staff, true);
        arcanum.core.Milestones.award(player, "first_cast");
        if (data.shaft().equals(StaffParts.Shaft.WEAVER.id)) arcanum.core.Milestones.award(player, "weaver_staff");
        return true;
    }

    /** Отклик мира (п. 4.55): искры цвета сердечника летят по взгляду от навершия; осечка — серый пшик. */
    static void castFx(ServerPlayer player, ItemStack staff, boolean ok) {
        net.minecraft.world.phys.Vec3 look = player.getLookAngle();
        net.minecraft.world.phys.Vec3 tip = player.getEyePosition().add(look.scale(0.9)).add(0, -0.3, 0);
        int color = ok ? StaffItem.coreColor(staff, player.level().registryAccess()) : 0x7A7A84;
        arcanum.core.Fx.send(player.serverLevel(), ok ? arcanum.core.Fx.Kind.CAST : arcanum.core.Fx.Kind.FIZZLE, tip, look, color, 1f);
        // п. 4.61: магический круг печати раскрывается перед навершием, цвета её эссенции, больше у старших печатей
        Sigil sigil = StaffItem.data(staff).activeSigil();
        if (ok && sigil != null) {
            net.minecraft.world.phys.Vec3 right = look.cross(new net.minecraft.world.phys.Vec3(0, 1, 0));
            right = right.lengthSqr() < 1e-4 ? new net.minecraft.world.phys.Vec3(1, 0, 0) : right.normalize();
            int tint = sigilColor(player.serverLevel(), sigil);
            // у навершия, а не посреди взгляда: от первого лица круг не закрывает цель
            arcanum.core.Fx.circle(player.serverLevel(), player.getEyePosition().add(look.scale(1.15)).add(right.scale(0.38)).add(0, -0.35, 0),
                    look, tint, circleRadius(sigil));
            if (sigil.tier >= 2) {
                arcanum.core.Fx.circle(player.serverLevel(), player.position().add(0, 0.05, 0), new net.minecraft.world.phys.Vec3(0, 1, 0),
                        tint, sigil.tier == 2 ? 1.1f : 1.6f);
            }
        }
    }

    /** Цвет печати — её эссенция; у Цепи молний — электрический голубой, у стихийных (п. 4.68) — своя стихия. */
    public static int sigilColor(ServerLevel level, Sigil sigil) {
        return switch (sigil) {
            case CHAIN_LIGHTNING -> 0x9FD4FF;
            case FROST_LANCE -> ElementSigils.FROST;
            case MEND -> ElementSigils.LIFE;
            case STONE_SPIKES -> ElementSigils.STONE;
            case VORTEX -> ElementSigils.VOID;
            case WIND_BLADES -> BattleSigils.BLADE;
            case QUAKE -> BattleSigils.QUAKE;
            case DRAIN -> BattleSigils.DRAIN;
            case METEOR -> BattleSigils.METEOR;
            case GROWTH -> UtilitySigils.GROWTH;
            case ORE_SENSE -> UtilitySigils.SENSE;
            case LEVITATE -> UtilitySigils.LEVITATE;
            case ETHER_BRIDGE -> UtilitySigils.BRIDGE;
            default -> arcanum.essence.Essences.color(level.registryAccess(), sigil.affinity);
        };
    }

    /** Ступень печати (1 — Ученика, 2 — Адепта, 3 — Мастера) — радиус круга перед навершием. */
    static float circleRadius(Sigil sigil) {
        return sigil.tier <= 1 ? 0.45f : sigil.tier == 2 ? 0.6f : 0.75f;
    }

    /** Подсос из ауры (8.4): включён в конфиге и игрок прошёл гейт тира 1 «Порог адепта» (тир 2+). */
    public static boolean canDrawAura(ServerPlayer player) {
        return arcanum.core.Config.STAFF_AURA_DRAW.get()
                && arcanum.research.PlayerKnowledge.of(player).isDone(arcanum.ArcanumMod.rl("basics/adept"));
    }

    /** Искра: Расширение — брызги 50 % урона в 1.5 блока; Точность — без разброса и на 50 % быстрее; Тишина — не злит. */
    private static boolean spark(ServerPlayer player, float power, java.util.List<SigilMod> mods) {
        SparkProjectile spark = new SparkProjectile(player.level(), player, power);
        spark.setMods(mods.contains(SigilMod.WIDEN), mods.contains(SigilMod.SILENCE));
        spark.setPos(player.getX(), player.getEyeY() - 0.1, player.getZ());
        boolean precise = mods.contains(SigilMod.PRECISION);
        spark.shootFromRotation(player, player.getXRot(), player.getYRot(), 0f, precise ? 2.4f : 1.6f, precise ? 0f : 0.5f);
        player.level().addFreshEntity(spark);
        if (!mods.contains(SigilMod.SILENCE)) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.6f, 1.13f);
        }
        return true;
    }

    /**
     * Добывает блок под прицелом на расстоянии до 8 (× сила, +4 с Точностью), если его можно добыть железной киркой.
     * Расширение — 3×3 поперёк грани, Удача — как с Удачей III, Шёлковое касание — как с ним.
     */
    private static boolean rift(ServerPlayer player, float power, java.util.List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        double range = RIFT_RANGE * power + (mods.contains(SigilMod.PRECISION) ? 4 : 0);
        BlockHitResult hit = pickBlock(player, range);
        if (hit == null) return false;
        BlockPos pos = hit.getBlockPos();
        ItemStack tool = new ItemStack(Items.IRON_PICKAXE);
        var enchants = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        if (mods.contains(SigilMod.LUCK)) tool.enchant(enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.FORTUNE), 3);
        if (mods.contains(SigilMod.SILK_TOUCH)) tool.enchant(enchants.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
        if (!canRift(level, pos, level.getBlockState(pos), tool)) {
            player.displayClientMessage(Component.translatable("message.arcanum.rift_too_hard"), true);
            return false;
        }
        java.util.List<BlockPos> targets = new java.util.ArrayList<>();
        targets.add(pos);
        if (mods.contains(SigilMod.WIDEN)) {
            Direction.Axis axis = hit.getDirection().getAxis();
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) continue;
                targets.add(switch (axis) {
                    case X -> pos.offset(0, a, b);
                    case Y -> pos.offset(a, 0, b);
                    case Z -> pos.offset(a, b, 0);
                });
            }
        }
        boolean any = false;
        // п. 4.74: от навершия к блоку бьёт тонкая трещина-разряд цвета Разлома
        Vec3 look = player.getLookAngle(), tip = player.getEyePosition().add(look.scale(0.9)).add(0, -0.3, 0);
        arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.ARC, tip, hit.getLocation().subtract(tip), sigilColor(level, Sigil.RIFT), 0.6f);
        for (BlockPos p : targets) {
            BlockState state = level.getBlockState(p);
            if (!canRift(level, p, state, tool)) continue;
            // Плагины привата (раздел 25.4) получают обычное событие разрушения блока.
            if (CommonHooks.fireBlockBreak(level, player.gameMode.getGameModeForPlayer(), player, p, state).isCanceled()) continue;
            BlockEntity be = level.getBlockEntity(p);
            if (!player.isCreative()) {
                Block.dropResources(state, level, p, be, player, tool);
                int xp = state.getExpDrop(level, p, be, player, tool);
                if (xp > 0) state.getBlock().popExperience(level, p, xp);
            }
            level.destroyBlock(p, false, player);
            arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.BLOCK, Vec3.atCenterOf(p), Vec3.atLowerCornerOf(hit.getDirection().getNormal()),
                    sigilColor(level, Sigil.RIFT), 1f);
            any = true;
        }
        return any;
    }

    /** Блок по силам Разлому: ломается и не требует инструмента лучше железной кирки. */
    public static boolean canRift(ServerLevel level, BlockPos pos, BlockState state, ItemStack ironPickaxe) {
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return false;
        return !state.requiresCorrectToolForDrops() || ironPickaxe.isCorrectToolForDrops(state);
    }

    /** Отталкивает существ в конусе 90° перед игроком и гасит огонь — на существах и блоки огня. */
    private static boolean gust(ServerPlayer player, float power, java.util.List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        // Расширение — на 2 блока дальше; Точность — узкий конус 25°, зато ещё на 3 дальше.
        double range = GUST_RANGE + (mods.contains(SigilMod.WIDEN) ? 2 : 0) + (mods.contains(SigilMod.PRECISION) ? 3 : 0);
        double cone = Math.cos(Math.toRadians(mods.contains(SigilMod.PRECISION) ? 25 : 45));
        AABB box = player.getBoundingBox().inflate(range);
        for (Entity e : level.getEntities(player, box, e -> e instanceof LivingEntity && e.isAlive())) {
            Vec3 to = e.position().add(0, e.getBbHeight() / 2, 0).subtract(eye);
            if (to.length() > range || to.normalize().dot(look) < cone) continue;
            Vec3 push = look.scale(1.1 * power).add(0, 0.35, 0);
            e.setDeltaMovement(e.getDeltaMovement().add(push));
            e.hurtMarked = true;
            e.clearFire();
        }
        BlockPos center = player.blockPosition();
        int r = (int) Math.ceil(range);
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -2, -r), center.offset(r, 3, r))) {
            Vec3 to = Vec3.atCenterOf(p).subtract(eye);
            if (to.length() > range || to.normalize().dot(look) < cone) continue;
            if (level.getBlockState(p).is(BlockTags.FIRE)) level.removeBlock(p, false);
        }
        player.clearFire();
        arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.GUST, eye.add(0, -0.25, 0), look, sigilColor(level, Sigil.GUST), 1f);
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, player.blockPosition(), SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.8f, 1.2f);
        return true;
    }

    /** Ставит огонёк в свободную клетку перед блоком под прицелом (до 16 блоков) или прямо перед игроком. */
    private static boolean lantern(ServerPlayer player, float power, java.util.List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        BlockHitResult hit = pickBlock(player, LANTERN_RANGE * (mods.contains(SigilMod.PRECISION) ? 2 : 1));
        BlockPos pos = hit != null ? hit.getBlockPos().relative(hit.getDirection())
                : BlockPos.containing(player.getEyePosition().add(player.getLookAngle().scale(3)));
        if (!level.getBlockState(pos).isAir()) return false;
        WispLight wisp = WispLight.create(level, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, power);
        level.addFreshEntity(wisp);
        arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.BLOOM, new Vec3(pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5), sigilColor(level, Sigil.LANTERN), 1f);
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.18f);
        return true;
    }

    @Nullable
    private static BlockHitResult pickBlock(Player player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));
        BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    // ---------- Узлы ----------

    /**
     * Узел под прицелом на расстоянии до 6 блоков. Узел «невидим» для обычного выбора цели, поэтому
     * ищется по его рамке напрямую — одинаково на клиенте и на сервере. Нужен надетый Монокль.
     */
    @Nullable
    public static AuraNode targetNode(Player player) {
        if (!arcanum.research.Scanning.hasMonocle(player)) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(NODE_RANGE));
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player.level(), player, eye, end,
                player.getBoundingBox().expandTowards(player.getLookAngle().scale(NODE_RANGE)).inflate(1), e -> e instanceof AuraNode, 0.3f);
        if (hit == null) return null;
        // Стена между игроком и узлом мешает.
        BlockHitResult wall = player.level().clip(new ClipContext(eye, hit.getEntity().position(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (wall.getType() == HitResult.Type.BLOCK && wall.getLocation().distanceToSqr(eye) < hit.getEntity().position().distanceToSqr(eye) - 0.5) return null;
        return (AuraNode) hit.getEntity();
    }

    /**
     * Вытягивание 1 единицы эссенции из узла в запас разума (раздел 7.3; источник копий для «Плетения», п. 2.12).
     * Берутся только постигнутые эссенции. Опустошённый узел гибнет с шансом 25 % и выбросом Скверны.
     */
    public static boolean drainNode(ServerPlayer player, AuraNode node) {
        if (silenced(player)) {
            player.displayClientMessage(Component.translatable("message.arcanum.staff_silenced"), true);
            return false;
        }
        PlayerKnowledge k = PlayerKnowledge.of(player);
        List<ResourceLocation> known = new ArrayList<>();
        node.stock().map().forEach((id, amount) -> {
            if (amount > 0 && k.knownEssences.contains(id)) known.add(id);
        });
        if (known.isEmpty()) {
            player.displayClientMessage(Component.translatable(node.stock().isEmpty()
                    ? "message.arcanum.node_empty" : "message.arcanum.node_unknown"), true);
            return false;
        }
        ResourceLocation id = known.get(player.getRandom().nextInt(known.size()));
        node.take(id, 1);
        k.essencePool.merge(id, 1, Integer::sum);
        ServerLevel level = player.serverLevel();
        Vec3 from = node.position().add(0, 0.4, 0), to = player.getEyePosition();
        for (int i = 0; i < 6; i++) {
            Vec3 at = from.lerp(to, i / 6.0);
            level.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), at.x, at.y, at.z, 1, 0.05, 0.05, 0.05, 0);
        }
        player.displayClientMessage(Component.translatable("message.arcanum.node_drained",
                arcanum.essence.Essences.name(id), k.essencePool.getOrDefault(id, 0)), true);
        if (node.stock().isEmpty() && player.getRandom().nextFloat() < NODE_DEATH_CHANCE) {
            ChunkAura.addCorruption(level, node.blockPosition(), NODE_DEATH_CORRUPTION);
            level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), node.getX(), node.getY() + 0.4, node.getZ(), 30, 0.4, 0.4, 0.4, 0.1);
            level.playSound(null, node.blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1f, 0.5f);
            player.displayClientMessage(Component.translatable("message.arcanum.node_died"), false);
            node.discard();
        }
        arcanum.core.Net.syncKnowledge(player);
        return true;
    }
}
