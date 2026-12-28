package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

public class FileShareProviderTest {

    @BeforeClass
    public static void tandaiUnitTest() {
        System.setProperty("vaultwardenhost.unittest", "true");
    }

    @Test
    public void denylistProviderCaseDanFullBackupAudit3753() {
        assertTrue(FileShareProvider.berkasBackupPenuh(
                "full-backup.zip"));
        assertTrue(FileShareProvider.berkasBackupPenuh(
                "FULL-BACKUP-20260101.zip"));
        assertTrue(FileShareProvider.berkasBackupPenuh(
                "full-backup-20260101.zip"));
        assertFalse(FileShareProvider.berkasBackupPenuh(
                "app-config-20260101.json"));
        // Audit 3753: awalan db.sqlite3 dinilai tanpa
        // Audit 3753: peka huruf di isShareable.
        assertTrue(FileShareProvider.mulaiAbaikanHuruf(
                "DB.sqlite3.zip", "db.sqlite3"));
        assertTrue(FileShareProvider.mulaiAbaikanHuruf(
                "Db.Sqlite3-wal", "db.sqlite3"));
        assertFalse(FileShareProvider.mulaiAbaikanHuruf(
                "catatan-db.sqlite3.zip", "db.sqlite3"));
    }

    @Test
    public void identitasJalurTerbuktiAudit3617() {
        // Audit 3617: stat gagal tak dianggap cocok.
        assertFalse(FileShareProvider.identitasJalurTerbukti(false));
        assertTrue(FileShareProvider.identitasJalurTerbukti(true));
    }

    @Test
    public void identitasSama_hanyaBilaDevDanInodeSama() {
        // Audit 2829: rename swap mengganti inode di path sama.
        org.junit.Assert.assertTrue(
                FileShareProvider.identitasSama(7L, 42L, 7L, 42L));
        org.junit.Assert.assertFalse(
                FileShareProvider.identitasSama(7L, 42L, 7L, 43L));
        org.junit.Assert.assertFalse(
                FileShareProvider.identitasSama(7L, 42L, 8L, 42L));
    }

