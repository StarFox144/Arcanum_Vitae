package arcanum.runic;

import arcanum.ArcanumMod;
import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Подбор рецепта и крафт на руническом верстаке (раздел 10.2). Слоты: 0–8 — сетка, 9 — посох, 10–15 — кристаллы.
 * Рецепты, чью запись игрок не изучил, не показываются вовсе.
 */
public final class RunicCrafting {
    private RunicCrafting() {}

    public static final int GRID = 0, STAFF = 9, CRYSTALS = 10, SLOTS = 16;
    /** Запись, открывающая сборку посоха (особый рецепт без JSON). */
    public static final ResourceLocation STAFF_RESEARCH = ArcanumMod.rl("artifacts/staff");

    public enum Status { NONE, OK, NO_STAFF, NO_ETHER, NO_CRYSTALS }

    /**
     * @param result  что получится (пусто — рецепта нет)
     * @param ether   стоимость в эфире после скидки навершия (0 — посох не нужен)
     * @param recipe  JSON-рецепт или null для сборки посоха
     */
    public record Match(ItemStack result, float ether, EssenceList crystals, Status status, @Nullable RecipeHolder<RunicRecipe> recipe) {
        public static final Match NONE = new Match(ItemStack.EMPTY, 0f, EssenceList.EMPTY, Status.NONE, null);

        public boolean canCraft() {
            return status == Status.OK;
        }
    }

    public static Match find(Level level, @Nullable Player player, IItemHandlerModifiable inv) {
        List<ItemStack> grid = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) grid.add(inv.getStackInSlot(GRID + i));
        ItemStack staff = inv.getStackInSlot(STAFF);

        ItemStack assembled = assembleStaff(grid);
        if (!assembled.isEmpty()) {
            if (!knows(player, STAFF_RESEARCH)) return Match.NONE;
            return new Match(assembled, 0f, EssenceList.EMPTY, Status.OK, null);
        }

