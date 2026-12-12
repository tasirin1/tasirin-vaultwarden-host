package com.tasirin.vaultwardenhost;

import android.content.Context;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Enumeration;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

public final class HttpsCompat {

    // Audit 3536: factory + stempel bangun satu holder
    // atomik - dulu dua volatile terpisah, pembaca bisa
    // mengambil factory lama lalu stempel baru sehingga
    // factory basi dinilai segar dan bangun-ulang 24 jam
    // terlewat.
    static final class CacheFactory {
        final SSLSocketFactory factory;
        final long dibangunPada;

        // Audit 3607: batas wall-clock notAfter root bundel
        // terpasang terdekat - cache tak menahan root yang
        // kedaluwarsa di tengah umur 24 jamnya.
        final long batasRootMs;

        // Audit 3654: awal jendela wall-clock cache -
        // jam dinding yang bergerak keluar jendela
        // [awalRootMs, batasRootMs] (mis. jam STB salah
        // saat bangun lalu dibetulkan) memaksa bangun
        // ulang agar root terlewati dipertimbangkan lagi.
        final long awalRootMs;

        CacheFactory(SSLSocketFactory factory, long dibangunPada) {
            this(factory, dibangunPada, Long.MAX_VALUE);
        }

        CacheFactory(SSLSocketFactory factory, long dibangunPada,
                long batasRootMs) {
            this(factory, dibangunPada, batasRootMs, 0);
        }

        CacheFactory(SSLSocketFactory factory, long dibangunPada,
                long batasRootMs, long awalRootMs) {
            this.factory = factory;
            this.dibangunPada = dibangunPada;
            this.batasRootMs = batasRootMs;
            this.awalRootMs = awalRootMs;
        }
    }

    static SSLSocketFactory factorySegarDari(CacheFactory cache, long kini) {
        return factorySegarDari(cache, kini, System.currentTimeMillis());
    }

    static SSLSocketFactory factorySegarDari(CacheFactory cache, long kini,
            long kiniWallMs) {
        return (cache != null && cache.factory != null
                && cacheFactorySegar(cache.dibangunPada, kini)
                && kiniWallMs >= cache.awalRootMs
                && kiniWallMs <= cache.batasRootMs)
                ? cache.factory : null;
    }

    private static volatile CacheFactory cacheBundel;

    // Audit 3495: factory kedua TANPA root bundel untuk host
    // non-GitHub (mis. api.telegram.org) - root bundel rantai
    // GitHub tak lagi jadi trust anchor semua host.
    private static volatile CacheFactory cacheSistem;

    // Audit 3495: host yang boleh memakai root bundel
    // github-chain.pem. Selain ini (Telegram dll) hanya
    // anchor sistem Android.
    static boolean hostGithub(String host) {
        // Audit 3607: sama persis allowlist redirect
        // Util.hostGithubAman - host konten pengguna
        // (raw.githubusercontent.com dll) tak lagi memakai
        // root bundel.
        return Util.hostGithubAman(host);
    }

    // Audit 3495: root bundel hanya jadi anchor bila masa
    // berlakunya mencakup kini; PKIX tak memeriksa masa
    // berlaku anchor, jadi root kedaluwarsa/belum valid yang
    // di-distrust Android dulu tetap dipercaya selamanya.
    static boolean sertifikatBerlaku(long notBeforeMs, long notAfterMs,
            long kiniMs) {
        return notBeforeMs >= 0 && notAfterMs >= notBeforeMs
                && kiniMs >= notBeforeMs && kiniMs <= notAfterMs;
    }

    // Audit 3654: jendela wall-clock cache dari satu root
    // bundel - hasil {awal, batas} sesudah root ini
    // dipertimbangkan pada kiniMs. Root terpasang
    // menyempitkan jendela ke masa berlakunya; root
    // terlewati karena belum valid membatasi batas ke
    // notBefore-1 (jam dibetulkan melewatinya = bangun
    // ulang, root kini terpasang); root terlewati karena
    // kedaluwarsa menaikkan awal ke notAfter+1 (jam
    // dibetulkan mundur ke masa berlakunya = bangun
    // ulang). Dulu root terlewati tak menyentuh batas
    // sama sekali, jadi factory yang dibangun saat jam
    // STB salah menahan keystore tanpa root itu 24 jam.
    static long[] jendelaRootBundel(long notBeforeMs,
            long notAfterMs, long kiniMs, long awal, long batas) {
        if (notBeforeMs < 0 || notAfterMs < notBeforeMs) {
            return new long[] {awal, batas};
        }
        if (sertifikatBerlaku(notBeforeMs, notAfterMs, kiniMs)) {
            return new long[] {Math.max(awal, notBeforeMs),
                    Math.min(batas, notAfterMs)};
        }
        if (kiniMs < notBeforeMs) {
            return new long[] {awal,
                    Math.min(batas, notBeforeMs - 1)};
        }
        return new long[] {Math.max(awal, notAfterMs + 1), batas};
    }

