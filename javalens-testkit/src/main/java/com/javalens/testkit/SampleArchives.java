package com.javalens.testkit;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds small but realistic sample archives for tests and demos. The classes mirror the
 * {@code com.acme.order} example used in the UI mockups, so the running app can be compared
 * against them directly.
 *
 * <p>Run {@code ./gradlew :javalens-testkit:run --args=<outDir>} to write the samples to disk.
 */
public final class SampleArchives {

    private SampleArchives() {
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length > 0 ? args[0] : "build/samples");
        Files.createDirectories(out);
        Path ear = writeOrderServiceEar(out.resolve("order-service.ear"));
        Path boot = writeSpringBootJar(out.resolve("order-boot.jar"));
        System.out.println("Wrote " + ear.toAbsolutePath());
        System.out.println("Wrote " + boot.toAbsolutePath());
    }

    // ------------------------------------------------------------------ sources

    /** Annotation and framework stubs, packed as a library jar. */
    static Map<String, String> stubSources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("jakarta/transaction/Transactional.java", """
                package jakarta.transaction;
                import java.lang.annotation.*;
                @Retention(RetentionPolicy.RUNTIME)
                @Target({ElementType.TYPE, ElementType.METHOD})
                public @interface Transactional {
                }
                """);
        m.put("org/springframework/stereotype/Service.java", """
                package org.springframework.stereotype;
                import java.lang.annotation.*;
                @Retention(RetentionPolicy.RUNTIME)
                @Target(ElementType.TYPE)
                public @interface Service {
                    String value() default "";
                }
                """);
        m.put("org/springframework/web/bind/annotation/RestController.java", """
                package org.springframework.web.bind.annotation;
                import java.lang.annotation.*;
                @Retention(RetentionPolicy.RUNTIME)
                @Target(ElementType.TYPE)
                public @interface RestController {
                }
                """);
        m.put("org/springframework/http/ResponseEntity.java", """
                package org.springframework.http;
                public class ResponseEntity<T> {
                    private final T body;
                    private ResponseEntity(T body) { this.body = body; }
                    public static <T> ResponseEntity<T> ok(T body) { return new ResponseEntity<>(body); }
                    public T getBody() { return body; }
                }
                """);
        return m;
    }

    static Map<String, String> modelSources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("com/acme/order/model/OrderStatus.java", """
                package com.acme.order.model;
                public enum OrderStatus { NEW, PRICED, SHIPPED, CANCELLED }
                """);
        m.put("com/acme/order/model/OrderItem.java", """
                package com.acme.order.model;
                import java.math.BigDecimal;
                public record OrderItem(String sku, int quantity, BigDecimal unitPrice) {
                    public BigDecimal lineTotal() {
                        return unitPrice.multiply(BigDecimal.valueOf(quantity));
                    }
                }
                """);
        m.put("com/acme/order/model/OrderRequest.java", """
                package com.acme.order.model;
                import java.util.List;
                public record OrderRequest(long customerId, List<OrderItem> items) {
                }
                """);
        m.put("com/acme/order/model/Order.java", """
                package com.acme.order.model;
                import java.math.BigDecimal;
                public class Order {
                    private final long customerId;
                    private final BigDecimal total;
                    private OrderStatus status;
                    public Order(long customerId, BigDecimal total, OrderStatus status) {
                        this.customerId = customerId;
                        this.total = total;
                        this.status = status;
                    }
                    public long getCustomerId() { return customerId; }
                    public BigDecimal getTotal() { return total; }
                    public OrderStatus getStatus() { return status; }
                    public void setStatus(OrderStatus status) { this.status = status; }
                }
                """);
        return m;
    }

    static Map<String, String> webSources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("com/acme/order/service/OrderRepository.java", """
                package com.acme.order.service;
                import com.acme.order.model.Order;
                public interface OrderRepository {
                    Order save(Order order);
                    Order findById(long id);
                }
                """);
        m.put("com/acme/order/service/PricingEngine.java", """
                package com.acme.order.service;
                import com.acme.order.model.OrderItem;
                import java.math.BigDecimal;
                import java.util.List;
                public class PricingEngine {
                    private static final BigDecimal DISCOUNT_THRESHOLD = new BigDecimal("1000");
                    public BigDecimal priceOf(List<OrderItem> items) {
                        BigDecimal total = BigDecimal.ZERO;
                        for (OrderItem item : items) {
                            total = total.add(item.lineTotal());
                        }
                        if (total.compareTo(DISCOUNT_THRESHOLD) > 0) {
                            total = total.multiply(new BigDecimal("0.95"));
                        }
                        return total;
                    }
                }
                """);
        m.put("com/acme/order/service/OrderService.java", """
                package com.acme.order.service;

                import com.acme.order.model.Order;
                import com.acme.order.model.OrderRequest;
                import com.acme.order.model.OrderStatus;
                import jakarta.transaction.Transactional;
                import java.math.BigDecimal;
                import org.springframework.stereotype.Service;

                @Service
                public class OrderService {
                    private final OrderRepository repository;
                    private final PricingEngine pricing;

                    public OrderService(OrderRepository repository, PricingEngine pricing) {
                        this.repository = repository;
                        this.pricing = pricing;
                    }

                    @Transactional
                    public Order placeOrder(OrderRequest request) {
                        validate(request);
                        BigDecimal total = pricing.priceOf(request.items());
                        Order order = new Order(request.customerId(), total, OrderStatus.NEW);
                        return repository.save(order);
                    }

                    void validate(OrderRequest request) {
                        if (request.items().isEmpty()) {
                            throw new IllegalArgumentException("Order has no items");
                        }
                    }
                }
                """);
        m.put("com/acme/order/api/PlaceOrderCommand.java", """
                package com.acme.order.api;
                import com.acme.order.model.OrderRequest;
                public final class PlaceOrderCommand {
                    private final OrderRequest request;
                    public PlaceOrderCommand(OrderRequest request) { this.request = request; }
                    public OrderRequest request() { return request; }
                }
                """);
        m.put("com/acme/order/api/OrderController.java", """
                package com.acme.order.api;

                import com.acme.order.model.Order;
                import com.acme.order.model.OrderRequest;
                import com.acme.order.service.OrderService;
                import java.util.logging.Logger;
                import org.springframework.http.ResponseEntity;
                import org.springframework.web.bind.annotation.RestController;

                @RestController
                public class OrderController {
                    private static final Logger LOG = Logger.getLogger("orders");
                    private final OrderService orderService;

                    public OrderController(OrderService orderService) {
                        this.orderService = orderService;
                    }

                    public Order create(OrderRequest request) {
                        Order order = orderService.placeOrder(request);
                        LOG.info("created order for " + request.customerId());
                        return order;
                    }

                    public ResponseEntity<Order> handle(PlaceOrderCommand command) {
                        OrderRequest retry = command.request();
                        try {
                            return ResponseEntity.ok(create(retry));
                        } catch (RuntimeException e) {
                            LOG.warning(String.format("placeOrder failed for customer %s", retry.customerId()));
                            return ResponseEntity.ok(orderService.placeOrder(retry));
                        }
                    }
                }
                """);
        m.put("com/acme/order/batch/BatchImportJob.java", """
                package com.acme.order.batch;
                import com.acme.order.model.OrderRequest;
                import com.acme.order.service.OrderService;
                import java.util.List;
                public class BatchImportJob implements Runnable {
                    private final OrderService orderService;
                    private final List<OrderRequest> pending;
                    public BatchImportJob(OrderService orderService, List<OrderRequest> pending) {
                        this.orderService = orderService;
                        this.pending = pending;
                    }
                    @Override
                    public void run() {
                        pending.forEach(r -> orderService.placeOrder(r));
                    }
                }
                """);
        return m;
    }

    static Map<String, String> ejbSources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("com/acme/order/ejb/OrderFacadeBean.java", """
                package com.acme.order.ejb;
                import com.acme.order.model.Order;
                import com.acme.order.model.OrderRequest;
                import com.acme.order.service.OrderService;
                public class OrderFacadeBean {
                    private OrderService delegate;
                    public void setDelegate(OrderService delegate) { this.delegate = delegate; }
                    public Order placeOrder(OrderRequest request) {
                        return delegate.placeOrder(request);
                    }
                }
                """);
        return m;
    }

    static Map<String, String> clientSources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("com/acme/order/client/OrderGateway.java", """
                package com.acme.order.client;
                import com.acme.order.model.Order;
                import com.acme.order.model.OrderRequest;
                import java.util.concurrent.CompletableFuture;
                public interface OrderGateway {
                    CompletableFuture<Order> placeOrderAsync(OrderRequest request);
                    default String endpoint() { return "https://orders.acme.example/api/v1"; }
                }
                """);
        return m;
    }

    /** Framework annotation stubs (jakarta, spring) as path → source. */
    public static Map<String, String> stubSourcesPublic() {
        return stubSources();
    }

    /** All {@code com.acme.order} sources (model, web, ejb, client) as path → source. */
    public static Map<String, String> orderSourcesPublic() {
        Map<String, String> m = new LinkedHashMap<>();
        m.putAll(modelSources());
        m.putAll(webSources());
        m.putAll(ejbSources());
        m.putAll(clientSources());
        return m;
    }

    // ------------------------------------------------------------------ archives

    /**
     * Writes {@code order-service.ear}: an EAR holding {@code order-web.war} (with stored
     * {@code WEB-INF/lib} jars), {@code order-ejb.jar} and {@code lib/} jars.
     */
    public static Path writeOrderServiceEar(Path target) throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        all.putAll(stubSources());
        all.putAll(modelSources());
        all.putAll(webSources());
        all.putAll(ejbSources());
        all.putAll(clientSources());
        Map<String, byte[]> classes = compile(all);

        byte[] stubsJar = jar(select(classes, n -> n.startsWith("jakarta/") || n.startsWith("org/springframework/")), false, Map.of());
        byte[] modelJar = jar(select(classes, n -> n.startsWith("com/acme/order/model/")), false,
                Map.of("META-INF/MANIFEST.MF", manifest("order-model", "2.4.0")));
        byte[] clientJar = jar(select(classes, n -> n.startsWith("com/acme/order/client/")), false,
                Map.of("META-INF/MANIFEST.MF", manifest("order-client", "2.4.0")));
        byte[] ejbJar = jar(select(classes, n -> n.startsWith("com/acme/order/ejb/")), false,
                Map.of("META-INF/MANIFEST.MF", manifest("order-ejb", "1.0.0"),
                        "META-INF/ejb-jar.xml", EJB_JAR_XML.getBytes(StandardCharsets.UTF_8)));

        Map<String, byte[]> war = new TreeMap<>();
        war.put("META-INF/MANIFEST.MF", manifest("order-web", "1.0.0"));
        war.put("WEB-INF/web.xml", WEB_XML.getBytes(StandardCharsets.UTF_8));
        war.put("WEB-INF/classes/application.properties", APP_PROPERTIES.getBytes(StandardCharsets.UTF_8));
        select(classes, n -> n.startsWith("com/acme/order/service/") || n.startsWith("com/acme/order/api/")
                || n.startsWith("com/acme/order/batch/"))
                .forEach((k, v) -> war.put("WEB-INF/classes/" + k, v));
        war.put("WEB-INF/lib/framework-stubs-6.1.jar", stubsJar);
        war.put("WEB-INF/lib/order-model-2.4.0.jar", modelJar);
        // Library jars inside the WAR are STORED, as build tools usually write them.
        byte[] warBytes = zip(war, n -> n.endsWith(".jar"));

        Map<String, byte[]> ear = new TreeMap<>();
        ear.put("META-INF/MANIFEST.MF", manifest("order-service", "1.0.0"));
        ear.put("META-INF/application.xml", APPLICATION_XML.getBytes(StandardCharsets.UTF_8));
        ear.put("order-web.war", warBytes);
        ear.put("order-ejb.jar", ejbJar);
        ear.put("lib/order-model-2.4.0.jar", modelJar);
        ear.put("lib/order-client-2.4.jar", clientJar);
        // Modules inside the EAR are DEFLATED, so both nested-read paths are exercised.
        Files.createDirectories(target.toAbsolutePath().getParent());
        Files.write(target, zip(ear, n -> false));
        return target;
    }

    /** Writes a Spring Boot style fat jar with {@code BOOT-INF/classes} and stored {@code BOOT-INF/lib}. */
    public static Path writeSpringBootJar(Path target) throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        all.putAll(stubSources());
        all.putAll(modelSources());
        all.putAll(webSources());
        Map<String, byte[]> classes = compile(all);
        byte[] stubsJar = jar(select(classes, n -> n.startsWith("jakarta/") || n.startsWith("org/springframework/")), false, Map.of());
        byte[] modelJar = jar(select(classes, n -> n.startsWith("com/acme/order/model/")), false, Map.of());
        Map<String, byte[]> boot = new TreeMap<>();
        boot.put("META-INF/MANIFEST.MF", ("Manifest-Version: 1.0\r\nMain-Class: org.springframework.boot.loader.launch.JarLauncher\r\n"
                + "Start-Class: com.acme.order.api.OrderController\r\nSpring-Boot-Classes: BOOT-INF/classes/\r\n"
                + "Spring-Boot-Lib: BOOT-INF/lib/\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        boot.put("BOOT-INF/classes/application.properties", APP_PROPERTIES.getBytes(StandardCharsets.UTF_8));
        select(classes, n -> n.startsWith("com/acme/order/service/") || n.startsWith("com/acme/order/api/")
                || n.startsWith("com/acme/order/batch/"))
                .forEach((k, v) -> boot.put("BOOT-INF/classes/" + k, v));
        boot.put("BOOT-INF/lib/framework-stubs-6.1.jar", stubsJar);
        boot.put("BOOT-INF/lib/order-model-2.4.0.jar", modelJar);
        Files.createDirectories(target.toAbsolutePath().getParent());
        Files.write(target, zip(boot, n -> n.endsWith(".jar")));
        return target;
    }

    /** Compiles the given sources (path → text) with debug info; returns internal name + ".class" → bytes. */
    public static Map<String, byte[]> compile(Map<String, String> sources) {
        return compile(21, sources);
    }

    /** The same as the compiler of an older Java would write it: before 11, nested classes use each other through {@code access$000}. */
    public static Map<String, byte[]> compile(int release, Map<String, String> sources) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("No system Java compiler; run on a JDK, not a JRE");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        StandardJavaFileManager std = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8);
        Map<String, ByteArrayOutputStream> out = new TreeMap<>();
        JavaFileManager fm = new ForwardingJavaFileManager<>(std) {
            @Override
            public JavaFileObject getJavaFileForOutput(Location location, String className, JavaFileObject.Kind kind,
                                                       FileObject sibling) {
                String path = className.replace('.', '/') + ".class";
                return new SimpleJavaFileObject(URI.create("mem:///" + path), kind) {
                    @Override
                    public OutputStream openOutputStream() {
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        out.put(path, bos);
                        return bos;
                    }
                };
            }
        };
        List<JavaFileObject> units = new ArrayList<>();
        sources.forEach((path, text) -> units.add(new SimpleJavaFileObject(URI.create("mem:///" + path), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return text;
            }
        }));
        boolean ok = compiler.getTask(null, fm, diagnostics, List.of("-g", "--release", String.valueOf(release), "-proc:none", "-Xlint:-options"), null, units).call();
        if (!ok) {
            StringBuilder sb = new StringBuilder("Sample compilation failed:\n");
            for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                sb.append(d).append('\n');
            }
            throw new IllegalStateException(sb.toString());
        }
        Map<String, byte[]> result = new TreeMap<>();
        out.forEach((k, v) -> result.put(k, v.toByteArray()));
        return result;
    }

    public static Map<String, byte[]> select(Map<String, byte[]> classes, Predicate<String> filter) {
        Map<String, byte[]> m = new TreeMap<>();
        classes.forEach((k, v) -> {
            if (filter.test(k)) {
                m.put(k, v);
            }
        });
        return m;
    }

    public static byte[] jar(Map<String, byte[]> classes, boolean stored, Map<String, byte[]> extra) {
        Map<String, byte[]> all = new TreeMap<>(extra);
        all.putAll(classes);
        return zip(all, n -> stored);
    }

    /** Writes a zip with directory entries; entries matching {@code storedFilter} are STORED, others DEFLATED. */
    public static byte[] zip(Map<String, byte[]> entries, Predicate<String> storedFilter) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(bos)) {
                java.util.Set<String> dirs = new java.util.TreeSet<>();
                for (String name : entries.keySet()) {
                    int i = name.indexOf('/');
                    while (i > 0) {
                        dirs.add(name.substring(0, i + 1));
                        i = name.indexOf('/', i + 1);
                    }
                }
                for (String d : dirs) {
                    ZipEntry de = new ZipEntry(d);
                    de.setTime(0L);
                    zos.putNextEntry(de);
                    zos.closeEntry();
                }
                for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                    ZipEntry ze = new ZipEntry(e.getKey());
                    ze.setTime(0L);
                    byte[] data = e.getValue();
                    if (storedFilter.test(e.getKey())) {
                        CRC32 crc = new CRC32();
                        crc.update(data);
                        ze.setMethod(ZipEntry.STORED);
                        ze.setSize(data.length);
                        ze.setCompressedSize(data.length);
                        ze.setCrc(crc.getValue());
                    }
                    zos.putNextEntry(ze);
                    zos.write(data);
                    zos.closeEntry();
                }
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] manifest(String title, String version) {
        return ("Manifest-Version: 1.0\r\nImplementation-Title: " + title + "\r\nImplementation-Version: "
                + version + "\r\nCreated-By: JavaLens testkit\r\n\r\n").getBytes(StandardCharsets.UTF_8);
    }

    static final String APP_PROPERTIES = """
            # Order service configuration
            order.place-order.timeout=30s
            order.pricing.discount-threshold=1000
            spring.datasource.url=jdbc:postgresql://db:5432/orders
            """;

    static final String WEB_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <web-app xmlns="https://jakarta.ee/xml/ns/jakartaee" version="6.0">
              <display-name>order-web</display-name>
              <servlet>
                <servlet-name>orders</servlet-name>
                <servlet-class>com.acme.order.api.OrderController</servlet-class>
              </servlet>
              <servlet-mapping>
                <servlet-name>orders</servlet-name>
                <url-pattern>/api/orders/*</url-pattern>
              </servlet-mapping>
            </web-app>
            """;

    static final String EJB_JAR_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ejb-jar xmlns="https://jakarta.ee/xml/ns/jakartaee" version="4.0">
              <enterprise-beans>
                <session>
                  <ejb-name>OrderFacade</ejb-name>
                  <ejb-class>com.acme.order.ejb.OrderFacadeBean</ejb-class>
                  <session-type>Stateless</session-type>
                </session>
              </enterprise-beans>
            </ejb-jar>
            """;

    static final String APPLICATION_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <application xmlns="https://jakarta.ee/xml/ns/jakartaee" version="10">
              <display-name>order-service</display-name>
              <module><web><web-uri>order-web.war</web-uri><context-root>/orders</context-root></web></module>
              <module><ejb>order-ejb.jar</ejb></module>
              <library-directory>lib</library-directory>
            </application>
            """;
}
