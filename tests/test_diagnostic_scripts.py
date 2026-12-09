from __future__ import annotations

import json

import pytest

from el_agent import diagnostic_scripts


def test_catalogue_contains_only_fixed_read_only_script_ids():
    scripts = diagnostic_scripts.list_diagnostic_scripts()
    assert {item["id"] for item in scripts} == {
        "python.runtime", "powershell.version", "powershell.os_summary"
    }
    assert all(item["mutating"] is False for item in scripts)


def test_python_runtime_uses_static_isolated_code(monkeypatch):
    commands = []
    def run(arguments, *, timeout=6.0):
        commands.append((arguments, timeout))
        return json.dumps({
            "version": "3.11.9",
            "implementation": "CPython",
            "architecture": "64bit",
        })
    monkeypatch.setattr(diagnostic_scripts, "_run_fixed_process", run)
    result = diagnostic_scripts.run_diagnostic_script("python.runtime")
    assert result["result"]["version"] == "3.11.9"
    assert commands[0][0][1:3] == ["-I", "-c"]
    assert commands[0][1] == 6.0
    assert "import json,platform,sys;" in commands[0][0][3]


def test_powershell_scripts_use_only_fixed_command_and_no_shell(monkeypatch):
    calls = []
    monkeypatch.setattr(diagnostic_scripts.sys, "platform", "win32")
    monkeypatch.setattr(diagnostic_scripts.shutil, "which", lambda name: "C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe")
    def run(arguments, *, timeout=6.0):
        calls.append(arguments)
        return "7.5.0"
    monkeypatch.setattr(diagnostic_scripts, "_run_fixed_process", run)
    result = diagnostic_scripts.run_diagnostic_script("powershell.version")
    assert result["result"] == "7.5.0"
    assert calls[0][-2] == "-Command"
    assert calls[0][-1] == "$PSVersionTable.PSVersion.ToString()"


def test_arbitrary_script_id_is_rejected():
    with pytest.raises(ValueError):
        diagnostic_scripts.run_diagnostic_script("powershell." + "Get-Process")
