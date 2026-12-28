package com.tasirin.vaultwardenhost;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Updater {

    private static final String OFFICIAL_API =
            "https://api.github.com/repos/dani-garcia/vaultwarden/releases/latest";

    private static final String RELEASE_URL =
            "https://github.com/tasirin1/tasirin-vaultwarden-host/releases/download/";
    private static final String RELEASE_LATEST_URL =
            "https://github.com/tasirin1/tasirin-vaultwarden-host/releases/latest/download/";
    private static final String WV_UPDATE_URL =
            RELEASE_LATEST_URL + "web-vault.zip";

    static String binaryAssetUrl(String latest, String abi) {
        String t = latest == null ? "" : latest.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }
        if (!t.isEmpty()) {
            return RELEASE_URL + "v" + t + "/vaultwarden-" + abi;
        }
        return RELEASE_LATEST_URL + "vaultwarden-" + abi;
    }

    static String binaryFallbackUrl() {
        return RELEASE_LATEST_URL + "vaultwarden-" + ServerService.ABI;
    }

    static String urlAwalUnduhBinary(boolean fallbackTercatat, String assetUrl) {
        return fallbackTercatat ? binaryFallbackUrl() : assetUrl;
    }

    static String shimAssetUrl(String latest) {
        String t = latest == null ? "" : latest.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }
        if (!t.isEmpty()) {
            return RELEASE_URL + "v" + t + "/" + KernelCompat.SHIM_ASSET;
        }
        return RELEASE_LATEST_URL + KernelCompat.SHIM_ASSET;
    }

    private static final String RELEASE_LIST_API =
            "https://api.github.com/repos/tasirin1/tasirin-vaultwarden-host/releases?per_page=30";

    // Audit 3452: ujung API GitHub untuk rilis repo ini -
    // kanal kedua hash .sha256 (terpisah dari unduhan
    // artefak di github.com). Dipakai shaRilisViaApi.
    private static final String RELEASE_API_TAG =
            "https://api.github.com/repos/tasirin1/tasirin-vaultwarden-host/releases/tags/";

    // Audit 3452: penanda galat hash kanal-kedua tak
    // cocok - dipakai unduhKeTmp untuk gagal-cepat
    // (tanpa unduh ulang 3x) dan buangParsialRusak
    // untuk membuang tmp (pesan memuat "tidak cocok").
    static final String HASH_API_TAK_COCOK =
            "Hash .sha256 via GitHub API tidak cocok";

    // Audit 3480: sentinel hasil shaRilis* bila kanal
    // kedua TERBUKTI beda (bukan tak terjangkau) -
    // pemanggil verifikasi ulang wajib menolak/mengunduh
    // ulang, bukan mencatat pin sementara seperti
    // offline. Bukan hex sah sehingga tak pernah cocok
    // expectedHexEquals secara tak sengaja.
    static final String SHA_MISMATCH_KANAL = "\0mismatch-kanal";

    // Audit 3704: sentinel kanal kedua dilewati karena
    // URL API aset di JSON tak cocok pola owner/repo yang
    // dipin (repo mungkin di-rename) - dibedakan dari tak
    // terjangkau supaya matinya kanal kedua tak diam-diam.
    static final String SHA_KANAL_POLA_TAK_COCOK =
            "\0kanal-pola-tak-cocok";

    static boolean pesanMismatchKanal(String pesan) {
        return pesan != null && pesan.contains(HASH_API_TAK_COCOK);
    }

    static String normalisasiPinVersi(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }
        if (t.isEmpty()
                || !POLA_PIN_VERSI.matcher(t).matches()) {
            return null;
        }

        int plus = t.indexOf("+");
        return plus < 0 ? t : t.substring(0, plus);
    }

    static String saranStabilPrerelease(String diminta) {
        String t = normalisasiPinVersi(diminta);
        if (t == null) {
            return "";
        }
        int dash = t.indexOf('-');
        if (dash <= 0) {
            return "";
        }
        return "; rilis repo ini stabil - coba v" + t.substring(0, dash);
    }

    static String kuncianBinary(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            return normalisasiPinVersi(TgBackup.amanString(sp,
                    ServerService.KEY_BIN_PILIH, ""));
        } catch (Exception e) {
            return null;
        }
    }

    static String kuncianWebVault(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            return normalisasiPinVersi(TgBackup.amanString(sp,
                    ServerService.KEY_WV_PILIH, ""));
        } catch (Exception e) {
            return null;
        }
    }

    static boolean adaKuncianBinary(Context ctx) {
        String k = kuncianBinary(ctx);
        return k != null && !k.isEmpty();
    }

    static boolean adaKuncianWebVault(Context ctx) {
        String k = kuncianWebVault(ctx);
        return k != null && !k.isEmpty();
    }

    // Audit 3659: fallback ke URL latest hanya untuk
    // jalur otomatis tanpa pilihan - dulu hanya pin yang
    // melarangnya, jadi pilihan versi eksplisit pemilik
    // yang asetnya 404 tanpa pin beralih diam-diam ke
    // latest dan memasang versi lain dari yang diminta.
    static boolean bolehFallbackLatest(boolean eksplisit,
            boolean terkunci) {
        return !eksplisit && !terkunci;
    }

    static String pilihTarget(String kuncian, String latest) {
        if (kuncian != null && !kuncian.isEmpty()) {
            return kuncian;
        }
        return latest;
    }

    public static String versiTargetBinary(Context ctx) {
        String pin = kuncianBinary(ctx);
        if (pin != null && !pin.isEmpty()) {
            // Audit 3058: lantai #2788 juga berlaku di
            // jalur Start/unduh - pin di bawah lantai
            // diabaikan dan dicatat, bukan dipasang
            // diam-diam.
            if (pinBinaryDitolak(pin)) {
                ServerService.catatLog("[updater] Pin binary v" + pin
                        + " di bawah lantai aman v" + VERSI_MINIMUM_BINARY
                        + " - pin diabaikan, memakai versi terbaru.");
                return latestVersion(ctx);
            }
            return pin;
        }
        return pilihTarget(pin, latestVersion(ctx));
    }

    public static String versiTargetWebVault(Context ctx) {
        String pin = kuncianWebVault(ctx);
        if (pin != null && !pin.isEmpty()) {
            // Audit 3189: cerminkan versiTargetBinary -
            // pin di bawah lantai diabaikan dan dicatat,
            // bukan diteruskan sampai updateWebVaultVersi
            // melempar tiap cek berkala selamanya (pin basi
            // dari sebelum #3150 tak pernah dibersihkan
            // migrasi apa pun).
            if (pinWebVaultDitolak(pin)) {
                ServerService.catatLog("[updater] Pin web-vault v" + pin
                        + " di bawah lantai aman v" + VERSI_MINIMUM_BINARY
                        + " - pin diabaikan, memakai versi terbaru.");
                return latestVersion(ctx);
            }
            return pin;
        }
        return pilihTarget(pin, latestVersion(ctx));
    }

    public static boolean simpanKuncianBinary(Context ctx, String versi) {
        // Audit 3058: pin di bawah lantai ditolak sejak
        // disimpan, bukan hanya saat update eksplisit.
        if (pinBinaryDitolak(normalisasiPinVersi(versi))) {
            return false;
        }
        return simpanKuncian(ctx, ServerService.KEY_BIN_PILIH, versi);
    }

    public static boolean simpanKuncianWebVault(Context ctx, String versi) {
        // Audit 3150: pin di bawah lantai ditolak sejak
        // disimpan, seperti simpanKuncianBinary (Audit 3058)
        // - dulu pin web-vault basi lolos dan hanya ditolak
        // saat dipasang.
        if (pinWebVaultDitolak(normalisasiPinVersi(versi))) {
            return false;
        }
        return simpanKuncian(ctx, ServerService.KEY_WV_PILIH, versi);
    }

    static boolean simpanKuncian(Context ctx, String kunci, String versi) {
        String t = versi == null ? "" : versi.trim();
        if (t.equalsIgnoreCase("terbaru") || t.equalsIgnoreCase("latest")) {
            t = "";
        }
        String normal = t.isEmpty() ? "" : normalisasiPinVersi(t);
        if (normal == null) {
            return false;
        }
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(kunci, normal).apply();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static java.util.List<String> parseDaftarTag(String body, int maks) {
        return pindaiTag(body, maks);
    }

    private static java.util.List<String> pindaiTag(String body, int maks) {
        java.util.List<String> keluar = new java.util.ArrayList<>();
        if (body == null || maks <= 0) {
            return keluar;
        }
        String kunci = "\"tag_name\"";
        int n = body.length();
        boolean dalamString = false;
        boolean escape = false;
        for (int i = 0; i < n && keluar.size() < maks; i++) {
            char c = body.charAt(i);
            if (dalamString) {
                if (escape) {
                    escape = false;
                } else if (c == '\\') {
                    escape = true;
                } else if (c == '"') {
                    dalamString = false;
                }
                continue;
            }
            if (c != '"') {
                continue;
            }
            if (!body.startsWith(kunci, i)) {
                dalamString = true;
                continue;
            }
            int j = i + kunci.length();
            while (j < n && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= n || body.charAt(j) != ':') {
                dalamString = true;
                continue;
            }
            j++;
            while (j < n && Character.isWhitespace(body.charAt(j))) {
                j++;
            }
            if (j >= n || body.charAt(j) != '"') {
                dalamString = true;
                continue;
            }
            StringBuilder tag = new StringBuilder();
            j++;
            boolean esc = false;
            while (j < n) {
                char d = body.charAt(j);
                if (esc) {
                    tag.append(d);
                    esc = false;
                } else if (d == '\\') {
                    esc = true;
                } else if (d == '"') {
                    break;
                } else {
                    tag.append(d);
                }
                j++;
            }
            i = j;
            if (tag.length() > 0) {
                keluar.add(tag.toString());
            }
        }
        return keluar;
    }

    // Audit 796: null berarti GAGAL DIMUAT (jaringan/non-200/badan tak
    // terbaca) — pemanggil wajib bisa membedakannya dari daftar yang sah,
    // agar kegagalan tidak tampil sebagai "hanya ada versi terbaru".
    public static java.util.List<String> daftarVersiTersedia(Context ctx, int maks) {
        java.util.List<String> keluar = new java.util.ArrayList<>();
        if (maks <= 0) {
            return keluar;
        }
        HttpURLConnection c = null;
        try {
            c = open(ctx, RELEASE_LIST_API, 10000, 15000);
            if (c.getResponseCode() != 200) {
                return null;
            }
            String body;
            try (InputStream is = c.getInputStream()) {
                body = TgBackup.bacaResponsBatas(is);
            }
            for (String tag : parseDaftarTag(body, maks * 2)) {
                String v = normVersion(tag);
                if (v != null && !v.isEmpty() && !keluar.contains(v)) {
                    keluar.add(v);
                }
                if (keluar.size() >= maks) {
                    break;
                }
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
        return keluar.isEmpty() ? null : keluar;
    }

    // Audit 2792: waktu terbit (published_at, ms
    // epoch) rilis berversi tertentu dari badan JSON
    // daftar rilis GitHub; -1 bila tak ketemu/tak
    // terurai. published_at yang dipakai = yang
    // pertama sesudah tag_name versi itu dan sebelum
    // tag_name berikutnya (objek rilis yang sama).
    static long parseTerbitMs(String body, String versi) {
        if (body == null || versi == null || versi.isEmpty()) {
            return -1;
        }
        String[] polaTag = {"\"tag_name\": \"" + versi + "\"",
                "\"tag_name\": \"v" + versi + "\"",
                "\"tag_name\":\"" + versi + "\"",
                "\"tag_name\":\"v" + versi + "\""};
        int awal = -1;
        for (String p : polaTag) {
            awal = body.indexOf(p);
            if (awal >= 0) {
                break;
            }
        }
        if (awal < 0) {
            return -1;
        }
        int tagBerikut = body.indexOf("\"tag_name\"", awal + 10);
        int batas = tagBerikut >= 0 ? tagBerikut : body.length();
        // Audit 3610: published_at wajib sebelum field body
        // objek yang sama - teks badan rilis tak bisa
        // menyamar jadi waktu terbit.
        int ipBody = body.indexOf("\"body\"", awal);
        if (ipBody >= 0 && ipBody < batas) {
            batas = ipBody;
        }
        int ip = body.indexOf("\"published_at\"", awal);
        if (ip < 0 || ip > batas) {
            return -1;
        }
        int titikDua = body.indexOf(':', ip);
        if (titikDua < 0) {
            return -1;
        }
        int q1 = body.indexOf('"', titikDua);
        int q2 = q1 < 0 ? -1 : body.indexOf('"', q1 + 1);
        if (q1 < 0 || q2 < 0) {
            return -1;
        }
        return parseIsoUtcMs(body.substring(q1 + 1, q2));
    }

    // Audit 2792: urai stempel ISO-8601 UTC GitHub
    // (yyyy-MM-ddTHH:mm:ssZ) ke ms epoch; -1 bila
    // formatnya tak dikenal.
    static long parseIsoUtcMs(String iso) {
        if (iso == null) {
            return -1;
        }
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            f.setLenient(false);
            java.util.Date d = f.parse(iso.trim());
            return d == null ? -1 : d.getTime();
        } catch (Exception e) {
            return -1;
        }
    }

    // Audit 3701: cache waktu terbit per versi - dulu
    // tanpa cache, binary + web-vault target sama
    // memanggil API sampai 6x per siklus (daftar + tag-v
    // + tag polos per komponen) dan menghabiskan kuota
    // 60/jam/IP bersama. Waktu terbit rilis tak pernah
    // berubah, jadi hasil terbaca di-cache seumur proses;
    // kegagalan (-1) hanya 15 menit agar pemulihan
    // jaringan/terbitnya rilis tak tertunda lama.
    private static final java.util.Map<String, long[]>
            CACHE_TERBIT_RILIS =
            new java.util.concurrent.ConcurrentHashMap<>();

    static final long CACHE_TERBIT_GAGAL_MS = 15L * 60L * 1000L;

    static boolean cacheTerbitMasihSegar(long terbitMs,
            long diambilElapsed, long kiniElapsed) {
        if (terbitMs >= 0) {
            return true;
        }
        return diambilElapsed > 0
                && kiniElapsed >= diambilElapsed
                && kiniElapsed - diambilElapsed
                        < CACHE_TERBIT_GAGAL_MS;
    }

    // Audit 2792: waktu terbit rilis binary di repo
    // rilis aplikasi ini; -1 bila tak terbaca.
    static long rilisTerbitMs(Context ctx, String versi) {
        if (versi != null && !versi.isEmpty()) {
            long[] tercatat = CACHE_TERBIT_RILIS.get(versi);
            if (tercatat != null && cacheTerbitMasihSegar(
                    tercatat[0], tercatat[1],
                    SystemClock.elapsedRealtime())) {
                return tercatat[0];
            }
        }
        long hasil = rilisTerbitMsTanpaCache(ctx, versi);
        if (versi != null && !versi.isEmpty()) {
            CACHE_TERBIT_RILIS.put(versi, new long[] {hasil,
                    SystemClock.elapsedRealtime()});
        }
        return hasil;
    }

    private static long rilisTerbitMsTanpaCache(
            Context ctx, String versi) {
        long dariDaftar = terbitMsDariUrl(ctx, RELEASE_LIST_API, versi);
        if (dariDaftar >= 0 || versi == null || versi.isEmpty()) {
            return dariDaftar;
        }
        // Audit 3610: target di luar 30 rilis pertama tetap
        // dinilai soak-nya lewat endpoint tag langsung.
        long dariTag = terbitMsDariUrl(ctx,
                RELEASE_API_TAG + "v" + versi, versi);
        if (dariTag >= 0) {
            return dariTag;
        }
        return terbitMsDariUrl(ctx, RELEASE_API_TAG + versi, versi);
    }

    private static long terbitMsDariUrl(Context ctx, String url,
            String versi) {
        HttpURLConnection c = null;
        try {
            c = open(ctx, url, 10000, 15000);
            if (c.getResponseCode() != 200) {
                return -1;
            }
            String body;
            try (InputStream is = c.getInputStream()) {
                body = TgBackup.bacaResponsBatas(is);
            }
            return parseTerbitMs(body, versi);
        } catch (Exception ignored) {
            return -1;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static final long MIN_FREE_FOR_WEBVAULT = 150L * 1024 * 1024;

    // Audit 3412: batas ruang kosong binary (perilaku Audit 3377) —
    // dulu literal 50L * 1024 * 1024 di dalam gerbang; kini konstanta
    // bernama sejajar MIN_FREE_FOR_WEBVAULT.
    private static final long MIN_FREE_FOR_BINARY = 50L * 1024 * 1024;

    // Audit 3412: predikat murni batas ruang kosong (perilaku
    // Audit 3377) — 0 byte terukur ditolak, -1 (gagal ukur, StatFs
    // gagal) lolos ke log Audit 2855; batas sebagai parameter agar
    // kembaran web-vault (150 MB) memakai predikat yang sama.
    static boolean ruangKosongCukup(long bebas, long batasMinimum) {
        return bebas < 0 || bebas >= batasMinimum;
    }

    // Audit 3523: gerbang ruang awal (50/150 MB) lebih kecil
    // dari batas unduhan yang diizinkan (binary 128 MB,
    // web-vault 150 MB + ekstrak), dan shim tak punya gerbang
    // sama sekali - aset membesar menghabiskan disk di tengah
    // unduh. Kebutuhan nyata kini dinilai dari Content-Length
    // sebelum badan ditulis: bebas tak terukur (-1) atau
    // ukuran tak diketahui lolos ke gerbang awal, sisanya
    // wajib muat persis.
    static boolean ruangUnduhCukup(long bebas, long kebutuhan) {
        return bebas < 0 || kebutuhan <= 0 || bebas >= kebutuhan;
    }

    // Audit 3642: reservasi ruang antar unduhan bersamaan -
    // binary dan web-vault memegang kunci berbeda, jadi
    // keduanya bisa lolos gerbang ruang sendiri-sendiri
    // lalu bersama melebihi ruang bebas (ENOSPC di
    // tengah). Tiap unduhan yang lolos gerbang mencatat
    // kebutuhan tambahannya di sini; gerbang berikut
    // menilai kebutuhan sendiri DITAMBAH sisa reservasi
    // unduhan lain. Sisa menyusut mengikuti pertumbuhan
    // berkas tmp pemiliknya, jadi byte yang sudah
    // tertulis (sudah mengurangi ruang bebas terukur)
    // tak dihitung dua kali.
    private static final java.util.Map<String, long[]>
            RESERVASI_RUANG_UNDUH =
            new java.util.concurrent.ConcurrentHashMap<>();

    static long sisaReservasiUnduh(long kebutuhanAwal,
            long ukuranAwal, long ukuranKini) {
        long tertulis = Math.max(0L, ukuranKini - ukuranAwal);
        return Math.max(0L, kebutuhanAwal - tertulis);
    }

    static boolean ruangUnduhCukupDenganReservasi(long bebas,
            long kebutuhan, long reservasiLain) {
        if (bebas < 0) {
            return true;
        }
        long total = Math.max(0L, kebutuhan)
                + Math.max(0L, reservasiLain);
        return bebas >= total;
    }

    static boolean cobaReservasiRuangUnduh(File tmp, long bebas,
            long kebutuhan) {
        String kunci = tmp.getAbsolutePath();
        synchronized (RESERVASI_RUANG_UNDUH) {
            long lain = 0;
            for (java.util.Map.Entry<String, long[]> e
                    : RESERVASI_RUANG_UNDUH.entrySet()) {
                if (!e.getKey().equals(kunci)) {
                    long[] r = e.getValue();
                    lain += sisaReservasiUnduh(r[0], r[1],
                            new File(e.getKey()).length());
                }
            }
            if (!ruangUnduhCukupDenganReservasi(bebas,
                    kebutuhan, lain)) {
                return false;
            }
            RESERVASI_RUANG_UNDUH.put(kunci, new long[] {
                    Math.max(0L, kebutuhan),
                    tmp.isFile() ? tmp.length() : 0L});
            return true;
        }
    }

    static void lepasReservasiRuangUnduh(File tmp) {
        RESERVASI_RUANG_UNDUH.remove(tmp.getAbsolutePath());
    }

    // Audit 3523: Content-Length dibaca dari header mentah -
    // getContentLengthLong() baru ada API 24 sedangkan
    // minSdk 21. Tak ada / tak terbaca / negatif = -1 (tak
    // diketahui), cermin getContentLengthLong().
    static long uraiContentLength(String header) {
        if (header == null) {
            return -1;
        }
        try {
            long nilai = Long.parseLong(header.trim());
            return nilai < 0 ? -1 : nilai;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // Audit 3523: kebutuhan byte tambahan dari respons unduh -
    // 206 hanya sisa sesudah resume, 200 seluruh isi.
    // Audit 3697: 200 memotong tmp lama, jadi kebutuhan
    // tambahan tak pernah negatif - negatif dulu ditafsir
    // varian 4-argumen sebagai ukuran tak diketahui lalu
    // dinilai terhadap sisa batas maksimum label (CL 10 MB
    // + resume 60 MB dinilai butuh 68 MB). Satu-satunya
    // nilai negatif kini -1 = Content-Length tak diketahui.
    static long kebutuhanUnduh(int kode, long contentLength, long resumeFrom) {
        if (contentLength < 0) {
            return -1;
        }
        return kode == 206 ? contentLength
                : Math.max(0L, contentLength
                        - Math.max(0L, resumeFrom));
    }

    // Audit 3571: Content-Length absen (chunked) dulu
    // membuat kebutuhan -1 dan gerbang ruang lolos,
    // padahal unduhan boleh tumbuh sampai batas label
    // (binary 128 MB/web-vault 150 MB) jauh di atas
    // gerbang awal. Ukuran tak diketahui kini dinilai
    // terhadap sisa batas maksimum label itu -
    // fail-closed bila ruang bebas di bawahnya.
    static long kebutuhanUnduh(int kode, long contentLength,
            long resumeFrom, long batasMaksimum) {
        // Audit 3697: hanya Content-Length tak diketahui
        // yang jatuh ke penilaian batas maksimum.
        if (contentLength >= 0) {
            return kebutuhanUnduh(kode, contentLength, resumeFrom);
        }
        if (batasMaksimum <= 0) {
            return -1;
        }
        return Math.max(0L, batasMaksimum - Math.max(0L, resumeFrom));
    }

    // Audit 3571: cermin ekstrak - total entri zip tak
    // diketahui (-1) dinilai terhadap batas unzip
    // maksimum, bukan lolos sampai disk penuh di tengah
    // ekstrak.
    static long kebutuhanEkstrakWv(long totalEkstrak,
            long jumlahEntri) {
        if (totalEkstrak < 0) {
            return Util.BATAS_UNZIP_WEBVAULT;
        }
        // Audit 3719: overhead blok/inode per entri ikut
        // dihitung - ribuan berkas kecil memakan jauh di
        // atas jumlah ukuran isinya di disk.
        long overhead = Math.min(Math.max(0L, jumlahEntri),
                100000L) * 4096L;
        return totalEkstrak + overhead;
    }

    // Audit 3719: direktori pusat zip bisa berbohong -
    // deklarasi kecil tapi aliran dekompresi besar.
    // Aliran yang ditulis wajib tak melebihi deklarasi
    // (zip jujur: persis sama; kelonggaran kecil untuk
    // entri duplikat/terlewat sebagian).
    static boolean ekstrakMelebihiDeklarasi(long totalDitulis,
            long totalDeklarasi) {
        return totalDeklarasi >= 0
                && totalDitulis > totalDeklarasi + 64L * 1024L;
    }

    // Audit 3453: teks log ruang tak terukur - SATU
    // konstanta untuk ketiga gerbang (binary, unduh
    // web-vault, ekstrak web-vault) supaya regresi yang
    // mengubah / menghapus teks di satu gerbang ketahuan
    // tes (dulu teks yang sama disalin mentah di tiga
    // tempat).
    static final String PESAN_RUANG_TAK_TERUKUR =
            "[app] Cek ruang storage dilewati:"
                    + " sisa ruang tak bisa diukur (StatFs gagal).";

    // Audit 3453: seam pencatat ruang-tak-terukur (cermin
    // seam kiniMs Audit 3435) - menerima nilai bebas apa
    // adanya; hanya free < 0 yang dicatat + mengembalikan
    // true, sisanya false tanpa log. Ketiga gerbang di
    // bawah memakai seam ini, jadi tes mengunci EMISI
    // lognya (bukan hanya predikat ruangKosongCukup yang
    // memang sengaja meloloskan -1, Audit 3412). Nilai
    // balik dipakai tes untuk membuktikan log naik
    // (logVersion) tepat saat free < 0.
    static boolean catatRuangTakTerukur(long free) {
        if (free >= 0) {
            return false;
        }
        ServerService.catatLog(PESAN_RUANG_TAK_TERUKUR);
        return true;
    }

    // Audit 3413: predikat murni keputusan "sudah terbaru" (perilaku
    // Audit 3376) — versi di disk tak terbaca (versiWvTakTerbaca)
    // membuat penanda KEY_WV_FROM tak boleh dipercaya; kedua gerbang
    // di bawah (cocok-persis dan anti-downgrade) memakai predikat
    // yang sama agar regresi yang menghapus !versiWvTakTerbaca dari
    // salah satunya ketahuan tes. Sengaja 4 parameter, bukan 6
    // seperti saran mentah issue: !eksplisit dan !adaKuncianWebVault
    // hanya milik gerbang anti-downgrade — melipatnya ke predikat
    // bersama akan mengubah gerbang cocok-persis (panggilan
    // eksplisit kehilangan jalur "sudah terbaru"). Cek null pada
    // installed murni defensif: di situs pemanggil installed tak
    // pernah null (amanString mengembalikan bawaan "" bila null).
    static boolean wvBolehAnggapTerbaru(boolean wvExists, String installed,
            String latest, boolean versiWvTakTerbaca) {
        return wvExists && latest != null && installed != null
                && !installed.isEmpty() && !versiWvTakTerbaca;
    }

    private static final String KEY_WV_FROM = "wv_from_version";

    static final String KEY_WV_SHA = "wv_sha";

    // Audit 3488: sidik payload web-vault terpasang
    // (index.html + vw-version.json) dicatat saat pasang -
    // KEY_WV_SHA adalah SHA zip unduhan, tak pernah bisa
    // membuktikan isi folder yang kini disajikan.
    static final String KEY_WV_PAYLOAD_SHA = "wv_payload_sha";

    static final String KEY_WV_SIDIK_GAGAL_AT = "wv_sidik_gagal_at";

    static final long JEDA_SIDIK_WV_GAGAL_MS = 6L * 3600L * 1000L;

    static boolean sidikWvGagalDalamJeda(long gagalAt, long kini) {
        if (gagalAt <= 0) {
            return false;
        }
        if (kini < gagalAt) {
            return gagalAt - kini <= JEDA_SIDIK_WV_GAGAL_MS;
        }
        return kini - gagalAt < JEDA_SIDIK_WV_GAGAL_MS;
    }

    static boolean sidikWvDalamJeda(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            return sidikWvGagalDalamJeda(TgBackup.amanLong(
                    sp, KEY_WV_SIDIK_GAGAL_AT, 0),
                    System.currentTimeMillis());
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 3568: keputusan integritas payload - sidik
    // tercatat kosong pada payload yang ADA berarti garis
    // dasar belum pernah diverifikasi (instalasi lama):
    // isinya tak boleh diberkati apa adanya, wajib unduh
    // ulang terverifikasi SHA rilis sekali, sesudah itu
    // sidik tercatat. Sidik kini tak terbaca/beda juga
    // berubah. Pemanggil hanya menilai payload yang ada.
    static boolean payloadWvBerubah(String sidikTercatat,
            String sidikKini) {
        if (sidikTercatat == null || sidikTercatat.isEmpty()) {
            return true;
        }
        return sidikKini == null || sidikKini.isEmpty()
                || !expectedHexEquals(sidikTercatat, sidikKini);
    }

    // Audit 3568: sidik SELURUH pohon payload - nama
    // relatif + ukuran + isi tiap berkas, urut nama agar
    // deterministik. Dulu hanya index.html +
    // vw-version.json, jadi mengubah aset JS/CSS yang
    // benar-benar menjalankan vault tak mengubah sidik.
    // Tautan simbol di mana pun, berkas penentu hilang,
    // pohon membengkak tak wajar, atau galat baca = null
    // (diperlakukan berubah oleh payloadWvBerubah).
    // Audit 3641: batas pohon sidik payload - berkas,
    // direktori, ukuran per berkas, dan total byte.
    // Direktori kosong dulu tak ber-batas, jadi ratusan
    // ribu folder kosong membuat tiap cek payload
    // berjalan lama mengalahkan anti-gantung 3609.
    static final int BATAS_SIDIK_BERKAS = 20000;

    static final int BATAS_SIDIK_DIR = 20000;

    // Audit 3648: batas per berkas sidik wajib selaras
    // batas unzip pemasang (total 300 MB, entri 20.000) -
    // cap 64 MB lama membuat payload sah beraset tunggal
    // >64 MB tak pernah tersidik, garis dasar lama
    // tertinggal, dan tiap cek memvonis berubah lalu
    // mengunduh ulang selamanya. Total pohon tetap
    // dibatasi 300 MB yang sama, jadi hash tak membengkak.
    static boolean sidikMelebihiBatas(int jumlahBerkas,
            int jumlahDir, long ukuranBerkas, long totalByte) {
        return jumlahBerkas > BATAS_SIDIK_BERKAS
                || jumlahDir > BATAS_SIDIK_DIR
                || ukuranBerkas > Util.BATAS_UNZIP_WEBVAULT
                || totalByte > Util.BATAS_UNZIP_WEBVAULT;
    }

    static String sidikPayloadWv(File targetDir) {
        try {
            if (targetDir == null || !targetDir.isDirectory()
                    || tautanSimbol(targetDir)) {
                return null;
            }
            java.util.List<File> berkas = new java.util.ArrayList<>();
            // Audit 3699: direktori (termasuk kosong) ikut
            // disidik - dulu hanya berkas, jadi folder
            // kosong ditanam/dihapus tak mengubah sidik
            // walau komentar menyebut seluruh pohon.
            java.util.List<File> direktori = new java.util.ArrayList<>();
            java.util.List<File> antre = new java.util.ArrayList<>();
            antre.add(targetDir);
            long totalByte = 0;
            int jumlahDir = 0;
            while (!antre.isEmpty()) {
                File dir = antre.remove(antre.size() - 1);
                File[] isi = dir.listFiles();
                if (isi == null
                        || isi.length > BATAS_SIDIK_BERKAS
                                + BATAS_SIDIK_DIR) {
                    return null;
                }
                for (File f : isi) {
                    if (tautanSimbol(f)) {
                        return null;
                    }
                    if (f.isDirectory()) {
                        direktori.add(f);
                        jumlahDir++;
                        // Audit 3641: direktori kosong ikut
                        // dibatasi seperti berkas.
                        if (sidikMelebihiBatas(berkas.size(),
                                jumlahDir, 0, totalByte)) {
                            return null;
                        }
                        antre.add(f);
                    } else if (f.isFile()) {
                        berkas.add(f);
                        totalByte += f.length();
                        // Audit 3609: batas sidik selaras batas
                        // unzip (300 MB total) + per berkas -
                        // payload tanaman raksasa tak membuat
                        // tiap cek menggantung meng-hash.
                        if (sidikMelebihiBatas(berkas.size(),
                                jumlahDir, f.length(), totalByte)) {
                            return null;
                        }
                    } else {
                        return null;
                    }
                }
            }
            String basis = targetDir.getAbsolutePath()
                    + File.separator;
            java.util.Collections.sort(direktori,
                    (a, b) -> a.getAbsolutePath()
                            .compareTo(b.getAbsolutePath()));
            java.util.Collections.sort(berkas,
                    (a, b) -> a.getAbsolutePath()
                            .compareTo(b.getAbsolutePath()));
            boolean adaIndex = false;
            boolean adaVersi = false;
            java.security.MessageDigest md = Util.mdSha256();
            // Audit 3699: nama relatif tiap direktori masuk
            // sidik dengan penanda jenis, terpisah dari
            // berkas bernama sama.
            for (File d : direktori) {
                md.update((byte) 'D');
                md.update(d.getAbsolutePath()
                        .substring(basis.length())
                        .replace(File.separatorChar, '/')
                        .getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            byte[] buf = new byte[64 * 1024];
            for (File f : berkas) {
                String relatif = f.getAbsolutePath()
                        .substring(basis.length())
                        .replace(File.separatorChar, '/');
                if ("index.html".equals(relatif)) {
                    adaIndex = true;
                } else if ("vw-version.json".equals(relatif)) {
                    adaVersi = true;
                }
                md.update((byte) 'F');
                md.update(relatif.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                md.update(Long.toString(f.length())
                        .getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                // Audit 3699: izin berkas (baca/tulis/
                // eksekusi pemilik) ikut disidik.
                md.update((byte) (f.canRead() ? 'r' : '-'));
                md.update((byte) (f.canWrite() ? 'w' : '-'));
                md.update((byte) (f.canExecute() ? 'x' : '-'));
                md.update((byte) 0);
                try (java.io.InputStream in =
                        new java.io.FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        md.update(buf, 0, n);
                    }
                }
                md.update((byte) 0);
            }
            if (!adaIndex || !adaVersi) {
                return null;
            }
            return toHex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    // Audit 3649: folder data yang dinilai vonis sidik
    // wajib folder yang sama dengan yang dipakai
    // pemasang - pref data_dir mentah yang tak aman
    // (mis. hasil impor config lama) dulu dinilai apa
    // adanya, sedangkan pemasang menolaknya dan jatuh
    // ke bawaan, jadi vonis bisa menilai folder lain
    // dari yang dipasang/dilayani. Satu pintu validasi
    // untuk vonis dan pemasang.
    static String dataDirWvTervalidasi(String dataDir) {
        if (dataDir == null || dataDir.trim().isEmpty()
                || !ServerService.dataDirAman(dataDir)
                || !ServerService.dataDirKanonisAman(dataDir)) {
            return ServerService.dataDirBawaanSegar();
        }
        return dataDir.trim();
    }

    // Audit 3568: vonis integritas payload terpasang
    // untuk jalur otomatis - folder data dulu, lalu
    // salinan internal (prioritas webVaultReady). Tak ada
    // payload di mana pun = false (gerbang terpasang lain
    // yang menangani), ada payload = payloadWvBerubah.
    static boolean payloadWvTerpasangBerubah(Context ctx,
            String dataDir) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            String tercatat = TgBackup.amanString(
                    sp, KEY_WV_PAYLOAD_SHA, "");
            File[] calon = new File[] {
                    new File(dataDirWvTervalidasi(dataDir),
                            "web-vault"),
                    new File(ctx.getFilesDir(), "web-vault")};
            for (File folder : calon) {
                if (folder != null && wvPayloadBukanTautan(folder)) {
                    if ((tercatat == null || tercatat.isEmpty())
                            && sidikWvGagalDalamJeda(TgBackup.amanLong(
                                    sp, KEY_WV_SIDIK_GAGAL_AT, 0),
                                    System.currentTimeMillis())) {
                        return false;
                    }
                    return payloadWvBerubah(tercatat,
                            sidikPayloadWv(folder));
                }
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    static final String KEY_WV_FALLBACK_FOR = "wv_fallback_for";

    static final String KEY_BIN_FALLBACK_FOR = "bin_fallback_for";

    static final String KEY_BIN_FALLBACK_AT = "bin_fallback_at";

    static final String KEY_BIN_MISLABEL_FOR = "bin_mislabel_for";

    static final String KEY_WV_MISLABEL_FOR = "wv_mislabel_for";

    // Audit 3644: catatan aset mislabel non-fallback
    // "target|nyata|sha" - tag vX berisi versi nyata vY
    // di bawah target. Tanpa catatan, penolakan
    // downgrade mengunduh penuh lagi tiap siklus dan
    // aset yang sama dengan terpasang dipasang ulang
    // selamanya. Siklus berikut hanya mem-probe SHA
    // aset: SHA sama = tertunda tanpa unduh, SHA
    // berubah (aset diperbaiki) = coba lagi.
    static String catatanMislabel(String target, String nyata,
            String sha) {
        if (target == null || target.isEmpty()
                || nyata == null || nyata.isEmpty()) {
            return "";
        }
        return target + "|" + nyata + "|"
                + (sha == null ? "" : sha);
    }

    static boolean catatanMislabelCocok(String catatan,
            String target, String terpasang) {
        if (catatan == null) {
            return false;
        }
        int p1 = catatan.indexOf('|');
        if (p1 < 0) {
            return false;
        }
        int p2 = catatan.indexOf('|', p1 + 1);
        String nyata = p2 < 0 ? catatan.substring(p1 + 1)
                : catatan.substring(p1 + 1, p2);
        return versiSamaPersis(catatan.substring(0, p1), target)
                && versiSamaPersis(nyata, terpasang);
    }

    static String shaCatatanMislabel(String catatan) {
        if (catatan == null) {
            return "";
        }
        int p1 = catatan.indexOf('|');
        int p2 = p1 < 0 ? -1 : catatan.indexOf('|', p1 + 1);
        return p2 < 0 ? "" : catatan.substring(p2 + 1);
    }

    // Audit 3644: versi nyata hasil unduhan tak mencapai
    // target yang diminta (isi tag lebih lama).
    // Audit 3645: prerelease senilai numerik dengan
    // target final juga tak mencapai - bandingVersi
    // membuang sufiks sehingga beta dinilai sama final.
    static boolean nyataTakMencapaiTarget(String nyata,
            String target) {
        if (nyata == null || nyata.isEmpty()
                || target == null || target.isEmpty()) {
            return false;
        }
        int banding = bandingVersi(nyata, target);
        return banding < 0 || (banding == 0
                && !ServerService.sufiksPrerelease(nyata)
                        .isEmpty()
                && ServerService.sufiksPrerelease(target)
                        .isEmpty());
    }

    // Audit 3644: isi unduhan sama persis dengan yang
    // terpasang padahal di bawah target - memasangnya
    // ulang tak mengubah apa pun dan berulang tiap
    // siklus. Eksplisit/pin tetap pilihan pemilik.
    static boolean unduhNyataSamaTerpasang(String nyata,
            String terpasang, String target, boolean eksplisit,
            boolean terkunci) {
        return !eksplisit && !terkunci
                && versiSamaPersis(nyata, terpasang)
                && nyataTakMencapaiTarget(nyata, target);
    }

    static final long WV_FALLBACK_TUNDA_MS = 6L * 3600 * 1000;

    static boolean fallbackTercatatUntuk(String latest, String untuk) {
        return latest != null && !latest.isEmpty() && versiSamaPersis(latest, untuk);
    }

    static boolean fallbackBinaryBerlaku(String latest, String untuk, long at,
            long kiniWall) {
        if (latest == null || latest.isEmpty()) {
            return false;
        }
        if (!versiSamaPersis(latest, untuk)) {
            return false;
        }
        if (at <= 0) {
            return false;
        }
        // Audit 2984: stempel di masa depan (jam
        // dikoreksi mundur) = jendela dianggap berlaku,
        // selaras jendela tetangga yang fail-open - dulu
        // jendela batal dan unduhan membuang round-trip
        // ke URL latest yang 404.
        if (kiniWall < at) {
            return at - kiniWall <= WV_FALLBACK_TUNDA_MS;
        }
        return kiniWall - at < WV_FALLBACK_TUNDA_MS;
    }

    // Audit 1474: status unduhan dipecah per jenis — unduhan
    // binary/shim dan web-vault bisa berjalan bersamaan dan dulu
    // saling menimpa satu field yang sama, jadi banner UI
    // meloncat-loncat di antara keduanya.
    static volatile String statusMesin = "";
    static volatile String statusWebVault = "";

    /** Status gabungan untuk banner UI: jenis yang sedang aktif;
     *  bila dua-duanya aktif, keduanya tampil berurutan. */
    public static String downloadStatus() {
        String m;
        String w;
        synchronized (KUNCI_STATUS_UNDUH) {
            m = statusMesin;
            w = statusWebVault;
        }
        if (m.isEmpty()) {
            return w;
        }
        if (w.isEmpty()) {
            return m;
        }
        return m + " · " + w;
    }

    private static final Object KUNCI_STATUS_UNDUH = new Object();

    static void catatStatusUnduh(String label, String teks) {
        synchronized (KUNCI_STATUS_UNDUH) {
            if ("web vault".equals(label)) {
                statusWebVault = teks;
            } else {
                statusMesin = teks;
            }
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger unduhanAktif =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final java.util.Set<String> TMP_UNDUH_AKTIF =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    // Audit 1517: penghitung per kelompok status (mesin =
    // binary+shim, web vault sendiri) agar field jenis yang
    // selesai lebih dulu bisa dibersihkan tanpa menunggu
    // semua unduhan tuntas.
    private static final java.util.concurrent.atomic.AtomicInteger
            unduhanAktifMesin = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger
            unduhanAktifWv = new java.util.concurrent.atomic.AtomicInteger();

    static void mulaiUnduhan(String label) {
        synchronized (KUNCI_STATUS_UNDUH) {
            unduhanAktif.incrementAndGet();
            ("web vault".equals(label) ? unduhanAktifWv : unduhanAktifMesin)
                    .incrementAndGet();
        }
    }

    static void selesaiUnduhan(String label) {
        synchronized (KUNCI_STATUS_UNDUH) {
            // Audit 1517: dulu kedua field hanya dibersihkan
            // bersama saat hitungan global mencapai 0, jadi teks
            // akhir jenis yang selesai lebih dulu (mis. progres
            // 100%) tampil basi berdampingan dengan progres jenis
            // yang masih berjalan. Kini field dibersihkan saat
            // kelompoknya sendiri tuntas; jalur bersarang
            // binary -> shim berbagi kelompok mesin sehingga
            // shim yang selesai tak menghapus status binary induk.
            java.util.concurrent.atomic.AtomicInteger hitung =
                    "web vault".equals(label) ? unduhanAktifWv : unduhanAktifMesin;
            if (hitung.decrementAndGet() <= 0) {
                hitung.set(0);
                if ("web vault".equals(label)) {
                    statusWebVault = "";
                } else {
                    statusMesin = "";
                }
            }
            int sisa = unduhanAktif.decrementAndGet();
            if (sisa <= 0) {
                unduhanAktif.set(0);
                statusMesin = "";
                statusWebVault = "";
            }
        }
    }

    private static final int MAX_COBA_UNDUH = 3;

    private Updater() {
    }

    private static HttpURLConnection open(Context ctx, String url,
                                          int connectMs, int readMs) throws Exception {
        return bukaIkutiRedirect(ctx, url, connectMs, readMs, 0, null);
    }

    // Audit 3452: varian open dengan header Accept -
    // unduhan aset rilis lewat api.github.com wajib
    // Accept: application/octet-stream, kalau tidak
    // GitHub mengembalikan metadata JSON asetnya,
    // bukan isi berkas .sha256-nya.
    private static HttpURLConnection openTerima(Context ctx, String url,
                                                int connectMs, int readMs,
                                                String terima) throws Exception {
        return bukaIkutiRedirect(ctx, url, connectMs, readMs, 0, terima);
    }

    private static HttpURLConnection openRange(Context ctx, String url, long resumeFrom,
                                               int connectMs, int readMs) throws Exception {
        return bukaIkutiRedirect(ctx, url, connectMs, readMs, resumeFrom, null);
    }

    private static HttpURLConnection bukaIkutiRedirect(Context ctx, String url,
            int connectMs, int readMs, long resumeFrom, String terima) throws Exception {
        String kini = url;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(kini).openConnection();

            try {
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android) TasirinVaultwardenHost");
                if (terima != null && !terima.isEmpty()) {
                    c.setRequestProperty("Accept", terima);
                }
                if (resumeFrom > 0) {
                    c.setRequestProperty("Range", "bytes=" + resumeFrom + "-");
                }
                HttpsCompat.apply(c, ctx);
                int kode = c.getResponseCode();
                if (kode == 301 || kode == 302 || kode == 303 || kode == 307 || kode == 308) {
                    String lok = c.getHeaderField("Location");
                    c.disconnect();
                    if (lok == null || lok.isEmpty()
                            || !Util.bolehIkutiRedirectGithub(kini, lok)) {
                        throw new IOException("Redirect tidak aman/ditolak: "
                                + Util.ringkasUrlTanpaQuery(lok));
                    }
                    String berikut = Util.sambungRedirect(kini, lok);

                    if (berikut == null || berikut.equals(kini)) {
                        throw new IOException("Redirect tidak aman/ditolak (downgrade?): "
                                + Util.ringkasUrlTanpaQuery(lok));
                    }

                    kini = berikut;
                    continue;
                }
                return c;
            } catch (Exception e) {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
                throw e;
            }
        }
        throw new IOException("Terlalu banyak redirect.");
    }

    static String rantaiGalat(Exception e) {
        StringBuilder sb = new StringBuilder();
        java.util.Set<Object> jumpa = new java.util.HashSet<>();
        for (Throwable t = e; t != null && jumpa.add(t); t = t.getCause()) {
            try {
                sb.append(String.valueOf(t.getClass().getSimpleName())).append(' ');
                sb.append(String.valueOf(t.getMessage())).append(' ');
            } catch (Exception ignored) {
            }
        }
        return Util.rendahAscii(sb.toString());
    }

    static boolean galatJamSertifikat(Exception e) {
        if (e == null) {
            return false;
        }
        String rantai = rantaiGalat(e);
        return rantai.contains("not valid until")
                || rantai.contains("not yet valid")
                || rantai.contains("not valid after")
                || rantai.contains("certificate_expired")
                || rantai.contains("certificate expired")
                || (rantai.contains("certpathvalidatorexception")
                        && rantai.contains("certificate"));
    }

    static String tanggalStbTerbaca() {
        return Util.tanggalStb(System.currentTimeMillis());
    }

    static String saranKoneksi(Exception e) {
        if (e == null) {
            return "Cek internet STB (buka github.com di browser), lalu tekan Start lagi.";
        }
        String gabung = rantaiGalat(e);
        if (galatJamSertifikat(e)) {
            boolean terlaluLama = gabung.contains("not valid until")
                    || gabung.contains("not yet valid");
            String terbaca = tanggalStbTerbaca();
            if (terlaluLama) {
                return "Tanggal & jam STB terlalu lama (terbaca " + terbaca + ")."
                        + " Sertifikat server belum berlaku menurut jam itu."
                        + " Aktifkan Tanggal & waktu otomatis di Pengaturan STB"
                        + " (butuh internet), atau atur manual ke hari ini, lalu ulangi.";
            }
            return "Tanggal & jam STB salah (terbaca " + terbaca + ")."
                    + " Sertifikat server ditolak menurut jam itu."
                    + " Aktifkan Tanggal & waktu otomatis di Pengaturan STB"
                    + " (butuh internet), atau atur manual ke hari ini, lalu ulangi.";
        }
        if (gabung.contains("unknownhost") || gabung.contains("no address")
                || gabung.contains("unable to resolve")) {
            // Audit 1716: galat DNS Telegram tertangkap di sini
            // (cabang ini berdiri jauh sebelum cabang Telegram)
            // - vonisnya harus menyebut Telegram, bukan GitHub.
            // Token DNS di sub-cabang Telegram (Audit 1702)
            // tak terjangkau dan sudah dicabut dari sana.
            if (gabung.contains("telegram")) {
                return "DNS gagal (nama api.telegram.org tidak ketemu)."
                        + " Cek internet STB, coba hotspot HP / ganti DNS,"
                        + " lalu coba lagi.";
            }
            return "DNS gagal (nama github.com tidak ketemu). Cek internet STB,"
                    + " coba hotspot HP / ganti DNS, lalu tekan Start lagi.";
        }
        if (isDnsHijackKeIpLokal(gabung) && gabung.contains("github")) {
            return "github.com malah mengarah ke IP lokal/router (bukan IP GitHub asli)."
                    + " DNS dibajak / WiFi pakai portal login / proxy ISP."
                    + " Buka github.com di browser (login dulu bila diminta),"
                    + " coba hotspot HP / ganti DNS, lalu tekan Start lagi.";
        }
        // Audit 3719: ruang tak terukur bukan disk penuh -
        // obatnya periksa storage, bukan hapus berkas.
        if (gabung.contains("tak bisa diukur")) {
            return "Ruang penyimpanan STB tak terbaca. Restart STB"
                    + " / periksa storage-nya, lalu coba lagi.";
        }
        // Audit 1646: disk penuh bukan urusan jaringan —
        // jangan jatuh ke saran cek internet.
        if (gabung.contains("no space left") || gabung.contains("enospc")
                // Audit 1656: pesan ruang habis buatan aplikasi
                // sendiri ("Storage kurang…" dari cek-ruang
                // backup/unduh/restore Telegram) harus dikenali
                // juga — tanpa ini sarannya jatuh ke cek internet
                // yang kontradiktif dengan inti pesannya.
                // Audit 1667: frasa saudara kandungnya di
                // update web-vault ("Sisa penyimpanan tinggal…",
                // cek awal + cek ekstrak Audit 1645).
                || gabung.contains("storage kurang")
                || gabung.contains("sisa penyimpanan")) {
            return "Penyimpanan STB penuh (tidak ada ruang tersisa)."
                    + " Hapus berkas unduhan/cache lama atau pindahkan data,"
                    + " lalu coba lagi.";
        }
        // Audit 1664: galat konfigurasi bot bukan urusan
        // jaringan — obatnya pengaturan, bukan internet.
        if (gabung.contains("belum diisi")
                || gabung.contains("periksa pengaturan bot")) {
            return "Periksa token bot & chat ID di Pengaturan (bagian"
                    + " Telegram), lalu coba lagi.";
        }
        // Audit 1685: belum ada backup sama sekali bukan
        // urusan jaringan — obatnya menjalankan backup dulu.
        if (gabung.contains("belum ada backup")) {
            return "Jalankan backup dulu (dari bot: /backup, atau"
                    + " Pengaturan), lalu ulangi restore.";
        }
        // Audit 1686: password backup salah / berkas rusak
        // (pesan terbungkus di decryptFile) — obatnya periksa
        // password, bukan jaringan.
        if (gabung.contains("password backup salah")) {
            return "Periksa password backup di Pengaturan (bagian"
                    + " Telegram) - harus sama dengan saat backup"
                    + " dibuat.";
        }
        // Audit 1665: prasyarat restore (server harus berhenti
        // dulu / password backup harus diisi / berkas terlalu
        // besar untuk jalur ini) — tempelan "tekan Start lagi"
        // bertabrakan langsung dengan inti pesannya.
        if (gabung.contains("stop manual")
                || gabung.contains("masih berjalan")
                // Audit 1684: saudara satu kata — produsen
                // kesibukan tugas memakai "sedang berjalan".
                || gabung.contains("sedang berjalan")
                || gabung.contains("gagal berhenti")
                || gabung.contains("isi password backup")
                // Audit 1682: token dipersempit ke redaksi khas
                // restore ("Backup terlalu besar (…)") — produsen
                // sisi backup berbunyi "File backup terlalu
                // besar untuk Telegram…" dan tak boleh ditutup
                // saran "ulangi restore".
                || gabung.contains("backup terlalu besar (")) {
            return "Selesaikan dulu langkah pada pesan di atas, lalu"
                    + " ulangi restore.";
        }
        // Audit 1666: checksum gagal = penghentian keamanan;
        // saran jaringan mengaburkan maknanya.
        if (gabung.contains("sha-256 tidak cocok")
                || gabung.contains("checksum sha-256")) {
            return "Berkas unduhan tidak lolos verifikasi SHA-256 dan"
                    + " sudah dibuang. Unduh ulang; bila tetap tidak"
                    + " cocok, berkas di rilisnya yang bermasalah.";
        }
        // Audit 1687: kelompok pesan keadaan lokal (bukan
        // jaringan) — database belum siap/ada, berkas backup
        // rusak/bukan backup, verifikasi lokal gagal, restore
        // WAL, unduhan dibatalkan pengguna sendiri, kunci
        // pasang tertahan, file update tak lolos uji jalan.
        // Tempelan cek internet/tekan Start di sini tak
        // relevan, untuk dua produsen malah berlawanan arah.
        if (gabung.contains("belum siap")
                || gabung.contains("database belum ada")
                || gabung.contains("bukan backup")
                || gabung.contains("terenkripsi rusak")
                || gabung.contains("backup rusak")
                || gabung.contains("tidak berisi db.sqlite3")
                || gabung.contains("checkpoint wal")
                // Perbaikan susulan maraton-101: token
                // "dibatalkan" telanjang ikut menangkap pesan
                // SHA "Update dibatalkan demi keamanan" yang
                // vonis benarnya cabang 404 (Audit 1696) -
                // persempit ke redaksi produsen batal yang
                // sebenarnya (pesanDibatalkan/backup/restore).
                // Audit 1717: TANDA_DIBATALKAN yang sebenarnya
                // adalah "dibatalkan (Stop ditekan)" - frasa
                // "(Stop ditekan)" menyela token di bawah ini
                // sehingga batal-Stop produsen utama lolos.
                || gabung.contains("dibatalkan (stop ditekan)")
                || gabung.contains("dibatalkan - tidak dilanjutkan")
                || gabung.contains("backup dibatalkan")
                || gabung.contains("restore dibatalkan")
                // Audit 1704: tiga produsen batal lain yang
                // redaksinya diakhiri titik ("Backup otomatis
                // dibatalkan.", "... unduhan dibatalkan.") -
                // token "dibatalkan." menangkap ketiganya
                // tanpa menyentuh "Update dibatalkan demi
                // keamanan" (tanpa titik) milik Audit 1696.
                || gabung.contains("dibatalkan.")
                || gabung.contains("kunci pasang")
                || gabung.contains("file update tidak valid")
                || gabung.contains("file_id backup kosong")
                || gabung.contains("gagal verifikasi")
                || gabung.contains("backup gagal dibuat")
                || gabung.contains("telegram tetap membatasi")) {
            return "Masalahnya bukan di jaringan - ikuti langkah"
                    + " pada pesan di atas, lalu coba lagi bila perlu.";
        }
        if (gabung.contains("ssl") || gabung.contains("certificate")
                || gabung.contains("handshake") || gabung.contains("tls")) {
            return "TLS gagal di Android 5/6. Cek tanggal & jam STB sudah benar,"
                    + " lalu coba lagi.";
        }
        // Audit 1695: galat Telegram membawa kode HTTP-nya
        // sendiri ("Telegram HTTP 403: ...") - vonisnya soal
        // Telegram, bukan GitHub.
        // Audit 1702: cabang ini berdiri SEBELUM timeout -
        // galat jaringan mentah fase kirim Telegram (rantainya
        // memuat api.telegram.org) dulu tertangkap cabang
        // timeout/DNS yang teksnya menyebut GitHub + Start.
        if (gabung.contains("telegram")) {
            if (gabung.contains("429")) {
                return "Telegram membatasi sementara (rate-limit)."
                        + " Tunggu sebentar, lalu coba lagi.";
            }
            if (gabung.contains("timed out") || gabung.contains("timeout")
                    || gabung.contains("failed to connect")
                    || gabung.contains("unreachable")) {
                return "Koneksi ke Telegram timeout/gagal. Cek internet"
                        + " STB, lalu coba lagi.";
            }
            return "Telegram menolak permintaan (lihat pesan di"
                    + " atas). Periksa bot tidak diblokir/di-kick"
                    + " dari chat dan chat ID benar, lalu coba lagi.";
        }
        if (gabung.contains("timed out") || gabung.contains("timeout")
                || gabung.contains("failed to connect") || gabung.contains("econn")
                || gabung.contains("unreachable") || gabung.contains("etimedout")) {
            return "Koneksi ke GitHub timeout/diblokir. Cek WiFi ada internet"
                    + " (buka github.com di browser), cek tanggal & jam STB,"
                    + " coba hotspot HP, lalu tekan Start lagi.";
        }
        // Audit 1695: kode GitHub dicocokkan sebagai frasa
        // ("http 403"/"code: 403"), bukan substring bebas -
        // angka dinamis (byte unduhan, ukuran shim, iterasi
        // KDF) tak lagi menabrak token kode.
        // Audit 3716: 401 itu permanen (akses ditolak),
        // bukan rate-limit - pesan checksum lama menanam
        // frasa "rate-limit (HTTP 401)" sehingga cabang di
        // bawah menyuruh tunggu 15 menit berulang tanpa
        // hasil. Cabang ini berdiri sebelum cabang rate.
        if (gabung.contains("http 401") || gabung.contains("code: 401")) {
            return "GitHub menolak akses (HTTP 401, permanen - bukan"
                    + " rate-limit). Menunggu tak membantu; periksa"
                    + " apakah rilisnya masih bisa diakses publik,"
                    + " lalu coba lagi.";
        }
        if (gabung.contains("http 403") || gabung.contains("code: 403")
                || gabung.contains("http 429")
                || gabung.contains("code: 429")
                || gabung.contains("rate")) {
            return "GitHub membatasi sementara (rate-limit). Tunggu +-15 menit,"
                    + " lalu coba lagi.";
        }
        if (gabung.contains("http 404") || gabung.contains("code: 404")
                || gabung.contains("belum tersedia")
                // Audit 1696: frasa saudara dari shaDariRilis.
                || gabung.contains("belum terbit")) {
            return "File belum tersedia di rilis (build +-12 jam). Coba lagi nanti.";
        }
        return "Cek internet STB (buka github.com di browser), lalu tekan Start lagi.";
    }

    // Audit 1683: apakah teks sudah memuat sebuah saran dari
    // saranKoneksi (mis. hasil pesanGalatUnduh)? Perender luar
    // memakai ini agar tak menempelkan saran kedua - penjaga
    // lama hanya mengenali substring "Cek " yang tak dimiliki
    // saran cabang disk/config/prasyarat/SHA/lokal/Telegram.
    static boolean mengandungSaran(String teks) {
        if (teks == null) {
            return false;
        }
        String r = teks.toLowerCase(Locale.US);
        return r.contains("cek internet stb")
                || r.contains("tanggal & jam stb")
                || r.contains("dns gagal")
                || r.contains("malah mengarah ke ip lokal")
                || r.contains("penyimpanan stb penuh")
                || r.contains("ruang penyimpanan stb tak terbaca")
                || r.contains("periksa token bot")
                || r.contains("periksa password backup")
                || r.contains("jalankan backup dulu")
                || r.contains("selesaikan dulu langkah")
                || r.contains("tidak lolos verifikasi sha-256")
                || r.contains("masalahnya bukan di jaringan")
                || r.contains("koneksi ke github timeout")
                || r.contains("tls gagal di android")
                || r.contains("telegram membatasi sementara")
                || r.contains("telegram menolak permintaan")
                || r.contains("github membatasi sementara")
                || r.contains("github menolak akses")
                || r.contains("file belum tersedia di rilis");
    }

    static String pesanGalatUnduh(String aksi, Exception e) {
        // Audit 3014: inti yang DITAMPILKAN teredaksi
        // (URL/path/token disamarkan seperti jalur
        // backup); klasifikasi di bawah tetap membaca
        // pesan mentah.
        String inti = TgBackup.redaksiDetailGalat(
                (e == null || e.getMessage() == null)
                        ? String.valueOf(e) : e.getMessage());
        String rendah = ((e != null ? e.getClass().getSimpleName() + " " : "")
                + String.valueOf(e != null ? e.getMessage() : "")).toLowerCase(Locale.US);
        if (e instanceof java.util.zip.ZipException
                || rendah.contains("zipexception")
                || rendah.contains("invalid stored block")
                || rendah.contains("invalid block")
                || rendah.contains("not a zip")) {
            return aksi + " gagal: file zip korup (" + inti + "). File parsial dihapus,"
                    + " aman diulang. " + saranKoneksi(e);
        }
        return aksi + " gagal: " + inti + ". " + saranKoneksi(e);
    }

    // Audit 3014: pilihan pesan ramah untuk perender
    // luar - produk pesanGalatUnduh (sudah teredaksi
    // di corongnya) lolos apa adanya; pesan mentah
    // lain yang kebetulan mengandung kata saran tetap
    // teredaksi sebelum tampil ke bot/status.
    static String ramahGalatUnduh(String pesanMentah, String aksi,
            Exception e) {
        if (!mengandungSaran(pesanMentah)) {
            return pesanGalatUnduh(aksi, e);
        }
        if (pesanMentah.startsWith("Unduh binary gagal:")
                || pesanMentah.startsWith("Unduh web-vault gagal:")
                || pesanMentah.startsWith("Unduh shim gagal:")) {
            return pesanMentah;
        }
        return TgBackup.redaksiDetailGalat(pesanMentah);
    }

    static boolean isDnsHijackKeIpLokal(String pesanRendah) {
        if (pesanRendah == null) {
            return false;
        }
        return pesanRendah.contains("/192.168.") || pesanRendah.contains("/10.")
                || pesanRendah.contains("/127.") || pesanRendah.contains("/0.0.0.0")
                || pesanRendah.contains("fe80")
                || pesanRendah.contains("fd00") || pesanRendah.contains("::1")
                // Audit 3152: "/172.2" dan "/100." dulu terlalu
                // lebar - 172.2.x dan 100.200.x itu publik.
                // 172.16/12 = oktet kedua 16-31, CGNAT
                // 100.64/10 = oktet kedua 64-127.
                || oktetKeduaDalam(pesanRendah, "/172.", 16, 31)
                || oktetKeduaDalam(pesanRendah, "/100.", 64, 127);
    }

    // Audit 3152: rentang /12 dan /10 tak bisa diungkap
    // awalan substring - periksa oktet kedua numerik.
    static boolean oktetKeduaDalam(String pesan, String awalan,
            int rendah, int tinggi) {
        int cari = 0;
        while (true) {
            int i = pesan.indexOf(awalan, cari);
            if (i < 0) {
                return false;
            }
            int awal = i + awalan.length();
            int akhir = awal;
            while (akhir < pesan.length() && pesan.charAt(akhir) >= '0'
                    && pesan.charAt(akhir) <= '9') {
                akhir++;
            }
            if (akhir > awal) {
                try {
                    int oktet = Integer.parseInt(pesan.substring(awal, akhir));
                    if (oktet >= rendah && oktet <= tinggi) {
                        return true;
                    }
                } catch (Exception ignored) {
                }
            }
            cari = akhir > awal ? akhir : awal;
        }
    }

    static boolean perluResetResume(int kodeHttp, long lanjutDari) {
        return lanjutDari > 0 && (kodeHttp == 416 || kodeHttp == 200);
    }

    static long totalDariContentRange(String header) {
        if (header == null) {
            return -1;
        }
        int garis = header.lastIndexOf('/');
        if (garis < 0 || garis + 1 >= header.length()) {
            return -1;
        }
        try {
            long total = Long.parseLong(header.substring(garis + 1).trim());
            return total > 0 ? total : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    static long[] uraiContentRange(String header) {
        if (header == null) {
            return null;
        }
        try {
            String rendah = header.trim().toLowerCase(Locale.US);
            if (!rendah.startsWith("bytes ")) {
                return null;
            }
            String sisa = rendah.substring(6).trim();
            int strip = sisa.indexOf('-');
            int garis = sisa.lastIndexOf('/');
            if (strip <= 0 || garis <= strip) {
                return null;
            }
            long awal = Long.parseLong(sisa.substring(0, strip).trim());
            long akhir = Long.parseLong(
                    sisa.substring(strip + 1, garis).trim());
            String totalTeks = sisa.substring(garis + 1).trim();
            long total = "*".equals(totalTeks) ? -1
                    : Long.parseLong(totalTeks);
            if (awal < 0 || akhir < awal
                    || (total > 0 && akhir >= total)) {
                return null;
            }
            return new long[]{awal, akhir, total};
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean rangeCocok(HttpURLConnection dl, long lanjutDari) {
        if (lanjutDari <= 0) {
            return true;
        }
        long[] rentang = uraiContentRange(
                dl.getHeaderField("Content-Range"));
        return rentang != null && rentang[0] == lanjutDari;
    }

    static boolean rentang206Sah(String header, long lanjutDari,
            long panjangKonten) {
        long[] rentang = uraiContentRange(header);
        if (rentang == null || rentang[0] != lanjutDari) {
            return false;
        }
        if (panjangKonten >= 0
                && rentang[1] - rentang[0] + 1 != panjangKonten) {
            return false;
        }
        return rentang[2] <= 0 || rentang[1] == rentang[2] - 1;
    }

    static boolean bolehCobaLagiUnduh(Exception e) {
        String rendah = String.valueOf(e == null ? null : e.getMessage()).toLowerCase(Locale.US);

        // Audit 1699: kode 404 dicocokkan sebagai frasa
        // ("http 404"/"code: 404"), bukan substring bebas -
        // pesan terputus memuat hitungan byte mentah dan
        // total diawali 404... dulu membatalkan coba-lagi
        // (kelas angka dinamis Audit 1695, sisi predikat).
        if (rendah.contains("http 404") || rendah.contains("code: 404")
                || rendah.contains("belum tersedia")) {
            return false;
        }

        // Audit 3525: 401/403/429 permanen/rate-limit - dulu
        // frasa "http" generik di bawah membuatnya di-retry 3x
        // jeda 3 detik, memperparah rate-limit GitHub.
        if (rendah.contains("http 401") || rendah.contains("code: 401")
                || rendah.contains("http 403") || rendah.contains("code: 403")
                || rendah.contains("http 429") || rendah.contains("code: 429")) {
            return false;
        }

        if (rendah.contains("parsial") || rendah.contains("kurang")
                || rendah.contains("terpotong") || rendah.contains("truncat")
                || rendah.contains("content-range") || rendah.contains("416")
                || rendah.contains("checksum") || rendah.contains("tidak cocok")
                || rendah.contains("mismatch") || rendah.contains("corrupt")
                || rendah.contains("rusak")
                // Audit 2854: gagal ambil checksum karena
                // gangguan jaringan/rate-limit itu sesaat -
                // pesan produksinya khas dan tak tertukar
                // varian permanen "aset belum terbit".
                || rendah.contains("gangguan jaringan")) {
            return true;
        }

        // Audit 2985: batas WAKTU 20 menit boleh coba lagi -
        // parsialnya kini disimpan (buangParsialRusak hanya
        // membuang batas UKURAN), jadi percobaan berikut
        // melanjutkan dari titik terakhir, bukan dari nol.
        return rendah.contains("batas waktu")
                || rendah.contains("timed out") || rendah.contains("timeout")
                || rendah.contains("failed to connect") || rendah.contains("econn")
                || rendah.contains("unreachable") || rendah.contains("reset")
                || rendah.contains("terputus")
                || rendah.contains("broken pipe") || rendah.contains("http");
    }

    static boolean tundaCobaLagiUnduh(int coba, String tmpl, String label) {
        // Audit 990: teks status unduhan tampil di banner UI kedua
        // activity, jadi templatnya berasal dari resource pemanggil
        // (pola Audit 975) agar mengikuti locale perangkat.
        // Audit 1474: label menentukan field status per jenis.
        catatStatusUnduh(label, tmpl.replace("%1$d", String.valueOf(coba + 1))
                .replace("%2$d", String.valueOf(MAX_COBA_UNDUH)));
        try {
            Thread.sleep(3000);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    interface UrlCadangan {
        String ganti(String url, int kode) throws IOException;
    }

    public interface CekBatal {
        boolean dibatalkan();
    }

    // Audit 3528: penjaga tanpa-kuota per utas untuk unduhan
    // otomatis - gerbang AutoUpdate hanya dicek di awal,
    // retry sesudah Wi-Fi putus bisa lewat seluler metered.
    // AutoUpdate memasang penjaga ini selama tryUpdate/
    // updateWebVault; tiap percobaan unduh menilai ulang.
    private static final ThreadLocal<Boolean> HANYA_TANPA_KUOTA =
            new ThreadLocal<>();

    // Audit 3612: target hasil soak jalur otomatis -
    // shim yang diunduh di dalam jalur itu wajib dari
    // rilis target yang sama, bukan latest yang belum soak.
    private static final ThreadLocal<String> TARGET_SOAK_OTOMATIS =
            new ThreadLocal<>();

    public static void pasangPenjagaTanpaKuota() {
        pasangPenjagaTanpaKuota(null);
    }

    public static void pasangPenjagaTanpaKuota(String targetSoak) {
        HANYA_TANPA_KUOTA.set(Boolean.TRUE);
        if (targetSoak == null || targetSoak.trim().isEmpty()) {
            TARGET_SOAK_OTOMATIS.remove();
        } else {
            TARGET_SOAK_OTOMATIS.set(targetSoak.trim());
        }
    }

    public static void lepasPenjagaTanpaKuota() {
        HANYA_TANPA_KUOTA.remove();
        TARGET_SOAK_OTOMATIS.remove();
    }

    // Audit 3612: versi shim jalur otomatis = target soak;
    // jalur manual tetap latest.
    static String shimVersiUnduh(boolean otomatis, String targetSoak,
            String latest) {
        if (otomatis && targetSoak != null && !targetSoak.trim().isEmpty()) {
            return targetSoak.trim();
        }
        return latest;
    }

    // Audit 3650: versi acuan VERIFIKASI shim jalur
    // otomatis wajib target soak yang sama dengan unduhan
    // - dulu shaRilisShim selalu hash latest belum-soak,
    // jadi shim cocok-latest diberkati permanen di jalur
    // otomatis dan shim benar-untuk-target memicu unduh
    // ulang sia-sia. Otomatis tanpa target soak = null
    // (verifikasi ditunda, pin tetap sementara), bukan
    // jatuh ke latest. Jalur manual tetap latest.
    static String shimVersiVerifikasi(boolean otomatis,
            String targetSoak, String latest) {
        if (!otomatis) {
            return latest;
        }
        return targetSoak == null || targetSoak.trim().isEmpty()
                ? null : targetSoak.trim();
    }

    static boolean bolehLanjutUnduhOtomatis(boolean penjagaAda,
            boolean tanpaKuota) {
        return !penjagaAda || tanpaKuota;
    }

    public static final Object KUNCI_WEBVAULT = new Object();

    private static final java.util.concurrent.locks.ReentrantLock KUNCI_UPDATE_WV =
            new java.util.concurrent.locks.ReentrantLock();

    private static final java.util.Set<String> STAGING_AKTIF =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    static void tandaiStagingAktif(java.io.File dir) {
        if (dir != null && dir.getName() != null) {
            STAGING_AKTIF.add(dir.getName());
        }
    }

    static void lepasStagingAktif(java.io.File dir) {
        if (dir != null && dir.getName() != null) {
            STAGING_AKTIF.remove(dir.getName());
        }
    }

    static boolean stagingAktif(String nama) {
        return nama != null && STAGING_AKTIF.contains(nama);
    }

    // Audit 1516: fsync isi satu berkas lewat fd baca (galat
    // diabaikan — ini lapisan durabilitas best-effort di atas
    // cek wvPayloadAda, meniru gaya TlsCert.fsyncDirektori).
    static void fsyncBerkas(File f) {
        if (f == null || !f.isFile()) {
            return;
        }
        try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
            fis.getFD().sync();
        } catch (Exception ignored) {
        }
    }

    static java.io.File stagingWebVault(java.io.File dataFolder) {
        return new java.io.File(dataFolder, "web-vault.new-" + TgBackup.stempelUnik());
    }

    static boolean sisaStagingWebVault(String nama) {
        if (nama == null) {
            return false;
        }
        return nama.equals("web-vault.new") || nama.startsWith("web-vault.new-");
    }

    static String namaTmpUnduh(String namaDasar, String versi) {
        String v = normVersion(versi);
        return namaDasar + "." + (v == null || v.isEmpty() ? "terbaru" : v) + ".tmp";
    }

    static String sidikBerkas(File f) {
        String h = sha256Hex(f);
        return h == null ? "" : h;
    }

    // Audit 3525: kegagalan batas unzip (ukuran/jumlah entri)
    // bersifat permanen untuk zip yang sama - dicatat penanda
    // gagal seperti payload hilang, bukan diunduh ulang penuh
    // tiap siklus auto-update.
    static boolean gagalBatasUnzip(String pesan) {
        String rendah = String.valueOf(pesan).toLowerCase(Locale.US);
        return rendah.contains("terlalu banyak entri zip")
                || rendah.contains("ukuran unzip melebihi batas");
    }

    // Audit 3660: nama tmp/penanda di folder data bersama
    // bisa ditebak dan ditanam tautan simbol sebelum
    // unduhan - menulis/membaca menembusnya mengarahkan
    // unduhan, resume, dan penanda gagal ke berkas lain.
    // Tautan dibuang (bukan diikuti) sebelum berkas dipakai;
    // false bila tautan tak bisa dibuang.
    static boolean siapkanBerkasTmpAman(File berkas) {
        if (berkas == null) {
            return false;
        }
        if (tautanSimbol(berkas)) {
            berkas.delete();
        }
        return !tautanSimbol(berkas);
    }

    // Audit 3660: jalur tujuan ekstrak aman hanya bila tak
    // satu pun komponen yang sudah ada dari basis staging
    // sampai tujuan adalah tautan simbol - subfolder yang
    // ditukar tautan selama ekstrak zip besar dulu tak
    // diperiksa ulang dan FileOutputStream menulis
    // menembusnya keluar staging. Komponen yang belum ada
    // akan dibuat loop ekstrak sebagai folder/berkas biasa.
    static boolean jalurStagingAman(File basis, File tujuan) {
        if (basis == null || tujuan == null
                || tautanSimbol(basis)) {
            return false;
        }
        String absBasis = basis.getAbsolutePath();
        String absTujuan = tujuan.getAbsolutePath();
        if (!absTujuan.equals(absBasis)
                && !absTujuan.startsWith(absBasis + File.separator)) {
            return false;
        }
        if (absTujuan.equals(absBasis)) {
            return true;
        }
        String sisa = absTujuan.substring(absBasis.length() + 1);
        File kini = basis;
        for (String segmen : sisa.split(
                java.util.regex.Pattern.quote(File.separator))) {
            if (segmen.isEmpty()) {
                continue;
            }
            kini = new File(kini, segmen);
            if (tautanSimbol(kini)) {
                return false;
            }
        }
        try {
            String kanonBasis = basis.getCanonicalPath();
            String kanonTujuan = tujuan.getCanonicalPath();
            return kanonTujuan.equals(kanonBasis)
                    || kanonTujuan.startsWith(
                            kanonBasis + File.separator);
        } catch (Exception e) {
            return false;
        }
    }

    static void catatZipGagal(File penanda, File zip) {
        catatZipGagal(penanda, zip, null);
    }

    static void catatZipGagal(File penanda, File zip, String sidikDiketahui) {
        // Audit 3660: penanda tautan dibuang dulu.
        if (!siapkanBerkasTmpAman(penanda)) {
            return;
        }
        String sidik = sidikDiketahui != null && !sidikDiketahui.isEmpty()
                ? sidikDiketahui : sidikBerkas(zip);
        try (FileOutputStream fos = new FileOutputStream(penanda)) {
            fos.write(sidik.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
    }

    static boolean zipSudahGagal(File penanda, File zip) {
        return zipSudahGagal(penanda, zip, null);
    }

    static boolean zipSudahGagal(File penanda, File zip, String sidikDiketahui) {
        // Audit 3660: penanda/zip tautan tak dibaca menembus.
        if (penanda == null || tautanSimbol(penanda)
                || !penanda.isFile() || zip == null
                || tautanSimbol(zip) || !zip.isFile()) {
            return false;
        }
        try (java.io.FileInputStream fis = new java.io.FileInputStream(penanda)) {
            byte[] buf = new byte[64];
            int n = fis.read(buf);
            if (n <= 0) {
                return false;
            }
            String isi = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
            String sidik = sidikDiketahui != null && !sidikDiketahui.isEmpty()
                    ? sidikDiketahui : sidikBerkas(zip);
            return !isi.isEmpty() && expectedHexEquals(isi, sidik);
        } catch (Exception ignored) {
            return false;
        }
    }

    // Audit 3435: seam murni sapuTmpUnduhBasi - waktu (kiniMs)
    // Audit 3435: dan himpunan aktif diparameterkan supaya aturan
    // Audit 3435: 10 menit + 4 pengecualiannya bisa diuji JVM
    // Audit 3435: (cermin salinKedaluwarsa Audit 3397). Private
    // Audit 3435: lama mendelegasikan tanpa mengubah perilaku.
    static void sapuTmpUnduhBasiStatis(File dir, String namaDasar, File kecuali,
            long kiniMs, java.util.Set<String> aktif) {
        try {
            File[] isi = dir == null ? null : dir.listFiles();
            if (isi == null) {
                return;
            }
            String awalan = namaDasar + ".";
            String kecualiPath = kecuali == null ? "" : kecuali.getAbsolutePath();
            long batas = kiniMs - 10L * 60L * 1000L;
            for (File f : isi) {
                String n = f.getName();
                // Audit 994: penanda gagal ".tmp.gagal" ikut disapu —
                // sebelumnya hanya nama berakhiran ".tmp" yang cocok,
                // jadi penanda versi lama yatim selamanya sesudah
                // versi berikutnya berhasil terpasang. Penanda milik
                // tmp yang dikecualikan (target percobaan berjalan)
                // dan milik tmp yang sedang aktif diunduh TIDAK
                // disapu: penanda itulah yang menahan unduh-ulang zip
                // rusak yang sama pada percobaan berikutnya.
                boolean penandaGagal = n.endsWith(".tmp.gagal");
                String jalurTmpPenanda = penandaGagal
                        ? f.getAbsolutePath().substring(0,
                                f.getAbsolutePath().length() - ".gagal".length())
                        : "";
                if (!n.startsWith(awalan)
                        || (!n.endsWith(".tmp") && !penandaGagal)
                        || f.getAbsolutePath().equals(kecualiPath)
                        || f.getAbsolutePath().equals(kecualiPath + ".gagal")
                        || aktif.contains(f.getAbsolutePath())
                        || (penandaGagal
                                && aktif.contains(jalurTmpPenanda))) {
                    continue;
                }
                try {
                    if (f.isFile() && f.lastModified() < batas) {
                        f.delete();
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void sapuTmpUnduhBasi(File dir, String namaDasar, File kecuali) {
        sapuTmpUnduhBasiStatis(dir, namaDasar, kecuali,
                System.currentTimeMillis(), TMP_UNDUH_AKTIF);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, KunciUnduh> KUNCI_UNDUH =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final Object KUNCI_PETA = new Object();

    private static final class KunciUnduh {
        final Object mutex = new Object();
        int pemakai;
    }

    private static String pathKunciUnduh(File tmp) {
        try {
            return tmp.getCanonicalPath();
        } catch (Exception e) {
            return tmp.getAbsolutePath();
        }
    }

    static Object kunciUnduh(File tmp) {
        String kunci = pathKunciUnduh(tmp);
        synchronized (KUNCI_PETA) {
            KunciUnduh isi = KUNCI_UNDUH.get(kunci);
            if (isi == null) {
                isi = new KunciUnduh();
                KUNCI_UNDUH.put(kunci, isi);
            }
            isi.pemakai++;
            return isi.mutex;
        }
    }

    static void lepasKunciUnduh(File tmp) {
        String kunci = pathKunciUnduh(tmp);
        synchronized (KUNCI_PETA) {
            KunciUnduh isi = KUNCI_UNDUH.get(kunci);
            if (isi == null) {
                return;
            }
            isi.pemakai--;
            if (isi.pemakai <= 0) {
                KUNCI_UNDUH.remove(kunci);
            }
        }
    }

    static void pasangHasilUnduh(File tmp, File out, String expectedSha)
            throws IOException {
        pasangHasilUnduh(tmp, out, expectedSha, null);
    }

    static void pasangHasilUnduh(File tmp, File out, String expectedSha,
            String hexTmpDiketahui) throws IOException {
        Object kunciOut = kunciUnduh(out);
        Object kunciTmp = kunciUnduh(tmp);
        try {
            // Audit 2960: urutan kunci diselaraskan tmp -> out.
            // Jalur unduh binary memegang kunci tmp saat
            // memanggil metode ini; urutan lama (out -> tmp)
            // membuka saling-tunggu untuk pasangan kunci
            // yang sama.
            synchronized (kunciTmp) {
                synchronized (kunciOut) {
                    if (!tmp.isFile()) {

                        if (expectedHexEquals(expectedSha, sha256Hex(out))) {
                            return;
                        }
                        throw new IOException("Berkas unduhan sementara hilang;"
                                + " ulangi unduhan.");
                    }
                    String hexTmp = hexTmpDiketahui != null
                            ? hexTmpDiketahui : sha256Hex(tmp);
                    if (!expectedHexEquals(expectedSha, hexTmp)) {
                        tmp.delete();
                        throw new IOException("Checksum SHA-256 tidak cocok; update dibatalkan.");
                    }
                    fsyncBerkas(tmp);
                    ServerService.gantiAtomik(tmp, out);
                }
            }
        } finally {
            lepasKunciUnduh(tmp);
            lepasKunciUnduh(out);
        }
    }

    interface ShaTarget {
        String ambil(String urlAkhir) throws IOException;
    }

    static ShaTarget shaDariRilis(final Context ctx, final int connectMs, final int readMs,
                                  final String pesanNull, final String[] simpan) {
        return shaDariRilis(ctx, connectMs, readMs, pesanNull, simpan, null, null);
    }

    static ShaTarget shaDariRilis(final Context ctx, final int connectMs, final int readMs,
                                  final String pesanNull, final String[] simpan,
                                  final String urlChecksumSiap,
                                  final HasilChecksum checksumSiap) {
        return new ShaTarget() {
            @Override
            public String ambil(String urlAkhir) throws IOException {
                String urlSha = urlAkhir + ".sha256";
                String hexAset;
                if (checksumSiap != null && checksumSiap.hex != null
                        && urlSha.equals(urlChecksumSiap)) {
                    hexAset = checksumSiap.hex;
                } else {
                    HasilChecksum hasil = fetchChecksumRinci(ctx, urlSha,
                            connectMs, readMs);
                    if (hasil.hex == null) {

                        // Audit 3716: 401 permanen dipisah dari
                        // gangguan sesaat agar inti pesan tak
                        // lagi menyebut rate-limit untuknya.
                        throw new IOException(pesanNull
                                + (hasil.kodeHttp == 401
                                        ? " karena GitHub menolak akses"
                                                + " (HTTP 401, permanen)"
                                                + " - menunggu tak membantu."
                                        : hasil.sementara
                                        ? " karena gangguan jaringan/rate-limit"
                                                + (hasil.kodeHttp > 0
                                                        ? " (HTTP " + hasil.kodeHttp + ")"
                                                        : "")
                                                + " - coba lagi nanti."
                                        : " (aset belum terbit di rilis).")
                                // Audit 1696: tanpa menanam saran di
                                // dalam pesan - perender luar yang
                                // menempelkan saranKoneksi atas rantai
                                // utuhnya (kini tertangkap "belum
                                // terbit"); menanam bawaan di sini
                                // membuatnya tampil dua kali dan salah.
                                + " Update dibatalkan demi keamanan.");
                    }
                    hexAset = hasil.hex;
                }
                // Audit 3452: kanal kedua - hash .sha256 yang
                // sama diambil ulang lewat GitHub API
                // (api.github.com, terpisah dari unduhan artefak
                // di github.com) lalu dicocokkan dengan hash
                // dari aset rilis. Beda -> tolak pemasangan:
                // hash dan artefak selama ini berbagi satu
                // domain kepercayaan (akun repo + token CI
                // penerbit rilis), jadi kompromi sisi penerbit
                // bisa mengganti keduanya secara konsisten dan
                // SHA-256 lolos. Kanal kedua ini BUKAN cosign
                // penuh (butuh infra signing penerbit, di luar
                // cakupan) - ia menutup celah "satu kanal
                // diganti konsisten", bukan kompromi akun
                // penerbit penuh (penyerang yang menguasai
                // akun tetap bisa mengganti kedua kanal).
                // API tak terjangkau (rate-limit / offline
                // sesudah hash aset berhasil diambil) ->
                // dicatat + lanjut dengan hash aset (degradasi
                // eksplisit, bukan diam-diam): menolak update
                // tiap rate-limit akan mematikan update yang
                // sah. Audit 3480: di jalur verifikasi ulang
                // lemparan mismatch ini dibedakan dari tak
                // terjangkau (sentinel SHA_MISMATCH_KANAL) -
                // mismatch terbukti menolak, bukan pin
                // sementara seperti offline.
                String hashApi = shaRilisViaApi(ctx, urlAkhir);
                if (SHA_KANAL_POLA_TAK_COCOK.equals(hashApi)) {
                    // Audit 3704: pola owner/repo tak cocok
                    // (repo mungkin di-rename) dicatat keras,
                    // bukan disamakan tak terjangkau.
                    ServerService.catatLog("[app] PERINGATAN: URL API aset"
                            + " .sha256 tak cocok pola owner/repo"
                            + " tasirin1/tasirin-vaultwarden-host"
                            + " (repo mungkin di-rename) - verifikasi"
                            + " kanal kedua dilewati, hash aset rilis"
                            + " tetap dicek.");
                } else if (hashApi == null) {
                    ServerService.catatLog("[app] Hash .sha256 via GitHub API"
                            + " tak terjangkau/URL latest tanpa versi"
                            + " - verifikasi kanal kedua dilewati"
                            + " (hash aset rilis tetap dicek).");
                } else if (!hashDuaKanalCocok(hashApi, hexAset)) {
                    throw new IOException(HASH_API_TAK_COCOK
                            + " dengan hash .sha256 aset rilis"
                            + " - update ditolak.");
                }
                simpan[0] = hexAset;
                return hexAset;
            }
        };
    }

    // Audit 3452: tag rilis dari URL aset ("/v1.37.3/")
    // untuk ujung tags API; null bila URL tanpa versi
    // (jalur latest) - pemanggil memakai ujung latest.
    static String tagDariUrlAset(String url) {
        if (url == null) {
            return null;
        }
        java.util.regex.Matcher m = POLA_TAG_URL_ASET.matcher(url);
        return m.find() ? "v" + m.group(1) : null;
    }

    // Audit 3452: ujung API GitHub untuk rilis yang
    // memuat aset ini - tags bila versinya terbaca.
    // Audit 3698: URL fallback latest tanpa versi TAK
    // lagi dinilai lewat ujung releases/latest - rilis
    // baru yang terbit di antara unduhan aset dan fetch
    // hash membuat hash kanal kedua milik rilis lain dan
    // unduhan sah dibuang sebagai mismatch. Tanpa tag
    // yang terpin, kanal kedua dilewati + dicatat
    // pemanggil (hash aset rilis tetap dicek); jalur
    // berversi (utama) tetap dua kanal.
    static String urlApiRilis(String urlAset) {
        if (urlAset == null) {
            return null;
        }
        String tag = tagDariUrlAset(urlAset);
        return tag == null ? null : RELEASE_API_TAG + tag;
    }

    // Audit 3452: cari URL API (api.github.com/...
    // /releases/assets/...) untuk satu nama aset di
    // dalam JSON rilis GitHub - murni agar teruji JVM.
    // Pencarian dibatasi ke larik "assets": nama aset
    // bisa disebut juga di badan rilis, dan tiap aset
    // membawa "url" API-nya SEBELUM "name"-nya (url
    // uploader menyusul sesudah nama), jadi URL API
    // aset itu adalah kecocokan "url" TERDEKAT SEBELUM
    // "name" target - bukan kecocokan pertama di
    // dokumen. Tak ketemu -> null (kanal kedua
    // dilewati, bukan gagal).
    // Audit 3721: objek aset (satu elemen larik "assets")
    // yang memuat "name" persis namaAset di tingkat atas
    // objek itu; null bila tak ada atau ganda (ambigu).
    // URL API wajib berasal dari objek INI - pencarian
    // lama mengambil "url" terdekat sebelum "name" di
    // seluruh badan, jadi JSON termanipulasi bisa
    // menunjuk ID aset .sha256 rilis lama repo yang sama
    // dan kanal kedua membandingkan hash lama.
    static String objekAsetDariRilisJson(String json,
            String namaAset) {
        if (json == null || namaAset == null || namaAset.isEmpty()) {
            return null;
        }
        int awalAset = json.indexOf("\"assets\"");
        if (awalAset < 0) {
            return null;
        }
        int buka = json.indexOf('[', awalAset);
        if (buka < 0) {
            return null;
        }
        java.util.regex.Pattern polaNama =
                java.util.regex.Pattern.compile(
                        "\"name\"\\s*:\\s*\""
                                + java.util.regex.Pattern.quote(namaAset)
                                + "\"");
        String dapat = null;
        int i = buka + 1;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == ']') {
                break;
            }
            if (c != '{') {
                i++;
                continue;
            }
            int akhirObjek = akhirObjekJson(json, i);
            if (akhirObjek < 0) {
                return null;
            }
            String objek = json.substring(i, akhirObjek + 1);
            java.util.regex.Matcher cariNama = polaNama.matcher(objek);
            boolean cocok = false;
            while (cariNama.find()) {
                if (kedalamanKurungJson(objek, cariNama.start()) == 1) {
                    cocok = true;
                    break;
                }
            }
            if (cocok) {
                if (dapat != null) {
                    return null;
                }
                dapat = objek;
            }
            i = akhirObjek + 1;
        }
        return dapat;
    }

    // Audit 3721: indeks kurung tutup pasangan kurung
    // buka di posisi awal (sadar string/escape), -1 bila
    // tak seimbang.
    static int akhirObjekJson(String teks, int awal) {
        int dalam = 0;
        boolean dalamString = false;
        for (int i = awal; i < teks.length(); i++) {
            char c = teks.charAt(i);
            if (dalamString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    dalamString = false;
                }
                continue;
            }
            if (c == '"') {
                dalamString = true;
            } else if (c == '{') {
                dalam++;
            } else if (c == '}') {
                dalam--;
                if (dalam == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    // Audit 3721: kedalaman kurung kurawal pada posisi
    // (sadar string/escape); field tingkat atas objek
    // berada di kedalaman 1.
    static int kedalamanKurungJson(String teks, int posisi) {
        int dalam = 0;
        boolean dalamString = false;
        for (int i = 0; i < posisi && i < teks.length(); i++) {
            char c = teks.charAt(i);
            if (dalamString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    dalamString = false;
                }
                continue;
            }
            if (c == '"') {
                dalamString = true;
            } else if (c == '{') {
                dalam++;
            } else if (c == '}') {
                dalam--;
            }
        }
        return dalam;
    }

    // Audit 3721: grup 1 kecocokan pola pertama yang
    // berada di tingkat atas objek, null bila tak ada.
    static String fieldAtasObjekJson(String objek,
            java.util.regex.Pattern pola) {
        java.util.regex.Matcher m = pola.matcher(objek);
        while (m.find()) {
            if (kedalamanKurungJson(objek, m.start()) == 1) {
                return m.group(1);
            }
        }
        return null;
    }

    static String urlApiAsetDariRilisJson(String json, String namaAset) {
        return urlApiAsetDariRilisJson(json, namaAset, null);
    }

    // Audit 3721: tag (bila diketahui) mengikat objek ke
    // rilisnya - browser_download_url di objek yang sama
    // wajib persis .../releases/download/<tag>/<nama>.
    static String urlApiAsetDariRilisJson(String json, String namaAset,
            String tag) {
        String objek = objekAsetDariRilisJson(json, namaAset);
        if (objek == null) {
            return null;
        }
        if (tag != null && !tag.isEmpty()) {
            String unduh = fieldAtasObjekJson(objek,
                    java.util.regex.Pattern.compile(
                            "\"browser_download_url\"\\s*:\\s*\"([^\"]+)\""));
            String harap = "https://github.com/"
                    + "tasirin1/tasirin-vaultwarden-host"
                    + "/releases/download/" + tag + "/" + namaAset;
            if (unduh == null
                    || !unduh.equalsIgnoreCase(harap)) {
                return null;
            }
        }
        // Audit 3557/3606/3704: bentuk URL dikunci persis
        // repos/<owner>/<repo>/releases/assets/<id numerik>
        // milik repo sendiri, kapitalisasi tak peka.
        return fieldAtasObjekJson(objek,
                java.util.regex.Pattern.compile(
                        "\"url\"\\s*:\\s*\"(https://api\\.github\\.com/repos/"
                                + "tasirin1/tasirin-vaultwarden-host"
                                + "/releases/assets/[0-9]+)\"",
                        java.util.regex.Pattern.CASE_INSENSITIVE));
    }

    // Audit 3704/3721: objek aset bernama ini ada tetapi
    // URL API-nya berbentuk sah ber-owner/repo lain -
    // tanda repo di-rename (atau JSON menunjuk repo
    // lain); pemanggil mencatatnya keras alih-alih
    // menyamakannya dengan API tak terjangkau.
    static boolean urlApiAsetPolaTakCocok(
            String json, String namaAset) {
        return urlApiAsetPolaTakCocok(json, namaAset, null);
    }

    static boolean urlApiAsetPolaTakCocok(
            String json, String namaAset, String tag) {
        if (urlApiAsetDariRilisJson(json, namaAset, tag) != null) {
            return false;
        }
        String objek = objekAsetDariRilisJson(json, namaAset);
        if (objek == null) {
            return false;
        }
        return fieldAtasObjekJson(objek,
                java.util.regex.Pattern.compile(
                        "\"url\"\\s*:\\s*\"(https://api\\.github\\.com"
                                + "/repos/[^/\"]+/[^/\"]+"
                                + "/releases/assets/[0-9]+)\"")) != null;
    }

    // Audit 3452: keputusan cocok dua kanal - kedua
    // hash wajib ada dan sama (tak peduli huruf
    // besar/kecil + spasi, seperti expectedHexEquals).
    // Hash API null/kosong berarti kanal kedua tak
    // terjangkau -> false (pemanggil membedakan
    // "tak terjangkau, lewati + catat" dari "beda,
    // tolak" lewat null-nya sendiri, bukan lewat
    // seam ini).
    static boolean hashDuaKanalCocok(String hashApi, String hashAset) {
        if (hashApi == null || hashAset == null) {
            return false;
        }
        if (hashApi.trim().isEmpty() || hashAset.trim().isEmpty()) {
            return false;
        }
        return expectedHexEquals(hashApi, hashAset);
    }

    // Audit 3452: ambil isi berkas .sha256 lewat
    // GitHub API - (1) GET metadata rilis (tags /
    // latest), cari URL API aset .sha256-nya; (2) GET
    // URL itu dengan Accept: application/octet-stream
    // (tanpanya GitHub mengembalikan metadata JSON,
    // bukan isi berkas). Redirect unduhan aset
    // mengikuti allowlist host Github yang sama
    // (objects.githubusercontent.com /
    // github-production-release-asset-*). Gagal di
    // titik mana pun (404 / rate-limit / redirect
    // ditolak / jaringan) -> null: kanal kedua
    // dilewati + dicatat, bukan gagal total.
    static String shaRilisViaApi(Context ctx, String urlAset) {
        try {
            String urlRilis = urlApiRilis(urlAset);
            if (urlRilis == null) {
                return null;
            }
            String namaSha = namaAssetDariUrl(urlAset) + ".sha256";
            HttpURLConnection c = null;
            String json;
            try {
                c = open(ctx, urlRilis, 8000, 8000);
                if (c.getResponseCode() != 200) {
                    return null;
                }
                json = new String(TgBackup.bacaTerbatas(
                        c.getInputStream(), 1024 * 1024),
                        StandardCharsets.UTF_8);
            } finally {
                if (c != null) {
                    c.disconnect();
                }
            }
            String tagRilis = tagDariUrlAset(urlAset);
            String urlApiAset = urlApiAsetDariRilisJson(json, namaSha,
                    tagRilis);
            if (urlApiAset == null) {
                // Audit 3704: bedakan pola tak cocok
                // (rename) dari tak terjangkau.
                return urlApiAsetPolaTakCocok(json, namaSha, tagRilis)
                        ? SHA_KANAL_POLA_TAK_COCOK : null;
            }
            HttpURLConnection a = null;
            try {
                a = openTerima(ctx, urlApiAset, 8000, 8000,
                        "application/octet-stream");
                if (a.getResponseCode() != 200) {
                    return null;
                }
                String badan = new String(TgBackup.bacaTerbatas(
                        a.getInputStream(), 1024 * 1024),
                        StandardCharsets.UTF_8);
                java.util.List<String> baris = pecahBarisChecksum(badan);
                return pindaiHexDariBaris(baris, namaAssetDariUrl(urlAset));
            } finally {
                if (a != null) {
                    a.disconnect();
                }
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    static String unduhKeTmp(Context ctx, String urlAwal, File tmp, String label,
                              int connectMs, int readMs, UrlCadangan cadangan,
                              ShaTarget sha)
            throws IOException {
        return unduhKeTmp(ctx, urlAwal, tmp, label, connectMs, readMs, cadangan, sha, null);
    }

    static String unduhKeTmp(Context ctx, String urlAwal, File tmp, String label,
                              int connectMs, int readMs, UrlCadangan cadangan,
                              ShaTarget sha, CekBatal batal)
            throws IOException {
        final String[] url = {urlAwal};
        final boolean[] fallbackUsed = {false};
        Exception gagal = null;
        int mismatchSha = 0;
        TMP_UNDUH_AKTIF.add(tmp.getAbsolutePath());
        try {
        for (int coba = 1; coba <= MAX_COBA_UNDUH; coba++) {
            try {
                // Audit 3528: nilai ulang tanpa-kuota tiap
                // percobaan, bukan hanya gerbang awal.
                if (!bolehLanjutUnduhOtomatis(
                        Boolean.TRUE.equals(HANYA_TANPA_KUOTA.get()),
                        AutoUpdate.tanpaKuota(ctx))) {
                    throw new IOException("Unduhan otomatis " + label
                            + " ditunda: jaringan berubah metered"
                            + " (kuota) - dilanjutkan saat tanpa kuota.");
                }
                if (dibatalkan(batal)) {
                    throw new IOException(pesanDibatalkan(label));
                }
                String digest;
                Object kunciTmp = kunciUnduh(tmp);
                try {
                    synchronized (kunciTmp) {
                        digest = unduhSatuPercobaan(ctx, url, fallbackUsed, tmp, label,
                                connectMs, readMs, cadangan, batal);
                    }
                } finally {
                    lepasKunciUnduh(tmp);
                }
                if (sha != null) {
                    String harap = sha.ambil(url[0]);
                    // Audit 1509: digest null berarti unduhan ini
                    // lanjutan (Audit 1471 tak meng-hash awalan) —
                    // hash berkas utuhnya dihitung di sini sekali,
                    // kalau tidak resume yang sah selalu dinilai
                    // checksum tak cocok dan tmp-nya dibuang.
                    if (digest == null) {
                        digest = sha256Hex(tmp);
                    }
                    if (!expectedHexEquals(harap, digest)) {

                        mismatchSha++;
                        throw new IOException(mismatchSha >= 2
                                ? "Checksum SHA-256 tidak cocok setelah 2 percobaan;"
                                        + " update dibatalkan (aset rilis mungkin korup)."
                                : "Checksum SHA-256 tidak cocok;"
                                        + " unduhan diulang dari nol.");
                    }
                }
                if (dibatalkan(batal)) {
                    throw new IOException(pesanDibatalkan(label));
                }
                TMP_UNDUH_AKTIF.remove(tmp.getAbsolutePath());
                return digest;
            } catch (IOException e) {
                gagal = e;
                buangParsialRusak(tmp, e);

                // Audit 3452: hash kanal-kedua tak cocok
                // adalah vonis final atas rilis ini, bukan
                // gangguan sesaat - mengulang unduhan (binary
                // / web-vault ~150 MB) 3x hanya mengulang
                // vonis yang sama. Gagal-cepat di sini;
                // buangParsialRusak di atas sudah membuang
                // tmp karena pesan memuat "tidak cocok".
                if (String.valueOf(e.getMessage()).contains(HASH_API_TAK_COCOK)
                        || !bolehCobaLagiUnduh(e) || coba >= MAX_COBA_UNDUH
                        || mismatchSha >= 2) {
                    break;
                }
                if (!tundaCobaLagiUnduh(coba, ctx.getString(R.string.dl_status_retry),
                        label)) {
                    break;
                }
            } catch (Exception e) {
                gagal = e;
                break;
            }
        }
        } finally {
            // Error (mis. OutOfMemoryError) yang lolos dari lingkar coba
            // tidak boleh meninggalkan entri aktif basi: sapuTmpUnduhBasi
            // melewati path yang tercatat aktif, jadi kebocoran di sini
            // membuat tmp yatim tak tersapu seumur proses (Audit 650).
            TMP_UNDUH_AKTIF.remove(tmp.getAbsolutePath());
            // Audit 3642: reservasi ruang dilepas bersama
            // entri aktif, sukses maupun gagal.
            lepasReservasiRuangUnduh(tmp);
        }
        if (gagal instanceof IOException) {
            throw (IOException) gagal;
        }
        throw new IOException(gagal == null ? "koneksi gagal" : String.valueOf(gagal));
    }

    static boolean dibatalkan(CekBatal batal) {
        try {
            return batal != null && batal.dibatalkan();
        } catch (Exception e) {

            return false;
        }
    }

    static final String TANDA_DIBATALKAN = "dibatalkan (Stop ditekan)";

    static String pesanDibatalkan(String label) {
        return "Unduhan " + label + " " + TANDA_DIBATALKAN + " - tidak dilanjutkan.";
    }

    static boolean galatDibatalkan(Exception e) {
        return String.valueOf(e == null ? null : e.getMessage())
                .toLowerCase(Locale.US)
                .contains(TANDA_DIBATALKAN.toLowerCase(Locale.US));
    }

    private static void buangParsialRusak(File tmp, IOException e) {
        try {
            String pesan = String.valueOf(e.getMessage()).toLowerCase(Locale.US);
            if (pesan.contains("parsial") || pesan.contains("kurang")
                    || pesan.contains("terpotong") || pesan.contains("truncat")
                    || pesan.contains("content-range") || pesan.contains("416")
                    || pesan.contains("checksum") || pesan.contains("tidak cocok")
                    || pesan.contains("mismatch") || pesan.contains("corrupt")
                    || pesan.contains("rusak") || pesan.contains("melebihi batas ukuran")) {
                tmp.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private static String unduhSatuPercobaan(Context ctx, String[] url, boolean[] fallbackUsed,
                              File tmp, String label,
                              int connectMs, int readMs, UrlCadangan cadangan,
                              CekBatal batal)
            throws Exception {

        long resumeFrom = 0;
        // Audit 3660: tmp tautan dibuang, bukan di-resume
        // atau ditulisi menembusnya.
        siapkanBerkasTmpAman(tmp);
        try {
            if (tmp.isFile()) {
                resumeFrom = tmp.length();
            } else if (tmp.exists()) {
                try { tmp.delete(); } catch (Exception ignoredDel) { }
            }
        } catch (Exception ignored) {
            resumeFrom = 0;
        }
        HttpURLConnection dl = null;
        try {
            dl = openRange(ctx, url[0], resumeFrom, connectMs, readMs);
            int code = dl.getResponseCode();
            if (code == 404 && cadangan != null && !fallbackUsed[0]) {
                String alt = cadangan.ganti(url[0], code);
                if (alt != null && !alt.equals(url[0])) {
                    dl.disconnect();
                    dl = null;
                    resumeFrom = 0;
                    tmp.delete();
                    url[0] = alt;
                    fallbackUsed[0] = true;
                    dl = open(ctx, url[0], connectMs, readMs);
                    code = dl.getResponseCode();
                }
            }
            if (code == 416 && resumeFrom > 0
                    && totalDariContentRange(
                            dl.getHeaderField("Content-Range")) == resumeFrom) {

                String hexLengkap = sha256Hex(tmp);
                if (hexLengkap != null) {
                    return hexLengkap;
                }
            }
            if (perluResetResume(code, resumeFrom)) {

                dl.disconnect();
                tmp.delete();
                resumeFrom = 0;
                dl = open(ctx, url[0], connectMs, readMs);
                code = dl.getResponseCode();
            }
            if (code == 206 && resumeFrom > 0 && !rangeCocok(dl, resumeFrom)) {

                dl.disconnect();
                tmp.delete();
                resumeFrom = 0;
                dl = open(ctx, url[0], connectMs, readMs);
                code = dl.getResponseCode();
            }
            if (code == 404 && cadangan != null && !fallbackUsed[0]) {
                // Audit 1542: respons KEDUA (hasil buka ulang
                // reset-resume / rentang tak cocok) juga berhak
                // atas URL cadangan — dulu fallback hanya
                // diperiksa pada respons pertama, jadi urutan
                // 200-lalu-404 gagal permanen tanpa mencoba
                // cadangan (dan pesan 404 menutup coba-lagi).
                // Audit 1559: blok ini juga terjangkau dari
                // jalur langsung (blok pertama tak switch)
                // dengan resumeFrom yang bisa > 0 — reset
                // eksplisit seperti blok pertama; tanpa ini
                // switch di sini menghitung done dari nilai
                // basi sesudah tmp dihapus.
                String alt = cadangan.ganti(url[0], code);
                if (alt != null && !alt.equals(url[0])) {
                    dl.disconnect();
                    dl = null;
                    tmp.delete();
                    resumeFrom = 0;
                    url[0] = alt;
                    fallbackUsed[0] = true;
                    dl = open(ctx, url[0], connectMs, readMs);
                    code = dl.getResponseCode();
                }
            }
            if (code == 206 && !rentang206Sah(
                    dl.getHeaderField("Content-Range"), resumeFrom,
                    uraiContentLength(dl.getHeaderField("Content-Length")))) {
                throw new IOException("Respons 206 Content-Range"
                        + " tidak sah untuk unduhan " + label
                        + " - parsial dibuang dan diulang.");
            }
            if (code != 200 && code != 206) {
                throw new IOException("Unduhan gagal (HTTP " + code + ").");
            }
            // Audit 3523: tolak di awal bila sisa ruang tak
            // memuat ukuran nyata aset, bukan gagal di tengah
            // unduh sesudah disk penuh.
            long kebutuhan = kebutuhanUnduh(code,
                    uraiContentLength(dl.getHeaderField("Content-Length")),
                    resumeFrom, batasUnduhUntuk(label));
            File indukTmp = tmp.getParentFile();
            long bebasUnduh = indukTmp == null ? -1
                    : TgBackup.freeBytesSegar(ctx, indukTmp.getAbsolutePath());
            catatRuangTakTerukur(bebasUnduh);
            // Audit 3642: gerbang sekaligus reservasi -
            // kebutuhan unduhan lain yang sedang berjalan
            // ikut dinilai, bukan hanya kebutuhan sendiri.
            if (!cobaReservasiRuangUnduh(tmp, bebasUnduh,
                    kebutuhan)) {
                throw new IOException("Ruang storage tidak memadai untuk unduh "
                        + label + ": butuh " + TgBackup.humanBytes(kebutuhan)
                        + ", sisa " + TgBackup.humanBytes(bebasUnduh)
                        + " - kosongkan dulu lalu ulangi.");
            }
            return salinSambilHash(dl, tmp, code, resumeFrom, label, batal,
                    ctx.getString(R.string.dl_status_progress),
                    ctx.getString(R.string.dl_status_progress_unknown));
        } finally {
            if (dl != null) {
                dl.disconnect();
            }
        }
    }

    static final long BATAS_UNDUH_BINARY = 128L * 1024 * 1024;

    static final long BATAS_UNDUH_SHIM = 8L * 1024 * 1024;

    static final long BATAS_UNDUH_WEBVAULT = 150L * 1024 * 1024;

    static long batasUnduhUntuk(String label) {
        if ("binary".equals(label)) {
            return BATAS_UNDUH_BINARY;
        }
        if ("shim".equals(label)) {
            return BATAS_UNDUH_SHIM;
        }
        if ("web vault".equals(label)) {
            return BATAS_UNDUH_WEBVAULT;
        }
        return 0;
    }

    static boolean unduhanMelebihiBatas(long done, long batas) {
        return batas > 0 && done > batas;
    }

    // Audit 1602: batas waktu TOTAL satu percobaan unduh —
    // timeout baca per panggilan tak menahan koneksi yang
    // menetes pelan selamanya.
    static final long BATAS_WAKTU_UNDUH_MS = 20 * 60_000L;

    static boolean unduhanLewatBatasWaktu(long mulai, long kini, long batasMs) {
        return mulai > 0 && batasMs > 0 && kini - mulai > batasMs;
    }

    static String pesanMelebihiBatas(String label, long batas) {
        return "Unduhan " + label + " melebihi batas ukuran " + batas
                + " byte - unduhan dibatalkan.";
    }

    static String salinSambilHash(HttpURLConnection dl, File tmp, int kodeHttp,
                                  long lanjutDari, String label, CekBatal batal,
                                  String tmplProgres, String tmplProgresTanpaTotal)
            throws IOException {
        long total = panjangKonten(dl);
        if (kodeHttp == 206 && total >= 0) {
            total += lanjutDari;
        }
        long batas = batasUnduhUntuk(label);
        if (unduhanMelebihiBatas(total, batas)) {
            throw new IOException(pesanMelebihiBatas(label, batas));
        }
        java.security.MessageDigest md;
        try {
            md = Util.mdSha256();
        } catch (Exception e) {
            throw new IOException("SHA-256 tidak tersedia: " + e.getMessage());
        }
        long done = lanjutDari;
        // Audit 3660: tmp yang ditukar tautan sesudah cek
        // resume tetap tak ditulisi menembusnya - resume
        // dari tautan yang baru dibuang tak sah.
        if (tautanSimbol(tmp)) {
            if (!siapkanBerkasTmpAman(tmp) || lanjutDari > 0) {
                throw new IOException("Berkas tmp unduhan " + label
                        + " adalah tautan simbol - unduhan dibatalkan.");
            }
        }
        try (InputStream in = dl.getInputStream();
             FileOutputStream fos = new FileOutputStream(tmp,
                     kodeHttp == 206 && lanjutDari > 0)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            long lastReport = done;
            long mulaiSalin = SystemClock.elapsedRealtime();
            while ((n = in.read(buf)) != -1) {
                if (unduhanLewatBatasWaktu(mulaiSalin,
                        SystemClock.elapsedRealtime(), BATAS_WAKTU_UNDUH_MS)) {
                    throw new IOException("Unduhan " + label
                            + " melebihi batas waktu 20 menit - dihentikan.");
                }
                if (dibatalkan(batal)) {

                    throw new IOException(pesanDibatalkan(label));
                }
                fos.write(buf, 0, n);
                md.update(buf, 0, n);
                done += n;
                if (unduhanMelebihiBatas(done, batas)) {
                    throw new IOException(pesanMelebihiBatas(label, batas));
                }
                if (done - lastReport >= 256 * 1024) {
                    lastReport = done;
                    reportDownload(label, done, total, tmplProgres, tmplProgresTanpaTotal);
                }
            }
            try {
                fos.flush();
                fos.getFD().sync();
            } catch (Exception ignoredSync) {
            }
        }
        if (badanTerpotong(done, total)) {

            throw new IOException("Unduhan terputus di " + done + " dari " + total
                    + " byte - dilanjutkan dari titik terakhir.");
        }
        // Audit 1471: unduhan lanjutan tak lagi meng-hash ulang
        // awalan yang sudah ada di berkas (dulu digestPrefix
        // membaca ulang seluruh awalan pada tiap lanjutan). Hex
        // atas data baru saja tak berguna, jadi kembalikan null —
        // pemanggil menghitung hash berkas utuh sekali saat
        // pemasangan (pasangHasilUnduh).
        return lanjutDari > 0 ? null : toHex(md.digest());
    }

    static boolean badanTerpotong(long done, long total) {
        return total >= 0 && done != total;
    }

    private static final long VERSION_TTL_MS = 15 * 60 * 1000L;

    static final long BATAS_BASI_VERSI_MS = 30L * 24L * 3600L * 1000L;

    static boolean cacheVersiMasihLayak(String cached, long cachedAt,
            long kiniElapsed) {
        if (cached == null || cached.isEmpty()) {
            return false;
        }
        if (kiniElapsed < cachedAt) {
            return true;
        }
        return kiniElapsed - cachedAt <= BATAS_BASI_VERSI_MS;
    }
    private static final Object KUNCI_VERSI = new Object();
    private static volatile String sLatestVersion;
    private static volatile long sLatestAt;

    static final long VERSION_GAGAL_TTL_MS = 60_000;
    private static volatile long sLatestGagalAt = 0;

    private static final Object KUNCI_AMBIL_VERSI = new Object();
    private static boolean sLatestMengambil = false;

    static boolean gagalBaruSaja(long kiniElapsed, long gagalAt, long jedaMs) {
        if (gagalAt == 0 || kiniElapsed < gagalAt) {
            return false;
        }
        return kiniElapsed - gagalAt < jedaMs;
    }

    public static String latestVersion(Context ctx) {
        String cached;
        synchronized (KUNCI_AMBIL_VERSI) {
            long now = SystemClock.elapsedRealtime();
            synchronized (KUNCI_VERSI) {
                cached = sLatestVersion;
                if (cached != null && now - sLatestAt < VERSION_TTL_MS) {
                    return cached;
                }

                if (gagalBaruSaja(now, sLatestGagalAt, VERSION_GAGAL_TTL_MS)) {
                    return cacheVersiMasihLayak(cached, sLatestAt, now)
                            ? cached : null;
                }
            }
            if (sLatestMengambil) {
                long batas = now + 25_000;
                while (sLatestMengambil) {
                    long sisa = batas - SystemClock.elapsedRealtime();
                    if (sisa <= 0) {
                        break;
                    }
                    try {
                        KUNCI_AMBIL_VERSI.wait(sisa);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                synchronized (KUNCI_VERSI) {
                    return cacheVersiMasihLayak(sLatestVersion, sLatestAt,
                            SystemClock.elapsedRealtime())
                            ? sLatestVersion : null;
                }
            }
            sLatestMengambil = true;
        }
        try {
            HttpURLConnection conn = null;
            try {
                conn = open(ctx, OFFICIAL_API, 10000, 10000);
                int code = conn.getResponseCode();
                if (code == 200) {
                    String v;
                    try (java.io.InputStream is = conn.getInputStream()) {
                        v = normVersion(extractTag(
                                TgBackup.bacaResponsBatas(is)));
                    }
                    if (v != null && !v.isEmpty()) {
                        synchronized (KUNCI_VERSI) {
                            sLatestVersion = v;
                            sLatestAt = SystemClock.elapsedRealtime();
                        }
                        return v;
                    }
                }

            } catch (Exception ignored) {
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
            long kiniGagal = SystemClock.elapsedRealtime();
            long cachedAt;
            synchronized (KUNCI_VERSI) {
                sLatestGagalAt = kiniGagal;
                cachedAt = sLatestAt;
            }
            return cacheVersiMasihLayak(cached, cachedAt, kiniGagal)
                    ? cached : null;
        } finally {
            synchronized (KUNCI_AMBIL_VERSI) {
                sLatestMengambil = false;
                KUNCI_AMBIL_VERSI.notifyAll();
            }
        }
    }

    public static String tryUpdate(Context ctx) throws Exception {

        String pin = kuncianBinary(ctx);
        return tryUpdateVersi(ctx, (pin == null || pin.isEmpty()) ? null : pin);
    }

    public static String tryUpdateVersi(Context ctx, String versiDiminta) throws Exception {
        return tryUpdateVersiIsi(ctx, versiEksplisitRapi(versiDiminta), true);
    }

    // Audit 3529: target tetap non-eksplisit untuk auto-update
    // - versi yang lolos soak adalah versi yang dipasang,
    // bukan hasil resolve ulang yang bisa rilis lebih baru
    // belum berumur soak. Penjaga anti-downgrade tetap hidup
    // (paksa=false), beda tryUpdateVersi pilihan pengguna.
    public static String tryUpdateTarget(Context ctx, String versiTarget)
            throws Exception {
        return tryUpdateVersiIsi(ctx, versiTarget, false);
    }

    static String targetPasangOtomatis(String versiTarget) {
        return (versiTarget == null || versiTarget.trim().isEmpty())
                ? null : versiTarget.trim();
    }

    private static String tryUpdateVersiIsi(Context ctx, String versiDiminta,
            boolean eksplisit) throws Exception {

        boolean paksa = eksplisit && versiDiminta != null
                && !versiDiminta.isEmpty();
        String latest = (versiDiminta != null && !versiDiminta.isEmpty())
                ? versiDiminta : latestVersion(ctx);
        if (latest == null) {
            throw new IOException("Tidak bisa baca versi terbaru. " + saranKoneksi(null));
        }
        // Audit 2788: lantai versi keras (lihat
        // VERSI_MINIMUM_BINARY).
        if (paksa && versiDiBawahLantai(latest)) {
            throw new IOException("Versi v" + latest + " ditolak: di bawah versi"
                    + " minimum v" + VERSI_MINIMUM_BINARY + ". Versi setua itu"
                    + " mengandung kerentanan yang sudah ditambal upstream.");
        }
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);

        boolean butuhRefresh = ServerService.perluRefreshPatch(
                TgBackup.amanString(sp, ServerService.KEY_BIN_PATCH, ""));
        String sebutan = (paksa || adaKuncianBinary(ctx))
                ? "Sudah versi pilihan: v" : "Sudah versi terbaru: v";
        // binaryVersion tidak dibersihkan saat server berhenti, jadi
        // nilainya hanya boleh dipercaya selagi proses benar-benar
        // berjalan; sesudah Stop, keputusan wajib berdasar berkas di
        // disk (versiFileBinary di bawah), bukan ingatan proses lama
        // (Audit 648).
        String realJalan = ServerService.running
                ? parseBinaryVersion(ServerService.binaryVersion) : null;

        // Audit 3715: tak ada lagi cabang "sudah terbaru"
        // dari versi BERJALAN saja - berkas disk yang
        // terhapus/terganti lama selagi server jalan dulu
        // tak ketahuan sampai restart. Keputusan selalu
        // lewat versi berkas disk di bawah.
        String realBerkas = butuhRefresh ? null : versiFileBinary(ctx);
        // Audit 3399: cabang "sudah terbaru" ketiga yang dulu di
        // bawah (Audit 2853) DIHAPUS - tak pernah tercapai: bila
        // realBerkas berisi, unduhBolehDilewati di bawah sudah
        // memutuskan dengan predikat identik; bila kosong,
        // predikatnya false. Cabang mati itu juga berbahaya laten:
        // ia mengembalikan tanpa menulis penanda KEY_UPDATE_VERSION
        // seperti cabang 1/2. Komentar Audit 2853 dipindah ke sini
        // sebagai penjaga cabang 2.
        // Audit 2853: keputusan "sudah terbaru" di sini wajib
        // berdasar berkas di disk (realBerkas), BUKAN
        // versiSaatIni() yang jatuh ke penanda pref
        // KEY_UPDATE_VERSION / versi bundel - penanda itu bisa
        // menyamai latest padahal binary belum ada sama sekali
        // (instalasi baru) atau sudah diganti manual dengan
        // versi lebih lama/rusak, dan cek update berbohong
        // "sudah terbaru" tanpa mengunduh apa pun.
        if (unduhBolehDilewati(paksa, butuhRefresh, realBerkas, realJalan, latest)) {
            // Audit 3387: penanda dari versi NYATA yang terpasang
            // (berkas bila ada, else yang berjalan) bila lebih
            // baru dari latest - cerminkan Audit 2861.
            String penanda = penandaVersiTerbaru(realBerkas, realJalan, latest);
            sp.edit().putString(ServerService.KEY_UPDATE_VERSION, penanda).apply();
            if (ServerService.running && bandingVersi(realJalan, latest) < 0) {
                return "Binary v" + penanda + " sudah terpasang; mulai ulang server"
                        + " agar dipakai. " + BINARY_UPDATED_MARKER;
            }
            return sebutan + penanda;
        }

        HasilChecksum checksumSiap = null;
        String urlChecksumSiap = null;
        // Audit 3644: aset mislabel yang sudah tercatat
        // tak diunduh penuh lagi - probe SHA saja; aset
        // yang diperbaiki (SHA berubah) dicoba lagi.
        String catatanMislabelBin = TgBackup.amanString(
                sp, KEY_BIN_MISLABEL_FOR, "");
        if (!paksa && !butuhRefresh && !adaKuncianBinary(ctx)
                && catatanMislabelCocok(catatanMislabelBin,
                        latest, realBerkas)) {
            String urlProbeMislabel = binaryAssetUrl(latest,
                    ServerService.ABI) + ".sha256";
            HasilChecksum probeMislabel = fetchChecksumRinci(
                    ctx, urlProbeMislabel, 20000, 20000);
            if (probeMislabel.hex == null
                    || expectedHexEquals(
                            shaCatatanMislabel(catatanMislabelBin),
                            probeMislabel.hex)) {
                return "Build Android v" + latest
                        + " belum tersedia; isi asetnya masih v"
                        + realBerkas + " (mislabel) - binary"
                        + " terpasang tetap dipakai (dicek ulang"
                        + " saat aplikasi dibuka lagi).";
            }
            sp.edit().remove(KEY_BIN_MISLABEL_FOR).apply();
            checksumSiap = probeMislabel;
            urlChecksumSiap = urlProbeMislabel;
        }
        if (!paksa && !butuhRefresh && !adaKuncianBinary(ctx)
                && fallbackTercatatUntuk(latest,
                        TgBackup.amanString(sp, KEY_BIN_FALLBACK_FOR, ""))) {
            long sekarang = System.currentTimeMillis();
            if (dalamJedaCek(TgBackup.amanLong(sp, KEY_CEK_GANGGUAN_AT, 0), sekarang)) {

                return "Cek pembaruan tertunda (jaringan GitHub terganggu); binary"
                        + " rilis sebelumnya tetap dipakai.";
            }
            String urlProbe = binaryAssetUrl(latest, ServerService.ABI) + ".sha256";
            HasilChecksum probe = fetchChecksumRinci(ctx, urlProbe, 20000, 20000);
            if (probe.hex == null) {
                if (probe.sementara) {
                    sp.edit().putLong(KEY_CEK_GANGGUAN_AT, sekarang).apply();
                    return "Cek pembaruan terganggu jaringan; binary rilis sebelumnya"
                            + " tetap dipakai (dicek ulang nanti).";
                }
                return "Build Android v" + latest + " belum tersedia; binary rilis"
                        + " sebelumnya tetap dipakai (dicek ulang saat aplikasi dibuka lagi).";
            }
            checksumSiap = probe;
            urlChecksumSiap = urlProbe;
            sp.edit().remove(KEY_BIN_FALLBACK_FOR)
                    .remove(KEY_BIN_FALLBACK_AT)
                    .remove(KEY_CEK_GANGGUAN_AT).apply();
        }
        File out = new File(ctx.getFilesDir(), "bin/vaultwarden-" + ServerService.ABI);
        String msg = downloadBinaryVersi(ctx, out, latest, null,
                urlChecksumSiap, checksumSiap, paksa);
        sp.edit().putString(ServerService.KEY_BIN_PATCH,
                String.valueOf(ServerService.BIN_PATCH_REV)).apply();
        return msg;
    }

    // Audit 1604: versi hasil deteksi di-cache berdasar sidik
    // berkas — spawn binary 35 MB hanya untuk membaca versinya
    // tak lagi dibayar pada tiap cek saat server berhenti.
    // Audit 2978: sidik cache kini SHA-256 PENUH berkas,
    // bukan ukuran+mtime - berkas yang diganti dengan ukuran
    // dan mtime yang disamakan tidak lagi terbaca sebagai
    // versi lama. Nilai versi_fp lama (format sidik) otomatis
    // tak cocok, cache terbangun ulang sekali. Gerbang ini
    // tidak melemahkan Audit 648 karena yang dipercaya bukan
    // pref mentah, melainkan pref yang terikat isi berkas
    // saat ini.
    static final String KEY_VERSI_FP = "versi_fp";
    static final String KEY_VERSI_FILE = "versi_file";

    static String versiFileBinary(Context ctx) {
        try {
            File berkas = new File(ctx.getFilesDir(),
                    "bin/vaultwarden-" + ServerService.ABI);
            if (berkas == null || !berkas.isFile() || berkas.length() < 1_000_000) {
                return null;
            }
            android.content.SharedPreferences sp = null;
            String sidik = sha256Hex(berkas);
            if (sidik == null) {
                sidik = "";
            }
            try {
                sp = ctx.getSharedPreferences(ServerService.PREFS,
                        Context.MODE_PRIVATE);
                if (!sidik.isEmpty() && sidik.equals(
                        TgBackup.amanString(sp, KEY_VERSI_FP, ""))) {
                    String tercatat = TgBackup.amanString(sp, KEY_VERSI_FILE, "");
                    if (!tercatat.isEmpty()) {
                        return tercatat;
                    }
                }
            } catch (Exception ignored) {
                sp = null;
            }
            // Audit 3479: jangan spawn --version pada
            // binary yang hashnya belum terverifikasi -
            // memo sidik di atas tak menembak berarti isi
            // berkas berubah sejak versi tercatat. Hanya
            // berkas yang hashnya cocok pin tercatat
            // (permanen/sementara) yang boleh dieksekusi
            // untuk membaca versi; selain itu versi tak
            // diketahui (null) dan pemanggil mengunduh
            // ulang terverifikasi.
            String pinVersi = sp == null ? ""
                    : TgBackup.amanString(sp, KEY_BIN_SHA_PIN, "");
            if (pinVersi == null || pinVersi.isEmpty()
                    || !expectedHexEquals(pinVersi, sidik)) {
                return null;
            }
            String versi = detectVersion(ctx, berkas);
            if (versi != null && sp != null && !sidik.isEmpty()) {
                try {
                    sp.edit().putString(KEY_VERSI_FP, sidik)
                            .putString(KEY_VERSI_FILE, versi).apply();
                } catch (Exception ignored) {
                }
            }
            return versi;
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean unduhBolehDilewati(boolean paksa, boolean butuhRefresh,
            String versiBerkas, String versiJalan, String target) {

        if (butuhRefresh) {
            return false;
        }
        if (target == null || target.isEmpty()) {
            return false;
        }
        if (paksa) {
            return versiBerkas != null && !versiBerkas.isEmpty()
                    && versiSamaPersis(versiBerkas, target);
        }
        // Audit 3715: acuan hanya berkas disk - versi
        // berjalan (ingatan proses) tak lagi membuktikan
        // berkas di disk masih ada/utuh.
        return versiMelebihiAtauPersis(versiBerkas, target);
    }

    // Audit 3387: penanda "sudah terbaru" ditulis dari versi
    // NYATA yang terpasang bila lebih baru dari latest
    // (cerminkan Audit 2861 di AutoUpdate). Sama atau lebih
    // lama dari latest -> penanda latest (perilaku lama).
    // Audit 3715: cabang pemanggil kini hanya tercapai
    // lewat berkas disk, jadi acuan berkas yang menentukan.
    static String penandaVersiTerbaru(String versiBerkas, String versiJalan,
            String latest) {
        String terpasang = (versiBerkas != null && !versiBerkas.isEmpty())
                ? versiBerkas : versiJalan;
        if (terpasang != null && !terpasang.isEmpty()
                && bandingVersi(terpasang, latest) > 0) {
            return terpasang;
        }
        return latest;
    }

    static boolean webVaultOtomatisPerluUpdate(String terpasang, String target,
            boolean terkunci) {
        // Audit 788: jalur otomatis web-vault hanya maju — penanda yang
        // sama atau LEBIH BARU dari target (tag latest upstream mundur)
        // tidak memicu unduh, meniru penjaga anti-mundur jalur binary.
        // Bila user mengunci versi (pin), target adalah pilihan eksplisit:
        // selisih apa pun ke arah pin tetap dikejar seperti perilaku lama.
        if (target == null) {
            return false;
        }
        if (terpasang == null || terpasang.isEmpty()) {
            return true;
        }
        if (terkunci) {
            return !versiSamaPersis(terpasang, target);
        }
        // Audit 3645: prerelease terpasang senilai target
        // final wajib ditawari finalnya.
        return versiPerluNaik(terpasang, target);
    }

    // Audit 3568: payload berubah/tak terverifikasi wajib
    // unduh ulang walau penanda versi sudah sama dengan
    // target - dulu cek berkala tak pernah memanggil
    // updateWebVaultInner pada versi sama, jadi payload
    // yang diubah sesudah pasang dinilai terbaru selamanya.
    // Audit 3643: terpasang lebih baru dari target juga
    // wajib diperbaiki - target unduhnya digeser ke versi
    // TERPASANG (targetPerbaikanWv), bukan downgrade ke
    // target dan bukan dibiarkan tersaji berubah.
    static boolean webVaultOtomatisPerluUpdate(String terpasang,
            String target, boolean terkunci, boolean payloadBerubah) {
        if (payloadBerubah) {
            if (terpasang != null && !terpasang.isEmpty()) {
                return true;
            }
            return target != null;
        }
        if (target == null) {
            return false;
        }
        return webVaultOtomatisPerluUpdate(terpasang, target, terkunci);
    }

    // Audit 3643: target efektif perbaikan payload -
    // payload berubah dan terpasang di atas target (atau
    // target tak terbaca) tanpa pin: unduh ulang versi
    // terpasang yang formatnya sah. Pin tetap menang
    // (target pilihan pemilik), payload utuh tak digeser.
    static String targetPerbaikanWv(String terpasang,
            String target, boolean terkunci,
            boolean payloadBerubah) {
        if (!payloadBerubah || terkunci) {
            return target;
        }
        String rapi = normalisasiPinVersi(terpasang);
        if (rapi == null) {
            return target;
        }
        // Audit 3658: versi terpasang dari disk yang
        // melompat jauh di atas target (tanaman 9.9.9
        // melawan latest 1.37.x) bukan versi sah yang
        // diperbaiki - menjadikannya target membuat
        // unduhan 404 lalu zip sah latest ditolak
        // downgrade dari angka karangan itu.
        if (!versiWvMasukAkalTerhadap(rapi, target)) {
            return target;
        }
        // Audit 3645: target prerelease senilai terpasang
        // final juga di bawah terpasang.
        if (target == null || versiPerluNaik(target, rapi)) {
            return rapi;
        }
        return target;
    }

    public static String downloadBinary(Context ctx, File out, CekBatal batal)
            throws Exception {
        return downloadBinaryVersi(ctx, out, versiTargetBinary(ctx), batal);
    }

    private static final java.util.concurrent.locks.ReentrantLock KUNCI_PASANG_GLOBAL =
            new java.util.concurrent.locks.ReentrantLock();

    private static void kunciPasangGlobal(String teksMenunggu) {
        if (!KUNCI_PASANG_GLOBAL.tryLock()) {
            // Audit 990: teks tunggu dari resource pemanggil.
            // Audit 1474: kunci pasang hanya untuk binary — field mesin.
            statusMesin = teksMenunggu;
            // Audit 1602: penantian kini BERBATAS —
            // lock() tanpa batas membuat satu pemasangan yang
            // macet (unduhan menetes tanpa ujung) menggantung
            // semua penunggu selamanya. Habis batas → gagal
            // keras yang terlihat, bukan menggantung.
            // Audit 2601: batas 75 menit — di atas anggaran
            // unduhan sah terlama (20 menit x 3 percobaan)
            // tambah masa pasang, agar pemicu kedua yang sah
            // tak gagal keras di tengah pemasangan sehat.
            boolean terkunci;
            try {
                terkunci = KUNCI_PASANG_GLOBAL.tryLock(75,
                        java.util.concurrent.TimeUnit.MINUTES);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                terkunci = false;
            }
            if (!terkunci) {
                if (teksMenunggu != null
                        && teksMenunggu.equals(statusMesin)) {
                    statusMesin = "";
                }
                throw new IllegalStateException(
                        "Kunci pasang global masih dipegang >75 menit"
                        + " - pemasangan dibatalkan.");
            }
            // Audit 1573: teks tunggu yang kami pasang bisa
            // basi permanen — pemegang sebelumnya
            // membersihkan statusMesin (selesaiUnduhan)
            // SEBELUM melepas kunci, jadi bila set kami
            // mendarat di celah itu tak ada lagi yang
            // membersihkannya. Hapus bila isinya masih
            // persis teks kami.
            if (teksMenunggu != null
                    && teksMenunggu.equals(statusMesin)) {
                statusMesin = "";
            }
        }
    }

    // Audit 1541: jalur pasang binary manual (ServerService)
    // mengunci kunci pasang global yang sama — swap berkas
    // dan penulisan pin-nya tak boleh balapan dengan
    // pemasangan hasil unduhan.
    // Audit 1556: lewat kunciPasangGlobal(teks) agar masa
    // tunggu (bisa bermenit-menit selama unduhan berjalan)
    // memasang teks status yang sama seperti jalur
    // unduhan, bukan menunggu diam-diam.
    static void pasangKunciGlobal(String teksMenunggu) {
        kunciPasangGlobal(teksMenunggu);
    }

    static void lepasKunciGlobal() {
        KUNCI_PASANG_GLOBAL.unlock();
    }

    public static String downloadBinaryVersi(Context ctx, File out, String versi,
                                             CekBatal batal) throws Exception {
        return downloadBinaryVersi(ctx, out, versi, batal, null, null);
    }

    static String downloadBinaryVersi(Context ctx, File out, String versi,
                                      CekBatal batal, String urlChecksumSiap,
                                      HasilChecksum checksumSiap) throws Exception {
        return downloadBinaryVersi(ctx, out, versi, batal,
                urlChecksumSiap, checksumSiap, false);
    }

    static String downloadBinaryVersi(Context ctx, File out, String versi,
                                      CekBatal batal, String urlChecksumSiap,
                                      HasilChecksum checksumSiap,
                                      boolean eksplisit) throws Exception {
        // Unduh + pasang diserialkan global: dua pemicu update bersamaan
        // (bot, Settings, AutoUpdate, Start) dengan target versi berbeda
        // sebelumnya hanya diserialkan pada momen swap, sedangkan
        // metadata (version.txt, KEY_UPDATE_VERSION, status fallback)
        // ditulis sesudahnya di luar kunci — hasil akhir ditentukan
        // thread yang selesai terakhir (Audit 649). Kunci yang sama
        // menutup celah sapuan tmp terhadap pemasangan yang tertunda.
        // ReentrantLock (bukan synchronized) agar penunggu bisa memasang
        // status tunggu yang terlihat user (Audit 656); reentrant per
        // thread sehingga jalur bersarang unduh-binary → unduh-shim
        // pada thread yang sama tetap aman.
        kunciPasangGlobal(ctx.getString(R.string.dl_status_waiting));
        mulaiUnduhan("binary");
        try {
            return downloadBinaryInner(ctx, out, versi, batal,
                    urlChecksumSiap, checksumSiap, eksplisit);
        } finally {
            try {
                selesaiUnduhan("binary");
            } finally {
                KUNCI_PASANG_GLOBAL.unlock();
            }
        }
    }

    // Audit 3039: commit() disengaja di metode ini -
    // cap versi + pin SHA binary unduhan wajib awet
    // di disk sebelum binary dipakai; apply() yang
    // tertunda bisa meninggalkan pin basi.
    @android.annotation.SuppressLint("ApplySharedPref")
    private static String downloadBinaryInner(Context ctx, File out, String diminta,
                                              CekBatal batal, String urlChecksumSiap,
                                              HasilChecksum checksumSiap,
                                              boolean eksplisit) throws Exception {
        String latest = diminta;

        boolean known = latest != null && !latest.isEmpty();

        // Audit 3659: eksplisit ikut melarang fallback.
        boolean bolehFallback = bolehFallbackLatest(eksplisit,
                adaKuncianBinary(ctx));
        String assetUrl = binaryAssetUrl(latest, ServerService.ABI);

        SharedPreferences spBin = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        boolean fallbackTercatat = bolehFallback && known && fallbackBinaryBerlaku(
                latest,
                TgBackup.amanString(spBin, KEY_BIN_FALLBACK_FOR, ""),
                TgBackup.amanLong(spBin, KEY_BIN_FALLBACK_AT, 0),
                System.currentTimeMillis());
        File binDir = out.getParentFile();
        if (binDir != null && !binDir.exists()
                && !binDir.mkdirs() && !binDir.exists()) {
            throw new IOException("Gagal membuat folder binary: " + binDir
                    + " - cek sisa storage & izin Storage, lalu ulangi.");
        }

        try {
            File cekDir = (binDir != null && binDir.exists()) ? binDir : ctx.getFilesDir();
            long bebas = TgBackup.freeBytes(ctx, cekDir.getAbsolutePath());
            // Audit 2855: dulu dilewati diam-diam -
            // kegagalan mengukur ruang harus terlihat
            // agar gagal unduh di storage bermasalah
            // tak tampak seperti gagal jaringan biasa.
            // Audit 3453: kini lewat seam
            // catatRuangTakTerukur (satu teks + satu
            // titik emisi untuk ketiga gerbang).
            catatRuangTakTerukur(bebas);
            // Audit 3377: 0 byte tersedia kini ikut ditolak
            // Audit 3377: (dulu `bebas > 0` meloloskan tepat 0) -
            // Audit 3377: simetris dengan jalur web-vault
            // Audit 3377: `free >= 0` (:3004); -1 tetap lolos
            // Audit 3377: ke log Audit 2855 di atas (gagal ukur,
            // Audit 3377: bukan 0 byte yang terukur).
            if (!ruangKosongCukup(bebas, MIN_FREE_FOR_BINARY)) {
                throw new IOException("Ruang storage kurang dari 50 MB"
                        + " - kosongkan dulu lalu tekan Start lagi.");
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception ignored) {
        }

        if (KernelCompat.legacyPerangkat()) {
            File shimAwal = new File(ctx.getFilesDir(),
                    "bin/" + KernelCompat.SHIM_ASSET);
            if (!shimValid(shimAwal)) {
                try {
                    ensureShimFile(ctx);
                } catch (Exception e) {
                    String m = e.getMessage();
                    throw new IOException(m != null && !m.isEmpty()
                            ? "Shim getrandom gagal: " + m
                            : pesanUjiAsapGagal(
                                    KernelCompat.kernelSekarang(), false));
                }
            }
        }
        File tmp = new File(binDir, namaTmpUnduh(out.getName(), latest));

        sapuTmpUnduhBasi(binDir, out.getName(), tmp);

        final boolean[] pakaiTerbaru = {fallbackTercatat};
        final String[] urlAkhir = {urlAwalUnduhBinary(fallbackTercatat, assetUrl)};
        final String[] shaDapat = {null};
        final String[] hexUnduh = {null};
        final String[] shaTerpasang = {null};
        boolean fallback;
        String asap;
        Object kunciTmpBin = kunciUnduh(tmp);
        synchronized (kunciTmpBin) {
            try {
                try {

                    hexUnduh[0] = unduhKeTmp(ctx, urlAkhir[0], tmp, "binary", 20000, 60000,
                            new UrlCadangan() {
                                @Override
                                public String ganti(String url, int kode) throws IOException {
                                    if (bolehFallback && known && !pakaiTerbaru[0]
                                            && url.equals(urlAkhir[0])) {

                                        pakaiTerbaru[0] = true;
                                        urlAkhir[0] = binaryFallbackUrl();
                                        return urlAkhir[0];
                                    }
                                    throw new IOException(known
                                            ? "Build Android v" + latest + " belum tersedia"
                                                    + saranStabilPrerelease(latest)
                                                    + " (build otomatis ~12 jam). Coba lagi nanti."
                                            : "Release binary Android belum tersedia. Coba lagi nanti.");
                                }
                            },
                            shaDariRilis(ctx, 20000, 60000,
                                    "Verifikasi SHA-256 tidak bisa diambil dari release", shaDapat,
                                    urlChecksumSiap, checksumSiap),
                            batal);
                } catch (IOException e) {

                    if (galatDibatalkan(e)) {
                        throw e;
                    }
                    if (String.valueOf(e.getMessage()).contains("belum tersedia")) {
                        throw e;
                    }
                    throw new IOException(pesanGalatUnduh("Unduh binary", e));
                }
                fallback = pakaiTerbaru[0];

                String expectedSha = shaDapat[0];
                shaTerpasang[0] = expectedSha;
                if (tmp.length() < 1_000_000 || !isElf(tmp)) {
                    tmp.delete();
                    throw new IOException("File update tidak valid.");
                }

                tmp.setReadable(true, true);
                tmp.setExecutable(true, true);

                if (KernelCompat.legacyPerangkat()) {
                    try {
                        ensureShimFile(ctx);
                    } catch (Exception abaikan) {

                    }
                }
                asap = detectVersion(ctx, tmp);
                if (asap == null) {
                    boolean shimAda = shimValid(new File(ctx.getFilesDir(),
                            "bin/" + KernelCompat.SHIM_ASSET));
                    tmp.delete();
                    throw new IOException(pesanUjiAsapGagal(
                            KernelCompat.kernelSekarang(), shimAda));
                }
                // Audit 3450: lantai 1.33.0 dulu hanya
                // ditegakkan pada versi YANG DIMINTA (pin /
                // eksplisit) dan binary cache yang SUDAH ADA
                // - unduhan segar langsung dipasang tanpa
                // membandingkan hasil detectVersion dengan
                // VERSI_MINIMUM_BINARY, jadi binary genuine
                // di bawah lantai (rollback latest / aset
                // lama, SHA-256-nya ASLI) terpasang senyap
                // dan membawa CVE-2025-24364. Tolak SEBELUM
                // pasangHasilUnduh; tmp dibuang supaya tak
                // ada yang memakai berkas rentan itu.
                if (hasilUnduhDiBawahLantai(asap)) {
                    tmp.delete();
                    throw new IOException("Binary v" + asap
                            + " di bawah lantai aman v" + VERSI_MINIMUM_BINARY
                            + " - update ditolak.");
                }
                // Audit 3487: fallback latest yang versi nyatanya
                // lebih lama dari terpasang adalah downgrade
                // senyap - tolak, catat fallback agar probe
                // berikutnya tak mengunduh ulang sia-sia, dan
                // lempar agar AutoUpdate menilainya tertunda
                // (bukan sukses + auto-restart).
                // Audit 3570: gerbang yang sama kini menilai
                // aset non-fallback juga (isi tag mislabel
                // lebih lama dari terpasang) pada jalur
                // non-eksplisit tanpa pin.
                {
                    // Audit 3655: gerbang dinilai di semua
                    // jalur - eksplisit/pin hanya lolos bila
                    // isi persis versi yang diminta.
                    // Audit 3647: acuan anti-downgrade hanya
                    // versi berkas terverifikasi di disk.
                    // Penanda pref KEY_UPDATE_VERSION tanpa
                    // binary (impor config ke STB baru,
                    // binary hilang/rusak) dulu menolak aset
                    // sah yang lebih lama dari penanda dan
                    // perangkat loop tanpa binary tiap Start.
                    String terpasangBin = versiFileBinary(ctx);
                    boolean nyataDowngrade = unduhNyataDowngrade(
                            asap, terpasangBin, latest, eksplisit,
                            adaKuncianBinary(ctx));
                    // Audit 3644: isi sama persis dengan
                    // terpasang (SHA sama dengan pin) di
                    // bawah target tak dipasang ulang;
                    // SHA beda = build baru, tetap jalan
                    // (refresh patch/perbaikan aset).
                    boolean nyataSama = unduhNyataSamaTerpasang(
                            asap, terpasangBin, latest,
                            eksplisit, false)
                            && expectedHexEquals(shaTerpasang[0],
                                    TgBackup.amanString(spBin,
                                            KEY_BIN_SHA_PIN, ""));
                    if (nyataDowngrade || nyataSama) {
                        tmp.delete();
                        if (fallback && known) {
                            spBin.edit().putString(KEY_BIN_FALLBACK_FOR, latest)
                                    .putLong(KEY_BIN_FALLBACK_AT,
                                            System.currentTimeMillis())
                                    .apply();
                        }
                        // Audit 3644: penolakan non-fallback
                        // ikut dicatat dedup, bukan hanya
                        // fallback - siklus berikut cukup
                        // probe SHA, bukan unduh penuh lagi.
                        if (!fallback && known) {
                            spBin.edit().putString(
                                    KEY_BIN_MISLABEL_FOR,
                                    catatanMislabel(latest, asap,
                                            shaTerpasang[0]))
                                    .apply();
                        }
                        throw new IOException(nyataSama
                                ? "Binary v" + terpasangBin
                                        + " sudah terpasang; aset v"
                                        + latest + " belum tersedia"
                                        + " dan isi unduhan masih v"
                                        + asap + " (mislabel) -"
                                        + " unduhan ulang ditolak,"
                                        + " coba lagi nanti."
                                : "Binary v" + terpasangBin
                                        + " sudah terpasang; aset v"
                                        + latest
                                        + " belum tersedia dan isi"
                                        + " unduhan (v" + asap
                                        + ") lebih lama - downgrade"
                                        + " ditolak, coba lagi nanti.");
                    }
                }
                try {
                    pasangHasilUnduh(tmp, out, expectedSha, hexUnduh[0]);
                } catch (IOException e) {
                    try {
                        tmp.delete();
                    } catch (Exception ignored) {
                    }
                    throw e;
                }
            } finally {
                lepasKunciUnduh(tmp);
            }
        }

        out.setReadable(true, true);
        out.setExecutable(true, true);

        if (known) {
            if (fallback) {
                spBin.edit().putString(KEY_BIN_FALLBACK_FOR, latest)
                        .putLong(KEY_BIN_FALLBACK_AT, System.currentTimeMillis())
                        .apply();
            } else {
                spBin.edit().remove(KEY_BIN_FALLBACK_FOR)
                        .remove(KEY_BIN_FALLBACK_AT).apply();
                // Audit 3644: terpasang maju tapi isi aset
                // di bawah target (mislabel) dicatat agar
                // siklus berikut tak mengunduh ulang aset
                // yang sama; mencapai target = catatan
                // dibersihkan.
                if (nyataTakMencapaiTarget(asap, latest)) {
                    spBin.edit().putString(KEY_BIN_MISLABEL_FOR,
                            catatanMislabel(latest, asap,
                                    shaTerpasang[0])).apply();
                } else {
                    spBin.edit().remove(KEY_BIN_MISLABEL_FOR)
                            .apply();
                }
            }
        }
        writeVersionTag(binDir, appVersionName(ctx));

        if (!asap.isEmpty()) {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putString(ServerService.KEY_UPDATE_VERSION, asap).commit();
        }
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_BIN_SHA_PIN,
                            shaTerpasang[0] != null ? shaTerpasang[0] : sha256Hex(out))
                    // Audit 3451: pin dari unduhan ini
                    // terverifikasi terhadap SHA rilis -
                    // penanda sementara / stempel jeda
                    // dari era tanpa-pin ikut dicabut.
                    .remove(KEY_BIN_PIN_SEMENTARA)
                    .remove(KEY_BIN_VERIF_GAGAL_AT)
                    .commit();
        } catch (Exception ignored) {
        }
        ServerService.binaryVersion = "";
        return "Update v" + asap + " terpasang. " + BINARY_UPDATED_MARKER;
    }

    static final String BINARY_UPDATED_MARKER = "[bin-updated]";

    static boolean binaryBerubah(String msg) {
        if (msg == null) {
            return false;
        }
        if (msg.contains(BINARY_UPDATED_MARKER)) {
            return true;
        }
        return msg.startsWith("Update v");
    }

    static String pesanUjiAsapGagal(String kernel, boolean shimAda) {
        return pesanUjiAsapGagal(kernel, shimAda, System.getProperty("os.arch"));
    }

    static String pesanUjiAsapGagal(String kernel, boolean shimAda, String arch) {
        if (KernelCompat.arsitekturTakDidukung(arch)) {
            return "File update tidak valid (gagal uji jalan --version). "
                    + KernelCompat.saranArsitektur(arch);
        }
        if (KernelCompat.isLegacyKernel(kernel == null ? "" : kernel) && !shimAda) {
            return "File update tidak valid (gagal uji jalan --version;"
                    + " shim getrandom belum terpasang)."
                    + " Cek internet lalu tekan Start lagi agar shim ikut terunduh.";
        }
        return "File update tidak valid (gagal uji jalan --version).";
    }

    static boolean shimValid(File f) {
        return f != null && f.exists()
                && f.length() >= KernelCompat.SHIM_MIN_BYTES && isElf(f);
    }

    static final String KEY_SHIM_SHA = "shim_sha256";

    // Audit 2857: penanda pin shim yang dicatat TANPA
    // verifikasi rilis (perangkat offline saat pin
    // pertama lahir) - pin begitu berstatus sementara
    // dan wajib diverifikasi ulang begitu hash rilis
    // bisa diambil.
    static final String KEY_SHIM_PIN_SEMENTARA = "shim_pin_sementara";

    // Audit 3700: stempel kegagalan verifikasi ulang pin
    // sementara shim terakhir - cermin
    // KEY_BIN_VERIF_GAGAL_AT binary: dalamJedaCek
    // (15 menit) supaya Start offline tak mengulang fetch
    // versi + checksum shim di tiap Start.
    static final String KEY_SHIM_VERIF_GAGAL_AT =
            "shim_verif_gagal_at";

    // Audit 3718: stempel cek berkala pin PERMANEN shim -
    // dulu pin permanen tak pernah dibandingkan lagi
    // dengan hash rilis, jadi perbaikan shim tak pernah
    // sampai ke instalasi lama. Cek ulang seminggu sekali
    // (shim berubah sangat jarang) di ensureShimFile.
    static final String KEY_SHIM_CEK_AT = "shim_cek_at";

    static final long JEDA_CEK_SHIM_MS = 7L * 24L * 3600L * 1000L;

    static boolean shimPerluCekBerkala(long cekTerakhir, long kini) {
        if (cekTerakhir <= 0) {
            return true;
        }
        if (kini < cekTerakhir) {
            return cekTerakhir - kini > JEDA_CEK_SHIM_MS;
        }
        return kini - cekTerakhir >= JEDA_CEK_SHIM_MS;
    }

    // Audit 3700: sentinel hash rilis shim tak ada karena
    // aset .sha256 belum terbit (latest terbaca) -
    // dibedakan dari offline/rate-limit (null) supaya log
    // jujur soal sebab pin sementara dipertahankan.
    static final String SHA_SHIM_BELUM_TERBIT =
            "\0shim-belum-terbit";

    static final String KEY_BIN_SHA_PIN = "bin_sha_pin";

    // Audit 3451: penanda pin binary SEMENTARA (cermin
    // KEY_SHIM_PIN_SEMENTARA, Audit 2857) - pin yang
    // dicatat TANPA verifikasi rilis karena hash rilis
    // tak terjangkau saat itu (offline), dan wajib
    // diverifikasi ulang begitu hash rilis bisa diambil.
    static final String KEY_BIN_PIN_SEMENTARA = "bin_pin_sementara";

    // Audit 3451: stempel kegagalan verifikasi ulang pin
    // sementara terakhir - dalamJedaCek (15 menit) supaya
    // Start offline tak mencoba ambil hash rilis di tiap
    // Start; selama jeda, berkas dibandingkan dengan pin
    // sementara (pergantian berkas tetap terdeteksi).
    static final String KEY_BIN_VERIF_GAGAL_AT = "bin_verif_gagal_at";

    // Audit 2786: sidik ukuran+mtime TIDAK lagi
    // dipercaya untuk melewati hash penuh - siapa pun
    // yang mampu mengganti berkas juga mampu menyamakan
    // ukuran + mtime-nya persis. Keputusan integritas
    // binary kini selalu dari SHA-256 penuh terhadap
    // pin tercatat; pref bin_sha_fp lama tak lagi
    // ditulis/dibaca di mana pun.
    // Audit 3451 (FLAG #17 - SAPU KONTRAK): kalimat
    // lama "Pin kosong tetap berarti belum ada pin
    // (jalur Audit 2777: berkas tetap wajib lolos cek
    // versi + smoke test, dan pin tak pernah dicatat
    // dari berkas yang berjalan)" DICABUT - pin kosong
    // kini berarti BELUM TERVERIFIKASI, bukan "lolos":
    // binaryUtuh / binaryUtuhTersidik mengembalikan
    // false bila pin null/kosong (tes
    // binaryUtuh_pinMenentukan + binaryUtuhTersidik_
    // hashPenuhYangMenentukan disapu di commit yang
    // sama). Berkas tanpa pin TAK BOLEH lagi lolos lewat
    // predikat ini - ia wajib lewat satu pintu baru
    // binarySiapDipakai, yang memverifikasi ulang
    // terhadap hash rilis untuk versi terpasang (cermin
    // pola shim Audit 2857): cocok -> pin permanen
    // dicatat; tak cocok -> tolak (unduh ulang
    // terverifikasi); hash tak terjangkau -> pin
    // SEMENTARA dicatat + diverifikasi ulang nanti
    // (bukan diam-diam lolos, dan bukan diberkati
    // selamanya seperti yang dilarang Audit 2777).
    static boolean binaryUtuhTersidik(android.content.SharedPreferences sp,
            File f, String shaPin) {
        return binaryUtuh(f, shaPin);
    }

    static boolean binaryUtuh(File f, String shaPin) {
        if (f == null || !f.isFile()) {
            return false;
        }
        // Audit 3451 (FLAG #17): pin null/kosong kini
        // berarti belum terverifikasi -> false. Dulu
        // true ("belum ada pin") sehingga binary yang
        // tertukar/rusak sebelum pin pertama tercatat
        // tetap dijalankan tiap Start hanya bermodal
        // ELF + smoke test --version.
        if (shaPin == null || shaPin.isEmpty()) {
            return false;
        }
        return expectedHexEquals(shaPin, sha256Hex(f));
    }

    // Audit 3451: hasil putus verifikasi binary tanpa
    // pin tercatat - murni agar teruji JVM. COCOK =
    // hash berkas sama dengan hash rilis versi
    // terpasang; TAK_COCOK = beda (atau hash berkas
    // tak terbaca - fail-closed); TAK_TERJANGKAU =
    // hash rilis tak bisa diperoleh (offline /
    // rate-limit / rilis tak dikenal).
    static final int VERIF_TANPA_PIN_COCOK = 0;
    static final int VERIF_TANPA_PIN_TAK_COCOK = 1;
    static final int VERIF_TANPA_PIN_TAK_TERJANGKAU = 2;

    static int putusVerifikasiTanpaPin(String shaRilis, String shaBerkas) {
        if (shaRilis == null || shaRilis.isEmpty()) {
            return VERIF_TANPA_PIN_TAK_TERJANGKAU;
        }
        if (shaBerkas == null || shaBerkas.isEmpty()) {
            return VERIF_TANPA_PIN_TAK_COCOK;
        }
        return expectedHexEquals(shaRilis, shaBerkas)
                ? VERIF_TANPA_PIN_COCOK : VERIF_TANPA_PIN_TAK_COCOK;
    }

    // Audit 3558: pin sementara tanpa pin HANYA untuk
    // offline murni - tak satu pun kandidat yang hash
    // rilisnya terjangkau. Bila minimal satu hash rilis
    // terjangkau dan tak ada yang cocok, berkas terbukti
    // bukan rilis resmi versi kandidat mana pun: tolak,
    // jangan diberkati pin sementara. Murni agar teruji.
    static boolean bolehPinSementaraTanpaPin(
            boolean adaHashRilisTerjangkau) {
        return !adaHashRilisTerjangkau;
    }

    // Audit 3657: putusan verifikasi ulang pin sementara
    // sesudah semua kandidat dinilai - cocok satu kandidat
    // = permanen; tak cocok tapi minimal satu hash rilis
    // terjangkau = tolak; tak satu pun terjangkau (offline
    // murni) = tunda seperti dulu. Murni agar teruji JVM.
    static int putusVerifikasiPinSementara(boolean adaCocok,
            boolean adaHashRilisTerjangkau) {
        if (adaCocok) {
            return VERIF_TANPA_PIN_COCOK;
        }
        return adaHashRilisTerjangkau
                ? VERIF_TANPA_PIN_TAK_COCOK
                : VERIF_TANPA_PIN_TAK_TERJANGKAU;
    }

    // Audit 3451: ambil SHA-256 binary dari rilis resmi
    // untuk versi TERPASANG (bukan latest) - cermin
    // shaRilisShim; null bila versi tak diketahui atau
    // hash tak terjangkau (offline). Versi terpasang
    // dipakai karena pin kuncian / instal lama bisa
    // berbeda dari latest - hash latest untuk binary
    // 1.37.3 akan selalu tak cocok dan memicu unduh
    // ulang yang tak perlu.
    private static String shaRilisBinaryVersi(Context ctx, String versi) {
        try {
            if (versi == null || versi.isEmpty()) {
                return null;
            }
            String[] wadah = {null};
            shaDariRilis(ctx, 8000, 8000,
                    "Verifikasi SHA-256 tidak bisa diambil dari release",
                    wadah).ambil(binaryAssetUrl(versi, ServerService.ABI));
            return wadah[0];
        } catch (Exception e) {
            // Audit 3480: mismatch kanal kedua terbukti
            // bukan offline - sentinel agar pemanggil
            // menolak, bukan pin sementara.
            return pesanMismatchKanal(e.getMessage())
                    ? SHA_MISMATCH_KANAL : null;
        }
    }

    // Audit 3451: satu pintu verifikasi binary di Start -
    // dipakai ensureBinary sebagai pengganti
    // binaryUtuhTersidik mentah. Pin tercatat (bukan
    // sementara) -> bandingkan hash penuh seperti dulu,
    // tanpa jaringan dan tanpa smoke test tambahan. Pin
    // kosong / pin sementara -> verifikasi ulang
    // terhadap hash rilis (lihat kedua penolong di
    // bawah). Berkas hilang/bukan-berkas -> false.
    static boolean binarySiapDipakai(Context ctx, SharedPreferences sp, File f) {
        if (f == null || !f.isFile()) {
            return false;
        }
        String pin = sp == null ? "" : TgBackup.amanString(sp, KEY_BIN_SHA_PIN, "");
        if (sp == null) {
            return binaryUtuh(f, pin);
        }
        if (pin != null && !pin.isEmpty()) {
            if (TgBackup.amanBoolean(sp, KEY_BIN_PIN_SEMENTARA, false)) {
                return verifikasiPinSementara(ctx, sp, f, pin);
            }
            return binaryUtuhTersidik(sp, f, pin);
        }
        return verifikasiTanpaPin(ctx, sp, f);
    }

    // Audit 3451: binary tanpa pin tercatat - verifikasi
    // ulang terhadap hash rilis untuk versi terpasang
    // (versi dari smoke test --version, bukan latest).
    // COCOK -> pin permanen dicatat, boleh dipakai.
    // TAK_COCOK -> tolak (pemanggil mengunduh ulang
    // terverifikasi). TAK_TERJANGKAU -> pin SEMENTARA
    // dicatat (hash berkas saat ini) + penanda, boleh
    // dipakai SEKALI ini tapi wajib diverifikasi ulang
    // - cermin Audit 2857; pin sementara TIDAK
    // memberkati berkas: pergantian sesudahnya
    // terdeteksi lewat perbandingan pin, dan Start
    // online berikutnya membandingkannya dengan hash
    // rilis. Versi tak terbaca (smoke test gagal) ->
    // tolak: binary yang tak bisa jalan tak perlu
    // diverifikasi hash-nya.
    // Audit 3479: kandidat versi untuk verifikasi
    // tanpa pin TANPA mengeksekusi binary - urutan
    // otoritatif: versi tercatat yang terikat sidik
    // isi berkas ini, penanda versi terpasang, lalu
    // latest. Murni agar teruji JVM.
    static java.util.List<String> versiKandidatTanpaPin(
            String tercatatSidik, String penanda, String latest) {
        java.util.List<String> hasil = new java.util.ArrayList<>();
        for (String v : new String[]{tercatatSidik, penanda, latest}) {
            String bersih = v == null ? "" : v.trim();
            if (!bersih.isEmpty() && !hasil.contains(bersih)) {
                hasil.add(bersih);
            }
        }
        return hasil;
    }

    private static boolean verifikasiTanpaPin(Context ctx, SharedPreferences sp,
            File f) {
        // Audit 3479: hash dulu, eksekusi belakangan -
        // dulu detectVersion men-spawn binary cache
        // SEBELUM hashnya dibandingkan apa pun, jadi
        // binary pengganti sudah jalan sebagai UID
        // aplikasi sebelum ditolak. Kini versi dicari
        // dari catatan (memo sidik / penanda / latest)
        // dan hash berkas dibandingkan hash rilis
        // kandidat itu tanpa menjalankan berkasnya.
        String shaBerkas = sha256Hex(f);
        if (shaBerkas == null || shaBerkas.isEmpty()) {
            ServerService.catatLog("[app] Binary tanpa pin SHA ditolak:"
                    + " hash berkas tak terbaca - diunduh ulang.");
            return false;
        }
        String tercatatSidik = "";
        if (shaBerkas.equals(TgBackup.amanString(sp, KEY_VERSI_FP, ""))) {
            tercatatSidik = TgBackup.amanString(sp, KEY_VERSI_FILE, "");
        }
        String penanda = TgBackup.amanString(
                sp, ServerService.KEY_UPDATE_VERSION, "");
        String latest = null;
        try {
            latest = latestVersion(ctx);
        } catch (Exception ignored) {
        }
        java.util.List<String> kandidat = versiKandidatTanpaPin(
                tercatatSidik, penanda, latest);
        boolean adaHashRilisTerjangkau = false;
        for (int i = 0; i < kandidat.size(); i++) {
            String versi = kandidat.get(i);
            String shaRilis = shaRilisBinaryVersi(ctx, versi);
            if (SHA_MISMATCH_KANAL.equals(shaRilis)) {
                ServerService.catatLog("[app] Binary tanpa pin SHA DITOLAK:"
                        + " hash aset rilis beda dengan hash via GitHub API"
                        + " v" + versi + " - diunduh ulang.");
                return false;
            }
            int putus = putusVerifikasiTanpaPin(shaRilis, shaBerkas);
            if (putus != VERIF_TANPA_PIN_TAK_TERJANGKAU) {
                adaHashRilisTerjangkau = true;
            }
            if (putus == VERIF_TANPA_PIN_COCOK) {
                try {
                    sp.edit().putString(KEY_BIN_SHA_PIN, shaRilis)
                            .remove(KEY_BIN_PIN_SEMENTARA)
                            .remove(KEY_BIN_VERIF_GAGAL_AT)
                            .putString(KEY_VERSI_FP, shaBerkas)
                            .putString(KEY_VERSI_FILE, versi).apply();
                } catch (Exception ignored) {
                }
                ServerService.catatLog("[app] Binary tanpa pin SHA terverifikasi"
                        + " terhadap hash rilis v" + versi + " - pin dicatat.");
                return true;
            }
            if (putus == VERIF_TANPA_PIN_TAK_COCOK && i == 0
                    && tercatatSidik != null
                    && !tercatatSidik.trim().isEmpty()) {
                // Audit 3479: kandidat otoritatif (versi
                // terikat sidik isi ini) hash rilisnya
                // terjangkau tapi beda - bukti penggantian,
                // tolak. Mismatch kandidat penanda/latest
                // saja tak membuktikan apa pun (berkas bisa
                // versi sah lain), jadi tak menolak.
                ServerService.catatLog("[app] Binary tanpa pin SHA DITOLAK:"
                        + " hash tak cocok dengan hash rilis v" + versi
                        + " - diunduh ulang.");
                return false;
            }
        }
        if (!bolehPinSementaraTanpaPin(adaHashRilisTerjangkau)) {
            // Audit 3558: hash rilis kandidat terjangkau
            // tapi tak satu pun cocok - berkas tak dikenal
            // ditolak, bukan diterima pin sementara.
            ServerService.catatLog("[app] Binary tanpa pin SHA DITOLAK:"
                    + " hash tak cocok dengan hash rilis kandidat mana pun"
                    + " - diunduh ulang.");
            return false;
        }
        try {
            sp.edit().putString(KEY_BIN_SHA_PIN, shaBerkas)
                    .putBoolean(KEY_BIN_PIN_SEMENTARA, true).apply();
        } catch (Exception ignored) {
        }
        ServerService.catatLog("[app] Binary tanpa pin SHA dipakai dengan"
                + " pin SEMENTARA (hash rilis tak terjangkau - offline?):"
                + " diverifikasi ulang begitu hash rilis bisa diambil.");
        return true;
    }

    // Audit 3451: pin sementara dari era offline -
    // verifikasi ulang sekarang bila hash rilis bisa
    // diambil (cermin cabang kedua ensureShimFile,
    // Audit 2857). COCOK -> penanda dicabut, pin kini
    // permanen. TAK_COCOK -> tolak (unduh ulang
    // terverifikasi). TAK_TERJANGKAU -> stempel jeda
    // 15 menit dicatat dan berkas dibandingkan dengan
    // pin sementara (pergantian berkas tetap
    // terdeteksi); verifikasi ulang dicoba lagi di
    // Start berikut sesudah jeda.
    private static boolean verifikasiPinSementara(Context ctx,
            SharedPreferences sp, File f, String pin) {
        long kini = System.currentTimeMillis();
        if (dalamJedaCek(TgBackup.amanLong(sp, KEY_BIN_VERIF_GAGAL_AT, 0), kini)) {
            return binaryUtuh(f, pin);
        }
        // Audit 3479: hash dibandingkan pin sementara
        // DULU - berkas yang sudah berganti ditolak
        // tanpa dieksekusi --version. detectVersion di
        // bawah hanya jalan pada berkas yang hashnya
        // persis pin tercatat (isi yang sama dengan
        // yang dulu diterima sementara).
        if (!binaryUtuh(f, pin)) {
            ServerService.catatLog("[app] Binary pin sementara DITOLAK:"
                    + " hash tak cocok dengan pin sementara tercatat"
                    + " - diunduh ulang.");
            return false;
        }
        String versi = detectVersion(ctx, f);
        if (versi == null) {
            ServerService.catatLog("[app] Binary pin sementara ditolak:"
                    + " versi tak terbaca (smoke test --version gagal)"
                    + " - diunduh ulang.");
            return false;
        }
        // Audit 3657: dulu hanya hash rilis versi hasil
        // detectVersion yang dikonsultasikan - binary
        // tanaman yang mencetak versi karangan (1.99.0)
        // tak punya rilis, hashnya dinilai tak terjangkau,
        // dan pin sementara diterima berulang selamanya
        // walau hash latest terjangkau dan tak cocok. Kini
        // kandidat yang sama dengan jalur tanpa pin dinilai
        // semua: versi terdeteksi, penanda terpasang, pin
        // pilihan, lalu latest. Cocok satu = permanen; tak
        // cocok tapi ada yang terjangkau = tolak; offline
        // murni = tunda seperti dulu.
        String shaBerkas = sha256Hex(f);
        String latest = null;
        try {
            latest = latestVersion(ctx);
        } catch (Exception ignored) {
        }
        java.util.List<String> kandidat = versiKandidatTanpaPin(
                versi,
                TgBackup.amanString(sp,
                        ServerService.KEY_UPDATE_VERSION, ""),
                latest);
        String pinPilihan = kuncianBinary(ctx);
        if (pinPilihan != null && !pinPilihan.isEmpty()
                && !kandidat.contains(pinPilihan)) {
            kandidat.add(pinPilihan);
        }
        boolean adaHashRilisTerjangkau = false;
        for (String kandidatVersi : kandidat) {
            String shaRilis = shaRilisBinaryVersi(ctx, kandidatVersi);
            if (SHA_MISMATCH_KANAL.equals(shaRilis)) {
                ServerService.catatLog("[app] Binary pin sementara DITOLAK:"
                        + " hash aset rilis beda dengan hash via GitHub API"
                        + " v" + kandidatVersi + " - diunduh ulang.");
                return false;
            }
            int putusKandidat = putusVerifikasiTanpaPin(
                    shaRilis, shaBerkas);
            if (putusKandidat == VERIF_TANPA_PIN_COCOK) {
                try {
                    sp.edit().putString(KEY_BIN_SHA_PIN, shaRilis)
                            .remove(KEY_BIN_PIN_SEMENTARA)
                            .remove(KEY_BIN_VERIF_GAGAL_AT).apply();
                } catch (Exception ignored) {
                }
                ServerService.catatLog("[app] Pin SHA sementara binary"
                        + " terverifikasi terhadap hash rilis v"
                        + kandidatVersi + " - pin kini permanen.");
                return true;
            }
            if (putusKandidat == VERIF_TANPA_PIN_TAK_COCOK) {
                adaHashRilisTerjangkau = true;
            }
        }
        int putus = putusVerifikasiPinSementara(false,
                adaHashRilisTerjangkau);
        if (putus == VERIF_TANPA_PIN_TAK_COCOK) {
            ServerService.catatLog("[app] Binary pin sementara DITOLAK:"
                    + " hash tak cocok dengan hash rilis kandidat"
                    + " mana pun (versi terdeteksi v" + versi
                    + ") - diunduh ulang.");
            return false;
        }
        try {
            sp.edit().putLong(KEY_BIN_VERIF_GAGAL_AT, kini).apply();
        } catch (Exception ignored) {
        }
        ServerService.catatLog("[app] Verifikasi ulang pin SHA sementara"
                + " tertunda (hash rilis tak terjangkau) - berkas"
                + " dibandingkan dengan pin sementara.");
        return binaryUtuh(f, pin);
    }

    static boolean shimUtuh(File f, String shaTersimpan) {
        if (!shimValid(f)) {
            return false;
        }
        if (shaTersimpan == null || shaTersimpan.isEmpty()) {
            return true;
        }
        return expectedHexEquals(shaTersimpan, sha256Hex(f));
    }

    // Audit 3651: gerbang EKSEKUSI shim (LD_PRELOAD) wajib
    // pin non-kosong yang cocok - shimUtuh mengembalikan
    // true untuk pin kosong (kebutuhan cabang peminangan
    // ensureShimFile), jadi memakainya sebagai gerbang
    // eksekusi memuat shim warisan apa pun yang belum
    // terverifikasi, termasuk sesudah ensureShimFile gagal
    // dan kegagalannya ditelan pemanggil.
    static boolean shimBolehEksekusi(File f, String shaTersimpan) {
        return shaTersimpan != null && !shaTersimpan.isEmpty()
                && shimUtuh(f, shaTersimpan);
    }

    // Audit 2857: ambil SHA-256 shim dari rilis
    // resmi; null bila versi terbaru tak diketahui
    // atau hash tak terjangkau (offline).
    // Audit 3700: klasifikasi kegagalan ambil hash rilis
    // shim dari pesan galatnya - mismatch kanal dan aset
    // belum terbit adalah vonis terbukti, sisanya
    // offline/gangguan (null).
    static String sentinelShaRilisShim(String pesan) {
        if (pesanMismatchKanal(pesan)) {
            return SHA_MISMATCH_KANAL;
        }
        if (pesan != null && pesan.contains("aset belum terbit")) {
            return SHA_SHIM_BELUM_TERBIT;
        }
        return null;
    }

    private static String shaRilisShim(Context ctx) {
        try {
            // Audit 3650: acuan hash mengikuti target soak
            // jalur otomatis (shimVersiVerifikasi), bukan
            // latest belum-soak.
            boolean otomatis = Boolean.TRUE.equals(
                    HANYA_TANPA_KUOTA.get());
            String targetSoak = TARGET_SOAK_OTOMATIS.get();
            String latest = shimVersiVerifikasi(otomatis,
                    targetSoak,
                    otomatis ? null : latestVersion(ctx));
            if (latest == null || latest.isEmpty()) {
                return null;
            }
            String[] wadah = {null};
            shaDariRilis(ctx, 8000, 8000,
                    "Verifikasi SHA-256 tidak bisa diambil dari release",
                    wadah).ambil(shimAssetUrl(latest));
            return wadah[0];
        } catch (Exception e) {
            return sentinelShaRilisShim(e.getMessage());
        }
    }

    // Audit 3700: ambil hash rilis shim dengan jeda cek -
    // selama dalamJedaCek sesudah kegagalan terakhir,
    // fetch jaringan dilewati (null) dan pin sementara
    // dipertahankan; kegagalan baru menstempel jeda,
    // keberhasilan menghapusnya. Aset belum terbit dicatat
    // beda dari offline.
    private static String shaRilisShimBerjeda(
            Context ctx, SharedPreferences sp) {
        long kini = System.currentTimeMillis();
        if (dalamJedaCek(TgBackup.amanLong(
                sp, KEY_SHIM_VERIF_GAGAL_AT, 0), kini)) {
            return null;
        }
        String shaRilis = shaRilisShim(ctx);
        if (shaRilis == null
                || SHA_SHIM_BELUM_TERBIT.equals(shaRilis)) {
            try {
                sp.edit().putLong(KEY_SHIM_VERIF_GAGAL_AT, kini)
                        .apply();
            } catch (Exception ignored) {
            }
            if (SHA_SHIM_BELUM_TERBIT.equals(shaRilis)) {
                ServerService.catatLog("[app] Aset shim .sha256"
                        + " belum terbit di rilis - pin sementara"
                        + " shim dipertahankan, cek ulang sesudah"
                        + " jeda 15 menit.");
                return null;
            }
        } else {
            try {
                sp.edit().remove(KEY_SHIM_VERIF_GAGAL_AT).apply();
            } catch (Exception ignored) {
            }
        }
        return shaRilis;
    }

    public static File ensureShimFile(Context ctx) throws Exception {
        File out = new File(ctx.getFilesDir(), "bin/" + KernelCompat.SHIM_ASSET);
        SharedPreferences sp = ctx.getSharedPreferences(
                ServerService.PREFS, Context.MODE_PRIVATE);
        // Audit 3702: pref shim_sha256 bertipe bukan
        // String (config impor rusak) dulu melempar
        // ClassCastException dari getString mentah ke
        // pemanggil Start; amanString menyembuhkannya
        // jadi kosong seperti pembaca pref lain.
        String shaTersimpan = TgBackup.amanString(
                sp, KEY_SHIM_SHA, "");
        if (shimUtuh(out, shaTersimpan)) {
            if (shaTersimpan == null || shaTersimpan.isEmpty()) {
                // Audit 2857: pasangan lama sebelum pencatatan
                // hash - pin pertama TIDAK boleh memberkati berkas
                // yang ternyata sudah rusak dari era sebelum
                // pencatatan (Audit 633). Bila hash rilis resmi bisa
                // diambil, berkas wajib cocok dengannya; tak cocok
                // -> unduh ulang terverifikasi. Bila hash rilis tak
                // terjangkau (offline), pin berkas saat ini agar
                // Start tak terkunci - TETAPI sebagai pin SEMENTARA:
                // pin itu wajib diverifikasi ulang begitu hash
                // rilis terjangkau.
                String shaRilis = shaRilisShimBerjeda(ctx, sp);
                if (shaRilis != null && !expectedHexEquals(shaRilis, sha256Hex(out))) {
                    downloadShim(ctx, out);
                    if (!shimValid(out)) {
                        throw new IOException("File shim tidak valid (ukuran "
                                + (out.exists() ? out.length() : 0) + " byte).");
                    }
                    return out;
                }
                try {
                    android.content.SharedPreferences.Editor ed =
                            sp.edit().putString(KEY_SHIM_SHA, sha256Hex(out));
                    if (shaRilis == null) {
                        ed.putBoolean(KEY_SHIM_PIN_SEMENTARA, true);
                    } else {
                        ed.remove(KEY_SHIM_PIN_SEMENTARA);
                    }
                    ed.apply();
                } catch (Exception ignored) {
                }
            } else if (TgBackup.amanBoolean(sp, KEY_SHIM_PIN_SEMENTARA, false)) {
                // Audit 2857: pin sementara dari era offline -
                // verifikasi ulang sekarang bila hash rilis
                // bisa diambil; cocok -> penanda dicabut, tak
                // cocok -> unduh ulang terverifikasi.
                String shaRilis = shaRilisShimBerjeda(ctx, sp);
                if (shaRilis != null) {
                    if (!expectedHexEquals(shaRilis, sha256Hex(out))) {
                        downloadShim(ctx, out);
                        if (!shimValid(out)) {
                            throw new IOException("File shim tidak valid (ukuran "
                                    + (out.exists() ? out.length() : 0) + " byte).");
                        }
                        return out;
                    }
                    try {
                        sp.edit().remove(KEY_SHIM_PIN_SEMENTARA)
                                .putLong(KEY_SHIM_CEK_AT,
                                        System.currentTimeMillis())
                                .apply();
                    } catch (Exception ignored) {
                    }
                }
            } else if (shimPerluCekBerkala(TgBackup.amanLong(
                    sp, KEY_SHIM_CEK_AT, 0),
                    System.currentTimeMillis())) {
                // Audit 3718: pin permanen dicek berkala ke
                // hash rilis; beda = shim rilis baru terbit,
                // unduh terverifikasi. Gagal unduh tak
                // menggagalkan Start - shim lama yang utuh
                // tetap dipakai dan cek diulang sesudah jeda
                // gangguan.
                String shaRilis = shaRilisShimBerjeda(ctx, sp);
                if (shaRilis != null
                        && SHA_MISMATCH_KANAL.equals(shaRilis)) {
                    try {
                        sp.edit().putLong(KEY_SHIM_VERIF_GAGAL_AT,
                                System.currentTimeMillis()).apply();
                    } catch (Exception ignored) {
                    }
                } else if (shaRilis != null) {
                    if (!expectedHexEquals(shaRilis, sha256Hex(out))) {
                        try {
                            downloadShim(ctx, out);
                            if (!shimValid(out)) {
                                throw new IOException(
                                        "File shim tidak valid.");
                            }
                            ServerService.catatLog("[app] Shim"
                                    + " getrandom diperbarui ke"
                                    + " rilis terbaru.");
                            return out;
                        } catch (Exception e) {
                            try {
                                sp.edit().putLong(
                                        KEY_SHIM_VERIF_GAGAL_AT,
                                        System.currentTimeMillis())
                                        .apply();
                            } catch (Exception ignored) {
                            }
                            ServerService.catatLog("[app] Shim"
                                    + " rilis baru gagal diunduh ("
                                    + e.getMessage() + ") - shim"
                                    + " lama tetap dipakai.");
                        }
                    } else {
                        try {
                            sp.edit().putLong(KEY_SHIM_CEK_AT,
                                    System.currentTimeMillis())
                                    .apply();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            return out;
        }
        downloadShim(ctx, out);
        if (!shimValid(out)) {
            throw new IOException("File shim tidak valid (ukuran "
                    + (out.exists() ? out.length() : 0) + " byte).");
        }
        return out;
    }

    public static String downloadShim(Context ctx, File out) throws Exception {
        kunciPasangGlobal(ctx.getString(R.string.dl_status_waiting));
        mulaiUnduhan("shim");
        try {
            return downloadShimInner(ctx, out);
        } finally {
            try {
                selesaiUnduhan("shim");
            } finally {
                KUNCI_PASANG_GLOBAL.unlock();
            }
        }
    }

    private static String downloadShimInner(Context ctx, File out) throws Exception {
        boolean otomatis = Boolean.TRUE.equals(HANYA_TANPA_KUOTA.get());
        String targetSoak = TARGET_SOAK_OTOMATIS.get();
        String latest = shimVersiUnduh(otomatis, targetSoak,
                otomatis && targetSoak != null ? null : latestVersion(ctx));
        if (otomatis && (latest == null || latest.isEmpty())) {
            // Audit 3612: tanpa target soak, shim otomatis
            // ditunda - jangan jatuh ke latest belum soak.
            throw new IOException("Unduh shim otomatis ditunda:"
                    + " target rilis hasil soak belum ada.");
        }
        boolean known = latest != null && !latest.isEmpty();
        String assetUrl = shimAssetUrl(latest);
        File binDir = out.getParentFile();
        if (binDir != null && !binDir.exists()
                && !binDir.mkdirs() && !binDir.exists()) {
            throw new IOException("Gagal membuat folder binary: " + binDir
                    + " - cek sisa storage & izin Storage, lalu ulangi.");
        }
        File tmp = new File(binDir, namaTmpUnduh(out.getName(), latest));
        sapuTmpUnduhBasi(binDir, out.getName(), tmp);
        final String[] urlShimAkhir = {assetUrl};
        final String[] shaDapat = {null};
        String hexShim;
        try {
            // Audit 1472: hex hasil unduh kini diteruskan ke
            // pasangHasilUnduh (dulu dibuang — berkas di-hash
            // ulang penuh di sana; meniru jalur binary).
            hexShim = unduhKeTmp(ctx, assetUrl, tmp, "shim", 20000, 30000,
                    new UrlCadangan() {
                        @Override
                        public String ganti(String url, int kode) throws IOException {
                            // Audit 3612: fallback latest dilarang
                            // di jalur otomatis (belum soak).
                            if (!otomatis && known
                                    && !url.startsWith(RELEASE_LATEST_URL)) {

                                urlShimAkhir[0] = RELEASE_LATEST_URL + KernelCompat.SHIM_ASSET;
                                return urlShimAkhir[0];
                            }
                            if (!known) {
                                return null;
                            }
                            throw new IOException("Shim getrandom belum tersedia di rilis v"
                                    + latest + " (build CI ~12 jam). Coba lagi nanti.");
                        }
                    },
                    shaDariRilis(ctx, 20000, 30000,
                            "Verifikasi SHA-256 tidak bisa diambil dari release", shaDapat));
        } catch (IOException e) {
            if (String.valueOf(e.getMessage()).contains("belum tersedia")) {
                throw e;
            }
            throw new IOException(pesanGalatUnduh("Unduh shim", e));
        }

        String expectedSha = shaDapat[0];
        if (tmp.length() < KernelCompat.SHIM_MIN_BYTES || !isElf(tmp)) {
            long ukuran = tmp.length();
            tmp.delete();
            throw new IOException("File shim tidak valid (ukuran " + ukuran + " byte).");
        }

        try {
            pasangHasilUnduh(tmp, out, expectedSha, hexShim);
        } catch (IOException e) {
            try {
                tmp.delete();
            } catch (Exception ignored) {
            }
            throw new IOException("Gagal menyimpan shim: " + e.getMessage());
        }
        out.setReadable(true, true);
        out.setExecutable(true, true);
        try {
            ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_SHIM_SHA, sha256Hex(out))
                    .remove(KEY_SHIM_PIN_SEMENTARA)
                    .remove(KEY_SHIM_VERIF_GAGAL_AT)
                    .putLong(KEY_SHIM_CEK_AT,
                            System.currentTimeMillis()).apply();
        } catch (Exception ignored) {
        }
        return "Shim getrandom terpasang.";
    }

    static int persenUnduhan(String status) {
        if (status == null) {
            return -1;
        }
        int buka = status.lastIndexOf('(');
        int tutup = status.lastIndexOf("%)");
        if (buka < 0 || tutup < 0 || tutup <= buka + 1) {
            return -1;
        }
        String angka = status.substring(buka + 1, tutup).trim();

        if (angka.isEmpty() || angka.length() > 3) {
            return -1;
        }
        for (int i = 0; i < angka.length(); i++) {
            char c = angka.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        try {
            int p = Integer.parseInt(angka);
            return (p >= 0 && p <= 100) ? p : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    static void reportDownload(String label, long done, long total,
                               String tmplTotal, String tmplTanpaTotal) {
        // Audit 990: templat dari resource pemanggil (pola Audit 975).
        // Bentuk akhiran "(N%)" wajib dipertahankan: persenUnduhan
        // mem-parse-nya balik untuk bilah progres UI.
        if (total > 0) {
            int pct = (int) (done * 100 / total);
            if (pct < 0) {
                pct = 0;
            } else if (pct > 100) {
                pct = 100;
            }
            // Templat resource menulis persen sebagai "%%" (idiom
            // String.format); rantai replace tidak melipatnya, jadi
            // lipat di sini — tanpa ini status berakhir "(34%%)" dan
            // persenUnduhan gagal mem-parse-nya (Audit 999).
            catatStatusUnduh(label, tmplTotal.replace("%1$s", label)
                    .replace("%2$s", TgBackup.humanBytes(done))
                    .replace("%3$s", TgBackup.humanBytes(total))
                    .replace("%4$d", String.valueOf(pct))
                    .replace("%%", "%"));
        } else {
            catatStatusUnduh(label, tmplTanpaTotal.replace("%1$s", label)
                    .replace("%2$s", TgBackup.humanBytes(done)));
        }
    }

    private static void writeVersionTag(File binDir, String apkVersion) {
        // Audit 974: satu pintu tulis untuk version.txt — penolong
        // yang sama dengan ServerService (fsync berkas + rename +
        // fsync direktori, kegagalan dilempar), bukan salinan yang
        // lebih lemah. Kegagalan dicatat, bukan ditelan diam-diam;
        // version.txt yang basi terpulihkan sendiri lewat smoke
        // test --version pada start berikutnya.
        try {
            ServerService.writeText(new File(binDir, "version.txt"),
                    apkVersion);
        } catch (Exception e) {
            ServerService.catatLog(
                    "[updater] Gagal menulis version.txt: " + e);
        }
    }

    public static String webVaultFromVersion(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
        String v = TgBackup.amanString(sp, KEY_WV_FROM, "");
        // Audit 3022: penanda di prefs bersifat global
        // sedangkan folder web-vault per-folder-data -
        // sesudah folder data berganti, penanda lama
        // berbohong ke /status, peringatan beda versi,
        // dan penawaran update. Disk adalah kebenaran
        // dasar dengan prioritas yang sama seperti
        // webVaultReady: folder data dulu, lalu salinan
        // internal. Payload ada -> versi dari
        // vw-version.json di dalamnya yang menang; tak
        // ada payload di mana pun -> belum terpasang
        // (null); payload ada tapi versi tak terbaca ->
        // penanda lama sebagai perkiraan terbaik.
        try {
            String dataDir = TgBackup.amanString(
                    sp, ServerService.KEY_DATA_DIR, "");
            // Audit 3723: folder data prefs wajib lewat
            // validasi yang sama dengan pemasang - dataDir
            // lewat symlink induk dulu tak dicek
            // dataDirAman/kanonis, jadi versi payload di
            // ujung symlink dilaporkan tak selaras jalur
            // update yang menolak folder itu.
            dataDir = dataDirWvTervalidasi(dataDir);
            File[] calon = new File[] {
                    new File(dataDir, "web-vault"),
                    new File(ctx.getFilesDir(), "web-vault")};
            boolean adaPayload = false;
            for (File folder : calon) {
                // Audit 3336: folder tautan tak menyumbang
                // Audit 3336: versi-di-disk - vw-version.json
                // Audit 3336: di ujung tautan akan berbohong
                // Audit 3336: ke /status dan auto-update.
                if (wvPayloadBukanTautan(folder)) {
                    adaPayload = true;
                    String diDisk = readWvVersion(
                            new File(folder, "vw-version.json"));
                    if (diDisk != null && !diDisk.isEmpty()) {
                        return diDisk;
                    }
                    // Audit 3282: break lama berhenti di folder
                    // Audit 3282: pertama yang payload-nya tak
                    // Audit 3282: terbaca versinya - padahal folder
                    // Audit 3282: kedua (filesDir/web-vault) bisa
                    // Audit 3282: punya vw-version.json yang sah.
                    // Audit 3282: Lanjut ke calon berikut; penanda
                    // Audit 3282: prefs baru dipakai bila kedua
                    // Audit 3282: folder gagal dibaca.
                    continue;
                }
            }
            if (!adaPayload) {
                return null;
            }
        } catch (Exception ignored) {
        }
        return (v == null || v.isEmpty()) ? null : v;
    }

    static boolean wvBedaVersiServer(String penanda, String versiServer) {
        if (penanda == null || penanda.trim().isEmpty()) {
            return false;
        }
        if (versiServer == null || versiServer.trim().isEmpty()) {
            return false;
        }
        return !versiCocok(penanda, versiServer);
    }

    @SuppressWarnings("deprecation")
    public static String appVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    static final String WV_UPDATED_MARKER = "[wv-updated]";

    public static boolean webVaultReady(Context ctx, String dataDir) {
        try {
            // Audit 3336: folder tautan diperlakukan seolah
            // Audit 3336: web-vault tak terpasang - keenam situs
            // Audit 3336: pemanggil lalu menawarkan unduh.
            if (dataDir != null && wvPayloadBukanTautan(new File(dataDir, "web-vault"))) {
                return true;
            }
            return ctx != null && wvPayloadBukanTautan(new File(ctx.getFilesDir(), "web-vault"));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean wvPayloadAda(File targetDir) {
        if (targetDir == null) {
            return false;
        }
        File idx = new File(targetDir, "index.html");
        // Audit 3354: index.html berupa tautan tak dihitung
        // Audit 3354: "ada" - isFile() mengikuti tautan, dan
        // Audit 3354: tautanSimbol hanya menilai komponen
        // Audit 3354: terakhir, jadi folder tautan (#3317)
        // Audit 3354: tetap "ada" di sini seperti sebelumnya.
        return idx.isFile() && idx.length() > 0 && !tautanSimbol(idx);
    }

    // Audit 3132: payload web-vault hanya boleh disajikan
    // bila versinya tidak di bawah lantai aman - simetris
    // dengan cacheSesuaiPin jalur binary (Audit 3076).
    // Versi tak terbaca (null) lolos seperti pola
    // versiDiBawahLantai - lantai hanya menolak versi
    // yang TERBUKTI di bawahnya.
    static boolean wvPayloadSesuaiLantai(File targetDir) {
        // Audit 3317: folder web-vault yang berupa symlink tak
        // Audit 3317: boleh disajikan - isFile() mengikuti tautan,
        // Audit 3317: jadi payload di luar folder data (atau di
        // Audit 3317: luar storage app) akan tersaji sebagai
        // Audit 3317: web-vault. tautanSimbol gagal-tertutup (kanon
        // Audit 3317: tak terbaca -> true).
        if (tautanSimbol(targetDir)) {
            return false;
        }
        if (!wvPayloadAda(targetDir)) {
            return false;
        }
        // Audit 3354: vw-version.json berupa tautan tak boleh
        // Audit 3354: dipercaya - readWvVersion menolaknya
        // Audit 3354: (null), tapi null LOLOS lantai
        // Audit 3354: (versiDiBawahLantai(null) false, :3565),
        // Audit 3354: jadi tanpa cek eksplisit ini lantai
        // Audit 3354: tetap dilewati persis seperti Dampak 1
        // Audit 3354: issue; gagal-tertutup bila versinya
        // Audit 3354: tak bisa dipercaya. Berkas yang hilang
        // Audit 3354: (bukan tautan) tetap lolos seperti dulu.
        if (tautanSimbol(new File(targetDir, "vw-version.json"))) {
            return false;
        }
        String v = readWvVersion(new File(targetDir, "vw-version.json"));
        return !versiDiBawahLantai(v);
    }

    // Audit 3627: gerbang penyajian server wajib menilai
    // sidik payload tercatat juga, bukan hanya lantai
    // versi - payload yang diubah aplikasi lain di folder
    // data bersama tak boleh tersaji pada origin vault
    // hanya karena Start mendahului cek update. Garis
    // dasar kosong/tak terbaca = belum terverifikasi =
    // tak disajikan (fail-closed, selaras Audit 3568);
    // pemulihan lewat 'Update Web Vault' terverifikasi.
    static boolean wvPayloadBolehSaji(File targetDir,
            String sidikTercatat) {
        return wvPayloadSesuaiLantai(targetDir)
                && !payloadWvBerubah(sidikTercatat,
                        sidikPayloadWv(targetDir));
    }

    // Audit 3336: payload dihitung "ada" hanya bila
    // Audit 3336: foldernya BUKAN tautan simbol - isFile()
    // Audit 3336: mengikuti tautan, jadi wvPayloadAda saja
    // Audit 3336: membohongi jalur keputusan (versi-di-disk,
    // Audit 3336: webVaultReady, pemulihan .bak saat Start).
    // Audit 3336: Beda dengan wvPayloadSesuaiLantai: lantai
    // Audit 3336: versi SENGAJA tak dicek di sini - payload
    // Audit 3336: nyata di bawah lantai tetap "ada", supaya
    // Audit 3336: logika versi-di-disk (Audit 978/3190) tak
    // Audit 3336: berubah; yang ditolak hanya tautan.
    // Audit 3354: index.html tautan ikut ditolak di sini
    // Audit 3354: lewat wvPayloadAda - vw-version.json
    // Audit 3354: tautan saja TIDAK menolak: index nyata
    // Audit 3354: berarti payload ada, versinya saja yang
    // Audit 3354: tak dipercaya (readWvVersion null).
    static boolean wvPayloadBukanTautan(File targetDir) {
        return !tautanSimbol(targetDir) && wvPayloadAda(targetDir);
    }

    // Audit 3343: penilai penyebab penolakan web-vault -
    // Audit 3343: satu pintu supaya kedua situs log di
    // Audit 3343: ServerService mendiagnosis sebab yang
    // Audit 3343: sama: tautan berisi payload vs versi di
    // Audit 3343: bawah lantai. Tautan didahulukan - versi
    // Audit 3343: di ujung tautan tak bisa dipercaya, dan
    // Audit 3343: tautan tanaman itu peristiwa keamanan,
    // Audit 3343: bukan versi usang. Dipakai hanya untuk
    // Audit 3343: pesan log; penyajian tetap diputuskan
    // Audit 3343: wvPayloadSesuaiLantai.
    static boolean wvDitolakKarenaTautan(File targetDir) {
        if (targetDir == null) {
            return false;
        }
        // Audit 3354: tautan level BERKAS ikut dihitung -
        // Audit 3354: index.html / vw-version.json tautan
        // Audit 3354: membuat wvPayloadAda/readWvVersion
        // Audit 3354: menolak, jadi rumus lama (tautan
        // Audit 3354: folder + wvPayloadAda) akan diam dan
        // Audit 3354: log jatuh ke "di bawah lantai" yang
        // Audit 3354: bohong. Gerbangnya tetap payload ada
        // Audit 3354: bila tautan diikuti (semantik lama
        // Audit 3354: wvPayloadAda), supaya tautan gantung
        // Audit 3354: di folder kosong tak diklaim tertolak.
        File idx = new File(targetDir, "index.html");
        boolean adaIkutTautan = idx.isFile() && idx.length() > 0;
        return adaIkutTautan
                && (tautanSimbol(targetDir) || tautanSimbol(idx)
                        || tautanSimbol(new File(targetDir, "vw-version.json")));
    }

    public static String updateWebVault(Context ctx) throws Exception {
        return updateWebVaultVersiIsi(ctx, versiTargetWebVault(ctx), false);
    }

    // Audit 3529: cermin tryUpdateTarget jalur web-vault.
    public static String updateWebVaultTarget(Context ctx, String versiTarget)
            throws Exception {
        return updateWebVaultVersiIsi(ctx,
                targetPasangOtomatis(versiTarget), false);
    }

    // Audit 3400: "" berarti "Terbaru" sama seperti null - bukan
    // versi eksplisit. Dipakai updateWebVaultVersi agar "" tak
    // lolos sebagai eksplisit dan tak dipakai harfiah sebagai
    // latest di hilir.
    static String versiEksplisitRapi(String versi) {
        if (versi == null || versi.trim().isEmpty()) {
            return null;
        }
        String normal = normVersion(versi);
        return normal == null || normal.isEmpty()
                ? versi.trim() : normal;
    }

    static String versiWebVaultRapi(String versi) {
        return versiEksplisitRapi(versi);
    }

    public static String updateWebVaultVersi(Context ctx, String versi) throws Exception {
        // Audit 3280: versi == null berarti "Terbaru", bukan versi
        // yang diminta - jangan tandai eksplisit, supaya penjaga
        // Audit 3190 (terpasang >= latest -> "sudah terbaru" tanpa
        // unduh ~150 MB) tetap berlaku. Kedua pemanggil bisa
        // mengirim null: dialog versi Settings ("Terbaru") dan
        // /webvault tanpa argumen (normalisasiPinVersi("") = null).
        // Audit 3400: "" juga berarti "Terbaru". Saran issue
        // (eksplisit = versi != null && !versi.isEmpty()) saja
        // tak cukup: latest = diminta != null ? diminta :
        // latestVersion(ctx) di hilir akan memakai "" harfiah
        // hingga zipUrl ".../v/web-vault.zip" -> 404. Karena itu
        // "" dinormalisasi ke null di sini agar "" berperilaku
        // persis seperti null di semua jalur hilir. Tak ada
        // pemanggil yang mengirim "" hari ini (semua
        // menormalisasi ke null), jadi perilaku lama tak berubah.
        String rapi = versiWebVaultRapi(versi);
        return updateWebVaultVersiIsi(ctx, rapi, rapi != null);
    }

    // Audit 3190: varian eksplisit (versi dipilih pengguna/bot)
    // selalu pasang versi diminta termasuk downgrade - seperti
    // tryUpdateVersi jalur binary (paksa). Jalur non-eksplisit
    // (updateWebVault, target = pin/latest) meneruskan bendera
    // ke updateWebVaultInner agar penjaga "terpasang >= target"
    // bisa membedakan keduanya.
    private static String updateWebVaultVersiIsi(Context ctx, String versi,
            boolean eksplisit) throws Exception {
        // Audit 3048: lantai versi #2788 berlaku juga
        // untuk web-vault - separuh janji lantai yang
        // hilang di Settings: jalur binary menolak versi
        // di bawah lantai, jalur web-vault dulu memasang
        // versi berapa pun dari daftar/ketikan manual.
        // Penegakan di titik ini (bukan di predikat
        // webVaultOtomatisPerluUpdate) agar semua
        // pemanggil - Settings maupun otomatis - tertutup.
        if (versiDiBawahLantai(versi)) {
            throw new java.io.IOException("Versi web-vault " + versi
                    + " di bawah lantai aman " + VERSI_MINIMUM_BINARY
                    + " - update ditolak.");
        }
        // Audit 2856: pola kunci yang sama dengan jalur
        // binary (Audit 2601) - dulu synchronized tanpa
        // batas: pemanggil kedua menggantung tanpa teks
        // tunggu sampai unduh pertama selesai.
        if (!KUNCI_UPDATE_WV.tryLock()) {
            // Audit 3283: teks tunggu web-vault ke slot web-vault,
            // bukan statusMesin (Audit 1474 memisah slot per jenis)
            // - dulu teks ini menimpa status binary yang sedang
            // berjalan dan slot web-vault tetap kosong.
            String teksTunggu = ctx.getString(R.string.dl_status_waiting);
            statusWebVault = teksTunggu;
            boolean terkunci;
            try {
                terkunci = KUNCI_UPDATE_WV.tryLock(75,
                        java.util.concurrent.TimeUnit.MINUTES);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                terkunci = false;
            }
            if (!terkunci) {
                // Audit 3283: cermin kunciPasangGlobal (Audit 1573)
                // - bersihkan bila isinya masih persis teks kami,
                // supaya teks tunggu tak basi permanen sesudah
                // lempar timeout 75 menit.
                if (teksTunggu != null
                        && teksTunggu.equals(statusWebVault)) {
                    statusWebVault = "";
                }
                throw new java.io.IOException("Update web-vault lain tak"
                        + " kunjung selesai (lebih dari 75 menit)"
                        + " - update dibatalkan.");
            }
            // Audit 3283: cermin Audit 1573 - pemegang sebelumnya
            // membersihkan status (selesaiUnduhan) SEBELUM melepas
            // kunci, jadi bila set kami mendarat di celah itu tak
            // ada lagi yang membersihkannya. Hapus bila isinya
            // masih persis teks kami.
            if (teksTunggu != null
                    && teksTunggu.equals(statusWebVault)) {
                statusWebVault = "";
            }
        }
        try {
            mulaiUnduhan("web vault");
            try {
                return updateWebVaultInner(ctx, versi, eksplisit);
            } finally {
                selesaiUnduhan("web vault");
            }
        } finally {
            KUNCI_UPDATE_WV.unlock();
        }
    }

    // Audit 3717: cap mengikuti versi NYATA staging yang
    // baru terpasang, bukan tag yang diminta - latest null
    // (fetch gagal tapi unduhan URL-terbaru sukses) dulu
    // menghasilkan cap null sehingga KEY_WV_FROM lama tak
    // pernah diperbarui. Tag hanya cadangan bila versi
    // nyata tak terbaca, dan fallback tanpa versi nyata
    // tetap null (pemanggil membaca disk).
    static String versiWvUntukCap(String latest, boolean fallback,
            String versiNyata) {
        String nyata = normVersion(versiNyata);
        if (nyata != null && !nyata.isEmpty()) {
            return nyata;
        }
        return (latest != null && !fallback) ? latest : null;
    }

    // Audit 3720: entri zip yang dilewati filter wajib
    // diinflasi-dibuang TERHITUNG ke batas dekompresi
    // yang sama seperti entri ditulis (cermin Audit 3498
    // restore) - closeEntry() polos menginflasi entri
    // terlarang raksasa tanpa batas dan CPU habis di
    // sana. Mengembalikan total inflasi baru.
    static long lewatiEntriZipWv(java.io.InputStream in, byte[] buf,
            long totalInflasi, int jumlahEntri)
            throws java.io.IOException {
        int len;
        while ((len = in.read(buf)) != -1) {
            totalInflasi = Util.tambahUkuranUnzip(totalInflasi, len,
                    Util.BATAS_UNZIP_WEBVAULT, jumlahEntri,
                    Util.BATAS_JUMLAH_ENTRI);
        }
        return totalInflasi;
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    // Audit 1645: total ukuran terdeklarasi semua entri zip
    // yang akan ditulis (dari direktori pusat zip), agar
    // kebutuhan ruang ekstrak bisa dicek SEBELUM ekstrak
    // mulai. -1 bila zip tak terbaca atau ada entri yang
    // ukurannya tak diketahui.
    static long totalUkuranEntriZip(File zip, long[] jumlahOut) {
        long total = 0;
        long jumlah = 0;
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!amanEntriZip(e.getName())) {
                    continue;
                }
                // Audit 3719: entri direktori ikut dihitung
                // untuk overhead inode gerbang ruang.
                jumlah++;
                if (e.isDirectory()) {
                    continue;
                }
                long u = e.getSize();
                if (u < 0) {
                    return -1;
                }
                total += u;
                if (total > Util.BATAS_UNZIP_WEBVAULT) {
                    return total;
                }
            }
        } catch (Exception e) {
            return -1;
        }
        if (jumlahOut != null && jumlahOut.length > 0) {
            jumlahOut[0] = jumlah;
        }
        return total;
    }

    // Peringatan lint ApplySharedPref ditekan dengan
    // sengaja: cap versi web-vault yang ditulis metode
    // ini (KEY_WV_FROM/SHA/FALLBACK_FOR) wajib awet di
    // disk bersamaan dengan berkas yang baru ditukar -
    // commit(), bukan apply(), agar catatan versi tak
    // pernah tertinggal dari isi folder web-vault.
    @android.annotation.SuppressLint("ApplySharedPref")
    private static String updateWebVaultInner(Context ctx, String diminta,
            boolean eksplisit) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS, Context.MODE_PRIVATE);
        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR, ServerService.dataDirBawaanSegar());

        // Audit 3649: validasi satu pintu dengan vonis
        // sidik (dataDirWvTervalidasi).
        dataDir = dataDirWvTervalidasi(dataDir);

        File dataFolder = new File(dataDir);
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            throw new IOException("Gagal membuat folder data: " + dataDir);
        }
        if (!dataFolder.canWrite()) {
            throw new IOException("Folder data tidak bisa ditulis: " + dataDir
                    + " - beri izin Storage/Semua file, lalu ulangi.");
        }

        File targetDir = new File(dataFolder, "web-vault");

        String latest = diminta != null ? diminta : latestVersion(ctx);

        File tmpZip = new File(dataFolder, namaTmpUnduh("web-vault.zip", latest));

        sapuTmpUnduhBasi(dataFolder, "web-vault.zip", tmpZip);

        // Audit 3336: folder tautan diperlakukan seolah
        // Audit 3336: web-vault tak terpasang - wvExists false
        // Audit 3336: menghalau "sudah versi terbaru" dan
        // Audit 3336: vw-version.json tautan tak menimpa
        // Audit 3336: penanda; update berjalan dan swap
        // Audit 3336: mengganti tautan dengan berkas nyata.
        boolean wvExists = wvPayloadBukanTautan(targetDir);
        String installed = TgBackup.amanString(sp, KEY_WV_FROM, "");
        // Audit 3658: penanda pref sebelum ditimpa versi
        // disk - acuan tepercaya bila payload berubah.
        String penandaPrefWv = installed;
        // Audit 978: penanda bersifat global dan bisa tak selaras
        // dengan folder data aktif (folder diganti pengguna, atau
        // proses mati antara swap dan commit penanda) — isi disk
        // folder aktif yang menang dan penanda diselaraskan ke sana.
        // Audit 3376: versi di disk tak terbaca (vw-version.json
        // Audit 3376: tautan/hilang/rusak) - pref KEY_WV_FROM tak
        // Audit 3376: boleh dipercaya sebagai "sudah terbaru";
        // Audit 3376: update tetap dicek ke server (unduhan
        // Audit 3376: terverifikasi SHA-256), bukan dibatalkan
        // Audit 3376: diam-diam oleh gerbang di bawah.
        boolean versiWvTakTerbaca = false;
        String versiDiskWv = null;
        if (wvExists) {
            String diDisk = readWvVersion(new File(targetDir, "vw-version.json"));
            versiDiskWv = diDisk;
            if (diDisk == null) {
                versiWvTakTerbaca = true;
            }
            if (diDisk != null && !versiSamaPersis(diDisk, installed)) {
                installed = diDisk;
                // Audit 3658: sinkron penanda pref ditunda
                // sampai sidik payload dinilai di bawah -
                // versi disk tanaman tak boleh meracuni
                // penanda tepercaya sebelum terbukti utuh.
            }
        }
        // Audit 3647: acuan anti-downgrade/dedup mislabel
        // dari disk saja, bukan penanda pref.
        String acuanWv = acuanTerpasangWv(wvExists, versiDiskWv);

        // Audit 3488: integritas payload diverifikasi sebelum
        // vonis "sudah terbaru" - payload yang diubah/dipalsukan
        // versinya sesudah pasang tak boleh dinilai terbaru.
        // Berubah = perlakukan seperti versi tak terbaca:
        // gerbang sudah-terbaru/anti-downgrade dilewati dan
        // unduhan terverifikasi SHA berjalan.
        // Audit 3568: instalasi lama tanpa sidik tercatat tak
        // lagi diberkati garis dasar apa adanya - payloadnya
        // belum pernah dibandingkan ke SHA zip rilis, jadi
        // payloadWvBerubah memvonis berubah dan unduhan
        // terverifikasi sekali yang menjadi garis dasarnya.
        boolean payloadBerubahWv = false;
        if (wvExists) {
            String sidikTercatat = TgBackup.amanString(
                    sp, KEY_WV_PAYLOAD_SHA, "");
            String sidikKini = sidikPayloadWv(targetDir);
            if (payloadWvBerubah(sidikTercatat, sidikKini)) {
                ServerService.catatLog("[app] Web-vault: sidik payload"
                        + " berubah/belum terverifikasi - unduh ulang"
                        + " terverifikasi.");
                versiWvTakTerbaca = true;
                payloadBerubahWv = true;
            }
        }
        if (payloadBerubahWv) {
            // Audit 3658: gerbang titik-pasang dan target
            // perbaikan menilai penanda tepercaya, bukan
            // versi disk tanaman; penanda yang ikut tak
            // masuk akal terhadap target dibuang acuannya.
            acuanWv = acuanTerpasangWvTepercaya(wvExists,
                    penandaPrefWv, versiDiskWv, true);
            if (!versiWvMasukAkalTerhadap(acuanWv, latest)) {
                acuanWv = "";
            }
            installed = acuanWv;
        } else if (wvExists && versiDiskWv != null
                && !versiSamaPersis(versiDiskWv, penandaPrefWv)) {
            // Audit 978/3658: payload terbukti utuh - versi
            // disk menang dan penanda diselaraskan ke sana.
            sp.edit().putString(KEY_WV_FROM, versiDiskWv).apply();
        }
        // Audit 3643: payload berubah di atas target
        // diperbaiki dengan mengunduh ulang versi
        // terpasang, bukan downgrade ke target (yang
        // ditolak anti-downgrade staging sesudah unduh
        // penuh) dan bukan dibiarkan. Jalur eksplisit
        // tetap memasang versi yang diminta pemilik.
        if (!eksplisit && payloadBerubahWv) {
            String targetEfektif = targetPerbaikanWv(installed,
                    latest, adaKuncianWebVault(ctx), true);
            if (targetEfektif != null
                    && !targetEfektif.equals(latest)) {
                latest = targetEfektif;
                tmpZip = new File(dataFolder,
                        namaTmpUnduh("web-vault.zip", latest));
                sapuTmpUnduhBasi(dataFolder, "web-vault.zip",
                        tmpZip);
            }
        }
        if (wvBolehAnggapTerbaru(wvExists, installed, latest, versiWvTakTerbaca)
                && versiSamaPersis(installed, latest)) {
            return "Web vault sudah versi terbaru: v" + latest;
        }
        // Audit 3190: jalur non-eksplisit tanpa pin (target =
        // latest) tak boleh downgrade - terpasang lebih baru
        // dari latest berarti pin baru saja dilepas (atau
        // latest mundur); seperti jalur binary (tryUpdateVersi)
        // jawab "sudah terbaru" tanpa unduh ~150 MB. Pin yang
        // masih terpasang tetap dipasang walau lebih lama
        // (paksa, seperti binary), dan jalur eksplisit tetap
        // boleh downgrade - varian eksplisit selalu pasang
        // versi diminta termasuk downgrade.
        // Audit 3376: gerbang anti-downgrade ini ikut dilewati
        // Audit 3376: bila versi tak terbaca - installed == latest
        // Audit 3376: memenuhi versiMelebihiAtauPersis, jadi hanya
        // Audit 3376: melewati gerbang :2896 tak menutup jalur
        // Audit 3376: non-eksplisit (auto-update/cek berkala).
        if (wvBolehAnggapTerbaru(wvExists, installed, latest, versiWvTakTerbaca)
                && !eksplisit && !adaKuncianWebVault(ctx)
                && versiMelebihiAtauPersis(installed, latest)) {
            return "Web vault sudah versi terbaru: v" + installed;
        }
        if (wvExists && latest == null && !installed.isEmpty()) {
            return "Web vault v" + installed
                    + " terpasang; cek versi terbaru gagal (koneksi/rate-limit). Coba lagi nanti.";
        }
        if (wvExists && latest == null && installed.isEmpty()) {
            return "Web vault terpasang (versi tak dikenal);"
                    + " cek versi terbaru gagal (koneksi/rate-limit)."
                    + " Coba lagi nanti agar hemat kuota.";
        }

        HasilChecksum shaSiap = null;
        // Audit 3644: cermin gerbang dedup mislabel
        // binary - probe SHA saja, aset diperbaiki
        // (SHA berubah) dicoba lagi. Payload berubah
        // tetap diperbaiki lewat unduhan (Audit 3643).
        String catatanMislabelWv = TgBackup.amanString(
                sp, KEY_WV_MISLABEL_FOR, "");
        if (wvExists && !eksplisit && !payloadBerubahWv
                && !adaKuncianWebVault(ctx)
                && catatanMislabelCocok(catatanMislabelWv,
                        latest, acuanWv)) {
            HasilChecksum probeMislabel = fetchChecksumRinci(ctx,
                    RELEASE_URL + "v" + latest
                            + "/web-vault.zip.sha256",
                    10000, 15000);
            if (probeMislabel.hex == null
                    || expectedHexEquals(
                            shaCatatanMislabel(catatanMislabelWv),
                            probeMislabel.hex)) {
                return "Web vault v" + acuanWv
                        + " sudah terpasang; aset v" + latest
                        + " belum tersedia dan isi unduhan"
                        + " masih v" + acuanWv
                        + " (mislabel) - versi terpasang"
                        + " tetap dipakai (dicek ulang saat"
                        + " aplikasi dibuka lagi).";
            }
            sp.edit().remove(KEY_WV_MISLABEL_FOR).apply();
            shaSiap = probeMislabel;
        }
        if (wvExists && !eksplisit && !adaKuncianWebVault(ctx)
                && fallbackTercatatUntuk(latest,
                        TgBackup.amanString(sp, KEY_WV_FALLBACK_FOR, ""))) {
            long sekarang = System.currentTimeMillis();
            if (dalamJedaCek(TgBackup.amanLong(sp, KEY_CEK_GANGGUAN_AT, 0), sekarang)) {
                return "Cek web vault tertunda (jaringan GitHub terganggu);"
                        + " versi terpasang tetap dipakai.";
            }
            HasilChecksum probe = fetchChecksumRinci(ctx,
                    RELEASE_URL + "v" + latest + "/web-vault.zip.sha256",
                    10000, 15000);
            if (probe.hex == null) {
                if (probe.sementara) {
                    sp.edit().putLong(KEY_CEK_GANGGUAN_AT, sekarang).apply();
                    return "Cek web vault terganggu jaringan; versi terpasang tetap"
                            + " dipakai (dicek ulang nanti).";
                }
                // Audit 3281: pin prerelease (mis. 1.37.3-beta)
                // Audit 3281: tak pernah terbit di rilis repo ini
                // Audit 3281: (stabil saja) - tanpa saran, pesan
                // Audit 3281: "belum tersedia" ini berulang tiap
                // Audit 3281: cek berkala tanpa jalan keluar.
                return "Web vault v" + latest + " belum tersedia"
                        + saranStabilPrerelease(latest)
                        + "; versi terpasang tetap dipakai (dicek ulang saat aplikasi dibuka lagi).";
            }
            shaSiap = probe;
            sp.edit().remove(KEY_WV_FALLBACK_FOR).remove(KEY_CEK_GANGGUAN_AT).apply();
        }

        if (wvExists && installed.isEmpty() && latest != null) {
            String sidikLama = TgBackup.amanString(sp, KEY_WV_SHA, "");
            if (!sidikLama.isEmpty()) {
                long sekarang = System.currentTimeMillis();
                if (dalamJedaCek(TgBackup.amanLong(sp, KEY_CEK_GANGGUAN_AT, 0), sekarang)) {
                    return "Cek web vault tertunda (jaringan GitHub terganggu);"
                            + " versi terpasang tetap dipakai.";
                }
                HasilChecksum shaTarget = fetchChecksumRinci(ctx,
                        RELEASE_URL + "v" + latest + "/web-vault.zip.sha256",
                        10000, 15000);
                if (shaTarget.sementara) {

                    sp.edit().putLong(KEY_CEK_GANGGUAN_AT, sekarang).apply();
                    return "Cek web vault terganggu jaringan; versi terpasang tetap"
                            + " dipakai (dicek ulang nanti).";
                }
                if (shaTarget.hex != null) {
                    shaSiap = shaTarget;
                }
                // Audit 3628: SHA zip target yang sama dengan
                // KEY_WV_SHA TIDAK lagi memvonis "sudah versi
                // terbaru" - cabang ini hanya masuk saat
                // installed kosong padahal payload ada, yang
                // berarti versi disk tak terbaca dan sidik
                // payload berubah/belum terverifikasi; SHA
                // zip lama tak membuktikan isi folder kini.
                // Alur jatuh ke unduhan terverifikasi di
                // bawah (shaSiap dipakai ulang).
            }
        }

        long free = TgBackup.freeBytes(ctx, dataDir);
        // Audit 3425: cermin log Audit 2855 di jalur binary -
        // Audit 3425: ruang tak terukur (-1, StatFs gagal) dulu
        // Audit 3425: lolos diam-diam di jalur web-vault (free
        // Audit 3425: = -1 lolos ruangKosongCukup yang memang
        // Audit 3425: mengembalikan true untuk negatif, benar per
        // Audit 3425: desain #3412) tanpa satu baris log pun.
        // Audit 3453: kini lewat seam catatRuangTakTerukur
        // (emisi lognya terkunci tes).
        catatRuangTakTerukur(free);
        if (!ruangKosongCukup(free, MIN_FREE_FOR_WEBVAULT)) {
            throw new IOException("Sisa penyimpanan tinggal " + TgBackup.humanBytes(free)
                    + " - butuh minimal 150 MB untuk update web-vault.");
        }

        String zipUrl = latest != null ? RELEASE_URL + "v" + latest + "/web-vault.zip"
                : WV_UPDATE_URL;

        final boolean[] wvLewatTerbaru = {false};
        final String[] urlZipAkhir = {zipUrl};
        final String[] shaDapat = {null};
        // Audit 3643: latest bisa digeser target perbaikan
        // payload, jadi tak lagi effectively final untuk
        // inner class UrlCadangan - salinan final ini
        // yang ditangkap.
        final String latestUnduh = latest;
        try {
            unduhKeTmp(ctx, zipUrl, tmpZip, "web vault", 20000, 120000,
                    new UrlCadangan() {
                        @Override
                        public String ganti(String url, int kode) {
                            // Audit 3659: cermin binary -
                            // eksplisit tak fallback latest.
                            if (bolehFallbackLatest(eksplisit,
                                            adaKuncianWebVault(ctx))
                                    && latestUnduh != null
                                    && !wvLewatTerbaru[0]
                                    && url.equals(urlZipAkhir[0])) {
                                wvLewatTerbaru[0] = true;
                                urlZipAkhir[0] = WV_UPDATE_URL;
                                return urlZipAkhir[0];
                            }
                            return null;
                        }
                    },
                    shaDariRilis(ctx, 20000, 60000,
                            "Verifikasi SHA-256 web-vault tidak bisa diambil", shaDapat,
                            shaSiap == null ? null
                                    : RELEASE_URL + "v" + latest + "/web-vault.zip.sha256",
                            shaSiap));
        } catch (IOException e) {
            String pesan = pesanGalatUnduh("Unduh web-vault", e);
            // Audit 3281: saran versi stabil hanya bila pesannya
            // Audit 3281: memang "belum tersedia" (404) - pesan
            // Audit 3281: lain (jaringan/rate-limit/disk) tak
            // Audit 3281: disentuh. Sisip sesudah frasa itu supaya
            // Audit 3281: kalimat tetap wajar; untuk versi stabil
            // Audit 3281: sarannya kosong sehingga pesan tak berubah.
            if (pesan.contains("belum tersedia")) {
                pesan = pesan.replace("belum tersedia",
                        "belum tersedia" + saranStabilPrerelease(latest));
            }
            throw new IOException(pesan);
        }

        boolean wvFallback = wvLewatTerbaru[0];
        if (tmpZip.length() < 1000) {
            tmpZip.delete();
            throw new IOException(pesanGalatUnduh("Unduh web-vault",
                    new IOException("file tidak valid")));
        }

        String expectedSha = shaDapat[0];

        File penandaGagal = new File(dataFolder, tmpZip.getName() + ".gagal");
        if (zipSudahGagal(penandaGagal, tmpZip, expectedSha)) {
            throw new IOException("Web vault gagal dipasang - versi lama"
                    + " dipertahankan. (zip yang sama sudah gagal pada"
                    + " percobaan sebelumnya)");
        }

        // Audit 1645: gerbang 150 MB di awal hanya menjamin
        // unduhan; zip tetap di disk selama ekstrak
        // menumbuhkan staging di folder yang sama, jadi
        // kebutuhan ekstrak dicek sendiri di sini dari
        // ukuran terdeklarasi zip — gagal sebelum menulis
        // apa pun, dengan angka yang jujur, bukan gagal di
        // tengah ekstrak.
        // Audit 3660: zip tmp tautan tak dibaca menembusnya.
        if (tautanSimbol(tmpZip)) {
            tmpZip.delete();
            throw new IOException("Berkas tmp web-vault adalah"
                    + " tautan simbol - update dibatalkan.");
        }
        long[] jumlahEntriZip = {0};
        long totalEkstrak = totalUkuranEntriZip(tmpZip,
                jumlahEntriZip);
        // Audit 3489: ukur segar tanpa memo - zip baru saja
        // terunduh ke folder yang sama, memo 30 detik masih
        // memuat sisa ruang sebelum unduhan.
        long bebasEkstrak = TgBackup.freeBytesSegar(ctx, dataDir);
        // Audit 3425: cermin yang sama di gerbang ekstrak -
        // Audit 3425: bebasEkstrak < 0 dulu membuat gerbang
        // Audit 3425: (bebasEkstrak >= 0) gugur diam-diam.
        // Audit 3453: kini lewat seam catatRuangTakTerukur
        // (emisi lognya terkunci tes).
        catatRuangTakTerukur(bebasEkstrak);
        // Audit 3571: total tak diketahui dinilai terhadap
        // batas unzip maksimum (kebutuhanEkstrakWv).
        long kebutuhanEkstrak = kebutuhanEkstrakWv(totalEkstrak,
                jumlahEntriZip[0]);
        // Audit 3719: gerbang ekstrak fail-closed - ruang
        // bebas tak terbaca dulu dilewati begitu saja lalu
        // ekstrak sampai 300 MB berjalan buta. Zip tmp
        // dipertahankan agar percobaan ulang tak mengunduh
        // ulang.
        if (bebasEkstrak < 0) {
            throw new IOException("Sisa penyimpanan tak bisa"
                    + " diukur untuk ekstrak web-vault - update"
                    + " dibatalkan, coba lagi nanti.");
        }
        if (bebasEkstrak < kebutuhanEkstrak) {
            // Audit 3697: zip yang baru diunduh wajib ikut
            // dibuang - dulu tertinggal di disk yang justru
            // sempit dan percobaan berikut resume-selesai
            // lalu ditolak gerbang yang sama selamanya.
            tmpZip.delete();
            throw new IOException("Sisa penyimpanan tinggal "
                    + TgBackup.humanBytes(bebasEkstrak)
                    + " - butuh minimal "
                    + TgBackup.humanBytes(kebutuhanEkstrak)
                    + " untuk ekstrak web-vault.");
        }

        File newDir = stagingWebVault(dataFolder);
        tandaiStagingAktif(newDir);
        deleteRecursive(newDir);
        newDir.mkdirs();
        // Audit 3660: staging yang ternyata tautan (ditanam
        // di celah buat folder) tak dipakai ekstrak.
        if (tautanSimbol(newDir)) {
            lepasStagingAktif(newDir);
            deleteRecursive(newDir);
            throw new IOException("Folder staging web-vault"
                    + " adalah tautan simbol - update dibatalkan.");
        }
        // Audit 1470: basis cek awalan kini jalur absolut (bukan
        // kanonik) — lihat alasan di cek per entri di bawah.
        String absBasis = newDir.getAbsolutePath();
        String awalanAbs = absBasis + File.separator;
        byte[] buf = new byte[64 * 1024];

        java.util.Set<String> dirSiap = new java.util.HashSet<>();
        java.util.List<File> berkasSiap = new java.util.ArrayList<>();

        boolean terpasang = false;
        String versiStagingTerpasang = null;
        // Audit 2806: hitungan entri terlewat diangkat ke
        // luar try agar bisa ditempel ke pesan hasil akhir.
        int entriTerlewat = 0;
        try {
            long totalUnzip = 0;
            // Audit 3720: total inflasi gabungan (ditulis +
            // dilewati) untuk batas dekompresi; totalUnzip
            // tetap khusus yang ditulis untuk cek deklarasi.
            long totalInflasi = 0;
            int jumlahEntri = 0;
            try {
                try (ZipInputStream zis = new ZipInputStream(new java.io.FileInputStream(tmpZip))) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        String namaEntri = entry.getName();
                        jumlahEntri++;

                        Util.tambahUkuranUnzip(0, 0, Util.BATAS_UNZIP_WEBVAULT,
                                jumlahEntri, Util.BATAS_JUMLAH_ENTRI);

                        if (!amanEntriZip(namaEntri)) {
                            entriTerlewat++;
                            totalInflasi = lewatiEntriZipWv(zis, buf,
                                    totalInflasi, jumlahEntri);
                            zis.closeEntry();
                            continue;
                        }
                        File outFile = new File(newDir, namaEntri);

                        // Audit 1470: amanEntriZip sudah menolak
                        // nama absolut/".."/segmen "." dan staging
                        // ini baru dibuat + hanya loop ini yang
                        // menulisnya (entri selalu berkas reguler,
                        // tak pernah symlink), jadi cek awalan
                        // jalur absolut setara dengan cek kanonik
                        // lama — tanpa syscall path-walk per entri.
                        String abs = outFile.getAbsolutePath();
                        if (!abs.equals(absBasis) && !abs.startsWith(awalanAbs)) {
                            entriTerlewat++;
                            totalInflasi = lewatiEntriZipWv(zis, buf,
                                    totalInflasi, jumlahEntri);
                            zis.closeEntry();
                            continue;
                        }
                        // Audit 3660: cek leksikal di atas tak
                        // melihat subfolder staging yang
                        // ditukar tautan selama ekstrak -
                        // komponen jalur dinilai ulang sebelum
                        // menulis, dan lagi sesudah mkdirs.
                        if (!jalurStagingAman(newDir, outFile)) {
                            throw new IOException("Jalur staging"
                                    + " web-vault memuat tautan"
                                    + " simbol - ekstrak dibatalkan.");
                        }
                        if (entry.isDirectory()) {
                            // Audit 3720: entri direktori rekayasa
                            // bisa memuat data; inflasinya ikut
                            // terhitung, bukan closeEntry polos.
                            totalInflasi = lewatiEntriZipWv(zis, buf,
                                    totalInflasi, jumlahEntri);
                            outFile.mkdirs();
                            if (!jalurStagingAman(newDir, outFile)) {
                                throw new IOException("Jalur staging"
                                        + " web-vault memuat tautan"
                                        + " simbol - ekstrak dibatalkan.");
                            }
                            // Audit 1516: entri direktori + semua
                            // perantaranya ikut daftar fsync.
                            File pDir = outFile;
                            while (pDir != null && !pDir.equals(newDir)
                                    && pDir.getAbsolutePath()
                                            .startsWith(awalanAbs)) {
                                dirSiap.add(pDir.getAbsolutePath());
                                pDir = pDir.getParentFile();
                            }
                        } else {
                            File parent = outFile.getParentFile();
                            if (parent != null) {
                                parent.mkdirs();
                                // Audit 1516: mkdirs() membuat
                                // direktori perantara diam-diam —
                                // semuanya dicatat agar ikut
                                // di-fsync (fsync anak tak
                                // menjamin entri di induknya).
                                File pInduk = parent;
                                while (pInduk != null
                                        && !pInduk.equals(newDir)
                                        && pInduk.getAbsolutePath()
                                                .startsWith(awalanAbs)) {
                                    dirSiap.add(pInduk.getAbsolutePath());
                                    pInduk = pInduk.getParentFile();
                                }
                            }
                            // Audit 3660: nilai ulang sesudah
                            // mkdirs, tepat sebelum menulis.
                            if (!jalurStagingAman(newDir, outFile)) {
                                throw new IOException("Jalur staging"
                                        + " web-vault memuat tautan"
                                        + " simbol - ekstrak dibatalkan.");
                            }
                            // Audit 1470: fsync per berkas dibuang
                            // dari loop tulis; Audit 1516
                            // memindahkannya ke satu lintasan
                            // sesudah loop (lihat berkasSiap).
                            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                if (!jalurStagingAman(newDir, outFile)) {
                                    throw new IOException("Jalur staging"
                                            + " web-vault memuat tautan"
                                            + " simbol - ekstrak dibatalkan.");
                                }
                                int n;
                                while ((n = zis.read(buf)) != -1) {
                                    totalInflasi = Util.tambahUkuranUnzip(
                                            totalInflasi, n,
                                            Util.BATAS_UNZIP_WEBVAULT, jumlahEntri,
                                            Util.BATAS_JUMLAH_ENTRI);
                                    totalUnzip += n;
                                    // Audit 3719: aliran melebihi
                                    // deklarasi direktori pusat =
                                    // zip berbohong soal ukuran;
                                    // gerbang ruang tadi menilai
                                    // angka deklarasi itu.
                                    if (ekstrakMelebihiDeklarasi(
                                            totalUnzip, totalEkstrak)) {
                                        throw new IOException(
                                                "Ukuran unzip melebihi"
                                                + " batas deklarasi zip ("
                                                + totalEkstrak
                                                + " byte) - ekstrak"
                                                + " dibatalkan.");
                                    }
                                    fos.write(buf, 0, n);
                                }
                            }
                            berkasSiap.add(outFile);
                        }
                        zis.closeEntry();
                    }
                }
            } catch (java.util.zip.ZipException e) {

                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                tmpZip.delete();
                throw new IOException(pesanGalatUnduh("Unduh web-vault", e));
            } catch (IOException e) {
                String rendah = (e.getClass().getSimpleName() + " " + String.valueOf(e.getMessage()))
                        .toLowerCase(Locale.US);
                if (rendah.contains("zipexception") || rendah.contains("stored block")
                        || rendah.contains("invalid block") || rendah.contains("eocd")
                        || rendah.contains("truncated") || rendah.contains("not a zip")) {
                    lepasStagingAktif(newDir);
                    deleteRecursive(newDir);
                    tmpZip.delete();
                    throw new IOException(pesanGalatUnduh("Unduh web-vault", e));
                }
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                // Audit 3525: batas unzip permanen untuk zip
                // ini - catat penanda + pertahankan tmp sebagai
                // pasangan dedup (Audit 994) agar siklus berikut
                // gagal cepat tanpa unduh ulang penuh.
                if (gagalBatasUnzip(e.getMessage())) {
                    catatZipGagal(penandaGagal, tmpZip, expectedSha);
                    throw e;
                }
                // Audit 3151: IOException non-zip (mis. disk
                // penuh saat ekstrak) dulu tak menghapus tmpZip
                // - simetris dengan jalur ZipException di atas.
                // 150 MB-nya justru menghalangi percobaan ulang
                // bila penyebabnya kehabisan ruang.
                tmpZip.delete();
                throw e;
            }
            if (entriTerlewat > 0) {
                ServerService.catatLog("[app] Web-vault: " + entriTerlewat
                        + " entri zip dilewati filter nama/kanonis - aset"
                        + " terkait bisa hilang dari tampilan vault.");
            }
            // Audit 1516: fsync isi semua berkas lebih dulu —
            // fsync direktori sesudahnya hanya menjamin entri
            // nama, bukan isi; tanpa lintasan ini mati listrik
            // sesaat sesudah penukaran bisa menyisakan berkas
            // 0 byte/terpotong di folder yang resmi terpasang.
            for (File bf : berkasSiap) {
                fsyncBerkas(bf);
            }
            for (String d : dirSiap) {
                TlsCert.fsyncDirektori(new File(d));
            }
            TlsCert.fsyncDirektori(newDir);
            if (!wvPayloadAda(newDir)) {
                // Audit 3151: tmpZip SENGAJA dipertahankan di
                // sini - penanda gagal + berkasnya adalah
                // pasangan dedup (Audit 994): zipSudahGagal
                // butuh berkasnya ada agar percobaan berikut
                // gagal cepat TANPA unduh ulang 150 MB. Hapus
                // berkasnya justru mengubah tiap percobaan ulang
                // AutoUpdate jadi unduhan penuh yang gagal lagi.
                // Sapuan versi lain (sapuTmpUnduhBasi) yang
                // membersihkannya nanti.
                catatZipGagal(penandaGagal, tmpZip, expectedSha);
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                throw new IOException("Web vault updated tapi index.html tidak ditemukan"
                        + " atau kosong - versi lama dipertahankan.");
            }
            // Audit 3486: lantai 1.33.0 ditegakkan pada payload
            // staging SEBELUM swap - dulu hanya versi yang
            // diminta dicek (updateWebVaultVersiIsi), jadi latest
            // rollback / zip genuine di bawah lantai menggantikan
            // payload baik dan .bak ikut terhapus. Zip yang sama
            // dicatat gagal agar tak diunduh ulang sia-sia.
            String versiStaging = readWvVersion(
                    new File(newDir, "vw-version.json"));
            // Audit 3569: versi nyata staging tak terbaca
            // (vw-version.json hilang/rusak/>16 KB/terlewat
            // filter) wajib ditolak sebelum swap, cermin
            // detectVersion null di jalur binary - dulu
            // wvUnduhDiBawahLantai jatuh ke versi target dan
            // fallbackDowngrade(null, ...) selalu false, jadi
            // payload lama tanpa versi lolos lantai +
            // anti-downgrade dan penurunannya senyap.
            if (!versiStagingWvTerbaca(versiStaging)) {
                catatZipGagal(penandaGagal, tmpZip, expectedSha);
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                throw new IOException("Web vault hasil unduhan tidak"
                        + " memuat vw-version.json yang terbaca"
                        + " - versi lama dipertahankan.");
            }
            if (wvUnduhDiBawahLantai(versiStaging, latest)) {
                catatZipGagal(penandaGagal, tmpZip, expectedSha);
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                throw new IOException("Web vault hasil unduhan versi "
                        + (versiStaging != null && !versiStaging.isEmpty()
                                ? versiStaging : latest)
                        + " di bawah lantai aman " + VERSI_MINIMUM_BINARY
                        + " - versi lama dipertahankan.");
            }
            // Audit 3487: cermin jalur binary - fallback latest
            // yang payload nyatanya lebih lama dari terpasang
            // ditolak sebelum swap (jalur eksplisit/pin tetap
            // boleh downgrade, itu pilihan pemilik). Catat
            // fallback agar probe berikutnya menjawab "belum
            // tersedia" tanpa unduh ulang 150 MB.
            // Audit 3570: cermin binary - aset non-fallback
            // yang payload nyatanya lebih lama dari terpasang
            // ikut ditolak jalur non-eksplisit tanpa pin.
            // Audit 3646: staging melebihi target ditolak
            // sebelum swap di semua jalur (termasuk
            // eksplisit/pin - yang diminta bukan itu);
            // zip yang sama dicatat gagal agar tak
            // diunduh ulang sia-sia.
            if (stagingWvMelebihiTarget(versiStaging, latest)) {
                catatZipGagal(penandaGagal, tmpZip, expectedSha);
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                throw new IOException("Web vault hasil unduhan"
                        + " versi " + versiStaging
                        + " melebihi target v" + latest
                        + " - versi lama dipertahankan.");
            }
            boolean stagingDowngrade = unduhNyataDowngrade(
                    versiStaging, acuanWv, latest, eksplisit,
                    adaKuncianWebVault(ctx));
            // Audit 3644: cermin binary - isi sama persis
            // dengan terpasang (SHA zip sama) di bawah
            // target tak dipasang ulang; payload berubah
            // tetap diperbaiki, SHA beda tetap jalan.
            boolean stagingSama = wvExists && !payloadBerubahWv
                    && unduhNyataSamaTerpasang(versiStaging,
                            acuanWv, latest, eksplisit, false)
                    && expectedHexEquals(expectedSha,
                            TgBackup.amanString(sp, KEY_WV_SHA, ""));
            // Audit 3655: cermin binary - penolakan dinilai
            // juga jalur eksplisit/pin bila isi bukan versi
            // yang diminta persis.
            if (stagingDowngrade || stagingSama) {
                if (wvFallback && latest != null) {
                    sp.edit().putString(KEY_WV_FALLBACK_FOR, latest).commit();
                }
                // Audit 3644: penolakan non-fallback ikut
                // dicatat dedup seperti binary.
                if (!wvFallback && latest != null) {
                    sp.edit().putString(KEY_WV_MISLABEL_FOR,
                            catatanMislabel(latest, versiStaging,
                                    expectedSha)).commit();
                }
                lepasStagingAktif(newDir);
                deleteRecursive(newDir);
                tmpZip.delete();
                throw new IOException(stagingSama
                        ? "Web vault v" + installed
                                + " sudah terpasang; aset v"
                                + latest + " belum tersedia dan"
                                + " isi unduhan masih v"
                                + versiStaging + " (mislabel) -"
                                + " unduhan ulang ditolak, coba"
                                + " lagi nanti."
                        : "Web vault v" + installed
                                + " sudah terpasang; aset v"
                                + latest + " belum tersedia dan"
                                + " isi unduhan (v" + versiStaging
                                + ") lebih lama - downgrade"
                                + " ditolak, coba lagi nanti.");
            }
            versiStagingTerpasang = versiStaging;
            tmpZip.delete();
            penandaGagal.delete();

            synchronized (KUNCI_WEBVAULT) {
                File bakDir = new File(dataFolder, "web-vault.bak");
                // Audit 3071: .bak yang sudah ada adalah jaring
                // pengaman pemulihan Start (Audit 3054) - jangan
                // dihapus di muka, karena deleteRecursive bisa
                // gagal sebagian dan merusaknya. Sisihkan dulu
                // ke .bak.lama; dibuang hanya sesudah swap baru
                // terpasang, dikembalikan di jalur batal.
                File bakLama = new File(dataFolder, "web-vault.bak.lama");
                if (bakLama.exists() && !bakDir.exists()) {
                    // Audit 3148: hasil renameTo dulu tak
                    // diperiksa - promosi gagal lalu baris
                    // berikut menghapus .bak.lama, sehingga
                    // satu-satunya salinan cadangan lama hilang
                    // diam-diam. Kini gagal = batal (fail-closed,
                    // .bak.lama dipertahankan), simetris dengan
                    // pola bakDisisihkan di bawah.
                    if (!bakLama.renameTo(bakDir)) {
                        lepasStagingAktif(newDir);
                        deleteRecursive(newDir);
                        throw new IOException("Gagal memulihkan cadangan"
                                + " web vault lama (.bak.lama) - versi lama"
                                + " dipertahankan.");
                    }
                }
                deleteRecursive(bakLama);
                boolean bakDisisihkan = false;
                if (bakDir.exists()) {
                    bakDisisihkan = bakDir.renameTo(bakLama);
                    if (!bakDisisihkan) {
                        lepasStagingAktif(newDir);
                        deleteRecursive(newDir);
                        throw new IOException("Gagal menyisihkan cadangan"
                                + " web vault lama - versi lama"
                                + " dipertahankan.");
                    }
                }
                boolean adaLama = targetDir.exists();
                if (adaLama && !targetDir.renameTo(bakDir)) {
                    if (bakDisisihkan) {
                        bakLama.renameTo(bakDir);
                    }

                    lepasStagingAktif(newDir);
                    deleteRecursive(newDir);
                    throw new IOException("Gagal mencadangkan web vault lama"
                            + " - versi lama dipertahankan.");
                }
                if (!newDir.renameTo(targetDir)) {
                    lepasStagingAktif(newDir);
                    deleteRecursive(newDir);
                    boolean pulih = !adaLama || bakDir.renameTo(targetDir);
                    if (bakDisisihkan && !bakDir.exists()) {
                        bakLama.renameTo(bakDir);
                    } else if (bakDisisihkan) {
                        deleteRecursive(bakLama);
                    }
                    if (pulih) {
                        TlsCert.fsyncDirektori(dataFolder);
                        throw new IOException("Gagal memasang web vault baru"
                                + " - versi lama dipertahankan.");
                    }
                    throw new IOException("Gagal memasang web vault baru DAN"
                            + " gagal mengembalikan versi lama (tertinggal"
                            + " sebagai web-vault.bak) - folder web vault"
                            + " aktif hilang; mulai ulang aplikasi agar"
                            + " pemulihan berjalan.");
                }
                deleteRecursive(bakDir);
                deleteRecursive(bakLama);
                terpasang = true;
                TlsCert.fsyncDirektori(dataFolder);
                lepasStagingAktif(newDir);
            }
        } finally {
            lepasStagingAktif(newDir);
            if (!terpasang) {
                try {
                    deleteRecursive(newDir);
                } catch (Throwable ignored) {

                }
            }
        }
        // Audit 3644/3717: cap = versi nyata staging
        // (mislabel di bawah target maupun latest null),
        // bukan target/tag - cap target membuat penanda
        // berbohong dan loop unduh ulang tak terlihat.
        String capWv = versiWvUntukCap(latest, wvFallback,
                versiStagingTerpasang);
        if (capWv == null) {
            // Audit 3010: fallback memasang zip versi
            // lain dari yang diminta - cap versi diambil
            // dari berkas versi yang baru terpasang di
            // disk, agar penanda versi konsisten dengan
            // penanda SHA yang juga diperbarui di bawah.
            String diDisk = readWvVersion(new File(
                    dataFolder, "web-vault/vw-version.json"));
            if (diDisk != null && !diDisk.isEmpty()) {
                capWv = normVersion(diDisk);
            }
        }
        if (capWv != null) {
            sp.edit().putString(KEY_WV_FROM, capWv).commit();
        }

        if (expectedSha != null && !expectedSha.isEmpty()) {
            sp.edit().putString(KEY_WV_SHA, expectedSha).commit();
        }
        // Audit 3488: sidik payload yang baru terpasang jadi
        // garis dasar verifikasi cek berikutnya.
        // Audit 3648: sidik baru gagal dihitung tak boleh
        // meninggalkan garis dasar payload LAMA - vonis
        // berikutnya membandingkan payload baru ke sidik
        // lama dan memvonis berubah selamanya. Kosong =
        // belum terverifikasi (unduh ulang sekali), bukan
        // sidik basi yang tak akan pernah cocok.
        String sidikBaru = sidikPayloadWv(targetDir);
        if (sidikBaru != null && !sidikBaru.isEmpty()) {
            sp.edit().putString(KEY_WV_PAYLOAD_SHA, sidikBaru)
                    .remove(KEY_WV_SIDIK_GAGAL_AT).commit();
        } else {
            sp.edit().remove(KEY_WV_PAYLOAD_SHA)
                    .putLong(KEY_WV_SIDIK_GAGAL_AT,
                            System.currentTimeMillis()).commit();
            ServerService.catatLog("[app] Web-vault terpasang tapi"
                    + " sidik payload tak terhitung - unduh ulang"
                    + " otomatis ditunda 6 jam.");
        }
        if (latest != null && !wvFallback) {
            sp.edit().remove(KEY_WV_FALLBACK_FOR).commit();
            // Audit 3644: cermin catatan mislabel binary.
            if (nyataTakMencapaiTarget(versiStagingTerpasang,
                    latest)) {
                sp.edit().putString(KEY_WV_MISLABEL_FOR,
                        catatanMislabel(latest,
                                versiStagingTerpasang,
                                expectedSha)).commit();
            } else {
                sp.edit().remove(KEY_WV_MISLABEL_FOR).commit();
            }
        } else if (latest != null && wvFallback) {
            sp.edit().putString(KEY_WV_FALLBACK_FOR, latest).commit();
        }
        return "Web vault updated di " + targetDir.getAbsolutePath() + " " + WV_UPDATED_MARKER
                + (entriTerlewat > 0
                        ? " PERINGATAN: " + entriTerlewat + " entri zip dilewati"
                                + " filter keamanan - sebagian aset bisa hilang"
                                + " dari tampilan vault."
                        : "");
    }

    private static volatile String sBundledVersion;
    private static volatile boolean sBundledLoaded;

    public static String readBundledVersionRaw(Context ctx) {
        synchronized (KUNCI_VERSI) {
            if (sBundledLoaded) {
                return sBundledVersion;
            }
        }
        String v = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open("vw_version.txt"), StandardCharsets.UTF_8))) {
            String baris = r.readLine();

            String bRapi = baris == null ? "" : baris.trim();
            v = bRapi.isEmpty() ? null : bRapi;
        } catch (Exception ignored) {
        }
        synchronized (KUNCI_VERSI) {
            if (!sBundledLoaded) {
                sBundledVersion = v;
                sBundledLoaded = true;
            }
            return sBundledVersion;
        }
    }

    public static String readBundledVersionLabel(Context ctx) {
        String v = readBundledVersionRaw(ctx);
        return (v == null || v.isEmpty()) ? "Version: ?" : "Version: " + v;
    }

    /** Audit 1475: satu pintu "versi server saat ini" — versi
     *  binary yang sedang berjalan bila diketahui; selain itu
     *  catatan update terakhir; selain itu versi bundel. Cabang
     *  cadangan selalu dinormalisasi. Dulu rantai ini tersalin di
     *  tiga tempat dan salinan currentServerVersion diam-diam
     *  tak menormalisasi, jadi berpotensi divergen. */
    public static String versiSaatIni(Context ctx, String realJalan) {
        if (realJalan != null) {
            return realJalan;
        }
        SharedPreferences sp = ctx.getSharedPreferences(ServerService.PREFS,
                Context.MODE_PRIVATE);
        String updated = TgBackup.amanString(sp, ServerService.KEY_UPDATE_VERSION, "");
        return normVersion(updated != null && !updated.isEmpty()
                ? updated : readBundledVersionRaw(ctx));
    }

    public static String currentServerVersion(Context ctx) {
        return versiSaatIni(ctx, parseBinaryVersion(ServerService.binaryVersion));
    }

    static final int BATAS_WV_VERSION = 16 * 1024;

    public static String readWvVersion(File f) {
        // Audit 3354: vw-version.json berupa tautan tak
        // Audit 3354: dibaca - versi di ujung tautan bisa
        // Audit 3354: membohongi lantai (Dampak 1) dan
        // Audit 3354: penjaga update (Dampak 2). Semua
        // Audit 3354: pembaca (serving, update, /status,
        // Audit 3354: AboutDialog, Settings, TgBot) memakai
        // Audit 3354: satu pintu ini, jadi tertutup semua.
        if (f == null || tautanSimbol(f) || !f.isFile() || f.length() > BATAS_WV_VERSION) {
            return null;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line);
                if (sb.length() > BATAS_WV_VERSION) {
                    return null;
                }
            }
            String v = ambilNilaiJson(sb.toString(), "version");
            return (v == null || v.isEmpty()) ? null : v;
        } catch (Exception e) {
            return null;
        }
    }

    static String ambilNilaiJson(String json, String kunci) {
        if (json == null || kunci == null || kunci.isEmpty()) {
            return null;
        }
        String cari = "\"" + kunci + "\"";
        // Audit 2940: hanya kunci TINGKAT ATAS yang
        // diakui - dulu kecocokan pertama menang walau
        // bersarang di objek anak.
        int i = indeksKunciAtas(json, cari);
        if (i < 0) {
            return null;
        }
        int titikDua = json.indexOf(':', i + cari.length());
        if (titikDua < 0) {
            return null;
        }
        int awal = titikDua + 1;
        while (awal < json.length() && Character.isWhitespace(json.charAt(awal))) {
            awal++;
        }
        if (awal >= json.length() || json.charAt(awal) != '\"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int j = awal + 1; j < json.length(); j++) {
            char c = json.charAt(j);
            if (c == '\\' && j + 1 < json.length()) {
                char n = json.charAt(++j);
                switch (n) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    default: sb.append(n); break;
                }
            } else if (c == '\"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    private static int indeksKunciAtas(String json, String cari) {
        int kedalaman = 0;
        int n = json.length();
        int i = 0;
        while (i < n) {
            char c = json.charAt(i);
            if (c == '"') {
                int akhir = i + 1;
                while (akhir < n) {
                    char d = json.charAt(akhir);
                    if (d == '\\') {
                        akhir += 2;
                        continue;
                    }
                    if (d == '"') {
                        break;
                    }
                    akhir++;
                }
                if (kedalaman == 1 && akhir < n
                        && akhir - i + 1 == cari.length()
                        && json.startsWith(cari, i)) {
                    int k = akhir + 1;
                    while (k < n && Character.isWhitespace(json.charAt(k))) {
                        k++;
                    }
                    if (k < n && json.charAt(k) == ':') {
                        return i;
                    }
                }
                i = akhir + 1;
                continue;
            }
            if (c == '{' || c == '[') {
                kedalaman++;
            } else if (c == '}' || c == ']') {
                kedalaman--;
            }
            i++;
        }
        return -1;
    }

    public static String normVersion(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }

        int plus = t.indexOf("+");
        String hasil = plus < 0 ? t : t.substring(0, plus);
        if (hasil.isEmpty()) {
            return hasil;
        }

        if (!POLA_TAG_AMAN.matcher(hasil).matches()) {
            return null;
        }
        return hasil;
    }

    // Audit 3645: kecocokan versi ketat sufiks seperti
    // versiSamaPersis - prerelease tak lagi dinilai cocok
    // dengan final senilai numerik (penanda tertunda,
    // tawaran update, dan beda versi web-vault semua
    // memakai pintu ini). Toleransi segmen hilang dan
    // +build tetap sama seperti versiSamaPersis.
    static boolean versiCocok(String a, String b) {
        return versiSamaPersis(a, b);
    }

    // Audit 3645: terpasang perlu naik ke target bila
    // numeriknya lebih lama, atau prerelease senilai
    // target final. Final ke prerelease senilai bukan
    // kenaikan.
    static boolean versiPerluNaik(String terpasang,
            String target) {
        if (terpasang == null || terpasang.isEmpty()
                || target == null || target.isEmpty()) {
            return false;
        }
        int banding = bandingVersi(terpasang, target);
        return banding < 0 || (banding == 0
                && !ServerService.sufiksPrerelease(terpasang)
                        .isEmpty()
                && ServerService.sufiksPrerelease(target)
                        .isEmpty());
    }

    // Audit 794: kesetaraan KETAT untuk keputusan pin/target — bandingVersi
    // buta sufiks prerelease (1.37.3-beta dinilai sama dengan 1.37.3),
    // padahal jalur start (ServerService.cacheSesuaiPin) ketat sufiks dan
    // repo ini tak pernah menerbitkan build prerelease. Klaim "sudah versi
    // pilihan/terpasang" hanya sah bila sufiksnya pun sama persis.
    static boolean versiSamaPersis(String a, String b) {
        String ra = normVersion(a);
        String rb = normVersion(b);
        if (ra == null || ra.isEmpty() || rb == null || rb.isEmpty()) {
            return false;
        }
        return bandingVersi(ra, rb) == 0
                && ServerService.sufiksPrerelease(ra)
                        .equalsIgnoreCase(ServerService.sufiksPrerelease(rb));
    }

    static boolean versiMelebihiAtauPersis(String a, String b) {
        return bandingVersi(a, b) > 0 || versiSamaPersis(a, b);
    }

    // Audit 2788: lantai versi keras jalur update
    // eksplisit. Di bawah 1.33.0: RCE panel admin
    // CVE-2025-24364 (ditambal di 1.33.0) dan kebocoran
    // data organisasi CVE-2024-39925 (ditambal di
    // 1.32.0) - diverifikasi dari advisory upstream.
    static final String VERSI_MINIMUM_BINARY = "1.33.0";

    // Audit 2788: true bila versi di bawah lantai.
    // Audit 3524: prerelease tepat di lantai (1.33.0-beta)
    // mendahului perbaikan final 1.33.0, jadi ikut di bawah
    // lantai walau banding numeriknya sama.
    static boolean versiDiBawahLantai(String versi) {
        if (versi == null || versi.isEmpty()) {
            return false;
        }
        int banding = bandingVersi(versi, VERSI_MINIMUM_BINARY);
        return banding < 0 || (banding == 0
                && !ServerService.sufiksPrerelease(versi).isEmpty());
    }

    // Audit 3450: keputusan penegakan lantai di titik
    // pasang unduhan segar - versi TERDETEKSI dari hasil
    // detectVersion (bukan versi yang diminta, bukan pin)
    // yang menentukan: rilis latest yang di-rollback
    // upstream / aset lama yang genuine tapi rentan tetap
    // membawa versi di bawah lantai. Cermin
    // pinBinaryDitolak, murni agar teruji JVM (Audit 3467).
    // Versi tak terbaca (null/kosong) lolos seperti pola
    // versiDiBawahLantai - di titik ini detectVersion null
    // sudah dilempar sebelum seam dipanggil, jadi lolos
    // hanya berarti "tak terbukti di bawah lantai".
    static boolean hasilUnduhDiBawahLantai(String versiTerdeteksi) {
        return versiDiBawahLantai(versiTerdeteksi);
    }

    // Audit 3486: keputusan penegakan lantai di titik pasang
    // web-vault unduhan segar - cermin hasilUnduhDiBawahLantai
    // jalur binary (Audit 3450). Versi NYATA payload staging
    // (vw-version.json isi zip) yang menentukan, bukan versi
    // yang diminta: latest rollback / zip genuine lama ber-SHA
    // sah tetap membawa payload di bawah lantai. Versi staging
    // tak terbaca jatuh ke versi target teresolusi (latest
    // hasil latestVersion tak melewati cek versi diminta);
    // keduanya tak terbaca = tak terbukti di bawah lantai.
    // Audit 3569: versi nyata payload staging wajib
    // terbaca sebelum swap (lihat titik pasang).
    // Audit 3646: terbaca saja tak cukup - format wajib
    // x.y.z sah dan rentangnya wajar. vw-version.json
    // "999.0.0" dulu lolos, tercatat terpasang, lalu
    // gerbang sudah-terbaru mengunci semua update
    // web-vault berikutnya.
    static boolean versiStagingWvTerbaca(String versiStaging) {
        String rapi = normalisasiPinVersi(versiStaging);
        if (rapi == null) {
            return false;
        }
        int[] seg = uraiVersi(rapi);
        return seg.length == 3 && seg[0] >= 1 && seg[0] <= 9
                && seg[1] <= 999 && seg[2] <= 999;
    }

    // Audit 3646: staging yang versinya melebihi target
    // yang diminta adalah salah kemas/mislabel - memasang
    // nya mengunci update berikutnya di belakang angka
    // yang tak pernah dirilis. Fallback yang latest-nya
    // bergerak pun ditolak; siklus berikut targetnya
    // menyusul dan unduhan diulang dengan target benar.
    static boolean stagingWvMelebihiTarget(String versiStaging,
            String target) {
        return versiStaging != null && !versiStaging.isEmpty()
                && target != null && !target.isEmpty()
                && bandingVersi(versiStaging, target) > 0;
    }

    // Audit 3647: acuan anti-downgrade web-vault hanya
    // versi yang terbukti di disk folder aktif. Penanda
    // pref KEY_WV_FROM tanpa payload (impor config ke
    // perangkat baru, payload hilang) tak boleh menolak
    // aset sah yang lebih lama dari penanda - perangkat
    // dibiarkan tanpa web-vault dan loop tiap Start.
    static String acuanTerpasangWv(boolean wvExists,
            String versiDisk) {
        return wvExists && versiDisk != null ? versiDisk : "";
    }

    // Audit 3658: versi yang mayornya melompat lebih dari
    // satu di atas target tak masuk akal sebagai versi
    // terpasang sah (9.9.9 melawan 1.37.x) - itu angka
    // tanaman di vw-version.json, bukan rilis nyata.
    // Target tak terbaca = tak ada pembanding, lolos.
    static boolean versiWvMasukAkalTerhadap(String versi,
            String target) {
        if (versi == null || versi.isEmpty()
                || target == null || target.isEmpty()) {
            return true;
        }
        int[] a = uraiVersi(versi);
        int[] b = uraiVersi(target);
        if (a.length == 0 || b.length == 0) {
            return true;
        }
        return a[0] - b[0] <= 1;
    }

    // Audit 3658: acuan anti-downgrade saat payload
    // berubah wajib penanda pref tepercaya, bukan
    // vw-version.json di disk yang dikuasai payload itu
    // sendiri - versi tanaman 9.9.9 dulu menolak zip sah
    // latest sebagai downgrade dan payload ubahan
    // disajikan selamanya. Penanda tak berformat sah =
    // tak ada acuan (unduhan terverifikasi tetap jalan).
    // Payload utuh: versi disk seperti dulu.
    static String acuanTerpasangWvTepercaya(boolean wvExists,
            String penandaPref, String versiDisk,
            boolean payloadBerubah) {
        if (!wvExists) {
            return "";
        }
        if (!payloadBerubah) {
            return versiDisk == null ? "" : versiDisk;
        }
        return versiStagingWvTerbaca(penandaPref)
                ? normVersion(penandaPref) : "";
    }

    // Audit 3658: penanda pref web-vault apa adanya -
    // acuan tepercaya AutoUpdate saat payload berubah
    // (webVaultFromVersion mendahulukan versi disk).
    public static String webVaultPenandaPref(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(
                ServerService.PREFS, Context.MODE_PRIVATE);
        return TgBackup.amanString(sp, KEY_WV_FROM, "");
    }

    static boolean wvUnduhDiBawahLantai(String versiStaging,
            String versiTarget) {
        if (versiStaging != null && !versiStaging.isEmpty()) {
            return versiDiBawahLantai(versiStaging);
        }
        return versiDiBawahLantai(versiTarget);
    }

    // Audit 3487: fallback "latest" (aset versi target belum
    // terbit, URL tanpa versi) memasang versi NYATA yang bisa
    // lebih lama dari terpasang - anti-downgrade lama hanya
    // membandingkan versi yang diminta, jadi downgrade senyap
    // lolos dan AutoUpdate menilainya sukses. Versi nyata hasil
    // unduhan yang terbukti lebih lama dari terpasang wajib
    // ditolak di titik pasang (binary + web-vault).
    static boolean fallbackDowngrade(String versiNyata,
            String versiTerpasang) {
        if (versiNyata == null || versiNyata.isEmpty()
                || versiTerpasang == null
                || versiTerpasang.isEmpty()) {
            return false;
        }
        int banding = bandingVersi(versiNyata, versiTerpasang);
        // Audit 3645: prerelease senilai numerik mengganti
        // final (atau prerelease lain) adalah downgrade
        // senyap; final mengganti prerelease senilai
        // adalah kenaikan yang sah.
        return banding < 0 || (banding == 0
                && !ServerService.sufiksPrerelease(versiNyata)
                        .isEmpty()
                && !versiSamaPersis(versiNyata,
                        versiTerpasang));
    }

    // Audit 3570: anti-downgrade versi NYATA berlaku juga
    // aset non-fallback - tag vX berisi binary/payload vY
    // (Y<X, di atas lantai, SHA sah karena aset diganti/
    // mislabel) dulu tetap dipasang jalur non-eksplisit
    // walau Y lebih lama dari terpasang, lalu cek berikut
    // mengunduh ulang aset sama berulang-ulang.
    // Audit 3655: pengecualian eksplisit/pin dulu mematikan
    // penolakan total - pin v1.36.0 + terpasang v1.37.0 +
    // isi aset v1.35.0 terpasang senyap. Persetujuan pemilik
    // hanya untuk versi yang diminta persis; isi lebih lama
    // dari terpasang yang bukan versi diminta tetap ditolak
    // di semua jalur.
    static boolean unduhNyataDowngrade(String versiNyata,
            String versiTerpasang, String versiDiminta,
            boolean eksplisit, boolean terkunci) {
        if (!fallbackDowngrade(versiNyata, versiTerpasang)) {
            return false;
        }
        if (!eksplisit && !terkunci) {
            return true;
        }
        return !versiSamaPersis(versiNyata, versiDiminta);
    }

    // Audit 3058: keputusan penegakan lantai di titik
    // pakai pin - pin kosong lolos, pin di bawah lantai
    // ditolak. Murni agar teruji JVM (Audit 3067).
    static boolean pinBinaryDitolak(String pin) {
        return pin != null && !pin.isEmpty() && versiDiBawahLantai(pin);
    }

    // Audit 3262: keputusan penegakan lantai di titik pakai pin
    // web-vault - cermin pinBinaryDitolak, murni agar teruji JVM
    // (Audit 3067). Dulu jalur web-vault memakai langsung
    // pinBinaryDitolak sehingga tak ada predikat/tes yang
    // mengunci penolakan pin basi di jalur target (temuan E1).
    static boolean pinWebVaultDitolak(String pin) {
        return pinBinaryDitolak(pin);
    }

    // Audit 2788: true bila target lebih lama dari
    // yang terpasang (downgrade).
    // Audit 3645: target prerelease senilai terpasang
    // final ikut downgrade (peringatan bot).
    static boolean versiDowngrade(String terpasang, String target) {
        return fallbackDowngrade(target, terpasang);
    }

    static int bandingVersi(String a, String b) {
        int[] va = uraiVersi(a);
        int[] vb = uraiVersi(b);
        int n = Math.max(va.length, vb.length);
        for (int i = 0; i < n; i++) {
            int x = i < va.length ? va[i] : 0;
            int y = i < vb.length ? vb[i] : 0;
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    private static int[] uraiVersi(String v) {
        if (v == null) {
            return new int[0];
        }
        String t = v.trim();
        if (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1);
        }
        // Audit 3524: sufiks prerelease dibuang sebelum
        // segmentasi - dulu "1.33.0-rc.1" terurai [1,33,0,1]
        // sehingga bandingVersi terhadap lantai 1.33.0 = +1
        // dan cabang prerelease-di-lantai tak tercapai.
        // Kesetaraan ketat sufiks tetap urusan
        // versiSamaPersis/sufiksPrerelease (Audit 794).
        int strip = t.indexOf('-');
        if (strip >= 0) {
            t = t.substring(0, strip);
        }
        if (t.isEmpty()) {
            return new int[0];
        }

        int nSeg = 1;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == '.') {
                nSeg++;
            }
        }
        int[] keluar = new int[nSeg];
        int hitung = 0;
        int awal = 0;
        for (int i = 0; i <= t.length(); i++) {
            if (i == t.length() || t.charAt(i) == '.') {
                int angka = angkaAwalan(t.substring(awal, i));
                awal = i + 1;
                if (angka < 0) {
                    // Audit 979: segmen tak-angka/kosong memangkas
                    // versi dari segmen itu — di tengah sama seperti
                    // di ekor. Dulu posisi tengah mengembalikan
                    // array kosong (versi runtuh jadi 0.0.0) padahal
                    // normVersion menerima bentuknya.
                    break;
                }
                keluar[hitung++] = angka;
            }
        }
        if (hitung == keluar.length) {
            return keluar;
        }
        return java.util.Arrays.copyOf(keluar, hitung);
    }

    static int angkaAwalan(String segmen) {
        if (segmen == null) {
            return -1;
        }
        String t = segmen.trim();
        int n = 0;
        boolean ada = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            ada = true;
            n = n * 10 + (c - '0');
            if (n > 1000000) {
                return 1000000;
            }
        }
        return ada ? n : -1;
    }

    private static final java.util.regex.Pattern POLA_TAG_URL_ASET =
            java.util.regex.Pattern.compile("/v([0-9]+\\.[0-9]+\\.[0-9]+[^/]*)");

    private static final java.util.regex.Pattern POLA_PIN_VERSI =
            java.util.regex.Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(-[A-Za-z0-9.]+)?(\\+[A-Za-z0-9.-]+)?");
    private static final java.util.regex.Pattern POLA_TAG_AMAN =
            java.util.regex.Pattern.compile("[0-9][0-9A-Za-z.\\-]*");
    private static final java.util.regex.Pattern POLA_SPASI =
            java.util.regex.Pattern.compile("\\s+");

    static boolean hex64(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // Audit 3524: sufiks prerelease ikut terbawa agar gerbang
    // lantai melihat 1.33.0-beta apa adanya (dulu dibuang,
    // Audit 801, sehingga beta di lantai lolos sebagai final).
    private static final java.util.regex.Pattern VERSION_PATTERN =
            java.util.regex.Pattern.compile("\\d+\\.\\d+\\.\\d+(-[A-Za-z0-9.]+)?");

    private static final class MemoVersi {
        final String masuk;
        final String hasil;

        MemoVersi(String masuk, String hasil) {
            this.masuk = masuk;
            this.hasil = hasil;
        }
    }

    private static volatile MemoVersi memoBin = null;

    static String parseBinaryVersion(String raw) {
        if (raw == null) {
            return null;
        }
        MemoVersi memo = memoBin;
        if (memo != null && raw.equals(memo.masuk)) {
            return memo.hasil;
        }
        java.util.regex.Matcher m = VERSION_PATTERN.matcher(raw);
        String hasil = m.find() ? m.group() : null;
        memoBin = new MemoVersi(raw, hasil);
        return hasil;
    }

    static String detectVersion(Context ctx, File binary) {

        final java.util.concurrent.atomic.AtomicBoolean versiSelesai =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread versiWatchdog = null;
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(binary.getAbsolutePath(), "--version")
                    .redirectErrorStream(true);
            if (ctx != null && KernelCompat.legacyPerangkat()) {
                File shim = new File(ctx.getFilesDir(), "bin/" + KernelCompat.SHIM_ASSET);
                String shaShim = "";
                try {
                    // Audit 3702: cermin ensureShimFile -
                    // amanString, bukan getString mentah.
                    shaShim = TgBackup.amanString(
                            ctx.getSharedPreferences(ServerService.PREFS,
                                    Context.MODE_PRIVATE),
                            KEY_SHIM_SHA, "");
                } catch (Exception ignored) {
                }
                // Audit 3651: pin kosong = belum terverifikasi,
                // shim tak dimuat ke smoke test.
                if (shimBolehEksekusi(shim, shaShim)) {
                    pb.environment().put("LD_PRELOAD", shim.getAbsolutePath());
                }
            }
            p = pb.start();

            versiWatchdog = Util.pasangWatchdogProses(p, versiSelesai,
                    Util.BATAS_PROBE_VERSI_MS,
                    "vw-detect-watchdog");

            String first = null;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8))) {
                String baris;
                for (int i = 0; i < 10 && (baris = r.readLine()) != null; i++) {
                    if (ServerService.isNoiseLinker(baris)) {
                        continue;
                    }
                    first = baris;
                    break;
                }
            }
            versiSelesai.set(true);
            versiWatchdog.interrupt();

            boolean mati;
            try {
                mati = ServerService.waitForOrKill(p, 10_000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return null;
            }
            if (!mati) {
                return null;
            }
            // Audit 3661: exit code wajib dinilai - binary
            // yang mencetak versi lalu crash (SIGSEGV 139,
            // SIGILL di perangkat tertentu) dulu menghasilkan
            // versi sah dan dipasang menggantikan binary baik,
            // padahal SHA-nya lolos karena genuine. Vonis yang
            // sama dengan smoke test ServerService (Audit 3563).
            int kodeKeluar;
            try {
                kodeKeluar = p.exitValue();
            } catch (Exception e) {
                return null;
            }
            return ServerService.smokeVersiLolos(first, kodeKeluar)
                    ? parseBinaryVersion(first) : null;
        } catch (Exception e) {
            return null;
        } finally {

            versiSelesai.set(true);
            try {
                if (versiWatchdog != null) {
                    versiWatchdog.interrupt();
                }
            } catch (Exception ignored) {
            }
            ServerService.matikanProsesTegas(p, 2000);
        }
    }

    static String extractTag(String body) {
        if (body == null) {
            return null;
        }
        java.util.List<String> tag = pindaiTag(body, 1);
        return tag.isEmpty() ? null : tag.get(0);
    }

    static boolean isElf(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] h = new byte[20];
            int baca = 0;
            while (baca < h.length) {
                int n = in.read(h, baca, h.length - baca);
                if (n < 0) {
                    break;
                }
                baca += n;
            }
            if (baca < 20 || h[0] != 0x7F || h[1] != 'E'
                    || h[2] != 'L' || h[3] != 'F') {
                return false;
            }

            int mesin;
            if (h[5] == 2) {
                mesin = ((h[18] & 0xFF) << 8) | (h[19] & 0xFF);
            } else {
                mesin = (h[18] & 0xFF) | ((h[19] & 0xFF) << 8);
            }
            return mesin == 40;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean kodeSementara(int kode) {
        return kode == 403 || kode == 408 || kode == 429 || kode >= 500;
    }

    // Audit 3604: kode checksum yang tak boleh memicu coba
    // lagi unduhan (permanen/rate-limit, cermin Audit 3525).
    static boolean checksumTanpaCobaLagi(int kode) {
        return kode == 401 || kode == 403 || kode == 429;
    }

    // Murni (Audit 932): pecah badan checksum menjadi maksimal 200 baris,
    // tiap baris maksimal 4096 karakter, CR di ujung baris dibuang.
    static java.util.List<String> pecahBarisChecksum(String badan) {
        java.util.List<String> baris = new java.util.ArrayList<>();
        if (badan == null) {
            return baris;
        }
        int awal = 0;
        while (baris.size() < 200) {
            int nl = badan.indexOf('\n', awal);
            String b = nl < 0 ? badan.substring(awal)
                    : badan.substring(awal, nl);
            if (b.endsWith("\r")) {
                b = b.substring(0, b.length() - 1);
            }
            if (b.length() > 4096) {
                b = b.substring(0, 4096);
            }
            baris.add(b);
            if (nl < 0) {
                break;
            }
            awal = nl + 1;
        }
        return baris;
    }

    static HasilChecksum fetchChecksumRinci(Context ctx, String url,
                                                    int connectMs, int readMs) {

        if (url == null || !url.regionMatches(true, 0, "https://", 0, 8)) {
            return HasilChecksum.BELUM_TERBIT;
        }
        for (int coba = 1; coba <= 2; coba++) {
            HttpURLConnection c = null;
            try {
                c = open(ctx, url, connectMs, readMs);
                int kode = c.getResponseCode();
                if (kode != 200) {
                    // Audit 3604: 401/403/429 gagal-cepat tanpa
                    // coba ulang internal dan kodenya diteruskan
                    // ke pemanggil (bolehCobaLagiUnduh menolak).
                    if (checksumTanpaCobaLagi(kode)) {
                        return new HasilChecksum(null, true, kode);
                    }
                    if (kodeSementara(kode)) {
                        throw new IOException("HTTP " + kode);
                    }
                    return HasilChecksum.BELUM_TERBIT;
                }
                // Audit 932: badan dibaca dengan batas byte streaming lebih
                // dulu; readLine lama mengalokasikan satu baris utuh sebelum
                // batas 4096 sempat bekerja (OOM lolos dari catch Exception).
                String badan = new String(TgBackup.bacaTerbatas(
                        c.getInputStream(), 1024 * 1024), StandardCharsets.UTF_8);
                java.util.List<String> baris = pecahBarisChecksum(badan);
                String hex = pindaiHexDariBaris(baris, namaAssetDariUrl(url));
                if (hex == null) {
                    throw new IOException("HTTP 200 tanpa hex checksum");
                }
                return new HasilChecksum(hex, false);
            } catch (Exception e) {
                if (coba >= 2) {
                    return HasilChecksum.GANGGUAN;
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return HasilChecksum.GANGGUAN;
                }
            } finally {
                if (c != null) {
                    c.disconnect();
                }
            }
        }
        return HasilChecksum.GANGGUAN;
    }

    static final class HasilChecksum {
        final String hex;

        final boolean sementara;

        // Audit 3604: kode HTTP penyebab gangguan (0 bila
        // bukan galat HTTP) agar 401/403/429 tak hilang
        // tertelan frasa gangguan jaringan.
        final int kodeHttp;

        private HasilChecksum(String hex, boolean sementara) {
            this(hex, sementara, 0);
        }

        private HasilChecksum(String hex, boolean sementara, int kodeHttp) {
            this.hex = hex;
            this.sementara = sementara;
            this.kodeHttp = kodeHttp;
        }

        static final HasilChecksum BELUM_TERBIT = new HasilChecksum(null, false);

        static final HasilChecksum GANGGUAN = new HasilChecksum(null, true);
    }

    static final long JEDA_CEK_GANGGUAN_MS = 15L * 60L * 1000L;

    static final String KEY_CEK_GANGGUAN_AT = "cek_gangguan_at";

    static boolean dalamJedaCek(long terakhirGagal, long sekarang) {
        // Audit 3322: jam mundur (sekarang < terakhirGagal) dulu
        // Audit 3322: lolos dari jeda - `sekarang >= terakhirGagal`
        // Audit 3322: gugur sehingga cek jaringan langsung diulang,
        // Audit 3322: padahal stempel gangguan baru ditulis dan jam
        // Audit 3322: dinding tak bisa dipercaya. Fail-closed: jam
        // Audit 3322: mundur tetap di dalam jeda (hemat request);
        // Audit 3322: jeda berakhir dengan sendirinya saat jam maju
        // Audit 3322: melewati stempel. Simetris dengan
        // Audit 3322: bolehCobaUnduhLagi (Audit 3310).
        if (terakhirGagal <= 0) {
            return false;
        }
        if (sekarang < terakhirGagal) {
            return terakhirGagal - sekarang <= JEDA_CEK_GANGGUAN_MS;
        }
        return sekarang - terakhirGagal < JEDA_CEK_GANGGUAN_MS;
    }

    // Audit 3722: label nama aset pada satu baris
    // checksum; null bila baris hex telanjang tanpa
    // label, "" bila ada isi lain tapi label tak
    // dikenali. Format sah: "<hex>  [*]<nama>"
    // (sha256sum CI), "SHA256 (<nama>) = <hex>" (BSD),
    // "<hex>=<nama>", "<nama>=<hex>".
    static String namaLabelChecksum(String baris) {
        if (baris == null) {
            return "";
        }
        String b = baris.replace("\uFEFF", "").trim();
        if (b.isEmpty() || b.length() > 4096) {
            return "";
        }
        // Audit 3785: label BSD diparsing manual linear,
        // Audit 3785: bukan regex - pola lama tumpang
        // Audit 3785: tindih spasi (\\s* vs grup malas)
        // Audit 3785: sehingga baris jahat ber-spasi
        // Audit 3785: panjang memicu ReDoS polinomial
        // Audit 3785: (CodeQL #7). Batas baris 4096 sama
        // Audit 3785: dengan pecahBarisChecksum; label
        // Audit 3785: dibatasi 512 agar nama aset wajar.
        if (b.regionMatches(true, 0, "SHA256", 0, 6)) {
            int i = 6;
            while (i < b.length() && b.charAt(i) <= ' ') {
                i++;
            }
            if (i < b.length() && b.charAt(i) == '(') {
                int tutup = b.indexOf(')', i + 1);
                if (tutup > i + 1) {
                    String label = b.substring(i + 1, tutup).trim();
                    int k = tutup + 1;
                    while (k < b.length() && b.charAt(k) <= ' ') {
                        k++;
                    }
                    if (!label.isEmpty() && label.length() <= 512
                            && k < b.length() && b.charAt(k) == '=') {
                        return label;
                    }
                }
            }
        }
        java.util.regex.Matcher m;
        m = java.util.regex.Pattern.compile(
                "^[0-9a-fA-F]{64}\\s+\\*?(\\S.*)$").matcher(b);
        if (m.find()) {
            return m.group(1).trim();
        }
        m = java.util.regex.Pattern.compile(
                "^[0-9a-fA-F]{64}=(\\S+)$").matcher(b);
        if (m.find()) {
            return m.group(1).trim();
        }
        m = java.util.regex.Pattern.compile(
                "^(\\S+)=[0-9a-fA-F]{64}$").matcher(b);
        if (m.find()) {
            String label = m.group(1).trim();
            return label.equalsIgnoreCase("sha256") ? null : label;
        }
        return hex64(b) ? null : "";
    }

    // Audit 3722: nama dasar label (buang awalan jalur
    // "./" atau folder) untuk dibandingkan persis.
    static String namaDasarLabel(String label) {
        String l = label == null ? "" : label.trim();
        int miring = Math.max(l.lastIndexOf('/'),
                l.lastIndexOf('\\'));
        return miring < 0 ? l : l.substring(miring + 1);
    }

    static String pindaiHexDariBaris(java.util.List<String> baris, String namaAsset) {
        if (baris == null) {
            return null;
        }
        String kunci = namaAsset == null ? "" : namaAsset.trim();
        if (kunci.isEmpty()) {
            String satuSatunya = null;
            for (String b : baris) {
                String dapat = pindaiHexChecksum(b);
                if (dapat != null) {
                    if (satuSatunya != null
                            && !satuSatunya.equals(dapat)) {
                        return null;
                    }
                    satuSatunya = dapat;
                }
            }
            return satuSatunya;
        }
        // Audit 3722: pencocokan label wajib PERSIS nama
        // aset - substring lama menerima baris
        // "web-vault.zip.bak"/"xweb-vault.zip", dan
        // fallback satu-hex menerima berkas .sha256 yang
        // isinya berlabel aset lain (salah label) sebagai
        // hash target. Kini: baris berlabel hanya cocok
        // bila nama dasarnya persis; hex telanjang tanpa
        // label hanya diterima bila tak ada baris berlabel
        // sama sekali di berkas itu.
        String kandidat = null;
        String telanjang = null;
        boolean adaLabel = false;
        for (String b : baris) {
            String dapat = pindaiHexChecksum(b);
            if (dapat == null) {
                continue;
            }
            String label = namaLabelChecksum(b);
            if (label == null) {
                if (telanjang != null && !telanjang.equals(dapat)) {
                    return null;
                }
                telanjang = dapat;
                continue;
            }
            if (label.isEmpty()) {
                adaLabel = true;
                continue;
            }
            adaLabel = true;
            if (namaDasarLabel(label).equalsIgnoreCase(kunci)) {
                if (kandidat != null && !kandidat.equals(dapat)) {
                    return null;
                }
                kandidat = dapat;
            }
        }
        if (kandidat != null) {
            return kandidat;
        }
        return adaLabel ? null : telanjang;
    }

    static String namaAssetDariUrl(String url) {
        if (url == null) {
            return "";
        }
        String u = url.trim();
        int potong = u.length();
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '?' || c == '#') {
                potong = i;
                break;
            }
        }
        u = u.substring(0, potong);
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        int miring = u.lastIndexOf('/');
        String nama = miring < 0 ? u : u.substring(miring + 1);
        if (nama.endsWith(".sha256")) {
            nama = nama.substring(0, nama.length() - ".sha256".length());
        }
        return nama;
    }

    static boolean mengandungAbaikanHuruf(String hay, String jarumKecil) {
        if (hay == null || jarumKecil == null || jarumKecil.isEmpty()) {
            return false;
        }
        int n = hay.length();
        int m = jarumKecil.length();
        if (m > n) {
            return false;
        }
        for (int i = 0; i <= n - m; i++) {
            if (hay.regionMatches(true, i, jarumKecil, 0, m)) {
                return true;
            }
        }
        return false;
    }

    static String pindaiHexChecksum(String line) {
        if (line == null) {
            return null;
        }

        String bersih = line.indexOf('\uFEFF') >= 0 ? line.replace("\uFEFF", "") : line;
        bersih = bersih.trim();
        if (bersih.isEmpty()) {
            return null;
        }
        for (String tok : POLA_SPASI.split(bersih)) {

            int dari = 0;
            while (true) {
                int eq = tok.indexOf('=', dari);
                String bagian = eq < 0 ? tok.substring(dari) : tok.substring(dari, eq);
                String t = bagian.trim();
                if (hex64(t)) {
                    return t.toLowerCase(Locale.US);
                }
                if (eq < 0) {
                    break;
                }
                dari = eq + 1;
            }
        }
        return null;
    }

    static String toHex(byte[] digest) {
        return Util.heks(digest);
    }

    static long panjangKonten(HttpURLConnection dl) {
        try {
            String v = dl.getHeaderField("Content-Length");
            if (v != null) {
                long n = Long.parseLong(v.trim());
                if (n >= 0) {
                    return n;
                }
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    static boolean expectedHexEquals(String expectedHex, String gotHex) {
        if (expectedHex == null || gotHex == null) {
            return false;
        }

        int aAwal = 0;
        int aAkhir = expectedHex.length();
        while (aAwal < aAkhir && expectedHex.charAt(aAwal) <= ' ') {
            aAwal++;
        }
        while (aAkhir > aAwal && expectedHex.charAt(aAkhir - 1) <= ' ') {
            aAkhir--;
        }
        int bAwal = 0;
        int bAkhir = gotHex.length();
        while (bAwal < bAkhir && gotHex.charAt(bAwal) <= ' ') {
            bAwal++;
        }
        while (bAkhir > bAwal && gotHex.charAt(bAkhir - 1) <= ' ') {
            bAkhir--;
        }
        if (aAkhir - aAwal != bAkhir - bAwal) {
            return false;
        }
        int beda = 0;
        for (int i = 0; i < aAkhir - aAwal; i++) {
            char ca = expectedHex.charAt(aAwal + i);
            char cb = gotHex.charAt(bAwal + i);
            if (ca >= 'A' && ca <= 'F') {
                ca = (char) (ca + 32);
            }
            if (cb >= 'A' && cb <= 'F') {
                cb = (char) (cb + 32);
            }
            beda |= ca ^ cb;
        }
        return beda == 0;
    }

    static String sha256Hex(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = Util.mdSha256();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
            return toHex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    static boolean amanEntriZip(String nama) {
        if (nama == null || nama.isEmpty()) {
            return false;
        }
        String n = nama.replace('\\', '/');
        if (n.isEmpty() || n.charAt(0) == '/' || n.contains(":") || n.contains("//")
                || n.equals("..") || n.startsWith("../")
                || n.contains("/../") || n.endsWith("/..")) {
            return false;
        }

        if (n.equals(".") || n.startsWith("./")
                || n.contains("/./") || n.endsWith("/.")) {
            return false;
        }

        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    static boolean tautanSimbol(File file) {
        if (file == null) {
            return false;
        }
        try {
            File absolut = file.getAbsoluteFile();
            File induk = absolut.getParentFile();
            if (induk == null) {
                return false;
            }
            // Audit 3434 (tindak lanjut): tautan gantung tak teresolusi
            // Audit 3434 (tindak lanjut): lewat daftar induk - getCanonicalFile()
            // Audit 3434 (tindak lanjut): untuk tautan gantung mengembalikan
            // Audit 3434 (tindak lanjut): jalur induk + nama di JVM tertentu
            // Audit 3434 (tindak lanjut): (Temurin 17: realpath gagal ENOENT lalu
            // Audit 3434 (tindak lanjut): JDK jatuh ke induk + nama), sehingga
            // Audit 3434 (tindak lanjut): sama persis dengan kanonTanpaTautan
            // Audit 3434 (tindak lanjut): dan perbandingan kanonik salah menilai
            // Audit 3434 (tindak lanjut): bukan-tautan (CI merah: tes
            // Audit 3434 (tindak lanjut): deleteRecursiveAudit3434 :764).
            // Audit 3434 (tindak lanjut): Entri yang ADA di daftar induk tapi
            // Audit 3434 (tindak lanjut): tak teresolusi = tautan gantung;
            // Audit 3434 (tindak lanjut): entri yang tak ada = benar hilang.
            if (!file.exists()) {
                String[] daftar = induk.list();
                if (daftar != null) {
                    for (String nama : daftar) {
                        if (absolut.getName().equals(nama)) {
                            return true;
                        }
                    }
                    return false;
                }
                // Audit 3434 (tindak lanjut): list() gagal: jatuh ke
                // Audit 3434 (tindak lanjut): perbandingan kanonik di bawah.
            }
            File kanonTanpaTautan = new File(induk.getCanonicalFile(), absolut.getName());
            return !absolut.getCanonicalFile().equals(kanonTanpaTautan);
        } catch (Exception e) {

            return true;
        }
    }


    // Audit 3703: hapus pohon iteratif, bukan rekursif -
    // pohon hasil ekstrak zip bisa bersarang ribuan
    // tingkat dan rekursi tanpa batas kedalaman melempar
    // StackOverflowError (Error, tak tertangkap catch
    // Exception di sekitar swap) di tengah pembersihan
    // staging. Tumpukan eksplisit + urutan terbalik
    // (anak sebelum induk); tautan simbol tak ditelusuri,
    // hanya tautannya yang dihapus (Audit 3434).
    static boolean dalamPohonHapus(String kanonAkar, File f,
            boolean tautan) {
        try {
            String kanon;
            if (tautan) {
                File induk = f.getAbsoluteFile().getParentFile();
                if (induk == null) {
                    return false;
                }
                kanon = new File(induk.getCanonicalFile(),
                        f.getName()).getPath();
            } else {
                kanon = f.getCanonicalPath();
            }
            return kanon.equals(kanonAkar)
                    || kanon.startsWith(kanonAkar + File.separator);
        } catch (Exception e) {
            return false;
        }
    }

    static void deleteRecursive(File file) {
        if (file == null) {
            return;
        }
        if (tautanSimbol(file)) {
            file.delete();
            return;
        }
        if (!file.exists()) {
            return;
        }
        String kanonAkar;
        try {
            kanonAkar = file.getCanonicalPath();
        } catch (Exception e) {
            return;
        }
        java.util.Deque<File> antre =
                new java.util.ArrayDeque<>();
        java.util.List<File> urutan =
                new java.util.ArrayList<>();
        antre.push(file);
        while (!antre.isEmpty()) {
            File f = antre.pop();
            boolean tautan = tautanSimbol(f);
            if (!dalamPohonHapus(kanonAkar, f, tautan)) {
                continue;
            }
            if (tautan) {
                urutan.add(f);
                continue;
            }
            if (!f.exists()) {
                continue;
            }
            urutan.add(f);
            if (f.isDirectory()) {
                if (tautanSimbol(f)
                        || !dalamPohonHapus(kanonAkar, f, false)) {
                    continue;
                }
                File[] children = f.listFiles();
                if (children != null) {
                    for (File c : children) {
                        antre.push(c);
                    }
                }
            }
        }
        for (int i = urutan.size() - 1; i >= 0; i--) {
            File f = urutan.get(i);
            if (dalamPohonHapus(kanonAkar, f, tautanSimbol(f))) {
                f.delete();
            }
        }
    }
}
