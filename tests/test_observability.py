"""Regression coverage for safe scheduler observability."""
import asyncio
import logging
import threading

from el_agent import service


class _SchedulerStore:
    def __init__(self):
        self.claim_count = 0
        self.finished = None
        self.finished_event = threading.Event()

    def reconcile_interrupted(self):
        return 0

    def claim_due(self, _now):
        self.claim_count += 1
        if self.claim_count == 1:
            return [{"task_id": "task-observability-1", "app_alias": "notepad"}]
        return []

    def finish(self, task_id, error=None):
        self.finished = (task_id, error)
        self.finished_event.set()


def test_scheduler_logs_exception_type_without_raw_exception_text(
    monkeypatch, caplog
):
    secret_detail = "C:/Users/private-user/.secrets/access_token=do-not-log"

    def fail_launch(_alias):
        raise RuntimeError(secret_detail)

    monkeypatch.setattr(service, "launch_app", fail_launch)
    store = _SchedulerStore()

    async def exercise_scheduler():
        worker = asyncio.create_task(service.scheduler_loop(store))
        try:
            completed = await asyncio.wait_for(
                asyncio.to_thread(store.finished_event.wait, 2),
                timeout=3,
            )
            assert completed
        finally:
            worker.cancel()
            try:
                await worker
            except asyncio.CancelledError:
                pass

    with caplog.at_level(logging.WARNING, logger="el_agent.service"):
        asyncio.run(exercise_scheduler())

    assert store.finished == (
        "task-observability-1",
        "RuntimeError: scheduled action failed",
    )
    assert "RuntimeError" in caplog.text
    assert "task-observability-1" in caplog.text
    assert "private-user" not in caplog.text
    assert "access_token" not in caplog.text
    assert secret_detail not in caplog.text
