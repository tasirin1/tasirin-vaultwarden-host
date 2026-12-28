package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;

public final class AutoUpdate {

    private AutoUpdate() {
    }

    public interface Aksi {
        void toast(String pesan);
        void catat(String baris);
        void kabariTersedia(String versi);
        void tawarkanWebVault();
        boolean webVaultSiap(String dataDir);
        boolean restartServer();
    }

    public interface AturPending {
        void atur(String versi);
    }

    private static void catatAman(Aksi aksi, String baris) {
        try {
            aksi.catat(baris);
        } catch (Exception ignored) {
        }
    }

    private static void pendingAman(AturPending pending, String versi) {
        try {
            pending.atur(versi);
        } catch (Exception ignored) {
        }
    }

    private static boolean webVaultSiapAman(Context ctx, Aksi aksi,
            String dataDir) {
        try {
            return aksi.webVaultSiap(dataDir);
        } catch (Exception e) {
            return Updater.webVaultReady(ctx, dataDir);
        }
    }

    static boolean pendingUpdateBasi(String terpasang, String target) {
        if (terpasang == null || terpasang.isEmpty()
                || target == null || target.isEmpty()) {
            return false;
        }
        return !Updater.versiPerluNaik(terpasang, target)
                && Updater.bandingVersi(terpasang, target) >= 0;
    }

    static final String KEY_TAWARAN_UPDATE = "update_ditawarkan_untuk";

    // Audit 3707: penanda restart-update tertunda - versi
    // binary yang SEDANG jalan saat restart sesudah update
    // gagal/ditolak. Putaran cek berikut mencobanya lagi
    // (dulu pengecualian restart membatalkan sisa putaran
    // dan tak pernah terulang karena versi sudah sama);
    // versi jalan yang sudah berubah = restart manual
    // sudah terjadi, penanda basi dibuang.
    static final String KEY_RESTART_UPDATE_TERTUNDA =
            "restart_update_tertunda";

    static boolean restartTertundaMasihPerlu(String penanda,
            String versiJalanKini, boolean serverJalan,
            boolean autoRestart) {
        if (penanda == null || !serverJalan || !autoRestart) {
            return false;
        }
        return penanda.isEmpty()
                || penanda.equals(versiJalanKini);
    }

    static boolean perluRestartUpdate(boolean adaTerpasang,
            String penanda, String versiJalanKini,
            boolean serverJalan, boolean autoRestart) {
        return serverJalan && autoRestart
                && (adaTerpasang || restartTertundaMasihPerlu(
                        penanda, versiJalanKini, serverJalan,
                        autoRestart));
    }

    // Audit 3041: jangkar jam untuk soak - pasangan
    // (jam dinding, elapsedRealtime) terakhir yang
    // konsisten, agar lompatan jam dinding sesudahnya
    // tak mengarang umur rilis.
    static final String KEY_SOAK_JANGKAR_WALL = "soak_jangkar_wall";
    static final String KEY_SOAK_JANGKAR_ELAPSED = "soak_jangkar_elapsed";

    // Audit 3492: pelacak ketidakkonsistenan jam untuk
    // pemulihan jangkar soak - selisih wall-taksiran dan
    // elapsed saat pertama terlihat.
    static final String KEY_SOAK_KOREKSI_SELISIH = "soak_koreksi_selisih";
    static final String KEY_SOAK_KOREKSI_ELAPSED = "soak_koreksi_elapsed";

    private static final java.util.concurrent.locks.ReentrantLock KUNCI_CEK =
            new java.util.concurrent.locks.ReentrantLock();

    static final int REQ_CEK_UPDATE = 108;

    // Audit 2858: cek berkala hanya hidup bila salah
    // satu sakelar auto-update menyala.
    static boolean cekBerkalaAktif(boolean autoBinary, boolean autoWv) {
        return autoBinary || autoWv;
    }

    // Audit 3493: kabar restart manual wajib bila update
    // terpasang selagi server jalan dan auto-restart mati -
    // selain itu versi baru di disk tak pernah aktif senyap.
    static boolean perluKabarRestartManual(boolean adaTerpasang,
            boolean serverJalan, boolean autoRestart) {
        return adaTerpasang && serverJalan && !autoRestart;
    }

    // Audit 3706: hash payload (s.d. 300 MB) hanya dibayar
    // bila hasilnya bisa dipakai putaran ini - target tak
    // terbaca DAN tak ada penanda terpasang (disk/pref)
    // berarti tak ada versi perbaikan yang bisa diunduh,
    // dan backoff unduh yang masih aktif berarti unduhan
    // tak akan jalan apa pun hasil hash-nya.
    static boolean perluHashPayloadWv(String target,
            String marker, String penandaPref,
            boolean bolehUnduhLagi) {
        if (!bolehUnduhLagi) {
            return false;
        }
        return (target != null && !target.isEmpty())
                || (marker != null && !marker.isEmpty())
                || (penandaPref != null && !penandaPref.isEmpty());
    }

