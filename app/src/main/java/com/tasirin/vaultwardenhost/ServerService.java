package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;

public class ServerService extends Service {

    public static final String ACTION_START = "com.tasirin.vaultwardenhost.START";
    public static final String ACTION_STOP = "com.tasirin.vaultwardenhost.STOP";
    public static final String ACTION_RESTART = "com.tasirin.vaultwardenhost.RESTART";
    public static final String ACTION_TG_BACKUP = "com.tasirin.vaultwardenhost.TG_BACKUP";
    // Audit 3588: cek update berkala berjalan di service
    // foreground ini, bukan ditahan PendingResult receiver.
    public static final String ACTION_CEK_UPDATE = "com.tasirin.vaultwardenhost.CEK_UPDATE";

    public static final String PREFS = "vw_prefs";

    public static String dataDirBawaanSegar() {
        return defaultDataDir();
    }

    private static final String SUBDIR_DATA_BAWAAN =
            "Android/data/com.tasirin.vaultwardenhost/files/vaultwarden";

    private static final String DATA_DIR_CADANGAN =
            "/storage/emulated/0/" + SUBDIR_DATA_BAWAAN;

    private static volatile String cacheDirBawaan = null;

    @SuppressWarnings("deprecation")
    private static String defaultDataDir() {
        String c = cacheDirBawaan;
        if (c != null) {
            return c;
        }
        String hasil = null;
        try {
            java.io.File ext = android.os.Environment.getExternalStorageDirectory();
            if (ext != null) {
                hasil = new java.io.File(ext, SUBDIR_DATA_BAWAAN).getAbsolutePath();
            }
        } catch (Exception ignored) {
        }
        if (hasil == null || hasil.trim().isEmpty()) {

            return DATA_DIR_CADANGAN;
        }
        cacheDirBawaan = hasil;
        return hasil;
    }
    public static final String DEFAULT_PORT = "8088";

    public static final String ABI = "armeabi-v7a";
    public static final String KEY_DATA_DIR = "data_dir";
    public static final String KEY_TLS_DIR = "tls_dir";
    // Audit 3361: penanda persisten migrasi TLS ke internal
    // pernah gagal - Start berikut wajib mencoba migrasi
    // lagi sebelum CA baru boleh dibuat (ikuti pola
    // KEY_PORT_MIGRATED).
    public static final String KEY_TLS_MIGRASI_GAGAL = "tls_migrasi_gagal";
    public static final String KEY_PORT = "port";
    public static final String KEY_AUTO_START = "auto_start";

    static final String KEY_SERVER_DIMINTA = "server_diminta";
    public static final String KEY_UPDATE_VERSION = "update_version";
    // Audit 2964: bukti panic getrandom yang terlihat
    // saat server BERJALAN (bukan saat probe) - dicatat
    // persisten agar Start berikutnya bisa memakainya.
    static final String KEY_PANIC_RUNTIME = "kernel_panic_runtime";

    public static final String KEY_HTTPS = "https";
    public static final String KEY_ADMIN_TOKEN = "admin_token";
    public static final String KEY_DATABASE_URL = "database_url";
    public static final String KEY_AUTO_UPDATE = "auto_update_binary";
    public static final String KEY_AUTO_UPDATE_WV = "auto_update_webvault";
    public static final String KEY_AUTO_RESTART_UPDATE = "auto_restart_update";

    public static final String KEY_BIN_SHA = "bin_sha";

    public static final String KEY_BIN_PATCH = "bin_patch_rev";

    public static final String KEY_BIN_MANUAL_FP = "bin_manual_fp";

    public static final int BIN_PATCH_REV = 3;

    public static final String KEY_BIN_PILIH = "bin_pin_version";

    public static final String KEY_WV_PILIH = "wv_pin_version";

    // Stempel dua kunci ini adalah jam dinding (currentTimeMillis), BUKAN
    // elapsedRealtime: jeda 6 jam harus bertahan lintas reboot (Audit 478).
    public static final String KEY_BIN_DL_GAGAL_AT = "bin_dl_gagal_at";
    public static final String KEY_WV_DL_GAGAL_AT = "wv_dl_gagal_at";

    static final long TUNDA_ULANG_UNDUH_MS = 6L * 60 * 60 * 1000;

    private static volatile long loginHintTerakhirElapsed = 0;

    // Audit 3000: penahan baris handshake TLS loopback.
    private static volatile long tlsNoiseTerakhirElapsed = 0;
    private static volatile int tlsNoiseTertahan = 0;

    static boolean bolehLogNoiseTls(long kiniElapsed, long terakhirElapsed) {
        return terakhirElapsed == 0
                || kiniElapsed - terakhirElapsed >= 600_000;
    }
    static final long LOGIN_HINT_JEDA_MS = 60 * 1000;

    private static volatile long loginPindaiTerakhirElapsed = 0;
    static final long LOGIN_PINDAI_JEDA_MS = 10 * 1000;

