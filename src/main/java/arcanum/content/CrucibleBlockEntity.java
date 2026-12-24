package arcanum.content;

import arcanum.brew.Brew;
import arcanum.brew.ElixirItem;
import arcanum.brew.logic.BrewMath;
import arcanum.aura.ChunkAura;
import arcanum.core.Config;
import arcanum.core.Reg;
import arcanum.core.ServerEvents;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.essence.logic.Mixing;
import arcanum.research.PlayerKnowledge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Состояние и логика Тигля: нагрев, растворение, рецепты, переполнение (раздел 9 плана). */
public class CrucibleBlockEntity extends BlockEntity {
    public static final int MAX_WATER = 1000;
    public static final int WATER_PER_ITEM = 5;
    public static final float BOIL_TEMP = 70f;
    private static final float HEAT_PER_TICK = 0.5f;
    private static final float COOL_PER_TICK = 0.25f;

    private int water;
    private float temperature;
    private final Map<ResourceLocation, Integer> solution = new TreeMap<>();
    @Nullable
    private UUID owner;
    private int burnTimer;
    /** Готовый настой (п. 4.126) и сколько порций осталось: пока он в Тигле, предметы не растворяются. */
    @Nullable
    private Brew brew;
    private int portions;
    private float lastSyncedTemp;

