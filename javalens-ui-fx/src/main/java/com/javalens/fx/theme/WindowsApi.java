package com.javalens.fx.theme;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Calls into Windows. Java 21 has what is needed only as a preview, so it is used by reflection.
 * Handles, addresses and numbers are plain {@code long} and {@code int} values here.
 */
final class WindowsApi {
    private static final WindowsApi API = load();

    private final Object linker;
    private final Object global;
    private final Object anInt;
    private final Object aLong;
    private final Method find;
    private final Method library;
    private final Method describe;
    private final Method down;
    private final Method up;
    private final Method allocate;
    private final Method address;
    private final Method at;
    private final Method resize;
    private final Method get;
    private final Method set;
    private final Class<?> layout;
    private final Object noOptions;

    /** Null where there is no Windows or Java doesn't allow the calls. */
    static WindowsApi get() {
        return API;
    }

    private static WindowsApi load() {
        if (!System.getProperty("os.name", "").startsWith("Windows")) {
            return null;
        }
        try {
            return new WindowsApi();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private WindowsApi() throws ReflectiveOperationException {
        Class<?> linkerType = type("Linker");
        Class<?> arena = type("Arena");
        Class<?> lookup = type("SymbolLookup");
        Class<?> descriptor = type("FunctionDescriptor");
        Class<?> segment = type("MemorySegment");
        Class<?> value = type("ValueLayout");
        Class<?> intLayout = type("ValueLayout$OfInt");
        Class<?> option = type("Linker$Option");
        layout = type("MemoryLayout");
        global = arena.getMethod("global").invoke(null);
        linker = linkerType.getMethod("nativeLinker").invoke(null);
        anInt = value.getField("JAVA_INT").get(null);
        aLong = value.getField("JAVA_LONG").get(null);
        library = lookup.getMethod("libraryLookup", String.class, arena);
        find = lookup.getMethod("find", String.class);
        describe = descriptor.getMethod("of", layout, layout.arrayType());
        down = linkerType.getMethod("downcallHandle", segment, descriptor, option.arrayType());
        up = linkerType.getMethod("upcallStub", MethodHandle.class, descriptor, arena, option.arrayType());
        allocate = arena.getMethod("allocate", long.class, long.class);
        address = segment.getMethod("address");
        at = segment.getMethod("ofAddress", long.class);
        resize = segment.getMethod("reinterpret", long.class);
        get = segment.getMethod("get", intLayout, long.class);
        set = segment.getMethod("set", intLayout, long.class, int.class);
        noOptions = Array.newInstance(option, 0);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("java.lang.foreign." + name);
    }

    private Object describe(MethodType t) throws ReflectiveOperationException {
        Object arguments = Array.newInstance(layout, t.parameterCount());
        for (int i = 0; i < t.parameterCount(); i++) {
            Array.set(arguments, i, of(t.parameterType(i)));
        }
        return describe.invoke(null, of(t.returnType()), arguments);
    }

    private Object of(Class<?> number) {
        return number == long.class ? aLong : anInt;
    }

    /** A function of a system library, for example {@code IsZoomed} of {@code user32}. */
    MethodHandle function(String dll, String name, Class<?> result, Class<?>... arguments) throws ReflectiveOperationException {
        Object symbols = library.invoke(null, dll, global);
        Object code = ((Optional<?>) find.invoke(symbols, name)).orElseThrow(() -> new NoSuchMethodException(name));
        return (MethodHandle) down.invoke(linker, code, describe(MethodType.methodType(result, arguments)), noOptions);
    }

    /** The address under which Windows can call a method. It must not throw: that would end the program. */
    long callback(MethodHandle method) throws ReflectiveOperationException {
        return (long) address.invoke(up.invoke(linker, method, describe(method.type()), global, noOptions));
    }

    /** Memory that is never given back. */
    long allocate(int bytes) throws ReflectiveOperationException {
        return (long) address.invoke(allocate.invoke(global, (long) bytes, 8L));
    }

    int readInt(long from) throws ReflectiveOperationException {
        return (int) get.invoke(resize.invoke(at.invoke(null, from), 4L), anInt, 0L);
    }

    void writeInt(long to, int value) throws ReflectiveOperationException {
        set.invoke(resize.invoke(at.invoke(null, to), 4L), anInt, 0L, value);
    }
}