    static boolean tokenAdminValid(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c <= ' ' || c == 127) {
                return false;
            }
        }
        return true;
    }

    static boolean databaseUrlValid(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim();
        String sisa;
        if (u.startsWith("postgres://")) {
            sisa = u.substring("postgres://".length());
        } else if (u.startsWith("postgresql://")) {
            sisa = u.substring("postgresql://".length());
        } else if (u.startsWith("mysql://")) {
            sisa = u.substring("mysql://".length());
        } else {
            return false;
        }
        if (sisa.length() < 3) {
            return false;
        }
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c <= ' ' || c == 127 || c == '"' || c == '\'') {
                return false;
            }
        }
        // Audit 2785: struktur wajib ada pengguna, host, dan nama db -
        // potongan seperti "abc" saja dulu lolos dan baru gagal
        // belakangan saat server start.
        int at = sisa.indexOf('@');
        if (at <= 0) {
            return false;
        }
        String sesudahAt = sisa.substring(at + 1);
        int garis = sesudahAt.indexOf('/');
        if (garis <= 0) {
            return false;
        }
        String db = sesudahAt.substring(garis + 1);
        int tanya = db.indexOf('?');
        if (tanya >= 0) {
            db = db.substring(0, tanya);
        }
        return !db.isEmpty();
    }

    static boolean perluRefreshPatch(String tersimpan) {
        return tersimpan == null || !tersimpan.equals(String.valueOf(BIN_PATCH_REV));
    }

    static String sidikManualFile(File f) {
        if (f == null || !f.isFile()) {
            return "";
        }
        return f.length() + ":" + f.lastModified();
    }

    static boolean manualPerluValidasi(String shaDiatur, String sidikTersimpan, File userBin) {
        if (shaDiatur == null || shaDiatur.trim().isEmpty()) {
            return false;
        }
        String lama = sidikTersimpan == null ? "" : sidikTersimpan;
        return !sidikManualFile(userBin).equals(lama);
    }

    static boolean bolehCobaUnduhLagi(long gagalAt, long sekarang) {
        if (gagalAt <= 0) {
            return true;
        }
        // Audit 3310: jam mundur (gagalAt di masa depan) dulu
        // Audit 3310: fail-open - throttle 6 jam dilewati tiap start.
        // Audit 3310: Kini fail-closed: tunggu sampai jam menyusul
        // Audit 3310: stempel gagal, sejalan dengan kiniSoak dan
        // Audit 3310: sesiLoginSegar. Jam berjalan maju dalam waktu
        // Audit 3310: nyata, jadi penundaan ini berbatas (bukan blokir
        // Audit 3310: selamanya).
        if (gagalAt > sekarang) {
            return false;
        }
        return sekarang - gagalAt >= TUNDA_ULANG_UNDUH_MS;
    }

    static long sidikCepat(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    static String sidikTokenAdmin(String token) {
        // Audit 3267: cache lama berkunci (panjang, FNV-1a 64-bit) -
        // dua token beda panjang-sama yang FNV-nya bertabrakan
        // mengembalikan sidik SHA-256 token pertama, jadi UI mengira
        // token tak berubah dan tak mengajak restart. Cache DIHAPUS,
        // bukan diganti kuncinya: kunci string menahan plaintext
        // token di field statis, kunci SHA-256 butuh menghitung SHA
        // dulu untuk mencari (artinya cache tak berguna). Hitung SHA
        // langsung tiap panggil seperti sidikDatabaseUrl - kedua
        // pemanggil hanya jalur UI, bukan jalur panas.
        String bersih = token == null ? "" : token.trim();
        if (bersih.isEmpty()) {
            return "";
        }
        try {
            byte[] h = Util.mdSha256().digest(bersih.getBytes(StandardCharsets.UTF_8));
            return Updater.toHex(h);
        } catch (Exception e) {
            return "";
        }
    }

    static String sidikDatabaseUrl(String url) {
        String bersih = url == null ? "" : url.trim();
        if (bersih.isEmpty()) {
            return "";
        }
        try {
            byte[] h = Util.mdSha256().digest(bersih.getBytes(StandardCharsets.UTF_8));
            return Updater.toHex(h);
        } catch (Exception e) {
            return "";
        }
    }

    static String potongPesanGalat(String msg, int maks) {
        if (maks <= 0) {
            return "";
        }
        if (msg == null || msg.length() <= maks) {
            return msg == null ? "" : msg;
        }
        String potong = msg.substring(0, maks);
        if (Character.isHighSurrogate(potong.charAt(potong.length() - 1))) {
            potong = potong.substring(0, potong.length() - 1);
        }
        return potong;
    }

    static String pinBinaryTersimpan(SharedPreferences sp) {
        try {
            return pinUntukTerima(sp == null ? null
                    : TgBackup.amanString(sp, KEY_BIN_PILIH, ""));
        } catch (Exception e) {
            return "";
        }
    }

    // Audit 3076: pin tersimpan di bawah lantai
    // (legasi pra-lantai) dinormalkan jadi tanpa pin di
    // sini; penegakan lantainya sendiri ada di
    // cacheSesuaiPin yang memeriksa versi TERDETEKSI
    // (perbaikan pertama mengira penyaringan pin ini
    // cukup - ternyata tidak, lihat perbaikan ulang).
    static String pinUntukTerima(String pinMentah) {
        String pin = Updater.normalisasiPinVersi(pinMentah);
        if (pin == null || Updater.pinBinaryDitolak(pin)) {
            return "";
        }
        return pin;
    }

    private static final java.util.regex.Pattern POLA_SUFIKS_VERSI =
            java.util.regex.Pattern.compile("\\d+\\.\\d+\\.\\d+(-[A-Za-z0-9.]+)?");

    static boolean cacheSesuaiPin(String pin, String terdeteksi) {
        // Audit 3076 (perbaikan ulang): lantai versi
        // dicek ke versi TERDETEKSI - perbaikan pertama
        // hanya menyaring pin jadi kosong, dan pin
        // kosong di sini berarti lolos, jadi cache
        // bawah lantai tetap diterima. Kini versi
        // terdeteksi di bawah lantai selalu ditolak.
        String real = Updater.parseBinaryVersion(terdeteksi);
        if (real != null && Updater.pinBinaryDitolak(real)) {
            return false;
        }
        if (pin == null || pin.isEmpty()) {
            return true;
        }
        if (real == null || Updater.bandingVersi(real, pin) != 0) {
            return false;
        }
        return sufiksPrerelease(terdeteksi).equalsIgnoreCase(sufiksPrerelease(pin));
    }

    static String sufiksPrerelease(String v) {
        if (v == null) {
            return "";
        }
        java.util.regex.Matcher m = POLA_SUFIKS_VERSI.matcher(v.trim());
        if (!m.find() || m.group(1) == null) {
            return "";
        }
        return m.group(1);
    }

    private static final int NOTIF_ID = 1;
    private static final String CHANNEL_ID = "vaultwarden_server";
    private static final int MAX_LOG_CHARS = 300_000;

    private static final int LOG_TRIM_THRESHOLD = MAX_LOG_CHARS + 32 * 1024;
    private static final long MAX_LOG_FILE = 2L * 1024 * 1024;
    private static final long HEALTH_INTERVAL_MS = 2 * 60 * 1000;
    private static final long HEALTH_FAST_MS = 5 * 60 * 1000;
    private static final long HEALTH_FAST_INTERVAL_MS = 30 * 1000;

    private static final ThreadLocal<SimpleDateFormat> LOG_TS =
            new ThreadLocal<SimpleDateFormat>() {
                @Override protected SimpleDateFormat initialValue() {
                    return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
                }
            };

    public static volatile boolean running = false;
    public static volatile String statusLine = "Stopped";

    private volatile boolean notifForeground = false;
    public static volatile String binaryVersion = "";
    public static final StringBuilder logBuffer = new StringBuilder();

    private static volatile long logVer = 0;
    // Audit 3499: generasi isi logBuffer - naik tiap buffer
    // dipangkas/dikosongkan, agar pembaca delta (beranda) tahu
    // posisinya tak lagi menunjuk isi yang sama.
    private static volatile long generasiLog = 0;

    // Audit 3562: penghitung baris log seumur proses -
    // penanda awal episode membatasi klasifikasi crash
    // ke baris episode berjalan, bukan ekor episode
    // sebelumnya yang masih di buffer yang sama.
    private static volatile long totalBarisLog = 0;
    private volatile long barisAwalEpisodeProses = 0;

    public static volatile String runningDataDir = "";
    public static volatile String runningPort = "";

    public static volatile String runningAdminToken = "";

    public static volatile String runningWvFrom = "";

    public static volatile String runningDatabaseUrl = "";

    public static volatile String runningLanHost = "";

    private static volatile String ipBerubahDiperingatkan = "";
    private static volatile boolean ipMatiDiperingatkan = false;

    private static volatile String ipBaruKandidat = "";
    private static volatile int ipBaruHitung = 0;
    private static volatile String ipRestartDiminta = "";
    // Audit 3444: sidik token yang restart-nya sudah
    // diminta - mencegah banjir restart tiap tick
    // selagi proses baru belum mencatat sidiknya.
    private static volatile String tokenRestartDiminta = "";
    // Audit 3564: cap elapsed pemasangan penanda di atas -
    // trampolin yang gugur (rahasia alarm berubah, alarm
    // exact dicabut) tak meninggalkan penanda selamanya.
    private static volatile long tokenRestartDimintaPada = 0;
    // Audit 3582: kunci klaim restart token - cek gerbang
    // dan pemasangan penanda satu langkah atomik.
    private static final Object KUNCI_RESTART_TOKEN = new Object();
    static final long TTL_PENANDA_RESTART_TOKEN_MS = 180_000;
    private static volatile long ipBaruSejak = 0;
    private static final long IP_STABIL_MS = 60_000;

    private static final long[] RESTART_DELAYS = {2000, 5000, 10000, 20000, 40000};

    private static final long RESTART_WINDOW_MS = 5 * 60 * 1000L;
    private static final int RESTART_WINDOW_MAX = 3;
    private static final long RESTART_JAM_MS = 60 * 60 * 1000L;
    private static final int RESTART_JAM_MAX = 10;
    private static final int RESTART_HISTORY_MAX = 10;
    private static final String CRASH_LOG_NAME = "crash-last.log";
    private static final List<Long> RESTART_TIMES = new ArrayList<>();
    private static final List<String> RESTART_REASONS = new ArrayList<>();
    private static final List<Long> RESTART_JAM_TIMES = new ArrayList<>();

    private final Object KUNCI_TUNDA = new Object();
    private volatile boolean hancur = false;

    static boolean bolehPosTunda(boolean sudahHancur) {
        return !sudahHancur;
    }

    private void posUtama(Runnable r, long tundaMs) {
        synchronized (KUNCI_TUNDA) {
            if (bolehPosTunda(hancur)) {
                Util.postTunda(r, tundaMs);
            }
        }
    }
    private void batalUtama(Runnable r) {
        synchronized (KUNCI_TUNDA) {
            Util.batalkanTunda(r);
        }
    }

    private static void resetPenandaJalan() {
        runningDataDir = "";
        runningPort = "";
        runningAdminToken = "";
        runningWvFrom = "";
        runningDatabaseUrl = "";
        runningLanHost = "";
        ipBerubahDiperingatkan = "";
        ipMatiDiperingatkan = false;
        ipBaruKandidat = "";
        ipBaruHitung = 0;
        ipRestartDiminta = "";
        // Audit 3483: proses tak lagi jalan dengan token
        // lama - penanda restart token gugur bersama
        // penanda IP, kalau tidak tick berikut tertolak
        // gerbang selamanya dan token lama hidup terus.
        tokenRestartDiminta = "";
        ipBaruSejak = 0;
    }

    static boolean lepasProses(Process p, Runnable efek) {
        if (p == null) {
            return false;
        }
        synchronized (KUNCI_PROSET) {
            if (process != p) {
                return false;
            }
            process = null;
            running = false;
            resetPenandaJalan();
        }
        if (efek != null) {
            efek.run();
        }
        return true;
    }

    private void efekProsesBerhenti() {
        flushLogFile();
        setStatusBilaBerhenti("Stopped");
        releaseWakeLockBilaBerhenti();
    }

    private void setStatusBilaBerhenti(String text) {
        synchronized (KUNCI_PROSET) {
            if (running || process != null || starting.get()) {
                return;
            }
            statusLine = text;
        }
        perbaruiNotifikasi();
    }

    private void releaseWakeLockBilaBerhenti() {
        if (running || process != null) {
            return;
        }
        synchronized (KUNCI_WAKELOCK) {
            if (running || process != null) {
                return;
            }
            releaseWakeLockDalam();
        }
    }

    private static volatile Process process;

    private static volatile Thread pembacaOutput = null;

    private static volatile Process prosesStopDisengaja = null;

    private static final java.util.concurrent.atomic.AtomicInteger healthTcpLolos =
            new java.util.concurrent.atomic.AtomicInteger(0);

    // Audit 2773: TCP yang masih tersambung hanya bukti lemah
    // (kernel tetap menerima koneksi walau proses gantung),
    // jadi kesempatan kedua sebelum restart dibatasi satu
    // tick saja - dulu dua tick ekstra membuat server gantung
    // melayani error ~10 menit sebelum di-restart.
    static final int BATAS_KESEMPATAN_TCP = 1;

    static boolean beriKesempatanTcp(int lolos) {
        return lolos <= BATAS_KESEMPATAN_TCP;
    }

    private static volatile boolean batalStart = false;

    private static final java.util.concurrent.atomic.AtomicLong nomorStop =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong
            nomorStopSaatRestartDiminta =
            new java.util.concurrent.atomic.AtomicLong(-1);

    static boolean restartMasihBerlaku(boolean mulaiLagi,
            long nomorStopAwal, long nomorStopKini) {
        return mulaiLagi && nomorStopAwal == nomorStopKini;
    }

    // Audit 1607: AtomicBoolean — konsumsi bendera di
    // jalankanStartTertundaStop kini getAndSet atomik; pola
    // cek-lalu-hapus sebelumnya bisa menelan niat start baru
    // yang dipasang benang lain di antara cek dan hapus.
    private static final java.util.concurrent.atomic.AtomicBoolean
            mulaiSetelahProsesMati = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicBoolean starting = new java.util.concurrent.atomic.AtomicBoolean(false);

    // Audit 2778: penanda episode Start dipakai
    // restore/reset untuk menolak jalan bersamaan -
    // Start melepas kunci data selama unduh binary
    // (pilihBiner), dan jendela itu tak boleh dipakai
    // jalur data lain mengutak-atik data dir.
    static boolean startSedangBerjalan() {
        return starting.get();
    }

    private static volatile boolean startSusulanDiminta = false;

    private static final Object KUNCI_PROSET = new Object();

    private volatile int startIdTerakhir = 0;

    // Audit 3725: cek update yang sedang berjalan di
    // service ini + startId cek terakhir + Stop yang
    // menunda stopSelf sampai cek selesai. Callback cek
    // kedua yang dilewati KUNCI_CEK dulu memanggil
    // stopSelf ber-startId terbaru dan menurunkan
    // foreground selagi cek pertama masih mengunduh;
    // Stop pun membunuh cek yang sedang jalan.
    private static final java.util.concurrent.atomic.AtomicInteger
            cekUpdateBerjalan =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static final java.util.concurrent.atomic.AtomicInteger
            cekUpdateIdTerakhir =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static final java.util.concurrent.atomic.AtomicInteger
            stopIdTertundaCek =
            new java.util.concurrent.atomic.AtomicInteger(0);

    static boolean cekUpdateSedangBerjalan() {
        return cekUpdateBerjalan.get() > 0;
    }

    private volatile int idEpisodaProses = -1;

    private static final java.util.concurrent.locks.ReentrantLock KUNCI_DATA =
            new java.util.concurrent.locks.ReentrantLock();

    private static final java.util.concurrent.atomic.AtomicInteger startTertundaData =
            new java.util.concurrent.atomic.AtomicInteger(0);

    static final int BATAS_START_TERTUNDA_DATA = 60;

    private static final java.util.concurrent.atomic.AtomicInteger startTertundaJam =
            new java.util.concurrent.atomic.AtomicInteger(0);

    // Audit 2874: penghitung coba-lagi start saat
    // antrean tugas penuh.
    private static final java.util.concurrent.atomic.AtomicInteger startTertundaAntre =
            new java.util.concurrent.atomic.AtomicInteger(0);

    static final int BATAS_START_TERTUNDA_ANTRE = 12;

    static final int BATAS_START_TERTUNDA_JAM = 30;

    static final long TUNDA_START_JAM_MS = 60_000;

    private volatile boolean gagalJamTls = false;

    static boolean bolehTundaJam(int percobaan) {
        return percobaan >= 0 && percobaan < BATAS_START_TERTUNDA_JAM;
    }

    static final long BATAS_TUNGGU_KUNCI_DATA_MS = 5L * 60 * 1000;

    public static void kunciData() {
        KUNCI_DATA.lock();
    }

    public static void lepasKunciData() {
        if (KUNCI_DATA.isHeldByCurrentThread()) {
            KUNCI_DATA.unlock();
        }
    }

    private static PowerManager.WakeLock wakeLock;

    // Audit 3013: cap waktu (elapsed) akuisisi wake
    // lock terakhir, untuk penyegaran proaktif.
    private static volatile long wakeLockSejakElapsed = 0;

    static boolean wakeLockPerluSegar(long sejakElapsed, long kiniElapsed) {
        return sejakElapsed > 0
                && kiniElapsed - sejakElapsed >= 11L * 3600 * 1000L;
    }

    private static final Object KUNCI_WAKELOCK = new Object();
    private static volatile File logFile;

    private static volatile boolean autoRestart = false;

    // Audit 2988: stempel kabar gagal-start terakhir agar
    // kontrak balasan bot utuh tanpa membanjiri chat.
    private static volatile long kabarStartGagalTerakhir;
    private static final java.util.concurrent.atomic.AtomicInteger restartAttempt =
            new java.util.concurrent.atomic.AtomicInteger(0);

    private static final Object KUNCI_RESTART = new Object();

    private static volatile long lastStartElapsed = 0;

    private static final java.util.concurrent.atomic.AtomicInteger healthFails = new java.util.concurrent.atomic.AtomicInteger(0);
    private static final java.util.concurrent.atomic.AtomicInteger tickNetralJamBerturut = new java.util.concurrent.atomic.AtomicInteger(0);

    private static final java.util.concurrent.atomic.AtomicInteger configSajaBeruntun =
            new java.util.concurrent.atomic.AtomicInteger(0);

    // Audit 2871: 3 (bukan 10) - keadaan config-saja berarti
    // /alive 5xx (DB tak terjangkau, sudah terdiagnosis) tapi
    // /api/config 200; menunggu 10 tick x 2 menit membuat vault
    // tak bisa dipakai ~20 menit sebelum restart dicoba. Tiga
    // tick beruntun tetap peredam 1,5-6 menit untuk gejolak
    // sesaat (checkpoint DB dsb.).
    static final int BATAS_CONFIG_SAJA_BERUNTUN = 3;

    // Audit 3001: penghitung mode config-saja dibaca
    // permukaan diagnosis (/status) - dulu mode DB-
    // diduga-rusak ini hanya terlihat di baris log.
    static int configSajaBeruntunKini() {
        return configSajaBeruntun.get();
    }

    private static volatile boolean healthActive = false;

    private static final java.util.concurrent.atomic.AtomicBoolean healthBerjalan =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Runnable healthTick = new Runnable() {
        @Override
        public void run() {

            if (hancur || !healthActive || !autoRestart) {
                return;
            }
            jagaWakeLock();

            long delay = HEALTH_INTERVAL_MS;
            long up = SystemClock.elapsedRealtime() - lastStartElapsed;
            if (lastStartElapsed > 0 && up < HEALTH_FAST_MS) {
                delay = HEALTH_FAST_INTERVAL_MS;
            }
            if (process == null || !alive(process) || !running) {

                posUtama(this, delay);
                return;
            }
            if (!healthBerjalan.compareAndSet(false, true)) {
                posUtama(this, delay);
                return;
            }
            posUtama(this, delay);

            final Process pCek = process;
            final int epCek = idEpisodaProsesAktif();

            boolean masuk = Util.jalankanBg(() -> {
                try {
                    checkHealthOnce(pCek, epCek);
                } finally {
                    healthBerjalan.set(false);
                }
            });
            if (!masuk) {

                healthBerjalan.set(false);
            }
        }
    };

    public static boolean start(Context context) {
        return mulaiService(context, ACTION_START);
    }

    @SuppressLint("ApplySharedPref")
    private static boolean mulaiService(Context context, String aksi) {
        return mulaiService(context, aksi, true);
    }

    @SuppressLint("ApplySharedPref")
    private static boolean mulaiService(Context context, String aksi,
            boolean bolehTrampolin) {
        try {
            Intent i = new Intent(context, ServerService.class).setAction(aksi);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
            if (ACTION_START.equals(aksi) || ACTION_STOP.equals(aksi)) {
                // Audit 1026: start yang berhasil memenuhi niat
                // tertunda dan stop yang disengaja membatalkannya —
                // penanda tak boleh hidup lebih lama dari keduanya,
                // kalau tidak MainActivity menyalakan lagi server
                // yang sudah sengaja dimatikan lewat jalur lain.
                try {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().remove(KEY_START_TERTUNDA).apply();
                } catch (Exception ignored) {
                    catatLog("[app] Gagal menghapus penanda start tertunda: " + ignored);
                }
            }
            return true;
        } catch (Exception e) {
            catatLog("[app] Gagal start service (" + aksi + "): " + e);
            // Audit 2969: start dari background ditolak Android
            // 12+ (target 31+) di luar pengecualian - teruskan
            // lewat trampolin alarm exact, yang penyerahannya
            // termasuk pengecualian resmi, agar perintah jarak
            // jauh (Telegram) tetap bisa menyalakan service.
            if (bolehTrampolin && Build.VERSION.SDK_INT >= 31
                    && aksiPerluTrampolin(aksi)
                    && TgBackup.jadwalTrampolinStart(context, aksi)) {
                catatLog("[app] Start (" + aksi + ") diteruskan lewat trampolin"
                        + " alarm exact (batasan background Android 12+).");
                return true;
            }
            if (ACTION_START.equals(aksi)) {

                try {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().putBoolean(KEY_START_TERTUNDA, true).commit();
                } catch (Exception ignored) {
                    catatLog("[app] Gagal mencatat penanda start tertunda: " + ignored);
                }
            }
            return false;
        }
    }

    // Audit 2969: aksi yang layak diteruskan lewat trampolin
    // alarm exact bila start langsung dari background ditolak -
    // aksi yang tujuannya menyalakan service. STOP tidak:
    // gagal menghentikan dari background tak menyisakan kerja.
    static boolean aksiPerluTrampolin(String aksi) {
        return ACTION_START.equals(aksi) || ACTION_RESTART.equals(aksi)
                || ACTION_TG_BACKUP.equals(aksi);
    }

    // Audit 2969: pintu masuk penyerahan trampolin - start
    // dicoba sekali dari konteks alarm exact TANPA memasang
    // trampolin lagi, agar kegagalan lain tak berputar.
    public static boolean startDariTrampolin(Context context, String aksi) {
        if (ACTION_TG_BACKUP.equals(aksi)) {
            return mulaiService(context, ACTION_TG_BACKUP, false);
        }
        if (ACTION_RESTART.equals(aksi)) {
            return mulaiService(context, ACTION_RESTART, false);
        }
        return mulaiService(context, ACTION_START, false);
    }

    public static boolean stop(Context context) {
        nomorStop.incrementAndGet();
        // Audit 3566: Stop membatalkan trampolin menanti
        // agar alarm cadangan tak menyalakan lagi.
        TgBackup.batalkanTrampolin(context);
        return mulaiService(context, ACTION_STOP);
    }

    public static boolean restart(Context context) {
        nomorStopSaatRestartDiminta.set(nomorStop.get());
        return mulaiService(context, ACTION_RESTART);
    }

    public static final String KEY_START_TERTUNDA = "auto_start_tertunda";

    public static boolean backupNow(Context context) {
        return mulaiService(context, ACTION_TG_BACKUP);
    }

    // Audit 3588: serahkan cek berkala ke service agar
    // receiver selesai cepat; tanpa trampolin (alarm
    // berkala berikutnya adalah coba-ulang alaminya).
    public static boolean cekUpdateBerkala(Context context) {
        return mulaiService(context, ACTION_CEK_UPDATE, false);
    }

    // Audit 3588: service hanya berhenti sendiri sesudah
    // cek bila server tak jalan dan tak sedang mulai.
    static boolean bolehStopSelfSesudahCek(boolean serverJalan,
            boolean sedangMulai) {
        return bolehStopSelfSesudahCek(serverJalan, sedangMulai, 0);
    }

    // Audit 3725: sisa cek lain yang masih berjalan
    // menahan stopSelf callback cek yang dilewati.
    static boolean bolehStopSelfSesudahCek(boolean serverJalan,
            boolean sedangMulai, int sisaCekBerjalan) {
        return !serverJalan && !sedangMulai && sisaCekBerjalan <= 0;
    }

    public static boolean isProcessAlive() {
        Process p = process;
        return alive(p);
    }

    private static boolean isStopDisengaja(Process p) {
        return p != null && p == prosesStopDisengaja;
    }

    private static void tandaiStopDisengaja(Process p) {
        if (p != null) {
            prosesStopDisengaja = p;
        }
    }

    private static void hapusTandaStop(Process p) {
        if (p != null && prosesStopDisengaja == p) {
            prosesStopDisengaja = null;
        }
    }

    static boolean pulihkanBakBiner(File out, File bak) {
        if (out == null || bak == null || !bak.isFile()
                || bak.length() < 1_000_000 || !Updater.isElf(bak)) {
            return false;
        }
        if (out.isFile() && out.length() >= 1_000_000 && Updater.isElf(out)) {
            return false;
        }
        return bak.renameTo(out);
    }

    // Audit 2973: akar pohon sapuan .bak (attachments/sends)
    // yang memuat berkas ini, atau null bila di luar kedua
    // pohon itu. Dipakai menaruh penanda swap terputus tepat
    // di akar pohonnya.
    static File akarPohonBak(File berkas) {
        File d = berkas == null ? null : berkas.getParentFile();
        while (d != null) {
            String nama = d.getName();
            if ("attachments".equals(nama) || "sends".equals(nama)) {
                return d;
            }
            d = d.getParentFile();
        }
        return null;
    }

    // Audit 3565: awalan nama penanda swap - penanda lama
    // ".bak-terbuka" polos tetap dikenali sapuan.
    static final String AWALAN_PENANDA_BAK = ".bak-terbuka";

    static boolean namaPenandaBakSah(String nama) {
        return nama != null && (nama.equals(AWALAN_PENANDA_BAK)
                || nama.startsWith(AWALAN_PENANDA_BAK + "-"));
    }

    // Audit 3565: penanda unik per swap - dua swap
    // bersamaan di pohon yang sama tak lagi berbagi satu
    // penanda yang bisa dihapus swap yang selesai duluan.
    static File penandaBakPohon(File out) {
        File akar = akarPohonBak(out);
        return akar == null ? null : new File(akar,
                AWALAN_PENANDA_BAK + "-" + java.util.UUID.randomUUID());
    }

    // Audit 2973: swap di dalam pohon attachments/sends
    // menaruh penanda di akar pohonnya selama swap berjalan
    // dan mencabutnya di semua jalan keluar. Proses mati di
    // tengah swap = penanda tertinggal = sapuan pohon pada
    // start berikut berjalan; tanpa penanda, start melewati
    // sapuan rekursif seluruh pohon (dulu dibayar tiap start
    // walau tak ada sisa .bak sama sekali).
    static void gantiAtomik(File tmp, File out) throws java.io.IOException {
        File penanda = penandaBakPohon(out);
        if (penanda != null) {
            // Audit 3565: gagal membuat penanda = swap
            // jangan jalan (fail-closed) - swap tanpa
            // penanda yang terputus meninggalkan .bak yatim
            // yang tak pernah disapu pemulihan.
            boolean terbuat;
            try {
                terbuat = penanda.createNewFile();
            } catch (Exception e) {
                throw new java.io.IOException(
                        "Gagal membuat penanda swap .bak: " + e);
            }
            if (!terbuat) {
                throw new java.io.IOException(
                        "Gagal membuat penanda swap .bak.");
            }
        }
        try {
            gantiAtomikInti(tmp, out);
        } finally {
            if (penanda != null) {
                try {
                    penanda.delete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static void gantiAtomikInti(File tmp, File out) throws java.io.IOException {
        if (tmp == null || out == null || out.getParentFile() == null) {
            throw new java.io.IOException("Path binary tidak valid.");
        }
        File bak = new File(out.getParentFile(), out.getName() + ".bak");
        // Audit 2915: .bak yang tersisa TANPA berkas utama adalah
        // salinan satu-satunya dari swap yang terputus di tengah
        // (mati listrik di antara dua rename) - pulihkan dulu ke
        // tempatnya, jangan dihapus. Jalur restore/pasang tak
        // melewati pulihkanBakTersisa-nya jalur Start, jadi tanpa
        // ini panggilan gantiAtomik berikutnya menghapus salinan
        // terakhir itu sebelum swap barunya terbukti berhasil.
        if (!out.exists() && bak.exists()) {
            try {
                bak.renameTo(out);
            } catch (Exception ignored) {
            }
        }
        if (out.exists()) {
            try {
                bak.delete();
            } catch (Exception ignored) {
            }
        }
        if (out.exists() && !out.renameTo(bak)) {
            throw new java.io.IOException("Gagal mencadangkan binary lama.");
        }
        boolean ok = false;
        try {

            try {
                java.io.FileInputStream fis = new java.io.FileInputStream(tmp);
                try {
                    fis.getFD().sync();
                } finally {
                    try {
                        fis.close();
                    } catch (Exception ignored2) {
                    }
                }
            } catch (Exception ignored) {
            }
            if (!tmp.renameTo(out)) {
                throw new java.io.IOException("Gagal memasang binary.");
            }
            ok = true;
        } finally {
            if (!ok && bak.exists()) {
                try {
                    if (!out.exists()) {
                        bak.renameTo(out);
                    }
                } catch (Exception ignored) {
                }
            } else if (ok) {
                try {
                    bak.delete();
                } catch (Exception ignored) {
                }

                try {
                    java.io.File dir = out.getParentFile();
                    if (dir != null) {
                        java.io.FileDescriptor fd = android.system.Os.open(
                                dir.getAbsolutePath(),
                                android.system.OsConstants.O_RDONLY, 0);
                        try {
                            android.system.Os.fsync(fd);
                        } finally {
                            try {
                                android.system.Os.close(fd);
                            } catch (Exception ignored2) {
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    static void pulihkanBakTersisa(File dataFolder) {
        if (dataFolder == null) {
            return;
        }
        // Audit 1540: rsa_key ikut daftar akar — sejak Audit
        // 1510 ia dipasang via gantiAtomik seperti db, tetapi
        // pemulihan .bak-nya tertinggal dari daftar ini.
        pulihkanBakDiFolder(dataFolder,
                new String[]{"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm",
                        "rsa_key.pem", "rsa_key.der"});
        pulihkanBakDiFolder(new File(dataFolder, "tls"),
                new String[]{"ca.pem", "cert.pem", "key.pem", "ca-key.pem"});
        pulihkanBakDiFolder(new File(dataFolder, "backups"),
                namaAsal -> TgBackup.isFileBackup(namaAsal));
        // Audit 1540: pohon lampiran & kiriman juga dipasang
        // via gantiAtomik (Audit 1510) — pulihkan .bak-nya
        // secara rekursif.
        pulihkanBakPohon(new File(dataFolder, "attachments"));
        pulihkanBakPohon(new File(dataFolder, "sends"));
    }

    // Audit 1540: pulihkan .bak sisa gantiAtomik di seluruh
    // pohon (nama berkas di attachments/sends buatan server,
    // jadi setiap *.bak adalah sisa swap). Penjaga kanonik
    // mencegah siklus symlink dan basis akar mencegah
    // mengikuti symlink keluar pohon (pola Audit 1536).
    static void pulihkanBakPohon(File akar) {
        if (akar == null) {
            return;
        }
        // Audit 2973: tanpa penanda swap terputus di akar
        // pohon, tak ada sisa .bak yang mungkin tertinggal -
        // lewati sapuan rekursifnya.
        // Audit 3565: penanda kini unik per swap - sapuan
        // berjalan bila ada penanda berawalan sama (termasuk
        // bentuk lama polos) di akar; daftarnya dipotret di
        // awal agar penanda swap yang lahir sesudahnya tak
        // ikut terhapus.
        java.util.List<File> penanda = new java.util.ArrayList<>();
        File[] isiAkar = akar.listFiles();
        if (isiAkar == null) {
            return;
        }
        for (File f : isiAkar) {
            if (namaPenandaBakSah(f.getName())) {
                penanda.add(f);
            }
        }
        if (penanda.isEmpty()) {
            return;
        }
        String basis;
        try {
            basis = akar.getCanonicalPath();
        } catch (Exception e) {
            return;
        }
        // Audit 3265: akar sendiri symlink ke luar induk (basis =
        // target luar) membuat penjaga rekursif lolos untuk seluruh
        // sub-pohon luar - sapuan ditolak (fail-closed), penanda
        // dibiarkan agar Start berikut mencoba lagi.
        try {
            File induk = akar.getParentFile();
            if (induk == null
                    || !basis.startsWith(induk.getCanonicalPath()
                            + File.separator)) {
                catatLog("[app] Sapuan .bak ditolak - akar pohon"
                        + " symlink ke luar folder data.");
                return;
            }
        } catch (Exception e) {
            return;
        }
        // Audit 3134: penanda hanya dihapus bila sapuan
        // sukses penuh - bila ada .bak yang gagal
        // dipulihkan, penanda dibiarkan agar Start berikut
        // mencoba lagi; .bak yatim permanen tertutup.
        boolean sukses = pulihkanBakPohon(akar, basis,
                new java.util.HashSet<String>());
        if (sukses) {
            for (File f : penanda) {
                try {
                    f.delete();
                } catch (Exception ignored) {
                }
            }
        } else {
            catatLog("[app] Sapuan .bak belum tuntas - penanda"
                    + " dibiarkan agar Start berikut mencoba lagi.");
        }
    }

    static boolean pulihkanBakPohon(File dir, String basis,
                                 java.util.Set<String> sudah) {
        if (dir == null || basis == null || sudah == null) {
            return true;
        }
        String kanon;
        try {
            kanon = dir.getCanonicalPath();
        } catch (Exception e) {
            // Audit 3177: kanon gagal = sapuan tak tuntas,
            // bukan sukses - penanda dibiarkan agar Start
            // berikut mencoba lagi.
            return false;
        }
        if (!kanon.equals(basis)
                && !kanon.startsWith(basis + File.separator)) {
            // Audit 3177: kanon di luar basis (symlink keluar)
            // = sub-pohon tak disapu, bukan sukses.
            return false;
        }
        if (!sudah.add(kanon)) {
            return true;
        }
        boolean sukses = pulihkanBakDiFolder(dir, namaAsal -> true) == 0;
        File[] isi = dir.listFiles();
        if (isi == null) {
            return false;
        }
        for (File a : isi) {
            if (a.isDirectory()) {
                if (!pulihkanBakPohon(a, basis, sudah)) {
                    sukses = false;
                }
            }
        }
        return sukses;
    }

    static boolean bakNamaSah(String namaAsal, String[] namaSah) {
        if (namaAsal == null || namaSah == null) {
            return false;
        }
        for (String sah : namaSah) {
            if (sah.equals(namaAsal)) {
                return true;
            }
        }
        return false;
    }

    interface PenilaiNamaBak {
        boolean sah(String namaAsal);
    }

    private static void pulihkanBakDiFolder(File folder, String[] namaSah) {
        pulihkanBakDiFolder(folder, namaAsal -> bakNamaSah(namaAsal, namaSah));
    }

    private static int pulihkanBakDiFolder(File folder, PenilaiNamaBak penilai) {
        File[] isi;
        try {
            isi = folder.listFiles();
        } catch (Exception e) {
            return 1;
        }
        if (isi == null) {
            return 1;
        }
        int gagal = 0;
        for (File bak : isi) {
            try {
                String nama = bak.getName();
                if (!bak.isFile() || !nama.endsWith(".bak")) {
                    continue;
                }
                String namaAsal = nama.substring(0, nama.length() - 4);
                if (!penilai.sah(namaAsal)) {
                    continue;
                }
                File asal = new File(folder, namaAsal);
                if (asal.exists()) {
                    if (bak.delete()) {
                        catatLog("[app] Berkas .bak sisa swap dihapus: " + nama);
                    } else {
                        // Audit 3134: hapus gagal dicatat dan
                        // dihitung - penanda sapuan dibiarkan.
                        catatLog("[app] Berkas .bak gagal dihapus: " + nama);
                        gagal++;
                    }
                } else if (bak.renameTo(asal)) {
                    catatLog("[app] Berkas .bak dipulihkan (swap terpotong): "
                            + asal.getName());
                } else {
                    // Audit 3134: rename gagal dicatat dan
                    // dihitung - dulu tak ada cabang else di sini.
                    catatLog("[app] Berkas .bak gagal dipulihkan: " + nama);
                    gagal++;
                }
            } catch (Exception e) {
                catatLog("[app] Berkas .bak gagal diproses: " + bak.getName());
                gagal++;
            }
        }
        return gagal;
    }

    private static boolean alive(Process p) {
        if (p == null) {
            return false;
        }
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    public static void clearLog() {
        synchronized (logBuffer) {
            logBuffer.setLength(0);
            logVer++;
            generasiLog++;
        }

        synchronized (LOG_FILE_LOCK) {
            logFileBuf.setLength(0);
            File f = logFile;
            if (f != null) {
                f.delete();

                File lama = f.getParentFile() == null ? null
                        : new File(f.getParentFile(), f.getName() + ".1");
                if (lama != null) {
                    lama.delete();
                }
            }
        }
    }

    public static long uptimeMs() {
        if (!running) {
            return 0;
        }
        long t = lastStartElapsed;
        return t == 0 ? 0 : Math.max(0, SystemClock.elapsedRealtime() - t);
    }

    static final class HasilPing {
        final boolean sehat;
        final int aliveCode;
        final int configCode;
        final String rincian;
        HasilPing(boolean sehat, int aliveCode, int configCode, String rincian) {
            this.sehat = sehat;
            this.aliveCode = aliveCode;
            this.configCode = configCode;
            this.rincian = rincian;
        }
    }

    static boolean sehatDariKode(int aliveCode, int configCode) {
        return aliveCode == 200 || configCode == 200;
    }

    // Audit 1698: kebijakan penghitung health per tick.
    // mode 0 = sehat penuh, 1 = config-saja (DB rusak),
    // 2 = tak merespon. Kembalian {healthFails, healthTcpLolos,
    // configSajaBeruntun} SESUDAH pembukuan tick ini, di luar
    // kenaikan healthFail sendiri. Inti perbaikannya: mode
    // tak-sehat TIDAK menolkan penghitung mode tak-sehat lain
    // - dulu dua mode berselang-seling saling menghapus
    // sehingga kedua ambang restart tak pernah tercapai pada
    // server yang tak pernah sehat. Hanya sehat penuh yang
    // menolkan semuanya.
    static int[] perbaruiPenghitungHealth(int mode, int gagal,
            int tcp, int config) {
        if (mode == 0) {
            return new int[]{0, 0, 0};
        }
        if (mode == 1) {
            return new int[]{gagal, tcp, config + 1};
        }
        return new int[]{gagal, tcp, config};
    }

    static boolean aliveRusakTapiConfigSehat(int aliveCode, int configCode) {
        return aliveCode >= 500 && aliveCode < 600 && configCode == 200;
    }

    static HasilPing pingRinci(Context ctx) {
        String port;
        try {
            if (!runningPort.isEmpty()) {
                port = runningPort;
            } else {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                port = effectivePort(sp);
            }
        } catch (Exception e) {
            return new HasilPing(false, -1, -1, "baca prefs gagal");
        }

        String p = port == null ? "" : port;

        try {
            int pn = Integer.parseInt(p);
            if (!tcpTersambung(pn)) {
                return new HasilPing(false, -1, -1, "port tertutup");
            }
        } catch (Exception ignored) {
        }
        HasilCoba alive = cobaKode(ctx, p, "/alive");
        HasilCoba config;

        if (alive.kode != 200 && alive.kode != -1) {
            config = cobaKode(ctx, p, "/api/config");
        } else {
            config = new HasilCoba(-2, "");
        }
        boolean sehat = sehatDariKode(alive.kode, config.kode);
        String rincian;
        if (sehat) {
            rincian = alive.kode == 200 ? "alive 200" : "config 200 (alive " + ringkasKode(alive.kode, alive.galat) + ")";
        } else {
            rincian = "alive " + ringkasKode(alive.kode, alive.galat)
                    + ", config " + ringkasKode(config.kode, config.galat);
        }
        return new HasilPing(sehat, alive.kode, config.kode, rincian);
    }

    private static final javax.net.ssl.HostnameVerifier VERIF_LOOPBACK =
            (host, session) -> "127.0.0.1".equals(host)
                    || "localhost".equalsIgnoreCase(host);

    static final class HasilCoba {
        final int kode;
        final String galat;
        HasilCoba(int kode, String galat) {
            this.kode = kode;
            this.galat = galat == null ? "" : galat;
        }
    }

    private static HasilCoba cobaKode(Context ctx, String port, String path) {
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) new URL(
                    "https://127.0.0.1:" + port + path).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setSSLSocketFactory(loopbackSslFactory(ctx));
            c.setHostnameVerifier(VERIF_LOOPBACK);
            return new HasilCoba(c.getResponseCode(), "");
        } catch (Exception e) {
            String m = e.getClass().getSimpleName();
            String msg = e.getMessage();
            msg = potongPesanGalat(msg == null ? "" : msg, 80);
            String galat = msg == null || msg.isEmpty() ? m : m + ": " + msg;
            return new HasilCoba(-1, galat);
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    static String ringkasKode(int code, String err) {
        if (code > 0) {
            return String.valueOf(code);
        }
        if (code == -2) {
            return "dilewati";
        }
        return err == null || err.isEmpty() ? "tak tersambung" : "tak tersambung (" + err + ")";
    }

    static boolean tcpTersambung(int portNum) {
        if (portNum < 1 || portNum > 65535) {
            return false;
        }
        java.net.Socket s = null;
        try {
            s = new java.net.Socket();
            s.connect(new InetSocketAddress("127.0.0.1", portNum), 3000);
            return true;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    int portLoopback() {
        try {
            String p = !runningPort.isEmpty() ? runningPort
                    : effectivePort(getSharedPreferences(PREFS, MODE_PRIVATE));

            if (!portTampakAngka(p)) {
                return -1;
            }
            return Integer.parseInt(p);
        } catch (Exception e) {
            return -1;
        }
    }

    public static final long ANGGARAN_STOP_MIN_MS = 15000;

    public static boolean stopAndWait(Context context, long timeoutMs) {

        try {
            android.os.Looper ui = android.os.Looper.getMainLooper();
            if (ui != null && android.os.Looper.myLooper() == ui) {
                catatLog("[server] stopAndWait di UI thread, batal");
                return false;
            }
        } catch (Exception ignored) {
        }

        if (!isProcessAlive() && !starting.get()) {
            return true;
        }
        stop(context);

        // Audit 2795: timeout pemanggil adalah sumber
        // kebenaran - lantai minimum 15 dtk di sini dulu
        // logika mati (kedua pemanggil memang mengoper
        // ANGGARAN_STOP_MIN_MS) yang membingungkan pembaca.
        long deadline = SystemClock.elapsedRealtime()
                + Math.max(0, timeoutMs);
        while (SystemClock.elapsedRealtime() < deadline
                && (isProcessAlive() || starting.get())) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !isProcessAlive() && !starting.get();
    }

    // Audit 3420: keputusan "enqueue gagal -> jalankan sebaris +
    // catat penanda" diekstrak jadi helper statis supaya terkunci
    // tes JVM - catatLog aman di JVM (logFile == null -> tulis
    // berkas dilewati, logBuffer StringBuilder polos). Mengembalikan
    // true bila sapuan jalan sebaris (antrean menolak), false bila
    // antrean menerima (sapuan jalan di latar). Wiring onCreate
    // sendiri tetap terikat #3067 (butuh Context/Service).
    static boolean sapuanPlainJatuhSebaris(boolean antreanDiterima,
            Runnable sapuSisaPlain) {
        if (antreanDiterima) {
            return false;
        }
        catatLog("[app] Antrean latar penuh - sapuan plaintext"
                + " jalan sebaris.");
        try {
            sapuSisaPlain.run();
        } catch (Exception ignored) {
        }
        return true;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        hancur = false;
        try {
            TgBackup.healkanStringPrefs(this);
            migrasiPortSekali(getSharedPreferences(PREFS, MODE_PRIVATE));
            // Audit 2821: sapu sisa plaintext dekripsi dari
            // operasi yang mati di tengah jalan - dulu hanya
            // disapu saat operasi backup/restore berikutnya,
            // bisa berminggu-minggu tertinggal di cache.
            final java.io.File cacheSapu = getCacheDir();
            final Runnable sapuSisaPlain = () -> {
                TgBackup.sapuTmpPlainBasi(cacheSapu);
                TgBackup.sapuZipPlainCacheBasi(cacheSapu);
                // Audit 2882: snapshot plaintext vwsnap-*
                // yatim ikut disapu saat mulai (berpenjaga
                // umur) - dulu hanya saat backup berikutnya.
                TgBackup.sapuSnapshotBasiUmur(cacheSapu,
                        TgBackup.UMUR_DEC_TMP_MS,
                        System.currentTimeMillis());
                // Audit 2832: plaintext ekspor config yatim
                // ikut disapu di start - dulu hanya Settings
                // yang menyapunya.
                SettingsActivity.sapuExportPlainCacheStatis(cacheSapu);
            };
            // Audit 3268: antrean BG_RINGAN penuh tak boleh menelan
            // sapuan diam-diam - jatuh sebaris seperti jawabCallback
            // (Audit 3186), dengan baris log penanda.
            // Audit 3420: keputusan jatuh-sebaris kini lewat seam
            // sapuanPlainJatuhSebaris (terkunci tes JVM).
            sapuanPlainJatuhSebaris(Util.jalankanBg(sapuSisaPlain),
                    sapuSisaPlain);
            // Audit 2783: daftarkan nilai rahasia tersimpan agar
            // penyamaran log berbasis nilai aktif di proses ini.
            LogActivity.catatNilaiRahasiaDariPrefs(
                    getSharedPreferences(PREFS, MODE_PRIVATE));
            // Audit 3052: pemulihan clipboard basi ikut
            // dijalankan dari sini - dulu hanya dari
            // onCreate tiga activity, jadi di STB headless
            // yang UI-nya tak pernah dibuka, rahasia yang
            // disalin bisa tinggal di clipboard tanpa batas
            // sesudah proses mati (penjadwal aslinya
            // Handler dalam memori).
            LogActivity.bersihkanClipBasiJikaAda(this);
        } catch (Exception ignored) {
            catatLog("[app] Penyiapan prefs awal service gagal: " + ignored);
        }
        createChannel();

        try {
            final android.content.Context appPin = getApplicationContext();
            Util.jalankanPin(() -> PinGate.kuatkanHashDini(appPin));
        } catch (Exception ignored) {
        }

        try {
            if (running && autoRestart && healthActive) {

                try {
                    startForegroundCompat();
                } catch (Exception ignoredFg) {
                }
                if (isProcessAlive()) {
                    jagaWakeLock();
                    batalUtama(healthTick);
                    posUtama(healthTick, HEALTH_FAST_INTERVAL_MS);
                } else if (running) {
                    scheduleRestart();
                    batalUtama(healthTick);
                    posUtama(healthTick, HEALTH_FAST_INTERVAL_MS);
                }
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startIdTerakhir = startId;
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {

            try {
                startForegroundCompat();
            } catch (Exception ignoredFg) {
            }
            autoRestart = false;
            healthActive = false;
            simpanNiatJalan(false);
            // Audit 3566: cermin stop() untuk jalur intent
            // langsung - trampolin menanti dibatalkan.
            TgBackup.batalkanTrampolin(this);
            batalUtama(healthTick);
            batalUtama(restartTunda);
            batalUtama(startTunda);
            batalStart = true;
            startTertundaData.set(0);
            startTertundaJam.set(0);

            nomorStop.incrementAndGet();

            mulaiSetelahProsesMati.set(false);

            startSusulanDiminta = false;
            stopServer();

            final int stopId = startId;

            boolean masuk = Util.jalankanLama(() -> {
                try {
                    long tenggat = SystemClock.elapsedRealtime() + 9000;
                    while (SystemClock.elapsedRealtime() < tenggat && isProcessAlive()) {
                        try {
                            Thread.sleep(500);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                } catch (Exception ignored) {
                } finally {

                    if (!niatJalanTersimpan()
                            && cekUpdateSedangBerjalan()) {
                        // Audit 3725: Stop tak membunuh
                        // cek yang sedang jalan; stopSelf
                        // ditunda ke callback cek selesai.
                        stopIdTertundaCek.set(stopId);
                        appendLog("[app] Stop: service"
                                + " berhenti sesudah cek"
                                + " update selesai.");
                    } else if (!niatJalanTersimpan()) {
                        turunkanForeground(true);
                        try {
                            stopSelf(stopId);
                        } catch (Exception ignored) {
                        }
                    }
                }
            });
            if (!masuk) {

                Util.postTunda(() -> {
                    if (niatJalanTersimpan()) {
                        return;
                    }
                    if (cekUpdateSedangBerjalan()) {
                        stopIdTertundaCek.set(stopId);
                        return;
                    }
                    turunkanForeground(true);
                    try {
                        stopSelf(stopId);
                    } catch (Exception ignored) {
                    }
                }, 3000);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_RESTART.equals(action)) {
            autoRestart = true;
            startForegroundCompat();
            long nomorRestartAwal = nomorStopSaatRestartDiminta.getAndSet(-1);
            final long nomorStopRestartAwal = nomorRestartAwal >= 0
                    ? nomorRestartAwal : nomorStop.get();

            boolean masuk = Util.jalankanLama(() -> {
                appendLog("[app] Restart server diminta.");

                if (restartDilewati(starting.get(), running, alive(process))) {
                    ipRestartDiminta = "";
                    // Audit 3483: cermin penanda IP - restart
                    // yang dilewati tak boleh meninggalkan
                    // penanda token, kalau tidak gerbang
                    // restartTokenBolehDiminta menolak semua
                    // tick berikut dan token lama tak pernah mati.
                    tokenRestartDiminta = "";
                    if (starting.get()) {
                        appendLog("[app] Restart dilewati: persiapan start"
                                + " sedang berjalan; penanda restart dibersihkan"
                                + " agar pemantau kesehatan meminta lagi.");
                        // Audit 2988: dulu hanya log - pengirim
                        // /restart menunggu tanpa kabar.
                        TgBackup.sendMessage(this, "Restart dilewati: "
                                + "persiapan start sedang berjalan.");
                    } else {
                        appendLog("[app] Restart dilewati: server tidak berjalan.");
                        TgBackup.sendMessage(this, "Restart dilewati: "
                                + "server tidak berjalan.");
                        turunkanForegroundBilaTakDiminta(startId);
                    }
                    return;
                }

                final Process p;
                synchronized (KUNCI_PROSET) {
                    p = process;
                    if (p != null) {
                        tandaiStopDisengaja(p);
                        running = false;
                    }
                }
                if (p != null) {
                    releaseWakeLock();
                    try {
                        matikanProsesTegas(p, 5000);
                    } finally {
                        lepasProses(p, null);
                        hapusTandaStop(p);
                    }
                }

                final android.content.Context appCtx = getApplicationContext();
                try {
                    android.os.Looper ui = android.os.Looper.getMainLooper();
                    if (ui == null) {
                        if (restartMasihBerlaku(autoRestart,
                                nomorStopRestartAwal, nomorStop.get())) {
                            ServerService.start(appCtx);
                        }
                    } else {

                        Util.postUtama(() -> {
                            if (restartMasihBerlaku(autoRestart,
                                    nomorStopRestartAwal, nomorStop.get())) {
                                ServerService.start(appCtx);
                            }
                        });
                    }
                } catch (Exception ignored) {
                    try {
                        if (restartMasihBerlaku(autoRestart,
                                nomorStopRestartAwal, nomorStop.get())) {
                            ServerService.start(appCtx);
                        }
                    } catch (Exception ignored2) {
                    }
                }
            });
            if (!masuk) {
                ipRestartDiminta = "";
                // Audit 3483: antrean penuh = restart tak
                // pernah jalan - penanda token wajib ikut
                // dibersihkan agar tick berikut meminta lagi.
                tokenRestartDiminta = "";
                appendLog("[app] Restart gagal: antrean tugas penuh - coba lagi sebentar.");
                TgBackup.sendMessage(this,
                        "Restart gagal: tugas lain sedang berjalan. Coba lagi sebentar.");
                if (!starting.get()) {
                    turunkanForegroundBilaTakDiminta(startId);
                }
            }
            return START_NOT_STICKY;
        }
        if (ACTION_TG_BACKUP.equals(action)) {
            startForegroundCompat();

            boolean masuk = Util.jalankanLama(() -> {
                try {
                    SharedPreferences cek = getSharedPreferences(PREFS, MODE_PRIVATE);
                    if (!TgBackup.amanBoolean(cek, TgBackup.KEY_TG_AUTO, false)) {

                        appendLog("[tg] Backup terjadwal dilewati: auto-backup sudah dimatikan.");
                        return;
                    }
                    long last = TgBackup.stempelEfektif(
                            TgBackup.amanLong(cek, TgBackup.KEY_TG_LAST, 0),
                            TgBackup.amanString(cek, TgBackup.KEY_TG_LAST_BOT_ID, null),
                            TgBot.idBotDariToken(TgBackup.amanString(
                                    cek, TgBackup.KEY_TG_TOKEN, "")));
                    if (last > 0 && !TgBackup.sudahGantiHari(last, System.currentTimeMillis())) {
                        appendLog("[tg] Backup hari ini sudah ada - terjadwal dilewati.");
                    } else if (!TgBackup.bolehBackupOtomatis(
                            TgBackup.amanString(cek, TgBackup.KEY_TG_PASS, ""))) {
                        String tolak = TgBackup.pesanTolakPlainOtomatis();
                        appendLog("[tg] " + tolak);
                        TgBackup.sendMessage(this, "Backup otomatis GAGAL: " + tolak);
                    } else {

                        if (TgBackup.tundaBilaBootBaru(this, "backup terjadwal")) {
                            return;
                        }

                        String msg = TgBackup.backupOtomatis(this);
                        appendLog("[tg] " + msg);
                        TgBackup.sendMessage(this, "Backup otomatis: " + msg);
                    }
                } catch (Exception e) {
                    String ramah = TgBackup.pesanGalatBackup(e);
                    // Audit 1029: Throwable mentah tak lagi dicatat
                    // apa adanya — lewatkan redaksi yang sama.
                    appendLog("[tg] " + ramah + " ("
                            + TgBackup.redaksiDetailGalat(
                                    String.valueOf(e)) + ")");
                    TgBackup.sendMessage(this, "Backup otomatis GAGAL: " + ramah);
                    // Audit 2974: gagal di tengah jalan juga
                    // tertunda - bukan hanya gagal start.
                    TgBackup.tandaiBackupTertunda(this);
                } finally {
                    selesaikanBackupTerjadwal(startId);
                }
            });
            if (!masuk) {

                appendLog("[tg] Backup terjadwal digeser: antrean tugas penuh"
                        + " - jadwal berikutnya tetap dipasang.");
                // Audit 2974: kegagalan di dalam service
                // juga menandai tertunda agar susulan
                // saat aplikasi dibuka terpicu.
                TgBackup.tandaiBackupTertunda(this);
                selesaikanBackupTerjadwal(startId);
            }
            return START_NOT_STICKY;
        }

        if (intent == null) {
            if (!niatJalanTersimpan()) {
                return START_NOT_STICKY;
            }
            autoRestart = true;
            batalStart = false;
            startTertundaData.set(0);
            startTertundaJam.set(0);
            healthActive = true;
            startForegroundCompat();
            mulaiSetelahProsesMati.set(false);
            if (process == null || !alive(process)) {
                startServerAsync();
            } else if (isStopDisengaja(process)) {

                mulaiSetelahProsesMati.set(true);
            }
            batalUtama(healthTick);
            posUtama(healthTick, HEALTH_FAST_INTERVAL_MS);
            return START_STICKY;
        }

        if (ACTION_CEK_UPDATE.equals(action)) {
            // Audit 3588: unduhan cek bermenit-menit di
            // service foreground + wakelock berbatas, bukan
            // PendingResult broadcast (risiko ANR OEM).
            startForegroundCompat();
            final android.os.PowerManager.WakeLock wl;
            android.os.PowerManager.WakeLock ambil = null;
            try {
                android.os.PowerManager pm =
                        (android.os.PowerManager) getSystemService(
                                Context.POWER_SERVICE);
                if (pm != null) {
                    ambil = pm.newWakeLock(
                            android.os.PowerManager.PARTIAL_WAKE_LOCK,
                            "vaultwarden:cek-update");
                    ambil.acquire(AutoUpdate.BATAS_WAKELOCK_CEK_MS);
                }
            } catch (Exception ignored) {
            }
            wl = ambil;
            cekUpdateBerjalan.incrementAndGet();
            cekUpdateIdTerakhir.set(startId);
            AutoUpdate.cekBerkala(this, () -> {
                try {
                    if (wl != null && wl.isHeld()) {
                        wl.release();
                    }
                } catch (Exception ignored) {
                }
                int sisa = cekUpdateBerjalan.decrementAndGet();
                if (sisa > 0) {
                    // Audit 3725: cek lain masih berjalan
                    // (callback ini cek yang dilewati
                    // KUNCI_CEK) - foreground/service tak
                    // disentuh.
                    return;
                }
                cekUpdateBerjalan.set(0);
                int stopTertunda = stopIdTertundaCek.getAndSet(0);
                if (stopTertunda > 0 && !niatJalanTersimpan()) {
                    turunkanForeground(true);
                    try {
                        stopSelf(Math.max(stopTertunda,
                                cekUpdateIdTerakhir.get()));
                    } catch (Exception ignored) {
                    }
                } else if (bolehStopSelfSesudahCek(running,
                        starting.get(), sisa)) {
                    int cekId = cekUpdateIdTerakhir.get();
                    stopSelf(cekId);
                }
            });
            return START_NOT_STICKY;
        }

        if (!ACTION_START.equals(action)) {
            return START_NOT_STICKY;
        }
        autoRestart = true;
        batalStart = false;
        stopIdTertundaCek.set(0);
        startTertundaData.set(0);
        startTertundaJam.set(0);
        startTertundaAntre.set(0);
        healthActive = true;
        simpanNiatJalan(true);

        lupakanRiwayatRestart();
        startForegroundCompat();
        mulaiSetelahProsesMati.set(false);
        if (process == null || !alive(process)) {
            startServerAsync();
        } else if (isStopDisengaja(process)) {

            mulaiSetelahProsesMati.set(true);
        } else {
            // Audit 3448: Start pada proses hidup dulu
            // no-op untuk prosesnya - token admin baru
            // yang tersimpan (jeda/impor) tak diterapkan.
            // Sambungkan ke penegakan Batch 1: token
            // berubah -> minta restart, supaya Start yang
            // paling intuitif itu sungguh mematikan
            // token lama. Proses yang sedang dimatikan
            // sengaja (cabang di atas) tak disentuh.
            try {
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                String sidikPrefs = sidikTokenAdmin(
                        TgBackup.amanString(sp, KEY_ADMIN_TOKEN, ""));
                if (startPerluRestartToken(true, sidikPrefs, runningAdminToken)) {
                    mintaRestartTokenBilaBerubah(getApplicationContext(), sidikPrefs,
                            runningAdminToken, true);
                }
            } catch (Exception ignored) {
            }
        }
        batalUtama(healthTick);
        posUtama(healthTick, HEALTH_FAST_INTERVAL_MS);

        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @SuppressLint("ApplySharedPref")
    private void simpanNiatJalan(boolean jalan) {
        try {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_SERVER_DIMINTA, jalan).commit();
        } catch (Exception ignored) {
            catatLog("[app] Gagal menyimpan niat jalan server: " + ignored);
        }
    }

    private boolean niatJalanTersimpan() {
        try {
            return getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(KEY_SERVER_DIMINTA, false);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean restartDilewati(boolean starting, boolean running,
            boolean prosesHidup) {
        return starting || (!running && !prosesHidup);
    }

    private void turunkanForegroundBilaTakDiminta(int startId) {
        if (niatJalanTersimpan() || cekUpdateSedangBerjalan()) {
            // Audit 3725: cek berjalan menahan foreground.
            return;
        }
        turunkanForeground(true);
        try {
            stopSelf(startId);
        } catch (Exception ignored) {
        }
    }

    private void selesaikanBackupTerjadwal(int startId) {

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean autoAktif = TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false);
        TgBackup.schedule(this, autoAktif);
        boolean serverJalan = process != null && alive(process);

        boolean mulai = starting.get();
        if (!serverJalan && !mulai && cekUpdateSedangBerjalan()) {
            stopIdTertundaCek.set(startId);
            if (cekUpdateSedangBerjalan()) {
                return;
            }
            stopIdTertundaCek.set(0);
        }
        if (!serverJalan && !mulai && !autoAktif) {
            turunkanForeground(true);
            stopSelf(startId);
        } else if (!serverJalan && !mulai) {

            try {
                stopSelf(startId);
            } catch (Exception ignored) {
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void startForegroundCompat() {

        startForeground(NOTIF_ID, bangunNotifikasi());
        notifForeground = true;
    }

    @SuppressWarnings("deprecation")
    private Notification bangunNotifikasi() {
        Intent open = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        boolean jalan = running || alive(process);
        return b.setContentTitle("Vaultwarden Host")
                .setContentText(teksNotifikasi(jalan, portTampil(), statusLine,
                        getString(R.string.notif_server_aktif),
                        getString(R.string.notif_tugas_latar)))
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(pi)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
    }

    // Audit 975: templat teks berasal dari resource pemanggil agar
    // notifikasi mengikuti locale perangkat; fungsi ini tetap murni
    // dan teruji JVM dengan templat yang diteruskan.
    static String teksNotifikasi(boolean jalan, String port, String status,
            String templatAktif, String teksLatar) {
        if (jalan) {
            return templatAktif.replace("%1$s",
                    port == null || port.isEmpty() ? "?" : port);
        }
        String s = status == null ? "" : status.trim();
        int baris = s.indexOf('\n');
        if (baris >= 0) {
            s = s.substring(0, baris).trim();
        }
        if (s.isEmpty()) {
            return teksLatar;
        }
        // Audit 3179: potong lewat potongPesanGalat agar
        // pasangan surrogate di batas 77 tak terbelah
        // (pola Audit 778 - situs ini satu-satunya
        // pemotong di berkas ini yang ketinggalan).
        return s.length() > 80 ? potongPesanGalat(s, 77) + "..." : s;
    }

    private void perbaruiNotifikasi() {
        if (!notifForeground) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, bangunNotifikasi());
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void turunkanForeground(boolean hapus) {
        notifForeground = false;
        try {
            stopForeground(hapus);
        } catch (Exception ignored) {
        }
    }

    public static boolean dataDirAman(String d) {
        if (d == null) {
            return false;
        }
        String t = d.trim();
        if (t.isEmpty() || !t.startsWith("/")) {
            return false;
        }
        if (t.contains("\"") || t.contains("\n") || t.contains("\r") || t.contains("\0")) {
            return false;
        }

        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 0x20 || c == 0x7F || c == 0xFEFF
                    || (c >= 0x200B && c <= 0x200F)
                    || (c >= 0x202A && c <= 0x202E)
                    || (c >= 0x2066 && c <= 0x2069)) {
                return false;
            }
        }

        if (t.contains("//") || t.contains("\\")) {
            return false;
        }

        if (t.contains(",") || t.contains("{") || t.contains("}")) {
            return false;
        }

        if (t.length() > 512) {
            return false;
        }

        int segmenIsiAwal = 0;
        int pos = 0;
        int batasT = t.length();
        while (pos <= batasT) {
            int miring = t.indexOf('/', pos);
            if (miring < 0) {
                miring = batasT;
            }
            int panjangSeg = miring - pos;
            if (panjangSeg == 1 && t.charAt(pos) == '.') {
                return false;
            }
            if (panjangSeg == 2 && t.charAt(pos) == '.'
                    && t.charAt(pos + 1) == '.') {
                return false;
            }
            if (panjangSeg > 0) {

                int byteSeg = 0;
                int k = pos;
                while (k < miring) {
                    char c = t.charAt(k);
                    if (c < 0x80) {
                        byteSeg += 1;
                        k++;
                    } else if (c < 0x800) {
                        byteSeg += 2;
                        k++;
                    } else if (Character.isHighSurrogate(c) && k + 1 < miring
                            && Character.isLowSurrogate(t.charAt(k + 1))) {
                        byteSeg += 4;
                        k += 2;
                    } else {
                        byteSeg += 3;
                        k++;
                    }
                    if (byteSeg > 255) {
                        return false;
                    }
                }
                segmenIsiAwal++;
            }
            pos = miring + 1;
        }

        String n = t;
        while (n.length() > 1 && n.endsWith("/")) {
            n = n.substring(0, n.length() - 1);
        }
        if (n.equals("/") || n.equals("/system") || n.equals("/data") || n.equals("/vendor")
                || n.equals("/proc") || n.equals("/sys") || n.equals("/dev")) {
            return false;
        }

        if (n.startsWith("/system/") || n.startsWith("/vendor/")
                || n.startsWith("/proc/") || n.startsWith("/sys/")
                || n.startsWith("/dev/")) {
            return false;
        }
        if (n.equals("/data") || n.startsWith("/data/")) {
            String pkg = "com.tasirin.vaultwardenhost";
            boolean sendiri = n.equals("/data/data/" + pkg)
                    || n.startsWith("/data/data/" + pkg + "/");
            if (!sendiri && n.startsWith("/data/user/")) {
                String sisa = n.substring("/data/user/".length());
                int slash = sisa.indexOf('/');
                if (slash < 0) {
                    sendiri = sisa.equals(pkg);
                } else {
                    String seg0 = sisa.substring(0, slash);
                    String rest = sisa.substring(slash + 1);
                    if (seg0.equals(pkg)) {
                        sendiri = true;
                    } else if (Util.semuaDigit(seg0)) {
                        sendiri = rest.equals(pkg) || rest.startsWith(pkg + "/");
                    }
                }
            }
            if (!sendiri) {
                return false;
            }
        }

        if (n.equals("/mnt/media_rw") || n.startsWith("/mnt/media_rw/")
                || n.equals("/mnt/runtime") || n.startsWith("/mnt/runtime/")
                || n.equals("/mnt/runtime_default") || n.startsWith("/mnt/runtime_default/")
                || n.equals("/storage/self") || n.startsWith("/storage/self/")) {
            return false;
        }

        if (n.equals("/sdcard") || n.equals("/storage/emulated")
                || n.equals("/storage/emulated/0") || n.equals("/storage/self")
                || n.equals("/storage/sdcard0") || n.equals("/mnt/sdcard")
                || n.equals("/mnt/media_rw") || n.equals("/mnt/runtime")) {
            return false;
        }

        return segmenIsiAwal >= 2;
    }

    public static String amankanDataDir(String d) {
        return dataDirAman(d) ? d.trim() : dataDirBawaanSegar();
    }

    static boolean dataDirKanonisAman(String d) {
        if (d == null) {
            return false;
        }
        try {
            return dataDirAman(new File(d.trim()).getCanonicalPath());
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3364: kanonik saat ini wajib SAMA dengan kanonik
    // yang dicatat siapkanFolderData - dataDirKanonisAman saja
    // hanya memvalidasi kanonik BARU, jadi folder yang diganti
    // symlink ke target lain yang juga aman (selama kunci data
    // dilepas di pilihBiner) lolos cek ulang di jalankanProses.
    // Kanonik tercatat sudah bentuk kanonik, jadi ketidaksamaan
    // berarti folder berpindah target - tolak fail-closed.
    static boolean dataDirKanonikTetap(String tercatat) {
        if (tercatat == null) {
            return false;
        }
        try {
            String kanonBaru = new File(tercatat.trim()).getCanonicalPath();
            return kanonBaru.equals(tercatat) && dataDirAman(kanonBaru);
        } catch (Exception e) {
            return false;
        }
    }

    public static String effectivePort(SharedPreferences sp) {

        String p = null;
        try {
            p = sp == null ? null : TgBackup.amanString(sp, KEY_PORT, DEFAULT_PORT);
        } catch (Exception ignored) {
        }
        return normalisasiPort(p);
    }

    static String normalisasiPort(String p) {
        String t = p == null ? "" : p.trim();

        if (!portTampakAngka(t)) {
            return DEFAULT_PORT;
        }
        try {
            int n = Integer.parseInt(t);
            if (n >= 1024 && n <= 65535) {
                return String.valueOf(n);
            }
        } catch (Exception ignored) {
        }
        return DEFAULT_PORT;
    }

    // Audit 3335: port prefs saat ini sebagai angka -
    // effectivePort sudah menormalisasi (angka valid atau
    // DEFAULT_PORT), jadi parse aman; tangkapan hanya
    // jaga-jaga bila DEFAULT_PORT berubah.
    static int portPrefsInt(SharedPreferences sp) {
        try {
            return Integer.parseInt(effectivePort(sp));
        } catch (Exception ignored) {
            return Integer.parseInt(DEFAULT_PORT);
        }
    }

    // Audit 3335: start batal bila port prefs saat ini
    // berbeda dari port yang dicek, atau port saat ini
    // sibuk - cek pertama tak lagi menjamin port yang
    // akan dipakai ServerService.start.
    static boolean portUlangPerluBatal(int portCek, int portSaatIni, boolean sibukUlang) {
        return portSaatIni != portCek || sibukUlang;
    }

    // Audit 3366: vonis cek ulang port tepat sebelum pb.start()
    // di jalankanProses - port prefs saat ini dibanding port
    // yang dicek di siapkanProsesDanPort, plus sibuk tidaknya
    // port saat ini; pemakai pertama helper #3335 di berkas
    // ini (sebelumnya hanya MainActivity/SettingsActivity).
    static boolean portStartPerluBatal(int portCek, int portSaatIni, boolean sibukUlang) {
        return portUlangPerluBatal(portCek, portSaatIni, sibukUlang);
    }

    static boolean portTampakAngka(String t) {
        if (t == null || t.isEmpty() || t.length() > 6) {
            return false;
        }
        int i = 0;
        if (t.charAt(0) == '+' || t.charAt(0) == '-') {
            i = 1;
        }
        if (i >= t.length()) {
            return false;
        }
        for (; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static String kutipRocket(String path) {
        if (path == null) {
            return "";
        }
        return path.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public static final String KEY_PORT_MIGRATED = "port_migrated_8088";

    static boolean perluMigrasiPort(String tersimpan, boolean sudahMigrasi) {
        return !sudahMigrasi && "8080".equals(tersimpan == null ? null : tersimpan.trim());
    }

    public static void migrasiPortSekali(SharedPreferences sp) {
        if (sp == null) {
            return;
        }
        try {
            if (perluMigrasiPort(TgBackup.amanString(sp, KEY_PORT, DEFAULT_PORT),
                    TgBackup.amanBoolean(sp, KEY_PORT_MIGRATED, false))) {
                sp.edit().putString(KEY_PORT, DEFAULT_PORT).apply();
            }
            sp.edit().putBoolean(KEY_PORT_MIGRATED, true).apply();
        } catch (Exception ignored) {
            catatLog("[app] Migrasi port gagal: " + ignored);
        }
    }

    private String currentPort() {
        return effectivePort(getSharedPreferences(PREFS, MODE_PRIVATE));
    }

    private String portTampil() {
        if (!runningPort.isEmpty()) {
            return runningPort;
        }
        return currentPort();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.notif_channel_server),
                    NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void startServerAsync() {
        final int idAwal = startIdTerakhir;
        if (!starting.compareAndSet(false, true)) {

            startSusulanDiminta = true;
            appendLog("[app] Start masih berjalan (unduh binary?), dijalankan setelahnya.");
            return;
        }

        final long nomorStopAwalStart = nomorStop.get();
        boolean masuk = Util.jalankanLama(() -> {
            boolean kunci = false;

            boolean tunda = false;
            // Audit 3178: jatah tunda habis (kunci data / jam)
            // bukan kegagalan start - akhirnya finally tak
            // boleh masuk mesin crash-restart (recordRestart
            // + scheduleRestart) yang menggerus pagar 10x/jam
            // dan mengulang siklus 5 menit padahal nol crash.
            boolean tundaHabis = false;
            idEpisodaProses = -1;
            try {
                kunci = KUNCI_DATA.tryLock();
                if (!kunci) {

                    int n = startTertundaData.getAndIncrement();
                    if (n == 0) {
                        appendLog("[app] Start ditunda: operasi data (restore/reset)"
                                + " sedang berjalan, dicoba lagi otomatis.");
                        setStatus("Restore/reset sedang berjalan - Start menyusul otomatis.");
                    }
                    if (n < BATAS_START_TERTUNDA_DATA) {
                        tunda = true;
                        batalUtama(startTunda);
                        posUtama(startTunda, 5000);
                    } else {
                        startTertundaData.set(0);
                        // Audit 3178: jatah habis - pengguna
                        // diminta tekan Start lagi, bukan mesin
                        // crash-restart yang menjadwalkan ulang.
                        tundaHabis = true;
                        setStatus("Restore/reset masih berjalan - tekan Start setelah selesai.");
                        appendLog("[app] Start tertunda dihentikan setelah "
                                + BATAS_START_TERTUNDA_DATA + " percobaan;"
                                + " tekan Start lagi setelah restore/reset selesai.");
                    }
                    return;
                }
                startTertundaData.set(0);
                startServer();
                if (gagalJamTls) {
                    int nJam = startTertundaJam.getAndIncrement();
                    if (bolehTundaJam(nJam)) {
                        tunda = true;
                        batalUtama(startTunda);
                        posUtama(startTunda, TUNDA_START_JAM_MS);
                        if (nJam == 0) {
                            appendLog("[app] Start menunggu jam STB benar"
                                    + " - dicoba lagi otomatis tiap menit.");
                        }
                        setStatus("Jam STB belum benar - Start dicoba lagi otomatis.");
                    } else {
                        startTertundaJam.set(0);
                        // Audit 3178: bentuk yang sama seperti
                        // cabang data - jatah habis bukan
                        // kegagalan start.
                        tundaHabis = true;
                        // Audit 2972: kehabisan jatah dulu
                        // sunyi total - kini berjejak seperti
                        // cabang data di atasnya.
                        appendLog("[app] Start menyerah menunggu jam STB"
                                + " sesudah " + BATAS_START_TERTUNDA_JAM
                                + " percobaan - perbaiki jam STB lalu"
                                + " tekan Start.");
                        setStatus("Jam STB masih salah - Start berhenti"
                                + " mencoba. Perbaiki jam STB, lalu tekan Start.");
                    }
                }
            } finally {

                lepasKunciData();
                if (idEpisodaProses >= 0) {
                    startTertundaJam.set(0);
                }

                if (!tundaHabis && !startDibatalkanStop(nomorStopAwalStart,
                        nomorStop.get()) && startGagalPermanen(running,
                        process != null && alive(process), tunda,
                        idAwal == startIdTerakhir, idEpisodaProses >= 0)) {
                    // Audit 2971: kegagalan start dulu langsung
                    // mengakhiri episode - satu kegagalan sesaat
                    // (unduh binary gagal saat jaringan berkedip,
                    // TLS, folder) membunuh server sampai
                    // intervensi manual, padahal mesin restart
                    // (backoff + gerbang loop) ada persis untuk
                    // ini tapi hanya dipanggil jalur crash/health.
                    // Kini jalur start ikut lewat mesin itu:
                    // recordRestart true berarti gerbang loop
                    // trip dan episode sudah diakhiri dari
                    // dalamnya; scheduleRestart menyerah sendiri
                    // sesudah 5x. autoRestart mati = akhiri
                    // seperti dulu.
                    // Audit 2988: kelas kegagalan start yang
                    // lewat sini (folder data, unduh binary,
                    // shim, exception) dulu tak pernah mengirim
                    // Telegram - pengguna yang menerima
                    // "Perintah diterima" menunggu tanpa kabar.
                    // Satu kabar per <=10 menit; kata penutup
                    // tetap kabar gerbang loop / menyerah 5x.
                    long kiniGagal = SystemClock.elapsedRealtime();
                    if (kiniGagal - kabarStartGagalTerakhir >= 10 * 60_000L) {
                        kabarStartGagalTerakhir = kiniGagal;
                        TgBackup.sendMessage(this, autoRestart
                                ? "Start server gagal - mencoba lagi "
                                        + "otomatis. Cek /log untuk sebabnya."
                                : "Start server gagal - server berhenti. "
                                        + "Cek /log untuk sebabnya.");
                    }
                    if (autoRestart && !recordRestart("start gagal")) {
                        scheduleRestart();
                    } else if (!autoRestart) {
                        akhiriEpisodeGagal(idAwal);
                    }
                }
                starting.set(false);

                if (startSusulanDiminta) {
                    startSusulanDiminta = false;
                    if (!hancur && perluStartSusulan(!tunda, running,
                            process != null && alive(process),
                            niatJalanTersimpan())) {
                        appendLog("[app] Start susulan dijalankan.");
                        startServerAsync();
                    }
                }
            }
        });
        if (!masuk) {

            starting.set(false);
            // Audit 2874: dulu start menyerah di sini -
            // perintah /start dari bot berhenti dalam
            // diam sesudah "Perintah diterima". Kini
            // dicoba lagi otomatis lewat jalur tunda
            // yang sama seperti kunci-data/jam.
            int nAntre = startTertundaAntre.getAndIncrement();
            if (nAntre < BATAS_START_TERTUNDA_ANTRE) {
                appendLog("[app] Antrean tugas penuh - Start dicoba lagi otomatis.");
                setStatus("Antrean penuh - Start dicoba lagi otomatis.");
                batalUtama(startTunda);
                posUtama(startTunda, 5000);
            } else {
                startTertundaAntre.set(0);
                appendLog("[app] Antrean tugas penuh terus - Start menyerah"
                        + " sesudah " + BATAS_START_TERTUNDA_ANTRE
                        + " percobaan; tekan Start lagi.");
                setStatus("Antrean penuh - Start gagal. Tekan Start lagi.");
                TgBackup.sendMessage(this, "Start server gagal: antrean tugas"
                        + " aplikasi penuh terus. Tekan Start lagi dari"
                        + " aplikasi atau kirim /start sesaat lagi.");
            }
        } else {
            startTertundaAntre.set(0);
        }
    }

    static boolean startDibatalkanStop(long nomorStopAwal,
            long nomorStopKini) {
        return nomorStopAwal != nomorStopKini;
    }

    static boolean startGagalPermanen(boolean running, boolean prosesHidup,
                                     boolean ditunda, boolean intentTerbaru,
                                     boolean prosesPernahLahir) {
        return intentTerbaru && !ditunda && !prosesPernahLahir
                && !running && !prosesHidup;
    }

    static boolean bolehUmumkanJalan(boolean prosesSama, boolean running,
                                     boolean prosesHidup, boolean episodeTerbaru) {
        return prosesSama && running && prosesHidup && episodeTerbaru;
    }

    static boolean perluStartSusulan(boolean takDitunda, boolean running,
                                     boolean prosesHidup, boolean niatJalan) {
        return takDitunda && !running && !prosesHidup && niatJalan;
    }

    private void akhiriEpisodeGagal(int idAwal) {
        if (idAwal != startIdTerakhir) {
            return;
        }
        healthActive = false;

        running = false;
        resetPenandaJalan();
        releaseWakeLock();
        batalUtama(healthTick);
        batalUtama(restartTunda);
        batalUtama(startTunda);

        simpanNiatJalan(false);
        // Audit 2774: foreground selalu diturunkan dan service
        // dihentikan di akhir episode gagal, juga bila auto-backup
        // Telegram aktif - backup terjadwal dan poll bot digerakkan
        // alarm (AlarmReceiver) dan bisa menyalakan service lagi
        // saat waktunya tiba, jadi tak ada yang perlu service
        // menumpang hidup tanpa proses. Dulu cabang auto membuat
        // notifikasi "Stopped" menetap dan service makan baterai
        // sampai aplikasi dibuka.
        if (cekUpdateSedangBerjalan()) {
            stopIdTertundaCek.set(idAwal);
            if (cekUpdateSedangBerjalan()) {
                return;
            }
            stopIdTertundaCek.set(0);
        }
        turunkanForeground(true);
        try {

            stopSelfResult(idAwal);
        } catch (Exception ignored) {
        }
    }

    private int idEpisodaProsesAktif() {
        int id = idEpisodaProses;
        return id >= 0 ? id : startIdTerakhir;
    }

    private boolean tungguKunciDataStart() {
        long tenggat = SystemClock.elapsedRealtime() + BATAS_TUNGGU_KUNCI_DATA_MS;
        while (true) {
            if (batalStart) {
                batalStart = false;
                appendLog("[app] Start dibatalkan (Stop ditekan saat persiapan)"
                        + " - tekan Start lagi bila ingin jalan.");
                setStatus("Stopped");
                return false;
            }
            long sisa = tenggat - SystemClock.elapsedRealtime();
            if (sisa <= 0) {
                appendLog("[app] Start dibatalkan: operasi data (restore/reset)"
                        + " masih berjalan lebih dari 5 menit - tekan Start lagi"
                        + " setelah selesai.");
                setStatus("Restore/reset masih berjalan - server tidak start.\n"
                        + "Tekan Start lagi setelah operasi data selesai.");
                return false;
            }
            try {
                if (KUNCI_DATA.tryLock(Math.min(1000L, sisa),
                        java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    return true;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private void startServer() {
        gagalJamTls = false;
        tickNetralJamBerturut.set(0);

        final int idEpisoda = startIdTerakhir;

        final long stopAwal = nomorStop.get();
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            TgBackup.healkanStringPrefs(this);
        } catch (Exception ignored) {
            catatLog("[app] Penyembuhan prefs saat start gagal: " + ignored);
        }
        SesiStart sesi = new SesiStart();
        try {
            if (!siapkanFolderData(sp, sesi)) {
                return;
            }
            if (!pilihBiner(stopAwal, sesi)) {
                return;
            }
            if (!siapkanShim(sesi)) {
                return;
            }
            if (!siapkanProsesDanPort(sesi)) {
                return;
            }
            if (!siapkanTls(sp, sesi)) {
                return;
            }
            ProcessBuilder pb = bangunEnv(sp, sesi);
            if (pb == null) {
                return;
            }
            jalankanProses(sesi, pb, idEpisoda);
        } catch (Exception e) {

            Process gagal;
            synchronized (KUNCI_PROSET) {

                gagal = process;
                process = null;
                running = false;

                idEpisodaProses = -1;
            }
            matikanProsesTegas(gagal, 3000);

            resetPenandaJalan();
            releaseWakeLock();
            appendLog("[app] ERROR start: " + e);
            setStatus("Gagal start: " + TgBackup.redaksiDetailGalat(
                    String.valueOf(e.getMessage())));
        }
    }


    private static final class SesiStart {
        String dataDir;
        File dataFolder;
        String port;
        File binary;
        File shim;
        File tlsDir;
        String hostSegar;
        String domain;
        String adminToken;
        String databaseUrl;
    }

    private boolean siapkanFolderData(SharedPreferences sp, SesiStart sesi) {
        sesi.dataDir = TgBackup.amanString(sp, KEY_DATA_DIR, dataDirBawaanSegar());
        if (!dataDirAman(sesi.dataDir) || !dataDirKanonisAman(sesi.dataDir)) {
            sesi.dataDir = dataDirBawaanSegar();
            appendLog("[app] Folder data tidak valid, pakai bawaan: " + sesi.dataDir);
            sp.edit().putString(KEY_DATA_DIR, sesi.dataDir).apply();
        } else {
            sesi.dataDir = sesi.dataDir.trim();
        }
        sesi.port = currentPort();

        try {
            String mentah = TgBackup.amanString(sp, KEY_PORT, DEFAULT_PORT);

            String mRapi = mentah == null ? "" : mentah.trim();
            if (!mRapi.isEmpty() && !sesi.port.equals(mRapi)) {
                appendLog("[app] Port '" + mRapi + "' tidak valid/privileged - pakai default " + sesi.port
                        + ". Pakai port >= 1024 di Settings bila ingin port lain.");
            }
        } catch (Exception ignored) {
        }

        sesi.dataFolder = new File(sesi.dataDir);
        if (!sesi.dataFolder.exists()
                && StoragePerm.folderPribadiAplikasi(sesi.dataDir)) {
            try {
                getExternalFilesDir(null);
            } catch (Exception ignored) {
            }
        }
        if (!sesi.dataFolder.exists() && !sesi.dataFolder.mkdirs()) {
            setStatus("Gagal membuat folder: " + sesi.dataDir);
            appendLog("[app] Gagal membuat folder data: " + sesi.dataDir);
            return false;
        }

        try {
            String kanonAwal = sesi.dataFolder.getCanonicalPath();
            if (!dataDirAman(kanonAwal)) {
                throw new IOException("Folder data menunjuk lokasi tak valid.");
            }
            sesi.dataDir = kanonAwal;
            sesi.dataFolder = new File(kanonAwal);
            if (!kanonAwal.equals(sp.getString(KEY_DATA_DIR, null))) {
                sp.edit().putString(KEY_DATA_DIR, sesi.dataDir).apply();
            }
        } catch (IOException e) {
            setStatus("Folder data tidak valid - server TIDAK start.");
            appendLog("[app] FATAL: folder data berubah/tak valid sesudah dibuat;"
                    + " dibatalkan agar tak menulis ke folder asing.");
            return false;
        } catch (Exception ignored) {
        }
        if (!sesi.dataFolder.canWrite()) {
            setStatus("Folder tidak bisa ditulis: " + sesi.dataDir);
            appendLog("[app] Folder data tidak writable: " + sesi.dataDir
                    + " - beri izin Storage/Semua file di Pengaturan HP, lalu Start ulang.");
            return false;
        }
        if (folderDiStorageBersama(sesi.dataDir)) {
            appendLog("[app] PERINGATAN: folder data di storage bersama - DB plaintext"
                    + " bisa dibaca app lain berizin storage. PIN hanya mengunci UI/bot,"
                    + " bukan mengenkripsi database.");
        }
        return true;
    }

    private boolean pilihBiner(long stopAwal, SesiStart sesi) {
        // Audit 1635: dua pemanggilan berikut WAJIB berjalan
        // di dalam kunci data — keduanya memulihkan swap .bak
        // pada artefak yang sama yang ditukar jalur
        // restore/reset sambil memegang kunci ini (invariant
        // Audit 863). Audit 1593 sempat melepas kunci lebih
        // dulu demi kecepatan dan mengklaim keduanya tak
        // menyentuh keadaan berkunci data; klaim itu keliru
        // (balapan nyata dengan restore) — urutan dikembalikan.
        pulihkanBakTersisa(new File(sesi.dataDir));
        cleanupTempFiles(sesi.dataDir);
        appendLog("[app] Perangkat: " + KernelCompat.infoBaris(
                KernelCompat.kernelSekarang(), Build.VERSION.SDK_INT));

        lepasKunciData();
        sesi.binary = ensureBinary(stopAwal);
        if (sesi.binary == null) {
            return false;
        }
        return true;
    }

    // Audit 2964: bukti panic dari probe ATAU dari
    // catatan runtime persisten sama-sama cukup untuk
    // mencoba shim di perangkat terklasifikasi modern.
    static boolean buktiPanicShim(boolean probePanic, boolean runtimeTercatat) {
        return probePanic || runtimeTercatat;
    }

    private boolean panicRuntimeTercatat() {
        try {
            return TgBackup.amanBoolean(getSharedPreferences(PREFS,
                    Context.MODE_PRIVATE), KEY_PANIC_RUNTIME, false);
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3039: commit() disengaja - bukti panic
    // adalah catatan untuk loop crash; apply() bisa
    // hilang bersama proses yang justru sedang crash,
    // jadi tulisan ini wajib sampai disk seketika.
    @SuppressLint("ApplySharedPref")
    private void catatPanicRuntime() {
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_PANIC_RUNTIME, true).commit();
        } catch (Exception ignored) {
            catatLog("[app] Gagal mencatat bukti panic runtime: " + ignored);
        }
    }

    // Audit 3039: commit() disengaja - pasangan
    // catatPanicRuntime; penghapusan buktinya juga
    // wajib seketika agar tak basi sesudah crash.
    @SuppressLint("ApplySharedPref")
    private void bersihPanicRuntime() {
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().remove(KEY_PANIC_RUNTIME).commit();
        } catch (Exception ignored) {
            catatLog("[app] Gagal membersihkan bukti panic runtime: " + ignored);
        }
    }

    private boolean siapkanShim(SesiStart sesi) {
        boolean legacy = KernelCompat.legacyPerangkat();
        sesi.shim = null;
        if (legacy) {
            sesi.shim = ensureShim();
            if (sesi.shim == null) {
                // Shim tak terpasang (mis. pemasangan pertama offline).
                // Sebagian kernel 3.x vendor membawa backport getrandom
                // sehingga binary sebenarnya tak butuh shim (Audit 646):
                // buktikan lewat uji asap tanpa shim — lolos berarti start
                // aman tanpa LD_PRELOAD; gagal berarti batal seperti semula.
                if (detectBinaryVersionMode(sesi.binary, PROBE_TANPA_SHIM)) {
                    appendLog("[app] Shim tak terpasang, tetapi binary lolos uji"
                            + " --version tanpa shim - start tanpa LD_PRELOAD.");
                } else {
                    return false;
                }
            // Audit 3583: detectBinaryVersion sendiri
            // melewati probe bila cap cocok - cek cap di
            // sini dulu meng-hash binary+shim penuh ekstra
            // tiap Start di perangkat legacy.
            } else if (!detectBinaryVersion(sesi.binary)) {
                appendLog("[app] FATAL: binary gagal --version walau shim terpasang"
                        + " - start dibatalkan.");
                setStatus("Binary tidak jalan di perangkat ini - cek log.");
                return false;
            } else {
                appendLog("[app] Shim getrandom siap - start dengan LD_PRELOAD.");
            }
        }

        if (!legacy && buktiPanicShim(
                isKernelRandomPanic(lastVersionOutput), panicRuntimeTercatat())) {
            // Bukti panic getrandom dari probe mengalahkan klasifikasi:
            // perangkat yang os.version-nya tak terparse dianggap modern
            // sehingga shim tak pernah dipasang, dan saran lama (tekan
            // Cek Update) juga tergerbang klasifikasi yang sama — lingkaran
            // yang tak bisa sembuh (Audit 644). Di sini shim dicoba pasang
            // apa pun klasifikasinya; bila uji asap lolos bersamanya,
            // start lanjut dengan LD_PRELOAD.
            String buktiSebelum = lastVersionOutput;
            File shimBukti = ensureShim();
            if (shimBukti != null) {
                sesi.shim = shimBukti;
                if (detectBinaryVersionMode(sesi.binary, PROBE_PAKSA_SHIM)) {
                    appendLog("[app] Shim getrandom dipasang berdasar bukti panic"
                            + " - start dengan LD_PRELOAD.");
                    // Audit 2964: bukti runtime terpakai -
                    // dibersihkan agar tak memicu cabang ini
                    // selamanya sesudah konfigurasi terbukti.
                    bersihPanicRuntime();
                    return true;
                }
                sesi.shim = null;
                lastVersionOutput = buktiSebelum;
            }
        }

        if (isKernelRandomPanic(lastVersionOutput)) {
            String kernel = KernelCompat.kernelSekarang();
            String saran = KernelCompat.saranShimGagal(kernel.isEmpty() ? "?" : kernel);
            autoRestart = false;
            setStatus("Binary tidak cocok kernel STB - dihentikan.\n" + saran);
            appendLog("[app] FATAL: " + saran + " Web-vault & TLS tidak masalah.");
            writeCrashLog("binary tak cocok kernel (smoke test)");
            TgBackup.sendMessage(this, "Binary tidak cocok kernel STB lama"
                    + " (getrandom errno=22) - auto-restart dimatikan.\n" + saran);
            return false;
        }
        return true;
    }

    private boolean siapkanProsesDanPort(SesiStart sesi) {
        killStaleVaultwarden();

        int portNum = Integer.parseInt(sesi.port);
        if (isPortBusy(portNum)) {

            setStatus("Port " + sesi.port + " sedang dipakai proses lain.\n"
                    + "Stop server lain / ganti port di Settings, lalu Start lagi.");
            appendLog("[app] Port " + sesi.port + " sedang dipakai - server TIDAK start (cegah loop).");
            TgBackup.sendMessage(this, "Gagal start: port " + sesi.port
                    + " sedang dipakai proses lain. Stop server lain / ganti port lalu coba lagi.");
            return false;
        }
        return true;
    }

    private boolean siapkanTls(SharedPreferences sp, SesiStart sesi) {
        gagalJamTls = false;
        if (!tungguKunciDataStart()) {
            return false;
        }
        // Rekonsiliasi sisa sinkron TLS berjalan DI DALAM kunci data
        // (Audit 863): tukar-folder sinkron pada jalur restore memegang
        // kunci yang sama, jadi keduanya tak bisa saling menginjak.
        TgBackup.pulihkanSisaSinkronTls(getFilesDir());

        sp.edit().putBoolean(KEY_HTTPS, true).apply();
        sesi.tlsDir = prepareTls(sesi.dataFolder);
        if (sesi.tlsDir == null) {
            appendLog("[app] FATAL: sertifikat TLS gagal dibuat - server TIDAK start.");
            setStatus("Gagal buat sertifikat TLS - server tidak start.\n"
                    + "Cek sisa storage & tanggal/jam STB, lalu Start lagi.");
            TgBackup.sendMessage(this, "Gagal start: sertifikat TLS gagal dibuat. "
                    + "Cek sisa storage & tanggal/jam STB lalu coba lagi.");
            return false;
        }
        sp.edit().putString(KEY_TLS_DIR, sesi.tlsDir.getAbsolutePath()).apply();
        long certDays = TlsCert.daysLeft(new File(sesi.tlsDir, "cert.pem"));
        if (TlsCert.daysLeft(new File(sesi.tlsDir, "ca.pem")) == -2) {
            gagalJamTls = true;

            appendLog("[app] FATAL: jam STB miring (CA belum valid)"
                    + " - CA dipertahankan, server TIDAK start. Aktifkan"
                    + " Tanggal & waktu otomatis, lalu Start lagi.");
            setStatus("Jam STB salah (CA belum valid) - server tidak start.\n"
                    + "Aktifkan Tanggal & waktu otomatis, lalu Start lagi.");
            if (startTertundaJam.get() == 0) {
                TgBackup.sendMessage(this, "Gagal start: tanggal & jam STB salah"
                        + " (CA TLS belum valid). CA tidak diganti; aktifkan"
                        + " Tanggal & waktu otomatis lalu coba lagi.");
            }
            return false;
        }
        if (certDays >= 0 && certDays < 30) {
            appendLog("[app] PERINGATAN: sertifikat TLS tinggal " + certDays
                    + " hari. Sertifikat dibuat ulang otomatis saat IP berubah.");
        } else if (certDays == -2) {
            gagalJamTls = true;

            appendLog("[app] FATAL: jam STB miring (sertifikat belum valid)"
                    + " - server TIDAK start. Aktifkan Tanggal & waktu otomatis,"
                    + " lalu Start lagi.");
            setStatus("Jam STB salah (sertifikat belum valid) - server tidak start.\n"
                    + "Aktifkan Tanggal & waktu otomatis, lalu Start lagi.");
            if (startTertundaJam.get() == 0) {
                TgBackup.sendMessage(this, "Gagal start: tanggal & jam STB salah"
                        + " (sertifikat TLS belum valid). Aktifkan Tanggal & waktu"
                        + " otomatis lalu coba lagi.");
            }
            return false;
        }
        return true;
    }

    static boolean envWarisanPerluDibuang(String kunci) {
        if (kunci == null) {
            return false;
        }
        String k = kunci.toUpperCase(java.util.Locale.US);
        return k.startsWith("ROCKET_") || k.startsWith("WEB_VAULT_")
                || k.startsWith("DATABASE_") || k.startsWith("SMTP_")
                || k.startsWith("SIGNUPS_") || k.startsWith("INVITATIONS_")
                || k.startsWith("ADMIN_") || k.startsWith("LD_")
                || k.equals("DATA_FOLDER") || k.equals("DOMAIN")
                || k.equals("RUST_LOG") || k.equals("IP_HEADER")
                || k.equals("USE_SYSLOG") || k.equals("LOG_FILE")
                || k.equals("EXTENDED_LOGGING") || k.equals("SHOW_PASSWORD_HINT")
                || k.equals("PASSWORD_HINTS_ALLOWED")
                || k.equals("ORG_CREATION_USERS")
                || k.equals("DISABLE_2FA_REMEMBER")
                || k.equals("AUTHENTICATOR_DISABLE_TIME_DRIFT")
                || k.equals("REQUIRE_DEVICE_EMAIL")
                || k.equals("SENDS_ALLOWED") || k.equals("EMERGENCY_ACCESS_ALLOWED")
                || k.equals("TRASH_AUTO_DELETE_DAYS")
                || k.equals("INCOMPLETE_2FA_TIME_LIMIT")
                || k.equals("DISABLE_ICON_DOWNLOAD")
                || k.equals("ICON_SERVICE") || k.equals("ICON_CACHE_TTL")
                || k.equals("ICON_CACHE_NEGTTL")
                || k.equals("ICON_DOWNLOAD_TIMEOUT")
                || k.equals("ICON_BLACKLIST_NON_GLOBAL_IPS")
                || k.equals("HTTP_REQUEST_BLOCK_NON_GLOBAL_IPS")
                || k.equals("HTTP_REQUEST_BLOCK_REGEX")
                || k.equals("PUSH_ENABLED") || k.equals("PUSH_INSTALLATION_ID")
                || k.equals("PUSH_INSTALLATION_KEY")
                || k.equals("PUSH_RELAY_URI") || k.equals("PUSH_IDENTITY_URI")
                || k.equals("SSO_ENABLED") || k.startsWith("SSO_")
                || k.equals("YUBICO_CLIENT_ID")
                || k.equals("YUBICO_SECRET_KEY")
                || k.equals("DUO_IKEY") || k.equals("DUO_SKEY")
                || k.equals("DUO_HOST") || k.equals("DUO_USE_PHI")
                || k.equals("GLOB_MATCH");
    }

    private static void buangEnvWarisan(ProcessBuilder pb) {
        for (String kunci : new java.util.ArrayList<>(
                pb.environment().keySet())) {
            if (envWarisanPerluDibuang(kunci)) {
                pb.environment().remove(kunci);
            }
        }
    }

    private ProcessBuilder bangunEnv(SharedPreferences sp, SesiStart sesi) {
        ProcessBuilder pb = new ProcessBuilder(sesi.binary.getAbsolutePath());
        buangEnvWarisan(pb);
        pb.environment().put("DATA_FOLDER", sesi.dataDir);
        pb.environment().put("ROCKET_ADDRESS", "0.0.0.0");
        pb.environment().put("ROCKET_PORT", sesi.port);

        pb.environment().put("ROCKET_WORKERS", "1");
        pb.environment().put("DATABASE_MAX_CONNS", "2");

        String databaseUrl = TgBackup.amanString(sp, KEY_DATABASE_URL, "");
        String dbBersih = databaseUrl == null ? "" : databaseUrl.trim();
        if (!dbBersih.isEmpty()) {
            if (!databaseUrlValid(dbBersih)) {
                appendLog("[app] FATAL: URL database mengandung spasi/baris baru"
                        + " atau skemanya bukan postgres/mysql"
                        + " - server TIDAK start. Perbaiki di Settings.");
                setStatus("URL database tak valid - perbaiki di Settings.");
                TgBackup.sendMessage(this, "Gagal start: URL database tak valid."
                        + " Perbaiki di Settings.");
                return null;
            }
            pb.environment().put("DATABASE_URL", dbBersih);
            appendLog("[app] Database eksternal aktif (DATABASE_URL).");
        }
        sesi.databaseUrl = dbBersih;

        sesi.adminToken = TgBackup.amanString(sp, KEY_ADMIN_TOKEN, "");

        String bersih = sesi.adminToken == null ? "" : sesi.adminToken.trim();
        if (!bersih.isEmpty()) {
            if (!tokenAdminValid(bersih)) {
                appendLog("[app] FATAL: admin token mengandung spasi/baris baru"
                        + " - server TIDAK start. Perbaiki di Settings.");
                setStatus("Admin token tak valid (spasi/baris baru) - perbaiki di Settings.");
                TgBackup.sendMessage(this, "Gagal start: admin token tak valid"
                        + " (spasi/baris baru). Perbaiki di Settings.");
                return null;
            }
            pb.environment().put("ADMIN_TOKEN", bersih);
            appendLog("[app] Admin token diaktifkan.");
        }

        File localWv = new File(sesi.dataFolder, "web-vault");
        String sidikWvTercatat = TgBackup.amanString(sp,
                Updater.KEY_WV_PAYLOAD_SHA, "");
        if (Updater.wvPayloadBolehSaji(localWv, sidikWvTercatat)) {
            pb.environment().put("WEB_VAULT_ENABLED", "true");
            String folderWv = localWv.getAbsolutePath();
            pb.environment().put("WEB_VAULT_FOLDER", folderWv);
            appendLog("[app] Web vault (updated): " + folderWv);
        } else {
            // Audit 3343: payload ditolak karena tautan atau
            // Audit 3343: karena versi di bawah lantai aman -
            // Audit 3343: bedakan pesannya; tautan tanaman itu
            // Audit 3343: peristiwa keamanan, bukan versi usang.
            // Audit 3343: Update mengganti tautan dengan folder
            // Audit 3343: nyata (Audit 3336), jadi saran tetap
            // Audit 3343: tekan 'Update Web Vault'.
            if (Updater.wvDitolakKarenaTautan(localWv)) {
                appendLog("[app] Web vault berupa tautan simbol - tidak disajikan;"
                        + " tekan 'Update Web Vault' untuk menggantinya"
                        + " dengan folder nyata.");
            } else if (Updater.wvPayloadAda(localWv)
                    && Updater.payloadWvBerubah(sidikWvTercatat,
                            Updater.sidikPayloadWv(localWv))) {
                appendLog("[app] Sidik payload web vault berubah/belum"
                        + " terverifikasi - tidak disajikan; tekan"
                        + " 'Update Web Vault' untuk memasang ulang"
                        + " terverifikasi.");
            } else if (Updater.wvPayloadAda(localWv)) {
                appendLog("[app] Web vault terpasang di bawah lantai aman v"
                        + Updater.VERSI_MINIMUM_BINARY
                        + " - tidak disajikan; tekan 'Update Web Vault'.");
            }
            File webVault = extractWebVault(sidikWvTercatat);
            if (webVault != null) {
                pb.environment().put("WEB_VAULT_ENABLED", "true");
                pb.environment().put("WEB_VAULT_FOLDER", webVault.getAbsolutePath());
            } else {
                pb.environment().put("WEB_VAULT_ENABLED", "false");
            }
        }

        String tlsCert = new File(sesi.tlsDir, "cert.pem").getAbsolutePath();
        String tlsKey = new File(sesi.tlsDir, "key.pem").getAbsolutePath();
        pb.environment().put("ROCKET_TLS", "{certs=\"" + kutipRocket(tlsCert) + "\",key=\"" + kutipRocket(tlsKey) + "\"}");
        appendLog("[app] TLS cert: " + tlsCert);
        appendLog("[app] TLS key:  " + tlsKey);
        pb.environment().put("RUST_LOG", "info");
        if (sesi.shim != null) {
            pb.environment().put("LD_PRELOAD", sesi.shim.getAbsolutePath());
            appendLog("[app] LD_PRELOAD shim getrandom aktif.");
        }

        sesi.hostSegar = lanHost();
        // Audit 3368: LAN hanya-IPv6 - DOMAIN/URL jatuh ke loopback
        // (server bind 0.0.0.0 saja); jangan diam-diam menunjuk
        // alamat IPv6 yang tak tersambung. Catatan sekali per
        // start, di sini - bukan di lanHost() yang dipanggil tiap
        // health tick.
        if (lanHanyaIpv6(collectIps())) {
            appendLog("[app] LAN hanya-IPv6 (tak ada alamat IPv4) - DOMAIN memakai 127.0.0.1;"
                    + " server hanya bind IPv4, jadi buka dari perangkat ini saja.");
        }
        sesi.domain = "https://" + formatHostUntukUrl(sesi.hostSegar) + ":" + sesi.port;
        pb.environment().put("DOMAIN", sesi.domain);
        pb.redirectErrorStream(true);
        return pb;
    }

    private void jalankanProses(SesiStart sesi, ProcessBuilder pb, int idEpisoda)
            throws java.io.IOException {
        runningDataDir = sesi.dataDir;
        runningPort = sesi.port;
        runningAdminToken = sidikTokenAdmin(sesi.adminToken);
        // Audit 3444: proses baru mencatat sidiknya -
        // penanda restart token lama gugur supaya rotasi
        // berikutnya bisa diminta lagi.
        tokenRestartDiminta = "";
        runningDatabaseUrl = sidikDatabaseUrl(sesi.databaseUrl);
        String wvFrom = Updater.webVaultFromVersion(this);
        runningWvFrom = wvFrom == null ? "" : wvFrom;
        runningLanHost = sesi.hostSegar;
        ipBerubahDiperingatkan = "";
        ipMatiDiperingatkan = false;
        ipBaruKandidat = "";
        ipBaruHitung = 0;
        ipRestartDiminta = "";
        ipBaruSejak = 0;

        // Audit 3364: bandingkan kanonik BARU dengan kanonik yang
        // dicatat di siapkanFolderData - memvalidasi kanonik baru
        // saja tak cukup, folder yang diganti symlink ke target
        // lain yang juga aman lolos cek itu (lihat
        // dataDirKanonikTetap).
        if (!dataDirKanonikTetap(sesi.dataDir)) {
            throw new IOException("Folder data berubah/tak valid saat start;"
                    + " dibatalkan agar server tak jalan di folder asing.");
        }

        // Audit 3366: cek ulang port tepat sebelum pb.start() -
        // port bisa direbut proses lain atau diganti di Settings
        // selama siapkanTls/bangunEnv berjalan; jalan di port
        // lama diam-diam dilarang (pola #3335/#3337: batal +
        // pesan, bukan jalan di port lama). portCek adalah port
        // yang dicek di siapkanProsesDanPort (sesi.port).
        int portCek = Integer.parseInt(sesi.port);
        int portSaatIni = portPrefsInt(getSharedPreferences(PREFS, MODE_PRIVATE));
        boolean sibukUlang = isPortBusy(portSaatIni);
        if (portStartPerluBatal(portCek, portSaatIni, sibukUlang)) {
            resetPenandaJalan();
            String sebab = portSaatIni != portCek
                    ? "port di Settings berubah (dicek " + portCek + ", kini " + portSaatIni + ")"
                    : "port " + portCek + " direbut proses lain sesudah cek awal";
            appendLog("[app] Start dibatalkan: " + sebab
                    + " - server TIDAK jalan di port lama; tekan Start lagi.");
            if (idEpisoda == startIdTerakhir) {
                setStatus("Start dibatalkan: " + sebab + ".\nTekan Start lagi.");
            }
            TgBackup.sendMessage(this, "Gagal start: " + sebab + ". Tekan Start lagi.");
            return;
        }

        boolean batal;

        pindahLogFile(new File(sesi.dataFolder, "vaultwarden.log"));
        Process lahir = null;
        synchronized (KUNCI_PROSET) {
            batal = batalStart;
            if (batal) {
                batalStart = false;
            } else {
                // Audit 3562: catat posisi log SEBELUM proses
                // lahir agar baris pertamanya tak terlewat
                // jendela klasifikasi episode ini.
                barisAwalEpisodeProses = totalBarisLog;
                lahir = pb.start();
                process = lahir;

                prosesStopDisengaja = null;
                acquireWakeLock();
                running = true;

                idEpisodaProses = startIdTerakhir;
            }
        }
        if (batal) {
            resetPenandaJalan();
            appendLog("[app] Start dibatalkan (Stop ditekan saat persiapan)"
                    + " - tekan Start lagi bila ingin jalan.");

            if (idEpisoda == startIdTerakhir) {
                setStatus("Stopped");
            }
            return;
        }

        healthFails.set(0);
        healthTcpLolos.set(0);
        configSajaBeruntun.set(0);
        lastStartElapsed = SystemClock.elapsedRealtime();

        final Process p = lahir;
        Thread reader = new Thread(() -> pumpOutput(p), "vw-output");
        reader.setDaemon(true);
        pembacaOutput = reader;
        reader.start();

        Thread watcher = new Thread(() -> watchProcess(p, reader), "vw-watch");
        watcher.setDaemon(true);
        watcher.start();

        umumkanJalan(sesi, lahir);
        // Audit 3019: backup otomatis saat Start dulu
        // hanya terpicu dari layar (MainActivity dan
        // Settings) - Start lewat bot dan autostart
        // boot tak pernah memicunya, sehingga backup
        // susulan hari itu bisa terlewat selamanya.
        // maybeAutoBackup bergating sendiri (saklar,
        // token/chat, cap hari ini, sandi, tugas lain)
        // jadi aman dipanggil dari pintu tunggal ini.
        try {
            TgBackup.maybeAutoBackup(this, uiBackupLayanan);
        } catch (Exception ignored) {
            catatLog("[app] Pemicu backup otomatis sesudah start gagal: " + ignored);
        }

        appendLog("[app] start: " + sesi.binary.getAbsolutePath()
                + " | versi: " + binaryVersion
                + " | data=" + sesi.dataDir + " | port=" + sesi.port);

        for (String panduan : panduanLoginBitwarden(sesi.port, formatHostUntukUrl(sesi.hostSegar))) {
            appendLog(panduan);
        }
    }

    // Audit 2991: baris URL jaringan jujur - host
    // loopback berarti LAN tak tersambung, bukan URL
    // yang bisa dibuka dari PC/laptop.
    static String barisUrlJaringan(String hostSegar, String domain) {
        if (hostSegar == null || "127.0.0.1".equals(hostSegar)
                || "::1".equals(hostSegar)) {
            return "\nURL jaringan: tidak tersedia"
                    + " (WiFi/LAN belum tersambung)";
        }
        return "\nURL jaringan (dari PC/laptop): " + domain;
    }

    // Audit 3019: jembatan UI backup otomatis untuk
    // konteks layanan - tak ada layar di sini, jadi
    // pesan toast diarahkan ke log server.
    private final TgBackup.BackupStartUi uiBackupLayanan =
            new TgBackup.BackupStartUi() {
                @Override
                public void toast(String s) {
                    appendLog(s);
                }

                @Override
                public void catat(String s) {
                    appendLog(s);
                }

                @Override
                public void jalankanUi(Runnable r) {
                    r.run();
                }
            };

    private void umumkanJalan(SesiStart sesi, Process lahir) {
        boolean bolehUmumkan;
        synchronized (KUNCI_PROSET) {
            bolehUmumkan = bolehUmumkanJalan(process == lahir, running,
                    alive(lahir), idEpisodaProses == startIdTerakhir);
        }
        if (bolehUmumkan) {
            setStatus("Running (PID " + getPid(lahir) + ")\nData: " + sesi.dataDir
                    + "\nURL lokal (di HP): https://127.0.0.1:" + sesi.port
                    + barisUrlJaringan(sesi.hostSegar, sesi.domain));
            String kabarJalan = "Server jalan:\n" + statusLine;
            // Audit 3021: Start lewat bot dulu diam saja
            // bila web vault belum terpasang - server
            // jalan tetapi halaman web tak bisa dibuka
            // dan pemilik tak tahu sebabnya. Kini
            // pengumumannya menyebut itu terus terang,
            // seperti dialog peringatan di jalur UI.
            if (!Updater.webVaultReady(this, sesi.dataDir)) {
                kabarJalan += "\nWeb vault belum terpasang - halaman"
                        + " web belum bisa dibuka. Pasang lewat"
                        + " aplikasi agar web bisa diakses.";
            }
            TgBackup.sendMessage(this, kabarJalan);
        } else {
            appendLog("[app] Stop sudah diminta - status dan pesan"
                    + " \"Server jalan\" dilewati.");
        }
        TgBackup.notifyLowStorage(this);
    }

    private void stopServer() {

        final Process p;
        final boolean pengulangan;
        synchronized (KUNCI_PROSET) {
            batalStart = true;
            p = process;

            pengulangan = p != null && isStopDisengaja(p);
            if (p == null) {
                prosesStopDisengaja = null;
                running = false;
                resetPenandaJalan();
            } else {

                tandaiStopDisengaja(p);
            }
        }
        if (p != null) {

            setStatus("Menghentikan...");
            p.destroy();
            Thread stopper = new Thread(() -> {
                boolean mati = false;
                try {
                    mati = matikanProsesTegas(p, 5000);
                } finally {

                    // Audit 2994: kabar berhenti dikirim
                    // SESUDAH kematian terkonfirmasi, bukan
                    // sebelumnya - proses yang mengabaikan
                    // SIGTERM (API <26 tanpa destroyForcibly)
                    // dulu tetap dikabarkan "dihentikan".
                    if (!mati) {
                        appendLog("[app] Proses belum mati sesudah"
                                + " dimatikan tegas - port mungkin"
                                + " masih dipegangnya.");
                    }
                    if (!pengulangan) {
                        TgBackup.sendMessage(this, mati
                                ? "Server dihentikan."
                                : "Server BELUM berhenti - proses masih"
                                + " hidup sesudah dimatikan. Coba Stop"
                                + " lagi, atau paksa berhenti dari"
                                + " Pengaturan Android.");
                    }

                    if (!lepasProses(p, this::efekProsesBerhenti)) {
                        // Audit 2973: proses sudah dilepas
                        // jalur lain (healthFail, efek null) -
                        // efek berhenti tetap wajib jalan agar
                        // status tak beku di "restart otomatis"
                        // padahal Stop membatalkan restart itu.
                        // Isi efeknya tergerbang keadaan, jadi
                        // aman bila start baru sungguh berjalan.
                        efekProsesBerhenti();
                    }
                    hapusTandaStop(p);

                    jalankanStartTertundaStop();
                }
            }, "vw-stop");
            stopper.setDaemon(true);
            stopper.start();
        } else {
            setStatus("Stopped");
            releaseWakeLock();
            flushLogFile();
        }

    }

    private void jalankanStartTertundaStop() {
        if (!mulaiSetelahProsesMati.getAndSet(false)) {
            return;
        }
        if (process != null && alive(process)) {

            return;
        }
        if (!niatJalanTersimpan()) {

            return;
        }
        appendLog("[app] Start tertunda dijalankan: proses lama sudah mati.");
        startServerAsync();
    }

    static void tungguPembacaOutput(Thread baca) {
        if (baca == null || baca == Thread.currentThread()) {
            return;
        }
        try {
            // Batas total 2 detik (dulu 500 ms): klasifikasi crash tepat
            // sesudah ini membaca ekor log, dan saat banjir log baris
            // fatal (port direbut / panic shim) sering belum terpompa
            // dalam 500 ms pertama sehingga crash salah digolongkan
            // sebagai crash biasa (Audit 846). Pembaca berhenti sendiri
            // saat aliran proses tutup, jadi tunggu lebih lama hanya
            // terbayar bila pembaca memang tertinggal.
            baca.join(2000);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private void watchProcess(Process p, Thread pembaca) {
        try {
            int code = p.waitFor();

            tungguPembacaOutput(pembaca);
            if (isStopDisengaja(p) || process != p) {

                lepasProses(p, this::efekProsesBerhenti);
                hapusTandaStop(p);

                jalankanStartTertundaStop();
                return;
            }
            if (lepasProses(p, this::releaseWakeLockBilaBerhenti)) {

                appendLog("[app] process exit: " + code);
                // Audit 2873: klasifikasi membaca jendela
                // lebar (200 baris) - penanda kernel-panic /
                // port-direbut bisa terdorong jauh oleh
                // baris terakhir binary; 18 baris membuat
                // salah golong jadi crash biasa.
                String tail = tailLog(200);
                // Audit 3365: klasifikasi membaca ekor TANPA
                // baris gema request - baris log akses HTTP
                // menggemakan URI tak tepercaya, pemicu panic/
                // bind bisa ditanam lewat satu GET /... Ekor
                // penuh tetap dipakai untuk pesan Telegram /
                // status di bawah (tampilan saja, bukan bukti).
                // Audit 3562: klasifikasi hanya membaca
                // baris sejak proses episode ini lahir -
                // baris panic/bind episode sebelumnya (termasuk
                // FATAL buatan aplikasi sendiri) tak boleh
                // memvonis crash episode ini.
                String tailKlasifikasi = saringBarisGemaRequest(
                        tailLog(barisKlasifikasiEpisode(totalBarisLog,
                                barisAwalEpisodeProses, 200)));
                if (isKernelRandomPanic(tailKlasifikasi)) {
                    // Audit 2964: catat bukti panic runtime
                    // secara persisten - Start berikutnya
                    // memakainya di siapkanShim walau probe
                    // --version saat itu bersih.
                    catatPanicRuntime();

                    autoRestart = false;
                    String kernel2 = KernelCompat.kernelSekarang();
                    String saran = KernelCompat.saranShimGagal(
                            kernel2.isEmpty() ? "?" : kernel2);
                    setStatus("Binary tidak cocok kernel STB - dihentikan.\n" + saran);
                    appendLog("[app] FATAL: " + saran
                            + " Web-vault & TLS tidak masalah.");
                    writeCrashLog("binary tak cocok kernel (getrandom)");
                    TgBackup.sendMessage(this, "Binary tidak cocok kernel STB lama"
                            + " (getrandom errno=22) - auto-restart dimatikan.\n" + saran);

                    akhiriEpisodeGagal(idEpisodaProsesAktif());
                    return;
                }
                if (portDirebut(tailKlasifikasi)) {

                    autoRestart = false;
                    int portNyata = portLoopback();
                    setStatus("Port " + portNyata + " direbut proses lain - dihentikan.\n"
                            + "Stop server lain / ganti port di Settings, lalu Start lagi.");
                    appendLog("[app] FATAL: bind gagal, port " + portNyata
                            + " direbut proses lain - auto-restart dimatikan.");
                    writeCrashLog("port direbut (bind gagal)");
                    TgBackup.sendMessage(this, "Gagal start: port " + portNyata
                            + " direbut proses lain. Stop server lain / ganti port"
                            + " lalu Start lagi.");
                    akhiriEpisodeGagal(idEpisodaProsesAktif());
                    return;
                }
                if (autoRestart) {
                    writeCrashLog("crash (exit " + code + ")");
                    if (!recordRestart("crash (exit " + code + ")")) {
                        String saran = saranCrash(code);
                        if (!saran.isEmpty()) {
                            appendLog("[app] " + saran);
                        }
                        TgBackup.sendMessage(this, "Server crash (exit " + code + ")"
                                + (saran.isEmpty() ? "" : "\n" + saran)
                                + "\n" + ekorLogTelegram(tail, 500) + "\nRestart otomatis...");
                        setStatus("Server crash (exit " + code + ")"
                                + (saran.isEmpty() ? "" : "\n" + saran)
                                + " - restart otomatis\n" + shorten(tail, 250));
                        scheduleRestart();
                    }
                } else {
                    String saran = saranCrash(code);
                    setStatus("Stopped (exit code " + code + ")"
                            + (saran.isEmpty() ? "" : "\n" + saran));
                    if (!saran.isEmpty()) {
                        appendLog("[app] " + saran);
                    }
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private final Runnable startTunda = new Runnable() {
        @Override
        public void run() {
            jalankanStartTunda(startTunda);
        }
    };

    // Identitas Handler restartTunda WAJIB terpisah dari startTunda (Audit 767):
    // situs penundaan kunci-data membatalkan startTunda saja, dan batalkanTunda
    // menghapus semua posting Runnable yang sama — satu Runnable gabungan
    // membuat pembatalan itu ikut membunuh posting backoff-crash. Badan tetap
    // satu (jalankanStartTunda) agar tak ada duplikasi logika.
    private final Runnable restartTunda = new Runnable() {
        @Override
        public void run() {
            jalankanStartTunda(restartTunda);
        }
    };

    private void jalankanStartTunda(Runnable diri) {
        if (hancur) {
            return;
        }
        int putusan = putusanStartTunda(healthActive, autoRestart, starting.get(),
                process != null && alive(process));
        if (putusan == 1) {
            posUtama(diri, 2000);
        } else if (putusan == 2) {
            startServerAsync();
        }
    }

    // Keputusan murni badan penundaan start (Audit 767): 0 = berhenti diam,
    // 1 = posting ulang 2 detik (start masih berjalan), 2 = mulai server
    // (proses mati). Dipisah dari Android agar teruji JVM.
    static int putusanStartTunda(boolean aktif, boolean mulaiLagi,
                                 boolean sedangMulai, boolean prosesHidup) {
        if (!aktif || !mulaiLagi) {
            return 0;
        }
        if (sedangMulai) {
            return 1;
        }
        return prosesHidup ? 0 : 2;
    }

    private static void lupakanRiwayatRestart() {
        synchronized (RESTART_TIMES) {
            RESTART_TIMES.clear();
            RESTART_REASONS.clear();
            // Audit 2872: jendela 1 jam SENGAJA tak
            // dibersihkan - start manual tak boleh
            // menghapus pagar loop per jam.
        }
        restartAttempt.set(0);
    }

    static final String KEY_RESTART_JAM_RIWAYAT = "restart_jam_riwayat";

    private static boolean riwayatJamDimuat = false;

    // Audit 2872: urai stempel restart per jam dari
    // prefs - buang yang basi (>1 jam), yang dari boot
    // sebelumnya (lebih besar dari jam boot kini), dan
    // yang rusak; batasi 32.
    static java.util.List<Long> uraiRiwayatRestartJam(String teks, long kini) {
        java.util.List<Long> hasil = new java.util.ArrayList<>();
        if (teks == null) {
            return hasil;
        }
        for (String potong : teks.split(",")) {
            try {
                long t = Long.parseLong(potong.trim());
                if (t <= 0 || t > kini || kini - t > RESTART_JAM_MS) {
                    continue;
                }
                hasil.add(t);
            } catch (Exception ignored) {
            }
        }
        java.util.Collections.sort(hasil);
        while (hasil.size() > 32) {
            hasil.remove(0);
        }
        return hasil;
    }

    static String gabungRiwayatRestartJam(java.util.List<Long> riwayat) {
        StringBuilder sb = new StringBuilder();
        for (Long t : riwayat) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(t.longValue());
        }
        return sb.toString();
    }

    private void muatRiwayatRestartJamBilaPerlu(long now) {
        synchronized (RESTART_TIMES) {
            if (riwayatJamDimuat) {
                return;
            }
            riwayatJamDimuat = true;
            try {
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                java.util.List<Long> lama = uraiRiwayatRestartJam(
                        TgBackup.amanString(sp, KEY_RESTART_JAM_RIWAYAT, ""), now);
                for (Long t : lama) {
                    if (!RESTART_JAM_TIMES.contains(t)) {
                        RESTART_JAM_TIMES.add(t);
                    }
                }
                java.util.Collections.sort(RESTART_JAM_TIMES);
            } catch (Exception ignored) {
            }
        }
    }

    // Audit 3133: commit() disengaja - riwayat ini pagar
    // crash-loop lintas kematian proses, simetris dengan
    // catatPanicRuntime; apply() bisa hilang bila proses
    // mati sebelum writer flush.
    @SuppressLint("ApplySharedPref")
    private void simpanRiwayatRestartJam() {
        try {
            java.util.List<Long> salinan;
            synchronized (RESTART_TIMES) {
                salinan = new java.util.ArrayList<>(RESTART_JAM_TIMES);
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_RESTART_JAM_RIWAYAT,
                            gabungRiwayatRestartJam(salinan))
                    .commit();
        } catch (Exception ignored) {
            catatLog("[app] Gagal menyimpan riwayat restart per jam: " + ignored);
        }
    }

    private void scheduleRestart() {
        if (hancur) {
            return;
        }
        boolean menyerah;
        synchronized (KUNCI_RESTART) {
            menyerah = scheduleRestartTerkunci();
        }
        if (menyerah) {

            akhiriEpisodeGagal(idEpisodaProsesAktif());
        }
    }

    private boolean scheduleRestartTerkunci() {
        long uptime = SystemClock.elapsedRealtime() - lastStartElapsed;
        if (uptime > 60_000) {
            restartAttempt.set(0);
        }
        if (restartAttempt.get() >= RESTART_DELAYS.length) {
            autoRestart = false;
            healthActive = false;
            batalUtama(healthTick);
            String tail = tailLog(18);
            setStatus("Server berhenti - gagal restart 5x.\n" + shorten(tail, 300));
            appendLog("[app] Berhenti mencoba restart setelah 5 kegagalan.");
            writeCrashLog("restart 5x gagal");
            TgBackup.sendPenting(this, "Server berhenti: gagal restart 5x.\n"
                    + ekorLogTelegram(tail, 600));
            return true;
        }
        int coba = restartAttempt.getAndIncrement();
        long delay = RESTART_DELAYS[coba];
        setStatus("Server crash - restart dalam " + (delay / 1000) + " dtk (coba " + (coba + 1) + ")");
        appendLog("[app] Crash terdeteksi, restart dalam " + delay + " ms");
        batalUtama(restartTunda);
        batalUtama(startTunda);
        posUtama(restartTunda, delay);
        return false;
    }

    static String saranCrash(int code) {
        if (code == 9) {
            return "Proses dihentikan sistem (exit 9/SIGKILL), kemungkinan RAM penuh. "
                    + "Tutup aplikasi lain / reboot STB lalu Start lagi.";
        }
        return "";
    }

    static boolean minatLogin(String b) {
        if (b == null || b.isEmpty()) {
            return false;
        }
        int n = b.length();
        for (int i = 0; i < n; i++) {
            char c = b.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32);
            }
            switch (c) {
                case 'i':
                    if (cocokLoginAt(b, i, "invalid") || cocokLoginAt(b, i, "incorrect")) {
                        return true;
                    }
                    break;
                case 'p':
                    if (cocokLoginAt(b, i, "password")) {
                        return true;
                    }
                    break;
                case 'c':
                    if (cocokLoginAt(b, i, "credential") || cocokLoginAt(b, i, "certificate")) {
                        return true;
                    }
                    break;
                case 'l':
                    if (cocokLoginAt(b, i, "login")) {
                        return true;
                    }
                    break;
                case 'f':
                    if (cocokLoginAt(b, i, "fail")) {
                        return true;
                    }
                    break;
                case 'w':
                    if (cocokLoginAt(b, i, "wrong")) {
                        return true;
                    }
                    break;
                case 't':
                    if (cocokLoginAt(b, i, "token") || cocokLoginAt(b, i, "totp")
                            || cocokLoginAt(b, i, "two-factor") || cocokLoginAt(b, i, "two factor")
                            || cocokLoginAt(b, i, "tls")) {
                        return true;
                    }
                    break;
                case '2':
                    if (cocokLoginAt(b, i, "2fa")) {
                        return true;
                    }
                    break;
                case 's':
                    if (cocokLoginAt(b, i, "ssl")) {
                        return true;
                    }
                    break;
                case 'h':
                    if (cocokLoginAt(b, i, "handshake")) {
                        return true;
                    }
                    break;
                case '/':
                    if (cocokLoginAt(b, i, "/identity/connect/token")) {
                        return true;
                    }
                    break;
                default:
                    break;
            }
        }
        return false;
    }

    private static boolean cocokLoginAt(String b, int pos, String kunci) {
        return Util.cocokAsciiPada(b, pos, kunci);
    }

    static String saranLoginUntukBaris(String baris) {
        if (baris == null || baris.isEmpty()) {
            return null;
        }

        if (Util.mengandungAbaikanHuruf(baris, "127.0.0.1")
                || Util.mengandungAbaikanHuruf(baris, "localhost")) {
            return null;
        }

        if (!minatLogin(baris)) {
            return null;
        }
        if (Util.mengandungAbaikanHuruf(baris, "invalid username or password")
                || Util.mengandungAbaikanHuruf(baris, "invalid credentials")
                || Util.mengandungAbaikanHuruf(baris, "username or password is incorrect")
                || Util.mengandungAbaikanHuruf(baris, "wrong password")
                || Util.mengandungAbaikanHuruf(baris, "incorrect password")
                || Util.mengandungAbaikanHuruf(baris, "login failed")
                || Util.mengandungAbaikanHuruf(baris, "failed login")
                || Util.mengandungAbaikanHuruf(baris, "failed log-in")
                || (Util.mengandungAbaikanHuruf(baris, "/identity/connect/token") && Util.mengandungAbaikanHuruf(baris, "401"))
                || (Util.mengandungAbaikanHuruf(baris, "invalid") && (Util.mengandungAbaikanHuruf(baris, "credential") || Util.mengandungAbaikanHuruf(baris, "password")))) {
            return "[login] Login aplikasi Bitwarden gagal: email/password salah atau akun belum "
                    + "terdaftar. Daftar dulu di web-vault (Create Account), lalu login di aplikasi "
                    + "dengan email+password itu (bukan admin token).";
        }
        if (Util.mengandungAbaikanHuruf(baris, "two-factor") || Util.mengandungAbaikanHuruf(baris, "two factor")
                || Util.mengandungAbaikanHuruf(baris, "2fa") || Util.mengandungAbaikanHuruf(baris, "totp")) {
            return "[login] Login butuh kode 2FA: buka aplikasi authenticator lalu masukkan "
                    + "kode 6 digit di aplikasi Bitwarden.";
        }
        boolean tls = Util.mengandungAbaikanHuruf(baris, "certificate") || Util.mengandungAbaikanHuruf(baris, "handshake")
                || Util.mengandungAbaikanHuruf(baris, "tls") || Util.mengandungAbaikanHuruf(baris, "ssl");
        boolean gagal = Util.mengandungAbaikanHuruf(baris, "unknown") || Util.mengandungAbaikanHuruf(baris, "alert") || Util.mengandungAbaikanHuruf(baris, "fail")
                || Util.mengandungAbaikanHuruf(baris, "error") || Util.mengandungAbaikanHuruf(baris, "abort") || Util.mengandungAbaikanHuruf(baris, "refus")
                || Util.mengandungAbaikanHuruf(baris, "ditolak") || Util.mengandungAbaikanHuruf(baris, "verify");
        if (tls && gagal) {
            return "[login] Koneksi aman (TLS) gagal: install dulu CA lewat tombol Install Cert "
                    + "/ Bagikan CA di Settings (jenis \"CA certificate\"), lalu login lagi. "
                    + "Bila dulu bisa lalu gagal: Reset Sertifikat lalu install ulang CA di semua HP.";
        }
        return null;
    }

    // Audit 3443: batas kepercayaan hint login -
    // baris gema request ("METHOD /path", termasuk
    // "Matched:"/"No matching routes") bukan bukti
    // login gagal: Rocket menggemakan URI request tak
    // tepercaya, jadi satu GET /api/two-factor tanpa
    // login bisa menanam hint 2FA palsu. Sisanya
    // diklasifikasi di atas versi tersamar, bukan
    // mentah, supaya rahasia tak masuk klasifikasi.
    static String hintLoginUntukBaris(String barisMentah, String barisAman) {
        if (barisMentah == null || barisMentah.isEmpty()) {
            return null;
        }
        if (barisGemaRequest(barisMentah)) {
            return null;
        }
        return saranLoginUntukBaris(barisAman == null ? "" : barisAman);
    }

    static boolean bolehHintLogin(long kiniElapsed, long terakhirElapsed) {
        return kiniElapsed - terakhirElapsed >= LOGIN_HINT_JEDA_MS;
    }

    static boolean bolehPindaiLogin(long kiniElapsed, long terakhirElapsed) {
        return kiniElapsed - terakhirElapsed >= LOGIN_PINDAI_JEDA_MS;
    }

    static java.util.List<String> panduanLoginBitwarden(String port, String lanIp) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        String ip = (lanIp == null || lanIp.isEmpty()) ? "<IP-STB>" : lanIp.trim();
        String p = (port == null || port.isEmpty()) ? DEFAULT_PORT : port.trim();
        String urlBenar = "https://" + ip + ":" + p;
        out.add("[login] Server URL di aplikasi Bitwarden: " + urlBenar
                + " (satu WiFi, tanpa /#/ di belakang; "
                + "bukan 127.0.0.1 dari HP lain).");
        out.add("[login] HTTPS WAJIB: install dulu CA lewat tombol Install Cert / Bagikan CA "
                + "di Settings (jenis \"CA certificate\") agar HP percaya ke server ini. "
                + "Bila IP STB berubah (DHCP): Start ulang lalu install ulang CA.");
        out.add("[login] Belum punya akun? Buka web-vault di browser > Create Account dulu, "
                + "baru login di aplikasi dengan email+password itu (bukan admin token).");
        return out;
    }

    private static boolean barisTetanggaMengandung(String[] baris,
            int indeks, String... penanda) {
        for (int i = Math.max(0, indeks - 1);
                i <= Math.min(baris.length - 1, indeks + 1); i++) {
            for (String p : penanda) {
                if (Util.mengandungAbaikanHuruf(baris[i], p)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isKernelRandomPanic(String logTail) {
        if (logTail == null) {
            return false;
        }
        String[] baris = logTail.split("\n");
        for (int i = 0; i < baris.length; i++) {
            String b = baris[i];
            if (Util.mengandungAbaikanHuruf(b, "panicked at")
                    && Util.mengandungAbaikanHuruf(b, "getrandom")) {
                return true;
            }
            if (Util.mengandungAbaikanHuruf(b, "bad TLS ticketer")
                    && Util.mengandungAbaikanHuruf(b,
                            "failed to get random bytes")) {
                return true;
            }
            if ((Util.mengandungAbaikanHuruf(b,
                            "failed to generate random data")
                    || Util.mengandungAbaikanHuruf(b,
                            "failed to get random bytes"))
                    && barisTetanggaMengandung(baris, i, "panicked",
                            "errno=", "ticketer", "thread '")) {
                return true;
            }
        }
        return false;
    }

    // Audit 3562: jumlah baris ekor yang boleh dibaca
    // klasifikasi crash - baris sejak awal episode,
    // dibatasi jendela maks; penanda basi/negatif aman.
    static int barisKlasifikasiEpisode(long totalBaris,
            long barisAwalEpisode, int maks) {
        long sejak = totalBaris - Math.max(0, barisAwalEpisode);
        if (sejak <= 0 || maks <= 0) {
            return 0;
        }
        return (int) Math.min(sejak, maks);
    }

    static boolean portDirebut(String logTail) {
        if (logTail == null || logTail.isEmpty()) {
            return false;
        }
        String[] baris = logTail.split("\n");
        for (int i = 0; i < baris.length; i++) {
            String b = baris[i];
            boolean penanda = Util.mengandungAbaikanHuruf(b,
                            "address already in use")
                    || Util.mengandungAbaikanHuruf(b, "address in use")
                    || Util.mengandungAbaikanHuruf(b, "eaddrinuse")
                    || Util.mengandungAbaikanHuruf(b, "os error 98");
            if (penanda && barisTetanggaMengandung(baris, i, "bind",
                    "launch", "rocket", "listen")) {
                return true;
            }
        }
        return false;
    }

    // Audit 3365: baris log akses HTTP menggemakan URI request
    // tak tepercaya - pemicu klasifikasi ("panicked/getrandom",
    // "eaddrinuse") bisa ditanam lewat satu GET /... Baris yang
    // memuat gema request ("METHOD /path", termasuk baris
    // "Matched:" dan "No matching routes" Rocket yang ikut
    // menggemakan method + path) bukan bukti panic/bind.
    // Baris panic/bind ASLI (panic runtime, "failed to bind",
    // "EADDRINUSE") tak memuat pola itu, jadi tetap lolos.
    // Audit 3509: aksara kata (huruf/angka/garis bawah) tepat
    // sebelum nama metode berarti metode itu bagian kata lain,
    // bukan awal pola request.
    static boolean batasKataKiriGema(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_';
    }

    static boolean barisGemaRequest(String baris) {
        if (baris == null || baris.isEmpty()) {
            return false;
        }
        String[] metode = {"GET", "POST", "PUT", "DELETE", "PATCH",
                "HEAD", "OPTIONS", "TRACE", "CONNECT"};
        int n = baris.length();
        for (String m : metode) {
            int ml = m.length();
            for (int i = 0; i + ml + 2 <= n; i++) {
                // Audit 3509: batas kata kiri wajib - tanpa itu
                // kata yang memuat nama metode (TARGET /x memuat
                // GET /) ikut dinilai gema dan baris asli bisa
                // terbuang dari klasifikasi.
                if (i > 0 && batasKataKiriGema(baris.charAt(i - 1))) {
                    continue;
                }
                if (!Util.cocokAsciiPada(baris, i, m)
                        || baris.charAt(i + ml) != ' ') {
                    continue;
                }
                int awalUri = i + ml + 1;
                if (baris.charAt(awalUri) == '/') {
                    return true;
                }
                // Audit 3484: absolute-form ("GET http://host/..."
                // / "GET https://host/...") juga gema request -
                // pola lama hanya "METHOD /path" sehingga URI
                // absolute-form ber-pemicu lolos saring dan bisa
                // salah menggolongkan crash sebagai panic kernel.
                // Syarat bentuk request dipertahankan (metode +
                // spasi + skema), jadi baris panic/bind asli yang
                // tak berbentuk request tetap tak tersaring.
                if (Util.cocokAsciiPada(baris, awalUri, "http://")
                        || Util.cocokAsciiPada(baris, awalUri, "https://")) {
                    return true;
                }
            }
        }
        return false;
    }

    // Audit 3365: buang baris gema request dari ekor yang
    // dipakai klasifikasi crash - hanya bukti internal yang
    // tersisa. null/ekor kosong dikembalikan sebagai "" agar
    // klasifikasi tetap false seperti sebelumnya.
    static String saringBarisGemaRequest(String ekor) {
        if (ekor == null || ekor.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int awal = 0;
        int n = ekor.length();
        for (int i = 0; i <= n; i++) {
            if (i == n || ekor.charAt(i) == '\n') {
                String baris = ekor.substring(awal, i);
                if (!barisGemaRequest(baris)) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(baris);
                }
                awal = i + 1;
            }
        }
        return out.toString();
    }

    static boolean isNoiseLinker(String baris) {
        return baris != null && baris.trim().startsWith("WARNING: linker");
    }

    private boolean recordRestart(String reason) {

        long now = SystemClock.elapsedRealtime();
        // Audit 2872: pagar per jam harus selamat dari
        // kematian proses - muat riwayat tersimpan dulu.
        muatRiwayatRestartJamBilaPerlu(now);
        String stamp;
        stamp = LOG_TS.get().format(tanggalLog());
        int n;
        int nj;
        synchronized (RESTART_TIMES) {

            while (!RESTART_TIMES.isEmpty()
                    && now - RESTART_TIMES.get(0) > RESTART_WINDOW_MS) {
                RESTART_TIMES.remove(0);
                RESTART_REASONS.remove(0);
            }
            RESTART_TIMES.add(now);
            RESTART_REASONS.add(stamp + " " + reason);
            while (RESTART_TIMES.size() > RESTART_HISTORY_MAX) {
                RESTART_TIMES.remove(0);
                RESTART_REASONS.remove(0);
            }
            n = hitungRestartBaru(RESTART_TIMES, now);
            while (!RESTART_JAM_TIMES.isEmpty()
                    && now - RESTART_JAM_TIMES.get(0) > RESTART_JAM_MS) {
                RESTART_JAM_TIMES.remove(0);
            }
            RESTART_JAM_TIMES.add(now);
            while (RESTART_JAM_TIMES.size() > 32) {
                RESTART_JAM_TIMES.remove(0);
            }
            nj = hitungRestartJendela(RESTART_JAM_TIMES, now, RESTART_JAM_MS);
        }
        simpanRiwayatRestartJam();
        boolean perJam = n < RESTART_WINDOW_MAX && nj >= RESTART_JAM_MAX;
        if (n >= RESTART_WINDOW_MAX || perJam) {
            int j = perJam ? nj : n;
            autoRestart = false;
            String tail = tailLog(14);
            setStatus("Restart berulang (" + j + "x dalam "
                    + (perJam ? "1 jam" : "5 mnt") + ") - dihentikan.\n"
                    + shorten(tail, 300));
            appendLog("[app] Restart berulang (" + j
                    + "x dalam " + (perJam ? "1 jam" : "5 mnt")
                    + ") - auto-restart dimatikan.");
            writeCrashLog("restart loop (" + j
                    + (perJam ? "x/1jam" : "x/5mnt") + ")");
            TgBackup.sendPenting(this, "Server restart berulang (" + j
                    + "x dalam " + (perJam ? "1 jam" : "5 menit")
                    + ") - auto-restart dimatikan.\n"
                    + ekorLogTelegram(tail, 600));

            akhiriEpisodeGagal(idEpisodaProsesAktif());
            return true;
        }
        return false;
    }

    static int hitungRestartBaru(java.util.List<Long> riwayat, long kini) {
        return hitungRestartJendela(riwayat, kini, RESTART_WINDOW_MS);
    }

    static int hitungRestartJendela(java.util.List<Long> riwayat, long kini,
            long jendelaMs) {
        int n = 0;
        for (long t : riwayat) {
            if (kini - t <= jendelaMs) {
                n++;
            }
        }
        return n;
    }

    public static String restartSummary() {
        synchronized (RESTART_TIMES) {
            int n = hitungRestartBaru(RESTART_TIMES, SystemClock.elapsedRealtime());
            if (n == 0 || RESTART_REASONS.isEmpty()) {
                return "";
            }
            String last = RESTART_REASONS.get(RESTART_REASONS.size() - 1);
            return "Restart: " + n + "x (terakhir " + last + ")";
        }
    }

    public static String crashLogText(Context ctx) {
        File f = new File(ctx.getFilesDir(), CRASH_LOG_NAME);
        if (!f.exists()) {
            return null;
        }
        try {
            return bacaCrashLogDariBerkas(f);
        } catch (Exception e) {
            // Audit 2995: gagal baca dibedakan dari
            // tak-ada-berkas lewat jejak di log.
            catatLog("[app] Gagal membaca crash log: "
                    + e.getClass().getSimpleName());
            return null;
        }
    }

    // Audit 3367: baca isi crash log lewat bukaan tervalidasi
    // (pola #3342, seperti semaikanLogDariBerkas) - isi target
    // tautan tanaman tak boleh tersedot ke /crashlog atau
    // Telegram. Aliran dibaca dari fd yang sudah tervalidasi
    // (bukaBacaAman), jadi loop readLine yang sama seperti dulu
    // - keluaran (termasuk normalisasi CRLF dan newline akhir)
    // identik dengan dulu; yang berubah hanya bukaannya.
    static String bacaCrashLogDariBerkas(File f) throws java.io.IOException {
        try (java.io.RandomAccessFile raf = bukaBacaAman(f);
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                                new java.io.FileInputStream(raf.getFD()),
                                StandardCharsets.UTF_8))) {
            // Audit 3586: cap total + per baris - berkas
            // tanaman ratusan MB tak menyedot memori.
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = bacaBarisBatas(r, 8192)) != null) {
                sb.append(line).append('\n');
                if (sb.length() >= 512_000) {
                    sb.append("[crash log dipotong]\n");
                    break;
                }
            }
            return sb.toString();
        }
    }

    // Audit 3367: tulis crash log lewat jalur tervalidasi pola
    // #3342 - logFileAman dulu (tautan tanaman dihapus, seperti
    // flushLogFileLocked), lalu bukaTulisAman (validasi bukaan +
    // potong sesudah validasi). Tautan yang ditanam ulang di
    // antara keduanya tetap tertangkap bukaanCocok, target utuh.
    static void tulisCrashLogKeBerkas(File f, String body)
            throws java.io.IOException {
        if (!logFileAman(f)) {
            throw new java.io.IOException(
                    "Crash log tak aman - tautan tanaman?");
        }
        try (java.io.RandomAccessFile raf = bukaTulisAman(f)) {
            raf.write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void writeCrashLog(String reason) {
        try {
            String stamp;
            stamp = LOG_TS.get().format(tanggalLog());

            String ekor = tailLog(100);
            String body = "=== " + stamp + " [" + reason + "] ===\n"
                    + (LogActivity.butuhSamaran(ekor) ? LogActivity.samarkanLog(ekor) : ekor) + "\n";
            // Audit 3367: tulis lewat jalur tervalidasi pola #3342 -
            // FileOutputStream(..., false) mentah memotong target
            // tautan tanaman di getFilesDir()/crash-last.log.
            tulisCrashLogKeBerkas(new File(getFilesDir(), CRASH_LOG_NAME), body);
        } catch (Exception e) {
            // Audit 2995: kegagalan menulis crash log
            // tak lagi senyap - crash-nya nyata, yang
            // gagal hanya pencatatannya, dan itu wajib
            // berjejak agar /crashlog yang kosong tak
            // dibaca sebagai "tidak pernah crash".
            try {
                appendLog("[app] Gagal menulis crash log (" + reason + "): "
                        + e.getClass().getSimpleName());
            } catch (Exception ignored) {
            }
        }
    }

    private void pumpOutput(Process p) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            // Audit 3362: baca berbatas (cap BATAS_BARIS_LOG) -
            // readLine() tanpa batas mematerialisasi baris utuh
            // dulu; URI request sampai 65.534 bita (hyper
            // MAX_URI_LEN) lolos ke log sebagai satu baris.
            while ((line = bacaBarisBerbatas(reader, BATAS_BARIS_LOG)) != null) {

                // Audit 2780: keluaran proses tak lagi disimpan
                // mentah - baris yang memuat pola rahasia disamarkan
                // dulu (gerbang yang sama seperti crash-log dan ekor
                // Telegram). Yang masuk log selalu versi aman.
                // Audit 3443: klasifikasi hint di bawah tak lagi
                // membaca baris mentah - gema request disaring
                // dulu, sisanya diklasifikasi di atas versi aman.
                String aman = LogActivity.butuhSamaran(line)
                        ? LogActivity.samarkanLog(line) : line;
                long kini = SystemClock.elapsedRealtime();
                String hintLogin = null;
                if (bolehHintLogin(kini, loginHintTerakhirElapsed)
                        && bolehPindaiLogin(kini, loginPindaiTerakhirElapsed)) {
                    loginPindaiTerakhirElapsed = kini;
                    hintLogin = hintLoginUntukBaris(line, aman);
                }
                // Audit 3000: dua pola TLS dipisah dari
                // noise mutlak - bentuk barisnya sama
                // untuk derau probe sendiri dan kegagalan
                // klien lokal sungguhan, jadi ditahan
                // berjenjang, bukan dibuang semua.
                boolean noiseTls = line.contains("CertificateUnknown")
                        || line.contains("tls handshake with 127.0.0.1");
                boolean noise = noiseTls
                        || line.contains("Detected TLS-enabled liftoff")
                        || line.contains("unsupported flags DT_FLAGS_1")
                        || line.contains("Shield has enabled a default HSTS policy");
                if (hintLogin != null) {

                    loginHintTerakhirElapsed = kini;
                    if (noise) {
                        appendLog(hintLogin);
                    } else {
                        appendLog(aman);
                        appendLog(hintLogin);
                    }
                    continue;
                }

                if (noiseTls) {
                    if (bolehLogNoiseTls(kini, tlsNoiseTerakhirElapsed)) {
                        tlsNoiseTerakhirElapsed = kini;
                        int tertahan = tlsNoiseTertahan;
                        tlsNoiseTertahan = 0;
                        appendLog(tertahan > 0
                                ? aman + " (" + tertahan + " baris handshake"
                                        + " TLS serupa disembunyikan sejak"
                                        + " catatan terakhir)"
                                : aman);
                    } else {
                        tlsNoiseTertahan++;
                    }
                    continue;
                }
                if (noise) {
                    continue;
                }
                appendLog(aman);
            }
        } catch (Exception ignored) {
        } finally {

            if (pembacaOutput == Thread.currentThread()) {
                pembacaOutput = null;
            }
        }
    }

    private static final int LOG_FILE_FLUSH_CHARS = 16 * 1024;
    private static final StringBuilder logFileBuf = new StringBuilder();
    private static final Object LOG_FILE_LOCK = new Object();

    private static java.util.Date tanggalLog() {
        java.util.Date tgl = LOG_TGL.get();
        tgl.setTime(System.currentTimeMillis());
        return tgl;
    }

    private static final ThreadLocal<java.util.Date> LOG_TGL =
            new ThreadLocal<java.util.Date>() {
                @Override protected java.util.Date initialValue() {
                    return new java.util.Date();
                }
            };

    private static String tulisBarisLog(String line) {

        String stamp;
        synchronized (logBuffer) {
            // Cap diformat DI DALAM kunci (Audit 776): di luar kunci, dua
            // thread bisa masuk buffer dengan urutan cap terbalik.
            // Audit 1481: tanggal kini lewat tanggalLog() (dulu badan
            // helper itu disalin mentah di sini).
            stamp = LOG_TS.get().format(tanggalLog());

            logBuffer.append(stamp).append(' ').append(line).append('\n');
            totalBarisLog++;
            pangkasBufferTerkunci();
            logVer++;
        }
        return stamp;
    }

    private static void tulisKeBerkasLog(String stamp, String line) {
        synchronized (LOG_FILE_LOCK) {
            if (logFile == null) {
                return;
            }
            logFileBuf.append(stamp).append(' ').append(line).append('\n');
            if (logFileBuf.length() >= LOG_FILE_FLUSH_CHARS) {
                flushLogFileLocked();
            }
        }
    }

    static final int BATAS_BARIS_LOG = 8192;

    // Audit 3362: penanda yang sama dipakai potongBarisLog dan
    // bacaBarisBerbatas - satu literal, supaya baris yang dipotong
    // saat dibaca tersimpan identik dengan yang dipotong saat
    // disimpan.
    static final String PENANDA_BARIS_DIPOTONG = " …[baris dipotong]";

    static String potongBarisLog(String line) {
        if (line == null || line.length() <= BATAS_BARIS_LOG) {
            return line;
        }
        String potong = line.substring(0, BATAS_BARIS_LOG);
        // Jangan belah pasangan surrogate di batas potong (Audit 778),
        // mengikuti pola potongPesanGalat.
        if (Character.isHighSurrogate(potong.charAt(potong.length() - 1))) {
            potong = potong.substring(0, potong.length() - 1);
        }
        return potong + PENANDA_BARIS_DIPOTONG;
    }

    // Audit 3362: baca SATU baris dengan cap - readLine() tanpa
    // batas mematerialisasi baris utuh dulu (bukti: URI request
    // sampai 65.534 bita lolos hyper MAX_URI_LEN, jauh di atas cap
    // 8.192 - lihat pesan commit). Sisa baris yang melewati cap
    // dibuang sampai '\n'/EOF, jadi alokasi per baris tetap
    // berbatas walau proses mencetak tanpa henti. Baris normal
    // (termasuk CRLF dan baris terakhir tanpa '\n') tak berubah;
    // '\r' telanjang di tengah aliran diperlakukan sebagai isi,
    // bukan pemisah (beda dari readLine - stdout vaultwarden di
    // Linux memakai '\n'). Bila dipotong, hasil memakai penanda
    // yang sama seperti potongBarisLog, supaya baris tersimpan
    // identik dengan dulu (potongBarisLog di appendLog
    // menerapkannya idempoten).
    static String bacaBarisBerbatas(java.io.Reader reader, int batas)
            throws java.io.IOException {
        if (reader == null || batas <= 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder(batas < 8192 ? batas : 8192);
        boolean potong = false;
        boolean adaIsi = false;
        int c;
        while ((c = reader.read()) != -1) {
            if (c == '\n') {
                break;
            }
            adaIsi = true;
            if (!potong && sb.length() < batas) {
                sb.append((char) c);
            } else {
                potong = true;
            }
        }
        if (c == -1 && !adaIsi) {
            return null;
        }
        if (!potong) {
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\r') {
                sb.setLength(sb.length() - 1);
            }
            return sb.toString();
        }
        String inti = sb.toString();
        if (Character.isHighSurrogate(inti.charAt(inti.length() - 1))) {
            inti = inti.substring(0, inti.length() - 1);
        }
        return inti + PENANDA_BARIS_DIPOTONG;
    }

    private void appendLog(String line) {
        if (line == null) {
            return;
        }
        line = potongBarisLog(line);
        String stamp = tulisBarisLog(line);
        tulisKeBerkasLog(stamp, line);
    }

    private static void flushLogFile() {
        synchronized (LOG_FILE_LOCK) {
            flushLogFileLocked();
        }
    }

    // Audit 3342: kanonik SAJA, tanpa syarat jenis berkas - sama
    // dengan (kanon induk + nama berkas) berarti komponen akhir
    // bukan tautan (induk bersymlink sudah dinormalisasi kanon
    // induk). Dipakai logFileAman untuk membedakan tautan tanaman
    // (boleh dihapus) dari direktori/FIFO (Audit 3325: gagal
    // tertutup, tak disentuh).
    static boolean logFileKanonikSama(File f) {
        if (f == null) {
            return false;
        }
        try {
            File induk = f.getParentFile();
            if (induk == null) {
                return true;
            }
            String harap = induk.getCanonicalPath()
                    + File.separator + f.getName();
            return f.getCanonicalPath().equals(harap);
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3342: cek kanonik MURNI (tanpa hapus) - inti
    // logFileAman yang dipakai ulang validasi bukaan: kanonik wajib
    // sama dengan (kanon induk + nama berkas); berkas yang belum ada
    // tetap lolos, yang sudah ada wajib berkas biasa.
    // Audit 3325: kanonik sama belum berarti berkas biasa -
    // direktori/FIFO/socket bernama vaultwarden.log lolos tanpa cek
    // ini, lalu FileOutputStream gagal EISDIR (log berkas mati
    // diam-diam) atau malah memblokir di FIFO sambil memegang
    // LOG_FILE_LOCK. Berkas yang sudah ada tapi bukan berkas biasa
    // ditolak fail-closed (buffer dipertahankan, pola 2564).
    // Berbeda dari logFileAman, tautan tanaman TIDAK dihapus di sini -
    // pemanggil pasca-buka tak boleh percaya jalur yang baru
    // dibersihkan sementara fd-nya sudah terikat ke target tautan.
    static boolean logFileKanonikCocok(File f) {
        if (f == null) {
            return false;
        }
        try {
            File induk = f.getParentFile();
            if (induk == null) {
                return true;
            }
            return logFileKanonikSama(f)
                    && (!f.exists() || f.isFile());
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3342: catat identitas (device + inode) jalur SEBELUM
    // dibuka - pola Audit 2829 (FileShareProvider): stat sebelum buka
    // dicocokkan dengan fstat fd sesudah buka, jadi penukaran tautan
    // atau rename di antara cek dan buka tertangkap. Di JVM unit test
    // (Os stub) dan bila stat gagal, mengembalikan null dan validasi
    // bukaan jatuh ke cek kanonik murni.
    static long[] statJalurBukaan(File f) {
        try {
            android.system.StructStat s =
                    android.system.Os.stat(f.getCanonicalPath());
            return new long[]{s.st_dev, s.st_ino};
        } catch (Exception ignored) {
            return null;
        }
    }

    // Audit 3342: validasi BUKAAN, bukan jalur - fd yang dibuka wajib
    // tetap menunjuk berkas yang sama dengan yang dicatat sebelum
    // buka (identitas device+inode, bila stat tersedia) dan jalurnya
    // wajib tetap kanonik + berkas biasa sesudah buka. Syarat isFile
    // (bukan !exists) menutup trik cabut-tautan-sesudah-buka: fd yang
    // dibuka lewat tautan lalu tautannya dicabut tetap fd target.
    // Hard link ke target tak tertangkap cara ini (inode sama) -
    // batas yang sama dengan logFileAman; di Android
    // protected_hardlinks menolak hard link ke berkas yang tak bisa
    // ditulis penyerang.
    static boolean bukaanCocok(File f, java.io.FileDescriptor fd,
            long[] stat) {
        if (f == null || fd == null) {
            return false;
        }
        try {
            if (!f.isFile()) {
                return false;
            }
            if (!logFileKanonikSama(f)) {
                return false;
            }
            if (stat != null) {
                android.system.StructStat sfd =
                        android.system.Os.fstat(fd);
                if (sfd.st_dev != stat[0] || sfd.st_ino != stat[1]) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3342: pastikan berkas tujuan ada sebagai berkas biasa
    // SEBELUM stat - createNewFile atomik (O_EXCL, tak mengikuti
    // tautan): tautan yang ditanam ulang sesudah logFileAman membuat
    // createNewFile gagal, dan stat/bukaan sesudahnya tetap
    // menangkapnya; berkas segar yang berhasil dibuat dicatat
    // identitasnya sehingga penukaran sesudahnya pun tertangkap.
    // Gagal diam-diam bukan vonis - pemanggil tetap lanjut ke buka
    // dan validasi bukaan yang memutuskan.
    static void siapkanBukaanAman(File f) {
        try {
            f.createNewFile();
        } catch (Exception ignored) {
        }
    }

    // Audit 3342: buka berkas untuk tambah (append) dengan validasi
    // bukaan - tautan yang ditanam ulang di antara cek dan buka
    // tertangkap sesudah buka (fd dicek, bukan jalur): bukaan yang
    // tak cocok ditutup tanpa satu baris pun tertulis ke target
    // tautan, lalu gagal-tertutup. Append tak memotong isi saat
    // buka, jadi penundaan validasi sampai sesudah buka aman.
    static java.io.FileOutputStream bukaAppendAman(File f)
            throws java.io.IOException {
        siapkanBukaanAman(f);
        long[] stat = statJalurBukaan(f);
        java.io.FileOutputStream fos =
                new java.io.FileOutputStream(f, true);
        if (!bukaanCocok(f, fos.getFD(), stat)) {
            try {
                fos.close();
            } catch (Exception ignored) {
            }
            throw new java.io.IOException(
                    "Bukaan log tak cocok - tautan tanaman?");
        }
        return fos;
    }

    // Audit 3342: buka berkas untuk tulis-ulang dengan validasi
    // bukaan - RandomAccessFile "rw" TAK memotong isi saat buka
    // (berbeda dari FileOutputStream(false)), jadi pemotongan baru
    // dilakukan sesudah validasi (setLength(0) pada fd yang sudah
    // tervalidasi, bukan pada jalur). Tautan tanaman: bukaan ditolak
    // sebelum setLength, target utuh.
    static java.io.RandomAccessFile bukaTulisAman(File f)
            throws java.io.IOException {
        siapkanBukaanAman(f);
        long[] stat = statJalurBukaan(f);
        java.io.RandomAccessFile raf =
                new java.io.RandomAccessFile(f, "rw");
        if (!bukaanCocok(f, raf.getFD(), stat)) {
            try {
                raf.close();
            } catch (Exception ignored) {
            }
            throw new java.io.IOException(
                    "Bukaan log tak cocok - tautan tanaman?");
        }
        raf.setLength(0);
        return raf;
    }

    // Audit 3342: buka berkas untuk baca dengan validasi bukaan -
    // isi target tautan tak boleh tersedot ke buffer log (semaian)
    // atau tersalin ke berkas log (rotasi); bukaan yang tak cocok
    // ditutup sebelum satu bita pun dibaca.
    static java.io.RandomAccessFile bukaBacaAman(File f)
            throws java.io.IOException {
        long[] stat = statJalurBukaan(f);
        java.io.RandomAccessFile raf =
                new java.io.RandomAccessFile(f, "r");
        if (!bukaanCocok(f, raf.getFD(), stat)) {
            try {
                raf.close();
            } catch (Exception ignored) {
            }
            throw new java.io.IOException(
                    "Bukaan log tak cocok - tautan tanaman?");
        }
        return raf;
    }

    // Audit 3308: penjaga #3266 hanya jalan saat start - symlink
    // yang ditanam sesudah start diikuti tiap flush. Cek ulang
    // kanonik di tiap flush lewat logFileAman: kanon wajib sama
    // dengan (kanon induk + nama berkas); tautan tanaman dihapus
    // (delete() pada symlink hanya menghapus tautan, bukan target)
    // lalu lanjut sebagai berkas biasa. Bila kanon tak bisa dibaca
    // atau hapus gagal, fail-closed: jangan tulis (buffer
    // dipertahankan untuk flush berikut, pola Audit 2564).
    static boolean logFileAman(File f) {
        if (f == null) {
            return false;
        }
        try {
            if (logFileKanonikCocok(f)) {
                return true;
            }
            // Audit 3342: hanya tautan yang boleh dihapus - kanonik
            // tak sama berarti komponen akhir tautan; berkas yang
            // kanoniknya sama tapi bukan berkas biasa (direktori/
            // FIFO, Audit 3325) tetap gagal-tertutup dan tak
            // disentuh, seperti sebelum perbaikan ini.
            if (!logFileKanonikSama(f)) {
                if (!f.delete()) {
                    return false;
                }
                // Audit 3324: penjaga dipakai ulang untuk .tmp/.tmp2
                // di rotasiLewatTmp - nama berkas di baris log wajib
                // nama yang dihapus, bukan selalu vaultwarden.log.
                catatLog("[app] Tautan " + f.getName() + " tanaman"
                        + " dihapus - log ditulis ke berkas biasa.");
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    static void pindahLogFile(File baru) {
        // Audit 3266: vaultwarden.log tanaman (symlink) membuat tiap
        // flush menambahi berkas target + ekor target terbaca ke
        // buffer log - kanon wajib sama dengan (kanon induk + nama
        // berkas); bila tidak, komponen akhirnya adalah tautan.
        // Tautannya dihapus (delete() pada symlink hanya menghapus
        // tautan, bukan target) lalu lanjut sebagai berkas biasa.
        // Kanon induk dipakai di kedua sisi supaya induk bersymlink
        // tak salah vonis. Bila kanon tak bisa dibaca atau hapus
        // gagal, fail-closed: pindah dibatalkan (logFile lama
        // dipertahankan, seperti pola Audit 3265).
        if (baru != null && !logFileAman(baru)) {
            synchronized (LOG_FILE_LOCK) {
                flushLogFileLocked();
            }
            return;
        }
        synchronized (LOG_FILE_LOCK) {
            File lama = logFile;
            flushLogFileLocked();
            if (lama != null && baru != null && !lama.equals(baru)
                    && logFileBuf.length() > 0) {
                logFileBuf.setLength(0);
                logFileBuf.append("[app] Baris log folder data sebelumnya"
                        + " dibuang saat pindah folder (flush terakhir"
                        + " ke berkas lama gagal).\n");
            }
            logFile = baru;
        }
        // Audit 2999: buffer kosong (proses aplikasi
        // baru) disemaikan dari ekor berkas log sesi
        // lalu agar bukti lintas-restart terjangkau
        // dari layar log//log/ekspor.
        if (baru != null) {
            semaikanLogDariBerkas(baru);
        }
    }

    static String ekorTeksLog(String isi, int maks) {
        if (isi == null || isi.isEmpty() || maks <= 0) {
            return "";
        }
        if (isi.length() <= maks) {
            return isi;
        }
        int mulai = isi.length() - maks;
        int nl = isi.indexOf('\n', mulai);
        if (nl >= 0 && nl + 1 < isi.length()) {
            mulai = nl + 1;
        }
        return isi.substring(mulai);
    }

    private static void semaikanLogDariBerkas(File f) {
        try {
            synchronized (logBuffer) {
                if (logBuffer.length() > 0) {
                    return;
                }
            }
            if (f == null || !f.isFile() || f.length() == 0) {
                return;
            }
            long len = f.length();
            int ambil = (int) Math.min(len, 120_000L);
            byte[] buf = new byte[ambil];
            // Audit 3342: baca lewat bukaan tervalidasi - tautan
            // yang ditanam ulang di antara cek dan buka tak boleh
            // menyedot ekor target ke buffer log.
            try (java.io.RandomAccessFile raf = bukaBacaAman(f)) {
                raf.seek(len - ambil);
                raf.readFully(buf);
            }
            String ekor = ekorTeksLog(
                    new String(buf, StandardCharsets.UTF_8), 100_000);
            if (ekor.isEmpty()) {
                return;
            }
            synchronized (logBuffer) {
                if (logBuffer.length() > 0) {
                    return;
                }
                logBuffer.append("[app] ==== Log sesi sebelumnya"
                        + " (dari berkas vaultwarden.log) ====\n");
                logBuffer.append(ekor);
                if (!ekor.endsWith("\n")) {
                    logBuffer.append('\n');
                }
                logBuffer.append("[app] ==== Akhir log sesi"
                        + " sebelumnya ====\n");
                logVer++;
            }
        } catch (Exception ignored) {
        }
    }

    private static void flushLogFileLocked() {
        if (logFileBuf.length() == 0) {
            return;
        }
        File f = logFile;
        if (f == null) {
            logFileBuf.setLength(0);
            return;
        }
        // Audit 3308: cek ulang kanonik tiap flush - symlink yang
        // ditanam sesudah start tak boleh diikuti; bila tak aman,
        // jangan tulis (buffer dipertahankan, pola Audit 2564).
        if (!logFileAman(f)) {
            return;
        }

        if (f.length() >= MAX_LOG_FILE) {
            File old = new File(f.getParentFile(), f.getName() + ".1");
            if (old.exists()) {
                old.delete();
            }
            boolean rotasiDarurat = false;
            if (!f.renameTo(old)) {
                rotasiDarurat = rotasiLewatTmp(f);
                if (!rotasiDarurat) {
                    // Audit 2630: rotasi gagal total -
                    // katup pengaman 2564 hidup di
                    // cabang catch penulisan yang tak
                    // terjangkau dari jalur ini, jadi
                    // terapkan batas yang sama di sini
                    // agar buffer tak tumbuh tanpa
                    // batas selama rotasi terus gagal.
                    if (logFileBuf.length() > MAX_LOG_FILE) {
                        logFileBuf.delete(0,
                                logFileBuf.length() - (int) MAX_LOG_FILE);
                    }
                    return;
                }
            }
            if (rotasiDarurat) {
                // Audit 2686: jalur tmp memasang isi
                // buffer sebagai berkas baru dan
                // riwayat lama hilang tanpa tersalin
                // ke .1 - tinggalkan baris penanda di
                // berkas baru agar hilangnya riwayat
                // tercatat, bukan diam-diam.
                // Audit 3342: penanda ditulis lewat bukaan
                // tervalidasi seperti tulis utama di bawah.
                try (java.io.OutputStreamWriter wp =
                        new java.io.OutputStreamWriter(
                                bukaAppendAman(f),
                                StandardCharsets.UTF_8)) {
                    wp.write("[app] Rotasi lewat jalur darurat:"
                            + " riwayat log sebelumnya dibuang"
                            + " tanpa tersalin ke berkas .1.\n");
                } catch (Exception ignored) {
                }
            }
        }
        // Audit 3342: tulis lewat bukaan tervalidasi - tautan yang
        // ditanam ulang di antara cek logFileAman dan buka tertangkap
        // sesudah buka; bukaan yang tak cocok melempar ke catch
        // Audit 2564 di bawah dan buffer dipertahankan.
        try (java.io.OutputStreamWriter w = new java.io.OutputStreamWriter(
                bukaAppendAman(f), StandardCharsets.UTF_8)) {
            w.write(logFileBuf.toString());
        } catch (Exception ignored) {
            // Audit 2564: penulisan gagal (disk penuh dsb.) -
            // buffer DIPERTAHANKAN agar barisnya dicoba lagi pada
            // flush berikutnya, bukan hilang diam-diam seperti
            // sebelumnya. Katup pengaman: bila kegagalan berlarut
            // sampai buffer melampaui batas berkas, buang bagian
            // tertua agar memori tak tumbuh tanpa batas.
            if (logFileBuf.length() > MAX_LOG_FILE) {
                logFileBuf.delete(0, logFileBuf.length() - (int) MAX_LOG_FILE);
            }
            return;
        }
        logFileBuf.setLength(0);
    }

    static boolean rotasiLewatTmp(File f) {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        // Audit 3324: tmp dibuka truncate (FileOutputStream
        // mengikuti symlink) tanpa cek kanonik - tautan tanaman
        // ke db.sqlite3 akan tertimpa teks log. Cek logFileAman
        // dulu seperti f di flushLogFileLocked: tautan dihapus
        // lalu lanjut sebagai berkas biasa, tmp yang belum ada
        // tetap lolos; bila tak aman, gagal-tertutup dan buffer
        // dipertahankan (pola Audit 2564).
        if (!logFileAman(tmp)) {
            return false;
        }
        // Audit 3342: tmp ditulis lewat bukaan tervalidasi
        // (RandomAccessFile "rw" + setLength(0) sesudah validasi) -
        // FileOutputStream(false) memotong target tautan SAAT buka,
        // sebelum validasi apa pun sempat jalan.
        try (java.io.RandomAccessFile raf = bukaTulisAman(tmp)) {
            raf.write(logFileBuf.toString().getBytes(
                    StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
        if (!tmp.renameTo(f)) {
            // Audit 2631: jangan potong berkas live
            // sebelum salinan pengganti utuh -
            // salin dulu ke tmp kedua, baru tukar
            // di langkah terakhir. Salinan yang
            // putus di tengah meninggalkan berkas
            // live apa adanya dan buffer utuh,
            // bukan parsial yang tertempel ulang
            // seluruh buffer pada flush berikutnya.
            File tmp2 = new File(f.getParentFile(),
                    f.getName() + ".tmp2");
            // Audit 3324: salinan kedua juga dibuka truncate -
            // cek kanonik yang sama sebelum dibuka; gagal
            // tertutup bila tmp2 tak aman.
            if (!logFileAman(tmp2)) {
                tmp2.delete();
                return false;
            }
            // Audit 3342: salinan kedua lewat bukaan tervalidasi di
            // kedua sisi - tmp dibaca dan tmp2 ditulis hanya bila
            // fd-nya cocok dengan jalur yang dicek.
            try (java.io.RandomAccessFile asal = bukaBacaAman(tmp);
                    java.io.RandomAccessFile salin =
                            bukaTulisAman(tmp2)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = asal.read(b)) != -1) {
                    salin.write(b, 0, n);
                }
            } catch (Exception e) {
                tmp2.delete();
                return false;
            }
            if (!tmp2.renameTo(f)) {
                // Audit 2648: jangan hapus f - pola
                // lama menghapus f lalu mencoba
                // rename kedua; bila itu pun gagal,
                // isi lama hilang walau fungsi
                // mengaku gagal dan komentar 2631
                // menjanjikan berkas live utuh.
                // Kini f digeser ke tmp3 dulu dan
                // dipulihkan bila tukar kedua
                // gagal; f bukan berkas biasa
                // (mis. folder penghalang) tak
                // disentuh sama sekali.
                if (!f.isFile()) {
                    tmp2.delete();
                    return false;
                }
                File tmp3 = new File(f.getParentFile(),
                        f.getName() + ".tmp3");
                // Audit 3324: tmp3 sengaja tak dicek logFileAman -
                // ia tak pernah dibuka tulis, hanya target
                // renameTo (rename mengganti tautan tujuan itu
                // sendiri tanpa mengikuti targetnya); delete()
                // di bawah hanya menghapus tautan, bukan target.
                tmp3.delete();
                if (!f.renameTo(tmp3)) {
                    tmp2.delete();
                    return false;
                }
                if (tmp2.renameTo(f)) {
                    tmp3.delete();
                } else {
                    // Audit 2667: hasil rename
                    // pemulihan dulu dibuang -
                    // kegagalannya membuat isi
                    // lama terdampar di tmp3 dan
                    // f hilang dari namanya.
                    // Kini pulihkan lewat
                    // salinan bila rename pun
                    // gagal; tmp3 hanya dihapus
                    // sesudah f utuh lagi, dan
                    // dibiarkan sebagai cadangan
                    // terakhir bila salinan
                    // juga gagal.
                    if (!tmp3.renameTo(f)) {
                        boolean pulih = false;
                        // Audit 3342: salin pulih lewat bukaan
                        // tervalidasi di kedua sisi - f dibuka
                        // tulis-ulang seperti tmp di atas (situs
                        // sekelas yang tak disebut issue, ditemukan
                        // saat memperbaiki), tmp3 dibaca tervalidasi.
                        try (java.io.RandomAccessFile asal =
                                bukaBacaAman(tmp3);
                                java.io.RandomAccessFile salin =
                                bukaTulisAman(f)) {
                            byte[] b =
                                new byte[64 * 1024];
                            int n;
                            while ((n = asal.read(b))
                                    != -1) {
                                salin.write(b, 0, n);
                            }
                            pulih = true;
                        } catch (Exception e) {
                            pulih = false;
                        }
                        if (pulih) {
                            tmp3.delete();
                        }
                    }
                    tmp2.delete();
                    return false;
                }
            }
        }
        tmp.delete();
        logFileBuf.setLength(0);
        return true;
    }

    static boolean bolehLogTickNetralJam(int n) {
        return n == 1 || (n > 0 && n % 30 == 0);
    }

    static boolean jamDiLuarMasaSertifikat(java.io.File ca) {
        if (ca == null || !ca.isFile()) {
            return false;
        }
        if (TlsCert.daysLeft(ca) == -2) {
            return true;
        }
        java.io.File daun = new java.io.File(ca.getParentFile(), "cert.pem");
        return daun.isFile() && TlsCert.daysLeft(daun) == -2;
    }

    static boolean pingMilikEpisodeSama(Process diukur, Process sekarang,
            int epDiukur, int epSekarang) {
        return diukur != null && diukur == sekarang
                && epDiukur >= 0 && epDiukur == epSekarang;
    }

    private void checkHealthOnce(Process pCek, int epCek) {
        if (!pingMilikEpisodeSama(pCek, process, epCek, idEpisodaProsesAktif())) {
            return;
        }
        peringatkanIpBerubah();
        tegakkanTokenBerubah();
        HasilPing h = pingRinci(this);

        if (!pingMilikEpisodeSama(pCek, process, epCek, idEpisodaProsesAktif())) {
            return;
        }
        if (h.sehat) {
            tickNetralJamBerturut.set(0);

            if (aliveRusakTapiConfigSehat(h.aliveCode, h.configCode)) {

                // Audit 1698: penghitung mode lain tak lagi
                // dinolkan di sini (kebijakan perbaruiPenghitung
                // Health) - dulu tick config-saja menghapus
                // hitungan tak-merespon dan sebaliknya.
                int[] ph = perbaruiPenghitungHealth(1,
                        healthFails.get(), healthTcpLolos.get(),
                        configSajaBeruntun.get());
                healthFails.set(ph[0]);
                healthTcpLolos.set(ph[1]);
                configSajaBeruntun.set(ph[2]);
                int n = ph[2];
                if (n >= BATAS_CONFIG_SAJA_BERUNTUN) {
                    configSajaBeruntun.set(0);
                    // Audit 1643: cabang ini menolkan healthFails
                    // di tiap tick, jadi panggilan healthFail di
                    // bawah selalu mendarat di 1/3 dan blok
                    // restart-nya tak pernah terjangkau. Posisikan
                    // penghitung di ambang-1 agar kenaikan di
                    // healthFail mencapai ambang dan jalur
                    // restart sungguh berjalan.
                    // Audit 1654: gerbang kesempatan-kedua TCP di
                    // healthFail memakai healthTcpLolos, yang juga
                    // dinolkan cabang ini tiap tick — tanpa
                    // diposisikan juga, gerbang itu selalu
                    // mengembalikan "coba lagi (1/3)" selamanya
                    // (di skenario cabang ini proses hidup + TCP
                    // tersambung memang selalu benar). Posisikan
                    // di ambang-1 juga agar pemicu yang sudah
                    // terdiagnosis ini menuntaskan gerbangnya.
                    healthFails.set(2);
                    healthTcpLolos.set(2);
                    healthFail("DB rusak kumulatif (/alive 5xx tapi /api/config 200, "
                            + BATAS_CONFIG_SAJA_BERUNTUN + "x sejak sehat terakhir) — " + h.rincian, pCek);
                    return;
                }
                appendLog("[health] /alive 5xx tapi /api/config 200 (DB mungkin rusak,"
                        + " total ke-" + n + "/" + BATAS_CONFIG_SAJA_BERUNTUN + " sejak sehat terakhir).");
                return;
            }
            int[] ph0 = perbaruiPenghitungHealth(0,
                    healthFails.get(), healthTcpLolos.get(),
                    configSajaBeruntun.get());
            healthFails.set(ph0[0]);
            healthTcpLolos.set(ph0[1]);
            configSajaBeruntun.set(ph0[2]);
            return;
        }
        if (h.aliveCode == -1
                && jamDiLuarMasaSertifikat(caUntukHealthCheck(this))) {
            // Audit 2562: baris yang sama dulu ditulis pada SETIAP
            // tick selama jam rusak - dibatasi ke tick pertama dan
            // tiap 30 tick agar log tak banjir dan baris lain tak
            // tenggelam; pemeriksaan sertifikatnya tetap tiap tick.
            int nNetral = tickNetralJamBerturut.incrementAndGet();
            if (bolehLogTickNetralJam(nNetral)) {
                appendLog("[health] Pemeriksaan dilewati: jam STB berada sebelum masa"
                        + " berlaku sertifikat (" + h.rincian + ") - server dibiarkan jalan.");
            }
            return;
        }
        tickNetralJamBerturut.set(0);
        // Audit 1698: configSajaBeruntun tak dinolkan di sini -
        // lihat perbaruiPenghitungHealth.
        int[] ph2 = perbaruiPenghitungHealth(2,
                healthFails.get(), healthTcpLolos.get(),
                configSajaBeruntun.get());
        healthFails.set(ph2[0]);
        healthTcpLolos.set(ph2[1]);
        configSajaBeruntun.set(ph2[2]);
        healthFail("tidak merespon (" + h.rincian + ")", pCek);
    }

    static boolean restartIpBolehDiminta(int hitung, long sejakMs, long kiniMs,
            boolean healthAktif, boolean prosesHidup, String kini, String diminta) {
        return hitung >= 2 && sejakMs > 0 && kiniMs - sejakMs >= IP_STABIL_MS
                && healthAktif && prosesHidup
                && kini != null && !kini.isEmpty() && !kini.equals(diminta)
                && !"127.0.0.1".equals(kini);
    }

    // Audit 3444: rotasi token wajib mematikan token
    // lama - banner pasif di kedua Activity tak cukup.
    // Predikat murni: sidik token prefs vs sidik proses
    // yang sedang jalan (keduanya sudah dinormalisasi
    // sidikTokenAdmin; trim di sini hanya pengaman null).
    static boolean tokenBerubah(String sidikPrefs, String sidikRunning) {
        String p = sidikPrefs == null ? "" : sidikPrefs.trim();
        String r = sidikRunning == null ? "" : sidikRunning.trim();
        return !p.equals(r);
    }

    // Audit 3448: seam keputusan Start pada proses
    // hidup - Start dulu no-op untuk prosesnya (proses
    // hidup -> startServerAsync() TAK dipanggil), jadi
    // token baru yang tersimpan lewat jeda/impor tak
    // pernah diterapkan sampai Stop+Start manual.
    // Proses hidup + token berubah = Start wajib
    // me-restart (lewat penegakan Batch 1); proses mati
    // tak perlu - Start berikut memakai token baru dari
    // bangunEnv. Predikat murninya tokenBerubah (Audit
    // 3444); gerbang ini hanya menambah syarat hidup.
    static boolean startPerluRestartToken(boolean prosesHidup, String sidikPrefs,
            String sidikRunning) {
        return prosesHidup && tokenBerubah(sidikPrefs, sidikRunning);
    }

    // Audit 3444: gerbang minta-restart - cermin
    // restartIpBolehDiminta: hanya bila server jalan,
    // sidik berubah, dan restart untuk sidik ini belum
    // diminta (mencegah banjir restart tiap tick).
    static boolean restartTokenBolehDiminta(String sidikPrefs, String sidikRunning,
            boolean running, String sidikDiminta) {
        if (!running) {
            return false;
        }
        if (!tokenBerubah(sidikPrefs, sidikRunning)) {
            return false;
        }
        String p = sidikPrefs == null ? "" : sidikPrefs.trim();
        String d = sidikDiminta == null ? "" : sidikDiminta.trim();
        return !p.equals(d);
    }

    // Audit 3444: satu pintu penegakan restart token -
    // dipakai health tick (backstop bot/impor) dan loop
    // refresh MainActivity (menutup jendela hitungan
    // detik sesudah ganti di Settings). Gagal minta ->
    // penanda dibersihkan agar tick berikut mencoba lagi.
    // Audit 3564: penanda kedaluwarsa sesudah TTL -
    // trampolin exact (+2 dtk) dan cadangannya (+90 dtk)
    // jauh di bawah TTL, jadi kedaluwarsa berarti
    // penyerahan restart benar-benar gugur.
    static boolean penandaRestartTokenKedaluwarsa(long dimintaPada,
            long kiniElapsed) {
        return dimintaPada <= 0 || kiniElapsed < dimintaPada
                || kiniElapsed - dimintaPada >= TTL_PENANDA_RESTART_TOKEN_MS;
    }

    // Audit 3564: trampolin gugur di AlarmReceiver
    // membersihkan penanda seketika, tak menunggu TTL.
    static void bersihkanPenandaRestartToken() {
        synchronized (KUNCI_RESTART_TOKEN) {
            tokenRestartDiminta = "";
            tokenRestartDimintaPada = 0;
        }
    }

    // Audit 3582: klaim atomik - pemanggil bersamaan
    // (health tick, loop refresh, Settings) hanya satu
    // yang menang; yang kalah melihat penanda terpasang.
    static boolean klaimRestartToken(String sidikPrefs,
            String sidikRunning, boolean running, long kiniElapsed) {
        synchronized (KUNCI_RESTART_TOKEN) {
            if (!tokenRestartDiminta.isEmpty()
                    && penandaRestartTokenKedaluwarsa(
                            tokenRestartDimintaPada, kiniElapsed)) {
                tokenRestartDiminta = "";
                tokenRestartDimintaPada = 0;
            }
            if (!restartTokenBolehDiminta(sidikPrefs, sidikRunning,
                    running, tokenRestartDiminta)) {
                return false;
            }
            tokenRestartDiminta = sidikPrefs == null ? ""
                    : sidikPrefs.trim();
            tokenRestartDimintaPada = kiniElapsed;
            return true;
        }
    }

    static boolean mintaRestartTokenBilaBerubah(Context ctx, String sidikPrefs,
            String sidikRunning, boolean running) {
        if (ctx == null || !klaimRestartToken(sidikPrefs, sidikRunning,
                running, android.os.SystemClock.elapsedRealtime())) {
            return false;
        }
        catatLog("[app] Token admin berubah - server di-restart otomatis agar token lama mati.");
        if (!restart(ctx)) {
            bersihkanPenandaRestartToken();
            catatLog("[app] Restart karena token admin berubah gagal diminta;"
                    + " akan dicoba lagi di tick berikut.");
            return false;
        }
        return true;
    }

    // Audit 3444: backstop health tick - token yang
    // berubah lewat bot/impor (tanpa lewat UI) tetap
    // menutup token lama paling lambat satu tick.
    private void tegakkanTokenBerubah() {
        try {
            if (!running) {
                return;
            }
            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            String sidikPrefs = sidikTokenAdmin(TgBackup.amanString(sp, KEY_ADMIN_TOKEN, ""));
            mintaRestartTokenBilaBerubah(getApplicationContext(), sidikPrefs,
                    runningAdminToken, true);
        } catch (Exception ignored) {
        }
    }

    private void peringatkanIpBerubah() {
        try {
            if (!running || runningLanHost == null || runningLanHost.isEmpty()) {
                return;
            }
            String kini = lanHost();
            if (kini == null || kini.isEmpty() || kini.equals(runningLanHost)) {
                ipBaruKandidat = "";
                ipBaruHitung = 0;
                ipRestartDiminta = "";
                ipBaruSejak = 0;
                return;
            }
            if ("127.0.0.1".equals(kini)) {
                ipBaruKandidat = "";
                ipBaruHitung = 0;
                ipBaruSejak = 0;
                if (!ipMatiDiperingatkan) {
                    ipMatiDiperingatkan = true;
                    // Audit 3382: diagnosis jujur - LAN hanya-IPv6
                    // bukan "semua antarmuka turun" (lihat bangunEnv).
                    appendLog(pesanLanMati(collectIps()));
                }
                return;
            }
            ipMatiDiperingatkan = false;
            if (kini.equals(ipBaruKandidat)) {
                ipBaruHitung++;
            } else {
                ipBaruKandidat = kini;
                ipBaruHitung = 1;
                ipBaruSejak = SystemClock.elapsedRealtime();
            }
            if (!kini.equals(ipBerubahDiperingatkan)) {
                ipBerubahDiperingatkan = kini;
                appendLog("[app] IP LAN berubah (" + runningLanHost + " -> " + kini + "):"
                        + " DOMAIN server masih menunjuk IP lama."
                        + " Server di-restart otomatis bila IP baru stabil.");
                TgBackup.sendMessage(this, "IP LAN berubah (" + runningLanHost + " -> " + kini + ")."
                        + " Server di-restart otomatis agar tautan memakai IP baru.");
            }
            if (restartIpBolehDiminta(ipBaruHitung, ipBaruSejak,
                    SystemClock.elapsedRealtime(), healthActive, isProcessAlive(),
                    kini, ipRestartDiminta)) {
                ipBaruKandidat = "";
                ipBaruHitung = 0;
                ipBaruSejak = 0;
                appendLog("[health] IP baru stabil - restart agar DOMAIN ikut IP baru.");
                if (restart(getApplicationContext())) {
                    ipRestartDiminta = kini;
                } else {
                    appendLog("[app] Restart karena IP baru gagal diminta;"
                            + " akan dicoba lagi sesudah IP terbaca stabil.");
                }
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 1574: proses yang boleh dibunuh healthFail
    // hanyalah proses episode yang dicek checkHealthOnce
    // — potret field hidup bisa menunjuk proses BARU
    // yang lahir sesudah cek kedua (crash + Start cepat).
    static boolean prosesBolehDibunuh(Process semasa, Process dicek) {
        return semasa != null && semasa == dicek;
    }

    // Audit 3587: vonis health hanya berlaku bila tak ada
    // Stop sejak pemeriksaan dimulai - Stop menaikkan
    // nomorStop dan mematikan healthActive.
    static boolean healthMasihBerlaku(boolean healthAktif,
            long nomorStopAwal, long nomorStopKini) {
        return healthAktif && nomorStopAwal == nomorStopKini;
    }

    private void healthFail(String reason, Process pCek) {

        if (!healthActive) {
            return;
        }
        final long nomorStopAwal = nomorStop.get();
        int gagal = healthFails.incrementAndGet();
        appendLog("[health] /alive gagal: " + reason + " (ke-" + gagal + "/3)");
        if (gagal >= 3) {

            boolean prosesHidup = process != null && alive(process);
            boolean tcpOk = tcpTersambung(portLoopback());
            if (prosesHidup && tcpOk) {
                int lolos = healthTcpLolos.incrementAndGet();
                if (beriKesempatanTcp(lolos)) {
                    appendLog("[health] 3x gagal tapi port masih tersambung"
                            + " - server TIDAK dihentikan, coba lagi (" + lolos + "/"
                            + BATAS_KESEMPATAN_TCP + ").");
                    healthFails.set(2);
                    return;
                }
                // Audit 1662: teks lama menyebut "9x" — angka
                // yang tidak pernah terjadi di jalur mana pun
                // yang mencapai baris ini (DB-rusak: satu
                // panggilan healthFail sesudah 10 tick config;
                // tak-merespon: 5 panggilan). Tanpa angka palsu.
                appendLog("[health] /alive tetap gagal tapi TCP hidup"
                        + " - dianggap gantung, server dihentikan.");
            }

            // Audit 3587: Stop yang tiba selagi cek TCP di
            // atas tak boleh ditimpa paksaan autoRestart,
            // riwayat pagar loop, dan jadwal restart.
            if (!healthMasihBerlaku(healthActive, nomorStopAwal,
                    nomorStop.get())) {
                appendLog("[health] Stop tiba di tengah cek"
                        + " kesehatan - restart dibatalkan.");
                return;
            }
            autoRestart = true;
            healthFails.set(0);
            healthTcpLolos.set(0);

            final Process p;
            boolean episodeBerubah;
            synchronized (KUNCI_PROSET) {
                // Audit 1574: verifikasi di dalam kunci yang
                // sama dengan kelahiran proses — atomik
                // terhadap pergantian proses.
                episodeBerubah = !prosesBolehDibunuh(process, pCek);
                p = episodeBerubah ? null : process;
                if (p != null) {
                    tandaiStopDisengaja(p);
                }
                if (!episodeBerubah) {
                    running = false;
                    resetPenandaJalan();
                }
            }
            if (episodeBerubah) {
                appendLog("[health] proses sudah berganti dari "
                        + "episode yang dicek - restart dibatalkan.");
                return;
            }
            setStatus("Server tidak sehat - restart otomatis.");
            appendLog("[health] gagal /alive beruntun melewati ambang"
                        + " - restart otomatis.");
            writeCrashLog("health ambang");
            TgBackup.sendMessage(this, "Server tidak sehat (gagal /alive beruntun) - restart otomatis.\n"
                    + ekorLogTelegram(tailLog(15), 500));
            if (p != null) {
                releaseWakeLock();

                try {
                    matikanProsesTegas(p, 5000);
                } finally {

                    lepasProses(p, null);
                    hapusTandaStop(p);
                }
            }

            // Audit 3587: cek ulang sesudah membunuh proses
            // (bisa bermenit) sebelum mencatat riwayat dan
            // menjadwalkan restart.
            if (!healthMasihBerlaku(healthActive, nomorStopAwal,
                    nomorStop.get())) {
                autoRestart = false;
                appendLog("[health] Stop tiba sesudah proses"
                        + " dimatikan - restart dibatalkan.");
                return;
            }
            if (recordRestart("health ambang")) {
                return;
            }

            scheduleRestart();
            return;
        }
    }

    private static volatile javax.net.ssl.SSLSocketFactory sslFactory;

    private static volatile long sslCaCap = -1L;

    private static final Object KUNCI_SSL = new Object();

    private static javax.net.ssl.SSLSocketFactory loopbackSslFactory(Context ctx) throws Exception {
        long cap = capCaAktif(ctx);
        javax.net.ssl.SSLSocketFactory f = sslFactory;
        if (f == null || cap != sslCaCap) {
            synchronized (KUNCI_SSL) {

                cap = capCaAktif(ctx);
                f = sslFactory;
                if (f == null || cap != sslCaCap) {
                    javax.net.ssl.SSLSocketFactory pinned = cobaPinnedCa(ctx);
                    if (pinned == null) {
                        throw new java.io.IOException(
                                "CA lokal tidak tersedia untuk health check.");
                    }
                    sslFactory = pinned;
                    sslCaCap = cap;
                    f = sslFactory;
                }
            }
        }
        return f;
    }

    private static final java.security.SecureRandom ACAK_SSL = new java.security.SecureRandom();

    static java.security.SecureRandom acakSsl() {
        return ACAK_SSL;
    }

    private static volatile long capCaStat = Long.MIN_VALUE;
    private static volatile long capCaNilai = 0L;

    private static volatile long capCaWaktu = 0;

    private static volatile long capCaBacaIsiWaktu = 0;

    static final long CAP_CA_BACA_ISI_MAKS_MS = 600_000;

    // Pintasan sidik berdasar stat (mtime+panjang) hanya boleh dipercaya
    // sebentar: dua CA berbeda bisa berbagi panjang & mtime terbaca yang
    // sama (resolusi mtime kasar), dan sidik lama akan menempel selamanya
    // karena tiap cek menyegarkan cap waktunya (Audit 844). Sesudah
    // CAP_CA_BACA_ISI_MAKS_MS isi berkas dibaca ulang walau stat sama.
    static boolean perluBacaIsiCa(boolean statSama, long umurBacaIsiMs) {
        return !statSama || umurBacaIsiMs >= CAP_CA_BACA_ISI_MAKS_MS;
    }

    static java.io.File caUntukHealthCheck(Context ctx) {
        try {
            if (ctx == null) return null;
            android.content.SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String dirTls = TgBackup.amanString(sp, KEY_TLS_DIR, "");
            java.io.File tercatat = (dirTls == null || dirTls.trim().isEmpty())
                    ? null : new java.io.File(dirTls, "ca.pem");
            String dataDir = TgBackup.amanString(sp, KEY_DATA_DIR, dataDirBawaanSegar());
            if (dataDir == null || dataDir.trim().isEmpty()) {
                dataDir = dataDirBawaanSegar();
            }
            return TgBackup.pilihCaKirim(tercatat,
                    new java.io.File(ctx.getFilesDir(), "tls/ca.pem"),
                    new java.io.File(dataDir, "tls/ca.pem"));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long capCaAktif(Context ctx) {

        long kini = SystemClock.elapsedRealtime();
        if (capCaStat != Long.MIN_VALUE && kini - capCaWaktu < 60_000) {
            return capCaNilai;
        }

        synchronized (KUNCI_SSL) {

        long kini2 = SystemClock.elapsedRealtime();
        if (capCaStat != Long.MIN_VALUE && kini2 - capCaWaktu < 60_000) {
            return capCaNilai;
        }
        try {
            java.io.File ca = caUntukHealthCheck(ctx);
            if (ca != null && ca.isFile()) {
                long stat = ca.lastModified() * 31 + ca.length();
                if (!perluBacaIsiCa(stat == capCaStat,
                        kini2 - capCaBacaIsiWaktu)) {

                    capCaWaktu = kini2;
                    return capCaNilai;
                }

                long h = stat;
                try (java.io.InputStream in = new java.io.FileInputStream(ca)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        for (int i = 0; i < n; i++) {
                            h = h * 31 + (buf[i] & 0xff);
                        }
                    }
                } catch (Exception ignored) {
                }
                capCaStat = stat;
                capCaNilai = h;
                capCaWaktu = kini2;
                capCaBacaIsiWaktu = kini2;
                return h;
            }
        } catch (Exception ignored) {
        }

        capCaStat = Long.MIN_VALUE;
        capCaNilai = 0L;
        capCaWaktu = kini2;
        return 0L;
        }
    }

    private static javax.net.ssl.SSLSocketFactory cobaPinnedCa(Context ctx) {
        try {
            if (ctx == null) return null;

            java.io.File ca = caUntukHealthCheck(ctx);
            if (ca == null || !ca.isFile()) return null;
            java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
            java.security.KeyStore ks = java.security.KeyStore.getInstance(
                    java.security.KeyStore.getDefaultType());
            ks.load(null, null);
            try (java.io.InputStream in = new java.io.FileInputStream(ca)) {
                int i = 0;
                for (java.security.cert.Certificate cert : cf.generateCertificates(in)) {
                    ks.setCertificateEntry("ca-" + (i++), cert);
                }
            }
            if (ksKosong(ks)) return null;
            javax.net.ssl.TrustManagerFactory tmf = javax.net.ssl.TrustManagerFactory.getInstance(
                    javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tmf.getTrustManagers(), acakSsl());

            return HttpsCompat.bungkusTls12(sc.getSocketFactory());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean ksKosong(java.security.KeyStore ks) {
        try {
            return !ks.aliases().hasMoreElements();
        } catch (Exception e) {
            return true;
        }
    }

    private static volatile long ipCacheTime = 0;
    private static volatile String ipCache = "";

    private static final Object IP_LOCK = new Object();

    static boolean ipCacheSegar(long kini, long cacheTime, String cache) {
        return cache != null && !cache.isEmpty() && kini >= cacheTime
                && kini - cacheTime < 60_000;
    }

    static boolean collectCacheSegar(long kini, long cacheTime, boolean kosong) {
        long ttl = kosong ? 10_000L : 60_000L;
        return cacheTime > 0 && kini >= cacheTime && kini - cacheTime < ttl;
    }
    private static volatile long collectCacheTime = 0;
    private static volatile List<String> collectCache = new ArrayList<>();
    private static final Object COLLECT_LOCK = new Object();

    public static String localIp() {
        long now = SystemClock.elapsedRealtime();
        String lama;
        long lamaWaktu;
        synchronized (IP_LOCK) {
            if (ipCacheSegar(now, ipCacheTime, ipCache)) {
                return ipCache;
            }
            lama = ipCache;
            lamaWaktu = ipCacheTime;
        }

        if (lama != null && !lama.isEmpty() && lamaWaktu > 0) {
            jadwalSegarkanIp();
            return lama;
        }

        String segar = lanHost();
        synchronized (IP_LOCK) {
            ipCache = segar;
            ipCacheTime = now;
        }
        return segar;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean segarkanIpJalan =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private static void jadwalSegarkanIp() {
        if (!segarkanIpJalan.compareAndSet(false, true)) {
            return;
        }
        boolean masuk = Util.jalankanBg(() -> {
            try {
                long kini = SystemClock.elapsedRealtime();
                synchronized (IP_LOCK) {
                    if (ipCacheSegar(kini, ipCacheTime, ipCache)) {
                        return;
                    }
                }
                String segar = lanHost();
                synchronized (IP_LOCK) {
                    ipCache = segar;
                    ipCacheTime = kini;
                }
            } finally {
                segarkanIpJalan.set(false);
            }
        });
        if (!masuk) {
            segarkanIpJalan.set(false);
        }
    }

    public static String localUrl(Context context) {
        return localUrlDariHost(context, localIp());
    }

    private static String localUrlDariHost(Context context, String host) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String port = !runningPort.isEmpty() ? runningPort : effectivePort(sp);

        return "https://" + formatHostUntukUrl(host) + ":" + port;
    }

    static String catatanUrl(String host, String hostBerjalan, boolean berjalan) {
        // Jalur Telegram memang satu bahasa (Indonesia) by design.
        return catatanUrl(host, hostBerjalan, berjalan,
                " (loopback - IP LAN tidak terdeteksi)",
                " (IP baru - server masih memakai IP lama sampai restart)");
    }

    // Audit 992: varian ber-teks dari pemanggil — URL beserta catatan
    // ini tampil di netInfoView kedua activity, jadi teksnya mengikuti
    // locale perangkat (resource url_note_*), bukan terkunci Indonesia
    // seperti jalur Telegram.
    static String catatanUrl(String host, String hostBerjalan, boolean berjalan,
                             String teksLoopback, String teksIpBaru) {
        if (host == null || host.isEmpty()) {
            return "";
        }
        if ("127.0.0.1".equals(host)) {
            return teksLoopback;
        }
        if (berjalan && hostBerjalan != null && !hostBerjalan.isEmpty()
                && !host.equals(hostBerjalan)) {
            return teksIpBaru;
        }
        return "";
    }

    public static String localUrlDenganCatatan(Context context) {
        String host = localIp();
        return localUrlDariHost(context, host)
                + catatanUrl(host, runningLanHost, running);
    }

    // Audit 992: varian UI — catatan diteruskan dari resource activity.
    public static String localUrlDenganCatatan(Context context,
                                               String teksLoopback, String teksIpBaru) {
        String host = localIp();
        return localUrlDariHost(context, host)
                + catatanUrl(host, runningLanHost, running, teksLoopback, teksIpBaru);
    }

    private void setStatus(String text) {
        statusLine = text;

        perbaruiNotifikasi();
    }

    private void cleanupTempFiles(String dataDir) {
        synchronized (Updater.KUNCI_WEBVAULT) {
            cleanupTempFilesTerkunci(dataDir);
        }
    }

    private void cleanupTempFilesTerkunci(String dataDir) {

        try {
            File induk = new File(dataDir);
            File[] isi = induk.listFiles();
            if (isi != null) {
                for (File f : isi) {
                    if (Updater.sisaStagingWebVault(f.getName())
                            && !Updater.stagingAktif(f.getName())) {
                        Updater.deleteRecursive(f);
                    }
                }
            }
        } catch (Exception ignored) {
            // Audit 3585: jalur catch menghormati cek aktif
            // yang sama dengan jalur normal - staging unduhan
            // berjalan tak ikut terhapus karena pengecualian
            // di tengah sapuan.
            if (!Updater.stagingAktif("web-vault.new")) {
                Updater.deleteRecursive(new File(dataDir, "web-vault.new"));
            }
        }

        try {
            java.io.File target = new java.io.File(dataDir, "web-vault");
            java.io.File bak = new java.io.File(dataDir, "web-vault.bak");
            if (bak.exists()) {
                // Audit 3336: target tautan BUKAN sehat - dulu
                // Audit 3336: wvPayloadAda mengikuti tautan lalu
                // Audit 3336: .bak baik terakhir ikut terhapus.
                boolean aktifSehat = Updater.wvPayloadBukanTautan(target);
                if (!aktifSehat) {
                    // Audit 3087: kesehatan .bak sendiri
                    // tak pernah dicek - sisa .bak.lama
                    // yang rusak sebagian dari swap
                    // terputus bisa terpromosi jadi .bak
                    // lalu dipulihkan buta. Cek payload
                    // .bak SEBELUM memulihkan, dan cek
                    // ulang hasil pulihnya; yang tak lolos
                    // dibuang agar jalur unduh mengambil
                    // alih, bukan vault cacat tersaji.
                    // Audit 3336: .bak tautan DITOLAK meski
                    // Audit 3336: payload di ujungnya utuh -
                    // Audit 3336: promosi via renameTo hanya
                    // Audit 3336: memindah tautan; hapus tautan
                    // Audit 3336: (deleteRecursive tak pernah
                    // Audit 3336: mengikuti tautan) lalu unduh
                    // Audit 3336: ulang, bukan promosikan.
                    if (!Updater.wvPayloadBukanTautan(bak)) {
                        Updater.deleteRecursive(bak);
                        catatLog("[app] Salinan web-vault.bak"
                                + " tak utuh - dibuang, web-vault"
                                + " akan diunduh ulang.");
                    } else {
                        Updater.deleteRecursive(target);
                        if (!bak.renameTo(target)) {
                            // Audit 3054: rename gagal - .bak
                            // adalah salinan baik terakhir,
                            // JANGAN dihapus. Biarkan di
                            // tempatnya agar Start berikutnya
                            // mencoba memulihkan lagi.
                            catatLog("[app] Pemulihan web-vault dari .bak"
                                    + " gagal (rename) - salinan .bak"
                                    + " dipertahankan.");
                        } else if (!Updater.wvPayloadBukanTautan(target)) {
                            Updater.deleteRecursive(target);
                            catatLog("[app] Hasil pulih web-vault"
                                    + " tak lolos cek payload -"
                                    + " dibuang, akan diunduh ulang.");
                        }
                    }
                } else {
                    Updater.deleteRecursive(bak);
                }
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 3039: commit() disengaja di penghapusan
    // penanda versi + pin SHA (Audit 3033) di dalam
    // metode ini - penanda basi yang selamat dari
    // apply() tertunda membuat /status mengklaim
    // versi yang salah.
    @SuppressLint("ApplySharedPref")
    private File ensureBinary(long stopAwal) {
        File binDir = new File(getFilesDir(), "bin");
        if (!binDir.exists() && !binDir.mkdirs()) {
            appendLog("[app] Gagal membuat folder binary.");
            return null;
        }

        if (KernelCompat.legacyPerangkat()) {
            try {
                Updater.ensureShimFile(this);
            } catch (Exception abaikan) {

            }
        }
        File out = new File(binDir, "vaultwarden-" + ABI);
        File verFile = new File(binDir, "version.txt");

        File bakBin = new File(binDir, out.getName() + ".bak");
        if (bakBin.exists()) {
            if (pulihkanBakBiner(out, bakBin)) {
                appendLog("[app] Binary .bak dipulihkan (swap sebelumnya terpotong).");
            } else if (isValidBinary(out) || !isValidBinary(bakBin)) {

                try {
                    bakBin.delete();
                } catch (Exception ignored) {
                }
            }
        }
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String dataDir = TgBackup.amanString(sp, KEY_DATA_DIR, dataDirBawaanSegar());
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = dataDirBawaanSegar();
        }

        boolean butuhRefresh = perluRefreshPatch(TgBackup.amanString(sp, KEY_BIN_PATCH, ""));

        File userBin = new File(dataDir, "vaultwarden-" + ABI);
        boolean manualBerubah = manualPerluValidasi(
                TgBackup.amanString(sp, KEY_BIN_SHA, ""),
                TgBackup.amanString(sp, KEY_BIN_MANUAL_FP, ""), userBin);

        String pinShaBin = TgBackup.amanString(sp, Updater.KEY_BIN_SHA_PIN, "");
        // Audit 3451: pin kosong dulu berarti "lolos" di
        // sini (binaryUtuh true) - kini satu pintu
        // binarySiapDipakai: pin tercatat dibandingkan
        // hash penuh; tanpa pin diverifikasi ulang
        // terhadap hash rilis (cocok -> pin dicatat,
        // tak cocok -> false + unduh ulang, tak
        // terjangkau -> pin sementara + verifikasi
        // ulang nanti). Pin dibaca ulang sesudahnya
        // karena verifikasi bisa baru saja mencatatnya.
        boolean binUtuh = Updater.binarySiapDipakai(this, sp, out);
        pinShaBin = TgBackup.amanString(sp, Updater.KEY_BIN_SHA_PIN, "");
        if (!binUtuh) {
            appendLog("[app] Binary update gagal verifikasi SHA-256 tercatat"
                    + " - diunduh ulang.");
        }

        if (!butuhRefresh && !manualBerubah && isValidBinary(out) && binUtuh) {
            String updated = TgBackup.amanString(sp, KEY_UPDATE_VERSION, "");
            if (updated != null && !updated.isEmpty()) {
                try {
                    if (detectBinaryVersion(out)) {
                        String pin = pinBinaryTersimpan(sp);
                        if (!cacheSesuaiPin(pin, binaryVersion)) {
                            String realCache = Updater.parseBinaryVersion(binaryVersion);
                            appendLog("[app] Binary cache v"
                                    + (realCache == null ? "?" : realCache)
                                    + " bukan versi pilihan v" + pin
                                    + " - unduh ulang versi pilihan.");
                        } else {
                            appendLog("[app] Binary update terbaru dipakai: " + out.getAbsolutePath());
                            String realTerpasang = Updater.parseBinaryVersion(binaryVersion);
                            if (realTerpasang != null && !realTerpasang.equals(updated)) {
                                try {
                                    sp.edit().putString(KEY_UPDATE_VERSION,
                                            realTerpasang).apply();
                                } catch (Exception ignored) {
                                }
                                appendLog("[app] Versi tercatat diselaraskan ke"
                                        + " binary terpasang v" + realTerpasang + ".");
                            }
                            if (pinShaBin == null || pinShaBin.isEmpty()) {
                                // Audit 3451: cabang ini dulu
                                // mencatat "tanpa pin" sebagai
                                // keadaan biasa (Audit 2777) -
                                // sejak binarySiapDipakai di
                                // atas, binary yang dipakai
                                // SELALU sudah berpin (permanen
                                // atau sementara); pin yang
                                // masih kosong di sini hanya
                                // berarti pencatatan pinnya
                                // gagal (mis. prefs tak bisa
                                // ditulis) - tetap dicatat.
                                appendLog("[app] Binary dipakai tanpa pin"
                                        + " SHA-256 tercatat (pencatatan"
                                        + " pin gagal - verifikasi ulang"
                                        + " di Start berikut).");
                            }

                            if (isValidBinary(userBin)) {
                                appendLog("[app] Binary manual di folder data dilewati:"
                                        + " cache update (" + updated + ") sedang aktif.");
                            }
                            return out;
                        }
                    } else {
                        appendLog("[app] Binary update gagal smoke test --version - diunduh ulang.");
                    }
                } catch (Exception e) {

                    appendLog("[app] Cek binary update gagal: " + e
                            + " - lanjut jalur lain.");
                }
            }
        }

        boolean dataKanonisOk = dataDirKanonisAman(dataDir);
        if (!dataKanonisOk) {
            appendLog("[app] Folder data tak valid/symlink asing - jalur manual dilewati.");
        }
        if (dataKanonisOk && isValidBinary(userBin)) {
            String wantSha = TgBackup.amanString(sp, KEY_BIN_SHA, "");
            if (wantSha != null && !wantSha.trim().isEmpty()) {

                File tmpManual = new File(binDir, "vaultwarden-" + ABI + ".manual-tmp");

                String sidikAwal = sidikManualFile(userBin);
                try {
                    copyBinary(userBin, tmpManual);
                    String gotSha = Updater.sha256Hex(tmpManual);
                    if (gotSha == null || !gotSha.equalsIgnoreCase(wantSha.trim())) {
                        appendLog("[app] Binary manual DITOLAK: SHA-256 tidak cocok"
                                + " dengan pengaturan. Cek kembali file/SHA-nya.");
                        setStatus("Binary manual ditolak: SHA-256 tidak cocok.");
                        TgBackup.sendMessage(this, "Binary manual ditolak: SHA-256 tidak cocok.");
                    } else {

                    if (!detectBinaryVersion(tmpManual)) {
                            appendLog("[app] Binary manual GAGAL smoke test --version"
                                    + " (arsitektur salah/rusak?) - diabaikan,"
                                    + " cache lama dipertahankan.");
                        } else if (!dataDirKanonisAman(dataDir)) {
                            appendLog("[app] Binary manual DITOLAK: folder data berubah"
                                    + " saat penyalinan (symlink asing?) - dibatalkan.");
                        } else {
                            String pinManual = pinBinaryTersimpan(sp);
                            String realManual = Updater.parseBinaryVersion(binaryVersion);
                            if (!cacheSesuaiPin(pinManual, binaryVersion)) {
                                appendLog("[app] Binary manual DITOLAK: versi v"
                                        + (realManual == null ? "?" : realManual)
                                        + " bukan versi pilihan v" + pinManual + ".");
                                setStatus("Binary manual ditolak: bukan versi pilihan v"
                                        + pinManual + ".");
                                TgBackup.sendMessage(this, "Binary manual ditolak:"
                                        + " bukan versi pilihan v" + pinManual + ".");
                            } else {
                                // Audit 1541: swap + metadata di bawah
                                // kunci pasang global yang sama dengan
                                // jalur unduhan (Updater) — tanpa ini dua
                                // pemasangan berebut satu nama .bak dan
                                // pin bisa tak selaras isi akhir.
                                Updater.pasangKunciGlobal(
                                        getString(R.string.dl_status_waiting));
                                try {
                                    gantiAtomik(tmpManual, out);
                                    writeText(verFile, Updater.appVersionName(this));

                                    sp.edit().putString(KEY_BIN_PATCH,
                                                    String.valueOf(BIN_PATCH_REV))
                                            .putString(KEY_BIN_MANUAL_FP, sidikAwal)
                                            .putString(Updater.KEY_BIN_SHA_PIN,
                                                    Updater.sha256Hex(out))
                                            // Audit 3451: pin manual
                                            // terverifikasi terhadap SHA
                                            // yang diminta pengguna -
                                            // penanda sementara ikut
                                            // dicabut.
                                            .remove(Updater.KEY_BIN_PIN_SEMENTARA)
                                            .remove(Updater.KEY_BIN_VERIF_GAGAL_AT)
                                            .apply();

                                    if (realManual != null && !realManual.isEmpty()) {
                                        sp.edit().putString(KEY_UPDATE_VERSION, realManual).apply();
                                    }
                                    appendLog("[app] Binary dari folder data dipakai (SHA-256 cocok).");
                                    return out;
                                } finally {
                                    Updater.lepasKunciGlobal();
                                }
                            }
                            }
                        }
                    } catch (Exception e) {
                        appendLog("[app] Gagal memakai binary dari folder data: " + e);
                    } finally {
                        try {
                            tmpManual.delete();
                        } catch (Exception ignored) {
                        }
                    }
            } else {
                appendLog("[app] Binary manual DITOLAK: SHA-256 belum diisi"
                        + " di pengaturan. Isi SHA-256 dulu demi keamanan.");
                setStatus("Binary manual ditolak: SHA-256 belum diisi di pengaturan.");
                TgBackup.sendMessage(this, "Binary manual ditolak: SHA-256 belum diisi.");
            }
        }

        if (!butuhRefresh && isValidBinary(out) && verFile.exists() && binUtuh) {
            try {
                if (Updater.appVersionName(this).equals(readText(verFile))) {
                    if (detectBinaryVersion(out)) {
                        String pinCache = pinBinaryTersimpan(sp);
                        if (!cacheSesuaiPin(pinCache, binaryVersion)) {
                            String realCache2 = Updater.parseBinaryVersion(binaryVersion);
                            appendLog("[app] Binary cache v"
                                    + (realCache2 == null ? "?" : realCache2)
                                    + " bukan versi pilihan v" + pinCache
                                    + " - unduh ulang versi pilihan.");
                        } else {
                            return out;
                        }
                    } else {
                        appendLog("[app] Binary cache gagal smoke test --version - diunduh ulang.");
                    }
                }
            } catch (Exception e) {
                appendLog("[app] Cek binary cache internal gagal: " + e
                        + " - lanjut jalur lain.");
            }
        }

        if (butuhRefresh && isValidBinary(out)) {

            long gagalAt = TgBackup.amanLong(sp, KEY_BIN_DL_GAGAL_AT, 0);
            if (!bolehCobaUnduhLagi(gagalAt, System.currentTimeMillis())) {
                try {
                    if (detectBinaryVersion(out) && binUtuh
                            && cacheSesuaiPin(pinBinaryTersimpan(sp), binaryVersion)) {
                        String realTunda = Updater.parseBinaryVersion(binaryVersion);
                        appendLog("[app] Pakai binary cache v"
                                + (realTunda == null ? "?" : realTunda)
                                + "; unduh perbaikan dicoba lagi nanti.");
                        return out;
                    }
                } catch (Exception e) {
                    appendLog("[app] Cek throttle unduhan gagal: " + e
                            + " - tetap coba unduh.");
                }
            }
        }
        try {
            String msg = Updater.downloadBinary(this, out,
                    () -> nomorStop.get() != stopAwal);
            appendLog("[app] " + msg);
            if (butuhRefresh) {
                appendLog("[app] Binary perbaikan (patch favicon) terpasang.");
            }
            sp.edit().putString(KEY_BIN_PATCH, String.valueOf(BIN_PATCH_REV))
                    .remove(KEY_BIN_DL_GAGAL_AT).apply();
            writeText(verFile, Updater.appVersionName(this));
            if (!detectBinaryVersion(out)) {
                appendLog("[app] FATAL: binary hasil unduh gagal smoke test --version"
                        + " (arsitektur salah/rusak?) - tidak dipakai.");
                setStatus("Binary hasil unduh rusak - coba Start ulang.");
                try {
                    out.delete();
                    verFile.delete();
                } catch (Exception ignored) {
                }
                // Audit 3033: penanda versi dan pin SHA ikut
                // dibersihkan - binary-nya sudah dibuang,
                // jadi penanda yang tertinggal membuat
                // /status mengklaim versi baru padahal
                // binary lama yang berjalan, dan
                // auto-update diam mengira sudah mutakhir.
                try {
                    sp.edit().remove(KEY_UPDATE_VERSION)
                            .remove(Updater.KEY_BIN_SHA_PIN)
                            .commit();
                } catch (Exception ignored) {
                    catatLog("[app] Gagal membersihkan penanda versi sesudah pasang gagal: " + ignored);
                }
                return null;
            }
            return out;
        } catch (Exception e) {

            if (Updater.galatDibatalkan(e)) {
                appendLog("[app] Unduh binary dibatalkan (Stop ditekan)"
                        + " - server tidak dijalankan.");
                return null;
            }

            if (butuhRefresh) {
                try {
                    sp.edit().putLong(KEY_BIN_DL_GAGAL_AT,
                            System.currentTimeMillis()).apply();
                } catch (Exception ignored) {
                }
            }

            if (isValidBinary(out)) {
                try {
                    if (detectBinaryVersion(out)) {
                        String pinDarurat = pinBinaryTersimpan(sp);
                        if (!cacheSesuaiPin(pinDarurat, binaryVersion)) {
                            String realTolak = Updater.parseBinaryVersion(binaryVersion);
                            appendLog("[app] Versi pilihan v" + pinDarurat
                                    + " gagal diunduh; cache v"
                                    + (realTolak == null ? "?" : realTolak)
                                    + " bukan versi pilihan - server TIDAK start.");
                            setStatus("Versi pilihan v" + pinDarurat
                                    + " gagal diunduh; cache beda versi ditolak.");
                        } else if (!Updater.binaryUtuhTersidik(sp, out,
                                // Audit 3135: pin + binary dibaca SEGAR
                                // dari disk/prefs di sini - binUtuh di
                                // atas dihitung SEBELUM unduh, jadi vonis
                                // SHA berkas lama untuk berkas baru yang
                                // sudah diganti downloadBinary; pin baru
                                // sendiri sudah dicatat unduhan via
                                // commit() (Updater:2140).
                                TgBackup.amanString(sp,
                                        Updater.KEY_BIN_SHA_PIN, ""))) {
                            appendLog("[app] Versi pilihan gagal diunduh ("
                                    + e.getMessage() + ") dan SHA-256 binary cache"
                                    + " tak cocok dengan pin tercatat"
                                    + " - server TIDAK start.");
                            setStatus("Unduh gagal dan binary cache gagal"
                                    + " verifikasi SHA-256 - server tidak start.");
                        } else {
                            String realDarurat = Updater.parseBinaryVersion(binaryVersion);
                            appendLog("[app] Versi pilihan gagal diunduh ("
                                    + e.getMessage() + ") - pakai binary cache v"
                                    + (realDarurat == null ? "?" : realDarurat)
                                    + " sementara.");
                            return out;
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            String msgBin = e.getMessage();
            String ramah = Updater.ramahGalatUnduh(
                    msgBin, "Unduh binary", e);
            appendLog("[app] Gagal unduh binary: "
                    + TgBackup.redaksiDetailGalat(String.valueOf(e))
                    // Audit 1683: baris Saran hanya bila pesan
                    // mentahnya belum memuat saran (terbungkus).
                    + (Updater.mengandungSaran(msgBin) ? ""
                            : "\n[app] Saran: " + Updater.saranKoneksi(e))
                    + " Bila STB offline, pakai cara manual di README"
                    + " (taruh binary di folder data).");
            setStatus("Binary belum tersedia - " + ramah);
            return null;
        }
    }

    private boolean isValidBinary(File f) {

        return f != null && f.exists() && f.length() >= 1_000_000 && Updater.isElf(f);
    }

    private void copyBinary(File src, File dst) throws IOException {

        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        try {
            try (InputStream in = new java.io.FileInputStream(src);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
                fos.getFD().sync();
            }

            if (!tmp.setReadable(true, true) || !tmp.setExecutable(true, true)) {
                throw new IOException("Gagal pasang izin eksekusi binary (storage tak dukung exec).");
            }
            gantiAtomik(tmp, dst);
        } catch (IOException | RuntimeException e) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw e;
        }
    }

    private File extractWebVault(String sidikWvTercatat) {

        File dir = new File(getFilesDir(), "web-vault");
        if (Updater.wvPayloadBolehSaji(dir, sidikWvTercatat)) {
            return dir;
        }
        // Audit 3343: sama seperti situs bangunEnv - bedakan
        // Audit 3343: tautan dan lantai di pesan log (Audit 3132
        // Audit 3343: dulu hanya menyebut alasan versi).
        if (Updater.wvDitolakKarenaTautan(dir)) {
            appendLog("[app] Web vault internal berupa tautan simbol - tidak disajikan;"
                    + " tekan 'Update Web Vault' untuk menggantinya"
                    + " dengan folder nyata.");
            return null;
        }
        if (Updater.wvPayloadAda(dir)
                && Updater.payloadWvBerubah(sidikWvTercatat,
                        Updater.sidikPayloadWv(dir))) {
            appendLog("[app] Sidik payload web vault internal berubah/belum"
                    + " terverifikasi - tidak disajikan; tekan"
                    + " 'Update Web Vault' untuk memasang ulang"
                    + " terverifikasi.");
            return null;
        }
        if (Updater.wvPayloadAda(dir)) {
            appendLog("[app] Web vault internal di bawah lantai aman v"
                    + Updater.VERSI_MINIMUM_BINARY
                    + " - tidak disajikan; tekan 'Update Web Vault'.");
            return null;
        }
        appendLog("[app] Web vault belum terpasang - tekan 'Update Web Vault' "
                + "untuk mengunduh sekali (~35 MB).");
        return null;
    }

    static volatile String lastVersionOutput = "";

    private File ensureShim() {
        try {
            File shim = Updater.ensureShimFile(this);
            // Audit 3651: shim hanya boleh dieksekusi
            // (LD_PRELOAD server) bila pin hash-nya ada dan
            // cocok - ensureShimFile yang gagal meminang
            // tak boleh meloloskan shim belum terverifikasi.
            String shaShim = "";
            try {
                shaShim = getSharedPreferences(PREFS, MODE_PRIVATE)
                        .getString(Updater.KEY_SHIM_SHA, "");
            } catch (Exception ignored) {
            }
            if (!Updater.shimBolehEksekusi(shim, shaShim)) {
                appendLog("[app] Shim getrandom belum terverifikasi"
                        + " (pin hash kosong/tak cocok) - tidak dipakai.");
                setStatus("Shim getrandom belum terverifikasi.");
                return null;
            }
            appendLog("[app] Shim getrandom dipakai: " + shim.getAbsolutePath());
            return shim;
        } catch (Exception e) {
            String msgShim = e.getMessage();
            String ramah = msgShim != null ? msgShim : e.toString();
            appendLog("[app] Gagal pasang shim getrandom: " + e
                    // Audit 1703: penjaga yang sama dengan
                    // ensureBinary (Audit 1683) - situs ini
                    // terlewat kemarin.
                    + (Updater.mengandungSaran(ramah) ? ""
                            : "\n[app] Saran: "
                                    + Updater.saranKoneksi(e)));
            setStatus("Shim getrandom belum tersedia - " + ramah);
            return null;
        }
    }

    private static final int PROBE_OTOMATIS = 0;
    private static final int PROBE_PAKSA_SHIM = 1;
    private static final int PROBE_TANPA_SHIM = 2;

    // Audit 2972: cap keadaan yang diuji probe PROBE_OTOMATIS -
    // identitas binary (jalur + ukuran + waktu ubah) dan
    // keadaan shim yang akan dipakai probe (terpasang utuh
    // atau tidak, plus identitas berkasnya). Dua probe dengan
    // cap sama persis menjawab pertanyaan yang sama.
    // Audit 3512: cap wajib memuat sidik isi - ukuran+mtime
    // sama tak membuktikan isi sama, binary terganti bisa
    // mewarisi versi probe lama. Sidik kosong (berkas tak
    // terbaca) berarti cap tak boleh cocok: probe jalan.
    static String capProbeBagian(String jalur, long ukuran,
            long mtime, String sidik) {
        if (sidik == null || sidik.isEmpty()) {
            return "";
        }
        return jalur + '|' + ukuran + '|' + mtime + '|' + sidik;
    }

    private String capProbeOtomatis(File binary) {
        try {
            String bagianBinary = capProbeBagian(
                    binary.getAbsolutePath(), binary.length(),
                    binary.lastModified(), Updater.sidikBerkas(binary));
            if (bagianBinary.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            sb.append(bagianBinary).append('|');
            File shim = new File(getFilesDir(), "bin/" + KernelCompat.SHIM_ASSET);
            String shaShim = "";
            try {
                shaShim = getSharedPreferences(PREFS, MODE_PRIVATE)
                        .getString(Updater.KEY_SHIM_SHA, "");
            } catch (Exception ignored) {
            }
            // Audit 3651: cap mencerminkan shim yang benar-
            // benar dimuat probe (pin wajib ada).
            if (Updater.shimBolehEksekusi(shim, shaShim)) {
                String bagianShim = capProbeBagian(
                        shim.getAbsolutePath(), shim.length(),
                        shim.lastModified(), Updater.sidikBerkas(shim));
                if (bagianShim.isEmpty()) {
                    return "";
                }
                sb.append(bagianShim);
            } else {
                sb.append('-');
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String capProbeOtomatisTerakhir;
    private String versiProbeOtomatisTerakhir;
    private String keluaranProbeOtomatisTerakhir;

    private boolean detectBinaryVersion(File binary) {
        return detectBinaryVersionMode(binary, PROBE_OTOMATIS);
    }

    // Audit 2776: probe --version mahal (spawn proses + watchdog
    // 10 detik) dan dulu diulang di banyak cabang pada berkas yang
    // sama. Hasil probe sukses diingat lewat cap sidik berkas +
    // shim; bila cap tak berubah, probe boleh dilewati. Kegagalan
    // tak pernah diingat (cap terakhir dinolkan saat gagal), dan
    // mode probe paksa/tanpa shim tak pernah dilewati karena
    // lingkungan LD_PRELOAD-nya berbeda.
    static boolean probeBolehDilewati(String cap, String capTerakhir) {
        return cap != null && !cap.isEmpty() && cap.equals(capTerakhir);
    }

    // Audit 3563: vonis smoke test --version - baris
    // pertama wajib memuat versi x.y.z terparse dan
    // proses wajib keluar berkode 0.
    static boolean smokeVersiLolos(String barisPertama, int kodeKeluar) {
        return kodeKeluar == 0
                && Updater.parseBinaryVersion(barisPertama) != null;
    }

    private boolean detectBinaryVersionMode(File binary, int modeProbe) {
        // Audit 3583: cap dihitung sekali dan dipakai ulang
        // untuk vonis lewati-probe maupun cap yang disimpan
        // - dulu hash penuh binary+shim dihitung dua kali
        // di metode ini saja.
        String capSekali = modeProbe == PROBE_OTOMATIS
                ? capProbeOtomatis(binary) : null;
        if (modeProbe == PROBE_OTOMATIS
                && probeBolehDilewati(capSekali,
                        capProbeOtomatisTerakhir)
                && versiProbeOtomatisTerakhir != null) {
            binaryVersion = versiProbeOtomatisTerakhir;
            lastVersionOutput = keluaranProbeOtomatisTerakhir == null
                    ? "" : keluaranProbeOtomatisTerakhir;
            return true;
        }
        Process p = null;
        BufferedReader r = null;

        final java.util.concurrent.atomic.AtomicBoolean versiSelesai =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread versiWatchdog = null;
        String capOtomatis = null;
        try {
            capOtomatis = capSekali;
            ProcessBuilder pb = new ProcessBuilder(binary.getAbsolutePath(), "--version")
                    .redirectErrorStream(true);
            buangEnvWarisan(pb);
            if (modeProbe == PROBE_PAKSA_SHIM
                    || (modeProbe == PROBE_OTOMATIS && KernelCompat.legacyPerangkat())) {
                File shim = new File(getFilesDir(), "bin/" + KernelCompat.SHIM_ASSET);
                String shaShim = "";
                try {
                    shaShim = getSharedPreferences(PREFS, MODE_PRIVATE)
                            .getString(Updater.KEY_SHIM_SHA, "");
                } catch (Exception ignored) {
                }
                // Audit 3651: pin kosong = belum terverifikasi,
                // shim tak dimuat ke probe --version.
                if (Updater.shimBolehEksekusi(shim, shaShim)) {
                    pb.environment().put("LD_PRELOAD", shim.getAbsolutePath());
                }
            }
            p = pb.start();

            versiWatchdog = Util.pasangWatchdogProses(p, versiSelesai,
                    Util.BATAS_PROBE_VERSI_MS,
                    "vw-version-watchdog");
            r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));

            String first = null;
            StringBuilder semua = new StringBuilder();
            String baris;
            int dibaca = 0;

            int total = 0;
            // Audit 3727: baca berbatas per baris - readLine
            // tanpa cap mematerialisasi satu baris raksasa
            // binary korup utuh ke memori; watchdog hanya
            // membatasi waktu, bukan byte.
            while (total < 50
                    && (baris = bacaBarisBerbatas(r, 8192)) != null) {
                total++;
                if (isNoiseLinker(baris)) {
                    continue;
                }
                if (first == null) {
                    first = baris;
                }
                if (semua.length() > 0) {
                    semua.append('\n');
                }
                semua.append(baris);
                ++dibaca;
                if (dibaca >= 40) {
                    break;
                }
                if (dibaca >= 2 && !r.ready()) {
                    break;
                }
            }
            versiSelesai.set(true);
            versiWatchdog.interrupt();

            lastVersionOutput = semua.length() == 0 ? "" : semua.toString().trim();

            // Audit 3563: sukses wajib versi berbentuk
            // x.y.z DAN proses keluar sendiri berkode 0 -
            // baris sampah dari binary rusak yang lalu
            // segfault dulu lolos dan mengunci loop crash.
            // Keluaran dipertahankan apa pun vonisnya:
            // bukti panic getrandom dibaca pemanggil.
            int kodeKeluar = -1;
            boolean matiSendiri = false;
            try {
                matiSendiri = waitForOrKill(p, 2000);
                if (matiSendiri) {
                    kodeKeluar = p.exitValue();
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            if (!matiSendiri) {
                matikanProsesTegas(p, 2000);
            }
            if (!smokeVersiLolos(first, kodeKeluar)) {
                binaryVersion = "?";
                if (capOtomatis != null) {
                    capProbeOtomatisTerakhir = null;
                    versiProbeOtomatisTerakhir = null;
                    keluaranProbeOtomatisTerakhir = null;
                }
                return false;
            }
            binaryVersion = first.trim();
            if (capOtomatis != null) {
                capProbeOtomatisTerakhir = capOtomatis;
                versiProbeOtomatisTerakhir = binaryVersion;
                keluaranProbeOtomatisTerakhir = lastVersionOutput;
            }
            return true;
        } catch (Exception e) {

            try {
                versiSelesai.set(true);
            } catch (Exception ignored) {
            }
            try {
                if (versiWatchdog != null) {
                    versiWatchdog.interrupt();
                }
            } catch (Exception ignored) {
            }
            if (capOtomatis != null) {
                capProbeOtomatisTerakhir = null;
                versiProbeOtomatisTerakhir = null;
                keluaranProbeOtomatisTerakhir = null;
            }
            binaryVersion = "?";
            lastVersionOutput = "";
            return false;
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (Exception ignored) {
                }
            }
            if (p != null) {

                matikanProsesTegas(p, 1000);
            }
        }
    }

    private static String lanHost() {
        return pilihHostLan(collectIps());
    }

    // Audit 3368: pilih host LAN murni - IPv4 pertama menang;
    // tanpa IPv4, 127.0.0.1 (server hanya bind 0.0.0.0, jadi
    // IPv6 tak pernah tersambung untuk DOMAIN/URL status).
    // Dulu: ips.get(0) bila tak ada IPv4, bisa IPv6 global.
    static String pilihHostLan(List<String> ips) {
        if (ips != null) {
            for (String ip : ips) {
                if (ip != null && !ip.isEmpty() && ip.indexOf(':') < 0) {
                    return ip;
                }
            }
        }
        return "127.0.0.1";
    }

    // Audit 3368: benar bila ada alamat tapi semuanya IPv6 -
    // pemakaian lanHost() untuk DOMAIN/URL lalu jatuh ke loopback
    // dengan catatan jujur di bangunEnv, bukan alamat mati.
    static boolean lanHanyaIpv6(List<String> ips) {
        if (ips == null) {
            return false;
        }
        boolean adaIpv6 = false;
        for (String ip : ips) {
            if (ip == null || ip.isEmpty()) {
                continue;
            }
            if (ip.indexOf(':') < 0) {
                return false;
            }
            adaIpv6 = true;
        }
        return adaIpv6;
    }

    // Audit 3382: pesan diagnosis saat LAN jatuh ke loopback -
    // bedakan LAN hanya-IPv6 (antarmuka sehat, tak ada IPv4)
    // dari LAN mati total (tak ada alamat sama sekali), supaya
    // health tick tak menyuruh menunggu jaringan yang sehat.
    static String pesanLanMati(List<String> ips) {
        if (lanHanyaIpv6(ips)) {
            return "[app] LAN hanya-IPv6 (tak ada alamat IPv4) - DOMAIN memakai 127.0.0.1;"
                    + " server TIDAK di-restart; buka dari perangkat ini saja.";
        }
        return "[app] Jaringan LAN tidak terdeteksi (semua"
                + " antarmuka turun) - server TIDAK di-restart;"
                + " menunggu jaringan pulih.";
    }

    static String formatHostUntukUrl(String host) {
        if (host == null || host.isEmpty()) {
            return "127.0.0.1";
        }
        String h = host.trim();
        if (h.indexOf(':') >= 0 && !(h.startsWith("[") && h.endsWith("]"))) {
            return "[" + h + "]";
        }
        return h;
    }

    static int peringkatAntarmuka(String nama) {
        if (nama == null) {
            return 3;
        }
        String n = nama.toLowerCase(java.util.Locale.US);
        if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("en")) {
            return 0;
        }
        if (n.startsWith("tun") || n.startsWith("tap") || n.startsWith("ppp")
                || n.startsWith("wg") || n.startsWith("ipsec")) {
            return 3;
        }
        if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp")) {
            return 2;
        }
        return 1;
    }

    private static List<String> collectIps() {
        synchronized (COLLECT_LOCK) {

            long now = SystemClock.elapsedRealtime();

            if (collectCacheSegar(now, collectCacheTime, collectCache.isEmpty())) {
                return collectCache;
            }
            List<String> ips = new ArrayList<>();
            try {
                List<NetworkInterface> antarmuka =
                        Collections.list(NetworkInterface.getNetworkInterfaces());
                Collections.sort(antarmuka, (a, b) -> Integer.compare(
                        peringkatAntarmuka(a.getName()), peringkatAntarmuka(b.getName())));
                for (NetworkInterface ni : antarmuka) {
                    if (!ni.isUp() || ni.isLoopback()) {
                        continue;
                    }
                    for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                        if (addr instanceof java.net.Inet4Address) {
                            String mentah = addr.getHostAddress();
                            if (mentah != null && !mentah.startsWith("169.254.")) {
                                ips.add(mentah);
                            }
                        } else if (addr instanceof java.net.Inet6Address) {

                            String mentah = addr.getHostAddress();
                            int persen = mentah.indexOf('%');
                            String bersih = persen < 0 ? mentah : mentah.substring(0, persen);
                            if (!bersih.isEmpty() && !bersih.equalsIgnoreCase("::1")
                                    && !addr.isLinkLocalAddress()) {
                                ips.add(bersih);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }

            collectCache = Collections.unmodifiableList(ips);
            collectCacheTime = now;
            return collectCache;
        }
    }

    private static String kanonAman(File f) {
        try {
            return f == null ? null : f.getCanonicalPath();
        } catch (Exception e) {
            return null;
        }
    }

    static boolean diStoragePublik(String kanon) {
        if (kanon == null) {
            return true;
        }
        return kanon.equals("/sdcard") || kanon.startsWith("/sdcard/")
                || kanon.equals("/storage") || kanon.startsWith("/storage/")
                || kanon.equals("/mnt/sdcard") || kanon.startsWith("/mnt/sdcard/")
                || kanon.equals("/mnt/media_rw") || kanon.startsWith("/mnt/media_rw/");
    }

    static boolean bolehFallbackTls(boolean publik) {
        return !publik;
    }

    // Audit 3035: kunci privat di storage publik hanya
    // boleh dihapus pada kegagalan total setup TLS bila
    // salinan internal KEDUA kunci terbukti ada. Migrasi
    // ke internal hanya copyFile tanpa verifikasi hasil -
    // bila salinan gagal (mis. storage internal penuh),
    // kunci publik adalah satu-satunya salinan dan
    // menghapusnya membuat CA berganti diam-diam pada
    // Start berikutnya (regresi cara perbaikan 2850).
    static boolean kunciPublikBolehDihapus(boolean internalPunyaCaKey,
            boolean internalPunyaKey) {
        return internalPunyaCaKey && internalPunyaKey;
    }

    // Audit 3309: beda folder harus TERBUKTI - kanon null (jalur
    // Audit 3309: tak terbaca) berarti jangan hapus, karena kunci
    // Audit 3309: yang dihapus bisa jadi satu-satunya salinan di
    // Audit 3309: folder internal.
    static boolean kunciLamaBedaFolder(String kanonLama, String kanonInternal) {
        return kanonLama != null && kanonInternal != null
                && !kanonLama.equals(kanonInternal);
    }

    // Audit 3344: pembersihan kunci lama hanya bila TERBUKTI
    // Audit 3344: aman - dir aktif harus folder internal (bukan
    // Audit 3344: folder lama yang masih dipakai server) dan
    // Audit 3344: folder lama harus terbukti beda dari internal;
    // Audit 3344: kanon null (tak terbaca) berarti jangan hapus.
    static boolean kunciLamaBolehDibersihkan(String kanonLama,
            String kanonAktif, String kanonInternal) {
        return kanonLama != null && kanonAktif != null && kanonInternal != null
                && kanonAktif.equals(kanonInternal)
                && !kanonLama.equals(kanonInternal);
    }

    // Audit 3361: Start jangan membuat CA baru di internal
    // bila migrasi gagal DAN pasangan CA internal belum
    // lengkap - ensureCertWithIps akan melahirkan CA baru
    // diam-diam, lalu bersihKunciTlsLama menghapus kunci
    // lama (CA lama mati permanen); jalan amannya adalah
    // fallback folder lama (CA lama tetap dipakai) atau
    // gagal Start dengan pesan jelas.
    static boolean migrasiGagalGagalkanStart(boolean migrasiGagal,
            boolean internalPunyaPasanganCa) {
        return migrasiGagal && !internalPunyaPasanganCa;
    }

    // Audit 3361: penjaga pasangan di migrasiTlsKeInternal
    // hanya boleh lewat bila tak ada penanda gagal - bila
    // migrasi sebelumnya gagal, salinan wajib dicoba lagi
    // walau pasangan sudah ada (mis. hanya cert.pem yang
    // gagal tersalin di Start sebelumnya).
    static boolean migrasiBolehLewat(boolean penandaGagal,
            boolean internalPunyaPasanganCa) {
        return internalPunyaPasanganCa && !penandaGagal;
    }

    private File prepareTls(File dataFolder) {
        try {
            List<String> ips = new ArrayList<>(collectIps());
            ips.add(0, "127.0.0.1");
            ips.add("::1");

            String cur = joinIps(ips);

            File internal = new File(getFilesDir(), "tls");
            File tlsLama = new File(dataFolder, "tls");
            boolean migrasiGagal = migrasiTlsKeInternal(tlsLama, internal);
            File ipFile = new File(internal, "ips.txt");
            // Audit 3361: migrasi gagal + pasangan CA internal
            // belum lengkap berarti ensure di internal akan
            // membuat CA BARU diam-diam, lalu
            // bersihKunciTlsLama menghapus kunci lama (CA
            // lama mati permanen) - JANGAN panggil ensure
            // di internal; biarkan fallback folder lama (CA
            // lama tetap dipakai) atau gagal Start dengan
            // pesan jelas, dan migrasi dicoba lagi Start
            // berikut (penanda persisten).
            boolean internalPunyaCa = new File(internal, "ca.pem").isFile()
                    && new File(internal, "ca-key.pem").isFile();
            File dir = null;
            if (migrasiGagalGagalkanStart(migrasiGagal, internalPunyaCa)) {
                appendLog("[app] PERINGATAN: migrasi TLS ke internal gagal"
                        + " - CA baru TIDAK dibuat; CA lama dipertahankan."
                        + " Periksa storage lalu Start ulang.");
            } else {
                dir = ensureCertWithIps(internal, ipFile, ips, cur);
            }
            if (dir == null) {

                File lama = new File(dataFolder, "tls");
                boolean publik = diStoragePublik(kanonAman(lama));
                if (bolehFallbackTls(publik)) {
                    dir = ensureCertWithIps(lama, new File(lama, "ips.txt"),
                            ips, cur);
                } else {
                    appendLog("[app] Gagal siapkan TLS di internal; kunci privat TIDAK"
                            + " dibuat di storage publik (" + lama.getAbsolutePath()
                            + "). Periksa ruang/izin penyimpanan internal, lalu Start ulang.");
                }
            }
            if (dir == null) {
                // Audit 2850: gagal total pun kunci privat
                // lama di storage publik harus dibersihkan -
                // server tak berjalan memakainya, jadi kunci
                // itu murni paparan tanpa batas waktu.
                try {
                    String kanonLamaGagal = kanonAman(tlsLama);
                    String kanonInternalGagal = kanonAman(internal);
                    // Audit 3309: kanonAman null bila getCanonicalPath
                    // Audit 3309: melempar - equals di null NPE dan
                    // Audit 3309: ditelan catch bisu di bawah; pembersihan
                    // Audit 3309: batal tanpa jejak. Bila salah satu
                    // Audit 3309: kanon tak terbaca, beda folder tak
                    // Audit 3309: terbukti - JANGAN hapus, tapi beri
                    // Audit 3309: peringatan agar paparan kunci lama tak
                    // Audit 3309: bertahan diam-diam.
                    if (kanonLamaGagal == null || kanonInternalGagal == null) {
                        appendLog("[app] PERINGATAN: kunci privat"
                                + " lama di storage publik TIDAK"
                                + " dibersihkan - jalur kanoniknya tak"
                                + " terbaca, jadi tak terbukti beda"
                                + " dari folder internal. Periksa"
                                + " storage lalu Start ulang.");
                    } else if (kunciLamaBedaFolder(kanonLamaGagal, kanonInternalGagal)) {
                        // Audit 3035: hapus hanya bila salinan
                        // internal kedua kunci terbukti ada;
                        // selain itu kunci publik dipertahankan
                        // walau terpapar - kehilangan kunci
                        // lebih buruk (rotasi CA diam-diam).
                        if (kunciPublikBolehDihapus(
                                new File(internal, "ca-key.pem").isFile(),
                                new File(internal, "key.pem").isFile())) {
                            hapusKunciPrivatDari(tlsLama);
                        } else {
                            appendLog("[app] PERINGATAN: kunci privat"
                                    + " lama di storage publik TIDAK"
                                    + " dihapus - salinan internalnya"
                                    + " belum terbukti lengkap, jadi"
                                    + " kunci itu satu-satunya salinan."
                                    + " Bebaskan ruang internal lalu"
                                    + " Start ulang agar migrasinya"
                                    + " selesai.");
                        }
                    }
                } catch (Exception e) {
                    // Audit 3309: catch bisu membuat pembersihan yang
                    // Audit 3309: gagal di tengah hilang tanpa jejak -
                    // Audit 3309: catat agar paparan tak diam-diam.
                    appendLog("[app] PERINGATAN: pembersihan kunci"
                            + " privat lama gagal (" + e + ") - kunci"
                            + " di storage publik mungkin masih ada.");
                }
            }
            if (dir != null) {
                bersihKunciTlsLama(tlsLama, dir, internal);
                appendLog("[app] Sertifikat HTTPS: " + new File(dir, "cert.pem").getAbsolutePath());
                appendLog("[app] CA untuk HP lain: " + new File(dir, "ca.pem").getAbsolutePath());
                try {
                    String kanon = dir.getCanonicalPath();
                    if (kanon.startsWith("/sdcard")
                            || kanon.startsWith("/storage")) {
                        appendLog("[app] PERINGATAN: kunci TLS di storage publik"
                                + " (FAT, chmod tak berlaku). Siapa pun berizin baca storage"
                                + " bisa menyalin ca-key.pem/key.pem.");
                    }
                } catch (Exception ignored) {
                }
            }
            return dir;
        } catch (Exception e) {
            appendLog("[app] Gagal siapkan TLS: " + e);
            return null;
        }
    }

    private boolean migrasiTlsKeInternal(File lama, File baru) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        // Audit 3361: penanda gagal dibaca di awal - penjaga
        // pasangan di bawah tak boleh lewat sebelum penanda
        // ini dibaca, supaya Start berikut mencoba migrasi
        // lagi walau pasangan CA sudah ada.
        boolean penandaGagal = TgBackup.amanBoolean(sp, KEY_TLS_MIGRASI_GAGAL, false);
        try {
            if (!new File(lama, "ca.pem").isFile()
                    || !new File(lama, "ca-key.pem").isFile()) {
                // Audit 3361: tak ada yang dimigrasi - penanda
                // gagal lama (mis. kunci lama sudah dibersihkan
                // sesudah salinan CA lengkap) dibersihkan agar
                // tak menempel selamanya; tak ada salinan yang
                // bisa dicoba lagi di sini.
                if (penandaGagal) {
                    try {
                        sp.edit().remove(KEY_TLS_MIGRASI_GAGAL).apply();
                    } catch (Exception ignored) {
                    }
                }
                return false;
            }
            // Audit 2810: sisa salinan terpotong warisan
            // salin tak atomik lama (proses mati di tengah
            // salin) dibuang agar disalin ulang; tanpa ini
            // penjaga pasangan di bawah menghitungnya
            // "sudah ada" dan pasangan sehat di folder
            // lama akhirnya terhapus bersihKunciTlsLama
            // sesudah ensure membangun ulang CA.
            // Audit 2821: beda ukuran saja tak cukup -
            // set sah yang terbangun ulang juga beda
            // ukuran; yang dibuang hanya yang terbukti
            // awalan persis asal (sisaSalinanTerpotong).
            // Audit 2841: ips.txt ikut daftar -
            // gelung salin di bawah menyalinnya
            // juga; tanpa ini sisa ips.txt
            // terpotong tak pernah dibuang dan
            // gelung salin melewatinya karena
            // berkas tujuan dianggap sudah ada.
            for (String nama : new String[]{"ca.pem", "ca-key.pem",
                    "cert.pem", "key.pem", "ips.txt",
                    "version.txt"}) {
                File asal = new File(lama, nama);
                File tujuan = new File(baru, nama);
                if (TlsCert.sisaSalinanTerpotong(asal, tujuan)) {
                    tujuan.delete();
                }
            }
            // Audit 2776: migrasi pertama yang terputus bisa
            // meninggalkan pasangan CA di folder baru tanpa
            // version.txt; penjaga pasangan di bawah akan
            // kembali awal dan cadangan yatim tak pernah
            // terbawa (perbaikan 2730 tak terjangkau), jadi
            // bawa dulu sebelum penjaga itu.
            TlsCert.salinCadanganVersiYatim(lama, baru);
            // Audit 3361: penanda gagal dibaca SEBELUM penjaga
            // pasangan - bila migrasi sebelumnya gagal, salinan
            // wajib dicoba lagi walau pasangan sudah ada.
            if (migrasiBolehLewat(penandaGagal,
                    new File(baru, "ca.pem").isFile()
                            && new File(baru, "ca-key.pem").isFile())) {
                return false;
            }
            if (!baru.exists() && !baru.mkdirs()) {
                // Audit 3361: folder internal tak bisa dibuat
                // berarti migrasi gagal - catat + pasang
                // penanda seperti kegagalan salin di bawah.
                appendLog("[app] PERINGATAN: migrasi TLS ke internal gagal"
                        + " - folder internal tak bisa dibuat; CA lama"
                        + " dipertahankan; migrasi dicoba lagi Start berikut.");
                try {
                    sp.edit().putBoolean(KEY_TLS_MIGRASI_GAGAL, true).apply();
                } catch (Exception ignored) {
                }
                return true;
            }
            for (String nama : new String[]{"ca.pem", "ca-key.pem", "cert.pem",
                    "key.pem", "ips.txt", "version.txt"}) {
                File asal = new File(lama, nama);
                File tujuan = new File(baru, nama);
                if (asal.isFile() && !tujuan.isFile()) {
                    TgBackup.copyFile(asal, tujuan);
                }
            }
            // Audit 2730: bawa cadangan penanda versi yatim
            // bila version.txt hilang di folder lama.
            TlsCert.salinCadanganVersiYatim(lama, baru);
            // Audit 3361: salinan lengkap - bersihkan penanda
            // gagal dari Start sebelumnya, bila ada; penanda
            // basi ikut dibersihkan di return awal bila folder
            // lama sudah tak punya pasangan CA (kunci lama
            // sudah dibersihkan sesudah salinan CA lengkap)
            // agar tak menempel selamanya.
            if (penandaGagal) {
                try {
                    sp.edit().remove(KEY_TLS_MIGRASI_GAGAL).apply();
                } catch (Exception ignored) {
                }
            }
            appendLog("[app] TLS dimigrasi ke internal (kunci tak lagi di /sdcard).");
            return false;
        } catch (Exception e) {
            // Audit 3361: kegagalan salin JANGAN ditelan
            // diam-diam - catat + pasang penanda persisten
            // agar Start berikut mencoba migrasi lagi
            // sebelum CA baru boleh dibuat; CA lama tetap
            // di folder lama sampai salinan lengkap.
            appendLog("[app] PERINGATAN: migrasi TLS ke internal gagal (" + e + ") - CA lama dipertahankan; migrasi dicoba lagi Start berikut.");
            try {
                sp.edit().putBoolean(KEY_TLS_MIGRASI_GAGAL, true).apply();
            } catch (Exception ignored) {
            }
            return true;
        }
    }

    private void bersihKunciTlsLama(File lama, File dirAktif, File internal) {
        try {
            if (lama == null || dirAktif == null || internal == null) {
                return;
            }
            String kanonAktif = kanonAman(dirAktif);
            String kanonInternal = kanonAman(internal);
            String kanonLama = kanonAman(lama);
            // Audit 3344: kanonAman null bila getCanonicalPath
            // Audit 3344: melempar - dulu ketiga getCanonicalPath
            // Audit 3344: mentah itu ditelan catch bisu di bawah
            // Audit 3344: dan kunci lama tertinggal di storage
            // Audit 3344: publik tanpa jejak (sibling #3309 yang
            // Audit 3344: terlewat). Bila satu saja tak terbaca,
            // Audit 3344: beda folder tak terbukti - JANGAN hapus,
            // Audit 3344: tapi beri peringatan agar paparan kunci
            // Audit 3344: lama tak bertahan diam-diam. Arahnya
            // Audit 3344: log + lanjut, bukan gagal-tertutup:
            // Audit 3344: TLS di internal sudah siap (dir != null)
            // Audit 3344: dan Start akan jalan; menggagalkan Start
            // Audit 3344: karena pembersihan (higiene) gagal baca
            // Audit 3344: akan memblokir server selamanya bila
            // Audit 3344: galat bacanya menetap, sementara aturan
            // Audit 3344: keselamatan (jangan hapus salinan yang
            // Audit 3344: mungkin satu-satunya) tetap dijaga oleh
            // Audit 3344: "null berarti jangan hapus" - peringatan
            // Audit 3344: di log dan Start berikutnya mencoba lagi.
            if (kanonAktif == null || kanonInternal == null || kanonLama == null) {
                appendLog("[app] PERINGATAN: kunci privat lama di storage"
                        + " publik TIDAK dibersihkan - jalur kanoniknya tak"
                        + " terbaca, jadi tak terbukti aman dihapus."
                        + " Periksa storage lalu Start ulang.");
                return;
            }
            if (kunciLamaBolehDibersihkan(kanonLama, kanonAktif, kanonInternal)) {
                hapusKunciPrivatDari(lama);
            }
        } catch (Exception e) {
            // Audit 3344: catch bisu membuat pembersihan yang
            // Audit 3344: gagal di tengah hilang tanpa jejak -
            // Audit 3344: catat agar paparan tak diam-diam.
            appendLog("[app] PERINGATAN: pembersihan kunci privat lama"
                    + " gagal (" + e + ") - kunci di storage publik"
                    + " mungkin masih ada.");
        }
    }

    // Audit 2850: satu pintu penghapusan kunci privat
    // dari folder tls lama di storage publik.
    private void hapusKunciPrivatDari(File folderTls) {
        if (folderTls == null) {
            return;
        }
        for (String nama : new String[]{"ca-key.pem", "key.pem"}) {
            try {
                File kunci = new File(folderTls, nama);
                if (kunci.isFile() && !kunci.delete()) {
                    appendLog("[app] PERINGATAN: kunci lama " + nama
                            + " tak terhapus dari storage publik - hapus manual.");
                }
            } catch (Exception e) {
                // Audit 3344: gagal baca/hapus satu kunci jangan
                // Audit 3344: hilang diam-diam - kunci pasangannya
                // Audit 3344: tetap dicoba di gelung ini.
                appendLog("[app] PERINGATAN: kunci lama " + nama
                        + " tak terhapus dari storage publik (" + e
                        + ") - hapus manual.");
            }
        }
    }

    private File ensureCertWithIps(File tlsDir, File ipFile, List<String> ips,
            String cur) throws Exception {
        String saved = readText(ipFile);

        boolean ipBerubah = saved == null || !saved.equals(cur);
        if (ipBerubah) {
            appendLog("[app] IP berubah - regenerasi sertifikat server (CA tetap).");
        }
        File dir = TlsCert.ensure(tlsDir, ips, ipBerubah);
        if (dir != null) {
            // Audit 2812: ips.txt hanya penanda
            // perubahan IP - gagal menulisnya
            // jangan membatalkan Start yang
            // sertifikatnya sudah siap (dulu
            // pengecualiannya naik ke penangkap
            // prepareTls dan seluruh Start
            // gagal); cukup catat log, penanda
            // basi hanya memicu regenerasi
            // ulang pada Start berikut.
            // Audit 3494: selama CA belum valid (jam mundur)
            // leaf tak diregenerasi untuk IP baru - penanda IP
            // JANGAN diperbarui, atau leaf ber-SAN lama dinilai
            // sudah menangani IP kini selamanya.
            if (TlsCert.caBelumValid(dir)) {
                appendLog("[app] Penanda IP ditahan (jam mundur) -"
                        + " sertifikat diregenerasi sesudah jam benar.");
            } else {
                try {
                    writeText(ipFile, cur);
                } catch (Exception e) {
                    appendLog("[app] Gagal menulis penanda IP: " + e);
                }
            }

            synchronized (KUNCI_SSL) {
                // Audit 2974: factory SSL JANGAN dibuang di
                // sini. loopbackSslFactory membanding cap CA
                // aktif dengan cap factory tersimpan pada
                // tiap panggilan dan membangun ulang hanya
                // bila CA sungguh berganti; membuangnya tanpa
                // syarat memaksa bangun ulang (parse sertifikat
                // + keystore + SSLContext) pada ping health
                // pertama tiap start walau tak ada yang
                // berubah. Yang disegarkan cukup cache stat
                // cap CA, agar panggilan berikut membaca CA
                // dari disk lagi.
                capCaStat = Long.MIN_VALUE;
                capCaWaktu = 0;
            }
        }
        return dir;
    }

    private static String joinIps(List<String> ips) {
        StringBuilder sb = new StringBuilder();
        for (String ip : ips) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(ip);
        }
        return sb.toString();
    }

    // Audit 3586: baca satu baris ber-cap - baris lebih
    // panjang dari cap dibaca null (tak terbaca), bukan
    // disedot utuh ke memori. Null juga di EOF bersih.
    static String bacaBarisBatas(BufferedReader r, int maks)
            throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        boolean ada = false;
        boolean potong = false;
        while ((c = r.read()) != -1) {
            ada = true;
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                if (sb.length() < maks) {
                    sb.append((char) c);
                } else {
                    potong = true;
                }
            }
        }
        if (!ada) {
            return null;
        }
        return potong ? sb.toString() + PENANDA_BARIS_DIPOTONG
                : sb.toString();
    }

    private static String readText(File f) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
            // Audit 3586: penanda sebaris (ips/version)
            // ber-cap 4 KB.
            String hasil = bacaBarisBatas(r, 4096);
            return hasil != null && hasil.length() > 4096 ? null : hasil;
        } catch (Exception e) {
            return null;
        }
    }

    static void writeText(File f, String text) throws Exception {
        File induk = f.getAbsoluteFile().getParentFile();
        File baru = new File(induk, f.getName() + ".baru");
        try {
            baru.delete();
        } catch (Exception ignored) {
        }
        File sisaPulih = new File(induk, f.getName() + ".pulih");
        try {
            sisaPulih.delete();
        } catch (Exception ignored) {
        }
        File lama = new File(induk, f.getName() + ".lama");
        try {
            if (lama.isFile()) {
                if (!f.exists()) {
                    // Audit 2685: proses mati di tengah
                    // tukar darurat sebelum f terpasang
                    // kembali - .lama adalah satu-satunya
                    // salinan isi lama, pulihkan sebagai f.
                    lama.renameTo(f);
                } else if (f.isFile()) {
                    // Audit 2685: f utuh, jadi .lama hanya
                    // yatim sisa tukar darurat lama; buang
                    // agar tak tertinggal permanen.
                    lama.delete();
                }
            }
        } catch (Exception ignored) {
        }
        // Audit 3342: .baru dicek ulang kanonik tepat sebelum buka
        // (tautan tanaman dihapus seperti berkas log) lalu dibuka
        // lewat bukaan tervalidasi - delete() polos di atas saja
        // meninggalkan jendela tanam-ulang sampai buka.
        if (!logFileAman(baru)) {
            throw new java.io.IOException("Berkas .baru tak aman.");
        }
        try (java.io.RandomAccessFile raf = bukaTulisAman(baru)) {
            raf.write(text.getBytes(StandardCharsets.UTF_8));
            try {
                raf.getFD().sync();
            } catch (Exception ignored) {
            }
        }
        if (!baru.renameTo(f)) {
            // Audit 2668: jangan hapus f dulu -
            // pola lama menghapus f lalu mencoba
            // rename kedua; bila itu pun gagal,
            // isi lama dan isi baru hilang
            // bersamaan (pola yang sama dengan
            // temuan 2648). Kini f digeser ke
            // .lama dulu dan dipulihkan bila
            // tukar kedua gagal; f bukan berkas
            // biasa (mis. folder penghalang)
            // tak disentuh sama sekali.
            boolean tergeser = false;
            if (f.isFile()) {
                try {
                    lama.delete();
                } catch (Exception ignored) {
                }
                tergeser = f.renameTo(lama);
            }
            if (tergeser && baru.renameTo(f)) {
                try {
                    lama.delete();
                } catch (Exception ignored) {
                }
            } else {
                if (tergeser && !lama.renameTo(f)) {
                    // Audit 2705: salin pulih jangan
                    // langsung ke f - salinan yang
                    // terputus di tengah meninggalkan
                    // f sebagian, dan pemulihan pintu
                    // masuk 2685 akan membaca f
                    // sebagian itu sebagai tukar yang
                    // selesai lalu menghapus .lama
                    // yang utuh. Salin ke berkas
                    // pentas .pulih dulu, pasang
                    // dengan rename; gagal di titik
                    // mana pun membuat f tetap tidak
                    // ada dan .lama utuh.
                    boolean pulih = false;
                    File tmpPulih = new File(induk,
                            f.getName() + ".pulih");
                    try {
                        tmpPulih.delete();
                    } catch (Exception ignored) {
                    }
                    // Audit 3342: salin pulih lewat bukaan
                    // tervalidasi di kedua sisi - .pulih dibuka
                    // tulis-ulang seperti .baru di atas, .lama
                    // dibaca hanya bila fd-nya cocok dengan jalurnya.
                    try (java.io.RandomAccessFile asal =
                            bukaBacaAman(lama);
                            java.io.RandomAccessFile salin =
                            bukaTulisAman(tmpPulih)) {
                        byte[] b = new byte[64 * 1024];
                        int n;
                        while ((n = asal.read(b)) != -1) {
                            salin.write(b, 0, n);
                        }
                        try {
                            salin.getFD().sync();
                        } catch (Exception ignored) {
                        }
                        pulih = tmpPulih.renameTo(f);
                    } catch (Exception ignored) {
                    }
                    if (!pulih) {
                        try {
                            tmpPulih.delete();
                        } catch (Exception ignored) {
                        }
                    }
                    if (pulih) {
                        try {
                            lama.delete();
                        } catch (Exception ignored) {
                        }
                    }
                }
                try {
                    baru.delete();
                } catch (Exception ignored) {
                }
                throw new java.io.IOException("gagal menulis " + f.getName());
            }
        }
        TlsCert.fsyncDirektori(induk);
    }

    private String getPid(Process p) {
        int pid = pidOf(p);
        return pid < 0 ? "?" : String.valueOf(pid);
    }

    private static volatile java.lang.reflect.Method pidMethod;
    private static volatile boolean pidMethodLookedUp = false;

    private static final Object KUNCI_PID = new Object();

    private static int pidOf(Process p) {
        if (p == null) {
            return -1;
        }
        try {
            java.lang.reflect.Method m = pidMethod;
            if (m == null && !pidMethodLookedUp) {
                synchronized (KUNCI_PID) {
                    if (!pidMethodLookedUp) {
                        try {
                            pidMethod = Process.class.getMethod("pid");
                        } catch (Throwable ignored) {
                        }
                        pidMethodLookedUp = true;
                    }
                    m = pidMethod;
                }
            }
            if (m == null) {
                return pidAnakDariProc(p);
            }

            return ((Number) m.invoke(p)).intValue();
        } catch (Throwable t) {
            return pidAnakDariProc(p);
        }
    }

    private static final java.util.Map<Process, Integer> CACHE_PID_PROSES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private static int pidAnakDariProc(Process p) {
        try {
            p.exitValue();
            return -1;
        } catch (IllegalThreadStateException e) {
        } catch (Throwable t) {
            return -1;
        }
        Integer tersimpan = CACHE_PID_PROSES.get(p);
        if (tersimpan != null) {
            return tersimpan;
        }
        int myPid = android.os.Process.myPid();
        java.util.List<Integer> cocok = new java.util.ArrayList<>();
        for (int pid : kandidatPidSeUid()) {
            if (pid == myPid) {
                continue;
            }
            File dir = new File("/proc/" + pid);
            if (!cmdlineServer(readProcCmdline(dir))) {
                continue;
            }
            if (ppidDariStat(bacaBarisProc(new File(dir, "stat"))) == myPid) {
                cocok.add(pid);
            }
        }
        int hasil = pidDariKecocokan(cocok);
        if (hasil > 0) {
            CACHE_PID_PROSES.put(p, hasil);
        }
        return hasil;
    }

    static int pidDariKecocokan(java.util.List<Integer> cocok) {
        return cocok != null && cocok.size() == 1 ? cocok.get(0) : -1;
    }

    static int ppidDariStat(String stat) {
        if (stat == null) {
            return -1;
        }
        int tutup = stat.lastIndexOf(')');
        if (tutup < 0) {
            return -1;
        }
        int n = stat.length();
        int i = tutup + 1;
        while (i < n && (stat.charAt(i) == ' ' || stat.charAt(i) == '\t')) {
            i++;
        }
        while (i < n && stat.charAt(i) != ' ' && stat.charAt(i) != '\t') {
            i++;
        }
        while (i < n && (stat.charAt(i) == ' ' || stat.charAt(i) == '\t')) {
            i++;
        }
        int j = i;
        if (j < n && (stat.charAt(j) == '-' || stat.charAt(j) == '+')) {
            j++;
        }
        int awalAngka = j;
        while (j < n && stat.charAt(j) >= '0' && stat.charAt(j) <= '9') {
            j++;
        }
        if (j == awalAngka) {
            return -1;
        }
        try {
            return Integer.parseInt(stat.substring(i, j));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String bacaBarisProc(File f) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f),
                        StandardCharsets.UTF_8), 2048)) {
            return r.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    private static volatile int cachedChildPid = -1;
    private static volatile long cachedChildPidAt = 0;

    private static final long CHILD_PID_TTL_MS = 120_000;

    private static volatile long rssCacheKb = -1;
    private static volatile int rssCachePid = -1;
    private static volatile long rssCacheAt = 0;
    private static final long RSS_CACHE_TTL_MS = 5_000;

    public static long processRssKb() {

        if (!running) {
            return -1;
        }
        int pid = -1;
        Process p = process;
        if (p != null) {
            pid = pidOf(p);
        }
        if (pid < 0) {
            long now = SystemClock.elapsedRealtime();
            int cached = cachedChildPid;
            if (cached >= 0 && now - cachedChildPidAt < CHILD_PID_TTL_MS
                    && pidMilikiServer(cached)) {
                pid = cached;
            } else {
                pid = findChildPid();
                cachedChildPid = pid;
                cachedChildPidAt = now;
            }
        }
        if (pid < 0) {
            return -1;
        }
        long nowRss = SystemClock.elapsedRealtime();
        if (pid == rssCachePid && nowRss - rssCacheAt < RSS_CACHE_TTL_MS) {
            return rssCacheKb;
        }
        long hasil = -1;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream("/proc/" + pid + "/status"),
                        StandardCharsets.UTF_8), 2048)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("VmRSS:")) {

                    String angka = line.substring(6).trim();
                    int sp = angka.indexOf(' ');
                    if (sp >= 0) {
                        angka = angka.substring(0, sp);
                    }
                    try {
                        hasil = Long.parseLong(angka);
                    } catch (NumberFormatException nfe) {
                        hasil = -1;
                    }
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        rssCachePid = pid;
        rssCacheKb = hasil;
        rssCacheAt = nowRss;
        return hasil;
    }

    private static final Object KUNCI_PROC = new Object();
    private static java.util.List<Integer> cachePidSeUid = null;
    private static long cachePidSeUidAt = 0;
    private static final long PID_CACHE_TTL_MS = 8000;

    private static void segarkanCachePid() {
        synchronized (KUNCI_PROC) {
            cachePidSeUid = null;
            cachePidSeUidAt = 0;
        }
    }

    private static java.util.List<Integer> kandidatPidSeUid() {
        long kiniCache = SystemClock.elapsedRealtime();
        synchronized (KUNCI_PROC) {
            if (cachePidSeUid != null && kiniCache - cachePidSeUidAt < PID_CACHE_TTL_MS) {
                return cachePidSeUid;
            }
        }
        java.util.List<Integer> keluar = new java.util.ArrayList<>();
        try {
            File[] dirs = new File("/proc").listFiles();
            if (dirs == null) {
                return keluar;
            }
            int myUid = android.os.Process.myUid();
            int myPid = android.os.Process.myPid();
            for (File d : dirs) {
                String name = d.getName();
                if (name.isEmpty() || !Character.isDigit(name.charAt(0))) {
                    continue;
                }
                try {
                    int pid = Integer.parseInt(name);
                    if (pid == myPid) {
                        continue;
                    }
                    if (readProcUid(d) != myUid) {
                        continue;
                    }
                    keluar.add(pid);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        java.util.List<Integer> beku =
                java.util.Collections.unmodifiableList(keluar);
        synchronized (KUNCI_PROC) {
            cachePidSeUid = beku;
            cachePidSeUidAt = SystemClock.elapsedRealtime();
        }
        return beku;
    }

    private static int findChildPid() {
        int myPid = android.os.Process.myPid();
        java.util.List<Integer> cocok = new java.util.ArrayList<>();
        try {
            for (int pid : kandidatPidSeUid()) {
                if (pid == myPid) {
                    continue;
                }
                try {
                    File dir = new File("/proc/" + pid);
                    if (!cmdlineServer(readProcCmdline(dir))) {
                        continue;
                    }
                    if (ppidDariStat(bacaBarisProc(new File(dir, "stat"))) == myPid) {
                        cocok.add(pid);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return pidDariKecocokan(cocok);
    }

    private void killStaleVaultwarden() {
        try {
            int myPid = android.os.Process.myPid();
            int childPid = runningChildPid();
            // PID anak disegarkan PALING BANYAK sekali selama loop: dulu
            // tiap kandidat memanggil runningChildPid() lagi (di pra-API
            // 26 itu pemindaian /proc penuh) sehingga Start membayar
            // pemindaian kuadratik (Audit 847). Nilai basi sesaat aman:
            // arah kesalahannya selalu melewatkan bunuh, bukan membunuh
            // anak yang hidup.
            int childPidSegar = Integer.MIN_VALUE;
            for (int pid : kandidatPidSeUid()) {
                try {
                    if (pid == myPid || pid == childPid) {
                        continue;
                    }
                    String cmd = readProcCmdline(new File("/proc/" + pid));
                    if (bolehBunuhBasi(cmd)) {

                        if (childPidSegar == Integer.MIN_VALUE) {
                            childPidSegar = runningChildPid();
                        }
                        if (pid == myPid || pid == childPidSegar) {
                            continue;
                        }
                        // Anak yang BENAR-BENAR hidup tetapi PID-nya tak
                        // teridentifikasi (scan /proc ambigu — lazim di
                        // API 21-25 saat dua anak sempat hidup bersamaan)
                        // dan kandidat ini berinduk ke aplikasi ini: jangan
                        // dibunuh, bisa jadi ia yang sedang berjalan.
                        // childPid -1 TANPA proses hidup bukan ambiguitas
                        // (keadaan normal sesudah Stop): kandidat memang
                        // basi dan wajib dibersihkan (Audit 612, dikoreksi
                        // Audit 622). Yatim berinduk lain tetap dibersihkan.
                        int ppid = ppidDariStat(bacaBarisProc(
                                new File(new File("/proc/" + pid), "stat")));
                        if (lewatiBunuhBasi(
                                isProcessAlive() && childPidSegar < 0,
                                ppid, myPid)) {
                            continue;
                        }
                        if (!pidMilikiServer(pid)) {
                            continue;
                        }
                        android.os.Process.killProcess(pid);
                        appendLog("[app] Proses vaultwarden lama (pid " + pid + ") dibersihkan.");
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static boolean bereskanServerYatim() {
        int myPid = android.os.Process.myPid();
        if (isProcessAlive() && pidOf(process) < 0) {
            return false;
        }
        for (int percobaan = 0; percobaan < 3; percobaan++) {

            segarkanCachePid();
            int childPid = pidOf(process);
            boolean ada = false;
            for (int pid : kandidatPidSeUid()) {
                String cmd;
                try {
                    cmd = readProcCmdline(new File("/proc/" + pid));
                } catch (Exception e) {
                    continue;
                }
                if (!pidYatimServer(pid, myPid, childPid, cmd)) {
                    continue;
                }
                ada = true;

                if (!pidMilikiServer(pid)) {
                    continue;
                }
                if (pid == myPid || pid == childPid) {
                    continue;
                }
                try {
                    android.os.Process.killProcess(pid);
                    catatLog("[app] Proses vaultwarden yatim (pid " + pid
                            + ") dibersihkan sebelum restore.");
                } catch (Exception ignored) {
                }
            }
            if (!ada) {
                return true;
            }

            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        segarkanCachePid();
        int childPidAkhir = pidOf(process);
        for (int pid : kandidatPidSeUid()) {
            if (pid != myPid && pid != childPidAkhir && pidMilikiServer(pid)) {
                catatLog("[app] Proses vaultwarden yatim (pid " + pid
                        + ") masih hidup - restore dibatalkan.");
                return false;
            }
        }
        return true;
    }

    static boolean cmdlineServer(String cmd) {
        return cmd != null && cmd.contains("/bin/vaultwarden-")
                && !cmd.contains("--version");
    }

    static boolean bolehBunuhBasi(String cmd) {
        return cmdlineServer(cmd);
    }

    static boolean lewatiBunuhBasi(boolean anakHidupTakTeridentifikasi,
            int ppid, int myPid) {
        return anakHidupTakTeridentifikasi && ppid == myPid;
    }

    static boolean pidYatimServer(int pid, int myPid, int childPid, String cmd) {
        return pid >= 0 && pid != myPid && pid != childPid && cmdlineServer(cmd);
    }

    static boolean pidMilikiServer(int pid) {
        if (pid < 0) {
            return false;
        }
        try {
            return cmdlineServer(readProcCmdline(new File("/proc/" + pid)));
        } catch (Exception e) {
            return false;
        }
    }

    private int runningChildPid() {
        return pidOf(process);
    }

    private static String readProcCmdline(File dir) {
        File f = new File(dir, "cmdline");
        if (!f.canRead()) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            // Baca sampai habis (satu read() tak menjamin buffer penuh)
            // dengan plafon 8192: cmdline yang terpotong dulu bisa
            // memutus pengecualian "--version" di cmdlineServer yang
            // letaknya paling akhir (Audit 611).
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() >= 8192) {
                    break;
                }
            }
            if (out.size() <= 0) {
                return null;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8)
                    .replace('\u0000', ' ').trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static int readProcUid(File dir) {

        try (BufferedReader r = new BufferedReader(
                new java.io.FileReader(new File(dir, "status")), 2048)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("Uid:")) {

                    int i = 4;
                    int n = line.length();
                    while (i < n && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
                        i++;
                    }
                    int j = i;
                    while (j < n && line.charAt(j) >= '0' && line.charAt(j) <= '9') {
                        j++;
                    }
                    if (j > i) {
                        return Integer.parseInt(line.substring(i, j));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    // Audit 2781: satu definisi "folder di storage bersama"
    // untuk peringatan log Start dan peringatan inline di
    // Settings - jalur di volume bersama (/sdcard atau
    // /storage/...) DI LUAR area khusus aplikasi Android/data
    // atau Android/media, yang dilindungi sistem dari aplikasi
    // lain. (Di Android lama area itu perlindungannya lebih
    // lemah; peringatan ini menyasar folder yang sungguh
    // terbuka seperti /sdcard/vaultwarden.)
    static boolean folderDiStorageBersama(String path) {
        if (path == null) {
            return false;
        }
        // Audit 2796: awalan disamakan dengan diStoragePublik -
        // /mnt/sdcard dan /mnt/media_rw juga volume bersama,
        // dulu folder data yang ditulis lewat awalan itu lolos
        // tanpa peringatan.
        boolean diVolume = path.startsWith("/sdcard/") || path.startsWith("/storage/")
                || path.startsWith("/mnt/sdcard/") || path.startsWith("/mnt/media_rw/")
                || path.equals("/sdcard") || path.equals("/storage")
                || path.equals("/mnt/sdcard") || path.equals("/mnt/media_rw");
        if (!diVolume) {
            return false;
        }
        return !path.contains("/Android/data/") && !path.contains("/Android/media/");
    }

    public static boolean isPortBusy(int port) {
        if (port < 1 || port > 65535) {
            return true;
        }

        // Audit 3584: server hanya bind ROCKET_ADDRESS
        // 0.0.0.0 (IPv4) - port yang hanya sibuk di IPv6
        // tak menolak Start. Probe bind 0.0.0.0 lewat
        // ServerSocket Java dual-stack ikut menilai IPv6
        // (pemegang ::1 saja membuat bind wildcard gagal
        // di JVM runner), jadi probe memakai alamat IPv4
        // per antarmuka: pemegang 0.0.0.0, 127.0.0.1,
        // dan :: dual-stack tetap tertangkap, pemegang
        // IPv6-only lolos seperti bind Rocket sungguhan.
        // Audit 3662: loopback saja melewatkan pemegang
        // alamat IPv4 eksternal spesifik (192.168.x.x)
        // yang tetap menabrak bind wildcard Rocket -
        // probe tiap alamat IPv4 lokal satu per satu.
        for (String alamat : alamatProbeIpv4()) {
            if (!bisaBind(alamat, port)) {
                return true;
            }
        }
        return false;
    }

    // Audit 3662: daftar alamat probe IPv4 - selalu
    // memuat loopback, ditambah tiap alamat IPv4
    // antarmuka yang hidup; enumerasi gagal/kosong
    // jatuh ke loopback saja seperti perilaku lama.
    static List<String> alamatProbeIpv4() {
        List<String> hasil = new ArrayList<>();
        hasil.add("127.0.0.1");
        try {
            java.util.Enumeration<NetworkInterface> daftar =
                    NetworkInterface.getNetworkInterfaces();
            while (daftar != null && daftar.hasMoreElements()) {
                NetworkInterface antarmuka = daftar.nextElement();
                try {
                    if (!antarmuka.isUp()) {
                        continue;
                    }
                } catch (Exception ignored) {
                }
                java.util.Enumeration<InetAddress> alamat =
                        antarmuka.getInetAddresses();
                while (alamat != null && alamat.hasMoreElements()) {
                    InetAddress a = alamat.nextElement();
                    if (a instanceof java.net.Inet4Address) {
                        String host = a.getHostAddress();
                        if (host != null && !hasil.contains(host)) {
                            hasil.add(host);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return hasil;
    }

    // Audit 2775: ketersediaan IPv6 dicek struktural dari
    // daftar antarmuka, bukan ditebak dari substring pesan
    // exception (pesannya tergantung JVM/OS dan bisa membuat
    // Start ditolak salah sebagai "port sibuk"). Bila enumerasi
    // gagal, anggap tersedia - bind sungguhan yang memutuskan.
    static boolean ipv6Tersedia() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> daftar =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (daftar != null && daftar.hasMoreElements()) {
                java.util.Enumeration<java.net.InetAddress> alamat =
                        daftar.nextElement().getInetAddresses();
                while (alamat.hasMoreElements()) {
                    if (alamat.nextElement() instanceof java.net.Inet6Address) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
            return true;
        }
        return false;
    }

    static boolean bisaBind(String host, int port) {
        if (host.contains(":") && !ipv6Tersedia()) {
            return true;
        }
        try (ServerSocket s = new ServerSocket()) {

            try {
                s.setReuseAddress(true);
            } catch (Exception ignored) {
            }
            s.bind(new InetSocketAddress(host, port));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean gagalIzinBind(String host, int port) {
        try (ServerSocket s = new ServerSocket()) {
            try {
                s.setReuseAddress(true);
            } catch (Exception ignored) {
            }
            s.bind(new InetSocketAddress(host, port));
            return false;
        } catch (Exception e) {
            String rendah = String.valueOf(e.getMessage())
                    .toLowerCase(java.util.Locale.US);
            return rendah.contains("eacces") || rendah.contains("permission denied");
        }
    }

    public static boolean portButuhRoot(int port) {
        if (port < 1 || port > 65535) {
            return false;
        }
        return gagalIzinBind("0.0.0.0", port) || gagalIzinBind("::", port);
    }

    static String tailLog(int lines) {
        synchronized (logBuffer) {
            int len = logBuffer.length();

            int[] mulai = new int[Math.max(0, lines)];
            int[] akhir = new int[Math.max(0, lines)];
            int hitung = 0;
            int end = len;
            for (int i = len - 1; i >= -1 && hitung < mulai.length; i--) {
                if (i < 0 || logBuffer.charAt(i) == '\n') {
                    int start = i + 1;
                    int e = end;
                    while (e > start && (logBuffer.charAt(e - 1) == '\r'
                            || logBuffer.charAt(e - 1) == '\n')) {
                        e--;
                    }
                    if (e > start && !rentangKosong(logBuffer, start, e)) {
                        mulai[hitung] = start;
                        akhir[hitung] = e;
                        hitung++;
                    }
                    end = i;
                }
            }
            StringBuilder sb = new StringBuilder();
            for (int k = hitung - 1; k >= 0; k--) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(logBuffer, mulai[k], akhir[k]);
            }
            return sb.toString();
        }
    }

    static boolean rentangKosong(CharSequence s, int start, int end) {
        for (int i = start; i < end; i++) {
            if (!Character.isWhitespace(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static int logLength() {
        synchronized (logBuffer) {
            return logBuffer.length();
        }
    }

    public static long logVersion() {
        return logVer;
    }

    // Audit 3499: generasi buffer log kini; berubah berarti isi
    // lama terpotong/terkosongkan dan posisi delta lama tak sah.
    public static long generasiLog() {
        return generasiLog;
    }

    private static volatile long flushCatatTerakhirMs = 0;

    public static void catatLog(String line) {
        if (line == null) {
            return;
        }
        line = potongBarisLog(line);
        String stamp = tulisBarisLog(line);
        tulisKeBerkasLog(stamp, line);
        long kini = System.currentTimeMillis();
        if (kini - flushCatatTerakhirMs >= 1000) {
            flushCatatTerakhirMs = kini;
            flushLogFile();
        }
    }

    private static void pangkasBufferTerkunci() {
        if (logBuffer.length() > LOG_TRIM_THRESHOLD) {
            int potongBuf = logBuffer.length() - MAX_LOG_CHARS / 2;
            if (potongBuf > 0 && potongBuf < logBuffer.length()
                    && Character.isLowSurrogate(logBuffer.charAt(potongBuf))
                    && Character.isHighSurrogate(logBuffer.charAt(potongBuf - 1))) {
                potongBuf++;
            }
            int batas = Math.min(logBuffer.length(), potongBuf + 4096);
            while (potongBuf < batas && logBuffer.charAt(potongBuf) != '\n') {
                potongBuf++;
            }
            if (potongBuf < logBuffer.length()) {
                potongBuf++;
            }
            logBuffer.delete(0, potongBuf);
            generasiLog++;
        }
    }

    static String shorten(String s, int max) {
        if (s == null || s.length() <= max) {
            return s == null ? "" : s;
        }
        int mulai = s.length() - max;

        if (mulai > 0 && Character.isLowSurrogate(s.charAt(mulai))
                && Character.isHighSurrogate(s.charAt(mulai - 1))) {
            mulai++;
        }
        return s.substring(mulai);
    }

    static String ekorLogTelegram(String ekor, int maks) {
        String aman = LogActivity.butuhSamaran(ekor)
                ? LogActivity.samarkanLog(ekor) : ekor;
        return shorten(aman, maks);
    }

    private static final class PenungguProses {
        final java.util.concurrent.atomic.AtomicBoolean mati =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread thread;
    }

    private static final java.util.Map<Process, PenungguProses> PENUNGGU_PROSES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    static boolean waitForOrKill(Process p, long timeoutMillis) throws InterruptedException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return p.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
        }
        PenungguProses penunggu;
        synchronized (PENUNGGU_PROSES) {
            penunggu = PENUNGGU_PROSES.get(p);
            if (penunggu == null) {
                penunggu = new PenungguProses();
                PENUNGGU_PROSES.put(p, penunggu);
            }
            if (penunggu.thread == null) {
                final PenungguProses pegangan = penunggu;
                Thread t = new Thread(() -> {
                    try {
                        p.waitFor();
                    } catch (Exception ignored) {
                        catatLog("[app] Penunggu proses terganggu: " + ignored);
                    } finally {
                        pegangan.mati.set(true);
                    }
                }, "vw-wait");
                t.setDaemon(true);
                penunggu.thread = t;
                t.start();
            }
        }
        try {
            penunggu.thread.join(timeoutMillis);
        } finally {
            // Entri dibuang juga pada jalur interupsi: proses yang sudah
            // terkonfirmasi mati tak boleh menyisakan entri hanya karena
            // pemanggilnya terinterupsi saat join (Audit 845).
            if (penunggu.mati.get()) {
                synchronized (PENUNGGU_PROSES) {
                    if (PENUNGGU_PROSES.get(p) == penunggu) {
                        PENUNGGU_PROSES.remove(p);
                    }
                }
            }
        }
        return penunggu.mati.get();
    }

    static int jumlahPenungguProses() {
        synchronized (PENUNGGU_PROSES) {
            return PENUNGGU_PROSES.size();
        }
    }

    // Audit 2994: kini mengembalikan kematian yang
    // TERKONFIRMASI agar pemanggil tak mengklaim
    // berhenti sebelum proses sungguh mati.
    static boolean matikanProsesTegas(Process p, long tungguMs) {
        if (p == null) {
            return true;
        }
        try {
            p.destroy();
            if (waitForOrKill(p, tungguMs)) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                p.destroyForcibly();
            } else {
                p.destroy();
            }
            return waitForOrKill(p, 3000);
        } catch (Exception ignored) {
            return !alive(p);
        }
    }

    private void jagaWakeLock() {
        try {
            boolean perlu;
            synchronized (KUNCI_WAKELOCK) {
                // Audit 3013: lock yang dipegang pun
                // disegarkan proaktif sesudah 11 jam,
                // sebelum batas sistem 12 jam melepasnya.
                perlu = running && autoRestart
                        && (wakeLock == null || !wakeLock.isHeld()
                                || wakeLockPerluSegar(wakeLockSejakElapsed,
                                        SystemClock.elapsedRealtime()));
            }
            if (perlu) {
                acquireWakeLock();
            }
        } catch (Exception ignored) {
        }
    }

    private void acquireWakeLock() {

        synchronized (KUNCI_WAKELOCK) {
            releaseWakeLockDalam();
            try {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vaultwarden:server");

                    try {
                        wakeLock.acquire(12L * 3600 * 1000L);
                        wakeLockSejakElapsed =
                                SystemClock.elapsedRealtime();
                    } catch (Exception e) {
                        wakeLock = null;
                        wakeLockSejakElapsed = 0;
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void releaseWakeLockDalam() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
        }
        wakeLock = null;
        wakeLockSejakElapsed = 0;
    }

    private void releaseWakeLock() {
        synchronized (KUNCI_WAKELOCK) {
            releaseWakeLockDalam();
        }
    }

    @Override
    public void onDestroy() {
        synchronized (KUNCI_TUNDA) {
            hancur = true;
        }
        notifForeground = false;

        healthActive = false;
        nomorStop.incrementAndGet();
        mulaiSetelahProsesMati.set(false);
        startSusulanDiminta = false;
        batalUtama(healthTick);
        batalUtama(restartTunda);
        batalUtama(startTunda);
        flushLogFile();

        // Audit 1577: potret proses + pasang batalStart
        // di dalam KUNCI_PROSET seperti stopServer — di
        // luar kunci, thread start yang sedang
        // melahirkan proses bisa menyelesaikan
        // kelahiran sesudah potret null dibaca,
        // menyisakan proses yatim yang tak dibunuh
        // siapa pun (tetap memegang port + wake lock).
        final Process p;
        synchronized (KUNCI_PROSET) {
            batalStart = true;
            p = process;
        }
        if (p != null) {
            tandaiStopDisengaja(p);
            try {
                p.destroy();
            } catch (Exception ignored) {
            }
            Thread stopper = new Thread(() -> {
                try {
                    matikanProsesTegas(p, 5000);
                } catch (Exception ignored) {
                }
                try {
                    lepasProses(p, this::efekProsesBerhenti);
                } catch (Exception ignored) {
                }
                hapusTandaStop(p);
                jalankanStartTertundaStop();
                // Audit 2963: wake lock baru
                // dilepas di ujung kerja thread
                // ini (berpenjaga: proses sudah
                // terbukti mati lewat
                // lepasProses di atas), bukan
                // oleh onDestroy di awal.
                releaseWakeLockBilaBerhenti();
            }, "vw-stop");
            stopper.setDaemon(true);
            stopper.start();
        }

        // Audit 2963: dulu releaseWakeLock()
        // tanpa syarat di sini - satu-satunya
        // jalur yang melanggar invarian
        // releaseWakeLockBilaBerhenti: lock
        // lepas padahal thread vw-stop masih
        // bekerja membunuh proses (sampai
        // +/-8 dtk), sehingga niat stop bisa
        // kalah diam-diam dan proses yatim
        // tetap melayani. Bila ada proses,
        // pelepasannya kini di ujung thread
        // vw-stop; batas 12 jam akuisisi
        // tetap jadi jaring terakhir.
        if (p == null) {
            releaseWakeLock();
        }
        super.onDestroy();
    }
}
