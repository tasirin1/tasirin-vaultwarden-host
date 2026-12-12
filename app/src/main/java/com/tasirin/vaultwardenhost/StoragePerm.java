package com.tasirin.vaultwardenhost;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

public final class StoragePerm {

    private StoragePerm() {
    }

    public static boolean butuhKelolaSemuaFile(int sdk) {
        return sdk >= Build.VERSION_CODES.R;
    }

    private static final String[] IZIN_KOSONG = new String[0];
    // Audit 1483: cukup WRITE — READ satu grup izin (STORAGE)
    // dengan WRITE, jadi WRITE yang diberikan ikut memberi READ
    // pada model izin runtime targetSdk ini; READ tetap ada di
    // manifest untuk FileShareProvider. Meminta keduanya hanya
    // menambah gesekan dialog.
    private static final String[] IZIN_RW = new String[]{
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
    };

    public static String[] izinRuntime(int sdk) {
        if (sdk < Build.VERSION_CODES.M) {
            return IZIN_KOSONG;
        }
        // Audit 2968: sejak API 30 izin tulis runtime tak lagi
        // membuka jalur berkas sembarang (scoped storage) dan
        // sejak target 33 tak bisa diberikan sama sekali -
        // folder kustom jalurnya izin akses semua file.
        if (butuhKelolaSemuaFile(sdk)) {
            return IZIN_KOSONG;
        }
        return IZIN_RW.clone();
    }

    public static boolean butuhIzinEksternal(String dataDir) {
        if (dataDir == null) {
            return true;
        }
        String d = dataDir.trim();
        if (d.isEmpty()) {
            return true;
        }
        if (folderPribadiAplikasi(d)) {
            // Audit 3553: pencocokan privat tekstual - symlink
            // di dalam folder privat yang menunjuk keluar dulu
            // dinilai tak butuh izin, lalu tulis gagal tanpa
            // diarahkan ke layar izin. Path kanonik wajib ikut
            // privat; kanonik tak terbaca = arah fail-closed.
            String kanonik = null;
            try {
                kanonik = new java.io.File(d).getCanonicalPath();
            } catch (Exception ignored) {
            }
            return !privatSesudahKanonik(d, kanonik);
        }
        if (folderInternalPribadi(d)) {
            // Audit 3736: cermin Audit 3553 untuk folder
            // internal - symlink di dalam /data/data/<pkg>/
            // ke storage bersama dulu lolos tanpa diarahkan
            // ke layar izin; path kanonik wajib ikut internal
            // privat, kanonik tak terbaca = fail-closed.
            String kanonik = null;
            try {
                kanonik = new java.io.File(d).getCanonicalPath();
            } catch (Exception ignored) {
            }
            return !internalSesudahKanonik(d, kanonik);
        }
        // Audit 3621: path di luar akar dikenal (relatif,
        // huruf besar, akar asing) fail-closed butuh izin -
        // dulu false sehingga tulis gagal tanpa diarahkan
        // ke layar izin.
        return true;
    }

    // Audit 3621: folder internal privat aplikasi sendiri
    // memang tak butuh izin eksternal.
    static boolean folderInternalPribadi(String d) {
        if (d == null) {
            return false;
        }
        // Audit 3736: segmen ".." ditolak mentah-mentah,
        // cermin folderPribadiAplikasi (Audit 3437) -
        // pencocokan awalan di bawah tekstual sehingga
        // /data/data/<pkg>/../../aplikasi.lain ternilai
        // internal privat padahal keluar folder sendiri.
        int dari = 0;
        while (true) {
            int garis = d.indexOf('/', dari);
            String bagian = garis < 0
                    ? d.substring(dari) : d.substring(dari, garis);
            if (bagian.equals("..")) {
                return false;
            }
            if (garis < 0) {
                break;
            }
            dari = garis + 1;
        }
        String pkg = "com.tasirin.vaultwardenhost";
        if (d.equals("/data/data/" + pkg)
                || d.startsWith("/data/data/" + pkg + "/")) {
            return true;
        }
        for (String awalan : new String[]{"/data/user/", "/data/user_de/"}) {
            if (d.startsWith(awalan)) {
                int garis = d.indexOf('/', awalan.length());
                if (garis > awalan.length()) {
                    String sisa = d.substring(garis + 1);
                    return sisa.equals(pkg) || sisa.startsWith(pkg + "/");
                }
            }
        }
        return false;
    }

