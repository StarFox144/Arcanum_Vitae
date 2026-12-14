package arcanum.underside.flora;

import arcanum.ArcanumMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/** Теги блоков Изнанки (п. 4.99): на чём растут её растения и что считается землёй островов. */
public final class UndersideTags {
    private UndersideTags() {}

    /** Почва мха и леса: мох Изнанки, ванильный мох, земля. Тут растут мерцающая трава, светоносы, вуальник. */
    public static final TagKey<Block> SOIL = tag("underside_soil");
    /** Пепельная почва: песок душ, базальт, туф. Тут растёт пепельный чертополох. */
    public static final TagKey<Block> ASH_SOIL = tag("ash_soil");
    /** Топь: грязь, мох, глина. Тут растут студенистые луковицы. */
    public static final TagKey<Block> MIRE_SOIL = tag("mire_soil");
    /** Земля островов всех биомов: к ней крепятся корни, кристаллы и цепи снизу островов, на ней стоят шпили. */
    public static final TagKey<Block> GROUND = tag("underside_ground");

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, ArcanumMod.rl(name));
    }
}
