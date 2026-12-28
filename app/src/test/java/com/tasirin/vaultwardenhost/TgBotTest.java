package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class TgBotTest {

    @Test
    public void kunciPeringatanUntukDihapus_sapuanKedaluwarsaDanPengecualian() {
        String awalan = TgBot.KEY_TG_WARN_ASING_PREFIX;
        long kini = 40L * 24 * 3600_000L;
        java.util.Map<String, Object> semua =
                new java.util.HashMap<>();
        semua.put(awalan + "1", kini - 1000L);
        semua.put(awalan + "2", kini
                - TgBot.MASA_CAP_PERINGATAN_ASING_MS - 1L);
        semua.put(awalan + "3", "bukan-angka");
        semua.put("kunci_lain", 123L);
        semua.put(awalan + "9", 1L);
        java.util.Set<String> buang =
                TgBot.kunciPeringatanUntukDihapus(
                        semua, awalan + "9", kini);
        assertEquals(2, buang.size());
        assertTrue(buang.contains(awalan + "2"));
        assertTrue(buang.contains(awalan + "3"));
        assertFalse(buang.contains(awalan + "9"));
        assertFalse(buang.contains(awalan + "1"));
    }

    @Test
    public void kunciPeringatanUntukDihapus_diLuarBatasYangTertuaDibuang() {
        String awalan = TgBot.KEY_TG_WARN_ASING_PREFIX;
        long kini = 40L * 24 * 3600_000L;
        java.util.Map<String, Object> semua =
                new java.util.HashMap<>();
        for (int i = 0; i < 70; i++) {
            semua.put(awalan + i, kini - 70_000L + i * 1000L);
        }
        java.util.Set<String> buang =
                TgBot.kunciPeringatanUntukDihapus(
                        semua, awalan + "baru", kini);
        assertEquals(7, buang.size());
        assertTrue(buang.contains(awalan + "0"));
        assertTrue(buang.contains(awalan + "6"));
        assertFalse(buang.contains(awalan + "7"));
        assertFalse(buang.contains(awalan + "baru"));
    }

    @Test
    public void himpunanSesudahSelesai_hanyaIdentitasPersisYangHilang() {
        java.util.Set<String> lama = new java.util.HashSet<>(
                java.util.Arrays.asList(
                        TgBot.entriHapusTertundaPenuh(
                                111L, 22, false, 1L, 1L),
                        TgBot.entriHapusTertundaPenuh(
                                111L, 22, true, 1L, 1L),
                        TgBot.entriHapusTertundaPenuh(
                                111L, 23, false, 1L, 1L)));
        java.util.Set<String> hasil =
                TgBot.himpunanSesudahSelesai(
                        lama, 111L, 22, false, 0L);
        assertEquals(2, hasil.size());
        assertFalse(TgBot.entriHapusMasihAda(
                hasil, 111L, 22, false, 0L));
        assertTrue(TgBot.entriHapusMasihAda(
                hasil, 111L, 22, true, 0L));
        assertTrue(TgBot.entriHapusMasihAda(
                hasil, 111L, 23, false, 0L));
    }

    @Test
    public void himpunanSesudahSelesai_takCocokNullDanSemuaCocokKosong() {
        java.util.Set<String> lama = new java.util.HashSet<>(
                java.util.Collections.singleton(
                        TgBot.entriHapusTertundaPenuh(
                                111L, 22, false, 1L, 1L)));
        assertNull(TgBot.himpunanSesudahSelesai(
                        lama, 999L, 22, false, 0L));
        java.util.Set<String> hasil =
                TgBot.himpunanSesudahSelesai(
                        lama, 111L, 22, false, 0L);
        assertNotNull(hasil);
        assertTrue(hasil.isEmpty());
    }

    @Test
    public void tambahEntriHapus_himpunanKosongJadiSatuEntri() {
        java.util.Set<Long> milik = new java.util.HashSet<>();
        java.util.Set<Long> asingS = new java.util.HashSet<>();
        int[] jumlah = new int[1];
        java.util.Set<String> hasil = TgBot.tambahEntriHapus(
                null, 111L, 22, false, 1000L, 500L,
                milik, asingS, jumlah);
        assertEquals(1, hasil.size());
        long[] u = TgBot.uraiEntriHapusTertunda(
                hasil.iterator().next());
        assertEquals(111L, u[0]);
        assertEquals(22L, u[1]);
        assertEquals(0L, u[2]);
        assertEquals(1000L, u[3]);
        assertTrue(milik.isEmpty());
        assertTrue(asingS.isEmpty());
        assertEquals(0, jumlah[0]);
    }

    @Test
    public void tambahEntriHapus_duplikatIdentitasDitolak() {
        java.util.Set<String> lama = new java.util.HashSet<>(
                java.util.Collections.singleton(
                        TgBot.entriHapusTertundaPenuh(
                                111L, 22, false, 1L, 1L)));
        assertNull(TgBot.tambahEntriHapus(
                lama, 111L, 22, false, 2000L, 900L,
                new java.util.HashSet<>(),
                new java.util.HashSet<>(), new int[1]));
        assertNotNull(TgBot.tambahEntriHapus(
                lama, 111L, 22, true, 2000L, 900L,
                new java.util.HashSet<>(),
                new java.util.HashSet<>(), new int[1]));
    }

    @Test
    public void tambahEntriHapus_pangkasanMengklasifikasiRuangTerbuang() {
        java.util.Set<String> lama = new java.util.HashSet<>();
        for (int i = 0; i < TgBot.BATAS_ENTRI_HAPUS_TERTUNDA; i++) {
            lama.add(TgBot.entriHapusTertundaPenuh(
                    5000L + i, 7, true, 100L + i, 50L));
        }
        java.util.Set<Long> milik = new java.util.HashSet<>();
        java.util.Set<Long> asingS = new java.util.HashSet<>();
        int[] jumlah = new int[1];
        java.util.Set<String> hasil = TgBot.tambahEntriHapus(
                lama, 999L, 1, false, 9_999L, 9_999L,
                milik, asingS, jumlah);
        assertEquals(TgBot.BATAS_ENTRI_HAPUS_TERTUNDA,
                hasil.size());
        assertTrue(TgBot.entriHapusMasihAda(hasil, 999L, 1, false, 0L));
        assertTrue(asingS.contains(5000L));
        assertTrue(milik.isEmpty());
        assertEquals(0, jumlah[0]);
    }

    @Test
    public void updateDariChatResmi_anggotaGrupTakMerantaiAudit3672()
            throws Exception {
        String grup = "{\"message\":{\"chat\":{\"id\":-100123},"
                + "\"from\":{\"id\":999,\"username\":\"anggota\"}}}";
        assertFalse(TgBot.updateDariChatResmi(
                new JSONObject(grup), "-100123,555"));
        String pemilik = "{\"message\":{\"chat\":{\"id\":-100123},"
                + "\"from\":{\"id\":555}}}";
        assertTrue(TgBot.updateDariChatResmi(
                new JSONObject(pemilik), "-100123,555"));
        String pribadi = "{\"message\":{\"chat\":{\"id\":555},"
                + "\"from\":{\"id\":555}}}";
        assertTrue(TgBot.updateDariChatResmi(
                new JSONObject(pribadi), "555"));
        String callbackAnggota = "{\"callback_query\":{"
                + "\"message\":{\"chat\":{\"id\":-100123}},"
                + "\"from\":{\"id\":999}}}";
        assertFalse(TgBot.updateDariChatResmi(
                new JSONObject(callbackAnggota), "-100123,555"));
        assertTrue(TgBot.pengirimRantaiDiizinkan("555", 555, 0, ""));
        assertFalse(TgBot.pengirimRantaiDiizinkan(
                "-100123", -100123, 555, ""));
    }

    @Test
    public void konfigBeratMasihSamaAudit3673() {
        assertTrue(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "1:a", "555", "hash"));
        assertTrue(TgBot.konfigBeratMasihSama(
                "1:a", "555", "", " 1:a ", " 555 ", null));
        assertFalse(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "2:b", "555", "hash"));
        assertFalse(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "1:a", "", "hash"));
        assertFalse(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "1:a", "777", "hash"));
        assertFalse(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "1:a", "555", "lain"));
        assertFalse(TgBot.konfigBeratMasihSama(
                "1:a", "555", "hash", "1:a", "555", ""));
        assertFalse(TgBot.konfigBeratMasihSama(
                "", "555", "", "", "555", ""));
    }

    @Test
    public void pollPerluLanjutan_hanyaBilaAdaUpdate() {
        // Audit 2588: rantai poll lanjutan hanya saat poll
        // sebelumnya memproses update; poll kosong berhenti.
        assertFalse(TgBot.pollPerluLanjutan(0));
        assertFalse(TgBot.pollPerluLanjutan(-1));
        assertTrue(TgBot.pollPerluLanjutan(1));
        assertTrue(TgBot.pollPerluLanjutan(10));
    }

    @Test
    public void dalamJedaInfo_batasSepuluhDetik() {
        // Audit 2789: di dalam 10 detik sejak info terakhir =
        // masih jeda; jam mundur gagal-terbuka.
        assertTrue(TgBot.dalamJedaInfo(1_000L, 5_000L));
        assertTrue(!TgBot.dalamJedaInfo(1_000L, 11_000L));
        assertTrue(!TgBot.dalamJedaInfo(0L, 5_000L));
        assertTrue(!TgBot.dalamJedaInfo(9_000L, 5_000L));
    }

    @Test
    public void dalamJedaBerat_batasDanJamMundur() {
        // Audit 589: jeda 30 dtk sesudah stempel berakhir; belum pernah
        // ada tugas (0) dan jam mundur selalu gagal-terbuka.
        assertFalse(TgBot.dalamJedaBerat(0, 100_000));
        assertTrue(TgBot.dalamJedaBerat(100_000, 100_000));
        assertTrue(TgBot.dalamJedaBerat(100_000, 129_999));
        assertFalse(TgBot.dalamJedaBerat(100_000, 130_000));
        assertFalse(TgBot.dalamJedaBerat(100_000, 200_000));
        assertFalse(TgBot.dalamJedaBerat(100_000, 50_000));
    }

    @Test
    public void galatHapusSesaat_hanyaGalatJaringanYangDicobaLagi() {
        assertTrue(TgBot.galatHapusSesaat(new java.net.SocketTimeoutException("t")));
        assertTrue(TgBot.galatHapusSesaat(new java.net.ConnectException("t")));
        assertTrue(TgBot.galatHapusSesaat(new java.net.UnknownHostException("t")));
        assertTrue(TgBot.galatHapusSesaat(new java.net.SocketException("reset")));
        assertTrue(TgBot.galatHapusSesaat(new java.io.IOException("aliran putus")));
        assertFalse(TgBot.galatHapusSesaat(
                new javax.net.ssl.SSLHandshakeException("sertifikat")));
        assertFalse(TgBot.galatHapusSesaat(new java.io.IOException(
                "Redirect Telegram ditolak: https://contoh.invalid")));
        assertFalse(TgBot.galatHapusSesaat(new IllegalStateException("bug")));
        assertFalse(TgBot.galatHapusSesaat(null));
    }

    @Test
    public void peringatkanHapusPinAbaikanContextNull() {
        assertTrue(TgBot.sudahUjiHapus(null));
        TgBot.peringatkanBilaTakBisaHapus(null, true, 123456789L);
        TgBot.peringatkanBilaTakBisaHapus(null, false, -1001234567890L);
        assertTrue(TgBot.sudahUjiHapus(null));
    }

    @Test
    public void argumenVersiValid_terimaVersiDanTerbaru() {
        assertTrue(TgBot.argumenVersiValid(null));
        assertTrue(TgBot.argumenVersiValid(""));
        assertTrue(TgBot.argumenVersiValid("1.32.0"));
        assertTrue(TgBot.argumenVersiValid("v1.32.0"));
        assertTrue(TgBot.argumenVersiValid("terbaru"));
        assertTrue(TgBot.argumenVersiValid("latest"));
        assertFalse(TgBot.argumenVersiValid("abc"));
        assertFalse(TgBot.argumenVersiValid("1.32.x"));
    }

    @Test
    public void sidikMenu_stabilDanUnikPerToken() {
        String a1 = TgBot.sidikMenu("123:ABC");
        String a2 = TgBot.sidikMenu("  123:ABC  ");
        String b = TgBot.sidikMenu("123:ABD");
        assertEquals(64, a1.length());
        assertTrue(a1.matches("[0-9a-f]+"));
        assertEquals(a1, a2);
        assertFalse(a1.equals(b));
        assertEquals("", TgBot.sidikMenu(null));
        assertEquals("", TgBot.sidikMenu("   "));
    }

    @Test
    public void durationText_formatStabil() {
        assertEquals("0 detik", TgBot.durationText(0));
        assertEquals("5 detik", TgBot.durationText(5000));
        assertEquals("3 menit 4 detik", TgBot.durationText((3 * 60 + 4) * 1000L));
        assertEquals("1 jam 2 menit", TgBot.durationText((3600 + 120) * 1000L));
        assertEquals("25 jam 0 menit", TgBot.durationText(25L * 3600 * 1000));
        // Audit 991: varian ber-satuan pemanggil (UI) memakai satuan
        // yang diteruskan, bentuk strukturnya sama persis.
        assertEquals("0 sec", TgBot.durationText(0, "hr", "min", "sec"));
        assertEquals("3 min 4 sec", TgBot.durationText((3 * 60 + 4) * 1000L, "hr", "min", "sec"));
        assertEquals("1 hr 2 min", TgBot.durationText((3600 + 120) * 1000L, "hr", "min", "sec"));
    }

    @Test
    public void tombolKedaluwarsa_batas24Jam() {
        long kini = 1_000_000_000L;
        assertTrue(TgBot.tombolKedaluwarsa(0, kini));
        assertFalse(TgBot.tombolKedaluwarsa(kini, kini));
        assertFalse(TgBot.tombolKedaluwarsa(kini - 23L * 3600 * 1000, kini));
        assertTrue(TgBot.tombolKedaluwarsa(kini - 25L * 3600 * 1000, kini));
    }

    @Test
    public void tombolKedaluwarsa_tanggalMasaDepanDitolak() {
        long kini = 1_000_000_000L;
        assertFalse(TgBot.tombolKedaluwarsa(kini + 60_000L, kini));
        assertTrue(TgBot.tombolKedaluwarsa(kini + 3600_000L, kini));
    }

    @Test
    public void mundurTakMenurunkanTandaAir() {
        long maks = 1_700_000_000_000L;
        TgBot.catatWall(maks);
        long mundur = maks - 3600_000L;
        assertTrue(TgBot.jamMundur(mundur));
        assertTrue(TgBot.catatMundurDanBolehIngatkan(mundur));

        assertTrue(TgBot.jamMundur(mundur));
        assertFalse(TgBot.jamMundur(maks));
        TgBot.catatWall(maks);
    }

    @Test
    public void peringatanMundur_maksSatuKaliSejam() {
        assertTrue(TgBot.peringatanMundurJatuhTempo(1000, 0));
        assertFalse(TgBot.peringatanMundurJatuhTempo(1000, 1000));
        assertFalse(TgBot.peringatanMundurJatuhTempo(1000 + 3599_999L, 1000));
        assertTrue(TgBot.peringatanMundurJatuhTempo(1000 + 3600_000L, 1000));
        assertTrue(TgBot.peringatanMundurJatuhTempo(500, 1000));
    }

    @Test
    public void restoreConfirm_terimaVarianYa() {
        assertTrue(TgBot.isRestoreConfirm("YA"));
        assertTrue(TgBot.isRestoreConfirm("ya"));
        assertTrue(TgBot.isRestoreConfirm(" yes "));
        assertTrue(TgBot.isRestoreConfirm("konfirmasi"));
        assertTrue(TgBot.isRestoreConfirm("confirm"));
        assertTrue(TgBot.isRestoreConfirm(" Konfirmasi "));
    }

    @Test
    public void menuPayload_memuatSemuaPerintah() {
        String json = TgBot.menuPayload();
        assertTrue(json.startsWith("{\"commands\":["));
        for (String c : new String[]{"status", "log", "uptime", "alive", "backup",
                "restore", "ca", "cabackup", "careset", "crashlog", "versi", "update", "webvault", "start", "stop",
                "restart", "login", "logout", "help"}) {
            assertTrue("hilang: " + c, json.contains("\"" + c + "\""));
        }
        assertEquals(19, TgBot.daftarPerintahMenu().length);
    }

    @Test
    public void webVaultBerubah_hanyaPesanUpdated() {
        assertTrue(TgBot.webVaultBerubah("Web vault updated di /sdcard/vaultwarden/web-vault"));
        assertFalse(TgBot.webVaultBerubah("Web vault sudah versi terbaru: v1.37.3"));
        assertFalse(TgBot.webVaultBerubah("Web vault v1.37.2 terpasang; cek versi gagal."));
        assertFalse(TgBot.webVaultBerubah("Database updated di /sdcard/vaultwarden"));
        assertFalse(TgBot.webVaultBerubah(null));
        assertFalse(TgBot.webVaultBerubah(""));
    }

    @Test
    public void webVaultBerubah_markerMesin() {
        assertTrue(TgBot.webVaultBerubah("Web vault updated di /x " + Updater.WV_UPDATED_MARKER));
        assertTrue(TgBot.webVaultBerubah("Web vault updated di /sdcard/vaultwarden/web-vault"));
    }

    @Test
    public void bolehTahuStatusGrupDanPin() {
        assertTrue(TgBot.bolehTahuStatus(false, false, false));
        assertTrue(TgBot.bolehTahuStatus(true, false, true));
        assertFalse(TgBot.bolehTahuStatus(true, false, false));
        assertFalse(TgBot.bolehTahuStatus(false, true, true));
        assertFalse(TgBot.bolehTahuStatus(true, true, true));
        String netral = TgBot.keyboardMenu(TgBot.MENU_UTAMA, false);
        assertFalse(netral.contains("\"/start\""));
        assertFalse(netral.contains("\"/stop\""));
    }

    @Test
    public void keyboardMenu_utamaMemuatKategori() {
        String json = TgBot.keyboardMenu(TgBot.MENU_UTAMA);
        assertTrue(json.startsWith("{\"inline_keyboard\":["));
        assertTrue(json.endsWith("]}"));
        for (String c : new String[]{"m:status", "m:kontrol", "m:backup", "m:update",
                "m:sertifikat", "m:info"}) {
            assertTrue("hilang: " + c, json.contains("\"" + c + "\""));
        }

        assertEquals(json, TgBot.keyboardMenu("tidak-ada"));
        assertTrue(TgBot.panelMenuValid(TgBot.MENU_KONTROL));
        assertFalse(TgBot.panelMenuValid("batal"));
        assertFalse(TgBot.panelMenuValid(null));
        assertEquals("{\"inline_keyboard\":[["
                        + "{\"text\":\"A\",\"callback_data\":\"m:utama\"},"
                        + "{\"text\":\"B\",\"callback_data\":\"/stop\"}]]}",
                TgBot.rakitKeyboard(new String[][]{
                        {"A", "m:utama"}, {"B", "/stop"},
                }));
    }

    @Test
    public void namaPerintah_kupasSuffixAtBotGrup() {
        assertEquals("ca", TgBot.namaPerintah("/ca"));
        assertEquals("ca", TgBot.namaPerintah("/ca@NamaBot"));
        assertEquals("ca", TgBot.namaPerintah("/CA@NamaBot arg"));
        assertEquals("stop", TgBot.namaPerintah("/stop@Bot 123456"));
        assertEquals("", TgBot.namaPerintah(null));
    }

    @Test
    public void namaPerintah_duaTokeniserSepakatPadaInputSama() {
        // Audit 3144: dulu kedua tokeniser memakai
        // himpunan spasi berbeda - "/status\u2028arg"
        // dibaca "status" oleh satu pihak dan
        // "status\u2028arg" oleh pihak lain, sehingga
        // perbandingan dasar-vs-verifikasi salah vonis.
        // Koreksi (tindak lanjut): contoh awal memakai
        // U+0085 NEL - ternyata BUKAN whitespace menurut
        // Character.isWhitespace (JDK 17), jadi kedua
        // tokeniser tak pernah berbeda di situ dan tes
        // awal gagal di CI. Pemisah yang benar-benar
        // berbeda adalah U+2028 (LINE SEPARATOR).
        assertEquals("status", TgBot.namaPerintah("/status\u2028arg"));
        assertEquals("status",
                TgBot.namaPerintahUntukBot("/status\u2028arg", "BotKu"));
        assertEquals("status", TgBot.namaPerintah("\u2028/status"));
        assertEquals("status",
                TgBot.namaPerintahUntukBot("\u2028/status", "BotKu"));
        assertEquals("status", TgBot.namaPerintah("/status arg"));
        assertEquals("status",
                TgBot.namaPerintahUntukBot("/status arg", "BotKu"));
        assertEquals("start", TgBot.namaPerintah("/start@BotKu"));
        assertEquals("start",
                TgBot.namaPerintahUntukBot("/start@BotKu", "BotKu"));
        // Audit 3330: NEL kini pemisah bagi keduanya - invarian
        // Audit 3330: Audit 3144 (keduanya SEPAKAT) tetap terjaga:
        // Audit 3330: dulu sepakat tokennya utuh, kini sepakat
        // Audit 3330: terpisah di NEL.
        assertEquals("status",
                TgBot.namaPerintah("/status\u0085arg"));
        assertEquals("status",
                TgBot.namaPerintahUntukBot("/status\u0085arg", "BotKu"));
        // Audit 3258: spasi tak-putus U+00A0 pemisah bagi keduanya -
        // keduanya memakai helper spasiPemisah yang sama.
        assertEquals("stop", TgBot.namaPerintah("/stop\u00A0123456"));
        assertEquals("stop",
                TgBot.namaPerintahUntukBot("/stop\u00A0123456", "BotKu"));
        // Audit 3313: karakter format zero-width pemisah bagi
        // Audit 3313: keduanya - BOM di awal, ZWSP/ZWJ/ZWNJ/WORD
        // Audit 3313: JOINER di tengah perintah.
        assertEquals("stop", TgBot.namaPerintah("/stop\u200B123456"));
        assertEquals("stop",
                TgBot.namaPerintahUntukBot("/stop\u200B123456", "BotKu"));
        assertEquals("stop", TgBot.namaPerintah("\uFEFF/stop"));
        assertEquals("stop",
                TgBot.namaPerintahUntukBot("\uFEFF/stop", "BotKu"));
        assertEquals("status", TgBot.namaPerintah("/status\u200Darg"));
        assertEquals("status",
                TgBot.namaPerintahUntukBot("/status\u200Darg", "BotKu"));
        // Audit 3144: perbedaan yang SENGAJA
        // dipertahankan - sufiks bot lain tetap
        // ditolak verifikasi.
        assertEquals("start", TgBot.namaPerintah("/start@BotLain"));
        assertEquals("",
                TgBot.namaPerintahUntukBot("/start@BotLain", "BotKu"));
    }

    @Test
    public void awalAkhirToken_pisahSpasiTakPutus() {
        // Audit 3258: awalToken/akhirToken memakai spasiPemisah -
        // spasi tak-putus kini pemisah, U+0085 bukan.
        // Audit 3330: U+0085 kini pemisah juga (NEL, Cc).
        assertEquals(0, TgBot.awalToken("/stop\u00A0123456"));
        assertEquals(5, TgBot.akhirToken("/stop\u00A0123456", 0));
        assertEquals(1, TgBot.awalToken("\u00A0/stop"));
        assertEquals(5, TgBot.akhirToken("/stop\u2028123456", 0));
        assertEquals(7, TgBot.akhirToken("/status\u0085arg", 0));
        // Audit 3313: zero-width di awal dan di tengah token.
        assertEquals(1, TgBot.awalToken("\u200B/stop"));
        assertEquals(1, TgBot.awalToken("\uFEFF/stop"));
        assertEquals(5, TgBot.akhirToken("/stop\u200C123456", 0));
        assertEquals(7, TgBot.akhirToken("/status\u2060arg", 0));
    }

    @Test
    public void pangkasSpasi_kupasSpasiEksotisDiAwal() {
        // Audit 3273: trim() membiarkan spasi eksotis di awal pesan -
        // gerbang handleCommand menolak, tokeniser mengenalinya.
        assertEquals("/status", TgBot.pangkasSpasi("\u2003/status"));
        assertEquals("/status", TgBot.pangkasSpasi("\u2028/status"));
        assertEquals("/status", TgBot.pangkasSpasi("\u00A0/status"));
        assertEquals("/status", TgBot.pangkasSpasi("\u2007/status  "));
        assertEquals("/status", TgBot.pangkasSpasi("  /status  "));
        assertEquals("", TgBot.pangkasSpasi("\u2003\u00A0"));
        // Audit 3313: zero-width di awal/akhir dipangkas juga.
        assertEquals("/status", TgBot.pangkasSpasi("\u200B/status"));
        assertEquals("/status", TgBot.pangkasSpasi("\uFEFF/status"));
        assertEquals("/status", TgBot.pangkasSpasi("/status\u2060"));
        assertEquals("", TgBot.pangkasSpasi("\u200B\u200C\u200D\uFEFF\u2060"));
        assertEquals("", TgBot.pangkasSpasi(null));
        assertEquals("/stop 123456", TgBot.pangkasSpasi("/stop 123456"));
    }

    @Test
    public void ambilArgumen_pisahWhitespaceApapun() {
        assertEquals("123456", TgBot.ambilArgumen("/stop 123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\t123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop@BotName\t123456"));
        // Audit 3258: spasi eksotis sebagai pemisah - U+2003 dan
        // U+2028 sudah dikenal isWhitespace (hijau sejak Audit 3184),
        // U+00A0/U+2007/U+202F spasi tak-putus baru dikenal sesudah
        // helper spasiPemisah (tanpa itu argumennya "" bukan "123456").
        assertEquals("123456", TgBot.ambilArgumen("/stop\u2003123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u2028123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u00A0123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u2007123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u202F123456"));
        assertEquals("YA", TgBot.ambilArgumen("/restore  YA "));
        assertEquals("", TgBot.ambilArgumen("/status"));
        assertEquals("", TgBot.ambilArgumen("   "));
        assertEquals("", TgBot.ambilArgumen(null));
    }

    @Test
    public void callbackDataValid_hanyaPerintahDikenal() {
        assertTrue(TgBot.callbackDataValid("/status"));
        assertTrue(TgBot.callbackDataValid("/ca"));
        assertTrue(TgBot.callbackDataValid("/cabackup"));
        assertTrue(TgBot.callbackDataValid("/careset"));
        assertTrue(TgBot.callbackDataValid("/stop 123456"));
        assertTrue(TgBot.callbackDataValid("/ca@NamaBot"));
        assertTrue(TgBot.callbackDataValid("/stop@Bot 123456"));
        assertTrue(TgBot.callbackDataValid("m:utama"));
        assertTrue(TgBot.callbackDataValid("m:sertifikat"));
        assertFalse(TgBot.callbackDataValid("m:batal"));
        assertFalse(TgBot.callbackDataValid("m:hapus"));
        assertFalse(TgBot.callbackDataValid("/hapus"));
        assertFalse(TgBot.callbackDataValid("status"));
        assertFalse(TgBot.callbackDataValid(""));
        assertFalse(TgBot.callbackDataValid(null));
    }

    @Test
    public void pisahkanPinEksplisitDanLegasi() {
        assertArrayEquals(new String[]{"", "123456"}, TgBot.pisahkanPin("123456"));
        assertArrayEquals(new String[]{"", "123456"}, TgBot.pisahkanPin("PIN:123456"));
        assertArrayEquals(new String[]{"", "123456"}, TgBot.pisahkanPin("pin: 123456"));
        assertArrayEquals(new String[]{"nama file.zip", "123456"},
                TgBot.pisahkanPin("nama file.zip PIN:123456"));
        assertArrayEquals(new String[]{"nama file.zip", "123456"},
                TgBot.pisahkanPin("nama file.zip 123456"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA 123456"));
        assertArrayEquals(new String[]{"PIN:1111", "2222"}, TgBot.pisahkanPin("PIN:1111 PIN:2222"));
        assertArrayEquals(new String[]{"", ""}, TgBot.pisahkanPin(""));
        assertArrayEquals(new String[]{"", ""}, TgBot.pisahkanPin(null));
    }

    @Test
    public void pisahkanPinPemisahWhitespaceApapun() {
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA\t123456"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA\n123456"));
        assertArrayEquals(new String[]{"YA", "ab12"},
                TgBot.pisahkanPin("YA\tab12"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA \t 123456"));
    }

    @Test
    public void pisahkanPinAlfanumerikDidukung() {

        assertArrayEquals(new String[]{"ab12", ""}, TgBot.pisahkanPin("ab12"));
        assertArrayEquals(new String[]{"", "ab12"}, TgBot.pisahkanPin("PIN:ab12"));
        assertArrayEquals(new String[]{"webvault", ""}, TgBot.pisahkanPin("webvault"));
        assertArrayEquals(new String[]{"YA", "ab12"}, TgBot.pisahkanPin("YA ab12"));
        assertArrayEquals(new String[]{"restore", "PINku1"},
                TgBot.pisahkanPin("restore PIN:PINku1"));
    }

    @Test
    public void pinBerisiMarkerAtauSpasiDipakaiLewatPenandaInternal() {

        String pinAneh = "kunci PIN:99 ";
        assertEquals(pinAneh, TgBot.pinDariPenanda(TgBot.pinKePenanda(pinAneh)));
        assertArrayEquals(new String[]{"/stop", pinAneh},
                TgBot.pisahkanPin("/stop " + TgBot.pinKePenanda(pinAneh)));
        assertEquals("", TgBot.pinDariPenanda("tanpa penanda"));
        assertEquals("", TgBot.pinDariPenanda(TgBot.pinKePenanda("")));

        assertArrayEquals(new String[]{"", "kunci PIN:99"},
                TgBot.pisahkanPin("PIN:\"kunci PIN:99\""));
        assertArrayEquals(new String[]{"YA", "kunci PIN:99"},
                TgBot.pisahkanPin("YA PIN:\"kunci PIN:99\""));
        assertEquals("kunci PIN:99", TgBot.pinDariBalasan("PIN:\"kunci PIN:99\""));
    }

    @Test
    public void pisahkanPinSimbolDidukungKataHurufTetapArgumen() {
        assertArrayEquals(new String[]{"YA", "p@ss!9"}, TgBot.pisahkanPin("YA p@ss!9"));
        assertArrayEquals(new String[]{"YA", "ab12"}, TgBot.pisahkanPin("YA ab12"));
        assertArrayEquals(new String[]{"YA webvault", ""}, TgBot.pisahkanPin("YA webvault"));
        assertArrayEquals(new String[]{"foo bar", ""}, TgBot.pisahkanPin("foo bar"));
    }

    @Test
    public void pisahkanPin_temukanPinDiPosisiManaPun() {
        // Audit 3314: PIN di awal - token terakhir versi.
        assertArrayEquals(new String[]{"1.33.0", "123456"},
                TgBot.pisahkanPin("123456 1.33.0"));
        assertArrayEquals(new String[]{"v1.33.0", "123456"},
                TgBot.pisahkanPin("123456 v1.33.0"));
        // Audit 3314: PIN di awal - token terakhir "YA".
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("123456 YA"));
        // Audit 3314: PIN di tengah, sisa digabung dua sisi.
        assertArrayEquals(new String[]{"restore YA", "123456"},
                TgBot.pisahkanPin("restore 123456 YA"));
        // Audit 3314: token terakhir "terbaru" tak lagi menelan PIN.
        assertArrayEquals(new String[]{"terbaru", "123456"},
                TgBot.pisahkanPin("123456 terbaru"));
        // Audit 3314: penjaga tetap - versi saja, tanpa PIN.
        assertArrayEquals(new String[]{"1.33.0 1.34.0", ""},
                TgBot.pisahkanPin("1.33.0 1.34.0"));
        assertArrayEquals(new String[]{"YA webvault", ""},
                TgBot.pisahkanPin("YA webvault"));
        assertArrayEquals(new String[]{"foo bar", ""},
                TgBot.pisahkanPin("foo bar"));
        // Audit 3314: jejak langsung tokenPinCalon.
        assertTrue(TgBot.tokenPinCalon("123456"));
        assertFalse(TgBot.tokenPinCalon("1.33.0"));
        assertFalse(TgBot.tokenPinCalon("terbaru"));
        assertFalse(TgBot.tokenPinCalon("PIN:"));
        assertFalse(TgBot.tokenPinCalon("file.zip"));
        assertFalse(TgBot.tokenPinCalon("YA"));
    }

    @Test
    public void pisahkanPin_pemisahTakPutusDanZeroWidth() {
        // Audit 3329: pisahkanPin memakai spasiPemisah, bukan
        // Audit 3329: isWhitespace mentah - NBSP/ZWSP di TENGAH
        // Audit 3329: argumen kini pemisah; sisa ikut bersih dari
        // Audit 3329: NBSP di tepinya supaya isRestoreConfirm dan
        // Audit 3329: argumenVersiValid (yang hanya trim()) tak gagal.
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("123456\u00A0YA"));
        assertArrayEquals(new String[]{"1.33.0", "123456"},
                TgBot.pisahkanPin("123456\u00A01.33.0"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA\u00A0123456"));
        assertArrayEquals(new String[]{"restore YA", "123456"},
                TgBot.pisahkanPin("restore 123456\u00A0YA"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("123456\u200BYA"));
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA\u200B123456"));
    }

    @Test
    public void spasiPemisah_kenaliSisaKarakterFormat() {
        // Audit 3330: LRM/RLM, soft hyphen, kontrol bidi, operator
        // Audit 3330: invisible, U+061C, U+180E, NEL kini pemisah -
        // Audit 3330: semuanya Cf (NEL Cc), bukan whitespace JDK.
        // Audit 3330: U+2028 SENGAJA tak ditambah (itu Zl, sudah
        // Audit 3330: whitespace JDK) - tes lamanya tetap hijau.
        assertEquals("stop", TgBot.namaPerintah("/stop\u200E123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u200F123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u00AD123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u2061123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u2064123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u180E123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u202A123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u202E123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u2066123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u2069123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u061C123456"));
        assertEquals("stop", TgBot.namaPerintah("/stop\u0085123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u200E123456"));
        assertEquals("123456", TgBot.ambilArgumen("/stop\u202E123456"));
        // Audit 3330: LRM di awal tak lagi membuang perintah diam-diam.
        assertEquals("stop", TgBot.namaPerintah("\u200E/stop 123456"));
        assertEquals("/stop 123456", TgBot.pangkasSpasi("\u200E/stop 123456"));
        // Audit 3330: gabung dengan #3329 - PIN di balik LRM ditemukan.
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("123456\u200EYA"));
    }

    @Test
    public void pisahkanPin_residuTrim3349() {
        // Audit 3349: residu #3329 - .trim() buta NBSP dan
        // Audit 3349: \s regex hanya ASCII di jalur PIN.
        // Audit 3349: Marker: NBSP sesudah titik dua (skenario issue).
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("PIN:\u00A0123456"));
        // Audit 3349: Marker: pemisah eksotis SEBELUM titik dua
        // Audit 3349: (skenario issue) - baseline mengambil
        // Audit 3349: ":123456" sebagai PIN.
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("PIN\u00A0:123456"));
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("PIN\u200B:123456"));
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("PIN\u200E:123456"));
        // Audit 3349: U+2028 sudah whitespace JDK (pelajaran
        // Audit 3349: #3144) tapi BUKAN \s regex - tetap harus
        // Audit 3349: cocok sebagai celah.
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("PIN\u2028:123456"));
        // Audit 3349: Sisa sebelum marker + entri berawalan NBSP.
        assertArrayEquals(new String[]{"YA", "123456"},
                TgBot.pisahkanPin("YA\u00A0PIN:123456"));
        assertArrayEquals(new String[]{"", "123456"},
                TgBot.pisahkanPin("\u00A0PIN:123456"));
        // Audit 3349: Kutip: NBSP sebelum kutip buka, NBSP
        // Audit 3349: sesudah kutip tutup.
        assertArrayEquals(new String[]{"", "kunci PIN:99"},
                TgBot.pisahkanPin("PIN:\u00A0\"kunci PIN:99\""));
        assertArrayEquals(new String[]{"YA", "ab12"},
                TgBot.pisahkanPin("PIN:\"ab12\"\u00A0YA"));
        // Audit 3349: Penanda heks berujung NBSP/ZWSP.
        assertEquals("123456", TgBot.pinDariPenanda(
                TgBot.pinKePenanda("123456") + "\u00A0"));
        assertEquals("123456", TgBot.pinDariPenanda(
                TgBot.pinKePenanda("123456") + "\u200B"));
        assertArrayEquals(new String[]{"/stop", "123456"},
                TgBot.pisahkanPin("/stop " + TgBot.pinKePenanda("123456") + "\u00A0"));
        // Audit 3349: Validator sisa: NBSP di tepi "YA" dan versi.
        assertTrue(TgBot.isRestoreConfirm("YA\u00A0"));
        assertTrue(TgBot.argumenVersiValid("1.33.0\u00A0"));
        assertTrue(TgBot.argumenVersiValid("\u00A01.33.0"));
        // Audit 3349: Kunci: kelas celah POLA_PIN_MARKER sama
        // Audit 3349: dengan spasiPemisah - tiap pemisah yang
        // Audit 3349: dikenal tokeniser harus cocok sebagai celah
        // Audit 3349: marker (bila spasiPemisah bertambah tanpa
        // Audit 3349: regex ini, tes ini merah).
        for (int c = 0; c <= 0xFFFF; c++) {
            if (!TgBot.spasiPemisah((char) c)) {
                continue;
            }
            assertArrayEquals("celah marker U+" + Integer.toHexString(c),
                    new String[]{"", "123456"},
                    TgBot.pisahkanPin("PIN" + (char) c + ":123456"));
        }
    }

    @Test
    public void pinDariBalasan_pemisahEksotis3349() {
        // Audit 3349: residu #3329 - isWhitespace buta NBSP/
        // Audit 3349: ZWSP di tengah balasan, trim() buta NBSP di tepi.
        // Audit 3349: "123456<NBSP>YA" bukan balasan PIN utuh -
        // Audit 3349: dulu dikembalikan utuh lalu gagal verifikasi
        // Audit 3349: dan membakar satu jatah lockout (skenario issue).
        assertNull(TgBot.pinDariBalasan("123456\u00A0YA"));
        assertNull(TgBot.pinDariBalasan("123456\u200BYA"));
        // Audit 3349: U+2028 sudah whitespace JDK - kontrol:
        // Audit 3349: null di kedua sisi (bukan bukti perbaikan,
        // Audit 3349: pelajaran #3144).
        assertNull(TgBot.pinDariBalasan("123456\u2028YA"));
        assertNull(TgBot.pinDariBalasan("123456 YA"));
        // Audit 3349: NBSP di tepi dikupas, PIN bersih dikembalikan.
        assertEquals("123456", TgBot.pinDariBalasan("\u00A0123456\u00A0"));
        // Audit 3349: Marker dengan NBSP di sekitar titik dua.
        assertEquals("123456", TgBot.pinDariBalasan("PIN:\u00A0123456"));
        assertEquals("123456", TgBot.pinDariBalasan("PIN\u00A0:123456"));
        // Audit 3349: Teks berisi spasi eksotis saja dianggap
        // Audit 3349: kosong, jadi caption yang membawa PIN tetap dibaca.
        assertEquals("123456", TgBot.pilihTeksSuntingan("\u00A0", "123456"));
        assertEquals("123456", TgBot.pilihTeksSuntingan("\u200B", "123456"));
    }

    @Test
    public void pilihTeksSuntingan_captionCadangan() {
        assertEquals("halo",
                TgBot.pilihTeksSuntingan("halo", "lain"));
        assertEquals("123456",
                TgBot.pilihTeksSuntingan("", "123456"));
        assertEquals("123456",
                TgBot.pilihTeksSuntingan("  ", " 123456 "));
        assertEquals("",
                TgBot.pilihTeksSuntingan(null, null));
        assertEquals("",
                TgBot.pilihTeksSuntingan("", ""));
    }

    @Test
    public void adaTokenPin_kenaliTokenDiTengah() {
        assertTrue(TgBot.adaTokenPin("123456 ok"));
        assertTrue(TgBot.adaTokenPin("/restore 123456 YA"));
        assertTrue(TgBot.adaTokenPin("berapa pin-nya? 123456"));
        assertTrue(TgBot.adaTokenPin("PIN:123456 tolong"));
        assertFalse(TgBot.adaTokenPin("halo apa kabar"));
        assertFalse(TgBot.adaTokenPin("besok jam lima ya"));
        assertFalse(TgBot.adaTokenPin("laporan.pdf biasa"));
        assertFalse(TgBot.adaTokenPin(""));
        assertFalse(TgBot.adaTokenPin(null));
        assertTrue(TgBot.teksSuntinganPerluHapus("123456 ok"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false,
                false, false, false, "/restore 123456 YA"));
    }

    @Test
    public void adaTokenPin_pemisahKontrol3371() {
        // Audit 3371: PIN + pemisah kontrol U+001C-U+001F
        // (residu #3349) lolos semua predikat hapus -
        // \s+ tak membelahnya, pinKataValid menolak token
        // utuhnya (karakter <= ' '), pinDariBalasan null
        // (ada spasiPemisah), adaPinTerpecah butuh >= 2
        // kelompok digit. Skenario issue: balasan prompt
        // PIN "123456\u001CYA" (obrolan=true).
        assertTrue(TgBot.adaTokenPin("123456\u001CYA"));
        assertTrue(TgBot.adaTokenPin("123456\u001DYA"));
        assertTrue(TgBot.adaTokenPin("123456\u001EYA"));
        assertTrue(TgBot.adaTokenPin("123456\u001FYA"));
        assertTrue(TgBot.adaTokenPin("123456\u001C789"));
        assertTrue(TgBot.adaTokenPin("123456\u001C"));
        assertTrue(TgBot.adaTokenPin("tolong 123456\u001CYA ya"));
        // Audit 3371: jalur hapus lengkap skenario issue -
        // satu-satunya predikat yang berubah adalah
        // adaTokenPin; dua predikat lain tetap false.
        assertNull(TgBot.pinDariBalasan("123456\u001CYA"));
        assertFalse(TgBot.adaPinTerpecah("123456\u001CYA"));
        assertTrue(TgBot.teksSuntinganPerluHapus("123456\u001CYA"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false,
                true, true, false, "123456\u001CYA"));
        // Audit 3371: negatif - satu kelompok < 4 digit
        // per token tetap bukan PIN; tanpa digit tetap lolos.
        assertFalse(TgBot.adaTokenPin("12\u001C34"));
        assertFalse(TgBot.adaTokenPin("halo\u001Capa kabar"));
        assertFalse(TgBot.adaTokenPin(""));
        assertFalse(TgBot.adaTokenPin(null));
        // Audit 3371: regresi - yang sudah tertangkap
        // dulu (spasi ASCII, NBSP, jam) tak berubah.
        assertTrue(TgBot.adaTokenPin("123456 ok"));
        assertTrue(TgBot.adaTokenPin("123456\u00A0YA"));
        assertTrue(TgBot.adaTokenPin("besok jam 12:30 ya"));
        assertFalse(TgBot.adaTokenPin("besok jam lima ya"));
    }

    @Test
    public void kupasAkhiranYa_pemisahNonStandar3372() {
        // Audit 3372: akhiran " YA" dengan pemisah NBSP
        // tak dikenali perintahUpdate - trim() hanya
        // buang <= U+0020 dan regionMatches butuh spasi
        // ASCII persis, jadi "1.33.0\u00A0YA" dijawab
        // "Versi tidak valid" padahal konfirmasi dimaksud.
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0\u00A0YA"));
        assertArrayEquals(new String[]{"terbaru", "ya"},
                TgBot.kupasAkhiranYa("terbaru\u00A0YA"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0\u200BYA"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0\u2028YA"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0\u00A0\u00A0YA"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("\u00A01.33.0\u00A0YA\u00A0"));
        // Audit 3372: regresi - spasi ASCII dan huruf
        // kecil tetap dikenali seperti dulu.
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0 YA"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0 ya"));
        assertArrayEquals(new String[]{"1.33.0", "ya"},
                TgBot.kupasAkhiranYa("1.33.0  YA"));
        // Audit 3372: negatif - tanpa pemisah, tanpa YA,
        // atau terlalu pendek (" YA" saja) tetap bukan
        // konfirmasi; kosong/null dipertahankan.
        assertArrayEquals(new String[]{"1.33.0", ""},
                TgBot.kupasAkhiranYa("1.33.0"));
        assertArrayEquals(new String[]{"1.33.0YA", ""},
                TgBot.kupasAkhiranYa("1.33.0YA"));
        assertArrayEquals(new String[]{"1.33.0 YAX", ""},
                TgBot.kupasAkhiranYa("1.33.0 YAX"));
        assertArrayEquals(new String[]{"1.33.0 Y", ""},
                TgBot.kupasAkhiranYa("1.33.0 Y"));
        assertArrayEquals(new String[]{"YA", ""},
                TgBot.kupasAkhiranYa("YA"));
        assertArrayEquals(new String[]{"YA", ""},
                TgBot.kupasAkhiranYa(" YA"));
        assertArrayEquals(new String[]{"", ""},
                TgBot.kupasAkhiranYa(""));
        assertArrayEquals(new String[]{"", ""},
                TgBot.kupasAkhiranYa(null));
    }

    @Test
    public void teksSuntinganPerluHapus_kenaliBentukPin() {
        assertTrue(TgBot.teksSuntinganPerluHapus("123456"));
        assertTrue(TgBot.teksSuntinganPerluHapus("PIN: 123456"));
        assertTrue(TgBot.teksSuntinganPerluHapus("/login 123456"));
        assertFalse(TgBot.teksSuntinganPerluHapus("halo apa kabar"));
        // Audit 3097: token mirip jam "12:30" berbentuk
        // PIN (pinKataValid + digit) - pindaian token
        // kini ikut menghapusnya (arah aman).
        assertTrue(TgBot.teksSuntinganPerluHapus("besok jam 12:30 ya"));
        assertFalse(TgBot.teksSuntinganPerluHapus(""));
    }

    @Test
    public void adaPinTerpecah_pinDipecahSpasi3350() {
        // Audit 3350: PIN dipecah spasi ("12 34 56") lolos
        // Audit 3350: dari ketiga predikat hapus - tiap potongan
        // Audit 3350: < 4 digit gagal pinKataValid, balasan berisi
        // Audit 3350: spasi ditolak pinDariBalasan, dan bukan
        // Audit 3350: perintah (pinTebakan null).
        // Audit 3350: Skenario issue: balasan prompt PIN.
        assertTrue(TgBot.adaPinTerpecah("12 34 56"));
        assertTrue(TgBot.teksSuntinganPerluHapus("12 34 56"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false,
                true, true, false, "12 34 56"));
        assertTrue(TgBot.pinBasiPerluHapus("12 34 56", true, false));
        // Audit 3350: Bentuk pecahan: minimum 4 digit dua
        // Audit 3350: kelompok, satuan, 3+3, maksimum 8 digit.
        assertTrue(TgBot.adaPinTerpecah("12 34"));
        assertTrue(TgBot.adaPinTerpecah("1 2 3 4"));
        assertTrue(TgBot.adaPinTerpecah("123 456"));
        assertTrue(TgBot.adaPinTerpecah("12 34 56 78"));
        // Audit 3350: Spasi ganda, tepi, dalam kalimat.
        assertTrue(TgBot.adaPinTerpecah("12  34 56"));
        assertTrue(TgBot.adaPinTerpecah("  12 34 56  "));
        assertTrue(TgBot.adaPinTerpecah("tolong 12 34 56 ya"));
        // Audit 3350: Pemisah eksotis (NBSP) juga gabungan -
        // Audit 3350: pemindai memakai spasiPemisah, bukan
        // Audit 3350: spasi ASCII saja (arah #3329/#3349).
        assertTrue(TgBot.adaPinTerpecah("12\u00A034\u00A056"));
        // Audit 3350: Kelompok >= 4 digit ikut terpindai di
        // Audit 3350: sini juga (walau adaTokenPin sudah
        // Audit 3350: menangkapnya sebagai token).
        assertTrue(TgBot.adaPinTerpecah("1234 56"));
        assertTrue(TgBot.adaPinTerpecah("12 34 5678"));
        // Audit 3350: Bentuk dikutip sudah terhapus baseline
        // Audit 3350: (cabang marker) - pemindai baru konsisten.
        assertTrue(TgBot.adaPinTerpecah("PIN:\"12 34 56\""));
        // Audit 3350: PIN terpecah di samping nomor telepon
        // Audit 3350: (dipisah koma) tetap tertangkap.
        assertTrue(TgBot.adaPinTerpecah(
                "12 34 56, hubungi 081 234 567 890"));
        assertTrue(TgBot.adaPinTerpecah(
                "081 234 567 890, PIN 12 34 56"));
        // Audit 3350: Jalur lain yang memakai predikat sama -
        // Audit 3350: perintah ber-PIN-gate telanjang (#3332),
        // Audit 3350: cabang "/" basi, dan pesan asing/suntingan.
        assertTrue(TgBot.wajibHapusPesanPin(false, false,
                false, false, false, "12 34 56"));
        assertTrue(TgBot.pesanPinWajibHapus("/status 12 34 56"));
        assertTrue(TgBot.pinBasiPerluHapus(
                "/status 12 34 56", false, false));
        assertTrue(TgBot.pesanPerluHapus("12 34 56", "", ""));
        // Audit 3350: Negatif - nomor biasa: telepon 12 digit,
        // Audit 3350: 9/10 digit, tanggal+waktu 12 digit.
        assertFalse(TgBot.adaPinTerpecah("081 234 567 890"));
        assertFalse(TgBot.adaPinTerpecah("123 456 789"));
        assertFalse(TgBot.adaPinTerpecah("12 34 56 78 90"));
        assertFalse(TgBot.adaPinTerpecah("2026 12 04 10 30"));
        assertFalse(TgBot.adaPinTerpecah("1 2 3 4 5 6 7 8 9"));
        // Audit 3350: Negatif - di bawah minimum PIN (3 digit),
        // Audit 3350: pemisah bukan spasi, satu kelompok saja.
        assertFalse(TgBot.adaPinTerpecah("12 3"));
        assertFalse(TgBot.adaPinTerpecah("12-34-56"));
        assertFalse(TgBot.adaPinTerpecah("12:34:56"));
        assertFalse(TgBot.adaPinTerpecah("123456"));
        assertFalse(TgBot.adaPinTerpecah(""));
        assertFalse(TgBot.adaPinTerpecah(null));
        // Audit 3350: Negatif komposit - telepon dalam kalimat
        // Audit 3350: tak memicu SATU pun predikat hapus.
        assertFalse(TgBot.teksSuntinganPerluHapus(
                "hubungi 081 234 567 890 ya"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false,
                false, false, false, "hubungi 081 234 567 890 ya"));
        assertFalse(TgBot.pinBasiPerluHapus(
                "hubungi 081 234 567 890 ya", true, false));
        // Audit 3350: Batas yang disengaja - satu jalinan digit
        // Audit 3350: utuh tanpa koma di tengahnya dibaca sebagai
        // Audit 3350: satu angka (18 digit), bukan PIN terpecah.
        assertFalse(TgBot.adaPinTerpecah("12 34 56 081 234 567 890"));
        assertFalse(TgBot.teksSuntinganPerluHapus(
                "12 34 56 081 234 567 890"));
        // Audit 3350: Gating basi dipertahankan (terkunci juga
        // Audit 3350: untuk PIN utuh di pinBasiPerluHapus_...):
        // Audit 3350: teks telanjang tanpa pending/basi tak
        // Audit 3350: dihapus jalur basi - jalur pesan segar
        // Audit 3350: (wajibHapusPesanPin di atas) yang menutupnya.
        assertFalse(TgBot.pinBasiPerluHapus("12 34 56", false, false));
        // Audit 3350: pinDariBalasan & pinTebakan SENGAJA tak
        // Audit 3350: berubah - balasan berspasi tetap bukan
        // Audit 3350: tebakan PIN (arah #3349: tak membakar
        // Audit 3350: jatah lockout); yang diperbaiki hanya hapus.
        assertNull(TgBot.pinDariBalasan("12 34 56"));
        assertNull(TgBot.pinTebakan("/status 12 34 56"));
    }

    @Test
    public void pinTerpecahKonteksPinAudit3423() {
        // Audit 3423: cap 8 generik DISENGAJA (Audit 3350) tapi
        // buta untuk PIN 9+ digit berspasi di jalur yang SUDAH
        // diketahui berkaitan PIN - argumen perintah ber-PIN-gate
        // dan balasan prompt PIN. Predikat sadar-konteks menaikkan
        // cap HANYA di sana; jalur umum tetap cap 8.
        // Audit 3423: argumen perintah 9 digit -> hapus.
        assertTrue(TgBot.adaPinTerpecahKonteksPin("/stop 123 456 789"));
        assertTrue(TgBot.pesanPinWajibHapus("/stop 123 456 789"));
        assertTrue(TgBot.pesanPinWajibHapus("/status 123 456 789"));
        assertTrue(TgBot.teksSuntinganPerluHapus("/stop 123 456 789"));
        assertTrue(TgBot.pinBasiPerluHapus(
                "/stop 123 456 789", false, false));
        // Audit 3423: balasan prompt PIN 9 digit -> hapus (bot
        // Audit 3423: menjawab "Balasan bukan PIN", pesannya
        // Audit 3423: tetap terhapus - dulu menetap di riwayat).
        assertTrue(TgBot.adaPinTerpecahKonteksPin("123 456 789"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, true, true,
                false, "123 456 789"));
        assertTrue(TgBot.pinBasiPerluHapus(
                "123 456 789", true, false));
        // Audit 3423: PIN 12 digit berspasi murni sebagai argumen
        // Audit 3423: perintah juga tebakan PIN (konteks perintah),
        // Audit 3423: berbeda dari nomor telepon dalam kalimat.
        assertTrue(TgBot.pesanPinWajibHapus("/stop 081 234 567 890"));
        // Audit 3423: NEGATIF - predikat umum tetap cap 8.
        assertFalse(TgBot.adaPinTerpecah("123 456 789"));
        assertFalse(TgBot.adaPinTerpecah("081 234 567 890"));
        // Audit 3423: NEGATIF - teks umum telepon 12 digit tetap
        // Audit 3423: tidak hapus (bukan perintah, bukan balasan
        // Audit 3423: prompt murni - ada huruf di sekelilingnya).
        assertFalse(TgBot.adaPinTerpecahKonteksPin(
                "hubungi 081 234 567 890 ya"));
        assertFalse(TgBot.teksSuntinganPerluHapus(
                "hubungi 081 234 567 890 ya"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false,
                false, false, "hubungi 081 234 567 890 ya"));
        assertFalse(TgBot.pinBasiPerluHapus(
                "hubungi 081 234 567 890 ya", true, false));
        assertFalse(TgBot.adaPinTerpecahKonteksPin("123 456 789 ok"));
        assertFalse(TgBot.adaPinTerpecahKonteksPin("PIN saya 12 34 56"));
        // Audit 3423: NEGATIF - balasan berspasi tetap bukan
        // Audit 3423: tebakan PIN (arah #3349: tak membakar jatah
        // Audit 3423: lockout); yang diperbaiki hanya hapus.
        assertNull(TgBot.pinDariBalasan("123 456 789"));
        assertNull(TgBot.pinTebakan("/stop 123 456 789"));
        // Audit 3423: batas bawah tetap 4 digit / 2 kelompok.
        assertFalse(TgBot.adaPinTerpecahKonteksPin("12 3"));
        assertFalse(TgBot.adaPinTerpecahKonteksPin("123456789"));
        assertFalse(TgBot.adaPinTerpecahKonteksPin(""));
        assertFalse(TgBot.adaPinTerpecahKonteksPin(null));
        assertFalse(TgBot.adaPinTerpecahKonteksPin("/stop"));
    }

    @Test
    public void pesanPerluHapus_namaBerkasDokumen() {
        // Audit 2967: nama berkas adalah teks
        // bebas ketiga yang disaring.
        assertTrue(TgBot.pesanPerluHapus("", "", "123456"));
        assertTrue(TgBot.pesanPerluHapus("", "", "123456.pdf"));
        assertTrue(TgBot.pesanPerluHapus("123456", "", "laporan.pdf"));
        assertTrue(TgBot.pesanPerluHapus("", "123456", ""));
        assertFalse(TgBot.pesanPerluHapus("halo", "", "laporan.pdf"));
        assertFalse(TgBot.pesanPerluHapus("halo", "biasa saja", "modul.pdf"));
        assertFalse(TgBot.pesanPerluHapus("", "", ""));
        // Audit 3259: nama berkas media berisi PIN juga memicu hapus -
        // predikatnya sama seperti dokumen (bukan ekstensinya).
        assertTrue(TgBot.pesanPerluHapus("", "", "123456.mp4"));
        assertTrue(TgBot.pesanPerluHapus("", "", "123456.mp3"));
        assertTrue(TgBot.pesanPerluHapus("", "", "123456.gif"));
        assertFalse(TgBot.pesanPerluHapus("", "", "tamasya.gif"));
    }

    @Test
    public void namaBerkasDokumen_bacaVideoAudioAnimation() throws Exception {
        // Audit 3259: perbaikan C2 (Audit 3185) - video/audio/
        // animation juga punya file_name - tak pernah dikunci tes
        // karena JSONObject tak bisa dibangun di unit test sebelum
        // dependensi tes org.json ditambahkan (android.jar stub
        // melempar Stub!). Kini dibaca lewat JSONObject sungguhan.
        assertEquals("123456.mp4", TgBot.namaBerkasDokumen(
                new JSONObject("{\"video\":{\"file_name\":\"123456.mp4\"}}")));
        assertEquals("123456.mp3", TgBot.namaBerkasDokumen(
                new JSONObject("{\"audio\":{\"file_name\":\"123456.mp3\"}}")));
        assertEquals("123456.gif", TgBot.namaBerkasDokumen(
                new JSONObject("{\"animation\":{\"file_name\":\"123456.gif\"}}")));
        assertEquals("123456.pdf", TgBot.namaBerkasDokumen(
                new JSONObject("{\"document\":{\"file_name\":\"123456.pdf\"}}")));
        // Audit 3259: document didahulukan bila ada; kosong jatuh ke video.
        assertEquals("dok.pdf", TgBot.namaBerkasDokumen(
                new JSONObject("{\"document\":{\"file_name\":\"dok.pdf\"},"
                        + "\"video\":{\"file_name\":\"123456.mp4\"}}")));
        assertEquals("123456.mp4", TgBot.namaBerkasDokumen(
                new JSONObject("{\"document\":{\"file_name\":\"\"},"
                        + "\"video\":{\"file_name\":\"123456.mp4\"}}")));
        assertEquals("", TgBot.namaBerkasDokumen(
                new JSONObject("{\"document\":{}}")));
        assertEquals("", TgBot.namaBerkasDokumen(new JSONObject("{}")));
        assertEquals("", TgBot.namaBerkasDokumen(null));
    }

    // Audit 3295: JSONObject(String) melempar JSONException terperiksa;
    // pembungkus ini mengubahnya jadi AssertionError agar metode tes
    // tak perlu klausa throws (gerbang menuduh metode tes dihapus bila
    // baris definisinya berubah - verifikasi-patch.py:30136).
    private static JSONObject jsonDariTeks(String teks) {
        try {
            return new JSONObject(teks);
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void pesanPerluHapus_teksPollDanGabungnya() {
        // Audit 2976: teks poll adalah teks bebas
        // keempat yang disaring - PIN di pertanyaan
        // atau di opsi sama-sama menghapus pesannya.
        // Predikatnya sama seperti teks lain: teks poll
        // yang utuh adalah tebakan PIN (bentuk balasan)
        // terhapus; PIN di tengah kalimat pun terhapus
        // sejak Audit 3097 (pindaian token).
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                "123456"));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.gabungTeksPoll("123456",
                        new String[0])));
        // Audit 3097: PIN di tengah kalimat kini ikut
        // terhapus lewat pindaian token adaTokenPin.
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                "berapa pin-nya? 123456"));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.gabungTeksPoll("makan apa hari ini",
                        new String[]{"nasi", "mie"})));
        assertEquals("tanya\nopsi1\nopsi2",
                TgBot.gabungTeksPoll("tanya",
                        new String[]{"opsi1", "opsi2"}));
        assertEquals("", TgBot.gabungTeksPoll(null, null));
        assertEquals("tanya", TgBot.gabungTeksPoll("tanya", null));
        // Audit 3295: mengunci Audit 3274 + 3275 - teksPoll
        // (JSONObject) tak pernah dipanggil tes mana pun; tiap
        // kasus di bawah mengunci ekstraksi (string eksak) dan
        // ujungnya (pesanPerluHapus true bila ada PIN).
        assertEquals("q\nPIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":[],"
                        + "\"explanation\":\"PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"explanation\":\"PIN 123456\"}}"))));
        assertEquals("PIN 123456\nJl. Merdeka", TgBot.teksPoll(
                jsonDariTeks("{\"venue\":{\"title\":\"PIN 123456\","
                        + "\"address\":\"Jl. Merdeka\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"venue\":{\"title\":\"PIN 123456\","
                                + "\"address\":\"Jl. Merdeka\"}}"))));
        assertEquals("Kuis 123456\nmain", TgBot.teksPoll(
                jsonDariTeks("{\"game\":{\"title\":\"Kuis 123456\","
                        + "\"description\":\"main\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"game\":{\"title\":\"Kuis 123456\","
                                + "\"description\":\"main\"}}"))));
        assertEquals("Tagihan\nPIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"invoice\":{\"title\":\"Tagihan\","
                        + "\"description\":\"PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"invoice\":{\"title\":\"Tagihan\","
                                + "\"description\":\"PIN 123456\"}}"))));
        assertEquals("Budi\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"contact\":{\"first_name\":\"Budi\","
                        + "\"last_name\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"contact\":{\"first_name\":\"Budi\","
                                + "\"last_name\":\"123456\"}}"))));
        assertEquals("Hadiah PIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"giveaway\":{\"prize_description\":"
                        + "\"Hadiah PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"giveaway\":{\"prize_description\":"
                                + "\"Hadiah PIN 123456\"}}"))));
        assertEquals("Belanja\nbeli 123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist\":{\"title\":\"Belanja\","
                        + "\"tasks\":[{\"text\":\"beli 123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist\":{\"title\":\"Belanja\","
                                + "\"tasks\":[{\"text\":\"beli 123456\"}]}}"))));
        // Audit 3312: keempat objek baru - pemenang giveaway, nama
        // Audit 3312: topik forum (dibuat/diedit), tugas checklist
        // Audit 3312: yang ditambahkan.
        assertEquals("Pemenang PIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"giveaway_winners\":{\"prize_description\":"
                        + "\"Pemenang PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"giveaway_winners\":{\"prize_description\":"
                                + "\"Pemenang PIN 123456\"}}"))));
        assertEquals("Topik PIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"forum_topic_created\":{\"name\":"
                        + "\"Topik PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forum_topic_created\":{\"name\":"
                                + "\"Topik PIN 123456\"}}"))));
        assertEquals("Topik PIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"forum_topic_edited\":{\"name\":"
                        + "\"Topik PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forum_topic_edited\":{\"name\":"
                                + "\"Topik PIN 123456\"}}"))));
        assertEquals("tugas 123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist_tasks_added\":{"
                        + "\"tasks\":[{\"text\":\"tugas 123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist_tasks_added\":{"
                                + "\"tasks\":[{\"text\":\"tugas 123456\"}]}}"))));
        // Audit 3312: jejak langsung teksObjekLain (di atas dipakai
        // Audit 3312: lewat teksPoll).
        assertEquals("Pemenang PIN 123456", TgBot.teksObjekLain(
                jsonDariTeks("{\"giveaway_winners\":{\"prize_description\":"
                        + "\"Pemenang PIN 123456\"}}")));
        // Audit 3295: kontrol tanpa PIN - ekstraksi jalan tapi
        // pesan tak terhapus; null/kosong tetap "".
        assertEquals("Taman\nJl. Merdeka", TgBot.teksPoll(
                jsonDariTeks("{\"venue\":{\"title\":\"Taman\","
                        + "\"address\":\"Jl. Merdeka\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"venue\":{\"title\":\"Taman\","
                                + "\"address\":\"Jl. Merdeka\"}}"))));
        assertEquals("", TgBot.teksPoll(null));
        assertEquals("", TgBot.teksPoll(jsonDariTeks("{}")));
        // Audit 3331: pesan bersarang - balasan, pesan yang dipin,
        // Audit 3331: kutipan, dan pesan checklist yang tugasnya
        // Audit 3331: ditandai selesai dipindai rekursif (teks/caption/
        // Audit 3331: nama berkas/poll-nya); tiap kasus mengunci
        // Audit 3331: ekstraksi (string eksak) dan ujungnya
        // Audit 3331: (pesanPerluHapus true bila ada PIN).
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"text\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":"
                                + "{\"text\":\"123456\"}}"))));
        assertEquals("q 123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":{\"poll\":"
                        + "{\"question\":\"q 123456\",\"options\":[]}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":{\"poll\":"
                                + "{\"question\":\"q 123456\","
                                + "\"options\":[]}}}"))));
        assertEquals("halo\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":{\"text\":\"halo\","
                        + "\"reply_to_message\":{\"text\":\"123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":{\"text\":\"halo\","
                                + "\"reply_to_message\":"
                                + "{\"text\":\"123456\"}}}"))));
        // Audit 3331: batas kedalaman - lapis bersarang keempat
        // Audit 3331: (PIN di sana) SENGAJA tak dipindai; tiga lapis
        // Audit 3331: pertama tetap terbaca.
        assertEquals("satu\ndua\ntiga", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":{\"text\":\"satu\","
                        + "\"reply_to_message\":{\"text\":\"dua\","
                        + "\"reply_to_message\":{\"text\":\"tiga\","
                        + "\"reply_to_message\":"
                        + "{\"text\":\"123456\"}}}}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":{\"text\":\"satu\","
                                + "\"reply_to_message\":{\"text\":\"dua\","
                                + "\"reply_to_message\":{\"text\":\"tiga\","
                                + "\"reply_to_message\":"
                                + "{\"text\":\"123456\"}}}}}"))));
        assertEquals("PIN 123456", TgBot.teksPoll(
                jsonDariTeks("{\"pinned_message\":"
                        + "{\"text\":\"PIN 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"pinned_message\":"
                                + "{\"text\":\"PIN 123456\"}}"))));
        assertEquals("kutipan 123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"balasan\",\"quote\":"
                        + "{\"text\":\"kutipan 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"balasan\",\"quote\":"
                                + "{\"text\":\"kutipan 123456\"}}"))));
        assertEquals("daftar 123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist_tasks_done\":"
                        + "{\"checklist_message\":"
                        + "{\"text\":\"daftar 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist_tasks_done\":"
                                + "{\"checklist_message\":"
                                + "{\"text\":\"daftar 123456\"}}}"))));
        // Audit 3331: id-id tugas checklist_tasks_done BUKAN teks -
        // Audit 3331: tak dibaca walau berisi angka.
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"checklist_tasks_done\":"
                        + "{\"marked_as_done_task_ids\":[1,2],"
                        + "\"marked_as_not_done_task_ids\":[3]}}")));
        // Audit 3331: field sebaris kelas yang sama - nomor telepon
        // Audit 3331: kontak, nama set stiker, nama User undangan
        // Audit 3331: video chat dan pemicu proximity alert.
        assertEquals("Budi\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"contact\":{\"first_name\":\"Budi\","
                        + "\"phone_number\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"contact\":{\"first_name\":\"Budi\","
                                + "\"phone_number\":\"123456\"}}"))));
        assertEquals("Budi\n123456", TgBot.teksObjekLain(
                jsonDariTeks("{\"contact\":{\"first_name\":\"Budi\","
                        + "\"phone_number\":\"123456\"}}")));
        assertEquals("stiker 123456", TgBot.teksPoll(
                jsonDariTeks("{\"sticker\":{\"set_name\":"
                        + "\"stiker 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"sticker\":{\"set_name\":"
                                + "\"stiker 123456\"}}"))));
        assertEquals("Ani\n123456\nBudi", TgBot.teksPoll(
                jsonDariTeks("{\"video_chat_participants_invited\":"
                        + "{\"users\":[{\"first_name\":\"Ani\","
                        + "\"last_name\":\"123456\"},"
                        + "{\"first_name\":\"Budi\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"video_chat_participants_invited\":"
                                + "{\"users\":[{\"first_name\":\"Ani\","
                                + "\"last_name\":\"123456\"},"
                                + "{\"first_name\":\"Budi\"}]}}"))));
        assertEquals("123456\nBudi", TgBot.teksPoll(
                jsonDariTeks("{\"proximity_alert_triggered\":"
                        + "{\"traveler\":{\"first_name\":\"123456\"},"
                        + "\"watcher\":{\"first_name\":\"Budi\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"proximity_alert_triggered\":"
                                + "{\"traveler\":"
                                + "{\"first_name\":\"123456\"},"
                                + "\"watcher\":"
                                + "{\"first_name\":\"Budi\"}}}"))));
        // Audit 3331: caption dan nama berkas pesan bersarang ikut
        // Audit 3331: dipindai; kontrol tanpa PIN dan objek bersarang
        // Audit 3331: kosong tetap aman.
        assertEquals("cap 123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"caption\":\"cap 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":"
                                + "{\"caption\":\"cap 123456\"}}"))));
        assertEquals("123456.pdf", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":{\"document\":"
                        + "{\"file_name\":\"123456.pdf\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":{\"document\":"
                                + "{\"file_name\":\"123456.pdf\"}}}"))));
        assertEquals("halo", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"text\":\"halo\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":"
                                + "{\"text\":\"halo\"}}"))));
        assertEquals("", TgBot.teksPoll(jsonDariTeks(
                "{\"reply_to_message\":{},\"pinned_message\":{},"
                        + "\"quote\":{},\"checklist_tasks_done\":{}}")));
    }

    @Test
    public void teksBersarang_helperLangsungDanBatasSisa() {
        // Audit 3331: jejak langsung helper baru (gerbang menuduh
        // Audit 3331: metode baru tanpa jejak di tes) + kunci batas
        // Audit 3331: sisa di teksPollDalam.
        assertEquals("123456", TgBot.teksPesanBersarang(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"text\":\"123456\"}}"), 3));
        assertEquals("", TgBot.teksPollDalam(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"text\":\"123456\"}}"), 0));
        assertEquals("q 123456", TgBot.teksPollDalam(
                jsonDariTeks("{\"reply_to_message\":{\"poll\":"
                        + "{\"question\":\"q 123456\",\"options\":[]}}}"), 3));
        StringBuilder sb = new StringBuilder();
        TgBot.tambahTeks(sb, "a");
        TgBot.tambahTeks(sb, "");
        TgBot.tambahTeks(sb, null);
        TgBot.tambahTeks(sb, "b");
        assertEquals("a\nb", sb.toString());
        StringBuilder sbNama = new StringBuilder();
        TgBot.tambahNamaPengguna(sbNama,
                jsonDariTeks("{\"first_name\":\"Ani\","
                        + "\"last_name\":\"123456\"}"));
        TgBot.tambahNamaPengguna(sbNama, null);
        TgBot.tambahNamaPengguna(sbNama,
                jsonDariTeks("{\"first_name\":\"Budi\"}"));
        assertEquals("Ani\n123456\nBudi", sbNama.toString());
        StringBuilder sbPesan = new StringBuilder();
        TgBot.tambahTeksPesanBersarang(sbPesan,
                jsonDariTeks("{\"text\":\"t\",\"caption\":\"c\"}"), 3);
        assertEquals("t\nc", sbPesan.toString());
    }

    @Test
    public void pesanPerluHapus_teksObjekLainAudit3348() {
        // Audit 3348: residu #3331 - pembawa teks bebas / nama
        // Audit 3348: User Bot API yang belum dipindai; tiap kasus
        // Audit 3348: mengunci ekstraksi (string eksak) dan ujungnya
        // Audit 3348: (pesanPerluHapus true bila ada PIN). Nilai
        // Audit 3348: eksak diverifikasi lewat simulasi Python
        // Audit 3348: dari logika yang sama sebelum commit
        // Audit 3348: (/tmp/probe-3348.py, 42/42 LOLOS).
        // Audit 3348: pengirim + terusan.
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"from\":{\"first_name\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"from\":{\"first_name\":\"123456\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"forward_origin\":{\"type\":\"user\","
                        + "\"sender_user\":{\"first_name\":\"123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forward_origin\":{\"type\":\"user\","
                                + "\"sender_user\":"
                                + "{\"first_name\":\"123456\"}}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"forward_origin\":"
                        + "{\"type\":\"hidden_user\","
                        + "\"sender_user_name\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forward_origin\":"
                                + "{\"type\":\"hidden_user\","
                                + "\"sender_user_name\":\"123456\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"forward_origin\":{\"type\":\"chat\","
                        + "\"sender_chat\":{\"title\":\"123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forward_origin\":{\"type\":\"chat\","
                                + "\"sender_chat\":"
                                + "{\"title\":\"123456\"}}}"))));
        // Audit 3348: varian channel memakai kunci "chat" (bukan
        // Audit 3348: "sender_chat") + author_signature.
        assertEquals("Kanal 123456\nAdmin", TgBot.teksPoll(
                jsonDariTeks("{\"forward_origin\":{\"type\":\"channel\","
                        + "\"chat\":{\"title\":\"Kanal 123456\"},"
                        + "\"author_signature\":\"Admin\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forward_origin\":{\"type\":\"channel\","
                                + "\"chat\":"
                                + "{\"title\":\"Kanal 123456\"},"
                                + "\"author_signature\":\"Admin\"}}"))));
        assertEquals("123456\nBudi\nTtd\nGrup", TgBot.teksPoll(
                jsonDariTeks("{\"forward_from\":"
                        + "{\"first_name\":\"123456\"},"
                        + "\"forward_sender_name\":\"Budi\","
                        + "\"forward_signature\":\"Ttd\","
                        + "\"forward_from_chat\":{\"title\":\"Grup\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"forward_from\":"
                                + "{\"first_name\":\"123456\"},"
                                + "\"forward_sender_name\":\"Budi\","
                                + "\"forward_signature\":\"Ttd\","
                                + "\"forward_from_chat\":"
                                + "{\"title\":\"Grup\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"author_signature\":\"123456\"}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"author_signature\":\"123456\"}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"sender_chat\":{\"title\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"sender_chat\":{\"title\":\"123456\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"sender_business_bot\":"
                        + "{\"first_name\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"sender_business_bot\":"
                                + "{\"first_name\":\"123456\"}}"))));
        // Audit 3348: markup balasan + pratinjau + entitas.
        assertEquals("123456\nOK\nBatal", TgBot.teksPoll(
                jsonDariTeks("{\"reply_markup\":{\"inline_keyboard\":"
                        + "[[{\"text\":\"123456\"},{\"text\":\"OK\"}],"
                        + "[{\"text\":\"Batal\"}]]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_markup\":{\"inline_keyboard\":"
                                + "[[{\"text\":\"123456\"},"
                                + "{\"text\":\"OK\"}],"
                                + "[{\"text\":\"Batal\"}]]}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_markup\":{\"keyboard\":"
                        + "[[{\"text\":\"123456\"}]]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_markup\":{\"keyboard\":"
                                + "[[{\"text\":\"123456\"}]]}}"))));
        assertEquals("https://contoh.invalid/123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"klik di sini\","
                        + "\"link_preview_options\":"
                        + "{\"url\":\"https://contoh.invalid/123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"klik di sini\","
                                + "\"link_preview_options\":"
                                + "{\"url\":"
                                + "\"https://contoh.invalid/123456\"}}"))));
        assertEquals("https://contoh.invalid/123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"klik di sini\",\"entities\":"
                        + "[{\"type\":\"text_link\",\"offset\":0,"
                        + "\"length\":4,"
                        + "\"url\":\"https://contoh.invalid/123456\"}]}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"klik di sini\",\"entities\":"
                                + "[{\"type\":\"text_link\",\"offset\":0,"
                                + "\"length\":4,"
                                + "\"url\":\"https://contoh.invalid/"
                                + "123456\"}]}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"entities\":[{\"type\":\"text_mention\","
                        + "\"user\":{\"first_name\":\"123456\"}}]}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"entities\":[{\"type\":\"text_mention\","
                                + "\"user\":"
                                + "{\"first_name\":\"123456\"}}]}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"entities\":[{\"type\":\"pre\","
                        + "\"language\":\"123456\"}]}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"entities\":[{\"type\":\"pre\","
                                + "\"language\":\"123456\"}]}"))));
        assertEquals("https://contoh.invalid/123456", TgBot.teksPoll(
                jsonDariTeks("{\"caption_entities\":"
                        + "[{\"type\":\"text_link\","
                        + "\"url\":\"https://contoh.invalid/123456\"}]}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"caption_entities\":"
                                + "[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/"
                                + "123456\"}]}"))));
        // Audit 3348: balasan luar (ExternalReplyInfo).
        assertEquals("123456\ndoc.pdf", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"origin\":"
                        + "{\"type\":\"hidden_user\","
                        + "\"sender_user_name\":\"123456\"},"
                        + "\"document\":{\"file_name\":\"doc.pdf\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"origin\":"
                                + "{\"type\":\"hidden_user\","
                                + "\"sender_user_name\":\"123456\"},"
                                + "\"document\":"
                                + "{\"file_name\":\"doc.pdf\"}}}"))));
        assertEquals("Grup 123456\nq 123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":"
                        + "{\"chat\":{\"title\":\"Grup 123456\"},"
                        + "\"poll\":{\"question\":\"q 123456\","
                        + "\"options\":[]}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":"
                                + "{\"chat\":"
                                + "{\"title\":\"Grup 123456\"},"
                                + "\"poll\":{\"question\":\"q 123456\","
                                + "\"options\":[]}}}"))));
        assertEquals("https://contoh.invalid/123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":"
                        + "{\"link_preview_options\":"
                        + "{\"url\":\"https://contoh.invalid/123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":"
                                + "{\"link_preview_options\":"
                                + "{\"url\":\"https://contoh.invalid/"
                                + "123456\"}}}"))));
        assertEquals("stiker 123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"sticker\":"
                        + "{\"set_name\":\"stiker 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"sticker\":"
                                + "{\"set_name\":\"stiker 123456\"}}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"story\":"
                        + "{\"chat\":{\"title\":\"123456\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"story\":"
                                + "{\"chat\":{\"title\":\"123456\"}}}}"))));
        // Audit 3348: anggota + dibagikan + giveaway.
        assertEquals("Ani\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"new_chat_members\":"
                        + "[{\"first_name\":\"Ani\"},"
                        + "{\"first_name\":\"123456\"}]}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"new_chat_members\":"
                                + "[{\"first_name\":\"Ani\"},"
                                + "{\"first_name\":\"123456\"}]}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"left_chat_member\":"
                        + "{\"first_name\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"left_chat_member\":"
                                + "{\"first_name\":\"123456\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"users_shared\":{\"users\":"
                        + "[{\"first_name\":\"123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"users_shared\":{\"users\":"
                                + "[{\"first_name\":\"123456\"}]}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"chat_shared\":{\"title\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"chat_shared\":{\"title\":\"123456\"}}"))));
        assertEquals("Hadiah\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"giveaway\":"
                        + "{\"chats\":[{\"title\":\"123456\"}],"
                        + "\"prize_description\":\"Hadiah\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"giveaway\":"
                                + "{\"chats\":[{\"title\":\"123456\"}],"
                                + "\"prize_description\":\"Hadiah\"}}"))));
        assertEquals("Hadiah\nKanal\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"giveaway_winners\":"
                        + "{\"chat\":{\"title\":\"Kanal\"},"
                        + "\"winners\":[{\"first_name\":\"123456\"}],"
                        + "\"prize_description\":\"Hadiah\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"giveaway_winners\":"
                                + "{\"chat\":{\"title\":\"Kanal\"},"
                                + "\"winners\":"
                                + "[{\"first_name\":\"123456\"}],"
                                + "\"prize_description\":\"Hadiah\"}}"))));
        // Audit 3348: poll + checklist (objek yang sudah dipindai,
        // Audit 3348: celah di dalamnya).
        assertEquals("q\ndesk 123456", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":[],"
                        + "\"description\":\"desk 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"description\":\"desk 123456\"}}"))));
        assertEquals("q\nsalah\nhttps://contoh.invalid/123456",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"explanation\":\"salah\","
                                + "\"explanation_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"explanation\":\"salah\","
                                + "\"explanation_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}]}}"))));
        assertEquals("q\nA\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":"
                        + "[{\"text\":\"A\",\"added_by_user\":"
                        + "{\"first_name\":\"123456\"}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"added_by_user\":"
                                + "{\"first_name\":\"123456\"}}]}}"))));
        assertEquals("Daftar\nbeli\nhttps://contoh.invalid/123456\nAni\nGrup",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist\":{\"title\":\"Daftar\",\"tasks\":"
                                + "[{\"text\":\"beli\","
                                + "\"text_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}],"
                                + "\"completed_by_user\":"
                                + "{\"first_name\":\"Ani\"},"
                                + "\"completed_by_chat\":"
                                + "{\"title\":\"Grup\"}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist\":{\"title\":\"Daftar\",\"tasks\":"
                                + "[{\"text\":\"beli\","
                                + "\"text_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}],"
                                + "\"completed_by_user\":"
                                + "{\"first_name\":\"Ani\"},"
                                + "\"completed_by_chat\":"
                                + "{\"title\":\"Grup\"}}]}}"))));
        assertEquals("Daftar\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist\":{\"title\":\"Daftar\","
                        + "\"title_entities\":[{\"type\":\"text_mention\","
                        + "\"user\":{\"first_name\":\"123456\"}}],"
                        + "\"tasks\":[]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist\":{\"title\":\"Daftar\","
                                + "\"title_entities\":"
                                + "[{\"type\":\"text_mention\","
                                + "\"user\":{\"first_name\":\"123456\"}}],"
                                + "\"tasks\":[]}}"))));
        // Audit 3348: field baru ikut terpindai di pesan bersarang.
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":{\"forward_origin\":"
                        + "{\"type\":\"hidden_user\","
                        + "\"sender_user_name\":\"123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":{\"forward_origin\":"
                                + "{\"type\":\"hidden_user\","
                                + "\"sender_user_name\":\"123456\"}}}"))));
        // Audit 3348: negatif - batas yang SENGAJA tak dibaca.
        assertEquals("OK", TgBot.teksPoll(
                jsonDariTeks("{\"reply_markup\":{\"inline_keyboard\":"
                        + "[[{\"text\":\"OK\","
                        + "\"callback_data\":\"123456\"}]]}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_markup\":{\"inline_keyboard\":"
                                + "[[{\"text\":\"OK\","
                                + "\"callback_data\":\"123456\"}]]}}"))));
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"entities\":[{\"type\":\"url\","
                        + "\"offset\":0,\"length\":4}]}")));
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"users_shared\":{\"request_id\":7,"
                        + "\"users\":[]}}")));
        assertEquals("https://contoh.invalid/halo", TgBot.teksPoll(
                jsonDariTeks("{\"link_preview_options\":"
                        + "{\"url\":\"https://contoh.invalid/halo\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"link_preview_options\":"
                                + "{\"url\":"
                                + "\"https://contoh.invalid/halo\"}}"))));
        assertEquals("Budi", TgBot.teksPoll(
                jsonDariTeks("{\"from\":{\"first_name\":\"Budi\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"from\":{\"first_name\":\"Budi\"}}"))));
        // Audit 3370: quote.entities DIBALIK dari Audit 3348 - issue
        // Audit 3370: #3370 butir 16 memerintahkan membacanya (tambah
        // Audit 3370: TeksEntitas); jujur dicatat: dokumen resmi Bot
        // Audit 3370: API 10.5 hanya mempertahankan entitas format di
        // Audit 3370: kutipan, jadi text_link/text_mention/pre praktis
        // Audit 3370: tak pernah muncul di sini - baca ini adalah
        // Audit 3370: pertahanan berlapis, bukan celah lalu lintas
        // Audit 3370: nyata; yang benar-benar baru di kutipan adalah
        // Audit 3370: rich_texts (lihat tes Audit 3370).
        assertEquals("kutip\nhttps://contoh.invalid/123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"x\",\"quote\":{\"text\":\"kutip\","
                        + "\"entities\":[{\"type\":\"text_link\",\"url\":"
                        + "\"https://contoh.invalid/123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"x\",\"quote\":{\"text\":\"kutip\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/"
                                + "123456\"}]}}"))));
        // Audit 3348: question_entities SENGAJA tak dibaca - Bot
        // Audit 3348: API hanya mengizinkan custom emoji di sana.
        assertEquals("q", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":[],"
                        + "\"question_entities\":[{\"type\":\"custom_emoji\","
                        + "\"custom_emoji_id\":\"abc\"}]}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"question_entities\":"
                                + "[{\"type\":\"custom_emoji\","
                                + "\"custom_emoji_id\":\"abc\"}]}}"))));
        // Audit 3348: kontrol lama tetap jalan.
        assertEquals("Taman\nJl. Merdeka", TgBot.teksPoll(
                jsonDariTeks("{\"venue\":{\"title\":\"Taman\","
                        + "\"address\":\"Jl. Merdeka\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"venue\":{\"title\":\"Taman\","
                                + "\"address\":\"Jl. Merdeka\"}}"))));
        assertEquals("Budi\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"contact\":{\"first_name\":\"Budi\","
                        + "\"phone_number\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"contact\":{\"first_name\":\"Budi\","
                                + "\"phone_number\":\"123456\"}}"))));
    }

    @Test
    public void teksObjekLain3348_helperLangsung() {
        // Audit 3348: jejak langsung helper baru (gerbang menuduh
        // Audit 3348: metode baru tanpa jejak di tes).
        StringBuilder sbObrolan = new StringBuilder();
        TgBot.tambahNamaObrolan(sbObrolan,
                jsonDariTeks("{\"title\":\"Kanal\",\"first_name\":\"A\","
                        + "\"last_name\":\"B\"}"));
        TgBot.tambahNamaObrolan(sbObrolan, null);
        TgBot.tambahNamaObrolan(sbObrolan,
                jsonDariTeks("{\"title\":\"Grup\"}"));
        assertEquals("Kanal\nA\nB\nGrup", sbObrolan.toString());
        StringBuilder sbAsal = new StringBuilder();
        TgBot.tambahAsalTerusan(sbAsal,
                jsonDariTeks("{\"sender_user\":{\"first_name\":\"Ani\"},"
                        + "\"sender_user_name\":\"\","
                        + "\"chat\":{\"title\":\"Kanal\"},"
                        + "\"author_signature\":\"Ttd\"}"));
        TgBot.tambahAsalTerusan(sbAsal, null);
        assertEquals("Ani\nKanal\nTtd", sbAsal.toString());
        StringBuilder sbMarkup = new StringBuilder();
        TgBot.tambahTeksMarkup(sbMarkup,
                jsonDariTeks("{\"inline_keyboard\":[[{\"text\":\"A\"}]],"
                        + "\"keyboard\":[[{\"text\":\"B\"}]]}"));
        TgBot.tambahTeksMarkup(sbMarkup, null);
        assertEquals("A\nB", sbMarkup.toString());
        StringBuilder sbEntitas = new StringBuilder();
        TgBot.tambahTeksEntitas(sbEntitas,
                jsonDariTeks("{\"e\":[{\"type\":\"text_link\","
                        + "\"url\":\"https://contoh.invalid/123456\"},"
                        + "{\"type\":\"text_mention\","
                        + "\"user\":{\"first_name\":\"Ani\"}},"
                        + "{\"type\":\"pre\",\"language\":\"py\"},"
                        + "{\"type\":\"bold\"}]}").optJSONArray("e"));
        TgBot.tambahTeksEntitas(sbEntitas, null);
        assertEquals("https://contoh.invalid/123456\nAni\npy",
                sbEntitas.toString());
        StringBuilder sbLuar = new StringBuilder();
        TgBot.tambahBalasanLuar(sbLuar,
                jsonDariTeks("{\"origin\":{\"type\":\"hidden_user\","
                        + "\"sender_user_name\":\"123456\"},"
                        + "\"document\":{\"file_name\":\"doc.pdf\"}}"));
        TgBot.tambahBalasanLuar(sbLuar, null);
        assertEquals("123456\ndoc.pdf", sbLuar.toString());
    }

    @Test
    public void pesanPerluHapus_teksObjekLainAudit3370() {
        // Audit 3370: residu #3348 - 20 pembawa teks Bot API
        // Audit 3370: 10.2-10.5; tiap kasus mengunci ekstraksi
        // Audit 3370: (string eksak) dan ujungnya (pesanPerluHapus
        // Audit 3370: true bila ada PIN). Nilai eksak diverifikasi
        // Audit 3370: lewat simulasi Python dari logika yang sama
        // Audit 3370: sebelum commit (/tmp/probe-3370.py, 61/61).
        // Audit 3370: butir 1 - koreksi: ChecklistTasksDone (Bot
        // Audit 3370: API 10.5) TAK PUNYA larik tasks[]; teks tugas
        // Audit 3370: hidup di checklist_message.checklist.tasks[]
        // Audit 3370: dan SUDAH dipindai - kasus ini menguncinya,
        // Audit 3370: dan tes id-id integer di tes 3331 tetap "".
        assertEquals("Daftar\ntugas 123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist_tasks_done\":"
                        + "{\"checklist_message\":{\"checklist\":"
                        + "{\"title\":\"Daftar\",\"tasks\":"
                        + "[{\"text\":\"tugas 123456\"}]}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist_tasks_done\":"
                                + "{\"checklist_message\":{\"checklist\":"
                                + "{\"title\":\"Daftar\",\"tasks\":"
                                + "[{\"text\":\"tugas 123456\"}]}}}}"))));
        // Audit 3370: checklist_tasks_added.checklist_message -
        // Audit 3370: bentuk yang sama (di luar daftar issue,
        // Audit 3370: dicatat sebagai deviasi di pesan commit).
        assertEquals("daftar 123456", TgBot.teksPoll(
                jsonDariTeks("{\"checklist_tasks_added\":"
                        + "{\"checklist_message\":"
                        + "{\"text\":\"daftar 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"checklist_tasks_added\":"
                                + "{\"checklist_message\":"
                                + "{\"text\":\"daftar 123456\"}}}"))));
        // Audit 3370: butir 2 - opsi poll ditambah/dihapus.
        assertEquals("opsi 123456\nq", TgBot.teksPoll(
                jsonDariTeks("{\"poll_option_added\":"
                        + "{\"option_text\":\"opsi 123456\","
                        + "\"poll_message\":{\"poll\":{\"question\":\"q\","
                        + "\"options\":[]}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll_option_added\":"
                                + "{\"option_text\":\"opsi 123456\","
                                + "\"poll_message\":{\"poll\":"
                                + "{\"question\":\"q\","
                                + "\"options\":[]}}}}"))));
        assertEquals("opsi\nhttps://contoh.invalid/123456",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll_option_added\":{\"option_text\":\"opsi\","
                                + "\"option_text_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll_option_added\":"
                                + "{\"option_text\":\"opsi\","
                                + "\"option_text_entities\":"
                                + "[{\"type\":\"text_link\",\"url\":"
                                + "\"https://contoh.invalid/"
                                + "123456\"}]}}"))));
        assertEquals("hapus 123456\npesan 123456", TgBot.teksPoll(
                jsonDariTeks("{\"poll_option_deleted\":"
                        + "{\"option_text\":\"hapus 123456\","
                        + "\"poll_message\":"
                        + "{\"text\":\"pesan 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll_option_deleted\":"
                                + "{\"option_text\":\"hapus 123456\","
                                + "\"poll_message\":"
                                + "{\"text\":\"pesan 123456\"}}}"))));
        // Audit 3370: butir 3 - postingan yang disarankan.
        assertEquals("tolak 123456\npost 123456", TgBot.teksPoll(
                jsonDariTeks("{\"suggested_post_declined\":"
                        + "{\"comment\":\"tolak 123456\","
                        + "\"suggested_post_message\":"
                        + "{\"text\":\"post 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"suggested_post_declined\":"
                                + "{\"comment\":\"tolak 123456\","
                                + "\"suggested_post_message\":"
                                + "{\"text\":\"post 123456\"}}}"))));
        assertEquals("setuju 123456", TgBot.teksPoll(
                jsonDariTeks("{\"suggested_post_approved\":"
                        + "{\"suggested_post_message\":"
                        + "{\"text\":\"setuju 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"suggested_post_approved\":"
                                + "{\"suggested_post_message\":"
                                + "{\"text\":\"setuju 123456\"}}}"))));
        assertEquals("bayar 123456", TgBot.teksPoll(
                jsonDariTeks("{\"suggested_post_paid\":"
                        + "{\"suggested_post_message\":"
                        + "{\"text\":\"bayar 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"suggested_post_paid\":"
                                + "{\"suggested_post_message\":"
                                + "{\"text\":\"bayar 123456\"}}}"))));
        assertEquals("kembali 123456", TgBot.teksPoll(
                jsonDariTeks("{\"suggested_post_refunded\":"
                        + "{\"suggested_post_message\":"
                        + "{\"text\":\"kembali 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"suggested_post_refunded\":"
                                + "{\"suggested_post_message\":"
                                + "{\"text\":\"kembali 123456\"}}}"))));
        assertEquals("gagal 123456", TgBot.teksPoll(
                jsonDariTeks("{\"suggested_post_approval_failed\":"
                        + "{\"suggested_post_message\":"
                        + "{\"text\":\"gagal 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"suggested_post_approval_failed\":"
                                + "{\"suggested_post_message\":"
                                + "{\"text\":\"gagal 123456\"}}}"))));
        // Audit 3370: butir 4 - giveaway selesai.
        assertEquals("Hadiah 123456", TgBot.teksPoll(
                jsonDariTeks("{\"giveaway_completed\":"
                        + "{\"giveaway_message\":{\"giveaway\":"
                        + "{\"prize_description\":"
                        + "\"Hadiah 123456\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"giveaway_completed\":"
                                + "{\"giveaway_message\":{\"giveaway\":"
                                + "{\"prize_description\":"
                                + "\"Hadiah 123456\"}}}}"))));
        // Audit 3370: butir 5 - transfer TON.
        assertEquals("kirim 123456\n1000\nEQabc", TgBot.teksPoll(
                jsonDariTeks("{\"ton_wallet_transfer\":"
                        + "{\"comment\":\"kirim 123456\","
                        + "\"amount\":\"1000\","
                        + "\"peer_address\":\"EQabc\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"ton_wallet_transfer\":"
                                + "{\"comment\":\"kirim 123456\","
                                + "\"amount\":\"1000\","
                                + "\"peer_address\":\"EQabc\"}}"))));
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"ton_wallet_transfer\":"
                        + "{\"amount\":\"123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"ton_wallet_transfer\":"
                                + "{\"amount\":\"123456\"}}"))));
        // Audit 3370: butir 6 - widget HTML.
        assertEquals("<b>123456</b>\npub\nchat", TgBot.teksPoll(
                jsonDariTeks("{\"widget\":{\"html\":\"<b>123456</b>\","
                        + "\"public_data\":\"pub\","
                        + "\"chat_data\":\"chat\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"widget\":{\"html\":\"<b>123456</b>\","
                                + "\"public_data\":\"pub\","
                                + "\"chat_data\":\"chat\"}}"))));
        // Audit 3370: widget balasan luar - dibaca sekali saja
        // Audit 3370: (lewat teksPollDalam, bukan dua kali).
        assertEquals("wid 123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"widget\":"
                        + "{\"html\":\"wid 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"widget\":"
                                + "{\"html\":\"wid 123456\"}}}"))));
        // Audit 3370: butir 7 - teks hadiah.
        assertEquals("hadiah 123456\nhttps://contoh.invalid/x",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift\":{\"text\":\"hadiah 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/x\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift\":{\"text\":\"hadiah 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/"
                                + "x\"}]}}"))));
        assertEquals("unik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"unique_gift\":"
                        + "{\"text\":\"unik 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"unique_gift\":"
                                + "{\"text\":\"unik 123456\"}}"))));
        // Audit 3370: butir 8 - data Web App.
        assertEquals("data 123456\ntombol", TgBot.teksPoll(
                jsonDariTeks("{\"web_app_data\":"
                        + "{\"data\":\"data 123456\","
                        + "\"button_text\":\"tombol\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"web_app_data\":"
                                + "{\"data\":\"data 123456\","
                                + "\"button_text\":\"tombol\"}}"))));
        // Audit 3370: butir 9 - izin tulis + pengundang.
        assertEquals("Aplikasi 123456\nBudi", TgBot.teksPoll(
                jsonDariTeks("{\"write_access_allowed\":"
                        + "{\"web_app_name\":\"Aplikasi 123456\","
                        + "\"inviter\":{\"first_name\":\"Budi\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"write_access_allowed\":"
                                + "{\"web_app_name\":\"Aplikasi 123456\","
                                + "\"inviter\":"
                                + "{\"first_name\":\"Budi\"}}}"))));
        // Audit 3370: butir 10 - cerita.
        assertEquals("Cerita 123456", TgBot.teksPoll(
                jsonDariTeks("{\"story\":{\"chat\":"
                        + "{\"title\":\"Cerita 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"story\":{\"chat\":"
                                + "{\"title\":\"Cerita 123456\"}}}"))));
        assertEquals("Balas 123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_story\":{\"chat\":"
                        + "{\"title\":\"Balas 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_story\":{\"chat\":"
                                + "{\"title\":\"Balas 123456\"}}}"))));
        // Audit 3370: cerita balasan luar tetap sekali saja
        // Audit 3370: (baca langsung lama dipindah ke teksObjekLain
        // Audit 3370: supaya tak ganda).
        assertEquals("123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"story\":"
                        + "{\"chat\":{\"title\":\"123456\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"story\":"
                                + "{\"chat\":{\"title\":\"123456\"}}}}"))));
        // Audit 3370: butir 11 - via/receiver/tamu.
        assertEquals("Bot 123456\nTerima\nPemicu\nGrup", TgBot.teksPoll(
                jsonDariTeks("{\"via_bot\":"
                        + "{\"first_name\":\"Bot 123456\"},"
                        + "\"receiver_user\":{\"first_name\":\"Terima\"},"
                        + "\"guest_bot_caller_user\":"
                        + "{\"first_name\":\"Pemicu\"},"
                        + "\"guest_bot_caller_chat\":"
                        + "{\"title\":\"Grup\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"via_bot\":"
                                + "{\"first_name\":\"Bot 123456\"},"
                                + "\"receiver_user\":"
                                + "{\"first_name\":\"Terima\"},"
                                + "\"guest_bot_caller_user\":"
                                + "{\"first_name\":\"Pemicu\"},"
                                + "\"guest_bot_caller_chat\":"
                                + "{\"title\":\"Grup\"}}"))));
        // Audit 3370: butir 12 - topik DM.
        assertEquals("Topik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"direct_messages_topic\":{\"user\":"
                        + "{\"first_name\":\"Topik 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"direct_messages_topic\":{\"user\":"
                                + "{\"first_name\":\"Topik 123456\"}}}"))));
        // Audit 3370: butir 13 - pemilik baru + bot terkelola.
        assertEquals("Pemilik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"chat_owner_changed\":{\"new_owner\":"
                        + "{\"first_name\":\"Pemilik 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"chat_owner_changed\":{\"new_owner\":"
                                + "{\"first_name\":\"Pemilik 123456\"}}}"))));
        assertEquals("Kelola 123456", TgBot.teksPoll(
                jsonDariTeks("{\"managed_bot_created\":{\"bot\":"
                        + "{\"first_name\":\"Kelola 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"managed_bot_created\":{\"bot\":"
                                + "{\"first_name\":\"Kelola 123456\"}}}"))));
        // Audit 3370: butir 14 - komunitas.
        assertEquals("Komunitas 123456", TgBot.teksPoll(
                jsonDariTeks("{\"community_chat_added\":{\"community\":"
                        + "{\"name\":\"Komunitas 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"community_chat_added\":{\"community\":"
                                + "{\"name\":\"Komunitas 123456\"}}}"))));
        assertEquals("Gabung 123456", TgBot.teksPoll(
                jsonDariTeks("{\"community_chat_joined\":{\"community\":"
                        + "{\"name\":\"Gabung 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"community_chat_joined\":{\"community\":"
                                + "{\"name\":\"Gabung 123456\"}}}"))));
        // Audit 3370: butir 15 - judul + tag.
        assertEquals("Judul 123456", TgBot.teksPoll(
                jsonDariTeks("{\"new_chat_title\":\"Judul 123456\"}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"new_chat_title\":\"Judul 123456\"}"))));
        assertEquals("Tag 123456", TgBot.teksPoll(
                jsonDariTeks("{\"sender_tag\":\"Tag 123456\"}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"sender_tag\":\"Tag 123456\"}"))));
        // Audit 3370: butir 16 - kutipan dari pesan rich.
        assertEquals("kaya 123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"x\",\"quote\":{\"text\":\"\","
                        + "\"rich_texts\":[\"kaya 123456\"]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"x\",\"quote\":{\"text\":\"\","
                                + "\"rich_texts\":"
                                + "[\"kaya 123456\"]}}"))));
        assertEquals("tebal 123456", TgBot.teksPoll(
                jsonDariTeks("{\"text\":\"x\",\"quote\":{\"text\":\"\","
                        + "\"rich_texts\":[{\"type\":\"bold\","
                        + "\"text\":\"tebal 123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"text\":\"x\",\"quote\":{\"text\":\"\","
                                + "\"rich_texts\":[{\"type\":\"bold\","
                                + "\"text\":\"tebal 123456\"}]}}"))));
        // Audit 3370: butir 17 - media opsi poll.
        assertEquals("q\nA\n123456.pdf", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":"
                        + "[{\"text\":\"A\",\"media\":{\"document\":"
                        + "{\"file_name\":\"123456.pdf\"}}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"media\":"
                                + "{\"document\":"
                                + "{\"file_name\":\"123456.pdf\"}}}]}}"))));
        assertEquals("q\nA\nhttps://contoh.invalid/123456",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"media\":{\"link\":"
                                + "{\"url\":\"https://contoh.invalid/"
                                + "123456\"}}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"media\":{\"link\":"
                                + "{\"url\":\"https://contoh.invalid/"
                                + "123456\"}}}]}}"))));
        assertEquals("q\nA\nTempat 123456\nJl. X", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":"
                        + "[{\"text\":\"A\",\"media\":{\"venue\":"
                        + "{\"title\":\"Tempat 123456\","
                        + "\"address\":\"Jl. X\"}}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"media\":{\"venue\":"
                                + "{\"title\":\"Tempat 123456\","
                                + "\"address\":\"Jl. X\"}}}]}}"))));
        assertEquals("q\nA\nstiker 123456", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":"
                        + "[{\"text\":\"A\",\"media\":{\"sticker\":"
                        + "{\"set_name\":\"stiker 123456\"}}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":"
                                + "[{\"text\":\"A\",\"media\":{\"sticker\":"
                                + "{\"set_name\":\"stiker 123456\"}}}]}}"))));
        assertEquals("q\nvid 123456.mp4", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":[],"
                        + "\"media\":{\"video\":"
                        + "{\"file_name\":\"vid 123456.mp4\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"media\":{\"video\":"
                                + "{\"file_name\":\"vid 123456.mp4\"}}}}"))));
        assertEquals("q\ne\nanim 123456.gif", TgBot.teksPoll(
                jsonDariTeks("{\"poll\":{\"question\":\"q\",\"options\":[],"
                        + "\"explanation\":\"e\","
                        + "\"explanation_media\":{\"animation\":"
                        + "{\"file_name\":\"anim 123456.gif\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"poll\":{\"question\":\"q\",\"options\":[],"
                                + "\"explanation\":\"e\","
                                + "\"explanation_media\":{\"animation\":"
                                + "{\"file_name\":\"anim 123456.gif\"}}}}"))));
        // Audit 3370: butir 18 - vcard kontak.
        assertEquals("Budi\nvcard 123456", TgBot.teksPoll(
                jsonDariTeks("{\"contact\":{\"first_name\":\"Budi\","
                        + "\"vcard\":\"vcard 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"contact\":{\"first_name\":\"Budi\","
                                + "\"vcard\":\"vcard 123456\"}}"))));
        // Audit 3370: butir 19 - video berbayar; live_photo
        // Audit 3370: berbayar tetap "" (LivePhoto tak punya
        // Audit 3370: file_name di Bot API 10.5).
        assertEquals("bayar 123456.mp4", TgBot.teksPoll(
                jsonDariTeks("{\"paid_media\":{\"paid_media\":"
                        + "[{\"type\":\"video\",\"video\":"
                        + "{\"file_name\":\"bayar 123456.mp4\"}},"
                        + "{\"type\":\"photo\",\"photo\":[]}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"paid_media\":{\"paid_media\":"
                                + "[{\"type\":\"video\",\"video\":"
                                + "{\"file_name\":\"bayar 123456.mp4\"}},"
                                + "{\"type\":\"photo\",\"photo\":[]}]}}"))));
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"paid_media\":{\"paid_media\":"
                        + "[{\"type\":\"live_photo\",\"live_photo\":"
                        + "{\"file_id\":\"abc\"}}]}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"paid_media\":{\"paid_media\":"
                                + "[{\"type\":\"live_photo\","
                                + "\"live_photo\":"
                                + "{\"file_id\":\"abc\"}}]}}"))));
        // Audit 3370: butir 20 - pesan rich (terverifikasi: Message
        // Audit 3370: .rich_message adalah field Message di dokumen
        // Audit 3370: resmi Bot API 10.5, jadi sampai lewat
        // Audit 3370: getUpdates seperti field Message lain).
        assertEquals("kaya 123456", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"paragraph\","
                        + "\"text\":\"kaya 123456\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"paragraph\","
                                + "\"text\":\"kaya 123456\"}]}}"))));
        assertEquals("tebal\n123456", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"paragraph\",\"text\":"
                        + "[{\"type\":\"bold\",\"text\":\"tebal\"},"
                        + "{\"type\":\"italic\",\"text\":\"123456\"}]}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"paragraph\",\"text\":"
                                + "[{\"type\":\"bold\",\"text\":\"tebal\"},"
                                + "{\"type\":\"italic\","
                                + "\"text\":\"123456\"}]}]}}"))));
        assertEquals("sel 123456", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"table\",\"rows\":"
                        + "[[{\"text\":\"sel 123456\"}]]}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"table\",\"rows\":"
                                + "[[{\"text\":\"sel 123456\"}]]}]}}"))));
        assertEquals("tombol\nhttps://contoh.invalid/123456",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"buttons\",\"buttons\":"
                                + "[{\"text\":\"tombol\",\"url\":"
                                + "\"https://contoh.invalid/123456\"}]}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"buttons\",\"buttons\":"
                                + "[{\"text\":\"tombol\",\"url\":"
                                + "\"https://contoh.invalid/"
                                + "123456\"}]}]}}"))));
        assertEquals("judul 123456\nisi", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"details\",\"title\":\"judul 123456\","
                        + "\"blocks\":[{\"type\":\"paragraph\","
                        + "\"text\":\"isi\"}]}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"details\","
                                + "\"title\":\"judul 123456\","
                                + "\"blocks\":[{\"type\":\"paragraph\","
                                + "\"text\":\"isi\"}]}]}}"))));
        assertEquals("dok 123456.pdf", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"document\",\"document\":"
                        + "{\"file_name\":\"dok 123456.pdf\"}}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"document\",\"document\":"
                                + "{\"file_name\":\"dok 123456.pdf\"}}]}}"))));
        // Audit 3370: negatif - rich tanpa blok, enum type/style
        // Audit 3370: tak ikut terbaca; batas sisa 0 balasan luar
        // Audit 3370: (teks opsi dibaca, pesan poll-nya tidak).
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":[]}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":[]}}"))));
        assertEquals("halo", TgBot.teksPoll(
                jsonDariTeks("{\"rich_message\":{\"blocks\":"
                        + "[{\"type\":\"paragraph\",\"text\":\"halo\","
                        + "\"style\":\"primary\"}]}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"rich_message\":{\"blocks\":"
                                + "[{\"type\":\"paragraph\","
                                + "\"text\":\"halo\","
                                + "\"style\":\"primary\"}]}}"))));
        assertEquals("opsi 123456", TgBot.teksPoll(
                jsonDariTeks("{\"external_reply\":{\"poll_option_added\":"
                        + "{\"option_text\":\"opsi 123456\","
                        + "\"poll_message\":"
                        + "{\"text\":\"dalam 123456\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"external_reply\":{\"poll_option_added\":"
                                + "{\"option_text\":\"opsi 123456\","
                                + "\"poll_message\":"
                                + "{\"text\":\"dalam 123456\"}}}}"))));
        // Audit 3370: pesan bersarang di dalam balasan (sisa cukup)
        // Audit 3370: tetap terbaca sampai kedalaman yang sama.
        assertEquals("tolak 123456\npost 123456", TgBot.teksPoll(
                jsonDariTeks("{\"reply_to_message\":"
                        + "{\"suggested_post_declined\":"
                        + "{\"comment\":\"tolak 123456\","
                        + "\"suggested_post_message\":"
                        + "{\"text\":\"post 123456\"}}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"reply_to_message\":"
                                + "{\"suggested_post_declined\":"
                                + "{\"comment\":\"tolak 123456\","
                                + "\"suggested_post_message\":"
                                + "{\"text\":\"post 123456\"}}}}"))));
        // Audit 3370: kontrol tanpa PIN tetap tak terhapus.
        assertEquals("halo", TgBot.teksPoll(
                jsonDariTeks("{\"widget\":{\"html\":\"halo\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"widget\":{\"html\":\"halo\"}}"))));
        assertEquals("", TgBot.teksPoll(jsonDariTeks("{}")));
    }

    @Test
    public void pesanPerluHapus_teksObjekLainAudit3384() {
        // Audit 3384: residu #3370 - upgrade hadiah (GiftInfo,
        // Audit 3384: Bot API 10.5) membawa text + entities yang
        // Audit 3384: sama seperti gift; sebelum perbaikan keduanya
        // Audit 3384: tak terbaca (teksPoll ""), jadi PIN di teks
        // Audit 3384: upgrade menetap di riwayat. Nilai eksak
        // Audit 3384: diverifikasi lewat simulasi Python dari
        // Audit 3384: logika yang sama sebelum commit
        // Audit 3384: (/tmp/probe-3384.py, 4/4).
        assertEquals("upgrade 123456\nhttps://contoh.invalid/x",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift_upgrade_sent\":{\"text\":\"upgrade 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/x\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift_upgrade_sent\":{\"text\":\"upgrade 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/"
                                + "x\"}]}}"))));
        assertEquals("upgrade 123456", TgBot.teksPoll(
                jsonDariTeks("{\"gift_upgrade_sent\":"
                        + "{\"text\":\"upgrade 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift_upgrade_sent\":"
                                + "{\"text\":\"upgrade 123456\"}}"))));
        // Audit 3384: kontrol tanpa PIN tetap tak terhapus.
        assertEquals("upgrade halo", TgBot.teksPoll(
                jsonDariTeks("{\"gift_upgrade_sent\":"
                        + "{\"text\":\"upgrade halo\"}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift_upgrade_sent\":"
                                + "{\"text\":\"upgrade halo\"}}"))));
        // Audit 3384: regresi - gift/unique_gift yang sudah ada
        // Audit 3384: (Audit 3370 butir 7) tetap tertangkap.
        assertEquals("hadiah 123456\nhttps://contoh.invalid/x",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift\":{\"text\":\"hadiah 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/x\"}]}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"gift\":{\"text\":\"hadiah 123456\","
                                + "\"entities\":[{\"type\":\"text_link\","
                                + "\"url\":\"https://contoh.invalid/"
                                + "x\"}]}}"))));
        assertEquals("unik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"unique_gift\":"
                        + "{\"text\":\"unik 123456\"}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"unique_gift\":"
                                + "{\"text\":\"unik 123456\"}}"))));
    }

    @Test
    public void pesanPerluHapus_teksObjekLainAudit3385() {
        // Audit 3385: residu #3370 - pemilik keluar
        // Audit 3385: (ChatOwnerLeft, Bot API 9.4/10.5) membawa
        // Audit 3385: new_owner yang berbeda dari from (from
        // Audit 3385: adalah pemilik yang pergi); sebelum
        // Audit 3385: perbaikan new_owner ini tak terbaca (teksPoll
        // Audit 3385: ""), jadi PIN di nama calon pemilik baru
        // Audit 3385: menetap di riwayat. Literal JSON disalin
        // Audit 3385: dari butir 13 Audit 3370 (:2011-2016) yang
        // Audit 3385: sudah lolos CI, hanya kuncinya diganti
        // Audit 3385: chat_owner_changed -> chat_owner_left.
        assertEquals("Pemilik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"chat_owner_left\":{\"new_owner\":"
                        + "{\"first_name\":\"Pemilik 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"chat_owner_left\":{\"new_owner\":"
                                + "{\"first_name\":\"Pemilik 123456\"}}}"))));
        // Audit 3385: kontrol tanpa PIN tetap tak terhapus.
        assertEquals("Pemilik halo", TgBot.teksPoll(
                jsonDariTeks("{\"chat_owner_left\":{\"new_owner\":"
                        + "{\"first_name\":\"Pemilik halo\"}}}")));
        assertFalse(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"chat_owner_left\":{\"new_owner\":"
                                + "{\"first_name\":\"Pemilik halo\"}}}"))));
        // Audit 3385: new_owner opsional - tanpa new_owner tak ada
        // Audit 3385: yang dipindai.
        assertEquals("", TgBot.teksPoll(
                jsonDariTeks("{\"chat_owner_left\":{}}")));
        // Audit 3385: from (pemilik yang pergi) tak menutup
        // Audit 3385: new_owner - keduanya terbaca, berurutan.
        assertEquals("Pergi\nPemilik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"from\":{\"first_name\":\"Pergi\"},"
                        + "\"chat_owner_left\":{\"new_owner\":"
                        + "{\"first_name\":\"Pemilik 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"from\":{\"first_name\":\"Pergi\"},"
                                + "\"chat_owner_left\":{\"new_owner\":"
                                + "{\"first_name\":\"Pemilik 123456\"}}}"))));
        // Audit 3385: regresi - chat_owner_changed yang sudah ada
        // Audit 3385: (Audit 3370 butir 13) tetap tertangkap.
        assertEquals("Pemilik 123456", TgBot.teksPoll(
                jsonDariTeks("{\"chat_owner_changed\":{\"new_owner\":"
                        + "{\"first_name\":\"Pemilik 123456\"}}}")));
        assertTrue(TgBot.pesanPerluHapus("", "", "",
                TgBot.teksPoll(jsonDariTeks(
                        "{\"chat_owner_changed\":{\"new_owner\":"
                                + "{\"first_name\":\"Pemilik 123456\"}}}"))));
    }

    @Test
    public void teksObjekLain3370_helperLangsung() {
        // Audit 3370: jejak langsung helper baru (gerbang menuduh
        // Audit 3370: metode baru tanpa jejak di tes).
        StringBuilder sbWidget = new StringBuilder();
        TgBot.tambahTeksWidget(sbWidget,
                jsonDariTeks("{\"html\":\"<b>x</b>\","
                        + "\"public_data\":\"p\",\"chat_data\":\"c\"}"));
        TgBot.tambahTeksWidget(sbWidget, null);
        assertEquals("<b>x</b>\np\nc", sbWidget.toString());
        StringBuilder sbKaya = new StringBuilder();
        TgBot.tambahTeksKaya(sbKaya,
                jsonDariTeks("{\"blocks\":[{\"type\":\"paragraph\","
                        + "\"text\":\"a\"}]}"));
        TgBot.tambahTeksKaya(sbKaya, null);
        TgBot.tambahTeksKaya(sbKaya, jsonDariTeks("{}"));
        assertEquals("a", sbKaya.toString());
        // Audit 3370: judul details berupa RichText (objek), bukan
        // Audit 3370: String polos.
        StringBuilder sbJudul = new StringBuilder();
        TgBot.tambahTeksKaya(sbJudul,
                jsonDariTeks("{\"blocks\":[{\"type\":\"details\","
                        + "\"title\":{\"type\":\"bold\","
                        + "\"text\":\"judul 123456\"},\"blocks\":"
                        + "[{\"type\":\"paragraph\",\"text\":\"isi\"}]}]}"));
        assertEquals("judul 123456\nisi", sbJudul.toString());
        // Audit 3370: cap kedalaman - 5 lapis details: 4 judul
        // Audit 3370: terbaca, paragraf PIN paling dalam tidak.
        StringBuilder sbCap = new StringBuilder();
        TgBot.tambahTeksKaya(sbCap,
                jsonDariTeks("{\"blocks\":[{\"type\":\"details\","
                        + "\"title\":\"t\",\"blocks\":"
                        + "[{\"type\":\"details\",\"title\":\"t\",\"blocks\":"
                        + "[{\"type\":\"details\",\"title\":\"t\",\"blocks\":"
                        + "[{\"type\":\"details\",\"title\":\"t\",\"blocks\":"
                        + "[{\"type\":\"details\",\"title\":\"t\",\"blocks\":"
                        + "[{\"type\":\"paragraph\","
                        + "\"text\":\"dalam 123456\"}]}]}]}]}]}]}"));
        assertEquals("t\nt\nt\nt", sbCap.toString());
        // Audit 3370: nilai kaya langsung - String dibaca, sisa 0 /
        // Audit 3370: null diam, string di bawah kunci id/format
        // Audit 3370: (type/style) tak ikut terbaca.
        StringBuilder sbNilai = new StringBuilder();
        TgBot.tambahTeksKayaNilai(sbNilai, "langsung", 8);
        TgBot.tambahTeksKayaNilai(sbNilai, "takTerbaca", 0);
        TgBot.tambahTeksKayaNilai(sbNilai, null, 8);
        TgBot.tambahTeksKayaNilai(sbNilai,
                jsonDariTeks("{\"type\":\"x\",\"style\":\"primary\"}"), 8);
        assertEquals("langsung", sbNilai.toString());
        // Audit 3370: media poll langsung - live_photo tak membawa
        // Audit 3370: teks sehingga tak muncul di hasil.
        StringBuilder sbMedia = new StringBuilder();
        TgBot.tambahTeksMediaPoll(sbMedia,
                jsonDariTeks("{\"document\":{\"file_name\":\"d.pdf\"},"
                        + "\"link\":{\"url\":\"https://contoh.invalid/u\"},"
                        + "\"venue\":{\"title\":\"T\",\"address\":\"A\"},"
                        + "\"sticker\":{\"set_name\":\"S\"},"
                        + "\"live_photo\":{\"file_id\":\"x\"}}"));
        TgBot.tambahTeksMediaPoll(sbMedia, null);
        assertEquals("d.pdf\nhttps://contoh.invalid/u\nT\nA\nS",
                sbMedia.toString());
    }

    @Test
    public void pinDariBalasanBedakanPinDanObrolan() {

        assertEquals("123456", TgBot.pinDariBalasan("123456"));
        assertEquals("123456", TgBot.pinDariBalasan("  123456 "));
        assertEquals("ab12", TgBot.pinDariBalasan("ab12"));

        assertEquals("123456", TgBot.pinDariBalasan("PIN:123456"));
        assertEquals("hunter2", TgBot.pinDariBalasan("pin: hunter2"));
        assertEquals("kunci saya", TgBot.pinDariBalasan("PIN:\"kunci saya\""));
        assertEquals("p@ss", TgBot.pinDariBalasan("PIN:p@ss"));

        assertNull(TgBot.pinDariBalasan("halo"));
        assertNull(TgBot.pinDariBalasan("tolong bantu"));
        assertNull(TgBot.pinDariBalasan("webvault"));
        assertNull(TgBot.pinDariBalasan("p@ss"));
        assertNull(TgBot.pinDariBalasan("123"));
        assertNull(TgBot.pinDariBalasan("PIN:"));
        assertNull(TgBot.pinDariBalasan(""));
        assertNull(TgBot.pinDariBalasan(null));
        assertNull(TgBot.pinDariBalasan("1234567890".repeat(13)));
    }

    @Test
    public void pisahkanPinVersiBukanPin() {

        assertArrayEquals(new String[]{"1.32.0", ""}, TgBot.pisahkanPin("1.32.0"));
        assertArrayEquals(new String[]{"terbaru 1.32.0", ""},
                TgBot.pisahkanPin("terbaru 1.32.0"));
        assertArrayEquals(new String[]{"v1.32.0", ""}, TgBot.pisahkanPin("v1.32.0"));
        assertArrayEquals(new String[]{"1.32.0", "123456"},
                TgBot.pisahkanPin("1.32.0 123456"));
        assertArrayEquals(new String[]{"", "123456"}, TgBot.pisahkanPin("123456"));
        assertArrayEquals(new String[]{"1.32.x", ""}, TgBot.pisahkanPin("1.32.x"));
        assertArrayEquals(new String[]{"nama file.zip", ""},
                TgBot.pisahkanPin("nama file.zip"));
        assertArrayEquals(new String[]{"YA file.zip", ""},
                TgBot.pisahkanPin("YA file.zip"));
        assertArrayEquals(new String[]{"", "p@ss!9"}, TgBot.pisahkanPin("PIN:p@ss!9"));
    }

    @Test
    public void pisahkanPinTelanjangBukanPin() {

        assertArrayEquals(new String[]{"foo PIN:", ""}, TgBot.pisahkanPin("foo PIN:"));
        assertArrayEquals(new String[]{"PIN:", ""}, TgBot.pisahkanPin("PIN:"));
    }

    @Test
    public void pisahkanPinKataBiasaTakDimakan() {
        assertArrayEquals(new String[]{"foo bar", ""}, TgBot.pisahkanPin("foo bar"));
        assertArrayEquals(new String[]{"foo", ""}, TgBot.pisahkanPin("foo"));
        assertArrayEquals(new String[]{"YA", ""}, TgBot.pisahkanPin("YA"));
        assertArrayEquals(new String[]{"YA webvault", ""}, TgBot.pisahkanPin("YA webvault"));
        assertArrayEquals(new String[]{"YA backup", ""}, TgBot.pisahkanPin("YA backup"));
        assertArrayEquals(new String[]{"YA", "ab12"}, TgBot.pisahkanPin("YA ab12"));
        assertArrayEquals(new String[]{"YA", "123456"}, TgBot.pisahkanPin("YA 123456"));
    }

    @Test
    public void pisahkanPinSpasiDidukungEksplisit() {
        assertArrayEquals(new String[]{"", "kunci saya 9"},
                TgBot.pisahkanPin("PIN:kunci saya 9"));
        assertArrayEquals(new String[]{"YA", "kunci saya 9"},
                TgBot.pisahkanPin("YA PIN:kunci saya 9"));
        assertArrayEquals(new String[]{"", "kunci saya"},
                TgBot.pisahkanPin("PIN:\"kunci saya\""));
        assertArrayEquals(new String[]{"1.32.0", "kunci saya"},
                TgBot.pisahkanPin("1.32.0 PIN:'kunci saya'"));
        assertArrayEquals(new String[]{"PIN:", ""}, TgBot.pisahkanPin("PIN:"));
    }

    @Test
    public void pisahkanPinKutipAwalanSisaKembali() {
        assertArrayEquals(new String[]{"extra", "kunci saya"},
                TgBot.pisahkanPin("PIN:\"kunci saya\" extra"));
        assertArrayEquals(new String[]{"YA extra", "kunci saya"},
                TgBot.pisahkanPin("YA PIN:'kunci saya' extra"));
        assertArrayEquals(new String[]{"", "kunci saya 9"},
                TgBot.pisahkanPin("PIN:kunci saya 9"));
    }

    @Test
    public void perintahBerbahaya_caresetButuhPin() {
        assertTrue(TgBot.perintahBerbahaya("/careset"));
        assertFalse(TgBot.perintahBerbahaya("/ca"));
        assertFalse(TgBot.perintahBerbahaya("/cabackup"));
    }

    @Test
    public void perintahBerbahaya_hanyaUbahKeadaan() {
        assertTrue(TgBot.perintahBerbahaya("/stop"));
        assertTrue(TgBot.perintahBerbahaya("/stop 123456"));
        assertTrue(TgBot.perintahBerbahaya("/restore YA 123456"));

        assertFalse(TgBot.perintahBerbahaya("/status"));
        assertFalse(TgBot.perintahBerbahaya("/status 123456"));
        assertFalse(TgBot.perintahBerbahaya("/log"));
        assertFalse(TgBot.perintahBerbahaya("/crashlog"));
        assertFalse(TgBot.perintahBerbahaya("/ca"));
        assertFalse(TgBot.perintahBerbahaya("/cabackup"));
        assertFalse(TgBot.perintahBerbahaya("/uptime"));
        assertFalse(TgBot.perintahBerbahaya("/alive"));
        assertFalse(TgBot.perintahBerbahaya("/help"));
        assertFalse(TgBot.perintahBerbahaya(null));
    }

    @Test
    public void pinBasiPerluHapus_hanyaPinYangTertinggal() {
        assertTrue(TgBot.pinBasiPerluHapus("/stop 123456", false, false));
        assertTrue(TgBot.pinBasiPerluHapus("/log 123456", false, false));
        assertTrue(TgBot.pinBasiPerluHapus("123456", false, true));
        assertTrue(TgBot.pinBasiPerluHapus("PIN:123456", true, false));
        assertFalse(TgBot.pinBasiPerluHapus("123456", false, false));
        assertFalse(TgBot.pinBasiPerluHapus("halo semua", false, true));
        assertFalse(TgBot.pinBasiPerluHapus("/status", false, true));
        assertFalse(TgBot.pinBasiPerluHapus("", true, false));
        assertFalse(TgBot.pinBasiPerluHapus(null, true, true));
    }

    @Test
    public void pinBasiPerluHapus_tokenPinDiTengah() {
        assertTrue(TgBot.pinBasiPerluHapus("/restore 123456 YA", false, false));
        assertTrue(TgBot.pinBasiPerluHapus("/restore 123456 YA", false, true));
        assertTrue(TgBot.pinBasiPerluHapus("123456 ok", false, true));
        assertTrue(TgBot.pinBasiPerluHapus("123456 ok", true, false));
        assertFalse(TgBot.pinBasiPerluHapus("/restore YA", false, false));
        assertFalse(TgBot.pinBasiPerluHapus("123456 ok", false, false));
        assertFalse(TgBot.pinBasiPerluHapus("/status 123", false, false));
    }

    @Test
    public void perintahPerluPin_termasukPembacaSensitif() {
        assertTrue(TgBot.perintahPerluPin("/stop 123456"));
        assertTrue(TgBot.perintahPerluPin("/careset"));
        assertTrue(TgBot.perintahPerluPin("/status"));
        assertTrue(TgBot.perintahPerluPin("/log 123456"));
        assertTrue(TgBot.perintahPerluPin("/crashlog"));
        assertTrue(TgBot.perintahPerluPin("/ca"));
        assertTrue(TgBot.perintahPerluPin("/cabackup"));
        // Sejak Audit 861/862 semua perintah info bergerbang PIN, jadi
        // ketiganya ikut perintahPerluPin (mesin pending tombol + hapus
        // pesan PIN kini menjangkaunya juga).
        assertTrue(TgBot.perintahPerluPin("/uptime"));
        assertTrue(TgBot.perintahPerluPin("/alive"));
        assertTrue(TgBot.perintahPerluPin("/versi"));
        assertFalse(TgBot.perintahPerluPin("/help"));
        assertFalse(TgBot.perintahPerluPin(null));
    }

    @Test
    public void pendingMasihBerlaku_batasLimaMenit() {
        long dibuat = 1_000_000L;
        assertTrue(TgBot.pendingMasihBerlaku(dibuat, dibuat));
        assertTrue(TgBot.pendingMasihBerlaku(dibuat, dibuat + TgBot.PENDING_AKSI_MS));
        assertFalse(TgBot.pendingMasihBerlaku(dibuat,
                dibuat + TgBot.PENDING_AKSI_MS + 1));
        assertFalse(TgBot.pendingMasihBerlaku(dibuat, dibuat - 1));
        assertFalse(TgBot.pendingMasihBerlaku(0, dibuat));
    }

    @Test
    public void restoreConfirm_tolakKosongDanAsing() {
        assertFalse(TgBot.isRestoreConfirm(null));
        assertFalse(TgBot.isRestoreConfirm(""));
        assertFalse(TgBot.isRestoreConfirm("tidak"));
        assertFalse(TgBot.isRestoreConfirm("backup"));
        assertFalse(TgBot.isRestoreConfirm("YA sekarang"));

        assertFalse(TgBot.isRestoreConfirm("ok"));
        assertFalse(TgBot.isRestoreConfirm("Y"));
        assertFalse(TgBot.isRestoreConfirm("lanjut"));
    }

    @Test
    public void potongEkor_takMemenggalTengahBaris() {
        assertEquals("", TgBot.potongEkor(null, 10));
        assertEquals("abc", TgBot.potongEkor("abc", 10));

        String panjang = "baris-satu-panjang\ndua\ntiga";
        String potong = TgBot.potongEkor(panjang, 8);
        assertTrue(potong.startsWith("..."));
        assertFalse(potong.contains("baris-satu-panjang"));

        assertEquals("...cdef", TgBot.potongEkor("abcdef", 4));
    }

    @Test
    public void potongEkor_takBelahSurrogate() {
        String emoji = new String(Character.toChars(0x1F600));
        String teks = "ab" + emoji + "cd";
        String potong = TgBot.potongEkor(teks, 4);
        assertFalse(potong.contains("\uFFFD"));
        for (int i = 0; i < potong.length(); i++) {
            char c = potong.charAt(i);
            if (Character.isHighSurrogate(c)) {
                assertTrue(i + 1 < potong.length()
                        && Character.isLowSurrogate(potong.charAt(i + 1)));
            }
            if (Character.isLowSurrogate(c)) {
                assertTrue(i > 0 && Character.isHighSurrogate(potong.charAt(i - 1)));
            }
        }
    }

    @Test
    public void cobaJalankanBg_tolakSaatPoolPenuh() throws Exception {
        // Audit 3300: mengunci seam penolakan pool untuk #3186 -
        // bila seam diubah jadi selalu true / menelan penolakan,
        // fallback jawabCallback mati tanpa ketahuan. Cermin
        // UtilTest.jalankanCekLaporPenolakanDanMenerimaTugas:
        // TgBot.BG = 3 utas + antrean 32, jadi 3 penahan + 32
        // pengisi = 35 slot terisi, pengajuan ke-36 ditolak.
        assertFalse(TgBot.cobaJalankanBg(null));
        final java.util.concurrent.CountDownLatch ringan =
                new java.util.concurrent.CountDownLatch(1);
        assertTrue(TgBot.cobaJalankanBg(ringan::countDown));
        assertTrue(ringan.await(5, java.util.concurrent.TimeUnit.SECONDS));
        final java.util.concurrent.CountDownLatch tahan =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch mulai =
                new java.util.concurrent.CountDownLatch(3);
        try {
            for (int i = 0; i < 3; i++) {
                assertTrue(TgBot.cobaJalankanBg(() -> {
                    mulai.countDown();
                    try {
                        tahan.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            assertTrue(mulai.await(5, java.util.concurrent.TimeUnit.SECONDS));
            for (int i = 0; i < 32; i++) {
                assertTrue(TgBot.cobaJalankanBg(() -> {
                }));
            }
            assertFalse(TgBot.cobaJalankanBg(() -> {
            }));
        } finally {
            tahan.countDown();
        }
        // Audit 3300: pool pulih sesudah penahan dilepas.
        // Audit 3300: Tindak lanjut Maraton 32 (CI head 934f423a,
        // Audit 3300: 1 dari 979 tes gagal di sini): pengajuan
        // Audit 3300: pemulihan langsung sesudah tahan.countDown()
        // Audit 3300: BALAPAN dengan pengosongan antrean - 3 penahan
        // Audit 3300: belum keluar dan 32 pengisi belum terkuras,
        // Audit 3300: jadi antrean masih penuh 32/32 dan pengajuan
        // Audit 3300: ditolak. Itu bukan regresi (tes + pool tak
        // Audit 3300: berubah sejak 3148e94f; lolos CI Maraton
        // Audit 3300: 29/30/31) - tesnya yang mengasumsikan
        // Audit 3300: pemulihan instan. Kini tunggu pemulihan NYATA
        // Audit 3300: dengan coba-ulang sampai 5 detik: sekali
        // Audit 3300: diterima, tugas pasti jalan; bila pool tak
        // Audit 3300: pernah pulih, loop habis dan assertTrue
        // Audit 3300: tetap gagal seperti dulu.
        final java.util.concurrent.CountDownLatch pulih =
                new java.util.concurrent.CountDownLatch(1);
        boolean pulihMasuk = false;
        long batasPulih = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < batasPulih) {
            if (TgBot.cobaJalankanBg(pulih::countDown)) {
                pulihMasuk = true;
                break;
            }
            Thread.sleep(50);
        }
        assertTrue(pulihMasuk);
        assertTrue(pulih.await(5, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    public void keyboardMenu_panelMemuatPerintahDanKembali() {
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_STATUS)
                .contains("\"/status\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_STATUS)
                .contains("\"m:utama\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_KONTROL)
                .contains("\"/stop\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_BACKUP)
                .contains("\"/backup\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_UPDATE)
                .contains("\"/webvault\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_SERTIFIKAT)
                .contains("\"/careset\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_INFO)
                .contains("\"m:utama\""));
    }

    @Test
    public void pisahkanPin_janganMakanKataVersi() {
        assertArrayEquals(new String[]{"terbaru", ""}, TgBot.pisahkanPin("terbaru"));
        assertArrayEquals(new String[]{"latest", ""}, TgBot.pisahkanPin("latest"));
        assertArrayEquals(new String[]{"TERBARU", ""}, TgBot.pisahkanPin("TERBARU"));
        assertArrayEquals(new String[]{"1.32.0", "123456"}, TgBot.pisahkanPin("1.32.0 123456"));
        assertArrayEquals(new String[]{"terbaru", "123456"}, TgBot.pisahkanPin("terbaru 123456"));
        assertArrayEquals(new String[]{"", "123456"}, TgBot.pisahkanPin("123456"));
    }

    @Test
    public void lolosJson_amankanKutipDanKontrol() {
        assertEquals("", TgBot.lolosJson(null));
        assertEquals("a\\\"b\\\\c", TgBot.lolosJson("a\"b\\c"));
        assertEquals("x\\ny", TgBot.lolosJson("x\ny"));

        java.util.Locale semula = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(new java.util.Locale("ar", "EG"));
            assertEquals("\\u0001", TgBot.lolosJson("\u0001"));
        } finally {
            java.util.Locale.setDefault(semula);
        }
        String json = TgBot.menuPayload();
        assertTrue(json.startsWith("{\"commands\":["));
        assertTrue(json.endsWith("]}"));
    }

    @Test
    public void lolosJson_amankanUnicodeKhususDanSurrogate() {
        assertEquals("\\u2028", TgBot.lolosJson("\u2028"));
        assertEquals("\\u2029", TgBot.lolosJson("\u2029"));

        assertEquals("\\ud800", TgBot.lolosJson("\ud800"));
        assertEquals("\\udc00", TgBot.lolosJson("\udc00"));
        assertEquals("\ud83d\ude00", TgBot.lolosJson("\ud83d\ude00"));
    }

    @Test
    public void pisahkanPin_dukungMultiBaris() {
        assertArrayEquals(new String[]{"", "baris1\nbaris2"},
                TgBot.pisahkanPin("PIN:baris1\nbaris2"));
    }

    @Test
    public void pesanPinWajibHapus_crashlogIkutDihapus() {

        assertTrue(TgBot.pesanPinWajibHapus("/crashlog 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/log 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/status 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/ca 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/cabackup 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/stop 123456"));
        assertTrue(TgBot.pesanPinWajibHapus("/careset 123456"));
        assertFalse(TgBot.pesanPinWajibHapus("/help"));
        assertFalse(TgBot.pesanPinWajibHapus(null));
        assertFalse(TgBot.pesanPinWajibHapus(""));
        assertFalse(TgBot.perintahBerbahaya("/crashlog"));
    }

    @Test
    public void wajibHapusPesanPin_pinSalahIkutDihapus() {
        assertTrue(TgBot.wajibHapusPesanPin(false, false, true, false, false, "123457"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, true, false, true, "123456"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, true, true, false, "halo"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, false, false, false, "/stop 123457"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, false, "/stop"));
        // Audit 3332: perintah telanjang dari pengguna yang
        // sudah login TIDAK dihapus (dulu assertTrue - arah
        // lama dibalik di commit yang sama, aturan #17).
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/stop"));
        assertTrue(TgBot.WAKELOCK_POLL_RANTAI_MS == 90_000L);
        assertTrue(TgBot.teksCrashlogSiapKirim("").isEmpty());
        assertFalse(TgBot.teksCrashlogSiapKirim(
                "admin_token=rahasia123456").contains("rahasia123456"));
        assertTrue(TgBot.tokenSumberSama("123:abc", "123:abc"));
        assertFalse(TgBot.tokenSumberSama("123:abc", "999:xyz"));
        assertFalse(TgBot.tokenSumberSama("", ""));
        assertFalse(TgBot.tokenSumberSama(null, "123:abc"));
        assertFalse(TgBot.wajibHapusPesanPin(true, false, false, false, false, "halo"));
        assertTrue(TgBot.wajibHapusPesanPin(true, false, false, false, false, "123456"));
        // Audit 3671: PIN terpecah >8 digit sesudah prompt
        // kedaluwarsa ikut hapus (klaim balasan jadi benar);
        // tanpa konteks basi cap 8 generik tetap melindungi
        // nomor telepon berspasi.
        assertTrue(TgBot.wajibHapusPesanPin(true, false, false, false, false,
                "123 456 789"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, false,
                "123 456 789"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, false, "/status"));
        // Audit 2868: PIN telanjang tanpa pending pun dihapus.
        assertTrue(TgBot.wajibHapusPesanPin(false, false, false, false, false, "123456"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, false, "halo"));
    }

    @Test
    public void wajibHapusPesanPin_perintahTelanjangLoginTakDihapus() {
        // Audit 3332: perintah telanjang dari pengguna yang
        // sudah login TIDAK dihapus - hapus hanya bila pesan
        // benar-benar membawa PIN (tiga assertTrue di bawah
        // mengunci perintah ber-PIN tetap dihapus, tiga
        // terakhir mengunci predikatnya sendiri).
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/status"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/log"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/uptime"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/alive"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/versi"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/crashlog"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/ca"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/cabackup"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/start"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/stop"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/restart"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/backup"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/restore"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/update"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/webvault"));
        assertFalse(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/careset"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/status 123456"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/stop 123456"));
        assertTrue(TgBot.wajibHapusPesanPin(false, false, false, false, true, "/restore 123456 YA"));
        assertFalse(TgBot.pesanPinWajibHapus("/status"));
        assertFalse(TgBot.pesanPinWajibHapus("/stop"));
        assertTrue(TgBot.pesanPinWajibHapus("/status 123456"));
    }

    @Test
    public void wajibPinSaatPinMatiUntukChatAnggapGrup() {
        assertTrue(TgBot.wajibPinSaatPinMati(true, false));
        assertTrue(TgBot.wajibPinSaatPinMati(false, true));
        assertTrue(TgBot.wajibPinSaatPinMati(true, true));
        assertFalse(TgBot.wajibPinSaatPinMati(false, false));
    }

    @Test
    public void pinTebakan_grupHanyaKenaliTebakanSah() {

        assertEquals("123456", TgBot.pinTebakan("/stop 123456"));
        assertEquals("123456", TgBot.pinTebakan("/status 123456"));
        assertEquals("ab12", TgBot.pinTebakan("/stop PIN:ab12"));
        assertEquals("kunci saya", TgBot.pinTebakan("/stop PIN:\"kunci saya\""));
        assertNull(TgBot.pinTebakan("/stop"));
        assertNull(TgBot.pinTebakan("/stop 123"));
        assertNull(TgBot.pinTebakan("/help 123456"));
        assertNull(TgBot.pinTebakan("/update 1.32.0"));
        assertNull(TgBot.pinTebakan("/update terbaru"));
        assertNull(TgBot.pinTebakan(null));
        assertNull(TgBot.pinTebakan(""));
        assertNull(TgBot.pinTebakanArgumen(null));
        assertEquals("123456", TgBot.pinTebakanArgumen("123456"));
        assertNull(TgBot.pinTebakanArgumen("1.32.0"));
    }

    @Test
    public void parseUsernameBot_kupasUsernameGetMe() {
        assertEquals("MyBot", TgBot.parseUsernameBot(
                "{\"ok\":true,\"result\":{\"username\":\"MyBot\"}}"));
        assertEquals("MyBot", TgBot.parseUsernameBot(
                "{\"ok\":true,\"result\":{\"username\":\"@MyBot\"}}"));
        assertEquals("", TgBot.parseUsernameBot("{\"ok\":false}"));
        assertEquals("", TgBot.parseUsernameBot("{\"ok\":true}"));
        assertEquals("", TgBot.parseUsernameBot(""));
        assertEquals("", TgBot.parseUsernameBot(null));
        assertEquals("", TgBot.parseUsernameBot("bukan json"));
    }
    @Test
    public void isiPending_uraiCmdDanIdPrompt() {
        // Format baru waktu|cmd|idPrompt.
        org.junit.Assert.assertEquals("/backup",
                TgBot.cmdDariIsiPending("1700000000000|/backup|123"));
        org.junit.Assert.assertEquals(123,
                TgBot.idPromptDariIsiPending("1700000000000|/backup|123"));
        // Format lama waktu|cmd tetap terbaca utuh.
        org.junit.Assert.assertEquals("/backup",
                TgBot.cmdDariIsiPending("1700000000000|/backup"));
        org.junit.Assert.assertEquals(0,
                TgBot.idPromptDariIsiPending("1700000000000|/backup"));
        // idPrompt 0 tertulis eksplisit: cmd tetap terpotong benar.
        org.junit.Assert.assertEquals("/restart",
                TgBot.cmdDariIsiPending("1700000000000|/restart|0"));
        org.junit.Assert.assertEquals(0,
                TgBot.idPromptDariIsiPending("1700000000000|/restart|0"));
        org.junit.Assert.assertEquals("",
                TgBot.cmdDariIsiPending(null));
        org.junit.Assert.assertEquals(0,
                TgBot.idPromptDariIsiPending(null));
        org.junit.Assert.assertEquals(0,
                TgBot.idPromptDariIsiPending(""));
    }

    @Test
    public void namaBotPerluSegar_kosongAtauLewatSeminggu() {
        // Audit 2869.
        long kini = 100L * 24 * 3600 * 1000L;
        assertTrue(TgBot.namaBotPerluSegar("", 0, kini));
        assertTrue(TgBot.namaBotPerluSegar("botku", 0, kini));
        assertTrue(TgBot.namaBotPerluSegar("botku",
                kini - TgBot.SEGAR_NAMA_BOT_MS, kini));
        assertFalse(TgBot.namaBotPerluSegar("botku", kini - 1000, kini));
    }

    @Test
    public void bolehPeringatkanHapusLagi_sehariSekali() {
        // Audit 2878.
        long kini = 100L * 24 * 3600_000L;
        assertTrue(TgBot.bolehPeringatkanHapusLagi(0, kini));
        assertTrue(TgBot.bolehPeringatkanHapusLagi(
                kini - TgBot.JEDA_PERINGATAN_HAPUS_MS, kini));
        assertFalse(TgBot.bolehPeringatkanHapusLagi(kini - 1000, kini));
    }

    @Test
    public void rapikanSpasiManual() {
        assertEquals("a b c", TgBot.rapikanSpasi("a   b\t\nc"));
        assertEquals("", TgBot.rapikanSpasi(null));
        assertEquals("", TgBot.namaPerintahUntukBot("  /start@BotLain  ", "BotKu"));
        // Audit 2934: kasus positif sufiks bot SENDIRI -
        // jalur produksi perintah grup ber-@namabot; dulu
        // hanya kasus bot lain + tanpa sufiks yang diuji.
        assertEquals("start", TgBot.namaPerintahUntukBot("/start@BotKu", "BotKu"));
        assertEquals("start", TgBot.namaPerintahUntukBot("/start@botku", "BotKu"));
        assertEquals("backup", TgBot.namaPerintahUntukBot("  /backup@BotKu  ", "BotKu"));
        assertEquals("start", TgBot.namaPerintahUntukBot("  /start  ", "BotKu"));
    }

    @Test
    public void idBotDariToken_kenaliPemilikToken() {
        assertEquals("123456789", TgBot.idBotDariToken("123456789:AAF-abc_xyz"));
        assertEquals("123456789", TgBot.idBotDariToken("  123456789:AAF  "));

        assertEquals("", TgBot.idBotDariToken(null));
        assertEquals("", TgBot.idBotDariToken(""));
        assertEquals("", TgBot.idBotDariToken("tanpa-titik-dua"));
        assertEquals("", TgBot.idBotDariToken(":AAF"));
        assertEquals("", TgBot.idBotDariToken("abc:AAF"));
        assertEquals("", TgBot.idBotDariToken("123456789012345678901:AAF"));
    }

    @Test
    public void responsHapusSudahTidakAda_hanyaUntukPesanHilang() {
        // Audit 3073: hanya galat pesan-sudah-hilang yang
        // dianggap tercapai; galat lain tetap gagal.
        assertTrue(TgBot.responsHapusSudahTidakAda(
                "{\"ok\":false,\"error_code\":400,\"description\":"
                        + "\"Bad Request: message to delete not found\"}"));
        assertFalse(TgBot.responsHapusSudahTidakAda(
                "{\"ok\":false,\"error_code\":400,\"description\":"
                        + "\"Bad Request: message can't be deleted\"}"));
        assertFalse(TgBot.responsHapusSudahTidakAda(
                "{\"ok\":false,\"error_code\":400,\"description\":"
                        + "\"Bad Request: message is too old\"}"));
        assertFalse(TgBot.responsHapusSudahTidakAda(""));
        assertFalse(TgBot.responsHapusSudahTidakAda(null));
    }

    @Test
    public void responsOk_toleranSpasi() {
        assertTrue(TgBot.responsOk("{\"ok\":true,\"result\":{}}"));
        assertTrue(TgBot.responsOk("{\"ok\": true,\"result\":{}}"));
        assertTrue(TgBot.responsOk("{ \"ok\" : true }"));
        assertFalse(TgBot.responsOk("{\"ok\":false}"));
        assertFalse(TgBot.responsOk(null));
        assertFalse(TgBot.responsOk(""));
    }

    @Test
    public void kecilkanRentang_lowerAsciiJepitBatas() {
        assertEquals("start", TgBot.kecilkanRentang("/START x", 1, 6));
        assertEquals("", TgBot.kecilkanRentang("/START", 7, 3));
        assertEquals("", TgBot.kecilkanRentang(null, 0, 5));
        assertEquals("", TgBot.kecilkanRentang("ab", -9, 0));
        assertEquals("ab", TgBot.kecilkanRentang("AB", -9, 99));
    }

    @Test
    public void bolehCobaGetMe_throttleSatuJamPerToken() {
        assertTrue(TgBot.bolehCobaGetMe("tokA", "", 0, 1000));
        assertTrue(TgBot.bolehCobaGetMe("tokB", "tokA", 1000, 2000));
        assertFalse(TgBot.bolehCobaGetMe("tokA", "tokA", 1000, 2000));
        assertTrue(TgBot.bolehCobaGetMe("tokA", "tokA", 1000,
                1000 + TgBot.GETME_ULANG_MS));
        assertTrue(TgBot.bolehCobaGetMe("tokA", "tokA", 5000, 1000));
        assertFalse(TgBot.bolehCobaGetMe("", "tokA", 0, 1000));
        assertFalse(TgBot.bolehCobaGetMe(null, "tokA", 0, 1000));
    }

    @Test
    public void stempelGetMeBaruAudit3394() {
        // Audit 3394: stempel hanya maju bila antre diterima; bila
        // pool menolak, stempel lama dipertahankan dan tick berikut
        // boleh mencoba lagi. Diuji ujung-ke-ujung lewat
        // bolehCobaGetMe - penolakan pool sungguhan tak bisa
        // direproduksi di JVM (BG_RINGAN tak pernah penuh di tes).
        // Audit 3394: ditolak + belum pernah coba -> coba ulang diizinkan.
        assertTrue(TgBot.bolehCobaGetMe("tokA",
                TgBot.tokenStempelGetMeBaru(false, "tokA", ""),
                TgBot.atStempelGetMeBaru(false, 2000L, 0L), 2000L));
        // Audit 3394: ditolak + coba lama >1 jam lalu -> coba ulang diizinkan.
        assertTrue(TgBot.bolehCobaGetMe("tokA",
                TgBot.tokenStempelGetMeBaru(false, "tokA", "tokA"),
                TgBot.atStempelGetMeBaru(false, 1000L + TgBot.GETME_ULANG_MS,
                        1000L), 1000L + TgBot.GETME_ULANG_MS));
        // Audit 3394: diterima -> stempel maju -> coba ulang ditolak <1 jam.
        assertFalse(TgBot.bolehCobaGetMe("tokA",
                TgBot.tokenStempelGetMeBaru(true, "tokA", ""),
                TgBot.atStempelGetMeBaru(true, 2000L, 0L), 2000L));
        // Audit 3394: diterima lalu token baru datang -> coba diizinkan.
        assertTrue(TgBot.bolehCobaGetMe("tokB",
                TgBot.tokenStempelGetMeBaru(true, "tokA", "tokA"),
                TgBot.atStempelGetMeBaru(true, 2000L, 1000L), 3000L));
    }

    @Test
    public void ringkasGalatTelegram_kodeDanDeskripsi() {
        assertEquals("HTTP 401: Unauthorized",
                TgBot.ringkasGalatTelegram(
                        "{\"ok\":false,\"error_code\":401,\"description\":\"Unauthorized\"}",
                        401));
        assertEquals("HTTP 409: Conflict: terminated by other getUpdates request",
                TgBot.ringkasGalatTelegram(
                        "{\"ok\": false, \"error_code\": 409, "
                                + "\"description\": \"Conflict: terminated by other getUpdates request\"}",
                        409));

        assertEquals("HTTP 500", TgBot.ringkasGalatTelegram(null, 500));
        assertEquals("HTTP 502", TgBot.ringkasGalatTelegram("<html>bad gateway</html>", 502));
        assertEquals("tanpa keterangan", TgBot.ringkasGalatTelegram(null, 0));

        StringBuilder isiPanjang = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            isiPanjang.append('x');
        }
        String body = "{\"error_code\":429,\"description\":\"" + isiPanjang + "\"}";
        assertEquals("HTTP 429: " + isiPanjang.substring(0, 160),
                TgBot.ringkasGalatTelegram(body, 429));
    }

    @Test
    public void ringkasGalatTelegram_deskripsiBerkutipTakTerpotong() {
        // Audit 3142: pemindai dulu berhenti di \" pertama -
        // deskripsi berisi kutip terpotong di tengah.
        assertEquals("HTTP 400: Bad Request: \\\"chat_id\\\" tidak ditemukan",
                TgBot.ringkasGalatTelegram(
                        "{\"error_code\":400,\"description\":\"Bad Request: "
                                + "\\\"chat_id\\\" tidak ditemukan\"}",
                        400));
        assertEquals("HTTP 400: pesan \\\"",
                TgBot.ringkasGalatTelegram(
                        "{\"error_code\":400,\"description\":\"pesan "
                                + "\\\"\"}",
                        400));
    }

    @Test
    public void wallBolehMaju_tolakJam1970DanLompatanRaksasa() {
        long sane = 1_700_000_000_000L;
        assertTrue(TgBot.wallBolehMaju(0, sane));
        assertTrue(TgBot.wallBolehMaju(sane, sane + 3_600_000L));
        assertTrue(TgBot.wallBolehMaju(sane,
                sane + TgBot.BATAS_LOMPATAN_JAM_MS));
        assertFalse(TgBot.wallBolehMaju(sane,
                sane + TgBot.BATAS_LOMPATAN_JAM_MS + 1));
        assertFalse(TgBot.wallBolehMaju(sane, sane));
        assertFalse(TgBot.wallBolehMaju(sane, sane - 1_000L));
        assertFalse(TgBot.wallBolehMaju(0, 5_000L));
    }

    @Test
    public void barisKesehatanStatus_hanyaSaatConfigSaja() {
        // Audit 3001: baris kesehatan /status hanya
        // muncul selama mode config-saja aktif.
        assertEquals("", TgBot.barisKesehatanStatus(0));
        assertEquals("", TgBot.barisKesehatanStatus(-1));
        assertTrue(TgBot.barisKesehatanStatus(2).contains("DB mungkin rusak"));
        assertTrue(TgBot.barisKesehatanStatus(2).contains("2x beruntun"));
    }

    @Test
    public void wallBolehCatat_naikKembaliKePenandaTersimpan() {
        // Audit 2970: boot tertinggal (jangkar 2020) +
        // penanda tersimpan 2026 -> sesudah NTP, naik
        // kembali ke 2026 wajib boleh; melampaui penanda
        // tetap tunduk batas lompatan biasa.
        long t2020 = 1577836800000L;
        long t2026 = 1767225600000L;
        long t2030 = 1893456000000L;
        assertTrue(TgBot.wallBolehCatat(t2020, t2026, t2026));
        assertTrue(TgBot.wallBolehCatat(t2020, t2026, t2020 + 1000));
        assertFalse(TgBot.wallBolehCatat(t2020, t2026, t2030));
        assertFalse(TgBot.wallBolehCatat(t2020, 0, t2026));
        assertFalse(TgBot.wallBolehCatat(0, t2026, 1000));
    }

    @Test
    public void wakelockTugasBeratCukupUntukUnduhanLambat() {

        long menit = TgBot.WAKELOCK_TUGAS_BERAT_MS / 60_000L;
        assertTrue("wakelock tugas berat minimal 15 menit, kini " + menit,
                menit >= 15);
        long mbDetik = 35L * 1024L * 1024L / (30L * 1024L);
        assertTrue("harus menutup 35 MB @30 KB/s (" + mbDetik + " dtk)",
                TgBot.WAKELOCK_TUGAS_BERAT_MS / 1000L > mbDetik);
    }

    @Test
    public void pesanAliveRinciMembedakanSumberSehat() {
        // Audit 2992: alive 200 = sehat penuh; config-saja
        // disebut apa adanya; tak sehat membawa rincian.
        assertEquals("Server sehat (HTTPS 200 /alive).",
                TgBot.pesanAliveRinci(new ServerService.HasilPing(
                        true, 200, -2, "alive 200")));
        String configSaja = TgBot.pesanAliveRinci(
                new ServerService.HasilPing(
                        true, 503, 200, "config 200 (alive 503)"));
        assertTrue(configSaja.contains("/api/config"));
        assertTrue(configSaja.contains("503"));
        assertTrue(TgBot.pesanAliveRinci(new ServerService.HasilPing(
                false, -1, -1, "port tertutup"))
                .contains("port tertutup"));
        assertEquals("Server TIDAK merespon /alive!",
                TgBot.pesanAliveRinci(null));
    }

    @Test
    public void kunciMasihDijagaBerhentiSaatSelesaiAtauLewatBatas() {
        assertTrue(TgBot.kunciMasihDijaga(1_000L, 2_000L, false));
        assertFalse(TgBot.kunciMasihDijaga(1_000L, 2_000L, true));
        long lewat = 1_000L + TgBot.BATAS_JAGA_KUNCI_MS;
        assertFalse(TgBot.kunciMasihDijaga(1_000L, lewat, false));
        assertTrue(TgBot.kunciMasihDijaga(1_000L, lewat - 1L, false));
        org.junit.Assert.assertEquals(6L * 3600L * 1000L, TgBot.BATAS_JAGA_KUNCI_MS);
    }

    @Test
    public void offsetPerluReset_hanyaSaatIdentitasBotTerbuktiBerubah() {
        // Audit 779: bot berganti → offset warisan wajib dibuang.
        assertTrue(TgBot.offsetPerluReset("111", "222"));
        // Bot sama (termasuk token baru bot yang sama) → offset dipertahankan.
        assertFalse(TgBot.offsetPerluReset("111", "111"));
        // Catatan pertama / token liar: tak pernah memicu reset.
        assertFalse(TgBot.offsetPerluReset("", "222"));
        assertFalse(TgBot.offsetPerluReset("111", ""));
        assertFalse(TgBot.offsetPerluReset("", ""));
        assertFalse(TgBot.offsetPerluReset(null, "222"));
        assertFalse(TgBot.offsetPerluReset("111", null));
    }

    @Test
    public void segarWajibPrompt_mengikutiGerbangGrupJalurTeks() {
        assertTrue(TgBot.segarWajibPrompt(false, true, true, false));
        assertTrue(TgBot.segarWajibPrompt(true, false, true, false));
        assertFalse(TgBot.segarWajibPrompt(false, true, true, true));
        assertFalse(TgBot.segarWajibPrompt(false, true, false, false));
        assertFalse(TgBot.segarWajibPrompt(false, false, true, false));
        assertFalse(TgBot.segarWajibPrompt(true, false, false, false));
    }

    @Test
    public void alasanTolakSegarGrupAudit3393() {
        // Audit 3393: Segarkan di grup tak boleh diam - alasannya
        // dikembalikan sebagai teks; privat dan perintah yang tak
        // bisa disegarkan lanjut seperti biasa ("").
        assertEquals("Tombol Segarkan hanya bisa dari chat pribadi bot."
                        + " Segarkan bisa meminta PIN, dan PIN yang diketik"
                        + " di grup terbaca anggota lain.",
                TgBot.alasanTolakSegarGrup(true, true));
        assertEquals("", TgBot.alasanTolakSegarGrup(true, false));
        assertEquals("", TgBot.alasanTolakSegarGrup(false, true));
        assertEquals("", TgBot.alasanTolakSegarGrup(false, false));
    }

    @Test
    public void capPeringatanKedaluwarsa_tigaPuluhHari() {
        long kini = 100L * 24 * 3600_000L;
        assertTrue(TgBot.capPeringatanKedaluwarsa(0, kini));
        assertTrue(TgBot.capPeringatanKedaluwarsa(-1, kini));
        assertTrue(TgBot.capPeringatanKedaluwarsa(
                kini - TgBot.MASA_CAP_PERINGATAN_ASING_MS - 1, kini));
        assertFalse(TgBot.capPeringatanKedaluwarsa(
                kini - TgBot.MASA_CAP_PERINGATAN_ASING_MS, kini));
        assertFalse(TgBot.capPeringatanKedaluwarsa(kini, kini));
    }

    @Test
    public void kunciPeringatanDiLuarBatas_buangTertua() {
        java.util.Map<String, Long> cap = new java.util.HashMap<>();
        cap.put("a", 300L);
        cap.put("b", 100L);
        cap.put("c", 200L);
        assertTrue(TgBot.kunciPeringatanDiLuarBatas(cap, 3).isEmpty());
        assertTrue(TgBot.kunciPeringatanDiLuarBatas(null, 3).isEmpty());
        java.util.List<String> buang =
                TgBot.kunciPeringatanDiLuarBatas(cap, 2);
        assertEquals(1, buang.size());
        assertEquals("b", buang.get(0));
    }

    @Test
    public void bolehPeringatkanPinAsing_sekaliPerJamPerChat() {
        assertTrue(TgBot.bolehPeringatkanPinAsing(0, 1_000_000L));
        assertTrue(TgBot.bolehPeringatkanPinAsing(-5, 1_000_000L));
        assertFalse(TgBot.bolehPeringatkanPinAsing(1_000_000L, 1_000_000L + 3599_000L));
        assertTrue(TgBot.bolehPeringatkanPinAsing(1_000_000L, 1_000_000L + 3600_000L));
        // Audit 2981: stempel masa depan kini membolehkan.
        assertTrue(TgBot.bolehPeringatkanPinAsing(2_000_000L, 1_000_000L));
    }

    @Test
    public void entriHapusTertunda_bulakBalikDanTolakRusak() {
        String e = TgBot.entriHapusTertunda(-100123L, 456, true);
        assertEquals("-100123:456:a", e);
        long[] u = TgBot.uraiEntriHapusTertunda(e);
        assertEquals(-100123L, u[0]);
        assertEquals(456L, u[1]);
        assertEquals(1L, u[2]);
        long[] s = TgBot.uraiEntriHapusTertunda(
                TgBot.entriHapusTertunda(789, 12, false));
        assertEquals(789L, s[0]);
        assertEquals(12L, s[1]);
        assertEquals(0L, s[2]);
        assertEquals(0L, s[3]);
        assertEquals(null, TgBot.uraiEntriHapusTertunda(null));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("rusak"));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("1:2:x"));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("1:2"));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("a:b:s"));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("1:2:s:-5"));
        assertEquals(null, TgBot.uraiEntriHapusTertunda("1:2:s:abc"));
    }

    @Test
    public void entriHapusTertundaPenuh_capWaktuDanKedaluwarsa() {
        String e = TgBot.entriHapusTertundaPenuh(
                -100123L, 456, true, 1_700_000_000_000L,
                123_000L);
        // Audit 3597: bidang keenam = id bot pembuat entri;
        // bentuk tanpa id bot eksplisit terbaca 0 (warisan).
        assertEquals("-100123:456:a:1700000000000:123000:0", e);
        long[] u = TgBot.uraiEntriHapusTertunda(e);
        assertEquals(1_700_000_000_000L, u[3]);
        assertEquals(123_000L, u[4]);
        assertEquals(0L, u[5]);
        long kini = 1_700_000_000_000L
                + TgBot.BATAS_UMUR_HAPUS_TERTUNDA_MS;
        assertFalse(TgBot.hapusTertundaKedaluwarsa(
                1_700_000_000_000L, 0, kini, 0));
        assertTrue(TgBot.hapusTertundaKedaluwarsa(
                1_700_000_000_000L, 0, kini + 1, 0));
        assertFalse(TgBot.hapusTertundaKedaluwarsa(
                0, 0, kini + 1, 0));
    }

    @Test
    public void hapusTertundaKedaluwarsa_elapsedKebalLompatanJam() {
        long capWall = 1_700_000_000_000L;
        long capElapsed = 60_000L;
        long lompatMaju = capWall + 100L * 24 * 3600_000L;
        assertFalse(TgBot.hapusTertundaKedaluwarsa(
                capWall, capElapsed, lompatMaju,
                capElapsed + 3600_000L));
        assertTrue(TgBot.hapusTertundaKedaluwarsa(
                capWall, capElapsed, lompatMaju,
                capElapsed
                        + TgBot.BATAS_UMUR_HAPUS_TERTUNDA_MS
                        + 1));
        assertTrue(TgBot.hapusTertundaKedaluwarsa(
                capWall, capElapsed,
                capWall + TgBot.BATAS_UMUR_HAPUS_TERTUNDA_MS
                        + 1,
                30_000L));
        long[] warisan = TgBot.uraiEntriHapusTertunda(
                "-100123:456:a:1700000000000");
        assertEquals(0L, warisan[4]);
        assertEquals(null, TgBot.uraiEntriHapusTertunda(
                "1:2:s:1700000000000:-5"));
    }

    @Test
    public void samaIdentitasHapus_cocokDanBeda() {
        long[] u = TgBot.uraiEntriHapusTertunda(
                "-100123:456:a:1700000000000");
        assertTrue(TgBot.samaIdentitasHapus(u, -100123L, 456, true, 0L));
        assertFalse(TgBot.samaIdentitasHapus(u, -100123L, 456, false, 0L));
        assertFalse(TgBot.samaIdentitasHapus(u, -100123L, 457, true, 0L));
        assertFalse(TgBot.samaIdentitasHapus(u, -100124L, 456, true, 0L));
        assertFalse(TgBot.samaIdentitasHapus(null, -100123L, 456, true, 0L));
        // Audit 3674: bot berbeda bukan identitas sama;
        // id 0 warisan tetap wildcard.
        long[] berBot = TgBot.uraiEntriHapusTertunda(
                "-100123:456:a:1700000000000:1000:111");
        assertTrue(TgBot.samaIdentitasHapus(
                berBot, -100123L, 456, true, 111L));
        assertFalse(TgBot.samaIdentitasHapus(
                berBot, -100123L, 456, true, 222L));
        assertTrue(TgBot.samaIdentitasHapus(
                berBot, -100123L, 456, true, 0L));
        java.util.Set<String> lamaBot = new java.util.HashSet<>(
                java.util.Collections.singleton(
                        TgBot.entriHapusTertundaPenuh(
                                111L, 22, false, 1L, 1L, 111L)));
        assertNull(TgBot.tambahEntriHapus(
                lamaBot, 111L, 22, false, 2000L, 900L,
                new java.util.HashSet<>(),
                new java.util.HashSet<>(), new int[1], 111L));
        assertNotNull(TgBot.tambahEntriHapus(
                lamaBot, 111L, 22, false, 2000L, 900L,
                new java.util.HashSet<>(),
                new java.util.HashSet<>(), new int[1], 222L));
        assertTrue(TgBot.mulaiHapusTertunda(777002, 42, false, 111L));
        try {
            assertTrue(TgBot.mulaiHapusTertunda(777002, 42, false, 222L));
            TgBot.selesaiHapusTertunda(777002, 42, false, 222L);
        } finally {
            TgBot.selesaiHapusTertunda(777002, 42, false, 111L);
        }
    }

    @Test
    public void entriHapusMasihAda_cocokBedaDanKosong() {
        java.util.Set<String> h =
                new java.util.HashSet<>();
        h.add("-100123:456:a:1700000000000");
        h.add("789:12:s");
        assertTrue(TgBot.entriHapusMasihAda(
                h, -100123L, 456, true, 0L));
        assertTrue(TgBot.entriHapusMasihAda(
                h, 789L, 12, false, 0L));
        assertFalse(TgBot.entriHapusMasihAda(
                h, -100123L, 456, false, 0L));
        assertFalse(TgBot.entriHapusMasihAda(
                h, -100123L, 457, true, 0L));
        assertFalse(TgBot.entriHapusMasihAda(
                h, 790L, 12, false, 0L));
        assertFalse(TgBot.entriHapusMasihAda(
                new java.util.HashSet<>(), 789L, 12, false, 0L));
        assertFalse(TgBot.entriHapusMasihAda(
                null, 789L, 12, false, 0L));
    }

    @Test
    public void pangkasHapusTertunda_buangTerlamaDulu() {
        java.util.Set<String> h =
                new java.util.HashSet<>();
        h.add("1:11:s:3000");
        h.add("1:12:s:1000");
        h.add("1:13:s:2000");
        h.add("1:14:s");
        h.add("rusak");
        java.util.List<String> buang =
                TgBot.pangkasHapusTertunda(h, 3);
        assertEquals(2, buang.size());
        assertTrue(buang.contains("rusak"));
        assertTrue(buang.contains("1:14:s"));
        assertTrue(TgBot.pangkasHapusTertunda(h, 5).isEmpty());
        assertTrue(TgBot.pangkasHapusTertunda(h, 9).isEmpty());
        assertTrue(TgBot.pangkasHapusTertunda(null, 3).isEmpty());
        java.util.List<String> buang2 =
                TgBot.pangkasHapusTertunda(h, 4);
        assertEquals(1, buang2.size());
        assertTrue(buang2.contains("rusak"));
    }

    @Test
    public void pangkasHapusTertunda_asingDuluBaruMilikSendiri() {
        java.util.Set<String> h =
                new java.util.HashSet<>();
        h.add("1:11:s:1000");
        h.add("1:12:s:3000");
        h.add("2:21:a:2000");
        h.add("2:22:a:500");
        java.util.List<String> buang =
                TgBot.pangkasHapusTertunda(h, 2);
        assertEquals(2, buang.size());
        assertTrue(buang.contains("2:22:a:500"));
        assertTrue(buang.contains("2:21:a:2000"));
        assertFalse(buang.contains("1:11:s:1000"));
    }

    @Test
    public void mulaiSelesaiHapusTertunda_satuPemilik() {
        assertTrue(TgBot.mulaiHapusTertunda(777001, 42, false, 0L));
        try {
            assertFalse(TgBot.mulaiHapusTertunda(777001, 42, false, 0L));
            assertTrue(TgBot.mulaiHapusTertunda(777001, 43, false, 0L));
            assertTrue(TgBot.mulaiHapusTertunda(777001, 42, true, 0L));
            TgBot.selesaiHapusTertunda(777001, 43, false, 0L);
            TgBot.selesaiHapusTertunda(777001, 42, true, 0L);
        } finally {
            TgBot.selesaiHapusTertunda(777001, 42, false, 0L);
        }
        assertTrue(TgBot.mulaiHapusTertunda(777001, 42, false, 0L));
        TgBot.selesaiHapusTertunda(777001, 42, false, 0L);
    }

    @Test
    public void selesaikanHapusTertundaUntuk_ctxNullAman() {
        TgBot.selesaikanHapusTertundaUntuk(null, 1, 2, false, 0L);
    }

    @Test
    public void catatHapusTertunda_ctxNullAman() {
        TgBot.catatHapusTertunda(null, 1, 2, false);
        TgBot.selesaikanHapusTertunda(null, "1:2:s");
        TgBot.cobaHapusTertunda(null);
    }

    @Test
    public void peringatkanPinChatAsing_ctxNullAman() {
        TgBot.peringatkanPinChatAsing(null, 123456);
        TgBot.peringatkanPinChatAsing(null, 0);
    }

    @Test
    public void kunciSesiLogin_perChat() {
        assertEquals("tg_login_123456", TgBot.kunciSesiLogin(123456));
        assertEquals("tg_login_0", TgBot.kunciSesiLogin(0));
    }

    @Test
    public void bolehSimpanLoginDariPinAudit3485() {
        // Audit 3485: PIN terbukti di chat pribadi menyimpan
        // sesi login seperti /login; PIN salah, grup, dan
        // hash kosong tak pernah menyimpan sesi.
        assertTrue(TgBot.bolehSimpanLoginDariPin(true, 123456, "hashA"));
        assertFalse(TgBot.bolehSimpanLoginDariPin(false, 123456, "hashA"));
        assertFalse(TgBot.bolehSimpanLoginDariPin(true, -100123, "hashA"));
        assertFalse(TgBot.bolehSimpanLoginDariPin(true, 0, "hashA"));
        assertFalse(TgBot.bolehSimpanLoginDariPin(true, 123456, ""));
        assertFalse(TgBot.bolehSimpanLoginDariPin(true, 123456, null));
        // Audit 3589: PIN teks sekali-pakai (dariPending
        // false) tak pernah membuat sesi 7 hari.
        assertTrue(TgBot.bolehSimpanLoginDariPin(true, 123456, "hashA", true));
        assertFalse(TgBot.bolehSimpanLoginDariPin(true, 123456, "hashA", false));
    }

    @Test
    public void entriHapusTerikatBotAudit3597() {
        String e = TgBot.entriHapusTertundaPenuh(
                111L, 22, true, 1000L, 500L, 777L);
        long[] u = TgBot.uraiEntriHapusTertunda(e);
        assertEquals(777L, u[5]);
        assertTrue(TgBot.entriHapusMilikBotLain(777L, 888L));
        assertFalse(TgBot.entriHapusMilikBotLain(777L, 777L));
        assertFalse(TgBot.entriHapusMilikBotLain(0L, 888L));
        assertFalse(TgBot.entriHapusMilikBotLain(777L, 0L));
    }

    @Test
    public void tokenPollMasihSamaAudit3596() {
        assertTrue(TgBot.tokenPollMasihSama("tokA", "tokA"));
        assertFalse(TgBot.tokenPollMasihSama("tokA", "tokB"));
        assertFalse(TgBot.tokenPollMasihSama("tokA", ""));
        assertFalse(TgBot.tokenPollMasihSama("", ""));
        assertFalse(TgBot.tokenPollMasihSama(null, "tokA"));
    }

    @Test
    public void balasanKedaluwarsaAudit3595() {
        assertTrue(TgBot.balasanKedaluwarsaPerlu(true, true, false));
        assertTrue(TgBot.balasanKedaluwarsaPerlu(true, false, true));
        assertFalse(TgBot.balasanKedaluwarsaPerlu(true, false, false));
        assertFalse(TgBot.balasanKedaluwarsaPerlu(false, true, true));
        assertTrue(TgBot.teksSesiKedaluwarsa(true)
                .contains("dihapus dari riwayat"));
        assertTrue(TgBot.teksSesiKedaluwarsa(false)
                .contains("hapus manual"));
    }

    @Test
    public void updateMemicuRantaiPollAudit3594() {
        assertTrue(TgBot.updateMemicuRantaiPoll("message", true));
        assertTrue(TgBot.updateMemicuRantaiPoll("callback_query", true));
        assertFalse(TgBot.updateMemicuRantaiPoll("message", false));
        assertFalse(TgBot.updateMemicuRantaiPoll("edited_message", true));
        assertFalse(TgBot.updateMemicuRantaiPoll("channel_post", true));
        assertFalse(TgBot.updateMemicuRantaiPoll(null, true));
    }

    @Test
    public void catatHapusPerluCommitLangsungAudit3593() {
        assertTrue(TgBot.catatHapusPerluCommitLangsung(false));
        assertFalse(TgBot.catatHapusPerluCommitLangsung(true));
    }

    @Test
    public void peringatanEraBotLamaAudit3739() {
        // Audit 3739: hanya chat resmi yang diperingatkan
        // bot baru; chat asing tetap senyap (Audit 3597).
        assertTrue(TgBot.peringatanEraBotLamaKeChatResmi(false));
        assertFalse(TgBot.peringatanEraBotLamaKeChatResmi(true));
        // Audit 3739: sekali per jam, jam mundur boleh.
        assertTrue(TgBot.bolehPeringatkanEraBotLama(0, 1000));
        assertFalse(TgBot.bolehPeringatkanEraBotLama(
                1000, 1000 + 3599_000L));
        assertTrue(TgBot.bolehPeringatkanEraBotLama(
                1000, 1000 + 3600_000L));
        assertTrue(TgBot.bolehPeringatkanEraBotLama(5000, 1000));
    }

    @Test
    public void mulaiUtasCadanganGagalLepasKlaimAudit3740()
            throws Exception {
        // Audit 3740: start() gagal sesudah klaim melepas
        // bendera cadangan; start sukses mempertahankannya
        // sampai runnable selesai.
        java.util.concurrent.atomic.AtomicBoolean k =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread sudahJalan = new Thread(() -> { });
        sudahJalan.start();
        sudahJalan.join();
        assertFalse(TgBot.mulaiUtasJawabCadangan(sudahJalan, k));
        assertFalse(k.get());
        java.util.concurrent.CountDownLatch tahan =
                new java.util.concurrent.CountDownLatch(1);
        Thread segar = new Thread(() -> {
            try {
                tahan.await();
            } catch (InterruptedException ignored) {
            }
        });
        k.set(true);
        assertTrue(TgBot.mulaiUtasJawabCadangan(segar, k));
        assertTrue(k.get());
        tahan.countDown();
        segar.join();
    }

    @Test
    public void klaimJawabCallbackCadanganAudit3592() {
        java.util.concurrent.atomic.AtomicBoolean k =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        assertTrue(TgBot.klaimJawabCallbackCadangan(k));
        assertFalse(TgBot.klaimJawabCallbackCadangan(k));
        assertFalse(TgBot.klaimJawabCallbackCadangan(null));
    }

    @Test
    public void rantaiPollBasiAudit3741() {
        // Audit 3741: antre lewat satu interval poll = basi;
        // tepat di batas dan jam mundur bukan basi.
        assertFalse(TgBot.rantaiPollBasi(1000, 1000));
        assertFalse(TgBot.rantaiPollBasi(1000, 1000 + 60_000L));
        assertTrue(TgBot.rantaiPollBasi(1000, 1000 + 60_001L));
        assertFalse(TgBot.rantaiPollBasi(5000, 1000));
    }

    @Test
    public void wakelockPollCukupAudit3591() {
        assertTrue(TgBot.wakelockPollCukup(
                TgBot.WAKELOCK_POLL_RANTAI_MS, 65_000L));
        assertFalse(TgBot.wakelockPollCukup(60_000L, 65_000L));
    }

    @Test
    public void hapusTertundaTetapDicobaAudit3590() {
        assertTrue(TgBot.hapusTertundaTetapDicoba("tok", "", true));
        assertTrue(TgBot.hapusTertundaTetapDicoba("tok", null, true));
        assertFalse(TgBot.hapusTertundaTetapDicoba("", "", true));
        assertFalse(TgBot.hapusTertundaTetapDicoba("tok", "", false));
        assertFalse(TgBot.hapusTertundaTetapDicoba("tok", "123", true));
    }

    @Test
    public void simpanLoginBilaHashTetap_ctxNullAman() {
        TgBot.simpanLoginBilaHashTetap(null, 123, "hash");
        TgBot.simpanLoginBilaHashTetap(null, 123, "");
        TgBot.simpanLoginBilaHashTetap(null, -1, "hash");
    }

    @Test
    public void sesiLoginSegar_tujuhHariDanHashSama() {
        long kini = 1_700_000_000_000L;
        String nilai = TgBot.nilaiSesiLogin("hashA", kini);
        assertTrue(TgBot.sesiLoginSegar(nilai, "hashA", kini + 1000));
        assertTrue(TgBot.sesiLoginSegar(nilai, "hashA",
                kini + TgBot.LOGIN_TTL_MS));
        assertFalse(TgBot.sesiLoginSegar(nilai, "hashA",
                kini + TgBot.LOGIN_TTL_MS + 1));
        assertFalse(TgBot.sesiLoginSegar(nilai, "hashB", kini + 1000));
        assertFalse(TgBot.sesiLoginSegar("hashA", "hashA", kini + 1000));
        assertFalse(TgBot.sesiLoginSegar(nilai, "hashA", kini - 1000));
        assertFalse(TgBot.sesiLoginSegar(null, "hashA", kini));
        assertTrue("hashA".equals(TgBot.hashDariNilaiSesi(nilai)));
        assertTrue("hashA".equals(TgBot.hashDariNilaiSesi("hashA")));
        assertTrue("".equals(TgBot.hashDariNilaiSesi(null)));
    }

    @Test
    public void loginBerlaku_hanyaChatDanHashYangSama() {
        assertTrue(TgBot.loginBerlaku(123L, 123L, "hashA", "hashA", true));
        assertFalse(TgBot.loginBerlaku(123L, 456L, "hashA", "hashA", true));
        assertFalse(TgBot.loginBerlaku(123L, 123L, "hashA", "hashB", true));
        assertFalse(TgBot.loginBerlaku(123L, 123L, "", "hashA", true));
        assertFalse(TgBot.loginBerlaku(123L, 123L, null, "hashA", true));
        assertFalse(TgBot.loginBerlaku(123L, 123L, "hashA", null, true));
        assertFalse(TgBot.loginBerlaku(123L, 123L, "hashA", "hashA", false));
        assertFalse(TgBot.loginBerlaku(-99L, -99L, "hashA", "hashA", true));
        assertFalse(TgBot.loginBerlaku(0L, 0L, "hashA", "hashA", true));
    }

    @Test
    public void penekanDiizinkan_grupHanyaPemilik() {
        assertTrue(TgBot.penekanDiizinkan(false, false));
        assertTrue(TgBot.penekanDiizinkan(false, true));
        assertTrue(TgBot.penekanDiizinkan(true, true));
        assertFalse(TgBot.penekanDiizinkan(true, false));
    }

    @Test
    public void perintahKomitDini_termasukLoginLogout() {
        assertTrue(TgBot.perintahKomitDini("/login 123456"));
        assertTrue(TgBot.perintahKomitDini("/logout"));
        assertTrue(TgBot.perintahKomitDini("/stop 123456"));
        assertTrue(TgBot.perintahKomitDini("/backup"));
        assertTrue(TgBot.perintahKomitDini("/restore YA PIN:123456"));
        assertTrue(TgBot.perintahKomitDini("/careset"));
        assertTrue(TgBot.perintahKomitDini("/update"));
        assertTrue(TgBot.perintahKomitDini("/webvault"));
        assertFalse(TgBot.perintahKomitDini("/help"));
        assertFalse(TgBot.perintahKomitDini("halo biasa"));
        assertFalse(TgBot.perintahKomitDini(null));
    }

    @Test
    public void pinTebakan_loginIkutTerdeteksi() {
        assertEquals("123456", TgBot.pinTebakan("/login 123456"));
        assertEquals("123456", TgBot.pinTebakan("/login@BotSaya 123456"));
        assertNull(TgBot.pinTebakan("/login"));
        assertNull(TgBot.pinTebakan("/login halo"));
        assertFalse(TgBot.perintahPerluPin("/login"));
        assertFalse(TgBot.perintahPerluPin("/logout"));
    }

    @Test
    public void loginKonteksNullAman() {
        assertFalse(TgBot.sudahLogin(null, 123L));
        assertFalse(TgBot.sudahLogin(null, -1L));
        TgBot.simpanLogin(null, 123L, "hashA");
        TgBot.simpanLogin(null, -1L, "hashA");
        TgBot.hapusLogin(null, 123L);
    }

    @Test
    public void keyboardMenu_utamaMemuatAksiCepat() {
        String json = TgBot.keyboardMenu(TgBot.MENU_UTAMA);
        assertTrue(json.contains("\"/status\""));
        assertTrue(json.contains("\"/backup\""));
        assertTrue(json.contains("\"/restart\""));
        assertTrue(json.contains("\"/start\"") || json.contains("\"/stop\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_KONTROL).contains("\"/logout\""));
        assertTrue(TgBot.keyboardMenu(TgBot.MENU_INFO).contains("\"/help\""));
    }

    @Test
    public void pesanBisnis3373_pilihBusinessDanSuntingan() {
        assertNull(TgBot.pesanBisnis(null));
        assertNull(TgBot.pesanBisnis(jsonDariTeks("{}")));
        assertNull(TgBot.pesanBisnis(jsonDariTeks(
                "{\"message\":{\"text\":\"123456\"}}")));
        JSONObject baru = TgBot.pesanBisnis(jsonDariTeks(
                "{\"business_message\":{\"message_id\":7,"
                        + "\"text\":\"123456\","
                        + "\"business_connection_id\":\"abc\"}}"));
        assertNotNull(baru);
        assertEquals(7, baru.optInt("message_id", 0));
        assertEquals("123456", baru.optString("text", ""));
        JSONObject sunting = TgBot.pesanBisnis(jsonDariTeks(
                "{\"edited_business_message\":{\"message_id\":8,"
                        + "\"text\":\"123456\"}}"));
        assertNotNull(sunting);
        assertEquals(8, sunting.optInt("message_id", 0));
        JSONObject keduanya = TgBot.pesanBisnis(jsonDariTeks(
                "{\"business_message\":{\"message_id\":7},"
                        + "\"edited_business_message\":"
                        + "{\"message_id\":8}}"));
        assertEquals(7, keduanya.optInt("message_id", 0));
        assertTrue(TgBot.pesanPerluHapus(baru.optString("text", ""),
                baru.optString("caption", ""),
                TgBot.namaBerkasDokumen(baru),
                TgBot.teksPoll(baru)));
        assertTrue(TgBot.pesanPerluHapus(sunting.optString("text", ""),
                sunting.optString("caption", ""),
                TgBot.namaBerkasDokumen(sunting),
                TgBot.teksPoll(sunting)));
    }

    @Test
    public void segarkan_hanyaLaporanBacaSaja() {
        assertTrue(TgBot.perintahBisaSegarkan("/status"));
        assertTrue(TgBot.perintahBisaSegarkan("/uptime"));
        assertTrue(TgBot.perintahBisaSegarkan("/alive"));
        assertTrue(TgBot.perintahBisaSegarkan("/versi"));
        assertFalse(TgBot.perintahBisaSegarkan("/log"));
        assertFalse(TgBot.perintahBisaSegarkan("/stop"));
        assertFalse(TgBot.perintahBisaSegarkan("segar:/status"));
        assertFalse(TgBot.perintahBisaSegarkan(null));
        String kb = TgBot.keyboardSegarkan("/status");
        assertTrue(kb.contains("\"segar:/status\""));
        assertTrue(kb.contains("\"m:utama\""));
        TgBot.balasLaporan(null, 0, "halo", "/status");
        TgBot.segarkanLaporan(null, 1, 0, "/status");
    }
}