    static boolean folderPribadiAplikasi(String d) {
        // Audit 3437: segmen ".." DITOLAK mentah-mentah (bukan
        // Audit 3437: dinormalisasi) - pencocokan sisa di bawah
        // Audit 3437: adalah tekstual, jadi ".../vaultwardenhost/
        // Audit 3437: ../files" ternilai privat padahal
        // Audit 3437: ternormalisasi ke Android/data/files, dan
        // Audit 3437: ".../../../com.aplikasi.lain/files" ke
        // Audit 3437: folder privat APLIKASI LAIN. Menolak adalah
        // Audit 3437: arah fail-closed: butuhIzinEksternal lalu
        // Audit 3437: meminta izin (atau mkdirs + dataDirAman di
        // Audit 3437: ServerService:2462 tetap menjaga) - tak
        // Audit 3437: pernah salah memberi jalan bebas. Pecah
        // Audit 3437: manual (indexOf) supaya tak kompilasi
        // Audit 3437: Pattern tiap panggil (peringatan gerbang).
        int dari = 0;
        while (true) {
            int garis = d.indexOf('/', dari);
            String bagian = garis < 0
                    ? d.substring(dari) : d.substring(dari, garis);
            if (bagian.equals("..")) {
                return false;
            }
            if (garis < 0) {
                break;
            }
            dari = garis + 1;
        }
        String segmen = "Android/data/com.tasirin.vaultwardenhost";
        int potong = -1;
        if (d.startsWith("/sdcard/")) {
            potong = "/sdcard/".length();
        } else if (d.startsWith("/storage/") || d.startsWith("/mnt/")) {
            int awal = d.startsWith("/storage/")
                    ? "/storage/".length() : "/mnt/".length();
            int garis = d.indexOf('/', awal);
            if (garis > awal) {
                potong = garis + 1;
                // Audit 2778: media_rw juga akar dua
                // segmen (segmen kedua UUID volume),
                // sejajar emulated/<id-pengguna>.
                // Audit 2811: expand juga - volume
                // adoptable terpasang di
                // /mnt/expand/<uuid>, dua segmen
                // sebelum Android/data.
                if (d.startsWith("emulated/", awal)
                        || d.startsWith("media_rw/", awal)
                        || d.startsWith("expand/", awal)) {
                    int garis2 = d.indexOf('/', potong);
                    if (garis2 > potong) {
                        potong = garis2 + 1;
                    }
                }
            }
        }
        if (potong < 0) {
            return false;
        }
        String sisa = d.substring(potong);
        return sisa.equals(segmen) || sisa.startsWith(segmen + "/");
    }

    // Audit 3553: privat tekstual hanya sah bila path kanonik
    // (symlink teresolusi) juga privat aplikasi ini.
    static boolean privatSesudahKanonik(String tekstual, String kanonik) {
        return folderPribadiAplikasi(tekstual)
                && kanonik != null
                && folderPribadiAplikasi(kanonik);
    }

    // Audit 3736: internal privat tekstual hanya sah bila
    // path kanonik (symlink teresolusi) juga internal
    // privat aplikasi ini; /data/data/<pkg> terkanonisasi
    // ke /data/user/0/<pkg> tetap lolos karena kedua
    // bentuk diterima folderInternalPribadi.
    static boolean internalSesudahKanonik(String tekstual,
            String kanonik) {
        return folderInternalPribadi(tekstual)
                && kanonik != null
                && folderInternalPribadi(kanonik);
    }

    static boolean cukupAkses(int sdk, boolean kelolaSemuaFile, boolean tulisDiberikan) {
        if (butuhKelolaSemuaFile(sdk)) {
            // Audit 2968: grant WRITE lama bukan akses nyata ke
            // folder kustom sejak scoped storage (API 30+) -
            // hanya akses semua file yang berlaku.
            return kelolaSemuaFile;
        }
        if (sdk >= 23) {
            return tulisDiberikan;
        }
        return true;
    }