    public CrucibleBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.CRUCIBLE_BE.get(), pos, state);
    }

    // ---------- Доступ ----------

    public int water() {
        return water;
    }

    public float temperature() {
        return temperature;
    }

    public Map<ResourceLocation, Integer> solution() {
        return solution;
    }

    public int total() {
        int s = 0;
        for (int v : solution.values()) s += v;
        return s;
    }

    @Nullable
    public Brew brew() {
        return brew;
    }

    public int portions() {
        return portions;
    }

    /** Раствор стал настоем: вода и остатки эссенций ушли в него. */
    public void setBrew(Brew brew, int portions) {
        this.brew = brew;
        this.portions = portions;
        solution.clear();
        water = Math.max(1, MAX_WATER * portions / BrewMath.PORTIONS);
        sync();
    }

    /** Зачерпнуть порцию; с последней Тигель пустеет. */
    @Nullable
    public Brew draw() {
        Brew b = brew;
        if (b == null) return null;
        if (--portions <= 0) {
            brew = null;
            portions = 0;
            water = 0;
        } else water = Math.max(1, MAX_WATER * portions / BrewMath.PORTIONS);
        sync();
        return b;
    }

    public static int levelFor(int water) {
        if (water <= 0) return 0;
        if (water <= MAX_WATER / 3) return 1;
        if (water <= MAX_WATER * 2 / 3) return 2;
        return 3;
    }

    public void init(int water, @Nullable UUID owner) {
        this.water = water;
        this.owner = owner;
        sync();
    }

    public void addWater(int amount) {
        water = Math.min(MAX_WATER, water + amount);
        sync();
    }

    /** Добавляет эссенции в раствор; излишек сверх лимита выплёскивается Скверной (раздел 9.5). */
    public void addEssences(EssenceList list) {
        list.map().forEach((k, v) -> solution.merge(k, v, Integer::sum));
        int spilled = Mixing.spillOverflow(solution, Config.CRUCIBLE_CAPACITY.get());
        if (spilled > 0 && level instanceof ServerLevel server) {
            ChunkAura.addCorruption(server, worldPosition, spilled);
            server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1.1,
                    worldPosition.getZ() + 0.5, 12, 0.3, 0.1, 0.3, 0.02);
            server.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.crucible.flux"), SoundSource.BLOCKS, 0.6f, 0.6f);
        }
        sync();
    }

    /** Слив раствора: эссенции → Скверна ×0.5. Осознанный штраф за неаккуратность. */
    public void dump(@Nullable Player player) {
        int total = total();
        if (!(level instanceof ServerLevel server)) return;
        if (brew != null) { // настой выливают без вреда: вся магия уже связана
            server.sendParticles(arcanum.core.Fx.puff(brew.color, 1.4f), worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5, 12, 0.3, 0.1, 0.3, 0.02);
            server.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1f, 1.1f);
            brew = null;
            portions = water = 0;
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.brew_dumped"), true);
            sync();
            return;
        }
        if (total == 0) return;
        solution.clear();
        float added = ChunkAura.addCorruption(server, worldPosition, total * 0.5f);
        server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1.0,
                worldPosition.getZ() + 0.5, 20, 0.4, 0.2, 0.4, 0.05);
        server.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1f, 0.7f);
        if (player != null) {
            player.displayClientMessage(Component.translatable("message.arcanum.crucible_dumped", String.format("%.1f", added)), true);
        }
        sync();
    }

    /** Разрушение тигля с раствором — тот же слив. */
    public void spillOnBreak() {
        int total = total();
        if (total > 0 && level instanceof ServerLevel server) {
            ChunkAura.addCorruption(server, worldPosition, total * 0.5f);
            solution.clear();
        }
    }

    // ---------- Тик ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, CrucibleBlockEntity be) {
        float heat = heatBelow(level, pos);
        float before = be.temperature;
        if (heat > 0) be.temperature = Math.min(100f, be.temperature + HEAT_PER_TICK * heat);
        else be.temperature = Math.max(0f, be.temperature - COOL_PER_TICK);

        boolean boiling = be.water > 0 && be.temperature >= BOIL_TEMP;
        long time = level.getGameTime();

        if (boiling && time % 4 == 0 && be.brew == null) be.processItems((ServerLevel) level);

        // Тигель без воды на огне: раствор пригорает по 5 единиц каждые 5 секунд.
        if (be.water <= 0 && heat > 0 && !be.solution.isEmpty()) {
            if (++be.burnTimer >= 100) {
                be.burnTimer = 0;
                int burned = be.removeAny(5);
                ChunkAura.addCorruption(level, pos, burned);
                ((ServerLevel) level).sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 6, 0.2, 0.1, 0.2, 0.01);
                level.playSound(null, pos, arcanum.core.Reg.sfx("block.crucible.flux"), SoundSource.BLOCKS, 0.5f, 0.8f);
                be.sync();
            }
        } else {
            be.burnTimer = 0;
        }

        if (before != be.temperature) be.setChanged();
        int lvl = levelFor(be.water);
        if (state.getValue(CrucibleBlock.LEVEL) != lvl || state.getValue(CrucibleBlock.BOILING) != boiling) {
            level.setBlock(pos, state.setValue(CrucibleBlock.LEVEL, lvl).setValue(CrucibleBlock.BOILING, boiling), 3);
        }
        if (Math.abs(be.temperature - be.lastSyncedTemp) >= 5f) be.sync();
    }

    /** Скорость нагрева от блока под тиглем (раздел 9.2). 0 — источника нет. */
    public static float heatBelow(Level level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState state = level.getBlockState(below);
        if (level.getFluidState(below).is(FluidTags.LAVA)) return 1.5f;
        if (state.is(BlockTags.FIRE)) return 1f;
        if (state.getBlock() instanceof CampfireBlock && state.getValue(CampfireBlock.LIT)) return 1f;
        if (state.is(Blocks.MAGMA_BLOCK)) return 0.75f;
        return 0f;
    }

    private void processItems(ServerLevel level) {
        AABB inside = new AABB(worldPosition.getX() + 0.125, worldPosition.getY() + 0.25, worldPosition.getZ() + 0.125,
                worldPosition.getX() + 0.875, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.875);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, inside, Entity::isAlive)) {
            ItemStack stack = entity.getItem();
            if (stack.isEmpty()) continue;
            ServerPlayer researcher = researcher(level, entity);
            Boolean crafted = tryRecipe(level, stack, researcher);
            if (crafted == null) {
                // Не катализатор — растворяем одну штуку.
                EssenceList comp = Compositions.get(level, stack);
                if (comp.isEmpty() || water < WATER_PER_ITEM) continue;
                water -= WATER_PER_ITEM;
                addEssences(comp);
                level.playSound(null, worldPosition, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.3f, 1.18f);
            } else if (!crafted) {
                // Катализатор известного рецепта, но эссенций пока не хватает: ждёт в тигле, не растворяясь.
                continue;
            }
            stack.shrink(1);
            if (stack.isEmpty()) entity.discard();
            else entity.setItem(stack.copy());
            return; // одна штука за шаг (раз в 4 тика)
        }
    }

    /**
     * @return true — рецепт сработал; false — предмет является катализатором доступного игроку рецепта,
     * но эссенций не хватает; null — рецептов для предмета нет (его можно растворять).
     */
    @Nullable
    private Boolean tryRecipe(ServerLevel level, ItemStack stack, @Nullable ServerPlayer researcher) {
        List<RecipeHolder<CrucibleRecipe>> all = level.getRecipeManager().getAllRecipesFor(Reg.CRUCIBLE_TYPE.get());
        CrucibleRecipe best = null;
        boolean catalyst = false;
        Comparator<CrucibleRecipe> order = Comparator.comparingInt(CrucibleRecipe::priority)
                .thenComparingInt(r -> r.essences().total());
        for (RecipeHolder<CrucibleRecipe> holder : all) {
            CrucibleRecipe recipe = holder.value();
            if (!recipe.catalyst().test(stack)) continue;
            if (recipe.research().isPresent()
                    && (researcher == null || !PlayerKnowledge.of(researcher).isDone(recipe.research().get()))) continue;
            catalyst = true;
            if (recipe.fits(solution) && (best == null || order.compare(recipe, best) > 0)) best = recipe;
        }
        if (best == null) return catalyst ? Boolean.FALSE : null;

        best.essences().map().forEach((k, v) -> {
            int left = solution.getOrDefault(k, 0) - v;
            if (left <= 0) solution.remove(k);
            else solution.put(k, left);
        });
        ItemStack result = best.result().copy();
        if (result.getItem() instanceof ElixirItem elixir) {
            setBrew(elixir.brew, result.getCount());
            net.minecraft.world.phys.Vec3 at = net.minecraft.world.phys.Vec3.atCenterOf(worldPosition).add(0, 0.45, 0);
            arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.CRAFT, at, brew.color, 1.3f);
            arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.BLOOM, at, brew.color, 1f);
            level.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.crucible.brew"), SoundSource.BLOCKS, 1f, 1f);
            if (researcher != null) ServerEvents.markCrafted(researcher, BuiltInRegistries.ITEM.getKey(result.getItem()));
            return Boolean.TRUE;
        }
        ItemEntity out = new ItemEntity(level, worldPosition.getX() + 0.5, worldPosition.getY() + 1.2, worldPosition.getZ() + 0.5, result);
        out.setDeltaMovement(0, 0.2, 0);
        out.setDefaultPickUpDelay();
        level.addFreshEntity(out);
        level.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 1.2, worldPosition.getZ() + 0.5, 20, 0.2, 0.2, 0.2, 0.4);
        level.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.crucible.craft"), SoundSource.BLOCKS, 0.8f, 1.3f);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) { // п. 4.76: вспышка рунного круга
            arcanum.core.Fx.send(sl, arcanum.core.Fx.Kind.CRAFT, net.minecraft.world.phys.Vec3.atCenterOf(worldPosition).add(0, 0.45, 0), 0xB070F0, 1f);
        }
        if (researcher != null) {
            ServerEvents.markCrafted(researcher, BuiltInRegistries.ITEM.getKey(result.getItem()));
            arcanum.warp.Warp.crafted(researcher, result);
        }
        sync();
        return Boolean.TRUE;
    }

    /** Чьи знания проверять: бросивший предмет, а для воронок и раздатчиков — владелец тигля. */
    @Nullable
    private ServerPlayer researcher(ServerLevel level, ItemEntity entity) {
        if (entity.getOwner() instanceof ServerPlayer player) return player;
        return owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
    }

    /** Сифон (12.2): забрать из раствора до max единиц — по одной, каждый раз из самой большой доли. */
    public EssenceList drawSolution(int max) {
        Map<ResourceLocation, Integer> taken = new java.util.TreeMap<>();
        for (int i = 0; i < max && !solution.isEmpty(); i++) {
            ResourceLocation top = null;
            int most = 0;
            for (var e : solution.entrySet()) {
                if (e.getValue() > most) {
                    most = e.getValue();
                    top = e.getKey();
                }
            }
            if (most <= 1) solution.remove(top);
            else solution.put(top, most - 1);
            taken.merge(top, 1, Integer::sum);
        }
        if (!taken.isEmpty()) sync();
        return new EssenceList(taken);
    }

    private int removeAny(int amount) {
        int removed = 0;
        while (removed < amount && !solution.isEmpty()) {
            ResourceLocation top = null;
            int max = 0;
            for (var e : solution.entrySet()) {
                if (e.getValue() > max) {
                    max = e.getValue();
                    top = e.getKey();
                }
            }
            if (max <= 1) solution.remove(top);
            else solution.put(top, max - 1);
            removed++;
        }
        return removed;
    }

    // ---------- Сохранение и синхронизация ----------

    private void sync() {
        setChanged();
        lastSyncedTemp = temperature;
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("water", water);
        tag.putFloat("temperature", temperature);
        CompoundTag sol = new CompoundTag();
        solution.forEach((k, v) -> sol.putInt(k.toString(), v));
        tag.put("solution", sol);
        if (owner != null) tag.putUUID("owner", owner);
        if (brew != null) {
            tag.putString("brew", brew.id);
            tag.putInt("portions", portions);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        water = tag.getInt("water");
        temperature = tag.getFloat("temperature");
        solution.clear();
        CompoundTag sol = tag.getCompound("solution");
        for (String key : sol.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null && sol.getInt(key) > 0) solution.put(id, sol.getInt(key));
        }
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        portions = tag.getInt("portions");
        brew = portions > 0 ? Brew.byId(tag.getString("brew")) : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        super.onDataPacket(net, pkt, registries);
        // Цвет раствора зависит от данных блок-сущности — перерисовываем блок.
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 8);
    }
}
