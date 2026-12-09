"""Authenticated loopback-only API for the Windows companion."""
from __future__ import annotations
import asyncio
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Literal
from uuid import UUID
from fastapi import Depends, FastAPI, Header, HTTPException, Query, status
from fastapi.responses import FileResponse
from pydantic import BaseModel, ConfigDict, Field, field_validator
from el_agent.actions import APP_ALLOWLIST, capture_screenshot, launch_app
from el_agent.diagnostics import get_system_status
from el_agent.security import load_token, token_matches
from el_agent.service import screenshot_dir, task_store, scheduler_loop, hub_heartbeat_loop, hub_task_loop
from el_agent.store import TaskStore
from el_agent.providers import ProviderError, ProviderRouter
from el_agent.runtime import RuntimeMonitor, supervise_worker
from el_agent.diagnostic_scripts import (
    DiagnosticScriptError,
    list_diagnostic_scripts,
    run_diagnostic_script,
)
from el_agent.operations import (
    OperationError,
    default_workspace,
    delete_workspace_file,
    list_user_processes,
    list_workspace,
    read_text_file,
    terminate_allowlisted_process,
    write_text_file,
)

class ChatRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    prompt: str = Field(min_length=1, max_length=8000)
    mode: Literal["local", "online", "hybrid"] = "local"

    @field_validator("prompt")
    @classmethod
    def validate_prompt(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("prompt must not be blank")
        return value.strip()


class WorkspaceWriteRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    content: str = Field(max_length=1_000_000)
    owner_confirmed: bool


class WorkspaceDeleteRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    owner_confirmed: bool


class ScriptRunRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    owner_confirmed: bool


class ProcessStopRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    expected_name: Literal["notepad.exe", "calc.exe", "calculatorapp.exe", "mspaint.exe"]
    owner_confirmed: bool


class ScheduleRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    action: Literal["launch_app"]
    app_alias: Literal["notepad","calculator","explorer","browser","chatgpt"]
    run_at: datetime
    @field_validator("run_at")
    @classmethod
    def validate_time(cls, value: datetime) -> datetime:
        if value.tzinfo is None or value.utcoffset() is None:
            raise ValueError("run_at must include a timezone offset")
        value = value.astimezone(timezone.utc)
        now = datetime.now(timezone.utc)
        if value <= now or value > now + timedelta(days=30):
            raise ValueError("run_at must be in the next 30 days")
        return value

def create_app(
    *,
    token: str | None = None,
    store: TaskStore | None = None,
    screenshots: Path | None = None,
    workspace: Path | None = None,
) -> FastAPI:
    expected = token if token is not None else load_token()
    db = store if store is not None else task_store()
    output = screenshots if screenshots is not None else screenshot_dir()
    workspace_root = workspace if workspace is not None else default_workspace()
    monitor = RuntimeMonitor(("scheduler", "hub_heartbeat", "hub_tasks"))
    stop_event: asyncio.Event | None = None

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        nonlocal stop_event
        stop_event = asyncio.Event()
        workers = [
            asyncio.create_task(supervise_worker("scheduler", lambda: scheduler_loop(db), stop_event, monitor)),
            asyncio.create_task(supervise_worker("hub_heartbeat", hub_heartbeat_loop, stop_event, monitor)),
            asyncio.create_task(supervise_worker("hub_tasks", hub_task_loop, stop_event, monitor)),
        ]
        try:
            yield
        finally:
            stop_event.set()
            await asyncio.gather(*workers, return_exceptions=True)

    app = FastAPI(title="MR_SIAVASH_EL_AGENT", version="0.2.0", description="Local Windows companion; loopback-only.")
    app.state.runtime_monitor = monitor
    app.router.lifespan_context = lifespan
    async def auth(authorization: str | None = Header(default=None)) -> None:
        scheme, _, candidate = (authorization or "").partition(" ")
        if scheme.lower() != "bearer" or not token_matches(candidate, expected):
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or missing bearer token")
    @app.get("/health")
    async def health():
        return {"status":"ok","service":"MR_SIAVASH_EL_AGENT","version":"0.2.0"}

    @app.get("/v1/runtime")
    async def runtime_status(_: None = Depends(auth)):
        return {"workers": monitor.snapshot()}
    @app.get("/v1/system/status")
    async def system_status(_: None = Depends(auth)):
        """Return one explicit, authenticated, read-only system metrics snapshot."""
        try:
            return await asyncio.to_thread(get_system_status)
        except Exception as exc:
            # Do not expose host paths, provider details, or raw exception text.
            raise HTTPException(
                status_code=503, detail="System diagnostics unavailable"
            ) from exc

    @app.get("/v1/device")
    async def device(_: None = Depends(auth)):
        return {"platform":"windows","mode":"local","remote_access":False,
                "supported_apps":sorted([*APP_ALLOWLIST,"browser","chatgpt"]),
                "capabilities":["device.heartbeat","system.status.read_only.explicit","screen.capture.explicit","app.launch.allowlisted","task.schedule.launch","workspace.list.read_only","workspace.text.read","workspace.text.write.owner_confirmed","workspace.file.delete.owner_confirmed","process.list.read_only","process.terminate.allowlisted.owner_confirmed","diagnostics.script.fixed_read_only","assistant.chat.local","assistant.chat.online.opt_in","assistant.chat.hybrid.opt_in"]}
    @app.get("/v1/scripts")
    async def diagnostic_scripts(_: None = Depends(auth)):
        return {"scripts": list_diagnostic_scripts()}

    @app.post("/v1/scripts/{script_id}/run")
    async def run_diagnostic(script_id: str, payload: ScriptRunRequest, _: None = Depends(auth)):
        if script_id not in {"python.runtime", "powershell.version", "powershell.os_summary"}:
            raise HTTPException(status_code=422, detail="Diagnostic script is not allowlisted")
        if payload.owner_confirmed is not True:
            raise HTTPException(status_code=403, detail="Explicit owner confirmation is required")
        try:
            return await asyncio.to_thread(run_diagnostic_script, script_id)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail="Diagnostic script is not allowlisted") from exc
        except DiagnosticScriptError:
            raise HTTPException(status_code=503, detail="Fixed diagnostic runtime is unavailable") from None

    @app.get("/v1/workspace")
    async def workspace_list(limit: int = 100, _: None = Depends(auth)):
        try:
            return {"root_label": "Documents/MR_SIAVASH_EL_AGENT", "entries": await asyncio.to_thread(list_workspace, workspace_root, limit)}
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc

    @app.get("/v1/workspace/{relative_path:path}")
    async def workspace_read(relative_path: str, _: None = Depends(auth)):
        try:
            return await asyncio.to_thread(read_text_file, workspace_root, relative_path)
        except FileNotFoundError as exc:
            raise HTTPException(status_code=404, detail="Workspace file not found") from exc
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        except OSError:
            raise HTTPException(status_code=503, detail="Workspace file is unavailable") from None

    @app.put("/v1/workspace/{relative_path:path}")
    async def workspace_write(relative_path: str, payload: WorkspaceWriteRequest, _: None = Depends(auth)):
        if payload.owner_confirmed is not True:
            raise HTTPException(status_code=403, detail="Explicit owner confirmation is required")
        try:
            return await asyncio.to_thread(write_text_file, workspace_root, relative_path, payload.content)
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        except OSError:
            raise HTTPException(status_code=503, detail="Workspace write failed") from None

    @app.delete("/v1/workspace/{relative_path:path}")
    async def workspace_delete(relative_path: str, payload: WorkspaceDeleteRequest, _: None = Depends(auth)):
        if payload.owner_confirmed is not True:
            raise HTTPException(status_code=403, detail="Explicit owner confirmation is required")
        try:
            return await asyncio.to_thread(delete_workspace_file, workspace_root, relative_path)
        except FileNotFoundError as exc:
            raise HTTPException(status_code=404, detail="Workspace file not found") from exc
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        except OSError:
            raise HTTPException(status_code=503, detail="Workspace delete failed") from None

    @app.get("/v1/processes")
    async def processes(limit: int = Query(default=20, ge=1, le=50), _: None = Depends(auth)):
        try:
            return {"processes": await asyncio.to_thread(list_user_processes, limit)}
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc

    @app.post("/v1/processes/{pid}/terminate")
    async def terminate_process(pid: int, payload: ProcessStopRequest, _: None = Depends(auth)):
        if payload.owner_confirmed is not True:
            raise HTTPException(status_code=403, detail="Explicit owner confirmation is required")
        try:
            return await asyncio.to_thread(
                terminate_allowlisted_process,
                pid,
                payload.expected_name,
                owner_confirmed=True,
            )
        except FileNotFoundError as exc:
            raise HTTPException(status_code=404, detail="Process no longer exists") from exc
        except PermissionError as exc:
            raise HTTPException(status_code=403, detail=str(exc)) from exc
        except OperationError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc

    @app.post("/v1/assistant/chat")
    async def assistant_chat(payload: ChatRequest, _: None = Depends(auth)):
        try:
            result = await asyncio.to_thread(ProviderRouter().chat, payload.prompt, payload.mode)
            return {
                "content": result.content,
                "provider": result.provider,
                "model": result.model,
                "mode": result.mode,
                "latency_ms": result.latency_ms,
                "fallback_used": result.fallback_used,
            }
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        except ProviderError as exc:
            raise HTTPException(status_code=503, detail=str(exc)) from exc

    @app.post("/v1/screenshot",status_code=201)
    async def screenshot(_: None = Depends(auth)):
        try:
            return capture_screenshot(output)
        except RuntimeError as exc:
            raise HTTPException(status_code=501, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(status_code=500, detail="Screenshot capture failed") from exc
    @app.get("/v1/screenshots/{filename}")
    async def get_screenshot(filename: str, _: None = Depends(auth)):
        if not filename.startswith("screen-") or not filename.endswith(".png") or Path(filename).name != filename:
            raise HTTPException(status_code=404,detail="Screenshot not found")
        target = output / filename
        if not target.is_file():
            raise HTTPException(status_code=404, detail="Screenshot not found")
        return FileResponse(target,media_type="image/png",filename=filename)
    @app.post("/v1/apps/{alias}/launch")
    async def launch(alias: str, _: None = Depends(auth)):
        try:
            return launch_app(alias)
        except ValueError as exc:
            raise HTTPException(
                status_code=404, detail="Application alias is not allowlisted"
            ) from exc
        except RuntimeError as exc:
            raise HTTPException(status_code=501, detail=str(exc)) from exc
    @app.post("/v1/tasks",status_code=201)
    async def create_task(
        payload: ScheduleRequest,
        _: None = Depends(auth),
        idempotency_key: str | None = Header(
            default=None, alias="Idempotency-Key", min_length=1, max_length=128
        ),
    ):
        try:
            return db.create_launch(
                payload.run_at,
                payload.app_alias,
                idempotency_key=idempotency_key,
            )
        except ValueError as exc:
            raise HTTPException(status_code=409, detail=str(exc)) from exc
    @app.get("/v1/tasks")
    async def list_tasks(_: None = Depends(auth)):
        return {"tasks":db.list_tasks()}
    @app.delete("/v1/tasks/{task_id}")
    async def cancel_task(task_id: UUID, _: None = Depends(auth)):
        if not db.cancel(str(task_id)):
            raise HTTPException(status_code=409, detail="Task is not pending or does not exist")
        return {"task_id":str(task_id),"status":"cancelled"}
    return app
