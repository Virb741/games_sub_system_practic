import java.time.LocalDate;

public class PlanCatalogAccessPolicy implements AccessPolicy {
    @Override
    public AccessDecision evaluate(Subscription subscription, int gameId, LocalDate currentDate) {
        if (subscription == null) {
            return new AccessDecision(false, "NO_ACTIVE_SUBSCRIPTION");
        }
        subscription.refreshStatus(currentDate);
        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            return new AccessDecision(false, "SUBSCRIPTION_" + subscription.getStatus());
        }
        if (!subscription.getPlan().includesGame(gameId)) {
            return new AccessDecision(false, "GAME_NOT_IN_PLAN");
        }
        return new AccessDecision(true, "ACCESS_GRANTED");
    }
}