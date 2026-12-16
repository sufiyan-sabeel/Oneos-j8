package com.oneos.j8.diagnostic;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * The dashboard: a verdict, the four states explained, the gates grouped by
 * state with their explanations, and the actions.
 */
public class MainActivity extends Activity {

    private Ui ui;
    private LinearLayout content;
    private DeviceFacts facts;
    private List<Gate> gates;
    private List<Diagnostics.Section> sections;
    private String txt;
    private String html;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Ui(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int p = ui.dp(16);
        content.setPadding(p, p, p, p);
        scroll.addView(content);
        setContentView(scroll);
        runChecks();
    }

    private void runChecks() {
        content.removeAllViews();
        facts = new DeviceFacts(this);
        facts.collect();
        gates = GateEngine.evaluate(facts);
        sections = Diagnostics.all(facts);
        txt = ReportWriter.buildTxt(facts, gates, sections);
        html = ReportWriter.buildHtml(facts, gates, sections);

        addHeader();
        addBanner();
        addSummary();
        addQuickFacts();
        addGateList();
        addActions();
        addFooter();
    }

    // ------------------------------------------------------------- sections

    private void addHeader() {
        content.addView(ui.title("OneOS J8 Diagnostic"));
        TextView sub = ui.text(BuildConfig.VERSION_NAME + "  ·  read-only device check  ·  "
                + facts.model + " / " + facts.device, 12, Ui.MUTED, Typeface.NORMAL);
        sub.setPadding(0, ui.dp(3), 0, ui.dp(14));
        content.addView(sub);
    }

    private void addBanner() {
        LinearLayout box = ui.card(0xFF241D12, 0xFF5A4526);
        box.addView(ui.text("A diagnostic tool, not an operating system", 14, 0xFFFFD8A8, Typeface.BOLD));
        TextView b = ui.text("It reads facts from this phone and reports which OneOS compatibility "
                + "gates pass or fail. It does not run, boot, install or simulate OneOS, and it changes "
                + "nothing on the device.", 12, 0xFFE8D5BC, Typeface.NORMAL);
        b.setPadding(0, ui.dp(6), 0, 0);
        box.addView(b);
        content.addView(box);
    }

    private void addSummary() {
        String verdict = GateEngine.verdict(gates);
        LinearLayout box = ui.card();
        TextView v = ui.text(verdict, 22, ui.colorForVerdict(verdict), Typeface.BOLD);
        box.addView(v);

        int verified = GateEngine.count(gates, Gate.State.VERIFIED);
        int caution = GateEngine.count(gates, Gate.State.CAUTION);
        int blocked = GateEngine.count(gates, Gate.State.BLOCKED);
        int unknown = GateEngine.count(gates, Gate.State.UNKNOWN);

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setPadding(0, ui.dp(8), 0, ui.dp(8));
        pills.addView(ui.pill(verified + " VERIFIED", Ui.OK));
        pills.addView(spacer(6));
        pills.addView(ui.pill(caution + " CAUTION", Ui.WARN));
        pills.addView(spacer(6));
        pills.addView(ui.pill(blocked + " BLOCKED", Ui.BAD));
        pills.addView(spacer(6));
        pills.addView(ui.pill(unknown + " UNKNOWN", Ui.UNK));
        box.addView(pills);

        box.addView(ui.text(GateEngine.verdictExplanation(gates), 12, Ui.TEXT, Typeface.NORMAL));
        content.addView(box);

        // What the four states mean — the legend the brief asks for.
        LinearLayout legend = ui.card();
        legend.addView(ui.sectionTitle("What the states mean"));
        legendRow(legend, "VERIFIED", Ui.OK, "measured on this device, and it passes");
        legendRow(legend, "CAUTION", Ui.WARN, "measured, and it is a risk rather than a stop");
        legendRow(legend, "BLOCKED", Ui.BAD, "measured, and OneOS cannot proceed past it");
        legendRow(legend, "UNKNOWN", Ui.UNK, "not measurable without root, so nothing is claimed");
        content.addView(legend);
    }