    // Audit 2858: pasang/batalkan alarm cek update
    // harian (satu jam sesudah tengah malam, menyusul
    // backup harian) mengikuti sakelar auto-update.
    public static void jadwalkanCekBerkala(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            boolean aktif = cekBerkalaAktif(
                    TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE, false),
                    TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE_WV, false));
            Intent intent = new Intent(ctx, AlarmReceiver.class)
                    .setAction(AlarmReceiver.ACTION_CEK_UPDATE)
                    .putExtra(AlarmReceiver.EXTRA_RAHASIA, TgBackup.rahasiaAlarm(ctx));
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, REQ_CEK_UPDATE, intent, flags);
            if (!aktif) {
                am.cancel(pi);
                return;
            }
            // Audit 3561: pemicu = pukul 01.00 berikutnya
            // (hari ini bila belum lewat), fase tetap -
            // penjadwalan ulang kapan pun tak menggeser
            // jatuh tempo, jadi intent tak terotentikasi
            // yang memicu sembuh-diri tak bisa menunda cek
            // harian tanpa batas.
            // Audit 3709: alarm SEKALI jalan berjendela,
            // bukan setInexactRepeating INTERVAL_DAY yang
            // menjaga fase ms dinding - sesudah DST/ganti
            // zona, pengulangan 24 jam tetap membuat cek
            // bergeser dari 01.00 lokal. Tiap bunyi (dan
            // tiap siaran ganti waktu) pemicu dihitung ulang
            // ke 01.00 lokal berikutnya.
            long trigger = pemicuCekBerkalaBerikut(
                    System.currentTimeMillis(),
                    java.util.TimeZone.getDefault());
            am.setWindow(AlarmManager.RTC_WAKEUP, trigger,
                    JENDELA_ALARM_CEK_MS, pi);
        } catch (Exception ignored) {
        }
    }

    // Audit 3709: jendela inexact alarm cek sekali jalan
    // (setWindow API 19+) - cukup longgar untuk hemat
    // baterai, cukup sempit agar tetap dini hari.
    static final long JENDELA_ALARM_CEK_MS = 60L * 60 * 1000;

    // Audit 3561: pukul 01.00 lokal berikutnya sesudah
    // kini (tepat 01.00 = besok, agar tak langsung bunyi
    // ulang). Fase tetap: hasil hanya bergantung jam
    // dinding, bukan kapan penjadwalan ulang dipanggil.
    static long pemicuCekBerkalaBerikut(long kiniMs,
            java.util.TimeZone zona) {
        java.util.Calendar c = java.util.Calendar.getInstance(zona);
        c.setTimeInMillis(kiniMs);
        c.set(java.util.Calendar.HOUR_OF_DAY, 1);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= kiniMs) {
            c.add(java.util.Calendar.DAY_OF_YEAR, 1);
        }
        return c.getTimeInMillis();
    }

    // Audit 2858: cek dari alarm berkala - tanpa layar:
    // kabar lewat log aplikasi, notifikasi, dan
    // Telegram (ditangani cek() sendiri).
    // Audit 3491: batas wakelock cek berkala - unduhan
    // binary/web-vault bermenit-menit; batasnya menutup
    // anggaran unduh sah tanpa menahan perangkat bangun
    // selamanya bila cek tersangkut.
    // Audit 3714: angka lama komentar ini (60 lalu 150
    // menit) sudah digantikan hitungan Audit 3652 di
    // bawah - batas yang berlaku 210 menit.
    // Audit 3652: hitungan 3611 melupakan shim - cap
    // 20 menit per percobaan x 3 percobaan berlaku untuk
    // semua label termasuk shim, jadi anggaran sah
    // terburuk binary 60 + shim 60 + web-vault 60 = 180
    // menit + fetch checksum/probe/ekstrak. Wakelock
    // 210 menit menutupnya tanpa menahan perangkat
    // bangun selamanya bila cek tersangkut.
    static final long BATAS_WAKELOCK_CEK_MS = 210L * 60 * 1000;

    public static void cekBerkala(final Context ctx) {
        cekBerkala(ctx, null);
    }

    // Audit 3491: varian dengan callback selesai untuk
    // pemanggil receiver (goAsync + wakelock di
    // AlarmReceiver) - callback wajib jalan di semua jalan
    // keluar, termasuk gagal membuat thread, agar
    // PendingResult/wakelock tak menggantung.
    public static void cekBerkala(final Context ctx,
            final Runnable selesai) {
        // Audit 3611: pembuatan thread bisa melempar Error
        // (OutOfMemoryError) - callback selesai wajib tetap
        // jalan agar wakelock/PendingResult tak menggantung.
        Thread t;
        try {
            t = new Thread(() -> {
            try {
                cek(ctx.getApplicationContext(), new Aksi() {
                    @Override public void toast(String pesan) {
                        ServerService.catatLog("[app] " + pesan);
                    }
                    @Override public void catat(String baris) {
                        ServerService.catatLog(baris);
                    }
                    @Override public void kabariTersedia(String versi) {
                    }
                    @Override public void tawarkanWebVault() {
                    }
                    @Override public boolean webVaultSiap(String dataDir) {
                        return Updater.webVaultReady(ctx, dataDir);
                    }
                    @Override public boolean restartServer() {
                        return ServerService.restart(ctx);
                    }
                }, versi -> {
                }, true);
            } catch (Exception ignored) {
            } finally {
                if (selesai != null) {
                    try {
                        selesai.run();
                    } catch (Exception ignored) {
                    }
                }
            }
            }, "vw-cek-berkala");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) {
            if (selesai != null) {
                try {
                    selesai.run();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static boolean tawarkanBaru(String sudah, String versi) {
        return !Updater.versiCocok(versi, sudah);
    }

    static boolean catatPenandaPengumuman(String tercatat, String versi,
            boolean pengumumanDicoba) {
        return pengumumanDicoba && tawarkanBaru(tercatat, versi);
    }

    // Audit 2862: tryUpdateVersi melaporkan tertunda
    // lewat STRING hasil, bukan lemparan - tiga bentuk
    // produksinya harus dikenali agar tak dinilai sukses.
    // Audit 3605: penundaan metered bukan kegagalan unduh -
    // stempel backoff tak ditulis agar Wi-Fi yang pulih
    // langsung bisa melanjutkan update.
    static boolean penundaanMetered(String pesan) {
        return pesan != null && pesan.contains("jaringan berubah metered");
    }

    static boolean hasilUpdateTertunda(String msg) {
        if (msg == null) {
            return false;
        }
        return msg.startsWith("Cek pembaruan tertunda")
                || msg.startsWith("Cek pembaruan terganggu")
                || (msg.startsWith("Build Android")
                        && msg.contains("belum tersedia"))
                // Audit 3149: tiga bentuk web-vault yang
                // sama ("Cek web vault ...", "Web vault
                // v...") - dulu tak dikenali sehingga
                // stempel gagalnya ikut terhapus.
                || msg.startsWith("Cek web vault tertunda")
                || msg.startsWith("Cek web vault terganggu")
                || (msg.startsWith("Web vault v")
                        && msg.contains("belum tersedia"))
                // Audit 3526: dua bentuk latest tak terbaca
                // ("Web vault v... terpasang; cek versi terbaru
                // gagal..." dan varian versi tak dikenal) -
                // dulu dinilai sukses sehingga stempel gagal
                // terhapus dan backoff hilang.
                || msg.contains("cek versi terbaru gagal");
    }

    // Audit 2863: syarat cache dihapus - backoff sesudah
    // gagal unduh berlaku juga untuk instalasi pertama,
    // kasus termahal yang dulu justru tanpa jeda.
    static boolean bolehLewatiCobaLagi(long gagalAt, long sekarang) {
        return !ServerService.bolehCobaUnduhLagi(gagalAt, sekarang);
    }

    static final long SOAK_UPDATE_MS = 48L * 3600 * 1000;

    // Audit 2792: soak auto-update - rilis hanya
    // dipasang otomatis sesudah berumur 48 jam, memberi
    // waktu regresi upstream ketahuan lebih dulu.
    // Audit 3714: waktu terbit tak terbaca (-1) = soak
    // BELUM terlewati (fail-closed, Audit 3610) - kalimat
    // lama komentar ini yang menyatakan sebaliknya sudah
    // bertentangan dengan kode di bawahnya; update manual
    // tetap bisa jalan.
    // Audit 3696: pesan penundaan soak wajib jujur soal
    // sebabnya - waktu terbit tak terbaca (-1) dulu selalu
    // dicatat "belum berumur 48 jam", padahal untuk pin
    // prerelease/rilis yang tak pernah ada di repo stabil
    // ini soak tak akan pernah terlewati dan sebabnya
    // bukan umur. Fail-closed tetap (Audit 3610), tetapi
    // log membedakan tak-terbaca dari belum-48-jam dan
    // menempelkan saran versi stabil untuk prerelease.
    static String pesanSoakDitunda(String komponen,
            String target, long terbitMs) {
        if (terbitMs < 0) {
            return "[app] Auto-update " + komponen + " v" + target
                    + " ditunda: waktu terbit rilis tak terbaca"
                    + " (offline/rate-limit, atau rilisnya tak ada"
                    + Updater.saranStabilPrerelease(target)
                    + ") - soak fail-closed, update manual tetap bisa.";
        }
        return "[app] Auto-update " + komponen + " v" + target
                + " ditunda: rilis belum berumur 48 jam (masa soak).";
    }

    static boolean soakTerlewati(long terbitMs, long sekarang) {
        // Audit 3610: waktu terbit tak terbaca = soak belum
        // terlewati (fail-closed); siklus berikut mencoba
        // lagi, update manual tetap bisa jalan.
        if (terbitMs < 0) {
            return false;
        }
        return sekarang - terbitMs >= SOAK_UPDATE_MS;
    }

    // Audit 3656: perbaikan payload web-vault yang berubah
    // ke versi yang SAMA dengan terpasang bukan pemasangan
    // rilis baru - isinya sudah pernah dipasang pemilik
    // (mis. manual sesudah rilis segar), jadi soak 48 jam
    // tak boleh menunda unduh-ulang terverifikasinya
    // sementara payload termanipulasi tetap disajikan.
    // Target versi lain (rilis segar sungguhan) tetap
    // menunggu soak seperti biasa.
    static boolean soakDilewatiPerbaikanPayload(
            boolean payloadBerubah, String terpasang,
            String target) {
        return payloadBerubah
                && Updater.versiSamaPersis(terpasang, target);
    }

    // Audit 3041: taksiran jam dinding kini dari
    // jangkar monotonik. Jam dinding mentah hanya
    // dipakai bila jangkar tak ada; selain itu hasilnya
    // nilai terkecil antara jam dinding dan taksiran -
    // lompatan maju dikalahkan taksiran, lompatan
    // mundur fail-closed oleh jam dinding sendiri.
    // Audit 3653: elapsed ter-reset (reboot) tak lagi
    // mempercayai jam dinding mentah - jam dimajukan
    // 3 hari + reboot dulu mengalahkan soak 48 jam.
    // Kini sesudah reboot dibatasi wallJangkar + uptime
    // (batas bawah waktu nyata sejak jangkar, jadi
    // konservatif); jam yang benar sesudah lama mati
    // diterima kembali lewat koreksiSoakMatang sesudah
    // 48 jam nyata, update manual tetap bisa jalan.
    static long kiniSoak(long wallKini, long wallJangkar,
            long elapsedJangkar, long elapsedKini) {
        if (wallJangkar <= 0) {
            return wallKini;
        }
        if (elapsedJangkar <= 0 || elapsedKini < elapsedJangkar) {
            return Math.min(wallKini,
                    wallJangkar + Math.max(0, elapsedKini));
        }
        long taksiran = wallJangkar + (elapsedKini - elapsedJangkar);
        return Math.min(wallKini, taksiran);
    }

    // Audit 3653: nilai yang ditulis saat rebase jangkar
    // - hasil kiniSoak yang terbatas (sesudah reboot)
    // yang jadi jangkar baru, bukan jam dinding mentah
    // yang melompat; tanpa jangkar lama jam dinding
    // apa adanya.
    static long nilaiRebaseJangkarSoak(long wallKini,
            long wallJangkar, long hasilKiniSoak) {
        return wallJangkar > 0 && hasilKiniSoak < wallKini
                ? hasilKiniSoak : wallKini;
    }

    // Audit 3492: toleransi konsistensi jangkar soak -
    // hanya selisih sekecil ini yang boleh me-rebase
    // jangkar ke jam dinding. Toleransi lama 24 jam
    // membuat lompatan jam <=24 jam ikut ter-rebase pada
    // panggilan pertama dan panggilan kedua putaran yang
    // sama memakai jam melompat (soak menyusut s.d. 24 jam).
    static final long TOLERANSI_JANGKAR_SOAK_MS = 5L * 60 * 1000;

    // Audit 3492: selisih jam dinding terhadap taksiran
    // monotonik jangkar; Long.MIN_VALUE bila jangkar tak
    // sah (belum ada / elapsed ter-reset reboot).
    static long selisihJangkarSoak(long wallKini, long wallJangkar,
            long elapsedJangkar, long elapsedKini) {
        if (wallJangkar <= 0 || elapsedJangkar <= 0
                || elapsedKini < elapsedJangkar) {
            return Long.MIN_VALUE;
        }
        return wallKini - (wallJangkar + (elapsedKini - elapsedJangkar));
    }

    // Audit 3492: jangkar boleh di-rebase ke jam dinding
    // hanya bila tak sah atau konsisten dalam toleransi
    // kecil - lompatan jam tak pernah menggeser jangkar.
    static boolean jangkarSoakBolehRebase(long selisih) {
        return selisih == Long.MIN_VALUE
                || Math.abs(selisih) <= TOLERANSI_JANGKAR_SOAK_MS;
    }

    // Audit 3492: koreksi jam yang sah (jangkar lahir saat
    // jam tertinggal jauh lalu dikoreksi) tak boleh
    // mengunci soak sampai reboot: selisih yang sama
    // (dalam toleransi) bertahan >= masa soak secara
    // monotonik berarti jam baru stabil dan umur nyata
    // rilis sudah melewati soak, jadi jangkar boleh
    // menerima jam dinding. Lompatan serangan pun baru
    // diterima sesudah 48 jam nyata - soak tak menyusut.
    static boolean koreksiSoakMatang(long selisihKini,
            long selisihTercatat, long elapsedTercatat,
            long elapsedKini) {
        if (elapsedTercatat <= 0 || elapsedKini < elapsedTercatat) {
            return false;
        }
        return Math.abs(selisihKini - selisihTercatat)
                        <= TOLERANSI_JANGKAR_SOAK_MS
                && elapsedKini - elapsedTercatat >= SOAK_UPDATE_MS;
    }

    // Audit 3041: jam kini untuk soak + perawatan
    // jangkar. Audit 3492: rebase hanya dalam toleransi
    // kecil; ketidakkonsistenan besar ditahan taksiran
    // monotonik dan dipulihkan lewat koreksiSoakMatang.
    private static long kiniUntukSoak(SharedPreferences sp) {
        long wallKini = System.currentTimeMillis();
        long elapsedKini = android.os.SystemClock.elapsedRealtime();
        long wallJangkar = TgBackup.amanLong(sp, KEY_SOAK_JANGKAR_WALL, 0);
        long elapsedJangkar = TgBackup.amanLong(sp, KEY_SOAK_JANGKAR_ELAPSED, 0);
        long hasil = kiniSoak(wallKini, wallJangkar, elapsedJangkar, elapsedKini);
        long selisih = selisihJangkarSoak(wallKini, wallJangkar,
                elapsedJangkar, elapsedKini);
        if (jangkarSoakBolehRebase(selisih)) {
            // Audit 3653: rebase sesudah reboot menulis
            // nilai terbatas kiniSoak, bukan jam mentah -
            // selisih terhadap jam melompat lalu ditahan
            // taksiran dan dipulihkan koreksiSoakMatang.
            sp.edit().putLong(KEY_SOAK_JANGKAR_WALL,
                            nilaiRebaseJangkarSoak(wallKini,
                                    wallJangkar, hasil))
                    .putLong(KEY_SOAK_JANGKAR_ELAPSED, elapsedKini)
                    .remove(KEY_SOAK_KOREKSI_SELISIH)
                    .remove(KEY_SOAK_KOREKSI_ELAPSED).apply();
            return hasil;
        }
        long selisihTercatat = TgBackup.amanLong(
                sp, KEY_SOAK_KOREKSI_SELISIH, 0);
        long elapsedTercatat = TgBackup.amanLong(
                sp, KEY_SOAK_KOREKSI_ELAPSED, 0);
        if (koreksiSoakMatang(selisih, selisihTercatat,
                elapsedTercatat, elapsedKini)) {
            sp.edit().putLong(KEY_SOAK_JANGKAR_WALL, wallKini)
                    .putLong(KEY_SOAK_JANGKAR_ELAPSED, elapsedKini)
                    .remove(KEY_SOAK_KOREKSI_SELISIH)
                    .remove(KEY_SOAK_KOREKSI_ELAPSED).apply();
            return wallKini;
        }
        if (elapsedTercatat <= 0 || elapsedKini < elapsedTercatat
                || Math.abs(selisih - selisihTercatat)
                        > TOLERANSI_JANGKAR_SOAK_MS) {
            sp.edit().putLong(KEY_SOAK_KOREKSI_SELISIH, selisih)
                    .putLong(KEY_SOAK_KOREKSI_ELAPSED, elapsedKini).apply();
        }
        return hasil;
    }

    public static void cek(Context ctx, Aksi aksi, AturPending pending, boolean lengkap) {
        // Audit 1473: tryLock — cek berkala yang menumpuk antre di
        // belakang cek lain yang sedang berjalan (unduh bisa
        // berjam-jam) hanya membuang utas; lewati dengan catatan.
        if (!KUNCI_CEK.tryLock()) {
            try {
                catatAman(aksi, "[app] Cek update dilewati: cek lain sedang berjalan.");
            } catch (Exception ignored) {
            }
            return;
        }
        try {

            String latest = Updater.versiTargetBinary(ctx);
            if (latest == null) {
                // Audit 2860 arah (b): jangan return - blok
                // web-vault di bawah bisa tetap jalan dari pin
                // web-vault-nya sendiri. Rantai binary di bawah
                // aman terhadap latest null: versiSamaPersis
                // false, bandingVersi terhadap null >= 0, dan
                // cabang bandingReal > 0 digerbang eksplisit.
                catatAman(aksi, "[app] Cek update binary dilewati: versi terbaru"
                        + " tak terbaca (offline/rate-limit).");
            }

            SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            String real = ServerService.running
                    ? Updater.parseBinaryVersion(ServerService.binaryVersion)
                    : null;
            String current = Updater.versiSaatIni(ctx, real);
            boolean adaTerpasang = false;

            // Audit 2860 arah (a): target dari PIN belum tentu
            // ada rilisnya - pin salah ketik dulu tetap
            // diumumkan "tersedia" dan jalur auto memasang
            // stempel gagal 6 jam untuk upaya yang mustahil.
            // Verifikasi keberadaan asetnya lewat probe
            // checksum: tak terbukti -> lewati pengumuman dan
            // pemasangan putaran ini, tanpa stempel.
            boolean pinTakTerbukti = false;
            if (latest != null && Updater.adaKuncianBinary(ctx)
                    && Updater.versiPerluNaik(current, latest)) {
                Updater.HasilChecksum probe = Updater.fetchChecksumRinci(ctx,
                        Updater.binaryAssetUrl(latest, ServerService.ABI)
                                + ".sha256", 20000, 20000);
                if (probe.hex == null) {
                    pinTakTerbukti = true;
                    catatAman(aksi, "[app] Pin binary v" + latest
                            + (probe.sementara
                                    ? " belum bisa diverifikasi (jaringan"
                                            + " terganggu); pengumuman dan"
                                            + " pemasangan ditunda."
                                    : " tidak punya aset rilis; pengumuman"
                                            + " dan pemasangan dilewati."));
                }
            }

            int bandingReal = Updater.bandingVersi(real, latest);
            if (Updater.versiSamaPersis(real, latest)) {
                sp.edit().putString(ServerService.KEY_UPDATE_VERSION, latest).apply();
                pendingAman(pending, null);
                batalkanNotifikasiUpdate(ctx);
            } else if (latest != null && bandingReal > 0) {

                // Audit 2861: samakan cabang sama-persis -
                // penanda versi ditulis dari versi NYATA
                // yang berjalan, agar tak basi dan
                // versiSaatIni tak salah menilai saat
                // server mati.
                sp.edit().putString(ServerService.KEY_UPDATE_VERSION, real).apply();
                pendingAman(pending, null);
                batalkanNotifikasiUpdate(ctx);
            } else if (pendingUpdateBasi(current, latest)) {
                pendingAman(pending, null);
                batalkanNotifikasiUpdate(ctx);
            } else if (!pinTakTerbukti && Updater.versiPerluNaik(current, latest)) {
                if (TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE, false) && tanpaKuota(ctx)) {

                    long gagalAt = TgBackup.amanLong(sp, ServerService.KEY_BIN_DL_GAGAL_AT, 0);
                    // Audit 2792: masa soak 48 jam sebelum
                    // pemasangan otomatis (lihat
                    // soakTerlewati).
                    long terbitBinMs = Updater.rilisTerbitMs(ctx, latest);
                    if (!soakTerlewati(terbitBinMs, kiniUntukSoak(sp))) {
                        catatAman(aksi, pesanSoakDitunda("binary", latest,
                                terbitBinMs));
                        pendingAman(pending, latest);
                    } else if (bolehLewatiCobaLagi(gagalAt, System.currentTimeMillis())) {

                        pendingAman(pending, latest);
                    } else {
                        String msgBin = null;
                        try {
                            // Audit 3528: retry unduh menilai
                            // ulang tanpa-kuota (Wi-Fi bisa
                            // putus di tengah jalan).
                            Updater.pasangPenjagaTanpaKuota(latest);
                            try {
                                msgBin = Updater.tryUpdateTarget(ctx, latest);
                            } finally {
                                Updater.lepasPenjagaTanpaKuota();
                            }
                            if (hasilUpdateTertunda(msgBin)) {
                                // Audit 2862: tertunda bukan
                                // sukses - stempel gagal tetap
                                // berlaku dan pending disimpan,
                                // sama seperti jalur exception.
                                try {
                                    sp.edit().putLong(ServerService.KEY_BIN_DL_GAGAL_AT,
                                            System.currentTimeMillis()).apply();
                                } catch (Exception ignored) {
                                }
                                pendingAman(pending, latest);
                            } else {
                                pendingAman(pending, null);
                                batalkanNotifikasiUpdate(ctx);
                                if (Updater.binaryBerubah(msgBin)) {
                                    adaTerpasang = true;
                                }
                                try {
                                    sp.edit().remove(ServerService.KEY_BIN_DL_GAGAL_AT).apply();
                                } catch (Exception ignored) {
                                }
                            }
                        } catch (Exception e) {
                            catatAman(aksi, "[app] Auto-update gagal: " + e.getMessage());
                            // Audit 3605: metered tak dicatat gagal.
                            if (!penundaanMetered(e.getMessage())) {
                                try {
                                    sp.edit().putLong(ServerService.KEY_BIN_DL_GAGAL_AT,
                                            System.currentTimeMillis()).apply();
                                } catch (Exception ignored) {
                                }
                            }
                            pendingAman(pending, latest);
                            msgBin = null;
                        }
                        // Audit 2617: callback UI/log berjalan di luar
                        // try pemasangan dan masing-masing dijaga -
                        // callback yang melempar sesudah update
                        // terpasang tidak lagi tercatat sebagai gagal.
                        if (msgBin != null) {
                            try {
                                aksi.toast(msgBin);
                            } catch (Exception ignored) {
                            }
                            try {
                                catatAman(aksi, "[app] " + msgBin);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                } else {
                    pendingAman(pending, latest);
                    // Audit 3707: callback pengumuman yang
                    // melempar tak boleh membatalkan sisa
                    // putaran (blok web-vault di bawah).
                    try {
                        aksi.kabariTersedia(latest);
                    } catch (Exception ignored) {
                    }

                    String tercatat = TgBackup.amanString(sp, "tg_notified_version", "");
                    if (tawarkanBaru(tercatat, latest)) {
                        boolean notifTampil = tampilkanNotifikasi(ctx, latest);
                        // Audit 3707: pengumuman Telegram yang
                        // melempar digerbang seperti kabar
                        // restart - penanda + sisa putaran
                        // tetap jalan.
                        try {
                            TgBackup.sendMessage(ctx, "Update Vaultwarden v" + latest
                                    + " tersedia. Kirim /update ke bot untuk memasang dari jauh.");
                        } catch (Exception ignoredKabar) {
                        }
                        // Penanda dicatat sesudah pengumuman DICOBA di
                        // kedua kanal, bukan digerbang keberhasilan
                        // notifikasi sistem: izin notifikasi mati dulu
                        // membuat pesan Telegram terkirim ulang pada
                        // setiap pembukaan aplikasi (Audit 599).
                        // Keputusan itu predikat murni catatPenandaPengumuman
                        // — tanda tangannya sengaja tak menerima hasil
                        // notifikasi sistem (Audit 609).
                        // Audit 2859: "dicoba" kini dihitung jujur -
                        // pengumuman hanya dianggap tersampaikan bila
                        // minimal satu kanal benar-benar bisa
                        // menyampaikan: notifikasi tampil, ATAU
                        // Telegram terkonfigurasi (token+chat terisi).
                        // Bila keduanya mustahil, penanda TIDAK
                        // ditulis agar versi itu diumumkan ulang
                        // sesudah ada kanal yang hidup; tanpa kanal
                        // yang hidup pun tak ada kirim ulang yang
                        // bisa mengganggu, jadi pelajaran Audit 599
                        // tetap utuh.
                        boolean tgSiap = !Util.amanTrim(TgBackup.amanString(
                                sp, TgBackup.KEY_TG_TOKEN, "")).isEmpty()
                                && !Util.amanTrim(TgBackup.amanString(
                                        sp, TgBackup.KEY_TG_CHAT, "")).isEmpty();
                        if (catatPenandaPengumuman(tercatat, latest,
                                notifTampil || tgSiap)) {
                            sp.edit().putString("tg_notified_version", latest).apply();
                        }
                    }
                }
            }
            if (lengkap) {

                if (TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_UPDATE_WV, false)
                        && tanpaKuota(ctx)) {
                    String msgWv = null;
                    try {
                        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR,
                                ServerService.dataDirBawaanSegar());
                        {
                            boolean payloadHilang = !webVaultSiapAman(
                                    ctx, aksi, dataDir);
                            String targetWv = Updater.versiTargetWebVault(ctx);
                            String marker = Updater.webVaultFromVersion(ctx);
                            boolean terkunciWv = Updater.adaKuncianWebVault(ctx);
                            long gagalWvAt = TgBackup.amanLong(sp,
                                    ServerService.KEY_WV_DL_GAGAL_AT, 0);
                            // Audit 3568: integritas payload
                            // dinilai walau versi sama.
                            // Audit 3706: tapi hash-nya dilewati
                            // bila hasil tak bisa dipakai (target
                            // + penanda kosong, atau backoff).
                            String penandaPrefWv = Updater
                                    .webVaultPenandaPref(ctx);
                            boolean payloadBerubah = !Updater
                                    .sidikWvDalamJeda(ctx)
                                    && perluHashPayloadWv(
                                    targetWv, marker,
                                    penandaPrefWv,
                                    ServerService.bolehCobaUnduhLagi(
                                            gagalWvAt,
                                            System.currentTimeMillis()))
                                    && Updater.payloadWvTerpasangBerubah(
                                            ctx, dataDir);
                            if (payloadHilang && penandaPrefWv != null
                                    && !penandaPrefWv.isEmpty()) {
                                payloadBerubah = true;
                                marker = penandaPrefWv;
                            }
                            if (payloadBerubah) {
                                // Audit 3658: versi disk
                                // dikuasai payload berubah -
                                // acuan target/soak penanda
                                // pref tepercaya.
                                marker = Updater
                                        .webVaultPenandaPref(ctx);
                            }
                            // Audit 3643: payload berubah di
                            // atas target diperbaiki ke versi
                            // terpasang, bukan ditunda
                            // anti-downgrade selamanya.
                            targetWv = Updater.targetPerbaikanWv(
                                    marker, targetWv, terkunciWv,
                                    payloadBerubah);
                            if (Updater.webVaultOtomatisPerluUpdate(marker, targetWv,
                                    terkunciWv, payloadBerubah)) {
                                // Audit 2792: soak yang sama
                                // untuk web vault (rilis yang
                                // sama dengan binary).
                                // Audit 3656: kecuali perbaikan
                                // payload berubah versi sama.
                                long terbitWvMs = soakDilewatiPerbaikanPayload(
                                                payloadBerubah, marker,
                                                targetWv)
                                        ? 0L
                                        : Updater.rilisTerbitMs(ctx, targetWv);
                                if (!soakDilewatiPerbaikanPayload(
                                                payloadBerubah, marker,
                                                targetWv)
                                        && !soakTerlewati(terbitWvMs,
                                        kiniUntukSoak(sp))) {
                                    catatAman(aksi, pesanSoakDitunda(
                                            "web-vault", targetWv,
                                            terbitWvMs));
                                } else if (ServerService.bolehCobaUnduhLagi(gagalWvAt,
                                        System.currentTimeMillis())) {
                                    // Audit 3528: cermin penjaga
                                    // tanpa-kuota jalur binary.
                                    Updater.pasangPenjagaTanpaKuota(targetWv);
                                    try {
                                        msgWv = Updater.updateWebVaultTarget(ctx, targetWv);
                                    } finally {
                                        Updater.lepasPenjagaTanpaKuota();
                                    }
                                    if (hasilUpdateTertunda(msgWv)) {
                                        // Audit 3149: tertunda bukan
                                        // sukses - stempel gagal tetap
                                        // berlaku, sama seperti jalur
                                        // binary (Audit 2862) dan
                                        // jalur exception.
                                        try {
                                            sp.edit().putLong(ServerService.KEY_WV_DL_GAGAL_AT,
                                                    System.currentTimeMillis()).apply();
                                        } catch (Exception ignored) {
                                        }
                                    } else {
                                        if (TgBot.webVaultBerubah(msgWv)) {
                                            adaTerpasang = true;
                                        }
                                        try {
                                            sp.edit().remove(ServerService.KEY_WV_DL_GAGAL_AT).apply();
                                        } catch (Exception ignored) {
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        // Audit 3605: metered tak dicatat gagal.
                        if (!penundaanMetered(e.getMessage())) {
                            try {
                                sp.edit().putLong(ServerService.KEY_WV_DL_GAGAL_AT,
                                        System.currentTimeMillis()).apply();
                            } catch (Exception ignored) {
                            }
                        }
                        catatAman(aksi, "[app] Auto-update web-vault gagal: " + e.getMessage());
                        msgWv = null;
                    }
                    // Audit 2617: callback di luar try pemasangan,
                    // masing-masing dijaga (lihat cabang binary).
                    if (msgWv != null) {
                        try {
                            aksi.toast(msgWv);
                        } catch (Exception ignored) {
                        }
                        try {
                            catatAman(aksi, "[app] " + msgWv);
                        } catch (Exception ignored) {
                        }
                    }
                }

            }
            if (perluKabarRestartManual(adaTerpasang, ServerService.running,
                    TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_RESTART_UPDATE, false))) {
                // Audit 3493: update terpasang selagi server
                // jalan tapi auto-restart mati - dulu senyap
                // (toast jalur alarm hanya log, Telegram hanya
                // cabang auto-restart) sehingga versi baru tak
                // pernah aktif dan pemilik mengira terlindungi.
                catatAman(aksi, "[app] Update otomatis terpasang - restart"
                        + " server manual agar versi baru aktif.");
                try {
                    TgBackup.sendMessage(ctx, "Update otomatis terpasang"
                            + " - server masih menjalankan versi lama."
                            + " Kirim /restart ke bot atau restart dari"
                            + " aplikasi agar versi baru aktif.");
                } catch (Exception ignoredKabar) {
                }
            }
            // Audit 3707: penanda restart tertunda dibaca
            // tiap putaran; server mati / versi jalan sudah
            // berubah = restart manual sudah terjadi.
            String penandaRestart = TgBackup.amanString(sp,
                    KEY_RESTART_UPDATE_TERTUNDA, null);
            String versiJalanKini = ServerService.running
                    ? Updater.parseBinaryVersion(
                            ServerService.binaryVersion)
                    : null;
            if (penandaRestart != null
                    && (!ServerService.running
                            || (!penandaRestart.isEmpty()
                                    && !penandaRestart.equals(
                                            versiJalanKini)))) {
                try {
                    sp.edit().remove(KEY_RESTART_UPDATE_TERTUNDA)
                            .apply();
                } catch (Exception ignored) {
                }
                penandaRestart = null;
            }
            if (perluRestartUpdate(adaTerpasang, penandaRestart,
                    versiJalanKini, ServerService.running,
                    TgBackup.amanBoolean(sp, ServerService.KEY_AUTO_RESTART_UPDATE, false))) {
                catatAman(aksi, "[app] Auto-restart setelah update...");
                // Audit 2792: kabari pemilik lewat Telegram
                // SEBELUM restart, bukan sesudah - vault akan
                // tak terjangkau sebentar dan ia berhak tahu
                // sebabnya lebih dulu.
                try {
                    TgBackup.sendMessage(ctx, "Update otomatis terpasang"
                            + " - server Vaultwarden restart otomatis"
                            + " sekarang agar versi baru aktif. Vault tak"
                            + " terjangkau sebentar; bila tak kembali"
                            + " dalam beberapa menit, kirim /start.");
                } catch (Exception ignoredKabar) {
                }
                // Audit 3707: restart yang melempar/ditolak
                // digerbang di sini - sisa putaran tetap
                // jalan dan penanda membuat putaran berikut
                // mencoba lagi, bukan server lama selamanya.
                boolean restartOk = false;
                try {
                    restartOk = aksi.restartServer();
                } catch (Exception e) {
                    catatAman(aksi, "[app] Auto-restart sesudah update"
                            + " gagal: " + e.getMessage()
                            + " - dicoba lagi putaran cek berikut.");
                }
                try {
                    if (restartOk) {
                        sp.edit().remove(KEY_RESTART_UPDATE_TERTUNDA)
                                .apply();
                    } else {
                        sp.edit().putString(
                                KEY_RESTART_UPDATE_TERTUNDA,
                                versiJalanKini == null
                                        ? "" : versiJalanKini)
                                .apply();
                        catatAman(aksi, "[app] Auto-restart sesudah"
                                + " update belum berhasil - dicoba"
                                + " lagi putaran cek berikut.");
                    }
                } catch (Exception ignored) {
                }
            }
            try {
                TgBackup.notifyLowStorage(ctx);
            } catch (Exception ignored) {
            }
            if (lengkap) {
                try {
                    aksi.tawarkanWebVault();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {

            try {
                String m = e.getMessage();
                catatAman(aksi, "[app] Cek update gagal: "
                        + (m != null && !m.isEmpty() ? m : e.getClass().getSimpleName()));
            } catch (Exception ignored) {
            }
        } finally {
            KUNCI_CEK.unlock();
        }
    }

    // Audit 3708: jaringan tanpa-kuota wajib terbukti
    // punya internet tervalidasi - Wi-Fi captive portal /
    // tanpa uplink dulu dinilai tanpa kuota, unduhan gagal
    // lalu backoff 6 jam walau internet pulih sejam
    // kemudian.
    static boolean jaringanTanpaKuotaLayak(boolean internet,
            boolean tervalidasi, boolean vpn, boolean metered) {
        return internet && tervalidasi && !vpn && !metered;
    }

    @SuppressWarnings("deprecation")
    public static boolean tanpaKuota(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {

                android.net.Network aktif;
                try {
                    aktif = cm.getActiveNetwork();
                } catch (Exception e) {
                    return false;
                }
                if (aktif == null) {
                    return false;
                }
                // Audit 2864: kapabilitas yang tak bisa
                // dibaca (null/lempar) dulu ditelan dan cek
                // VPN terlewat diam-diam - kini gagal-
                // tertutup: tanpa bukti bukan-VPN, unduhan
                // otomatis tak jalan putaran ini.
                android.net.NetworkCapabilities cap;
                try {
                    cap = cm.getNetworkCapabilities(aktif);
                } catch (Exception e) {
                    return false;
                }
                if (cap == null) {
                    return false;
                }
                // Audit 3708: INTERNET + VALIDATED wajib -
                // captive portal/tanpa uplink tak lagi lolos
                // sebagai tanpa kuota. Keduanya API 21/23,
                // cabang ini SDK >= M (23).
                return jaringanTanpaKuotaLayak(
                        cap.hasCapability(android.net.NetworkCapabilities
                                .NET_CAPABILITY_INTERNET),
                        cap.hasCapability(android.net.NetworkCapabilities
                                .NET_CAPABILITY_VALIDATED),
                        cap.hasTransport(android.net.NetworkCapabilities
                                .TRANSPORT_VPN),
                        cm.isActiveNetworkMetered());
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            // Audit 3708: jalur lama (API < 23, tanpa
            // kapabilitas validasi) minimal wajib benar-benar
            // terhubung, bukan sekadar jaringan aktif tercatat.
            if (ni == null || !ni.isConnected()) {
                return false;
            }
            int t = ni.getType();

            if (t == ConnectivityManager.TYPE_VPN) {
                return false;
            }
            return t == ConnectivityManager.TYPE_WIFI
                    || t == ConnectivityManager.TYPE_ETHERNET
                    || t == ConnectivityManager.TYPE_WIMAX;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    /** Batalkan notifikasi "update tersedia" (ID 2): sesudah update
     *  terpasang lewat jalur mana pun, notifikasi itu menyesatkan bila
     *  tetap tergantung di laci (Audit 600). */
    static void batalkanNotifikasiUpdate(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(2);
            }
        } catch (Exception ignored) {
        }
    }

    // Audit 3527: notifikasi hanya benar-benar tampil bila
    // izin diberikan, notifikasi aplikasi hidup, dan kanal
    // tak dimatikan (importance NONE). Nilai tak terbaca
    // (-1) tak menghalangi - hanya bukti mati yang menolak.
    // IMPORTANCE_NONE ditulis literal 0 (nilainya memang 0) -
    // konstanta itu baru ada API 24 sedangkan minSdk 21
    // (lint InlinedApi).
    static boolean notifikasiBisaTampil(boolean izinDiberikan,
            boolean aplikasiAktif, int importanceKanal) {
        return izinDiberikan && aplikasiAktif
                && importanceKanal != 0;
    }

    public static boolean tampilkanNotifikasi(Context ctx, String version) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel("vw_updates",
                        ctx.getString(R.string.notif_update),
                        NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
        }
        Intent intent = new Intent(ctx, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, intent, flags);
        android.app.Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new android.app.Notification.Builder(ctx, "vw_updates");
        } else {
            b = new android.app.Notification.Builder(ctx);
        }
        android.app.Notification n = b.setContentTitle(
                        ctx.getString(R.string.notif_update))
                .setContentText(ctx.getString(
                        R.string.update_tersedia_singkat, version))
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(pi)
                .setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build();

        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return false;
        }
        try {

            boolean izinDiberikan = true;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                try {
                    izinDiberikan = ctx.checkSelfPermission(
                            "android.permission.POST_NOTIFICATIONS")
                            == android.content.pm.PackageManager.PERMISSION_GRANTED;
                } catch (Exception ignoredPerm) {
                    return false;
                }
            }
            // Audit 3527: kanal vw_updates mati / notifikasi
            // aplikasi dimatikan membuat sistem membuang
            // notifikasi, tapi dulu dinilai tampil sehingga
            // penanda pengumuman tertulis dan versi itu tak
            // pernah diumumkan ulang.
            boolean aplikasiAktif = true;
            int importanceKanal = -1;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    aplikasiAktif = nm.areNotificationsEnabled();
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel kanalAda =
                            nm.getNotificationChannel("vw_updates");
                    if (kanalAda != null) {
                        importanceKanal = kanalAda.getImportance();
                    }
                }
            } catch (Exception ignoredKanal) {
            }
            if (!notifikasiBisaTampil(izinDiberikan, aplikasiAktif,
                    importanceKanal)) {
                ServerService.catatLog("[app] Notifikasi update tertahan:"
                        + " izin/kanal notifikasi tidak aktif.");
                return false;
            }
            nm.notify(2, n);
            return true;
        } catch (SecurityException ignored) {
            return false;
        }
    }
}
