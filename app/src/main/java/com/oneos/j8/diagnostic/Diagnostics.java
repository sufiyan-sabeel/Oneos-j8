package com.oneos.j8.diagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The three deep diagnostics behind the dashboard: ARM architecture, binder, and
 * kernel. Each returns a {@link Section} that the UI and both report formats
 * render identically, so a screen and an exported file never disagree.
 */
public final class Diagnostics {

    private Diagnostics() {
    }

    /** A titled block of key/value rows with a one-line summary and a note. */
    public static final class Section {
        public final String title;
        public final String summary;
        public final String note;
        public final List<Row> rows = new ArrayList<>();

        Section(String title, String summary, String note) {
            this.title = title;
            this.summary = summary;
            this.note = note;
        }

        Section add(String key, String value) {
            rows.add(new Row(key, value));
            return this;
        }
    }

    public static final class Row {
        public final String key;
        public final String value;

        Row(String key, String value) {
            this.key = key;
            this.value = value;
        }
    }

    // ------------------------------------------------------------------ ARM

    /**
     * ARM architecture detection.
     *
     * <p>The distinction that matters is <em>kernel</em> bitness versus
     * <em>userspace</em> bitness. A 64-bit kernel with a 32-bit userspace is a
     * real, common configuration (Treble calls it {@code arm_binder64}) and it
     * is the reason a 64-bit guest runtime cannot run: the guest needs
     * {@code /system/lib64} and {@code app_process64}, which a 32-bit userspace
     * does not ship.
     */
    public static Section arm(DeviceFacts f) {
        boolean is64 = f.is64BitUserspace();
        String summary = is64
                ? "64-bit ARM userspace (" + trim(f.abilist64) + ")"
                : "32-bit ARM userspace"
                  + (f.abilist64.isEmpty() ? " — abilist64 is empty" : "");

        String note = is64
                ? "A 64-bit userspace is the baseline every container Android runtime expects. "
                  + "Bitness alone does not make a device compatible; it only stops being a blocker."
                : "This is a 32-bit Android userspace. The kernel may still be 64-bit — that is "
                  + "normal, and it is what Treble calls arm_binder64. What a guest runtime needs "
                  + "is 64-bit userspace libraries (/system/lib64, app_process64), and those are "
                  + "absent here. No arm64 guest can execute on this userspace.";

        Section s = new Section("ARM architecture", summary, note);
        s.add("Primary ABI", orDash(f.abi));
        s.add("ABI list", orDash(f.abilist));
        s.add("ABI list 64", f.abilist64.isEmpty() ? "(empty)" : f.abilist64);
        s.add("ABI list 32", f.abilist32.isEmpty() ? "(empty)" : f.abilist32);
        s.add("CPU cores", f.cpuCores > 0 ? String.valueOf(f.cpuCores) : "unreadable");
        s.add("CPU architecture field", orDash(f.cpuArchitecture));
        s.add("CPU part ids", f.cpuParts.isEmpty() ? "unreadable" : join(f.cpuParts));
        s.add("CPU part names", f.cpuParts.isEmpty() ? "—" : partNames(f.cpuParts));
        s.add("CPU features", f.cpuFeatures.isEmpty() ? "unreadable" : join(f.cpuFeatures));
        s.add("SIMD / crypto present", simdSummary(f.cpuFeatures));

        s.add("/system/lib (32-bit)", yesNo(f.systemLib));
        s.add("/system/lib64 (64-bit)", yesNo(f.systemLib64));
        s.add("/vendor/lib64", yesNo(f.vendorLib64));
        s.add("/system/bin/app_process32", yesNo(f.appProcess32));
        s.add("/system/bin/app_process64", yesNo(f.appProcess64));
        s.add("/system/bin/dex2oat64", yesNo(f.dex2oat64));

        String ap32 = DeviceFacts.elfClass("/system/bin/app_process32");
        String ap64 = DeviceFacts.elfClass("/system/bin/app_process64");
        s.add("app_process32 ELF", ap32 == null ? "not readable" : ap32);
        s.add("app_process64 ELF", ap64 == null ? "not readable" : ap64);
        s.add("Treble", orDash(f.props.get("ro.treble.enabled")));
        s.add("VNDK version", orDash(f.vndkVersion));
        s.add("Vendor API level", orDash(f.props.get("ro.vendor.api_level")));
        return s;
    }

