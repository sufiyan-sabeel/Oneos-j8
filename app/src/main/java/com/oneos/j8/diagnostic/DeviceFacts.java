package com.oneos.j8.diagnostic;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Reads the device facts the gate engine needs.
 *
 * <p>Everything here is read-only and works without root. Where a fact is not
 * obtainable unprivileged, the field stays null or zero and the caller reports
 * UNKNOWN rather than guessing.
 */
public final class DeviceFacts {

    private static final long TIMEOUT_MS = 2500;

    // Identity
    public String model;
    public String device;
    public String brand;
    public String manufacturer;
    public String buildId;
    public String fingerprint;
    public String hardware;
    public int sdk;
    public String release;
    public String oneUi;
    public String securityPatch;
    public String firstApiLevel;

    // SoC / ABI
    public String boardPlatform;
    public String socModel;
    public String socManufacturer;
    public String abi;
    public String abilist;
    public String abilist64;
    public String abilist32;

    // Memory / storage
    public long totalMemBytes;
    public long availMemBytes;
    public boolean lowRamDevice;
    public long dataTotalBytes;
    public long dataFreeBytes;

    // Binaries and directories
    public boolean systemLib64;
    public boolean systemLib;
    public boolean appProcess64;
    public boolean appProcess32;
    public boolean dex2oat64;
    public boolean vendorLib64;
    public String vndkVersion;
    public String systemRootImage;

    // Binder
    public int binderNodeCount = -1;
    public List<String> binderNodes = new ArrayList<>();
    public boolean binderControl;
    public boolean binderDeviceExists;
    public boolean hwbinderExists;
    public boolean vndbinderExists;

    // Kernel
    public String kernelVersion = "";
    public int kernelMajor = -1;
    public int kernelMinor = -1;
    public boolean mountNs;
    public boolean pidNs;
    public boolean kvm;
    public boolean loopControl;
    public boolean cgroupV2;
    public boolean procConfigGz;
    public boolean selinuxEnforcing;
    public String selinuxMode = "";

    // Root
    public boolean suPresent;
    public String rootManager;

    // CPU
    public List<String> cpuFeatures = new ArrayList<>();
    public List<String> cpuParts = new ArrayList<>();
    public String cpuArchitecture = "";
    public int cpuCores;

    public Map<String, String> props = new LinkedHashMap<>();

    private final Context context;

    public DeviceFacts(Context context) {
        this.context = context.getApplicationContext();
    }

    public void collect() {
        model = safe(Build.MODEL);
        device = safe(Build.DEVICE);
        brand = safe(Build.BRAND);
        manufacturer = safe(Build.MANUFACTURER);
        buildId = safe(Build.ID);
        fingerprint = safe(Build.FINGERPRINT);
        hardware = safe(Build.HARDWARE);
        sdk = Build.VERSION.SDK_INT;
        release = safe(Build.VERSION.RELEASE);

        String[] wanted = {
                "ro.product.model", "ro.product.device", "ro.build.version.oneui",
                "ro.build.version.security_patch", "ro.board.platform", "ro.soc.model",
                "ro.soc.manufacturer", "ro.product.cpu.abi", "ro.product.cpu.abilist",
                "ro.product.cpu.abilist64", "ro.product.cpu.abilist32", "ro.vndk.version",
                "ro.treble.enabled", "ro.vendor.api_level", "ro.build.system_root_image",
                "ro.product.first_api_level", "ro.build.version.sdk",
        };
        for (String p : wanted) {
            props.put(p, getprop(p));
        }
        oneUi = props.get("ro.build.version.oneui");
        securityPatch = props.get("ro.build.version.security_patch");
        boardPlatform = props.get("ro.board.platform");
        socModel = props.get("ro.soc.model");
        socManufacturer = props.get("ro.soc.manufacturer");
        abi = props.get("ro.product.cpu.abi");
        abilist = props.get("ro.product.cpu.abilist");
        abilist64 = props.get("ro.product.cpu.abilist64");
        abilist32 = props.get("ro.product.cpu.abilist32");
        vndkVersion = props.get("ro.vndk.version");
        systemRootImage = props.get("ro.build.system_root_image");
        firstApiLevel = props.get("ro.product.first_api_level");

        systemLib64 = exists("/system/lib64");
        systemLib = exists("/system/lib");
        appProcess64 = exists("/system/bin/app_process64");
        appProcess32 = exists("/system/bin/app_process32");
        dex2oat64 = exists("/system/bin/dex2oat64");
        vendorLib64 = exists("/vendor/lib64");

        kvm = exists("/dev/kvm");
        loopControl = exists("/dev/loop-control");
        mountNs = exists("/proc/self/ns/mnt");
        pidNs = exists("/proc/self/ns/pid");
        cgroupV2 = exists("/sys/fs/cgroup/cgroup.controllers");
        procConfigGz = exists("/proc/config.gz");

        binderDeviceExists = exists("/dev/binder");
        hwbinderExists = exists("/dev/hwbinder");
        vndbinderExists = exists("/dev/vndbinder");
        binderControl = exists("/dev/binderfs/binder-control");
        readBinderNodes();

        collectMemory();
        collectStorage();
        collectKernel();
        collectCpu();
        collectRoot();
        collectSelinux();
    }

    private void readBinderNodes() {
        String[] dev = new File("/dev").list();
        binderNodes = new ArrayList<>();
        if (dev == null) {
            binderNodeCount = -1;
            return;
        }
        for (String d : dev) {
            if (d.startsWith("binder")) {
                binderNodes.add(d);
            }
        }
        java.util.Collections.sort(binderNodes);
        binderNodeCount = binderNodes.size();
    }

