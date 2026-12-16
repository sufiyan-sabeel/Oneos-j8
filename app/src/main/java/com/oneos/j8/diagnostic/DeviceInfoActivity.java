package com.oneos.j8.diagnostic;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * The device information screen: identity, memory, and the three deep
 * diagnostics (ARM, binder, kernel) in full. Read-only, like everything else.
 */
public class DeviceInfoActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui ui = new Ui(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = ui.dp(16);
        content.setPadding(p, p, p, p);
        scroll.addView(content);
        setContentView(scroll);

        DeviceFacts f = new DeviceFacts(this);
        f.collect();

        content.addView(ui.title("Device information"));
        TextView sub = ui.text(f.model + " / " + f.device + "  ·  read-only", 12, Ui.MUTED, Typeface.NORMAL);
        sub.setPadding(0, ui.dp(3), 0, ui.dp(14));
        content.addView(sub);

        // Identity
        LinearLayout id = ui.card();
        id.addView(ui.sectionTitle("Identity"));
        ui.row(id, "Model", f.model);
        ui.row(id, "Codename", f.device);
        ui.row(id, "Brand", f.brand);
        ui.row(id, "Manufacturer", f.manufacturer);
        ui.row(id, "Android", f.release + "  (API " + f.sdk + ")");
        ui.row(id, "One UI", f.oneUi.isEmpty() ? "(unset)" : f.oneUi);
        ui.row(id, "Security patch", f.securityPatch.isEmpty() ? "(unset)" : f.securityPatch);
        ui.row(id, "First API level", f.firstApiLevel.isEmpty() ? "(unset)" : f.firstApiLevel);
        ui.row(id, "Build id", f.buildId);
        ui.row(id, "Hardware", f.hardware.isEmpty() ? "(unset)" : f.hardware);
        ui.row(id, "Board platform", f.boardPlatform.isEmpty() ? "(unset)" : f.boardPlatform);
        ui.row(id, "SoC", (f.socManufacturer + " " + f.socModel).trim().isEmpty()
                ? "(unset)" : (f.socManufacturer + " " + f.socModel).trim());
        ui.row(id, "Fingerprint", f.fingerprint);
        content.addView(id);

        // Memory and storage
        LinearLayout mem = ui.card();
        mem.addView(ui.sectionTitle("Memory and storage"));
        ui.row(mem, "Total RAM", gb(f.totalMemBytes));
        ui.row(mem, "Available RAM", gb(f.availMemBytes));
        ui.row(mem, "Low-RAM flag", f.lowRamDevice ? "yes" : "no");
        ui.row(mem, "/data total", gb(f.dataTotalBytes));
        ui.row(mem, "/data free", gb(f.dataFreeBytes));
        ui.row(mem, "11 GiB gate", f.dataFreeBytes >= GateEngine.MIN_FREE_DATA_BYTES ? "pass" : "fail",
                f.dataFreeBytes >= GateEngine.MIN_FREE_DATA_BYTES ? Ui.OK : Ui.BAD);
        content.addView(mem);

        // Deep diagnostics
        List<Diagnostics.Section> sections = Diagnostics.all(f);
        for (Diagnostics.Section s : sections) {
            LinearLayout box = ui.card();
            box.addView(ui.sectionTitle(s.title));
            box.addView(ui.text(s.summary, 13, Ui.TEXT, Typeface.BOLD));
            for (Diagnostics.Row r : s.rows) {
                ui.row(box, r.key, r.value);
            }
            TextView note = ui.text(s.note, 12, Ui.MUTED, Typeface.NORMAL);
            note.setPadding(0, ui.dp(10), 0, 0);
            box.addView(note);
            content.addView(box);
        }

        // Root
        LinearLayout root = ui.card();
        root.addView(ui.sectionTitle("Root"));
        ui.row(root, "su on path", f.suPresent ? "yes" : "no", f.suPresent ? Ui.WARN : 0);
        ui.row(root, "root manager seen", f.rootManager == null ? "none" : f.rootManager,
                f.rootManager == null ? 0 : Ui.OK);
        TextView rn = ui.text("A root manager's directory being present is not proof that su answers. "
                + "This app never requests root and never runs a privileged command.",
                12, Ui.MUTED, Typeface.NORMAL);
        rn.setPadding(0, ui.dp(8), 0, 0);
        root.addView(rn);
        content.addView(root);

        // Properties
        LinearLayout props = ui.card();
        props.addView(ui.sectionTitle("Properties read"));
        for (java.util.Map.Entry<String, String> e : f.props.entrySet()) {
            ui.row(props, e.getKey(), e.getValue().isEmpty() ? "(unset)" : e.getValue());
        }
        content.addView(props);

        TextView footer = ui.text("Everything on this screen was read, not written. Values hidden by "
                + "SELinux are shown as unset or not visible, never as absent.",
                11, Ui.MUTED, Typeface.NORMAL);
        footer.setPadding(0, ui.dp(8), 0, ui.dp(24));
        content.addView(footer);
    }

    private static String gb(long bytes) {
        if (bytes <= 0) {
            return "unknown";
        }
        return String.format(Locale.US, "%.2f GB (%d bytes)", bytes / 1073741824.0, bytes);
    }
}
