package arcanum.core;

import arcanum.ArcanumMod;
import arcanum.client.ClientHooks;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchLogic;
import arcanum.research.ResearchManager;
import arcanum.research.Scanning;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.HashMap;
import java.util.Map;

/**
 * Сетевые пакеты (раздел 22.4 плана). Правило безопасности: любой C→S пакет заново
 * проверяется на сервере — расстояние, владение предметом, выполнение требований.
 */
public final class Net {
    private Net() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String name) {
        return new CustomPacketPayload.Type<>(ArcanumMod.rl(name));
    }

    // ---------- S→C ----------

    public record SyncCompositions(Map<ResourceLocation, EssenceList> items) implements CustomPacketPayload {
        public static final Type<SyncCompositions> TYPE = id("sync_compositions");
        public static final StreamCodec<ByteBuf, SyncCompositions> CODEC = ByteBufCodecs
                .<ByteBuf, ResourceLocation, EssenceList, Map<ResourceLocation, EssenceList>>map(HashMap::new, ResourceLocation.STREAM_CODEC, EssenceList.STREAM_CODEC)
                .map(SyncCompositions::new, SyncCompositions::items);

        @Override
        public Type<SyncCompositions> type() {
            return TYPE;
        }
    }

    public record SyncKnowledge(PlayerKnowledge knowledge) implements CustomPacketPayload {
        public static final Type<SyncKnowledge> TYPE = id("sync_knowledge");
        public static final StreamCodec<ByteBuf, SyncKnowledge> CODEC =
                ByteBufCodecs.fromCodec(PlayerKnowledge.CODEC).map(SyncKnowledge::new, SyncKnowledge::knowledge);

        @Override
        public Type<SyncKnowledge> type() {
            return TYPE;
        }
    }

    public record SyncResearch(Map<ResourceLocation, String> json) implements CustomPacketPayload {
        public static final Type<SyncResearch> TYPE = id("sync_research");
        public static final StreamCodec<ByteBuf, SyncResearch> CODEC = ByteBufCodecs
                .<ByteBuf, ResourceLocation, String, Map<ResourceLocation, String>>map(HashMap::new, ResourceLocation.STREAM_CODEC, ByteBufCodecs.stringUtf8(262144))
                .map(SyncResearch::new, SyncResearch::json);

        @Override
        public Type<SyncResearch> type() {
            return TYPE;
        }
    }

    public record AuraInfo(float ether, float base, float corruption) implements CustomPacketPayload {
        public static final Type<AuraInfo> TYPE = id("aura_info");
        public static final StreamCodec<ByteBuf, AuraInfo> CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, AuraInfo::ether, ByteBufCodecs.FLOAT, AuraInfo::base,
                ByteBufCodecs.FLOAT, AuraInfo::corruption, AuraInfo::new);

        @Override
        public Type<AuraInfo> type() {
            return TYPE;
        }
    }

    // ---------- C→S ----------

    public record ScanItem(ResourceLocation item) implements CustomPacketPayload {
        public static final Type<ScanItem> TYPE = id("scan_item");
        public static final StreamCodec<ByteBuf, ScanItem> CODEC = ResourceLocation.STREAM_CODEC.map(ScanItem::new, ScanItem::item);

        @Override
        public Type<ScanItem> type() {
            return TYPE;
        }
    }

    public record ScanBlock(BlockPos pos) implements CustomPacketPayload {
        public static final Type<ScanBlock> TYPE = id("scan_block");
        public static final StreamCodec<ByteBuf, ScanBlock> CODEC = BlockPos.STREAM_CODEC.map(ScanBlock::new, ScanBlock::pos);

        @Override
        public Type<ScanBlock> type() {
            return TYPE;
        }
    }

    public record ScanEntity(int entityId) implements CustomPacketPayload {
        public static final Type<ScanEntity> TYPE = id("scan_entity");
        public static final StreamCodec<ByteBuf, ScanEntity> CODEC = ByteBufCodecs.VAR_INT.map(ScanEntity::new, ScanEntity::entityId);

        @Override
        public Type<ScanEntity> type() {
            return TYPE;
        }
    }

    public record ResearchAdvance(ResourceLocation entry) implements CustomPacketPayload {
        public static final Type<ResearchAdvance> TYPE = id("research_advance");
        public static final StreamCodec<ByteBuf, ResearchAdvance> CODEC = ResourceLocation.STREAM_CODEC.map(ResearchAdvance::new, ResearchAdvance::entry);

        @Override
        public Type<ResearchAdvance> type() {
            return TYPE;
        }
    }

    /** Смена активной печати посоха в главной руке (клавиша R): шаг +1 или −1. */
    public record SelectSigil(int step) implements CustomPacketPayload {
        public static final Type<SelectSigil> TYPE = id("select_sigil");
        public static final StreamCodec<ByteBuf, SelectSigil> CODEC = ByteBufCodecs.VAR_INT.map(SelectSigil::new, SelectSigil::step);

        @Override
        public Type<SelectSigil> type() {
            return TYPE;
        }
    }

    /**
     * Клиентское событие Помутнения (14.2, 14.4 — его видит только этот игрок): 0 — ложная тень в точке (x, y, z),
     * 1 — слепая ярость (инвентарь не открывается). {@code ticks} — длительность.
     */
    public record WarpVisual(int kind, double x, double y, double z, int ticks) implements CustomPacketPayload {
        public static final int SHADOW = 0, RAGE = 1;
        public static final Type<WarpVisual> TYPE = id("warp_visual");
        public static final StreamCodec<ByteBuf, WarpVisual> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WarpVisual::kind, ByteBufCodecs.DOUBLE, WarpVisual::x, ByteBufCodecs.DOUBLE, WarpVisual::y,
                ByteBufCodecs.DOUBLE, WarpVisual::z, ByteBufCodecs.VAR_INT, WarpVisual::ticks, WarpVisual::new);

        @Override
        public Type<WarpVisual> type() {
            return TYPE;
        }
    }

    /** S→C: событие мира (п. 4.142): номер {@link arcanum.event.logic.EventMath.Kind} или −1 — небо спокойно; сколько тактов оно уже идёт. */
    public record WorldEvent(int kind, int age) implements CustomPacketPayload {
        public static final Type<WorldEvent> TYPE = id("world_event");
        public static final StreamCodec<ByteBuf, WorldEvent> CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, WorldEvent::kind, ByteBufCodecs.VAR_INT, WorldEvent::age, WorldEvent::new);

        @Override
        public Type<WorldEvent> type() {
            return TYPE;
        }
    }

    /** S→C: отклик мира (п. 4.55) — род эффекта ({@link Fx.Kind}), точка, направление, цвет, сила; рисует клиент. */
    public record WorldFx(int kind, double x, double y, double z, float dx, float dy, float dz, int color, float strength)
            implements CustomPacketPayload {
        public static final Type<WorldFx> TYPE = id("world_fx");
        public static final StreamCodec<ByteBuf, WorldFx> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeByte(p.kind());
            buf.writeDouble(p.x());
            buf.writeDouble(p.y());
            buf.writeDouble(p.z());
            buf.writeFloat(p.dx());
            buf.writeFloat(p.dy());
            buf.writeFloat(p.dz());
            buf.writeInt(p.color());
            buf.writeFloat(p.strength());
        }, buf -> new WorldFx(buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readInt(), buf.readFloat()));

        @Override
        public Type<WorldFx> type() {
            return TYPE;
        }
    }

    /** S→C: кирка Эфирной стали заплатила эфиром — подсветить руды вокруг (клиент знает блоки сам, 20.1). */
    public record OreReveal(BlockPos center, int radius, int ticks) implements CustomPacketPayload {
        public static final Type<OreReveal> TYPE = id("ore_reveal");
        public static final StreamCodec<ByteBuf, OreReveal> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OreReveal::center, ByteBufCodecs.VAR_INT, OreReveal::radius,
                ByteBufCodecs.VAR_INT, OreReveal::ticks, OreReveal::new);

        @Override
        public Type<OreReveal> type() {
            return TYPE;
        }
    }

    // ---------- Плетение (раздел 6): клиент только рисует, решает сервер (6.5) ----------

    /** C→S: открыть Плетение записи на Столе исследователя. */
    public record WeaveOpen(BlockPos table, ResourceLocation entry) implements CustomPacketPayload {
        public static final Type<WeaveOpen> TYPE = id("weave_open");
        public static final StreamCodec<ByteBuf, WeaveOpen> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WeaveOpen::table, ResourceLocation.STREAM_CODEC, WeaveOpen::entry, WeaveOpen::new);

        @Override
        public Type<WeaveOpen> type() {
            return TYPE;
        }
    }

    /** C→S: 0 — «Завершить», 1 — «Подсказка»; выкладка — клетки и id эссенций в {@code placed}. */
    public record WeaveAction(int action, BlockPos table, ResourceLocation entry, net.minecraft.nbt.CompoundTag placed) implements CustomPacketPayload {
        public static final int FINISH = 0, HINT = 1;
        public static final Type<WeaveAction> TYPE = id("weave_action");
        public static final StreamCodec<ByteBuf, WeaveAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WeaveAction::action, BlockPos.STREAM_CODEC, WeaveAction::table,
                ResourceLocation.STREAM_CODEC, WeaveAction::entry, ByteBufCodecs.COMPOUND_TAG, WeaveAction::placed, WeaveAction::new);

        @Override
        public Type<WeaveAction> type() {
            return TYPE;
        }
    }

    /** S→C: поле, итог, подсказка или ошибка Плетения (поле «kind» в данных). */
    public record WeaveReply(net.minecraft.nbt.CompoundTag data) implements CustomPacketPayload {
        public static final Type<WeaveReply> TYPE = id("weave_reply");
        public static final StreamCodec<ByteBuf, WeaveReply> CODEC = ByteBufCodecs.COMPOUND_TAG.map(WeaveReply::new, WeaveReply::data);

        @Override
        public Type<WeaveReply> type() {
            return TYPE;
        }
    }

    /** Открыть вкладку аксессуаров (п. 4.63). */
    public record OpenAccessories() implements CustomPacketPayload {
        public static final Type<OpenAccessories> TYPE = id("open_accessories");
        public static final StreamCodec<ByteBuf, OpenAccessories> CODEC = StreamCodec.unit(new OpenAccessories());

        @Override
        public Type<OpenAccessories> type() {
            return TYPE;
        }
    }

    /** Аксессуары игрока entity — ему самому и тем, кто его видит (рисуются на персонаже). */
    public record AccessorySync(int entity, java.util.List<net.minecraft.world.item.ItemStack> items) implements CustomPacketPayload {
        public static final Type<AccessorySync> TYPE = id("accessory_sync");
        public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, AccessorySync> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AccessorySync::entity,
                net.minecraft.world.item.ItemStack.OPTIONAL_LIST_STREAM_CODEC, AccessorySync::items, AccessorySync::new);

        @Override
        public Type<AccessorySync> type() {
            return TYPE;
        }
    }

    // ---------- Фамильяры (п. 4.121) ----------

    /** C→S: приказ из карточки фамильяра: 0–2 — за мной, ждать, у места; 3 — отпустить, 4 — снять седло. */
    public record FamiliarOrder(int entity, int action) implements CustomPacketPayload {
        public static final Type<FamiliarOrder> TYPE = id("familiar_order");
        public static final StreamCodec<ByteBuf, FamiliarOrder> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FamiliarOrder::entity, ByteBufCodecs.VAR_INT, FamiliarOrder::action, FamiliarOrder::new);

        @Override
        public Type<FamiliarOrder> type() {
            return TYPE;
        }
    }

    /** C→S: клавиша «приём фамильяра»; target — на кого смотрит игрок, −1 — ни на кого. */
    public record FamiliarAbility(int target) implements CustomPacketPayload {
        public static final Type<FamiliarAbility> TYPE = id("familiar_ability");
        public static final StreamCodec<ByteBuf, FamiliarAbility> CODEC = ByteBufCodecs.VAR_INT.map(FamiliarAbility::new, FamiliarAbility::target);

        @Override
        public Type<FamiliarAbility> type() {
            return TYPE;
        }
    }

    /** S→C: разговор с арканистом (п. 4.123) — открыть экран или обновить уже открытый. */
    public record ArcanistTalk(int entity, int renown, java.util.List<arcanum.tower.errand.Errands.View> errands) implements CustomPacketPayload {
        public static final Type<ArcanistTalk> TYPE = id("arcanist_talk");
        public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, ArcanistTalk> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ArcanistTalk::entity, ByteBufCodecs.VAR_INT, ArcanistTalk::renown,
                arcanum.tower.errand.Errands.View.LIST, ArcanistTalk::errands, ArcanistTalk::new);

        @Override
        public Type<ArcanistTalk> type() {
            return TYPE;
        }
    }

    /** C→S: ответ арканисту — торговля, взять, сдать, бросить поручение, попрощаться (Errands.TRADE…CLOSE). */
    public record ArcanistAction(int entity, int action, ResourceLocation errand) implements CustomPacketPayload {
        public static final Type<ArcanistAction> TYPE = id("arcanist_action");
        public static final StreamCodec<ByteBuf, ArcanistAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ArcanistAction::entity, ByteBufCodecs.VAR_INT, ArcanistAction::action,
                ResourceLocation.STREAM_CODEC, ArcanistAction::errand, ArcanistAction::new);

        @Override
        public Type<ArcanistAction> type() {
            return TYPE;
        }
    }

    /** C→S: вся раскладка чертежа разом — из JEI (п. 4.133). */
    public record BlueprintFill(java.util.List<ItemStack> grid) implements CustomPacketPayload {
        public static final Type<BlueprintFill> TYPE = id("blueprint_fill");
        public static final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, BlueprintFill> CODEC =
                ItemStack.OPTIONAL_LIST_STREAM_CODEC.map(BlueprintFill::new, BlueprintFill::grid);

        @Override
        public Type<BlueprintFill> type() {
            return TYPE;
        }
    }

    /** S→C: открыть книгу улова (п. 4.146). */
    public record CatchBook(arcanum.angling.CatchLog log) implements CustomPacketPayload {
        public static final Type<CatchBook> TYPE = id("catch_book");
        public static final StreamCodec<ByteBuf, CatchBook> CODEC = ByteBufCodecs.fromCodec(arcanum.angling.CatchLog.CODEC).map(CatchBook::new, CatchBook::log);

        @Override
        public Type<CatchBook> type() {
            return TYPE;
        }
    }

    // ---------- Регистрация ----------

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        // Клиентские обработчики вынесены в ClientHooks: на выделенном сервере этот класс не загружается,
        // потому что лямбды ниже там никогда не вызываются.
        r.playToClient(SyncCompositions.TYPE, SyncCompositions.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onCompositions(p)));
        r.playToClient(SyncKnowledge.TYPE, SyncKnowledge.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onKnowledge(p)));
        r.playToClient(SyncResearch.TYPE, SyncResearch.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onResearch(p)));
        r.playToClient(AuraInfo.TYPE, AuraInfo.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onAura(p)));
        r.playToClient(WarpVisual.TYPE, WarpVisual.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.WarpClient.onVisual(p)));
        r.playToClient(OreReveal.TYPE, OreReveal.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.OreRevealClient.reveal(p)));
        r.playToClient(WorldEvent.TYPE, WorldEvent.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.EventSky.on(p)));
        r.playToClient(WorldFx.TYPE, WorldFx.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.WorldFx.play(p)));
        r.playToClient(CatchBook.TYPE, CatchBook.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.CatchBookScreen.open(p.log())));
        r.playToClient(AccessorySync.TYPE, AccessorySync.CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onAccessories(p)));
        r.playToServer(OpenAccessories.TYPE, OpenAccessories.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.accessory.Accessories.open(sp);
        }));
        r.playToClient(WeaveReply.TYPE, WeaveReply.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.WeaveScreen.onReply(p.data())));
        r.playToServer(WeaveOpen.TYPE, WeaveOpen.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.weave.Weaving.open(sp, p.table(), p.entry());
        }));
        r.playToServer(WeaveAction.TYPE, WeaveAction.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.weave.Weaving.action(sp, p.action(), p.table(), p.entry(), p.placed());
        }));

        r.playToClient(ArcanistTalk.TYPE, ArcanistTalk.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.ArcanistScreen.onTalk(p)));
        r.playToServer(ArcanistAction.TYPE, ArcanistAction.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.tower.errand.Errands.onAction(sp, p.entity(), p.action(), p.errand());
        }));
        r.playToClient(arcanum.gate.Gates.View.TYPE, arcanum.gate.Gates.View.CODEC, (p, ctx) -> ctx.enqueueWork(() -> arcanum.client.GateScreen.onView(p)));
        r.playToServer(arcanum.gate.Gates.Action.TYPE, arcanum.gate.Gates.Action.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.gate.Gates.onAction(sp, p);
        }));
        r.playToServer(FamiliarOrder.TYPE, FamiliarOrder.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.familiar.Familiars.onCard(sp, p.entity(), p.action());
        }));
        r.playToServer(FamiliarAbility.TYPE, FamiliarAbility.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) arcanum.familiar.Familiars.ability(sp, p.target());
        }));

        r.playToServer(BlueprintFill.TYPE, BlueprintFill.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player().containerMenu instanceof arcanum.machine.BlueprintMenu m && p.grid().size() <= arcanum.machine.Blueprint.CELLS) m.fill(p.grid());
        }));
        r.playToServer(ScanItem.TYPE, ScanItem.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && BuiltInRegistries.ITEM.containsKey(p.item())) {
                Scanning.scanItem(sp, BuiltInRegistries.ITEM.get(p.item()));
            }
        }));
        r.playToServer(ScanBlock.TYPE, ScanBlock.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) Scanning.scanBlock(sp, p.pos());
        }));
        r.playToServer(ScanEntity.TYPE, ScanEntity.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) Scanning.scanEntity(sp, p.entityId());
        }));
        r.playToServer(ResearchAdvance.TYPE, ResearchAdvance.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) ResearchLogic.advance(sp, p.entry());
        }));
        r.playToServer(SelectSigil.TYPE, SelectSigil.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            // Клиенту не доверяем (раздел 22.4): шаг только ±1, посох — в главной руке самого игрока.
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            ItemStack staff = sp.getMainHandItem();
            if (!(staff.getItem() instanceof StaffItem)) return;
            StaffData data = StaffItem.data(staff);
            if (data.sigils().size() < 2) return;
            StaffItem.setData(staff, data.withActive(data.active() + Integer.signum(p.step())));
            var sigil = StaffItem.data(staff).activeSigil();
            if (sigil != null) sp.displayClientMessage(Component.translatable("message.arcanum.sigil_selected",
                    Component.translatable("sigil.arcanum." + sigil.id)), true);
        }));
    }

    // ---------- Отправка ----------

    /** Отправка только тем клиентам, у которых есть канал мода (иначе NeoForge бросает исключение). */
    public static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection != null && player.connection.hasChannel(payload.type())) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    public static void syncKnowledge(ServerPlayer player) {
        send(player, new SyncKnowledge(PlayerKnowledge.of(player).copy()));
    }

    public static void syncData(ServerPlayer player) {
        Map<ResourceLocation, EssenceList> items = new HashMap<>();
        Compositions.INSTANCE.items(player.server).forEach((item, list) -> items.put(BuiltInRegistries.ITEM.getKey(item), list));
        send(player, new SyncCompositions(items));
        send(player, new SyncResearch(ResearchManager.INSTANCE.json()));
    }
}
