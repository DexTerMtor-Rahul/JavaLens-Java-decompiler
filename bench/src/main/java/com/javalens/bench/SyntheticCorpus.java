package com.javalens.bench;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates a jar of realistic-looking classes (packages, inheritance, fields, methods with
 * calls, field accesses, string constants and line numbers) to benchmark the indexer at scale.
 */
public final class SyntheticCorpus {
    private static final String[] WORDS = {"order", "customer", "invoice", "payment", "account", "ledger", "price",
            "product", "shipment", "address", "user", "session", "report", "audit", "batch", "event", "message", "queue",
            "cache", "config", "token", "rule", "policy", "quote", "tax", "rate", "currency", "branch", "loan", "deposit"};
    private static final String[] VERBS = {"get", "set", "find", "create", "update", "delete", "validate", "compute",
            "load", "save", "process", "handle", "build", "parse", "render", "apply", "check", "resolve", "place", "cancel"};

    private SyntheticCorpus() {
    }

    public static Path generate(Path jar, int classes, long seed) throws IOException {
        if (Files.exists(jar)) {
            return jar;
        }
        Files.createDirectories(jar.toAbsolutePath().getParent());
        Random r = new Random(seed);
        Path tmp = jar.resolveSibling(jar.getFileName() + ".tmp");
        try (OutputStream os = Files.newOutputStream(tmp);
             ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(os, 1 << 16))) {
            for (int i = 0; i < classes; i++) {
                String name = className(i);
                zos.putNextEntry(new ZipEntry(name + ".class"));
                zos.write(classBytes(i, classes, r));
                zos.closeEntry();
            }
        }
        Files.move(tmp, jar);
        return jar;
    }

    static String className(int i) {
        String pkg = "com/acme/" + WORDS[i % WORDS.length] + "/" + WORDS[(i / WORDS.length) % WORDS.length] + "/p" + (i % 97);
        String simple = cap(WORDS[(i * 7) % WORDS.length]) + cap(WORDS[(i * 13) % WORDS.length])
                + (i % 3 == 0 ? "Service" : i % 3 == 1 ? "Repository" : "Handler") + i;
        return pkg + "/" + simple;
    }

    static String methodName(int i, int m) {
        return VERBS[(i + m * 5) % VERBS.length] + cap(WORDS[(i * 3 + m) % WORDS.length]) + cap(WORDS[(i + m * 11) % WORDS.length]);
    }

    private static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static byte[] classBytes(int i, int total, Random r) {
        String name = className(i);
        String sup = i % 5 == 0 && i > 0 ? className(i - 1) : "java/lang/Object";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, sup, i % 4 == 0 ? new String[]{"java/io/Serializable"} : null);
        cw.visitSource(name.substring(name.lastIndexOf('/') + 1) + ".java", null);
        for (int f = 0; f < 4; f++) {
            cw.visitField(Opcodes.ACC_PRIVATE, WORDS[(i + f) % WORDS.length] + f, "Ljava/lang/String;", null, null).visitEnd();
        }
        MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, sup, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        int line = 10;
        for (int m = 0; m < 8; m++) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName(i, m), "(Ljava/lang/String;)Ljava/lang/String;", null, null);
            mv.visitCode();
            for (int c = 0; c < 3; c++) {
                Label l = new Label();
                mv.visitLabel(l);
                mv.visitLineNumber(line++, l);
                int target = r.nextInt(total);
                mv.visitTypeInsn(Opcodes.NEW, className(target));
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, className(target), "<init>", "()V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, className(target), methodName(target, r.nextInt(8)),
                        "(Ljava/lang/String;)Ljava/lang/String;", false);
                mv.visitVarInsn(Opcodes.ASTORE, 1);
            }
            Label l = new Label();
            mv.visitLabel(l);
            mv.visitLineNumber(line++, l);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, name, WORDS[i % WORDS.length] + "0", "Ljava/lang/String;");
            mv.visitInsn(Opcodes.POP);
            if (m % 3 == 0) {
                mv.visitLdcInsn(WORDS[(i + m) % WORDS.length] + " " + VERBS[m % VERBS.length] + " failed for id %s (" + i + ")");
                mv.visitInsn(Opcodes.POP);
            }
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            line += 2;
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
