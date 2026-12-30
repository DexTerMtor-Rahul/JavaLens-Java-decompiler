package com.javalens.vfs;

import java.nio.charset.StandardCharsets;

/** Reads the class name from class-file bytes by walking the constant pool, without ASM. */
public final class ClassNames {
    private ClassNames() {
    }

    public static boolean isClassFile(byte[] header) {
        return header.length >= 4 && (header[0] & 0xFF) == 0xCA && (header[1] & 0xFF) == 0xFE
                && (header[2] & 0xFF) == 0xBA && (header[3] & 0xFF) == 0xBE;
    }

    /** Internal name of the class (e.g. {@code com/acme/Foo}), or null when the bytes are malformed. */
    public static String internalName(byte[] b) {
        try {
            if (!isClassFile(b)) {
                return null;
            }
            int count = u2(b, 8);
            int[] offsets = new int[count];
            int p = 10;
            for (int i = 1; i < count; i++) {
                offsets[i] = p;
                int tag = b[p] & 0xFF;
                switch (tag) {
                    case 1 -> p += 3 + u2(b, p + 1);
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> p += 5;
                    case 5, 6 -> {
                        p += 9;
                        i++;
                    }
                    case 7, 8, 16, 19, 20 -> p += 3;
                    case 15 -> p += 4;
                    default -> {
                        return null;
                    }
                }
            }
            int thisClass = u2(b, p + 2);
            int nameIndex = u2(b, offsets[thisClass] + 1);
            int utf = offsets[nameIndex];
            int len = u2(b, utf + 1);
            return new String(b, utf + 3, len, StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Major class-file version (e.g. 65 for Java 21), or -1. */
    public static int majorVersion(byte[] b) {
        return isClassFile(b) && b.length >= 8 ? u2(b, 6) : -1;
    }

    /** Java release for a class-file major version: 45→1, 52→8, 65→21. */
    public static int javaRelease(int major) {
        return major >= 49 ? major - 44 : (major >= 45 ? 1 : -1);
    }

    private static int u2(byte[] b, int i) {
        return (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
    }
}
