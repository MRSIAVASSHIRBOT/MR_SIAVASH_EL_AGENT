from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_readme_distinguishes_merged_windows_and_android_task_consumers() -> None:
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    assert "bounded outbound Windows Hub task consumer is merged into main (PR #49)" in readme
    assert "Pairing is heartbeat-only by default" in readme
    assert "polling starts only after the owner separately grants" in readme
    assert "foreground-only owner-approved Hub `app.launch` consumer" in readme
    assert "L15 runtime-supervision slice and owner-confirmed Windows workspace/process operations are merged in PR #55" in readme
    assert "Live Hub Staging and physical-device acceptance remain pending" in readme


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
    assert "Windows also has a merged bounded outbound consumer (PR #49)" in roadmap
    assert "starts heartbeat-only and polls only after" in roadmap
    assert "L15 runtime-supervision slice and owner-approved Windows workspace/process operations were merged in PR #55" in roadmap


def test_security_docs_preserve_platform_specific_hub_task_boundaries() -> None:
    security = (ROOT / "docs" / "SECURITY.md").read_text(encoding="utf-8")
    assert "bounded Windows task consumer is merged on main in PR #49" in security
    assert "Pairing starts heartbeat-only" in security
    assert "Windows does not poll until `app.launch` or `screen.capture` is separately granted" in security
    assert "Android's manual foreground-only `app.launch` consumer is also merged on main" in security
    assert "Live Hub Staging, revocation/expiry, and physical-device acceptance remain release gates" in security


def test_phase_audit_uses_current_main_and_keeps_physical_acceptance_open() -> None:
    audit = (ROOT / "docs" / "PHASE_AUDIT_L0_L19.md").read_text(encoding="utf-8")
    assert "2026-12-12" in audit
    assert "d0d9dc3be50725c4666a915ac3dceb21b652c836" in audit
    assert "PR #55 merged" in audit
    assert "Physical-device runtime acceptance remains outstanding" in audit
    assert "review branch" not in audit


def test_process_close_security_docs_match_the_wm_close_implementation() -> None:
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    security = (ROOT / "docs" / "SECURITY.md").read_text(encoding="utf-8")
    assert "WM_CLOSE" in readme
    assert "WM_CLOSE" in security
    assert "force-kill fallback" in security
