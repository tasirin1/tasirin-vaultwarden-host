package com.tasirin.vaultwardenhost;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipOutputStream;

import org.json.JSONObject;

public class SettingsActivity extends Activity {

    private static final int REQ_WRITE = 1001;
    private static final int REQ_PIN = 1005;
    private static final int REQ_PIN_UBAH = 1006;
    private static final int REQ_RESTORE = 1002;
    private static final int REQ_IMPORT = 1003;
    private static final int REQ_SHARE_CONFIG = 1004;
    private static final String DEFAULT_PORT = ServerService.DEFAULT_PORT;

    private static final String KEY_WIZARD_DONE = "wizard_selesai";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable refreshLoop = this::refreshFromService;

    private EditText dataDirInput;
    private EditText portInput;
    private EditText adminTokenInput;
    private EditText databaseUrlInput;
    private CheckBox autoStartCheck;
    private CheckBox tgAutoCheck;
    private EditText tgTokenInput;
    private EditText tgChatInput;
    private EditText backupPassInput;
    private EditText binShaInput;
    private EditText pinInput;
    private CheckBox pinEnabledCheck;

    private volatile int pinSeq;
    private volatile java.util.concurrent.Future<?> pinPending;

    private Runnable pinTunda = null;

    // Audit 3056: array yang ditangkap pinTunda yang
    // sedang terjadwal - agar bisa di-nol-kan saat
    // runnable-nya dibatalkan (runnable yang tak
    // pernah berjalan tak menol-kan arraynya sendiri).
    private char[] pinTertundaArray = null;

    private boolean pinDialogBoleh = true;

    // Audit 3447: PIN lama sudah diverifikasi di alur
    // ubah PIN ini (sekali pakai, bukan grace) + aksi
    // yang menunggu hasil verifikasi itu.
    private boolean pinLamaTerverifikasi = false;
    // Audit 3496: stempel elapsed verifikasi PIN lama;
    // otorisasi kedaluwarsa sesudah TTL PinGate.
    private long pinLamaTerverifikasiPada = 0;
    // Audit 3481: rahasia sesi ini sudah dibuka lewat
    // verifikasi PIN lama (tampil/ganti field rahasia);
    // beda pinLamaTerverifikasi yang sekali pakai untuk
    // salin/ubah PIN, bendera ini berlaku selama TTL
    // otorisasi PinGate sejak verifikasi (Audit 3629:
    // bukan selama instance hidup) agar pemilik sah tak
    // diminta PIN tiap ketikan sesudah sekali verifikasi.
    private boolean rahasiaSesiTerbuka = false;
    // Audit 3575: stempel elapsed pembukaan sesi rahasia;
    // pemulihan dari savedInstanceState hanya berlaku
    // dalam TTL otorisasi PinGate.
    private long rahasiaSesiTerbukaPada = 0;
    private Runnable aksiPinTertunda = null;
    private Runnable batalPinTertunda = null;
    // Audit 3667: verifikasi PIN lama sedang tampil -
    // onPause di momen itu tak boleh mengembalikan
    // edit port/folder/rahasia yang sedang menunggu
    // hasil verifikasi (edit pemilik hilang sebelum
    // PIN sempat dibuktikan).
    private boolean pinLamaVerifikasiJalan = false;

    private char[] pinGantiKandidat = null;

    private volatile boolean pinAktifJalan = false;

    private final Object kunciAktifPin = new Object();
    private int epAktifPin = 0;

    private boolean mulaiUlangSetelahIzin = false;
    private boolean startTertundaPort = false;
    private boolean startTertundaDariPutaran = false;

    private static final String STATE_MULAI_ULANG_IZIN = "mulai_ulang_izin";
    private static final String STATE_START_TERTUNDA_PORT = "start_tertunda_port";
    private static final String STATE_EXPORT_PLAIN_PATH = "export_plain_path";
    private static final String STATE_EXPORT_PLAIN_PADA = "export_plain_pada";
    private static final String STATE_IMPOR_PATH = "impor_path";
    private static final String STATE_IMPOR_CAP = "impor_cap";
    private static final String STATE_IMPOR_SIDIK = "impor_sidik";
    private static final String STATE_RESTORE_TG_PATH = "restore_tg_path";
    private static final String STATE_RESTORE_TG_NAMA = "restore_tg_nama";
    private static final String STATE_RESTORE_TG_KUNCI = "restore_tg_kunci";
    private static final String STATE_RESTORE_PILIH_PATH = "restore_pilih_path";
    private static final String STATE_KONFIRMASI_KUNCI = "konfirmasi_kunci";
    private static final String STATE_PIN_LAMA_TERVERIFIKASI = "pin_lama_terverifikasi";
    private static final String STATE_PIN_LAMA_PADA = "pin_lama_pada";
    private static final String STATE_RAHASIA_SESI_TERBUKA = "rahasia_sesi_terbuka";
    private static final String STATE_RAHASIA_SESI_PADA = "rahasia_sesi_pada";
    private static final String STATE_KONFIRMASI_JUDUL = "konfirmasi_judul";
    private static final String STATE_KONFIRMASI_PESAN = "konfirmasi_pesan";
    private static final String STATE_KONFIRMASI_URI = "konfirmasi_uri";
    private static final String KUNCI_KONFIRM_RESET_BINARY = "reset_binary";
    private static final String KUNCI_KONFIRM_RESET_SERTIFIKAT = "reset_sertifikat";
    private static final String KUNCI_KONFIRM_PIN_OFF = "pin_off";
    private static final String KUNCI_KONFIRM_RESTORE_DB = "restore_db";
    private static final String KUNCI_KONFIRM_IMPOR_CONFIG = "impor_config";
    private static final String KUNCI_KONFIRM_EKSPOR = "ekspor";
    private String konfirmasiKunci = null;
    private String konfirmasiJudul = null;
    private String konfirmasiPesan = null;
    private Uri konfirmasiUri = null;
    private boolean konfirmasiTampil = false;
    private Button restoreTgBtn;
    private TextView statusView;
    private TextView versionView;
    private TextView netInfoView;
    private TextView restartHint;
    private TextView updateHint;
    private CheckBox autoUpdateCb;
    private CheckBox autoUpdateWvCb;
    private CheckBox autoRestartCb;
    private volatile String pendingVersion = null;
    private Button logOpenBtn;
    private android.widget.ScrollView settingsScroll;
    private LinearLayout batteryRow;
    private LinearLayout exactAlarmRow;
    private Button batteryBtn;
    private Button exactAlarmBtn;
    private Button copyUrlBtn;
    private Button exportCfgBtn;
    private Button importCfgBtn;

    private volatile File exportPlainTertunda = null;
    // Audit 993: salinan restore pemilih yang sedang dipakai —
    // dikecualikan dari penyapu basi di bawah.
    private volatile File salinanRestorePilihAktif = null;

    // Impor terenkripsi yang dialog passwordnya sedang tampil; disimpan
    // lintas rotasi agar rotasi tak membatalkan impor diam-diam
    // (Audit 592). Volatile: dibaca juga oleh sapuan cache di thread
    // latar (Audit 595).
    private volatile File imporTertundaFile = null;
    // Volatile: dibaca juga oleh sapuan cache di thread latar lewat
    // pengecualian Audit 852 (Audit 857) — sama seperti imporTertundaFile.
    private volatile File restoreTgTertundaFile = null;
    private volatile String restoreTgTertundaNama = null;
    private String imporTertundaCap = null;
    private String imporTertundaSidik = null;
    // Penjaga dialog impor sedang tampil agar tampil-lagi di onResume
    // tak menumpuk dialog kedua pada jeda/resume biasa (Audit 597).
    private boolean dialogImporTampil = false;

    private boolean dialogRestoreTgTampil = false;

    // Audit 3017: true selama alur restore-dari-Telegram
    // Settings memegang kunciRestore (diambil sebelum
    // unduh, ditahan melewati dialog konfirmasi).
    private boolean restoreTgKunciDipegang = false;

    static final long EXPORT_PLAIN_TTL_MS = 2L * 60 * 1000;

    static final long RESTORE_TG_TTL_MS = 60L * 60 * 1000;

    static final String PREFIX_ENCTMP = "app-config-enctmp-";

    // Audit 3622: berkas kerja impor/ekspor instance lama
    // hanya disapu sesudah umur ini - sapuan instance baru
    // sesudah rotasi tak menghapus operasi berjalan.
    static final long TTL_BERKAS_KERJA_MS = 10L * 60 * 1000;

    static boolean berkasKerjaBolehDisapu(long umurMs) {
        return umurMs > TTL_BERKAS_KERJA_MS;
    }

    static boolean sisaEnkripTmp(String nama) {
        return nama != null && nama.startsWith(PREFIX_ENCTMP) && nama.endsWith(".json");
    }

    // Audit 3618: urutan akses agar entri tertua bisa
    // digusur saat peta penuh (berkas baru tetap tercatat).
    private static final java.util.Map<String, Integer> GAGAL_IMPOR_DIGEST =
            new java.util.LinkedHashMap<>(16, 0.75f, true);

