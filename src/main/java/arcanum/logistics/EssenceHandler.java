package arcanum.logistics;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Хранилище эссенций как capability блока (раздел 12.4, {@code IEssenceHandler} в v1.0). Его дают банки и дистиллятор;
 * через него банки наполняет дистиллятор, а позже будут тянуть трубки и алтарь.
 */
public interface EssenceHandler {
    BlockCapability<EssenceHandler, @Nullable Direction> BLOCK =
            BlockCapability.createSided(ArcanumMod.rl("essence_handler"), EssenceHandler.class);

    /** Принять до {@code amount} единиц; возвращает, сколько принято (или было бы принято при simulate). */
    int insert(ResourceLocation essence, int amount, boolean simulate);

    /** Отдать до {@code amount} единиц; возвращает, сколько отдано. */
    int extract(ResourceLocation essence, int amount, boolean simulate);

    /** Текущее содержимое. */
    EssenceList contents();

    /** Регистрация capability блок-сущностей мода; вызывается на шине мода. */
    static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(BLOCK, Reg.ESSENCE_JAR_BE.get(), (be, side) -> be);
        event.registerBlockEntity(BLOCK, Reg.DISTILLER_BE.get(), (be, side) -> be);
        event.registerBlockEntity(BLOCK, Reg.TUBE_BE.get(), (be, side) -> be);
        event.registerBlockEntity(BLOCK, Reg.RITUAL_MATRIX_BE.get(), (be, side) -> be);
        // Насос соединяется только по своей оси: вход и выход.
        event.registerBlockEntity(BLOCK, Reg.PUMP_BE.get(), (be, side) -> side == null || side.getAxis() == be.front().getAxis() ? be : null);
        // Воронки и трубы других модов кладут предметы в дистиллятор.
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, Reg.DISTILLER_BE.get(), (be, side) -> be.input());
    }
}
