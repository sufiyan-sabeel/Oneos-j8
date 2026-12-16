package com.oneos.j8.diagnostic;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

/**
 * The whole UI, built in code: no XML layouts, no AndroidX, so the build has no
 * dependencies to break.
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFF12151C;
    private static final int CARD = 0xFF1C212B;
    private static final int TEXT = 0xFFE8ECF3;
    private static final int MUTED = 0xFF98A2B3;
    private static final int PASS = 0xFF34D399;
    private static final int WARN = 0xFFFBBF24;
    private static final int BLOCK = 0xFFF87171;
    private static final int UNKNOWN = 0xFF93A4C0;
    private static final int ACCENT = 0xFF5B8DEF;

    private LinearLayout content;
    private DeviceFacts facts;
    private List<Gate> gates;
    private String report;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);
        setContentView(scroll);
        runChecks();
    }

    private void runChecks() {
        content.removeAllViews();
        facts = new DeviceFacts(this);
        facts.collect();
        gates = GateEngine.evaluate(facts);
        report = ReportWriter.build(facts, gates);
        buildUi();
    }

    private void buildUi() {
        addTitle();
        addBanner();
        addSummaryCard();
        addDeviceCard();
        addGateCards();
        addActions();
        addFooter();
    }

    private void addTitle() {
        TextView t = text("OneOS J8 Diagnostic", 24, TEXT, Typeface.BOLD);
        content.addView(t);
        TextView s = text(BuildConfig.VERSION_NAME + "  ·  read-only device check", 13, MUTED, Typeface.NORMAL);
        s.setPadding(0, dp(2), 0, dp(12));
        content.addView(s);
    }

    private void addBanner() {
        LinearLayout box = card(0xFF3A2A16);
        TextView t = text("This is a diagnostic tool, not an operating system.",
                14, 0xFFFFD8A8, Typeface.BOLD);
        box.addView(t);
        TextView b = text("It reads facts from this phone and reports which OneOS "
                + "compatibility gates pass or fail. It does not run, boot, install or "
                + "simulate OneOS, and it does not change anything on the device.",
                13, 0xFFE8D5BC, Typeface.NORMAL);
        b.setPadding(0, dp(6), 0, 0);
        box.addView(b);
        content.addView(box);
    }

    private void addSummaryCard() {
        LinearLayout box = card(CARD);
        String verdict = GateEngine.verdict(gates);
        TextView v = text(verdict, 20, colorForVerdict(verdict), Typeface.BOLD);
        box.addView(v);

        int pass = GateEngine.count(gates, Gate.Verdict.PASS);
        int warn = GateEngine.count(gates, Gate.Verdict.WARN);
        int block = GateEngine.count(gates, Gate.Verdict.BLOCK);
        int unknown = GateEngine.count(gates, Gate.Verdict.UNKNOWN);
        TextView counts = text(pass + " pass   " + warn + " warn   " + block + " block   "
                + unknown + " unknown", 13, MUTED, Typeface.NORMAL);
        counts.setPadding(0, dp(4), 0, dp(6));
        box.addView(counts);

        TextView why = text(explain(verdict), 13, TEXT, Typeface.NORMAL);
        box.addView(why);
        content.addView(box);
    }

    private String explain(String verdict) {
        if ("NOT PORTABLE".equals(verdict)) {
            return "At least one blocking gate failed. The OneOS runtime cannot start "
                    + "on this device as it is configured today.";
        }
        if ("CONDITIONAL".equals(verdict)) {
            return "No blocking gate failed, but some checks warned or could not be "
                    + "read. Read those rows before trusting the result.";
        }
        return "Every gate passed on this device. That is a statement about the gates, "
                + "not a promise that a guest system boots.";
    }

    private void addDeviceCard() {
        LinearLayout box = card(CARD);
        box.addView(sectionTitle("Device"));
        row(box, "Model", facts.model);
        row(box, "Codename", facts.device);
        row(box, "Android", facts.release + "  (API " + facts.sdk + ")");
        row(box, "One UI", facts.oneUi.isEmpty() ? "(unset)" : facts.oneUi);
        row(box, "SoC", (facts.socManufacturer + " " + facts.socModel).trim().isEmpty()
                ? (facts.boardPlatform.isEmpty() ? "unknown" : facts.boardPlatform)
                : (facts.socManufacturer + " " + facts.socModel).trim());
        row(box, "ABI list", facts.abilist.isEmpty() ? "unknown" : facts.abilist);
        row(box, "ABI list 64", facts.abilist64.isEmpty() ? "(empty - 32-bit userspace)" : facts.abilist64);
        row(box, "RAM", facts.totalMemBytes > 0
                ? String.format(java.util.Locale.US, "%.1f GB total, %.1f GB available",
                facts.totalMemBytes / 1073741824.0, facts.availMemBytes / 1073741824.0)
                : "unknown");
        row(box, "Storage", facts.dataTotalBytes > 0
                ? String.format(java.util.Locale.US, "%.1f GB free of %.1f GB",
                facts.dataFreeBytes / 1073741824.0, facts.dataTotalBytes / 1073741824.0)
                : "unknown");
        content.addView(box);
    }

    private void addGateCards() {
        LinearLayout box = card(CARD);
        box.addView(sectionTitle("Compatibility gates"));
        for (Gate g : gates) {
            LinearLayout rowBox = new LinearLayout(this);
            rowBox.setOrientation(LinearLayout.HORIZONTAL);
            rowBox.setPadding(0, dp(8), 0, dp(8));

            TextView badge = text(g.verdict.label, 11, colorFor(g.verdict), Typeface.BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setBackgroundColor(0x22FFFFFF);
            badge.setPadding(dp(6), dp(3), dp(6), dp(3));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.rightMargin = dp(10);
            bp.topMargin = dp(2);
            rowBox.addView(badge, bp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text(g.area, 14, TEXT, Typeface.BOLD));
            TextView req = text(g.requirement, 12, MUTED, Typeface.NORMAL);
            req.setPadding(0, dp(2), 0, 0);
            col.addView(req);
            TextView det = text(g.detail + "  [" + g.value + "]", 12,
                    colorFor(g.verdict), Typeface.NORMAL);
            det.setPadding(0, dp(3), 0, 0);
            col.addView(det);
            rowBox.addView(col, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            box.addView(rowBox);
            View divider = new View(this);
            divider.setBackgroundColor(0x14FFFFFF);
            box.addView(divider, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        }
        content.addView(box);
    }

    private void addActions() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(4));

        Button again = new Button(this);
        again.setText("Run checks again");
        again.setOnClickListener(v -> runChecks());
        box.addView(again);

        Button export = new Button(this);
        export.setText("Export report");
        export.setOnClickListener(v -> exportReport());
        box.addView(export);

        Button share = new Button(this);
        share.setText("Share report as text");
        share.setOnClickListener(v -> shareReport());
        box.addView(share);

        TextView hint = text("Reports are written to: " + ReportWriter.storageDir(this),
                11, MUTED, Typeface.NORMAL);
        hint.setPadding(0, dp(6), 0, 0);
        box.addView(hint);
        content.addView(box);
    }

    private void addFooter() {
        TextView f = text("Read-only: this app sets no property, mounts nothing, starts no "
                + "service and requests no root. Some facts are hidden from unprivileged apps, "
                + "so 'not visible' means exactly that.", 11, MUTED, Typeface.NORMAL);
        f.setPadding(0, dp(10), 0, dp(20));
        content.addView(f);
    }

    private void exportReport() {
        try {
            File out = ReportWriter.write(this, report);
            Toast.makeText(this, "Saved " + out.getName(), Toast.LENGTH_LONG).show();
            TextView t = text("Saved to " + out.getAbsolutePath(), 12, PASS, Typeface.NORMAL);
            t.setPadding(0, dp(8), 0, 0);
            content.addView(t);
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void shareReport() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "OneOS J8 Diagnostic report");
        i.putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(i, "Share report"));
    }

    // ---------------------------------------------------------------- views

    private TextView text(String s, int sp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", style));
        return t;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 12, ACCENT, Typeface.BOLD);
        t.setAllCaps(true);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    private void row(LinearLayout parent, String key, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(3), 0, dp(3));
        TextView k = text(key, 12, MUTED, Typeface.NORMAL);
        k.setWidth(dp(110));
        r.addView(k);
        TextView v = text(value, 12, TEXT, Typeface.NORMAL);
        r.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
    }

    private LinearLayout card(int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(color);
        int p = dp(14);
        box.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        return box;
    }

    private int colorFor(Gate.Verdict v) {
        if (v == Gate.Verdict.PASS) {
            return PASS;
        }
        if (v == Gate.Verdict.WARN) {
            return WARN;
        }
        if (v == Gate.Verdict.BLOCK) {
            return BLOCK;
        }
        return UNKNOWN;
    }

    private int colorForVerdict(String verdict) {
        if ("NOT PORTABLE".equals(verdict)) {
            return BLOCK;
        }
        if ("CONDITIONAL".equals(verdict)) {
            return WARN;
        }
        return PASS;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }
}
