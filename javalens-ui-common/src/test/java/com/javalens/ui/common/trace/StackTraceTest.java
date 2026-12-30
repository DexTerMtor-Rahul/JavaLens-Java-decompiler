package com.javalens.ui.common.trace;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StackTraceTest {
    @Test
    void theCausesBelongToTheTrace() {
        List<StackTrace> all = StackTrace.parse("""
                10:15:02 INFO  starting
                10:15:03 ERROR request failed
                java.lang.IllegalStateException: Order has no items
                  and no customer
                \tat com.acme.OrderService.placeOrder(OrderService.java:23)
                \tat app//com.acme.OrderController$Inner.create(OrderController.java:21) ~[order.jar:?]
                \tSuppressed: java.io.IOException: close failed
                \t\tat com.acme.Db.close(Db.java:7)
                \t\t... 2 more
                Caused by: java.sql.SQLException: ORA-00001: unique constraint
                \tat oracle.jdbc.Driver.run(Native Method)
                \t... 12 more
                10:15:04 INFO  going on
                """);
        assertThat(all).hasSize(1);
        StackTrace t = all.get(0);
        assertThat(t.title()).isEqualTo("IllegalStateException: Order has no items and no customer");
        assertThat(t.calls()).isEqualTo(4);
        assertThat(t.parts()).extracting(StackTrace.Part::shortHeading).containsExactly(t.title(), "Suppressed: IOException: close failed",
                "Caused by: SQLException: ORA-00001: unique constraint");
        assertThat(t.parts()).extracting(StackTrace.Part::more).containsExactly(0, 2, 12);
        assertThat(t.parts().get(0).frames().get(1).outerInternalName()).isEqualTo("com/acme/OrderController");
        assertThat(t.parts().get(2).frames().get(0).line()).isZero();
        assertThat(t.text()).startsWith("java.lang.IllegalStateException").contains("... 12 more").doesNotContain("INFO");
    }

    @Test
    void severalTracesInOneText() {
        List<StackTrace> all = StackTrace.parse("""
                Exception in thread "main" java.lang.NullPointerException
                    at a.B.c(B.java:1)
                java.lang.Error: second
                    at a.B.d(B.java:2)
                    at a.B.e(B.java:3)
                """);
        assertThat(all).extracting(StackTrace::title).containsExactly("Exception in thread \"main\" NullPointerException", "Error: second");
        assertThat(all).extracting(StackTrace::calls).containsExactly(1, 2);
    }

    @Test
    void aThreadDumpIsNamedAfterItsThreads() {
        List<StackTrace> all = StackTrace.parse("""
                "worker-1" #12 prio=5 waiting on condition
                   java.lang.Thread.State: WAITING (parking)
                    at jdk.internal.misc.Unsafe.park(java.base@21/Native Method)
                    - parking to wait for <0x1> (a java.lang.Object)
                    at a.Pool.take(Pool.java:9)

                "main" #1 prio=5 runnable
                   java.lang.Thread.State: RUNNABLE
                    at a.Main.main(Main.java:3)
                """);
        assertThat(all).hasSize(2);
        assertThat(all.get(0).title()).startsWith("\"worker-1\" #12");
        assertThat(all.get(0).calls()).isEqualTo(2);
        assertThat(all.get(1).title()).startsWith("\"main\"");
    }

    @Test
    void allInOneLineOrWithLineEndsInWriting() {
        assertThat(StackTrace.parse("java.lang.Error: x at a.B.c(B.java:1) at a.B.d(B.java:2)")).singleElement()
                .satisfies(t -> assertThat(t.title()).isEqualTo("Error: x")).satisfies(t -> assertThat(t.calls()).isEqualTo(2));
        assertThat(StackTrace.parse("{\"stack\":\"java.lang.Error: x\\n\\tat a.B.c(B.java:1)\\n\\tat a.B.d(B.java:2)\\n\"}")).singleElement()
                .satisfies(t -> assertThat(t.calls()).isEqualTo(2));
        assertThat(StackTrace.parse("\tat a.B.c(B.java:1)\n\tat a.B.d(B.java:2)")).singleElement().satisfies(t -> assertThat(t.title()).isEqualTo("Stack trace"));
    }

    @Test
    void ordinaryTextHasNone() {
        assertThat(StackTrace.parse("Please look at the order (soon).\njava.lang.Error: x")).isEmpty();
        assertThat(StackTrace.parse("")).isEmpty();
    }
}
