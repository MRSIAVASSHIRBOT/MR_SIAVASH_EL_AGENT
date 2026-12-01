from __future__ import annotations

from datetime import datetime, timedelta, timezone

import pytest

from el_agent import hub, remote_tasks


def _credentials():
    return {
        "hub_url": "https://hub.example",
        "device_id": "00000000-0000-0000-0000-000000000001",
        "access_token": "a" * 48,
        "refresh_token": "r" * 48,
        "access_expires_at": (datetime.now(timezone.utc) + timedelta(minutes=5)).isoformat(),
        "refresh_expires_at": (datetime.now(timezone.utc) + timedelta(days=5)).isoformat(),
        "scopes": ["device.heartbeat", "app.launch"],
    }


def test_active_credentials_refreshes_before_task_lease_window(monkeypatch):
    credentials = _credentials()
    credentials["access_expires_at"] = (
        datetime.now(timezone.utc) + timedelta(seconds=30)
    ).isoformat()
    refreshed = {**credentials, "access_token": "b" * 48}
    calls = []
    monkeypatch.setattr(remote_tasks, "load_credentials", lambda: credentials)
    monkeypatch.setattr(
        remote_tasks,
        "refresh_credentials_if_needed",
        lambda value: calls.append(value) or refreshed,
    )

    result = remote_tasks._active_credentials()

    assert result["access_token"] == "b" * 48
    assert calls == [credentials]


def test_active_credentials_does_not_refresh_when_token_is_fresh(monkeypatch):
    credentials = _credentials()
    monkeypatch.setattr(remote_tasks, "load_credentials", lambda: credentials)
    monkeypatch.setattr(
        remote_tasks,
        "refresh_credentials_if_needed",
        lambda _value: pytest.fail("fresh token must not be refreshed"),
    )

    assert remote_tasks._active_credentials() == credentials


def test_refresh_helper_uses_newer_persisted_credentials_without_second_rotation(monkeypatch):
    stale = _credentials()
    stale["access_expires_at"] = (
        datetime.now(timezone.utc) + timedelta(seconds=5)
    ).isoformat()
    current = _credentials()
    monkeypatch.setattr(hub, "load_credentials", lambda: current)
    monkeypatch.setattr(
        hub,
        "_refresh_credentials",
        lambda _value: pytest.fail("fresh persisted credentials must not rotate again"),
    )

    assert hub.refresh_credentials_if_needed(stale) == current


def test_refresh_helper_rejects_changed_device_identity(monkeypatch):
    stale = _credentials()
    current = {**stale, "device_id": "00000000-0000-0000-0000-000000000002"}
    monkeypatch.setattr(hub, "load_credentials", lambda: current)

    with pytest.raises(hub.HubClientError, match="identity changed"):
        hub.refresh_credentials_if_needed(stale)
