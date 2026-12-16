package com.oneos.j8.diagnostic;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The guest environment manager screen.
 *
 * <p>Start runs the precondition pipeline and reports what happened. There is no
 * boot animation and no progress bar that invents progress: either the pipeline
 * reaches a blocker and says which one, or it reports that every precondition
 * passed and that there is still no guest to start.
 */
public class GuestManagerActivity extends Activity {

    private Ui ui;
    private LinearLayout content;
    private LinearLayout resultBox;
    private TextView logView;
    private final List<String> log = new ArrayList<>();
    private DeviceFacts facts;
    private GuestManager.Outcome outcome;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Ui(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = ui.dp(16);
        content.setPadding(p, p, p, p);
        scroll.addView(content);
        setContentView(scroll);

        facts = new DeviceFacts(this);
        facts.collect();
        build();
    }

    private void build() {
        content.removeAllViews();

        content.addView(ui.title("Guest environment"));
        TextView sub = ui.text("ARM32 guest runtime manager  ·  read-only", 12, Ui.MUTED, Typeface.NORMAL);
        sub.setPadding(0, ui.dp(3), 0, ui.dp(14));
        content.addView(sub);

        LinearLayout banner = ui.card(0xFF241D12, 0xFF5A4526);
        banner.addView(ui.text("Nothing here boots a guest system", 14, 0xFFFFD8A8, Typeface.BOLD));
        TextView bt = ui.text("Start runs a precondition pipeline: it measures what this device "
                + "allows and stops at the first thing that refuses. This app contains no guest "
                + "image, starts no Android framework, mounts nothing and writes nothing to the "
                + "system. A green result would mean the checks passed, not that a guest booted.",
                12, 0xFFE8D5BC, Typeface.NORMAL);
        bt.setPadding(0, ui.dp(6), 0, 0);
        banner.addView(bt);
        content.addView(banner);

        content.addView(resourceCard());

        LinearLayout controls = ui.card();
        controls.addView(ui.sectionTitle("Control"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button start = new Button(this);
        start.setText("Start (run checks)");
        start.setOnClickListener(v -> runPipeline("start requested"));
        row.addView(start, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button stop = new Button(this);
        stop.setText("Stop / clear");
        stop.setOnClickListener(v -> {
            outcome = null;
            appendLog("stop requested: no guest was running, state cleared");
            build();
        });
        row.addView(stop, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        controls.addView(row);
        content.addView(controls);

        resultBox = ui.card();
        content.addView(resultBox);
        renderResult();

        content.addView(logCard());
        content.addView(exportCard());
    }

    private LinearLayout resourceCard() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("Resource monitor"));
        ui.row(box, "RAM", String.format(Locale.US, "%.2f GB total, %.2f GB available",
                facts.totalMemBytes / 1073741824.0, facts.availMemBytes / 1073741824.0));
        ui.row(box, "Low-RAM flag", facts.lowRamDevice ? "yes" : "no");
        ui.row(box, "Storage", String.format(Locale.US, "%.2f GB free of %.2f GB",
                facts.dataFreeBytes / 1073741824.0, facts.dataTotalBytes / 1073741824.0));
        ui.row(box, "Guest image needs", String.format(Locale.US, "%.2f GB free",
                GuestManager.MIN_GUEST_STORAGE / 1073741824.0));
        ui.row(box, "Guest RAM needs", String.format(Locale.US, "%.2f GB available",
                GuestManager.MIN_GUEST_RAM / 1073741824.0));
        ui.row(box, "Native probe", NativeProbe.available() ? "loaded" : "NOT loaded",
                NativeProbe.available() ? Ui.OK : Ui.BAD);
        ui.row(box, "Probe build", NativeProbe.detail(NativeProbe.build()));
        ui.row(box, "Root manager", facts.rootManager == null ? "none" : facts.rootManager,
                facts.rootManager == null ? Ui.BAD : Ui.OK);

        Button refresh = new Button(this);
        refresh.setText("Refresh measurements");
        refresh.setOnClickListener(v -> {
            facts = new DeviceFacts(this);
            facts.collect();
            appendLog("measurements refreshed");
            build();
        });
        box.addView(refresh);
        return box;
    }

    private void runPipeline(String why) {
        appendLog(why);
        long t0 = SystemClock.elapsedRealtime();
        outcome = GuestManager.evaluate(facts);
        long ms = SystemClock.elapsedRealtime() - t0;

        for (GuestManager.Step s : outcome.steps) {
            appendLog(String.format(Locale.US, "  %-9s %s — %s", s.state.label, s.name, s.detail));
        }
        appendLog(String.format(Locale.US, "result: %s (%d ms)", outcome.headline, ms));
        GuestManager.Step blocker = outcome.blocker();
        if (blocker != null) {
            appendLog("blocked at: " + blocker.name);
        }
        renderResult();
    }

    private void renderResult() {
        resultBox.removeAllViews();
        resultBox.addView(ui.sectionTitle("Precondition pipeline"));

        if (outcome == null) {
            resultBox.addView(ui.text("Not run. Press Start to measure whether a guest could be "
                    + "started on this device.", 12, Ui.MUTED, Typeface.NORMAL));
            return;
        }

        resultBox.addView(ui.text(outcome.headline, 15, ui.colorFor(outcome.state), Typeface.BOLD));
        TextView ex = ui.text(outcome.explanation, 12, Ui.TEXT, Typeface.NORMAL);
        ex.setPadding(0, ui.dp(6), 0, ui.dp(10));
        resultBox.addView(ex);

        for (GuestManager.Step s : outcome.steps) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(0, ui.dp(8), 0, ui.dp(8));

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.addView(ui.pill(s.state.label, ui.colorFor(s.state)));
            TextView name = ui.text(s.name, 13, Ui.TEXT, Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = ui.dp(10);
            head.addView(name, lp);
            item.addView(head);

            TextView det = ui.text(s.detail, 12, ui.colorFor(s.state), Typeface.NORMAL);
            det.setPadding(0, ui.dp(3), 0, 0);
            item.addView(det);

            TextView why = ui.text(s.meaning, 12, Ui.MUTED, Typeface.NORMAL);
            why.setPadding(0, ui.dp(4), 0, 0);
            item.addView(why);

            resultBox.addView(item);
            resultBox.addView(ui.divider());
        }
    }

    private LinearLayout logCard() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("Diagnostic log"));
        logView = ui.text(logText(), 11, Ui.MUTED, Typeface.MONOSPACE);
        box.addView(logView);
        return box;
    }

