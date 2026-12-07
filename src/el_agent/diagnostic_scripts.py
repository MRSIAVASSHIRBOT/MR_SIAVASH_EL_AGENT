"""Fixed, read-only Python and PowerShell diagnostic scripts.

No caller-supplied source, command text, arguments, or executable paths are accepted.
"""
from __future__ import annotations

import json
import shutil
import subprocess
import sys
from typing import Any

SCRIPT_CATALOGUE = {
    "python.runtime": {
        "runtime": "python",
        "description": "Python version, implementation and architecture",
        "mutating": False,
    },
    "powershell.version": {
        "runtime": "powershell",
        "description": "PowerShell engine version",
        "mutating": False,
    },
    "powershell.os_summary": {
        "runtime": "powershell",
        "description": "Windows edition, release and architecture",
        "mutating": False,
    },
}

_PYTHON_CODE = (
    "import json,platform,sys;"
    "print(json.dumps({'version':platform.python_version(),"
    "'implementation':platform.python_implementation(),"
    "'architecture':platform.architecture()[0]}))"
)
_POWERSHELL_COMMANDS = {
    "powershell.version": "$PSVersionTable.PSVersion.ToString()",
    "powershell.os_summary": (
        "Get-CimInstance Win32_OperatingSystem | "
        "Select-Object Caption, Version, OSArchitecture | ConvertTo-Json -Compress"
    ),
}


class DiagnosticScriptError(RuntimeError):
    """A fixed diagnostic script could not run safely."""


def list_diagnostic_scripts() -> list[dict[str, Any]]:
    return [
        {"id": script_id, **metadata}
        for script_id, metadata in SCRIPT_CATALOGUE.items()
    ]


def _run_fixed_process(arguments: list[str], *, timeout: float = 6.0) -> str:
    try:
        result = subprocess.run(
            arguments,
            shell=False,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
            check=False,
            stdin=subprocess.DEVNULL,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
    except (OSError, subprocess.SubprocessError) as exc:
        raise DiagnosticScriptError("The fixed diagnostic runtime is unavailable.") from exc
    if result.returncode != 0:
        raise DiagnosticScriptError("The fixed diagnostic script returned an error.")
    output = result.stdout.strip()
    if not output or len(output.encode("utf-8")) > 4096:
        raise DiagnosticScriptError("The diagnostic output was empty or exceeded its limit.")
    return output


def run_diagnostic_script(script_id: str) -> dict[str, Any]:
    if not isinstance(script_id, str) or script_id not in SCRIPT_CATALOGUE:
        raise ValueError("Diagnostic script is not allowlisted.")
    metadata = SCRIPT_CATALOGUE[script_id]
    if script_id == "python.runtime":
        output = _run_fixed_process([sys.executable, "-I", "-c", _PYTHON_CODE])
        try:
            parsed = json.loads(output)
        except json.JSONDecodeError as exc:
            raise DiagnosticScriptError("Python runtime returned invalid diagnostic JSON.") from exc
        if not isinstance(parsed, dict) or set(parsed) != {"version", "implementation", "architecture"}:
            raise DiagnosticScriptError("Python runtime returned an invalid diagnostic shape.")
        if any(not isinstance(value, str) or len(value) > 80 for value in parsed.values()):
            raise DiagnosticScriptError("Python runtime returned invalid diagnostic values.")
        return {"id": script_id, "runtime": metadata["runtime"], "result": parsed}
    if script_id.startswith("powershell."):
        if sys.platform != "win32":
            raise DiagnosticScriptError("PowerShell diagnostics are available only on Windows.")
        executable = shutil.which("powershell.exe") or shutil.which("pwsh.exe")
        if executable is None:
            raise DiagnosticScriptError("PowerShell is not installed or is not on PATH.")
        output = _run_fixed_process([
            executable, "-NoLogo", "-NoProfile", "-NonInteractive",
            "-Command", _POWERSHELL_COMMANDS[script_id],
        ])
        return {"id": script_id, "runtime": metadata["runtime"], "result": output[:4096]}
    raise ValueError("Diagnostic script is not allowlisted.")
