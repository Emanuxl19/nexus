package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Passes values to the methods of SinkHelper. */
public class SinkCallers {

    private final SinkHelper helper = new SinkHelper();
    private Connection connection;

    public void passesParameter(String p) throws SQLException {
        helper.run(p);
    }

    public void passesConstant() throws SQLException {
        helper.run("SELECT 1");
    }

    public void viaRelay(String p) throws SQLException {
        helper.relay(p);
    }

    public void fromEnvironment() throws SQLException {
        helper.run("SELECT " + System.getenv("T"));
    }

    public void fromDatabase(ResultSet rows) throws SQLException {
        helper.run(rows.getString(1));
    }

    public void callsMixed(String p) throws SQLException {
        helper.mixed(p);
    }

    public void ignoresArgument(String p) throws SQLException {
        helper.fixedQuery(p);
    }

    public void directEnvironment() throws SQLException {
        connection.createStatement().execute(System.getProperty("q"));
    }
}
