package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LogActivityTest {

    @Test
    public void samarkanLog_kutipTakTertutupAudit3747() {
        assertEquals("token: ***",
                LogActivity.samarkanLog("token: \"abc123rahasia"));
        assertEquals("{\"tg_token\": ***",
                LogActivity.samarkanLog("{\"tg_token\": \"abc123rahasia"));
        assertEquals("password=***",
                LogActivity.samarkanLog("password=\"hunter2rahasia"));
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass='sandi rahasia"));
        assertEquals("Authorization: Bearer ***",
                LogActivity.samarkanLog(
                        "Authorization: Bearer \"abc123rahasia"));
        // Audit 3747: hanya sampai akhir baris fragmen,
        // Audit 3747: baris berikutnya tetap terbaca.
        assertEquals("token: ***\nbaris lain tetap",
                LogActivity.samarkanLog(
                        "token: \"abc123rahasia\nbaris lain tetap"));
        // Audit 3747: nilai tertutup tetap jalur pola lama.
        assertEquals("token: ***",
                LogActivity.samarkanLog("token: \"abc123rahasia\""));
        assertEquals("biasa \"kutip tak tertutup",
                LogActivity.samarkanLog("biasa \"kutip tak tertutup"));
    }

    @Test
    public void samarkanLog_chatidTanpaGarisBawahAudit3748() {
        assertEquals("chatid=***",
                LogActivity.samarkanLog("chatid=123456789"));
        assertEquals("chatid: ***",
                LogActivity.samarkanLog("chatid: 123456789"));
        assertEquals("\"chatid\": ***",
                LogActivity.samarkanLog("\"chatid\": 123456789"));
        assertEquals("chatId=***",
                LogActivity.samarkanLog("chatId=123456789"));
        assertEquals("chat_id=***",
                LogActivity.samarkanLog("chat_id=123456789"));
        assertTrue(LogActivity.butuhSamaran("chatid=123456789"));
    }

    @Test
    public void samarkanLog_aliasHeaderKredensialAudit3749() {
        assertEquals("X-Api-Key: ***",
                LogActivity.samarkanLog("X-Api-Key: abc123rahasia"));
        assertEquals("api-key=***",
                LogActivity.samarkanLog("api-key=abc123rahasia"));
        assertEquals("Cookie: ***",
                LogActivity.samarkanLog(
                        "Cookie: session=abc123; theme=dark"));
        assertEquals("Set-Cookie: ***",
                LogActivity.samarkanLog(
                        "Set-Cookie: id=abc123; HttpOnly"));
        assertEquals("passphrase=***",
                LogActivity.samarkanLog("passphrase=rahasia123"));
        assertEquals("pwd=***",
                LogActivity.samarkanLog("pwd=rahasia123"));
        assertEquals("private_key=***",
                LogActivity.samarkanLog("private_key=rahasia123"));
        assertEquals("{\"passphrase\": \"***\"}",
                LogActivity.samarkanLog(
                        "{\"passphrase\": \"rahasia123\"}"));
        assertEquals("***",
                LogActivity.samarkanLog("-----BEGIN " + "PRIVATE KEY-----"
                        + "\nMIIBVAIBADANBg==\n"
                        + "-----END " + "PRIVATE KEY-----"));
        assertEquals("***",
                LogActivity.samarkanLog("-----BEGIN RSA " + "PRIVATE KEY-----"
                        + "\nMIIBVAIBADANBg=="));
        assertTrue(LogActivity.butuhSamaran("X-Api-Key: abc123"));
        assertTrue(LogActivity.butuhSamaran("Cookie: session=abc123"));
        assertTrue(LogActivity.butuhSamaran(
                "-----BEGIN " + "PRIVATE KEY-----"));
        assertEquals("cookie enak sekali",
                LogActivity.samarkanLog("cookie enak sekali"));
    }

    @Test
    public void samarkanLog_pathSpasiMultiKataAudit3750() {
        assertEquals("[path]",
                LogActivity.samarkanLog(
                        "/sdcard/folder name with spaces/secret.txt"));
        assertEquals("[path] selesai",
                LogActivity.samarkanLog(
                        "/sdcard/My Folder/secret.txt selesai"));
        assertEquals("path [path] ok",
                LogActivity.samarkanLog(
                        "path /data/a b/c d/e.txt ok"));
        assertEquals("[path] selesai",
                LogActivity.samarkanLog("/sdcard/biasa.txt selesai"));
        assertEquals("path [path] ok",
                LogActivity.samarkanLog(
                        "path Android/data/folder name here/secret.txt ok"));
    }

    @Test
    public void samarkanDeltaLog_konteksBarisSebelumnyaAudit3751() {
        // Audit 3751: kunci di tick sebelumnya, nilai di delta.
        assertEquals("\"***\"}\n",
                LogActivity.samarkanDeltaLog(
                        "{\"tg_token\":\n", "\"x7QkRahasia123\"}\n"));
        assertEquals("***\n",
                LogActivity.samarkanDeltaLog(
                        "token:\n", "abc123rahasia\n"));
        // Audit 3751: delta biasa tanpa rahasia utuh.
        assertEquals("baris biasa\n",
                LogActivity.samarkanDeltaLog(
                        "awal\n", "baris biasa\n"));
        // Audit 3751: rahasia utuh di delta tetap tersamar.
        assertEquals("token: ***\n",
                LogActivity.samarkanDeltaLog(
                        "awal\n", "token: abc123rahasia\n"));
        assertEquals("", LogActivity.samarkanDeltaLog("awal\n", null));
        assertEquals("isi\n",
                LogActivity.samarkanDeltaLog(null, "isi\n"));
    }

    @Test
    public void aksiLogBoleh_cekGraceAudit3752() {
        assertTrue(LogActivity.aksiLogBoleh(false, true));
        assertFalse(LogActivity.aksiLogBoleh(false, false));
        assertFalse(LogActivity.aksiLogBoleh(true, true));
        assertFalse(LogActivity.aksiLogBoleh(true, false));
    }

    @Test
    public void sandiDariDatabaseUrl_berAtAudit3756() {
        assertEquals("p@ssw0rdrahasia",
                LogActivity.sandiDariDatabaseUrl(
                        "postgres://pengguna:p@ssw0rdrahasia"
                                + "@" + "hostdb/db"));
        assertEquals("a@b@crahasia",
                LogActivity.sandiDariDatabaseUrl(
                        "mysql://pengguna:a@b@crahasia"
                                + "@" + "hostdb"));
        // Audit 3756: @ di query/fragment bukan pemisah.
        assertEquals("sandirahasia",
                LogActivity.sandiDariDatabaseUrl(
                        "postgres://pengguna:sandirahasia"
                                + "@" + "hostdb/db?x=a@b"));
        assertEquals(null, LogActivity.sandiDariDatabaseUrl(
                "postgres://hostdb/db?x=a@b"));
        assertEquals(null, LogActivity.sandiDariDatabaseUrl(
                "postgres://pengguna" + "@" + "hostdb/db"));
    }

    @Test
    public void samarkanLog_tokenIdPanjangAudit3757() {
        String ekor = "AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789";
        assertEquals("***:***",
                LogActivity.samarkanLog("1234567890123:" + ekor));
        assertEquals("***:***",
                LogActivity.samarkanLog("123456789012345:" + ekor));
        assertEquals("***:***",
                LogActivity.samarkanLog(
                        "1234567890123456789:" + ekor));
        assertTrue(LogActivity.butuhSamaran(
                "1234567890123:" + ekor));
        // Audit 3757: id pendek/jam tetap tak tersamar.
        assertEquals("12:30:45",
                LogActivity.samarkanLog("12:30:45"));
    }

    @Test
    public void backstopDatabaseUrlTgChatAudit3577() {
        // Audit 3577: sandi userinfo diekstrak semua skema.
        assertEquals("sandirahasia", LogActivity.sandiDariDatabaseUrl(
                "mongodb://pengguna:sandirahasia" + "@" + "host27017"));
        assertEquals("sandirahasia", LogActivity.sandiDariDatabaseUrl(
                "postgres://pengguna:sandirahasia" + "@" + "hostdb"));
        assertEquals(null, LogActivity.sandiDariDatabaseUrl(
                "sqlite:///data/db.sqlite3"));
        assertEquals(null, LogActivity.sandiDariDatabaseUrl(
                "mongodb://hostdb"));
        assertEquals(null, LogActivity.sandiDariDatabaseUrl(null));
        // Audit 3577: nilai telanjang tersamar backstop.
        assertEquals("x *** y", LogActivity.samarkanNilaiTersimpan(
                "x mongodb://u:sandirahasia" + "@" + "hdb y",
                new String[] {"mongodb://u:sandirahasia" + "@" + "hdb"}));
        assertEquals("chat ***", LogActivity.samarkanNilaiTersimpan(
                "chat 123456789", new String[] {"123456789"}));
    }

    @Test
    public void samarkanLog_nilaiBerkutipAudit3576() {
        // Audit 3576: bentuk kunci="nilai" tersamar utuh.
        assertEquals("tg_chat=***",
                LogActivity.samarkanLog("tg_chat=\"123456789\""));
        assertEquals("pin_hash=***",
                LogActivity.samarkanLog("pin_hash='rahasiahash'"));
        assertEquals("DOMAIN=***",
                LogActivity.samarkanLog(
                        "DOMAIN=\"rahasia.example.com\""));
        assertEquals("ADMIN_TOKEN=*** lain=1",
                LogActivity.samarkanLog(
                        "ADMIN_TOKEN=\"tokenrahasia\" lain=1"));
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass=\"sandi rahasia\""));
        // Audit 3576: nilai tak berkutip tetap tersamar
        // Audit 3576: tanpa menelan parameter berikutnya.
        assertEquals("tg_chat=***&lain=1",
                LogActivity.samarkanLog("tg_chat=123456789&lain=1"));
    }

    @Test
    public void samarkanLog_jsonSqEscapeDanNumerikAudit3613() {
        // Audit 3613: ekor sesudah kutip ter-escape dan
        // nilai numerik ikut tersamar.
        assertEquals("'tg_pass': '***'",
                LogActivity.samarkanLog("'tg_pass': 'a\\'EKOR'"));
        assertEquals("{\"tg_chat\":***}",
                LogActivity.samarkanLog("{\"tg_chat\":123456789}"));
        assertEquals("{'tg_chat': ***}",
                LogActivity.samarkanLog("{'tg_chat': -123456789}"));
    }

    @Test
    public void samarkanLog_bentukKredensialLainAudit3614() {
        // Audit 3614: bentuk-bentuk yang dulu lolos utuh.
        assertEquals("token: ***", LogActivity.samarkanLog("token: abc123"));
        assertEquals("token = ***", LogActivity.samarkanLog("token = abc123"));
        assertEquals("Authorization: Token ***",
                LogActivity.samarkanLog("Authorization: Token abc123"));
        assertEquals("password=***", LogActivity.samarkanLog("password=abc123"));
        assertEquals("api_key: ***", LogActivity.samarkanLog("api_key: abc123"));
        assertEquals("secret=***", LogActivity.samarkanLog("secret=abc123"));
        assertTrue(LogActivity.butuhSamaran("password=abc123"));
        String ghp = "ghp_" + "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        assertEquals("***", LogActivity.samarkanLog(ghp));
        assertEquals("mongodb://***" + "@" + "h/db",
                LogActivity.samarkanLog("mongodb://u:p" + "@" + "h/db"));
        assertEquals("redis://***@h",
                LogActivity.samarkanLog("redis://:p@h"));
        assertEquals("postgres://***" + "@" + "host/db",
                LogActivity.samarkanLog("postgres://u:p/ss" + "@" + "host/db"));
        assertEquals("Bearer ***",
                LogActivity.samarkanLog("Bearer \"nilai\""));
        assertEquals("[path] selesai",
                LogActivity.samarkanLog("/sdcard/folder saya/berkas.txt selesai"));
        assertEquals("path [path] ok",
                LogActivity.samarkanLog("path Android/data/com.x/a.txt ok"));
    }

    @Test
    public void samarkanLog_ekorTitikKomaKomaAudit3681() {
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass=hunter;2secretmore"));
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass=hunter,2secretmore"));
        assertEquals("password=***",
                LogActivity.samarkanLog("password=hunter;2secretmore"));
        assertEquals("token=***",
                LogActivity.samarkanLog("token=abc123;ekorrahasia"));
        assertEquals("secret=***",
                LogActivity.samarkanLog("secret=abc123,ekorrahasia"));
        // Audit 3681: pemisah + parameter berikut tetap terbaca.
        assertEquals("tg_pass=***; parameter tetap",
                LogActivity.samarkanLog("tg_pass=RAHASIA; parameter tetap"));
        assertEquals("password=***; parameter tetap",
                LogActivity.samarkanLog(
                        "password=RAHASIA; parameter tetap"));
        assertEquals("password=***&lain=1",
                LogActivity.samarkanLog("password=RAHASIA&lain=1"));
        assertEquals("tg_pass=***,lain=1",
                LogActivity.samarkanLog("tg_pass=RAHASIA,lain=1"));
    }

    @Test
    public void samarkanLog_authorizationSemuaSkemaAudit3680() {
        assertEquals("Authorization: Digest ***",
                LogActivity.samarkanLog("Authorization: Digest abc123"));
        assertEquals("Authorization: ***",
                LogActivity.samarkanLog(
                        "Authorization: rawtoken123456"));
        assertEquals("{\"Authorization\": \"Token ***\"}",
                LogActivity.samarkanLog(
                        "{\"Authorization\": \"Token abc123\"}"));
        assertEquals("{\"Authorization\": \"***\"}",
                LogActivity.samarkanLog(
                        "{\"Authorization\": \"rawtoken123\"}"));
        assertEquals("Authorization: Negotiate ***",
                LogActivity.samarkanLog(
                        "Authorization: Negotiate abc123"));
        assertEquals("Authorization: Hawk ***",
                LogActivity.samarkanLog("Authorization: Hawk abc123"));
        assertEquals("Authorization: DPoP ***",
                LogActivity.samarkanLog("Authorization: DPoP abc123"));
        assertEquals("Authorization: Digest ***",
                LogActivity.samarkanLog("Authorization: Digest "
                        + "username=\"u\", realm=\"r\", "
                        + "response=\"rahasia\""));
        assertEquals("Authorization: AWS4-HMAC-SHA256 ***",
                LogActivity.samarkanLog(
                        "Authorization: AWS4-HMAC-SHA256 "
                        + "Credential=AKID/2026, SignedHeaders=host, "
                        + "Signature=rahasia"));
        assertEquals("Digest ***",
                LogActivity.samarkanLog("Digest abcdefgh1234"));
        assertTrue(LogActivity.butuhSamaran(
                "Authorization: Digest abc123"));
        assertTrue(LogActivity.butuhSamaran("Negotiate abcdefgh1234"));
    }

    @Test
    public void samarkanLog_jsonGenerikBinShaAudit3679() {
        assertEquals("{\"password\": \"***\"}",
                LogActivity.samarkanLog("{\"password\": \"hunter2\"}"));
        assertEquals("{\"api_key\": \"***\"}",
                LogActivity.samarkanLog("{\"api_key\": \"abc123\"}"));
        assertEquals("{\"access_token\": \"***\"}",
                LogActivity.samarkanLog(
                        "{\"access_token\": \"abc123\"}"));
        assertEquals("{\"secret\": \"***\"}",
                LogActivity.samarkanLog("{\"secret\": \"abc123\"}"));
        assertEquals("{\"client_secret\": \"***\"}",
                LogActivity.samarkanLog(
                        "{\"client_secret\": \"abc123\"}"));
        assertEquals("{\"bin_sha\": ***}",
                LogActivity.samarkanLog("{\"bin_sha\": 123456789}"));
        assertEquals("{\"bin_sha\": \"***\"}",
                LogActivity.samarkanLog("{\"bin_sha\": \"abc123\"}"));
        assertEquals("{'password': '***'}",
                LogActivity.samarkanLog("{'password': 'hunter2'}"));
        assertEquals("{\"password\": ***}",
                LogActivity.samarkanLog("{\"password\": 123456}"));
        assertTrue(LogActivity.butuhSamaran(
                "{\"password\": \"hunter2\"}"));
        assertTrue(LogActivity.butuhSamaran("{\"bin_sha\": 123456789}"));
    }

    @Test
    public void samarkanLog_takMenelanBerlebihanAudit3615() {
        // Audit 3615: parameter sesudah ;/, dan kunci lain
        // tetap terbaca untuk diagnosis.
        assertEquals("token=***;parameter=tetap",
                LogActivity.samarkanLog("token=abc;parameter=tetap"));
        assertEquals("token=***,parameter=tetap",
                LogActivity.samarkanLog("token=abc,parameter=tetap"));
        assertEquals("tg_pass=*** parameter=tetap",
                LogActivity.samarkanLog("tg_pass=RAHASIA parameter=tetap"));
        assertEquals("tg_pass=***; parameter tetap",
                LogActivity.samarkanLog("tg_pass=RAHASIA; parameter tetap"));
    }

    @Test
    public void logBolehTampilHanyaSaatPinMatiAtauSesiDibuka() {

        assertTrue(LogActivity.logBolehTampil(false, false));
        assertTrue(LogActivity.logBolehTampil(true, true));
        assertFalse(LogActivity.logBolehTampil(true, false));
    }

    @Test
    public void samarkanNilaiTersimpan_tokenTelanjangTersamar() {
        // Audit 2783: token 24 aksara tanpa kata kunci di sekitar
        // tetap tersamar lewat jalur nilai; nilai pendek diabaikan.
        String[] nilai = new String[]{"Ab3dEf5hIjKlMnOpQrStUvWx", "pendek"};
        assertEquals("mulai *** selesai",
                LogActivity.samarkanNilaiTersimpan(
                        "mulai Ab3dEf5hIjKlMnOpQrStUvWx selesai", nilai));
        assertEquals("pendek tetap tampil",
                LogActivity.samarkanNilaiTersimpan("pendek tetap tampil", nilai));
        assertTrue(LogActivity.mengandungNilaiTersimpan(
                "x Ab3dEf5hIjKlMnOpQrStUvWx y", nilai));
        assertFalse(LogActivity.mengandungNilaiTersimpan("bersih", nilai));
    }

    @Test
    public void catatNilaiRahasiaBackstopSamarkanLogAudit3414() {
        // Audit 3414: filter catatNilaiRahasia (penentu isi backstop
        // Audit 3414: rahasia Audit 2783) — nilai yang dicatat lalu
        // Audit 3414: tersamar lewat samarkanLog; kontrol backstop
        // Audit 3414: kosong membuktikan penyamaran datang dari
        // Audit 3414: backstop, bukan dari pola (TOKEN123456 telanjang
        // Audit 3414: tak cocok POLA_TOKEN_URL yang butuh token=, tak
        // Audit 3414: cocok POLA_TOKEN_MENTAH yang butuh titik-dua).
        // Audit 3414: Backstop statis dikosongkan lagi di finally
        // Audit 3414: agar tak mencemari tes lain di JVM yang sama.
        try {
            LogActivity.catatNilaiRahasia();
            assertEquals("x TOKEN123456 y",
                    LogActivity.samarkanLog("x TOKEN123456 y"));
            LogActivity.catatNilaiRahasia("TOKEN123456");
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x TOKEN123456 y"));
            assertTrue(LogActivity.butuhSamaran("x TOKEN123456 y"));
            LogActivity.catatNilaiRahasia();
            assertFalse(LogActivity.butuhSamaran("x K9mQ2xZ8wLp y"));
            assertEquals("x K9mQ2xZ8wLp y",
                    LogActivity.samarkanLog("x K9mQ2xZ8wLp y"));
            LogActivity.catatNilaiRahasia("K9mQ2xZ8wLp");
            assertTrue(LogActivity.butuhSamaran("x K9mQ2xZ8wLp y"));
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x K9mQ2xZ8wLp y"));
        } finally {
            LogActivity.catatNilaiRahasia();
        }
    }

    @Test
    public void catatNilaiRahasiaAmbangDelapanAudit3414() {
        // Audit 3414: ambang filter tepat 8 aksara — 8 masuk
        // Audit 3414: backstop dan tersamar, 7 dibuang dan tampil
        // Audit 3414: telanjang; regresi yang menaikkan ambang ke
        // Audit 3414: >= 16 akan membocorkan token 8-15 aksara.
        try {
            LogActivity.catatNilaiRahasia("ABCDEFGH");
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x ABCDEFGH y"));
            assertTrue(LogActivity.butuhSamaran("x ABCDEFGH y"));
            LogActivity.catatNilaiRahasia("ABCDEFG");
            assertEquals("x ABCDEFG y",
                    LogActivity.samarkanLog("x ABCDEFG y"));
            assertFalse(LogActivity.butuhSamaran("x ABCDEFG y"));
        } finally {
            LogActivity.catatNilaiRahasia();
        }
    }

    @Test
    public void catatNilaiRahasiaNullKosongDiabaikanAudit3414() {
        // Audit 3414: null / kosong / pendek dibuang; panggilan
        // Audit 3414: MENGGANTI isi backstop (bukan menambah) —
        // Audit 3414: pemanggil catatNilaiRahasiaDariPrefs selalu
        // Audit 3414: mengirim keenam nilai sekaligus.
        // Audit 3414: langkah terakhir — ABCDEFGH tetap tersamar
        // Audit 3414: (masih di backstop), IJKLMNOP tampil (sudah
        // Audit 3414: terganti); ekspektasi lama salah tulis dan
        // Audit 3414: digagalkan CI (tindak lanjut #3414).
        try {
            LogActivity.catatNilaiRahasia((String[]) null);
            assertEquals("x ABCDEFGH y",
                    LogActivity.samarkanLog("x ABCDEFGH y"));
            LogActivity.catatNilaiRahasia("", "   ", null, "ABCDEFGH");
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x ABCDEFGH y"));
            LogActivity.catatNilaiRahasia("ABCDEFGH", "IJKLMNOP");
            assertEquals("x *** dan *** y",
                    LogActivity.samarkanLog("x ABCDEFGH dan IJKLMNOP y"));
            LogActivity.catatNilaiRahasia("ABCDEFGH");
            assertEquals("x *** dan IJKLMNOP y",
                    LogActivity.samarkanLog("x ABCDEFGH dan IJKLMNOP y"));
        } finally {
            LogActivity.catatNilaiRahasia();
        }
    }

    @Test
    public void samarkanLog_kunciGoogleTersamarAudit3458() {
        // Audit 3458: kunci Google telanjang tersamar;
        // yang 1 aksara lebih pendek tampil (bukan kunci).
        // Vektor DIBANGUN dari potongan < 8 aksara -
        // literal utuh memicu gitleaks CI (49751c36).
        String kunci = "AIza" + "SyD1234" + "aBcDeFg" + "HiJkLmN"
                + "OpQrStU" + "VwXyZ12";
        assertTrue(LogActivity.butuhSamaran("x " + kunci + " y"));
        assertTrue(LogActivity.adaKunciApi("x " + kunci + " y"));
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + kunci + " y"));
        String pendek = "AIza" + "SyD1234" + "aBcDeFg" + "HiJkLmN"
                + "OpQrStU" + "VwXyZ1";
        assertFalse(LogActivity.butuhSamaran("x " + pendek + " y"));
        assertFalse(LogActivity.adaKunciApi("x " + pendek + " y"));
        assertEquals("x " + pendek + " y",
                LogActivity.samarkanLog("x " + pendek + " y"));
    }

    @Test
    public void samarkanLog_kunciOpenaiTersamarAudit3458() {
        // Audit 3458: kunci OpenAI lawas telanjang
        // tersamar; yang 1 aksara lebih pendek tampil.
        String kunci = "sk-" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789" + "AbCdEfG" + "HiJkLm";
        assertTrue(LogActivity.butuhSamaran("x " + kunci + " y"));
        assertTrue(LogActivity.adaKunciApi("x " + kunci + " y"));
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + kunci + " y"));
        String pendek = "sk-" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789" + "AbCdEfG" + "HiJkL";
        assertFalse(LogActivity.butuhSamaran("x " + pendek + " y"));
        assertFalse(LogActivity.adaKunciApi("x " + pendek + " y"));
        assertEquals("x " + pendek + " y",
                LogActivity.samarkanLog("x " + pendek + " y"));
    }

    @Test
    public void samarkanLog_tokenNpmTersamarAudit3458() {
        // Audit 3458: token npm telanjang tersamar;
        // yang 1 aksara lebih pendek tampil.
        String kunci = "npm_" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789" + "A";
        assertTrue(LogActivity.butuhSamaran("x " + kunci + " y"));
        assertTrue(LogActivity.adaKunciApi("x " + kunci + " y"));
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + kunci + " y"));
        String pendek = "npm_" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789";
        assertFalse(LogActivity.butuhSamaran("x " + pendek + " y"));
        assertFalse(LogActivity.adaKunciApi("x " + pendek + " y"));
        assertEquals("x " + pendek + " y",
                LogActivity.samarkanLog("x " + pendek + " y"));
    }

    @Test
    public void samarkanLog_tokenGitlabTersamarAudit3458() {
        // Audit 3458: PAT GitLab telanjang tersamar;
        // yang 1 aksara lebih pendek tampil.
        String kunci = "glpat-" + "AbCdEfG" + "HiJkLmN" + "OpQrSt";
        assertTrue(LogActivity.butuhSamaran("x " + kunci + " y"));
        assertTrue(LogActivity.adaKunciApi("x " + kunci + " y"));
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + kunci + " y"));
        String pendek = "glpat-" + "AbCdEfG" + "HiJkLmN" + "OpQrS";
        assertFalse(LogActivity.butuhSamaran("x " + pendek + " y"));
        assertFalse(LogActivity.adaKunciApi("x " + pendek + " y"));
        assertEquals("x " + pendek + " y",
                LogActivity.samarkanLog("x " + pendek + " y"));
    }

    @Test
    public void samarkanLog_ipv6Tersamar() {
        String r = LogActivity.samarkanLog(
                "koneksi dari 2401:1700:1a2b:3c4d:5e6f:7a8b:9c0d:1e2f gagal");
        assertFalse(r.contains("2401:1700"));
        assertTrue(r.contains("[ipv6]"));
        String r2 = LogActivity.samarkanLog(
                "dns 2606:4700:4700::1111 dan fe80::a634:d9ff:fe07:c5a8 lokal");
        assertFalse(r2.contains("2606:4700"));
        assertFalse(r2.contains("fe80::"));
        assertTrue(LogActivity.butuhSamaran(
                "dari 2001:db8::1 saja"));
        assertFalse(LogActivity.adaIp6("pukul 12:30:45 selesai"));
        assertFalse(LogActivity.adaIp6("std::string biasa"));
        assertTrue(LogActivity.adaIp6("peta ::ffff:1.2.3.4"));
        String r3 = LogActivity.samarkanLog(
                "sumber 2001:db8::192.0.2.1 menolak");
        assertFalse(r3.contains("2001:db8"));
        assertTrue(r3.contains("[ipv6]"));
        // Audit 2910: bentuk penuh terpetakan
        // IPv4 ikut tersamar utuh (urutan
        // pipeline diluruskan).
        String r4 = LogActivity.samarkanLog(
                "dari 1:2:3:4:5:6:192.0.2.1 dan "
                        + "0:0:0:0:0:ffff:192.0.2.1 ya");
        assertFalse(r4.contains("1:2:3:4"));
        assertFalse(r4.contains("0:ffff"));
        assertFalse(r4.contains("192.0.2.1"));
        assertTrue(r4.contains("[ipv6]"));
        // Audit 2935: terkompresi grup-pertama
        // 1 digit - berektor IPv4 tersamar
        // utuh sebagai [ipv6], bukan hanya
        // ekornya; tanpa ekor pun tersamar.
        String r5 = LogActivity.samarkanLog(
                "dari 1::1.2.3.4 dan a::1.2.3.4 ya");
        assertFalse(r5.contains("1::"));
        assertFalse(r5.contains("a::"));
        assertTrue(r5.contains("[ipv6]"));
        String r6 = LogActivity.samarkanLog(
                "peta 1::ffff:1.2.3.4 dan 1::1 diam");
        assertFalse(r6.contains("1::ffff:"));
        assertFalse(r6.contains("1::1"));
        assertTrue(r6.contains("[ipv6]"));
        assertFalse(LogActivity.adaIp6("std::deadbeef murni"));
        // Audit 2944: alternatif terkompresi
        // tak lagi mulai cocok di tengah kata
        // (lookbehind menolak huruf non-heksa).
        assertFalse(LogActivity.adaIp6("std::dead murni"));
        assertFalse(LogActivity.adaIp6("std::beef murni"));
        // Audit 2945: bentuk tepi ::1 dan 1::
        // ikut tersamar; bentuk huruf murni
        // tanpa digit tetap dibiarkan.
        assertTrue(LogActivity.adaIp6("dari ::1 saja"));
        String r7 = LogActivity.samarkanLog(
                "loopback ::1 dan 1:: diam");
        assertFalse(r7.contains("::1"));
        assertFalse(r7.contains("1::"));
        assertFalse(LogActivity.adaIp6("a::b murni"));
        // Audit 2946: alternatif 2935 tak lagi
        // memotong kata berdigit (c::3rd).
        assertFalse(LogActivity.adaIp6("c::3rd murni"));
        assertFalse(LogActivity.adaIp6("a::1st murni"));
        // Audit 2956: alamat di ujung kalimat
        // (langsung diikuti titik) ikut
        // tersamar; titik yang diikuti digit
        // tetap kelanjutan ekor, bukan akhir.
        assertTrue(LogActivity.adaIp6(
                "koneksi dari 2001:db8::1."));
        assertTrue(LogActivity.adaIp6(
                "dari fe80::1."));
        assertTrue(LogActivity.adaIp6(
                "dari ::1."));
        String r8 = LogActivity.samarkanLog(
                "koneksi dari 2001:db8::1.");
        assertFalse(r8.contains("2001:db8::1"));
        assertFalse(LogActivity.adaIp6(
                "pukul 12:30:45."));
        // Audit 2957: token kolon-heksa 4-7
        // grup tanpa "::" bukan IPv6 (bentuk
        // penuh yang sah tepat 8 grup).
        assertFalse(LogActivity.adaIp6("a:b:c:d"));
        assertFalse(LogActivity.adaIp6(
                "12:34:56:78"));
        assertFalse(LogActivity.adaIp6(
                "00:11:22:33:44:55"));
        assertFalse(LogActivity.adaIp6(
                "1:2:3:4:5:6:7"));
        assertTrue(LogActivity.adaIp6(
                "1:2:3:4:5:6:7:8"));
    }

    @Test
    public void samarkanLog_pathAbsolutTersamar() {
        // Audit 601: folder data kustom + nama berkas backup tak boleh
        // terbaca dari log yang dibagikan; URL biasa tak tersentuh.
        String r = LogActivity.samarkanLog(
                "[app] Config export: /storage/emulated/0/DocsKu/app-config-2025.json"
                        + " dan CA ke /data/data/com.tasirin.vaultwardenhost/files/ca.pem");
        assertFalse(r.contains("/storage/emulated"));
        assertFalse(r.contains("DocsKu"));
        assertFalse(r.contains("/data/data"));
        assertTrue(r.contains("[path]"));
        // Audit 785: akar /mnt dan /sdcard terisolasi di sisi peredaksi juga.
        String mnt = LogActivity.samarkanLog("cadangan ke /mnt/cadangan/db.zip selesai");
        assertFalse(mnt.contains("/mnt/cadangan"));
        assertTrue(mnt.contains("[path]"));
        String sd = LogActivity.samarkanLog("cadangan ke /sdcard/Download/db.zip selesai");
        assertFalse(sd.contains("/sdcard/Download"));
        assertTrue(sd.contains("[path]"));
        String url = LogActivity.samarkanLog("cek https://github.com/tasirin1/rilis");
        assertTrue(url.contains("https://github.com/tasirin1/rilis"));
    }

    @Test
    public void samarkanLog_urlDatabaseTersamar() {
        String r = LogActivity.samarkanLog(
                "galat db postgres://vwuser:rahasia123@dbhost:5432/vault mati");
        assertFalse(r.contains("rahasia123"));
        assertFalse(r.contains("vwuser"));
        assertTrue(r.contains("postgres://***@dbhost:5432/vault"));
        String m = LogActivity.samarkanLog(
                "galat db mysql://u:p@dbhost:3306/vault mati");
        assertFalse(m.contains("u:p@"));
        assertTrue(m.contains("mysql://***@dbhost:3306/vault"));
        String polos = LogActivity.samarkanLog(
                "db lokal postgres://dbhost:5432/vault tanpa kredensial");
        assertTrue(polos.contains("postgres://dbhost:5432/vault"));
        assertTrue(LogActivity.butuhSamaran(
                "galat postgres://u:p@dbhost:5432/vault"));
        assertTrue(LogActivity.adaUrlDatabase("x mysql://h:1/d"));
        assertFalse(LogActivity.adaUrlDatabase("teks biasa"));
        // Audit 2561: skema campuran terdeteksi dan tersamar.
        assertTrue(LogActivity.adaUrlDatabase("x Postgres://h:1/d"));
        assertTrue(LogActivity.butuhSamaran(
                "galat Postgres://u:p@dbhost:5432/vault"));
        String campur = LogActivity.samarkanLog(
                "galat db Postgres://vwuser:rahasia123@dbhost:5432/vault mati");
        assertFalse(campur.contains("rahasia123"));
        assertFalse(campur.contains("vwuser"));
        assertTrue(campur.contains("Postgres://***@dbhost:5432/vault"));
        // Audit 2561: host bertitik - pola email tak lagi mendahului.
        String titik = LogActivity.samarkanLog(
                "galat db postgres://vwuser:rahasia123@db.example.com:5432/vault mati");
        assertFalse(titik.contains("rahasia123"));
        assertFalse(titik.contains("vwuser"));
        assertTrue(titik.contains("postgres://***@db.example.com:5432/vault"));
        String khusus = LogActivity.samarkanLog(
                "galat db postgres://vwuser:pa#ss@db.example.com:5432/vault mati");
        assertFalse(khusus.contains("vwuser"));
        assertFalse(khusus.contains("pa#"));
        assertTrue(khusus.contains("postgres://***@db.example.com:5432/vault"));
        assertFalse(LogActivity.adaUrlDatabase(null));
    }

    @Test
    public void samarkanLog_emailDanIpPublikTersamar() {
        String r = LogActivity.samarkanLog(
                "login gagal untuk budi.santoso@gmail.com dari 36.68.221.10");
        assertFalse(r.contains("budi.santoso@gmail.com"));
        assertFalse(r.contains("36.68.221.10"));
        assertTrue(r.contains("[email]"));
        assertTrue(r.contains("[ip-publik]"));
    }

    @Test
    public void samarkanLog_ipPrivatTetapIpPrivat() {
        String r = LogActivity.samarkanLog("request dari 192.168.1.5 port 8080");
        assertTrue(r.contains("[ip-privat]"));
        assertFalse(r.contains("192.168.1.5"));
    }

    @Test
    public void butuhSamaran_emailDanIpPublikMembukaGerbang() {
        assertTrue(LogActivity.butuhSamaran("login gagal untuk budi.santoso@gmail.com"));
        assertTrue(LogActivity.butuhSamaran("request dari 36.68.221.10 masuk"));
        assertFalse(LogActivity.butuhSamaran("versi vaultwarden 1.35.2 jalan"));
        assertFalse(LogActivity.butuhSamaran("ip aneh 999.1.1.1 bukan ip"));
    }

    @Test
    public void butuhSamaran_tokenMentahTanpaKonteksMembukaGerbang() {
        // Audit 774: samarkanLog menyamarkan bentuk token tanpa syarat, jadi
        // gerbangnya wajib mengenalnya juga — contoh tanpa konteks yang sama
        // dengan teksMiripTokenTanpaKonteksTetapDisamarkan.
        assertTrue(LogActivity.butuhSamaran(
                "proses 123456:AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789 selesai"));
        assertFalse(LogActivity.butuhSamaran("proses 123:abc singkat saja"));
    }

    @Test
    public void butuhSamaran_pathAbsolutSajaMembukaGerbang() {
        // Audit 769: samarkanLog meredaksi path tanpa syarat, jadi gerbangnya
        // wajib mengenal path juga — potongan log berisi path saja (baris
        // sertifikat/binary saat start) tak boleh lolos mentah.
        assertTrue(LogActivity.butuhSamaran(
                "[app] TLS cert: /data/user/0/com.tasirin.vaultwardenhost/files/tls/cert.pem"));
        assertTrue(LogActivity.butuhSamaran("unduh ke /storage/emulated/0/Download/x"));
        assertTrue(LogActivity.butuhSamaran("di /mnt/sdcard/cadangan"));
        // Audit 785: tiap akar terisolasi — sampel gabungan di atas memuat
        // dua akar sekaligus sehingga satu akar yang hilang tak tertangkap.
        assertTrue(LogActivity.butuhSamaran("di /mnt/cadangan saja"));
        assertTrue(LogActivity.butuhSamaran("di /sdcard/cadangan saja"));
        assertFalse(LogActivity.butuhSamaran("path relatif files/tls/cert.pem biasa"));
    }

    @Test
    public void gerbangSamaranSekaliJalan() {
        assertTrue(LogActivity.butuhSamaran("gagal kirim TOKEN=abc"));
        assertTrue(LogActivity.butuhSamaran("api.telegram.org/bot123:ABC lanjut"));
        assertTrue(LogActivity.butuhSamaran("server di 192.168.1.5:8080 jalan"));
        assertTrue(LogActivity.butuhSamaran("PIN: 1234 dibuka"));
        assertFalse(LogActivity.butuhSamaran("server jalan biasa tanpa rahasia"));
        assertTrue(LogActivity.pindaiKunciRahasia("ADMIN_TOKEN=xyz"));
        assertFalse(LogActivity.pindaiKunciRahasia("log bersih biasa"));
    }

    @Test
    public void tokenBotMentahDisamarkan() {
        String r = LogActivity.samarkanLog("gagal: https://api.telegram.org/bot123456:ABCdefGhI_JKL-mnop");
        assertFalse(r.contains("ABCdefGhI_JKL-mnop"));
        assertTrue(r.contains("***"));
    }

    @Test
    public void adminTokenEnvDisamarkan() {
        String r = LogActivity.samarkanLog("env ADMIN_TOKEN=rahasia123 lanjut");
        assertFalse(r.contains("rahasia123"));
    }

    @Test
    public void bearerDisamarkan() {
        String r = LogActivity.samarkanLog("Authorization: Bearer rahasia123");
        assertFalse(r.contains("rahasia123"));
    }

    @Test
    public void tokenMentahKonteksTelegramDisamarkan() {
        String mentah = "gagal kirim telegram 123456:AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789 lanjut";
        String r = LogActivity.samarkanLog(mentah);
        assertFalse(r.contains("AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789"));
        assertTrue(r.contains("***"));
    }

    @Test
    public void teksMiripTokenTanpaKonteksTetapDisamarkan() {
        String mentah = "proses 123456:AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789 selesai";
        String r = LogActivity.samarkanLog(mentah);
        assertFalse(r.contains("AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789"));
        assertTrue(r.contains("***:***"));
    }

    @Test
    public void kredensialMentahTelegramDisamarkan() {
        String r = LogActivity.samarkanLog("konfig tg_token=123456:ABCDEF rahasia lanjut");
        assertFalse(r.contains("123456:ABCDEF"));
        String c = LogActivity.samarkanLog("konfig tg_chat=987654 lanjut");
        assertFalse(c.contains("987654"));
        // Audit 3263: bentuk kredensial alarm_secret juga disamarkan
        // (POLA_KREDENSIAL_NILAI + BIT_ALARM di gerbangnya).
        String a = LogActivity.samarkanLog("konfig alarm_secret=rahasiaAlarm123 lanjut");
        assertFalse(a.contains("rahasiaAlarm123"));
        assertTrue(a.contains("alarm_secret=***"));
    }

    @Test
    public void sandiSpasiDisamarkanPenuh() {
        String r = LogActivity.samarkanLog("cadangan tg_pass=kunci saya 9 selesai");
        assertFalse(r.contains("kunci saya 9"));
        assertFalse(r.contains("saya 9 selesai"));
        assertTrue(r.contains("tg_pass=***"));
    }

    @Test
    public void sandiSpasiBerhentiSebelumKunciBerikut() {
        String r = LogActivity.samarkanLog("cadangan tg_pass=kunci saya DOMAIN=https://192.168.1.5:8088 selesai");
        assertFalse(r.contains("kunci saya"));
        assertTrue(r.contains("tg_pass=***"));
        assertTrue(r.contains("DOMAIN=***"));
        assertFalse(r.contains("192.168.1.5"));
    }

    @Test
    public void tokenJsonKutipTunggalDisamarkan() {
        String r = LogActivity.samarkanLog("konfig 'tg_token': '123456:ABCDEF' lanjut");
        assertFalse(r.contains("123456:ABCDEF"));
    }

    @Test
    public void domainDisamarkan() {
        String r = LogActivity.samarkanLog("env DOMAIN=https://192.168.1.5:8088 lanjut");
        assertFalse(r.contains("192.168.1.5:8088"));
        assertTrue(r.contains("DOMAIN=***"));
    }

    @Test
    public void tokenPendekTetapDisamarkan() {
        String r = LogActivity.samarkanLog("gagal: bot123456:ABCDEF123456 lanjut");
        assertFalse(r.contains("ABCDEF123456"));
        String m = LogActivity.samarkanLog("proses 123456:ABCDEF1234567890 selesai");
        assertFalse(m.contains("ABCDEF1234567890"));
    }

    @Test
    public void urlBotPendekTetapDisamarkan() {
        String r = LogActivity.samarkanLog("hubungi https://api.telegram.org/bot123:ABCDEF12 selesai");
        assertFalse(r.contains("ABCDEF12"));
    }

    @Test
    public void sidikClip_konsistenDanBeda() {
        String a = LogActivity.sidikClip("salinan log");
        String b = LogActivity.sidikClip("salinan log");
        String c = LogActivity.sidikClip("salinan lain");
        assertFalse(a.isEmpty());
        assertTrue(a.equals(b));
        assertFalse(a.equals(c));
    }

    @Test
    public void sidikClip_nullKosong() {
        assertTrue(LogActivity.sidikClip(null).isEmpty());
    }

    @Test
    public void clipPakaiWallClock_batas1982() {
        assertTrue(LogActivity.clipPakaiWallClock(400_000_000_001L));
        assertTrue(LogActivity.clipPakaiWallClock(System.currentTimeMillis()));
        assertFalse(LogActivity.clipPakaiWallClock(400_000_000_000L));
        assertFalse(LogActivity.clipPakaiWallClock(100_000_000_001L));
        assertFalse(LogActivity.clipPakaiWallClock(60_000L));
        assertFalse(LogActivity.clipPakaiWallClock(0L));
    }

    @Test
    public void sisaClipWall_stempelMasaDepanDibatasiJendela() {
        // Audit 2983: stempel wall jauh di masa depan
        // (jam dikoreksi mundur) -> sisa maksimal
        // jendela asli 30 detik, bukan bertahun-tahun.
        long jauh = System.currentTimeMillis() + 10L * 365 * 24 * 3600_000L;
        long sisa = LogActivity.sisaClipMs(jauh);
        assertTrue(sisa > 0);
        assertTrue(sisa <= LogActivity.CLIP_BERSIH_MS);
        assertEquals(0, LogActivity.sisaClipMs(
                System.currentTimeMillis() - 1000));
    }

    @Test
    public void pindaiGalatBaris_kataKunciTerpaku() {
        // Audit 2939: daftar kata penyorot galat
        // (GAGAL/ERROR/FAILED, tak peka huruf, cocok
        // sebagai awalan) kini terjaga uji.
        String g = "[tg] Backup GAGAL total";
        assertTrue(LogActivity.pindaiGalatBaris(g, 0, g.length()));
        String e1 = "error kecil di tengah";
        assertTrue(LogActivity.pindaiGalatBaris(e1, 0, e1.length()));
        String f = "request FAILED ya";
        assertTrue(LogActivity.pindaiGalatBaris(f, 0, f.length()));
        String awalan = "KEGAGALAN tercatat";
        assertTrue(LogActivity.pindaiGalatBaris(awalan, 0, awalan.length()));
        String bersih = "server jalan normal";
        assertFalse(LogActivity.pindaiGalatBaris(bersih, 0, bersih.length()));
        String potong = "GAGA";
        assertFalse(LogActivity.pindaiGalatBaris(potong, 0, potong.length()));
    }

    @Test
    public void galatDalamSpan_kataGalatMulaiDiDalamSpanCocok() {
        // Audit 3155: skenario pemicu - cari "ER" di baris
        // "ERROR": lompatan span dulu melewati cek kata
        // galat yang mulai di dalam span, baris tak
        // diwarnai galat walau mengandung ERROR.
        String baris = "ERROR koneksi putus";
        assertTrue(LogActivity.galatDalamSpan(baris, 0, 2, baris.length()));
        assertTrue(LogActivity.galatDalamSpan(baris, 0, 5, baris.length()));
        assertFalse(LogActivity.galatDalamSpan("server jalan normal", 0, 6, 19));
        assertFalse(LogActivity.galatDalamSpan("abERROR cd", 0, 2, 9));
        assertTrue(LogActivity.galatDalamSpan("abERROR cd", 2, 4, 9));
    }

    @Test
    public void sisaClip_hitungElapsedMurni() {
        assertEquals(5000, LogActivity.sisaClipMs(35000, 30000));
        assertEquals(0, LogActivity.sisaClipMs(30000, 30000));
        assertEquals(0, LogActivity.sisaClipMs(20000, 30000));
        assertEquals(0, LogActivity.sisaClipMs(0, 30000));
    }

    @Test
    public void portDanJamTakIkutDisamarkan() {
        String r = LogActivity.samarkanLog("server jalan di port 8088 jam 12:30");
        assertTrue(r.contains("8088"));
        assertTrue(r.contains("12:30"));
    }

    @Test
    public void potongEkor_pendekUtuh() {
        assertEquals("baris1\nbaris2", LogActivity.potongEkorBaris("baris1\nbaris2", 100));
        assertEquals("", LogActivity.potongEkorBaris(null, 100));
        assertEquals("", LogActivity.potongEkorBaris("isi", 0));
    }

    @Test
    public void potongEkor_jumboMulaiBatasBaris() {
        String teks = "lama1\nlama2\nbaru1\nbaru2";
        String ekor = LogActivity.potongEkorBaris(teks, 11);
        assertTrue(ekor.length() <= 11);
        assertFalse(ekor.contains("lama1"));
        assertEquals("baru2", ekor);
    }

    @Test
    public void potongEkor_tanpaBarisBaru() {
        assertEquals("cde", LogActivity.potongEkorBaris("abcde", 3));
    }

    @Test
    public void potongEkor_newlineUjungTakBikinEkorKosong() {
        assertEquals("bb", LogActivity.potongEkorBaris("aa\nbb\n", 4));
        assertEquals("ccc", LogActivity.potongEkorBaris("aaa\nbbb\nccc\n", 5));
        assertEquals("", LogActivity.potongEkorBaris("\n\n\n", 2));
    }

    @Test
    public void potongEkor_barisPertamaRaksasaTetapDibatasi() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 150; i++) {
            sb.append('a');
        }
        sb.append("\nbbbbb");
        String ekor = LogActivity.potongEkorBaris(sb.toString(), 100);
        assertTrue(ekor.length() <= 100);
        assertEquals("bbbbb", ekor);
    }

    @Test
    public void hitungBarisSertakanBarisTerakhirTanpaNewline() {
        assertEquals(2, LogActivity.hitungBaris("a\nb"));
        assertEquals(2, LogActivity.hitungBaris("a\nb\n"));
        assertEquals(0, LogActivity.hitungBaris(""));
        assertEquals(0, LogActivity.hitungBaris(null));
        assertEquals(1, LogActivity.hitungBaris("satu"));
        assertEquals(3, LogActivity.hitungBaris("a\n\nb\n"));
    }
    @Test
    public void praCekTokenMentah_longgarTapiTakPernahMiss() {
        assertTrue(LogActivity.adaBentukTokenMentah("proses 123456:ABCDEF1234567890 selesai"));
        assertTrue(LogActivity.adaBentukTokenMentah("kirim 123456:AAEcDeFgHiJkLmNoPqRsTuVwXyZ0123456789 ok"));
        assertFalse(LogActivity.adaBentukTokenMentah("server jalan di port 8088 jam 12:30"));
        assertFalse(LogActivity.adaBentukTokenMentah("server jalan di port 8088"));
        assertFalse(LogActivity.adaBentukTokenMentah("env ADMIN_TOKEN=rahasia123 lanjut"));
        assertFalse(LogActivity.adaBentukTokenMentah(null));
        assertFalse(LogActivity.adaBentukTokenMentah(""));
    }

    @Test
    public void praCekIpPrivat_longgarTapiTakPernahMiss() {
        assertTrue(LogActivity.adaIpPrivat("server di 192.168.1.5:8080 jalan"));
        assertTrue(LogActivity.adaIpPrivat("host 10.0.0.5 internal"));
        assertTrue(LogActivity.adaIpPrivat("lantai 172.16.0.9"));
        assertTrue(LogActivity.adaIpPrivat("loop 127.0.0.1:8088 lokal"));
        assertFalse(LogActivity.adaIpPrivat("server jalan biasa tanpa rahasia"));
        assertFalse(LogActivity.adaIpPrivat("nilai 10. volt"));
        assertFalse(LogActivity.adaIpPrivat(null));
    }

    @Test
    public void samaranJsonTanpaEquals_tetapJalan() {
        String r = LogActivity.samarkanLog("dump \"token\": \"rahasia123\" selesai");
        assertFalse(r.contains("rahasia123"));
        // Audit 3263: bentuk JSON alarm_secret (temuan F, perbaikan
        // Audit 3191) - kunci alarm_secret + BIT_ALARM di gerbang pola JSON.
        String alarm = LogActivity.samarkanLog(
                "dump \"alarm_secret\": \"rahasiaAlarm123\" selesai");
        assertFalse(alarm.contains("rahasiaAlarm123"));
        assertTrue(alarm.contains("\"alarm_secret\": \"***\""));
        String alarmSq = LogActivity.samarkanLog(
                "dump 'alarm_secret': 'rahasiaAlarm123' selesai");
        assertFalse(alarmSq.contains("rahasiaAlarm123"));
        assertTrue(alarmSq.contains("'alarm_secret': '***'"));
        // Audit 3296: mengunci Audit 3284 - tg_last_file dan
        // DOMAIN di pola JSON (dua bentuk kutip) plus bentuk
        // kunci=nilai tg_last_file yang perilakunya ada tapi
        // belum terkunci (cermin tes alarm_secret #3263).
        String berkas = LogActivity.samarkanLog(
                "dump \"tg_last_file\": \"BQACAgQAAxkBAAIB\" selesai");
        assertFalse(berkas.contains("BQACAgQAAxkBAAIB"));
        assertTrue(berkas.contains("\"tg_last_file\": \"***\""));
        String berkasSq = LogActivity.samarkanLog(
                "dump 'tg_last_file': 'BQACAgQAAxkBAAIB' selesai");
        assertFalse(berkasSq.contains("BQACAgQAAxkBAAIB"));
        assertTrue(berkasSq.contains("'tg_last_file': '***'"));
        String domain = LogActivity.samarkanLog(
                "dump \"DOMAIN\": \"vault.example.com\" selesai");
        assertFalse(domain.contains("vault.example.com"));
        assertTrue(domain.contains("\"DOMAIN\": \"***\""));
        String berkasEq = LogActivity.samarkanLog(
                "env tg_last_file=BQACAgQAAxkBAAIB lanjut");
        assertFalse(berkasEq.contains("BQACAgQAAxkBAAIB"));
        assertTrue(berkasEq.contains("tg_last_file=***"));
        String bersih = LogActivity.samarkanLog("server jalan di port 8088 jam 12:30");
        assertTrue(bersih.contains("12:30"));
    }
    @Test
    public void penandaClipBolehHapusAudit3482() {
        // Audit 3482: gagal baca di latar menahan
        // penanda; terbaca bukan-milik-kita atau
        // berhasil dibersihkan boleh menghapusnya.
        org.junit.Assert.assertFalse(
                LogActivity.penandaClipBolehHapus(false, false, false));
        org.junit.Assert.assertFalse(
                LogActivity.penandaClipBolehHapus(false, true, false));
        org.junit.Assert.assertTrue(
                LogActivity.penandaClipBolehHapus(true, false, false));
        org.junit.Assert.assertTrue(
                LogActivity.penandaClipBolehHapus(true, true, true));
        org.junit.Assert.assertFalse(
                LogActivity.penandaClipBolehHapus(true, true, false));
    }

    @Test
    public void samarkanLog_nilaiBerAmpersandTersamarUtuhAudit3500() {
        // Audit 3500: ekor sesudah &/;/, tak boleh bocor.
        assertEquals("admin_token=*** akhir",
                LogActivity.samarkanLog("admin_token=abcd&efghij akhir"));
        assertEquals("admin_token=*** akhir",
                LogActivity.samarkanLog("admin_token=abcd;efgh,ijkl akhir"));
        // Audit 3500: parameter berikutnya tak ikut tertelan.
        assertEquals("admin_token=***&lain=1 akhir",
                LogActivity.samarkanLog("admin_token=abcd&lain=1 akhir"));
    }

    @Test
    public void samarkanLog_adminEnvTakMenelanParameterAudit3500() {
        // Audit 3500: POLA_ADMIN_ENV jalan lebih dulu, jadi ia
        // tak boleh menelan parameter sesudah token.
        assertEquals("ADMIN_TOKEN=***&lain=1",
                LogActivity.samarkanLog("ADMIN_TOKEN=abcd&lain=1"));
        assertEquals("ADMIN_TOKEN=***",
                LogActivity.samarkanLog("ADMIN_TOKEN=abcd&efghij"));
        assertEquals("ADMIN_TOKEN=***",
                LogActivity.samarkanLog("ADMIN_TOKEN=rahasia123"));
    }

    @Test
    public void samarkanLog_tgPassBerAmpersandTersamarAudit3501() {
        // Audit 3501: bentuk query dulu lolos utuh.
        assertEquals("tg_pass=***&lain=1",
                LogActivity.samarkanLog("tg_pass=rahasia123&lain=1"));
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass=abc&def"));
        // Audit 3501: sandi berspasi tetap tersamar utuh.
        assertEquals("tg_pass=***",
                LogActivity.samarkanLog("tg_pass=sandi saya enak"));
    }

    @Test
    public void samarkanLog_jsonKutipEscapeTersamarUtuhAudit3502() {
        // Audit 3502: ekor sesudah kutip ter-escape tak bocor.
        assertEquals("{\"tg_pass\":\"***\"}",
                LogActivity.samarkanLog("{\"tg_pass\":\"abc\\\"defghij\"}"));
        assertEquals("{\"tg_pass\":\"***\",\"lain\":1}",
                LogActivity.samarkanLog("{\"tg_pass\":\"biasa\",\"lain\":1}"));
    }

    @Test
    public void catatNilaiRahasiaDariPrefsMengisiBackstopAudit3402() {
        // Audit 3402: catatNilaiRahasiaDariPrefs membaca keenam
        // Audit 3402: kunci rahasia dari prefs ke backstop nilai;
        // Audit 3402: jalur poll bot kini memanggilnya juga,
        // Audit 3402: jadi nilai telanjang dari prefs tersamar
        // Audit 3402: walau proses tak melewati onCreate mana pun.
        final java.util.Map<String, String> isi =
                new java.util.HashMap<>();
        isi.put(ServerService.KEY_ADMIN_TOKEN, "AdminTokenTelanjang1");
        isi.put(TgBackup.KEY_TG_PASS, "SandiBackupTelanjang2");
        android.content.SharedPreferences sp =
                (android.content.SharedPreferences) java.lang.reflect.Proxy
                        .newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[]{android.content
                                        .SharedPreferences.class},
                                (proxy, metode, args) -> {
                                    if ("getString".equals(metode.getName())) {
                                        String v = isi.get(args[0]);
                                        return v == null ? args[1] : v;
                                    }
                                    if ("getAll".equals(metode.getName())) {
                                        return isi;
                                    }
                                    return null;
                                });
        try {
            LogActivity.catatNilaiRahasia();
            assertEquals("x AdminTokenTelanjang1 y",
                    LogActivity.samarkanLog("x AdminTokenTelanjang1 y"));
            LogActivity.catatNilaiRahasiaDariPrefs(sp);
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x AdminTokenTelanjang1 y"));
            assertEquals("x *** y",
                    LogActivity.samarkanLog("x SandiBackupTelanjang2 y"));
            assertTrue(LogActivity.butuhSamaran(
                    "x AdminTokenTelanjang1 y"));
        } finally {
            LogActivity.catatNilaiRahasia();
        }
    }

    @Test
    public void samarkanLog_basicBearerTelanjangAudit3541() {
        // Audit 3541: Authorization Basic dan Basic/Bearer
        // Audit 3541: telanjang tersamar; kata basic biasa tak
        // Audit 3541: menelan kata pendek berikutnya.
        assertEquals("Authorization: Basic ***",
                LogActivity.samarkanLog(
                        "Authorization: Basic dXNlcjpwYXNz"));
        assertEquals("Authorization: Bearer ***",
                LogActivity.samarkanLog(
                        "Authorization: Bearer abcdefghij"));
        assertEquals("Basic ***",
                LogActivity.samarkanLog("Basic dXNlcjpwYXNz"));
        assertEquals("Bearer ***",
                LogActivity.samarkanLog("Bearer abcdefghij.klmnop"));
        assertEquals("basic auth gagal",
                LogActivity.samarkanLog("basic auth gagal"));
        assertTrue(LogActivity.butuhSamaran(
                "Authorization: Basic dXNlcjpwYXNz"));
    }

    @Test
    public void samarkanLog_kunciApiBerdampinganAudit3542() {
        // Audit 3542: dua kunci sk- berdampingan sama-sama
        // Audit 3542: tersamar (batas tak dikonsumsi), ekor
        // Audit 3542: kunci lebih panjang ikut tersamar, dan
        // Audit 3542: bentuk sk-proj-/sk-ant- dikenali.
        String kunci = "sk-" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789" + "AbCdEfG" + "HiJkLm";
        assertEquals("*** ***",
                LogActivity.samarkanLog(kunci + " " + kunci));
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + kunci + "EkorPanjang y"));
        String proj = "sk-" + "proj-" + "AbCdEfG" + "HiJkLmN"
                + "OpQrStU" + "VwXyZ12" + "3456789";
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + proj + " y"));
        String ant = "sk-" + "ant-" + "api03-" + "AbCdEfG"
                + "HiJkLmN" + "OpQrStU" + "VwXyZ12";
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + ant + " y"));
        String npm = "npm_" + "AbCdEfG" + "HiJkLmN" + "OpQrStU"
                + "VwXyZ12" + "3456789" + "AbCd";
        assertEquals("x *** y",
                LogActivity.samarkanLog("x " + npm + " y"));
    }

    @Test
    public void bagikanMasihSegarAudit3543() {
        // Audit 3543: chooser bagikan tertunda hanya segar
        // Audit 3543: 60 detik; lebih lama dari itu basi dan
        // Audit 3543: tak ditampilkan pada pembukaan berikut.
        assertTrue(LogActivity.bagikanMasihSegar(0));
        assertTrue(LogActivity.bagikanMasihSegar(60_000));
        assertFalse(LogActivity.bagikanMasihSegar(60_001));
        assertFalse(LogActivity.bagikanMasihSegar(-1));
    }

    @Test
    public void jalankanDenganResetBenderaGalatAudit3544() {
        // Audit 3544: Error maupun RuntimeException dari tugas
        // Audit 3544: latar tetap mereset bendera lalu dilempar
        // Audit 3544: ulang; tugas normal tak menyentuh reset.
        final boolean[] direset = {false};
        LogActivity.jalankanDenganResetBendera(
                () -> { }, () -> direset[0] = true);
        assertFalse(direset[0]);
        try {
            LogActivity.jalankanDenganResetBendera(
                    () -> { throw new OutOfMemoryError("uji"); },
                    () -> direset[0] = true);
            org.junit.Assert.fail("Error harus dilempar ulang");
        } catch (OutOfMemoryError diharapkan) {
            assertTrue(direset[0]);
        }
        direset[0] = false;
        try {
            LogActivity.jalankanDenganResetBendera(
                    () -> { throw new IllegalStateException("uji"); },
                    () -> direset[0] = true);
            org.junit.Assert.fail("RuntimeException harus dilempar ulang");
        } catch (IllegalStateException diharapkan) {
            assertTrue(direset[0]);
        }
    }
}
