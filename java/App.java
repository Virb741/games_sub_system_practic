import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

public class App {
    private static final String DEFAULT_DB_URL = "jdbc:postgresql://localhost:5432/games_sub_db";
    private static final String DEFAULT_DB_USER = "postgres";
    private static final String DEFAULT_DB_PASS = "postgres";

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        Map<Integer, SubscriptionPlan> plans = createPlans();
        int currentUserId = 1;

        PostgresSubscriptionRepository repo = createRepositoryFromEnv();
        List<Subscription> activeSubscriptions = new ArrayList<>();

        if (repo != null) {
            try {
                int expired = repo.expireOverdue();
                activeSubscriptions = new ArrayList<>(repo.loadActiveByUserId(currentUserId, plans));
                System.out.println("[DB] Подключено к PostgreSQL. Просрочено: " + expired
                        + ", активных подписок: " + activeSubscriptions.size());
            } catch (SQLException e) {
                System.out.println("[DB WARNING] БД недоступна, работа в памяти: " + e.getMessage());
                repo = null;
            }
        }

        while (true) {
            printMenu(currentUserId, activeSubscriptions);
            String choice = scanner.nextLine().trim();

            switch (choice) {
                case "1":
                    connectSubscription(scanner, plans, currentUserId, repo, activeSubscriptions);
                    break;
                case "2":
                    cancelSelectedSubscription(scanner, currentUserId, repo, activeSubscriptions);
                    break;
                case "3":
                    printActiveSubscriptions(currentUserId, activeSubscriptions);
                    break;
                case "4":
                    toggleAutoRenew(scanner, currentUserId, repo, activeSubscriptions);
                    break;
                case "5":
                    currentUserId = switchUser(scanner, plans, repo, activeSubscriptions, currentUserId);
                    break;
                case "6":
                    refreshFromDb(currentUserId, plans, repo, activeSubscriptions);
                    break;
                case "7":
                    runTestsReport();
                    break;
                case "0":
                    System.out.println("Выход.");
                    return;
                default:
                    System.out.println("Неизвестный пункт меню.");
                    break;
            }
        }
    }

    private static void printMenu(int userId, List<Subscription> activeSubscriptions) {
        System.out.println("\n=== Пользователь #" + userId + " | Активных подписок: " + activeSubscriptions.size() + " ===");
        System.out.println("1. Подключить подписку (добавить в список)");
        System.out.println("2. Отключить выбранную подписку");
        System.out.println("3. Показать список активных подписок");
        System.out.println("4. Переключить автопродление у выбранной подписки");
        System.out.println("5. Сменить пользователя");
        System.out.println("6. Перечитать список из БД");
        System.out.println("7. Запустить тесты (T1-T9)");
        System.out.println("0. Выход");
        System.out.print("Выбор: ");
    }

    private static void runTestsReport() {
        System.out.println("\n--- Запуск TestReport ---");
        try {
            TestReport.main(new String[0]);
        } catch (Throwable t) {
            System.out.println("[TEST ERROR] " + t.getMessage());
        }
        System.out.println("--- Конец отчёта ---");
    }

    private static void connectSubscription(
            Scanner scanner,
            Map<Integer, SubscriptionPlan> plans,
            int userId,
            PostgresSubscriptionRepository repo,
            List<Subscription> activeSubscriptions
    ) {
        System.out.println("Доступные тарифы:");
        for (SubscriptionPlan plan : plans.values()) {
            System.out.printf("  %d. %s (%d дн., %.2f)%n",
                    plan.getId(), plan.getName(), plan.getDurationDays(), plan.getPrice());
        }
        System.out.print("ID тарифа: ");
        Integer planId = readInt(scanner);
        if (planId == null || !plans.containsKey(planId)) {
            System.out.println("Некорректный тариф.");
            return;
        }

        boolean alreadyActive = activeSubscriptions.stream()
                .anyMatch(s -> s.getPlan().getId() == planId);
        if (alreadyActive) {
            System.out.println("Тариф " + plans.get(planId).getName()
                    + " уже активен. Сначала отключите его или выберите другой.");
            return;
        }

        System.out.print("Автопродление (1 - да, 0 - нет): ");
        Integer autoRenewChoice = readInt(scanner);
        boolean autoRenew = autoRenewChoice != null && autoRenewChoice == 1;

        LocalDate startDate = LocalDate.now();
        SubscriptionPlan plan = plans.get(planId);
        int tempId = -(activeSubscriptions.size() + 1);
        Subscription sub = new Subscription(tempId, userId, plan, startDate, autoRenew);

        if (repo != null) {
            try {
                int dbId = repo.insertActive(sub, startDate, autoRenew);
                activeSubscriptions.clear();
                activeSubscriptions.addAll(repo.loadActiveByUserId(userId, plans));
                System.out.println("Подписка добавлена в БД (ID #" + dbId + ").");
                return;
            } catch (SQLException e) {
                System.out.println("[DB WARNING] Не удалось сохранить в БД: " + e.getMessage());
            }
        }

        activeSubscriptions.add(0, sub);
        System.out.println("Подписка добавлена в память.");
    }

    private static void cancelSelectedSubscription(
            Scanner scanner,
            int userId,
            PostgresSubscriptionRepository repo,
            List<Subscription> activeSubscriptions
    ) {
        Subscription selected = pickSubscription(scanner, userId, activeSubscriptions, "отключения");
        if (selected == null) {
            return;
        }

        if (repo != null && selected.getId() > 0) {
            try {
                boolean updated = repo.cancelById(userId, selected.getId());
                if (!updated) {
                    System.out.println("В БД подписка #" + selected.getId() + " уже не активна или не найдена.");
                    return;
                }
            } catch (SQLException e) {
                System.out.println("[DB WARNING] Не удалось отключить в БД: " + e.getMessage());
                return;
            }
        }

        activeSubscriptions.remove(selected);
        System.out.println("Подписка #" + selected.getId() + " (" + selected.getPlan().getName() + ") отключена.");
    }

    private static void toggleAutoRenew(
            Scanner scanner,
            int userId,
            PostgresSubscriptionRepository repo,
            List<Subscription> activeSubscriptions
    ) {
        Subscription selected = pickSubscription(scanner, userId, activeSubscriptions, "изменения автопродления");
        if (selected == null) {
            return;
        }

        boolean nextValue = !selected.isAutoRenew();
        if (repo != null && selected.getId() > 0) {
            try {
                boolean updated = repo.updateAutoRenewById(userId, selected.getId(), nextValue);
                if (!updated) {
                    System.out.println("В БД подписка #" + selected.getId() + " не обновлена.");
                    return;
                }
            } catch (SQLException e) {
                System.out.println("[DB WARNING] Не удалось обновить автопродление в БД: " + e.getMessage());
                return;
            }
        }

        selected.setAutoRenew(nextValue);
        System.out.println("Автопродление для #" + selected.getId() + ": " + (nextValue ? "ВКЛ" : "ВЫКЛ"));
    }

    private static void printActiveSubscriptions(int userId, List<Subscription> activeSubscriptions) {
        System.out.println("Активные подписки пользователя #" + userId + ":");
        if (activeSubscriptions.isEmpty()) {
            System.out.println("  (пусто)");
            return;
        }
        for (int i = 0; i < activeSubscriptions.size(); i++) {
            Subscription s = activeSubscriptions.get(i);
            System.out.printf("  [%d] ID #%d | %s | до %s | автопродление: %s%n",
                    i + 1,
                    s.getId(),
                    s.getPlan().getName(),
                    s.getEndDate(),
                    s.isAutoRenew() ? "ДА" : "НЕТ");
        }
    }

    private static Subscription pickSubscription(
            Scanner scanner,
            int userId,
            List<Subscription> list,
            String actionLabel
    ) {
        if (list.isEmpty()) {
            System.out.println("Нет активных подписок для " + actionLabel + ".");
            return null;
        }
        printActiveSubscriptions(userId, list);
        System.out.print("Выберите номер [1-" + list.size() + "] или 0 для отмены: ");
        Integer idx = readInt(scanner);
        if (idx == null || idx == 0) {
            return null;
        }
        if (idx < 1 || idx > list.size()) {
            System.out.println("Неверный номер.");
            return null;
        }
        return list.get(idx - 1);
    }

    private static int switchUser(
            Scanner scanner,
            Map<Integer, SubscriptionPlan> plans,
            PostgresSubscriptionRepository repo,
            List<Subscription> activeSubscriptions,
            int currentUserId
    ) {
        System.out.print("Новый user_id (сейчас " + currentUserId + "): ");
        Integer newUserId = readInt(scanner);
        if (newUserId == null || newUserId <= 0) {
            System.out.println("Некорректный ID.");
            return currentUserId;
        }
        refreshFromDb(newUserId, plans, repo, activeSubscriptions);
        return newUserId;
    }

    private static void refreshFromDb(
            int userId,
            Map<Integer, SubscriptionPlan> plans,
            PostgresSubscriptionRepository repo,
            List<Subscription> activeSubscriptions
    ) {
        activeSubscriptions.clear();
        if (repo == null) {
            System.out.println("БД не подключена, список очищен.");
            return;
        }
        try {
            repo.expireOverdue();
            activeSubscriptions.addAll(repo.loadActiveByUserId(userId, plans));
            System.out.println("Загружено из БД активных подписок: " + activeSubscriptions.size());
        } catch (SQLException e) {
            System.out.println("[DB WARNING] Ошибка чтения из БД: " + e.getMessage());
        }
    }

    private static Integer readInt(Scanner scanner) {
        try {
            return Integer.parseInt(scanner.nextLine().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static PostgresSubscriptionRepository createRepositoryFromEnv() {
        String url = envOrDefault("DB_URL", DEFAULT_DB_URL);
        String user = envOrDefault("DB_USER", DEFAULT_DB_USER);
        String pass = envOrDefault("DB_PASS", DEFAULT_DB_PASS);
        return new PostgresSubscriptionRepository(url, user, pass);
    }

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static Map<Integer, SubscriptionPlan> createPlans() {
        Map<Integer, SubscriptionPlan> map = new LinkedHashMap<>();
        map.put(1, new SubscriptionPlan(1, "Basic", 299.0, 30, Set.of(1)));
        map.put(2, new SubscriptionPlan(2, "Pro", 599.0, 30, Set.of(1, 2)));
        map.put(3, new SubscriptionPlan(3, "Annual", 4990.0, 365, Set.of(1, 2, 3)));
        return map;
    }
}