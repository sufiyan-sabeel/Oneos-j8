package com.oneos.j8.diagnostic;

/**
 * One compatibility gate.
 *
 * <p>The upstream gate ids match {@code devices/samsung/j8/config/gates.json}
 * exactly; {@code scripts/check_gate_parity.py} fails the build if they drift.
 * Gates with ids not in that file are declared as extras in that script and are
 * findings from the independent-runtime research, not OneOS requirements.
 */
public final class Gate {

    public enum Verdict {
        PASS("PASS"),
        WARN("WARN"),
        BLOCK("BLOCK"),
        UNKNOWN("UNKNOWN");

        public final String label;

        Verdict(String label) {
            this.label = label;
        }
    }

    public final String id;
    public final String area;
    public final String requirement;
    public final Verdict verdict;
    public final String value;
    public final String detail;

    public Gate(String id, String area, String requirement, Verdict verdict, String value, String detail) {
        this.id = id;
        this.area = area;
        this.requirement = requirement;
        this.verdict = verdict;
        this.value = value;
        this.detail = detail;
    }

    public boolean isBlocking() {
        return verdict == Verdict.BLOCK;
    }
}
