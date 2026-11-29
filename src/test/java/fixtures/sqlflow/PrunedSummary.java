package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;

/** A helper whose returned value ignores its parameter once the constant condition is evaluated. */
public class PrunedSummary {

    private Connection connection;

    String choose(String p) {
        int n = 106;
        return (7 * 18) + n > 200 ? "safe" : p;
    }

    public void use(String p) throws SQLException {
        connection.createStatement().execute(choose(p));
    }
}
