package com.javalens.index;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.index.build.ClassIndexer;
import com.javalens.index.build.ClassRecord;
import com.javalens.index.build.ResourceRecord;
import com.javalens.index.build.SegmentBuilder;
import com.javalens.testkit.SampleArchives;
import com.javalens.vfs.Vfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The compact v5 format must answer every query exactly as the heap segment it was written from. */
class SegmentFormatTest {

    @TempDir
    Path tmp;

    private static Segment buildHeap(Archive a) throws IOException {
        List<ClassRecord> classes = new ArrayList<>();
        List<ResourceRecord> resources = new ArrayList<>();
        for (Entry e : a.allEntries()) {
            if (e.kind() == EntryKind.CLASS && a.internalNameOf(e) != null) {
                classes.add(ClassIndexer.index(e.path(), e.open().readAll()));
            } else if (e.kind() == EntryKind.RESOURCE) {
                resources.add(ResourceRecord.isTextResource(e.path(), e.size())
                        ? ResourceRecord.of(e.path(), e.open().readAll()) : ResourceRecord.nameOnly(e.path()));
            }
        }
        return SegmentBuilder.of(a.name(), a.contentHash(), classes, resources);
    }

    @Test
    void compactAndMappedSegmentsMatchTheHeapBuild() throws IOException {
        Path file = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        try (Archive ear = new Vfs().open(file)) {
            List<Archive> archives = new ArrayList<>();
            Indexer.discover(ear, archives, Indexer.Listener.NONE);
            int checked = 0;
            for (int i = 0; i < archives.size(); i++) {
                Archive a = archives.get(i);
                Segment heap = buildHeap(a);
                assertThat(heap.isCompact()).isFalse();
                Segment compact = SegmentIO.compact(heap);
                Path f = tmp.resolve(i + "-" + a.name() + ".seg");
                SegmentIO.write(heap, f);
                Segment mapped = SegmentIO.read(f);
                assertThat(compact.isCompact()).isTrue();
                assertThat(mapped.isCompact()).isTrue();
                assertSame(heap, compact);
                assertSame(heap, mapped);
                // Writing a mapped segment again gives the same answers too.
                Path f2 = tmp.resolve(i + "-" + a.name() + ".2.seg");
                SegmentIO.write(mapped, f2);
                assertSame(heap, SegmentIO.read(f2));
                checked += heap.symbolCount();
            }
            assertThat(checked).isGreaterThan(100);
        }
    }

    private static void assertSame(Segment h, Segment c) {
        assertThat(c.archiveName()).isEqualTo(h.archiveName());
        assertThat(c.contentHash()).isEqualTo(h.contentHash());
        assertThat(c.classCount()).isEqualTo(h.classCount());
        assertThat(c.symbolCount()).isEqualTo(h.symbolCount());
        assertThat(c.refCount()).isEqualTo(h.refCount());
        assertThat(c.estimatedBytes()).isLessThan(Math.max(4096, h.estimatedBytes() / 4));
        for (int s = 0; s < h.symbolCount(); s++) {
            assertThat(c.kind(s)).isEqualTo(h.kind(s));
            assertThat(c.name(s)).isEqualTo(h.name(s));
            assertThat(c.nameId(s)).isEqualTo(h.nameId(s));
            assertThat(c.owner(s)).isEqualTo(h.owner(s));
            assertThat(c.desc(s)).isEqualTo(h.desc(s));
            assertThat(c.flags(s)).isEqualTo(h.flags(s));
            assertThat(c.entryPath(s)).isEqualTo(h.entryPath(s));
            assertThat(c.line(s)).isEqualTo(h.line(s));
            assertThat(c.parent(s)).isEqualTo(h.parent(s));
            assertThat(c.enclosingType(s)).isEqualTo(h.enclosingType(s));
            assertThat(c.byNameAt(s)).isEqualTo(h.byNameAt(s));
            // Position s of the name order lies inside the nameStart range of its symbol's name.
            int named = h.nameId(h.byNameAt(s));
            assertThat(c.nameStart(named)).isEqualTo(h.nameStart(named)).isLessThanOrEqualTo(s);
            assertThat(c.nameStart(named + 1)).isGreaterThan(s);
            assertThat(c.refsFrom(s)).containsExactly(h.refsFrom(s));
            String n = h.name(s);
            assertThat(c.stringId(n)).isEqualTo(h.stringId(n));
            if (n.length() >= 3) {
                assertThat(c.trigramNameIds(n).toArray()).containsExactly(h.trigramNameIds(n).toArray());
            }
            if (!n.isEmpty()) {
                String prefix = n.substring(0, Math.min(3, n.length()));
                assertThat(c.prefixRange(prefix)).containsExactly(h.prefixRange(prefix));
                assertThat(c.prefixRange(prefix.toUpperCase())).containsExactly(h.prefixRange(prefix.toUpperCase()));
            }
        }
        assertThat(c.typeSymbols()).containsExactly(h.typeSymbols());
        for (int t : h.typeSymbols()) {
            assertThat(c.findType(h.owner(t))).isEqualTo(t);
            assertThat(c.members(t)).containsExactly(h.members(t));
            assertThat(c.literals(t)).containsExactly(h.literals(t));
        }
        assertThat(c.findType("no/such/Type")).isEqualTo(-1);
        assertThat(c.prefixRange("")).containsExactly(h.prefixRange(""));
        assertThat(c.prefixRange("￿")).containsExactly(h.prefixRange("￿"));
        for (int r = 0; r < h.refCount(); r++) {
            assertThat(c.refFrom(r)).isEqualTo(h.refFrom(r));
            assertThat(c.refKind(r)).isEqualTo(h.refKind(r));
            assertThat(c.refOwner(r)).isEqualTo(h.refOwner(r));
            assertThat(c.refName(r)).isEqualTo(h.refName(r));
            assertThat(c.refDesc(r)).isEqualTo(h.refDesc(r));
            assertThat(c.refLine(r)).isEqualTo(h.refLine(r));
            assertThat(c.refsNamed(h.refName(r))).containsExactly(h.refsNamed(h.refName(r)));
            assertThat(c.refsToOwner(h.refOwner(r))).containsExactly(h.refsToOwner(h.refOwner(r)));
        }
        assertThat(c.edgeCount()).isEqualTo(h.edgeCount());
        for (int e = 0; e < h.edgeCount(); e++) {
            assertThat(c.edgeSub(e)).isEqualTo(h.edgeSub(e));
            assertThat(c.edgeSuper(e)).isEqualTo(h.edgeSuper(e));
            assertThat(c.edgeKind(e)).isEqualTo(h.edgeKind(e));
        }
    }
}
