package arcanum.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.block.AmethystClusterBlock;

/**
 * Кластер Шардита (раздел 17.1): кристалл одной первичной эссенции на стене пещеры. Ведёт себя как кластер
 * аметиста — крепится к грани, может стоять в воде, светится; добыча — в loot-таблице (осколки, с шёлковым
 * касанием — сам кластер).
 */
public class SharditeBlock extends AmethystClusterBlock {
    public static final MapCodec<SharditeBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("essence").forGetter(SharditeBlock::essence),
            propertiesCodec()).apply(i, SharditeBlock::new));

    private final String essence;

    /** @param essence короткое имя первичной эссенции из {@code SharditeMath.PRIMARY}, например {@code ignis}. */
    public SharditeBlock(String essence, Properties properties) {
        super(7.0F, 3.0F, properties);
        this.essence = essence;
    }

    public String essence() {
        return essence;
    }

    /** AmethystClusterBlock объявляет codec() с точным типом, поэтому кодек подтипа приходится приводить. */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public MapCodec<AmethystClusterBlock> codec() {
        return (MapCodec) CODEC;
    }
}