    // Audit 2851: factory tak lagi abadi - sesudah 24 jam
    // dibangun ulang agar pencabutan/distrust root CA di
    // store sistem ikut berlaku tanpa restart aplikasi.
    static final long UMUR_MAKS_CACHE_MS = 24L * 3600 * 1000;

    static boolean cacheFactorySegar(long dibangunPada, long kini) {
        return dibangunPada > 0 && kini >= dibangunPada
                && kini - dibangunPada < UMUR_MAKS_CACHE_MS;
    }

    // Audit 3607: jeda bangun per sisi - kegagalan factory
    // bundel tak memblokir factory sistem dan sebaliknya.
    private static volatile long bangunGagalBundelAt = 0;
    private static volatile long bangunGagalSistemAt = 0;

    static long bangunGagalAtUntuk(boolean pakaiBundel) {
        return pakaiBundel ? bangunGagalBundelAt : bangunGagalSistemAt;
    }

    private static void catatBangunGagal(boolean pakaiBundel) {
        if (pakaiBundel) {
            bangunGagalBundelAt = android.os.SystemClock.elapsedRealtime();
        } else {
            bangunGagalSistemAt = android.os.SystemClock.elapsedRealtime();
        }
    }

    private static void bersihkanBangunGagal(boolean pakaiBundel) {
        if (pakaiBundel) {
            bangunGagalBundelAt = 0;
        } else {
            bangunGagalSistemAt = 0;
        }
    }

    static final long JEDA_BANGUN_GAGAL_MS = 60_000;

    // Audit 2849: teks peringatan (atau null) untuk masa
    // berlaku sertifikat bundel rantai GitHub.
    static String peringatanRantaiBerkas(long[] notAfterMs, long kiniMs) {
        if (notAfterMs == null) {
            return null;
        }
        long terdekat = Long.MAX_VALUE;
        for (long na : notAfterMs) {
            if (na < 0) {
                continue;
            }
            if (na <= kiniMs) {
                return "Berkas rantai sertifikat GitHub memuat sertifikat"
                        + " yang SUDAH kedaluwarsa - perbarui aplikasi agar"
                        + " cek update/unduh binary tetap bisa jalan.";
            }
            if (na < terdekat) {
                terdekat = na;
            }
        }
        if (terdekat != Long.MAX_VALUE
                && terdekat - kiniMs < 180L * 24 * 3600 * 1000) {
            return "Sertifikat di berkas rantai GitHub ada yang"
                    + " kedaluwarsa dalam 180 hari - perbarui aplikasi.";
        }
        return null;
    }

    private static final class JedaBangunTrust extends Exception {
    }

    static boolean bolehBangunTrust(long gagalAt, long kini) {
        return gagalAt <= 0 || kini < gagalAt || kini - gagalAt >= JEDA_BANGUN_GAGAL_MS;
    }

    private static volatile String[] protokolCache = null;
    private static volatile String[] cipherCache = null;
    // Audit 1600: daftar MENTAH yang didukung platform di-cache
    // juga — nilainya konstan seumur proses, jadi
    // getSupportedProtocols/getSupportedCipherSuites tak perlu
    // dipanggil (dan hasilnya tak perlu di-clone) per soket.
    private static volatile String[] mentahProtokol = null;
    private static volatile String[] mentahCipher = null;

    static String[] pilihProtokol(String[] didukung) {
        if (didukung == null || didukung.length == 0) {
            return new String[0];
        }
        int n = 0;
        for (String p : didukung) {
            if ("TLSv1.3".equals(p) || "TLSv1.2".equals(p)) {
                n++;
            }
        }
        String[] keluar = new String[n];
        int i = 0;
        for (String p : didukung) {
            if ("TLSv1.3".equals(p) || "TLSv1.2".equals(p)) {
                keluar[i++] = p;
            }
        }
        return keluar;
    }

    static boolean semuaProtokolDidukung(String[] protokol, String[] didukung) {
        if (protokol == null || didukung == null) {
            return false;
        }
        for (String p : protokol) {
            boolean ada = false;
            for (String d : didukung) {
                if (p.equals(d)) {
                    ada = true;
                    break;
                }
            }
            if (!ada) {
                return false;
            }
        }
        return true;
    }

