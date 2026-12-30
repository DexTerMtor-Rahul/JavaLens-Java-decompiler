package com.javalens.core;

import com.javalens.index.RefKind;
import com.javalens.index.Usage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UsageSnippetTest {
    private static final String[] LINES = {
            "public class Processor {",                                   // 1
            "    public void processUpdate(DashboardUpdateRequest r) {", // 2
            "        this.dbg(\"Default update, skip\");",               // 3
            "    }",                                                      // 4
            "}",                                                          // 5
    };

    @Test
    void declaredTypeMovesToTheSignatureLine() {
        Usage u = new Usage(null, RefKind.TYPE_REF, 3, "com/acme/DashboardUpdateRequest");
        assertThat(UsageService.nearestNaming(LINES, 3, u)).isEqualTo(2);
    }

    @Test
    void otherKindsAndLinesThatNameTheTypeStay() {
        assertThat(UsageService.nearestNaming(LINES, 3, new Usage(null, RefKind.CALL, 3, "com/acme/Processor.dbg"))).isEqualTo(3);
        assertThat(UsageService.nearestNaming(LINES, 2, new Usage(null, RefKind.TYPE_REF, 2, "com/acme/DashboardUpdateRequest")))
                .isEqualTo(2);
        // Whole words only: "Request" alone is not named on line 2.
        assertThat(UsageService.nearestNaming(LINES, 3, new Usage(null, RefKind.TYPE_REF, 3, "com/acme/Request"))).isEqualTo(3);
    }

    @Test
    void aDeclarationOverSeveralLinesShowsTheOneThatNamesTheType() {
        String[] lines = {
                "    void other(Order o) {",  // 1
                "    }",                      // 2
                "",                           // 3
                "    @Transactional",         // 4
                "    @Audited",               // 5
                "    public Total place(",    // 6
                "        Customer c,",        // 7
                "        Order o",            // 8
                "    ) {",                    // 9
                "        Invoice i = new Invoice(o);", // 10
                "    }",                      // 11
                "    Receipt last;",          // 12
        };
        assertThat(UsageService.naming(lines, 6, new Usage(null, RefKind.TYPE_REF, 10, "com/acme/Order"))).as("not the method above").isEqualTo(8);
        assertThat(UsageService.naming(lines, 6, new Usage(null, RefKind.TYPE_REF, 10, "com/acme/Total"))).isEqualTo(6);
        assertThat(UsageService.naming(lines, 6, new Usage(null, RefKind.TYPE_REF, 10, "com/acme/Invoice"))).as("a variable").isEqualTo(10);
        assertThat(UsageService.naming(lines, 6, new Usage(null, RefKind.TYPE_REF, 10, "com/acme/Receipt"))).as("not of this method").isEqualTo(6);
        assertThat(UsageService.naming(lines, 6, new Usage(null, RefKind.ANNOTATION, 10, "@Transactional"))).isEqualTo(4);
        assertThat(UsageService.naming(lines, 1, new Usage(null, RefKind.ANNOTATION, 1, "@Transactional"))).isEqualTo(1);
    }

    @Test
    void aTextMovesToTheLineThatShowsIt() {
        String[] java = {"send(", "    props,", "    \"jms/QUEUE\"", ");", "log(\"done\");"};
        assertThat(UsageService.nearestText(java, 1, "jms/QUEUE")).isEqualTo(3);
        assertThat(UsageService.nearestText(java, 4, "jms/QUEUE")).as("also a little above").isEqualTo(3);
        assertThat(UsageService.nearestText(java, 2, "not there")).isEqualTo(2);
        assertThat(UsageService.nearestText(new String[]{"a(", "  \"say \\\"hello there\\\"\\n\""}, 1, "say \"hello there\"\n")).as("escapes don't matter").isEqualTo(2);
        assertThat(UsageService.nearestText(java, 0, "jms/QUEUE")).isZero();
        assertThat(UsageService.nearestText(java, 99, "jms/QUEUE")).isEqualTo(99);
        String[] bytecode = {"  LINENUMBER 7 L0", "  ALOAD 1", "  LDC \"jms/QUEUE\"", "  LINENUMBER 8 L1", "  LDC \"later\""};
        assertThat(UsageService.nearestText(bytecode, 1, "jms/QUEUE")).isEqualTo(3);
        assertThat(UsageService.nearestText(bytecode, 1, "later")).as("another statement").isEqualTo(1);
    }
}
