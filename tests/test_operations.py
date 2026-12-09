from __future__ import annotations

from types import SimpleNamespace

import pytest

from el_agent import operations


def test_process_inventory_only_returns_processes_for_current_account(monkeypatch):
    current = SimpleNamespace(username=lambda: "WORKSTATION\\Siavash")
    monkeypatch.setattr(operations.psutil, "Process", lambda _pid: current)

    own = SimpleNamespace(info={
        "pid": 42,
        "name": "notepad.exe",
        "memory_info": SimpleNamespace(rss=1024),
        "username": "WORKSTATION\\Siavash",
    })
    other = SimpleNamespace(info={
        "pid": 43,
        "name": "calculator.exe",
        "memory_info": SimpleNamespace(rss=2048),
        "username": "WORKSTATION\\OtherUser",
    })
    hidden = SimpleNamespace(info={
        "pid": 44,
        "name": "protected.exe",
        "memory_info": SimpleNamespace(rss=4096),
        "username": None,
    })
    requested_attributes = []
    monkeypatch.setattr(
        operations.psutil,
        "process_iter",
        lambda attributes: requested_attributes.append(attributes) or [own, other, hidden],
    )

    result = operations.list_user_processes()

    assert requested_attributes == [["pid", "name", "memory_info", "username"]]
    assert result == [
        {"pid": 42, "name": "notepad.exe", "memory_rss_bytes": 1024}
    ]
    assert all("username" not in item for item in result)


def test_process_termination_rejects_other_users_process_before_terminate(monkeypatch):
    called = {"terminate": False}

    class ForeignProcess:
        def create_time(self):
            return 100.0

        def is_running(self):
            return True

        def username(self):
            return "WORKSTATION\\OtherUser"

        def name(self):
            raise AssertionError("Process name must not be inspected after owner mismatch")

        def terminate(self):
            called["terminate"] = True

    monkeypatch.setattr(operations, "_current_account_name", lambda: "siavash")
    monkeypatch.setattr(operations.psutil, "Process", lambda _pid: ForeignProcess())

    with pytest.raises(PermissionError, match="current Windows user"):
        operations.terminate_allowlisted_process(
            123,
            "notepad.exe",
            owner_confirmed=True,
        )

    assert called["terminate"] is False





def test_process_ownership_keeps_domain_in_account_identity(monkeypatch):
    class ForeignProcess:
        def create_time(self):
            return 100.0

        def is_running(self):
            return True

        def username(self):
            return "OTHERDOMAIN\\Siavash"

        def name(self):
            raise AssertionError("Process name must not be inspected after account mismatch")

        def terminate(self):
            raise AssertionError("A process from another domain must never be terminated")

    monkeypatch.setattr(operations, "_current_account_name", lambda: "WORKSTATION\\Siavash")
    monkeypatch.setattr(operations.psutil, "Process", lambda _pid: ForeignProcess())

    with pytest.raises(PermissionError, match="current Windows user"):
        operations.terminate_allowlisted_process(
            321,
            "notepad.exe",
            owner_confirmed=True,
        )


def test_account_normalization_preserves_domain_and_realm():
    assert operations._account_name("WORKSTATION\\Siavash") == "workstation\\siavash"
    assert operations._account_name("OTHERDOMAIN\\Siavash") == "otherdomain\\siavash"


def test_termination_checks_current_account_and_requests_graceful_close(monkeypatch):
    called = {"close_request": 0, "wait": 0}

    class OwnProcess:
        def create_time(self):
            return 100.0

        def is_running(self):
            return True

        def username(self):
            return "Siavash"

        def name(self):
            return "notepad.exe"

        def wait(self, timeout):
            called["wait"] += 1
            assert timeout == 2.0

    def request_close(pid):
        assert pid == 123
        called["close_request"] += 1
        return 2

    monkeypatch.setattr(operations, "_request_graceful_close", request_close)
    monkeypatch.setattr(operations.psutil, "Process", lambda _pid: OwnProcess())

    result = operations.terminate_allowlisted_process(
        123,
        "notepad.exe",
        owner_confirmed=True,
    )

    assert result == {
        "pid": 123,
        "name": "notepad.exe",
        "status": "closed",
        "windows_notified": 2,
    }
    assert called == {"close_request": 1, "wait": 1}


def test_account_normalization_rejects_control_characters():
    assert operations._account_name("WORKSTATION\\\x00Siavash") is None


def test_process_termination_rejects_pid_reuse_before_side_effect(monkeypatch):
    class ReusedProcess:
        def __init__(self):
            self.running_checks = 0

        def create_time(self):
            return 100.0

        def is_running(self):
            self.running_checks += 1
            return self.running_checks == 1

        def username(self):
            return "WORKSTATION\\Siavash"

        def name(self):
            return "notepad.exe"

        def terminate(self):
            raise AssertionError("A reused PID must never be terminated")

    process = ReusedProcess()
    monkeypatch.setattr(operations, "_current_account_name", lambda: "workstation\\siavash")
    monkeypatch.setattr(operations.psutil, "Process", lambda _pid: process)

    with pytest.raises(operations.OperationError, match="identity changed"):
        operations.terminate_allowlisted_process(123, "notepad.exe", owner_confirmed=True)

    assert process.running_checks == 2