    static String[] protokolCadangan(String[] dipilih, String[] didukung) {
        if (dipilih == null || didukung == null) {
            return new String[0];
        }
        java.util.List<String> hasil = new java.util.ArrayList<>();
        for (String p : dipilih) {
            for (String d : didukung) {
                if (p.equals(d)) {
                    hasil.add(p);
                    break;
                }
            }
        }
        return hasil.toArray(new String[0]);
    }

    static String[] cipherCadangan(String[] dipilih, String[] didukung) {
        return protokolCadangan(dipilih, didukung);
    }

    // Audit 3711: hasil saringan kosong tak boleh di-cache
    // - soket pertama atypical tanpa TLS1.2+/cipher kuat
    // dulu meracuni cache (mentah + hasil) sehingga semua
    // koneksi gagal gerbang sampai factory dibangun ulang,
    // dan cabang pulihnya mati untuk array kosong.
    static boolean bolehCacheHasilTls(String[] hasil) {
        return hasil != null && hasil.length > 0;
    }

    static boolean saringanSiap(String[] protokol, String[] cipher) {
        return protokol != null && protokol.length > 0
                && cipher != null && cipher.length > 0;
    }

    // Audit 3047: keadaan soket AKTUAL (dibaca balik)
    // harus sama dengan yang berhasil dipasang -
    // setter yang gagal total atau diam-diam tak
    // menerapkan tak boleh lolos hanya karena array
    // hitungannya bagus. terpasang null = pemasangan
    // gagal total = tidak sesuai.
    static boolean keadaanSoketSesuai(String[] terpasang, String[] aktual) {
        if (terpasang == null || aktual == null) {
            return false;
        }
        if (terpasang.length != aktual.length) {
            return false;
        }
        java.util.Set<String> a = new java.util.HashSet<>(
                java.util.Arrays.asList(terpasang));
        java.util.Set<String> b = new java.util.HashSet<>(
                java.util.Arrays.asList(aktual));
        return a.equals(b);
    }

