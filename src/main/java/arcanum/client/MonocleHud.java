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
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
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

import java.util.ArrayList;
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
            scanDone = Util.getMillis();
            gazeTicks = -40;
        }
    }

    /** Ещё не изученная цель под прицелом: BlockPos, Integer (id сущности) или null. */
    private static Object currentTarget(Minecraft mc, PlayerKnowledge k) {
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getLocation().distanceToSqr(mc.player.getEyePosition()) > Scanning.MAX_DISTANCE * Scanning.MAX_DISTANCE) return null;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = mc.level.getBlockState(bhr.getBlockPos());
            if (state.is(arcanum.core.Reg.GATE_PART.get())) state = arcanum.core.Reg.GATE.get().defaultBlockState();
            else if (state.is(arcanum.core.Reg.MACHINE_PART.get())) state = arcanum.machine.Machines.whole(mc.level, bhr.getBlockPos(), state);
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

    private static final int COL_ETHER = 0xFF6CC8FF, COL_BLIGHT = 0xFFC060F0;
    private static final UiShapes.Glide AURA = new UiShapes.Glide(), BLIGHT = new UiShapes.Glide(), GAUGE = new UiShapes.Glide();
    /** Цель плашки у прицела и когда на неё навелись: строки проявляются по очереди. */
    private static Object infoTarget;
    private static long infoSince, scanDone = Long.MIN_VALUE / 2;
    private static float scanShown;

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || !wearing(mc)) return;
        if (mc.screen != null) return;
        int w = g.guiWidth(), h = g.guiHeight();
        renderScan(g, mc, w / 2f, h / 2f, delta.getGameTimeDeltaPartialTick(true));
        // Аура текущего чанка (раздел 7.4): «Эфир 132/150 · Скверна 4» и трубка-шкала.
        if (auraShown(mc)) renderAura(g, mc);
        renderInfo(g, mc, w, h);
    }

    // ---------- Кольцо изучения ----------

    /** Изучение взглядом: вокруг прицела замыкается кольцо со знаками, в конце — вспышка. */
    private static void renderScan(GuiGraphics g, Minecraft mc, float cx, float cy, float partial) {
        int total = Config.SCAN_TICKS.get();
        boolean going = gazeTarget != null && gazeTicks > 0;
        scanShown = Mth.clamp(scanShown + (going ? 0.12f : -0.08f), 0f, 1f);
        float burst = (Util.getMillis() - scanDone) / (420f * UiMotion.slow);
        if (burst >= 0f && burst < 1f) {
            float size = 44f * (1f + 0.5f * burst);
            UiShapes.image(g, "hud_scan", cx - size / 2, cy - size / 2, size, size, UiShapes.alpha(0xFFF0B0, (1f - burst) * 0.9f));
        }
        if (scanShown <= 0f || !going) return;
        float k = Mth.clamp((gazeTicks + partial) / total, 0f, 1f), time = (Util.getMillis() % 600_000L) / 1000f;
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0f);
        g.pose().scale(0.86f + 0.14f * scanShown, 0.86f + 0.14f * scanShown, 1f);
        UiShapes.image(g, "hud_scan", -22, -22, 44, 44, UiShapes.alpha(0x3A6A88, 0.4f * scanShown));
        UiShapes.sector(g, "hud_scan", 0, 0, 44, 0f, k, UiShapes.alpha(0x8CE8FF, scanShown));
        float a = k * Mth.TWO_PI, r = 17.4f;
        UiShapes.dot(g, Mth.sin(a) * r, -Mth.cos(a) * r, 2.6f + 0.5f * Mth.sin(time * 9f), UiShapes.alpha(0x8CE8FF, 0.35f * scanShown));
        UiShapes.dot(g, Mth.sin(a) * r, -Mth.cos(a) * r, 1.2f, UiShapes.alpha(0xFFFFFF, scanShown));
        g.pose().popPose();
        Component label = Component.translatable("hud.arcanum.scanning");
        g.drawString(mc.font, label, (int) cx - mc.font.width(label) / 2, (int) cy + 25, UiShapes.alpha(0xA8ECFF, Math.max(0.05f, scanShown)), true);
    }

    // ---------- Плашка у прицела ----------

    /** Что показать о цели: строки и, если есть чем мерить, шкала под заголовком. */
    private static final class Info {
        final Object target;
        final List<Component> lines = new ArrayList<>();
        float gauge = -1f;
        int color = COL_ETHER;

        Info(Object target) {
            this.target = target;
        }

        Info line(Component c) {
            lines.add(c);
            return this;
        }

        Info gauge(double value, double max, int color) {
            gauge = max <= 0 ? 0f : Mth.clamp((float) (value / max), 0f, 1f);
            this.color = color;
            return this;
        }

        void essences(Minecraft mc, EssenceList list, int limit) {
            for (Map.Entry<ResourceLocation, Integer> e : list.sorted()) {
                if (limit-- <= 0) break;
                lines.add(essenceLine(mc, ClientHooks.knowledge, e.getKey(), e.getValue()));
            }
        }
    }

    private static void renderInfo(GuiGraphics g, Minecraft mc, int w, int h) {
        Info info = info(mc);
        if (info == null || info.lines.isEmpty()) {
            infoTarget = null;
            return;
        }
        if (!info.target.equals(infoTarget)) {
            infoTarget = info.target;
            infoSince = Util.getMillis();
            GAUGE.value = GAUGE.lag = 0f;
        }
        boolean gauge = info.gauge >= 0f;
        int text = gauge ? 72 : 0;
        // п. 4.120: справа от прицела места — полэкрана; длинная строка (ритуал, дистиллятор) переносится, а не уходит за край
        int room = Math.max(96, w / 2 - 32 - 16 - 4);
        List<net.minecraft.util.FormattedCharSequence> rows = new ArrayList<>();
        int head = 0;
        for (int i = 0; i < info.lines.size(); i++) {
            rows.addAll(mc.font.split(info.lines.get(i), room));
            if (i == 0) head = rows.size() - 1;
        }
        for (var c : rows) text = Math.max(text, mc.font.width(c));
        int pw = text + 16, ph = 10 + rows.size() * 10 + (gauge ? 11 : 0);
        int x = w / 2 + 32, y = Math.max(4, Math.min(h / 2 - 10, h - 52 - ph));
        float in = UiMotion.ease(infoSince, 180);
        g.pose().pushPose();
        g.pose().translate((1f - in) * 6f, 0f, 0f);
        g.setColor(1f, 1f, 1f, in);
        RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl("hud_plate"), x, y, pw, ph);
        RenderSystem.disableBlend();
        g.setColor(1f, 1f, 1f, 1f);
        int ty = y + 6;
        for (int i = 0; i < rows.size(); i++) {
            float a = Mth.clamp((Util.getMillis() - infoSince - i * 35) / (160f * UiMotion.slow), 0f, 1f);
            if (a > 0.04f) g.drawString(mc.font, rows.get(i), x + 8, ty, UiShapes.alpha(0xFFFFFF, a), true);
            ty += 10;
            if (i == head && gauge) {
                GAUGE.to(info.gauge);
                g.setColor(1f, 1f, 1f, in); // шкала проявляется вместе с плашкой
                UiShapes.vial(g, x + 7, ty, pw - 14, GAUGE.value, info.color, 0f, 0);
                g.setColor(1f, 1f, 1f, 1f);
                ty += 11;
            }
        }
        g.pose().popPose();
    }

    private static Info info(Minecraft mc) {
        // Узел силы под прицелом: тип, яркость и запас эссенций.
        if (mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof AuraNode node) {
            Info info = new Info(node.getId()).line(node.describe().copy().withStyle(ChatFormatting.AQUA));
            if (node.nodeType() == NodeType.DIM) {
                info.line(Component.translatable(node.isFed() ? "hud.arcanum.node_fed" : "hud.arcanum.node_hungry").withStyle(ChatFormatting.GRAY));
            }
            info.essences(mc, node.stock(), 10);
            return info;
        }
        if (!(mc.hitResult instanceof BlockHitResult bhr) || mc.hitResult.getType() != HitResult.Type.BLOCK) return null;
        var at = bhr.getBlockPos();
        var state = mc.level.getBlockState(at);
        if (state.is(arcanum.core.Reg.GATE_PART.get())) at = arcanum.gate.GatePartBlock.master(state, at); // любая клетка арки — это её порог
        if (state.is(arcanum.core.Reg.MACHINE_PART.get())) at = arcanum.machine.MachinePartBlock.master(state, at);
        var target = mc.level.getBlockEntity(at);
        Info info = new Info(at);
        if (target instanceof CrucibleBlockEntity be) {
            boolean boiling = be.water() > 0 && be.temperature() >= CrucibleBlockEntity.BOIL_TEMP;
            info.line(Component.translatable("hud.arcanum.crucible", be.water(), Math.round(be.temperature()))
                    .withStyle(boiling ? ChatFormatting.GOLD : ChatFormatting.GRAY));
            if (be.brew() != null) {
                info.gauge(be.portions(), arcanum.brew.logic.BrewMath.PORTIONS, 0xFF000000 | be.brew().color);
                info.line(Component.translatable("hud.arcanum.brew", Component.translatable("brew.arcanum." + be.brew().id), be.portions()).withStyle(ChatFormatting.AQUA));
                return info;
            }
            info.gauge(be.total(), Config.CRUCIBLE_CAPACITY.get(), 0xFFB48CFF);
            info.line(Component.translatable("hud.arcanum.solution", be.total(), Config.CRUCIBLE_CAPACITY.get()).withStyle(ChatFormatting.GRAY));
            info.essences(mc, new EssenceList(be.solution()), 8);
            return info;
        }
        return logistics(info, mc, target) ? info : null;
    }

    /** Дистилляция (12.2), алтарь, трубки и тотем под прицелом. */
    private static boolean logistics(Info info, Minecraft mc, net.minecraft.world.level.block.entity.BlockEntity target) {
        if (target instanceof arcanum.logistics.EssenceJarBlockEntity jar) {
            info.line(arcanum.logistics.EssenceJarBlock.describe(jar.data()).copy().withStyle(ChatFormatting.AQUA));
            var essence = jar.essence();
            info.gauge(jar.amount(), arcanum.logistics.logic.JarMath.CAPACITY,
                    essence == null ? COL_ETHER : 0xFF000000 | Essences.color(mc.level.registryAccess(), essence));
        } else if (target instanceof arcanum.logistics.DistillerBlockEntity d) {
            var status = d.status();
            ChatFormatting color = switch (status) {
                case WORKING -> ChatFormatting.GREEN;
                case IDLE -> ChatFormatting.GRAY;
                default -> ChatFormatting.GOLD;
            };
            info.line(Component.translatable("hud.arcanum.distiller." + status.name().toLowerCase()).withStyle(color));
            var in = d.input().getStackInSlot(0);
            if (!in.isEmpty()) info.line(Component.translatable("hud.arcanum.distiller_input", in.getHoverName(), in.getCount()).withStyle(ChatFormatting.GRAY));
            info.essences(mc, d.buffer(), 10);
        } else if (target instanceof arcanum.ritual.RitualMatrixBlockEntity m) {
            // Алтарь (11.3): «весы» стабильности — зелёные при S ≥ 10 (сбоев нет), жёлтые от 5, красные ниже.
            double s;
            boolean idle = m.phase() == arcanum.ritual.RitualMatrixBlockEntity.Phase.IDLE;
            if (!idle) {
                info.line(Component.translatable("hud.arcanum.ritual." + m.phase().name().toLowerCase(),
                        m.preview().getHoverName(), Math.round(m.progress() * 100)).withStyle(ChatFormatting.LIGHT_PURPLE));
                info.gauge(m.progress(), 1, 0xFFE08CFF);
                s = m.stability();
            } else {
                var st = arcanum.ritual.AltarStructure.scan(mc.level, m.getBlockPos());
                s = st.stability(0, ClientHooks.auraCorruption);
                info.line(Component.translatable("hud.arcanum.ritual.structure", st.outer().size()).withStyle(ChatFormatting.GRAY));
            }
            ChatFormatting color = s >= 10 ? ChatFormatting.GREEN : s >= 5 ? ChatFormatting.YELLOW : ChatFormatting.RED;
            info.line(Component.translatable(idle ? "hud.arcanum.ritual.stability_base" : "hud.arcanum.ritual.stability", String.format("%.1f", s),
                    Math.round(arcanum.ritual.logic.AltarMath.failChance(s) * 100)).withStyle(color));
            info.essences(mc, m.need(), 12);
        } else if (target instanceof arcanum.gate.GateBlockEntity gate) { // врата (п. 4.124): имя, запас эфира, тропы
            if (gate.whole()) {
                info.line(arcanum.gate.Gates.title(gate.gateName(), gate.getBlockPos()).copy().withStyle(s -> s.withColor(gate.color())));
                info.gauge(gate.ether(), arcanum.gate.logic.GateMath.CAPACITY, 0xFF000000 | gate.color());
                info.line(Component.translatable("hud.arcanum.gate.paths", gate.links().length, arcanum.gate.logic.GateMath.LINKS).withStyle(ChatFormatting.GRAY));
            } else info.line(Component.translatable("message.arcanum.gate.broken", arcanum.gate.logic.GateMath.REPAIR - gate.repair()).withStyle(ChatFormatting.GOLD));
        } else if (target instanceof arcanum.machine.MachineBlockEntity m) { // большие машины (п. 4.132): что делает, запас эфира, чего ждёт
            info.line(m.line().copy().withStyle(m.working() ? ChatFormatting.AQUA : m.status().calm() ? ChatFormatting.GRAY : ChatFormatting.GOLD));
            info.gauge(m.ether(), arcanum.machine.logic.MachineMath.CAPACITY, 0xFF5FC8FF);
            if (!m.wanted().isEmpty()) info.essences(mc, new EssenceList(m.wanted()), 6);
        } else if (target instanceof arcanum.garden.EssenceFlowerBlockEntity flower) { // сад (п. 4.143): кто растёт, какого сорта, на какой стадии
            info.line(Component.translatable("monocle.arcanum.flower", arcanum.garden.Garden.title(mc.level, flower.essence(), flower.quality()), flower.getBlockState().getValue(arcanum.garden.EssenceFlowerBlock.AGE) + 1));
        } else if (target instanceof arcanum.machine.ThreadReelBlockEntity r) { // нитевод (п. 4.133): куда ведёт, что пропускает
            info.line(r.target() == null ? Component.translatable("hud.arcanum.reel.end").withStyle(ChatFormatting.GRAY)
                    : Component.translatable(r.stuck() ? "hud.arcanum.reel.stuck" : "hud.arcanum.reel.link", Math.round(Math.sqrt(r.target().distSqr(r.getBlockPos())))).withStyle(r.stuck() ? ChatFormatting.GOLD : ChatFormatting.AQUA));
            if (!r.filter().isEmpty()) info.line(Component.translatable("hud.arcanum.reel.filter", r.filter().getHoverName()).withStyle(ChatFormatting.GRAY));
        } else if (target instanceof arcanum.logistics.FilterColumnBlockEntity f) {
            info.line(Component.translatable("hud.arcanum.filter", Math.round(f.fill()), Math.round(arcanum.logistics.logic.DistillMath.FILTER_CAPACITY))
                    .withStyle(f.filters() ? ChatFormatting.GRAY : ChatFormatting.RED));
            info.gauge(f.fill(), arcanum.logistics.logic.DistillMath.FILTER_CAPACITY, f.filters() ? 0xFFB8A0D8 : 0xFFFF6A6A);
        } else if (target instanceof arcanum.logistics.TubeBlockEntity t) {
            Component what = t.essence() == null ? Component.translatable("hud.arcanum.tube.empty") : Essences.name(t.essence());
            Component pull = t.topValue() <= 0 ? Component.translatable("hud.arcanum.tube.no_suction")
                    : Component.translatable("hud.arcanum.tube.suction", t.topValue(), suctionName(t.topKey()));
            boolean closed = arcanum.logistics.ValveBlock.closed(t.getBlockState());
            info.line(Component.translatable(closed ? "hud.arcanum.tube.closed" : "hud.arcanum.tube", what, pull)
                    .withStyle(closed ? ChatFormatting.RED : ChatFormatting.AQUA));
            if (t.filter() != null) info.line(Component.translatable("hud.arcanum.tube.filter", Essences.name(t.filter())).withStyle(ChatFormatting.GRAY));
        } else if (target instanceof arcanum.logistics.PumpBlockEntity p) {
            info.line(Component.translatable("hud.arcanum.pump", p.top()).withStyle(ChatFormatting.AQUA));
        } else if (target instanceof arcanum.logistics.SiphonBlockEntity s) {
            info.line(Component.translatable("hud.arcanum.siphon." + s.status().name().toLowerCase())
                    .withStyle(s.status() == arcanum.logistics.SiphonBlockEntity.Status.WORKING ? ChatFormatting.AQUA : ChatFormatting.GRAY));
        } else if (target instanceof arcanum.ward.AbsorberTotemBlockEntity t) {
            int left = t.ticksToBurst();
            info.line(arcanum.ward.AbsorberTotemBlock.describe(t.stored(), left).copy().withStyle(left >= 0 ? ChatFormatting.RED : ChatFormatting.LIGHT_PURPLE));
            info.gauge(t.stored(), arcanum.ward.logic.WardMath.TOTEM_CAPACITY, left >= 0 ? 0xFFFF6A8A : COL_BLIGHT);
            if (left >= 0) info.line(Component.translatable("tooltip.arcanum.totem.discharge").withStyle(ChatFormatting.GRAY));
        } else {
            return false;
        }
        return true;
    }

    /** Название эссенции, к которой тянет трубка, или «любая». */
    private static Component suctionName(String key) {
        if (arcanum.logistics.logic.SuctionMath.ANY.equals(key)) return Component.translatable("hud.arcanum.tube.any");
        var id = net.minecraft.resources.ResourceLocation.tryParse(key);
        return id == null ? Component.literal(key) : Essences.name(id);
    }

    /** Полосы боссов (п. 4.144): левый край самой широкой и низ последней. Плашка ауры, что наехала бы на них, встаёт ниже. */
    private static int barsLeft, barsBottom, plateWidth;
    private static long barsAt;
    private static final UiShapes.Glide SHIFT = new UiShapes.Glide();

    @SubscribeEvent
    static void onBossBar(net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent.BossEventProgress event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int left = event.getX() + 91 - Math.max(91, mc.font.width(event.getBossEvent().getName()) / 2);
        boolean first = event.getY() <= 12;
        barsLeft = first ? left : Math.min(barsLeft, left);
        barsBottom = event.getY() + 7;
        barsAt = mc.level.getGameTime();
    }

    private static int shift(Minecraft mc) {
        SHIFT.to(Math.abs(mc.level.getGameTime() - barsAt) < 10 && plateWidth + 8 > barsLeft ? barsBottom : 0);
        return Math.round(SHIFT.value);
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
        // Трубка: эфир слева (выше базы — светлой жидкостью поверх), Скверна навстречу справа — видно, как её теснят.
        var warp = ClientHooks.knowledge.warp;
        int pw = Math.max(mc.font.width(text), 96) + 16;
        Component mind = warp.total() <= 0 ? null : warpLine(mc, warp.total(), warp.temporary, warp.sticky, warp.permanent, g.guiWidth() * 0.6f - 30);
        if (mind != null) pw = Math.max(pw, mc.font.width(mind) + 30);
        plateWidth = pw;
        g.pose().pushPose();
        g.pose().translate(0, shift(mc), 0);
        RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl("hud_plate"), 3, 3, pw, mind == null ? 28 : 41);
        RenderSystem.disableBlend();
        g.drawString(mc.font, text, 11, 8, 0xFFA8E0FF, true);
        AURA.to(base <= 0 ? 0 : ether / base);
        BLIGHT.to(base <= 0 ? 0 : Math.min(1f, corruption / base));
        float over = AURA.value - 1f;
        UiShapes.vial(g, 10, 18, pw - 14, Math.min(1f, AURA.value), COL_ETHER, BLIGHT.value, COL_BLIGHT,
                over > 0.01f ? over : 0f, over > 0.5f ? 0xFFE0A0FF : 0xFFFFE9A8);
        // Помутнение (14.1) — через Монокль.
        if (mind != null) {
            RenderSystem.enableBlend();
            g.blitSprite(PaperUi.WARP_EYE, 10, 28, 11, 11);
            RenderSystem.disableBlend();
            g.drawString(mc.font, mind, 24, 30, 0xFFD0A8F8, true);
        }
        g.pose().popPose();
    }

    /** Помутнение и из чего оно (п. 4.120): только то, что есть; не помещается — одно число, подробности есть в журнале. */
    private static Component warpLine(Minecraft mc, int total, int temporary, int sticky, int permanent, float max) {
        MutableComponent all = Component.translatable("hud.arcanum.warp", total), kinds = Component.empty();
        int[] n = {temporary, sticky, permanent};
        String[] key = {"temporary", "sticky", "permanent"};
        for (int i = 0; i < n.length; i++) {
            if (n[i] <= 0) continue;
            if (!kinds.getSiblings().isEmpty()) kinds.append(" · ");
            kinds.append(Component.translatable("hud.arcanum.warp." + key[i], n[i]));
        }
        Component full = all.copy().append(" (").append(kinds).append(")");
        return mc.font.width(full) <= max ? full : all;
    }

    private static boolean auraShown(Minecraft mc) {
        return mc.screen == null && mc.level.getGameTime() - ClientHooks.auraTime < 60;
    }

    /** Нижний край плашки ауры — ниже неё встаёт сфера посоха; без Монокля 0. */
    static int bottom(Minecraft mc) {
        if (mc.level == null || !wearing(mc) || !auraShown(mc)) return 0;
        return shift(mc) + (ClientHooks.knowledge.warp.total() > 0 ? 44 : 31);
    }
}
