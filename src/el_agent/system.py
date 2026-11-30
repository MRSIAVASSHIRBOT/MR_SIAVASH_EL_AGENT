"""Read-only local system telemetry for the authenticated companion API.

The module never returns usernames, paths, command lines, environment variables,
network connections, window titles, or process handles. Process data is limited to
PID, executable display name, and memory usage.
"""
from __future__ import annotations

import os
import platform
import re
import time
from typing import Any

import psutil

_CONTROL_CHARS = re.compile(r"[\x00-\x1f\x7f]")


class SystemTelemetryError(RuntimeError):
    """Raised when local telemetry cannot be collected safely."""


def _disk_root() -> str:
    if platform.system() == "Windows":
        drive = os.environ.get("SystemDrive", "C:").strip()
        if not re.fullmatch(r"[A-Za-z]:", drive):
            drive = "C:"
        return drive + "\\"
    return "/"


def collect_system_status() -> dict[str, int | float | str]:
    """Collect aggregate CPU, memory, disk, uptime, and process-count metrics."""
    try:
        cpu_percent = float(psutil.cpu_percent(interval=0.1))
        memory = psutil.virtual_memory()
        disk = psutil.disk_usage(_disk_root())
        uptime_seconds = max(0, int(time.time() - psutil.boot_time()))
        process_count = len(psutil.pids())
    except (OSError, psutil.Error, ValueError) as exc:
        raise SystemTelemetryError("Local system telemetry is unavailable") from exc

    total_memory = int(memory.total)
    used_memory = int(memory.used)
    available_memory = int(memory.available)
    total_disk = int(disk.total)
    used_disk = int(disk.used)
    free_disk = int(disk.free)
    if (
        total_memory <= 0
        or total_disk <= 0
        or not 0 <= cpu_percent <= 100
        or not 0 <= float(memory.percent) <= 100
        or not 0 <= float(disk.percent) <= 100
        or process_count < 0
    ):
        raise SystemTelemetryError("Local system telemetry returned invalid values")

    return {
        "platform": platform.system().lower(),
        "cpu_percent": round(cpu_percent, 1),
        "memory_total_bytes": total_memory,
        "memory_used_bytes": used_memory,
        "memory_available_bytes": available_memory,
        "memory_percent": round(float(memory.percent), 1),
        "disk_root": _disk_root(),
        "disk_total_bytes": total_disk,
        "disk_used_bytes": used_disk,
        "disk_free_bytes": free_disk,
        "disk_percent": round(float(disk.percent), 1),
        "uptime_seconds": uptime_seconds,
        "process_count": process_count,
    }


def collect_top_processes(limit: int = 10) -> list[dict[str, int | float | str]]:
    """Return a bounded list of processes ranked by resident memory usage."""
    if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 15:
        raise ValueError("Process limit must be between 1 and 15")

    rows: list[dict[str, int | float | str]] = []
    try:
        iterator = psutil.process_iter(["pid", "name", "memory_info", "memory_percent"])
        for process in iterator:
            try:
                info: dict[str, Any] = process.info
                pid = info.get("pid")
                raw_name = info.get("name")
                memory_info = info.get("memory_info")
                memory_percent = info.get("memory_percent", 0.0)
                if (
                    isinstance(pid, bool)
                    or not isinstance(pid, int)
                    or pid <= 0
                    or not isinstance(raw_name, str)
                    or not raw_name.strip()
                    or memory_info is None
                ):
                    continue
                rss = int(memory_info.rss)
                percent = float(memory_percent or 0.0)
                if rss < 0 or not 0 <= percent <= 100:
                    continue
                name = _CONTROL_CHARS.sub("", raw_name).strip()[:80] or "unknown"
                rows.append({
                    "pid": pid,
                    "name": name,
                    "memory_rss_bytes": rss,
                    "memory_percent": round(percent, 2),
                })
            except (psutil.NoSuchProcess, psutil.AccessDenied, psutil.ZombieProcess, OSError, TypeError, ValueError):
                continue
    except (psutil.Error, OSError) as exc:
        raise SystemTelemetryError("Local process inventory is unavailable") from exc

    rows.sort(key=lambda item: int(item["memory_rss_bytes"]), reverse=True)
    return rows[:limit]
