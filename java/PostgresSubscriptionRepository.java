import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class PostgresSubscriptionRepository {
    private final String url;
    private final String user;
    private final String password;

    public PostgresSubscriptionRepository(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private SubscriptionStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        return SubscriptionStatus.valueOf(rawStatus.trim().toUpperCase());
    }

    public List<Subscription> loadActiveByUserId(int userId, Map<Integer, SubscriptionPlan> plansById)
            throws SQLException {
        String sql = "SELECT subscription_id, plan_id, status, auto_renew, start_date, end_date "
                + "FROM subscriptions "
                + "WHERE user_id = ? AND status = 'ACTIVE' "
                + "ORDER BY subscription_id DESC";
        List<Subscription> result = new ArrayList<>();

        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int subId = rs.getInt("subscription_id");
                    SubscriptionPlan plan = plansById.get(rs.getInt("plan_id"));
                    Date startSqlDate = rs.getDate("start_date");
                    Date endSqlDate = rs.getDate("end_date");
                    SubscriptionStatus status = parseStatus(rs.getString("status"));
                    if (plan == null || startSqlDate == null || endSqlDate == null || status == null) {
                        continue;
                    }

                    LocalDate startDate = startSqlDate.toLocalDate();
                    LocalDate endDate = endSqlDate.toLocalDate();
                    boolean autoRenew = rs.getBoolean("auto_renew");

                    Subscription sub = new Subscription(subId, userId, plan, startDate, autoRenew);
                    sub.restoreState(plan, status, autoRenew, startDate, endDate);
                    result.add(sub);
                }
            }
        }
        return result;
    }

    public int insertActive(Subscription sub, LocalDate startDate, boolean autoRenew) throws SQLException {
        String sql = "INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date) "
                + "VALUES (?, ?, 'ACTIVE', ?, ?, ?) "
                + "RETURNING subscription_id";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, sub.getUserId());
            ps.setInt(2, sub.getPlan().getId());
            ps.setBoolean(3, autoRenew);
            ps.setDate(4, Date.valueOf(startDate));
            ps.setDate(5, Date.valueOf(sub.getEndDate()));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("subscription_id") : -1;
            }
        }
    }

    public boolean cancelById(int userId, int subscriptionId) throws SQLException {
        String sql = "UPDATE subscriptions "
                + "SET status = 'CANCELLED', auto_renew = FALSE "
                + "WHERE subscription_id = ? AND user_id = ? AND status = 'ACTIVE'";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, subscriptionId);
            ps.setInt(2, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public boolean updateAutoRenewById(int userId, int subscriptionId, boolean autoRenew) throws SQLException {
        String sql = "UPDATE subscriptions "
                + "SET auto_renew = ? "
                + "WHERE subscription_id = ? AND user_id = ? AND status = 'ACTIVE'";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, autoRenew);
            ps.setInt(2, subscriptionId);
            ps.setInt(3, userId);
            return ps.executeUpdate() > 0;
        }
    }

    public int expireOverdue() throws SQLException {
        String sql = "UPDATE subscriptions "
                + "SET status = 'EXPIRED', auto_renew = FALSE "
                + "WHERE status = 'ACTIVE' AND end_date < CURRENT_DATE";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            return ps.executeUpdate();
        }
    }
}