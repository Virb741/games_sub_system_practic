import java.util.Objects;

public final class AccessDecision {
    private final boolean allowed;
    private final String reason;

    public AccessDecision(boolean allowed, String reason) {
        this.allowed = allowed;
        this.reason = reason;
    }

    public boolean isAllowed() {
        return allowed;
    }

    public String getReason() {
        return reason;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AccessDecision)) return false;
        AccessDecision that = (AccessDecision) o;
        return allowed == that.allowed && Objects.equals(reason, that.reason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(allowed, reason);
    }

    @Override
    public String toString() {
        return "AccessDecision[allowed=" + allowed + ", reason=" + reason + "]";
    }
}