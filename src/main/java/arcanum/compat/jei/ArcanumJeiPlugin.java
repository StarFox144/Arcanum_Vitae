package arcanum.compat.jei;

import arcanum.ArcanumMod;
import arcanum.content.CrucibleRecipe;
import arcanum.core.Reg;
import arcanum.runic.RunicRecipe;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.registration.ISubtypeRegistration;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;

/**
 * Интеграция с JEI (PLAN v1.1, веха 0.2). Класс загружает только сам JEI по аннотации,
 * поэтому без JEI мод работает как обычно. EMI подхватывает этот плагин через свой слой совместимости.
 */
@JeiPlugin
public final class ArcanumJeiPlugin implements IModPlugin {
    public static final RecipeType<RecipeHolder<CrucibleRecipe>> CRUCIBLE =
            RecipeType.createRecipeHolderType(ArcanumMod.rl("crucible"));
    public static final RecipeType<RecipeHolder<RunicRecipe>> RUNIC =
            RecipeType.createRecipeHolderType(ArcanumMod.rl("runic"));
    public static final RecipeType<RecipeHolder<arcanum.ritual.AltarRecipe>> ALTAR =
            RecipeType.createRecipeHolderType(ArcanumMod.rl("altar"));
    public static final RecipeType<RecipeHolder<arcanum.machine.MillingRecipe>> MILLING =
            RecipeType.createRecipeHolderType(ArcanumMod.rl("milling"));
    public static final RecipeType<RecipeHolder<arcanum.machine.AlloyRecipe>> ALLOYING =
            RecipeType.createRecipeHolderType(ArcanumMod.rl("alloying"));
    public static final RecipeType<arcanum.machine.MachineKind> BUILD = RecipeType.create(ArcanumMod.ID, "build", arcanum.machine.MachineKind.class);
    public static final RecipeType<CrossingCategory.Crossing> CROSSING = RecipeType.create(ArcanumMod.ID, "crossing", CrossingCategory.Crossing.class);

