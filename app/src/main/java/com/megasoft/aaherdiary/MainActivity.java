package com.megasoft.aaherdiary;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_SPEECH = 101;

    private DbHelper db;
    private SharedPreferences prefs;

    private EditText etDesc, etAmount, etSearch;
    private TextView tvTotal, tvChecked, tvCount, tvHeard;
    private CheckBox cbAutoSave;
    private Button btnLang;
    private RadioGroup rgFilter;

    private final List<Entry> shown = new ArrayList<>();
    private EntryAdapter adapter;

    private String lang = "hi-IN";
    private final NumberFormat money = NumberFormat.getNumberInstance(new Locale("en", "IN"));
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        db = new DbHelper(this);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        money.setMaximumFractionDigits(2);

        etDesc = findViewById(R.id.etDesc);
        etAmount = findViewById(R.id.etAmount);
        etSearch = findViewById(R.id.etSearch);
        tvTotal = findViewById(R.id.tvTotal);
        tvChecked = findViewById(R.id.tvChecked);
        tvCount = findViewById(R.id.tvCount);
        tvHeard = findViewById(R.id.tvHeard);
        cbAutoSave = findViewById(R.id.cbAutoSave);
        btnLang = findViewById(R.id.btnLang);
        rgFilter = findViewById(R.id.rgFilter);
        ListView list = findViewById(R.id.list);

        lang = prefs.getString("lang", "hi-IN");
        cbAutoSave.setChecked(prefs.getBoolean("autosave", true));
        updateLangButton();

        adapter = new EntryAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showEditDialog(shown.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            confirmDelete(shown.get(pos));
            return true;
        });

        findViewById(R.id.btnSpeak).setOnClickListener(v -> startVoice());
        findViewById(R.id.btnSave).setOnClickListener(v -> saveFromForm());
        findViewById(R.id.btnShare).setOnClickListener(v -> shareAll());
        findViewById(R.id.btnCsv).setOnClickListener(v -> downloadCsv());

        btnLang.setOnClickListener(v -> {
            lang = lang.startsWith("hi") ? "mr-IN" : lang.startsWith("mr") ? "en-IN" : "hi-IN";
            prefs.edit().putString("lang", lang).apply();
            updateLangButton();
        });
        cbAutoSave.setOnCheckedChangeListener((b, on) ->
                prefs.edit().putBoolean("autosave", on).apply());

        rgFilter.setOnCheckedChangeListener((g, id) -> refresh());
        etSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { refresh(); }
        });

        refresh();
    }

    private void updateLangButton() {
        btnLang.setText(lang.startsWith("hi") ? "हिंदी" : lang.startsWith("mr") ? "मराठी" : "English");
    }

    // ---------------- Voice ----------------

    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलें: विवरण + रकम");
        try {
            startActivityForResult(i, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            toast("वॉइस टाइपिंग नहीं मिली। Google ऐप इंस्टॉल/चालू करें।");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SPEECH || resultCode != RESULT_OK || data == null) return;
        ArrayList<String> res = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (res == null || res.isEmpty()) return;

        String heard = res.get(0);
        tvHeard.setText("सुना: \"" + heard + "\"");

        VoiceParser.Result r = VoiceParser.parse(heard);
        if (!r.description.isEmpty()) etDesc.setText(r.description);
        if (r.amount != null) etAmount.setText(plain(r.amount));

        if (cbAutoSave.isChecked() && !r.description.isEmpty() && r.amount != null) {
            saveFromForm();
        } else if (r.amount == null) {
            toast("रकम सुनाई नहीं दी – लिखें और सेव दबाएँ");
            etAmount.requestFocus();
        }
    }

    // ---------------- Save / edit ----------------

    private void saveFromForm() {
        String desc = etDesc.getText().toString().trim();
        Double amount = parseAmount(etAmount.getText().toString());
        if (desc.isEmpty()) {
            etDesc.setError("विवरण लिखें");
            return;
        }
        if (amount == null) {
            etAmount.setError("रकम लिखें");
            return;
        }
        db.insert(desc, "", amount);
        etDesc.setText("");
        etAmount.setText("");
        toast("सेव हुआ: " + desc + " – ₹" + money.format(amount));
        refresh();
    }

    private void showEditDialog(Entry e) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, dp(8), pad, 0);

        EditText n = new EditText(this);
        n.setHint("विवरण");
        n.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        n.setText(e.name);
        EditText a = new EditText(this);
        a.setHint("रकम ₹");
        a.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        a.setText(plain(e.amount));
        CheckBox chk = new CheckBox(this);
        chk.setText("पैसा मिला ✓");
        chk.setChecked(e.checked);

        box.addView(n);
        box.addView(a);
        box.addView(chk);

        new AlertDialog.Builder(this)
                .setTitle("बदलें")
                .setView(box)
                .setPositiveButton("सेव", (d, w) -> {
                    String nm = n.getText().toString().trim();
                    Double amt = parseAmount(a.getText().toString());
                    if (nm.isEmpty() || amt == null) {
                        toast("विवरण और रकम ज़रूरी है");
                        return;
                    }
                    db.update(e.id, nm, "", amt);
                    db.setChecked(e.id, chk.isChecked());
                    refresh();
                })
                .setNeutralButton("हटाएँ", (d, w) -> confirmDelete(e))
                .setNegativeButton("रद्द", null)
                .show();
    }

    private void confirmDelete(Entry e) {
        new AlertDialog.Builder(this)
                .setTitle("हटाएँ?")
                .setMessage(e.name + " – ₹" + money.format(e.amount))
                .setPositiveButton("हटाएँ", (d, w) -> {
                    db.delete(e.id);
                    refresh();
                })
                .setNegativeButton("रद्द", null)
                .show();
    }

    // ---------------- List + totals ----------------

    private void refresh() {
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        int f = rgFilter.getCheckedRadioButtonId();

        shown.clear();
        double total = 0, checked = 0, listSum = 0;
        int all = 0;
        for (Entry e : db.all()) {
            all++;
            total += e.amount;                       // always ALL entries
            if (e.checked) checked += e.amount;
            if (f == R.id.rbChecked && !e.checked) continue;
            if (!q.isEmpty()
                    && !e.name.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown.add(e);
            listSum += e.amount;
        }
        tvTotal.setText("कुल (सभी): ₹" + money.format(total));
        tvChecked.setText("मिला ✓: ₹" + money.format(checked));
        boolean filtered = shown.size() != all;
        tvCount.setText(filtered
                ? shown.size() + " एंट्री • ₹" + money.format(listSum)
                : all + " एंट्री");
        adapter.notifyDataSetChanged();
    }

    private final class EntryAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return shown.get(p).id; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                h = new Holder();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(6), dp(8), dp(12), dp(8));
                row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);

                h.check = new CheckBox(MainActivity.this);
                h.check.setFocusable(false);
                row.addView(h.check);

                LinearLayout mid = new LinearLayout(MainActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(4), 0, dp(4), 0);
                h.name = new TextView(MainActivity.this);
                h.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                h.name.setTypeface(Typeface.DEFAULT_BOLD);
                h.name.setTextColor(Color.parseColor("#222222"));
                h.sub = new TextView(MainActivity.this);
                h.sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                h.sub.setTextColor(Color.parseColor("#777777"));
                mid.addView(h.name);
                mid.addView(h.sub);
                row.addView(mid, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                h.amount = new TextView(MainActivity.this);
                h.amount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                h.amount.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(h.amount);

                h.edit = new TextView(MainActivity.this);
                h.edit.setText("✏");
                h.edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                h.edit.setPadding(dp(14), dp(4), dp(4), dp(4));
                row.addView(h.edit);

                row.setTag(h);
                convert = row;
            } else {
                h = (Holder) convert.getTag();
            }

            Entry e = shown.get(pos);
            h.check.setOnCheckedChangeListener(null);
            h.check.setChecked(e.checked);
            h.check.setOnClickListener(v -> {
                db.setChecked(e.id, ((CheckBox) v).isChecked());
                refresh();
            });

            h.edit.setOnClickListener(v -> showEditDialog(e));
            h.name.setText(e.name);
            h.sub.setText(dateFmt.format(new Date(e.created)));
            h.amount.setText("₹" + money.format(e.amount));

            if (e.checked) {
                h.amount.setTextColor(Color.parseColor("#1B8A5A"));
                h.name.setPaintFlags(h.name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                convert.setBackgroundColor(Color.parseColor("#EEF9F2"));
            } else {
                h.amount.setTextColor(Color.parseColor("#C0392B"));
                h.name.setPaintFlags(h.name.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
                convert.setBackgroundColor(Color.WHITE);
            }
            return convert;
        }
    }

    private static final class Holder {
        CheckBox check;
        TextView name, sub, amount, edit;
    }

    // ---------------- Share / backup ----------------

    private void shareAll() {
        List<Entry> all = db.all();
        StringBuilder sb = new StringBuilder("📒 आहेर डायरी\n\n");
        double total = 0, checked = 0;
        int n = 1;
        for (int i = all.size() - 1; i >= 0; i--) {
            Entry e = all.get(i);
            sb.append(n++).append(". ").append(e.name).append(" – ₹").append(money.format(e.amount))
              .append(e.checked ? " ✓" : "").append('\n');
            total += e.amount;
            if (e.checked) checked += e.amount;
        }
        sb.append("\nकुल: ₹").append(money.format(total));
        sb.append("\nमिला ✓: ₹").append(money.format(checked));
        sb.append("\n\n— Megasoft Bhusawal");

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(send, "शेयर करें"));
    }

    /** Saves a fresh CSV (all entries, latest data) to Downloads and offers to share it. */
    private void downloadCsv() {
        List<Entry> all = db.all();
        StringBuilder sb = new StringBuilder("\uFEFFNo,Description,Amount,Received,Date\n");
        double total = 0, checked = 0;
        int n = 1;
        for (int i = all.size() - 1; i >= 0; i--) {
            Entry e = all.get(i);
            sb.append(n++).append(',')
              .append(csv(e.name)).append(',')
              .append(plain(e.amount)).append(',')
              .append(e.checked ? "Yes" : "No").append(',')
              .append(csv(dateFmt.format(new Date(e.created)))).append('\n');
            total += e.amount;
            if (e.checked) checked += e.amount;
        }
        sb.append("\n,Total (कुल),").append(plain(total)).append('\n');
        sb.append(",Received (मिला),").append(plain(checked)).append('\n');
        sb.append("\n,Aaher Diary – Megasoft Bhusawal\n");

        String fileName = "AaherDiary_" + new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ENGLISH)
                .format(new Date()) + ".csv";
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IllegalStateException("no uri");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(bytes);
                }
                final Uri saved = uri;
                new AlertDialog.Builder(this)
                        .setTitle("✅ CSV सेव हुआ")
                        .setMessage("फ़ाइल: " + fileName + "\n\nजगह: Files ऐप → Downloads\n\n"
                                + all.size() + " एंट्री\nकुल: ₹" + money.format(total)
                                + "\nमिला ✓: ₹" + money.format(checked))
                        .setPositiveButton("शेयर", (d, w) -> {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("text/csv");
                            send.putExtra(Intent.EXTRA_STREAM, saved);
                            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(send, "CSV शेयर करें"));
                        })
                        .setNeutralButton("खोलें", (d, w) -> {
                            Intent view = new Intent(Intent.ACTION_VIEW);
                            view.setDataAndType(saved, "text/csv");
                            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try {
                                startActivity(view);
                            } catch (ActivityNotFoundException ex) {
                                view.setDataAndType(saved, "text/plain");
                                try { startActivity(view); }
                                catch (ActivityNotFoundException ex2) { toast("CSV खोलने वाला ऐप नहीं मिला – Excel/Sheets इंस्टॉल करें"); }
                            }
                        })
                        .setNegativeButton("ठीक", null)
                        .show();
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                File f = new File(dir, fileName);
                try (OutputStream os = new FileOutputStream(f)) {
                    os.write(bytes);
                }
                toast("सेव: " + f.getAbsolutePath());
            }
        } catch (Exception ex) {
            toast("CSV सेव नहीं हुआ: " + ex.getMessage());
        }
    }

    // ---------------- helpers ----------------

    private static String csv(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    private static Double parseAmount(String s) {
        try {
            String clean = s.replace(",", "").replace("₹", "").trim();
            if (clean.isEmpty()) return null;
            return Double.parseDouble(clean);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String plain(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
