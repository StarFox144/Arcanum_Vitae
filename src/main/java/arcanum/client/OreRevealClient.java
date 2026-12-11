package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.List;

/**
 * Подсветка руд киркой Эфирной стали (20.1): клиент сам находит руды вокруг (блоки чанков у него есть) и ставит
 * на их место «призраки» — свои, только у этого игрока, отображения блока со свечением. Контур свечения ванильный
 * рендер рисует сквозь стены. Через 10 секунд призраки исчезают.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class OreRevealClient {
    private OreRevealClient() {}

    /** Не больше стольких призраков за раз — на случай жилы-гиганта в модпаке. */
    private static final int MAX = 256;
    private static final List<Ghost> ghosts = new ArrayList<>();
    private static int nextId = -1_000_000;
    private static long expires;

    /** Светящееся отображение блока; цвет контура — цвет руды на карте. */
    static final class Ghost extends Display.BlockDisplay {
        private final int color;

        Ghost(Level level, int color) {
            super(EntityType.BLOCK_DISPLAY, level);
            this.color = color;
        }

        @Override
        public boolean isCurrentlyGlowing() {
            return true;
        }

        @Override
        public int getTeamColor() {
            return color;
        }
    }

    public static void reveal(Net.OreReveal p) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        clear();
        int r = p.radius();
        for (BlockPos pos : BlockPos.betweenClosed(p.center().offset(-r, -r, -r), p.center().offset(r, r, r))) {
            if (ghosts.size() >= MAX) break;
            BlockState state = level.getBlockState(pos);
            if (!state.is(Tags.Blocks.ORES)) continue;
            Ghost ghost = new Ghost(level, color(state, level, pos));
            ghost.load(tag(state));
            ghost.setId(nextId--);
            ghost.setPos(pos.getX(), pos.getY(), pos.getZ());
            level.addEntity(ghost);
            ghosts.add(ghost);
        }
        expires = level.getGameTime() + p.ticks();
        if (mc.player != null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.ore_reveal", ghosts.size()), true);
        }
    }

    /**
     * Цвет контура по виду руды. Цвет карты не годится: у ванильных руд он «каменный», и серый контур на сером
     * камне не виден (проверено снимком).
     */
    static int color(BlockState state, ClientLevel level, BlockPos pos) {
        if (state.is(Tags.Blocks.ORES_COAL)) return 0xFFFFFF;
        if (state.is(Tags.Blocks.ORES_IRON)) return 0xE8B890;
        if (state.is(Tags.Blocks.ORES_COPPER)) return 0xFF7A40;
        if (state.is(Tags.Blocks.ORES_GOLD)) return 0xFFE040;
        if (state.is(Tags.Blocks.ORES_REDSTONE)) return 0xFF2828;
        if (state.is(Tags.Blocks.ORES_LAPIS)) return 0x3A5CFF;
        if (state.is(Tags.Blocks.ORES_DIAMOND)) return 0x50FFF0;
        if (state.is(Tags.Blocks.ORES_EMERALD)) return 0x30FF60;
        if (state.is(Tags.Blocks.ORES_QUARTZ)) return 0xF8F0E8;
        if (state.is(Tags.Blocks.ORES_NETHERITE_SCRAP)) return 0xB06A50;
        var map = state.getMapColor(level, pos);
        boolean dull = map == net.minecraft.world.level.material.MapColor.STONE || map == net.minecraft.world.level.material.MapColor.DEEPSLATE
                || map.col == 0;
        return dull ? 0xFF50FF : map.col;
    }

    /** NBT отображения: блок, чуть увеличенный (без мерцания с настоящей рудой), полная яркость. */
    private static CompoundTag tag(BlockState state) {
        CompoundTag tag = new CompoundTag();
        tag.put("block_state", NbtUtils.writeBlockState(state));
        CompoundTag tr = new CompoundTag();
        tr.put("translation", floats(-0.01f, -0.01f, -0.01f));
        tr.put("scale", floats(1.02f, 1.02f, 1.02f));
        tr.put("left_rotation", floats(0f, 0f, 0f, 1f));
        tr.put("right_rotation", floats(0f, 0f, 0f, 1f));
        tag.put("transformation", tr);
        CompoundTag light = new CompoundTag();
        light.putInt("sky", 15);
        light.putInt("block", 15);
        tag.put("brightness", light);
        tag.putFloat("view_range", 2f);
        return tag;
    }

    private static ListTag floats(float... v) {
        ListTag list = new ListTag();
        for (float f : v) list.add(FloatTag.valueOf(f));
        return list;
    }

    public static int count() {
        return ghosts.size();
    }

    /** Середина подсвеченных руд (для отладочного снимка) или null. */
    @javax.annotation.Nullable
    public static net.minecraft.world.phys.Vec3 centroid() {
        if (ghosts.isEmpty()) return null;
        double x = 0, y = 0, z = 0;
        for (Ghost g : ghosts) {
            x += g.getX() + 0.5;
            y += g.getY() + 0.5;
            z += g.getZ() + 0.5;
        }
        return new net.minecraft.world.phys.Vec3(x / ghosts.size(), y / ghosts.size(), z / ghosts.size());
    }

    /** Для отладки: сколько призраков готовы к отрисовке и сколько стоят в скомпилированных секциях. */
    public static String debugState() {
        Minecraft mc = Minecraft.getInstance();
        int ready = 0, compiled = 0, ticking = 0;
        for (Ghost g : ghosts) {
            if (g.renderState() != null) ready++;
            if (mc.levelRenderer.isSectionCompiled(g.blockPosition())) compiled++;
            if (g.tickCount > 0) ticking++;
        }
        StringBuilder rel = new StringBuilder();
        if (mc.player != null) {
            for (Ghost g : ghosts) {
                BlockPos d = g.blockPosition().subtract(mc.player.blockPosition());
                rel.append(' ').append(d.getX()).append(',').append(d.getY()).append(',').append(d.getZ());
            }
        }
        return "ghosts=" + ghosts.size() + " ready=" + ready + " compiled=" + compiled + " ticked=" + ticking
                + " outlines=" + mc.levelRenderer.shouldShowEntityOutlines() + " at" + rel;
    }

    private static void clear() {
        for (Ghost g : ghosts) g.discard();
        ghosts.clear();
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (ghosts.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || ghosts.get(0).level() != level || level.getGameTime() >= expires) clear();
    }
}
