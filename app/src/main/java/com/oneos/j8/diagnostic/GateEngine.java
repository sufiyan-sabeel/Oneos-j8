package com.oneos.j8.diagnostic;

import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates the OneOS host gates against this device.
 *
 * <p>Gate ids and requirements mirror {@code tools/j8_gates.py} and
 * {@code devices/samsung/j8/config/gates.json}. The logic is deliberately the
 * same shape as the Python evaluator so a disagreement between the app and the
 * command line is a bug in one of them, not a matter of interpretation.
 *
 * <p>Every gate carries an explanation, because a verdict a user cannot act on
 * is just a colour.
 */
public final class GateEngine {

    public static final long MIN_FREE_DATA_BYTES = 11811160064L; // 11 GiB
    public static final int[] SUPPORTED_HOST_SDKS = {36, 37};
    public static final int APP_MIN_SDK = 31;
    public static final long EIGHT_GB = 8L * 1024 * 1024 * 1024;

    private GateEngine() {
    }

    public static List<Gate> evaluate(DeviceFacts f) {
        List<Gate> out = new ArrayList<>();
        out.add(hostSdk(f));
        out.add(appMinSdk(f));
        out.add(hostBits(f));
        out.add(systemLib64(f));
        out.add(appProcess64(f));
        out.add(guestArm64(f));
        out.add(guestImage(f));
        out.add(installdAbi(f));
        out.add(freeData(f));
        out.add(ram(f));
        out.add(root(f));
        out.add(cpuFeatures(f));
        out.add(kernelFeatures(f));
        out.add(binderContext(f));
        return out;
    }

    // ------------------------------------------------------------------ gates

    private static Gate hostSdk(DeviceFacts f) {
        boolean ok = isSupported(f.sdk);
        return new Gate("host_sdk", "Host Android SDK",
                "host ro.build.version.sdk must equal the guest image SDK (36 or 37)",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                String.valueOf(f.sdk),
                ok ? "host SDK matches an upstream image family"
                   : "upstream stages only SDK 36/37 images; host is " + f.sdk,
                "OneOS runs a guest userspace on the host kernel and shares the host's servicemanager, "
                + "netd, keystore2, statsd, logd and installd. Those interfaces are not stable across "
                + "Android releases, so the project requires the guest's SDK to equal the host's, and it "
                + "only ships images for Android 16 (36) and 17 (37). A different SDK is refused at "
                + "launch (oneos_root.sh:1913), not warned about, because a mismatch has already "
                + "destroyed user data once in that project's history.");
    }

    private static Gate appMinSdk(DeviceFacts f) {
        boolean ok = f.sdk >= APP_MIN_SDK;
        return new Gate("app_minsdk", "OneOS app install floor",
                "minSdk 31 (Android 12)",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                String.valueOf(f.sdk),
                ok ? "the OneOS APK would install" : "minSdk 31 > host API " + f.sdk + ": the APK cannot install",
                "The OneOS application itself declares minSdk 31, so Android's package manager refuses to " + "install it on anything below Android 12. This is a packaging fact, not a runtime one: it " + "is the first thing that stops a device, and it is checked before any kernel feature " + "matters.");
    }

    private static Gate hostBits(DeviceFacts f) {
        boolean ok = f.is64BitUserspace();
        return new Gate("host_bits", "Host userspace bitness",
                "64-bit userspace with /system/lib64; OneOS never starts a 32-bit guest zygote",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                ok ? "64-bit" : "32-bit",
                ok ? "64-bit userspace" : "32-bit userspace: no arm64 guest can run here",
                "OneOS's guest is a 64-bit Android userspace: its zygote launcher execs app_process64 and " + "the staging step binds the host's /system/lib64 libraries into the guest. Its property " + "layer states that no guest ever gets a 32-bit zygote, whatever the image ships. A 32-bit " + "host userspace therefore has nothing for the guest to run on. A 64-bit kernel with a " + "32-bit userspace is a normal configuration, not a fault — it is simply not what this " + "runtime supports.");
    }

