// import java.time.LocalDate;
// import java.util.Arrays;
// import java.util.Collections;
// import java.util.HashMap;
// import java.util.HashSet;
// import java.util.Map;
// import java.util.Objects;
// import java.util.Set;

// public class SubscriptionSystem {

//     public enum SubscriptionStatus {
//         PENDING,
//         ACTIVE,
//         EXPIRED,
//         CANCELLED
//     }

//     public static final class AccessDecision {
//         private final boolean allowed;
//         private final String reason;

//         public AccessDecision(boolean allowed, String reason) {
//             this.allowed = allowed;
//             this.reason = reason;
//         }

//         public boolean isAllowed() {
//             return allowed;
//         }

//         public String getReason() {
//             return reason;
//         }

//         @Override
//         public boolean equals(Object o) {
//             if (this == o) return true;
//             if (!(o instanceof AccessDecision)) return false;
//             AccessDecision that = (AccessDecision) o;
//             return allowed == that.allowed && Objects.equals(reason, that.reason);
//         }

//         @Override
//         public int hashCode() {
//             return Objects.hash(allowed, reason);
//         }

//         @Override
//         public String toString() {
//             return "AccessDecision[allowed=" + allowed + ", reason=" + reason + "]";
//         }
//     }

//     public interface AccessPolicy {
//         AccessDecision evaluate(Subscription subscription, int gameId, LocalDate currentDate);
//     }

//     public interface BillingGateway {
//         boolean charge(int userId, int planId, double amount);
//     }

//     public static class SubscriptionPlan {
//         private final int id;
//         private final String name;
//         private final double price;
//         private final int durationDays;
//         private final Set<Integer> includedGameIds;

//         public SubscriptionPlan(
//                 int id,
//                 String name,
//                 double price,
//                 int durationDays,
//                 Set<Integer> includedGameIds
//         ) {
//             this.id = id;
//             this.name = name;
//             this.price = price;
//             this.durationDays = durationDays;
//             this.includedGameIds = Collections.unmodifiableSet(new HashSet<>(includedGameIds));
//         }

//         public int getId() {
//             return id;
//         }

//         public String getName() {
//             return name;
//         }

//         public double getPrice() {
//             return price;
//         }

//         public int getDurationDays() {
//             return durationDays;
//         }

//         public boolean includesGame(int gameId) {
//             return includedGameIds.contains(gameId);
//         }
//     }

//     public static class Subscription {
//         private final int id;
//         private final int userId;
//         private SubscriptionPlan plan;
//         private SubscriptionStatus status;
//         private boolean autoRenew;
//         private LocalDate startDate;
//         private LocalDate endDate;

//         public Subscription(
//                 int id,
//                 int userId,
//                 SubscriptionPlan plan,
//                 LocalDate startDate,
//                 boolean autoRenew
//         ) {
//             this.id = id;
//             this.userId = userId;
//             this.plan = plan;
//             this.status = SubscriptionStatus.ACTIVE;
//             this.autoRenew = autoRenew;
//             this.startDate = startDate;
//             this.endDate = startDate.plusDays(plan.getDurationDays());
//         }

//         public int getUserId() {
//             return userId;
//         }

//         public SubscriptionPlan getPlan() {
//             return plan;
//         }

//         public SubscriptionStatus getStatus() {
//             return status;
//         }

//         public LocalDate getEndDate() {
//             return endDate;
//         }

//         public void refreshStatus(LocalDate currentDate) {
//             if (status == SubscriptionStatus.ACTIVE && currentDate.isAfter(endDate)) {
//                 status = SubscriptionStatus.EXPIRED;
//             }
//         }

//         public void extend(SubscriptionPlan newPlan, LocalDate currentDate, boolean autoRenewFlag) {
//             LocalDate baseDate = endDate.isBefore(currentDate) ? currentDate : endDate;
//             this.plan = newPlan;
//             this.startDate = baseDate;
//             this.endDate = baseDate.plusDays(newPlan.getDurationDays());
//             this.autoRenew = autoRenewFlag;
//             this.status = SubscriptionStatus.ACTIVE;
//         }
//     }

//     public static class PlanCatalogAccessPolicy implements AccessPolicy {
//         @Override
//         public AccessDecision evaluate(Subscription subscription, int gameId, LocalDate currentDate) {
//             if (subscription == null) {
//                 return new AccessDecision(false, "NO_ACTIVE_SUBSCRIPTION");
//             }
//             subscription.refreshStatus(currentDate);
//             if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
//                 return new AccessDecision(false, "SUBSCRIPTION_" + subscription.getStatus());
//             }
//             if (!subscription.getPlan().includesGame(gameId)) {
//                 return new AccessDecision(false, "GAME_NOT_IN_PLAN");
//             }
//             return new AccessDecision(true, "ACCESS_GRANTED");
//         }
//     }

//     public static class SubscriptionService {
//         private final BillingGateway billingGateway;
//         private final AccessPolicy accessPolicy;
//         private final Map<Integer, Subscription> activeByUser = new HashMap<>();
//         private int sequence = 1;

//         public SubscriptionService(BillingGateway billingGateway, AccessPolicy accessPolicy) {
//             this.billingGateway = billingGateway;
//             this.accessPolicy = accessPolicy;
//         }

//         public AccessDecision activateOrRenew(
//                 int userId,
//                 SubscriptionPlan plan,
//                 LocalDate currentDate,
//                 boolean autoRenew
//         ) {
//             if (!billingGateway.charge(userId, plan.getId(), plan.getPrice())) {
//                 return new AccessDecision(false, "PAYMENT_FAILED");
//             }
//             Subscription existing = activeByUser.get(userId);
//             if (existing == null) {
//                 Subscription created = new Subscription(sequence++, userId, plan, currentDate, autoRenew);
//                 activeByUser.put(userId, created);
//                 return new AccessDecision(true, "SUBSCRIPTION_CREATED");
//             }
//             existing.extend(plan, currentDate, autoRenew);
//             return new AccessDecision(true, "SUBSCRIPTION_UPDATED");
//         }

//         public AccessDecision canPlay(int userId, int gameId, LocalDate currentDate) {
//             return accessPolicy.evaluate(activeByUser.get(userId), gameId, currentDate);
//         }
//     }

//     public static void main(String[] args) {
//         Set<Integer> basicGames = new HashSet<>(Arrays.asList(101, 102));
//         SubscriptionPlan basic = new SubscriptionPlan(1, "Basic", 599.0, 30, basicGames);
//         BillingGateway gateway = (userId, planId, amount) -> amount > 0;
//         SubscriptionService service = new SubscriptionService(gateway, new PlanCatalogAccessPolicy());

//         LocalDate today = LocalDate.of(2026, 12, 19);
//         System.out.println("Activate: " + service.activateOrRenew(1, basic, today, true));
//         System.out.println("Game 101: " + service.canPlay(1, 101, today));
//         System.out.println("Game 103: " + service.canPlay(1, 103, today));
//         System.out.println("Renew: " + service.activateOrRenew(1, basic, today, true));
//         System.out.println("After expiry: " + service.canPlay(1, 101, today.plusDays(70)));
//     }
// }