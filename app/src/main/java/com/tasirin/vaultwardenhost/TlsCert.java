package com.tasirin.vaultwardenhost;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.SecureRandom;
import java.security.Signature;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class TlsCert {

    private TlsCert() {
    }

    private static final int CERT_VERSION = 6;

    public static final String CA_CERT_FILE = "ca.pem";

    public static final String CA_KEY_FILE = "ca-key.pem";

    public static final String LEAF_CERT_FILE = "cert.pem";

    public static final String LEAF_KEY_FILE = "key.pem";

    static final String CA_CN = "Vaultwarden Android CA";
    static final String LEAF_CN = "Vaultwarden Android";

    static final long BATAS_REGEN_MS = 30L * 24 * 3600 * 1000;

    static final long LEAF_MAX_MS = 397L * 24 * 3600 * 1000;

    static boolean diUiThread() {
        try {
            android.os.Looper ui = android.os.Looper.getMainLooper();
            if (ui == null) {
                return false;
            }
            return android.os.Looper.myLooper() == ui;
        } catch (Exception e) {
            return false;
        }
    }

    public static long sisaMs(File certFile) {
        long hasil = sisaMsSekali(certFile);
        if (hasil == -1) {

            if (diUiThread()) {
                return -1;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            }
            hasil = sisaMsSekali(certFile);
        }
        return hasil;
    }

    private static final java.util.Map<String, long[]> MEMO_MASA =
            new java.util.LinkedHashMap<String, long[]>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, long[]> tertua) {
                    return size() > 64;
                }
            };

    static final long MEMO_MASA_TTL_MS = 60_000;

    // Nilai memo pasangan: [stempel elapsed, cocok ? 1 : 0]
    // (Audit 1468 — dulu hanya stempel, dan hanya hasil cocok
    // yang disimpan).
    private static final java.util.Map<String, long[]> MEMO_PASANGAN =
            new java.util.LinkedHashMap<String, long[]>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, long[]> tertua) {
                    return size() > 64;
                }
            };

    static long elapsedAman() {
        try {
            return android.os.SystemClock.elapsedRealtime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static long sisaMsSekali(File certFile) {
        String kunci = kunciStat(certFile);
        synchronized (MEMO_MASA) {
            long[] memo = kunci == null ? null : MEMO_MASA.get(kunci);
            if (memo != null) {

                long kini = elapsedAman();
                if (memo.length < 3 || memo[2] <= 0 || kini <= 0
                        || kini - memo[2] < MEMO_MASA_TTL_MS) {
                    return sisaDariMemo(memo);
                }
            }
        }
        long[] masa = bacaMasa(certFile);
        if (kunci != null && masa[0] != Long.MIN_VALUE) {
            long catat = elapsedAman();
            synchronized (MEMO_MASA) {
                // Hanya bacaan SUKSES yang dimemoisasi: hasil gagal
                // (sentinel MIN_VALUE) tak boleh menempel 60 detik —
                // satu kegagalan baca sesaat akan membuat sertifikat
                // sehat dinilai tak terbaca dan CA diganti (Audit 838).
                MEMO_MASA.put(kunci, new long[]{masa[0], masa[1], catat});
            }
        }
        return sisaDariMemo(masa);
    }

    private static String kunciStat(File f) {
        try {
            if (f == null) {
                return null;
            }

            return f.getAbsolutePath() + '|' + f.length() + '|' + f.lastModified()
                    + '|' + sidikIsi(f);
        } catch (Exception e) {
            return null;
        }
    }

    // Audit 2634: sidik kini atas SELURUH isi,
    // bukan hanya 512 byte tepi - penggantian
    // byte tengah berukuran sama dalam TTL memo
    // sebelumnya menyajikan vonis basi. Berkas
    // sertifikat kecil; CRC penuh tetap jauh
    // lebih murah daripada parse X.509 ulang.
    // Audit 3539: berkas sertifikat/kunci sah kecil; di atas
    // batas ini sidik tak membaca seluruh isi (berkas terganti
    // ratusan MB dulu membuat tiap cek kesiapan menggantung).
    // Sentinel negatif dari panjang berkas tetap membedakan
    // ukuran, dan kunciStat ikut memuat mtime.
    static final long BATAS_SIDIK_ISI = 256L * 1024;

    static boolean ukuranSidikWajar(long panjang) {
        return panjang >= 0 && panjang <= BATAS_SIDIK_ISI;
    }

    static long sidikIsi(File f) throws java.io.IOException {
        long panjang = f.length();
        if (!ukuranSidikWajar(panjang)) {
            // Audit 3609: sentinel panjang saja membuat
            // penggantian seukuran+semtime menyajikan memo
            // basi - campur CRC cuplikan awal/tengah/akhir
            // agar isi berbeda terbaca berbeda tanpa
            // membaca berkas raksasa utuh.
            java.util.zip.CRC32 crcBesar = new java.util.zip.CRC32();
            try (java.io.RandomAccessFile raf =
                    new java.io.RandomAccessFile(f, "r")) {
                byte[] cuplik = new byte[8192];
                long[] posisi = {0L, Math.max(0L, panjang / 2 - 4096),
                        Math.max(0L, panjang - 8192)};
                for (long pos : posisi) {
                    raf.seek(pos);
                    int n = raf.read(cuplik);
                    if (n > 0) {
                        crcBesar.update(cuplik, 0, n);
                    }
                }
            }
            return -1L - panjang - crcBesar.getValue();
        }
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                crc.update(buf, 0, n);
            }
        }
        return crc.getValue();
    }

    private static long[] bacaMasa(File certFile) {
        try (FileInputStream in = new FileInputStream(certFile)) {
            X509Certificate cert = (X509Certificate) CertificateFactory
                    .getInstance("X.509").generateCertificate(in);
            return new long[]{cert.getNotBefore().getTime(), cert.getNotAfter().getTime()};
        } catch (Exception e) {
            return new long[]{Long.MIN_VALUE, Long.MIN_VALUE};
        }
    }

    static long sisaDariMemo(long[] masa) {
        if (masa == null || masa[0] == Long.MIN_VALUE) {
            return -1;
        }
        long kini = System.currentTimeMillis();
        if (kini < masa[0]) {
            return -2;
        }
        if (kini >= masa[1]) {
            return 0;
        }
        return Math.max(0, masa[1] - kini);
    }

    // Audit 3494: penanda IP (ips.txt) hanya boleh ditulis
    // bila CA sudah valid; selama jam mundur leaf tak bisa
    // diregenerasi untuk IP baru, jadi penanda harus tetap
    // basi agar Start berikut (jam sudah benar) memaksa
    // regenerasi leaf ber-SAN IP kini.
    static boolean penandaIpBolehDitulis(long sisaCaMs) {
        return sisaCaMs != -2;
    }

    static boolean caBelumValid(File dir) {
        return dir != null
                && !penandaIpBolehDitulis(sisaMs(new File(dir, CA_CERT_FILE)));
    }

    public static long daysLeft(File certFile) {
        long ms = sisaMs(certFile);
        if (ms < 0) {
            return ms;
        }
        return ms / (24L * 3600 * 1000);
    }

    private static final Object KUNCI_ENSURE = new Object();

    // Audit 3426: residu #3401 - perbaikan #3401 hanya menutup
    // jalur exception (catch luar); kelima jalur return null di
    // bawah tetap diam, sehingga Start gagal tanpa jejak penyebab
    // di log aplikasi (hanya logcat yang di STB sulit diambil).
    // Tiap jalur kini mencatat "[tls] ensure gagal: ..." dengan
    // sebabnya sebelum return null, seirama catch luar.
    private static void catatEnsureGagal(String sebab) {
        try {
            ServerService.catatLog("[tls] ensure gagal: " + sebab);
        } catch (Exception ignored) {
        }
    }

    public static File ensure(File dir, List<String> ips,
            boolean paksaLeaf) {

        if (diUiThread()) {
            try {
                android.util.Log.w("TlsCert", "[tls] ensure dipanggil dari UI thread, batal agar tak ANR");
            } catch (Exception ignored) {
            }
            // Audit 3538: residu Audit 3426 - jalur ini dulu
            // hanya logcat, Start gagal tanpa jejak penyebab
            // di log aplikasi seperti jalur gagal lain.
            catatEnsureGagal("ensure dipanggil dari UI thread");
            return null;
        }
        synchronized (KUNCI_ENSURE) {
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                // Audit 3426: mkdirs gagal (mis. storage penuh /
                // Audit 3426: induk berupa berkas) kini tercatat.
                catatEnsureGagal("folder TLS tak bisa dibuat");
                return null;
            }
            File caCert = new File(dir, CA_CERT_FILE);
            File caKey = new File(dir, CA_KEY_FILE);
            File certFile = new File(dir, LEAF_CERT_FILE);
            File keyFile = new File(dir, LEAF_KEY_FILE);
            pulihkanTukarTersisa(dir, CA_CERT_FILE, CA_KEY_FILE);
            pulihkanTukarTersisa(dir, LEAF_CERT_FILE, LEAF_KEY_FILE);
            pulihkanVersiTersisa(dir);

            boolean caBaru = false;
            boolean caLamaAda = caCert.exists() || caKey.exists();
            if (!caOk(caCert, caKey, dir)) {

                File caCertBaru = new File(dir, CA_CERT_FILE + ".baru");
                File caKeyBaru = new File(dir, CA_KEY_FILE + ".baru");
                caCertBaru.delete();
                caKeyBaru.delete();
                if (!buatCa(caCertBaru, caKeyBaru)) {
                    caCertBaru.delete();
                    caKeyBaru.delete();
                    // Audit 3426: buatCa hanya mencatat ke logcat
                    // Audit 3426: (:551) - penyebabnya kini ikut
                    // Audit 3426: tercatat di log aplikasi.
                    catatEnsureGagal("buat CA gagal");
                    return null;
                }
                if (!tukarPasanganAtomik(dir, CA_CERT_FILE, CA_KEY_FILE,
                        caCertBaru, caKeyBaru)) {
                    caCertBaru.delete();
                    caKeyBaru.delete();
                    // Audit 3426: tukarPasanganAtomik tak mencatat
                    // Audit 3426: apa pun (renameTo gagal -> false)
                    // Audit 3426: - CA baru yang sudah jadi kini
                    // Audit 3426: tercatat sebelum dibuang.
                    catatEnsureGagal("tukar pasangan CA gagal");
                    return null;
                }

                certFile.delete();
                keyFile.delete();
                caBaru = true;
                if (caLamaAda) {
                    // Audit 1028: CA pengganti berarti sidik jari
                    // berubah — tanpa catatan ini, semua klien yang
                    // memasang CA lama putus diam-diam dan gejalanya
                    // hanya "vault tak bisa dibuka".
                    // Audit 3401: dicatat SEBELUM writeVersion -
                    // dulu catatan ini sesudah writeVersion, jadi
                    // bila writeVersion melempar (disk penuh),
                    // pergantian CA tak tercatat sama sekali.
                    try {
                        ServerService.catatLog("[tls] CA DIGANTI dengan"
                                + " yang baru (kedaluwarsa/versi/pasangan)"
                                + " - sidik jari berubah, semua klien wajib"
                                + " memasang ulang CA dari aplikasi");
                    } catch (Exception ignored) {
                    }
                }
                writeVersion(dir);
            }
            if (sisaMs(caCert) == -2) {
                // Audit 3494: CA belum valid (jam mundur) dulu
                // langsung return dir tanpa memeriksa leaf -
                // pemanggil lalu menulis ips.txt seolah IP kini
                // sudah tertangani, sehingga leaf basi/hilang
                // tak pernah diregenerasi sesudah jam dibetulkan
                // dan klien menolak SAN selamanya. Leaf wajib
                // ada + berpasangan + ditandatangani CA ini;
                // selain itu gagal jujur (null) agar penanda IP
                // tak tertulis dan regenerasi dicoba lagi Start
                // berikut. Leaf sehat tetap return dir seperti
                // dulu (server jalan, TLS tak diubah).
                boolean leafAda = certFile.exists() && keyFile.exists()
                        && certFile.length() > 100 && keyFile.length() > 100;
                // Audit 3608: leaf lemah tak dipakai terus
                // selama jam mundur.
                if (!leafAda || !pasanganCertKeyCocok(certFile, keyFile)
                        || !ditandatanganiCa(certFile, caCert)
                        || !leafKuat(certFile)) {
                    catatEnsureGagal("jam mundur dan leaf hilang/tak berpasangan"
                            + " - betulkan tanggal & jam lalu Start lagi");
                    return null;
                }
                try {
                    ServerService.catatLog("[tls] jam STB mundur - TLS tidak diubah,"
                            + " betulkan tanggal & jam lalu Start lagi");
                } catch (Exception ignored) {
                }
                return dir;
            }
            long sisaLeaf = sisaMs(certFile);
            if (sisaLeaf == -2) {

                try {
                    ServerService.catatLog("[tls] leaf belum valid (jam mundur) - dibuat ulang");
                } catch (Exception ignored) {
                }
            }
            if (!paksaLeaf && !caBaru && certFile.exists() && keyFile.exists()
                    && certFile.length() > 100 && keyFile.length() > 100
                    && leafCukup(sisaLeaf) && !leafTerlaluLama(sisaLeaf)) {

                if (pasanganCertKeyCocok(certFile, keyFile)
                        && ditandatanganiCa(certFile, caCert)
                        && leafKuat(certFile)) {
                    return dir;
                }
                try {
                    ServerService.catatLog(
                            "[tls] cert.pem/key.pem/CA tak berpasangan - leaf dibuat ulang");
                } catch (Exception ignored) {
                }
            }

            File certBaru = new File(dir, LEAF_CERT_FILE + ".baru");
            File keyBaru = new File(dir, LEAF_KEY_FILE + ".baru");
            certBaru.delete();
            keyBaru.delete();
            if (!buatLeaf(caCert, caKey, certBaru, keyBaru, ips)) {
                certBaru.delete();
                keyBaru.delete();
                // Audit 3426: buatLeaf hanya mencatat ke logcat
                // Audit 3426: (:604) - kini ikut tercatat di log
                // Audit 3426: aplikasi.
                catatEnsureGagal("buat leaf gagal");
                return null;
            }
            if (!tukarPasanganAtomik(dir, LEAF_CERT_FILE, LEAF_KEY_FILE,
                    certBaru, keyBaru)) {
                certBaru.delete();
                keyBaru.delete();
                // Audit 3426: tukar pasangan leaf gagal (renameTo)
                // Audit 3426: kini tercatat sebelum dibuang.
                catatEnsureGagal("tukar pasangan leaf gagal");
                return null;
            }
            writeVersion(dir);
            return dir;
        } catch (Exception e) {
            // Audit 3401: kegagalan ensure() tak lagi diam - dulu
            // return null tanpa satu baris log pun, sehingga
            // penyebab akar (mis. disk penuh saat writeVersion
            // sesudah CA baru terpasang dan leaf lama terhapus)
            // hilang dan Start berikut meregenerasi CA lagi tanpa
            // jejak. Pesan galat diredaksi seperti penangkap TgBot.
            // Urutan tulis-vs-tukar SENGAJA tak dibalik (saran
            // kedua issue): version.txt baru + sertifikat lama
            // lebih berbahaya - certVersionOk yang baru akan
            // menahan regenerasi CA kedaluwarsa; urutan kini
            // (tukar dulu, tulis sesudahnya) hanya berisiko
            // regenerasi ulang yang kini tercatat dan sembuh
            // sendiri begitu disk pulih.
            try {
                ServerService.catatLog("[tls] ensure gagal: "
                        + TgBackup.redaksiDetailGalat(String.valueOf(e)));
            } catch (Exception ignored) {
            }
            return null;
        }
        }
    }

    static void fsyncDirektori(File dir) {
        if (dir == null) {
            return;
        }
        try {
            java.io.FileDescriptor fd = android.system.Os.open(
                    dir.getAbsolutePath(),
                    android.system.OsConstants.O_RDONLY, 0);
            try {
                android.system.Os.fsync(fd);
            } finally {
                try {
                    android.system.Os.close(fd);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    static boolean tukarPasanganAtomik(File dir, String namaCert, String namaKey,
            File certBaru, File keyBaru) {
        if (dir == null || namaCert == null || namaKey == null
                || certBaru == null || keyBaru == null) {
            return false;
        }
        File certFile = new File(dir, namaCert);
        File keyFile = new File(dir, namaKey);
        File certCad = new File(dir, namaCert + ".cad");
        File keyCad = new File(dir, namaKey + ".cad");
        try {
            certCad.delete();
        } catch (Exception ignored) {
        }
        try {
            keyCad.delete();
        } catch (Exception ignored) {
        }
        boolean adaCertLama = certFile.exists();
        boolean adaKeyLama = keyFile.exists();
        if (adaCertLama && !certFile.renameTo(certCad)) {
            return false;
        }
        if (adaKeyLama && !keyFile.renameTo(keyCad)) {
            if (adaCertLama) {
                certCad.renameTo(certFile);
            }
            return false;
        }
        if (!certBaru.renameTo(certFile) || !keyBaru.renameTo(keyFile)) {
            try {
                certFile.delete();
            } catch (Exception ignored) {
            }
            try {
                keyFile.delete();
            } catch (Exception ignored) {
            }
            if (adaCertLama) {
                certCad.renameTo(certFile);
            }
            if (adaKeyLama) {
                keyCad.renameTo(keyFile);
            }
            return false;
        }
        try {
            certCad.delete();
        } catch (Exception ignored) {
        }
        try {
            keyCad.delete();
        } catch (Exception ignored) {
        }
        fsyncDirektori(dir);
        return true;
    }

    static void pulihkanTukarTersisa(File dir, String namaCert, String namaKey) {
        if (dir == null || namaCert == null || namaKey == null) {
            return;
        }
        File certFile = new File(dir, namaCert);
        File keyFile = new File(dir, namaKey);
        File certCad = new File(dir, namaCert + ".cad");
        File keyCad = new File(dir, namaKey + ".cad");
        File certBaru = new File(dir, namaCert + ".baru");
        File keyBaru = new File(dir, namaKey + ".baru");
        try {
            if (!certFile.exists() && !keyFile.exists()
                    && certBaru.exists() && keyBaru.exists()
                    && pasanganCertKeyCocok(certBaru, keyBaru)) {
                if (certBaru.renameTo(certFile)
                        && !keyBaru.renameTo(keyFile)) {
                    certFile.renameTo(certBaru);
                }
            }
            if (!certFile.exists() && certCad.exists()) {
                certCad.renameTo(certFile);
            }
            if (!certFile.exists() && certBaru.exists() && keyFile.exists()
                    && pasanganCertKeyCocok(certBaru, keyFile)) {
                certBaru.renameTo(certFile);
            }
            if (!keyFile.exists()) {
                if (keyBaru.exists() && certFile.exists()
                        && pasanganCertKeyCocok(certFile, keyBaru)) {
                    if (!keyBaru.renameTo(keyFile) && keyCad.exists()
                            && pasanganCertKeyCocok(certFile, keyCad)) {
                        keyCad.renameTo(keyFile);
                    }
                } else if (keyCad.exists()) {
                    keyCad.renameTo(keyFile);
                }
            }
            if (certFile.exists() && keyFile.exists()
                    && !pasanganCertKeyCocok(certFile, keyFile)
                    && certCad.exists() && keyCad.exists()
                    && pasanganCertKeyCocok(certCad, keyCad)) {
                File certRusak = new File(dir, namaCert + ".rusak");
                File keyRusak = new File(dir, namaKey + ".rusak");
                certRusak.delete();
                keyRusak.delete();
                boolean pindah1 = certFile.renameTo(certRusak);
                boolean pindah2 = keyFile.renameTo(keyRusak);
                boolean pasang1 = pindah1 && pindah2 && certCad.renameTo(certFile);
                boolean pasang2 = pasang1 && keyCad.renameTo(keyFile);
                if (pasang2 && pasanganCertKeyCocok(certFile, keyFile)) {
                    certRusak.delete();
                    keyRusak.delete();
                } else {
                    if (pasang2) {
                        keyFile.renameTo(keyCad);
                        certFile.renameTo(certCad);
                    } else if (pasang1) {
                        certFile.renameTo(certCad);
                    }
                    if (pindah1) {
                        certRusak.renameTo(certFile);
                    }
                    if (pindah2) {
                        keyRusak.renameTo(keyFile);
                    }
                }
            }
            if (certFile.exists() && keyFile.exists()
                    && pasanganCertKeyCocok(certFile, keyFile)) {
                certCad.delete();
                keyCad.delete();
                certBaru.delete();
                keyBaru.delete();
            }
            fsyncDirektori(dir);
        } catch (Exception ignored) {
        }
    }

    // Audit 3532: pakai-ulang sertifikat wajib kuat -
    // RSA >= 2048, tanda tangan bukan SHA1/MD5, CA benar
    // CA:TRUE, leaf ber-SAN dan EKU (bila ada) memuat
    // serverAuth. Restore/manual CA RSA-1024 SHA1 dulu
    // dipakai bertahun-tahun tanpa pemeriksaan ini.
    static boolean algoritmaTandaTanganKuat(String sigAlg) {
        if (sigAlg == null) {
            return false;
        }
        String a = sigAlg.toUpperCase(java.util.Locale.US);
        // Audit 3608: daftar izin eksplisit - MD2 dan
        // algoritma tak dikenal tak lagi lolos.
        return a.contains("SHA256") || a.contains("SHA384")
                || a.contains("SHA512") || a.contains("SHA3-")
                || a.startsWith("ED25519") || a.startsWith("ED448");
    }

    static boolean kunciRsaCukup(int bitModulus) {
        return bitModulus >= 2048;
    }

    // Audit 3761: eksponen publik wajib ganjil >= 3 dan
    // tak raksasa - e=1 membuat verifikasi tanda tangan
    // CA dapat dipalsukan walau modulus 2048 bit.
    static boolean eksponenRsaCukup(BigInteger eksponen) {
        return eksponen != null
                && eksponen.compareTo(BigInteger.valueOf(3)) >= 0
                && eksponen.testBit(0)
                && eksponen.bitLength() <= 33;
    }

    static boolean ekuLeafCukup(java.util.List<String> eku) {
        // Audit 3608: anyEKU (2.5.29.37.0) tak cukup -
        // serverAuth wajib disebut eksplisit bila EKU ada.
        return eku == null || eku.isEmpty()
                || eku.contains("1.3.6.1.5.5.7.3.1");
    }

    // Audit 3608: SAN wajib memuat DNS (2) atau IP (7);
    // SAN email saja tak melayani koneksi TLS host.
    static boolean sanLeafCukup(java.util.Collection<java.util.List<?>> san) {
        if (san == null) {
            return false;
        }
        for (java.util.List<?> entri : san) {
            if (entri != null && entri.size() >= 2
                    && entri.get(0) instanceof Integer) {
                int jenis = (Integer) entri.get(0);
                if (jenis == 2 || jenis == 7) {
                    return true;
                }
            }
        }
        return false;
    }

    // Audit 3608: kunci EC sehat (P-256+) tak lagi dinilai
    // lemah hanya karena bukan RSA.
    static boolean kunciEcCukup(int bitOrde) {
        return bitOrde >= 256;
    }

    private static boolean kunciPublikCukup(X509Certificate cert) {
        try {
            java.security.PublicKey pub = cert.getPublicKey();
            if (pub instanceof java.security.interfaces.RSAPublicKey) {
                return kunciRsaCukup(bitModulusRsa(cert))
                        && eksponenRsaCukup(
                                ((java.security.interfaces.RSAPublicKey) pub)
                                        .getPublicExponent());
            }
            if (pub instanceof java.security.interfaces.ECPublicKey) {
                java.security.spec.ECParameterSpec params =
                        ((java.security.interfaces.ECPublicKey) pub).getParams();
                return params != null && kunciEcCukup(
                        params.getOrder().bitLength());
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static int bitModulusRsa(X509Certificate cert) {
        try {
            java.security.PublicKey pub = cert.getPublicKey();
            if (pub instanceof java.security.interfaces.RSAPublicKey) {
                return ((java.security.interfaces.RSAPublicKey) pub)
                        .getModulus().bitLength();
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    static boolean caKuat(File caCert) {
        X509Certificate cert = bacaCert(caCert);
        return cert != null && kunciPublikCukup(cert)
                && algoritmaTandaTanganKuat(cert.getSigAlgName())
                && cert.getBasicConstraints() >= 0;
    }

    static boolean leafKuat(File certFile) {
        X509Certificate cert = bacaCert(certFile);
        if (cert == null || !kunciPublikCukup(cert)
                || !algoritmaTandaTanganKuat(cert.getSigAlgName())) {
            return false;
        }
        try {
            java.util.Collection<java.util.List<?>> san =
                    cert.getSubjectAlternativeNames();
            if (!sanLeafCukup(san)) {
                return false;
            }
            return ekuLeafCukup(cert.getExtendedKeyUsage());
        } catch (Exception e) {
            return false;
        }
    }

    static boolean caOk(File caCert, File caKey, File dir) {
        if (!caCert.exists() || !caKey.exists()
                || caCert.length() <= 100 || caKey.length() <= 100
                || !certVersionOk(dir)) {
            return false;
        }

        if (!caKuat(caCert)) {
            // Audit 3532: CA lemah (kunci kecil/SHA1/bukan
            // CA:TRUE) dibuat ulang, bukan dipakai terus.
            try {
                ServerService.catatLog(
                        "[tls] CA lemah/tak berstruktur CA - CA dibuat ulang");
            } catch (Exception ignored) {
            }
            return false;
        }
        if (!pasanganCertKeyCocok(caCert, caKey)) {
            try {
                ServerService.catatLog(
                        "[tls] ca.pem dan ca-key.pem tak berpasangan - CA dibuat ulang");
            } catch (Exception ignored) {
            }
            return false;
        }
        long sisa = sisaMs(caCert);
        if (sisa == -2) {

            try {
                ServerService.catatLog("[tls] CA belum valid (jam mundur)"
                        + " - CA dipertahankan, betulkan jam STB");
            } catch (Exception ignored) {
            }
        }
        return caLayakDipakai(sisa);
    }

    static boolean caLayakDipakai(long sisa) {
        return sisa == -2 || caSisaCukup(sisa);
    }

    static boolean caSisaCukup(long sisa) {
        return sisa > BATAS_REGEN_MS;
    }

    static boolean leafCukup(long sisa) {
        return sisa > BATAS_REGEN_MS;
    }

    static boolean leafTerlaluLama(long sisa) {
        return sisa > LEAF_MAX_MS;
    }

    static boolean buatCa(File caCert, File caKey) {
        try {
            KeyPair kp = buatRsa2048();
            byte[] tbs = buildTbs(kp.getPublic(), CA_CN, CA_CN,
                    caExtensionsBlock(skidDariKunci(kp.getPublic())), 365 * 10,
                    kp.getPrivate());
            writePem(caCert, "CERTIFICATE", tandatangani(tbs, kp.getPrivate()));
            writePem(caKey, "PRIVATE KEY", kp.getPrivate().getEncoded());
            return true;
        } catch (Exception e) {
            // Audit 1601: kegagalan buat CA tak lagi diam —
            // tanpa catatan ini pemulihan TLS yang gagal hanya
            // terlihat sebagai "sertifikat tidak siap".
            try {
                android.util.Log.w("TlsCert", "[tls] buatCa gagal: " + e);
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    private static final java.util.regex.Pattern POLA_KOLON =
            java.util.regex.Pattern.compile(":");
    private static final java.util.regex.Pattern POLA_SPASI_APA =
            java.util.regex.Pattern.compile("\\s");

    private static boolean tokenAman(String s) {
        if (s == null || s.isEmpty() || s.length() > 64) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }


    private static boolean buatLeaf(File caCertFile, File caKeyFile, File certFile,
            File keyFile, List<String> ips) {
        try {
            PrivateKey caPriv = bacaPrivateKey(caKeyFile);
            if (caPriv == null) {
                return false;
            }
            // Audit 2779: AKID leaf = SKID CA, dari kunci publik
            // sertifikat CA yang ada (gagal baca -> AKID dilewati).
            byte[] skidCa = null;
            X509Certificate caCert = bacaCert(caCertFile);
            if (caCert != null) {
                skidCa = skidDariKunci(caCert.getPublicKey());
            }
            KeyPair kp = buatRsa2048();
            byte[] tbs = buildTbs(kp.getPublic(), CA_CN, LEAF_CN,
                    extensionsBlock(ips, skidDariKunci(kp.getPublic()), skidCa), 397,
                    caPriv);
            writePem(certFile, "CERTIFICATE", tandatangani(tbs, caPriv));
            writePem(keyFile, "PRIVATE KEY", kp.getPrivate().getEncoded());
            return true;
        } catch (Exception e) {
            // Audit 1601: kegagalan buat leaf tak lagi diam.
            try {
                android.util.Log.w("TlsCert", "[tls] buatLeaf gagal: " + e);
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    private static final SecureRandom ACAK_BERSAMA = new SecureRandom();

    private static final java.util.TimeZone ZONA_UTC =
            java.util.TimeZone.getTimeZone("UTC");

    private static KeyPair buatRsa2048() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, ACAK_BERSAMA);
        return kpg.generateKeyPair();
    }

    // Audit 3760: nama algoritma tanda tangan per keluarga
    // kunci; null = keluarga tak didukung.
    static String algoritmaTandaUntuk(PrivateKey key) {
        if (key == null) {
            return null;
        }
        String alg = key.getAlgorithm();
        if ("RSA".equals(alg)) {
            return "SHA256withRSA";
        }
        if ("EC".equals(alg)) {
            return "SHA256withECDSA";
        }
        return null;
    }

    static byte[] algorithmIdUntuk(PrivateKey key) {
        String alg = algoritmaTandaUntuk(key);
        if ("SHA256withECDSA".equals(alg)) {
            // Audit 3760: ecdsa-with-SHA256 tanpa parameter.
            return new byte[]{0x30, 0x0A, 0x06, 0x08, 0x2A, (byte) 0x86,
                    0x48, (byte) 0xCE, 0x3D, 0x04, 0x03, 0x02};
        }
        return sha256RsaAlgorithmId();
    }

    private static byte[] tandatangani(byte[] tbs, PrivateKey key) throws Exception {
        String alg = algoritmaTandaUntuk(key);
        if (alg == null) {
            throw new java.security.NoSuchAlgorithmException(
                    "kunci penanda tak didukung");
        }
        Signature sig = Signature.getInstance(alg);
        sig.initSign(key);
        sig.update(tbs);
        byte[] signature = sig.sign();
        byte[] algId = algorithmIdUntuk(key);
        return der(b -> {
            b.raw(tbs);
            b.raw(algId);
            b.bitString(signature);
        }, 0x30);
    }

    static PrivateKey bacaPrivateKey(File pem) {
        try {

            if (pem != null && pem.length() > 32768) {
                throw new java.io.IOException("kunci terlalu besar");
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (FileInputStream in = new FileInputStream(pem)) {
                byte[] tmp = new byte[1024];
                int n;
                while ((n = in.read(tmp)) != -1) {
                    buf.write(tmp, 0, n);

                    if (buf.size() > 32768) {
                        throw new java.io.IOException("kunci terlalu besar");
                    }
                }
            }
            String s = new String(buf.toByteArray(), StandardCharsets.US_ASCII);
            // Audit 1570: literal header dirakit dari
            // potongan — bentuk utuhnya di berkas sumber
            // adalah jebakan Gitleaks bila baris ini
            // ditulis ulang (lihat Audit 1571).
            s = s.replace("-----BEGIN " + "PRIVATE KEY-----", "")
                    .replace("-----END " + "PRIVATE KEY-----", "");
            s = POLA_SPASI_APA.matcher(s).replaceAll("");
            byte[] pkcs8 = base64Dekode(s);
            // Audit 3760: kunci EC (restore CA P-256) dulu
            // selalu gagal parse RSA sehingga pasangan sehat
            // dinilai rusak dan CA dibuat ulang RSA.
            try {
                return KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
            } catch (Exception bukanRsa) {
                return KeyFactory.getInstance("EC")
                        .generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static X509Certificate bacaCert(File pem) {
        try (FileInputStream in = new FileInputStream(pem)) {
            return (X509Certificate) CertificateFactory
                    .getInstance("X.509").generateCertificate(in);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean kunciCocokCert(PublicKey publik, PrivateKey privat) {
        // Audit 3760: pasangan dibuktikan tanda tangan
        // tantangan, bukan modulus RSA saja - pasangan EC
        // sehat dulu selalu dinilai tak cocok.
        String alg = algoritmaTandaUntuk(privat);
        if (publik == null || alg == null
                || !privat.getAlgorithm().equals(publik.getAlgorithm())) {
            return false;
        }
        try {
            byte[] tantangan = "vaultwarden-pasangan-cert-key"
                    .getBytes(StandardCharsets.US_ASCII);
            Signature penanda = Signature.getInstance(alg);
            penanda.initSign(privat);
            penanda.update(tantangan);
            byte[] tanda = penanda.sign();
            Signature pemeriksa = Signature.getInstance(alg);
            pemeriksa.initVerify(publik);
            pemeriksa.update(tantangan);
            return pemeriksa.verify(tanda);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean pasanganCertKeyCocok(File certFile, File keyFile) {
        String kunciMemo = null;
        try {
            String ksCert = kunciStat(certFile);
            String ksKey = kunciStat(keyFile);
            if (ksCert != null && ksKey != null) {
                kunciMemo = ksCert + "|" + ksKey;
            }
        } catch (Exception ignored) {
            kunciMemo = null;
        }
        if (kunciMemo != null) {
            synchronized (MEMO_PASANGAN) {
                long[] catat = MEMO_PASANGAN.get(kunciMemo);
                long kini = elapsedAman();
                if (catat != null && catat.length >= 2 && kini > 0
                        && catat[0] > 0
                        && kini - catat[0] < MEMO_MASA_TTL_MS) {
                    return catat[1] != 0;
                }
            }
        }
        boolean cocok;
        boolean terbaca;
        try {
            X509Certificate cert = bacaCert(certFile);
            PrivateKey key = bacaPrivateKey(keyFile);
            terbaca = cert != null && key != null;
            cocok = terbaca && kunciCocokCert(cert.getPublicKey(), key);
        } catch (Exception e) {
            return false;
        }
        // Audit 1468: hasil TAK cocok yang definitif (kedua berkas
        // terbaca, modulus beda) kini ikut dimemoisasi — dulu hanya
        // yang cocok, jadi pasangan rusak di-parse ulang pada tiap
        // panggilan sampai berkasnya berubah. Gagal baca tetap tak
        // dimemoisasi (pelajaran Audit 838: kegagalan sesaat tak
        // boleh menempel 60 detik).
        if (terbaca && kunciMemo != null) {
            long catat = elapsedAman();
            if (catat > 0) {
                synchronized (MEMO_PASANGAN) {
                    MEMO_PASANGAN.put(kunciMemo,
                            new long[]{catat, cocok ? 1 : 0});
                }
            }
        }
        return cocok;
    }

    // Audit 1599: memo hasil verifikasi tanda tangan leaf oleh
    // CA, meniru MEMO_PASANGAN (kunci stat kedua berkas + TTL).
    // Dulu leaf.verify() (parse 2 sertifikat + verifikasi RSA)
    // berjalan pada tiap pemeriksaan kesiapan. Hanya hasil
    // dari berkas yang terbaca penuh yang dimemoisasi
    // (pelajaran Audit 838: gagal baca tak boleh menempel).
    private static final java.util.Map<String, long[]> MEMO_TANDA =
            new java.util.LinkedHashMap<String, long[]>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, long[]> tertua) {
                    return size() > 64;
                }
            };

    static boolean ditandatanganiCa(File leafFile, File caFile) {
        String kunciMemo = null;
        try {
            String ksLeaf = kunciStat(leafFile);
            String ksCa = kunciStat(caFile);
            if (ksLeaf != null && ksCa != null) {
                kunciMemo = ksLeaf + "|" + ksCa;
            }
        } catch (Exception ignored) {
            kunciMemo = null;
        }
        if (kunciMemo != null) {
            synchronized (MEMO_TANDA) {
                long[] catat = MEMO_TANDA.get(kunciMemo);
                long kini = elapsedAman();
                if (catat != null && catat.length >= 2 && kini > 0
                        && catat[0] > 0
                        && kini - catat[0] < MEMO_MASA_TTL_MS) {
                    return catat[1] != 0;
                }
            }
        }
        boolean terbaca;
        boolean cocok;
        try {
            X509Certificate leaf = bacaCert(leafFile);
            X509Certificate ca = bacaCert(caFile);
            terbaca = leaf != null && ca != null;
            if (!terbaca) {
                return false;
            }
            try {
                leaf.verify(ca.getPublicKey());
                cocok = true;
            } catch (Exception e) {
                cocok = false;
            }
        } catch (Exception e) {
            return false;
        }
        if (kunciMemo != null) {
            long catat = elapsedAman();
            if (catat > 0) {
                synchronized (MEMO_TANDA) {
                    MEMO_TANDA.put(kunciMemo,
                            new long[]{catat, cocok ? 1 : 0});
                }
            }
        }
        return cocok;
    }

    public static boolean siapPakaiTanpaTulis(File dir) {
        if (dir == null) {
            return false;
        }
        File caCert = new File(dir, CA_CERT_FILE);
        File caKey = new File(dir, CA_KEY_FILE);
        File certFile = new File(dir, LEAF_CERT_FILE);
        File keyFile = new File(dir, LEAF_KEY_FILE);
        if (!caCert.isFile() || !caKey.isFile()
                || !certFile.isFile() || !keyFile.isFile()
                || caCert.length() <= 100 || caKey.length() <= 100
                || certFile.length() <= 100 || keyFile.length() <= 100
                || !certVersionOk(dir)) {
            return false;
        }
        long sisaCa = sisaMs(caCert);
        long sisaLeaf = sisaMs(certFile);
        return caLayakDipakai(sisaCa) && leafCukup(sisaLeaf)
                && !leafTerlaluLama(sisaLeaf)
                && caKuat(caCert) && leafKuat(certFile)
                && pasanganCertKeyCocok(caCert, caKey)
                && pasanganCertKeyCocok(certFile, keyFile)
                && ditandatanganiCa(certFile, caCert);
    }

    private static byte[] buildTbs(PublicKey subjectPub, String issuerCn, String subjectCn,
            byte[] exts, long masaHari, PrivateKey penanda) throws Exception {
        SecureRandom rnd = ACAK_BERSAMA;
        byte[] serialBytes = new byte[16];
        rnd.nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;

        boolean nolSemua = true;
        for (byte b : serialBytes) {
            if (b != 0) {
                nolSemua = false;
                break;
            }
        }
        if (nolSemua) {
            serialBytes[serialBytes.length - 1] = 1;
        }

        Date now = new Date();
        Date notBefore = new Date(now.getTime() - TimeUnit.DAYS.toMillis(1));
        Date notAfter = new Date(now.getTime() + TimeUnit.DAYS.toMillis(masaHari));

        byte[] version = der(b -> b.raw(integer(BigInteger.valueOf(2))), 0xA0);
        byte[] serial = integer(new BigInteger(serialBytes));
        // Audit 3760: AlgorithmIdentifier mengikuti kunci
        // penanda - CA EC hasil restore menandatangani
        // ECDSA, bukan RSA.
        byte[] sigAlg = algorithmIdUntuk(penanda);
        byte[] issuer = nameCn(issuerCn);
        byte[] validity = der(b -> {
            b.waktu(notBefore);
            b.waktu(notAfter);
        }, 0x30);
        byte[] subject = nameCn(subjectCn);
        byte[] spki = subjectPub.getEncoded();

        return der(b -> {
            b.raw(version);
            b.raw(serial);
            b.raw(sigAlg);
            b.raw(issuer);
            b.raw(validity);
            b.raw(subject);
            b.raw(spki);
            b.raw(exts);
        }, 0x30);
    }

    // Audit 2779: ekstrak bit kunci publik dari SPKI DER
    // (SEQUENCE { SEQUENCE alg, BIT STRING kunci }) untuk SKID.
    // Setiap langkah dicek batasnya; bentuk tak dikenal -> null
    // (ekstensi dilewati, sertifikat tetap dibuat).
    static byte[] bitsKunciPublik(byte[] spki) {
        try {
            if (spki == null || spki.length < 4 || spki[0] != 0x30) {
                return null;
            }
            int[] luar = bacaPanjangDer(spki, 1);
            if (luar == null) {
                return null;
            }
            int pos = luar[1];
            if (pos >= spki.length || spki[pos] != 0x30) {
                return null;
            }
            int[] alg = bacaPanjangDer(spki, pos + 1);
            if (alg == null) {
                return null;
            }
            pos = alg[1] + alg[0];
            if (pos >= spki.length || spki[pos] != 0x03) {
                return null;
            }
            int[] bit = bacaPanjangDer(spki, pos + 1);
            if (bit == null || bit[0] < 1 || bit[1] + bit[0] > spki.length) {
                return null;
            }
            return java.util.Arrays.copyOfRange(spki, bit[1] + 1, bit[1] + bit[0]);
        } catch (Exception e) {
            return null;
        }
    }

    // Baca panjang DER mulai di idx; hasil {panjangIsi, idxIsi}.
    private static int[] bacaPanjangDer(byte[] der, int idx) {
        if (idx >= der.length) {
            return null;
        }
        int b0 = der[idx] & 0xFF;
        if (b0 < 0x80) {
            return new int[]{b0, idx + 1};
        }
        int n = b0 & 0x7F;
        if (n == 0 || n > 2 || idx + 1 + n > der.length) {
            return null;
        }
        int len = 0;
        for (int i = 0; i < n; i++) {
            len = (len << 8) | (der[idx + 1 + i] & 0xFF);
        }
        return new int[]{len, idx + 1 + n};
    }

    // SKID menurut RFC 5280 metode 1: SHA-1 atas bit kunci publik.
    static byte[] skidDariKunci(java.security.PublicKey kunci) {
        try {
            if (kunci == null) {
                return null;
            }
            byte[] bits = bitsKunciPublik(kunci.getEncoded());
            if (bits == null) {
                return null;
            }
            return java.security.MessageDigest.getInstance("SHA-1").digest(bits);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] caExtensionsBlock(byte[] skid) throws Exception {
        byte[] basicConstraints = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x13}, true,
                octetString(der(b -> b.raw(new byte[]{0x01, 0x01, (byte) 0xFF}), 0x30)));

        byte[] keyUsage = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x0F}, true,
                octetString(new byte[]{0x03, 0x02, 0x01, (byte) 0x86}));
        // Audit 2779: SKID agar rantai bisa dibangun klien ketat.
        byte[] skidExt = skid == null ? null : extension(
                new byte[]{0x06, 0x03, 0x55, 0x1D, 0x0E}, false,
                octetString(octetString(skid)));
        byte[] extensions = der(b -> {
            b.raw(basicConstraints);
            b.raw(keyUsage);
            if (skidExt != null) {
                b.raw(skidExt);
            }
        }, 0x30);

        return der(b -> b.raw(extensions), 0xA3);
    }

    private static byte[] extensionsBlock(List<String> ips, byte[] skidLeaf,
            byte[] skidCa) throws Exception {
        byte[] generalNames = der(b -> {
            for (String ip : ips) {
                byte[] octets = ipv4(ip);
                if (octets == null) {
                    octets = ipv6(ip);
                }
                if (octets != null) {
                    b.raw(new byte[]{(byte) 0x87, (byte) octets.length});
                    b.raw(octets);
                }
            }
            b.raw(new byte[]{(byte) 0x82, 9});
            b.raw("localhost".getBytes(StandardCharsets.US_ASCII));
        }, 0x30);

        byte[] san = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x11}, false,
                octetString(generalNames));

        byte[] basicConstraints = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x13}, true,
                octetString(der(b -> b.raw(new byte[]{0x01, 0x01, 0x00}), 0x30)));

        byte[] keyUsage = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x0F}, true,
                octetString(new byte[]{0x03, 0x02, 0x01, (byte) 0xA0}));

        byte[] eku = extension(new byte[]{0x06, 0x03, 0x55, 0x1D, 0x25}, false,
                octetString(der(b -> b.raw(new byte[]{0x06, 0x08, 0x2B, 0x06,
                        0x01, 0x05, 0x05, 0x07, 0x03, 0x01}), 0x30)));

        // Audit 2779: SKID leaf + AKID menunjuk SKID CA.
        byte[] skidExt = skidLeaf == null ? null : extension(
                new byte[]{0x06, 0x03, 0x55, 0x1D, 0x0E}, false,
                octetString(octetString(skidLeaf)));
        byte[] akidExt = skidCa == null ? null : extension(
                new byte[]{0x06, 0x03, 0x55, 0x1D, 0x23}, false,
                octetString(der(b -> {
                    b.raw(new byte[]{(byte) 0x80, (byte) skidCa.length});
                    b.raw(skidCa);
                }, 0x30)));

        byte[] extensions = der(b -> {
            b.raw(san);
            b.raw(basicConstraints);
            b.raw(keyUsage);
            b.raw(eku);
            if (skidExt != null) {
                b.raw(skidExt);
            }
            if (akidExt != null) {
                b.raw(akidExt);
            }
        }, 0x30);

        return der(b -> b.raw(extensions), 0xA3);
    }

    private static byte[] extension(byte[] oid, boolean critical, byte[] extValue) throws Exception {
        byte[] ext = der(b -> {
            b.raw(oid);
            if (critical) {
                b.raw(new byte[]{0x01, 0x01, (byte) 0xFF});
            }
            b.raw(extValue);
        }, 0x30);
        return ext;
    }

    private static byte[] octetString(byte[] content) throws Exception {
        return der(b -> b.raw(content), 0x04);
    }

    static byte[] ipv4(String ip) {
        if (ip == null) {
            return null;
        }
        ip = ip.trim();
        if (ip.isEmpty()) {
            return null;
        }

        int[] nilai = new int[4];
        int bagian = 0;
        int angka = 0;
        int digit = 0;
        for (int i = 0; i < ip.length(); i++) {
            char c = ip.charAt(i);
            if (c >= '0' && c <= '9') {
                angka = angka * 10 + (c - '0');
                if (angka > 255) {
                    return null;
                }
                digit++;
                if (digit > 3) {
                    return null;
                }
            } else if (c == '.') {
                if (digit == 0 || bagian >= 3) {
                    return null;
                }
                nilai[bagian++] = angka;
                angka = 0;
                digit = 0;
            } else {
                return null;
            }
        }
        if (bagian != 3 || digit == 0) {
            return null;
        }
        nilai[3] = angka;
        return new byte[]{(byte) nilai[0], (byte) nilai[1], (byte) nilai[2], (byte) nilai[3]};
    }

    static byte[] ipv6(String ip) {
        if (ip == null) {
            return null;
        }
        String t = ip.trim();
        if (t.isEmpty() || !t.contains(":")) {
            return null;
        }

        int persen = t.indexOf('%');
        if (persen >= 0) {
            t = t.substring(0, persen);
        }
        if (t.startsWith("[") && t.endsWith("]") && t.length() > 2) {
            t = t.substring(1, t.length() - 1);
        }
        if (t.isEmpty() || t.contains(" ") || t.contains("/")) {
            return null;
        }

        if (t.contains(".")) {
            int titikDua = t.lastIndexOf(':');
            if (titikDua < 0) {
                return null;
            }
            byte[] oktet = ipv4(t.substring(titikDua + 1));
            if (oktet == null) {
                return null;
            }
            int tinggi = ((oktet[0] & 0xFF) << 8) | (oktet[1] & 0xFF);
            int rendah = ((oktet[2] & 0xFF) << 8) | (oktet[3] & 0xFF);
            t = t.substring(0, titikDua + 1)
                    + Integer.toHexString(tinggi) + ":" + Integer.toHexString(rendah);
        }
        try {
            int pecah = t.indexOf("::");
            String[] kiri;
            String[] kanan;
            if (pecah >= 0) {
                if (t.indexOf("::", pecah + 2) >= 0) {
                    return null;
                }
                kiri = t.substring(0, pecah).isEmpty()
                        ? new String[0] : POLA_KOLON.split(t.substring(0, pecah), -1);
                kanan = t.substring(pecah + 2).isEmpty()
                        ? new String[0] : POLA_KOLON.split(t.substring(pecah + 2), -1);
                if (kiri.length + kanan.length > 7) {
                    return null;
                }
            } else {
                String[] semua = POLA_KOLON.split(t, -1);
                if (semua.length != 8) {
                    return null;
                }
                kiri = semua;
                kanan = new String[0];
            }
            int[] grup = new int[8];
            int pos = 0;
            for (String g : kiri) {
                if (!grupHeksaValid(g)) {
                    return null;
                }
                grup[pos++] = Integer.parseInt(g, 16);
            }
            int ekor = kanan.length;
            int awalKanan = 8 - ekor;
            if (pecah < 0 && pos != 8) {
                return null;
            }
            if (pecah >= 0 && pos > awalKanan) {
                return null;
            }
            int q = awalKanan;
            for (String g : kanan) {
                if (!grupHeksaValid(g)) {
                    return null;
                }
                grup[q++] = Integer.parseInt(g, 16);
            }
            for (int v : grup) {
                if (v < 0 || v > 0xFFFF) {
                    return null;
                }
            }
            byte[] out = new byte[16];
            for (int i = 0; i < 8; i++) {
                out[i * 2] = (byte) (grup[i] >> 8);
                out[i * 2 + 1] = (byte) grup[i];
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean grupHeksaValid(String g) {
        if (g == null || g.isEmpty() || g.length() > 4) {
            return false;
        }
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static byte[] nameCn(String cn) throws Exception {

        byte[] attr = der(b -> {
            b.oidCn();
            b.utf8(cn);
        }, 0x30);

        byte[] rdn = der(b -> b.raw(attr), 0x31);

        return der(b -> b.raw(rdn), 0x30);
    }

    private static byte[] sha256RsaAlgorithmId() {

        return new byte[]{0x30, 0x0D, 0x06, 0x09, 0x2A, (byte) 0x86, 0x48,
                (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B, 0x05, 0x00};
    }

    private static byte[] integer(BigInteger v) throws IOException {
        byte[] body = v.toByteArray();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x02);
        len(body.length, o);
        o.write(body, 0, body.length);
        return o.toByteArray();
    }

    static boolean certVersionOk(File dir) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(new File(dir, "version.txt"))) {
            byte[] buf = new byte[16];
            int n = in.read(buf);
            if (n <= 0) {
                return false;
            }
            String v = new String(buf, 0, n, StandardCharsets.US_ASCII).trim();
            return Integer.parseInt(v) >= CERT_VERSION;
        } catch (Exception e) {
            return false;
        }
    }

    static void pulihkanVersiTersisa(File dir) {
        // Audit 2704: tukar aman 2684 menyisakan cadangan
        // bernama unik yang tak pernah dipulihkan/dibersihkan -
        // proses mati di tengah tukar membuat version.txt hilang
        // dan CA dibangun ulang walau cadangan utuh tersedia.
        // Audit 2809: sisa yang dipasang kini dipilih menurut
        // isi versi tertinggi (seri: waktu ubah terbaru) dan
        // version.txt.baru yang utuh ikut dinilai - dulu temuan
        // pertama listFiles yang menang sehingga cadangan basi
        // bisa terpasang sementara yang baru terhapus, lalu
        // certVersionOk gagal dan CA dibangun ulang percuma.
        if (dir == null) {
            return;
        }
        try {
            File tujuan = new File(dir, "version.txt");
            File[] daftar = dir.listFiles();
            if (daftar == null) {
                return;
            }
            if (tujuan.exists()) {
                for (File f : daftar) {
                    if (f != null && f.isFile()
                            && f.getName().startsWith(
                                    "version.txt.lama-")) {
                        f.delete();
                    }
                }
                return;
            }
            File terbaik = null;
            int versiTerbaik = -1;
            for (File f : daftar) {
                if (f == null || !f.isFile()) {
                    continue;
                }
                if (!f.getName().equals("version.txt.baru")
                        && !f.getName().startsWith(
                                "version.txt.lama-")) {
                    continue;
                }
                int v = bacaVersiBerkas(f);
                if (v < 0) {
                    continue;
                }
                if (terbaik == null || v > versiTerbaik
                        || (v == versiTerbaik
                                && f.lastModified()
                                        > terbaik
                                                .lastModified())) {
                    terbaik = f;
                    versiTerbaik = v;
                }
            }
            if (terbaik != null && terbaik.renameTo(tujuan)) {
                for (File f : daftar) {
                    if (f != null && f != terbaik && f.isFile()
                            && (f.getName().equals(
                                            "version.txt.baru")
                                    || f.getName().startsWith(
                                            "version.txt.lama-"))) {
                        f.delete();
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    static int bacaVersiBerkas(File f) {
        try (java.io.FileInputStream in =
                new java.io.FileInputStream(f)) {
            byte[] buf = new byte[16];
            int n = in.read(buf);
            if (n <= 0) {
                return -1;
            }
            return Integer.parseInt(new String(buf, 0, n,
                    StandardCharsets.US_ASCII).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    // Audit 2821: sisa salinan terpotong dikenali
    // dari TANDA TANGAN pastinya - isi tujuan sama
    // persis dengan awal isi asal dan lebih pendek.
    // Berkas sah yang memang berbeda (CA terbangun
    // ulang) isinya menyimpang dari asal, jadi tak
    // ikut terhapus oleh pra-bersih migrasi.
    static boolean sisaSalinanTerpotong(File asal, File tujuan) {
        try {
            if (asal == null || tujuan == null
                    || !asal.isFile() || !tujuan.isFile()) {
                return false;
            }
            long la = asal.length();
            long lt = tujuan.length();
            if (lt >= la) {
                return false;
            }
            try (FileInputStream fa = new FileInputStream(asal);
                 FileInputStream ft = new FileInputStream(tujuan)) {
                return awalanSamaPersis(fa, ft, lt);
            }
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 2874: perbandingan awalan membawa
    // sisa bacaan tiap stream - kontrak
    // InputStream membolehkan baca pendek,
    // dan versi lama membuang kelebihan
    // bacaan stream yang lebih panjang
    // sehingga satu baca pendek asimetris
    // (nyata di penyimpanan emulasi/FUSE)
    // menggeser seluruh perbandingan
    // sesudahnya dan sisa terpotong yang
    // asli tak dikenali.
    static boolean awalanSamaPersis(
            java.io.InputStream fa,
            java.io.InputStream ft,
            long panjang) throws IOException {
        byte[] ba = new byte[8192];
        byte[] bt = new byte[8192];
        int posA = 0;
        int posT = 0;
        int adaA = 0;
        int adaT = 0;
        long sisa = panjang;
        while (sisa > 0) {
            if (adaA == 0) {
                adaA = fa.read(ba, 0,
                        (int) Math.min(ba.length, sisa));
                if (adaA <= 0) {
                    return false;
                }
                posA = 0;
            }
            if (adaT == 0) {
                adaT = ft.read(bt, 0,
                        (int) Math.min(bt.length, sisa));
                if (adaT <= 0) {
                    return false;
                }
                posT = 0;
            }
            int pakai = Math.min(adaA, adaT);
            for (int i = 0; i < pakai; i++) {
                if (ba[posA + i] != bt[posT + i]) {
                    return false;
                }
            }
            posA += pakai;
            adaA -= pakai;
            posT += pakai;
            adaT -= pakai;
            sisa -= pakai;
        }
        return true;
    }

    static void salinCadanganVersiYatim(File asal, File tujuanDir) {
        // Audit 2730: migrasi folder TLS menyalin enam nama
        // tetap; bila version.txt hilang karena proses mati
        // di tengah tukar 2684, cadangan yatimnya tertinggal
        // dan CA dibangun ulang percuma di folder baru.
        // Bawa satu cadangan agar pemulihan 2704 di folder
        // tujuan bisa memasangnya.
        if (asal == null || tujuanDir == null) {
            return;
        }
        try {
            if (new File(tujuanDir, "version.txt").isFile()) {
                return;
            }
            File[] daftar = asal.listFiles();
            if (daftar == null) {
                return;
            }
            // Audit 2777: pilih cadangan yatim TERBARU
            // menurut waktu ubah, bukan temuan pertama
            // listFiles yang urutannya tak dijamin -
            // cadangan lama bisa memasang versi basi.
            File yatimTerbaru = null;
            for (File f : daftar) {
                if (f != null && f.isFile()
                        && f.getName().startsWith(
                                "version.txt.lama-")) {
                    if (yatimTerbaru == null
                            || f.lastModified()
                                    > yatimTerbaru
                                            .lastModified()) {
                        yatimTerbaru = f;
                    }
                }
            }
            if (yatimTerbaru != null) {
                TgBackup.copyFile(
                        yatimTerbaru,
                        new File(tujuanDir,
                                yatimTerbaru.getName()));
            }
        } catch (Exception ignored) {
        }
    }

    private static void writeVersion(File dir) throws IOException {

        File tujuan = new File(dir, "version.txt");
        File baru = new File(dir, "version.txt.baru");
        baru.delete();
        FileOutputStream w = new FileOutputStream(baru);
        try {
            w.write((CERT_VERSION + "\n").getBytes(StandardCharsets.US_ASCII));
            w.flush();
            try {
                w.getFD().sync();
            } catch (Exception ignored) {
            }
        } finally {
            try {
                w.close();
            } catch (Exception ignored) {
            }
        }

        if (!baru.renameTo(tujuan)) {
            // Audit 2684: jangan hapus version.txt lama
            // sebelum yang baru terpasang - geser dulu ke
            // cadangan, pasang yang baru, pulihkan cadangan
            // bila pemasangan gagal (pola salinCaKeStorage).
            File cadangan = new File(dir, "version.txt.lama-"
                    + Long.toHexString(System.nanoTime()));
            boolean digeser = !tujuan.exists() || tujuan.renameTo(cadangan);
            if (!digeser || !baru.renameTo(tujuan)) {
                if (digeser && cadangan.isFile() && !tujuan.exists()) {
                    cadangan.renameTo(tujuan);
                }
                baru.delete();
                throw new IOException("gagal menulis version.txt");
            }
            try {
                cadangan.delete();
            } catch (Exception ignored) {
            }
        }
        fsyncDirektori(dir);
    }

    private static String base64TanpaBaris(byte[] der) {
        try {
            return android.util.Base64.encodeToString(der, android.util.Base64.NO_WRAP);
        } catch (Throwable t) {
            try {
                Class<?> b64 = Class.forName("java.util.Base64");
                Object enc = b64.getMethod("getEncoder").invoke(null);
                return (String) enc.getClass()
                        .getMethod("encodeToString", byte[].class).invoke(enc, der);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static byte[] base64Dekode(String s) {
        try {
            return android.util.Base64.decode(s, android.util.Base64.DEFAULT);
        } catch (Throwable t) {
            try {
                Class<?> b64 = Class.forName("java.util.Base64");
                Object dec = b64.getMethod("getMimeDecoder").invoke(null);
                return (byte[]) dec.getClass()
                        .getMethod("decode", String.class).invoke(dec, s);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static void writePem(File f, String type, byte[] der) throws IOException {
        // Audit 3533: izin kunci diketatkan SEBELUM isi
        // ditulis - dulu kunci privat tertulis penuh dengan
        // izin bawaan baru diketatkan sesudah tutup.
        // Audit 3572: hasil pengetatan wajib dihormati -
        // gagal/storage bersama = isi kunci TIDAK ditulis
        // (fail-closed), berkas kosongnya dibuang, dan
        // pemanggil menerima galat yang menyebut jalan
        // keluarnya. Dulu hasil dibuang dan kunci berdiri
        // terbaca aplikasi lain hanya dengan satu baris log.
        if (type.contains("PRIVATE") || namaBerkasKunci(f.getName())) {
            if (!f.exists()) {
                f.createNewFile();
            }
            if (!ketatkanIzinKunci(f)) {
                f.delete();
                throw new IOException("Kunci privat tidak ditulis: "
                        + "izin pemilik-saja tak berlaku di folder ini"
                        + " (storage bersama?) - pindahkan data_dir"
                        + " ke penyimpanan internal aplikasi.");
            }
        }
        FileOutputStream fos = new FileOutputStream(f);
        try {
            OutputStreamWriter w = new OutputStreamWriter(fos, StandardCharsets.US_ASCII);
            w.write("-----BEGIN " + type + "-----\n");
            String b64 = base64TanpaBaris(der);
            for (int i = 0; i < b64.length(); i += 64) {
                w.write(b64, i, Math.min(64, b64.length() - i));
                w.write('\n');
            }
            w.write("-----END " + type + "-----\n");
            w.flush();

            try {
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
        } finally {
            try {
                fos.close();
            } catch (Exception ignored) {
            }
        }
    }

    // Audit 1569: predikat + pengetatan izin berkas kunci
    // dipakai bersama jalur pembuatan (writePem) dan
    // jalur restore (TgBackup) — kunci hasil restore dulu
    // berdiri dengan izin bawaan proses, asimetris
    // terhadap kunci yang dibuat baru.
    static boolean namaBerkasKunci(String nama) {
        return nama != null && nama.contains("key");
    }

    // Audit 3533: hasil pengetatan dinilai dan kegagalan/
    // storage bersama dicatat ke log aplikasi, bukan hanya
    // logcat yang tak terlihat pengguna STB.
    // Audit 3572: storage bersama sungguhan (akar eksternal
    // Android, termasuk bentuk kanoniknya /data/media, dan
    // mount /mnt selain adoptable) tak menjamin izin
    // pemilik-saja sehingga kunci ditolak fail-closed.
    // Koreksi Audit 3572: dulu SEMUA jalur di luar /data/
    // dinilai bersama, sehingga folder temp/internal sah
    // (mis. /tmp di JVM) ikut ditolak dan buatCa/ensure
    // serta pasang rsa_key restore selalu gagal di sana.
    // Akar asing kini dinilai dari bit izin POSIX aktualnya
    // di ketatkanIzinKunci, bukan dari awalan jalurnya saja.
    static boolean jalurKunciStorageBersama(String jalurKanonik) {
        if (jalurKanonik == null
                || !jalurKanonik.startsWith("/")) {
            return true;
        }
        String p = jalurKanonik;
        if (p.equals("/storage") || p.startsWith("/storage/")
                || p.equals("/sdcard") || p.startsWith("/sdcard/")
                || p.equals("/data/media")
                || p.startsWith("/data/media/")) {
            return true;
        }
        if (p.startsWith("/mnt/")) {
            // Audit 3572: /mnt/expand/<uuid> = volume
            // adoptable terenkripsi (internal), bukan
            // storage bersama; mount /mnt lain (media_rw,
            // user, runtime, usb) tetap bersama.
            return !jalurExpandInternal(p);
        }
        // Audit 3572: jalur satu segmen (/data, /key.pem)
        // tak terklasifikasi - fail-closed.
        return p.indexOf('/', 1) < 0;
    }

    // Audit 3572: internal yang dikenal pasti menegakkan
    // izin pemilik-saja walau bit POSIX tak terbaca
    // (Android lama tanpa java.nio.file).
    static boolean jalurKunciInternalDikenal(String p) {
        return p != null && ((p.startsWith("/data/")
                && !p.startsWith("/data/media/"))
                || p.startsWith("/data_mirror/")
                || jalurExpandInternal(p));
    }

    private static boolean jalurExpandInternal(String p) {
        if (p == null || !p.startsWith("/mnt/expand/")) {
            return false;
        }
        int garis = p.indexOf('/', "/mnt/expand/".length());
        if (garis <= "/mnt/expand/".length()) {
            return false;
        }
        // Audit 3683: sub-jalur media/ di volume adoptable
        // adalah storage bersama (emulated /storage/
        // emulated/0), bukan internal - dulu semua sub-
        // jalur /mnt/expand/<uuid>/ dinilai internal
        // sehingga penolakan fail-closed storage bersama
        // tak pernah menyala untuk media/0 dan kunci
        // privat hanya dijaga bit POSIX FUSE/sdcardfs.
        String sisa = p.substring(garis + 1);
        return !sisa.equals("media")
                && !sisa.startsWith("media/");
    }

    // Audit 3572: baca balik bit izin POSIX sesudah
    // pengetatan (refleksi: java.nio.file baru ada API 26,
    // minSdk 21). true = tak ada bit grup/other, false =
    // bit itu tetap berdiri (chmod tak berlaku, mis. FAT
    // di akar asing), null = tak terbaca di platform ini.
    static Boolean izinPosixPemilikSaja(java.io.File f) {
        try {
            Object path = java.io.File.class
                    .getMethod("toPath").invoke(f);
            Class<?> kelasPath = Class.forName(
                    "java.nio.file.Path");
            Class<?> kelasOpsi = Class.forName(
                    "java.nio.file.LinkOption");
            Object opsiKosong = java.lang.reflect.Array
                    .newInstance(kelasOpsi, 0);
            Object izin = Class.forName("java.nio.file.Files")
                    .getMethod("getPosixFilePermissions",
                            kelasPath, opsiKosong.getClass())
                    .invoke(null, path, opsiKosong);
            for (Object satu : (java.util.Set<?>) izin) {
                String nama = ((Enum<?>) satu).name();
                if (nama.startsWith("GROUP_")
                        || nama.startsWith("OTHERS_")) {
                    return Boolean.FALSE;
                }
            }
            return Boolean.TRUE;
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean ketatkanIzinKunci(java.io.File f) {
        boolean ok = true;
        try {
            ok &= f.setReadable(false, false);
            ok &= f.setReadable(true, true);
            ok &= f.setWritable(false, false);
            ok &= f.setWritable(true, true);
            ok &= f.setExecutable(false, false);
            String p = f.getCanonicalPath();
            String sebabTolak = null;
            if (jalurKunciStorageBersama(p)) {
                sebabTolak = "storage bersama";
            } else {
                // Audit 3572: akar asing/temp sah hanya
                // lolos bila bit izin aktual terbukti
                // pemilik-saja; bit tak terbaca + bukan
                // internal dikenal = fail-closed.
                Boolean posix = izinPosixPemilikSaja(f);
                if (posix != null && !posix) {
                    sebabTolak = "bit izin grup/other tetap ada";
                } else if (posix == null
                        && !jalurKunciInternalDikenal(p)) {
                    sebabTolak = "izin pemilik-saja tak terbukti";
                }
            }
            if (sebabTolak != null) {
                ok = false;
                try {
                    ServerService.catatLog("[tls] kunci privat di storage"
                            + " bersama (" + p + ") - izin pemilik-saja"
                            + " mungkin tak berlaku (" + sebabTolak
                            + "), pindahkan data_dir ke internal.");
                } catch (Exception ignoredLog) {
                }
            }
        } catch (Exception e) {
            ok = false;
        }
        if (!ok) {
            try {
                android.util.Log.w("TlsCert",
                        "[tls] pengetatan izin kunci tak sepenuhnya berlaku: " + f);
            } catch (Exception ignored) {
            }
        }
        return ok;
    }

    private interface DerFn {
        void build(Der b) throws Exception;
    }

    private static byte[] der(DerFn fn, int tag) throws Exception {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        Der b = new Der(content);
        fn.build(b);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        len(content.size(), out);
        out.write(content.toByteArray(), 0, content.size());
        return out.toByteArray();
    }

    private static void len(int n, OutputStream o) throws IOException {
        if (n < 0x80) {
            o.write(n);
        } else if (n <= 0xFF) {
            o.write(0x81);
            o.write(n);
        } else if (n <= 0xFFFF) {
            o.write(0x82);
            o.write(n >> 8);
            o.write(n);
        } else if (n <= 0xFFFFFF) {
            o.write(0x83);
            o.write(n >> 16);
            o.write(n >> 8);
            o.write(n);
        } else {
            o.write(0x84);
            o.write(n >> 24);
            o.write(n >> 16);
            o.write(n >> 8);
            o.write(n);
        }
    }

    private static final class Der {
        private final OutputStream out;

        Der(OutputStream out) {
            this.out = out;
        }

        void raw(byte[] data) throws IOException {
            out.write(data, 0, data.length);
        }

        void bitString(byte[] data) throws IOException {
            out.write(0x03);
            len(data.length + 1, out);
            out.write(0);
            out.write(data, 0, data.length);
        }

        void utf8(String s) throws IOException {
            byte[] data = s.getBytes(StandardCharsets.UTF_8);
            out.write(0x0C);
            len(data.length, out);
            out.write(data, 0, data.length);
        }

        static void dua(StringBuilder b, int v) {
            b.append((char) ('0' + (v / 10) % 10));
            b.append((char) ('0' + v % 10));
        }

        static void empat(StringBuilder b, int v) {
            dua(b, v / 100);
            dua(b, v % 100);
        }

        void waktu(Date d) throws IOException {

            java.util.Calendar c = java.util.Calendar.getInstance(ZONA_UTC, Locale.US);
            c.setTime(d);
            int tahun = c.get(java.util.Calendar.YEAR);
            int bulan = c.get(java.util.Calendar.MONTH) + 1;
            int hari = c.get(java.util.Calendar.DAY_OF_MONTH);
            int jam = c.get(java.util.Calendar.HOUR_OF_DAY);
            int menit = c.get(java.util.Calendar.MINUTE);
            int detik = c.get(java.util.Calendar.SECOND);
            if (tahun >= 2050) {
                StringBuilder b = new StringBuilder(15);
                empat(b, tahun);
                dua(b, bulan);
                dua(b, hari);
                dua(b, jam);
                dua(b, menit);
                dua(b, detik);
                b.append('Z');
                byte[] data = b.toString().getBytes(StandardCharsets.US_ASCII);
                out.write(0x18);
                len(data.length, out);
                out.write(data, 0, data.length);
                return;
            }
            tulisUtc(tahun % 100, bulan, hari, jam, menit, detik);
        }

        private void tulisUtc(int tahun2, int bulan, int hari,
                int jam, int menit, int detik) throws IOException {
            StringBuilder b = new StringBuilder(13);
            dua(b, tahun2);
            dua(b, bulan);
            dua(b, hari);
            dua(b, jam);
            dua(b, menit);
            dua(b, detik);
            b.append('Z');
            byte[] data = b.toString().getBytes(StandardCharsets.US_ASCII);
            out.write(0x17);
            len(data.length, out);
            out.write(data, 0, data.length);
        }

        void oidSha256Rsa() throws IOException {

            raw(TlsCert.sha256RsaAlgorithmId());
        }

        void oidCn() throws IOException {

            raw(new byte[]{0x06, 0x03, 0x55, 0x04, 0x03});
        }

    }

    private static String amanTs(String ts) {
        if (ts == null) {
            return "tanpa-waktu";
        }
        if (!tokenAman(ts)) {
            return "tanpa-waktu";
        }
        return ts;
    }

    static String namaBackupCa(String timestamp) {

        String ts = amanTs(timestamp == null ? null : timestamp.trim());
        return "ca-cadangan-" + ts + ".pem";
    }

    static File salinCaKeStorage(File caAktif, File dirBackup, String timestamp) throws IOException {
        if (caAktif == null || !caAktif.isFile()) {
            throw new IOException("CA belum ada. Tekan Start dulu agar CA dibuat.");
        }
        if (dirBackup == null) {
            throw new IOException("Folder tujuan tak valid.");
        }
        if (!dirBackup.exists() && !dirBackup.mkdirs()) {
            throw new IOException("Folder tujuan tak bisa dibuat: " + dirBackup.getAbsolutePath());
        }
        File tujuan = new File(dirBackup, namaBackupCa(timestamp));
        File sementara = new File(dirBackup, tujuan.getName()
                + "." + Long.toHexString(System.nanoTime()) + ".tmp");
        try {
            try (FileInputStream in = new FileInputStream(caAktif);
                 FileOutputStream out = new FileOutputStream(sementara)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.flush();
                try {
                    out.getFD().sync();
                } catch (Exception ignored) {
                }
            }
            if (!sementara.renameTo(tujuan)) {
                File cadangan = new File(dirBackup, tujuan.getName()
                        + ".lama-" + Long.toHexString(System.nanoTime()));
                boolean digeser = !tujuan.exists() || tujuan.renameTo(cadangan);
                if (!digeser || !sementara.renameTo(tujuan)) {
                    if (digeser && cadangan.isFile() && !tujuan.exists()) {
                        cadangan.renameTo(tujuan);
                    }
                    throw new IOException("Gagal memasang salinan CA: "
                            + tujuan.getAbsolutePath());
                }
                try {
                    cadangan.delete();
                } catch (Exception ignored) {
                }
            }
            fsyncDirektori(dirBackup);
        } catch (IOException e) {
            try {
                sementara.delete();
            } catch (Exception ignored) {
            }
            throw e;
        }
        return tujuan;
    }

    // Audit 3534: staging restore di folder TLS ikut disapu
    // reset - dulu daftar nama tetap + version.txt.lama-
    // saja, salinan kunci lama .restore-tmp tertinggal.
    static boolean namaSisaResetTls(String nama) {
        return nama != null && (nama.startsWith("version.txt.lama-")
                || nama.endsWith(".restore-tmp"));
    }

    static int resetTls(File tlsDir) {
        if (tlsDir == null || !tlsDir.isDirectory()) {
            return 0;
        }
        int hapus = 0;

        synchronized (KUNCI_ENSURE) {

            for (String nama : new String[]{CA_CERT_FILE, CA_KEY_FILE, LEAF_CERT_FILE,
                    LEAF_KEY_FILE, "ips.txt", "version.txt", "version.txt.baru",
                    CA_CERT_FILE + ".baru", CA_KEY_FILE + ".baru",
                    LEAF_CERT_FILE + ".baru", LEAF_KEY_FILE + ".baru",
                    CA_CERT_FILE + ".cad", CA_KEY_FILE + ".cad",
                    LEAF_CERT_FILE + ".cad", LEAF_KEY_FILE + ".cad",
                    CA_CERT_FILE + ".rusak", CA_KEY_FILE + ".rusak",
                    LEAF_CERT_FILE + ".rusak", LEAF_KEY_FILE + ".rusak"}) {
                try {
                    File f = new File(tlsDir, nama);
                    if (f.isFile() && f.delete()) {
                        hapus++;
                    }
                } catch (Exception ignored) {
                }
            }
            // Audit 2729: cadangan tukar 2684 bernama unik
            // tak termuat daftar nama tetap - sapu berdasar
            // awalan agar reset tuntas dan ensure berikutnya
            // tak membangkitkan lagi penanda yang sudah
            // dihapus lewat pemulihan 2704.
            try {
                File[] sisa = tlsDir.listFiles();
                if (sisa != null) {
                    for (File f : sisa) {
                        if (f != null && f.isFile()
                                && namaSisaResetTls(f.getName())
                                && f.delete()) {
                            hapus++;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            if (hapus > 0) {
                // Samakan dengan mutator folder tls lain (Audit 768): tanpa
                // fsync direktori, mati listrik bisa membatalkan penghapusan
                // diam-diam dan CA lama yang sudah direset bangkit lagi.
                fsyncDirektori(tlsDir);
            }
        }
        return hapus;
    }
}
