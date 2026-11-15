"""Measure swipe-lock dismissal to drawn handles and optional edge readiness."""

import argparse
import json
import math
from pathlib import Path
import statistics
import subprocess
import time


ADB = Path(__file__).resolve().parents[1] / ".tools/android-sdk/platform-tools/adb.exe"

# Keep ADB round trips out of the timing loop. /proc/uptime has 10 ms resolution.
SNAPSHOT = r"""
uptime_ms() {
    read -r uptime rest < /proc/uptime
    echo "$((${uptime%.*} * 1000 + (10${uptime#*.} - 100) * 10))"
}
snapshot() {
    before=$(uptime_ms)
    state=$(dumpsys window -a | awk -v x="${edge_x:--1}" -v y="${edge_y:--1}" '
        function contains(left, top, right, bottom) {
            return left <= x && x < right && top <= y && y < bottom
        }
        x >= 0 && /mSystemGestureExclusion=/ && !seen_exclusion++ {
            region = $0
            while (match(region, /\(-?[0-9]+,-?[0-9]+,-?[0-9]+,-?[0-9]+\)/)) {
                split(substr(region, RSTART + 1, RLENGTH - 2), rect, ",")
                if (contains(rect[1], rect[2], rect[3], rect[4])) excluded = 1
                region = substr(region, RSTART + RLENGTH)
            }
        }
        x >= 0 && /mSource=InsetsSource.*type=systemGestures frame=/ && ++edge_sources <= 2 {
            frame = $4
            gsub(/\]\[/, ",", frame)
            gsub(/frame=|\[|\]/, "", frame)
            split(frame, rect, ",")
            if (contains(rect[1], rect[2], rect[3], rect[4])) in_back = 1
        }
        /isKeyguardShowing=/ {
            locked = ($0 ~ /isKeyguardShowing=true/)
        }
        /mAwake=/ {
            awake = ($0 ~ /mAwake=true/)
        }
        /Window #[0-9]+ Window\{/ {
            handle = ($0 ~ /io\.github\.minjj\.oho\}:$/)
        }
        handle && /Surface: shown=true.*mDrawState=HAS_DRAWN/ { drawn++ }
        END {
            if (locked == "" || awake == "") exit 1
            ready = excluded || (edge_sources >= 2 && !in_back)
            print awake + 0, locked + 0, drawn + 0, ready + 0
        }
    ') || exit 1
    after=$(uptime_ms)
    echo "$(((before + after) / 2)) $state"
}
"""

