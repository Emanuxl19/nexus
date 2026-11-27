package fixtures.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.springframework.transaction.annotation.Transactional;

/** Data-access fixture. The secret-looking strings are fake and exist to prove they are not exported. */
public class OrderRepository {

    private static final String PASSWORD = "S3cr3t-Pa55w0rd!";

    private final Connection connection;

    public OrderRepository(Connection connection) {
        this.connection = connection;
    }

    @Transactional
    public String findCustomer(long orderId) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT customer FROM orders WHERE id = ?")) {
            statement.setLong(1, orderId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    public String lookupByKey() {
        return "SELECT id FROM users WHERE api_key = 'AKIA-FAKE-KEY-123' AND password=hunter2";
    }

    public String connectionUrl() {
        return "jdbc:postgresql://admin:" + PASSWORD + "@db.internal/prod";
    }

    public String cleanupCommand() {
        return "rm -rf / --no-preserve-root";
    }
}