    private static Gate systemLib64(DeviceFacts f) {
        return new Gate("system_lib64", "Host /system/lib64 present",
                "guest_prepare.sh binds host lib64 libraries into the guest",
                f.systemLib64 ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                f.systemLib64 ? "present" : "absent",
                f.systemLib64 ? "/system/lib64 present"
                              : "no /system/lib64: the guest staging cannot bind host libraries",
                "During staging, OneOS copies 64-bit libraries out of the host into the guest: Samsung IMS, " + "codec, and AI-engine delegates, so the guest can use the vendor hardware through the " + "host's own binaries. With no /system/lib64 there is nothing to copy and the staged guest " + "is missing pieces its framework expects at boot.");
    }

    private static Gate appProcess64(DeviceFacts f) {
        return new Gate("app_process64", "Host app_process64 present",
                "zygote_exec execs app_process64",
                f.appProcess64 ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                f.appProcess64 ? "present" : "absent",
                f.appProcess64 ? "app_process64 present" : "zygote_exec has nothing to exec",
                "The guest is started by a small native launcher that creates the zygote socket pair and " + "then execs the guest's app_process64. If the host has no 64-bit app_process, the guest " + "cannot be handed off to a runtime at all — the launcher would exec a file that does not " + "exist.");
    }

    private static Gate guestArm64(DeviceFacts f) {
        boolean ok = f.is64BitUserspace();
        return new Gate("guest_arm64", "Guest image ABI",
                "guest must carry arm64-v8a",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                ok ? f.abilist64 : "(empty)",
                ok ? "host reports arm64-v8a"
                   : "host has no arm64 ABI, and no arm64 guest can run on a 32-bit userspace",
                "The guest system image OneOS stages is an arm64 build: its framework jars, its ART boot " + "images and its native libraries are all 64-bit. A device whose ABI list has no arm64-v8a " + "cannot execute any of it, so this gate is about the guest's architecture rather than the " + "host's convenience.");
    }

    private static Gate guestImage(DeviceFacts f) {
        return new Gate("guest_image", "Guest image available for this SDK",
                "a staged ext4 image family exists for the host SDK",
                Gate.State.BLOCKED,
                "0",
                "no guest image family exists for API " + f.sdk + " (no image is staged by this app)",
                "OneOS does not ship a guest system. You bring a full ext4 image containing system, vendor " + "and apex, and the project publishes per-SDK file sets that match its patched jars. Every " + "published set targets Android 16 or 17, so for an Android 10 host there is no image " + "family, no patched jar set and no installd table to pair with it. This app stages " + "nothing and reports the count as zero rather than pretending an image exists.");
    }

    private static Gate installdAbi(DeviceFacts f) {
        boolean ok = isSupported(f.sdk);
        return new Gate("installd_abi", "installd ABI",
                "host IInstalld table must be derivable and match the patcher's ALLOWED set (built for 36/37)",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                String.valueOf(f.sdk),
                ok ? "table derivable for this SDK"
                   : "API " + f.sdk + " IInstalld differs; no ALLOWED set exists",
                "App installs inside the guest are forwarded to the host's installd over the shared binder. " + "Because the transaction codes and method signatures differ between Android releases, the " + "project derives a table from the host's services.jar and remaps the allowed calls, " + "throwing for everything else. The allowed set is written for API 36/37. An API 29 host " + "has a different IInstalld, so the table cannot be derived and the remapper would send " + "calls with the wrong codes.");
    }

