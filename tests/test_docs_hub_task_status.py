from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_readme_distinguishes_merged_windows_and_android_task_consumers() -> None:
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    assert "bounded outbound task consumer are merged into main (PR #49)" in readme
    assert "Pairing remains heartbeat-only by default" in readme
    assert "task polling starts only after the owner separately grants" in readme
    assert "foreground-only owner-approved Hub `app.launch` consumer" in readme
    assert "Live Hub Staging, revocation/expiry, and physical-device acceptance remain pending" in readme


def test_android_quickstart_records_merged_consumer_and_pending_device_acceptance() -> None:
    quickstart = (ROOT / "docs" / "android-quickstart.md").read_text(encoding="utf-8")
    assert "PR #25" in quickstart
    assert "merged on 2026-11-23" in quickstart
    assert "physical-device acceptance" in quickstart
    assert "remains in draft PR #25" not in quickstart
    assert "is not merged" not in quickstart


def test_roadmap_records_merged_windows_consumer_without_claiming_live_acceptance() -> None:
    roadmap = (ROOT / "docs" / "ROADMAP.md").read_text(encoding="utf-8")
    assert "Android Hub task consumer — merged foreground preview" in roadmap
    assert "Windows has a merged bounded outbound consumer (PR #49)" in roadmap
    assert "remains heartbeat-only by default" in roadmap
    assert "Live Hub Staging round-trip, credential revocation/expiry, and physical-device acceptance" in roadmap


def test_security_docs_preserve_platform_specific_hub_task_boundaries() -> None:
    security = (ROOT / "docs" / "SECURITY.md").read_text(encoding="utf-8")
    assert "The Windows task consumer is merged on main in PR #49." in security
    assert "Pairing is heartbeat-only by default" in security
    assert "Windows does not poll until `app.launch` or `screen.capture` is separately granted" in security
    assert "Android's manual foreground-only `app.launch` consumer is also merged on main" in security
    assert "Live Hub Staging, revocation/expiry, and physical-device acceptance remain release gates" in security
