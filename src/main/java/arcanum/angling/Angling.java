package arcanum.angling;

import arcanum.ArcanumMod;
import arcanum.angling.logic.FishMath;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.angling.logic.FishMath.Haunt;
import arcanum.aura.Breach;
import arcanum.core.Milestones;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import arcanum.world.honey.HoneyForest;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

/** Рыбалка Серебряной удочкой (п. 4.146): где что клюёт, находки и запись улова. */
public final class Angling {
    private Angling() {}

    /** Находки: со дна вод и из пустоты Изнанки. */
    public static final ResourceKey<LootTable> WATER_FINDS = table("angling/water"), VOID_FINDS = table("angling/void");
    /** Столько пустоты под поплавком, чтобы в ней водилась рыба. */
    static final int DEPTH = 12;

    private static ResourceKey<LootTable> table(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl(name));
    }

    public static Haunt haunt(Level level, BlockPos pos) {
        Holder<Biome> b = level.getBiome(pos);
        if (Underside.is(level)) {
            String name = b.unwrapKey().map(k -> k.location().getPath()).orElse("");
            return switch (name) {
                case "underside_veil_forest" -> Haunt.VOID_VEIL;
                case "underside_jelly_mire" -> Haunt.VOID_MIRE;
                case "underside_crystal_spires" -> Haunt.VOID_SPIRES;
                case "underside_ash_waste" -> Haunt.VOID_ASH;
                default -> Haunt.VOID_ISLES;
            };
        }
        return b.is(HoneyForest.BIOME) ? Haunt.HONEY : b.is(Breach.WASTELAND) ? Haunt.BLIGHT : Haunt.WATER;
    }

    /** Держит ли здесь поплавок пустота: под островами Изнанки, где до дна далеко. */
    public static boolean overVoid(Level level, BlockPos pos) {
        if (!Underside.is(level)) return false;
        BlockPos.MutableBlockPos at = pos.mutable();
        for (int i = 0; i <= DEPTH && at.getY() >= level.getMinBuildHeight(); i++, at.move(0, -1, 0))
            if (!level.getBlockState(at).isAir()) return false;
        return true;
    }

    /** Что на крючке: дивная рыба или вещь. */
    public record Bite(Fish fish, int size, ItemStack thing) {
        /** Как тянет: вещи тяжелы, но не рвутся. */
        public float power() {
            return fish == null ? 0.15f : fish.power;
        }

        public ItemStack stack() {
            return fish == null ? thing : FishItem.of(fish, size);
        }
    }

    public static Bite bite(ServerLevel level, StarHook hook, ItemStack rod, float luck) {
        RandomSource rnd = level.random;
        java.util.Random dice = new java.util.Random(rnd.nextLong());
        BlockPos pos = hook.blockPosition();
        Haunt at = haunt(level, pos);
        if (rnd.nextFloat() < FishMath.TREASURE + luck * FishMath.TREASURE_LUCK) {
            ItemStack find = roll(level, hook, rod, luck, at.isVoid() ? VOID_FINDS : WATER_FINDS);
            if (!find.isEmpty()) return new Bite(null, 0, find);
        }
        Fish f = at == Haunt.WATER && rnd.nextFloat() < FishMath.COMMON ? null : FishMath.pick(FishMath.school(at, level.isNight(), level.isRaining()), luck, dice);
        if (f != null) return new Bite(f, FishMath.size(f, luck, dice), ItemStack.EMPTY);
        return new Bite(null, 0, roll(level, hook, rod, luck, BuiltInLootTables.FISHING));
    }

    private static ItemStack roll(ServerLevel level, StarHook hook, ItemStack rod, float luck, ResourceKey<LootTable> table) {
        LootParams.Builder b = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, hook.position())
                .withParameter(LootContextParams.TOOL, rod).withParameter(LootContextParams.THIS_ENTITY, hook).withLuck(luck);
        List<ItemStack> out = level.getServer().reloadableRegistries().getLootTable(table).getRandomItems(b.create(LootContextParamSets.FISHING));
        return out.isEmpty() ? ItemStack.EMPTY : out.get(0);
    }

    /** Дивная рыба в руках: запись, похвала и достижения. */
    public static CatchLog.Note landed(Player p, Fish f, int size, boolean fromVoid) {
        CatchLog.Note note = CatchLog.add(p, f, size);
        Component name = Component.translatable("item.arcanum." + f.id).withStyle(s -> s.withColor(f.color));
        p.displayClientMessage(Component.translatable("message.arcanum.angling." + switch (note) {
            case FIRST -> "first";
            case RECORD -> "record";
            case PLAIN -> size >= f.trophy() ? "trophy" : "caught";
        }, name, size), true);
        Milestones.award(p, "fish_first");
        if (fromVoid) Milestones.award(p, "fish_void");
        if (size >= f.trophy()) Milestones.award(p, "fish_trophy");
        if (CatchLog.of(p).kinds() == Fish.values().length) Milestones.award(p, "fish_all");
        return note;
    }
}
