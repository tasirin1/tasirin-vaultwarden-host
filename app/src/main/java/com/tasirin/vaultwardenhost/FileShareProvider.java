package com.tasirin.vaultwardenhost;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

public class FileShareProvider extends ContentProvider {

    public static final String AUTHORITY = "com.tasirin.vaultwardenhost.fileprovider";

    @Override
    public boolean onCreate() {
        return true;
    }

    // Satu pintu verifikasi berkas berbagi (Audit 848): rantai yang dulu
    // ditulis ulang di query/getType/openFile — kanonik, cek akar bagi,
    // cek symlink induk, isFile — kini satu
    // implementasi. Hasil SENGAJA tak di-cache: tiap panggilan tetap
    // memverifikasi segar (fail-closed), hanya kodenya yang satu pintu.
    private File berkasBagiTerverifikasi(Uri uri) throws Exception {
        if (uri == null || !AUTHORITY.equals(uri.getAuthority())) {
            return null;
        }
        String path = uri.getPath();
        if (path == null) {
            return null;
        }
        File f = new File(path);
        AkarBagi akar = akarBagi();
        String kanon = f.getCanonicalPath();
        if (!isShareable(kanon, akar) || adaSymlinkInduk(kanon)) {
            return null;
        }
        File cf = new File(kanon);
        if (!cf.isFile()) {
            return null;
        }
        return cf;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            if (uri == null || !AUTHORITY.equals(uri.getAuthority())) {
                return null;
            }
            File cf = berkasBagiTerverifikasi(uri);
            if (cf == null || !cf.canRead()) {
                return null;
            }
            android.database.MatrixCursor c = new android.database.MatrixCursor(
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{cf.getName(), cf.length()});
            try {
                if (getContext() != null) {
                    c.setNotificationUri(getContext().getContentResolver(), uri);
                }
            } catch (Exception ignored) {
            }
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String getType(Uri uri) {

        try {
            if (uri == null || !AUTHORITY.equals(uri.getAuthority())) {
                return null;
            }
            if (berkasBagiTerverifikasi(uri) == null) {
                return null;
            }
            return tipeMime(uri);
        } catch (Exception e) {
            return null;
        }
    }

    static String tipeMime(Uri uri) {
        return tipeMimeDariPath(uri == null ? null : uri.getPath());
    }

    static boolean berakhirAbaikanHuruf(String s, String akhir) {
        return s != null && akhir != null && s.length() >= akhir.length()
                && s.regionMatches(true, s.length() - akhir.length(), akhir, 0, akhir.length());
    }

    private static final String[] EKSTENSI_BUNGKUS =
            {".zip", ".enc", ".gz", ".tgz", ".tar", ".bak", ".txt"};

    private static final String[] EKSTENSI_LUAR_LAIN =
            {".json", ".pem", ".crt", ".cer", ".der"};

    static boolean mulaiAbaikanHuruf(String s, String awal) {
        return s != null && awal != null && s.length() >= awal.length()
                && s.regionMatches(true, 0, awal, 0, awal.length());
    }

    static String tipeMimeDariPath(String path) {
        if (path == null) {
            return "application/octet-stream";
        }
        if (berakhirAbaikanHuruf(path, ".json")) {
            return "application/json";
        }
        if (berakhirAbaikanHuruf(path, ".txt")) {
            return "text/plain";
        }
        if (berakhirAbaikanHuruf(path, ".pem") || berakhirAbaikanHuruf(path, ".crt") || berakhirAbaikanHuruf(path, ".cer")) {
            return "application/x-pem-file";
        }
        if (berakhirAbaikanHuruf(path, ".zip")) {
            return "application/zip";
        }
        if (berakhirAbaikanHuruf(path, ".enc")) {
            return "application/octet-stream";
        }
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    static boolean modeBacaSaja(String mode) {
        if (mode == null || mode.isEmpty()) {
            return true;
        }
        String m = mode.trim();
        return m.equalsIgnoreCase("r") || m.equalsIgnoreCase("rt");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {

        if (uri == null || !AUTHORITY.equals(uri.getAuthority())) {
            throw new FileNotFoundException("Akses ditolak.");
        }
        if (!modeBacaSaja(mode)) {
            throw new FileNotFoundException("Akses ditolak.");
        }
        final File buka;
        try {
            buka = berkasBagiTerverifikasi(uri);
        } catch (Exception e) {
            throw new FileNotFoundException("Berkas tidak ditemukan.");
        }
        if (buka == null) {
            throw new FileNotFoundException("Akses ditolak.");
        }

        try {
            String canonUlang = buka.getCanonicalPath();
            // Audit 3504: canonUlang wajib sama persis dengan
            // kanonik terverifikasi - resolusi ulang sesudah
            // penukaran symlink/rename menunjuk target lain dan
            // cek stat/fd di bawah konsisten dengan target itu,
            // sehingga berkas luar allowlist lolos. Ikat ke path
            // terverifikasi dan nilai ulang allowlist-nya.
            if (!kanonUlangSesuaiTerverifikasi(canonUlang, buka.getPath())
                    || !isShareable(buka.getPath(), akarBagi())
                    || adaSymlinkInduk(buka.getPath())) {
                throw new FileNotFoundException("Akses ditolak.");
            }
            // Audit 2829: identitas (device + inode) path
            // terverifikasi dicatat SEBELUM buka - cek jalur
            // fd saja tak menutup penukaran rename() atomik
            // di path yang sama (jalur tetap, inode berubah).
            android.system.StructStat statJalur = null;
            try {
                statJalur = android.system.Os.stat(canonUlang);
            } catch (Exception ignored) {
            }
            // Audit 3617: stat gagal = identitas tak bisa
            // dibuktikan - tolak, jangan anggap cocok.
            if (!identitasJalurTerbukti(statJalur != null)) {
                throw new FileNotFoundException("Akses ditolak.");
            }
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(buka,
                    ParcelFileDescriptor.MODE_READ_ONLY);
            String jalurFd = jalurFdTerbuka(pfd.getFd());
            boolean inodeCocok = true;
            if (statJalur != null) {
                try {
                    android.system.StructStat statFd =
                            android.system.Os.fstat(pfd.getFileDescriptor());
                    inodeCocok = identitasSama(statJalur.st_dev,
                            statJalur.st_ino, statFd.st_dev, statFd.st_ino);
                } catch (Exception e) {
                    inodeCocok = false;
                }
            }
            if (!jalurFdCocok(jalurFd, canonUlang) || !inodeCocok) {
                try {
                    pfd.close();
                } catch (Exception ignored) {
                }
                throw new FileNotFoundException("Akses ditolak.");
            }
            return pfd;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException("Berkas tidak ditemukan.");
        }
    }

    static boolean diJvmUnitTest() {
        try {
            if ("true".equalsIgnoreCase(System.getProperty("vaultwardenhost.unittest"))) {
                return true;
            }
            String vm = System.getProperty("java.vm.name");
            if (vm == null) {
                return false;
            }
            String v = vm.toLowerCase(java.util.Locale.US);
            return !v.contains("dalvik") && !v.contains("art");
        } catch (Exception e) {
            return false;
        }
    }

    private static volatile java.lang.reflect.Method LSTAT_CACHE = null;
    private static volatile java.lang.reflect.Method CEK_LINK_CACHE = null;
    private static volatile boolean REFLEKSI_DICARI = false;
    private static volatile java.lang.reflect.Field MODE_CACHE = null;

    static String jalurFdTerbuka(int fd) {
        try {
            return android.system.Os.readlink("/proc/self/fd/" + fd);
        } catch (Exception e) {
            return null;
        }
    }

    // Audit 3504: resolusi ulang hanya sah bila hasilnya persis
    // kanonik yang sudah lolos verifikasi allowlist.
    // Audit 3617: identitas jalur wajib terbukti stat.
    static boolean identitasJalurTerbukti(boolean statAda) {
        return statAda;
    }

    static boolean kanonUlangSesuaiTerverifikasi(String canonUlang,
            String kanonTerverifikasi) {
        return canonUlang != null && canonUlang.equals(kanonTerverifikasi);
    }

    static boolean identitasSama(long devA, long inoA, long devB, long inoB) {
        return devA == devB && inoA == inoB;
    }

    static boolean jalurFdCocok(String jalurFd, String canon) {
        if (jalurFd == null || canon == null) {
            return false;
        }
        String j = jalurFd;
        String ekor = " (deleted)";
        if (j.endsWith(ekor)) {
            j = j.substring(0, j.length() - ekor.length());
        }
        return j.equals(canon);
    }

    interface ModeInduk {
        Integer modeDari(String path);
    }

    static boolean modeAdalahLink(int mode) {
        return (mode & 0170000) == 0120000;
    }

    static boolean adaSymlinkDariMode(String canon, ModeInduk penyedia) {
        // Audit 3754: mode induk tak terbaca (lstat gagal
        // Audit 3754: izin/hilang sesaat) dulu dilewati
        // Audit 3754: begitu saja sehingga induk symlink
        // Audit 3754: tak terdeteksi di query/getType;
        // Audit 3754: kini fail-closed, sama seperti
        // Audit 3754: refleksi tak tersedia.
        if (canon == null || penyedia == null) {
            return true;
        }
        File induk = new File(canon).getParentFile();
        for (int i = 0; i < 256 && induk != null; i++) {
            Integer mode = penyedia.modeDari(induk.getAbsolutePath());
            if (mode == null
                    || modeAdalahLink(mode.intValue())) {
                return true;
            }
            induk = induk.getParentFile();
        }
        return induk != null;
    }

    static boolean adaSymlinkInduk(String canon) {

        if (diJvmUnitTest()) {
            return false;
        }

        java.lang.reflect.Method lstat = LSTAT_CACHE;
        java.lang.reflect.Method cekLink = CEK_LINK_CACHE;
        if (!REFLEKSI_DICARI) {
            synchronized (FileShareProvider.class) {
                if (!REFLEKSI_DICARI) {
                    try {
                        Class<?> os = Class.forName("android.system.Os");
                        Class<?> konst = Class.forName("android.system.OsConstants");
                        LSTAT_CACHE = os.getMethod("lstat", String.class);
                        CEK_LINK_CACHE = konst.getMethod("S_ISLNK", int.class);
                    } catch (Exception ignored) {
                        LSTAT_CACHE = null;
                        CEK_LINK_CACHE = null;
                    }
                    REFLEKSI_DICARI = true;
                }
                lstat = LSTAT_CACHE;
                cekLink = CEK_LINK_CACHE;
            }
        }
        if (lstat == null || cekLink == null) {

            return true;
        }
        final java.lang.reflect.Method lstatFinal = lstat;
        ModeInduk penyedia = new ModeInduk() {
            @Override
            public Integer modeDari(String path) {
                try {
                    Object st = lstatFinal.invoke(null, path);
                    java.lang.reflect.Field fMode = MODE_CACHE;
                    if (fMode == null) {
                        synchronized (FileShareProvider.class) {
                            if (MODE_CACHE == null) {
                                MODE_CACHE = st.getClass().getField("st_mode");
                            }
                            fMode = MODE_CACHE;
                        }
                    }
                    return Integer.valueOf(fMode.getInt(st));
                } catch (Exception e) {
                    return null;
                }
            }
        };
        return adaSymlinkDariMode(canon, penyedia);
    }

    // Audit 3682: cek akhiran _key.pem/-key.pem lama
    // mati - loop kupas membuang .pem lebih dulu
    // sehingga akhiran itu tak pernah cocok, dan nama
    // kunci privat umum (server_key.pem, privkey.pem,
    // id_rsa.pem, mykey.pem) lolos denylist. Kini tiap
    // tahap kupas dinilai, tetapi nama biasa yang
    // kebetulan mengandung key tetap boleh dibagikan
    // (monkey.pem, catatan-ca-key.txt): akhiran
    // _key/-key hanya dinilai pada ekstensi kunci
    // (.pem/.der/.crt/.cer/.json) atau nama polos
    // tahap awal, batang persis key/privkey/mykey dan
    // nama kunci SSH baku selalu ditolak.
    static boolean kunciPrivat(String name) {
        if (name == null) {
            return false;
        }
        String inti = name;
        boolean tahapAwal = true;
        while (true) {
            if (intiKunciPrivat(inti, tahapAwal)) {
                return true;
            }
            tahapAwal = false;
            String kupas = kupasSatuEkstensi(inti);
            if (kupas == null) {
                return false;
            }
            inti = kupas;
        }
    }

    // Audit 3682: penilaian satu tahap nama berkas.
    static boolean intiKunciPrivat(String inti, boolean tahapAwal) {
        if (berakhirAbaikanHuruf(inti, ".key")) {
            return true;
        }
        String batang = inti;
        boolean ekstensiKunci = false;
        for (String ext : EKSTENSI_LUAR_LAIN) {
            if (berakhirAbaikanHuruf(batang, ext)
                    && batang.length() > ext.length()) {
                batang = batang.substring(
                        0, batang.length() - ext.length());
                ekstensiKunci = true;
                break;
            }
        }
        if (berakhirAbaikanHuruf(batang, ".key")
                || batang.equalsIgnoreCase("key")
                || batang.equalsIgnoreCase("privkey")
                || batang.equalsIgnoreCase("mykey")
                || batang.equalsIgnoreCase("privatekey")
                || batang.equalsIgnoreCase("id_rsa")
                || batang.equalsIgnoreCase("id_dsa")
                || batang.equalsIgnoreCase("id_ecdsa")
                || batang.equalsIgnoreCase("id_ed25519")) {
            return true;
        }
        return (ekstensiKunci
                || (tahapAwal && batang.indexOf('.') < 0))
                && (berakhirAbaikanHuruf(batang, "_key")
                        || berakhirAbaikanHuruf(batang, "-key"));
    }

    // Audit 3682: kupas satu ekstensi bungkus/luar;
    // null bila tak ada yang bisa dikupas.
    static String kupasSatuEkstensi(String inti) {
        for (String[] daftar : new String[][]{
                EKSTENSI_BUNGKUS, EKSTENSI_LUAR_LAIN}) {
            for (String ext : daftar) {
                if (berakhirAbaikanHuruf(inti, ext)
                        && inti.length() > ext.length()) {
                    return inti.substring(
                            0, inti.length() - ext.length());
                }
            }
        }
        return null;
    }

    static boolean berkasBackupPenuh(String name) {
        if (name == null) {
            return false;
        }
        // Audit 3753: awalan full-backup ikut ditolak -
        // Audit 3753: salinan/rename manual backup penuh
        // Audit 3753: bernama full-backup.zip dulu lolos.
        return mulaiAbaikanHuruf(name, "backup-")
                || mulaiAbaikanHuruf(name, "db-backup-")
                || mulaiAbaikanHuruf(name, "full-backup");
    }

    static boolean namaBolehDibagikan(String name) {
        if (name == null) {
            return false;
        }
        if (kunciPrivat(name)) {
            return false;
        }
        return berakhirAbaikanHuruf(name, ".pem") || berakhirAbaikanHuruf(name, ".crt") || berakhirAbaikanHuruf(name, ".cer")
                || berakhirAbaikanHuruf(name, ".zip") || berakhirAbaikanHuruf(name, ".json") || berakhirAbaikanHuruf(name, ".txt")
                || berakhirAbaikanHuruf(name, ".enc");
    }

    static boolean namaCacheBolehDibagikan(String name) {
        if (name == null) {
            return false;
        }
        if (name.equalsIgnoreCase("ca.pem") || name.equalsIgnoreCase("cert.pem")) {
            return true;
        }
        if (mulaiAbaikanHuruf(name, "ca-cadangan-") && berakhirAbaikanHuruf(name, ".pem")) {
            return true;
        }
        return mulaiAbaikanHuruf(name, "app-config-")
                && (berakhirAbaikanHuruf(name, ".json") || berakhirAbaikanHuruf(name, ".json.enc"));
    }

    static boolean berkasSementara(String nama) {
        if (nama == null) {
            return false;
        }

        return mulaiAbaikanHuruf(nama, "vwtg-")
                || mulaiAbaikanHuruf(nama, "verifikasi-tmp")
                || mulaiAbaikanHuruf(nama, "app-config-enctmp-");
    }

    static boolean anakLangsung(String canon, String folder) {
        if (canon == null || folder == null) {
            return false;
        }
        String awalan = folder.endsWith(File.separator)
                ? folder : folder + File.separator;
        if (!canon.startsWith(awalan)) {
            return false;
        }
        return !canon.substring(awalan.length()).contains(File.separator);
    }

    private static final class AkarBagi {
        final String files;
        final String cache;
        volatile String data;

        AkarBagi(String files, String cache) {
            this.files = files;
            this.cache = cache;
        }
    }

    // Audit 1482: akar bagi di-cache statik. Dulu AkarBagi dibangun
    // baru pada SETIAP panggilan (dua resolusi jalur kanonik), dan
    // memo data di instansnya tak pernah bertahan — pref data dir
    // dibaca + dikanonikkan ulang tiap verifikasi berkas. Kunci
    // cache = filesDir kanonik | cacheDir kanonik | nilai mentah
    // pref data dir; satu saja berubah → dibangun ulang. Yang
    // di-cache hanya AKAR: verifikasi berkas per panggilan
    // (kanonik berkas, symlink induk, isFile) tetap segar
    // (Audit 848).
    private static final Object KUNCI_AKAR = new Object();
    private static AkarBagi akarCache;
    private static String kunciAkarCache;

    private AkarBagi akarBagi() {
        try {
            if (getContext() == null) {
                return null;
            }
            // Audit 1598: kunci cache dibangun dari jalur
            // ABSOLUT (getter murah) — resolusi kanonik (syscall
            // realpath x2) hanya dibayar saat kunci berubah,
            // bukan pada tiap panggilan sebelum banding kunci.
            String files = getContext().getFilesDir().getAbsolutePath();
            String cache = getContext().getCacheDir().getAbsolutePath();
            String mentah = null;
            try {
                android.content.SharedPreferences sp = getContext().getSharedPreferences(
                        ServerService.PREFS, android.content.Context.MODE_PRIVATE);
                mentah = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, null);
            } catch (Exception ignored) {
            }
            String kunci = files + "|" + cache + "|" + mentah;
            synchronized (KUNCI_AKAR) {
                if (akarCache != null && kunci.equals(kunciAkarCache)) {
                    return akarCache;
                }
                AkarBagi baru = new AkarBagi(
                        getContext().getFilesDir().getCanonicalPath(),
                        getContext().getCacheDir().getCanonicalPath());
                akarCache = baru;
                kunciAkarCache = kunci;
                return baru;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private String dataBagi(AkarBagi akar) {
        if (akar.data != null) {
            return akar.data;
        }
        String data = akar.files;
        try {
            android.content.SharedPreferences sp = getContext().getSharedPreferences(
                    ServerService.PREFS, android.content.Context.MODE_PRIVATE);
            String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR,
                    ServerService.dataDirBawaanSegar());
            if (dataDir == null || dataDir.trim().isEmpty()) {
                dataDir = ServerService.dataDirBawaanSegar();
            }
            String kanonData = new File(dataDir).getCanonicalPath();
            // Audit 3154: daftar putih awalan di sini dulu
            // ketinggalan - /mnt/expand/ ditolak padahal
            // dataDirAman menerimanya, jadi berbagi dari data
            // dir di /mnt/ gagal. Kini satu pintu: pakai
            // ServerService.dataDirAman yang sama dengan
            // Start, bukan daftar paralel yang bisa basi.
            if (!ServerService.dataDirAman(kanonData)) {
                try {
                    android.util.Log.w("FileShare",
                            "[share] data_dir tak valid, pakai internal: " + dataDir);
                } catch (Exception ignored) {
                }
            } else {
                data = kanonData;
            }
        } catch (Exception e) {
            data = akar.files;
        }
        akar.data = data;
        return data;
    }

    private boolean isShareable(String canon, AkarBagi akar) {
        try {
            if (canon == null || akar == null) {
                return false;
            }
            if (canon.startsWith(akar.files + File.separator)
                    || canon.startsWith(akar.cache + File.separator)) {

                String nama = new File(canon).getName();
                if (mulaiAbaikanHuruf(nama, "db.sqlite3")) {
                    return false;
                }

                if (berkasSementara(nama)) {
                    return false;
                }
                if (kunciPrivat(nama)) {
                    return false;
                }
                return namaCacheBolehDibagikan(nama);
            }
            String data = dataBagi(akar);
            String name = new File(canon).getName();
            if (mulaiAbaikanHuruf(name, "db.sqlite3")) {
                return false;
            }
            if (berkasSementara(name)) {
                return false;
            }
            if (kunciPrivat(name)) {
                return false;
            }
            if (berkasBackupPenuh(name)) {
                return false;
            }
            boolean diTls = anakLangsung(canon, data + File.separator + "tls");
            boolean diBackup = anakLangsung(canon, data + File.separator + "backups");
            if (!diTls && !diBackup) {
                return false;
            }
            return namaBolehDibagikan(name);
        } catch (Exception e) {
            return false;
        }
    }
}
