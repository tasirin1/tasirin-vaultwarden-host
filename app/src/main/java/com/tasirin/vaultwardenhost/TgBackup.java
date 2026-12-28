package com.tasirin.vaultwardenhost;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.annotation.SuppressLint;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.SecureRandom;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.Comparator;
import java.util.UUID;
import java.util.Iterator;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONObject;

public final class TgBackup {

    public static final String KEY_TG_TOKEN = "tg_token";
    public static final String KEY_TG_CHAT = "tg_chat";
    public static final String KEY_TG_AUTO = "tg_auto";
    static final String KEY_RESTORE_TANDA = "restore_tanda_ms";
    public static final String KEY_TG_LAST = "tg_last_backup";
    public static final String KEY_TG_PASS = "tg_pass";
    public static final String KEY_TG_LAST_FILE = "tg_last_file";
    public static final String KEY_TG_LAST_NAME = "tg_last_name";
    public static final String KEY_TG_LAST_BOT_ID = "tg_last_bot_id";

    public static final String KEY_BACKUP_TERTUNDA = "tg_backup_tertunda";
    public static final String KEY_TUNDA_JAM_HITUNG = "tg_tunda_jam_hitung";
    static final int BATAS_TUNDA_JAM_BACKUP = 36;
    private static final String KEY_TG_LOW_STORAGE = "tg_low_storage_notified";
    // Audit 1017: stempel peringatan storage terakhir — peringatan
    // kondisi menetap boleh diulang sesudah 24 jam, bukan satu-tembak.
    private static final String KEY_TG_LOW_STORAGE_MS =
            "tg_low_storage_warned_ms";

