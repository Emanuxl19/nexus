package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;

/** One call that passes the same untrusted value in two arguments, both reaching the database. */
public class TwoArgs {

    private Connection connection;

    public void entry(String p) throws SQLException {
        both(p, p);
    }

    private void both(String a, String b) throws SQLException {
        connection.createStatement().execute(a + b);
    }
}
