BEGIN;

-- 1. Пользователи
INSERT INTO users (username, email, password_hash, is_active) VALUES
    ('player_one', 'player1@example.com', 'hash_demo_1', TRUE),
    ('player_two', 'player2@example.com', 'hash_demo_2', TRUE)
ON CONFLICT (username) DO NOTHING;

-- 2. Каталог игр (добавлен 3-й тайтл под тариф Annual / полный каталог)
INSERT INTO games (title, developer, release_year, is_available) VALUES
    ('Cyber Odyssey', 'Neon Studio', 2024, TRUE),
    ('Hollow Echoes', 'Mist Interactive', 2023, TRUE),
    ('Starfront Tactics', 'Orbit Works', 2025, TRUE)
ON CONFLICT DO NOTHING;

-- 3. Тарифы (синхронизированы с createPlans() в App.java: 1=Basic, 2=Pro, 3=Annual)
INSERT INTO subscription_plans (name, price, duration_days, access_level, is_active) VALUES
    ('Basic',  299.00,  30,  'STANDARD', TRUE),
    ('Pro',    599.00,  30,  'FULL',     TRUE),
    ('Annual', 4990.00, 365, 'FULL',     TRUE)
ON CONFLICT (name) DO NOTHING;

-- 4. Привязка игр к тарифам
INSERT INTO plan_games (plan_id, game_id)
SELECT p.plan_id, g.game_id
FROM subscription_plans p
CROSS JOIN games g
WHERE (p.name = 'Basic'  AND g.title IN ('Cyber Odyssey', 'Hollow Echoes'))
   OR (p.name = 'Pro'    AND g.title IN ('Cyber Odyssey', 'Hollow Echoes', 'Starfront Tactics'))
   OR (p.name = 'Annual' AND g.title IN ('Cyber Odyssey', 'Hollow Echoes', 'Starfront Tactics'))
ON CONFLICT DO NOTHING;

-- 5. Мультиподписки для player_one: 2 активные + 1 отменённая (чтобы сразу проверять выбор и фильтрацию)
INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date)
SELECT u.user_id, p.plan_id, 'ACTIVE', TRUE, CURRENT_DATE, CURRENT_DATE + p.duration_days
FROM users u
JOIN subscription_plans p ON p.name = 'Basic'
WHERE u.username = 'player_one'
  AND NOT EXISTS (
      SELECT 1 FROM subscriptions s
      WHERE s.user_id = u.user_id AND s.plan_id = p.plan_id AND s.status = 'ACTIVE'
  );

INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date)
SELECT u.user_id, p.plan_id, 'ACTIVE', FALSE, CURRENT_DATE, CURRENT_DATE + p.duration_days
FROM users u
JOIN subscription_plans p ON p.name = 'Pro'
WHERE u.username = 'player_one'
  AND NOT EXISTS (
      SELECT 1 FROM subscriptions s
      WHERE s.user_id = u.user_id AND s.plan_id = p.plan_id AND s.status = 'ACTIVE'
  );

INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date)
SELECT u.user_id, p.plan_id, 'CANCELLED', FALSE, CURRENT_DATE - 60, CURRENT_DATE - 30
FROM users u
JOIN subscription_plans p ON p.name = 'Annual'
WHERE u.username = 'player_one'
  AND NOT EXISTS (
      SELECT 1 FROM subscriptions s
      WHERE s.user_id = u.user_id AND s.plan_id = p.plan_id AND s.status = 'CANCELLED'
  );

-- 6. Для player_two: 1 активная подписка для проверки переключения пользователя (пункт 5 меню)
INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date)
SELECT u.user_id, p.plan_id, 'ACTIVE', TRUE, CURRENT_DATE, CURRENT_DATE + p.duration_days
FROM users u
JOIN subscription_plans p ON p.name = 'Basic'
WHERE u.username = 'player_two'
  AND NOT EXISTS (
      SELECT 1 FROM subscriptions s
      WHERE s.user_id = u.user_id AND s.plan_id = p.plan_id AND s.status = 'ACTIVE'
  );

COMMIT;