package arcanum.golem;

import arcanum.golem.logic.GolemMath;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import arcanum.golem.logic.SealMath;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.List;

/**
 * Задачи ядер (16.6): каждая — «найти цель → дойти → подождать → сделать». Поиск — раз в 20 тиков со своей фазой
 * у каждого голема; цели только внутри зоны дома и только в чанках, где идут тики сущностей (в незагруженные
 * чанки големы не уходят).
 */
final class GolemGoals {
    private GolemGoals() {}

    abstract static class Task extends Goal {
        protected final GolemEntity golem;
        @Nullable
        protected Vec3 target;
        private int nextSearch = -1;
        private int timeout;
        private int wait;
        /** На каком тике ожидания начать анимацию дела, чтобы её ключевой кадр пришёлся на {@link #act}. */
        private int cue;
        private boolean done;

        Task(GolemEntity golem) {
            this.golem = golem;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        abstract boolean applies();

        @Nullable
        abstract Vec3 find(ServerLevel level);

        abstract boolean valid(ServerLevel level);

        abstract void act(ServerLevel level);

        /** Анимация дела (BossAnims.SPECS, п. 4.113); null — без неё. */
        @Nullable
        String motion() {
            return "take";
        }

        /** Цель так и не достигнута (нет пути или истекло время). */
        void gaveUp() {}

        double reach() {
            return 1.6;
        }

        @Override
        public boolean canUse() {
            if (!applies() || !(golem.level() instanceof ServerLevel level)) return false;
            if (nextSearch < 0) nextSearch = GolemMath.firstSearch(golem.tickCount, golem.getId());
            if (golem.tickCount < nextSearch) return false;
            nextSearch = golem.tickCount + GolemMath.SEARCH_INTERVAL;
            target = find(level);
            return target != null;
        }

        @Override
        public boolean canContinueToUse() {
            return target != null && !done && timeout > 0 && golem.level() instanceof ServerLevel level && valid(level);
        }

        @Override
        public void start() {
            timeout = 400;
            wait = -1;
            done = false;
            path();
        }

        @Override
        public void stop() {
            if (!done) gaveUp();
            golem.getNavigation().stop();
            target = null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (target == null) return;
            timeout--;
            golem.getLookControl().setLookAt(target.x, target.y, target.z);
            if (golem.position().distanceToSqr(target) <= reach() * reach()) {
                golem.getNavigation().stop();
                if (wait < 0) {
                    wait = GolemMath.workDelay(golem.isDrained());
                    cue = Math.min(wait, arcanum.boss.BossAnims.lead(golem, GolemEntity.WORK_KEY));
                } else if (wait-- == 0 && golem.level() instanceof ServerLevel level) {
                    act(level);
                    done = true;
                }
                if (wait == cue && !done && motion() != null) {
                    golem.motion(motion());
                    cue = -2; // один раз
                }
            } else if (golem.getNavigation().isDone() && timeout % 10 == 0) {
                path();
            }
        }

        void path() {
            if (target != null) golem.getNavigation().moveTo(target.x, target.y, target.z, 1.0);
        }
    }

    /** Сборщик (16.3): спелый урожай в зоне — сорвать, пересадить семя, урожай в инвентарь. */
    static final class Harvest extends Task {
        @Nullable
        private BlockPos crop;

        Harvest(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.HARVESTER && !golem.overflow;
        }

        static boolean ripe(BlockState state) {
            return state.getBlock() instanceof CropBlock c && c.isMaxAge(state);
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            if (!EventHooks.canEntityGrief(level, golem)) return null;
            var zone = golem.zone();
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(zone.minX(), zone.minY(), zone.minZ(), zone.maxX(), zone.maxY(), zone.maxZ())) {
                BlockState state = level.getBlockState(p);
                if (!ripe(state) || !golem.zoneAccepts(new ItemStack(state.getBlock().asItem())) || !level.isPositionEntityTicking(p)) continue;
                double d = golem.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                if (d < bestDist) {
                    bestDist = d;
                    best = p.immutable();
                }
            }
            golem.idle = best == null;
            crop = best;
            return best == null ? null : new Vec3(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        }

        @Override
        boolean valid(ServerLevel level) {
            return crop != null && ripe(level.getBlockState(crop));
        }

        @Override
        String motion() {
            return "reap";
        }

