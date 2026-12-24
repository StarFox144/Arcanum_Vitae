package arcanum.compat.jei;

import arcanum.core.Reg;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Отладка (п. 4.120): открыть категорию JEI из сцены windows. Без JEI класс не загружается. */
public final class DebugJei {
    private DebugJei() {}

    static IJeiRuntime runtime;

    public static void show(String category) {
        if (runtime == null) return;
        var gui = runtime.getRecipesGui();
        switch (category) {
            case "altar" -> gui.showTypes(List.of(ArcanumJeiPlugin.ALTAR));
            case "crucible" -> gui.showTypes(List.of(ArcanumJeiPlugin.CRUCIBLE));
            case "milling" -> gui.showTypes(List.of(ArcanumJeiPlugin.MILLING));
            case "alloying" -> gui.showTypes(List.of(ArcanumJeiPlugin.ALLOYING));
            case "build" -> gui.showTypes(List.of(ArcanumJeiPlugin.BUILD));
            case "runic" -> gui.showTypes(List.of(ArcanumJeiPlugin.RUNIC));
            default -> gui.show(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.INPUT,
                    VanillaTypes.ITEM_STACK, new ItemStack(Reg.INSIGHT_DUST.get())));
        }
    }
}
