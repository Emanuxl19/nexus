package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** Pieces of a split string keep the origin of the string that was split. */
public class SplitValues {

    private Connection connection;

    void splitsInput(BufferedReader reader) throws IOException, SQLException {
        String[] parts = reader.readLine().split(";");
        connection.createStatement().execute(parts[0]);
    }

    void splitsAConstant() throws SQLException {
        String[] parts = "SELECT 1;SELECT 2".split(";");
        connection.createStatement().execute(parts[1]);
    }

    void splitsInputWithALimit(BufferedReader reader) throws IOException, SQLException {
        String[] parts = ("SELECT " + reader.readLine()).split(";", 2);
        connection.createStatement().execute(parts[1]);
    }
}
