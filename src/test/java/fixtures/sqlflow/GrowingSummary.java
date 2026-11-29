package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Helpers whose summary grows once the summary of the helper they call is known: {@code mixed} already passes its
 * second parameter on and gains the input read, and {@code deadBranch} reaches the input only on an impossible branch.
 */
public class GrowingSummary {

    private Connection connection;

    String readsInput(BufferedReader reader) throws IOException {
        return reader.readLine();
    }

    String mixed(BufferedReader reader, String suffix) throws IOException {
        return suffix + readsInput(reader);
    }

    String deadBranch(BufferedReader reader) throws IOException {
        int n = 106;
        return (7 * 18) + n > 200 ? "safe" : readsInput(reader);
    }

    void runsMixed(BufferedReader reader) throws SQLException, IOException {
        connection.createStatement().execute(mixed(reader, "x"));
    }

    void runsMixedWithParameter(BufferedReader reader, String p) throws SQLException, IOException {
        connection.createStatement().execute(mixed(reader, p));
    }

    void runsDeadBranch(BufferedReader reader) throws SQLException, IOException {
        connection.createStatement().execute(deadBranch(reader));
    }
}
