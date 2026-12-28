package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class TgBackupTest {

    @Test
    public void konfigTgMasihSamaIssue3857() {
        assertTrue(TgBackup.konfigTgMasihSama(
                "tok", "123", "tok", "123"));
        assertFalse(TgBackup.konfigTgMasihSama(
                "tok", "123", "baru", "123"));
        assertFalse(TgBackup.konfigTgMasihSama(
                "tok", "123", "tok", "456"));
        assertFalse(TgBackup.konfigTgMasihSama(
                "", "123", "", "123"));
        assertFalse(TgBackup.konfigTgMasihSama(
                "tok", "123", "tok", ""));
    }

    @Test
    public void trampolinTokenBolehJalanAudit3566() {
        // Audit 3566: token cocok sekali jalan; sesudah
        // terkonsumsi (tersimpan kosong, intent ber-token)
        // bunyi cadangan ditolak.
        org.junit.Assert.assertTrue(
                TgBackup.trampolinTokenBolehJalan("tok", "tok"));
        org.junit.Assert.assertFalse(
                TgBackup.trampolinTokenBolehJalan("tok", ""));
        org.junit.Assert.assertFalse(
                TgBackup.trampolinTokenBolehJalan("tok", "lain"));
        org.junit.Assert.assertFalse(
                TgBackup.trampolinTokenBolehJalan("", "tok"));
        // Audit 3566: alarm lama tanpa token + tak ada
        // token menanti tetap boleh (kompatibilitas).
        org.junit.Assert.assertTrue(
                TgBackup.trampolinTokenBolehJalan("", ""));
        org.junit.Assert.assertTrue(
                TgBackup.trampolinTokenBolehJalan(null, null));
    }

    @Test
    public void trampolinBolehPasangAlarmAudit3675() {
        assertTrue(TgBackup.trampolinBolehPasangAlarm(true));
        assertFalse(TgBackup.trampolinBolehPasangAlarm(false));
    }

    @Test
    public void entriGandaLipatCaseDanDirektoriAudit3742() {
        // Audit 3742: beda huruf besar/kecil dan direktori
        // vs berkas adalah tabrakan yang sama di filesystem
        // case-insensitive kartu SD.
        java.util.Set<String> terlihat = new java.util.HashSet<>();
        assertFalse(TgBackup.entriZipGanda(
                terlihat, "attachments/Ab/f.bin"));
        assertTrue(TgBackup.entriZipGanda(
                terlihat, "attachments/aB/f.bin"));
        assertFalse(TgBackup.entriZipGanda(
                terlihat, "attachments/X/"));
        assertTrue(TgBackup.entriZipGanda(
                terlihat, "attachments/x"));
        java.util.Set<String> terlihatEkstrak =
                new java.util.HashSet<>();
        assertFalse(TgBackup.entriEkstrakGanda(
                terlihatEkstrak, "sends/Kirim.bin"));
        assertTrue(TgBackup.entriEkstrakGanda(
                terlihatEkstrak, "sends/kirim.BIN"));
        assertFalse(TgBackup.entriEkstrakGanda(
                terlihatEkstrak, "sends/Y/"));
        assertTrue(TgBackup.entriEkstrakGanda(
                terlihatEkstrak, "sends/y"));
        assertEquals("attachments/x",
                TgBackup.kunciEntriZipGanda("Attachments/X//"));
        assertNull(TgBackup.kunciEntriZipGanda(null));
    }

    @Test
    public void entriZipGandaAudit3522() {
        java.util.Set<String> terlihat = new java.util.HashSet<>();
        assertFalse(TgBackup.entriZipGanda(terlihat, "db.sqlite3"));
        assertTrue(TgBackup.entriZipGanda(terlihat, "db.sqlite3"));
        assertFalse(TgBackup.entriZipGanda(terlihat, null));
        assertFalse(TgBackup.entriZipGanda(terlihat, "app-config.json"));
    }

    @Test
    public void bolehBackupOtomatisStartAudit3521() {
        long kini = 1_800_000_000_000L;
        assertFalse(TgBackup.bolehBackupOtomatisStart(
                kini + 86_400_000L, kini));
        assertTrue(TgBackup.bolehBackupOtomatisStart(0, kini));
        assertFalse(TgBackup.bolehBackupOtomatisStart(kini, kini));
    }

    @Test
    public void namaTmpUnduhUnikAudit3744() {
        // Audit 3744: tmp unduhan tak lagi <dest>.tmp
        // terprediksi dan yatimnya ikut tersapu retensi.
        assertFalse(TgBackup.namaTmpUnduh("backup.zip", "x1")
                .equals("backup.zip.tmp"));
        assertFalse(TgBackup.namaTmpUnduh("backup.zip", "x1")
                .equals(TgBackup.namaTmpUnduh("backup.zip", "x2")));
        assertTrue(TgBackup.tmpYatimPerluSapu(
                TgBackup.namaTmpUnduh("backup.zip", "x1")));
    }

    @Test
    public void namaTmpEnkripsiUnikAudit3520() {
        assertFalse(TgBackup.namaTmpEnkripsi("a.enc", "x1")
                .equals("a.enc.tmp"));
        assertFalse(TgBackup.namaTmpEnkripsi("a.enc", "x1")
                .equals(TgBackup.namaTmpEnkripsi("a.enc", "x2")));
    }

    @Test
    public void verifikasiZipBungkusFolderAudit3519() throws Exception {
        File zip = File.createTempFile("vw-bungkus", ".zip");
        try {
            byte[] db = new byte[512];
            byte[] magic = "SQLite format 3\0".getBytes("UTF-8");
            System.arraycopy(magic, 0, db, 0, magic.length);
            try (ZipOutputStream zos = new ZipOutputStream(
                    new FileOutputStream(zip))) {
                zos.putNextEntry(new ZipEntry("backup/db.sqlite3"));
                zos.write(db);
                zos.closeEntry();
            }
            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zip)) {
                assertNotNull(TgBackup.cariEntriZip(zf, "db.sqlite3"));
                assertNull(TgBackup.cariEntriZip(zf, "app-config.json"));
            }
            assertNull(TgBackup.verifikasiZip(zip));
            assertNull(TgBackup.verifikasiIsiDbZip(zip));
        } finally {
            zip.delete();
        }
    }

    @Test
    public void memoBebasMasihSegarAudit3489() {
        // Audit 3489: dalam TTL segar, tepat TTL basi.
        assertTrue(TgBackup.memoBebasMasihSegar(1_000, 1_000));
        assertTrue(TgBackup.memoBebasMasihSegar(1_000, 30_999));
        assertFalse(TgBackup.memoBebasMasihSegar(1_000, 31_000));
        assertFalse(TgBackup.memoBebasMasihSegar(1_000, 999_000));
        // Audit 3489: stempel masa depan tak segar.
        assertFalse(TgBackup.memoBebasMasihSegar(5_000, 1_000));
    }

    @Test
    public void kunciRahasiaMengenaliLimaKunci() {
        assertTrue(TgBackup.kunciRahasia(TgBackup.KEY_TG_TOKEN));
        assertTrue(TgBackup.kunciRahasia(TgBackup.KEY_TG_PASS));
        assertTrue(TgBackup.kunciRahasia(TgBackup.KEY_ALARM_SECRET));
        assertTrue(TgBackup.kunciRahasia(ServerService.KEY_ADMIN_TOKEN));
        assertTrue(TgBackup.kunciRahasia(ServerService.KEY_DATABASE_URL));
        assertFalse(TgBackup.kunciRahasia(TgBackup.KEY_TG_CHAT));
        assertFalse(TgBackup.kunciRahasia(PinGate.KEY_PIN_HASH));
        assertFalse(TgBackup.kunciRahasia(null));
    }

    @Test
    public void simpanBukaRahasiaLolosUntukNilaiPolos() {
        assertEquals("halo", TgBackup.simpanUntuk(
                TgBackup.KEY_TG_CHAT, "halo"));
        assertEquals("halo", TgBackup.bukaUntuk(
                TgBackup.KEY_TG_TOKEN, "halo", ""));
        assertEquals("", TgBackup.simpanUntuk(TgBackup.KEY_TG_TOKEN, ""));
        assertNull(TgBackup.simpanUntuk(TgBackup.KEY_TG_TOKEN, null));
    }

    @Test
    public void kodeTrampolinCadanganSlotSendiri() {
        // Audit 2847: slot cadangan per aksi memetakan
        // seperti slot utama tetapi tak pernah sama -
        // alarm cadangan tak menimpa alarm exact.
        assertEquals(TgBackup.REQ_START_SERVER_RESTART_CADANGAN,
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_RESTART));
        assertEquals(TgBackup.REQ_START_SERVER_BACKUP_CADANGAN,
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_TG_BACKUP));
        assertEquals(TgBackup.REQ_START_SERVER_CADANGAN,
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_START));
        assertEquals(TgBackup.REQ_START_SERVER_CADANGAN,
                TgBackup.kodeTrampolinCadangan("aksi-tak-dikenal"));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_RESTART),
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_RESTART));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_TG_BACKUP),
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_TG_BACKUP));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_START),
                TgBackup.kodeTrampolinCadangan(ServerService.ACTION_START));
    }

    @Test
    public void kirimInteraktif_tolakKonteksDanTujuanRusak() {
        // Audit 2588: corong interaktif menolak konteks null
        // dan chat kosong tanpa melempar - pemanggil hanya
        // menerima false.
        assertFalse(TgBackup.sendInteraktifKe(null, "123", "halo"));
        assertFalse(TgBackup.sendMessageKbKe(null, "123", "halo", null));
    }


    @Test
    public void jadwalTundaBackupMs_jedaTakSahDitolak() {
        assertFalse(TgBackup.jadwalTundaBackupMs(null, 0));
        assertFalse(TgBackup.jadwalTundaBackupMs(null, -5));
        assertFalse(TgBackup.jedaTundaBackupSah(0));
        assertTrue(TgBackup.jedaTundaBackupSah(1));
        assertTrue(TgBackup.jedaTundaBackupSah(
                TgBackup.TUNDA_ULANG_BACKUP_JAM_MS));
    }

    @Test
    public void konstantaKeepPreRestoreDijepitLiteral() {
        assertEquals(2, TgBackup.KEEP_PRE_RESTORE);
    }

    @Test
    public void bandingBackupTerbaru_bandingkanStempelBukanAwalan() {
        // Audit 3036: telegram yang lebih baru menang
        // atas db-backup yang lebih lama walau 'b' < 'd'.
        assertTrue(TgBackup.bandingBackupTerbaru(
                "backup-telegram-20260201-000000-000.zip", 0,
                "db-backup-20260101-000000-000-abcdef012345.zip", 0) < 0);
        assertTrue(TgBackup.bandingBackupTerbaru(
                "db-backup-20260101-000000-000-abcdef012345.zip", 0,
                "backup-telegram-20260201-000000-000.zip", 0) > 0);
    }

    @Test
    public void cleanupCampuranKeluargaYangTerbaruBertahan() throws Exception {
        // Audit 3036: 10 db-backup lama + 3 backup
        // telegram paling baru -> yang bertahan 10
        // teratas menurut stempel, telegram termasuk.
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "vwretensi3").toFile();
        try {
            for (int i = 0; i < 10; i++) {
                new java.io.File(dir, "db-backup-20260101-0000"
                        + (10 + i) + "-000-abcdef012345.zip")
                        .createNewFile();
            }
            for (int i = 0; i < 3; i++) {
                new java.io.File(dir, "backup-telegram-20260201-0000"
                        + (10 + i) + "-000.zip").createNewFile();
            }
            TgBackup.cleanupOldBackups(dir);
            assertEquals(10, dir.listFiles().length);
            assertTrue(new java.io.File(dir,
                    "backup-telegram-20260201-000010-000.zip").isFile());
            assertTrue(new java.io.File(dir,
                    "backup-telegram-20260201-000012-000.zip").isFile());
            assertTrue(!new java.io.File(dir,
                    "db-backup-20260101-000010-000-abcdef012345.zip")
                    .isFile());
        } finally {
            hapusPohonUji(dir);
        }
    }

    @Test
    public void cleanupBackupBaruBercapMundurTetapDipertahankan() throws Exception {
        // Audit 2820: backup bernama paling baru tapi
        // lastModified-nya paling lama (jam STB mundur) tidak
        // boleh terhapus sebagai "tertua".
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwretensi2").toFile();
        for (int i = 0; i < 12; i++) {
            java.io.File f = new java.io.File(dir,
                    "backup-telegram-20260101-0000" + (10 + i) + "-000.zip");
            f.createNewFile();
            // Nama naik, mtime justru turun (berlawanan).
            f.setLastModified(900000L - i * 5000L);
        }
        TgBackup.cleanupOldBackups(dir);
        assertTrue(new java.io.File(dir,
                "backup-telegram-20260101-000021-000.zip").isFile());
        assertTrue(!new java.io.File(dir,
                "backup-telegram-20260101-000010-000.zip").isFile());
        assertEquals(10, dir.listFiles().length);
    }

    @Test
    public void jedaCobaKunciLewat_batasJeda() {
        // Audit 3040: belum pernah gagal -> boleh coba;
        // di dalam jeda -> jangan; sesudah jeda -> boleh.
        assertTrue(TgBackup.jedaCobaKunciLewat(0, 12345));
        assertFalse(TgBackup.jedaCobaKunciLewat(1000, 1000));
        assertFalse(TgBackup.jedaCobaKunciLewat(1000,
                1000 + TgBackup.JEDA_COBA_KUNCI_MS - 1));
        assertTrue(TgBackup.jedaCobaKunciLewat(1000,
                1000 + TgBackup.JEDA_COBA_KUNCI_MS));
    }

    @Test
    public void retensiPreRestoreMenghitungSetPendamping() throws Exception {
        // Audit 3043: pendamping -wal/-shm dari pre-backup
        // ikut kolam pre-restore sebagai satu set utuh.
        assertTrue(TgBackup.isPreRestore("db-backup-20260101-000000-001-pre.sqlite3"));
        assertTrue(TgBackup.isPreRestore("db-backup-20260101-000000-001-pre.sqlite3-wal"));
        assertTrue(TgBackup.isPreRestore("db-backup-20260101-000000-001-pre.sqlite3-shm"));
        assertFalse(TgBackup.isPreRestore("db-backup-20260101-000000-001.sqlite3-wal"));
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwpre3043").toFile();
        String[] setNama = new String[3];
        for (int i = 0; i < 3; i++) {
            setNama[i] = "db-backup-2026010" + (i + 1) + "-000000-001-pre.sqlite3";
            String[] sufiks = {"", "-wal", "-shm"};
            for (String suf : sufiks) {
                java.io.File f = new java.io.File(dir, setNama[i] + suf);
                f.createNewFile();
                f.setLastModified(100000L + i * 10000L);
            }
        }
        TgBackup.cleanupOldBackups(dir);
        // Audit 3043: dua set terbaru utuh (6 berkas),
        // set tertua hilang semua.
        assertEquals(6, dir.listFiles().length);
        assertFalse(new java.io.File(dir, setNama[0]).exists());
        assertFalse(new java.io.File(dir, setNama[0] + "-wal").exists());
        assertTrue(new java.io.File(dir, setNama[2] + "-wal").exists());
        assertTrue(new java.io.File(dir, setNama[1] + "-shm").exists());
    }

    @Test
    public void retensiMelindungiBackupBaruSaatJamMundur() throws Exception {
        // Audit 3072: backup baru bercap lebih lama dari
        // yang sudah ada (jam STB mundur) tak boleh
        // dihapus cleanup yang dipanggil tepat sesudah
        // pembuatannya.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwpre3072").toFile();
        String[] lama = new String[3];
        for (int i = 0; i < 3; i++) {
            lama[i] = "db-backup-2026010" + (i + 1) + "-000000-001-pre.sqlite3";
            new java.io.File(dir, lama[i]).createNewFile();
        }
        java.io.File baru = new java.io.File(dir,
                "db-backup-20250101-000000-001-pre.sqlite3");
        baru.createNewFile();
        new java.io.File(dir, baru.getName() + "-wal").createNewFile();
        TgBackup.cleanupOldBackups(dir, baru);
        assertTrue(baru.exists());
        assertTrue(new java.io.File(dir, baru.getName() + "-wal").exists());
        // Audit 3072: kolam pre tetap menyimpan 2 set
        // lama terbaru di luar yang dilindungi.
        assertFalse(new java.io.File(dir, lama[0]).exists());
        assertTrue(new java.io.File(dir, lama[2]).exists());
    }

    @Test
    public void cleanupPreTakMengusirBackupRutin() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwretensi").toFile();
        for (int i = 0; i < 10; i++) {
            java.io.File f = new java.io.File(dir, "backup-telegram-" + i + ".zip");
            f.createNewFile();
            f.setLastModified(100000L + i * 5000L);
        }
        for (int i = 0; i < 5; i++) {
            java.io.File f = new java.io.File(dir, "db-backup-1-pre" + i + "-pre.sqlite3");
            f.createNewFile();
            f.setLastModified(900000L + i * 5000L);
        }
        TgBackup.cleanupOldBackups(dir);
        int rutin = 0;
        int pre = 0;
        for (java.io.File f : dir.listFiles()) {
            if (f.getName().startsWith("backup-telegram-")) {
                rutin++;
            }
            if (TgBackup.isPreRestore(f.getName())) {
                pre++;
            }
        }
        assertEquals(10, rutin);
        assertEquals(TgBackup.KEEP_PRE_RESTORE, pre);
    }

    @Test
    public void cleanupOldBackups_tmpCapDepanStabilIkutTerhapus() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwcapdepan").toFile();
        java.io.File tmp = new java.io.File(dir, "backup-telegram-depan.zip.tmp");
        assertTrue(tmp.createNewFile());
        long depan = System.currentTimeMillis() + TgBackup.TMP_BASI_MS + 60_000L;
        assertTrue(tmp.setLastModified(depan));
        TgBackup.cleanupOldBackups(dir);
        assertTrue(tmp.exists());
        TgBackup.cleanupOldBackups(dir);
        assertFalse(tmp.exists());
        dir.delete();
    }

    @Test
    public void capDepanStabil_sapuSelektifSaatPetaPenuh() throws Exception {
        TgBackup.resetCapDepanUntukUji();
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwcap128a").toFile();
        try {
            java.io.File nyata = new java.io.File(dir, "nyata.zip.tmp");
            assertTrue(nyata.createNewFile());
            assertTrue(nyata.setLastModified(1_700_000_000_000L));
            assertFalse(TgBackup.capDepanStabil(nyata));
            for (int i = 0; i < 127; i++) {
                assertFalse(TgBackup.capDepanStabil(new java.io.File(dir, "lenyap-" + i + ".tmp")));
            }
            assertFalse(TgBackup.capDepanStabil(new java.io.File(dir, "pemicu.tmp")));
            assertTrue("entri berkas yang masih ada wajib selamat dari sapuan selektif",
                    TgBackup.capDepanStabil(nyata));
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
    public void capDepanStabil_bersihkanTotalBilaSapuTakMengurangi() throws Exception {
        TgBackup.resetCapDepanUntukUji();
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwcap128b").toFile();
        try {
            java.io.File[] berkas = new java.io.File[128];
            for (int i = 0; i < berkas.length; i++) {
                berkas[i] = new java.io.File(dir, "ada-" + i + ".tmp");
                assertTrue(berkas[i].createNewFile());
                assertTrue(berkas[i].setLastModified(1_700_000_000_000L + i));
                assertFalse(TgBackup.capDepanStabil(berkas[i]));
            }
            assertFalse(TgBackup.capDepanStabil(new java.io.File(dir, "pemicu.tmp")));
            assertFalse("sesudah clear total, berkas lama dianggap penampakan pertama lagi",
                    TgBackup.capDepanStabil(berkas[0]));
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
    public void layakSapuBasi_umurDanBatas() throws Exception {
        // Audit 1114: penentu delete() dua penyapu temp — cabang
        // umur (termasuk batas persis) dan penjaga isFile.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlayak").toFile();
        try {
            long kini = 1_800_000_000_000L;
            java.io.File pas = new java.io.File(dir, "pas.tmp");
            assertTrue(pas.createNewFile());
            assertTrue(pas.setLastModified(kini - TgBackup.UMUR_DEC_TMP_MS));
            assertTrue("umur persis UMUR wajib layak sapu (>=)",
                    TgBackup.layakSapuBasi(pas, kini));
            java.io.File muda = new java.io.File(dir, "muda.tmp");
            assertTrue(muda.createNewFile());
            assertTrue(muda.setLastModified(kini - TgBackup.UMUR_DEC_TMP_MS + 1));
            assertFalse("umur UMUR-1 belum layak",
                    TgBackup.layakSapuBasi(muda, kini));
            java.io.File folder = new java.io.File(dir, "folder.tmp");
            assertTrue(folder.mkdir());
            assertTrue(folder.setLastModified(kini - TgBackup.UMUR_DEC_TMP_MS * 2));
            assertFalse("direktori tak pernah layak (isFile)",
                    TgBackup.layakSapuBasi(folder, kini));
            assertFalse("berkas tak ada tak layak walau stempelnya 0",
                    TgBackup.layakSapuBasi(new java.io.File(dir, "hantu.tmp"), kini));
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
    public void layakSapuBasi_stempelMasaDepanPerluStabil() throws Exception {
        // Audit 1114: cabang masa-depan (jam perangkat melompat) —
        // penampakan pertama menunggu, kedua (cap sama) menyapu;
        // di bawah ambang masa-depan tak layak sama sekali.
        TgBackup.resetCapDepanUntukUji();
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlayakdepan").toFile();
        try {
            long kini = 1_800_000_000_000L;
            java.io.File depan = new java.io.File(dir, "depan.tmp");
            assertTrue(depan.createNewFile());
            assertTrue(depan.setLastModified(kini + TgBackup.UMUR_DEC_TMP_MS));
            assertFalse("penampakan pertama cap masa-depan belum layak",
                    TgBackup.layakSapuBasi(depan, kini));
            assertTrue("cap masa-depan yang stabil layak sapu",
                    TgBackup.layakSapuBasi(depan, kini));
            java.io.File hampir = new java.io.File(dir, "hampir.tmp");
            assertTrue(hampir.createNewFile());
            assertTrue(hampir.setLastModified(kini + TgBackup.UMUR_DEC_TMP_MS - 1));
            assertFalse("masa-depan di bawah ambang tak layak",
                    TgBackup.layakSapuBasi(hampir, kini));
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
    public void parseFilePathTelegram_bentukRespons() {
        // Audit 1115: parser file_path kini pemindai manual (bisa
        // diuji JVM); semantik versi JSONObject dipertahankan.
        // Gerbang "ok" (helper telegramOkBenar) teruji lewat kasus
        // ok:true / ok:false / ok:"true" di bawah ini.
        assertEquals("documents/file_1.zip", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file_id\":\"x\",\"file_path\":\"documents/file_1.zip\"}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":false,\"result\":{\"file_path\":\"documents/file_1.zip\"}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file_id\":\"x\"}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(null));
        assertEquals("", TgBackup.parseFilePathTelegram(""));
        assertEquals("", TgBackup.parseFilePathTelegram("bukan json"));
        assertEquals("documents/file_1.zip", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file_path\":\"documents\\/file_1.zip\"}}"));
        assertEquals("12345", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file_path\":12345}}"));
        assertEquals("documents/file_1.zip", TgBackup.parseFilePathTelegram(
                "{\"ok\":\"true\",\"result\":{\"file_path\":\"documents/file_1.zip\"}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file_path\":null}}"));
    }

    @Test
    public void telegramOkBenar_gerbangOk() {
        // Audit 1115: helper gerbang "ok" — literal true dan string
        // "true" (koersi optBoolean lama); sisanya ditolak.
        assertTrue(TgBackup.telegramOkBenar("{\"ok\":true,\"result\":{}}"));
        assertTrue(TgBackup.telegramOkBenar("{\"ok\":\"true\"}"));
        assertTrue(TgBackup.telegramOkBenar("{ \"ok\" : true }"));
        assertFalse(TgBackup.telegramOkBenar("{\"ok\":false}"));
        assertFalse(TgBackup.telegramOkBenar("{\"ok\":1}"));
        assertFalse(TgBackup.telegramOkBenar("{\"result\":{}}"));
        assertFalse(TgBackup.telegramOkBenar(""));
    }

    @Test
    public void parseFilePathTelegram_cakupanResultDanOk() {
        // Audit 1142: "ok" bersarang tak menimpa "ok" level atas,
        // dan file_path hanya dicari di dalam objek result.
        assertFalse(TgBackup.telegramOkBenar(
                "{\"result\":{\"ok\":true},\"ok\":false}"));
        assertTrue(TgBackup.telegramOkBenar(
                "{\"result\":{\"ok\":false},\"ok\":true}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"file_path\":\"luar.jpg\","
                + "\"result\":{}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{},"
                + "\"sisa\":{\"file_path\":\"luar.jpg\"}}"));
        assertEquals("dalam.jpg", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":"
                + "{\"file_path\":\"dalam.jpg\"},"
                + "\"sisa\":{\"file_path\":\"luar.jpg\"}}"));
        // Escape \\u rusak = parse gagal total (semantik lama).
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":"
                + "{\"file_path\":\"a\\u12xz.jpg\"}}"));
    }

    @Test
    public void kedalamanPada_sadarStringDanSarang() {
        // Audit 1142: kedalaman kunci — level atas 1, bersarang 2,
        // kurung di dalam string tak dihitung.
        String datar = "{\"ok\":true}";
        assertEquals(1, TgBackup.kedalamanPada(datar,
                datar.indexOf("\"ok\"")));
        String sarang = "{\"a\":{\"ok\":1}}";
        assertEquals(2, TgBackup.kedalamanPada(sarang,
                sarang.indexOf("\"ok\"")));
        String diString = "{\"a\":\"{\",\"ok\":1}";
        assertEquals(1, TgBackup.kedalamanPada(diString,
                diString.indexOf("\"ok\"")));
    }

    @Test
    public void parseFilePathTelegram_kedalamanResult() {
        // Audit 1177: hanya anggota LANGSUNG result — yang
        // bersarang di objek/array di dalam result diabaikan,
        // seperti optString org.json lama.
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file\":"
                + "{\"file_path\":\"dalam.jpg\"}}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"photos\":"
                + "[{\"file_path\":\"arr.jpg\"}]}}"));
        assertEquals("", TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"a\":{\"b\":"
                + "{\"file_path\":\"s3.jpg\"}}}}"));
        assertEquals("langsung.jpg",
                TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":{\"file\":"
                + "{\"file_path\":\"dalam.jpg\"},"
                + "\"file_path\":\"langsung.jpg\"}}"));
        assertEquals("langsung.jpg",
                TgBackup.parseFilePathTelegram(
                "{\"ok\":true,\"result\":"
                + "{\"file_path\":\"langsung.jpg\","
                + "\"file\":{\"file_path\":\"dalam.jpg\"}}"
                ));
    }

    @Test
    public void magicDikenal_tigaGenerasi() {
        // Audit 1178: magic backup terenkripsi yang dikenal
        // persis tiga generasi; sisanya ditolak.
        assertTrue(TgBackup.magicDikenal("VWB1"));
        assertTrue(TgBackup.magicDikenal("VWB2"));
        assertTrue(TgBackup.magicDikenal("VWB3"));
        assertFalse(TgBackup.magicDikenal("VWB4"));
        assertFalse(TgBackup.magicDikenal("vwb1"));
        assertFalse(TgBackup.magicDikenal("VWB1 "));
        assertFalse(TgBackup.magicDikenal(""));
        assertFalse(TgBackup.magicDikenal(null));
    }

    @Test
    public void diterimaEntriZip_allowlistPersis() {
        // Audit 1143: keputusan terima/tolak allowlist restore.
        assertTrue(TgBackup.diterimaEntriZip("db.sqlite3"));
        assertTrue(TgBackup.diterimaEntriZip("db.sqlite3-wal"));
        assertTrue(TgBackup.diterimaEntriZip("db.sqlite3-shm"));
        assertTrue(TgBackup.diterimaEntriZip("app-config.json"));
        assertTrue(TgBackup.diterimaEntriZip("tls"));
        assertTrue(TgBackup.diterimaEntriZip("tls/ca.pem"));
        assertTrue(TgBackup.diterimaEntriZip("tls/cert.pem"));
        assertTrue(TgBackup.diterimaEntriZip("tls/key.pem"));
        assertTrue(TgBackup.diterimaEntriZip("tls/ca-key.pem"));
        assertFalse(TgBackup.diterimaEntriZip(""));
        assertFalse(TgBackup.diterimaEntriZip("db.sqlite3.bak"));
        assertFalse(TgBackup.diterimaEntriZip("../db.sqlite3"));
        assertFalse(TgBackup.diterimaEntriZip("a/../db.sqlite3"));
        assertFalse(TgBackup.diterimaEntriZip("tls/evil.pem"));
        assertFalse(TgBackup.diterimaEntriZip("tls/ca.pemx"));
        assertFalse(TgBackup.diterimaEntriZip("app-config.json2"));
        assertFalse(TgBackup.diterimaEntriZip("x:db.sqlite3"));
        assertFalse(TgBackup.diterimaEntriZip("DB.SQLITE3"));
        assertFalse(TgBackup.diterimaEntriZip("/db.sqlite3"));
        // Audit 1461: lampiran, kiriman, kunci RSA sesi.
        assertTrue(TgBackup.diterimaEntriZip("rsa_key.pem"));
        assertTrue(TgBackup.diterimaEntriZip("rsa_key.der"));
        assertTrue(TgBackup.diterimaEntriZip("attachments/abc/file.pdf"));
        assertTrue(TgBackup.diterimaEntriZip("sends/xyz"));
        // Audit 3746: entri direktori akar folder kosong
        // kini diterima (backup menulisnya).
        assertTrue(TgBackup.diterimaEntriZip("attachments/"));
        assertTrue(TgBackup.diterimaEntriZip("sends/"));
        assertFalse(TgBackup.diterimaEntriZip("attachments/../db.sqlite3"));
        assertFalse(TgBackup.diterimaEntriZip("attachmentsx/file"));
        assertFalse(TgBackup.diterimaEntriZip("rsa_key.pem.bak"));
    }

    @Test
    public void folderKosongDanAliasMasukZipAudit3746()
            throws Exception {
        // Audit 3746: folder lampiran kosong masuk zip
        // sebagai entri direktori dan berkas lewat alias
        // symlink internal bernama aliasnya, bukan lokasi
        // nyatanya.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwzip3746").toFile();
        java.io.File alias = new java.io.File(akar,
                "attachments/alias");
        try {
            java.io.File att = new java.io.File(akar, "attachments");
            org.junit.Assert.assertTrue(new java.io.File(att,
                    "kosong").mkdirs());
            java.io.File nyata = new java.io.File(att, "nyata");
            org.junit.Assert.assertTrue(nyata.mkdirs());
            java.nio.file.Files.write(new java.io.File(nyata,
                    "f.bin").toPath(),
                    "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            boolean adaAlias = true;
            try {
                java.nio.file.Files.createSymbolicLink(
                        alias.toPath(), nyata.toPath());
            } catch (Exception e) {
                adaAlias = false;
            }
            java.io.ByteArrayOutputStream bos =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos =
                    new java.util.zip.ZipOutputStream(bos);
            TgBackup.tambahFolderZip(zos, new byte[64], att,
                    "attachments");
            zos.close();
            java.util.List<String> nama = new java.util.ArrayList<>();
            java.util.zip.ZipInputStream zis =
                    new java.util.zip.ZipInputStream(
                            new java.io.ByteArrayInputStream(
                                    bos.toByteArray()));
            java.util.zip.ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                nama.add(e.getName());
            }
            assertTrue(nama.contains("attachments/"));
            assertTrue(nama.contains("attachments/kosong/"));
            // Audit 3746: dedup kanonik, isi nyata/alias sekali,
            // Audit 3746: bernama jalur penjelajahan yang menang.
            int isi = 0;
            for (String n : nama) {
                if (n.endsWith("/f.bin")) {
                    isi++;
                    assertTrue(n.equals("attachments/nyata/f.bin")
                            || n.equals("attachments/alias/f.bin"));
                }
            }
            assertEquals(1, isi);
            assertTrue(TgBackup.diterimaEntriZip("attachments/"));
            assertTrue(TgBackup.bolehTulisRestore("sends/"));
            assertEquals("sub/f.bin", TgBackup.relLeksikal(att,
                    new java.io.File(att, "sub/f.bin")));
            assertNull(TgBackup.relLeksikal(att,
                    new java.io.File(akar, "lain/f.bin")));
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(alias.toPath());
            } catch (Exception ignored) {
            }
            hapusPohonUji(akar);
        }
    }

    @Test
    public void tambahFolderZip_rekursifTerurut() throws Exception {
        // Audit 1461: isi folder lampiran masuk zip rekursif
        // dengan nama relatif yang benar dan urutan tetap.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwzip").toFile();
        try {
            java.io.File att = new java.io.File(akar, "attachments");
            java.io.File sub = new java.io.File(att, "sub");
            org.junit.Assert.assertTrue(sub.mkdirs());
            java.nio.file.Files.write(new java.io.File(att, "b.txt").toPath(),
                    "B".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new java.io.File(sub, "a.txt").toPath(),
                    "A".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.io.ByteArrayOutputStream bos =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos =
                    new java.util.zip.ZipOutputStream(bos);
            TgBackup.tambahFolderZip(zos, new byte[64], att, "attachments");
            zos.close();
            java.util.List<String> nama = new java.util.ArrayList<>();
            java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                    new java.io.ByteArrayInputStream(bos.toByteArray()));
            java.util.zip.ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                nama.add(e.getName());
            }
            // Audit 3746: entri direktori akar + subfolder
            // ikut zip agar folder kosong tak hilang.
            org.junit.Assert.assertEquals(java.util.Arrays.asList(
                    "attachments/", "attachments/b.txt",
                    "attachments/sub/", "attachments/sub/a.txt"),
                    nama);
        } finally {
            hapusPohonUji(akar);
        }
    }

    @Test
    public void tambahFolderZip_akarSymlinkKeluarTakDitambahAudit3390()
            throws Exception {
        // Audit 3390: akar sendiri symlink ke luar - penjaga berbasis
        // kanon akar dulu meloloskan seluruh sub-pohon luar (laten:
        // pemanggil produksi selalu memakai snapshot, kelas #3265).
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "vwzipakar3390").toFile();
        java.io.File luar = java.nio.file.Files.createTempDirectory(
                "vwzipakar3390luar").toFile();
        java.io.File taut = new java.io.File(dir, "attachments");
        try {
            java.nio.file.Files.write(new java.io.File(luar, "f.bin").toPath(),
                    "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try {
                java.nio.file.Files.createSymbolicLink(
                        taut.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            java.io.ByteArrayOutputStream bos =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos =
                    new java.util.zip.ZipOutputStream(bos);
            TgBackup.tambahFolderZip(zos, new byte[64], taut, "attachments");
            zos.close();
            java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                    new java.io.ByteArrayInputStream(bos.toByteArray()));
            assertNull(zis.getNextEntry());
            // Audit 3390: kontrol - akar direktori biasa tetap ditambah.
            java.io.File biasa = new java.io.File(dir, "sends");
            org.junit.Assert.assertTrue(biasa.mkdirs());
            java.nio.file.Files.write(new java.io.File(biasa, "g.bin").toPath(),
                    "g".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.io.ByteArrayOutputStream bos2 =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos2 =
                    new java.util.zip.ZipOutputStream(bos2);
            TgBackup.tambahFolderZip(zos2, new byte[64], biasa, "sends");
            zos2.close();
            java.util.zip.ZipInputStream zis2 = new java.util.zip.ZipInputStream(
                    new java.io.ByteArrayInputStream(bos2.toByteArray()));
            assertEquals("sends/", zis2.getNextEntry().getName());
            assertEquals("sends/g.bin", zis2.getNextEntry().getName());
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(taut.toPath());
            } catch (Exception ignored) {
            }
            hapusPohonUji(dir);
            hapusPohonUji(luar);
        }
    }

    @Test
    public void kumpulkanBerkasZip_lewatiBatasEntriLempar() throws Exception {
        // Audit 3024: cap ditegakkan saat mengumpulkan.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwkumpulcap").toFile();
        try {
            for (int i = 0; i <= Util.BATAS_JUMLAH_ENTRI; i++) {
                new java.io.File(akar, "f" + i + ".bin").createNewFile();
            }
            java.util.List<java.io.File> ke = new java.util.ArrayList<>();
            boolean lempar = false;
            try {
                TgBackup.kumpulkanBerkasZip(akar, ke);
            } catch (java.io.IOException e) {
                lempar = true;
            }
            org.junit.Assert.assertTrue(lempar);
            org.junit.Assert.assertTrue(ke.size()
                    <= Util.BATAS_JUMLAH_ENTRI);
        } finally {
            hapusPohonUji(akar);
        }
    }

    @Test
    public void kumpulkanBerkasZip_hanyaBerkasRekursif() throws Exception {
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwkumpul").toFile();
        try {
            java.io.File sub = new java.io.File(akar, "sub");
            org.junit.Assert.assertTrue(sub.mkdirs());
            org.junit.Assert.assertTrue(
                    new java.io.File(akar, "kosong").mkdirs());
            java.nio.file.Files.write(new java.io.File(akar, "satu.txt").toPath(),
                    "1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new java.io.File(sub, "dua.txt").toPath(),
                    "2".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.List<java.io.File> ke = new java.util.ArrayList<>();
            TgBackup.kumpulkanBerkasZip(akar, ke);
            org.junit.Assert.assertEquals(2, ke.size());
        } finally {
            hapusPohonUji(akar);
        }
    }

    @Test
    public void kumpulkanBerkasZip_siklusSymlinkBerhenti() throws Exception {
        // Audit 1513: symlink direktori yang menunjuk induknya
        // sendiri tak boleh membuat pengumpulan berputar selamanya.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwkumpulputar").toFile();
        java.io.File putar = new java.io.File(akar, "putar");
        try {
            java.nio.file.Files.write(new java.io.File(akar, "satu.txt").toPath(),
                    "1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try {
                java.nio.file.Files.createSymbolicLink(putar.toPath(),
                        akar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            java.util.List<java.io.File> ke = new java.util.ArrayList<>();
            TgBackup.kumpulkanBerkasZip(akar, ke);
            org.junit.Assert.assertEquals(1, ke.size());
            org.junit.Assert.assertEquals("satu.txt", ke.get(0).getName());
        } finally {
            // Putus symlink dulu agar pembersihan tak ikut berputar.
            try {
                java.nio.file.Files.deleteIfExists(putar.toPath());
            } catch (Exception ignored) {
            }
            hapusPohonUji(akar);
        }
    }

    private static void hapusPohonUji(java.io.File f) {
        if (f == null) {
            return;
        }
        java.io.File[] anak = f.listFiles();
        if (anak != null) {
            for (java.io.File a : anak) {
                hapusPohonUji(a);
            }
        }
        f.delete();
    }

    @Test
    public void bolehTulisRestore_lampiranDanRsa() {
        // Audit 1461: sisi tulis restore menerima cakupan yang
        // sama dengan sisi terima zip.
        assertTrue(TgBackup.bolehTulisRestore("attachments/a/b.bin"));
        assertTrue(TgBackup.bolehTulisRestore("sends/x"));
        assertTrue(TgBackup.bolehTulisRestore("rsa_key.pem"));
        assertTrue(TgBackup.bolehTulisRestore("rsa_key.der"));
        // Audit 3746: entri direktori akar diterima tulis;
        // bentuk berkas tanpa garis miring tetap ditolak.
        assertTrue(TgBackup.bolehTulisRestore("attachments/"));
        assertTrue(TgBackup.bolehTulisRestore("sends/"));
        assertFalse(TgBackup.bolehTulisRestore("attachments"));
        assertFalse(TgBackup.bolehTulisRestore("lainnya.txt"));
        assertFalse(TgBackup.bolehTulisRestore(null));
        // Audit 1538: akhiran staging internal tak pernah
        // nama isi yang sah.
        assertFalse(TgBackup.bolehTulisRestore(
                "attachments/a/b.bin.restore-tmp"));
        assertFalse(TgBackup.bolehTulisRestore(
                "rsa_key.pem.restore-tmp"));
        assertFalse(TgBackup.bolehTulisRestore(
                "sends/x.restore-tmp"));
        assertFalse(TgBackup.bolehTulisRestore(
                "tls/ca.pem.restore-tmp"));
        assertFalse(TgBackup.bolehTulisRestore(
                "db.sqlite3.restore-tmp"));
        // Audit 1555: akhiran sisa swap .bak juga bukan
        // nama isi yang sah.
        assertFalse(TgBackup.bolehTulisRestore(
                "attachments/a/b.bin.bak"));
        assertFalse(TgBackup.bolehTulisRestore(
                "rsa_key.pem.bak"));
        assertFalse(TgBackup.bolehTulisRestore(
                "sends/x.bak"));
    }

    @Test
    public void kumpulkanBerkasZip_lewatiBakDanStaging() throws Exception {
        // Audit 1555: sisa swap .bak (dan staging
        // .restore-tmp) tak ikut ter-backup.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwkumpulbak").toFile();
        try {
            java.io.File sub = new java.io.File(akar, "sub");
            org.junit.Assert.assertTrue(sub.mkdirs());
            java.nio.file.Files.write(new java.io.File(akar, "satu.txt").toPath(),
                    "1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new java.io.File(akar, "sisa.bak").toPath(),
                    "2".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new java.io.File(sub, "tiga.bak").toPath(),
                    "3".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new java.io.File(sub, "empat.txt.restore-tmp").toPath(),
                    "4".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.List<java.io.File> ke = new java.util.ArrayList<>();
            TgBackup.kumpulkanBerkasZip(akar, ke);
            org.junit.Assert.assertEquals(1, ke.size());
            org.junit.Assert.assertEquals("satu.txt", ke.get(0).getName());
        } finally {
            hapusPohonUji(akar);
        }
    }

    @Test
    public void namaStagingLampiran_petaNama() {
        // Audit 1510: entri 1461 masuk skema staging; nama lain
        // (termasuk db dan tls yang punya staging sendiri) null.
        assertEquals("rsa_key.pem.restore-tmp",
                TgBackup.namaStagingLampiran("rsa_key.pem"));
        assertEquals("rsa_key.der.restore-tmp",
                TgBackup.namaStagingLampiran("rsa_key.der"));
        assertEquals("attachments/a/b.bin.restore-tmp",
                TgBackup.namaStagingLampiran("attachments/a/b.bin"));
        assertEquals("sends/x.restore-tmp",
                TgBackup.namaStagingLampiran("sends/x"));
        assertNull(TgBackup.namaStagingLampiran("attachments/"));
        assertNull(TgBackup.namaStagingLampiran("sends/"));
        assertNull(TgBackup.namaStagingLampiran("db.sqlite3"));
        assertNull(TgBackup.namaStagingLampiran("tls/ca.pem"));
        assertNull(TgBackup.namaStagingLampiran("lainnya.txt"));
        assertNull(TgBackup.namaStagingLampiran(null));
    }

    @Test
    public void stagingLampiran_pasangDanHapus() throws Exception {
        // Audit 1510: berkas akhir tak berubah sebelum dipasang;
        // hapus staging membuang staging saja.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwstaginglamp").toFile();
        try {
            java.util.List<String> daftar = java.util.Arrays.asList(
                    "rsa_key.pem", "attachments/u/f.bin");
            java.io.File rsaFinal = new java.io.File(dir, "rsa_key.pem");
            java.io.File rsaStaging = new java.io.File(dir,
                    "rsa_key.pem.restore-tmp");
            java.io.File lampFinal = new java.io.File(dir,
                    "attachments/u/f.bin");
            java.io.File lampStaging = new java.io.File(dir,
                    "attachments/u/f.bin.restore-tmp");
            lampFinal.getParentFile().mkdirs();
            java.nio.file.Files.write(rsaFinal.toPath(),
                    "lama".getBytes("UTF-8"));
            java.nio.file.Files.write(rsaStaging.toPath(),
                    "baru".getBytes("UTF-8"));
            java.nio.file.Files.write(lampStaging.toPath(),
                    "isi".getBytes("UTF-8"));
            TgBackup.hapusStagingLampiran(dir, daftar);
            assertFalse(rsaStaging.exists());
            assertFalse(lampStaging.exists());
            assertEquals("lama", new String(java.nio.file.Files
                    .readAllBytes(rsaFinal.toPath()), "UTF-8"));
            assertFalse(lampFinal.exists());
            java.nio.file.Files.write(rsaStaging.toPath(),
                    "baru".getBytes("UTF-8"));
            java.nio.file.Files.write(lampStaging.toPath(),
                    "isi".getBytes("UTF-8"));
            TgBackup.pasangLampiranRestore(dir, daftar);
            assertEquals("baru", new String(java.nio.file.Files
                    .readAllBytes(rsaFinal.toPath()), "UTF-8"));
            assertEquals("isi", new String(java.nio.file.Files
                    .readAllBytes(lampFinal.toPath()), "UTF-8"));
            assertFalse(rsaStaging.exists());
            assertFalse(lampStaging.exists());
        } finally {
            hapusPohonUji(dir);
        }
    }

    @Test
    public void stagingLampiranYatim_tersapuLegitBertahan()
            throws Exception {
        // Audit 1530: sisa staging dari restore yang terbunuh
        // dibersihkan sapuan awal restore; berkas sah dengan
        // nama akhir yang sama tak disentuh.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwstagingyatim").toFile();
        try {
            java.io.File lampDir = new java.io.File(dir,
                    "attachments/u1");
            org.junit.Assert.assertTrue(lampDir.mkdirs());
            java.io.File sendsDir = new java.io.File(dir, "sends/s1");
            org.junit.Assert.assertTrue(sendsDir.mkdirs());
            java.io.File[] staging = {
                new java.io.File(dir, "rsa_key.pem.restore-tmp"),
                new java.io.File(dir, "rsa_key.der.restore-tmp"),
                new java.io.File(lampDir, "f.bin.restore-tmp"),
                new java.io.File(sendsDir, "x.restore-tmp")};
            java.io.File[] legit = {
                new java.io.File(dir, "rsa_key.pem"),
                new java.io.File(lampDir, "f.bin"),
                new java.io.File(sendsDir, "x")};
            for (java.io.File f : staging) {
                java.nio.file.Files.write(f.toPath(),
                        "s".getBytes("UTF-8"));
            }
            for (java.io.File f : legit) {
                java.nio.file.Files.write(f.toPath(),
                        "l".getBytes("UTF-8"));
            }
            TgBackup.hapusStagingLampiranYatim(dir);
            for (java.io.File f : staging) {
                assertFalse(f.exists());
            }
            for (java.io.File f : legit) {
                assertTrue(f.exists());
            }
            // Pekerja rekursifnya langsung juga (nama teruji).
            java.nio.file.Files.write(staging[2].toPath(),
                    "s".getBytes("UTF-8"));
            TgBackup.sapuStagingYatim(
                    new java.io.File(dir, "attachments"),
                    new java.util.HashSet<String>());
            assertFalse(staging[2].exists());
        } finally {
            hapusPohonUji(dir);
        }
    }

    @Test
    public void stagingLampiranYatim_symlinkKeluarTakDiikuti()
            throws Exception {
        // Audit 1536: symlink direktori di pohon lampiran yang
        // menunjuk ke LUAR folder data tak boleh membuat
        // sapuan menghapus berkas di folder tujuan.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwstagingtaut").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwstagingluar").toFile();
        try {
            java.io.File korban = new java.io.File(luar,
                    "korban.restore-tmp");
            java.nio.file.Files.write(korban.toPath(),
                    "k".getBytes("UTF-8"));
            java.io.File lamp = new java.io.File(dir, "attachments");
            org.junit.Assert.assertTrue(lamp.mkdirs());
            java.io.File dalam = new java.io.File(lamp,
                    "sisa.restore-tmp");
            java.nio.file.Files.write(dalam.toPath(),
                    "d".getBytes("UTF-8"));
            java.io.File taut = new java.io.File(lamp, "tautan");
            try {
                java.nio.file.Files.createSymbolicLink(
                        taut.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            TgBackup.hapusStagingLampiranYatim(dir);
            assertFalse(dalam.exists());
            assertTrue(korban.exists());
            // Pekerja dalamnya langsung juga (nama teruji).
            TgBackup.sapuStagingYatimDalam(lamp,
                    lamp.getCanonicalPath(),
                    new java.util.HashSet<String>());
            assertTrue(korban.exists());
        } finally {
            hapusPohonUji(dir);
            hapusPohonUji(luar);
        }
    }

    @Test
    public void sapuStagingYatim_akarSymlinkKeluarTakDisapuAudit3390()
            throws Exception {
        // Audit 3390: akar sendiri symlink ke luar - sapuan dulu
        // menghapus *.restore-tmp di pohon luar tiap awal restore.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwstagingakar3390").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwstagingakar3390luar").toFile();
        java.io.File lamp = new java.io.File(dir, "attachments");
        try {
            java.io.File korban = new java.io.File(luar,
                    "korban.restore-tmp");
            java.nio.file.Files.write(korban.toPath(),
                    "k".getBytes("UTF-8"));
            try {
                java.nio.file.Files.createSymbolicLink(
                        lamp.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            TgBackup.sapuStagingYatim(lamp,
                    new java.util.HashSet<String>());
            assertTrue(korban.exists());
            // Audit 3390: kontrol - akar direktori biasa tetap disapu.
            java.io.File biasa = new java.io.File(dir, "sends");
            org.junit.Assert.assertTrue(biasa.mkdirs());
            java.io.File dalam = new java.io.File(biasa,
                    "sisa.restore-tmp");
            java.nio.file.Files.write(dalam.toPath(),
                    "d".getBytes("UTF-8"));
            TgBackup.sapuStagingYatim(biasa,
                    new java.util.HashSet<String>());
            assertFalse(dalam.exists());
            assertTrue(korban.exists());
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(lamp.toPath());
            } catch (Exception ignored) {
            }
            hapusPohonUji(dir);
            hapusPohonUji(luar);
        }
    }

    @Test
    public void kumpulkanBerkasZip_lewatiStagingRestoreTmp()
            throws Exception {
        // Audit 1530: berkas staging tak ikut terkumpul ke
        // backup berikutnya.
        java.io.File akar = java.nio.file.Files.createTempDirectory(
                "vwkumpulstaging").toFile();
        try {
            java.nio.file.Files.write(new java.io.File(akar,
                    "sah.txt").toPath(), "1".getBytes("UTF-8"));
            java.nio.file.Files.write(new java.io.File(akar,
                    "sisa.restore-tmp").toPath(), "2".getBytes("UTF-8"));
            java.util.List<java.io.File> ke = new java.util.ArrayList<>();
            TgBackup.kumpulkanBerkasZip(akar, ke);
            org.junit.Assert.assertEquals(1, ke.size());
            org.junit.Assert.assertEquals("sah.txt",
                    ke.get(0).getName());
        } finally {
            hapusPohonUji(akar);
        }
    }

    @Test
    public void pasangLampiranRestore_gagalSatuLainTetapTerpasang()
            throws Exception {
        // Audit 1531: satu entri yang gagal dipasang tak
        // menghentikan entri lain, namanya dilaporkan, dan
        // staging-nya dibiarkan (tak dibuang).
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwpasangsebagian").toFile();
        try {
            java.util.List<String> daftar = java.util.Arrays.asList(
                    "attachments/u1/f.bin", "attachments/u2",
                    "attachments/u3/f.bin");
            // Entri tengah dibuat mustahil terpasang: nama
            // akhirnya direktori berisi, dan nama .bak-nya
            // juga direktori berisi, jadi gantiAtomik melempar
            // di langkah pencadangan.
            java.io.File tengah = new java.io.File(dir,
                    "attachments/u2");
            org.junit.Assert.assertTrue(tengah.mkdirs());
            java.nio.file.Files.write(new java.io.File(tengah,
                    "pengisi").toPath(), "x".getBytes("UTF-8"));
            java.io.File bakTengah = new java.io.File(dir,
                    "attachments/u2.bak");
            org.junit.Assert.assertTrue(bakTengah.mkdirs());
            java.nio.file.Files.write(new java.io.File(bakTengah,
                    "pengisi").toPath(), "x".getBytes("UTF-8"));
            for (String nama : daftar) {
                java.io.File stg = new java.io.File(dir,
                        TgBackup.namaStagingLampiran(nama));
                stg.getParentFile().mkdirs();
                java.nio.file.Files.write(stg.toPath(),
                        ("isi-" + nama).getBytes("UTF-8"));
            }
            java.util.List<String> gagal =
                    TgBackup.pasangLampiranRestore(dir, daftar);
            org.junit.Assert.assertEquals(
                    java.util.Collections.singletonList(
                            "attachments/u2"), gagal);
            org.junit.Assert.assertEquals("isi-attachments/u1/f.bin",
                    new String(java.nio.file.Files.readAllBytes(
                            new java.io.File(dir,
                                    "attachments/u1/f.bin").toPath()),
                            "UTF-8"));
            org.junit.Assert.assertEquals("isi-attachments/u3/f.bin",
                    new String(java.nio.file.Files.readAllBytes(
                            new java.io.File(dir,
                                    "attachments/u3/f.bin").toPath()),
                            "UTF-8"));
            assertTrue(new java.io.File(dir,
                    "attachments/u2.restore-tmp").exists());
        } finally {
            hapusPohonUji(dir);
        }
    }

    @Test
    public void cleanupOldBackups_nolAman() throws Exception {
        TgBackup.cleanupOldBackups(null);
        java.io.File takAda = new java.io.File("/jalan/tak/ada/vw-uji-nol");
        TgBackup.cleanupOldBackups(takAda);
        org.junit.Assert.assertFalse(takAda.exists());
        java.io.File kosong = java.nio.file.Files.createTempDirectory("vwcleanupnol").toFile();
        try {
            TgBackup.cleanupOldBackups(kosong);
            org.junit.Assert.assertTrue(kosong.isDirectory());
            org.junit.Assert.assertEquals(0, kosong.list().length);
        } finally {
            kosong.delete();
        }
    }

    @Test
    public void cleanupOldBackups_buangEncTerpotongDanTmpBasi() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwretensienc").toFile();

        File asli = java.nio.file.Files.createTempFile("vwdata", ".bin").toFile();
        java.nio.file.Files.write(asli.toPath(), "isi vault".getBytes(
                java.nio.charset.StandardCharsets.UTF_8));
        File sehat = new File(dir, "backup-telegram-1.zip.enc");
        TgBackup.encryptFile(asli, sehat, "katasandi");
        asli.delete();

        File potong = new File(dir, "backup-telegram-2.zip.enc");
        try (FileOutputStream o = new FileOutputStream(potong)) {
            o.write(TgBackup.ENC_MAGIC_V3.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            o.write(new byte[]{1, 2, 3});
        }
        potong.setLastModified(System.currentTimeMillis());

        File kosong = new File(dir, "backup-telegram-3.zip.enc");
        assertTrue(kosong.createNewFile());

        File tmpBasi = new File(dir, "backup-telegram-4.zip.enc.tmp");
        assertTrue(tmpBasi.createNewFile());
        tmpBasi.setLastModified(System.currentTimeMillis()
                - TgBackup.TMP_BASI_MS - 60000L);
        File tmpBaru = new File(dir, "backup-telegram-5.zip.enc.tmp");
        assertTrue(tmpBaru.createNewFile());
        tmpBaru.setLastModified(System.currentTimeMillis());

        TgBackup.cleanupOldBackups(dir);

        assertTrue("backup sehat tak boleh terhapus", sehat.isFile());
        assertFalse("enc terpotong harus dibuang", potong.exists());
        assertFalse("enc kosong harus dibuang", kosong.exists());
        assertFalse("tmp basi harus dibuang", tmpBasi.exists());
        assertTrue("tmp baru (sedang ditulis) harus dipertahankan", tmpBaru.isFile());
    }

    @Test
    public void encTerpotongHanyaUntukBerkasPendek() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwencpotong").toFile();
        assertFalse(TgBackup.encTerpotong(null));
        assertFalse(TgBackup.encTerpotong(new File(dir, "bukan-enc.zip")));
        File pendek = new File(dir, "a.enc");
        java.nio.file.Files.write(pendek.toPath(), "VWB3".getBytes(
                java.nio.charset.StandardCharsets.US_ASCII));
        assertTrue(TgBackup.encTerpotong(pendek));

        File pas = new File(dir, "b.enc");
        byte[] isi = new byte[TgBackup.panjangMinimumEnc(TgBackup.ENC_MAGIC_V3)];
        System.arraycopy(TgBackup.ENC_MAGIC_V3.getBytes(
                java.nio.charset.StandardCharsets.US_ASCII), 0, isi, 0, 4);
        java.nio.file.Files.write(pas.toPath(), isi);
        assertFalse(TgBackup.encTerpotong(pas));
        assertTrue(TgBackup.panjangMinimumEnc(TgBackup.ENC_MAGIC_V3)
                > TgBackup.panjangMinimumEnc("VWB1"));
        assertEquals(-1, TgBackup.panjangMinimumEnc("ZZZZ"));
        assertEquals(-1, TgBackup.panjangMinimumEnc(null));
    }

    @Test
    public void isFileBackupAbaikanTmpDanNol() {
        assertFalse(TgBackup.isFileBackup(null));
        assertFalse(TgBackup.isFileBackup("backup-telegram-1.zip.enc.tmp"));
        assertTrue(TgBackup.isFileBackup("backup-telegram-1.zip.enc"));
        assertTrue(TgBackup.isFileBackup("db-backup-1-pre.sqlite3"));
    }

    @Test
    public void encryptFileTakSisakanTmp() throws Exception {
        File asli = java.nio.file.Files.createTempFile("vwdata", ".bin").toFile();
        java.nio.file.Files.write(asli.toPath(), "isi".getBytes(
                java.nio.charset.StandardCharsets.UTF_8));
        File enc = new File(asli.getParentFile(), "vwenc-" + System.nanoTime() + ".enc");
        try {
            TgBackup.encryptFile(asli, enc, "katasandi");
            assertTrue(enc.isFile());

            assertFalse(new File(enc.getAbsolutePath() + ".tmp").exists());
        } finally {
            asli.delete();
            enc.delete();
        }
    }

    @Test
    public void filePathTelegram_tolakTraversal() {
        assertTrue(TgBackup.filePathTelegramAman("documents/backup-telegram-abc.zip"));
        assertTrue(TgBackup.filePathTelegramAman("f/1.zip"));
        assertFalse(TgBackup.filePathTelegramAman("../../etc/passwd"));
        assertFalse(TgBackup.filePathTelegramAman("/absolut.zip"));
        assertFalse(TgBackup.filePathTelegramAman("a\\b.zip"));
        assertFalse(TgBackup.filePathTelegramAman(""));
        assertFalse(TgBackup.filePathTelegramAman(null));
        assertFalse(TgBackup.filePathTelegramAman("documents/f.zip?x=1"));
        assertFalse(TgBackup.filePathTelegramAman("documents/f.zip#frag"));
        assertFalse(TgBackup.filePathTelegramAman("documents/f%20.zip"));
        assertFalse(TgBackup.filePathTelegramAman("documents/a:b.zip"));
        assertTrue(TgBackup.filePathTelegramAman("photos/file_2.jpg"));
    }

    @Test
    public void sanitasiNamaFile_tolakKutipCrlf() {
        assertEquals("backup.zip", TgBackup.sanitasiNamaFile(null));
        assertEquals("backup.zip", TgBackup.sanitasiNamaFile(""));
        assertEquals("db-backup.zip", TgBackup.sanitasiNamaFile("db-backup.zip"));
        assertEquals("evil.zip", TgBackup.sanitasiNamaFile("a/b/../evil.zip"));
        String licik = "a\".txt\"\r\n";
        String bersih = TgBackup.sanitasiNamaFile(licik);
        assertFalse(bersih.contains("\""));
        assertFalse(bersih.contains("\r"));
        assertFalse(bersih.contains("\n"));
    }

    @Test
    public void sanitasiNamaFile_takBelahEmoji() {
        StringBuilder sb = new StringBuilder("xxx").append("\uD83D\uDE00");
        for (int i = 0; i < 119; i++) {
            sb.append('y');
        }
        String r = TgBackup.sanitasiNamaFile(sb.toString());
        assertEquals(119, r.length());
        for (int i = 0; i < r.length(); i++) {
            assertFalse(Character.isLowSurrogate(r.charAt(i))
                    && (i == 0 || !Character.isHighSurrogate(r.charAt(i - 1))));
        }
    }

    @Test
    public void fileSizeDariRespons_bacaAngkaAman() {
        assertEquals(12345L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_path\":\"d/f.zip\",\"file_size\":12345}}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons("{\"ok\":true}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons(null));

        assertEquals(12345L, TgBackup.fileSizeDariRespons("{\"ok\" : true, \"result\" : {\"file_path\" : \"d/f.zip\", \"file_size\" : 12345}}"));
        assertEquals(99L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_size\":99}}"));
        assertEquals(7L, TgBackup.fileSizeDariRespons("{\"file_size\"\n:\n7}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_size2\":99}}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_size\":}}"));
        // Audit 980: file_size bertipe string kini terbaca (dulu -1
        // sehingga gerbang 20 MB gugur); string bukan angka tetap -1.
        assertEquals(12345L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_size\":\"12345\"}}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"file_size\":\"abc\"}}"));
        assertEquals(-1L, TgBackup.fileSizeDariRespons("bukan json"));
    }

    // Audit 3432: kontrak first-match fileSizeDariRespons -
    // pemindai manual mengambil kemunculan "file_size" PERTAMA
    // di seluruh body tanpa memperhatikan kedalaman. Bentuk
    // bersarang (file_size di dalam thumb) tak terjangkau lewat
    // satu-satunya pemanggil hari ini (respons getFile Telegram
    // hanya punya satu file_size) - ini tes pendokumentasi
    // kontrak, bukan celah yang sedang terbuka; perilaku pemindai
    // SENGAJA tak diubah.
    @Test
    public void fileSizeDariRespons_firstMatchBersarangAudit3432() {
        assertEquals(99L, TgBackup.fileSizeDariRespons("{\"ok\":true,\"result\":{\"thumb\":{\"file_size\":99},\"file_path\":\"d/f.zip\",\"file_size\":12345}}"));
        assertEquals(7L, TgBackup.fileSizeDariRespons("{\"file_size\":7}"));
    }

    @Test
    public void encryptFile_hapusParsialSaatGagal() {
        java.io.File hilang = new java.io.File("/tidak/ada/masuk.bin");
        java.io.File keluar = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-enc-gagal-" + System.nanoTime() + ".enc");
        try {
            TgBackup.encryptFile(hilang, keluar, "rahasia");
            org.junit.Assert.fail("wajib lempar bila masukan tak ada");
        } catch (Exception diharapkan) {
        }
        assertFalse(keluar.exists());
    }

    private static void tulisTerenkripsiManual(java.io.File keluar, String magic,
            int iter, String pass, boolean sha256, byte[] data) throws Exception {
        java.security.SecureRandom acak = new java.security.SecureRandom();
        byte[] salt = new byte[16];
        acak.nextBytes(salt);
        byte[] iv = new byte[12];
        acak.nextBytes(iv);
        byte[] kunci;
        int it = iter > 0 ? iter : 100000;
        javax.crypto.spec.PBEKeySpec spec = new javax.crypto.spec.PBEKeySpec(
                pass.toCharArray(), salt, it, 256);
        try {
            kunci = javax.crypto.SecretKeyFactory.getInstance(
                    sha256 ? "PBKDF2WithHmacSHA256" : "PBKDF2WithHmacSHA1")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
        if (iter > 0 && "VWB3".equals(magic)) {

            byte[] manual = com.tasirin.vaultwardenhost.PinCrypto
                    .pbkdf2Manual(pass, salt, iter);
            org.junit.Assert.assertArrayEquals(kunci, manual);
            kunci = manual;
        }
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(
                kunci, "AES"), new javax.crypto.spec.GCMParameterSpec(128, iv));
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(keluar)) {
            o.write(magic.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            if ("VWB3".equals(magic)) {
                o.write(new byte[]{(byte) (it >>> 24), (byte) (it >>> 16),
                        (byte) (it >>> 8), (byte) it});
            }
            o.write(salt);
            o.write(iv);
            o.write(c.doFinal(data));
        }
    }

    @Test
    public void vwb3_iterasiRinganLintasPerangkat() throws Exception {

        java.io.File enc = java.io.File.createTempFile("vw-v3ringan", ".enc");
        java.io.File pulih = new java.io.File(enc.getParentFile(),
                "vw-v3pulih-" + System.nanoTime() + ".bin");
        byte[] data = "backup dari stb lama".getBytes(
                java.nio.charset.StandardCharsets.UTF_8);
        try {
            tulisTerenkripsiManual(enc, "VWB3", 30000, "katasandi", true, data);
            assertEquals(TgBackup.ENC_MAGIC_V3, TgBackup.magicEnkripsi(enc));
            assertTrue(TgBackup.isEncrypted(enc));
            TgBackup.decryptFile(enc, pulih, "katasandi");
            org.junit.Assert.assertArrayEquals(data,
                    java.nio.file.Files.readAllBytes(pulih.toPath()));
        } finally {
            enc.delete();
            pulih.delete();
        }
    }

    @Test
    public void vwb3_iterasiRaksasaDitolakFailClosed() throws Exception {

        java.io.File enc = java.io.File.createTempFile("vw-v3jahat", ".enc");
        java.io.File pulih = new java.io.File(enc.getParentFile(),
                "vw-v3jahatpulih-" + System.nanoTime() + ".bin");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(enc)) {
            o.write("VWB3".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            o.write(new byte[]{0, 15, 66, 64});
            byte[] isi = new byte[28];
            new java.security.SecureRandom().nextBytes(isi);
            o.write(isi);
            o.write(new byte[32]);
        }
        try {
            TgBackup.decryptFile(enc, pulih, "katasandi");
            org.junit.Assert.fail("iterasi raksasa wajib ditolak");
        } catch (Exception e) {
        }
        assertFalse(pulih.exists());
    }

    @Test
    public void iterasiKdfBackup_terpinPersis() {
        // Audit 2937: nilai dipin persis - penurunan diam-diam
        // iterasi backup wajib menggagalkan uji ini.
        org.junit.Assert.assertEquals(600000, TgBackup.iterasiKdfBackup(true));
        org.junit.Assert.assertEquals(100000, TgBackup.iterasiKdfBackup(false));
        org.junit.Assert.assertEquals(
                TgBackup.iterasiKdfBackup(PinCrypto.pabrikTersedia()),
                TgBackup.iterasiKdfBackup());
    }

    @Test
    public void iterByte_rondtrip() {
        org.junit.Assert.assertEquals(30000,
                TgBackup.byteKeIter(TgBackup.iterKeByte(30000)));
        org.junit.Assert.assertEquals(100000,
                TgBackup.byteKeIter(TgBackup.iterKeByte(100000)));
        org.junit.Assert.assertEquals(-1, TgBackup.byteKeIter(null));
        org.junit.Assert.assertEquals(-1, TgBackup.byteKeIter(new byte[]{1, 2, 3}));
    }

    @Test
    public void encryptDecryptFile_rondtripUtuh() throws Exception {
        java.io.File asli = java.io.File.createTempFile("vw-asli", ".bin");
        java.io.File enc = java.io.File.createTempFile("vw-enc", ".enc");
        java.io.File pulih = new java.io.File(
                enc.getParentFile(), "vw-pulih-" + System.nanoTime() + ".bin");
        byte[] data = "data rahasia vaultwarden".getBytes(
                java.nio.charset.StandardCharsets.UTF_8);
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(asli)) {
            o.write(data);
        }
        try {
            TgBackup.encryptFile(asli, enc, "katasandi");
            TgBackup.decryptFile(enc, pulih, "katasandi");
            byte[] hasil = java.nio.file.Files.readAllBytes(pulih.toPath());
            org.junit.Assert.assertArrayEquals(data, hasil);
        } finally {
            asli.delete();
            enc.delete();
            pulih.delete();
        }
    }

    @Test
    public void magicBaru_dikenaliDanKompatibelLama() throws Exception {
        java.io.File asli = java.io.File.createTempFile("vw-magic", ".bin");
        java.io.File enc = java.io.File.createTempFile("vw-magic", ".enc");
        java.io.File pulih = new java.io.File(enc.getParentFile(), "vw-pulih-" + System.nanoTime() + ".bin");
        java.io.File lawas = new java.io.File(enc.getParentFile(), "vw-lawas-" + System.nanoTime() + ".enc");
        java.io.File pulihLawas = new java.io.File(enc.getParentFile(), "vw-pulihlawas-" + System.nanoTime() + ".bin");
        byte[] data = "uji magic enkripsi".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(asli)) {
                o.write(data);
            }
            TgBackup.encryptFile(asli, enc, "katasandi");
            assertEquals(TgBackup.ENC_MAGIC_V3, TgBackup.magicEnkripsi(enc));
            assertTrue(TgBackup.isEncrypted(enc));
            TgBackup.decryptFile(enc, pulih, "katasandi");
            org.junit.Assert.assertArrayEquals(data, java.nio.file.Files.readAllBytes(pulih.toPath()));

            tulisTerenkripsiManual(lawas, "VWB2", 0, "katasandi", true, data);
            assertEquals("VWB2", TgBackup.magicEnkripsi(lawas));
            assertTrue(TgBackup.isEncrypted(lawas));
            TgBackup.decryptFile(lawas, pulihLawas, "katasandi");
            org.junit.Assert.assertArrayEquals(data, java.nio.file.Files.readAllBytes(pulihLawas.toPath()));
            java.io.File lawas1 = new java.io.File(enc.getParentFile(),
                    "vw-lawas1-" + System.nanoTime() + ".enc");
            java.io.File pulihLawas1 = new java.io.File(enc.getParentFile(),
                    "vw-pulihlawas1-" + System.nanoTime() + ".bin");
            try {
                tulisTerenkripsiManual(lawas1, "VWB1", 0, "katasandi", false, data);
                assertEquals("VWB1", TgBackup.magicEnkripsi(lawas1));
                TgBackup.decryptFile(lawas1, pulihLawas1, "katasandi");
                org.junit.Assert.assertArrayEquals(data,
                        java.nio.file.Files.readAllBytes(pulihLawas1.toPath()));
            } finally {
                lawas1.delete();
                pulihLawas1.delete();
            }
        } finally {
            asli.delete();
            enc.delete();
            pulih.delete();
            lawas.delete();
            pulihLawas.delete();
        }
    }

    @Test
    public void decryptFile_passwordSalahGagal() throws Exception {
        java.io.File asli = java.io.File.createTempFile("vw-salah", ".bin");
        java.io.File enc = java.io.File.createTempFile("vw-salah", ".enc");
        java.io.File pulih = new java.io.File(enc.getParentFile(), "vw-salah-pulih-" + System.nanoTime() + ".bin");
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(asli)) {
                o.write("data penting".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            TgBackup.encryptFile(asli, enc, "benar123");
            try {
                TgBackup.decryptFile(enc, pulih, "salah456");
                org.junit.Assert.fail("password salah wajib gagal");
            } catch (Exception e) {
            }
            assertFalse(pulih.exists());
        } finally {
            asli.delete();
            enc.delete();
            pulih.delete();
        }
    }

    @Test
    public void decryptFile_gagalPertahankanFileLama() throws Exception {
        java.io.File asli = java.io.File.createTempFile("vw-aman", ".bin");
        java.io.File enc = java.io.File.createTempFile("vw-aman", ".enc");
        java.io.File korban = new java.io.File(enc.getParentFile(), "vw-korban-" + System.nanoTime() + ".bin");
        byte[] lama = "file baik jangan dihapus".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(asli)) {
                o.write("data penting".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            TgBackup.encryptFile(asli, enc, "benar123");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(korban)) {
                o.write(lama);
            }
            try {
                TgBackup.decryptFile(enc, korban, "salah456");
                org.junit.Assert.fail("password salah wajib gagal");
            } catch (Exception e) {
            }
            org.junit.Assert.assertArrayEquals(lama, java.nio.file.Files.readAllBytes(korban.toPath()));
        } finally {
            asli.delete();
            enc.delete();
            korban.delete();
        }
    }

    @Test
    public void encryptFile_gagalPertahankanFileLama() throws Exception {
        java.io.File hilang = new java.io.File("/tidak/ada/masuk.bin");
        java.io.File korban = java.io.File.createTempFile("vw-amanenc", ".enc");
        byte[] lama = "enc baik jangan dihapus".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(korban)) {
                o.write(lama);
            }
            try {
                TgBackup.encryptFile(hilang, korban, "rahasia");
                org.junit.Assert.fail("masukan hilang wajib gagal");
            } catch (Exception e) {
            }
            org.junit.Assert.assertArrayEquals(lama, java.nio.file.Files.readAllBytes(korban.toPath()));
        } finally {
            korban.delete();
        }
    }

    @Test
    public void satuDesimal_carryDanRaksasa() {
        assertEquals("1.0 MB", TgBackup.satuDesimal(1048575, 1048576, "MB"));
        String raksasa = TgBackup.satuDesimal(Long.MAX_VALUE, 1024, "KB");
        assertTrue(raksasa.endsWith(" KB"));
        assertFalse(raksasa.startsWith("-"));
    }

    @Test
    public void humanBytes_skalaBenar() {
        assertEquals("0 B", TgBackup.humanBytes(0));
        assertEquals("512 B", TgBackup.humanBytes(512));
        assertEquals("1.0 KB", TgBackup.humanBytes(1024));
        assertEquals("1.5 KB", TgBackup.humanBytes(1536));
        assertEquals("2.0 MB", TgBackup.humanBytes(2 * 1048576));
        assertEquals("1.0 GB", TgBackup.humanBytes(1073741824L));
        assertEquals("?", TgBackup.humanBytes(-1));
    }

    @Test
    public void caAktif_utamakanInternal() throws Exception {
        File internal = File.createTempFile("ca-internal", ".pem");
        File lama = File.createTempFile("ca-lama", ".pem");
        assertEquals(internal, TgBackup.caAktif(internal, lama));
        assertEquals(lama, TgBackup.caAktif(new File("/tidak/ada/ca.pem"), lama));

        assertEquals(new File("/tidak/ada/juga.pem"),
                TgBackup.caAktif(new File("/tidak/ada/ca.pem"), new File("/tidak/ada/juga.pem")));
        internal.delete();
        lama.delete();
    }

    @Test
    public void pilihCaKirim_utamakanTercatat() throws Exception {
        File tercatat = File.createTempFile("ca-tercatat", ".pem");
        File internal = File.createTempFile("ca-internal", ".pem");
        File lama = File.createTempFile("ca-lama", ".pem");
        assertEquals(tercatat, TgBackup.pilihCaKirim(tercatat, internal, lama));
        assertEquals(internal, TgBackup.pilihCaKirim(null, internal, lama));
        assertEquals(internal, TgBackup.pilihCaKirim(
                new File("/tidak/ada/ca.pem"), internal, lama));
        assertEquals(lama, TgBackup.pilihCaKirim(
                null, new File("/tidak/ada/ca.pem"), lama));
        assertEquals(lama, TgBackup.pilihCaKirim(new File("/tidak/ada/ca.pem"),
                new File("/tidak/ada/juga.pem"), lama));
        tercatat.delete();
        internal.delete();
        lama.delete();
    }

    @Test
    public void tlsAktifUntukBackup_utamakanInternal() throws Exception {
        java.io.File internal = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-int-" + System.nanoTime());
        java.io.File data = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-data-" + System.nanoTime());
        internal.mkdirs();
        data.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(internal, "ca.pem"))) {
            o.write("ca-internal".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (FileOutputStream o = new FileOutputStream(new File(data, "ca.pem"))) {
            o.write("ca-basi".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            assertEquals(internal, TgBackup.tlsAktifUntukBackup(internal, data));
            assertEquals(data, TgBackup.tlsAktifUntukBackup(
                    new File("/tidak/ada/tls"), data));
        } finally {
            new File(internal, "ca.pem").delete();
            new File(data, "ca.pem").delete();
            internal.delete();
            data.delete();
        }
    }

    @Test
    public void tlsAktifUntukBackup_utamakanFolderTercatat() throws Exception {
        java.io.File tercatat = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-rec-" + System.nanoTime());
        java.io.File internal = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-int2-" + System.nanoTime());
        java.io.File data = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-data2-" + System.nanoTime());
        tercatat.mkdirs();
        internal.mkdirs();
        data.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(tercatat, "ca.pem"))) {
            o.write("ca-aktif".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (FileOutputStream o = new FileOutputStream(new File(internal, "ca.pem"))) {
            o.write("ca-internal".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (FileOutputStream o = new FileOutputStream(new File(data, "ca.pem"))) {
            o.write("ca-basi".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            assertEquals(tercatat, TgBackup.tlsAktifUntukBackup(tercatat, internal, data));
            assertEquals(internal, TgBackup.tlsAktifUntukBackup(
                    new File("/tidak/ada/tls"), internal, data));
            assertEquals(internal, TgBackup.tlsAktifUntukBackup(null, internal, data));
        } finally {
            new File(tercatat, "ca.pem").delete();
            new File(internal, "ca.pem").delete();
            new File(data, "ca.pem").delete();
            tercatat.delete();
            internal.delete();
            data.delete();
        }
    }

    @Test
    public void perluSinkronTlsSesudahRestore_hanyaBilaTlsBackupBenarTerpasang() {
        assertTrue(TgBackup.perluSinkronTlsSesudahRestore(true, true, true));
        assertFalse(TgBackup.perluSinkronTlsSesudahRestore(false, true, true));
        assertFalse(TgBackup.perluSinkronTlsSesudahRestore(true, false, false));
        assertFalse(TgBackup.perluSinkronTlsSesudahRestore(true, true, false));
        assertFalse(TgBackup.perluSinkronTlsSesudahRestore(false, false, false));
    }

    @Test
    public void salinTls_menyalinEnamBerkas() throws Exception {
        java.io.File asal = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-asal-" + System.nanoTime());
        java.io.File tujuan = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-tls-tuj-" + System.nanoTime());
        asal.mkdirs();
        for (String nama : new String[]{"ca.pem", "ca-key.pem", "cert.pem",
                "key.pem", "ips.txt", "version.txt"}) {
            try (FileOutputStream o = new FileOutputStream(new File(asal, nama))) {
                o.write(("isi-" + nama).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        try {
            assertEquals(6, TgBackup.salinTls(asal, tujuan));
            for (String nama : new String[]{"ca.pem", "cert.pem"}) {
                byte[] a = java.nio.file.Files.readAllBytes(new File(asal, nama).toPath());
                byte[] b = java.nio.file.Files.readAllBytes(new File(tujuan, nama).toPath());
                org.junit.Assert.assertArrayEquals(a, b);
            }
        } finally {
            for (java.io.File d : new java.io.File[]{asal, tujuan}) {
                java.io.File[] isi = d.listFiles();
                if (isi != null) {
                    for (java.io.File f : isi) {
                        f.delete();
                    }
                }
                d.delete();
            }
        }
    }

    @Test
    public void pindaiConfigBesarTakHilangDiamAudit3745()
            throws Exception {
        // Audit 3745: app-config.json >1 MB dicatat gagal
        // (bukan config=null senyap) dan ukuran pindai adalah
        // byte nyata entri.
        java.io.File zip = java.io.File.createTempFile(
                "vw-config-besar-", ".zip");
        try {
            byte[] configBesar =
                    new byte[TgBackup.BATAS_CONFIG_JSON + 10];
            java.util.Arrays.fill(configBesar, (byte) 'a');
            try (ZipOutputStream zos = new ZipOutputStream(
                    new FileOutputStream(zip))) {
                zos.putNextEntry(new ZipEntry("app-config.json"));
                zos.write(configBesar);
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("db.sqlite3"));
                zos.write(new byte[100]);
                zos.closeEntry();
            }
            TgBackup.PindaiZip p = TgBackup.pindaiZipRestore(zip);
            assertNull(p.config);
            assertTrue(p.configGagal);
            assertEquals(configBesar.length + 100L, p.ukuran);
        } finally {
            zip.delete();
        }
    }

    @Test
    public void pindaiZipRestore_menjumlahkanUkuranEntri() throws Exception {
        java.io.File zip = java.io.File.createTempFile("vw-isi-", ".zip");
        try {
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
                zos.putNextEntry(new ZipEntry("db.sqlite3"));
                zos.write(new byte[1234]);
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("tls/"));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("tls/ca.pem"));
                zos.write(new byte[16]);
                zos.closeEntry();
            }
            assertEquals(1250L, TgBackup.pindaiZipRestore(zip).ukuran);
            assertEquals(-1L, TgBackup.pindaiZipRestore(
                    new java.io.File(zip.getParentFile(), "tak-ada-uji.zip")).ukuran);
        } finally {
            zip.delete();
        }
    }

    @Test
    public void pindaiZipRestore_entriBerlebihDitandaiKurangDua() throws Exception {
        // Audit 2823: batas jumlah entri ditegakkan di pindai.
        java.io.File zip = java.io.File.createTempFile("vw-entri-", ".zip");
        try {
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
                for (int i = 0; i <= Util.BATAS_JUMLAH_ENTRI; i++) {
                    zos.putNextEntry(new ZipEntry("e" + i + ".txt"));
                    zos.closeEntry();
                }
            }
            assertEquals(-2L, TgBackup.pindaiZipRestore(zip).ukuran);
        } finally {
            zip.delete();
        }
    }

    @Test
    public void pindaiZipRestore_sekaliJalanAmbilConfigDanUkuran() throws Exception {
        java.io.File zip = java.io.File.createTempFile("vw-pindai-", ".zip");
        try {
            String cfg = "{\"port\":\"8088\"}";
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
                zos.putNextEntry(new ZipEntry("vaultwarden/app-config.json"));
                zos.write(cfg.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("vaultwarden/db.sqlite3"));
                zos.write(new byte[10]);
                zos.closeEntry();
            }
            TgBackup.PindaiZip p = TgBackup.pindaiZipRestore(zip);
            assertEquals(cfg, p.config);
            assertEquals(cfg.length() + 10L, p.ukuran);
        } finally {
            zip.delete();
        }
        TgBackup.PindaiZip hilang = TgBackup.pindaiZipRestore(
                new java.io.File(zip.getParentFile(), "tak-ada-pindai.zip"));
        assertNull(hilang.config);
        assertEquals(-1L, hilang.ukuran);
    }

    @Test
    public void gagalLampAdaKunciRsa_hanyaNamaKunciPersis() {
        // Audit 3005: peringatan khusus kunci RSA hanya
        // untuk nama kunci persis, bukan lampiran biasa.
        assertTrue(TgBackup.gagalLampAdaKunciRsa(
                java.util.Arrays.asList("attachments/x", "rsa_key.pem")));
        assertTrue(TgBackup.gagalLampAdaKunciRsa(
                java.util.Collections.singletonList("rsa_key.der")));
        assertFalse(TgBackup.gagalLampAdaKunciRsa(
                java.util.Collections.singletonList("attachments/rsa_key.pem")));
        assertFalse(TgBackup.gagalLampAdaKunciRsa(
                java.util.Collections.<String>emptyList()));
        assertFalse(TgBackup.gagalLampAdaKunciRsa(null));
    }

    @Test
    public void pesanRestoreAdaPeringatanTls_kenaliTigaBentuk() {
        // Audit 2996: tiga bentuk peringatan TLS di
        // pesan restore terdeteksi; pesan bersih tidak.
        assertTrue(TgBackup.pesanRestoreAdaPeringatanTls(
                "OK. Sertifikat dari backup tidak dipasang karena pasangan"));
        assertTrue(TgBackup.pesanRestoreAdaPeringatanTls(
                "Database SUDAH dipulihkan, tetapi sertifikat dari backup gagal dipasang (x)"));
        assertTrue(TgBackup.pesanRestoreAdaPeringatanTls(
                "tetapi sinkron sertifikat ke salinan internal gagal - salinan"));
        assertFalse(TgBackup.pesanRestoreAdaPeringatanTls("Restore selesai."));
        assertFalse(TgBackup.pesanRestoreAdaPeringatanTls(null));
        // Audit 3297: predikat SENGAJA tetap tiga bentuk - opsi
        // penanda (bentuk keempat untuk pesan pembatalan potret
        // TLS) TIDAK dipilih; Audit 3269 memilih opsi lempar:
        // potretTls-null kini melempar IOException di
        // restoreFromZipIsi, jadi pesan pembatalan tak pernah
        // mengalir lewat predikat sebagai hasil normal. Asersi
        // false di bawah mengunci keputusan itu (bentuk keempat
        // dilarang diam-diam). Kunci JVM untuk lemparan itu
        // butuh Context - terikat #3067.
        // Audit 3345: bentuk keempat yang SAH ditambahkan -
        // peringatan potret sebagian ("potret pengaman TLS
        // melewati ..."), restore LANJUT dengan potret tak
        // lengkap, bukan dibatalkan; dikunci di
        // teksPotretTlsDilewati_kalimatDanPredikat.
        assertFalse(TgBackup.pesanRestoreAdaPeringatanTls(
                "Restore dibatalkan: berkas TLS lama gagal dibaca untuk potret pengaman."));
    }

    @Test
    public void unduhRestoreKedaluwarsa_lewatTigaPuluhMenit() {
        // Audit 2987: tenggat total unduh restore.
        assertFalse(TgBackup.unduhRestoreKedaluwarsa(1000, 1000
                + TgBackup.BATAS_UNDUH_RESTORE_MS));
        assertTrue(TgBackup.unduhRestoreKedaluwarsa(1000, 1000
                + TgBackup.BATAS_UNDUH_RESTORE_MS + 1));
        assertFalse(TgBackup.unduhRestoreKedaluwarsa(0, Long.MAX_VALUE / 2));
    }

    @Test
    public void validasiDestUnduh_tolakTanpaInduk() throws Exception {
        // Audit 3346: dest nama telanjang (tanpa direktori induk)
        // atau null wajib ditolak IOException yang jelas, bukan
        // galat membingungkan di tengah unduh; dest berinduk
        // (absolut maupun relatif) tetap lolos.
        try {
            TgBackup.validasiDestUnduh(new File("backup.zip"));
            org.junit.Assert.fail("wajib lempar IOException bila dest tanpa induk");
        } catch (java.io.IOException diharapkan) {
        }
        try {
            TgBackup.validasiDestUnduh(null);
            org.junit.Assert.fail("wajib lempar IOException bila dest null");
        } catch (java.io.IOException diharapkan) {
        }
        TgBackup.validasiDestUnduh(new File("/tmp", "backup.zip"));
        TgBackup.validasiDestUnduh(new File("sub", "backup.zip"));
    }

    @Test
    public void direktoriSnapshotBackup_tolakCacheNull() throws Exception {
        // Audit 3347: cache null wajib ditolak IOException
        // yang jelas, bukan snapshot relatif di direktori
        // kerja; cache ada mengembalikan vwsnap-* di dalamnya.
        try {
            TgBackup.direktoriSnapshotBackup(null);
            org.junit.Assert.fail("wajib lempar IOException bila cache null");
        } catch (java.io.IOException diharapkan) {
        }
        File cache = new File("/tmp", "cache-uji-3347");
        File snap = TgBackup.direktoriSnapshotBackup(cache);
        assertEquals(cache, snap.getParentFile());
        assertTrue(snap.getName().startsWith("vwsnap-"));
    }

    @Test
    public void umurBerkasSapu_stempelMasaDepanBasi() {
        // Audit 2982: berkas berstempel masa depan
        // dihitung basi; umur biasa apa adanya.
        assertEquals(101L, TgBackup.umurBerkasSapu(5000, 4000, 100));
        assertEquals(50L, TgBackup.umurBerkasSapu(3950, 4000, 100));
        assertEquals(0L, TgBackup.umurBerkasSapu(4000, 4000, 100));
    }

    @Test
    public void folderBytesWalk_symlinkMelingkarTakMeledak() throws Exception {
        java.nio.file.Path dasar = java.nio.file.Files.createTempDirectory("vw-walk-");
        java.nio.file.Path sub = java.nio.file.Files.createDirectory(dasar.resolve("sub"));
        java.nio.file.Files.write(sub.resolve("data.bin"), new byte[100]);
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    dasar.resolve("loop"), dasar);
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        try {
            long total = TgBackup.folderBytesWalk(dasar.toFile());
            // Dedupe memakai path canonical: symlink loop menunjuk folder
            // akar yang sama persis, jadi terdeteksi sudah dikunjungi dan
            // berkas 100 byte hanya terhitung satu kali.
            assertEquals(100L, total);
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(dasar.resolve("loop"));
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(sub.resolve("data.bin"));
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(sub);
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(dasar);
            } catch (Exception ignored) {
            }
        }
    }

    @Test
    public void folderBytesWalk_symlinkKeLuarTakDihitung() throws Exception {
        // Audit 3294: mengunci Audit 3272 - symlink ke direktori di
        // luar pohon tak dihitung (cermin
        // folderBytesWalk_symlinkMelingkarTakMeledak).
        java.nio.file.Path induk = java.nio.file.Files.createTempDirectory("vw-induk-");
        java.nio.file.Path dasar = java.nio.file.Files.createDirectory(induk.resolve("walk"));
        java.nio.file.Path luar = java.nio.file.Files.createTempDirectory("vw-luar-");
        java.nio.file.Files.write(luar.resolve("data.bin"), new byte[100]);
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    dasar.resolve("attachments"), luar);
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        try {
            // Audit 3294: dasar sengaja bersarang satu tingkat di
            // bawah induk - basis penjaga adalah kanon INDUK akar
            // walk (Audit 3272), jadi target harus di luar induk
            // (bukan sekadar di luar dasar) supaya terdeteksi lolos;
            // dua temp dir sejajar di /tmp berbagi induk /tmp dan
            // penjaga membiarkannya (masih dalam pohon, Audit 1540).
            long total = TgBackup.folderBytesWalk(dasar.toFile());
            assertEquals(0L, total);
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(dasar.resolve("attachments"));
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(luar.resolve("data.bin"));
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(luar);
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(dasar);
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(induk);
            } catch (Exception ignored) {
            }
        }
    }