        CraftingInput input = CraftingInput.of(3, 3, grid);
        for (RecipeHolder<RunicRecipe> holder : level.getRecipeManager().getAllRecipesFor(Reg.RUNIC_TYPE.get())) {
            RunicRecipe r = holder.value();
            if (!r.matches(input, level)) continue;
            if (r.research().isPresent() && !knows(player, r.research().get())) continue;
            ItemStack result = r.assemble(input, level.registryAccess());
            float cost = 0f;
            Status status = Status.OK;
            if (r.ether() > 0f) {
                // 10.2: вместо посоха можно вставить Эфирную батарею.
                if (!arcanum.staff.EtherStore.holds(staff)) {
                    status = Status.NO_STAFF;
                    cost = r.ether();
                } else {
                    cost = arcanum.staff.EtherStore.craftCost(staff, r.ether());
                    if (arcanum.staff.EtherStore.ether(staff) + 1e-4f < cost) status = Status.NO_ETHER;
                }
            }
            if (status == Status.OK && !hasCrystals(inv, r.crystals())) status = Status.NO_CRYSTALS;
            return new Match(result, cost, r.crystals(), status, holder);
        }
        return Match.NONE;
    }

    private static boolean knows(@Nullable Player player, ResourceLocation research) {
        return player != null && PlayerKnowledge.of(player).isDone(research);
    }

    /**
     * Сборка посоха: средний столбец сетки — навершие, сердечник, древко; остальные клетки пусты.
     * Сердечник — кристалл первичной эссенции или сбалансированный сердечник.
     */
    public static ItemStack assembleStaff(List<ItemStack> grid) {
        for (int i = 0; i < 9; i++) {
            if (i % 3 != 1 && !grid.get(i).isEmpty()) return ItemStack.EMPTY;
        }
        StaffParts.Cap cap = capOf(grid.get(1));
        StaffParts.Shaft shaft = shaftOf(grid.get(7));
        String core = coreOf(grid.get(4));
        if (cap == null || shaft == null || core == null) return ItemStack.EMPTY;
        return StaffItem.assemble(shaft, cap, core, 0f);
    }

    @Nullable
    private static StaffParts.Cap capOf(ItemStack s) {
        if (s.is(Reg.COPPER_CAP.get())) return StaffParts.Cap.COPPER;
        if (s.is(Reg.GOLD_CAP.get())) return StaffParts.Cap.GOLD;
        if (s.is(Reg.STARSILVER_CAP.get())) return StaffParts.Cap.STARSILVER;
        if (s.is(Reg.ETHER_STEEL_CAP.get())) return StaffParts.Cap.ETHER_STEEL;
        if (s.is(Reg.SILENT_CAP.get())) return StaffParts.Cap.SILENT;
        return null;
    }

    @Nullable
    private static StaffParts.Shaft shaftOf(ItemStack s) {
        if (s.is(Reg.OAK_SHAFT.get())) return StaffParts.Shaft.OAK;
        if (s.is(Reg.BONE_SHAFT.get())) return StaffParts.Shaft.BONE;
        if (s.is(Reg.SILVERWOOD_SHAFT.get())) return StaffParts.Shaft.SILVERWOOD;
        if (s.is(Reg.STARSILVER_SHAFT.get())) return StaffParts.Shaft.STARSILVER;
        if (s.is(Reg.ETHER_STEEL_SHAFT.get())) return StaffParts.Shaft.ETHER_STEEL;
        if (s.is(Reg.VOID_SHAFT.get())) return StaffParts.Shaft.VOID;
        if (s.is(Reg.WEAVER_SHAFT.get())) return StaffParts.Shaft.WEAVER;
        return null;
    }

    @Nullable
    private static String coreOf(ItemStack s) {
        if (s.is(Reg.BALANCED_CORE.get())) return StaffParts.BALANCED;
        if (s.is(Reg.NODE_CORE.get())) return StaffParts.NODE_CORE;
        ResourceLocation essence = s.is(Reg.ESSENCE_CRYSTAL.get()) ? EssenceCrystalItem.essenceOf(s) : null;
        return essence == null ? null : essence.toString();
    }

    private static Map<ResourceLocation, Integer> crystalCounts(IItemHandlerModifiable inv) {
        Map<ResourceLocation, Integer> have = new HashMap<>();
        for (int i = 0; i < 6; i++) {
            ItemStack s = inv.getStackInSlot(CRYSTALS + i);
            ResourceLocation e = s.is(Reg.ESSENCE_CRYSTAL.get()) ? EssenceCrystalItem.essenceOf(s) : null;
            if (e != null) have.merge(e, s.getCount(), Integer::sum);
        }
        return have;
    }

    public static boolean hasCrystals(IItemHandlerModifiable inv, EssenceList need) {
        Map<ResourceLocation, Integer> have = crystalCounts(inv);
        for (var e : need.map().entrySet()) if (have.getOrDefault(e.getKey(), 0) < e.getValue()) return false;
        return true;
    }

    /**
     * Списывает ингредиенты, кристаллы и эфир. Остатки крафта (ведро из-под молока и т.п.) возвращаются в сетку
     * или выпадают игроку. Вызывать только при match.canCraft().
     */
    public static void consume(IItemHandlerModifiable inv, Match match, @Nullable Player player) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getStackInSlot(GRID + i);
            if (s.isEmpty()) continue;
            ItemStack remainder = s.hasCraftingRemainingItem() ? s.getCraftingRemainingItem() : ItemStack.EMPTY;
            ItemStack left = s.copy();
            left.shrink(1);
            inv.setStackInSlot(GRID + i, left);
            if (!remainder.isEmpty()) {
                if (left.isEmpty()) inv.setStackInSlot(GRID + i, remainder);
                else if (player != null && !player.getInventory().add(remainder)) player.drop(remainder, false);
            }
        }
        for (var need : match.crystals().map().entrySet()) {
            int left = need.getValue();
            for (int i = 0; i < 6 && left > 0; i++) {
                ItemStack s = inv.getStackInSlot(CRYSTALS + i);
                if (!s.is(Reg.ESSENCE_CRYSTAL.get()) || !need.getKey().equals(EssenceCrystalItem.essenceOf(s))) continue;
                int take = Math.min(left, s.getCount());
                ItemStack rest = s.copy();
                rest.shrink(take);
                inv.setStackInSlot(CRYSTALS + i, rest);
                left -= take;
            }
        }
        if (match.ether() > 0f) {
            ItemStack staff = inv.getStackInSlot(STAFF).copy();
            arcanum.staff.EtherStore.set(staff, arcanum.staff.EtherStore.ether(staff) - match.ether());
            inv.setStackInSlot(STAFF, staff);
        }
    }
}
