package arcanum.staff;

import arcanum.core.Fx;
import arcanum.core.SigilArt;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Печати странника (п. 4.80): Цветение, Чутьё недр, Парение, Эфирный мост — не для боя, а для пути, поля и шахты.
 */
public final class UtilitySigils {
    private UtilitySigils() {}

    public static final double GROWTH_RANGE = 10;
    public static final int ORE_RADIUS = 10;
    public static final int ORE_MARKS = 48;
    public static final int ORE_TICKS = 200;
    /** Волна Чутья недр: на столько блоков за тик — руда загорается, когда волна до неё дошла. */
    public static final double ORE_WAVE = 1.4;
    public static final int BRIDGE_LENGTH = 16;
    public static final int BRIDGE_TICKS = 400;

    // ---------- Цветение (тир 1) ----------

    /**
     * Вокруг блока под прицелом (до 10 блоков, с Точностью — 15; в пустоту — у ног) в 2 блоках (с Расширением — 4)
     * посевы, саженцы, ягоды и прочее, что растёт от костной муки, подрастают дважды (× сила); трава у самой точки
     * зацветает. Расти нечему — эфир цел.
     */
    public static int growth(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        double range = GROWTH_RANGE * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1);
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(range)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        BlockPos center = hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : player.blockPosition().below();
        int r = mods.contains(SigilMod.WIDEN) ? 4 : 2;
        int rounds = Math.max(1, Math.round(2 * power));
        int grown = 0;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, -2, -r), center.offset(r, 2, r))) {
            if (p.distSqr(center) > (r + 0.5) * (r + 0.5) || !level.mayInteract(player, p)) continue;
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof BonemealableBlock)) continue;
            boolean grass = s.getBlock() instanceof GrassBlock || s.is(net.minecraft.tags.BlockTags.NYLIUM) || s.is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK);
            if (grass && p.distSqr(center) > 1) continue; // ковёр травы и цветов — только у самой точки
            boolean any = false;
            for (int k = 0; k < (grass ? 1 : rounds); k++) {
                BlockState now = level.getBlockState(p);
                if (!(now.getBlock() instanceof BonemealableBlock b) || !b.isValidBonemealTarget(level, p, now)) break;
                if (b.isBonemealSuccess(level, level.random, p, now)) b.performBonemeal(level, level.random, p, now);
                any = true;
            }
            if (any) {
                level.levelEvent(LevelEvent.PARTICLES_AND_SOUND_PLANT_GROWTH, p, 15);
                grown++;
            }
        }
        if (grown == 0) {
            player.displayClientMessage(Component.translatable("message.arcanum.growth_nothing"), true);
            return 0;
        }
        Fx.sigil(level, StaffParts.Sigil.GROWTH, SigilArt.ACT, Vec3.atBottomCenterOf(center.above()), Vec3.ZERO, r);
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, center, SoundEvents.BONE_MEAL_USE, SoundSource.PLAYERS, 1f, 0.9f);
            level.playSound(null, center, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1f, 1.16f);
        }
        return 1;
    }

    // ---------- Чутьё недр (тир 2) ----------

    /** Сколько руд нашло последнее Чутьё недр (для тестов). */
    public static int lastOreCount;

    /**
     * Волна уходит в землю на 10 блоков (с Расширением — 16): руды, до которых она дошла, 10 секунд (× сила) видны
     * сквозь камень — рамкой своего цвета (рисует клиент, {@code OreSight}); не больше 48 ближайших. Руды нет — волна
     * всё равно идёт.
     */
    public static int oreSense(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        int r = ORE_RADIUS + (mods.contains(SigilMod.WIDEN) ? 6 : 0);
        BlockPos at = player.blockPosition();
        List<BlockPos> ores = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -r, -r), at.offset(r, r, r))) {
            if (p.distSqr(at) <= (double) r * r && level.getBlockState(p).is(Tags.Blocks.ORES)) ores.add(p.immutable());
        }
        ores.sort(Comparator.comparingDouble(p -> p.distSqr(at)));
        int max = ORE_MARKS + (mods.contains(SigilMod.WIDEN) ? 32 : 0);
        if (ores.size() > max) ores = new ArrayList<>(ores.subList(0, max));
        lastOreCount = ores.size();
        Fx.sigil(level, StaffParts.Sigil.ORE_SENSE, SigilArt.ACT, player.position(), Vec3.ZERO, r);
        SigilFields.add(level, new Sense(player.position(), ores, Math.round(ORE_TICKS * power)));
        player.displayClientMessage(ores.isEmpty() ? Component.translatable("message.arcanum.ore_sense_none")
                : Component.translatable("message.arcanum.ore_sense_found", ores.size()), true);
        if (!mods.contains(SigilMod.SILENCE)) {
            level.playSound(null, at, SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 0.9f, 1.18f);
            level.playSound(null, at, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 0.8f);
        }
        return 1;
    }

    /** Волна Чутья недр: руда проступает сквозь камень, когда до неё дошла волна (1.4 блока за тик). */
    static final class Sense implements SigilFields.Field {
        private final Vec3 origin;
        private final List<BlockPos> ores;
        private final int life;
        private int tick, next;

        Sense(Vec3 origin, List<BlockPos> ores, int life) {
            this.origin = origin;
            this.ores = ores;
            this.life = life;
        }

        @Override
        public boolean tick(ServerLevel level) {
            double reach = ++tick * ORE_WAVE;
            while (next < ores.size() && Vec3.atCenterOf(ores.get(next)).distanceTo(origin) <= reach) {
                BlockPos p = ores.get(next++);
                BlockState s = level.getBlockState(p);
                if (s.is(Tags.Blocks.ORES)) Fx.send(level, Fx.Kind.ORE, Vec3.atLowerCornerOf(p), new Vec3(life, 0, 0), oreColor(s), 1f);
            }
            return next < ores.size();
        }
    }

    /** Цвет контура руды — по её роду (теги c:ores/*); прочие руды (в том числе руды мода) — фиолетовые. */
    static int oreColor(BlockState s) {
        if (s.is(Tags.Blocks.ORES_DIAMOND)) return 0x6AF0F0;
        if (s.is(Tags.Blocks.ORES_EMERALD)) return 0x40E070;
        if (s.is(Tags.Blocks.ORES_GOLD)) return 0xFFD040;
        if (s.is(Tags.Blocks.ORES_IRON)) return 0xE8C8A8;
        if (s.is(Tags.Blocks.ORES_COPPER)) return 0xF08850;
        if (s.is(Tags.Blocks.ORES_REDSTONE)) return 0xFF3030;
        if (s.is(Tags.Blocks.ORES_LAPIS)) return 0x3060FF;
        if (s.is(Tags.Blocks.ORES_COAL)) return 0x606068;
        if (s.is(Tags.Blocks.ORES_QUARTZ)) return 0xF0F0E8;
        if (s.is(Tags.Blocks.ORES_NETHERITE_SCRAP)) return 0xB07050;
        return 0xC080FF;
    }

    // ---------- Парение (тир 2, 3 эфира/сек) ----------

    private static final Map<UUID, Hover> HOVERS = new HashMap<>();

    static void forget() {
        HOVERS.clear();
    }

    /**
     * Пока держите ПКМ — плавный подъём (Левитация), отпустили — 4.5 секунды (× сила) мягкого падения: падение
     * не ранит. Под ногами кружит ветер.
     */
    public static int levitate(ServerPlayer player, float power, List<SigilMod> mods) {
        ServerLevel level = player.serverLevel();
        player.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 28, 0, false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 28 + Math.round(90 * power), 0, false, false, true));
        player.resetFallDistance();
        Fx.sigil(level, StaffParts.Sigil.LEVITATE, SigilArt.ACT, player.position(), new Vec3(player.getId(), 0, 0), 1f);
        Hover h = HOVERS.get(player.getUUID());
        if (h == null || h.done) {
            h = new Hover(player.getUUID());
            HOVERS.put(player.getUUID(), h);
            SigilFields.add(level, h);
        }
        if (!mods.contains(SigilMod.SILENCE)) level.playSound(null, player.blockPosition(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.5f, 1.18f);
        return 1;
    }

    /** Ветер под ногами, пока Парение держат: каждые 8 тиков продлевает вихрь у клиентов. */
    static final class Hover implements SigilFields.Field {
        private final UUID caster;
        boolean done;

        Hover(UUID caster) {
            this.caster = caster;
        }

        @Override
        public boolean tick(ServerLevel level) {
            Player p = level.getPlayerByUUID(caster);
            boolean holding = p != null && p.isAlive() && p.isUsingItem() && p.getUseItem().getItem() instanceof StaffItem
                    && StaffItem.data(p.getUseItem()).activeSigil() == StaffParts.Sigil.LEVITATE;
            if (!holding) {
                done = true;
                HOVERS.remove(caster, this);
                return false;
            }
            if (level.getGameTime() % 8 == 0) Fx.sigil(level, StaffParts.Sigil.LEVITATE, SigilArt.ACT, p.position(), new Vec3(p.getId(), 0, 0), 1f);
            return true;
        }
    }

    // ---------- Эфирный мост (тир 2, 0.5 эфира за плиту) ----------

    /**
     * Мост из светящихся плит от ног по взгляду: до 16 плит (с Точностью — 24), с Расширением — в три ряда; смотрите
     * вверх или вниз больше чем на 25° — мост идёт лестницей, блок на два шага. Плиты встают по две за тик только
     * в воздух: земля у начала пропускается, первая преграда обрывает мост. Через 20 секунд (× сила) плиты
     * мерцают и тают. Платит каждая плита; эфира хватает на limit плит.
     */
    public static int etherBridge(ServerPlayer player, float power, List<SigilMod> mods, int limit) {
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1e-4) {
            player.displayClientMessage(Component.translatable("message.arcanum.bridge_blocked"), true);
            return 0;
        }
        flat = flat.normalize();
        Vec3 side = new Vec3(-flat.z, 0, flat.x);
        int slope = player.getXRot() < -25 ? 1 : player.getXRot() > 25 ? -1 : 0;
        int length = (int) Math.round(BRIDGE_LENGTH * (mods.contains(SigilMod.PRECISION) ? 1.5 : 1));
        boolean wide = mods.contains(SigilMod.WIDEN);
        LinkedHashSet<BlockPos> cells = new LinkedHashSet<>();
        int y0 = player.getBlockY() - 1;
        boolean started = false;
        for (int i = 1; i <= length && cells.size() < limit; i++) {
            Vec3 c = player.position().add(flat.scale(i));
            BlockPos mid = BlockPos.containing(c.x, y0 + slope * (i / 2), c.z);
            BlockState s = level.getBlockState(mid);
            if (!s.isAir() && !s.is(Reg.ETHER_BRIDGE.get())) {
                if (started) break; // преграда обрывает мост
                continue;           // земля у начала — мост пойдёт за ней
            }
            if (!level.mayInteract(player, mid) || !level.isInWorldBounds(mid)) break;
            started = true;
            cells.add(mid);
            if (wide) {
                for (int k : new int[]{-1, 1}) {
                    BlockPos lane = BlockPos.containing(c.x + side.x * k, mid.getY(), c.z + side.z * k);
                    if (cells.size() < limit && level.getBlockState(lane).isAir() && level.mayInteract(player, lane)) cells.add(lane);
                }
            }
        }
        if (cells.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.arcanum.bridge_blocked"), true);
            return 0;
        }
        SigilFields.add(level, new Builder(new ArrayList<>(cells), Math.round(BRIDGE_TICKS * power), mods.contains(SigilMod.SILENCE)));
        return cells.size();
    }

    /** Мост встаёт: по две плиты за тик, каждая — с огоньком; плита сама растает через life тиков. */
    static final class Builder implements SigilFields.Field {
        private final List<BlockPos> cells;
        private final int life;
        private final boolean silent;
        private int next;

        Builder(List<BlockPos> cells, int life, boolean silent) {
            this.cells = cells;
            this.life = life;
            this.silent = silent;
        }

        @Override
        public boolean tick(ServerLevel level) {
            for (int k = 0; k < 2 && next < cells.size(); k++) {
                BlockPos p = cells.get(next++);
                if (!level.getBlockState(p).isAir()) continue;
                level.setBlockAndUpdate(p, Reg.ETHER_BRIDGE.get().defaultBlockState());
                EtherBridgeBlock.schedule(level, p, life);
                Fx.sigil(level, StaffParts.Sigil.ETHER_BRIDGE, SigilArt.ACT, Vec3.atCenterOf(p), Vec3.ZERO, 1f);
                if (!silent && next % 2 == 0) {
                    level.playSound(null, p, SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.BLOCKS, 0.6f, 0.9f + Mth.clamp(next * 0.04f, 0f, 0.9f));
                }
            }
            return next < cells.size();
        }
    }
}
