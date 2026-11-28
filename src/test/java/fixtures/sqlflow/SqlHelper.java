package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;

/** Helper whose return value carries (or ignores) its parameters, for the return-summary tests. */
public class SqlHelper {

    public String wrap(String ignored, String column) {
        return "SELECT id FROM users ORDER BY " + column;
    }

    public String constant(String ignored) {
        return "SELECT 1";
    }

    public static String input(BufferedReader reader) throws IOException {
        return reader.readLine();
    }

    public String choose(boolean flag, String value) {
        String result = "SELECT 2";
        if (flag) {
            result = value;
        }
        return result;
    }
}
