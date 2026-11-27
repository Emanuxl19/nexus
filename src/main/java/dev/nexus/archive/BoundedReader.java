package dev.nexus.archive;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.LongConsumer;

/**
 * Reads entry content while reporting every byte actually produced by the stream, so limits never depend on the
 * sizes declared in ZIP metadata.
 */
public final class BoundedReader {

    private final LongConsumer byteAccounting;
    private final byte[] buffer = new byte[16 * 1024];

    /** {@code byteAccounting} receives each chunk size and may throw to abort the scan. */
    public BoundedReader(LongConsumer byteAccounting) {
        this.byteAccounting = byteAccounting;
    }

    /** Returns the content, or null when it is longer than {@code maxBytes}; the remainder is still accounted. */
    public byte[] read(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            byteAccounting.accept(read);
            total += read;
            if (total > maxBytes) {
                drain(in);
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    public void drain(InputStream in) throws IOException {
        int read;
        while ((read = in.read(buffer)) != -1) {
            byteAccounting.accept(read);
        }
    }
}
