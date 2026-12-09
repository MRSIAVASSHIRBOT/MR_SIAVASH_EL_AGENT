"""Bounded text workspace and owner-confirmed desktop process operations."""
from __future__ import annotations

import getpass
import logging
import os
import re
import stat
from pathlib import Path, PurePosixPath
from typing import Any

import psutil

logger = logging.getLogger(__name__)
MAX_TEXT_BYTES = 1_000_000
MAX_LIST_ITEMS = 100
TERMINATABLE_APPS = frozenset({"notepad.exe", "calc.exe", "calculatorapp.exe", "mspaint.exe"})
_CONTROL = re.compile(r"[\x00-\x1f\x7f]")


class OperationError(ValueError):
    """A requested local operation is outside the supported safe boundary."""


def _account_name(value: object) -> str | None:
    if not isinstance(value, str):
        return None
    # Reject malformed identities instead of deleting control characters, which
    # could collapse two distinct process owners into the same normalized name.
    if _CONTROL.search(value):
        return None
    cleaned = value.strip()
    if not cleaned:
        return None
    # Preserve the full principal. Stripping the domain lets DOMAIN_A\\user
    # collide with DOMAIN_B\\user and can expose or target another account's process.
    return cleaned.casefold() or None


def _current_account_name() -> str:
    try:
        current = psutil.Process(os.getpid()).username()
    except (psutil.Error, OSError):
        current = getpass.getuser()
    normalized = _account_name(current)
    if normalized is None:
        raise OperationError("Current Windows account identity is unavailable.")
    return normalized


def _is_current_user_process(process: psutil.Process) -> bool:
    try:
        return _account_name(process.username()) == _current_account_name()
    except (psutil.Error, OSError, AttributeError):
        return False


def _is_link_or_reparse_point(path: Path) -> bool:
    """Reject symlinks and Windows reparse points, including directory junctions."""
    try:
        metadata = path.lstat()
    except FileNotFoundError:
        return False
    except OSError as exc:
        raise OperationError("Workspace path cannot be inspected safely.") from exc

    if stat.S_ISLNK(metadata.st_mode):
        return True
    reparse_flag = getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0x400)
    return bool(getattr(metadata, "st_file_attributes", 0) & reparse_flag)


def default_workspace() -> Path:
    return Path.home() / "Documents" / "MR_SIAVASH_EL_AGENT"


def _safe_target(root: Path, relative_path: str) -> Path:
    root.mkdir(parents=True, exist_ok=True)
    if _is_link_or_reparse_point(root):
        raise OperationError("Workspace root cannot be a symbolic link.")
    if not isinstance(relative_path, str) or not relative_path or len(relative_path) > 240:
        raise OperationError("Workspace path is invalid.")
    if "\\" in relative_path or ":" in relative_path or relative_path.startswith("/"):
        raise OperationError("Workspace path must be a relative POSIX-style path.")
    if _CONTROL.search(relative_path):
        raise OperationError("Workspace path cannot contain control characters.")
    # Validate raw components before PurePosixPath normalizes dot and empty segments.
    raw_parts = relative_path.split("/")
    if any(part in {"", ".", ".."} for part in raw_parts):
        raise OperationError("Workspace path contains an invalid component.")
    parsed = PurePosixPath(relative_path)
    if any(part in {"", ".", ".."} for part in parsed.parts):
        raise OperationError("Workspace path contains an invalid component.")
    base = root.resolve()
    target = base.joinpath(*parsed.parts)
    # Reject symlinks in every existing component, including the final file.
    current = base
    for part in parsed.parts:
        current = current / part
        if _is_link_or_reparse_point(current):
            raise OperationError("Symbolic links are not allowed in the workspace.")
    resolved = target.resolve(strict=False)
    try:
        resolved.relative_to(base)
    except ValueError as exc:
        raise OperationError("Workspace path escapes its approved root.") from exc
    return target


def list_workspace(root: Path, limit: int = MAX_LIST_ITEMS) -> list[dict[str, Any]]:
    if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= MAX_LIST_ITEMS:
        raise OperationError("Workspace list limit must be between 1 and 100.")
    root.mkdir(parents=True, exist_ok=True)
    if _is_link_or_reparse_point(root):
        raise OperationError("Workspace root cannot be a symbolic link.")
    rows: list[dict[str, Any]] = []
    for item in sorted(root.iterdir(), key=lambda entry: entry.name.casefold()):
        if _is_link_or_reparse_point(item):
            continue
        rows.append({
            "name": item.name[:120],
            "kind": "directory" if item.is_dir() else "file",
            "size_bytes": item.stat().st_size if item.is_file() else None,
        })
        if len(rows) >= limit:
            break
    return rows


def read_text_file(root: Path, relative_path: str) -> dict[str, Any]:
    target = _safe_target(root, relative_path)
    if not target.is_file():
        raise FileNotFoundError("Workspace file not found.")
    if target.stat().st_size > MAX_TEXT_BYTES:
        raise OperationError("Workspace text file exceeds the 1 MB limit.")
    try:
        content = target.read_text(encoding="utf-8")
    except UnicodeDecodeError as exc:
        raise OperationError("Only UTF-8 text files can be read.") from exc
    return {"path": relative_path, "content": content, "size_bytes": len(content.encode("utf-8"))}


