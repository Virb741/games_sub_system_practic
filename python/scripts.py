from datetime import date, timedelta
from typing import Any, Optional


def find_active_subscription(
    subscriptions: list[dict[str, Any]],
    user_id: int,
    current_date: date,
) -> Optional[dict[str, Any]]:
    """Находит действующую подписку пользователя и помечает просроченные как expired."""
    for sub in subscriptions:
        if sub["user_id"] == user_id and sub["status"] == "active":
            if current_date <= sub["end_date"]:
                return sub
            sub["status"] = "expired"
    return None


def can_user_play(
    subscriptions: list[dict[str, Any]],
    plan_games_map: dict[int, set[int]],
    user_id: int,
    game_id: int,
    current_date: date,
) -> tuple[bool, str]:
    """Проверяет, может ли пользователь запустить игру на указанную дату."""
    sub = find_active_subscription(subscriptions, user_id, current_date)
    if sub is None:
        return False, "NO_ACTIVE_OR_VALID_SUBSCRIPTION"

    allowed_games = plan_games_map.get(sub["plan_id"], set())
    if game_id not in allowed_games:
        return False, "GAME_NOT_INCLUDED_IN_PLAN"

    return True, "ACCESS_GRANTED"


def activate_or_renew_subscription(
    subscriptions: list[dict[str, Any]],
    user_id: int,
    plan_id: int,
    duration_days: int,
    payment_succeeded: bool,
    current_date: date,
    auto_renew: bool = True,
) -> tuple[bool, Optional[dict[str, Any]], str]:
    """Создаёт подписку или продлевает её от max(current_date, end_date)."""
    if not payment_succeeded:
        return False, None, "PAYMENT_FAILED"

    existing_sub = None
    for sub in subscriptions:
        if sub["user_id"] == user_id and sub["plan_id"] == plan_id:
            existing_sub = sub
            break

    base_date = (
        existing_sub["end_date"]
        if existing_sub is not None and existing_sub["end_date"] >= current_date
        else current_date
    )
    new_end_date = base_date + timedelta(days=duration_days)

    if existing_sub is not None:
        existing_sub["status"] = "active"
        existing_sub["start_date"] = base_date
        existing_sub["end_date"] = new_end_date
        existing_sub["auto_renew"] = auto_renew
        return True, existing_sub, "SUBSCRIPTION_UPDATED"

    new_sub = {
        "subscription_id": len(subscriptions) + 1,
        "user_id": user_id,
        "plan_id": plan_id,
        "status": "active",
        "auto_renew": auto_renew,
        "start_date": base_date,
        "end_date": new_end_date,
    }
    subscriptions.append(new_sub)
    return True, new_sub, "SUBSCRIPTION_CREATED"


def run_checks() -> None:
    today = date(2026, 12, 19)
    subscriptions: list[dict[str, Any]] = []
    plan_games_map: dict[int, set[int]] = {
        1: {101, 102},          # Basic
        2: {101, 102, 103},     # Pro
    }

    # 1. Отказ при неуспешной оплате
    ok, _, reason = activate_or_renew_subscription(subscriptions, 1, 1, 30, False, today)
    assert not ok and reason == "PAYMENT_FAILED"

    # 2. Активация Basic
    ok, sub, reason = activate_or_renew_subscription(subscriptions, 1, 1, 30, True, today)
    assert ok and reason == "SUBSCRIPTION_CREATED" and sub is not None
    initial_end = sub["end_date"]

    # 3. Доступ к игре из тарифа и отказ по игре вне тарифа
    assert can_user_play(subscriptions, plan_games_map, 1, 101, today) == (True, "ACCESS_GRANTED")
    assert can_user_play(subscriptions, plan_games_map, 1, 103, today) == (False, "GAME_NOT_INCLUDED_IN_PLAN")

    # 4. Продление с сохранением оставшихся дней
    ok, sub, reason = activate_or_renew_subscription(subscriptions, 1, 1, 30, True, today)
    assert ok and reason == "SUBSCRIPTION_UPDATED" and sub is not None
    assert sub["end_date"] == initial_end + timedelta(days=30)

    # 5. Истечение срока
    after_expiry = sub["end_date"] + timedelta(days=1)
    assert can_user_play(subscriptions, plan_games_map, 1, 101, after_expiry) == (
        False,
        "NO_ACTIVE_OR_VALID_SUBSCRIPTION",
    )
    assert sub["status"] == "expired"

    print("All Python algorithm checks passed.")


if __name__ == "__main__":
    run_checks()