        @Override
        void act(ServerLevel level) {
            BlockState state = level.getBlockState(crop);
            if (!(state.getBlock() instanceof CropBlock c) || !c.isMaxAge(state)) return;
            List<ItemStack> drops = Block.getDrops(state, level, crop, null, golem, golem.tool());
            Item seed = c.asItem();
            boolean planted = false;
            for (ItemStack d : drops) {
                if (d.is(seed) && !d.isEmpty()) {
                    d.shrink(1);
                    planted = true;
                    break;
                }
            }
            SimpleContainer inv = golem.getInventory();
            // Урожай не влезет — сначала отнести груз (если инвентарь пуст, рвём всё равно: лишнее упадёт рядом).
            if (!inv.isEmpty() && !fits(inv, drops)) {
                golem.overflow = true;
                return;
            }
            if (!planted) planted = !inv.removeItemType(seed, 1).isEmpty();
            level.destroyBlock(crop, false, golem);
            if (planted) level.setBlockAndUpdate(crop, c.getStateForAge(0));
            for (ItemStack d : drops) {
                if (d.isEmpty()) continue;
                ItemStack rest = inv.addItem(d);
                if (!rest.isEmpty()) {
                    Block.popResource(level, crop, rest);
                    golem.overflow = true;
                }
            }
        }

        private static boolean fits(SimpleContainer inv, List<ItemStack> drops) {
            SimpleContainer copy = new SimpleContainer(inv.getContainerSize());
            for (int i = 0; i < inv.getContainerSize(); i++) copy.setItem(i, inv.getItem(i).copy());
            for (ItemStack d : drops) if (!d.isEmpty() && !copy.addItem(d.copy()).isEmpty()) return false;
            return true;
        }
    }

    /** Подборщик (16.3): выпавшие предметы в зоне. */
    static final class Collect extends Task {
        @Nullable
        private ItemEntity item;

        Collect(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.COLLECTOR || golem.core() == GolemCore.LUMBERJACK;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, golem.zoneBox(),
                    e -> e.isAlive() && !e.getItem().isEmpty() && !e.hasPickUpDelay() && golem.wantsKind(e.getItem())
                            && level.isPositionEntityTicking(e.blockPosition()));
            boolean collector = golem.core() == GolemCore.COLLECTOR;
            if (collector) golem.idle = items.isEmpty();
            item = null;
            double bestDist = Double.MAX_VALUE;
            for (ItemEntity e : items) {
                if (!golem.wantsToPickUp(e.getItem())) continue;
                double d = golem.distanceToSqr(e);
                if (d < bestDist) {
                    bestDist = d;
                    item = e;
                }
            }
            // Есть что подбирать, но некуда класть — сначала отнести груз.
            if (item == null && !items.isEmpty() && collector) golem.overflow = true;
            return item == null ? null : item.position();
        }

        @Override
        boolean valid(ServerLevel level) {
            if (item == null || !item.isAlive() || !golem.inZone(item.blockPosition())) return false;
            target = item.position();
            return true;
        }

        @Override
        void act(ServerLevel level) {
            if (item != null && item.isAlive()) InventoryCarrier.pickUpItem(golem, golem, item);
        }
    }

    /**
     * Доставка: груз — в печать запроса, ради которой его взяли, иначе в лучшую печать приёма своего канала
     * (приоритет, потом расстояние; фильтр и место в контейнере), а без печатей — в контейнер у дома
     * (16.3: «складывает урожай»). Носильщик к дому груз не носит: он часто берёт именно оттуда.
     */
    static final class Deliver extends Task {
        @Nullable
        private BlockPos store;
        /** Цель — печать (тогда класть только то, что пропускает её фильтр), а не просто контейнер у дома. */
        @Nullable
        private BlockPos seal;

        Deliver(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            SimpleContainer inv = golem.getInventory();
            if (!golem.hasCargo() || golem.tickCount < golem.storeCooldownUntil) return false;
            return golem.core() == GolemCore.PORTER || golem.idle || golem.overflow || full(inv);
        }

