import java.time.LocalDate;

public interface AccessPolicy {
    AccessDecision evaluate(Subscription subscription, int gameId, LocalDate currentDate);
}