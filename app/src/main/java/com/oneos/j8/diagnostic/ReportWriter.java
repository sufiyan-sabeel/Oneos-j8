package com.oneos.j8.diagnostic;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the diagnostic report in two formats and writes either to disk.
 *
 * <p>Both formats carry the same content in the same order, and both open with
 * the same statement of what this app is, so an exported file can never be
 * mistaken for evidence that a guest system runs.
 */
public final class ReportWriter {

    public static final String DISCLAIMER =
            "This report comes from a DIAGNOSTIC app. It does not run, boot, install or\n"
            + "simulate OneOS or any guest Android system. A VERIFIED gate means one\n"
            + "requirement was measured and met on this device; it is not a statement\n"
            + "that a guest boots. Nothing here modified the device.\n";

    private ReportWriter() {
    }

    // ------------------------------------------------------------------- TXT

    public static String buildTxt(DeviceFacts f, List<Gate> gates, List<Diagnostics.Section> sections) {
        StringBuilder sb = new StringBuilder();
        sb.append("OneOS J8 Diagnostic report\n");
        sb.append("=========================\n");
        sb.append(DISCLAIMER).append('\n');
        sb.append("generated  ").append(timestamp()).append('\n');
        sb.append("app        OneOS J8 Diagnostic ").append(BuildConfig.VERSION_NAME)
          .append(" (").append(BuildConfig.APPLICATION_ID).append(")\n\n");

        sb.append("--- summary ---\n");
        line(sb, "verdict", GateEngine.verdict(gates));
        line(sb, "verified", String.valueOf(GateEngine.count(gates, Gate.State.VERIFIED)));
        line(sb, "caution", String.valueOf(GateEngine.count(gates, Gate.State.CAUTION)));
        line(sb, "blocked", String.valueOf(GateEngine.count(gates, Gate.State.BLOCKED)));
        line(sb, "unknown", String.valueOf(GateEngine.count(gates, Gate.State.UNKNOWN)));
        sb.append("meaning    ").append(GateEngine.verdictExplanation(gates)).append('\n');
        sb.append('\n');

        sb.append("--- device ---\n");
        line(sb, "model", f.model);
        line(sb, "device (codename)", f.device);
        line(sb, "brand / manufacturer", f.brand + " / " + f.manufacturer);
        line(sb, "android release", f.release);
        line(sb, "api level", String.valueOf(f.sdk));
        line(sb, "one ui", f.oneUi.isEmpty() ? "(unset)" : f.oneUi);
        line(sb, "security patch", f.securityPatch.isEmpty() ? "(unset)" : f.securityPatch);
        line(sb, "first api level", f.firstApiLevel.isEmpty() ? "(unset)" : f.firstApiLevel);
        line(sb, "build id", f.buildId);
        line(sb, "fingerprint", f.fingerprint);
        line(sb, "hardware", f.hardware.isEmpty() ? "(unset)" : f.hardware);
        line(sb, "soc", (f.socManufacturer + " " + f.socModel).trim().isEmpty()
                ? (f.boardPlatform.isEmpty() ? "(unset)" : f.boardPlatform)
                : (f.socManufacturer + " " + f.socModel).trim());
        sb.append('\n');

        sb.append("--- memory and storage ---\n");
        line(sb, "total ram", gb(f.totalMemBytes));
        line(sb, "available ram", gb(f.availMemBytes));
        line(sb, "low ram device flag", f.lowRamDevice ? "yes" : "no");
        line(sb, "/data total", gb(f.dataTotalBytes));
        line(sb, "/data available", gb(f.dataFreeBytes));
        line(sb, "11 GiB gate", f.dataFreeBytes >= GateEngine.MIN_FREE_DATA_BYTES ? "pass" : "fail");
        sb.append('\n');

        for (Diagnostics.Section s : sections) {
            sb.append("--- ").append(s.title.toLowerCase(Locale.ROOT)).append(" ---\n");
            line(sb, "summary", s.summary);
            for (Diagnostics.Row r : s.rows) {
                line(sb, r.key, r.value);
            }
            sb.append("note       ").append(s.note).append('\n');
            sb.append('\n');
        }

        sb.append("--- gates ---\n");
        sb.append(String.format(Locale.US, "%-9s %-18s %-12s %s%n",
                "STATE", "GATE", "VALUE", "REQUIREMENT"));
        for (Gate g : gates) {
            sb.append(String.format(Locale.US, "%-9s %-18s %-12s %s%n",
                    g.state.label, g.id, cut(g.value, 12), g.requirement));
        }
        sb.append('\n');

        sb.append("--- gate explanations ---\n");
        for (Gate g : gates) {
            sb.append(g.id).append(" [").append(g.state.label).append("]\n");
            sb.append("  requirement: ").append(g.requirement).append('\n');
            sb.append("  measured:    ").append(g.detail).append('\n');
            sb.append("  why:         ").append(wrap(g.explanation, 70, "               ")).append('\n');
            sb.append('\n');
        }

        sb.append("--- properties read ---\n");
        for (Map.Entry<String, String> e : f.props.entrySet()) {
            line(sb, e.getKey(), e.getValue().isEmpty() ? "(unset)" : e.getValue());
        }
        sb.append('\n');

        sb.append("--- known limitations ---\n");
        sb.append("* Read-only checks only. Root-only behaviour is not tested and is not claimed.\n");
        sb.append("* /dev and /sys are filtered by SELinux for untrusted apps, so 'not visible'\n");
        sb.append("  means exactly that, never 'absent'.\n");
        sb.append("* NOT PORTABLE is a statement about these gates, not about the phone's worth.\n");
        sb.append("* See docs/FINAL_FEASIBILITY.md in the repository for what does work.\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ HTML

    public static String buildHtml(DeviceFacts f, List<Gate> gates, List<Diagnostics.Section> sections) {
        StringBuilder h = new StringBuilder(16384);
        h.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
         .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
         .append("<title>OneOS J8 Diagnostic</title><style>")
         .append(":root{--bg:#0f131a;--card:#171c25;--line:#242b36;--text:#e8ecf3;--muted:#98a2b3;")
         .append("--ok:#34d399;--warn:#fbbf24;--bad:#f87171;--unk:#93a4c0;--accent:#5b8def}")
         .append("*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);")
         .append("font:15px/1.55 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif}")
         .append(".wrap{max-width:920px;margin:0 auto;padding:28px 18px 64px}")
         .append("h1{font-size:26px;margin:0 0 4px}h2{font-size:13px;letter-spacing:.08em;")
         .append("text-transform:uppercase;color:var(--accent);margin:28px 0 10px}")
         .append(".sub{color:var(--muted);font-size:13px;margin-bottom:18px}")
         .append(".card{background:var(--card);border:1px solid var(--line);border-radius:12px;")
         .append("padding:16px 18px;margin-bottom:14px}")
         .append(".banner{border-color:#5a4526;background:#241d12;color:#ffd8a8}")
         .append(".verdict{font-size:22px;font-weight:700;margin:0 0 6px}")
         .append(".counts{color:var(--muted);font-size:13px;margin-bottom:10px}")
         .append("table{width:100%;border-collapse:collapse;font-size:13.5px}")
         .append("td,th{padding:7px 8px;border-bottom:1px solid var(--line);text-align:left;vertical-align:top}")
         .append("th{color:var(--muted);font-weight:600;font-size:11px;letter-spacing:.06em;text-transform:uppercase}")
         .append("td.k{color:var(--muted);width:38%}")
         .append(".pill{display:inline-block;padding:2px 8px;border-radius:999px;font-size:11px;")
         .append("font-weight:700;letter-spacing:.04em}")
         .append(".VERIFIED{background:rgba(52,211,153,.14);color:var(--ok)}")
         .append(".CAUTION{background:rgba(251,191,36,.14);color:var(--warn)}")
         .append(".BLOCKED{background:rgba(248,113,113,.14);color:var(--bad)}")
         .append(".UNKNOWN{background:rgba(147,164,192,.14);color:var(--unk)}")
         .append(".gate{border-top:1px solid var(--line);padding:14px 0}")
         .append(".gate:first-of-type{border-top:0}")
         .append(".gate h3{margin:6px 0 4px;font-size:15px}")
         .append(".why{color:var(--muted);font-size:13px;margin-top:8px}")
         .append(".req{color:var(--muted);font-size:12.5px}")
         .append(".det{font-size:13px;margin-top:4px}")
         .append("code{background:#0b0e13;padding:1px 5px;border-radius:4px;font-size:12.5px}")
         .append("footer{color:var(--muted);font-size:12px;margin-top:28px;border-top:1px solid var(--line);padding-top:14px}")
         .append("@media print{body{background:#fff;color:#111}.card{border-color:#ddd;background:#fff}")
         .append(".why,.req,.sub,td.k,footer{color:#555}}</style></head><body><div class=\"wrap\">");

        h.append("<h1>OneOS J8 Diagnostic</h1><div class=\"sub\">")
         .append(esc(BuildConfig.VERSION_NAME)).append(" &middot; generated ")
         .append(esc(timestamp())).append(" &middot; ")
         .append(esc(f.model)).append(" / ").append(esc(f.device))
         .append(" &middot; Android ").append(esc(f.release)).append(" (API ").append(f.sdk).append(")")
         .append("</div>");

        h.append("<div class=\"card banner\"><strong>This is a diagnostic tool, not an operating system.</strong>")
         .append("<div class=\"why\">").append(esc(DISCLAIMER.replace("\n", " "))).append("</div></div>");

        String verdict = GateEngine.verdict(gates);
        String colour = "NOT PORTABLE".equals(verdict) ? "--bad"
                : "CONDITIONAL".equals(verdict) ? "--warn" : "--ok";
        h.append("<div class=\"card\"><p class=\"verdict\" style=\"color:var(").append(colour).append(")\">")
         .append(esc(verdict)).append("</p><div class=\"counts\">")
         .append(GateEngine.count(gates, Gate.State.VERIFIED)).append(" verified &middot; ")
         .append(GateEngine.count(gates, Gate.State.CAUTION)).append(" caution &middot; ")
         .append(GateEngine.count(gates, Gate.State.BLOCKED)).append(" blocked &middot; ")
         .append(GateEngine.count(gates, Gate.State.UNKNOWN)).append(" unknown")
         .append("</div><div class=\"det\">").append(esc(GateEngine.verdictExplanation(gates)))
         .append("</div></div>");

        // Device table
        h.append("<h2>Device</h2><div class=\"card\"><table>");
        kv(h, "Model", f.model);
        kv(h, "Codename", f.device);
        kv(h, "Brand", f.brand + " / " + f.manufacturer);
        kv(h, "Android", f.release + " (API " + f.sdk + ")");
        kv(h, "One UI", f.oneUi.isEmpty() ? "(unset)" : f.oneUi);
        kv(h, "Security patch", f.securityPatch.isEmpty() ? "(unset)" : f.securityPatch);
        kv(h, "SoC", (f.socManufacturer + " " + f.socModel).trim().isEmpty()
                ? f.boardPlatform : (f.socManufacturer + " " + f.socModel).trim());
        kv(h, "RAM", gb(f.totalMemBytes) + " (" + gb(f.availMemBytes) + " available)");
        kv(h, "Storage", gb(f.dataFreeBytes) + " free of " + gb(f.dataTotalBytes));
        kv(h, "Fingerprint", f.fingerprint);
        h.append("</table></div>");

        // Deep diagnostics
        for (Diagnostics.Section s : sections) {
            h.append("<h2>").append(esc(s.title)).append("</h2><div class=\"card\">")
             .append("<div class=\"det\"><strong>").append(esc(s.summary)).append("</strong></div><table>");
            for (Diagnostics.Row r : s.rows) {
                kv(h, r.key, r.value);
            }
            h.append("</table><div class=\"why\">").append(esc(s.note)).append("</div></div>");
        }

        // Gates
        h.append("<h2>Compatibility gates</h2><div class=\"card\"><table><tr><th>State</th><th>Gate</th>")
         .append("<th>Value</th></tr>");
        for (Gate g : gates) {
            h.append("<tr><td><span class=\"pill ").append(g.state.label).append("\">")
             .append(esc(g.state.label)).append("</span></td><td>")
             .append(esc(g.area)).append("<div class=\"req\">").append(esc(g.requirement))
             .append("</div></td><td>").append(esc(g.value)).append("</td></tr>");
        }
        h.append("</table></div>");

        h.append("<h2>What each gate means</h2><div class=\"card\">");
        for (Gate g : gates) {
            h.append("<div class=\"gate\"><span class=\"pill ").append(g.state.label).append("\">")
             .append(esc(g.state.label)).append("</span> <code>").append(esc(g.id)).append("</code>")
             .append("<h3>").append(esc(g.area)).append("</h3>")
             .append("<div class=\"req\">Requirement: ").append(esc(g.requirement)).append("</div>")
             .append("<div class=\"det\">Measured: ").append(esc(g.detail)).append("</div>")
             .append("<div class=\"why\">").append(esc(g.explanation)).append("</div></div>");
        }
        h.append("</div>");

        h.append("<h2>Properties read</h2><div class=\"card\"><table>");
        for (Map.Entry<String, String> e : f.props.entrySet()) {
            kv(h, e.getKey(), e.getValue().isEmpty() ? "(unset)" : e.getValue());
        }
        h.append("</table></div>");

        h.append("<footer>Read-only checks. Root-only behaviour is not tested. Values hidden by SELinux are "
                + "reported as unknown or not visible, never as absent. Build " + esc(Build.ID) + ".</footer>");
        h.append("</div></body></html>");
        return h.toString();
    }

    // ----------------------------------------------------------------- files

    /** Writes the report into the app's external files directory. */
    public static File write(Context context, String content, String extension) throws Exception {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        String name = "oneos-j8-diagnostic-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + "." + extension;
        File out = new File(dir, name);
        try (FileOutputStream fos = new FileOutputStream(out);
             OutputStreamWriter w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(content);
        }
        return out;
    }

    public static String storageDir(Context context) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        return dir == null ? "/data" : dir.getAbsolutePath();
    }

    // --------------------------------------------------------------- helpers

    private static void kv(StringBuilder h, String k, String v) {
        h.append("<tr><td class=\"k\">").append(esc(k)).append("</td><td>")
         .append(esc(v == null ? "" : v)).append("</td></tr>");
    }

    /** HTML-escapes text. Nothing from the device is ever trusted as markup. */
    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&#39;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void line(StringBuilder sb, String key, String value) {
        sb.append(String.format(Locale.US, "%-34s %s%n", key, value == null ? "" : value));
    }

    private static String gb(long bytes) {
        if (bytes <= 0) {
            return "unknown";
        }
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }

    private static String cut(String s, int n) {
        if (s == null) {
            return "";
        }
        return s.length() <= n ? s : s.substring(0, n);
    }

    private static String wrap(String text, int width, String indent) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int lineLen = 0;
        for (String word : text.split(" ")) {
            if (lineLen > 0 && lineLen + word.length() + 1 > width) {
                out.append('\n').append(indent);
                lineLen = 0;
            } else if (lineLen > 0) {
                out.append(' ');
                lineLen++;
            }
            out.append(word);
            lineLen += word.length();
        }
        return out.toString();
    }

    static String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date());
    }
}
