package fixtures.hazard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * If this class were ever loaded and initialized, it would leave a marker file behind. Tests only read its bytes
 * as a resource and assert that the marker never appears.
 */
public final class SideEffect {

    public static final String MARKER_NAME = "nexus-t13-side-effect.marker";

    static {
        try {
            Files.writeString(Path.of(System.getProperty("java.io.tmpdir"), MARKER_NAME), "executed");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private SideEffect() {
    }

    public static String touch() {
        return "touched";
    }
}
