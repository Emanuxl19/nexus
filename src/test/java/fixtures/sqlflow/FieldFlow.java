package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** Values that reach a database call through a field of the class instead of a local variable. */
public class FieldFlow {

    private static String fromEnvironment;
    private final Connection connection;
    private String fromInput;
    private String copied;
    private String constant = "SELECT 1";
    private String parameterOnly;

    public FieldFlow(Connection connection) {
        this.connection = connection;
    }

    public void load(BufferedReader reader) throws IOException {
        fromInput = reader.readLine();
    }

    public void loadEnvironment() {
        fromEnvironment = System.getenv("Q");
    }

    public void copy() {
        copied = fromInput;
    }

    public void remember(String value) {
        parameterOnly = value;
    }

    public void runsInput() throws SQLException {
        connection.createStatement().execute("SELECT " + fromInput);
    }

    public void runsEnvironment() throws SQLException {
        connection.createStatement().execute(fromEnvironment);
    }

    public void runsCopy() throws SQLException {
        connection.createStatement().execute(copied);
    }

    public void runsConstant() throws SQLException {
        connection.createStatement().execute(constant);
    }

    public void runsParameterOnly() throws SQLException {
        connection.createStatement().execute(parameterOnly);
    }
}
