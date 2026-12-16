package com.oneos.j8.diagnostic;

/**
 * JNI wrapper around {@code libj8probe.so}.
 *
 * <p>The Java side of this app reads properties and files: what the device says
 * about itself. This library attempts the operations a guest runtime would need
 * and returns the real result, including the errno when one is refused. Every
 * method returns a {@code "CODE|detail"} string, where CODE is {@code OK},
 * {@code E<num>} or {@code NA}.
 *
 * <p>Nothing here is destructive. {@code unshare} runs in a forked child that
 * exits immediately; device nodes are opened read-only and no ioctl is issued
 * that changes state; nothing is mounted, written or deleted.
 *
 * <p>If the library cannot load — wrong ABI, stripped image, missing dependency
 * — every wrapper returns {@code NA} with the reason. It never throws and never
 * pretends a check passed.
 */
public final class NativeProbe {

    private static final boolean LOADED;
    private static final String LOAD_ERROR;

    static {
        boolean ok;
        String err = null;
        try {
            System.loadLibrary("j8probe");
            ok = true;
        } catch (Throwable t) {
            ok = false;
            err = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        LOADED = ok;
        LOAD_ERROR = err;
    }

    private NativeProbe() {
    }

    public static boolean available() {
        return LOADED;
    }

    public static String loadError() {
        return LOAD_ERROR == null ? "" : LOAD_ERROR;
    }

    // ------------------------------------------------------------ native

    private static native String probeBinder(String path);

    private static native String probeMountNamespace();

    private static native String probeUserNamespace();

    private static native String probePivotRoot();

    private static native String probeLoopControl();

    private static native String probeKvm();

    private static native String probeExec();

    private static native String probeDataFree(String path);

    private static native String probeBuild();

    // ----------------------------------------------------------- wrappers

    /** Every wrapper funnels through here so a JNI fault cannot crash the app. */
    private static String safe(String what, Call call) {
        if (!LOADED) {
            return "NA|native library not loaded: " + (LOAD_ERROR == null ? "unknown" : LOAD_ERROR);
        }
        try {
            String r = call.run();
            return r == null ? "NA|" + what + " returned nothing" : r;
        } catch (Throwable t) {
            return "NA|" + what + " failed: " + t.getClass().getSimpleName();
        }
    }

    private interface Call {
        String run();
    }

    public static String binder(String path) {
        return safe("probeBinder", () -> probeBinder(path));
    }

    public static String mountNamespace() {
        return safe("probeMountNamespace", NativeProbe::probeMountNamespace);
    }

    public static String userNamespace() {
        return safe("probeUserNamespace", NativeProbe::probeUserNamespace);
    }

    public static String pivotRoot() {
        return safe("probePivotRoot", NativeProbe::probePivotRoot);
    }

    public static String loopControl() {
        return safe("probeLoopControl", NativeProbe::probeLoopControl);
    }

    public static String kvm() {
        return safe("probeKvm", NativeProbe::probeKvm);
    }

    public static String exec() {
        return safe("probeExec", NativeProbe::probeExec);
    }

    public static String dataFree(String path) {
        return safe("probeDataFree", () -> probeDataFree(path));
    }

    public static String build() {
        return safe("probeBuild", NativeProbe::probeBuild);
    }

    /** True when a result string means the operation succeeded. */
    public static boolean ok(String result) {
        return result != null && result.startsWith("OK|");
    }

    /** The detail half of a result, for display. */
    public static String detail(String result) {
        if (result == null) {
            return "";
        }
        int i = result.indexOf('|');
        return i < 0 ? result : result.substring(i + 1);
    }

    /** The code half of a result: OK, E, or NA. */
    public static String code(String result) {
        if (result == null) {
            return "NA";
        }
        int i = result.indexOf('|');
        return i < 0 ? result : result.substring(0, i);
    }
}
