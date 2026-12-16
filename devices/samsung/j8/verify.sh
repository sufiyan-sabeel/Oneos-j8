#!/bin/sh
# Host-side verification for the J8 device profile.
# Runs with no phone, no Android SDK and no third-party packages.
#
#   sh devices/samsung/j8/verify.sh
#
# Exit 0 = every host-side check passed. That does NOT mean OneOS runs on the
# J8; see docs/TEST_REPORT.md for what these checks do and do not prove.
set -u

DIR=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$DIR/../../.." && pwd)
fail=0

step() { printf '\n== %s\n' "$*"; }
ok()   { printf '   ok    %s\n' "$*"; }
bad()  { printf '   FAIL  %s\n' "$*"; fail=$((fail + 1)); }

step "python syntax"
for f in "$ROOT/tools/j8_gates.py" "$DIR/tests/test_profile.py"; do
    if python3 -m py_compile "$f" 2>/dev/null; then ok "$f"; else bad "$f"; fi
done

step "shell syntax"
for f in "$DIR/probes/j8_probe.sh" "$DIR/native/build.sh" "$DIR/verify.sh"; do
    if sh -n "$f" 2>/dev/null; then ok "$f"; else bad "$f"; fi
done

step "gate evaluation"
if python3 "$ROOT/tools/j8_gates.py" > "$DIR/.gates.out" 2>&1; then
    ok "gates ran"
else
    # exit 2 is the expected answer for this device (there are blockers)
    if [ $? -eq 2 ]; then ok "gates ran and reported blockers (expected)"; else bad "gate evaluation crashed"; fi
fi
grep -q "verdict: NOT PORTABLE" "$DIR/.gates.out" && ok "verdict is NOT PORTABLE" || bad "unexpected verdict"
grep -q "needs a redesign" "$DIR/.gates.out" && ok "structural blockers listed" || bad "no structural blockers listed"

step "memory budget model"
if python3 "$ROOT/tools/mem_budget.py" > "$DIR/.mem.out" 2>&1; then
    ok "$(grep -c '^' "$DIR/.mem.out") lines of budget output"
else
    bad "mem_budget.py failed"
fi
grep -q "CONCLUSION: memory is a SECONDARY" "$DIR/.mem.out" && ok "budget states memory is secondary" || bad "budget conclusion missing"

step "unit tests"
if python3 "$DIR/tests/test_profile.py" > "$DIR/.tests.out" 2>&1; then
    ok "$(grep -Eo 'Ran [0-9]+ tests' "$DIR/.tests.out")"
else
    bad "unit tests failed (see $DIR/.tests.out)"
fi

step "probe is read-only"
if grep -nE '(^|[;&|] *)(rm|mv|mount|setprop|mkdir|reboot|dd) ' "$DIR/probes/j8_probe.sh" >/dev/null 2>&1; then
    bad "probe contains a write command"
else
    ok "no write commands in the probe"
fi

step "C source sanity (cannot be compiled here without an NDK)"
if awk 'BEGIN{d=0} {n=gsub(/{/,"{"); m=gsub(/}/,"}"); d+=n-m} END{exit (d==0)?0:1}' "$DIR/native/j8_hostcheck.c"; then
    ok "braces balance"
else
    bad "unbalanced braces in j8_hostcheck.c"
fi

rm -f "$DIR/.gates.out" "$DIR/.tests.out" "$DIR/.mem.out" 2>/dev/null

printf '\n'
if [ "$fail" -eq 0 ]; then
    printf 'verify: all host-side checks passed\n'
    exit 0
fi
printf 'verify: %s check(s) failed\n' "$fail"
exit 1
