package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** A request value returned through a chain of helpers, one more level each, plus a field written from a helper. */
public class ReturnChain {

    private Connection connection;
    private String stored;

    String level1(BufferedReader request) throws IOException {
        return request.readLine();
    }

    String level2(BufferedReader request, String fallback) throws IOException {
        return level1(request);
    }

    String level3(BufferedReader request) throws IOException {
        return level2(request, "none");
    }

    String level4(BufferedReader request) throws IOException {
        return level3(request);
    }

    String level5(BufferedReader request) throws IOException {
        return level4(request);
    }

    void runsLevel3(BufferedReader request) throws SQLException, IOException {
        connection.createStatement().execute("SELECT " + level3(request));
    }

    void runsLevel4(BufferedReader request) throws SQLException, IOException {
        connection.createStatement().execute("SELECT " + level4(request));
    }

    void runsLevel5(BufferedReader request) throws SQLException, IOException {
        connection.createStatement().execute("SELECT " + level5(request));
    }

    void remember(BufferedReader request) throws IOException {
        stored = level2(request, "none");
    }

    void runsStored() throws SQLException {
        connection.createStatement().execute(stored);
    }
}
