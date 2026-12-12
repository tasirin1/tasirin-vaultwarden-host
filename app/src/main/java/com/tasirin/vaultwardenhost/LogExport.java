package com.tasirin.vaultwardenhost;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class LogExport {

    private LogExport() {
    }

    private static final java.security.SecureRandom ACAK =
            new java.security.SecureRandom();

    // Audit 3505: API 29 targetSdk 28 masih legacy storage -
    // insert MediaStore Downloads tanpa WRITE_EXTERNAL_STORAGE
    // ditolak MediaProvider. Izin tulis wajib diminta sampai
    // API 29; API 30+ scoped storage tak membutuhkannya.
    static boolean eksporButuhIzinTulis(int sdk) {
        return sdk <= 29;
    }

    @SuppressWarnings("deprecation")
    public static String simpanKeDownload(Activity act, String logMentah) {
        String log = LogActivity.butuhSamaran(logMentah)
                ? LogActivity.samarkanLog(logMentah) : (logMentah == null ? "" : logMentah);

        StringBuilder kepala = new StringBuilder(256);
        kepala.append("=== Tasirin Vaultwarden Host - Server Log (realtime) ===\n");
        kepala.append("Time: ")
                .append(Util.formatTanggalSekarang("yyyy-MM-dd HH:mm:ss"))
                .append('\n');
        try {
            android.content.pm.PackageInfo info =
                    act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            kepala.append("App version: ").append(info.versionName)
                    .append(" (build ").append(info.versionCode).append(")\n");
        } catch (Exception ignored) {
            kepala.append("App version: ?\n");
        }
        kepala.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");

        kepala.append("Device: [perangkat disamarkan]\n\n");
        String kepalaTeks = kepala.toString();
        String badan = log.isEmpty() ? "(No server activity yet)\n" : log;

        String stamp = Util.formatTanggalSekarang("yyyyMMdd-HHmmss-SSS");
        String name = namaLog(stamp, ACAK);
        boolean ok = false;
        android.net.Uri pendingUri = null;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver resolver = act.getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                values.put(MediaStore.Downloads.RELATIVE_PATH, "Download/");
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                pendingUri = uri;
                if (uri != null) {
                    // Audit 2632: ok hanya boleh dipasang
                    // sesudah stream LUAR MediaStore
                    // tertutup tanpa galat - sebelumnya
                    // ok=true di dalam blok, sehingga
                    // penutupan stream luar yang gagal
                    // (masuk catch, URI terhapus) tetap
                    // dilaporkan sukses. Kelas cacat
                    // yang sama dengan Audit 2614 di
                    // jalur API < 29.
                    boolean tertulis = false;
                    try (OutputStream mentah = resolver.openOutputStream(uri)) {
                        if (mentah != null) {
                            try (java.io.OutputStreamWriter w =
                                    new java.io.OutputStreamWriter(mentah, StandardCharsets.UTF_8)) {
                                w.write(kepalaTeks);
                                w.write(badan);
                                w.write('\n');
                            }
                            tertulis = true;
                        } else {
                            resolver.delete(uri, null, null);
                        }
                    } catch (Exception e) {
                        tertulis = false;
                        resolver.delete(uri, null, null);
                    }
                    ok = tertulis;
                    if (ok) {
                        try {
                            ContentValues done = new ContentValues();
                            done.put(MediaStore.Downloads.IS_PENDING, 0);
                            // Audit 3061: nilai kembali update
                            // diperiksa - 0 baris tanpa lemparan
                            // berarti IS_PENDING tak terlepas dan
                            // berkas tak terlihat di Downloads;
                            // perlakukan seperti cabang gagal.
                            if (resolver.update(uri, done, null, null) <= 0) {
                                try {
                                    resolver.delete(uri, null, null);
                                } catch (Exception ignored) {
                                }
                                ok = false;
                            }
                        } catch (Exception e) {
                            try {
                                resolver.delete(uri, null, null);
                            } catch (Exception ignored) {
                            }
                            ok = false;
                        }
                    }
                }
            } catch (Exception ignored) {

                try {
                    if (!ok && pendingUri != null) {
                        act.getContentResolver().delete(pendingUri, null, null);
                    }
                } catch (Exception ignored2) {
                }
            }
        } else {

            boolean punyaAkses;
            try {
                punyaAkses = StoragePerm.sudahPunyaAkses(act);
            } catch (Exception e) {
                punyaAkses = false;
            }
            if (!punyaAkses) {
                return null;
            }
            File tujuan = null;
            try {
                File dir = Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
                if (dir != null && (dir.isDirectory() || dir.mkdirs())) {

                    for (int coba = 0; coba < 5 && tujuan == null; coba++) {
                        if (coba > 0) {
                            name = namaLog(stamp, ACAK);
                        }
                        try {
                            File cand = new File(dir, name);
                            if (cand.createNewFile()) {
                                tujuan = cand;
                            }
                        } catch (Exception ignored) {

                            continue;
                        }
                    }
                    if (tujuan == null) {
                        return null;
                    }

                    try {
                        String kanonDir = dir.getCanonicalPath();
                        String kanonTujuan = tujuan.getCanonicalPath();
                        if (!kanonTujuan.equals(kanonDir + File.separator + tujuan.getName())) {
                            try { tujuan.delete(); } catch (Exception ignored2) { }
                            return null;
                        }
                    } catch (Exception e) {
                        try { tujuan.delete(); } catch (Exception ignored2) { }
                        return null;
                    }
                    // Audit 3755: tulis lewat bukaan
                    // Audit 3755: tervalidasi fd (pola
                    // Audit 3755: Audit 3342), bukan
                    // Audit 3755: FileOutputStream berbasis
                    // Audit 3755: path - penukaran symlink
                    // Audit 3755: antara cek kanonik dan
                    // Audit 3755: buka dulu menimpa target.
                    tulisLogKeBerkasAman(tujuan,
                            kepalaTeks + badan + "\n");
                    // Audit 2614: ok hanya sesudah writer benar-benar
                    // tertutup (flush akhir di close) - kegagalan close
                    // jatuh ke catch luar dengan ok=false sehingga berkas
                    // parsial dihapus, bukan dilaporkan sukses.
                    ok = true;
                }
            } catch (Exception ignored) {
            }
            if (!ok && tujuan != null) {
                tujuan.delete();
            }
        }
        return ok ? name : null;
    }

    // Audit 3755: tulis ekspor log API <29 lewat
    // Audit 3755: ServerService.bukaTulisAman -
    // Audit 3755: RandomAccessFile tanpa potong,
    // Audit 3755: identitas fd + kanonik divalidasi,
    // Audit 3755: baru setLength(0); tautan tanaman
    // Audit 3755: ditolak sebelum target tersentuh.
    static void tulisLogKeBerkasAman(File tujuan, String isi)
            throws java.io.IOException {
        try (java.io.RandomAccessFile raf =
                ServerService.bukaTulisAman(tujuan)) {
            raf.write(isi.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String namaLog(String stamp, java.security.SecureRandom rnd) {
        long acak = rnd.nextLong() & 0xFFFFFFFFFFFFL;
        return "tasirin-vaultwarden-host-log-" + stamp + "-"
                + Util.hex12(acak) + ".txt";
    }
}
