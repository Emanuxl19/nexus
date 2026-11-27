package dev.nexus.infrastructure;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Writes report files chosen by the user. Output names never come from analyzed data. Existing files are replaced
 * only on request, and a symbolic link or non-regular file at the target is always refused.
 */
public final class SafeFileWriter {

    private SafeFileWriter() {
    }

    public static void requireWritable(List<Path> targets, boolean overwrite) {
        for (Path target : targets) {
            check(target, overwrite);
        }
    }

    public static void write(Path target, byte[] content, boolean overwrite) throws IOException {
        check(target, overwrite);
        Path absolute = target.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent == null) {
            throw new OutputRefusedException("output has no parent directory: " + target);
        }
        Files.createDirectories(parent);
        Path temp = Files.createTempFile(parent, ".nexus-", ".tmp");
        try {
            Files.write(temp, content);
            move(temp, absolute, overwrite);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void check(Path target, boolean overwrite) {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(target) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new OutputRefusedException("output exists and is not a regular file: " + target);
        }
        if (!overwrite) {
            throw new OutputRefusedException("output already exists (use --overwrite to replace it): " + target);
        }
    }

    private static void move(Path temp, Path target, boolean overwrite) throws IOException {
        try {
            if (overwrite) {
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Files.move(temp, target);
            }
        } catch (FileAlreadyExistsException e) {
            throw new OutputRefusedException("output already exists (use --overwrite to replace it): " + target);
        }
    }
}
