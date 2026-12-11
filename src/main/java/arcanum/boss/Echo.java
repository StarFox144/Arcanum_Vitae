package arcanum.boss;

/**
 * Эхо прошлого босса (19.4, фаза 3 Ткача Миров): ослабленная копия без дропа, наград и записей журнала.
 * Исчезает вместе с Ткачом.
 */
public interface Echo {
    boolean echo();

    void setEcho(boolean echo);
}