    // Audit 3535: soket yang gagal gerbang nyalakan wajib
    // ditutup - dulu tiga throw membocorkan FD sampai GC dan
    // soket non-SSL lolos apa adanya (plaintext fail-open).
    static boolean tutupSoketGagal(Socket s) {
        if (s == null) {
            return false;
        }
        try {
            s.close();
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean cipherKuat(String c) {
        if (c == null) {
            return false;
        }
        if (c.contains("RC4") || c.contains("DES") || c.contains("MD5")
                || c.contains("NULL") || c.contains("anon") || c.contains("ANON")
                || c.contains("EXPORT") || c.contains("EMPTY")
                // Audit 3531: CBC + MAC SHA1 bukan cipher kuat
                // walau ECDHE/DHE - dulu lolos daftar hitam dan
                // MITM bisa memaksa turun ke CBC-SHA1.
                || c.contains("_CBC_") || c.contains("SHA1")
                || c.endsWith("_SHA")) {
            return false;
        }
        // Audit 1515: wajib forward secrecy — pertukaran kunci
        // ECDHE/DHE, atau suite TLS 1.3 (nama TLS_AES_*/
        // TLS_CHACHA20_* yang FS menurut desain protokol).
        // Cara lama menerima SALAH SATU penanda enkripsi saja,
        // jadi cipher RSA statis (TLS_RSA_WITH_AES_256_CBC_SHA,
        // TLS_RSA_WITH_AES_128_GCM_SHA256) lolos tanpa FS.
        // Hasil saringan kosong menggagalkan koneksi di
        // nyalakan (Audit 2763): bawaan platform tidak lagi
        // dipakai diam-diam.
        if (c.contains("ECDHE") || c.contains("_DHE_")) {
            return true;
        }
        return c.startsWith("TLS_AES_") || c.startsWith("TLS_CHACHA20_");
    }

    static String[] saringCipher(String[] didukung) {
        if (didukung == null || didukung.length == 0) {
            return new String[0];
        }
        int n = 0;
        for (String c : didukung) {
            if (cipherKuat(c)) {
                n++;
            }
        }
        String[] keluar = new String[n];
        int i = 0;
        for (String c : didukung) {
            if (cipherKuat(c)) {
                keluar[i++] = c;
            }
        }
        return keluar;
    }

    static javax.net.ssl.SSLSocketFactory bungkusTls12(
            javax.net.ssl.SSLSocketFactory bawaan) {
        if (bawaan == null) {
            return null;
        }
        return new PabrikTls12(bawaan);
    }

    private HttpsCompat() {
    }

    // Audit 2848: galat bangun trust terakhir, agar cabang
    // jeda di apply() bisa melaporkan sebab saat membatalkan
    // koneksi (dulu koneksi jalan diam-diam dengan trust bawaan).
    // Audit 3710: sebab dipisah per sisi seperti jeda bangun
    // (Audit 3607) - dulu satu field bersama, bangun sukses
    // sisi lain menghapus sebab sisi yang masih dalam jeda
    // sehingga log jeda mencatat "Sebab: null".
    static volatile Exception galatBangunBundelTerakhir;
    static volatile Exception galatBangunSistemTerakhir;

    static Exception galatBangunTerakhirUntuk(boolean pakaiBundel) {
        return pakaiBundel ? galatBangunBundelTerakhir
                : galatBangunSistemTerakhir;
    }

    static void catatGalatBangun(boolean pakaiBundel, Exception e) {
        if (pakaiBundel) {
            galatBangunBundelTerakhir = e;
        } else {
            galatBangunSistemTerakhir = e;
        }
    }

    static void bersihkanGalatBangun(boolean pakaiBundel) {
        catatGalatBangun(pakaiBundel, null);
    }

    // Audit 2848: apply kini GAGAL TERTUTUP. Dulu kegagalan
    // membangun trust tambahan hanya dicatat lalu koneksi
    // jalan dengan trust bawaan platform - seluruh pertahanan
    // tambahan (pengecualian CA user + pin rantai GitHub)
    // hilang diam-diam, persis celah issue ini. Kini apply
    // melempar IOException; keempat pemanggil (Updater +
    // tiga jalur TgBackup) berada di metode throws Exception
    // atau menangkap-lalu-melempar-ulang, jadi koneksi batal
    // dengan pesan jelas, bukan terdegradasi diam-diam.
    // Audit 3537: koneksi non-HTTPS yang sampai ke apply
    // adalah kebocoran plaintext (redirect http lolos
    // penjaga pemanggil) - gagal tertutup + catat, bukan
    // no-op diam-diam.
    static boolean koneksiWajibHttps(boolean https) {
        return https;
    }

    public static void apply(HttpURLConnection c, Context ctx)
            throws java.io.IOException {
        if (!koneksiWajibHttps(c instanceof HttpsURLConnection)) {
            String url = "";
            try {
                url = c == null || c.getURL() == null ? ""
                        : c.getURL().getProtocol() + "://"
                                + c.getURL().getHost();
            } catch (Exception ignored) {
            }
            try {
                ServerService.catatLog("[app] Koneksi non-HTTPS ditolak"
                        + " HttpsCompat (" + url + ") - plaintext"
                        + " tidak diteruskan.");
            } catch (Exception ignored) {
            }
            throw new java.io.IOException("Koneksi non-HTTPS ditolak"
                    + " demi keamanan (plaintext tidak diteruskan).");
        }
        if (c instanceof HttpsURLConnection) {
            // Audit 3495: root bundel hanya untuk host
            // GitHub; host lain (Telegram) anchor sistem saja.
            String host = c.getURL() == null ? null : c.getURL().getHost();
            boolean pakaiBundel = hostGithub(host);
            try {
                ((HttpsURLConnection) c).setSSLSocketFactory(
                        socketFactory(ctx, pakaiBundel));
            } catch (JedaBangunTrust jeda) {
                Exception sebab = galatBangunTerakhirUntuk(pakaiBundel);
                catatGagalTrust(new Exception("Trust tambahan belum"
                        + " terbangun (jeda bangun ulang); koneksi"
                        + " DIBATALKAN agar tidak memakai trust bawaan"
                        + " Android. Sebab: " + sebab));
                throw new java.io.IOException("Trust tambahan belum"
                        + " terbangun (jeda bangun ulang) - koneksi"
                        + " dibatalkan agar tidak memakai trust bawaan"
                        + " Android.", sebab);
            } catch (Exception e) {
                // Audit 3153: sebab jeda bangun trust dulu
                // bisa null/basi - sebab per sisi hanya
                // ditulis di catch socketFactory, bukan di
                // sini, padahal catch inilah yang memulai
                // jeda (bangunGagalAt) bila setSSLSocketFactory
                // sendiri yang gagal. Kini keduanya selalu
                // ditulis berpasangan.
                catatBangunGagal(pakaiBundel);
                catatGalatBangun(pakaiBundel, e);
                catatGagalTrust(e);
                throw new java.io.IOException("Trust tambahan gagal"
                        + " dibangun - koneksi dibatalkan agar tidak"
                        + " memakai trust bawaan Android.", e);
            }
        }
    }

    // Audit 1469: getter gagalTrustTerakhir() dihapus (mati —
    // produksi membaca field ini langsung); field kini
    // package-private agar uji bisa membacanya tanpa getter.
    static volatile String gagalTrustTerakhir;

    static boolean sinyalGagalTrust(String sebelumnya, String kini) {
        return kini != null && !kini.equals(sebelumnya);
    }

    static void catatGagalTrust(Exception e) {
        String kini = String.valueOf(e);
        try {
            android.util.Log.w("HttpsCompat", "Gagal pasang trust tambahan: " + e);
        } catch (Exception ignored) {
        }
        if (sinyalGagalTrust(gagalTrustTerakhir, kini)) {
            gagalTrustTerakhir = kini;
            try {
                // Audit 3046: teks lama berbohong ("koneksi
                // memakai trust bawaan") - sejak Audit 2848
                // apply() selalu melempar dan koneksi batal.
                ServerService.catatLog("[app] Trust tambahan GitHub gagal"
                        + " dipasang (" + kini + "); koneksi DIBATALKAN"
                        + " (tidak diteruskan dengan trust bawaan).");
            } catch (Exception ignored) {
            }
        }
    }

    static boolean aliasCaSistem(String alias) {
        return alias != null && !alias.startsWith("user:");
    }

    private static final java.security.SecureRandom ACAK_SSL = new java.security.SecureRandom();

    static java.security.SecureRandom acakBersama() {
        return ACAK_SSL;
    }

    private static SSLSocketFactory socketFactory(Context ctx,
            boolean pakaiBundel) throws Exception {
        SSLSocketFactory f = factorySegarDari(
                pakaiBundel ? cacheBundel : cacheSistem,
                android.os.SystemClock.elapsedRealtime());
        if (f != null) {
            return f;
        }
        synchronized (HttpsCompat.class) {

            f = factorySegarDari(pakaiBundel ? cacheBundel : cacheSistem,
                    android.os.SystemClock.elapsedRealtime());
            if (f != null) {
                return f;
            }
            if (!bolehBangunTrust(bangunGagalAtUntuk(pakaiBundel),
                    android.os.SystemClock.elapsedRealtime())) {
                throw new JedaBangunTrust();
            }
            try {
                return bangunFactory(ctx, pakaiBundel);
            } catch (Exception e) {
                catatBangunGagal(pakaiBundel);
                catatGalatBangun(pakaiBundel, e);
                throw e;
            }
        }
    }

    // Lantai CA sistem yang dianggap enumerasi UTUH. Store Android utuh
    // berisi jauh di atas 100 CA; enumerasi yang terpotong di tengah
    // (sebagian alias gagal dibaca, galatnya ditelan) bisa menyisakan
    // segelintir CA — factory sekurus itu tak boleh tercache permanen
    // (Audit 839, lanjutan Audit 811). Gagal mencapai lantai = lempar,
    // diproses mekanisme jeda-bangun-ulang seperti enumerasi nol.
    static final int LANTAI_CA_SISTEM = 50;

    static boolean trustSistemCukup(int jumlahCaSistem) {
        return jumlahCaSistem >= LANTAI_CA_SISTEM;
    }

    // Audit 3712: batas iterasi enumerasi alias CA -
    // nextElement yang selalu melempar dulu ditelan
    // continue tanpa jaminan maju di dalam synchronized
    // kelas, sehingga store CA rusak bisa menggantung
    // seluruh HTTPS selamanya. Store utuh berisi ratusan
    // alias; batas ini jauh di atasnya.
    static final int BATAS_ENUMERASI_ALIAS_CA = 5000;

    static boolean lanjutEnumerasiAliasCa(int iterasi) {
        return iterasi < BATAS_ENUMERASI_ALIAS_CA;
    }

    private static SSLSocketFactory bangunFactory(Context ctx,
            boolean pakaiBundel) throws Exception {
        synchronized (HttpsCompat.class) {
            // Audit 3059: cache basi jangan dikembalikan -
            // socketFactory memanggil metode ini justru
            // untuk membangun ulang sesudah 24 jam
            // (Audit 2851); penjaga lama mengembalikan
            // cache apa pun, membuat cabang bangun-ulang
            // di bawahnya tak terjangkau.
            SSLSocketFactory fAda = factorySegarDari(
                    pakaiBundel ? cacheBundel : cacheSistem,
                    android.os.SystemClock.elapsedRealtime());
            if (fAda != null) {
                return fAda;
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int jumlahCaSistem = 0;
            try {
                KeyStore sys = KeyStore.getInstance("AndroidCAStore");
                sys.load(null, null);
                Enumeration<String> aliases = sys.aliases();
                int iterasiAlias = 0;
                while (lanjutEnumerasiAliasCa(iterasiAlias++)
                        && aliases.hasMoreElements()) {
                    String a;
                    try {
                        a = aliases.nextElement();
                    } catch (Exception ignored) {
                        // Audit 3712: kegagalan enumerasi
                        // tetap memakan jatah iterasi di atas.
                        continue;
                    }

                    if (!aliasCaSistem(a)) {
                        continue;
                    }
                    try {
                        java.security.cert.Certificate c = sys.getCertificate(a);
                        if (c == null) {
                            continue;
                        }
                        ks.setCertificateEntry(a, c);
                        jumlahCaSistem++;
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
            if (!trustSistemCukup(jumlahCaSistem)) {
                throw new Exception("CA sistem kosong - trust tambahan tidak dipasang");
            }
            // Audit 3495: bundel root GitHub hanya dimuat
            // untuk factory host GitHub; factory host lain
            // murni anchor sistem.
            long batasRootMs = Long.MAX_VALUE;
            long awalRootMs = 0;
            if (pakaiBundel) {
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                try (InputStream in = ctx.getAssets().open("certs/github-chain.pem")) {
                    java.util.Collection<? extends Certificate> chain =
                            cf.generateCertificates(in);
                    if (chain == null || chain.isEmpty()) {
                        throw new Exception("chain kosong");
                    }
                    int i = 0;
                    int terpasang = 0;
                    long kiniMs = System.currentTimeMillis();
                    long[] masaBerlaku = new long[chain.size()];
                    for (Certificate cert : chain) {
                        long nb = -1;
                        long na = -1;
                        if (cert instanceof java.security.cert.X509Certificate) {
                            try {
                                java.security.cert.X509Certificate x =
                                        (java.security.cert.X509Certificate) cert;
                                nb = x.getNotBefore().getTime();
                                na = x.getNotAfter().getTime();
                            } catch (Exception ignored) {
                            }
                        }
                        masaBerlaku[i] = na;
                        // Audit 3495: root kedaluwarsa/belum
                        // valid TIDAK jadi anchor (PKIX tak
                        // memeriksa masa berlaku anchor).
                        if (sertifikatBerlaku(nb, na, kiniMs)) {
                            ks.setCertificateEntry("extra-" + i, cert);
                            terpasang++;
                        }
                        // Audit 3607/3654: jendela cache dari
                        // semua root, terpasang maupun
                        // terlewati (jendelaRootBundel).
                        long[] jendela = jendelaRootBundel(nb, na,
                                kiniMs, awalRootMs, batasRootMs);
                        awalRootMs = jendela[0];
                        batasRootMs = jendela[1];
                        i++;
                    }
                    // Audit 2849: peringatan dini rantai berkas
                    // yang menua - dulu bundel hanya dicek tak
                    // kosong, kedaluwarsanya senyap sampai
                    // koneksi GitHub gagal total.
                    // Audit 3495: peringatan kini juga ke log
                    // aplikasi (dulu hanya logcat, tak terlihat
                    // pengguna STB), dan menyebut berapa root
                    // bundel yang benar-benar terpasang.
                    String peringatanRantai = peringatanRantaiBerkas(
                            masaBerlaku, kiniMs);
                    if (peringatanRantai != null || terpasang < chain.size()) {
                        String teks = (peringatanRantai == null ? ""
                                : peringatanRantai + " ")
                                + "Root bundel GitHub terpasang "
                                + terpasang + "/" + chain.size()
                                + " (yang kedaluwarsa/belum valid dilewati).";
                        try {
                            android.util.Log.w("HttpsCompat", teks);
                        } catch (Exception ignored) {
                        }
                        try {
                            ServerService.catatLog("[app] " + teks);
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);

            SSLContext sc;
            try {
                sc = SSLContext.getInstance("TLSv1.2");
            } catch (Exception e12) {
                sc = SSLContext.getInstance("TLS");
            }
            sc.init(null, tmf.getTrustManagers(), acakBersama());
            SSLSocketFactory jadi = new PabrikTls12(sc.getSocketFactory());
            CacheFactory cacheBaru = new CacheFactory(jadi,
                    android.os.SystemClock.elapsedRealtime(),
                    batasRootMs, awalRootMs);
            if (pakaiBundel) {
                cacheBundel = cacheBaru;
            } else {
                cacheSistem = cacheBaru;
            }
            bersihkanBangunGagal(pakaiBundel);
            // Audit 3153: bangun sukses membersihkan jeda -
            // sebab kegagalan lama ikut dibersihkan agar tak
            // terbaca sebagai sebab jeda berikutnya.
            // Audit 3710: hanya sebab SISI INI yang dibersihkan.
            bersihkanGalatBangun(pakaiBundel);

            protokolCache = null;
            cipherCache = null;
            mentahProtokol = null;
            mentahCipher = null;
        }
        CacheFactory cacheJadi = pakaiBundel ? cacheBundel : cacheSistem;
        return cacheJadi == null ? null : cacheJadi.factory;
    }

    private static final class PabrikTls12 extends SSLSocketFactory {
        private final SSLSocketFactory bawaan;

        PabrikTls12(SSLSocketFactory bawaan) {
            this.bawaan = bawaan;
        }

        // Audit 2797: akses cache TLS statik tersinkron -
        // dulu ditulis dari banyak soket tanpa kunci (data
        // race formal). Semantik dipertahankan persis,
        // termasuk cabang hitung-ulang per soket yang memang
        // tidak di-cache.
        private static synchronized String[] dukunganProtokol(SSLSocket ssl) {
            String[] d = mentahProtokol;
            if (d == null) {
                try {
                    d = ssl.getSupportedProtocols();
                } catch (Exception ignored) {
                    d = null;
                }
                // Audit 3711: mentah tanpa protokol modern
                // tak di-cache - soket berikut ditanya lagi.
                if (d != null && bolehCacheHasilTls(pilihProtokol(d))) {
                    mentahProtokol = d;
                }
            }
            return d;
        }

        private static synchronized String[] protokolUntuk(String[] dukungIni) {
            String[] protokol = protokolCache;
            if (!bolehCacheHasilTls(protokol)) {
                protokol = pilihProtokol(dukungIni);
                if (bolehCacheHasilTls(protokol)) {
                    protokolCache = protokol;
                }
            } else if (dukungIni != null
                    && !semuaProtokolDidukung(protokol, dukungIni)) {
                protokol = protokolCadangan(protokol, dukungIni);
                if (protokol.length == 0) {
                    protokol = pilihProtokol(dukungIni);
                }
            }
            return protokol;
        }

        private static synchronized String[] dukunganCipher(SSLSocket ssl) {
            String[] d = mentahCipher;
            if (d == null) {
                try {
                    d = ssl.getSupportedCipherSuites();
                } catch (Exception ignored) {
                    d = null;
                }
                // Audit 3711: mentah tanpa cipher kuat tak
                // di-cache - soket berikut ditanya lagi.
                if (d != null && bolehCacheHasilTls(saringCipher(d))) {
                    mentahCipher = d;
                }
            }
            return d;
        }

        private static synchronized String[] cipherUntuk(String[] dukungCipher) {
            String[] kuat = cipherCache;
            if (!bolehCacheHasilTls(kuat)) {
                kuat = saringCipher(dukungCipher);
                if (bolehCacheHasilTls(kuat)) {
                    cipherCache = kuat;
                }
            } else if (dukungCipher != null) {
                String[] irisan = cipherCadangan(kuat, dukungCipher);
                if (irisan.length < kuat.length) {
                    kuat = irisan.length > 0
                            ? irisan : saringCipher(dukungCipher);
                }
            }
            return kuat;
        }

        // Audit 3047: baca-balik keadaan soket;
        // gagal baca = null = dianggap tak sesuai.
        private static String[] bacaProtokolAktual(SSLSocket ssl) {
            try {
                return ssl.getEnabledProtocols();
            } catch (Exception e) {
                return null;
            }
        }

        private static String[] bacaCipherAktual(SSLSocket ssl) {
            try {
                return ssl.getEnabledCipherSuites();
            } catch (Exception e) {
                return null;
            }
        }

        private Socket nyalakan(Socket s) throws java.io.IOException {
            if (!(s instanceof SSLSocket)) {
                // Audit 3535: provider soket polos = plaintext
                // fail-open; tutup dan gagalkan.
                tutupSoketGagal(s);
                throw new java.io.IOException("HttpsCompat: soket bukan"
                        + " SSLSocket - koneksi digagalkan demi keamanan.");
            }
            try {
            if (s instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) s;

                String[] dukungIni = dukunganProtokol(ssl);
                String[] protokol = protokolUntuk(dukungIni);

                String[] protokolTerpasang = null;
                if (protokol.length > 0) {

                    try {
                        ssl.setEnabledProtocols(protokol);
                        protokolTerpasang = protokol;
                    } catch (Exception e) {
                        try {
                            android.util.Log.w("HttpsCompat",
                                    "Gagal set protokol TLS - koneksi digagalkan: " + e);
                        } catch (Exception ignored2) {
                        }
                    }
                }

                String[] dukungCipher = dukunganCipher(ssl);
                String[] kuat = cipherUntuk(dukungCipher);
                String[] cipherTerpasang = null;
                try {
                    if (kuat.length > 0) {
                        ssl.setEnabledCipherSuites(kuat);
                        cipherTerpasang = kuat;
                    }

                } catch (Exception e) {
                    try {
                        android.util.Log.w("HttpsCompat", "Gagal filter cipher: " + e);
                    } catch (Exception ignored) {
                    }
                }
                // Audit 3047: verifikasi keadaan soket
                // AKTUAL sebelum gerbang hitungan - dulu
                // setter yang gagal total hanya dicatat
                // log lalu koneksi berjalan dengan
                // bawaan platform (fail-open: TLS lama
                // + cipher lemah lolos gerbang).
                if (protokol.length > 0 && !keadaanSoketSesuai(
                        protokolTerpasang, bacaProtokolAktual(ssl))) {
                    try {
                        android.util.Log.e("HttpsCompat",
                                "Protokol TLS soket tak sesuai"
                                        + " yang dipasang - koneksi"
                                        + " digagalkan.");
                    } catch (Exception ignored) {
                    }
                    throw new java.io.IOException("HttpsCompat: protokol"
                            + " TLS soket tidak sesuai yang dipasang"
                            + " - koneksi digagalkan demi keamanan.");
                }
                if (kuat.length > 0 && !keadaanSoketSesuai(
                        cipherTerpasang, bacaCipherAktual(ssl))) {
                    try {
                        android.util.Log.e("HttpsCompat",
                                "Cipher soket tak sesuai yang"
                                        + " dipasang - koneksi"
                                        + " digagalkan.");
                    } catch (Exception ignored) {
                    }
                    throw new java.io.IOException("HttpsCompat: cipher"
                            + " soket tidak sesuai yang dipasang"
                            + " - koneksi digagalkan demi keamanan.");
                }
                if (!saringanSiap(protokol, kuat)) {
                    try {
                        android.util.Log.e("HttpsCompat",
                                "TLS 1.2+/cipher kuat tidak tersedia"
                                        + " - koneksi digagalkan.");
                    } catch (Exception ignored) {
                    }
                    throw new java.io.IOException("HttpsCompat: perangkat"
                            + " tidak mendukung TLS 1.2+ dengan cipher"
                            + " kuat - koneksi digagalkan demi keamanan.");
                }
            }
            return s;
            } catch (java.io.IOException | RuntimeException e) {
                // Audit 3535: semua jalan gagal menutup soket
                // terhubung, bukan membocorkan FD.
                tutupSoketGagal(s);
                throw e;
            }
        }

        @Override
        public String[] getDefaultCipherSuites() {
            // Audit 2852: daftar yang diumumkan factory
            // harus sama saringannya dengan yang dipasang
            // nyalakan() - dulu daftar bawaan lolos utuh
            // termasuk cipher lemah.
            return saringCipher(bawaan.getDefaultCipherSuites());
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return saringCipher(bawaan.getSupportedCipherSuites());
        }

        @Override
        public Socket createSocket() throws java.io.IOException {
            return nyalakan(bawaan.createSocket());
        }

        @Override
        public Socket createSocket(String host, int port)
                throws java.io.IOException {
            return nyalakan(bawaan.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port,
                InetAddress localHost, int localPort)
                throws java.io.IOException {
            return nyalakan(bawaan.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port)
                throws java.io.IOException {
            return nyalakan(bawaan.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port,
                InetAddress localAddress, int localPort)
                throws java.io.IOException {
            return nyalakan(bawaan.createSocket(address, port, localAddress, localPort));
        }

        @Override
        public Socket createSocket(Socket s, String host,
                int port, boolean autoClose) throws java.io.IOException {
            return nyalakan(bawaan.createSocket(s, host, port, autoClose));
        }
    }
}