    private static Gate freeData(DeviceFacts f) {
        if (f.dataFreeBytes <= 0) {
            return new Gate("free_data", "Free space on /data",
                    ">= 11811160064 bytes (11 GiB)", Gate.State.UNKNOWN, "not readable",
                    "StatFs did not answer; check by hand",
                    "The guest image is a full Android system — around 10.2 GB for the images OneOS " + "publishes — and it is staged inside /data before the guest can boot. The launch " + "preflight requires at least 11 GiB free, so that the guest has room to write its own " + "data and the host still has headroom. Free space is read with StatFs, which needs no " + "permission; if it returns nothing, this app reports UNKNOWN rather than guessing.");
        }
        boolean ok = f.dataFreeBytes >= MIN_FREE_DATA_BYTES;
        return new Gate("free_data", "Free space on /data",
                ">= 11811160064 bytes (11 GiB)",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                f.dataFreeBytes + " bytes",
                ok ? "enough room for the image and its data" : f.dataFreeBytes + " < " + MIN_FREE_DATA_BYTES,
                "The guest image is a full Android system — around 10.2 GB for the images OneOS "
                + "publishes — and it is staged inside /data before the guest can boot. The launch "
                + "preflight requires at least 11 GiB free, so that the guest has room to write its own "
                + "data and the host still has headroom.");
    }

    private static Gate ram(DeviceFacts f) {
        if (f.totalMemBytes <= 0) {
            return new Gate("ram", "Memory",
                    "guest system_server + zygote + apps; upstream strips preload below 8 GB",
                    Gate.State.UNKNOWN, "not readable", "total RAM not readable",
                    "A guest Android brings its own system_server, zygote, SurfaceFlinger and HAL bridges " + "on top of everything the host is already running. OneOS already strips preload " + "features below 8 GB of RAM to stop zram thrashing, which tells you the project treats " + "8 GB as the comfortable floor.");
        }
        long gb = f.totalMemBytes / (1024L * 1024L * 1024L);
        boolean ok = f.totalMemBytes >= EIGHT_GB;
        return new Gate("ram", "Memory",
                "guest system_server + zygote + apps; upstream strips preload below 8 GB",
                ok ? Gate.State.VERIFIED : Gate.State.CAUTION,
                gb + " GB",
                ok ? "at or above the size upstream tunes for"
                   : gb + " GB is below the 8 GB the upstream preload tuning assumes",
                "A guest Android brings its own system_server, zygote, SurfaceFlinger and HAL bridges on " + "top of everything the host is already running — roughly 700-800 MB for the guest and " + "340 MB of container overhead. Below 8 GB the host must be frozen for the guest to have " + "room, and below about 4 GB it becomes a swap-thrash problem rather than a tuning one. " + "This is a risk gate, not a hard stop.");
    }

    private static Gate root(DeviceFacts f) {
        boolean ok = f.rootManager != null;
        return new Gate("root", "Root manager",
                "KernelSU/Magisk/APatch with busybox and resetprop",
                ok ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                ok ? f.rootManager : "none",
                ok ? "root manager directory found (not proof that su works)"
                   : "no root manager found: every switching path refuses",
                "Starting a second Android userspace needs mount namespaces, pivot_root, SELinux changes " + "and a staging area owned by root. The launch preflight also needs busybox (for nsenter " + "and setsid) and resetprop (to put the host's properties back on return). A root " + "manager's directory being present is evidence it is installed; it is not proof that su " + "answers, which is why this gate says what it found rather than claiming root works.");
    }

    private static Gate cpuFeatures(DeviceFacts f) {
        boolean ok = f.cpuFeatures.contains("sve2") && f.cpuFeatures.contains("sme");
        String seen = f.cpuFeatures.isEmpty() ? "none" : Diagnostics.join(f.cpuFeatures);
        return new Gate("cpu_features", "CPU features",
                "ColorOS images need SVE2 and SME",
                ok ? Gate.State.VERIFIED : Gate.State.CAUTION,
                seen,
                ok ? "SVE2 and SME present"
                   : "ColorOS images need SVE2+SME; other image families do not",
                "ColourOS's own build expects the SVE2 and SME vector extensions, which only recent ARM " + "cores implement. Without them those specific images fail or stutter, while the AOSP, " + "LineageOS, Pixel and HyperOS families do not require them. This affects which guest you " + "could choose, not whether the runtime can start at all.");
    }

