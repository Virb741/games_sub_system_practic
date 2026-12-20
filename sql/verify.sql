-- 1. Приводим CHECK к верхнему регистру (с поддержкой исторических значений при миграции)
BEGIN;

ALTER TABLE subscriptions
    DROP CONSTRAINT IF EXISTS subscriptions_status_check;

ALTER TABLE subscriptions
    ADD CONSTRAINT subscriptions_status_check
    CHECK (status IN (
        'PENDING', 'ACTIVE', 'EXPIRED', 'CANCELLED',
        'pending', 'active', 'expired', 'cancelled'
    ));

UPDATE subscriptions
SET status = UPPER(TRIM(status))
WHERE status IS DISTINCT FROM UPPER(TRIM(status));

-- 2. Индексы для масштабирования мультиподписок
CREATE INDEX IF NOT EXISTS idx_subscriptions_user_active
    ON subscriptions (user_id, subscription_id DESC)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_subscriptions_active_expiry
    ON subscriptions (end_date)
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_subscriptions_plan_id
    ON subscriptions (plan_id);

COMMIT;

-- === ЗАПРОСЫ ПРОВЕРКИ ===

-- A. Текущее определение CHECK-ограничения
SELECT conname, pg_get_constraintdef(oid) AS definition
FROM pg_constraint
WHERE conrelid = 'subscriptions'::regclass
  AND contype = 'c';

-- B. Проверка, что нет строк с грязным регистром или пробелами
SELECT subscription_id, user_id, status
FROM subscriptions
WHERE status IS DISTINCT FROM UPPER(TRIM(status));

-- C. Список всех активных подписок конкретного пользователя (как грузит Java)
SELECT subscription_id, user_id, plan_id, status, auto_renew, start_date, end_date
FROM subscriptions
WHERE user_id = 1
  AND status = 'ACTIVE'
ORDER BY subscription_id DESC;

-- D. Контроль после отключения: сколько ACTIVE и CANCELLED у пользователя
SELECT status, COUNT(*) AS cnt
FROM subscriptions
WHERE user_id = 1
GROUP BY status
ORDER BY status;

-- E. Проверка наличия индексов
SELECT indexname, indexdef
FROM pg_indexes
WHERE tablename = 'subscriptions'
ORDER BY indexname;