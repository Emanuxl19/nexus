package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;

/** Four levels of helpers that pass a parameter on, one of them swapping the argument order. */
public class ParamChain {

    private Connection connection;

    String q1(String s) {
        return s;
    }

    String q2(String s, String unused) {
        return q1(s);
    }

    String q3(String unused, String s) {
        return q2(s, unused);
    }

    String q4(String s) {
        return q3("c", s);
    }

    void runs(String x) throws SQLException {
        connection.createStatement().execute("SELECT " + q4(x));
    }

    void ignoresItsArgument(String x) throws SQLException {
        connection.createStatement().execute("SELECT " + q3(x, "c"));
    }
}
