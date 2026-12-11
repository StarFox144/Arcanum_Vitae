package arcanum.essence;

import arcanum.core.Reg;
import arcanum.essence.logic.EssenceTree;
import arcanum.essence.logic.Mixing;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Доступ к реестру эссенций и производные от него вычисления. */
public final class Essences {
    private Essences() {}

    public static final int WATER_COLOR = 0x3F76E4;

    public static Optional<Registry<Essence>> registry(RegistryAccess access) {
        return access.registry(Reg.ESSENCE_KEY);
    }

    public static int color(RegistryAccess access, ResourceLocation id) {
        return registry(access).map(r -> r.get(id)).map(Essence::color).orElse(0x808080);
    }

    public static MutableComponent name(ResourceLocation id) {
        return Component.translatable("essence." + id.getNamespace() + "." + id.getPath());
    }

    /** Дерево эссенций в «чистом» виде для расчётов уровней и родства. */
    public static EssenceTree tree(RegistryAccess access) {
        Map<String, List<String>> parents = new HashMap<>();
        registry(access).ifPresent(reg -> reg.entrySet().forEach(e -> {
            List<String> ps = new ArrayList<>();
            for (ResourceLocation p : e.getValue().parents()) ps.add(p.toString());
            parents.put(e.getKey().location().toString(), ps);
        }));
        return new EssenceTree(parents);
    }

    /** Цвет раствора: смесь цветов эссенций по количеству; вода учитывается с весом waterWeight. */
    public static int mixColor(RegistryAccess access, Map<ResourceLocation, Integer> solution, int waterWeight) {
        int n = solution.size() + 1;
        int[] colors = new int[n];
        int[] weights = new int[n];
        int i = 0;
        for (var e : solution.entrySet()) {
            colors[i] = color(access, e.getKey());
            weights[i] = e.getValue();
            i++;
        }
        colors[i] = WATER_COLOR;
        weights[i] = waterWeight;
        return Mixing.mixColor(colors, weights, WATER_COLOR);
    }
}
