package arcanum.staff.logic;

import arcanum.staff.SigilMod;

import java.util.ArrayList;
import java.util.List;

/** Модификаторы печатей (8.3): совместимость, слоты и итоговые множители. Без классов Minecraft. */
public final class SigilMath {
    private SigilMath() {}

    /** Слотов модификаторов у посоха: 2 + бонус навершия (8.3). */
    public static final int BASE_SLOTS = 2;
    /** Больше этого на одну печать кузня не ставит (2 + лучший бонус навершия). */
    public static final int MAX_MODS = 3;
    /** Эфир ауры за один модификатор в кузне. */
    public static final float FORGE_ETHER = 20f;

    public static int slots(int capBonus) {
        return BASE_SLOTS + Math.max(0, capBonus);
    }

    public enum Refusal { NONE, FULL, NOT_FOR_SIGIL, STACK, INCOMPATIBLE }

    /** Можно ли добавить модификатор к печати с уже стоящими: место, применимость, предел повторов, Удача ↔ Шёлк. */
    public static Refusal check(List<SigilMod> current, SigilMod mod, String sigil) {
        if (current.size() >= MAX_MODS) return Refusal.FULL;
        if (!mod.appliesTo(sigil)) return Refusal.NOT_FOR_SIGIL;
        int same = 0;
        for (SigilMod m : current) if (m == mod) same++;
        if (same >= mod.maxStack) return Refusal.STACK;
        if ((mod == SigilMod.LUCK && current.contains(SigilMod.SILK_TOUCH))
                || (mod == SigilMod.SILK_TOUCH && current.contains(SigilMod.LUCK))) return Refusal.INCOMPATIBLE;
        return Refusal.NONE;
    }

    /** Действуют только первые модификаторы — сколько слотов у посоха. */
    public static List<SigilMod> active(List<SigilMod> mods, int slots) {
        return mods.size() <= slots ? mods : new ArrayList<>(mods.subList(0, Math.max(0, slots)));
    }

    public static double costFactor(List<SigilMod> mods) {
        double f = 1;
        for (SigilMod m : mods) f *= m.costFactor;
        return f;
    }

    public static double powerFactor(List<SigilMod> mods) {
        double f = 1;
        for (SigilMod m : mods) f *= m.powerFactor;
        return f;
    }

    /**
     * Какая печать активна после того, как из ряда вынули гнездо removed (Стол печатей, п. 4.68): та же, что была
     * (её номер сдвигается, если вынули левее); если вынули саму активную — та, что встала на её место, или последняя.
     */
    public static int activeAfterRemove(int active, int removed, int newSize) {
        if (newSize <= 0) return 0;
        if (removed < active) return active - 1;
        return Math.min(active, newSize - 1);
    }

    /** Запись печати в посохе: «spark» или «spark|power,widen» — список строк посоха остаётся прежним. */
    public static String encode(String sigil, List<SigilMod> mods) {
        if (mods.isEmpty()) return sigil;
        StringBuilder b = new StringBuilder(sigil).append('|');
        for (int i = 0; i < mods.size(); i++) {
            if (i > 0) b.append(',');
            b.append(mods.get(i).id);
        }
        return b.toString();
    }

    public static String sigilOf(String entry) {
        int i = entry.indexOf('|');
        return i < 0 ? entry : entry.substring(0, i);
    }

    public static List<SigilMod> modsOf(String entry) {
        int i = entry.indexOf('|');
        List<SigilMod> out = new ArrayList<>();
        if (i < 0) return out;
        for (String id : entry.substring(i + 1).split(",")) {
            SigilMod m = SigilMod.byId(id);
            if (m != null) out.add(m);
        }
        return out;
    }
}
