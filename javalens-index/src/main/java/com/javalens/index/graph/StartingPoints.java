package com.javalens.index.graph;

import com.javalens.index.Flags;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.ConfigRefs;

import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Recognises the methods that a program begins with, or that a container or Java itself calls. */
final class StartingPoints {
    /** @param why what it was recognised by, for example {@code @GetMapping} or {@code web.xml}; null when there is nothing to say */
    record Reason(StartKind kind, String why) {
    }

    private static final List<String> SERVLET = List.of("service", "doGet", "doPost", "doPut", "doDelete", "doHead", "doOptions", "doTrace", "init", "destroy");
    private static final List<String> LISTENER = List.of("contextInitialized", "contextDestroyed", "sessionCreated", "sessionDestroyed", "requestInitialized", "requestDestroyed",
            "attributeAdded", "attributeRemoved", "attributeReplaced", "valueBound", "valueUnbound", "sessionDidActivate", "sessionWillPassivate");
    /** Method name → the types whose sub types have it called from outside. */
    private static final Map<String, Known> BY_NAME = new HashMap<>();
    /** Annotation of a method → what calls it. */
    private static final Map<String, StartKind> METHOD_NOTES = new LinkedHashMap<>();
    /** Annotation of a class → what calls its public methods when nobody else does. */
    private static final Map<String, StartKind> CLASS_NOTES = new LinkedHashMap<>();
    private static final Set<String> BEANS = Set.of("javax/ejb/SessionBean", "javax/ejb/EntityBean", "javax/ejb/MessageDrivenBean", "jakarta/ejb/SessionBean", "jakarta/ejb/EntityBean",
            "jakarta/ejb/MessageDrivenBean", "javax/ejb/EJBObject", "javax/ejb/EJBLocalObject");
    private static final Set<String> OF_OBJECT = Set.of("toString()", "hashCode()", "equals(Ljava/lang/Object;)", "finalize()", "clone()", "compareTo(Ljava/lang/Object;)");

    private record Known(StartKind kind, List<String> types) {
    }

