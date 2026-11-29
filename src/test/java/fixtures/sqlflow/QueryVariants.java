package fixtures.sqlflow;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Scanner;

/** More ways of building SQL, for the data-flow tests. */
public class QueryVariants {

    static int limit = 5;

    private Connection connection;

    static void wideParameters(Connection c, long pad, String name) throws SQLException {
        c.createStatement().execute("SELECT 1 FROM t WHERE n = " + name + pad);
    }

    void viaConcatAndTrim(String name) throws SQLException {
        connection.createStatement().executeQuery("SELECT 1 FROM t WHERE n = ".concat(name).trim());
    }

    void viaBufferInsertAndInit(String name, String other) throws SQLException {
        StringBuffer sql = new StringBuffer(name);
        sql.insert(0, other);
        sql.append(1);
        sql.append('x');
        connection.createStatement().executeUpdate(sql.toString());
    }

    void viaCharAndObject(char c, Object o) throws SQLException {
        connection.createStatement().execute("SELECT '" + c + "' FROM t WHERE o = " + o);
    }

    void numericWrappersAndArrays(Long id, int[] ids) throws SQLException {
        connection.createStatement().execute("SELECT 1 WHERE id = " + id + ids.length);
    }

    void arrayElement(String[] columns) throws SQLException {
        connection.createStatement().execute("SELECT " + columns[0]);
    }

    void viaContainers(java.util.Map<String, String[]> map, java.util.Enumeration<String> names)
            throws SQLException {
        connection.createStatement().execute("SELECT " + map.get("k")[0] + names.nextElement());
    }

    void constantTrueBranch(String x) throws SQLException {
        int n = 106;
        String bar = (7 * 18) + n > 200 ? "safe" : x;
        connection.createStatement().execute("SELECT " + bar);
    }

    void constantFalseBranch(String x) throws SQLException {
        int n = 1;
        String bar = n > 200 ? "safe" : x;
        connection.createStatement().execute("SELECT " + bar);
    }

    void constantArithmetic(String x) throws SQLException {
        int n = -(10 / 2 % 3) + 250;
        n++;
        n -= 2;
        int z = 0;
        int w = n * 2 - (5 / (z + 1));
        String bar = w > 100 ? "safe" : x;
        connection.createStatement().execute("SELECT " + bar);
    }

    void constantIfEq(String x) throws SQLException {
        int k = 0;
        String bar;
        if (k == 0) {
            bar = "safe";
        } else {
            bar = x;
        }
        connection.createStatement().execute("SELECT " + bar);
    }

    void constantInLoop(String x) throws SQLException {
        int i = 0;
        String bar = x;
        while (i < 3) {
            i++;
        }
        connection.createStatement().execute("SELECT " + bar);
    }

    void dividedByZero(String x) throws SQLException {
        int z = 0;
        int q = 5 / z;
        String bar = q > 1 ? "safe" : x;
        connection.createStatement().execute("SELECT " + bar);
    }

    void unknownCall(Object o) throws SQLException {
        connection.createStatement().execute("SELECT " + o.hashCode() + String.valueOf(o.toString().length()));
    }

    void fromScanner(Scanner in) throws SQLException {
        connection.createStatement().execute(in.nextLine());
    }

    void looped(String column) throws SQLException {
        String sql = "SELECT ";
        for (int i = 0; i < 3; i++) {
            sql = sql + column + ",";
        }
        connection.createStatement().execute(sql);
    }

    void reassignedParameter(String name, boolean flag) throws SQLException {
        if (flag) {
            name = "x";
        }
        connection.createStatement().execute("SELECT " + name);
    }

    void viaUrlDecoder(String p) throws SQLException, java.io.UnsupportedEncodingException {
        String decoded = java.net.URLDecoder.decode(p, "UTF-8");
        connection.createStatement().execute("SELECT " + decoded);
    }

    void viaVarargsParameter(Object... args) throws SQLException {
        connection.createStatement().execute(String.format("SELECT %s", args));
    }

    void viaBuilderParameter(StringBuilder sb) throws SQLException {
        sb.append("x");
        connection.createStatement().execute(sb.toString());
    }

    void viaConcatOnly(String p) throws SQLException {
        connection.createStatement().execute("SELECT ".concat(p));
    }

    void viaTrimOnly(String p) throws SQLException {
        connection.createStatement().execute(p.trim());
    }

    void viaChainedBuilder(String p) throws SQLException {
        connection.createStatement().execute(new StringBuilder("S").append(p).append("x").toString());
    }

    void manyFragments(String p) throws SQLException {
        connection.createStatement().execute("a1" + p + "a2" + p + "a3" + p + "a4" + p + "a5");
    }

    void longFragment(String p) throws SQLException {
        connection.createStatement().execute("0123456789012345678901234567890123456789012345678901234567890123456789"
                + "0123456789012345678901234567890123456789012345678901234567890123456789"
                + "0123456789012345678901234567890123456789012345678901234567890123456789"
                + "0123456789012345678901234567890123456789012345678901234567890123456789" + p);
    }

    void usesThis(String p) throws SQLException {
        connection.createStatement().execute("S" + p + this);
    }

    void wideThenConstant(String x) throws SQLException {
        long a;
        long b = (a = 7L);
        int n = 1;
        String bar = n > 5000 ? x : "safe";
        connection.createStatement().execute("S" + bar + a + b);
    }

    void staticFieldCondition(String x) throws SQLException {
        String bar = limit > 200 ? x : "safe";
        connection.createStatement().execute("S" + bar);
    }

    void foldsUnknown(String p, String x) throws SQLException {
        String bar = p.length() + 1 > 5000 ? x : "safe";
        connection.createStatement().execute("S" + bar);
    }

    void loopAndConstant(String x) throws SQLException {
        for (int i = 0; i < 3; i++) {
            x.length();
        }
        int n = 1;
        String bar = n > 5000 ? x : "safe";
        connection.createStatement().execute("S" + bar);
    }

    void branches(boolean flag, String x) throws SQLException {
        String sql = flag ? "SELECT " + x : "SELECT 1";
        connection.createStatement().execute(sql);
    }

    void formatMixed(String x, int n) throws SQLException {
        Statement statement = connection.createStatement();
        statement.execute(String.format("SELECT %s, %d", x, n));
    }

    void builderLeftAlone() throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT 1");
        connection.createStatement().execute(sql.toString());
    }

    void otherBuilderIsUnrelated(String x) throws SQLException {
        StringBuilder unrelated = new StringBuilder();
        unrelated.append(x);
        StringBuilder sql = new StringBuilder("SELECT 1");
        connection.createStatement().execute(sql.toString());
    }
}
