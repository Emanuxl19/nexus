package dev.nexus.archive;

import dev.nexus.archive.LayoutResolver.EntryKind;

/**
 * Bytes of one class entry, handed to the consumer as soon as they are read. {@code path} identifies the entry in
 * the artifact; for nested libraries it has the form {@code outer.jar!/inner/Name.class}.
 */
public record ClassEntry(String path, String logicalPath, EntryKind kind, Integer release, byte[] bytes) {

    /** Copies the array on the way in and on the way out, so the record never shares it with a caller. */
    public ClassEntry {
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
