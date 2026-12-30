package com.javalens.search;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the CONSTANT_Utf8 entries of a .class file's constant pool.
 *
 * <p>Every class name, method name, field name, descriptor, annotation, string
 * literal and (if compiled with -g) local variable name is stored there. Parsing
 * it takes microseconds, compared with milliseconds to decompile, so it works
 * as a very cheap pre-filter: if a term is not in the constant pool, it cannot
 * be a symbol or string literal in that class, and the class can be skipped.
 */
public final class ConstantPoolScanner {

    private ConstantPoolScanner() {
    }

    /**
     * Returns all UTF-8 constants joined by '\n'. Entries containing '/' are added
     * twice: as-is and with '/' replaced by '.', so both "com/acme/Foo" and
     * "com.acme.Foo" are found. Returns null if the bytes are not a valid class file.
     */
    public static String symbolText(byte[] classBytes) {
        List<String> entries = utf8Entries(classBytes);
        if (entries == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(classBytes.length);
        for (String s : entries) {
            sb.append(s).append('\n');
            if (s.indexOf('/') >= 0) {
                sb.append(s.replace('/', '.')).append('\n');
            }
        }
        return sb.toString();
    }

    /** All CONSTANT_Utf8 values, or null if the bytes are not a parseable class file. */
    public static List<String> utf8Entries(byte[] b) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(b))) {
            if (in.readInt() != 0xCAFEBABE) {
                return null;
            }
            in.readUnsignedShort(); // minor_version
            in.readUnsignedShort(); // major_version
            int count = in.readUnsignedShort();
            List<String> out = new ArrayList<>(count / 2);
            for (int i = 1; i < count; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1:  // Utf8 (u2 length + modified UTF-8, exactly what readUTF expects)
                        out.add(in.readUTF());
                        break;
                    case 7:  // Class
                    case 8:  // String
                    case 16: // MethodType
                    case 19: // Module
                    case 20: // Package
                        skip(in, 2);
                        break;
                    case 15: // MethodHandle
                        skip(in, 3);
                        break;
                    case 3:  // Integer
                    case 4:  // Float
                    case 9:  // Fieldref
                    case 10: // Methodref
                    case 11: // InterfaceMethodref
                    case 12: // NameAndType
                    case 17: // Dynamic
                    case 18: // InvokeDynamic
                        skip(in, 4);
                        break;
                    case 5:  // Long   (takes two constant pool slots)
                    case 6:  // Double (takes two constant pool slots)
                        skip(in, 8);
                        i++;
                        break;
                    default:
                        return null; // corrupt or unknown future tag
                }
            }
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    private static void skip(DataInputStream in, int n) throws IOException {
        if (in.skipBytes(n) != n) {
            throw new EOFException();
        }
    }
}
