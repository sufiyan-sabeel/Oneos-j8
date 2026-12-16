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

    private static Gate hostSdk(DeviceFacts f) {
        boolean ok = isSupported(f.sdk);
        return new Gate("host_sdk", "Host Android SDK",
                "host ro.build.version.sdk must equal the guest image SDK (36 or 37)",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                String.valueOf(f.sdk),
                ok ? "host SDK matches an upstream image family"
                        : "upstream stages only SDK 36/37 images; host is " + f.sdk);
    }

    private static Gate appMinSdk(DeviceFacts f) {
        boolean ok = f.sdk >= APP_MIN_SDK;
        return new Gate("app_minsdk", "OneOS app install floor",
                "minSdk 31 (Android 12)",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                String.valueOf(f.sdk),
                ok ? "the OneOS APK would install" : "minSdk 31 > host API " + f.sdk + ": the APK cannot install");
    }

    private static Gate hostBits(DeviceFacts f) {
        boolean ok = f.abilist64 != null && f.abilist64.contains("arm64");
        return new Gate("host_bits", "Host userspace bitness",
                "64-bit userspace with /system/lib64; OneOS never starts a 32-bit guest zygote",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                ok ? "64-bit" : "32-bit",
                ok ? "64-bit userspace" : "32-bit userspace: no arm64 guest can run here");
    }

    private static Gate systemLib64(DeviceFacts f) {
        return new Gate("system_lib64", "Host /system/lib64 present",
                "guest_prepare.sh binds host lib64 libraries into the guest",
                f.systemLib64 ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                f.systemLib64 ? "present" : "absent",
                f.systemLib64 ? "/system/lib64 present"
                        : "no /system/lib64: the guest staging cannot bind host libraries");
    }

    private static Gate appProcess64(DeviceFacts f) {
        return new Gate("app_process64", "Host app_process64 present",
                "zygote_exec execs app_process64",
                f.appProcess64 ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                f.appProcess64 ? "present" : "absent",
                f.appProcess64 ? "app_process64 present" : "zygote_exec has nothing to exec");
    }

    private static Gate guestArm64(DeviceFacts f) {
        boolean ok = f.abilist64 != null && f.abilist64.contains("arm64");
        return new Gate("guest_arm64", "Guest image ABI",
                "guest must carry arm64-v8a",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                ok ? f.abilist64 : "(empty)",
                ok ? "host reports arm64-v8a" : "host has no arm64 ABI, and no arm64 guest can run on a 32-bit userspace");
    }

    private static Gate guestImage(DeviceFacts f) {
        return new Gate("guest_image", "Guest image available for this SDK",
                "a staged ext4 image family exists for the host SDK",
                Gate.Verdict.BLOCK,
                "0",
                "no guest image family exists for API " + f.sdk + " (no image is staged by this app)");
    }

    private static Gate installdAbi(DeviceFacts f) {
        boolean ok = isSupported(f.sdk);
        return new Gate("installd_abi", "installd ABI",
                "host IInstalld table must be derivable and match the patcher's ALLOWED set (built for 36/37)",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                String.valueOf(f.sdk),
                ok ? "table derivable for this SDK" : "API " + f.sdk + " IInstalld differs; no ALLOWED set exists");
    }

    private static Gate freeData(DeviceFacts f) {
        if (f.dataFreeBytes <= 0) {
            return new Gate("free_data", "Free space on /data",
                    ">= 11811160064 bytes (11 GiB)", Gate.Verdict.UNKNOWN, "not readable",
                    "StatFs did not answer; check by hand");
        }
        boolean ok = f.dataFreeBytes >= MIN_FREE_DATA_BYTES;
        return new Gate("free_data", "Free space on /data",
                ">= 11811160064 bytes (11 GiB)",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                f.dataFreeBytes + " bytes",
                ok ? "enough room for the image and its data" : f.dataFreeBytes + " < " + MIN_FREE_DATA_BYTES);
    }

    private static Gate ram(DeviceFacts f) {
        if (f.totalMemBytes <= 0) {
            return new Gate("ram", "Memory", "guest system_server + zygote + apps; upstream strips preload below 8 GB",
                    Gate.Verdict.UNKNOWN, "not readable", "total RAM not readable");
        }
        long gb = f.totalMemBytes / (1024L * 1024L * 1024L);
        boolean ok = f.totalMemBytes >= EIGHT_GB;
        return new Gate("ram", "Memory", "guest system_server + zygote + apps; upstream strips preload below 8 GB",
                ok ? Gate.Verdict.PASS : Gate.Verdict.WARN,
                gb + " GB",
                ok ? "at or above the size upstream tunes for"
                        : gb + " GB is below the 8 GB the upstream preload tuning assumes");
    }

    private static Gate root(DeviceFacts f) {
        boolean ok = f.rootManager != null;
        return new Gate("root", "Root manager",
                "KernelSU/Magisk/APatch with busybox and resetprop",
                ok ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                ok ? f.rootManager : "none",
                ok ? "root manager directory found (not proof that su works)"
                        : "no root manager found: every switching path refuses");
    }

    private static Gate cpuFeatures(DeviceFacts f) {
        boolean ok = f.cpuFeatures.contains("sve2") && f.cpuFeatures.contains("sme");
        String seen = f.cpuFeatures.isEmpty() ? "none" : join(f.cpuFeatures);
        return new Gate("cpu_features", "CPU features", "ColorOS images need SVE2 and SME",
                ok ? Gate.Verdict.PASS : Gate.Verdict.WARN,
                seen,
                ok ? "SVE2 and SME present" : "ColorOS images need SVE2+SME; other image families do not");
    }

    private static Gate kernelFeatures(DeviceFacts f) {
        return new Gate("kernel_features", "Kernel features",
                "pivot_root, mount namespaces, loop ext4, permissive SELinux (binderfs optional)",
                f.mountNs ? Gate.Verdict.PASS : Gate.Verdict.BLOCK,
                f.mountNs ? "ok" : "mount namespace not visible",
                f.mountNs ? "mount namespaces are present" : "mount namespace support not visible");
    }

    /**
     * Not an upstream OneOS gate: a finding from the independent-runtime
     * research (docs/J8_RUNTIME_ARCHITECTURE.md section 1). A guest Android
     * framework needs its own binder context, and binderfs is Linux 5.0+.
     */
    private static Gate binderContext(DeviceFacts f) {
        if (f.binderControl) {
            return new Gate("binder_context", "Binder context (independent runtime)",
                    "a guest framework needs a private binder context (binderfs, Linux 5.0+)",
                    Gate.Verdict.PASS, "binderfs present",
                    "binder-control exists: a private binder context is possible");
        }
        boolean spare = f.binderNodeCount > 3;
        return new Gate("binder_context", "Binder context (independent runtime)",
                "a guest framework needs a private binder context (binderfs, Linux 5.0+)",
                spare ? Gate.Verdict.WARN : Gate.Verdict.BLOCK,
                f.binderNodeCount < 0 ? "not visible" : f.binderNodeCount + " binder node(s)",
                spare ? "more than the three default nodes: a spare context may exist"
                        : "one binder context only: a second servicemanager cannot register");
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

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    public static int count(List<Gate> gates, Gate.Verdict v) {
        int n = 0;
        for (Gate g : gates) {
            if (g.verdict == v) {
                n++;
            }
        }
        return n;
    }

    /**
     * The verdict string is the same vocabulary the Python evaluator uses, so a
     * report from the app and a run of tools/j8_gates.py can be compared
     * directly.
     */
    public static String verdict(List<Gate> gates) {
        int block = count(gates, Gate.Verdict.BLOCK);
        int warn = count(gates, Gate.Verdict.WARN);
        int unknown = count(gates, Gate.Verdict.UNKNOWN);
        if (block > 0) {
            return "NOT PORTABLE";
        }
        if (warn > 0 || unknown > 0) {
            return "CONDITIONAL";
        }
        return "PORTABLE";
    }
}
