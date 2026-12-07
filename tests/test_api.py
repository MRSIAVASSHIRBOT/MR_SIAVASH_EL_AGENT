import os
import subprocess
from datetime import datetime,timedelta,timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from el_agent.api import create_app
from el_agent.store import TaskStore
TOKEN="test-token-that-is-long-enough-for-tests-123456789"

def client(tmp_path: Path):
    return TestClient(create_app(token=TOKEN,store=TaskStore(tmp_path/"tasks.db"),screenshots=tmp_path/"screens",workspace=tmp_path/"workspace"))

def test_health_and_auth_boundary(tmp_path):
    c=client(tmp_path)
    assert c.get("/health").status_code==200
    assert c.get("/v1/device").status_code==401
    assert c.get("/v1/tasks").status_code==401
    assert c.get("/v1/device",headers={"Authorization":f"Bearer {TOKEN}"}).json()["remote_access"] is False

def test_schedule_requires_timezone_and_future_time(tmp_path):
    c = client(tmp_path)
    h = {"Authorization": f"Bearer {TOKEN}"}
    assert c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"notepad","run_at":"2030-01-01T12:00:00"}).status_code==422
    past=(datetime.now(timezone.utc)-timedelta(minutes=1)).isoformat()
    assert c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"notepad","run_at":past}).status_code==422

def test_schedule_creation_and_cancel(tmp_path):
    c = client(tmp_path)
    h = {"Authorization": f"Bearer {TOKEN}"}
    future=(datetime.now(timezone.utc)+timedelta(hours=1)).isoformat()
    response=c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"notepad","run_at":future})
    assert response.status_code==201
    task_id=response.json()["task_id"]
    assert c.get("/v1/tasks",headers=h).json()["tasks"][0]["status"]=="pending"
    assert c.delete(f"/v1/tasks/{task_id}",headers=h).json()["status"]=="cancelled"

def test_unknown_fields_and_unlisted_alias_are_rejected(tmp_path):
    c = client(tmp_path)
    h = {"Authorization": f"Bearer {TOKEN}"}
    future=(datetime.now(timezone.utc)+timedelta(hours=1)).isoformat()
    bad=c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"notepad","run_at":future,"shell":"whoami"})
    assert bad.status_code==422
    assert c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"powershell","run_at":future}).status_code==422

def test_chatgpt_is_an_explicitly_allowlisted_schedule_target(tmp_path):
    c = client(tmp_path)
    h = {"Authorization": f"Bearer {TOKEN}"}
    future=(datetime.now(timezone.utc)+timedelta(hours=1)).isoformat()
    response=c.post("/v1/tasks",headers=h,json={"action":"launch_app","app_alias":"chatgpt","run_at":future})
    assert response.status_code==201
    assert response.json()["app_alias"]=="chatgpt"

def test_device_advertises_fixed_chatgpt_alias_and_local_capabilities(tmp_path):
    c = client(tmp_path)
    h = {"Authorization": f"Bearer {TOKEN}"}
    response=c.get("/v1/device",headers=h)
    assert response.status_code==200
    body=response.json()
    assert "chatgpt" in body["supported_apps"]
    assert body["remote_access"] is False


def test_assistant_chat_requires_auth_and_returns_provider_metadata(tmp_path, monkeypatch):
    class FakeResult:
        content = "سلام"
        provider = "test-local"
        model = "test-model"
        mode = "local"
        latency_ms = 7
        fallback_used = False

    class FakeRouter:
        def chat(self, prompt, mode):
            assert prompt == "سلام"
            assert mode == "local"
            return FakeResult()

    monkeypatch.setattr("el_agent.api.ProviderRouter", FakeRouter)
    c = client(tmp_path)
    assert c.post("/v1/assistant/chat", json={"prompt": "سلام"}).status_code == 401
    headers = {"Authorization": f"Bearer {TOKEN}"}
    response = c.post("/v1/assistant/chat", headers=headers, json={"prompt": "سلام"})
    assert response.status_code == 200
    assert response.json()["provider"] == "test-local"
    assert response.json()["content"] == "سلام"


