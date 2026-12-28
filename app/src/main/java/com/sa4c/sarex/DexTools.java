package com.sa4c.sarex;

import com.googlecode.d2j.dex.Dex2jar;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.Adler32;

public final class DexTools {
    /** Rewrites the header's file size, SHA-1 and checksum. It cannot repair damaged code. */
    public static byte[] repair(byte[] input) throws NoSuchAlgorithmException {
        if (input.length < 112 || input[0] != 'd' || input[1] != 'e' || input[2] != 'x')
            throw new IllegalArgumentException("এটি DEX ফাইল নয়");
        byte[] dex = input.clone();
        ByteBuffer header = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(32, dex.length);
        MessageDigest sha = MessageDigest.getInstance("SHA-1");
        sha.update(dex, 32, dex.length - 32);
        System.arraycopy(sha.digest(), 0, dex, 12, 20);
        Adler32 adler = new Adler32();
        adler.update(dex, 12, dex.length - 12);
        header.putInt(8, (int) adler.getValue());
        return dex;
    }

    public static void toJar(byte[] dex, File jar) throws IOException {
        Dex2jar.from(dex).skipDebug(false).to(jar.toPath());
        if (!jar.isFile() || Files.size(jar.toPath()) == 0) throw new IOException("JAR তৈরি হয়নি");
    }
}
