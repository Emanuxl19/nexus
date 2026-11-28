package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;

/** A method that only calls itself: the artifact has no other caller, so its own parameter counts. */
public class Recursive {

    private Connection connection;

    public void recurse(String sql, int depth) throws SQLException {
        if (depth > 0) {
            recurse(sql, depth - 1);
        }
        connection.createStatement().execute(sql);
    }
}
