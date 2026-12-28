package com.sa4c.sarex;

/** A list of editable values shown by the value editor screen. */
public interface Values {
    int size();
    String label(int i);
    String value(int i);
    boolean editable(int i);
    void set(int i, String text);
    byte[] bytes();
}
