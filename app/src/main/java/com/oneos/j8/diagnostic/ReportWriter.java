package com.oneos.j8.diagnostic;

import android.content.Context;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Builds the plain-text diagnostic report and writes it next to the app. */
public final class ReportWriter {

    private static final String HEADER =
            "OneOS J8 Diagnostic report\n"
            + "=========================\n"
            + "This report comes from a DIAGNOSTIC app. It does not run, boot or\n"
            + "simulate OneOS, and nothing in it should be read as evidence that a\n"
            + "OneOS guest system works on this device.\n";

    private ReportWriter() {
    }

    public static String build(DeviceFacts f, List<Gate> gates) {
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER).append('\n');
        sb.append("generated  ")
          .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()))
          .append('\n');
        sb.append("app        OneOS J8 Diagnostic ").append(BuildConfig.VERSION_NAME)
          .append(" (").append(BuildConfig.APPLICATION_ID).append(")\n\n");

        sb.append("--- device ---\n");
        line(sb, "model", f.model);
        line(sb, "device (codename)", f.device);
        line(sb, "brand / manufacturer", f.brand + " / " + f.manufacturer);
        line(sb, "android release", f.release);
        line(sb, "api level", String.valueOf(f.sdk));
        line(sb, "one ui", f.oneUi);
        line(sb, "security patch", f.securityPatch);
        line(sb, "build id", f.buildId);
        line(sb, "fingerprint", f.fingerprint);
        sb.append('\n');

        sb.append("--- soc and abi ---\n");
        line(sb, "board platform", f.boardPlatform);
        line(sb, "soc", (f.socManufacturer + " " + f.socModel).trim());
        line(sb, "primary abi", f.abi);
        line(sb, "abi list", f.abilist);
        line(sb, "abi list 64", f.abilist64.isEmpty() ? "(empty)" : f.abilist64);
        line(sb, "abi list 32", f.abilist32.isEmpty() ? "(empty)" : f.abilist32);
        line(sb, "cpu features", f.cpuFeatures.isEmpty() ? "(unreadable)" : join(f.cpuFeatures));
        sb.append('\n');

        sb.append("--- binaries and directories ---\n");
        line(sb, "/system/lib", yesNo(f.systemLib));
        line(sb, "/system/lib64", yesNo(f.systemLib64));
        line(sb, "/vendor/lib64", yesNo(f.vendorLib64));
        line(sb, "/system/bin/app_process32", yesNo(f.appProcess32));
        line(sb, "/system/bin/app_process64", yesNo(f.appProcess64));
        line(sb, "/system/bin/dex2oat64", yesNo(f.dex2oat64));
        sb.append('\n');

        sb.append("--- kernel, binder, namespaces ---\n");
        line(sb, "/proc/self/ns/mnt", yesNo(f.mountNs));
        line(sb, "/dev/binderfs/binder-control", yesNo(f.binderControl));
        line(sb, "binder device nodes in /dev",
                f.binderNodeCount < 0 ? "(not listable)" : String.valueOf(f.binderNodeCount));
        line(sb, "/dev/kvm", yesNo(f.kvm));
        line(sb, "selinux enforcing", yesNo(f.selinuxEnforcing));
        sb.append('\n');

        sb.append("--- memory and storage ---\n");
        line(sb, "total ram", gb(f.totalMemBytes));
        line(sb, "available ram", gb(f.availMemBytes));
        line(sb, "/data total", gb(f.dataTotalBytes));
        line(sb, "/data available", gb(f.dataFreeBytes));
        line(sb, "11 GiB gate", f.dataFreeBytes >= GateEngine.MIN_FREE_DATA_BYTES ? "pass" : "fail");
        sb.append('\n');

        sb.append("--- root ---\n");
        line(sb, "su on path", yesNo(f.suPresent));
        line(sb, "root manager seen", f.rootManager == null ? "none" : f.rootManager);
        sb.append("note       a root manager directory is not proof that su works.\n\n");

        sb.append("--- gates ---\n");
        sb.append(String.format(Locale.US, "%-7s %-18s %-10s %s%n", "VERDICT", "GATE", "VALUE", "REQUIREMENT"));
        for (Gate g : gates) {
            sb.append(String.format(Locale.US, "%-7s %-18s %-10s %s%n",
                    g.verdict.label, g.id, trim(g.value, 10), g.requirement));
        }
        sb.append('\n');

        sb.append("--- details ---\n");
        for (Gate g : gates) {
            sb.append(g.id).append(": ").append(g.detail).append('\n');
        }
        sb.append('\n');

        sb.append("--- summary ---\n");
        line(sb, "pass", String.valueOf(GateEngine.count(gates, Gate.Verdict.PASS)));
        line(sb, "warn", String.valueOf(GateEngine.count(gates, Gate.Verdict.WARN)));
        line(sb, "block", String.valueOf(GateEngine.count(gates, Gate.Verdict.BLOCK)));
        line(sb, "unknown", String.valueOf(GateEngine.count(gates, Gate.Verdict.UNKNOWN)));
        line(sb, "verdict", GateEngine.verdict(gates));
        sb.append('\n');

        sb.append("--- properties read ---\n");
        for (Map.Entry<String, String> e : f.props.entrySet()) {
            line(sb, e.getKey(), e.getValue().isEmpty() ? "(unset)" : e.getValue());
        }
        sb.append('\n');

        sb.append("--- known limitations ---\n");
        sb.append("* This app performs read-only checks. It cannot test root-only\n");
        sb.append("  behaviour, and it does not attempt to.\n");
        sb.append("* /dev and /sys views are filtered by SELinux for untrusted apps, so\n");
        sb.append("  a 'not visible' result means 'not visible to this app', not 'absent'.\n");
        sb.append("* 'NOT PORTABLE' is a statement about the OneOS runtime's gates. It is\n");
        sb.append("  not a statement that the phone is broken or old.\n");
        sb.append("* See docs/FINAL_FEASIBILITY.md in the repository for what does work.\n");
        return sb.toString();
    }

    /** Writes the report into the app's external files directory and returns it. */
    public static File write(Context context, String report) throws Exception {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        String name = "oneos-j8-diagnostic-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        File out = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(out);
             OutputStreamWriter w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(report);
        }
        return out;
    }

    public static String storageDir(Context context) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        return dir == null ? Environment.getDataDirectory().getAbsolutePath() : dir.getAbsolutePath();
    }

    private static void line(StringBuilder sb, String key, String value) {
        sb.append(String.format(Locale.US, "%-34s %s%n", key, value == null ? "" : value));
    }

    private static String yesNo(boolean b) {
        return b ? "yes" : "no";
    }

    private static String gb(long bytes) {
        if (bytes <= 0) {
            return "unknown";
        }
        return String.format(Locale.US, "%.2f GB (%d bytes)", bytes / 1073741824.0, bytes);
    }

    private static String trim(String s, int n) {
        if (s == null) {
            return "";
        }
        return s.length() <= n ? s : s.substring(0, n);
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(s);
        }
        return sb.toString();
    }
}
