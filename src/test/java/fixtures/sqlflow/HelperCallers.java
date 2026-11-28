package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** Calls helpers of another class before reaching the database. */
public class HelperCallers {

    private final Connection connection;
    private final SqlHelper helper = new SqlHelper();

    public HelperCallers(Connection connection) {
        this.connection = connection;
    }

    public void viaWrap(String column) throws SQLException {
        connection.createStatement().execute(helper.wrap("x", column));
    }

    public void viaConstantHelper(String column) throws SQLException {
        connection.createStatement().execute(helper.constant(column));
    }

    public void viaInputHelper(BufferedReader reader) throws SQLException, IOException {
        connection.createStatement().execute(SqlHelper.input(reader));
    }

    public void viaConditionalHelper(boolean flag, String value) throws SQLException {
        connection.createStatement().execute(helper.choose(flag, value));
    }

    public void unknownHelper(String column) throws SQLException {
        connection.createStatement().execute(String.valueOf(column.hashCode()) + helper.toString());
    }
}
