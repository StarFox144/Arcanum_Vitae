package arcanum.golem;

import arcanum.aura.Corruption;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Config;
import arcanum.core.Reg;
import arcanum.essence.Compositions;
import arcanum.golem.logic.GolemMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ядра второй волны (16.3): Дровосек, Пастух, Чистильщик, Алхимик — и общий поход на склад за расходниками.
 * Задача ядра, найдя работу без нужного расходника, ставит {@code golem.supplyWanted}; {@link Restock} берёт его
 * из контейнера у дома.
 */
public final class GolemWork {
    private GolemWork() {}

    /** Корм для разведения — ванильные теги корма скота (лошади и приручаемые — не стадо). */
    private static final List<TagKey<Item>> FEEDS = List.of(ItemTags.COW_FOOD, ItemTags.SHEEP_FOOD, ItemTags.GOAT_FOOD,
            ItemTags.PIG_FOOD, ItemTags.CHICKEN_FOOD, ItemTags.RABBIT_FOOD, ItemTags.LLAMA_FOOD, ItemTags.CAMEL_FOOD,
            ItemTags.ARMADILLO_FOOD);

    static boolean isFeed(ItemStack stack) {
        for (TagKey<Item> t : FEEDS) if (stack.is(t)) return true;
        return false;
    }

    /** Добыча — в инвентарь голема; не влезло — рядом на землю, и голему пора на склад. */
    static void stow(ServerLevel level, GolemEntity golem, BlockPos at, List<ItemStack> drops) {
        for (ItemStack d : drops) {
            if (d.isEmpty()) continue;
            ItemStack rest = golem.getInventory().addItem(d);
            if (!rest.isEmpty()) {
                Block.popResource(level, at, rest);
                golem.overflow = true;
            }
        }
    }