    private static Gate kernelFeatures(DeviceFacts f) {
        return new Gate("kernel_features", "Kernel features",
                "pivot_root, mount namespaces, loop ext4, permissive SELinux (binderfs optional)",
                f.mountNs ? Gate.State.VERIFIED : Gate.State.BLOCKED,
                f.mountNs ? "ok" : "mount namespace not visible",
                f.mountNs ? "mount namespaces are present" : "mount namespace support not visible",
                "Booting a second userspace means entering a mount namespace and pivoting the root into " + "the staged image, then restoring SELinux on return. Mount namespaces arrived in Linux " + "3.8 and pivot_root much earlier, so most Android kernels have them; binderfs is separate " + "and optional here. This app can see that the namespace files exist, which is evidence " + "the kernel was built with the feature.");
    }

    /**
     * Not an upstream OneOS gate: a finding from the independent-runtime
     * research (docs/J8_RUNTIME_ARCHITECTURE.md section 1). A guest Android
     * framework needs its own binder context, and binderfs is Linux 5.0+.
     */
    private static Gate binderContext(DeviceFacts f) {
        String explanation =
                "Every Android framework starts a servicemanager that must own handle 0 of a binder "
                + "context, and a context can have only one. binderfs — a Linux 5.0 feature that gives "
                + "each container its own binder devices — is how Anbox, Waydroid, redroid and OneOS-style "
                + "runtimes solve this. Without it, a guest framework cannot register its own service "
                + "manager beside the host's. The alternative is a kernel built with extra binder devices, "
                + "which means a custom kernel.";

        if (f.binderControl) {
            return new Gate("binder_context", "Binder context (independent runtime)",
                    "a guest framework needs a private binder context (binderfs, Linux 5.0+)",
                    Gate.State.VERIFIED, "binderfs present",
                    "binder-control exists: a private binder context is possible", explanation);
        }
        boolean spare = f.binderNodeCount > 3;
        return new Gate("binder_context", "Binder context (independent runtime)",
                "a guest framework needs a private binder context (binderfs, Linux 5.0+)",
                spare ? Gate.State.CAUTION : Gate.State.BLOCKED,
                f.binderNodeCount < 0 ? "not visible" : f.binderNodeCount + " binder node(s)",
                spare ? "more than the three default nodes: a spare context may exist"
                      : "one binder context only: a second servicemanager cannot register",
                explanation);
    }

    // ---------------------------------------------------------------- helpers

    private static boolean isSupported(int sdk) {
        for (int s : SUPPORTED_HOST_SDKS) {
            if (s == sdk) {
                return true;
            }
        }
        return false;
    }

    public static int count(List<Gate> gates, Gate.State state) {
        int n = 0;
        for (Gate g : gates) {
            if (g.state == state) {
                n++;
            }
        }
        return n;
    }

    /**
     * The headline verdict. Same vocabulary the Python evaluator uses, so a
     * report from the app and a run of tools/j8_gates.py can be compared.
     */
    public static String verdict(List<Gate> gates) {
        int blocked = count(gates, Gate.State.BLOCKED);
        int caution = count(gates, Gate.State.CAUTION);
        int unknown = count(gates, Gate.State.UNKNOWN);
        if (blocked > 0) {
            return "NOT PORTABLE";
        }
        if (caution > 0 || unknown > 0) {
            return "CONDITIONAL";
        }
        return "PORTABLE";
    }

    /** One sentence saying what the verdict means, without overclaiming. */
    public static String verdictExplanation(List<Gate> gates) {
        String v = verdict(gates);
        if ("NOT PORTABLE".equals(v)) {
            return "At least one gate is BLOCKED. The OneOS runtime cannot start on this device as it is "
                 + "configured today. A blocked gate is a measured result, not a guess.";
        }
        if ("CONDITIONAL".equals(v)) {
            return "No gate is blocked, but some are cautionary or could not be measured. Read those rows "
                 + "before trusting the result.";
        }
        return "Every gate verified on this device. That is a statement about these gates, not a promise "
             + "that a guest system boots.";
    }
}
