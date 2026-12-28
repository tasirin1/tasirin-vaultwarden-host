package com.tasirin.vaultwardenhost;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class BootReceiver extends BroadcastReceiver {

    static final long THROTTLE_BOOT_MS = 60_000;
    static final long TOLERANSI_BOOT_EPOCH_MS = 10_000;
    private static volatile long terakhirBootElapsed = 0;
    private static volatile long terakhirBootWall = 0;

    static final String KEY_THROTTLE_BOOT_ELAPSED = "boot_throttle_elapsed";
    static final String KEY_THROTTLE_BOOT_WALL = "boot_throttle_wall";
    static final String KEY_THROTTLE_BOOT_COUNT = "boot_throttle_count";
    private static volatile long terakhirBootCount = 0;

    static boolean throttleBootMenahan(long kiniElapsed, long terakhirElapsed,
                                       long kiniWall, long terakhirWall, long jeda,
                                       long kiniCount, long terakhirCount) {
        if (kiniCount > 0 && terakhirCount > 0) {
            if (kiniCount != terakhirCount) {
                return false;
            }
            if (terakhirElapsed <= 0) {
                return false;
            }
            if (kiniElapsed < terakhirElapsed) {
                return false;
            }
            return kiniElapsed - terakhirElapsed < jeda;
        }
        if (terakhirElapsed <= 0) {
            return false;
        }
        if (kiniElapsed < terakhirElapsed) {
            return false;
        }
        if (kiniElapsed - terakhirElapsed >= jeda) {
            return false;
        }
        // Audit 2881: tanpa BOOT_COUNT (API < 24) satu-satunya
        // bukti "boot yang sama" adalah epoch boot (wall - elapsed)
        // yang sama; selisih epoch berarti boot BERBEDA dan tak
        // boleh ditahan, dan tanpa pasangan wall buktinya tak ada
        // (gagal-terbuka). Aturan lama menelan boot baru sesudah
        // reboot cepat karena hanya membandingkan selisih longgar.
        if (terakhirWall <= 0 || kiniWall <= 0) {
            return false;
        }
        long epochTerakhir = terakhirWall - terakhirElapsed;
        long epochKini = kiniWall - kiniElapsed;
        if (Math.abs(epochKini - epochTerakhir)
                > TOLERANSI_BOOT_EPOCH_MS) {
            return false;
        }
        return true;
    }

    private static final Object KUNCI_BOOT = new Object();

    private static boolean bootSedangDiproses = false;

    static final String AKSI_GANTI_PAKET = "android.intent.action.MY_PACKAGE_REPLACED";

    static boolean perluThrottleBoot(String action) {
        return !AKSI_GANTI_PAKET.equals(action);
    }

    // Audit 3511: MY_PACKAGE_REPLACED tetap bebas throttle
    // waktu (auto-start sesudah update tak boleh tertelan
    // stempel boot), tapi tak boleh jalan bersamaan dengan
    // kerja boot yang sedang diproses - kerja ganda bisa
    // mengirim peringatan Telegram dobel.
    static boolean bolehKerjaGantiPaket(boolean sedangDiproses) {
        return !sedangDiproses;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;

        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        final Context ctx = context.getApplicationContext();

        final PendingResult pending = goAsync();
        Runnable kerja = () -> {
            final long[] capBoot = new long[3];
            final boolean[] perluCapBoot = {false};
            final boolean[] kerjaBootGagal = {false};
            final boolean[] startBootDitolak = {false};
            final boolean[] klaimGantiPaket = {false};
            try {
                if (perluThrottleBoot(action)) {
                    long kiniElapsed = android.os.SystemClock.elapsedRealtime();
                    long kiniWall = System.currentTimeMillis();
                    synchronized (KUNCI_BOOT) {
                        long simpanElapsed = bacaThrottleBoot(ctx);
                        long pakaiElapsed;
                        long pakaiWall;
                        long pakaiCount;
                        if (terakhirBootElapsed >= simpanElapsed) {
                            pakaiElapsed = terakhirBootElapsed;
                            pakaiWall = terakhirBootWall;
                            pakaiCount = terakhirBootCount;
                        } else {
                            pakaiElapsed = simpanElapsed;
                            pakaiWall = bacaThrottleBootWall(ctx);
                            pakaiCount = bacaThrottleBootCountTersimpan(ctx);
                        }
                        long kiniCount = bacaBootCount(ctx);
                        boolean menahan = bootSedangDiproses
                                || throttleBootMenahan(kiniElapsed, pakaiElapsed,
                                kiniWall, pakaiWall, THROTTLE_BOOT_MS,
                                kiniCount, pakaiCount);
                        if (menahan) {
                            ServerService.catatLog("[app] Broadcast boot diabaikan"
                                    + " - masih dalam throttle 60 detik dari broadcast"
                                    + " boot sebelumnya pada boot yang sama.");
                            return;
                        }
                        bootSedangDiproses = true;
                        capBoot[0] = kiniElapsed;
                        capBoot[1] = kiniWall;
                        capBoot[2] = kiniCount;
                        perluCapBoot[0] = true;
                    }
                } else {
                    synchronized (KUNCI_BOOT) {
                        if (!bolehKerjaGantiPaket(bootSedangDiproses)) {
                            ServerService.catatLog("[app] Broadcast ganti paket"
                                    + " diabaikan - kerja boot sedang diproses,"
                                    + " auto-start ditangani kerja itu.");
                            return;
                        }
                        bootSedangDiproses = true;
                        klaimGantiPaket[0] = true;
                        capBoot[0] = android.os.SystemClock.elapsedRealtime();
                        capBoot[1] = System.currentTimeMillis();
                        capBoot[2] = bacaBootCount(ctx);
                        perluCapBoot[0] = true;
                    }
                }
                SharedPreferences sp = ctx.getSharedPreferences(
                        ServerService.PREFS, Context.MODE_PRIVATE);
                try {
                    if (TgBackup.tandaRestoreTersisa(ctx) > 0) {
                        ServerService.catatLog("[app] PERINGATAN: restore terakhir"
                                + " tidak selesai (proses mati di tengah restore)"
                                + " - database mungkin sudah baru tetapi"
                                + " pengaturan masih lama. Periksa data, atau"
                                + " restore ulang backup yang sama.");
                        TgBackup.sendMessage(ctx, "Peringatan: restore terakhir"
                                + " terputus di tengah (kemungkinan listrik padam)."
                                + " Database dan pengaturan bisa tidak serasi"
                                + " - periksa, atau restore ulang backup yang sama.");
                        TgBackup.tandaiRestoreSelesai(ctx);
                    }
                    TgBackup.healkanStringPrefs(ctx);
                    TgBackup.migrateAutoPref(ctx);
                } catch (Exception ePersiapan) {
                    ServerService.catatLog("[app] Persiapan boot gagal: "
                            + ePersiapan.getClass().getSimpleName()
                            + " - langkah boot lain tetap dicoba.");
                }
                // Audit 2843: auto-start berlaku juga sesudah
                // update aplikasi (MY_PACKAGE_REPLACED), bukan
                // hanya boot - dulu aksi itu dikecualikan tanpa
                // catatan alasan sehingga vault mati sampai
                // pengguna membuka aplikasi lagi.
                if (TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_START, false)) {

                    try {
                        String dataDirBoot = TgBackup.amanString(sp,
                                ServerService.KEY_DATA_DIR,
                                ServerService.dataDirBawaanSegar());
                        if (StoragePerm.butuhIzinEksternal(dataDirBoot)
                                && !StoragePerm.sudahPunyaAkses(ctx)) {
                            ServerService.catatLog("[app] Auto-start boot: izin"
                                    + " penyimpanan tidak ada untuk " + dataDirBoot
                                    + " - server tidak akan bisa menulis folder data.");
                            TgBackup.sendMessage(ctx, "Peringatan: sesudah reboot,"
                                    + " server Vaultwarden tidak bisa jalan karena"
                                    + " izin penyimpanan untuk folder data tidak ada"
                                    + " (dicabut/di-reset sistem?). Beri izin Storage"
                                    + " di Pengaturan HP, lalu Start dari aplikasi.");
                        }
                    } catch (Exception ignoredIzin) {
                    }

                    boolean jalan = false;
                    try {
                        jalan = ServerService.start(ctx);
                    } catch (Exception ignored) {
                        jalan = false;
                    }
                    if (!jalan) {
                        startBootDitolak[0] = true;
                        ServerService.catatLog("[app] Auto-start boot ditolak sistem"
                                + " - dijalankan susulan saat app dibuka.");
                    }
                }

                if (TgBackup.amanBoolean(sp, TgBackup.KEY_TG_AUTO, false)) {
                    try {
                        TgBackup.schedule(ctx, true);
                    } catch (Exception eJadwal) {
                        ServerService.catatLog("[app] Jadwal backup boot gagal: "
                                + eJadwal.getClass().getSimpleName());
                    }
                    try {
                        String token = Util.amanTrim(TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, ""));
                        String chat = Util.amanTrim(TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, ""));
                        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR,
                                ServerService.dataDirBawaanSegar());

                        String dRapi = dataDir == null ? "" : dataDir.trim();
                        boolean dbAda = !dRapi.isEmpty()
                                && new java.io.File(dRapi, "db.sqlite3").exists();

                        if (!token.isEmpty() && !chat.isEmpty() && dbAda) {
                            if (!TgBackup.jadwalTundaBoot(ctx)) {
                                TgBackup.tandaiBackupTertunda(ctx);
                            }
                        }
                    } catch (Exception ignored) {

                        try {
                            TgBackup.tandaiBackupTertunda(ctx);
                        } catch (Exception ignored2) {
                        }
                    }
                }

                try {
                    AutoUpdate.jadwalkanCekBerkala(ctx);
                } catch (Exception ignored2) {
                }

                try {
                    TgBot.schedule(ctx);
                } catch (Exception eBot) {
                    ServerService.catatLog("[app] Jadwal bot boot gagal: "
                            + eBot.getClass().getSimpleName());
                }
            } catch (Exception e) {
                kerjaBootGagal[0] = true;
                ServerService.catatLog("[app] Penanganan boot gagal: "
                        + e.getClass().getSimpleName());
            } catch (Error e) {
                kerjaBootGagal[0] = true;
                ServerService.catatLog("[app] Penanganan boot gagal: "
                        + e.getClass().getSimpleName());
                throw e;
            } finally {
                if (klaimGantiPaket[0] && !perluCapBoot[0]) {
                    synchronized (KUNCI_BOOT) {
                        bootSedangDiproses = false;
                    }
                }
                if (perluCapBoot[0]) {
                    synchronized (KUNCI_BOOT) {
                        bootSedangDiproses = false;
                        if (!kerjaBootGagal[0] && !startBootDitolak[0]) {
                            terakhirBootElapsed = capBoot[0];
                            terakhirBootWall = capBoot[1];
                            terakhirBootCount = capBoot[2];
                            try {
                                simpanThrottleBootTiga(ctx, capBoot[0],
                                        capBoot[1], capBoot[2]);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
                try {
                    pending.finish();
                } catch (Exception ignored) {
                }
            }
        };
        try {
            new Thread(kerja, "vw-boot").start();
        } catch (Throwable t) {
            ServerService.catatLog("[app] Penanganan boot dilewati:"
                    + " thread khusus boot gagal dibuat.");
            pending.finish();
        }
    }

    static long bacaThrottleBoot(Context context) {
        return TgBackup.bacaStempelThrottle(context, KEY_THROTTLE_BOOT_ELAPSED);
    }

    // Audit 2906: ketiga stempel throttle
    // boot kini ditulis atomik lewat satu
    // penolong tiga-kunci di TgBackup.
    static void simpanThrottleBootTiga(Context context, long elapsed,
                                       long wall, long count) {
        TgBackup.simpanTigaStempelThrottle(context,
                KEY_THROTTLE_BOOT_ELAPSED, elapsed,
                KEY_THROTTLE_BOOT_WALL, wall,
                KEY_THROTTLE_BOOT_COUNT, count);
    }

    static int bacaBootCount(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 24) {
            return 0;
        }
        try {
            return android.provider.Settings.Global.getInt(
                    context.getContentResolver(),
                    android.provider.Settings.Global.BOOT_COUNT, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    static long bacaThrottleBootCountTersimpan(Context context) {
        return TgBackup.bacaStempelThrottle(context, KEY_THROTTLE_BOOT_COUNT);
    }


    static long bacaThrottleBootWall(Context context) {
        return TgBackup.bacaStempelThrottle(context, KEY_THROTTLE_BOOT_WALL);
    }


}
