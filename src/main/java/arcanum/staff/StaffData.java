package arcanum.staff;

import arcanum.staff.StaffParts.Cap;
import arcanum.staff.StaffParts.Shaft;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.logic.StaffMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Параметры посоха в Data Component arcanum:staff (раздел 8.1): древко, навершие, сердечник,
 * эфир, вставленные печати и активная печать, гнёзда под печати (п. 4.61).
 */
public record StaffData(String shaft, String cap, String core, float ether, List<String> sigils, int active, float reserve, int slots) {
    /** Амулет запаса (20.3) в инвентаре владельца: +100 к ёмкости. */
    public static final float RESERVE_BONUS = 100f;

    /** Гнёзд у нового посоха; у посохов до п. 4.61 (в сохранении нет поля) — 4, как было; гнёздами — до 10. */
    public static final int BASE_SLOTS = 3, LEGACY_SLOTS = 4, MAX_SLOTS = 10;
    public static final StaffData DEFAULT = new StaffData(Shaft.OAK.id, Cap.COPPER.id, "arcanum:ignis", 0f, List.of(), 0);

    public static final Codec<StaffData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("shaft").forGetter(StaffData::shaft),
            Codec.STRING.fieldOf("cap").forGetter(StaffData::cap),
            Codec.STRING.fieldOf("core").forGetter(StaffData::core),
            Codec.FLOAT.optionalFieldOf("ether", 0f).forGetter(StaffData::ether),
            Codec.STRING.listOf().optionalFieldOf("sigils", List.of()).forGetter(StaffData::sigils),
            Codec.INT.optionalFieldOf("active", 0).forGetter(StaffData::active),
            Codec.FLOAT.optionalFieldOf("reserve", 0f).forGetter(StaffData::reserve),
            Codec.INT.optionalFieldOf("slots", LEGACY_SLOTS).forGetter(StaffData::slots)
    ).apply(i, StaffData::new));

    public static final StreamCodec<ByteBuf, StaffData> STREAM_CODEC = StreamCodec.of((buf, d) -> {
        ByteBufCodecs.STRING_UTF8.encode(buf, d.shaft());
        ByteBufCodecs.STRING_UTF8.encode(buf, d.cap());
        ByteBufCodecs.STRING_UTF8.encode(buf, d.core());
        ByteBufCodecs.FLOAT.encode(buf, d.ether());
        ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_SLOTS)).encode(buf, d.sigils());
        ByteBufCodecs.VAR_INT.encode(buf, d.active());
        ByteBufCodecs.FLOAT.encode(buf, d.reserve());
        ByteBufCodecs.VAR_INT.encode(buf, d.slots());
    }, buf -> new StaffData(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf),
            ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_SLOTS)).decode(buf),
            ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));

    public StaffData {
        sigils = List.copyOf(sigils);
    }

    /** Новый посох: без запаса Амулета, {@link #BASE_SLOTS} гнезда. */
    public StaffData(String shaft, String cap, String core, float ether, List<String> sigils, int active) {
        this(shaft, cap, core, ether, sigils, active, 0f, BASE_SLOTS);
    }

    /** Гнёзд под печати: не меньше вставленных печатей (ничего не теряется) и не больше {@link #MAX_SLOTS}. */
    public int slotCount() {
        return Math.min(MAX_SLOTS, Math.max(Math.max(1, slots), sigils.size()));
    }

    public StaffData withSlots(int value) {
        return new StaffData(shaft, cap, core, ether, sigils, active, reserve, Math.min(MAX_SLOTS, Math.max(1, value)));
    }

    public Shaft shaftType() {
        return Shaft.byId(shaft);
    }

    public Cap capType() {
        return Cap.byId(cap);
    }

    public float capacity() {
        return shaftType().capacity + reserve;
    }

    /** С запасом Амулета (или без него): эфир сверх новой ёмкости теряется. */
    public StaffData withReserve(float value) {
        StaffData d = new StaffData(shaft, cap, core, ether, sigils, active, Math.max(0f, value), slots);
        return d.withEther(ether);
    }

    public boolean balanced() {
        return StaffParts.BALANCED.equals(core);
    }

    /** Сердечник из Ядра узла (8.1). */
    public boolean nodeCore() {
        return StaffParts.NODE_CORE.equals(core);
    }

    /** Сердечник — эссенция (null у сбалансированного и у Ядра узла). */
    public ResourceLocation coreEssence() {
        return balanced() || nodeCore() ? null : ResourceLocation.tryParse(core);
    }

    public StaffMath.CoreMatch match(Sigil sigil) {
        if (balanced()) return StaffMath.CoreMatch.BALANCED;
        return sigil.affinity.equals(coreEssence()) ? StaffMath.CoreMatch.MATCH : StaffMath.CoreMatch.NONE;
    }

    /** Цена печати с учётом навершия, сердечника и действующих модификаторов (8.3). */
    public float cost(Sigil sigil) {
        return (float) (StaffMath.cost(sigil.cost, capType().discount, match(sigil)) * arcanum.staff.logic.SigilMath.costFactor(modsFor(sigil)));
    }

    /** Сила печати: сердечник своей эссенции и модификаторы (Сила, Экономия). */
    public float power(Sigil sigil) {
        return (float) (StaffMath.power(match(sigil)) * arcanum.staff.logic.SigilMath.powerFactor(modsFor(sigil)));
    }

    /** Слотов модификаторов: 2 + бонус навершия (у Эфирной стали — 3). */
    public int modSlots() {
        return arcanum.staff.logic.SigilMath.slots(capType().bonusSlots);
    }

    /** Действующие модификаторы печати в этом посохе (лишние сверх слотов не работают, но остаются на печати). */
    public List<arcanum.staff.SigilMod> modsFor(Sigil sigil) {
        for (String entry : sigils) {
            if (arcanum.staff.logic.SigilMath.sigilOf(entry).equals(sigil.id)) return arcanum.staff.logic.SigilMath.active(arcanum.staff.logic.SigilMath.modsOf(entry), modSlots());
        }
        return List.of();
    }

    /** Все модификаторы активной печати, включая не помещающиеся в слоты. */
    public List<arcanum.staff.SigilMod> activeAllMods() {
        if (sigils.isEmpty()) return List.of();
        return arcanum.staff.logic.SigilMath.modsOf(sigils.get(Math.floorMod(active, sigils.size())));
    }

    public boolean hasSigil(Sigil sigil) {
        for (String entry : sigils) if (arcanum.staff.logic.SigilMath.sigilOf(entry).equals(sigil.id)) return true;
        return false;
    }

    /** Стоимость рецепта рунического верстака: действует только скидка навершия. */
    public float craftCost(float ether) {
        return StaffMath.cost(ether, capType().discount, StaffMath.CoreMatch.NONE);
    }

    public Sigil activeSigil() {
        if (sigils.isEmpty()) return null;
        return Sigil.byId(arcanum.staff.logic.SigilMath.sigilOf(sigils.get(Math.floorMod(active, sigils.size()))));
    }

    public StaffData withEther(float value) {
        return new StaffData(shaft, cap, core, Math.max(0f, Math.min(capacity(), value)), sigils, active, reserve, slots);
    }

    public StaffData withActive(int index) {
        return new StaffData(shaft, cap, core, ether, sigils, sigils.isEmpty() ? 0 : Math.floorMod(index, sigils.size()), reserve, slots);
    }

    public StaffData withSigil(Sigil sigil) {
        return withSigil(sigil, List.of());
    }

    public StaffData withSigil(Sigil sigil, List<arcanum.staff.SigilMod> mods) {
        List<String> list = new ArrayList<>(sigils);
        list.add(arcanum.staff.logic.SigilMath.encode(sigil.id, mods));
        return new StaffData(shaft, cap, core, ether, list, list.size() - 1, reserve, slots);
    }

    public StaffData withoutActive() {
        if (sigils.isEmpty()) return this;
        return withoutAt(Math.floorMod(active, sigils.size()));
    }

    /**
     * Печать в гнездо index (Стол печатей, п. 4.68): занятое гнездо — замена, свободное — в конец ряда (ряд без
     * дыр). Активная печать остаётся прежней; у посоха без печатей активной становится новая.
     */
    public StaffData withSigilAt(int index, Sigil sigil, List<arcanum.staff.SigilMod> mods) {
        List<String> list = new ArrayList<>(sigils);
        String entry = arcanum.staff.logic.SigilMath.encode(sigil.id, mods);
        if (index >= 0 && index < list.size()) list.set(index, entry);
        else list.add(entry);
        int act = sigils.isEmpty() ? 0 : Math.floorMod(active, sigils.size());
        return new StaffData(shaft, cap, core, ether, list, act, reserve, slots);
    }

    /** Вынуть печать из гнезда index; печати правее сдвигаются, активная остаётся той же (или соседней, если вынули её). */
    public StaffData withoutAt(int index) {
        if (index < 0 || index >= sigils.size()) return this;
        List<String> list = new ArrayList<>(sigils);
        list.remove(index);
        int act = arcanum.staff.logic.SigilMath.activeAfterRemove(Math.floorMod(active, sigils.size()), index, list.size());
        return new StaffData(shaft, cap, core, ether, list, act, reserve, slots);
    }

    /** Печать в гнезде index (null — гнездо пустое). */
    public Sigil sigilAt(int index) {
        return index >= 0 && index < sigils.size() ? Sigil.byId(arcanum.staff.logic.SigilMath.sigilOf(sigils.get(index))) : null;
    }

    /** Такая печать уже стоит в другом гнезде (не в index). */
    public boolean hasSigilElsewhere(Sigil sigil, int index) {
        for (int i = 0; i < sigils.size(); i++) {
            if (i != index && arcanum.staff.logic.SigilMath.sigilOf(sigils.get(i)).equals(sigil.id)) return true;
        }
        return false;
    }

    public int activeIndex() {
        return sigils.isEmpty() ? -1 : Math.floorMod(active, sigils.size());
    }
}