TRIAL = r"""
read -r stamp awake locked drawn ready <<EOF
$(snapshot)
EOF
[ "$awake" = 0 ] && [ "$drawn" = 0 ] || {
    echo "Screen-off check failed: $awake $drawn" >&2
    exit 1
}
(input keyevent KEYCODE_WAKEUP && sleep "$delay" && wm dismiss-keyguard) &
dismiss=$!
deadline=$(($(uptime_ms) + 6000))
settle=0
while [ "$(uptime_ms)" -lt "$deadline" ]; do
    read -r stamp awake locked drawn ready <<EOF
$(snapshot)
EOF
    [ -n "$drawn" ] || exit 1
    echo "$stamp $awake $locked $drawn $ready"
    if [ "$awake" = 1 ] && [ "$locked" = 0 ] && [ "$drawn" -ge "$expected" ] &&
        { [ "$edge_x" = -1 ] || [ "$ready" = 1 ]; }; then
        [ "$verify_locked" = 0 ] && [ "$edge_x" = -1 ] && break
        [ "$settle" = 0 ] && settle=$((stamp + 500))
        [ "$stamp" -ge "$settle" ] && break
    fi
    sleep 0.01
done
wait "$dismiss"
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("--trials", type=int, default=30)
    parser.add_argument("--screen-off-seconds", type=int, default=1)
    parser.add_argument("--wake-delay-ms", type=int, default=350)
    parser.add_argument("--expect-locked-handles", action="store_true")
    parser.add_argument("--max-p95-ms", type=int)
    parser.add_argument("--edge-point", nargs=2, type=int, metavar=("X", "Y"),
                        help="Measure when a point inside a handle is protected from system Back.")
    parser.add_argument("--max-edge-p95-ms", type=int)
    args = parser.parse_args()
    if args.trials < 1 or not 200 <= args.wake_delay_ms <= 3500:
        parser.error("Use at least one trial and a wake delay of 200–3500 ms.")
    if args.screen_off_seconds < 1:
        parser.error("The screen-off interval must be at least one second.")
    if args.edge_point and min(args.edge_point) < 0:
        parser.error("Use nonnegative screen coordinates for --edge-point.")
    if args.max_edge_p95_ms is not None and not args.edge_point:
        parser.error("--max-edge-p95-ms requires --edge-point.")

    def adb(*command, script=None):
        result = subprocess.run(
            [str(ADB), "-s", args.serial, *command],
            input=script, text=True, capture_output=True, timeout=20,
        )
        if result.returncode:
            raise SystemExit(result.stderr.strip() or f"ADB exited with status {result.returncode}.")
        return result.stdout.strip()

    def sample(script):
        return [tuple(map(int, line.split())) for line in adb(
            "shell", "sh", "-s", script=SNAPSHOT + script
        ).splitlines()]

    def stats(values):
        ordered = sorted(values)
        return {
            "p50": statistics.median(ordered),
            "p95": ordered[math.ceil(0.95 * len(ordered)) - 1],
            "max": ordered[-1],
        }

    android = adb("shell", "getprop", "ro.build.version.release")
    _, awake, locked, expected, _ = sample("\nsnapshot\n")[0]
    if not awake or locked or not expected:
        parser.error("Start with the device awake and unlocked, with gesture handles showing.")

    results = []
    locked_ready_trials = 0
    locked_edge_ready_trials = 0
    edge_x, edge_y = args.edge_point or (-1, -1)
    for trial in range(1, args.trials + 1):
        time.sleep(0.5)  # Let the preceding unlock animation finish.
        adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
        time.sleep(args.screen_off_seconds)
        rows = sample(
            f"\nexpected={expected}\ndelay={args.wake_delay_ms / 1000}\n"
            f"verify_locked={int(args.expect_locked_handles)}\nedge_x={edge_x}\nedge_y={edge_y}\n" + TRIAL
        )
        waking = [(stamp, drawn, ready) for stamp, awake, locked, drawn, ready in rows if awake and locked]
        if not waking:
            raise SystemExit("Swipe lock was not observed. Enable a swipe lock screen and retry.")
        if not args.expect_locked_handles and any(locked and drawn for _, _, locked, drawn, _ in rows):
            raise SystemExit(f"Trial {trial}: a handle appeared while locked.")
        unlocked = [(stamp, drawn, ready) for stamp, awake, locked, drawn, ready in rows if awake and not locked]
        if not unlocked or unlocked[-1][1] != expected:
            raise SystemExit(f"Trial {trial}: failed to unlock and draw all {expected} handles.")
        start = unlocked[0][0]
        first = next(stamp for stamp, drawn, _ in unlocked if drawn)
        all_drawn = next(stamp for stamp, drawn, _ in unlocked if drawn == expected)
        result = {
            "first_handle_ms": first - start,
            "all_handles_ms": all_drawn - start,
            "sample_interval_ms": max(b[0] - a[0] for a, b in zip(rows, rows[1:])),
        }
        if args.expect_locked_handles:
            ready = next(stamp for stamp, awake, _, drawn, _ in rows if awake and drawn == expected)
            if any(stamp == ready for stamp, _, _ in waking):
                locked_ready_trials += 1
            if any(drawn != expected for stamp, _, _, drawn, _ in rows if stamp >= ready):
                raise SystemExit(f"Trial {trial}: handles disappeared during unlock.")
            result["wake_to_all_handles_ms"] = ready - waking[0][0]
        if args.edge_point:
            edge_ready = next((stamp for stamp, drawn, ready in unlocked if drawn == expected and ready), None)
            if edge_ready is None:
                raise SystemExit(f"Trial {trial}: the edge point was never ready after unlock.")
            if any(not ready for stamp, _, ready in unlocked if stamp > edge_ready):
                raise SystemExit(f"Trial {trial}: the edge point lost readiness after unlock.")
            locked_edge_ready_trials += int(any(drawn == expected and ready for _, drawn, ready in waking))
            result["unlock_to_edge_ready_ms"] = edge_ready - start
        results.append(result)

    summary = {
        "serial": args.serial,
        "android": android,
        "handle_count": expected,
        "screen_off_seconds": args.screen_off_seconds,
        "wake_delay_ms": args.wake_delay_ms,
        **{key: stats([trial[key] for trial in results]) for key in results[0]},
        "samples": results,
    }
    if args.expect_locked_handles:
        summary["locked_ready_trials"] = locked_ready_trials
    if args.edge_point:
        summary["edge_point"] = args.edge_point
        summary["locked_edge_ready_trials"] = locked_edge_ready_trials
    print(json.dumps(summary, indent=2))
    if args.expect_locked_handles and locked_ready_trials != args.trials:
        raise SystemExit(f"Handles were ready before unlock in {locked_ready_trials}/{args.trials} trials.")
    if args.max_p95_ms is not None and summary["all_handles_ms"]["p95"] > args.max_p95_ms:
        raise SystemExit(f"All-handle p95 exceeded {args.max_p95_ms} ms.")
    if args.max_edge_p95_ms is not None and summary["unlock_to_edge_ready_ms"]["p95"] > args.max_edge_p95_ms:
        raise SystemExit(f"Edge readiness p95 exceeded {args.max_edge_p95_ms} ms.")


if __name__ == "__main__":
    main()
