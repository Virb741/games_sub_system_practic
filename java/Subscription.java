import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public class Subscription {
    private final int id;
    private final int userId;
    private SubscriptionPlan plan;
    private SubscriptionStatus status;
    private boolean autoRenew;
    private LocalDate startDate;
    private LocalDate endDate;

    public Subscription(
            int id,
            int userId,
            SubscriptionPlan plan,
            LocalDate startDate,
            boolean autoRenew
    ) {
        this.id = id;
        this.userId = userId;
        this.plan = plan;
        this.status = SubscriptionStatus.ACTIVE;
        this.autoRenew = autoRenew;
        this.startDate = startDate;
        this.endDate = startDate.plusDays(plan.getDurationDays());
    }

    public int getId() {
        return id;
    }

    public int getUserId() {
        return userId;
    }

    public SubscriptionPlan getPlan() {
        return plan;
    }

    public SubscriptionStatus getStatus() {
        return status;
    }

    public boolean isAutoRenew() {
        return autoRenew;
    }

    public void setAutoRenew(boolean autoRenew) {
        this.autoRenew = autoRenew;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void refreshStatus(LocalDate currentDate) {
        if (status == SubscriptionStatus.ACTIVE && currentDate.isAfter(endDate)) {
            status = SubscriptionStatus.EXPIRED;
        }
    }

    public void extend(SubscriptionPlan newPlan, LocalDate currentDate, boolean autoRenewFlag) {
        boolean isActive = (status == SubscriptionStatus.ACTIVE) && !endDate.isBefore(currentDate);

        if (!isActive) {
            this.plan = newPlan;
            this.startDate = currentDate;
            this.endDate = currentDate.plusDays(newPlan.getDurationDays());
        } else if (this.plan.getId() == newPlan.getId()) {
            this.startDate = endDate;
            this.endDate = endDate.plusDays(newPlan.getDurationDays());
        } else {
            long remainingDays = ChronoUnit.DAYS.between(currentDate, endDate);
            double oldDailyRate = this.plan.getPrice() / this.plan.getDurationDays();
            double newDailyRate = newPlan.getPrice() / newPlan.getDurationDays();
            long convertedDays = Math.round((remainingDays * oldDailyRate) / newDailyRate);

            this.plan = newPlan;
            this.startDate = currentDate;
            this.endDate = currentDate.plusDays(convertedDays + newPlan.getDurationDays());
        }

        this.autoRenew = autoRenewFlag;
        this.status = SubscriptionStatus.ACTIVE;
    }

    public void cancel() {
        this.status = SubscriptionStatus.CANCELLED;
        this.autoRenew = false;
    }

    public void restoreState(
            SubscriptionPlan plan,
            SubscriptionStatus status,
            boolean autoRenew,
            LocalDate startDate,
            LocalDate endDate
    ) {
        this.plan = plan;
        this.status = status;
        this.autoRenew = autoRenew;
        this.startDate = startDate;
        this.endDate = endDate;
    }
}