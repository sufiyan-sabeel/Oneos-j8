package com.oneos.j8.diagnostic;

/**
 * One compatibility gate.
 *
 * <p>The gate ids match {@code devices/samsung/j8/config/gates.json} exactly;
 * {@code scripts/check_gate_parity.py} fails the build if they drift.
 *
 * <p>Each gate carries a plain-English {@link #explanation}: what the
 * requirement is, why OneOS needs it, and what would have to change for this
 * device to satisfy it. A verdict without that is a number nobody can act on.
 *
 * <p>{@link State} is a set of static instances rather than an enum: build-tools
 * 34's d8 fails with an internal error on an enum when several classes are
 * compiled together.
 */
public final class Gate {

    /**
     * What a result means, in the terms the UI and the reports use.
     *
     * <ul>
     *   <li>{@link #VERIFIED} — measured on this device, and it passes.</li>
     *   <li>{@link #CAUTION} — measured, and it is a risk rather than a stop.</li>
     *   <li>{@link #BLOCKED} — measured, and OneOS cannot proceed past it.</li>
     *   <li>{@link #UNKNOWN} — could not be measured from an unprivileged app,
     *       so nothing is claimed either way.</li>
     * </ul>
     */
    public static final class State {
        public static final State VERIFIED = new State("VERIFIED", 0);
        public static final State CAUTION = new State("CAUTION", 1);
        public static final State BLOCKED = new State("BLOCKED", 2);
        public static final State UNKNOWN = new State("UNKNOWN", 3);

        public final String label;
        public final int rank;

        private State(String label, int rank) {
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
    public final State state;
    public final String value;
    public final String detail;
    public final String explanation;

    public Gate(String id, String area, String requirement, State state,
                String value, String detail, String explanation) {
        this.id = id;
        this.area = area;
        this.requirement = requirement;
        this.state = state;
        this.value = value;
        this.detail = detail;
        this.explanation = explanation;
    }

    public boolean isBlocking() {
        return state == State.BLOCKED;
    }
}
