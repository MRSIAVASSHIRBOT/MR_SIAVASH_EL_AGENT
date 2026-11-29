from __future__ import annotations

import asyncio
from threading import Event
from pathlib import Path

from fastapi.testclient import TestClient

from el_agent.api import create_app
from el_agent.runtime import RuntimeMonitor, run_thread_to_completion, supervise_worker
from el_agent.store import TaskStore

TOKEN = "runtime-test-token-long-enough-for-auth-123456789"


def test_supervisor_restarts_failed_worker_and_stops_cleanly():
    async def scenario():
        stop = asyncio.Event()
        restarted = asyncio.Event()
        attempts = 0
        monitor = RuntimeMonitor(("worker",))

        async def worker():
            nonlocal attempts
            attempts += 1
            if attempts == 1:
                raise RuntimeError("private path must not be exposed")
            restarted.set()
            await stop.wait()

        supervisor = asyncio.create_task(
            supervise_worker(
                "worker",
                worker,
                stop,
                monitor,
                base_delay_seconds=0.01,
                max_delay_seconds=0.02,
            )
        )
        await asyncio.wait_for(restarted.wait(), timeout=1)
        snapshot = monitor.snapshot()["worker"]
        assert attempts == 2
        assert snapshot["restart_count"] == 1
        assert snapshot["last_error_type"] == "RuntimeError"
        assert "private path" not in str(snapshot)

        stop.set()
        await asyncio.wait_for(supervisor, timeout=1)
        assert monitor.snapshot()["worker"]["state"] == "stopped"

    asyncio.run(scenario())


def test_supervisor_treats_unexpected_normal_return_as_failure():
    async def scenario():
        stop = asyncio.Event()
        restarted = asyncio.Event()
        attempts = 0
        monitor = RuntimeMonitor(("worker",))

        async def worker():
            nonlocal attempts
            attempts += 1
            if attempts == 1:
                return
            restarted.set()
            await stop.wait()

        supervisor = asyncio.create_task(
            supervise_worker(
                "worker",
                worker,
                stop,
                monitor,
                base_delay_seconds=0.01,
                max_delay_seconds=0.02,
            )
        )
        await asyncio.wait_for(restarted.wait(), timeout=1)
        assert monitor.snapshot()["worker"]["last_error_type"] == "UnexpectedExit"
        stop.set()
        await asyncio.wait_for(supervisor, timeout=1)

    asyncio.run(scenario())


def test_runtime_diagnostics_are_authenticated_and_sanitized(tmp_path: Path):
    app = create_app(
        token=TOKEN,
        store=TaskStore(tmp_path / "tasks.sqlite3"),
        screenshots=tmp_path / "screenshots",
    )
    client = TestClient(app)

    assert client.get("/v1/runtime").status_code == 401
    response = client.get(
        "/v1/runtime",
        headers={"Authorization": f"Bearer {TOKEN}"},
    )
    assert response.status_code == 200
    workers = response.json()["workers"]
    assert set(workers) == {"scheduler", "hub_heartbeat", "hub_tasks"}
    for worker in workers.values():
        assert worker["state"] == "starting"
        assert worker["restart_count"] == 0
        assert "last_error_message" not in worker

def test_api_lifespan_starts_and_stops_supervised_workers(tmp_path: Path):
    app = create_app(
        token=TOKEN,
        store=TaskStore(tmp_path / "lifespan.sqlite3"),
        screenshots=tmp_path / "screenshots",
    )
    headers = {"Authorization": f"Bearer {TOKEN}"}

    with TestClient(app) as client:
        response = client.get("/v1/runtime", headers=headers)
        assert response.status_code == 200
        workers = response.json()["workers"]
        assert set(workers) == {"scheduler", "hub_heartbeat", "hub_tasks"}
        assert all(worker["state"] == "running" for worker in workers.values())

    stopped = app.state.runtime_monitor.snapshot()
    assert all(worker["state"] == "stopped" for worker in stopped.values())


def test_supervisor_does_not_report_stopped_until_blocking_worker_thread_finishes():
    async def scenario():
        started = Event()
        release = Event()
        monitor = RuntimeMonitor(("worker",))

        def blocking_operation():
            started.set()
            if not release.wait(timeout=2):
                raise TimeoutError("test operation was not released")

        async def worker():
            await run_thread_to_completion(blocking_operation)

        stop = asyncio.Event()
        supervisor = asyncio.create_task(
            supervise_worker("worker", worker, stop, monitor)
        )

        deadline = asyncio.get_running_loop().time() + 1
        while not started.is_set() and asyncio.get_running_loop().time() < deadline:
            await asyncio.sleep(0.005)
        assert started.is_set()

        stop.set()
        await asyncio.sleep(0.02)
        assert not supervisor.done()
        assert monitor.snapshot()["worker"]["state"] == "running"

        release.set()
        await asyncio.wait_for(supervisor, timeout=1)
        assert monitor.snapshot()["worker"]["state"] == "stopped"

    asyncio.run(scenario())
