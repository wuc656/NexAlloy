#!/usr/bin/env python3
"""ADB APK puller and runtime Xposed/DexKit smoke test runner for NexAlloy fork apps."""

from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import zipfile

FORK_APPS: dict[str, str] = {
    "facebook": "com.facebook.katana",
    "messenger": "com.facebook.orca",
    "instagram": "com.instagram.android",
    "threads": "com.instagram.barcelona",
    "telegram": "org.telegram.messenger",
    "twitch": "tv.twitch.android.app",
    "line": "jp.naver.line.android",
}

UPSTREAM_APPS: dict[str, str] = {
    "youtube": "com.google.android.youtube",
    "music": "com.google.android.apps.youtube.music",
    "reddit": "com.reddit.frontpage",
    "newx": "com.twitter.android",
}

ALL_APPS: dict[str, str] = {**FORK_APPS, **UPSTREAM_APPS}

EXPECTED_LEGACY_FINGERPRINTS: dict[str, set[str]] = {
    "com.facebook.katana": {"reelsAdBreakBannerFetchMethod"},
    "com.facebook.orca": {"LoadInboxAdsFingerprint"},
    "com.instagram.android": {"mediaAdDetailsGetter"},
}
DEFAULT_SMOKE_EXCLUDED_APPS: set[str] = {"line"}

CRITICAL_EXCEPTION_RE = re.compile(
    r"\b("
    r"NoSuchMethodError|NoSuchMethodException|"
    r"NoSuchFieldError|NoSuchFieldException|"
    r"ClassNotFoundException|NoClassDefFoundError|"
    r"ClassCastException|LinkageError|"
    r"IllegalAccessError|VerifyError|"
    r"DependedHookFailedException"
    r")\b"
)
FAILED_PATCHES_RE = re.compile(r"Error while applying patches:\s*(.+)")
DEPENDED_HOOK_RE = re.compile(r"Depended hook\s+(.+?)\s+failed")
FINGERPRINT_NOT_FOUND_RE = re.compile(r"Fingerprint\s+(\S+)\s+Not Found")
HANDLE_LOAD_RE = re.compile(r"handleLoadPackage:\s*(\d+)ms")
NEXALLOY_VERSION_RE = re.compile(r"NexAlloy version:\s*(.+)")
CACHED_KEYS_RE = re.compile(r"Using cached keys:\s*(true|false)")
VERSION_NAME_RE = re.compile(r"^\s*versionName=([^\s]+)", re.MULTILINE)
VERSION_CODE_RE = re.compile(r"^\s*versionCode=(\d+)", re.MULTILINE)
THREADTIME_LINE_RE = re.compile(
    r"^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3}\s+(\d+)\s+\d+\s+([VDIWEFA])\s+(.+?):\s*(.*)$"
)


@dataclass
class SmokeResult:
    alias: str
    package: str
    status: str  # PASS | WARN | FAIL | SKIP
    version_name: str | None = None
    version_code: str | None = None
    module_loaded: bool = False
    completed: bool = False
    used_cache: bool | None = None
    load_ms: int | None = None
    process_alive: bool = False
    failed_patches: list[str] = field(default_factory=list)
    fatal_crashes: list[str] = field(default_factory=list)
    xposed_errors: list[str] = field(default_factory=list)
    missing_fingerprints: list[str] = field(default_factory=list)
    expected_missing_fingerprints: list[str] = field(default_factory=list)
    notes: list[str] = field(default_factory=list)
    matched_lines: list[str] = field(default_factory=list)


def run_adb(
    args: list[str],
    serial: str | None = None,
    *,
    timeout: float = 60.0,
    check: bool = False,
) -> subprocess.CompletedProcess[str]:
    cmd = ["adb"]
    if serial:
        cmd.extend(["-s", serial])
    cmd.extend(args)
    proc = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )
    if check and proc.returncode != 0:
        raise RuntimeError(f"Command {' '.join(cmd)} failed ({proc.returncode}): {proc.stderr.strip()}")
    return proc