@Test
    public void peringatanStorageJatuhTempo_stempelMasaDepan() {
        // Audit 2980: stempel dari jam yang maju lalu
        // dikoreksi mundur wajib dianggap jatuh tempo.
        long kini = 1767225600000L;
        long sehari = 24L * 60 * 60 * 1000;
        assertTrue(TgBackup.peringatanStorageJatuhTempo(0, kini));
        assertTrue(TgBackup.peringatanStorageJatuhTempo(kini + sehari, kini));
        assertTrue(TgBackup.peringatanStorageJatuhTempo(kini - sehari, kini));
        assertFalse(TgBackup.peringatanStorageJatuhTempo(kini - sehari + 1, kini));
    }

    @Test
    public void sisaTungguBootMs_limaMenitSetelahHidup() {
        assertEquals(5L * 60 * 1000, TgBackup.sisaTungguBootMs(0));
        assertEquals(1, TgBackup.sisaTungguBootMs(5L * 60 * 1000 - 1));
        assertEquals(0, TgBackup.sisaTungguBootMs(5L * 60 * 1000));
        assertEquals(0, TgBackup.sisaTungguBootMs(3600_000L));
        assertEquals(5L * 60 * 1000, TgBackup.sisaTungguBootMs(-100));
    }

    @Test
    public void tundaBilaBootBaru_lewatBilaUptimeLama() {
        assertFalse(TgBackup.tundaBilaBootBaruPada(null, "uji", 3600_000L));
    }

    @Test
    public void tundaBilaBootBaru_tundaBilaBootBaru() {

        // Audit 2976: masa tunggu boot masih berlaku
        // (elapsed 0), tetapi penjadwalan tanpa konteks
        // gagal sehingga hasilnya false.
        // Audit 3174: tes wrapperTakCrash yang dulu di
        // sini DIHAPUS - try/catch-nya menelan Stub!
        // SystemClock di JVM (bukan crash prod), dan
        // yang diuji fallback-nya identik dengan tes
        // ini; wrapper sendiri tak terpanggil di JVM
        // tanpa Robolectric/seam (keputusan #3067).
        assertFalse(TgBackup.tundaBilaBootBaruPada(null, "uji", 0));
    }

    @Test
    public void bolehBackupSusulanBoot_hanyaHariBaruDanJamWajar() {
        long sehari = 24L * 3600 * 1000;
        long wajar = TgBackup.BATAS_JAM_WAJAR_MS + 10L * sehari;

        assertTrue(TgBackup.bolehBackupSusulanBoot(0, wajar));

        assertFalse(TgBackup.bolehBackupSusulanBoot(wajar, wajar + 3600_000L));

        assertTrue(TgBackup.bolehBackupSusulanBoot(wajar, wajar + sehari));

        assertFalse(TgBackup.bolehBackupSusulanBoot(wajar, 915_148_800_000L));

        assertFalse(TgBackup.bolehBackupSusulanBoot(wajar + sehari, wajar));
    }

    @Test
    public void bolehKejarBackupWaktu_throttleJamMundurDanHariBaru() {
        long sehari = 24L * 3600 * 1000;
        long wajar = TgBackup.BATAS_JAM_WAJAR_MS + 10L * sehari;

        // Belum pernah backup: hari "baru" sejak epoch prefs.
        assertTrue(TgBackup.bolehKejarBackupWaktu(0, wajar));

        // Throttle: kurang dari 1 jam sejak backup terakhir.
        assertFalse(TgBackup.bolehKejarBackupWaktu(wajar, wajar + 1800_000L));

        // Tepat 1 jam: lolos throttle, tetapi hari yang sama.
        assertFalse(TgBackup.bolehKejarBackupWaktu(wajar, wajar + 3600_000L));

        // Hari berikutnya: kejar.
        assertTrue(TgBackup.bolehKejarBackupWaktu(wajar, wajar + sehari));

        // Audit 1027: jam dimundurkan — jangan kejar.
        assertFalse(TgBackup.bolehKejarBackupWaktu(wajar + sehari, wajar));
    }

    @Test
    public void siapkanFileKirimCa_namaUnikDanIsiSama() throws Exception {
        File ca = File.createTempFile("ca-asli", ".pem");
        File cache = new File(System.getProperty("java.io.tmpdir"),
                "vw-ca-cache-" + System.nanoTime());
        cache.mkdirs();
        try (FileOutputStream o = new FileOutputStream(ca)) {
            o.write("isi-ca-publik".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            File hasil = TgBackup.siapkanFileKirimCa(ca, cache, "20260929-120000-001");
            assertEquals("ca-cadangan-20260929-120000-001.pem", hasil.getName());
            assertTrue(hasil.isFile());
            byte[] asli = java.nio.file.Files.readAllBytes(ca.toPath());
            byte[] kirim = java.nio.file.Files.readAllBytes(hasil.toPath());
            org.junit.Assert.assertArrayEquals(asli, kirim);
        } finally {
            ca.delete();
            for (File f : cache.listFiles()) {
                f.delete();
            }
            cache.delete();
        }
    }

    @Test
    public void dbSiap_butuhFileBerisiDanBerheader() throws Exception {
        assertFalse(TgBackup.dbSiap(null));
        assertFalse(TgBackup.dbSiap(new File("/tidak/ada/db.sqlite3")));
        File kosong = File.createTempFile("dbkosong", ".sqlite3");
        assertFalse(TgBackup.dbSiap(kosong));
        try (FileOutputStream o = new FileOutputStream(kosong)) {
            o.write(new byte[]{1, 2, 3});
        }
        assertFalse(TgBackup.dbSiap(kosong));
        File valid = File.createTempFile("dbvalid", ".sqlite3");
        try (FileOutputStream o = new FileOutputStream(valid)) {
            byte[] magic = "SQLite format 3\0".getBytes("UTF-8");
            o.write(magic);
            o.write(new byte[1024 - magic.length]);
        }
        assertTrue(TgBackup.dbSiap(valid));
        File buntung = File.createTempFile("dbbuntung", ".sqlite3");
        try (FileOutputStream o = new FileOutputStream(buntung)) {
            o.write("SQLite format 3\0sampel".getBytes("UTF-8"));
        }
        assertFalse(TgBackup.dbSiap(buntung));
        kosong.delete();
        valid.delete();
        buntung.delete();
    }

    @Test
    public void shaHexValid_hanya64Hex() {
        assertTrue(TgBackup.shaHexValid(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"));
        assertTrue(TgBackup.shaHexValid(
                "  0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF  "));
        assertFalse(TgBackup.shaHexValid(null));
        assertFalse(TgBackup.shaHexValid(""));
        assertFalse(TgBackup.shaHexValid("abc"));
        assertFalse(TgBackup.shaHexValid(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcde"));
        assertFalse(TgBackup.shaHexValid(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdeg"));
    }

    @Test
    public void chatIdAman_tolakAneh() {
        assertTrue(TgBackup.chatIdAman("123456789"));
        assertTrue(TgBackup.chatIdAman("-1001234567890"));
        assertTrue(TgBackup.chatIdAman("@nama_pengguna"));
        assertTrue(TgBackup.chatIdAman("  123456789  "));
        assertFalse(TgBackup.chatIdAman(null));
        assertFalse(TgBackup.chatIdAman(""));
        assertFalse(TgBackup.chatIdAman("   "));
        assertFalse(TgBackup.chatIdAman("123 456"));
        assertFalse(TgBackup.chatIdAman("id\njahat"));
        assertFalse(TgBackup.chatIdAman("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
    }

    @Test
    public void koersiBoolean_terimaStringAngka() {
        assertEquals(Boolean.TRUE, TgBackup.koersiBoolean(Boolean.TRUE));
        assertEquals(Boolean.TRUE, TgBackup.koersiBoolean("true"));
        assertEquals(Boolean.TRUE, TgBackup.koersiBoolean(" 1 "));
        assertEquals(Boolean.FALSE, TgBackup.koersiBoolean("false"));
        assertEquals(Boolean.FALSE, TgBackup.koersiBoolean(0));
        assertEquals(Boolean.TRUE, TgBackup.koersiBoolean(1));
        assertEquals(null, TgBackup.koersiBoolean("ya"));
        assertEquals(null, TgBackup.koersiBoolean(2));
        assertEquals(null, TgBackup.koersiBoolean(null));
    }

    @Test
    public void koersiLong_terimaStringAngka() {
        assertEquals(Long.valueOf(123), TgBackup.koersiLong(123));
        assertEquals(Long.valueOf(123), TgBackup.koersiLong(" 123 "));
        assertEquals(Long.valueOf(5_000_000_000L), TgBackup.koersiLong(5_000_000_000L));
        assertEquals(Long.valueOf(7), TgBackup.koersiLong(7.9));
        assertEquals(null, TgBackup.koersiLong("abc"));
        assertEquals(null, TgBackup.koersiLong(Boolean.TRUE));
        assertEquals(null, TgBackup.koersiLong(null));
    }

    @Test
    public void sapuZipPlainCacheBasi_hapusZipPlainBasiSaja() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vwtg-zipcache-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        try {
            java.io.File basi = new java.io.File(dir, "backup-telegram-20260101-000000.zip");
            java.io.File basiTmp = new java.io.File(dir, "backup-telegram-20260101-000001.zip.tmp");
            java.io.File segar = new java.io.File(dir, "backup-telegram-20260102-000000.zip");
            java.io.File enc = new java.io.File(dir, "backup-telegram-20260101-000000.zip.enc");
            java.io.File restoreBotBasi = new java.io.File(dir, "vwtg-restore-bot-20260101-000000.zip");
            java.io.File restoreBotSegar = new java.io.File(dir, "vwtg-restore-bot-20260102-000000.zip");
            java.io.File restoreSettingsBasi = new java.io.File(dir, "vwtg-restore-20260101-000000.zip");
            assertTrue(basi.createNewFile());
            assertTrue(basiTmp.createNewFile());
            assertTrue(segar.createNewFile());
            assertTrue(enc.createNewFile());
            assertTrue(restoreBotBasi.createNewFile());
            assertTrue(restoreBotSegar.createNewFile());
            assertTrue(restoreSettingsBasi.createNewFile());
            long basiMs = System.currentTimeMillis() - TgBackup.UMUR_DEC_TMP_MS - 60_000L;
            assertTrue(basi.setLastModified(basiMs));
            assertTrue(basiTmp.setLastModified(basiMs));
            assertTrue(enc.setLastModified(basiMs));
            assertTrue(restoreBotBasi.setLastModified(basiMs));
            assertTrue(restoreSettingsBasi.setLastModified(basiMs));
            TgBackup.sapuZipPlainCacheBasi(dir);
            assertFalse(basi.exists());
            assertFalse(basiTmp.exists());
            assertTrue(segar.exists());
            assertTrue(enc.exists());
            assertFalse(restoreBotBasi.exists());
            assertTrue(restoreBotSegar.exists());
            assertTrue(restoreSettingsBasi.exists());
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
    public void sapuTmpPlainBasi_hanyaBasiDanBukanAktif() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vwtg-dectest-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        try {
            java.io.File basi = new java.io.File(dir, "vwtg-dec-a.zip.tmp");
            java.io.File segar = new java.io.File(dir, "vwtg-dec-b.zip.tmp");
            java.io.File lain = new java.io.File(dir, "app-config-x.json");

            java.io.File basiIsi = new java.io.File(dir, "vwtg-plain-isi-db-a.sqlite3");
            java.io.File segarIsi = new java.io.File(dir, "vwtg-plain-roundtrip-b.zip");
            assertTrue(basi.createNewFile());
            assertTrue(segar.createNewFile());
            assertTrue(lain.createNewFile());
            assertTrue(basiIsi.createNewFile());
            assertTrue(segarIsi.createNewFile());
            long basiMs = System.currentTimeMillis() - TgBackup.UMUR_DEC_TMP_MS - 60_000L;
            assertTrue(basi.setLastModified(basiMs));
            assertTrue(basiIsi.setLastModified(basiMs));
            TgBackup.sapuTmpPlainBasi(dir, segar.getName(), segarIsi.getName());
            assertFalse(basi.exists());
            assertFalse(basiIsi.exists());
            assertTrue(segar.exists());
            assertTrue(segarIsi.exists());
            assertTrue(lain.exists());

            java.io.File depan = new java.io.File(dir, "vwtg-dec-c.zip.tmp");
            assertTrue(depan.createNewFile());
            long depanMs = System.currentTimeMillis() + TgBackup.UMUR_DEC_TMP_MS + 60_000L;
            assertTrue(depan.setLastModified(depanMs));
            TgBackup.sapuTmpPlainBasi(dir, segar.getName(), segarIsi.getName());
            assertTrue(depan.exists());
            assertTrue(depan.setLastModified(depanMs + 60_000L));
            TgBackup.sapuTmpPlainBasi(dir, segar.getName(), segarIsi.getName());
            assertTrue(depan.exists());
            TgBackup.sapuTmpPlainBasi(dir, segar.getName(), segarIsi.getName());
            assertFalse(depan.exists());

            TgBackup.sapuTmpPlainBasi(dir, (String[]) null);
            assertTrue(segar.exists());
            assertTrue(segarIsi.exists());
        } finally {
            for (java.io.File f : dir.listFiles()) {
                f.delete();
            }
            dir.delete();
        }
    }

    @Test
    public void berkasPlainSementaraUnikDanBerawalanVwtg() {
        java.io.File dir = new java.io.File(System.getProperty("java.io.tmpdir"));
        java.io.File a = TgBackup.berkasPlainSementara(dir, "isi-db", ".sqlite3");
        java.io.File b = TgBackup.berkasPlainSementara(dir, "isi-db", ".sqlite3");
        assertTrue(a.getName().startsWith(TgBackup.PREFIX_PLAIN_TMP));
        assertTrue(a.getName().endsWith(".sqlite3"));

        assertNotEquals(a.getName(), b.getName());

        assertTrue(com.tasirin.vaultwardenhost.FileShareProvider.berkasSementara(a.getName()));
    }

    @Test
    public void bolehJadwalUlangJamBackup_berbatasTigaPuluhEnam() {
        assertTrue(TgBackup.bolehJadwalUlangJamBackup(0));
        assertTrue(TgBackup.bolehJadwalUlangJamBackup(35));
        assertFalse(TgBackup.bolehJadwalUlangJamBackup(36));
        assertFalse(TgBackup.bolehJadwalUlangJamBackup(100));
        assertFalse(TgBackup.bolehJadwalUlangJamBackup(-1));
    }

    @Test
    public void redaksiDetailGalat_urlDatabaseTersamar() {
        assertEquals("db <url> mati",
                TgBackup.redaksiDetailGalat(
                        "db postgres://u:p@dbhost:5432/vault mati"));
        assertEquals("db <url> mati",
                TgBackup.redaksiDetailGalat(
                        "db mysql://u:p@dbhost:3306/vault mati"));
    }

    @Test
    public void redaksiDetailGalatBuangTokenDanRapikanBaris() {

        assertEquals("<token>",
                TgBackup.redaksiDetailGalat("123456789:AAHfoo_bar-bazQUUX1234"));
        assertEquals("HTTP 400 {\"ok\":false}",
                TgBackup.redaksiDetailGalat("HTTP 400\n  {\"ok\":false} "));

        assertEquals("12:34:56 mulai", TgBackup.redaksiDetailGalat("12:34:56 mulai"));

        assertEquals("Redirect ditolak: <url>",
                TgBackup.redaksiDetailGalat(
                        "Redirect ditolak: https://portal.local/login?t=rahasia123"));
        assertEquals("", TgBackup.redaksiDetailGalat(null));

        String panjang = TgBackup.redaksiDetailGalat(new String(new char[300]).replace('\0', 'a'));
        assertEquals(203, panjang.length());
    }

    @Test
    public void redaksiDetailGalat_takBelahSurrogate() {
        // Audit 3293: mengunci Audit 3270 - emoji tepat di
        // batas potong 200 tak boleh terbelah jadi lone
        // surrogate (pola potongPesanGalat_takBelahSurrogate).
        String emoji = new String(Character.toChars(0x1F600));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 199; i++) {
            b.append('a');
        }
        b.append(emoji).append("ekor");
        String r = TgBackup.redaksiDetailGalat(b.toString());
        assertEquals(202, r.length());
        assertTrue(r.endsWith("..."));
        assertFalse(r.contains("\uFFFD"));
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (Character.isHighSurrogate(c)) {
                assertTrue(i + 1 < r.length()
                        && Character.isLowSurrogate(r.charAt(i + 1)));
            }
            if (Character.isLowSurrogate(c)) {
                assertTrue(i > 0 && Character.isHighSurrogate(r.charAt(i - 1)));
            }
        }
        // Audit 3293: kontrol - pasangan yang utuh sebelum batas tetap utuh.
        StringBuilder c = new StringBuilder();
        for (int i = 0; i < 198; i++) {
            c.append('a');
        }
        c.append(emoji).append("zzzzzzzzzz");
        String r2 = TgBackup.redaksiDetailGalat(c.toString());
        assertEquals(203, r2.length());
        assertTrue(r2.contains(emoji));
    }

    @Test
    public void jedaRetryAfterMsDibatasiSatuSampaiEnamPuluhDetik() {

        assertEquals(3000L, TgBackup.jedaRetryAfterMs(
                "{\"ok\":false,\"error_code\":429,\"parameters\":{\"retry_after\":3}}"));
        assertEquals(1000L, TgBackup.jedaRetryAfterMs(
                "{\"ok\":false,\"error_code\":429,\"parameters\":{\"retry_after\":0}}"));
        assertEquals(30000L, TgBackup.jedaRetryAfterMs(
                "{\"ok\":false,\"parameters\":{\"retry_after\":30}}"));
        assertEquals(60000L, TgBackup.jedaRetryAfterMs(
                "{\"ok\":false,\"parameters\":{\"retry_after\":120}}"));

        assertEquals(1000L, TgBackup.jedaRetryAfterMs("{\"ok\":false}"));
        assertEquals(1000L, TgBackup.jedaRetryAfterMs(null));
    }

    @Test
    public void batasUnggahMs_dasarPlusJatahUkuran() {
        // Audit 2880.
        assertEquals(120_000L, TgBackup.batasUnggahMs(0));
        assertEquals(120_000L + 62_500L, TgBackup.batasUnggahMs(1_000_000L));
        assertEquals(30L * 60_000L, TgBackup.batasUnggahMs(1_000_000_000L));
    }

    @Test
    public void sapuSnapshotBasiUmur_hanyaYangTua() throws Exception {
        // Audit 2882.
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "sapu-snap").toFile();
        try {
            java.io.File tua = new java.io.File(dir, "vwsnap-tua");
            java.io.File muda = new java.io.File(dir, "vwsnap-muda");
            java.io.File lain = new java.io.File(dir, "bukan-snap");
            assertTrue(tua.mkdir());
            assertTrue(muda.mkdir());
            assertTrue(lain.mkdir());
            long kini = System.currentTimeMillis();
            assertTrue(tua.setLastModified(kini - 20 * 60_000L));
            assertTrue(muda.setLastModified(kini));
            assertTrue(lain.setLastModified(kini - 20 * 60_000L));
            TgBackup.sapuSnapshotBasiUmur(dir, 10 * 60_000L, kini);
            assertFalse(tua.exists());
            assertTrue(muda.exists());
            assertTrue(lain.exists());
        } finally {
            TgBackup.hapusPohon(dir);
        }
    }

    @Test
    public void tlsLengkap_bandingSetAsal() throws Exception {
        // Audit 2884.
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "tls-lengkap").toFile();
        try {
            java.io.File asal = new java.io.File(dir, "asal");
            java.io.File staging = new java.io.File(dir, "staging");
            assertTrue(asal.mkdir());
            assertTrue(staging.mkdir());
            assertTrue(new java.io.File(asal, "ca.pem").createNewFile());
            assertTrue(new java.io.File(asal, "cert.pem").createNewFile());
            assertTrue(new java.io.File(staging, "ca.pem").createNewFile());
            assertFalse(TgBackup.tlsLengkap(asal, staging));
            assertTrue(new java.io.File(staging, "cert.pem").createNewFile());
            assertTrue(TgBackup.tlsLengkap(asal, staging));
            assertFalse(TgBackup.tlsLengkap(null, staging));
        } finally {
            TgBackup.hapusPohon(dir);
        }
    }

    @Test
    public void pulihkanSisaSinkronTls_renameBerhasilCadanganLengkapDipindah() throws Exception {
        // Audit 3328: jalur rename-berhasil tak berubah.
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "pulih-tls").toFile();
        try {
            java.io.File cadangan = new java.io.File(dir, "tls-sinkron-bak");
            assertTrue(cadangan.mkdir());
            for (String nama : new String[]{"ca.pem", "ca-key.pem", "cert.pem",
                    "key.pem", "ips.txt", "version.txt"}) {
                assertTrue(new java.io.File(cadangan, nama).createNewFile());
            }
            TgBackup.pulihkanSisaSinkronTls(dir);
            java.io.File tujuan = new java.io.File(dir, "tls");
            assertTrue(tujuan.isDirectory());
            for (String nama : new String[]{"ca.pem", "cert.pem", "key.pem"}) {
                assertTrue(new java.io.File(tujuan, nama).isFile());
            }
            assertFalse(cadangan.exists());
        } finally {
            TgBackup.hapusPohon(dir);
        }
    }

    @Test
    public void pulihkanSisaSinkronTls_cadanganParsialDipertahankanBilaRenameGagal() throws Exception {
        // Audit 3328: cadangan parsial (hanya ca.pem) dan rename
        // gagal (tujuan berupa berkas, bukan direktori) - salin
        // tak bisa pulih, jadi cadangan dipertahankan untuk
        // rekonsiliasi berikutnya, bukan dihapus.
        java.io.File dir = java.nio.file.Files.createTempDirectory(
                "pulih-tls-parsial").toFile();
        try {
            java.io.File cadangan = new java.io.File(dir, "tls-sinkron-bak");
            assertTrue(cadangan.mkdir());
            assertTrue(new java.io.File(cadangan, "ca.pem").createNewFile());
            java.io.File tujuan = new java.io.File(dir, "tls");
            assertTrue(tujuan.createNewFile());
            TgBackup.pulihkanSisaSinkronTls(dir);
            assertTrue(cadangan.isDirectory());
            assertTrue(new java.io.File(cadangan, "ca.pem").isFile());
            assertTrue(tujuan.isFile());
        } finally {
            TgBackup.hapusPohon(dir);
        }
    }

    @Test
    public void labelPesan_cuplikSatuBarisMaks60() {
        // Audit 2879.
        assertEquals("(pesan kosong)", TgBackup.labelPesan(null));
        assertEquals("(pesan kosong)", TgBackup.labelPesan(""));
        assertEquals("halo dunia", TgBackup.labelPesan("halo\ndunia"));
        String panjang = TgBackup.labelPesan(
                "abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz"
                        + "abcdefghijklmnopEKSTRA");
        assertEquals(60, panjang.length());
    }

    @Test
    public void labelPesan_takBelahSurrogate() {
        // Audit 3293: mengunci Audit 3270 - emoji tepat di
        // batas potong 60 tak boleh terbelah jadi lone
        // surrogate (pola potongEkor_takBelahSurrogate).
        String emoji = new String(Character.toChars(0x1F600));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 59; i++) {
            b.append('x');
        }
        b.append(emoji).append("ekor");
        String r = TgBackup.labelPesan(b.toString());
        assertEquals(59, r.length());
        assertFalse(r.contains("\uFFFD"));
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (Character.isHighSurrogate(c)) {
                assertTrue(i + 1 < r.length()
                        && Character.isLowSurrogate(r.charAt(i + 1)));
            }
            if (Character.isLowSurrogate(c)) {
                assertTrue(i > 0 && Character.isHighSurrogate(r.charAt(i - 1)));
            }
        }
        // Audit 3293: kontrol - pasangan yang utuh sebelum batas tetap utuh.
        StringBuilder c = new StringBuilder();
        for (int i = 0; i < 58; i++) {
            c.append('x');
        }
        c.append(emoji).append("yyyyyyyyyy");
        String r2 = TgBackup.labelPesan(c.toString());
        assertEquals(60, r2.length());
        assertTrue(r2.contains(emoji));
    }

    @Test
    public void kunciIntLongTerdaftar() {
        assertTrue(TgBackup.KUNCI_INT.contains("pin_gagal"));
        // Audit 2570: kunci penghitung batas tunda jam (Audit
        // 2552) ikut dikunci terdaftar di KUNCI_INT.
        assertTrue(TgBackup.KUNCI_INT.contains(TgBackup.KEY_TUNDA_JAM_HITUNG));
        assertFalse(TgBackup.KUNCI_INT.contains(TgBot.KEY_TG_MENU_HASH));
        assertTrue(TgBackup.KUNCI_STRING.contains(TgBot.KEY_TG_MENU_FP));
        assertTrue(TgBackup.KUNCI_LONG.contains("pin_kunci_sampai"));
        assertTrue(TgBackup.KUNCI_LONG.contains("pin_kunci_elapsed"));
        assertTrue(TgBackup.KUNCI_LONG.contains(TgBackup.KEY_TG_LAST));
        assertTrue(TgBackup.KUNCI_LONG.contains(TgBot.KEY_TG_OFFSET));
        assertTrue(TgBackup.KUNCI_LONG.contains(TgBot.KEY_TG_WALL_MAKS));
    }

    @Test
    public void metadataEraBinaryTakBolehImpor() {
        // Audit 2819/3011: era binary tak boleh datang dari
        // config backup - backup tak berisi binary-nya.
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_UPDATE_VERSION));
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_BIN_SHA));
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_BIN_PILIH));
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_WV_PILIH));
    }

    @Test
    public void databaseUrlRahasiaTakDieksporDanTakBolehImpor() {
        assertTrue(TgBackup.KUNCI_STRING.contains(ServerService.KEY_DATABASE_URL));
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_DATABASE_URL));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains(ServerService.KEY_DATABASE_URL));
        assertFalse(TgBackup.kunciDiekspor(ServerService.KEY_DATABASE_URL));
        assertTrue(TgBackup.KUNCI_STRING.contains(ServerService.KEY_ADMIN_TOKEN));
        assertFalse(TgBackup.BOLEH_IMPOR.contains(ServerService.KEY_ADMIN_TOKEN));
    }

    @Test
    public void gabungGagalChat_pemisahDanNull() {
        // Audit 1190: gabungGagalChat sebelumnya tanpa uji
        // langsung — fungsi murni penentu teks ringkasan.
        assertEquals("", TgBackup.gabungGagalChat(null));
        assertEquals("",
                TgBackup.gabungGagalChat(java.util.List.of()));
        assertEquals("satu",
                TgBackup.gabungGagalChat(java.util.List.of("satu")));
        assertEquals("a; b",
                TgBackup.gabungGagalChat(
                        java.util.List.of("a", "b")));
        assertEquals("a; ; b",
                TgBackup.gabungGagalChat(java.util.Arrays.asList(
                        "a", null, "b")));
    }

    @Test
    public void sudahGantiHari_bedaHariKalender() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, java.util.Calendar.SEPTEMBER, 21, 23, 59, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long malam = c.getTimeInMillis();
        c.set(2026, java.util.Calendar.SEPTEMBER, 22, 0, 1, 0);
        long besok = c.getTimeInMillis();
        assertTrue(TgBackup.sudahGantiHari(malam, besok));
        assertFalse(TgBackup.sudahGantiHari(malam, malam + 30_000));
        assertFalse(TgBackup.sudahGantiHari(besok, besok));
        assertTrue(TgBackup.sudahGantiHari(0, besok));
    }

    @Test
    public void nextMidnight_jamSatuPagiBesok() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, java.util.Calendar.SEPTEMBER, 21, 15, 30, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long hasil = TgBackup.nextMidnight(c.getTimeInMillis());
        java.util.Calendar h = java.util.Calendar.getInstance();
        h.setTimeInMillis(hasil);
        assertEquals(22, h.get(java.util.Calendar.DAY_OF_MONTH));
        assertEquals(0, h.get(java.util.Calendar.HOUR_OF_DAY));
        assertEquals(1, h.get(java.util.Calendar.MINUTE));
        assertTrue(hasil > c.getTimeInMillis());
    }

    @Test
    public void nextMidnight_hormatiDstHariTarget() {
        java.util.TimeZone asal = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(
                    java.util.TimeZone.getTimeZone("America/New_York"));
            assertEquals(1773028860000L, TgBackup.nextMidnight(1772947800000L));
            assertEquals(1793595660000L, TgBackup.nextMidnight(1793507400000L));
        } finally {
            java.util.TimeZone.setDefault(asal);
        }
    }

    @Test
    public void nextMidnight_dstTransisiTengahMalam() {
        java.util.TimeZone asal = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(
                    java.util.TimeZone.getTimeZone("Asia/Beirut"));
            assertEquals(1743285660000L, TgBackup.nextMidnight(1743235200000L));
            java.util.TimeZone.setDefault(
                    java.util.TimeZone.getTimeZone("America/Santiago"));
            assertEquals(1749355260000L, TgBackup.nextMidnight(1749298800000L));
        } finally {
            java.util.TimeZone.setDefault(asal);
        }
    }

    @Test
    public void verifikasiZip_tolakDbBuntung() throws Exception {
        File zip = File.createTempFile("vwzip", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));
            zos.write("SQLite format 3\0sampel".getBytes("UTF-8"));
            zos.closeEntry();
        }
        assertNotNull(TgBackup.verifikasiZip(zip));
        zip.delete();
    }

    @Test
    public void backupTimestamp_unikPerMilidetik() {
        assertTrue(TgBackup.backupTimestamp().matches("\\d{8}-\\d{6}-\\d{3}"));
        assertTrue(TgBackup.stempelUnik().matches("\\d{8}-\\d{6}-\\d{3}-[0-9a-f]{12}"));
        String s1 = TgBackup.stempelUnik();
        String s2 = TgBackup.stempelUnik();
        String s3 = TgBackup.stempelUnik();
        assertFalse(s1.equals(s2));
        assertFalse(s2.equals(s3));
        assertFalse(s1.equals(s3));
    }

    @Test
    public void namaBackupUnik_tambahSuffixBilaDipakai() {
        java.util.Set<String> kosong = new java.util.HashSet<>();
        assertEquals("a.zip", TgBackup.namaBackupUnik("a.zip", kosong));
        assertEquals("a.zip", TgBackup.namaBackupUnik("a.zip", null));
        java.util.Set<String> ada = new java.util.HashSet<>(
                java.util.Arrays.asList("a.zip", "a-1.zip"));
        assertEquals("a-2.zip", TgBackup.namaBackupUnik("a.zip", ada));
    }

    @Test
    public void pinAktif_butuhHash() {
        assertTrue(TgBackup.pinAktif(true, "PBKDF2$120000$aa$bb"));
        assertFalse(TgBackup.pinAktif(true, ""));
        assertFalse(TgBackup.pinAktif(true, null));
        assertFalse(TgBackup.pinAktif(false, "PBKDF2$120000$aa$bb"));
        assertFalse(TgBackup.pinAktif(false, ""));
    }

    @Test
    public void penandaBotLainHanyaBilaKeduaIdAdaDanBerbeda() {
        // Audit 1727: penanda hanya dianggap milik bot lain bila
        // kedua id terbaca dan berbeda; penanda warisan tanpa id
        // dan token tak terbaca tetap dianggap milik bot ini.
        assertTrue(TgBackup.penandaBotLain("111", "222"));
        assertFalse(TgBackup.penandaBotLain("111", "111"));
        assertFalse(TgBackup.penandaBotLain("", "222"));
        assertFalse(TgBackup.penandaBotLain("111", ""));
        assertFalse(TgBackup.penandaBotLain(null, "222"));
        assertFalse(TgBackup.penandaBotLain("111", null));
        assertFalse(TgBackup.penandaBotLain(null, null));
    }

    @Test
    public void stempelEfektifNolBilaPenandaBotLain() {
        // Audit 1754: stempel backup terakhir hanya memenuhi
        // kuota harian bot pembuatnya; bot lain dianggap belum
        // pernah backup, penanda warisan/tak terbaca fail-open.
        assertEquals(0L, TgBackup.stempelEfektif(123L, "111", "222"));
        assertEquals(123L, TgBackup.stempelEfektif(123L, "111", "111"));
        assertEquals(123L, TgBackup.stempelEfektif(123L, null, "222"));
        assertEquals(123L, TgBackup.stempelEfektif(123L, "111", null));
        assertEquals(0L, TgBackup.stempelEfektif(0L, "111", "222"));
    }

    @Test
    public void pinOnHasilRestoreIkutPerangkat() {
        assertTrue(TgBackup.pinOnHasilRestore(true, "PBKDF2$120000$aa$bb"));
        assertFalse(TgBackup.pinOnHasilRestore(false, "PBKDF2$120000$aa$bb"));
        assertFalse(TgBackup.pinOnHasilRestore(true, ""));
        assertFalse(TgBackup.pinOnHasilRestore(true, null));
    }

    @Test
    public void eksporAllowListMenjagaHimpunanHariIni() {
        // Audit 2828: 18 kunci yang diekspor model
        // deny-list lama tetap diekspor model allow-list.
        String[] kunciSah = {
            ServerService.KEY_PORT, ServerService.KEY_AUTO_START,
            ServerService.KEY_HTTPS, ServerService.KEY_AUTO_UPDATE,
            ServerService.KEY_AUTO_UPDATE_WV,
            ServerService.KEY_AUTO_RESTART_UPDATE,
            ServerService.KEY_PORT_MIGRATED,
            ServerService.KEY_UPDATE_VERSION,
            ServerService.KEY_BIN_PILIH, ServerService.KEY_WV_PILIH,
            ServerService.KEY_BIN_SHA, ServerService.KEY_PANIC_RUNTIME,
            ServerService.KEY_RESTART_JAM_RIWAYAT,
            TgBackup.KEY_TG_AUTO, "tg_backup_on_start", "tg_full",
            TgBot.KEY_TG_BOT_USER_AT, TgBot.KEY_TG_HAPUS_WARN_AT};
        for (String k : kunciSah) {
            assertTrue("harus diekspor: " + k,
                    TgBackup.kunciDiekspor(k));
        }
        assertTrue(TgBackup.BOLEH_DIEKSPOR.size() == 18);
    }

    @Test
    public void eksporAllowListMenolakKunciAsing() {
        // Audit 2828: inti perbaikan - kunci yang belum
        // dikenal (termasuk kunci fitur masa depan)
        // default TIDAK diekspor.
        assertFalse(TgBackup.kunciDiekspor("kunci_fitur_baru_apapun"));
        assertFalse(TgBackup.kunciDiekspor("data_dir"));
        assertFalse(TgBackup.kunciDiekspor("wizard_selesai"));
        assertFalse(TgBackup.kunciDiekspor(null));
    }

    @Test
    public void secretTakIkutBackup() {
        assertFalse(TgBackup.kunciDiekspor("tg_pending_aksi_123456"));
        assertFalse(TgBackup.kunciDiekspor("tg_warn_pin_asing_123456"));
        assertFalse(TgBackup.kunciDiekspor("tg_login_123456"));
        assertFalse(TgBackup.kunciDiekspor("tg_pending_aksi_-100123"));
        assertFalse(TgBackup.kunciDiekspor("wv_notified_1.2.3"));
        assertFalse(TgBackup.kunciDiekspor("tg_token"));
        assertFalse(TgBackup.kunciDiekspor(ServerService.KEY_DATABASE_URL));
        assertFalse(TgBackup.kunciDiekspor("tg_last_file"));
        assertFalse(TgBackup.kunciDiekspor("tg_last_name"));
        // Audit 1727: id bot pemilik penanda ikut tak diekspor,
        // sejajar kunci penanda lainnya.
        assertFalse(TgBackup.kunciDiekspor("tg_last_bot_id"));
        assertFalse(TgBackup.kunciDiekspor("tg_low_storage_notified"));
        assertFalse(TgBackup.kunciDiekspor("tg_bot_id"));
        assertFalse(TgBackup.kunciDiekspor("tg_bot_user"));
        assertFalse(TgBackup.kunciDiekspor("tg_menu_hash"));
        // Audit 2586: kunci sesi login bot (salinan hash PIN +
        // id chat login) tak boleh ikut config.json backup.
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains(TgBot.KEY_TG_LOGIN_HASH));
        assertFalse(TgBackup.kunciDiekspor(TgBot.KEY_TG_LOGIN_HASH));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(
                AlarmReceiver.KEY_THROTTLE_ALARM_WALL));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(
                AlarmReceiver.KEY_THROTTLE_WAKTU_WALL));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(TgBot.KEY_TG_LOGIN_CHAT));
        assertFalse(TgBackup.kunciDiekspor(TgBot.KEY_TG_LOGIN_CHAT));
        // Audit 2947: status PIN aktif (pin_on) tak diekspor -
        // ia dibangun ulang dari keadaan lokal saat impor dan
        // tak punya konsumen impor (kelas 2923).
        assertFalse(TgBackup.kunciDiekspor(PinGate.KEY_PIN_ON));
        // Audit 2923: metadata keadaan UI lokal (wizard,
        // seksi Settings terbuka, log layar utama, status
        // server diminta) tak ikut config.json ekspor.
        assertFalse(TgBackup.kunciDiekspor("wizard_selesai"));
        assertFalse(TgBackup.kunciDiekspor("sec_buka_server"));
        assertFalse(TgBackup.kunciDiekspor("sec_buka_keamanan"));
        assertFalse(TgBackup.kunciDiekspor("sec_buka_rawat"));
        assertFalse(TgBackup.kunciDiekspor("sec_buka_telegram"));
        assertFalse(TgBackup.kunciDiekspor("sec_buka_log"));
        assertFalse(TgBackup.kunciDiekspor("home_log_expanded"));
        assertFalse(TgBackup.kunciDiekspor(
                ServerService.KEY_SERVER_DIMINTA));
        // Audit 2857: antrean hapus tertunda (isinya pasangan
        // id chat:pesan yang memuat PIN) ikut dikunci - selama
        // ini ia lolos hanya karena serializer tak menulis Set.
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(TgBot.KEY_TG_HAPUS_TERTUNDA));
        assertFalse(TgBackup.kunciDiekspor(TgBot.KEY_TG_HAPUS_TERTUNDA));
        // Audit 1637: tiga kunci sidik Audit 1592/1604/1636 ikut
        // dikunci di sini (sebelumnya tanpa asersi sama sekali).
        assertFalse(TgBackup.kunciDiekspor("bin_sha_fp"));
        assertFalse(TgBackup.kunciDiekspor("versi_fp"));
        assertFalse(TgBackup.kunciDiekspor("versi_file"));
        // Audit 2786: bin_sha_fp dihapus dari semua situs -
        // tak lagi di himpunan tolak; ekspor tetap tertahan
        // daftar boleh-ekspor Audit 2828.
        assertFalse(TgBackup.TAK_DIEKSPOR_KEYS.contains("bin_sha_fp"));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains("versi_fp"));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains("versi_file"));
        // Audit 2570: bendera backup tertunda dan penghitung
        // tunda jam (Audit 2550/2552) ikut dikunci tak diekspor.
        assertFalse(TgBackup.kunciDiekspor(TgBackup.KEY_BACKUP_TERTUNDA));
        assertFalse(TgBackup.kunciDiekspor(TgBackup.KEY_TUNDA_JAM_HITUNG));
        assertFalse(TgBackup.kunciDiekspor("alarm_throttle_elapsed"));
        assertFalse(TgBackup.kunciDiekspor("alarm_throttle_waktu_elapsed"));
        assertFalse(TgBackup.kunciDiekspor("boot_throttle_elapsed"));
        assertFalse(TgBackup.kunciDiekspor("boot_throttle_wall"));
        assertFalse(TgBackup.kunciDiekspor(null));
        assertTrue(TgBackup.kunciDiekspor("auto_start"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains("admin_token"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains("tg_token"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains("tg_chat"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains("tg_pass"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains("pin_hash"));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains(TgBackup.KEY_ALARM_SECRET));
        assertTrue(TgBackup.SECRET_PREF_KEYS.contains(LogActivity.KEY_CLIP_HASH));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(LogActivity.KEY_CLIP_KEDALUWARSA));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(ServerService.KEY_WV_DL_GAGAL_AT));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(TgBot.KEY_TG_MENU_FP));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(TgBot.KEY_TG_OFFSET_BOT_ID));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(ServerService.KEY_TLS_DIR));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(SettingsActivity.KEY_GAGAL_IMPOR_PETA));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(Updater.KEY_BIN_FALLBACK_FOR));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(Updater.KEY_BIN_FALLBACK_AT));
        assertTrue(TgBackup.TAK_DIEKSPOR_KEYS.contains(Updater.KEY_CEK_GANGGUAN_AT));
    }

    @Test
    public void tulisBalikRestorePertahankanMentahAudit3676() {
        // Audit 3676: ciphertext mentah dipertahankan walau
        // dekripsi terbaca kosong / enkripsi gagal plaintext.
        assertEquals("enc1:abc", TgBackup.nilaiTulisBalikRestore(
                "enc1:abc", ""));
        assertEquals("enc1:abc", TgBackup.nilaiTulisBalikRestore(
                "enc1:abc", "plaintext"));
        assertEquals("", TgBackup.nilaiTulisBalikRestore("", "x"));
        assertEquals("baru", TgBackup.nilaiTulisBalikRestore(null, "baru"));
    }

    @Test
    public void nilaiEncWarisanPolosAudit3603() {
        assertTrue(TgBackup.nilaiEncWarisanPolos("enc1:sesuatu"));
        assertTrue(TgBackup.nilaiEncWarisanPolos("enc1:"));
        assertTrue(TgBackup.nilaiEncWarisanPolos("enc1:abc"));
        // Audit 3603: 40 byte terdekode = bentuk sah.
        StringBuilder sbSah = new StringBuilder("enc1:");
        for (int i = 0; i < 13; i++) {
            sbSah.append("QUJD");
        }
        String sah = sbSah.append("QQ==").toString();
        assertFalse(TgBackup.nilaiEncWarisanPolos(sah));
        assertFalse(TgBackup.nilaiEncWarisanPolos("polos"));
        assertFalse(TgBackup.nilaiEncWarisanPolos(null));
    }

    @Test
    public void bungkusUlangEncTakTerbukaAudit3677() {
        // Audit 3677: enc1: + 40 aksara base64 kanonik.
        StringBuilder sb = new StringBuilder("enc1:");
        for (int i = 0; i < 10; i++) {
            sb.append("QUJD");
        }
        String polos = sb.toString();
        assertTrue(TgBackup.bungkusUlangEncTakTerbuka(
                TgBackup.KEY_TG_PASS, polos, null));
        // Audit 3677: terbaca = ciphertext sungguhan, jangan dibungkus.
        assertFalse(TgBackup.bungkusUlangEncTakTerbuka(
                TgBackup.KEY_TG_PASS, polos, "sandi"));
        // Audit 3677: kunci lain tak ikut dibungkus.
        assertFalse(TgBackup.bungkusUlangEncTakTerbuka(
                TgBackup.KEY_TG_TOKEN, polos, null));
        // Audit 3677: bentuk tak sah sudah jalur warisan polos lama.
        assertFalse(TgBackup.bungkusUlangEncTakTerbuka(
                TgBackup.KEY_TG_PASS, "enc1:abc", null));
        assertFalse(TgBackup.bungkusUlangEncTakTerbuka(
                TgBackup.KEY_TG_PASS, null, null));
    }

    @Test
    public void stagingRollbackUnikAudit3602() {
        assertFalse(TgBackup.namaStagingRollback("key.pem", "u1")
                .equals(TgBackup.namaStagingRollback("key.pem", "u2")));
        assertTrue(TgBackup.isStagingRollback(
                TgBackup.namaStagingRollback("key.pem", "u1")));
        assertTrue(TgBackup.isStagingRollback("key.pem.rollback-tmp"));
        assertFalse(TgBackup.isStagingRollback("key.pem"));
        assertFalse(TgBackup.isStagingRollback(null));
    }

    @Test
    public void entriStagingKunciPrivatAudit3678() {
        assertTrue(TgBackup.entriStagingKunciPrivat("tls/key.pem"));
        assertTrue(TgBackup.entriStagingKunciPrivat("tls/ca-key.pem"));
        assertTrue(TgBackup.entriStagingKunciPrivat("rsa_key.pem"));
        assertTrue(TgBackup.entriStagingKunciPrivat("rsa_key.der"));
        assertFalse(TgBackup.entriStagingKunciPrivat("tls/cert.pem"));
        assertFalse(TgBackup.entriStagingKunciPrivat("tls/ca.pem"));
        assertFalse(TgBackup.entriStagingKunciPrivat(
                "attachments/uuid/berkas"));
        assertFalse(TgBackup.entriStagingKunciPrivat(null));
    }

    @Test
    public void backupTakKehilanganIsiAudit3601() {
        assertTrue(TgBackup.entriKosongTetapMasuk("attachments/u/f"));
        assertTrue(TgBackup.entriKosongTetapMasuk("tls/cert.pem"));
        // Audit 3743: rsa_key kosong tak ikut backup.
        assertFalse(TgBackup.entriKosongTetapMasuk("rsa_key.pem"));
        assertFalse(TgBackup.entriKosongTetapMasuk("rsa_key.der"));
        assertTrue(TgBackup.kunciRsaKosong("rsa_key.pem", 0));
        assertFalse(TgBackup.kunciRsaKosong("rsa_key.pem", 10));
        assertFalse(TgBackup.kunciRsaKosong(
                "attachments/u/f", 0));
        assertFalse(TgBackup.entriKosongTetapMasuk("db.sqlite3-wal"));
        assertFalse(TgBackup.entriKosongTetapMasuk("db.sqlite3-shm"));
        assertTrue(TgBackup.galatSnapshotDeterministik(
                "lampiran symlink berkas ke luar folder data"));
    }

    @Test
    public void tmpYatimPerluSapuAudit3600() {
        assertTrue(TgBackup.tmpYatimPerluSapu(
                TgBackup.namaTmpEnkripsi("backup-telegram-x.enc", "u1")));
        assertTrue(TgBackup.tmpYatimPerluSapu("vwtg-dec-u1-x.tmp"));
        assertTrue(TgBackup.tmpYatimPerluSapu("vwtg-plain-u1-x.tmp"));
        assertFalse(TgBackup.tmpYatimPerluSapu("lain.tmp"));
        assertFalse(TgBackup.tmpYatimPerluSapu("vwtg-enc-u1-x.enc"));
        assertFalse(TgBackup.tmpYatimPerluSapu(null));
    }

    @Test
    public void entriEkstrakGandaAudit3599() {
        java.util.Set<String> terlihat = new java.util.HashSet<>();
        assertFalse(TgBackup.entriEkstrakGanda(terlihat, "db.sqlite3"));
        assertTrue(TgBackup.entriEkstrakGanda(terlihat, "db.sqlite3"));
        assertFalse(TgBackup.entriEkstrakGanda(terlihat, null));
    }

    @Test
    public void normalisasiEntriZip_segmenTitikAudit3598() {
        assertEquals("attachments/u/f", TgBackup.normalisasiEntriZip(
                "attachments/./u/f"));
        assertEquals("attachments/u/f", TgBackup.normalisasiEntriZip(
                "attachments//u//f"));
        assertEquals("sends/u/f", TgBackup.normalisasiEntriZip(
                "./sends/./u/f"));
        assertEquals("tls/cert.pem", TgBackup.normalisasiEntriZip(
                "tls/./cert.pem"));
    }

    @Test
    public void normalisasiEntriZip_terimaTopLevel() {
        assertEquals("db.sqlite3", TgBackup.normalisasiEntriZip("db.sqlite3"));
        assertEquals("db.sqlite3-wal", TgBackup.normalisasiEntriZip("db.sqlite3-wal"));
        assertEquals("db.sqlite3-shm", TgBackup.normalisasiEntriZip("db.sqlite3-shm"));
        assertEquals("tls/cert.pem", TgBackup.normalisasiEntriZip("tls/cert.pem"));
        assertEquals("tls/ca.pem", TgBackup.normalisasiEntriZip("tls/ca.pem"));
        assertEquals("app-config.json", TgBackup.normalisasiEntriZip("app-config.json"));
    }

    @Test
    public void normalisasiEntriZip_kupasFolderPembungkus() {
        assertEquals("db.sqlite3",
                TgBackup.normalisasiEntriZip("vaultwarden/db.sqlite3"));
        assertEquals("tls/cert.pem",
                TgBackup.normalisasiEntriZip("vaultwarden/tls/cert.pem"));
        assertEquals("app-config.json",
                TgBackup.normalisasiEntriZip("data/app-config.json"));
    }

    @Test
    public void normalisasiEntriZip_tolakLicikDanAsing() {
        assertEquals(null, TgBackup.normalisasiEntriZip(null));
        assertEquals(null, TgBackup.normalisasiEntriZip(""));
        assertEquals(null, TgBackup.normalisasiEntriZip("../evil.sqlite3"));
        assertEquals(null, TgBackup.normalisasiEntriZip("a/../../evil"));
        assertEquals(null, TgBackup.normalisasiEntriZip("C:/data/db.sqlite3"));
        assertEquals("db.sqlite3", TgBackup.normalisasiEntriZip("/db.sqlite3"));
        assertEquals(null, TgBackup.normalisasiEntriZip("foto.jpg"));
        assertEquals("db.sqlite3", TgBackup.normalisasiEntriZip("backups/db.sqlite3"));
    }

    @Test
    public void verifikasiZip_terimaBackupValid() throws Exception {
        File zip = File.createTempFile("vwbaik", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));

            byte[] magic = "SQLite format 3\0isi-palsu".getBytes("UTF-8");
            zos.write(magic);
            zos.write(new byte[1024 - magic.length]);
            zos.closeEntry();
        }
        assertNull(TgBackup.verifikasiZip(zip));
        zip.delete();
    }

    @Test
    public void extractFileId_dariJsonDanFallbackManual() {
        String json = "{\"ok\":true,\"result\":{\"document\":{"
                + "\"file_id\":\"ABC123\",\"file_name\":\"b.zip\"},"
                + "\"chat\":{\"id\":1}}}";
        assertEquals("ABC123", TgBackup.extractFileId(json));
        assertEquals("", TgBackup.extractFileId("{\"ok\":false}"));
        assertEquals("", TgBackup.extractFileId(null));
        assertEquals("", TgBackup.extractFileId("bukan json"));

        assertEquals("ZZZ9", TgBackup.extractFileId(
                "bla \"document\":{\"file_id\":\"ZZZ9\"} ekor"));
    }

    @Test
    public void extractFileId_jalurManualTakAmbilFileIdThumb() {
        // Audit 3139: fallback manual dulu mengambil file_id
        // pertama sesudah "document" - milik thumb/saudara.
        // Badan sengaja dibuat tak valid JSON agar jalur
        // JSONObject gagal dan fallback manual yang jalan.
        assertEquals("DOC123", TgBackup.extractFileId(
                "bla \"document\":{\"file_id\":\"DOC123\","
                + "\"thumb\":{\"file_id\":\"THUMB999\"}} ekor"));
        assertEquals("", TgBackup.extractFileId(
                "bla \"document\":{\"thumb\":{\"file_id\":\"THUMB999\"}} ekor"));
        assertEquals("", TgBackup.extractFileId(
                "bla \"document\":{\"file_name\":\"b.zip\"},"
                + "\"photo\":{\"file_id\":\"PHOTO1\"} ekor"));
        assertEquals("DOC7", TgBackup.extractFileId(
                "bla \"document\":{\"file_name\":\"a{b}c\","
                + "\"file_id\":\"DOC7\"} ekor"));
        // Audit 3139 (tindak lanjut): badan tanpa document
        // (result.file_id) tetap dicari di seluruh badan -
        // sempat kembali "" dan mematahkan fileIdBatch.
        assertEquals("FID1", TgBackup.extractFileId(
                "bla \"result\":{\"file_id\":\"FID1\"} ekor"));
    }

    @Test
    public void fileIdBatch_chatTerakhirRaguMemakaiKonfirmasiSebelumnya() {
        // Audit 1700: akumulasi per batch mulai dari "" -
        // respons ragu ("") tidak menghapus konfirmasi chat
        // sebelumnya, dan konfirmasi yang ada bertahan.
        String batch = "";
        batch = TgBackup.fileIdBerikutnya(batch,
                "{\"ok\":true,\"result\":{\"file_id\":\"FID-BATCH\"}}");
        batch = TgBackup.fileIdBerikutnya(batch, "");
        assertEquals("FID-BATCH", batch);
        String kosong = TgBackup.fileIdBerikutnya("", "");
        assertEquals("", kosong);
    }

    @Test
    public void fileIdBerikutnya_ekstrakBaruAtauPertahankan() {
        String json = "{\"ok\":true,\"result\":{\"document\":{"
                + "\"file_id\":\"BARU1\",\"file_name\":\"b.zip\"}}}";
        // Respons berisi file_id sah → dipakai untuk chat berikutnya.
        assertEquals("BARU1", TgBackup.fileIdBerikutnya(null, json));
        assertEquals("BARU1", TgBackup.fileIdBerikutnya("LAMA9", json));
        // Respons tanpa file_id → yang dikenal dipertahankan.
        assertEquals("LAMA9", TgBackup.fileIdBerikutnya("LAMA9", "{\"ok\":false}"));
        assertEquals("LAMA9", TgBackup.fileIdBerikutnya("LAMA9", null));
        assertEquals("LAMA9", TgBackup.fileIdBerikutnya("LAMA9", "bukan json"));
        // Belum ada yang dikenal dan respons kosong → tetap null (unggah penuh).
        assertNull(TgBackup.fileIdBerikutnya(null, "{\"ok\":false}"));
        assertNull(TgBackup.fileIdBerikutnya(null, null));
    }

    @Test
    public void kirimDokumenById_paramTerenkodeBenar() throws Exception {
        assertEquals("chat_id=-100123&document=ABC123",
                TgBackup.paramDokumenById("-100123", "ABC123"));
        // Karakter khas file_id dan spasi terenkode sebagai form-urlencoded.
        assertEquals("chat_id=42&document=A%2BB%2FC%3D",
                TgBackup.paramDokumenById("42", "A+B/C="));
    }

    @Test
    public void bacaTerbatas_tolakMelebihiBatas() throws Exception {
        byte[] kecil = new byte[100];
        assertEquals(100, TgBackup.bacaTerbatas(
                new java.io.ByteArrayInputStream(kecil), 1024).length);
        byte[] besar = new byte[TgBackup.BATAS_CONFIG_JSON + 1];
        try {
            TgBackup.bacaTerbatas(
                    new java.io.ByteArrayInputStream(besar), TgBackup.BATAS_CONFIG_JSON);
            org.junit.Assert.fail("wajib lempar IOException saat over-batas");
        } catch (java.io.IOException diharapkan) {
        }
    }

    @Test
    public void satuDesimal_formatSamaSepertiDulu() {
        assertEquals("1.5 KB", TgBackup.satuDesimal(1536, 1024, "KB"));
        assertEquals("2.0 MB", TgBackup.satuDesimal(2 * 1048576, 1048576, "MB"));
        assertEquals("1.0 GB", TgBackup.satuDesimal(1073741824, 1073741824, "GB"));
        // Keluaran humanBytes untuk nilai yang sama dikunci satu-satunya di
        // humanBytes_skalaBenar — jangan diduplikasi di sini agar perubahan
        // perilaku cukup disunting di satu tempat.
    }

    @Test
    public void adaSegmenDotDot_bedakanSubstringDanTraversal() {
        assertTrue(TgBackup.adaSegmenDotDot(".."));
        assertTrue(TgBackup.adaSegmenDotDot("../x"));
        assertTrue(TgBackup.adaSegmenDotDot("a/../b"));
        assertTrue(TgBackup.adaSegmenDotDot("a/../../evil"));
        assertFalse(TgBackup.adaSegmenDotDot("my..folder/x"));
        assertFalse(TgBackup.adaSegmenDotDot("db.sqlite3"));
        assertFalse(TgBackup.adaSegmenDotDot("tls/cert.pem"));
    }

    @Test
    public void normalisasiEntriZip_terimaNamaTitikGandaSah() {
        assertEquals("db.sqlite3",
                TgBackup.normalisasiEntriZip("my..folder/db.sqlite3"));
    }

    @Test
    public void normalisasiEntriZip_tolakSiblingLicik() {

        assertEquals(null, TgBackup.normalisasiEntriZip("../vaultwarden-evil/x"));
        assertEquals(null, TgBackup.normalisasiEntriZip("db.sqlite3/../../evil"));
    }

    @Test
    public void verifikasiZip_tolakEntriGandaAudit3630() throws Exception {
        File zip = File.createTempFile("vwganda", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));
            byte[] magic = "SQLite format 3\0isi-palsu".getBytes("UTF-8");
            zos.write(magic);
            zos.write(new byte[1024 - magic.length]);
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("backup/db.sqlite3"));
            zos.write(magic);
            zos.write(new byte[1024 - magic.length]);
            zos.closeEntry();
        }
        // Audit 3630: backup/db.sqlite3 ternormalisasi sama
        // dengan db.sqlite3 - yang diverifikasi bisa beda
        // dari yang dipasang, wajib ditolak.
        assertNotNull(TgBackup.verifikasiZip(zip));
        zip.delete();
    }

    @Test
    public void verifikasiZip_tolakEntriSampingKorup() throws Exception {
        File zip = File.createTempFile("vwkorup2", ".zip");
        byte[] isiLampiran = new byte[4096];
        for (int i = 0; i < isiLampiran.length; i++) {
            isiLampiran[i] = (byte) (i % 251);
        }
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(isiLampiran);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));
            byte[] magic = "SQLite format 3\0isi-palsu".getBytes("UTF-8");
            zos.write(magic);
            zos.write(new byte[1024 - magic.length]);
            zos.closeEntry();
            ZipEntry lampiran = new ZipEntry("attachments/uji.bin");
            lampiran.setMethod(ZipEntry.STORED);
            lampiran.setSize(isiLampiran.length);
            lampiran.setCrc(crc.getValue());
            zos.putNextEntry(lampiran);
            zos.write(isiLampiran);
            zos.closeEntry();
        }
        assertNull(TgBackup.verifikasiZip(zip));
        byte[] mentah = java.nio.file.Files.readAllBytes(zip.toPath());
        String nama = "attachments/uji.bin";
        int posNama = -1;
        cari:
        for (int i = 0; i + nama.length() <= mentah.length; i++) {
            for (int j = 0; j < nama.length(); j++) {
                if (mentah[i + j] != (byte) nama.charAt(j)) {
                    continue cari;
                }
            }
            posNama = i;
            break;
        }
        org.junit.Assert.assertTrue(posNama > 0);
        int ekstra = (mentah[posNama - 2] & 0xff) | ((mentah[posNama - 1] & 0xff) << 8);
        int awalData = posNama + nama.length() + ekstra;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(zip, "rw")) {
            raf.seek(awalData + 100);
            int b = raf.read();
            raf.seek(awalData + 100);
            raf.write(b ^ 0xff);
        }
        assertNotNull(TgBackup.verifikasiZip(zip));
        zip.delete();
    }

    @Test
    public void verifikasiZip_tolakKorup() throws Exception {
        assertNotNull(TgBackup.verifikasiZip(null));
        assertNotNull(TgBackup.verifikasiZip(new File("/tidak/ada.zip")));
        File tanpaDb = File.createTempFile("vwtanpadb", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tanpaDb))) {
            zos.putNextEntry(new ZipEntry("catatan.txt"));
            zos.write("halo".getBytes("UTF-8"));
            zos.closeEntry();
        }
        assertNotNull(TgBackup.verifikasiZip(tanpaDb));
        tanpaDb.delete();
        File headerSalah = File.createTempFile("vwsalah", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(headerSalah))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));
            zos.write("bukan-database-palsu-!!".getBytes("UTF-8"));
            zos.closeEntry();
        }
        assertNotNull(TgBackup.verifikasiZip(headerSalah));
        headerSalah.delete();
        File sampah = File.createTempFile("vwsampah", ".zip");
        try (FileOutputStream o = new FileOutputStream(sampah)) {
            o.write("bukan zip sama sekali".getBytes("UTF-8"));
        }
        assertNotNull(TgBackup.verifikasiZip(sampah));
        sampah.delete();
    }

    @Test
    public void verifikasiIsiDbZip_tolakTanpaDbDanSampah() throws Exception {
        assertNotNull(TgBackup.verifikasiIsiDbZip(null));
        assertNotNull(TgBackup.verifikasiIsiDbZip(new File("/tidak/ada.zip")));
        File tanpaDb = File.createTempFile("vwisitanpadb", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tanpaDb))) {
            zos.putNextEntry(new ZipEntry("catatan.txt"));
            zos.write("halo".getBytes("UTF-8"));
            zos.closeEntry();
        }
        assertNotNull(TgBackup.verifikasiIsiDbZip(tanpaDb));
        tanpaDb.delete();
        File sampah = File.createTempFile("vwisisampah", ".zip");
        try (FileOutputStream o = new FileOutputStream(sampah)) {
            o.write("bukan zip sama sekali".getBytes("UTF-8"));
        }
        assertNotNull(TgBackup.verifikasiIsiDbZip(sampah));
        sampah.delete();
        File berisiDb = File.createTempFile("vwisiberisi", ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(berisiDb))) {
            zos.putNextEntry(new ZipEntry("db.sqlite3"));
            zos.write("SQLite format 3\0".getBytes("UTF-8"));
            zos.closeEntry();
        }
        assertNull(TgBackup.verifikasiIsiDbZip(berisiDb));
        berisiDb.delete();
    }

    @Test
    public void jamStbWajar_tolakReset2015() {
        assertFalse(TgBackup.jamStbWajar(1420070424000L));
        assertTrue(TgBackup.jamStbWajar(TgBackup.BATAS_JAM_WAJAR_MS));
        assertTrue(TgBackup.jamStbWajar(System.currentTimeMillis()));
    }

    @Test
    public void pesanGalatBackup_jamWajarPakaiIntiSekali() {

        String out = TgBackup.pesanGalatBackup(new java.io.IOException("jaringan putus"));
        assertTrue(out.startsWith("Backup gagal: jaringan putus"));
    }

    @Test
    public void pesanJamStbSalah_sebutCaraBetulkan() {
        String pesan = TgBackup.pesanJamStbSalah(1420070424000L);
        assertTrue(pesan.contains("Tanggal & jam STB salah"));
        assertTrue(pesan.contains("otomatis"));
        assertTrue(pesan.contains("2015"));
    }

    @Test
    public void pesanPenting_utamakanKabarKritis() {
        assertTrue(TgBackup.pesanPenting("Restore gagal: file rusak."));
        assertTrue(TgBackup.pesanPenting("PIN terkunci sementara."));
        assertTrue(TgBackup.pesanPenting("Server berhenti: gagal restart 5x."));
        assertFalse(TgBackup.pesanPenting("Server jalan."));
        assertFalse(TgBackup.pesanPenting("Backup harian terunggah."));
        assertFalse(TgBackup.pesanPenting(null));
        assertFalse(TgBackup.pesanPenting(""));
    }

    @Test
    public void copyFile_menyalinUtuhDenganPanjangSama() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwcopy").toFile();
        java.io.File asal = new java.io.File(dir, "asal.bin");
        java.io.File salin = new java.io.File(dir, "salin.bin");
        byte[] isi = new byte[70000];
        new java.util.Random(7).nextBytes(isi);
        java.io.FileOutputStream fos = new java.io.FileOutputStream(asal);
        fos.write(isi);
        fos.close();
        TgBackup.copyFile(asal, salin);
        assertEquals(asal.length(), salin.length());
        assertEquals(isi.length, (int) salin.length());
        org.junit.Assert.assertArrayEquals(isi,
                java.nio.file.Files.readAllBytes(salin.toPath()));
    }

    @Test
    public void copyFile_gagalTujuanLamaTetapUtuh() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwcopy2").toFile();
        java.io.File tujuan = new java.io.File(dir, "tujuan.bin");
        java.io.FileOutputStream fos = new java.io.FileOutputStream(tujuan);
        fos.write("UTUH".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        fos.close();
        boolean lempar = false;
        try {
            TgBackup.copyFile(new java.io.File(dir, "tiada.bin"), tujuan);
        } catch (Exception e) {
            lempar = true;
        }
        assertTrue(lempar);
        assertEquals("UTUH", new String(java.nio.file.Files.readAllBytes(tujuan.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        String[] sisa = dir.list();
        assertEquals(1, sisa.length);
    }

    @Test
    public void bersihkanSisaSalin_hapusYatimTuaSaja() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwsalin").toFile();
        long kini = System.currentTimeMillis();
        java.io.File yatim = new java.io.File(dir, "ca.pem.salin-abc123");
        java.io.File hidup = new java.io.File(dir, "cert.pem.salin-def456");
        java.io.File biasa = new java.io.File(dir, "ca.pem");
        for (java.io.File f : new java.io.File[]{yatim, hidup, biasa}) {
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
            fos.write(1);
            fos.close();
        }
        assertTrue(yatim.setLastModified(kini - 2 * 3600_000L));
        assertTrue(hidup.setLastModified(kini));
        assertTrue(biasa.setLastModified(kini - 2 * 3600_000L));
        assertEquals(1, TgBackup.bersihkanSisaSalin(dir, kini));
        assertFalse(yatim.exists());
        assertTrue(hidup.exists());
        assertTrue(biasa.exists());
        assertEquals(0, TgBackup.bersihkanSisaSalin(null, kini));
    }

    @Test
    public void bersihkanSisaSalin_berkasPenggunaSelamat() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwsalin2").toFile();
        long kini = System.currentTimeMillis();
        java.io.File pengguna = new java.io.File(dir, "catatan.salin-lama");
        java.io.File pengguna2 = new java.io.File(dir, "arsip.salin-XYZ");
        java.io.File yatim = new java.io.File(dir, "db.sqlite3.salin-9f3a");
        for (java.io.File f : new java.io.File[]{pengguna, pengguna2, yatim}) {
            java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
            fos.write(1);
            fos.close();
            assertTrue(f.setLastModified(kini - 2 * 3600_000L));
        }
        assertEquals(1, TgBackup.bersihkanSisaSalin(dir, kini));
        assertTrue(pengguna.exists());
        assertTrue(pengguna2.exists());
        assertFalse(yatim.exists());
    }

    @Test
    public void namaSisaSalin_polaPersis() {
        assertTrue(TgBackup.namaSisaSalin("ca.pem.salin-abc123"));
        assertTrue(TgBackup.namaSisaSalin("db.salin-0"));
        assertFalse(TgBackup.namaSisaSalin("catatan.salin-lama"));
        assertFalse(TgBackup.namaSisaSalin("arsip.salin-XYZ"));
        assertFalse(TgBackup.namaSisaSalin(".salin-abc"));
        assertFalse(TgBackup.namaSisaSalin("ca.pem.salin-"));
        assertFalse(TgBackup.namaSisaSalin("ca.pem"));
        assertFalse(TgBackup.namaSisaSalin(null));
    }

    @Test
    public void batasiSapuSalin_buangTerlamaBilaPenuh() {
        java.util.Map<String, Long> cadangan =
                new java.util.HashMap<>(TgBackup.terakhirSapuSalin);
        try {
            TgBackup.terakhirSapuSalin.clear();
            long kini = System.currentTimeMillis();
            for (int i = 0; i < TgBackup.BATAS_SAPU_SALIN + 10; i++) {
                TgBackup.terakhirSapuSalin.put("/snap-" + i, kini - i);
            }
            TgBackup.batasiSapuSalin();
            assertEquals(TgBackup.BATAS_SAPU_SALIN,
                    TgBackup.terakhirSapuSalin.size());
            assertTrue(TgBackup.terakhirSapuSalin.containsKey("/snap-0"));
            assertFalse(TgBackup.terakhirSapuSalin.containsKey("/snap-265"));
            TgBackup.batasiSapuSalin();
            assertEquals(TgBackup.BATAS_SAPU_SALIN,
                    TgBackup.terakhirSapuSalin.size());
        } finally {
            TgBackup.terakhirSapuSalin.clear();
            TgBackup.terakhirSapuSalin.putAll(cadangan);
        }
    }

    @Test
    public void potretKembalikanTls_bulatkembali() throws Exception {
        java.io.File tls = java.nio.file.Files.createTempDirectory("vwtls").toFile();
        tulisTeks(new java.io.File(tls, "ca.pem"), "CA-LAMA");
        tulisTeks(new java.io.File(tls, "key.pem"), "KEY-LAMA");
        java.util.Map<String, byte[]> potret = TgBackup.potretTls(tls);

        tulisTeks(new java.io.File(tls, "ca.pem"), "CA-ZIP");
        tulisTeks(new java.io.File(tls, "cert.pem"), "CERT-ZIP");
        // Audit 3391: rollback lengkap mengembalikan daftar kosong.
        assertTrue(TgBackup.kembalikanTls(tls, potret).isEmpty());
        assertEquals("CA-LAMA", bacaTeks(new java.io.File(tls, "ca.pem")));
        assertEquals("KEY-LAMA", bacaTeks(new java.io.File(tls, "key.pem")));
        assertFalse(new java.io.File(tls, "cert.pem").exists());

        assertTrue(TgBackup.kembalikanTls(tls, null).isEmpty());
        assertEquals("CA-LAMA", bacaTeks(new java.io.File(tls, "ca.pem")));
    }

    @Test
    public void kembalikanTls_gagalSebagianAudit3391() throws Exception {
        // Audit 3391: rollback gagal sebagian wajib dilaporkan lewat
        // nilai balik, bukan hanya log - pesan restore tak boleh
        // mengklaim TLS dikembalikan padahal campuran.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwtls3391").toFile();
        try {
            // Audit 3391: (a) tlsDir berupa berkas biasa - staging gagal, abort.
            java.io.File berkasBiasa = new java.io.File(dir, "bukan-dir");
            tulisTeks(berkasBiasa, "x");
            java.util.Map<String, byte[]> potretSempit =
                    new java.util.HashMap<>();
            potretSempit.put("ca.pem", "CA-LAMA".getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            assertEquals(java.util.Collections.singletonList("ca.pem"),
                    TgBackup.kembalikanTls(berkasBiasa, potretSempit));
            assertEquals("x", bacaTeks(berkasBiasa));

            // Audit 3391: (b) cert.pem live berupa direktori tak-kosong - hapus
            // Audit 3391: gagal, sementara ca.pem/key.pem tetap dikembalikan.
            java.io.File tls = java.nio.file.Files.createTempDirectory("vwtls3391b").toFile();
            try {
                tulisTeks(new java.io.File(tls, "ca.pem"), "CA-LAMA");
                tulisTeks(new java.io.File(tls, "key.pem"), "KEY-LAMA");
                java.util.Map<String, byte[]> potret = TgBackup.potretTls(tls);
                tulisTeks(new java.io.File(tls, "ca.pem"), "CA-ZIP");
                tulisTeks(new java.io.File(tls, "key.pem"), "KEY-ZIP");
                java.io.File certDir = new java.io.File(tls, "cert.pem");
                org.junit.Assert.assertTrue(certDir.mkdirs());
                tulisTeks(new java.io.File(certDir, "isi.txt"), "y");
                assertEquals(java.util.Collections.singletonList("cert.pem"),
                        TgBackup.kembalikanTls(tls, potret));
                assertEquals("CA-LAMA", bacaTeks(new java.io.File(tls, "ca.pem")));
                assertEquals("KEY-LAMA", bacaTeks(new java.io.File(tls, "key.pem")));
                assertTrue(certDir.isDirectory());
            } finally {
                TgBackup.hapusPohon(tls);
            }
        } finally {
            TgBackup.hapusPohon(dir);
        }
    }

    // Audit 3441: kembalikanPasanganTls - kedua cabang substansi
    // Audit 3441: yang selama ini tak pernah dieksekusi tes:
    // Audit 3441: (a) both-present - potret berisi KEDUA anggota
    // Audit 3441: satu pasangan, pulihkan atomik; (b) both-absent -
    // Audit 3441: potret tak berisi satu pun anggota pasangan
    // Audit 3441: tapi live ada, hapus keduanya; (c) both-absent
    // Audit 3441: dengan live berupa direktori tak-kosong - hapus
    // Audit 3441: gagal, tercatat di daftar gagal (cermin H3(b)).
    // Audit 3441: Tes lama hanya menyentuh early-return campuran
    // Audit 3441: (potret {ca.pem, key.pem} untuk kedua pasangan).
    @Test
    public void kembalikanPasanganTls_bothPresentDanBothAbsentAudit3441() throws Exception {
        // Audit 3441: (a) potret 6 berkas penuh + live diubah ->
        // Audit 3441: pulihkan atomik kedua pasangan.
        java.io.File tls = java.nio.file.Files.createTempDirectory("vwtls3441a").toFile();
        try {
            tulisTeks(new java.io.File(tls, "ca.pem"), "CA-LAMA");
            tulisTeks(new java.io.File(tls, "ca-key.pem"), "CAKEY-LAMA");
            tulisTeks(new java.io.File(tls, "cert.pem"), "CERT-LAMA");
            tulisTeks(new java.io.File(tls, "key.pem"), "KEY-LAMA");
            tulisTeks(new java.io.File(tls, "ips.txt"), "IPS-LAMA");
            tulisTeks(new java.io.File(tls, "version.txt"), "VER-LAMA");
            java.util.Map<String, byte[]> potret = TgBackup.potretTls(tls);
            tulisTeks(new java.io.File(tls, "ca.pem"), "CA-ZIP");
            tulisTeks(new java.io.File(tls, "ca-key.pem"), "CAKEY-ZIP");
            tulisTeks(new java.io.File(tls, "cert.pem"), "CERT-ZIP");
            tulisTeks(new java.io.File(tls, "key.pem"), "KEY-ZIP");
            tulisTeks(new java.io.File(tls, "ips.txt"), "IPS-ZIP");
            tulisTeks(new java.io.File(tls, "version.txt"), "VER-ZIP");
            assertTrue(TgBackup.kembalikanTls(tls, potret).isEmpty());
            assertEquals("CA-LAMA", bacaTeks(new java.io.File(tls, "ca.pem")));
            assertEquals("CAKEY-LAMA", bacaTeks(new java.io.File(tls, "ca-key.pem")));
            assertEquals("CERT-LAMA", bacaTeks(new java.io.File(tls, "cert.pem")));
            assertEquals("KEY-LAMA", bacaTeks(new java.io.File(tls, "key.pem")));
            assertEquals("IPS-LAMA", bacaTeks(new java.io.File(tls, "ips.txt")));
            assertEquals("VER-LAMA", bacaTeks(new java.io.File(tls, "version.txt")));
        } finally {
            TgBackup.hapusPohon(tls);
        }

        // Audit 3441: (b) potret hanya {ca.pem, ca-key.pem} +
        // Audit 3441: live cert.pem/key.pem ada -> keduanya terhapus.
        java.io.File tlsB = java.nio.file.Files.createTempDirectory("vwtls3441b").toFile();
        try {
            tulisTeks(new java.io.File(tlsB, "ca.pem"), "CA-LAMA");
            tulisTeks(new java.io.File(tlsB, "ca-key.pem"), "CAKEY-LAMA");
            java.util.Map<String, byte[]> potretB = TgBackup.potretTls(tlsB);
            tulisTeks(new java.io.File(tlsB, "ca.pem"), "CA-ZIP");
            tulisTeks(new java.io.File(tlsB, "ca-key.pem"), "CAKEY-ZIP");
            tulisTeks(new java.io.File(tlsB, "cert.pem"), "CERT-ZIP");
            tulisTeks(new java.io.File(tlsB, "key.pem"), "KEY-ZIP");
            assertTrue(TgBackup.kembalikanTls(tlsB, potretB).isEmpty());
            assertEquals("CA-LAMA", bacaTeks(new java.io.File(tlsB, "ca.pem")));
            assertEquals("CAKEY-LAMA", bacaTeks(new java.io.File(tlsB, "ca-key.pem")));
            assertFalse(new java.io.File(tlsB, "cert.pem").exists());
            assertFalse(new java.io.File(tlsB, "key.pem").exists());
        } finally {
            TgBackup.hapusPohon(tlsB);
        }

        // Audit 3441: (c) seperti (b) tapi live cert.pem berupa
        // Audit 3441: direktori tak-kosong -> hapus gagal, tercatat.
        java.io.File tlsC = java.nio.file.Files.createTempDirectory("vwtls3441c").toFile();
        try {
            tulisTeks(new java.io.File(tlsC, "ca.pem"), "CA-LAMA");
            tulisTeks(new java.io.File(tlsC, "ca-key.pem"), "CAKEY-LAMA");
            java.util.Map<String, byte[]> potretC = TgBackup.potretTls(tlsC);
            tulisTeks(new java.io.File(tlsC, "ca.pem"), "CA-ZIP");
            tulisTeks(new java.io.File(tlsC, "ca-key.pem"), "CAKEY-ZIP");
            java.io.File certDir = new java.io.File(tlsC, "cert.pem");
            org.junit.Assert.assertTrue(certDir.mkdirs());
            tulisTeks(new java.io.File(certDir, "isi.txt"), "y");
            tulisTeks(new java.io.File(tlsC, "key.pem"), "KEY-ZIP");
            assertEquals(java.util.Collections.singletonList("cert.pem"),
                    TgBackup.kembalikanTls(tlsC, potretC));
            assertEquals("CA-LAMA", bacaTeks(new java.io.File(tlsC, "ca.pem")));
            assertEquals("CAKEY-LAMA", bacaTeks(new java.io.File(tlsC, "ca-key.pem")));
            assertTrue(certDir.isDirectory());
            assertFalse(new java.io.File(tlsC, "key.pem").exists());
        } finally {
            TgBackup.hapusPohon(tlsC);
        }
    }

    @Test
    public void teksGagalRollbackTlsAudit3391() {
        // Audit 3391: kosong berarti rollback lengkap (tak ada kalimat).
        assertEquals("", TgBackup.teksGagalRollbackTls(null));
        assertEquals("", TgBackup.teksGagalRollbackTls(
                java.util.Collections.<String>emptyList()));
        assertEquals(" Rollback TLS tak lengkap (cert.pem)"
                        + " - TLS mungkin campuran; periksa sertifikat lalu"
                        + " mulai ulang server.",
                TgBackup.teksGagalRollbackTls(
                        java.util.Collections.singletonList("cert.pem")));
        assertEquals(" Rollback TLS tak lengkap (a, b, c, ...)"
                        + " - TLS mungkin campuran; periksa sertifikat lalu"
                        + " mulai ulang server.",
                TgBackup.teksGagalRollbackTls(java.util.Arrays.asList(
                        "a", "b", "c", "d")));
    }

    @Test
    public void potretTls_berkasBesarDilewatiBerkasKecilTetapTerpotret()
            throws Exception {
        // Audit 3345: ca.pem 17x64 KB (>1 MB) tak lagi
        // menggagalkan seluruh potret - dilewati dengan
        // catatan, berkas kecil tetap terpotret.
        java.io.File tls = java.nio.file.Files.createTempDirectory("vwtls2").toFile();
        java.io.File besar = new java.io.File(tls, "ca.pem");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(besar)) {
            byte[] gumpal = new byte[64 * 1024];
            for (int i = 0; i < 17; i++) {
                fos.write(gumpal);
            }
        }
        tulisTeks(new java.io.File(tls, "key.pem"), "KEY-KECIL");
        java.util.List<String> dilewati = new java.util.ArrayList<>();
        java.util.Map<String, byte[]> potret =
                TgBackup.potretTls(tls, dilewati);
        org.junit.Assert.assertNotNull(potret);
        org.junit.Assert.assertFalse(potret.containsKey("ca.pem"));
        org.junit.Assert.assertTrue(potret.containsKey("key.pem"));
        org.junit.Assert.assertEquals(
                java.util.Collections.singletonList("ca.pem"), dilewati);
        // Audit 3345: jalur satu argumen yang sama (tanpa daftar) ikut
        // Audit 3345: mengembalikan potret sebagian, bukan null.
        org.junit.Assert.assertNotNull(TgBackup.potretTls(tls));
        tulisTeks(new java.io.File(tls, "ca.pem"), "CA-KECIL");
        java.util.Map<String, byte[]> potretKecil = TgBackup.potretTls(tls);
        org.junit.Assert.assertNotNull(potretKecil);
        org.junit.Assert.assertTrue(potretKecil.containsKey("ca.pem"));
        org.junit.Assert.assertTrue(potretKecil.containsKey("key.pem"));
    }

    @Test
    public void potretTls_semuaBerkasGagalTetapNull() throws Exception {
        // Audit 3345: bila SEMUA berkas gagal dibaca, potret
        // tetap null - rollback TLS tak melindungi apa-apa,
        // jadi pemanggil tetap membatalkan restore.
        java.io.File tls = java.nio.file.Files.createTempDirectory("vwtls3").toFile();
        for (String nama : new String[]{"ca.pem", "key.pem"}) {
            try (java.io.FileOutputStream fos =
                    new java.io.FileOutputStream(new java.io.File(tls, nama))) {
                byte[] gumpal = new byte[64 * 1024];
                for (int i = 0; i < 17; i++) {
                    fos.write(gumpal);
                }
            }
        }
        java.util.List<String> dilewati = new java.util.ArrayList<>();
        org.junit.Assert.assertNull(TgBackup.potretTls(tls, dilewati));
        org.junit.Assert.assertEquals(2, dilewati.size());
        org.junit.Assert.assertTrue(dilewati.contains("ca.pem"));
        org.junit.Assert.assertTrue(dilewati.contains("key.pem"));
        org.junit.Assert.assertNull(TgBackup.potretTls(tls));
    }

    @Test
    public void teksPotretTlsDilewati_kalimatDanPredikat() {
        // Audit 3345: kalimat peringatan potret sebagian -
        // kosong/null tak berbunyi, satu nama dikenali predikat
        // peringatan TLS (toast jujur), pesan pembatalan potret
        // tetap BUKAN peringatan (arah lempar Audit 3269/3297).
        assertEquals("", TgBackup.teksPotretTlsDilewati(null));
        assertEquals("", TgBackup.teksPotretTlsDilewati(
                java.util.Collections.<String>emptyList()));
        String kalimat = TgBackup.teksPotretTlsDilewati(
                java.util.Collections.singletonList("ca.pem"));
        assertTrue(kalimat.contains("Potret pengaman TLS melewati"));
        assertTrue(kalimat.contains("ca.pem"));
        assertTrue(TgBackup.pesanRestoreAdaPeringatanTls(
                "Restore selesai." + kalimat));
        assertFalse(TgBackup.pesanRestoreAdaPeringatanTls(
                "Restore dibatalkan: berkas TLS lama gagal dibaca untuk potret pengaman."));
    }

    private static void tulisTeks(java.io.File f, String isi) throws Exception {
        java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
        try {
            fos.write(isi.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            fos.close();
        }
    }

    private static String bacaTeks(java.io.File f) throws Exception {
        byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    public void normalisasiEntriZip_tolakBungkusBersarang() {

        assertEquals("db.sqlite3",
                TgBackup.normalisasiEntriZip("vaultwarden/db.sqlite3"));
        assertEquals("tls/cert.pem",
                TgBackup.normalisasiEntriZip("vaultwarden/tls/cert.pem"));

        assertEquals(null, TgBackup.normalisasiEntriZip("a/b/db.sqlite3"));
        assertEquals(null,
                TgBackup.normalisasiEntriZip("vaultwarden/sub/tls/cert.pem"));

        assertEquals("db.sqlite3", TgBackup.normalisasiEntriZip("./db.sqlite3"));
        assertEquals(null, TgBackup.normalisasiEntriZip("../db.sqlite3"));
    }

    @Test
    public void bolehUnduhUlangTelegram_batas20MB() {
        assertTrue(TgBackup.bolehUnduhUlangTelegram(-1));
        assertTrue(TgBackup.bolehUnduhUlangTelegram(0));
        assertTrue(TgBackup.bolehUnduhUlangTelegram(20L * 1024 * 1024));
        assertFalse(TgBackup.bolehUnduhUlangTelegram(20L * 1024 * 1024 + 1));
    }

    @Test
    public void kunciBackupDanRestoreSalingMengesampingkan() {

        assertTrue(TgBackup.kunciBackup());
        try {
            assertFalse(TgBackup.kunciRestore());
            assertFalse(TgBackup.kunciBackup());
        } finally {
            TgBackup.lepasBackup();
        }
        assertTrue(TgBackup.kunciRestore());
        try {
            assertFalse(TgBackup.kunciBackup());
        } finally {
            TgBackup.lepasRestore();
        }
    }

    @Test
    public void kunciRestoreSalingMengesampingkan() {
        assertTrue(TgBackup.kunciRestore());
        try {
            assertFalse(TgBackup.kunciRestore());
        } finally {
            TgBackup.lepasRestore();
        }
        assertTrue(TgBackup.kunciRestore());
        TgBackup.lepasRestore();
    }

    @Test
    public void pecahPesan_batasiPanjangDanJagaSurrogate() {
        java.util.List<String> satu = TgBackup.pecahPesan("halo", 4000);
        assertEquals(1, satu.size());
        assertEquals("halo", satu.get(0));
        StringBuilder panjang = new StringBuilder();
        for (int i = 0; i < 9000; i++) {
            panjang.append('a');
        }
        java.util.List<String> bagian = TgBackup.pecahPesan(
                panjang.toString(), TgBackup.BATAS_PESAN_TELEGRAM);
        assertEquals(3, bagian.size());
        assertEquals(4000, bagian.get(0).length());
        assertEquals(4000, bagian.get(1).length());
        assertEquals(1000, bagian.get(2).length());
        StringBuilder gabung = new StringBuilder();
        for (String b : bagian) {
            gabung.append(b);
        }
        assertEquals(panjang.toString(), gabung.toString());

        StringBuilder emoji = new StringBuilder();
        for (int i = 0; i < 3999; i++) {
            emoji.append('x');
        }
        emoji.append("\uD83D\uDE00rest");
        java.util.List<String> e = TgBackup.pecahPesan(emoji.toString(), 4000);
        assertEquals(2, e.size());
        assertEquals(3999, e.get(0).length());
        assertTrue(e.get(1).startsWith("\uD83D\uDE00"));
        assertEquals(1, TgBackup.pecahPesan("", 4000).size());
        assertEquals(1, TgBackup.pecahPesan(null, 4000).size());
    }

    @Test
    public void pecahPesan_utamakanNewlineDanGabungUtuh() {
        String msg = "baris1\nbaris2\nbaris3";
        java.util.List<String> b = TgBackup.pecahPesan(msg, 10);
        assertEquals(java.util.Arrays.asList("baris1\n", "baris2\n", "baris3"), b);
        StringBuilder gabung = new StringBuilder();
        for (String x : b) {
            gabung.append(x);
            assertTrue(x.length() <= 10);
        }
        assertEquals(msg, gabung.toString());
        assertTrue(TgBackup.ekorGrapheme('\u0301'));
        assertTrue(TgBackup.ekorGrapheme('\u200D'));
        assertFalse(TgBackup.ekorGrapheme('a'));
    }

    @Test
    public void bolehTulisRestore_hanyaDbDanTlsResmi() {
        assertTrue(TgBackup.bolehTulisRestore("db.sqlite3"));
        assertTrue(TgBackup.bolehTulisRestore("db.sqlite3-wal"));
        assertTrue(TgBackup.bolehTulisRestore("tls/cert.pem"));
        assertTrue(TgBackup.bolehTulisRestore("tls"));
        assertFalse(TgBackup.bolehTulisRestore("app-config.json"));
        assertFalse(TgBackup.bolehTulisRestore("db.sqlite3-evil"));
        assertFalse(TgBackup.bolehTulisRestore("tls/evil.sh"));
        assertFalse(TgBackup.bolehTulisRestore(null));
    }

    @Test
    public void backupOtomatisWajibPassword() {
        assertTrue(TgBackup.bolehBackupOtomatis("rahasia123"));
        assertTrue(TgBackup.bolehBackupOtomatis("  rahasia  "));
        assertFalse(TgBackup.bolehBackupOtomatis(""));
        assertFalse(TgBackup.bolehBackupOtomatis("   "));
        assertFalse(TgBackup.bolehBackupOtomatis(null));
        assertTrue(TgBackup.pesanTolakPlainOtomatis().contains("password"));
    }

    @Test
    public void jalurKanonikAmanAudit3446() throws Exception {
        // Audit 3446: satu aturan kanonik untuk cek pertama,
        // cek ulang sesudah mkdirs, dan cek pasang*.
        java.io.File basis = java.nio.file.Files.createTempDirectory("vwkanon").toFile();
        String basisKanon = basis.getCanonicalPath();
        String awalan = basisKanon + java.io.File.separator;
        java.io.File dalam = new java.io.File(basis, "sub/berkas.txt");
        assertTrue(dalam.getParentFile().mkdirs());
        assertTrue(dalam.createNewFile());
        assertTrue(TgBackup.jalurKanonikAman(dalam.getCanonicalPath(), basisKanon, awalan));
        assertTrue(TgBackup.jalurKanonikAman(basisKanon, basisKanon, awalan));
        assertFalse(TgBackup.jalurKanonikAman("/etc/passwd", basisKanon, awalan));
        assertFalse(TgBackup.jalurKanonikAman(null, basisKanon, awalan));
        assertFalse(TgBackup.jalurKanonikAman(basisKanon, null, awalan));
        assertFalse(TgBackup.jalurKanonikAman(basisKanon, basisKanon, null));
        // Audit 3446: symlink ditukar sesudah cek - tautan
        // ke /proc (ada di runner CI, bukan /data) kanoniknya
        // jatuh ke luar basis, jadi tertolak.
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    new java.io.File(basis, "tautan").toPath(),
                    new java.io.File("/proc").toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.io.File lewatTautan = new java.io.File(basis, "tautan/meminfo");
        assertFalse(TgBackup.jalurKanonikAman(
                lewatTautan.getCanonicalPath(), basisKanon, awalan));
    }

    @Test
    public void gantiAtomikKanonikAmanAudit3446() throws Exception {
        // Audit 3446: pindah biasa di dalam basis tetap
        // jalan; staging berupa tautan ke luar ditolak
        // tanpa menyentuh tujuan.
        java.io.File basis = java.nio.file.Files.createTempDirectory("vwganti").toFile();
        java.io.File dari = new java.io.File(basis, "a.restore-tmp");
        java.nio.file.Files.write(dari.toPath(),
                "ISI".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.io.File tujuan = new java.io.File(basis, "a.txt");
        assertTrue(TgBackup.gantiAtomikKanonikAman(basis, dari, tujuan));
        assertFalse(dari.exists());
        assertEquals("ISI", new String(java.nio.file.Files.readAllBytes(tujuan.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        java.io.File dariTautan = new java.io.File(basis, "b.restore-tmp");
        try {
            java.nio.file.Files.createSymbolicLink(dariTautan.toPath(),
                    new java.io.File("/proc/meminfo").toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        java.io.File tujuanTautan = new java.io.File(basis, "b.txt");
        assertFalse(TgBackup.gantiAtomikKanonikAman(basis, dariTautan, tujuanTautan));
        assertFalse(tujuanTautan.exists());
        assertTrue(dariTautan.exists() || java.nio.file.Files.isSymbolicLink(dariTautan.toPath()));
    }

    @Test
    public void pasangDbRestoreAtomikTolakStagingTautanKeluarAudit3446() throws Exception {
        // Audit 3446: staging DB berupa tautan ke luar
        // ditolak sebelum dibaca (checkpoint/integritas/
        // skema tak boleh membaca isi luar itu); DB lama utuh.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwtautan").toFile();
        java.io.File db = new java.io.File(dir, "db.sqlite3");
        java.nio.file.Files.write(db.toPath(),
                "DB-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    new java.io.File(dir, TgBackup.namaStagingRestore("db.sqlite3")).toPath(),
                    new java.io.File("/proc/meminfo").toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautanDibuat);
        String hasil = TgBackup.pasangDbRestoreAtomik(dir);
        assertTrue(hasil != null && hasil.contains("keluar folder data"));
        assertEquals("DB-LAMA", new String(java.nio.file.Files.readAllBytes(db.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void sidikBerkasAudit3446() throws Exception {
        // Audit 3446: sidik mengikat isi berkas - isi sama
        // = sidik sama, isi beda = sidik beda, hilang = null.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwsidik").toFile();
        java.io.File a = new java.io.File(dir, "a.zip");
        java.io.File b = new java.io.File(dir, "b.zip");
        java.io.File c = new java.io.File(dir, "c.zip");
        java.nio.file.Files.write(a.toPath(),
                "isi-satu".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(b.toPath(),
                "isi-satu".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(c.toPath(),
                "isi-dua".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String sa = TgBackup.sidikBerkas(a);
        assertNotNull(sa);
        assertEquals(sa, TgBackup.sidikBerkas(b));
        assertNotEquals(sa, TgBackup.sidikBerkas(c));
        assertEquals(64, sa.length());
        assertNull(TgBackup.sidikBerkas(new java.io.File(dir, "tak-ada.zip")));
        assertNull(TgBackup.sidikBerkas(null));
    }

    @Test
    public void perluPeringatanRewindAudit3445() {
        java.util.Set<String> a = new java.util.HashSet<>(
                java.util.Arrays.asList("u1", "u2"));
        java.util.Set<String> sama = new java.util.HashSet<>(
                java.util.Arrays.asList("u2", "u1"));
        java.util.Set<String> hilang = new java.util.HashSet<>(
                java.util.Arrays.asList("u1"));
        java.util.Set<String> bangkit = new java.util.HashSet<>(
                java.util.Arrays.asList("u1", "u2", "u3"));
        java.util.Set<String> kosong = new java.util.HashSet<>();
        // Audit 3445: sama -> diam; live kehilangan anggota
        // -> peringatan; backup membawa anggota baru ->
        // peringatan (bangkit sesudah dicabut).
        assertFalse(TgBackup.perluPeringatanRewind(a, sama));
        assertTrue(TgBackup.perluPeringatanRewind(a, hilang));
        assertTrue(TgBackup.perluPeringatanRewind(a, bangkit));
        // Audit 3445: live kosong = populasi baru di install
        // segar, bukan rewind - diam walau backup berisi data.
        assertFalse(TgBackup.perluPeringatanRewind(kosong, bangkit));
        assertFalse(TgBackup.perluPeringatanRewind(kosong, kosong));
        // Audit 3445: tak terbaca = tak bisa dibuktikan aman.
        assertTrue(TgBackup.perluPeringatanRewind(null, sama));
        assertTrue(TgBackup.perluPeringatanRewind(a, null));
        assertTrue(TgBackup.perluPeringatanRewind(null, null));
    }

    @Test
    public void skemaVaultwardenCocok_wajibTabelInti() {
        java.util.Set<String> lengkap = new java.util.HashSet<>(
                java.util.Arrays.asList("users", "ciphers", "folders",
                        "devices", "attachments", "sends"));
        org.junit.Assert.assertTrue(TgBackup.skemaVaultwardenCocok(lengkap));
        java.util.Set<String> kurang = new java.util.HashSet<>(
                java.util.Arrays.asList("users", "ciphers", "folders"));
        org.junit.Assert.assertFalse(TgBackup.skemaVaultwardenCocok(kurang));
        org.junit.Assert.assertFalse(TgBackup.skemaVaultwardenCocok(
                new java.util.HashSet<String>()));
        org.junit.Assert.assertFalse(TgBackup.skemaVaultwardenCocok(null));
    }

    @Test
    public void backupManualJugaWajibPassword() {
        assertTrue(TgBackup.pesanTolakPlainManual().contains("password"));
        assertFalse(TgBackup.pesanTolakPlainOtomatis().contains("manual"));
    }

    @Test
    public void semuaChatAmanTerimaDaftarMultiAkun() {
        assertTrue(TgBackup.semuaChatAman("123456789"));
        assertTrue(TgBackup.semuaChatAman("123,456"));
        assertTrue(TgBackup.semuaChatAman("123; @namabot"));
        assertFalse(TgBackup.semuaChatAman(""));
        assertFalse(TgBackup.semuaChatAman(null));
        assertFalse(TgBackup.semuaChatAman("123, abc"));
        assertFalse(TgBackup.semuaChatAman("1,2,3,4,5,6"));
        assertEquals(2, TgBackup.daftarChatTujuan("123, 456,123").size());
    }

    @Test
    public void kirimKeSatuChatAbaikanMasukanTakSah() {

        assertFalse(TgBackup.sendMessageKe(null, "123456789", "halo"));
        assertFalse(TgBackup.sendMessageKbKe(null, "123456789", "halo", null));
        assertFalse(TgBackup.sendPentingKe(null, "", "halo"));
        assertFalse(TgBackup.sendMessageKe(null, null, null));
    }

    @Test
    public void tujuanBalasanHanyaChatPengirim() {

        assertEquals(java.util.Arrays.asList("123456789"),
                TgBackup.tujuanBalasan("123456789"));
        assertEquals(java.util.Arrays.asList("123456789"),
                TgBackup.tujuanBalasan("  123456789  "));
        assertEquals(java.util.Arrays.asList("-1001234567890"),
                TgBackup.tujuanBalasan("-1001234567890"));
        assertNull(TgBackup.tujuanBalasan("123, 456"));
        assertNull(TgBackup.tujuanBalasan(""));
        assertNull(TgBackup.tujuanBalasan(null));
    }

    @Test
    public void dbSibuk_bedakanKunciSesaatDariKorup() {
        assertTrue(TgBackup.dbSibuk("SIBUK: database is locked"));
        assertFalse(TgBackup.dbSibuk("no such table: main"));
        assertFalse(TgBackup.dbSibuk("file is not a database"));
        assertFalse(TgBackup.dbSibuk(null));
        assertFalse(TgBackup.dbSibuk(""));
    }
    @Test
    public void tulisAscii_byteIdentikWriteBytes() throws Exception {
        String[] sampel = {"--boundary\r\n", "Content-Type: application/octet-stream\r\n\r\n",
                "nama berkas abc-123_ Z\r\n", ""};
        for (String x : sampel) {
            java.io.ByteArrayOutputStream a = new java.io.ByteArrayOutputStream();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            TgBackup.tulisAscii(a, x);
            java.io.DataOutputStream dos = new java.io.DataOutputStream(b);
            dos.writeBytes(x);
            dos.flush();
            assertEquals(new String(b.toByteArray(), "ISO-8859-1"),
                    new String(a.toByteArray(), "ISO-8859-1"));
        }
        TgBackup.tulisAscii(new java.io.ByteArrayOutputStream(), null);
    }
    @Test
    public void bangunParamPesan_tanpaKeyboardDanDenganKeyboard() {
        assertEquals("chat_id=123&text=halo",
                TgBackup.bangunParamPesan("123", "halo", null));
        assertEquals("chat_id=123&text=halo&reply_markup=KB",
                TgBackup.bangunParamPesan("123", "halo", "KB"));
        assertEquals("chat_id=&text=",
                TgBackup.bangunParamPesan(null, null, null));
    }

    @Test
    public void bangunParamEdit_sertakanMessageIdDanKeyboard() {
        assertEquals("chat_id=123&message_id=7&text=menu",
                TgBackup.bangunParamEdit("123", "7", "menu", null));
        assertEquals("chat_id=123&message_id=7&text=menu&reply_markup=KB",
                TgBackup.bangunParamEdit("123", "7", "menu", "KB"));
        assertEquals("chat_id=&message_id=&text=",
                TgBackup.bangunParamEdit(null, null, null, null));
    }

    @Test
    public void editMessageKb_abaikanMasukanTakSah() {

        assertFalse(TgBackup.editMessageKb(null, 1, 1, "menu", null));
        assertFalse(TgBackup.editMessageKb(null, 0, 0, null, null));
    }

    @Test
    public void editPerluFallbackKirim_hanyaGagalPasti() {
        // Audit 1647: fallback kirim-baru hanya untuk
        // kegagalan yang pasti; hasil ragu (respons hilang)
        // tidak boleh menggandakan pesan.
        assertTrue(TgBackup.editPerluFallbackKirim(TgBackup.UBAH_GAGAL_PASTI));
        assertFalse(TgBackup.editPerluFallbackKirim(TgBackup.UBAH_BERHASIL));
        assertFalse(TgBackup.editPerluFallbackKirim(TgBackup.UBAH_GAGAL_RAGU));
    }

    @Test
    public void tugasDataJalan_mengikutiKunciRestore() {
        assertFalse(TgBackup.tugasDataJalan());
        assertTrue(TgBackup.kunciRestore());
        try {
            assertTrue(TgBackup.tugasDataJalan());
        } finally {
            TgBackup.lepasRestore();
        }
        assertFalse(TgBackup.tugasDataJalan());
    }

    @Test
    public void hapusWalShmBuangWalDanShmLama() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwwal").toFile();
        File wal = new File(dir, "db.sqlite3-wal");
        File shm = new File(dir, "db.sqlite3-shm");
        assertTrue(wal.createNewFile());
        assertTrue(shm.createNewFile());
        TgBackup.hapusWalShm(dir);
        assertFalse(wal.exists());
        assertFalse(shm.exists());
        TgBackup.hapusWalShm(null);
    }

    @Test
    public void namaStagingRestoreIkutPenamaanWalSqlite() {
        assertEquals("db.sqlite3.restore-tmp", TgBackup.namaStagingRestore("db.sqlite3"));
        String dbStaging = TgBackup.namaStagingRestore("db.sqlite3");

        assertEquals(dbStaging + "-wal", TgBackup.namaStagingRestore("db.sqlite3-wal"));
        assertEquals(dbStaging + "-shm", TgBackup.namaStagingRestore("db.sqlite3-shm"));
        assertNull(TgBackup.namaStagingRestore("tls/ca.pem"));
        assertNull(TgBackup.namaStagingRestore("db.sqlite3.bak"));
        assertNull(TgBackup.namaStagingRestore(null));
    }

    @Test
    public void namaStagingTlsHanyaUntukEntriTls() {
        assertEquals("tls/ca.pem.restore-tmp", TgBackup.namaStagingTls("tls/ca.pem"));
        assertEquals("tls/key.pem.restore-tmp", TgBackup.namaStagingTls("tls/key.pem"));
        assertNull(TgBackup.namaStagingTls("tls"));
        assertNull(TgBackup.namaStagingTls("db.sqlite3"));
        assertNull(TgBackup.namaStagingTls(null));
    }

    @Test
    public void tlsRestoreLengkapHanyaBilaDuaPasanganLengkap() {
        assertTrue(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca.pem", "tls/cert.pem", "tls/ca-key.pem", "tls/key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca.pem", "tls/cert.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca.pem", "tls/ca-key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/cert.pem", "tls/key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca-key.pem", "tls/key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca.pem", "tls/ca-key.pem", "tls/key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(java.util.Arrays.asList(
                "tls/ca-key.pem", "tls/cert.pem", "tls/key.pem")));
        assertFalse(TgBackup.tlsRestoreLengkap(
                java.util.Collections.<String>emptyList()));
        assertFalse(TgBackup.tlsRestoreLengkap(null));
    }

    @Test
    public void tlsRestoreSiapPasangTolakIsiKosongSampahAtauHilang() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwtlssiappasang").toFile();
        java.util.List<String> lengkap = java.util.Arrays.asList(
                "tls/ca.pem", "tls/ca-key.pem", "tls/cert.pem", "tls/key.pem");
        try {
            assertFalse(TgBackup.tlsRestoreSiapPasang(dir, lengkap));
            assertFalse(TgBackup.tlsRestoreSiapPasang(null, lengkap));
            assertFalse(TgBackup.tlsRestoreSiapPasang(dir,
                    java.util.Arrays.asList("tls/ca.pem", "tls/ca-key.pem")));
            File tlsDir = new File(dir, "tls");
            org.junit.Assert.assertTrue(tlsDir.mkdirs());
            for (String nama : lengkap) {
                java.nio.file.Files.write(
                        new File(dir, TgBackup.namaStagingTls(nama)).toPath(),
                        new byte[0]);
            }
            assertFalse(TgBackup.tlsRestoreSiapPasang(dir, lengkap));
            for (String nama : lengkap) {
                java.nio.file.Files.write(
                        new File(dir, TgBackup.namaStagingTls(nama)).toPath(),
                        "bukan-pem".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            assertFalse(TgBackup.tlsRestoreSiapPasang(dir, lengkap));
        } finally {
            for (String nama : lengkap) {
                new File(dir, TgBackup.namaStagingTls(nama)).delete();
            }
            new File(dir, "tls").delete();
            dir.delete();
        }
    }

    @Test
    public void hapusStagingTlsBersihkanSemuaSisa() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwtlsstage").toFile();
        assertTrue(new File(dir, "tls").mkdirs());
        for (String nama : TgBackup.ENTRI_TLS_RESTORE) {
            assertTrue(new File(dir, TgBackup.namaStagingTls(nama)).createNewFile());
        }
        TgBackup.hapusStagingTls(dir);
        for (String nama : TgBackup.ENTRI_TLS_RESTORE) {
            assertFalse(new File(dir, TgBackup.namaStagingTls(nama)).exists());
        }
        TgBackup.hapusStagingTls(null);
    }

    @Test
    public void pasangTlsRestorePasangStagingKeBerkasHidup() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwtlspasang").toFile();
        File tls = new File(dir, "tls");
        assertTrue(tls.mkdirs());
        java.nio.file.Files.write(new File(tls, "ca.pem").toPath(),
                "LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File staging = new File(dir, TgBackup.namaStagingTls("tls/ca.pem"));
        java.nio.file.Files.write(staging.toPath(),
                "BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        TgBackup.pasangTlsRestore(dir, java.util.Arrays.asList("tls/ca.pem"));
        assertFalse(staging.exists());
        assertEquals("BARU", new String(java.nio.file.Files.readAllBytes(
                new File(tls, "ca.pem").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void hapusStagingRestoreBersihkanSemuaSisa() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwstage").toFile();
        String[] asal = {"db.sqlite3", "db.sqlite3-wal", "db.sqlite3-shm"};
        for (String nama : asal) {
            assertTrue(new File(dir, TgBackup.namaStagingRestore(nama)).createNewFile());
        }
        TgBackup.hapusStagingRestore(dir);
        for (String nama : asal) {
            assertFalse(new File(dir, TgBackup.namaStagingRestore(nama)).exists());
        }
        TgBackup.hapusStagingRestore(null);
    }

    @Test
    public void pasangDbRestoreAtomikTolakSampahTanpaSentuhDbLama() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwpassang").toFile();
        File db = new File(dir, "db.sqlite3");
        java.nio.file.Files.write(db.toPath(),
                "DB-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File staging = new File(dir, TgBackup.namaStagingRestore("db.sqlite3"));
        java.nio.file.Files.write(staging.toPath(),
                "bukan sqlite".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("bukan SQLite", TgBackup.pasangDbRestoreAtomik(dir));
        assertEquals("DB-LAMA", new String(java.nio.file.Files.readAllBytes(db.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));

        assertTrue(staging.delete());
        assertEquals("tidak berisi db.sqlite3", TgBackup.pasangDbRestoreAtomik(dir));
        assertEquals("DB-LAMA", new String(java.nio.file.Files.readAllBytes(db.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void checkpointWajibHanyaUntukDbSqlite() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwckpt").toFile();
        // Audit 587: DB hilang/bukan SQLite tak boleh diblokir gerbang
        // checkpoint; DB SQLite sungguhan wajib checkpoint.
        assertFalse(TgBackup.checkpointWajib(null));
        assertFalse(TgBackup.checkpointWajib(new File(dir, "tak-ada.sqlite3")));
        File teks = new File(dir, "korup.sqlite3");
        java.nio.file.Files.write(teks.toPath(),
                "bukan sqlite sama sekali".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(TgBackup.checkpointWajib(teks));
        File db = new File(dir, "db.sqlite3");
        byte[] isi = new byte[1024];
        byte[] magic = "SQLite format 3\0".getBytes("UTF-8");
        System.arraycopy(magic, 0, isi, 0, magic.length);
        java.nio.file.Files.write(db.toPath(), isi);
        assertTrue(TgBackup.checkpointWajib(db));
    }

    @Test
    public void pasangDbDariSalinanTolakSalinanBukanSqlite() throws Exception {
        // Sejak Audit 578 salinan pengaman wajib lolos isSqliteFile +
        // cekIntegritasDb sebelum terpasang; jalur suksesnya memerlukan
        // SQLite Android asli (tak tersedia di uji JVM — sama seperti
        // pasangDbRestoreAtomik yang juga hanya diuji jalur tolaknya).
        // Yang dikunci di sini: salinan tak layak DITOLAK dan DB live
        // tak tersentuh sama sekali.
        File dir = java.nio.file.Files.createTempDirectory("vwsalin").toFile();
        File db = new File(dir, "db.sqlite3");
        java.nio.file.Files.write(db.toPath(),
                "DB-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // Audit 3181: pendamping WAL/SHM live wajib selamat bila
        // salinan ditolak - dulu dihapus sebelum penjaga.
        File wal = new File(dir, "db.sqlite3-wal");
        java.nio.file.Files.write(wal.toPath(),
                "WAL-LIVE".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File shm = new File(dir, "db.sqlite3-shm");
        java.nio.file.Files.write(shm.toPath(),
                "SHM-LIVE".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File salinan = new File(dir, "db-backup-pre.sqlite3");
        java.nio.file.Files.write(salinan.toPath(),
                "DB-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            TgBackup.pasangDbDariSalinan(dir, salinan);
            org.junit.Assert.fail("salinan bukan SQLite wajib ditolak");
        } catch (java.io.IOException diharapkan) {
        }
        assertEquals("DB-BARU", new String(java.nio.file.Files.readAllBytes(db.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(wal.exists());
        assertTrue(shm.exists());
        assertFalse(new File(dir, TgBackup.namaStagingRestore("db.sqlite3")).exists());
    }

    @Test
    public void pasangPendampingWalShmGagalWalDicatatDanLanjutAudit3408() throws Exception {
        // Audit 3408: seam pasangPendampingWalShm — gagal salin -wal
        // dicatat (Audit 3271) dan pemulihan lanjut, bukan melempar
        // atau menelan diam-diam. Pemicu gagal: target db.sqlite3-wal
        // berupa direktori tak-kosong (renameTo copyFile gagal).
        File data = java.nio.file.Files.createTempDirectory("vw3408wal").toFile();
        File asal = java.nio.file.Files.createTempDirectory("vw3408asal").toFile();
        File sumber = new File(asal, "db-backup-pre.sqlite3");
        java.nio.file.Files.write(sumber.toPath(),
                "DB".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-wal").toPath(),
                "WAL-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-shm").toPath(),
                "SHM-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File walBlokir = new File(data, "db.sqlite3-wal");
        assertTrue(walBlokir.mkdir());
        java.nio.file.Files.write(new File(walBlokir, "isi").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        TgBackup.pasangPendampingWalShm(data, sumber);
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        // Audit 3408: kegagalan -wal tercatat dengan jalan pulih manual.
        assertTrue(logBaru.contains("Pendamping -wal pre-backup gagal dipasang"));
        // Audit 3408: -shm tetap terpasang walau -wal gagal.
        assertEquals("SHM-BARU", new String(java.nio.file.Files.readAllBytes(
                new File(data, "db.sqlite3-shm").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        // Audit 3408: direktori pemblokir tak tersentuh.
        assertTrue(walBlokir.isDirectory());
    }

    @Test
    public void pasangPendampingWalShmGagalShmDicatatAudit3408() throws Exception {
        // Audit 3408: cermin -wal di atas untuk -shm.
        File data = java.nio.file.Files.createTempDirectory("vw3408shm").toFile();
        File asal = java.nio.file.Files.createTempDirectory("vw3408asal2").toFile();
        File sumber = new File(asal, "db-backup-pre.sqlite3");
        java.nio.file.Files.write(sumber.toPath(),
                "DB".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-wal").toPath(),
                "WAL-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-shm").toPath(),
                "SHM-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File shmBlokir = new File(data, "db.sqlite3-shm");
        assertTrue(shmBlokir.mkdir());
        java.nio.file.Files.write(new File(shmBlokir, "isi").toPath(),
                "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        TgBackup.pasangPendampingWalShm(data, sumber);
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertTrue(logBaru.contains("Pendamping -shm pre-backup gagal dipasang"));
        assertEquals("WAL-BARU", new String(java.nio.file.Files.readAllBytes(
                new File(data, "db.sqlite3-wal").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(shmBlokir.isDirectory());
    }

    @Test
    public void pasangPendampingWalShmSuksesAudit3408() throws Exception {
        // Audit 3408: jalur sukses — kedua pendamping tersalin utuh,
        // tanpa baris gagal di log.
        File data = java.nio.file.Files.createTempDirectory("vw3408ok").toFile();
        File asal = java.nio.file.Files.createTempDirectory("vw3408asal3").toFile();
        File sumber = new File(asal, "db-backup-pre.sqlite3");
        java.nio.file.Files.write(sumber.toPath(),
                "DB".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-wal").toPath(),
                "WAL-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(asal, "db-backup-pre.sqlite3-shm").toPath(),
                "SHM-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int awalLog;
        synchronized (ServerService.logBuffer) {
            awalLog = ServerService.logBuffer.length();
        }
        TgBackup.pasangPendampingWalShm(data, sumber);
        String logBaru;
        synchronized (ServerService.logBuffer) {
            logBaru = ServerService.logBuffer.substring(
                    Math.min(awalLog, ServerService.logBuffer.length()));
        }
        assertEquals("WAL-BARU", new String(java.nio.file.Files.readAllBytes(
                new File(data, "db.sqlite3-wal").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("SHM-BARU", new String(java.nio.file.Files.readAllBytes(
                new File(data, "db.sqlite3-shm").toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(logBaru.contains("gagal dipasang"));
    }

    @Test
    public void pulihkanDbLamaTolakSalinanTakValidAtauBuangDb() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("vwpulih").toFile();
        File db = new File(dir, "db.sqlite3");
        File salinan = new File(dir, "db-backup-pre.sqlite3");
        java.nio.file.Files.write(db.toPath(),
                "DB-BARU".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(salinan.toPath(),
                "DB-LAMA".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            TgBackup.pulihkanDbLama(dir, db, salinan, true);
            org.junit.Assert.fail("salinan tak valid wajib ditolak");
        } catch (java.io.IOException diharapkan) {
        }
        // DB live utuh: tak terpasang salinan, tak terhapus.
        assertEquals("DB-BARU", new String(java.nio.file.Files.readAllBytes(db.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));

        // Audit 2888: DB live yang ada sebelum restore
        // tak boleh terhapus saat preBackup null.
        TgBackup.pulihkanDbLama(dir, db, null, true);
        assertTrue(db.exists());

        TgBackup.pulihkanDbLama(dir, db, null, false);
        assertFalse(db.exists());
    }

    @Test
    public void pulihkanDbLama_salinanHilangBiarkanDbLiveApaAdanya() throws Exception {
        // Audit 3170: cabang preBackup sempat dicoba
        // tetapi berkasnya tiada (salinan gagal di tengah
        // dan dibersihkan copyFile, Audit 578) - DB live
        // dipertahankan APA ADANYA, termasuk bila
        // dbAdaSebelum false: ini BUKAN pemasangan segar,
        // jadi DB tak boleh dihapus seperti cabang
        // preBackup null. Hanya staging yang disapu.
        File dir = java.nio.file.Files.createTempDirectory("vwpulih3170").toFile();
        File db = new File(dir, "db.sqlite3");
        File wal = new File(dir, "db.sqlite3-wal");
        File shm = new File(dir, "db.sqlite3-shm");
        File staging = new File(dir, TgBackup.namaStagingRestore("db.sqlite3"));
        File hilang = new File(dir, "db-backup-pre.sqlite3");
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        java.nio.file.Files.write(db.toPath(), "DB-LAMA".getBytes(utf8));
        java.nio.file.Files.write(wal.toPath(), "wal".getBytes(utf8));
        java.nio.file.Files.write(shm.toPath(), "shm".getBytes(utf8));
        assertTrue(staging.createNewFile());
        assertFalse(hilang.exists());

        TgBackup.pulihkanDbLama(dir, db, hilang, true);
        assertEquals("DB-LAMA", new String(java.nio.file.Files.readAllBytes(db.toPath()), utf8));
        assertTrue(wal.exists());
        assertTrue(shm.exists());
        assertFalse(staging.exists());

        assertTrue(staging.createNewFile());
        TgBackup.pulihkanDbLama(dir, db, hilang, false);
        assertEquals("DB-LAMA", new String(java.nio.file.Files.readAllBytes(db.toPath()), utf8));
        assertTrue(wal.exists());
        assertTrue(shm.exists());
        assertFalse(staging.exists());

        // Audit 3170: cabang preBackup null +
        // dbAdaSebelum false sebaliknya MENGHAPUS DB
        // beserta WAL/SHM-nya (pemasangan segar parsial).
        TgBackup.pulihkanDbLama(dir, db, null, false);
        assertFalse(db.exists());
        assertFalse(wal.exists());
        assertFalse(shm.exists());
    }

    @Test
    public void pulihkanDbLamaAman_gagalPulihTakMenutupiGalatAsal() throws Exception {
        // Audit 3170: pembungkus exit gagal #3136 -
        // kegagalan pemulihan menempel sebagai suppressed
        // pada galat asal, bukan menutupinya; bila asal
        // null ia diam. Orkestrasi keempat exit gagal
        // restoreFromZipIsi sendiri tak terkunci di sini:
        // ia butuh Context (TgBackup.java:4663) sehingga
        // pengunciannya butuh seam/Robolectric -
        // keputusan #3067 yang masih menunggu pemilik.
        File dir = java.nio.file.Files.createTempDirectory("vwpulihaman3170").toFile();
        File db = new File(dir, "db.sqlite3");
        File salinan = new File(dir, "db-backup-pre.sqlite3");
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        java.nio.file.Files.write(db.toPath(), "DB-BARU".getBytes(utf8));
        java.nio.file.Files.write(salinan.toPath(), "DB-LAMA".getBytes(utf8));
        java.io.IOException asal = new java.io.IOException("galat asal");
        TgBackup.pulihkanDbLamaAman(dir, db, salinan, true, asal);
        assertEquals(1, asal.getSuppressed().length);
        assertEquals("DB-BARU", new String(java.nio.file.Files.readAllBytes(db.toPath()), utf8));

        TgBackup.pulihkanDbLamaAman(dir, db, salinan, true, null);
        assertEquals("DB-BARU", new String(java.nio.file.Files.readAllBytes(db.toPath()), utf8));

        java.io.IOException asalSukses = new java.io.IOException("galat asal");
        TgBackup.pulihkanDbLamaAman(dir, db, null, true, asalSukses);
        assertEquals(0, asalSukses.getSuppressed().length);
        assertTrue(db.exists());
    }

    @Test
    public void teksHasilRollback3351_pesanDariHasilBukanExists() throws Exception {
        // Audit 3351: pesan hasil rollback dipilih dari
        // HASIL pemulihan (suppressed baru pada galat
        // asal), bukan dari preBackup.exists() - berkas
        // pre-backup tetap ada walau rollback gagal.
        // Mekanisme ujung-ke-ujung lewat pulihkanDbLamaAman
        // yang asli; restoreDatabaseIsi sendiri tak bisa
        // diuji JVM (butuh Activity/Context).
        File dir = java.nio.file.Files.createTempDirectory("vwteks3351").toFile();
        File db = new File(dir, "db.sqlite3");
        File salinan = new File(dir, "db-backup-20261204-pre.sqlite3");
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        java.nio.file.Files.write(db.toPath(), "DB-BARU".getBytes(utf8));
        java.nio.file.Files.write(salinan.toPath(), "DB-LAMA".getBytes(utf8));

        // Audit 3351: rollback gagal (salinan bukan SQLite):
        // galat asal diteruskan, galat pulih menempel sebagai
        // suppressed, pesan menyebut GAGAL + nama berkas
        // untuk pemulihan manual - sementara ternary lama
        // (preBackup.exists()) justru berbohong
        // "dikembalikan" untuk kasus yang sama.
        java.io.IOException asal = new java.io.IOException("file zip tanpa db.sqlite3");
        TgBackup.pulihkanDbLamaAman(dir, db, salinan, true, asal);
        assertEquals(1, asal.getSuppressed().length);
        assertEquals("DB-BARU", new String(java.nio.file.Files.readAllBytes(db.toPath()), utf8));
        String teksGagal = TgBackup.teksHasilRollback(salinan, asal, 0);
        assertTrue(teksGagal.startsWith("database lama GAGAL dikembalikan ("));
        assertTrue(teksGagal.contains("Salinan database pengaman bukan SQLite"));
        assertTrue(teksGagal.contains("pulihkan manual dari "
                + salinan.getName() + " di folder backups"));

        // Audit 3351: rollback berhasil (tak ada suppressed baru):
        // preBackup ada -> "dikembalikan".
        java.io.IOException asalSukses = new java.io.IOException("galat asal");
        assertEquals("database lama dikembalikan",
                TgBackup.teksHasilRollback(salinan, asalSukses, 0));

        // Audit 3351: tanpa preBackup: "file parsial dibuang".
        assertEquals("file parsial dibuang",
                TgBackup.teksHasilRollback(null, asalSukses, 0));

        // Audit 3351: salinan hilang (Audit 578): Aman tak menempel
        // apa-apa, DB live dibiarkan - bukan GAGAL.
        File hilang = new File(dir, "db-backup-hilang.sqlite3");
        java.io.IOException asalHilang = new java.io.IOException("galat asal");
        TgBackup.pulihkanDbLamaAman(dir, db, hilang, true, asalHilang);
        assertEquals(0, asalHilang.getSuppressed().length);
        assertEquals("file parsial dibuang",
                TgBackup.teksHasilRollback(hilang, asalHilang, 0));

        // Audit 3351: galat asal SUDAH membawa suppressed lama
        // (mis. penutup try-with-resources) + rollback
        // sukses: `sebelum` mencegah salah tuduh.
        java.io.IOException asalLama = new java.io.IOException("galat unzip");
        asalLama.addSuppressed(new java.io.IOException("close gagal"));
        assertEquals("database lama dikembalikan",
                TgBackup.teksHasilRollback(salinan, asalLama, 1));
        assertTrue(TgBackup.teksHasilRollback(salinan, asalLama, 0)
                .startsWith("database lama GAGAL dikembalikan ("));

        // Audit 3351: suppressed lama + rollback gagal: yang
        // dilaporkan galat PULIH (entri baru), bukan
        // suppressed lama.
        java.io.IOException asalCampur = new java.io.IOException("galat unzip");
        asalCampur.addSuppressed(new java.io.IOException("close gagal"));
        TgBackup.pulihkanDbLamaAman(dir, db, salinan, true, asalCampur);
        assertEquals(2, asalCampur.getSuppressed().length);
        String teksCampur = TgBackup.teksHasilRollback(salinan, asalCampur, 1);
        assertTrue(teksCampur.contains("Salinan database pengaman bukan SQLite"));
        assertFalse(teksCampur.contains("close gagal"));

        // Audit 3351: asal null tak melempar: cabang exists()/buang
        // tetap jalan.
        assertEquals("database lama dikembalikan",
                TgBackup.teksHasilRollback(salinan, null, 0));
        assertEquals("file parsial dibuang",
                TgBackup.teksHasilRollback(null, null, 0));
    }

    @Test
    public void rahasiaAlarm_pakaiSesiProsesBilaTersimpanGagal() {

        String sesi = "0123456789abcdef0123456789abcdef";
        String lain = "fedcba9876543210fedcba9876543210";
        assertEquals(sesi, TgBackup.pilihRahasiaAlarm(sesi, lain));
        assertEquals(lain, TgBackup.pilihRahasiaAlarm(null, lain));
        assertEquals(lain, TgBackup.pilihRahasiaAlarm("bukan-hex", lain));
        assertNull(TgBackup.pilihRahasiaAlarm(null, null));
        assertNull(TgBackup.pilihRahasiaAlarm("", "xyz"));
    }

    @Test
    public void folderCekRuangBackupSelaluIkutCache() {

        assertEquals(java.util.Arrays.asList("/cache", "/data"),
                TgBackup.folderCekRuangBackup("/data", "/cache"));

        assertEquals(java.util.Arrays.asList("/data"),
                TgBackup.folderCekRuangBackup("/data", "/data"));

        assertEquals(java.util.Arrays.asList("/data"),
                TgBackup.folderCekRuangBackup("/data", ""));
        assertEquals(java.util.Arrays.asList("/data"),
                TgBackup.folderCekRuangBackup("/data", null));
        assertEquals(java.util.Arrays.asList("/cache"),
                TgBackup.folderCekRuangBackup(null, "/cache"));
        assertTrue(TgBackup.folderCekRuangBackup(null, null).isEmpty());
        assertTrue(TgBackup.folderCekRuangBackup("  ", " ").isEmpty());
    }

    @Test
    public void ruangBackupDibutuhkanIkutUkuranDbDanLampiran() {
        long mb = 1024L * 1024L;

        assertEquals(10 * mb, TgBackup.ruangBackupDibutuhkan(0, 0, false, false));
        assertEquals(10 * mb, TgBackup.ruangBackupDibutuhkan(2 * mb, 0, false, false));
        // Audit 2611: cache tak terenkripsi menampung snapshot penuh
        // (db + lampiran), bukan db saja.
        assertEquals(17 * mb, TgBackup.ruangBackupDibutuhkan(8 * mb, 4 * mb, true, false));
        assertEquals(29 * mb, TgBackup.ruangBackupDibutuhkan(8 * mb, 4 * mb, true, true));
        assertEquals(17 * mb, TgBackup.ruangBackupDibutuhkan(8 * mb, 4 * mb, false, false));

        assertEquals(105 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 0, false, false));
        assertEquals(105 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 0, false, true));
        assertEquals(405 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 300 * mb, false, false));

        assertEquals(405 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 300 * mb, true, false));
        assertEquals(205 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 0, true, true));
        assertEquals(805 * mb, TgBackup.ruangBackupDibutuhkan(100 * mb, 300 * mb, true, true));

        assertEquals(10 * mb, TgBackup.ruangBackupDibutuhkan(-5, -5, true, true));

        // Audit 3567: satu filesystem terenkripsi = puncak
        // gabungan 3x di kedua folder; polos 2x.
        assertEquals(41 * mb, TgBackup.ruangBackupDibutuhkan(
                8 * mb, 4 * mb, true, true, true));
        assertEquals(41 * mb, TgBackup.ruangBackupDibutuhkan(
                8 * mb, 4 * mb, false, true, true));
        assertEquals(29 * mb, TgBackup.ruangBackupDibutuhkan(
                8 * mb, 4 * mb, false, false, true));
        // Audit 3567: beda filesystem = perilaku lama.
        assertEquals(29 * mb, TgBackup.ruangBackupDibutuhkan(
                8 * mb, 4 * mb, true, true, false));
    }

    @Test
    public void ruangRestoreDibutuhkanAudit3567() {
        long mb = 1024L * 1024L;
        // Audit 3567: isi zip + pre-backup DB lama + margin.
        assertEquals(55 * mb, TgBackup.ruangRestoreDibutuhkan(30 * mb, 20 * mb));
        assertEquals(35 * mb, TgBackup.ruangRestoreDibutuhkan(30 * mb, 0));
        assertEquals(10 * mb, TgBackup.ruangRestoreDibutuhkan(0, 0));
        assertEquals(10 * mb, TgBackup.ruangRestoreDibutuhkan(-1, -1));
    }

    @Test
    public void panjangBerkasAmanUntukBerkasHilang() throws Exception {
        assertEquals(0L, TgBackup.panjangBerkas(null));
        assertEquals(0L, TgBackup.panjangBerkas(new File("/tidak/ada/berkas-vw")));
        File f = java.nio.file.Files.createTempFile("vwpanjang", ".bin").toFile();
        try {
            java.nio.file.Files.write(f.toPath(), new byte[]{1, 2, 3, 4, 5});
            assertEquals(5L, TgBackup.panjangBerkas(f));
        } finally {
            f.delete();
        }
    }

    @Test
    public void cekIntegritasDbSalinanTakMelemparTanpaSqlite() throws Exception {
        File f = java.nio.file.Files.createTempFile("vwceksalin", ".sqlite3").toFile();
        try {
            java.nio.file.Files.write(f.toPath(), "bukan-db".getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            String hasil = TgBackup.cekIntegritasDbSalinan(f);
            assertNotNull(hasil);
            assertFalse(TgBackup.dbSibuk(hasil));

            assertFalse(TgBackup.checkpointWal(f));
        } finally {
            f.delete();
        }
    }

    @Test
    public void salinBerkasDbMenyalinDbDanWalTanpaShm() throws Exception {
        File asal = java.nio.file.Files.createTempDirectory("vwsnapasal").toFile();
        File tujuan = java.nio.file.Files.createTempDirectory("vwsnaptujuan").toFile();
        try {
            java.nio.file.Files.write(new File(asal, "db.sqlite3").toPath(),
                    "db".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new File(asal, "db.sqlite3-wal").toPath(),
                    "wal".getBytes(java.nio.charset.StandardCharsets.UTF_8));

            assertTrue(TgBackup.salinBerkasDb(asal, tujuan));
            assertEquals(2, tujuan.listFiles().length);
            assertTrue(new File(tujuan, "db.sqlite3").isFile());
            assertTrue(new File(tujuan, "db.sqlite3-wal").isFile());
            assertFalse(TgBackup.salinBerkasDb(null, tujuan));
        } finally {
            TgBackup.hapusPohon(asal);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void salinBerkasStabilMenyalinDanMenolakYangHilang() throws Exception {
        File asal = java.nio.file.Files.createTempDirectory("vwsalin1").toFile();
        File tujuan = java.nio.file.Files.createTempDirectory("vwsalin2").toFile();
        try {
            File sumber = new File(asal, "cert.pem");
            java.nio.file.Files.write(sumber.toPath(),
                    "isi-sertifikat".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            File hasil = new File(new File(tujuan, "tls"), "cert.pem");
            assertTrue(TgBackup.salinBerkasStabil(sumber, hasil));
            assertTrue(hasil.isFile());
            assertEquals(sumber.length(), hasil.length());
            assertFalse(TgBackup.salinBerkasStabil(new File(asal, "tidak-ada.pem"), hasil));
            assertFalse(TgBackup.salinBerkasStabil(null, hasil));
            assertFalse(TgBackup.salinBerkasStabil(sumber, null));
        } finally {
            TgBackup.hapusPohon(asal);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void salinFolderStabilMenyalinRekursif() throws Exception {
        File asal = java.nio.file.Files.createTempDirectory("vwfolder1").toFile();
        File tujuan = java.nio.file.Files.createTempDirectory("vwfolder2").toFile();
        try {
            File sub = new File(asal, "uuid-1");
            assertTrue(sub.mkdirs());
            java.nio.file.Files.write(new File(asal, "akar.bin").toPath(),
                    "akar".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new File(sub, "dalam.bin").toPath(),
                    "dalam".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(TgBackup.salinFolderStabil(asal, tujuan));
            assertTrue(new File(tujuan, "akar.bin").isFile());
            assertTrue(new File(new File(tujuan, "uuid-1"), "dalam.bin").isFile());
            assertTrue(TgBackup.salinFolderStabil(new File(asal, "tidak-ada"), tujuan));
            assertTrue(TgBackup.salinFolderStabil(null, tujuan));
        } finally {
            TgBackup.hapusPohon(asal);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void akarDiBawahIndukAudit3390() throws Exception {
        // Audit 3390: kanon akar wajib di bawah kanon induknya.
        java.io.File induk = java.nio.file.Files
                .createTempDirectory("vwinduk3390").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwluar3390").toFile();
        java.io.File taut = new java.io.File(induk, "tautan");
        java.io.File tautDalam = new java.io.File(induk, "taut-dalam");
        try {
            java.io.File dalam = new java.io.File(induk, "real");
            org.junit.Assert.assertTrue(dalam.mkdirs());
            assertTrue(TgBackup.akarDiBawahInduk(
                    dalam, dalam.getCanonicalPath()));
            try {
                java.nio.file.Files.createSymbolicLink(
                        taut.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            assertFalse(TgBackup.akarDiBawahInduk(
                    taut, taut.getCanonicalPath()));
            // Audit 3390: symlink ke dalam induk tetap diizinkan (Audit 1540).
            java.nio.file.Files.createSymbolicLink(
                    tautDalam.toPath(), dalam.toPath());
            assertTrue(TgBackup.akarDiBawahInduk(
                    tautDalam, tautDalam.getCanonicalPath()));
            assertFalse(TgBackup.akarDiBawahInduk(null, null));
            assertFalse(TgBackup.akarDiBawahInduk(dalam, null));
            assertFalse(TgBackup.akarDiBawahInduk(
                    new java.io.File("tanpainduk"), "/tanpainduk"));
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(taut.toPath());
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(tautDalam.toPath());
            } catch (Exception ignored) {
            }
            TgBackup.hapusPohon(induk);
            TgBackup.hapusPohon(luar);
        }
    }

    @Test
    public void salinFolderStabil_akarSymlinkKeluarDitolakAudit3390()
            throws Exception {
        // Audit 3390: akar sendiri symlink ke luar - isi pohon luar
        // dulu tersalin ke snapshot lalu terunggah ke Telegram.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vwakar3390").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwakar3390luar").toFile();
        java.io.File tujuan = java.nio.file.Files
                .createTempDirectory("vwakar3390tujuan").toFile();
        java.io.File lamp = new java.io.File(dir, "attachments");
        try {
            java.nio.file.Files.write(new java.io.File(luar, "f.bin").toPath(),
                    "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try {
                java.nio.file.Files.createSymbolicLink(
                        lamp.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            assertFalse(TgBackup.salinFolderStabil(lamp, tujuan));
            assertFalse(new java.io.File(tujuan, "f.bin").isFile());
            // Audit 3390: kontrol - akar direktori biasa tetap tersalin.
            java.io.File biasa = new java.io.File(dir, "sends");
            org.junit.Assert.assertTrue(biasa.mkdirs());
            java.nio.file.Files.write(new java.io.File(biasa, "g.bin").toPath(),
                    "g".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(TgBackup.salinFolderStabil(biasa, tujuan));
            assertTrue(new java.io.File(tujuan, "g.bin").isFile());
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(lamp.toPath());
            } catch (Exception ignored) {
            }
            TgBackup.hapusPohon(dir);
            TgBackup.hapusPohon(luar);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void snapshotSampingKonsistenMenyalinSemuaBerkasSamping() throws Exception {
        File data = java.nio.file.Files.createTempDirectory("vwsamp1").toFile();
        File snap = java.nio.file.Files.createTempDirectory("vwsamp2").toFile();
        try {
            File tls = new File(data, "tls");
            assertTrue(tls.mkdirs());
            java.nio.file.Files.write(new File(tls, "ca.pem").toPath(),
                    "ca".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new File(tls, "cert.pem").toPath(),
                    "cert".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.nio.file.Files.write(new File(data, "rsa_key.pem").toPath(),
                    "rsa".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            File lamp = new File(new File(data, "attachments"), "uuid-9");
            assertTrue(lamp.mkdirs());
            java.nio.file.Files.write(new File(lamp, "berkas.bin").toPath(),
                    "lampiran".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertNull(TgBackup.snapshotSampingKonsisten(null, data, snap));
            assertTrue(new File(new File(snap, "tls"), "ca.pem").isFile());
            assertTrue(new File(new File(snap, "tls"), "cert.pem").isFile());
            assertTrue(new File(snap, "rsa_key.pem").isFile());
            assertTrue(new File(new File(new File(snap, "attachments"), "uuid-9"),
                    "berkas.bin").isFile());
            File snap3 = java.nio.file.Files.createTempDirectory("vwsamp3").toFile();
            try {
                assertNull(TgBackup.salinSampingSekali(tls, data, snap3));
            } finally {
                TgBackup.hapusPohon(snap3);
            }
        } finally {
            TgBackup.hapusPohon(data);
            TgBackup.hapusPohon(snap);
        }
    }

    @Test
    public void salinSampingSekali_symlinkAkarDipetakanBukanBerubahAudit3421()
            throws Exception {
        // Audit 3421 + Audit 3430: penolakan symlink-akar dulu
        // dipetakan jadi "lampiran berubah saat disalin" /
        // "kiriman berubah saat disalin" - pesan menyesatkan yang
        // tak bisa didiagnosis; tes H2 #3409 hanya mengunci boolean
        // di salinFolderStabil, bukan pemetaan pesan di sini.
        java.io.File data = java.nio.file.Files
                .createTempDirectory("vwsalin3421").toFile();
        java.io.File luar = java.nio.file.Files
                .createTempDirectory("vwsalin3421luar").toFile();
        java.io.File tls = new java.io.File(data, "tls");
        java.io.File tujuan = java.nio.file.Files
                .createTempDirectory("vwsalin3421tujuan").toFile();
        try {
            org.junit.Assert.assertTrue(tls.mkdirs());
            java.nio.file.Files.write(new java.io.File(luar, "f.bin").toPath(),
                    "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.io.File lamp = new java.io.File(data, "attachments");
            try {
                java.nio.file.Files.createSymbolicLink(
                        lamp.toPath(), luar.toPath());
            } catch (Exception e) {
                org.junit.Assume.assumeNoException(
                        "symlink tak bisa dibuat di platform uji", e);
            }
            // Audit 3421: alasan mentah membedakan penolakan dari
            // perubahan saat salin; boolean lama tetap konsisten.
            assertEquals("symlink",
                    TgBackup.salinFolderStabilAlasan(lamp, tujuan));
            assertFalse(TgBackup.salinFolderStabil(lamp, tujuan));
            assertEquals("lampiran symlink ke luar folder data",
                    TgBackup.salinSampingSekali(tls, data, tujuan));
            // Audit 3421: snapshot tak mengulang penolakan
            // deterministik - langsung kembali dengan pesan yang sama.
            assertEquals("lampiran symlink ke luar folder data",
                    TgBackup.snapshotSampingKonsisten(null, data, tujuan));
            assertTrue(TgBackup.galatSnapshotDeterministik(
                    "lampiran symlink ke luar folder data"));
            assertFalse(TgBackup.galatSnapshotDeterministik(
                    "lampiran berubah saat disalin"));
            assertFalse(TgBackup.galatSnapshotDeterministik(null));
            // Audit 3421: varian sends - analog, pesan "kiriman".
            try {
                java.nio.file.Files.deleteIfExists(lamp.toPath());
            } catch (Exception ignored) {
            }
            java.io.File kirim = new java.io.File(data, "sends");
            java.nio.file.Files.createSymbolicLink(
                    kirim.toPath(), luar.toPath());
            assertEquals("kiriman symlink ke luar folder data",
                    TgBackup.salinSampingSekali(tls, data, tujuan));
            // Audit 3421: kontrol - direktori biasa tetap sukses
            // (null) dan alasan "berubah" tetap dipetakan lama.
            try {
                java.nio.file.Files.deleteIfExists(kirim.toPath());
            } catch (Exception ignored) {
            }
            java.io.File biasa = new java.io.File(data, "attachments");
            org.junit.Assert.assertTrue(biasa.mkdirs());
            java.nio.file.Files.write(
                    new java.io.File(biasa, "g.bin").toPath(),
                    "g".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertNull(TgBackup.salinFolderStabilAlasan(biasa, tujuan));
            assertNull(TgBackup.salinSampingSekali(tls, data, tujuan));
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(
                        new java.io.File(data, "attachments").toPath());
            } catch (Exception ignored) {
            }
            try {
                java.nio.file.Files.deleteIfExists(
                        new java.io.File(data, "sends").toPath());
            } catch (Exception ignored) {
            }
            TgBackup.hapusPohon(data);
            TgBackup.hapusPohon(luar);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void lampiranBerkasBiasaGagalBukanSuksesAudit3422()
            throws Exception {
        // Audit 3422 + Audit 3431: attachments/sends berupa berkas
        // biasa dulu dikembalikan sebagai sukses (salinFolderStabil
        // true, snapshot null, zip tanpa lampiran) - backup
        // "berhasil" berisi nol lampiran, ketahuan baru saat restore.
        java.io.File data = java.nio.file.Files
                .createTempDirectory("vwberkas3422").toFile();
        java.io.File tls = new java.io.File(data, "tls");
        java.io.File tujuan = java.nio.file.Files
                .createTempDirectory("vwberkas3422tujuan").toFile();
        try {
            org.junit.Assert.assertTrue(tls.mkdirs());
            java.io.File lamp = new java.io.File(data, "attachments");
            java.nio.file.Files.write(lamp.toPath(),
                    "bukan-direktori".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            // Audit 3422: (a) lapis salin - berkas biasa gagal.
            assertEquals("bukan-direktori",
                    TgBackup.salinFolderStabilAlasan(lamp, tujuan));
            assertFalse(TgBackup.salinFolderStabil(lamp, tujuan));
            // Audit 3422: (b) lapis snapshot - gagal dengan pesan
            // jelas, deterministik (tak diulang, Audit 3421).
            assertEquals("lampiran bukan direktori",
                    TgBackup.salinSampingSekali(tls, data, tujuan));
            assertEquals("lampiran bukan direktori",
                    TgBackup.snapshotSampingKonsisten(null, data, tujuan));
            assertTrue(TgBackup.galatSnapshotDeterministik(
                    "lampiran bukan direktori"));
            // Audit 3422: (c) lapis zip - berkas biasa kini melempar,
            // bukan diam-diam menghasilkan zip tanpa lampiran.
            java.io.ByteArrayOutputStream bos =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos =
                    new java.util.zip.ZipOutputStream(bos);
            try {
                TgBackup.tambahFolderZip(zos, new byte[64],
                        lamp, "attachments");
                fail("tambahFolderZip atas berkas biasa wajib melempar");
            } catch (java.io.IOException e) {
                assertTrue(e.getMessage().contains("bukan direktori"));
            } finally {
                try {
                    zos.close();
                } catch (Exception ignored) {
                }
            }
            // Audit 3422: varian sends - analog.
            assertTrue(lamp.delete());
            java.io.File kirim = new java.io.File(data, "sends");
            java.nio.file.Files.write(kirim.toPath(),
                    "x".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertEquals("kiriman bukan direktori",
                    TgBackup.salinSampingSekali(tls, data, tujuan));
            // Audit 3422: kontrol - "tidak ada" tetap OK (belum ada
            // lampiran), null tetap OK; folder biasa tetap sukses.
            assertTrue(lamp.delete() || !lamp.exists());
            assertTrue(kirim.delete());
            assertNull(TgBackup.salinFolderStabilAlasan(
                    new java.io.File(data, "attachments"), tujuan));
            assertTrue(TgBackup.salinFolderStabil(
                    new java.io.File(data, "attachments"), tujuan));
            assertNull(TgBackup.salinSampingSekali(tls, data, tujuan));
            java.io.ByteArrayOutputStream bos2 =
                    new java.io.ByteArrayOutputStream();
            java.util.zip.ZipOutputStream zos2 =
                    new java.util.zip.ZipOutputStream(bos2);
            TgBackup.tambahFolderZip(zos2, new byte[64],
                    new java.io.File(data, "attachments"), "attachments");
            zos2.close();
        } finally {
            TgBackup.hapusPohon(data);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void snapshotDbKonsistenMenolakTanpaDatabase() throws Exception {
        File kosong = java.nio.file.Files.createTempDirectory("vwsnapkosong").toFile();
        File tujuan = java.nio.file.Files.createTempDirectory("vwsnapt2").toFile();
        try {
            assertEquals("Database belum ada.",
                    TgBackup.snapshotDbKonsisten(kosong, tujuan));
        } finally {
            TgBackup.hapusPohon(kosong);
            TgBackup.hapusPohon(tujuan);
        }
    }

    @Test
    public void sapuSnapshotBasiHanyaFolderSnapshot() throws Exception {
        File cache = java.nio.file.Files.createTempDirectory("vwcache").toFile();
        try {
            File snap = new File(cache, "vwsnap-123");
            assertTrue(snap.mkdirs());
            assertTrue(new File(snap, "db.sqlite3").createNewFile());
            File lain = new File(cache, "penting.txt");
            assertTrue(lain.createNewFile());
            TgBackup.sapuSnapshotBasi(cache);
            assertFalse(snap.exists());
            assertTrue(lain.exists());
            TgBackup.sapuSnapshotBasi(null);
        } finally {
            TgBackup.hapusPohon(cache);
        }
    }

    @Test
    public void restoreJalanHanyaSaatKunciRestore() {
        assertFalse(TgBackup.restoreJalan());
        assertTrue(TgBackup.kunciBackup());
        try {

            assertFalse(TgBackup.restoreJalan());
            assertFalse(TgBackup.kunciRestore());
        } finally {
            TgBackup.lepasBackup();
        }
        assertTrue(TgBackup.kunciRestore());
        try {
            assertTrue(TgBackup.restoreJalan());
            assertTrue(TgBackup.tugasDataJalan());
        } finally {
            TgBackup.lepasRestore();
        }
        assertFalse(TgBackup.restoreJalan());
        assertFalse(TgBackup.tugasDataJalan());
    }

    @Test
    public void cekIntegritasDbUlangTakMelemparTanpaSqlite() throws Exception {
        File f = java.nio.file.Files.createTempFile("vwcek", ".sqlite3").toFile();
        java.nio.file.Files.write(f.toPath(), "bukan-db".getBytes(
                java.nio.charset.StandardCharsets.UTF_8));
        String hasil = TgBackup.cekIntegritasDbUlang(f);

        assertNotNull(hasil);
        assertFalse(TgBackup.dbSibuk(hasil));
    }

    // Audit 1363: bacaResponsBatas sebelumnya tak terjangkau uji JVM.
    @Test
    public void bacaResponsBatas_teksKecilKembaliUtuh() {
        java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(
                "halo \u2014 dunia".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("halo \u2014 dunia", TgBackup.bacaResponsBatas(in));
    }

    @Test
    public void bacaResponsBatas_aliranKosongDanGalatMenjadiKosong() {
        assertEquals("", TgBackup.bacaResponsBatas(
                new java.io.ByteArrayInputStream(new byte[0])));
        java.io.InputStream rusak = new java.io.InputStream() {
            @Override
            public int read() throws java.io.IOException {
                throw new java.io.IOException("putus");
            }
        };
        assertEquals("", TgBackup.bacaResponsBatas(rusak));
    }

    // Audit 1466: pembaca respons bersama memilih aliran menurut
    // kode — masukan untuk 2xx, galat selain itu, tak ada aliran
    // berarti "".
    private static java.net.HttpURLConnection koneksiPalsu(
            final java.io.InputStream masuk, final java.io.InputStream galat) {
        return new java.net.HttpURLConnection(null) {
            @Override
            public void disconnect() {
            }

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public void connect() {
            }

            @Override
            public java.io.InputStream getInputStream() {
                return masuk;
            }

            @Override
            public java.io.InputStream getErrorStream() {
                return galat;
            }
        };
    }

    private static java.io.ByteArrayInputStream aliranUji(String teks) {
        return new java.io.ByteArrayInputStream(
                teks.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void bacaResponsTelegram_memilihAliranMenurutKode() throws Exception {
        assertEquals("isi-ok", TgBackup.bacaResponsTelegram(
                koneksiPalsu(aliranUji("isi-ok"), aliranUji("isi-galat")), 200));
        assertEquals("isi-galat", TgBackup.bacaResponsTelegram(
                koneksiPalsu(aliranUji("isi-ok"), aliranUji("isi-galat")), 429));
        assertEquals("", TgBackup.bacaResponsTelegram(
                koneksiPalsu(aliranUji("isi-ok"), null), 500));
        assertEquals("", TgBackup.bacaResponsTelegram(
                koneksiPalsu(null, aliranUji("isi-galat")), 204));
    }

    @Test
    public void pesanLimitTelegram_formatSamaDiSemuaTitik() {
        assertEquals("[tg] Kena limit Telegram - tunggu 3 dtk lalu coba lagi.",
                TgBackup.pesanLimitTelegram("Kena limit Telegram", 3000L));
        assertEquals("[tg] Unggah kena limit Telegram - tunggu 5 dtk lalu coba lagi.",
                TgBackup.pesanLimitTelegram("Unggah kena limit Telegram", 5000L));
    }

    @Test
    public void bacaResponsBatas_tepatSatuMbLolosLebihMenjadiKosong() {
        byte[] pas = new byte[1024 * 1024];
        java.util.Arrays.fill(pas, (byte) 'a');
        assertEquals(1024 * 1024, TgBackup.bacaResponsBatas(
                new java.io.ByteArrayInputStream(pas)).length());
        byte[] lebih = new byte[1024 * 1024 + 1];
        java.util.Arrays.fill(lebih, (byte) 'a');
        assertEquals("", TgBackup.bacaResponsBatas(
                new java.io.ByteArrayInputStream(lebih)));
    }

    // Audit 1382: hex32 adalah gerbang format rahasia alarm. Nilai
    // harapan diporting 1:1 dari badan hex32 (tepat 32 char [0-9a-f]).
    @Test
    public void hex32_hanyaTigaPuluhDuaHexKecil() {
        assertTrue(TgBackup.hex32("0123456789abcdef0123456789abcdef"));
        assertTrue(TgBackup.hex32("ffffffffffffffffffffffffffffffff"));
        assertFalse(TgBackup.hex32(null));
        assertFalse(TgBackup.hex32(""));
        assertFalse(TgBackup.hex32("0123456789abcdef0123456789abcde"));
        assertFalse(TgBackup.hex32("0123456789abcdef0123456789abcdef0"));
        assertFalse(TgBackup.hex32("0123456789ABCDEF0123456789abcdef"));
        assertFalse(TgBackup.hex32("0123456789abcdef0123456789abcdeg"));
        assertFalse(TgBackup.hex32("0123456789abcdef0123456789abcde:"));
        assertFalse(TgBackup.hex32("0123456789abcdef0123456789abcde`"));
    }

    // Audit 1575: pengetatan izin lampiran hanya untuk dua
    // nama kunci persis — nama memuat "key" dari zip
    // rekayasa bukan kunci.
    @Test
    public void namaKunciLampiran_hanyaDuaNamaPersis() {
        assertTrue(TgBackup.namaKunciLampiran("rsa_key.pem"));
        assertTrue(TgBackup.namaKunciLampiran("rsa_key.der"));
        assertFalse(TgBackup.namaKunciLampiran(
                "attachments/key-cadangan"));
        assertFalse(TgBackup.namaKunciLampiran(
                "attachments/rsa_key.pem"));
        assertFalse(TgBackup.namaKunciLampiran("sends/xkey"));
        assertFalse(TgBackup.namaKunciLampiran("rsa_key.pem.bak"));
        assertFalse(TgBackup.namaKunciLampiran(null));
    }

    @Test
    public void trampolinStartBoleh_hanyaAndroid12DanExact() {
        assertTrue(TgBackup.trampolinStartBoleh(31, true));
        assertTrue(TgBackup.trampolinStartBoleh(34, true));
        assertFalse(TgBackup.trampolinStartBoleh(31, false));
        assertFalse(TgBackup.trampolinStartBoleh(30, true));
        assertFalse(TgBackup.trampolinStartBoleh(28, true));
    }

    @Test
    public void kodeTrampolin_slotBerbedaPerAksi() {
        // Audit 2971: tiga aksi penyala tiga slot berbeda,
        // agar trampolin tak saling menimpa; selainnya slot
        // start umum.
        assertEquals(TgBackup.REQ_START_SERVER,
                TgBackup.kodeTrampolin(ServerService.ACTION_START));
        assertEquals(TgBackup.REQ_START_SERVER_RESTART,
                TgBackup.kodeTrampolin(ServerService.ACTION_RESTART));
        assertEquals(TgBackup.REQ_START_SERVER_BACKUP,
                TgBackup.kodeTrampolin(ServerService.ACTION_TG_BACKUP));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_START),
                TgBackup.kodeTrampolin(ServerService.ACTION_RESTART));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_START),
                TgBackup.kodeTrampolin(ServerService.ACTION_TG_BACKUP));
        assertNotEquals(TgBackup.kodeTrampolin(ServerService.ACTION_RESTART),
                TgBackup.kodeTrampolin(ServerService.ACTION_TG_BACKUP));
        assertEquals(TgBackup.REQ_START_SERVER,
                TgBackup.kodeTrampolin("aksi-ngawur"));
        assertEquals(TgBackup.REQ_START_SERVER,
                TgBackup.kodeTrampolin(null));
    }
}
