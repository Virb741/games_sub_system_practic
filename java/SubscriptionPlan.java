import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class SubscriptionPlan {
    private final int id;
    private final String name;
    private final double price;
    private final int durationDays;
    private final Set<Integer> includedGameIds;

    public SubscriptionPlan(
            int id,
            String name,
            double price,
            int durationDays,
            Set<Integer> includedGameIds
    ) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.durationDays = durationDays;
        this.includedGameIds = Collections.unmodifiableSet(new HashSet<>(includedGameIds));
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public double getPrice() {
        return price;
    }

    public int getDurationDays() {
        return durationDays;
    }

    public boolean includesGame(int gameId) {
        return includedGameIds.contains(gameId);
    }
}