    private void legendRow(LinearLayout parent, String label, int color, String meaning) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, ui.dp(5), 0, ui.dp(5));
        r.addView(ui.pill(label, color));
        TextView t = ui.text(meaning, 12, Ui.MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = ui.dp(10);
        r.addView(t, lp);
        parent.addView(r);
    }

    private void addQuickFacts() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("At a glance"));
        ui.row(box, "Android", facts.release + "  (API " + facts.sdk + ")");
        ui.row(box, "One UI", facts.oneUi.isEmpty() ? "(unset)" : facts.oneUi);
        ui.row(box, "Userspace", facts.is64BitUserspace() ? "64-bit ARM" : "32-bit ARM",
                facts.is64BitUserspace() ? Ui.OK : Ui.BAD);
        ui.row(box, "ABI list", facts.abilist.isEmpty() ? "unknown" : facts.abilist);
        ui.row(box, "Kernel", facts.kernelVersion.isEmpty() ? "unknown" : facts.kernelVersion);
        ui.row(box, "Binder contexts", facts.binderControl ? "binderfs present"
                        : (facts.binderNodeCount < 0 ? "not visible" : "1 (no binderfs)"),
                facts.binderControl ? Ui.OK : Ui.BAD);
        ui.row(box, "RAM", facts.totalMemBytes > 0
                ? String.format(Locale.US, "%.1f GB total, %.1f GB free",
                facts.totalMemBytes / 1073741824.0, facts.availMemBytes / 1073741824.0)
                : "unknown");
        ui.row(box, "Storage", facts.dataTotalBytes > 0
                ? String.format(Locale.US, "%.1f GB free of %.1f GB",
                facts.dataFreeBytes / 1073741824.0, facts.dataTotalBytes / 1073741824.0)
                : "unknown");
        ui.row(box, "Root manager", facts.rootManager == null ? "none" : facts.rootManager,
                facts.rootManager == null ? Ui.BAD : Ui.OK);

        Button guest = new Button(this);
        guest.setText("Guest environment manager");
        guest.setOnClickListener(v -> startActivity(new Intent(this, GuestManagerActivity.class)));
        box.addView(guest);

        Button info = new Button(this);
        info.setText("Device information");
        info.setOnClickListener(v -> startActivity(new Intent(this, DeviceInfoActivity.class)));
        box.addView(info);
        content.addView(box);
    }

    private void addGateList() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("Compatibility gates"));
        box.addView(ui.text(GateEngine.count(gates, Gate.State.BLOCKED)
                + " of " + gates.size() + " gates block this device. Tap a gate for why it matters.",
                12, Ui.MUTED, Typeface.NORMAL));

        for (final Gate g : gates) {
            final LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(0, ui.dp(10), 0, ui.dp(10));

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.addView(ui.pill(g.state.label, ui.colorFor(g.state)));
            TextView area = ui.text(g.area, 14, Ui.TEXT, Typeface.BOLD);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            alp.leftMargin = ui.dp(10);
            head.addView(area, alp);
            item.addView(head);

            TextView det = ui.text(g.detail + "  [" + g.value + "]", 12,
                    ui.colorFor(g.state), Typeface.NORMAL);
            det.setPadding(0, ui.dp(4), 0, 0);
            item.addView(det);

            final TextView why = ui.text(g.explanation, 12, Ui.MUTED, Typeface.NORMAL);
            why.setPadding(0, ui.dp(6), 0, 0);
            why.setVisibility(View.GONE);
            item.addView(why);

            item.setOnClickListener(v ->
                    why.setVisibility(why.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

            box.addView(item);
            box.addView(ui.divider());
        }
        content.addView(box);
    }

    private void addActions() {
        LinearLayout box = ui.card();
        box.addView(ui.sectionTitle("Reports and actions"));

        Button again = new Button(this);
        again.setText("Run checks again");
        again.setOnClickListener(v -> runChecks());
        box.addView(again);

        Button txtBtn = new Button(this);
        txtBtn.setText("Export report as TXT");
        txtBtn.setOnClickListener(v -> export("txt", txt));
        box.addView(txtBtn);

        Button htmlBtn = new Button(this);
        htmlBtn.setText("Export report as HTML");
        htmlBtn.setOnClickListener(v -> export("html", html));
        box.addView(htmlBtn);

        Button share = new Button(this);
        share.setText("Share report as text");
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "OneOS J8 Diagnostic report");
            i.putExtra(Intent.EXTRA_TEXT, txt);
            startActivity(Intent.createChooser(i, "Share report"));
        });
        box.addView(share);

        TextView hint = ui.text("Reports are written to:\n" + ReportWriter.storageDir(this),
                11, Ui.MUTED, Typeface.NORMAL);
        hint.setPadding(0, ui.dp(8), 0, 0);
        box.addView(hint);
        content.addView(box);
    }

    private void export(String ext, String body) {
        try {
            File out = ReportWriter.write(this, body, ext);
            Toast.makeText(this, "Saved " + out.getName(), Toast.LENGTH_LONG).show();
            TextView t = ui.text("Saved to " + out.getAbsolutePath(), 11, Ui.OK, Typeface.NORMAL);
            t.setPadding(0, ui.dp(8), 0, 0);
            content.addView(t);
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void addFooter() {
        TextView f = ui.text("Read-only: this app sets no property, mounts nothing, starts no service "
                + "and requests no root. Some facts are hidden from unprivileged apps, so 'not visible' "
                + "means exactly that.", 11, Ui.MUTED, Typeface.NORMAL);
        f.setPadding(0, ui.dp(8), 0, ui.dp(24));
        content.addView(f);
    }

    private View spacer(int dp) {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp, 1);
        v.setLayoutParams(lp);
        return v;
    }
}
