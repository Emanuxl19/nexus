package fixtures.sqlflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/** Fixture for SQL data-flow tests: some methods build SQL from untrusted input, others do not. */
public class QueryRepository {

    private final Connection connection;
    private final String tableName = "users";

    public QueryRepository(Connection connection) {
        this.connection = connection;
    }

    public void concatenated(String name) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT id FROM users WHERE name = '" + name + "'");
        }
    }

    public void viaBuilder(String column, boolean desc) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT id FROM users ORDER BY ");
        sql.append(column);
        if (desc) {
            sql.append(" DESC");
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery(sql.toString());
        }
    }

    public void viaFormat(String id) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(String.format("DELETE FROM users WHERE id = %s", id));
        }
    }

    public void direct(String sql) throws SQLException {
        connection.prepareStatement(sql).close();
    }

    public void fromReader(BufferedReader reader) throws SQLException, IOException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SELECT * FROM t WHERE c = " + reader.readLine());
        }
    }

    public void numeric(long id, int limit) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT id FROM users WHERE id = " + id + " LIMIT " + limit);
        }
    }

    public void constant() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT id FROM users");
        }
    }

    public void prepared(String name) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT id FROM users WHERE name = ?")) {
            statement.setString(1, name);
            statement.executeQuery();
        }
    }

    public void fromField() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT id FROM " + tableName);
        }
    }
}