        static boolean full(SimpleContainer inv) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || s.getCount() < s.getMaxStackSize()) return false;
            }
            return true;
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            store = null;
            seal = null;
            BlockPos target = golem.deliverTo != null && sealAccepts(level, golem.deliverTo) ? golem.deliverTo : null;
            if (target == null) {
                golem.deliverTo = null;
                target = bestReceive(level);
            }
            if (target != null) {
                seal = target;
                store = GolemSealBlock.attached(target, level.getBlockState(target));
            } else if (golem.core() != GolemCore.PORTER) {
                store = homeStore(level);
            }
            if (store == null) {
                golem.storeCooldownUntil = golem.tickCount + 100;
                return null;
            }
            return Vec3.atCenterOf(store);
        }

        @Nullable
        private BlockPos bestReceive(ServerLevel level) {
            List<BlockPos> seals = golem.seals(SealKind.RECEIVE);
            int[] priority = new int[seals.size()];
            double[] distance = new double[seals.size()];
            for (int i = 0; i < seals.size(); i++) {
                BlockPos p = seals.get(i);
                priority[i] = sealAccepts(level, p) && level.getBlockEntity(p) instanceof GolemSealBlockEntity be ? be.value() : -1;
                distance[i] = golem.distanceToSqr(Vec3.atCenterOf(p));
            }
            int best = SealMath.bestReceive(priority, distance);
            return best < 0 ? null : seals.get(best);
        }

        /** Печать на месте, и её контейнер примет хоть что-то из груза (с учётом фильтра). */
        private boolean sealAccepts(ServerLevel level, BlockPos pos) {
            IItemHandler h = GolemSealBlock.container(level, pos, level.getBlockState(pos));
            return h != null && level.getBlockEntity(pos) instanceof GolemSealBlockEntity be && accepts(h, be);
        }

        @Nullable
        private BlockPos homeStore(ServerLevel level) {
            BlockPos home = golem.home();
            int r = GolemMath.STORE_RADIUS;
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(home.offset(-r, -r, -r), home.offset(r, r, r))) {
                if (!level.isPositionEntityTicking(p)) continue;
                IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, p, null);
                if (h == null || !accepts(h, null)) continue;
                double d = golem.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
                if (d < bestDist) {
                    bestDist = d;
                    best = p.immutable();
                }
            }
            return best;
        }

        private boolean accepts(IItemHandler h, @Nullable GolemSealBlockEntity filter) {
            SimpleContainer inv = golem.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty() && !golem.isSupply(s) && (filter == null || filter.accepts(s))
                        && ItemHandlerHelper.insertItemStacked(h, s.copy(), true).getCount() < s.getCount()) return true;
            }
            return false;
        }

        @Nullable
        private IItemHandler handler(ServerLevel level) {
            if (seal != null) return GolemSealBlock.container(level, seal, level.getBlockState(seal));
            return store == null ? null : level.getCapability(Capabilities.ItemHandler.BLOCK, store, null);
        }

        @Override
        double reach() {
            return 2.1;
        }

        @Override
        boolean valid(ServerLevel level) {
            return handler(level) != null;
        }

        @Override
        String motion() {
            return "give";
        }

        @Override
        void act(ServerLevel level) {
            IItemHandler h = handler(level);
            if (h == null) return;
            GolemSealBlockEntity filter = seal != null && level.getBlockEntity(seal) instanceof GolemSealBlockEntity be ? be : null;
            SimpleContainer inv = golem.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty() && !golem.isSupply(s) && (filter == null || filter.accepts(s))) {
                    inv.setItem(i, ItemHandlerHelper.insertItemStacked(h, s, false));
                }
            }
            golem.overflow = false;
            if (seal != null && seal.equals(golem.deliverTo)) golem.deliverTo = null;
            if (golem.hasCargo()) golem.storeCooldownUntil = golem.tickCount + (golem.core() == GolemCore.PORTER ? 20 : 100);
        }

        @Override
        void gaveUp() {
            golem.storeCooldownUntil = golem.tickCount + 100;
        }
    }

    /**
     * Носильщик (16.3–16.4) с пустыми руками берёт груз у печати отправки своего канала. Сначала — для печатей
     * запроса: ровно недостающее количество; потом — всё, что пропускает фильтр отправки сверх «оставлять N» и что
     * примет какая-нибудь печать приёма (в другом контейнере).
     */
    static final class Fetch extends Task {
        @Nullable
        private BlockPos from;
        /** Что брать (образец) и сколько не больше. */
        private ItemStack want = ItemStack.EMPTY;
        private int amount;
        @Nullable
        private BlockPos forRequest;

        Fetch(GolemEntity golem) {
            super(golem);
        }

        @Override
        boolean applies() {
            return golem.core() == GolemCore.PORTER && golem.channel() >= 0 && golem.getInventory().isEmpty();
        }

        @Nullable
        @Override
        Vec3 find(ServerLevel level) {
            from = null;
            List<BlockPos> sends = golem.seals(SealKind.SEND);
            if (sends.isEmpty()) return idle();
            // 1. Запросы: недостающее до N каждого предмета из фильтра печати запроса.
            for (BlockPos req : golem.seals(SealKind.REQUEST)) {
                if (!(level.getBlockEntity(req) instanceof GolemSealBlockEntity rbe)) continue;
                IItemHandler target = GolemSealBlock.container(level, req, level.getBlockState(req));
                if (target == null) continue;
                for (ItemStack item : rbe.filterItems()) {
                    int need = SealMath.need(count(target, item), rbe.value());
                    if (need <= 0) continue;
                    for (BlockPos send : sends) {
                        if (sameContainer(level, send, req)) continue;
                        ItemStack sample = sample(level, send, item);
                        if (!sample.isEmpty()) return pick(send, sample, need, req);
                    }
                }
            }
            // 2. Отправка: первый предмет, который пропускает фильтр и который примет чья-нибудь печать приёма.
            List<BlockPos> receives = golem.seals(SealKind.RECEIVE);
            for (BlockPos send : sends) {
                IItemHandler h = GolemSealBlock.container(level, send, level.getBlockState(send));
                if (h == null) continue;
                for (int slot = 0; slot < h.getSlots(); slot++) {
                    ItemStack s = h.getStackInSlot(slot);
                    if (s.isEmpty() || available(level, send, s) <= 0) continue;
                    for (BlockPos rec : receives) {
                        if (sameContainer(level, send, rec) || !(level.getBlockEntity(rec) instanceof GolemSealBlockEntity rbe) || !rbe.accepts(s)) continue;
                        IItemHandler rh = GolemSealBlock.container(level, rec, level.getBlockState(rec));
                        if (rh != null && ItemHandlerHelper.insertItemStacked(rh, s.copyWithCount(1), true).isEmpty()) {
                            return pick(send, s, Integer.MAX_VALUE, null);
                        }
                    }
                }
            }
            return idle();
        }

        @Nullable
        private Vec3 idle() {
            golem.idle = true;
            return null;
        }

        private Vec3 pick(BlockPos send, ItemStack item, int amount, @Nullable BlockPos request) {
            golem.idle = false;
            from = send;
            want = item.copyWithCount(1);
            this.amount = amount;
            forRequest = request;
            return Vec3.atCenterOf(GolemSealBlock.attached(send, golem.level().getBlockState(send)));
        }

        private static boolean sameContainer(ServerLevel level, BlockPos a, BlockPos b) {
            return GolemSealBlock.attached(a, level.getBlockState(a)).equals(GolemSealBlock.attached(b, level.getBlockState(b)));
        }

        /** Сколько в контейнере предметов того же вида, что образец (без учёта прочности и чар — как фильтр). */
        static int count(IItemHandler h, ItemStack item) {
            int n = 0;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack s = h.getStackInSlot(i);
                if (ItemStack.isSameItem(s, item)) n += s.getCount();
            }
            return n;
        }

        /** Стопка того же вида под печатью отправки, если её можно забрать (фильтр и «оставлять N»). */
        private static ItemStack sample(ServerLevel level, BlockPos send, ItemStack item) {
            IItemHandler h = GolemSealBlock.container(level, send, level.getBlockState(send));
            if (h == null || available(level, send, item) <= 0) return ItemStack.EMPTY;
            for (int i = 0; i < h.getSlots(); i++) if (ItemStack.isSameItem(h.getStackInSlot(i), item)) return h.getStackInSlot(i);
            return ItemStack.EMPTY;
        }

        /** Сколько можно забрать из-под печати отправки: фильтр и «оставлять N». */
        static int available(ServerLevel level, BlockPos send, ItemStack item) {
            if (!(level.getBlockEntity(send) instanceof GolemSealBlockEntity be) || !be.accepts(item)) return 0;
            IItemHandler h = GolemSealBlock.container(level, send, level.getBlockState(send));
            return h == null ? 0 : SealMath.extractable(count(h, item), be.value());
        }

        @Override
        double reach() {
            return 2.1;
        }

        @Override
        boolean valid(ServerLevel level) {
            return from != null && available(level, from, want) > 0;
        }

        @Override
        void act(ServerLevel level) {
            IItemHandler h = GolemSealBlock.container(level, from, level.getBlockState(from));
            if (h == null) return;
            int left = Math.min(amount, available(level, from, want));
            SimpleContainer inv = golem.getInventory();
            for (int slot = 0; slot < h.getSlots() && left > 0; slot++) {
                ItemStack s = h.getStackInSlot(slot);
                if (!ItemStack.isSameItemSameComponents(s, want)) continue;
                ItemStack probe = h.extractItem(slot, Math.min(left, s.getCount()), true);
                if (probe.isEmpty()) continue;
                // Берётся не больше, чем влезет в инвентарь голема.
                SimpleContainer copy = new SimpleContainer(inv.getContainerSize());
                for (int i = 0; i < inv.getContainerSize(); i++) copy.setItem(i, inv.getItem(i).copy());
                int fits = probe.getCount() - copy.addItem(probe.copy()).getCount();
                if (fits <= 0) break;
                ItemStack taken = h.extractItem(slot, fits, false);
                inv.addItem(taken);
                left -= taken.getCount();
            }
            if (!inv.isEmpty()) {
                golem.deliverTo = forRequest;
            }
        }
    }
}