    /** Decodes the common Cortex-A CPU part ids seen in /proc/cpuinfo. */
    static String partNames(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String key = p.toLowerCase(Locale.ROOT).replace("0x", "").trim();
            sb.append(partName(key)).append(" (").append(p).append(")");
        }
        return sb.toString();
    }

    private static String partName(String key) {
        switch (key) {
            case "d03":
                return "Cortex-A53";
            case "d05":
                return "Cortex-A57";
            case "d07":
                return "Cortex-A57";
            case "d08":
                return "Cortex-A72";
            case "d09":
                return "Cortex-A73";
            case "d0a":
                return "Cortex-A75";
            case "d0b":
                return "Cortex-A76";
            case "d0c":
                return "Neoverse N1";
            case "d0d":
                return "Cortex-A77";
            case "d40":
                return "Cortex-A76AE";
            case "d41":
                return "Cortex-A77";
            case "d42":
                return "Cortex-A78";
            case "d44":
                return "Cortex-X1";
            case "d46":
                return "Cortex-A510";
            case "d47":
                return "Cortex-A710";
            case "d48":
                return "Cortex-X2";
            case "d4d":
                return "Cortex-A715";
            case "d4e":
                return "Cortex-X3";
            case "d80":
                return "Cortex-A520";
            case "d81":
                return "Cortex-A720";
            case "d82":
                return "Cortex-X4";
            case "d85":
                return "Cortex-A725";
            case "d87":
                return "Cortex-X925";
            default:
                return "unknown part";
        }
    }

    private static String simdSummary(List<String> features) {
        List<String> want = new ArrayList<>();
        want.add("neon");
        want.add("asimd");
        want.add("aes");
        want.add("sha1");
        want.add("sha2");
        want.add("sve");
        want.add("sve2");
        want.add("sme");
        StringBuilder sb = new StringBuilder();
        for (String w : want) {
            if (features.contains(w)) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(w);
            }
        }
        return sb.length() == 0 ? "none of the usual flags" : sb.toString();
    }

    // --------------------------------------------------------------- binder

    /**
     * Binder diagnostics.
     *
     * <p>An Android framework needs a {@code servicemanager} that owns handle 0
     * of a binder context, and a context can have only one. binderfs, which
     * gives each container its own devices, is a Linux 5.0 feature. This section
     * reports what is visible and what that implies; it never claims to have
     * started a second context.
     */
    public static Section binder(DeviceFacts f) {
        boolean spare = f.binderControl || f.binderNodeCount > 3;
        String summary;
        String note;
        if (f.binderControl) {
            summary = "binderfs control device present — a private binder context is possible";
            note = "A binderfs mount exposes binder-control, which can allocate new binder devices. "
                    + "That is what a container runtime needs to give a guest its own service manager.";
        } else if (f.binderNodeCount < 0) {
            summary = "binder devices not visible to this app";
            note = "An unprivileged app cannot always list /dev. Re-run as root to count the nodes; "
                    + "the absence of a count is not evidence of absence.";
        } else if (spare) {
            summary = f.binderNodeCount + " binder nodes — more than the default three";
            note = "Extra binder devices were compiled into the kernel, so a spare context may exist. "
                    + "Whether a guest can use one depends on labels and on the host's service manager.";
        } else {
            summary = "one binder context (" + f.binderNodeCount + " nodes) — a second service manager cannot register";
            note = "Android's servicemanager must own handle 0 of a binder context and only one process "
                    + "can. binderfs (Linux 5.0+) exists to give each container its own devices; without "
                    + "it, a guest framework cannot start beside the host's. This is the constraint that "
                    + "blocks every container approach on a pre-5.0 kernel.";
        }

        Section s = new Section("Binder", summary, note);
        s.add("binder nodes in /dev", f.binderNodeCount < 0 ? "not listable" : String.valueOf(f.binderNodeCount));
        s.add("node names", f.binderNodes.isEmpty() ? "—" : join(f.binderNodes));
        s.add("/dev/binder", yesNo(f.binderDeviceExists));
        s.add("/dev/hwbinder", yesNo(f.hwbinderExists));
        s.add("/dev/vndbinder", yesNo(f.vndbinderExists));
        s.add("/dev/binderfs/binder-control", yesNo(f.binderControl));
        s.add("binderfs available", binderfsAvailable(f));
        s.add("spare context possible", spare ? "yes" : "no evidence of one");
        s.add("SELinux mode", orDash(f.selinuxMode));

        // Measured, not inferred: open /dev/binder and ask the driver.
        String b = NativeProbe.binder("/dev/binder");
        s.add("native open /dev/binder", NativeProbe.detail(b));
        String hw = NativeProbe.binder("/dev/hwbinder");
        s.add("native open /dev/hwbinder", NativeProbe.detail(hw));
        s.add("native probe", NativeProbe.available() ? "loaded (" + NativeProbe.detail(NativeProbe.build()) + ")"
                : "not loaded: " + NativeProbe.loadError());
        return s;
    }

    private static String binderfsAvailable(DeviceFacts f) {
        if (f.binderControl) {
            return "yes — control device present";
        }
        if (f.kernelMajor > 0) {
            if (f.kernelMajor > 5 || (f.kernelMajor == 5 && f.kernelMinor >= 0)) {
                return "kernel " + f.kernelMajor + "." + f.kernelMinor
                       + " could support it, but no binderfs mount is present";
            }
            return "no — binderfs needs Linux 5.0+, this kernel is "
                   + f.kernelMajor + "." + f.kernelMinor;
        }
        return "unknown — kernel version unreadable";
    }

    // --------------------------------------------------------------- kernel

    /**
     * Kernel compatibility diagnostics: what a container runtime would need from
     * this kernel, and what is visible from an unprivileged app.
     */
    public static Section kernel(DeviceFacts f) {
        int[] need = new int[]{5, 0};
        boolean binderfsOk = f.binderControl
                || (f.kernelMajor > need[0] || (f.kernelMajor == need[0] && f.kernelMinor >= need[1]));
        String summary = f.kernelVersion.isEmpty()
                ? "kernel version unreadable"
                : "Linux " + f.kernelVersion + (binderfsOk ? " — binderfs possible" : " — no binderfs");

        String note = binderfsOk
                ? "This kernel is new enough for binderfs. Whether it was built with CONFIG_ANDROID_BINDERFS "
                  + "is a separate question, answered by whether a binderfs mount works."
                : "Mount namespaces and pivot_root predate this kernel and are present. binderfs (Linux 5.0) "
                  + "is not, and that is the feature container Android runtimes depend on to give a guest its "
                  + "own binder context. Extra binder devices would require a custom kernel.";

        Section s = new Section("Kernel", summary, note);
        s.add("kernel release", f.kernelVersion.isEmpty() ? "unreadable" : f.kernelVersion);
        s.add("kernel major.minor", f.kernelMajor < 0 ? "unreadable"
                : f.kernelMajor + "." + f.kernelMinor);
        s.add("mount namespaces", yesNo(f.mountNs));
        s.add("pid namespaces", yesNo(f.pidNs));
        s.add("pivot_root", f.mountNs ? "expected (same namespace support)" : "not evidenced");
        s.add("loop device control", yesNo(f.loopControl));
        s.add("cgroup v2", yesNo(f.cgroupV2));
        s.add("/proc/config.gz", f.procConfigGz ? "present (kernel config readable)" : "absent");
        s.add("/dev/kvm", yesNo(f.kvm));
        s.add("SELinux", orDash(f.selinuxMode));
        s.add("hardware", orDash(f.hardware));
        s.add("board platform", orDash(f.boardPlatform));

        // The kernel's own answers, from a forked child, not from a version check.
        s.add("native unshare(CLONE_NEWNS)", NativeProbe.detail(NativeProbe.mountNamespace()));
        s.add("native unshare(CLONE_NEWUSER)", NativeProbe.detail(NativeProbe.userNamespace()));
        s.add("native pivot_root", NativeProbe.detail(NativeProbe.pivotRoot()));
        s.add("native open /dev/loop-control", NativeProbe.detail(NativeProbe.loopControl()));
        s.add("native open /dev/kvm", NativeProbe.detail(NativeProbe.kvm()));
        s.add("native exec /system/bin/true", NativeProbe.detail(NativeProbe.exec()));
        return s;
    }

    public static List<Section> all(DeviceFacts f) {
        List<Section> out = new ArrayList<>();
        out.add(arm(f));
        out.add(binder(f));
        out.add(kernel(f));
        return out;
    }

    // --------------------------------------------------------------- helpers

    static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private static String yesNo(boolean b) {
        return b ? "yes" : "no";
    }

    private static String orDash(String s) {
        return s == null || s.trim().isEmpty() ? "—" : s.trim();
    }

    private static String trim(String s) {
        return s == null || s.trim().isEmpty() ? "none" : s.trim();
    }
}