    private LinearLayout exportCard() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("Export"));
        Button export = new Button(this);
        export.setText("Export manager report (TXT)");
        export.setOnClickListener(v -> exportReport());
        box.addView(export);
        return box;
    }

    private String logText() {
        if (log.isEmpty()) {
            return "no events yet";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : log) {
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private void appendLog(String message) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        log.add(ts + "  " + message);
        if (log.size() > 200) {
            log.remove(0);
        }
        if (logView != null) {
            logView.setText(logText());
        }
    }

    private void exportReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("OneOS J8 Diagnostic — guest environment manager report\n");
        sb.append("=====================================================\n");
        sb.append(ReportWriter.DISCLAIMER).append('\n');
        sb.append("generated  ").append(ReportWriter.timestamp()).append('\n');
        sb.append("device     ").append(facts.model).append(" / ").append(facts.device).append('\n');
        sb.append("app        ").append(BuildConfig.VERSION_NAME).append('\n');
        sb.append('\n');
        sb.append("native probe: ")
          .append(NativeProbe.available() ? "loaded" : "not loaded (" + NativeProbe.loadError() + ")")
          .append('\n');
        sb.append("probe build : ").append(NativeProbe.detail(NativeProbe.build())).append('\n');
        sb.append('\n');
        sb.append("resources\n");
        sb.append(String.format(Locale.US, "  ram       %.2f GB total, %.2f GB available%n",
                facts.totalMemBytes / 1073741824.0, facts.availMemBytes / 1073741824.0));
        sb.append(String.format(Locale.US, "  storage   %.2f GB free of %.2f GB%n",
                facts.dataFreeBytes / 1073741824.0, facts.dataTotalBytes / 1073741824.0));
        sb.append('\n');
        if (outcome == null) {
            sb.append("pipeline not run\n");
        } else {
            sb.append("pipeline: ").append(outcome.headline).append('\n');
            sb.append("  ").append(outcome.explanation).append('\n').append('\n');
            for (GuestManager.Step s : outcome.steps) {
                sb.append(String.format(Locale.US, "  %-9s %-32s %s%n",
                        s.state.label, s.name, s.detail));
            }
        }
        sb.append('\n');
        sb.append("log\n");
        sb.append(logText());
        try {
            File out = ReportWriter.write(this, sb.toString(), "txt");
            Toast.makeText(this, "Saved " + out.getName(), Toast.LENGTH_LONG).show();
            appendLog("report saved: " + out.getName());
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            appendLog("export failed: " + e.getMessage());
        }
    }
}
