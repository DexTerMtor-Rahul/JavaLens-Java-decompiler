package com.javalens.engine.bytecode;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.SimpleVerifier;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Computes the local-variable and operand-stack state before every instruction of a method,
 * for the bytecode view's frame inspector ("Locals: this, request, total · Stack: BigDecimal").
 */
public final class FrameInspector {

    /** One instruction with its source line and the frame before it. */
    public record InsnFrame(int index, String text, int line, List<String> locals, List<String> stack) {
    }

    /** A method's instructions and frames. */
    public record MethodFrames(String name, String desc, int maxStack, int maxLocals, List<InsnFrame> insns) {
    }

    private FrameInspector() {
    }

    public static List<MethodFrames> analyze(byte[] classBytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(classBytes).accept(cn, ClassReader.SKIP_FRAMES);
        List<MethodFrames> out = new ArrayList<>();
        for (MethodNode mn : cn.methods) {
            out.add(analyze(cn.name, mn));
        }
        return out;
    }

    public static MethodFrames analyze(byte[] classBytes, String methodName, String desc) {
        ClassNode cn = new ClassNode();
        new ClassReader(classBytes).accept(cn, ClassReader.SKIP_FRAMES);
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals(methodName) && (desc == null || mn.desc.equals(desc))) {
                return analyze(cn.name, mn);
            }
        }
        return null;
    }

    static MethodFrames analyze(String owner, MethodNode mn) {
        Frame<BasicValue>[] frames = frames(owner, mn);
        Textifier tx = new Textifier();
        TraceMethodVisitor tmv = new TraceMethodVisitor(tx);
        List<InsnFrame> insns = new ArrayList<>();
        int line = 0;
        for (int i = 0; i < mn.instructions.size(); i++) {
            AbstractInsnNode insn = mn.instructions.get(i);
            if (insn instanceof LineNumberNode ln) {
                line = ln.line;
            }
            insn.accept(tmv);
            StringWriter sw = new StringWriter();
            tx.print(new PrintWriter(sw));
            tx.getText().clear();
            String text = sw.toString().strip();
            if (insn.getOpcode() < 0 || text.isEmpty()) {
                continue;
            }
            List<String> locals = new ArrayList<>();
            List<String> stack = new ArrayList<>();
            Frame<BasicValue> f = frames == null ? null : frames[i];
            if (f != null) {
                for (int l = 0; l < f.getLocals(); l++) {
                    BasicValue v = f.getLocal(l);
                    if (v != null && v != BasicValue.UNINITIALIZED_VALUE && v.getType() != null) {
                        locals.add(localName(mn, l, i, v));
                    }
                }
                for (int s = 0; s < f.getStackSize(); s++) {
                    stack.add(typeName(f.getStack(s)));
                }
            }
            insns.add(new InsnFrame(i, text, line, locals, stack));
        }
        return new MethodFrames(mn.name, mn.desc, mn.maxStack, mn.maxLocals, insns);
    }

    @SuppressWarnings("unchecked")
    private static Frame<BasicValue>[] frames(String owner, MethodNode mn) {
        if ((mn.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
            return null;
        }
        try {
            return new Analyzer<>(new OfflineVerifier()).analyze(owner, mn);
        } catch (AnalyzerException | RuntimeException e) {
            try {
                Interpreter<BasicValue> basic = new BasicInterpreter();
                return new Analyzer<>(basic).analyze(owner, mn);
            } catch (AnalyzerException | RuntimeException e2) {
                return null;
            }
        }
    }

    private static String localName(MethodNode mn, int slot, int insnIndex, BasicValue v) {
        if (mn.localVariables != null) {
            for (LocalVariableNode lv : mn.localVariables) {
                if (lv.index == slot && within(mn, lv.start, lv.end, insnIndex)) {
                    return lv.name;
                }
            }
        }
        return typeName(v) + "#" + slot;
    }

    private static boolean within(MethodNode mn, LabelNode start, LabelNode end, int idx) {
        return mn.instructions.indexOf(start) <= idx && idx < mn.instructions.indexOf(end);
    }

    static String typeName(BasicValue v) {
        Type t = v == null ? null : v.getType();
        if (t == null) {
            return "?";
        }
        if (t.getSort() == Type.OBJECT || t.getSort() == Type.ARRAY) {
            String n = t.getSort() == Type.ARRAY ? t.getElementType().getClassName() + "[]".repeat(t.getDimensions())
                    : t.getClassName();
            return n.substring(n.lastIndexOf('.') + 1);
        }
        return t.getClassName();
    }

    /** SimpleVerifier that never loads classes: unknown hierarchies merge to Object. */
    private static final class OfflineVerifier extends SimpleVerifier {
        OfflineVerifier() {
            super(ASM_API, null, null, null, false);
        }

        private static final int ASM_API = Opcodes.ASM9;

        @Override
        protected boolean isInterface(Type type) {
            return false;
        }

        @Override
        protected Type getSuperClass(Type type) {
            return type.getInternalName().equals("java/lang/Object") ? null : Type.getObjectType("java/lang/Object");
        }

        @Override
        protected boolean isAssignableFrom(Type type1, Type type2) {
            return type1.equals(type2) || type1.getInternalName().equals("java/lang/Object") || type2 == null
                    || type1.getSort() == Type.OBJECT && type2.getSort() == Type.OBJECT;
        }

        @Override
        protected Class<?> getClass(Type type) {
            throw new UnsupportedOperationException("offline");
        }
    }
}
