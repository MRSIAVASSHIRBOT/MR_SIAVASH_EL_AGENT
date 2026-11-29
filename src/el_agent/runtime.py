"""Supervise long-running runtime workers and expose sanitized health metadata."""
from __future__ import annotations

import asyncio
import threading
from collections.abc import Awaitable, Callable
from datetime import UTC, datetime
from typing import Any, TypeVar

T = TypeVar("T")

WorkerFactory = Callable[[], Awaitable[None]]


def _timestamp() -> str:
    return datetime.now(UTC).isoformat()


class RuntimeMonitor:
    """Thread-safe, secret-free lifecycle snapshots for runtime components."""

    def __init__(self, worker_names: tuple[str, ...] = ()) -> None:
        self._lock = threading.Lock()
        self._workers: dict[str, dict[str, Any]] = {
            name: {
                "state": "starting",
                "restart_count": 0,
                "last_started_at": None,
                "last_error_at": None,
                "last_error_type": None,
            }
            for name in worker_names
        }

    def started(self, name: str) -> None:
        with self._lock:
            state = self._workers.setdefault(name, {})
            state.update({"state": "running", "last_started_at": _timestamp()})

    def failed(self, name: str, error_type: str) -> None:
        with self._lock:
            state = self._workers.setdefault(name, {})
            state.update({
                "state": "backoff",
                "restart_count": int(state.get("restart_count", 0)) + 1,
                "last_error_at": _timestamp(),
                "last_error_type": error_type[:80],
            })

    def stopped(self, name: str) -> None:
        with self._lock:
            state = self._workers.setdefault(name, {})
            state["state"] = "stopped"

    def snapshot(self) -> dict[str, dict[str, Any]]:
        with self._lock:
            return {name: dict(state) for name, state in self._workers.items()}


async def supervise_worker(
    name: str,
    factory: WorkerFactory,
    stop_event: asyncio.Event,
    monitor: RuntimeMonitor,
    *,
    base_delay_seconds: float = 1.0,
    max_delay_seconds: float = 30.0,
) -> None:
    """Restart an unexpectedly exited worker with bounded exponential backoff.

    The stop event is authoritative during application shutdown. Worker errors
    are reduced to exception class names; messages may contain private paths,
    provider details, or other sensitive runtime data.
    """
    delay = max(0.01, base_delay_seconds)
    maximum = max(delay, max_delay_seconds)

    try:
        while not stop_event.is_set():
            monitor.started(name)
            worker_task = asyncio.create_task(factory(), name=f"{name}-worker")
            stop_task = asyncio.create_task(stop_event.wait(), name=f"{name}-stop-wait")
            try:
                done, _ = await asyncio.wait(
                    {worker_task, stop_task},
                    return_when=asyncio.FIRST_COMPLETED,
                )
                if stop_task in done or stop_event.is_set():
                    worker_task.cancel()
                    await asyncio.gather(worker_task, return_exceptions=True)
                    monitor.stopped(name)
                    return

                stop_task.cancel()
                await asyncio.gather(stop_task, return_exceptions=True)
                try:
                    worker_task.result()
                except asyncio.CancelledError:
                    error_type = "CancelledError"
                except Exception as exc:
                    error_type = type(exc).__name__
                else:
                    error_type = "UnexpectedExit"

                monitor.failed(name, error_type)
                try:
                    await asyncio.wait_for(stop_event.wait(), timeout=delay)
                except TimeoutError:
                    pass
                delay = min(maximum, delay * 2)
            except asyncio.CancelledError:
                worker_task.cancel()
                stop_task.cancel()
                await asyncio.gather(worker_task, stop_task, return_exceptions=True)
                raise
    finally:
        monitor.stopped(name)


async def run_thread_to_completion(function: Callable[..., T], *args: Any, **kwargs: Any) -> T:
    """Run blocking work without letting task cancellation detach its thread.

    asyncio cannot stop a running executor thread. During shutdown, wait for
    the blocking call to finish before propagating cancellation so a supervisor
    cannot report a worker as stopped while its side effect is still running.
    """
    operation = asyncio.create_task(asyncio.to_thread(function, *args, **kwargs))
    try:
        return await asyncio.shield(operation)
    except asyncio.CancelledError:
        # A second cancellation must not detach the same operation either.
        while not operation.done():
            try:
                await asyncio.shield(operation)
            except asyncio.CancelledError:
                continue
            except Exception:
                break
        if operation.done() and not operation.cancelled():
            try:
                operation.result()
            except Exception:
                # Shutdown cancellation remains the caller-visible outcome.
                pass
        raise
