from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_readme_distinguishes_windows_heartbeat_from_android_task_consumer() -> None:
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    assert "Windows Python Hub client is heartbeat-only" in readme
    assert "does not claim or complete Hub tasks" in readme
    assert "foreground-only owner-approved Hub app.launch consumer" in readme
    assert "Android stack and Windows Hub task consumer remain draft changes" not in readme


def test_android_quickstart_records_merged_consumer_and_pending_device_acceptance() -> None:
    quickstart = (ROOT / "docs" / "android-quickstart.md").read_text(encoding="utf-8")
    assert "PR #25" in quickstart
    assert "merged on 2026-11-23" in quickstart
    assert "physical-device acceptance" in quickstart
    assert "remains in draft PR #25" not in quickstart
    assert "is not merged" not in quickstart


def test_roadmap_does_not_mark_windows_hub_task_consumer_as_implemented() -> None:
    roadmap = (ROOT / "docs" / "ROADMAP.md").read_text(encoding="utf-8")
    assert "Android Hub task consumer — merged foreground preview" in roadmap
    assert "Windows Python Hub client remains heartbeat-only" in roadmap
    assert "a Windows task consumer is not implemented" in roadmap
    assert "Windows/Android draft consumers" not in roadmap


def test_security_docs_preserve_platform_specific_hub_task_boundary() -> None:
    security = (ROOT / "docs" / "SECURITY.md").read_text(encoding="utf-8")
    assert "Windows Python Hub client is heartbeat-only" in security
    assert "Android's manual foreground-only app.launch consumer is merged on main" in security