    @Override
    public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime runtime) {
        DebugJei.runtime = runtime;
    }

    @Override
    public ResourceLocation getPluginUid() {
        return ArcanumMod.rl("jei");
    }

    /** 42 кристалла — один предмет с разным компонентом arcanum:essence; без этого JEI считает их дубликатами. */
    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        registration.registerSubtypeInterpreter(Reg.ESSENCE_CRYSTAL.get(), new ISubtypeInterpreter<ItemStack>() {
            @Override
            public Object getSubtypeData(ItemStack stack, UidContext context) {
                return stack.get(Reg.ESSENCE_COMPONENT.get());
            }

            @Override
            public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) {
                ResourceLocation id = stack.get(Reg.ESSENCE_COMPONENT.get());
                return id == null ? "" : id.toString();
            }
        });
        // Семена эссенцвета: у каждой эссенции своё, сорт — не вид предмета (п. 4.143).
        registration.registerSubtypeInterpreter(Reg.ESSENCE_SEED.get(), new ISubtypeInterpreter<ItemStack>() {
            @Override
            public Object getSubtypeData(ItemStack stack, UidContext context) {
                return stack.get(Reg.ESSENCE_COMPONENT.get());
            }

            @Override
            public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) {
                return String.valueOf(stack.get(Reg.ESSENCE_COMPONENT.get()));
            }
        });
        // Посохи различаются деталями (эфир и печати — состояние, не вид предмета).
        registration.registerSubtypeInterpreter(Reg.STAFF.get(), new ISubtypeInterpreter<ItemStack>() {
            @Override
            public Object getSubtypeData(ItemStack stack, UidContext context) {
                StaffData d = StaffItem.data(stack);
                return d.shaft() + "/" + d.cap() + "/" + d.core();
            }

            @Override
            public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) {
                return (String) getSubtypeData(stack, context);
            }
        });
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new CrucibleCategory(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new RunicCategory(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new AltarCategory(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new MachineCategories.Milling(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new MachineCategories.Alloying(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new BuildCategory(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new CrossingCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        List<RecipeHolder<CrucibleRecipe>> recipes = level.getRecipeManager().getAllRecipesFor(Reg.CRUCIBLE_TYPE.get());
        registration.addRecipes(CRUCIBLE, recipes);

        // Тигель — не отдельный предмет, а котёл, преобразованный пылью. Объясняем это на вкладке «Информация».
        registration.addItemStackInfo(new ItemStack(Reg.INSIGHT_DUST.get()), Component.translatable("jei.arcanum.info.insight_dust"));
        registration.addItemStackInfo(new ItemStack(Reg.ESSENCE_CRYSTAL.get()), Component.translatable("jei.arcanum.info.essence_crystal"));

        registration.addRecipes(RUNIC, level.getRecipeManager().getAllRecipesFor(Reg.RUNIC_TYPE.get()));
        registration.addRecipes(ALTAR, level.getRecipeManager().getAllRecipesFor(Reg.ALTAR_TYPE.get()));
        registration.addRecipes(MILLING, level.getRecipeManager().getAllRecipesFor(Reg.MILLING_TYPE.get()));
        registration.addRecipes(ALLOYING, level.getRecipeManager().getAllRecipesFor(Reg.ALLOY_TYPE.get()));
        registration.addRecipes(BUILD, List.of(arcanum.machine.MachineKind.values()));
        registration.addRecipes(CROSSING, CrossingCategory.all(level));
        // Сборка посоха — особый рецепт без JSON, поэтому она описана на вкладке «Информация».
        registration.addItemStackInfo(List.of(new ItemStack(Reg.STAFF.get()), new ItemStack(Reg.OAK_SHAFT.get()),
                new ItemStack(Reg.BONE_SHAFT.get()), new ItemStack(Reg.SILVERWOOD_SHAFT.get()),
                new ItemStack(Reg.COPPER_CAP.get()), new ItemStack(Reg.GOLD_CAP.get()),
                new ItemStack(Reg.BALANCED_CORE.get())), Component.translatable("jei.arcanum.info.staff"));
        registration.addItemStackInfo(new ItemStack(Reg.AURAL_STAND_ITEM.get()), Component.translatable("jei.arcanum.info.aural_stand"));
        registration.addItemStackInfo(List.of(new ItemStack(Reg.DISTILLER_ITEM.get()), new ItemStack(Reg.FILTER_COLUMN_ITEM.get())),
                Component.translatable("jei.arcanum.info.distiller"));
        registration.addItemStackInfo(new ItemStack(Reg.ESSENCE_JAR_ITEM.get()), Component.translatable("jei.arcanum.info.essence_jar"));
        registration.addItemStackInfo(new ItemStack(Reg.ABSORBER_TOTEM_ITEM.get()), Component.translatable("jei.arcanum.info.absorber_totem"));
        registration.addItemStackInfo(new ItemStack(Reg.PURITY_WARD_ITEM.get()), Component.translatable("jei.arcanum.info.purity_ward"));
        registration.addItemStackInfo(List.of(new ItemStack(Reg.TUBE_ITEM.get()), new ItemStack(Reg.VALVE_ITEM.get()),
                new ItemStack(Reg.FILTER_TUBE_ITEM.get())), Component.translatable("jei.arcanum.info.essence_tube"));
        registration.addItemStackInfo(new ItemStack(Reg.PUMP_ITEM.get()), Component.translatable("jei.arcanum.info.suction_pump"));
        registration.addItemStackInfo(new ItemStack(Reg.SIPHON_ITEM.get()), Component.translatable("jei.arcanum.info.siphon"));
        registration.addItemStackInfo(List.of(new ItemStack(Reg.RESEARCH_TABLE_ITEM.get()), new ItemStack(Reg.PARCHMENT.get()),
                new ItemStack(Reg.QUILL.get())), Component.translatable("jei.arcanum.info.research_table"));
        // Колбы наливают из Тигля, рецепта у них нет.
        registration.addItemStackInfo(Reg.FLASKS.values().stream().map(f -> new ItemStack(f.get())).toList(), Component.translatable("jei.arcanum.info.flask"));
        registration.addItemStackInfo(Reg.ELIXIRS.values().stream().map(f -> new ItemStack(f.get())).toList(), Component.translatable("jei.arcanum.info.elixir"));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalysts(CRUCIBLE, Items.CAULDRON, Reg.INSIGHT_DUST.get());
        registration.addRecipeCatalysts(RUNIC, Reg.RUNIC_WORKBENCH_ITEM.get());
        registration.addRecipeCatalysts(ALTAR, Reg.RITUAL_MATRIX_ITEM.get(), Reg.PEDESTAL_ITEM.get());
        registration.addRecipeCatalysts(BUILD, Reg.ARCHITECT_MALLET.get());
        registration.addRecipeCatalysts(CROSSING, Items.BRUSH, Reg.LIVING_SOIL_ITEM.get());
        registration.addRecipeCatalysts(MILLING, Reg.MILLSTONES_ITEM.get());
        registration.addRecipeCatalysts(ALLOYING, Reg.ETHER_FURNACE_ITEM.get());
        registration.addRecipeCatalysts(mezz.jei.api.constants.RecipeTypes.SMELTING, Reg.ETHER_FURNACE_ITEM.get());
        registration.addRecipeCatalysts(mezz.jei.api.constants.RecipeTypes.CRAFTING, Reg.ASSEMBLY_STAND_ITEM.get());
        registration.addRecipeCatalysts(RUNIC, Reg.ASSEMBLY_STAND_ITEM.get());
    }

    @Override
    public void registerRecipeTransferHandlers(mezz.jei.api.registration.IRecipeTransferRegistration registration) {
        BlueprintJei.register(registration);
    }

    @Override
    public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(arcanum.client.BlueprintScreen.class, new BlueprintJei.Drag());
    }
}