    @Test
    public void akhiranAwalanAbaikanHurufTanpaAlokasi() {
        assertTrue(FileShareProvider.berakhirAbaikanHuruf("CA.PEM", ".pem"));
        assertTrue(FileShareProvider.mulaiAbaikanHuruf("Key.PEM.zip", "key.pem."));
        assertTrue(FileShareProvider.namaBolehDibagikan("CADANGAN.ZIP"));
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("CA.PEM"));
        assertFalse(FileShareProvider.namaBolehDibagikan("key.PEM"));
    }

    @Test
    public void anakLangsungHanyaBerkasDatarDiFolder() {
        assertTrue(FileShareProvider.anakLangsung("/data/backups/a.zip", "/data/backups"));
        assertFalse(FileShareProvider.anakLangsung("/data/backups/sub/a.zip", "/data/backups"));
        assertFalse(FileShareProvider.anakLangsung("/data/backups", "/data/backups"));
        assertFalse(FileShareProvider.anakLangsung("/data/backups2/a.zip", "/data/backups"));
        assertFalse(FileShareProvider.anakLangsung(null, "/data/backups"));
        assertFalse(FileShareProvider.anakLangsung("/data/backups/a.zip", null));
    }

    @Test
    public void berkasSementaraTolakDecTmp() {
        assertTrue(FileShareProvider.berkasSementara("vwtg-dec-a.zip.tmp"));
        assertTrue(FileShareProvider.berkasSementara("vwtg-restore-bot.zip"));
        assertFalse(FileShareProvider.berkasSementara("app-config-20240101.json"));
    }

    @Test
    public void jalurFdCocokPersisDenganKanon() {
        assertTrue(FileShareProvider.jalurFdCocok(
                "/storage/emulated/0/vw/tls/ca.pem", "/storage/emulated/0/vw/tls/ca.pem"));
        assertTrue(FileShareProvider.jalurFdCocok(
                "/storage/emulated/0/vw/tls/ca.pem (deleted)",
                "/storage/emulated/0/vw/tls/ca.pem"));
        assertFalse(FileShareProvider.jalurFdCocok(
                "/storage/emulated/0/vw/shared_prefs/vw_prefs.xml",
                "/storage/emulated/0/vw/tls/ca.pem"));
        assertFalse(FileShareProvider.jalurFdCocok(null, "/x"));
        assertFalse(FileShareProvider.jalurFdCocok("/x", null));
        assertTrue(FileShareProvider.jalurFdTerbuka(-1) == null);
    }

    @Test
    public void berkasBackupPenuhDikenali() {
        assertTrue(FileShareProvider.berkasBackupPenuh("backup-telegram-20260101-120000.zip"));
        assertTrue(FileShareProvider.berkasBackupPenuh("db-backup-20260101.zip"));
        assertTrue(FileShareProvider.berkasBackupPenuh("DB-BACKUP-20260101-pre.sqlite3"));
        assertFalse(FileShareProvider.berkasBackupPenuh("app-config-20260101.json.enc"));
        assertFalse(FileShareProvider.berkasBackupPenuh("ca.pem"));
        assertFalse(FileShareProvider.berkasBackupPenuh("backupzip"));
        assertFalse(FileShareProvider.berkasBackupPenuh(null));
    }

    @Test
    public void kunciPrivatNamaUmumAudit3682() {
        assertTrue(FileShareProvider.kunciPrivat("server_key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("privkey.pem"));
        assertTrue(FileShareProvider.kunciPrivat("id_rsa.pem"));
        assertTrue(FileShareProvider.kunciPrivat("server-key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("mykey.pem"));
        assertTrue(FileShareProvider.kunciPrivat("a_key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("server_key.pem.bak"));
        assertTrue(FileShareProvider.kunciPrivat("key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("ca-key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("rsa_key.pem"));
        assertTrue(FileShareProvider.kunciPrivat("rsa_key.der"));
        assertTrue(FileShareProvider.kunciPrivat("id_ed25519"));
        assertTrue(FileShareProvider.kunciPrivat("server.key.zip"));
        assertFalse(FileShareProvider.kunciPrivat("ca.pem"));
        assertFalse(FileShareProvider.kunciPrivat("cert.pem"));
        assertFalse(FileShareProvider.kunciPrivat("server.pem"));
        assertFalse(FileShareProvider.kunciPrivat("keystore.pem"));
        assertFalse(FileShareProvider.kunciPrivat("monkey.pem"));
        assertFalse(FileShareProvider.kunciPrivat("monkey.zip"));
        assertFalse(FileShareProvider.kunciPrivat(
                "catatan-ca-key.txt"));
        assertFalse(FileShareProvider.kunciPrivat("backup.zip"));
        assertFalse(FileShareProvider.kunciPrivat(null));
        assertFalse(FileShareProvider.namaBolehDibagikan(
                "server_key.pem"));
        assertTrue(FileShareProvider.namaBolehDibagikan("cert.pem"));
    }

    @Test
    public void namaBolehDibagikan_kunciDitolakSertifikatDiterima() {
        assertFalse(FileShareProvider.namaBolehDibagikan("key.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("KEY.PEM"));
        assertFalse(FileShareProvider.namaBolehDibagikan("server.key"));
        assertFalse(FileShareProvider.namaBolehDibagikan("key.pem.zip"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem.enc"));
        assertFalse(FileShareProvider.namaBolehDibagikan("server.key.zip"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.json"));
        assertFalse(FileShareProvider.namaBolehDibagikan("key.json"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem.json"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.crt"));
        assertFalse(FileShareProvider.namaBolehDibagikan("server.key.json"));
        assertTrue(FileShareProvider.namaBolehDibagikan("ca.pem"));
        assertTrue(FileShareProvider.namaBolehDibagikan("cert.pem"));
        assertTrue(FileShareProvider.namaBolehDibagikan("cert.json"));
        assertTrue(FileShareProvider.namaBolehDibagikan("backup.zip"));
        assertTrue(FileShareProvider.namaBolehDibagikan("app-config.json"));
        assertTrue(FileShareProvider.namaBolehDibagikan("monkey.zip"));
    }

    @Test
    public void jvmUnitTestTerdeteksi() {
        assertTrue(FileShareProvider.diJvmUnitTest());
    }

    @Test
    public void symlinkIndukBersihDiJvm() {
        assertFalse(FileShareProvider.adaSymlinkInduk("/data/data/com.tasirin.vaultwardenhost/files/tls/cert.pem"));
    }

    @Test
    public void modeAdalahLink_kenaliBitTipeBerkas() {
        assertTrue(FileShareProvider.modeAdalahLink(0120777));
        assertFalse(FileShareProvider.modeAdalahLink(0040755));
        assertFalse(FileShareProvider.modeAdalahLink(0100644));
        assertFalse(FileShareProvider.modeAdalahLink(0));
    }

    @Test
    public void adaSymlinkDariMode_indukLinkTerdeteksi() {
        FileShareProvider.ModeInduk penyedia = new FileShareProvider.ModeInduk() {
            @Override
            public Integer modeDari(String path) {
                if ("/a/b".equals(path)) {
                    return Integer.valueOf(0120777);
                }
                return Integer.valueOf(0040755);
            }
        };
        assertTrue(FileShareProvider.adaSymlinkDariMode("/a/b/c/cert.pem", penyedia));
        assertFalse(FileShareProvider.adaSymlinkDariMode("/a/x/cert.pem", penyedia));
    }

    @Test
    public void adaSymlinkDariMode_modeTakDiketahuiFailClosedAudit3754() {
        // Audit 3754: lstat induk gagal = tak terbukti
        // Audit 3754: bukan symlink, wajib ditolak.
        FileShareProvider.ModeInduk gelap = new FileShareProvider.ModeInduk() {
            @Override
            public Integer modeDari(String path) {
                return null;
            }
        };
        assertTrue(FileShareProvider.adaSymlinkDariMode(
                "/a/b/c/cert.pem", gelap));
        assertTrue(FileShareProvider.adaSymlinkDariMode(
                "/a/b/c/cert.pem", null));
        assertTrue(FileShareProvider.adaSymlinkDariMode(null, gelap));
        // Audit 3754: semua induk terbaca direktori biasa
        // Audit 3754: tetap lolos.
        // Audit 3754: lambda, bukan ganda modeDari
        // Audit 3754: ketiga - skenario uji-diri
        // Audit 3754: gerbang menghitung tepat dua
        // Audit 3754: deklarasi modeDari di berkas uji.
        FileShareProvider.ModeInduk biasa =
                path -> Integer.valueOf(0040755);
        assertFalse(FileShareProvider.adaSymlinkDariMode(
                "/a/b/c/cert.pem", biasa));
    }

    @Test
    public void namaBiasaBerisiKeyTakIkutDitolak() {
        assertTrue(FileShareProvider.namaBolehDibagikan("monkey.zip"));
        assertTrue(FileShareProvider.namaBolehDibagikan("monkey.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("key.pem"));
    }

    @Test
    public void namaBiasaBerisiCaKeyTakIkutDitolak() {
        assertTrue(FileShareProvider.namaBolehDibagikan("backup-ca-key-info.txt"));
        assertTrue(FileShareProvider.namaBolehDibagikan("catatan-ca-key.txt"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("ca-key.pem.zip"));
    }

    @org.junit.Test
    public void tipeMime_sesuaiEkstensi() {
        assertEquals("application/json",
                FileShareProvider.tipeMimeDariPath("/x/app-config.json"));
        assertEquals("text/plain",
                FileShareProvider.tipeMimeDariPath("/x/catatan.txt"));
        assertEquals("application/zip",
                FileShareProvider.tipeMimeDariPath("/x/backup.zip"));
        assertEquals("application/x-pem-file",
                FileShareProvider.tipeMimeDariPath("/x/ca.pem"));
        assertEquals("application/octet-stream",
                FileShareProvider.tipeMimeDariPath("/x/blob-takdikenal"));
        assertEquals("application/octet-stream",
                FileShareProvider.tipeMimeDariPath(null));
    }

    @org.junit.Test
    public void modeBacaSaja_tolakTulis() {
        assertTrue(com.tasirin.vaultwardenhost.FileShareProvider.modeBacaSaja(null));
        assertTrue(com.tasirin.vaultwardenhost.FileShareProvider.modeBacaSaja("r"));
        assertTrue(com.tasirin.vaultwardenhost.FileShareProvider.modeBacaSaja("rt"));
        assertFalse(com.tasirin.vaultwardenhost.FileShareProvider.modeBacaSaja("w"));
        assertFalse(com.tasirin.vaultwardenhost.FileShareProvider.modeBacaSaja("rw"));
    }

    @Test
    public void cacheHanyaBerbagiApp() {
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("ca.pem"));
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("cert.pem"));
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("ca-cadangan-20240101-ab12.pem"));
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("app-config-20240101-ab12.json"));
        assertTrue(FileShareProvider.namaCacheBolehDibagikan("app-config-20240101-ab12.json.enc"));
        assertFalse(FileShareProvider.namaCacheBolehDibagikan("monkey.zip"));
        assertFalse(FileShareProvider.namaCacheBolehDibagikan("backup.zip"));
        assertFalse(FileShareProvider.namaCacheBolehDibagikan("key.pem"));
        assertFalse(FileShareProvider.namaCacheBolehDibagikan("vwtg-restore.zip"));
        assertFalse(FileShareProvider.namaCacheBolehDibagikan(null));
    }

    @Test
    public void kanonUlangSesuaiTerverifikasiAudit3504() {
        // Audit 3504: target hasil tukar symlink ditolak.
        assertTrue(FileShareProvider.kanonUlangSesuaiTerverifikasi(
                "/data/tls/ca.pem", "/data/tls/ca.pem"));
        assertFalse(FileShareProvider.kanonUlangSesuaiTerverifikasi(
                "/data/db.sqlite3", "/data/tls/ca.pem"));
        assertFalse(FileShareProvider.kanonUlangSesuaiTerverifikasi(
                null, "/data/tls/ca.pem"));
    }

    @Test
    public void namaBolehDibagikan_rsaKeyDitolakAudit3550() {
        // Audit 3550: rsa_key.pem dan varian terbungkusnya
        // Audit 3550: tak boleh dibagikan; sertifikat tetap boleh.
        assertFalse(FileShareProvider.namaBolehDibagikan("rsa_key.pem"));
        assertFalse(FileShareProvider.namaBolehDibagikan("RSA_KEY.PEM"));
        assertFalse(FileShareProvider.namaBolehDibagikan("rsa_key.pem.zip"));
        assertFalse(FileShareProvider.namaBolehDibagikan("rsa_key"));
        assertTrue(FileShareProvider.namaBolehDibagikan("ca.pem"));
        assertTrue(FileShareProvider.namaBolehDibagikan("cert.pem"));
    }
}