    public static boolean sudahPunyaAkses(Context ctx) {
        boolean kelola = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                kelola = Environment.isExternalStorageManager();
            } catch (Exception ignored) {
            }
        }
        boolean tulis = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                tulis = ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED;
            } catch (Exception ignored) {
            }
        }
        return cukupAkses(Build.VERSION.SDK_INT, kelola, tulis);
    }

    static boolean tulisDiizinkan(String[] permissions, int[] grantResults) {
        if (permissions == null || grantResults == null) {
            return false;
        }
        int n = Math.min(permissions.length, grantResults.length);
        for (int i = 0; i < n; i++) {
            if (Manifest.permission.WRITE_EXTERNAL_STORAGE.equals(permissions[i])) {
                return grantResults[i] == PackageManager.PERMISSION_GRANTED;
            }
        }
        return false;
    }

    // Audit 3551: hasil izin terinterupsi (grantResults kosong,
    // mis. proses dibuat ulang saat dialog tampil) bukan
    // penolakan pengguna - dulu divonis ditolak dan bisa
    // berlabel PERMANEN palsu.
    static boolean hasilIzinTerinterupsi(String[] permissions,
            int[] grantResults) {
        if (permissions == null || grantResults == null
                || permissions.length == 0 || grantResults.length == 0) {
            return true;
        }
        int n = Math.min(permissions.length, grantResults.length);
        for (int i = 0; i < n; i++) {
            if (Manifest.permission.WRITE_EXTERNAL_STORAGE
                    .equals(permissions[i])) {
                return false;
            }
        }
        return true;
    }

    public static boolean mintaIzinBilaPerlu(Activity act, String dataDir,
            int reqTulis) {
        if (!butuhIzinEksternal(dataDir)) {
            return false;
        }
        return mintaIzinBilaPerlu(act, reqTulis);
    }

    static final String KEY_IZIN_TULIS_DIMINTA = "izin_tulis_diminta";

    // Audit 2978: predikat murni jalur pasif - izin tulis
    // hanya diminta dari pembukaan layar bila memang ada
    // yang bisa diminta (API 23-29), belum diberikan, dan
    // belum pernah diminta lewat jalur pasif.
    static boolean perluMintaIzinTulis(int sdk, boolean tulisDiberikan,
            boolean sudahDiminta) {
        if (sdk < Build.VERSION_CODES.M || butuhKelolaSemuaFile(sdk)) {
            return false;
        }
        return !tulisDiberikan && !sudahDiminta;
    }

    public static boolean mintaIzinBilaPerlu(Activity act, int reqTulis) {
        // Audit 2978: jalur pasif (membuka layar utama /
        // pengaturan) meminta SEKALI saja - dulu dialog izin
        // sistem menyembul pada tiap cold start di API 23-29
        // dengan folder kustom tanpa grant, walau pengguna
        // tak menekan apa pun. Bendera dicatat hanya bila
        // permintaan sungguh dilayangkan. Jalur aksi sengaja
        // (tombol Start, ekspor log) memakai mintaIzinRuntime
        // langsung dan tak terhalang bendera ini.
        boolean diberikan = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                diberikan = act.checkSelfPermission(
                        Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED;
            } catch (Exception ignored) {
            }
        }
        boolean sudah = false;
        SharedPreferences sp = null;
        try {
            sp = act.getSharedPreferences(ServerService.PREFS,
                    Context.MODE_PRIVATE);
            sudah = sp.getBoolean(KEY_IZIN_TULIS_DIMINTA, false);
        } catch (Exception ignored) {
        }
        if (!perluMintaIzinTulis(Build.VERSION.SDK_INT, diberikan, sudah)) {
            return false;
        }
        boolean diminta = mintaIzinRuntime(act, reqTulis);
        if (diminta && sp != null) {
            try {
                sp.edit().putBoolean(KEY_IZIN_TULIS_DIMINTA, true).apply();
            } catch (Exception ignored) {
            }
        }
        return diminta;
    }

    static boolean mintaIzinRuntime(Activity act, int reqTulis) {
        // Audit 2968: di API 30+ tak ada izin runtime yang bisa
        // diminta untuk folder kustom; memintanya hanya memicu
        // penolakan semu. Jalur grant-nya layar akses semua
        // file, dibuka siapStart atas aksi pengguna.
        if (butuhKelolaSemuaFile(Build.VERSION.SDK_INT)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                if (act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    act.requestPermissions(izinRuntime(Build.VERSION.SDK_INT), reqTulis);
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    public static boolean siapStart(Activity act, String dataDir, int reqTulis) {
        if (!butuhIzinEksternal(dataDir)) {
            return true;
        }
        if (sudahPunyaAkses(act)) {
            return true;
        }

        // Audit 2968: API 30+ - satu-satunya jalan memberi akses
        // folder kustom adalah layar akses semua file sistem;
        // dibuka dari aksi Start yang disengaja pengguna.
        if (butuhKelolaSemuaFile(Build.VERSION.SDK_INT)) {
            boolean dibuka = bukaPengaturanSemuaFile(act);
            Toast.makeText(act, act.getString(R.string.izin_semua_file_panduan),
                    Toast.LENGTH_LONG).show();
            ServerService.catatLog("[app] Start dibatalkan: folder kustom butuh izin"
                    + " akses semua file (Android 11+) untuk " + dataDir
                    + (dibuka ? "." : " - layar pengaturan gagal dibuka, aktifkan"
                    + " manual lewat Pengaturan HP."));
            return false;
        }

        boolean diminta = mintaIzinRuntime(act, reqTulis);
        if (!diminta) {
            Toast.makeText(act, act.getString(R.string.izin_storage_belum),
                    Toast.LENGTH_LONG).show();
        }
        // Audit 3060: bila dialog izin baru saja
        // ditampilkan (diminta), start DITUNDA menunggu
        // hasil izin dan berjalan sesudahnya - log tak
        // boleh mengklaim "dibatalkan".
        if (diminta) {
            ServerService.catatLog("[app] Start ditunda: menunggu izin "
                    + "penyimpanan untuk " + dataDir + ".");
        } else {
            ServerService.catatLog("[app] Start dibatalkan: izin penyimpanan belum diberikan "
                    + "untuk " + dataDir + ".");
        }
        return false;
    }

    // Audit 2968: layar sistem akses semua file untuk aplikasi
    // ini; fallback ke daftar semua aplikasi bila layar langsung
    // tak tersedia. Hanya dipanggil pada API 30+.
    // Peringatan lint InlinedApi ditekan dengan sengaja: kedua
    // konstanta aksi adalah String yang ter-inline saat
    // kompilasi (tak ada akses field di runtime perangkat lama)
    // dan satu-satunya pemanggil terjaga syarat API 30+.
    @SuppressLint("InlinedApi")
    static boolean bukaPengaturanSemuaFile(Activity act) {
        try {
            Intent langsung = new Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(langsung);
            return true;
        } catch (Exception e) {
            try {
                act.startActivity(new Intent(
                        Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    static boolean penolakanPermanen(boolean rationaleTampil, boolean sudahDiizinkan) {
        return !rationaleTampil && !sudahDiizinkan;
    }

    // Audit 1619: badan onRequestPermissionsResult MainActivity
    // dan SettingsActivity tadinya salinan identik — kini satu
    // di sini. `lanjut` dibaca+ dibersihkan pemanggil di dalam
    // gerbang kode permintaannya sendiri sebelum memanggil ini.
    static void tanganiHasilIzinTulis(Activity act, String[] permissions,
            int[] grantResults, boolean lanjut, Runnable aksiLanjut) {
        boolean diberi = tulisDiizinkan(permissions, grantResults);
        if (!diberi && hasilIzinTerinterupsi(permissions, grantResults)) {
            ServerService.catatLog(
                    "[app] Permintaan izin penyimpanan terinterupsi;"
                            + " bukan penolakan pengguna.");
        } else if (!diberi) {
            tanganiPenolakan(act);
        }
        // Audit 3738: dialog izin sistem bisa terbuka
        // melewati grace PIN - grant sesudahnya dulu tetap
        // menjalankan Start tertunda tanpa cek ulang PIN
        // (onRequestPermissionsResult jalan sebelum re-lock
        // onResume). Cek ulang di sini; bila layar PIN
        // perlu, Start tak jalan dan onResume menampilkan
        // PIN - pengguna menekan Start lagi sesudah buka.
        // Galat cek = fail-closed, cermin Audit 3732.
        boolean perluPin;
        try {
            perluPin = PinGate.perlukanLayarPin(act);
        } catch (Exception e) {
            perluPin = true;
        }
        if (lanjutSesudahIzin(diberi, lanjut, perluPin,
                act.isFinishing(), act.isDestroyed())) {
            aksiLanjut.run();
        } else if (diberi && lanjut && perluPin) {
            ServerService.catatLog(
                    "[app] Start tertunda sesudah izin dibatalkan:"
                            + " PIN perlu dibuka ulang.");
        }
    }

    // Audit 3738: aksi lanjut sesudah grant hanya bila
    // izin diberi, memang ada Start tertunda, layar PIN
    // tak perlu (grace masih hidup / PIN mati), dan
    // activity masih hidup.
    static boolean lanjutSesudahIzin(boolean diberi, boolean lanjut,
            boolean perluPin, boolean finishing, boolean destroyed) {
        return diberi && lanjut && !perluPin
                && !finishing && !destroyed;
    }

    public static void tanganiPenolakan(Activity act) {
        boolean permanen = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                permanen = penolakanPermanen(
                        act.shouldShowRequestPermissionRationale(
                                Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                == PackageManager.PERMISSION_GRANTED);
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(act, act.getString(permanen
                        ? R.string.izin_storage_ditolak_permanen
                        : R.string.izin_storage_ditolak),
                Toast.LENGTH_LONG).show();
        ServerService.catatLog(permanen
                ? "[app] Izin penyimpanan ditolak PERMANEN (dialog tidak akan muncul lagi);"
                        + " satu-satunya jalan lewat Pengaturan HP."
                : "[app] Izin penyimpanan ditolak user.");
    }
}
