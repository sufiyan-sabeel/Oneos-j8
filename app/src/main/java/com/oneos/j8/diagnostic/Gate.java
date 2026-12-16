package com.oneos.j8.diagnostic;

/**
 * One compatibility gate.
 *
 * <p>The upstream gate ids match {@code devices/samsung/j8/config/gates.json}
 * exactly; {@code scripts/check_gate_parity.py} fails the build if they drift.
 * Gates with ids not in that file are declared as extras in that script and are
 * findings from the independent-runtime research, not OneOS requirements.
 *
 * <p>{@link Verdict} is a set of static instances rather than an enum: the enum
 * form trips an internal error in the build-tools 34 d8 when several classes are
 * compiled together, and a four-value type gains nothing from being an enum.
 */
public final class Gate {

    /** A gate result. Compare with {@code ==}; the instances are singletons. */
    public static final class Verdict {
        public static final Verdict PASS = new Verdict("PASS", 0);
        public static final Verdict WARN = new Verdict("WARN", 1);
        public static final Verdict BLOCK = new Verdict("BLOCK", 2);
        public static final Verdict UNKNOWN = new Verdict("UNKNOWN", 3);

        public final String label;
        public final int rank;

        private Verdict(String label, int rank) {
            this.label = label;
            this.rank = rank;
        }

        @Override
        public String toString() {
            return label;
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
