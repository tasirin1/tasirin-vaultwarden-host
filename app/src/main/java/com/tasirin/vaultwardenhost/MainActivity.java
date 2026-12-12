package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQ_WRITE = 1001;
    private static final int REQ_PIN = 1002;
    private static final int REQ_NOTIF = 1003;

    static final String KEY_NOTIF_DIMINTA = "izin_notif_diminta";

    private static final int MAKS_BARIS_LOG = 150;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable refreshLoop = this::refreshFromService;

    private TextView statusView;
    private View statusBanner;
    private View statusDot;
    private TextView versionView;
    private TextView netInfoView;
    private TextView uptimeView;
    private TextView restartHint;
    private Button updateBtn;
    private TextView homeLogView;
    private ScrollView homeLogScroll;
    private Button startStopBtn;
    private ImageButton overflowBtn;

    private volatile String pendingVersion = null;
    private String appVersion = "";
    private String bundledVersion = "?";
    private String bundledRaw = null;
    private String lastShownStatus = "";

    private String teksBerjalan = "";
    private String teksBerhenti = "";
    private String teksSibuk = "";
    private String lastShownNet = "";
    private String lastShownVersion = "";
    private String lastShownUptime = "";
    private boolean lastUpdBtnVisible = true;
    private String lastUpdText = "";
    // Audit 1478: memo kecocokan versi kini kelas bersama.
    private final MemoVersiCocok memoVersi = new MemoVersiCocok();
    private String lastVersiApp = "\0";
    private String lastVersiBin = "\0";
    private String lastVersiBundled = "\0";
    private long lastUpDetik = -1;
    private int lastLogLen = 0;
    // Audit 3499: generasi buffer saat lastLogLen dicatat.
    private long lastGenerasiLog = -1;
    // Audit 1476: ekor baris belum utuh yang sudah tampil di
    // beranda; diputar-balik tick berikut bila asalnya ujung
    // buffer (barisnya ditempel ulang utuh, bukan dibuang).
    private int ekorParsialBeranda = 0;
    private String deltaTertahanBeranda = "";
    // Audit 3616: baris parsial yang pernah memuat kata
    // kunci rahasia - kelanjutannya tanpa kata kunci tetap
    // disamarkan sampai baris utuh.
    private boolean ekorLogBerisiko = false;
    private boolean ekorPutarBalik = false;
    private int barisLogBeranda = 0;

    private int tickCachePrefs = 0;
    private boolean paksaCachePrefs = true;
    private String cacheD = "";
    private String cacheP = "";
    private String cacheA = "";
    private String cacheWv = "";
    private String cacheDb = "";

    private boolean ikutiLog = true;

    private boolean tombolJalan = false;
    private boolean tombolSelaras = false;
    private boolean tombolAktifSelaras = false;
    private boolean tombolAktifDiterapkan = true;
    private boolean hintShown = false;
    private boolean refreshActive = true;

    private boolean mulaiUlangSetelahIzin = false;
    private boolean startTertundaPort = false;
    // Audit 3356: cek port auto-start susulan sedang berjalan.
    private boolean cekStartSusulanBerjalan = false;
    private boolean startTertundaDariPutaran = false;

    private static final String STATE_MULAI_ULANG_IZIN = "mulai_ulang_izin";
    private static final String STATE_START_TERTUNDA_PORT = "start_tertunda_port";

    private static volatile boolean uiBusy = false;
    private long lastUiLogRefresh = 0;

    private static volatile String cacheUrl = "";
    private static volatile long cacheWaktu = 0;

    private boolean pinBukaJalan = false;
    private boolean kontenTersegel = false;
    // Audit 3503: aksi awal yang ditunda sampai PIN terbuka.
    private boolean izinTertundaPin = false;
    private boolean startTertundaPin = false;

    @Override

    @SuppressWarnings("deprecation")

    @SuppressLint("ApplySharedPref")
    protected void onCreate(Bundle savedInstanceState) {

        setTheme(R.style.Theme_TasirinVaultwardenHost);
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            mulaiUlangSetelahIzin = savedInstanceState.getBoolean(
                    STATE_MULAI_ULANG_IZIN, false);
            startTertundaDariPutaran = savedInstanceState.getBoolean(
                    STATE_START_TERTUNDA_PORT, false);
        }
        TgBackup.healkanStringPrefs(this);
        TgBackup.migrateAutoPref(this);

        LogActivity.bersihkanClipBasiJikaAda(this);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_main);
        segelKontenBilaPerlu();

        statusView = findViewById(R.id.status);
        statusBanner = findViewById(R.id.statusBanner);
        statusDot = findViewById(R.id.statusDot);
        versionView = findViewById(R.id.version);
        netInfoView = findViewById(R.id.netInfo);
        uptimeView = findViewById(R.id.uptimeInfo);
        restartHint = findViewById(R.id.restartHint);
        updateBtn = findViewById(R.id.updateBtn);
        homeLogView = findViewById(R.id.homeLog);
        homeLogScroll = findViewById(R.id.homeLogScroll);
        startStopBtn = findViewById(R.id.startStop);
        overflowBtn = findViewById(R.id.overflowBtn);

        startStopBtn.setOnClickListener(v -> {
            if (ServerService.running) {
                ServerService.stop(this);
            } else {
                saveAndStart();
            }
        });
        overflowBtn.setOnClickListener(v -> showOverflowMenu());

        netInfoView.setOnClickListener(v -> copyShownUrl());

        updateBtn.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        homeLogScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (homeLogScroll.getChildCount() > 0) {
                ikutiLog = sedangDiBawah();
            }
        });

        // Audit 3503: dialog izin sistem tak boleh tampil sebelum
        // PIN terbuka - pemegang HP tanpa PIN bisa menghabiskan
        // jatah minta-sekali. Ditunda sampai PIN lolos/PIN mati.
        if (pinMenahanKonten()) {
            izinTertundaPin = true;
        } else {
            mintaIzinAwal();
        }

        try {
            android.content.pm.PackageInfo infoBar = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            if (infoBar != null) {
                if (infoBar.versionName != null) {
                    appVersion = infoBar.versionName;
                }
                TextView subBar = findViewById(R.id.toolbarSubtitle);
                if (subBar != null) {
                    subBar.setText(getString(R.string.toolbar_subtitle,
                            appVersion.isEmpty() ? "?" : appVersion, infoBar.versionCode));
                }
            }
        } catch (Exception ignored) {
        }
        bundledVersion = Updater.readBundledVersionLabel(this);
        bundledRaw = Updater.readBundledVersionRaw(this);
        teksBerjalan = getString(R.string.running);
        teksBerhenti = getString(R.string.stopped);
        teksSibuk = getString(R.string.busy_work);
        ui.post(refreshLoop);

        if (uiBusy) {
            setBusy(true);
        }

        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);

        Util.jalankanCek(this::autoUpdateCheck);

        final android.content.Context appPin = getApplicationContext();
        Util.jalankanPin(() -> PinGate.kuatkanHashDini(appPin));

        TgBackup.schedule(this, TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false));

        TgBot.schedule(this);

        AutoUpdate.jadwalkanCekBerkala(this);

        if (TgBackup.amanBoolean(sp, TgBackup.KEY_BACKUP_TERTUNDA, false)) {

            if (!TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false)) {
                // Audit 2975: hanya cabang ini yang boleh
                // menghapus penanda lebih dulu - auto-backup
                // mati berarti susulan memang tak berlaku.
                try {
                    sp.edit().remove(TgBackup.KEY_BACKUP_TERTUNDA).commit();
                } catch (Exception ignored) {
                }
                ServerService.catatLog("[tg] Backup susulan boot dilewati:"
                        + " auto-backup sudah dimatikan.");
            } else {
            final android.content.Context app = getApplicationContext();
            Util.jalankanBg(() -> {
                try {

                    if (!TgBackup.bolehBackupOtomatis(
                            TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, ""))) {
                        ServerService.catatLog("[tg] " + TgBackup.pesanTolakPlainOtomatis()
                                + " (susulan boot).");
                        return;
                    }

                    if (TgBackup.tundaBilaBootBaru(app, "backup susulan boot")) {
                        return;
                    }

                    String msg = TgBackup.backupOtomatis(app);
                    // Audit 2975: penanda dihapus HANYA
                    // sesudah susulan berhasil - kegagalan
                    // membiarkannya agar buka berikutnya
                    // mengulangi susulan.
                    try {
                        sp.edit().remove(TgBackup.KEY_BACKUP_TERTUNDA).commit();
                    } catch (Exception ignored) {
                    }
                    ServerService.catatLog("[tg] " + msg + " (susulan boot).");
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    ServerService.catatLog("[tg] " + TgBackup.pesanGalatBackup(e) + " (susulan boot).");
                }
            });
            }
        }

        // Audit 3357: gerbang auto-start DICABUT - penanda tak
        // Audit 3357: lagi hanya milik auto-start (lihat
        // Audit 3357: startSusulanPerluJalan). Cabang else tetap
        // Audit 3357: membersihkan penanda bila server sudah
        // Audit 3357: jalan (Audit 1026), seperti dulu.
        boolean startTertunda = TgBackup.amanBoolean(sp,
                ServerService.KEY_START_TERTUNDA, false);
        if (startSusulanPerluJalan(startTertunda, ServerService.running)) {
            appendUiLog("[app] Start tertunda: start sebelumnya tak selesai"
                    + " - dicoba lagi dengan cek port.");
            // Audit 3356: cek port + validasi ulang sebelum
            // Audit 3356: start susulan - pola #3337, bukan start
            // Audit 3356: langsung seperti baseline.
            // Audit 3503: cek port/dialog start susulan juga
            // menunggu PIN terbuka.
            if (pinMenahanKonten()) {
                startTertundaPin = true;
            } else {
                startSusulanTertunda();
            }
        } else if (startTertunda) {

            try {
                sp.edit().remove(ServerService.KEY_START_TERTUNDA).apply();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Audit 1805: segel ulang saat resume - grace
        // yang kedaluwarsa di tengah sesi tak membiarkan
        // konten lama tampil polos sebelum layar PIN
        // menutupi; segel dibuka jalur refresh biasa
        // sesudah PIN lolos.
        segelKontenBilaPerlu();
        refreshActive = true;
        paksaCachePrefs = true;
        maybeShowPinLock();

        // Audit 3388: gerbang retry rotasi disamakan dengan
        // Audit 3388: onCreate (startSusulanPerluJalan) - server
        // Audit 3388: yang sudah jalan membatalkan retry supaya
        // Audit 3388: cek port susulan tak menampilkan dialog
        // Audit 3388: "Port dipakai" palsu. Penanda dibersihkan
        // Audit 3388: dulu apa pun hasilnya: start yang sudah
        // Audit 3388: jalan tak hilang, dan flag yang tertinggal
        // Audit 3388: justru memicu start tak diminta saat
        // Audit 3388: server berhenti nanti.
        boolean retryRotasi = retryRotasiPerluJalan(
                startTertundaDariPutaran, ServerService.running);
        startTertundaDariPutaran = false;
        if (retryRotasi) {
            // Audit 3503: retry rotasi menunggu PIN terbuka.
            if (pinMenahanKonten()) {
                startTertundaPin = true;
            } else {
                saveAndStart();
            }
        }
        jalankanAksiTertundaPinBilaBoleh();

        ui.removeCallbacks(refreshLoop);
        if (!pinBukaJalan) {
            ui.post(refreshLoop);
        }
    }

    static boolean pinMenahanKonten(boolean pinBukaJalan, boolean pinAktif,
            boolean dalamGrace) {
        if (pinBukaJalan) {
            return true;
        }
        return pinAktif && !dalamGrace;
    }

    // Audit 3357: Start manual yang gugur di tengah cek port
    // Audit 3357: dicatat sebagai tertunda HANYA bila activity
    // Audit 3357: benar-benar finish (Back) - rotasi
    // Audit 3357: menghancurkan activity tanpa finish, dan
    // Audit 3357: retry-nya sudah ditangani
    // Audit 3357: startTertundaDariPutaran di onResume;
    // Audit 3357: mencatat di sana membuat dua jalur start
    // Audit 3357: jalan bersamaan (startSusulanTertunda di
    // Audit 3357: onCreate + saveAndStart di onResume).
    static boolean startGugurPerluDicatat(boolean finishing) {
        return finishing;
    }

    // Audit 3357: susulan start tertunda jalan bila penanda
    // Audit 3357: terpasang dan server belum jalan - auto-start
    // Audit 3357: SENGAJA bukan syarat. Situs tulis penanda
    // Audit 3357: (mulaiService, ServerService.java:706)
    // Audit 3357: memasangnya untuk SEMUA start ACTION_START
    // Audit 3357: yang ditolak sistem, dan saveAndStart kini
    // Audit 3357: memasangnya juga bila Start manual gugur
    // Audit 3357: karena activity ditutup di tengah cek;
    // Audit 3357: gerbang lama yang mensyaratkan auto-start
    // Audit 3357: menghapus diam-diam penanda pengguna yang
    // Audit 3357: auto-start-nya mati (default) - persis kelas
    // Audit 3357: bug yang diperbaiki di sini.
    static boolean startSusulanPerluJalan(boolean penanda, boolean serverJalan) {
        return penanda && !serverJalan;
    }

    // Audit 3388: retry rotasi di onResume memakai gerbang
    // Audit 3388: yang sama dengan start susulan di onCreate
    // Audit 3388: (startSusulanPerluJalan) - penanda terpasang
    // Audit 3388: dan server belum jalan; server yang sudah
    // Audit 3388: jalan (milik pengguna sendiri, dari callback
    // Audit 3388: lama yang menyela rotasi) membatalkan retry.
    static boolean retryRotasiPerluJalan(boolean penanda, boolean serverJalan) {
        return startSusulanPerluJalan(penanda, serverJalan);
    }

    // Audit 3547: galat cek PIN menahan konten (fail-closed),
    // cermin LogActivity - dulu catch mengembalikan pinBukaJalan
    // dan segel awal menelan Exception, jadi galat baca prefs
    // menampilkan konten tanpa PIN.
    static boolean tahanKontenSaatGalatCekPin() {
        return true;
    }

    private void segelKontenBilaPerlu() {
        boolean perlu;
        try {
            perlu = PinGate.perlukanLayarPin(this);
        } catch (Exception e) {
            perlu = tahanKontenSaatGalatCekPin();
        }
        if (perlu) {
            kontenTersegel = true;
            try {
                findViewById(android.R.id.content)
                        .setVisibility(android.view.View.INVISIBLE);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean pinMenahanKonten() {
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            return pinMenahanKonten(pinBukaJalan,
                    TgBackup.amanBoolean(sp, PinGate.KEY_PIN_ON, false),
                    PinGate.dalamGraceBersama());
        } catch (Exception e) {
            return tahanKontenSaatGalatCekPin();
        }
    }

    // Audit 3503: aksi awal (izin sistem, start susulan) hanya
    // boleh jalan bila PIN tak menahan konten.
    static boolean aksiAwalBolehJalan(boolean pinBukaJalan,
            boolean pinAktif, boolean dalamGrace) {
        return !pinMenahanKonten(pinBukaJalan, pinAktif, dalamGrace);
    }

    private void mintaIzinAwal() {
        StoragePerm.mintaIzinBilaPerlu(this,
                TgBackup.amanString(getSharedPreferences(ServerService.PREFS,
                        MODE_PRIVATE), ServerService.KEY_DATA_DIR,
                        ServerService.dataDirBawaanSegar()),
                REQ_WRITE);
        mintaIzinNotifBilaPerlu();
    }

    private void jalankanAksiTertundaPinBilaBoleh() {
        if (pinMenahanKonten() || isFinishing() || isDestroyed()) {
            return;
        }
        if (izinTertundaPin) {
            izinTertundaPin = false;
            mintaIzinAwal();
        }
        if (startTertundaPin) {
            startTertundaPin = false;
            if (!ServerService.running) {
                startSusulanTertunda();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PIN) {
            pinBukaJalan = false;
            if (resultCode == RESULT_OK) {
                PinGate.catatPinDibuka();
                jalankanAksiTertundaPinBilaBoleh();
            } else {
                finish();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        if (requestCode == REQ_WRITE) {
            boolean lanjut = mulaiUlangSetelahIzin;
            mulaiUlangSetelahIzin = false;
            StoragePerm.tanganiHasilIzinTulis(this, permissions,
                    grantResults, lanjut, this::saveAndStart);
        }
        if (requestCode == REQ_NOTIF) {
            boolean diberikan = grantResults != null && grantResults.length > 0
                    && grantResults[0]
                            == android.content.pm.PackageManager.PERMISSION_GRANTED;
            ServerService.catatLog(diberikan
                    ? "[app] Izin notifikasi diberikan."
                    : "[app] Izin notifikasi tidak diberikan - notifikasi server"
                            + " dan kabar update tidak akan tampil; aktifkan lewat"
                            + " Pengaturan HP bila berubah pikiran.");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        refreshActive = false;
        ui.removeCallbacks(refreshLoop);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putBoolean(STATE_MULAI_ULANG_IZIN, mulaiUlangSetelahIzin);
        outState.putBoolean(STATE_START_TERTUNDA_PORT, startTertundaPort);
    }

    @Override
    protected void onDestroy() {

        DialogAman.tutup(this);
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
    }

    private void showOverflowMenu() {
        PopupMenu popup = new PopupMenu(this, overflowBtn, Gravity.END);
        popup.getMenu().add(0, 1, 0, getString(R.string.settings));
        popup.getMenu().add(0, 2, 0, getString(R.string.about));
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                startActivity(new Intent(this, SettingsActivity.class));
            } else {
                showAboutDialog();
            }
            return true;
        });
        popup.show();
    }

    private void saveAndStart() {
        mulaiUlangSetelahIzin = false;
        if (SettingsActivity.startDitahanSaatTugasData(false,
                TgBackup.tugasDataJalan())) {
            toast(getString(R.string.masih_bekerja));
            appendUiLog("[app] Start dibatalkan: tugas backup/restore masih berjalan.");
            return;
        }
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
        if (TextUtils.isEmpty(dataDir)) {
            dataDir = ServerService.dataDirBawaanSegar();
        }

        if (!ServerService.dataDirAman(dataDir)
                || !ServerService.dataDirKanonisAman(dataDir)) {
            toast(getString(R.string.folder_tidak_valid));
            appendUiLog("[app] Folder data tidak valid: '" + dataDir + "' - direset ke bawaan.");
            try {
                sp.edit().putString(ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar()).apply();
            } catch (Exception ignored) {
            }
            dataDir = ServerService.dataDirBawaanSegar();
        }

        if (!StoragePerm.siapStart(this, dataDir, REQ_WRITE)) {

            mulaiUlangSetelahIzin = true;
            // Audit 3060: cabang ini MEMASANG mulai-ulang
            // sesudah izin - start ditunda, bukan dibatalkan.
            appendUiLog("[app] Start ditunda: menunggu izin penyimpanan.");
            return;
        }
        final String finalDataDir = dataDir;

        // Audit 3337: baca port prefs lewat helper bersama
        // (Audit 3335) - komposisi yang sama, tanpa duplikat.
        final int portFix = ServerService.portPrefsInt(sp);

        if (startTertundaPort) {
            return;
        }
        startTertundaPort = true;
        setBusy(true);
        boolean masuk = Util.jalankanBg(() -> {
          try {
            ServerService.bereskanServerYatim();
            final boolean busy = ServerService.isPortBusy(portFix);
            final boolean butuhRoot = busy && ServerService.portButuhRoot(portFix);
            ui.post(() -> {
                startTertundaPort = false;
                setBusy(false);
                if (isFinishing() || isDestroyed()) {
                    // Audit 3357: Start manual yang gugur karena
                    // Audit 3357: activity ditutup di tengah cek
                    // Audit 3357: port dicatat sebagai start
                    // Audit 3357: tertunda, bukan dibuang diam-diam
                    // Audit 3357: - buka berikut menjalankan
                    // Audit 3357: startSusulanTertunda() (#3356)
                    // Audit 3357: yang sudah punya cek port +
                    // Audit 3357: validasi ulang. Hanya bila
                    // Audit 3357: benar-benar finish (Back): rotasi
                    // Audit 3357: ditangani startTertundaDariPutaran
                    // Audit 3357: di onResume (lihat
                    // Audit 3357: startGugurPerluDicatat).
                    // Audit 3357: SharedPreferences bertahan bila
                    // Audit 3357: proses mati; catatLog (bukan
                    // Audit 3357: appendUiLog/toast) karena activity
                    // Audit 3357: sudah mati - jejak tetap ada di
                    // Audit 3357: berkas log.
                    if (startGugurPerluDicatat(isFinishing())) {
                        try {
                            // Audit 3357: hasil commit dipakai -
                            // gagal simpan dicatat, bukan ditelan
                            // (lint ApplySharedPref).
                            boolean tercatatTertunda = sp.edit()
                                    .putBoolean(ServerService.KEY_START_TERTUNDA,
                                            true).commit();
                            if (!tercatatTertunda) {
                                ServerService.catatLog("[app] Gagal"
                                        + " mencatat start tertunda"
                                        + " (commit prefs gagal).");
                            }
                        } catch (Exception ignored) {
                        }
                        ServerService.catatLog("[app] Start tertunda: activity"
                                + " ditutup di tengah cek port - dicoba lagi"
                                + " saat aplikasi dibuka berikutnya.");
                    }
                    return;
                }
                if (butuhRoot) {
                    DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.port_root_judul, portFix))
                            .setMessage(getString(R.string.port_root_pesan, portFix))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    return;
                }
                if (busy) {
                    DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.port_dipakai_judul, portFix))
                            .setMessage(getString(R.string.port_dipakai_pesan, portFix))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    return;
                }
                // Audit 3337: validasi ulang port prefs SAAT INI
                // sebelum lanjutStart - pola yang sama dengan
                // Audit 3335 di SettingsActivity: impor/restore
                // bisa menulis KEY_PORT selama cek latar berjalan,
                // dan ServerService.start membaca port dari prefs,
                // bukan portFix. Port berubah atau sibuk tampil
                // dialog yang sama seperti jalur cek awal.
                int portUlang = ServerService.portPrefsInt(
                        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
                boolean sibukUlang = ServerService.isPortBusy(portUlang);
                boolean rootUlang = sibukUlang && ServerService.portButuhRoot(portUlang);
                if (ServerService.portUlangPerluBatal(portFix, portUlang, sibukUlang)) {
                    if (rootUlang) {
                        DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                                .setTitle(getString(R.string.port_root_judul, portUlang))
                                .setMessage(getString(R.string.port_root_pesan, portUlang))
                                .setPositiveButton(R.string.ok, null)
                                .create());
                        return;
                    }
                    DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.port_dipakai_judul, portUlang))
                            .setMessage(getString(R.string.port_dipakai_pesan, portUlang))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    return;
                }
                lanjutStart(finalDataDir, portFix);
            });
          } catch (Exception eCek) {
            ui.post(() -> {
                startTertundaPort = false;
                setBusy(false);
                if (!isFinishing() && !isDestroyed()) {
                    appendUiLog("[app] Cek port gagal: " + eCek
                            + " - Start dibatalkan, coba lagi.");
                } else if (startGugurPerluDicatat(isFinishing())) {
                    // Audit 3357: kelas yang sama - cek gagal +
                    // Audit 3357: activity ditutup = Start hilang
                    // Audit 3357: diam-diam; catat sebagai tertunda
                    // Audit 3357: supaya buka berikut mengulang
                    // Audit 3357: lewat startSusulanTertunda().
                    try {
                        // Audit 3357: hasil commit dipakai -
                        // gagal simpan dicatat, bukan ditelan
                        // (lint ApplySharedPref).
                        boolean tercatatTertunda = sp.edit()
                                .putBoolean(ServerService.KEY_START_TERTUNDA,
                                        true).commit();
                        if (!tercatatTertunda) {
                            ServerService.catatLog("[app] Gagal"
                                    + " mencatat start tertunda"
                                    + " (commit prefs gagal).");
                        }
                    } catch (Exception ignored) {
                    }
                    ServerService.catatLog("[app] Start tertunda: cek port"
                            + " gagal (" + eCek + ") saat activity ditutup"
                            + " - dicoba lagi saat aplikasi dibuka berikutnya.");
                }
            });
          }
        });
        if (!masuk) {

            startTertundaPort = false;
            setBusy(false);
            toast(getString(R.string.antrean_penuh));
        }
    }

    // Audit 3356: auto-start susulan memakai cek port +
    // validasi ulang yang sama dengan saveAndStart (#3337),
    // tapi BUKAN saveAndStart utuh. Penjaga tugas-data
    // saveAndStart membatalkan start bila backup susulan
    // boot masih berjalan - backupOtomatis menahan
    // TUGAS_DATA_JALAN selama unduhan (TgBackup.java:730),
    // dan kedua penanda bisa terpasang bersamaan saat boot,
    // jadi routing utuh menghilangkan start susulan hanya
    // dengan toast "masih_bekerja". lanjutStart juga
    // menampilkan dialog "web-vault belum ada" yang
    // mengubah start otomatis jadi interaktif. Di sini
    // hanya cek port + validasi ulang, lalu start langsung
    // seperti baseline - tanpa penjaga tugas-data, tanpa
    // dialog web-vault, tanpa reset folder. Penanda
    // dipertahankan bila cek gagal karena galat atau
    // antrean penuh (coba lagi saat buka berikut), dan
    // dibersihkan bila dialog port tampil (pengguna sudah
    // diberi tahu, Start manual jadi pengulang); start
    // yang diterima/ditolak sistem mengikuti mulaiService
    // (bersih bila jalan, pasang ulang bila ditolak -
    // Audit 1026/2969).
    private void startSusulanTertunda() {
        if (cekStartSusulanBerjalan) {
            return;
        }
        cekStartSusulanBerjalan = true;
        setBusy(true);
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        final int portFix = ServerService.portPrefsInt(sp);
        boolean masuk = Util.jalankanBg(() -> {
          try {
            ServerService.bereskanServerYatim();
            final boolean busy = ServerService.isPortBusy(portFix);
            final boolean butuhRoot = busy && ServerService.portButuhRoot(portFix);
            ui.post(() -> {
                cekStartSusulanBerjalan = false;
                setBusy(false);
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (butuhRoot) {
                    DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.port_root_judul, portFix))
                            .setMessage(getString(R.string.port_root_pesan, portFix))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    try {
                        sp.edit().remove(ServerService.KEY_START_TERTUNDA).apply();
                    } catch (Exception ignored) {
                    }
                    appendUiLog("[app] Auto-start susulan dibatalkan: port " + portFix
                            + " butuh root.");
                    return;
                }
                if (busy) {
                    DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                            .setTitle(getString(R.string.port_dipakai_judul, portFix))
                            .setMessage(getString(R.string.port_dipakai_pesan, portFix))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    try {
                        sp.edit().remove(ServerService.KEY_START_TERTUNDA).apply();
                    } catch (Exception ignored) {
                    }
                    appendUiLog("[app] Auto-start susulan dibatalkan: port " + portFix
                            + " dipakai.");
                    return;
                }
                // Audit 3356: validasi ulang port prefs SAAT INI
                // sebelum start - pola yang sama dengan Audit
                // 3337 di saveAndStart: impor/restore bisa
                // menulis KEY_PORT selama cek latar berjalan,
                // dan ServerService.start membaca port dari
                // prefs, bukan portFix. Port berubah atau sibuk
                // tampil dialog yang sama seperti jalur cek awal.
                int portUlang = ServerService.portPrefsInt(
                        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
                boolean sibukUlang = ServerService.isPortBusy(portUlang);
                boolean rootUlang = sibukUlang && ServerService.portButuhRoot(portUlang);
                if (ServerService.portUlangPerluBatal(portFix, portUlang, sibukUlang)) {
                    if (rootUlang) {
                        DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                                .setTitle(getString(R.string.port_root_judul, portUlang))
                                .setMessage(getString(R.string.port_root_pesan, portUlang))
                                .setPositiveButton(R.string.ok, null)
                                .create());
                    } else {
                        DialogAman.tampil(MainActivity.this, new AlertDialog.Builder(MainActivity.this)
                                .setTitle(getString(R.string.port_dipakai_judul, portUlang))
                                .setMessage(getString(R.string.port_dipakai_pesan, portUlang))
                                .setPositiveButton(R.string.ok, null)
                                .create());
                    }
                    try {
                        sp.edit().remove(ServerService.KEY_START_TERTUNDA).apply();
                    } catch (Exception ignored) {
                    }
                    appendUiLog("[app] Auto-start susulan dibatalkan: port "
                            + "prefs saat ini " + portUlang + " berubah/sibuk.");
                    return;
                }
                boolean diterima = false;
                try {
                    diterima = ServerService.start(this);
                } catch (Exception ignored) {
                }
                if (diterima) {
                    try {
                        sp.edit().remove(ServerService.KEY_START_TERTUNDA).apply();
                    } catch (Exception ignored2) {
                    }
                }
            });
          } catch (Exception eCek) {
            ui.post(() -> {
                cekStartSusulanBerjalan = false;
                setBusy(false);
                if (!isFinishing() && !isDestroyed()) {
                    appendUiLog("[app] Cek port auto-start susulan gagal: " + eCek
                            + " - start tertunda dipertahankan, coba lagi saat buka berikut.");
                }
            });
          }
        });
        if (!masuk) {
            cekStartSusulanBerjalan = false;
            setBusy(false);
            toast(getString(R.string.antrean_penuh));
            appendUiLog("[app] Auto-start susulan dibatalkan: antrean tugas latar penuh"
                    + " - start tertunda dipertahankan.");
        }
    }

    private void lanjutStart(String dataDir, int portCekPort) {
        final String finalDataDir = dataDir;
        if (!Updater.webVaultReady(this, finalDataDir)) {

            DialogAman.tampil(this, new AlertDialog.Builder(this)
                    .setTitle(R.string.wv_belum_judul)
                    .setMessage(R.string.wv_belum_pesan)
                    .setPositiveButton(R.string.wv_unduh_mulai, (d, w) -> {
                        setBusy(true);

                        final android.content.Context appCtx = getApplicationContext();
                        boolean masuk = Util.jalankanLama(() -> {
                            String msg;
                            boolean gagal = false;
                            try {
                                msg = Updater.updateWebVault(appCtx);
                            } catch (Exception e) {
                                gagal = true;
                                msg = "Web-vault download failed: " + e;
                            }
                            final String info = "[app] " + msg;
                            final boolean gagalFinal = gagal;

                            if (!gagal) {
                                // Audit 3355: validasi ulang port prefs
                                // SAAT INI sebelum start pasca-unduh -
                                // pola yang sama dengan Audit 3335/#3337:
                                // impor/restore (applyPrefsFromJson)
                                // bisa menulis KEY_PORT selama unduhan
                                // (bermenit-menit), dan
                                // ServerService.start membaca port dari
                                // prefs, bukan portCekPort. Vonis
                                // dihitung di utas latar (jalankanLama),
                                // dialog dipos ke ui - DialogAman
                                // memanggil show() yang wajib utas UI.
                                // Tanpa early-return seperti Audit 3352:
                                // ui.post akhir di bawah (setBusy(false)
                                // + log + toast gagal) wajib tetap jalan
                                // bila unduhan gagal.
                                int portUlang = ServerService.portPrefsInt(
                                        appCtx.getSharedPreferences(
                                                ServerService.PREFS, MODE_PRIVATE));
                                boolean sibukUlang = ServerService.isPortBusy(portUlang);
                                if (ServerService.portUlangPerluBatal(portCekPort, portUlang,
                                        sibukUlang)) {
                                    boolean rootUlang = sibukUlang
                                            && ServerService.portButuhRoot(portUlang);
                                    appendUiLog("[app] Start pasca-unduh dibatalkan: port "
                                            + "prefs saat ini " + portUlang
                                            + " berubah/sibuk.");
                                    ui.post(() -> {
                                        if (isFinishing() || isDestroyed()) {
                                            return;
                                        }
                                        if (rootUlang) {
                                            DialogAman.tampil(this, new AlertDialog.Builder(this)
                                                    .setTitle(getString(R.string.port_root_judul, portUlang))
                                                    .setMessage(getString(R.string.port_root_pesan, portUlang))
                                                    .setPositiveButton(R.string.ok, null)
                                                    .create());
                                            return;
                                        }
                                        DialogAman.tampil(this, new AlertDialog.Builder(this)
                                                .setTitle(getString(R.string.port_dipakai_judul, portUlang))
                                                .setMessage(getString(R.string.port_dipakai_pesan, portUlang))
                                                .setPositiveButton(R.string.ok, null)
                                                .create());
                                    });
                                } else {
                                    ServerService.start(appCtx);
                                    maybeAutoBackup();
                                }
                            }
                            ui.post(() -> {

                                setBusy(false);
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                appendUiLog(info);
                                if (gagalFinal) {
                                    toast(getString(R.string.wv_unduh_gagal_server));
                                }
                            });
                        });
                        if (!masuk) {

                            setBusy(false);
                            toast(getString(R.string.antrean_penuh));
                        }
                    })
                    .setNegativeButton(R.string.wv_mulai_tanpa, (d, w) -> {
                        // Audit 3355: validasi ulang port prefs
                        // SAAT INI sebelum start tanpa web-vault -
                        // pola yang sama dengan Audit 3335/#3337: port
                        // bisa berubah selama dialog terbuka
                        // (impor/restore menulis KEY_PORT), dan
                        // ServerService.start membaca port dari
                        // prefs, bukan portCekPort. Callback dialog
                        // jalan di utas UI, jadi tampil langsung.
                        int portUlang = ServerService.portPrefsInt(
                                getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
                        boolean sibukUlang = ServerService.isPortBusy(portUlang);
                        if (ServerService.portUlangPerluBatal(portCekPort, portUlang,
                                sibukUlang)) {
                            if (sibukUlang && ServerService.portButuhRoot(portUlang)) {
                                DialogAman.tampil(this, new AlertDialog.Builder(this)
                                        .setTitle(getString(R.string.port_root_judul, portUlang))
                                        .setMessage(getString(R.string.port_root_pesan, portUlang))
                                        .setPositiveButton(R.string.ok, null)
                                        .create());
                                return;
                            }
                            DialogAman.tampil(this, new AlertDialog.Builder(this)
                                    .setTitle(getString(R.string.port_dipakai_judul, portUlang))
                                    .setMessage(getString(R.string.port_dipakai_pesan, portUlang))
                                    .setPositiveButton(R.string.ok, null)
                                    .create());
                            return;
                        }
                        ServerService.start(this);
                        maybeAutoBackup();
                    })
                    .create());
            return;
        }
        ServerService.start(this);
        maybeAutoBackup();
    }

    private void refreshFromService() {
        if (!uiHidup()) {
            return;
        }
        if (pinMenahanKonten()) {
            maybeShowPinLock();
            return;
        }
        if (kontenTersegel) {
            kontenTersegel = false;
            findViewById(android.R.id.content)
                    .setVisibility(android.view.View.VISIBLE);
        }
        // Audit 3731: cermin SettingsActivity - segel
        // terbuka tanpa hasil REQ_PIN (PIN dimatikan bot)
        // tetap menyiram izin/start tertunda.
        jalankanAksiTertundaPinBilaBoleh();

        ui.removeCallbacks(refreshLoop);

        boolean tombolAktif = !uiBusy;
        if (!tombolAktifSelaras || tombolAktifDiterapkan != tombolAktif) {
            tombolAktifDiterapkan = tombolAktif;
            tombolAktifSelaras = true;
            startStopBtn.setEnabled(tombolAktif);
        }

        if (uiBusy) {
            String dl = Updater.downloadStatus();
            String sibuk = dl.isEmpty()
                    ? (teksSibuk.isEmpty() ? getString(R.string.busy_work) : teksSibuk)
                    : dl;
            String kunciSibuk = "sibuk|" + sibuk;
            if (!kunciSibuk.equals(lastShownStatus)) {
                statusView.setText(sibuk);
                statusView.setBackgroundResource(0);
                statusBanner.setBackgroundResource(R.drawable.bg_status_busy);
                statusDot.setBackgroundResource(R.drawable.bg_dot_busy);
                lastShownStatus = kunciSibuk;
            }
            refreshHomeLog();
            if (refreshActive) {
                ui.postDelayed(refreshLoop, 1500);
            }
            return;
        }

        boolean running = ServerService.running;

        String statusText = running ? teksBerjalan : teksBerhenti;
        String key = running ? "on" : "off";
        if (!key.equals(lastShownStatus)) {
            statusView.setText(statusText);
            statusView.setBackgroundResource(0);
            statusBanner.setBackgroundResource(running
                    ? R.drawable.bg_status_running : R.drawable.bg_status_stopped);
            statusDot.setBackgroundResource(running
                    ? R.drawable.bg_dot_running : R.drawable.bg_dot_stopped);
            lastShownStatus = key;
        }

        if (!tombolSelaras || tombolJalan != running) {
            tombolJalan = running;
            tombolSelaras = true;
            startStopBtn.setText(getString(running ? R.string.stop : R.string.start));
            startStopBtn.setBackgroundResource(running
                    ? R.drawable.bg_btn_stop : R.drawable.bg_btn_primary);
            startStopBtn.setContentDescription(
                    getString(running ? R.string.stop_desc : R.string.start_desc));
        }

        boolean changed = false;
        if (running) {
            if (paksaCachePrefs || tickCachePrefs++ % 5 == 0) {
                paksaCachePrefs = false;
                SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);

                String d = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
                if (d == null || d.trim().isEmpty()) {
                    d = ServerService.dataDirBawaanSegar();
                }
                cacheD = d;
                cacheP = ServerService.effectivePort(sp);
                String ca = TgBackup.amanString(sp, ServerService.KEY_ADMIN_TOKEN, "");
                cacheA = ca == null ? "" : ca;
                String wvCache = Updater.webVaultFromVersion(this);
                cacheWv = wvCache == null ? "" : wvCache;
                String dbCache = TgBackup.amanString(sp, ServerService.KEY_DATABASE_URL, "");
                cacheDb = dbCache == null ? "" : dbCache;
            }
            String d = cacheD;
            String p = cacheP;
            String a = cacheA;
            String rd = ServerService.runningDataDir == null ? "" : ServerService.runningDataDir;
            String rp = ServerService.runningPort == null ? "" : ServerService.runningPort;
            String ra = ServerService.runningAdminToken == null ? "" : ServerService.runningAdminToken;
            String wv = cacheWv;
            String rwv = ServerService.runningWvFrom == null ? "" : ServerService.runningWvFrom;
            String db = cacheDb;
            String rdb = ServerService.runningDatabaseUrl == null ? "" : ServerService.runningDatabaseUrl;

            String dRapi = d.trim();
            String pRapi = p.trim();
            String rdRapi = rd.trim();
            String rpRapi = rp.trim();
            String raRapi = ra.trim();
            String rdbRapi = rdb.trim();
            changed = !dRapi.equals(rdRapi)
                    || !pRapi.equals(rpRapi)
                    || !ServerService.sidikTokenAdmin(a).equals(raRapi)
                    || !ServerService.sidikDatabaseUrl(db).equals(rdbRapi)
                    || !wv.equals(rwv);
            // Audit 3444: token berubah -> restart paksa,
            // bukan sekadar banner - jendela token lama
            // ditutup hitungan detik sesudah kembali dari
            // Settings (backstop health tick di service).
            ServerService.mintaRestartTokenBilaBerubah(this,
                    ServerService.sidikTokenAdmin(a), raRapi, true);
        }
        restartHint.setVisibility(changed ? View.VISIBLE : View.GONE);

        boolean updAvail = false;
        String pend = pendingVersion;
        if (pend != null) {
            SharedPreferences psp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String real = Updater.parseBinaryVersion(ServerService.binaryVersion);

            boolean cocok1 = memoVersi.cocokTahap1(real, pend);

            if (cocok1) {
                psp.edit().putString(ServerService.KEY_UPDATE_VERSION, pend).apply();
                pendingVersion = null;
            } else {
                String up = TgBackup.amanString(psp, ServerService.KEY_UPDATE_VERSION, "");
                String cur = real != null ? real : Updater.normVersion(up != null && !up.isEmpty()
                        ? up : bundledRaw);
                boolean cocok2 = memoVersi.cocokTahap2(cur, pend);
                if (cocok2) {
                    pendingVersion = null;
                } else {
                    updAvail = !running;
                }
            }
        }
        if (updAvail) {
            String teksUpd = getString(R.string.update_open_settings, pendingVersion);
            if (!teksUpd.equals(lastUpdText)) {
                lastUpdText = teksUpd;
                updateBtn.setText(teksUpd);
            }
            updateBtn.setVisibility(View.VISIBLE);
        } else {
            updateBtn.setVisibility(View.GONE);
        }

        if (updAvail != lastUpdBtnVisible) {
            lastUpdBtnVisible = updAvail;
            homeLogScroll.setNextFocusDownId(updAvail ? R.id.updateBtn : R.id.startStop);
            startStopBtn.setNextFocusUpId(updAvail ? R.id.updateBtn : R.id.homeLogScroll);
        }

        String net;
        long now = SystemClock.elapsedRealtime();
        if (!cacheUrl.isEmpty() && now - cacheWaktu < 10000) {
            net = cacheUrl;
        } else {
            net = ServerService.localUrlDenganCatatan(this,
                    getString(R.string.url_note_loopback),
                    getString(R.string.url_note_ip_changed));
            cacheUrl = net;
            cacheWaktu = now;
        }
        if (!net.equals(lastShownNet)) {
            netInfoView.setText(net);
            lastShownNet = net;
        }

        long upDetik = -1;
        if (running) {
            long up = ServerService.uptimeMs();
            if (up > 0) {
                upDetik = up / 1000;
            }
        }
        if (upDetik != lastUpDetik) {
            lastUpDetik = upDetik;
            String uptime = "";
            if (upDetik >= 0) {
                uptime = getString(R.string.uptime_format, TgBot.durationText(upDetik * 1000,
                        getString(R.string.dur_hour), getString(R.string.dur_minute),
                        getString(R.string.dur_second)));
            }
            if (!uptime.equals(lastShownUptime)) {
                lastShownUptime = uptime;
                uptimeView.setText(uptime);
                uptimeView.setVisibility(uptime.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }

        String binVer = ServerService.binaryVersion;
        if (binVer == null) {
            binVer = "";
        }
        if (!appVersion.equals(lastVersiApp) || !binVer.equals(lastVersiBin)
                || !bundledVersion.equals(lastVersiBundled)) {
            lastVersiApp = appVersion;
            lastVersiBin = binVer;
            lastVersiBundled = bundledVersion;
            String version = binVer.isEmpty()
                    ? getString(R.string.versi_app, appVersion, bundledVersion)
                    : getString(R.string.versi_app_biner, appVersion, binVer);
            if (!version.equals(lastShownVersion)) {
                versionView.setText(version);
                lastShownVersion = version;
            }
        }

        refreshHomeLog();

        if (refreshActive) {

            ui.postDelayed(refreshLoop, ServerService.running ? 1000 : 2000);
        }
    }

    private void refreshHomeLog() {

        String delta = "";
        boolean deltaUjungBuffer = false;
        synchronized (ServerService.logBuffer) {
            int n = ServerService.logBuffer.length();
            long generasi = ServerService.generasiLog();

            if (!deltaLogBolehDipakai(generasi, lastGenerasiLog, n,
                    lastLogLen, BATAS_LOMPATAN)) {
                lastGenerasiLog = generasi;
                lastLogLen = awalBarisSetelah(ServerService.logBuffer,
                        Math.max(0, n - BATAS_DELTA_TICK), n);
                homeLogView.setText("");
                barisLogBeranda = 0;
                hintShown = false;
                ekorParsialBeranda = 0;
                deltaTertahanBeranda = "";
                ekorPutarBalik = false;
                // Audit 3668: bendera ekor berisiko ikut
                // gugur pada reset generasi - baris polos
                // generasi baru tak ikut tertopeng.
                ekorLogBerisiko = false;
            } else if (ekorPutarBalik && n > lastLogLen && lastLogLen > 0
                    && ServerService.logBuffer.charAt(lastLogLen - 1) != '\n') {
                // Audit 1476: putar balik — tick lalu berhenti di
                // tengah baris; ekor yang sudah tampil ditarik dan
                // posisi mundur ke awal baris agar barisnya
                // ditempel ulang utuh. Cara lama melompati posisi
                // ke baris berikutnya: ekor baris hilang dari
                // tampilan beranda.
                lastLogLen = awalBarisSebelum(ServerService.logBuffer, lastLogLen);
                if (!hintShown && ekorParsialBeranda > 0) {
                    CharSequence isi = homeLogView.getText();
                    int simpan = Math.max(0, isi.length() - ekorParsialBeranda);
                    homeLogView.setText(isi.subSequence(0, simpan));
                    // Audit 1539: ekor parsial yang ditarik ini
                    // sudah terhitung satu baris saat ditempel;
                    // kurangi agar tempelan ulangnya tak
                    // terhitung dua kali.
                    barisLogBeranda = Math.max(0, barisLogBeranda - 1);
                }
                ekorParsialBeranda = 0;
                deltaTertahanBeranda = "";
                ekorPutarBalik = false;
                // Audit 3668: putar-balik menempel ulang
                // baris utuh dari awal - bendera kelanjutan
                // baris raksasa lama tak berlaku lagi.
                ekorLogBerisiko = false;
            }
            if (n > lastLogLen) {

                int akhir = ujungBarisUtuh(ServerService.logBuffer, lastLogLen,
                        lastLogLen + BATAS_DELTA_TICK, n);
                if (akhir > lastLogLen) {
                    delta = ServerService.logBuffer.substring(lastLogLen, akhir);
                    lastLogLen = akhir;
                    deltaUjungBuffer = akhir == n;
                } else if (akhir < 0) {
                    // Audit 1476: tak ada baris utuh dalam jendela
                    // tick (satu baris raksasa) — dulu seluruh
                    // jendela dibuang (posisi lompat ke n). Kini
                    // jendela ditempel sebagai lanjutan apa adanya
                    // dan posisi maju; tanpa putar balik, tick
                    // berikut menyambung dari sini.
                    int ujung = Math.min(n, lastLogLen + BATAS_DELTA_TICK);
                    delta = ServerService.logBuffer.substring(lastLogLen, ujung);
                    lastLogLen = ujung;
                    deltaUjungBuffer = false;
                }
            }
        }

        // Audit 1799: ekor delta yang belum berujung baris
        // ditahan - penyamaran per delta bisa membelah
        // token yang melintasi batas potong (jendela baris
        // raksasa Audit 1476); ekor yang ditahan disambung
        // dan disamarkan bersama delta berikutnya.
        // Audit 1800: tick tanpa data baru menyiram
        // tertahan apa adanya - aliran yang berhenti di
        // tengah baris tak menelan ekornya selamanya.
        boolean deltaMentahKosong = delta.isEmpty();
        delta = deltaTertahanBeranda + delta;
        deltaTertahanBeranda = "";
        boolean ekorSudahDisiram = false;
        if (!delta.isEmpty()
                && delta.charAt(delta.length() - 1) != '\n'
                && !deltaMentahKosong) {
            // Audit 3616: tahan SELURUH ekor baris parsial
            // (bukan 256 aksara terakhir) agar rahasia panjang
            // tak terbelah dari kata kuncinya; ekor raksasa
            // disiram tersamar dan kelanjutannya ditandai
            // berisiko sampai baris utuh.
            int nl = delta.lastIndexOf('\n');
            String ekor = delta.substring(nl + 1);
            if (ekor.length() <= BATAS_TAHAN_SAMARAN) {
                deltaTertahanBeranda = ekor;
                delta = delta.substring(0, nl + 1);
            } else {
                if (LogActivity.butuhSamaran(ekor)) {
                    ekorLogBerisiko = true;
                }
                String kepala = delta.substring(0, nl + 1);
                if (!kepala.isEmpty() && LogActivity.butuhSamaran(kepala)) {
                    kepala = LogActivity.samarkanLog(kepala);
                }
                delta = kepala + (ekorLogBerisiko
                        ? LogActivity.samarkanLog(ekor) : ekor);
                if (ekorLogBerisiko && delta.equals(kepala + ekor)) {
                    delta = kepala + "***";
                }
                ekorSudahDisiram = true;
            }
        }
        delta = samarkanDeltaBeranda(delta, ekorLogBerisiko,
                ekorSudahDisiram);
        if (delta.endsWith("\n")) {
            ekorLogBerisiko = false;
        }
        if (delta.isEmpty()) {
            if (!hintShown && homeLogView.length() == 0) {
                homeLogView.setText(getString(R.string.log_empty_hint));
                hintShown = true;
            }
            return;
        }
        if (hintShown) {
            homeLogView.setText("");
            hintShown = false;
        }

        tempelLogBerwarna(delta);
        barisLogBeranda = barisSesudahTempel(barisLogBeranda,
                ekorParsialBeranda, delta);
        // Audit 1476: catat ekor tampil yang belum utuh — panjang
        // delta SESUDAH penyamaran, yang benar-benar tertempel.
        // Audit 1511: yang dicatat hanya segmen ekor yang benar,
        // bukan seluruh delta (lihat ekorSesudahTempel).
        if (delta.charAt(delta.length() - 1) != '\n') {
            ekorParsialBeranda = ekorSesudahTempel(
                    ekorParsialBeranda, delta);
            ekorPutarBalik = deltaUjungBuffer;
        } else {
            ekorParsialBeranda = 0;
            ekorPutarBalik = false;
        }

        if (homeLogView.length() > 40000) {
            CharSequence penuh = homeLogView.getText();
            int potong = penuh.length() - 30000;
            int nl = -1;
            for (int i = potong; i < penuh.length(); i++) {
                if (penuh.charAt(i) == '\n') {
                    nl = i + 1;
                    break;
                }
            }
            int awalTampil = nl < 0 ? potong : nl;

            if (awalTampil > 0 && awalTampil < penuh.length()
                    && Character.isLowSurrogate(penuh.charAt(awalTampil))
                    && Character.isHighSurrogate(penuh.charAt(awalTampil - 1))) {
                awalTampil++;
            }
            CharSequence sisa = penuh.subSequence(awalTampil, penuh.length());
            homeLogView.setText(sisa);
            barisLogBeranda = hitungBaris(sisa);
            // Audit 1557: ekor parsial juga dihitung ulang —
            // potong bisa mendarat di tengah satu baris
            // raksasa (tak ada '\n' sesudah titik potong)
            // sehingga ekor menyusut; nilai lama yang lebih
            // besar membuat putar-balik berikutnya menarik
            // terlalu banyak dan mengosongkan tampilan.
            ekorParsialBeranda = ekorSesudahPotong(sisa);
        }

        if (homeLogView.length() > 25000 && barisLogBeranda > MAKS_BARIS_LOG) {
            homeLogView.setText(buangBarisDepan(homeLogView.getText(),
                    barisLogBeranda - MAKS_BARIS_LOG));
            barisLogBeranda = MAKS_BARIS_LOG;
        }

        if (ikutiLog) {
            homeLogScroll.post(() -> homeLogScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    // Audit 3668: kelanjutan baris raksasa berisiko
    // ditopeng utuh sampai newline pertama, apa pun
    // isinya - dulu kelanjutan yang memuat pemicu lain
    // (IP, password=<redacted>) masuk samarkanLog biasa
    // dan fragmen rahasia telanjang di depannya lolos
    // mentah karena pola samaran terikat kata kunci.
    // Sisa sesudah newline adalah baris baru dan
    // disamarkan normal.
    static String samarkanDeltaBeranda(String delta,
            boolean ekorBerisiko, boolean ekorSudahDisiram) {
        if (delta == null || delta.isEmpty()) {
            return delta == null ? "" : delta;
        }
        if (ekorBerisiko && !ekorSudahDisiram) {
            int nl = delta.indexOf('\n');
            String sisa = nl >= 0 ? delta.substring(nl) : "";
            if (!sisa.isEmpty() && LogActivity.butuhSamaran(sisa)) {
                sisa = LogActivity.samarkanLog(sisa);
            }
            return "***" + sisa;
        }
        if (LogActivity.butuhSamaran(delta)) {
            return LogActivity.samarkanLog(delta);
        }
        return delta;
    }

    private boolean sedangDiBawah() {
        if (homeLogScroll.getChildCount() == 0) {
            return true;
        }
        View anak = homeLogScroll.getChildAt(0);
        int sisa = anak.getBottom() - (homeLogScroll.getHeight() + homeLogScroll.getScrollY());
        return sisa <= 8;
    }

    private int hitungBaris(CharSequence teks) {
        return LogActivity.hitungBaris(teks);
    }

    private CharSequence buangBarisDepan(CharSequence teks, int buang) {
        int pos = 0;
        int ketemu = 0;
        while (pos < teks.length() && ketemu < buang) {
            if (teks.charAt(pos) == '\n') {
                ketemu++;
            }
            pos++;
        }
        return teks.subSequence(pos, teks.length());
    }

    // Audit 1511: panjang ekor baris belum utuh di tampilan
    // SESUDAH delta ditempel. Bila delta memuat '\n', ekornya
    // hanya segmen sesudah '\n' terakhir — baris-baris utuh di
    // dalam delta yang sama BUKAN ekor. Cara lama menambahkan
    // seluruh panjang delta, jadi pada putar-balik berikutnya
    // baris utuh itu ikut terpotong dari tampilan dan hilang.
    // Bila delta tanpa '\n', ia menyambung ekor yang ada.
    static int ekorSesudahTempel(int ekorKini, String delta) {
        if (delta == null || delta.isEmpty()) {
            return ekorKini;
        }
        int nl = delta.lastIndexOf('\n');
        if (nl >= 0) {
            return delta.length() - nl - 1;
        }
        return ekorKini + delta.length();
    }

    // Audit 1539: jumlah baris tampilan sesudah delta
    // ditempel. Bila tampilan sedang mengakhiri baris parsial
    // (ekorParsial > 0), segmen pertama delta MENYAMBUNG
    // baris yang sudah terhitung itu — bukan baris baru —
    // jadi hitungan delta dikurangi satu. Cara lama menambah
    // hitungBaris(delta) mentah: baris parsial terhitung dua
    // kali dan tiap segmen baris raksasa terhitung satu
    // baris, sehingga pemangkasan 150 baris terpicu dini.
    static int barisSesudahTempel(int barisKini, int ekorParsial,
                                  String delta) {
        return barisKini + LogActivity.hitungBaris(delta)
                - (ekorParsial > 0 ? 1 : 0);
    }

    // Audit 1557: panjang ekor parsial (baris terakhir yang
    // belum berakhiran '\n') dari teks tampilan — dipakai
    // menyelaraskan pencacah sesudah pemotongan tampilan.
    static int ekorSesudahPotong(CharSequence sisa) {
        int nl = -1;
        for (int i = sisa.length() - 1; i >= 0; i--) {
            if (sisa.charAt(i) == '\n') {
                nl = i;
                break;
            }
        }
        return sisa.length() - (nl + 1);
    }

    // Audit 1476: awal baris yang memuat posisi pos (pos = satu
    // lewat ekor segmen baris yang belum utuh).
    static int awalBarisSebelum(CharSequence buf, int pos) {
        if (buf == null || pos <= 0) {
            return 0;
        }
        for (int i = Math.min(pos, buf.length()) - 1; i >= 0; i--) {
            if (buf.charAt(i) == '\n') {
                return i + 1;
            }
        }
        return 0;
    }

    static int awalBarisSetelah(CharSequence buf, int dari, int n) {
        if (buf == null || n <= 0) {
            return 0;
        }
        for (int i = Math.max(0, dari); i < n; i++) {
            if (buf.charAt(i) == '\n') {
                return i + 1;
            }
        }
        return n;
    }

    static int ujungBarisUtuh(CharSequence buf, int mulai, int batas, int n) {
        if (buf == null || n <= mulai) {
            return mulai;
        }
        if (batas >= n) {
            return n;
        }
        for (int i = Math.min(batas, n - 1); i > mulai; i--) {
            if (buf.charAt(i) == '\n') {
                return i + 1;
            }
        }
        return -1;
    }

    private int warnaGalatCache = 0;
    private int warnaAwasCache = 0;
    private boolean warnaCacheSiap = false;

    private static final int BATAS_DELTA_TICK = 8192;

    // Audit 3499: delta dari posisi lama hanya sah bila generasi
    // buffer sama (tak dipangkas/dikosongkan di antara tick) dan
    // panjang tak menyusut/melompat. Tanpa cek generasi, trim +
    // tumbuh lagi melewati posisi lama menghasilkan fragmen
    // bergeser yang bisa mulai di tengah nilai rahasia.
    static boolean deltaLogBolehDipakai(long generasiKini,
            long generasiTerakhir, int n, int lastLogLen,
            int batasLompatan) {
        return generasiKini == generasiTerakhir && n >= lastLogLen
                && n - lastLogLen <= batasLompatan;
    }
    // Audit 3616: ekor baris parsial ditahan utuh sampai
    // batas ini (selaras jendela delta tick).
    private static final int BATAS_TAHAN_SAMARAN = BATAS_DELTA_TICK;

    private static final int BATAS_LOMPATAN = BATAS_DELTA_TICK * 4;

    @SuppressWarnings("deprecation")
    private void tempelLogBerwarna(String delta) {
        if (!warnaCacheSiap) {
            warnaGalatCache = getResources().getColor(R.color.log_error);
            warnaAwasCache = getResources().getColor(R.color.log_warn);
            warnaCacheSiap = true;
        }
        int warnaGalat = warnaGalatCache;
        int warnaAwas = warnaAwasCache;
        SpannableStringBuilder tempel = new SpannableStringBuilder();
        int mulai = 0;
        for (int i = 0; i <= delta.length(); i++) {
            if (i == delta.length() || delta.charAt(i) == '\n') {

                if (i < delta.length() || i > mulai) {
                    int awal = tempel.length();
                    tempel.append(delta, mulai, i);
                    if (i < delta.length()) {
                        tempel.append("\n");
                    }
                    if (muatKataRentang(delta, mulai, i, KATA_GALAT)) {
                        tempel.setSpan(new ForegroundColorSpan(warnaGalat), awal,
                                awal + (i - mulai), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    } else if (muatKataRentang(delta, mulai, i, KATA_AWAS)) {
                        tempel.setSpan(new ForegroundColorSpan(warnaAwas), awal,
                                awal + (i - mulai), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                mulai = i + 1;
            }
        }
        homeLogView.append(tempel);
    }

    private static final String[] KATA_GALAT =
            {"error", "exception", "panic", "gagal", "fatal", "traceback"};
    private static final String[] KATA_AWAS =
            {"warn", "peringatan", "deprecated", "awas"};

    // Audit 2970: izin notifikasi hanya perlu diminta di
    // Android 13+ (API 33), hanya bila belum diberikan, dan
    // hanya sekali - penolakan tidak diulang-ulang; pengguna
    // bisa mengubahnya lewat Pengaturan HP.
    static boolean perluMintaIzinNotif(int sdk, boolean diberikan, boolean sudahDiminta) {
        return sdk >= 33 && !diberikan && !sudahDiminta;
    }

    private void mintaIzinNotifBilaPerlu() {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            return;
        }
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS,
                    MODE_PRIVATE);
            boolean diberikan = checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean sudah = TgBackup.amanBoolean(sp, KEY_NOTIF_DIMINTA, false);
            if (!perluMintaIzinNotif(android.os.Build.VERSION.SDK_INT,
                    diberikan, sudah)) {
                return;
            }
            sp.edit().putBoolean(KEY_NOTIF_DIMINTA, true).apply();
            requestPermissions(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIF);
        } catch (Exception ignored) {
        }
    }

    static int indeksTakPekaRentang(String s, int dari, int sampai, String kata) {
        int m = kata.length();
        if (m == 0 || dari < 0 || sampai > s.length() || dari > sampai) {
            return -1;
        }
        for (int i = dari; i + m <= sampai; i++) {
            if (!Util.samaHurufAscii(s.charAt(i), kata.charAt(0))) {
                continue;
            }
            int j = 1;
            while (j < m && Util.samaHurufAscii(s.charAt(i + j), kata.charAt(j))) {
                j++;
            }
            if (j == m) {
                return i;
            }
        }
        return -1;
    }

    static boolean muatKataRentang(String teks, int mulai, int akhir, String[] daftar) {
        if (teks == null || daftar == null) {
            return false;
        }
        for (String kata : daftar) {
            if (indeksTakPekaRentang(teks, mulai, akhir, kata) >= 0) {
                return true;
            }
        }
        return false;
    }

    private void copyShownUrl() {
        String url = ServerService.localUrl(this);
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && LogActivity.salinBersihOtomatis(this, "vaultwarden-url", url)) {
            if (url.contains("127.0.0.1") || url.contains("localhost")) {
                toast(getString(R.string.url_disalin_loopback, url));
            } else {
                toast(getString(R.string.url_copied, url));
            }
        } else {
            toast(url);
        }
    }

    private void showAboutDialog() {
        AboutDialog.tampil(this);
    }

    private void autoUpdateCheck() {
        AutoUpdate.cek(this, new AutoUpdate.Aksi() {
            @Override public void toast(String pesan) {
                MainActivity.this.toast(pesan);
            }
            @Override public void catat(String baris) {
                appendUiLog(baris);
            }
            @Override public void kabariTersedia(String versi) {

                SharedPreferences psp = getSharedPreferences(ServerService.PREFS,
                        MODE_PRIVATE);
                if (AutoUpdate.tawarkanBaru(
                        TgBackup.amanString(psp, AutoUpdate.KEY_TAWARAN_UPDATE, ""),
                        versi)) {
                    if (!uiHidup()) {
                        return;
                    }
                    psp.edit().putString(AutoUpdate.KEY_TAWARAN_UPDATE, versi).apply();
                    MainActivity.this.toast(getString(R.string.update_tersedia, versi));
                }
            }
            @Override public void tawarkanWebVault() {
            }
            @Override public boolean webVaultSiap(String dataDir) {
                // Audit 2865: delegasi yang sama seperti
                // Settings - cek tingkat konteks, bukan
                // khas layar pengaturan.
                return Updater.webVaultReady(MainActivity.this, dataDir);
            }
            @Override public boolean restartServer() {
                return ServerService.restart(MainActivity.this);
            }
        }, new AutoUpdate.AturPending() {

            @Override public void atur(String versi) {
                try {
                    ui.post(() -> pendingVersion = versi);
                } catch (Exception e) {
                    pendingVersion = versi;
                }
            }
        }, true);
    }

    private void maybeAutoBackup() {
        TgBackup.maybeAutoBackup(this, new TgBackup.BackupStartUi() {
            @Override public void toast(String s) {
                MainActivity.this.toast(s);
            }
            @Override public void catat(String s) {
                appendUiLog(s);
            }
            @Override public void jalankanUi(Runnable r) {
                ui.post(() -> {
                    if (uiHidup()) {
                        r.run();
                    }
                });
            }
        });
    }

    private void maybeShowPinLock() {
        pinBukaJalan = PinGate.tampilkanBilaPerlu(this, REQ_PIN, pinBukaJalan);
    }

    private boolean uiHidup() {
        return !isFinishing() && !isDestroyed();
    }

    private void setBusy(final boolean busy) {
        uiBusy = busy;
        ui.post(() -> {
            if (!uiHidup()) {
                return;
            }
            startStopBtn.setEnabled(!busy);
            if (busy) {
                statusView.setText(getString(R.string.busy_work));
                statusView.setBackgroundResource(0);
                lastShownStatus = "";
            } else {
                refreshFromService();
            }
        });
    }

    private void appendUiLog(String line) {
        lastUiLogRefresh = Util.catatLogTerjadwal(line, lastUiLogRefresh,
                ui, refreshLoop);
    }

    private void toast(String message) {
        ui.post(() -> {
            if (uiHidup()) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
        });
    }
}
