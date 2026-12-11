package arcanum.content;

import arcanum.core.Reg;
import arcanum.essence.Essences;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Кристалл эссенции. Вид эссенции хранится в Data Component arcanum:essence. */
public class EssenceCrystalItem extends Item {
    public EssenceCrystalItem(Properties properties) {
        super(properties);
    }

    public static ItemStack of(ResourceLocation essence) {
        ItemStack stack = new ItemStack(Reg.ESSENCE_CRYSTAL.get());
        stack.set(Reg.ESSENCE_COMPONENT.get(), essence);
        return stack;
    }

    public static ResourceLocation essenceOf(ItemStack stack) {
        return stack.get(Reg.ESSENCE_COMPONENT.get());
    }

    /**
     * Номер метки на значке (п. 4.62): 1 + место эссенции в атласе знаков ({@link arcanum.essence.EssenceArt#ORDER});
     * 0 — без эссенции или у чужой эссенции без своего знака (тогда значок — просто кристалл её цвета).
     */
    public static int badgeIndex(ItemStack stack) {
        ResourceLocation essence = essenceOf(stack);
        if (essence == null) return 0;
        return arcanum.essence.EssenceArt.index(essence.getNamespace(), essence.getPath()) + 1;
    }

    @Override
    public Component getName(ItemStack stack) {
        ResourceLocation essence = essenceOf(stack);
        if (essence == null) return super.getName(stack);
        return Component.translatable("item.arcanum.essence_crystal.of", Essences.name(essence));
    }
}
