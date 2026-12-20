import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class TestReport {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        LocalDate today = LocalDate.of(2026, 12, 20);

        SubscriptionPlan basic = new SubscriptionPlan(1, "Basic", 299.0, 30, Set.of(101, 102));
        SubscriptionPlan pro = new SubscriptionPlan(2, "Pro", 599.0, 30, Set.of(101, 102, 103));
        SubscriptionPlan annual = new SubscriptionPlan(3, "Annual", 4990.0, 365, Set.of(101, 102, 103));

        System.out.println("=== ЗАПУСК ОТЧЁТА ТЕСТОВ T1-T9 ===");

        // T1: Успешная активация подписки через рабочий биллинг
        runTest("T1", "Активация Basic при рабочем BillingGateway", () -> {
            BillingGateway okGateway = createGateway(true);
            SubscriptionService service = new SubscriptionService(okGateway, new PlanCatalogAccessPolicy());
            AccessDecision res = service.activateOrRenew(1, basic, today, true);
            assertTrue(isAllowed(res), "Ожидалось разрешение активации");
            assertNotNull(service.getSubscription(1), "Подписка должна появиться у пользователя #1");
        });

        // T2: Отказ активации при сбое биллинга
        runTest("T2", "Отказ активации при сбое BillingGateway", () -> {
            BillingGateway failGateway = createGateway(false);
            SubscriptionService service = new SubscriptionService(failGateway, new PlanCatalogAccessPolicy());
            AccessDecision res = service.activateOrRenew(2, basic, today, true);
            assertFalse(isAllowed(res), "Ожидался отказ при неуспешной оплате");
            assertNull(service.getSubscription(2), "Подписка не должна создаваться при сбое оплаты");
        });

        // T3: Доступ к игре, входящей в тариф Basic
        runTest("T3", "Доступ к игре 101 по тарифу Basic", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(1, basic, today, true);
            AccessDecision res = service.canPlay(1, 101, today);
            assertTrue(isAllowed(res), "Игра 101 должна быть доступна по Basic");
        });

        // T4: Запрет доступа к игре вне тарифа Basic
        runTest("T4", "Запрет доступа к игре 103 по тарифу Basic", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(1, basic, today, true);
            AccessDecision res = service.canPlay(1, 103, today);
            assertFalse(isAllowed(res), "Игра 103 не должна быть доступна по Basic");
        });

        // T5: Истечение срока подписки блокирует доступ
        runTest("T5", "Блокировка доступа после истечения срока", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(1, basic, today, false);
            AccessDecision res = service.canPlay(1, 101, today.plusDays(70));
            assertFalse(isAllowed(res), "Доступ должен быть закрыт после окончания срока");
        });

        // T6: Отмена подписки блокирует доступ и выключает автопродление
        runTest("T6", "Отмена подписки выключает автопродление и доступ", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(1, basic, today, true);
            AccessDecision cancelRes = service.cancelSubscription(1);
            assertTrue(isAllowed(cancelRes), "Отмена должна вернуть успешное решение");
            assertNull(service.getSubscription(1), "После отмены активная подписка не должна оставаться");
            AccessDecision playRes = service.canPlay(1, 101, today);
            assertFalse(isAllowed(playRes), "После отмены доступ к игре должен быть закрыт");
        });

        // T7: Апгрейд с Basic на Pro с сохранением/пересчётом срока
        runTest("T7", "Апгрейд с Basic на Pro с пересчётом даты окончания", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(3, basic, today, true);
            LocalDate basicEnd = service.getSubscription(3).getEndDate();

            AccessDecision upgradeRes = service.activateOrRenew(3, pro, today, true);
            assertTrue(isAllowed(upgradeRes), "Апгрейд должен пройти успешно");

            Subscription current = service.getSubscription(3);
            assertNotNull(current, "Подписка после апгрейда не должна быть null");
            assertEquals(2, current.getPlan().getId(), "Тариф должен стать Pro (id=2)");
            assertTrue(!current.getEndDate().isBefore(basicEnd), "Дата окончания не должна уехать раньше базовой");
        });

        // T8: Мультиподписка — одновременная работа разных тарифов и точечная отмена по ID
        runTest("T8", "Мультиподписка: два тарифа у пользователя + отмена по subscriptionId", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(4, basic, today, true);
            service.activateOrRenew(4, annual, today, false);

            List<Subscription> list = getInternalUserSubs(service, 4);
            assertTrue(list.size() >= 2, "Ожидалось минимум 2 подписки у пользователя #4");

            Subscription first = list.get(0);
            Subscription second = list.get(1);
            boolean removed = service.cancelSubscription(4, first.getId());
            assertTrue(removed, "Отмена по ID должна вернуть true");

            List<Subscription> after = getInternalUserSubs(service, 4);
            assertEquals(1, after.size(), "После отмены одной подписки должна остаться ровно одна");
            assertEquals(second.getId(), after.get(0).getId(), "Вторая подписка должна сохраниться");
        });

        // T9: Переключение автопродления у конкретной подписки
        runTest("T9", "Переключение autoRenew у выбранной подписки", () -> {
            SubscriptionService service = new SubscriptionService(createGateway(true), new PlanCatalogAccessPolicy());
            service.activateOrRenew(5, pro, today, true);
            Subscription sub = service.getSubscription(5);
            assertNotNull(sub, "Подписка #5 должна существовать");
            assertTrue(sub.isAutoRenew(), "Изначально autoRenew должен быть true");

            try {
                boolean updated = service.setAutoRenew(5, sub.getId(), false);
                assertTrue(updated, "setAutoRenew должен вернуть true");
                assertFalse(sub.isAutoRenew(), "autoRenew должен стать false");
            } catch (Exception e) {
                throw new AssertionError("Ошибка setAutoRenew: " + e.getMessage(), e);
            }
        });

        System.out.println("------------------------------------");
        System.out.println("ИТОГ: ПРОЙДЕНО " + passed + ", УПАЛО " + failed);
        if (failed > 0) {
            return;
        }
    }

    private static void runTest(String code, String title, Runnable body) {
        try {
            body.run();
            passed++;
            System.out.println("[PASS] " + code + " — " + title);
        } catch (Throwable t) {
            failed++;
            System.out.println("[FAIL] " + code + " — " + title + " :: " + t.getMessage());
        }
    }

    private static BillingGateway createGateway(boolean allowCharge) {
        if (!BillingGateway.class.isInterface()) {
            try {
                Constructor<BillingGateway> ctor = BillingGateway.class.getDeclaredConstructor();
                ctor.setAccessible(true);
                return ctor.newInstance();
            } catch (Exception ignored) {
                // пробуем прокси ниже
            }
        }
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            Class<?> ret = method.getReturnType();
            if ("charge".equals(name)) {
                if (ret == boolean.class || ret == Boolean.class) {
                    return allowCharge;
                }
            }
            if (ret == boolean.class || ret == Boolean.class) {
                return allowCharge;
            }
            if (ret == int.class) {
                return 0;
            }
            if (ret == double.class) {
                return 0.0;
            }
            return null;
        };
        Class<?>[] interfaces = BillingGateway.class.isInterface()
                ? new Class<?>[]{BillingGateway.class}
                : BillingGateway.class.getInterfaces();
        if (interfaces.length == 0) {
            throw new IllegalStateException("Не удалось создать заглушку BillingGateway");
        }
        return (BillingGateway) Proxy.newProxyInstance(
                BillingGateway.class.getClassLoader(),
                interfaces,
                handler
        );
    }

    private static boolean isAllowed(AccessDecision decision) {
        if (decision == null) {
            return false;
        }
        for (String methodName : new String[]{"isAllowed", "allowed", "isGranted"}) {
            try {
                Method m = decision.getClass().getMethod(methodName);
                Object res = m.invoke(decision);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        for (String fieldName : new String[]{"allowed", "isAllowed", "granted"}) {
            try {
                Field f = decision.getClass().getDeclaredField(fieldName);
                f.setAccessible(true);
                Object res = f.get(decision);
                if (res instanceof Boolean) {
                    return (Boolean) res;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<Subscription> getInternalUserSubs(SubscriptionService service, int userId) {
        try {
            Field f = SubscriptionService.class.getDeclaredField("subscriptionsByUser");
            f.setAccessible(true);
            Object mapObj = f.get(service);
            if (mapObj instanceof java.util.Map<?, ?>) {
                java.util.Map<?, ?> map = (java.util.Map<?, ?>) mapObj;
                Object listObj = map.get(userId);
                if (listObj instanceof List<?>) {
                    return (List<Subscription>) listObj;
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        Subscription single = service.getSubscription(userId);
        List<Subscription> fallback = new ArrayList<>();
        if (single != null) {
            fallback.add(single);
        }
        return fallback;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError(msg);
        }
    }

    private static void assertNotNull(Object obj, String msg) {
        if (obj == null) {
            throw new AssertionError(msg);
        }
    }

    private static void assertNull(Object obj, String msg) {
        if (obj != null) {
            throw new AssertionError(msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }
}