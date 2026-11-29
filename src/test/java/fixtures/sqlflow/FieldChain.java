package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Fields copied from one another, with the copying methods declared before the writer, so that each analysis round
 * learns exactly one more field.
 */
public class FieldChain {

    private Connection connection;
    private String f0;
    private String f1;
    private String f2;
    private String f3;
    private String f4;
    private String f5;

    void copy5() {
        f5 = f4;
    }

    void copy4() {
        f4 = f3;
    }

    void copy3() {
        f3 = f2;
    }

    void copy2() {
        f2 = f1;
    }

    void copy1() {
        f1 = f0;
    }

    void load(BufferedReader reader) throws IOException {
        f0 = reader.readLine();
    }

    void runsF2() throws SQLException {
        connection.createStatement().execute(f2);
    }

    void runsF4() throws SQLException {
        connection.createStatement().execute(f4);
    }

    void runsF5() throws SQLException {
        connection.createStatement().execute(f5);
    }
}
