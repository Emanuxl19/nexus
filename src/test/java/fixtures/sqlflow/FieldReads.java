package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

/** A field that is only read, next to an input value on the operand stack, must not inherit that input. */
public class FieldReads {

    private static String neverWritten;
    private Connection connection;

    void mixes(BufferedReader reader) throws IOException {
        consume(reader.readLine(), neverWritten);
    }

    void runs() throws SQLException {
        connection.createStatement().execute(neverWritten);
    }

    static void consume(String a, String b) {
    }
}