    private void collectMemory() {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                totalMemBytes = info.totalMem;
                availMemBytes = info.availMem;
                lowRamDevice = am.isLowRamDevice();
            }
        } catch (Throwable ignored) {
            totalMemBytes = 0;
            availMemBytes = 0;
        }
        if (totalMemBytes == 0) {
            totalMemBytes = parseKb(readFirstLineMatching("/proc/meminfo", "MemTotal:")) * 1024L;
        }
    }

    private void collectStorage() {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            dataTotalBytes = fs.getTotalBytes();
            dataFreeBytes = fs.getAvailableBytes();
        } catch (Throwable ignored) {
            dataTotalBytes = 0;
            dataFreeBytes = 0;
        }
    }

    private void collectKernel() {
        kernelVersion = safe(System.getProperty("os.version"));
        if (kernelVersion.isEmpty()) {
            String v = exec("/system/bin/uname", "-r");
            kernelVersion = v == null ? "" : v.trim();
        }
        int[] mm = parseKernel(kernelVersion);
        kernelMajor = mm[0];
        kernelMinor = mm[1];
    }

    /** "3.18.124-19072876" -> {3, 18}. Returns {-1, -1} when unparseable. */
    static int[] parseKernel(String version) {
        if (version == null) {
            return new int[]{-1, -1};
        }
        String[] parts = version.trim().split("\\.");
        try {
            int major = Integer.parseInt(digitsOnly(parts[0]));
            int minor = parts.length > 1 ? Integer.parseInt(digitsOnly(parts[1])) : 0;
            return new int[]{major, minor};
        } catch (RuntimeException e) {
            return new int[]{-1, -1};
        }
    }

    private static String digitsOnly(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        return sb.length() == 0 ? "0" : sb.toString();
    }

    private void collectCpu() {
        cpuCores = Runtime.getRuntime().availableProcessors();
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String lower = line.toLowerCase(Locale.ROOT);
                int i = line.indexOf(':');
                if (i < 0) {
                    continue;
                }
                String value = line.substring(i + 1).trim();
                if (lower.startsWith("features")) {
                    cpuFeatures = new ArrayList<>(Arrays.asList(value.split("\\s+")));
                } else if (lower.startsWith("cpu part")) {
                    if (!cpuParts.contains(value)) {
                        cpuParts.add(value);
                    }
                } else if (lower.startsWith("cpu architecture")) {
                    cpuArchitecture = value;
                }
            }
        } catch (Throwable ignored) {
            // unreadable: fields stay empty
        }
    }

    private void collectRoot() {
        suPresent = exists("/system/bin/su") || exists("/system/xbin/su") || exists("/sbin/su");
        if (exists("/data/adb/ksu") || exists("/data/adb/ksud")) {
            rootManager = "KernelSU";
        } else if (exists("/data/adb/magisk")) {
            rootManager = "Magisk";
        } else if (exists("/data/adb/ap") || exists("/data/adb/apd")) {
            rootManager = "APatch";
        } else {
            rootManager = null;
        }
    }

    private void collectSelinux() {
        String e = exec("/system/bin/getenforce");
        if (e != null && !e.trim().isEmpty()) {
            selinuxMode = e.trim();
            selinuxEnforcing = selinuxMode.equalsIgnoreCase("enforcing");
            return;
        }
        // Fallback: /sys/fs/selinux/enforce, usually root-only.
        String v = readFirstLineMatching("/sys/fs/selinux/enforce", "0");
        if (v != null) {
            selinuxEnforcing = v.trim().equals("1");
            selinuxMode = selinuxEnforcing ? "Enforcing" : "Permissive";
        } else {
            selinuxMode = "";
        }
    }

    // ---------------------------------------------------------------- helpers

    public static boolean exists(String path) {
        try {
            return new File(path).exists();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Reads one property. Returns "" when unset or unreadable. */
    public static String getprop(String name) {
        String v = exec("/system/bin/getprop", name);
        return v == null ? "" : v.trim();
    }

    /** Runs a fixed command with no shell and no arguments from the UI. */
    public static String exec(String... cmd) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            p.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    /**
     * Reads the ELF class and machine type of a binary, which answers the
     * bitness question for a file rather than for a property.
     *
     * @return a description, or null when the file cannot be read
     */
    public static String elfClass(String path) {
        File f = new File(path);
        if (!f.isFile()) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] h = new byte[20];
            int n = in.read(h);
            if (n < 20 || h[0] != 0x7f || h[1] != 'E' || h[2] != 'L' || h[3] != 'F') {
                return null;
            }
            int eiClass = h[4] & 0xff;          // 1 = 32-bit, 2 = 64-bit
            boolean little = (h[5] & 0xff) == 1;
            int machine = little
                    ? (h[18] & 0xff) | ((h[19] & 0xff) << 8)
                    : ((h[18] & 0xff) << 8) | (h[19] & 0xff);
            String bits = eiClass == 1 ? "32-bit" : eiClass == 2 ? "64-bit" : "class " + eiClass;
            String arch;
            switch (machine) {
                case 40:
                    arch = "ARM (EM_ARM)";
                    break;
                case 183:
                    arch = "AArch64 (EM_AARCH64)";
                    break;
                default:
                    arch = "e_machine " + machine;
            }
            return bits + " " + arch;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String readFirstLineMatching(String path, String prefix) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith(prefix)) {
                    return line;
                }
            }
        } catch (Throwable ignored) {
            // unreadable
        }
        return null;
    }

    private static long parseKb(String line) {
        if (line == null) {
            return 0;
        }
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2) {
            return 0;
        }
        try {
            return Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String safe(String s) {
        return s == null ? "" : s;
    }

    public boolean is64BitUserspace() {
        return abilist64 != null && abilist64.contains("arm64");
    }
}
