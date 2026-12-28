package com.sa4c.sarex;

/** A list of editable values shown by the value editor screen. */
public interface Values {
    int size();
    String label(int i);
    String value(int i);
    boolean editable(int i);
    void set(int i, String text);
    byte[] bytes();
    default boolean removable(int i) { return false; }
    default void remove(int i) { }
    default String[] flags() { return new String[0]; }
    default void addFlag(String name) { }
    default void removeElement(int i) { }
    default void addCustom(String tag, String name, String value) { }
}
