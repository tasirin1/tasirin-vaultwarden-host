package com.tasirin.vaultwardenhost;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class LogActivity extends Activity {

    private static final int REQ_WRITE = 1002;

    private static final String STATE_SIMPAN_ULANG_IZIN = "simpan_ulang_izin";
    private boolean simpanUlangSetelahIzin = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView logView;
    private ScrollView logScroll;
    private TextView logCount;
    private String logSearch = "";
    private boolean logAutoScroll = false;
    private boolean dialogCrashTampil = false;
    private long cariDibangunTerakhirMs = 0;
    private String cariTerakhirDibangun = null;

    private final Runnable logTick = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed() || isFinishing()) {
                return;
            }
            if (!logMasihBolehTampil()) {
                finish();
                return;
            }
            refreshLog();
            ui.postDelayed(this, 1500);
        }
    };

    private boolean logMasihBolehTampil() {
        try {
            android.content.SharedPreferences sp =
                    getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            return logBolehTampil(
                    TgBackup.amanBoolean(sp, PinGate.KEY_PIN_ON, false),
                    PinGate.dalamGraceBersama());
        } catch (Exception e) {
            return false;
        }
    }

    private final Runnable refreshCari = new Runnable() {
        @Override
        public void run() {

            if (isDestroyed() || isFinishing()) {
                return;
            }
            refreshLog();
        }
    };

    private final java.util.concurrent.atomic.AtomicBoolean redaksiJalan =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private String lastLogKey = null;
    private int lastLogLen = 0;
    private String teksTampilTerakhir = null;
    private int barisTampilTerakhir = 0;
    private long lastLogVer = -1;
    private int lineCount = 0;

    private int warnaSorotCari = 0xFFFFE082;
    private int warnaGalat = 0xFFFF0000;

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            simpanUlangSetelahIzin = savedInstanceState.getBoolean(
                    STATE_SIMPAN_ULANG_IZIN, false);
        }

        bersihkanClipBasiJikaAda();
        // Audit 2783: daftarkan nilai rahasia tersimpan agar
        // penyamaran berbasis nilai aktif di layar log ini.
        catatNilaiRahasiaDariPrefs(
                getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
        setContentView(R.layout.activity_log);

        logView = findViewById(R.id.log);
        logScroll = findViewById(R.id.logScroll);
        logCount = findViewById(R.id.logCount);
        EditText searchInput = findViewById(R.id.logSearch);
        CheckBox autoScrollCheck = findViewById(R.id.logAutoScroll);
        Button backBtn = findViewById(R.id.logBack);
        Button saveBtn = findViewById(R.id.logSave);
        Button shareBtn = findViewById(R.id.logShare);
        Button copyBtn = findViewById(R.id.logCopy);
        Button clearBtn = findViewById(R.id.logClear);
        Button crashBtn = findViewById(R.id.logCrash);

        warnaSorotCari = warnaTema(R.color.search_highlight);
        warnaGalat = warnaTema(R.color.log_error);

        autoScrollCheck.setChecked(logAutoScroll);
        autoScrollCheck.setOnCheckedChangeListener((b, checked) -> logAutoScroll = checked);
        backBtn.setOnClickListener(v -> finish());
        saveBtn.setOnClickListener(v -> exportLogTxt());
        shareBtn.setOnClickListener(v -> shareLog());
        copyBtn.setOnClickListener(v -> copyLog());
        crashBtn.setOnClickListener(v -> showCrashDialog());
        clearBtn.setOnClickListener(v -> {
            // Audit 3752: Clear dicek ulang terhadap
            // Audit 3752: grace PIN saat ditekan, sama
            // Audit 3752: seperti salin/bagikan/ekspor -
            // Audit 3752: dulu satu-satunya aksi log
            // Audit 3752: tanpa cek sehingga tetap
            // Audit 3752: menghapus dalam jendela tick.
            if (!aksiLogMasihBoleh()) {
                return;
            }
            ServerService.clearLog();
            lastLogKey = null;
            lastLogVer = -1;
            refreshLog();
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                logSearch = s == null ? "" : s.toString();
                if (logSearch.length() > 64) {
                    logSearch = logSearch.substring(0, 64);
                }
                ui.removeCallbacks(refreshCari);
                ui.postDelayed(refreshCari, 300);
            }
        });

        refreshLog();
        ui.postDelayed(logTick, 1500);
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!logMasihBolehTampil()) {
            finish();
            return;
        }
        refreshLog();
        tampilBagikanTertunda();
        ui.removeCallbacks(logTick);
        ui.postDelayed(logTick, 1500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(logTick);
        ui.removeCallbacks(refreshCari);
    }

    @Override
    protected void onDestroy() {
        DialogAman.tutup(this);
        if (isFinishing()) {
            synchronized (KUNCI_BAGIKAN) {
                bagikanTertunda = null;
            }
        }
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
    }

    private void refreshLog() {

        long ver = ServerService.logVersion();
        int len = ServerService.logLength();
        if (len < lastLogLen || ver < lastLogVer) {

            lastLogLen = 0;
            lastLogVer = ver;
        }

        String key = ver + "\u0000" + len + "\u0000" + logSearch;
        if (key.equals(lastLogKey)) {
            return;
        }

        boolean cariAktif = logSearch != null && !logSearch.isEmpty();
        if (!cariAktif) {
            cariTerakhirDibangun = null;
        } else if (logSearch.equals(cariTerakhirDibangun)
                && android.os.SystemClock.elapsedRealtime() - cariDibangunTerakhirMs
                        < 1500) {
            return;
        }

        if (!redaksiJalan.compareAndSet(false, true)) {
            lastLogKey = null;
            return;
        }
        lastLogKey = key;
        lastLogVer = ver;
        lastLogLen = len;
        if (cariAktif) {
            cariTerakhirDibangun = logSearch;
            cariDibangunTerakhirMs = android.os.SystemClock.elapsedRealtime();
        }
        final String kunci = key;
        final String cari = logSearch;
        final boolean ikutBawah = logAutoScroll;
        final int prevScroll = logScroll.getScrollY();

        boolean masuk = Util.jalankanBg(() -> {
            try {
                final String text;
                synchronized (ServerService.logBuffer) {
                    int n = ServerService.logBuffer.length();
                    int dari = n > BATAS_TAMPIL_LOG + 512
                            ? n - (BATAS_TAMPIL_LOG + 512) : 0;
                    text = ServerService.logBuffer.substring(dari);
                }

                String tampil = text.length() > BATAS_TAMPIL_LOG
                        ? potongEkorBaris(text, BATAS_TAMPIL_LOG) : text;

                int hitung = hitungBaris(tampil);

                final int baris = hitung;
                final boolean bisaDelta = (cari == null || cari.isEmpty())
                        && teksTampilTerakhir != null
                        && teksTampilTerakhir.endsWith("\n")
                        && tampil.length() > teksTampilTerakhir.length()
                        && tampil.startsWith(teksTampilTerakhir);
                // Redaksi teks-penuh hanya dihitung bila benar-benar dipakai
                // (mode non-delta); pada mode delta hasilnya dibuang (Audit 773).
                String tampilAman = bisaDelta ? null
                        : (butuhSamaran(tampil) ? samarkanLog(tampil) : tampil);
                final CharSequence sorot = bisaDelta
                        ? null : highlightLog(tampilAman, cari);
                final String deltaMentah = bisaDelta
                        ? tampil.substring(teksTampilTerakhir.length()) : null;
                // Audit 3751: delta disamar bersama ekor
                // Audit 3751: konteks teks sebelumnya - kunci
                // Audit 3751: di baris sebelumnya dan nilai di
                // Audit 3751: delta dulu tampil mentah.
                final CharSequence sorotDelta = bisaDelta
                        ? highlightLog(samarkanDeltaLog(
                                teksTampilTerakhir, deltaMentah), cari)
                        : null;
                final int barisTotal = bisaDelta
                        ? barisTampilTerakhir + hitungBaris(deltaMentah) : hitung;
                ui.post(() -> {
                    try {

                        if (!kunci.equals(lastLogKey)) {
                            return;
                        }
                        if (isDestroyed() || isFinishing()) {
                            return;
                        }
                        // Audit 3623: grace bisa kedaluwarsa
                        // selagi refresh terantre - cek ulang
                        // sebelum menampilkan.
                        if (!logMasihBolehTampil()) {
                            finish();
                            return;
                        }
                        lineCount = barisTotal;
                        logCount.setText(getString(R.string.log_lines, lineCount));
                        if (bisaDelta) {
                            logView.append(sorotDelta);
                        } else {
                            logView.setText(sorot);
                        }
                        teksTampilTerakhir = tampil;
                        barisTampilTerakhir = barisTotal;
                        if (ikutBawah) {
                            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
                        } else {
                            logScroll.post(() -> {
                                View child = logScroll.getChildAt(0);
                                int max = (child == null ? 0 : child.getHeight())
                                        - logScroll.getHeight();
                                logScroll.scrollTo(0, Math.max(0, Math.min(prevScroll, max)));
                            });
                        }
                    } finally {
                        redaksiJalan.set(false);
                    }
                });
            } catch (Throwable e) {
                // Audit 3544: Error/OOM ikut mereset bendera
                // redaksi, bukan hanya Exception.
                redaksiJalan.set(false);
                lastLogKey = null;
            }
        });
        if (!masuk) {

            redaksiJalan.set(false);
            lastLogKey = null;
            cariTerakhirDibangun = null;
            cariDibangunTerakhirMs = 0;
        }
    }

    @SuppressWarnings("deprecation")
    private int warnaTema(int id) {
        return getResources().getColor(id);
    }

    private CharSequence highlightLog(String text, String q) {

        if (text.length() > 150_000) {
            return text;
        }
        boolean adaQ = q != null && !q.isEmpty();

        boolean qAscii = adaQ && asciiSemua(q);
        if (adaQ && !qAscii) {
            return highlightLambat(text, q);
        }
        SpannableStringBuilder sb = null;
        int qlen = adaQ ? q.length() : 0;
        int lineStart = 0;
        int total = text.length();
        while (lineStart <= total) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = total;
            }
            boolean galat = false;
            if (adaQ) {
                int j = lineStart;
                while (j + qlen <= lineEnd) {
                    if (cocokAsciiRentang(text, j, q)) {
                        if (sb == null) {
                            sb = new SpannableStringBuilder(text);
                        }
                        sb.setSpan(new BackgroundColorSpan(warnaSorotCari),
                                j, j + qlen,
                                SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
                        // Audit 3155: lompatan j += qlen dulu
                        // melewati cek awalGalatAt di dalam span
                        // cocok - kata galat yang mulai di dalam
                        // span (mis. cari "ER" di baris "ERROR")
                        // tak terdeteksi dan pemindai ekor mulai
                        // dari j akhir juga tak menjangkaunya.
                        if (!galat && galatDalamSpan(text, j, j + qlen, lineEnd)) {
                            galat = true;
                        }
                        j += qlen;
                        continue;
                    }
                    if (!galat && awalGalatAt(text, j, lineEnd)) {
                        galat = true;
                    }
                    j++;
                }

                if (!galat) {
                    galat = pindaiGalatBaris(text, Math.max(j, lineStart), lineEnd);
                }
            } else {
                galat = pindaiGalatBaris(text, lineStart, lineEnd);
            }
            if (galat) {
                if (sb == null) {
                    sb = new SpannableStringBuilder(text);
                }
                sb.setSpan(new ForegroundColorSpan(warnaGalat),
                        lineStart, lineEnd,
                        SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (lineEnd == total) {
                break;
            }
            lineStart = lineEnd + 1;
        }
        return sb != null ? sb : text;
    }

    // Audit 3155: kata galat yang mulai di dalam span
    // cocok query - dipakai pemindai cepat highlightLog
    // agar lompatan span tak menyembunyikannya.
    // Visibilitas paket agar teruji (pola Audit 2939).
    static boolean galatDalamSpan(String text, int s, int e, int batas) {
        for (int k = s; k < e; k++) {
            if (awalGalatAt(text, k, batas)) {
                return true;
            }
        }
        return false;
    }

    // Audit 2939: visibilitas paket agar teruji -
    // daftar kata galatnya dulu tak terjaga uji.
    static boolean pindaiGalatBaris(String text, int s, int e) {
        for (int j = s; j < e; j++) {
            if (awalGalatAt(text, j, e)) {
                return true;
            }
        }
        return false;
    }

    static boolean awalGalatAt(String text, int pos, int e) {
        char c = text.charAt(pos);
        if (c >= 'a' && c <= 'z') {
            c = (char) (c - 32);
        }
        if (c == 'G') {
            return cocokAsciiRentangKata(text, pos, e, "GAGAL");
        }
        if (c == 'E') {
            return cocokAsciiRentangKata(text, pos, e, "ERROR");
        }
        if (c == 'F') {
            return cocokAsciiRentangKata(text, pos, e, "FAILED");
        }
        return false;
    }

    private static boolean cocokAsciiRentangKata(String text, int pos, int e, String kata) {
        int m = kata.length();
        if (pos + m > e) {
            return false;
        }
        for (int j = 0; j < m; j++) {
            if (!Util.samaHurufAscii(text.charAt(pos + j), kata.charAt(j))) {
                return false;
            }
        }
        return true;
    }

    private static boolean cocokAsciiRentang(String text, int pos, String kunci) {
        return Util.cocokAsciiPada(text, pos, kunci);
    }

    private static boolean asciiSemua(String k) {
        for (int i = 0; i < k.length(); i++) {
            if (k.charAt(i) >= 128) {
                return false;
            }
        }
        return true;
    }

    private CharSequence highlightLambat(String text, String q) {
        SpannableStringBuilder sb = null;
        int from = 0;
        while (from + q.length() <= text.length()) {
            int idx = rangeIndexOf(text, q, from, text.length());
            if (idx < 0) {
                break;
            }
            if (sb == null) {
                sb = new SpannableStringBuilder(text);
            }
            sb.setSpan(new BackgroundColorSpan(warnaSorotCari),
                    idx, idx + q.length(),
                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
            from = idx + q.length();
        }
        int lineStart = 0;
        int total = text.length();
        while (lineStart <= total) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = total;
            }
            if (pindaiGalatBaris(text, lineStart, lineEnd)) {
                if (sb == null) {
                    sb = new SpannableStringBuilder(text);
                }
                sb.setSpan(new ForegroundColorSpan(warnaGalat),
                        lineStart, lineEnd,
                        SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (lineEnd == total) {
                break;
            }
            lineStart = lineEnd + 1;
        }
        return sb != null ? sb : text;
    }

    private static int rangeIndexOf(String text, String keyword, int from, int end) {
        int max = end - keyword.length();
        boolean ascii = true;
        for (int k = 0; k < keyword.length(); k++) {
            if (keyword.charAt(k) >= 128) {
                ascii = false;
                break;
            }
        }
        for (int i = Math.max(from, 0); i <= max; i++) {
            boolean cocok;
            if (ascii) {
                int j = 0;
                while (j < keyword.length()
                        && Util.samaHurufAscii(text.charAt(i + j), keyword.charAt(j))) {
                    j++;
                }
                cocok = j >= keyword.length();
            } else {
                cocok = text.regionMatches(true, i, keyword, 0, keyword.length());
            }
            if (cocok) {
                return i;
            }
        }
        return -1;
    }

    // Audit 3544: galat utas latar (termasuk Error/OOM) dulu
    // meninggalkan bendera dialog crash/redaksi macet permanen
    // karena reset hanya di jalur Exception. Pembungkus ini
    // menjamin reset di semua jalan keluar.
    static void jalankanDenganResetBendera(Runnable tugas, Runnable reset) {
        try {
            tugas.run();
        } catch (Throwable t) {
            reset.run();
            if (t instanceof Error) {
                throw (Error) t;
            }
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
        }
    }

    private void showCrashDialog() {
        if (dialogCrashTampil) {
            return;
        }
        dialogCrashTampil = true;
        boolean masuk = Util.jalankanBg(() ->
                jalankanDenganResetBendera(() -> {
                    String mentahCrash = ServerService.crashLogText(LogActivity.this);
                    final String crash = butuhSamaran(mentahCrash) ? samarkanLog(mentahCrash) : mentahCrash;
                    ui.post(() -> jalankanDenganResetBendera(() -> {
                        if (isFinishing() || isDestroyed()
                                // Audit 3623: dialog crash tak
                                // tampil sesudah grace kedaluwarsa.
                                || !logMasihBolehTampil()) {
                            dialogCrashTampil = false;
                            return;
                        }
                        if (crash == null || crash.trim().isEmpty()) {
                            dialogCrashTampil = false;
                            toast(getString(R.string.log_crash_belum_ada));
                            return;
                        }
                        tampilDialogCrash(crash);
                    }, () -> dialogCrashTampil = false));
                }, () -> dialogCrashTampil = false));
        if (!masuk) {
            dialogCrashTampil = false;
            toast(getString(R.string.antrean_penuh));
        }
    }

    private void tampilDialogCrash(final String crash) {
        float d = getResources().getDisplayMetrics().density;
        TextView tv = new TextView(this);
        tv.setText(crash);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        int pad = (int) (12 * d);
        tv.setPadding(pad, pad, pad, pad);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.log_crash_judul)
                .setView(sv)
                .setPositiveButton(R.string.copy, (dlg, w) -> {
                    // Audit 3623: salin crash dicek ulang
                    // terhadap grace saat tombol ditekan.
                    if (!aksiLogMasihBoleh()) {
                        return;
                    }
                    salinClipboardBersihOtomatis("vaultwarden-crash", crash);
                    toast(getString(R.string.log_crash_disalin));
                })
                .setNegativeButton(getString(R.string.close), null)
                .create();
        dialog.setOnDismissListener(dlg -> dialogCrashTampil = false);
        AlertDialog tampil = DialogAman.tampil(this, dialog);
        if (tampil == null || !tampil.isShowing()) {
            dialogCrashTampil = false;
        }
    }

    // Audit 3614: token: nilai dan token = nilai ikut tersamar.
    private static final java.util.regex.Pattern POLA_TOKEN_URL =
            java.util.regex.Pattern.compile("(?i)(\\btoken\\s*[:=]\\s*)(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|(?:(?![&,;][A-Za-z_][A-Za-z0-9_]*\\s*[:=])(?![;,](?:\\s|$))[^\\s\"\'])+)");
    // Audit 3502: nilai JSON sadar escape - kutip ter-escape di
    // dalam nilai dulu mengakhiri pola dan ekor rahasia bocor.
    // Audit 3679: kredensial generik + bin_sha bentuk
    // JSON berkutip/angka ikut pola ini - dulu hanya
    // bentuk kunci=nilai yang tersamar, JSON bocor utuh.
    private static final java.util.regex.Pattern POLA_TOKEN_JSON =
            java.util.regex.Pattern.compile("(?i)(\\\"(?:admin_token|tg_token|tg_chat|tg_pass|pin_hash|alarm_secret|access_token|password|passwd|passphrase|pwd|private_key|cookie|x-api-key|api_key|apikey|api-key|client_secret|secret|token|tg_last_file|bin_sha|DOMAIN)\\\"\\s*:\\s*\\\")(?:\\\\.|[^\\\"\\\\])*\\\"");
    // Audit 3613: kutip tunggal sadar escape seperti
    // kutip ganda - ekor sesudah \' tak lagi bocor.
    private static final java.util.regex.Pattern POLA_TOKEN_JSON_SQ =
            java.util.regex.Pattern.compile("(?i)('(?:admin_token|tg_token|tg_chat|tg_pass|pin_hash|alarm_secret|access_token|password|passwd|passphrase|pwd|private_key|cookie|x-api-key|api_key|apikey|api-key|client_secret|secret|token|tg_last_file|bin_sha|DOMAIN)'\\s*:\\s*')(?:\\\\.|[^'\\\\])*'");
    // Audit 3613: nilai JSON numerik (tg_chat angka).
    private static final java.util.regex.Pattern POLA_TOKEN_JSON_ANGKA =
            java.util.regex.Pattern.compile("(?i)((?:[\"'](?:admin_token|tg_token|tg_chat|tg_pass|pin_hash|alarm_secret|access_token|password|passwd|passphrase|pwd|private_key|cookie|x-api-key|api_key|apikey|api-key|client_secret|secret|token|tg_last_file|bin_sha|DOMAIN)[\"'])\\s*:\\s*)-?\\d+");
    // Audit 3747: nilai berkutip tak tertutup (baris
    // Audit 3747: terpotong di tengah nilai) dulu lolos
    // Audit 3747: utuh karena semua pola berkutip menuntut
    // Audit 3747: kutip penutup. Pola ini hanya cocok bila
    // Audit 3747: kutip tak tertutup sampai akhir baris,
    // Audit 3747: jadi nilai tertutup tak tersentuh dan
    // Audit 3747: baris berikutnya tak ikut tertelan.
    private static final java.util.regex.Pattern POLA_KUTIP_TAK_TERTUTUP =
            java.util.regex.Pattern.compile("(?i)([\"']?\\b(?:admin_token|tg_token|tg_chat|tg_pass|pin_hash|alarm_secret|access_token|password|passwd|passphrase|pwd|private_key|cookie|x-api-key|api_key|apikey|api-key|client_secret|secret|token|tg_last_file|bin_sha|DOMAIN|authorization|chat_id|chatid)[\"']?\\s*[:=]\\s*(?:[A-Za-z][A-Za-z0-9_-]*\\s+)?)(?:\"(?:\\\\.|[^\"\\\\\\n])*(?=\\n|$)|'(?:\\\\.|[^'\\\\\\n])*(?=\\n|$))");
    // Audit 3748: gerbang topengKunci mengenali chatid
    // Audit 3748: tanpa garis bawah, tetapi pola ini dulu
    // Audit 3748: hanya mencocokkan chat_id sehingga
    // Audit 3748: chatid=... lolos; kini kedua ejaan.
    private static final java.util.regex.Pattern POLA_CHAT_ID =
            java.util.regex.Pattern.compile("(?i)(chat_?id\\s*[\"']?\\s*[:=]\\s*[\"']?)[^&\\s,\"'}\\]]+");
    private static final java.util.regex.Pattern POLA_BOT_TOKEN =
            java.util.regex.Pattern.compile("bot\\d+:[A-Za-z0-9_-]{6,}");

    // Audit 3757: id bot 13+ digit dulu lolos - gerbang
    // Audit 3757: adaBentukTokenMentah tanpa batas atas
    // Audit 3757: menyala, tetapi pola ini berhenti di
    // Audit 3757: 12 digit; kini tanpa batas atas,
    // Audit 3757: persis gerbangnya.
    private static final java.util.regex.Pattern POLA_TOKEN_MENTAH =
            java.util.regex.Pattern.compile("(?<!\\w)\\d{6,}:[A-Za-z0-9_-]{10,}");

    // Audit 3458: empat format kunci API modern (Google,
    // OpenAI lawas, npm, GitLab PAT) - dulu lolos
    // samarkanLog telanjang ke log/crashlog; hitungan
    // persis meniru aturan gitleaks. Bentuk pola SAMA
    // maknanya dengan POLA_TOKEN cek-cepat (penjaga
    // batas kata di awalan OpenAI + titik-dua di kelas
    // Google dan GitLab - di shell kedua kelas itu
    // dieja POSIX [[:alnum:]] karena Java tak
    // mengenalnya; baris pola di sini aman lewat
    // tanda kutip penutupnya).
    // Audit 3542: penjaga batas pola lama mengonsumsi aksara
    // batas, jadi kunci sk- kedua yang berdampingan lolos;
    // hitungan persis menyisakan ekor kunci yang lebih panjang;
    // bentuk sk-proj-/sk-ant- tak dikenal. Kini lookbehind
    // (batas tak dikonsumsi), hitungan minimum (ekor ikut
    // tersamar), dan kedua bentuk modern ikut dikenali.
    private static final java.util.regex.Pattern POLA_KUNCI_API =
            java.util.regex.Pattern.compile("AIza[A-Za-z0-9_:-]{35,}|(?<![A-Za-z0-9_])sk-(?:[A-Za-z0-9]{48,}|proj-[A-Za-z0-9_-]{20,}|ant-[A-Za-z0-9_-]{20,})|npm_[A-Za-z0-9]{36,}|glpat-[A-Za-z0-9_:-]{20,}|gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,}");
    private static final java.util.regex.Pattern POLA_BOT_URL =
            java.util.regex.Pattern.compile("(?i)(api\\.telegram\\.org/bot)[A-Za-z0-9_-]+:[A-Za-z0-9_-]{6,}");
    // Audit 3500: POLA_ADMIN_ENV berjalan sebelum
    // POLA_KREDENSIAL_NILAI, jadi konsumsi nilainya wajib sama:
    // berhenti di pemisah &/;/, yang diikuti kunci= berikutnya
    // agar parameter non-rahasia tak tertelan, sedangkan ekor
    // nilai ber-&/;/, tanpa kunci berikutnya tetap tersamar utuh.
    // Audit 3576: nilai berkutip ikut tersamar utuh.
    private static final java.util.regex.Pattern POLA_ADMIN_ENV =
            java.util.regex.Pattern.compile("(?i)(ADMIN_TOKEN\\s*=\\s*)(?:(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|(?:(?![&,;][A-Za-z_][A-Za-z0-9_]*\\s*[:=])\\S)+)");
    // Audit 3541: bentuk Authorization Basic dan Basic/Bearer
    // telanjang dulu tak tersamar, dan kata basic bahkan tak
    // menyalakan butuhSamaran. Bentuk berheader disamar apa pun
    // kredensialnya; bentuk telanjang mensyaratkan token
    // kredensial >= 8 aksara agar kata basic/bearer biasa di
    // kalimat log tak ikut menelan kata berikutnya.
    // Audit 3680: Authorization skema apa pun
    // (Digest/Negotiate/Hawk/DPoP/AWS4-...), nilai
    // mentah tanpa skema, dan bentuk JSON berkutip
    // dulu bocor - pola lama hanya Basic/Bearer/Token
    // berheader tanpa kutip. Skema = satu kata di
    // depan nilai; tanpa spasi sesudah kata pertama,
    // kata itu sendiri nilainya (mentah).
    private static final java.util.regex.Pattern POLA_BEARER =
            java.util.regex.Pattern.compile("(?i)(Authorization[\"']?\\s*[:=]\\s*[\"']?\\s*(?:[A-Za-z][A-Za-z0-9_-]*\\s+)?)(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[^\\s\"',}]+)");
    // Audit 3680: skema berparameter (Digest/AWS4)
    // nilainya daftar kunci=nilai berkoma - disamar
    // utuh sebelum pola utama agar ekor parameter
    // (response/Signature) tak bocor.
    private static final java.util.regex.Pattern POLA_AUTH_PARAM =
            java.util.regex.Pattern.compile("(?i)(Authorization[\"']?\\s*[:=]\\s*[\"']?\\s*(?:Digest|AWS4-HMAC-SHA256)\\s+)[A-Za-z0-9_-]+=(?:\"(?:\\\\.|[^\"\\\\])*\"|[^\\s\"',}]+)(?:,\\s*[A-Za-z0-9_-]+=(?:\"(?:\\\\.|[^\"\\\\])*\"|[^\\s\"',}]+))*");
    private static final java.util.regex.Pattern POLA_BASIC_BEARER_TELANJANG =
            java.util.regex.Pattern.compile("(?i)((?:Basic|Bearer|Digest|Negotiate|Hawk|DPoP)\\s+)(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|[A-Za-z0-9._~+/=-]{8,})");

    // Audit 3500: nilai boleh mengandung &/;/, (token admin sah
    // bisa) - pola lama berhenti di aksara itu dan ekor nilai
    // bocor. Nilai kini dikonsumsi terus kecuali pemisah yang
    // diikuti kunci= berikutnya, agar parameter sesudahnya yang
    // bukan rahasia tak ikut tertelan.
    // Audit 3576: nilai berkutip (kunci="nilai") dulu tak match dan lolos utuh.
    private static final java.util.regex.Pattern POLA_KREDENSIAL_NILAI =
            java.util.regex.Pattern.compile("(?i)((?:tg_token|tg_chat|pin_hash|admin_token|alarm_secret|tg_last_file|bin_sha)\\s*[:=]\\s*)(?:(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|(?:(?![&,;][A-Za-z_][A-Za-z0-9_]*\\s*[:=])[^\\s\"\'])+)");

    // Audit 3614: kredensial generik komponen lain.
    // Audit 3681: nilai tak berkutip boleh mengandung
    // ;/, - pola lama berhenti di aksara itu dan ekor
    // rahasia bocor; kini berhenti hanya di pemisah
    // yang diikuti kunci= berikut atau ;/, + spasi.
    private static final java.util.regex.Pattern POLA_KREDENSIAL_GENERIK =
            java.util.regex.Pattern.compile("(?i)(\\b(?:password|passwd|passphrase|pwd|private_key|x-api-key|api_key|apikey|api-key|secret|client_secret|access_token)\\s*[:=]\\s*)(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|(?:(?![&,;][A-Za-z_][A-Za-z0-9_]*\\s*[:=])(?![;,](?:\\s|$))[^\\s\"\'])+)");

    // Audit 3749: header Cookie/Set-Cookie nilainya
    // Audit 3749: daftar pasangan ber-titik-koma - pola
    // Audit 3749: generik berhenti di pasangan berikutnya
    // Audit 3749: sehingga ekor cookie bocor; header ini
    // Audit 3749: disamar sampai akhir baris.
    private static final java.util.regex.Pattern POLA_COOKIE =
            java.util.regex.Pattern.compile("(?i)(\\b(?:set-)?cookie\\s*[:=]\\s*)[^\\n]+");
    // Audit 3749: blok PEM kunci privat (termasuk yang
    // Audit 3749: terpotong tanpa baris END) disamar utuh.
    private static final java.util.regex.Pattern POLA_PEM_PRIVAT =
            java.util.regex.Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [A-Z0-9 ]*PRIVATE KEY-----|$)");
    private static final java.util.regex.Pattern POLA_IP_PRIVAT =
            java.util.regex.Pattern.compile("\\b(192\\.168\\.\\d{1,3}\\.\\d{1,3}|10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2[0-9]|3[01])\\.\\d{1,3}\\.\\d{1,3})(:\\d+)?\\b");

    private static final java.util.regex.Pattern POLA_EMAIL =
            java.util.regex.Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");

    private static final java.util.regex.Pattern POLA_IP_PUBLIK =
            java.util.regex.Pattern.compile("\\b(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])(?:\\.(?:25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])){3}\\b");

    // Audit 2875: literal IPv6 (penuh, terkompres ::, dan
    // terpetakan IPv4) - penyensoran dulu hanya berpola
    // IPv4 sehingga alamat IPv6 publik lolos mentah ke
    // crash-last.log dan /crashlog. Bentuk terkompres
    // mensyaratkan satu grup >= 2 heksadesimal agar
    // "std::"/jam "12:30:45" tak ikut tersamar.
    // Audit 2935: dua alternatif tambahan menutup
    // bentuk terkompresi bergrup-pertama 1 digit yang
    // berektor IPv4 (1::1.2.3.4, 1::ffff:1.2.3.4) dan
    // tanpa ekor (1::1) - dulu hanya ekor IPv4-nya
    // tersamar atau bocor utuh. Syarat lookahead
    // digit di jajaran alamat menjaga kata berakhiran
    // huruf heksa + "::" (keluarga "std::") tetap
    // aman: alamat sungguhan selalu mengandung digit,
    // kata heksa murni tidak.
    // Audit 2956: penjaga ekor kesepuluh
    // alternatif kini mengizinkan titik yang
    // TIDAK diikuti digit (titik akhir kalimat)
    // - alamat di ujung kalimat dulu lolos
    // utuh; titik yang diikuti digit tetap
    // menolak karena itu kelanjutan ekor IPv4.
    // Audit 2957: alternatif pertama kini
    // menuntut TEPAT 8 grup - bentuk penuh
    // IPv6 yang sah memang 8 grup; token
    // kolon-heksa 4-7 grup tanpa "::"
    // (alamat MAC, fragmen heksa, mirip
    // waktu 4 grup) bukan alamat dan dulu
    // ikut tersamar (info diagnostik hilang).
    private static final java.util.regex.Pattern POLA_IP6 =
            java.util.regex.Pattern.compile(
                    "(?<![0-9A-Za-z:.])(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])[0-9A-Fa-f]{2,4}(?::[0-9A-Fa-f]{0,4})*::[0-9A-Fa-f]{0,4}(?::[0-9A-Fa-f]{0,4})*(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])[0-9A-Fa-f]{0,4}(?::[0-9A-Fa-f]{0,4})*::[0-9A-Fa-f]{2,4}(?::[0-9A-Fa-f]{0,4})*(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])(?:[0-9A-Fa-f]{1,4}:){6}(?:\\d{1,3}\\.){3}\\d{1,3}(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])(?:[0-9A-Fa-f]{0,4}:)*::(?:[0-9A-Fa-f]{1,4}:)*(?:\\d{1,3}\\.){3}\\d{1,3}(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])[0-9A-Fa-f]{2,4}(?::[0-9A-Fa-f]{0,4})*::(?:[0-9A-Fa-f]{1,4}:)*(?:\\d{1,3}\\.){3}\\d{1,3}(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])(?=[0-9A-Fa-f:.]*[0-9])[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4})*::[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4})*(?![0-9A-Za-z:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])(?=[0-9A-Fa-f:.]*[0-9])[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4})*::(?:[0-9A-Fa-f]{1,4}:)*(?:\\d{1,3}\\.){3}\\d{1,3}(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])::(?=[0-9A-Fa-f:.]*[0-9])[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4})*(?![0-9A-Fa-f:])(?!\\.[0-9])"
                    + "|(?<![0-9A-Za-z:.])(?=[0-9A-Fa-f:.]*[0-9])[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{0,4})*::(?![0-9A-Fa-f:])(?!\\.[0-9])");

    // Audit 3576: DOMAIN berkutip ikut tersamar.
    private static final java.util.regex.Pattern POLA_DOMAIN =
            java.util.regex.Pattern.compile("(?i)((?:\\bDOMAIN\\b)\\s*[:=]\\s*)(?:(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|[^\\s&,;\"\']+)");

    // Path absolut di akar penyimpanan Android: folder data kustom,
    // nama berkas backup/ekspor, dan path cache internal adalah
    // metadata tata-letak perangkat yang tak boleh ikut terbagikan
    // (Audit 601).
    private static final java.util.regex.Pattern POLA_URL_DATABASE =
            java.util.regex.Pattern.compile("(?i)((?:postgres|postgresql|mysql|mongodb(?:\\+srv)?|redis|amqp)://)[^\\s]+@");

    // Audit 3750: segmen folder ber-spasi multi-kata
    // Audit 3750: (/sdcard/folder name with spaces/...)
    // Audit 3750: dulu hanya satu kata ber-spasi sebelum
    // Audit 3750: garis miring yang diizinkan sehingga
    // Audit 3750: ekor path bocor. Kata-kata ber-spasi
    // Audit 3750: kini posesif (tanpa backtracking)
    // Audit 3750: dan wajib diakhiri garis miring, jadi
    // Audit 3750: kata kalimat sesudah path tak tertelan.
    private static final java.util.regex.Pattern POLA_PATH_ABSOLUT =
            java.util.regex.Pattern.compile(
                    "(?:/storage|/sdcard|/data|/mnt)/[^\\s\"',;\\]]+(?:(?: [^\\s\"',;\\]/]++)++/[^\\s\"',;\\]]*)*");
    // Audit 3614: path relatif Android/data|media.
    // Audit 3750: ekor ber-spasi multi-kata yang sama.
    private static final java.util.regex.Pattern POLA_PATH_RELATIF =
            java.util.regex.Pattern.compile("(?<![\\w/])(?:Android/data|Android/media)/[^\\s\"',;\\]]+(?:(?: [^\\s\"',;\\]/]++)++/[^\\s\"',;\\]]*)*");

    // Audit 3501: nilai tg_pass boleh mengandung & - pola lama
    // melarang & di nilai sehingga bentuk query tg_pass=...&...
    // tak tersamar sama sekali. Nilai kini berhenti hanya di
    // kunci berikutnya (berpemisah spasi atau &kunci=), baris
    // baru, atau akhir teks.
    // Audit 3576: tg_pass berkutip tersamar utuh.
    private static final java.util.regex.Pattern POLA_SANDI_SPASI =
            java.util.regex.Pattern.compile("(?i)((?:tg_pass)\\s*[:=]\\s*)(?:(?:\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|[^\\n]+?)"
                    // Audit 3615: berhenti juga di kunci apa pun
                    // berikutnya dan pemisah ;/, agar parameter
                    // non-rahasia tak tertelan.
                    // Audit 3681: ;/, tanpa spasi adalah
                    // bagian sandi (ekornya dulu bocor),
                    // ;/, + spasi tetap pemisah parameter.
                    + "(?=\\s+[A-Za-z_][A-Za-z0-9_]*\\s*[:=]|[&;,][A-Za-z_][A-Za-z0-9_]*\\s*[:=]|[;,](?=\\s|$)|\n|$)");

    static boolean logBolehTampil(boolean pinOn, boolean grace) {
        return !pinOn || grace;
    }

    static boolean butuhSamaran(String t) {
        if (t == null || t.isEmpty()) {
            return false;
        }

        if (mengandungNilaiTersimpan(t, nilaiRahasiaAktif)) {
            return true;
        }
        if (pindaiKunciRahasia(t)) {
            return true;
        }
        return t.contains("192.168.") || t.contains("10.")
                || t.contains("172.") || t.contains("127.0.0.1:")
                || adaEmail(t) || adaIpPublik(t) || adaIp6(t) || adaPathAbsolut(t)
                || adaUrlDatabase(t)
                || adaBentukTokenMentah(t) || adaKunciApi(t);
    }

    static boolean pindaiKunciRahasia(String t) {
        int n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32);
            }
            switch (c) {
                case 't':
                    if (cocokKunciAt(t, i, "token") || cocokKunciAt(t, i, "tg_")) {
                        return true;
                    }
                    break;
                case 'b':
                    if (cocokKunciAt(t, i, "bot") || cocokKunciAt(t, i, "bearer")
                            || cocokKunciAt(t, i, "basic")
                            || cocokKunciAt(t, i, "bin_sha")) {
                        return true;
                    }
                    break;
                case 'a':
                    if (cocokKunciAt(t, i, "admin") || cocokKunciAt(t, i, "alarm_secret")
                            || cocokKunciAt(t, i, "api.telegram.org")
                            || cocokKunciAt(t, i, "api_key")
                            || cocokKunciAt(t, i, "apikey")
                            || cocokKunciAt(t, i, "api-key")
                            || cocokKunciAt(t, i, "access_token")
                            || cocokKunciAt(t, i, "authorization")) {
                        return true;
                    }
                    break;
                case 'd':
                    if (cocokKunciAt(t, i, "domain")
                            || cocokKunciAt(t, i, "digest")
                            || cocokKunciAt(t, i, "dpop")) {
                        return true;
                    }
                    break;
                case 'n':
                    // Audit 3680: skema Negotiate telanjang.
                    if (cocokKunciAt(t, i, "negotiate")) {
                        return true;
                    }
                    break;
                case 'h':
                    // Audit 3680: skema Hawk telanjang.
                    if (cocokKunciAt(t, i, "hawk")) {
                        return true;
                    }
                    break;
                case 'p':
                    if (cocokKunciAt(t, i, "pin")
                            || cocokKunciAt(t, i, "password")
                            || cocokKunciAt(t, i, "passwd")
                            || cocokKunciAt(t, i, "passphrase")
                            || cocokKunciAt(t, i, "pwd")
                            || cocokKunciAt(t, i, "private")) {
                        return true;
                    }
                    break;
                case 's':
                    if (cocokKunciAt(t, i, "secret")) {
                        return true;
                    }
                    break;
                case 'c':
                    if (cocokKunciAt(t, i, "chat_id") || cocokKunciAt(t, i, "chatid")
                            || cocokKunciAt(t, i, "client_secret")
                            || cocokKunciAt(t, i, "cookie")) {
                        return true;
                    }
                    break;
                case 'x':
                    // Audit 3749: header X-Api-Key.
                    if (cocokKunciAt(t, i, "x-api-key")) {
                        return true;
                    }
                    break;
                case '-':
                    // Audit 3749: awal blok PEM.
                    if (cocokKunciAt(t, i, "-----begin")) {
                        return true;
                    }
                    break;
                default:
                    break;
            }
        }
        return false;
    }

    private static final int BIT_TOKEN_EQ = 1;
    private static final int BIT_CHAT = 1 << 1;
    private static final int BIT_BOT = 1 << 2;
    private static final int BIT_TELEGRAM = 1 << 3;
    private static final int BIT_ADMIN = 1 << 4;
    private static final int BIT_BEARER = 1 << 5;
    private static final int BIT_TG_PASS = 1 << 6;
    private static final int BIT_TG = 1 << 7;
    private static final int BIT_PIN = 1 << 8;
    private static final int BIT_ALARM = 1 << 9;
    private static final int BIT_BINSHA = 1 << 10;
    private static final int BIT_DOMAIN = 1 << 11;
    private static final int BIT_GENERIK = 1 << 12;

    private static int topengKunci(String t) {
        int topeng = 0;
        int n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32);
            }
            switch (c) {
                case 't':

                    if (cocokKunciAt(t, i, "token")) {
                        topeng |= BIT_TOKEN_EQ;
                    }
                    if (cocokKunciAt(t, i, "tg_pass")) {
                        topeng |= BIT_TG_PASS | BIT_TG;
                    } else if (cocokKunciAt(t, i, "tg_")) {
                        topeng |= BIT_TG;
                    }
                    if (cocokKunciAt(t, i, "telegram")) {
                        topeng |= BIT_TELEGRAM;
                    }
                    break;
                case 'c':
                    if (cocokKunciAt(t, i, "chat_id") || cocokKunciAt(t, i, "chatid")) {
                        topeng |= BIT_CHAT;
                    }
                    if (cocokKunciAt(t, i, "client_secret")
                            || cocokKunciAt(t, i, "cookie")) {
                        topeng |= BIT_GENERIK;
                    }
                    break;
                case 'x':
                    // Audit 3749: header X-Api-Key.
                    if (cocokKunciAt(t, i, "x-api-key")) {
                        topeng |= BIT_GENERIK;
                    }
                    break;
                case '-':
                    // Audit 3749: awal blok PEM.
                    if (cocokKunciAt(t, i, "-----begin")) {
                        topeng |= BIT_GENERIK;
                    }
                    break;
                case 'b':
                    if (cocokKunciAt(t, i, "bot")) {
                        topeng |= BIT_BOT;
                    }
                    if (cocokKunciAt(t, i, "bearer")
                            || cocokKunciAt(t, i, "basic")) {
                        topeng |= BIT_BEARER;
                    }
                    if (cocokKunciAt(t, i, "bin_sha")) {
                        topeng |= BIT_BINSHA;
                    }
                    break;
                case 'a':
                    if (cocokKunciAt(t, i, "admin_token")) {
                        topeng |= BIT_ADMIN;
                    } else if (cocokKunciAt(t, i, "admin")) {
                        topeng |= BIT_ADMIN;
                    }
                    if (cocokKunciAt(t, i, "alarm")) {
                        topeng |= BIT_ALARM;
                    }
                    if (cocokKunciAt(t, i, "api.telegram.org")) {
                        topeng |= BIT_TELEGRAM;
                    }
                    if (cocokKunciAt(t, i, "api_key")
                            || cocokKunciAt(t, i, "apikey")
                            || cocokKunciAt(t, i, "api-key")
                            || cocokKunciAt(t, i, "access_token")) {
                        topeng |= BIT_GENERIK;
                    }
                    // Audit 3614: header Authorization wajib
                    // membuka gerbang POLA_BEARER - skema Token
                    // tak memuat kata bearer/basic, jadi pola
                    // tak pernah jalan dan nilainya bocor.
                    if (cocokKunciAt(t, i, "authorization")) {
                        topeng |= BIT_BEARER;
                    }
                    break;
                case 'p':
                    if (cocokKunciAt(t, i, "pin")) {
                        topeng |= BIT_PIN;
                    }
                    if (cocokKunciAt(t, i, "password")
                            || cocokKunciAt(t, i, "passwd")
                            || cocokKunciAt(t, i, "passphrase")
                            || cocokKunciAt(t, i, "pwd")
                            || cocokKunciAt(t, i, "private")) {
                        topeng |= BIT_GENERIK;
                    }
                    break;
                case 's':
                    if (cocokKunciAt(t, i, "secret")) {
                        topeng |= BIT_GENERIK;
                    }
                    break;
                case 'd':
                    if (cocokKunciAt(t, i, "domain")) {
                        topeng |= BIT_DOMAIN;
                    }
                    // Audit 3680: Digest/DPoP telanjang
                    // membuka gerbang pola Authorization.
                    if (cocokKunciAt(t, i, "digest")
                            || cocokKunciAt(t, i, "dpop")) {
                        topeng |= BIT_BEARER;
                    }
                    break;
                case 'n':
                    if (cocokKunciAt(t, i, "negotiate")) {
                        topeng |= BIT_BEARER;
                    }
                    break;
                case 'h':
                    if (cocokKunciAt(t, i, "hawk")) {
                        topeng |= BIT_BEARER;
                    }
                    break;
                default:
                    break;
            }
            if (topeng == (BIT_TOKEN_EQ | BIT_CHAT | BIT_BOT | BIT_TELEGRAM | BIT_ADMIN
                    | BIT_BEARER | BIT_TG_PASS | BIT_TG | BIT_PIN | BIT_ALARM
                    | BIT_BINSHA | BIT_DOMAIN | BIT_GENERIK)) {
                break;
            }
        }
        return topeng;
    }

    private static boolean cocokKunciAt(String t, int pos, String kunci) {
        return Util.cocokAsciiPada(t, pos, kunci);
    }

    // Audit 2783: penyamaran berbasis pola tak bisa menangkap
    // rahasia yang muncul telanjang tanpa kata kunci (token admin
    // bawaan 24 aksara alfanumerik). Jalur berbasis nilai: daftar
    // nilai rahasia tersimpan diisi dari prefs oleh pemilik proses
    // (ServerService/LogActivity); kemunculan persisnya disamarkan
    // di semua jalur samarkanLog/butuhSamaran yang sudah ada.
    private static volatile String[] nilaiRahasiaAktif = new String[0];

    // Audit 3285: pendengar perubahan prefs - backstop berbasis
    // nilai (Audit 2783) dulu hanya diisi sekali di dua onCreate,
    // jadi rahasia yang diganti sesudahnya (ganti PIN, ganti token
    // admin, upgrade hash PIN sesudah login bot) muncul telanjang
    // di log sampai onCreate berikutnya - termasuk restart service
    // yang tak melewati onCreate. Pendengar ini mendaftarkan ulang
    // nilai segar tiap ada kunci rahasia yang berubah: satu tempat,
    // semua penulis tercakup. Disimpan di field statis supaya tak
    // dikumpulkan GC (SharedPreferences hanya memegang pendengar
    // secara lemah) dan hanya bereaksi pada keenam kunci rahasia.
    private static volatile android.content.SharedPreferences prefsRahasia;
    private static final android.content.SharedPreferences
            .OnSharedPreferenceChangeListener pendengarRahasia =
            (sp, kunci) -> {
                if (kunci == null
                        || ServerService.KEY_ADMIN_TOKEN.equals(kunci)
                        || TgBackup.KEY_TG_TOKEN.equals(kunci)
                        || TgBackup.KEY_TG_PASS.equals(kunci)
                        || PinGate.KEY_PIN_HASH.equals(kunci)
                        || TgBackup.KEY_ALARM_SECRET.equals(kunci)
                        || TgBackup.KEY_TG_LAST_FILE.equals(kunci)
                        // Audit 3577: database_url + tg_chat
                        // ikut memicu pendaftaran ulang.
                        || ServerService.KEY_DATABASE_URL.equals(kunci)
                        || TgBackup.KEY_TG_CHAT.equals(kunci)) {
                    catatNilaiRahasiaDariPrefs(sp);
                }
            };

    static void catatNilaiRahasia(String... nilai) {
        java.util.ArrayList<String> bersih = new java.util.ArrayList<>();
        if (nilai != null) {
            for (String v : nilai) {
                if (v != null && v.length() >= 8) {
                    bersih.add(v);
                }
            }
        }
        nilaiRahasiaAktif = bersih.toArray(new String[0]);
    }

    static void catatNilaiRahasiaDariPrefs(android.content.SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        // Audit 3285: simpan prefs + pasang pendengar sekali -
        // pendengar mendaftarkan ulang nilai segar tiap kunci
        // rahasia berubah (lihat pendengarRahasia di atas).
        if (prefsRahasia != sp) {
            prefsRahasia = sp;
            sp.registerOnSharedPreferenceChangeListener(pendengarRahasia);
        }
        // Audit 3191: nilai rahasia alarm ikut didaftarkan
        // ke backstop berbasis nilai (Audit 2783) - dulu
        // hanya admin_token, tg_token, tg_pass, pin_hash.
        // Audit 3284: file_id backup terakhir ikut - nilai
        // ini kredensial bearer (siapa pun yang memegangnya
        // bisa mengunduh backup dari Telegram), dan muncul
        // telanjang di log tanpa kata kunci.
        // Audit 3577: database_url (bisa memuat password,
        // bentuk non-postgres/mysql tak tertangkap
        // POLA_URL_DATABASE) + sandi di dalamnya + tg_chat
        // telanjang ikut backstop berbasis nilai.
        String databaseUrl = TgBackup.amanString(
                sp, ServerService.KEY_DATABASE_URL, "");
        catatNilaiRahasia(
                TgBackup.amanString(sp, ServerService.KEY_ADMIN_TOKEN, ""),
                TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, ""),
                TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, ""),
                TgBackup.amanString(sp, PinGate.KEY_PIN_HASH, ""),
                TgBackup.amanString(sp, TgBackup.KEY_ALARM_SECRET, ""),
                TgBackup.amanString(sp, TgBackup.KEY_TG_LAST_FILE, ""),
                databaseUrl,
                sandiDariDatabaseUrl(databaseUrl),
                TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, ""));
    }

    // Audit 3577: sandi dari userinfo database_url
    // (skema, pengguna, sandi, host) agar kemunculan
    // sandinya saja telanjang ikut tersamar backstop.
    // Tanpa userinfo/sandi = null.
    static String sandiDariDatabaseUrl(String url) {
        if (url == null) {
            return null;
        }
        int skema = url.indexOf("://");
        if (skema < 0) {
            return null;
        }
        // Audit 3756: pemisah userinfo adalah @ TERAKHIR
        // Audit 3756: di otoritas (sebelum / ? # pertama),
        // Audit 3756: bukan @ pertama - sandi ber-@ tak
        // Audit 3756: ter-encode dulu terpotong di @
        // Audit 3756: pertama dan potongan pendeknya
        // Audit 3756: dibuang backstop (<8 aksara).
        int akhirOtoritas = url.length();
        for (int i = skema + 3; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                akhirOtoritas = i;
                break;
            }
        }
        int at = url.lastIndexOf('@', akhirOtoritas - 1);
        if (at < skema + 3) {
            return null;
        }
        int titikDua = url.indexOf(':', skema + 3);
        if (titikDua < 0 || titikDua > at) {
            return null;
        }
        String sandi = url.substring(titikDua + 1, at);
        return sandi.isEmpty() ? null : sandi;
    }

    static boolean mengandungNilaiTersimpan(String teks, String[] nilai) {
        if (teks == null || nilai == null) {
            return false;
        }
        for (String v : nilai) {
            if (v != null && v.length() >= 8 && teks.contains(v)) {
                return true;
            }
        }
        return false;
    }

    static String samarkanNilaiTersimpan(String teks, String[] nilai) {
        if (teks == null || nilai == null) {
            return teks;
        }
        String hasil = teks;
        for (String v : nilai) {
            if (v != null && v.length() >= 8) {
                hasil = hasil.replace(v, "***");
            }
        }
        return hasil;
    }

    static String samarkanLog(String log) {
        if (log == null) {
            return "";
        }

        String r = log;
        int topeng = topengKunci(r);
        // Audit 3747: fragmen berkutip tak tertutup
        // Audit 3747: disamar lebih dulu sampai akhir
        // Audit 3747: barisnya, sebelum pola tertutup
        // Audit 3747: sempat menelan baris berikutnya.
        if (topeng != 0 && (r.indexOf('"') >= 0
                || r.indexOf('\'') >= 0)) {
            r = POLA_KUTIP_TAK_TERTUTUP.matcher(r)
                    .replaceAll("$1***");
        }
        if ((topeng & BIT_TOKEN_EQ) != 0) {
            r = POLA_TOKEN_URL.matcher(r).replaceAll("$1***");
        }

        // Audit 3191: BIT_ALARM ikut membuka gerbang pola
        // JSON - teks yang hanya berisi alarm_secret dulu
        // hanya menyalakan BIT_ALARM sehingga pola JSON
        // bahkan tidak dicoba.
        // Audit 3284: BIT_DOMAIN ikut membuka gerbang yang
        // sama - teks yang hanya berisi "DOMAIN" dulu hanya
        // menyalakan BIT_DOMAIN (pola JSON tak dicoba), dan
        // tg_last_file menyalakan BIT_TG lewat awalan "tg_".
        // Audit 3679: BIT_GENERIK/BIT_BINSHA ikut membuka
        // gerbang JSON - teks yang hanya berisi password/
        // secret/bin_sha JSON dulu tak menyalakan bit pola
        // JSON sehingga polanya tak pernah dicoba.
        if ((topeng & (BIT_TOKEN_EQ | BIT_TG | BIT_ADMIN | BIT_PIN | BIT_ALARM | BIT_DOMAIN | BIT_GENERIK | BIT_BINSHA)) != 0) {
            if (r.indexOf('"') >= 0) {
                r = POLA_TOKEN_JSON.matcher(r).replaceAll("$1***\"");
            }
            if (r.indexOf('\'') >= 0) {
                r = POLA_TOKEN_JSON_SQ.matcher(r).replaceAll("$1***'");
            }
            r = POLA_TOKEN_JSON_ANGKA.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_CHAT) != 0) {
            r = POLA_CHAT_ID.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_BOT) != 0) {
            r = POLA_BOT_TOKEN.matcher(r).replaceAll("bot***:***");
        }

        if (adaBentukTokenMentah(r)) {
            r = POLA_TOKEN_MENTAH.matcher(r).replaceAll("***:***");
        }

        // Audit 3458: kunci API modern ikut disamarkan
        // telanjang - dulu hanya token Telegram mentah
        // yang punya jalur tanpa kata kunci.
        // Audit 3542: batas kini lookbehind, tak ada grup
        // batas yang perlu dipertahankan di hasil.
        if (adaKunciApi(r)) {
            r = POLA_KUNCI_API.matcher(r).replaceAll("***");
        }

        if ((topeng & BIT_TELEGRAM) != 0) {
            r = POLA_BOT_URL.matcher(r).replaceAll("$1***:***");
        }
        if ((topeng & BIT_ADMIN) != 0) {
            r = POLA_ADMIN_ENV.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_BEARER) != 0) {
            // Audit 3680: parameter Digest/AWS4 dulu.
            r = POLA_AUTH_PARAM.matcher(r).replaceAll("$1***");
            r = POLA_BEARER.matcher(r).replaceAll("$1***");
            r = POLA_BASIC_BEARER_TELANJANG.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_TG_PASS) != 0) {
            r = POLA_SANDI_SPASI.matcher(r).replaceAll("$1***");
        }
        if ((topeng & (BIT_TG | BIT_PIN | BIT_ADMIN | BIT_ALARM | BIT_BINSHA)) != 0) {
            r = POLA_KREDENSIAL_NILAI.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_DOMAIN) != 0) {
            r = POLA_DOMAIN.matcher(r).replaceAll("$1***");
        }
        if ((topeng & BIT_GENERIK) != 0) {
            // Audit 3749: PEM utuh dan header cookie
            // Audit 3749: sebaris penuh lebih dulu, baru
            // Audit 3749: kredensial generik per nilai.
            r = POLA_PEM_PRIVAT.matcher(r).replaceAll("***");
            r = POLA_COOKIE.matcher(r).replaceAll("$1***");
            r = POLA_KREDENSIAL_GENERIK.matcher(r).replaceAll("$1***");
        }

        if (adaIpPrivat(r)) {
            r = POLA_IP_PRIVAT.matcher(r).replaceAll("[ip-privat]");
        }
        // Audit 2561: URL database disamarkan SEBELUM pola email -
        // pola email lebih dulu memakan sandi@host bertitik sehingga
        // nama pengguna URL dan fragmen sandi beraksara khusus lolos.
        if (adaUrlDatabase(r)) {
            r = POLA_URL_DATABASE.matcher(r).replaceAll("$1***@");
        }
        if (adaEmail(r)) {
            r = POLA_EMAIL.matcher(r).replaceAll("[email]");
        }
        // Audit 2910: POLA_IP6 berjalan
        // SEBELUM POLA_IP_PUBLIK - urutan
        // lama mengganti ekor IPv4 alamat
        // terpetakan lebih dulu sehingga
        // alternatif IPv6 berektor IPv4
        // tak bisa lagi cocok dan enam
        // grup awal bentuk penuh
        // (1:2:3:4:5:6:192.0.2.1) bocor.
        if (adaIp6(r)) {
            r = POLA_IP6.matcher(r).replaceAll("[ipv6]");
        }
        if (adaIpPublik(r)) {
            r = POLA_IP_PUBLIK.matcher(r).replaceAll("[ip-publik]");
        }
        // Audit 3614: path relatif berdiri sendiri disamar
        // sebelum path absolut - pola absolut lebih dulu
        // memakan /data/... di dalamnya dan menyisakan
        // awalan Android. Path absolut yang memuat
        // Android/data tetap utuh tertangani pola absolut
        // karena pola relatif menolak didahului aksara /.
        if (r.contains("Android/data/") || r.contains("Android/media/")) {
            r = POLA_PATH_RELATIF.matcher(r).replaceAll("[path]");
        }
        if (adaPathAbsolut(r)) {
            r = POLA_PATH_ABSOLUT.matcher(r).replaceAll("[path]");
        }
        // Audit 2783: samarkan juga kemunculan telanjang nilai
        // rahasia yang tersimpan (tanpa kata kunci di sekitar).
        r = samarkanNilaiTersimpan(r, nilaiRahasiaAktif);
        return r;
    }

    // Audit 3751: samarkan delta log dengan konteks
    // Audit 3751: ekor teks yang sudah tampil. Kunci
    // Audit 3751: rahasia bisa berada di baris
    // Audit 3751: sebelumnya dan nilainya baru tiba di
    // Audit 3751: delta (JSON pretty antar-tick);
    // Audit 3751: delta sendirian tak menyalakan
    // Audit 3751: butuhSamaran sehingga nilai tampil
    // Audit 3751: mentah. Gabungan konteks+delta
    // Audit 3751: disamar, lalu bagian konteks yang
    // Audit 3751: sudah tampil dibuang dari hasil;
    // Audit 3751: bila penyamaran menyeberangi batas,
    // Audit 3751: awalan bersama terpanjang yang dibuang
    // Audit 3751: agar tak ada fragmen mentah lolos.
    static String samarkanDeltaLog(String sebelum, String delta) {
        if (delta == null || delta.isEmpty()) {
            return delta == null ? "" : delta;
        }
        String konteks = sebelum == null ? "" : sebelum;
        if (konteks.length() > 8192) {
            konteks = konteks.substring(konteks.length() - 8192);
        }
        String gabung = konteks + delta;
        if (!butuhSamaran(gabung)) {
            return delta;
        }
        String amanGabung = samarkanLog(gabung);
        String amanKonteks = butuhSamaran(konteks)
                ? samarkanLog(konteks) : konteks;
        if (amanGabung.startsWith(amanKonteks)) {
            return amanGabung.substring(amanKonteks.length());
        }
        int sama = 0;
        int batas = Math.min(amanGabung.length(),
                amanKonteks.length());
        while (sama < batas
                && amanGabung.charAt(sama) == amanKonteks.charAt(sama)) {
            sama++;
        }
        return amanGabung.substring(sama);
    }

    static boolean adaUrlDatabase(String t) {
        if (t == null) {
            return false;
        }
        // Audit 2561: samakan dengan POLA_URL_DATABASE yang (?i) -
        // skema campuran (Postgres://...) dulu tak terdeteksi.
        String r = t.toLowerCase(java.util.Locale.ROOT);
        return r.contains("postgres://") || r.contains("postgresql://")
                || r.contains("mysql://") || r.contains("mongodb://")
                || r.contains("mongodb+srv://") || r.contains("redis://")
                || r.contains("amqp://");
    }

    static boolean adaPathAbsolut(String t) {
        return t != null && (t.contains("/storage/") || t.contains("/sdcard/")
                || t.contains("/data/") || t.contains("/mnt/")
                || t.contains("Android/data/") || t.contains("Android/media/"));
    }

    static boolean adaBentukTokenMentah(String t) {
        if (t == null) {
            return false;
        }
        int n = t.length();
        int digit = 0;
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c >= '0' && c <= '9') {
                digit++;
                continue;
            }
            if (c == ':' && digit >= 6) {
                int j = i + 1;
                int k = 0;
                while (j < n && k < 10) {
                    char d = t.charAt(j);
                    if ((d >= 'A' && d <= 'Z') || (d >= 'a' && d <= 'z')
                            || (d >= '0' && d <= '9') || d == '_' || d == '-') {
                        k++;
                        j++;
                    } else {
                        break;
                    }
                }
                if (k >= 10) {
                    return true;
                }
            }
            digit = 0;
        }
        return false;
    }

    // Audit 3458: gerbang pola kunci API - cermin
    // adaEmail/adaIpPublik (regex penuh, bukan
    // sekadar awalan): awalan saja tanpa badan
    // sepanjang hitungan tak boleh menyalakan
    // butuhSamaran.
    static boolean adaKunciApi(String t) {
        return t != null && POLA_KUNCI_API.matcher(t).find();
    }

    static boolean adaEmail(String t) {
        return t != null && POLA_EMAIL.matcher(t).find();
    }

    static boolean adaIpPublik(String t) {
        return t != null && POLA_IP_PUBLIK.matcher(t).find();
    }

    static boolean adaIp6(String t) {
        return t != null && POLA_IP6.matcher(t).find();
    }

    static boolean adaIpPrivat(String t) {
        if (t == null) {
            return false;
        }
        int n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c != '1') {
                continue;
            }
            if (t.startsWith("192.168.", i) || t.startsWith("127.0.0.1:", i)) {
                return true;
            }

            boolean sepuluh = t.startsWith("10.", i);
            boolean seratusTujuh = !sepuluh && t.startsWith("172.", i);
            if ((sepuluh && i + 3 < n) || (seratusTujuh && i + 4 < n)) {
                char ikut = t.charAt(i + (sepuluh ? 3 : 4));
                if (ikut >= '0' && ikut <= '9') {
                    return true;
                }
            }
        }
        return false;
    }

    private static final Object KUNCI_BAGIKAN = new Object();
    private static volatile String bagikanTertunda = null;
    // Audit 3543: stempel bagikan tertunda - chooser log lama
    // tak boleh muncul pada pembukaan berikutnya.
    private static volatile long bagikanTertundaPadaMs = 0;
    static final long BAGIKAN_SEGAR_MS = 60_000;

    static boolean bagikanMasihSegar(long umurMs) {
        return umurMs >= 0 && umurMs <= BAGIKAN_SEGAR_MS;
    }

    // Audit 3543: aksi log asinkron (bagikan/salin/ekspor) yang
    // selesai sesudah activity ditutup atau PIN kedaluwarsa tak
    // boleh menulis clipboard/berkas/chooser di luar jendela PIN.
    // Audit 3752: predikat murni izin aksi log.
    static boolean aksiLogBoleh(boolean finishing,
            boolean bolehTampil) {
        return !finishing && bolehTampil;
    }

    private boolean aksiLogMasihBoleh() {
        return aksiLogBoleh(isFinishing(), logMasihBolehTampil());
    }

    private void shareLog() {

        toast(getString(R.string.log_menyiapkan));
        boolean masuk = Util.jalankanBg(() -> {
            final String mentah;
            synchronized (ServerService.logBuffer) {
                mentah = ServerService.logBuffer.toString();
            }
            final String log = butuhSamaran(mentah) ? samarkanLog(mentah) : mentah;
            if (log.isEmpty()) {
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    toast(getString(R.string.log_kosong));
                });
                return;
            }
            if (!aksiLogMasihBoleh()) {
                return;
            }
            synchronized (KUNCI_BAGIKAN) {
                bagikanTertunda = log;
                bagikanTertundaPadaMs =
                        android.os.SystemClock.elapsedRealtime();
            }
            ui.post(() -> tampilBagikanTertunda());
        });
        if (!masuk) {
            toast(getString(R.string.antrean_penuh));
        }
    }

    private void tampilBagikanTertunda() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        final String log;
        final long padaMs;
        synchronized (KUNCI_BAGIKAN) {
            log = bagikanTertunda;
            padaMs = bagikanTertundaPadaMs;
            bagikanTertunda = null;
            bagikanTertundaPadaMs = 0;
        }
        if (log == null || !bagikanMasihSegar(
                android.os.SystemClock.elapsedRealtime() - padaMs)
                || !logMasihBolehTampil()) {
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_bagikan_subjek));
        send.putExtra(Intent.EXTRA_TEXT, log);
        try {
            startActivity(Intent.createChooser(send, getString(R.string.log_bagikan)));
        } catch (Exception e) {
            toast(getString(R.string.log_bagikan_gagal, String.valueOf(e.getMessage())));
        }
    }

    static final String KEY_CLIP_HASH = "clip_hash";
    static final String KEY_CLIP_KEDALUWARSA = "clip_kedaluwarsa";
    static final long CLIP_BERSIH_MS = 30_000;

    static final int BATAS_TAMPIL_LOG = 100_000;

    static int hitungBaris(CharSequence teks) {
        if (teks == null || teks.length() == 0) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < teks.length(); i++) {
            if (teks.charAt(i) == '\n') {
                n++;
            }
        }
        if (teks.charAt(teks.length() - 1) != '\n') {
            n++;
        }
        return n;
    }

    static String sidikClip(String s) {
        if (s == null) {
            return "";
        }
        try {
            byte[] h = Util.mdSha256().digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Util.heks(h);
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean salinBersihOtomatis(Context ctx, String label, String isi) {
        if (ctx == null || isi == null) {
            return false;
        }
        final String etiket = label == null ? "vaultwarden" : label;
        final Context app;
        try {
            Context a = ctx.getApplicationContext();
            app = a != null ? a : ctx;
        } catch (Exception e) {
            return false;
        }
        final ClipboardManager cm;
        try {
            cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
        } catch (Exception e) {
            return false;
        }
        if (cm == null) {
            return false;
        }
        try {
            cm.setPrimaryClip(ClipData.newPlainText(etiket, isi));
        } catch (Exception e) {
            return false;
        }
        final String sidik = sidikClip(isi);
        final long kedaluwarsa;
        try {
            kedaluwarsa = System.currentTimeMillis() + CLIP_BERSIH_MS;
        } catch (Exception e) {
            return true;
        }
        try {
            app.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CLIP_HASH, sidik)
                    .putLong(KEY_CLIP_KEDALUWARSA, kedaluwarsa).apply();
        } catch (Exception ignored) {
        }

        try {
            Util.postTunda(() -> {
                try {
                    bersihkanBilaIsiKita(app, etiket, sidik);
                } catch (Exception ignored) {
                }
            }, CLIP_BERSIH_MS);
        } catch (Exception ignored) {
        }
        return true;
    }

    public static void bersihkanClipBasiJikaAda(Context ctx) {
        if (ctx == null) {
            return;
        }
        final Context app;
        try {
            Context a = ctx.getApplicationContext();
            app = a != null ? a : ctx;
        } catch (Exception e) {
            return;
        }
        final String sidik;
        final long kedaluwarsa;
        try {
            android.content.SharedPreferences sp =
                    app.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
            sidik = sp.getString(KEY_CLIP_HASH, "");
            kedaluwarsa = sp.getLong(KEY_CLIP_KEDALUWARSA, 0);
        } catch (Exception e) {
            return;
        }
        if (sidik == null || sidik.isEmpty() || kedaluwarsa <= 0) {
            return;
        }
        long sisa = sisaClipMs(kedaluwarsa);
        if (sisa > 0) {
            Util.postTunda(() -> {
                bersihkanBilaIsiKita(app, "vaultwarden", sidik);
            }, sisa);
            return;
        }
        bersihkanBilaIsiKita(app, "vaultwarden", sidik);
    }

    // Audit 3482: penanda clip hanya boleh dihapus
    // bila clipboard benar-benar terbaca dan isinya
    // sudah bukan milik kita, atau isinya berhasil
    // dibersihkan. Gagal baca (latar Android 10+:
    // getPrimaryClip null/kosong) wajib menahan
    // penanda agar bersihkanClipBasiJikaAda membersihkan
    // saat aplikasi kembali ke depan - dulu finally
    // menghapus penanda walau rahasia masih utuh di
    // clipboard selamanya.
    static boolean penandaClipBolehHapus(boolean terbaca, boolean cocok,
            boolean terhapus) {
        return terbaca && (!cocok || terhapus);
    }

    private static void bersihkanBilaIsiKita(Context ctx, String label, String sidikTangkap) {
        if (sidikTangkap == null || sidikTangkap.isEmpty()) {
            return;
        }
        boolean terbaca = false;
        boolean cocok = false;
        boolean terhapus = false;
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                android.content.ClipData cur = cm.getPrimaryClip();
                if (cur != null && cur.getItemCount() > 0
                        && cur.getItemAt(0) != null
                        && cur.getItemAt(0).getText() != null) {
                    terbaca = true;
                    cocok = sidikTangkap.equals(sidikClip(
                            cur.getItemAt(0).getText().toString()));
                    if (cocok) {
                        cm.setPrimaryClip(ClipData.newPlainText(
                                label == null ? "vaultwarden" : label, ""));
                        terhapus = true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (penandaClipBolehHapus(terbaca, cocok, terhapus)) {
            hapusPenandaClipJikaCocok(ctx, sidikTangkap);
        }
    }

    private static void hapusPenandaClipJikaCocok(Context ctx, String sidikKita) {
        if (ctx == null || sidikKita == null || sidikKita.isEmpty()) {
            return;
        }
        try {
            android.content.SharedPreferences sp =
                    ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
            String kini = sp.getString(KEY_CLIP_HASH, "");
            if (!sidikKita.equals(kini)) {
                return;
            }
            sp.edit().remove(KEY_CLIP_HASH).remove(KEY_CLIP_KEDALUWARSA).apply();
        } catch (Exception ignored) {
        }
    }

    private boolean salinClipboardBersihOtomatis(String label, String isi) {
        return salinBersihOtomatis(this, label, isi);
    }

    private void bersihkanClipBasiJikaAda() {
        bersihkanClipBasiJikaAda(this);
    }

    static final long BATAS_CLIP_WALL_MS = 400_000_000_000L;

    static boolean clipPakaiWallClock(long kedaluwarsa) {
        return kedaluwarsa > BATAS_CLIP_WALL_MS;
    }

    static long sisaClipMs(long kedaluwarsa) {
        if (kedaluwarsa <= 0) {
            return 0;
        }
        if (clipPakaiWallClock(kedaluwarsa)) {
            // Audit 2983: sisa dibatasi jendela aslinya -
            // stempel dari jam yang maju lalu dikoreksi
            // mundur dulu menghasilkan sisa bertahun-tahun.
            return Math.min(CLIP_BERSIH_MS,
                    Math.max(0, kedaluwarsa - System.currentTimeMillis()));
        }
        try {
            return sisaClipMs(kedaluwarsa, System.currentTimeMillis());
        } catch (Exception e) {
            return 0;
        }
    }

    static long sisaClipMs(long kedaluwarsa, long kiniWall) {
        if (kedaluwarsa <= 0) {
            return 0;
        }
        return Math.max(0, kedaluwarsa - kiniWall);
    }

    static String potongEkorBaris(String text, int maks) {
        if (text == null || maks <= 0) {
            return "";
        }
        if (text.length() <= maks) {
            return text;
        }
        int akhir = text.length();
        while (akhir > 0 && text.charAt(akhir - 1) == '\n') {
            akhir--;
        }
        if (akhir <= 0) {
            return "";
        }
        if (akhir <= maks) {
            return text.substring(0, akhir);
        }
        int mulai = akhir - maks;

        int nl = text.indexOf('\n', mulai);
        if (nl >= 0 && nl + 1 < akhir) {
            return text.substring(nl + 1, akhir);
        }
        return text.substring(mulai, akhir);
    }

    private void copyLog() {

        toast(getString(R.string.log_menyiapkan));
        boolean masuk = Util.jalankanBg(() -> {
            final String mentah;
            synchronized (ServerService.logBuffer) {
                mentah = ServerService.logBuffer.toString();
            }
            final String log = butuhSamaran(mentah) ? samarkanLog(mentah) : mentah;
            if (log.isEmpty()) {
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    toast(getString(R.string.log_kosong));
                });
                return;
            }
            if (!aksiLogMasihBoleh()) {
                return;
            }
            final boolean tersalin = salinClipboardBersihOtomatis("vaultwarden-log", log);
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                toast(getString(tersalin
                        ? R.string.log_disalin : R.string.papan_klip_tak_tersedia));
            });
        });
        if (!masuk) {
            toast(getString(R.string.antrean_penuh));
        }
    }

    private void exportLogTxt() {

        // Audit 3505: API 29 ikut meminta izin tulis dulu.
        if (LogExport.eksporButuhIzinTulis(Build.VERSION.SDK_INT)
                && !StoragePerm.sudahPunyaAkses(this)) {
            simpanUlangSetelahIzin = true;

            if (!StoragePerm.mintaIzinRuntime(this, REQ_WRITE)) {
                simpanUlangSetelahIzin = false;
                toast(getString(R.string.izin_simpan_belum));
            }
            return;
        }

        toast(getString(R.string.log_menyimpan));
        boolean masuk = Util.jalankanBg(() -> {
            final String log;
            synchronized (ServerService.logBuffer) {

                log = ServerService.logBuffer.toString();
            }
            if (!aksiLogMasihBoleh()) {
                return;
            }
            final String nama = LogExport.simpanKeDownload(LogActivity.this, log);
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                toast(nama != null ? getString(R.string.log_tersimpan, nama)
                        : getString(R.string.log_gagal_simpan));
            });
        });
        if (!masuk) {
            toast(getString(R.string.antrean_penuh));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putBoolean(STATE_SIMPAN_ULANG_IZIN, simpanUlangSetelahIzin);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        if (requestCode == REQ_WRITE) {
            if (StoragePerm.tulisDiizinkan(permissions, grantResults)) {
                if (simpanUlangSetelahIzin) {
                    simpanUlangSetelahIzin = false;
                    exportLogTxt();
                }
            } else {
                simpanUlangSetelahIzin = false;
                // Audit 3551: terinterupsi bukan penolakan.
                if (StoragePerm.hasilIzinTerinterupsi(
                        permissions, grantResults)) {
                    ServerService.catatLog(
                            "[app] Permintaan izin penyimpanan"
                                    + " terinterupsi; bukan penolakan"
                                    + " pengguna.");
                } else {
                    StoragePerm.tanganiPenolakan(this);
                }
            }
        }
    }

    private void toast(String msg) {

        final String teks = msg == null ? "" : msg;
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            try {
                Toast.makeText(LogActivity.this, teks, Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {
            }
        });
    }
}