def ensure_adb_device(connect: str | None, serial: str | None) -> str:
    run_adb(["start-server"], timeout=15.0)
    if connect:
        proc = run_adb(["connect", connect], timeout=15.0)
        out = (proc.stdout + "\n" + proc.stderr).strip()
        if proc.returncode != 0 and "already connected" not in out.lower():
            raise RuntimeError(f"adb connect {connect} failed: {out}")
        if not serial:
            serial = connect

    devs_proc = run_adb(["devices"], timeout=15.0, check=True)
    online: list[str] = []
    for line in devs_proc.stdout.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            online.append(parts[0])

    if serial:
        if serial not in online:
            raise RuntimeError(f"Target device '{serial}' not online. Connected devices: {online}")
        return serial

    if len(online) == 1:
        return online[0]
    if not online:
        raise RuntimeError("No ADB devices connected. Pass --connect <ip:port> or --serial <id>.")
    raise RuntimeError(f"Multiple ADB devices connected ({online}). Specify --serial <id>.")


def resolve_targets(
    apps_arg: str | None,
    pkgs_arg: list[str] | None,
    include_upstream: bool,
    exclude_defaults: set[str] | None = None,
) -> list[tuple[str, str]]:
    if pkgs_arg:
        reverse = {v: k for k, v in ALL_APPS.items()}
        return [(reverse.get(pkg, pkg), pkg) for pkg in pkgs_arg]

    pool = ALL_APPS if include_upstream else FORK_APPS
    if not apps_arg:
        excluded = exclude_defaults or set()
        return [(k, v) for k, v in FORK_APPS.items() if k not in excluded]

    selected: list[tuple[str, str]] = []
    for token in [t.strip() for t in apps_arg.split(",") if t.strip()]:
        if token in pool:
            selected.append((token, pool[token]))
        elif token in pool.values():
            alias = next(k for k, v in pool.items() if v == token)
            selected.append((alias, token))
        else:
            raise ValueError(f"Unknown app '{token}'. Available: {', '.join(pool.keys())}")
    return selected


def get_installed_package_info(serial: str, package: str) -> tuple[str | None, str | None, str | None]:
    pm_proc = run_adb(["shell", "pm", "path", package], serial=serial, timeout=15.0)
    if pm_proc.returncode != 0 or "package:" not in pm_proc.stdout:
        return None, None, None

    apk_paths = [
        line.strip().removeprefix("package:")
        for line in pm_proc.stdout.splitlines()
        if line.strip().startswith("package:")
    ]
    base_apk = next((p for p in apk_paths if p.endswith("/base.apk")), apk_paths[0] if apk_paths else None)

    dump_proc = run_adb(["shell", "dumpsys", "package", package], serial=serial, timeout=15.0)
    version_name = None
    version_code = None
    if dump_proc.returncode == 0:
        if m := VERSION_NAME_RE.search(dump_proc.stdout):
            version_name = m.group(1)
        if m := VERSION_CODE_RE.search(dump_proc.stdout):
            version_code = m.group(1)
    return base_apk, version_name, version_code


def cmd_pull_apks(args: argparse.Namespace) -> int:
    serial = ensure_adb_device(args.connect, args.serial)
    targets = resolve_targets(args.apps, args.pkg, args.include_upstream)
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    failures = 0
    for alias, package in targets:
        base_apk, version_name, version_code = get_installed_package_info(serial, package)
        if not base_apk:
            print(f"[SKIP] {alias} ({package}): not installed on device")
            if args.strict:
                failures += 1
            continue

        ver_tag = version_name or "unknown"
        code_suffix = f"-{version_code}" if version_code else ""
        dest = out_dir / f"{package}-{ver_tag}{code_suffix}.apk"

        if not args.keep_old:
            for old in out_dir.glob(f"{package}-*.apk"):
                if old != dest:
                    old.unlink()

        if dest.exists() and not args.force and zipfile.is_zipfile(dest):
            print(f"[CACHED] {alias}: {dest} (already present)")
            continue

        print(f"[PULL] {alias} ({ver_tag}{code_suffix}) -> {dest}")
        proc = run_adb(["pull", base_apk, str(dest)], serial=serial, timeout=120.0)
        if proc.returncode != 0 or not dest.exists():
            print(f"[FAIL] {alias}: adb pull failed: {proc.stderr.strip()}")
            failures += 1
            continue

        try:
            with zipfile.ZipFile(dest) as zf:
                dex_count = sum(1 for n in zf.namelist() if n.endswith(".dex"))
            print(f"       OK ({dest.stat().st_size / (1024 * 1024):.1f} MB, {dex_count} dex)")
        except zipfile.BadZipFile:
            print(f"[FAIL] {alias}: pulled file is not a valid APK/zip: {dest}")
            failures += 1

    return 1 if failures else 0


