package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class TlsCertTest {

    @Test
    public void ukuranSidikWajarAudit3539() throws Exception {
        // Audit 3539: berkas raksasa tak di-CRC penuh.
        assertTrue(TlsCert.ukuranSidikWajar(2048));
        assertTrue(TlsCert.ukuranSidikWajar(TlsCert.BATAS_SIDIK_ISI));
        assertFalse(TlsCert.ukuranSidikWajar(TlsCert.BATAS_SIDIK_ISI + 1));
        File besar = File.createTempFile("tlsbesar", ".pem");
        try (java.io.RandomAccessFile raf =
                new java.io.RandomAccessFile(besar, "rw")) {
            raf.setLength(TlsCert.BATAS_SIDIK_ISI + 1000);
        }
        // Audit 3609: sidik berkas besar ikut isi cuplikan -
        // penggantian seukuran terbaca berbeda.
        long sidikBesar = TlsCert.sidikIsi(besar);
        try (java.io.RandomAccessFile raf =
                new java.io.RandomAccessFile(besar, "rw")) {
            raf.seek(0);
            raf.write(7);
        }
        org.junit.Assert.assertNotEquals(sidikBesar, TlsCert.sidikIsi(besar));
        besar.delete();
    }

    @Test
    public void namaSisaResetTlsAudit3534() {
        // Audit 3534: staging restore kunci lama ikut sapu.
        assertTrue(TlsCert.namaSisaResetTls("ca-key.pem.restore-tmp"));
        assertTrue(TlsCert.namaSisaResetTls("key.pem.restore-tmp"));
        assertTrue(TlsCert.namaSisaResetTls("version.txt.lama-123"));
        assertFalse(TlsCert.namaSisaResetTls("ca.pem"));
        assertFalse(TlsCert.namaSisaResetTls(null));
    }

    @Test
    public void sertifikatKuatAudit3532() {
        // Audit 3532: RSA-1024/SHA1/EKU salah ditolak.
        assertFalse(TlsCert.kunciRsaCukup(1024));
        assertTrue(TlsCert.kunciRsaCukup(2048));
        // Audit 3761: e=1/genap/raksasa ditolak.
        assertFalse(TlsCert.eksponenRsaCukup(java.math.BigInteger.ONE));
        assertFalse(TlsCert.eksponenRsaCukup(java.math.BigInteger.valueOf(2)));
        assertFalse(TlsCert.eksponenRsaCukup(null));
        assertTrue(TlsCert.eksponenRsaCukup(java.math.BigInteger.valueOf(3)));
        assertTrue(TlsCert.eksponenRsaCukup(java.math.BigInteger.valueOf(65537)));
        assertFalse(TlsCert.eksponenRsaCukup(
                java.math.BigInteger.ONE.shiftLeft(40).add(java.math.BigInteger.ONE)));
        assertFalse(TlsCert.algoritmaTandaTanganKuat("SHA1withRSA"));
        assertFalse(TlsCert.algoritmaTandaTanganKuat("MD5withRSA"));
        assertTrue(TlsCert.algoritmaTandaTanganKuat("SHA256withRSA"));
        assertFalse(TlsCert.algoritmaTandaTanganKuat(null));
        // Audit 3608: MD2/ECDSA/EC/SAN/EKU.
        assertFalse(TlsCert.algoritmaTandaTanganKuat("MD2withRSA"));
        assertTrue(TlsCert.algoritmaTandaTanganKuat("SHA256withECDSA"));
        assertTrue(TlsCert.kunciEcCukup(256));
        assertFalse(TlsCert.kunciEcCukup(192));
        assertFalse(TlsCert.ekuLeafCukup(
                java.util.Collections.singletonList("2.5.29.37.0")));
        assertTrue(TlsCert.sanLeafCukup(java.util.Collections.singletonList(
                java.util.Arrays.<Object>asList(2, "vault.local"))));
        assertFalse(TlsCert.sanLeafCukup(java.util.Collections.singletonList(
                java.util.Arrays.<Object>asList(1, "a@b.c"))));
        assertTrue(TlsCert.ekuLeafCukup(null));
        assertTrue(TlsCert.ekuLeafCukup(
                java.util.Collections.singletonList("1.3.6.1.5.5.7.3.1")));
        assertFalse(TlsCert.ekuLeafCukup(
                java.util.Collections.singletonList("1.3.6.1.5.5.7.3.2")));
    }

    @org.junit.Test
    public void sidikIsi_bedaIsiBedaSidik() throws Exception {
        java.io.File a = java.io.File.createTempFile("tlsa", ".pem");
        java.io.File b = java.io.File.createTempFile("tlsb", ".pem");
        byte[] isiA = new byte[2048];
        byte[] isiB = new byte[2048];
        for (int i = 0; i < isiA.length; i++) {
            isiA[i] = (byte) (i % 253);
            isiB[i] = (byte) (i % 253);
        }
        isiB[isiB.length - 1] = (byte) (isiB[isiB.length - 1] + 1);
        java.nio.file.Files.write(a.toPath(), isiA);
        java.nio.file.Files.write(b.toPath(), isiB);
        org.junit.Assert.assertEquals(TlsCert.sidikIsi(a), TlsCert.sidikIsi(a));
        org.junit.Assert.assertNotEquals(TlsCert.sidikIsi(a), TlsCert.sidikIsi(b));
        java.io.File kecil = java.io.File.createTempFile("tlsk", ".pem");
        java.nio.file.Files.write(kecil.toPath(), "abc".getBytes("UTF-8"));
        TlsCert.sidikIsi(kecil);
        a.delete();
        b.delete();
        kecil.delete();
    }

    @org.junit.Test
    public void sidikIsi_bedaTengahBedaSidik() throws Exception {
        java.io.File a = java.io.File.createTempFile("tlsa2", ".pem");
        java.io.File b = java.io.File.createTempFile("tlsb2", ".pem");
        byte[] isiA = new byte[4096];
        byte[] isiB = new byte[4096];
        for (int i = 0; i < isiA.length; i++) {
            isiA[i] = (byte) (i % 251);
            isiB[i] = (byte) (i % 251);
        }
        isiB[2048] = (byte) (isiB[2048] + 1);
        java.nio.file.Files.write(a.toPath(), isiA);
        java.nio.file.Files.write(b.toPath(), isiB);
        org.junit.Assert.assertNotEquals(TlsCert.sidikIsi(a), TlsCert.sidikIsi(b));
        a.delete();
        b.delete();
    }

    // Sertifikat uji self-signed (DER, CN=uji, berlaku 2026-2036) untuk
    // kunci regresi Audit 838.
    private static final String SERT_UJI_B64 =
            "MIIC/TCCAeWgAwIBAgIUFT/L68G7ZZPBwLPmq1jCZMfPVQUwDQYJKoZIhvcNAQELBQAwDjEMMAoGA1UEAwwDdWppMB4XDTI2MTAzMTEzMjkxNVoXDTM2MTAyODEzMjkxNVowDjEMMAoGA1UEAwwDdWppMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAs+Vm3KAlX91Y692SKlxRgr9+/uVIaWk3wbazBb+l2hDblbyZ4aDPfy+iJwkddzFHpLtwlcrMW3Do8o+lWldPnXnlDhW0neqUar2KIVFuqC+8AIxgKlNFOv7o30qSOb6OYvWTRbtMr3ekfhOtPDlCwOBtqPFGBQfVMR1nEF8w1seldo+H1+6livyIVI/p8X3C6GBliQSe0A26K9fBLv2MeuCwnbHO4ms59YYdsgtm5MEgL/GWTMfbjF9plEgu7BwP6pBnAkhh9S7qLbTchloPqZQ4C7To9FT0LqufTRtl5BSM5nq6gaw2EKCcdTzdKPsiGfzelpiHnM/Eu/zMAzr1ZQIDAQABo1MwUTAdBgNVHQ4EFgQU2wmajjTIsDLARNlU0bmJu+kWln0wHwYDVR0jBBgwFoAU2wmajjTIsDLARNlU0bmJu+kWln0wDwYDVR0TAQH/BAUwAwEB/zANBgkqhkiG9w0BAQsFAAOCAQEAVArKzzjRj5mNmJiTYnAp4UADI9kiyKToB3lYnydlDWkxs/Sv12BB6HLxmEH1cWD4rUjsN1s+5xTDMxMmu9bOaZlI85Gy8v2BeatAATJb3kvnigOE31WxonHpgUONnnzdg0d1Yi/B1YCyFTvEMGw0qKXifShPwWm0IR/+bLKcdftCfL1YadhX1ByeAm/zzv/sSghIh9+1WGpeMTo7goP+kZNSZjzaCYVcBqLvY+L1XuGCzgWGWi8i6o/wbv/OMdTmO9nTbtjDrahJb17772wK5+n3jj52LGtYm9K4ISwdsD/dtSSRlMyc7maIlrOlII6cIiHlpjeYGcqZiCn5vJBeEA==";

    @Test
    public void bacaanSertifikatGagalTidakDimemoisasi() throws Exception {
        byte[] der = java.util.Base64.getDecoder().decode(SERT_UJI_B64);
        File dir = Files.createTempDirectory("tls838").toFile();
        File f = new File(dir, "cert.pem");
        long mtime = 1_700_000_000_000L;
        byte[] sampah = new byte[der.length];
        Files.write(f.toPath(), sampah);
        assertTrue(f.setLastModified(mtime));
        assertEquals(-1, TlsCert.sisaMs(f));
        Files.write(f.toPath(), der);
        assertTrue(f.setLastModified(mtime));
        assertEquals(f.length(), der.length);
        // Stat berkas identik dengan bacaan gagal: tanpa perbaikan, memo
        // gagal membuat sisa tetap -1; sesudah perbaikan berkas dibaca
        // ulang dan sisa positif.
        assertTrue(TlsCert.sisaMs(f) > 0);
    }

    @Test
    public void namaFileCaDanLeafSesuaiSkema() {
        assertEquals("ca.pem", TlsCert.CA_CERT_FILE);
        assertEquals("ca-key.pem", TlsCert.CA_KEY_FILE);
        assertEquals("cert.pem", TlsCert.LEAF_CERT_FILE);
        assertEquals("key.pem", TlsCert.LEAF_KEY_FILE);
    }

    @Test
    public void panjangDerBesarPakaiAwalanBenar() throws Exception {
        java.lang.reflect.Method m = TlsCert.class.getDeclaredMethod(
                "len", int.class, java.io.OutputStream.class);
        m.setAccessible(true);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        m.invoke(null, 0x10000, o);
        byte[] b = o.toByteArray();
        assertEquals(4, b.length);
        assertEquals((byte) 0x83, b[0]);
        o.reset();
        m.invoke(null, 0x1000000, o);
        b = o.toByteArray();
        assertEquals(5, b.length);
        assertEquals((byte) 0x84, b[0]);
    }

    @Test
    public void ipv4ValidDiuraiBenar() {
        assertArrayEquals(new byte[]{(byte) 192, (byte) 168, 1, 10},
                TlsCert.ipv4("192.168.1.10"));
        assertArrayEquals(new byte[]{127, 0, 0, 1}, TlsCert.ipv4("127.0.0.1"));
        assertArrayEquals(new byte[]{10, 0, 0, 2}, TlsCert.ipv4("10.0.0.2"));
    }

    @Test
    public void ipv4TakValidHasilNull() {
        assertNull(TlsCert.ipv4(null));
        assertNull(TlsCert.ipv4(""));
        assertNull(TlsCert.ipv4("abc"));
        assertNull(TlsCert.ipv4("1.2.3"));
        assertNull(TlsCert.ipv4("1.2.3.4.5"));
        assertNull(TlsCert.ipv4("256.1.1.1"));
        assertNull(TlsCert.ipv4("192.168.1.x"));
        assertNull(TlsCert.ipv4("1.2.3.4."));
        assertNull(TlsCert.ipv4(".1.2.3"));
        assertNull(TlsCert.ipv4("1..3.4"));
        assertNull(TlsCert.ipv4("+1.2.3.4"));
        assertNull(TlsCert.ipv4(" 1.2.3.4. "));
        assertNull(TlsCert.ipv4("::1"));
    }

    @Test
    public void ipv6ValidDiuraiBenar() {
        assertEquals(16, TlsCert.ipv6("::1").length);
        assertEquals(16, TlsCert.ipv6("fe80::1").length);
        assertEquals(16, TlsCert.ipv6("2001:db8:0:0:0:0:2:1").length);
        assertEquals(16, TlsCert.ipv6("[fe80::1]").length);
    }

    @Test
    public void ipv6TakValidHasilNull() {
        assertNull(TlsCert.ipv6(null));
        assertNull(TlsCert.ipv6(""));
        assertNull(TlsCert.ipv6("192.168.1.1"));
        assertNull(TlsCert.ipv6("bukan-ip"));
        assertNull(TlsCert.ipv6("1::2::3"));
        assertNull(TlsCert.ipv6("gggg::1"));
        assertNull(TlsCert.ipv6("::+ff"));
        assertNull(TlsCert.ipv6("2001:db8::-1"));
        assertTrue(TlsCert.grupHeksaValid("ab12"));
        assertFalse(TlsCert.grupHeksaValid("+ab"));
        assertFalse(TlsCert.grupHeksaValid("abcde"));
    }

    @Test
    public void ipv6EmbeddedIpv4DiuraiBenar() {
        byte[] b = TlsCert.ipv6("::ffff:192.168.1.1");
        assertEquals(16, b.length);
        assertEquals((byte) 0xFF, b[10]);
        assertEquals((byte) 0xFF, b[11]);
        assertEquals((byte) 192, b[12]);
        assertEquals((byte) 168, b[13]);
        assertEquals((byte) 1, b[14]);
        assertEquals((byte) 1, b[15]);
    }

    @Test
    public void versiLamaDitolakVersiBaruDiterima() throws Exception {
        File dir = Files.createTempDirectory("tlscert").toFile();
        assertFalse(TlsCert.certVersionOk(dir));
        Files.write(new File(dir, "version.txt").toPath(), "4\n".getBytes(StandardCharsets.US_ASCII));
        assertFalse(TlsCert.certVersionOk(dir));
        Files.write(new File(dir, "version.txt").toPath(), "6\n".getBytes(StandardCharsets.US_ASCII));
        assertTrue(TlsCert.certVersionOk(dir));
        Files.write(new File(dir, "version.txt").toPath(), "rusak".getBytes(StandardCharsets.US_ASCII));
        assertFalse(TlsCert.certVersionOk(dir));
    }

    @Test
    public void konstantaBatasSertifikatDijepitLiteral() {
        assertEquals(34_300_800_000L, TlsCert.LEAF_MAX_MS);
        assertEquals(2_592_000_000L, TlsCert.BATAS_REGEN_MS);
    }

    @Test
    public void leafTerlaluLamaBatas397Hari() {
        assertFalse(TlsCert.leafTerlaluLama(TlsCert.LEAF_MAX_MS));
        assertTrue(TlsCert.leafTerlaluLama(TlsCert.LEAF_MAX_MS + 1));
    }

    @Test
    public void leafCukupTerimaSisaPanjangTolakJamMundur() {
        assertTrue(TlsCert.leafCukup(TlsCert.BATAS_REGEN_MS + 1));

        assertFalse(TlsCert.leafCukup(-2));
        assertFalse(TlsCert.leafCukup(TlsCert.BATAS_REGEN_MS));
        assertFalse(TlsCert.leafCukup(0));
        assertFalse(TlsCert.leafCukup(-1));
    }

    @Test
    public void caSisaCukupTolakJamMundurAgarRegen() {
        assertTrue(TlsCert.caSisaCukup(TlsCert.BATAS_REGEN_MS + 1));
        assertFalse(TlsCert.caSisaCukup(-2));
        assertFalse(TlsCert.caSisaCukup(TlsCert.BATAS_REGEN_MS));
        assertFalse(TlsCert.caSisaCukup(0));
        assertFalse(TlsCert.caSisaCukup(-1));
    }

    @Test
    public void caLayakDipakaiPertahankanCaSaatJamMundur() {

        assertTrue(TlsCert.caLayakDipakai(-2));
        assertTrue(TlsCert.caLayakDipakai(TlsCert.BATAS_REGEN_MS + 1));
        assertFalse(TlsCert.caLayakDipakai(TlsCert.BATAS_REGEN_MS));
        assertFalse(TlsCert.caLayakDipakai(0));
        assertFalse(TlsCert.caLayakDipakai(-1));
    }

    @Test
    public void kunciCocokCertBandingkanModulusRsa() throws Exception {
        java.security.KeyPairGenerator g =
                java.security.KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        java.security.KeyPair a = g.generateKeyPair();
        java.security.KeyPair b = g.generateKeyPair();
        assertTrue(TlsCert.kunciCocokCert(a.getPublic(), a.getPrivate()));

        assertFalse(TlsCert.kunciCocokCert(a.getPublic(), b.getPrivate()));
        assertFalse(TlsCert.kunciCocokCert(null, a.getPrivate()));
        assertFalse(TlsCert.kunciCocokCert(a.getPublic(), null));
        // Audit 3760: pasangan EC sehat cocok, silang keluarga tidak,
        // dan kunci privat EC terbaca dari PEM PKCS#8.
        java.security.KeyPairGenerator ge =
                java.security.KeyPairGenerator.getInstance("EC");
        ge.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        java.security.KeyPair ec = ge.generateKeyPair();
        java.security.KeyPair ecLain = ge.generateKeyPair();
        assertTrue(TlsCert.kunciCocokCert(ec.getPublic(), ec.getPrivate()));
        assertFalse(TlsCert.kunciCocokCert(ec.getPublic(), ecLain.getPrivate()));
        assertFalse(TlsCert.kunciCocokCert(a.getPublic(), ec.getPrivate()));
        assertEquals("SHA256withECDSA",
                TlsCert.algoritmaTandaUntuk(ec.getPrivate()));
        assertEquals(12, TlsCert.algorithmIdUntuk(ec.getPrivate()).length);
        assertEquals(15, TlsCert.algorithmIdUntuk(a.getPrivate()).length);
        File pemEc = File.createTempFile("tlsec", ".pem");
        String b64 = java.util.Base64.getMimeEncoder()
                .encodeToString(ec.getPrivate().getEncoded());
        Files.write(pemEc.toPath(), ("-----BEGIN " + "PRIVATE KEY-----\n"
                + b64 + "\n-----END " + "PRIVATE KEY-----\n")
                .getBytes(StandardCharsets.US_ASCII));
        java.security.PrivateKey terbaca = TlsCert.bacaPrivateKey(pemEc);
        assertTrue(terbaca != null
                && TlsCert.kunciCocokCert(ec.getPublic(), terbaca));
        pemEc.delete();
    }

    @Test
    public void siapPakaiTanpaTulisTolakFolderKosongAtauRusak() throws Exception {
        File dir = Files.createTempDirectory("tlssiap").toFile();

        assertFalse(TlsCert.siapPakaiTanpaTulis(dir));
        assertFalse(TlsCert.siapPakaiTanpaTulis(null));
        Files.write(new File(dir, "version.txt").toPath(),
                "5\n".getBytes(StandardCharsets.US_ASCII));
        for (String nama : new String[]{"ca.pem", "ca-key.pem", "cert.pem", "key.pem"}) {
            Files.write(new File(dir, nama).toPath(),
                    "bukan-pem".getBytes(StandardCharsets.US_ASCII));
        }

        assertFalse(TlsCert.siapPakaiTanpaTulis(dir));
    }

    @Test
    public void pasanganCertKeyDanRantaiGagalTertutup() throws Exception {
        File dir = Files.createTempDirectory("tlspair").toFile();
        File cert = new File(dir, "cert.pem");
        File key = new File(dir, "key.pem");
        File ca = new File(dir, "ca.pem");

        assertFalse(TlsCert.pasanganCertKeyCocok(cert, key));
        assertFalse(TlsCert.ditandatanganiCa(cert, ca));

        Files.write(cert.toPath(), "bukan-sertifikat".getBytes(StandardCharsets.US_ASCII));
        Files.write(key.toPath(), "bukan-kunci".getBytes(StandardCharsets.US_ASCII));
        Files.write(ca.toPath(), "bukan-ca".getBytes(StandardCharsets.US_ASCII));
        assertFalse(TlsCert.pasanganCertKeyCocok(cert, key));
        assertFalse(TlsCert.ditandatanganiCa(cert, ca));
    }

    @Test
    public void caHilangAtauRusakDianggapTakOk() throws Exception {
        File dir = Files.createTempDirectory("tlsca").toFile();
        Files.write(new File(dir, "version.txt").toPath(), "5\n".getBytes(StandardCharsets.US_ASCII));
        File ca = new File(dir, "ca.pem");
        File key = new File(dir, "ca-key.pem");
        assertFalse(TlsCert.caOk(ca, key, dir));
        Files.write(ca.toPath(), "bukan-sertifikat".getBytes(StandardCharsets.US_ASCII));
        Files.write(key.toPath(), "bukan-kunci".getBytes(StandardCharsets.US_ASCII));
        assertFalse(TlsCert.caOk(ca, key, dir));
    }

    @Test
    public void daysLeftBedakanBelumValidDanRusak() throws Exception {
        File hilang = new File(System.getProperty("java.io.tmpdir"),
                "tak-ada-" + System.nanoTime() + ".pem");
        assertEquals(-1, TlsCert.daysLeft(hilang));
        File sampah = File.createTempFile("sampah", ".pem");
        Files.write(sampah.toPath(), "bukan-sertifikat".getBytes(StandardCharsets.US_ASCII));
        assertEquals(-1, TlsCert.sisaMs(hilang));
        assertEquals(-1, TlsCert.sisaMs(sampah));
        assertEquals(-1, TlsCert.daysLeft(sampah));
        sampah.delete();
    }

    @Test
    public void elapsedAman_nolDiJvmAgarMemoTakKedaluwarsa() {
        assertEquals(0, TlsCert.elapsedAman());
    }

    @Test
    public void sisaDariMemo_cerminkanCheckValidity() {
        long kini = System.currentTimeMillis();
        assertEquals(-1, TlsCert.sisaDariMemo(null));
        assertEquals(-1, TlsCert.sisaDariMemo(new long[]{Long.MIN_VALUE, Long.MIN_VALUE}));
        assertEquals(-2, TlsCert.sisaDariMemo(new long[]{kini + 60_000, kini + 3_600_000}));
        assertEquals(0, TlsCert.sisaDariMemo(new long[]{kini - 3_600_000, kini - 1_000}));
        long sisa = TlsCert.sisaDariMemo(new long[]{kini - 1_000, kini + 3_600_000});
        assertTrue(sisa > 0 && sisa <= 3_600_000);
    }

    // Audit 1383: cabang penolakan tokenAman (char terlarang dan
    // panjang >64) diuji lewat namaBackupCa. Nilai harapan diporting
    // 1:1 dari tokenAman + amanTs (trim, lalu tepat [a-zA-Z0-9_-]{1,64}).
    @Test
    public void namaBackupCa_menolakTimestampKotor() {
        assertEquals("ca-cadangan-2026-11-02_101500.pem",
                TlsCert.namaBackupCa("2026-11-02_101500"));
        assertEquals("ca-cadangan-tanpa-waktu.pem",
                TlsCert.namaBackupCa("2026/11/02"));
        assertEquals("ca-cadangan-tanpa-waktu.pem",
                TlsCert.namaBackupCa("waktu jahat"));
        assertEquals("ca-cadangan-tanpa-waktu.pem",
                TlsCert.namaBackupCa("titik.dua"));
        assertEquals("ca-cadangan-tanpa-waktu.pem",
                TlsCert.namaBackupCa("a".repeat(65)));
        assertEquals("ca-cadangan-" + "a".repeat(64) + ".pem",
                TlsCert.namaBackupCa("a".repeat(64)));
        assertEquals("ca-cadangan-spasi.pem", TlsCert.namaBackupCa(" spasi "));
    }

    @Test
    public void namaBackupCa_pakaiTimestamp() {
        assertEquals("ca-cadangan-20260929-120000.pem", TlsCert.namaBackupCa("20260929-120000"));
        assertEquals("ca-cadangan-tanpa-waktu.pem", TlsCert.namaBackupCa(""));
        assertEquals("ca-cadangan-tanpa-waktu.pem", TlsCert.namaBackupCa(null));
    }

    @Test
    public void salinCaKeStorage_hanyaPublik() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsbak");
        File ca = new File(dir.toFile(), "ca.pem");
        Files.write(ca.toPath(), "ISI-CA".getBytes(StandardCharsets.UTF_8));
        File tujuan = TlsCert.salinCaKeStorage(ca, new File(dir.toFile(), "out"), "20260929-120000");
        assertTrue(tujuan.isFile());
        assertEquals("ca-cadangan-20260929-120000.pem", tujuan.getName());
        assertEquals("ISI-CA", new String(Files.readAllBytes(tujuan.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void salinCaKeStorage_tujuanDidudukiFolderPakaiJalurGeser() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsbak2");
        File ca = new File(dir.toFile(), "ca.pem");
        Files.write(ca.toPath(), "ISI-CA-BARU".getBytes(StandardCharsets.UTF_8));
        File out = new File(dir.toFile(), "out");
        File penghalang = new File(out, "ca-cadangan-20260929-120000.pem");
        assertTrue(penghalang.mkdirs());
        Files.write(new File(penghalang, "isi-lama.txt").toPath(),
                "LAMA".getBytes(StandardCharsets.UTF_8));
        File tujuan = TlsCert.salinCaKeStorage(ca, out, "20260929-120000");
        assertTrue(tujuan.isFile());
        assertEquals("ISI-CA-BARU", new String(Files.readAllBytes(tujuan.toPath()),
                StandardCharsets.UTF_8));
        boolean adaGeseran = false;
        String[] isi = out.list();
        assertTrue(isi != null);
        for (String nama : isi) {
            if (nama.startsWith("ca-cadangan-20260929-120000.pem.lama-")) {
                adaGeseran = true;
            }
        }
        assertTrue(adaGeseran);
    }

    @Test
    public void tukarPasanganAtomik_pasangBaruBersihCadangan() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlstukar");
        File d = dir.toFile();
        Files.write(new File(d, "cert.pem").toPath(), "LAMA-C".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "key.pem").toPath(), "LAMA-K".getBytes(StandardCharsets.UTF_8));
        File cb = new File(d, "cert.pem.baru");
        File kb = new File(d, "key.pem.baru");
        Files.write(cb.toPath(), "BARU-C".getBytes(StandardCharsets.UTF_8));
        Files.write(kb.toPath(), "BARU-K".getBytes(StandardCharsets.UTF_8));
        assertTrue(TlsCert.tukarPasanganAtomik(d, "cert.pem", "key.pem", cb, kb));
        assertEquals("BARU-C", new String(Files.readAllBytes(new File(d, "cert.pem").toPath()), StandardCharsets.UTF_8));
        assertEquals("BARU-K", new String(Files.readAllBytes(new File(d, "key.pem").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "cert.pem.cad").exists());
        assertFalse(new File(d, "key.pem.cad").exists());
        assertFalse(TlsCert.tukarPasanganAtomik(null, "cert.pem", "key.pem", cb, kb));
        assertFalse(TlsCert.tukarPasanganAtomik(d, "cert.pem", "key.pem", null, kb));
    }

    @Test
    public void ensureGagalTulisVersiAudit3401_dicatatDanCaTetapTertukar() throws Exception {
        // Audit 3401: ensure() yang gagal di writeVersion (disk
        // penuh) dulu return null diam-diam; kini penyebabnya
        // tercatat di log dan CA yang sudah tertukar tetap
        // tertukar (bukan dibatalkan). Jalur gagal direproduksi
        // dengan memblokir version.txt.baru sebagai direktori
        // tak-kosong: delete() gagal dan FileOutputStream menolak
        // direktori - sama seperti disk penuh/read-only.
        File dir = Files.createTempDirectory("tls3401").toFile();
        // Audit 3401: ensure pertama membangun CA + leaf yang sah.
        assertEquals(dir, TlsCert.ensure(dir,
                java.util.Collections.emptyList(), false));
        assertTrue(new File(dir, "version.txt").isFile());
        // Audit 3401: hapus version.txt agar CA diregenerasi, lalu
        // blokir version.txt.baru.
        assertTrue(new File(dir, "version.txt").delete());
        File baru = new File(dir, "version.txt.baru");
        assertTrue(baru.mkdir());
        Files.write(new File(baru, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dir,
                java.util.Collections.emptyList(), false));
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        // Audit 3401: penyebab tercatat, bukan diam.
        assertTrue(logBaru.contains("[tls] ensure gagal"));
        // Audit 3401: catatan CA DIGANTI sudah tercatat sebelum
        // writeVersion melempar.
        assertTrue(logBaru.contains("CA DIGANTI"));
        // Audit 3401: tukar CA sudah terjadi sebelum kegagalan.
        assertTrue(new File(dir, "ca.pem").isFile());
        assertTrue(new File(dir, "ca-key.pem").isFile());
        // Audit 3401: version.txt tetap tak tertulis.
        assertFalse(new File(dir, "version.txt").isFile());
    }

    @Test
    public void ensureLimaJalurReturnNullDicatatAudit3426() throws Exception {
        // Audit 3426 + Audit 3436: residu #3401 - kelima jalur
        // return null ensure() dulu diam (hanya jalur exception
        // yang terkunci tes :391); Start gagal tanpa jejak penyebab
        // di log aplikasi. Tiap jalur kini mencatat "[tls] ensure
        // gagal: ..." sebelum return null.
        // Audit 3426: (1) mkdirs - induk berupa berkas biasa.
        File berkasBiasa = File.createTempFile("tls3426", ".bin");
        Files.write(berkasBiasa.toPath(),
                "x".getBytes(StandardCharsets.UTF_8));
        File dirMati = new File(berkasBiasa, "tls");
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dirMati,
                java.util.Collections.emptyList(), false));
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains(
                "[tls] ensure gagal: folder TLS tak bisa dibuat"));
        // Audit 3426: (2) buatCa - ca.pem.baru diblokir sebagai
        // Audit 3426: direktori tak-kosong: delete() gagal dan
        // Audit 3426: FileOutputStream menolak direktori (pola
        // Audit 3426: yang sama dipakai :391 untuk version.txt).
        File dirCa = Files.createTempDirectory("tls3426ca").toFile();
        File baruCa = new File(dirCa, "ca.pem.baru");
        assertTrue(baruCa.mkdir());
        Files.write(new File(baruCa, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dirCa,
                java.util.Collections.emptyList(), false));
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains("[tls] ensure gagal: buat CA gagal"));
        // Audit 3426: (3) tukar pasangan CA - ca.pem.cad diblokir
        // Audit 3426: sebagai direktori tak-kosong (renameTo live
        // Audit 3426: -> .cad gagal karena target tak-kosong) dan
        // Audit 3426: ca-key.pem dihapus supaya CA diregenerasi.
        // Audit 3426: ca.pem SENGAJA dipertahankan - bila live
        // Audit 3426: hilang, pulihkanTukarTersisa merestorasi
        // Audit 3426: .cad jadi live dan swap malah sukses.
        File dirTukarCa = Files.createTempDirectory("tls3426tca").toFile();
        assertEquals(dirTukarCa, TlsCert.ensure(dirTukarCa,
                java.util.Collections.emptyList(), false));
        assertTrue(new File(dirTukarCa, "ca-key.pem").delete());
        File cadCa = new File(dirTukarCa, "ca.pem.cad");
        assertTrue(cadCa.mkdir());
        Files.write(new File(cadCa, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        File cadKunci = new File(dirTukarCa, "ca-key.pem.cad");
        assertTrue(cadKunci.mkdir());
        Files.write(new File(cadKunci, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dirTukarCa,
                java.util.Collections.emptyList(), false));
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains(
                "[tls] ensure gagal: tukar pasangan CA gagal"));
        // Audit 3426: (4) buatLeaf - cert.pem.baru diblokir sebagai
        // Audit 3426: direktori tak-kosong, leaf dipaksa regenerasi.
        File dirLeaf = Files.createTempDirectory("tls3426leaf").toFile();
        assertEquals(dirLeaf, TlsCert.ensure(dirLeaf,
                java.util.Collections.emptyList(), false));
        File baruLeaf = new File(dirLeaf, "cert.pem.baru");
        assertTrue(baruLeaf.mkdir());
        Files.write(new File(baruLeaf, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dirLeaf,
                java.util.Collections.emptyList(), true));
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains("[tls] ensure gagal: buat leaf gagal"));
        // Audit 3426: (5) tukar pasangan leaf - cert.pem.cad
        // Audit 3426: diblokir sebagai direktori tak-kosong.
        File dirTukarLeaf = Files.createTempDirectory("tls3426tleaf").toFile();
        assertEquals(dirTukarLeaf, TlsCert.ensure(dirTukarLeaf,
                java.util.Collections.emptyList(), false));
        File cadLeaf = new File(dirTukarLeaf, "cert.pem.cad");
        assertTrue(cadLeaf.mkdir());
        Files.write(new File(cadLeaf, "isi").toPath(),
                "x".getBytes(StandardCharsets.US_ASCII));
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertNull(TlsCert.ensure(dirTukarLeaf,
                java.util.Collections.emptyList(), true));
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains(
                "[tls] ensure gagal: tukar pasangan leaf gagal"));
        berkasBiasa.delete();
    }

    @Test
    public void pulihkanTukarTersisa_kembalikanPasanganCadSaatResmiHilang() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulih");
        File d = dir.toFile();
        Files.write(new File(d, "cert.pem.cad").toPath(), "CAD-C".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "key.pem.cad").toPath(), "CAD-K".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertEquals("CAD-C", new String(Files.readAllBytes(new File(d, "cert.pem").toPath()), StandardCharsets.UTF_8));
        assertEquals("CAD-K", new String(Files.readAllBytes(new File(d, "key.pem").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "cert.pem.cad").exists());
        assertFalse(new File(d, "key.pem.cad").exists());
    }

    @Test
    public void pulihkanTukarTersisa_cadTakCocokTidakMenimpaResmi() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulih3");
        File d = dir.toFile();
        Files.write(new File(d, "cert.pem").toPath(), "RESMI-C".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "key.pem").toPath(), "RESMI-K".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "cert.pem.cad").toPath(), "CAD-C".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "key.pem.cad").toPath(), "CAD-K".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertEquals("RESMI-C", new String(Files.readAllBytes(new File(d, "cert.pem").toPath()), StandardCharsets.UTF_8));
        assertEquals("RESMI-K", new String(Files.readAllBytes(new File(d, "key.pem").toPath()), StandardCharsets.UTF_8));
        assertEquals("CAD-C", new String(Files.readAllBytes(new File(d, "cert.pem.cad").toPath()), StandardCharsets.UTF_8));
        assertEquals("CAD-K", new String(Files.readAllBytes(new File(d, "key.pem.cad").toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void pulihkanVersiTersisa_kembalikanSaatVersionHilang() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt.lama-abc123").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        assertTrue(new File(d, "version.txt").isFile());
        assertEquals("6\n", new String(Files.readAllBytes(new File(d, "version.txt").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "version.txt.lama-abc123").exists());
        assertTrue(TlsCert.certVersionOk(d));
    }

    @Test
    public void pulihkanVersiTersisa_hapusCadanganSaatVersionUtuh() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi2");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "version.txt.lama-def456").toPath(), "5\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        assertEquals("6\n", new String(Files.readAllBytes(new File(d, "version.txt").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "version.txt.lama-def456").exists());
    }

    @Test
    public void pulihkanVersiTersisa_pilihVersiTertinggi() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi4");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt.lama-aaa").toPath(), "5\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "version.txt.lama-bbb").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        assertEquals("6\n", new String(Files.readAllBytes(new File(d, "version.txt").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "version.txt.lama-aaa").exists());
        assertFalse(new File(d, "version.txt.lama-bbb").exists());
        assertTrue(TlsCert.certVersionOk(d));
    }

    @Test
    public void pulihkanVersiTersisa_pakaiBaruUtuh() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi5");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt.lama-aaa").toPath(), "5\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "version.txt.baru").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        assertEquals("6\n", new String(Files.readAllBytes(new File(d, "version.txt").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "version.txt.lama-aaa").exists());
        assertFalse(new File(d, "version.txt.baru").exists());
        assertTrue(TlsCert.certVersionOk(d));
    }

    @Test
    public void pulihkanVersiTersisa_baruRusakJatuhKeCadangan() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi6");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt.baru").toPath(), "rusak".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "version.txt.lama-aaa").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        assertEquals("6\n", new String(Files.readAllBytes(new File(d, "version.txt").toPath()), StandardCharsets.UTF_8));
        assertTrue(TlsCert.certVersionOk(d));
    }

    @Test
    public void bacaVersiBerkas_uraiIsiDanTolakRusak() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi7");
        File d = dir.toFile();
        File ok = new File(d, "v1");
        Files.write(ok.toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(6, TlsCert.bacaVersiBerkas(ok));
        File rusak = new File(d, "v2");
        Files.write(rusak.toPath(), "rusak".getBytes(StandardCharsets.UTF_8));
        assertEquals(-1, TlsCert.bacaVersiBerkas(rusak));
        assertEquals(-1, TlsCert.bacaVersiBerkas(new File(d, "tiada")));
    }

    @Test
    public void sisaSalinanTerpotong_hanyaAwalanPersisLebihPendek() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tls2821");
        File d = dir.toFile();
        File asal = new File(d, "asal");
        Files.write(asal.toPath(), "ABCDEFGH".getBytes(StandardCharsets.UTF_8));
        File potong = new File(d, "potong");
        Files.write(potong.toPath(), "ABC".getBytes(StandardCharsets.UTF_8));
        assertTrue(TlsCert.sisaSalinanTerpotong(asal, potong));
        File kosong = new File(d, "kosong");
        Files.write(kosong.toPath(), new byte[0]);
        assertTrue(TlsCert.sisaSalinanTerpotong(asal, kosong));
        File beda = new File(d, "beda");
        Files.write(beda.toPath(), "ABCX".getBytes(StandardCharsets.UTF_8));
        assertFalse(TlsCert.sisaSalinanTerpotong(asal, beda));
        File panjang = new File(d, "panjang");
        Files.write(panjang.toPath(), "ABCDEFGHIJ".getBytes(StandardCharsets.UTF_8));
        assertFalse(TlsCert.sisaSalinanTerpotong(asal, panjang));
        File sama = new File(d, "sama");
        Files.write(sama.toPath(), "ABCDEFGH".getBytes(StandardCharsets.UTF_8));
        assertFalse(TlsCert.sisaSalinanTerpotong(asal, sama));
        assertFalse(TlsCert.sisaSalinanTerpotong(asal, new File(d, "tiada")));
    }

    static class AliranMenetes
            extends java.io.FilterInputStream {
        private final int maksPerBaca;

        AliranMenetes(java.io.InputStream in, int maksPerBaca) {
            super(in);
            this.maksPerBaca = maksPerBaca;
        }

        @Override
        public int read(byte[] b, int off, int len) throws java.io.IOException {
            return super.read(b, off, Math.min(len, maksPerBaca));
        }
    }

    @Test
    public void awalanSamaPersis_bacaPendekAsimetris() throws Exception {
        byte[] isi = new byte[20_000];
        for (int i = 0; i < isi.length; i++) {
            isi[i] = (byte) (i % 251);
        }
        byte[] awalan = java.util.Arrays.copyOf(isi, 12_345);
        assertTrue(TlsCert.awalanSamaPersis(
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(isi), 8191),
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(awalan), 3),
                awalan.length));
        assertTrue(TlsCert.awalanSamaPersis(
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(isi), 1),
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(awalan), 8192),
                awalan.length));
        byte[] rusak = awalan.clone();
        rusak[rusak.length - 1] ^= 0x5A;
        assertFalse(TlsCert.awalanSamaPersis(
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(isi), 8191),
                new AliranMenetes(
                        new java.io.ByteArrayInputStream(rusak), 3),
                rusak.length));
        assertFalse(TlsCert.awalanSamaPersis(
                new java.io.ByteArrayInputStream(isi),
                new java.io.ByteArrayInputStream(awalan),
                awalan.length + 1L));
    }

    @Test
    public void pulihkanVersiTersisa_tanpaCadanganAman() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsversi3");
        File d = dir.toFile();
        Files.write(new File(d, "version.txt").toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanVersiTersisa(d);
        TlsCert.pulihkanVersiTersisa(null);
        assertTrue(new File(d, "version.txt").isFile());
        assertTrue(TlsCert.certVersionOk(d));
    }

    @Test
    public void buatCa_sertifikatMembawaSkidYangBenar() throws Exception {
        // Audit 2779: CA baru membawa SKID = SHA-1 bit kunci
        // publiknya, dan helper menolak masukan rusak dengan null.
        java.nio.file.Path dir = Files.createTempDirectory("tlsskid");
        File d = dir.toFile();
        File certF = new File(d, "cert.pem");
        assertTrue(TlsCert.buatCa(certF, new File(d, "key.pem")));
        java.security.cert.X509Certificate cert;
        try (java.io.FileInputStream in = new java.io.FileInputStream(certF)) {
            cert = (java.security.cert.X509Certificate) java.security.cert
                    .CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        byte[] ext = cert.getExtensionValue("2.5.29.14");
        assertTrue(ext != null && ext.length == 24);
        byte[] skidTersimpan = java.util.Arrays.copyOfRange(ext, 4, 24);
        assertTrue(java.util.Arrays.equals(
                skidTersimpan, TlsCert.skidDariKunci(cert.getPublicKey())));
        assertTrue(TlsCert.bitsKunciPublik(new byte[]{1, 2, 3}) == null);
        assertTrue(TlsCert.skidDariKunci(null) == null);
    }

    @Test
    public void pasanganCertKeyCocok_stabilUntukPasanganSilang() throws Exception {
        // Audit 1468: hasil tak cocok kini ikut dimemoisasi —
        // putusan untuk berkas yang sama harus stabil antar
        // panggilan berurutan, untuk pasangan silang maupun asli.
        java.nio.file.Path dir = Files.createTempDirectory("tlspasangan");
        File d = dir.toFile();
        assertTrue(TlsCert.buatCa(new File(d, "certA.pem"), new File(d, "keyA.pem")));
        assertTrue(TlsCert.buatCa(new File(d, "certB.pem"), new File(d, "keyB.pem")));
        assertFalse(TlsCert.pasanganCertKeyCocok(
                new File(d, "certA.pem"), new File(d, "keyB.pem")));
        assertFalse(TlsCert.pasanganCertKeyCocok(
                new File(d, "certA.pem"), new File(d, "keyB.pem")));
        assertTrue(TlsCert.pasanganCertKeyCocok(
                new File(d, "certA.pem"), new File(d, "keyA.pem")));
        assertTrue(TlsCert.pasanganCertKeyCocok(
                new File(d, "certA.pem"), new File(d, "keyA.pem")));
    }

    @Test
    public void pulihkanTukarTersisa_pasangPasanganBaruAsli() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulihbaru");
        File d = dir.toFile();
        assertTrue(TlsCert.buatCa(new File(d, "cert.pem.baru"), new File(d, "key.pem.baru")));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertTrue(new File(d, "cert.pem").isFile());
        assertTrue(new File(d, "key.pem").isFile());
        assertTrue(TlsCert.pasanganCertKeyCocok(
                new File(d, "cert.pem"), new File(d, "key.pem")));
        assertFalse(new File(d, "cert.pem.baru").exists());
        assertFalse(new File(d, "key.pem.baru").exists());
    }

    @Test
    public void pulihkanTukarTersisa_pasangKunciBaruUntukSertifikatResmi() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulihkunci");
        File d = dir.toFile();
        assertTrue(TlsCert.buatCa(new File(d, "cert.pem"), new File(d, "key.pem.baru")));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertTrue(new File(d, "key.pem").isFile());
        assertTrue(TlsCert.pasanganCertKeyCocok(
                new File(d, "cert.pem"), new File(d, "key.pem")));
    }

    @Test
    public void pulihkanTukarTersisa_perbaikiPasanganTakCocokDariCadAsli() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulihcad");
        File d = dir.toFile();
        File tmp = new File(d, "tmp.pem");
        File tmpKey = new File(d, "tmp-key.pem");
        assertTrue(TlsCert.buatCa(new File(d, "cert.pem"), tmpKey));
        assertTrue(TlsCert.buatCa(tmp, new File(d, "key.pem")));
        assertTrue(TlsCert.buatCa(new File(d, "cert.pem.cad"), new File(d, "key.pem.cad")));
        String certCad = new String(Files.readAllBytes(
                new File(d, "cert.pem.cad").toPath()), StandardCharsets.UTF_8);
        assertFalse(TlsCert.pasanganCertKeyCocok(
                new File(d, "cert.pem"), new File(d, "key.pem")));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertTrue(TlsCert.pasanganCertKeyCocok(
                new File(d, "cert.pem"), new File(d, "key.pem")));
        assertEquals(certCad, new String(Files.readAllBytes(
                new File(d, "cert.pem").toPath()), StandardCharsets.UTF_8));
        assertFalse(new File(d, "cert.pem.cad").exists());
        assertFalse(new File(d, "cert.pem.rusak").exists());
        assertFalse(new File(d, "key.pem.rusak").exists());
    }

    @Test
    public void pulihkanTukarTersisa_kembalikanSertifikatSajaDanAmanNull() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlspulih2");
        File d = dir.toFile();
        Files.write(new File(d, "cert.pem.cad").toPath(), "CAD-C".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(d, "key.pem").toPath(), "KUNCI-LAMA".getBytes(StandardCharsets.UTF_8));
        TlsCert.pulihkanTukarTersisa(d, "cert.pem", "key.pem");
        assertEquals("CAD-C", new String(Files.readAllBytes(new File(d, "cert.pem").toPath()), StandardCharsets.UTF_8));
        assertEquals("KUNCI-LAMA", new String(Files.readAllBytes(new File(d, "key.pem").toPath()), StandardCharsets.UTF_8));
        TlsCert.pulihkanTukarTersisa(null, "cert.pem", "key.pem");
        TlsCert.pulihkanTukarTersisa(d, null, null);
    }

    @Test
    public void resetTls_hapusEnamFile() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsreset");
        for (String n : new String[]{"ca.pem", "ca-key.pem", "cert.pem", "key.pem", "ips.txt", "version.txt"}) {
            Files.write(new File(dir.toFile(), n).toPath(), "x".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(6, TlsCert.resetTls(dir.toFile()));
        assertEquals(0, TlsCert.resetTls(dir.toFile()));
        assertEquals(0, TlsCert.resetTls(new File(dir.toFile(), "tak-ada")));
    }

    @Test
    public void salinCadanganVersiYatim_salinSaatVersionHilang() throws Exception {
        java.nio.file.Path asal = Files.createTempDirectory("tlsyatim-asal");
        java.nio.file.Path tujuan = Files.createTempDirectory("tlsyatim-tujuan");
        Files.write(new File(asal.toFile(), "version.txt.lama-999").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.salinCadanganVersiYatim(asal.toFile(), tujuan.toFile());
        assertTrue(new File(tujuan.toFile(), "version.txt.lama-999").isFile());
        TlsCert.pulihkanVersiTersisa(tujuan.toFile());
        assertEquals("7\n", new String(Files.readAllBytes(new File(tujuan.toFile(), "version.txt").toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void salinCadanganVersiYatim_salinSaatTujuanSudahPunyaPasanganCa() throws Exception {
        // Audit 2776: keadaan migrasi terputus - folder tujuan
        // sudah punya pasangan CA tetapi belum version.txt;
        // cadangan yatim tetap harus terbawa.
        java.nio.file.Path asal = Files.createTempDirectory("tlsyatim-asal3");
        java.nio.file.Path tujuan = Files.createTempDirectory("tlsyatim-tujuan3");
        Files.write(new File(asal.toFile(), "version.txt.lama-555").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(tujuan.toFile(), "ca.pem").toPath(), "x".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(tujuan.toFile(), "ca-key.pem").toPath(), "x".getBytes(StandardCharsets.UTF_8));
        TlsCert.salinCadanganVersiYatim(asal.toFile(), tujuan.toFile());
        assertTrue(new File(tujuan.toFile(), "version.txt.lama-555").isFile());
    }

    @Test
    public void salinCadanganVersiYatim_pilihYangTerbaru() throws Exception {
        // Audit 2777: dua cadangan yatim - yang waktu
        // ubahnya paling baru yang disalin.
        java.nio.file.Path asal = Files.createTempDirectory("tlsyatim-asal4");
        java.nio.file.Path tujuan = Files.createTempDirectory("tlsyatim-tujuan4");
        File lamaF = new File(asal.toFile(), "version.txt.lama-111");
        File baruF = new File(asal.toFile(), "version.txt.lama-222");
        Files.write(lamaF.toPath(), "6\n".getBytes(StandardCharsets.UTF_8));
        Files.write(baruF.toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        lamaF.setLastModified(1000000000L);
        baruF.setLastModified(2000000000L);
        TlsCert.salinCadanganVersiYatim(asal.toFile(), tujuan.toFile());
        assertTrue(new File(tujuan.toFile(), "version.txt.lama-222").isFile());
        assertFalse(new File(tujuan.toFile(), "version.txt.lama-111").exists());
    }

    @Test
    public void salinCadanganVersiYatim_lewatiSaatVersionAda() throws Exception {
        java.nio.file.Path asal = Files.createTempDirectory("tlsyatim-asal2");
        java.nio.file.Path tujuan = Files.createTempDirectory("tlsyatim-tujuan2");
        Files.write(new File(asal.toFile(), "version.txt.lama-999").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(tujuan.toFile(), "version.txt").toPath(), "8\n".getBytes(StandardCharsets.UTF_8));
        TlsCert.salinCadanganVersiYatim(asal.toFile(), tujuan.toFile());
        assertFalse(new File(tujuan.toFile(), "version.txt.lama-999").exists());
        TlsCert.salinCadanganVersiYatim(null, null);
    }

    @Test
    public void resetTls_hapusCadanganVersiYatim() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsresetyatim");
        Files.write(new File(dir.toFile(), "version.txt").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir.toFile(), "version.txt.lama-12345").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir.toFile(), "version.txt.lama-67890").toPath(), "7\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(3, TlsCert.resetTls(dir.toFile()));
        assertFalse(new File(dir.toFile(), "version.txt.lama-12345").exists());
        TlsCert.pulihkanVersiTersisa(dir.toFile());
        assertFalse(new File(dir.toFile(), "version.txt").exists());
    }

    @Test
    public void resetTls_hapusVarianRusak() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("tlsresetrusak");
        for (String n : new String[]{"ca.pem.rusak", "ca-key.pem.rusak",
                "cert.pem.rusak", "key.pem.rusak"}) {
            Files.write(new File(dir.toFile(), n).toPath(),
                    "x".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(4, TlsCert.resetTls(dir.toFile()));
        assertEquals(0, TlsCert.resetTls(dir.toFile()));
    }

    @Test
    public void resetTls_hapusVarianBaruDanCad() throws Exception {
        // Audit 781: kunci 8 nama sisa yang belum terfixture — varian .baru
        // dan .cad dari keempat berkas kunci/sertifikat (.cad memuat cadangan
        // kunci privat, jadi kelengkapannya sama penting dengan .rusak).
        java.nio.file.Path dir = Files.createTempDirectory("tlsresetbarucad");
        for (String n : new String[]{"ca.pem.baru", "ca-key.pem.baru",
                "cert.pem.baru", "key.pem.baru", "ca.pem.cad", "ca-key.pem.cad",
                "cert.pem.cad", "key.pem.cad"}) {
            Files.write(new File(dir.toFile(), n).toPath(),
                    "x".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(8, TlsCert.resetTls(dir.toFile()));
        assertEquals(0, TlsCert.resetTls(dir.toFile()));
    }

    @Test
    public void resetTls_hapusSisaVersionBaru() throws Exception {

        File dir = Files.createTempDirectory("tlsresetbaru").toFile();
        File sisa = new File(dir, "version.txt.baru");
        Files.write(sisa.toPath(), "5\n".getBytes(StandardCharsets.US_ASCII));
        assertEquals(1, TlsCert.resetTls(dir));
        assertFalse(sisa.exists());
    }


    @Test
    public void namaBerkasKunci_hanyaNamaBerkey() {
        // Audit 1569: predikat pengetatan izin restore.
        assertTrue(TlsCert.namaBerkasKunci("tls/key.pem"));
        assertTrue(TlsCert.namaBerkasKunci("tls/ca-key.pem"));
        assertTrue(TlsCert.namaBerkasKunci("rsa_key.pem"));
        assertTrue(TlsCert.namaBerkasKunci("rsa_key.der"));
        assertFalse(TlsCert.namaBerkasKunci("tls/ca.pem"));
        assertFalse(TlsCert.namaBerkasKunci("tls/cert.pem"));
        assertFalse(TlsCert.namaBerkasKunci("attachments/9f2ab41c"));
        assertFalse(TlsCert.namaBerkasKunci(null));
    }

    @Test
    public void ketatkanIzinKunci_pemilikSaja() throws Exception {
        // Audit 1569: sesudah pengetatan tak ada bit grup/other.
        File dir = Files.createTempDirectory("tls1569").toFile();
        File f = new File(dir, "key.pem");
        Files.write(f.toPath(), new byte[]{1, 2, 3});
        // Audit 3572: folder temp sah yang bit izinnya
        // terbukti pemilik-saja kini lolos - dulu semua
        // jalur di luar /data ditolak sebagai storage
        // bersama sehingga buatCa/ensure gagal di temp.
        assertTrue(TlsCert.ketatkanIzinKunci(f));
        // Audit 3572: bit POSIX terbaca balik pemilik-saja
        // (jalurExpandInternal dinilai lewat klasifikasi
        // /mnt/expand pada tes jalur di bawah).
        assertEquals(Boolean.TRUE,
                TlsCert.izinPosixPemilikSaja(f));
        java.util.Set<java.nio.file.attribute.PosixFilePermission> izin =
                Files.getPosixFilePermissions(f.toPath());
        assertFalse(izin.contains(
                java.nio.file.attribute.PosixFilePermission.GROUP_READ));
        assertFalse(izin.contains(
                java.nio.file.attribute.PosixFilePermission.OTHERS_READ));
        assertTrue(izin.contains(
                java.nio.file.attribute.PosixFilePermission.OWNER_READ));
    }
    @Test
    public void jalurKunciStorageBersamaAudit3572() {
        // Audit 3572: internal aplikasi bukan storage bersama.
        assertFalse(TlsCert.jalurKunciStorageBersama(
                "/data/user/0/com.tasirin.vaultwardenhost/files/tls/key.pem"));
        // Audit 3572: storage bersama/FAT tak menjamin izin.
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/storage/emulated/0/vaultwarden/tls/key.pem"));
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/sdcard/vaultwarden/tls/key.pem"));
        // Audit 3572: bentuk kanonik storage bersama di
        // sebagian perangkat adalah /data/media - tetap
        // bersama walau berawalan /data/.
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/data/media/0/vaultwarden/tls/key.pem"));
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/mnt/media_rw/1234-5678/tls/key.pem"));
        assertTrue(TlsCert.jalurKunciStorageBersama(null));
        assertTrue(TlsCert.jalurKunciStorageBersama("/data"));
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "relatif/key.pem"));
        // Audit 3572: temp/internal sah bukan storage
        // bersama; bit izin aktualnya dinilai terpisah.
        assertFalse(TlsCert.jalurKunciStorageBersama(
                "/tmp/vwtest/tls/key.pem"));
        assertFalse(TlsCert.jalurKunciStorageBersama(
                "/mnt/expand/abc-123/user/0"
                        + "/com.tasirin.vaultwardenhost/files/key.pem"));
        // Audit 3683: jalurExpandInternal - media/0
        // volume adoptable adalah
        // storage bersama, bukan internal.
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/mnt/expand/abc-123/media/0/vaultwarden"
                        + "/tls/key.pem"));
        assertTrue(TlsCert.jalurKunciStorageBersama(
                "/mnt/expand/abc-123/media"));
        assertFalse(TlsCert.jalurKunciInternalDikenal(
                "/mnt/expand/abc-123/media/0/vaultwarden"
                        + "/tls/key.pem"));
        // Audit 3683: nama mirip media bukan media/.
        assertFalse(TlsCert.jalurKunciStorageBersama(
                "/mnt/expand/abc-123/media-lama/key.pem"));
        assertTrue(TlsCert.jalurKunciInternalDikenal(
                "/data/user/0/com.tasirin.vaultwardenhost"
                        + "/files/tls/key.pem"));
        assertFalse(TlsCert.jalurKunciInternalDikenal(
                "/data/media/0/vaultwarden/tls/key.pem"));
        assertFalse(TlsCert.jalurKunciInternalDikenal(
                "/tmp/vwtest/tls/key.pem"));
    }

    @Test
    public void penandaIpBolehDitulisAudit3494() {
        assertFalse(TlsCert.penandaIpBolehDitulis(-2));
        assertTrue(TlsCert.penandaIpBolehDitulis(-1));
        assertTrue(TlsCert.penandaIpBolehDitulis(0));
        assertTrue(TlsCert.penandaIpBolehDitulis(86_400_000L));
        assertFalse(TlsCert.caBelumValid(null));
    }
}
