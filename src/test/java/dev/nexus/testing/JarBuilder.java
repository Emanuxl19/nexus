package dev.nexus.testing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds synthetic archives in memory. Entry names are written as given, including hostile ones. */
public final class JarBuilder {

    private record Entry(String name, byte[] content) {
    }

    /** Fixed so that building the same archive twice yields the same bytes, whatever the clock says. */
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2026, 1, 1, 0, 0);

    private final List<Entry> entries = new ArrayList<>();

    public JarBuilder manifest(String... lines) {
        StringBuilder text = new StringBuilder("Manifest-Version: 1.0\r\n");
        for (String line : lines) {
            text.append(line).append("\r\n");
        }
        text.append("\r\n");
        return add("META-INF/MANIFEST.MF", text.toString().getBytes(StandardCharsets.UTF_8));
    }

    public JarBuilder add(String name, byte[] content) {
        entries.add(new Entry(name, content));
        return this;
    }

    public JarBuilder add(String name, String text) {
        return add(name, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Adds a fixture class compiled from src/test/java at its natural path below {@code prefix}. */
    public JarBuilder fixtureClass(String prefix, String internalName) {
        return add(prefix + internalName + ".class", Fixtures.classBytes(internalName));
    }

    public byte[] build() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Entry entry : entries) {
                ZipEntry zipEntry = new ZipEntry(entry.name());
                zipEntry.setTimeLocal(ENTRY_TIME);
                zip.putNextEntry(zipEntry);
                zip.write(entry.content());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }
}
