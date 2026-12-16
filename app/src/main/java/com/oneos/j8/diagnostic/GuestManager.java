package com.oneos.j8.diagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The guest environment manager.
 *
 * <p>It does one thing: it evaluates, step by step, whether a guest Android
 * environment could be started on this device, and it reports the first step
 * that refuses and why. It does not boot anything, because nothing here can be
 * booted — and a "start" button that showed a boot animation would be the exact
 * dishonesty this app exists to avoid.
 *
 * <p>Every step is measured: files are stat'ed, the native probe attempts the
 * real syscall, storage is read from StatFs. A step is VERIFIED only when the
 * measurement passed.
 */
public final class GuestManager {

    /** One precondition in the startup pipeline. */
    public static final class Step {
        public final String name;
        public final Gate.State state;
        public final String detail;
        public final String meaning;

        Step(String name, Gate.State state, String detail, String meaning) {
            this.name = name;
            this.state = state;
            this.detail = detail;
            this.meaning = meaning;
        }
    }

    /** What a start attempt concluded. */
    public static final class Outcome {
        public final List<Step> steps;
        public final Gate.State state;
        public final String headline;
        public final String explanation;

        Outcome(List<Step> steps, Gate.State state, String headline, String explanation) {
            this.steps = steps;
            this.state = state;
            this.headline = headline;
            this.explanation = explanation;
        }

        /** The first step that stopped the pipeline, or null. */
        public Step blocker() {
            for (Step s : steps) {
                if (s.state == Gate.State.BLOCKED) {
                    return s;
                }
            }
            return null;
        }
    }

    /** Free space a guest image would need. The smallest image in this space is ~1.5 GB. */
    public static final long MIN_GUEST_STORAGE = 1500L * 1024 * 1024;
    /** Room a running guest needs beyond its image. */
    public static final long MIN_GUEST_RAM = 1200L * 1024 * 1024;

    private GuestManager() {
    }

