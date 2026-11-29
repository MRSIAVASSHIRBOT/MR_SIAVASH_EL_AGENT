import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOWS = ROOT / ".github" / "workflows"


def test_all_external_actions_are_pinned_to_full_commit_shas():
    for workflow in sorted(WORKFLOWS.glob("*.yml")):
        for line_number, line in enumerate(workflow.read_text(encoding="utf-8").splitlines(), 1):
            if not re.match(r"^\s*(?:-\s*)?uses:\s*", line):
                continue
            reference = line.split("uses:", 1)[1].strip().split()[0]
            assert re.fullmatch(r".+@[0-9a-f]{40}", reference), (
                f"{workflow.relative_to(ROOT)}:{line_number} uses a mutable action ref: {reference}"
            )


def test_security_and_supply_chain_workflows_are_present():
    security = (WORKFLOWS / "workflow-security.yml").read_text(encoding="utf-8")
    scorecard = (WORKFLOWS / "scorecard.yml").read_text(encoding="utf-8")
    assert "zizmorcore/zizmor-action@" in security
    assert "online-audits: true" in security
    assert "ossf/scorecard-action@" in scorecard
    assert "publish_results: false" in scorecard


def test_python_ci_runs_dependency_audit_and_lint():
    ci = (WORKFLOWS / "ci.yml").read_text(encoding="utf-8")
    assert "pip-audit --skip-editable" in ci
    assert "ruff check src tests" in ci
    assert 'select = ["E4", "E7", "E9", "F", "B"]' in (ROOT / "pyproject.toml").read_text(encoding="utf-8")
    assert "persist-credentials: false" in ci

def test_all_checkout_steps_disable_persisted_credentials():
    for workflow in sorted(WORKFLOWS.glob("*.yml")):
        source = workflow.read_text(encoding="utf-8")
        checkout_count = len(
            re.findall(r"^\s*(?:-\s*)?uses:\s*actions/checkout@[0-9a-f]{40}\b", source, re.MULTILINE)
        )
        persisted_credential_settings = len(
            re.findall(r"^\s*persist-credentials:\s*false\s*$", source, re.MULTILINE)
        )
        assert persisted_credential_settings == checkout_count, (
            f"{workflow.name}: {checkout_count} checkout steps, but "
            f"{persisted_credential_settings} explicit credential protections"
        )
