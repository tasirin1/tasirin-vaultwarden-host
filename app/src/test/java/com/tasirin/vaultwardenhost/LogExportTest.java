package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LogExportTest {

    @Test
    public void namaLogFormatStempelDanAkhiranAcakHex() {
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        String a = LogExport.namaLog("20261028-120000-123", rnd);
        String b = LogExport.namaLog("20261028-120000-123", rnd);
        assertTrue(a.startsWith("tasirin-vaultwarden-host-log-20261028-120000-123-"));
        assertTrue(a.endsWith(".txt"));
        String acak = a.substring(a.lastIndexOf('-') + 1, a.length() - 4);
        assertTrue(acak.matches("[0-9a-f]{12}"));
        assertFalse(a.equals(b));
    }

    @Test
    public void tulisLogKeBerkasAman_tautanDitolakAudit3755()
            throws Exception {
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("vw3755").toFile();
        java.io.File biasa = new java.io.File(dir, "log.txt");
        java.nio.file.Files.write(biasa.toPath(),
                "ISI-BASI-PANJANG".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        LogExport.tulisLogKeBerkasAman(biasa, "BARU\n");
        org.junit.Assert.assertEquals("BARU\n", new String(
                java.nio.file.Files.readAllBytes(biasa.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
        java.io.File target = new java.io.File(dir, "target.db");
        java.io.File tautan = new java.io.File(dir, "tautan.txt");
        java.nio.file.Files.write(target.toPath(),
                "SENTINEL-TARGET\n".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
        boolean tautanDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    tautan.toPath(), target.toPath());
            tautanDibuat = true;
        } catch (Exception abaikan) {
            tautanDibuat = false;
        }
        org.junit.Assume.assumeTrue(
                "symlink tak bisa dibuat di mesin ini", tautanDibuat);
        boolean gagal = false;
        try {
            LogExport.tulisLogKeBerkasAman(tautan, "TIMPA\n");
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        org.junit.Assert.assertEquals("SENTINEL-TARGET\n",
                new String(java.nio.file.Files.readAllBytes(
                        target.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void eksporButuhIzinTulisAudit3505() {
        // Audit 3505: API 29 legacy storage wajib izin tulis.
        org.junit.Assert.assertTrue(LogExport.eksporButuhIzinTulis(28));
        org.junit.Assert.assertTrue(LogExport.eksporButuhIzinTulis(29));
        org.junit.Assert.assertFalse(LogExport.eksporButuhIzinTulis(30));
        org.junit.Assert.assertFalse(LogExport.eksporButuhIzinTulis(35));
    }
}
