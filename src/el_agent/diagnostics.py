"""Explicit, read-only host resource diagnostics.

This module deliberately excludes process contents, host names, IP/MAC addresses,
clipboard data, input events, camera and microphone access.
"""
from __future__ import annotations

import math
import os
import platform
import time
from datetime import datetime, timezone

import psutil


def _system_disk_root() -> str:
    """Return only the operating-system volume root, never an arbitrary path."""
    if platform.system() == "Windows":
        drive = os.environ.get("SystemDrive", "C:")
        if len(drive) != 2 or drive[1] != ":" or not drive[0].isalpha():
            drive = "C:"
        return drive + "\\"
    return os.path.abspath(os.sep)


def _nonnegative_int(value: object, field: str) -> int:
    if isinstance(value, bool):
        raise RuntimeError(f"Invalid system metric: {field}")
    try:
        result = int(value)
    except (TypeError, ValueError, OverflowError) as exc:
        raise RuntimeError(f"Invalid system metric: {field}") from exc
    if result < 0:
        raise RuntimeError(f"Invalid system metric: {field}")
    return result


def _percentage(value: object, field: str) -> float:
    try:
        result = float(value)
    except (TypeError, ValueError, OverflowError) as exc:
        raise RuntimeError(f"Invalid system metric: {field}") from exc
    if not math.isfinite(result) or not 0.0 <= result <= 100.0:
        raise RuntimeError(f"Invalid system metric: {field}")
    return round(result, 1)


def get_system_status() -> dict[str, object]:
    """Collect a single bounded snapshot; nothing is stored or transmitted here."""
    system = platform.system()
    memory = psutil.virtual_memory()
    disk = psutil.disk_usage(_system_disk_root())
    network = psutil.net_io_counters(pernic=False)
    if network is None:
        sent_bytes = received_bytes = None
    else:
        sent_bytes = _nonnegative_int(network.bytes_sent, "network.bytes_sent")
        received_bytes = _nonnegative_int(network.bytes_recv, "network.bytes_received")

    now = time.time()
    boot_time = float(psutil.boot_time())
    if not math.isfinite(boot_time) or boot_time > now:
        raise RuntimeError("Invalid system metric: uptime")
    logical_cpus = psutil.cpu_count(logical=True) or 1

    return {
        "collected_at": datetime.now(timezone.utc).isoformat(),
        "platform": {
            "system": system,
            "release": platform.release(),
            "architecture": platform.machine(),
            "logical_cpu_count": _nonnegative_int(logical_cpus, "cpu.logical_count"),
        },
        "cpu": {
            "usage_percent": _percentage(psutil.cpu_percent(interval=0.1), "cpu.usage"),
        },
        "memory": {
            "total_bytes": _nonnegative_int(memory.total, "memory.total"),
            "used_bytes": _nonnegative_int(memory.used, "memory.used"),
            "available_bytes": _nonnegative_int(memory.available, "memory.available"),
            "usage_percent": _percentage(memory.percent, "memory.usage"),
        },
        "system_disk": {
            "total_bytes": _nonnegative_int(disk.total, "disk.total"),
            "used_bytes": _nonnegative_int(disk.used, "disk.used"),
            "free_bytes": _nonnegative_int(disk.free, "disk.free"),
            "usage_percent": _percentage(disk.percent, "disk.usage"),
        },
        "network_totals": {
            "bytes_sent": sent_bytes,
            "bytes_received": received_bytes,
        },
        "uptime_seconds": _nonnegative_int(now - boot_time, "uptime"),
        "process_count": _nonnegative_int(len(psutil.pids()), "process.count"),
    }
