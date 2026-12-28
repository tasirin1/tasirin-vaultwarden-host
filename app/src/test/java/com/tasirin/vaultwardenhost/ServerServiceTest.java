package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ServerServiceTest {


    @Test
    public void bolehStopSelfSesudahCekAudit3588() {
        // Audit 3588: service cek berhenti sendiri hanya
        // bila server tak jalan dan tak sedang mulai.
        assertTrue(ServerService.bolehStopSelfSesudahCek(
                false, false));
        assertFalse(ServerService.bolehStopSelfSesudahCek(
                true, false));
        assertFalse(ServerService.bolehStopSelfSesudahCek(
                false, true));
        // Audit 3725: sisa cek lain menahan stopSelf.
        assertFalse(ServerService.bolehStopSelfSesudahCek(
                false, false, 1));
        assertTrue(ServerService.bolehStopSelfSesudahCek(
                false, false, 0));
        assertFalse(ServerService.cekUpdateSedangBerjalan());
    }

    @Test
    public void healthMasihBerlakuAudit3587() {
        // Audit 3587: Stop (nomor naik / health mati)
        // membatalkan vonis health yang sedang berjalan.
        assertTrue(ServerService.healthMasihBerlaku(true, 3, 3));
        assertFalse(ServerService.healthMasihBerlaku(true, 3, 4));
        assertFalse(ServerService.healthMasihBerlaku(false, 3, 3));
    }

    @Test
    public void bacaBarisBatasAudit3586() throws Exception {
        // Audit 3586: baris normal utuh, baris raksasa null,
        // EOF bersih null, CRLF ternormalisasi.
        java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.StringReader("satu\r\ndua\n"));
        assertEquals("satu", ServerService.bacaBarisBatas(r, 4096));
        assertEquals("dua", ServerService.bacaBarisBatas(r, 4096));
        assertNull(ServerService.bacaBarisBatas(r, 4096));
        java.io.BufferedReader besar = new java.io.BufferedReader(
                new java.io.StringReader(besar3586() + "\nfatal sesudahnya\n"));
        String potong = ServerService.bacaBarisBatas(besar, 4096);
        assertTrue(potong.length() > 4096);
        assertTrue(potong.endsWith(ServerService.PENANDA_BARIS_DIPOTONG));
        assertEquals("fatal sesudahnya",
                ServerService.bacaBarisBatas(besar, 4096));
        assertNull(ServerService.bacaBarisBatas(besar, 4096));
    }

    @Test
    public void penandaStopDanTundaInstanceLama() {
        assertTrue(ServerService.restartMasihBerlaku(true, 3, 3));
        assertFalse(ServerService.restartMasihBerlaku(true, 3, 4));
        assertFalse(ServerService.restartMasihBerlaku(false, 3, 3));
        assertTrue(ServerService.startDibatalkanStop(3, 4));
        assertFalse(ServerService.startDibatalkanStop(3, 3));
        assertTrue(ServerService.bolehPosTunda(false));
        assertFalse(ServerService.bolehPosTunda(true));
    }

    @Test
    public void envWarisanBerbahayaDibuang() {
        assertTrue(ServerService.envWarisanPerluDibuang("DATABASE_URL"));
        assertTrue(ServerService.envWarisanPerluDibuang("ADMIN_TOKEN"));
        assertTrue(ServerService.envWarisanPerluDibuang("LD_PRELOAD"));
        assertTrue(ServerService.envWarisanPerluDibuang("ROCKET_PORT"));
        assertTrue(ServerService.envWarisanPerluDibuang("WEB_VAULT_FOLDER"));
        assertTrue(ServerService.envWarisanPerluDibuang("SIGNUPS_ALLOWED"));
        assertTrue(ServerService.envWarisanPerluDibuang("smtp_host"));
        assertFalse(ServerService.envWarisanPerluDibuang("PATH"));
        assertFalse(ServerService.envWarisanPerluDibuang("ANDROID_ROOT"));
        assertFalse(ServerService.envWarisanPerluDibuang("HOME"));
        assertFalse(ServerService.envWarisanPerluDibuang(null));
    }

    @Test
    public void isPortBusy_portHanyaIpv6TakMenolakAudit3584()
            throws Exception {
        // Audit 3584: pemegang [::1]:port IPv6 saja tak
        // membuat port terbaca sibuk untuk server IPv4;
        // probe isPortBusy bind loopback IPv4, bukan
        // wildcard dual-stack yang ikut menilai IPv6.
        // Audit 3584: ServerSocketChannel.open(ProtocolFamily)
        // tak ada di android.jar - pakai ServerSocket biasa
        // terikat alamat IPv6 loopback saja.
        java.net.ServerSocket kanal = null;
        try {
            kanal = new java.net.ServerSocket(0, 1,
                    java.net.InetAddress.getByName("::1"));
            assertFalse(ServerService.isPortBusy(
                    kanal.getLocalPort()));
        } catch (Exception tidakAdaIpv6) {
            // Audit 3584: mesin uji tanpa IPv6 - tak ada
            // yang bisa dibuktikan di sini.
        } finally {
            if (kanal != null) {
                kanal.close();
            }
        }
    }

    @Test
    public void isPortBusy_pemegangIpv4EksternalSpesifikAudit3662()
            throws Exception {
        // Audit 3662: pemegang satu alamat IPv4 eksternal
        // spesifik (bukan loopback/wildcard) wajib terbaca
        // sibuk - bind wildcard Rocket menabraknya.
        String eksternal = null;
        for (String alamat : ServerService.alamatProbeIpv4()) {
            if (!"127.0.0.1".equals(alamat)) {
                eksternal = alamat;
                break;
            }
        }
        if (eksternal == null) {
            return;
        }
        java.net.ServerSocket tahan = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getByName(eksternal));
        try {
            assertTrue(ServerService.isPortBusy(tahan.getLocalPort()));
        } finally {
            tahan.close();
        }
    }

    @Test
    public void klaimRestartTokenAtomikAudit3582() {
        // Audit 3582: klaim kedua untuk sidik sama kalah,
        // sesudah dibersihkan klaim berikutnya menang lagi.
        ServerService.bersihkanPenandaRestartToken();
        try {
            assertTrue(ServerService.klaimRestartToken(
                    "abc", "def", true, 1_000));
            assertFalse(ServerService.klaimRestartToken(
                    "abc", "def", true, 2_000));
            ServerService.bersihkanPenandaRestartToken();
            assertTrue(ServerService.klaimRestartToken(
                    "abc", "def", true, 3_000));
        } finally {
            ServerService.bersihkanPenandaRestartToken();
        }
    }

    @Test
    public void sapuanPlainJatuhSebarisAudit3420() {
        // Audit 3420: fallback sebaris sapuan plaintext #3268 tak
        // terkunci tes - bila terhapus tanpa sengaja, sapuan saat
        // antrean BG penuh tertelan diam-diam (regresi #3268).
        java.util.concurrent.atomic.AtomicBoolean jalan =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Runnable sapu = () -> jalan.set(true);
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        // Audit 3420: antrean menolak -> jalan sebaris + penanda.
        assertTrue(ServerService.sapuanPlainJatuhSebaris(false, sapu));
        assertTrue(jalan.get());
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains("Antrean latar penuh - sapuan plaintext"
                + " jalan sebaris."));
        // Audit 3420: sapuan yang melempar tetap ditelan (seperti
        // dulu di onCreate) dan nilai balik tetap true.
        jalan.set(false);
        assertTrue(ServerService.sapuanPlainJatuhSebaris(false,
                () -> {
                    throw new RuntimeException("sapu gagal");
                }));
        assertFalse(jalan.get());
        // Audit 3420: antrean menerima -> tak jalan sebaris, tanpa
        // penanda baru.
        jalan.set(false);
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        assertFalse(ServerService.sapuanPlainJatuhSebaris(true, sapu));
        assertFalse(jalan.get());
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertFalse(logBaru.contains("Antrean latar penuh"));
    }

    @Test
    public void startSedangBerjalanMengikutiBendera() throws Exception {
        // Audit 2778: aksesor penolakan restore/reset
        // membaca bendera episode Start yang benar.
        java.lang.reflect.Field f =
                ServerService.class.getDeclaredField("starting");
        f.setAccessible(true);
        java.util.concurrent.atomic.AtomicBoolean b =
                (java.util.concurrent.atomic.AtomicBoolean) f.get(null);
        boolean awal = b.get();
        try {
            b.set(true);
            assertTrue(ServerService.startSedangBerjalan());
            b.set(false);
            assertFalse(ServerService.startSedangBerjalan());
        } finally {
            b.set(awal);
        }
    }

    @Test
    public void perluBacaIsiCa_statSamaHanyaSebentarDipercaya() {
        assertFalse(ServerService.perluBacaIsiCa(true, 0));
        assertFalse(ServerService.perluBacaIsiCa(true,
                ServerService.CAP_CA_BACA_ISI_MAKS_MS - 1));
        assertTrue(ServerService.perluBacaIsiCa(true,
                ServerService.CAP_CA_BACA_ISI_MAKS_MS));
        assertTrue(ServerService.perluBacaIsiCa(false, 0));
    }

    @Test
    public void caUntukHealthCheck_konteksNullMengembalikanNull() {
        assertNull(ServerService.caUntukHealthCheck(null));
    }

    @Test
    public void migrasiPort_toleranSpasi() {
        assertTrue(ServerService.perluMigrasiPort(" 8080 ", false));
        assertFalse(ServerService.perluMigrasiPort(" 8088 ", false));
    }

    @Test
    public void sidikCepat_fnv1a64SesuaiReferensi() {
        org.junit.Assert.assertEquals(-3750763034362895579L, ServerService.sidikCepat(""));
        org.junit.Assert.assertEquals(-5808556873153909620L, ServerService.sidikCepat("a"));
        org.junit.Assert.assertEquals(-8370662061801826386L,
                ServerService.sidikCepat("rahasia123"));
        org.junit.Assert.assertFalse(ServerService.sidikCepat("rahasia123")
                == ServerService.sidikCepat("lain456"));
    }

    @Test
    public void sidikTokenAdmin_konsistenTanpaPlaintext() {
        String a = ServerService.sidikTokenAdmin("rahasia123");
        assertEquals(a, ServerService.sidikTokenAdmin("  rahasia123  "));
        assertFalse(a.isEmpty());
        assertFalse(a.contains("rahasia123"));
        assertFalse(a.equals(ServerService.sidikTokenAdmin("lain456")));
        // Audit 3298: pasangan sama panjang (beda isi) - mengunci
        // struktur kunci: regresi yang mengubah kunci menjadi
        // panjang-saja (mengabaikan isi) lolos tanpa pasangan ini.
        // Catatan jujur: ini mengunci struktur kunci, bukan
        // ketiadaan tabrakan FNV - pasangan bertabrakan sungguhan
        // butuh pencarian birthday (~2^32), belum dilakukan.
        assertFalse(a.equals(ServerService.sidikTokenAdmin("rahasia124")));
        assertEquals("", ServerService.sidikTokenAdmin(""));
        assertEquals("", ServerService.sidikTokenAdmin(null));
    }

    @Test
    public void tokenBerubahAudit3444() {
        // Audit 3444: sidik sama -> tak berubah, sidik
        // beda -> berubah; kosong lawan kosong bukan
        // perubahan (tak ada token di kedua sisi).
        assertFalse(ServerService.tokenBerubah("abc", "abc"));
        assertFalse(ServerService.tokenBerubah(" abc ", "abc"));
        assertFalse(ServerService.tokenBerubah("", ""));
        assertFalse(ServerService.tokenBerubah(null, ""));
        assertFalse(ServerService.tokenBerubah("", null));
        assertTrue(ServerService.tokenBerubah("abc", "def"));
        assertTrue(ServerService.tokenBerubah("abc", ""));
        assertTrue(ServerService.tokenBerubah("", "abc"));
        assertTrue(ServerService.tokenBerubah(null, "abc"));
        assertTrue(ServerService.tokenBerubah("abc", null));
    }

    @Test
    public void restartTokenBolehDimintaAudit3444() {
        // Audit 3444: gerbang cermin restartIpBolehDiminta -
        // server mati tak pernah minta; sidik sama tak minta;
        // sidik yang restart-nya sudah diminta tak minta lagi.
        assertFalse(ServerService.restartTokenBolehDiminta("abc", "def", false, ""));
        assertFalse(ServerService.restartTokenBolehDiminta("abc", "abc", true, ""));
        assertFalse(ServerService.restartTokenBolehDiminta("abc", "def", true, "abc"));
        assertFalse(ServerService.restartTokenBolehDiminta("abc", "def", true, " abc "));
        assertTrue(ServerService.restartTokenBolehDiminta("abc", "def", true, ""));
        assertTrue(ServerService.restartTokenBolehDiminta("abc", "def", true, "xyz"));
        assertTrue(ServerService.restartTokenBolehDiminta("abc", "", true, ""));
    }

    @Test
    public void restartTokenDimintaLagiSesudahPenandaDibersihkanAudit3483() {
        // Audit 3483: restart dilewati/antrean penuh dulu
        // hanya membersihkan penanda IP; penanda token yang
        // tertinggal sama dengan sidik baru menolak semua
        // tick berikut. Sesudah penanda dibersihkan ("")
        // permintaan yang sama wajib boleh lagi.
        assertFalse(ServerService.restartTokenBolehDiminta("abc", "def", true, "abc"));
        assertTrue(ServerService.restartTokenBolehDiminta("abc", "def", true, ""));
    }

    @Test
    public void startPerluRestartTokenAudit3448() {
        // Audit 3448 (Audit 3466): Start pada proses hidup
        // dulu no-op - token baru tak diterapkan. Gerbang
        // ini mengunci keputusan Start-nya: proses hidup +
        // token berubah = restart; tiga kombinasi lain =
        // tak perlu (proses mati -> Start berikut memakai
        // token baru dari bangunEnv; sidik sama -> tak ada
        // yang berubah). Jalur impor + banner sudah
        // terkunci tokenBerubah / restartTokenBolehDiminta
        // (Audit 3444) - yang baru di sini hanyalah syarat
        // "proses hidup" khas Start.
        assertTrue(ServerService.startPerluRestartToken(true, "abc", "def"));
        assertTrue(ServerService.startPerluRestartToken(true, "abc", ""));
        assertTrue(ServerService.startPerluRestartToken(true, "", "abc"));
        assertFalse(ServerService.startPerluRestartToken(true, "abc", "abc"));
        assertFalse(ServerService.startPerluRestartToken(true, "", ""));
        assertFalse(ServerService.startPerluRestartToken(true, null, ""));
        assertFalse(ServerService.startPerluRestartToken(false, "abc", "def"));
        assertFalse(ServerService.startPerluRestartToken(false, "abc", "abc"));
    }

    @Test
    public void potongPesanGalat_takBelahSurrogate() {
        assertEquals("abc", ServerService.potongPesanGalat("abcdef", 3));
        assertEquals("", ServerService.potongPesanGalat(null, 80));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 79; i++) {
            b.append('x');
        }
        b.append(Character.toChars(0x1F600)).append("ekor");
        String r = ServerService.potongPesanGalat(b.toString(), 80);
        assertEquals(79, r.length());
        assertFalse(Character.isHighSurrogate(r.charAt(r.length() - 1)));
    }

    @Test
    public void potongPesanGalat_batasNolKosong() {
        assertEquals("", ServerService.potongPesanGalat("abcdef", 0));
        assertEquals("", ServerService.potongPesanGalat("abcdef", -5));
        assertEquals("", ServerService.potongPesanGalat(null, 0));
    }

    @Test
    public void migrasiPort_hanyaSekaliUntuk8080() {
        assertTrue(ServerService.perluMigrasiPort("8080", false));
        assertFalse(ServerService.perluMigrasiPort("8080", true));
        assertFalse(ServerService.perluMigrasiPort("8088", false));
        assertFalse(ServerService.perluMigrasiPort(null, false));
        assertFalse(ServerService.perluMigrasiPort("", false));
    }

    @Test
    public void bolehBunuhBasi_lewatiSmokeTest() {
        assertTrue(ServerService.bolehBunuhBasi(
                "/data/user/0/com.tasirin.vaultwardenhost/files/bin/vaultwarden-armeabi-v7a"));
        assertFalse(ServerService.bolehBunuhBasi(
                "/data/user/0/com.tasirin.vaultwardenhost/files/bin/vaultwarden-armeabi-v7a --version"));
        assertFalse(ServerService.bolehBunuhBasi(null));
        assertFalse(ServerService.bolehBunuhBasi("/system/bin/sh"));
        assertFalse(ServerService.bolehBunuhBasi("bin/vaultwarden-tanpa-slash"));
        assertFalse(ServerService.bolehBunuhBasi("/data/app/bin/vaultwarden --version"));
    }

    @Test
    public void rentangKosong_tanpaAlokasiSubstring() {
        StringBuilder b = new StringBuilder("ab   \nxy");
        assertTrue(ServerService.rentangKosong(b, 2, 5));
        assertFalse(ServerService.rentangKosong(b, 0, 2));
        assertTrue(ServerService.rentangKosong(b, 3, 3));
    }

    @Test
    public void panicGetrandomTerdeteksiDariLogAsliStb() {
        String tail = "thread 'main' panicked at "
                + "/rustc/48a229ceaefd4985c50990b14116b6d856af0985/library/std/src/sys/random/linux.rs:127:25:\n"
                + "failed to generate random data: errno=22, flags=1";
        assertTrue(ServerService.isKernelRandomPanic(tail));
    }

    @Test
    public void formatHostUntukUrl_kurungIpv6() {
        assertEquals("192.168.1.5", ServerService.formatHostUntukUrl("192.168.1.5"));
        assertEquals("127.0.0.1", ServerService.formatHostUntukUrl(""));
        assertEquals("127.0.0.1", ServerService.formatHostUntukUrl(null));
        assertEquals("[::1]", ServerService.formatHostUntukUrl("::1"));
        assertEquals("[2001:db8::1]", ServerService.formatHostUntukUrl("2001:db8::1"));
        assertEquals("[2001:db8::1]", ServerService.formatHostUntukUrl("[2001:db8::1]"));
    }

    @Test
    public void logNormalBukanPanicKernel() {
        assertFalse(ServerService.isKernelRandomPanic("Running (PID 123)\nURL lokal: http://127.0.0.1:8088"));
        assertFalse(ServerService.isKernelRandomPanic(""));
        assertFalse(ServerService.isKernelRandomPanic(null));
    }

    @Test
    public void warningLinkerSajaBukanPanicKernel() {
        assertFalse(ServerService.isKernelRandomPanic(
                "WARNING: linker: vaultwarden-armeabi-v7a: unsupported flags DT_FLAGS_1=0x8000001"));
    }

    @Test
    public void varianPesanGetrandomTetapTerdeteksi() {
        // Audit 3562: panicked + getrandom satu baris.
        assertTrue(ServerService.isKernelRandomPanic(
                "thread 'main' panicked at getrandom failed"));
        // Audit 3562: lintas baris bukan bukti panic.
        assertFalse(ServerService.isKernelRandomPanic(
                "thread 'main' panicked at src/random.rs:10:\nfailed getrandom syscall"));
    }

    @Test
    public void penandaRestartTokenKedaluwarsaAudit3564() {
        long ttl = ServerService.TTL_PENANDA_RESTART_TOKEN_MS;
        // Audit 3564: di dalam TTL penanda menahan banjir.
        assertFalse(ServerService.penandaRestartTokenKedaluwarsa(1000, 1000));
        assertFalse(ServerService.penandaRestartTokenKedaluwarsa(
                1000, 1000 + ttl - 1));
        // Audit 3564: lewat TTL / cap tak sah = kedaluwarsa.
        assertTrue(ServerService.penandaRestartTokenKedaluwarsa(
                1000, 1000 + ttl));
        assertTrue(ServerService.penandaRestartTokenKedaluwarsa(0, 5000));
        assertTrue(ServerService.penandaRestartTokenKedaluwarsa(5000, 1000));
    }

    @Test
    public void smokeVersiLolosAudit3563() {
        // Audit 3563: versi sah + exit 0 saja yang lolos.
        assertTrue(ServerService.smokeVersiLolos("vaultwarden 1.32.0", 0));
        assertTrue(ServerService.smokeVersiLolos("1.32.0", 0));
        assertFalse(ServerService.smokeVersiLolos("vaultwarden 1.32.0", 139));
        assertFalse(ServerService.smokeVersiLolos("vaultwarden 1.32.0", -1));
        assertFalse(ServerService.smokeVersiLolos("segfault di tengah", 0));
        assertFalse(ServerService.smokeVersiLolos("", 0));
        assertFalse(ServerService.smokeVersiLolos(null, 0));
    }

    @Test
    public void barisKlasifikasiEpisodeAudit3562() {
        // Audit 3562: hanya baris episode berjalan.
        assertEquals(5, ServerService.barisKlasifikasiEpisode(105, 100, 200));
        assertEquals(200, ServerService.barisKlasifikasiEpisode(1000, 100, 200));
        assertEquals(0, ServerService.barisKlasifikasiEpisode(100, 100, 200));
        assertEquals(0, ServerService.barisKlasifikasiEpisode(90, 100, 200));
        assertEquals(10, ServerService.barisKlasifikasiEpisode(10, -5, 200));
        assertEquals(0, ServerService.barisKlasifikasiEpisode(10, 0, 0));
    }

    @Test
    public void gagalTicketerTlsTerdeteksiSebagaiPanicKernel() {
        String tail = "Error: Rocket.\n[CAUSE] Bind(\n    Custom {\n"
                + "        kind: Other,\n"
                + "        error: \"bad TLS ticketer: failed to get random bytes\",\n"
                + "    },\n)";
        assertTrue(ServerService.isKernelRandomPanic(tail));
    }

    @Test
    public void varianPesanTicketerTetapTerdeteksi() {
        assertTrue(ServerService.isKernelRandomPanic(
                "bad TLS ticketer: failed to get random bytes"));
        assertFalse(ServerService.isKernelRandomPanic(
                "failed to get random bytes"));
        assertFalse(ServerService.isKernelRandomPanic(
                "nama pengguna: failed to generate random data"));
        assertFalse(ServerService.portDirebut(
                "nama organisasi: address already in use"));
        assertTrue(ServerService.portDirebut(
                "Error: Rocket failed to launch\n"
                        + "[CAUSE] Bind(\n"
                        + "error: \"Address already in use (os error 98)\""));
    }

    @Test
    public void noiseLinkerTerdeteksi() {
        assertTrue(ServerService.isNoiseLinker(
                "WARNING: linker: vaultwarden-armeabi-v7a: unsupported flags DT_FLAGS_1=0x8000001"));
        assertTrue(ServerService.isNoiseLinker(
                "  WARNING: linker: libfoo.so: unsupported flags DT_FLAGS_1=0x1"));
    }

    @Test
    public void barisBiasaBukanNoiseLinker() {
        assertFalse(ServerService.isNoiseLinker("vaultwarden 1.37.3"));
        assertFalse(ServerService.isNoiseLinker("failed to get random bytes"));
        assertFalse(ServerService.isNoiseLinker(""));
        assertFalse(ServerService.isNoiseLinker(null));
    }

    @Test
    public void refreshPatchDiperlukanBilaKosongAtauLama() {
        assertTrue(ServerService.perluRefreshPatch(null));
        assertTrue(ServerService.perluRefreshPatch(""));
        assertTrue(ServerService.perluRefreshPatch("1"));
        assertTrue(ServerService.perluRefreshPatch("2"));
    }

    @Test
    public void refreshPatchTidakDiperlukanBilaSudahTerkini() {
        assertFalse(ServerService.perluRefreshPatch(
                String.valueOf(ServerService.BIN_PATCH_REV)));
    }

    @Test
    public void saranCrashExit9MenyebutRamPenuh() {
        String saran = ServerService.saranCrash(9);
        assertTrue(saran.contains("RAM"));
        assertTrue(saran.contains("reboot"));
    }

    @Test
    public void saranCrashExitLainKosong() {
        assertEquals("", ServerService.saranCrash(0));
        assertEquals("", ServerService.saranCrash(1));
        assertEquals("", ServerService.saranCrash(101));
    }

    @Test
    public void catatLogNaikkanVersi() {
        long sebelum = ServerService.logVersion();
        ServerService.catatLog("uji baris");
        long sesudahTulis = ServerService.logVersion();
        assertTrue(sesudahTulis > sebelum);
        ServerService.catatLog(null);
        assertEquals(sesudahTulis, ServerService.logVersion());
    }

    @Test
    public void outputVersionNormalBukanPanic() {
        assertFalse(ServerService.isKernelRandomPanic("vaultwarden 1.29.2"));
        assertFalse(ServerService.isKernelRandomPanic("vaultwarden 1.37.3\n"));
    }

    @Test
    public void sehatBilaAliveAtauConfig200() {
        assertTrue(ServerService.sehatDariKode(200, -1));
        assertTrue(ServerService.sehatDariKode(500, 200));
        assertTrue(ServerService.sehatDariKode(-1, 200));
        assertTrue(ServerService.sehatDariKode(200, 200));
    }

    @Test
    public void beriKesempatanTcp_hanyaSatuTick() {
        // Audit 2773: TCP tersambung hanya membeli satu tick
        // kesempatan kedua; tick berikutnya restart berjalan.
        org.junit.Assert.assertTrue(ServerService.beriKesempatanTcp(0));
        org.junit.Assert.assertTrue(ServerService.beriKesempatanTcp(1));
        org.junit.Assert.assertFalse(ServerService.beriKesempatanTcp(2));
        org.junit.Assert.assertFalse(ServerService.beriKesempatanTcp(3));
        org.junit.Assert.assertEquals(1, ServerService.BATAS_KESEMPATAN_TCP);
    }