def write_text_file(root: Path, relative_path: str, content: str) -> dict[str, Any]:
    if not isinstance(content, str) or len(content.encode("utf-8")) > MAX_TEXT_BYTES:
        raise OperationError("Workspace content must be UTF-8 text no larger than 1 MB.")
    target = _safe_target(root, relative_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    # Re-check after directory creation to reject newly introduced symlinks.
    target = _safe_target(root, relative_path)
    temporary = target.with_name(target.name + ".elagent-tmp")
    if temporary.exists() or temporary.is_symlink():
        raise OperationError("Workspace temporary file already exists.")
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
    descriptor = os.open(temporary, flags, 0o600)
    try:
        with os.fdopen(descriptor, "w", encoding="utf-8", newline="") as stream:
            descriptor = -1
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, target)
    except Exception:
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            pass
        raise
    finally:
        if descriptor >= 0:
            os.close(descriptor)
    logger.info("local_operation action=workspace.write path=%s bytes=%d", relative_path, len(content.encode("utf-8")))
    return {"path": relative_path, "written_bytes": len(content.encode("utf-8")), "status": "written"}


def delete_workspace_file(root: Path, relative_path: str) -> dict[str, str]:
    target = _safe_target(root, relative_path)
    if not target.is_file():
        raise FileNotFoundError("Workspace file not found.")
    target.unlink()
    logger.info("local_operation action=workspace.delete path=%s", relative_path)
    return {"path": relative_path, "status": "deleted"}


def list_user_processes(limit: int = 20) -> list[dict[str, Any]]:
    if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 50:
        raise OperationError("Process list limit must be between 1 and 50.")
    rows: list[dict[str, Any]] = []
    try:
        current_user = _current_account_name()
        for process in psutil.process_iter(["pid", "name", "memory_info", "username"]):
            try:
                info = process.info
                if _account_name(info.get("username")) != current_user:
                    continue
                pid = info.get("pid")
                name = info.get("name")
                memory = info.get("memory_info")
                if isinstance(pid, bool) or not isinstance(pid, int) or not isinstance(name, str):
                    continue
                safe_name = _CONTROL.sub("", name)[:100]
                if not safe_name:
                    continue
                rss = int(memory.rss) if memory is not None else 0
                rows.append({"pid": pid, "name": safe_name, "memory_rss_bytes": max(0, rss)})
            except (psutil.Error, OSError, AttributeError, TypeError, ValueError):
                continue
    except (psutil.Error, OSError) as exc:
        raise OperationError("Process inventory is unavailable.") from exc
    rows.sort(key=lambda row: row["memory_rss_bytes"], reverse=True)
    return rows[:limit]


def _request_graceful_close(pid: int) -> int:
    """Post WM_CLOSE to visible top-level windows owned by an allowlisted process."""
    if os.name != "nt":
        raise OperationError("Graceful desktop close requests are supported only on Windows.")

    import ctypes
    from ctypes import wintypes

    user32 = ctypes.WinDLL("user32", use_last_error=True)
    callback_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    user32.EnumWindows.argtypes = [callback_type, wintypes.LPARAM]
    user32.EnumWindows.restype = wintypes.BOOL
    user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    user32.GetWindowThreadProcessId.restype = wintypes.DWORD
    user32.IsWindowVisible.argtypes = [wintypes.HWND]
    user32.IsWindowVisible.restype = wintypes.BOOL
    user32.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
    user32.PostMessageW.restype = wintypes.BOOL
    windows: list[int] = []

    @callback_type
    def collect_window(hwnd: int, _parameter: int) -> bool:
        window_pid = wintypes.DWORD()
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(window_pid))
        if window_pid.value == pid and user32.IsWindowVisible(hwnd):
            windows.append(hwnd)
        return True

    if not user32.EnumWindows(collect_window, 0):
        error = ctypes.get_last_error()
        if error:
            raise OperationError("Windows could not enumerate application windows.")

    notified = 0
    for hwnd in windows:
        if user32.PostMessageW(hwnd, 0x0010, 0, 0):  # WM_CLOSE
            notified += 1
    if notified == 0:
        raise OperationError("No visible application window accepted a graceful close request.")
    return notified


def terminate_allowlisted_process(pid: int, expected_name: str, *, owner_confirmed: bool) -> dict[str, Any]:
    """Request a graceful close; never force-terminate an application."""
    if not owner_confirmed:
        raise PermissionError("Explicit owner confirmation is required.")
    if isinstance(pid, bool) or not isinstance(pid, int) or pid <= 0:
        raise OperationError("Process ID is invalid.")
    if not isinstance(expected_name, str) or expected_name.casefold() not in TERMINATABLE_APPS:
        raise OperationError("Only explicitly supported user applications can be closed.")
    try:
        process = psutil.Process(pid)
        # Process.create_time() establishes psutil's PID identity. is_running()
        # detects PID reuse before and after ownership/name validation.
        process.create_time()
        if not process.is_running():
            raise FileNotFoundError("Process no longer exists.")
        if not _is_current_user_process(process):
            raise PermissionError("Process does not belong to the current Windows user.")
        actual_name = process.name()
        if actual_name.casefold() != expected_name.casefold():
            raise OperationError("Process identity changed; refusing to close it.")
        if not process.is_running():
            raise OperationError("Process identity changed; refusing to close it.")
        windows_notified = _request_graceful_close(pid)
        try:
            process.wait(timeout=2.0)
        except psutil.TimeoutExpired:
            logger.info(
                "local_operation action=process.graceful_close_requested pid=%d name=%s windows=%d",
                pid, expected_name.casefold(), windows_notified,
            )
            return {
                "pid": pid,
                "name": expected_name.casefold(),
                "status": "close_requested",
                "windows_notified": windows_notified,
            }
    except psutil.NoSuchProcess:
        raise FileNotFoundError("Process no longer exists.") from None
    except psutil.AccessDenied:
        raise PermissionError("Windows denied permission to inspect this application.") from None
    logger.info(
        "local_operation action=process.closed pid=%d name=%s windows=%d",
        pid, expected_name.casefold(), windows_notified,
    )
    return {
        "pid": pid,
        "name": expected_name.casefold(),
        "status": "closed",
        "windows_notified": windows_notified,
    }
