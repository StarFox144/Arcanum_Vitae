package arcanum.familiar;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Зверь, которого можно приручить (п. 4.121). Пока он дикий, всё в нём прежнее; приручённого ведут {@link Bond}
 * (хозяин, приказ, опыт, седло), {@link FamiliarGoals} и общие правила из {@link Familiars}.
 */
public interface Familiar extends OwnableEntity {
    FamiliarKind familiarKind();

    Bond bond();

    default Mob beast() {
        return (Mob) this;
    }

    @Nullable
    @Override
    default UUID getOwnerUUID() {
        Bond b = bond();
        return b == null ? null : b.owner();
    }

    /** Приручён ли. Безопасно и во время создания существа, когда узы ещё не заведены. */
    default boolean isBonded() {
        Bond b = bond();
        return b != null && b.tamed();
    }

    /**
     * Приём по клавише хозяина; target — на кого он смотрит (или null). Возвращает, начался ли приём:
     * тогда идёт откат.
     */
    boolean familiarAbility(ServerPlayer owner, @Nullable LivingEntity target);

    /** Раз в тик на сервере, пока зверь приручён. */
    default void bondTick(@Nullable ServerPlayer owner) {}
}