def analyze_logcat(
    alias: str,
    package: str,
    log_text: str,
    *,
    version_name: str | None = None,
    version_code: str | None = None,
    target_pids: set[str] | None = None,
    process_alive: bool = True,
) -> SmokeResult:
    result = SmokeResult(
        alias=alias,
        package=package,
        status="PASS",
        version_name=version_name,
        version_code=version_code,
        process_alive=process_alive,
    )

    known_pids = set(target_pids or set())
    lines = log_text.splitlines()

    # First pass: discover PIDs associated with this package's NexAlloy / Xposed / Process lines
    for line in lines:
        m = THREADTIME_LINE_RE.match(line)
        if not m:
            continue
        pid, _level, _tag, msg = m.groups()
        if f"{package} version:" in msg or f"{package} handleLoadPackage:" in msg or f"Process: {package}," in msg:
            known_pids.add(pid)

    seen_failed_patches: set[str] = set()
    seen_missing_fps: set[str] = set()
    seen_xposed_errors: set[str] = set()
    seen_crashes: set[str] = set()

    in_fatal_for_pkg = False
    for line in lines:
        m = THREADTIME_LINE_RE.match(line)
        if m:
            pid, level, tag, msg = m.groups()
            tag_clean = tag.strip()
        else:
            pid, level, tag_clean, msg = "", "", "", line

        is_nexalloy_tag = (
            "LSPosed" in tag_clean
            or "Xposed" in tag_clean
            or tag_clean.startswith("morphe:")
            or "NexAlloy" in msg
        )
        is_target_pid = bool(pid and pid in known_pids)

        if "NexAlloy version:" in msg or f"{package} version:" in msg:
            result.module_loaded = True
            result.matched_lines.append(line)

        if cm := CACHED_KEYS_RE.search(msg):
            result.used_cache = cm.group(1) == "true"

        if hm := HANDLE_LOAD_RE.search(msg):
            if package in msg:
                result.completed = True
                result.load_ms = int(hm.group(1))
                result.matched_lines.append(line)

        if fm := FAILED_PATCHES_RE.search(msg):
            result.matched_lines.append(line)
            for p in fm.group(1).split(","):
                name = p.strip()
                if name and name not in seen_failed_patches:
                    seen_failed_patches.add(name)
                    result.failed_patches.append(name)

        if dm := DEPENDED_HOOK_RE.search(msg):
            hook_name = dm.group(1).strip()
            if hook_name not in seen_failed_patches:
                seen_failed_patches.add(hook_name)
                result.failed_patches.append(f"dependsOn:{hook_name}")
            result.matched_lines.append(line)

        if fpm := FINGERPRINT_NOT_FOUND_RE.search(msg):
            if not known_pids or is_target_pid:
                fp_name = fpm.group(1)
                if fp_name in EXPECTED_LEGACY_FINGERPRINTS.get(package, set()):
                    if fp_name not in result.expected_missing_fingerprints:
                        result.expected_missing_fingerprints.append(fp_name)
                elif fp_name not in seen_missing_fps:
                    seen_missing_fps.add(fp_name)
                    result.missing_fingerprints.append(fp_name)

        if "FATAL EXCEPTION" in msg and (is_target_pid or package in line):
            in_fatal_for_pkg = True
            seen_crashes.add(line)
            result.matched_lines.append(line)
            continue

        if in_fatal_for_pkg:
            if tag_clean == "AndroidRuntime" and is_target_pid:
                if f"Process: {package}" in msg or CRITICAL_EXCEPTION_RE.search(msg) or "Exception" in msg or "Error" in msg:
                    seen_crashes.add(line)
                    result.matched_lines.append(line)
                continue
            else:
                in_fatal_for_pkg = False

        if tag_clean == "AndroidRuntime" and level == "E" and (is_target_pid or f"Process: {package}," in msg):
            seen_crashes.add(line)
            result.matched_lines.append(line)

        if is_nexalloy_tag and (
            CRITICAL_EXCEPTION_RE.search(msg) or (tag_clean.startswith("morphe:") and level == "E")
        ):
            if line not in seen_xposed_errors:
                seen_xposed_errors.add(line)
                result.xposed_errors.append(line)
                result.matched_lines.append(line)

    result.fatal_crashes = list(seen_crashes)

    if result.failed_patches or result.fatal_crashes or result.xposed_errors:
        result.status = "FAIL"
    elif not result.module_loaded:
        result.status = "FAIL"
        result.notes.append(f"No NexAlloy/Xposed logs detected — check LSPosed module scope for {package}")
    elif not result.process_alive:
        result.status = "WARN"
        result.notes.append("Target process exited during settle window without FATAL EXCEPTION")
    elif result.missing_fingerprints:
        result.status = "WARN"
        result.notes.append(f"{len(result.missing_fingerprints)} fingerprint(s) logged 'Not Found' (guarded by runCatching)")

    return result