    static String sidikBerkas(java.io.File f) {
        try {
            java.security.MessageDigest md = Util.mdSha256();
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    md.update(buf, 0, n);
                }
            }
            byte[] d = md.digest();
            return Util.heks(d);
        } catch (Exception e) {

            try {
                if (f != null && f.isFile()) {
                    return "baca-gagal-" + f.getAbsolutePath().hashCode()
                            + "-" + f.length();
                }
            } catch (Exception ignored) {
            }
            return "";
        }
    }

    static boolean imporDiblokir(int gagal) {
        return gagal >= PinCrypto.MAX_GAGAL;
    }

    // Audit 3386: bendera intent pemilih berkas restore/impor —
    // tanpa FLAG_GRANT_PERSISTABLE_URI_PERMISSION, izin baca SAF
    // mati bersama proses dan dialog konfirmasi yang dihidupkan
    // lagi sesudah proses mati pasti gagal baca.
    static int flagIzinPemilihBerkas() {
        return Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
    }

    // Audit 3386: mode ambil izin persistable — hanya baca,
    // aplikasi tak pernah menulis ke berkas pilihan.
    static int modeIzinUriPersistable() {
        return Intent.FLAG_GRANT_READ_URI_PERMISSION;
    }

    static boolean startDitahanSaatTugasData(boolean tugasUi, boolean tugasData) {
        return tugasUi || tugasData;
    }

    // Audit 3395: impor yang berjalan di dalam runBusy-nya sendiri
    // tak boleh ditahan oleh flag tugasBerjalan miliknya sendiri
    // (runBusy memasang flag itu lewat CAS SEBELUM tugas jalan, jadi
    // penjaga lama selalu kena di jalur impor); hanya tugas DATA lain
    // yang menahan. Impor dari luar runBusy (sandi manual, dari
    // jalankanBg) memakai penjaga penuh seperti sebelum perbaikan.
    static boolean imporDitahan(boolean dariRunBusyImpor, boolean tugasUi,
            boolean tugasData) {
        if (dariRunBusyImpor) {
            return tugasData;
        }
        return startDitahanSaatTugasData(tugasUi, tugasData);
    }

    static synchronized int ambilGagalImpor(String sidik) {
        try {
            Integer v = GAGAL_IMPOR_DIGEST.get(sidik == null ? "" : sidik);
            return v == null ? 0 : v;
        } catch (Exception e) {
            return 0;
        }
    }

    private static final int MAKS_SIDIK_IMPOR = 128;

    static synchronized void simpanGagalImpor(String sidik, int gagal) {
        try {
            String k = sidik == null ? "" : sidik;
            if (gagal <= 0) {
                GAGAL_IMPOR_DIGEST.remove(k);
            } else {
                // Audit 3618: peta penuh menggusur entri
                // tertua, bukan menolak sidik baru diam-diam
                // (tebakan password berkas baru tak terbatas).
                // Audit 3734: entri terblokir tak digusur
                // selama masih ada entri belum terblokir -
                // 128 berkas dummy gagal sekali dulu mereset
                // blokir tebakan berkas korban.
                while (!GAGAL_IMPOR_DIGEST.containsKey(k)
                        && GAGAL_IMPOR_DIGEST.size() >= MAKS_SIDIK_IMPOR) {
                    String gusur = null;
                    String tertua = null;
                    for (java.util.Map.Entry<String, Integer> e
                            : GAGAL_IMPOR_DIGEST.entrySet()) {
                        if (tertua == null) {
                            tertua = e.getKey();
                        }
                        if (!imporDiblokir(e.getValue())) {
                            gusur = e.getKey();
                            break;
                        }
                    }
                    String target = gusur != null ? gusur : tertua;
                    if (target == null) {
                        break;
                    }
                    GAGAL_IMPOR_DIGEST.remove(target);
                }
                GAGAL_IMPOR_DIGEST.put(k, gagal);
            }
        } catch (Exception ignored) {
        }
    }

    static final String KEY_GAGAL_IMPOR_PETA = "impor_gagal_peta";

    static synchronized String kemasGagalImpor() {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : GAGAL_IMPOR_DIGEST.entrySet()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(e.getKey()).append(':').append(e.getValue().intValue());
        }
        return sb.toString();
    }

    static synchronized void pulihkanGagalImpor(String kemasan) {
        if (kemasan == null || kemasan.isEmpty()) {
            return;
        }
        for (String bagian : kemasan.split(",")) {
            int titik = bagian.indexOf(':');
            if (titik <= 0) {
                continue;
            }
            try {
                int nilai = Integer.parseInt(bagian.substring(titik + 1).trim());
                if (nilai > 0) {
                    String k = bagian.substring(0, titik);
                    if (GAGAL_IMPOR_DIGEST.containsKey(k)
                            || GAGAL_IMPOR_DIGEST.size() < MAKS_SIDIK_IMPOR) {
                        GAGAL_IMPOR_DIGEST.put(k, nilai);
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void pulihkanGagalImporDariPrefs() {
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            pulihkanGagalImpor(TgBackup.amanString(sp, KEY_GAGAL_IMPOR_PETA, ""));
        } catch (Exception ignored) {
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    private void simpanGagalImporKeduanya(String sidik, int gagal) {
        simpanGagalImpor(sidik, gagal);
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            sp.edit().putString(KEY_GAGAL_IMPOR_PETA, kemasGagalImpor()).commit();
        } catch (Exception ignored) {
        }
    }

    private volatile long exportPlainPada = 0;
    private Button installCertBtn;
    private Button shareCaBtn;
    private Button resetCertBtn;
    private Button updateBtn;
    private Button revertBtn;
    private Button updateWvBtn;
    private Button pilihBinBtn;
    private Button pilihWvBtn;
    private Button backupDbBtn;
    private Button restoreDbBtn;
    private Button backupTgBtn;
    private Button aboutBtn;
    private Button startStopBawah;
    private Button copyAdminBtn;
    private Button copyTgBtn;
    private Button showAdminBtn;
    private Button showTgBtn;
    private Button showPassBtn;
    private Button showDatabaseUrlBtn;
    private Button randomAdminBtn;
    private Button copyLoopbackBtn;
    private TextView adminStatus;
    private TextView tgStatus;
    private TextView adminError;
    private TextView tokenError;
    private TextView chatError;
    private TextView binShaError;
    private Button certInfoToggle;
    private TextView certHintView;
    private TextView httpsBadge;
    private TextView dataDirError;
    private TextView portError;
    private TextView databaseUrlError;
    private TextView labelDataDir;
    private TextView labelPort;
    private TextView labelAdmin;
    private TextView labelDatabaseUrl;
    private ProgressBar unduhBar;
    private android.content.res.ColorStateList warnaLabelBawaan;

    private static final String KEY_SEC_SERVER = "sec_buka_server";
    private static final String KEY_SEC_KEAMANAN = "sec_buka_keamanan";
    private static final String KEY_SEC_RAWAT = "sec_buka_rawat";
    private static final String KEY_SEC_TELEGRAM = "sec_buka_telegram";
    private static final String KEY_SEC_LOG = "sec_buka_log";

    private static final java.security.SecureRandom ACAK_DADU =
            new java.security.SecureRandom();

    private String bundledVersion = "?";
    private String bundledRaw = null;
    private String appVersion = "";
    private String lastShownStatus = "";
    private String lastShownVersion = "";
    private String lastVersiApp = "\0";
    private String lastVersiBin = "\0";
    private String lastVersiBundled = "\0";
    private String versiCache = "";
    private String lastShownNet = "";

    private String cacheUrlSet = "";
    private long cacheWaktuSet = 0;

    private String teksBerjalan = "";
    private String teksBerhenti = "";
    private String teksMulai = "";
    private String teksStop = "";
    private String teksSibuk = "";
    private String teksHttpsAktif = "";
    private String teksHttpsKosong = "";
    private String lastStartStopText = "";
    private String lastBusyText = "";
    private String lastShownBadge = "";
    private String lastUpdHint = "";
    private boolean lastUpdVisible = false;

    private boolean inputStartValid = true;
    // Audit 1478: memo kecocokan versi kini kelas bersama.
    private final MemoVersiCocok memoVersi = new MemoVersiCocok();

    private int tickCacheUbah = 0;
    private volatile boolean paksaCacheUbah = true;
    private String cacheUbahD = "";
    private String cacheUbahP = "";
    private String cacheUbahA = "";
    private String cacheUbahDb = "";

    private String lastStatusAdmin = "";
    private String lastStatusBot = "";

    private String msgFolderSalah = "";
    private String msgPortSalah = "";
    private String msgAdminSalah = "";
    private String msgDatabaseUrlSalah = "";
    private String msgTokenSalah = "";
    private String msgChatSalah = "";
    private String msgBinShaSalah = "";

    private final java.util.Map<TextView, Boolean> labelKotorCache =
            new java.util.IdentityHashMap<>();
    private boolean refreshActive = true;
    private volatile boolean uiBusy = false;

    // Statis (se-proses), bukan per-instance: rotasi menghancurkan
    // activity tetapi thread tugasnya terus berjalan — instance baru
    // harus melihat tugas itu masih berjalan (Audit 591).
    private static final AtomicBoolean tugasBerjalan = new AtomicBoolean(false);

    // Audit 3375: penyelesaian operasi yang mendarat di tengah
    // rotasi - statis (se-proses) seperti tugasBerjalan di atas:
    // uiPost instance lama membuang penyelesaian saat activity
    // mati, padahal rotasi hanya mengganti instance; slot-slot
    // ini menyimpan hasil operasi sampai instance baru
    // mengurasnya di onResume / saat serah-terima. Satu slot
    // per operasi; di-nol-kan saat diambil supaya pengurasan
    // kedua (onResume + serah-terima) tak bertindak ganda.
    private static volatile File restoreRotasiFile = null;
    private static volatile String restoreRotasiNama = null;
    private static volatile String eksporRotasiPath = null;
    private static volatile String eksporRotasiMime = null;
    private static volatile boolean eksporRotasiPlain = false;
    private static volatile int muatUlangRotasiPesan = 0;
    private static volatile File imporRotasiFile = null;
    private static volatile String imporRotasiCap = null;
    private static volatile String imporRotasiSidik = null;
    private static volatile String imporRotasiAlasan = null;
    private static volatile java.lang.ref.WeakReference<SettingsActivity> instanceAktif = null;

    // Audit 3375: penyelesaian latar hanya disimpan untuk
    // rotasi bila activity memang mati KARENA ganti konfigurasi
    // - Back (mati tanpa ganti konfigurasi) tetap membuang
    // seperti dulu, supaya pembatalan sungguhan tak dibangkitkan.
    static boolean perluSimpanRotasi(boolean mati, boolean gantiKonfigurasi) {
        return mati && gantiKonfigurasi;
    }

    private boolean pinCentangProgram = false;
    // Audit 1610: field cache kartu info ditulis tugas latar
    // dan dibaca UI thread — kini volatile agar bacaan UI tak
    // memakai nilai basi tanpa batas (pasangan stempel+isi).
    private volatile long lastWvCheck = 0;
    private volatile String wvLine = "";
    private volatile long lastDbCheck = 0;
    private volatile String dbLine = "";

    private volatile File[] cacheDaftarBackup = null;
    private volatile String cacheDaftarBackupDir = "";
    private volatile long cacheDaftarBackupAt = 0;
    private static final long DAFTAR_BACKUP_TTL_MS = 5_000;
    private volatile long lastStorageCheck = 0;
    private volatile String storageLine = "";
    private static final long WV_CHECK_MS = 10_000;
    private static final long DB_CHECK_MS = 5_000;
    private static final long STORAGE_CHECK_MS = 5_000;
    private static final long SYS_CHECK_MS = 5_000;
    private static final long CERT_CHECK_MS = 30_000;

    private static final AtomicBoolean heavyRunning = new AtomicBoolean(false);
    private volatile long lastSysCheck = 0;
    private volatile String sysLine = "";
    private volatile long lastCertCheck = 0;
    private volatile String certLine = "";
    private long lastUiLogRefresh = 0;
    private static final long BATTERY_CHECK_MS = 30_000;
    private volatile long lastBatteryCheck = 0;
    private volatile boolean needBatteryCached = false;

    private Boolean lastBatteryTampil = null;
    private Boolean lastExactAlarmTampil = null;

    private boolean pinBukaJalan = false;
    private boolean kontenTersegel = false;
    // Audit 3573: permintaan izin storage yang ditunda
    // sampai PIN lolos (cermin MainActivity Audit 3503).
    private boolean izinTertundaPin = false;

    @Override

    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {

        setTheme(R.style.Theme_TasirinVaultwardenHost);
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            mulaiUlangSetelahIzin = savedInstanceState.getBoolean(
                    STATE_MULAI_ULANG_IZIN, false);
            startTertundaDariPutaran = savedInstanceState.getBoolean(
                    STATE_START_TERTUNDA_PORT, false);
            String pathExport = savedInstanceState.getString(STATE_EXPORT_PLAIN_PATH);
            if (pathExport != null) {
                exportPlainTertunda = new File(pathExport);
                exportPlainPada = savedInstanceState.getLong(STATE_EXPORT_PLAIN_PADA, 0);
            }
            String pathImpor = savedInstanceState.getString(STATE_IMPOR_PATH);
            if (pathImpor != null) {
                imporTertundaFile = new File(pathImpor);
                imporTertundaCap = savedInstanceState.getString(STATE_IMPOR_CAP);
                imporTertundaSidik = savedInstanceState.getString(STATE_IMPOR_SIDIK);
            }
            String pathRestoreTg = savedInstanceState.getString(STATE_RESTORE_TG_PATH);
            if (pathRestoreTg != null) {
                restoreTgTertundaFile = new File(pathRestoreTg);
                restoreTgTertundaNama = savedInstanceState.getString(STATE_RESTORE_TG_NAMA);
                // Audit 3334: flag kepemilikan kunci ikut selamat -
                // Audit 3334: tanpa ini instance baru mengira kunci
                // Audit 3334: bebas padahal kunci statis masih dipegang
                // Audit 3334: "kepemilikan lama", dan konfirmasi lalu
                // Audit 3334: gagal CAS selamanya (guard onDestroy saja
                // Audit 3334: tak cukup).
                restoreTgKunciDipegang = savedInstanceState.getBoolean(
                        STATE_RESTORE_TG_KUNCI, false);
            }
            // Audit 1003: pengecualian penyapu salinan restore-pilih
            // ikut disimpan seperti keadaan tertunda lainnya (Audit
            // 852) — tanpa ini rekreasi activity menghapusnya dari
            // ingatan dan salinan yang sedang dibaca bisa tersapu.
            String pathRestorePilih = savedInstanceState.getString(
                    STATE_RESTORE_PILIH_PATH);
            if (pathRestorePilih != null) {
                // Audit 1013: pengecualian dihidupkan lagi (perilaku
                // Audit 1003) — restore pemilih berjalan di thread
                // pekerja, jadi pada rekreasi berproses-hidup salinan
                // bisa MASIH DIBACA instance lama dan tak boleh
                // dihapus di sini. Sisi yatimnya (proses mati di
                // tengah restore) ditutup oleh batas TTL pada
                // pengecualian di penyapu, bukan di sini.
                salinanRestorePilihAktif = new File(pathRestorePilih);
            }
            konfirmasiKunci = savedInstanceState.getString(STATE_KONFIRMASI_KUNCI);
            // Audit 3447: otorisasi PIN lama ikut rotasi
            // bersama dialog konfirmasinya - tanpa ini
            // dialog yang dipulihkan sesudah rotasi
            // ditolak pertahanan dalam matikanPin.
            // Audit 3496: otorisasi hanya dipulihkan bila
            // dialog konfirmasinya ikut pulih (konfirmasiKunci)
            // dan belum kedaluwarsa; selain itu ia yatim
            // (dialog ganti PIN/aksi tertunda hilang rotasi)
            // dan wajib gugur.
            pinLamaTerverifikasiPada = savedInstanceState.getLong(
                    STATE_PIN_LAMA_PADA, 0);
            pinLamaTerverifikasi = konfirmasiKunci != null
                    && PinGate.otorisasiPinLamaBerlaku(
                            savedInstanceState.getBoolean(
                                    STATE_PIN_LAMA_TERVERIFIKASI, false),
                            pinLamaTerverifikasiPada,
                            android.os.SystemClock.elapsedRealtime());
            // Audit 3575: sesi rahasia hanya pulih dalam
            // TTL (rotasi), cermin pinLamaTerverifikasi
            // Audit 3496 - proses mati lalu kembali
            // berjam-jam kemudian wajib verifikasi PIN
            // lama lagi, bukan terbuka oleh PIN biasa.
            rahasiaSesiTerbukaPada = savedInstanceState.getLong(
                    STATE_RAHASIA_SESI_PADA, 0);
            rahasiaSesiTerbuka = PinGate.otorisasiPinLamaBerlaku(
                    savedInstanceState.getBoolean(
                            STATE_RAHASIA_SESI_TERBUKA, false),
                    rahasiaSesiTerbukaPada,
                    android.os.SystemClock.elapsedRealtime());
            konfirmasiJudul = savedInstanceState.getString(STATE_KONFIRMASI_JUDUL);
            konfirmasiPesan = savedInstanceState.getString(STATE_KONFIRMASI_PESAN);
            String uriKonfirmasi = savedInstanceState.getString(STATE_KONFIRMASI_URI);
            konfirmasiUri = uriKonfirmasi == null ? null : Uri.parse(uriKonfirmasi);
        }
        TgBackup.healkanStringPrefs(this);
        TgBackup.migrateAutoPref(this);

        sapuCacheLatar();

        LogActivity.bersihkanClipBasiJikaAda(this);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_settings);
        segelKontenBilaPerlu();

        muatTampilan();
        pasangAksi();
        SharedPreferences sp = muatPreferensi();
        pasangSeksi();
        pasangListener();
        mulaiRefresh(sp);

    }

    private void muatTampilan() {
        dataDirInput = findViewById(R.id.dataDir);
        portInput = findViewById(R.id.port);
        adminTokenInput = findViewById(R.id.adminToken);
        databaseUrlInput = findViewById(R.id.databaseUrl);
        autoStartCheck = findViewById(R.id.autoStart);
        tgTokenInput = findViewById(R.id.tgToken);
        tgChatInput = findViewById(R.id.tgChat);
        tgAutoCheck = findViewById(R.id.tgAuto);
        backupPassInput = findViewById(R.id.backupPass);
        binShaInput = findViewById(R.id.binSha);
        pinInput = findViewById(R.id.pinInput);
        pinEnabledCheck = findViewById(R.id.pinEnabled);
        statusView = findViewById(R.id.status);
        versionView = findViewById(R.id.version);
        netInfoView = findViewById(R.id.netInfo);
        restartHint = findViewById(R.id.restartHint);
        updateHint = findViewById(R.id.updateHint);
        autoUpdateCb = findViewById(R.id.autoUpdate);
        autoUpdateWvCb = findViewById(R.id.autoUpdateWv);
        autoRestartCb = findViewById(R.id.autoRestart);
        logOpenBtn = findViewById(R.id.logOpen);
        settingsScroll = findViewById(R.id.settingsScroll);
        batteryRow = findViewById(R.id.batteryRow);
        exactAlarmRow = findViewById(R.id.exactAlarmRow);

        updateBtn = findViewById(R.id.update);
        revertBtn = findViewById(R.id.revert);
        updateWvBtn = findViewById(R.id.updateWv);
        pilihBinBtn = findViewById(R.id.pilihBin);
        pilihWvBtn = findViewById(R.id.pilihWv);
        if (pilihBinBtn != null) {
            pilihBinBtn.setOnClickListener(v -> pilihVersiDialog(true));
        }
        if (pilihWvBtn != null) {
            pilihWvBtn.setOnClickListener(v -> pilihVersiDialog(false));
        }
        backupDbBtn = findViewById(R.id.backupDb);
        restoreDbBtn = findViewById(R.id.restoreDb);
        batteryBtn = findViewById(R.id.batteryBtn);
        exactAlarmBtn = findViewById(R.id.exactAlarmBtn);
        backupTgBtn = findViewById(R.id.backupTg);
        restoreTgBtn = findViewById(R.id.restoreTg);
        copyUrlBtn = findViewById(R.id.copyUrl);
        exportCfgBtn = findViewById(R.id.exportCfg);
        importCfgBtn = findViewById(R.id.importCfg);
        installCertBtn = findViewById(R.id.installCert);
        showAdminBtn = findViewById(R.id.showAdmin);
        showTgBtn = findViewById(R.id.showTg);
        showPassBtn = findViewById(R.id.showPass);
        showDatabaseUrlBtn = findViewById(R.id.showDatabaseUrl);
        aboutBtn = findViewById(R.id.aboutBtn);
        startStopBawah = findViewById(R.id.startStopBawah);
        httpsBadge = findViewById(R.id.httpsBadge);
        dataDirError = findViewById(R.id.dataDirError);
        portError = findViewById(R.id.portError);
        labelDataDir = findViewById(R.id.labelDataDir);
        labelPort = findViewById(R.id.labelPort);
        labelAdmin = findViewById(R.id.labelAdmin);
        labelDatabaseUrl = findViewById(R.id.labelDatabaseUrl);
        unduhBar = findViewById(R.id.unduhBar);
        warnaLabelBawaan = labelDataDir.getTextColors();
        teksBerjalan = getString(R.string.running);
        teksBerhenti = getString(R.string.stopped);
        msgFolderSalah = getString(R.string.folder_error);
        msgPortSalah = getString(R.string.port_error);
        msgAdminSalah = getString(R.string.admin_error);
        msgDatabaseUrlSalah = getString(R.string.database_url_error);
        msgTokenSalah = getString(R.string.token_error);
        msgChatSalah = getString(R.string.chat_error);
        msgBinShaSalah = getString(R.string.bin_sha_error);
        teksMulai = getString(R.string.start);
        teksStop = getString(R.string.stop);
        teksSibuk = getString(R.string.busy_work);
        teksHttpsAktif = getString(R.string.https_badge_on);
        teksHttpsKosong = getString(R.string.https_badge_none);
        randomAdminBtn = findViewById(R.id.randomAdmin);
        copyLoopbackBtn = findViewById(R.id.copyLoopback);
        copyAdminBtn = findViewById(R.id.copyAdmin);
        copyTgBtn = findViewById(R.id.copyTg);
        adminStatus = findViewById(R.id.adminStatus);
        tgStatus = findViewById(R.id.tgStatus);
        adminError = findViewById(R.id.adminError);
        databaseUrlError = findViewById(R.id.databaseUrlError);
        tokenError = findViewById(R.id.tokenError);
        chatError = findViewById(R.id.chatError);
        binShaError = findViewById(R.id.binShaError);
        awaliGalat(adminError, R.string.admin_error);
        awaliGalat(databaseUrlError, R.string.database_url_error);
        awaliGalat(tokenError, R.string.token_error);
        awaliGalat(chatError, R.string.chat_error);
        awaliGalat(binShaError, R.string.bin_sha_error);
        certInfoToggle = findViewById(R.id.certInfoToggle);
        certHintView = findViewById(R.id.certHint);
    }

    private void pasangAksi() {
        startStopBawah.setOnClickListener(v -> aksiStartStop());
        updateBtn.setOnClickListener(v -> mintaAksesDestruktif(
                () -> runBusy(this::checkForUpdate)));
        revertBtn.setOnClickListener(v -> confirmDestruktif(KUNCI_KONFIRM_RESET_BINARY,
                getString(R.string.reset_binary),
                getString(R.string.reset_biner_pesan),
                () -> runBusy(this::revertToBundled), null));
        installCertBtn.setOnClickListener(v -> installCertificate());
        shareCaBtn = findViewById(R.id.shareCa);
        if (shareCaBtn != null) {
            shareCaBtn.setOnClickListener(v -> bagikanCa());
        }
        resetCertBtn = findViewById(R.id.resetCert);
        if (resetCertBtn != null) {
            resetCertBtn.setOnClickListener(v -> confirmDestruktif(KUNCI_KONFIRM_RESET_SERTIFIKAT,
                    getString(R.string.reset_sert_judul),
                    getString(R.string.reset_sert_pesan),
                    () -> runBusy(this::resetSertifikat), null));
        }
        updateWvBtn.setOnClickListener(v -> runWebVaultUpdate(true));
        backupDbBtn.setOnClickListener(v -> mintaAksesDestruktif(() -> {
            String dir = dataDirInput.getText() == null ? ""
                    : dataDirInput.getText().toString();
            runBusy(() -> backupDatabase(dir));
        }));
        restoreDbBtn.setOnClickListener(v -> pickRestoreFile());
        batteryBtn.setOnClickListener(v -> requestBatteryExemption());
        exactAlarmBtn.setOnClickListener(v -> requestExactAlarmPermission());
        backupTgBtn.setOnClickListener(v -> mintaAksesDestruktif(
                () -> runBusy(() -> {
            try {
                String msg = TgBackup.backupNow(SettingsActivity.this);
                toast(msg);
                appendUiLog("[tg] " + msg);
            } catch (Exception e) {
                String ramah = TgBackup.pesanGalatBackup(e);
                toast(ramah);
                appendUiLog("[tg] " + ramah + " (" + e + ")");
            }
        })));
        ImageButton settingsBackBtn = findViewById(R.id.settingsBack);
        if (settingsBackBtn != null) {
            settingsBackBtn.setOnClickListener(v -> finish());
        }
        logOpenBtn.setOnClickListener(v -> startActivity(new Intent(this, LogActivity.class)));
        restoreTgBtn.setOnClickListener(v -> restoreFromTelegram());
        copyUrlBtn.setOnClickListener(v -> copyLocalUrl());
        if (netInfoView != null) {
            netInfoView.setOnClickListener(v -> copyLocalUrl());
        }
        copyLoopbackBtn.setOnClickListener(v -> salinTeks("https://127.0.0.1:"
                + portEfektifUntukSalin(), getString(R.string.url_lokal_disalin)));
        randomAdminBtn.setOnClickListener(v -> mintaAksesRahasia(() -> {
            adminTokenInput.setText(buatTokenAcak(ACAK_DADU));
            toast(getString(R.string.acak_dibuat));
        }));
        exportCfgBtn.setOnClickListener(v -> mintaExport());
        importCfgBtn.setOnClickListener(v -> pickImportFile());
        showAdminBtn.setOnClickListener(v -> mintaTampilRahasia(adminTokenInput, showAdminBtn));
        showDatabaseUrlBtn.setOnClickListener(v -> mintaTampilRahasia(databaseUrlInput, showDatabaseUrlBtn));
        showTgBtn.setOnClickListener(v -> mintaTampilRahasia(tgTokenInput, showTgBtn));
        showPassBtn.setOnClickListener(v -> mintaTampilRahasia(backupPassInput, showPassBtn));
        if (copyAdminBtn != null) {
            copyAdminBtn.setOnClickListener(v -> mintaSalinToken(
                    () -> salinTeks(adminTokenInput.getText().toString(),
                            getString(R.string.admin_token))));
        }
        if (copyTgBtn != null) {
            copyTgBtn.setOnClickListener(v -> mintaSalinToken(
                    () -> salinTeks(tgTokenInput.getText().toString(),
                            getString(R.string.label_bot_token))));
        }
        if (certInfoToggle != null) {
            certInfoToggle.setOnClickListener(v -> {
                boolean buka = certHintView != null
                        && certHintView.getVisibility() != View.VISIBLE;
                if (certHintView != null) {
                    certHintView.setVisibility(buka ? View.VISIBLE : View.GONE);
                }
                certInfoToggle.setText(getString(buka
                        ? R.string.cert_info_tutup : R.string.cert_info_buka));
            });
        }
        aboutBtn.setOnClickListener(v -> showAboutDialog());
    }

    private SharedPreferences muatPreferensi() {
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        dataDirInput.setText(TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar()));
        portInput.setText(ServerService.effectivePort(sp));
        adminTokenInput.setText(TgBackup.amanString(sp, ServerService.KEY_ADMIN_TOKEN, ""));
        databaseUrlInput.setText(TgBackup.amanString(sp, ServerService.KEY_DATABASE_URL, ""));
        autoStartCheck.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_START, false));
        // Audit 2977: tulis hanya bila belum true - dulu
        // penulisan prefs ke disk terjadi tanpa syarat pada
        // tiap layar Pengaturan dibuka walau nilainya tak
        // berubah sama sekali.
        if (!sp.getBoolean(ServerService.KEY_HTTPS, false)) {
            sp.edit().putBoolean(ServerService.KEY_HTTPS, true).apply();
        }
        tgTokenInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, ""));
        tgChatInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, ""));
        tgAutoCheck.setChecked(TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false));
        autoUpdateCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE, false));
        autoUpdateWvCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE_WV, false));
        autoRestartCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_RESTART_UPDATE, false));
        backupPassInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, ""));
        binShaInput.setText(TgBackup.amanString(sp, ServerService.KEY_BIN_SHA, ""));

        try {
            final android.content.Context appPin = getApplicationContext();
            Util.jalankanPin(() -> PinGate.kuatkanHashDini(appPin));
        } catch (Exception ignored) {
        }
        bersihkanPin(pinInput);
        pinEnabledCheck.setChecked(TgBackup.amanBoolean(sp, PinGate.KEY_PIN_ON, false));
        dasarDataDir = dataDirInput.getText().toString();
        dasarPort = portInput.getText().toString();
        dasarAdmin = adminTokenInput.getText().toString();
        dasarDatabaseUrl = databaseUrlInput.getText().toString();
        dasarSandiBackup = backupPassInput.getText().toString();
        return sp;
    }

    private void pasangSeksi() {
        pasangSeksi(R.id.headerServer, R.id.bodyServer, R.id.chevronServer, KEY_SEC_SERVER);
        pasangSeksi(R.id.headerKeamanan, R.id.bodyKeamanan, R.id.chevronKeamanan, KEY_SEC_KEAMANAN);
        pasangSeksi(R.id.headerRawat, R.id.bodyRawat, R.id.chevronRawat, KEY_SEC_RAWAT);
        pasangSeksi(R.id.headerTelegram, R.id.bodyTelegram, R.id.chevronTelegram, KEY_SEC_TELEGRAM);
        pasangSeksi(R.id.headerLog, R.id.bodyLog, R.id.chevronLog, KEY_SEC_LOG);
        pasangChip(R.id.navServer, R.id.headerServer, R.id.bodyServer, R.id.chevronServer, KEY_SEC_SERVER);
        pasangChip(R.id.navKeamanan, R.id.headerKeamanan, R.id.bodyKeamanan, R.id.chevronKeamanan,
                KEY_SEC_KEAMANAN);
        pasangChip(R.id.navRawat, R.id.headerRawat, R.id.bodyRawat, R.id.chevronRawat, KEY_SEC_RAWAT);
        pasangChip(R.id.navTelegram, R.id.headerTelegram, R.id.bodyTelegram, R.id.chevronTelegram,
                KEY_SEC_TELEGRAM);
        pasangChip(R.id.navLog, R.id.headerLog, R.id.bodyLog, R.id.chevronLog, KEY_SEC_LOG);
        segarkanLabelVersi();
    }

    private void pasangListener() {
        autoStartCheck.setOnCheckedChangeListener((CompoundButton b, boolean checked) ->
                getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                        .putBoolean(ServerService.KEY_AUTO_START, checked).apply());
        tgAutoCheck.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            SharedPreferences spTg = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);

            boolean lama = TgBackup.amanBoolean(spTg, TgBackup.KEY_TG_AUTO, false);
            spTg.edit().putBoolean(TgBackup.KEY_TG_AUTO, checked).apply();
            TgBackup.schedule(SettingsActivity.this, checked);
            if (lama != checked) {
                toast(getString(checked ? R.string.backup_auto_aktif : R.string.backup_auto_mati));
            }
        });
        // Audit 3490: sakelar auto-update wajib langsung
        // menjadwalkan/membatalkan alarm cek berkala -
        // dulu hanya menulis pref, jadi menyalakan di
        // Settings tak memasang alarm sampai aplikasi dibuat
        // ulang/reboot dan mematikan meninggalkan alarm lama
        // yang tetap bangun + mengumumkan. jadwalkanCekBerkala
        // membaca kedua sakelar dan membatalkan bila keduanya
        // mati (Audit 2858).
        autoUpdateCb.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(ServerService.KEY_AUTO_UPDATE, checked).apply();
            AutoUpdate.jadwalkanCekBerkala(SettingsActivity.this);
        });
        autoUpdateWvCb.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(ServerService.KEY_AUTO_UPDATE_WV, checked).apply();
            AutoUpdate.jadwalkanCekBerkala(SettingsActivity.this);
        });
        autoRestartCb.setOnCheckedChangeListener((CompoundButton b, boolean checked) ->
                getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                        .putBoolean(ServerService.KEY_AUTO_RESTART_UPDATE, checked).apply());
        tgTokenInput.addTextChangedListener(new SimpleTextWatcher(TgBackup.KEY_TG_TOKEN));
        tgChatInput.addTextChangedListener(new SimpleTextWatcher(TgBackup.KEY_TG_CHAT));

        tgTokenInput.addTextChangedListener(onTextChanged(this::scheduleBotDebounced));
        tgChatInput.addTextChangedListener(onTextChanged(this::scheduleBotDebounced));
        // Audit 2826: sandi backup TIDAK ikut watcher tulis
        // tertunda - jeda ketik >400 ms akan menyimpan awalan
        // sandi ke prefs dan backup otomatis bisa terenkripsi
        // dengan awalan itu. Sandi disimpan hanya pada momen
        // sengaja lewat simpanPengaturanValid/blok simpan Start.
        binShaInput.addTextChangedListener(new SimpleTextWatcher(ServerService.KEY_BIN_SHA));
        binShaInput.addTextChangedListener(onTextChanged(this::validasiInline));
        dataDirInput.addTextChangedListener(onTextChanged(this::validasiInline));
        portInput.addTextChangedListener(onTextChanged(this::validasiInline));
        adminTokenInput.addTextChangedListener(onTextChanged(this::validasiInline));
        databaseUrlInput.addTextChangedListener(onTextChanged(this::validasiInline));
        tgTokenInput.addTextChangedListener(onTextChanged(this::validasiInline));
        tgChatInput.addTextChangedListener(onTextChanged(this::validasiInline));
        validasiInline();
        pinInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                pinSeq++;
                // Audit 2957: perubahan field membatalkan
                // aktivasi yang sedang menghitung hash -
                // tanpa ini hash PIN yang lama tetap
                // terpasang walau field sudah berubah.
                synchronized (kunciAktifPin) {
                    epAktifPin++;
                }

                if (pinTunda != null) {
                    ui.removeCallbacks(pinTunda);
                    pinTunda = null;
                    // Audit 3056: array ketikan sebelumnya
                    // ikut di-nol-kan, bukan yatim di heap.
                    buangPinTertunda();
                }
                java.util.concurrent.Future<?> basi = pinPending;
                if (basi != null && !basi.isDone()) {
                    basi.cancel(false);
                }

                // Audit 2799: dialog ganti PIN hanya ditawarkan
                // untuk kandidat yang lolos aturan pasang baru
                // (dulu panjang >= 4 saja, jadi PIN lemah seperti
                // 1234 tetap ditawari dialog konfirmasi).
                if (!Util.pinBaruValid(s.toString())) {

                    return;
                }
                // Audit 2801: kandidat menyeberang sebagai
                // char[] yang bisa di-nol-kan sesudah pakai,
                // bukan String abadi di heap.
                final char[] pin = s.toString().toCharArray();
                final int seq = pinSeq;
                pinTertundaArray = pin;
                pinTunda = () -> {

                    pinTunda = null;
                    // Audit 3056: runnable berjalan - array
                    // ini tanggung jawab runnable (dan
                    // kandidat sesudahnya), bukan lagi
                    // array tertunda.
                    if (pinTertundaArray == pin) {
                        pinTertundaArray = null;
                    }
                    if (seq != pinSeq) {
                        java.util.Arrays.fill(pin, '\0');
                        return;
                    }

                    final boolean pinAktif = pinEnabledCheck != null
                            && pinEnabledCheck.isChecked();
                    if (!pinAktif) {
                        java.util.Arrays.fill(pin, '\0');
                        return;
                    }

                    if (java.util.Arrays.equals(pin, pinGantiKandidat)) {
                        java.util.Arrays.fill(pin, '\0');
                        return;
                    }
                    // Audit 3056: kandidat lama di-nol-kan
                    // sebelum ditimpa, bukan yatim di heap.
                    buangKandidatPin();
                    pinGantiKandidat = pin;
                    if (!bolehDialogPin(pinDialogBoleh, isFinishing(), isDestroyed())) {

                        buangKandidatPin();
                        return;
                    }
                    // Audit 3447: dialog ganti PIN hanya
                    // boleh tampil sesudah PIN lama
                    // diverifikasi - grace saja tak cukup.
                    if (!bolehUbahPin()) {
                        mintaVerifikasiPinLama(() -> tampilkanDialogGantiPin(pin, seq),
                                () -> {
                                    buangKandidatPin();
                                    bersihkanPin(pinInput);
                                });
                        return;
                    }
                    tampilkanDialogGantiPin(pin, seq);
                };
                ui.postDelayed(pinTunda, 800);
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        pinEnabledCheck.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            if (pinCentangProgram) {
                return;
            }
            if (pinAktifJalan) {

                pinCentangProgram = true;
                b.setChecked(true);
                pinCentangProgram = false;
                return;
            }
            if (!checked) {

                pinCentangProgram = true;
                b.setChecked(true);
                pinCentangProgram = false;
                // Audit 3447: matikan PIN hanya boleh
                // ditawarkan sesudah PIN lama
                // diverifikasi - grace saja tak cukup.
                if (!bolehUbahPin()) {
                    mintaVerifikasiPinLama(() -> confirm(KUNCI_KONFIRM_PIN_OFF,
                            getString(R.string.pin_off_judul), getString(R.string.pin_off_pesan),
                            this::matikanPinTerkonfirmasi,
                            () -> pinLamaTerverifikasi = false),
                            () -> pinLamaTerverifikasi = false);
                    return;
                }
                confirm(KUNCI_KONFIRM_PIN_OFF,
                        getString(R.string.pin_off_judul), getString(R.string.pin_off_pesan),
                        this::matikanPinTerkonfirmasi,
                        () -> pinLamaTerverifikasi = false);
                return;
            }
            // Audit 3619: centang bisa desinkron dari prefs
            // (PIN dinyalakan lewat bot selagi Settings
            // terbuka) - aktivasi yang menimpa hash PIN
            // aktif wajib verifikasi PIN lama dulu.
            if (aktivasiPinPerluVerifikasiLama(
                    TgBackup.amanBoolean(getSharedPreferences(
                            ServerService.PREFS, MODE_PRIVATE),
                            PinGate.KEY_PIN_ON, false),
                    bolehUbahPin())) {
                pinCentangProgram = true;
                b.setChecked(false);
                pinCentangProgram = false;
                mintaVerifikasiPinLama(() -> {
                            // Audit 3729: sesudah verifikasi,
                            // centang disinkronkan ke prefs dan
                            // otorisasi sekali pakai dihabiskan
                            // - toast saja dulu meninggalkan
                            // centang mati padahal PIN aktif dan
                            // sisa TTL otorisasi membuka salin
                            // token/matikan PIN tanpa verifikasi
                            // lagi.
                            pinLamaTerverifikasi = false;
                            rahasiaSesiTerbuka = false;
                            pinCentangProgram = true;
                            b.setChecked(
                                    centangPinSesudahDesinkron(
                                            TgBackup.amanBoolean(
                                                    getSharedPreferences(
                                                            ServerService.PREFS,
                                                            MODE_PRIVATE),
                                                    PinGate.KEY_PIN_ON,
                                                    false)));
                            pinCentangProgram = false;
                            toast(getString(R.string.pin_aktif));
                        },
                        () -> pinLamaTerverifikasi = false);
                return;
            }
            String fieldPin = pinInput.getText() == null ? ""
                    : pinInput.getText().toString();
            // Audit 2799: gerbang pasang PIN disamakan dengan
            // aturan bot (pinKataValid) + batas atas - dulu
            // panjang >= 4 saja, jadi "    " dan "aaaa" sah.
            if (!Util.pinBaruValid(fieldPin)) {

                toast(getString(R.string.pin_lemah));
                pinCentangProgram = true;
                b.setChecked(false);
                pinCentangProgram = false;
                return;
            }

            if (pinTunda != null) {
                ui.removeCallbacks(pinTunda);
                pinTunda = null;
                // Audit 3056: array tertunda ikut
                // di-nol-kan saat dibatalkan.
                buangPinTertunda();
            }
            java.util.concurrent.Future<?> basiAktif = pinPending;
            if (basiAktif != null && !basiAktif.isDone()) {
                basiAktif.cancel(false);
            }

            pinSeq++;

            buangKandidatPin();
            // Audit 2801: yang menyeberang ke thread
            // latar adalah char[] yang di-nol-kan
            // sesudah hash, bukan String abadi.
            final char[] pinBaru = fieldPin.toCharArray();
            final int epAktif;
            synchronized (kunciAktifPin) {
                epAktif = ++epAktifPin;
            }
            pinAktifJalan = true;
            toast(getString(R.string.pin_diproses));
            boolean masuk = Util.jalankanPin(() -> {
                String hasil;
                try {
                    hasil = PinCrypto.hash(pinBaru);
                } catch (Exception e) {
                    hasil = null;
                }
                java.util.Arrays.fill(pinBaru, '\0');
                if (hasil == null) {
                    pinAktifJalan = false;
                    ui.post(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        pinCentangProgram = true;
                        pinEnabledCheck.setChecked(false);
                        pinCentangProgram = false;
                        toast(getString(R.string.pin_proses_gagal));
                    });
                    return;
                }

                boolean diterapkan;
                synchronized (kunciAktifPin) {
                    diterapkan = aktivasiPinMasihBerlaku(epAktif, epAktifPin);
                    if (diterapkan) {
                        synchronized (PinGate.KUNCI_PERCOBAAN) {
                            // Audit 1668: kredensial baru mulai
                            // bersih — penghitung gagal + stempel
                            // kunci warisan PIN lama dibuang di
                            // edit yang sama (di dalam kunci
                            // percobaan, oleh pemilik yang lolos
                            // gerbang Settings).
                            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE)
                                    .edit().putString(PinGate.KEY_PIN_HASH, hasil)
                                    .putBoolean(PinGate.KEY_PIN_ON, true)
                                    .remove(PinGate.KEY_GAGAL)
                                    .remove(PinGate.KEY_KUNCI_SAMPAI)
                                    .remove(PinGate.KEY_KUNCI_ELAPSED)
                                    .apply();
                        }
                    }
                }
                pinAktifJalan = false;
                if (!diterapkan) {

                    ui.post(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        pinCentangProgram = true;
                        pinEnabledCheck.setChecked(false);
                        pinCentangProgram = false;
                    });
                    return;
                }
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    pinCentangProgram = true;
                    pinEnabledCheck.setChecked(true);
                    pinCentangProgram = false;
                    toast(getString(R.string.pin_aktif));
                });
            });

            if (!masuk) {
                java.util.Arrays.fill(pinBaru, '\0');
                pinAktifJalan = false;
                pinCentangProgram = true;
                pinEnabledCheck.setChecked(false);
                pinCentangProgram = false;
                toast(getString(R.string.pin_proses_gagal));
            }
        });
    }

    // Audit 3573: dialog izin sistem hanya boleh tampil
    // bila PIN tak menahan konten.
    static boolean izinBolehDiminta(boolean pinMenahan) {
        return !pinMenahan;
    }

    // Audit 3731: izin tertunda disiram begitu PIN tak
    // lagi menahan, lewat jalur mana pun segel terbuka.
    static boolean izinTertundaBolehDisiram(boolean pinMenahan) {
        return !pinMenahan;
    }

    private void mintaIzinStorage() {
        StoragePerm.mintaIzinBilaPerlu(this,
                TgBackup.amanString(
                        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE),
                        ServerService.KEY_DATA_DIR,
                        ServerService.dataDirBawaanSegar()),
                REQ_WRITE);
    }

    private void mulaiRefresh(SharedPreferences sp) {
        // Audit 3573: dulu izin diminta di sini tanpa
        // syarat - dialog sistem tampil di atas konten
        // tersegel PIN dan menghabiskan jatah minta-sekali
        // Android sebelum pengguna tahu konteksnya.
        if (izinBolehDiminta(pinMenahanKonten())) {
            mintaIzinStorage();
        } else {
            izinTertundaPin = true;
        }

        bundledVersion = Updater.readBundledVersionLabel(this);
        bundledRaw = Updater.readBundledVersionRaw(this);
        try {
            appVersion = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        ui.post(refreshLoop);

        Util.jalankanCek(this::autoUpdateCheck);

        TgBackup.schedule(this, TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false));

        TgBot.schedule(this);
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
        sapuCacheLatar();
        refreshActive = true;
        paksaCacheUbah = true;
        // Audit 797: pin bisa diganti/dilepas dari bot selagi Settings di
        // latar — segarkan label tombol versi agar tak tampil basi.
        segarkanLabelVersi();
        maybeShowPinLock();
        ui.removeCallbacks(refreshLoop);
        ui.post(refreshLoop);
        // Audit 3375: instance ini kini yang hidup - catat
        // untuk serah-terima operasi yang selesai saat
        // rotasi, walau pengurasannya menunggu PIN.
        instanceAktif = new java.lang.ref.WeakReference<>(this);
        // Audit 3666: aksi tertunda resume (retry start
        // rotasi, dialog impor/restore/konfirmasi, kuras
        // slot rotasi termasuk share-chooser ekspor)
        // hanya jalan/tampil sesudah PIN lolos, cermin
        // MainActivity Audit 3503 - dulu saveAndStart
        // menyalakan server dan dialog tampil di
        // belakang/di atas layar PIN. Penanda tertunda
        // SENGAJA tak dibersihkan di sini: onResume
        // sesudah hasil PIN yang menjalankannya.
        if (!aksiTertundaResumeBolehJalan(pinMenahanKonten())) {
            return;
        }

        // Audit 3396: gerbang retry rotasi disamakan dengan
        // Audit 3396: MainActivity.onResume (Audit 3388) - server
        // Audit 3396: yang sudah jalan membatalkan retry supaya
        // Audit 3396: cek port susulan tak menampilkan dialog
        // Audit 3396: "Port dipakai" palsu. Penanda dibersihkan
        // Audit 3396: dulu apa pun hasilnya, seperti di MainActivity.
        boolean retryRotasi = MainActivity.retryRotasiPerluJalan(
                startTertundaDariPutaran, ServerService.running);
        startTertundaDariPutaran = false;
        if (retryRotasi) {
            saveAndStart();
        }

        // Dialog password impor yang terputus rotasi ditampilkan lagi
        // (Audit 592); berkas temp-nya sengaja tak dihapus saat dismiss
        // karena perubahan konfigurasi.
        if (imporTertundaFile != null) {
            File fImpor = imporTertundaFile;
            String capImpor = imporTertundaCap;
            String sidikImpor = imporTertundaSidik;
            if (fImpor.isFile()) {
                // Penanda SENGAJA tak dibersihkan di sini: sapuan cache
                // harus terus mengecualikan berkas ini sampai dialog
                // tampil lagi dan memasang penandanya sendiri
                // (Audit 595).
                tanyaPasswordImpor(fImpor, capImpor,
                        getString(R.string.config_terenkripsi_tanya), sidikImpor);
            } else {
                imporTertundaFile = null;
                imporTertundaCap = null;
                imporTertundaSidik = null;
            }
        }
        if (restoreTgTertundaFile != null) {
            File fTg = restoreTgTertundaFile;
            String namaTg = restoreTgTertundaNama;
            if (fTg.isFile()) {
                tanyaRestoreTelegram(fTg, namaTg);
            } else {
                restoreTgTertundaFile = null;
                restoreTgTertundaNama = null;
            }
        }
        if (konfirmasiKunci != null && !konfirmasiTampil) {
            Runnable aksi = aksiKonfirmasi(konfirmasiKunci);
            if (aksi != null) {
                // Audit 3447: dialog PIN-off yang dipulihkan
                // membawa otorisasi sekali pakai - bila
                // pengguna membatalkannya, otorisasi wajib
                // ikut gugur supaya uncheck berikutnya tak
                // lolos tanpa verifikasi PIN lama lagi.
                if (KUNCI_KONFIRM_PIN_OFF.equals(konfirmasiKunci)) {
                    confirm(konfirmasiKunci, konfirmasiJudul, konfirmasiPesan,
                            aksi, () -> pinLamaTerverifikasi = false);
                } else {
                    // Audit 3667: konfirmasi pulihan
                    // (restore/impor/ekspor/reset) tak
                    // tampil/jalan hanya berbekal grace.
                    confirmDestruktif(konfirmasiKunci, konfirmasiJudul,
                            konfirmasiPesan, aksi, null);
                }
            } else {
                konfirmasiKunci = null;
                konfirmasiJudul = null;
                konfirmasiPesan = null;
                konfirmasiUri = null;
            }
        }
        // Audit 3375: kuras slot yang sudah terisi
        // sebelum resume (instanceAktif dicatat di atas,
        // sebelum gerbang PIN Audit 3666).
        selesaikanOperasiRotasi();
    }

    // Audit 3666: aksi tertunda onResume hanya boleh
    // jalan/tampil bila PIN tak menahan konten.
    static boolean aksiTertundaResumeBolehJalan(boolean pinMenahan) {
        return !pinMenahan;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        outState.putBoolean(STATE_MULAI_ULANG_IZIN, mulaiUlangSetelahIzin);
        outState.putBoolean(STATE_START_TERTUNDA_PORT, startTertundaPort);
        File pendingExport = exportPlainTertunda;
        if (pendingExport != null) {
            outState.putString(STATE_EXPORT_PLAIN_PATH, pendingExport.getAbsolutePath());
            outState.putLong(STATE_EXPORT_PLAIN_PADA, exportPlainPada);
        }
        if (imporTertundaFile != null) {
            outState.putString(STATE_IMPOR_PATH, imporTertundaFile.getAbsolutePath());
            outState.putString(STATE_IMPOR_CAP, imporTertundaCap);
            outState.putString(STATE_IMPOR_SIDIK, imporTertundaSidik);
        }
        if (restoreTgTertundaFile != null) {
            outState.putString(STATE_RESTORE_TG_PATH,
                    restoreTgTertundaFile.getAbsolutePath());
            outState.putString(STATE_RESTORE_TG_NAMA, restoreTgTertundaNama);
            outState.putBoolean(STATE_RESTORE_TG_KUNCI, restoreTgKunciDipegang);
        }
        File salinanAktif = salinanRestorePilihAktif;
        if (salinanAktif != null) {
            outState.putString(STATE_RESTORE_PILIH_PATH,
                    salinanAktif.getAbsolutePath());
        }
        if (konfirmasiKunci != null) {
            outState.putString(STATE_KONFIRMASI_KUNCI, konfirmasiKunci);
            outState.putString(STATE_KONFIRMASI_JUDUL, konfirmasiJudul);
            outState.putString(STATE_KONFIRMASI_PESAN, konfirmasiPesan);
            if (konfirmasiUri != null) {
                outState.putString(STATE_KONFIRMASI_URI, konfirmasiUri.toString());
            }
        }
        outState.putBoolean(STATE_PIN_LAMA_TERVERIFIKASI, pinLamaTerverifikasi);
        outState.putLong(STATE_PIN_LAMA_PADA, pinLamaTerverifikasiPada);
        outState.putBoolean(STATE_RAHASIA_SESI_TERBUKA, rahasiaSesiTerbuka);
        outState.putLong(STATE_RAHASIA_SESI_PADA, rahasiaSesiTerbukaPada);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Audit 3664: masking rahasia yang dibuka wajib
        // pulih tiap activity jeda (Home, layar PIN,
        // rotasi) - dulu token tetap polos berjam-jam
        // dan terbaca dalam grace/PIN masuk berikutnya
        // tanpa PIN lama.
        pulihkanMaskingRahasia();
        siramTulisTertunda();

        simpanPengaturanValid();
        simpanPortTertundaBilaSelesai();
        refreshActive = false;
        ui.removeCallbacks(refreshLoop);
        ui.removeCallbacks(validasiKanonikRunnable);
    }

    // Nilai input sebagaimana dimuat terakhir (muatPreferensi) atau
    // disimpan terakhir. simpanPengaturanValid hanya menulis field yang
    // BENAR-BENAR diubah user sejak itu — field yang tak disentuh tak
    // boleh menimpa perubahan eksternal (mis. prefs hasil restore bot)
    // dengan nilai tampilan yang sudah basi (Audit 588).
    private String dasarDataDir, dasarPort, dasarAdmin, dasarDatabaseUrl;
    private String dasarSandiBackup;

    static boolean berubahDariDasar(String teks, String dasar) {
        return dasar == null || !teks.equals(dasar);
    }

    // Audit 3353: edit port yang ditahan #3315 hanya boleh
    // Audit 3353: ditulis ke prefs bila activity benar-benar
    // Audit 3353: mati: ui.post penyelesaian cek kembali dini
    // Audit 3353: (isFinishing) tanpa start, jadi tak ada Start
    // Audit 3353: yang akan memakai port setengah jalan.
    // Audit 3353: Rotasi bukan mati (finishing false) - edit
    // Audit 3353: diulang lewat startTertundaDariPutaran di
    // Audit 3353: onResume. Restore yang mendarat di tengah cek
    // Audit 3353: dihormati seperti simpanPengaturanValid -
    // Audit 3353: port hasil restore tak ditimpa edit ketikan
    // Audit 3353: yang sudah basi.
    static boolean portTertundaPerluDisimpan(boolean cekBerjalan, boolean finishing,
            boolean restoreJalan, String port, String dasarPort, String galat) {
        return cekBerjalan && finishing && !restoreJalan && galat == null
                && berubahDariDasar(port, dasarPort);
    }

    private void simpanPengaturanValid() {
        if (TgBackup.restoreJalan()) {
            return;
        }
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        SharedPreferences.Editor ed = null;
        // Audit 3667: akses sesi dinilai sekali di awal -
        // perubahan folder/port tanpa sesi PIN lama
        // ditolak dan field dipulihkan, cermin field
        // rahasia Audit 3481 di bawah.
        boolean aksesRahasia = bolehAksesRahasia();
        String dataDir = dataDirInput.getText().toString();
        if (dasarDataDir != null && berubahDariDasar(dataDir, dasarDataDir)
                && !aksesRahasia && !pinLamaVerifikasiJalan) {
            dataDir = dasarDataDir;
            dataDirInput.setText(dataDir);
            toast(getString(R.string.pin_lama_wajib_destruktif));
        } else if (aksesRahasia && berubahDariDasar(dataDir, dasarDataDir)
                && galatFolder(dataDir, msgFolderSalah) == null) {
            ed = tulisBilaBeda(ed, sp, ServerService.KEY_DATA_DIR,
                    ServerService.amankanDataDir(dataDir));
        }
        String port = portInput.getText().toString();
        if (!startTertundaPort && dasarPort != null
                && berubahDariDasar(port, dasarPort) && !aksesRahasia
                && !pinLamaVerifikasiJalan) {
            port = dasarPort;
            portInput.setText(port);
            toast(getString(R.string.pin_lama_wajib_destruktif));
        }
        // Audit 3315: saat cek port latar berjalan, port di prefs
        // Audit 3315: adalah port YANG DICEK - jangan timpa dengan
        // Audit 3315: edit field yang belum dicek; ServerService.start
        // Audit 3315: di ujung cek membaca prefs, jadi edit itu akan
        // Audit 3315: menjalankan server di port yang tak dicek.
        // Audit 3315: dasarPort juga tak disegarkan, supaya edit
        // Audit 3315: tersimpan di jeda berikutnya sesudah cek selesai
        // Audit 3315: (bendera dibersihkan di semua ujung cek).
        if (!startTertundaPort && aksesRahasia
                && berubahDariDasar(port, dasarPort)
                && galatPort(port, msgPortSalah) == null) {
            String p = port.trim();
            ed = tulisBilaBeda(ed, sp, ServerService.KEY_PORT,
                    p.isEmpty() ? DEFAULT_PORT : p);
        }
        // Audit 3481: perubahan field rahasia hanya
        // disimpan bila sesi ini sudah membuka rahasia
        // lewat PIN lama; selain itu perubahan ditolak
        // dan field dipulihkan ke nilai dasar agar
        // penyerang dalam grace tak bisa menanam token
        // pilihannya lewat onPause.
        String admin = adminTokenInput.getText().toString();
        if (berubahDariDasar(admin, dasarAdmin) && !aksesRahasia
                && !pinLamaVerifikasiJalan) {
            admin = dasarAdmin == null ? "" : dasarAdmin;
            adminTokenInput.setText(admin);
            toast(getString(R.string.pin_lama_wajib_rahasia));
        } else if (aksesRahasia && berubahDariDasar(admin, dasarAdmin)
                && galatAdmin(admin, msgAdminSalah) == null) {
            ed = tulisBilaBeda(ed, sp, ServerService.KEY_ADMIN_TOKEN, admin.trim());
        }
        String databaseUrl = databaseUrlInput.getText().toString();
        if (berubahDariDasar(databaseUrl, dasarDatabaseUrl) && !aksesRahasia
                && !pinLamaVerifikasiJalan) {
            databaseUrl = dasarDatabaseUrl == null ? "" : dasarDatabaseUrl;
            databaseUrlInput.setText(databaseUrl);
            toast(getString(R.string.pin_lama_wajib_rahasia));
        } else if (aksesRahasia
                && berubahDariDasar(databaseUrl, dasarDatabaseUrl)
                && galatDatabaseUrl(databaseUrl, msgDatabaseUrlSalah) == null) {
            ed = tulisBilaBeda(ed, sp, ServerService.KEY_DATABASE_URL, databaseUrl.trim());
        }
        // Audit 2826: sandi backup disimpan di momen sengaja
        // ini (keluar Settings / Start), bukan per ketikan.
        String sandiBackup = backupPassInput.getText().toString();
        if (berubahDariDasar(sandiBackup, dasarSandiBackup) && !aksesRahasia
                && !pinLamaVerifikasiJalan) {
            sandiBackup = dasarSandiBackup == null ? "" : dasarSandiBackup;
            backupPassInput.setText(sandiBackup);
            toast(getString(R.string.pin_lama_wajib_rahasia));
        } else if (aksesRahasia
                && berubahDariDasar(sandiBackup, dasarSandiBackup)) {
            ed = tulisBilaBeda(ed, sp, TgBackup.KEY_TG_PASS, sandiBackup);
        }
        if (ed != null) {
            ed.apply();
            paksaCacheUbah = true;
        }
        // Audit 3667: dasar edit yang ditahan verifikasi
        // PIN lama tak disegarkan - menyegarkannya
        // membuat edit tampak sudah tersimpan dan Start
        // berikut menerapkannya tanpa PIN lama.
        if (aksesRahasia || dasarDataDir == null
                || !berubahDariDasar(dataDir, dasarDataDir)) {
            dasarDataDir = dataDir;
        }
        // Audit 3315: dasarPort tak disegarkan saat cek port
        // Audit 3315: berjalan - bila disegarkan, edit field yang
        // Audit 3315: ditahan di atas takkan pernah tersimpan.
        if (!startTertundaPort && (aksesRahasia || dasarPort == null
                || !berubahDariDasar(port, dasarPort))) {
            dasarPort = port;
        }
        if (aksesRahasia || dasarAdmin == null
                || !berubahDariDasar(admin, dasarAdmin)) {
            dasarAdmin = admin;
        }
        if (aksesRahasia || dasarDatabaseUrl == null
                || !berubahDariDasar(databaseUrl, dasarDatabaseUrl)) {
            dasarDatabaseUrl = databaseUrl;
        }
        if (aksesRahasia || dasarSandiBackup == null
                || !berubahDariDasar(sandiBackup, dasarSandiBackup)) {
            dasarSandiBackup = sandiBackup;
        }
    }

    // Audit 3353: Back di tengah cek port - onPause menahan
    // Audit 3353: tulis port (#3315) dan ui.post penyelesaian
    // Audit 3353: cek kembali dini tanpa start dan tanpa
    // Audit 3353: menyimpan, jadi edit yang ditahan hilang
    // Audit 3353: diam-diam. Saat activity benar-benar mati,
    // Audit 3353: tulis edit yang ditahan ke prefs di sini -
    // Audit 3353: sama seperti field lain yang disimpan
    // Audit 3353: simpanPengaturanValid saat jeda.
    private void simpanPortTertundaBilaSelesai() {
        String port = portInput.getText().toString();
        if (!portTertundaPerluDisimpan(startTertundaPort, isFinishing(),
                TgBackup.restoreJalan(), port, dasarPort,
                galatPort(port, msgPortSalah))
                || !bolehAksesRahasia()) {
            return;
        }
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        String p = port.trim();
        SharedPreferences.Editor ed = tulisBilaBeda(null, sp, ServerService.KEY_PORT,
                p.isEmpty() ? DEFAULT_PORT : p);
        if (ed != null) {
            ed.apply();
            paksaCacheUbah = true;
        }
    }

    private SharedPreferences.Editor tulisBilaBeda(SharedPreferences.Editor ed,
            SharedPreferences sp, String kunci, String nilai) {
        if (nilai.equals(TgBackup.amanString(sp, kunci, ""))) {
            return ed;
        }
        if (ed == null) {
            ed = sp.edit();
        }
        ed.putString(kunci, TgBackup.simpanUntuk(kunci, nilai));
        return ed;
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
    }

    private void saveAndStart() {
        // Audit 3481: Start menyimpan field rahasia ke
        // prefs - perubahan rahasia yang belum dibuka
        // PIN lama wajib verifikasi dulu, bukan langsung
        // diterapkan (token penyerang dalam grace).
        if (!bolehAksesRahasia()
                && (berubahDariDasar(adminTokenInput.getText().toString(),
                        dasarAdmin)
                    || berubahDariDasar(
                        databaseUrlInput.getText().toString(),
                        dasarDatabaseUrl)
                    || berubahDariDasar(
                        backupPassInput.getText().toString(),
                        dasarSandiBackup))) {
            mintaAksesRahasia(this::saveAndStart);
            return;
        }
        // Audit 3667: ubah port/folder data yang
        // diterapkan Start wajib sesi PIN lama juga.
        if (!bolehAksesRahasia()
                && ((dasarDataDir != null && berubahDariDasar(
                        dataDirInput.getText().toString(), dasarDataDir))
                    || (dasarPort != null && berubahDariDasar(
                        portInput.getText().toString(), dasarPort)))) {
            mintaAksesDestruktif(this::saveAndStart);
            return;
        }
        mulaiUlangSetelahIzin = false;

        if (startDitahanSaatTugasData(tugasBerjalan.get(), TgBackup.tugasDataJalan())) {
            toast(getString(R.string.masih_bekerja));
            appendUiLog("[app] Start dibatalkan: tugas backup/restore masih berjalan.");
            return;
        }
        String dataDir = dataDirInput.getText().toString().trim();
        String port = portInput.getText().toString().trim();
        String adminToken = adminTokenInput.getText().toString().trim();
        String databaseUrl = databaseUrlInput.getText().toString().trim();

        if (galatAdmin(adminToken, msgAdminSalah) != null) {
            toast(msgAdminSalah);
            appendUiLog("[app] Admin token terlalu pendek - Start dibatalkan.");
            adminTokenInput.requestFocus();
            return;
        }

        if (galatDatabaseUrl(databaseUrl, msgDatabaseUrlSalah) != null) {
            toast(msgDatabaseUrlSalah);
            appendUiLog("[app] URL database tak valid - Start dibatalkan.");
            databaseUrlInput.requestFocus();
            return;
        }

        String dataDirEfektif = ServerService.amankanDataDir(dataDir);
        if ((!ServerService.dataDirAman(dataDir) || !ServerService.dataDirKanonisAman(dataDir))
                && !TextUtils.isEmpty(dataDir)) {
            toast(getString(R.string.folder_bawaan));
            appendUiLog("[app] Folder data tidak valid, pakai bawaan: " + ServerService.dataDirBawaanSegar());
            // Audit 2830: bawaan harus jadi nilai efektif
            // yang disimpan + tampil - dulu prefs tetap
            // menyimpan jalur symlink dan field tetap
            // menampilkannya, seolah vault di folder itu.
            dataDirEfektif = ServerService.dataDirBawaanSegar();
            dataDirInput.setText(dataDirEfektif);
            dasarDataDir = dataDirEfektif;
        }

        if (!StoragePerm.siapStart(this, dataDirEfektif, REQ_WRITE)) {

            mulaiUlangSetelahIzin = true;
            appendUiLog("[app] Start dibatalkan: izin penyimpanan belum diberikan.");
            return;
        }

        String portEfektif = TextUtils.isEmpty(port) ? DEFAULT_PORT : port;
        int portNum = -1;
        try {
            portNum = Integer.parseInt(portEfektif);
        } catch (Exception ignored) {
        }
        if (portNum < 1 || portNum > 65535) {
            toast(getString(R.string.port_error));
            appendUiLog("[app] Port tidak valid: '" + port + "' - Start dibatalkan.");
            return;
        }
        if (portNum < 1024) {

            portEfektif = ServerService.normalisasiPort(portEfektif);
            portNum = Integer.parseInt(portEfektif);
            portInput.setText(portEfektif);
            validasiInline();
            toast(getString(R.string.port_kecil_bawaan, portEfektif));
            appendUiLog("[app] Port privileged '" + port + "' - pakai default "
                    + portEfektif + ".");
        }

        SharedPreferences.Editor ed = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit();
        ed.putString(ServerService.KEY_DATA_DIR, dataDirEfektif);
        ed.putString(ServerService.KEY_PORT, portEfektif);
        ed.putString(ServerService.KEY_ADMIN_TOKEN, TgBackup.simpanUntuk(
                ServerService.KEY_ADMIN_TOKEN, adminToken));
        ed.putString(ServerService.KEY_DATABASE_URL, TgBackup.simpanUntuk(
                ServerService.KEY_DATABASE_URL, databaseUrl));
        // Audit 2826: sandi backup dari field saat Start ditekan
        // (momen sengaja) - bukan lagi dari watcher per ketikan.
        ed.putString(TgBackup.KEY_TG_PASS,
                TgBackup.simpanUntuk(TgBackup.KEY_TG_PASS,
                        backupPassInput.getText() == null
                                ? "" : backupPassInput.getText().toString()));
        ed.apply();
        paksaCacheUbah = true;

        final int portCekPort = portNum;
        final String dirCekPort = dataDirEfektif;
        if (startTertundaPort) {
            return;
        }
        startTertundaPort = true;
        // Audit 3279: matikan tombol Start segera - cek berjalan
        // Audit 3279: di latar; ketuk kedua tak boleh menulis prefs
        // Audit 3279: baru di tengah cek.
        perbaruiEnabledStartStop();
        boolean masukCek = Util.jalankanBg(() -> {
          try {
            ServerService.bereskanServerYatim();
            final boolean portSibuk =
                    portCekPort > 0 && ServerService.isPortBusy(portCekPort);

            final boolean butuhRoot = portSibuk && ServerService.portButuhRoot(portCekPort);
            ui.post(() -> {
                startTertundaPort = false;
                perbaruiEnabledStartStop();
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (portSibuk) {
                    if (butuhRoot) {
                        DialogAman.tampil(this, new AlertDialog.Builder(this)
                                .setTitle(getString(R.string.port_root_judul, portCekPort))
                                .setMessage(getString(R.string.port_root_pesan_setelan, portCekPort))
                                .setPositiveButton(R.string.ok, null)
                                .create());
                        return;
                    }
                    DialogAman.tampil(this, new AlertDialog.Builder(this)
                            .setTitle(getString(R.string.port_dipakai_judul, portCekPort))
                            .setMessage(getString(R.string.port_dipakai_pesan_setelan, portCekPort))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    return;
                }

                // Audit 3335: validasi ulang port prefs SAAT INI
                // sebelum start - impor/restore (applyPrefsFromJson)
                // bisa menulis KEY_PORT selama cek latar berjalan,
                // dan ServerService.start membaca port dari prefs,
                // bukan portCekPort. Port berubah atau sibuk tampil
                // dialog yang sama seperti jalur cek awal.
                int portUlang = ServerService.portPrefsInt(
                        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
                boolean sibukUlang = ServerService.isPortBusy(portUlang);
                if (ServerService.portUlangPerluBatal(portCekPort, portUlang, sibukUlang)) {
                    if (sibukUlang && ServerService.portButuhRoot(portUlang)) {
                        DialogAman.tampil(this, new AlertDialog.Builder(this)
                                .setTitle(getString(R.string.port_root_judul, portUlang))
                                .setMessage(getString(R.string.port_root_pesan_setelan, portUlang))
                                .setPositiveButton(R.string.ok, null)
                                .create());
                        return;
                    }
                    DialogAman.tampil(this, new AlertDialog.Builder(this)
                            .setTitle(getString(R.string.port_dipakai_judul, portUlang))
                            .setMessage(getString(R.string.port_dipakai_pesan_setelan, portUlang))
                            .setPositiveButton(R.string.ok, null)
                            .create());
                    return;
                }

                if (!Updater.webVaultReady(this, dirCekPort)) {

                    DialogAman.tampil(this, new AlertDialog.Builder(this)
                            .setTitle(R.string.wv_belum_judul)
                            .setMessage(R.string.wv_belum_pesan)
                            .setPositiveButton(R.string.wv_unduh_mulai, (d, w) -> {

                                final android.content.Context appCtx = getApplicationContext();
                                runBusy(() -> {
                                    boolean gagal = false;
                                    try {
                                        String msg = Updater.updateWebVault(appCtx);
                                        appendUiLog("[app] " + msg);
                                    } catch (Exception e) {
                                        gagal = true;
                                        toast(getString(R.string.wv_unduh_gagal_galat,
                                                String.valueOf(e.getMessage())));
                                        appendUiLog("[app] Web-vault download failed: " + e);
                                    }
                                    if (gagal) {
                                        return;
                                    }
                                    // Audit 3352: validasi ulang port prefs
                                    // Audit 3352: SAAT INI sebelum start pasca-unduh -
                                    // Audit 3352: pola yang sama dengan Audit 3335:
                                    // Audit 3352: impor/restore (applyPrefsFromJson)
                                    // Audit 3352: bisa menulis KEY_PORT selama unduhan
                                    // Audit 3352: (bermenit-menit), dan
                                    // Audit 3352: ServerService.start membaca port dari
                                    // Audit 3352: prefs, bukan portCekPort. Vonis
                                    // Audit 3352: dihitung di utas latar (runBusy),
                                    // Audit 3352: dialog dipos ke ui - DialogAman
                                    // Audit 3352: memanggil show() yang wajib utas UI.
                                    // Audit 3352: Nama dibedakan dari jalur normal
                                    // Audit 3352: #3335 (portUlang/sibukUlang) - lambda
                                    // Audit 3352: di metode yang sama tak boleh
                                    // Audit 3352: mendeklarasi ulang nama lokal itu.
                                    int portUlangUnduh = ServerService.portPrefsInt(
                                            appCtx.getSharedPreferences(
                                                    ServerService.PREFS, MODE_PRIVATE));
                                    boolean sibukUlangUnduh = ServerService.isPortBusy(portUlangUnduh);
                                    if (ServerService.portUlangPerluBatal(portCekPort, portUlangUnduh,
                                            sibukUlangUnduh)) {
                                        boolean rootUlang = sibukUlangUnduh
                                                && ServerService.portButuhRoot(portUlangUnduh);
                                        appendUiLog("[app] Start pasca-unduh dibatalkan: port "
                                                + "prefs saat ini " + portUlangUnduh
                                                + " berubah/sibuk.");
                                        ui.post(() -> {
                                            if (isFinishing() || isDestroyed()) {
                                                return;
                                            }
                                            if (rootUlang) {
                                                DialogAman.tampil(this, new AlertDialog.Builder(this)
                                                        .setTitle(getString(R.string.port_root_judul, portUlangUnduh))
                                                        .setMessage(getString(R.string.port_root_pesan_setelan, portUlangUnduh))
                                                        .setPositiveButton(R.string.ok, null)
                                                        .create());
                                                return;
                                            }
                                            DialogAman.tampil(this, new AlertDialog.Builder(this)
                                                    .setTitle(getString(R.string.port_dipakai_judul, portUlangUnduh))
                                                    .setMessage(getString(R.string.port_dipakai_pesan_setelan, portUlangUnduh))
                                                    .setPositiveButton(R.string.ok, null)
                                                    .create());
                                        });
                                        return;
                                    }
                                    if (ServerService.start(appCtx)) {

                                        maybeAutoBackup();
                                    }
                                });
                            })
                            .setNegativeButton(R.string.wv_mulai_tanpa, (d, w) -> {
                                // Audit 3352: validasi ulang port prefs
                                // Audit 3352: SAAT INI sebelum start tanpa web-vault -
                                // Audit 3352: pola yang sama dengan Audit 3335: port
                                // Audit 3352: bisa berubah selama dialog terbuka
                                // Audit 3352: (impor/restore menulis KEY_PORT), dan
                                // Audit 3352: ServerService.start membaca port dari
                                // Audit 3352: prefs, bukan portCekPort.
                                // Audit 3352: Nama dibedakan dari jalur normal
                                // Audit 3352: #3335 (portUlang/sibukUlang) - lambda
                                // Audit 3352: di metode yang sama tak boleh
                                // Audit 3352: mendeklarasi ulang nama lokal itu.
                                int portUlangTanpa = ServerService.portPrefsInt(
                                        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE));
                                boolean sibukUlangTanpa = ServerService.isPortBusy(portUlangTanpa);
                                if (ServerService.portUlangPerluBatal(portCekPort, portUlangTanpa,
                                        sibukUlangTanpa)) {
                                    if (sibukUlangTanpa && ServerService.portButuhRoot(portUlangTanpa)) {
                                        DialogAman.tampil(this, new AlertDialog.Builder(this)
                                                .setTitle(getString(R.string.port_root_judul, portUlangTanpa))
                                                .setMessage(getString(R.string.port_root_pesan_setelan, portUlangTanpa))
                                                .setPositiveButton(R.string.ok, null)
                                                .create());
                                        return;
                                    }
                                    DialogAman.tampil(this, new AlertDialog.Builder(this)
                                            .setTitle(getString(R.string.port_dipakai_judul, portUlangTanpa))
                                            .setMessage(getString(R.string.port_dipakai_pesan_setelan, portUlangTanpa))
                                            .setPositiveButton(R.string.ok, null)
                                            .create());
                                    return;
                                }
                                if (ServerService.start(this)) {
                                    maybeAutoBackup();
                                }
                            })
                            .create());
                    return;
                }
                if (ServerService.start(this)) {
                    maybeAutoBackup();
                }
            });
          } catch (Exception eCek) {
            ui.post(() -> {
                startTertundaPort = false;
                perbaruiEnabledStartStop();
                if (!isFinishing() && !isDestroyed()) {
                    appendUiLog("[app] Cek port gagal: " + eCek
                            + " - Start dibatalkan, coba lagi.");
                }
            });
          }
        });
        if (!masukCek) {
            startTertundaPort = false;
            perbaruiEnabledStartStop();
            toast(getString(R.string.pin_sibuk));
            appendUiLog("[app] Cek port ditolak: antrean tugas penuh.");
        }
    }

    // Audit 3574: segel awal/resume fail-closed, cermin
    // MainActivity Audit 3547 - galat cek PIN menyegel
    // konten, bukan menelan Exception dan menampilkan
    // isi Settings tanpa verifikasi.
    private void segelKontenBilaPerlu() {
        boolean perlu;
        try {
            perlu = PinGate.perlukanLayarPin(this);
        } catch (Exception e) {
            perlu = MainActivity.tahanKontenSaatGalatCekPin();
        }
        if (perlu) {
            kontenTersegel = true;
            // Audit 3664: segel juga memulihkan masking -
            // token yang dibuka tak boleh tetap polos di
            // balik segel lalu terbaca sesudah PIN masuk.
            pulihkanMaskingRahasia();
            try {
                findViewById(android.R.id.content)
                        .setVisibility(android.view.View.INVISIBLE);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean pinMenahanKonten() {
        if (pinBukaJalan) {
            return true;
        }
        try {
            return PinGate.perlukanLayarPin(this);
        } catch (Exception e) {
            // Audit 3574: galat = tahan (fail-closed);
            // dulu false membuat refresh membuka segel
            // tanpa PIN.
            return MainActivity.tahanKontenSaatGalatCekPin();
        }
    }

    private void refreshFromService() {

        ui.removeCallbacks(refreshLoop);

        if (isFinishing() || isDestroyed()) {
            return;
        }

        // Sinkronkan keadaan sibuk dari penanda statis (Audit 591):
        // instance hasil rotasi lahir dengan uiBusy=false padahal tugas
        // instance lama masih berjalan; sebaliknya penyelesaian tugas
        // lama memanggil setBusy pada instance yang sudah mati.
        boolean sibukStatis = tugasBerjalan.get();
        if (sibukStatis != uiBusy) {
            setBusy(sibukStatis);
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
        // Audit 3731: segel bisa terbuka tanpa hasil
        // REQ_PIN (PIN dimatikan lewat bot selagi konten
        // tersegel) - izin tertunda wajib disiram di sini
        // juga, bukan menunggu activity dibuat ulang.
        if (izinTertundaPin
                && izinTertundaBolehDisiram(pinMenahanKonten())) {
            izinTertundaPin = false;
            mintaIzinStorage();
        }

        if (tampilkanSibukUnduhan()) {
            return;
        }

        lastBusyText = "";

        boolean running = ServerService.running;
        perbaruiStatusServer(running);
        perbaruiPenandaUbah(running);
        perbaruiPetunjukUpdate(running);
        String version = teksVersiPerangkat();
        perbaruiKartuInfo(running, version);
        perbaruiUrlLokal();
        perbaruiBaterai();

        if (refreshActive) {
            ui.postDelayed(refreshLoop, 1000);
        }
    }

    private boolean tampilkanSibukUnduhan() {
        if (!uiBusy) {
            return false;
        }
        String dl = Updater.downloadStatus();
        String sibuk = dl.isEmpty() ? teksSibuk : dl;
        if (!sibuk.equals(lastBusyText)) {
            lastBusyText = sibuk;
            statusView.setText(sibuk);
            statusView.setBackgroundResource(R.drawable.bg_status_busy);
        }
        lastShownStatus = "";
        int persen = Updater.persenUnduhan(dl);

        unduhBar.setVisibility(View.VISIBLE);
        if (persen >= 0) {
            unduhBar.setIndeterminate(false);
            unduhBar.setProgress(persen);
        } else {
            unduhBar.setIndeterminate(true);
        }
        if (refreshActive) {
            ui.postDelayed(refreshLoop, 1500);
        }
        return true;
    }

    private void perbaruiStatusServer(boolean running) {
        perbaruiEnabledStartStop();
        String statusText = running ? teksBerjalan : teksBerhenti;

        String key = running ? "on" : "off";
        if (!key.equals(lastShownStatus)) {
            statusView.setText(statusText);
            statusView.setBackgroundResource(running
                    ? R.drawable.bg_status_running : R.drawable.bg_status_stopped);
            lastShownStatus = key;
        }
        unduhBar.setVisibility(View.GONE);
        unduhBar.setIndeterminate(false);
        String btnText = running ? teksStop : teksMulai;
        if (!btnText.equals(lastStartStopText)) {
            lastStartStopText = btnText;
            startStopBawah.setText(btnText);
            startStopBawah.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    running ? R.drawable.ic_stop_state : R.drawable.ic_play_state, 0, 0, 0);

            startStopBawah.setBackgroundResource(running
                    ? R.drawable.bg_btn_stop : R.drawable.bg_btn_primary);
        }
    }

    private void perbaruiPenandaUbah(boolean running) {
        boolean changed = false;
        if (running) {
            if (paksaCacheUbah || tickCacheUbah++ % 5 == 0) {
                paksaCacheUbah = false;
                SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
                String d = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
                if (d == null || d.trim().isEmpty()) {
                    d = ServerService.dataDirBawaanSegar();
                }
                cacheUbahD = d;
                cacheUbahP = ServerService.effectivePort(sp);
                String a = TgBackup.amanString(sp, ServerService.KEY_ADMIN_TOKEN, "");
                cacheUbahA = a == null ? "" : a;
                String db = TgBackup.amanString(sp, ServerService.KEY_DATABASE_URL, "");
                cacheUbahDb = db == null ? "" : db;
            }
            String d = cacheUbahD;
            String p = cacheUbahP;
            String a = cacheUbahA;
            String db = cacheUbahDb;
            String rd = ServerService.runningDataDir == null ? "" : ServerService.runningDataDir;
            String rp = ServerService.runningPort == null ? "" : ServerService.runningPort;
            String ra = ServerService.runningAdminToken == null ? "" : ServerService.runningAdminToken;
            String rdb = ServerService.runningDatabaseUrl == null ? "" : ServerService.runningDatabaseUrl;

            String dRapi = d.trim();
            String pRapi = p.trim();
            String rdRapi = rd.trim();
            String rpRapi = rp.trim();
            String raRapi = ra == null ? "" : ra.trim();
            String rdbRapi = rdb == null ? "" : rdb.trim();
            boolean bedaData = !dRapi.equals(rdRapi);
            boolean bedaPort = !pRapi.equals(rpRapi);
            boolean bedaAdmin = !ServerService.sidikTokenAdmin(a).equals(raRapi);
            boolean bedaDb = !ServerService.sidikDatabaseUrl(db).equals(rdbRapi);
            changed = bedaData || bedaPort || bedaAdmin || bedaDb;
            tandaiLabel(labelDataDir, R.string.folder_data, bedaData);
            tandaiLabel(labelPort, R.string.port, bedaPort);
            tandaiLabel(labelAdmin, R.string.admin_token, bedaAdmin);
            tandaiLabel(labelDatabaseUrl, R.string.database_url, bedaDb);
        } else {
            tandaiLabel(labelDataDir, R.string.folder_data, false);
            tandaiLabel(labelPort, R.string.port, false);
            tandaiLabel(labelAdmin, R.string.admin_token, false);
            tandaiLabel(labelDatabaseUrl, R.string.database_url, false);
        }
        restartHint.setVisibility(changed ? View.VISIBLE : View.GONE);
    }

    private void perbaruiPetunjukUpdate(boolean running) {
        boolean updAvail = false;
        String pendSet = pendingVersion;
        if (pendSet != null) {
            SharedPreferences psp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String real = Updater.parseBinaryVersion(ServerService.binaryVersion);
            boolean cocok1 = memoVersi.cocokTahap1(real, pendSet);
            if (cocok1) {
                psp.edit().putString(ServerService.KEY_UPDATE_VERSION, pendSet).apply();
                pendingVersion = null;
            } else {
                String up = TgBackup.amanString(psp, ServerService.KEY_UPDATE_VERSION, "");
                String cur = real != null ? real : Updater.normVersion(up != null && !up.isEmpty()
                        ? up : bundledRaw);
                boolean cocok2 = memoVersi.cocokTahap2(cur, pendSet);
                if (cocok2) {
                    pendingVersion = null;
                } else {
                    updAvail = !running;
                }
            }
        }
        if (updAvail) {
            String teksUpd = getString(R.string.update_available, pendingVersion);
            if (!teksUpd.equals(lastUpdHint)) {
                lastUpdHint = teksUpd;
                updateHint.setText(teksUpd);
            }
            if (!lastUpdVisible) {
                lastUpdVisible = true;
                updateHint.setVisibility(View.VISIBLE);
            }
        } else {
            lastUpdHint = "";
            if (lastUpdVisible) {
                lastUpdVisible = false;
                updateHint.setVisibility(View.GONE);
            }
        }
    }

    private String teksVersiPerangkat() {
        String binVerSet = ServerService.binaryVersion;
        if (binVerSet == null) {
            binVerSet = "";
        }
        String bundledSet = bundledVersion == null ? "" : bundledVersion;
        if (!appVersion.equals(lastVersiApp) || !binVerSet.equals(lastVersiBin)
                || !bundledSet.equals(lastVersiBundled)) {
            lastVersiApp = appVersion;
            lastVersiBin = binVerSet;
            lastVersiBundled = bundledSet;
            versiCache = binVerSet.isEmpty()
                    ? getString(R.string.versi_app, appVersion, bundledSet)
                    : getString(R.string.versi_app_biner, appVersion, binVerSet);
        }
        return versiCache;
    }

    private void perbaruiKartuInfo(boolean running, String version) {
        long nowHeavy = SystemClock.elapsedRealtime();
        boolean heavyDue = nowHeavy - lastDbCheck >= DB_CHECK_MS
                || nowHeavy - lastStorageCheck >= STORAGE_CHECK_MS
                || nowHeavy - lastWvCheck >= WV_CHECK_MS
                || nowHeavy - lastSysCheck >= SYS_CHECK_MS
                || nowHeavy - lastCertCheck >= CERT_CHECK_MS;
        boolean pakaiCacheSaja = false;
        if (heavyDue && heavyRunning.compareAndSet(false, true)) {
            boolean masuk = Util.jalankanBg(() -> {
                try {
                    dbInfoLine(true);
                    storageInfoLine(true);
                    webVaultInfoLine(true);
                    sysInfoLine(true);
                    certInfoLine(true);
                } finally {
                    heavyRunning.set(false);
                    ui.post(() -> {
                        if (refreshActive) {
                            refreshFromService();
                        }
                    });
                }
            });
            if (!masuk) {

                heavyRunning.set(false);
                // Audit 1609: pool latar menolak tugas — jangan
                // jatuh ke hitung penuh di UI thread; pakai
                // baris cache saja pada tick ini.
                pakaiCacheSaja = true;
            }
        }
        StringBuilder fullB = new StringBuilder(version);

        boolean hitungUi = !heavyRunning.get() && !pakaiCacheSaja;
        String dbInfo = dbInfoLine(hitungUi);
        if (!dbInfo.isEmpty()) {
            fullB.append("\n").append(dbInfo);
        }
        String wv = webVaultInfoLine(hitungUi);
        if (!wv.isEmpty()) {
            fullB.append("\n").append(wv);
        }
        String sys = sysInfoLine(hitungUi);
        if (!sys.isEmpty()) {
            fullB.append("\n").append(sys);
        }
        String storage = storageInfoLine(hitungUi);
        if (!storage.isEmpty()) {
            fullB.append("\n").append(storage);
        }
        String cert = certInfoLine(hitungUi);
        if (!cert.isEmpty()) {
            fullB.append("\n").append(cert);
        }
        String full = fullB.toString();
        String badge = teksBadgeHttps(running, cert, teksHttpsAktif, teksHttpsKosong);
        if (!badge.equals(lastShownBadge)) {
            lastShownBadge = badge;
            httpsBadge.setText(badge);
        }
        if (!full.equals(lastShownVersion)) {
            versionView.setText(full);
            lastShownVersion = full;
        }
    }

    private void perbaruiUrlLokal() {
        String net;
        long nowUrl = SystemClock.elapsedRealtime();
        if (!cacheUrlSet.isEmpty() && nowUrl - cacheWaktuSet < 10000) {
            net = cacheUrlSet;
        } else {
            net = ServerService.localUrlDenganCatatan(this,
                    getString(R.string.url_note_loopback),
                    getString(R.string.url_note_ip_changed));
            cacheUrlSet = net;
            cacheWaktuSet = nowUrl;
        }
        if (!net.equals(lastShownNet)) {
            netInfoView.setText(net);
            lastShownNet = net;
        }
    }

    private void perbaruiBaterai() {
        long nowBattery = SystemClock.elapsedRealtime();
        if (nowBattery - lastBatteryCheck >= BATTERY_CHECK_MS) {
            lastBatteryCheck = nowBattery;
            boolean need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
            if (need) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                need = pm == null || !pm.isIgnoringBatteryOptimizations(getPackageName());
            }
            needBatteryCached = need;
        }
        boolean tampilBaterai = needBatteryCached;
        batteryRow.setVisibility(tampilBaterai ? View.VISIBLE : View.GONE);

        // Audit 2846: baris izin alarm tepat waktu -
        // tampil hanya di Android 12+ saat izin belum
        // diberikan, agar backup harian tak diam-diam
        // jatuh ke alarm inexact yang telat berjam-jam.
        boolean tampilExactAlarm = false;
        if (exactAlarmRow != null) {
            boolean exact = true;
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                    exact = am != null && am.canScheduleExactAlarms();
                } catch (Exception ignored) {
                    exact = true;
                }
            }
            tampilExactAlarm =
                    barisIzinExactAlarmTampil(Build.VERSION.SDK_INT, exact);
            exactAlarmRow.setVisibility(
                    tampilExactAlarm ? View.VISIBLE : View.GONE);
        }

        if (lastBatteryTampil == null || lastBatteryTampil != tampilBaterai
                || lastExactAlarmTampil == null
                || lastExactAlarmTampil != tampilExactAlarm) {
            lastBatteryTampil = tampilBaterai;
            lastExactAlarmTampil = tampilExactAlarm;
            perbaikiFokusBaterai(tampilBaterai, tampilExactAlarm);
        }
    }


    private void showAboutDialog() {
        AboutDialog.tampil(this);
    }

    // Audit 3020: pemilihan CA satu pintu seperti
    // jalur bot (TgBackup.pilihCaKirim) - folder TLS
    // aktif yang tercatat (KEY_TLS_DIR) didahulukan,
    // lalu internal, lalu folder data. Dulu Settings
    // hanya menebak dua tempat terakhir sehingga saat
    // fallback TLS aktif, CA basi bisa ikut terbagi.
    private File caUntukBagikan() {
        SharedPreferences sp = getSharedPreferences(
                ServerService.PREFS, MODE_PRIVATE);
        String dirTls = TgBackup.amanString(
                sp, ServerService.KEY_TLS_DIR, "");
        File tercatat = (dirTls == null || dirTls.trim().isEmpty())
                ? null : new File(dirTls, "ca.pem");
        String dataDir = dataDirInput.getText().toString().trim();
        if (TextUtils.isEmpty(dataDir)) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        return TgBackup.pilihCaKirim(tercatat,
                new File(getFilesDir(), "tls/ca.pem"),
                new File(dataDir, "tls/ca.pem"));
    }

    private void installCertificate() {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(this::installCertificate);
            return;
        }
        try {

            File cert = caUntukBagikan();
            if (cert == null || !cert.exists()) {
                toast(getString(R.string.ca_belum));
                return;
            }
            Uri uri = Uri.parse("content://" + FileShareProvider.AUTHORITY
                    + Uri.encode(cert.getAbsolutePath(), "/"));
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/x-x509-ca-cert");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            toast(getString(R.string.ca_installer_gagal, String.valueOf(e.getMessage())));
        }
    }

    private void bagikanCa() {
        try {
            File cert = caUntukBagikan();
            if (cert == null || !cert.exists()) {
                toast(getString(R.string.ca_belum));
                return;
            }
            Uri uri = Uri.parse("content://" + FileShareProvider.AUTHORITY
                    + Uri.encode(cert.getAbsolutePath(), "/"));
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/x-x509-ca-cert");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(Intent.createChooser(send,
                        getString(R.string.ca_bagikan_chooser)));
            } catch (Exception e2) {
                toast(getString(R.string.bagikan_gagal, String.valueOf(e2.getMessage())));
            }
        } catch (Exception e) {
            toast(getString(R.string.ca_bagikan_gagal, String.valueOf(e.getMessage())));
        }
    }

    private void resetSertifikat() {
        try {
            String msg = TgBackup.resetSertifikat(this);
            lastCertCheck = 0;
            certLine = "";
            toast(msg);
            appendUiLog("[app] " + msg);
        } catch (Exception e) {
            toast(getString(R.string.ca_reset_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Certificate reset failed: " + e.getMessage());
        }
    }

    private void autoUpdateCheck() {
        AutoUpdate.cek(this, new AutoUpdate.Aksi() {
            @Override public void toast(String pesan) {
                SettingsActivity.this.toast(pesan);
            }
            @Override public void catat(String baris) {
                appendUiLog(baris);
            }
            @Override public void kabariTersedia(String versi) {

                android.content.SharedPreferences psp = getSharedPreferences(
                        ServerService.PREFS, MODE_PRIVATE);
                if (AutoUpdate.tawarkanBaru(
                        TgBackup.amanString(psp, AutoUpdate.KEY_TAWARAN_UPDATE, ""),
                        versi)) {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    psp.edit().putString(AutoUpdate.KEY_TAWARAN_UPDATE, versi).apply();
                    SettingsActivity.this.toast(getString(R.string.update_tersedia_singkat, versi));
                }
            }
            @Override public void tawarkanWebVault() {
                autoOfferWebVaultUpdate();
            }
            @Override public boolean webVaultSiap(String dataDir) {
                return Updater.webVaultReady(SettingsActivity.this, dataDir);
            }
            @Override public boolean restartServer() {
                return ServerService.restart(SettingsActivity.this);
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

    private void autoOfferWebVaultUpdate() {
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
            if (!Updater.webVaultReady(this, dataDir)) {
                return;
            }
            final String updated = Updater.webVaultFromVersion(this);
            String server = Updater.currentServerVersion(this);
            if (!Updater.wvBedaVersiServer(updated, server)) {
                return;
            }
            final String key = "wv_notified_" + server;
            if (TgBackup.amanBoolean(sp, key, false)) {
                return;
            }
            final String pinWvDlg = Updater.kuncianWebVault(this);
            final boolean dikunciDlg = pinWvDlg != null && !pinWvDlg.isEmpty();
            ui.post(() -> {

                if (isFinishing() || isDestroyed()) {
                    return;
                }

                AlertDialog dlgWv = new AlertDialog.Builder(this)
                        .setTitle(R.string.wv_update_judul)
                        .setMessage(dikunciDlg
                                ? getString(R.string.wv_update_pesan_kunci,
                                        updated, server, pinWvDlg)
                                : getString(R.string.wv_update_pesan, updated, server))
                        .setPositiveButton(R.string.wv_update_restart,
                                (d, w) -> runWebVaultUpdate(true))
                        .setNeutralButton(R.string.wv_update_saja,
                                (d, w) -> runWebVaultUpdate(false))
                        .setNegativeButton(R.string.nanti, null)
                        .create();
                DialogAman.tampil(this, dlgWv);
                if (dlgWv.isShowing()) {
                    // Audit 1019: buang penanda versi lain — penanda
                    // per-versi yang lama tak pernah dibaca lagi dan
                    // menumpuk permanen di prefs.
                    SharedPreferences.Editor ed = sp.edit();
                    for (String k : sp.getAll().keySet()) {
                        if (k.startsWith("wv_notified_") && !k.equals(key)) {
                            ed.remove(k);
                        }
                    }
                    ed.putBoolean(key, true).apply();
                }
            });
        } catch (Exception ignored) {
        }
    }

    private void runWebVaultUpdate(boolean restartAfter) {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(() -> runWebVaultUpdate(restartAfter));
            return;
        }
        final android.content.Context app = getApplicationContext();
        runBusy(() -> {
            try {
                appendUiLog("[app] Mengunduh web-vault terbaru...");
                String msg = Updater.updateWebVault(app);
                toast(msg);
                appendUiLog("[app] " + msg);
                lastWvCheck = 0;
                if (restartAfter && ServerService.running && TgBot.webVaultBerubah(msg)) {
                    appendUiLog("[app] Restart server agar web vault berlaku...");
                    ServerService.restart(app);
                }
            } catch (Exception e) {
                toast(getString(R.string.wv_update_gagal, String.valueOf(e.getMessage())));
                appendUiLog("[app] Web-vault update failed: " + e);
            }
        });
    }

    private void perbaikiFokusBaterai(boolean bateraiTampil,
            boolean exactAlarmTampil) {
        if (autoStartCheck == null || autoUpdateCb == null) {
            return;
        }
        boolean baterai = bateraiTampil && batteryBtn != null;
        boolean exact = exactAlarmTampil && exactAlarmBtn != null;
        int pertama = baterai ? R.id.batteryBtn
                : exact ? R.id.exactAlarmBtn : R.id.autoUpdate;
        int terakhir = exact ? R.id.exactAlarmBtn
                : baterai ? R.id.batteryBtn : R.id.autoStart;
        autoStartCheck.setNextFocusDownId(pertama);
        autoUpdateCb.setNextFocusUpId(terakhir);
        if (batteryBtn != null) {
            batteryBtn.setNextFocusUpId(R.id.autoStart);
            batteryBtn.setNextFocusDownId(
                    exact ? R.id.exactAlarmBtn : R.id.autoUpdate);
        }
        if (exactAlarmBtn != null) {
            exactAlarmBtn.setNextFocusUpId(
                    baterai ? R.id.batteryBtn : R.id.autoStart);
            exactAlarmBtn.setNextFocusDownId(R.id.autoUpdate);
        }
    }

    // Audit 2846: keputusan murni baris izin alarm
    // tepat waktu - hanya relevan di Android 12+
    // (SCHEDULE_EXACT_ALARM lahir di API 31) dan hanya
    // saat izin belum diberikan.
    static boolean barisIzinExactAlarmTampil(int sdk, boolean exactDiizinkan) {
        return sdk >= 31 && !exactDiizinkan;
    }

    private void requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }
        try {
            Intent intent = new Intent(
                    android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            toast(getString(R.string.setelan_buka_gagal, String.valueOf(e.getMessage())));
        }
    }

    private void requestBatteryExemption() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            toast(getString(R.string.baterai_android6));
            return;
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            toast(getString(R.string.baterai_sudah));
            return;
        }
        try {
            Intent intent = new Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            toast(getString(R.string.setelan_buka_gagal, String.valueOf(e.getMessage())));
        }
    }

    private void backupDatabase(String dataDirMentah) {

        if (!TgBackup.kunciBackup()) {
            toast(getString(R.string.tugas_lain_jalan));
            appendUiLog("[app] Backup ditolak: tugas backup/restore lain sedang berjalan.");
            return;
        }
        try {
            backupDatabaseIsi(dataDirMentah);
        } finally {
            TgBackup.lepasBackup();
        }
    }

    // Audit 3374: pesan jelas saat cache tak tersedia - dipakai
    // penjaga cacheDirAtauGagal di semua alur cache (pola
    // direktoriSnapshotBackup di TgBackup, Audit 3347).
    static final String PESAN_CACHE_TAK_TERSEDIA =
            "Cache tak tersedia - coba lagi sebentar.";

    // Audit 3374: getCacheDir() boleh null menurut dokumen
    // Android dan new File((File) null, ...) TIDAK melempar -
    // tanpa penjaga ini alur cache gagal dengan galat
    // membingungkan ("Path keluaran tidak valid.",
    // "restore berkas gagal"). Tolak dini dengan pesan jelas.
    static File cacheDirAtauGagal(File cacheDir)
            throws java.io.IOException {
        if (cacheDir == null) {
            throw new java.io.IOException(PESAN_CACHE_TAK_TERSEDIA);
        }
        return cacheDir;
    }

    private void backupDatabaseIsi(String dataDirMentah) {
        try {
            String dataDir = dataDirMentah == null ? "" : dataDirMentah.trim();
            if (TextUtils.isEmpty(dataDir)) {
                dataDir = ServerService.dataDirBawaanSegar();
            }
            if (!ServerService.dataDirAman(dataDir)
                    || !ServerService.dataDirKanonisAman(dataDir)) {
                toast(getString(R.string.folder_tidak_valid));
                appendUiLog("[app] Folder data tidak valid: '" + dataDir + "' - direset ke bawaan.");
                dataDir = ServerService.dataDirBawaanSegar();
            }

            File dbFile = new File(dataDir, "db.sqlite3");
            if (!dbFile.exists()) {
                toast(getString(R.string.db_belum_ada, dbFile.getAbsolutePath()));
                return;
            }

            TgBackup.checkpointWal(dbFile);
            long free = TgBackup.freeBytes(this, dataDir);
            if (free >= 0 && free < 50L * 1024 * 1024) {
                toast(getString(R.string.penyimpanan_hampir_penuh, TgBackup.humanBytes(free)));
                appendUiLog("[app] Peringatan storage tinggal " + TgBackup.humanBytes(free));
            }

            File backupDir = new File(dataDir, "backups");
            if (!backupDir.exists()) {
                backupDir.mkdirs();
            }

            try {
                String rusakDb = TgBackup.cekIntegritasDbUlang(dbFile);
                if (TgBackup.dbSibuk(rusakDb)) {
                    toast(getString(R.string.db_sibuk_backup));
                    appendUiLog("[app] Backup dibatalkan: DB sibuk (" + rusakDb + ").");
                    return;
                }
                if (rusakDb != null) {
                    toast(getString(R.string.db_rusak_backup, rusakDb));
                    appendUiLog("[app] Backup dibatalkan: DB korup (" + rusakDb + ").");
                    return;
                }
            } catch (Exception abaikan) {

            }
            String timestamp = TgBackup.stempelUnik();
            File backup = new File(backupDir, "db-backup-" + timestamp + ".zip");

            File tmpZip = new File(backupDir, backup.getName() + ".tmp");

            // Audit 973: zip dibuat dari snapshot konsisten (jalur
            // yang sama dengan backup Telegram), bukan dari trio
            // live — trio live bisa berganti generasi di tengah
            // penyalinan saat server sedang menulis.
            File snapDir = new File(cacheDirAtauGagal(getCacheDir()),
                    "vwsnap-" + System.nanoTime());
            TgBackup.sapuSnapshotBasi(getCacheDir());
            try {
                String galatSnap = TgBackup.snapshotDbKonsisten(
                        new File(dataDir), snapDir);
                if (galatSnap != null) {
                    toast(getString(R.string.backup_gagal, galatSnap));
                    appendUiLog("[app] Backup dibatalkan: " + galatSnap + ".");
                    return;
                }

                String[] names = {"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm"};
                try {
                    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmpZip))) {
                        byte[] buf = new byte[64 * 1024];
                        for (String name : names) {
                            File f = new File(snapDir, name);
                            if (f.exists() && f.length() > 0) {
                                zos.putNextEntry(new ZipEntry(name));
                                try (InputStream in = new java.io.FileInputStream(f)) {
                                    int n;
                                    while ((n = in.read(buf)) != -1) {
                                        zos.write(buf, 0, n);
                                    }
                                }
                                zos.closeEntry();
                            }
                        }
                    }
                    if (backup.exists() && !backup.delete()) {
                        throw new java.io.IOException(getString(R.string.galat_backup_ganti));
                    }
                    if (!tmpZip.renameTo(backup)) {
                        throw new java.io.IOException(getString(R.string.galat_backup_pasang));
                    }
                } catch (Exception e) {
                    try {
                        tmpZip.delete();
                    } catch (Exception ignored) {
                    }
                    throw e;
                }
            } finally {
                TgBackup.hapusIsiFolder(snapDir);
                try {
                    snapDir.delete();
                } catch (Exception ignored) {
                }
            }

            String galatIsi = TgBackup.verifikasiIsiDbZip(backup);
            if (galatIsi != null) {
                backup.delete();
                toast(getString(R.string.backup_rusak_dibuang, galatIsi));
                appendUiLog("[app] Backup dibuang: isi DB korup (" + galatIsi + ").");
                return;
            }
            TgBackup.cleanupOldBackups(backupDir, backup);
            toast(getString(R.string.backup_tersimpan, backup.getAbsolutePath()));
            appendUiLog("[app] Backup DB: " + backup.getName() + " (" + backup.length() + " bytes)");
        } catch (Exception e) {
            toast(getString(R.string.backup_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Backup failed: " + e);
        }
    }

    // Audit 3411: inti penyapuan diekstrak jadi statis murni-File
    // (cermin pilihHapusBatasExport) agar terkunci tes JVM —
    // sapuExportEnkripLama sendiri metode instans Activity.
    // Mengembalikan pesan gagal (bukan hanya nama) agar log
    // instans tak berubah isinya; batas 10 harfiah dipertahankan
    // (berbeda dari BATAS_FILE_EXPORT = 3 untuk ekspor polos).
    static java.util.List<String> sapuExportEnkripLamaStatis(File backupDir, int batas) {
        java.util.List<String> gagal = new java.util.ArrayList<>();
        try {
            File[] semua = backupDir == null ? null : backupDir.listFiles();
            if (semua == null) {
                return gagal;
            }
            java.util.ArrayList<File> daftar = new java.util.ArrayList<>();
            for (File f : semua) {
                String n = f.getName();
                if (n.startsWith("app-config-") && n.endsWith(".json.enc")) {
                    daftar.add(f);
                }
            }

            java.util.Collections.sort(daftar,
                    (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
            for (int i = batas; i < daftar.size(); i++) {
                try {
                    if (!daftar.get(i).delete()) {
                        gagal.add("[app] Gagal hapus export lama: "
                                + daftar.get(i).getName());
                    }
                } catch (Exception e) {
                    gagal.add("[app] Gagal hapus export lama: " + e);
                }
            }
        } catch (Exception ignored) {
        }
        return gagal;
    }

    private void sapuExportEnkripLama(File backupDir) {
        try {
            for (String pesan : sapuExportEnkripLamaStatis(backupDir, 10)) {
                appendUiLog(pesan);
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 3386: ambil izin persistable atas Uri pilihan —
    // pemilih non-SAF yang tak menawarkan grant persistable
    // melempar SecurityException; tangkap agar alur dalam
    // proses (grant sementara) tetap jalan.
    private void ambilIzinUriPersistable(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    modeIzinUriPersistable());
        } catch (Exception e) {
            appendUiLog("[app] Izin persistable Uri gagal: " + e);
        }
    }

    @SuppressWarnings("deprecation")
    private void pickRestoreFile() {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(this::pickRestoreFile);
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            // Audit 3386: tawarkan grant persistable agar dialog
            // konfirmasi tahan-mati-proses benar-benar bisa baca.
            intent.addFlags(flagIzinPemilihBerkas());
            startActivityForResult(intent, REQ_RESTORE);
        } catch (Exception e) {
            toast(getString(R.string.pemilih_berkas_gagal, String.valueOf(e.getMessage())));
        }
    }

    @Override

    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_RESTORE && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            if (uri == null) {
                return;
            }
            String dir = dataDirInput.getText() == null ? ""
                    : dataDirInput.getText().toString().trim();
            if (TextUtils.isEmpty(dir)) {
                dir = ServerService.dataDirBawaanSegar();
            }
            final String dataDir = dir;
            // Audit 3386: ambil izin persistable sebelum dialog
            // konfirmasi — dialog dihidupkan lagi sesudah proses mati.
            ambilIzinUriPersistable(uri);
            konfirmasiUri = uri;
            confirmDestruktif(KUNCI_KONFIRM_RESTORE_DB,
                    getString(R.string.restore_db_judul),
                    getString(R.string.restore_db_pesan),
                    () -> runBusy(() -> restoreDatabase(uri, dataDir)), null);
        }
        if (requestCode == REQ_PIN_UBAH) {
            pinLamaVerifikasiJalan = false;
            // Audit 3447: hasil verifikasi PIN lama -
            // OK berarti PIN lama benar: catat buka baru
            // lalu jalankan aksi tertunda; batal berarti
            // alur ubah PIN gugur, activity TETAP jalan
            // (beda dari REQ_PIN yang finish()).
            Runnable tertunda = aksiPinTertunda;
            Runnable batal = batalPinTertunda;
            aksiPinTertunda = null;
            batalPinTertunda = null;
            if (resultCode == RESULT_OK) {
                PinGate.catatPinDibuka();
                // Audit 3496: otorisasi sekali pakai hanya
                // dipasang bila aksi tertundanya masih ada;
                // rotasi selama PinActivity menghilangkan
                // aksi itu, dan otorisasi tanpa aksi adalah
                // yatim yang membuka salin/matikan PIN
                // berikutnya tanpa verifikasi lagi.
                if (tertunda != null) {
                    pinLamaTerverifikasi = true;
                    pinLamaTerverifikasiPada =
                            android.os.SystemClock.elapsedRealtime();
                    rahasiaSesiTerbuka = true;
                    rahasiaSesiTerbukaPada =
                            android.os.SystemClock.elapsedRealtime();
                    tertunda.run();
                }
            } else if (batal != null) {
                batal.run();
            }
            return;
        }
        if (requestCode == REQ_PIN) {
            pinBukaJalan = false;
            if (resultCode == RESULT_OK) {
                PinGate.catatPinDibuka();
                // Audit 3573: izin tertunda baru diminta
                // sesudah PIN lolos.
                if (izinTertundaPin) {
                    izinTertundaPin = false;
                    mintaIzinStorage();
                }
            } else {
                finish();
            }
            return;
        } else if (requestCode == REQ_SHARE_CONFIG) {

            sapuExportPlainBasi();
        } else if (requestCode == REQ_IMPORT && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            if (uri == null) {
                return;
            }
            // Audit 3386: ambil izin persistable sebelum dialog
            // konfirmasi — dialog dihidupkan lagi sesudah proses mati.
            ambilIzinUriPersistable(uri);
            konfirmasiUri = uri;
            confirmDestruktif(KUNCI_KONFIRM_IMPOR_CONFIG,
                    getString(R.string.impor_setelan_judul),
                    getString(R.string.impor_setelan_pesan),
                    () -> runBusy(() -> importConfig(uri)), null);
        }
    }

    private void restoreDatabase(Uri uri, String dataDirMentah) {
        // Audit 982: salin dulu stream penyedia ke berkas cache lokal
        // SEBELUM kunci ditahan dan server dihentikan — penyedia
        // dokumen (cloud/jaringan) bisa berhenti mengirim tanpa
        // batas waktu, dan itu tidak boleh mengunci server yang mati.
        File salinan;
        try {
            salinan = salinUriKeCacheRestore(uri);
        } catch (Exception e) {
            // Audit 3374: toast bawaan di sini tak membawa
            // pesan galat - bila cache yang tak tersedia,
            // tampilkan pesan jelasnya lewat restore_gagal.
            if (getCacheDir() == null) {
                toast(getString(R.string.restore_gagal,
                        PESAN_CACHE_TAK_TERSEDIA));
            } else {
                toast(getString(R.string.restore_berkas_gagal));
            }
            appendUiLog("[app] Restore gagal membaca berkas pilihan: " + e);
            return;
        }
        salinanRestorePilihAktif = salinan;
        File polos = null;
        if (TgBackup.isEncrypted(salinan)) {
            // Audit 3016: backup terenkripsi (.enc) adalah
            // format bawaan aplikasi - jalur picker dulu
            // tak pernah mendekripsinya sehingga berkas
            // sah ditolak sebagai "bukan SQLite". Dekripsi
            // di sini dengan sandi backup tersimpan, sama
            // seperti jalur restore-dari-Telegram.
            String passRestore = TgBackup.amanString(
                    getSharedPreferences(ServerService.PREFS,
                            MODE_PRIVATE),
                    TgBackup.KEY_TG_PASS, "");
            if (passRestore == null || passRestore.trim().isEmpty()) {
                salinanRestorePilihAktif = null;
                salinan.delete();
                toast(getString(R.string.backup_terenkripsi));
                appendUiLog("[app] Restore dibatalkan: berkas"
                        + " terenkripsi, sandi backup belum diisi.");
                return;
            }
            // Audit 3374: cache null ditolak di dalam try
            // yang sama - catch-nya sudah men-toast
            // restore_gagal beserta pesan galatnya, jadi
            // pengguna membaca "Cache tak tersedia", bukan
            // "Path keluaran tidak valid.".
            try {
                polos = new File(cacheDirAtauGagal(getCacheDir()),
                        salinan.getName() + ".dec");
                TgBackup.decryptFile(salinan, polos, passRestore.trim());
            } catch (Exception e) {
                try {
                    polos.delete();
                } catch (Exception ignored) {
                }
                polos = null;
                salinanRestorePilihAktif = null;
                salinan.delete();
                toast(getString(R.string.restore_gagal,
                        String.valueOf(e.getMessage())));
                appendUiLog("[app] Restore dibatalkan: dekripsi"
                        + " berkas gagal: " + e);
                return;
            }
        }
        if (!TgBackup.kunciRestore()) {
            // Audit 3055: polos (plaintext hasil dekripsi)
            // ikut dihapus - dulu hanya salinan terenkripsi
            // yang dibuang di cabang ini, dan tak ada
            // penyapu yang mengenal pola namanya.
            if (polos != null) {
                try {
                    polos.delete();
                } catch (Exception ignored) {
                }
                polos = null;
            }
            salinanRestorePilihAktif = null;
            salinan.delete();
            toast(getString(R.string.tugas_lain_jalan));
            appendUiLog("[app] Restore ditolak: tugas backup/restore lain sedang berjalan.");
            return;
        }
        try {
            // Audit 2778: tolak saat Start berjalan
            // (lihat ServerService.startSedangBerjalan);
            // finally luar tetap membersihkan salinan.
            if (ServerService.startSedangBerjalan()) {
                toast(getString(R.string.tugas_lain_jalan));
                appendUiLog("[app] Restore ditolak: Start sedang berjalan.");
                return;
            }

            ServerService.kunciData();
            try {
                restoreDatabaseIsi(polos != null ? polos : salinan,
                        dataDirMentah);
            } finally {
                ServerService.lepasKunciData();
            }
        } finally {
            TgBackup.lepasRestore();
            salinan.delete();
            if (polos != null) {
                try {
                    polos.delete();
                } catch (Exception ignored) {
                }
            }
            salinanRestorePilihAktif = null;
        }
    }

    static final long BATAS_SALIN_RESTORE_MS = 10L * 60 * 1000;

    // Audit 3397: predikat tenggat generik untuk salinan stream
    // penyedia - dipakai salinUriKeCacheRestore (Audit 3007) dan
    // importConfig; nama lama dipertahankan sebagai alias agar
    // pemanggil dan tes lama tak berubah.
    static boolean salinKedaluwarsa(long mulaiMs, long kiniMs) {
        return kiniMs - mulaiMs > BATAS_SALIN_RESTORE_MS;
    }

    static boolean salinRestoreKedaluwarsa(long mulaiMs, long kiniMs) {
        return salinKedaluwarsa(mulaiMs, kiniMs);
    }

    private File salinUriKeCacheRestore(Uri uri) throws Exception {
        File tujuan = new File(cacheDirAtauGagal(getCacheDir()),
                "restore-pilih-" + TgBackup.stempelUnik() + ".bin");
        InputStream inMentah = getContentResolver().openInputStream(uri);
        if (inMentah == null) {
            throw new Exception("stream penyedia null");
        }
        // Audit 3007: penyedia dokumen (cloud/jaringan)
        // bisa berhenti mengirim tanpa batas waktu -
        // salinan kini bertenggat total: loop memeriksa
        // tenggat tiap blok dan thread penjaga menutup
        // stream saat tenggat lewat agar baca yang
        // menggantung ikut putus, bukan mengunci
        // seluruh tugas Settings selamanya.
        final InputStream aliran = inMentah;
        final java.util.concurrent.atomic.AtomicBoolean putusPenjaga =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread penjaga = new Thread(() -> {
            try {
                Thread.sleep(BATAS_SALIN_RESTORE_MS);
            } catch (InterruptedException e) {
                return;
            }
            putusPenjaga.set(true);
            try {
                aliran.close();
            } catch (Exception ignored) {
            }
        }, "vw-salin-restore-penjaga");
        penjaga.setDaemon(true);
        penjaga.start();
        long mulai = System.currentTimeMillis();
        try (InputStream in = aliran;
                java.io.FileOutputStream out = new java.io.FileOutputStream(tujuan)) {
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                if (putusPenjaga.get()
                        || salinRestoreKedaluwarsa(
                                mulai, System.currentTimeMillis())) {
                    throw new Exception("penyedia berkas terlalu lama"
                            + " mengirim (>10 menit) - salinan dibatalkan");
                }
                total += n;
                if (total > Util.BATAS_UNZIP_RESTORE) {
                    throw new Exception("berkas pilihan melebihi batas "
                            + Util.BATAS_UNZIP_RESTORE + " byte");
                }
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (Exception e) {
            tujuan.delete();
            if (putusPenjaga.get()) {
                throw new Exception("penyedia berkas terlalu lama"
                        + " mengirim (>10 menit) - salinan dibatalkan");
            }
            throw e;
        } finally {
            penjaga.interrupt();
        }
        return tujuan;
    }

    // Audit 3075: intip dua byte pertama berkas restore -
    // true bila magic zip (PK), sama seperti deteksi
    // isZip di restoreDatabaseIsi. Gagal baca = false;
    // deteksi utama di hilir yang memutuskan.
    // Audit 3498: entri zip yang dilewati restore picker
    // wajib diinflasi-dibuang TERHITUNG ke batas unzip yang
    // sama seperti entri ditulis; closeEntry() polos
    // menginflasi tanpa batas (zip sampah 20 GB nol
    // menggantung restore selagi server mati + runBusy
    // tertahan). Mengembalikan total unzip baru; melempar
    // IOException bila batas terlampaui.
    // Audit 3630: tutup aliran entri ZipFile picker
    // restore; galat tutup tak menggagalkan restore.
    static void tutupAliranRestore(java.io.InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    static long lewatiEntriZipTerbatas(java.io.InputStream in, byte[] buf,
            long totalUnzip, int jumlahEntri) throws java.io.IOException {
        int len;
        while ((len = in.read(buf)) != -1) {
            totalUnzip = Util.tambahUkuranUnzip(totalUnzip, len,
                    Util.BATAS_UNZIP_RESTORE, jumlahEntri,
                    Util.BATAS_JUMLAH_ENTRI);
        }
        return totalUnzip;
    }

    static boolean berkasMulaiZip(java.io.File berkas) {
        try (java.io.InputStream in = new java.io.FileInputStream(berkas)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (Exception e) {
            return false;
        }
    }

    private void restoreDatabaseIsi(File berkas, String dataDirMentah) {
        String dataDir = dataDirMentah == null ? "" : dataDirMentah.trim();
        if (TextUtils.isEmpty(dataDir)) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        if (!ServerService.dataDirAman(dataDir)
                || !ServerService.dataDirKanonisAman(dataDir)) {
            toast(getString(R.string.folder_tidak_valid));
            appendUiLog("[app] Folder data tidak valid: '" + dataDir + "' - direset ke bawaan.");
            dataDir = ServerService.dataDirBawaanSegar();
        }
        File dbFile = new File(dataDir, "db.sqlite3");
        File preBackup = null;
        // Audit 2888: dideklarasikan di luar try agar
        // terbaca blok catch pemulih.
        boolean dbAdaSebelum = false;
        boolean tandaRestoreSendiri = false;

        java.util.Map<String, byte[]> tlsAsal = null;
        // Audit 3345: nama berkas TLS yang dilewati potret
        // (gagal dibaca) - dipakai toast jujur di akhir restore.
        java.util.List<String> tlsDilewati = new java.util.ArrayList<>();
        // Audit 1534: daftar lampiran/rsa_key yang ter-staging
        // di jalur picker ini — dulu jalur ini menulisnya
        // langsung ke nama akhir (lihat blok ekstrak).
        java.util.List<String> lampTerStaging =
                new java.util.ArrayList<>();
        JSONObject zipCfg = null;
        boolean zipCfgRusak = false;
        boolean zipCfgAda = false;
        try {

            // Audit 3018: cek ruang di depan seperti jalur
            // bot - dulu jalur picker langsung mematikan
            // server dan membuat pre-backup walau ruang
            // jelas tak cukup, kegagalannya baru muncul di
            // tengah jalan sebagai downtime yang sia-sia.
            long sisaRuang = TgBackup.freeBytes(
                    SettingsActivity.this, dataDir);
            if (sisaRuang < 0) {
                appendUiLog("[app] Cek ruang restore tak bisa"
                        + " dilakukan (ruang bebas tak terbaca)"
                        + " - cek dilewati.");
            } else if (berkas.length() + 5L * 1024 * 1024 > sisaRuang) {
                toast(getString(R.string.restore_gagal,
                        "storage tidak cukup (butuh "
                                + TgBackup.humanBytes(berkas.length()
                                        + 5L * 1024 * 1024)
                                + ", sisa "
                                + TgBackup.humanBytes(sisaRuang) + ")"));
                appendUiLog("[app] Restore dibatalkan: ruang bebas"
                        + " tak cukup.");
                return;
            }

            // Audit 3630: zip picker diverifikasi central
            // directory (CRC semua entri, entri ganda, magic
            // SQLite) SEBELUM server berhenti, sama seperti
            // jalur bot - dulu parser local-header memasang
            // entri yang tak pernah diverifikasi.
            String sidikZipRestore = null;
            if (berkasMulaiZip(berkas)) {
                String galatZip = TgBackup.verifikasiZip(berkas);
                sidikZipRestore = TgBackup.sidikBerkas(berkas);
                if (galatZip != null || sidikZipRestore == null) {
                    toast(getString(R.string.restore_gagal,
                            galatZip != null ? galatZip
                                    : "sidik berkas tak terbaca"));
                    appendUiLog("[app] Restore dibatalkan: verifikasi zip"
                            + " gagal (" + galatZip + ").");
                    return;
                }
            }

            if (!ServerService.stopAndWait(SettingsActivity.this,
                    ServerService.ANGGARAN_STOP_MIN_MS)) {
                toast(getString(R.string.restore_server_gagal_stop));
                appendUiLog("[app] Restore dibatalkan: server masih berjalan.");
                return;
            }
            if (ServerService.isProcessAlive()) {
                toast(getString(R.string.restore_server_jalan));
                appendUiLog("[app] Restore dibatalkan: server masih berjalan.");
                return;
            }

            if (!ServerService.bereskanServerYatim()) {
                toast(getString(R.string.restore_proses_lama));
                appendUiLog("[app] Restore dibatalkan: proses vaultwarden yatim masih hidup.");
                return;
            }

            TgBackup.hapusStagingRestore(new File(dataDir));
            TgBackup.hapusStagingTls(new File(dataDir));
            TgBackup.hapusStagingLampiranYatim(new File(dataDir));
            // Audit 2888: fakta "DB ada sebelum restore"
            // ditangkap di sini, sebelum apa pun diubah -
            // jadi dasar putusan rollback di pulihkanDbLama.
            dbAdaSebelum = dbFile.exists();
            if (dbAdaSebelum) {
                File backupDir = new File(dataDir, "backups");
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }

                boolean wajibCheckpoint = TgBackup.checkpointWajib(dbFile);
                if (wajibCheckpoint && !TgBackup.checkpointWal(dbFile)) {
                    // Sama seperti jalur bot: checkpoint gagal berarti
                    // transaksi terbaru masih hanya di -wal; jangan lanjut
                    // ke pre-backup yang akan kehilangannya (Audit 579).
                    // Return langsung (bukan throw) agar catch pemulih tak
                    // berjalan — DB live belum disentuh sama sekali. DB
                    // yang tak bisa dibuka dikecualikan (Audit 587).
                    toast(getString(R.string.restore_gagal,
                            getString(R.string.restore_checkpoint_gagal)));
                    appendUiLog("[app] Restore dibatalkan: checkpoint WAL"
                            + " gagal, transaksi terbaru bisa hilang bila"
                            + " dilanjutkan.");
                    return;
                }
                String ts = TgBackup.stempelUnik() + "-pre";
                preBackup = new File(backupDir, "db-backup-" + ts + ".sqlite3");
                TgBackup.copyFile(dbFile, preBackup);
                if (!wajibCheckpoint) {
                    TgBackup.salinPendampingWal(new File(dataDir), backupDir,
                            preBackup);
                }
                TgBackup.cleanupOldBackups(backupDir, preBackup);

                // Audit 3075: cermin Audit 3044 di jalur bot -
                // potret TLS diambil SEBELUM hapusWalShm.
                // Dulu potret baru diambil di cabang zip
                // sesudah WAL terhapus; potret null di sana
                // membatalkan restore tanpa rollback,
                // menyisakan transaksi ter-commit hanya di
                // pre-backup. Intip magic zip di sini agar
                // batalnya terjadi sebelum WAL disentuh.
                if (berkasMulaiZip(berkas)) {
                    tlsAsal = TgBackup.potretTls(new File(dataDir, "tls"),
                            tlsDilewati);
                    if (tlsAsal == null) {
                        toast(getString(R.string.restore_tls_potret_gagal));
                        appendUiLog("[app] Restore dibatalkan: potret TLS"
                                + " lama gagal dibaca.");
                        return;
                    }
                }

                TgBackup.hapusWalShm(new File(dataDir));
            }

            boolean restored = false;
            java.util.List<String> tlsTerStaging = new java.util.ArrayList<>();
            byte[] buf = new byte[64 * 1024];
            try (InputStream raw = new java.io.FileInputStream(berkas)) {

                PushbackInputStream in = new PushbackInputStream(raw, 2);
                byte[] magic = new byte[2];
                int n = 0;
                while (n < 2) {
                    int r = in.read(magic, n, 2 - n);
                    if (r <= 0) {
                        break;
                    }
                    n += r;
                }
                boolean isZip = n == 2 && magic[0] == 'P' && magic[1] == 'K';
                if (isZip) {
                    in.unread(magic, 0, n);

                    File dataFolder = new File(dataDir);
                    // Audit 3075: potret biasanya sudah
                    // diambil sebelum hapusWalShm; baris ini
                    // jaring pengaman bila intip awal gagal.
                    if (tlsAsal == null) {
                        tlsAsal = TgBackup.potretTls(
                                new File(dataFolder, "tls"), tlsDilewati);
                    }
                    if (tlsAsal == null) {
                        // Audit 3311: abort ini terjadi SESUDAH
                        // Audit 3311: hapusWalShm - return melewati catch
                        // Audit 3311: luar, jadi pulihkan DB lama di sini
                        // Audit 3311: langsung, simetris dengan blok
                        // Audit 3311: !restored (Audit 3086) dan galatDb
                        // Audit 3311: (Audit 3136). Belum ada staging
                        // Audit 3311: yang perlu dibersihkan di titik ini.
                        // Audit 3351: varian aman seperti jalur bot -
                        // galat rollback menempel sebagai suppressed
                        // pada galat asal, bukan hilang; pesan dipilih
                        // dari hasil pemulihan.
                        java.io.IOException asalTls = new java.io.IOException(
                                "potret TLS lama gagal dibaca");
                        TgBackup.pulihkanDbLamaAman(new File(dataDir), dbFile, preBackup,
                                dbAdaSebelum, asalTls);
                        toast(getString(R.string.restore_tls_potret_gagal));
                        appendUiLog("[app] Restore dibatalkan: potret TLS"
                                + " lama gagal dibaca - "
                                + TgBackup.teksHasilRollback(preBackup, asalTls, 0)
                                + ".");
                        return;
                    }
                    String canonBase = dataFolder.getCanonicalPath();
                    String awalanAman = canonBase + File.separator;
                    long totalUnzip = 0;
                    int jumlahEntri = 0;
                    // Audit 3630: ekstraksi dari central
                    // directory yang sama dengan verifikasi
                    // (ZipFile), sidik berkas dicocokkan ulang
                    // agar yang dipasang = yang diverifikasi;
                    // entri local-only tak lagi ikut terpasang.
                    if (sidikZipRestore == null || !sidikZipRestore.equals(
                            TgBackup.sidikBerkas(berkas))) {
                        throw new java.io.IOException(
                                "berkas restore berubah sesudah verifikasi");
                    }
                    java.util.Set<String> entriTerlihat =
                            new java.util.HashSet<>();
                    try (java.util.zip.ZipFile zf =
                            new java.util.zip.ZipFile(berkas)) {
                    java.util.Enumeration<? extends ZipEntry> semuaEntri =
                            zf.entries();
                    while (semuaEntri.hasMoreElements()) {
                        ZipEntry entry = semuaEntri.nextElement();
                        InputStream aliranEntri = entry.isDirectory()
                                ? null : zf.getInputStream(entry);

                        jumlahEntri++;
                        try {
                            Util.tambahUkuranUnzip(0, 0, Util.BATAS_UNZIP_RESTORE, jumlahEntri,
                                    Util.BATAS_JUMLAH_ENTRI);
                        } catch (java.io.IOException e) {
                            throw e;
                        }
                        String name = TgBackup.normalisasiEntriZip(entry.getName());
                        if (name == null) {
                            tutupAliranRestore(aliranEntri);
                            continue;
                        }
                        if (!entry.isDirectory()
                                && TgBackup.entriEkstrakGanda(
                                        entriTerlihat, name)) {
                            throw new java.io.IOException(
                                    "entri zip ganda: " + entry.getName());
                        }
                        if ("app-config.json".equals(name)) {
                            // Audit 3630: config ganda kini
                            // ditolak verifikasi/cek ganda di
                            // atas, bukan pertama-menang.
                            zipCfgAda = true;
                            // Audit 981: config rusak tidak boleh
                            // menggagalkan seluruh restore — samakan
                            // jalur bot: DB tetap direstore, config
                            // menjadi peringatan saja.
                            try {
                                zipCfg = new JSONObject(new String(
                                        TgBackup.bacaTerbatas(aliranEntri,
                                                TgBackup.BATAS_CONFIG_JSON),
                                        StandardCharsets.UTF_8));
                            } catch (Exception eCfg) {
                                zipCfgRusak = true;
                            }
                            tutupAliranRestore(aliranEntri);
                            continue;
                        }

                        if (!TgBackup.bolehTulisRestore(name)) {
                            tutupAliranRestore(aliranEntri);
                            continue;
                        }
                        if ("tls".equals(name) && !entry.isDirectory()) {

                            tutupAliranRestore(aliranEntri);
                            continue;
                        }

                        String staging = TgBackup.namaStagingRestore(name);
                        String stagingTls = TgBackup.namaStagingTls(name);
                        // Audit 1534: lampiran & rsa_key ikut skema
                        // staging Audit 1510 seperti jalur bot —
                        // entri direktori tetap dibuat atas nama
                        // aslinya, hanya berkas yang di-staging.
                        String stagingLamp = entry.isDirectory() ? null
                                : TgBackup.namaStagingLampiran(name);
                        if (staging != null && entry.isDirectory()) {

                            tutupAliranRestore(aliranEntri);
                            continue;
                        }
                        File out = new File(dataFolder, staging != null ? staging
                                : (stagingTls != null ? stagingTls
                                : (stagingLamp != null ? stagingLamp : name)));

                        String kanon = out.getCanonicalPath();
                        if (!kanon.equals(canonBase) && !kanon.startsWith(awalanAman)) {
                            tutupAliranRestore(aliranEntri);
                            continue;
                        }
                        if (entry.isDirectory()) {
                            out.mkdirs();
                        } else {
                            File parent = out.getParentFile();
                            if (parent != null) {
                                parent.mkdirs();
                            }
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                int len;
                                while ((len = aliranEntri.read(buf)) != -1) {
                                    totalUnzip = Util.tambahUkuranUnzip(totalUnzip, len,
                                            Util.BATAS_UNZIP_RESTORE, jumlahEntri,
                                            Util.BATAS_JUMLAH_ENTRI);
                                    fos.write(buf, 0, len);
                                }
                                if (staging != null || stagingTls != null
                                        || stagingLamp != null) {
                                    fos.flush();
                                    try {
                                        fos.getFD().sync();
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                            if (stagingTls != null) {
                                tlsTerStaging.add(name);
                            }
                            if (stagingLamp != null) {
                                lampTerStaging.add(name);
                            }
                        }
                        tutupAliranRestore(aliranEntri);
                        if (!entry.isDirectory() && name.equals("db.sqlite3")) {
                            restored = true;
                        }
                    }
                    }

                } else {

                    if (n <= 0) {
                        // Audit 3086: lempar agar catch
                        // menjalankan rollback (pulihkanDbLama
                        // + kembalikanTls) - return polos di
                        // sini dulu membiarkan WAL live yang
                        // sudah dihapus hilang tanpa pemulihan.
                        appendUiLog("[app] Restore gagal: file kosong");
                        throw new java.io.IOException(
                                getString(R.string.restore_kosong));
                    }
                    byte[] head = new byte[16];
                    head[0] = magic[0];
                    if (n > 1) {
                        head[1] = magic[1];
                    }
                    int off = n;
                    while (off < head.length) {
                        int r = in.read(head, off, head.length - off);
                        if (r <= 0) {
                            break;
                        }
                        off += r;
                    }
                    byte[] sqliteMagic = TgBackup.MAGIC_SQLITE;
                    boolean ok = off == head.length;
                    for (int i = 0; ok && i < sqliteMagic.length; i++) {
                        if (head[i] != sqliteMagic[i]) {
                            ok = false;
                        }
                    }
                    if (!ok) {
                        // Audit 3086: sama seperti berkas
                        // kosong di atas - lempar agar catch
                        // memulihkan database lama, bukan
                        // return sesudah hapusWalShm.
                        appendUiLog("[app] Restore gagal: header SQLite tidak cocok");
                        throw new java.io.IOException(
                                getString(R.string.restore_bukan_sqlite));
                    }
                    long salin = off;
                    File stagingDb = new File(dataDir,
                            TgBackup.namaStagingRestore("db.sqlite3"));
                    try (FileOutputStream fos = new FileOutputStream(stagingDb)) {
                        fos.write(head, 0, off);
                        int len;
                        while ((len = in.read(buf)) != -1) {
                            salin += len;
                            if (salin > Util.BATAS_UNZIP_RESTORE) {

                                throw new java.io.IOException(getString(R.string.galat_db_besar,
                                        TgBackup.humanBytes(Util.BATAS_UNZIP_RESTORE)));
                            }
                            fos.write(buf, 0, len);
                        }
                    }
                    if (salin < 512) {
                        throw new java.io.IOException(getString(R.string.galat_db_terpotong));
                    }

                    TgBackup.hapusWalShm(new File(dataDir));
                    restored = true;
                    // Audit 2822: jalur mentah tak bisa membawa
                    // -wal pendamping dari folder asal (berkas
                    // dipilih lewat SAF sebagai satu aliran) -
                    // beri tahu user agar tak mengira restore
                    // ini selalu lengkap.
                    appendUiLog("[app] Peringatan: restore dari berkas DB"
                            + " mentah tidak membawa berkas -wal pendamping."
                            + " Bila folder asal punya db.sqlite3-wal,"
                            + " transaksi terbarunya tidak ikut terpulihkan."
                            + " Pakai backup ZIP untuk restore lengkap.");
                }
            }
            if (!restored) {

                TgBackup.hapusStagingRestore(new File(dataDir));
                TgBackup.hapusStagingTls(new File(dataDir));
                TgBackup.hapusStagingLampiran(new File(dataDir),
                        lampTerStaging);
                TgBackup.hapusWalShm(new File(dataDir));
                TgBackup.kembalikanTls(new File(dataDir, "tls"), tlsAsal);
                // Audit 3086: blok batal ini membersihkan
                // staging sendiri tapi dulu tak pernah
                // memulihkan database lama - WAL live yang
                // dihapus di awal restore hilang diam-diam.
                // Audit 3351: varian aman seperti jalur bot -
                // galat rollback menempel sebagai suppressed
                // pada galat asal, bukan hilang; pesan dipilih
                // dari hasil pemulihan.
                java.io.IOException asalTanpaDb = new java.io.IOException(
                        "file zip tanpa db.sqlite3");
                TgBackup.pulihkanDbLamaAman(new File(dataDir), dbFile, preBackup,
                        dbAdaSebelum, asalTanpaDb);
                toast(getString(R.string.restore_tanpa_db));
                appendUiLog("[app] Restore gagal: file zip tanpa db.sqlite3 - "
                        + TgBackup.teksHasilRollback(preBackup, asalTanpaDb, 0)
                        + ".");
                return;
            }

            TgBackup.tandaiRestoreMulai(SettingsActivity.this);
            tandaRestoreSendiri = true;
            String galatDb = TgBackup.pasangDbRestoreAtomik(new File(dataDir));
            if (galatDb != null) {
                TgBackup.hapusStagingRestore(new File(dataDir));
                TgBackup.hapusStagingTls(new File(dataDir));
                TgBackup.hapusStagingLampiran(new File(dataDir),
                        lampTerStaging);
                TgBackup.kembalikanTls(new File(dataDir, "tls"), tlsAsal);
                // Audit 3136: blok ini memakai return sehingga
                // catch luar (yang memanggil pulihkanDbLama)
                // tak jalan - pulihkan di sini langsung,
                // simetris dengan blok !restored di atas.
                // Audit 3351: varian aman seperti jalur bot -
                // galat rollback menempel sebagai suppressed
                // pada galat asal, bukan hilang; pesan dipilih
                // dari hasil pemulihan.
                java.io.IOException asalDbRusak = new java.io.IOException(
                        "Backup rusak (" + galatDb + ")");
                TgBackup.pulihkanDbLamaAman(new File(dataDir), dbFile, preBackup,
                        dbAdaSebelum, asalDbRusak);
                toast(getString(R.string.restore_backup_rusak, galatDb));
                appendUiLog("[app] Restore gagal: " + galatDb + " - "
                        + TgBackup.teksHasilRollback(preBackup, asalDbRusak, 0)
                        + ".");
                TgBackup.tandaiRestoreSelesai(SettingsActivity.this);
                return;
            }

            boolean tlsGagalPasang = false;
            boolean tlsSiap = tlsTerStaging.isEmpty()
                    || TgBackup.tlsRestoreSiapPasang(new File(dataDir), tlsTerStaging);
            boolean tlsPasangOk = false;
            if (!tlsSiap) {
                TgBackup.hapusStagingTls(new File(dataDir));
                appendUiLog("[app] Sertifikat dari backup tidak dipasang:"
                        + " pasangan tidak lengkap, kosong, atau tidak cocok"
                        + " - TLS perangkat ini dipertahankan.");
            } else {
                try {
                    TgBackup.pasangTlsRestore(new File(dataDir), tlsTerStaging);
                    tlsPasangOk = true;
                } catch (Exception eTls) {
                    TgBackup.hapusStagingTls(new File(dataDir));
                    java.util.List<String> gagalTls =
                            TgBackup.kembalikanTls(new File(dataDir, "tls"), tlsAsal);
                    tlsGagalPasang = true;
                    appendUiLog("[app] Sertifikat dari backup gagal dipasang: " + eTls
                            + " - database baru dipertahankan, TLS lama dikembalikan."
                            + TgBackup.teksGagalRollbackTls(gagalTls));
                }
            }
            if (TgBackup.perluSinkronTlsSesudahRestore(!tlsTerStaging.isEmpty(),
                    tlsSiap, tlsPasangOk)
                    && !TgBackup.sinkronTlsKeInternal(SettingsActivity.this,
                            new File(dataDir))) {
                appendUiLog("[app] Peringatan: sinkron sertifikat ke salinan"
                        + " internal gagal - salinan internal mungkin"
                        + " tertinggal; mulai ulang server untuk"
                        + " menyelaraskannya.");
            }
            // Audit 1534: lampiran + rsa_key dipasang dari
            // staging hanya sesudah DB lolos pasang — titik tak
            // kembali yang sama seperti TLS dan jalur bot.
            java.util.List<String> gagalLampPicker =
                    TgBackup.pasangLampiranRestore(new File(dataDir),
                            lampTerStaging);
            if (!gagalLampPicker.isEmpty()) {
                StringBuilder sbLampPicker = new StringBuilder();
                for (int i = 0; i < gagalLampPicker.size() && i < 3; i++) {
                    if (i > 0) {
                        sbLampPicker.append(", ");
                    }
                    sbLampPicker.append(gagalLampPicker.get(i));
                }
                if (gagalLampPicker.size() > 3) {
                    sbLampPicker.append(", ...");
                }
                appendUiLog("[app] Peringatan: " + gagalLampPicker.size()
                        + " kunci RSA / lampiran gagal dipasang ("
                        + sbLampPicker + ") - salinan staging-nya"
                        + " (.restore-tmp) dibiarkan di folder data"
                        + " untuk pemulihan manual SEBELUM restore"
                        + " berikutnya (restore lain akan menyapunya).");
            }
            // Audit 1558: mulai titik ini restore SUDAH
            // terpasang utuh (DB + TLS + lampiran konsisten
            // dari backup yang sama) — kegagalan langkah
            // susulan (terapkan config, jadwalkan backup)
            // tak boleh memicu rollback catch luar yang
            // mengembalikan DB lama: itu memasangkan DB
            // lama dengan lampiran/kunci baru dan menghapus
            // staging gagal-pasang yang sengaja dibiarkan.
            try {
            if (zipCfgRusak) {
                appendUiLog("[app] Peringatan: app-config.json tidak terbaca"
                        + " - pengaturan TIDAK diterapkan.");
            }
            if (zipCfg != null) {
                JSONObject prefsZip = zipCfg.optJSONObject("prefs");
                if (!"tasirin-vaultwarden-host".equals(
                        zipCfg.optString("app", ""))) {
                    appendUiLog("[app] Peringatan: app-config.json bukan dari"
                            + " aplikasi ini - pengaturan TIDAK diterapkan.");
                } else if (prefsZip == null) {
                    appendUiLog("[app] Peringatan: app-config.json tidak"
                            + " memuat pengaturan - pengaturan TIDAK diterapkan.");
                } else {
                    paksaCacheUbah = true;
                    try {
                        TgBackup.applyPrefsFromJson(SettingsActivity.this,
                                prefsZip);
                    } catch (Exception eSet) {
                        appendUiLog("[app] Peringatan: pengaturan dari backup gagal"
                                + " diterapkan (" + eSet.getMessage() + ").");
                    }
                    sanitizePortPref();

                    SharedPreferences sp2 = getSharedPreferences(
                            ServerService.PREFS, MODE_PRIVATE);
                    TgBackup.schedule(SettingsActivity.this,
                            TgBackup.amanBoolean(sp2, TgBackup.KEY_TG_AUTO, false));
                    TgBot.schedule(SettingsActivity.this);
                    appendUiLog("[app] Pengaturan dari backup ikut diterapkan.");
                    // Audit 3497: reload prefs restore picker
                    // wajib tahan rotasi seperti impor/restore
                    // Tg (Audit 3375) - uiPost biasa membuangnya
                    // saat rotasi, field menampilkan nilai lama
                    // dan Start berikut menimpa port hasil
                    // restore diam-diam.
                    final int pesanMuatRestore = tlsGagalPasang
                            || !tlsDilewati.isEmpty()
                            ? R.string.restore_selesai_tls_gagal
                            : R.string.restore_selesai_restart;
                    uiPostTahanRotasi(this::reloadSettingsFromPrefs, () -> {
                        muatUlangRotasiPesan = pesanMuatRestore;
                        serahkanKeInstanceAktif();
                    });
                }
            }
            } catch (Exception ePasca) {
                appendUiLog("[app] Peringatan: restore terpasang, tetapi"
                        + " langkah susulan gagal (" + ePasca.getMessage()
                        + ") - database baru tetap dipakai.");
            } finally {
                // Audit 1572: penanda selesai dibersihkan di
                // SEMUA jalan keluar segmen ini (meniru jalur
                // bot, yang memasangnya di finally) —
                // penanda tertinggal dibaca BootReceiver
                // sebagai restore terputus pada boot berikut.
                TgBackup.tandaiRestoreSelesai(SettingsActivity.this);
            }
            toast(getString(tlsGagalPasang || !tlsDilewati.isEmpty()
                    ? R.string.restore_selesai_tls_gagal
                    : R.string.restore_selesai_restart));
            appendUiLog("[app] DB direstore. Ukuran: " + dbFile.length() + " bytes");
        } catch (Exception e) {

            // Audit 3351: pulihkan lewat varian aman
            // seperti jalur bot - galat rollback menempel
            // sebagai suppressed pada galat asal (e),
            // bukan hilang di catch kosong; pesan dipilih
            // dari hasil pemulihan, bukan dari
            // preBackup.exists(). Baris pesan keluar dari
            // try penelan agar selalu tercetak - dulu ia
            // ada di dalam try yang sama, sehingga
            // rollback yang melempar menghapus pesannya
            // sendiri tanpa jejak.
            int ditekanSebelum = e.getSuppressed().length;
            try {
                TgBackup.hapusStagingTls(new File(dataDir));
                TgBackup.hapusStagingLampiran(new File(dataDir),
                        lampTerStaging);
                TgBackup.kembalikanTls(new File(dataDir, "tls"), tlsAsal);
                TgBackup.pulihkanDbLamaAman(new File(dataDir), dbFile, preBackup,
                        dbAdaSebelum, e);
                if (tandaRestoreSendiri) {
                    TgBackup.tandaiRestoreSelesai(SettingsActivity.this);
                }
            } catch (Exception ignored) {
            }
            appendUiLog("[app] Restore gagal: "
                    + TgBackup.teksHasilRollback(preBackup, e, ditekanSebelum)
                    + ".");
            toast(getString(R.string.restore_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Restore failed: " + e);
        }
    }

    private void tanyaRestoreTelegram(final File tmp, final String fname) {
        restoreTgTertundaFile = tmp;
        restoreTgTertundaNama = fname;
        // Penjaga dialog-tampil seperti jalur impor (Audit 853): tanpa
        // ini, onResume yang berputar saat dialog masih terbuka (layar
        // PIN, dialog izin, pindah aplikasi) menumpuk dialog kedua yang
        // berbagi berkas & field tertunda yang sama.
        if (dialogRestoreTgTampil) {
            return;
        }
        dialogRestoreTgTampil = true;
        confirmDestruktif(getString(R.string.restore_tg_judul),
                getString(R.string.restore_tg_pesan, fname),
                () -> {
                    dialogRestoreTgTampil = false;
                    restoreTgTertundaFile = null;
                    restoreTgTertundaNama = null;
                    // Audit 3327: runBusy bisa menolak (tugas lain
                    // Audit 3327: berjalan / antrean penuh) - bila
                    // Audit 3327: ditolak, restoreTelegramTerkonfirmasi
                    // Audit 3327: tak pernah jalan dan finally pelepas
                    // Audit 3327: kuncinya tak pernah jalan; lepas di
                    // Audit 3327: sini dan buang unduhan yang tak jadi
                    // Audit 3327: dipulihkan, kalau tidak kunci bocor
                    // Audit 3327: selamanya (onDestroy tak bisa menolong:
                    // Audit 3327: berkas tertunda sudah dinolkan di atas).
                    if (!runBusy(() -> restoreTelegramTerkonfirmasi(tmp))) {
                        if (restoreTgKunciDipegang) {
                            restoreTgKunciDipegang = false;
                            TgBackup.lepasRestore();
                        }
                        try {
                            tmp.delete();
                        } catch (Exception ignored) {
                        }
                    }
                },
                () -> {
                    dialogRestoreTgTampil = false;
                    restoreTgTertundaFile = null;
                    restoreTgTertundaNama = null;
                    if (restoreTgKunciDipegang) {
                        restoreTgKunciDipegang = false;
                        TgBackup.lepasRestore();
                    }
                    try {
                        tmp.delete();
                    } catch (Exception ignored) {
                    }
                });
    }

    private void restoreFromTelegram() {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(this::restoreFromTelegram);
            return;
        }
        String inputDir = dataDirInput.getText().toString().trim();
        if (!TextUtils.isEmpty(inputDir)) {

            String aman = ServerService.amankanDataDir(inputDir);
            if (!ServerService.dataDirAman(inputDir) || !ServerService.dataDirKanonisAman(inputDir)) {
                toast(getString(R.string.folder_bawaan));
                // Audit 3187: bawaan harus jadi nilai efektif
                // yang disimpan + tampil - dulu prefs tetap
                // menyimpan jalur symlink dan field tetap
                // menampilkannya, seolah vault di folder itu
                // (pola Audit 2830 di saveAndStart).
                aman = ServerService.dataDirBawaanSegar();
                dataDirInput.setText(aman);
                dasarDataDir = aman;
            }
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                    .putString(ServerService.KEY_DATA_DIR, aman).apply();
            paksaCacheUbah = true;
        }
        // Audit 3017: kunci diambil SEBELUM unduh dan
        // ditahan melewati dialog - penanda backup
        // dibaca saat unduh, jadi backup baru tak bisa
        // mendarat di tengah jalan dan membuat
        // pengguna memulihkan berkas yang lebih lama
        // dari yang ia kira (paritas jalur bot).
        // Audit 3316: kunci diambil DI DALAM tugas, bukan
        // Audit 3316: sebelumnya (pola Audit 1042) - runBusy
        // Audit 3316: yang menolak (CAS tugasBerjalan gagal)
        // Audit 3316: tak pernah menjalankan tugas, jadi kunci
        // Audit 3316: yang diambil di luar akan bocor selamanya:
        // Audit 3316: tak ada jalur lepas (onDestroy hanya
        // Audit 3316: melepas bila restoreTgTertundaFile != null,
        // Audit 3316: di jalur ini null) dan TUGAS_DATA_JALAN
        // Audit 3316: yang sama dipakai kunciBackup ikut terkunci.
        runBusy(() -> {
            if (!TgBackup.kunciRestore()) {
                toast(getString(R.string.tugas_lain_jalan));
                appendUiLog("[app] Restore ditolak: tugas backup/restore"
                        + " lain sedang berjalan.");
                return;
            }
            restoreTgKunciDipegang = true;

            // Audit 3398: satu-satunya konstruksi cache-dir telanjang
            // di berkas ini - cacheDirAtauGagal menolak dini dengan
            // pesan jelas ("Cache tak tersedia"), bukan path relatif
            // yang gagal membingungkan di unduhan. Dijaga di sini
            // (bukan di dalam try unduh) karena runBusy menerima
            // Runnable - checked exception tak bisa keluar dari
            // lambda; kunci dilepas + toast yang sama seperti catch
            // unduh, lalu return.
            File cacheTg;
            try {
                cacheTg = cacheDirAtauGagal(getCacheDir());
            } catch (Exception e) {
                if (restoreTgKunciDipegang) {
                    restoreTgKunciDipegang = false;
                    TgBackup.lepasRestore();
                }
                toast(getString(R.string.backup_ambil_gagal,
                        String.valueOf(e.getMessage())));
                appendUiLog("[tg] Failed to fetch backup: " + e);
                return;
            }
            File tmp = new File(cacheTg,
                    "vwtg-restore-" + TgBackup.stempelUnik() + ".zip");
            try {

                String name = TgBackup.downloadLastBackup(getApplicationContext(), tmp);
                final String fname = name;

                ui.post(() -> {
                    // Audit 3375: rotasi di tengah unduh dulu
                    // membuang permintaan restore diam-diam
                    // (unduhan dihapus + kunci dilepas tanpa kabar).
                    // Bila mati karena ganti konfigurasi, serahkan
                    // unduhan + kunci ke instance baru; Back tetap
                    // membuang seperti dulu.
                    if (perluSimpanRotasi(isFinishing() || isDestroyed(),
                            isChangingConfigurations())) {
                        restoreRotasiFile = tmp;
                        restoreRotasiNama = fname;
                        serahkanKeInstanceAktif();
                        return;
                    }
                    if (isFinishing() || isDestroyed()) {
                        try {
                            tmp.delete();
                        } catch (Exception ignored) {
                        }
                        if (restoreTgKunciDipegang) {
                            restoreTgKunciDipegang = false;
                            TgBackup.lepasRestore();
                        }
                        return;
                    }
                    tanyaRestoreTelegram(tmp, fname);
                });
            } catch (Exception e) {
                try {
                    tmp.delete();
                } catch (Exception ignored) {
                }
                if (restoreTgKunciDipegang) {
                    restoreTgKunciDipegang = false;
                    TgBackup.lepasRestore();
                }
                toast(getString(R.string.backup_ambil_gagal, String.valueOf(e.getMessage())));
                appendUiLog("[tg] Failed to fetch backup: " + e);
            }
        });
    }

    private void restoreTelegramTerkonfirmasi(File unduhan) {
        // Audit 3017: kepemilikan kunci dari
        // restoreFromTelegram diambil alih di sini dan
        // dilepas di finally, apa pun hasil restorenya.
        // Audit 3334: flag dari Bundle bisa lebih tua dari
        // Audit 3334: proses - mati proses membuat kunci statis
        // Audit 3334: hilang sementara flag tersimpan; percaya
        // Audit 3334: flag hanya bila kunci statis sungguh dipegang,
        // Audit 3334: kalau tidak ambil segar lewat restoreFromZip
        // Audit 3334: (fail-closed, seperti perilaku lama).
        boolean dipegang = restoreTgKunciDipegang && TgBackup.restoreJalan();
        restoreTgKunciDipegang = false;

        File plain = null;
        try {
            // Audit 3374: cache null ditolak di dalam try
            // yang sama - catch-nya sudah men-toast
            // restore_gagal beserta pesan galatnya.
            plain = new File(cacheDirAtauGagal(getCacheDir()),
                    unduhan.getName().replace(".zip", "-dec.zip"));
            File zip = unduhan;
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String pass = TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, "");
            if (TgBackup.isEncrypted(unduhan)) {
                if (pass == null || pass.trim().isEmpty()) {
                    toast(getString(R.string.backup_terenkripsi));
                    return;
                }
                TgBackup.decryptFile(unduhan, plain, pass.trim());
                zip = plain;
            }
            restoreFromZip(zip, dipegang);
        } catch (Exception e) {
            toast(getString(R.string.restore_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Restore failed: " + e);
        } finally {
            if (dipegang) {
                TgBackup.lepasRestore();
            }
            try {
                unduhan.delete();
            } catch (Exception ignored) {
            }
            try {
                plain.delete();
            } catch (Exception ignored) {
            }
        }
    }

    // Audit 3017: kunciDipegang=true berarti kunci
    // sudah dipegang pemanggil dan pelepasannya
    // tanggung jawab pemanggil.
    private void restoreFromZip(File zip, boolean kunciDipegang) {
        if (!kunciDipegang && !TgBackup.kunciRestore()) {
            toast(getString(R.string.tugas_lain_jalan));
            appendUiLog("[app] Restore ditolak: tugas backup/restore lain sedang berjalan.");
            return;
        }
        try {
            appendUiLog("[app] Menghentikan server sebelum restore...");

            String msg = TgBackup.restoreFromZip(getApplicationContext(), zip);
            // Audit 2996: toast memilih varian jujur -
            // peringatan TLS di pesan hasil tak lagi
            // hanya masuk log seperti dulu.
            boolean adaPeringatanTls =
                    TgBackup.pesanRestoreAdaPeringatanTls(msg);
            // Audit 3375: seperti impor - restore mengubah prefs,
            // jadi reload yang terbuang rotasi membuat field basi
            // dan Start berikut menimpa hasil restore.
            uiPostTahanRotasi(() -> {
                reloadSettingsFromPrefs();
                toast(getString(adaPeringatanTls
                        ? R.string.restore_selesai_tls_gagal
                        : R.string.restore_selesai_mulai));
            }, () -> {
                muatUlangRotasiPesan = adaPeringatanTls
                        ? R.string.restore_selesai_tls_gagal
                        : R.string.restore_selesai_mulai;
                serahkanKeInstanceAktif();
            });
            appendUiLog("[app] " + msg);
        } catch (Exception e) {
            toast(getString(R.string.restore_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Restore failed: " + e);
        } finally {
            if (!kunciDipegang) {
                TgBackup.lepasRestore();
            }
        }
    }

    private void mintaExport() {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(this::mintaExport);
            return;
        }
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        String pass = TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, "");
        boolean terkunci = pass != null && !pass.trim().isEmpty();
        confirmDestruktif(KUNCI_KONFIRM_EKSPOR,
                getString(R.string.ekspor_setelan_judul),
                terkunci ? getString(R.string.ekspor_setelan_pesan_enkrip)
                        : getString(R.string.ekspor_setelan_pesan_plain),
                () -> {

                    String dir = dataDirInput.getText() == null ? ""
                            : dataDirInput.getText().toString();
                    runBusy(() -> exportConfig(dir));
                }, null);
    }

    static final int BATAS_FILE_EXPORT = 3;

    static java.util.List<String> pilihHapusBatasExport(
            java.util.Map<String, Long> namaKeWaktu, int batas, String kecualikan) {
        java.util.List<java.util.Map.Entry<String, Long>> semua =
                new java.util.ArrayList<>(namaKeWaktu.entrySet());
        java.util.Collections.sort(semua,
                (a, b) -> Long.compare(b.getValue(), a.getValue()));
        java.util.List<String> hapus = new java.util.ArrayList<>();

        int jatah = batas;
        if (kecualikan != null && namaKeWaktu.containsKey(kecualikan) && jatah > 0) {
            jatah--;
        }
        int simpan = 0;
        for (java.util.Map.Entry<String, Long> e : semua) {
            if (kecualikan != null && kecualikan.equals(e.getKey())) {
                continue;
            }
            simpan++;
            if (simpan > jatah) {
                hapus.add(e.getKey());
            }
        }
        return hapus;
    }

    // Audit 2832: varian statis kebijakan sapu yang sama
    // untuk start service/aplikasi - di proses segar tak
    // ada berkas tertunda yang perlu dikecualikan; pagar
    // TTL melindungi ekspor yang sedang berjalan di
    // proses yang sama. Hanya keluarga app-config: zip
    // restore tertunda tetap urusan sapuan instans yang
    // tahu berkas tertundanya (Audit 852).
    static void sapuExportPlainCacheStatis(File cacheDir) {
        try {
            if (cacheDir == null) {
                return;
            }
            File[] sisa = cacheDir.listFiles();
            if (sisa == null) {
                return;
            }
            long kini = System.currentTimeMillis();
            for (File f : sisa) {
                try {
                    String n = f.getName();
                    if (!n.startsWith("app-config-") || !n.endsWith(".json")) {
                        continue;
                    }
                    if (sisaEnkripTmp(n)) {
                        // Audit 3728: enctmp ekspor terenkripsi
                        // yang sedang berjalan tak dihapus
                        // sapuan statis start service - pagar
                        // umur berkas kerja yang sama dengan
                        // sapuan instans (Audit 3622).
                        if (berkasKerjaBolehDisapu(
                                TgBackup.umurBerkasSapu(
                                        f.lastModified(), kini,
                                        TTL_BERKAS_KERJA_MS))) {
                            f.delete();
                        }
                        continue;
                    }
                    // Audit 3728: umur lewat umurBerkasSapu -
                    // mtime masa depan dihitung basi, bukan
                    // di-clamp 0 yang membuatnya tak pernah
                    // tersapu jalur statis.
                    long umur = TgBackup.umurBerkasSapu(
                            f.lastModified(), kini,
                            EXPORT_PLAIN_TTL_MS);
                    if (umur > EXPORT_PLAIN_TTL_MS) {
                        f.delete();
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void bersihkanExportPlainCache() {
        try {
            File pending = exportPlainTertunda;
            String pendingPath = pending == null ? null : pending.getAbsolutePath();
            boolean segar = pending != null
                    && SystemClock.elapsedRealtime() - exportPlainPada < EXPORT_PLAIN_TTL_MS;
            String pendingNamaSegar = segar && pending != null ? pending.getName() : null;
            // Audit 3449: situs getCacheDir() mentah terakhir -
            // NPE saat cache null dulu ditelan catch di bawah
            // tanpa log; kini cacheDirAtauGagal menolak dini
            // dengan pesan jelas, seperti 13 situs lain di
            // berkas ini.
            File[] sisa = cacheDirAtauGagal(getCacheDir()).listFiles();
            if (sisa != null) {
                for (File f : sisa) {
                    String n = f.getName();
                    if (n.startsWith("app-config-") && n.endsWith(".json")) {

                        if (sisaEnkripTmp(n)) {
                            // Audit 3622: enctmp ekspor berjalan
                            // (instance lama) tak dihapus.
                            if (berkasKerjaBolehDisapu(TgBackup.umurBerkasSapu(
                                    f.lastModified(),
                                    System.currentTimeMillis(),
                                    TTL_BERKAS_KERJA_MS))) {
                                f.delete();
                            }
                            continue;
                        }
                        boolean pendingSegar = pendingPath != null
                                && pendingPath.equals(f.getAbsolutePath())
                                && segar;
                        if (pendingSegar) {
                            continue;
                        }

                        long umur = TgBackup.umurBerkasSapu(
                                f.lastModified(), System.currentTimeMillis(),
                                EXPORT_PLAIN_TTL_MS);
                        if (umur > EXPORT_PLAIN_TTL_MS) {
                            f.delete();
                        }
                        continue;
                    }
                    if (n.startsWith("vwtg-restore-") && n.endsWith(".zip")) {
                        // Berkas restore Telegram yang masih TERTUNDA
                        // konfirmasinya tak boleh disapu walau melewati
                        // TTL: keadaan tertunda kini hidup di Bundle dan
                        // bisa melewati 1 jam (Audit 852; pola yang sama
                        // dengan pengecualian berkas impor tertunda).
                        if (restoreTgTertundaFile != null
                                && f.getAbsolutePath().equals(
                                        restoreTgTertundaFile.getAbsolutePath())) {
                            continue;
                        }
                        // Audit 3375: unduhan yang distash rotasi
                        // (dialog belum tampil) juga dikecualikan -
                        // unduhan lambat bisa melewati TTL sebelum
                        // pengurasan sempat jalan.
                        if (restoreRotasiFile != null
                                && f.getAbsolutePath().equals(
                                        restoreRotasiFile.getAbsolutePath())) {
                            continue;
                        }
                        long umur = TgBackup.umurBerkasSapu(
                                f.lastModified(), System.currentTimeMillis(),
                                RESTORE_TG_TTL_MS);
                        if (umur > RESTORE_TG_TTL_MS) {
                            f.delete();
                        }
                        continue;
                    }
                    // Audit 3051: pola diperluas ke .bin.dec -
                    // plaintext hasil dekripsi restore pemilih
                    // dulu lolos dari semua penyapu (cabang ini
                    // menuntut akhiran .bin, penyapu TgBackup
                    // tak mengenal awalan restore-pilih-).
                    if (n.startsWith("restore-pilih-") && (n.endsWith(".bin")
                            || n.endsWith(".bin.dec"))) {
                        // Audit 993: salinan restore pemilih (Audit
                        // 982) sebelumnya hanya terhapus di jalur
                        // finally — proses yang mati di tengah restore
                        // meninggalkan yatim sampai 200 MB selamanya.
                        // Sapu berbasis umur seperti keluarga
                        // sementara lain; salinan yang sedang dipakai
                        // dikecualikan (restore pemilih tak punya
                        // keadaan dialog tertunda, jadi hanya itu
                        // pengecualiannya).
                        long umur = TgBackup.umurBerkasSapu(
                                f.lastModified(), System.currentTimeMillis(),
                                RESTORE_TG_TTL_MS);
                        // Audit 1013: pengecualian salinan aktif
                        // dibatasi TTL yang sama — pengecualian yang
                        // dipulihkan dari Bundle bisa basi (proses
                        // mati di tengah restore) dan tak boleh
                        // melindungi yatim selamanya; salinan yang
                        // sungguh sedang dibaca thread pekerja
                        // umurnya jauh di bawah TTL.
                        File aktif = salinanRestorePilihAktif;
                        if (umur <= RESTORE_TG_TTL_MS
                                && aktif != null
                                && (f.getAbsolutePath().equals(aktif.getAbsolutePath())
                                        || f.getAbsolutePath().equals(
                                                aktif.getAbsolutePath() + ".dec"))) {
                            continue;
                        }
                        if (umur > RESTORE_TG_TTL_MS) {
                            f.delete();
                        }
                        continue;
                    }
                    if (n.startsWith(TgBackup.PREFIX_PLAIN_TMP)) {

                        long umur = TgBackup.umurBerkasSapu(
                                f.lastModified(), System.currentTimeMillis(),
                                TgBackup.UMUR_DEC_TMP_MS);
                        if (umur > TgBackup.UMUR_DEC_TMP_MS) {
                            f.delete();
                        }
                    }
                }
            }
            batasiFileExportCache(pendingNamaSegar, sisa);
        } catch (Exception e) {
            // Audit 3449: kegagalan sapu (termasuk cache tak
            // tersedia dari cacheDirAtauGagal di atas) dulu
            // ditelan tanpa jejak - berkas ekspor polos /
            // salinan restore tertinggal tanpa kabar. Kini
            // dicatat supaya tertundanya sapuan terlihat.
            appendUiLog("[app] Sapuan cache ekspor gagal: " + e);
        }
    }

    private void batasiFileExportCache(String pendingNamaSegar, File[] kini) {
        try {
            if (kini == null) {
                return;
            }
            java.util.Map<String, Long> peta = new java.util.HashMap<>();
            java.util.Map<String, File> berkas = new java.util.HashMap<>();
            for (File f : kini) {
                String n = f.getName();

                if (n.startsWith("app-config-") && n.endsWith(".json") && !sisaEnkripTmp(n)) {
                    peta.put(n, f.lastModified());
                    berkas.put(n, f);
                }
            }
            for (String n : pilihHapusBatasExport(peta, BATAS_FILE_EXPORT, pendingNamaSegar)) {
                try {
                    File t = berkas.get(n);
                    if (t != null) {
                        t.delete();
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private final java.util.concurrent.atomic.AtomicBoolean sapuCacheJalan =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private void sapuCacheLatar() {
        if (!sapuCacheJalan.compareAndSet(false, true)) {
            return;
        }
        boolean masuk = Util.jalankanBg(() -> {
            try {
                sapuExportPlainBasi();
                sapuSisaImpor();
            } finally {
                sapuCacheJalan.set(false);
            }
        });
        if (!masuk) {

            sapuCacheJalan.set(false);
        }
    }

    private void sapuExportPlainBasi() {
        try {
            File pending = exportPlainTertunda;
            if (pending != null
                    && SystemClock.elapsedRealtime() - exportPlainPada >= EXPORT_PLAIN_TTL_MS) {
                pending.delete();

                if (exportPlainTertunda == pending) {
                    exportPlainTertunda = null;
                }
            }
        } catch (Exception ignored) {
        } finally {
            bersihkanExportPlainCache();
        }
    }

    // Audit 3375: peluncur share sheet hasil ekspor - dipisah
    // dari exportConfig supaya instance baru sesudah rotasi bisa
    // meluncurkannya ulang dari slot eksporRotasi* dengan
    // konteksnya sendiri (bukan konteks instance lama yang mati).
    private void luncurkanBagiConfig(String path, String mime) {
        Uri uri = Uri.parse("content://" + FileShareProvider.AUTHORITY + Uri.encode(path, "/"));
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {

            startActivityForResult(
                    Intent.createChooser(send,
                            getString(R.string.config_bagikan_chooser)),
                    REQ_SHARE_CONFIG);
        } catch (Exception e2) {
            exportPlainTertunda = null;
            toast(getString(R.string.berkas_tersimpan, path));
            appendUiLog("[app] Config tersimpan (bagi gagal): " + path);
            return;
        }
        toast(getString(R.string.config_diekspor, path));
        appendUiLog("[app] Config export: " + path);
    }

    private void exportConfig(String dataDirMentah) {
        try {
            String dataDir = dataDirMentah == null ? "" : dataDirMentah.trim();
            if (TextUtils.isEmpty(dataDir)) {
                dataDir = ServerService.dataDirBawaanSegar();
            }
            if (!ServerService.dataDirAman(dataDir)
                    || !ServerService.dataDirKanonisAman(dataDir)) {
                toast(getString(R.string.folder_tidak_valid));
                appendUiLog("[app] Folder data tidak valid: '" + dataDir + "' - direset ke bawaan.");
                dataDir = ServerService.dataDirBawaanSegar();
            }
            File backupDir = new File(dataDir, "backups");
            if (!backupDir.exists()) {
                backupDir.mkdirs();
            }
            String ts = TgBackup.stempelUnik();
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            byte[] bytes = TgBackup.configJson(sp).getBytes(StandardCharsets.UTF_8);

            bersihkanExportPlainCache();

            String pass = TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, "");
            final File out;
            final String mime;
            if (pass != null && !pass.trim().isEmpty()) {

                File plain = new File(cacheDirAtauGagal(getCacheDir()),
                        PREFIX_ENCTMP + ts + ".json");
                File enc = new File(backupDir, "app-config-" + ts + ".json.enc");
                try {
                    try (FileOutputStream fos = new FileOutputStream(plain)) {
                        fos.write(bytes);
                    }
                    TgBackup.encryptFile(plain, enc, pass.trim());
                } finally {

                    try {
                        plain.delete();
                    } catch (Exception ignored) {
                    }
                }
                out = enc;
                mime = "application/octet-stream";
            } else {
                out = new File(cacheDirAtauGagal(getCacheDir()),
                        "app-config-" + ts + ".json");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(bytes);
                }
                mime = "application/json";
            }
            sapuExportEnkripLama(backupDir);
            final String path = out.getAbsolutePath();
            final boolean plain = !path.endsWith(".enc");
            if (plain) {
                exportPlainTertunda = new File(path);
                exportPlainPada = SystemClock.elapsedRealtime();
            }
            // Audit 3375: penyelesaian ekspor tak boleh hilang
            // saat rotasi - share sheet diluncurkan ulang oleh
            // instance baru lewat slot eksporRotasi*.
            uiPostTahanRotasi(() -> luncurkanBagiConfig(path, mime),
                    () -> {
                        eksporRotasiPath = path;
                        eksporRotasiMime = mime;
                        eksporRotasiPlain = plain;
                        serahkanKeInstanceAktif();
                    });
        } catch (Exception e) {
            toast(getString(R.string.config_ekspor_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Config export failed: " + e);
        }
    }

    @SuppressWarnings("deprecation")
    private void pickImportFile() {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(this::pickImportFile);
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);

            intent.setType("*/*");
            // Audit 3386: tawarkan grant persistable agar dialog
            // konfirmasi tahan-mati-proses benar-benar bisa baca.
            intent.addFlags(flagIzinPemilihBerkas());
            intent.putExtra(Intent.EXTRA_MIME_TYPES,
                    new String[]{"application/json", "application/octet-stream"});
            startActivityForResult(intent, REQ_IMPORT);
        } catch (Exception e) {
            toast(getString(R.string.pemilih_berkas_gagal, String.valueOf(e.getMessage())));
        }
    }

    private void importConfig(Uri uri) {
        try {
            String capImpor = TgBackup.stempelUnik();
            File tmp = new File(cacheDirAtauGagal(getCacheDir()),
                    "vwcfg-import-" + capImpor + ".bin");

            try (InputStream awal = getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                if (awal == null) {
                    toast(getString(R.string.config_impor_berkas));
                    appendUiLog("[app] Import ditolak: stream file null");
                    tmp.delete();
                    return;
                }
                // Audit 3397: pola yang sama dengan
                // salinUriKeCacheRestore (Audit 3007) - penyedia
                // dokumen (cloud/jaringan) bisa berhenti mengirim
                // tanpa batas waktu; salinan kini bertenggat total
                // 10 menit: loop memeriksa tenggat tiap blok dan
                // thread penjaga menutup stream saat tenggat lewat
                // agar baca yang menggantung ikut putus, bukan
                // mengunci tugas runBusy selamanya.
                final InputStream aliran = awal;
                final java.util.concurrent.atomic.AtomicBoolean putusPenjaga =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                Thread penjaga = new Thread(() -> {
                    try {
                        Thread.sleep(BATAS_SALIN_RESTORE_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    putusPenjaga.set(true);
                    try {
                        aliran.close();
                    } catch (Exception ignored) {
                    }
                }, "vw-impor-penjaga");
                penjaga.setDaemon(true);
                penjaga.start();
                long mulai = System.currentTimeMillis();
                try {
                    byte[] buf = new byte[8192];
                    int total = 0;
                    int n;
                    while ((n = awal.read(buf)) != -1) {
                        if (putusPenjaga.get()
                                || salinKedaluwarsa(
                                        mulai, System.currentTimeMillis())) {
                            throw new java.io.IOException(
                                    "penyedia berkas terlalu lama mengirim"
                                            + " (>10 menit) - impor dibatalkan");
                        }
                        total += n;
                        if (total > 512 * 1024) {
                            throw new java.io.IOException(getString(R.string.config_terlalu_besar));
                        }
                        fos.write(buf, 0, n);
                    }
                } catch (Exception e) {
                    if (putusPenjaga.get()) {
                        throw new java.io.IOException(
                                "penyedia berkas terlalu lama mengirim"
                                        + " (>10 menit) - impor dibatalkan");
                    }
                    throw e;
                } finally {
                    penjaga.interrupt();
                }
            }
            File src = tmp;
            if (TgBackup.isEncrypted(tmp)) {

                String sidikImpor = sidikBerkas(tmp);
                pulihkanGagalImporDariPrefs();
                if (imporDiblokir(ambilGagalImpor(sidikImpor))) {
                    tmp.delete();
                    sapuSisaImpor();
                    toast(getString(R.string.config_impor_salah_terlalu));
                    appendUiLog("[app] Import diblokir: password salah 5x (berkas sama)");
                    return;
                }
                SharedPreferences sp0 = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
                String pass0 = TgBackup.amanString(sp0, TgBackup.KEY_TG_PASS, "");
                if (pass0 == null || pass0.trim().isEmpty()) {

                    tanyaPasswordImpor(tmp, capImpor,
                            getString(R.string.config_terenkripsi_tanya),
                            sidikImpor);
                    return;
                }
                File plain = new File(cacheDirAtauGagal(getCacheDir()),
                        "vwcfg-import-" + capImpor + "-dec.json");
                try {
                    TgBackup.decryptFile(tmp, plain, pass0.trim());
                } catch (Exception e) {

                    appendUiLog("[app] Import: password perangkat tak cocok, tanya password asal");
                    tanyaPasswordImpor(tmp, capImpor,
                            getString(R.string.config_sandi_beda),
                            sidikImpor);
                    return;
                }
                tmp.delete();
                src = plain;
            }
            terapkanImporJson(src, true);
        } catch (Exception e) {
            sapuSisaImpor();
            toast(getString(R.string.config_impor_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Config import failed: " + e);
        }
    }

    private void terapkanImporJson(File src, boolean dariRunBusyImpor) {
        if (imporDitahan(dariRunBusyImpor, tugasBerjalan.get(),
                TgBackup.tugasDataJalan())) {
            try {
                src.delete();
            } catch (Exception ignored) {
            }
            toast(getString(R.string.masih_bekerja));
            appendUiLog("[app] Import dibatalkan: tugas backup/restore masih berjalan.");
            return;
        }
        try {
            String json;
            try (InputStream in = new java.io.FileInputStream(src)) {
                json = new String(readCapped(in, 512 * 1024,
                        getString(R.string.config_terlalu_besar)), StandardCharsets.UTF_8);
            }
            src.delete();
            JSONObject root = new JSONObject(json);
            if (!"tasirin-vaultwarden-host".equals(root.optString("app", ""))) {
                toast(getString(R.string.config_tidak_valid_app));
                appendUiLog("[app] Import ditolak: marker app tidak cocok");
                return;
            }
            JSONObject prefs = root.optJSONObject("prefs");
            if (prefs == null) {
                toast(getString(R.string.config_tidak_valid));
                return;
            }
            paksaCacheUbah = true;
            TgBackup.applyPrefsFromJson(this, prefs);
            sanitizePortPref();

            SharedPreferences sp2 = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            sp2.edit().putBoolean(KEY_WIZARD_DONE, true).apply();
            TgBackup.schedule(SettingsActivity.this,
                    TgBackup.amanBoolean(sp2, TgBackup.KEY_TG_AUTO, false));
            TgBot.schedule(SettingsActivity.this);
            // Audit 3448: impor bisa mengganti token admin
            // selagi server jalan, tapi terapkanImporJson
            // dulu hanya applyPrefsFromJson + schedule -
            // token lama tetap berlaku sampai restart
            // manual. Sambungkan ke penegakan Batch 1
            // (mintaRestartTokenBilaBerubah) supaya token
            // lama mati tanpa menunggu tick health atau
            // kembali ke MainActivity; server mati tak
            // perlu restart - Start berikut memakai token
            // baru dari bangunEnv.
            try {
                ServerService.mintaRestartTokenBilaBerubah(SettingsActivity.this,
                        ServerService.sidikTokenAdmin(TgBackup.amanString(sp2,
                                ServerService.KEY_ADMIN_TOKEN, "")),
                        ServerService.runningAdminToken, ServerService.running);
            } catch (Exception ignored) {
            }
            appendUiLog("[app] Config import selesai.");
            // Audit 3375: prefs SUDAH diterapkan di atas -
            // bila rotasi membuang reload ini, field menampilkan
            // nilai LAMA dan Start berikut menulisnya kembali
            // (impor ter-revert diam-diam). Simpan penanda
            // muat-ulang supaya instance baru memuatnya.
            uiPostTahanRotasi(() -> {
                reloadSettingsFromPrefs();
                toast(getString(R.string.config_diimpor));
            }, () -> {
                muatUlangRotasiPesan = R.string.config_diimpor;
                serahkanKeInstanceAktif();
            });
        } catch (Exception e) {
            sapuSisaImpor();
            toast(getString(R.string.config_impor_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Config import failed: " + e);
        }
    }

    private void tanyaPasswordImpor(final File tmpEnkrip, final String capImpor,
            String alasan, final String sidikImpor) {
        // Audit 3667: impor config menimpa pengaturan -
        // dialog passwordnya pun menunggu sesi PIN lama;
        // batal membersihkan berkas + penanda tertunda.
        if (!bolehAksesRahasia()) {
            imporTertundaFile = tmpEnkrip;
            imporTertundaCap = capImpor;
            imporTertundaSidik = sidikImpor;
            mintaAksesDestruktif(
                    () -> tanyaPasswordImpor(tmpEnkrip, capImpor, alasan,
                            sidikImpor),
                    () -> {
                        imporTertundaFile = null;
                        imporTertundaCap = null;
                        imporTertundaSidik = null;
                        try {
                            tmpEnkrip.delete();
                        } catch (Exception ignored) {
                        }
                    });
            return;
        }
        final String pesan = alasan;

        ui.post(() -> {
        try {
            // Audit 3375: rotasi sebelum dialog tampil dulu
            // menghapus berkas impor diam-diam (dan impor
            // hilang tanpa kabar). Bila mati karena ganti
            // konfigurasi, serahkan berkas + cap + sidik ke
            // instance baru; Back tetap membuang seperti dulu.
            if (perluSimpanRotasi(isFinishing() || isDestroyed(),
                    isChangingConfigurations())) {
                imporRotasiFile = tmpEnkrip;
                imporRotasiCap = capImpor;
                imporRotasiSidik = sidikImpor;
                imporRotasiAlasan = pesan;
                serahkanKeInstanceAktif();
                return;
            }
            if (isFinishing() || isDestroyed()) {
                tmpEnkrip.delete();
                return;
            }
            if (dialogImporTampil) {
                // Dialog untuk impor ini (atau yang lain) masih terbuka;
                // jangan tumpuk dialog kedua (Audit 597).
                return;
            }
            imporTertundaFile = tmpEnkrip;
            imporTertundaCap = capImpor;
            imporTertundaSidik = sidikImpor;
            final EditText input = new EditText(this);
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setMaxLines(1);
            final AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle(R.string.config_sandi_judul)
                    .setMessage(pesan)
                    .setView(input)
                    .setPositiveButton(R.string.config_coba_impor, null)
                    .setNegativeButton(R.string.batal, (d, w) -> {
                        imporTertundaFile = null;
                        imporTertundaCap = null;
                        imporTertundaSidik = null;
                        try {
                            tmpEnkrip.delete();
                        } catch (Exception ignored) {
                        }
                    })
                    .create();
            dialog.setCanceledOnTouchOutside(false);

            dialog.setOnDismissListener(d -> {
                dialogImporTampil = false;
                // Dismiss karena rotasi/perubahan konfigurasi BUKAN
                // pembatalan: berkas temp dipertahankan dan dialog
                // ditampilkan lagi oleh instance baru (Audit 592).
                // Dismiss sungguhan membersihkan temp + penanda tertunda.
                if (!isChangingConfigurations()) {
                    imporTertundaFile = null;
                    imporTertundaCap = null;
                    imporTertundaSidik = null;
                    try {
                        tmpEnkrip.delete();
                    } catch (Exception ignored) {
                    }
                }
            });

            pulihkanGagalImporDariPrefs();
            final int[] gagalImpor = {ambilGagalImpor(sidikImpor)};
            dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {
                        String coba = input.getText().toString();
                        if (coba == null || coba.trim().isEmpty()) {
                            input.setError(getString(R.string.sandi_dulu));
                            return;
                        }
                        final String rahasia = coba.trim();

                        v.setEnabled(false);
                        boolean masukImpor = Util.jalankanBg(() -> {
                            // Audit 3374: cache null WAJIB dicek di
                            // sini, BUKAN di dalam try di bawah -
                            // catch di bawah menganggap SEMUA galat
                            // sebagai sandi salah (menambah hitungan
                            // gagal + bisa memblokir berkas), padahal
                            // cache yang tak tersedia bukan salah
                            // sandi. Cabang ini tak menyentuh hitungan
                            // gagal dan dialog tetap terbuka untuk
                            // coba lagi.
                            File cacheImpor;
                            try {
                                cacheImpor = cacheDirAtauGagal(getCacheDir());
                            } catch (java.io.IOException eCache) {
                                ui.post(() -> {
                                    try {
                                        v.setEnabled(true);
                                    } catch (Exception ignored) {
                                    }
                                    toast(getString(
                                            R.string.config_impor_gagal,
                                            String.valueOf(
                                                    eCache.getMessage())));
                                    appendUiLog("[app] Import dibatalkan:"
                                            + " cache tak tersedia.");
                                });
                                return;
                            }
                            try {
                                File plain = new File(cacheImpor,
                                        "vwcfg-import-" + capImpor + "-dec.json");
                                TgBackup.decryptFile(tmpEnkrip, plain, rahasia);
                                tmpEnkrip.delete();
                                simpanGagalImporKeduanya(sidikImpor, 0);
                                ui.post(() -> {
                                    try {
                                        dialog.dismiss();
                                    } catch (Exception ignored) {
                                    }
                                });
                                terapkanImporJson(plain, false);
                            } catch (Exception e) {
                                ui.post(() -> {
                                    try {
                                        v.setEnabled(true);
                                    } catch (Exception ignored) {
                                    }

                                    int sudah = gagalImpor[0] + 1;
                                    gagalImpor[0] = sudah;
                                    simpanGagalImporKeduanya(sidikImpor, sudah);
                                    if (imporDiblokir(sudah)) {
                                        try {
                                            tmpEnkrip.delete();
                                        } catch (Exception ignored) {
                                        }
                                        try {
                                            dialog.dismiss();
                                        } catch (Exception ignored2) {
                                        }
                                        toast(getString(R.string.config_impor_salah_terlalu));
                                        appendUiLog("[app] Import dibatalkan: password salah 5x");
                                    } else {
                                        input.setError(getString(R.string.sandi_salah, sudah));
                                        appendUiLog("[app] Import ditolak: password asal tak cocok");
                                    }
                                });
                            }
                        });
                        if (!masukImpor) {

                            v.setEnabled(true);
                            toast(getString(R.string.pin_sibuk));
                            appendUiLog("[app] Impor ditunda: antrean tugas penuh.");
                        }
                    }));
            dialogImporTampil = true;
            DialogAman.tampil(this, dialog);
            if (!dialog.isShowing()) {
                // DialogAman menelan kegagalan tampil (activity selesai / token
                // jendela berubah) tanpa dismiss maupun pengecualian: tanpa cek
                // ini penjaga macet true dan impor mati sampai Settings dibuka
                // ulang (Audit 603). Gagal tampil diperlakukan sebagai batal
                // tampil saja: penjaga dilepas, berkas + penanda tertunda
                // DIBIARKAN agar onResume berikutnya menampilkan dialog lagi.
                dialogImporTampil = false;
            }
        } catch (Exception e) {
            dialogImporTampil = false;
            imporTertundaFile = null;
            imporTertundaCap = null;
            imporTertundaSidik = null;
            try {
                tmpEnkrip.delete();
            } catch (Exception ignored) {
            }
            toast(getString(R.string.config_impor_gagal, String.valueOf(e.getMessage())));
        }
        });
    }

    static boolean berkasImporBolehDisapu(String nama, String path,
            String pathTertunda) {
        if (nama == null || !nama.startsWith("vwcfg-import")) {
            return false;
        }
        return pathTertunda == null || !pathTertunda.equals(path);
    }

    private void sapuSisaImpor() {
        try {
            File tertunda = imporTertundaFile;
            String pathTertunda = tertunda == null ? null
                    : tertunda.getAbsolutePath();
            // Audit 3375: berkas impor yang distash rotasi
            // (dialog belum sempat tampil) juga bukan sisa -
            // tanpa pengecualian ini sapuan latar di onResume
            // menghapusnya sebelum pengurasan sempat jalan.
            File rotasi = imporRotasiFile;
            String pathRotasi = rotasi == null ? null
                    : rotasi.getAbsolutePath();
            // Audit 3449: situs getCacheDir() mentah terakhir -
            // NPE saat cache null dulu ditelan catch di bawah
            // tanpa log; kini cacheDirAtauGagal menolak dini
            // dengan pesan jelas, seperti 13 situs lain di
            // berkas ini.
            File[] sisa = cacheDirAtauGagal(getCacheDir()).listFiles();
            if (sisa != null) {
                for (File f : sisa) {
                    // Berkas impor yang dialog passwordnya sedang
                    // tampil/tertunda BUKAN sisa: menghapusnya
                    // membatalkan impor dan membuat password yang
                    // benar tercatat sebagai percobaan gagal
                    // (Audit 595). Predikatnya murni agar terkunci
                    // uji (Audit 610).
                    if (berkasImporBolehDisapu(f.getName(),
                            f.getAbsolutePath(), pathTertunda)
                            && berkasImporBolehDisapu(f.getName(),
                                    f.getAbsolutePath(), pathRotasi)
                            // Audit 3622: berkas impor yang
                            // sedang diproses instance lama
                            // (umur muda) tak disapu.
                            && berkasKerjaBolehDisapu(TgBackup.umurBerkasSapu(
                                    f.lastModified(),
                                    System.currentTimeMillis(),
                                    TTL_BERKAS_KERJA_MS))) {
                        f.delete();
                    }
                }
            }
        } catch (Exception e) {
            // Audit 3449: kegagalan sapu (termasuk cache tak
            // tersedia dari cacheDirAtauGagal di atas) dulu
            // ditelan tanpa jejak - salinan impor terdekripsi
            // / restore tertinggal tanpa kabar. Kini dicatat
            // supaya tertundanya sapuan terlihat.
            appendUiLog("[app] Sapuan sisa impor gagal: " + e);
        }
    }

    private void reloadSettingsFromPrefs() {
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        dataDirInput.setText(TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar()));
        portInput.setText(ServerService.effectivePort(sp));
        adminTokenInput.setText(TgBackup.amanString(sp, ServerService.KEY_ADMIN_TOKEN, ""));
        databaseUrlInput.setText(TgBackup.amanString(sp, ServerService.KEY_DATABASE_URL, ""));
        // Audit 3540: field sandi backup diisi dari prefs SEBELUM
        // dasarnya diambil, cermin empat field lain di bawah -
        // dulu dasar diambil dari isi field lama sehingga onPause
        // menilai nilai reload sebagai suntingan dan menimpa
        // perubahan eksternal yang lebih baru.
        backupPassInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_PASS, ""));
        // Nilai hasil reload adalah keadaan prefs, bukan suntingan user:
        // segarkan dasar simpan agar onPause tak menulisnya menang atas
        // perubahan eksternal berikutnya (Audit 596).
        dasarDataDir = dataDirInput.getText().toString();
        dasarPort = portInput.getText().toString();
        dasarAdmin = adminTokenInput.getText().toString();
        dasarDatabaseUrl = databaseUrlInput.getText().toString();
        dasarSandiBackup = backupPassInput.getText().toString();
        autoStartCheck.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_START, false));
        tgTokenInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, ""));
        tgChatInput.setText(TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, ""));
        tgAutoCheck.setChecked(TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false));
        autoUpdateCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE, false));
        autoUpdateWvCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE_WV, false));
        autoRestartCb.setChecked(TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_RESTART_UPDATE, false));
        binShaInput.setText(TgBackup.amanString(sp, ServerService.KEY_BIN_SHA, ""));

        pinCentangProgram = true;
        pinEnabledCheck.setChecked(TgBackup.amanBoolean(sp, PinGate.KEY_PIN_ON, false));
        pinCentangProgram = false;
        validasiInline();
    }

    private void copyLocalUrl() {
        String url = ServerService.localUrl(this);
        if (url.contains("127.0.0.1") || url.contains("localhost")) {
            salinTeks(url, getString(R.string.url_loopback_disalin));
        } else {
            salinTeks(url, getString(R.string.url_jaringan_disalin));
        }
    }

    private String portEfektifUntukSalin() {
        CharSequence cs = portInput == null ? null : portInput.getText();
        return ServerService.normalisasiPort(cs == null ? "" : cs.toString().trim());
    }

    private static byte[] readCapped(InputStream in, int max, String pesanBesar)
            throws Exception {
        return Util.bacaTerbatas(in, max, pesanBesar);
    }

    private void sanitizePortPref() {
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);

        String p = TgBackup.amanString(sp, ServerService.KEY_PORT, DEFAULT_PORT);
        try {
            int pn = Integer.parseInt(p.trim());
            if (pn >= 1024 && pn <= 65535) {
                return;
            }
        } catch (Exception ignored) {
        }
        sp.edit().putString(ServerService.KEY_PORT, DEFAULT_PORT).apply();
        paksaCacheUbah = true;
        appendUiLog("[app] Port hasil import tidak valid/privileged - kembali ke " + DEFAULT_PORT + ".");
    }

    private void maybeShowPinLock() {
        pinBukaJalan = PinGate.tampilkanBilaPerlu(this, REQ_PIN, pinBukaJalan);
    }

    private File[] daftarBackup(File backupDir) {
        if (backupDir == null) {
            return null;
        }

        long now = SystemClock.elapsedRealtime();
        String kunci = backupDir.getAbsolutePath();
        if (cacheDaftarBackup != null && kunci.equals(cacheDaftarBackupDir)
                && now - cacheDaftarBackupAt < DAFTAR_BACKUP_TTL_MS) {
            return cacheDaftarBackup;
        }
        File[] files = backupDir.listFiles();
        cacheDaftarBackup = files;
        cacheDaftarBackupDir = kunci;
        cacheDaftarBackupAt = now;
        return files;
    }

    private String dbInfoLine(boolean bolehHitung) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastDbCheck < DB_CHECK_MS) {
            return dbLine;
        }
        if (!bolehHitung) {
            return dbLine;
        }
        lastDbCheck = now;
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
            File db = new File(dataDir, "db.sqlite3");
            if (!db.exists()) {
                dbLine = "";
                return dbLine;
            }
            File[] files = daftarBackup(new File(dataDir, "backups"));
            int n = files == null ? 0 : files.length;
            dbLine = getString(R.string.info_db, TgBackup.humanBytes(db.length()), n);
        } catch (Exception e) {
            dbLine = "";
        }
        return dbLine;
    }

    private String storageInfoLine(boolean bolehHitung) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastStorageCheck < STORAGE_CHECK_MS) {
            return storageLine;
        }
        if (!bolehHitung) {
            return storageLine;
        }
        lastStorageCheck = now;
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
            File data = new File(dataDir);
            File db = new File(data, "db.sqlite3");
            File backups = new File(data, "backups");
            File webVault = new File(data, "web-vault");
            File bin = new File(getFilesDir(), "bin/vaultwarden-" + ServerService.ABI);
            StringBuilder sb = new StringBuilder(getString(R.string.info_storage)).append(' ');
            boolean first = true;
            if (db.exists()) {
                sb.append(getString(R.string.info_db_item, TgBackup.humanBytes(db.length())));
                first = false;
            }
            File[] files = daftarBackup(backups);
            if (files != null && files.length > 0) {
                if (!first) {
                    sb.append(" \u00B7 ");
                }
                sb.append(getString(R.string.info_backup_item,
                        TgBackup.humanBytes(TgBackup.folderBytesCached(backups)), files.length));
                first = false;
            }
            long wvBytes = TgBackup.folderBytesCached(webVault);
            if (wvBytes > 0) {
                if (!first) {
                    sb.append(" \u00B7 ");
                }
                sb.append(getString(R.string.info_web_item, TgBackup.humanBytes(wvBytes)));
                first = false;
            }
            if (bin.exists()) {
                if (!first) {
                    sb.append(" \u00B7 ");
                }
                sb.append(getString(R.string.info_binary_item, TgBackup.humanBytes(bin.length())));
            }
            storageLine = sb.toString();
        } catch (Exception e) {
            storageLine = "";
        }
        return storageLine;
    }

    private String webVaultInfoLine(boolean bolehHitung) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastWvCheck < WV_CHECK_MS) {
            return wvLine;
        }
        if (!bolehHitung) {
            return wvLine;
        }
        lastWvCheck = now;
        try {
            SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
            String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());

            // Audit 978: versi di disk folder aktif didahulukan atas
            // penanda global, yang bisa tertinggal dari folder lain.
            String updated = Updater.readWvVersion(
                    new File(dataDir, "web-vault/vw-version.json"));
            if (updated == null) {
                updated = Updater.webVaultFromVersion(this);
            }
            String bundled = bundledRaw != null ? bundledRaw : Updater.readBundledVersionRaw(this);
            String wv = updated != null ? updated
                    : (bundled != null ? Updater.normVersion(bundled) : null);
            if (wv == null) {
                wvLine = "";
                return wvLine;
            }
            StringBuilder sb = new StringBuilder(getString(R.string.info_wv, wv,
                    getString(updated != null ? R.string.info_wv_updated
                            : R.string.info_wv_bundled)));
            String server = Updater.currentServerVersion(this);
            if (Updater.wvBedaVersiServer(updated, server)) {
                sb.append(' ').append(getString(R.string.info_wv_beda, server));
            }
            wvLine = sb.toString();
        } catch (Exception e) {
            wvLine = "";
        }
        return wvLine;
    }

    private String sysInfoLine(boolean bolehHitung) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSysCheck < SYS_CHECK_MS) {
            return sysLine;
        }
        if (!bolehHitung) {
            return sysLine;
        }
        lastSysCheck = now;
        StringBuilder sb = new StringBuilder();
        if (ServerService.running) {
            long rss = ServerService.processRssKb();
            if (rss > 0) {
                sb.append(getString(R.string.info_ram, TgBackup.humanBytes(rss * 1024)));
            }
            long up = ServerService.uptimeMs();
            if (up > 0) {
                if (sb.length() > 0) {
                    sb.append(" \u00B7 ");
                }
                sb.append(getString(R.string.uptime_format, TgBot.durationText(up,
                        getString(R.string.dur_hour), getString(R.string.dur_minute),
                        getString(R.string.dur_second))));
            }
        }
        SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
        long free = TgBackup.freeBytes(this, dataDir);
        if (free > 0) {
            if (sb.length() > 0) {
                sb.append(" \u00B7 ");
            }
            sb.append(getString(R.string.info_free, TgBackup.humanBytes(free)));
        }
        String restarts = ServerService.restartSummary();
        if (!restarts.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" \u00B7 ");
            }
            sb.append(restarts);
        }
        sysLine = sb.toString();
        return sysLine;
    }

    private String certInfoLine(boolean bolehHitung) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastCertCheck < CERT_CHECK_MS) {
            return certLine;
        }
        if (!bolehHitung) {
            return certLine;
        }
        lastCertCheck = now;
        certLine = certInfoLineInner();
        return certLine;
    }

    private String certInfoLineInner() {
        try {

            File cert = new File(getFilesDir(), "tls/cert.pem");
            if (!cert.exists()) {
                SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
                String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
                cert = new File(dataDir, "tls/cert.pem");
            }
            if (!cert.exists()) {
                return "";
            }
            long days = TlsCert.daysLeft(cert);
            if (days < 0) {
                return "";
            }

            int jumlah = days > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) days;
            if (days < 30) {
                return getResources().getQuantityString(R.plurals.info_tls_exp, jumlah, days);
            }
            return getResources().getQuantityString(R.plurals.info_tls, jumlah, days);
        } catch (Exception e) {
            return "";
        }
    }

    private void checkForUpdate() {
        try {
            appendUiLog("[app] Mengecek update dari sumber resmi...");

            final android.content.Context app = getApplicationContext();

            String imbuhShimLog = "";
            String imbuhShimUi = "";
            if (KernelCompat.legacyPerangkat()) {
                try {
                    Updater.ensureShimFile(app);
                    imbuhShimLog = " Shim getrandom siap.";
                    imbuhShimUi = " " + getString(R.string.shim_siap);
                } catch (Exception se) {
                    imbuhShimLog = " Shim gagal: " + se.getMessage();
                    imbuhShimUi = " " + getString(R.string.shim_gagal,
                            String.valueOf(se.getMessage()));
                }
            }
            String msg = Updater.tryUpdate(app);
            if (Updater.binaryBerubah(msg)) {
                pendingVersion = null;
                AutoUpdate.batalkanNotifikasiUpdate(app);
            }
            appendUiLog("[app] " + msg + imbuhShimLog);
            // Audit 3009: saran sesudah update wajib cocok
            // keadaan - server yang sedang jalan TIDAK memuat
            // binary baru lewat Start (Start hanya menyalakan
            // proses mati); yang benar Restart.
            boolean jalan3009 = ServerService.running
                    || ServerService.isProcessAlive();
            toast(Updater.binaryBerubah(msg)
                    ? msg + imbuhShimUi + " " + getString(jalan3009
                            ? R.string.update_press_restart
                            : R.string.update_press_start)
                    : msg + imbuhShimUi);
        } catch (Exception e) {
            toast(getString(R.string.cek_update_gagal, String.valueOf(e.getMessage())));
            appendUiLog("[app] Update check failed: " + e);
        }
    }

    private void segarkanLabelVersi() {
        uiPost(() -> {
            try {
                SharedPreferences sp = getSharedPreferences(ServerService.PREFS, MODE_PRIVATE);
                String b = Updater.normalisasiPinVersi(
                        TgBackup.amanString(sp, ServerService.KEY_BIN_PILIH, ""));
                String w = Updater.normalisasiPinVersi(
                        TgBackup.amanString(sp, ServerService.KEY_WV_PILIH, ""));
                if (pilihBinBtn != null) {
                    pilihBinBtn.setText(getString(R.string.pilih_versi_binary, labelKuncian(b)));
                }
                if (pilihWvBtn != null) {
                    pilihWvBtn.setText(
                            getString(R.string.pilih_versi_webvault, labelKuncian(w)));
                }
            } catch (Exception ignored) {
            }
        });
    }

    private String labelKuncian(String pin) {
        if (pin == null || pin.isEmpty()) {
            return getString(R.string.versi_terbaru_otomatis);
        }
        return getString(R.string.versi_terkunci, pin);
    }

    private void pilihVersiDialog(final boolean untukBinary) {
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(() -> pilihVersiDialog(untukBinary));
            return;
        }
        runBusy(() -> {
            try {
                appendUiLog("[app] Memuat daftar versi...");
                java.util.List<String> versi = new java.util.ArrayList<>();
                java.util.List<String> muatan = Updater.daftarVersiTersedia(this, 30);
                if (muatan == null) {
                    // Audit 796: daftar gagal dimuat — beri tahu pemilik;
                    // dialog tetap dibuka (Terbaru + pin + isi manual).
                    toast(getString(R.string.daftar_versi_gagal));
                    appendUiLog("[app] Gagal memuat daftar versi"
                            + " (offline/rate-limit) - dialog dibuka tanpa daftar.");
                } else {
                    for (String v : muatan) {
                        String normal = Updater.normalisasiPinVersi(v);
                        if (normal != null && !versi.contains(normal)) {
                            versi.add(normal);
                        }
                    }
                }

                String pin = untukBinary ? Updater.kuncianBinary(this)
                        : Updater.kuncianWebVault(this);
                if (pin != null && !pin.isEmpty() && !versi.contains(pin)) {
                    versi.add(pin);
                }
                final java.util.List<String> tetap = versi;
                final String pinTetap = pin;
                ui.post(() -> tampilDialogVersi(untukBinary, tetap, pinTetap));
            } catch (Exception e) {
                toast(getString(R.string.daftar_versi_gagal));
                appendUiLog("[app] Gagal memuat daftar versi: " + e);
            }
        });
    }

    private void tampilDialogVersi(final boolean untukBinary,
            final java.util.List<String> versi, String pin) {

        if (isFinishing() || isDestroyed()) {
            return;
        }
        final String[] nama = new String[versi.size() + 1];
        nama[0] = getString(R.string.versi_terbaru_otomatis);
        for (int i = 0; i < versi.size(); i++) {
            nama[i + 1] = "v" + versi.get(i);
        }
        int awal = 0;
        if (pin != null && !pin.isEmpty()) {
            int idx = versi.indexOf(pin);
            if (idx >= 0) {
                awal = idx + 1;
            }
        }
        final int[] pilih = {awal};
        DialogAman.tampil(this, new AlertDialog.Builder(this)
                .setTitle(untukBinary ? R.string.dialog_judul_versi_binary
                        : R.string.dialog_judul_versi_webvault)
                .setSingleChoiceItems(nama, awal, (d, which) -> pilih[0] = which)
                .setPositiveButton(R.string.pasang, (d, w) -> {
                    String v = pilih[0] == 0 ? "" : versi.get(pilih[0] - 1);
                    pasangVersiDipilih(untukBinary, v);
                })
                .setNeutralButton(R.string.isi_manual,
                        (d, w) -> dialogManualVersi(untukBinary))
                .setNegativeButton(R.string.batal, null)
                .create());
    }

    private void dialogManualVersi(final boolean untukBinary) {
        final EditText input = new EditText(this);
        input.setHint(R.string.versi_manual_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        String pin = untukBinary ? Updater.kuncianBinary(this)
                : Updater.kuncianWebVault(this);
        if (pin != null && !pin.isEmpty()) {
            input.setText(pin);
        }
        DialogAman.tampil(this, new AlertDialog.Builder(this)
                .setTitle(R.string.versi_manual_judul)
                .setView(input)
                .setPositiveButton(R.string.pasang, (d, w) -> {
                    String t = input.getText().toString().trim();
                    String normal = t.isEmpty() ? "" : Updater.normalisasiPinVersi(t);
                    if (normal == null) {
                        toast(getString(R.string.versi_tidak_valid));
                        return;
                    }
                    pasangVersiDipilih(untukBinary, normal);
                })
                .setNegativeButton(R.string.batal, null)
                .create());
    }

    private void pasangVersiDipilih(final boolean untukBinary, final String versi) {
        // Audit 3667: cek ulang saat Pasang ditekan -
        // dialog versi lama melewati TTL sesi tak boleh
        // memasang/downgrade hanya berbekal grace.
        if (!bolehAksesRahasia()) {
            mintaAksesDestruktif(() -> pasangVersiDipilih(untukBinary, versi));
            return;
        }
        final String pinLama = untukBinary ? Updater.kuncianBinary(this)
                : Updater.kuncianWebVault(this);
        final String target = (versi == null || versi.isEmpty()) ? null : versi;
        final String pinLamaFinal = pinLama == null ? "" : pinLama;
        runBusy(() -> {
            // Audit 1042: pin disimpan DI DALAM tugas — bila
            // runBusy menolak karena sibuk, tak ada keadaan yang
            // berubah dan tak ada rollback yang terlewat; label pun
            // hanya berubah bila unduhan sungguh dicoba.
            boolean tersimpan = untukBinary
                    ? Updater.simpanKuncianBinary(SettingsActivity.this, versi)
                    : Updater.simpanKuncianWebVault(SettingsActivity.this, versi);
            if (!tersimpan) {
                toast(getString(R.string.versi_tidak_valid));
                return;
            }
            segarkanLabelVersi();
            perbaruiStatusIsian();
            try {
                if (untukBinary) {
                    appendUiLog("[app] Memasang binary v"
                            + (target == null ? "terbaru" : target) + "...");
                    if (KernelCompat.legacyPerangkat()) {
                        try {
                            Updater.ensureShimFile(this);
                        } catch (Exception se) {
                            appendUiLog("[app] Shim gagal: " + se.getMessage());
                        }
                    }
                    String msg = Updater.tryUpdateVersi(this, target);
                    if (Updater.binaryBerubah(msg)) {
                        pendingVersion = null;
                        AutoUpdate.batalkanNotifikasiUpdate(this);
                    }
                    appendUiLog("[app] " + msg);
                    // Audit 3009: pola sama seperti situs Cek Update.
                    boolean jalan3009b = ServerService.running
                            || ServerService.isProcessAlive();
                    toast(Updater.binaryBerubah(msg)
                            ? msg + " " + getString(jalan3009b
                                    ? R.string.update_press_restart
                                    : R.string.update_press_start) : msg);
                } else {
                    appendUiLog("[app] Mengunduh web-vault v"
                            + (target == null ? "terbaru" : target) + "...");
                    String msg = Updater.updateWebVaultVersi(this, target);
                    toast(msg);
                    appendUiLog("[app] " + msg);
                    lastWvCheck = 0;
                }
            } catch (Exception e) {
                // Audit 798: rollback pin ditulis SATU kali di sini —
                // sebelumnya terduplikasi verbatim di dua catch, dan
                // salinan cabang web-vault memuat lengan untukBinary
                // yang tak pernah bisa hidup.
                // Audit 1042: rollback tak lagi bersyarat target —
                // kegagalan memilih "Terbaru" (target null) juga
                // memulihkan pin lama, simetris dengan versi eksplisit.
                if (untukBinary) {
                    Updater.simpanKuncianBinary(SettingsActivity.this, pinLamaFinal);
                } else {
                    Updater.simpanKuncianWebVault(SettingsActivity.this, pinLamaFinal);
                }
                segarkanLabelVersi();
                perbaruiStatusIsian();
                toast(getString(untukBinary
                        ? R.string.biner_pasang_gagal : R.string.wv_update_gagal,
                        String.valueOf(e.getMessage())));
                appendUiLog(untukBinary
                        ? "[app] Failed to install binary: " + e
                        : "[app] Web-vault update failed: " + e);
            }
        });
    }

    private void revertToBundled() {

        if (ServerService.running || ServerService.isProcessAlive()) {
            toast(getString(R.string.biner_stop_dulu));
            appendUiLog("[app] Reset binary ditolak: server masih berjalan - Stop dulu.");
            return;
        }
        File out = new File(getFilesDir(), "bin/vaultwarden-" + ServerService.ABI);
        // Audit 3057: keadaan "ada tapi gagal dihapus"
        // dipisahkan dari "memang tidak ada", dan
        // version.txt hanya dihapus sesudah binary
        // sungguh terhapus - dulu cabang else yang sama
        // mengklaim "tidak ada" untuk keduanya dan
        // version.txt hilang lebih dulu.
        boolean binerAda = out.exists();
        boolean binerTerhapus = binerAda && out.delete();
        if (binerTerhapus) {
            new File(getFilesDir(), "bin/version.txt").delete();
        }
        if (binerTerhapus) {
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                    .remove(ServerService.KEY_UPDATE_VERSION)
                    .remove(ServerService.KEY_BIN_DL_GAGAL_AT).apply();
            ServerService.binaryVersion = "";
            toast(getString(R.string.biner_dihapus));
            appendUiLog("[app] Binary di-reset; akan diunduh ulang saat Start.");
        } else if (!binerAda) {
            toast(getString(R.string.biner_tidak_ada));
        } else {
            // Audit 3057: binary masih ada - katakan apa
            // adanya, jangan "tidak ada".
            toast(getString(R.string.biner_gagal_dihapus));
            appendUiLog("[app] Reset binary gagal: berkas binary gagal dihapus"
                    + " (mungkin sedang dipakai) - binary masih ada.");
        }
    }

    static boolean variasiSandiTersembunyi(int inputType) {
        int variasi = inputType & InputType.TYPE_MASK_VARIATION;
        return variasi == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variasi == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }

    // Audit 3664: field rahasia yang sedang terlihat
    // (visible password) wajib dimasking ulang;
    // field yang sudah tersembunyi tak disentuh.
    static boolean maskingPerluDipulihkan(int inputType) {
        int variasi = inputType & InputType.TYPE_MASK_VARIATION;
        return variasi == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    }

    private void pulihkanMaskingSatu(EditText et, Button btn) {
        if (et == null || !maskingPerluDipulihkan(et.getInputType())) {
            return;
        }
        int kursor = et.getSelectionStart();
        et.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        int panjang = et.getText() == null ? 0 : et.getText().length();
        et.setSelection(Math.max(0, Math.min(kursor, panjang)));
        if (btn != null) {
            btn.setText(getString(R.string.show));
        }
    }

    private void pulihkanMaskingRahasia() {
        pulihkanMaskingSatu(adminTokenInput, showAdminBtn);
        pulihkanMaskingSatu(databaseUrlInput, showDatabaseUrlBtn);
        pulihkanMaskingSatu(tgTokenInput, showTgBtn);
        pulihkanMaskingSatu(backupPassInput, showPassBtn);
    }

    private void togglePassword(EditText et, Button btn) {
        boolean hidden = variasiSandiTersembunyi(et.getInputType());
        et.setInputType(hidden
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setSelection(et.getText().length());
        btn.setText(hidden ? getString(R.string.hide) : getString(R.string.show));
    }

    private void maybeAutoBackup() {
        TgBackup.maybeAutoBackup(this, new TgBackup.BackupStartUi() {
            @Override public void toast(String s) {
                SettingsActivity.this.toast(s);
            }
            @Override public void catat(String s) {
                appendUiLog(s);
            }
            @Override public void jalankanUi(Runnable r) {
                uiPost(r);
            }
        });
    }

    private void aksiStartStop() {

        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                .putBoolean(KEY_WIZARD_DONE, true).apply();
        if (ServerService.running) {
            // Audit 3667: stop server dalam grace wajib
            // sesi PIN lama, bukan grace saja.
            mintaAksesDestruktif(() -> ServerService.stop(this));
        } else {
            saveAndStart();
        }
    }

    private static boolean adaIsiTrim(CharSequence s) {
        if (s == null) {
            return false;
        }
        int n = s.length();
        int a = 0;
        while (a < n && s.charAt(a) <= ' ') {
            a++;
        }
        if (a >= n) {
            return false;
        }
        int b = n;
        while (b > a && s.charAt(b - 1) <= ' ') {
            b--;
        }
        return b > a;
    }

    private void perbaruiStatusIsian() {
        if (adminTokenInput == null) {
            return;
        }

        android.os.Looper utama = android.os.Looper.getMainLooper();
        if (utama != null && android.os.Looper.myLooper() != utama) {
            uiPost(this::perbaruiStatusIsian);
            return;
        }
        boolean adminIsi = adaIsiTrim(adminTokenInput.getText());
        boolean botIsi = tgTokenInput != null && adaIsiTrim(tgTokenInput.getText())
                && tgChatInput != null && adaIsiTrim(tgChatInput.getText());
        String statusAdmin = getString(R.string.status_admin, adminIsi
                ? getString(R.string.terisi) : getString(R.string.belum_diisi));
        if (adminStatus != null && !statusAdmin.equals(lastStatusAdmin)) {
            lastStatusAdmin = statusAdmin;
            adminStatus.setText(statusAdmin);
        }
        String statusBot = getString(R.string.status_bot, botIsi
                ? getString(R.string.terisi) : getString(R.string.belum_diisi));
        if (tgStatus != null && !statusBot.equals(lastStatusBot)) {
            lastStatusBot = statusBot;
            tgStatus.setText(statusBot);
        }
    }

    private void salinTeks(String isi, String label) {
        if (isi == null || isi.trim().isEmpty()) {
            toast(label + " " + getString(R.string.belum_diisi));
            return;
        }
        if (LogActivity.salinBersihOtomatis(this, label, isi)) {
            toast(label + " " + getString(R.string.disalin));
        } else {
            toast(getString(R.string.galat_awalan, label));
        }
    }

    private void awaliGalat(TextView baris, int stringId) {
        if (baris != null) {
            baris.setText(getString(R.string.galat_awalan, getString(stringId)));
        }
    }

    private void setTeksGalat(android.widget.TextView err, String galat) {
        String tampil = galat == null ? ""
                : getString(R.string.galat_awalan, galat);
        Object dulu = err.getTag();
        if (tampil.equals(dulu)) {
            return;
        }
        err.setTag(tampil);
        err.setText(tampil);
        int vis = galat == null ? View.GONE : View.VISIBLE;
        if (err.getVisibility() != vis) {
            err.setVisibility(vis);
        }
    }

    private static void samakanVisibilitas(View v, int vis) {
        if (v != null && v.getVisibility() != vis) {
            v.setVisibility(vis);
        }
    }

    private void validasiInline() {
        String gData = galatFolderInline(dataDirInput.getText().toString(), msgFolderSalah);
        // Audit 2781: folder valid tapi di storage bersama tetap
        // diperingatkan keras di UI (bukan cuma log saat Start):
        // database terbaca app lain berizin storage, PIN tidak
        // mengenkripsinya. Peringatan saja, tidak memblokir.
        if (gData == null
                && ServerService.folderDiStorageBersama(
                        dataDirInput.getText().toString().trim())) {
            gData = getString(R.string.folder_storage_bersama);
        }
        setTeksGalat(dataDirError, gData);
        String gPort = galatPort(portInput.getText().toString(), msgPortSalah);
        setTeksGalat(portError, gPort);
        String gAdmin = adminTokenInput != null ? galatAdmin(adminTokenInput.getText().toString(),
                msgAdminSalah) : null;
        samakanVisibilitas(adminError, gAdmin == null ? View.GONE : View.VISIBLE);
        String gDb = databaseUrlInput != null ? galatDatabaseUrl(databaseUrlInput.getText().toString(),
                msgDatabaseUrlSalah) : null;
        samakanVisibilitas(databaseUrlError, gDb == null ? View.GONE : View.VISIBLE);
        String gTok = tgTokenInput != null ? galatTgToken(tgTokenInput.getText().toString(),
                msgTokenSalah) : null;
        samakanVisibilitas(tokenError, gTok == null ? View.GONE : View.VISIBLE);
        String gChat = tgChatInput != null ? galatChat(tgChatInput.getText().toString(),
                msgChatSalah, getString(R.string.chat_mirip_telepon)) : null;
        samakanVisibilitas(chatError, gChat == null ? View.GONE : View.VISIBLE);
        String gSha = binShaInput != null ? galatBinSha(binShaInput.getText().toString(),
                msgBinShaSalah) : null;
        samakanVisibilitas(binShaError, gSha == null ? View.GONE : View.VISIBLE);
        inputStartValid = gData == null && gPort == null && gAdmin == null && gDb == null;
        perbaruiEnabledStartStop();
        perbaruiStatusIsian();
    }

    private void perbaruiEnabledStartStop() {
        if (startStopBawah == null) {
            return;
        }
        // Audit 3279: tombol Start mati selama cek port berjalan -
        // Audit 3279: tanpa ini ketuk kedua menulis prefs baru
        // Audit 3279: lalu return diam (startTertundaPort), sementara
        // Audit 3279: cek pertama yang lolos menjalankan server
        // Audit 3279: dengan nilai kedua yang belum divalidasi.
        // Audit 3279: Penjaga di sini (bukan setEnabled sekali)
        // Audit 3279: supaya validasiInline/refreshLoop tak
        // Audit 3279: menyalakannya lagi di tengah cek.
        boolean boleh = (ServerService.running || inputStartValid)
                && !startTertundaPort;
        if (startStopBawah.isEnabled() != boleh) {
            startStopBawah.setEnabled(boleh);
        }
    }

    @SuppressWarnings("deprecation")
    private void tandaiLabel(TextView label, int stringId, boolean kotor) {
        Boolean dulu = labelKotorCache.get(label);
        if (dulu != null && dulu == kotor) {
            return;
        }
        labelKotorCache.put(label, kotor);
        if (kotor) {
            label.setText(getString(R.string.label_kotor, getString(stringId)));
            label.setTextColor(getResources().getColor(R.color.status_off));
        } else {
            label.setText(getString(stringId));
            label.setTextColor(warnaLabelBawaan);
        }
    }

    static String galatPort(String port, String msgSalah) {

        String isi = port == null ? "" : port.trim();
        if (isi.isEmpty()) {
            return null;
        }
        try {
            int p = Integer.parseInt(isi);

            if (p >= 1024 && p <= 65535) {
                return null;
            }
        } catch (Exception ignored) {
        }
        return msgSalah;
    }

    static String galatFolder(String folder, String msgSalah) {

        String isi = folder == null ? "" : folder.trim();
        if (isi.isEmpty()) {
            return null;
        }
        // Audit 3146: dulu hanya cek leksikal - symlink di
        // dalam folder aman yang menunjuk ke luar (mis.
        // /data) lolos validasi lalu direset saat Start.
        // Samakan dengan semua situs lain: leksikal DAN
        // kanonik.
        return ServerService.dataDirAman(isi)
                && ServerService.dataDirKanonisAman(isi) ? null : msgSalah;
    }

    // Audit 3188: galatFolder (leksikal + kanonik) memanggil
    // getCanonicalPath - I/O filesystem - sehingga tak boleh
    // jalan di UI thread tiap ketikan. Varian inline ini
    // memeriksa leksikal langsung; kanonik memakai vonis
    // tertunda terakhir untuk teks yang sama, atau dijadwalkan
    // tertunda di utas latar bila belum ada. galatFolder utuh
    // tetap dipakai simpanPengaturanValid (onPause) dan Start
    // (saveAndStart) - di sana kanonik wajib seketat itu.
    private String galatFolderInline(String folder, String msgSalah) {
        String isi = folder == null ? "" : folder.trim();
        if (isi.isEmpty()) {
            return null;
        }
        if (!ServerService.dataDirAman(isi)) {
            return msgSalah;
        }
        if (isi.equals(teksKanonikTerakhir) && kanonikTerakhirSah != null
                && SystemClock.elapsedRealtime() - vonisKanonikPada
                <= VONIS_KANONIK_TTL_MS) {
            return kanonikTerakhirSah ? null : msgSalah;
        }
        jadwalValidasiKanonik();
        return null;
    }

    private String teksKanonikTerakhir;
    private Boolean kanonikTerakhirSah;
    // Audit 3278: stempel vonis (elapsedRealtime, kebal jam
    // Audit 3278: mundur) - vonis tanpa TTL bisa basi selamanya
    // Audit 3278: bila symlink folder ditukar selagi Settings
    // Audit 3278: terbuka; vonis lebih tua dari TTL divalidasi
    // Audit 3278: ulang, bukan dipakai.
    private long vonisKanonikPada;
    private static final long VONIS_KANONIK_TTL_MS = 5_000;

    private final Runnable validasiKanonikRunnable = () -> {
        final String isi;
        try {
            isi = dataDirInput.getText().toString().trim();
        } catch (Exception ignored) {
            return;
        }
        if (isi.isEmpty() || !ServerService.dataDirAman(isi)) {
            return;
        }
        Runnable tugas = () -> {
            final boolean sah = ServerService.dataDirKanonisAman(isi);
            ui.post(() -> {
                try {
                    if (dataDirInput == null || dataDirError == null
                            || isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (!isi.equals(dataDirInput.getText().toString().trim())) {
                        return;
                    }
                    teksKanonikTerakhir = isi;
                    kanonikTerakhirSah = sah;
                    vonisKanonikPada = SystemClock.elapsedRealtime();
                    validasiInline();
                } catch (Exception ignored) {
                }
            });
        };
        if (!Util.jalankanBg(tugas)) {
            // Audit 3277: jangan jalan sebaris di UI thread -
            // dataDirKanonisAman memanggil getCanonicalPath()
            // (I/O) yang bisa macet pada NFS/penyimpanan
            // lambat. Jadwalkan ulang tertunda 400 ms (debounce
            // yang sama); pengulangan berhenti saat onPause
            // menghapus callback ini. Label yang tertunda tak
            // berisiko: saveAndStart tetap memvalidasi penuh
            // sebelum Start.
            jadwalValidasiKanonik();
        }
    };

    private void jadwalValidasiKanonik() {
        ui.removeCallbacks(validasiKanonikRunnable);
        ui.postDelayed(validasiKanonikRunnable, 400);
    }

    // Audit 2785: token admin adalah kunci panel admin - 8
    // aksara ("password") terlalu lemah. Minimal 16, tidak
    // diawali kata yang umum dipakai, bukan satu aksara yang
    // diulang. Daftarnya awalan kata saja (bukan contoh token
    // utuh) - bentuk utuh berentropi tinggi terbaca pemindai
    // rahasia CI sebagai kunci generik.
    private static final String[] AWALAN_TOKEN_UMUM = {
            "password", "qwerty", "admin", "vaultwarden",
            "changeme", "rahasia", "tasirin", "letmein",
    };

    static boolean tokenAdminLemah(String isi) {
        if (isi.length() < 16) {
            return true;
        }
        String rendah = isi.toLowerCase(java.util.Locale.US);
        for (String awal : AWALAN_TOKEN_UMUM) {
            if (rendah.startsWith(awal)) {
                return true;
            }
        }
        boolean semuaSama = true;
        for (int i = 1; i < isi.length(); i++) {
            if (isi.charAt(i) != isi.charAt(0)) {
                semuaSama = false;
                break;
            }
        }
        return semuaSama;
    }

    static String galatAdmin(String token, String msgSalah) {

        String isi = token == null ? "" : token.trim();
        if (isi.isEmpty()) {
            return null;
        }
        return tokenAdminLemah(isi) ? msgSalah : null;
    }

    static String galatDatabaseUrl(String url, String msgSalah) {
        String isi = url == null ? "" : url.trim();
        if (isi.isEmpty()) {
            return null;
        }
        return ServerService.databaseUrlValid(isi) ? null : msgSalah;
    }

    static String galatBinSha(String sha, String msgSalah) {
        String isi = sha == null ? "" : sha.trim();
        if (isi.isEmpty()) {
            return null;
        }
        return TgBackup.shaHexValid(isi) ? null : msgSalah;
    }

    // Audit 2785: bentuk token bot sungguhan - id bot digit,
    // titik dua, lalu 30-45 aksara token. Pola lama (cukup ada
    // ':' dan panjang 20) meloloskan token palsu.
    private static final java.util.regex.Pattern POLA_TOKEN_BOT =
            java.util.regex.Pattern.compile(
                    "^[0-9]{5,16}:[A-Za-z0-9_-]{30,45}$");

    static String galatTgToken(String token, String msgSalah) {

        String isi = token == null ? "" : token.trim();
        if (isi.isEmpty()) {
            return null;
        }
        return POLA_TOKEN_BOT.matcher(isi).matches() ? null : msgSalah;
    }

    static String galatChat(String chat, String msgSalah, String msgTelepon) {

        if (chat != null) {
            String rapi = chat.trim();
            if (rapi.isEmpty()) {
                return null;
            }
            boolean adaPisah = false;
            for (int i = 0; i < rapi.length(); i++) {
                char c = rapi.charAt(i);
                if (c == ',' || c == ';' || c == '\n' || c == '\r'
                        || c == '\t' || c == ' ') {
                    adaPisah = true;
                    break;
                }
            }
            if (!adaPisah) {
                // Audit 2831: nomor telepon diberi pesan
                // khusus, bukan sekadar "salah".
                if (Util.miripNomorTelepon(rapi)) {
                    return msgTelepon;
                }
                return Util.chatTunggalValid(rapi) ? null : msgSalah;
            }
        }
        java.util.List<String> daftar = Util.pecahDaftarChat(chat);
        if (daftar.isEmpty()) {
            return null;
        }
        if (daftar.size() > Util.MAKS_CHAT_TUJUAN) {
            return msgSalah;
        }
        for (int i = 0; i < daftar.size(); i++) {
            if (Util.miripNomorTelepon(daftar.get(i))) {
                return msgTelepon;
            }
            if (!Util.chatTunggalValid(daftar.get(i))) {
                return msgSalah;
            }
        }
        return null;
    }

    static String galatChat(String chat, String msgSalah) {
        return galatChat(chat, msgSalah, msgSalah);
    }

    static String buatTokenAcak(java.util.Random rnd) {

        if (!(rnd instanceof java.security.SecureRandom)) {
            throw new IllegalArgumentException("Token acak wajib SecureRandom.");
        }
        String abjad = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder(24);
        for (int i = 0; i < 24; i++) {
            sb.append(abjad.charAt(rnd.nextInt(abjad.length())));
        }
        return sb.toString();
    }

    static String teksBadgeHttps(boolean berjalan, String barisSert,
            String msgAktif, String msgBelumAda) {
        boolean ada = barisSert != null && !barisSert.isEmpty();
        if (berjalan) {
            return ada ? msgAktif + " \u2022 " + barisSert : msgAktif;
        }
        return ada ? barisSert : msgBelumAda;
    }

    private void confirm(String title, String message, final Runnable action,
                         final Runnable batal) {
        confirmInti(title, message, action, batal, null);
    }

    private void confirm(String kunci, String title, String message,
                         final Runnable action, final Runnable batal) {
        konfirmasiKunci = kunci;
        konfirmasiJudul = title;
        konfirmasiPesan = message;
        konfirmasiTampil = true;
        confirmInti(title, message, action, batal, () -> {
            konfirmasiTampil = false;
            konfirmasiKunci = null;
            konfirmasiJudul = null;
            konfirmasiPesan = null;
            konfirmasiUri = null;
        });
    }

    private void confirmInti(String title, String message, final Runnable action,
                             final Runnable batal, final Runnable selesai) {
        if (isFinishing() || isDestroyed()) {
            if (selesai != null) {
                selesai.run();
            }
            if (batal != null) {
                batal.run();
            }
            return;
        }
        final boolean[] dipilih = {false};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.ya, (d, w) -> {
                    dipilih[0] = true;
                    if (selesai != null) {
                        selesai.run();
                    }
                    action.run();
                })
                .setNegativeButton(R.string.batal, (d, w) -> {
                    dipilih[0] = true;
                    if (selesai != null) {
                        selesai.run();
                    }
                    if (batal != null) {
                        batal.run();
                    }
                })
                .create();
        dialog.setOnDismissListener(d -> {
            if (isChangingConfigurations()) {
                return;
            }
            if (!dipilih[0]) {
                if (selesai != null) {
                    selesai.run();
                }
                if (batal != null) {
                    batal.run();
                }
            }
        });
        DialogAman.tampil(this, dialog);
        if (!dialog.isShowing()) {
            if (selesai != null) {
                selesai.run();
            }
            if (batal != null) {
                batal.run();
            }
        }
    }

    private Runnable aksiKonfirmasi(String kunci) {
        if (kunci == null) {
            return null;
        }
        switch (kunci) {
            case KUNCI_KONFIRM_RESET_BINARY:
                return () -> runBusy(this::revertToBundled);
            case KUNCI_KONFIRM_RESET_SERTIFIKAT:
                return () -> runBusy(this::resetSertifikat);
            case KUNCI_KONFIRM_PIN_OFF:
                return this::matikanPinTerkonfirmasi;
            case KUNCI_KONFIRM_RESTORE_DB: {
                if (konfirmasiUri == null) {
                    return null;
                }
                final Uri uri = konfirmasiUri;
                return () -> {
                    String dir = dataDirInput.getText() == null ? ""
                            : dataDirInput.getText().toString().trim();
                    if (TextUtils.isEmpty(dir)) {
                        dir = ServerService.dataDirBawaanSegar();
                    }
                    final String dataDir = dir;
                    runBusy(() -> restoreDatabase(uri, dataDir));
                };
            }
            case KUNCI_KONFIRM_IMPOR_CONFIG: {
                if (konfirmasiUri == null) {
                    return null;
                }
                final Uri uri = konfirmasiUri;
                return () -> runBusy(() -> importConfig(uri));
            }
            case KUNCI_KONFIRM_EKSPOR:
                return () -> {
                    String dir = dataDirInput.getText() == null ? ""
                            : dataDirInput.getText().toString();
                    runBusy(() -> exportConfig(dir));
                };
            default:
                return null;
        }
    }

    private void matikanPinTerkonfirmasi() {
        // Audit 3447: pertahanan dalam - dialog Ya/Batal
        // hanya bisa tampil lewat gerbang bolehUbahPin
        // (atau pemulihan rotasinya yang sudah lolos
        // gerbang); bila verifikasi tak dipegang, tolak
        // dan kembalikan centang, jangan matikan PIN.
        if (!bolehUbahPin()) {
            pinCentangProgram = true;
            pinEnabledCheck.setChecked(true);
            pinCentangProgram = false;
            toast(getString(R.string.pin_lama_wajib));
            return;
        }
        pinLamaTerverifikasi = false;
        // Audit 3145: tugas hash ganti-PIN yang sedang
        // berjalan (tulisHashPin, dijaga seq != pinSeq)
        // tak dibatalkan saat PIN dimatikan - hashnya
        // mendarat sesudah prefs dibersihkan dan
        // menghidupkan kembali hash yang dibuang.
        // Batalkan DULU (naikkan pinSeq + cancel
        // pinPending, simetris dengan pelindung
        // aktivasi), baru bersihkan prefs - tugas yang
        // selesai di antara keduanya sudah invalide.
        pinSeq++;
        java.util.concurrent.Future<?> basiMatikan = pinPending;
        if (basiMatikan != null && !basiMatikan.isDone()) {
            basiMatikan.cancel(false);
        }
        synchronized (kunciAktifPin) {
            epAktifPin++;
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE)
                    .edit().putBoolean(PinGate.KEY_PIN_ON, false)
                    .remove(PinGate.KEY_PIN_HASH).apply();
        }
        // Audit 3147: field PIN tertinggal berisi PIN lama
        // sesudah dimatikan - listener baca field itu
        // saat PIN dinyalakan lagi dan mengaktifkan
        // PIN yang sudah dibuang tanpa ketik ulang.
        bersihkanPin(pinInput);
        pinCentangProgram = true;
        pinEnabledCheck.setChecked(false);
        pinCentangProgram = false;
    }

    private void pasangSeksi(int idHeader, final int idBadan, final int idChevron, final String kunci) {
        View header = findViewById(idHeader);
        if (header == null) {
            return;
        }
        boolean buka = TgBackup.amanBoolean(getSharedPreferences(ServerService.PREFS, MODE_PRIVATE), kunci, true);
        terapkanSeksi(idBadan, idChevron, buka);
        perbaikiRantaiFokus();
        header.setOnClickListener(v -> {
            boolean kini = !seksiTerbuka(idBadan);
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit().putBoolean(kunci, kini).apply();
            terapkanSeksi(idBadan, idChevron, kini);
            perbaikiRantaiFokus();
        });
    }

    private void perbaikiRantaiFokus() {
        aturFokusBawah(R.id.headerServer, R.id.bodyServer, R.id.netInfo, R.id.headerKeamanan);
        aturFokusBawah(R.id.headerKeamanan, R.id.bodyKeamanan, R.id.adminToken, R.id.headerRawat);
        aturFokusBawah(R.id.headerRawat, R.id.bodyRawat, R.id.autoStart, R.id.headerTelegram);
        aturFokusBawah(R.id.headerTelegram, R.id.bodyTelegram, R.id.tgToken, R.id.headerLog);
        aturFokusBawah(R.id.headerLog, R.id.bodyLog, R.id.logOpen, R.id.aboutBtn);
        aturFokusBatas(R.id.showDatabaseUrl, R.id.bodyServer, R.id.headerServer,
                R.id.adminToken, R.id.bodyKeamanan, R.id.headerKeamanan);
        aturFokusBatas(R.id.pinEnabled, R.id.bodyKeamanan, R.id.headerKeamanan,
                R.id.autoStart, R.id.bodyRawat, R.id.headerRawat);
        aturFokusBatas(R.id.restoreDb, R.id.bodyRawat, R.id.headerRawat,
                R.id.tgToken, R.id.bodyTelegram, R.id.headerTelegram);
        aturFokusBatas(R.id.restoreTg, R.id.bodyTelegram, R.id.headerTelegram,
                R.id.logOpen, R.id.bodyLog, R.id.headerLog);
    }

    private void aturFokusBawah(int idHeader, int idBadan, int idIsi, int idLanjut) {
        View header = findViewById(idHeader);
        if (header == null) {
            return;
        }
        header.setNextFocusDownId(seksiTerbuka(idBadan) ? idIsi : idLanjut);
    }

    private void aturFokusBatas(int idIsiAtas, int idBadanAtas, int idHeaderAtas,
            int idIsiBawah, int idBadanBawah, int idHeaderBawah) {
        View atas = findViewById(idIsiAtas);
        if (atas != null) {
            atas.setNextFocusDownId(seksiTerbuka(idBadanBawah) ? idIsiBawah : idHeaderBawah);
        }
        View bawah = findViewById(idIsiBawah);
        if (bawah != null) {
            bawah.setNextFocusUpId(seksiTerbuka(idBadanAtas) ? idIsiAtas : idHeaderAtas);
        }
    }

    private void pasangChip(int idChip, final int idHeader, final int idBadan,
            final int idChevron, final String kunci) {
        View chip = findViewById(idChip);
        if (chip == null) {
            return;
        }
        chip.setOnClickListener(v -> loncatKeSeksi(idHeader, idBadan, idChevron, kunci));
    }

    private boolean seksiTerbuka(int idBadan) {
        View badan = findViewById(idBadan);
        return badan != null && badan.getVisibility() == View.VISIBLE;
    }

    private void terapkanSeksi(int idBadan, int idChevron, boolean buka) {
        View badan = findViewById(idBadan);
        if (badan != null) {
            badan.setVisibility(buka ? View.VISIBLE : View.GONE);
        }
        TextView chev = findViewById(idChevron);
        if (chev != null) {
            chev.setText(buka ? "\u25B4" : "\u25BE");
        }
    }

    private void loncatKeSeksi(final int idHeader, final int idBadan,
            final int idChevron, final String kunci) {
        getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit().putBoolean(kunci, true).apply();
        terapkanSeksi(idBadan, idChevron, true);
        perbaikiRantaiFokus();
        final View jangkar = findViewById(idHeader);
        if (settingsScroll == null || jangkar == null) {
            return;
        }
        jangkar.requestFocus();
        settingsScroll.post(() -> {
            try {
                android.graphics.Rect kotak = new android.graphics.Rect();
                jangkar.getDrawingRect(kotak);
                settingsScroll.offsetDescendantRectToMyCoords(jangkar, kotak);
                settingsScroll.smoothScrollTo(0, kotak.top);
            } catch (Exception ignored) {
            }
        });
    }

    void fokuskanTombolUpdate() {
        if (isFinishing() || isDestroyed() || updateBtn == null) {
            return;
        }
        if (!seksiTerbuka(R.id.bodyRawat)) {
            getSharedPreferences(ServerService.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_SEC_RAWAT, true).apply();
            terapkanSeksi(R.id.bodyRawat, R.id.chevronRawat, true);
            perbaikiRantaiFokus();
        }
        updateBtn.requestFocus();
        if (settingsScroll == null) {
            return;
        }
        settingsScroll.post(() -> {
            try {
                android.graphics.Rect kotak = new android.graphics.Rect();
                updateBtn.getDrawingRect(kotak);
                settingsScroll.offsetDescendantRectToMyCoords(updateBtn, kotak);
                settingsScroll.smoothScrollTo(0, kotak.top);
            } catch (Exception ignored) {
            }
        });
    }

    private void setBusy(final boolean busy) {
        uiBusy = busy;
        uiPost(() -> {
            updateBtn.setEnabled(!busy);
            revertBtn.setEnabled(!busy);
            updateWvBtn.setEnabled(!busy);
            backupDbBtn.setEnabled(!busy);
            restoreDbBtn.setEnabled(!busy);
            backupTgBtn.setEnabled(!busy);
            restoreTgBtn.setEnabled(!busy);
            importCfgBtn.setEnabled(!busy);
            if (busy) {
                statusView.setText(getString(R.string.busy_work));
                statusView.setBackgroundResource(R.drawable.bg_status_busy);
                lastShownStatus = "";
            } else {
                refreshFromService();
            }
        });
    }

    // Audit 3327: mengembalikan false bila tugas ditolak
    // Audit 3327: (tugas lain berjalan / antrean penuh) supaya
    // Audit 3327: pemanggil yang memegang kunci melewati runBusy
    // Audit 3327: bisa melepasnya sendiri di jalur tolak; pemanggil
    // Audit 3327: lain boleh mengabaikan nilai baliknya.
    private boolean runBusy(final Runnable task) {
        if (!tugasBerjalan.compareAndSet(false, true)) {
            toast(getString(R.string.masih_bekerja));
            return false;
        }
        setBusy(true);

        boolean masuk = Util.jalankanLama(() -> {
            try {
                task.run();
            } catch (Throwable t) {

                if (t instanceof InterruptedException) {
                    try {
                        Thread.currentThread().interrupt();
                    } catch (Exception ignored) {
                    }
                }
                try {
                    appendUiLog("[app] Tugas gagal: " + t);
                } catch (Exception ignored) {
                }
                try {
                    toast(getString(R.string.tugas_gagal,
                    t.getMessage() == null ? t.toString() : t.getMessage()));
                } catch (Exception ignored) {
                }
            } finally {
                tugasBerjalan.set(false);
                setBusy(false);
            }
        });
        if (!masuk) {

            tugasBerjalan.set(false);
            setBusy(false);
            toast(getString(R.string.antrean_penuh));
            return false;
        }
        return true;
    }

    private void appendUiLog(String line) {
        lastUiLogRefresh = Util.catatLogTerjadwal(line, lastUiLogRefresh,
                ui, refreshLoop);
    }

    // Audit 3619: PIN aktif di prefs + belum boleh ubah =
    // aktivasi ulang wajib verifikasi PIN lama.
    static boolean aktivasiPinPerluVerifikasiLama(boolean pinOnPrefs,
            boolean bolehUbah) {
        return pinOnPrefs && !bolehUbah;
    }

    // Audit 3729: centang akhir alur desinkron mengikuti
    // prefs, bukan tebakan aktivasi berhasil.
    static boolean centangPinSesudahDesinkron(boolean pinOnPrefs) {
        return pinOnPrefs;
    }

    static boolean aktivasiPinMasihBerlaku(int epPermintaan, int epTerbaru) {
        return epPermintaan == epTerbaru;
    }

    static boolean bolehDialogPin(boolean dialogBoleh, boolean finishing,
                                  boolean destroyed) {
        return dialogBoleh && !finishing && !destroyed;
    }

    // Audit 2801: membuang kandidat = menolkan isinya dulu,
    // bukan sekadar melepas rujukan; String lama tak pernah
    // bisa dibersihkan dari heap.
    private void buangKandidatPin() {
        if (pinGantiKandidat != null) {
            java.util.Arrays.fill(pinGantiKandidat, '\0');
            pinGantiKandidat = null;
        }
    }

    // Audit 3056: menol-kan array kandidat yang
    // runnable tertundanya dibatalkan/ditimpa/ditutup.
    private void buangPinTertunda() {
        if (pinTertundaArray != null) {
            java.util.Arrays.fill(pinTertundaArray, '\0');
            pinTertundaArray = null;
        }
    }

    // Audit 3447: seam keputusan ubah PIN - dibaca
    // dari prefs (bukan dari centang yang bisa diputar
    // program) + grace saat ini + verifikasi lama alur
    // ini; predikat murninya di PinGate.
    // Audit 3496: nilai efektif otorisasi (bendera +
    // belum kedaluwarsa) untuk kedua seam keputusan.
    private boolean otorisasiPinLamaEfektif() {
        return PinGate.otorisasiPinLamaBerlaku(pinLamaTerverifikasi,
                pinLamaTerverifikasiPada,
                android.os.SystemClock.elapsedRealtime());
    }

    private boolean bolehUbahPin() {
        return PinGate.bolehUbahPinTanpaLama(
                TgBackup.amanBoolean(getSharedPreferences(ServerService.PREFS, MODE_PRIVATE),
                        PinGate.KEY_PIN_ON, false),
                PinGate.dalamGraceBersama(), otorisasiPinLamaEfektif());
    }

    // Audit 3447 (tindak lanjut): seam keputusan salin
    // token - gerbang yang sama seperti ubah PIN: PIN
    // aktif hanya boleh menyalin bila PIN lama sudah
    // diverifikasi di alur ini; grace saja tak cukup.
    private boolean bolehSalinToken() {
        return PinGate.bolehSalinTokenTanpaPin(
                TgBackup.amanBoolean(getSharedPreferences(ServerService.PREFS, MODE_PRIVATE),
                        PinGate.KEY_PIN_ON, false),
                PinGate.dalamGraceBersama(), otorisasiPinLamaEfektif());
    }

    // Audit 3447 (tindak lanjut): salin token admin/bot
    // hanya jalan sesudah gerbang bolehSalinToken lolos;
    // bila belum, minta PIN lama lewat PinActivity dengan
    // pola yang sama seperti ubah PIN (mintaVerifikasiPinLama
    // + aksi tertunda) - batal menampilkan toast, bukan
    // menutup activity. Otorisasi sekali pakai dihabiskan
    // begitu salinan jalan, supaya satu verifikasi tak
    // membuka salinan token berulang kali.
    private void mintaSalinToken(Runnable salin) {
        if (bolehSalinToken()) {
            pinLamaTerverifikasi = false;
            salin.run();
            return;
        }
        mintaVerifikasiPinLama(() -> {
            pinLamaTerverifikasi = false;
            salin.run();
        }, () -> {
            pinLamaTerverifikasi = false;
            toast(getString(R.string.pin_lama_wajib_salin));
        });
    }

    // Audit 3629: nilai efektif sesi rahasia (bendera +
    // belum kedaluwarsa TTL sejak verifikasi) - cermin
    // otorisasiPinLamaEfektif; stempel TIDAK digeser di
    // sini karena seam ini dipanggil otomatis
    // onPause/watcher dan refresh akan menghidupkan lagi
    // sesi berjam-jam.
    private boolean rahasiaSesiEfektif() {
        return PinGate.otorisasiPinLamaBerlaku(rahasiaSesiTerbuka,
                rahasiaSesiTerbukaPada,
                android.os.SystemClock.elapsedRealtime());
    }

    // Audit 3481: seam akses rahasia sesi ini - sama
    // seperti salin token, grace saja tak cukup.
    private boolean bolehAksesRahasia() {
        return PinGate.bolehAksesRahasiaTanpaPin(
                TgBackup.amanBoolean(getSharedPreferences(ServerService.PREFS, MODE_PRIVATE),
                        PinGate.KEY_PIN_ON, false),
                PinGate.dalamGraceBersama(), rahasiaSesiEfektif());
    }

    private void mintaAksesRahasia(Runnable aksi) {
        if (bolehAksesRahasia()) {
            aksi.run();
            return;
        }
        mintaVerifikasiPinLama(aksi, () ->
                toast(getString(R.string.pin_lama_wajib_rahasia)));
    }

    // Audit 3667: aksi destruktif setara ubah PIN
    // (restore DB/Telegram, backup, reset sertifikat/
    // binary, pasang/downgrade versi, update, impor/
    // ekspor config, pasang sertifikat, stop server,
    // ubah port/folder) wajib sesi PIN lama yang sama
    // dengan field rahasia - grace PIN masuk 30 dtk
    // saja tak cukup, penyerang yang memegang HP dalam
    // grace tak boleh menimpa vault/menurunkan binary/
    // mematikan server. PIN mati tak punya PIN lama.
    private void mintaAksesDestruktif(Runnable aksi) {
        mintaAksesDestruktif(aksi, null);
    }

    private void mintaAksesDestruktif(Runnable aksi, Runnable batal) {
        if (bolehAksesRahasia()) {
            aksi.run();
            return;
        }
        mintaVerifikasiPinLama(aksi, () -> {
            toast(getString(R.string.pin_lama_wajib_destruktif));
            if (batal != null) {
                batal.run();
            }
        });
    }

    // Audit 3667: konfirmasi destruktif digerbang dua
    // kali - sebelum dialog tampil dan ulang saat Ya
    // ditekan (dialog lama melewati TTL sesi tak lolos
    // hanya berbekal grace, cermin Audit 3665).
    private void confirmDestruktif(String title, String message,
            final Runnable action, final Runnable batal) {
        mintaAksesDestruktif(() -> confirm(title, message,
                () -> mintaAksesDestruktif(action, batal), batal), batal);
    }

    private void confirmDestruktif(String kunci, String title,
            String message, final Runnable action,
            final Runnable batal) {
        mintaAksesDestruktif(() -> confirm(kunci, title, message,
                () -> mintaAksesDestruktif(action, batal), batal), batal);
    }

    // Audit 3481: membuka masking rahasia wajib PIN
    // lama; menyembunyikan lagi selalu boleh.
    private void mintaTampilRahasia(EditText et, Button btn) {
        if (!variasiSandiTersembunyi(et.getInputType())) {
            togglePassword(et, btn);
            return;
        }
        mintaAksesRahasia(() -> togglePassword(et, btn));
    }

    static boolean kunciRahasiaWatcher(String key) {
        return TgBackup.KEY_TG_TOKEN.equals(key)
                || TgBackup.KEY_TG_CHAT.equals(key)
                || ServerService.KEY_BIN_SHA.equals(key);
    }

    private void pulihkanFieldRahasiaWatcher(String key,
            SharedPreferences sp) {
        String nilai = TgBackup.amanString(sp, key, "");
        if (TgBackup.KEY_TG_TOKEN.equals(key)) {
            tgTokenInput.setText(nilai);
        } else if (TgBackup.KEY_TG_CHAT.equals(key)) {
            tgChatInput.setText(nilai);
        } else if (ServerService.KEY_BIN_SHA.equals(key)) {
            binShaInput.setText(nilai);
        }
    }

    // Audit 3447: akhiri grace lalu minta PIN lama lewat
    // PinActivity; aksi tertunda hanya jalan bila PIN
    // lama benar, batal dibersihkan bila pengguna mundur.
    private void mintaVerifikasiPinLama(Runnable sesudah, Runnable batal) {
        aksiPinTertunda = sesudah;
        batalPinTertunda = batal;
        PinGate.kunciBersama();
        pinLamaVerifikasiJalan = true;
        boolean jalan = PinGate.tampilkanBilaPerlu(
                this, REQ_PIN_UBAH, false, true);
        if (!jalan) {
            pinLamaVerifikasiJalan = false;
            aksiPinTertunda = null;
            batalPinTertunda = null;
            if (!isFinishing() && !isDestroyed()) {
                sesudah.run();
            } else if (batal != null) {
                // Audit 3667: layar PIN gagal tampil dan
                // activity mati - aksi tertunda (termasuk
                // destruktif) tak boleh jalan tanpa
                // verifikasi; batal yang membersihkan.
                batal.run();
            }
        }
    }

    // Audit 3447: dialog konfirmasi ganti PIN (dipindah
    // utuh dari penunda ketik) - hanya dipanggil sesudah
    // gerbang bolehUbahPin lolos; otorisasi sekali pakai
    // dihabiskan di ketiga jalan keluar dialog.
    private void tampilkanDialogGantiPin(final char[] pin, final int seq) {
        android.app.Dialog dialogGantiPin = DialogAman.tampil(SettingsActivity.this,
                new AlertDialog.Builder(SettingsActivity.this)
                .setTitle(getString(R.string.pin_ganti_judul))
                .setMessage(getString(R.string.pin_ganti_pesan))
                .setPositiveButton(android.R.string.ok,
                        (d, w) -> {
                            // Audit 3665: periksa ulang
                            // otorisasi/TTL/keadaan PIN saat
                            // OK ditekan, cermin
                            // matikanPinTerkonfirmasi - dialog
                            // lama yang bertahan melewati TTL
                            // 120 dtk (atau PIN yang dinyalakan
                            // jalur lain selagi dialog tampil)
                            // tak boleh mengubah PIN dan
                            // menghapus lockout hanya berbekal
                            // grace PIN masuk.
                            if (!bolehUbahPin()) {
                                pinLamaTerverifikasi = false;
                                buangKandidatPin();
                                bersihkanPin(pinInput);
                                toast(getString(R.string.pin_lama_wajib));
                                return;
                            }
                            pinLamaTerverifikasi = false;
                            tulisHashPin(pin, seq, true, true);
                        })
                .setNegativeButton(getString(R.string.batal), (d, w) -> {
                    pinLamaTerverifikasi = false;
                    buangKandidatPin();
                    bersihkanPin(pinInput);
                })
                // Audit 2956: batal lewat Back / sentuhan
                // di luar dialog juga wajib membersihkan
                // kandidat - tanpa ini kandidat basi
                // menelan upaya ganti PIN yang sama
                // selama sisa sesi.
                .setOnCancelListener(d -> {
                    pinLamaTerverifikasi = false;
                    buangKandidatPin();
                })
                .create());
        // Audit 3496: dialog yang gagal tampil (activity
        // selesai/rotasi) tak boleh meninggalkan otorisasi
        // + kandidat PIN menggantung tanpa jalan keluar.
        if (dialogGantiPin == null || !dialogGantiPin.isShowing()) {
            pinLamaTerverifikasi = false;
            buangKandidatPin();
        }
    }

    private void tulisHashPin(final char[] pin, final int seq,
            final boolean pinAktif, final boolean beriKabar) {
        pinPending = Util.kirimPin(() -> {
            // Audit 1477: PIN tak aktif → kedua cabang simpan di
            // bawah sama-sama mensyaratkan pinAktif, jadi hash
            // PBKDF2 yang mahal pasti terbuang; lewati dari awal.
            if (!pinAktif) {
                java.util.Arrays.fill(pin, '\0');
                return;
            }
            String h;
            try {
                h = PinCrypto.hash(pin);
            } catch (Exception e) {
                h = null;
            }
            // Audit 2801: hash() menyalin isi ke PBEKeySpec;
            // array asal dinolkan segera sesudahnya, sebelum
            // cabang pulang mana pun di bawah.
            java.util.Arrays.fill(pin, '\0');
            if (seq != pinSeq) {
                return;
            }
            if (h == null) {
                return;
            }

            if (!pinAktifJalan && pinAktif) {
                synchronized (PinGate.KUNCI_PERCOBAAN) {
                    // Audit 1668: ganti PIN = kredensial baru;
                    // warisan kunci PIN lama dibuang sekalian.
                    getSharedPreferences(ServerService.PREFS, MODE_PRIVATE)
                            .edit().putString(PinGate.KEY_PIN_HASH, h)
                            .remove(PinGate.KEY_GAGAL)
                            .remove(PinGate.KEY_KUNCI_SAMPAI)
                            .remove(PinGate.KEY_KUNCI_ELAPSED)
                            .apply();
                }
                if (beriKabar) {
                    toast(getString(R.string.pin_diperbarui));
                }
            } else if (pinAktifJalan && pinAktif && beriKabar) {
                ui.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    toast(getString(R.string.pin_ganti_terlewat));
                });
            }
        });
    }

    private void bersihkanPin(android.widget.EditText v) {
        try {
            if (v.getText() != null) {
                v.getText().clear();
            }
        } catch (Exception ignored) {
        }
        try {
            v.setText("");
        } catch (Exception ignored) {
        }
    }

    private void toast(String message) {
        uiPost(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    private void uiPost(Runnable r) {
        if (r == null) {
            return;
        }
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            r.run();
        });
    }

    // Audit 3375: varian uiPost untuk penyelesaian operasi
    // yang tak boleh hilang saat rotasi - bila activity mati
    // karena ganti konfigurasi, simpanRotasi mencatat hasil
    // ke slot statis (diserahkan ke instance baru) alih-alih
    // membuang diam-diam seperti uiPost; Back tetap membuang.
    private void uiPostTahanRotasi(Runnable r, Runnable simpanRotasi) {
        if (r == null) {
            return;
        }
        ui.post(() -> {
            if (perluSimpanRotasi(isFinishing() || isDestroyed(),
                    isChangingConfigurations())) {
                if (simpanRotasi != null) {
                    simpanRotasi.run();
                }
                return;
            }
            if (isFinishing() || isDestroyed()) {
                return;
            }
            r.run();
        });
    }

    // Audit 3375: serahkan slot operasi yang selesai saat
    // rotasi ke instance yang sedang hidup (bila ada) - bila
    // instance baru belum resume, slot tinggal menunggu
    // pengurasan di onResume berikutnya.
    private void serahkanKeInstanceAktif() {
        java.lang.ref.WeakReference<SettingsActivity> ref = instanceAktif;
        SettingsActivity kini = ref == null ? null : ref.get();
        if (kini != null && kini != this) {
            kini.ui.post(kini::selesaikanOperasiRotasi);
        }
    }

    // Audit 3375: kuras slot operasi yang selesai saat rotasi.
    // Slot diambil (di-nol-kan) dulu supaya pengurasan kedua
    // tak bertindak ganda; rotasi kedua sebelum pengurasan
    // sempat jalan mengembalikan slot + meneruskannya, Back
    // sungguhan membuang seperti jalur lama (unduhan restore
    // dihapus + kunci dilepas agar tak bocor).
    private void selesaikanOperasiRotasi() {
        // Audit 3666: penyelesaian operasi yang diserahkan
        // ke instance aktif selagi layar PIN tampil tak
        // boleh menampilkan dialog/share-chooser di atas
        // PIN - slot dibiarkan utuh untuk onResume
        // sesudah PIN lolos; activity yang benar-benar
        // mati tetap masuk pembersihan di bawah.
        if (!isFinishing() && !isDestroyed()
                && !aksiTertundaResumeBolehJalan(pinMenahanKonten())) {
            return;
        }
        File fRestore = restoreRotasiFile;
        String namaRestore = restoreRotasiNama;
        String pathEkspor = eksporRotasiPath;
        String mimeEkspor = eksporRotasiMime;
        boolean plainEkspor = eksporRotasiPlain;
        int pesanMuat = muatUlangRotasiPesan;
        File fImpor = imporRotasiFile;
        String capImporRot = imporRotasiCap;
        String sidikImporRot = imporRotasiSidik;
        String alasanImporRot = imporRotasiAlasan;
        restoreRotasiFile = null;
        restoreRotasiNama = null;
        eksporRotasiPath = null;
        eksporRotasiMime = null;
        eksporRotasiPlain = false;
        muatUlangRotasiPesan = 0;
        imporRotasiFile = null;
        imporRotasiCap = null;
        imporRotasiSidik = null;
        imporRotasiAlasan = null;
        if (isFinishing() || isDestroyed()) {
            if (isChangingConfigurations()) {
                restoreRotasiFile = fRestore;
                restoreRotasiNama = namaRestore;
                eksporRotasiPath = pathEkspor;
                eksporRotasiMime = mimeEkspor;
                eksporRotasiPlain = plainEkspor;
                muatUlangRotasiPesan = pesanMuat;
                imporRotasiFile = fImpor;
                imporRotasiCap = capImporRot;
                imporRotasiSidik = sidikImporRot;
                imporRotasiAlasan = alasanImporRot;
                serahkanKeInstanceAktif();
                return;
            }
            if (fRestore != null) {
                try {
                    fRestore.delete();
                } catch (Exception ignored) {
                }
                if (TgBackup.restoreJalan()) {
                    TgBackup.lepasRestore();
                }
            }
            if (fImpor != null) {
                try {
                    fImpor.delete();
                } catch (Exception ignored) {
                }
            }
            return;
        }
        if (fRestore != null) {
            if (fRestore.isFile()) {
                // Audit 3375: kunci restore masih dipegang
                // dari unduhan lama (onDestroy sengaja tak
                // melepasnya saat rotasi) - instance baru
                // mengambil alih kepemilikannya di sini.
                restoreTgKunciDipegang = true;
                tanyaRestoreTelegram(fRestore, namaRestore);
            } else if (TgBackup.restoreJalan()) {
                TgBackup.lepasRestore();
            }
        }
        if (pathEkspor != null) {
            File fEkspor = new File(pathEkspor);
            if (fEkspor.isFile()) {
                if (plainEkspor) {
                    exportPlainTertunda = fEkspor;
                    exportPlainPada = SystemClock.elapsedRealtime();
                }
                luncurkanBagiConfig(pathEkspor, mimeEkspor);
            }
        }
        if (pesanMuat != 0) {
            reloadSettingsFromPrefs();
            toast(getString(pesanMuat));
        }
        if (fImpor != null && fImpor.isFile()
                && !(imporTertundaFile != null
                        && imporTertundaFile.getAbsolutePath()
                                .equals(fImpor.getAbsolutePath()))) {
            tanyaPasswordImpor(fImpor, capImporRot, alasanImporRot,
                    sidikImporRot);
        }
    }

    private boolean jadwalBotTertunda = false;

    private final Runnable scheduleBotRunnable = () -> {
        jadwalBotTertunda = false;
        // Siram tulis tertunda DULU: schedule() membaca token/chat dari
        // prefs, dan siraman bersama bisa terdorong melewati jadwal ini
        // oleh ketikan di field lain — prefs basi membuat alarm bot
        // pertama kali batal diam-diam (Audit 598).
        siramNilaiTunda();
        TgBot.schedule(SettingsActivity.this);
    };

    private void scheduleBotDebounced() {
        ui.removeCallbacks(scheduleBotRunnable);
        jadwalBotTertunda = true;
        ui.postDelayed(scheduleBotRunnable, 1000);
    }

    private android.text.TextWatcher onTextChanged(final Runnable r) {
        return new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                r.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        };
    }

    private final Object tulisTundaAktif = new Object();

    // Nilai tertunda SEMUA field watcher, ditulis dalam SATU apply()
    // agar konfigurasi tak pernah campuran lama/baru di prefs
    // (Audit 593).
    private final java.util.Map<String, String> tulisTundaNilai =
            new java.util.HashMap<>();
    private final Runnable tugasSiramTunda = this::siramNilaiTunda;

    private void siramNilaiTunda() {
        java.util.Map<String, String> salin;
        synchronized (tulisTundaAktif) {
            if (tulisTundaNilai.isEmpty()) {
                return;
            }
            salin = new java.util.HashMap<>(tulisTundaNilai);
            tulisTundaNilai.clear();
        }
        try {
            SharedPreferences spSiram = getSharedPreferences(
                    ServerService.PREFS, MODE_PRIVATE);
            SharedPreferences.Editor ed = spSiram.edit();
            boolean aksesRahasia = bolehAksesRahasia();
            for (java.util.Map.Entry<String, String> e : salin.entrySet()) {
                // Audit 3481: watcher token bot/chat/bin-sha
                // tak boleh menyimpan perubahan rahasia
                // sebelum sesi dibuka PIN lama; nilai yang
                // sama dengan prefs (muat program) tetap
                // ditulis apa adanya tanpa toast.
                if (!aksesRahasia && kunciRahasiaWatcher(e.getKey())
                        && !e.getValue().equals(TgBackup.amanString(
                                spSiram, e.getKey(), ""))) {
                    pulihkanFieldRahasiaWatcher(e.getKey(), spSiram);
                    toast(getString(R.string.pin_lama_wajib_rahasia));
                    continue;
                }
                ed.putString(e.getKey(),
                        TgBackup.simpanUntuk(e.getKey(), e.getValue()));
            }
            ed.apply();
        } catch (Exception ignored) {
        }
    }

    private void siramTulisTertunda() {
        try {
            ui.removeCallbacks(tugasSiramTunda);
        } catch (Exception ignored) {
        }
        siramNilaiTunda();
        if (jadwalBotTertunda) {
            jadwalBotTertunda = false;
            try {
                ui.removeCallbacks(scheduleBotRunnable);
            } catch (Exception ignored) {
            }
            try {
                scheduleBotRunnable.run();
            } catch (Exception ignored) {
            }
        }
    }

    private class SimpleTextWatcher implements android.text.TextWatcher {
        private final String key;

        SimpleTextWatcher(String key) {
            this.key = key;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void onTextChanged(CharSequence s, int a, int b, int c) {
            // Masukkan ke keranjang bersama (bukan apply per-field) agar
            // siraman menulis semua field dalam satu transaksi
            // (Audit 593).
            synchronized (tulisTundaAktif) {
                tulisTundaNilai.put(key, s == null ? "" : s.toString());
            }
            ui.removeCallbacks(tugasSiramTunda);
            ui.postDelayed(tugasSiramTunda, 400);
        }

        @Override
        public void afterTextChanged(android.text.Editable s) {
        }
    }

    @Override
    protected void onDestroy() {

        DialogAman.tutup(this);
        // Audit 3375: instance ini bukan lagi yang hidup -
        // lepas rujukan serah-terima supaya penyelesaian yang
        // selesai belakangan tak diposkan ke activity mati.
        java.lang.ref.WeakReference<SettingsActivity> refAktif = instanceAktif;
        if (refAktif != null && refAktif.get() == this) {
            instanceAktif = null;
        }
        // Audit 3334: rotasi menghancurkan activity tapi kunci
        // Audit 3334: harus tetap dipegang sampai dialog hasil
        // Audit 3334: rotasi dikonfirmasi/dibatalkan - lepas hanya
        // Audit 3334: bila activity benar-benar mati; flag
        // Audit 3334: kepemilikan ikut selamat lewat Bundle
        // Audit 3334: (STATE_RESTORE_TG_KUNCI) supaya instance baru
        // Audit 3334: tahu kuncilah yang dipegangnya. Dulu kunci
        // Audit 3334: dilepas di tiap onDestroy dan jendela rotasi
        // Audit 3334: ke konfirmasi berjalan tanpa kunci (backup baru
        // Audit 3334: bisa mendarat di tengah jalan, bahaya #3316).
        if (!isChangingConfigurations()
                && restoreTgKunciDipegang && restoreTgTertundaFile != null) {
            restoreTgKunciDipegang = false;
            TgBackup.lepasRestore();
        }
        try {
            siramTulisTertunda();
        } catch (Exception ignored) {
        }

        pinDialogBoleh = false;

        synchronized (kunciAktifPin) {
            epAktifPin++;
        }
        // Audit 3056: tutup activity ikut menol-kan
        // array tertunda dan kandidat - dialog yang
        // ditutup lewat dismiss() tak memicu
        // OnCancelListener pembuang kandidat.
        buangPinTertunda();
        buangKandidatPin();
        Runnable tundaPin = pinTunda;
        pinTunda = null;
        if (tundaPin != null) {
            ui.removeCallbacks(tundaPin);
            if (!isChangingConfigurations()) {
                boolean pinAktif = pinEnabledCheck != null
                        && pinEnabledCheck.isChecked();
                if (pinAktif) {
                    try {
                        android.widget.Toast.makeText(getApplicationContext(),
                                R.string.pin_ganti_batal_tutup,
                                android.widget.Toast.LENGTH_LONG).show();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        sapuExportPlainBasi();

        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
    }
}
