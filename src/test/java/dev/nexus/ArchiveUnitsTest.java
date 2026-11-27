package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.archive.EntryNames;
import dev.nexus.archive.LayoutResolver;
import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.archive.LayoutResolver.EntryRole;
import dev.nexus.archive.PomCoordinates;
import dev.nexus.archive.ZipStructure;
import org.junit.jupiter.api.Test;

/** Boundary cases of the pure functions that interpret attacker-controlled names and ZIP bytes. */
class ArchiveUnitsTest {

    @Test
    void entriesAreClassifiedByNameAlone() {
        assertEquals(EntryKind.MANIFEST, LayoutResolver.classify("META-INF/MANIFEST.MF").kind());
        assertEquals(EntryKind.POM_PROPERTIES, LayoutResolver.classify("META-INF/maven/g/a/pom.properties").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/maven/g/a/pom.xml").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("other/pom.properties").kind());
        assertEquals(EntryKind.NESTED_JAR, LayoutResolver.classify("BOOT-INF/lib/a.jar").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("readme.txt").kind());
        assertEquals(EntryKind.MODULE_DESCRIPTOR, LayoutResolver.classify("module-info.class").kind());
        assertEquals(EntryKind.MODULE_DESCRIPTOR, LayoutResolver.classify("META-INF/versions/9/module-info.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/services/Impl.class").kind());
        assertEquals(EntryKind.APP_CLASS, LayoutResolver.classify("BOOT-INF/classes/a/B.class").kind());
        assertEquals(EntryKind.ROOT_CLASS, LayoutResolver.classify("a/B.class").kind());
        assertEquals(EntryKind.ROOT_CLASS, LayoutResolver.classify("my-module-info.class").kind());
    }

    @Test
    void versionedEntryNeedsAOneToThreeDigitReleaseDirectory() {
        EntryRole versioned = LayoutResolver.classify("META-INF/versions/17/a/B.class");
        assertEquals(EntryKind.VERSIONED_CLASS, versioned.kind());
        assertEquals("a/B.class", versioned.logicalPath());
        assertEquals(17, versioned.release());
        assertEquals(999, LayoutResolver.classify("META-INF/versions/999/B.class").release());

        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions/B.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions//B.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions/1000/B.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions/1a/B.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions/:9/B.class").kind());
        assertEquals(EntryKind.OTHER, LayoutResolver.classify("META-INF/versions/-1/B.class").kind());
    }

    @Test
    void classRootPrefixIsRemovedForBootAndWarLayouts() {
        assertEquals("a/B.class", LayoutResolver.classPathWithinRoot("BOOT-INF/classes/a/B.class"));
        assertEquals("a/B.class", LayoutResolver.classPathWithinRoot("WEB-INF/classes/a/B.class"));
        assertEquals("a/B.class", LayoutResolver.classPathWithinRoot("a/B.class"));
    }

    @Test
    void unsafeEntryNamesAreExplained() {
        assertNull(EntryNames.unsafeReason("a/b/C.class"));
        assertNull(EntryNames.unsafeReason("a"));
        assertNull(EntryNames.unsafeReason("1:x"));
        assertNull(EntryNames.unsafeReason("a/..b/c"));
        assertTrue(EntryNames.unsafeReason("").contains("empty"));
        assertTrue(EntryNames.unsafeReason("a\\b").contains("backslash"));
        assertTrue(EntryNames.unsafeReason("/etc/passwd").contains("absolute"));
        assertTrue(EntryNames.unsafeReason("C:evil").contains("drive"));
        assertTrue(EntryNames.unsafeReason("a/\u0007b").contains("control"));
        assertTrue(EntryNames.unsafeReason("a/../b").contains("relative"));
        assertTrue(EntryNames.unsafeReason("./a").contains("relative"));
        assertTrue(EntryNames.unsafeReason("a/..").contains("relative"));
    }

    @Test
    void fileNameIsTheLastSegment() {
        assertEquals("c.jar", EntryNames.fileName("a/b/c.jar"));
        assertEquals("c.jar", EntryNames.fileName("c.jar"));
    }

    @Test
    void coordinatesAreCompleteOnlyWithAllThreeMembers() {
        assertTrue(new PomCoordinates("e", "g", "a", "1").complete());
        assertFalse(new PomCoordinates("e", null, "a", "1").complete());
        assertFalse(new PomCoordinates("e", "g", null, "1").complete());
        assertFalse(new PomCoordinates("e", "g", "a", null).complete());
    }

    @Test
    void zipSignaturesNeedAllFourBytes() {
        assertTrue(ZipStructure.startsWithLocalHeader(new byte[] {'P', 'K', 3, 4, 0}));
        assertFalse(ZipStructure.startsWithLocalHeader(new byte[] {'P', 'K', 3}));
        assertFalse(ZipStructure.startsWithLocalHeader(new byte[] {'X', 'K', 3, 4}));
        assertFalse(ZipStructure.startsWithLocalHeader(new byte[] {'P', 'X', 3, 4}));
        assertFalse(ZipStructure.startsWithLocalHeader(new byte[] {'P', 'K', 9, 4}));
        assertFalse(ZipStructure.startsWithLocalHeader(new byte[] {'P', 'K', 3, 9}));

        assertTrue(ZipStructure.startsWithEmptyArchive(new byte[] {'P', 'K', 5, 6}));
        assertFalse(ZipStructure.startsWithEmptyArchive(new byte[] {'P', 'K', 5}));
        assertFalse(ZipStructure.startsWithEmptyArchive(new byte[] {'X', 'K', 5, 6}));
        assertFalse(ZipStructure.startsWithEmptyArchive(new byte[] {'P', 'X', 5, 6}));
        assertFalse(ZipStructure.startsWithEmptyArchive(new byte[] {'P', 'K', 9, 6}));
        assertFalse(ZipStructure.startsWithEmptyArchive(new byte[] {'P', 'K', 5, 9}));
    }

    @Test
    void declaredEntryCountComesOnlyFromARecordThatEndsTheData() {
        assertEquals(3, ZipStructure.declaredEntryCount(endRecord(3, 0), 22));
        assertEquals(0x1234, ZipStructure.declaredEntryCount(endRecord(0x1234, 0), 22));
        assertEquals(ZipStructure.COUNT_UNKNOWN, ZipStructure.declaredEntryCount(endRecord(0xFFFF, 0), 22));

        byte[] withComment = endRecord(2, 5);
        assertEquals(2, ZipStructure.declaredEntryCount(withComment, withComment.length));
        // The same bytes followed by one more byte no longer end the data.
        assertEquals(ZipStructure.NO_END_RECORD, ZipStructure.declaredEntryCount(withComment, withComment.length - 1));

        assertEquals(ZipStructure.NO_END_RECORD, ZipStructure.declaredEntryCount(new byte[10], 10));
        assertEquals(ZipStructure.NO_END_RECORD, ZipStructure.declaredEntryCount(new byte[64], 64));
        for (int corrupted = 0; corrupted < 4; corrupted++) {
            byte[] record = endRecord(1, 0);
            record[corrupted] = 0;
            assertEquals(ZipStructure.NO_END_RECORD, ZipStructure.declaredEntryCount(record, 22));
        }
    }

    @Test
    void aSignatureInsideStoredDataIsNotTakenForTheEndRecord() {
        // The backward search meets the decoy first: it sits in the comment of the genuine record.
        byte[] decoy = endRecord(7, 0);
        byte[] data = endRecord(1, decoy.length + 3);
        System.arraycopy(decoy, 0, data, 22, decoy.length);

        assertEquals(1, ZipStructure.declaredEntryCount(data, data.length));
    }

    private static byte[] endRecord(int entries, int commentLength) {
        byte[] record = new byte[22 + commentLength];
        record[0] = 'P';
        record[1] = 'K';
        record[2] = 5;
        record[3] = 6;
        record[10] = (byte) entries;
        record[11] = (byte) (entries >>> 8);
        record[20] = (byte) commentLength;
        record[21] = (byte) (commentLength >>> 8);
        return record;
    }
}
