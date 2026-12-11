package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.aura.logic.CorruptionMath;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Config;
import arcanum.core.Net;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.Scanning;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;

/** Всё, что видит игрок через Монокль: подсказки эссенций, индикатор изучения, HUD ауры и тигля. */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class MonocleHud {
    private MonocleHud() {}

    private static final int ITEM_SCAN_TICKS = 20;

    // Изучение взглядом (блок или моб)
    private static Object gazeTarget;
    private static int gazeTicks;
    // Изучение предмета под курсором в инвентаре
    private static Item hoverItem;
    private static long hoverTick = -1;
    private static int hoverTicks;
    private static long clientTicks;

    private static boolean wearing(Minecraft mc) {
        return mc.player != null && Scanning.hasMonocle(mc.player);
    }

    // ---------- Подсказка предмета ----------

    @SubscribeEvent
    static void onTooltip(ItemTooltipEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !wearing(mc)) return;
        ItemStack stack = event.getItemStack();
        List<Component> tip = event.getToolTip();
        EssenceList comp = Compositions.get(mc.level, stack);
        PlayerKnowledge k = ClientHooks.knowledge;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        boolean scanned = k.scannedItems.contains(id);

        if (!Screen.hasShiftDown()) {
            tip.add(Component.translatable(scanned ? "tooltip.arcanum.shift" : "tooltip.arcanum.shift_scan")
                    .withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        hoverItem = stack.getItem();
        hoverTick = clientTicks;

        if (comp.isEmpty()) {
            tip.add(Component.translatable("tooltip.arcanum.no_essence").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            for (Map.Entry<ResourceLocation, Integer> e : comp.sorted()) tip.add(essenceLine(mc, k, e.getKey(), e.getValue()));
        }
        if (!scanned) {
            int pct = Math.min(100, hoverTicks * 100 / ITEM_SCAN_TICKS);
            tip.add(Component.translatable("tooltip.arcanum.scanning", pct).withStyle(ChatFormatting.AQUA));
        }
    }

    /** Строка «знак Название ×N»; непостигнутые эссенции — серый знак «?» и «???». */
    static MutableComponent essenceLine(Minecraft mc, PlayerKnowledge k, ResourceLocation id, int amount) {
        if (!k.knownEssences.contains(id)) {
            return Component.empty().append(EssenceIcons.glyph(null)).append(Component.literal(" "))
                    .append(Component.translatable("tooltip.arcanum.unknown").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(" ×" + amount).withStyle(ChatFormatting.DARK_GRAY));
        }
        // Знак — отдельным соседом: дети компонента наследуют его шрифт, и имя стало бы квадратиками.
        return Component.empty().append(EssenceIcons.glyph(id)).append(Component.literal(" "))
                .append(Essences.name(id).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" ×" + amount).withStyle(ChatFormatting.GRAY));
    }

    // ---------- Тик: накопление «взгляда» ----------

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        clientTicks++;
        if (mc.level == null || mc.player == null || !wearing(mc)) {
            gazeTarget = null;
            gazeTicks = 0;
            hoverTicks = 0;
            return;
        }
        PlayerKnowledge k = ClientHooks.knowledge;

        // Предмет в инвентаре: Shift + наведение в течение секунды.
        if (hoverItem != null && hoverTick >= clientTicks - 2 && Screen.hasShiftDown()
                && !k.scannedItems.contains(BuiltInRegistries.ITEM.getKey(hoverItem))) {
            if (++hoverTicks >= ITEM_SCAN_TICKS) {
                PacketDistributor.sendToServer(new Net.ScanItem(BuiltInRegistries.ITEM.getKey(hoverItem)));
                hoverTicks = -40; // пауза до ответа сервера, чтобы не слать пакет повторно
            }
        } else if (hoverTicks > 0 || hoverTick < clientTicks - 2) {
            hoverTicks = 0;
        }

        // Блок или моб под прицелом: 1.5 секунды взгляда (раздел 4.1 плана).
        Object target = mc.screen == null ? currentTarget(mc, k) : null;
        if (target == null) {
            gazeTarget = null;
            gazeTicks = 0;
            return;
        }
        if (!target.equals(gazeTarget)) {
            gazeTarget = target;
            gazeTicks = 0;
        }
        if (++gazeTicks >= Config.SCAN_TICKS.get()) {
            if (target instanceof BlockPos pos) PacketDistributor.sendToServer(new Net.ScanBlock(pos));
            else if (target instanceof Integer entityId) PacketDistributor.sendToServer(new Net.ScanEntity(entityId));
            gazeTicks = -40;
        }
    }

    /** Ещё не изученная цель под прицелом: BlockPos, Integer (id сущности) или null. */
    private static Object currentTarget(Minecraft mc, PlayerKnowledge k) {
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getLocation().distanceToSqr(mc.player.getEyePosition()) > Scanning.MAX_DISTANCE * Scanning.MAX_DISTANCE) return null;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = mc.level.getBlockState(bhr.getBlockPos());
            if (state.isAir() || k.scannedBlocks.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) return null;
            return bhr.getBlockPos();
        }
        if (hit instanceof EntityHitResult ehr) {
            Entity entity = ehr.getEntity();
            if (!(entity instanceof LivingEntity || entity instanceof AuraNode) || k.scannedEntities.contains(Scanning.entityKey(entity))) return null;
            return entity.getId();
        }
        return null;
    }

    // ---------- Слой HUD ----------

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || !wearing(mc)) return;
        int w = g.guiWidth();
        int h = g.guiHeight();

        // Индикатор изучения под прицелом.
        if (gazeTarget != null && gazeTicks > 0 && mc.screen == null) {
            int total = Config.SCAN_TICKS.get();
            int barW = 40;
            int x = w / 2 - barW / 2;
            int y = h / 2 + 12;
            g.fill(x - 1, y - 1, x + barW + 1, y + 4, 0xA0000000);
            g.fill(x, y, x + barW * Math.min(gazeTicks, total) / total, y + 3, 0xFF7FE0FF);
            Component label = Component.translatable("hud.arcanum.scanning");
            g.drawString(mc.font, label, w / 2 - mc.font.width(label) / 2, y + 6, 0xFF7FE0FF, true);
        }

        // Аура текущего чанка (раздел 7.4): «Эфир 132/150 · Скверна 4» и полоска эфира.
        if (mc.screen == null && mc.level.getGameTime() - ClientHooks.auraTime < 60) renderAura(g, mc);

        // Узел силы под прицелом: тип, яркость и запас эссенций.
        if (mc.screen == null && mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof AuraNode node) {
            int x = w / 2 + 14;
            int y = h / 2 - 4;
            g.drawString(mc.font, node.describe().copy().withStyle(ChatFormatting.AQUA), x, y, 0xFFFFFFFF, true);
            y += 10;
            if (node.nodeType() == NodeType.DIM) {
                g.drawString(mc.font, Component.translatable(node.isFed() ? "hud.arcanum.node_fed" : "hud.arcanum.node_hungry")
                        .withStyle(ChatFormatting.GRAY), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
            for (Map.Entry<ResourceLocation, Integer> e : node.stock().sorted()) {
                g.drawString(mc.font, essenceLine(mc, ClientHooks.knowledge, e.getKey(), e.getValue()), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
        }

        // Содержимое тигля под прицелом.
        if (mc.screen == null && mc.hitResult instanceof BlockHitResult bhr && mc.hitResult.getType() == HitResult.Type.BLOCK
                && mc.level.getBlockEntity(bhr.getBlockPos()) instanceof CrucibleBlockEntity be) {
            int x = w / 2 + 14;
            int y = h / 2 - 4;
            boolean boiling = be.water() > 0 && be.temperature() >= CrucibleBlockEntity.BOIL_TEMP;
            g.drawString(mc.font, Component.translatable("hud.arcanum.crucible", be.water(), Math.round(be.temperature()))
                    .withStyle(boiling ? ChatFormatting.GOLD : ChatFormatting.GRAY), x, y, 0xFFFFFFFF, true);
            y += 10;
            g.drawString(mc.font, Component.translatable("hud.arcanum.solution", be.total(), Config.CRUCIBLE_CAPACITY.get())
                    .withStyle(ChatFormatting.GRAY), x, y, 0xFFFFFFFF, true);
            y += 10;
            int shown = 0;
            for (Map.Entry<ResourceLocation, Integer> e : new EssenceList(be.solution()).sorted()) {
                if (shown++ >= 8) break;
                g.drawString(mc.font, essenceLine(mc, ClientHooks.knowledge, e.getKey(), e.getValue()), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
        }

        // Дистилляция (12.2): банка, дистиллятор, фильтр-колонна под прицелом.
        if (mc.screen == null && mc.hitResult instanceof BlockHitResult bhr && mc.hitResult.getType() == HitResult.Type.BLOCK) {
            renderLogistics(g, mc, mc.level.getBlockEntity(bhr.getBlockPos()), w / 2 + 14, h / 2 - 4);
        }
    }

    private static void renderLogistics(GuiGraphics g, Minecraft mc, net.minecraft.world.level.block.entity.BlockEntity target, int x, int y) {
        if (target instanceof arcanum.logistics.EssenceJarBlockEntity jar) {
            g.drawString(mc.font, arcanum.logistics.EssenceJarBlock.describe(jar.data()).copy().withStyle(ChatFormatting.AQUA),
                    x, y, 0xFFFFFFFF, true);
        } else if (target instanceof arcanum.logistics.DistillerBlockEntity d) {
            var status = d.status();
            ChatFormatting color = switch (status) {
                case WORKING -> ChatFormatting.GREEN;
                case IDLE -> ChatFormatting.GRAY;
                default -> ChatFormatting.GOLD;
            };
            g.drawString(mc.font, Component.translatable("hud.arcanum.distiller." + status.name().toLowerCase()).withStyle(color),
                    x, y, 0xFFFFFFFF, true);
            y += 10;
            var in = d.input().getStackInSlot(0);
            if (!in.isEmpty()) {
                g.drawString(mc.font, Component.translatable("hud.arcanum.distiller_input", in.getHoverName(), in.getCount())
                        .withStyle(ChatFormatting.GRAY), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
            for (Map.Entry<ResourceLocation, Integer> e : d.buffer().sorted()) {
                g.drawString(mc.font, essenceLine(mc, ClientHooks.knowledge, e.getKey(), e.getValue()), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
        } else if (target instanceof arcanum.ritual.RitualMatrixBlockEntity m) {
            // Алтарь (11.3): «весы» стабильности — зелёные при S ≥ 10 (сбоев нет), жёлтые от 5, красные ниже.
            double s;
            if (m.phase() != arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE) {
                g.drawString(mc.font, Component.translatable("hud.arcanum.ritual." + m.phase().name().toLowerCase(),
                        m.preview().getHoverName(), Math.round(m.progress() * 100)).withStyle(ChatFormatting.LIGHT_PURPLE), x, y, 0xFFFFFFFF, true);
                y += 10;
                s = m.stability();
            } else {
                var st = arcanum.ritual.AltarStructure.scan(mc.level, m.getBlockPos());
                s = st.stability(0, ClientHooks.auraCorruption);
                g.drawString(mc.font, Component.translatable("hud.arcanum.ritual.structure", st.outer().size())
                        .withStyle(ChatFormatting.GRAY), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
            ChatFormatting color = s >= 10 ? ChatFormatting.GREEN : s >= 5 ? ChatFormatting.YELLOW : ChatFormatting.RED;
            g.drawString(mc.font, Component.translatable(m.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE
                    ? "hud.arcanum.ritual.stability_base" : "hud.arcanum.ritual.stability", String.format("%.1f", s),
                    Math.round(arcanum.ritual.logic.AltarMath.failChance(s) * 100)).withStyle(color), x, y, 0xFFFFFFFF, true);
            y += 10;
            for (Map.Entry<ResourceLocation, Integer> e : m.need().sorted()) {
                g.drawString(mc.font, essenceLine(mc, ClientHooks.knowledge, e.getKey(), e.getValue()), x, y, 0xFFFFFFFF, true);
                y += 10;
            }
        } else if (target instanceof arcanum.logistics.FilterColumnBlockEntity f) {
            g.drawString(mc.font, Component.translatable("hud.arcanum.filter", Math.round(f.fill()),
                    Math.round(arcanum.logistics.logic.DistillMath.FILTER_CAPACITY))
                    .withStyle(f.filters() ? ChatFormatting.GRAY : ChatFormatting.RED), x, y, 0xFFFFFFFF, true);
        } else if (target instanceof arcanum.logistics.TubeBlockEntity t) {
            Component what = t.essence() == null ? Component.translatable("hud.arcanum.tube.empty") : Essences.name(t.essence());
            Component pull = t.topValue() <= 0 ? Component.translatable("hud.arcanum.tube.no_suction")
                    : Component.translatable("hud.arcanum.tube.suction", t.topValue(), suctionName(t.topKey()));
            boolean closed = arcanum.logistics.ValveBlock.closed(t.getBlockState());
            g.drawString(mc.font, Component.translatable(closed ? "hud.arcanum.tube.closed" : "hud.arcanum.tube", what, pull)
                    .withStyle(closed ? ChatFormatting.RED : ChatFormatting.AQUA), x, y, 0xFFFFFFFF, true);
            if (t.filter() != null) g.drawString(mc.font, Component.translatable("hud.arcanum.tube.filter", Essences.name(t.filter()))
                    .withStyle(ChatFormatting.GRAY), x, y + 10, 0xFFFFFFFF, true);
        } else if (target instanceof arcanum.logistics.PumpBlockEntity p) {
            g.drawString(mc.font, Component.translatable("hud.arcanum.pump", p.top()).withStyle(ChatFormatting.AQUA), x, y, 0xFFFFFFFF, true);
        } else if (target instanceof arcanum.logistics.SiphonBlockEntity s) {
            g.drawString(mc.font, Component.translatable("hud.arcanum.siphon." + s.status().name().toLowerCase())
                    .withStyle(s.status() == arcanum.logistics.SiphonBlockEntity.Status.WORKING ? ChatFormatting.AQUA : ChatFormatting.GRAY),
                    x, y, 0xFFFFFFFF, true);
        } else if (target instanceof arcanum.ward.AbsorberTotemBlockEntity t) {
            int left = t.ticksToBurst();
            g.drawString(mc.font, arcanum.ward.AbsorberTotemBlock.describe(t.stored(), left).copy()
                    .withStyle(left >= 0 ? ChatFormatting.RED : ChatFormatting.LIGHT_PURPLE), x, y, 0xFFFFFFFF, true);
            if (left >= 0) g.drawString(mc.font, Component.translatable("tooltip.arcanum.totem.discharge")
                    .withStyle(ChatFormatting.GRAY), x, y + 10, 0xFFFFFFFF, true);
        }
    }

    /** Название эссенции, к которой тянет трубка, или «любая». */
    private static Component suctionName(String key) {
        if (arcanum.logistics.logic.SuctionMath.ANY.equals(key)) return Component.translatable("hud.arcanum.tube.any");
        var id = net.minecraft.resources.ResourceLocation.tryParse(key);
        return id == null ? Component.literal(key) : Essences.name(id);
    }

    private static void renderAura(GuiGraphics g, Minecraft mc) {
        float ether = ClientHooks.auraEther, base = ClientHooks.auraBase, corruption = ClientHooks.auraCorruption;
        CorruptionMath.Stage stage = CorruptionMath.stage(corruption, base);
        int corruptionColor = switch (stage) {
            case CLEAN -> 0xFFB0B0B0;
            case SPOTS -> 0xFFC8A8E8;
            case POLLUTED -> 0xFFD070FF;
            case ROT, BREACH -> 0xFFFF6A9A;
        };
        MutableComponent corruptionText = Component.translatable("hud.arcanum.corruption", String.format("%.1f", corruption));
        if (stage != CorruptionMath.Stage.CLEAN) {
            corruptionText.append(" (").append(Component.translatable("hud.arcanum.stage." + stage.name().toLowerCase())).append(")");
        }
        MutableComponent text = Component.translatable("hud.arcanum.aura", Math.round(ether), Math.round(base))
                .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                .append(corruptionText.withStyle(s -> s.withColor(corruptionColor & 0xFFFFFF)));
        // Оберег чистоты: блок-сущности есть и на клиенте, поэтому чанк проверяется прямо здесь.
        if (mc.player != null && arcanum.ward.Wards.isWarded(mc.level, mc.player.blockPosition())) {
            text.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.translatable("hud.arcanum.warded").withStyle(ChatFormatting.WHITE));
        }
        g.drawString(mc.font, text, 4, 4, 0xFF9FD8FF, true);
        // Полоска: заполнение до базы; выше базы (перекачка, до 2 × base) — другим цветом.
        int barW = 80, x = 4, y = 15;
        float ratio = base <= 0 ? 0 : ether / base;
        g.fill(x - 1, y - 1, x + barW + 1, y + 3, 0xA0000000);
        g.fill(x, y, x + Math.round(barW * Math.min(1f, ratio)), y + 2, 0xFF7FC8FF);
        if (ratio > 1f) {
            int over = Math.round(barW * Math.min(1f, ratio - 1f));
            g.fill(x, y, x + over, y + 2, ratio > 1.5f ? 0xFFD070FF : 0xFFE8F4FF);
        }
        // Помутнение (14.1) — через Монокль.
        var warp = ClientHooks.knowledge.warp;
        if (warp.total() > 0) {
            g.drawString(mc.font, Component.translatable("hud.arcanum.warp", warp.total(), warp.temporary, warp.sticky, warp.permanent),
                    4, 21, 0xFFC090F0, true);
        }
    }
}