def test_assistant_chat_rejects_blank_oversized_and_unknown_fields(tmp_path):
    c = client(tmp_path)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.post("/v1/assistant/chat", headers=headers, json={"prompt": " "}).status_code == 422
    assert c.post("/v1/assistant/chat", headers=headers, json={"prompt": "x" * 8001}).status_code == 422
    assert c.post("/v1/assistant/chat", headers=headers, json={"prompt": "hi", "shell": "no"}).status_code == 422
    assert c.post("/v1/assistant/chat", headers=headers, json={"prompt": "hi", "mode": "magic"}).status_code == 422



def test_schedule_idempotency_returns_the_original_task(tmp_path):
    c = client(tmp_path)
    headers = {
        "Authorization": f"Bearer {TOKEN}",
        "Idempotency-Key": "schedule-chatgpt-2026-unique",
    }
    future = (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()
    payload = {"action": "launch_app", "app_alias": "chatgpt", "run_at": future}

    first = c.post("/v1/tasks", headers=headers, json=payload)
    replay = c.post("/v1/tasks", headers=headers, json=payload)

    assert first.status_code == 201
    assert replay.status_code == 201
    assert replay.json()["task_id"] == first.json()["task_id"]
    assert len(c.get("/v1/tasks", headers=headers).json()["tasks"]) == 1


def test_schedule_idempotency_rejects_key_reuse_with_different_payload(tmp_path):
    c = client(tmp_path)
    headers = {
        "Authorization": f"Bearer {TOKEN}",
        "Idempotency-Key": "schedule-key-conflict-2026",
    }
    future = (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()
    first = {"action": "launch_app", "app_alias": "notepad", "run_at": future}
    different = {"action": "launch_app", "app_alias": "calculator", "run_at": future}

    assert c.post("/v1/tasks", headers=headers, json=first).status_code == 201
    conflict = c.post("/v1/tasks", headers=headers, json=different)

    assert conflict.status_code == 409
    assert len(c.get("/v1/tasks", headers=headers).json()["tasks"]) == 1


def test_schedule_idempotency_key_is_bounded(tmp_path):
    c = client(tmp_path)
    headers = {
        "Authorization": f"Bearer {TOKEN}",
        "Idempotency-Key": "x" * 129,
    }
    future = (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()
    payload = {"action": "launch_app", "app_alias": "notepad", "run_at": future}

    assert c.post("/v1/tasks", headers=headers, json=payload).status_code == 422



def test_system_status_requires_auth_and_returns_bounded_snapshot(tmp_path, monkeypatch):
    snapshot = {
        "collected_at": "2026-11-30T12:00:00+00:00",
        "platform": {"system": "Windows", "release": "11", "architecture": "AMD64", "logical_cpu_count": 8},
        "cpu": {"usage_percent": 12.5},
        "memory": {"total_bytes": 1000, "used_bytes": 400, "available_bytes": 600, "usage_percent": 40.0},
        "system_disk": {"total_bytes": 2000, "used_bytes": 1000, "free_bytes": 1000, "usage_percent": 50.0},
        "network_totals": {"bytes_sent": 123, "bytes_received": 456},
        "uptime_seconds": 600,
    }
    monkeypatch.setattr("el_agent.api.get_system_status", lambda: snapshot)
    c = client(tmp_path)
    assert c.get("/v1/system/status").status_code == 401
    response = c.get("/v1/system/status", headers={"Authorization": f"Bearer {TOKEN}"})
    assert response.status_code == 200
    assert response.json() == snapshot
    assert "hostname" not in response.json()
    assert "processes" not in response.json()


def test_system_status_sanitizes_collection_failures(tmp_path, monkeypatch):
    def fail():
        raise OSError("C:\\\\Users\\\\private\\\\sensitive-path")

    monkeypatch.setattr("el_agent.api.get_system_status", fail)
    c = client(tmp_path)
    response = c.get("/v1/system/status", headers={"Authorization": f"Bearer {TOKEN}"})
    assert response.status_code == 503
    assert response.json()["detail"] == "System diagnostics unavailable"
    assert "private" not in response.text


def test_workspace_requires_auth_and_limits_file_access_to_workspace(tmp_path):
    c = client(tmp_path)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.get("/v1/workspace").status_code == 401
    listed = c.get("/v1/workspace", headers=headers)
    assert listed.status_code == 200
    assert listed.json()["entries"] == []

    denied = c.put("/v1/workspace/notes.txt", headers=headers, json={
        "content": "hello", "owner_confirmed": False
    })
    assert denied.status_code == 403
    written = c.put("/v1/workspace/notes.txt", headers=headers, json={
        "content": "سلام", "owner_confirmed": True
    })
    assert written.status_code == 200
    assert written.json()["status"] == "written"
    assert c.get("/v1/workspace/notes.txt", headers=headers).json()["content"] == "سلام"

    assert c.get("/v1/workspace/../outside.txt", headers=headers).status_code in {404, 422}
    assert c.get("/v1/workspace/C:%5CWindows%5Cwin.ini", headers=headers).status_code == 422
    deleted = c.request("DELETE", "/v1/workspace/notes.txt", headers=headers, json={
        "owner_confirmed": True
    })
    assert deleted.status_code == 200
    assert c.get("/v1/workspace/notes.txt", headers=headers).status_code == 404


def test_workspace_rejects_symlink_and_oversized_content(tmp_path):
    import os
    workspace = tmp_path / "workspace"
    workspace.mkdir()
    outside = tmp_path / "outside.txt"
    outside.write_text("private", encoding="utf-8")
    link = workspace / "link.txt"
    try:
        os.symlink(outside, link)
    except (OSError, NotImplementedError):
        return
    c = TestClient(create_app(
        token=TOKEN, store=TaskStore(tmp_path / "tasks.db"),
        screenshots=tmp_path / "screens", workspace=workspace
    ))
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.get("/v1/workspace/link.txt", headers=headers).status_code == 422
    assert c.put("/v1/workspace/large.txt", headers=headers, json={
        "content": "x" * 1_000_001, "owner_confirmed": True
    }).status_code == 422


def test_process_inventory_is_authenticated_and_bounded(tmp_path, monkeypatch):
    monkeypatch.setattr("el_agent.api.list_user_processes", lambda limit: [
        {"pid": 42, "name": "notepad.exe", "memory_rss_bytes": 100}
    ][:limit])
    c = client(tmp_path)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.get("/v1/processes").status_code == 401
    response = c.get("/v1/processes?limit=1", headers=headers)
    assert response.status_code == 200
    assert response.json()["processes"][0]["name"] == "notepad.exe"
    assert c.get("/v1/processes?limit=0", headers=headers).status_code == 422


def test_process_termination_requires_confirmation_and_allowlisted_identity(tmp_path, monkeypatch):
    calls = []
    def stop(pid, expected_name, *, owner_confirmed):
        calls.append((pid, expected_name, owner_confirmed))
        return {"pid": pid, "name": expected_name, "status": "termination_requested"}
    monkeypatch.setattr("el_agent.api.terminate_allowlisted_process", stop)
    c = client(tmp_path)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.post("/v1/processes/42/terminate", headers=headers, json={
        "expected_name": "notepad.exe", "owner_confirmed": False
    }).status_code == 403
    response = c.post("/v1/processes/42/terminate", headers=headers, json={
        "expected_name": "notepad.exe", "owner_confirmed": True
    })
    assert response.status_code == 200
    assert calls == [(42, "notepad.exe", True)]
    assert c.post("/v1/processes/42/terminate", headers=headers, json={
        "expected_name": "winlogon.exe", "owner_confirmed": True
    }).status_code == 422


def test_fixed_diagnostic_scripts_are_authenticated_allowlisted_and_confirmed(tmp_path, monkeypatch):
    from el_agent import api as agent_api
    calls = []
    def run(script_id):
        calls.append(script_id)
        return {"id": script_id, "runtime": "python", "result": {
            "version": "3.11.9", "implementation": "CPython", "architecture": "64bit"
        }}
    monkeypatch.setattr(agent_api, "run_diagnostic_script", run)
    c = client(tmp_path)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    assert c.get("/v1/scripts").status_code == 401
    catalogue = c.get("/v1/scripts", headers=headers)
    assert catalogue.status_code == 200
    assert {item["id"] for item in catalogue.json()["scripts"]} == {
        "python.runtime", "powershell.version", "powershell.os_summary"
    }
    assert c.post("/v1/scripts/python.runtime/run", headers=headers, json={
        "owner_confirmed": False
    }).status_code == 403
    response = c.post("/v1/scripts/python.runtime/run", headers=headers, json={
        "owner_confirmed": True
    })
    assert response.status_code == 200
    assert response.json()["result"]["version"] == "3.11.9"
    assert calls == ["python.runtime"]
    assert c.post("/v1/scripts/arbitrary/run", headers=headers, json={
        "owner_confirmed": True
    }).status_code == 422


def test_workspace_rejects_symlinked_parent_directories(tmp_path):
    import os

    workspace = tmp_path / "workspace"
    workspace.mkdir()
    outside = tmp_path / "outside"
    outside.mkdir()
    secret = outside / "secret.txt"
    secret.write_text("outside-data", encoding="utf-8")
    linked = workspace / "linked"
    try:
        os.symlink(outside, linked, target_is_directory=True)
    except (OSError, NotImplementedError):
        return

    c = TestClient(create_app(
        token=TOKEN,
        store=TaskStore(tmp_path / "tasks.db"),
        screenshots=tmp_path / "screens",
        workspace=workspace,
    ))
    headers = {"Authorization": f"Bearer {TOKEN}"}

    read = c.get("/v1/workspace/linked/secret.txt", headers=headers)
    assert read.status_code == 422

    write = c.put("/v1/workspace/linked/created.txt", headers=headers, json={
        "content": "must-not-escape",
        "owner_confirmed": True,
    })
    assert write.status_code == 422

    delete = c.request("DELETE", "/v1/workspace/linked/secret.txt", headers=headers, json={
        "owner_confirmed": True,
    })
    assert delete.status_code == 422
    assert secret.read_text(encoding="utf-8") == "outside-data"
    assert not (outside / "created.txt").exists()


def test_workspace_rejects_windows_junction_parent_directories(tmp_path):
    if os.name != "nt":
        pytest.skip("Windows directory junctions are only available on Windows")

    workspace = tmp_path / "workspace"
    workspace.mkdir()
    outside = tmp_path / "outside"
    outside.mkdir()
    secret = outside / "secret.txt"
    secret.write_text("outside-data", encoding="utf-8")
    linked = workspace / "linked"
    result = subprocess.run(
        ["cmd", "/c", f'mklink /J "{linked}" "{outside}"'],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        pytest.skip(f"Could not create a test junction: {result.stderr.strip()}")

    c = TestClient(create_app(
        token=TOKEN,
        store=TaskStore(tmp_path / "tasks.db"),
        screenshots=tmp_path / "screens",
        workspace=workspace,
    ))
    headers = {"Authorization": f"Bearer {TOKEN}"}

    assert c.get("/v1/workspace/linked/secret.txt", headers=headers).status_code == 422
    assert c.put("/v1/workspace/linked/created.txt", headers=headers, json={
        "content": "must-not-escape",
        "owner_confirmed": True,
    }).status_code == 422
    assert c.request("DELETE", "/v1/workspace/linked/secret.txt", headers=headers, json={
        "owner_confirmed": True,
    }).status_code == 422
    assert secret.read_text(encoding="utf-8") == "outside-data"
    assert not (outside / "created.txt").exists()



def test_workspace_rejects_dot_empty_and_control_path_components(tmp_path):
    from el_agent.operations import OperationError, write_text_file

    workspace = tmp_path / "workspace"
    invalid_paths = (
        ".",
        "./notes.txt",
        "folder/./notes.txt",
        "folder//notes.txt",
        "folder/",
        "bad\\x00name",
        "bad\\nname",
        "bad\\tname",
    )

    for relative_path in invalid_paths:
        with pytest.raises(OperationError):
            write_text_file(workspace, relative_path, "must remain inside workspace")

    assert list(workspace.iterdir()) == []
    assert not (tmp_path / "workspace.elagent-tmp").exists()
