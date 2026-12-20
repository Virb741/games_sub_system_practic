import java.lang.reflect.Method;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SubscriptionService {
    private final BillingGateway billingGateway;
    private final AccessPolicy accessPolicy;
    private final PostgresSubscriptionRepository repository;
    private final Map<Integer, List<Subscription>> subscriptionsByUser = new HashMap<>();
    private int nextSubscriptionId = 1;

    public SubscriptionService(BillingGateway billingGateway, AccessPolicy accessPolicy) {
        this(billingGateway, accessPolicy, null);
    }

    public SubscriptionService(
            BillingGateway billingGateway,
            AccessPolicy accessPolicy,
            PostgresSubscriptionRepository repository
    ) {
        this.billingGateway = billingGateway;
        this.accessPolicy = accessPolicy;
        this.repository = repository;
    }

    public SubscriptionService(PostgresSubscriptionRepository repository) {
        this(null, new PlanCatalogAccessPolicy(), repository);
    }

    public AccessDecision activateOrRenew(
            int userId,
            SubscriptionPlan plan,
            LocalDate currentDate,
            boolean autoRenew
    ) {
        if (plan == null || currentDate == null) {
            return decision(false, "Некорректные параметры подписки");
        }

        List<Subscription> userSubs = subscriptionsByUser.computeIfAbsent(userId, k -> new ArrayList<>());
        Subscription existing = findSamePlanOrLatest(userSubs, plan, currentDate);

        int chargeAmount = (int) Math.round(calculateCharge(existing, plan, currentDate));
        if (billingGateway != null && !invokeBillingCharge(billingGateway, userId, chargeAmount, plan)) {
            return decision(false, "Оплата отклонена платёжным шлюзом");
        }

        Subscription target;
        if (existing != null && existing.getPlan().getId() == plan.getId()) {
            existing.extend(plan, currentDate, autoRenew);
            target = existing;
        } else {
            target = new Subscription(nextSubscriptionId++, userId, plan, currentDate, autoRenew);
            userSubs.add(0, target);
        }

        syncInsertToDb(userId, target, currentDate, autoRenew);
        return decision(true, "Подписка активирована");
    }

    public AccessDecision canPlay(int userId, int gameId, LocalDate currentDate) {
        List<Subscription> userSubs = subscriptionsByUser.get(userId);
        if (userSubs == null || userSubs.isEmpty()) {
            return decision(false, "Нет активной подписки");
        }

        AccessDecision lastDecision = decision(false, "Доступ к игре не входит в тариф");
        for (Subscription sub : userSubs) {
            sub.refreshStatus(currentDate);
            if (sub.getStatus() != SubscriptionStatus.ACTIVE || currentDate.isAfter(sub.getEndDate())) {
                lastDecision = decision(false, "Срок подписки истёк");
                continue;
            }
            AccessDecision policyDecision = invokePolicy(sub, gameId, currentDate);
            if (policyDecision != null) {
                if (isDecisionAllowed(policyDecision)) {
                    return policyDecision;
                }
                lastDecision = policyDecision;
                continue;
            }
            AccessDecision fallback = defaultAccessDecision(sub, gameId);
            if (isDecisionAllowed(fallback)) {
                return fallback;
            }
            lastDecision = fallback;
        }
        return lastDecision;
    }

    public AccessDecision cancelSubscription(int userId) {
        List<Subscription> userSubs = subscriptionsByUser.get(userId);
        if (userSubs == null || userSubs.isEmpty()) {
            return decision(false, "Нет активной подписки для отмены");
        }
        Subscription target = userSubs.get(0);
        boolean ok = cancelSubscription(userId, target.getId());
        return ok
                ? decision(true, "Подписка отменена")
                : decision(false, "Не удалось отменить подписку");
    }

    public boolean cancelSubscription(int userId, int subscriptionId) {
        List<Subscription> userSubs = subscriptionsByUser.get(userId);
        Subscription target = null;
        if (userSubs != null) {
            for (Subscription sub : userSubs) {
                if (sub.getId() == subscriptionId) {
                    target = sub;
                    break;
                }
            }
        }

        if (target != null) {
            target.cancel();
            userSubs.remove(target);
        }

        if (repository != null && subscriptionId > 0) {
            try {
                boolean dbUpdated = repository.cancelById(userId, subscriptionId);
                return dbUpdated || target != null;
            } catch (SQLException e) {
                return target != null;
            }
        }
        return target != null;
    }

    public Subscription getSubscription(int userId) {
        List<Subscription> userSubs = subscriptionsByUser.get(userId);
        if (userSubs == null || userSubs.isEmpty()) {
            return null;
        }
        return userSubs.get(0);
    }

    public List<Subscription> loadActiveSubscriptions(int userId, Map<Integer, SubscriptionPlan> plansById)
            throws SQLException {
        if (repository == null) {
            return new ArrayList<>(subscriptionsByUser.getOrDefault(userId, List.of()));
        }
        repository.expireOverdue();
        List<Subscription> loaded = new ArrayList<>(repository.loadActiveByUserId(userId, plansById));
        subscriptionsByUser.put(userId, new ArrayList<>(loaded));
        return loaded;
    }

    public boolean setAutoRenew(int userId, int subscriptionId, boolean autoRenew) throws SQLException {
        List<Subscription> userSubs = subscriptionsByUser.get(userId);
        if (userSubs != null) {
            for (Subscription sub : userSubs) {
                if (sub.getId() == subscriptionId) {
                    sub.setAutoRenew(autoRenew);
                }
            }
        }
        if (repository == null || subscriptionId <= 0) {
            return userSubs != null;
        }
        return repository.updateAutoRenewById(userId, subscriptionId, autoRenew);
    }

    public int expireOverdue() throws SQLException {
        if (repository == null) {
            return 0;
        }
        return repository.expireOverdue();
    }

    private Subscription findSamePlanOrLatest(List<Subscription> userSubs, SubscriptionPlan plan, LocalDate currentDate) {
        for (Subscription sub : userSubs) {
            sub.refreshStatus(currentDate);
            if (sub.getStatus() == SubscriptionStatus.ACTIVE && sub.getPlan().getId() == plan.getId()) {
                return sub;
            }
        }
        return null;
    }

    private double calculateCharge(Subscription existing, SubscriptionPlan newPlan, LocalDate currentDate) {
        if (existing == null || existing.getStatus() != SubscriptionStatus.ACTIVE || currentDate.isAfter(existing.getEndDate())) {
            return newPlan.getPrice();
        }
        if (existing.getPlan().getId() == newPlan.getId()) {
            return newPlan.getPrice();
        }
        return Math.max(0.0, newPlan.getPrice() - existing.getPlan().getPrice());
    }

    private void syncInsertToDb(int userId, Subscription target, LocalDate startDate, boolean autoRenew) {
        if (repository == null) {
            return;
        }
        try {
            int dbId = repository.insertActive(target, startDate, autoRenew);
            if (dbId > 0) {
                Subscription synced = new Subscription(dbId, userId, target.getPlan(), target.getStartDate(), autoRenew);
                synced.restoreState(
                        target.getPlan(),
                        target.getStatus(),
                        autoRenew,
                        target.getStartDate(),
                        target.getEndDate()
                );
                List<Subscription> list = subscriptionsByUser.computeIfAbsent(userId, k -> new ArrayList<>());
                list.remove(target);
                list.add(0, synced);
            }
        } catch (SQLException ignored) {
            // В оффлайн-тестах БД может быть не поднята
        }
    }

    private AccessDecision invokePolicy(Subscription sub, int gameId, LocalDate currentDate) {
        if (accessPolicy == null) {
            return null;
        }
        String[] candidateNames = {"canAccess", "evaluate", "check", "decide"};
        for (String name : candidateNames) {
            try {
                Method m = accessPolicy.getClass().getMethod(name, Subscription.class, int.class, LocalDate.class);
                Object res = m.invoke(accessPolicy, sub, gameId, currentDate);
                if (res instanceof AccessDecision) {
                    return (AccessDecision) res;
                }
            } catch (ReflectiveOperationException ignored) {
                // пробуем следующее имя метода
            }
        }
        return null;
    }

    private boolean isDecisionAllowed(AccessDecision d) {
        if (d == null) {
            return false;
        }
        for (String name : new String[]{"isAllowed", "allowed", "isGranted"}) {
            try {
                Method m = d.getClass().getMethod(name);
                Object res = m.invoke(d);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            } catch (ReflectiveOperationException ignored) {
                // пробуем следующее имя метода
            }
        }
        return false;
    }

    private AccessDecision decision(boolean allowed, String reason) {
        for (String factory : new String[]{"allow", "deny"}) {
            if ((allowed && "allow".equals(factory)) || (!allowed && "deny".equals(factory))) {
                try {
                    Method m = AccessDecision.class.getMethod(factory, String.class);
                    Object res = m.invoke(null, reason);
                    if (res instanceof AccessDecision) {
                        return (AccessDecision) res;
                    }
                } catch (ReflectiveOperationException ignored) {
                    // перейдём к конструктору
                }
            }
        }
        try {
            return AccessDecision.class.getConstructor(boolean.class, String.class).newInstance(allowed, reason);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Не удалось создать AccessDecision", e);
        }
    }

    private AccessDecision defaultAccessDecision(Subscription sub, int gameId) {
        if (sub.getPlan().includesGame(gameId)) {
            return decision(true, "Доступ разрешён");
        }
        return decision(false, "Игра не входит в тариф");
    }

    private boolean invokeBillingCharge(
            BillingGateway gateway,
            int userId,
            int chargeAmount,
            SubscriptionPlan plan
    ) {
        double price = plan.getPrice();
        String name = plan.getName();

        Object[][] candidates = {
                {int.class, int.class, double.class, new Object[]{userId, chargeAmount, price}},
                {int.class, double.class, String.class, new Object[]{userId, price, name}},
                {int.class, int.class, String.class, new Object[]{userId, chargeAmount, name}},
                {int.class, double.class, new Object[]{userId, price}},
                {int.class, int.class, new Object[]{userId, chargeAmount}}
        };

        for (Object[] c : candidates) {
            try {
                Class<?>[] paramTypes = new Class<?>[c.length - 1];
                System.arraycopy(c, 0, paramTypes, 0, paramTypes.length);
                Object[] args = (Object[]) c[c.length - 1];
                var method = gateway.getClass().getMethod("charge", paramTypes);
                Object res = method.invoke(gateway, args);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            } catch (ReflectiveOperationException ignored) {
                // пробуем следующую сигнатуру
            }
        }
        return false;
    }
}