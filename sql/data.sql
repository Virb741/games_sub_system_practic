INSERT INTO users (username, email, password_hash, is_active) VALUES
    ('player_one', 'player1@example.com', 'hash_demo_1', TRUE),
    ('player_two', 'player2@example.com', 'hash_demo_2', TRUE)
ON CONFLICT (username) DO NOTHING;

INSERT INTO games (title, developer, release_year, is_available) VALUES
    ('Cyber Odyssey', 'Neon Studio', 2024, TRUE),
    ('Hollow Echoes', 'Mist Interactive', 2023, TRUE),
    ('Starfront Tactics', 'Orbit Works', 2025, TRUE)
ON CONFLICT DO NOTHING;

INSERT INTO subscription_plans (name, price, duration_days, access_level, is_active) VALUES
    ('Basic', 599.00, 30, 'STANDARD', TRUE),
    ('Pro', 999.00, 30, 'FULL', TRUE)
ON CONFLICT (name) DO NOTHING;

INSERT INTO plan_games (plan_id, game_id)
SELECT p.plan_id, g.game_id
FROM subscription_plans p
CROSS JOIN games g
WHERE (p.name = 'Basic' AND g.title IN ('Cyber Odyssey', 'Hollow Echoes'))
   OR (p.name = 'Pro' AND g.title IN ('Cyber Odyssey', 'Hollow Echoes', 'Starfront Tactics'))
ON CONFLICT DO NOTHING;

INSERT INTO subscriptions (user_id, plan_id, status, auto_renew, start_date, end_date)
SELECT u.user_id, p.plan_id, 'active', TRUE, CURRENT_DATE, CURRENT_DATE + p.duration_days
FROM users u
JOIN subscription_plans p ON p.name = 'Basic'
WHERE u.username = 'player_one'
ON CONFLICT DO NOTHING;