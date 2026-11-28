package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;

/** Methods whose parameter reaches a database call, directly or through another method. */
public class SinkHelper {

    private Connection connection;

    public void run(String sql) throws SQLException {
        connection.createStatement().execute(sql);
    }

    public void relay(String sql) throws SQLException {
        run(sql);
    }

    public void mixed(String p) throws SQLException {
        connection.createStatement().execute(p + System.getenv("X"));
    }

    public void fixedQuery(String ignored) throws SQLException {
        connection.createStatement().execute("SELECT 1");
    }
}