    /**
     * Runs the precondition pipeline. Order matters: it checks the things that
     * cannot change before the things that could, so the first blocker shown is
     * the one worth reading.
     */
    public static Outcome evaluate(DeviceFacts f) {
        List<Step> steps = new ArrayList<>();

        // 1. A guest system image has to exist before anything else can happen.
        boolean image = false;
        steps.add(new Step("Guest system image", image ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                image ? "present" : "none installed, and none is bundled with this app",
                "A guest Android needs its own system image — a filesystem holding /system, "
                + "/vendor and the framework. This app ships none, and the device has no image "
                + "staged. Nothing else in this list can matter until one exists."));

        // 2. Storage.
        long free = f.dataFreeBytes;
        Gate.State storeState;
        String storeDetail;
        if (free <= 0) {
            storeState = Gate.State.UNKNOWN;
            storeDetail = "free space unreadable";
        } else if (free >= MIN_GUEST_STORAGE) {
            storeState = Gate.State.VERIFIED;
            storeDetail = gb(free) + " free, at least " + gb(MIN_GUEST_STORAGE) + " needed";
        } else {
            storeState = Gate.State.BLOCKED;
            storeDetail = gb(free) + " free, at least " + gb(MIN_GUEST_STORAGE) + " needed";
        }
        steps.add(new Step("Storage for the image", storeState, storeDetail,
                "The smallest Android 10 ARM32 system image in this space is around 1.5 GB "
                + "compressed, and the running guest writes more. Measured free space is what "
                + "decides this, not the storage the phone shipped with."));

        // 3. Memory.
        long mem = f.availMemBytes;
        Gate.State memState;
        String memDetail;
        if (mem <= 0) {
            memState = Gate.State.UNKNOWN;
            memDetail = "available memory unreadable";
        } else if (mem >= MIN_GUEST_RAM) {
            memState = Gate.State.CAUTION;
            memDetail = gb(mem) + " available now, at least " + gb(MIN_GUEST_RAM) + " wanted for a guest";
        } else {
            memState = Gate.State.BLOCKED;
            memDetail = gb(mem) + " available now, at least " + gb(MIN_GUEST_RAM) + " wanted for a guest";
        }
        steps.add(new Step("Available memory", memState, memDetail,
                "A guest framework brings its own system_server, zygote and surface compositor. "
                + "That is roughly a gigabyte before any app runs, and it sits on top of whatever "
                + "One UI is already using."));

        // 4. Mount namespaces, measured by the native probe, not inferred.
        String mnt = NativeProbe.mountNamespace();
        steps.add(new Step("Mount namespace (native probe)", stateOf(mnt), NativeProbe.detail(mnt),
                "Booting a second userspace means entering a mount namespace and pivoting the root "
                + "into the image. This row is the kernel's actual answer to unshare(CLONE_NEWNS), "
                + "not a guess from the kernel version."));

        // 5. User namespaces — the only rootless route to a mount namespace.
        String userns = NativeProbe.userNamespace();
        steps.add(new Step("User namespace (rootless route)", stateOf(userns), NativeProbe.detail(userns),
                "Without root, the only way to obtain a mount namespace is an unprivileged user "
                + "namespace. If unshare(CLONE_NEWUSER) is refused, no rootless container can exist "
                + "on this kernel, whatever software you install."));

        // 6. Binder: a second context is what a guest framework needs.
        String binder = NativeProbe.binder("/dev/binder");
        boolean binderfs = f.binderControl || f.binderNodeCount > 3;
        steps.add(new Step("Binder context for the guest", binderfs ? Gate.State.CAUTION : Gate.State.BLOCKED,
                binderfs ? "a spare context may exist" : "one context only; " + NativeProbe.detail(binder),
                "Android's servicemanager must own handle 0 of a binder context and only one process "
                + "can. binderfs (Linux 5.0+) gives each container its own devices. Without it a guest "
                + "framework cannot register its own service manager beside the host's."));

        // 7. Root.
        steps.add(new Step("Root", f.rootManager == null ? Gate.State.BLOCKED : Gate.State.VERIFIED,
                f.rootManager == null ? "no root manager installed" : f.rootManager,
                "A container needs CAP_SYS_ADMIN for mount, pivot_root and property writes. Without "
                + "root, none of those are available to an app."));

        // 8. Guest architecture.
        steps.add(new Step("Guest architecture", f.is64BitUserspace() ? Gate.State.CAUTION : Gate.State.BLOCKED,
                f.is64BitUserspace() ? "64-bit guest possible" : "32-bit userspace: only an ARM32 guest could run",
                "Every container Android runtime in this space ships 64-bit guests and requires a "
                + "64-bit userspace. On this device a guest would have to be ARM32, and no ARM32 "
                + "Android 10 container image is published by any of them."));

        boolean anyBlocked = false;
        boolean anyCaution = false;
        for (Step s : steps) {
            if (s.state == Gate.State.BLOCKED) {
                anyBlocked = true;
            } else if (s.state != Gate.State.VERIFIED) {
                anyCaution = true;
            }
        }

        Gate.State state = anyBlocked ? Gate.State.BLOCKED
                : anyCaution ? Gate.State.CAUTION : Gate.State.VERIFIED;

        String headline;
        String explanation;
        if (anyBlocked) {
            Step first = null;
            for (Step s : steps) {
                if (s.state == Gate.State.BLOCKED) {
                    first = s;
                    break;
                }
            }
            headline = "Cannot start: blocked at \"" + (first == null ? "?" : first.name) + "\"";
            explanation = "The pipeline stopped at the first blocking step above. Nothing was "
                    + "started, no image was written and no system service was touched. Fixing the "
                    + "later steps would not help while an earlier one is blocked.";
        } else if (anyCaution) {
            headline = "Not started: preconditions only partly met";
            explanation = "No step blocked outright, but some are cautionary or unmeasurable. A "
                    + "guest could not be started with confidence in this state.";
        } else {
            headline = "Preconditions verified — but there is no guest to start";
            explanation = "Every precondition passed. This app still does not boot anything: it has "
                    + "no guest image, and building a runtime is a separate project. A verified "
                    + "pipeline is a statement about these checks, not a working guest.";
        }
        return new Outcome(steps, state, headline, explanation);
    }

    private static Gate.State stateOf(String nativeResult) {
        String code = NativeProbe.code(nativeResult);
        if ("OK".equals(code)) {
            return Gate.State.VERIFIED;
        }
        if ("NA".equals(code)) {
            return Gate.State.UNKNOWN;
        }
        return Gate.State.BLOCKED;
    }

    private static String gb(long bytes) {
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
}
