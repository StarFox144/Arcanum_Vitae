package arcanum.ritual;

import arcanum.aura.ChunkAura;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.logistics.EssenceHandler;
import arcanum.research.PlayerKnowledge;
import arcanum.ritual.logic.AltarMath;
import arcanum.ritual.logic.AltarMath.Failure;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.ward.AbsorberTotemItem;
import arcanum.ward.logic.WardMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Матрица Ритуального алтаря (11.2): запускается посохом, проверяет рецепт по пьедесталам, вытягивает эссенции
 * из хранилищ в радиусе 12 блоков, раз в секунду считает стабильность и бросает шанс сбоя (11.3–11.4).
 */
public class RitualMatrixBlockEntity extends BlockEntity implements EssenceHandler, arcanum.logistics.Suction {
    public enum Phase { IDLE, RUNNING, WAITING_COMPONENTS, WAITING_ESSENCES }

    @Nullable private ResourceLocation recipeId;
    private final Map<ResourceLocation, Integer> need = new TreeMap<>();
    private int drawnUnits;
    private int elapsed;
    private int duration;
    private int waited;
    private Phase phase = Phase.IDLE;
    private float stability;
    @Nullable private UUID starter;
    private ItemStack preview = ItemStack.EMPTY;

    public RitualMatrixBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.RITUAL_MATRIX_BE.get(), pos, state);
    }

    public Phase phase() {
        return phase;
    }

    public float stability() {
        return stability;
    }

    public ItemStack preview() {
        return preview;
    }

    public EssenceList need() {
        return new EssenceList(need);
    }

    /** Доля пройденного времени ритуала, 0…1. */
    public float progress() {
        return duration <= 0 ? 0f : Math.min(1f, elapsed / (float) duration);
    }

    // ---------- Запуск ----------

    /** Запуск посохом; возвращает сообщение игроку. */
    public Component start(ServerPlayer player, ItemStack staff) {
        if (phase != Phase.IDLE) return Component.translatable("message.arcanum.ritual.busy");
        AltarStructure st = AltarStructure.scan(level, worldPosition);
        if (st.centerItem().isEmpty()) return Component.translatable("message.arcanum.ritual.no_center");
        PlayerKnowledge k = PlayerKnowledge.of(player);
        RecipeHolder<AltarRecipe> found = null;
        for (RecipeHolder<AltarRecipe> h : level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get())) {
            if (h.value().research().isPresent() && !k.isDone(h.value().research().get())) continue;
            if (h.value().matches(st.input(), level)) {
                found = h;
                break;
            }
        }
        if (found == null) return Component.translatable("message.arcanum.ritual.no_recipe");
        if (found.value().effect().isPresent()) {
            Component refuse = RitualEffects.refuse(found.value().effect().get(), level, st.center());
            if (refuse != null) return refuse;
        }
        StaffData d = StaffItem.data(staff);
        float cost = d.craftCost(AltarMath.ACTIVATION_ETHER);
        if (d.ether() < cost) return Component.translatable("message.arcanum.ritual.no_ether", String.format("%.0f", cost));
        StaffItem.setData(staff, d.withEther(d.ether() - cost));
        begin(found, player.getUUID(), st);
        level.playSound(null, worldPosition, arcanum.core.Reg.sfx("ritual.start"), SoundSource.BLOCKS, 1f, 1.2f);
        return Component.translatable("message.arcanum.ritual.started", preview.getHoverName(), String.format("%.1f", stability));
    }

    /** Начать ритуал без посоха (игровые тесты и будущая автоматизация). */
    public void begin(RecipeHolder<AltarRecipe> holder, @Nullable UUID who, AltarStructure st) {
        AltarRecipe r = holder.value();
        recipeId = holder.id();
        need.clear();
        r.essences().map().forEach(need::put);
        drawnUnits = 0;
        elapsed = 0;
        waited = 0;
        duration = AltarMath.durationTicks(r.essences().total());
        phase = Phase.RUNNING;
        starter = who;
        preview = r.assemble(st.input(), level.registryAccess());
        if (r.effect().isPresent()) {
            // Ритуал-действие: в превью — основа под именем действия («Очищение»).
            preview = st.centerItem().copyWithCount(1);
            preview.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.translatable(RitualEffects.translationKey(r.effect().get())));
        }
        stability = (float) st.stability(r.difficulty(), ChunkAura.get(level, worldPosition).corruption());
        sync();
    }

    // ---------- Ход ритуала ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, RitualMatrixBlockEntity be) {
        if (be.phase == Phase.IDLE) return;
        AltarRecipe recipe = be.recipe();
        if (recipe == null) {
            be.cancel(Component.translatable("message.arcanum.ritual.cancel_recipe"), 0.5f);
            return;
        }
        long t = level.getGameTime();
        if (t % 20 == 0) {
            be.check(recipe);
            if (be.phase == Phase.IDLE) return;
        }
        if (be.phase != Phase.WAITING_COMPONENTS && !be.need.isEmpty() && t % 10 == 0) be.draw();
        switch (be.phase) {
            case RUNNING -> {
                be.elapsed++;
                if (t % 5 == 0) be.particles(AltarStructure.scan(level, pos));
                if (be.elapsed >= be.duration) {
                    if (be.need.isEmpty()) be.complete(recipe);
                    else be.setPhase(Phase.WAITING_ESSENCES);
                }
            }
            case WAITING_ESSENCES -> {
                if (be.need.isEmpty()) be.complete(recipe);
                else if (++be.waited > AltarMath.WAIT_TIMEOUT_TICKS) {
                    be.cancel(Component.translatable("message.arcanum.ritual.cancel_essences"), 0.5f);
                }
            }
            case WAITING_COMPONENTS -> {
                if (++be.waited > AltarMath.WAIT_TIMEOUT_TICKS) {
                    be.cancel(Component.translatable("message.arcanum.ritual.cancel_components"), 0.5f);
                }
            }
            default -> {}
        }
    }

    @Nullable
    private AltarRecipe recipe() {
        if (recipeId == null || level == null) return null;
        return level.getRecipeManager().byKey(recipeId).map(h -> h.value() instanceof AltarRecipe a ? a : null).orElse(null);
    }

    /** Раз в секунду: структура на месте? стабильность; бросок сбоя. */
    private void check(AltarRecipe recipe) {
        AltarStructure st = AltarStructure.scan(level, worldPosition);
        if (!recipe.centerMatches(st.centerItem())) {
            cancel(Component.translatable("message.arcanum.ritual.cancel_center"), 0.5f);
            return;
        }
        boolean ok = AltarRecipe.componentsMatch(recipe.components(), st.input().outer());
        if (!ok && phase != Phase.WAITING_COMPONENTS) {
            setPhase(Phase.WAITING_COMPONENTS);
        } else if (ok && phase == Phase.WAITING_COMPONENTS) {
            setPhase(elapsed >= duration ? Phase.WAITING_ESSENCES : Phase.RUNNING);
        }
        stability = (float) st.stability(recipe.difficulty(), ChunkAura.get(level, worldPosition).corruption());
        if (phase == Phase.RUNNING && level.random.nextDouble() < AltarMath.failChance(stability)) {
            fail(Failure.pick(level.random.nextDouble(), stability), st);
        }
        sync();
    }

    /** Вытянуть эссенции из хранилищ (банки, позже трубки) в радиусе {@link AltarMath#DRAW_RADIUS}. */
    private void draw() {
        boolean changed = false;
        for (BlockPos src : sources()) {
            EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, src, null);
            if (h == null) continue;
            for (var e : new ArrayList<>(need.entrySet())) {
                int got = h.extract(e.getKey(), Math.min(AltarMath.DRAW_PER_STEP, e.getValue()), false);
                if (got <= 0) continue;
                changed = true;
                drawnUnits += got;
                if (got >= e.getValue()) need.remove(e.getKey());
                else need.put(e.getKey(), e.getValue() - got);
                beam(src);
            }
            if (need.isEmpty()) break;
        }
        if (changed) sync();
    }

    /** Позиции блок-сущностей с хранилищем эссенций в радиусе вытягивания. */
    public List<BlockPos> sources() {
        List<BlockPos> out = new ArrayList<>();
        int r = AltarMath.DRAW_RADIUS;
        ChunkPos min = new ChunkPos(worldPosition.offset(-r, 0, -r));
        ChunkPos max = new ChunkPos(worldPosition.offset(r, 0, r));
        for (int cx = min.x; cx <= max.x; cx++) {
            for (int cz = min.z; cz <= max.z; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (BlockPos p : level.getChunk(cx, cz).getBlockEntitiesPos()) {
                    if (p.distSqr(worldPosition) > r * r || p.equals(worldPosition)) continue;
                    if (level.getCapability(EssenceHandler.BLOCK, p, null) != null) out.add(p);
                }
            }
        }
        out.sort((a, b) -> Double.compare(a.distSqr(worldPosition), b.distSqr(worldPosition)));
        return out;
    }

    private void complete(AltarRecipe recipe) {
        AltarStructure st = AltarStructure.scan(level, worldPosition);
        float absorbed = recipe.discharge() ? AbsorberTotemItem.absorbed(st.centerItem()) : 0f;
        for (PedestalBlockEntity p : st.outer()) if (!p.item().isEmpty()) p.setItem(ItemStack.EMPTY);
        ItemStack result = recipe.assemble(st.input(), level.registryAccess());
        if (st.centerPedestal() != null) st.centerPedestal().setItem(result.copy());
        if (recipe.discharge()) discharge(absorbed);
        if (level instanceof ServerLevel server) {
            BlockPos c = st.center();
            server.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), c.getX() + 0.5, c.getY() + 1.2, c.getZ() + 0.5, 30, 0.3, 0.4, 0.3, 0.05);
            // Ритуал-действие (Очищение): меняет мир вокруг алтаря вместо предмета.
            Component effectMessage = recipe.effect().map(e -> RitualEffects.apply(e, server, c)).orElse(null);
            if (effectMessage != null) tell(effectMessage);
            if (starter != null && server.getPlayerByUUID(starter) instanceof ServerPlayer player) {
                if (!result.isEmpty()) {
                    PlayerKnowledge.of(player).crafted.add(BuiltInRegistries.ITEM.getKey(result.getItem()));
                    Net.syncKnowledge(player);
                    arcanum.warp.Warp.crafted(player, result);
                    player.displayClientMessage(Component.translatable("message.arcanum.ritual.done", result.getHoverName()), true);
                }
            }
        }
        level.playSound(null, worldPosition, arcanum.core.Reg.sfx("ritual.success"), SoundSource.BLOCKS, 1f, 1f);
        if (level instanceof net.minecraft.server.level.ServerLevel sl)
            arcanum.core.Fx.send(sl, arcanum.core.Fx.Kind.RITUAL, net.minecraft.world.phys.Vec3.atCenterOf(worldPosition), 0xC49CFF, 1f);
        reset();
    }

    /**
     * Разрядка тотема (раздел 15): половина запаса — эссенцией Скверны в банки радиуса вытягивания, ближние первыми.
     * Что не поместилось, возвращается Скверной в чанк алтаря. Возвращает, сколько эссенции ушло в банки.
     */
    public int discharge(float absorbed) {
        int total = WardMath.dischargeYield(absorbed), left = total;
        ResourceLocation corruptio = arcanum.ArcanumMod.rl("corruptio");
        for (BlockPos src : sources()) {
            if (left <= 0) break;
            EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, src, null);
            if (h == null) continue;
            int put = h.insert(corruptio, left, false);
            if (put <= 0) continue;
            left -= put;
            beam(src);
        }
        if (left > 0) {
            ChunkAura a = ChunkAura.get(level, worldPosition);
            ChunkAura.set(level, worldPosition, a.withCorruption(a.corruption() + (float) WardMath.dischargeLeftover(left)));
        }
        tell(Component.translatable(left > 0 ? "message.arcanum.ritual.discharged_spill" : "message.arcanum.ritual.discharged",
                total - left, left));
        return total - left;
    }

    /** Отмена: вытянутые эссенции разливаются Скверной ({@code spill} — доля от вытянутых единиц). */
    private void cancel(Component reason, float spill) {
        if (drawnUnits > 0) ChunkAura.addCorruption(level, worldPosition, drawnUnits * spill);
        tell(Component.translatable("message.arcanum.ritual.cancelled", reason));
        level.playSound(null, worldPosition, arcanum.core.Reg.sfx("ritual.fail"), SoundSource.BLOCKS, 1f, 0.8f);
        reset();
    }

    private void reset() {
        recipeId = null;
        need.clear();
        drawnUnits = elapsed = duration = waited = 0;
        phase = Phase.IDLE;
        starter = null;
        preview = ItemStack.EMPTY;
        sync();
    }

    // ---------- Сбои (11.4) ----------

    /** Применить событие сбоя; публичный — для игровых тестов. */
    public void fail(Failure failure, AltarStructure st) {
        double roll = level.random.nextDouble();
        Vec3 at = Vec3.atCenterOf(worldPosition);
        tell(Component.translatable("message.arcanum.ritual.failure", Component.translatable("ritual.arcanum.failure." + failure.name().toLowerCase())));
        switch (failure) {
            case SCATTER -> {
                PedestalBlockEntity p = randomLoaded(st);
                if (p != null) {
                    BlockPos pp = p.getBlockPos();
                    ItemEntity drop = new ItemEntity(level, pp.getX() + 0.5, pp.getY() + 1.2, pp.getZ() + 0.5, p.item());
                    drop.setDeltaMovement((level.random.nextDouble() - 0.5) * 0.3, 0.25, (level.random.nextDouble() - 0.5) * 0.3);
                    level.addFreshEntity(drop);
                    p.setItem(ItemStack.EMPTY);
                }
            }
            case BURST -> ChunkAura.addCorruption(level, worldPosition, (float) AltarMath.burst(roll));
            case STRIKE -> {
                var bolt = EntityType.LIGHTNING_BOLT.create(level);
                if (bolt != null) {
                    bolt.moveTo(at.x, at.y, at.z);
                    bolt.setVisualOnly(true);
                    level.addFreshEntity(bolt);
                }
                for (Player p : level.getEntitiesOfClass(Player.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(8))) {
                    p.hurt(level.damageSources().magic(), AltarMath.strike(roll));
                }
            }
            case VISION -> {
                // +2 временного Помутнения ближайшему игроку (11.4); короткая тошнота — чтобы видение было заметно.
                Player p = level.getNearestPlayer(at.x, at.y, at.z, 16, false);
                if (p instanceof ServerPlayer sp) {
                    sp.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80));
                    arcanum.warp.Warp.addEvent(sp, arcanum.warp.logic.WarpMath.RITUAL_VISION);
                }
            }
            case SUMMON -> {
                // 11.4: в круг приходит порченый моб — зверь или ползучая слизь (13.4).
                if (level instanceof ServerLevel server) arcanum.mob.CorruptedMobs.summon(server, Vec3.atBottomCenterOf(st.center()), level.random);
            }
            case DEVOUR -> {
                PedestalBlockEntity p = randomLoaded(st);
                if (p != null) {
                    BlockPos pp = p.getBlockPos();
                    p.setItem(ItemStack.EMPTY);
                    if (level instanceof ServerLevel server) {
                        server.sendParticles(ParticleTypes.LARGE_SMOKE, pp.getX() + 0.5, pp.getY() + 1.2, pp.getZ() + 0.5, 12, 0.2, 0.2, 0.2, 0.02);
                    }
                }
            }
            case CATASTROPHE -> {
                level.explode(null, at.x, at.y, at.z, 3f, Level.ExplosionInteraction.NONE);
                cancel(Component.translatable("ritual.arcanum.failure.catastrophe"), 1f);
            }
        }
    }

    @Nullable
    private PedestalBlockEntity randomLoaded(AltarStructure st) {
        List<PedestalBlockEntity> loaded = new ArrayList<>();
        for (PedestalBlockEntity p : st.outer()) if (!p.item().isEmpty()) loaded.add(p);
        return loaded.isEmpty() ? null : loaded.get(level.random.nextInt(loaded.size()));
    }

    // ---------- Частицы и сообщения ----------

    private void particles(AltarStructure st) {
        if (!(level instanceof ServerLevel server)) return;
        BlockPos c = st.center();
        for (PedestalBlockEntity p : st.outer()) {
            if (p.item().isEmpty()) continue;
            BlockPos pp = p.getBlockPos();
            double dx = c.getX() - pp.getX(), dz = c.getZ() - pp.getZ();
            server.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), pp.getX() + 0.5, pp.getY() + 1.3, pp.getZ() + 0.5, 0, dx, 0.6, dz, 1);
        }
        server.sendParticles(ParticleTypes.PORTAL, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5,
                3, 0.2, 0.2, 0.2, 0.3);
    }

    /** Луч частиц от источника эссенций к матрице. */
    private void beam(BlockPos from) {
        if (!(level instanceof ServerLevel server)) return;
        Vec3 a = Vec3.atCenterOf(from), b = Vec3.atCenterOf(worldPosition);
        for (int i = 0; i <= 8; i++) {
            Vec3 p = a.lerp(b, i / 8.0);
            server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
        }
    }

    private void tell(Component message) {
        for (Player p : level.getEntitiesOfClass(Player.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(16))) {
            p.displayClientMessage(message, true);
        }
    }

    private void setPhase(Phase next) {
        phase = next;
        waited = 0;
        sync();
    }

    // ---------- Трубки (12.3): во время ритуала Матрица тянет недостающие эссенции с силой 64 ----------

    private boolean drawing() {
        return phase == Phase.RUNNING || phase == Phase.WAITING_ESSENCES;
    }

    @Override
    public Map<String, Integer> suction(net.minecraft.core.Direction side) {
        if (!drawing() || need.isEmpty()) return Map.of();
        List<String> keys = new ArrayList<>();
        for (ResourceLocation id : need.keySet()) keys.add(id.toString());
        return arcanum.logistics.logic.SuctionMath.altar(keys);
    }

    @Override
    public int insert(ResourceLocation essence, int amount, boolean simulate) {
        Integer want = drawing() ? need.get(essence) : null;
        if (want == null || amount <= 0) return 0;
        int ok = Math.min(amount, want);
        if (!simulate) {
            drawnUnits += ok;
            if (ok >= want) need.remove(essence);
            else need.put(essence, want - ok);
            sync();
        }
        return ok;
    }

    @Override
    public int extract(ResourceLocation essence, int amount, boolean simulate) {
        return 0;
    }

    @Override
    public EssenceList contents() {
        return EssenceList.EMPTY;
    }

    // ---------- Сохранение и синхронизация ----------

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            arcanum.logistics.Suction.wakeAround(level, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("phase", phase.name());
        tag.putFloat("stability", stability);
        if (phase == Phase.IDLE) return;
        if (recipeId != null) tag.putString("recipe", recipeId.toString());
        CompoundTag n = new CompoundTag();
        need.forEach((k, v) -> n.putInt(k.toString(), v));
        tag.put("need", n);
        tag.putInt("drawn", drawnUnits);
        tag.putInt("elapsed", elapsed);
        tag.putInt("duration", duration);
        tag.putInt("waited", waited);
        if (starter != null) tag.putUUID("starter", starter);
        if (!preview.isEmpty()) tag.put("preview", preview.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try {
            phase = Phase.valueOf(tag.getString("phase"));
        } catch (IllegalArgumentException e) {
            phase = Phase.IDLE;
        }
        stability = tag.getFloat("stability");
        recipeId = tag.contains("recipe") ? ResourceLocation.tryParse(tag.getString("recipe")) : null;
        need.clear();
        CompoundTag n = tag.getCompound("need");
        for (String key : n.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null && n.getInt(key) > 0) need.put(id, n.getInt(key));
        }
        drawnUnits = tag.getInt("drawn");
        elapsed = tag.getInt("elapsed");
        duration = tag.getInt("duration");
        waited = tag.getInt("waited");
        starter = tag.hasUUID("starter") ? tag.getUUID("starter") : null;
        preview = tag.contains("preview") ? ItemStack.parse(registries, tag.getCompound("preview")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
