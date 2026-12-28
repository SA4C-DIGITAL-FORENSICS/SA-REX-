package com.sa4c.sarex;

import java.util.Arrays;

/** Byte search, splice and hex conversion for the hex editor. */
public final class Bytes {
    public static int find(byte[] data, byte[] what, int from) {
        if (what.length == 0) return -1;
        for (int i = Math.max(from, 0); i <= data.length - what.length; i++) {
            int j = 0;
            while (j < what.length && data[i + j] == what[j]) j++;
            if (j == what.length) return i;
        }
        return -1;
    }

    public static byte[] splice(byte[] data, int start, int end, byte[] part) {
        byte[] out = Arrays.copyOf(data, data.length - (end - start) + part.length);
        System.arraycopy(part, 0, out, start, part.length);
        System.arraycopy(data, end, out, start + part.length, data.length - end);
        return out;
    }

    public static byte[] parse(String hex) {
        String digits = hex.replaceAll("\\s", "");
        if (digits.length() % 2 != 0 || !digits.matches("[0-9a-fA-F]*"))
            throw new IllegalArgumentException("ভুল hex: প্রতি byte-এ দুটি অক্ষর (0-9, A-F)");
        byte[] out = new byte[digits.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(digits.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
