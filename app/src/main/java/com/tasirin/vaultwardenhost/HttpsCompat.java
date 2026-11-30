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

    private static volatile SSLSocketFactory cached;

    private static volatile long cachedPada = 0;

    // Audit 2851: factory tak lagi abadi - sesudah 24 jam
    // dibangun ulang agar pencabutan/distrust root CA di
    // store sistem ikut berlaku tanpa restart aplikasi.
    static final long UMUR_MAKS_CACHE_MS = 24L * 3600 * 1000;

    static boolean cacheFactorySegar(long dibangunPada, long kini) {
        return dibangunPada > 0 && kini >= dibangunPada
                && kini - dibangunPada < UMUR_MAKS_CACHE_MS;
    }

    private static volatile long bangunGagalAt = 0;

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

    static boolean cipherKuat(String c) {
        if (c == null) {
            return false;
        }
        if (c.contains("RC4") || c.contains("DES") || c.contains("MD5")
                || c.contains("NULL") || c.contains("anon") || c.contains("ANON")
                || c.contains("EXPORT") || c.contains("EMPTY")) {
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
    static volatile Exception galatBangunTerakhir;

    // Audit 2848: apply kini GAGAL TERTUTUP. Dulu kegagalan
    // membangun trust tambahan hanya dicatat lalu koneksi
    // jalan dengan trust bawaan platform - seluruh pertahanan
    // tambahan (pengecualian CA user + pin rantai GitHub)
    // hilang diam-diam, persis celah issue ini. Kini apply
    // melempar IOException; keempat pemanggil (Updater +
    // tiga jalur TgBackup) berada di metode throws Exception
    // atau menangkap-lalu-melempar-ulang, jadi koneksi batal
    // dengan pesan jelas, bukan terdegradasi diam-diam.
    public static void apply(HttpURLConnection c, Context ctx)
            throws java.io.IOException {
        if (c instanceof HttpsURLConnection) {
            try {
                ((HttpsURLConnection) c).setSSLSocketFactory(socketFactory(ctx));
            } catch (JedaBangunTrust jeda) {
                Exception sebab = galatBangunTerakhir;
                catatGagalTrust(new Exception("Trust tambahan belum"
                        + " terbangun (jeda bangun ulang); koneksi"
                        + " DIBATALKAN agar tidak memakai trust bawaan"
                        + " Android. Sebab: " + sebab));
                throw new java.io.IOException("Trust tambahan belum"
                        + " terbangun (jeda bangun ulang) - koneksi"
                        + " dibatalkan agar tidak memakai trust bawaan"
                        + " Android.", sebab);
            } catch (Exception e) {
                bangunGagalAt = android.os.SystemClock.elapsedRealtime();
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

    private static SSLSocketFactory socketFactory(Context ctx) throws Exception {
        SSLSocketFactory f = cached;
        if (f != null && cacheFactorySegar(cachedPada,
                android.os.SystemClock.elapsedRealtime())) {
            return f;
        }
        synchronized (HttpsCompat.class) {

            if (cached != null && cacheFactorySegar(cachedPada,
                    android.os.SystemClock.elapsedRealtime())) {
                return cached;
            }
            if (!bolehBangunTrust(bangunGagalAt,
                    android.os.SystemClock.elapsedRealtime())) {
                throw new JedaBangunTrust();
            }
            try {
                return bangunFactory(ctx);
            } catch (Exception e) {
                bangunGagalAt = android.os.SystemClock.elapsedRealtime();
                galatBangunTerakhir = e;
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

    private static SSLSocketFactory bangunFactory(Context ctx) throws Exception {
        synchronized (HttpsCompat.class) {
            // Audit 3059: cache basi jangan dikembalikan -
            // socketFactory memanggil metode ini justru
            // untuk membangun ulang sesudah 24 jam
            // (Audit 2851); penjaga lama mengembalikan
            // cache apa pun, membuat cabang bangun-ulang
            // di bawahnya tak terjangkau.
            if (cached != null && cacheFactorySegar(cachedPada,
                    android.os.SystemClock.elapsedRealtime())) {
                return cached;
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int jumlahCaSistem = 0;
            try {
                KeyStore sys = KeyStore.getInstance("AndroidCAStore");
                sys.load(null, null);
                Enumeration<String> aliases = sys.aliases();
                while (aliases.hasMoreElements()) {
                    String a;
                    try {
                        a = aliases.nextElement();
                    } catch (Exception ignored) {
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
            CertificateFactory cf = CertificateFactory.getInstance("X.509");

            try (InputStream in = ctx.getAssets().open("certs/github-chain.pem")) {
                java.util.Collection<? extends Certificate> chain = cf.generateCertificates(in);
                if (chain == null || chain.isEmpty()) {
                    throw new Exception("chain kosong");
                }
                int i = 0;
                long[] masaBerlaku = new long[chain.size()];
                for (Certificate cert : chain) {
                    ks.setCertificateEntry("extra-" + (i), cert);
                    long na = -1;
                    if (cert instanceof java.security.cert.X509Certificate) {
                        try {
                            na = ((java.security.cert.X509Certificate) cert)
                                    .getNotAfter().getTime();
                        } catch (Exception ignored) {
                        }
                    }
                    masaBerlaku[i] = na;
                    i++;
                }
                // Audit 2849: peringatan dini rantai berkas
                // yang menua - dulu bundel hanya dicek tak
                // kosong, kedaluwarsanya senyap sampai
                // koneksi GitHub gagal total.
                String peringatanRantai = peringatanRantaiBerkas(
                        masaBerlaku, System.currentTimeMillis());
                if (peringatanRantai != null) {
                    android.util.Log.w("HttpsCompat", peringatanRantai);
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
            cached = new PabrikTls12(sc.getSocketFactory());
            cachedPada = android.os.SystemClock.elapsedRealtime();
            bangunGagalAt = 0;

            protokolCache = null;
            cipherCache = null;
            mentahProtokol = null;
            mentahCipher = null;
        }
        return cached;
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
                if (d != null) {
                    mentahProtokol = d;
                }
            }
            return d;
        }

        private static synchronized String[] protokolUntuk(String[] dukungIni) {
            String[] protokol = protokolCache;
            if (protokol == null) {
                protokol = pilihProtokol(dukungIni);
                if (dukungIni != null) {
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
                if (d != null) {
                    mentahCipher = d;
                }
            }
            return d;
        }

        private static synchronized String[] cipherUntuk(String[] dukungCipher) {
            String[] kuat = cipherCache;
            if (kuat == null) {
                kuat = saringCipher(dukungCipher);
                if (dukungCipher != null) {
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
                        String[] cadangan = dukungIni != null
                                ? protokolCadangan(protokol, dukungIni) : new String[0];
                        boolean ok = false;
                        if (cadangan.length > 0 && cadangan.length < protokol.length) {
                            try {
                                ssl.setEnabledProtocols(cadangan);
                                protokolTerpasang = cadangan;
                                ok = true;
                            } catch (Exception ignored) {
                            }
                        }
                        if (!ok) {
                            try {
                                android.util.Log.w("HttpsCompat",
                                        "Gagal set protokol TLS - memakai bawaan soket: " + e);
                            } catch (Exception ignored2) {
                            }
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
                    String[] cadangan = dukungCipher != null
                            ? cipherCadangan(kuat, dukungCipher) : new String[0];
                    boolean ok = false;
                    if (cadangan.length > 0 && cadangan.length < kuat.length) {
                        try {
                            ssl.setEnabledCipherSuites(cadangan);
                            cipherTerpasang = cadangan;
                            ok = true;
                        } catch (Exception ignored) {
                        }
                    }
                    if (!ok) {
                        try {
                            android.util.Log.w("HttpsCompat", "Gagal filter cipher: " + e);
                        } catch (Exception ignored) {
                        }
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
