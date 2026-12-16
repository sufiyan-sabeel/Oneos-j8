package com.oneos.j8.diagnostic;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Reads the device facts the gate engine needs.
 *
 * <p>Everything here is read-only and works without root. Where a fact is not
 * obtainable unprivileged, the field stays null and the caller reports UNKNOWN
 * rather than guessing.
 */
public final class DeviceFacts {

    private static final long TIMEOUT_MS = 2000;

    public String model;
    public String device;
    public String brand;
    public String manufacturer;
    public String buildId;
    public String fingerprint;
    public int sdk;
    public String release;
    public String oneUi;
    public String securityPatch;

    public String boardPlatform;
    public String socModel;
    public String socManufacturer;
    public String abi;
    public String abilist;
    public String abilist64;
    public String abilist32;

    public long totalMemBytes;
    public long availMemBytes;
    public long dataTotalBytes;
    public long dataFreeBytes;

    public boolean systemLib64;
    public boolean systemLib;
    public boolean appProcess64;
    public boolean appProcess32;
    public boolean dex2oat64;
    public boolean vendorLib64;
    public boolean vndkPropPresent;

    public int binderNodeCount = -1;
    public boolean binderControl;
    public boolean kvm;
    public boolean mountNs;
    public boolean selinuxEnforcing;

    public boolean suPresent;
    public String rootManager;

    public List<String> cpuFeatures = new ArrayList<>();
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
        sdk = Build.VERSION.SDK_INT;
        release = safe(Build.VERSION.RELEASE);

        for (String p : new String[]{
                "ro.product.model", "ro.product.device", "ro.build.version.oneui",
                "ro.build.version.security_patch", "ro.board.platform", "ro.soc.model",
                "ro.soc.manufacturer", "ro.product.cpu.abi", "ro.product.cpu.abilist",
                "ro.product.cpu.abilist64", "ro.product.cpu.abilist32", "ro.vndk.version",
                "ro.treble.enabled", "ro.vendor.api_level", "ro.build.system_root_image"}) {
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
        vndkPropPresent = notEmpty(props.get("ro.vndk.version"));

        systemLib64 = exists("/system/lib64");
        systemLib = exists("/system/lib");
        appProcess64 = exists("/system/bin/app_process64");
        appProcess32 = exists("/system/bin/app_process32");
        dex2oat64 = exists("/system/bin/dex2oat64");
        vendorLib64 = exists("/vendor/lib64");
        kvm = exists("/dev/kvm");
        mountNs = exists("/proc/self/ns/mnt");

        String[] dev = new File("/dev").list();
        if (dev != null) {
            int n = 0;
            for (String d : dev) {
                if (d.startsWith("binder")) {
                    n++;
                }
            }
            binderNodeCount = n;
        }
        binderControl = exists("/dev/binderfs/binder-control");

        collectMemory();
        collectStorage();
        collectCpuFeatures();
        collectRoot();
        collectSelinux();
    }

    private void collectMemory() {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                totalMemBytes = info.totalMem;
                availMemBytes = info.availMem;
            }
        } catch (Throwable ignored) {
            totalMemBytes = 0;
            availMemBytes = 0;
        }
        if (totalMemBytes == 0) {
            // Fall back to /proc/meminfo, which is readable by apps.
            String kb = readFirstLineMatching("/proc/meminfo", "MemTotal:");
            totalMemBytes = parseKb(kb) * 1024L;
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

    private void collectCpuFeatures() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.toLowerCase().startsWith("features")) {
                    int i = line.indexOf(':');
                    if (i > 0) {
                        cpuFeatures = new ArrayList<>(Arrays.asList(line.substring(i + 1).trim().split("\\s+")));
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
            cpuFeatures = new ArrayList<>();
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
        // Presence of a root manager's directory is not proof of working root;
        // the report says which one was seen and never claims `su` works.
    }

    private void collectSelinux() {
        String e = exec("/system/bin/getenforce");
        selinuxEnforcing = e != null && e.trim().equalsIgnoreCase("enforcing");
    }

    // ---------------------------------------------------------------- helpers

    public static boolean exists(String path) {
        try {
            return new File(path).exists();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Reads one property. Returns "" when the property is unset or unreadable. */
    public static String getprop(String name) {
        String v = exec("/system/bin/getprop", name);
        return v == null ? "" : v.trim();
    }

    /** Runs a fixed command with no shell, no arguments from the UI. */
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

    private static String readFirstLineMatching(String path, String prefix) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith(prefix)) {
                    return line;
                }
            }
        } catch (Throwable ignored) {
            // unreadable: caller falls back to zero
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

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