@Test
    public void perbaruiPenghitungHealth_berselangSelingTidakSalingMenolkan() {
        // Audit 1698: urutan mode tak-sehat bergantian tidak
        // boleh menghapus hitungan mode sebelahnya.
        int[] p = ServerService.perbaruiPenghitungHealth(2, 0, 0, 0);
        p = ServerService.perbaruiPenghitungHealth(1, p[0], p[1], p[2]);
        assertEquals(1, p[2]);
        p = ServerService.perbaruiPenghitungHealth(2, p[0], p[1], p[2]);
        assertEquals(1, p[2]);
        p = ServerService.perbaruiPenghitungHealth(1, p[0], p[1], p[2]);
        assertEquals(2, p[2]);
        // Hanya sehat penuh yang menolkan semuanya.
        p = ServerService.perbaruiPenghitungHealth(0, p[0], p[1], p[2]);
        assertEquals(0, p[0]);
        assertEquals(0, p[1]);
        assertEquals(0, p[2]);
        // Mode tunggal: config menumpuk, tak-merespon menahan.
        p = ServerService.perbaruiPenghitungHealth(1, 0, 0, 9);
        assertEquals(10, p[2]);
        p = ServerService.perbaruiPenghitungHealth(2, 3, 2, 4);
        assertEquals(3, p[0]);
        assertEquals(4, p[2]);
    }

    @Test
    public void configSajaSehatHanyaSaatAlive5xx() {
        assertTrue(ServerService.aliveRusakTapiConfigSehat(500, 200));
        assertTrue(ServerService.aliveRusakTapiConfigSehat(503, 200));
        assertFalse(ServerService.aliveRusakTapiConfigSehat(200, 200));
        assertFalse(ServerService.aliveRusakTapiConfigSehat(-1, 200));
        assertFalse(ServerService.aliveRusakTapiConfigSehat(500, 500));
        assertFalse(ServerService.aliveRusakTapiConfigSehat(500, -1));
        assertFalse(ServerService.aliveRusakTapiConfigSehat(404, 200));
    }

    @Test
    public void tidakSehatBilaKeduanyaGagal() {
        assertFalse(ServerService.sehatDariKode(-1, -1));
        assertFalse(ServerService.sehatDariKode(500, 500));
        assertFalse(ServerService.sehatDariKode(500, -1));
        assertFalse(ServerService.sehatDariKode(-1, 500));
    }

    @Test
    public void dataDirAmanTolakRootStorage() {
        assertFalse(ServerService.dataDirAman("/sdcard"));
        assertFalse(ServerService.dataDirAman("/sdcard/"));
        assertFalse(ServerService.dataDirAman("/storage/emulated/0"));
        assertFalse(ServerService.dataDirAman("/storage/emulated/0/"));
        assertFalse(ServerService.dataDirAman("/storage/emulated"));
        assertFalse(ServerService.dataDirAman("/storage/sdcard0"));
        assertFalse(ServerService.dataDirAman("/mnt/sdcard"));
        assertFalse(ServerService.dataDirAman("/mnt/media_rw"));
        assertFalse(ServerService.dataDirAman("/mnt/runtime"));
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/storage/emulated/0/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/mnt/media_rw/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/mnt/runtime/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/storage/self/primary/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/data/data/com.lain/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/data/user/0/com.lain/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/data/data/com.tasirin.vaultwardenhost/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/data/user/0/com.tasirin.vaultwardenhost/vaultwarden"));
    }

    @Test
    public void dataDirAmanTolakPathTerlaluPanjang() {
        StringBuilder sb = new StringBuilder("/sdcard");
        while (sb.length() <= 512) {
            sb.append("/vaultwarden");
        }
        assertFalse(ServerService.dataDirAman(sb.toString()));
        String segmen = new String(new char[256]).replace("\0", "a");
        assertFalse(ServerService.dataDirAman("/sdcard/" + segmen));
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
    }

    @Test
    public void dataDirAmanTolakSegmenMultibyte255Byte() {

        StringBuilder emoji = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            emoji.append("\uD83D\uDE00");
        }
        assertFalse(ServerService.dataDirAman("/sdcard/" + emoji.toString()));
        assertTrue(ServerService.dataDirAman("/sdcard/vault\u00E9warden"));
    }

    @Test
    public void dataDirAmanTolakKontrolDanFormatTakTerlihat() {
        assertFalse(ServerService.dataDirAman("/sdcard/vault\u202Ewarden"));
        assertFalse(ServerService.dataDirAman("/sdcard/vault\u200Bwarden"));
        assertFalse(ServerService.dataDirAman("/sdcard/vault\uFEFFwarden"));
        assertFalse(ServerService.dataDirAman("/sdcard/vault\u0007warden"));
        assertFalse(ServerService.dataDirAman("/sdcard/vault\u007Fwarden"));
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
    }

    @Test
    public void dataDirAmanTolakKomaKurawalUntukRocketTls() {
        assertFalse(ServerService.dataDirAman("/sdcard/a,b/c"));
        assertFalse(ServerService.dataDirAman("/sdcard/a{b/c"));
        assertFalse(ServerService.dataDirAman("/sdcard/a}b/c"));
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
    }

    @Test
    public void kutipRocketEscapeBackslashDanKutip() {
        assertEquals("", ServerService.kutipRocket(null));
        assertEquals("/sdcard/vaultwarden", ServerService.kutipRocket("/sdcard/vaultwarden"));
        assertEquals("a\\\\b", ServerService.kutipRocket("a\\b"));
        assertEquals("a\\\"b", ServerService.kutipRocket("a\"b"));
    }

    @Test
    public void dataDirAmanTolakTraversalDanSistem() {
        assertFalse(ServerService.dataDirAman("/sdcard/../data"));
        assertFalse(ServerService.dataDirAman("/sdcard/vaultwarden/../../etc"));
        assertFalse(ServerService.dataDirAman("/data/"));
        assertFalse(ServerService.dataDirAman("/system/"));
        assertFalse(ServerService.dataDirAman("/system/fonts"));
        assertFalse(ServerService.dataDirAman("/vendor"));
        assertFalse(ServerService.dataDirAman("/proc/self"));
        assertFalse(ServerService.dataDirAman("/sys/kernel"));
        assertFalse(ServerService.dataDirAman("/dev/null"));
        assertFalse(ServerService.dataDirAman("/data/local/tmp"));
        assertFalse(ServerService.dataDirAman("/sdcard//vaultwarden"));
        assertFalse(ServerService.dataDirAman("/sdcard/./vaultwarden"));
        assertTrue(ServerService.dataDirAman("/sdcard/my..folder"));
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/storage/emulated/0/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/data/data/com.tasirin.vaultwardenhost/files"));
        assertTrue(ServerService.dataDirAman("/data/user/0/com.tasirin.vaultwardenhost/files"));
    }

    @Test
    public void dataDirAmanTolakKutipDanRoot() {
        assertTrue(ServerService.dataDirAman("/sdcard/vaultwarden"));
        assertTrue(ServerService.dataDirAman("/storage/emulated/0/vaultwarden"));
        assertFalse(ServerService.dataDirAman(null));
        assertFalse(ServerService.dataDirAman(""));
        assertFalse(ServerService.dataDirAman("sdcard/vaultwarden"));
        assertFalse(ServerService.dataDirAman("/sdcard/a\"b"));
        assertFalse(ServerService.dataDirAman("/"));
        assertFalse(ServerService.dataDirAman("/system"));
        assertEquals(ServerService.dataDirBawaanSegar(),
                ServerService.amankanDataDir("/sdcard/a\"b"));
    }

    @Test
    public void databaseUrlValidHanyaPostgresMysql() {
        assertTrue(ServerService.databaseUrlValid("postgres://user:pass@host:5432/db"));
        assertTrue(ServerService.databaseUrlValid("postgresql://user:pass@host:5432/db"));
        assertTrue(ServerService.databaseUrlValid("mysql://user:pass@host:3306/db"));
        assertFalse(ServerService.databaseUrlValid(null));
        assertFalse(ServerService.databaseUrlValid(""));
        assertFalse(ServerService.databaseUrlValid("sqlite://db.sqlite3"));
        assertFalse(ServerService.databaseUrlValid("postgres://"));
        assertFalse(ServerService.databaseUrlValid("postgres://a b"));
        assertFalse(ServerService.databaseUrlValid("https://host/db"));
        // Audit 2785: tanpa pengguna, host, dan nama db harus ditolak.
        assertFalse(ServerService.databaseUrlValid("postgres://abc"));
        assertFalse(ServerService.databaseUrlValid("postgres://host/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user@host"));
        assertFalse(ServerService.databaseUrlValid("postgres://user@host/"));
        assertTrue(ServerService.databaseUrlValid("postgres://user@host:5432/db?sslmode=require"));
    }

    @Test
    public void databaseUrlValidBatasSisaDanTrim() {
        assertFalse(ServerService.databaseUrlValid("postgres://a"));
        assertFalse(ServerService.databaseUrlValid("postgres://ab"));
        assertFalse(ServerService.databaseUrlValid("mysql://ab"));
        assertTrue(ServerService.databaseUrlValid("postgres://a@b:1/c"));
        assertTrue(ServerService.databaseUrlValid("  postgres://a@b:1/c  "));
    }

    @Test
    public void databaseUrlValidTolakKarakterKontrolDanKutip() {
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa\"ss@host:5432/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa'ss@host:5432/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa\nss@host:5432/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa\tss@host:5432/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa\u0001ss@host:5432/db"));
        assertFalse(ServerService.databaseUrlValid("postgres://user:pa\u007Fss@host:5432/db"));
        assertTrue(ServerService.databaseUrlValid("postgres://user:p_ss-w0rd@host:5432/db"));
    }

    @Test
    public void sidikDatabaseUrlStabilDanBedakanIsi() {
        assertEquals("", ServerService.sidikDatabaseUrl(null));
        assertEquals("", ServerService.sidikDatabaseUrl(""));
        assertEquals("", ServerService.sidikDatabaseUrl("   "));
        String a = ServerService.sidikDatabaseUrl("postgres://user:pass@host:5432/db");
        assertFalse(a.isEmpty());
        assertEquals(a, ServerService.sidikDatabaseUrl("postgres://user:pass@host:5432/db"));
        assertEquals(a, ServerService.sidikDatabaseUrl("  postgres://user:pass@host:5432/db  "));
        assertFalse(a.equals(ServerService.sidikDatabaseUrl("postgres://user:lain@host:5432/db")));
        assertFalse(a.equals(ServerService.sidikDatabaseUrl("mysql://user:pass@host:3306/db")));
    }

    @Test
    public void dataDirBawaanSegarTakKosongDanStabil() {

        String a = ServerService.dataDirBawaanSegar();
        assertNotNull(a);
        assertFalse(a.trim().isEmpty());
        assertTrue(a.endsWith("vaultwarden"));
        assertTrue(a.contains("Android/data/com.tasirin.vaultwardenhost/files/vaultwarden"));
        assertEquals(a, ServerService.dataDirBawaanSegar());
    }

    @Test
    public void peringkatAntarmuka_lanDiAtasSelulerDanVpn() {
        assertTrue(ServerService.peringkatAntarmuka("wlan0")
                < ServerService.peringkatAntarmuka("rmnet_data0"));
        assertTrue(ServerService.peringkatAntarmuka("eth0")
                < ServerService.peringkatAntarmuka("tun0"));
        assertTrue(ServerService.peringkatAntarmuka("rmnet0")
                < ServerService.peringkatAntarmuka("tun0"));
        assertEquals(0, ServerService.peringkatAntarmuka("wlan1"));
        assertEquals(3, ServerService.peringkatAntarmuka("wg0"));
        assertEquals(3, ServerService.peringkatAntarmuka(null));
    }

    @Test
    public void bakNamaSah_hanyaNamaKelolaAplikasi() {
        String[] data = {"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm"};
        assertTrue(ServerService.bakNamaSah("db.sqlite3", data));
        assertTrue(ServerService.bakNamaSah("db.sqlite3-wal", data));
        assertFalse(ServerService.bakNamaSah("cadangan-manual", data));
        assertFalse(ServerService.bakNamaSah("db.sqlite3.bak", data));
        assertFalse(ServerService.bakNamaSah("", data));
        assertFalse(ServerService.bakNamaSah(null, data));
        assertFalse(ServerService.bakNamaSah("db.sqlite3", null));
    }

    @Test
    public void konstantaPortDefaultDijepitLiteral() {
        assertEquals("8088", ServerService.DEFAULT_PORT);
    }

    @Test
    public void normalisasiPortRusakJatuhKeDefault() {
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort(null));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort(""));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("abc"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("0"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("80"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("443"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("1023"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("99999"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("12.5"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("99999999"));
        assertEquals(ServerService.DEFAULT_PORT, ServerService.normalisasiPort("0x50"));
        assertEquals("1024", ServerService.normalisasiPort("1024"));
        assertEquals("8088", ServerService.normalisasiPort("8088"));
        assertEquals("8088", ServerService.normalisasiPort(" 8088 "));
        assertEquals("8088", ServerService.normalisasiPort("+8088"));
    }

    @Test
    public void portTampakAngka_hanyaDeretAngkaBersih() {
        assertTrue(ServerService.portTampakAngka("8088"));
        assertTrue(ServerService.portTampakAngka("+8088"));
        assertFalse(ServerService.portTampakAngka("8a88"));
        assertFalse(ServerService.portTampakAngka(""));
        assertFalse(ServerService.portTampakAngka(null));
        assertFalse(ServerService.portTampakAngka("1234567"));
    }

    @Test
    public void portLoopback_tolakKorupTanpaLempar() {

        String dulu = ServerService.runningPort;
        try {
            ServerService.runningPort = "8088";
            assertEquals(8088, new ServerService().portLoopback());
            ServerService.runningPort = "abc";
            assertEquals(-1, new ServerService().portLoopback());
            ServerService.runningPort = "80";
            assertEquals(80, new ServerService().portLoopback());
        } finally {
            ServerService.runningPort = dulu;
        }
    }

    @Test
    public void dataDirKanonisTolakSistemDanTerimaBiasa() throws Exception {
        assertFalse(ServerService.dataDirKanonisAman(null));
        assertFalse(ServerService.dataDirKanonisAman("/data"));
        assertFalse(ServerService.dataDirKanonisAman("/system/fonts"));
        java.io.File biasa = new java.io.File(
                System.getProperty("java.io.tmpdir"), "uji-kanon-" + System.nanoTime());
        assertTrue(ServerService.dataDirKanonisAman(biasa.getAbsolutePath()));
    }

    @Test
    public void dataDirKanonikTetap_lolosBilaTakBerubah() throws Exception {
        // Audit 3364: kanonik tercatat yang tak berubah lolos;
        // null, jalur sistem, dan catatan bukan-kanonik ditolak
        // fail-closed (catatan ber-slash akhir bukan bentuk
        // kanonik - di produksi catatan selalu kanonik).
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3364a").toFile();
        java.io.File biasa = new java.io.File(dir, "vaultwarden");
        assertTrue(biasa.mkdir());
        String kanon = biasa.getCanonicalPath();
        assertTrue(ServerService.dataDirKanonikTetap(kanon));
        assertFalse(ServerService.dataDirKanonikTetap(null));
        assertFalse(ServerService.dataDirKanonikTetap("/data"));
        assertFalse(ServerService.dataDirKanonikTetap(kanon + "/"));
    }

    @Test
    public void dataDirKanonikTetap_tolakBilaFolderDigantiSymlink() throws Exception {
        // Audit 3364: simulasi serangan issue - folder data
        // diganti symlink ke target lain selama unduh binary.
        // Cek lama (dataDirKanonisAman) tetap lolos karena
        // targetnya juga aman; cek baru menolak karena kanonik
        // berubah dari yang tercatat.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3364b").toFile();
        java.io.File asli = new java.io.File(dir, "vaultwarden");
        java.io.File target = new java.io.File(dir, "target-asing");
        assertTrue(asli.mkdir());
        assertTrue(target.mkdir());
        String tercatat = asli.getCanonicalPath();
        assertTrue(ServerService.dataDirKanonikTetap(tercatat));
        assertTrue(asli.delete());
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(asli.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        assertTrue(ServerService.dataDirKanonisAman(tercatat));
        assertFalse(ServerService.dataDirKanonikTetap(tercatat));
    }

    @Test
    public void saranLoginKredensialSalah() {
        String s = ServerService.saranLoginUntukBaris(
                "POST /identity/connect/token => 400, Invalid username or password");
        assertTrue(s != null && s.startsWith("[login]"));
    }

    @Test
    public void saranLoginTlsMenyebutInstallCa() {
        String s = ServerService.saranLoginUntukBaris(
                "tls handshake failed: certificate unknown");
        assertTrue(s != null && s.contains("Install Cert"));
    }

    @Test
    public void saranLoginTlsSelaluHttpsTakSebutHttp() {
        String s = ServerService.saranLoginUntukBaris(
                "ssl handshake failure: alert unknown");
        assertTrue(s != null && s.contains("Install Cert"));
        assertTrue(!s.contains("http://"));
    }

    @Test
    public void saranLogin2fa() {
        String s = ServerService.saranLoginUntukBaris("two-factor required 2fa totp");
        assertTrue(s != null && s.contains("2FA"));
    }

    @Test
    public void hintLoginUntukBarisAudit3443() {
        // Audit 3443: pemicu laporan - satu GET tanpa
        // login tak boleh menanam hint 2FA palsu.
        assertNull(ServerService.hintLoginUntukBaris(
                "GET /api/two-factor", "GET /api/two-factor"));
        assertNull(ServerService.hintLoginUntukBaris(
                "GET /api/two-factor?x=1 HTTP/1.1", "GET /api/two-factor?x=1 HTTP/1.1"));
        assertNull(ServerService.hintLoginUntukBaris(
                "   >> Matched: (login) POST /identity/connect/token",
                "   >> Matched: (login) POST /identity/connect/token"));
        // Audit 3443: baris yang sama, dibaca classifier
        // saja, MASIH mengembalikan hint - yang berubah
        // adalah batas pumpOutput (gema bukan bukti).
        // Tes saranLoginKredensialSalah di atas sengaja
        // TIDAK diubah: ia mengunci classifier, bukan
        // batas kepercayaan barisnya.
        assertTrue(ServerService.saranLoginUntukBaris(
                "POST /identity/connect/token => 400, Invalid username or password") != null);
        assertNull(ServerService.hintLoginUntukBaris(
                "POST /identity/connect/token => 400, Invalid username or password",
                "POST /identity/connect/token => 400, Invalid username or password"));
        // Audit 3443: kontrol - baris bukan gema tetap
        // diklasifikasi seperti dulu.
        String dua = ServerService.hintLoginUntukBaris(
                "two-factor required 2fa totp", "two-factor required 2fa totp");
        assertTrue(dua != null && dua.contains("2FA"));
        String tls = ServerService.hintLoginUntukBaris(
                "tls handshake failed: certificate unknown",
                "tls handshake failed: certificate unknown");
        assertTrue(tls != null && tls.contains("Install Cert"));
        // Audit 3443: klasifikasi membaca versi tersamar,
        // bukan mentah - pemicu yang tersamar hilang.
        assertNull(ServerService.hintLoginUntukBaris(
                "two-factor required 2fa totp", "<redacted>"));
        assertNull(ServerService.hintLoginUntukBaris(null, null));
        assertNull(ServerService.hintLoginUntukBaris("", ""));
        assertNull(ServerService.hintLoginUntukBaris("Rocket has launched", null));
    }

    @Test
    public void saranLoginAbaikanLoopback() {

        assertNull(ServerService.saranLoginUntukBaris(
                "tls handshake with 127.0.0.1 failed: certificate unknown"));
        assertNull(ServerService.saranLoginUntukBaris(
                "TLS handshake failed with localhost: alert unknown"));
    }

    @Test
    public void saranLoginNullUntukBarisBiasa() {
        assertNull(ServerService.saranLoginUntukBaris("Rocket has launched"));
        assertNull(ServerService.saranLoginUntukBaris(null));
        assertNull(ServerService.saranLoginUntukBaris(""));
    }

    @Test
    public void minatLoginSekaliJalan() {
        assertTrue(ServerService.minatLogin("Invalid username or password"));
        assertTrue(ServerService.minatLogin("POST /identity/connect/token => 401"));
        assertTrue(ServerService.minatLogin("TWO-FACTOR required"));
        assertTrue(ServerService.minatLogin("need totp code"));
        assertTrue(ServerService.minatLogin("TLS handshake failed"));
        assertTrue(ServerService.minatLogin("ssl alert unknown"));
        assertTrue(ServerService.minatLogin("Certificate verify failed"));
        assertTrue(ServerService.minatLogin("WRONG PASSWORD"));
        assertFalse(ServerService.minatLogin("Rocket has launched"));
        assertFalse(ServerService.minatLogin("GET /alive 200 OK"));
        assertFalse(ServerService.minatLogin(null));
        assertFalse(ServerService.minatLogin(""));
    }

    @Test
    public void throttleHintLogin60Detik() {
        assertTrue(ServerService.bolehHintLogin(61000, 0));
        assertFalse(ServerService.bolehHintLogin(59000, 0));
    }

    @Test
    public void throttlePindaiLogin10Detik() {
        assertTrue(ServerService.bolehPindaiLogin(11000, 0));
        assertFalse(ServerService.bolehPindaiLogin(9000, 0));
        assertEquals(10000, ServerService.LOGIN_PINDAI_JEDA_MS);
    }

    @Test
    public void panduanLoginMemuatUrlDanAkun() {
        java.util.List<String> p1 = ServerService.panduanLoginBitwarden("8088", "192.168.1.5");
        assertEquals(3, p1.size());
        assertTrue(p1.get(0).contains("https://192.168.1.5:8088"));
        assertTrue(p1.get(1).contains("HTTPS WAJIB"));
        assertTrue(p1.get(2).contains("Create Account"));

        java.util.List<String> p2 = ServerService.panduanLoginBitwarden("", null);
        assertEquals(3, p2.size());
        assertTrue(p2.get(0).contains("https://<IP-STB>:" + ServerService.DEFAULT_PORT));
    }

    @Test
    public void ringkasKodeTampilKodeAtauAlasan() {
        assertEquals("200", ServerService.ringkasKode(200, ""));
        assertEquals("500", ServerService.ringkasKode(500, "x"));
        assertEquals("dilewati", ServerService.ringkasKode(-2, ""));
        assertTrue(ServerService.ringkasKode(-1, "").contains("tak tersambung"));
        assertTrue(ServerService.ringkasKode(-1, "SSLHandshakeException").contains("SSLHandshakeException"));
    }

    @Test
    public void ipv6Tersedia_tidakMelemparDanPortBebasBisaBind() throws Exception {
        // Audit 2775: cek struktural tak boleh melempar, dan
        // port yang baru dilepas harus terbaca bisa di-bind.
        ServerService.ipv6Tersedia();
        int bebas;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            bebas = s.getLocalPort();
        }
        assertTrue(ServerService.bisaBind("0.0.0.0", bebas));
    }

    @Test
    public void probeBolehDilewati_hanyaCapSamaPersisDanTakKosong() {
        // Audit 2776: lewati probe hanya bila cap berkas sama
        // persis dengan cap probe sukses terakhir.
        assertTrue(ServerService.probeBolehDilewati("a|1|2|-", "a|1|2|-"));
        assertTrue(!ServerService.probeBolehDilewati("a|1|3|-", "a|1|2|-"));
        assertTrue(!ServerService.probeBolehDilewati("", ""));
        assertTrue(!ServerService.probeBolehDilewati(null, "a|1|2|-"));
        assertTrue(!ServerService.probeBolehDilewati("a|1|2|-", null));
    }

    @Test
    public void folderDiStorageBersama_klasifikasi() {
        // Audit 2781: volume bersama dikenali, area privat tidak.
        assertTrue(ServerService.folderDiStorageBersama("/sdcard/vaultwarden"));
        assertTrue(ServerService.folderDiStorageBersama("/sdcard"));
        assertTrue(ServerService.folderDiStorageBersama("/storage/emulated/0/vw"));
        // Audit 2796: awalan /mnt/... ikut volume bersama.
        assertTrue(ServerService.folderDiStorageBersama("/mnt/sdcard/vaultwarden"));
        assertTrue(ServerService.folderDiStorageBersama("/mnt/media_rw/sdcard/vw"));
        assertTrue(!ServerService.folderDiStorageBersama(
                "/mnt/sdcard/Android/data/com.tasirin.vaultwardenhost/files/vw"));
        assertTrue(!ServerService.folderDiStorageBersama(
                "/storage/emulated/0/Android/data/com.tasirin.vaultwardenhost/files/vaultwarden"));
        assertTrue(!ServerService.folderDiStorageBersama("/data/data/com.tasirin.vaultwardenhost/files"));
        assertTrue(!ServerService.folderDiStorageBersama(null));
        assertTrue(!ServerService.folderDiStorageBersama(""));
    }

    @Test
    public void portTakValid_dianggapSibuk() {
        assertTrue(ServerService.isPortBusy(0));
        assertTrue(ServerService.isPortBusy(-1));
        assertTrue(ServerService.isPortBusy(99999));
    }

    @Test
    public void portUlangPerluBatal_hanyaBilaPortSamaDanBebas() {
        // Audit 3335: start hanya bila port prefs saat ini
        // sama dengan port yang dicek DAN port itu bebas.
        assertFalse(ServerService.portUlangPerluBatal(8088, 8088, false));
        assertTrue(ServerService.portUlangPerluBatal(8088, 9090, false));
        assertTrue(ServerService.portUlangPerluBatal(8088, 8088, true));
        assertTrue(ServerService.portUlangPerluBatal(8088, 9090, true));
    }

    @Test
    public void portUlangPerluBatal_komposisiDenganIsPortBusy() throws Exception {
        // Audit 3335: komposisi yang dipakai ui.post -
        // port ditahan terbaca sibuk lalu batal, port bebas
        // yang tak berubah lolos.
        java.net.ServerSocket tahan = new java.net.ServerSocket(0);
        try {
            int portDitahan = tahan.getLocalPort();
            assertTrue(ServerService.portUlangPerluBatal(portDitahan, portDitahan,
                    ServerService.isPortBusy(portDitahan)));
        } finally {
            tahan.close();
        }
        int bebas;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            bebas = s.getLocalPort();
        }
        assertFalse(ServerService.portUlangPerluBatal(bebas, bebas,
                ServerService.isPortBusy(bebas)));
    }

    @Test
    public void portStartPerluBatal_vonisCekUlangSebelumPbStart() {
        // Audit 3366: vonis yang dipakai jalankanProses tepat
        // sebelum pb.start() - komposisi yang sama dengan
        // portUlangPerluBatal #3335, kini dipakai di berkas ini.
        assertFalse(ServerService.portStartPerluBatal(8088, 8088, false));
        assertTrue(ServerService.portStartPerluBatal(8088, 9090, false));
        assertTrue(ServerService.portStartPerluBatal(8088, 8088, true));
        assertTrue(ServerService.portStartPerluBatal(8088, 9090, true));
    }

    @Test
    public void portStartPerluBatal_komposisiDenganIsPortBusy() throws Exception {
        // Audit 3366: komposisi yang dipakai jalankanProses -
        // port ditahan terbaca sibuk lalu batal, port bebas
        // yang tak berubah lolos.
        java.net.ServerSocket tahan = new java.net.ServerSocket(0);
        try {
            int portDitahan = tahan.getLocalPort();
            assertTrue(ServerService.portStartPerluBatal(portDitahan, portDitahan,
                    ServerService.isPortBusy(portDitahan)));
        } finally {
            tahan.close();
        }
        int bebas;
        try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
            bebas = s.getLocalPort();
        }
        assertFalse(ServerService.portStartPerluBatal(bebas, bebas,
                ServerService.isPortBusy(bebas)));
    }

    @Test
    public void portPrefsInt_bacaPrefsSaatIni() {
        // Audit 3335: helper bersama baca port prefs saat
        // ini - SharedPreferences dipalsukan lewat Proxy
        // (antarmuka Android; pemanggilan dicegat handler,
        // kode stub tak pernah tersentuh).
        assertEquals(9090, ServerService.portPrefsInt(prefsDenganPort("9090")));
        assertEquals(8088, ServerService.portPrefsInt(prefsDenganPort("abc")));
        assertEquals(8088, ServerService.portPrefsInt(prefsDenganPort("80")));
        assertEquals(8088, ServerService.portPrefsInt(prefsDenganPort(null)));
        assertEquals(8088, ServerService.portPrefsInt(null));
    }

    private static android.content.SharedPreferences prefsDenganPort(final String port) {
        return (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                ServerServiceTest.class.getClassLoader(),
                new Class[]{android.content.SharedPreferences.class},
                (proxy, method, args) -> {
                    if ("getString".equals(method.getName())) {
                        return port;
                    }
                    if ("contains".equals(method.getName())) {
                        return true;
                    }
                    if ("getAll".equals(method.getName())) {
                        return java.util.Collections.emptyMap();
                    }
                    return null;
                });
    }

    @Test
    public void portDirebut_kenaliBindGagal() {
        assertTrue(ServerService.portDirebut("Rocket failed to bind: Address already in use (os error 98)"));
        assertTrue(ServerService.portDirebut("ERROR: bind 0.0.0.0:8088: EADDRINUSE"));
        assertFalse(ServerService.portDirebut("Running (PID 123)\nURL lokal: http://127.0.0.1:8088"));
        assertFalse(ServerService.portDirebut(""));
        assertFalse(ServerService.portDirebut(null));
    }

    @Test
    public void barisGemaRequest_kenaliBarisAksesHttp() {
        // Audit 3365: baris log akses Rocket menggemakan URI -
        // baris request, baris Matched, dan baris "No matching
        // routes" semuanya gema; baris panic/bind ASLI bukan.
        assertTrue(ServerService.barisGemaRequest("GET /eaddrinuse"));
        assertTrue(ServerService.barisGemaRequest("GET /panicked/getrandom"));
        assertTrue(ServerService.barisGemaRequest("POST /identity/connect/token => 401"));
        assertTrue(ServerService.barisGemaRequest("GET /alive 200 OK"));
        assertTrue(ServerService.barisGemaRequest("   >> Matched: (login) POST /identity/connect/token"));
        assertTrue(ServerService.barisGemaRequest(">> No matching routes for GET /panicked/getrandom."));
        assertTrue(ServerService.barisGemaRequest("get /eaddrinuse"));
        assertTrue(ServerService.capProbeBagian("/b", 10, 20, "").isEmpty());
        assertTrue(ServerService.capProbeBagian("/b", 10, 20, null).isEmpty());
        assertFalse(ServerService.capProbeBagian("/b", 10, 20, "abc")
                .equals(ServerService.capProbeBagian("/b", 10, 20, "def")));
        assertTrue(ServerService.batasKataKiriGema('R'));
        assertTrue(ServerService.batasKataKiriGema('_'));
        assertFalse(ServerService.batasKataKiriGema(' '));
        assertFalse(ServerService.batasKataKiriGema('"'));
        assertFalse(ServerService.barisGemaRequest("TARGET /x panicked getrandom"));
        assertFalse(ServerService.barisGemaRequest("widget_get /x"));
        assertTrue(ServerService.barisGemaRequest("\"GET /x\""));
        assertFalse(ServerService.barisGemaRequest("thread 'main' panicked at src/random.rs:10:"));
        assertFalse(ServerService.barisGemaRequest("failed to generate random data: errno=22, flags=1"));
        assertFalse(ServerService.barisGemaRequest("bad TLS ticketer: failed to get random bytes"));
        assertFalse(ServerService.barisGemaRequest("Rocket failed to bind: Address already in use (os error 98)"));
        assertFalse(ServerService.barisGemaRequest("ERROR: bind 0.0.0.0:8088: EADDRINUSE"));
        assertFalse(ServerService.barisGemaRequest("Running (PID 123)"));
        assertFalse(ServerService.barisGemaRequest(""));
        assertFalse(ServerService.barisGemaRequest(null));
    }

    @Test
    public void barisGemaRequest_kenaliAbsoluteFormAudit3484() {
        // Audit 3484: absolute-form juga gema request -
        // termasuk di baris "No matching routes" Rocket dan
        // huruf kecil campuran; baris panic asli yang hanya
        // menyebut URL tanpa bentuk request tetap bukan gema.
        assertTrue(ServerService.barisGemaRequest(
                "GET http://192.168.1.2:8088/panicked-getrandom"));
        assertTrue(ServerService.barisGemaRequest(
                "POST https://contoh.local/identity/connect/token => 401"));
        assertTrue(ServerService.barisGemaRequest(
                ">> No matching routes for GET http://host/panicked/getrandom."));
        assertTrue(ServerService.barisGemaRequest("get Http://host/eaddrinuse"));
        assertFalse(ServerService.barisGemaRequest(
                "thread 'main' panicked at src/random.rs:10: getrandom gagal"));
        assertFalse(ServerService.barisGemaRequest(
                "lihat http://host/panicked untuk rincian getrandom"));
        assertFalse(ServerService.barisGemaRequest("GET http:/host/panicked"));
        assertFalse(ServerService.barisGemaRequest("GET httpx://host/panicked"));
    }

    @Test
    public void saringBarisGemaRequest_tanamPemicuTakLagiSalahGolong() {
        // Audit 3365: ekor berisi pemicu TANAMAN saja - tanpa
        // saring, klasifikasi lama salah golong (assertTrue di
        // bawah membuktikan umpan memang bekerja); sesudah
        // saring, tak ada lagi bukti panic/bind.
        String tanam = "GET /panicked/getrandom\nGET /eaddrinuse\nRunning (PID 123)";
        assertFalse(ServerService.isKernelRandomPanic(tanam));
        assertFalse(ServerService.portDirebut(tanam));
        String saring = ServerService.saringBarisGemaRequest(tanam);
        assertFalse(ServerService.isKernelRandomPanic(saring));
        assertFalse(ServerService.portDirebut(saring));
        assertEquals("Running (PID 123)", saring);
    }

    @Test
    public void saringBarisGemaRequest_buktiAsliTetapTerklasifikasi() {
        // Audit 3365: baris panic/bind ASLI (stderr/panic
        // runtime, bukan dari path URL) tetap terklasifikasi
        // benar walau bercampur baris gema request.
        String campurPanic = "GET /panicked/getrandom\n"
                + "thread 'main' panicked at src/random.rs:10:\n"
                + "failed to generate random data: errno=22, flags=1";
        assertTrue(ServerService.isKernelRandomPanic(
                ServerService.saringBarisGemaRequest(campurPanic)));
        String campurBind = "GET /eaddrinuse\n"
                + "Rocket failed to bind: Address already in use (os error 98)";
        assertTrue(ServerService.portDirebut(
                ServerService.saringBarisGemaRequest(campurBind)));
        String campurMatched = "   >> Matched: (x) GET /panicked/getrandom\n"
                + "bad TLS ticketer: failed to get random bytes";
        assertTrue(ServerService.isKernelRandomPanic(
                ServerService.saringBarisGemaRequest(campurMatched)));
        assertEquals("", ServerService.saringBarisGemaRequest(null));
        assertEquals("", ServerService.saringBarisGemaRequest(""));
    }

    @Test
    public void portBebas_takButuhRoot() throws Exception {
        java.net.ServerSocket s = new java.net.ServerSocket(0);
        int bebas;
        try {
            bebas = s.getLocalPort();
        } finally {
            s.close();
        }
        assertFalse(ServerService.portButuhRoot(bebas));
    }

    @Test
    public void portTakValid_takButuhRoot() {
        assertFalse(ServerService.portButuhRoot(0));
        assertFalse(ServerService.portButuhRoot(-1));
        assertFalse(ServerService.portButuhRoot(99999));
    }

    @Test
    public void tokenAdminValid_tolakSpasiDanKontrol() {
        assertTrue(ServerService.tokenAdminValid("abc123-XYZ"));
        assertFalse(ServerService.tokenAdminValid(""));
        assertFalse(ServerService.tokenAdminValid(null));
        assertFalse(ServerService.tokenAdminValid("ada spasi"));
        assertFalse(ServerService.tokenAdminValid("baris\nbaru"));
        assertFalse(ServerService.tokenAdminValid("tab\tsepi"));
    }

    @Test
    public void pinUntukTerima_menolakPinBawahLantai() {
        // Audit 3076: pin legasi 1.32.0 (di bawah lantai
        // 1.33.0) diperlakukan sebagai tanpa pin oleh
        // jalur terima; pin sah lolos apa adanya.
        assertEquals("", ServerService.pinUntukTerima("1.32.0"));
        assertEquals("", ServerService.pinUntukTerima("v1.32.0"));
        assertEquals("1.33.0", ServerService.pinUntukTerima("1.33.0"));
        assertEquals("1.34.1", ServerService.pinUntukTerima(" 1.34.1 "));
        assertEquals("", ServerService.pinUntukTerima(""));
        assertEquals("", ServerService.pinUntukTerima(null));
        assertEquals("", ServerService.pinUntukTerima("bukan-versi"));
    }

    @Test
    public void cacheSesuaiPin_hormatiKuncian() {
        assertTrue(ServerService.cacheSesuaiPin("", "vaultwarden 1.37.3"));
        assertTrue(ServerService.cacheSesuaiPin(null, "vaultwarden 1.37.3"));
        assertTrue(ServerService.cacheSesuaiPin("1.37.3", "vaultwarden 1.37.3"));
        assertTrue(ServerService.cacheSesuaiPin("1.37", "vaultwarden 1.37.0"));
        assertFalse(ServerService.cacheSesuaiPin("1.37.3", "vaultwarden 1.37.4"));
        assertFalse(ServerService.cacheSesuaiPin("1.37.3", "tanpa-versi"));
        assertFalse(ServerService.cacheSesuaiPin("1.37.3", null));
        assertFalse(ServerService.cacheSesuaiPin("1.37.3-beta", "vaultwarden 1.37.3"));
        assertFalse(ServerService.cacheSesuaiPin("1.37.3", "vaultwarden 1.37.3-beta"));
        assertTrue(ServerService.cacheSesuaiPin("1.37.3-beta", "vaultwarden 1.37.3-beta"));
    }

    @Test
    public void cacheSesuaiPin_tolakVersiBawahLantai() {
        // Audit 3076 (perbaikan ulang): versi terdeteksi
        // di bawah lantai 1.33.0 ditolak walau pin kosong
        // - inilah lubang perbaikan pertama (pin legasi
        // disaring jadi kosong lalu cache 1.32.0 lolos).
        assertFalse(ServerService.cacheSesuaiPin("", "vaultwarden 1.32.0"));
        assertFalse(ServerService.cacheSesuaiPin(null, "vaultwarden 1.32.0"));
        assertFalse(ServerService.cacheSesuaiPin("1.32.0", "vaultwarden 1.32.0"));
        assertTrue(ServerService.cacheSesuaiPin("", "vaultwarden 1.33.0"));
        assertTrue(ServerService.cacheSesuaiPin("1.33.0", "vaultwarden 1.33.0"));
    }

    @Test
    public void unduhBolehDicobaBilaBelumPernahGagal() {
        assertTrue(ServerService.bolehCobaUnduhLagi(0, 1000));
        assertTrue(ServerService.bolehCobaUnduhLagi(-5, 1000));
    }

    @Test
    public void uraiRiwayatRestartJam_saringBasiDanBootLain() {
        // Audit 2872.
        long kini = 10_000_000L;
        java.util.List<Long> r = ServerService.uraiRiwayatRestartJam(
                "9990000,2000,abc,,10000001,9500000", kini);
        assertEquals(2, r.size());
        assertEquals(9500000L, (long) r.get(0));
        assertEquals(9990000L, (long) r.get(1));
        assertEquals("", ServerService.gabungRiwayatRestartJam(
                new java.util.ArrayList<Long>()));
        assertEquals("9500000,9990000",
                ServerService.gabungRiwayatRestartJam(r));
        assertTrue(ServerService.uraiRiwayatRestartJam(null, kini).isEmpty());
    }

    @Test
    public void hitungRestartBaru_jendelaLimaMenit() {
        java.util.List<Long> riwayat = new java.util.ArrayList<Long>();
        long kini = 10_000_000L;
        riwayat.add(kini - 1000);
        riwayat.add(kini - 200000);
        riwayat.add(kini - 400000);
        assertEquals(2, ServerService.hitungRestartBaru(riwayat, kini));
        riwayat.add(kini - 10000);
        assertEquals(3, ServerService.hitungRestartBaru(riwayat, kini));
        assertEquals(0, ServerService.hitungRestartBaru(
                new java.util.ArrayList<Long>(), kini));
    }

    @Test
    public void hitungRestartJendela_satuJamTangkapSiklusLambat() {
        java.util.List<Long> riwayat = new java.util.ArrayList<Long>();
        long kini = 100_000_000L;
        for (int i = 9; i >= 1; i--) {
            riwayat.add(kini - i * 200_000L);
        }
        riwayat.add(kini - 3_700_000L);
        assertEquals(9, ServerService.hitungRestartJendela(
                riwayat, kini, 60L * 60 * 1000));
        riwayat.add(kini);
        assertEquals(10, ServerService.hitungRestartJendela(
                riwayat, kini, 60L * 60 * 1000));
        assertEquals(2, ServerService.hitungRestartBaru(riwayat, kini));
    }

    @Test
    public void cmdlineServer_ketatBukanSmokeTest() {
        assertTrue(ServerService.cmdlineServer(
                "/data/user/0/com.tasirin.vaultwardenhost/files/bin/vaultwarden-armeabi-v7a"));
        assertFalse(ServerService.cmdlineServer(
                "/data/user/0/com.tasirin.vaultwardenhost/files/bin/vaultwarden-armeabi-v7a --version"));
        assertFalse(ServerService.cmdlineServer(null));
        assertFalse(ServerService.cmdlineServer("bin/vaultwarden"));
        assertFalse(ServerService.pidMilikiServer(-1));
    }

    @Test
    public void pidYatimServer_lewatiProsesSendiriDanSmokeTest() {
        String server = "/data/user/0/com.tasirin.vaultwardenhost/files/bin/vaultwarden-armeabi-v7a";
        assertTrue(ServerService.pidYatimServer(1234, 99, 555, server));
        assertTrue(ServerService.pidYatimServer(1234, 99, -1, server));

        assertFalse(ServerService.pidYatimServer(99, 99, 555, server));
        assertFalse(ServerService.pidYatimServer(555, 99, 555, server));
        assertFalse(ServerService.pidYatimServer(-1, 99, 555, server));
        assertFalse(ServerService.pidYatimServer(1234, 99, 555, server + " --version"));
        assertFalse(ServerService.pidYatimServer(1234, 99, 555, "/system/bin/sh"));
        assertFalse(ServerService.pidYatimServer(1234, 99, 555, null));
    }

    @Test
    public void restartDilewati_saatPersiapanAtauServerMati() {
        assertTrue(ServerService.restartDilewati(true, false, false));
        assertTrue(ServerService.restartDilewati(true, true, true));
        assertTrue(ServerService.restartDilewati(false, false, false));
        assertFalse(ServerService.restartDilewati(false, true, true));
        assertFalse(ServerService.restartDilewati(false, false, true));
        assertFalse(ServerService.restartDilewati(false, true, false));
    }

    @Test
    public void restartIpBolehDiminta_hanyaSekaliPerIpSelamaBelumTerkonfirmasi() {
        assertTrue(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, "192.168.1.9", ""));
        assertTrue(ServerService.restartIpBolehDiminta(3, 1_000, 90_000, true, true, "192.168.1.9", "192.168.1.8"));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, "192.168.1.9", "192.168.1.9"));
        assertFalse(ServerService.restartIpBolehDiminta(1, 1_000, 61_000, true, true, "192.168.1.9", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, false, true, "192.168.1.9", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, false, "192.168.1.9", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, "", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, null, ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, "127.0.0.1", ""));
    }

    @Test
    public void restartIpBolehDiminta_tuntutBertahanSatuUmurCache() {
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 31_000, true, true, "192.168.1.9", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 1_000, 60_999, true, true, "192.168.1.9", ""));
        assertTrue(ServerService.restartIpBolehDiminta(2, 1_000, 61_000, true, true, "192.168.1.9", ""));
        assertFalse(ServerService.restartIpBolehDiminta(2, 0, 999_000, true, true, "192.168.1.9", ""));
    }

    @Test
    public void lewatiBunuhBasi_saatAnakTakTeridentifikasi() {
        assertTrue(ServerService.lewatiBunuhBasi(true, 4242, 4242));
        assertFalse(ServerService.lewatiBunuhBasi(false, 4242, 4242));
        assertFalse(ServerService.lewatiBunuhBasi(true, 1, 4242));
        assertFalse(ServerService.lewatiBunuhBasi(true, -1, 4242));
        assertFalse(ServerService.lewatiBunuhBasi(false, 1, 4242));
    }

    @Test
    public void pidDariKecocokan_hanyaTunggalYangDiakui() {
        assertEquals(-1, ServerService.pidDariKecocokan(null));
        assertEquals(-1, ServerService.pidDariKecocokan(
                new java.util.ArrayList<Integer>()));
        assertEquals(4321, ServerService.pidDariKecocokan(
                java.util.Collections.singletonList(4321)));
        assertEquals(-1, ServerService.pidDariKecocokan(
                java.util.Arrays.asList(4321, 8765)));
    }

    @Test
    public void ppidDariStat_uraiIndukDariBarisStat() {
        assertEquals(999, ServerService.ppidDariStat(
                "1234 (vaultwarden-armeabi-v7a) S 999 1234 1234 0 -1 4194304"));
        assertEquals(1, ServerService.ppidDariStat(
                "55 (nama proses aneh) R 1 55 55 0 -1 0"));
        assertEquals(42, ServerService.ppidDariStat("7 (a)b) S 42 7 7 0 -1 0"));
        assertEquals(-1, ServerService.ppidDariStat("bukan stat"));
        assertEquals(-1, ServerService.ppidDariStat("123 (x) S"));
        assertEquals(-1, ServerService.ppidDariStat("123 (x) S abc 0"));
        assertEquals(-1, ServerService.ppidDariStat(""));
        assertEquals(-1, ServerService.ppidDariStat(null));
    }

    @Test
    public void startGagalPermanenHanyaSaatTakAdaProsesDanTakDitunda() {

        assertTrue(ServerService.startGagalPermanen(false, false, false, true, false));
        assertFalse(ServerService.startGagalPermanen(true, false, false, true, false));
        assertFalse(ServerService.startGagalPermanen(false, true, false, true, false));
        assertFalse(ServerService.startGagalPermanen(false, false, true, true, false));
        assertFalse(ServerService.startGagalPermanen(true, true, true, true, false));

        assertFalse(ServerService.startGagalPermanen(false, false, false, false, false));

        assertFalse(ServerService.startGagalPermanen(false, false, false, true, true));
    }

    @Test
    public void perluStartSusulanHanyaSaatEpisodeSelesaiDanBelumHidup() {

        assertTrue(ServerService.perluStartSusulan(true, false, false, true));
        assertFalse(ServerService.perluStartSusulan(false, false, false, true));
        assertFalse(ServerService.perluStartSusulan(true, true, false, true));
        assertFalse(ServerService.perluStartSusulan(true, false, true, true));
        assertFalse(ServerService.perluStartSusulan(true, false, false, false));
    }

    @Test
    public void wakeLockPerluSegar_sesudahSebelasJam() {
        // Audit 3013: penyegaran proaktif pada 11 jam,
        // sebelum batas sistem 12 jam melepas lock.
        long jam = 3600_000L;
        org.junit.Assert.assertFalse(ServerService.wakeLockPerluSegar(0, 20 * jam));
        org.junit.Assert.assertFalse(ServerService.wakeLockPerluSegar(1000, 1000 + 11 * jam - 1));
        org.junit.Assert.assertTrue(ServerService.wakeLockPerluSegar(1000, 1000 + 11 * jam));
        org.junit.Assert.assertTrue(ServerService.wakeLockPerluSegar(1000, 1000 + 12 * jam));
    }

    @Test
    public void bolehLogNoiseTls_sepuluhMenitSekali() {
        // Audit 3000: ringkasan handshake TLS lolos
        // pertama kali lalu paling sering 10 menit.
        org.junit.Assert.assertTrue(ServerService.bolehLogNoiseTls(1000, 0));
        org.junit.Assert.assertFalse(ServerService.bolehLogNoiseTls(1000 + 599_999, 1000));
        org.junit.Assert.assertTrue(ServerService.bolehLogNoiseTls(1000 + 600_000, 1000));
    }

    @Test
    public void ekorTeksLog_potongDiBatasBaris() {
        // Audit 2999: ekor berkas log dipotong pada
        // batas baris, teks pendek apa adanya.
        org.junit.Assert.assertEquals("abc\ndef\n",
                ServerService.ekorTeksLog("abc\ndef\n", 100));
        org.junit.Assert.assertEquals("def\n",
                ServerService.ekorTeksLog("abc\ndef\n", 5));
        org.junit.Assert.assertEquals("",
                ServerService.ekorTeksLog("", 5));
        org.junit.Assert.assertEquals("",
                ServerService.ekorTeksLog(null, 5));
    }

    @Test
    public void barisUrlJaringan_loopbackJujurTidakTersedia() {
        // Audit 2991: host loopback = LAN belum
        // tersambung; baris jaringan tak boleh
        // mengklaim 127.0.0.1 bisa dibuka dari laptop.
        org.junit.Assert.assertTrue(ServerService.barisUrlJaringan(
                "127.0.0.1", "https://127.0.0.1:8080").contains("tidak tersedia"));
        org.junit.Assert.assertTrue(ServerService.barisUrlJaringan(
                null, "https://127.0.0.1:8080").contains("tidak tersedia"));
        org.junit.Assert.assertEquals(
                "\nURL jaringan (dari PC/laptop): https://192.168.1.5:8080",
                ServerService.barisUrlJaringan(
                        "192.168.1.5", "https://192.168.1.5:8080"));
    }

    @Test
    public void bolehUmumkanJalanHanyaBilaProsesMasihMilikEpisode() {

        assertTrue(ServerService.bolehUmumkanJalan(true, true, true, true));

        assertFalse(ServerService.bolehUmumkanJalan(false, true, true, true));
        assertFalse(ServerService.bolehUmumkanJalan(true, false, true, true));
        assertFalse(ServerService.bolehUmumkanJalan(true, true, false, true));
        assertFalse(ServerService.bolehUmumkanJalan(true, true, true, false));
        assertFalse(ServerService.bolehUmumkanJalan(false, false, false, false));
    }

    @Test
    public void kunciLamaBedaFolder_hanyaBilaBedaTerbukti() {
        // Audit 3309: beda folder harus TERBUKTI - kanon null
        // Audit 3309: (tak terbaca) berarti jangan hapus.
        assertFalse(ServerService.kunciLamaBedaFolder(null, "/data/tls"));
        assertFalse(ServerService.kunciLamaBedaFolder("/sdcard/tls", null));
        assertFalse(ServerService.kunciLamaBedaFolder(null, null));
        assertFalse(ServerService.kunciLamaBedaFolder("/data/tls", "/data/tls"));
        assertTrue(ServerService.kunciLamaBedaFolder("/sdcard/tls", "/data/tls"));
    }

    @Test
    public void kunciLamaBolehDibersihkan_hanyaBilaAktifInternalDanLamaBeda() {
        // Audit 3344: hapus hanya bila dir aktif terbukti folder
        // Audit 3344: internal DAN folder lama terbukti beda;
        // Audit 3344: kanon null (tak terbaca) berarti jangan hapus.
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                null, "/data/tls", "/data/tls"));
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                "/sdcard/tls", null, "/data/tls"));
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                "/sdcard/tls", "/data/tls", null));
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                null, null, null));
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                "/sdcard/tls", "/sdcard/tls", "/data/tls"));
        assertFalse(ServerService.kunciLamaBolehDibersihkan(
                "/data/tls", "/data/tls", "/data/tls"));
        assertTrue(ServerService.kunciLamaBolehDibersihkan(
                "/sdcard/tls", "/data/tls", "/data/tls"));
    }

    @Test
    public void migrasiGagalGagalkanStart_hanyaBilaGagalDanPasanganBelumLengkap() {
        // Audit 3361: Start gagal-tertutup hanya bila migrasi
        // gagal DAN pasangan CA internal belum lengkap - di
        // situlah ensure akan melahirkan CA baru diam-diam;
        // bila pasangan sudah lengkap, ensure tak merotasi.
        assertTrue(ServerService.migrasiGagalGagalkanStart(true, false));
        assertFalse(ServerService.migrasiGagalGagalkanStart(true, true));
        assertFalse(ServerService.migrasiGagalGagalkanStart(false, false));
        assertFalse(ServerService.migrasiGagalGagalkanStart(false, true));
    }

    @Test
    public void migrasiBolehLewat_tolakBilaPenandaGagalTerpasang() {
        // Audit 3361: penjaga pasangan hanya boleh lewat bila
        // tak ada penanda gagal - penanda terpasang berarti
        // salinan wajib dicoba lagi walau pasangan sudah ada.
        assertTrue(ServerService.migrasiBolehLewat(false, true));
        assertFalse(ServerService.migrasiBolehLewat(true, true));
        assertFalse(ServerService.migrasiBolehLewat(false, false));
        assertFalse(ServerService.migrasiBolehLewat(true, false));
    }

    @Test
    public void fallbackTlsTakMenulisKunciKeStoragePublik() {

        assertTrue(ServerService.diStoragePublik("/sdcard/vaultwarden/tls"));
        assertTrue(ServerService.diStoragePublik("/storage/emulated/0/vw/tls"));
        assertTrue(ServerService.diStoragePublik("/mnt/media_rw/1234/tls"));

        assertTrue(ServerService.diStoragePublik(null));
        assertFalse(ServerService.diStoragePublik("/data/data/com.tasirin.vaultwardenhost/files/tls"));
        assertFalse(ServerService.diStoragePublik("/data/user/0/com.tasirin.vaultwardenhost/files/tls"));
        assertFalse(ServerService.bolehFallbackTls(true));
        assertTrue(ServerService.bolehFallbackTls(false));
    }

    private static final class ProsesPalsu extends Process {
        @Override public java.io.OutputStream getOutputStream() {
            return null;
        }

        @Override public java.io.InputStream getInputStream() {
            return null;
        }

        @Override public java.io.InputStream getErrorStream() {
            return null;
        }

        @Override public int waitFor() {
            return 0;
        }

        @Override public int exitValue() {
            return 0;
        }

        @Override public void destroy() {
        }
    }

    @Test
    public void lepasProsesTakMenghapusProsesStartBaru() throws Exception {
        java.lang.reflect.Field f = ServerService.class.getDeclaredField("process");
        f.setAccessible(true);
        Object asli = f.get(null);
        try {
            Process lama = new ProsesPalsu();
            Process baru = new ProsesPalsu();
            boolean[] efek = {false};
            f.set(null, lama);
            assertTrue(ServerService.lepasProses(lama, () -> efek[0] = true));
            assertTrue("efek pembersihan wajib jalan saat proses aktif", efek[0]);
            assertNull("proses aktif wajib dilepas", f.get(null));

            assertFalse(ServerService.lepasProses(lama, () -> efek[0] = false));
            assertTrue(efek[0]);

            f.set(null, baru);
            assertFalse(ServerService.lepasProses(lama, null));
            assertEquals(baru, f.get(null));
            assertFalse(ServerService.lepasProses(null, null));
        } finally {
            f.set(null, asli);
        }
    }

    @Test
    public void pindahLogFileMenulisBufferKeFileLama() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlog").toFile();
        java.io.File lama = new java.io.File(dir, "lama.log");
        java.io.File baru = new java.io.File(dir, "baru.log");
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, lama);
            buf.append("baris-folder-lama\n");
            ServerService.pindahLogFile(baru);

            assertEquals(baru, fLog.get(null));
            assertEquals(0, buf.length());
            String isi = new String(java.nio.file.Files.readAllBytes(lama.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(isi.contains("baris-folder-lama"));
            assertFalse(baru.exists());
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void pindahLogFile_targetSymlinkTakDitulis() throws Exception {
        // Audit 3299: mengunci Audit 3266 - vaultwarden.log tanaman
        // (symlink) wajib dihapus tautannya dan targetnya tak boleh
        // tertulis; cermin pindahLogFileMenulisBufferKeFileLama.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlogsym").toFile();
        java.io.File lama = new java.io.File(dir, "lama.log");
        java.io.File target = new java.io.File(dir, "target.log");
        java.io.File baru = new java.io.File(dir, "baru.log");
        java.io.File lain = new java.io.File(dir, "lain.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(baru.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, lama);
            buf.append("baris-folder-lama\n");
            ServerService.pindahLogFile(baru);

            // Audit 3299: tautan dihapus (bukan targetnya), buffer
            // ter-flush ke berkas lama, target utuh.
            assertFalse(java.nio.file.Files.isSymbolicLink(baru.toPath()));
            assertFalse(baru.exists());
            assertEquals(baru, fLog.get(null));
            assertEquals(0, buf.length());
            String isiLama = new String(java.nio.file.Files.readAllBytes(lama.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(isiLama.contains("baris-folder-lama"));
            String isiTarget = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget);

            // Audit 3299: fase kedua - flush berikutnya wajib ke
            // berkas biasa baru, bukan menembus tautan ke target.
            buf.append("baris-kedua\n");
            ServerService.pindahLogFile(lain);
            assertEquals(lain, fLog.get(null));
            assertEquals(0, buf.length());
            String isiBaru = new String(java.nio.file.Files.readAllBytes(baru.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(isiBaru.contains("baris-kedua"));
            String isiTarget2 = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget2);
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void flushLogFile_symlinkDitanamSesudahStartTakDitulis() throws Exception {
        // Audit 3308: residu #3266 - symlink yang ditanam SESUDAH
        // Audit 3308: start wajib dicek ulang tiap flush; target tak
        // Audit 3308: boleh tertulis, tautan dihapus, baris masuk ke
        // Audit 3308: berkas biasa.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlogflush").toFile();
        java.io.File target = new java.io.File(dir, "target.log");
        java.io.File log = new java.io.File(dir, "vaultwarden.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(log.toPath(),
                "".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        boolean tautanDibuat = false;
        try {
            fLog.set(null, log);
            buf.append("baris-sesudah-tanam\n");
            // Audit 3308: tanam SESUDAH logFile ditetapkan - ganti
            // Audit 3308: berkas biasa dengan tautan ke target.
            java.nio.file.Files.delete(log.toPath());
            java.nio.file.Files.createSymbolicLink(log.toPath(), target.toPath());
            tautanDibuat = true;
            // Audit 3308: flush lewat flushLogFile() - di dalamnya
            // Audit 3308: flushLogFileLocked() cek ulang kanonik.
            java.lang.reflect.Method mFlush =
                    ServerService.class.getDeclaredMethod("flushLogFile");
            mFlush.setAccessible(true);
            mFlush.invoke(null);

            assertFalse(java.nio.file.Files.isSymbolicLink(log.toPath()));
            assertEquals(log, fLog.get(null));
            assertEquals(0, buf.length());
            String isiLog = new String(java.nio.file.Files.readAllBytes(log.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(isiLog.contains("baris-sesudah-tanam"));
            String isiTarget = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget);
        } finally {
            if (!tautanDibuat) {
                org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", false);
            }
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void logFileAman_hapusTautanTanaman() throws Exception {
        // Audit 3308: penjaga kanonik dipakai ulang tiap flush -
        // Audit 3308: berkas biasa lolos, tautan tanaman dihapus
        // Audit 3308: lalu lolos sebagai berkas biasa, null gagal.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlogaman").toFile();
        java.io.File target = new java.io.File(dir, "target.log");
        java.io.File biasa = new java.io.File(dir, "biasa.log");
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(biasa.toPath(),
                "".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, biasa);
            assertTrue(ServerService.logFileAman(biasa));
            assertTrue(ServerService.logFileAman(tautan));
            assertFalse(java.nio.file.Files.isSymbolicLink(tautan.toPath()));
            assertFalse(ServerService.logFileAman(null));
            String isiTarget = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget);
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void logFileAman_tolakBukanBerkasBiasa() throws Exception {
        // Audit 3325: kanonik sama belum berarti berkas biasa -
        // berkas yang belum ada tetap lolos (dibuat saat tulis
        // pertama), direktori dan FIFO yang sudah ada ditolak
        // fail-closed. FIFO dibuat via mkfifo bila ada (tak
        // pernah dibuka - open tulis akan memblokir); bila
        // mkfifo tak ada, asersi FIFO dilewat, inti tes tetap
        // jalan (belum-ada lolos, direktori ditolak).
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlogbiasa").toFile();
        java.io.File belumAda = new java.io.File(dir, "belum.log");
        java.io.File biasa = new java.io.File(dir, "biasa.log");
        java.io.File direktori = new java.io.File(dir, "direktori.log");
        java.io.File fifo = new java.io.File(dir, "fifo.log");
        java.nio.file.Files.write(biasa.toPath(),
                "".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.junit.Assert.assertTrue(direktori.mkdir());
        assertTrue(ServerService.logFileAman(belumAda));
        assertTrue(ServerService.logFileAman(biasa));
        assertFalse(ServerService.logFileAman(direktori));
        boolean fifoDibuat = false;
        try {
            Process mk = new ProcessBuilder("mkfifo", fifo.getAbsolutePath()).start();
            fifoDibuat = mk.waitFor() == 0 && fifo.exists();
        } catch (Exception abaikan) {
            fifoDibuat = false;
        }
        if (fifoDibuat) {
            assertFalse(ServerService.logFileAman(fifo));
        }
    }

    @Test
    public void rotasiRenameGagalMenulisLewatTmp() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        java.io.File bak = new java.io.File(dir, "vaultwarden.log.1");
        org.junit.Assert.assertTrue(bak.mkdir());
        java.nio.file.Files.write(new java.io.File(bak, "penghalang").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] isiLama = new byte[2_100_000];
        java.util.Arrays.fill(isiLama, (byte) 'L');
        java.nio.file.Files.write(f.toPath(), isiLama);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, f);
            buf.append("baris-baru\n");
            ServerService.pindahLogFile(f);
            String isi = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("baris-baru\n"
                    + "[app] Rotasi lewat jalur darurat:"
                    + " riwayat log sebelumnya dibuang"
                    + " tanpa tersalin ke berkas .1.\n", isi);
            assertEquals(0, buf.length());
            org.junit.Assert.assertFalse(new java.io.File(dir, "vaultwarden.log.tmp").exists());
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void rotasiGagalTotalBufferTetapDibatasi() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot4").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        java.io.File bak = new java.io.File(dir, "vaultwarden.log.1");
        org.junit.Assert.assertTrue(bak.mkdir());
        java.nio.file.Files.write(new java.io.File(bak, "penghalang").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.junit.Assert.assertTrue(
                new java.io.File(dir, "vaultwarden.log.tmp").mkdir());
        byte[] isiLama = new byte[2_100_000];
        java.util.Arrays.fill(isiLama, (byte) 'L');
        java.nio.file.Files.write(f.toPath(), isiLama);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, f);
            char[] bantal = new char[2_100_000];
            java.util.Arrays.fill(bantal, 'B');
            buf.append(bantal);
            buf.append("ekor-penanda\n");
            ServerService.pindahLogFile(f);
            org.junit.Assert.assertEquals(2L * 1024 * 1024, buf.length());
            org.junit.Assert.assertTrue(
                    buf.substring(buf.length() - 20).contains("ekor-penanda"));
            org.junit.Assert.assertEquals(2_100_000, f.length());
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void kunciPublikBolehDihapus_hanyaBilaInternalLengkap() {
        // Audit 3035: kedua kunci internal wajib ada.
        assertTrue(ServerService.kunciPublikBolehDihapus(true, true));
        assertFalse(ServerService.kunciPublikBolehDihapus(true, false));
        assertFalse(ServerService.kunciPublikBolehDihapus(false, true));
        assertFalse(ServerService.kunciPublikBolehDihapus(false, false));
    }

    @Test
    public void buktiPanicShim_gabunganBukti() {
        // Audit 2964: bukti runtime persisten setara bukti probe.
        org.junit.Assert.assertTrue(ServerService.buktiPanicShim(true, false));
        org.junit.Assert.assertTrue(ServerService.buktiPanicShim(false, true));
        org.junit.Assert.assertTrue(ServerService.buktiPanicShim(true, true));
        org.junit.Assert.assertFalse(ServerService.buktiPanicShim(false, false));
    }

    @Test
    public void tungguPembacaOutput_batasDuaDetik() throws Exception {
        // Audit 2936: batas join diverifikasi sebagai perilaku,
        // bukan sekadar tidak-throw. Thread tidur jauh lebih
        // lama dari batas; metode wajib kembali sekitar 2 detik.
        Thread tidur = new Thread(() -> {
            try {
                Thread.sleep(30000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        });
        tidur.setDaemon(true);
        tidur.start();
        long mulai = System.nanoTime();
        ServerService.tungguPembacaOutput(tidur);
        long ms = (System.nanoTime() - mulai) / 1000000L;
        org.junit.Assert.assertTrue(
                "kembali terlalu cepat (" + ms + " ms) - join tak berjalan",
                ms >= 1500);
        org.junit.Assert.assertTrue(
                "kembali terlalu lama (" + ms + " ms) - batas 2 dtk dilanggar",
                ms <= 8000);
        tidur.interrupt();
    }

    @Test
    public void tungguPembacaOutput_penjagaAman() throws Exception {
        ServerService.tungguPembacaOutput(null);
        ServerService.tungguPembacaOutput(Thread.currentThread());
        Thread selesai = new Thread(() -> {
        });
        selesai.start();
        selesai.join();
        ServerService.tungguPembacaOutput(selesai);
    }

    @Test
    public void rotasiLewatTmp_langsung() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot3").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
            fos.write("ISI-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            buf.append("ISI-BARU\n");
            org.junit.Assert.assertTrue(ServerService.rotasiLewatTmp(f));
            String isi = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("ISI-BARU\n", isi);
            assertEquals(0, buf.length());
        } finally {
            buf.setLength(0);
        }
    }

    @Test
    public void rotasiLewatTmp_tautanTmpDihapusTargetUtuh() throws Exception {
        // Audit 3324: tmp tanaman (symlink ke target) wajib
        // dihapus logFileAman sebelum dibuka truncate - target
        // tak boleh tertimpa teks log, rotasi tetap berhasil.
        // Throttle flush catatLog ditekan supaya flush bersarang
        // tak mengosongkan buffer di tengah rotasi; baris catatLog
        // ikut tertulis ke tmp, jadi isi dicek awalan + penanda.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot6").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tmp = new java.io.File(dir, "vaultwarden.log.tmp");
        java.nio.file.Files.write(f.toPath(),
                "ISI-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tmp.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        java.lang.reflect.Field fThrottle =
                ServerService.class.getDeclaredField("flushCatatTerakhirMs");
        fThrottle.setAccessible(true);
        Object asliLog = fLog.get(null);
        long asliThrottle = (Long) fThrottle.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, f);
            fThrottle.set(null, System.currentTimeMillis());
            buf.append("ISI-BARU\n");
            org.junit.Assert.assertTrue(ServerService.rotasiLewatTmp(f));
            String isi = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            org.junit.Assert.assertTrue(isi.startsWith("ISI-BARU\n"));
            org.junit.Assert.assertTrue(isi.contains("vaultwarden.log.tmp tanaman"));
            assertEquals(0, buf.length());
            String isiTarget = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget);
            org.junit.Assert.assertFalse(
                    java.nio.file.Files.isSymbolicLink(tmp.toPath()));
        } finally {
            fLog.set(null, asliLog);
            fThrottle.set(null, asliThrottle);
            buf.setLength(0);
        }
    }

    @Test
    public void rotasiLewatTmp_tautanTmp2DihapusTargetUtuh() throws Exception {
        // Audit 3324: tmp2 tanaman (symlink ke target) wajib
        // dihapus sebelum salinan kedua dibuka truncate - target
        // tak boleh tertimpa; f direktori membuat kedua tukar
        // gagal, rotasi gagal-tertutup dan buffer dipertahankan.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot7").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        org.junit.Assert.assertTrue(f.mkdir());
        java.nio.file.Files.write(new java.io.File(f, "penanda").toPath(),
                "ISI-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tmp2 = new java.io.File(dir, "vaultwarden.log.tmp2");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tmp2.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        java.lang.reflect.Field fThrottle =
                ServerService.class.getDeclaredField("flushCatatTerakhirMs");
        fThrottle.setAccessible(true);
        Object asliLog = fLog.get(null);
        long asliThrottle = (Long) fThrottle.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, f);
            fThrottle.set(null, System.currentTimeMillis());
            buf.append("ISI-BARU\n");
            org.junit.Assert.assertFalse(ServerService.rotasiLewatTmp(f));
            String isiTarget = new String(java.nio.file.Files.readAllBytes(target.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("SENTINEL-TARGET\n", isiTarget);
            org.junit.Assert.assertTrue(buf.toString().contains("ISI-BARU"));
            org.junit.Assert.assertTrue(buf.toString().contains("vaultwarden.log.tmp2 tanaman"));
            org.junit.Assert.assertFalse(
                    java.nio.file.Files.isSymbolicLink(tmp2.toPath()));
            String isi = new String(java.nio.file.Files.readAllBytes(
                    new java.io.File(f, "penanda").toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("ISI-LAMA", isi);
        } finally {
            fLog.set(null, asliLog);
            fThrottle.set(null, asliThrottle);
            buf.setLength(0);
        }
    }

    @Test
    public void logFileKanonikCocok_tautanTakDihapus() throws Exception {
        // Audit 3342: cek kanonik MURNI - tautan tanaman dinilai
        // tak cocok TANPA dihapus (beda dari logFileAman); berkas
        // biasa lolos, yang belum ada lolos, direktori ditolak.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342a").toFile();
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "vaultwarden.log");
        java.io.File biasa = new java.io.File(dir, "biasa.log");
        java.io.File belumAda = new java.io.File(dir, "belum.log");
        java.io.File direktori = new java.io.File(dir, "folder.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(biasa.toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(direktori.mkdir());
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        assertFalse(ServerService.logFileKanonikCocok(tautan));
        assertFalse(ServerService.logFileKanonikSama(tautan));
        // Audit 3342: cek murni tak menghapus - tautan dan target
        // tetap utuh; penghapusan tetap urusan logFileAman.
        assertTrue(java.nio.file.Files.isSymbolicLink(tautan.toPath()));
        assertEquals("SENTINEL-TARGET\n", new String(java.nio.file.Files.readAllBytes(target.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(ServerService.logFileKanonikCocok(biasa));
        assertTrue(ServerService.logFileKanonikSama(biasa));
        assertTrue(ServerService.logFileKanonikCocok(belumAda));
        assertFalse(ServerService.logFileKanonikCocok(direktori));
        assertFalse(ServerService.logFileKanonikCocok(null));
        assertFalse(ServerService.logFileKanonikSama(null));
    }

    @Test
    public void bukaanCocok_tabelKebenaran() throws Exception {
        // Audit 3342: validasi bukaan (stat null = jalur JVM, cek
        // kanonik murni): berkas biasa cocok, tautan/direktori/
        // hilang/null ditolak; stat yang tak cocok ditolak
        // fail-closed (di JVM lewat stub Os.fstat, di perangkat
        // lewat ketidakcocokan device+inode - keduanya gagal).
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342b").toFile();
        java.io.File biasa = new java.io.File(dir, "vaultwarden.log");
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.io.File direktori = new java.io.File(dir, "folder.log");
        java.io.File hilang = new java.io.File(dir, "hilang.log");
        java.nio.file.Files.write(biasa.toPath(),
                "ISI".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(direktori.mkdir());
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        try (java.io.FileInputStream in = new java.io.FileInputStream(biasa)) {
            java.io.FileDescriptor fd = in.getFD();
            assertTrue(ServerService.bukaanCocok(biasa, fd, null));
            // Audit 3342: stat dari jalur yang sama (apa adanya -
            // null di JVM, [dev, ino] di perangkat) wajib cocok
            // dengan fd-nya; ini mengunci ujung stat->fstat.
            long[] stat = ServerService.statJalurBukaan(biasa);
            assertTrue(ServerService.bukaanCocok(biasa, fd, stat));
            // Audit 3342: stat yang tak cocok (bukan dari berkas
            // ini) wajib ditolak.
            assertFalse(ServerService.bukaanCocok(biasa, fd, new long[]{0L, 0L}));
            assertFalse(ServerService.bukaanCocok(direktori, fd, null));
            assertFalse(ServerService.bukaanCocok(hilang, fd, null));
            assertFalse(ServerService.bukaanCocok(null, fd, null));
            assertFalse(ServerService.bukaanCocok(biasa, null, null));
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(tautan)) {
            assertFalse(ServerService.bukaanCocok(tautan, in.getFD(), null));
        }
    }

    @Test
    public void siapkanBukaanAman_buatBiasaTakIkutiTautan() throws Exception {
        // Audit 3342: createNewFile atomik - berkas yang belum ada
        // dibuat sebagai berkas biasa; tautan tanaman tak diikuti
        // (tetap tautan, target utuh).
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342c").toFile();
        java.io.File baru = new java.io.File(dir, "baru.log");
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        ServerService.siapkanBukaanAman(baru);
        assertTrue(baru.isFile());
        assertFalse(java.nio.file.Files.isSymbolicLink(baru.toPath()));
        ServerService.siapkanBukaanAman(tautan);
        assertTrue(java.nio.file.Files.isSymbolicLink(tautan.toPath()));
        assertEquals("SENTINEL-TARGET\n", new String(java.nio.file.Files.readAllBytes(target.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void bukaTulisAman_tautanTanamanDitolakTargetUtuh() throws Exception {
        // Audit 3342: bukaan tulis ke tautan tanaman wajib melempar
        // SEBELUM setLength - target tak boleh terpotong.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342d").toFile();
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "vaultwarden.log.tmp");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        boolean gagal = false;
        try {
            ServerService.bukaTulisAman(tautan);
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        assertEquals("SENTINEL-TARGET\n", new String(java.nio.file.Files.readAllBytes(target.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(java.nio.file.Files.isSymbolicLink(tautan.toPath()));
    }

    @Test
    public void bukaTulisAman_potongIsiBasiLaluTulis() throws Exception {
        // Audit 3342: RandomAccessFile "rw" + setLength(0) sesudah
        // validasi - isi basi yang panjang wajib hilang seluruhnya,
        // bukan tersisa di ekor; berkas yang belum ada dibuat.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342e").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log.tmp");
        java.nio.file.Files.write(f.toPath(),
                "ISI-BASI-YANG-PANJANG".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try (java.io.RandomAccessFile raf = ServerService.bukaTulisAman(f)) {
            raf.write("BARU\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertEquals("BARU\n", new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        java.io.File belumAda = new java.io.File(dir, "belum.tmp");
        try (java.io.RandomAccessFile raf = ServerService.bukaTulisAman(belumAda)) {
            raf.write("ISI\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertEquals("ISI\n", new String(java.nio.file.Files.readAllBytes(belumAda.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void bukaAppendAman_tambahTanpaPotongDanTolakTautan() throws Exception {
        // Audit 3342: append menambah tanpa memotong isi lama;
        // tautan tanaman ditolak sebelum satu baris tertulis.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342f").toFile();
        java.io.File biasa = new java.io.File(dir, "vaultwarden.log");
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.nio.file.Files.write(biasa.toPath(),
                "AWAL\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        try (java.io.OutputStreamWriter w = new java.io.OutputStreamWriter(
                ServerService.bukaAppendAman(biasa),
                java.nio.charset.StandardCharsets.UTF_8)) {
            w.write("TAMBAH\n");
        }
        assertEquals("AWAL\nTAMBAH\n", new String(java.nio.file.Files.readAllBytes(biasa.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        boolean gagal = false;
        try {
            ServerService.bukaAppendAman(tautan);
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        assertEquals("SENTINEL-TARGET\n", new String(java.nio.file.Files.readAllBytes(target.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void bukaBacaAman_tautanTanamanDitolakBiasaTerbaca() throws Exception {
        // Audit 3342: baca lewat tautan tanaman wajib melempar
        // sebelum satu bita dibaca; berkas biasa terbaca utuh.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342g").toFile();
        java.io.File biasa = new java.io.File(dir, "vaultwarden.log");
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.nio.file.Files.write(biasa.toPath(),
                "ISI-BIASA\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        try (java.io.RandomAccessFile raf = ServerService.bukaBacaAman(biasa)) {
            byte[] buf = new byte[(int) raf.length()];
            raf.readFully(buf);
            assertEquals("ISI-BIASA\n", new String(buf, java.nio.charset.StandardCharsets.UTF_8));
        }
        boolean gagal = false;
        try {
            ServerService.bukaBacaAman(tautan);
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
    }

    @Test
    public void semaikanLogDariBerkas_ekorSesiSebelumnyaMasukBuffer() throws Exception {
        // Audit 3342: jejak tes semaikanLogDariBerkas (diubah ke
        // bukaBacaAman) - ekor berkas log sesi sebelumnya masuk
        // logBuffer saat pindah folder dengan buffer kosong.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3342h").toFile();
        java.io.File lama = new java.io.File(dir, "lama.log");
        java.io.File baru = new java.io.File(dir, "vaultwarden.log");
        java.nio.file.Files.write(baru.toPath(),
                "baris-lama-1\nbaris-lama-2\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        StringBuilder isiBuffer = ServerService.logBuffer;
        try {
            fLog.set(null, lama);
            buf.setLength(0);
            isiBuffer.setLength(0);
            ServerService.pindahLogFile(baru);
            assertEquals(baru, fLog.get(null));
            assertTrue(isiBuffer.toString().contains("baris-lama-2"));
            assertTrue(isiBuffer.toString().contains("Log sesi sebelumnya"));
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
            isiBuffer.setLength(0);
        }
    }

    @Test
    public void rotasiTukarGagalBerkasLiveUtuh() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot5").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        org.junit.Assert.assertTrue(f.mkdir());
        java.nio.file.Files.write(new java.io.File(f, "penanda").toPath(),
                "ISI-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            buf.append("ISI-BARU\n");
            org.junit.Assert.assertFalse(ServerService.rotasiLewatTmp(f));
            String isi = new String(java.nio.file.Files.readAllBytes(
                    new java.io.File(f, "penanda").toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("ISI-LAMA", isi);
            assertTrue(buf.toString().contains("ISI-BARU"));
            org.junit.Assert.assertFalse(
                    new java.io.File(dir, "vaultwarden.log.tmp2").exists());
        } finally {
            buf.setLength(0);
        }
    }

    @Test
    public void rotasiTmpIkutGagalBerkasLamaUtuh() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwrot2").toFile();
        java.io.File f = new java.io.File(dir, "vaultwarden.log");
        java.io.File bak = new java.io.File(dir, "vaultwarden.log.1");
        org.junit.Assert.assertTrue(bak.mkdir());
        java.nio.file.Files.write(new java.io.File(bak, "penghalang").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.junit.Assert.assertTrue(new java.io.File(dir, "vaultwarden.log.tmp").mkdir());
        byte[] isiLama = new byte[2_100_000];
        java.util.Arrays.fill(isiLama, (byte) 'L');
        java.nio.file.Files.write(f.toPath(), isiLama);
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, f);
            buf.append("baris-baru\n");
            ServerService.pindahLogFile(f);
            assertEquals(2_100_000L, f.length());
            assertTrue(buf.toString().contains("baris-baru"));
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
        }
    }

    @Test
    public void flushGagalTulis_pindahFolderBuang_berkasSamaPertahankan() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlogfail").toFile();
        java.io.File penghalang = new java.io.File(dir, "penghalang");
        java.nio.file.Files.write(penghalang.toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File buruk = new java.io.File(penghalang, "vaultwarden.log");
        java.io.File baru = new java.io.File(dir, "baru.log");
        java.lang.reflect.Field fLog = ServerService.class.getDeclaredField("logFile");
        fLog.setAccessible(true);
        java.lang.reflect.Field fBuf = ServerService.class.getDeclaredField("logFileBuf");
        fBuf.setAccessible(true);
        Object asliLog = fLog.get(null);
        StringBuilder buf = (StringBuilder) fBuf.get(null);
        try {
            fLog.set(null, buruk);
            buf.append("baris-yang-tak-boleh-hilang\n");
            ServerService.pindahLogFile(baru);
            assertEquals(baru, fLog.get(null));
            // Audit 2604: buffer sisa flush gagal TIDAK lagi terbawa
            // ke berkas folder baru - dibuang + diganti baris penanda.
            assertFalse(buf.toString().contains("baris-yang-tak-boleh-hilang"));
            assertTrue(buf.toString().contains("dibuang saat pindah folder"));

            // Audit 2564 tetap berlaku untuk berkas yang SAMA:
            // buffer dipertahankan dan katup pengaman memangkasnya.
            buf.setLength(0);
            buf.append("x".repeat(2_100_000));
            fLog.set(null, buruk);
            ServerService.pindahLogFile(buruk);
            assertEquals(2 * 1024 * 1024, buf.length());
        } finally {
            fLog.set(null, asliLog);
            buf.setLength(0);
            penghalang.delete();
            dir.delete();
        }
    }

    @Test
    public void teksNotifikasiIkutStatusDanTakMeluber() {
        // Audit 975: templat diteruskan pemanggil dari resource —
        // uji memakai templat values-in, hasil harus sama persis
        // dengan perilaku literal lama.
        String aktif = "Server aktif di port %1$s";
        String latar = "Menjalankan tugas latar...";
        assertEquals("Server aktif di port 8080",
                ServerService.teksNotifikasi(true, "8080", "apa saja",
                        aktif, latar));
        assertEquals("Server aktif di port ?",
                ServerService.teksNotifikasi(true, null, "", aktif, latar));

        assertEquals("Server crash - restart dalam 2 dtk",
                ServerService.teksNotifikasi(false, "8080",
                        "Server crash - restart dalam 2 dtk\n" + "tail " + "x".repeat(300),
                        aktif, latar));
        assertEquals("Menjalankan tugas latar...",
                ServerService.teksNotifikasi(false, "8080", "   \n  ",
                        aktif, latar));
        assertEquals("Menjalankan tugas latar...",
                ServerService.teksNotifikasi(false, "8080", null,
                        aktif, latar));

        String panjang = "y".repeat(200);
        String hasil = ServerService.teksNotifikasi(false, "8080", panjang,
                aktif, latar);
        assertEquals(80, hasil.length());
        assertTrue(hasil.endsWith("..."));

        // Audit 3260: emoji di titik potong 77 tak boleh terbelah -
        // produksi kini memotong lewat potongPesanGalat (Audit 3179),
        // pola kunci sama seperti potongBarisLog_takBelahSurrogate.
        String emoji = new String(Character.toChars(0x1F600));
        String belah = "x".repeat(76) + emoji + "ekor";
        String hasilBelah = ServerService.teksNotifikasi(false, "8080", belah,
                aktif, latar);
        assertEquals("x".repeat(76) + "...", hasilBelah);
        assertFalse(Character.isHighSurrogate(
                hasilBelah.charAt(hasilBelah.length() - 4)));
        assertFalse(Character.isLowSurrogate(
                hasilBelah.charAt(hasilBelah.length() - 4)));
        // Audit 3260: pasangan yang utuh di dalam batas dipertahankan apa adanya.
        String utuh = "x".repeat(75) + emoji + "ekor";
        String hasilUtuh = ServerService.teksNotifikasi(false, "8080", utuh,
                aktif, latar);
        assertEquals("x".repeat(75) + emoji + "...", hasilUtuh);
        assertTrue(Character.isLowSurrogate(
                hasilUtuh.charAt(hasilUtuh.length() - 4)));
        // Audit 3260: emoji yang seluruhnya sesudah batas terbuang utuh.
        String tepi = "x".repeat(77) + emoji + "ekor";
        String hasilTepi = ServerService.teksNotifikasi(false, "8080", tepi,
                aktif, latar);
        assertEquals("x".repeat(77) + "...", hasilTepi);
    }

    @Test
    public void manualPerluValidasiHanyaSaatSidikFileBerubah() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwmanual").toFile();
        java.io.File bin = new java.io.File(dir, "vaultwarden-" + ServerService.ABI);

        assertFalse(ServerService.manualPerluValidasi(null, "", bin));
        assertFalse(ServerService.manualPerluValidasi("", "", bin));

        assertFalse(ServerService.manualPerluValidasi("abc", "", bin));
        java.nio.file.Files.write(bin.toPath(), new byte[]{1, 2, 3});
        String sidik = ServerService.sidikManualFile(bin);
        assertFalse(sidik.isEmpty());

        assertFalse(ServerService.manualPerluValidasi("abc", sidik, bin));

        java.nio.file.Files.write(bin.toPath(), new byte[]{4, 5, 6, 7});
        assertTrue(ServerService.manualPerluValidasi("abc", sidik, bin));

        assertTrue(bin.delete());
        assertTrue(ServerService.manualPerluValidasi("abc", sidik, bin));
        assertEquals("", ServerService.sidikManualFile(null));
        assertEquals("", ServerService.sidikManualFile(bin));
    }

    @Test
    public void unduhDitundaBilaJamMundur() {
        // Audit 3310: jam mundur (gagalAt di masa depan) kini
        // Audit 3310: fail-closed - throttle tetap berlaku sampai
        // Audit 3310: jam menyusul stempel gagal.
        assertFalse(ServerService.bolehCobaUnduhLagi(10_000_000L, 1000));
    }

    @Test
    public void unduhDitundaBilaBaruGagal() {
        long sekarang = 10_000_000L;
        assertFalse(ServerService.bolehCobaUnduhLagi(sekarang - 1000, sekarang));
        assertTrue(ServerService.bolehCobaUnduhLagi(
                sekarang - ServerService.TUNDA_ULANG_UNDUH_MS, sekarang));
        assertTrue(ServerService.bolehCobaUnduhLagi(
                sekarang - ServerService.TUNDA_ULANG_UNDUH_MS - 1, sekarang));
    }

    @Test
    public void ipCacheSegar_enamPuluhDetik() {
        assertTrue(ServerService.ipCacheSegar(65_000, 10_000, "192.168.1.2"));
        assertFalse(ServerService.ipCacheSegar(75_000, 10_000, "192.168.1.2"));
        assertFalse(ServerService.ipCacheSegar(10_000, 10_000, ""));
        assertFalse(ServerService.ipCacheSegar(10_000, 10_000, null));
        assertFalse(ServerService.ipCacheSegar(5_000, 10_000, "192.168.1.2"));
    }

    @Test
    public void collectCacheSegar_ttlIkutIsiDanStempelAwalTakSegar() {
        assertFalse(ServerService.collectCacheSegar(5_000, 0, true));
        assertFalse(ServerService.collectCacheSegar(5_000, 0, false));
        assertTrue(ServerService.collectCacheSegar(9_999, 100, true));
        assertFalse(ServerService.collectCacheSegar(10_100, 100, true));
        assertTrue(ServerService.collectCacheSegar(10_100, 100, false));
        assertTrue(ServerService.collectCacheSegar(60_099, 100, false));
        assertFalse(ServerService.collectCacheSegar(60_100, 100, false));
        assertFalse(ServerService.collectCacheSegar(50, 100, false));
    }

    @Test
    public void portTerikat_loopbackTerdeteksiSibuk() throws Exception {
        java.net.ServerSocket tahan = new java.net.ServerSocket(0);
        try {
            assertTrue(ServerService.isPortBusy(tahan.getLocalPort()));
        } finally {
            tahan.close();
        }
    }

    static class ProsesMati extends Process {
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
        }
    }

    @Test
    public void tungguProsesMatiCepat() throws Exception {
        assertTrue(ServerService.waitForOrKill(new ProsesMati(), 2000));
    }

    @Test
    public void tungguProses_entriPenungguDibuangSesudahProsesMati() throws Exception {
        int awal = ServerService.jumlahPenungguProses();
        assertTrue(ServerService.waitForOrKill(new ProsesMati(), 2000));
        assertEquals(awal, ServerService.jumlahPenungguProses());
    }

    @Test
    public void tungguProsesMacetTimeout() throws Exception {
        Process macet = new ProsesMati() {
            @Override public int waitFor() {
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 0;
            }
            @Override public int exitValue() {
                throw new IllegalThreadStateException();
            }
        };
        long mulai = System.nanoTime();
        assertFalse(ServerService.waitForOrKill(macet, 300));

        assertTrue(System.nanoTime() - mulai < 3_000_000_000L);
    }

    private static int hitungThreadTunggu() {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if ("vw-wait".equals(t.getName()) && t.isAlive()) {
                n++;
            }
        }
        return n;
    }

    @Test
    public void tungguProsesMacet_pakaiSatuThreadPenungguPerProses() throws Exception {
        Process macet = new ProsesMati() {
            @Override public int waitFor() {
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 0;
            }
            @Override public int exitValue() {
                throw new IllegalThreadStateException();
            }
        };
        assertFalse(ServerService.waitForOrKill(macet, 200));
        int sesudahPertama = hitungThreadTunggu();
        assertFalse(ServerService.waitForOrKill(macet, 200));
        assertEquals("panggilan kedua untuk proses yang sama tak boleh"
                + " menyisakan thread penunggu baru",
                sesudahPertama, hitungThreadTunggu());
    }

    @Test
    public void matikanProsesTegas_prosesMatiAtauNullAman() {
        final java.util.concurrent.atomic.AtomicInteger destroy =
                new java.util.concurrent.atomic.AtomicInteger();
        Process mati = new ProsesMati() {
            @Override public void destroy() {
                destroy.incrementAndGet();
            }
        };
        ServerService.matikanProsesTegas(mati, 200);
        assertEquals(1, destroy.get());
        ServerService.matikanProsesTegas(null, 200);
        assertEquals(1, destroy.get());
    }

    @Test
    public void matikanProsesTegas_macetDipaksaMati() {
        final java.util.concurrent.atomic.AtomicInteger destroy =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.CountDownLatch lepas =
                new java.util.concurrent.CountDownLatch(1);
        Process macet = new ProsesMati() {
            @Override public int waitFor() {
                try {
                    lepas.await(30, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 0;
            }
            @Override public void destroy() {
                if (destroy.incrementAndGet() >= 2) {
                    lepas.countDown();
                }
            }
        };
        ServerService.matikanProsesTegas(macet, 100);

        assertEquals(2, destroy.get());
    }

    @Test
    public void kunciDataMemblokirStartSampaiRestoreSelesai() throws Exception {
        final java.util.concurrent.CountDownLatch masuk =
                new java.util.concurrent.CountDownLatch(1);
        ServerService.kunciData();
        java.util.concurrent.CompletableFuture<Void> f =
                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    ServerService.kunciData();
                    try {
                        masuk.countDown();
                    } finally {
                        ServerService.lepasKunciData();
                    }
                });
        try {

            assertFalse(masuk.await(150, java.util.concurrent.TimeUnit.MILLISECONDS));
        } finally {
            ServerService.lepasKunciData();
        }
        assertTrue(masuk.await(2, java.util.concurrent.TimeUnit.SECONDS));
        f.get(2, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static void tulisElfArm(java.io.File f) throws Exception {
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw")) {
            r.setLength(1_200_000);
            byte[] h = new byte[20];
            h[0] = 0x7F;
            h[1] = 'E';
            h[2] = 'L';
            h[3] = 'F';
            h[4] = 1;
            h[5] = 1;
            h[18] = 40;
            r.write(h);
        }
    }

    @Test
    public void pulihkanBakBiner_hanyaSaatAktifRusak() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwbak").toFile();
        java.io.File out = new java.io.File(dir, "vaultwarden-armeabi-v7a");
        java.io.File bak = new java.io.File(dir, "vaultwarden-armeabi-v7a.bak");

        tulisElfArm(out);
        tulisElfArm(bak);
        assertFalse(ServerService.pulihkanBakBiner(out, bak));
        assertTrue(bak.isFile());

        java.nio.file.Files.write(out.toPath(), new byte[]{1, 2, 3});
        assertTrue(ServerService.pulihkanBakBiner(out, bak));
        assertFalse(bak.exists());
        assertTrue(out.length() >= 1_000_000);

        java.nio.file.Files.write(out.toPath(), new byte[]{1, 2, 3});
        java.nio.file.Files.write(bak.toPath(), new byte[]{4, 5, 6, 7});
        assertFalse(ServerService.pulihkanBakBiner(out, bak));
        assertTrue(bak.exists());
        assertEquals(3, out.length());
    }

    @Test
    public void pulihkanBakTersisa_rsaDanLampiranIkutPulih()
            throws Exception {
        // Audit 1540: .bak rsa_key di akar dan .bak lampiran
        // di pohon attachments/sends kini ikut dipulihkan —
        // target hilang berarti .bak dipasang balik; target
        // ada berarti .bak sisa dihapus.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwbakpohon").toFile();
        java.io.File rsaBak = new java.io.File(dir, "rsa_key.pem.bak");
        java.nio.file.Files.write(rsaBak.toPath(),
                "kunci".getBytes("UTF-8"));
        java.io.File lampDir = new java.io.File(dir, "attachments/u1");
        assertTrue(lampDir.mkdirs());
        java.io.File lampBak = new java.io.File(lampDir, "f.bin.bak");
        java.nio.file.Files.write(lampBak.toPath(),
                "isi".getBytes("UTF-8"));
        java.io.File sendsDir = new java.io.File(dir, "sends/s1");
        assertTrue(sendsDir.mkdirs());
        java.io.File utuh = new java.io.File(sendsDir, "x");
        java.nio.file.Files.write(utuh.toPath(),
                "utuh".getBytes("UTF-8"));
        java.io.File bakSisa = new java.io.File(sendsDir, "x.bak");
        java.nio.file.Files.write(bakSisa.toPath(),
                "sisa".getBytes("UTF-8"));
        // Audit 2973: sapuan pohon hanya berjalan bila
        // penanda swap terputus tertinggal di akar pohon -
        // keadaan uji ini menirunya di kedua pohon.
        java.nio.file.Files.write(new java.io.File(
                new java.io.File(dir, "attachments"),
                ".bak-terbuka").toPath(), new byte[0]);
        java.nio.file.Files.write(new java.io.File(
                new java.io.File(dir, "sends"),
                ".bak-terbuka").toPath(), new byte[0]);
        ServerService.pulihkanBakTersisa(dir);
        assertTrue(new java.io.File(dir, "rsa_key.pem").exists());
        assertFalse(rsaBak.exists());
        assertTrue(new java.io.File(lampDir, "f.bin").exists());
        assertFalse(lampBak.exists());
        assertEquals("utuh", new String(java.nio.file.Files
                .readAllBytes(utuh.toPath()), "UTF-8"));
        assertFalse(bakSisa.exists());
        // Audit 3134: sapuan sukses penuh -> penanda
        // dihapus; bila ada yang gagal, penanda harus
        // tetap hidup agar Start berikut mencoba lagi.
        assertFalse(new java.io.File(
                new java.io.File(dir, "attachments"),
                ".bak-terbuka").exists());
        assertFalse(new java.io.File(
                new java.io.File(dir, "sends"),
                ".bak-terbuka").exists());
        // Pekerja pohonnya langsung juga (nama teruji).
        java.nio.file.Files.write(lampBak.toPath(),
                "isi2".getBytes("UTF-8"));
        new java.io.File(lampDir, "f.bin").delete();
        java.nio.file.Files.write(new java.io.File(
                new java.io.File(dir, "attachments"),
                ".bak-terbuka").toPath(), new byte[0]);
        ServerService.pulihkanBakPohon(
                new java.io.File(dir, "attachments"));
        assertEquals("isi2", new String(java.nio.file.Files
                .readAllBytes(new java.io.File(lampDir,
                        "f.bin").toPath()), "UTF-8"));
        // Audit 3134: sapuan langsung yang sukses juga
        // menghapus penandanya.
        assertFalse(new java.io.File(
                new java.io.File(dir, "attachments"),
                ".bak-terbuka").exists());
    }

    @Test
    public void pulihkanBakTersisa_symlinkKeluarPenandaTetapHidup()
            throws Exception {
        // Audit 3261: jalan keluar awal pulihkanBakPohon (kanon di luar
        // basis karena symlink keluar) kini mengembalikan false (Audit
        // 3177) sehingga penanda dibiarkan - dulu true, penanda terhapus
        // padahal sub-pohon tak disapu dan .bak yatim permanen.
        // Audit 3261: koreksi pemicu issue - yang memicu jalan keluar
        // itu BUKAN attachments sendiri sebagai symlink (basis = kanon
        // target, jadi cek lolos dan sapuan tetap jalan ke luar),
        // melainkan SUBDIREKTORI di dalam attachments yang symlink ke
        // luar. Terbukti probe filesystem (sim-3261.py): skenario A
        // pra/pasca-fix sama (penanda hilang, .bak dipulihkan),
        // skenario B pra-fix penanda hilang + .bak tetap, pasca-fix
        // penanda hidup + .bak tetap.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwbaksym").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwbaksymluar").toFile();
        java.io.File att = new java.io.File(dir, "attachments");
        assertTrue(att.mkdirs());
        java.io.File sub = new java.io.File(att, "sub");
        boolean tautDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(sub.toPath(),
                    luar.toPath());
            tautDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            tautDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini",
                tautDibuat);
        java.io.File bakLuar = new java.io.File(luar, "f.bin.bak");
        java.nio.file.Files.write(bakLuar.toPath(), "isi".getBytes("UTF-8"));
        java.io.File penanda = new java.io.File(att, ".bak-terbuka");
        java.nio.file.Files.write(penanda.toPath(), new byte[0]);
        ServerService.pulihkanBakTersisa(dir);
        // Audit 3261: penanda harus tetap hidup dan .bak di luar tak tersapu.
        assertTrue(penanda.exists());
        assertTrue(bakLuar.exists());
        assertFalse(new java.io.File(luar, "f.bin").exists());
        // Audit 3261: pekerja rekursifnya langsung - sub-pohon di luar basis = false.
        assertFalse(ServerService.pulihkanBakPohon(sub,
                att.getCanonicalPath(), new java.util.HashSet<String>()));
    }

    @Test
    public void pulihkanBakTersisa_akarSymlinkKeluarSapuanDitolak()
            throws Exception {
        // Audit 3265: attachments SENDIRI symlink ke luar folder data
        // (basis = kanon target luar) dulu membuat sapuan jalan ke
        // luar - kini sapuan ditolak (fail-closed): .bak di luar tak
        // tersentuh dan penanda di luar tak terhapus.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwbakakar").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwbakakarluar").toFile();
        java.io.File att = new java.io.File(dir, "attachments");
        boolean tautDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(att.toPath(),
                    luar.toPath());
            tautDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            tautDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini",
                tautDibuat);
        java.io.File bakLuar = new java.io.File(luar, "f.bin.bak");
        java.nio.file.Files.write(bakLuar.toPath(), "isi".getBytes("UTF-8"));
        java.io.File penandaLuar = new java.io.File(luar, ".bak-terbuka");
        java.nio.file.Files.write(penandaLuar.toPath(), new byte[0]);
        ServerService.pulihkanBakTersisa(dir);
        // Audit 3265: sapuan ditolak - .bak dan penanda di luar utuh.
        assertTrue(bakLuar.exists());
        assertFalse(new java.io.File(luar, "f.bin").exists());
        assertTrue(penandaLuar.exists());
        // Audit 3265: pekerja 1-arg langsung juga menolak.
        ServerService.pulihkanBakPohon(att);
        assertTrue(bakLuar.exists());
        assertTrue(penandaLuar.exists());
    }

    @Test
    public void pingMilikEpisodeSama_tolakProsesAtauEpisodeBeda() {
        Process a = new ProsesPalsu();
        Process b = new ProsesPalsu();
        assertTrue(ServerService.pingMilikEpisodeSama(a, a, 3, 3));

        assertFalse(ServerService.pingMilikEpisodeSama(a, b, 3, 3));

        assertFalse(ServerService.pingMilikEpisodeSama(a, a, 3, 4));

        assertFalse(ServerService.pingMilikEpisodeSama(null, null, 3, 3));
        assertFalse(ServerService.pingMilikEpisodeSama(a, a, -1, -1));
    }

    @Test
    public void prosesBolehDibunuh_hanyaProsesYangDicek() {
        // Audit 1574: healthFail hanya membunuh proses dari
        // episode yang dicek checkHealthOnce.
        Process a = new ProsesPalsu();
        Process b = new ProsesPalsu();
        assertTrue(ServerService.prosesBolehDibunuh(a, a));
        assertFalse(ServerService.prosesBolehDibunuh(a, b));
        assertFalse(ServerService.prosesBolehDibunuh(null, a));
        assertFalse(ServerService.prosesBolehDibunuh(a, null));
    }

    @Test
    public void catatanUrl_menandaiLoopbackDanTransisiSaja() {
        assertEquals("", ServerService.catatanUrl("192.168.1.5", "192.168.1.5", true));
        assertEquals("", ServerService.catatanUrl("192.168.1.5", "", false));
        assertEquals("", ServerService.catatanUrl("", "", false));
        assertTrue(ServerService.catatanUrl("127.0.0.1", "192.168.1.5", true)
                .contains("loopback"));
        assertTrue(ServerService.catatanUrl("192.168.1.9", "192.168.1.5", true)
                .contains("IP baru"));
        assertEquals("", ServerService.catatanUrl("192.168.1.9", "192.168.1.5", false));
        // Audit 992: varian ber-teks pemanggil memakai teks yang
        // diteruskan persis, keputusan kondisinya sama.
        assertEquals(" (LB)", ServerService.catatanUrl("127.0.0.1", "192.168.1.5", true,
                " (LB)", " (BARU)"));
        assertEquals(" (BARU)", ServerService.catatanUrl("192.168.1.9", "192.168.1.5", true,
                " (LB)", " (BARU)"));
        assertEquals("", ServerService.catatanUrl("192.168.1.9", "192.168.1.5", false,
                " (LB)", " (BARU)"));
    }

    @Test
    public void potongBarisLog_hanyaMemotongYangMelebihiBatas() {
        assertEquals("pendek", ServerService.potongBarisLog("pendek"));
        assertEquals(null, ServerService.potongBarisLog(null));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ServerService.BATAS_BARIS_LOG + 5000; i++) {
            sb.append('x');
        }
        String hasil = ServerService.potongBarisLog(sb.toString());
        assertTrue(hasil.length() < sb.length());
        assertTrue(hasil.startsWith(sb.substring(0, 100)));
        assertTrue(hasil.contains("dipotong"));
    }

    @Test
    public void potongBarisLog_takBelahSurrogate() {
        // Audit 780: kunci cabang penjaga Audit 778 — pasangan surrogate yang
        // mengangkangi batas 8192 harus dibuang utuh (hasil 8191 char +
        // penanda), bukan ditinggal sebagai surrogate tak berpasangan.
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ServerService.BATAS_BARIS_LOG - 1; i++) {
            sb.append('x');
        }
        sb.append(Character.toChars(0x1F600)).append("ekor");
        String hasil = ServerService.potongBarisLog(sb.toString());
        assertTrue(hasil.contains("dipotong"));
        String inti = hasil.substring(0, hasil.indexOf(" …[baris dipotong]"));
        assertEquals(ServerService.BATAS_BARIS_LOG - 1, inti.length());
        assertFalse(Character.isHighSurrogate(inti.charAt(inti.length() - 1)));
        assertFalse(Character.isLowSurrogate(inti.charAt(inti.length() - 1)));
        // Pasangan yang utuh di dalam batas dipertahankan apa adanya.
        StringBuilder sb2 = new StringBuilder();
        for (int i = 0; i < ServerService.BATAS_BARIS_LOG - 2; i++) {
            sb2.append('x');
        }
        sb2.append(Character.toChars(0x1F600)).append("ekor");
        String hasil2 = ServerService.potongBarisLog(sb2.toString());
        String inti2 = hasil2.substring(0, hasil2.indexOf(" …[baris dipotong]"));
        assertEquals(ServerService.BATAS_BARIS_LOG, inti2.length());
        assertTrue(Character.isLowSurrogate(inti2.charAt(inti2.length() - 1)));
    }

    @Test
    public void bolehLogTickNetralJam_hanyaPertamaDanTiapTigaPuluh() {
        assertTrue(ServerService.bolehLogTickNetralJam(1));
        assertFalse(ServerService.bolehLogTickNetralJam(2));
        assertFalse(ServerService.bolehLogTickNetralJam(29));
        assertTrue(ServerService.bolehLogTickNetralJam(30));
        assertFalse(ServerService.bolehLogTickNetralJam(31));
        assertTrue(ServerService.bolehLogTickNetralJam(60));
        assertFalse(ServerService.bolehLogTickNetralJam(0));
    }

    @Test
    public void jamDiLuarMasaSertifikat_berkasTakAdaAman() {
        assertFalse(ServerService.jamDiLuarMasaSertifikat(null));
        assertFalse(ServerService.jamDiLuarMasaSertifikat(
                new java.io.File("/tidak/ada/ca.pem")));
    }

    @Test
    public void bolehTundaJam_berbatasTigaPuluh() {
        assertTrue(ServerService.bolehTundaJam(0));
        assertTrue(ServerService.bolehTundaJam(
                ServerService.BATAS_START_TERTUNDA_JAM - 1));
        assertFalse(ServerService.bolehTundaJam(
                ServerService.BATAS_START_TERTUNDA_JAM));
        assertFalse(ServerService.bolehTundaJam(
                ServerService.BATAS_START_TERTUNDA_JAM + 5));
        assertFalse(ServerService.bolehTundaJam(-1));
    }

    @Test
    public void putusanStartTunda_matriksKeputusan() {
        // Health mati atau autoRestart mati: berhenti diam apa pun sisanya.
        assertEquals(0, ServerService.putusanStartTunda(false, true, false, false));
        assertEquals(0, ServerService.putusanStartTunda(true, false, false, false));
        assertEquals(0, ServerService.putusanStartTunda(false, false, true, true));
        // Start masih berjalan: posting ulang, menang atas keadaan proses.
        assertEquals(1, ServerService.putusanStartTunda(true, true, true, false));
        assertEquals(1, ServerService.putusanStartTunda(true, true, true, true));
        // Proses masih hidup: tidak ada yang dikerjakan.
        assertEquals(0, ServerService.putusanStartTunda(true, true, false, true));
        // Proses mati dan tidak sedang start: mulai server.
        assertEquals(2, ServerService.putusanStartTunda(true, true, false, false));
    }

    // Audit 1363: sufiksPrerelease sebelumnya tak terjangkau uji JVM.
    // Nilai harapan diporting 1:1 dari pola POLA_SUFIKS_VERSI + find().
    @Test
    public void sufiksPrerelease_mengekstrakSufiksPrerelease() {
        assertEquals("", ServerService.sufiksPrerelease(null));
        assertEquals("", ServerService.sufiksPrerelease(""));
        assertEquals("", ServerService.sufiksPrerelease("1.37.5"));
        assertEquals("-alpha", ServerService.sufiksPrerelease("1.37.5-alpha"));
        assertEquals("-beta.2",
                ServerService.sufiksPrerelease(" 1.37.5-beta.2 "));
        assertEquals("", ServerService.sufiksPrerelease("v1.37.5"));
        assertEquals("", ServerService.sufiksPrerelease("1.37"));
        assertEquals("", ServerService.sufiksPrerelease("1.37.5-"));
        assertEquals("-RC.1", ServerService.sufiksPrerelease("10.0.1-RC.1"));
        assertEquals("-alpha",
                ServerService.sufiksPrerelease("1.37.5-alpha+x"));
        assertEquals("", ServerService.sufiksPrerelease("1.37.5.6"));
    }

    // Audit 1381: shorten dibuka package-private agar terjangkau uji JVM.
    // Nilai harapan diporting 1:1 dari badan shorten (satuan UTF-16,
    // pasangan surrogate tidak boleh terbelah).
    @Test
    public void ekorLogTelegram_menyamarkanSebelumMemotong() {
        String kotor = "login gagal untuk budi@mail.com dari 192.168.1.9";
        String aman = ServerService.ekorLogTelegram(kotor, 500);
        org.junit.Assert.assertFalse(aman.contains("budi@mail.com"));
        org.junit.Assert.assertFalse(aman.contains("192.168.1.9"));
        assertEquals("baris biasa tanpa rahasia",
                ServerService.ekorLogTelegram("baris biasa tanpa rahasia", 500));
        assertEquals("", ServerService.ekorLogTelegram(null, 500));
    }

    @Test
    public void shorten_memotongEkorDenganAman() {
        assertEquals("", ServerService.shorten(null, 5));
        assertEquals("", ServerService.shorten("", 3));
        assertEquals("abc", ServerService.shorten("abc", 5));
        assertEquals("abcdef", ServerService.shorten("abcdef", 6));
        assertEquals("def", ServerService.shorten("abcdef", 3));
        assertEquals("cdef", ServerService.shorten("a\uD83D\uDE00bcdef", 4));
        assertEquals("\uD83D\uDE00cdef",
                ServerService.shorten("ab\uD83D\uDE00cdef", 6));
        assertEquals("cdef", ServerService.shorten("ab\uD83D\uDE00cdef", 5));
        assertEquals("b\uD83D\uDE00cdef",
                ServerService.shorten("ab\uD83D\uDE00cdef", 7));
    }

    @Test
    public void writeText_bersihkanLamaYatimSaatFUtuh() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwwt1").toFile();
        java.io.File f = new java.io.File(dir, "data.txt");
        java.nio.file.Files.write(f.toPath(),
                "isi lama".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File lama = new java.io.File(dir, "data.txt.lama");
        java.nio.file.Files.write(lama.toPath(),
                "yatim".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ServerService.writeText(f, "isi baru");
        assertEquals("isi baru", new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(lama.exists());
    }

    @Test
    public void writeText_bersihkanSisaPulihSaatMenulis() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwwt3").toFile();
        java.io.File f = new java.io.File(dir, "data.txt");
        java.nio.file.Files.write(f.toPath(),
                "isi lama".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File sisa = new java.io.File(dir, "data.txt.pulih");
        java.nio.file.Files.write(sisa.toPath(),
                "sebagian".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ServerService.writeText(f, "isi baru");
        assertEquals("isi baru", new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(sisa.exists());
    }

    @Test
    public void writeText_pulihkanLamaSaatFHilangDanTulisGagal() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwwt2").toFile();
        java.io.File f = new java.io.File(dir, "data.txt");
        java.io.File lama = new java.io.File(dir, "data.txt.lama");
        java.nio.file.Files.write(lama.toPath(),
                "isi lama".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File penghalang = new java.io.File(dir, "data.txt.baru");
        assertTrue(penghalang.mkdir());
        java.nio.file.Files.write(
                new java.io.File(penghalang, "anak.txt").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean gagal = false;
        try {
            ServerService.writeText(f, "isi baru");
        } catch (Exception e) {
            gagal = true;
        }
        assertTrue(gagal);
        assertTrue(f.isFile());
        assertEquals("isi lama", new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(lama.exists());
    }

    @Test
    public void aksiPerluTrampolin_hanyaAksiPenyala() {
        assertTrue(ServerService.aksiPerluTrampolin(ServerService.ACTION_START));
        assertTrue(ServerService.aksiPerluTrampolin(ServerService.ACTION_RESTART));
        assertTrue(ServerService.aksiPerluTrampolin(ServerService.ACTION_TG_BACKUP));
        assertFalse(ServerService.aksiPerluTrampolin(ServerService.ACTION_STOP));
        assertFalse(ServerService.aksiPerluTrampolin("com.tasirin.vaultwardenhost.LAIN"));
        assertFalse(ServerService.aksiPerluTrampolin(null));
    }

    @Test
    public void akarPohonBak_akarTepatDanDiLuarPohon() {
        // Audit 2973: penanda swap terputus ditaruh di akar
        // pohon attachments/sends yang memuat target swap.
        assertEquals(new java.io.File("/data/attachments"),
                ServerService.akarPohonBak(
                        new java.io.File("/data/attachments/uuid-1/berkas.pdf")));
        assertEquals(new java.io.File("/data/sends"),
                ServerService.akarPohonBak(
                        new java.io.File("/data/sends/uuid-2/berkas.pdf")));
        assertEquals(new java.io.File("/data/attachments"),
                ServerService.akarPohonBak(
                        new java.io.File("/data/attachments/berkas.pdf")));
        assertNull(ServerService.akarPohonBak(
                new java.io.File("/data/db.sqlite3")));
        assertNull(ServerService.akarPohonBak(
                new java.io.File("/data/tls/cert.pem")));
        assertNull(ServerService.akarPohonBak(null));
    }

    @Test
    public void penandaBakPohon_diAkarPohonDanNullDiLuar()
            throws Exception {
        // Audit 2973: penanda swap terputus selalu di akar
        // pohon attachments/sends; di luar pohon tak ada
        // penanda (swap berkas biasa tak memicu sapuan).
        // Audit 3565: penanda unik per swap di akar pohon.
        java.io.File p1 = ServerService.penandaBakPohon(
                new java.io.File("/data/attachments/u1/f.bin"));
        java.io.File p2 = ServerService.penandaBakPohon(
                new java.io.File("/data/attachments/u1/f.bin"));
        assertEquals(new java.io.File("/data/attachments"),
                p1.getParentFile());
        assertTrue(ServerService.namaPenandaBakSah(p1.getName()));
        assertFalse(p1.getName().equals(p2.getName()));
        java.io.File p3 = ServerService.penandaBakPohon(
                new java.io.File("/data/sends/s1/x"));
        assertEquals(new java.io.File("/data/sends"),
                p3.getParentFile());
        // Audit 3565: bentuk lama polos tetap sah, nama
        // mirip tanpa pemisah tidak.
        assertTrue(ServerService.namaPenandaBakSah(".bak-terbuka"));
        assertFalse(ServerService.namaPenandaBakSah(".bak-terbukax"));
        assertFalse(ServerService.namaPenandaBakSah(null));
        assertNull(ServerService.penandaBakPohon(
                new java.io.File("/data/db.sqlite3")));
        assertNull(ServerService.penandaBakPohon(null));
    }

    @Test
    public void gantiAtomikInti_tukarRollbackDanBakYatim()
            throws Exception {
        // Audit 2973/2915: inti swap - berkas baru terpasang,
        // .bak dibersihkan sesudah sukses; kegagalan pasang
        // mengembalikan berkas lama dari .bak; .bak yatim
        // (berkas utama hilang) tidak menghapus data baru.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwswapinti").toFile();
        java.io.File out = new java.io.File(dir, "vaultwarden");
        java.io.File tmp = new java.io.File(dir, "vaultwarden.tmp");
        java.io.File bak = new java.io.File(dir, "vaultwarden.bak");
        java.nio.file.Files.write(out.toPath(),
                "lama".getBytes("UTF-8"));
        java.nio.file.Files.write(tmp.toPath(),
                "baru".getBytes("UTF-8"));
        ServerService.gantiAtomikInti(tmp, out);
        assertEquals("baru", new String(java.nio.file.Files
                .readAllBytes(out.toPath()), "UTF-8"));
        assertFalse(tmp.exists());
        assertFalse(bak.exists());
        // Pasang gagal (tmp tak ada): IOException dan berkas
        // lama kembali utuh dari .bak.
        boolean ioGagal = false;
        try {
            ServerService.gantiAtomikInti(tmp, out);
        } catch (java.io.IOException e) {
            ioGagal = true;
        }
        assertTrue(ioGagal);
        assertEquals("baru", new String(java.nio.file.Files
                .readAllBytes(out.toPath()), "UTF-8"));
        // .bak yatim: berkas utama hilang, .bak tertinggal,
        // swap baru tetap memasang berkas barunya.
        assertTrue(out.delete());
        java.nio.file.Files.write(bak.toPath(),
                "selamat".getBytes("UTF-8"));
        java.nio.file.Files.write(tmp.toPath(),
                "terbaru".getBytes("UTF-8"));
        ServerService.gantiAtomikInti(tmp, out);
        assertEquals("terbaru", new String(java.nio.file.Files
                .readAllBytes(out.toPath()), "UTF-8"));
        assertFalse(bak.exists());
    }

    @Test
    public void probeVersiBarisRaksasaBerbatasAudit3727()
            throws Exception {
        // Audit 3727: satu baris tanpa newline jauh di atas
        // cap tak termaterialisasi utuh dan sisa barisnya
        // dibuang sampai newline, bukan menelan baris sah
        // berikutnya.
        StringBuilder raksasa = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            raksasa.append('x');
        }
        java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.StringReader(
                        raksasa + "\nvaultwarden 1.32.0\n"));
        String pertama = ServerService.bacaBarisBerbatas(r, 8192);
        assertTrue(pertama.length() <= 8192
                + ServerService.PENANDA_BARIS_DIPOTONG.length());
        assertEquals("vaultwarden 1.32.0",
                ServerService.bacaBarisBerbatas(r, 8192));
    }

    @Test
    public void bacaBarisBerbatas_barisNormalTakBerubah() throws Exception {
        // Audit 3362: baris normal (termasuk CRLF, baris kosong,
        // dan baris terakhir tanpa '\n') kembali utuh seperti
        // readLine; EOF sesudahnya mengembalikan null.
        java.io.StringReader r = new java.io.StringReader(
                "satu\n\ndua\r\ntiga");
        assertEquals("satu", ServerService.bacaBarisBerbatas(r, 8192));
        assertEquals("", ServerService.bacaBarisBerbatas(r, 8192));
        assertEquals("dua", ServerService.bacaBarisBerbatas(r, 8192));
        assertEquals("tiga", ServerService.bacaBarisBerbatas(r, 8192));
        assertNull(ServerService.bacaBarisBerbatas(r, 8192));
        assertNull(ServerService.bacaBarisBerbatas(
                new java.io.StringReader(""), 8192));
        assertNull(ServerService.bacaBarisBerbatas(null, 8192));
        assertNull(ServerService.bacaBarisBerbatas(
                new java.io.StringReader("x\n"), 0));
    }

    @Test
    public void bacaBarisBerbatas_barisPanjangDipotongPadaCap() throws Exception {
        // Audit 3362: baris melewati cap dipotong pada cap, sisa
        // baris dibuang (baca berikut mulai di baris sesudahnya),
        // dan hasilnya memakai penanda yang sama seperti
        // potongBarisLog.
        StringBuilder panjang = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            panjang.append('a');
        }
        java.io.StringReader r = new java.io.StringReader(
                panjang.toString() + "\nxy\n");
        assertEquals("aaaaa" + ServerService.PENANDA_BARIS_DIPOTONG,
                ServerService.bacaBarisBerbatas(r, 5));
        assertEquals("xy", ServerService.bacaBarisBerbatas(r, 5));
        assertNull(ServerService.bacaBarisBerbatas(r, 5));
        // Audit 3362: baris panjang tanpa '\n' penutup di EOF
        // ikut dipotong.
        java.io.StringReader tanpaNl = new java.io.StringReader("abcdefgh");
        assertEquals("abc" + ServerService.PENANDA_BARIS_DIPOTONG,
                ServerService.bacaBarisBerbatas(tanpaNl, 3));
        assertNull(ServerService.bacaBarisBerbatas(tanpaNl, 3));
    }

    @Test
    public void bacaBarisBerbatas_takBelahSurrogate() throws Exception {
        // Audit 3362: pasangan surrogate yang terbelah cap ikut
        // pola potongBarisLog - high surrogate telanjang di ujung
        // dibuang; pasangan utuh di dalam cap dipertahankan.
        java.io.StringReader belah = new java.io.StringReader(
                "ab\uD83D\uDE00cd\n");
        assertEquals("ab" + ServerService.PENANDA_BARIS_DIPOTONG,
                ServerService.bacaBarisBerbatas(belah, 3));
        java.io.StringReader utuh = new java.io.StringReader(
                "a\uD83D\uDE00b\n");
        assertEquals("a\uD83D\uDE00b",
                ServerService.bacaBarisBerbatas(utuh, 8192));
    }

    @Test
    public void bacaBarisBerbatas_hasilTersimpanSamaDenganDulu() throws Exception {
        // Audit 3362: baris panjang yang dibaca berbatas, sesudah
        // lewat potongBarisLog di appendLog, tersimpan identik
        // dengan baris penuh yang dipotong saat disimpan dulu -
        // penanda tak hilang dan tak ganda.
        StringBuilder panjang = new StringBuilder();
        for (int i = 0; i < ServerService.BATAS_BARIS_LOG + 5000; i++) {
            panjang.append('z');
        }
        String penuh = panjang.toString();
        java.io.StringReader r = new java.io.StringReader(penuh + "\n");
        String terbaca = ServerService.bacaBarisBerbatas(
                r, ServerService.BATAS_BARIS_LOG);
        assertEquals(ServerService.potongBarisLog(penuh),
                ServerService.potongBarisLog(terbaca));
    }

    @Test
    public void bacaBarisBerbatas_belahSurrogateSatuSpasiEkstra() throws Exception {
        // Audit 3362: deviasi komposisi yang dicatat (bukan cacat)
        // - pasangan surrogate yang terbelah TEPAT di cap 8.192,
        // sesudah lewat potongBarisLog di appendLog, menyimpan
        // satu spasi ekstra sebelum penanda (penanda helper ikut
        // terpotong ulang); isi baris tak berubah.
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < ServerService.BATAS_BARIS_LOG - 1; i++) {
            s.append('a');
        }
        s.append("\uD83D\uDE00");
        for (int i = 0; i < 10; i++) {
            s.append('b');
        }
        String penuh = s.toString();
        java.io.StringReader r = new java.io.StringReader(penuh + "\n");
        String terbaca = ServerService.bacaBarisBerbatas(
                r, ServerService.BATAS_BARIS_LOG);
        String lama = ServerService.potongBarisLog(penuh);
        String baru = ServerService.potongBarisLog(terbaca);
        assertEquals(lama.length() + 1, baru.length());
        assertTrue(baru.startsWith(
                lama.substring(0, ServerService.BATAS_BARIS_LOG - 1)));
        assertTrue(baru.endsWith(ServerService.PENANDA_BARIS_DIPOTONG));
    }

    @Test
    public void tulisCrashLogKeBerkas_tautanTanamanDihapusTargetUtuh() throws Exception {
        // Audit 3367: crash-last.log berupa tautan tanaman - tautan
        // dihapus (logFileAman, seperti flushLogFileLocked), target
        // utuh, crash log baru tertulis sebagai berkas biasa.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3367a").toFile();
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "crash-last.log");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        ServerService.tulisCrashLogKeBerkas(tautan, "ISI-CRASH\n");
        assertEquals("SENTINEL-TARGET\n", new String(java.nio.file.Files.readAllBytes(target.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(java.nio.file.Files.isSymbolicLink(tautan.toPath()));
        assertTrue(tautan.isFile());
        assertEquals("ISI-CRASH\n", new String(java.nio.file.Files.readAllBytes(tautan.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void tulisCrashLogKeBerkas_biasaDitulisUlangDirektoriDitolak() throws Exception {
        // Audit 3367: berkas biasa ditimpa utuh (isi basi terpotong),
        // berkas yang belum ada dibuat, direktori bernama
        // crash-last.log ditolak fail-closed.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3367b").toFile();
        java.io.File biasa = new java.io.File(dir, "crash-last.log");
        java.nio.file.Files.write(biasa.toPath(),
                "ISI-BASI-PANJANG\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ServerService.tulisCrashLogKeBerkas(biasa, "BARU\n");
        assertEquals("BARU\n", new String(java.nio.file.Files.readAllBytes(biasa.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        java.io.File belumAda = new java.io.File(dir, "belum.log");
        ServerService.tulisCrashLogKeBerkas(belumAda, "X\n");
        assertTrue(belumAda.isFile());
        java.io.File direktori = new java.io.File(dir, "folder.log");
        assertTrue(direktori.mkdir());
        boolean gagal = false;
        try {
            ServerService.tulisCrashLogKeBerkas(direktori, "X\n");
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        boolean gagalNull = false;
        try {
            ServerService.tulisCrashLogKeBerkas(null, "X\n");
        } catch (java.io.IOException e) {
            gagalNull = true;
        }
        assertTrue(gagalNull);
    }

    @Test
    public void bacaCrashLogDariBerkas_biasaTerbacaTautanDitolak() throws Exception {
        // Audit 3367: berkas biasa terbaca utuh (UTF-8 multibita +
        // normalisasi CRLF dan newline akhir sama seperti dulu);
        // tautan tanaman ke /proc/version ditolak - padahal baca
        // mentah lewat tautan itu akan mengembalikan isi /proc.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3367c").toFile();
        java.io.File biasa = new java.io.File(dir, "crash-last.log");
        java.nio.file.Files.write(biasa.toPath(),
                "baris satu\r\nbaris dua \u2026 \u00e9".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("baris satu\nbaris dua \u2026 \u00e9\n",
                ServerService.bacaCrashLogDariBerkas(biasa));
        java.io.File tautan = new java.io.File(dir, "tautan.log");
        java.io.File proc = new java.io.File("/proc/version");
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(tautan.toPath(), proc.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        // Audit 3367: fixture pembeda - target mentah memang
        // terbaca, jadi penolakan di bawah terbukti dari
        // validasi, bukan dari berkas yang tak bisa dibaca.
        assertTrue(new String(java.nio.file.Files.readAllBytes(proc.toPath()),
                java.nio.charset.StandardCharsets.UTF_8).length() > 0);
        boolean gagal = false;
        try {
            ServerService.bacaCrashLogDariBerkas(tautan);
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        java.io.File hilang = new java.io.File(dir, "hilang.log");
        boolean gagalHilang = false;
        try {
            ServerService.bacaCrashLogDariBerkas(hilang);
        } catch (java.io.IOException e) {
            gagalHilang = true;
        }
        assertTrue(gagalHilang);
    }

    @Test
    public void pilihHostLan_ipv4MenangTanpaIpv4Loopback() {
        // Audit 3368: IPv4 pertama menang (walau bukan pertama di
        // daftar); tanpa IPv4 - daftar kosong, null, atau hanya
        // IPv6 - jatuh ke 127.0.0.1, bukan IPv6 pertama.
        assertEquals("127.0.0.1", ServerService.pilihHostLan(null));
        assertEquals("127.0.0.1", ServerService.pilihHostLan(
                new java.util.ArrayList<String>()));
        assertEquals("192.168.1.5", ServerService.pilihHostLan(
                java.util.Arrays.asList("192.168.1.5", "2001:db8::1")));
        assertEquals("192.168.1.5", ServerService.pilihHostLan(
                java.util.Arrays.asList("2001:db8::1", "192.168.1.5")));
        assertEquals("10.0.0.2", ServerService.pilihHostLan(
                java.util.Arrays.asList("10.0.0.2", "10.0.0.3")));
        assertEquals("127.0.0.1", ServerService.pilihHostLan(
                java.util.Arrays.asList("2001:db8::1", "fe80::1")));
        assertEquals("10.0.0.2", ServerService.pilihHostLan(
                java.util.Arrays.asList(null, "", "10.0.0.2")));
        assertEquals("127.0.0.1", ServerService.pilihHostLan(
                java.util.Arrays.asList("", null)));
    }

    @Test
    public void lanHanyaIpv6_hanyaBilaAdaIpv6TanpaIpv4() {
        // Audit 3368: benar hanya bila ada IPv6 dan tak ada IPv4.
        assertFalse(ServerService.lanHanyaIpv6(null));
        assertFalse(ServerService.lanHanyaIpv6(
                new java.util.ArrayList<String>()));
        assertFalse(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList("192.168.1.5")));
        assertFalse(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList("2001:db8::1", "192.168.1.5")));
        assertFalse(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList(null, "")));
        assertTrue(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList("2001:db8::1")));
        assertTrue(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList("2001:db8::1", "fe80::1")));
        assertTrue(ServerService.lanHanyaIpv6(
                java.util.Arrays.asList(null, "2001:db8::1")));
    }

    @Test
    public void pesanLanMati_ipv6OnlyDiagnosisJujurMatiTotalPesanLama() {
        // Audit 3382: keputusan diagnosis yang diekstrak dari
        // peringatkanIpBerubah() - LAN hanya-IPv6: diagnosis jujur
        // (tak ada IPv4, DOMAIN loopback), bukan "semua antarmuka
        // turun"; LAN mati total (tak ada alamat) - pesan lama tetap.
        String ipv6 = ServerService.pesanLanMati(
                java.util.Arrays.asList("2001:db8::1", "fe80::1"));
        assertTrue(ipv6.contains("LAN hanya-IPv6"));
        assertTrue(ipv6.contains("127.0.0.1"));
        assertTrue(ipv6.contains("TIDAK di-restart"));
        assertFalse(ipv6.contains("semua antarmuka turun"));
        String mati = "[app] Jaringan LAN tidak terdeteksi (semua"
                + " antarmuka turun) - server TIDAK di-restart;"
                + " menunggu jaringan pulih.";
        assertEquals(mati, ServerService.pesanLanMati(
                new java.util.ArrayList<String>()));
        assertEquals(mati, ServerService.pesanLanMati(null));
        assertEquals(mati, ServerService.pesanLanMati(
                java.util.Arrays.asList("", null)));
    }
    private static String besar3586() {
        char[] isi = new char[5000];
        java.util.Arrays.fill(isi, 'x');
        return new String(isi);
    }
}