    public static void migrateAutoPref(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            java.util.Map<String, ?> semua;
            try {
                semua = sp.getAll();
            } catch (Exception ignored) {
                return;
            }
            if (semua == null) {
                return;
            }
            if (semua.containsKey("tg_backup_on_start")) {
                Boolean lama = koersiBoolean(semua.get("tg_backup_on_start"));
                if (Boolean.TRUE.equals(lama)
                        && !Boolean.TRUE.equals(koersiBoolean(semua.get(KEY_TG_AUTO)))) {
                    sp.edit().putBoolean(KEY_TG_AUTO, true).apply();
                }
                sp.edit().remove("tg_backup_on_start").apply();
            }
            if (semua.containsKey("tg_full")) {
                sp.edit().remove("tg_full").apply();
            }
        } catch (Exception ignored) {
            ServerService.catatLog("[tg] Migrasi pref auto-backup gagal: " + ignored);
        }
    }

    private static final long LOW_STORAGE_BYTES = 500L * 1024 * 1024;

    static final byte[] MAGIC_SQLITE =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);

    private static java.util.concurrent.ThreadFactory pabrikPesan(final String nama) {
        return r -> {
            Thread t = new Thread(r, nama);
            t.setDaemon(true);
            return t;
        };
    }

    // Audit 2879: tugas kirim berlabel cuplikan isi
    // (tersamar) agar pesan yang gugur dari antrean
    // penuh teridentifikasi di log, bukan anonim.
    private static final class TugasPesan implements Runnable {
        private final Runnable isi;
        private final String label;

        TugasPesan(Runnable isi, String label) {
            this.isi = isi;
            this.label = label;
        }

        @Override
        public void run() {
            isi.run();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static String labelPesan(String msg) {
        if (msg == null || msg.isEmpty()) {
            return "(pesan kosong)";
        }
        String satu = msg.replace('\n', ' ').replace('\r', ' ');
        if (satu.length() > 60) {
            // Audit 3270: jangan belah pasangan surrogate di batas
            // potong (pola pecahPesan) - emoji tepat di karakter
            // ke-60 jadi lone surrogate ("?") bila terbelah.
            int potong = 60;
            if (Character.isHighSurrogate(satu.charAt(potong - 1))
                    && Character.isLowSurrogate(satu.charAt(potong))) {
                potong--;
            }
            satu = satu.substring(0, potong);
        }
        return LogActivity.butuhSamaran(satu)
                ? LogActivity.samarkanLog(satu) : satu;
    }

    private static java.util.concurrent.RejectedExecutionHandler tolakPesan(
            final String gugur, final String penuh, final String catat) {
        return (tugas, eksekutor) -> {
            Runnable terbuang = null;
            try {
                if (!eksekutor.isShutdown()) {
                    terbuang = eksekutor.getQueue().poll();
                    if (!eksekutor.getQueue().offer(tugas)) {
                        try {
                            android.util.Log.w("TgBackup", gugur);
                        } catch (Exception ignored2) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                android.util.Log.w("TgBackup", penuh);
            } catch (Exception ignored) {
            }
            try {
                // Audit 2879: sebut isi pesan yang terbuang.
                ServerService.catatLog(terbuang != null
                        ? catat + " Terbuang: " + terbuang
                        : catat);
            } catch (Exception ignored) {
            }
        };
    }

    private static final ExecutorService TG_MSG_EXEC =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L,
                    java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(20),
                    pabrikPesan("vw-tgmsg"),
                    tolakPesan("Pesan gugur, antrean tetap penuh.",
                            "Antrean pesan Telegram penuh, pesan tertua dibuang.",
                            "[tg] Antrean pesan penuh, pesan tertua dibuang."));

    // Audit 2588: corong khusus lalu-lintas interaktif bot
    // (balasan perintah, menu tombol, edit panel) - dulu semua
    // menyatu di TG_MSG_EXEC bersama notifikasi server, jadi
    // satu kiriman notifikasi lambat di jaringan buruk menahan
    // balasan tombol bermenit-menit. Kini jalurnya terpisah;
    // urutan per antrean tetap serial seperti sebelumnya.
    private static final ExecutorService TG_INTERAKTIF_EXEC =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L,
                    java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(20),
                    pabrikPesan("vw-tgmsg-interaktif"),
                    tolakPesan("Pesan interaktif gugur, antrean tetap penuh.",
                            "Antrean pesan interaktif penuh, pesan tertua dibuang.",
                            "[tg] Antrean pesan interaktif penuh, pesan tertua dibuang."));

    private static final String ENC_MAGIC = "VWB1";

    static final String ENC_MAGIC_V2 = "VWB2";

    static final String ENC_MAGIC_V3 = "VWB3";

    static boolean magicDikenal(String m) {
        return ENC_MAGIC.equals(m) || ENC_MAGIC_V2.equals(m) || ENC_MAGIC_V3.equals(m);
    }

    // Audit 2791: backup BARU memakai 600.000 iterasi
    // (patokan OWASP PBKDF2-HMAC-SHA256; sama seperti PIN
    // sejak Audit 2765). Jumlah iterasi tertulis di header
    // VWB3, jadi backup lama tetap terbaca dengan iterasi
    // aslinya; jalur tanpa pabrik SHA-256 memakai tingkat
    // legasi 100.000.
    static int iterasiKdfBackup(boolean pabrik) {
        return pabrik ? 600_000 : 100_000;
    }

    static int iterasiKdfBackup() {
        return iterasiKdfBackup(PinCrypto.pabrikTersedia());
    }

    static byte[] iterKeByte(int v) {
        return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    static int byteKeIter(byte[] b) {
        if (b == null || b.length != 4) {
            return -1;
        }
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16)
                | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

    private static final String TG_API = "https://api.telegram.org/bot";
    private static final int KEEP_BACKUPS = 10;

    static final long BATAS_JAM_WAJAR_MS = 1704067200000L;

    private TgBackup() {
    }

    private static final Object KUNCI_NAMA_BACKUP = new Object();

    static String namaBackupUnik(String dasar, java.util.Set<String> dipakai) {
        if (dipakai == null || !dipakai.contains(dasar)) {
            return dasar;
        }
        int titik = dasar.lastIndexOf('.');
        String awal = titik < 0 ? dasar : dasar.substring(0, titik);
        String akhir = titik < 0 ? "" : dasar.substring(titik);
        int i = 1;
        String nama;
        do {
            nama = awal + "-" + (i++) + akhir;
        } while (dipakai.contains(nama));
        return nama;
    }

    static java.util.Set<String> namaFileDi(File dir) {
        java.util.Set<String> ada = new java.util.HashSet<>();
        File[] isi = dir == null ? null : dir.listFiles();
        if (isi != null) {
            for (File f : isi) {
                ada.add(f.getName());
            }
        }
        return ada;
    }

    static boolean dbSiap(File f) {
        return f != null && f.isFile() && f.length() > 0 && isSqliteFile(f);
    }

    public static final long TUNGGU_BOOT_MS = 5L * 60 * 1000;

    static final long TUNDA_ULANG_BACKUP_JAM_MS = 10L * 60 * 1000;

    static final int REQ_TUNDA_BOOT = 101;

    static final int REQ_START_SERVER = 102;
    static final int REQ_START_SERVER_RESTART = 103;
    static final int REQ_START_SERVER_BACKUP = 104;

    // Audit 2847: slot alarm cadangan trampolin
    // (jaring pengaman inexact) - kode terpisah agar
    // tak menimpa slot exact utama.
    static final int REQ_START_SERVER_CADANGAN = 105;
    static final int REQ_START_SERVER_RESTART_CADANGAN = 106;
    static final int REQ_START_SERVER_BACKUP_CADANGAN = 107;

    static final int REQ_HARIAN = 0;

    static final String EXTRA_TUNDA_BOOT = "tunda_boot";

    static final String KEY_ALARM_SECRET = "alarm_secret";

    private static volatile String rahasiaAlarmSesi = null;

    private static final Object KUNCI_RAHASIA_ALARM = new Object();

    static String rahasiaAlarm(android.content.Context ctx) {
        synchronized (KUNCI_RAHASIA_ALARM) {
            return rahasiaAlarmTerkunci(ctx);
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    private static String rahasiaAlarmTerkunci(android.content.Context ctx) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, android.content.Context.MODE_PRIVATE);
            String pilih = pilihRahasiaAlarm(rahasiaAlarmSesi,
                    amanString(sp, KEY_ALARM_SECRET, ""));
            if (pilih != null) {
                rahasiaAlarmSesi = pilih;
                return pilih;
            }
            byte[] b = new byte[16];
            SECURE_RANDOM.nextBytes(b);
            String buat = Util.heks(b);

            rahasiaAlarmSesi = buat;
            boolean tersimpan = false;
            try {

                tersimpan = sp.edit().putString(KEY_ALARM_SECRET, simpanUntuk(KEY_ALARM_SECRET, buat)).commit();
            } catch (Exception ignored) {
            }
            if (!tersimpan) {
                ServerService.catatLog("[tg] Rahasia alarm gagal disimpan"
                        + " (storage penuh?) - alarm tetap diverifikasi lewat sesi"
                        + " proses ini; backup terjadwal bisa hilang bila proses mati.");
            }
            return buat;
        } catch (Exception e) {
            return "";
        }
    }

    static String pilihRahasiaAlarm(String sesi, String tersimpan) {
        if (hex32(sesi)) {
            return sesi;
        }
        return hex32(tersimpan) ? tersimpan : null;
    }

    static boolean rahasiaAlarmCocok(android.content.Context ctx, android.content.Intent intent) {
        if (intent == null) {
            return false;
        }
        try {
            String got = intent.getStringExtra(AlarmReceiver.EXTRA_RAHASIA);
            String want = rahasiaAlarm(ctx);
            if (got == null || want == null || got.isEmpty() || want.isEmpty()) {
                return false;
            }
            return java.security.MessageDigest.isEqual(
                    got.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    want.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean bolehBackupSusulanBoot(long lastBackupMs, long sekarangMs) {
        if (!jamStbWajar(sekarangMs)) {
            return false;
        }
        if (lastBackupMs > 0 && sekarangMs < lastBackupMs) {
            return false;
        }
        return sudahGantiHari(lastBackupMs, sekarangMs);
    }

    // Audit 1073: keputusan jalur kejar-waktu AlarmReceiver
    // (peristiwa jam/tanggal berubah) sebagai fungsi murni —
    // sebelumnya inline di onReceive sehingga pagar Audit 1027
    // tak teruji. True = mulai backup sekarang.
    static boolean bolehKejarBackupWaktu(long lastBackupMs, long sekarangMs) {
        if (lastBackupMs > 0 && sekarangMs >= lastBackupMs
                && sekarangMs - lastBackupMs < 3600_000L) {
            // Terlalu dekat dengan backup terakhir.
            return false;
        }
        if (lastBackupMs > 0 && sekarangMs < lastBackupMs) {
            // Audit 1027: jam dimundurkan — jangan kejar backup:
            // tanggal lokal yang mundur bukan hari baru, dan
            // stempel backup terakhir tak boleh ikut mundur.
            return false;
        }
        return sudahGantiHari(lastBackupMs, sekarangMs);
    }

    public static long sisaTungguBootMs(long elapsedMs) {
        long sisa = TUNGGU_BOOT_MS - Math.max(0, elapsedMs);
        return sisa > 0 ? sisa : 0;
    }

    public static boolean tundaBilaBootBaru(Context ctx, String label) {
        return tundaBilaBootBaruPada(ctx, label, SystemClock.elapsedRealtime());
    }

    static boolean tundaBilaBootBaruPada(Context ctx, String label, long elapsedMs) {
        if (sisaTungguBootMs(elapsedMs) <= 0) {
            return false;
        }
        boolean ok = jadwalTundaBoot(ctx);
        ServerService.catatLog("[tg] STB baru hidup - " + label + " ditunda"
                + " sampai sistem stabil"
                + (ok ? " (alarm terpasang)." : " (alarm gagal, coba jadwal berikut)."));
        // Audit 2976: nilai balik = hasil penjadwalan,
        // bukan sekadar "masih masa tunggu". Dulu true
        // dibuang-buang: pemanggil mengira penundaan
        // aman walau alarm gagal dan backup hilang.
        return ok;
    }

    public static boolean jadwalTundaBoot(Context ctx) {
        try {
            long kini = SystemClock.elapsedRealtime();
            return pasangAlarmTundaBoot(ctx, kini + sisaTungguBootMs(kini));
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean jedaTundaBackupSah(long jedaMs) {
        return jedaMs > 0;
    }

    static boolean bolehJadwalUlangJamBackup(int hitung) {
        return hitung >= 0 && hitung < BATAS_TUNDA_JAM_BACKUP;
    }

    public static boolean jadwalTundaBackupMs(Context ctx, long jedaMs) {
        if (!jedaTundaBackupSah(jedaMs)) {
            return false;
        }
        try {
            return pasangAlarmTundaBoot(ctx,
                    SystemClock.elapsedRealtime() + jedaMs);
        } catch (Exception ignored) {
            return false;
        }
    }

    static final long TRAMPOLIN_START_MS = 2000;

    // Audit 2847: jeda alarm cadangan trampolin.
    static final long TRAMPOLIN_CADANGAN_MS = 90_000;

    // Audit 2969: keputusan murni trampolin start - hanya
    // berarti di Android 12+ (di sanalah start FGS dari
    // background ditolak untuk aplikasi target 31+) dan hanya
    // bila alarm exact diizinkan; tanpa izin exact, jalur
    // tertunda lama yang berlaku.
    static boolean trampolinStartBoleh(int sdk, boolean exactDiizinkan) {
        return sdk >= 31 && exactDiizinkan;
    }

    // Audit 2969: pasang alarm exact sekali tembak yang
    // penyerahannya (konteks pengecualian resmi) menjalankan
    // ulang aksi start yang ditolak background. Rahasia alarm
    // sama seperti alarm backup lain.
    // Audit 2971: slot PendingIntent trampolin PER AKSI.
    // Identitas PendingIntent ditentukan request code +
    // filter intent (extra tak dihitung), jadi satu slot
    // bersama membuat dua trampolin dalam jendela yang sama
    // saling menimpa: aksi pertama hilang diam-diam padahal
    // pemanggilnya sudah dijawab berhasil. Tiap aksi penyala
    // kini slotnya sendiri; aksi tak dikenal jatuh ke slot
    // start umum.
    static int kodeTrampolin(String aksiLanjutan) {
        if (ServerService.ACTION_RESTART.equals(aksiLanjutan)) {
            return REQ_START_SERVER_RESTART;
        }
        if (ServerService.ACTION_TG_BACKUP.equals(aksiLanjutan)) {
            return REQ_START_SERVER_BACKUP;
        }
        return REQ_START_SERVER;
    }

    // Audit 2847: pasangan kodeTrampolin untuk slot
    // cadangan - pemetaan aksi yang sama, slot berbeda.
    static int kodeTrampolinCadangan(String aksiLanjutan) {
        if (ServerService.ACTION_RESTART.equals(aksiLanjutan)) {
            return REQ_START_SERVER_RESTART_CADANGAN;
        }
        if (ServerService.ACTION_TG_BACKUP.equals(aksiLanjutan)) {
            return REQ_START_SERVER_BACKUP_CADANGAN;
        }
        return REQ_START_SERVER_CADANGAN;
    }

    // Audit 3566: token trampolin sekali-konsumsi per
    // aksi. Alarm exact dan cadangannya membawa token
    // sama; penyerahan pertama mengonsumsinya sehingga
    // bunyi kedua (cadangan sesudah exact berhasil, mis.
    // sesudah pengguna Stop) tak menyalakan ulang.
    static String kunciTokenTrampolin(String aksiLanjutan) {
        return "trampolin_token_" + kodeTrampolin(aksiLanjutan);
    }

    // Audit 3566: boleh jalan hanya bila token intent
    // cocok dengan yang tersimpan; alarm lama tanpa token
    // (sebelum pembaruan) boleh hanya bila tak ada token
    // tersimpan yang menanti.
    static boolean trampolinTokenBolehJalan(String tokenIntent,
            String tokenTersimpan) {
        String i = tokenIntent == null ? "" : tokenIntent.trim();
        String t = tokenTersimpan == null ? "" : tokenTersimpan.trim();
        if (t.isEmpty()) {
            return i.isEmpty();
        }
        return t.equals(i);
    }

    static boolean konsumsiTokenTrampolin(Context ctx,
            String aksiLanjutan, String tokenIntent) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            String kunci = kunciTokenTrampolin(aksiLanjutan);
            String tersimpan = amanString(sp, kunci, "");
            if (!trampolinTokenBolehJalan(tokenIntent, tersimpan)) {
                return false;
            }
            if (!tersimpan.isEmpty()) {
                if (!sp.edit().remove(kunci).commit()) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3566: Stop membatalkan trampolin yang masih
    // menanti - token semua aksi dibersihkan dan alarm
    // exact + cadangan dibatalkan, agar server tak
    // menyala lagi melawan perintah Stop.
    public static void batalkanTrampolin(Context ctx) {
        try {
            android.content.SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor ed = sp.edit();
            String[] aksi = {ServerService.ACTION_START,
                    ServerService.ACTION_RESTART,
                    ServerService.ACTION_TG_BACKUP};
            for (String a : aksi) {
                ed.remove(kunciTokenTrampolin(a));
            }
            ed.commit();
            AlarmManager am = (AlarmManager) ctx.getSystemService(
                    Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            for (String a : aksi) {
                Intent intent = new Intent(ctx, AlarmReceiver.class)
                        .setAction(AlarmReceiver.ACTION_START_SERVER);
                am.cancel(PendingIntent.getBroadcast(ctx,
                        kodeTrampolin(a), intent, flags));
                am.cancel(PendingIntent.getBroadcast(ctx,
                        kodeTrampolinCadangan(a), intent, flags));
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 3675: alarm trampolin hanya boleh dipasang
    // bila token sekali-konsumsinya terbukti tersimpan
    // sinkron - apply() yang belum flush saat proses mati
    // membuat receiver menolak alarm yang dilaporkan
    // berhasil dijadwalkan.
    static boolean trampolinBolehPasangAlarm(boolean tokenTersimpan) {
        return tokenTersimpan;
    }

    public static boolean jadwalTrampolinStart(Context ctx, String aksiLanjutan) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return false;
            }
            boolean exact = true;
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    exact = am.canScheduleExactAlarms();
                } catch (Exception ignored) {
                    exact = false;
                }
            }
            if (!trampolinStartBoleh(Build.VERSION.SDK_INT, exact)) {
                return false;
            }
            // Audit 3566: token sekali-konsumsi disimpan
            // sebelum alarm dipasang; exact + cadangan
            // membawa token yang sama.
            String tokenTrampolin = java.util.UUID.randomUUID().toString();
            // Audit 3675: commit(), bukan apply() - kegagalan
            // simpan (disk penuh/proses mati sebelum flush)
            // dulu diabaikan lalu alarm tetap dipasang dan
            // dilaporkan berhasil, padahal receiver pasti
            // menolak token yang tak tersimpan. Gagal simpan
            // = gagal jadwalkan, jujur ke pemanggil + log.
            boolean tokenTersimpan;
            try {
                tokenTersimpan = ctx.getSharedPreferences(
                        ServerService.PREFS,
                        Context.MODE_PRIVATE).edit()
                        .putString(kunciTokenTrampolin(aksiLanjutan),
                                tokenTrampolin).commit();
            } catch (Exception e) {
                tokenTersimpan = false;
            }
            if (!trampolinBolehPasangAlarm(tokenTersimpan)) {
                ServerService.catatLog("[tg] Token trampolin"
                        + " gagal disimpan - alarm Start/Restart/"
                        + "backup jarak jauh tidak dipasang.");
                return false;
            }
            Intent intent = new Intent(ctx, AlarmReceiver.class)
                    .setAction(AlarmReceiver.ACTION_START_SERVER)
                    .putExtra(AlarmReceiver.EXTRA_AKSI_LANJUTAN, aksiLanjutan)
                    .putExtra(AlarmReceiver.EXTRA_TRAMPOLIN_TOKEN, tokenTrampolin)
                    .putExtra(AlarmReceiver.EXTRA_RAHASIA, rahasiaAlarm(ctx));
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx,
                    kodeTrampolin(aksiLanjutan), intent, flags);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + TRAMPOLIN_START_MS, pi);
            } else {
                return false;
            }
            // Audit 2847: jaring pengaman - alarm inexact
            // belakangan di slot sendiri. Bila alarm exact
            // tertunda sistem, cadangan ini tetap
            // menyerahkan start. Audit 3566: bunyi ganda
            // BUKAN tak berbahaya bila niat berubah di
            // antaranya (Stop) - token sekali-konsumsi
            // memastikan hanya penyerahan pertama yang jalan.
            try {
                PendingIntent piCadangan = PendingIntent.getBroadcast(ctx,
                        kodeTrampolinCadangan(aksiLanjutan), intent, flags);
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + TRAMPOLIN_CADANGAN_MS,
                        piCadangan);
            } catch (Exception ignored) {
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean pasangAlarmTundaBoot(Context ctx, long trigger) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return false;
            }
            Intent intent = new Intent(ctx, AlarmReceiver.class)
                    .setAction(AlarmReceiver.ACTION_TUNDA)
                    .putExtra(EXTRA_TUNDA_BOOT, true)
                    .putExtra(AlarmReceiver.EXTRA_RAHASIA, rahasiaAlarm(ctx));
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, REQ_TUNDA_BOOT, intent, flags);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                            throw new SecurityException("exact alarm tak diizinkan");
                        }
                        am.setExactAndAllowWhileIdle(
                                AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
                    } catch (Exception e) {

                        am.setAndAllowWhileIdle(
                                AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
                    }
                } else {
                    am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi);
                }
                return true;
            } catch (Exception ignored) {
                return false;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String backupTungguDb(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String dataDir = amanString(sp, ServerService.KEY_DATA_DIR,
                ServerService.dataDirBawaanSegar());
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        File db = new File(dataDir, "db.sqlite3");
        long batas = SystemClock.elapsedRealtime() + 30_000;
        while (!dbSiap(db)) {
            if (SystemClock.elapsedRealtime() >= batas) {
                throw new IOException("Database belum siap 30 dtk setelah Start"
                        + " - backup otomatis dilewati.");
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Backup otomatis dibatalkan.");
            }
        }

        if (tundaBilaBootBaru(ctx, "backup otomatis saat Start")) {
            return "STB baru hidup - backup otomatis saat Start ditunda"
                    + " sampai sistem stabil (alarm terpasang).";
        }

        return backupOtomatis(ctx);
    }

    public interface BackupStartUi {
        void toast(String s);
        void catat(String s);
        void jalankanUi(Runnable r);
    }

    static boolean jamStbWajar(long kiniMs) {
        return kiniMs >= BATAS_JAM_WAJAR_MS;
    }

    static String pesanJamStbSalah(long kiniMs) {
        String terbaca = Util.tanggalStb(kiniMs);
        return "Tanggal & jam STB salah (terbaca " + terbaca + ")."
                + " Sertifikat Telegram belum berlaku menurut jam itu sehingga backup GAGAL."
                + " Aktifkan Tanggal & waktu otomatis di Pengaturan STB"
                + " (butuh internet), atau atur manual ke hari ini, lalu ulangi backup.";
    }

    static String pesanGalatBackup(Exception e) {
        String inti = (e == null || e.getMessage() == null) ? String.valueOf(e) : e.getMessage();
        long kini = System.currentTimeMillis();
        if (!jamStbWajar(kini) || Updater.galatJamSertifikat(e)) {
            return "Backup gagal: " + pesanJamStbSalah(kini);
        }
        return "Backup gagal: " + redaksiDetailGalat(inti) + ". " + Updater.saranKoneksi(e);
    }

    // Audit 3521: stempel backup terakhir dari masa depan
    // (jam sempat maju lalu dikoreksi) dulu dinilai sudah
    // ganti hari di tiap Start sehingga backup otomatis
    // berulang sampai tanggal nyata menyusul. Cermin pagar
    // bolehKejarBackupWaktu/bolehBackupSusulanBoot.
    static boolean bolehBackupOtomatisStart(long lastBackupMs,
            long sekarangMs) {
        if (!jamStbWajar(sekarangMs)) {
            return false;
        }
        if (lastBackupMs > 0 && sekarangMs < lastBackupMs) {
            return false;
        }
        return sudahGantiHari(lastBackupMs, sekarangMs);
    }

    public static void maybeAutoBackup(Context ctx, BackupStartUi ui) {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        if (!amanBoolean(sp, KEY_TG_AUTO, false)) {
            return;
        }
        String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
        String chat = Util.amanTrim(amanString(sp, KEY_TG_CHAT, ""));
        if (token.isEmpty() || chat.isEmpty()) {
            ui.catat("[tg] Backup otomatis saat Start dilewati: token/chat belum diisi.");
            return;
        }
        long last = stempelEfektif(amanLong(sp, KEY_TG_LAST, 0),
                amanString(sp, KEY_TG_LAST_BOT_ID, null),
                TgBot.idBotDariToken(token));
        if (!bolehBackupOtomatisStart(last, System.currentTimeMillis())) {
            return;
        }

        if (!bolehBackupOtomatis(amanString(sp, KEY_TG_PASS, ""))) {
            ui.catat("[tg] " + pesanTolakPlainOtomatis());
            return;
        }

        if (tugasDataJalan()) {
            ui.catat("[tg] Backup otomatis saat Start dilewati:"
                    + " tugas backup/restore lain sedang berjalan.");
            return;
        }
        ui.catat("[tg] Backup otomatis saat Start akan dijalankan...");
        final Context app = ctx.getApplicationContext();

        boolean masuk = Util.jalankanLama(() -> {
            try {
                final String msg = backupTungguDb(app);
                ui.jalankanUi(() -> {
                    ui.toast(msg);
                    ui.catat("[tg] " + msg);
                });
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                ui.catat("[tg] " + pesanGalatBackup(e));
            }
        });
        // Audit 2962: penolakan antrean dulu sunyi (hanya
        // logcat) - kini tercatat di log aplikasi.
        if (!masuk) {
            ui.catat("[tg] Backup otomatis saat Start gagal dijalankan:"
                    + " antrean tugas latar penuh - backup akan dicoba"
                    + " pada Start berikutnya.");
        }
    }

    static boolean bolehBackupOtomatis(String pass) {
        return pass != null && !pass.trim().isEmpty();
    }

    static String pesanTolakPlainOtomatis() {
        return "Backup otomatis dilewati: isi password backup di"
                + " Pengaturan agar backup ke Telegram terenkripsi. Tanpa password,"
                + " database vault terkirim tanpa enkripsi.";
    }

    static String pesanTolakPlainManual() {
        return "Backup dibatalkan: isi password backup di"
                + " Pengaturan agar backup ke Telegram terenkripsi. Tanpa password,"
                + " database vault terkirim tanpa enkripsi.";
    }

    public static String backupOtomatis(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        if (!bolehBackupOtomatis(amanString(sp, KEY_TG_PASS, ""))) {
            throw new IOException(pesanTolakPlainOtomatis());
        }
        return backupNow(ctx);
    }

    public static String backupNow(Context ctx) throws Exception {
        if (!kunciBackup()) {
            throw new IOException("Tugas backup/restore lain sedang berjalan,"
                    + " coba lagi sebentar.");
        }
        try {
            return backupNowIsi(ctx);
        } finally {
            lepasBackup();
        }
    }

    // Audit 3347: cache null wajib ditolak di awal dengan
    // IOException yang jelas - new File((File) null, ...)
    // TIDAK melempar NPE (javadoc File(File, String):
    // induk null berarti child dipakai apa adanya,
    // relatif terhadap direktori kerja), jadi tanpa
    // penjaga ini snapshot DB mendarat di direktori
    // kerja proses (atau gagal dengan galat membingungkan
    // "gagal menyalin berkas database"); :814 sendiri
    // aman (sapuSnapshotBasi cek null), begitu pula :845
    // (createBackupZip jatuh ke backupDir bila dir null).
    static File direktoriSnapshotBackup(File cacheDir) throws IOException {
        if (cacheDir == null) {
            throw new IOException("Cache tak tersedia - backup dibatalkan,"
                    + " coba lagi sebentar.");
        }
        return new File(cacheDir, "vwsnap-" + System.nanoTime());
    }

    private static String backupNowIsi(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
        String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
        String chat = Util.amanTrim(amanString(sp, KEY_TG_CHAT, ""));
        if (token.isEmpty() || chat.isEmpty()) {
            throw new IOException("Bot token / chat ID belum diisi.");
        }
        // Audit 3183: format chat ID divalidasi di sini, sebelum
        // snapshot/zip/enkripsi yang mahal - dulu baru diperiksa
        // sesudah .enc jadi (dan .enc itu memakan satu slot
        // retensi KEEP_BACKUPS walau backup lalu gagal).
        if (!semuaChatAman(chat)) {
            throw new IOException("Chat ID Telegram tidak valid"
                    + " - periksa pengaturan bot.");
        }
        long kini = System.currentTimeMillis();
        if (!jamStbWajar(kini)) {
            throw new IOException(pesanJamStbSalah(kini));
        }
        String dataDir = amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        File db = new File(dataDir, "db.sqlite3");
        if (!db.exists()) {
            throw new IOException("Database belum ada.");
        }

        String pass = amanString(sp, KEY_TG_PASS, "");
        boolean terenkripsi = bolehBackupOtomatis(pass);
        if (!terenkripsi) {
            throw new IOException(pesanTolakPlainManual());
        }

        String cachePath = "";
        try {
            File c = ctx.getCacheDir();
            cachePath = c == null ? "" : c.getAbsolutePath();
            sapuZipPlainCacheBasi(c);
        } catch (Exception ignored) {
        }

        long isiDb = panjangBerkas(db)
                + panjangBerkas(new File(dataDir, "db.sqlite3-wal"))
                + panjangBerkas(new File(dataDir, "db.sqlite3-shm"));
        long isiLampiran = folderBytesWalk(new File(dataDir, "attachments"))
                + folderBytesWalk(new File(dataDir, "sends"))
                + panjangBerkas(new File(dataDir, "rsa_key.pem"));
        // Audit 3567: cache + folder data umumnya satu
        // partisi userdata - puncak gabungan (zip cache +
        // .enc data + hasil dekripsi roundtrip cache
        // ~3x) dinilai terhadap kolam bebas yang sama,
        // bukan dua gerbang terpisah 2x/1x. Ruang bebas
        // diukur segar tanpa memo.
        boolean satuFs = satuFilesystem(cachePath, dataDir);
        for (String folder : folderCekRuangBackup(dataDir, cachePath)) {
            boolean folderCache = folder != null && cachePath != null
                    && folder.trim().equals(cachePath.trim());
            long butuh = ruangBackupDibutuhkan(isiDb, isiLampiran,
                    folderCache, terenkripsi, satuFs);
            long free = freeBytesSegar(ctx, folder);
            if (free < 0) {
                // Audit 2881: cek dilewati tercatat, bukan diam.
                ServerService.catatLog("[tg] Cek ruang backup tak bisa"
                        + " dilakukan (ruang bebas tak terbaca) di "
                        + folder + " - cek dilewati.");
            }
            if (free >= 0 && free < butuh) {
                throw new IOException("Storage kurang untuk backup (butuh "
                        + humanBytes(butuh) + ", sisa " + humanBytes(free)
                        + " di " + folder + ") - kosongkan penyimpanan atau"
                        + " hapus backup lama lalu ulangi.");
            }
        }

        checkpointWal(db);

        File zip = null;

        File cacheDir = ctx.getCacheDir();
        File snapDir = direktoriSnapshotBackup(cacheDir);
        sapuSnapshotBasi(cacheDir);
        try {
            for (int percobaan = 1; percobaan <= 2; percobaan++) {
                if (zip != null) {
                    try {
                        zip.delete();
                    } catch (Exception ignored) {
                    }
                    zip = null;
                }

                String galatSnap = snapshotDbKonsisten(new File(dataDir), snapDir);
                if (galatSnap != null) {
                    if (percobaan < 2) {
                        continue;
                    }
                    throw new IOException("Backup dibatalkan: " + galatSnap
                            + " - coba lagi sebentar.");
                }
                String galatSnap2 = snapshotSampingKonsisten(ctx,
                        new File(dataDir), snapDir);
                if (galatSnap2 != null) {
                    // Audit 3421: penolakan deterministik tak
                    // diulang di percobaan kedua backupNowIsi -
                    // snapshotSampingKonsisten sudah kembali
                    // langsung, mengulang di sini hanya menambah
                    // satu percobaan sia-sia (total dulu 6x).
                    if (percobaan < 2
                            && !galatSnapshotDeterministik(galatSnap2)) {
                        continue;
                    }
                    throw new IOException("Backup dibatalkan: " + galatSnap2
                            + " - coba lagi sebentar.");
                }
                zip = createBackupZip(ctx, dataDir, snapDir, true, configJson(sp),
                        terenkripsi,

                        cacheDir);

                String galat = verifikasiZip(zip);
                if (galat != null) {
                    if (percobaan < 2) {
                        continue;
                    }
                    zip.delete();
                    throw new IOException("Backup gagal verifikasi: " + galat);
                }
                break;
            }
        } finally {
            hapusPohon(snapDir);
        }
        if (zip == null || !zip.exists()) {
            throw new IOException("Backup gagal dibuat.");
        }

        File upload = zip;
        if (pass != null && !pass.trim().isEmpty()) {
            File backupDir = new File(dataDir, "backups");
            File enc = new File(backupDir,
                    namaBackupUnik(zip.getName() + ".enc", namaFileDi(backupDir)));

            File tmpDec = berkasPlainSementara(cacheDir, "roundtrip", ".zip");
            sapuTmpPlainBasi(cacheDir, tmpDec.getName());
            boolean sah = false;
            try {
                encryptFile(zip, enc, pass.trim());

                decryptFile(enc, tmpDec, pass.trim());
                String galat2 = verifikasiZip(tmpDec);
                if (galat2 != null) {
                    throw new IOException("Backup gagal verifikasi setelah enkripsi: "
                            + galat2);
                }
                sah = true;
            } finally {

                zip.delete();
                tmpDec.delete();
                if (!sah) {

                    enc.delete();
                }
            }
            upload = enc;

            cleanupOldBackups(backupDir, enc);
        }
        java.util.List<String> tujuan = daftarChatTujuan(chat);

        String respTerakhir = null;
        String fileIdBatch = "";
        String fileIdDikenal = null;
        java.util.List<String> gagalChat = new java.util.ArrayList<>();
        for (int ci = 0; ci < tujuan.size(); ci++) {
            try {
                String resp = null;
                if (fileIdDikenal != null) {
                    // Audit 793: chat lanjutan cukup dikirim by file_id —
                    // berkas yang sama tak perlu diunggah ulang byte-per-byte.
                    // Gagal by-id jatuh kembali ke unggahan penuh di bawah.
                    try {
                        resp = kirimDokumenById(ctx, token, tujuan.get(ci),
                                fileIdDikenal);
                    } catch (Exception eById) {
                        // Audit 795: kegagalan jalur cepat jangan ditelan
                        // diam-diam — catat agar penyebabnya terlihat di log
                        // (hasil akhir tetap unggahan penuh di bawah).
                        // Audit 1018: ID chat adalah rahasia menurut
                        // penyamaran aplikasi sendiri — jangan catat
                        // mentah; pesan galat lewat redaksi seperti
                        // situs log Telegram lain.
                        ServerService.catatLog("[tg] Kirim by-id gagal ke "
                                + "tujuan ke-" + (ci + 1) + " ("
                                + redaksiDetailGalat(eById.getMessage())
                                + ") - coba unggah penuh.");
                        resp = null;
                    }
                }
                if (resp == null) {
                    resp = uploadTelegram(ctx, token, tujuan.get(ci), upload);
                    fileIdDikenal = fileIdBerikutnya(fileIdDikenal, resp);
                }
                respTerakhir = resp;
                // Audit 1700: kumpulkan file_id terkonfirmasi
                // batch ini dari chat mana pun, bukan hanya
                // chat terakhir.
                fileIdBatch = fileIdBerikutnya(fileIdBatch, resp);
            } catch (Exception e) {
                String pesan = e.getMessage();
                // Audit 1029: entri gagal dirangkai TANPA ID chat
                // mentah dan TANPA pesan mentah (pola 1018) — pesan
                // gabungan ini berakhir di pengecualian yang dicatat
                // apa adanya oleh pemanggil.
                gagalChat.add("tujuan ke-" + (ci + 1) + ": "
                        + redaksiDetailGalat(
                                pesan == null ? e.toString() : pesan));
            }
        }
        if (respTerakhir == null) {
            throw new IOException("Backup gagal ke semua chat ("
                    + gagalChat.size() + "/" + tujuan.size() + "): "
                    + gabungGagalChat(gagalChat));
        }
        // Audit 1700: penanda memakai file_id terkonfirmasi
        // terakhir batch ini (fileIdBatch); val respTerakhir
        // saja membuang konfirmasi chat sebelumnya bila chat
        // terakhir berakhir ragu.
        String fileId = fileIdBatch;
        String peringatanChat = gagalChat.isEmpty() ? ""
                : " (sebagian chat gagal: " + gabungGagalChat(gagalChat)
                        + " - dicoba lagi otomatis backup berikutnya)";

        // Audit 1465: file/nama/waktu backup terakhir ditulis
        // hanya bila SEMUA chat berhasil, agar info restore dan
        // unduh-backup-terakhir selalu menunjuk satu batch yang
        // sama (dulu nama bisa baru sementara tanggal lama).
        // Stempel harian memang sengaja tak dimajukan pada
        // kegagalan sebagian agar backup berikutnya mengulang.
        SharedPreferences.Editor edLast = sp.edit();
        if (gagalChat.isEmpty()) {
            edLast.remove(KEY_BACKUP_TERTUNDA);
            edLast.remove(KEY_TUNDA_JAM_HITUNG);
            // Audit 1680: chat terakhir bisa terkonfirmasi RAGU
            // (Audit 1663/1681 mengembalikan "" = dianggap
            // terkirim) sehingga fileId batch ini kosong/tak
            // diketahui. Menulis penanda kosong akan memutus
            // unduh/restore backup terakhir padahal backupnya
            // terkirim — penanda lama dipertahankan utuh.
            if (fileId != null && !fileId.isEmpty()) {
                edLast.putString(KEY_TG_LAST_FILE, fileId)
                        .putString(KEY_TG_LAST_NAME, upload.getName())
                        .putString(KEY_TG_LAST_BOT_ID,
                                TgBot.idBotDariToken(token))
                        .putLong(KEY_TG_LAST, System.currentTimeMillis());
            } else {
                ServerService.catatLog("[tg] Penanda backup terakhir"
                        + " dipertahankan: file_id batch ini tidak"
                        + " terkonfirmasi (respons ambigu).");
            }
        }
        edLast.apply();
        if (!gagalChat.isEmpty()) {
            ServerService.catatLog("[tg] Backup belum tuntas ("
                    + gagalChat.size() + "/" + tujuan.size()
                    + " chat gagal); stempel harian tidak dimajukan agar"
                    + " backup berikutnya mengulang.");
        }
        // Audit 3138: terenkripsi selalu true di sini
        // (dilempar di atas bila false) - peringatan
        // TANPA-enkripsi tak pernah terisi.
        String peringatan = "";

        String batas = upload.length() > BATAS_UNDUH_TELEGRAM
                ? " (CATATAN: >20 MB sehingga tak bisa direstore via bot"
                        + " - unduh manual dari chat bila perlu restore)"
                : "";
        // Audit 2787: file_id kosong berarti tak ada satu pun
        // chat yang mengonfirmasi unggahan (respons ambigu) -
        // jangan klaim sukses penuh: penanda restore masih
        // menunjuk backup sebelumnya (Audit 1680).
        if (fileId == null || fileId.isEmpty()) {
            return "Backup terkirim ke Telegram, TAPI belum terkonfirmasi ("
                    + upload.getName() + ", " + upload.length() + " bytes ke "
                    + (tujuan.size() - gagalChat.size()) + "/" + tujuan.size()
                    + " chat): respons Telegram tidak terbaca, jadi penanda"
                    + " restore masih menunjuk backup sebelumnya. Kirim /backup"
                    + " lagi untuk memastikan." + peringatanChat + peringatan
                    + batas;
        }
        return "Backup terkirim ke Telegram \u2713 (" + upload.getName() + ", "
                + upload.length() + " bytes ke " + (tujuan.size() - gagalChat.size())
                + "/" + tujuan.size() + " chat)" + peringatanChat + peringatan + batas;
    }

    static String gabungGagalChat(java.util.List<String> gagal) {
        if (gagal == null || gagal.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < gagal.size(); i++) {
            if (i > 0) {
                sb.append("; ");
            }
            String s = gagal.get(i);
            sb.append(s == null ? "" : s);
        }
        return sb.toString();
    }

    static HttpURLConnection bukaPostTelegram(Context ctx, String url, byte[] body,
            String contentType, int connectMs, int readMs) throws Exception {

        final java.net.URL tujuan;
        try {
            tujuan = new java.net.URL(url);
            String host = tujuan.getHost();
            if (!Util.hostTelegramAman(host)) {
                throw new java.io.IOException("Host Telegram tidak aman: " + host);
            }
        } catch (java.io.IOException e) {
            throw e;
        } catch (Exception e) {
            throw new java.io.IOException("URL Telegram tidak valid.");
        }
        HttpURLConnection c = (HttpURLConnection) tujuan.openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Content-Type", contentType);
        c.setRequestProperty("Content-Length", String.valueOf(body.length));
        HttpsCompat.apply(c, ctx);
        return c;
    }

    static void tolakRedirectTelegram(HttpURLConnection c) throws java.io.IOException {
        int kode = c.getResponseCode();
        if (kode == 301 || kode == 302 || kode == 303 || kode == 307 || kode == 308) {
            String lok = c.getHeaderField("Location");
            throw new java.io.IOException("Redirect Telegram ditolak: " + lok);
        }
    }

    static HttpURLConnection bukaFileTelegram(Context ctx, String url,
            int connectMs, int readMs) throws Exception {
        String kini = url;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = (HttpURLConnection) new java.net.URL(kini).openConnection();

            boolean serah = false;
            try {
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                c.setInstanceFollowRedirects(false);
                HttpsCompat.apply(c, ctx);
                int kode = c.getResponseCode();
                if (kode == 301 || kode == 302 || kode == 303 || kode == 307 || kode == 308) {
                    String lok = c.getHeaderField("Location");
                    if (lok == null || lok.isEmpty()
                            || !Util.bolehIkutiRedirectTelegram(kini, lok)) {
                        throw new java.io.IOException("Redirect Telegram tidak aman: " + lok);
                    }
                    String berikut = Util.sambungRedirect(kini, lok);
                    if (berikut == null || berikut.equals(kini)) {
                        throw new java.io.IOException("Redirect Telegram tidak aman (downgrade?): " + lok);
                    }
                    kini = berikut;
                    continue;
                }
                serah = true;
                return c;
            } finally {
                if (!serah) {
                    try {
                        c.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        throw new java.io.IOException("Terlalu banyak redirect Telegram.");
    }

    private static final ExecutorService TG_PENTING_EXEC =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L,
                    java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(20),
                    pabrikPesan("vw-tgmsg-penting"),
                    tolakPesan("Pesan penting gugur, antrean penuh.",
                            "Antrean pesan penting penuh, pesan tertua dibuang.",
                            "[tg] Antrean pesan penting penuh, pesan tertua dibuang."));

    public static void sendMessage(Context ctx, String text) {
        kirimPesan(ctx, text, null);
    }

    public static void sendPenting(Context ctx, String text) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Exception e) {
            return;
        }
        final String msg = text == null ? "" : text;
        try {
            TG_PENTING_EXEC.execute(new TugasPesan(
                    () -> kirimSinkron(app, msg, null), labelPesan(msg)));
        } catch (Exception ignored) {
        }
    }

    public static boolean sendMessageKe(Context ctx, String chatId, String text) {
        return kirimPesanKe(ctx, chatId, text, null, false);
    }

    public static boolean sendPentingKe(Context ctx, String chatId, String text) {
        return kirimPesanKe(ctx, chatId, text, null, true);
    }

    public static boolean sendMessageKbKe(Context ctx, String chatId, String text, String markupJson) {
        return kirimPesanInteraktifKe(ctx, chatId, text, markupJson);
    }

    public static boolean sendInteraktifKe(Context ctx, String chatId, String text) {
        return kirimPesanInteraktifKe(ctx, chatId, text, null);
    }


    static boolean konfigTgMasihSama(String tokenAwal, String chatAwal,
            String tokenKini, String chatKini) {
        String tA = Util.amanTrim(tokenAwal);
        String cA = Util.amanTrim(chatAwal);
        return !tA.isEmpty() && tA.equals(Util.amanTrim(tokenKini))
                && cA.equals(Util.amanTrim(chatKini));
    }

    private static String[] potretKonfigTg(Context app) {
        try {
            SharedPreferences sp = app.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            return new String[]{
                    Util.amanTrim(amanString(sp, KEY_TG_TOKEN, "")),
                    Util.amanTrim(amanString(sp, KEY_TG_CHAT, ""))};
        } catch (Exception e) {
            return new String[]{"", ""};
        }
    }

    private static boolean konfigTgMasihSama(Context app, String[] potret) {
        if (potret == null || potret.length < 2) {
            return false;
        }
        String[] kini = potretKonfigTg(app);
        return konfigTgMasihSama(potret[0], potret[1], kini[0], kini[1]);
    }

    private static boolean kirimPesanInteraktifKe(Context ctx, String chatId,
                                     String text, String markupJson) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Exception e) {
            return false;
        }
        final String id = Util.amanTrim(chatId);
        if (app == null || id.isEmpty()) {
            return false;
        }
        final String msg = text == null ? "" : text;
        final String markup = markupJson;
        final String[] potret = potretKonfigTg(app);
        try {
            TG_INTERAKTIF_EXEC.execute(new TugasPesan(
                    () -> kirimSinkronKe(app, id, msg, markup, potret),
                    labelPesan(msg)));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean kirimPesanKe(Context ctx, String chatId, String text,
                                     String markupJson, boolean penting) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Exception e) {
            return false;
        }
        final String id = Util.amanTrim(chatId);
        if (app == null || id.isEmpty()) {
            return false;
        }
        final String msg = text == null ? "" : text;
        final String markup = markupJson;
        final String[] potret = potretKonfigTg(app);
        try {
            if (penting) {
                TG_PENTING_EXEC.execute(new TugasPesan(
                        () -> kirimSinkronKe(app, id, msg, null, potret),
                        labelPesan(msg)));
            } else {
                TG_MSG_EXEC.execute(new TugasPesan(
                        () -> kirimSinkronKe(app, id, msg, markup, potret),
                        labelPesan(msg)));
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    // Audit 1647: hasil ubah pesan bertiga — fallback kirim
    // baru hanya sah bila kegagalannya PASTI (server menjawab
    // menolak, atau teks memang tak bisa diedit); kegagalan
    // RAGU (respons hilang di tengah jalan) bisa berarti edit
    // sebenarnya berhasil diterapkan, jadi mengirim ulang
    // hanya akan menggandakan pesan di chat.
    static final int UBAH_BERHASIL = 1;
    static final int UBAH_GAGAL_PASTI = 0;
    static final int UBAH_GAGAL_RAGU = -1;

    static boolean editPerluFallbackKirim(int hasilUbah) {
        return hasilUbah == UBAH_GAGAL_PASTI;
    }

    public static boolean editMessageKb(Context ctx, long chatId, int messageId,
                                     String text, String markupJson) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Exception e) {
            return false;
        }
        if (app == null || chatId == 0 || messageId == 0) {
            return false;
        }
        final String msg = text == null ? "" : text;
        final String markup = markupJson;
        final String[] potret = potretKonfigTg(app);
        try {
            TG_INTERAKTIF_EXEC.execute(new TugasPesan(() -> {
                if (editPerluFallbackKirim(
                        ubahSinkron(app, chatId, messageId, msg, markup,
                                potret))) {

                    kirimSinkronKe(app, String.valueOf(chatId), msg, markup,
                            potret);
                }
            }, labelPesan(msg)));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void kirimPesan(Context ctx, String text, String markupJson) {
        final Context app;
        try {
            app = ctx.getApplicationContext();
        } catch (Exception e) {
            return;
        }
        final String msg = text == null ? "" : text;
        final String markup = markupJson;
        try {
            if (markup == null && pesanPenting(msg)) {
                TG_PENTING_EXEC.execute(new TugasPesan(
                    () -> kirimSinkron(app, msg, null), labelPesan(msg)));
            } else {
                TG_MSG_EXEC.execute(new TugasPesan(
                    () -> kirimSinkron(app, msg, markup), labelPesan(msg)));
            }
        } catch (Exception ignored) {
        }
    }

    static boolean pesanPenting(String msg) {
        if (msg == null || msg.isEmpty()) {
            return false;
        }

        return Util.mengandungAbaikanHuruf(msg, "gagal")
                || Util.mengandungAbaikanHuruf(msg, "terkunci")
                || Util.mengandungAbaikanHuruf(msg, "berhenti")
                || Util.mengandungAbaikanHuruf(msg, "crash")
                || Util.mengandungAbaikanHuruf(msg, "restore")
                || Util.mengandungAbaikanHuruf(msg, "korup")
                || Util.mengandungAbaikanHuruf(msg, "darurat");
    }

    static final int BATAS_PESAN_TELEGRAM = 4000;

    static java.util.List<String> pecahPesan(String msg, int batas) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String s = msg == null ? "" : msg;
        if (batas <= 0) {
            batas = BATAS_PESAN_TELEGRAM;
        }
        int i = 0;
        while (i < s.length()) {
            int akhir = Math.min(i + batas, s.length());
            if (akhir < s.length() && Character.isHighSurrogate(s.charAt(akhir - 1))
                    && Character.isLowSurrogate(s.charAt(akhir))) {
                akhir--;
            }

            if (akhir - i > 1) {
                int minNl = i + batas / 2;
                for (int k = akhir - 1; k > minNl; k--) {
                    if (s.charAt(k) == '\n') {
                        akhir = k + 1;
                        break;
                    }
                }
            }

            int tumbuh = 0;
            while (akhir < s.length() && tumbuh < 16 && ekorGrapheme(s.charAt(akhir))) {
                akhir++;
                tumbuh++;
            }

            if (akhir <= i) {
                akhir = Math.min(i + batas, s.length());
            }
            out.add(s.substring(i, akhir));
            i = akhir;
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out;
    }

    static String bangunParamPesan(String chatEnk, String teksEnk, String mkEnk) {
        String c = chatEnk == null ? "" : chatEnk;
        String t = teksEnk == null ? "" : teksEnk;
        StringBuilder b = new StringBuilder(8 + c.length()
                + 6 + t.length() + (mkEnk == null ? 0 : 14 + mkEnk.length()));
        b.append("chat_id=").append(c).append("&text=").append(t);
        if (mkEnk != null) {
            b.append("&reply_markup=").append(mkEnk);
        }
        return b.toString();
    }

    static String bangunParamEdit(String chatEnk, String pesanEnk, String teksEnk, String mkEnk) {
        String c = chatEnk == null ? "" : chatEnk;
        String p = pesanEnk == null ? "" : pesanEnk;
        String t = teksEnk == null ? "" : teksEnk;
        StringBuilder b = new StringBuilder(18 + c.length() + p.length()
                + 6 + t.length() + (mkEnk == null ? 0 : 14 + mkEnk.length()));
        b.append("chat_id=").append(c).append("&message_id=").append(p)
                .append("&text=").append(t);
        if (mkEnk != null) {
            b.append("&reply_markup=").append(mkEnk);
        }
        return b.toString();
    }

    static boolean ekorGrapheme(char c) {
        if (c == '\u200D' || c == '\uFE0E' || c == '\uFE0F') {
            return true;
        }
        int t = Character.getType(c);
        return t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK
                || t == Character.COMBINING_SPACING_MARK;
    }

    static java.util.List<String> daftarChatTujuan(String chatConfig) {
        return Util.pecahDaftarChat(chatConfig);
    }

    static boolean semuaChatAman(String chatConfig) {
        java.util.List<String> daftar = Util.pecahDaftarChat(chatConfig);
        if (daftar.isEmpty() || daftar.size() > Util.MAKS_CHAT_TUJUAN) {
            return false;
        }
        for (int i = 0; i < daftar.size(); i++) {
            if (!chatIdAman(daftar.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static void kirimSinkron(Context app, String msg, String markup) {
        try {
            SharedPreferences sp = app.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
            String chat = Util.amanTrim(amanString(sp, KEY_TG_CHAT, ""));
            java.util.List<String> tujuan = daftarChatTujuan(chat);
            if (token.isEmpty() || tujuan.isEmpty()) {
                return;
            }

            if (tujuan.size() > Util.MAKS_CHAT_TUJUAN) {
                logTgFailure("kirim pesan", -1, "daftar chat melebihi batas");
                return;
            }
            kirimKeDaftar(app, token, tujuan, msg, markup,
                    new String[]{token, chat});
        } catch (Exception e) {
            logTgFailure("kirim pesan", -1, String.valueOf(e.getMessage()));
        }
    }

    private static void kirimSinkronKe(Context app, String chatId, String msg,
            String markup, String[] potret) {
        try {
            if (!konfigTgMasihSama(app, potret)) {
                logTgFailure("kirim balasan", -1,
                        "konfig Telegram berubah selagi antre");
                return;
            }
            java.util.List<String> satu = tujuanBalasan(chatId);
            if (satu == null) {
                logTgFailure("kirim balasan", -1, "chat tujuan tak valid");
                return;
            }
            SharedPreferences sp = app.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
            if (token.isEmpty()) {
                return;
            }
            kirimKeDaftar(app, token, satu, msg, markup, potret);
        } catch (Exception e) {
            logTgFailure("kirim balasan", -1, String.valueOf(e.getMessage()));
        }
    }

    static java.util.List<String> tujuanBalasan(String chatId) {
        String id = Util.amanTrim(chatId);
        if (!chatIdAman(id)) {
            return null;
        }
        java.util.List<String> satu = new java.util.ArrayList<String>(1);
        satu.add(id);
        return satu;
    }

    private static void kirimKeDaftar(Context app, String token,
                                      java.util.List<String> tujuan, String msg,
                                      String markup, String[] potret)
            throws Exception {

        java.util.List<String> bagian = pecahPesan(msg, BATAS_PESAN_TELEGRAM);

        java.util.List<String> enkChat = new java.util.ArrayList<String>(tujuan.size());
        for (int ci = 0; ci < tujuan.size(); ci++) {
            enkChat.add(URLEncoder.encode(tujuan.get(ci), "UTF-8"));
        }
        java.util.List<String> enkBagian = new java.util.ArrayList<String>(bagian.size());
        for (int bi = 0; bi < bagian.size(); bi++) {
            enkBagian.add(URLEncoder.encode(bagian.get(bi), "UTF-8"));
        }
        String enkMk = (markup == null || markup.isEmpty()) ? null
                : URLEncoder.encode(markup, "UTF-8");
        for (int ci = 0; ci < tujuan.size(); ci++) {
            String chatEnk = enkChat.get(ci);
            for (int bi = 0; bi < bagian.size(); bi++) {
                String mk = (bi == bagian.size() - 1) ? enkMk : null;

                String param = bangunParamPesan(chatEnk, enkBagian.get(bi), mk);
                byte[] body = param.getBytes(StandardCharsets.UTF_8);

                try {
                    kirimSatuPesan(app, token, body, bi, bagian.size(), potret);
                } catch (Exception e) {
                    logTgFailure("kirim pesan " + (bi + 1) + "/" + bagian.size(),
                            -1, String.valueOf(e.getMessage()));
                }
            }
        }
    }

    private static void kirimSatuPesan(Context app, String token, byte[] body,
                                       int bi, int total, String[] potret)
            throws Exception {
        for (int percobaan = 0; percobaan < 2; percobaan++) {
            if (!konfigTgMasihSama(app, potret)) {
                return;
            }
            HttpURLConnection conn = null;
            try {
                conn = bukaPostTelegram(app, TG_API + token + "/sendMessage", body,
                        "application/x-www-form-urlencoded", 15000, 30000);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
                tolakRedirectTelegram(conn);
                int code = conn.getResponseCode();
                String balasan = bacaResponsTelegram(conn, code);
                if (code == 429 && percobaan == 0) {
                    tungguLimitTelegram("Kena limit Telegram", balasan);
                    continue;
                }
                // Audit 2808: 5xx Telegram dulu langsung
                // menyerah sesudah di-log - konfirmasi
                // perintah (mis. /stop) hilang diam-diam.
                // Tunggu sebentar lalu ulang sekali.
                if (code >= 500 && percobaan == 0) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }

                if (code != 200 || !TgBot.responsOk(balasan)) {
                    logTgFailure("kirim pesan " + (bi + 1) + "/" + total,
                            code, balasan);
                }
                return;
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }

    static long jedaRetryAfterMs(String body) {
        if (body == null) {
            return 1000L;
        }
        int i = body.indexOf("\"retry_after\"");
        if (i < 0) {
            return 1000L;
        }
        int j = i + 13;
        while (j < body.length() && (body.charAt(j) < '0' || body.charAt(j) > '9')) {
            j++;
        }
        int awal = j;
        while (j < body.length() && body.charAt(j) >= '0' && body.charAt(j) <= '9') {
            j++;
        }
        if (j <= awal) {
            return 1000L;
        }
        long detik;
        try {
            detik = Long.parseLong(body.substring(awal, j));
        } catch (Exception e) {
            return 1000L;
        }
        long ms = detik * 1000L;
        if (ms < 1000L) {
            return 1000L;
        }
        // Audit 2876: batas atas 5 detik membuat
        // percobaan kedua hampir pasti kena 429 lagi
        // bila Telegram meminta jeda lebih lama - kini
        // 60 detik (tidur di thread latar, bukan UI).
        return Math.min(ms, 60_000L);
    }

    private static int ubahSinkron(Context app, long chatId, int messageId,
                                       String msg, String markup,
                                       String[] potret) {
        return ubahSinkronDenganUlang(app, chatId, messageId, msg, markup,
                false, potret);
    }

    private static int ubahSinkronDenganUlang(Context app, long chatId, int messageId,
                                       String msg, String markup, boolean ulang429,
                                       String[] potret) {
        HttpURLConnection conn = null;
        try {
            if (!konfigTgMasihSama(app, potret)) {
                return UBAH_BERHASIL;
            }
            SharedPreferences sp = app.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
            if (token.isEmpty()) {
                return UBAH_BERHASIL;
            }
            java.util.List<String> bagian = pecahPesan(msg, BATAS_PESAN_TELEGRAM);
            if (bagian.size() != 1) {
                return UBAH_GAGAL_PASTI;
            }
            String chatEnk = URLEncoder.encode(String.valueOf(chatId), "UTF-8");
            String teksEnk = URLEncoder.encode(bagian.get(0), "UTF-8");
            String mkEnk = (markup == null || markup.isEmpty()) ? null
                    : URLEncoder.encode(markup, "UTF-8");
            String param = bangunParamEdit(chatEnk, String.valueOf(messageId),
                    teksEnk, mkEnk);
            byte[] body = param.getBytes(StandardCharsets.UTF_8);
            conn = bukaPostTelegram(app, TG_API + token + "/editMessageText", body,
                    "application/x-www-form-urlencoded", 15000, 30000);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }
            tolakRedirectTelegram(conn);
            int code = conn.getResponseCode();
            String balasan = bacaResponsTelegram(conn, code);
            if (code == 200 && TgBot.responsOk(balasan)) {
                return UBAH_BERHASIL;
            }
            if (code == 400
                    && Util.mengandungAbaikanHuruf(balasan, "message is not modified")) {
                return UBAH_BERHASIL;
            }
            if (code == 429 && !ulang429) {
                try {
                    Thread.sleep(jedaRetryAfterMs(balasan));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    // Server sudah menjawab 429: edit pasti
                    // tidak diterapkan.
                    return UBAH_GAGAL_PASTI;
                }
                return ubahSinkronDenganUlang(app, chatId, messageId, msg, markup,
                        true, potret);
            }
            if (code == 200) {
                // Audit 1655: server menjawab 200 = permintaan
                // diproses; badan yang tak terkonfirmasi (aliran
                // putus di tengah baca menjadi "" di
                // bacaResponsBatas) tidak membuktikan penolakan —
                // ragu, jangan fallback kirim baru.
                return UBAH_GAGAL_RAGU;
            }
            // Server menjawab dengan kode galat: edit pasti
            // tidak diterapkan, fallback kirim baru aman.
            logTgFailure("ubah pesan", code, balasan);
            return UBAH_GAGAL_PASTI;
        } catch (Exception e) {
            // Audit 1647: tanpa respons, edit bisa saja sudah
            // diterapkan server — jangan vonis gagal pasti.
            logTgFailure("ubah pesan", -1, String.valueOf(e.getMessage()));
            return UBAH_GAGAL_RAGU;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Checkpoint hanya wajib bila DB live memang berkas SQLite yang
     *  bisa dibuka. DB hilang atau korup sampai tak lolos isSqliteFile
     *  tak punya WAL yang bisa diselamatkan (pemulihan WAL butuh berkas
     *  utama yang terbuka), jadi gerbang checkpoint tak boleh memblokir
     *  restore untuknya — restore justru alat pemulih DB korup
     *  (Audit 587). */
    static boolean checkpointWajib(File dbFile) {
        return isSqliteFile(dbFile);
    }

    static boolean checkpointWal(File dbFile) {
        SQLiteDatabase db = null;
        boolean selesai = false;
        try {

            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READWRITE);
            android.database.Cursor c = null;
            try {
                c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null);
                if (c != null && c.moveToFirst()) {

                    selesai = c.getInt(0) == 0;
                }
            } finally {
                if (c != null) {
                    try {
                        c.close();
                    } catch (Exception ignored2) {
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (db != null && db.isOpen()) {
                try {
                    db.close();
                } catch (Exception ignored) {
                }
            }
        }
        return selesai;
    }

    static final String[] BERKAS_DB = {"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm"};

    static boolean salinBerkasDb(File dataFolder, File tujuan) {
        if (dataFolder == null || tujuan == null) {
            return false;
        }
        if (!tujuan.isDirectory() && !tujuan.mkdirs()) {
            return false;
        }
        try {
            for (String nama : BERKAS_DB) {
                File asal = new File(dataFolder, nama);
                if (!asal.isFile()) {
                    continue;
                }
                copyFile(asal, new File(tujuan, nama));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean salinBerkasStabil(File asal, File tujuanFile) {
        if (asal == null || tujuanFile == null || !asal.isFile()) {
            return false;
        }
        long m0 = asal.lastModified();
        long u0 = asal.length();
        try {
            File induk = tujuanFile.getParentFile();
            if (induk != null && !induk.isDirectory() && !induk.mkdirs()) {
                return false;
            }
            copyFile(asal, tujuanFile);
        } catch (Exception e) {
            return false;
        }
        return asal.isFile() && asal.lastModified() == m0
                && asal.length() == u0 && tujuanFile.length() == u0;
    }

    // Audit 3390: akar sendiri symlink ke luar induk membuat penjaga
    // kanonik berbasis akar lolos untuk seluruh sub-pohon luar (kelas
    // #3265/#3272) - kanon akar WAJIB berada di bawah kanon induknya,
    // cermin penjaga Audit 3265 di pulihkanBakPohon. Symlink ke
    // direktori DI DALAM induk tetap diizinkan (Audit 1540).
    static boolean akarDiBawahInduk(File akar, String kanonAkar) {
        if (akar == null || kanonAkar == null) {
            return false;
        }
        try {
            File induk = akar.getParentFile();
            if (induk == null) {
                return false;
            }
            String kanonInduk = induk.getCanonicalPath();
            if (!kanonInduk.endsWith(File.separator)) {
                kanonInduk += File.separator;
            }
            return kanonAkar.startsWith(kanonInduk);
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3421: salinFolderStabil dulu mengembalikan false polos
    // untuk SEMUA sebab - penolakan symlink-akar (deterministik)
    // tak bisa dibedakan dari berkas yang berubah saat disalin,
    // sehingga salinSampingSekali memetakan keduanya jadi
    // "berubah saat disalin" dan snapshot mengulang 6x sia-sia.
    // Alasan kini dikembalikan eksplisit: null = sukses, "symlink"
    // = akar symlink ke luar induk (ditolak), "berubah" = berkas
    // berubah saat disalin atau galat lain. Bukan-direktori masih
    // sukses di sini (perilaku lama) - dibedakan di Audit 3422.
    // Audit 3422: kalimat terakhir blok di atas kini kedaluwarsa -
    // "tidak ada" (belum ada lampiran - OK) kini dibedakan dari
    // "ada tapi bukan direktori" (berkas biasa yang ditanam /
    // anomali filesystem - gagal). Dulu keduanya mengembalikan
    // sukses tanpa menyalin apa pun, sehingga backup "berhasil"
    // berisi nol lampiran dan ketahuan baru saat restore -
    // alasan "bukan-direktori" ditambahkan ke daftar di atas
    // (null / "symlink" / "berubah").
    static String salinFolderStabilAlasan(File asal, File tujuan) {
        if (asal == null || !asal.exists()) {
            return null;
        }
        if (!asal.isDirectory()) {
            return "bukan-direktori";
        }
        try {
            String basis = asal.getCanonicalPath();
            if (!akarDiBawahInduk(asal, basis)) {
                return "symlink";
            }
            java.util.List<File> berkas = new java.util.ArrayList<>();
            java.util.List<File> direktori =
                    new java.util.ArrayList<>();
            kumpulkanIsiZip(asal, berkas, direktori);
            // Audit 3746: folder (termasuk kosong) ikut
            // snapshot dan nama relatif leksikal - dulu hanya
            // berkas yang disalin dengan nama kanonik, jadi
            // folder lampiran kosong hilang dan berkas lewat
            // alias symlink internal tercatat nama lokasi
            // nyatanya, nama alias hilang diam-diam.
            if (!tujuan.mkdirs() && !tujuan.isDirectory()) {
                return "berubah";
            }
            for (File d : direktori) {
                String kanonDir = d.getCanonicalPath();
                if (!kanonDir.equals(basis)
                        && !kanonDir.startsWith(
                                basis + File.separator)) {
                    return "symlink-berkas";
                }
                String relDir = relLeksikal(asal, d);
                if (relDir == null) {
                    return "berubah";
                }
                File tujuanDir = new File(tujuan, relDir);
                if (!tujuanDir.mkdirs()
                        && !tujuanDir.isDirectory()) {
                    return "berubah";
                }
            }
            for (File f : berkas) {
                String kanon = f.getCanonicalPath();
                if (!kanon.startsWith(basis + File.separator)) {
                    // Audit 3601: symlink berkas keluar akar
                    // tak lagi dilewati diam-diam.
                    return "symlink-berkas";
                }
                String rel = relLeksikal(asal, f);
                if (rel == null) {
                    return "berubah";
                }
                if (!salinBerkasStabil(f, new File(tujuan, rel))) {
                    return "berubah";
                }
            }
            return null;
        } catch (Exception e) {
            return "berubah";
        }
    }

    static boolean salinFolderStabil(File asal, File tujuan) {
        return salinFolderStabilAlasan(asal, tujuan) == null;
    }

    // Audit 3421: penolakan deterministik (symlink-akar ke luar
    // folder data) tak boleh diulang - percobaan ulang hanya
    // menyembuhkan perubahan saat salin yang sesaat, sementara
    // symlink yang ditanam gagal selamanya dengan pesan yang sama.
    // Audit 3422: "bukan direktori" juga deterministik.
    static boolean galatSnapshotDeterministik(String galat) {
        return galat != null
                && ((galat.contains("symlink")
                                && galat.contains("luar folder data"))
                        || galat.contains("bukan direktori"));
    }

    static String snapshotSampingKonsisten(Context ctx, File dataFolder,
                                           File tujuan) {
        File tlsSrc = tlsAktifUntukBackup(ctx, dataFolder);
        String galat = "salinan samping tidak stabil";
        for (int coba = 1; coba <= 3; coba++) {
            galat = salinSampingSekali(tlsSrc, dataFolder, tujuan);
            if (galat == null) {
                return null;
            }
            // Audit 3421: penolakan deterministik langsung kembali -
            // tanpa sapu-ulang, tanpa jeda 400 ms, tanpa coba lagi.
            if (galatSnapshotDeterministik(galat)) {
                return galat;
            }
            hapusPohon(new File(tujuan, "tls"));
            hapusPohon(new File(tujuan, "attachments"));
            hapusPohon(new File(tujuan, "sends"));
            try {
                new File(tujuan, "rsa_key.pem").delete();
            } catch (Exception ignored) {
            }
            try {
                new File(tujuan, "rsa_key.der").delete();
            } catch (Exception ignored) {
            }
            if (coba < 3) {
                try {
                    Thread.sleep(400);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return galat;
                }
            }
        }
        return galat;
    }

    static String salinSampingSekali(File tlsSrc, File dataFolder,
                                     File tujuan) {
        try {
            String[] namaTls = {"ca.pem", "cert.pem", "ca-key.pem",
                    "key.pem"};
            for (String nama : namaTls) {
                File asal = new File(tlsSrc, nama);
                if (asal.isFile() && !salinBerkasStabil(asal,
                        new File(new File(tujuan, "tls"), nama))) {
                    return "berkas TLS berubah saat disalin";
                }
            }
            String[] namaRsa = {"rsa_key.pem", "rsa_key.der"};
            for (String nama : namaRsa) {
                File asal = new File(dataFolder, nama);
                if (asal.isFile() && !salinBerkasStabil(asal,
                        new File(tujuan, nama))) {
                    return "kunci RSA berubah saat disalin";
                }
            }
            // Audit 3421: alasan symlink-akar dipetakan ke pesan
            // yang menyebut penolakannya, bukan "berubah saat
            // disalin" - dulu SEMUA false dipetakan ke pesan itu,
            // sehingga diagnosis menyesatkan dan tak bisa dibedakan.
            String alasanLampiran = salinFolderStabilAlasan(
                    new File(dataFolder, "attachments"),
                    new File(tujuan, "attachments"));
            if (alasanLampiran != null) {
                if ("symlink".equals(alasanLampiran)) {
                    return "lampiran symlink ke luar folder data";
                }
                if ("symlink-berkas".equals(alasanLampiran)) {
                    return "lampiran symlink berkas ke luar folder data";
                }
                // Audit 3422: berkas biasa bukan direktori -
                // gagal dengan pesan jelas, bukan "berubah".
                if ("bukan-direktori".equals(alasanLampiran)) {
                    return "lampiran bukan direktori";
                }
                return "lampiran berubah saat disalin";
            }
            String alasanKiriman = salinFolderStabilAlasan(
                    new File(dataFolder, "sends"),
                    new File(tujuan, "sends"));
            if (alasanKiriman != null) {
                if ("symlink".equals(alasanKiriman)) {
                    return "kiriman symlink ke luar folder data";
                }
                if ("symlink-berkas".equals(alasanKiriman)) {
                    return "kiriman symlink berkas ke luar folder data";
                }
                // Audit 3422: berkas biasa bukan direktori.
                if ("bukan-direktori".equals(alasanKiriman)) {
                    return "kiriman bukan direktori";
                }
                return "kiriman berubah saat disalin";
            }
            return null;
        } catch (Exception e) {
            return "gagal menyalin berkas samping";
        }
    }

    static String snapshotDbKonsisten(File dataFolder, File tujuan) {
        File db = new File(dataFolder, "db.sqlite3");
        if (!db.isFile()) {
            return "Database belum ada.";
        }
        File wal = new File(dataFolder, "db.sqlite3-wal");
        File shm = new File(dataFolder, "db.sqlite3-shm");
        String galat = "salinan tidak stabil";
        for (int coba = 1; coba <= 3; coba++) {

            checkpointWal(db);
            long mDb = db.lastModified();
            long uDb = db.length();
            long mWal = wal.lastModified();
            long uWal = wal.length();
            long mShm = shm.lastModified();
            long uShm = shm.length();
            if (!salinBerkasDb(dataFolder, tujuan)) {
                galat = "gagal menyalin berkas database";
            } else if (db.lastModified() != mDb || db.length() != uDb
                    || wal.lastModified() != mWal || wal.length() != uWal
                    || shm.lastModified() != mShm || shm.length() != uShm) {

                galat = "database berubah saat disalin (server sedang menulis)";
            } else {
                String rusak = cekIntegritasDbSalinan(new File(tujuan, "db.sqlite3"));
                if (rusak == null) {
                    return null;
                }
                galat = dbSibuk(rusak) ? "database sibuk"
                        : "isi DB korup (" + rusak + ")";
            }
            hapusIsiFolder(tujuan);
            if (coba < 3) {
                try {
                    Thread.sleep(400);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return galat;
                }
            }
        }
        return galat;
    }

    static void sapuSnapshotBasi(File cacheDir) {
        if (cacheDir == null) {
            return;
        }
        File[] isi = cacheDir.listFiles();
        if (isi == null) {
            return;
        }
        for (File f : isi) {
            if (f != null && f.isDirectory() && f.getName().startsWith("vwsnap-")) {
                hapusPohon(f);
            }
        }
    }

    // Audit 2882: varian berpenjaga umur untuk sapuan
    // saat layanan mulai - snapshot yang lebih muda
    // dari ambang bisa sedang dibangun benang backup
    // dari instans layanan sebelumnya di proses yang
    // sama, jangan disentuh.
    static void sapuSnapshotBasiUmur(File cacheDir, long umurMinMs, long kini) {
        if (cacheDir == null) {
            return;
        }
        File[] isi = cacheDir.listFiles();
        if (isi == null) {
            return;
        }
        for (File f : isi) {
            if (f != null && f.isDirectory() && f.getName().startsWith("vwsnap-")
                    && kini - f.lastModified() >= umurMinMs) {
                hapusPohon(f);
            }
        }
    }

    static void hapusIsiFolder(File folder) {
        if (folder == null) {
            return;
        }
        File[] isi = folder.listFiles();
        if (isi == null) {
            return;
        }
        for (File f : isi) {
            hapusPohon(f);
        }
    }

    static void hapusPohon(File f) {
        if (f == null) {
            return;
        }
        if (f.isDirectory()) {
            File[] isi = f.listFiles();
            if (isi != null) {
                for (File anak : isi) {
                    hapusPohon(anak);
                }
            }
        }
        try {
            f.delete();
        } catch (Exception ignored) {
        }
    }

    static String cekIntegritasDb(File dbFile) {
        return cekIntegritasDbMode(dbFile, SQLiteDatabase.OPEN_READONLY);
    }

    static String cekIntegritasDbSalinan(File dbFile) {
        return cekIntegritasDbMode(dbFile, SQLiteDatabase.OPEN_READWRITE);
    }

    private static String cekIntegritasDbMode(File dbFile, int mode) {
        SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, mode);
            c = db.rawQuery("PRAGMA quick_check;", null);
            if (c != null && c.moveToFirst()) {
                String hasil = c.getString(0);
                if (hasil != null && !hasil.equalsIgnoreCase("ok")) {
                    return hasil;
                }
                return null;
            }
            return "quick_check tanpa hasil";
        } catch (Exception e) {
            String m = e.getMessage();
            String rendah = (e.toString() + " " + String.valueOf(m))
                    .toLowerCase(java.util.Locale.US);
            if (rendah.contains("busy") || rendah.contains("locked")) {
                return "SIBUK: " + (m == null || m.isEmpty() ? e.toString() : m);
            }
            return m == null || m.isEmpty() ? e.toString() : m;
        } finally {
            if (c != null) {
                try { c.close(); } catch (Exception ignored) {}
            }
            if (db != null && db.isOpen()) {
                try { db.close(); } catch (Exception ignored) {}
            }
        }
    }

    static boolean skemaVaultwardenCocok(java.util.Set<String> tabel) {
        if (tabel == null) {
            return false;
        }
        String[] inti = {"users", "ciphers", "folders", "devices"};
        for (String t : inti) {
            if (!tabel.contains(t)) {
                return false;
            }
        }
        return true;
    }

    static String cekSkemaDb(File dbFile) {
        SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("SELECT name FROM sqlite_master"
                    + " WHERE type='table'", null);
            java.util.Set<String> tabel = new java.util.HashSet<>();
            if (c != null) {
                while (c.moveToNext()) {
                    String nama = c.getString(0);
                    if (nama != null) {
                        tabel.add(nama.toLowerCase(java.util.Locale.US));
                    }
                }
            }
            return skemaVaultwardenCocok(tabel) ? null
                    : "tabel inti Vaultwarden tidak lengkap";
        } catch (Exception e) {
            String m = e.getMessage();
            return m == null || m.isEmpty() ? e.toString() : m;
        } finally {
            if (c != null) {
                try { c.close(); } catch (Exception ignored) {}
            }
            if (db != null && db.isOpen()) {
                try { db.close(); } catch (Exception ignored) {}
            }
        }
    }

    static boolean dbSibuk(String hasilCek) {
        return hasilCek != null && hasilCek.startsWith("SIBUK:");
    }

    static String cekIntegritasDbUlang(File dbFile) {
        String hasil = cekIntegritasDb(dbFile);
        for (int tunggu = 0; dbSibuk(hasil) && tunggu < 2; tunggu++) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return "SIBUK: cek dihentikan (interrupt)";
            }
            hasil = cekIntegritasDb(dbFile);
        }
        return hasil;
    }

    private static final java.util.regex.Pattern POLA_TOKEN_GALAT =
            java.util.regex.Pattern.compile("[0-9]{5,}:[A-Za-z0-9_-]{10,}");
    private static final java.util.regex.Pattern POLA_URL_GALAT =
            java.util.regex.Pattern.compile("https?://\\S+");
    private static final java.util.regex.Pattern POLA_URL_DB_GALAT =
            java.util.regex.Pattern.compile("(?i)(?:postgres|postgresql|mysql)://\\S+");
    private static final java.util.regex.Pattern POLA_SPASI_GALAT =
            java.util.regex.Pattern.compile("\\s+");

    static String redaksiDetailGalat(String detail) {
        if (detail == null) {
            return "";
        }
        String d = POLA_TOKEN_GALAT.matcher(detail).replaceAll("<token>");

        d = POLA_URL_DB_GALAT.matcher(d).replaceAll("<url>");
        d = POLA_URL_GALAT.matcher(d).replaceAll("<url>");
        d = POLA_SPASI_GALAT.matcher(d).replaceAll(" ").trim();
        if (d.length() > 200) {
            // Audit 3270: jangan belah pasangan surrogate di batas
            // potong (pola pecahPesan) - emoji tepat di karakter
            // ke-200 jadi lone surrogate ("?") bila terbelah.
            int potong = 200;
            if (Character.isHighSurrogate(d.charAt(potong - 1))
                    && Character.isLowSurrogate(d.charAt(potong))) {
                potong--;
            }
            return d.substring(0, potong) + "...";
        }
        return d;
    }

    static void logTgFailure(String aksi, int code, String detail) {
        try {
            String line = "[tg] Gagal " + aksi + " (HTTP " + code + "): "
                    + redaksiDetailGalat(detail);
            ServerService.catatLog(line);
        } catch (Exception ignored) {
        }
    }

    // Audit 1043: synchronized — metode ini dipanggil dari dua
    // pool berbeda (BG_CEK lewat AutoUpdate dan BG_LAMA lewat
    // ServerService) dan rantai baca-stempel → putuskan → tulis →
    // kirimnya harus atomik, kalau tidak dua pemanggil yang
    // bersamaan bisa sama-sama lolos jatuh tempo dan mengirim
    // peringatan ganda.
    public static synchronized void notifyLowStorage(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String dataDir = amanString(sp, ServerService.KEY_DATA_DIR,
                    ServerService.dataDirBawaanSegar());
            if (dataDir == null || dataDir.trim().isEmpty()) {
                dataDir = ServerService.dataDirBawaanSegar();
            }
            long free = freeBytes(ctx, dataDir);
            if (free < 0) {
                return;
            }
            boolean low = free < LOW_STORAGE_BYTES;
            // Audit 1017: pola satu-tembak lama mencatat bendera
            // SEBELUM kirim asinkron — satu kegagalan kirim (jaringan
            // mati sesaat) menghapus peringatan selamanya selama
            // storage terus rendah. Kini peringatan berbasis stempel
            // waktu: diulang paling sering 24 jam sekali selama
            // kondisi rendah menetap, dan stempel dibuang saat pulih.
            long kiniMs = System.currentTimeMillis();
            long warnedMs = amanLong(sp, KEY_TG_LOW_STORAGE_MS, 0);
            if (warnedMs == 0
                    && amanBoolean(sp, KEY_TG_LOW_STORAGE, false)) {
                // Audit 1025: penyemaian warisan WAJIB ditulis balik —
                // tanpa putLong, setiap pemeriksaan menyemai ulang
                // dari nol dan pengulangan 24 jam tak pernah tiba.
                warnedMs = kiniMs; // warisan versi lama: sudah diperingatkan
                sp.edit().putLong(KEY_TG_LOW_STORAGE_MS, kiniMs).apply();
            }
            if (low) {
                if (peringatanStorageJatuhTempo(warnedMs, kiniMs)) {
                    sp.edit().putLong(KEY_TG_LOW_STORAGE_MS, kiniMs)
                            .putBoolean(KEY_TG_LOW_STORAGE, true).apply();
                    sendMessage(ctx, "Peringatan storage: sisa " + humanBytes(free)
                            + " di " + dataDir + ". Segera backup & bersihkan!");
                }
            } else if (warnedMs != 0) {
                sp.edit().remove(KEY_TG_LOW_STORAGE_MS)
                        .putBoolean(KEY_TG_LOW_STORAGE, false).apply();
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 2980: stempel peringatan di masa depan
    // (jam STB dikoreksi mundur) = jatuh tempo - dulu
    // selisih negatifnya menekan peringatan ulang
    // selama bertahun-tahun waktu dinding.
    static boolean peringatanStorageJatuhTempo(long warnedMs, long kiniMs) {
        return warnedMs == 0 || warnedMs > kiniMs
                || kiniMs - warnedMs >= 24L * 60 * 60 * 1000;
    }

    // Audit 3519: cari entri menurut nama ternormalisasi -
    // zip berbungkus folder (backup/db.sqlite3) didukung
    // normalisasiEntriZip/pindai/ekstraksi, jadi verifikasi
    // tak boleh menuntut nama persis di akar.
    static java.util.zip.ZipEntry cariEntriZip(
            java.util.zip.ZipFile zf, String namaNormal) {
        java.util.Enumeration<? extends java.util.zip.ZipEntry> semua =
                zf.entries();
        while (semua.hasMoreElements()) {
            java.util.zip.ZipEntry entri = semua.nextElement();
            if (!entri.isDirectory()
                    && namaNormal.equals(
                            normalisasiEntriZip(entri.getName()))) {
                return entri;
            }
        }
        return null;
    }

    // Audit 3742: kunci cek ganda dilipat - huruf besar/
    // kecil disamakan (filesystem kartu SD FAT/exFAT
    // case-insensitive: attachments/Ab dan attachments/aB
    // adalah berkas yang sama di sana) dan garis miring
    // akhir direktori dibuang (attachments/X/ direktori
    // bertabrakan dengan attachments/X berkas).
    static String kunciEntriZipGanda(String namaNormal) {
        if (namaNormal == null) {
            return null;
        }
        String n = namaNormal;
        while (n.endsWith("/")) {
            n = n.substring(0, n.length() - 1);
        }
        return n.toLowerCase(java.util.Locale.ROOT);
    }

    // Audit 3522: true bila nama ternormalisasi yang
    // diterima restore sudah terlihat sebelumnya.
    static boolean entriZipGanda(java.util.Set<String> terlihat,
            String namaNormal) {
        if (namaNormal == null) {
            return false;
        }
        return !terlihat.add(kunciEntriZipGanda(namaNormal));
    }

    static String verifikasiZip(File zip) {
        if (zip == null || !zip.isFile() || zip.length() == 0) {
            return "file backup kosong/hilang";
        }
        try (ZipFile zf = new ZipFile(zip)) {
            java.util.zip.ZipEntry db = cariEntriZip(zf, "db.sqlite3");
            if (db == null) {
                return "tidak berisi db.sqlite3";
            }
            if (zf.size() > Util.BATAS_JUMLAH_ENTRI) {
                return "terlalu banyak entri zip (" + zf.size() + ")";
            }
            if (db.getSize() == 0) {
                return "db.sqlite3 kosong (0 byte)";
            }
            // Audit 3743: rsa_key kosong di zip ditolak di
            // verifikasi, bukan dipasang menimpa kunci sehat.
            for (String namaRsa : new String[]{"rsa_key.pem",
                    "rsa_key.der"}) {
                java.util.zip.ZipEntry rsa =
                        cariEntriZip(zf, namaRsa);
                if (rsa != null && rsa.getSize() == 0) {
                    return namaRsa + " kosong (0 byte)";
                }
            }

            if (db.getSize() >= 0 && db.getSize() < 512) {
                return "db.sqlite3 terpotong (<512 byte)";
            }

            byte[] head = new byte[512];
            int off = 0;
            try (InputStream in = zf.getInputStream(db)) {
                int n;
                while (off < head.length
                        && (n = in.read(head, off, head.length - off)) != -1) {
                    off += n;
                }
            }
            if (off < 512) {
                return "db.sqlite3 terpotong (<512 byte)";
            }
            byte[] want = MAGIC_SQLITE;
            for (int i = 0; i < want.length; i++) {
                if (head[i] != want[i]) {
                    return "db.sqlite3 bukan database SQLite valid";
                }
            }
            java.util.Enumeration<? extends java.util.zip.ZipEntry> semua =
                    zf.entries();
            java.util.Set<String> namaTerlihat =
                    new java.util.HashSet<>();
            long totalBaca = 0;
            byte[] bufBaca = new byte[64 * 1024];
            while (semua.hasMoreElements()) {
                java.util.zip.ZipEntry entri = semua.nextElement();
                // Audit 3522: entri kunci ganda ditolak -
                // pindai membaca config pertama, ekstraksi
                // memasang DB terakhir, magic hanya memeriksa
                // satu entri; yang diverifikasi bisa berbeda
                // dari yang dipasang.
                // Audit 3742: cek ganda sebelum entri
                // direktori dilewati - direktori attachments/X/
                // bertabrakan dengan berkas attachments/X dan
                // dulu buta karena continue isDirectory.
                if (entriZipGanda(namaTerlihat,
                        normalisasiEntriZip(entri.getName()))) {
                    return "entri zip ganda: " + entri.getName();
                }
                if (entri.isDirectory()) {
                    continue;
                }
                java.util.zip.CRC32 crcEntri = new java.util.zip.CRC32();
                try (InputStream in = zf.getInputStream(entri)) {
                    int n;
                    while ((n = in.read(bufBaca)) != -1) {
                        totalBaca += n;
                        crcEntri.update(bufBaca, 0, n);
                        if (totalBaca > Util.BATAS_UNZIP_RESTORE) {
                            return "isi zip melebihi batas wajar";
                        }
                    }
                }
                // Audit 2589: ZipFile tidak menegakkan CRC
                // entri STORED; cocokkan sendiri dengan CRC
                // direktori pusat sesudah entri terbaca habis.
                if (entri.getCrc() != -1
                        && crcEntri.getValue() != entri.getCrc()) {
                    return "isi zip korup (CRC entri "
                            + entri.getName() + " tidak cocok)";
                }
            }
            return null;
        } catch (Exception e) {
            String msgSebab = e.getMessage();
            String sebab = msgSebab != null ? msgSebab : e.toString();
            return "zip korup/tak terbaca (" + sebab + ")";
        }
    }

    static String verifikasiIsiDbZip(File zip) {
        if (zip == null || !zip.isFile()) {
            return "file backup hilang";
        }
        try (ZipFile zf = new ZipFile(zip)) {
            if (zf.size() > Util.BATAS_JUMLAH_ENTRI) {
                return "terlalu banyak entri zip (" + zf.size() + ")";
            }
            if (cariEntriZip(zf, "db.sqlite3") == null) {
                return "tidak berisi db.sqlite3";
            }
            long total = 0;
            byte[] buf = new byte[64 * 1024];
            for (String nama : BERKAS_DB) {
                java.util.zip.ZipEntry entri = cariEntriZip(zf, nama);
                if (entri == null) {
                    continue;
                }
                java.util.zip.CRC32 crcDb = new java.util.zip.CRC32();
                try (java.io.InputStream in = zf.getInputStream(entri)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        total += n;
                        crcDb.update(buf, 0, n);
                        if (total > Util.BATAS_UNZIP_RESTORE) {
                            return "isi DB melebihi batas aman ("
                                    + Util.BATAS_UNZIP_RESTORE + " byte)";
                        }
                    }
                }
                // Audit 2589: CRC entri dicocokkan manual
                // seperti di verifikasiZip.
                if (entri.getCrc() != -1
                        && crcDb.getValue() != entri.getCrc()) {
                    return "isi DB korup (CRC entri "
                            + entri.getName() + " tidak cocok)";
                }
            }
            return null;
        } catch (Exception e) {
            String msgSebab = e.getMessage();
            String sebab = msgSebab != null ? msgSebab : e.toString();
            return "zip tak terbaca (" + sebab + ")";
        }
    }

    static File tlsAktifUntukBackup(File internalTls, File dataTls) {
        if (internalTls != null && new File(internalTls, "ca.pem").isFile()) {
            return internalTls;
        }
        return dataTls;
    }

    static File tlsAktifUntukBackup(File tercatat, File internalTls, File dataTls) {
        if (tercatat != null && new File(tercatat, "ca.pem").isFile()) {
            return tercatat;
        }
        return tlsAktifUntukBackup(internalTls, dataTls);
    }

    private static File tlsAktifUntukBackup(Context ctx, File dataFolder) {
        File dataTls = new File(dataFolder, "tls");
        try {
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String dirTls = amanString(sp, ServerService.KEY_TLS_DIR, "");
            File tercatat = (dirTls == null || dirTls.trim().isEmpty())
                    ? null : new File(dirTls);
            return tlsAktifUntukBackup(tercatat,
                    new File(ctx.getFilesDir(), "tls"), dataTls);
        } catch (Exception ignored) {
            return dataTls;
        }
    }

    static final String[] BERKAS_TLS = {"ca.pem", "ca-key.pem", "cert.pem",
            "key.pem", "ips.txt", "version.txt"};

    static int salinTls(File asal, File tujuan) throws Exception {
        if (asal == null || tujuan == null) {
            return 0;
        }
        if (!tujuan.exists() && !tujuan.mkdirs()) {
            return 0;
        }
        int n = 0;
        for (String nama : BERKAS_TLS) {
            File dari = new File(asal, nama);
            if (dari.isFile()) {
                copyFile(dari, new File(tujuan, nama));
                n++;
            }
        }
        return n;
    }

    static java.util.Map<String, byte[]> potretTls(File tlsDir) {
        return potretTls(tlsDir, null);
    }

    // Audit 3345: satu berkas gagal dibaca (mis. ca.pem >1 MB
    // melewati BATAS_TLS_POTRET) tak lagi menggagalkan seluruh
    // potret - berkas itu dilewati dengan catatan, berkas lain
    // tetap terpotret, jadi restore jalan dan rollback TLS
    // melindungi sebisa mungkin. Nama yang dilewati diisi ke
    // daftar pemanggil bila diberi (dipakai pesan hasil
    // restore). Bila SEMUA berkas gagal dibaca, tetap null:
    // tanpa satu pun isi lama, rollback TLS tak melindungi
    // apa-apa dan restore yang menimpa TLS lama tak punya
    // jalan kembali - pemanggil membatalkan seperti dulu.
    static java.util.Map<String, byte[]> potretTls(File tlsDir,
            java.util.List<String> dilewati) {
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<>();
        if (tlsDir == null) {
            return m;
        }
        boolean adaBerkas = false;
        for (String nama : BERKAS_TLS) {
            File f = new File(tlsDir, nama);
            if (!f.isFile()) {
                continue;
            }
            adaBerkas = true;
            try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                m.put(nama, bacaTerbatas(in, BATAS_TLS_POTRET));
            } catch (Exception e) {
                if (dilewati != null) {
                    dilewati.add(nama);
                }
                ServerService.catatLog("[tls] Potret TLS melewati " + nama
                        + " yang gagal dibaca ("
                        + String.valueOf(e.getMessage()) + ")"
                        + " - rollback TLS untuk berkas itu tidak lengkap.");
            }
        }
        if (adaBerkas && m.isEmpty()) {
            return null;
        }
        return m;
    }

    // Audit 3345: kalimat peringatan potret sebagian, satu
    // pintu bagi jalur bot dan picker supaya pesannya sama
    // persis; mengandung penanda yang dikenali
    // pesanRestoreAdaPeringatanTls.
    static String teksPotretTlsDilewati(java.util.List<String> dilewati) {
        if (dilewati == null || dilewati.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dilewati.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(dilewati.get(i));
        }
        return " Potret pengaman TLS melewati " + sb.toString()
                + " yang gagal dibaca - rollback TLS untuk berkas itu"
                + " tidak lengkap bila restore gagal sesudah TLS dipasang.";
    }

    // Audit 3391: kalimat rollback TLS tak lengkap, satu pintu bagi
    // jalur bot dan picker supaya pesannya sama persis; kosong berarti
    // rollback lengkap (tak ada kalimat tambahan).
    static String teksGagalRollbackTls(java.util.List<String> gagal) {
        if (gagal == null || gagal.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" Rollback TLS tak lengkap (");
        for (int i = 0; i < gagal.size() && i < 3; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(gagal.get(i));
        }
        if (gagal.size() > 3) {
            sb.append(", ...");
        }
        sb.append(") - TLS mungkin campuran; periksa sertifikat lalu"
                + " mulai ulang server.");
        return sb.toString();
    }

    // Audit 3391: kembalikan daftar berkas yang gagal dikembalikan
    // (kosong = rollback lengkap) - pemanggil yang merangkai pesan
    // hasil wajib tahu, bukan hanya log.
    static java.util.List<String> kembalikanTls(File tlsDir,
            java.util.Map<String, byte[]> potret) {
        java.util.List<String> gagal = new java.util.ArrayList<>();
        if (tlsDir == null || potret == null) {
            return gagal;
        }
        // Audit 3004: rollback tak lagi menulis langsung
        // ke berkas live. Semua isi potret ditulis dulu
        // ke staging; gagal staging berarti berkas live
        // tidak disentuh sama sekali.
        java.util.Map<String, File> staging =
                new java.util.HashMap<>();
        try {
            for (String nama : BERKAS_TLS) {
                byte[] isi = potret.get(nama);
                if (isi == null) {
                    continue;
                }
                File tmp = buatStagingRollback(tlsDir, nama);
                tulisStagingRollback(tmp, nama, isi);
                staging.put(nama, tmp);
            }
        } catch (Exception e) {
            ServerService.catatLog("[tls] Rollback TLS dibatalkan:"
                    + " staging gagal (" + e.getClass().getSimpleName()
                    + ") - berkas live tidak diubah.");
            for (File tmp : staging.values()) {
                try {
                    tmp.delete();
                } catch (Exception ignored) {
                }
            }
            // Audit 3391: staging gagal berarti rollback tak berjalan
            // sama sekali - semua berkas yang seharusnya dipulihkan
            // (ada di potret) atau dihapus (live ada, tak ada di
            // potret) tercatat gagal.
            for (String nama : BERKAS_TLS) {
                if (potret.get(nama) != null) {
                    gagal.add(nama);
                } else if (new File(tlsDir, nama).exists()) {
                    gagal.add(nama);
                }
            }
            return gagal;
        }
        java.util.Set<String> selesai = new java.util.HashSet<>();
        kembalikanPasanganTls(tlsDir, potret, staging, selesai,
                "ca.pem", "ca-key.pem", gagal);
        kembalikanPasanganTls(tlsDir, potret, staging, selesai,
                "cert.pem", "key.pem", gagal);
        for (String nama : BERKAS_TLS) {
            if (selesai.contains(nama)) {
                continue;
            }
            File f = new File(tlsDir, nama);
            byte[] isi = potret.get(nama);
            if (isi == null) {
                try {
                    if (f.exists() && !f.delete()) {
                        ServerService.catatLog("[tls] Rollback TLS:"
                                + " gagal menghapus " + nama + ".");
                        gagal.add(nama);
                    }
                } catch (Exception e) {
                    ServerService.catatLog("[tls] Rollback TLS:"
                            + " gagal menghapus " + nama + " ("
                            + e.getClass().getSimpleName() + ").");
                    gagal.add(nama);
                }
            } else {
                try {
                    ServerService.gantiAtomik(staging.get(nama), f);
                } catch (Exception e) {
                    ServerService.catatLog("[tls] Rollback TLS:"
                            + " gagal mengembalikan " + nama + " ("
                            + e.getClass().getSimpleName() + ").");
                    gagal.add(nama);
                }
            }
        }
        for (File tmp : staging.values()) {
            try {
                if (tmp.exists()) {
                    tmp.delete();
                }
            } catch (Exception ignored) {
            }
        }
        TlsCert.fsyncDirektori(tlsDir);
        return gagal;
    }

    // Audit 3602: staging rollback berjalur unik +
    // createNewFile eksklusif seperti tmp enkripsi -
    // symlink yang ditanam di jalur prediktabel lama
    // tak diikuti dan tak dipindah jadi berkas live.
    static String namaStagingRollback(String nama, String unik) {
        return nama + ".rollback-" + unik + ".tmp";
    }

    static boolean isStagingRollback(String namaBerkas) {
        return namaBerkas != null
                && (namaBerkas.endsWith(".rollback-tmp")
                        || (namaBerkas.contains(".rollback-")
                                && namaBerkas.endsWith(".tmp")));
    }

    private static File buatStagingRollback(File tlsDir, String nama)
            throws java.io.IOException {
        for (int coba = 0; coba < 8; coba++) {
            String unik = Long.toHexString(System.nanoTime())
                    + Long.toHexString(SECURE_RANDOM.nextLong());
            File calon = new File(tlsDir,
                    namaStagingRollback(nama, unik));
            if (calon.createNewFile()) {
                return calon;
            }
        }
        throw new java.io.IOException(
                "Staging rollback TLS tak bisa dibuat.");
    }

    private static void tulisStagingRollback(File tmp, String nama,
            byte[] isi) throws java.io.IOException {
        // Audit 3678: staging rollback kunci privat
        // diketatkan sebelum isi ditulis, cermin
        // staging ekstraksi restore.
        if (TlsCert.namaBerkasKunci(nama)) {
            TlsCert.ketatkanIzinKunci(tmp);
        }
        try (java.io.FileOutputStream fos =
                new java.io.FileOutputStream(tmp)) {
            fos.write(isi);
            fos.getFD().sync();
        }
    }

    private static void kembalikanPasanganTls(File tlsDir,
            java.util.Map<String, byte[]> potret,
            java.util.Map<String, File> staging,
            java.util.Set<String> selesai,
            String namaCert, String namaKey,
            java.util.List<String> gagal) {
        boolean adaCert = potret.get(namaCert) != null;
        boolean adaKey = potret.get(namaKey) != null;
        if (adaCert != adaKey) {
            return;
        }
        selesai.add(namaCert);
        selesai.add(namaKey);
        if (!adaCert) {
            for (String nama : new String[]{namaCert, namaKey}) {
                try {
                    File f = new File(tlsDir, nama);
                    if (f.exists() && !f.delete()) {
                        ServerService.catatLog("[tls] Rollback TLS:"
                                + " gagal menghapus " + nama + ".");
                        gagal.add(nama);
                    }
                } catch (Exception e) {
                    ServerService.catatLog("[tls] Rollback TLS:"
                            + " gagal menghapus " + nama + " ("
                            + e.getClass().getSimpleName() + ").");
                    gagal.add(nama);
                }
            }
            return;
        }
        boolean ok = TlsCert.tukarPasanganAtomik(tlsDir, namaCert,
                namaKey, staging.get(namaCert), staging.get(namaKey));
        if (ok) {
            return;
        }
        ServerService.catatLog("[tls] Rollback TLS: tukar pasangan "
                + namaCert + " gagal - coba pasang satu per satu.");
        for (String nama : new String[]{namaCert, namaKey}) {
            try {
                ServerService.gantiAtomik(staging.get(nama),
                        new File(tlsDir, nama));
            } catch (Exception e) {
                ServerService.catatLog("[tls] Rollback TLS:"
                        + " gagal mengembalikan " + nama + " ("
                        + e.getClass().getSimpleName() + ").");
                gagal.add(nama);
            }
        }
    }

    static boolean perluSinkronTlsSesudahRestore(boolean adaStaging,
            boolean siapPasang, boolean pasangBerhasil) {
        return adaStaging && siapPasang && pasangBerhasil;
    }

    // Sinkron TLS hasil restore ke salinan internal, kini ATOMIK per
    // folder + dilaporkan (Audit 851): dulu berkas disalin satu per satu
    // langsung ke tujuan dan kegagalannya ditelan — folder internal bisa
    // tertinggal campuran (ca.pem baru, cert.pem lama/hilang) tanpa
    // catatan. Kini salinan dibangun di folder staging, ditukar dengan
    // pola ganti-rename + cadangan, dan kegagalan dicatat + dikembalikan
    // sebagai false agar pemanggil bisa memperingatkan pengguna.
    // Pulihkan sisa crash sinkron TLS internal (Audit 859): jendela
    // antar-rename bisa meninggalkan tls-sinkron-bak (salinan TLS lama,
    // termasuk kunci privat CA) atau tls-sinkron-tmp yatim selamanya.
    // Aturan rekonsiliasi: tmp tak pernah otoritatif -> hapus; bak tanpa
    // folder tls berarti tukar terputus di tengah -> bak dikembalikan
    // menjadi tls; bak bersama tls berarti tukar selesai -> bak dihapus.
    static void pulihkanSisaSinkronTls(File filesDir) {
        try {
            File tujuan = new File(filesDir, "tls");
            File staging = new File(filesDir, "tls-sinkron-tmp");
            File cadangan = new File(filesDir, "tls-sinkron-bak");
            if (staging.exists()) {
                hapusPohon(staging);
            }
            if (cadangan.isDirectory()) {
                if (!tujuan.isDirectory()) {
                    if (!cadangan.renameTo(tujuan)) {
                        // Audit 2886: rename gagal tak boleh
                        // memusnahkan satu-satunya salinan
                        // TLS lama - coba pulihkan lewat
                        // salin; bak hanya dihapus sesudah
                        // folder tls terisi lagi, dan bila
                        // salin pun gagal bak dibiarkan untuk
                        // rekonsiliasi berikutnya.
                        // Audit 3328: ca.pem saja tak cukup
                        // sebagai vonis pulih - salinan
                        // parsial (mis. tanpa cert.pem /
                        // key.pem) lolos lalu bak yang jadi
                        // satu-satunya salinan lain ikut
                        // terhapus; vonis pakai tlsLengkap
                        // seperti sinkron (Audit 2884).
                        boolean pulih = false;
                        try {
                            salinTls(cadangan, tujuan);
                            pulih = tlsLengkap(cadangan, tujuan);
                        } catch (Exception ignored) {
                        }
                        if (pulih) {
                            hapusPohon(cadangan);
                        } else {
                            ServerService.catatLog("[tls] Sisa sinkron TLS"
                                    + " belum bisa dipulihkan; folder"
                                    + " tls-sinkron-bak dipertahankan.");
                        }
                    }
                } else {
                    hapusPohon(cadangan);
                }
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 2884: staging lengkap bila setiap berkas
    // TLS yang ada di asal juga ada di staging.
    static boolean tlsLengkap(File asal, File staging) {
        if (asal == null || staging == null) {
            return false;
        }
        for (String nama : BERKAS_TLS) {
            if (new File(asal, nama).isFile()
                    && !new File(staging, nama).isFile()) {
                return false;
            }
        }
        return true;
    }

    static boolean sinkronTlsKeInternal(Context ctx, File dataFolder) {
        File tujuan = new File(ctx.getFilesDir(), "tls");
        File staging = new File(ctx.getFilesDir(), "tls-sinkron-tmp");
        File cadangan = new File(ctx.getFilesDir(), "tls-sinkron-bak");
        pulihkanSisaSinkronTls(ctx.getFilesDir());
        try {
            File asal = new File(dataFolder, "tls");
            if (!new File(asal, "ca.pem").isFile()) {
                return true;
            }
            hapusPohon(staging);
            int n = salinTls(asal, staging);
            if (n <= 0 || !new File(staging, "ca.pem").isFile()) {
                hapusPohon(staging);
                return true;
            }
            // Audit 2884: ca.pem saja tak cukup - salinan
            // parsial yang tertukar masuk merusak HTTPS.
            if (!tlsLengkap(asal, staging)) {
                hapusPohon(staging);
                ServerService.catatLog("[tls] Sinkron TLS internal dibatalkan:"
                        + " salinan staging tak lengkap dibanding asal.");
                return false;
            }
            hapusPohon(cadangan);
            boolean adaTujuan = tujuan.isDirectory();
            if (adaTujuan && !tujuan.renameTo(cadangan)) {
                hapusPohon(staging);
                ServerService.catatLog("[tls] Sinkron TLS internal gagal:"
                        + " folder lama tak bisa disisihkan.");
                return false;
            }
            if (!staging.renameTo(tujuan)) {
                if (adaTujuan) {
                    cadangan.renameTo(tujuan);
                }
                hapusPohon(staging);
                ServerService.catatLog("[tls] Sinkron TLS internal gagal:"
                        + " folder baru tak bisa dipasang.");
                return false;
            }
            hapusPohon(cadangan);
            return true;
        } catch (Exception e) {
            try {
                if (!tujuan.isDirectory() && cadangan.isDirectory()) {
                    cadangan.renameTo(tujuan);
                }
                hapusPohon(staging);
            } catch (Exception ignored) {
            }
            ServerService.catatLog("[tls] Sinkron TLS internal gagal: "
                    + redaksiDetailGalat(String.valueOf(e)));
            return false;
        }
    }

    private static File createBackupZip(Context ctx, String dataDir, File sumberDb,
                                        boolean full, String configJson,
                                        boolean denganKunci, File dirZipSementara)
            throws Exception {
        File dataFolder = new File(dataDir);
        File backupDir = new File(dataFolder, "backups");
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            throw new IOException("Gagal membuat folder backup");
        }

        File dirZip = dirZipSementara != null ? dirZipSementara : backupDir;
        if (!dirZip.exists() && !dirZip.mkdirs()) {
            throw new IOException("Gagal menyiapkan folder backup sementara");
        }
        String ts = backupTimestamp();
        File zip;
        File tmp;
        synchronized (KUNCI_NAMA_BACKUP) {

            java.util.Set<String> ada = namaFileDi(dirZip);
            File z = null;
            File t = null;
            for (int coba = 0; coba < 100 && z == null; coba++) {
                String nama = namaBackupUnik("backup-telegram-" + ts + ".zip", ada);
                ada.add(nama);
                ada.add(nama + ".tmp");
                File candTmp = new File(dirZip, nama + ".tmp");
                try {
                    if (candTmp.createNewFile()) {
                        z = new File(dirZip, nama);
                        t = candTmp;
                    }
                } catch (Exception ignored) {
                }
            }
            if (z == null || t == null) {
                throw new IOException("Gagal menyiapkan file backup unik");
            }
            zip = z;
            tmp = t;
        }

        File asalDb = sumberDb != null ? sumberDb : dataFolder;
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                ZipOutputStream zos = new ZipOutputStream(fos);
                try {
                    byte[] buf = new byte[64 * 1024];
                    for (String name : BERKAS_DB) {
                        addFileEntry(zos, buf, new File(asalDb, name), name);
                    }
                    if (full) {
                        if (configJson != null) {
                            zos.putNextEntry(new ZipEntry("app-config.json"));
                            zos.write(configJson.getBytes(StandardCharsets.UTF_8));
                            zos.closeEntry();
                        }
                        File tlsSrc = sumberDb != null
                                ? new File(sumberDb, "tls")
                                : tlsAktifUntukBackup(ctx, dataFolder);
                        File asalSamping = sumberDb != null
                                ? sumberDb : dataFolder;
                        addFileEntry(zos, buf, new File(tlsSrc, "ca.pem"), "tls/ca.pem");
                        addFileEntry(zos, buf, new File(tlsSrc, "cert.pem"), "tls/cert.pem");
                        // Audit 1461: lampiran vault, kiriman, dan
                        // kunci RSA sesi ikut dicadangkan — tanpa
                        // ketiganya restore "berhasil" tetapi
                        // lampiran hilang permanen dan seluruh
                        // sesi login gugur.
                        tambahFolderZip(zos, buf, new File(asalSamping, "attachments"),
                                "attachments");
                        tambahFolderZip(zos, buf, new File(asalSamping, "sends"),
                                "sends");
                        if (denganKunci) {
                            // Audit 2637: kunci RSA sesi
                            // adalah kunci privat juga -
                            // ikut gerbang yang sama dengan
                            // kunci privat TLS. Backup polos
                            // tak lagi memuatnya, sesuai
                            // pesan ke pengguna bahwa kunci
                            // privat tak ikut tanpa enkripsi.
                            addFileEntry(zos, buf, new File(asalSamping, "rsa_key.pem"),
                                    "rsa_key.pem");
                            addFileEntry(zos, buf, new File(asalSamping, "rsa_key.der"),
                                    "rsa_key.der");
                            addFileEntry(zos, buf, new File(tlsSrc, "ca-key.pem"),
                                    "tls/ca-key.pem");
                            addFileEntry(zos, buf, new File(tlsSrc, "key.pem"), "tls/key.pem");
                        }
                    }
                    zos.finish();
                    zos.flush();
                    fos.getFD().sync();
                } finally {
                    try {
                        zos.close();
                    } catch (Exception ignored) {
                    }
                }
            } finally {
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
            }
            ServerService.gantiAtomik(tmp, zip);
        } catch (Exception e) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw e;
        }

        return zip;
    }

    // Audit 3601: berkas kosong yang ada tetap masuk zip
    // (lampiran 0 byte tak hilang diam-diam), kecuali
    // wal/shm kosong yang memang tak berarti.
    // Audit 3743: rsa_key 0 byte (terpotong/korup di asal)
    // tak ikut zip - restore memasangnya menimpa kunci
    // sehat tujuan dan sesi gugur/server gagal muat kunci
    // tanpa peringatan khusus.
    static boolean entriKosongTetapMasuk(String name) {
        return name != null && !name.endsWith("db.sqlite3-wal")
                && !name.endsWith("db.sqlite3-shm")
                && !namaKunciLampiran(name);
    }

    // Audit 3743: staging kunci RSA kosong tak boleh
    // dipasang menimpa kunci tujuan yang sehat.
    static boolean kunciRsaKosong(String nama, long ukuran) {
        return namaKunciLampiran(nama) && ukuran == 0;
    }

    private static void addFileEntry(ZipOutputStream zos, byte[] buf,
                                     File f, String name) throws Exception {
        if (!f.exists()
                || (f.length() == 0 && !entriKosongTetapMasuk(name))) {
            return;
        }
        zos.putNextEntry(new ZipEntry(name));
        try (FileInputStream fis = new FileInputStream(f)) {
            int n;
            while ((n = fis.read(buf)) != -1) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    // Audit 1461: seluruh isi folder (rekursif, urutan nama tetap)
    // masuk zip dengan nama relatif berawalan awalan + "/". Berkas
    // yang jalur kanoniknya keluar dari folder (symlink) dilewati.
    static void tambahFolderZip(ZipOutputStream zos, byte[] buf,
                                File folder, String awalan)
            throws Exception {
        if (folder == null || !folder.exists()) {
            return;
        }
        // Audit 3422: "ada tapi bukan direktori" (berkas biasa)
        // tak lagi dilewati diam-diam - lapis zip ikut gagal
        // dengan jelas. Tak terjangkau lewat alur backup normal
        // (snapshot sudah gagal dulu, Audit 3422), tapi menutup
        // celah bila snapshot dilewati / berkas ditanam sesudah
        // snapshot (TOCTOU). Folder yang memang tak ada tetap
        // OK (belum ada lampiran); akar symlink ke luar tetap
        // dilewati diam-diam seperti dulu (Audit 3390 - penjaga
        // kanonik di bawah; isDirectory() mengikuti tautan,
        // jadi tautan ke direktori bukan "bukan-direktori").
        if (!folder.isDirectory()) {
            throw new java.io.IOException(
                    "folder " + awalan + " bukan direktori");
        }
        String basis = folder.getCanonicalPath();
        if (!akarDiBawahInduk(folder, basis)) {
            return;
        }
        java.util.List<File> berkas = new java.util.ArrayList<>();
        java.util.List<File> direktori = new java.util.ArrayList<>();
        kumpulkanIsiZip(folder, berkas, direktori);
        // Audit 3746: entri direktori (akar + subfolder,
        // termasuk kosong) masuk zip dan nama entri leksikal
        // jalur penjelajahan - dulu hanya berkas bernama
        // kanonik, jadi folder kosong hilang sesudah restore
        // dan nama alias symlink internal hilang diam-diam.
        // Kanonik tetap penjaga symlink keluar akar.
        java.util.List<String> namaEntri =
                new java.util.ArrayList<>();
        java.util.Map<String, File> berkasEntri =
                new java.util.HashMap<>();
        namaEntri.add(awalan + "/");
        for (File d : direktori) {
            String kanonDir = d.getCanonicalPath();
            if (!kanonDir.equals(basis)
                    && !kanonDir.startsWith(basis + File.separator)) {
                throw new java.io.IOException("berkas " + awalan
                        + " symlink ke luar folder data: "
                        + d.getName());
            }
            String relDir = relLeksikal(folder, d);
            if (relDir == null) {
                throw new java.io.IOException("folder " + awalan
                        + " tak bisa dinamai relatif: "
                        + d.getName());
            }
            namaEntri.add(awalan + "/"
                    + relDir.replace(File.separatorChar, '/') + "/");
        }
        for (File f : berkas) {
            String kanon = f.getCanonicalPath();
            if (!kanon.startsWith(basis + File.separator)) {
                // Audit 3601: lapis zip ikut gagal terang.
                throw new java.io.IOException("berkas " + awalan
                        + " symlink ke luar folder data: "
                        + f.getName());
            }
            String rel = relLeksikal(folder, f);
            if (rel == null) {
                throw new java.io.IOException("berkas " + awalan
                        + " tak bisa dinamai relatif: "
                        + f.getName());
            }
            String nama = awalan + "/"
                    + rel.replace(File.separatorChar, '/');
            namaEntri.add(nama);
            berkasEntri.put(nama, f);
        }
        java.util.Collections.sort(namaEntri);
        for (String nama : namaEntri) {
            File f = berkasEntri.get(nama);
            if (f == null) {
                zos.putNextEntry(new ZipEntry(nama));
                zos.closeEntry();
            } else {
                addFileEntry(zos, buf, f, nama);
            }
        }
    }

    // Audit 3746: nama relatif leksikal dari jalur
    // penjelajahan (alias symlink internal dipertahankan),
    // null bila berkas bukan keturunan leksikal folder.
    static String relLeksikal(File folder, File f) {
        if (folder == null || f == null) {
            return null;
        }
        String basis = folder.getPath();
        String jalur = f.getPath();
        if (!jalur.startsWith(basis + File.separator)) {
            return null;
        }
        return jalur.substring(basis.length() + 1);
    }

    static void kumpulkanBerkasZip(File dir,
                                   java.util.List<File> ke)
            throws Exception {
        kumpulkanBerkasZip(dir, ke, null,
                new java.util.HashSet<String>());
    }

    // Audit 3746: varian yang juga mengumpulkan direktori
    // (termasuk kosong) agar snapshot/zip tak menghilangkannya.
    static void kumpulkanIsiZip(File dir, java.util.List<File> berkas,
            java.util.List<File> direktori) throws Exception {
        kumpulkanBerkasZip(dir, berkas, direktori,
                new java.util.HashSet<String>());
    }

    // Audit 1513: rekursi mengingat direktori yang sudah
    // dikunjungi menurut jalur kanoniknya. Dulu isDirectory()
    // mengikuti symlink tanpa batas — symlink direktori yang
    // membentuk siklus di attachments/sends (mis. x -> ..)
    // membuat pengumpulan tak pernah selesai dan berakhir
    // StackOverflowError (sebuah Error, tak tertangkap handler
    // Exception jalur backup) sehingga backup gagal permanen.
    private static void kumpulkanBerkasZip(File dir,
            java.util.List<File> ke, java.util.List<File> direktori,
            java.util.Set<String> sudah)
            throws Exception {
        if (dir == null) {
            return;
        }
        String kanon;
        try {
            kanon = dir.getCanonicalPath();
        } catch (Exception e) {
            return;
        }
        if (!sudah.add(kanon)) {
            return;
        }
        File[] anak = dir.listFiles();
        if (anak == null) {
            return;
        }
        for (File a : anak) {
            if (a.isDirectory()) {
                // Audit 3746: direktori dicatat sebelum
                // rekursi (dedup kanonik tetap anti-siklus);
                // cap entri menghitung direktori juga.
                if (direktori != null) {
                    if (ke.size() + direktori.size()
                            >= Util.BATAS_JUMLAH_ENTRI) {
                        throw new java.io.IOException(
                                "Jumlah berkas melebihi batas "
                                        + Util.BATAS_JUMLAH_ENTRI
                                        + " - pengumpulan dihentikan.");
                    }
                    direktori.add(a);
                }
                kumpulkanBerkasZip(a, ke, direktori, sudah);
            } else if (a.isFile()
                    && !a.getName().endsWith(".restore-tmp")
                    && !a.getName().endsWith(".bak")) {
                // Audit 1530: berkas staging restore bukan isi
                // backup — mengirimnya hanya melestarikan
                // sampah lintas generasi backup/restore.
                // Audit 1555: sisa swap .bak juga bukan isi —
                // mengembalikannya lewat restore memasang
                // berkas akhir bernama .bak yang lalu disapu
                // pemulihan start (Audit 1540).
                // Audit 3024: batas entri ditegakkan SAAT
                // mengumpulkan, bukan sesudah zip ditulis -
                // daftar tanpa batas bisa menghabiskan
                // memori STB sebelum pemeriksaan apa pun.
                if (ke.size() >= Util.BATAS_JUMLAH_ENTRI) {
                    throw new java.io.IOException(
                            "Jumlah berkas melebihi batas "
                                    + Util.BATAS_JUMLAH_ENTRI
                                    + " - pengumpulan dihentikan.");
                }
                ke.add(a);
            }
        }
    }

    static final java.util.Set<String> SECRET_PREF_KEYS = new java.util.HashSet<>(
            java.util.Arrays.asList("admin_token", "tg_token", "tg_chat",
                    "tg_pass", PinGate.KEY_PIN_HASH, PinGate.KEY_GAGAL, PinGate.KEY_KUNCI_SAMPAI,
                    PinGate.KEY_KUNCI_ELAPSED, KEY_ALARM_SECRET, LogActivity.KEY_CLIP_HASH,
                    ServerService.KEY_DATABASE_URL, TgBot.KEY_TG_LOGIN_HASH));

    static final java.util.Set<String> TAK_DIEKSPOR_KEYS = new java.util.HashSet<>(
            java.util.Arrays.asList(ServerService.KEY_DATA_DIR, ServerService.KEY_TLS_DIR, KEY_TG_LAST,
                    TgBot.KEY_TG_OFFSET, TgBot.KEY_TG_OFFSET_BOT_ID,
                    TgBot.KEY_TG_WALL_MAKS,
                    TgBot.KEY_TG_HAPUS_OK, TgBot.KEY_TG_HAPUS_WARN, TgBot.KEY_TG_HAPUS_TERTUNDA,
                    "tg_notified_version", "wv_from_version",
                    "wv_fallback_for", "wv_fallback_at",
                    Updater.KEY_WV_SHA,
                    ServerService.KEY_BIN_DL_GAGAL_AT,
                    ServerService.KEY_WV_DL_GAGAL_AT,
                    TgBot.KEY_TG_MENU_FP, TgBot.KEY_TG_LOGIN_CHAT, SettingsActivity.KEY_GAGAL_IMPOR_PETA,
                    Updater.KEY_BIN_FALLBACK_FOR, Updater.KEY_BIN_FALLBACK_AT,
                    Updater.KEY_BIN_MISLABEL_FOR, Updater.KEY_WV_MISLABEL_FOR,
                    Updater.KEY_CEK_GANGGUAN_AT,
                    ServerService.KEY_BIN_MANUAL_FP,
                    Updater.KEY_BIN_SHA_PIN,
                    Updater.KEY_VERSI_FP, Updater.KEY_VERSI_FILE,
                    Updater.KEY_SHIM_SHA,
                    ServerService.KEY_BIN_PATCH, KEY_RESTORE_TANDA,
                    AutoUpdate.KEY_TAWARAN_UPDATE,
                    KEY_BACKUP_TERTUNDA, KEY_TUNDA_JAM_HITUNG,
                    ServerService.KEY_START_TERTUNDA,
                    LogActivity.KEY_CLIP_KEDALUWARSA,
                    KEY_TG_LAST_FILE, KEY_TG_LAST_BOT_ID,
                    TgBot.KEY_TG_BOT_ID, TgBot.KEY_TG_BOT_USER,
                    TgBot.KEY_TG_MENU_HASH,
                    AlarmReceiver.KEY_THROTTLE_ALARM_ELAPSED,
                    AlarmReceiver.KEY_THROTTLE_WAKTU_ELAPSED,
                    AlarmReceiver.KEY_THROTTLE_ALARM_WALL,
                    AlarmReceiver.KEY_THROTTLE_WAKTU_WALL,
                    BootReceiver.KEY_THROTTLE_BOOT_ELAPSED,
                    BootReceiver.KEY_THROTTLE_BOOT_WALL,
                    BootReceiver.KEY_THROTTLE_BOOT_COUNT,
                    KEY_TG_LAST_NAME, KEY_TG_LOW_STORAGE,
                    KEY_TG_LOW_STORAGE_MS,
                    "wizard_selesai", "sec_buka_server",
                    "sec_buka_keamanan", "sec_buka_rawat",
                    "sec_buka_telegram", "sec_buka_log",
                    "home_log_expanded", MainActivity.KEY_NOTIF_DIMINTA,
                    StoragePerm.KEY_IZIN_TULIS_DIMINTA,
                    ServerService.KEY_SERVER_DIMINTA,
                    PinGate.KEY_PIN_ON));

    // Audit 2828: ekspor kini allow-list - daftar ini
    // memuat persis kunci yang diekspor sebelum aturan
    // berbalik (sensus seluruh kunci vw_prefs). Kunci
    // baru di masa depan TIDAK ikut diekspor sampai
    // ditambahkan ke sini dengan sadar; veto
    // SECRET/TAK/prefiks di kunciDiekspor tetap berlaku
    // sebagai lapis kedua.
    static final java.util.Set<String> BOLEH_DIEKSPOR = new java.util.HashSet<>(
            java.util.Arrays.asList(ServerService.KEY_PORT,
                    ServerService.KEY_AUTO_START,
                    ServerService.KEY_HTTPS,
                    ServerService.KEY_AUTO_UPDATE,
                    ServerService.KEY_AUTO_UPDATE_WV,
                    ServerService.KEY_AUTO_RESTART_UPDATE,
                    ServerService.KEY_PORT_MIGRATED,
                    ServerService.KEY_UPDATE_VERSION,
                    ServerService.KEY_BIN_PILIH,
                    ServerService.KEY_WV_PILIH,
                    ServerService.KEY_BIN_SHA,
                    ServerService.KEY_PANIC_RUNTIME,
                    ServerService.KEY_RESTART_JAM_RIWAYAT,
                    KEY_TG_AUTO, "tg_backup_on_start", "tg_full",
                    TgBot.KEY_TG_BOT_USER_AT,
                    TgBot.KEY_TG_HAPUS_WARN_AT));

    static boolean kunciDiekspor(String kunci) {
        return kunci != null
                && BOLEH_DIEKSPOR.contains(kunci)
                && !SECRET_PREF_KEYS.contains(kunci)
                && !TAK_DIEKSPOR_KEYS.contains(kunci)
                && !kunci.startsWith("wv_notified_")
                && !kunci.startsWith(TgBot.KEY_TG_PENDING_PREFIX)
                && !kunci.startsWith(TgBot.KEY_TG_WARN_ASING_PREFIX)
                && !kunci.startsWith(TgBot.KEY_TG_LOGIN_PREFIX);
    }

    public static String configJson(SharedPreferences sp) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "tasirin-vaultwarden-host");
        root.put("version", 1);
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            if (!kunciDiekspor(e.getKey())) {
                continue;
            }
            Object v = e.getValue();
            if (v instanceof String) {
                prefs.put(e.getKey(), (String) v);
            } else if (v instanceof Boolean) {
                prefs.put(e.getKey(), (Boolean) v);
            } else if (v instanceof Integer) {
                prefs.put(e.getKey(), (Integer) v);
            } else if (v instanceof Long) {
                prefs.put(e.getKey(), (Long) v);
            } else if (v instanceof Float) {
                prefs.put(e.getKey(), (Float) v);
            }
        }
        root.put("prefs", prefs);
        return root.toString(2);
    }

    public static boolean isFileBackup(String nama) {
        if (nama == null || nama.endsWith(".tmp")) {
            return false;
        }
        return nama.startsWith("backup-telegram-") || nama.startsWith("db-backup-");
    }

    static final long TMP_BASI_MS = 60L * 60L * 1000L;

    static int panjangMinimumEnc(String magic) {
        if (ENC_MAGIC_V3.equals(magic)) {
            return 4 + 4 + 16 + 12 + 16;
        }
        if (ENC_MAGIC.equals(magic) || ENC_MAGIC_V2.equals(magic)) {
            return 4 + 16 + 12 + 16;
        }
        return -1;
    }

    static boolean encTerpotong(File f) {
        if (f == null || !f.getName().endsWith(".enc")) {
            return false;
        }
        String magic = magicEnkripsi(f);
        int min = magic == null ? panjangMinimumEnc(ENC_MAGIC) : panjangMinimumEnc(magic);
        return min > 0 && f.length() < min;
    }

    static final int KEEP_PRE_RESTORE = 2;

    // Audit 3043: nama dasar backup - pendamping
    // WAL/SHM berbagi nama dasar dengan berkas
    // induknya.
    static String namaDasarBackup(String nama) {
        if (nama != null && (nama.endsWith("-wal") || nama.endsWith("-shm"))) {
            return nama.substring(0, nama.length() - 4);
        }
        return nama;
    }

    static boolean isPreRestore(String nama) {
        // Audit 3043: pendamping pre-backup berakhiran
        // -pre.sqlite3-wal/-shm - klasifikasikan dari
        // nama dasarnya agar ikut kolam pre-restore,
        // bukan kolam rutin.
        String dasar = namaDasarBackup(nama);
        return dasar != null && dasar.startsWith("db-backup-") && dasar.endsWith("-pre.sqlite3");
    }

    // Audit 3072: berkas yang BARU dibuat pada jalan ini
    // dilindungi dari retensi - stempel namanya wall-clock,
    // jadi jam STB yang mundur bisa membuatnya terurut
    // paling akhir dan terhapus oleh cleanup yang
    // dipanggil tepat sesudah pembuatannya.
    public static void cleanupOldBackups(File backupDir) {
        cleanupOldBackups(backupDir, null);
    }

    // Audit 3600: tmp unik enkripsi/dekripsi/plain
    // (vwtg-enc-*.tmp dkk) ikut disapu retensi bila basi -
    // kematian proses di tengah tulis tak lagi menumpuk
    // ciphertext parsial seukuran backup selamanya.
    static boolean tmpYatimPerluSapu(String nama) {
        if (nama == null || !nama.endsWith(".tmp")) {
            return false;
        }
        String dasar = nama.substring(0, nama.length() - 4);
        return isFileBackup(dasar)
                || nama.startsWith("vwtg-enc-")
                || nama.startsWith("vwtg-unduh-")
                || nama.startsWith(PREFIX_DEC_TMP)
                || nama.startsWith(PREFIX_PLAIN_TMP);
    }

    public static void cleanupOldBackups(File backupDir, File lindungi) {
        if (backupDir == null) {
            return;
        }
        File[] all = backupDir.listFiles();
        if (all == null) {
            return;
        }

        long sekarang = System.currentTimeMillis();
        for (File f : all) {
            String nama = f.getName();
            if (nama.endsWith(".tmp")) {
                if (tmpYatimPerluSapu(nama)) {
                    long cap = f.lastModified();
                    boolean basi = sekarang - cap > TMP_BASI_MS;
                    boolean depanStabil = cap - sekarang >= TMP_BASI_MS
                            && capDepanStabil(f);
                    if (basi || depanStabil) {
                        f.delete();
                    }
                }
                continue;
            }
            if (isFileBackup(nama) && encTerpotong(f)) {
                f.delete();
            }
        }

        all = backupDir.listFiles();
        if (all == null) {
            return;
        }

        java.util.List<File> biasa = new java.util.ArrayList<>();
        java.util.List<File> pre = new java.util.ArrayList<>();
        String dasarLindungi = lindungi == null ? null
                : namaDasarBackup(lindungi.getName());
        for (File f : all) {
            if (!isFileBackup(f.getName())) {
                continue;
            }
            if (dasarLindungi != null
                    && dasarLindungi.equals(namaDasarBackup(f.getName()))) {
                continue;
            }
            if (isPreRestore(f.getName())) {
                pre.add(f);
            } else {
                biasa.add(f);
            }
        }

        final java.util.Map<File, Long> waktuUbah = new java.util.HashMap<>();
        for (File f : biasa) {
            waktuUbah.put(f, f.lastModified());
        }
        for (File f : pre) {
            waktuUbah.put(f, f.lastModified());
        }
        // Audit 2820: urutan retensi dari stempel pembuatan
        // di NAMA berkas, bukan lastModified - jam STB yang
        // mundur membuat backup baru bercap lama dan
        // terhapus sebagai "tertua". Audit 3036: stempel
        // dibandingkan antar-keluarga nama, bukan nama
        // utuh. lastModified hanya pemecah seri terakhir.
        Comparator<File> terbaruDulu = new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                Long wa = waktuUbah.get(a);
                Long wb = waktuUbah.get(b);
                return bandingBackupTerbaru(a.getName(), wa == null ? 0 : wa,
                        b.getName(), wb == null ? 0 : wb);
            }
        };
        File[] rutin = biasa.toArray(new File[0]);
        Arrays.sort(rutin, terbaruDulu);
        for (int i = KEEP_BACKUPS; i < rutin.length; i++) {
            rutin[i].delete();
        }
        File[] pengaman = pre.toArray(new File[0]);
        Arrays.sort(pengaman, terbaruDulu);
        // Audit 3043: retensi pre-restore menghitung
        // SET (induk + pendamping -wal/-shm), bukan
        // berkas satuan - pendamping tak boleh terpisah
        // dari induknya saat penyusutan kolam.
        java.util.Set<String> setPreTerjaga = new java.util.HashSet<>();
        for (File f : pengaman) {
            String dasar = namaDasarBackup(f.getName());
            if (setPreTerjaga.contains(dasar)) {
                continue;
            }
            if (setPreTerjaga.size() >= KEEP_PRE_RESTORE) {
                f.delete();
            } else {
                setPreTerjaga.add(dasar);
            }
        }
    }

    // Audit 3036: stempel pembuatan di dalam nama
    // backup (yyyyMMdd-HHmmss-SSS, sesudah awalan
    // keluarga) - deretan digit/dash pertama di nama.
    // Nama tanpa stempel terbaca -> "" (paling lama).
    static String stempelDariNamaBackup(String nama) {
        if (nama == null) {
            return "";
        }
        int awal = -1;
        for (int i = 0; i < nama.length(); i++) {
            char c = nama.charAt(i);
            if (c >= '0' && c <= '9') {
                awal = i;
                break;
            }
        }
        if (awal < 0) {
            return "";
        }
        int akhir = awal;
        while (akhir < nama.length() && akhir - awal < 19) {
            char c = nama.charAt(akhir);
            if ((c >= '0' && c <= '9') || c == '-') {
                akhir++;
            } else {
                break;
            }
        }
        return nama.substring(awal, akhir);
    }

    // Audit 2820: urutan dari stempel pembuatan di nama
    // (bukan lastModified - jam STB yang mundur membuat
    // backup baru bercap lama). Audit 3036: yang
    // dibandingkan stempelnya, BUKAN nama utuh - nama
    // utuh membuat semua db-backup-* selalu menang atas
    // backup-telegram-* ('d' > 'b') apa pun umurnya,
    // sehingga salinan lokal backup Telegram terhapus
    // semua begitu backup lokal mencapai batas simpan.
    static int bandingBackupTerbaru(String namaA, long ubahA,
            String namaB, long ubahB) {
        int byCap = stempelDariNamaBackup(namaB)
                .compareTo(stempelDariNamaBackup(namaA));
        if (byCap != 0) {
            return byCap;
        }
        int byNama = namaB.compareTo(namaA);
        if (byNama != 0) {
            return byNama;
        }
        return Long.compare(ubahB, ubahA);
    }

    static File caAktif(File internal, File lama) {
        if (internal != null && internal.isFile()) {
            return internal;
        }
        return lama;
    }

    static File pilihCaKirim(File tercatat, File internal, File lama) {
        if (tercatat != null && tercatat.isFile()) {
            return tercatat;
        }
        return caAktif(internal, lama);
    }

    public static String kirimCa(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
        String chat = Util.amanTrim(amanString(sp, KEY_TG_CHAT, ""));
        if (token.isEmpty() || chat.isEmpty()) {
            throw new IOException("Bot token / chat ID belum diisi.");
        }
        String dataDir = amanString(sp, ServerService.KEY_DATA_DIR,
                ServerService.dataDirBawaanSegar());
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        String dirTls = amanString(sp, ServerService.KEY_TLS_DIR, "");
        File tercatat = (dirTls == null || dirTls.trim().isEmpty())
                ? null : new File(dirTls, "ca.pem");
        File ca = pilihCaKirim(tercatat, new File(ctx.getFilesDir(), "tls/ca.pem"),
                new File(dataDir, "tls/ca.pem"));
        if (ca == null || !ca.isFile()) {
            throw new IOException("CA belum ada. Tekan Start dulu agar CA dibuat.");
        }
        File tmp = siapkanFileKirimCa(ca, ctx.getCacheDir(), stempelUnik());
        java.util.List<String> gagalCa = new java.util.ArrayList<>();
        int terkirimCa = 0;
        try {
            if (!semuaChatAman(chat)) {
                throw new IOException("Chat ID Telegram tidak valid"
                        + " - periksa pengaturan bot.");
            }
            java.util.List<String> tujuanCa = daftarChatTujuan(chat);
            String fileIdCa = null;
            for (int ci = 0; ci < tujuanCa.size(); ci++) {
                try {
                    String resp = null;
                    if (fileIdCa != null) {
                        try {
                            resp = kirimDokumenById(ctx, token, tujuanCa.get(ci),
                                    fileIdCa);
                        } catch (Exception eById) {
                            // Audit 1018: sama seperti situs by-id
                            // backup — tanpa ID mentah, galat teredaksi.
                            ServerService.catatLog("[tg] Kirim CA by-id gagal ke "
                                    + "tujuan ke-" + (ci + 1) + " ("
                                    + redaksiDetailGalat(eById.getMessage())
                                    + ") - coba unggah penuh.");
                            resp = null;
                        }
                    }
                    if (resp == null) {
                        resp = uploadTelegram(ctx, token, tujuanCa.get(ci), tmp);
                        fileIdCa = fileIdBerikutnya(fileIdCa, resp);
                    }
                    terkirimCa++;
                } catch (Exception e) {
                    String pesan = e.getMessage();
                    // Audit 1029: tanpa ID chat mentah / pesan
                    // mentah, pola yang sama seperti gagalChat.
                    gagalCa.add("tujuan ke-" + (ci + 1) + ": "
                            + redaksiDetailGalat(
                                    pesan == null ? e.toString() : pesan));
                }
            }
            if (terkirimCa == 0) {
                throw new IOException("Kirim CA gagal ke semua chat ("
                        + gagalCa.size() + "/" + tujuanCa.size() + "): "
                        + gabungGagalChat(gagalCa));
            }
        } finally {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
        }
        String peringatanCa = gagalCa.isEmpty() ? ""
                : " (sebagian chat gagal: " + gabungGagalChat(gagalCa) + ")";
        return "CA terkirim (" + tmp.getName() + "). Di HP tujuan: pakai file"
                + " TERBARU ini lalu install sebagai CA certificate (tanpa private key)."
                + " File ca lama di riwayat chat tak berlaku lagi setelah reset."
                + peringatanCa;
    }

    static File siapkanFileKirimCa(File caAktif, File dirCache, String timestamp)
            throws Exception {
        if (caAktif == null || !caAktif.isFile()) {
            throw new IOException("CA belum ada. Tekan Start dulu agar CA dibuat.");
        }
        if (dirCache == null) {
            throw new IOException("Folder cache tak valid.");
        }
        if (!dirCache.exists() && !dirCache.mkdirs()) {
            throw new IOException("Folder cache tak bisa dibuat.");
        }
        File tujuan = new File(dirCache, TlsCert.namaBackupCa(timestamp));
        copyFile(caAktif, tujuan);
        return tujuan;
    }

    public static String backupCaKeStorage(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String dataDir = amanString(sp, ServerService.KEY_DATA_DIR,
                ServerService.dataDirBawaanSegar());
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        String dirTls = amanString(sp, ServerService.KEY_TLS_DIR, "");
        File tercatat = (dirTls == null || dirTls.trim().isEmpty())
                ? null : new File(dirTls, "ca.pem");
        File ca = pilihCaKirim(tercatat, new File(ctx.getFilesDir(), "tls/ca.pem"),
                new File(dataDir, "tls/ca.pem"));
        if (ca == null || !ca.isFile()) {
            throw new IOException("CA belum ada. Tekan Start dulu agar CA dibuat.");
        }
        File tujuan = TlsCert.salinCaKeStorage(ca, new File(dataDir), stempelUnik());
        return "CA dibackup ke storage: " + tujuan.getAbsolutePath()
                + " (file publik, tanpa private key). Salin ke HP lain lalu install"
                + " sebagai CA certificate.";
    }

    public static String resetSertifikat(Context ctx) throws Exception {

        // Audit 2778: tolak saat Start berjalan (lihat
        // ServerService.startSedangBerjalan).
        if (ServerService.startSedangBerjalan()) {
            throw new IOException("Start sedang berjalan - tunggu sampai"
                    + " selesai, lalu reset sertifikat.");
        }
        // Audit 3042: tolak saat restore berjalan - reset di
        // tengah restore menghapus CA yang sedang dipulihkan
        // (potretTls membaca folder kosong) dan Start sesudahnya
        // membuat CA baru yang memutus semua klien.
        if (restoreJalan()) {
            throw new IOException("Restore sedang berjalan - tunggu sampai"
                    + " selesai, lalu reset sertifikat.");
        }
        ServerService.kunciData();
        try {

            if (ServerService.isProcessAlive()) {
                throw new IOException("Server masih berjalan (HTTPS) - Stop dulu,"
                        + " lalu reset agar health check tak salah menilai.");
            }
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String dataDir = amanString(sp, ServerService.KEY_DATA_DIR,
                    ServerService.dataDirBawaanSegar());
            if (dataDir == null || dataDir.trim().isEmpty()) {
                dataDir = ServerService.dataDirBawaanSegar();
            }
            String dirTls = amanString(sp, ServerService.KEY_TLS_DIR, "");
            int hapus = TlsCert.resetTls(new File(ctx.getFilesDir(), "tls"))
                    + TlsCert.resetTls(new File(dataDir, "tls"));
            // Audit 2885: sisa sinkron (bak/tmp) ikut
            // dibersihkan - tanpa ini rekonsiliasi start
            // membangkitkan lagi CA yang baru direset.
            File bakSinkron = new File(ctx.getFilesDir(), "tls-sinkron-bak");
            File tmpSinkron = new File(ctx.getFilesDir(), "tls-sinkron-tmp");
            hapus += TlsCert.resetTls(bakSinkron)
                    + TlsCert.resetTls(tmpSinkron);
            hapusPohon(bakSinkron);
            hapusPohon(tmpSinkron);
            if (dirTls != null && !dirTls.trim().isEmpty()) {
                hapus += TlsCert.resetTls(new File(dirTls));
            }
            sp.edit().remove(ServerService.KEY_TLS_DIR).apply();
            if (hapus == 0) {
                throw new IOException("Sertifikat belum ada, tak ada yang di-reset.");
            }
            return "Sertifikat di-reset (" + hapus + " file dihapus)."
                    + " Tekan Start untuk membuat CA baru, lalu install ulang CA"
                    + " di semua HP (Bagikan CA / /ca / backup storage).";
        } finally {
            ServerService.lepasKunciData();
        }
    }

    static final long BATAS_UPLOAD_TELEGRAM = 48L * 1024 * 1024;

    static boolean chatIdAman(String chat) {
        return Util.chatTunggalValid(chat);
    }

    static String sanitasiNamaFile(String nama) {
        if (nama == null || nama.trim().isEmpty()) {
            return "backup.zip";
        }
        String n = new java.io.File(nama.trim()).getName();
        n = n.replace("\r", "").replace("\n", "").replace("\"", "").replace(";", "");
        n = n.replace("/", "_").replace("\\", "_");
        if (n.isEmpty() || n.equals(".") || n.equals("..")) {
            return "backup.zip";
        }
        if (n.length() <= 120) {
            return n;
        }
        int potong = n.length() - 120;

        if (Character.isLowSurrogate(n.charAt(potong))
                && Character.isHighSurrogate(n.charAt(potong - 1))) {
            potong++;
        }
        return n.substring(potong);
    }

    private static String uploadTelegram(Context ctx, String token, String chatId, File file)
            throws Exception {
        if (file == null || !file.isFile()) {
            throw new java.io.IOException("File backup tidak ditemukan.");
        }
        if (file.length() > BATAS_UPLOAD_TELEGRAM) {
            throw new java.io.IOException("File backup terlalu besar untuk Telegram"
                    + " (>48 MB). Ambil manual via Settings > Backup DB.");
        }

        if (!chatIdAman(chatId)) {
            throw new java.io.IOException("Chat ID Telegram tidak valid"
                    + " - periksa pengaturan bot.");
        }

        final java.net.URL tujuanKirim;
        try {
            tujuanKirim = new URL(TG_API + token + "/sendDocument");
            String hostKirim = tujuanKirim.getHost();
            if (!Util.hostTelegramAman(hostKirim)) {
                throw new java.io.IOException("Host Telegram tidak aman: " + hostKirim);
            }
        } catch (java.io.IOException e) {
            throw e;
        } catch (Exception e) {
            throw new java.io.IOException("URL Telegram tidak valid.");
        }
        for (int percobaan = 0; percobaan < 2; percobaan++) {
            HttpURLConnection conn = null;
            // Audit 2880: pengawas tenggat unggah - putus
            // koneksi dari benang lain adalah satu-satunya
            // cara menghentikan tulis yang macet total.
            final boolean[] unggahSelesai = {false};
            Thread pengawas = null;
            try {
                conn = (HttpURLConnection) tujuanKirim.openConnection();
                final HttpURLConnection connAwasi = conn;
                pengawas = new Thread(() -> {
                    try {
                        Thread.sleep(batasUnggahMs(file.length()));
                    } catch (InterruptedException ie) {
                        return;
                    }
                    if (!unggahSelesai[0]) {
                        try {
                            connAwasi.disconnect();
                        } catch (Exception ignored) {
                        }
                    }
                }, "vw-tg-unggah-anjing");
                pengawas.setDaemon(true);
                pengawas.start();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(20000);

                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(false);

                conn.setChunkedStreamingMode(0);
                HttpsCompat.apply(conn, ctx);
                String boundary;
                try {
                    byte[] acakB = new byte[8];
                    SECURE_RANDOM.nextBytes(acakB);
                    boundary = "----vw" + Updater.toHex(acakB) + "bound";
                } catch (Exception e) {

                    boundary = "----vw"
                            + java.util.UUID.randomUUID().toString().replace("-", "")
                            + "bound";
                }
                conn.setRequestProperty("Content-Type",
                        "multipart/form-data; boundary=" + boundary);

                try (OutputStream os = conn.getOutputStream()) {
                    tulisAscii(os, "--" + boundary + "\r\n");
                    tulisAscii(os, "Content-Disposition: form-data; name=\"chat_id\"\r\n\r\n");
                    tulisAscii(os, chatId + "\r\n");
                    tulisAscii(os, "--" + boundary + "\r\n");
                    tulisAscii(os, "Content-Disposition: form-data; name=\"document\"; filename=\""
                            + sanitasiNamaFile(file.getName()) + "\"\r\n");
                    tulisAscii(os, "Content-Type: application/octet-stream\r\n\r\n");
                    try (FileInputStream fis = new FileInputStream(file)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = fis.read(buf)) != -1) {
                            os.write(buf, 0, n);
                        }
                    }
                    tulisAscii(os, "\r\n--" + boundary + "--\r\n");
                    os.flush();
                }

                // Audit 1681: fase respons dipisah seperti
                // kirimDokumenById (Audit 1663/1679) — kegagalan
                // baca respons sesudah berkas terunggah utuh dan
                // 200 tak terkonfirmasi itu ambigu: kembalikan ""
                // (dianggap terkirim) agar chat tak divonis gagal
                // dan putaran berikutnya tak mengunggah ulang ke
                // semua chat. Penolakan redirect = respons
                // terbaca = gagal pasti.
                int code;
                String sb;
                try {
                    tolakRedirectTelegram(conn);
                    code = conn.getResponseCode();
                    sb = bacaResponsTelegram(conn, code);
                } catch (IOException eBaca) {
                    String m = eBaca.getMessage();
                    if (m != null && m.startsWith("Redirect Telegram ditolak")) {
                        throw eBaca;
                    }
                    logTgFailure("unggah (respons tak terbaca)", -1,
                            String.valueOf(eBaca.getMessage()));
                    return "";
                }
                if (code == 429 && percobaan == 0) {
                    tungguLimitTelegram("Unggah kena limit Telegram", sb);
                    continue;
                }
                if (code == 200) {
                    if (TgBot.responsOk(sb)) {
                        return sb;
                    }
                    logTgFailure("unggah (200 tak terkonfirmasi)", code, sb);
                    return "";
                }
                throw new IOException("Telegram "
                        + TgBot.ringkasGalatTelegram(sb, code));
            } finally {
                unggahSelesai[0] = true;
                if (pengawas != null) {
                    pengawas.interrupt();
                }
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        throw new IOException("Telegram tetap membatasi unggahan.");
    }

    // Audit 2880: tenggat total satu percobaan unggah -
    // dasar 120 detik + jatah alir 16 KB/detik dari
    // ukuran berkas, dibatasi 30 menit.
    static long batasUnggahMs(long ukuran) {
        long ms = 120_000L + Math.max(0L, ukuran) / 16L;
        return Math.min(ms, 30L * 60_000L);
    }

    // Audit 793: file_id yang dipakai untuk chat berikutnya — hasil ekstrak
    // respons unggahan barusan bila sah, selain itu yang sudah dikenal.
    static String fileIdBerikutnya(String dikenal, String respons) {
        String fid = extractFileId(respons);
        if (fid != null && !fid.isEmpty()) {
            return fid;
        }
        return dikenal;
    }

    static String paramDokumenById(String chatId, String fileId)
            throws Exception {
        return "chat_id=" + URLEncoder.encode(chatId, "UTF-8")
                + "&document=" + URLEncoder.encode(fileId, "UTF-8");
    }

    private static String kirimDokumenById(Context ctx, String token,
                                           String chatId, String fileId)
            throws Exception {
        if (!chatIdAman(chatId)) {
            throw new java.io.IOException("Chat ID Telegram tidak valid"
                    + " - periksa pengaturan bot.");
        }
        if (fileId == null || fileId.isEmpty()) {
            throw new java.io.IOException("file_id backup kosong.");
        }
        byte[] body = paramDokumenById(chatId, fileId)
                .getBytes(StandardCharsets.UTF_8);
        for (int percobaan = 0; percobaan < 2; percobaan++) {
            HttpURLConnection conn = null;
            try {
                conn = bukaPostTelegram(ctx, TG_API + token + "/sendDocument",
                        body, "application/x-www-form-urlencoded", 20000, 60000);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
                // Audit 1663: fase respons dipisah — kegagalan
                // membaca respons (kode/badan) sesudah permintaan
                // terkirim itu ambigu: dokumen bisa sudah
                // terkirim. Kembalikan "" (dianggap terkirim,
                // BUKAN null) agar pemanggil tidak menjalankan
                // unggahan penuh yang menggandakan dokumen —
                // sekelas Audit 1647/1655. Kode galat yang
                // terbaca utuh tetap gagal pasti (lempar).
                // Audit 1679: tolakRedirect ikut di dalam
                // bungkus — ia memanggil getResponseCode (itulah
                // pembacaan respons pertama); penolakannya
                // sendiri berarti respons TERBACA (kode redirect
                // terbaca utuh) sehingga gagal pasti, dibedakan
                // dari kegagalan baca jaringan yang ambigu.
                int code;
                String sb;
                try {
                    tolakRedirectTelegram(conn);
                    code = conn.getResponseCode();
                    sb = bacaResponsTelegram(conn, code);
                } catch (java.io.IOException eBaca) {
                    String m = eBaca.getMessage();
                    if (m != null && m.startsWith("Redirect Telegram ditolak")) {
                        throw eBaca;
                    }
                    logTgFailure("kirim by-id (respons tak terbaca)", -1,
                            String.valueOf(eBaca.getMessage()));
                    return "";
                } catch (Exception eBaca) {
                    logTgFailure("kirim by-id (respons tak terbaca)", -1,
                            String.valueOf(eBaca.getMessage()));
                    return "";
                }
                if (code == 429 && percobaan == 0) {
                    tungguLimitTelegram("Kirim by-id kena limit Telegram", sb);
                    continue;
                }
                if (code == 200) {
                    if (TgBot.responsOk(sb)) {
                        return sb;
                    }
                    // 200 berbadan tak terkonfirmasi: server
                    // memproses; jangan gandakan.
                    logTgFailure("kirim by-id (200 tak terkonfirmasi)", code, sb);
                    return "";
                }
                throw new IOException("Telegram "
                        + TgBot.ringkasGalatTelegram(sb, code));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        throw new IOException("Telegram tetap membatasi pengiriman.");
    }

    static String extractFileId(String body) {
        if (body != null) {
            try {
                JSONObject hasil = new JSONObject(body).optJSONObject("result");
                JSONObject dokumen = hasil != null ? hasil.optJSONObject("document") : null;
                String dariJson = dokumen != null ? dokumen.optString("file_id", "") : "";
                if (dariJson != null && !dariJson.isEmpty()) {
                    return dariJson;
                }
            } catch (Exception ignored) {
            }
        }
        return extractFileIdManual(body);
    }

    private static String extractFileIdManual(String body) {
        try {
            int doc = body.indexOf("\"document\":{");
            if (doc < 0) {
                // Audit 3139 (tindak lanjut): tanpa objek document,
                // cari file_id pertama di seluruh badan seperti
                // dulu - respons result.file_id (dipakai
                // fileIdBerikutnya) tak punya document; cabang
                // ini sempat kembali "" dan mematahkan batch
                // (CI maraton 27: fileIdBatch_... gagal).
                int start = body.indexOf("\"file_id\":\"", 0);
                if (start < 0) {
                    return "";
                }
                start += "\"file_id\":\"".length();
                int end = body.indexOf('"', start);
                if (end < 0) {
                    return "";
                }
                return body.substring(start, end);
            }
            // Audit 3139: cari file_id HANYA di dalam objek
            // document dan HANYA anak langsungnya (kedalaman 1).
            // Tanpa batas, file_id pertama sesudah document -
            // milik thumb (kedalaman 2) atau objek saudara
            // sesudah document tertutup - ikut terambil.
            int i = doc + "\"document\":".length();
            int kedalaman = 0;
            boolean diString = false;
            while (i < body.length()) {
                char c = body.charAt(i);
                if (diString) {
                    if (c == '\\') {
                        i += 2;
                        continue;
                    }
                    if (c == '"') {
                        diString = false;
                    }
                    i++;
                    continue;
                }
                if (c == '"') {
                    if (kedalaman == 1
                            && body.startsWith("\"file_id\":\"", i)) {
                        int start = i + "\"file_id\":\"".length();
                        int end = body.indexOf('"', start);
                        if (end < 0) {
                            return "";
                        }
                        return body.substring(start, end);
                    }
                    diString = true;
                    i++;
                    continue;
                }
                if (c == '{') {
                    kedalaman++;
                } else if (c == '}') {
                    kedalaman--;
                    if (kedalaman == 0) {
                        return "";
                    }
                }
                i++;
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    // Audit 1727: file_id Telegram hanya berlaku untuk bot yang
    // menerbitkannya, jadi penanda backup terakhir mencatat id bot
    // pemiliknya. Penanda warisan (tanpa id) atau token yang id-nya
    // tak terbaca TIDAK dianggap milik bot lain — pola yang sama
    // dengan penjaga offset per-bot (Audit 779).
    static boolean penandaBotLain(String idPenanda, String idKini) {
        return idPenanda != null && idKini != null
                && !idPenanda.isEmpty() && !idKini.isEmpty()
                && !idPenanda.equals(idKini);
    }

    // Audit 1754: stempel waktu backup terakhir hanya memenuhi
    // kuota harian bot yang membuatnya - bagi bot lain nilainya
    // dianggap belum pernah backup (0), sejajar ikatan penanda
    // berkas Audit 1727.
    static long stempelEfektif(long last, String idPenanda, String idKini) {
        return penandaBotLain(idPenanda, idKini) ? 0 : last;
    }

    // Audit 3346: dest tanpa direktori induk membuat
    // getParentFile() null — tmp unduh lalu jatuh ke direktori
    // kerja proses (atau gagal buka di sana) dan fsync
    // direktori diam-diam dilewati; tolak di awal dengan
    // IOException yang menjelaskan masalahnya, bukan galat
    // membingungkan di tengah unduh.
    static void validasiDestUnduh(File dest) throws IOException {
        if (dest == null || dest.getParentFile() == null) {
            throw new IOException("Tujuan unduhan backup tidak valid"
                    + " - dest harus menyertakan direktori induk.");
        }
    }

    public static String downloadLastBackup(Context ctx, File dest) throws Exception {
        validasiDestUnduh(dest);
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
        String token = Util.amanTrim(amanString(sp, KEY_TG_TOKEN, ""));
        String fileId = amanString(sp, KEY_TG_LAST_FILE, "");
        String name = amanString(sp, KEY_TG_LAST_NAME, "backup.zip");
        if (token.isEmpty() || fileId.isEmpty()) {
            throw new IOException("Belum ada backup terkirim dari app ini.");
        }
        // Audit 1727: penanda milik bot lain tak akan pernah bisa
        // diunduh bot ini (getFile selalu HTTP 400) — sampaikan
        // sebab sebenarnya, bukan galat Telegram generik.
        if (penandaBotLain(amanString(sp, KEY_TG_LAST_BOT_ID, ""),
                TgBot.idBotDariToken(token))) {
            throw new IOException("Belum ada backup terkirim dari bot ini"
                    + " - backup terakhir dibuat dengan bot lain."
                    + " Kirim /backup dulu dengan bot ini.");
        }
        String path = getFilePath(ctx, token, fileId);
        HttpURLConnection conn = null;
        try {
            conn = bukaFileTelegram(ctx,
                    "https://api.telegram.org/file/bot" + token + "/" + path,
                    20000, 120000);
            int code = conn.getResponseCode();
            if (code == 429) {
                String sb429 = bacaResponsTelegram(conn, code);
                conn.disconnect();
                conn = null;
                Thread.sleep(jedaRetryAfterMs(sb429));
                conn = bukaFileTelegram(ctx,
                        "https://api.telegram.org/file/bot" + token + "/" + path,
                        20000, 120000);
                code = conn.getResponseCode();
            }
            if (code != 200) {
                throw new IOException("Unduh backup gagal (Telegram HTTP " + code + ")");
            }
            // Audit 3744: tmp unduhan dulu bernama terprediksi
            // (<dest>.tmp) dan dibuka non-eksklusif - symlink
            // yang ditanam di folder backups bersama diikuti,
            // isi unduhan ditulis ke targetnya, lalu rename
            // memindahkan symlink jadi dest. Cermin tmp
            // enkripsi Audit 3520: nama unik acak +
            // createNewFile eksklusif.
            File tmpUnduh = null;
            for (int coba = 0; coba < 8 && tmpUnduh == null; coba++) {
                String unik = Long.toHexString(System.nanoTime())
                        + Long.toHexString(SECURE_RANDOM.nextLong());
                File calon = new File(dest.getParentFile(),
                        namaTmpUnduh(dest.getName(), unik));
                if (calon.createNewFile()) {
                    tmpUnduh = calon;
                }
            }
            if (tmpUnduh == null) {
                throw new IOException(
                        "Berkas sementara unduhan tak bisa dibuat.");
            }
            try (InputStream in = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(tmpUnduh)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                long total = 0;
                long mulaiUnduh = android.os.SystemClock.elapsedRealtime();
                while ((n = in.read(buf)) != -1) {
                    total += n;

                    // Audit 2987: tenggat TOTAL - timeout
                    // per baca saja tak menghentikan koneksi
                    // merayap yang menetes < 120 dtk sekali.
                    if (unduhRestoreKedaluwarsa(mulaiUnduh,
                            android.os.SystemClock.elapsedRealtime())) {
                        throw new IOException("Unduh backup terlalu lama"
                                + " (>30 menit) - dibatalkan.");
                    }
                    if (total > Util.BATAS_UNZIP_RESTORE) {
                        throw new IOException("Backup terlalu besar (>200 MB)"
                                + " - unduhan dibatalkan.");
                    }
                    fos.write(buf, 0, n);
                }
                fos.getFD().sync();
            } catch (Exception e) {
                try {
                    tmpUnduh.delete();
                } catch (Exception ignored) {
                }
                throw e;
            }
            if (!tmpUnduh.renameTo(dest)) {
                try {
                    dest.delete();
                } catch (Exception ignored) {
                }
                if (!tmpUnduh.renameTo(dest)) {
                    try {
                        tmpUnduh.delete();
                    } catch (Exception ignored) {
                    }
                    throw new IOException("Gagal menyimpan backup unduhan.");
                }
            }
            TlsCert.fsyncDirektori(dest.getParentFile());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return name;
    }

    // Audit 2987: tenggat total unduh restore.
    static final long BATAS_UNDUH_RESTORE_MS = 30L * 60 * 1000;

    static boolean unduhRestoreKedaluwarsa(long mulaiElapsed, long kiniElapsed) {
        return mulaiElapsed > 0 && kiniElapsed - mulaiElapsed > BATAS_UNDUH_RESTORE_MS;
    }

    private static String getFilePath(Context ctx, String token, String fileId) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int percobaan = 0; ; percobaan++) {
            HttpURLConnection conn = null;
            sb.setLength(0);
            try {

                byte[] body = ("file_id=" + URLEncoder.encode(fileId, "UTF-8"))
                        .getBytes(StandardCharsets.UTF_8);
                conn = bukaPostTelegram(ctx,
                        "https://api.telegram.org/bot" + token + "/getFile", body,
                        "application/x-www-form-urlencoded", 15000, 15000);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
                tolakRedirectTelegram(conn);
                int code = conn.getResponseCode();
                if (code == 429 && percobaan == 0) {
                    sb.append(bacaResponsTelegram(conn, code));
                    Thread.sleep(jedaRetryAfterMs(sb.toString()));
                    continue;
                }
                if (code != 200) {
                    throw new IOException("getFile gagal (Telegram HTTP " + code + ")");
                }
                sb.append(bacaResponsTelegram(conn, code));
                break;
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        String hasil = parseFilePathTelegram(sb.toString());
        if (hasil == null || hasil.isEmpty()) {
            throw new IOException("file_path tidak ditemukan");
        }
        if (!filePathTelegramAman(hasil)) {
            throw new IOException("file_path tidak aman - unduhan dibatalkan.");
        }

        long ukuran = fileSizeDariRespons(sb.toString());
        if (!bolehUnduhUlangTelegram(ukuran)) {
            throw new IOException("Backup terlalu besar (" + humanBytes(ukuran)
                    + " > 20 MB) - Bot API Telegram tak bisa mengunduhnya kembali."
                    + " Unduh file backup manual dari chat Telegram, lalu restore"
                    + " lokal via Settings.");
        }
        if (ukuran > 0) {
            try {
                java.io.File cache = ctx.getCacheDir();
                if (cache != null) {
                    long sisa = freeBytes(ctx, cache.getAbsolutePath());
                    if (sisa < 0) {
                        // Audit 2881: cek dilewati tercatat.
                        ServerService.catatLog("[tg] Cek ruang unduhan tak"
                                + " bisa dilakukan (ruang bebas tak terbaca)"
                                + " - cek dilewati.");
                    }
                    if (sisa >= 0 && ukuran > sisa) {
                        throw new IOException("Storage kurang (butuh "
                                + humanBytes(ukuran) + ", sisa " + humanBytes(sisa)
                                + ") - unduhan dibatalkan.");
                    }
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception ignored) {
            }
        }
        return hasil;
    }

    static boolean filePathTelegramAman(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        if (path.startsWith("/") || path.contains("..") || path.contains("\\")) {
            return false;
        }

        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
            if (c == '?' || c == '#' || c == '%' || c == ':' || c == '@'
                    || c == '&' || c == '=' || c == '+' || c == ' ') {
                return false;
            }
        }
        return true;
    }

    static String parseFilePathTelegram(String body) {
        // Audit 1115: pemindai manual seperti fileSizeDariRespons
        // (Audit 1008) — versi JSONObject tak bisa diuji JVM karena
        // org.json android.jar adalah stub yang melempar, sehingga
        // di uji selalu mengembalikan "" dan perilakunya tak
        // terkunci. Semantik dipertahankan: gerbang "ok" wajib
        // benar, lalu nilai "file_path" (string diurai escape-nya;
        // nilai bukan-string dipaksa teks seperti optString).
        if (body == null || body.isEmpty()) {
            return "";
        }
        if (!telegramOkBenar(body)) {
            return "";
        }
        // Audit 1142: pencarian "file_path" dibatasi di dalam
        // objek "result" (semantik optJSONObject lama) — dulu
        // kemunculan pertama di seluruh body yang menang.
        int rentangAwal = -1;
        int rentangAkhir = -1;
        String kunciResult = "\"result\"";
        int dariR = 0;
        while (true) {
            int iR = body.indexOf(kunciResult, dariR);
            if (iR < 0) {
                break;
            }
            int jR = iR + kunciResult.length();
            while (jR < body.length()
                    && Character.isWhitespace(body.charAt(jR))) {
                jR++;
            }
            if (jR >= body.length() || body.charAt(jR) != ':') {
                dariR = iR + 1;
                continue;
            }
            if (kedalamanPada(body, iR) != 1) {
                dariR = iR + 1;
                continue;
            }
            jR++;
            while (jR < body.length()
                    && Character.isWhitespace(body.charAt(jR))) {
                jR++;
            }
            if (jR >= body.length() || body.charAt(jR) != '{') {
                return "";  // result bukan objek
            }
            rentangAwal = jR;
            int dalamR = 0;
            boolean diStrR = false;
            for (int kR = jR; kR < body.length(); kR++) {
                char cR = body.charAt(kR);
                if (diStrR) {
                    if (cR == '\\') {
                        kR++;
                    } else if (cR == '"') {
                        diStrR = false;
                    }
                } else if (cR == '"') {
                    diStrR = true;
                } else if (cR == '{') {
                    dalamR++;
                } else if (cR == '}') {
                    dalamR--;
                    if (dalamR == 0) {
                        rentangAkhir = kR;
                        break;
                    }
                }
            }
            if (rentangAkhir < 0) {
                return "";  // objek result tak tertutup
            }
            break;
        }
        if (rentangAwal < 0) {
            return "";  // tak ada objek result
        }
        // Audit 1177: hanya file_path anggota LANGSUNG result
        // yang sah — kedalaman posisi kuncinya harus sama
        // dengan kedalaman isi result; yang bersarang di
        // objek/array di dalam result bukan milik result
        // (org.json lama hanya membaca anggota langsung).
        // Audit 1179: acuan kedalaman adalah ISI result —
        // posisi tepat SESUDAH '{' result (rentangAwal
        // menunjuk pada '{' itu sendiri; memakainya mentah
        // membuat semua anggota langsung terlihat lebih
        // dalam dan fungsi selalu mengembalikan "").
        final int dalamResult = kedalamanPada(body, rentangAwal + 1);
        String kunci = "\"file_path\"";
        int dari = rentangAwal;
        while (true) {
            int i = body.indexOf(kunci, dari);
            if (i < 0 || i > rentangAkhir) {
                return "";
            }
            if (kedalamanPada(body, i) != dalamResult) {
                dari = i + 1;  // bersarang di dalam result; lanjut
                continue;
            }
            int j = i + kunci.length();
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= body.length() || body.charAt(j) != ':') {
                dari = i + 1;  // kemunculan bukan kunci nilai; lanjut
                continue;
            }
            j++;
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= body.length()) {
                return "";
            }
            if (body.charAt(j) == '"') {
                StringBuilder sb = new StringBuilder();
                int k = j + 1;
                while (k < body.length()) {
                    char c = body.charAt(k);
                    if (c == '\\' && k + 1 < body.length()) {
                        char e = body.charAt(k + 1);
                        switch (e) {
                            case 'n': sb.append('\n'); k += 2; break;
                            case 'r': sb.append('\r'); k += 2; break;
                            case 't': sb.append('\t'); k += 2; break;
                            case 'b': sb.append('\b'); k += 2; break;
                            case 'f': sb.append('\f'); k += 2; break;
                            case 'u':
                                // Audit 1142: escape \\u rusak =
                                // parse gagal total, seperti
                                // JSONTokener lama yang melempar —
                                // dulu huruf 'u' + sisa digit
                                // dimasukkan sebagai karakter biasa.
                                if (k + 5 < body.length()) {
                                    try {
                                        sb.append((char) Integer.parseInt(
                                                body.substring(k + 2, k + 6), 16));
                                        k += 6;
                                    } catch (NumberFormatException nfe) {
                                        return "";
                                    }
                                } else {
                                    return "";
                                }
                                break;
                            default: sb.append(e); k += 2; break;
                        }
                        continue;
                    }
                    if (c == '"') {
                        return sb.toString();
                    }
                    sb.append(c);
                    k++;
                }
                return "";  // string tak tertutup
            }
            // Nilai bukan string: optString lama memaksa ke teks.
            int k = j;
            while (k < body.length()
                    && body.charAt(k) != ',' && body.charAt(k) != '}') {
                k++;
            }
            String token = body.substring(j, k).trim();
            return "null".equals(token) ? "" : token;
        }
    }

    // Audit 1142: kedalaman kurung kurawal pada posisi tertentu
    // (sadar string) — kunci di kedalaman 1 adalah kunci level
    // atas objek JSON; kemunculan bersarang tak dihitung.
    static int kedalamanPada(String body, int pos) {
        int dalam = 0;
        boolean diString = false;
        for (int i = 0; i < pos && i < body.length(); i++) {
            char c = body.charAt(i);
            if (diString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    diString = false;
                }
            } else if (c == '"') {
                diString = true;
            } else if (c == '{') {
                dalam++;
            } else if (c == '}') {
                dalam--;
            }
        }
        return dalam;
    }

    static boolean telegramOkBenar(String body) {
        String kunci = "\"ok\"";
        int dari = 0;
        while (true) {
            int i = body.indexOf(kunci, dari);
            if (i < 0) {
                return false;
            }
            // Audit 1142: hanya "ok" level atas yang berlaku
            // (semantik optBoolean lama); "ok" bersarang di dalam
            // objek lain dilewati.
            if (kedalamanPada(body, i) != 1) {
                dari = i + 1;
                continue;
            }
            int j = i + kunci.length();
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= body.length() || body.charAt(j) != ':') {
                dari = i + 1;
                continue;
            }
            j++;
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            return body.startsWith("true", j)
                    || body.startsWith("\"true\"", j);
        }
    }

    static final long BATAS_UNDUH_TELEGRAM = 20L * 1024 * 1024;

    static boolean bolehUnduhUlangTelegram(long ukuran) {
        return ukuran < 0 || ukuran <= BATAS_UNDUH_TELEGRAM;
    }

    static long fileSizeDariRespons(String body) {
        // Audit 980: file_size bertipe string harus terbaca (dulu
        // lolos sebagai -1 sehingga gerbang 20 MB gugur) — toleran
        // Number dan String. Audit 1008: dibaca dengan pemindai
        // manual, BUKAN JSONObject — org.json pada android.jar
        // adalah stub di uji JVM (konstruktornya melempar) sehingga
        // versi JSONObject mengembalikan -1 di uji dan membuat
        // testDebugUnitTest merah walau di perangkat benar.
        if (body == null || body.isEmpty()) {
            return -1;
        }
        String kunci = "\"file_size\"";
        int dari = 0;
        while (true) {
            int i = body.indexOf(kunci, dari);
            if (i < 0) {
                return -1;
            }
            int j = i + kunci.length();
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= body.length() || body.charAt(j) != ':') {
                dari = i + 1;  // kemunculan bukan kunci nilai; lanjut
                continue;
            }
            j++;
            while (j < body.length()
                    && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= body.length()) {
                return -1;
            }
            String angka;
            if (body.charAt(j) == '"') {
                int k = body.indexOf('"', j + 1);
                if (k < 0) {
                    return -1;
                }
                angka = body.substring(j + 1, k).trim();
            } else {
                int k = j;
                while (k < body.length()) {
                    char d = body.charAt(k);
                    if ((d >= '0' && d <= '9') || d == '-') {
                        k++;
                    } else {
                        break;
                    }
                }
                angka = body.substring(j, k);
            }
            if (angka.isEmpty() || angka.length() > 19) {
                return -1;
            }
            try {
                return Long.parseLong(angka);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
    }

    public static boolean isEncrypted(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] magic = new byte[4];
            int off = 0;
            while (off < magic.length) {
                int n = fis.read(magic, off, magic.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            if (off != 4) {
                return false;
            }
            String magicStr = new String(magic, StandardCharsets.US_ASCII);
            return magicDikenal(magicStr);
        } catch (Exception e) {
            return false;
        }
    }

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public static void encryptFile(File in, File out, String pass) throws Exception {
        boolean sudahAda = out != null && out.exists();
        try {
            tulisTerenkripsi(in, out, pass);
        } catch (Exception e) {

            if (!sudahAda) {
                try {
                    out.delete();
                } catch (Exception ignored) {
                }
            }
            throw e;
        }
    }

    static String namaTmpEnkripsi(String namaOut, String unik) {
        return "vwtg-enc-" + unik + "-" + namaOut + ".tmp";
    }

    // Audit 3744: nama tmp unduhan unik per percobaan,
    // awalan vwtg-unduh- agar yatimnya ikut tersapu retensi.
    static String namaTmpUnduh(String namaDest, String unik) {
        return "vwtg-unduh-" + unik + "-" + namaDest + ".tmp";
    }

    private static void tulisTerenkripsi(File in, File out, String pass) throws Exception {
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        SECURE_RANDOM.nextBytes(salt);
        SECURE_RANDOM.nextBytes(iv);
        int iter = iterasiKdfBackup();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(deriveKey(pass, salt, true, iter), "AES"),
                new GCMParameterSpec(128, iv));

        // Audit 3520: tmp enkripsi berjalur prediktabel
        // (<nama>.enc.tmp) mengikuti symlink yang ditanam -
        // target tertimpa ciphertext dan gantiAtomik
        // memindahkan symlink jadi .enc. Cermin tmp dekripsi:
        // nama unik acak + createNewFile eksklusif, symlink
        // yang sudah ada membuat pembuatan gagal, bukan diikuti.
        File indukTmp = out.getAbsoluteFile().getParentFile();
        if (indukTmp == null) {
            throw new java.io.IOException("Path keluaran tidak valid.");
        }
        File tmp = null;
        for (int coba = 0; coba < 8 && tmp == null; coba++) {
            String unik = Long.toHexString(System.nanoTime())
                    + Long.toHexString(SECURE_RANDOM.nextLong());
            File calon = new File(indukTmp,
                    namaTmpEnkripsi(out.getName(), unik));
            if (calon.createNewFile()) {
                tmp = calon;
            }
        }
        if (tmp == null) {
            throw new java.io.IOException(
                    "Berkas sementara enkripsi tak bisa dibuat.");
        }
        try {
            try (FileInputStream fis = new FileInputStream(in);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(ENC_MAGIC_V3.getBytes(StandardCharsets.US_ASCII));
                fos.write(iterKeByte(iter));
                fos.write(salt);
                fos.write(iv);
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    byte[] o = c.update(buf, 0, n);
                    if (o != null && o.length > 0) {
                        fos.write(o);
                    }
                }
                fos.write(c.doFinal());
                fos.flush();

                try {
                    fos.getFD().sync();
                } catch (Exception ignored) {
                }
            }
            ServerService.gantiAtomik(tmp, out);
        } finally {

            if (tmp.exists()) {
                tmp.delete();
            }
        }
    }

    public static void decryptFile(File in, File out, String pass) throws Exception {
        boolean sudahAda = out != null && out.exists();
        try {
            decryptToFile(in, out, pass);
        } catch (Exception e) {

            if (!sudahAda) {
                try {
                    out.delete();
                } catch (Exception ignored) {
                }
            }
            throw e;
        }
    }

    static String magicEnkripsi(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] magic = new byte[4];
            readFully(fis, magic);
            String m = new String(magic, StandardCharsets.US_ASCII);
            if (magicDikenal(m)) {
                return m;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void decryptToFile(File in, File out, String pass) throws Exception {

        String magicAwal = magicEnkripsi(in);
        boolean baru = magicDikenal(magicAwal) && !ENC_MAGIC.equals(magicAwal);
        File induk = out.getParentFile();
        if (induk == null) {
            throw new java.io.IOException("Path keluaran tidak valid.");
        }

        String unik = Long.toHexString(System.nanoTime())
                + Long.toHexString(SECURE_RANDOM.nextLong());
        File tmp = new File(induk, PREFIX_DEC_TMP + unik + "-" + out.getName() + ".tmp");
        sapuTmpPlainBasi(induk, tmp.getName());
        try {
            tmp.delete();
        } catch (Exception ignored) {
        }
        try {
            try {
                decryptWithKdf(in, tmp, pass, true);
            } catch (javax.crypto.BadPaddingException e) {
                if (baru) {
                    throw e;
                }

                try {
                    tmp.delete();
                } catch (Exception ignored) {
                }
                // Audit 2791: jalur legasi ini hanya terjangkau
                // untuk format VWB1 (gerbang 'baru' di atas) -
                // dan kini TERCATAT, tak diam: KDF SHA1 100rb
                // iterasi jauh lebih lemah daripada standar
                // kini (SHA-256 600rb), pemilik layak tahu
                // backup lamanya yang sedang dibuka.
                ServerService.catatLog("[restore] Backup format lama"
                        + " (VWB1) dibuka dengan KDF legasi PBKDF2-SHA1"
                        + " - buat backup baru agar berpindah ke"
                        + " PBKDF2-SHA256 600rb iterasi.");
                decryptWithKdf(in, tmp, pass, false);
            }
            fsyncFile(tmp);
            ServerService.gantiAtomik(tmp, out);
        } catch (javax.crypto.BadPaddingException e) {
            // Audit 1686: kegagalan padding dari kedua percobaan
            // KDF berarti password salah atau berkas rusak —
            // bungkus dengan pesan berbahasa pengguna; pengecualian
            // mentahnya (sering null/asing) tak boleh jadi inti
            // pesan yang dirender ke pemilik.
            throw new java.io.IOException("Password backup salah atau"
                    + " berkas backup rusak - periksa password backup"
                    + " di pengaturan, lalu ulangi restore.", e);
        } finally {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
        }
    }

    static final String PREFIX_DEC_TMP = "vwtg-dec-";

    static final String PREFIX_PLAIN_TMP = "vwtg-plain-";

    static final long UMUR_DEC_TMP_MS = 10 * 60 * 1000L;

    static File berkasPlainSementara(File dir, String label, String akhiran) {
        String unik = Long.toHexString(System.nanoTime())
                + Long.toHexString(SECURE_RANDOM.nextLong());
        return new File(dir, PREFIX_PLAIN_TMP + label + "-" + unik + akhiran);
    }

    private static final java.util.Map<String, Long> CAP_DEPAN_TERLIHAT =
            new java.util.HashMap<String, Long>();

    static void resetCapDepanUntukUji() {
        synchronized (CAP_DEPAN_TERLIHAT) {
            CAP_DEPAN_TERLIHAT.clear();
        }
    }

    static boolean capDepanStabil(File f) {
        String kunci = f.getAbsolutePath();
        long cap = f.lastModified();
        synchronized (CAP_DEPAN_TERLIHAT) {
            Long terlihat = CAP_DEPAN_TERLIHAT.get(kunci);
            if (terlihat != null && terlihat.longValue() == cap) {
                CAP_DEPAN_TERLIHAT.remove(kunci);
                return true;
            }
            if (CAP_DEPAN_TERLIHAT.size() >= 128
                    && !CAP_DEPAN_TERLIHAT.containsKey(kunci)) {
                java.util.Iterator<String> it =
                        CAP_DEPAN_TERLIHAT.keySet().iterator();
                while (it.hasNext()) {
                    if (!new File(it.next()).exists()) {
                        it.remove();
                    }
                }
                if (CAP_DEPAN_TERLIHAT.size() >= 128) {
                    CAP_DEPAN_TERLIHAT.clear();
                }
            }
            CAP_DEPAN_TERLIHAT.put(kunci, Long.valueOf(cap));
            return false;
        }
    }

    static boolean layakSapuBasi(File f, long kini) {
        long umur = kini - f.lastModified();
        if (umur < 0) {
            umur = 0;
        }
        boolean stempelDiMasaDepan = f.lastModified() - kini >= UMUR_DEC_TMP_MS;
        return (umur >= UMUR_DEC_TMP_MS && f.isFile())
                || (stempelDiMasaDepan && f.isFile() && capDepanStabil(f));
    }

    static void sapuTmpPlainBasi(File dir, String... kecualikan) {
        if (dir == null) {
            return;
        }
        File[] isi;
        try {
            isi = dir.listFiles();
        } catch (Exception ignored) {
            return;
        }
        if (isi == null) {
            return;
        }
        long kini = System.currentTimeMillis();
        for (File f : isi) {
            try {
                String n = f.getName();
                boolean calon = (n.startsWith(PREFIX_DEC_TMP) && n.endsWith(".tmp"))
                        || n.startsWith(PREFIX_PLAIN_TMP);
                if (!calon) {
                    continue;
                }
                if (kecualikan != null && java.util.Arrays.asList(kecualikan).contains(n)) {
                    continue;
                }
                if (layakSapuBasi(f, kini)) {
                    f.delete();
                }
            } catch (Exception ignored) {
            }
        }
    }

    static void sapuZipPlainCacheBasi(File dir, String... kecualikan) {
        if (dir == null) {
            return;
        }
        File[] isi;
        try {
            isi = dir.listFiles();
        } catch (Exception ignored) {
            return;
        }
        if (isi == null) {
            return;
        }
        long kini = System.currentTimeMillis();
        for (File f : isi) {
            try {
                String n = f.getName();
                boolean calon = (n.startsWith("backup-telegram-")
                        || n.startsWith("vwtg-restore-bot-"))
                        && (n.endsWith(".zip") || n.endsWith(".zip.tmp"));
                if (!calon) {
                    continue;
                }
                if (kecualikan != null && java.util.Arrays.asList(kecualikan).contains(n)) {
                    continue;
                }
                if (layakSapuBasi(f, kini)) {
                    f.delete();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void fsyncFile(File f) {
        java.io.FileInputStream fis = null;
        try {
            fis = new java.io.FileInputStream(f);
            fis.getFD().sync();
        } catch (Exception ignored) {
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Exception ignored2) {
                }
            }
        }
    }

    private static void decryptWithKdf(File in, File out, String pass, boolean sha256)
            throws Exception {
        try {
            dekripsiSekali(in, out, pass, sha256, false);
        } catch (javax.crypto.BadPaddingException e) {
            if (!sha256) {
                throw e;
            }
            dekripsiSekali(in, out, pass, sha256, true);
        }
    }

    private static void dekripsiSekali(File in, File out, String pass, boolean sha256,
            boolean cadangan)
            throws Exception {
        try (FileInputStream fis = new FileInputStream(in);
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] magic = new byte[4];

            try {
                readFully(fis, magic);
            } catch (IOException e) {
                throw new IOException("File bukan backup terenkripsi");
            }
            String magicStr = new String(magic, StandardCharsets.US_ASCII);
            if (!magicDikenal(magicStr)) {
                throw new IOException("File bukan backup terenkripsi");
            }
            int iter = 100000;
            if (ENC_MAGIC_V3.equals(magicStr)) {

                byte[] iterB = new byte[4];
                readFully(fis, iterB);
                iter = byteKeIter(iterB);
                if (iter < PinCrypto.ITERASI_MINIMAL || iter > PinCrypto.MAKS_VERIFIKASI) {
                    throw new IOException("Iterasi KDF backup tak valid: " + iter);
                }
            }
            byte[] salt = new byte[16];
            byte[] iv = new byte[12];
            readFully(fis, salt);
            readFully(fis, iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(deriveKey(pass, salt, sha256, iter, cadangan), "AES"),
                    new GCMParameterSpec(128, iv));
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fis.read(buf)) != -1) {
                byte[] o = c.update(buf, 0, n);
                if (o != null && o.length > 0) {
                    fos.write(o);
                }
            }
            fos.write(c.doFinal());
        }
    }

    private static byte[] deriveKey(String pass, byte[] salt, boolean sha256, int iter)
            throws Exception {
        return deriveKey(pass, salt, sha256, iter, false);
    }

    private static byte[] deriveKey(String pass, byte[] salt, boolean sha256, int iter,
            boolean cadangan)
            throws Exception {
        if (cadangan) {
            if (!sha256) {
                throw new IllegalStateException("PBKDF2 cadangan hanya untuk SHA-256");
            }
            return PinCrypto.deriveCadangan(pass, salt, iter);
        }

        char[] chars = pass == null ? new char[0] : pass.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iter, 256);
        try {
            try {
                SecretKeyFactory f = SecretKeyFactory.getInstance(
                        sha256 ? "PBKDF2WithHmacSHA256" : "PBKDF2WithHmacSHA1");
                return f.generateSecret(spec).getEncoded();
            } catch (Exception e) {

                if (!sha256) {
                    throw e;
                }
                return PinCrypto.pbkdf2Manual(pass, salt, iter);
            }
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(chars, '\0');
        }
    }

    private static void readFully(FileInputStream fis, byte[] out) throws IOException {
        int off = 0;
        while (off < out.length) {
            int n = fis.read(out, off, out.length - off);
            if (n <= 0) {
                throw new IOException("File terenkripsi rusak");
            }
            off += n;
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean TUGAS_DATA_JALAN =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static boolean kunciBackup() {
        return TUGAS_DATA_JALAN.compareAndSet(false, true);
    }

    public static void lepasBackup() {
        TUGAS_DATA_JALAN.set(false);
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    static void tandaiRestoreMulai(Context ctx) {
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(KEY_RESTORE_TANDA,
                            System.currentTimeMillis()).commit();
        } catch (Exception ignored) {
            ServerService.catatLog("[tg] Gagal mencatat tanda mulai restore: " + ignored);
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    static void tandaiRestoreSelesai(Context ctx) {
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().remove(KEY_RESTORE_TANDA).commit();
        } catch (Exception ignored) {
            ServerService.catatLog("[tg] Gagal menghapus tanda selesai restore: " + ignored);
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    static void tandaiBackupTertunda(Context ctx) {
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_BACKUP_TERTUNDA, true).commit();
        } catch (Exception ignored) {
            ServerService.catatLog("[tg] Gagal mencatat tanda backup tertunda: " + ignored);
        }
    }

    static long tandaRestoreTersisa(Context ctx) {
        try {
            return amanLong(ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE), KEY_RESTORE_TANDA, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean RESTORE_JALAN =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static boolean kunciRestore() {
        boolean dapat = TUGAS_DATA_JALAN.compareAndSet(false, true);
        if (dapat) {
            RESTORE_JALAN.set(true);
        }
        return dapat;
    }

    public static void lepasRestore() {
        RESTORE_JALAN.set(false);
        TUGAS_DATA_JALAN.set(false);
    }

    public static boolean tugasDataJalan() {
        return TUGAS_DATA_JALAN.get();
    }

    public static boolean restoreJalan() {
        return RESTORE_JALAN.get();
    }

    static final class PindaiZip {
        final String config;
        final long ukuran;
        // Audit 3745: app-config.json ada tapi gagal dibaca
        // (mis. >1 MB) - pemanggil wajib memperingatkan
        // pengaturan tak diterapkan, bukan hilang diam-diam.
        final boolean configGagal;

        PindaiZip(String config, long ukuran) {
            this(config, ukuran, false);
        }

        PindaiZip(String config, long ukuran, boolean configGagal) {
            this.config = config;
            this.ukuran = ukuran;
            this.configGagal = configGagal;
        }
    }

    // Audit 3599: ekstraksi menolak nama ternormalisasi
    // yang sama dua kali, apa pun parser-nya.
    // Audit 3742: kunci dilipat sama seperti verifikasi -
    // tabrakan case-insensitive dan direktori-vs-berkas
    // ikut tertangkap di ekstraksi.
    static boolean entriEkstrakGanda(java.util.Set<String> terlihat,
            String nama) {
        return nama != null && terlihat != null
                && !terlihat.add(kunciEntriZipGanda(nama));
    }

    static PindaiZip pindaiZipRestore(File zip) {
        if (zip == null || !zip.isFile()) {
            return new PindaiZip(null, -1);
        }
        String config = null;
        boolean configGagal = false;
        long total = 0;
        int jumlahEntri = 0;
        byte[] bufPindai = new byte[64 * 1024];
        try (ZipFile zf = new ZipFile(zip)) {
            java.util.Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                // Audit 2823: tegakkan batas jumlah entri di
                // pindai juga - dulu hanya ekstraksi yang
                // menegakkannya, jadi zip ratusan ribu entri
                // memutar pindai lama sebelum ditolak.
                jumlahEntri++;
                if (jumlahEntri > Util.BATAS_JUMLAH_ENTRI) {
                    return new PindaiZip(config, -2, configGagal);
                }
                if (e.isDirectory()) {
                    continue;
                }
                boolean entriConfig = config == null && !configGagal
                        && "app-config.json".equals(
                                normalisasiEntriZip(e.getName()));
                // Audit 3745: gerbang ruang dulu percaya
                // ukuran deklarasi central directory - zip
                // berukuran bohong lolos gerbang lalu
                // ekstraksi gagal di tengah sesudah server
                // berhenti. Hitung byte NYATA tiap entri
                // (berbatas cap restore), deklarasi hanya
                // jalan pintas penolakan awal.
                if (e.getSize() > Util.BATAS_UNZIP_RESTORE) {
                    return new PindaiZip(config,
                            Util.BATAS_UNZIP_RESTORE + 1, configGagal);
                }
                try (java.io.InputStream in = zf.getInputStream(e)) {
                    if (entriConfig) {
                        // Audit 3745: config dibaca sambil
                        // menghitung byte nyata; lewat batas
                        // 1 MB dicatat gagal (bukan ditelan)
                        // dan sisa entri tetap dihitung.
                        java.io.ByteArrayOutputStream tampung =
                                new java.io.ByteArrayOutputStream();
                        boolean lewatBatas = false;
                        int n;
                        while ((n = in.read(bufPindai)) != -1) {
                            total += n;
                            if (total > Util.BATAS_UNZIP_RESTORE) {
                                return new PindaiZip(config,
                                        Util.BATAS_UNZIP_RESTORE + 1,
                                        true);
                            }
                            if (!lewatBatas) {
                                if (tampung.size() + n
                                        > BATAS_CONFIG_JSON) {
                                    lewatBatas = true;
                                } else {
                                    tampung.write(bufPindai, 0, n);
                                }
                            }
                        }
                        if (lewatBatas) {
                            configGagal = true;
                        } else {
                            config = new String(tampung.toByteArray(),
                                    StandardCharsets.UTF_8);
                        }
                    } else {
                        int n;
                        while ((n = in.read(bufPindai)) != -1) {
                            total += n;
                            if (total > Util.BATAS_UNZIP_RESTORE) {
                                return new PindaiZip(config,
                                        Util.BATAS_UNZIP_RESTORE + 1,
                                        configGagal);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            return new PindaiZip(config, -1, configGagal);
        }
        return new PindaiZip(config, total, configGagal);
    }

    // Audit 2996: pendeteksi peringatan TLS di pesan
    // hasil restore - pemanggil (toast) memakainya
    // untuk memilih kabar yang jujur.
    static boolean pesanRestoreAdaPeringatanTls(String msg) {
        return msg != null
                && (msg.contains("tidak dipasang karena")
                        || msg.contains("gagal dipasang")
                        || msg.contains("sinkron sertifikat ke salinan internal gagal")
                        || msg.contains("Potret pengaman TLS melewati"));
    }

    public static String restoreFromZip(Context ctx, File zip) throws Exception {

        // Audit 2778: tolak saat Start berjalan (lihat
        // ServerService.startSedangBerjalan).
        if (ServerService.startSedangBerjalan()) {
            throw new IOException("Start sedang berjalan - restore ditolak,"
                    + " coba lagi sesudah Start selesai.");
        }
        ServerService.kunciData();
        try {
            return restoreFromZipIsi(ctx, zip);
        } finally {
            ServerService.lepasKunciData();
        }
    }

    private static String restoreFromZipIsi(Context ctx, File zip) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String curDir = amanString(sp, ServerService.KEY_DATA_DIR,
                ServerService.dataDirBawaanSegar());
        if (curDir == null || curDir.trim().isEmpty()
                || !ServerService.dataDirAman(curDir)
                || !ServerService.dataDirKanonisAman(curDir)) {
            curDir = ServerService.dataDirBawaanSegar();
        }

        PindaiZip pindai = pindaiZipRestore(zip);
        JSONObject cfg = null;
        if (pindai.config != null) {
            try {
                cfg = new JSONObject(pindai.config);
            } catch (Exception ignored) {
            }
        }
        String dataDir = curDir;
        File dataFolder = new File(dataDir);
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        File dbFile = new File(dataFolder, "db.sqlite3");
        // Audit 3136: catat keberadaan DB sebelum restore -
        // exit gagal sesudah hapusWalShm memulihkan DB
        // lama lewat pulihkanDbLama, yang butuh tahu
        // apakah DB memang ada sebelum restore.
        boolean dbAdaSebelum = dbFile.exists();

        long isiZip = pindai.ukuran;
        if (isiZip == -2) {
            throw new IOException("Zip berisi terlalu banyak entri (batas "
                    + Util.BATAS_JUMLAH_ENTRI + ") - restore dibatalkan.");
        }
        if (isiZip > Util.BATAS_UNZIP_RESTORE) {
            throw new IOException("Isi zip melebihi batas aman restore ("
                    + Util.BATAS_UNZIP_RESTORE + " byte) - restore dibatalkan.");
        }
        if (isiZip >= 0) {
            // Audit 3567: puncak restore = staging isi zip
            // + salinan pre-backup DB lama (db+wal+shm) yang
            // dibuat sebelum ekstraksi; ruang bebas segar
            // tanpa memo.
            long isiDbLama = panjangBerkas(dbFile)
                    + panjangBerkas(new File(dataFolder, "db.sqlite3-wal"))
                    + panjangBerkas(new File(dataFolder, "db.sqlite3-shm"));
            long butuh = ruangRestoreDibutuhkan(isiZip, isiDbLama);
            long sisa = freeBytesSegar(ctx, dataDir);
            if (sisa < 0) {
                // Audit 2881: cek dilewati tercatat.
                ServerService.catatLog("[tg] Cek ruang restore tak bisa"
                        + " dilakukan (ruang bebas tak terbaca) - cek"
                        + " dilewati.");
            }
            if (sisa >= 0 && butuh > sisa) {
                throw new IOException("Storage kurang untuk restore (butuh "
                        + humanBytes(butuh) + ", sisa " + humanBytes(sisa)
                        + ") - kosongkan penyimpanan lalu ulangi.");
            }
        }

        // Audit 2825: verifikasi penuh (CRC tiap entri +
        // magic SQLite) SEBELUM server berhenti - dulu zip
        // korup baru ketahuan di tengah ekstraksi, sesudah
        // server berhenti dan pre-backup dibuat.
        String galatZip = verifikasiZip(zip);
        if (galatZip != null) {
            throw new IOException("Zip backup tidak lolos verifikasi ("
                    + galatZip + ") - restore dibatalkan sebelum"
                    + " server berhenti.");
        }

        // Audit 3446: ikat verifikasi ke ekstraksi - zip
        // yang sama dibuka 3x terpisah, jadi sidiknya
        // dicatat di sini dan dicocokkan lagi sesaat
        // sebelum ekstrak (di bawah).
        String sidikZip = sidikBerkas(zip);
        if (sidikZip == null) {
            throw new IOException("Zip backup tak bisa dibaca ulang sesudah"
                    + " verifikasi - restore dibatalkan sebelum server berhenti.");
        }

        if (!ServerService.stopAndWait(ctx, ServerService.ANGGARAN_STOP_MIN_MS)) {
            throw new IOException("Server gagal berhenti - restore dibatalkan"
                    + " agar database tidak korup. Stop manual lalu ulangi.");
        }
        if (ServerService.isProcessAlive()) {
            throw new IOException("Server masih berjalan - restore dibatalkan"
                    + " agar database tidak korup. Stop manual lalu ulangi.");
        }

        if (!ServerService.bereskanServerYatim()) {
            throw new IOException("Proses server lama masih berjalan - restore"
                    + " dibatalkan agar database tidak korup. Stop manual lalu ulangi.");
        }

        hapusStagingRestore(dataFolder);
        hapusStagingTls(dataFolder);
        hapusStagingLampiranYatim(dataFolder);

        // Audit 3044: potret TLS diambil SEBELUM pre-backup
        // dan penghapusan WAL - dulu potret diambil sesudah
        // hapusWalShm, jadi pembatalan karena potret gagal
        // terjadi sesudah WAL live terhapus dan pesannya
        // tak menyebut penghapusan itu.
        java.util.List<String> tlsDilewati = new java.util.ArrayList<>();
        java.util.Map<String, byte[]> tlsAsal =
                potretTls(new File(dataFolder, "tls"), tlsDilewati);
        // Audit 3269: pembatalan potret dulu dikembalikan sebagai
        // string hasil normal, jadi toast Settings membaca "Restore
        // done" (pesan ini tak memuat satu pun penanda
        // pesanRestoreAdaPeringatanTls) - kini lempar seperti semua
        // kegagalan pra-ekstraksi lain di metode ini; pemanggil
        // Settings (toast restore_gagal) dan bot (doRestore melempar)
        // sama-sama menyampaikan kegagalan dengan jujur.
        if (tlsAsal == null) {
            throw new IOException("Restore dibatalkan: berkas TLS lama gagal dibaca"
                    + " untuk potret pengaman.");
        }

        File preBackup = null;
        if (dbFile.exists()) {
            File backupDir = new File(dataFolder, "backups");
            if (!backupDir.exists()) {
                backupDir.mkdirs();
            }
            boolean wajibCheckpoint = checkpointWajib(dbFile);
            if (wajibCheckpoint && !checkpointWal(dbFile)) {
                // Checkpoint gagal berarti transaksi ter-commit terbaru
                // masih hanya ada di -wal; pre-backup berkas utama saja
                // akan kehilangan transaksi itu, dan -wal live akan
                // dihapus di bawah. Batalkan sebelum apa pun disentuh
                // (Audit 579). DB yang tak bisa dibuka dikecualikan oleh
                // checkpointWajib (Audit 587).
                throw new IOException("Checkpoint WAL gagal - restore"
                        + " dibatalkan agar transaksi terbaru tidak hilang."
                        + " Ulangi restore.");
            }
            String ts = stempelUnik() + "-pre";
            preBackup = new File(backupDir, "db-backup-" + ts + ".sqlite3");
            copyFile(dbFile, preBackup);
            if (!wajibCheckpoint) {
                salinPendampingWal(dataFolder, backupDir, preBackup);
            }
            cleanupOldBackups(backupDir, preBackup);
            hapusWalShm(dataFolder);
        }

        byte[] buf = new byte[64 * 1024];
        long totalUnzip = 0;
        int jumlahEntri = 0;
        String basePath;
        try {
            basePath = dataFolder.getCanonicalPath();
        } catch (Exception eKanon) {
            // Audit 3180: residu #3136 - kanon gagal sesudah
            // hapusWalShm tapi sebelum try ekstraksi; tanpa
            // ini WAL live hilang tanpa DB lama dipulihkan.
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, eKanon);
            throw eKanon;
        }
        String awalanAman = basePath + File.separator;

        // Audit 3446: zip dicocokkan ke sidik verifikasi -
        // bila berkasnya diganti di antara verifikasi dan
        // ekstrak, yang diekstrak bukan yang terverifikasi.
        // Pola batalnya sama seperti kanon gagal di atas:
        // pulihkan DB lama lalu lempar.
        if (!sidikZip.equals(sidikBerkas(zip))) {
            java.io.IOException zipBerubah = new java.io.IOException("Zip backup berubah"
                    + " sesudah verifikasi - restore dibatalkan,"
                    + " database lama dipertahankan.");
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, zipBerubah);
            throw zipBerubah;
        }

        boolean adaDb = false;
        boolean adaWalZip = false;
        java.util.List<String> tlsTerStaging = new java.util.ArrayList<>();
        java.util.List<String> lampTerStaging = new java.util.ArrayList<>();
        // Audit 3599: ekstraksi memakai ZipFile (central
        // directory) yang sama dengan verifikasi/pindai -
        // entri local-header tambahan yang tak tercatat di
        // central directory tak lagi bisa menyelinap masuk.
        java.util.Set<String> entriTerlihat = new java.util.HashSet<>();
        try (ZipFile zfEkstrak = new ZipFile(zip)) {
            java.util.Enumeration<? extends ZipEntry> enEkstrak =
                    zfEkstrak.entries();
            while (enEkstrak.hasMoreElements()) {
                ZipEntry entry = enEkstrak.nextElement();
                jumlahEntri++;
                totalUnzip = Util.tambahUkuranUnzip(totalUnzip, 0,
                        Util.BATAS_UNZIP_RESTORE, jumlahEntri,
                        Util.BATAS_JUMLAH_ENTRI);

                String nama = normalisasiEntriZip(entry.getName());
                if (nama == null || "app-config.json".equals(nama)) {
                    continue;
                }
                if ("tls".equals(nama) && !entry.isDirectory()) {

                    continue;
                }

                if (!bolehTulisRestore(nama)) {
                    continue;
                }
                if (entriEkstrakGanda(entriTerlihat, nama)) {
                    throw new java.io.IOException(
                            "Zip backup berisi entri ganda: " + nama
                                    + " - restore dibatalkan.");
                }

                String staging = namaStagingRestore(nama);
                if (staging != null && entry.isDirectory()) {

                    continue;
                }
                if ("db.sqlite3".equals(nama)) {
                    adaDb = true;
                }
                if ("db.sqlite3-wal".equals(nama) || "db.sqlite3-shm".equals(nama)) {
                    adaWalZip = true;
                }
                String stagingTls = namaStagingTls(nama);
                // Audit 1510: entri 1461 ikut staging — nama
                // akhir langsung hanya untuk entri lain.
                String stagingLamp = entry.isDirectory() ? null
                        : namaStagingLampiran(nama);
                String namaTulis = staging != null ? staging
                        : (stagingTls != null ? stagingTls
                                : (stagingLamp != null ? stagingLamp
                                        : nama));
                File outFile = new File(dataFolder, namaTulis);
                String kanon = outFile.getCanonicalPath();
                if (!jalurKanonikAman(kanon, basePath, awalanAman)) {
                    continue;
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null) {
                        parent.mkdirs();
                    }
                    // Audit 3446: cek ulang sesudah mkdirs -
                    // symlink bisa ditukar di antara cek pertama
                    // dan tulis (TOCTOU); yang tertukar ke luar
                    // dilewati + dicatat, bukan ditulis.
                    String kanonUlang = outFile.getCanonicalPath();
                    if (!jalurKanonikAman(kanonUlang, basePath, awalanAman)) {
                        ServerService.catatLog("[restore] Entri dilewati - jalur kanonik"
                                + " keluar folder data sesudah mkdirs (" + nama + ").");
                        continue;
                    }
                    // Audit 3678: kunci privat staging
                    // diketatkan sebelum isi ditulis.
                    if (entriStagingKunciPrivat(nama)) {
                        ketatkanStagingKunciSebelumTulis(outFile);
                    }
                    try (java.io.InputStream inEntri = zfEkstrak.getInputStream(entry);
                            FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        while ((n = inEntri.read(buf)) != -1) {
                            totalUnzip = Util.tambahUkuranUnzip(totalUnzip, n,
                                    Util.BATAS_UNZIP_RESTORE, jumlahEntri,
                                    Util.BATAS_JUMLAH_ENTRI);
                            fos.write(buf, 0, n);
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
                        tlsTerStaging.add(nama);
                    }
                    if (stagingLamp != null) {
                        lampTerStaging.add(nama);
                    }
                }
            }
        } catch (Exception eEkstrak) {

            try {
                hapusStagingRestore(dataFolder);
                hapusStagingTls(dataFolder);
                hapusStagingLampiran(dataFolder, lampTerStaging);
            } catch (Exception eBersih) {
                eEkstrak.addSuppressed(eBersih);
            }
            kembalikanTls(new File(dataFolder, "tls"), tlsAsal);
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, eEkstrak);
            throw eEkstrak;
        } finally {
            try {
                if (Util.bolehHapusFile(ctx.getCacheDir(), ctx.getFilesDir(), zip)) {
                    zip.delete();
                }
            } catch (Exception ignored) {
            }
        }

        if (!adaDb) {
            hapusStagingRestore(dataFolder);
            hapusStagingTls(dataFolder);
            hapusStagingLampiran(dataFolder, lampTerStaging);
            kembalikanTls(new File(dataFolder, "tls"), tlsAsal);
            java.io.IOException tanpaDb =
                    new java.io.IOException("Backup tidak berisi db.sqlite3.");
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, tanpaDb);
            throw tanpaDb;
        }

        tandaiRestoreMulai(ctx);
        String galatDb;
        try {
            galatDb = pasangDbRestoreAtomik(dataFolder);
        } catch (Exception ePasang) {
            hapusStagingRestore(dataFolder);
            hapusStagingTls(dataFolder);
            hapusStagingLampiran(dataFolder, lampTerStaging);
            kembalikanTls(new File(dataFolder, "tls"), tlsAsal);
            // Penanda restore wajib dibersihkan juga di jalur exception
            // (Audit 858): tertinggal, ia terbaca BootReceiver sebagai
            // "proses mati di tengah restore" dan memicu peringatan
            // palsu di boot berikutnya.
            tandaiRestoreSelesai(ctx);
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, ePasang);
            throw ePasang;
        }
        if (galatDb != null) {
            hapusStagingRestore(dataFolder);
            hapusStagingTls(dataFolder);
            hapusStagingLampiran(dataFolder, lampTerStaging);
            kembalikanTls(new File(dataFolder, "tls"), tlsAsal);
            tandaiRestoreSelesai(ctx);
            java.io.IOException dbRusak = new java.io.IOException(
                    "Backup rusak (" + galatDb + ")"
                    + " - database lama dipertahankan.");
            pulihkanDbLamaAman(dataFolder, dbFile, preBackup,
                    dbAdaSebelum, dbRusak);
            throw dbRusak;
        }

        // Audit 3445: DB baru sudah terpasang (titik tak
        // kembali) - bandingkan identitas live (pre-backup)
        // vs hasil restore, lalu hapus semua sesi perangkat
        // tanpa syarat (lihat kosongkanDevicesRestore).
        String peringatanRewind = "";
        {
            java.util.Set<String> usersLive = bacaIdDb(preBackup, "users");
            java.util.Set<String> usersBackup = bacaIdDb(dbFile, "users");
            java.util.Set<String> devicesLive = bacaIdDb(preBackup, "devices");
            java.util.Set<String> devicesBackup = bacaIdDb(dbFile, "devices");
            boolean rewind = perluPeringatanRewind(usersLive, usersBackup)
                    || perluPeringatanRewind(devicesLive, devicesBackup);
            int sesiDihapus = kosongkanDevicesRestore(dbFile);
            if (rewind) {
                peringatanRewind = " Peringatan: restore ini me-rewind pengguna/perangkat"
                        + " - pengguna atau perangkat yang dibuat/dicabut sesudah backup"
                        + " dibuat akan hilang atau aktif lagi. Periksa daftar pengguna"
                        + " di admin panel; pengguna yang dicabut harus dicabut ulang.";
            }
            if (sesiDihapus >= 0) {
                peringatanRewind += " Semua sesi perangkat dihapus (" + sesiDihapus
                        + " perangkat) - login ulang di semua aplikasi/klien.";
            } else {
                peringatanRewind += " Peringatan: sesi perangkat GAGAL dihapus - perangkat"
                        + " dari backup masih bisa login dengan token lamanya;"
                        + " cabut manual di admin panel.";
            }
            ServerService.catatLog("[restore] Rewind: " + (rewind ? "YA" : "tidak")
                    + ", sesi perangkat dihapus: "
                    + (sesiDihapus >= 0 ? Integer.toString(sesiDihapus) : "GAGAL") + ".");
        }

        String peringatanTls = "";
        boolean tlsSiap = tlsTerStaging.isEmpty()
                || tlsRestoreSiapPasang(dataFolder, tlsTerStaging);
        boolean tlsPasangOk = false;
        if (!tlsSiap) {
            hapusStagingTls(dataFolder);
            peringatanTls = " Sertifikat dari backup tidak dipasang karena"
                    + " pasangan sertifikat + kunci privatnya tidak lengkap,"
                    + " kosong, atau tidak cocok satu sama lain"
                    + " - TLS perangkat ini dipertahankan.";
        } else {
            try {
                pasangTlsRestore(dataFolder, tlsTerStaging);
                tlsPasangOk = true;
            } catch (Exception eTls) {
                java.util.List<String> gagalTls =
                        kembalikanTls(new File(dataFolder, "tls"), tlsAsal);
                peringatanTls = " Database SUDAH dipulihkan, tetapi sertifikat"
                        + " dari backup gagal dipasang (" + redaksiDetailGalat(eTls.getMessage())
                        + ") - TLS perangkat ini dikembalikan seperti sebelum"
                        + " restore."
                        + teksGagalRollbackTls(gagalTls);
            }
        }
        if (perluSinkronTlsSesudahRestore(!tlsTerStaging.isEmpty(), tlsSiap,
                tlsPasangOk)
                && !sinkronTlsKeInternal(ctx, dataFolder)
                && peringatanTls.isEmpty()) {
            peringatanTls = " Database SUDAH dipulihkan, tetapi sinkron"
                    + " sertifikat ke salinan internal gagal - salinan"
                    + " internal mungkin tertinggal; mulai ulang server"
                    + " untuk menyelaraskannya.";
        }
        // Audit 3345: potret sebagian tetap dicatat di pesan
        // hasil - berkas yang dilewati tak terlindungi rollback.
        peringatanTls += teksPotretTlsDilewati(tlsDilewati);
        // Audit 1510: kunci RSA + lampiran dipasang dari staging
        // hanya sesudah database lolos pasang (titik tak kembali
        // yang sama seperti TLS) — restore yang gagal sebelum ini
        // membersihkan staging-nya di jalur-jalur batal di atas.
        String peringatanLamp = "";
        // Audit 1531: pasang kini per entri — yang gagal
        // dilaporkan namanya dan staging-nya dibiarkan
        // (.restore-tmp) untuk pemulihan manual, bukan
        // dibuang bersama staging entri yang belum terpasang.
        java.util.List<String> gagalLamp =
                pasangLampiranRestore(dataFolder, lampTerStaging);
        if (!gagalLamp.isEmpty()) {
            StringBuilder sbLamp = new StringBuilder();
            for (int i = 0; i < gagalLamp.size() && i < 3; i++) {
                if (i > 0) {
                    sbLamp.append(", ");
                }
                sbLamp.append(gagalLamp.get(i));
            }
            if (gagalLamp.size() > 3) {
                sbLamp.append(", ...");
            }
            peringatanLamp = " Database SUDAH dipulihkan, tetapi "
                    + gagalLamp.size() + " kunci RSA / lampiran"
                    + " gagal dipasang (" + sbLamp + ") - salinan"
                    + " staging-nya (.restore-tmp) dibiarkan di"
                    + " folder data untuk pemulihan manual"
                    + " SEBELUM restore berikutnya (restore lain"
                    + " akan menyapunya, Audit 1537);"
                    + " periksa lampiran lalu mulai ulang server.";
            // Audit 3005: kegagalan kunci RSA disebut
            // akibat + langkah pemulihannya secara
            // khusus - pasangan db-baru + kunci-lama
            // berisiko membunuh sesi login (simetris
            // Audit 1510) dan "pemulihan manual" tanpa
            // nama berkas tidak bisa dilakukan pengguna.
            if (gagalLampAdaKunciRsa(gagalLamp)) {
                peringatanLamp += " Khusus kunci RSA: database"
                        + " baru dengan kunci RSA lama bisa"
                        + " membuat sesi login tidak berlaku."
                        + " Pemulihan: di folder data, ubah nama"
                        + " 'rsa_key.pem.restore-tmp' menjadi"
                        + " 'rsa_key.pem' (dan"
                        + " 'rsa_key.der.restore-tmp' menjadi"
                        + " 'rsa_key.der' bila ada), lalu mulai"
                        + " ulang server.";
            }
        }
        boolean lengkap = false;
        String peringatan = "";
        if (cfg != null) {
            JSONObject prefsCfg = cfg.optJSONObject("prefs");
            if (!"tasirin-vaultwarden-host".equals(cfg.optString("app", ""))) {
                peringatan = " Peringatan: app-config.json bukan dari aplikasi"
                        + " ini - pengaturan TIDAK diterapkan.";
            } else if (prefsCfg == null) {
                peringatan = " Peringatan: app-config.json tidak memuat"
                        + " pengaturan - pengaturan TIDAK diterapkan.";
            } else {
                try {
                    applyPrefsFromJson(ctx, prefsCfg);
                    lengkap = true;
                } catch (Exception eSet) {

                    peringatan = " Peringatan: pengaturan dari backup gagal diterapkan ("
                            + redaksiDetailGalat(eSet.getMessage()) + ").";
                }
            }
        } else if (pindai.config != null) {
            peringatan = " Peringatan: app-config.json tidak terbaca"
                    + " - pengaturan TIDAK diterapkan.";
        } else if (pindai.configGagal) {
            // Audit 3745: config ada tapi gagal dibaca pindai
            // (mis. >1 MB) - dulu hilang diam-diam.
            peringatan = " Peringatan: app-config.json gagal dibaca"
                    + " (terlalu besar/rusak) - pengaturan TIDAK"
                    + " diterapkan.";
        }
        SharedPreferences fresh = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        // Penanda selesai dipasang di finally (Audit 865): penjadwalan
        // ulang sesudah restore tak boleh membuat restore yang sudah
        // berhasil dilaporkan gagal atau penandanya tertinggal (yang
        // akan terbaca sebagai "proses mati di tengah restore").
        try {
            TgBackup.schedule(ctx, amanBoolean(fresh, KEY_TG_AUTO, false));
            TgBot.schedule(ctx);
        } catch (Exception eJadwal) {
            ServerService.catatLog("[restore] Penjadwalan ulang sesudah"
                    + " restore gagal: " + eJadwal);
        } finally {
            tandaiRestoreSelesai(ctx);
        }
        return "Database dipulihkan"
                + (lengkap ? " (lengkap, termasuk pengaturan)" : "")
                + ". Ukuran DB: " + dbFile.length() + " bytes."
                + (preBackup != null
                        ? " DB lama disimpan sebagai " + preBackup.getName()
                                + " di folder backups."
                        : "")
                + (adaWalZip
                        ? (walRestoreTerakhirTergabung
                                ? " Entri -wal/-shm pada backup berhasil"
                                        + " digabungkan ke database."
                                : " Peringatan: backup memuat entri -wal/-shm yang"
                                        + " GAGAL digabungkan - transaksi yang belum"
                                        + " sempat ter-checkpoint ke berkas utama"
                                        + " TIDAK ikut dipulihkan.")
                        : "")
                + peringatanTls + peringatan + peringatanLamp + peringatanRewind;
    }

    static final String[] ENTRI_TLS_RESTORE = {"tls/ca.pem", "tls/ca-key.pem",
            "tls/cert.pem", "tls/key.pem"};

    static String namaStagingTls(String nama) {
        if (nama != null && nama.startsWith("tls/")) {
            return nama + ".restore-tmp";
        }
        return null;
    }

    // Audit 3678: entri staging yang isinya kunci
    // privat (TLS ca-key/key + rsa_key lampiran).
    static boolean entriStagingKunciPrivat(String nama) {
        return (namaStagingTls(nama) != null
                && TlsCert.namaBerkasKunci(nama))
                || namaKunciLampiran(nama);
    }

    // Audit 3678: staging kunci privat diketatkan
    // SEBELUM isi ditulis - dulu FileOutputStream polos
    // dan pengetatan baru saat pasang, jadi selama
    // ekstraksi/verifikasi (dan bila proses mati di
    // tengah) kunci staging terbaca aplikasi lain di
    // data_dir storage bersama. Berkas dibuat kosong
    // dulu agar bit izin berlaku sebelum byte pertama;
    // hasil ketatkan tak menggagalkan ekstraksi di sini
    // (storage bersama tetap ditolak saat pasang,
    // Audit 3572), tetapi bit pemilik-saja dipasang
    // sedini mungkin di storage yang menegakkannya.
    static void ketatkanStagingKunciSebelumTulis(File outFile) {
        try {
            if (!outFile.exists()) {
                outFile.createNewFile();
            }
        } catch (Exception ignored) {
        }
        TlsCert.ketatkanIzinKunci(outFile);
    }

    static void hapusStagingTls(File dataFolder) {
        if (dataFolder == null) {
            return;
        }
        for (String nama : ENTRI_TLS_RESTORE) {
            new File(dataFolder, namaStagingTls(nama)).delete();
        }
        // Audit 3602: sisa staging rollback (unik maupun
        // bentuk lama) ikut disapu.
        File tlsDir = new File(dataFolder, "tls");
        File[] isiTls = tlsDir.listFiles();
        if (isiTls != null) {
            for (File f : isiTls) {
                if (isStagingRollback(f.getName())) {
                    f.delete();
                }
            }
        }
    }

    static boolean tlsRestoreLengkap(java.util.List<String> daftar) {
        if (daftar == null) {
            return false;
        }
        for (String nama : ENTRI_TLS_RESTORE) {
            if (!daftar.contains(nama)) {
                return false;
            }
        }
        return true;
    }

    static boolean tlsRestoreSiapPasang(File dataFolder,
            java.util.List<String> daftar) {
        if (dataFolder == null || !tlsRestoreLengkap(daftar)) {
            return false;
        }
        for (String nama : ENTRI_TLS_RESTORE) {
            File st = new File(dataFolder, namaStagingTls(nama));
            if (!st.isFile() || st.length() <= 0) {
                return false;
            }
        }
        File ca = new File(dataFolder, namaStagingTls("tls/ca.pem"));
        File caKey = new File(dataFolder, namaStagingTls("tls/ca-key.pem"));
        File cert = new File(dataFolder, namaStagingTls("tls/cert.pem"));
        File key = new File(dataFolder, namaStagingTls("tls/key.pem"));
        return TlsCert.pasanganCertKeyCocok(ca, caKey)
                && TlsCert.pasanganCertKeyCocok(cert, key)
                && TlsCert.ditandatanganiCa(cert, ca);
    }

    // Audit 3446: predikat jalur kanonik aman - satu
    // aturan yang sama untuk cek pertama ekstraksi, cek
    // ulang sesudah mkdirs, dan cek pasang*. null =
    // tak aman (fail-closed).
    static boolean jalurKanonikAman(String kanon, String basis, String awalanAman) {
        if (kanon == null || basis == null || awalanAman == null) {
            return false;
        }
        return kanon.equals(basis) || kanon.startsWith(awalanAman);
    }

    // Audit 3446: pindah atomik hanya bila kanonik
    // sumber DAN tujuan masih di dalam folder data -
    // symlink yang ditukar sesudah ekstraksi tak boleh
    // memindahkan berkas ke luar. false = tolak tanpa
    // memindah (pemanggil melaporkan seperti gagal).
    static boolean gantiAtomikKanonikAman(File dataFolder, File dari, File tujuan) {
        try {
            String basis = dataFolder.getCanonicalPath();
            String awalan = basis + File.separator;
            if (!jalurKanonikAman(dari.getCanonicalPath(), basis, awalan)
                    || !jalurKanonikAman(tujuan.getCanonicalPath(), basis, awalan)) {
                ServerService.catatLog("[restore] Pindah atomik ditolak - jalur kanonik"
                        + " keluar folder data (" + dari + " -> " + tujuan + ").");
                return false;
            }
        } catch (Exception e) {
            ServerService.catatLog("[restore] Pindah atomik ditolak - kanonik tak terbaca"
                    + " (" + dari + " -> " + tujuan + "): " + e);
            return false;
        }
        try {
            ServerService.gantiAtomik(dari, tujuan);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3446: sidik SHA-256 isi berkas - pengikat
    // verifikasi ke ekstraksi. null bila tak bisa dibaca
    // (pemanggil fail-closed).
    static String sidikBerkas(File berkas) {
        if (berkas == null || !berkas.isFile()) {
            return null;
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(berkas)) {
            java.security.MessageDigest md = Util.mdSha256();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
            return Updater.toHex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    static void pasangTlsRestore(File dataFolder, java.util.List<String> daftar)
            throws Exception {
        for (String nama : daftar) {
            File staging = new File(dataFolder, namaStagingTls(nama));
            if (staging.isFile()) {
                File tujuan = new File(dataFolder, nama);
                // Audit 3446: staging dibaca/dipindah di sini -
                // kanoniknya diperiksa dulu (lihat
                // gantiAtomikKanonikAman); tolak = lempar
                // seperti gagal pasang (pemanggil rollback TLS).
                // Audit 3572: pengetatan dinilai pada staging
                // SEBELUM kunci dipasang - gagal/storage
                // bersama = lempar (pemanggil rollback TLS),
                // kunci tak berdiri terbaca di tujuan.
                if (TlsCert.namaBerkasKunci(nama)
                        && !TlsCert.ketatkanIzinKunci(staging)) {
                    throw new IOException("Kunci TLS hasil restore tidak"
                            + " dipasang: izin pemilik-saja tak berlaku"
                            + " di folder data (storage bersama?) -"
                            + " pindahkan data_dir ke internal.");
                }
                if (!gantiAtomikKanonikAman(dataFolder, staging, tujuan)) {
                    throw new IOException("Pindah TLS ditolak - jalur kanonik keluar"
                            + " folder data (" + nama + ").");
                }
            }
        }
    }

    // Audit 1510: entri Audit 1461 (kunci RSA sesi + isi
    // attachments/sends) ikut skema staging yang sama seperti
    // db/TLS — dulu ditulis langsung ke nama akhir selama
    // ekstrak, jadi restore yang gagal tetap menimpa rsa_key
    // dan mengotori lampiran walau database lama dipertahankan
    // (pasangan db-lama + kunci-baru membunuh semua sesi login).
    static String namaStagingLampiran(String nama) {
        if (nama == null) {
            return null;
        }
        if (nama.equals("rsa_key.pem") || nama.equals("rsa_key.der")) {
            return nama + ".restore-tmp";
        }
        if ((nama.startsWith("attachments/") && nama.length() > 12)
                || (nama.startsWith("sends/") && nama.length() > 6)) {
            return nama + ".restore-tmp";
        }
        return null;
    }

    static void hapusStagingLampiran(File dataFolder,
                                     java.util.List<String> daftar) {
        if (dataFolder == null || daftar == null) {
            return;
        }
        for (String nama : daftar) {
            String staging = namaStagingLampiran(nama);
            if (staging != null) {
                new File(dataFolder, staging).delete();
            }
        }
    }

    // Audit 1530: staging lampiran dari restore yang TERBUNUH
    // di tengah (LMK/swipe/perangkat mati) tak terjangkau
    // hapusStagingLampiran — daftar namanya hanya hidup di
    // memori run yang mati itu. Sapuan ini membersihkan
    // staging rsa_key di akar folder data + semua berkas
    // "*.restore-tmp" di bawah attachments/sends, dan
    // dipanggil di awal restore berikutnya bersama
    // hapusStagingRestore/hapusStagingTls.
    static void hapusStagingLampiranYatim(File dataFolder) {
        if (dataFolder == null) {
            return;
        }
        new File(dataFolder, "rsa_key.pem.restore-tmp").delete();
        new File(dataFolder, "rsa_key.der.restore-tmp").delete();
        java.util.Set<String> sudah = new java.util.HashSet<>();
        sapuStagingYatim(new File(dataFolder, "attachments"), sudah);
        sapuStagingYatim(new File(dataFolder, "sends"), sudah);
    }

    // Penjaga direktori terunjungi per jalur kanonik seperti
    // Audit 1513: symlink direktori bersiklus di pohon
    // lampiran tak boleh membuat sapuan berputar selamanya.
    static void sapuStagingYatim(File dir,
                                 java.util.Set<String> sudah) {
        if (dir == null || sudah == null) {
            return;
        }
        String basis;
        try {
            basis = dir.getCanonicalPath();
        } catch (Exception e) {
            return;
        }
        if (!akarDiBawahInduk(dir, basis)) {
            try {
                ServerService.catatLog("[app] Sapuan staging ditolak -"
                        + " akar pohon symlink ke luar folder data.");
            } catch (Exception ignored) {
            }
            return;
        }
        sapuStagingYatimDalam(dir, basis, sudah);
    }

    static void sapuStagingYatimDalam(File dir, String basis,
                                      java.util.Set<String> sudah) {
        if (dir == null || basis == null || sudah == null) {
            return;
        }
        String kanon;
        try {
            kanon = dir.getCanonicalPath();
        } catch (Exception e) {
            return;
        }
        // Audit 1536: jangan keluar dari akar sapuan — symlink
        // direktori yang menunjuk keluar folder data tidak
        // diikuti; penjaga kanonik di bawah hanya mencegah
        // siklus, bukan pelarian.
        if (!kanon.equals(basis)
                && !kanon.startsWith(basis + File.separator)) {
            return;
        }
        if (!sudah.add(kanon)) {
            return;
        }
        File[] anak = dir.listFiles();
        if (anak == null) {
            return;
        }
        for (File a : anak) {
            if (a.isDirectory()) {
                sapuStagingYatimDalam(a, basis, sudah);
            } else if (a.isFile()
                    && a.getName().endsWith(".restore-tmp")) {
                a.delete();
            }
        }
    }

    // Audit 1531: kegagalan satu entri tak lagi menghentikan
    // seluruh gelung dan tak lagi membuang staging entri
    // sehat yang belum terpasang (zip sumber sudah terhapus
    // saat tahap ini berjalan, jadi staging adalah satu-
    // satunya salinan lokal). Kini tiap entri dicoba sendiri;
    // yang gagal dikumpulkan namanya untuk dilaporkan, dan
    // staging mereka DIBIARKAN di folder data (.restore-tmp)
    // untuk pemulihan manual.
    // Audit 1575: nama berkas kunci di jangkauan
    // pasang lampiran hanya dua nama persis ini
    // (kunci RSA server di akar folder data); nama
    // lain — termasuk yang memuat "key" — bukan
    // kunci dan tidak diketatkan izinnya.
    static boolean namaKunciLampiran(String nama) {
        return "rsa_key.pem".equals(nama)
                || "rsa_key.der".equals(nama);
    }

    static boolean gagalLampAdaKunciRsa(
            java.util.List<String> gagal) {
        if (gagal == null) {
            return false;
        }
        for (String nama : gagal) {
            if (namaKunciLampiran(nama)) {
                return true;
            }
        }
        return false;
    }

    static java.util.List<String> pasangLampiranRestore(
            File dataFolder, java.util.List<String> daftar) {
        java.util.List<String> gagal = new java.util.ArrayList<>();
        if (dataFolder == null || daftar == null) {
            return gagal;
        }
        for (String nama : daftar) {
            String staging = namaStagingLampiran(nama);
            if (staging == null) {
                continue;
            }
            File dari = new File(dataFolder, staging);
            // Audit 3743: lapis terakhir - staging rsa_key
            // 0 byte tak dipasang menimpa kunci sehat;
            // masuk daftar gagal agar pesan hasil menyebutnya
            // dan staging dipertahankan untuk pemulihan manual.
            if (dari.isFile()
                    && kunciRsaKosong(nama, dari.length())) {
                gagal.add(nama);
                continue;
            }
            if (dari.isFile()) {
                File tujuan = new File(dataFolder, nama);
                try {
                    // Audit 3446: staging dipindah di sini -
                    // kanoniknya diperiksa dulu (lihat
                    // gantiAtomikKanonikAman); tolak = gagal
                    // seperti pindah biasa (masuk daftar gagal).
                    // Audit 1569: rsa_key hasil restore juga
                    // diketatkan.
                    // Audit 1575: pengetatan hanya untuk
                    // nama kunci lampiran PERSIS — predikat
                    // substring "key" pada nama utuh bisa
                    // menembak berkas lampiran biasa dari
                    // zip rekayasa (nama lampiran tidak
                    // divalidasi bentuk UUID-nya).
                    // Audit 3572: dinilai pada staging sebelum
                    // dipasang - gagal = entri gagal, staging
                    // dipertahankan, kunci tak terpasang
                    // terbaca di tujuan.
                    if (namaKunciLampiran(nama)
                            && !TlsCert.ketatkanIzinKunci(dari)) {
                        throw new IOException("Kunci RSA hasil restore"
                                + " tidak dipasang: izin pemilik-saja"
                                + " tak berlaku di folder data"
                                + " (storage bersama?).");
                    }
                    if (!gantiAtomikKanonikAman(dataFolder, dari, tujuan)) {
                        throw new IOException("Pindah lampiran ditolak - jalur kanonik"
                                + " keluar folder data (" + nama + ").");
                    }
                } catch (Exception e) {
                    // Audit 3005: kunci RSA dicoba sekali
                    // lagi - swap pertama bisa gagal oleh
                    // sisa swap terputus yang justru
                    // dibersihkan percobaan pertama itu.
                    boolean pulih = false;
                    if (namaKunciLampiran(nama) && dari.isFile()) {
                        try {
                            // Audit 3572: coba-ulang pun wajib
                            // lolos pengetatan staging dulu.
                            if (TlsCert.ketatkanIzinKunci(dari)
                                    && gantiAtomikKanonikAman(
                                            dataFolder, dari, tujuan)) {
                                pulih = true;
                            }
                        } catch (Exception e2) {
                        }
                    }
                    if (!pulih) {
                        gagal.add(nama);
                    }
                }
            }
        }
        return gagal;
    }

    static String namaStagingRestore(String nama) {
        if ("db.sqlite3".equals(nama)) {
            return "db.sqlite3.restore-tmp";
        }
        if ("db.sqlite3-wal".equals(nama)) {
            return "db.sqlite3.restore-tmp-wal";
        }
        if ("db.sqlite3-shm".equals(nama)) {
            return "db.sqlite3.restore-tmp-shm";
        }
        return null;
    }

    static void hapusStagingRestore(File dataFolder) {
        if (dataFolder == null) {
            return;
        }
        String[] asal = {"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm"};
        for (String nama : asal) {
            String staging = namaStagingRestore(nama);
            if (staging != null) {
                new File(dataFolder, staging).delete();
            }
        }
    }

    // Audit 2818: hasil checkpoint WAL staging restore
    // terakhir - dibaca penyusun pesan restore agar bisa
    // membedakan "WAL tergabung" dari "WAL gagal tergabung".
    static volatile boolean walRestoreTerakhirTergabung = true;

    // Audit 3445: seam keputusan peringatan rewind
    // restore - himpunan identitas (uuid) live vs
    // backup. Berbeda = restore akan menghilangkan
    // anggota live yang tak ada di backup, atau
    // menghidupkan lagi anggota backup yang sudah
    // dicabut. Live kosong = populasi baru di install
    // segar, bukan rewind. Tak terbaca (null) = tak
    // bisa dibuktikan aman, jadi beri peringatan.
    static boolean perluPeringatanRewind(java.util.Set<String> live,
            java.util.Set<String> backup) {
        if (live == null || backup == null) {
            return true;
        }
        if (live.isEmpty()) {
            return false;
        }
        return !live.equals(backup);
    }

    // Audit 3445: baca kolom identitas (uuid - skema
    // Vaultwarden: users/devices berkunci uuid, bukan
    // id) satu tabel dari berkas DB. Berkas tak ada =
    // himpunan kosong (tak ada data live); gagal buka/
    // baca = null (tak bisa dibuktikan aman).
    static java.util.Set<String> bacaIdDb(File dbFile, String tabel) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (dbFile == null || !dbFile.isFile()) {
            return out;
        }
        if (!"users".equals(tabel) && !"devices".equals(tabel)) {
            return null;
        }
        SQLiteDatabase db = null;
        android.database.Cursor c = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY);
            c = db.rawQuery("SELECT uuid FROM " + tabel, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String v = c.getString(0);
                    if (v != null) {
                        out.add(v);
                    }
                }
            }
            return out;
        } catch (Exception e) {
            ServerService.catatLog("[restore] Gagal membaca " + tabel + " dari "
                    + dbFile.getName() + " (" + e + ") - peringatan rewind ditampilkan.");
            return null;
        } finally {
            if (c != null) {
                try {
                    c.close();
                } catch (Exception ignored) {
                }
            }
            if (db != null) {
                try {
                    db.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    // Audit 3445: invalidasi sesi sesudah restore -
    // hapus SELURUH baris devices dari DB hasil restore
    // (refresh token lama ikut terhapus). Perbandingan
    // himpunan uuid tak menangkap token yang dirotasi
    // untuk uuid yang sama, jadi pengosongan tanpa
    // syarat adalah yang menutup lubang itu. Nilai balik
    // = jumlah sesi dihapus, -1 bila gagal (pemanggil
    // wajib memperingatkan, bukan diam).
    static int kosongkanDevicesRestore(File dbFile) {
        if (dbFile == null || !dbFile.isFile()) {
            return -1;
        }
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READWRITE);
            int hapus = db.delete("devices", null, null);
            return hapus;
        } catch (Exception e) {
            ServerService.catatLog("[restore] Gagal mengosongkan devices sesudah"
                    + " restore (" + e + ") - sesi dari backup masih berlaku.");
            return -1;
        } finally {
            if (db != null) {
                try {
                    db.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static String pasangDbRestoreAtomik(File dataFolder) throws Exception {
        File staging = new File(dataFolder, namaStagingRestore("db.sqlite3"));
        if (!staging.isFile()) {
            return "tidak berisi db.sqlite3";
        }

        // Audit 3446: staging dibaca di bawah (checkpoint
        // WAL, cek SQLite/skema, swap) - kanoniknya wajib
        // diperiksa DULU, bukan sesudah dibaca: symlink yang
        // ditukar sesudah ekstraksi bisa mengarah ke luar
        // dan isi luar itu yang lolos cek lalu terpasang.
        boolean stagingAman;
        try {
            String basisDb = dataFolder.getCanonicalPath();
            stagingAman = jalurKanonikAman(staging.getCanonicalPath(), basisDb,
                    basisDb + File.separator);
        } catch (Exception eKanon) {
            stagingAman = false;
        }
        if (!stagingAman) {
            ServerService.catatLog("[restore] DB staging ditolak - jalur kanonik"
                    + " keluar folder data.");
            return "db staging keluar folder data - symlink ditukar sesudah ekstraksi";
        }

        // Audit 2818: hasil checkpoint tak lagi dibuang - WAL
        // staging yang gagal digabungkan berarti transaksi di
        // dalamnya hilang saat swap; itu harus tercatat dan
        // terbedakan di pesan hasil, bukan diam.
        // Pelengkap Audit 2818: kini restore DIBATALKAN pada
        // kegagalan itu (alasan dikembalikan ke pemanggil,
        // yang mempertahankan database lama) - memasang
        // database yang lebih lama secara diam-diam lebih
        // buruk daripada restore gagal yang jelas.
        File walStaging = new File(dataFolder, namaStagingRestore("db.sqlite3-wal"));
        boolean adaWal = walStaging.isFile() && walStaging.length() > 0;
        boolean walOk = checkpointWal(staging);
        walRestoreTerakhirTergabung = !adaWal || walOk;
        if (adaWal && !walOk) {
            ServerService.catatLog("[restore] checkpoint WAL staging GAGAL"
                    + " - restore dibatalkan, database lama dipertahankan.");
            return "checkpoint WAL backup gagal - transaksi di berkas"
                    + " -wal backup tidak bisa digabungkan ke database";
        }
        sinkronBerkas(staging);
        if (!isSqliteFile(staging)) {
            return "bukan SQLite";
        }
        String rusak = cekIntegritasDb(staging);
        if (rusak != null) {
            return "DB korup: " + rusak;
        }
        String skema = cekSkemaDb(staging);
        if (skema != null) {
            return "skema DB tidak cocok: " + skema;
        }

        ServerService.gantiAtomik(staging, new File(dataFolder, "db.sqlite3"));
        hapusWalShm(dataFolder);

        hapusStagingRestore(dataFolder);
        return null;
    }

    static void pasangDbDariSalinan(File dataFolder, File sumber) throws Exception {
        File staging = new File(dataFolder, namaStagingRestore("db.sqlite3"));
        hapusStagingRestore(dataFolder);
        copyFile(sumber, staging);
        sinkronBerkas(staging);
        // Salinan pengaman wajib lolos penjaga yang sama seperti DB restore
        // biasa: tanpa ini, salinan yang terpotong (kepala SQLite tetap
        // terbaca) terpasang sebagai DB live (Audit 578).
        if (!isSqliteFile(staging)) {
            hapusStagingRestore(dataFolder);
            throw new IOException("Salinan database pengaman bukan SQLite");
        }
        String rusak = cekIntegritasDb(staging);
        if (rusak != null) {
            hapusStagingRestore(dataFolder);
            throw new IOException("Salinan database pengaman korup: " + rusak);
        }
        String skema = cekSkemaDb(staging);
        if (skema != null) {
            hapusStagingRestore(dataFolder);
            throw new IOException("Skema salinan database pengaman tidak cocok: "
                    + skema);
        }
        // Audit 2887: pasang lewat gantiAtomik seperti
        // jalur restore biasa (penanda .bak + swap
        // tertata), bukan renameTo polos.
        ServerService.gantiAtomik(staging, new File(dataFolder, "db.sqlite3"));
        // Audit 3181: WAL/SHM live baru dihapus SESUDAH swap
        // berhasil - seperti pasangDbRestoreAtomik. Dulu
        // dihapus sebelum salin/penjaga, sehingga bila salin
        // atau penjaga gagal, WAL live hilang dan pendamping
        // pre-backup tak pernah dipasang; DB korup tertinggal
        // tanpa WAL-nya.
        hapusWalShm(dataFolder);
        // Audit 3408: pendamping dipasang lewat seam murni-File
        // (terkunci tes JVM) — lihat pasangPendampingWalShm.
        pasangPendampingWalShm(dataFolder, sumber);
    }

    // Audit 3408: blok pendamping -wal/-shm diekstrak dari
    // pasangDbDariSalinan agar terkunci tes JVM — jalur
    // pasangDbDariSalinan sendiri tak terjangkau JVM
    // (cekIntegritasDb kena stub Android). Metode ini murni-File
    // (copyFile + catatLog aman di JVM).
    static void pasangPendampingWalShm(File dataFolder, File sumber) {
        // Audit 2817: pendamping -wal/-shm salinan (bila ada)
        // ikut dipasang di sisi DB hasil rollback. Pendamping
        // itu ditulis salinPendampingWal persis untuk keadaan
        // transaksi terbaru hanya hidup di WAL; dulu ia tak
        // pernah dibaca kembali sehingga rollback membuang
        // transaksi itu permanen (WAL live sudah dihapus).
        if (sumber.getParentFile() != null) {
            File walSalinan = new File(sumber.getParentFile(),
                    sumber.getName() + "-wal");
            if (walSalinan.isFile()) {
                // Audit 3271: salinan pendamping dulu melempar -
                // pulihkanDbLamaAman menelannya sebagai suppressed
                // galat restore asal, jadi DB baru terpasang tanpa
                // -wal-nya tanpa ada yang tahu. Kini kegagalan
                // dicatat (dengan jalan pemulihan manual) dan
                // pemulihan lanjut - berkas -wal pre-backup tetap
                // ada di folder backups.
                try {
                    copyFile(walSalinan, new File(dataFolder, "db.sqlite3-wal"));
                } catch (Exception eWal) {
                    ServerService.catatLog("[restore] Pendamping -wal pre-backup"
                            + " gagal dipasang (" + eWal + ") - DB baru terpasang"
                            + " tanpa WAL-nya; pulihkan manual dari "
                            + walSalinan.getName() + " di folder backups.");
                }
            }
            File shmSalinan = new File(sumber.getParentFile(),
                    sumber.getName() + "-shm");
            if (shmSalinan.isFile()) {
                // Audit 3271: sama seperti -wal di atas.
                try {
                    copyFile(shmSalinan, new File(dataFolder, "db.sqlite3-shm"));
                } catch (Exception eShm) {
                    ServerService.catatLog("[restore] Pendamping -shm pre-backup"
                            + " gagal dipasang (" + eShm + ") - DB baru terpasang"
                            + " tanpa SHM-nya; pulihkan manual dari "
                            + shmSalinan.getName() + " di folder backups.");
                }
            }
        }
    }

    private static void sinkronBerkas(File f) {
        try (FileOutputStream fos = new FileOutputStream(f, true)) {
            fos.getFD().sync();
        } catch (Exception ignored) {
        }
    }

    // Audit 3136: pulihkan DB lama di exit gagal restore
    // sesudah WAL live dihapus - kegagalan pemulihan
    // tak boleh menutupi galat asal (suppressed).
    // Audit 3170: sengaja paket (bukan privat) agar
    // perilaku suppressed-nya terkunci tes JVM.
    static void pulihkanDbLamaAman(File dataFolder, File dbFile,
            File preBackup, boolean dbAdaSebelum, Throwable asal) {
        try {
            pulihkanDbLama(dataFolder, dbFile, preBackup, dbAdaSebelum);
        } catch (Exception ePulih) {
            if (asal != null) {
                asal.addSuppressed(ePulih);
            }
        }
    }

    // Audit 3351: fragmen hasil rollback untuk pesan
    // log jalur picker - dipilih dari HASIL pemulihan,
    // bukan dari ada/tidaknya preBackup: berkas
    // pre-backup tetap ada walau rollback gagal, jadi
    // exists() berbohong. Galat rollback dibaca dari
    // suppressed yang ditempel pulihkanDbLamaAman pada
    // galat asal SESUDAH posisi `sebelum` - galat asal
    // bisa sudah membawa suppressed lain (mis. dari
    // penutup try-with-resources), dan yang lama bukan
    // galat pulih.
    static String teksHasilRollback(File preBackup, Throwable asal, int sebelum) {
        if (asal != null && asal.getSuppressed().length > sebelum) {
            Throwable galatPulih = asal.getSuppressed()[sebelum];
            String manual = preBackup != null
                    ? " - pulihkan manual dari " + preBackup.getName()
                            + " di folder backups"
                    : "";
            return "database lama GAGAL dikembalikan (" + galatPulih + ")" + manual;
        }
        if (preBackup != null && preBackup.exists()) {
            return "database lama dikembalikan";
        }
        return "file parsial dibuang";
    }

    static void pulihkanDbLama(File dataFolder, File dbFile, File preBackup,
            boolean dbAdaSebelum) throws Exception {
        if (preBackup != null && preBackup.exists()) {

            pasangDbDariSalinan(dataFolder, preBackup);
        } else if (preBackup != null) {
            // Pre-backup sempat dicoba dibuat tetapi berkasnya tiada —
            // salinannya gagal di tengah dan dibersihkan copyFile (Audit
            // 578). Kegagalan terjadi sebelum DB live disentuh jalur
            // restore, jadi biarkan DB live apa adanya; jangan jatuh ke
            // cabang hapus di bawah.
            hapusStagingRestore(dataFolder);
        } else if (!dbAdaSebelum) {
            // Audit 2888: hapus hanya bila memang belum
            // ada DB sebelum restore (parsial restore
            // pada pemasangan segar). preBackup null juga
            // bisa berarti fase pre-backup gagal sebelum
            // penugasan padahal DB live ada - kasus itu
            // jatuh ke cabang bawah dan DB live dibiarkan.
            hapusStagingRestore(dataFolder);
            hapusWalShm(dataFolder);
            dbFile.delete();
        } else {
            hapusStagingRestore(dataFolder);
        }
    }

    static boolean pinAktif(boolean pinOn, String pinHash) {
        return pinOn && pinHash != null && !pinHash.isEmpty();
    }

    static boolean pinOnHasilRestore(boolean pinPerangkat, String hashPerangkat) {
        return pinAktif(pinPerangkat, hashPerangkat);
    }

    static final java.util.Set<String> KUNCI_STRING = new java.util.HashSet<>(
            java.util.Arrays.asList(ServerService.KEY_DATA_DIR, ServerService.KEY_PORT,
                    ServerService.KEY_UPDATE_VERSION, ServerService.KEY_ADMIN_TOKEN,
                    ServerService.KEY_DATABASE_URL,
                    ServerService.KEY_BIN_SHA, ServerService.KEY_BIN_PATCH,
                    ServerService.KEY_BIN_PILIH, ServerService.KEY_WV_PILIH,
                    KEY_TG_TOKEN, KEY_TG_CHAT, KEY_TG_PASS,
                    TgBot.KEY_TG_MENU_FP,
                    KEY_TG_LAST_FILE, KEY_TG_LAST_NAME,
                    "tg_notified_version", "wv_from_version",
                    "wv_fallback_for",
                    PinGate.KEY_PIN_HASH, "clip_hash"));

    // Audit 2819/3011: metadata era binary (versi terpasang,
    // SHA binary, pin pilihan binary/web-vault) TIDAK boleh
    // diimpor - backup tidak berisi binary-nya, jadi nilai dari
    // config hanya membuat penanda berbohong dan bisa mem-pin
    // ulang binary lama + SHA-nya. Era ditentukan berkas di
    // disk dan unduhan terverifikasi, bukan isi backup.
    static final java.util.Set<String> BOLEH_IMPOR = new java.util.HashSet<>(
            java.util.Arrays.asList(ServerService.KEY_PORT,
                    ServerService.KEY_AUTO_START,
                    ServerService.KEY_HTTPS, ServerService.KEY_AUTO_UPDATE,
                    ServerService.KEY_AUTO_UPDATE_WV,
                    ServerService.KEY_AUTO_RESTART_UPDATE,
                    ServerService.KEY_PORT_MIGRATED,
                    KEY_TG_AUTO));

    static final java.util.Set<String> KUNCI_BOOLEAN = new java.util.HashSet<>(
            java.util.Arrays.asList(ServerService.KEY_AUTO_START, ServerService.KEY_HTTPS,
                    ServerService.KEY_AUTO_UPDATE, ServerService.KEY_AUTO_UPDATE_WV,
                    ServerService.KEY_AUTO_RESTART_UPDATE, ServerService.KEY_PORT_MIGRATED,
                    KEY_TG_AUTO, "wizard_selesai",
                    PinGate.KEY_PIN_ON, KEY_BACKUP_TERTUNDA,
                    ServerService.KEY_START_TERTUNDA,
                    "tg_low_storage_notified", "home_log_expanded",
                    TgBot.KEY_TG_HAPUS_OK, TgBot.KEY_TG_HAPUS_WARN));

    static final java.util.Set<String> KUNCI_INT = new java.util.HashSet<>(
            java.util.Arrays.asList(PinGate.KEY_GAGAL,
                    KEY_TUNDA_JAM_HITUNG));

    static final java.util.Set<String> KUNCI_LONG = new java.util.HashSet<>(
            java.util.Arrays.asList(PinGate.KEY_KUNCI_SAMPAI, PinGate.KEY_KUNCI_ELAPSED,
                    KEY_TG_LAST, TgBot.KEY_TG_OFFSET, TgBot.KEY_TG_WALL_MAKS,
                    "wv_fallback_at", "clip_kedaluwarsa"));

    static boolean shaHexValid(String s) {
        if (s == null) {
            return false;
        }
        String t = s.trim();
        if (t.length() != 64) {
            return false;
        }
        for (int i = 0; i < t.length(); i++) {
            if (Character.digit(t.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    static Boolean koersiBoolean(Object v) {
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            long n = ((Number) v).longValue();
            if (n == 0 || n == 1) {
                return n == 1;
            }
            return null;
        }
        if (v instanceof String) {

            String t = (String) v;
            int dari = 0;
            int sampai = t.length();
            while (dari < sampai && t.charAt(dari) <= ' ') {
                dari++;
            }
            while (sampai > dari && t.charAt(sampai - 1) <= ' ') {
                sampai--;
            }
            int n = sampai - dari;
            if (n == 1) {
                char c = t.charAt(dari);
                if (c == '1') {
                    return Boolean.TRUE;
                }
                if (c == '0') {
                    return Boolean.FALSE;
                }
            } else if (n == 4 && cocokKata(t, dari, "true")) {
                return Boolean.TRUE;
            } else if (n == 5 && cocokKata(t, dari, "false")) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    private static boolean cocokKata(String t, int dari, String kata) {
        for (int i = 0; i < kata.length(); i++) {
            if (!Util.samaHurufAscii(t.charAt(dari + i), kata.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static Long koersiLong(Object v) {
        if (v instanceof Long) {
            return (Long) v;
        }
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    // Audit 2764: nilai rahasia di prefs disimpan terenkripsi
    // AES-GCM; kunci di AndroidKeyStore (API 23+). Di bawah
    // itu atau bila KeyStore gagal, nilai polos seperti
    // sebelumnya (tanpa regresi). Hash PIN tidak ikut:
    // ia sudah hash PBKDF2 tersaltir, dan kunci KeyStore
    // yang hilang akan membuatnya tak terbaca (gerbang
    // PIN bisa terbuka / pengguna terkunci).
    static final String[] KUNCI_RAHASIA = { KEY_TG_TOKEN, KEY_TG_PASS,
            KEY_ALARM_SECRET, ServerService.KEY_ADMIN_TOKEN,
            ServerService.KEY_DATABASE_URL };

    static boolean kunciRahasia(String kunci) {
        if (kunci == null) {
            return false;
        }
        for (String k : KUNCI_RAHASIA) {
            if (k.equals(kunci)) {
                return true;
            }
        }
        return false;
    }

    // Audit 3363: ketiga field dibaca di jalur cepat kunciEnkripsi()
    // di luar synchronized - volatile memberi happens-before edge
    // antara penulisan di dalam synchronized dan pembacaan cepat,
    // dan menutup robekan long di ARM 32-bit.
    private static volatile javax.crypto.SecretKey kunciEnkripsiCache;
    private static volatile boolean kunciEnkripsiGagal;

    // Audit 3040: kegagalan sementara KeyStore (belum
    // siap sesudah boot, galat sesaat) tak boleh dikunci
    // permanen sampai proses mati - stempel kegagalan
    // terakhir (elapsedRealtime) membuka coba lagi
    // sesudah jeda. kunciEnkripsiGagal kini hanya untuk
    // API < 23 yang memang permanen.
    // Audit 3363: volatile - stempel long non-volatile bisa robek
    // di ARM 32-bit dan dibaca basi di jalur cepat.
    private static volatile long kunciEnkripsiGagalPada;
    static final long JEDA_COBA_KUNCI_MS = 5L * 60L * 1000L;

    // Audit 3040: jeda coba-lagi kunci enkripsi.
    static boolean jedaCobaKunciLewat(long gagalPada, long kini) {
        return gagalPada == 0 || kini - gagalPada >= JEDA_COBA_KUNCI_MS;
    }

    private static javax.crypto.SecretKey kunciEnkripsi() {
        if (kunciEnkripsiCache != null || kunciEnkripsiGagal
                || !jedaCobaKunciLewat(kunciEnkripsiGagalPada,
                        android.os.SystemClock.elapsedRealtime())) {
            return kunciEnkripsiCache;
        }
        synchronized (TgBackup.class) {
            if (kunciEnkripsiCache != null || kunciEnkripsiGagal
                    || !jedaCobaKunciLewat(kunciEnkripsiGagalPada,
                            android.os.SystemClock.elapsedRealtime())) {
                return kunciEnkripsiCache;
            }
            try {
                if (android.os.Build.VERSION.SDK_INT < 23) {
                    kunciEnkripsiGagal = true;
                    return null;
                }
                java.security.KeyStore ks =
                        java.security.KeyStore.getInstance("AndroidKeyStore");
                ks.load(null);
                java.security.Key ada = ks.getKey("vw_rahasia", null);
                if (ada instanceof javax.crypto.SecretKey) {
                    kunciEnkripsiCache = (javax.crypto.SecretKey) ada;
                    kunciEnkripsiGagalPada = 0;
                    return kunciEnkripsiCache;
                }
                javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator
                        .getInstance("AES", "AndroidKeyStore");
                kg.init(new android.security.keystore.KeyGenParameterSpec
                        .Builder("vw_rahasia",
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                                | android.security.keystore.KeyProperties
                                        .PURPOSE_DECRYPT)
                        .setBlockModes(android.security.keystore.KeyProperties
                                .BLOCK_MODE_GCM)
                        .setEncryptionPaddings(android.security.keystore
                                .KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
                kunciEnkripsiCache = kg.generateKey();
                kunciEnkripsiGagalPada = 0;
                return kunciEnkripsiCache;
            } catch (Exception e) {
                // Audit 3040: catat stempel kegagalannya
                // saja - panggilan berikutnya sesudah jeda
                // mencoba lagi, bukan plaintext selamanya.
                kunciEnkripsiGagalPada =
                        android.os.SystemClock.elapsedRealtime();
                ServerService.catatLog("[tg] Kunci enkripsi prefs tak"
                        + " tersedia: " + e);
                return null;
            }
        }
    }

    static String simpanUntuk(String kunci, String nilai) {
        if (nilai == null || nilai.isEmpty() || !kunciRahasia(kunci)) {
            return nilai;
        }
        javax.crypto.SecretKey k = kunciEnkripsi();
        if (k == null) {
            return nilai;
        }
        try {
            byte[] gab = RahasiaKripto.enkripsi(k,
                    nilai.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return RahasiaKripto.AWALAN + android.util.Base64.encodeToString(
                    gab, android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            ServerService.catatLog("[tg] Enkripsi nilai prefs gagal: " + e);
            return nilai;
        }
    }

    // Audit 3603: nilai lama polos yang kebetulan diawali
    // "enc1:" bukan ciphertext - bentuk ciphertext sah =
    // base64 kanonik yang terdekode lebih panjang dari
    // IV 12 + tag GCM 16 byte. Bentuk tak sah dibaca
    // sebagai plaintext warisan dan disembuhkan
    // healkanStringPrefs; bentuk sah yang gagal dekripsi
    // (kunci hilang) tetap dianggap kosong.
    static boolean bentukCiphertextSah(String sisa) {
        if (sisa == null || sisa.isEmpty() || sisa.length() % 4 != 0) {
            return false;
        }
        int pad = 0;
        for (int i = 0; i < sisa.length(); i++) {
            char c = sisa.charAt(i);
            if (c == '=') {
                pad++;
                if (pad > 2) {
                    return false;
                }
            } else if (pad > 0 || !(c >= 'A' && c <= 'Z'
                    || c >= 'a' && c <= 'z' || c >= '0' && c <= '9'
                    || c == '+' || c == '/')) {
                return false;
            }
        }
        int terdekode = sisa.length() / 4 * 3 - pad;
        return terdekode > 12 + 16;
    }

    static boolean nilaiEncWarisanPolos(String tersimpan) {
        return tersimpan != null
                && tersimpan.startsWith(RahasiaKripto.AWALAN)
                && !bentukCiphertextSah(tersimpan.substring(
                        RahasiaKripto.AWALAN.length()));
    }

    // Audit 3677: sandi backup polos warisan yang
    // kebetulan berbentuk "enc1:" + base64 kanonik
    // >=40 aksara tak bisa dibedakan dari ciphertext
    // hanya dari bentuknya - dulu terbaca kosong dan
    // tak bisa dipakai. Bila kunci enkripsi tersedia
    // tetapi dekripsi tetap gagal (terbaca null),
    // nilai itu bukan ciphertext kunci ini, jadi
    // healkan membungkusnya sebagai plaintext sandi
    // agar terbaca utuh lagi. Khusus tg_pass: kunci
    // rahasia lain formatnya bukan pilihan bebas
    // pengguna, ciphertext asingnya tetap kosong.
    static boolean bungkusUlangEncTakTerbuka(String kunci,
            String tersimpan, String terbaca) {
        return KEY_TG_PASS.equals(kunci) && terbaca == null
                && tersimpan != null
                && tersimpan.startsWith(RahasiaKripto.AWALAN)
                && bentukCiphertextSah(tersimpan.substring(
                        RahasiaKripto.AWALAN.length()));
    }

    static String bukaUntuk(String kunci, String tersimpan, String bawaan) {
        if (tersimpan == null || !kunciRahasia(kunci)
                || !tersimpan.startsWith(RahasiaKripto.AWALAN)
                || nilaiEncWarisanPolos(tersimpan)) {
            return tersimpan;
        }
        javax.crypto.SecretKey k = kunciEnkripsi();
        if (k == null) {
            return bawaan;
        }
        try {
            byte[] gab = android.util.Base64.decode(
                    tersimpan.substring(RahasiaKripto.AWALAN.length()),
                    android.util.Base64.NO_WRAP);
            return new String(RahasiaKripto.dekripsi(k, gab),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            ServerService.catatLog("[tg] Nilai prefs terenkripsi tak"
                    + " terbaca - dianggap kosong.");
            return bawaan;
        }
    }

    static String amanString(SharedPreferences sp, String kunci, String bawaan) {
        if (sp == null) {
            return bawaan;
        }
        try {
            String v = sp.getString(kunci, bawaan);
            return v == null ? bawaan : bukaUntuk(kunci, v, bawaan);
        } catch (ClassCastException e) {
            String sembuh = null;
            try {
                Object v = sp.getAll().get(kunci);
                if (v != null) {
                    sembuh = String.valueOf(v);
                }
            } catch (Exception ignored) {
            }
            try {
                if (sembuh != null) {
                    // Audit 3182: rahasia non-String yang
                    // disembuhkan wajib tersimpan terenkripsi
                    // (pola yang sama seperti gelung pertama
                    // healkanStringPrefs).
                    sp.edit().putString(kunci, simpanUntuk(kunci, sembuh)).apply();
                    return sembuh;
                }
                sp.edit().remove(kunci).apply();
            } catch (Exception ignored) {
            }
            return bawaan;
        }
    }

    static boolean amanBoolean(SharedPreferences sp, String kunci, boolean bawaan) {
        if (sp == null) {
            return bawaan;
        }
        try {
            return sp.getBoolean(kunci, bawaan);
        } catch (ClassCastException e) {
            Boolean b = null;
            try {
                b = koersiBoolean(sp.getAll().get(kunci));
            } catch (Exception ignored) {
            }
            try {
                if (b != null) {
                    sp.edit().putBoolean(kunci, b).apply();
                    return b;
                }
                sp.edit().remove(kunci).apply();
            } catch (Exception ignored) {
            }
            return bawaan;
        }
    }

    static int amanInt(SharedPreferences sp, String kunci, int bawaan) {
        if (sp == null) {
            return bawaan;
        }
        try {
            return sp.getInt(kunci, bawaan);
        } catch (ClassCastException e) {
            Long n = null;
            try {
                Object v = sp.getAll().get(kunci);
                n = koersiLong(v);
            } catch (Exception ignored) {
            }
            try {
                if (n != null && n >= Integer.MIN_VALUE && n <= Integer.MAX_VALUE) {
                    sp.edit().putInt(kunci, n.intValue()).apply();
                    return n.intValue();
                }
                sp.edit().remove(kunci).apply();
            } catch (Exception ignored) {
            }
            return bawaan;
        }
    }

    static long amanLong(SharedPreferences sp, String kunci, long bawaan) {
        if (sp == null) {
            return bawaan;
        }
        try {
            return sp.getLong(kunci, bawaan);
        } catch (ClassCastException e) {
            Long n = null;
            try {
                n = koersiLong(sp.getAll().get(kunci));
            } catch (Exception ignored) {
            }
            try {
                if (n != null) {
                    sp.edit().putLong(kunci, n).apply();
                    return n;
                }
                sp.edit().remove(kunci).apply();
            } catch (Exception ignored) {
            }
            return bawaan;
        }
    }

    static long bacaStempelThrottle(Context ctx, String kunci) {
        if (ctx == null) {
            return 0;
        }
        try {
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            return amanLong(sp, kunci, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    // Audit 2895: pasangan stempel throttle (elapsed+wall)
    // adalah SATU fakta - ditulis dalam satu edit() agar
    // kematian proses di antaranya tidak menyisakan
    // pasangan tak konsisten (cap elapsed baru + wall
    // lama) yang membuat predikat satu-boot mengabaikan
    // stempel dan throttle hilang (backup duplikat).
    // Audit 2906: tiga stempel throttle boot
    // (elapsed+wall+count) ditulis dalam SATU
    // edit() - sebelumnya tiga apply() terpisah
    // bisa menyisakan kombinasi tercampur dari
    // dua boot berbeda bila proses mati di
    // antaranya (kelas yang ditutup 2895 untuk
    // pasangan alarm).
    static void simpanTigaStempelThrottle(Context ctx,
            String kunciElapsed, long nilaiElapsed,
            String kunciWall, long nilaiWall,
            String kunciCount, long nilaiCount) {
        if (ctx == null) {
            return;
        }
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(kunciElapsed, nilaiElapsed)
                    .putLong(kunciWall, nilaiWall)
                    .putLong(kunciCount, nilaiCount).apply();
        } catch (Exception ignored) {
        }
    }

    static void simpanPasanganStempelThrottle(Context ctx,
            String kunciElapsed, long nilaiElapsed,
            String kunciWall, long nilaiWall) {
        if (ctx == null) {
            return;
        }
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(kunciElapsed, nilaiElapsed)
                    .putLong(kunciWall, nilaiWall).apply();
        } catch (Exception ignored) {
        }
    }

    static void healkanStringPrefs(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            java.util.Map<String, ?> semua;
            try {
                semua = sp.getAll();
            } catch (Exception ignored) {
                return;
            }
            if (semua == null) {
                return;
            }
            SharedPreferences.Editor ed = sp.edit();
            boolean ubah = false;
            for (Map.Entry<String, ?> e : semua.entrySet()) {
                String k = e.getKey();
                Object v = e.getValue();
                if (v == null) {
                    continue;
                }
                if (KUNCI_STRING.contains(k)) {
                    if (!(v instanceof String)) {
                        // Audit 3182: rahasia non-String wajib
                        // terenkripsi dalam putaran yang sama -
                        // dulu ditulis balik plaintext dan gelung
                        // kedua (membaca snapshot lama) melewatinya,
                        // baru terenkripsi di start berikut.
                        ed.putString(k, simpanUntuk(k, String.valueOf(v)));
                        ubah = true;
                    }
                } else if (KUNCI_BOOLEAN.contains(k)) {
                    if (!(v instanceof Boolean)) {
                        Boolean b = koersiBoolean(v);
                        if (b == null) {
                            ed.remove(k);
                        } else {
                            ed.putBoolean(k, b);
                        }
                        ubah = true;
                    }
                } else if (KUNCI_INT.contains(k)) {
                    if (!(v instanceof Integer)) {
                        Long n = koersiLong(v);
                        if (n == null || n < Integer.MIN_VALUE
                                || n > Integer.MAX_VALUE) {
                            ed.remove(k);
                        } else {
                            ed.putInt(k, n.intValue());
                        }
                        ubah = true;
                    }
                } else if (KUNCI_LONG.contains(k)) {
                    if (!(v instanceof Long)) {
                        Long n = koersiLong(v);
                        if (n == null) {
                            ed.remove(k);
                        } else {
                            ed.putLong(k, n);
                        }
                        ubah = true;
                    }
                }
            }
            for (String k : KUNCI_RAHASIA) {
                Object sv = semua.get(k);
                if (sv instanceof String) {
                    String svs = (String) sv;
                    if (!svs.isEmpty()
                            && (!svs.startsWith(RahasiaKripto.AWALAN)
                                    || nilaiEncWarisanPolos(svs))) {
                        ed.putString(k, simpanUntuk(k, svs));
                        ubah = true;
                    } else if (!svs.isEmpty()
                            && kunciEnkripsi() != null
                            && bungkusUlangEncTakTerbuka(k, svs,
                                    bukaUntuk(k, svs, null))) {
                        // Audit 3677: sandi polos berbentuk
                        // ciphertext dibungkus enkripsi
                        // sungguhan; simpanUntuk yang gagal
                        // mengembalikan nilai sama sehingga
                        // percobaan berikutnya mengulang.
                        String bungkus = simpanUntuk(k, svs);
                        if (!bungkus.equals(svs)) {
                            ed.putString(k, bungkus);
                            ubah = true;
                        }
                    }
                }
            }
            if (ubah) {
                ed.apply();
            }
        } catch (Exception ignored) {
            ServerService.catatLog("[tg] Penyembuhan prefs string gagal: " + ignored);
        }
    }

    // Audit 3676: nilai mentah tersimpan dibaca apa
    // adanya untuk tulis-balik restore - dekripsi yang
    // gagal (KeyStore belum siap/hilang) dulu terbaca
    // kosong lalu menimpa token/sandi/admin permanen,
    // dan enkripsi yang gagal menurunkan ciphertext
    // jadi plaintext at-rest. Mentah non-String = null
    // (amanString sudah menyembuhkannya).
    static String nilaiMentahPrefs(SharedPreferences sp, String kunci) {
        if (sp == null) {
            return null;
        }
        try {
            Object v = sp.getAll().get(kunci);
            return v instanceof String ? (String) v : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    // Audit 3676: tulis-balik restore memakai nilai
    // mentah tersimpan bila ada, bukan hasil putaran
    // dekripsi->enkripsi yang bisa kosong/plaintext.
    static String nilaiTulisBalikRestore(String mentah,
            String hasilEnkripsi) {
        return mentah != null ? mentah : hasilEnkripsi;
    }

    static void applyPrefsFromJson(Context ctx, JSONObject prefs) throws Exception {
        if (prefs == null) {
            return;
        }
        SharedPreferences cur = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String keepToken = amanString(cur, KEY_TG_TOKEN, "");
        String keepChat = amanString(cur, KEY_TG_CHAT, "");
        String keepPass = amanString(cur, KEY_TG_PASS, "");
        String keepAdmin = amanString(cur, ServerService.KEY_ADMIN_TOKEN, "");
        String keepPinHash = amanString(cur, PinGate.KEY_PIN_HASH, "");
        int keepGagal = amanInt(cur, PinGate.KEY_GAGAL, 0);
        long keepKunci = amanLong(cur, PinGate.KEY_KUNCI_SAMPAI, 0);
        long keepOffset = amanLong(cur, TgBot.KEY_TG_OFFSET, 0);
        String keepOffsetBotId = amanString(cur, TgBot.KEY_TG_OFFSET_BOT_ID, "");
        // Audit 3676: potret mentah rahasia yang
        // dipertahankan, sebelum impor apa pun.
        String mentahToken = nilaiMentahPrefs(cur, KEY_TG_TOKEN);
        String mentahChat = nilaiMentahPrefs(cur, KEY_TG_CHAT);
        String mentahPass = nilaiMentahPrefs(cur, KEY_TG_PASS);
        String mentahAdmin = nilaiMentahPrefs(cur,
                ServerService.KEY_ADMIN_TOKEN);
        String mentahPinHash = nilaiMentahPrefs(cur, PinGate.KEY_PIN_HASH);
        String keepNotified = amanString(cur, "tg_notified_version", "");
        String keepWvFrom = amanString(cur, "wv_from_version", "");
        java.util.Map<String, Boolean> keepWv = new java.util.HashMap<>();
        for (Map.Entry<String, ?> e : cur.getAll().entrySet()) {
            if (e.getKey().startsWith("wv_notified_")
                    && e.getValue() instanceof Boolean) {
                keepWv.put(e.getKey(), (Boolean) e.getValue());
            }
        }

        SharedPreferences.Editor ed = cur.edit();

        Iterator<String> keys = prefs.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (ServerService.KEY_DATA_DIR.equals(k)) {
                continue;
            }
            if (!BOLEH_IMPOR.contains(k)) {
                continue;
            }
            Object v = prefs.get(k);

            if (KUNCI_STRING.contains(k)) {
                String teks = null;
                if (v instanceof String) {
                    teks = (String) v;
                } else if (v instanceof Number) {
                    teks = String.valueOf(v);
                }
                if (teks != null) {
                    if (ServerService.KEY_PORT.equals(k)) {

                        ed.putString(k, ServerService.normalisasiPort(teks));
                    } else {
                        ed.putString(k, teks);
                    }
                }
                continue;
            }
            if (KUNCI_BOOLEAN.contains(k)) {
                if (v instanceof Boolean) {
                    ed.putBoolean(k, (Boolean) v);
                } else {
                    Boolean b = koersiBoolean(v);
                    if (b != null) {
                        ed.putBoolean(k, b);
                    }
                }
                continue;
            }

        }
        // Audit 3676: rahasia tak diimpor ditulis balik
        // persis seperti tersimpan - tak dihapus saat
        // dekripsi gagal, tak jadi plaintext saat
        // enkripsi gagal.
        ed.putString(KEY_TG_TOKEN, nilaiTulisBalikRestore(mentahToken,
                simpanUntuk(KEY_TG_TOKEN, keepToken)));
        ed.putString(KEY_TG_CHAT, nilaiTulisBalikRestore(mentahChat,
                simpanUntuk(KEY_TG_CHAT, keepChat)));
        ed.putString(KEY_TG_PASS, nilaiTulisBalikRestore(mentahPass,
                simpanUntuk(KEY_TG_PASS, keepPass)));
        if (mentahAdmin != null && !mentahAdmin.isEmpty()) {
            ed.putString(ServerService.KEY_ADMIN_TOKEN, mentahAdmin);
        } else if (!keepAdmin.isEmpty()) {
            ed.putString(ServerService.KEY_ADMIN_TOKEN, simpanUntuk(ServerService.KEY_ADMIN_TOKEN, keepAdmin));
        } else {
            ed.remove(ServerService.KEY_ADMIN_TOKEN);
        }
        if (mentahPinHash != null && !mentahPinHash.isEmpty()) {
            ed.putString(PinGate.KEY_PIN_HASH, mentahPinHash);
        } else if (!keepPinHash.isEmpty()) {
            ed.putString(PinGate.KEY_PIN_HASH, keepPinHash);
        } else {
            ed.remove(PinGate.KEY_PIN_HASH);
        }

        ed.putInt(PinGate.KEY_GAGAL, keepGagal);
        ed.putLong(PinGate.KEY_KUNCI_SAMPAI, keepKunci);
        ed.putBoolean(PinGate.KEY_PIN_ON,
                pinOnHasilRestore(amanBoolean(cur, PinGate.KEY_PIN_ON, false), keepPinHash));

        ed.putLong(TgBot.KEY_TG_OFFSET, keepOffset);
        ed.putString(TgBot.KEY_TG_OFFSET_BOT_ID, keepOffsetBotId);
        if (!prefs.has("tg_notified_version") && !keepNotified.isEmpty()) {
            ed.putString("tg_notified_version", keepNotified);
        }
        if (!prefs.has("wv_from_version") && !keepWvFrom.isEmpty()) {
            ed.putString("wv_from_version", keepWvFrom);
        }
        for (Map.Entry<String, Boolean> e : keepWv.entrySet()) {
            if (!prefs.has(e.getKey())) {
                ed.putBoolean(e.getKey(), e.getValue());
            }
        }
        ed.apply();
    }

    static void salinPendampingWal(File dataFolder, File backupDir,
                                   File preBackup) throws Exception {
        File wal = new File(dataFolder, "db.sqlite3-wal");
        if (wal.isFile()) {
            copyFile(wal, new File(backupDir, preBackup.getName() + "-wal"));
        }
        File shm = new File(dataFolder, "db.sqlite3-shm");
        if (shm.isFile()) {
            copyFile(shm, new File(backupDir, preBackup.getName() + "-shm"));
        }
    }

    static void hapusWalShm(File dataFolder) {
        if (dataFolder == null) {
            return;
        }
        new File(dataFolder, "db.sqlite3-wal").delete();
        new File(dataFolder, "db.sqlite3-shm").delete();
    }

    // Audit 3137: peta throttle ini static seumur proses dan
    // kunci snapshot sekali-pakai (vwsnap-...) tak pernah
    // dipakai ulang - tanpa batas ia tumbuh tanpa henti
    // (ratusan kunci/backup dengan banyak lampiran).
    // Batasi ke 256 entri (~50 KB); saat penuh, entri
    // terlama dibuang - kunci yang terbuang hanya
    // membuat sapuan sekali-jam folder itu jalan sekali
    // lebih awal, bukan salah.
    static final int BATAS_SAPU_SALIN = 256;

    static final java.util.Map<String, Long> terakhirSapuSalin =
            new java.util.concurrent.ConcurrentHashMap<>();

    static void batasiSapuSalin() {
        if (terakhirSapuSalin.size() <= BATAS_SAPU_SALIN) {
            return;
        }
        java.util.List<java.util.Map.Entry<String, Long>> entri =
                new java.util.ArrayList<>(terakhirSapuSalin.entrySet());
        // Audit 3137 (tindak lanjut): List.sort butuh API 24 -
        // minSdk 21, jadi pakai Collections.sort (aturan #7,
        // pelajaran Maraton-178). Lint CI menolak List.sort.
        java.util.Collections.sort(entri,
                (a, b) -> Long.compare(a.getValue(), b.getValue()));
        int buang = entri.size() - BATAS_SAPU_SALIN;
        for (int i = 0; i < buang; i++) {
            terakhirSapuSalin.remove(entri.get(i).getKey());
        }
    }

    static void copyFile(File src, File dst) throws Exception {
        // Audit 2810: salin kini atomik - tulis ke berkas
        // sementara di folder yang sama, sinkron, periksa
        // panjang, baru ganti nama ke tujuan. Cara lama
        // menulis langsung ke tujuan: pengecualian memang
        // dibersihkan (Audit 578), tetapi proses yang MATI
        // di tengah salin meninggalkan tujuan terpotong di
        // cakram, dan pemanggil yang menilainya dari
        // keberadaan berkas (migrasi TLS) menganggapnya
        // sudah tersalin utuh.
        File induk = dst.getParentFile();
        // Audit 2820: sapu yatim .salin- lama di
        // folder tujuan sebelum menyalin lagi.
        // Audit 3118: sapu paling sekali sejam per
        // folder - salinan massal (snapshot lampiran)
        // dulu menyapu folder yang sama di tiap
        // berkas (O(N^2) stat); yatim berumur >1 jam
        // tetap tersapu pada salinan pertama sesudah
        // jeda sejam.
        if (induk != null) {
            long kini = System.currentTimeMillis();
            String kunci = induk.getAbsolutePath();
            Long lalu = terakhirSapuSalin.get(kunci);
            if (lalu == null || kini - lalu > 3600_000L) {
                terakhirSapuSalin.put(kunci, kini);
                batasiSapuSalin();
                bersihkanSisaSalin(induk, kini);
            }
        }
        String namaTmp = dst.getName() + ".salin-"
                + Long.toHexString(System.nanoTime());
        File tmp = induk == null
                ? new File(namaTmp) : new File(induk, namaTmp);
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fis.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
            fos.getFD().sync();
        } catch (Exception e) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw e;
        }

        if (src.length() != tmp.length()) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw new IOException("Salin file tak lengkap (" + src.getName()
                    + ": " + src.length() + " -> " + tmp.length() + ").");
        }
        if (!tmp.renameTo(dst)) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw new IOException("Gagal memasang hasil salin ("
                    + dst.getName() + ").");
        }
    }

    // Audit 2820: proses yang mati sesudah berkas
    // sementara .salin- tertulis tetapi sebelum
    // renameTo/penghapusan meninggalkan yatim
    // permanen di folder tujuan. Sapuan berjaga
    // umur (1 jam) pada salinan berikutnya ke
    // folder yang sama membersihkannya tanpa
    // menyentuh berkas sementara milik salinan
    // lain yang masih berjalan.
    // Audit 2840: nama sisa salin yang sah
    // persis pola temp copyFile -
    // <nama-tujuan>.salin-<hex nanoTime>;
    // pola longgar contains(".salin-") versi
    // 2820 ikut menghapus berkas pengguna
    // yang namanya kebetulan mengandung
    // potongan itu.
    static boolean namaSisaSalin(String nama) {
        if (nama == null) {
            return false;
        }
        int i = nama.lastIndexOf(".salin-");
        if (i <= 0) {
            return false;
        }
        String ekor = nama.substring(i + 7);
        if (ekor.isEmpty()) {
            return false;
        }
        for (int k = 0; k < ekor.length(); k++) {
            char c = ekor.charAt(k);
            if (!((c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    // Audit 2982: umur efektif berkas untuk sapuan
    // TTL. Stempel di masa depan (berkas dibuat saat
    // jam STB maju, lalu jam dikoreksi mundur) dihitung
    // BASI - dulu umur negatif di-clamp ke 0 sehingga
    // artefak sensitif lolos sapuan selama rollback.
    static long umurBerkasSapu(long mtimeMs, long kiniMs, long ttlMs) {
        if (mtimeMs > kiniMs) {
            return ttlMs + 1;
        }
        return kiniMs - mtimeMs;
    }

    static int bersihkanSisaSalin(File dir, long kiniMs) {
        if (dir == null) {
            return 0;
        }
        File[] daftar = dir.listFiles();
        if (daftar == null) {
            return 0;
        }
        int terhapus = 0;
        for (File f : daftar) {
            if (f.isFile()
                    && namaSisaSalin(f.getName())
                    && umurBerkasSapu(f.lastModified(), kiniMs,
                            3600_000L) > 3600_000L) {
                if (f.delete()) {
                    terhapus++;
                }
            }
        }
        return terhapus;
    }

    static boolean adaSegmenDotDot(String n) {

        if (n == null || n.isEmpty()) {
            return false;
        }
        int mulai = 0;
        int len = n.length();
        for (int i = 0; i <= len; i++) {
            if (i == len || n.charAt(i) == '/') {
                int l = i - mulai;
                if (l == 2 && n.charAt(mulai) == '.' && n.charAt(mulai + 1) == '.') {
                    return true;
                }
                mulai = i + 1;
            }
        }
        return false;
    }

    // Audit 3598: segmen kosong dan "." di tengah nama
    // dirapikan agar varian attachments/./x dan
    // attachments//x ternormalisasi sama dengan
    // attachments/x - cek entri ganda lalu menangkapnya.
    static String rapikanSegmenZip(String n) {
        if (n == null) {
            return null;
        }
        boolean akhirSlash = n.endsWith("/");
        StringBuilder sb = new StringBuilder();
        for (String seg : n.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(seg);
        }
        if (akhirSlash && sb.length() > 0) {
            sb.append('/');
        }
        return sb.toString();
    }

    static String normalisasiEntriZip(String name) {
        if (name == null) {
            return null;
        }
        String n = name.replace('\\', '/');
        while (n.startsWith("/")) {
            n = n.substring(1);
        }
        n = rapikanSegmenZip(n);
        if (n.isEmpty() || adaSegmenDotDot(n) || n.contains(":")) {
            return null;
        }
        if (diterimaEntriZip(n)) {
            return n;
        }

        int i = n.indexOf('/');
        if (i > 0) {
            String bungkus = n.substring(0, i);
            String sisa = n.substring(i + 1);
            if (!bungkus.isEmpty() && !bungkus.equals(".") && !bungkus.equals("..")
                    && !sisa.isEmpty() && diterimaEntriZip(sisa)) {
                return sisa;
            }
        }
        return null;
    }

    static boolean bolehTulisRestore(String nama) {
        if (nama == null) {
            return false;
        }
        // Audit 1538: nama berakhiran .restore-tmp tidak pernah
        // isi backup yang sah (itu akhiran staging internal;
        // pengumpulan backup Audit 1530 pun melewatinya) —
        // menerimanya memasang berkas sampah sebagai berkas
        // akhir yang lalu tak ter-backup dan tersapu restore
        // berikutnya.
        // Audit 1555: akhiran .bak sama nasibnya — itu nama
        // sisa swap gantiAtomik; memasangnya sebagai berkas
        // akhir membuat pemulihan pohon .bak saat start
        // (Audit 1540) menghapus/mengganti namanya.
        if (nama.endsWith(".restore-tmp") || nama.endsWith(".bak")) {
            return false;
        }
        if (nama.equals("db.sqlite3") || nama.equals("db.sqlite3-wal")
                || nama.equals("db.sqlite3-shm")) {
            return true;
        }
        // Audit 1461: kunci RSA sesi + lampiran/kiriman. Nama di
        // sini sudah dinormalisasi (segmen ".." ditolak
        // normalisasiEntriZip) dan loop ekstrak memeriksa ulang
        // jalur kanonik tiap entri.
        if (nama.equals("rsa_key.pem") || nama.equals("rsa_key.der")) {
            return true;
        }
        if ((nama.startsWith("attachments/") && nama.length() > 12)
                || (nama.startsWith("sends/") && nama.length() > 6)) {
            return true;
        }
        // Audit 3746: entri direktori akar folder kosong
        // hasil backup kini diterima restore.
        if (nama.equals("attachments/") || nama.equals("sends/")) {
            return true;
        }
        return nama.equals("tls") || nama.equals("tls/ca.pem")
                || nama.equals("tls/cert.pem") || nama.equals("tls/key.pem")
                || nama.equals("tls/ca-key.pem");
    }

    // Audit 1143: package-private agar keputusan allowlist-nya
    // teruji JVM langsung (dulu private tanpa asersi langsung).
    static boolean diterimaEntriZip(String n) {
        if (n.isEmpty() || adaSegmenDotDot(n) || n.contains(":")) {
            return false;
        }
        if (n.equals("app-config.json") || n.equals("tls")) {
            return true;
        }

        if (n.equals("db.sqlite3") || n.equals("db.sqlite3-wal")
                || n.equals("db.sqlite3-shm")) {
            return true;
        }

        // Audit 1461: kunci RSA sesi + isi folder lampiran dan
        // kiriman (segmen ".." sudah ditolak di kepala metode).
        if (n.equals("rsa_key.pem") || n.equals("rsa_key.der")) {
            return true;
        }
        if ((n.startsWith("attachments/") && n.length() > 12)
                || (n.startsWith("sends/") && n.length() > 6)) {
            return true;
        }
        // Audit 3746: entri direktori akar folder kosong.
        if (n.equals("attachments/") || n.equals("sends/")) {
            return true;
        }

        return n.equals("tls/ca.pem") || n.equals("tls/cert.pem")
                || n.equals("tls/key.pem") || n.equals("tls/ca-key.pem");
    }

    static boolean isSqliteFile(File f) {

        try {
            if (f == null || f.length() < 512) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        byte[] head = new byte[16];
        try (FileInputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < head.length) {
                int n = in.read(head, off, head.length - off);
                if (n <= 0) {
                    return false;
                }
                off += n;
            }
        } catch (Exception e) {
            return false;
        }
        byte[] magic = MAGIC_SQLITE;
        for (int i = 0; i < magic.length; i++) {
            if (head[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    static final int BATAS_CONFIG_JSON = 1024 * 1024;

    static final int BATAS_TLS_POTRET = 1024 * 1024;

    static byte[] readAllBytes(InputStream in) throws Exception {
        return bacaTerbatas(in, BATAS_CONFIG_JSON);
    }

    static void tulisAscii(OutputStream os, String s) throws IOException {
        if (os == null || s == null || s.isEmpty()) {
            return;
        }
        int n = s.length();
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) s.charAt(i);
        }
        os.write(b);
    }

    // Audit 1466: satu-satunya pembaca badan respons Telegram —
    // aliran masukan untuk 2xx, aliran galat selain itu; aliran
    // yang tak ada menghasilkan "". Enam titik panggil yang dulu
    // menyalin pola baca ini sekarang lewat sini.
    static String bacaResponsTelegram(HttpURLConnection conn, int code)
            throws IOException {
        InputStream mentah = (code >= 200 && code < 300)
                ? conn.getInputStream() : conn.getErrorStream();
        if (mentah == null) {
            return "";
        }
        try (InputStream is = mentah) {
            return bacaResponsBatas(is);
        }
    }

    // Audit 1466: bunyi catatan tunggu sesudah kena 429, sama di
    // semua titik panggil POST (label = awalan khas titik itu).
    static String pesanLimitTelegram(String label, long jedaMs) {
        return "[tg] " + label + " - tunggu " + (jedaMs / 1000)
                + " dtk lalu coba lagi.";
    }

    // Audit 1466: tunggu sesudah kena 429 sesuai retry_after pada
    // badan respons, dengan catatan log bersama.
    static void tungguLimitTelegram(String label, String body)
            throws InterruptedException {
        long jeda = jedaRetryAfterMs(body);
        ServerService.catatLog(pesanLimitTelegram(label, jeda));
        Thread.sleep(jeda);
    }

    static String bacaResponsBatas(InputStream in) {
        try {
            return new String(bacaTerbatas(in, 1024 * 1024), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static byte[] bacaTerbatas(InputStream in, long batas) throws Exception {
        return Util.bacaTerbatas(in, batas,
                "Ukuran data melebihi batas " + batas + " byte.");
    }

    private static final java.util.Map<String, long[]> FOLDER_SIZE_CACHE =
            new java.util.HashMap<>();
    private static final long FOLDER_SIZE_TTL_MS = 60_000;

    public static long folderBytesCached(File dir) {
        if (dir == null) {
            return 0;
        }

        String key = dir.getAbsolutePath();

        long now = SystemClock.elapsedRealtime();
        synchronized (FOLDER_SIZE_CACHE) {
            long[] hit = FOLDER_SIZE_CACHE.get(key);
            if (hit != null && now - hit[1] < FOLDER_SIZE_TTL_MS) {
                return hit[0];
            }
        }
        long size = folderBytesWalk(dir);
        synchronized (FOLDER_SIZE_CACHE) {
            if (FOLDER_SIZE_CACHE.size() > 64) {
                FOLDER_SIZE_CACHE.clear();
            }
            FOLDER_SIZE_CACHE.put(key, new long[]{size, now});
        }
        return size;
    }

    static long folderBytesWalk(File file) {
        // Audit 3272: teruskan basis kanonik akar walk - cabang yang
        // kanonnya lolos dari akar (symlink ke luar folder data)
        // ditolak, seperti penjaga di salinFolderStabil. Basisnya
        // KANON INDUK (pola Audit 3265), bukan kanon akar sendiri:
        // bila akar sendiri symlink ke luar, kanonnya = target luar
        // dan penjaga berbasis akar lolos untuk seluruh sub-pohon
        // luar. Symlink ke direktori DI DALAM induk tetap diizinkan
        // (masih dalam pohon, sesuai maksud Audit 1540).
        String basis = null;
        try {
            File induk = file == null ? null : file.getParentFile();
            basis = induk == null ? null : induk.getCanonicalPath();
        } catch (Exception ignored) {
        }
        return folderBytesWalk(file, 0, new java.util.HashSet<String>(), basis);
    }

    private static long folderBytesWalk(File file, int dalam,
            java.util.Set<String> kunjung, String basis) {

        if (dalam > 32) {
            return 0;
        }
        if (file.isDirectory()) {
            try {
                String kanon = file.getCanonicalPath();
                if (!kunjung.add(kanon)) {
                    return 0;
                }
                // Audit 3272: cabang yang kanonnya lolos dari induk
                // akar walk (symlink ke luar) tak dihitung - estimasi
                // ruang dulu berjalan ke pohon luar tanpa batas.
                if (basis != null
                        && !kanon.startsWith(basis + File.separator)) {
                    return 0;
                }
            } catch (Exception ignored) {
            }
            File[] children = file.listFiles();
            if (children != null) {
                long sum = 0;
                for (File c : children) {
                    sum += folderBytesWalk(c, dalam + 1, kunjung, basis);
                }
                return sum;
            }
            return 0;
        }
        // Audit 3272: berkas yang kanonnya lolos dari induk akar
        // walk (symlink ke luar) tak dihitung - zip sendiri melewati
        // symlink keluar, jadi estimasi harus sepakat dengannya.
        try {
            String kanon = file.getCanonicalPath();
            if (basis != null
                    && !kanon.startsWith(basis + File.separator)) {
                return 0;
            }
        } catch (Exception ignored) {
        }
        return file.length();
    }

    static boolean hex32(String s) {
        if (s == null || s.length() != 32) {
            return false;
        }
        for (int i = 0; i < 32; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    static long hariLokal(long ms) {
        long offset = java.util.TimeZone.getDefault().getOffset(ms);
        return (ms + offset) / 86400000L;
    }

    public static String backupTimestamp() {
        return Util.formatTanggalSekarang("yyyyMMdd-HHmmss-SSS");
    }

    public static String stempelUnik() {
        long acak = SECURE_RANDOM.nextLong() & 0xFFFFFFFFFFFFL;
        return backupTimestamp() + "-" + Util.hex12(acak);
    }

    @SuppressLint("UsableSpace")
    public static long freeBytes(String dirPath) {
        try {
            StatFs sf = new StatFs(dirPath);
            return sf.getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    static java.util.List<String> folderCekRuangBackup(String dataDir,
                                                      String cacheDir) {
        java.util.ArrayList<String> hasil = new java.util.ArrayList<>(2);
        if (cacheDir != null && !cacheDir.trim().isEmpty()) {
            hasil.add(cacheDir);
        }
        if (dataDir != null && !dataDir.trim().isEmpty()
                && !hasil.contains(dataDir)) {
            hasil.add(dataDir);
        }
        return hasil;
    }

    static long panjangBerkas(File f) {
        return f != null && f.isFile() ? f.length() : 0;
    }

    static long ruangBackupDibutuhkan(long isiDb, long isiLampiran,
                                      boolean folderCache,
                                      boolean terenkripsi) {
        return ruangBackupDibutuhkan(isiDb, isiLampiran,
                folderCache, terenkripsi, false);
    }

    // Audit 3567: satu filesystem = puncak gabungan yang
    // dinilai di kedua folder: terenkripsi zip (cache) +
    // .enc (data) + dekripsi roundtrip (cache) ~3x ukuran
    // sumber; polos snapshot + zip ~2x. Beda filesystem:
    // puncak per folder seperti semula.
    static long ruangBackupDibutuhkan(long isiDb, long isiLampiran,
                                      boolean folderCache,
                                      boolean terenkripsi,
                                      boolean satuFilesystem) {
        long db = Math.max(0L, isiDb);
        long lampiran = Math.max(0L, isiLampiran);
        long butuh;
        if (satuFilesystem) {
            butuh = terenkripsi ? 3L * (db + lampiran)
                    : 2L * (db + lampiran);
        } else if (folderCache) {
            butuh = terenkripsi ? 2L * db + 2L * lampiran : db + lampiran;
        } else {
            butuh = db + lampiran;
        }
        butuh += 5L * 1024 * 1024;
        return Math.max(butuh, 10L * 1024 * 1024);
    }

    // Audit 3567: puncak restore - staging isi zip +
    // pre-backup DB lama + margin.
    static long ruangRestoreDibutuhkan(long isiZip, long isiDbLama) {
        long butuh = Math.max(0L, isiZip) + Math.max(0L, isiDbLama)
                + 5L * 1024 * 1024;
        return Math.max(butuh, 10L * 1024 * 1024);
    }

    // Audit 3567: dua jalur satu filesystem bila st_dev
    // sama; gagal stat = anggap sama (fail-closed, puncak
    // gabungan yang dinilai).
    static boolean satuFilesystem(String a, String b) {
        if (a == null || a.trim().isEmpty()
                || b == null || b.trim().isEmpty()) {
            return false;
        }
        try {
            long devA = android.system.Os.stat(a.trim()).st_dev;
            long devB = android.system.Os.stat(b.trim()).st_dev;
            return devA == devB;
        } catch (Exception e) {
            return true;
        }
    }

    private static final java.util.Map<String, long[]> MEMO_BEBAS =
            new java.util.HashMap<>();
    private static final long MEMO_BEBAS_TTL_MS = 30_000;

    // Audit 3489: kesegaran memo ruang bebas - murni agar
    // teruji JVM. Stempel masa depan (jam monotonik tak
    // pernah mundur, jadi hanya dari memo rusak) tak segar.
    static boolean memoBebasMasihSegar(long stempel, long kini) {
        return kini >= stempel && kini - stempel < MEMO_BEBAS_TTL_MS;
    }

    public static long freeBytes(Context ctx, String dirPath) {
        if (dirPath != null) {
            long now = SystemClock.elapsedRealtime();
            synchronized (MEMO_BEBAS) {
                if (MEMO_BEBAS.size() > 16) {
                    MEMO_BEBAS.clear();
                }
                long[] hit = MEMO_BEBAS.get(dirPath);
                if (hit != null && memoBebasMasihSegar(hit[1], now)) {
                    return hit[0];
                }
            }
            long nilai = freeBytesAktual(ctx, dirPath);
            synchronized (MEMO_BEBAS) {
                MEMO_BEBAS.put(dirPath, new long[]{nilai, now});
            }
            return nilai;
        }
        return freeBytes(dirPath);
    }

    // Audit 3489: ukur ruang bebas TANPA memo - gerbang yang
    // menilai sesudah penulisan besar (ekstrak web-vault
    // sesudah zip terunduh) tak boleh menerima sisa ruang
    // sebelum penulisan itu; memo 30 detik melebihkan sisa
    // sebesar zip dan ekstrak mengisi disk di tengah jalan.
    // Hasil segar ikut menyegarkan memo.
    public static long freeBytesSegar(Context ctx, String dirPath) {
        if (dirPath == null) {
            return freeBytes(dirPath);
        }
        long nilai = freeBytesAktual(ctx, dirPath);
        synchronized (MEMO_BEBAS) {
            MEMO_BEBAS.put(dirPath, new long[]{nilai,
                    SystemClock.elapsedRealtime()});
        }
        return nilai;
    }

    private static long freeBytesAktual(Context ctx, String dirPath) {
        if (ctx != null && dirPath != null && Build.VERSION.SDK_INT >= 26) {
            try {
                StorageManager sm = (StorageManager) ctx.getSystemService(
                        Context.STORAGE_SERVICE);
                if (sm != null) {
                    UUID uuid = sm.getUuidForPath(new File(dirPath));
                    if (uuid != null) {
                        return sm.getAllocatableBytes(uuid);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return freeBytes(dirPath);
    }

    public static String humanBytes(long bytes) {
        if (bytes < 0) {
            return "?";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return satuDesimal(bytes, 1024, "KB");
        }
        if (bytes < 1024L * 1024 * 1024) {
            return satuDesimal(bytes, 1048576, "MB");
        }
        if (bytes < 1024L * 1024 * 1024 * 1024) {
            return satuDesimal(bytes, 1073741824, "GB");
        }
        return satuDesimal(bytes, 1099511627776L, "TB");
    }

    static String satuDesimal(long bytes, long unit, String suffix) {
        if (unit <= 0) {
            return bytes + " " + suffix;
        }

        long bulat = bytes / unit;
        long desimal = (bytes % unit * 10 + unit / 2) / unit;
        if (desimal >= 10) {
            bulat += 1;
            desimal = 0;
        }
        return bulat + "." + desimal + " " + suffix;
    }

    static boolean sudahGantiHari(long lastBackupMs, long sekarangMs) {
        if (lastBackupMs <= 0) {
            return true;
        }
        return hariLokal(lastBackupMs) != hariLokal(sekarangMs);
    }

    static long nextMidnight(long acuanMs) {
        java.util.TimeZone zona = java.util.TimeZone.getDefault();
        long offset = zona.getOffset(acuanMs);
        long hari = (acuanMs + offset) / 86400000L;
        long kandidat = (hari + 1) * 86400000L - offset;
        // Koreksi offset diiterasi sampai stabil: satu lintasan meleset
        // satu jam bila transisi DST terjadi tepat di batas hari (pukul
        // 00:00 dilompati) — kandidat pertama jatuh pukul 23:01 di hari
        // yang sama. Terbukti porting Python 1:1 atas 5.840 hari-zona:
        // hanya 4 kasus anomali itu yang berubah, sisanya identik, dan
        // hasil tak pernah waktu lampau (Audit 590).
        for (int i = 0; i < 4; i++) {
            long koreksi = (hari + 1) * 86400000L - zona.getOffset(kandidat);
            if (koreksi == kandidat) {
                break;
            }
            kandidat = koreksi;
        }
        return kandidat + 60000L;
    }

    public static void schedule(Context ctx, boolean enable) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        Intent intent = new Intent(ctx, AlarmReceiver.class)
                .setAction(AlarmReceiver.ACTION_HARIAN)
                .putExtra(AlarmReceiver.EXTRA_RAHASIA, rahasiaAlarm(ctx));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, REQ_HARIAN, intent, flags);
        if (enable) {
            long trigger = nextMidnight(System.currentTimeMillis());
            boolean exact = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
            if (exact && Build.VERSION.SDK_INT >= 31) {

                try {
                    exact = am.canScheduleExactAlarms();
                } catch (Exception ignored) {
                    exact = false;
                }
            }
            if (!exact) {
                ServerService.catatLog("[tg] Backup harian tidak tepat waktu: izin exact alarm"
                        + " ditolak - beri izin Alarms & reminders agar backup tengah malam pas.");
            }
            try {
                if (exact) {

                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
                } else {
                    am.setInexactRepeating(AlarmManager.RTC_WAKEUP, trigger,
                            AlarmManager.INTERVAL_DAY, pi);
                }
            } catch (Exception e) {

                try {
                    am.setInexactRepeating(AlarmManager.RTC_WAKEUP, trigger,
                            AlarmManager.INTERVAL_DAY, pi);
                } catch (Exception ignored) {
                    ServerService.catatLog("[tg] Jadwal backup harian cadangan gagal dipasang: " + ignored);
                }
            }
        } else {
            am.cancel(pi);

            try {
                Intent lawas = new Intent(ctx, AlarmReceiver.class);
                PendingIntent piLawas = PendingIntent.getBroadcast(ctx, REQ_HARIAN, lawas, flags);
                am.cancel(piLawas);
            } catch (Exception ignored) {
            }

            try {
                Intent tunda = new Intent(ctx, AlarmReceiver.class)
                        .setAction(AlarmReceiver.ACTION_TUNDA);
                PendingIntent piTunda = PendingIntent.getBroadcast(
                        ctx, REQ_TUNDA_BOOT, tunda, flags);
                am.cancel(piTunda);
            } catch (Exception ignored) {
            }
        }
    }
}