def launch_package(serial: str, package: str) -> None:
    resolve_proc = run_adb(
        ["shell", "cmd", "package", "resolve-activity", "--brief", "-c", "android.intent.category.LAUNCHER", package],
        serial=serial,
        timeout=15.0,
    )
    component = None
    if resolve_proc.returncode == 0:
        for line in reversed(resolve_proc.stdout.splitlines()):
            s = line.strip()
            if "/" in s and not s.startswith("priority="):
                component = s
                break

    if component:
        start_proc = run_adb(["shell", "am", "start", "-W", "-n", component], serial=serial, timeout=20.0)
        if start_proc.returncode == 0:
            return

    run_adb(
        ["shell", "monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1"],
        serial=serial,
        timeout=20.0,
    )


def cmd_smoke(args: argparse.Namespace) -> int:
    serial = ensure_adb_device(args.connect, args.serial)
    targets = resolve_targets(
        args.apps, args.pkg, args.include_upstream, exclude_defaults=DEFAULT_SMOKE_EXCLUDED_APPS
    )
    results: list[SmokeResult] = []

    for alias, package in targets:
        base_apk, version_name, version_code = get_installed_package_info(serial, package)
        if not base_apk:
            res = SmokeResult(alias=alias, package=package, status="SKIP", notes=["Not installed on device"])
            results.append(res)
            print(f"[SKIP] {alias} ({package}): not installed")
            continue

        run_adb(["shell", "am", "force-stop", package], serial=serial, timeout=15.0)
        clear_proc = run_adb(["logcat", "-c"], serial=serial, timeout=10.0)
        since_ts: str | None = None
        if clear_proc.returncode != 0:
            ts_proc = run_adb(["shell", "date", "+%m-%d %H:%M:%S.000"], serial=serial, timeout=10.0)
            since_ts = ts_proc.stdout.strip() or None

        launch_package(serial, package)

        deadline = time.monotonic() + args.timeout
        log_text = ""
        while time.monotonic() < deadline:
            log_cmd = ["logcat", "-d", "-v", "threadtime"]
            if since_ts:
                log_cmd.extend(["-T", since_ts])
            log_proc = run_adb(log_cmd, serial=serial, timeout=15.0)
            log_text = log_proc.stdout
            if (
                f"{package} handleLoadPackage:" in log_text
                or "Error while applying patches:" in log_text
                or ("FATAL EXCEPTION" in log_text and package in log_text)
            ):
                break
            time.sleep(0.5)

        if args.settle > 0:
            time.sleep(args.settle)

        log_cmd = ["logcat", "-d", "-v", "threadtime"]
        if since_ts:
            log_cmd.extend(["-T", since_ts])
        final_log = run_adb(log_cmd, serial=serial, timeout=20.0).stdout
        pid_proc = run_adb(["shell", "pidof", package], serial=serial, timeout=10.0)
        pids = {p for p in pid_proc.stdout.strip().split() if p.isdigit()}

        res = analyze_logcat(
            alias,
            package,
            final_log,
            version_name=version_name,
            version_code=version_code,
            target_pids=pids,
            process_alive=bool(pids),
        )
        results.append(res)

        if args.stop_after:
            run_adb(["shell", "am", "force-stop", package], serial=serial, timeout=15.0)

        cache_str = "cached" if res.used_cache else ("fresh" if res.used_cache is False else "?")
        ms_str = f"{res.load_ms}ms" if res.load_ms is not None else "n/a"
        print(
            f"[{res.status}] {alias} ({version_name or '?'}) | "
            f"hooked={res.module_loaded} done={res.completed} ({cache_str}, {ms_str}) "
            f"alive={res.process_alive}"
        )
        if res.failed_patches:
            print(f"       failedPatches: {', '.join(res.failed_patches)}")
        for err in res.fatal_crashes[:3]:
            print(f"       crash: {err}")
        for err in res.xposed_errors[:5]:
            print(f"       error: {err}")
        if res.missing_fingerprints:
            print(f"       missingFingerprints: {', '.join(res.missing_fingerprints)}")
        for note in res.notes:
            print(f"       note: {note}")

    report_path = Path(args.report)
    report_path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "serial": serial,
        "summary": {
            status: sum(1 for r in results if r.status == status)
            for status in ("PASS", "WARN", "FAIL", "SKIP")
        },
        "results": [asdict(r) for r in results],
    }
    report_path.write_text(json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"Report written to {report_path}")

    return 1 if any(r.status == "FAIL" for r in results) else 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)

    def add_common(p: argparse.ArgumentParser) -> None:
        p.add_argument("--connect", help="Wireless ADB endpoint, e.g. 192.168.4.101:40673")
        p.add_argument("-s", "--serial", help="ADB device serial")
        p.add_argument("--apps", help="Comma-separated app aliases or packages (pull-apks defaults to all 7 fork apps; smoke excludes line unless specified)")
        p.add_argument("--pkg", action="append", help="Explicit package name(s) to target")
        p.add_argument("--include-upstream", action="store_true", help="Allow upstream aliases (youtube, music, reddit, newx)")

    p_pull = subparsers.add_parser("pull-apks", help="Pull base.apk files from device into app/binaries/.fork")
    add_common(p_pull)
    p_pull.add_argument("--out-dir", default="app/binaries/.fork", help="Output APK directory (default: app/binaries/.fork)")
    p_pull.add_argument("--force", action="store_true", help="Re-pull even if matching APK already exists")
    p_pull.add_argument("--keep-old", action="store_true", help="Keep older APKs of the same package in out-dir")
    p_pull.add_argument("--strict", action="store_true", help="Fail if any requested app is not installed")

    p_smoke = subparsers.add_parser("smoke", help="Force-stop, launch, and scan logcat for NexAlloy/Xposed errors")
    add_common(p_smoke)
    p_smoke.add_argument("--timeout", type=float, default=25.0, help="Max seconds to wait for handleLoadPackage (default: 25)")
    p_smoke.add_argument("--settle", type=float, default=2.5, help="Extra settle seconds after init before reading logcat (default: 2.5)")
    p_smoke.add_argument("--stop-after", action="store_true", help="Force-stop each app after capturing logs")
    p_smoke.add_argument("--report", default="captures/smoke-report.json", help="JSON report output path")

    p_all = subparsers.add_parser("all", help="Run pull-apks followed by smoke")
    add_common(p_all)
    p_all.add_argument("--out-dir", default="app/binaries/.fork")
    p_all.add_argument("--force", action="store_true")
    p_all.add_argument("--keep-old", action="store_true")
    p_all.add_argument("--strict", action="store_true")
    p_all.add_argument("--timeout", type=float, default=25.0)
    p_all.add_argument("--settle", type=float, default=2.5)
    p_all.add_argument("--stop-after", action="store_true")
    p_all.add_argument("--report", default="captures/smoke-report.json")

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "pull-apks":
            return cmd_pull_apks(args)
        if args.command == "smoke":
            return cmd_smoke(args)
        if args.command == "all":
            rc = cmd_pull_apks(args)
            if rc != 0:
                return rc
            return cmd_smoke(args)
    except Exception as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