    static int slotOf(SimpleContainer inv, java.util.function.Predicate<ItemStack> test) {
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && test.test(s)) return i;
        }
        return -1;
    }

    // ---------- Склад: расходники ----------

    /** Взять со склада у дома то, что попросила задача ядра (соль, корм, ведро воды, сырьё). */
    static final class Restock extends GolemGoals.Task {
        @Nullable
        private BlockPos from;

        Restock(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.supplyWanted != null && golem.tickCount >= golem.storeCooldownUntil;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            from = null;
            BlockPos home = golem.home();
            int r = GolemMath.STORE_RADIUS;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(home.offset(-r, -r, -r), home.offset(r, r, r))) {
                if (!level.isPositionEntityTicking(p)) continue;
                IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, p, null);
                if (h == null || !has(h)) continue;
                double d = golem.distanceToSqr(Vec3.atCenterOf(p));
                if (d < bestDist) {
                    bestDist = d;
                    from = p.immutable();
                }
            }
            if (from == null) {
                golem.supplyWanted = null;
                golem.storeCooldownUntil = golem.tickCount + 100;
                return null;
            }
            return Vec3.atCenterOf(from);
        }

        private boolean has(IItemHandler h) {
            var want = golem.supplyWanted;
            if (want == null) return false;
            for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty() && want.test(h.getStackInSlot(i))) return true;
            return false;
        }

        @Override
        double reach() {
            return 2.1;
        }

        @Override
        boolean valid(ServerLevel level) {
            return from != null && golem.supplyWanted != null && level.getCapability(Capabilities.ItemHandler.BLOCK, from, null) != null;
        }

        @Override
        void act(ServerLevel level) {
            IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, from, null);
            var want = golem.supplyWanted;
            if (h == null || want == null) return;
            int left = Math.max(1, golem.supplyAmount);
            SimpleContainer inv = golem.getInventory();
            for (int slot = 0; slot < h.getSlots() && left > 0; slot++) {
                ItemStack s = h.getStackInSlot(slot);
                if (s.isEmpty() || !want.test(s)) continue;
                ItemStack probe = h.extractItem(slot, Math.min(left, s.getCount()), true);
                SimpleContainer copy = new SimpleContainer(inv.getContainerSize());
                for (int i = 0; i < inv.getContainerSize(); i++) copy.setItem(i, inv.getItem(i).copy());
                int fits = probe.getCount() - copy.addItem(probe.copy()).getCount();
                if (fits <= 0) break;
                ItemStack taken = h.extractItem(slot, fits, false);
                inv.addItem(taken);
                left -= taken.getCount();
            }
            golem.supplyWanted = null;
            golem.idle = false; // взятое — для работы, а не обратно на склад
        }

        @Override
        void gaveUp() {
            golem.storeCooldownUntil = golem.tickCount + 100;
        }
    }

    // ---------- Дровосек ----------

    /**
     * Дерево — связка брёвен от бревна на земле, которая касается природной (не поставленной игроком) листвы.
     * Так Дровосек не разбирает дома из брёвен. Пусто — не дерево. Если на месте base бревна уже нет, связка
     * ищется от его соседей (base в список не входит).
     */
    public static List<BlockPos> tree(ServerLevel level, BlockPos base) {
        List<BlockPos> logs = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(base);
        seen.add(base);
        boolean natural = false;
        while (!queue.isEmpty() && logs.size() < GolemMath.MAX_TREE) {
            BlockPos p = queue.poll();
            // Начало может быть уже срубленным бревном (топор Эфирной стали): тогда ищем от его соседей.
            if (!level.getBlockState(p).is(BlockTags.LOGS)) {
                if (!p.equals(base)) continue;
            } else {
                logs.add(p);
            }
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos q = p.offset(dx, dy, dz);
                if (q.getY() < base.getY() || seen.contains(q)) continue;
                BlockState n = level.getBlockState(q);
                if (n.getBlock() instanceof LeavesBlock && !n.getValue(LeavesBlock.PERSISTENT)) natural = true;
                if (n.is(BlockTags.LOGS)) {
                    seen.add(q);
                    queue.add(q);
                }
            }
        }
        return natural ? logs : List.of();
    }

    /** Посадить саженец из инвентаря, который приживётся на этом месте. */
    static boolean replant(ServerLevel level, GolemEntity golem, BlockPos spot) {
        if (!level.getBlockState(spot).canBeReplaced()) return false;
        SimpleContainer inv = golem.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(ItemTags.SAPLINGS) || !(s.getItem() instanceof BlockItem bi)) continue;
            BlockState sapling = bi.getBlock().defaultBlockState();
            if (!sapling.canSurvive(level, spot)) continue;
            level.setBlockAndUpdate(spot, sapling);
            s.shrink(1);
            level.playSound(null, spot, SoundEvents.GRASS_PLACE, SoundSource.BLOCKS, 0.8f, 1f);
            return true;
        }
        return false;
    }

    static boolean hasSapling(GolemEntity golem) {
        return slotOf(golem.getInventory(), s -> s.is(ItemTags.SAPLINGS)) >= 0;
    }

    /** Дровосек: рубит дерево целиком и сажает на его место саженец (нет саженца — запоминает место). */
    static final class Chop extends GolemGoals.Task {
        @Nullable
        private BlockPos base;

        Chop(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.LUMBERJACK && !golem.overflow;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            base = null;
            if (!EventHooks.canEntityGrief(level, golem)) return null;
            var zone = golem.zone();
            List<BlockPos> bases = new ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(zone.minX(), zone.minY(), zone.minZ(), zone.maxX(), zone.maxY(), zone.maxZ())) {
                BlockState state = level.getBlockState(p);
                if (!state.is(BlockTags.LOGS) || !level.getBlockState(p.below()).is(BlockTags.DIRT)) continue;
                if (!golem.zoneAccepts(new ItemStack(state.getBlock().asItem())) || !level.isPositionEntityTicking(p)) continue;
                bases.add(p.immutable());
            }
            bases.sort(Comparator.comparingDouble(p -> golem.distanceToSqr(Vec3.atBottomCenterOf(p))));
            for (int i = 0; i < Math.min(3, bases.size()); i++) {
                if (!tree(level, bases.get(i)).isEmpty()) {
                    base = bases.get(i);
                    golem.idle = false;
                    return Vec3.atBottomCenterOf(base);
                }
            }
            golem.idle = true;
            return null;
        }

        @Override
        double reach() {
            return 2.3;
        }

        @Override
        boolean valid(ServerLevel level) {
            return base != null && level.getBlockState(base).is(BlockTags.LOGS);
        }

        @Override
        String motion() {
            return "chop";
        }

        @Override
        void act(ServerLevel level) {
            List<BlockPos> logs = tree(level, base);
            if (logs.isEmpty()) return;
            for (BlockPos p : logs) {
                BlockState state = level.getBlockState(p);
                stow(level, golem, base, Block.getDrops(state, level, p, level.getBlockEntity(p), golem, golem.tool()));
                level.destroyBlock(p, false, golem);
            }
            if (!replant(level, golem, base) && golem.plantSpots.size() < GolemMath.PLANT_SPOTS && !golem.plantSpots.contains(base)) {
                golem.plantSpots.add(base);
            }
        }
    }

    /** Дровосек: засадить места срубленных деревьев саженцами, подобранными позже. */
    static final class Plant extends GolemGoals.Task {
        @Nullable
        private BlockPos spot;

        Plant(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.LUMBERJACK && !golem.plantSpots.isEmpty() && hasSapling(golem);
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            spot = null;
            golem.plantSpots.removeIf(p -> !level.getBlockState(p).canBeReplaced());
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : golem.plantSpots) {
                if (!level.isPositionEntityTicking(p)) continue;
                double d = golem.distanceToSqr(Vec3.atBottomCenterOf(p));
                if (d < bestDist) {
                    bestDist = d;
                    spot = p;
                }
            }
            return spot == null ? null : Vec3.atBottomCenterOf(spot);
        }

        @Override
        double reach() {
            return 2.3;
        }

        @Override
        boolean valid(ServerLevel level) {
            return spot != null && level.getBlockState(spot).canBeReplaced();
        }

        @Override
        String motion() {
            return "plant";
        }

        @Override
        void act(ServerLevel level) {
            replant(level, golem, spot);
            golem.plantSpots.remove(spot);
        }
    }

    // ---------- Пастух ----------

    /** Стадо — животные фермы: не приручаемые и не лошади (у них свои правила разведения). */
    static boolean livestock(Animal a) {
        return a.isAlive() && !(a instanceof TamableAnimal) && !(a instanceof AbstractHorse);
    }

    static boolean ready(Animal a) {
        return !a.isBaby() && a.getAge() == 0 && a.canFallInLove();
    }

    /**
     * Пастух: держит каждый вид в зоне на размере стада (число печати зоны, без неё — 8). Меньше — кормит пару,
     * больше и включён забой (Shift+ПКМ посохом) — забивает взрослого без имени и поводка. Добыча падает на землю.
     */
    static final class Herd extends GolemGoals.Task {
        @Nullable
        private Animal animal;
        private boolean culling;

        Herd(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.SHEPHERD;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            animal = null;
            Map<EntityType<?>, List<Animal>> byType = new LinkedHashMap<>();
            for (Animal a : level.getEntitiesOfClass(Animal.class, golem.zoneBox(), GolemWork::livestock)) {
                if (level.isPositionEntityTicking(a.blockPosition())) byType.computeIfAbsent(a.getType(), t -> new ArrayList<>()).add(a);
            }
            int limit = golem.herdSize();
            List<Animal> hungry = new ArrayList<>();
            double bestDist = Double.MAX_VALUE;
            for (List<Animal> group : byType.values()) {
                List<Animal> ready = group.stream().filter(GolemWork::ready).toList();
                int inLove = (int) group.stream().filter(Animal::isInLove).count();
                var action = GolemMath.herd(group.size(), ready.size(), inLove, limit, golem.cull());
                List<Animal> candidates = List.of();
                if (action == GolemMath.Herd.CULL) {
                    candidates = group.stream().filter(a -> !a.isBaby() && !a.hasCustomName() && !a.isLeashed()).toList();
                } else if (action == GolemMath.Herd.BREED) {
                    if (feed(ready.get(0)) < 0) hungry.add(ready.get(0));
                    else candidates = ready;
                }
                for (Animal a : candidates) {
                    double d = golem.distanceToSqr(a);
                    if (d < bestDist) {
                        bestDist = d;
                        animal = a;
                        culling = action == GolemMath.Herd.CULL;
                    }
                }
            }
            if (animal == null) {
                if (!hungry.isEmpty()) {
                    golem.supplyWanted = s -> golem.zoneAccepts(s) && hungry.stream().anyMatch(a -> a.isFood(s));
                    golem.supplyAmount = GolemMath.SUPPLY_STACK;
                }
                golem.idle = hungry.isEmpty();
                return null;
            }
            golem.idle = false;
            return animal.position();
        }

        private int feed(Animal a) {
            return slotOf(golem.getInventory(), s -> a.isFood(s) && golem.zoneAccepts(s));
        }

        @Override
        double reach() {
            return 2.0;
        }

        @Override
        boolean valid(ServerLevel level) {
            if (animal == null || !animal.isAlive() || !golem.inZone(animal.blockPosition())) return false;
            if (!culling && !ready(animal)) return false;
            target = animal.position();
            return true;
        }

        @Override
        String motion() {
            return culling ? "strike" : "feed";
        }

        @Override
        void act(ServerLevel level) {
            if (animal == null || !animal.isAlive()) return;
            if (culling) {
                golem.doHurtTarget(animal);
                return;
            }
            int slot = feed(animal);
            if (slot < 0 || !ready(animal)) return;
            golem.getInventory().getItem(slot).shrink(1);
            animal.setInLove(null);
        }
    }

    // ---------- Чистильщик ----------

    /** Чистильщик (16.3, 15): порченый блок в зоне — щепоть Очищающей соли, как ПКМ солью. */
    static final class Cleanse extends GolemGoals.Task {
        @Nullable
        private BlockPos block;

        Cleanse(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.CLEANER;
        }

        private boolean hasSalt() {
            return slotOf(golem.getInventory(), s -> s.is(Reg.PURIFYING_SALT.get())) >= 0;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            block = null;
            var zone = golem.zone();
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(zone.minX(), zone.minY(), zone.minZ(), zone.maxX(), zone.maxY(), zone.maxZ())) {
                if (Corruption.cleansedOf(level.getBlockState(p)) == null || !level.isPositionEntityTicking(p)) continue;
                double d = golem.distanceToSqr(Vec3.atCenterOf(p));
                if (d < bestDist) {
                    bestDist = d;
                    block = p.immutable();
                }
            }
            golem.idle = block == null;
            if (block == null) return null;
            if (!hasSalt()) {
                golem.supplyWanted = s -> s.is(Reg.PURIFYING_SALT.get());
                golem.supplyAmount = GolemMath.SUPPLY_STACK * 2;
                block = null;
                return null;
            }
            return Vec3.atCenterOf(block);
        }

        @Override
        double reach() {
            return 3.0;
        }

        @Override
        boolean valid(ServerLevel level) {
            return block != null && Corruption.cleansedOf(level.getBlockState(block)) != null && hasSalt();
        }

        @Override
        String motion() {
            return "sweep";
        }

        @Override
        void act(ServerLevel level) {
            int slot = slotOf(golem.getInventory(), s -> s.is(Reg.PURIFYING_SALT.get()));
            if (slot < 0 || !Corruption.cleanse(level, block)) return;
            golem.getInventory().getItem(slot).shrink(1);
            level.sendParticles(ParticleTypes.WHITE_ASH, block.getX() + 0.5, block.getY() + 1.0, block.getZ() + 0.5, 20, 0.35, 0.2, 0.35, 0.02);
            level.playSound(null, block, SoundEvents.SAND_PLACE, SoundSource.BLOCKS, 0.8f, 1.13f);
        }
    }

    // ---------- Алхимик ----------

    /**
     * Алхимик (16.3): ближайший тигель в зоне. Воды меньше трети — несёт ведро воды со склада. Тигель кипит — бросает
     * сырьё (по фильтру зоны) столько, сколько влезет без перелива с учётом того, что уже лежит в тигле, и на что
     * хватит воды. Пустые вёдра и лишнее сырьё уносит обратно.
     */
    static final class Brew extends GolemGoals.Task {
        @Nullable
        private BlockPos crucible;
        private boolean pour;

        Brew(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.ALCHEMIST;
        }

        @Nullable
        private CrucibleBlockEntity crucible(ServerLevel level) {
            if (crucible != null && golem.inZone(crucible) && level.getBlockEntity(crucible) instanceof CrucibleBlockEntity be && be.brew() == null) return be;
            crucible = null;
            var zone = golem.zone();
            CrucibleBlockEntity best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(zone.minX(), zone.minY(), zone.minZ(), zone.maxX(), zone.maxY(), zone.maxZ())) {
                if (!(level.getBlockEntity(p) instanceof CrucibleBlockEntity be) || be.brew() != null || !level.isPositionEntityTicking(p)) continue;
                double d = golem.distanceToSqr(Vec3.atCenterOf(p));
                if (d < bestDist) {
                    bestDist = d;
                    best = be;
                    crucible = p.immutable();
                }
            }
            return best;
        }

        /** Состав предмета, который уже лежит в тигле и ещё растворится. */
        private static int pending(ServerLevel level, BlockPos pos) {
            int n = 0;
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).deflate(0.1), ItemEntity::isAlive)) {
                n += Compositions.get(level, e.getItem()).total() * e.getItem().getCount();
            }
            return n;
        }

        private boolean throwable(ServerLevel level, ItemStack s) {
            return !s.isEmpty() && !golem.isSupply(s) && golem.zoneAccepts(s) && !s.is(Items.BUCKET)
                    && !Compositions.get(level, s).isEmpty();
        }

        private int amount(ServerLevel level, CrucibleBlockEntity be, ItemStack s) {
            int solution = be.total() + pending(level, be.getBlockPos());
            return GolemMath.throwable(s.getCount(), Compositions.get(level, s).total(), solution,
                    Config.CRUCIBLE_CAPACITY.get(), be.water(), CrucibleBlockEntity.WATER_PER_ITEM);
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            CrucibleBlockEntity be = crucible(level);
            pour = false;
            if (be == null) {
                golem.idle = true;
                return null;
            }
            Vec3 at = Vec3.atCenterOf(crucible);
            SimpleContainer inv = golem.getInventory();
            if (GolemMath.lowWater(be.water(), CrucibleBlockEntity.MAX_WATER)) {
                if (slotOf(inv, s -> s.is(Items.WATER_BUCKET)) >= 0) {
                    pour = true;
                    golem.idle = false;
                    return at;
                }
                golem.supplyWanted = s -> s.is(Items.WATER_BUCKET);
                golem.supplyAmount = 1;
                golem.idle = golem.hasCargo(); // пустые вёдра — сначала на склад
                return null;
            }
            boolean boiling = be.water() > 0 && be.temperature() >= CrucibleBlockEntity.BOIL_TEMP;
            int cargo = slotOf(inv, s -> !golem.isSupply(s));
            int ready = slotOf(inv, s -> throwable(level, s) && amount(level, be, s) > 0);
            if (boiling && ready >= 0) {
                golem.idle = false;
                return at;
            }
            if (cargo >= 0) {
                // Груз есть, но бросить нечего: не сырьё — на склад; сырьё ждёт, пока тигель закипит или освободится.
                golem.idle = slotOf(inv, s -> !golem.isSupply(s) && !throwable(level, s)) >= 0;
                return null;
            }
            golem.idle = true;
            if (boiling && be.total() < Config.CRUCIBLE_CAPACITY.get()) {
                golem.supplyWanted = s -> throwable(level, s);
                golem.supplyAmount = GolemMath.SUPPLY_STACK;
            }
            return null;
        }

        @Override
        double reach() {
            return 2.1;
        }

        @Override
        boolean valid(ServerLevel level) {
            return crucible != null && level.getBlockEntity(crucible) instanceof CrucibleBlockEntity;
        }

        @Override
        String motion() {
            return pour ? "pour" : "toss";
        }

        @Override
        void act(ServerLevel level) {
            if (!(level.getBlockEntity(crucible) instanceof CrucibleBlockEntity be)) return;
            SimpleContainer inv = golem.getInventory();
            if (pour) {
                int slot = slotOf(inv, s -> s.is(Items.WATER_BUCKET));
                if (slot < 0) return;
                inv.setItem(slot, new ItemStack(Items.BUCKET));
                be.addWater(CrucibleBlockEntity.MAX_WATER);
                level.playSound(null, crucible, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1f, 1f);
                return;
            }
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!throwable(level, s)) continue;
                int n = amount(level, be, s);
                if (n <= 0) continue;
                ItemEntity item = new ItemEntity(level, crucible.getX() + 0.5, crucible.getY() + 0.9, crucible.getZ() + 0.5, s.split(n));
                item.setDeltaMovement(0, 0, 0);
                // Тигель проверяет знания бросившего: бросает «за хозяина», если он в сети; иначе — за владельца тигля.
                Player owner = golem.owner() == null ? null : level.getPlayerByUUID(golem.owner());
                if (owner != null) item.setThrower(owner);
                item.setPickUpDelay(600); // чтобы Подборщик не унёс его из тигля
                level.addFreshEntity(item);
                return;
            }
        }
    }

    // ---------- «Самостоятельность» (16.5) ----------

    /**
     * При здоровье ниже 30 % голем с «Самостоятельностью» идёт к ближайшей Ауральной стойке (в дальности печатей
     * от дома) и у неё лечится: 4 HP за 1 эфир ауры чанка стойки раз в секунду, пока не будет полным или пока
     * в ауре есть эфир. Важнее любой работы, кроме того, чтобы не утонуть.
     */
    static final class Repair extends net.minecraft.world.entity.ai.goal.Goal {
        private final GolemEntity golem;
        @Nullable
        private BlockPos stand;
        private int nextSearch;
        private int timer;
        private int timeout;

        Repair(GolemEntity golem) {
            this.golem = golem;
            setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!golem.has(GolemUpgrade.SELF_REPAIR) || !GolemMath.needsRepair(golem.getHealth(), golem.getMaxHealth())) return false;
            if (golem.tickCount < nextSearch || !(golem.level() instanceof ServerLevel level)) return false;
            nextSearch = golem.tickCount + GolemMath.SEARCH_INTERVAL;
            stand = findStand(level);
            return stand != null;
        }

        @Nullable
        private BlockPos findStand(ServerLevel level) {
            BlockPos home = golem.home();
            int range = arcanum.golem.logic.SealMath.RANGE * GolemMath.searchScale(golem.has(GolemUpgrade.VISION));
            int cr = (range >> 4) + 1;
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (int cx = (home.getX() >> 4) - cr; cx <= (home.getX() >> 4) + cr; cx++) {
                for (int cz = (home.getZ() >> 4) - cr; cz <= (home.getZ() >> 4) + cr; cz++) {
                    var chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    for (var be : chunk.getBlockEntities().values()) {
                        if (!(be instanceof arcanum.staff.AuralStandBlockEntity)) continue;
                        BlockPos p = be.getBlockPos();
                        if (Math.abs(p.getX() - home.getX()) > range || Math.abs(p.getZ() - home.getZ()) > range) continue;
                        if (!level.isPositionEntityTicking(p)) continue;
                        double d = golem.distanceToSqr(Vec3.atCenterOf(p));
                        if (d < bestDist) {
                            bestDist = d;
                            best = p;
                        }
                    }
                }
            }
            return best;
        }

        @Override
        public boolean canContinueToUse() {
            return stand != null && timeout > 0 && golem.getHealth() < golem.getMaxHealth()
                    && golem.level().getBlockEntity(stand) instanceof arcanum.staff.AuralStandBlockEntity;
        }

        @Override
        public void start() {
            timeout = 1200;
            timer = 0;
            golem.getNavigation().moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 1.0);
        }

        @Override
        public void stop() {
            golem.getNavigation().stop();
            stand = null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (stand == null) return;
            timeout--;
            Vec3 at = Vec3.atCenterOf(stand);
            golem.getLookControl().setLookAt(at.x, at.y, at.z);
            if (golem.position().distanceToSqr(at) > 2.5 * 2.5) {
                if (golem.getNavigation().isDone() && timeout % 10 == 0) {
                    golem.getNavigation().moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 1.0);
                }
                return;
            }
            golem.getNavigation().stop();
            if (++timer % GolemMath.REPAIR_INTERVAL != 0) return;
            if (arcanum.aura.ChunkAura.drain(golem.level(), stand, 1f) < 1f) {
                timeout = 0; // аура пуста — ждать бессмысленно
                return;
            }
            golem.heal(GolemMath.REPAIR_HEAL);
            if (golem.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, golem.getX(), golem.getY() + 1.0, golem.getZ(), 4, 0.3, 0.4, 0.3, 0);
            }
        }
    }
}
