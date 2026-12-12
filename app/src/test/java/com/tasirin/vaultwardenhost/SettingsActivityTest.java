package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class SettingsActivityTest {


    @Test
    public void rahasiaSesiPulihBerTtlAudit3575() {
        // Audit 3575: pulih hanya dalam TTL otorisasi.
        assertTrue(PinGate.otorisasiPinLamaBerlaku(
                true, 1000, 1000 + PinGate.TTL_OTORISASI_PIN_LAMA_MS - 1));
        assertFalse(PinGate.otorisasiPinLamaBerlaku(
                true, 1000, 1000 + PinGate.TTL_OTORISASI_PIN_LAMA_MS));
        assertFalse(PinGate.otorisasiPinLamaBerlaku(true, 0, 1000));
        assertFalse(PinGate.otorisasiPinLamaBerlaku(false, 1000, 1000));
        // Audit 3629: pemakaian hidup pun kedaluwarsa -
        // verifikasi berjam-jam lalu tak lagi membuka
        // rahasia walau instance Settings masih hidup.
        assertFalse(PinGate.otorisasiPinLamaBerlaku(
                true, 1000, 1000 + 8L * 3600 * 1000));
    }

    @Test
    public void segelPinFailClosedAudit3574() {
        // Audit 3574: galat cek PIN menahan konten.
        assertTrue(MainActivity.tahanKontenSaatGalatCekPin());
    }

    @Test
    public void aksiTertundaResumeBolehJalanAudit3666() {
        // Audit 3666: PIN menahan = retry start/dialog/
        // share-chooser tertunda menunggu PIN lolos.
        assertFalse(SettingsActivity.aksiTertundaResumeBolehJalan(true));
        assertTrue(SettingsActivity.aksiTertundaResumeBolehJalan(false));
    }

    @Test
    @Test
    public void izinTertundaBolehDisiramAudit3731() {
        // Audit 3731: PIN tak menahan = izin tertunda
        // disiram walau segel terbuka tanpa hasil REQ_PIN.
        assertFalse(SettingsActivity
                .izinTertundaBolehDisiram(true));
        assertTrue(SettingsActivity
                .izinTertundaBolehDisiram(false));
    }

    @Test
    public void izinBolehDimintaAudit3573() {
        // Audit 3573: PIN menahan = izin ditunda.
        assertFalse(SettingsActivity.izinBolehDiminta(true));
        assertTrue(SettingsActivity.izinBolehDiminta(false));
    }

    @Test
    public void berkasMulaiZip_hanyaMagicPk() throws Exception {
        // Audit 3075: intip magic zip untuk potret TLS
        // sebelum hapusWalShm.
        java.io.File zip = java.io.File.createTempFile("vwzip3075", ".bin");
        java.io.FileOutputStream out = new java.io.FileOutputStream(zip);
        out.write(new byte[]{'P', 'K', 3, 4});
        out.close();
        assertTrue(SettingsActivity.berkasMulaiZip(zip));
        java.io.File teks = java.io.File.createTempFile("vwteks3075", ".bin");
        out = new java.io.FileOutputStream(teks);
        out.write(new byte[]{'S', 'Q', 'L'});
        out.close();
        assertFalse(SettingsActivity.berkasMulaiZip(teks));
        assertFalse(SettingsActivity.berkasMulaiZip(
                new java.io.File(teks.getParent(), "tak-ada-3075.bin")));
        zip.delete();
        teks.delete();
    }

    @Test
    public void barisIzinExactAlarmHanyaSaatPerlu() {
        // Audit 2846: baris satu-ketuk hanya tampil di
        // Android 12+ saat izin exact alarm belum ada.
        assertTrue(SettingsActivity.barisIzinExactAlarmTampil(31, false));
        assertTrue(SettingsActivity.barisIzinExactAlarmTampil(35, false));
        assertFalse(SettingsActivity.barisIzinExactAlarmTampil(31, true));
        assertFalse(SettingsActivity.barisIzinExactAlarmTampil(30, false));
        assertFalse(SettingsActivity.barisIzinExactAlarmTampil(23, false));
    }

    @Test
    public void salinKedaluwarsaAudit3397() {
        // Audit 3397: predikat tenggat generik untuk salinan stream
        // Audit 3397: penyedia - batas yang sama dengan
        // Audit 3397: salinRestoreKedaluwarsa (10 menit); alias lama
        // Audit 3397: tetap terkunci tesnya sendiri di atas.
        assertFalse(SettingsActivity.salinKedaluwarsa(1000, 1000 + 599_999));
        assertFalse(SettingsActivity.salinKedaluwarsa(1000, 1000 + 600_000));
        assertTrue(SettingsActivity.salinKedaluwarsa(1000, 1000 + 600_001));
    }

    @Test
    public void salinRestoreKedaluwarsa_lewatSepuluhMenit() {
        // Audit 3007: tenggat total salinan restore.
        assertFalse(SettingsActivity.salinRestoreKedaluwarsa(1000, 1000 + 599_999));
        assertFalse(SettingsActivity.salinRestoreKedaluwarsa(1000, 1000 + 600_000));
        assertTrue(SettingsActivity.salinRestoreKedaluwarsa(1000, 1000 + 600_001));
    }

    @Test
    public void kunciRahasiaWatcherAudit3481() {
        // Audit 3481: kunci watcher yang menyimpan
        // rahasia wajib gerbang PIN lama.
        assertTrue(SettingsActivity.kunciRahasiaWatcher(TgBackup.KEY_TG_TOKEN));
        assertTrue(SettingsActivity.kunciRahasiaWatcher(TgBackup.KEY_TG_CHAT));
        assertTrue(SettingsActivity.kunciRahasiaWatcher(ServerService.KEY_BIN_SHA));
        assertFalse(SettingsActivity.kunciRahasiaWatcher(ServerService.KEY_PORT));
        assertFalse(SettingsActivity.kunciRahasiaWatcher(null));
    }

    @Test
    public void berubahDariDasarHanyaBilaUserMengubah() {
        // Audit 588: teks sama dengan dasar = user tak menyentuh field,
        // jangan tulis (perubahan eksternal menang); dasar null = anggap
        // berubah (perilaku lama) agar tak ada field yang terkunci.
        assertFalse(SettingsActivity.berubahDariDasar("8088", "8088"));
        assertFalse(SettingsActivity.berubahDariDasar("", ""));
        assertTrue(SettingsActivity.berubahDariDasar("9999", "8088"));
        assertTrue(SettingsActivity.berubahDariDasar("8088", null));
    }

    @Test
    public void variasiSandiTersembunyi_bedakanDariVisiblePassword() {
        // textPassword XML = CLASS_TEXT(0x1) | VARIATION_PASSWORD(0x80)
        assertTrue(SettingsActivity.variasiSandiTersembunyi(0x81));
        // hasil toggle tampil = CLASS_TEXT | VARIATION_VISIBLE_PASSWORD(0x90):
        // bit 0x80 ikut menyala di 0x90, jadi uji bit kasar akan salah di sini
        assertFalse(SettingsActivity.variasiSandiTersembunyi(0x91));
        // VARIATION_WEB_PASSWORD(0xe0) juga tersembunyi
        assertTrue(SettingsActivity.variasiSandiTersembunyi(0xe1));
        assertFalse(SettingsActivity.variasiSandiTersembunyi(0x01));
        // Audit 3664: hanya visible password yang wajib
        // dimasking ulang saat pause/segel.
        assertTrue(SettingsActivity.maskingPerluDipulihkan(0x91));
        assertFalse(SettingsActivity.maskingPerluDipulihkan(0x81));
        assertFalse(SettingsActivity.maskingPerluDipulihkan(0xe1));
        assertFalse(SettingsActivity.maskingPerluDipulihkan(0x01));
    }

    @Test
    public void galatPortTerimaKosongDanRentang() {
        assertNull(SettingsActivity.galatPort(null, "SALAH"));
        assertNull(SettingsActivity.galatPort("", "SALAH"));
        assertNull(SettingsActivity.galatPort("1024", "SALAH"));
        assertNull(SettingsActivity.galatPort("8088", "SALAH"));
        assertNull(SettingsActivity.galatPort("65535", "SALAH"));
    }

    @Test
    public void galatPortTolakDiLuarRentang() {
        assertEquals("SALAH", SettingsActivity.galatPort("0", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("1", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("80", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("443", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("1023", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("65536", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("abc", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("-5", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatPort("80.8", "SALAH"));
    }

    @Test
    public void retryRotasiPerluJalanAudit3396() {
        // Audit 3396: onResume SettingsActivity kini memakai gerbang
        // Audit 3396: yang sama dengan MainActivity (Audit 3388) -
        // Audit 3396: server yang sudah jalan membatalkan retry.
        // Audit 3396: Predikatnya sudah terkunci di MainActivityTest;
        // Audit 3396: tes ini mengunci kontrak dari sisi Settings.
        assertTrue(MainActivity.retryRotasiPerluJalan(true, false));
        assertFalse(MainActivity.retryRotasiPerluJalan(true, true));
        assertFalse(MainActivity.retryRotasiPerluJalan(false, false));
        assertFalse(MainActivity.retryRotasiPerluJalan(false, true));
    }

    @Test
    public void portTertundaPerluDisimpan_hanyaBackDiTengahCek() {
        // Audit 3353: edit port yang ditahan #3315 hanya
        // ditulis ke prefs bila cek berjalan DAN activity
        // benar-benar mati (Back) - rotasi bukan mati, edit
        // diulang lewat startTertundaDariPutaran di onResume.
        assertTrue(SettingsActivity.portTertundaPerluDisimpan(
                true, true, false, "9090", "8088", null));
        assertTrue(SettingsActivity.portTertundaPerluDisimpan(
                true, true, false, "", "8088", null));
        assertTrue(SettingsActivity.portTertundaPerluDisimpan(
                true, true, false, "9090", null, null));
        assertFalse(SettingsActivity.portTertundaPerluDisimpan(
                true, false, false, "9090", "8088", null));
        assertFalse(SettingsActivity.portTertundaPerluDisimpan(
                false, true, false, "9090", "8088", null));
        assertFalse(SettingsActivity.portTertundaPerluDisimpan(
                true, true, true, "9090", "8088", null));
        assertFalse(SettingsActivity.portTertundaPerluDisimpan(
                true, true, false, "8088", "8088", null));
        assertFalse(SettingsActivity.portTertundaPerluDisimpan(
                true, true, false, "9090", "8088", "SALAH"));
    }

    @Test
    public void batasExportBuangTerlamaDulu() {
        java.util.Map<String, Long> peta = new java.util.HashMap<>();
        peta.put("app-config-1.json", 1000L);
        peta.put("app-config-2.json", 2000L);
        peta.put("app-config-3.json", 3000L);
        peta.put("app-config-4.json", 4000L);
        java.util.List<String> hapus =
                SettingsActivity.pilihHapusBatasExport(peta, 3, null);
        assertEquals(1, hapus.size());
        assertEquals("app-config-1.json", hapus.get(0));
    }

    @Test
    public void batasExportPertahankanPendingSegar() {
        java.util.Map<String, Long> peta = new java.util.HashMap<>();
        peta.put("app-config-lama.json", 1000L);
        peta.put("app-config-a.json", 2000L);
        peta.put("app-config-b.json", 3000L);
        peta.put("app-config-c.json", 4000L);
        java.util.List<String> hapus = SettingsActivity.pilihHapusBatasExport(
                peta, 3, "app-config-lama.json");
        assertEquals(1, hapus.size());
        assertEquals("app-config-a.json", hapus.get(0));
    }

    @Test
    public void sapuExportEnkripLamaStatisBuangDuaTerlamaAudit3411() throws Exception {
        // Audit 3411: 12 .json.enc + 1 .json biasa — yang dihapus
        // hanya 2 terlama .enc; .json biasa utuh (bukan target).
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3411").toFile();
        long dasar = 1_700_000_000_000L;
        for (int i = 0; i < 12; i++) {
            java.io.File f = new java.io.File(dir, "app-config-" + i + ".json.enc");
            java.nio.file.Files.write(f.toPath(),
                    ("e" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(f.setLastModified(dasar + i * 1000L));
        }
        java.io.File biasa = new java.io.File(dir, "app-config-biasa.json");
        java.nio.file.Files.write(biasa.toPath(),
                "p".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(biasa.setLastModified(dasar - 1000L));
        java.util.List<String> gagal =
                SettingsActivity.sapuExportEnkripLamaStatis(dir, 10);
        assertTrue(gagal.isEmpty());
        assertFalse(new java.io.File(dir, "app-config-0.json.enc").exists());
        assertFalse(new java.io.File(dir, "app-config-1.json.enc").exists());
        for (int i = 2; i < 12; i++) {
            assertTrue(new java.io.File(dir, "app-config-" + i + ".json.enc").exists());
        }
        assertTrue(biasa.exists());
    }

    @Test
    public void sapuExportEnkripLamaStatisTahanBatasDanAbaikanBukanEnkripAudit3411() throws Exception {
        // Audit 3411: di bawah batas tak ada yang dihapus; nama yang
        // tak cocok pola (tanpa awalan app-config- / tanpa .enc)
        // tak pernah jadi target walau paling lama.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3411b").toFile();
        long dasar = 1_700_000_000_000L;
        for (int i = 0; i < 3; i++) {
            java.io.File f = new java.io.File(dir, "app-config-" + i + ".json.enc");
            java.nio.file.Files.write(f.toPath(),
                    ("e" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(f.setLastModified(dasar + i * 1000L));
        }
        java.io.File lain = new java.io.File(dir, "lain.json.enc");
        java.nio.file.Files.write(lain.toPath(),
                "l".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(lain.setLastModified(dasar - 5000L));
        java.io.File polos = new java.io.File(dir, "app-config-lama.json");
        java.nio.file.Files.write(polos.toPath(),
                "p".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(polos.setLastModified(dasar - 9000L));
        assertTrue(SettingsActivity.sapuExportEnkripLamaStatis(dir, 10).isEmpty());
        for (int i = 0; i < 3; i++) {
            assertTrue(new java.io.File(dir, "app-config-" + i + ".json.enc").exists());
        }
        assertTrue(lain.exists());
        assertTrue(polos.exists());
        assertTrue(SettingsActivity.sapuExportEnkripLamaStatis(null, 10).isEmpty());
        assertTrue(SettingsActivity.sapuExportEnkripLamaStatis(
                java.nio.file.Files.createTempDirectory("vw3411kosong").toFile(), 10).isEmpty());
    }

    @Test
    public void sapuExportEnkripLamaStatisGagalHapusDilaporkanAudit3411() throws Exception {
        // Audit 3411: target yang tak bisa dihapus (direktori
        // tak-kosong bernama *.json.enc) dilaporkan, bukan menelan
        // diam-diam; yang lain tetap diproses.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vw3411c").toFile();
        long dasar = 1_700_000_000_000L;
        for (int i = 0; i < 11; i++) {
            java.io.File f = new java.io.File(dir, "app-config-" + i + ".json.enc");
            java.nio.file.Files.write(f.toPath(),
                    ("e" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(f.setLastModified(dasar + i * 1000L));
        }
        java.io.File blokir = new java.io.File(dir, "app-config-blokir.json.enc");
        assertTrue(blokir.mkdir());
        java.nio.file.Files.write(new java.io.File(blokir, "isi").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(blokir.setLastModified(dasar - 1000L));
        java.util.List<String> gagal =
                SettingsActivity.sapuExportEnkripLamaStatis(dir, 10);
        assertEquals(1, gagal.size());
        assertTrue(gagal.get(0).contains("app-config-blokir.json.enc"));
        assertTrue(blokir.isDirectory());
        assertFalse(new java.io.File(dir, "app-config-0.json.enc").exists());
        for (int i = 1; i < 11; i++) {
            assertTrue(new java.io.File(dir, "app-config-" + i + ".json.enc").exists());
        }
    }

    @Test
    public void galatDatabaseUrlTerimaKosongDanSah() {
        assertNull(SettingsActivity.galatDatabaseUrl(null, "SALAH"));
        assertNull(SettingsActivity.galatDatabaseUrl("", "SALAH"));
        assertNull(SettingsActivity.galatDatabaseUrl("postgres://u:p@h:5432/db", "SALAH"));
        assertNull(SettingsActivity.galatDatabaseUrl("mysql://u:p@h:3306/db", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatDatabaseUrl("sqlite://x", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatDatabaseUrl("postgres://a b", "SALAH"));
    }

    @Test
    public void galatFolderTerimaKosongDanBawaan() {
        assertNull(SettingsActivity.galatFolder(null, "SALAH"));
        assertNull(SettingsActivity.galatFolder("", "SALAH"));
        assertNull(SettingsActivity.galatFolder(ServerService.dataDirBawaanSegar(), "SALAH"));
    }

    @Test
    public void galatFolderTolakTraversalDanRelatif() {
        assertEquals("SALAH", SettingsActivity.galatFolder("/sdcard/../data", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatFolder("relatif/folder", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatFolder("/data", "SALAH"));
    }

    @Test
    public void galatFolderTolakSymlinkKeLuar() throws Exception {
        // Audit 3146: galatFolder dulu hanya cek leksikal -
        // symlink di dalam folder aman yang menunjuk ke
        // /data lolos lalu direset saat Start.
        // Koreksi (tindak lanjut): target /data tak ada di
        // runner CI (Ubuntu), jadi getCanonicalPath tak
        // menguraikan symlink dan tes gagal di CI. /proc
        // ada di CI maupun Android, dan sama-sama masuk
        // daftar tolak dataDirAman.
        java.nio.file.Path dir =
                java.nio.file.Files.createTempDirectory("vwfolder");
        java.nio.file.Path tautan = dir.resolve("tautan");
        try {
            java.nio.file.Files.createSymbolicLink(tautan,
                    java.nio.file.Paths.get("/proc"));
            assertEquals("SALAH", SettingsActivity.galatFolder(
                    tautan.toString(), "SALAH"));
        } finally {
            java.nio.file.Files.deleteIfExists(tautan);
            java.nio.file.Files.deleteIfExists(dir);
        }
    }

    @Test
    public void buatTokenAcak24Alfanumerik() {
        String t = SettingsActivity.buatTokenAcak(new java.security.SecureRandom());
        assertEquals(24, t.length());
        assertTrue(t.matches("[A-Za-z0-9]+"));
        String lain = SettingsActivity.buatTokenAcak(new java.security.SecureRandom());
        assertTrue(lain.matches("[A-Za-z0-9]+"));
        assertFalse(t.equals(lain));
    }

    @Test
    public void buatTokenAcakTolakRandomLemah() {
        try {
            SettingsActivity.buatTokenAcak(new java.util.Random(7));
            fail("Random biasa wajib ditolak");
        } catch (IllegalArgumentException diharapkan) {
        }
    }

    @Test
    public void badgeHttpsBerjalanDanBerhenti() {
        assertEquals("AKTIF",
                SettingsActivity.teksBadgeHttps(true, "", "AKTIF", "BELUM"));
        assertEquals("AKTIF \u2022 Sertifikat TLS: 10 hari",
                SettingsActivity.teksBadgeHttps(true, "Sertifikat TLS: 10 hari", "AKTIF", "BELUM"));
        assertEquals("Sertifikat TLS: 10 hari",
                SettingsActivity.teksBadgeHttps(false, "Sertifikat TLS: 10 hari", "AKTIF", "BELUM"));
        assertEquals("BELUM",
                SettingsActivity.teksBadgeHttps(false, "", "AKTIF", "BELUM"));
        assertEquals("BELUM",
                SettingsActivity.teksBadgeHttps(false, null, "AKTIF", "BELUM"));
    }

    @Test
    public void galatAdminKosongBolehIsiMinimal16DanTakUmum() {
        // Audit 2785: minimal naik 8 -> 16, kata umum dan satu
        // aksara berulang ditolak; token acak 24 aksara lolos.
        assertNull(SettingsActivity.galatAdmin(null, "SALAH"));
        assertNull(SettingsActivity.galatAdmin("", "SALAH"));
        assertNull(SettingsActivity.galatAdmin("Ab3dEf5hIjKlMnOpQrStUvWx", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("12345678", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("pendek", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("password", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("aaaaaaaaaaaaaaaa", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("Password123", "SALAH"));
        // Awalan kata umum tetap ditolak walau panjangnya cukup.
        assertEquals("SALAH", SettingsActivity.galatAdmin("password123456789", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatAdmin("Vaultwarden12345", "SALAH"));
    }

    @Test
    public void galatBinShaHanyaHex64() {
        assertNull(SettingsActivity.galatBinSha(null, "SALAH"));
        assertNull(SettingsActivity.galatBinSha("", "SALAH"));
        assertNull(SettingsActivity.galatBinSha(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatBinSha("abc123", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatBinSha(
                "0123456789abcdef 0123456789abcdef0123456789abcdef0123456789abcde", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatBinSha(
                "0123456789abcdefg123456789abcdef0123456789abcdef0123456789abcdef", "SALAH"));
    }

    @Test
    public void galatTgTokenFormatBot() {
        assertNull(SettingsActivity.galatTgToken(null, "SALAH"));
        assertNull(SettingsActivity.galatTgToken("", "SALAH"));
        assertNull(SettingsActivity.galatTgToken("123456:ABC-DEF1234ghIkl-zyx57W2v1u123ew11", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatTgToken("tanpa-kolon", "SALAH"));
        // Audit 2785: ekor token terlalu pendek / id bukan digit ditolak.
        assertEquals("SALAH", SettingsActivity.galatTgToken("123456:pendek", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatTgToken("bukanangka:ABC-DEF1234ghIkl-zyx57W2v1u123ew11", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatTgToken("123:pendek", "SALAH"));
    }

    @Test
    public void galatChatHarusAngka() {
        assertNull(SettingsActivity.galatChat(null, "SALAH"));
        assertNull(SettingsActivity.galatChat("", "SALAH"));
        assertNull(SettingsActivity.galatChat("123456789", "SALAH"));
        assertNull(SettingsActivity.galatChat("-1001234567890", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("abc", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("12.5", "SALAH"));

        assertNull(SettingsActivity.galatChat("@namabot", "SALAH"));
        assertNull(SettingsActivity.galatChat("namabot123", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("@12345", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("@ab", "SALAH"));
    }

    @Test
    public void galatChatDaftarMultiAkun() {
        assertNull(SettingsActivity.galatChat("123,456", "SALAH"));
        assertNull(SettingsActivity.galatChat("123; @namabot", "SALAH"));
        assertNull(SettingsActivity.galatChat("123 456", "SALAH"));
        // Audit 2831: nomor telepon (+62...) bukan
        // chat ID - ditolak; bentuk dua-argumen memakai
        // pesan salah sebagai pesan khususnya.
        assertEquals("SALAH", SettingsActivity.galatChat("+628123456789", "SALAH"));
        assertEquals("TELEPON", SettingsActivity.galatChat(
                "+628123456789", "SALAH", "TELEPON"));
        assertEquals("SALAH", SettingsActivity.galatChat("0123", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("123, abc", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("1,2,3,4,5,6", "SALAH"));
    }

    @Test
    public void galatChatSatuEntriTanpaAlokasi() {

        assertNull(SettingsActivity.galatChat("  123456789  ", "SALAH"));
        assertNull(SettingsActivity.galatChat("  @namabot  ", "SALAH"));
        assertEquals("SALAH", SettingsActivity.galatChat("  abc  ", "SALAH"));
        assertNull(SettingsActivity.galatChat("   ", "SALAH"));
    }

    @Test
    public void sisaEnkripTmpHanyaPrefixKhusus() {
        assertTrue(SettingsActivity.sisaEnkripTmp("app-config-enctmp-20240101-120000-abcdef.json"));
        assertFalse(SettingsActivity.sisaEnkripTmp("app-config-20240101-120000-abcdef.json"));
        assertFalse(SettingsActivity.sisaEnkripTmp("app-config-enctmp-20240101-120000-abcdef.enc"));
        assertFalse(SettingsActivity.sisaEnkripTmp(null));
        assertFalse(SettingsActivity.sisaEnkripTmp(""));
    }

    @Test
    public void perluSimpanRotasi3375_hanyaMatiKarenaGantiKonfigurasi() {
        assertTrue(SettingsActivity.perluSimpanRotasi(true, true));
        assertFalse(SettingsActivity.perluSimpanRotasi(true, false));
        assertFalse(SettingsActivity.perluSimpanRotasi(false, true));
        assertFalse(SettingsActivity.perluSimpanRotasi(false, false));
    }

    @Test
    public void cacheDirAtauGagal3374_tolakNullDenganPesanJelas()
            throws Exception {
        assertFalse(SettingsActivity.PESAN_CACHE_TAK_TERSEDIA.isEmpty());
        try {
            SettingsActivity.cacheDirAtauGagal(null);
            fail("null wajib melempar");
        } catch (java.io.IOException e) {
            assertEquals(SettingsActivity.PESAN_CACHE_TAK_TERSEDIA,
                    e.getMessage());
        }
        java.io.File cache =
                new java.io.File("/tmp");
        assertEquals(cache,
                SettingsActivity.cacheDirAtauGagal(cache));
    }

    @Test
    public void imporDiblokirTepatDiBatasPin() {
        assertFalse(SettingsActivity.imporDiblokir(0));
        assertFalse(SettingsActivity.imporDiblokir(4));
        assertTrue(SettingsActivity.imporDiblokir(5));
        assertTrue(SettingsActivity.imporDiblokir(99));
    }

    @Test
    public void startDitahanSaatTugasDataUiAtauLatar() {

        assertFalse(SettingsActivity.startDitahanSaatTugasData(false, false));
        assertTrue(SettingsActivity.startDitahanSaatTugasData(true, false));
        assertTrue(SettingsActivity.startDitahanSaatTugasData(false, true));
        assertTrue(SettingsActivity.startDitahanSaatTugasData(true, true));
    }

    @Test
    public void imporDitahanAudit3395() {
        // Audit 3395: impor dari dalam runBusy-nya sendiri tak ditahan
        // flag tugasBerjalan miliknya sendiri - hanya tugas data lain
        // yang menahan; impor dari luar runBusy (sandi manual) memakai
        // penjaga penuh.
        assertFalse(SettingsActivity.imporDitahan(true, true, false));
        assertFalse(SettingsActivity.imporDitahan(true, false, false));
        assertTrue(SettingsActivity.imporDitahan(true, true, true));
        assertTrue(SettingsActivity.imporDitahan(true, false, true));
        assertTrue(SettingsActivity.imporDitahan(false, true, false));
        assertTrue(SettingsActivity.imporDitahan(false, false, true));
        assertFalse(SettingsActivity.imporDitahan(false, false, false));
    }

    @Test
    public void sidikBerkasStabilDanHeks() throws Exception {
        java.io.File f = java.io.File.createTempFile("vwuji", ".bin");
        try {
            java.nio.file.Files.write(f.toPath(), "isi-uji".getBytes("UTF-8"));
            String a = SettingsActivity.sidikBerkas(f);
            String b = SettingsActivity.sidikBerkas(f);
            assertEquals(64, a.length());
            assertTrue(a.matches("[0-9a-f]+"));
            assertEquals(a, b);
        } finally {
            f.delete();
        }
        assertEquals("", SettingsActivity.sidikBerkas(null));
        assertEquals("", SettingsActivity.sidikBerkas(new java.io.File("/jalan/tak/ada/uji.json")));
    }

    @Test
    public void budgetImporKumulatifDanBersih() {
        String kunci = "uji-budget-" + System.nanoTime();
        assertEquals(0, SettingsActivity.ambilGagalImpor(kunci));
        SettingsActivity.simpanGagalImpor(kunci, 3);
        assertEquals(3, SettingsActivity.ambilGagalImpor(kunci));
        SettingsActivity.simpanGagalImpor(kunci, 5);
        assertTrue(SettingsActivity.imporDiblokir(SettingsActivity.ambilGagalImpor(kunci)));
        SettingsActivity.simpanGagalImpor(kunci, 0);
        assertEquals(0, SettingsActivity.ambilGagalImpor(kunci));
    }

    @Test
    @Test
    public void sapuStatisEnctmpMudaDanMtimeDepanAudit3728()
            throws Exception {
        // Audit 3728: enctmp muda (ekspor berjalan) selamat
        // dari sapuan statis, enctmp tua tersapu, dan
        // ekspor polos ber-mtime masa depan ikut tersapu.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwsapu3728").toFile();
        try {
            long kini = System.currentTimeMillis();
            java.io.File muda = new java.io.File(dir,
                    "app-config-enctmp-1.json");
            java.io.File tua = new java.io.File(dir,
                    "app-config-enctmp-2.json");
            java.io.File depan = new java.io.File(dir,
                    "app-config-3.json");
            java.io.File segar = new java.io.File(dir,
                    "app-config-4.json");
            for (java.io.File f : new java.io.File[] {
                    muda, tua, depan, segar}) {
                assertTrue(f.createNewFile());
            }
            assertTrue(tua.setLastModified(kini
                    - SettingsActivity.TTL_BERKAS_KERJA_MS - 60000));
            assertTrue(depan.setLastModified(kini + 3600000));
            SettingsActivity.sapuExportPlainCacheStatis(dir);
            assertTrue(muda.exists());
            assertFalse(tua.exists());
            assertFalse(depan.exists());
            assertTrue(segar.exists());
        } finally {
            java.io.File[] sisa = dir.listFiles();
            if (sisa != null) {
                for (java.io.File f : sisa) {
                    f.delete();
                }
            }
            dir.delete();
        }
    }

    @Test
    public void berkasKerjaBolehDisapuAudit3622() {
        // Audit 3622: berkas kerja muda tak disapu.
        assertFalse(SettingsActivity.berkasKerjaBolehDisapu(60_000L));
        assertTrue(SettingsActivity.berkasKerjaBolehDisapu(
                SettingsActivity.TTL_BERKAS_KERJA_MS + 1));
    }

    @Test
    @Test
    public void centangPinSesudahDesinkronAudit3729() {
        // Audit 3729: centang mengikuti prefs sesudah
        // verifikasi alur desinkron.
        assertTrue(SettingsActivity
                .centangPinSesudahDesinkron(true));
        assertFalse(SettingsActivity
                .centangPinSesudahDesinkron(false));
    }

    @Test
    public void aktivasiPinPerluVerifikasiLamaAudit3619() {
        // Audit 3619: desinkron centang tak melewati PIN lama.
        assertTrue(SettingsActivity.aktivasiPinPerluVerifikasiLama(true, false));
        assertFalse(SettingsActivity.aktivasiPinPerluVerifikasiLama(true, true));
        assertFalse(SettingsActivity.aktivasiPinPerluVerifikasiLama(false, false));
    }

    @Test
    @Test
    public void gusuranTakMeresetBlokirImporAudit3734() {
        // Audit 3734: berkas dummy gagal sekali tak
        // menggusur sidik terblokir dari peta penuh.
        String korban = "sidik-korban-3734";
        SettingsActivity.simpanGagalImpor(korban, 5);
        for (int i = 0; i < 200; i++) {
            SettingsActivity.simpanGagalImpor(
                    "sidik-dummy-3734-" + i, 1);
        }
        assertEquals(5, SettingsActivity.ambilGagalImpor(korban));
        assertTrue(SettingsActivity.imporDiblokir(
                SettingsActivity.ambilGagalImpor(korban)));
        SettingsActivity.simpanGagalImpor(korban, 0);
    }

    @Test
    public void simpanGagalImporPetaPenuhAudit3618() {
        // Audit 3618: sidik baru tetap tercatat saat peta
        // penuh (entri tertua digusur).
        for (int i = 0; i < 140; i++) {
            SettingsActivity.simpanGagalImpor("sidik-uji-" + i, 1);
        }
        SettingsActivity.simpanGagalImpor("sidik-uji-baru", 4);
        assertEquals(4, SettingsActivity.ambilGagalImpor("sidik-uji-baru"));
        SettingsActivity.simpanGagalImpor("sidik-uji-baru", 0);
    }

    @Test
    public void gagalImporKemasPulihDanToleranRusak() {
        String kunci = "uji-kemas-" + System.nanoTime();
        SettingsActivity.simpanGagalImpor(kunci, 4);
        String kemasan = SettingsActivity.kemasGagalImpor();
        assertTrue(kemasan.contains(kunci + ":4"));
        SettingsActivity.simpanGagalImpor(kunci, 0);
        assertEquals(0, SettingsActivity.ambilGagalImpor(kunci));
        SettingsActivity.pulihkanGagalImpor(kemasan);
        assertEquals(4, SettingsActivity.ambilGagalImpor(kunci));
        SettingsActivity.pulihkanGagalImpor(null);
        SettingsActivity.pulihkanGagalImpor("");
        SettingsActivity.pulihkanGagalImpor(";,abc:xyz,:5,k2:-3,tanpatitik");
        assertEquals(0, SettingsActivity.ambilGagalImpor("abc"));
        assertEquals(0, SettingsActivity.ambilGagalImpor("k2"));
        SettingsActivity.simpanGagalImpor(kunci, 0);
    }

    @Test
    public void aktivasiPinBasiTidakBolehMenyalakanPin() {

        assertTrue(SettingsActivity.aktivasiPinMasihBerlaku(3, 3));
        assertFalse(SettingsActivity.aktivasiPinMasihBerlaku(2, 3));
    }

    @Test
    public void dialogPinDilarangSejakOnDestroy() {

        assertTrue(SettingsActivity.bolehDialogPin(true, false, false));
        assertFalse(SettingsActivity.bolehDialogPin(false, false, false));
        assertFalse(SettingsActivity.bolehDialogPin(true, true, false));
        assertFalse(SettingsActivity.bolehDialogPin(true, false, true));
    }

    @Test
    public void flagIzinPemilihBerkasAudit3386() {
        // Audit 3386: intent pemilih restore/impor wajib
        // menawarkan grant persistable (0x40) di samping baca
        // (0x1) — tanpanya izin SAF mati bersama proses dan
        // dialog konfirmasi yang dihidupkan lagi pasti gagal baca.
        int bendera = SettingsActivity.flagIzinPemilihBerkas();
        assertEquals(0x1 | 0x40, bendera);
        assertTrue((bendera
                & android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        assertTrue((bendera
                & android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
        // Audit 3386: arah lama (hanya baca, tanpa persistable)
        // wajib gagal kunci ini — bit persistable-nya padam.
        assertFalse((android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                & android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
    }

    @Test
    public void modeIzinUriPersistableAudit3386() {
        // Audit 3386: ambil izin persistable hanya mode baca —
        // aplikasi tak pernah menulis ke berkas pilihan.
        assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                SettingsActivity.modeIzinUriPersistable());
        assertEquals(0x1, SettingsActivity.modeIzinUriPersistable());
    }

    @Test
    public void berkasImporTertundaTidakBolehDisapu() {
        String tertunda = "/cache/vwcfg-import-111.enc";
        assertFalse(SettingsActivity.berkasImporBolehDisapu(
                "vwcfg-import-111.enc", tertunda, tertunda));
        assertTrue(SettingsActivity.berkasImporBolehDisapu(
                "vwcfg-import-222.enc", "/cache/vwcfg-import-222.enc", tertunda));
        assertTrue(SettingsActivity.berkasImporBolehDisapu(
                "vwcfg-import-111.enc", tertunda, null));
        assertFalse(SettingsActivity.berkasImporBolehDisapu(
                "berkas-lain.txt", "/cache/berkas-lain.txt", tertunda));
        assertFalse(SettingsActivity.berkasImporBolehDisapu(
                null, tertunda, tertunda));
    }
    @Test
    public void lewatiEntriZipTerbatasAudit3498() throws Exception {
        byte[] isi = new byte[1000];
        long total = SettingsActivity.lewatiEntriZipTerbatas(
                new java.io.ByteArrayInputStream(isi), new byte[64], 500, 1);
        assertEquals(1500, total);
        try {
            SettingsActivity.lewatiEntriZipTerbatas(
                    new java.io.ByteArrayInputStream(new byte[100]),
                    new byte[64], Util.BATAS_UNZIP_RESTORE - 10, 1);
            fail("melewati batas unzip harus melempar");
        } catch (java.io.IOException diharapkan) {
        }
    }

    @Test
    public void berubahDariDasarSandiBackupAudit3540() {
        // Audit 3540: dasar sandi backup sesudah reload adalah
        // Audit 3540: nilai prefs hasil reload itu sendiri, jadi
        // Audit 3540: field yang tak disentuh tak dinilai berubah
        // Audit 3540: dan onPause tak menimpa perubahan eksternal.
        assertFalse(SettingsActivity.berubahDariDasar(
                "sandi-reload", "sandi-reload"));
        assertTrue(SettingsActivity.berubahDariDasar(
                "sandi-reload", "sandi-lama"));
        assertTrue(SettingsActivity.berubahDariDasar("", null));
    }
}
