from types import SimpleNamespace

import pytest

import el_agent.diagnostics as diagnostics


def _mock_metrics(monkeypatch, *, cpu_percent=12.5):
    monkeypatch.setattr(diagnostics.platform, "system", lambda: "Windows")
    monkeypatch.setattr(diagnostics.platform, "release", lambda: "11")
    monkeypatch.setattr(diagnostics.platform, "machine", lambda: "AMD64")
    monkeypatch.setattr(diagnostics, "_system_disk_root", lambda: "C:\\")
    monkeypatch.setattr(diagnostics.psutil, "cpu_count", lambda logical=True: 8)
    monkeypatch.setattr(diagnostics.psutil, "cpu_percent", lambda interval=0.1: cpu_percent)
    monkeypatch.setattr(
        diagnostics.psutil,
        "virtual_memory",
        lambda: SimpleNamespace(total=1000, used=400, available=600, percent=40.0),
    )
    monkeypatch.setattr(
        diagnostics.psutil,
        "disk_usage",
        lambda _path: SimpleNamespace(total=2000, used=1000, free=1000, percent=50.0),
    )
    monkeypatch.setattr(
        diagnostics.psutil,
        "net_io_counters",
        lambda pernic=False: SimpleNamespace(bytes_sent=123, bytes_recv=456),
    )
    monkeypatch.setattr(diagnostics.psutil, "boot_time", lambda: 1000.0)
    monkeypatch.setattr(diagnostics.psutil, "pids", lambda: [1, 2, 3])
    monkeypatch.setattr(diagnostics.time, "time", lambda: 1600.0)


def test_system_status_returns_only_aggregate_read_only_metrics(monkeypatch):
    _mock_metrics(monkeypatch)
    result = diagnostics.get_system_status()

    assert result["platform"] == {
        "system": "Windows",
        "release": "11",
        "architecture": "AMD64",
        "logical_cpu_count": 8,
    }
    assert result["cpu"]["usage_percent"] == 12.5
    assert result["memory"]["total_bytes"] == 1000
    assert result["system_disk"]["free_bytes"] == 1000
    assert result["network_totals"] == {"bytes_sent": 123, "bytes_received": 456}
    assert result["uptime_seconds"] == 600
    assert result["process_count"] == 3
    assert not {"hostname", "ip_address", "mac_address", "processes", "clipboard"} & set(result)


def test_system_status_rejects_non_finite_cpu_metrics(monkeypatch):
    _mock_metrics(monkeypatch, cpu_percent=float("nan"))
    with pytest.raises(RuntimeError, match="cpu.usage"):
        diagnostics.get_system_status()
