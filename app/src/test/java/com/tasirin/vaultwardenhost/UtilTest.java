package com.tasirin.vaultwardenhost;

import static org.junit.Assert.*;
import org.junit.Test;
import org.json.JSONObject;
import java.io.File;

public class UtilTest {
    private static JSONObject jsonDariTeks(String teks) {
        try {
            return new JSONObject(teks);
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void miripNomorTelepon_kenaliFormatIndonesia() {
        // Audit 2831.
        org.junit.Assert.assertTrue(Util.miripNomorTelepon("628123456789"));
        org.junit.Assert.assertTrue(Util.miripNomorTelepon("+6281234567890"));
        org.junit.Assert.assertFalse(Util.miripNomorTelepon("123456789"));
        org.junit.Assert.assertFalse(Util.miripNomorTelepon("-1001234567890"));
        org.junit.Assert.assertFalse(Util.miripNomorTelepon("62812345"));
        org.junit.Assert.assertFalse(Util.miripNomorTelepon(null));
    }

    @Test
    public void hex12DuaBelasDigitNolDepan() {
        assertEquals("000000000000", Util.hex12(0L));
        assertEquals("00000000000f", Util.hex12(15L));
        assertEquals("ffffffffffff", Util.hex12(0xFFFFFFFFFFFFL));
        assertEquals(12, Util.hex12(System.nanoTime()).length());
    }

    @Test
    public void heksSamaDenganHex12UntukNol() {
        assertEquals("00", Util.heks(new byte[]{0}));
        assertEquals("0f10ff", Util.heks(new byte[]{15, 16, (byte) 255}));
        assertEquals("", Util.heks(null));
        assertEquals("", Util.heks(new byte[0]));
    }

    @Test
    public void numerik4PlusHanyaDigitMinEmpat() {
        // Audit 1116: validator murni jalur perintah bot ber-PIN.
        assertTrue(Util.numerik4Plus("1234"));
        assertTrue(Util.numerik4Plus("1234567890"));
        assertFalse(Util.numerik4Plus("123"));
        assertFalse(Util.numerik4Plus(""));
        assertFalse(Util.numerik4Plus(null));
        assertFalse(Util.numerik4Plus("12a4"));
        assertFalse(Util.numerik4Plus("12 4"));
        assertFalse(Util.numerik4Plus("+1234"));
    }

    @Test
    public void semuaDigit_hanyaNolSampaiSembilan() {
        // Audit 1144: helper pencocokan chat — hanya digit ASCII,
        // kosong/null ditolak.
        assertTrue(Util.semuaDigit("12345"));
        assertTrue(Util.semuaDigit("0"));
        assertFalse(Util.semuaDigit(""));
        assertFalse(Util.semuaDigit(null));
        assertFalse(Util.semuaDigit("12a"));
        assertFalse(Util.semuaDigit(" 12"));
        assertFalse(Util.semuaDigit("12 "));
        assertFalse(Util.semuaDigit("+12"));
    }

    @Test
    public void rendahAscii_hanyaHurufBesarAscii() {
        // Audit 1144: hanya A-Z yang diturunkan; non-ASCII dan
        // null/kosong aman.
        assertEquals("abc", Util.rendahAscii("AbC"));
        assertEquals("kelvin", Util.rendahAscii("KELVIN"));
        assertEquals("ab1!", Util.rendahAscii("aB1!"));
        assertEquals("", Util.rendahAscii(""));
        assertEquals("", Util.rendahAscii(null));
        assertEquals("\u00c4", Util.rendahAscii("\u00c4"));
    }

    @Test
    public void pinBaruValidSamakanBotPlusBatasAtas() {
        // Audit 2799: pasang baru menolak spasi & huruf-saja
        // seperti bot, plus batas atas 64.
        assertTrue(Util.pinBaruValid("abc1"));
        assertTrue(!Util.pinBaruValid("aaaa"));
        assertTrue(!Util.pinBaruValid("    "));
        assertTrue(!Util.pinBaruValid("ab 1"));
        assertTrue(!Util.pinBaruValid("ab1"));
        StringBuilder sb = new StringBuilder("a1");
        while (sb.length() <= 64) {
            sb.append("x");
        }
        assertTrue(!Util.pinBaruValid(sb.toString()));
    }

    @Test
    public void pinLemahPolaUmumDitolak() {
        // Audit 2799 (pelengkap): pola lemah struktural -
        // sama semua, urutan digit, blok berulang.
        assertTrue(Util.pinLemah("0000"));
        assertTrue(Util.pinLemah("1111"));
        assertTrue(Util.pinLemah("1234"));
        assertTrue(Util.pinLemah("4321"));
        assertTrue(Util.pinLemah("98765"));
        assertTrue(Util.pinLemah("1212"));
        assertTrue(Util.pinLemah("123123"));
        assertTrue(!Util.pinLemah("1357"));
        assertTrue(!Util.pinLemah("2580"));
        assertTrue(!Util.pinLemah("1122"));
        assertTrue(!Util.pinBaruValid("1234"));
        assertTrue(!Util.pinBaruValid("0000"));
        assertTrue(Util.pinBaruValid("1357"));
    }

    @Test
    public void pinKataValidAturanDigitAtauSimbol() {
        // Audit 1116: min 4 char, tanpa char <= spasi, dan wajib
        // digit ATAU simbol (huruf murni ditolak).
        assertTrue(Util.pinKataValid("abc1"));
        assertTrue(Util.pinKataValid("abcd!"));
        assertTrue(Util.pinKataValid("1234"));
        assertTrue(Util.pinKataValid("!@#$"));
        assertFalse(Util.pinKataValid("abcd"));
        assertFalse(Util.pinKataValid("abc"));
        assertFalse(Util.pinKataValid("ab1"));
        assertFalse(Util.pinKataValid(""));
        assertFalse(Util.pinKataValid(null));
        assertFalse(Util.pinKataValid("ab 1c"));
        assertFalse(Util.pinKataValid("ab\t1c"));
        assertTrue(Util.pinKataValid("Kata-Sandi_9"));
    }

    @Test
    public void cocokChatNumerik() {
        assertTrue(Util.cocokChat("12345", 12345, ""));
        assertTrue(Util.cocokChat(" 12345 ", 12345, "lain"));
        assertFalse(Util.cocokChat("12345", 999, ""));
        assertFalse(Util.cocokChat("", 12345, ""));
        // Audit 3620: bentuk mustahil berawalan + ditolak.
        assertTrue(Util.cocokChat("+12345", 12345, ""));
        assertFalse(Util.cocokChat("+-123", -123, ""));
        assertFalse(Util.cocokChat("++123", 123, ""));
        assertFalse(Util.cocokChat("+@user", 1, "user"));
    }

    @Test
    public void cocokChatUsernameNumerikDiperlakukanSebagaiId() {
        assertTrue(Util.cocokChat("@12345", 12345, "penyerang"));
        assertFalse(Util.cocokChat("@12345", 999, "12345"));
    }

    @Test
    public void angkaBulatDeteksiTanpaEksepsi() {
        assertTrue(Util.angkaBulat("12345"));
        assertTrue(Util.angkaBulat("-100123"));
        assertTrue(Util.angkaBulat("+123"));
        assertFalse(Util.angkaBulat("nama"));
        assertFalse(Util.angkaBulat(""));
        assertFalse(Util.angkaBulat(null));
        assertFalse(Util.angkaBulat("+"));
        assertFalse(Util.angkaBulat("12.5"));
    }

    @Test
    public void cocokChatUsernameTanpaRegex() {
        assertTrue(Util.cocokChat("@nama", 1, "@nama"));
        assertTrue(Util.cocokChat("@nama", 1, "nama"));
        assertTrue(Util.cocokChat("nama", 1, "@nama"));
        assertFalse(Util.cocokChat("@nama", 1, "@lain"));
        assertFalse(Util.cocokChat("bukan-angka", 1, "lain"));
    }

    @Test
    public void cocokChatTolakNolDepan() {
        assertFalse(Util.cocokChat("0123", 123, ""));
        assertFalse(Util.cocokChat("00123", 123, ""));
        assertFalse(Util.cocokChat("@0123", 123, "0123"));
        assertFalse(Util.cocokChat("+0123", 123, ""));
        // Audit 3759: id 0 tak pernah cocok.
        assertFalse(Util.cocokChat("0", 0, ""));
        assertFalse(Util.cocokChat("-0", 0, ""));
        assertFalse(Util.cocokChat("+0", 0, ""));
        assertFalse(Util.cocokChat("@0", 0, "0"));
        assertTrue(Util.cocokChat("123", 123, ""));
    }

    @Test
    public void cocokChatIdBerawalanPlus() {
        assertTrue(Util.cocokChat("+12345", 12345, ""));
        assertTrue(Util.cocokChat("  +12345 ", 12345, "lain"));
        assertFalse(Util.cocokChat("+", 12345, ""));
        assertFalse(Util.cocokChat("+12345", 999, ""));
    }

    @Test
    public void chatAdalahGrupHanyaIdNegatif() {
        assertTrue(Util.chatAdalahGrup("-100123"));
        assertTrue(Util.chatAdalahGrup("  -1 "));
        assertFalse(Util.chatAdalahGrup("12345"));
        assertFalse(Util.chatAdalahGrup("+12345"));
        assertFalse(Util.chatAdalahGrup("@grup"));
        assertFalse(Util.chatAdalahGrup("nama"));
        assertFalse(Util.chatAdalahGrup(""));
        assertFalse(Util.chatAdalahGrup(null));
    }

    @Test
    public void chatPerluAnggapGrupFailClosedUntukUsername() {
        assertTrue(Util.chatPerluAnggapGrup("-100123"));
        assertTrue(Util.chatPerluAnggapGrup("@grup"));
        assertTrue(Util.chatPerluAnggapGrup("nama"));
        assertFalse(Util.chatPerluAnggapGrup("12345"));
        assertFalse(Util.chatPerluAnggapGrup("+12345"));
        assertFalse(Util.chatPerluAnggapGrup("@12345"));
        assertFalse(Util.chatPerluAnggapGrup(""));
        assertFalse(Util.chatPerluAnggapGrup(null));
    }

    @Test
    public void cocokChatUsername() {
        assertTrue(Util.cocokChat("@nama", 999, "nama"));
        assertTrue(Util.cocokChat("nama", 999, "@NAMA"));
        assertFalse(Util.cocokChat("@nama", 999, "lain"));
        assertFalse(Util.cocokChat("@nama", 999, null));
    }

    @Test
    public void pesanSegarToleranMasaDepan() {
        long kini = 1_000_000L;
        assertFalse(Util.pesanSegar(kini - 400_000L, kini, 300_000L));
        assertTrue(Util.pesanSegar(kini - 100_000L, kini, 300_000L));
        assertTrue(Util.pesanSegar(kini + 60_000L, kini, 300_000L));
        assertFalse(Util.pesanSegar(kini + 400_000L, kini, 300_000L));
        assertFalse(Util.pesanSegar(0, kini, 300_000L));
    }

    @Test
    public void tolakRedirectHttp() {
        assertTrue(Util.bolehIkutiRedirect("https://a/b", "https://c/d"));
        assertTrue(Util.bolehIkutiRedirect("https://a/b", "/d"));
        assertFalse(Util.bolehIkutiRedirect("https://a/b", "http://c/d"));
        assertFalse(Util.bolehIkutiRedirect("https://a/b", ""));
    }

    @Test
    public void redirectProtokolRelatifTetapHttps() {
        assertTrue(Util.bolehIkutiRedirect("https://a/b", "//a/d"));
        assertEquals("https://c/d", Util.sambungRedirect("https://a/b", "//c/d"));
    }

    @Test
    public void redirectGithubHanyaHostGithub() {
        assertTrue(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "https://objects.githubusercontent.com/c"));
        assertTrue(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "/c/d"));
        assertFalse(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "https://jahat.example/c"));
        assertFalse(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "http://objects.githubusercontent.com/c"));
        assertTrue(Util.hostGithubAman("github.com"));
        assertTrue(Util.hostGithubAman("objects.githubusercontent.com"));
        assertTrue(Util.hostGithubAman("release-assets.githubusercontent.com"));
        assertFalse(Util.hostGithubAman("gist.githubusercontent.com"));
        assertFalse(Util.hostGithubAman("raw.githubusercontent.com"));
        assertFalse(Util.hostGithubAman("jahat.example"));
        assertFalse(Util.hostGithubAman("github.com.jahat.example"));

        assertTrue(Util.hostGithubAman("github-production-release-asset-abc123.githubusercontent.com"));
        assertFalse(Util.hostGithubAman("evil-github-production-release-asset-abc.githubusercontent.com.evil.example"));
        assertTrue(Util.hostGithubAman("github.com:443"));
        assertTrue(Util.hostGithubAman("objects.githubusercontent.com:443"));
        assertFalse(Util.hostGithubAman("github.com:abc"));
        assertFalse(Util.hostGithubAman(":443"));
        assertTrue(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "//github.com:443/c"));
        assertTrue(Util.bolehIkutiRedirectGithub(
                "https://github.com/a/b", "https://github.com:443/c"));
    }

    @Test
    public void redirectTelegramHanyaHostTelegram() {
        assertTrue(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "https://api.telegram.org/g"));
        assertTrue(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "/g/h"));
        assertTrue(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "//api.telegram.org:443/g"));
        assertFalse(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "https://jahat.example/g"));
        assertFalse(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "http://api.telegram.org/g"));
        assertFalse(Util.bolehIkutiRedirectTelegram(
                "https://api.telegram.org/f", "https://api.telegram.org.jahat.example/g"));
        assertTrue(Util.hostTelegramAman("api.telegram.org"));
        assertTrue(Util.hostTelegramAman("cdn1.cdn-telegram.org"));
        assertFalse(Util.hostTelegramAman("jahat.example"));
        assertFalse(Util.hostTelegramAman("telegram.org.jahat.example"));
        assertFalse(Util.hostTelegramAman(null));
    }

    @Test
    public void redirectProtokolRelatifHanyaSehost() {
        assertTrue(Util.bolehIkutiRedirect("https://a/b", "//a/d"));
        assertTrue(Util.bolehIkutiRedirect("https://a/b", "//A:443/d?x=1"));
        assertFalse(Util.bolehIkutiRedirect("https://a/b", "//c/d"));
        assertFalse(Util.bolehIkutiRedirect("https://a/b", "//evil-a.com/d"));
        assertFalse(Util.bolehIkutiRedirect("::bukan-url::", "//a/d"));
        assertTrue(Util.hostSama("https://a/b", "a/d"));
        assertFalse(Util.hostSama("https://a/b", "c/d"));
    }

    @Test
    public void sambungRedirectDasarRusakTahanDiDasar() {
        String rusak = "::bukan-url::";
        assertEquals(rusak, Util.sambungRedirect(rusak, "/x"));
        assertEquals(rusak, Util.sambungRedirect(rusak, "relatif"));
        assertEquals("https://c/d", Util.sambungRedirect(rusak, "https://c/d"));
        assertEquals("https://h:1/a", Util.sambungRedirect("https://h:1/a", null));
    }

    @Test
    public void sambungRedirectRelatif() {
        assertEquals("https://h:1/x", Util.sambungRedirect("https://h:1/a", "/x"));
        assertEquals("https://c/d", Util.sambungRedirect("https://a/b", "https://c/d"));
        assertEquals("HTTPS://c/d", Util.sambungRedirect("https://a/b", "HTTPS://c/d"));
    }

    @Test
    public void sambungRedirectTolakDowngradeHttp() {

        assertEquals("https://a/b", Util.sambungRedirect("https://a/b", "http://c/d"));
        assertEquals("https://a/b", Util.sambungRedirect("https://a/b", "HTTP://c/d"));
    }

    @Test
    public void batasUnzip() throws Exception {
        long t = Util.tambahUkuranUnzip(0, 10, 100, 1, 10);
        assertEquals(10, t);
        try {
            Util.tambahUkuranUnzip(90, 20, 100, 1, 10);
            fail("harus lempar batas ukuran");
        } catch (java.io.IOException diharapkan) {
        }
        try {
            Util.tambahUkuranUnzip(0, 1, 100, 11, 10);
            fail("harus lempar batas entri");
        } catch (java.io.IOException diharapkan) {
        }
        try {
            Util.tambahUkuranUnzip(Long.MAX_VALUE - 5, 10, Long.MAX_VALUE, 1, 10);
            fail("harus lempar luapan long");
        } catch (java.io.IOException diharapkan) {
        }
    }

    @Test
    public void hostSamaDukungIpv6KurungSiku() {
        assertTrue(Util.hostSama("http://[2001:db8::1]:8080/a", "[2001:db8::1]/b"));
        assertTrue(Util.hostSama("http://[2001:db8::1]/a", "[2001:db8::1]:8080/b?x=1"));
        assertTrue(Util.hostSama("http://[::1]/a", "[::1]/b"));
        assertFalse(Util.hostSama("http://[2001:db8::1]/a", "[2001:db8::2]/b"));
        assertFalse(Util.hostSama("http://[2001:db8::1]/a", "[2001:db8::1"));
        assertTrue(Util.hostSama("https://a/b", "a:443/d"));
        assertFalse(Util.hostSama("https://a/b", ":443/d"));
    }

    @Test
    public void kupasHostPortPisahPortTanpaRusakIpv6() {
        assertEquals("contoh.com", Util.kupasHostPort("contoh.com"));
        assertEquals("contoh.com", Util.kupasHostPort("contoh.com:8080"));
        assertEquals("2001:db8::1", Util.kupasHostPort("[2001:db8::1]"));
        assertEquals("2001:db8::1", Util.kupasHostPort("[2001:db8::1]:8080"));
        assertEquals("2001:db8::1", Util.kupasHostPort("2001:db8::1"));
        assertEquals(null, Util.kupasHostPort("[2001:db8::1"));
        assertEquals(null, Util.kupasHostPort(""));
        assertEquals(null, Util.kupasHostPort(null));
    }

    @Test
    public void normalisasiHostBuangKurungSiku() {
        assertEquals("::1", Util.normalisasiHost("[::1]"));
        assertEquals("a", Util.normalisasiHost("a"));
        assertEquals("", Util.normalisasiHost(null));
    }

    @Test
    public void amanTrimTanpaNpe() {
        assertEquals("", Util.amanTrim(null));
        assertEquals("", Util.amanTrim("   "));
        assertEquals("abc", Util.amanTrim("  abc  "));
    }

    @Test
    public void pecahPinTanpaRegex() {
        String[] r = Util.pecahPin("PBKDF2$30000$abcdef$1234");
        assertNotNull(r);
        assertEquals(4, r.length);
        assertEquals("PBKDF2", r[0]);
        assertEquals("30000", r[1]);
        assertNull(Util.pecahPin("tanpa-pemisah"));
        assertNull(Util.pecahPin("a$b$c$d$e"));
        assertNull(Util.pecahPin(null));
    }

    @Test
    public void cocokAsciiJalurCepat() {
        assertTrue(Util.cocokAscii("Token=abc", "token"));
        assertTrue(Util.cocokAscii("BOT123", "bot"));
        assertFalse(Util.cocokAscii("info biasa", "token"));
        assertFalse(Util.cocokAscii("pendek", "kalimat panjang sekali"));
        assertFalse(Util.cocokAscii(null, "token"));
        assertFalse(Util.cocokAscii("token", null));
        assertFalse(Util.cocokAscii(null, null));
    }

    @Test
    public void mengandungAbaikanHurufTanpaAlokasi() {
        assertTrue(Util.mengandungAbaikanHuruf("Login Failed bro", "login failed"));
        assertTrue(Util.mengandungAbaikanHuruf("TLS Handshake GAGAL", "tls"));
        assertFalse(Util.mengandungAbaikanHuruf("info biasa", "invalid"));
        assertFalse(Util.mengandungAbaikanHuruf("pendek", "kalimat panjang sekali"));
    }

    @Test
    public void pecahDaftarChatPisahKomaDanSpasi() {
        assertEquals(java.util.Arrays.asList("123", "456"), Util.pecahDaftarChat("123,456"));
        assertEquals(java.util.Arrays.asList("123", "@namabot"),
                Util.pecahDaftarChat(" 123 ; @namabot\n123 "));
        assertTrue(Util.pecahDaftarChat(null).isEmpty());
        assertTrue(Util.pecahDaftarChat("  , ; ").isEmpty());
    }

    @Test
    public void konstantaBatasEntriChatDijepitLiteral() {
        assertEquals(32, Util.BATAS_ENTRI_CHAT);
    }

    @Test
    public void pecahDaftarChatDibatasiAntiDos() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(1000 + i);
        }
        assertEquals(Util.BATAS_ENTRI_CHAT, Util.pecahDaftarChat(sb.toString()).size());
    }

    @Test
    public void chatTunggalValidSatuSuaraDenganCocok() {
        assertTrue(Util.chatTunggalValid("123456789"));
        assertTrue(Util.chatTunggalValid("+628123456789"));
        assertTrue(Util.chatTunggalValid("-1001234567890"));
        assertTrue(Util.chatTunggalValid("@namabot"));
        assertTrue(Util.chatTunggalValid("namabot1"));
        assertTrue(Util.chatTunggalValid("  123  "));
        assertFalse(Util.chatTunggalValid(null));
        assertFalse(Util.chatTunggalValid(""));
        assertFalse(Util.chatTunggalValid("abc"));
        assertFalse(Util.chatTunggalValid("@ab"));
        assertFalse(Util.chatTunggalValid("@12345"));
        assertFalse(Util.chatTunggalValid("12.5"));
        assertFalse(Util.chatTunggalValid("0123"));
        assertFalse(Util.chatTunggalValid("123 456"));
        assertFalse(Util.chatTunggalValid("id\njahat"));
        assertFalse(Util.chatTunggalValid("+"));
        // Audit 3758: awalan + hanya untuk id digit positif.
        assertFalse(Util.chatTunggalValid("+@namabot"));
        assertFalse(Util.chatTunggalValid("+namabot"));
        assertFalse(Util.chatTunggalValid("+-123"));
        assertFalse(Util.chatAdalahGrup("+-123"));
        assertFalse(Util.chatAdalahGrup("+@namabot"));
        assertTrue(Util.chatPerluAnggapGrup("+-123"));
        assertTrue(Util.chatTunggalValid("9223372036854775807"));
        assertFalse(Util.chatTunggalValid("9999999999999999999"));
        assertFalse(Util.chatTunggalValid("-9999999999999999999"));
        assertEquals(0, Util.bandingDigit("123", "123"));
        assertTrue(Util.bandingDigit("123", "124") < 0);
        assertTrue(Util.bandingDigit("124", "123") > 0);
    }

    @Test
    public void cocokChatBanyakTerimaSalahSatu() {
        assertTrue(Util.cocokChatBanyak("111,222", 222, ""));
        assertTrue(Util.cocokChatBanyak("111 @namabot", 9, "namabot"));
        assertTrue(Util.cocokChatBanyak("111", 111, ""));
        assertFalse(Util.cocokChatBanyak("111,222", 333, ""));
        assertFalse(Util.cocokChatBanyak("", 111, ""));
    }

    @Test
    public void daftarPerluAnggapGrupKetatBilaSatuGrup() {
        assertTrue(Util.daftarPerluAnggapGrup("123,-1005"));
        assertTrue(Util.daftarPerluAnggapGrup("@namabot"));
        assertFalse(Util.daftarPerluAnggapGrup("123,456"));
        assertFalse(Util.daftarPerluAnggapGrup(""));
    }

    @Test
    public void hapusHanyaTempInternal() throws Exception {
        File base = new File(System.getProperty("java.io.tmpdir"), "uji-util-" + System.nanoTime());
        File cache = new File(base, "cache");
        File files = new File(base, "files");
        cache.mkdirs();
        files.mkdirs();
        File dalam = new File(cache, "a.zip");
        dalam.createNewFile();
        assertTrue(Util.bolehHapusFile(cache, files, dalam));
        File luar = new File(base, "luar.zip");
        luar.createNewFile();
        assertFalse(Util.bolehHapusFile(cache, files, luar));
        assertFalse(Util.bolehHapusFile(cache, files, cache));
        assertFalse(Util.bolehHapusFile(cache, files, files));
        dalam.delete();
        luar.delete();
        cache.delete();
        files.delete();
        base.delete();
    }

    @Test
    public void penanganAntreanPenuh_tolakBaruTanpaBuangLama() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger jalan =
                new java.util.concurrent.atomic.AtomicInteger(0);
        java.util.concurrent.ThreadPoolExecutor ex =
                new java.util.concurrent.ThreadPoolExecutor(0, 1, 60L,
                        java.util.concurrent.TimeUnit.SECONDS,
                        new java.util.concurrent.LinkedBlockingQueue<Runnable>(1),
                        r -> {
                            Thread t = new Thread(r);
                            t.setDaemon(true);
                            return t;
                        },
                        Util.penanganAntreanPenuh("uji"));
        final java.util.concurrent.CountDownLatch mulai =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch lepas =
                new java.util.concurrent.CountDownLatch(1);
        ex.execute(() -> {
            mulai.countDown();
            try {
                lepas.await();
            } catch (Exception ignored) {
            }
            jalan.incrementAndGet();
        });
        assertTrue(mulai.await(5, java.util.concurrent.TimeUnit.SECONDS));
        Runnable antre = jalan::incrementAndGet;
        ex.execute(antre);
        boolean lempar = false;
        try {

            ex.execute(jalan::incrementAndGet);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            lempar = true;
        }
        assertTrue(lempar);
        assertEquals(1, ex.getQueue().size());
        assertSame(antre, ex.getQueue().peek());
        assertNotNull(Util.penanganAntreanPenuh(null));
        lepas.countDown();
        ex.shutdown();
        assertTrue(ex.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(2, jalan.get());
    }

    @Test
    public void jalankanBgLamaLaporPenolakanDanMenerimaTugas() throws Exception {

        assertFalse(Util.jalankanBg(null));
        assertFalse(Util.jalankanLama(null));
        final java.util.concurrent.CountDownLatch ringan =
                new java.util.concurrent.CountDownLatch(1);
        assertTrue(Util.jalankanBg(ringan::countDown));
        assertTrue(ringan.await(5, java.util.concurrent.TimeUnit.SECONDS));
        final java.util.concurrent.CountDownLatch lama =
                new java.util.concurrent.CountDownLatch(1);
        assertTrue(Util.jalankanLama(lama::countDown));
        assertTrue(lama.await(5, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    public void jalankanCekLaporPenolakanDanMenerimaTugas() throws Exception {
        assertFalse(Util.jalankanCek(null));
        final java.util.concurrent.CountDownLatch jalan =
                new java.util.concurrent.CountDownLatch(1);
        assertTrue(Util.jalankanCek(jalan::countDown));
        assertTrue(jalan.await(5, java.util.concurrent.TimeUnit.SECONDS));
        final java.util.concurrent.CountDownLatch tahan =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch mulai =
                new java.util.concurrent.CountDownLatch(1);
        assertTrue(Util.jalankanCek(() -> {
            mulai.countDown();
            try {
                tahan.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertTrue(mulai.await(5, java.util.concurrent.TimeUnit.SECONDS));
        for (int i = 0; i < 4; i++) {
            assertTrue(Util.jalankanCek(() -> {
            }));
        }
        assertFalse(Util.jalankanCek(() -> {
        }));
        tahan.countDown();
    }

    @Test
    public void batalkanTundaAmanTanpaLooper() {

        assertFalse(Util.batalkanTunda(null));
        assertFalse(Util.batalkanTunda(() -> {
        }));
        assertFalse(Util.postTunda(null, 100));
        assertFalse(Util.postTunda(() -> {
        }, 100));
    }

    static class ProsesPalsu extends Process {
        volatile boolean hancur = false;
        @Override public java.io.OutputStream getOutputStream() {
            return new java.io.ByteArrayOutputStream();
        }
        @Override public java.io.InputStream getInputStream() {
            return new java.io.ByteArrayInputStream(new byte[0]);
        }
        @Override public java.io.InputStream getErrorStream() {
            return new java.io.ByteArrayInputStream(new byte[0]);
        }
        @Override public int waitFor() {
            return 0;
        }
        @Override public int exitValue() {
            return 0;
        }
        @Override public void destroy() {
            hancur = true;
            panggilanHancur.incrementAndGet();
        }
        final java.util.concurrent.atomic.AtomicInteger panggilanHancur =
                new java.util.concurrent.atomic.AtomicInteger(0);
    }

    @Test
    public void ringkasUrlTanpaQueryMembuangTandaTangan() {
        assertEquals("null", Util.ringkasUrlTanpaQuery(null));
        assertEquals("https://host/a/b.zip",
                Util.ringkasUrlTanpaQuery("https://host/a/b.zip?sig=rahasia&exp=1"));
        assertEquals("https://host/a/b.zip",
                Util.ringkasUrlTanpaQuery("https://host/a/b.zip#frag"));
        assertEquals("https://host/a/b.zip",
                Util.ringkasUrlTanpaQuery("https://host/a/b.zip"));
        assertEquals("/relatif/path",
                Util.ringkasUrlTanpaQuery("/relatif/path?x=1"));
    }

    @Test
    public void watchdogHancurkanProsesMacet() throws Exception {
        ProsesPalsu p = new ProsesPalsu();
        java.util.concurrent.atomic.AtomicBoolean selesai =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread w = Util.pasangWatchdogProses(p, selesai, 100, "uji-watchdog");
        assertNotNull(w);
        assertTrue(w.isDaemon());
        w.join(3000);
        assertTrue(p.hancur);
    }

    @Test
    public void watchdogEskalasiBilaProsesMengabaikanDestroy() throws Exception {
        ProsesPalsu p = new ProsesPalsu();
        java.util.concurrent.atomic.AtomicBoolean selesai =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread w = Util.pasangWatchdogProses(p, selesai, 100, "uji-watchdog");
        w.join(6000);
        assertFalse(w.isAlive());
        // destroy awal + satu panggilan eskalasi (di jalur JVM:
        // destroy ulang; di Android API 26+: destroyForcibly).
        assertTrue(p.panggilanHancur.get() >= 2);
    }

    @Test
    public void watchdogSelesaiNullTetapEskalasi() throws Exception {
        ProsesPalsu p = new ProsesPalsu();
        Thread w = Util.pasangWatchdogProses(p, null, 100, "uji-watchdog");
        w.join(6000);
        assertFalse(w.isAlive());
        assertTrue(p.panggilanHancur.get() >= 2);
    }

    @Test
    public void watchdogTakHancurkanBilaSelesai() throws Exception {
        ProsesPalsu p = new ProsesPalsu();
        java.util.concurrent.atomic.AtomicBoolean selesai =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread w = Util.pasangWatchdogProses(p, selesai, 100, "uji-watchdog");
        w.join(3000);
        assertFalse(p.hancur);
    }

    @Test
    public void watchdogTakHancurkanBilaDiinterupsi() throws Exception {
        ProsesPalsu p = new ProsesPalsu();
        java.util.concurrent.atomic.AtomicBoolean selesai =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread w = Util.pasangWatchdogProses(p, selesai, 10_000, "uji-watchdog");
        w.interrupt();
        w.join(3000);
        assertFalse(w.isAlive());
        assertFalse(p.hancur);
    }

    @Test
    public void jalankanPinTetapJalanSaatPoolLamaSibuk() throws Exception {
        final java.util.concurrent.CountDownLatch dua =
                new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.CountDownLatch lepas =
                new java.util.concurrent.CountDownLatch(1);
        Runnable berat = () -> {
            dua.countDown();
            try {
                lepas.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            assertTrue(Util.jalankanLama(berat));
            assertTrue(Util.jalankanLama(berat));
            assertTrue(dua.await(2, java.util.concurrent.TimeUnit.SECONDS));
            final java.util.concurrent.CountDownLatch pin =
                    new java.util.concurrent.CountDownLatch(1);
            assertTrue(Util.jalankanPin(pin::countDown));
            assertTrue(pin.await(2, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            lepas.countDown();
        }
        assertFalse(Util.jalankanPin(null));
    }

    @Test
    public void jalankanLamaBenarBenarParalel() throws Exception {
        final java.util.concurrent.CountDownLatch dua =
                new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.CountDownLatch lepas =
                new java.util.concurrent.CountDownLatch(1);
        Runnable tugas = () -> {
            dua.countDown();
            try {
                lepas.await(3, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            assertTrue(Util.jalankanLama(tugas));
            assertTrue(Util.jalankanLama(tugas));

            assertTrue(dua.await(2, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            lepas.countDown();
        }
    }

    // Audit 2652: trio format tanggal murni
    // sebelumnya tanpa satu pun jejak tes -
    // regresi senyap pada penjaga null/pola/
    // locale id_ID tak akan tertangkap.
    @Test
    public void formatTanggal_polaDanPenjagaNull() {
        java.util.Date t = new java.util.Date(0L);
        java.text.SimpleDateFormat cermin =
                new java.text.SimpleDateFormat(
                        "yyyy-MM-dd", java.util.Locale.US);
        assertEquals(cermin.format(t),
                Util.formatTanggal("yyyy-MM-dd", t));
        assertEquals("", Util.formatTanggal(null, t));
        assertEquals("", Util.formatTanggal(
                "yyyy-MM-dd", null));
        assertEquals("", Util.formatTanggal(
                "yyyy-'abc", t));
    }

    @Test
    public void tanggalStb_formatIndonesia() {
        long ms = 1786968000000L;
        java.text.SimpleDateFormat cermin =
                new java.text.SimpleDateFormat(
                        "d MMM yyyy HH:mm",
                        new java.util.Locale("id", "ID"));
        assertEquals(cermin.format(new java.util.Date(ms)),
                Util.tanggalStb(ms));
        assertTrue(Util.tanggalStb(ms).contains("Agu"));
        assertTrue(Util.tanggalStb(ms).contains("2026"));
    }

    @Test
    public void formatTanggalSekarang_bentukDanNull() {
        String tahun = new java.text.SimpleDateFormat(
                "yyyy", java.util.Locale.US)
                .format(new java.util.Date());
        assertEquals(tahun,
                Util.formatTanggalSekarang("yyyy"));
        assertEquals("", Util.formatTanggalSekarang(null));
    }

    @Test
    public void idMigrasiKeDariAudit3392() {
        // Audit 3392: sinyal migrasi grup -> supergroup.
        org.json.JSONObject lama = jsonDariTeks(
                "{\"chat\":{\"id\":-123},"
                + "\"migrate_to_chat_id\":-100456}");
        assertEquals(-100456L, Util.idMigrasiKe(lama));
        assertEquals(-123L, Util.idMigrasiDari(lama));
        org.json.JSONObject baru = jsonDariTeks(
                "{\"chat\":{\"id\":-100456},"
                + "\"migrate_from_chat_id\":-123}");
        assertEquals(-100456L, Util.idMigrasiKe(baru));
        assertEquals(-123L, Util.idMigrasiDari(baru));
        org.json.JSONObject biasa = jsonDariTeks(
                "{\"chat\":{\"id\":-123},\"text\":\"/status\"}");
        assertEquals(0L, Util.idMigrasiKe(biasa));
        assertEquals(0L, Util.idMigrasiDari(biasa));
        assertEquals(0L, Util.idMigrasiKe(null));
        assertEquals(0L, Util.idMigrasiDari(null));
        org.json.JSONObject tanpaChat = jsonDariTeks(
                "{\"migrate_to_chat_id\":-100456}");
        assertEquals(-100456L, Util.idMigrasiKe(tanpaChat));
        assertEquals(0L, Util.idMigrasiDari(tanpaChat));
    }

    @Test
    public void gantiIdChatAudit3392() {
        // Audit 3392: ganti satu entri id, sisanya utuh.
        assertEquals("-100456, 789",
                Util.gantiIdChat("-123, 789", -123L, -100456L));
        assertEquals("-100456",
                Util.gantiIdChat("-123", -123L, -100456L));
        assertEquals("@grupku, -100456",
                Util.gantiIdChat("@grupku, -123", -123L, -100456L));
        assertEquals("-123, 789",
                Util.gantiIdChat("-123, 789", -999L, -100456L));
        // Audit 3545: duplikat hasil ganti tak lagi dibuang
        // Audit 3545: diam-diam; teks asli dipertahankan.
        assertEquals("-100456, -100456",
                Util.gantiIdChat("-123, -100456", -123L, -100456L));
        assertEquals("", Util.gantiIdChat("", -123L, -100456L));
        assertNull(Util.gantiIdChat(null, -123L, -100456L));
        assertEquals("-123",
                Util.gantiIdChat("-123", -123L, -123L));
        assertEquals("-123",
                Util.gantiIdChat("-123", 0L, -100456L));
        assertEquals("-123",
                Util.gantiIdChat("-123", -123L, 0L));
    }

    @Test
    public void chatTunggalValidMustahilAudit3545() {
        // Audit 3545: +-123, 0, -0, dan username diawali digit
        // Audit 3545: bukan chat sah; bentuk sah tetap lolos.
        assertFalse(Util.chatTunggalValid("+-123"));
        assertFalse(Util.chatTunggalValid("-+123"));
        assertFalse(Util.chatTunggalValid("0"));
        assertFalse(Util.chatTunggalValid("-0"));
        assertFalse(Util.chatTunggalValid("@123abc"));
        assertFalse(Util.chatTunggalValid("123abc"));
        assertTrue(Util.chatTunggalValid("-1001234567890"));
        assertTrue(Util.chatTunggalValid("@namabot1"));
    }

    @Test
    public void gantiIdChatTanpaTruncasiAudit3545() {
        // Audit 3545: entri ke-33+ dan duplikat tak dibuang
        // Audit 3545: diam-diam saat migrasi id grup.
        StringBuilder sb = new StringBuilder("-1001");
        for (int i = 0; i < 40; i++) {
            sb.append(", @pengguna").append(i);
        }
        sb.append(", @pengguna0");
        String hasil = Util.gantiIdChat(sb.toString(), -1001, -2002);
        assertTrue(hasil.startsWith("-2002, @pengguna0"));
        assertTrue(hasil.contains("@pengguna39"));
        assertTrue(hasil.endsWith(", @pengguna0"));
        assertEquals(sb.toString(),
                Util.gantiIdChat(sb.toString(), -9999, -2002));
    }

    @Test
    public void pinLemahPeriodeDanUrutanHurufAudit3546() {
        // Audit 3546: pengulangan periode pendek dan urutan
        // Audit 3546: huruf/rangkaian berurutan ikut lemah;
        // Audit 3546: PIN acak wajar tetap lolos.
        assertTrue(Util.pinLemah("121212"));
        assertTrue(Util.pinLemah("abcabcabc"));
        assertTrue(Util.pinLemah("abcd"));
        assertTrue(Util.pinLemah("abcd1234"));
        assertTrue(Util.pinLemah("dcba4321"));
        assertFalse(Util.pinLemah("1357"));
        assertFalse(Util.pinLemah("2580"));
        assertFalse(Util.pinLemah("kucing9"));
        assertFalse(Util.pinLemah("abx9qz"));
    }
}
