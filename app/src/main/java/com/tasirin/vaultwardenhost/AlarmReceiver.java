package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class AlarmReceiver extends BroadcastReceiver {

    public static final String ACTION_HARIAN =
            "com.tasirin.vaultwardenhost.ALARM_HARIAN";

    public static final String ACTION_TUNDA =
            "com.tasirin.vaultwardenhost.ALARM_TUNDA_BOOT";

    public static final String ACTION_START_SERVER =
            "com.tasirin.vaultwardenhost.ALARM_START_SERVER";

    public static final String ACTION_CEK_UPDATE =
            "com.tasirin.vaultwardenhost.ALARM_CEK_UPDATE";

    public static final String EXTRA_AKSI_LANJUTAN =
            "com.tasirin.vaultwardenhost.ALARM_AKSI_LANJUTAN";

    // Audit 3566: token sekali-konsumsi trampolin -
    // penyerahan pertama (exact atau cadangan) mengonsumsinya.
    public static final String EXTRA_TRAMPOLIN_TOKEN =
            "com.tasirin.vaultwardenhost.ALARM_TRAMPOLIN_TOKEN";

    public static final String EXTRA_RAHASIA =
            "com.tasirin.vaultwardenhost.ALARM_SECRET";

    static final long THROTTLE_ALARM_MS = 60_000;
    static final long BATAS_TAHAN_PENDING_CEK_MS = 8_000;
    private static volatile long terakhirAlarmElapsed = 0;
    private static volatile long terakhirWaktuElapsed = 0;

    // Audit 3510: cek-lalu-simpan throttle wajib atomik -
    // tanpa kunci dua siaran bersamaan sama-sama membaca
    // stempel lama dan sama-sama lolos.
    static final Object KUNCI_THROTTLE = new Object();

    static final String KEY_THROTTLE_ALARM_ELAPSED = "alarm_throttle_elapsed";
    static final String KEY_THROTTLE_WAKTU_ELAPSED = "alarm_throttle_waktu_elapsed";
    static final String KEY_THROTTLE_ALARM_WALL = "alarm_throttle_wall";
    static final String KEY_THROTTLE_WAKTU_WALL = "alarm_throttle_waktu_wall";

    // Audit 2879: stempel elapsedRealtime
    // mentah tak punya identitas boot -
    // peninggalan boot PENDEK sebelumnya
    // bisa menelan alarm harian di boot
    // baru. Stempel kini berpasangan cap
    // jam dinding dan hanya dipercaya
    // bila kedua jam maju konsisten
    // (satu boot); selain itu diabaikan
    // (gagal-terbuka: alarm tetap jalan).
    // Audit 2892: toleransi diperketat
    // 120 dtk -> 10 dtk. Pasangan cap
    // ditulis nyaris serentak (elapsed
    // dari pemanggil, wall di dalam
    // simpanThrottle), jadi selisih epoch
    // boot yang besar hanya berarti jam
    // dinding meloncat jauh atau BOOT
    // BERBEDA; toleransi 120 dtk masih
    // memvalidasi palsu cap boot lama
    // pada reboot cepat (mati <= ~2 mnt)
    // dan menelan siaran alarm/jam boot
    // baru. Sisa jendela palsu kini hanya
    // reboot yang total selisih epoch-nya
    // <= 10 dtk; lompatan jam sah > 10 dtk
    // berakibat gagal-terbuka (alarm
    // jalan, throttle statik proses
    // tetap menjaga), arah yang aman.
    static final long TOLERANSI_STEMPEL_THROTTLE_MS = 10_000;

    static boolean stempelThrottleSatuBoot(long capElapsed,
            long capWall, long kiniElapsed, long kiniWall) {
        if (capElapsed <= 0 || capWall <= 0) {
            return false;
        }
        long selisihElapsed = kiniElapsed - capElapsed;
        long selisihWall = kiniWall - capWall;
        return selisihElapsed >= 0
                && Math.abs(selisihWall - selisihElapsed)
                        <= TOLERANSI_STEMPEL_THROTTLE_MS;
    }

    static long throttleTervalidasi(Context context,
            String kunciElapsed, String kunciWall) {
        long capElapsed = TgBackup.bacaStempelThrottle(
                context, kunciElapsed);
        long capWall = TgBackup.bacaStempelThrottle(
                context, kunciWall);
        if (!stempelThrottleSatuBoot(capElapsed, capWall,
                android.os.SystemClock.elapsedRealtime(),
                System.currentTimeMillis())) {
            return 0;
        }
        return capElapsed;
    }

    static boolean bolehAlarmJalan(long kini, long terakhir, long jeda) {
        return terakhir <= 0 || kini < terakhir || kini - terakhir >= jeda;
    }

    static long throttleEfektif(long statik, long tersimpan) {
        return Math.max(statik, tersimpan);
    }

    static long throttleTersimpan(Context context) {
        return throttleTervalidasi(context,
                KEY_THROTTLE_ALARM_ELAPSED, KEY_THROTTLE_ALARM_WALL);
    }

    static void simpanThrottle(Context context, long kini) {
        terakhirAlarmElapsed = kini;
        // Audit 2895: pasangan ditulis atomik.
        TgBackup.simpanPasanganStempelThrottle(context,
                KEY_THROTTLE_ALARM_ELAPSED, kini,
                KEY_THROTTLE_ALARM_WALL,
                System.currentTimeMillis());
    }

    static long throttleWaktuTersimpan(Context context) {
        return throttleTervalidasi(context,
                KEY_THROTTLE_WAKTU_ELAPSED, KEY_THROTTLE_WAKTU_WALL);
    }

    static void simpanThrottleWaktu(Context context, long kini) {
        terakhirWaktuElapsed = kini;
        // Audit 2895: pasangan ditulis atomik.
        TgBackup.simpanPasanganStempelThrottle(context,
                KEY_THROTTLE_WAKTU_ELAPSED, kini,
                KEY_THROTTLE_WAKTU_WALL,
                System.currentTimeMillis());
    }

    @SuppressLint("ApplySharedPref")
    private static void mulaiBackup(Context context) {

        TgBackup.healkanStringPrefs(context);
        boolean otomatis;
        try {
            SharedPreferences cek = context.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            otomatis = TgBackup.amanBoolean(cek, TgBackup.KEY_TG_AUTO, false);
        } catch (Exception ignored) {
            jadwalUlangBilaOtomatis(context);
            TgBackup.tandaiBackupTertunda(context);
            return;
        }
        if (!otomatis) {
            return;
        }
        try {
            TgBackup.schedule(context, true);
        } catch (Exception eJadwal) {
            ServerService.catatLog("[tg] Jadwal backup harian gagal dipasang: "
                    + eJadwal.getClass().getSimpleName()
                    + " - backup hari ini tetap dicoba.");
        }

        boolean terkirim = false;
        try {
            terkirim = ServerService.backupNow(context);
        } catch (Exception ignored) {
        }
        if (!terkirim) {
            TgBackup.tandaiBackupTertunda(context);
        }
    }

    @Override
    @SuppressLint("ApplySharedPref")
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        boolean alarmApp = ACTION_HARIAN.equals(action) || ACTION_TUNDA.equals(action);

        boolean siaranWaktu = Intent.ACTION_DATE_CHANGED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action);

        // Audit 2969: penyerahan trampolin start - konteks
        // alarm exact termasuk pengecualian start FGS dari
        // background, jadi aksi lanjutan dijalankan di sini.
        if (ACTION_START_SERVER.equals(action)) {
            if (!TgBackup.rahasiaAlarmCocok(context, intent)) {
                // Audit 3564: restart token yang dititipkan
                // trampolin ini gugur - penandanya dibersihkan
                // agar tick health berikut meminta lagi,
                // bukan tertolak gerbang selamanya.
                ServerService.bersihkanPenandaRestartToken();
                ServerService.catatLog("[app] Trampolin start gugur: rahasia alarm"
                        + " tak cocok.");
                return;
            }
            String aksi = intent.getStringExtra(EXTRA_AKSI_LANJUTAN);
            // Audit 3566: hanya penyerahan pertama trampolin
            // (exact atau cadangan) yang boleh jalan; bunyi
            // kedua sesudah token terkonsumsi - termasuk
            // sesudah pengguna Stop - dilewati.
            if (!TgBackup.konsumsiTokenTrampolin(context, aksi,
                    intent.getStringExtra(EXTRA_TRAMPOLIN_TOKEN))) {
                ServerService.catatLog("[app] Trampolin start (" + aksi
                        + ") dilewati: token sudah terkonsumsi/dibatalkan.");
                return;
            }
            boolean ok = ServerService.startDariTrampolin(context, aksi);
            if (!ok && ServerService.ACTION_TG_BACKUP.equals(aksi)) {
                TgBackup.tandaiBackupTertunda(context);
            }
            ServerService.catatLog("[app] Trampolin start (" + aksi + "): "
                    + (ok ? "service dinyalakan." : "start tetap gagal."));
            return;
        }

        // Audit 2858: alarm cek update berkala harian.
        if (ACTION_CEK_UPDATE.equals(action)) {
            if (!TgBackup.rahasiaAlarmCocok(context, intent)) {
                // Audit 3530: sembuhkan diri seperti cabang
                // backup - pasang ulang alarm dengan rahasia
                // kini (atau batalkan bila sakelar mati), agar
                // cek harian tak mati diam-diam selamanya.
                // Intent tak terotentikasi hanya bisa memicu
                // penjadwalan ulang, bukan cek itu sendiri,
                // dan pemicu berfase tetap 01.00 (Audit
                // 3561) membuat penjadwalan ulang itu tak
                // bisa menunda jatuh tempo cek harian.
                AutoUpdate.jadwalkanCekBerkala(context);
                ServerService.catatLog("[app] Alarm cek update gugur: rahasia alarm"
                        + " tak cocok - alarm dijadwal ulang.");
                return;
            }
            // Audit 3709: alarm cek kini sekali jalan -
            // pasang pemicu 01.00 lokal berikutnya SEBELUM
            // kerja cek, agar rantai harian tak putus dan
            // fase selalu dihitung dari zona kini.
            AutoUpdate.jadwalkanCekBerkala(context);
            // Audit 3588: kerja bermenit-menit diserahkan ke
            // service foreground (wakelock berbatas di sana)
            // dan receiver selesai cepat - PendingResult
            // tak lagi ditahan bermenit-menit (risiko ANR
            // broadcast di sebagian OEM, residu Audit 3491).
            // Start service ditolak (background Android 12+)
            // = jalan terbaik yang tersisa: thread +
            // wakelock. Audit 3724: fallback ini wajib
            // goAsync - tanpa PendingResult yang ditahan,
            // proses jadi cached sesudah onReceive kembali
            // dan bisa dibunuh LMK di tengah unduhan; cek
            // mati diam-diam. PendingResult diselesaikan
            // sekali di callback selesai cek.
            if (!ServerService.cekUpdateBerkala(context)) {
                final PendingResult pending = goAsync();
                final android.os.PowerManager.WakeLock wl =
                        ambilWakelockCek(context);
                final java.util.concurrent.atomic.AtomicBoolean
                        selesai = new java.util.concurrent.atomic
                                .AtomicBoolean(false);
                final java.util.concurrent.atomic.AtomicBoolean
                        pendingSelesai = new java.util.concurrent.atomic
                                .AtomicBoolean(false);
                final Runnable selesaikanPending = () -> {
                    if (!klaimSelesaiFallback(pendingSelesai)) {
                        return;
                    }
                    try {
                        pending.finish();
                    } catch (Exception ignored) {
                    }
                };
                Util.postTunda(selesaikanPending, BATAS_TAHAN_PENDING_CEK_MS);
                AutoUpdate.cekBerkala(context, () -> {
                    if (!klaimSelesaiFallback(selesai)) {
                        return;
                    }
                    Util.batalkanTunda(selesaikanPending);
                    try {
                        if (wl != null && wl.isHeld()) {
                            wl.release();
                        }
                    } catch (Exception ignored) {
                    }
                    selesaikanPending.run();
                });
            }
            return;
        }

        if (!alarmApp && !siaranWaktu) {
            return;
        }

        if (alarmApp && !TgBackup.rahasiaAlarmCocok(context, intent)) {
            if (ACTION_HARIAN.equals(action)) {
                jadwalUlangBilaOtomatis(context);
            } else if (ACTION_TUNDA.equals(action)) {
                // Audit 2949: dulu menyetel flag backup tertunda -
                // intent tak terotentikasi (receiver exported)
                // bisa menyetel state persisten itu. Semua
                // pengirim sah membawa rahasia; sikapnya kini
                // sama seperti cabang HARIAN: jadwal ulang
                // rantai harian, tanpa flag.
                jadwalUlangBilaOtomatis(context);
                ServerService.catatLog("[tg] Alarm tunda boot gugur: rahasia alarm"
                        + " tak cocok - rantai harian dijadwal ulang.");
            }
            return;
        }

        if (TgBackup.sisaTungguBootMs(
                android.os.SystemClock.elapsedRealtime()) > 0) {
            boolean terjadwal = false;
            try {
                SharedPreferences cekAwal = context.getSharedPreferences(
                        ServerService.PREFS, Context.MODE_PRIVATE);
                if (TgBackup.amanBoolean(cekAwal, TgBackup.KEY_TG_AUTO, false)) {
                    terjadwal = TgBackup.jadwalTundaBoot(context);
                } else {
                    terjadwal = true;
                }
            } catch (Exception ignored) {
            }
            if (!terjadwal) {
                jadwalUlangBilaOtomatis(context);
                TgBackup.tandaiBackupTertunda(context);
                ServerService.catatLog("[tg] Alarm jatuh pada masa tunggu boot dan"
                        + " penjadwalan tunda gagal - rantai harian dipasang ulang"
                        + " dan backup ditandai tertunda.");
            }
            return;
        }

        if (intent.getBooleanExtra(TgBackup.EXTRA_TUNDA_BOOT, false)) {

            SharedPreferences sp = context.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            if (!TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false)) {
                return;
            }
            if (!lolosThrottleAlarm(context)) {
                jadwalUlangBilaOtomatis(context);
                TgBackup.tandaiBackupTertunda(context);
                ServerService.catatLog("[tg] Alarm tunda boot tertelan throttle"
                        + " - rantai dipasang ulang dan backup ditandai tertunda.");
                return;
            }
            long last = TgBackup.stempelEfektif(
                    TgBackup.amanLong(sp, TgBackup.KEY_TG_LAST, 0),
                    TgBackup.amanString(sp, TgBackup.KEY_TG_LAST_BOT_ID, null),
                    TgBot.idBotDariToken(TgBackup.amanString(
                            sp, TgBackup.KEY_TG_TOKEN, "")));
            long kini = System.currentTimeMillis();
            // Audit 2977: jam terbaca wajar lagi = episode
            // jam-salah berakhir. Penghitung coba-ulang per
            // jam direset di sini agar episode berikutnya
            // dapat jatah penuh (dulu hanya sukses penuh
            // yang menghapusnya).
            if (TgBackup.jamStbWajar(kini)
                    && TgBackup.amanInt(sp,
                            TgBackup.KEY_TUNDA_JAM_HITUNG, 0) > 0) {
                try {
                    sp.edit().remove(
                            TgBackup.KEY_TUNDA_JAM_HITUNG).apply();
                } catch (Exception ignored) {
                }
            }
            if (TgBackup.bolehBackupSusulanBoot(last, kini)) {
                mulaiBackup(context);
            } else {

                jadwalUlangBilaOtomatis(context);
                if (!TgBackup.jamStbWajar(kini)
                        || (last > 0 && kini < last)) {
                    ServerService.catatLog("[tg] Backup susulan boot dilewati:"
                            + " tanggal & jam STB salah. Betulkan agar backup jalan.");
                    TgBackup.sendMessage(context, "Backup otomatis dilewati: tanggal & jam STB"
                            + " salah (terbaca "
                            + Updater.tanggalStbTerbaca() + "). Aktifkan Tanggal & waktu"
                            + " otomatis di Pengaturan STB - backup dicoba lagi otomatis.");
                    TgBackup.tandaiBackupTertunda(context);
                    int hitungTunda = TgBackup.amanInt(sp,
                            TgBackup.KEY_TUNDA_JAM_HITUNG, 0);
                    if (TgBackup.bolehJadwalUlangJamBackup(hitungTunda)) {
                        sp.edit().putInt(TgBackup.KEY_TUNDA_JAM_HITUNG,
                                hitungTunda + 1).apply();
                        TgBackup.jadwalTundaBackupMs(context,
                                TgBackup.TUNDA_ULANG_BACKUP_JAM_MS);
                    } else {
                        ServerService.catatLog("[tg] Alarm ulang backup karena jam"
                                + " salah dihentikan sesudah "
                                + TgBackup.BATAS_TUNDA_JAM_BACKUP
                                + "x - backup menunggu jam benar atau aplikasi dibuka.");
                    }
                } else {
                    ServerService.catatLog("[tg] Backup susulan boot dilewati:"
                            + " belum ganti hari.");
                }
            }
            return;
        }

        if (ACTION_TUNDA.equals(action)) {
            TgBackup.tandaiBackupTertunda(context);
            ServerService.catatLog("[tg] Alarm tunda tanpa penanda boot"
                    + " - backup ditandai tertunda, tak dijalankan.");
            // Audit 2844: cabang ini dulu satu-satunya
            // penggugur yang tak menjadwal ulang - rantai
            // alarm harian putus untuk alarm warisan.
            jadwalUlangBilaOtomatis(context);
            return;
        }

        if (Intent.ACTION_DATE_CHANGED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            // Audit 3709: jam/zona berubah = fase alarm cek
            // update dihitung ulang ke 01.00 lokal baru,
            // terlepas sakelar backup Telegram di bawah.
            AutoUpdate.jadwalkanCekBerkala(context);
            SharedPreferences sp = context.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            if (!TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false)) {
                return;
            }

            if (!lolosThrottleWaktu(context)) {
                return;
            }

            TgBackup.schedule(context, true);
            String token = Util.amanTrim(TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, ""));
            String chat = Util.amanTrim(TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, ""));
            if (token.isEmpty() || chat.isEmpty()) {
                return;
            }
            long last = TgBackup.stempelEfektif(
                    TgBackup.amanLong(sp, TgBackup.KEY_TG_LAST, 0),
                    TgBackup.amanString(sp, TgBackup.KEY_TG_LAST_BOT_ID, null),
                    TgBot.idBotDariToken(token));
            long kini = System.currentTimeMillis();

            // Audit 1073: keputusan diekstrak ke fungsi murni
            // TgBackup.bolehKejarBackupWaktu (pagar Audit 1027
            // kini teruji JVM).
            if (TgBackup.bolehKejarBackupWaktu(last, kini)) {
                mulaiBackup(context);
            }
            return;
        }

        if (!lolosThrottleAlarm(context)) {
            if (ACTION_HARIAN.equals(action)) {
                jadwalUlangBilaOtomatis(context);
                TgBackup.tandaiBackupTertunda(context);
                ServerService.catatLog("[tg] Alarm harian tertelan throttle"
                        + " - rantai dipasang ulang dan backup ditandai tertunda.");
            }
            return;
        }
        mulaiBackup(context);
    }

    private boolean lolosThrottleAlarm(Context context) {
        synchronized (KUNCI_THROTTLE) {
            long kiniElapsed = android.os.SystemClock.elapsedRealtime();
            long terakhir = throttleEfektif(terakhirAlarmElapsed, throttleTersimpan(context));
            boolean boleh = bolehAlarmJalan(kiniElapsed, terakhir, THROTTLE_ALARM_MS);
            if (boleh) {
                simpanThrottle(context, kiniElapsed);
            }
            return boleh;
        }
    }

    private boolean lolosThrottleWaktu(Context context) {
        synchronized (KUNCI_THROTTLE) {
            long kiniElapsed = android.os.SystemClock.elapsedRealtime();
            long terakhir = throttleEfektif(terakhirWaktuElapsed, throttleWaktuTersimpan(context));
            boolean boleh = bolehAlarmJalan(kiniElapsed, terakhir, THROTTLE_ALARM_MS);
            if (boleh) {
                simpanThrottleWaktu(context, kiniElapsed);
            }
            return boleh;
        }
    }

    private static void jadwalUlangBilaOtomatis(Context context) {
        try {
            SharedPreferences sp = context.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            if (TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false)) {
                TgBackup.schedule(context, true);
            }
        } catch (Exception ignored) {
        }
    }
    // Audit 3724: callback selesai fallback hanya boleh
    // menyelesaikan PendingResult/wakelock sekali.
    static boolean klaimSelesaiFallback(
            java.util.concurrent.atomic.AtomicBoolean selesai) {
        return selesai != null && selesai.compareAndSet(false, true);
    }

    // Audit 3491: wakelock parsial berbatas waktu untuk cek
    // berkala; gagal ambil = null dan cek tetap berjalan
    // (goAsync saja), bukan batal.
    private static android.os.PowerManager.WakeLock ambilWakelockCek(
            Context context) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager)
                    context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return null;
            }
            android.os.PowerManager.WakeLock wl = pm.newWakeLock(
                    android.os.PowerManager.PARTIAL_WAKE_LOCK,
                    "vaultwarden:cek-update");
            wl.acquire(AutoUpdate.BATAS_WAKELOCK_CEK_MS);
            return wl;
        } catch (Exception e) {
            return null;
        }
    }

}
