public interface BillingGateway {
    boolean charge(int userId, int planId, double amount);
}