    static {
        List<String> servlet = both("servlet/Servlet", "servlet/GenericServlet", "servlet/http/HttpServlet");
        SERVLET.forEach(n -> BY_NAME.put(n, new Known(StartKind.WEB, servlet)));
        BY_NAME.put("doFilter", new Known(StartKind.WEB, both("servlet/Filter")));
        List<String> listeners = both("servlet/ServletContextListener", "servlet/ServletRequestListener", "servlet/ServletContextAttributeListener", "servlet/ServletRequestAttributeListener",
                "servlet/http/HttpSessionListener", "servlet/http/HttpSessionAttributeListener", "servlet/http/HttpSessionBindingListener", "servlet/http/HttpSessionActivationListener");
        LISTENER.forEach(n -> BY_NAME.put(n, new Known(StartKind.WEB, listeners)));
        BY_NAME.put("onMessage", new Known(StartKind.CONTAINER, both("jms/MessageListener")));
        BY_NAME.put("ejbTimeout", new Known(StartKind.CONTAINER, both("ejb/TimedObject")));
        for (String n : List.of("ejbCreate", "ejbRemove", "ejbActivate", "ejbPassivate", "ejbLoad", "ejbStore")) {
            BY_NAME.put(n, new Known(StartKind.CONTAINER, List.of("javax/ejb/SessionBean", "javax/ejb/EntityBean", "javax/ejb/MessageDrivenBean")));
        }
        for (String n : List.of("GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH", "Path")) {
            both("ws/rs/" + n).forEach(a -> METHOD_NOTES.put(a, StartKind.WEB));
        }
        for (String n : List.of("RequestMapping", "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "ExceptionHandler")) {
            METHOD_NOTES.put("org/springframework/web/bind/annotation/" + n, StartKind.WEB);
        }
        both("jws/WebMethod").forEach(a -> METHOD_NOTES.put(a, StartKind.WEB));
        for (String n : List.of("ejb/Schedule", "ejb/Schedules", "ejb/Timeout", "annotation/PostConstruct", "annotation/PreDestroy", "enterprise/event/Observes")) {
            both(n).forEach(a -> METHOD_NOTES.put(a, StartKind.CONTAINER));
        }
        for (String n : List.of("org/springframework/scheduling/annotation/Scheduled", "org/springframework/context/event/EventListener", "org/springframework/context/annotation/Bean",
                "org/springframework/jms/annotation/JmsListener", "org/springframework/kafka/annotation/KafkaListener", "org/springframework/amqp/rabbit/annotation/RabbitListener")) {
            METHOD_NOTES.put(n, StartKind.CONTAINER);
        }
        both("jws/WebService", "ws/rs/Path").forEach(a -> CLASS_NOTES.put(a, StartKind.WEB));
        for (String n : List.of("ejb/Stateless", "ejb/Stateful", "ejb/Singleton", "ejb/MessageDriven")) {
            both(n).forEach(a -> CLASS_NOTES.put(a, StartKind.CONTAINER));
        }
    }

    private final CallGraph graph;
    private final WorkspaceIndex index;
    /** Methods and types with an annotation that says who calls them. */
    private final Map<Integer, Reason> notes = new HashMap<>();
    /** Class → the configuration file that names it. */
    private final Map<String, String> configured = new HashMap<>();
    /** Methods of types of the JDK, as name and parameters; "?" for a type that isn't there. */
    private final Map<String, Set<String>> ofJava = new ConcurrentHashMap<>();

    StartingPoints(CallGraph graph) {
        this.graph = graph;
        index = graph.index();
        METHOD_NOTES.forEach(this::note);
        CLASS_NOTES.forEach(this::note);
        index.archives().parallelStream().forEach(a -> ConfigRefs.table(a.segment())); // the first time, all their text is looked through
        for (IndexedArchive a : index.archives()) {
            for (ConfigRefs.Ref r : ConfigRefs.table(a.segment()).all()) {
                if (r.target() == ConfigRefs.Target.CLASS) {
                    configured.putIfAbsent(r.internalName(), r.fileName());
                }
            }
        }
    }

    private static List<String> both(String... names) {
        return Arrays.stream(names).flatMap(n -> java.util.stream.Stream.of("javax/" + n, "jakarta/" + n)).toList();
    }

    private void note(String annotation, StartKind kind) {
        graph.annotated(annotation, node -> notes.putIfAbsent(node, new Reason(kind, "@" + Signatures.simpleTypeName(annotation))));
    }

    /** Whether a chain begins here although code calls it too, as with {@code doPost}; null when it doesn't. */
    Reason always(int node, Sym s) {
        if (s.kind() != SymbolKind.METHOD) {
            return null;
        }
        Reason noted = notes.get(node);
        if (noted != null) {
            return noted;
        }
        String name = s.name();
        if (name.equals("main")) {
            return "([Ljava/lang/String;)V".equals(s.desc()) && Flags.has(s.flags(), Flags.STATIC) && Flags.has(s.flags(), Flags.PUBLIC) ? new Reason(StartKind.MAIN, null) : null;
        }
        Known known = BY_NAME.get(name);
        if (known == null || !Flags.has(s.flags(), Flags.PUBLIC) && !Flags.has(s.flags(), Flags.PROTECTED) || Flags.has(s.flags(), Flags.STATIC)) {
            return null;
        }
        for (String above : index.allSupertypes(s.owner())) {
            if (known.types().contains(above)) {
                return new Reason(known.kind(), Signatures.simpleTypeName(above));
            }
        }
        return null;
    }

    /**
     * Why something begins here that nobody calls.
     *
     * @param library a caller in a library that was not followed, or null
     */
    Reason uncalled(int node, Sym s, Sym library) {
        if (s.kind().isType()) {
            return new Reason(StartKind.LOADING, null);
        }
        Reason known = always(node, s);
        if (known != null) {
            return known;
        }
        Sym type = s.enclosingType();
        boolean open = Flags.has(s.flags(), Flags.PUBLIC) || type != null && type.kind() == SymbolKind.INTERFACE;
        if (type != null && open) {
            Reason noted = notes.get(graph.typeOf(graph.classOf(node)));
            if (noted != null && s.kind() == SymbolKind.METHOD) {
                return noted;
            }
            for (String above : index.allSupertypes(s.owner())) {
                if (BEANS.contains(above)) {
                    return new Reason(StartKind.CONTAINER, Signatures.simpleTypeName(above));
                }
            }
            String file = configured.get(s.owner());
            if (file != null) {
                return new Reason(file.equals("ejb-jar.xml") ? StartKind.CONTAINER : StartKind.CONFIG, file);
            }
        }
        if (library != null) {
            return new Reason(StartKind.OUTSIDE, Signatures.simpleTypeName(library.owner()) + " in " + library.archive().name());
        }
        String outside = overridden(s);
        return outside != null ? new Reason(StartKind.OUTSIDE, Signatures.simpleTypeName(outside)) : new Reason(StartKind.NONE, null);
    }

    /** The type outside of the open archives that declares, or can declare, what a method overrides; null when there is none. */
    String overridden(Sym s) {
        if (s.kind() != SymbolKind.METHOD || Flags.has(s.flags(), Flags.STATIC) || !Flags.has(s.flags(), Flags.PUBLIC) && !Flags.has(s.flags(), Flags.PROTECTED)) {
            return null;
        }
        String what = s.name() + s.desc().substring(0, s.desc().indexOf(')') + 1);
        String maybe = null;
        for (String above : index.allSupertypes(s.owner())) {
            if (above.equals("java/lang/Object") || graph.typeOf(graph.classNamed(above)) >= 0) {
                continue;
            }
            Set<String> methods = ofJava.computeIfAbsent(above, StartingPoints::methods);
            if (methods.contains(what)) {
                return above;
            }
            if (methods.contains("?") && maybe == null) {
                maybe = above; // a library that isn't open: it can't be looked at
            }
        }
        return maybe != null ? maybe : OF_OBJECT.contains(what) ? "java/lang/Object" : null;
    }

    private static Set<String> methods(String type) {
        try {
            Set<String> out = new HashSet<>();
            for (Class<?> c = Class.forName(type.replace('/', '.'), false, ClassLoader.getPlatformClassLoader()); c != null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    out.add(described(m));
                }
                for (Method m : c.getMethods()) {
                    out.add(described(m));
                }
            }
            return out;
        } catch (ClassNotFoundException | LinkageError e) {
            return Set.of("?");
        }
    }

    private static String described(Method m) {
        String d = MethodType.methodType(void.class, m.getParameterTypes()).toMethodDescriptorString();
        return m.getName() + d.substring(0, d.indexOf(')') + 1);
    }
}
