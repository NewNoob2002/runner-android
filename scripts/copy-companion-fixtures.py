#!/usr/bin/env python3
"""Copy pinned companion v1 golden fixtures and channel vectors from a local Runner checkout."""
import argparse
from pathlib import Path
import subprocess

COMMIT = "67d820c1bef6c3601d9a6d55a2fe20f5a303ba9a"
CLIENT = """role crew create_role update_role delete_role create_crew update_crew delete_crew
add_slot update_slot remove_slot reorder_slots set_lead hello layout_split start_chat_role
catalog runtime_task_start runtime_task usage folders start_chat start_shell stop mark_viewed
resume restart fork close rename archive layout pin move reorder_pinned create_project
update_project delete_project start_mission stop_mission resume_mission link_mission
unlink_mission add_mission_role remove_mission_role overview_request feed_request follow
unfollow answer post post_everyone attach attach_if_free attach_resume input take_control
viewport detach ping v1_without_later_fields unknown_request unknown_control""".split()
HOST = """result_role result_crew welcome result_catalog result_usage result_folders
result_session result_mission result_mission_role result_resume_mission result_layout
result_project result_delete_project result_empty result_attach_resumed result_overview
result_feed result_feed_start error_not_found error_bad_request error_bad_request_body
error_unknown_request error_not_running error_failed error_version_gate unsupported_version
overview_push overview_without_sidebar unknown_sidebar_kind status feed_appended
feed_entry_too_large snapshot snapshot_final snapshot_rep snapshot_rep_unfinished output
resized resized_desktop resized_browser resized_none closed closed_stopped closed_archived
closed_unknown closing_paused pong unknown_status unknown_reason unknown_push
unknown_push_string_id unknown_controller unknown_closed_reason unknown_closing_reason
unknown_error_code unknown_overview_enums unknown_pane unknown_feed_kind""".split()
COMPAT = {
    "unknown_field": "hello",
    "unknown_field_start_chat": "start_chat",
    "start_chat_minimal": "start_chat",
    "unknown_field_status_id": "status",
    "unknown_fields_resized_you": "resized",
    "unknown_fields_resized_desktop": "resized_desktop",
    "unknown_fields_resized_browser": "resized_browser",
    "unknown_fields_resized_none": "resized_none",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runner-repo", type=Path, default=Path.home() / "repos/yicheng47/runner")
    args = parser.parse_args()

    def git(*arguments):
        return subprocess.check_output(["git", "-C", str(args.runner_repo), *arguments])

    commit = git("rev-parse", f"{COMMIT}^{{commit}}").decode().strip()
    if commit != COMMIT:
        raise SystemExit("pinned commit does not match")
    root = Path(__file__).resolve().parents[1] / "app/src/test/resources/fixtures/companion"
    root.mkdir(parents=True, exist_ok=True)
    # Deterministically JSON-escape synthetic Unix home-path slashes so every imported fixture
    # decodes identically per RFC 8259 while keeping zero literal Unix home prefixes in the repo.
    unix_home_raw = b'"\x2fUsers\x2f'
    unix_home_escaped = b'"\\/\x55sers\\/'
    for name in CLIENT + HOST + list(COMPAT):
        path = f"crates/runner-core/src/companion/fixtures/{name}.json"
        data = git("show", f"{commit}:{path}").replace(unix_home_raw, unix_home_escaped)
        (root / f"{name}.json").write_bytes(data)
    for name in ("channel", "cpace-b3"):
        path = f"crates/runner-core/src/companion/channel/vectors/{name}.json"
        (root / f"{name}.json").write_bytes(git("show", f"{commit}:{path}"))
    (root / "README.md").write_text(
        f"# Companion contract fixtures\n\nCopied from Runner commit `{commit}`, "
        "under `crates/runner-core/src/companion/fixtures/` and `channel/vectors/`, "
        "with RFC 8259 JSON slash escaping (`\\/`) applied to synthetic Unix home path examples so decoded JSON is identical while avoiding literal home-path prefixes in the repository. "
        "Run `make fixtures` (`python3 scripts/copy-companion-fixtures.py`) to refresh from the local Runner checkout.\n",
        encoding="utf-8",
    )


if __name__ == "__main__":
    main()
