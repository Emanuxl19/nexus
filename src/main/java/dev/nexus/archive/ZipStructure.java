package dev.nexus.archive;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ZipStructure {

    /** The archive has no end-of-central-directory record ending exactly at the end of the data. */
    public static final int NO_END_RECORD = -1;
    /** The record defers the entry count to ZIP64 structures, which are not read. */
    public static final int COUNT_UNKNOWN = -2;

    private static final int EOCD_MIN_SIZE = 22;
    private static final int MAX_COMMENT = 0xFFFF;
    private static final int ZIP64_MARKER = 0xFFFF;

    private ZipStructure() {
    }

    public static boolean startsWithLocalHeader(byte[] head) {
        return head.length >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4;
    }

    public static boolean startsWithEmptyArchive(byte[] head) {
        return head.length >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 5 && head[3] == 6;
    }

    /**
     * Entries are streamed from local headers, which reveal neither a file cut inside the central directory nor
     * entries hidden behind bytes the stream reader stops at. The number of entries the central directory declares
     * is therefore read separately so the caller can compare it with what was streamed.
     *
     * @return the declared entry count, {@link #NO_END_RECORD} or {@link #COUNT_UNKNOWN}
     */
    public static int declaredEntryCount(Path file) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(file)) {
            long size = channel.size();
            int tailLength = (int) Math.min(size, EOCD_MIN_SIZE + MAX_COMMENT);
            ByteBuffer tail = ByteBuffer.allocate(tailLength);
            channel.position(size - tailLength);
            while (tail.hasRemaining()) {
                if (channel.read(tail) < 0) {
                    break;
                }
            }
            return declaredEntryCount(tail.array(), tail.position());
        }
    }

    /** Same as {@link #declaredEntryCount(Path)} for the trailing {@code length} bytes of an archive. */
    public static int declaredEntryCount(byte[] tail, int length) {
        for (int i = length - EOCD_MIN_SIZE; i >= 0; i--) {
            if (tail[i] != 'P' || tail[i + 1] != 'K' || tail[i + 2] != 5 || tail[i + 3] != 6) {
                continue;
            }
            // A genuine record is the last thing in the file: signature bytes inside stored data do not qualify.
            int commentLength = unsignedShort(tail, i + 20);
            if (i + EOCD_MIN_SIZE + commentLength != length) {
                continue;
            }
            int count = unsignedShort(tail, i + 10);
            return count == ZIP64_MARKER ? COUNT_UNKNOWN : count;
        }
        return NO_END_RECORD;
    }

    private static int unsignedShort(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }
}
