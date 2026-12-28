package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class UpdaterTest {



    @Test
    public void parseTerbitMsMemilihObjekYangBenar() {
        // Audit 2792: published_at diambil dari objek
        // rilis yang tag-nya cocok, bukan objek tetangga.
        String body = "[{\"tag_name\": \"v1.36.0\","
                + "\"published_at\": \"2026-11-20T01:00:00Z\"},"
                + "{\"tag_name\": \"v1.35.0\","
                + "\"published_at\": \"2026-10-01T01:00:00Z\"}]";
        assertEquals(Updater.parseIsoUtcMs("2026-11-20T01:00:00Z"),
                Updater.parseTerbitMs(body, "1.36.0"));
        assertEquals(Updater.parseIsoUtcMs("2026-10-01T01:00:00Z"),
                Updater.parseTerbitMs(body, "1.35.0"));
        assertEquals(-1, Updater.parseTerbitMs(body, "1.34.0"));
        assertEquals(-1, Updater.parseTerbitMs(null, "1.36.0"));
        assertEquals(-1, Updater.parseTerbitMs(body, null));
        // Audit 3610: published_at di dalam body tak dipakai.
        String badanJahat = "[{\"tag_name\": \"v1.36.0\","
                + "\"body\": \"x \"published_at\": "
                + "\"2020-01-01T00:00:00Z\" y\"}]";
        assertEquals(-1, Updater.parseTerbitMs(badanJahat, "1.36.0"));
        assertEquals(-1, Updater.parseIsoUtcMs("bukan-tanggal"));
        assertEquals(-1, Updater.parseIsoUtcMs(null));
        assertTrue(Updater.parseIsoUtcMs("2026-11-20T01:00:00Z") > 0);
    }

    @Test
    public void lantaiVersiDanDowngrade2788() {
        // Audit 2788: lantai keras + deteksi downgrade.
        assertTrue(Updater.versiDiBawahLantai("1.29.0"));
        assertTrue(Updater.versiDiBawahLantai("1.32.9"));
        assertFalse(Updater.versiDiBawahLantai("1.33.0"));
        // Audit 3524: prerelease di lantai belum memuat
        // perbaikan finalnya.
        assertTrue(Updater.versiDiBawahLantai("1.33.0-beta"));
        assertTrue(Updater.versiDiBawahLantai("v1.33.0-rc.1"));
        assertFalse(Updater.versiDiBawahLantai("1.33.1-beta"));
        assertFalse(Updater.versiDiBawahLantai("1.36.0"));
        assertFalse(Updater.versiDiBawahLantai(""));
        assertFalse(Updater.versiDiBawahLantai(null));
        assertTrue(Updater.versiDowngrade("1.36.0", "1.35.0"));
        assertFalse(Updater.versiDowngrade("1.36.0", "1.36.0"));
        assertFalse(Updater.versiDowngrade("1.36.0", "1.37.0"));
        assertFalse(Updater.versiDowngrade(null, "1.35.0"));
        assertFalse(Updater.versiDowngrade("1.36.0", null));
    }

    @Test
    public void pinBinaryDitolak_hanyaBawahLantai() {
        // Audit 3058/3067: keputusan penegakan lantai yang
        // dipakai versiTargetBinary (jalur Start) dan
        // simpanKuncianBinary (titik simpan pin).
        assertTrue(Updater.pinBinaryDitolak("1.32.0"));
        assertTrue(Updater.pinBinaryDitolak("1.29.0"));
        assertFalse(Updater.pinBinaryDitolak("1.33.0"));
        assertFalse(Updater.pinBinaryDitolak("1.37.1"));
        assertFalse(Updater.pinBinaryDitolak(""));
        assertFalse(Updater.pinBinaryDitolak(null));
    }

    @Test
    public void hasilUnduhDiBawahLantaiAudit3450() {
        // Audit 3450 (Audit 3467): keputusan penegakan
        // lantai di titik pasang unduhan segar - yang
        // dinilai versi TERDETEKSI hasil detectVersion,
        // bukan versi diminta/pin. Di bawah lantai ditolak
        // walau asetnya genuine (SHA-256 ASLI tak
        // menghentikan downgrade); tepat di lantai dan di
        // atasnya lolos; tak terbaca lolos (detectVersion
        // null sudah dilempar sebelum seam dipanggil).
        assertTrue(Updater.hasilUnduhDiBawahLantai("1.32.0"));
        assertTrue(Updater.hasilUnduhDiBawahLantai("1.29.0"));
        assertTrue(Updater.hasilUnduhDiBawahLantai("1.32.9"));
        assertFalse(Updater.hasilUnduhDiBawahLantai("1.33.0"));
        assertFalse(Updater.hasilUnduhDiBawahLantai("1.37.5"));
        assertFalse(Updater.hasilUnduhDiBawahLantai(""));
        assertFalse(Updater.hasilUnduhDiBawahLantai(null));
    }

    @Test
    public void pinWebVaultDitolak_hanyaBawahLantai() {
        // Audit 3262: cermin pinBinaryDitolak_hanyaBawahLantai
        // untuk jalur web-vault - keputusan penegakan lantai
        // yang dipakai versiTargetWebVault (jalur target) dan
        // simpanKuncianWebVault (titik simpan pin). Pin 1.32.0
        // wajib ditolak sehingga target jatuh ke latest.
        assertTrue(Updater.pinWebVaultDitolak("1.32.0"));
        assertTrue(Updater.pinWebVaultDitolak("1.29.0"));
        assertFalse(Updater.pinWebVaultDitolak("1.33.0"));
        assertFalse(Updater.pinWebVaultDitolak("1.37.1"));
        assertFalse(Updater.pinWebVaultDitolak(""));
        assertFalse(Updater.pinWebVaultDitolak(null));
    }

    @Test
    public void pesanGalatUnduh_intiTeredaksi() {
        // Audit 3014: URL lengkap di pesan exception
        // tidak tampil mentah ke bot/status.
        String out = Updater.pesanGalatUnduh("Unduh binary",
                new Exception("Server returned HTTP response code: 403"
                        + " for URL: https://api.github.com/repos/x/y"));
        org.junit.Assert.assertTrue(out.contains("<url>"));
        org.junit.Assert.assertFalse(out.contains("api.github.com"));
        String zip = Updater.pesanGalatUnduh("Unduh web-vault",
                new java.util.zip.ZipException(
                        "invalid block di https://contoh.invalid/a.zip"));
        org.junit.Assert.assertTrue(zip.contains("<url>"));
        org.junit.Assert.assertFalse(zip.contains("contoh.invalid"));
    }

    @Test
    public void ramahGalatUnduh_produkCorongLolosPesanMentahTeredaksi() {
        // Audit 3014: produk corong tidak dipotong
        // ulang; pesan mentah berkata-saran teredaksi.
        Exception e = new Exception("mentah");
        String corong = Updater.pesanGalatUnduh("Unduh binary",
                new Exception("gagal total"));
        org.junit.Assert.assertEquals(corong,
                Updater.ramahGalatUnduh(corong, "Unduh binary", e));
        String mentah = "Cek internet STB lalu buka"
                + " https://rahasia.invalid/jalur?x=1";
        String ramah = Updater.ramahGalatUnduh(mentah, "Unduh binary", e);
        org.junit.Assert.assertTrue(ramah.contains("<url>"));
        org.junit.Assert.assertFalse(ramah.contains("rahasia.invalid"));
    }

    @Test
    public void kodeSementara_hanyaGangguanSesaat() {
        assertTrue(Updater.kodeSementara(429));
        assertTrue(Updater.kodeSementara(408));
        assertTrue(Updater.kodeSementara(500));
        assertTrue(Updater.kodeSementara(503));

        assertTrue(Updater.kodeSementara(403));
        assertFalse(Updater.kodeSementara(404));
        assertFalse(Updater.kodeSementara(200));
    }

    @Test
    public void totalDariContentRange_bacaUkuranTotalAtauMinusSatu() {
        assertEquals(12345L, Updater.totalDariContentRange("bytes */12345"));
        assertEquals(7L, Updater.totalDariContentRange("bytes 0-6/7"));
        assertEquals(-1L, Updater.totalDariContentRange(null));
        assertEquals(-1L, Updater.totalDariContentRange(""));
        assertEquals(-1L, Updater.totalDariContentRange("bytes */"));
        assertEquals(-1L, Updater.totalDariContentRange("bytes */0"));
        assertEquals(-1L, Updater.totalDariContentRange("bytes */abc"));
    }

    @Test
    public void zipSudahGagal_hanyaUntukZipYangSama() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-zipgagal-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        try {
            java.io.File zip = new java.io.File(dir, "web-vault.zip");
            java.nio.file.Files.write(zip.toPath(), "isi-zip".getBytes(StandardCharsets.UTF_8));
            java.io.File penanda = new java.io.File(dir, "web-vault.zip.gagal");
            assertFalse(Updater.zipSudahGagal(penanda, zip));
            Updater.catatZipGagal(penanda, zip);
            assertTrue(Updater.zipSudahGagal(penanda, zip));
            java.nio.file.Files.write(zip.toPath(),
                    "isi-zip-berubah-lebih-panjang".getBytes(StandardCharsets.UTF_8));
            assertFalse(Updater.zipSudahGagal(penanda, zip));
            long mtimeTetap = 1_700_000_000_000L;
            java.nio.file.Files.write(zip.toPath(), "isi-zip".getBytes(StandardCharsets.UTF_8));
            org.junit.Assert.assertTrue(zip.setLastModified(mtimeTetap));
            Updater.catatZipGagal(penanda, zip);
            java.nio.file.Files.write(zip.toPath(), "isi-abc".getBytes(StandardCharsets.UTF_8));
            org.junit.Assert.assertTrue(zip.setLastModified(mtimeTetap));
            assertFalse(Updater.zipSudahGagal(penanda, zip));
            assertFalse(Updater.zipSudahGagal(null, zip));
            assertFalse(Updater.zipSudahGagal(penanda, null));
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
    public void tautanTmpStagingAudit3660() throws Exception {
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("wv-tautan").toFile();
        try {
            java.io.File korban = new java.io.File(dir, "korban.txt");
            java.nio.file.Files.write(korban.toPath(),
                    "asli".getBytes(StandardCharsets.UTF_8));
            // Audit 3660: tmp tautan dibuang, korban utuh.
            java.io.File tmp = new java.io.File(dir, "web-vault.zip.1.37.6.tmp");
            java.nio.file.Files.createSymbolicLink(
                    tmp.toPath(), korban.toPath());
            assertTrue(Updater.siapkanBerkasTmpAman(tmp));
            assertFalse(Updater.tautanSimbol(tmp));
            assertEquals("asli", new String(
                    java.nio.file.Files.readAllBytes(korban.toPath()),
                    StandardCharsets.UTF_8));
            // Audit 3660: penanda tautan tak ditulisi
            // menembusnya dan tak dipercaya zipSudahGagal.
            java.io.File zip = new java.io.File(dir, "web-vault.zip");
            java.nio.file.Files.write(zip.toPath(),
                    "isi-zip".getBytes(StandardCharsets.UTF_8));
            java.io.File penanda = new java.io.File(
                    dir, "web-vault.zip.tmp.gagal");
            java.nio.file.Files.createSymbolicLink(
                    penanda.toPath(), korban.toPath());
            assertFalse(Updater.zipSudahGagal(penanda, zip));
            Updater.catatZipGagal(penanda, zip);
            assertEquals("asli", new String(
                    java.nio.file.Files.readAllBytes(korban.toPath()),
                    StandardCharsets.UTF_8));
            assertTrue(Updater.zipSudahGagal(penanda, zip));
            // Audit 3660: subfolder staging tautan membuat
            // jalur anak tak aman; jalur biasa aman.
            java.io.File staging = new java.io.File(dir, "staging");
            assertTrue(staging.mkdirs());
            java.io.File luar = new java.io.File(dir, "luar");
            assertTrue(luar.mkdirs());
            java.nio.file.Files.createSymbolicLink(
                    new java.io.File(staging, "assets").toPath(),
                    luar.toPath());
            assertFalse(Updater.jalurStagingAman(staging,
                    new java.io.File(staging, "assets/app.js")));
            assertTrue(Updater.jalurStagingAman(staging,
                    new java.io.File(staging, "index.html")));
            assertTrue(Updater.jalurStagingAman(staging,
                    new java.io.File(staging, "baru/app.js")));
            assertFalse(Updater.jalurStagingAman(staging,
                    new java.io.File(dir, "luar/app.js")));
        } finally {
            Updater.deleteRecursive(dir);
        }
    }

    @Test
    public void zipSudahGagal_denganSidikDiberikan() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-zipgagal3-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        try {
            java.io.File zip = new java.io.File(dir, "web-vault.zip");
            java.nio.file.Files.write(zip.toPath(), "isi-zip".getBytes(StandardCharsets.UTF_8));
            java.io.File penanda = new java.io.File(dir, "web-vault.zip.gagal");
            String sidik = "abcdef0123456789";
            assertFalse(Updater.zipSudahGagal(penanda, zip, sidik));
            Updater.catatZipGagal(penanda, zip, sidik);
            assertTrue(Updater.zipSudahGagal(penanda, zip, sidik));
            assertFalse(Updater.zipSudahGagal(penanda, zip, "0000ffff"));
            assertTrue(Updater.zipSudahGagal(penanda, zip, "ABCDEF0123456789"));
            assertFalse(Updater.zipSudahGagal(penanda, zip, ""));
            assertFalse(Updater.zipSudahGagal(penanda, zip, null));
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
    public void wvPayloadAda_wajibIndexBerisi() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-wvpayload-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        assertFalse(Updater.wvPayloadAda(dir));

        java.io.File json = new java.io.File(dir, "vw-version.json");
        assertTrue(json.createNewFile());
        assertFalse(Updater.wvPayloadAda(dir));

        java.io.File idx = new java.io.File(dir, "index.html");
        assertTrue(idx.createNewFile());
        assertFalse(Updater.wvPayloadAda(dir));
        java.nio.file.Files.write(idx.toPath(),
                "<html></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(Updater.wvPayloadAda(dir));
        assertFalse(Updater.wvPayloadAda(null));
        json.delete();
        idx.delete();
        dir.delete();
    }

    @Test
    public void wvPayloadSesuaiLantai_tolakDiBawahLantai() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwlantai").toFile();
        java.io.File idx = new java.io.File(dir, "index.html");
        java.io.File ver = new java.io.File(dir, "vw-version.json");
        try {
            assertFalse(Updater.wvPayloadSesuaiLantai(dir));
            assertFalse(Updater.wvPayloadSesuaiLantai(null));
            java.nio.file.Files.write(idx.toPath(),
                    "<html></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(Updater.wvPayloadSesuaiLantai(dir));
            java.nio.file.Files.write(ver.toPath(),
                    "{\"version\": \"1.32.0\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertFalse(Updater.wvPayloadSesuaiLantai(dir));
            java.nio.file.Files.write(ver.toPath(),
                    "{\"version\": \"1.33.0\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(Updater.wvPayloadSesuaiLantai(dir));
            java.nio.file.Files.write(ver.toPath(),
                    "{\"version\": \"1.37.3\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(Updater.wvPayloadSesuaiLantai(dir));
        } finally {
            ver.delete();
            idx.delete();
            dir.delete();
        }
    }

    @Test
    public void wvPayloadSesuaiLantai_tolakFolderTautan() throws Exception {
        // Audit 3317: folder web-vault berupa symlink tak boleh
        // Audit 3317: disajikan - isFile() mengikuti tautan.
        java.io.File nyata = java.nio.file.Files.createTempDirectory("vwnyata").toFile();
        java.io.File idx = new java.io.File(nyata, "index.html");
        try {
            java.nio.file.Files.write(idx.toPath(),
                    "<html></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(Updater.wvPayloadSesuaiLantai(nyata));
            java.nio.file.Path taut = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "vw-taut-" + System.nanoTime()).toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, nyata.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            try {
                // Audit 3317: isFile() mengikuti tautan - payload
                // Audit 3317: "ada", tapi gerbang sajikan menolaknya.
                assertTrue(Updater.wvPayloadAda(taut.toFile()));
                assertFalse(Updater.wvPayloadSesuaiLantai(taut.toFile()));
            } finally {
                taut.toFile().delete();
            }
        } finally {
            idx.delete();
            nyata.delete();
        }
    }

    @Test
    public void wvPayloadBukanTautan_tolakTautanBukanLantai() throws Exception {
        // Audit 3336: helper keputusan menolak tautan saja -
        // Audit 3336: lantai versi SENGAJA tak dicek di sini.
        java.io.File nyata = java.nio.file.Files.createTempDirectory("vwnyata3336").toFile();
        java.io.File idx = new java.io.File(nyata, "index.html");
        java.io.File kosong = java.nio.file.Files.createTempDirectory("vwkosong3336").toFile();
        try {
            assertFalse(Updater.wvPayloadBukanTautan(null));
            assertFalse(Updater.wvPayloadBukanTautan(kosong));
            java.nio.file.Files.write(idx.toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            assertTrue(Updater.wvPayloadBukanTautan(nyata));
            java.io.File ver = new java.io.File(nyata, "vw-version.json");
            try {
                java.nio.file.Files.write(ver.toPath(),
                        "{\"version\": \"1.32.0\"}".getBytes(StandardCharsets.UTF_8));
                assertTrue(Updater.wvPayloadBukanTautan(nyata));
            } finally {
                ver.delete();
            }
            java.nio.file.Path taut = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "vw-taut3336-" + System.nanoTime()).toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, nyata.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            try {
                assertTrue(Updater.wvPayloadAda(taut.toFile()));
                assertFalse(Updater.wvPayloadBukanTautan(taut.toFile()));
            } finally {
                taut.toFile().delete();
            }
        } finally {
            idx.delete();
            nyata.delete();
            kosong.delete();
        }
    }

    @Test
    public void wvDitolakKarenaTautan_bedakanTautanDanLantai() throws Exception {
        // Audit 3343: penilai penyebab penolakan - tautan
        // Audit 3343: berisi payload vs versi di bawah lantai.
        java.io.File nyata = java.nio.file.Files.createTempDirectory("vwnyata3343").toFile();
        java.io.File idx = new java.io.File(nyata, "index.html");
        java.io.File kosong = java.nio.file.Files.createTempDirectory("vwkosong3343").toFile();
        try {
            assertFalse(Updater.wvDitolakKarenaTautan(null));
            assertFalse(Updater.wvDitolakKarenaTautan(kosong));
            java.nio.file.Files.write(idx.toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            java.io.File ver = new java.io.File(nyata, "vw-version.json");
            try {
                java.nio.file.Files.write(ver.toPath(),
                        "{\"version\": \"1.32.0\"}".getBytes(StandardCharsets.UTF_8));
                assertFalse(Updater.wvDitolakKarenaTautan(nyata));
                java.nio.file.Files.write(ver.toPath(),
                        "{\"version\": \"1.37.3\"}".getBytes(StandardCharsets.UTF_8));
                assertFalse(Updater.wvDitolakKarenaTautan(nyata));
            } finally {
                ver.delete();
            }
            java.nio.file.Path taut = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "vw-taut3343-" + System.nanoTime()).toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, nyata.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            try {
                assertTrue(Updater.wvDitolakKarenaTautan(taut.toFile()));
            } finally {
                taut.toFile().delete();
            }
            java.nio.file.Path tautKosong = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "vw-tautkosong3343-" + System.nanoTime()).toPath();
            boolean dibuatKosong = false;
            try {
                java.nio.file.Files.createSymbolicLink(tautKosong, kosong.toPath());
                dibuatKosong = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuatKosong = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuatKosong);
            try {
                assertFalse(Updater.wvDitolakKarenaTautan(tautKosong.toFile()));
            } finally {
                tautKosong.toFile().delete();
            }
        } finally {
            idx.delete();
            nyata.delete();
            kosong.delete();
        }
    }

    @Test
    public void wvPayloadAda_tolakIndexTautan() throws Exception {
        // Audit 3354: index.html berupa tautan tak dihitung
        // Audit 3354: "ada" - isFile() mengikuti tautan.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwidx3354").toFile();
        java.io.File target = java.io.File.createTempFile("vw-idx-", ".html");
        try {
            java.nio.file.Files.write(target.toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            java.nio.file.Path taut = new java.io.File(dir, "index.html").toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, target.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            assertFalse(Updater.wvPayloadAda(dir));
            assertFalse(Updater.wvPayloadBukanTautan(dir));
            assertFalse(Updater.wvPayloadSesuaiLantai(dir));
            assertTrue(Updater.wvDitolakKarenaTautan(dir));
            taut.toFile().delete();
            java.nio.file.Files.write(new java.io.File(dir, "index.html").toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            java.io.File ver = new java.io.File(dir, "vw-version.json");
            try {
                java.nio.file.Files.write(ver.toPath(),
                        "{\"version\": \"1.37.3\"}".getBytes(StandardCharsets.UTF_8));
                assertTrue(Updater.wvPayloadAda(dir));
                assertTrue(Updater.wvPayloadBukanTautan(dir));
                assertTrue(Updater.wvPayloadSesuaiLantai(dir));
                assertFalse(Updater.wvDitolakKarenaTautan(dir));
            } finally {
                ver.delete();
            }
            new java.io.File(dir, "index.html").delete();
        } finally {
            target.delete();
            dir.delete();
        }
    }

    @Test
    public void wvPayloadSesuaiLantai_tolakVersiTautan() throws Exception {
        // Audit 3354: vw-version.json tautan mengklaim 1.37.5
        // Audit 3354: (atau 99.99.99) di atas payload yang
        // Audit 3354: versinya tak terbaca - lantai gagal
        // Audit 3354: TERTUTUP, bukan lolos lewat null (null
        // Audit 3354: lolos versiDiBawahLantai, :3565).
        // Audit 3354: Payload tetap "ada" (#3336: lantai
        // Audit 3354: tak dicek wvPayloadBukanTautan), tapi
        // Audit 3354: versinya tak dipercaya di semua jalur.
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwver3354").toFile();
        java.io.File target = java.io.File.createTempFile("vw-ver-", ".json");
        try {
            java.nio.file.Files.write(new java.io.File(dir, "index.html").toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            java.nio.file.Files.write(target.toPath(),
                    "{\"version\": \"1.37.5\"}".getBytes(StandardCharsets.UTF_8));
            java.nio.file.Path taut = new java.io.File(dir, "vw-version.json").toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, target.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            assertNull(Updater.readWvVersion(taut.toFile()));
            assertFalse(Updater.wvPayloadSesuaiLantai(dir));
            assertTrue(Updater.wvPayloadAda(dir));
            assertTrue(Updater.wvPayloadBukanTautan(dir));
            assertTrue(Updater.wvDitolakKarenaTautan(dir));
            java.nio.file.Files.write(target.toPath(),
                    "{\"version\": \"99.99.99\"}".getBytes(StandardCharsets.UTF_8));
            assertNull(Updater.readWvVersion(taut.toFile()));
            assertFalse(Updater.wvPayloadSesuaiLantai(dir));
            assertTrue(Updater.wvDitolakKarenaTautan(dir));
            taut.toFile().delete();
            java.nio.file.Files.write(new java.io.File(dir, "vw-version.json").toPath(),
                    "{\"version\": \"1.37.5\"}".getBytes(StandardCharsets.UTF_8));
            assertEquals("1.37.5", Updater.readWvVersion(
                    new java.io.File(dir, "vw-version.json")));
            assertTrue(Updater.wvPayloadSesuaiLantai(dir));
            assertFalse(Updater.wvDitolakKarenaTautan(dir));
            new java.io.File(dir, "vw-version.json").delete();
            new java.io.File(dir, "index.html").delete();
        } finally {
            target.delete();
            dir.delete();
        }
    }

    @Test
    public void webVaultReady_tolakFolderTautan() throws Exception {
        // Audit 3336: web-vault tautan = belum terpasang,
        // Audit 3336: situs pemanggil lalu menawarkan unduh.
        java.io.File data = java.nio.file.Files.createTempDirectory("vwsiap3336").toFile();
        java.io.File nyata = java.nio.file.Files.createTempDirectory("vwsiapnyata3336").toFile();
        java.io.File idxNyata = new java.io.File(nyata, "index.html");
        try {
            assertFalse(Updater.webVaultReady(null, data.getAbsolutePath()));
            assertFalse(Updater.webVaultReady(null, null));
            java.nio.file.Files.write(idxNyata.toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            java.io.File wv = new java.io.File(data, "web-vault");
            assertTrue(wv.mkdirs());
            java.io.File idx = new java.io.File(wv, "index.html");
            java.nio.file.Files.write(idx.toPath(),
                    "<html></html>".getBytes(StandardCharsets.UTF_8));
            assertTrue(Updater.webVaultReady(null, data.getAbsolutePath()));
            assertTrue(idx.delete());
            assertTrue(wv.delete());
            java.nio.file.Path taut = wv.toPath();
            boolean dibuat = false;
            try {
                java.nio.file.Files.createSymbolicLink(taut, nyata.toPath());
                dibuat = true;
            } catch (UnsupportedOperationException | java.io.IOException e) {
                dibuat = false;
            }
            org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", dibuat);
            try {
                assertFalse(Updater.webVaultReady(null, data.getAbsolutePath()));
            } finally {
                taut.toFile().delete();
            }
        } finally {
            idxNyata.delete();
            nyata.delete();
            data.delete();
        }
    }

    @Test
    public void pasangHasilUnduh_verifikasiShaLaluGantiAtomik() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwpasang").toFile();
        java.io.File tmp = new java.io.File(dir, "bin.tmp");
        java.io.File out = new java.io.File(dir, "bin");
        byte[] isi = new byte[]{1, 2, 3, 4};
        java.nio.file.Files.write(tmp.toPath(), isi);
        Updater.pasangHasilUnduh(tmp, out, Updater.sha256Hex(tmp));
        assertTrue(out.isFile());
        assertFalse(tmp.exists());
        assertArrayEquals(isi, java.nio.file.Files.readAllBytes(out.toPath()));

        java.io.File tmp2 = new java.io.File(dir, "bin2.tmp");
        java.nio.file.Files.write(tmp2.toPath(), new byte[]{9});
        boolean gagal = false;
        try {
            Updater.pasangHasilUnduh(tmp2, out,
                    "0000000000000000000000000000000000000000000000000000000000000000");
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        assertFalse(tmp2.exists());
        assertArrayEquals(isi, java.nio.file.Files.readAllBytes(out.toPath()));
        dir.delete();
    }

    @Test
    public void sidikBerkas_samaDenganSha256Hex_danKosongSaatGagal() throws Exception {
        java.io.File f = java.io.File.createTempFile("vw-sidik-", ".bin");
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write("isi uji sidik".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            org.junit.Assert.assertEquals(Updater.sha256Hex(f), Updater.sidikBerkas(f));
            org.junit.Assert.assertEquals("", Updater.sidikBerkas(
                    new java.io.File("/jalan/tak/ada/sidik.bin")));
            org.junit.Assert.assertEquals("", Updater.sidikBerkas(null));
        } finally {
            f.delete();
        }
    }

    @Test
    public void sha256Hex_cocokVektorEmasIndependen() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwsha").toFile();

        java.io.File kosong = new java.io.File(dir, "kosong");
        java.nio.file.Files.write(kosong.toPath(), new byte[0]);
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                Updater.sha256Hex(kosong));

        java.io.File abc = new java.io.File(dir, "abc");
        java.nio.file.Files.write(abc.toPath(), new byte[]{'a', 'b', 'c'});
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Updater.sha256Hex(abc));

        java.io.File sejuta = new java.io.File(dir, "sejuta");
        byte[] blokA = new byte[8192];
        java.util.Arrays.fill(blokA, (byte) 'a');
        try (java.io.OutputStream os = new java.io.FileOutputStream(sejuta)) {
            int sisa = 1_000_000;
            while (sisa > 0) {
                int n = Math.min(sisa, blokA.length);
                os.write(blokA, 0, n);
                sisa -= n;
            }
        }
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
                Updater.sha256Hex(sejuta));

        java.io.File pola = new java.io.File(dir, "pola");
        java.nio.file.Files.write(pola.toPath(), polaUji(200_000));
        assertEquals("8f9d1bf454d63cd9fc6edbe8f3f2331cc1f9b195c7ec90533717bf243ae966c7",
                Updater.sha256Hex(pola));
        dir.delete();
    }

    private static byte[] polaUji(int panjang) {
        byte[] isi = new byte[panjang];
        for (int i = 0; i < panjang; i++) {
            isi[i] = (byte) ((i * 31 + 7) % 256);
        }
        return isi;
    }

    @Test
    public void pasangHasilUnduh_berkasBesarChecksumEmas() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwpasang3").toFile();
        java.io.File tmp = new java.io.File(dir, "bin.tmp");
        java.io.File out = new java.io.File(dir, "bin");
        byte[] isi = polaUji(200_000);
        java.nio.file.Files.write(tmp.toPath(), isi);
        Updater.pasangHasilUnduh(tmp, out,
                "8f9d1bf454d63cd9fc6edbe8f3f2331cc1f9b195c7ec90533717bf243ae966c7");
        assertTrue(out.isFile());
        assertFalse(tmp.exists());
        assertArrayEquals(isi, java.nio.file.Files.readAllBytes(out.toPath()));

        java.io.File tmp2 = new java.io.File(dir, "bin2.tmp");
        java.nio.file.Files.write(tmp2.toPath(), isi);
        boolean gagal = false;
        try {
            Updater.pasangHasilUnduh(tmp2, out,
                    "8f9d1bf454d63cd9fc6edbe8f3f2331cc1f9b195c7ec90533717bf243ae966c8");
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        assertArrayEquals(isi, java.nio.file.Files.readAllBytes(out.toPath()));
        dir.delete();
    }

    @Test
    public void pasangHasilUnduh_tmpHilangTapiTujuanCocokDianggapSukses() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwpasang2").toFile();
        java.io.File tmp = new java.io.File(dir, "bin.tmp");
        java.io.File out = new java.io.File(dir, "bin");
        byte[] isi = new byte[]{5, 6, 7, 8};
        java.nio.file.Files.write(out.toPath(), isi);
        String sha = Updater.sha256Hex(out);

        Updater.pasangHasilUnduh(tmp, out, sha);
        assertArrayEquals(isi, java.nio.file.Files.readAllBytes(out.toPath()));

        boolean gagal = false;
        try {
            Updater.pasangHasilUnduh(tmp, new java.io.File(dir, "bin-lain"), sha);
        } catch (java.io.IOException e) {
            gagal = true;
        }
        assertTrue(gagal);
        dir.delete();
    }

    @Test
    public void tautanSimbol_bedakanLinkDanBiasa() throws Exception {
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-link-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        java.io.File biasa = new java.io.File(dir, "biasa.txt");
        assertTrue(biasa.createNewFile());
        assertFalse(Updater.tautanSimbol(biasa));
        java.nio.file.Path link = new java.io.File(dir, "taut").toPath();
        boolean tautDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(link, biasa.toPath());
            tautDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            tautDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautDibuat);
        assertTrue(Updater.tautanSimbol(link.toFile()));
        link.toFile().delete();

        java.io.File sub = new java.io.File(dir, "sub");
        assertTrue(sub.mkdirs());
        java.nio.file.Path indukLink = new java.io.File(dir, "induk-link").toPath();
        boolean indukDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(indukLink, sub.toPath());
            indukDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            indukDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", indukDibuat);
        java.io.File anak = new java.io.File(indukLink.toFile(), "anak.txt");
        assertTrue(anak.createNewFile());
        assertFalse(Updater.tautanSimbol(anak));
        anak.delete();
        indukLink.toFile().delete();
        sub.delete();
        biasa.delete();
        dir.delete();
    }

    // Audit 3434: deleteRecursive - symlink ke direktori dihapus
    // Audit 3434: sebagai tautan tanpa menyentuh target; hapus
    // Audit 3434: rekursif bersarang; null/hilang = no-op; dan
    // Audit 3434: TAUTAN GANTUNG kini dihapus (quirk yang
    // Audit 3434: diperbaiki commit ini: cek tautanSimbol dulu -
    // Audit 3434: !exists() mengikuti tautan, jadi tautan gantung
    // Audit 3434: dulu lolos tanpa dihapus).
    @Test
    public void deleteRecursiveAudit3434() throws Exception {
        Updater.deleteRecursive(null);
        Updater.deleteRecursive(new java.io.File("/tidak-ada-vw-3434"));

        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-del-3434-" + System.nanoTime());
        java.io.File sub = new java.io.File(dir, "sub");
        java.io.File dalam = new java.io.File(sub, "dalam.txt");
        assertTrue(sub.mkdirs());
        assertTrue(dalam.createNewFile());
        Updater.deleteRecursive(dir);
        assertFalse(dir.exists());

        java.io.File target = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-del-3434-target-" + System.nanoTime());
        assertTrue(target.mkdirs());
        java.io.File tetap = new java.io.File(target, "tetap.txt");
        assertTrue(tetap.createNewFile());
        java.nio.file.Path link = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-del-3434-link-" + System.nanoTime()).toPath();
        boolean tautDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(link, target.toPath());
            tautDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            tautDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", tautDibuat);
        Updater.deleteRecursive(link.toFile());
        assertFalse(java.nio.file.Files.isSymbolicLink(link));
        assertTrue(tetap.exists());

        java.io.File wadah = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-del-3434-gantung-" + System.nanoTime());
        assertTrue(wadah.mkdirs());
        java.nio.file.Path gantung = new java.io.File(wadah, "x").toPath();
        boolean gantungDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    gantung, new java.io.File("/tidak-ada-vw-3434").toPath());
            gantungDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            gantungDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", gantungDibuat);
        assertTrue(java.nio.file.Files.isSymbolicLink(gantung));
        Updater.deleteRecursive(wadah);
        assertFalse(wadah.exists());
        assertFalse(java.nio.file.Files.isSymbolicLink(gantung));
        tetap.delete();
        target.delete();
    }

    // Audit 3434 (tindak lanjut): tautanSimbol kini mendeteksi
    // Audit 3434 (tindak lanjut): tautan gantung lewat daftar induk -
    // Audit 3434 (tindak lanjut): perbandingan kanonik saja salah
    // Audit 3434 (tindak lanjut): menilai bukan-tautan di Temurin 17.
    @Test
    public void tautanSimbolAudit3434() throws Exception {
        assertFalse(Updater.tautanSimbol(null));
        assertFalse(Updater.tautanSimbol(
                new java.io.File("/tidak-ada-vw-3434")));
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-taut-3434-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        assertFalse(Updater.tautanSimbol(dir));
        java.io.File biasa = new java.io.File(dir, "biasa.txt");
        assertTrue(biasa.createNewFile());
        assertFalse(Updater.tautanSimbol(biasa));
        assertFalse(Updater.tautanSimbol(new java.io.File(dir, "hilang.txt")));
        java.io.File target = new java.io.File(dir, "target.txt");
        assertTrue(target.createNewFile());
        java.nio.file.Path hidup = new java.io.File(dir, "hidup").toPath();
        boolean hidupDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(hidup, target.toPath());
            hidupDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            hidupDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", hidupDibuat);
        assertTrue(Updater.tautanSimbol(hidup.toFile()));
        java.nio.file.Path gantung = new java.io.File(dir, "gantung").toPath();
        boolean gantungDibuat = false;
        try {
            java.nio.file.Files.createSymbolicLink(
                    gantung, new java.io.File("/tidak-ada-vw-3434").toPath());
            gantungDibuat = true;
        } catch (UnsupportedOperationException | java.io.IOException e) {
            gantungDibuat = false;
        }
        org.junit.Assume.assumeTrue("symlink tak bisa dibuat di mesin ini", gantungDibuat);
        assertTrue(Updater.tautanSimbol(gantung.toFile()));
        Updater.deleteRecursive(dir);
    }

    private static java.io.File berkasUmurAudit3435(java.io.File dir, String nama,
            long kiniMs, long umurMenit) throws Exception {
        java.io.File f = new java.io.File(dir, nama);
        assertTrue(f.createNewFile());
        assertTrue(f.setLastModified(kiniMs - umurMenit * 60L * 1000L));
        return f;
    }

    // Audit 3435: sapuTmpUnduhBasiStatis (seam kiniMs + aktif) -
    // Audit 3435: x.tmp umur 11 menit dihapus, 9 menit tahan;
    // Audit 3435: tmp aktif tahan; .tmp.gagal milik tmp aktif
    // Audit 3435: tahan, yatim 11 menit dihapus; x.log tahan;
    // Audit 3435: kecuali (+ .gagal-nya) tahan.
    @Test
    public void sapuTmpUnduhBasiStatisAudit3435() throws Exception {
        long kini = System.currentTimeMillis();
        java.io.File dir = new java.io.File(
                System.getProperty("java.io.tmpdir"),
                "vw-sapu-3435-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        java.io.File tua = berkasUmurAudit3435(dir, "x.tua.tmp", kini, 11);
        java.io.File muda = berkasUmurAudit3435(dir, "x.muda.tmp", kini, 9);
        java.io.File aktif = berkasUmurAudit3435(dir, "x.aktif.tmp", kini, 11);
        java.io.File aktifGagal = berkasUmurAudit3435(
                dir, "x.aktif.tmp.gagal", kini, 11);
        java.io.File yatimGagal = berkasUmurAudit3435(
                dir, "x.yatim.tmp.gagal", kini, 11);
        java.io.File log = berkasUmurAudit3435(dir, "x.log", kini, 11);
        java.io.File kecuali = berkasUmurAudit3435(
                dir, "x.kecuali.tmp", kini, 11);
        java.io.File kecualiGagal = berkasUmurAudit3435(
                dir, "x.kecuali.tmp.gagal", kini, 11);
        java.util.Set<String> aktifSet = new java.util.HashSet<>();
        aktifSet.add(aktif.getAbsolutePath());
        Updater.sapuTmpUnduhBasiStatis(dir, "x", kecuali, kini, aktifSet);
        assertFalse(tua.exists());
        assertTrue(muda.exists());
        assertTrue(aktif.exists());
        assertTrue(aktifGagal.exists());
        assertFalse(yatimGagal.exists());
        assertTrue(log.exists());
        assertTrue(kecuali.exists());
        assertTrue(kecualiGagal.exists());
        Updater.deleteRecursive(dir);
    }

    @Test
    public void kunciUnduh_samaUntukPathSama() throws Exception {
        java.io.File a = new java.io.File("/tmp/vw-bin-test");
        try {
            assertTrue(Updater.kunciUnduh(a) == Updater.kunciUnduh(a));
        } finally {
            Updater.lepasKunciUnduh(a);
            Updater.lepasKunciUnduh(a);
        }
    }

    @Test
    public void kunciUnduh_lepasEntriSetelahPemakaiTerakhir() {
        java.io.File a = new java.io.File("/tmp/vw-bin-lepas");
        Object pertama = Updater.kunciUnduh(a);
        Object kedua = Updater.kunciUnduh(a);
        assertTrue(pertama == kedua);
        Updater.lepasKunciUnduh(a);

        assertTrue(pertama == Updater.kunciUnduh(a));
        Updater.lepasKunciUnduh(a);
        Updater.lepasKunciUnduh(a);

        Object baru = Updater.kunciUnduh(a);
        assertTrue(pertama != baru);
        Updater.lepasKunciUnduh(a);
    }

    @Test
    public void gantiAtomik_tolakPathNull() {
        try {
            ServerService.gantiAtomik(null, new java.io.File("/tmp/x"));
            org.junit.Assert.fail("wajib lempar bila tmp null");
        } catch (java.io.IOException diharapkan) {
        }
        try {
            ServerService.gantiAtomik(new java.io.File("/tmp/x"), null);
            org.junit.Assert.fail("wajib lempar bila out null");
        } catch (java.io.IOException diharapkan) {
        }
    }

    @Test
    public void fsyncBerkas_amanDanIsiUtuh() throws Exception {
        // Audit 1516: helper durabilitas web-vault — tak melempar
        // untuk null/berkas hilang, isi berkas asli tak berubah.
        Updater.fsyncBerkas(null);
        Updater.fsyncBerkas(new java.io.File("/jalan/tak/ada/vw-fsync"));
        java.io.File f = java.io.File.createTempFile("vwfsync", ".bin");
        try {
            java.nio.file.Files.write(f.toPath(),
                    "isi-utuh".getBytes("UTF-8"));
            Updater.fsyncBerkas(f);
            org.junit.Assert.assertEquals("isi-utuh", new String(
                    java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"));
        } finally {
            f.delete();
        }
    }

    @Test
    public void gantiAtomik_pulihkanLamaBilaGagal() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwatom").toFile();
        java.io.File out = new java.io.File(dir, "bin");
        java.io.File tmp = new java.io.File(dir, "bin.tmp");
        java.nio.file.Files.write(out.toPath(), "lama".getBytes("UTF-8"));
        java.nio.file.Files.write(tmp.toPath(), "baru".getBytes("UTF-8"));
        ServerService.gantiAtomik(tmp, out);
        assertEquals("baru", new String(java.nio.file.Files.readAllBytes(out.toPath()), "UTF-8"));
    }

    @Test
    public void gantiAtomik_pulihkanLamaBilaGagal_tmpTakAda() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("vwatom").toFile();
        java.io.File out = new java.io.File(dir, "bin");
        java.io.File tmp = new java.io.File(dir, "bin.tmp");
        java.nio.file.Files.write(out.toPath(), "lama".getBytes("UTF-8"));
        try {
            ServerService.gantiAtomik(tmp, out);
            fail("tmp tak ada harus melempar IOException");
        } catch (java.io.IOException diharapkan) {
        }
        assertEquals("lama", new String(java.nio.file.Files.readAllBytes(out.toPath()), "UTF-8"));
        assertFalse(new java.io.File(dir, "bin.bak").exists());
    }

    @Test
    public void normVersion_hapusHurufV() {
        assertEquals("1.37.1", Updater.normVersion("v1.37.1"));
        assertEquals("1.37.1", Updater.normVersion("1.37.1"));
        assertEquals("", Updater.normVersion("v"));
    }

    @Test
    public void normVersion_nullTetapNull() {
        assertNull(Updater.normVersion(null));
    }

    @Test
    public void normVersion_tolakTagAneh() {
        assertNull(Updater.normVersion("../../evil"));
        assertNull(Updater.normVersion("1.32/evil"));
        assertNull(Updater.normVersion("abc"));
        assertNull(Updater.normVersion("1.32 0"));
        assertEquals("1.37.3-beta", Updater.normVersion("v1.37.3-beta"));
    }

    @Test
    public void normVersion_kupasSpasiDanHurufV() {
        assertEquals("1.32.0", Updater.normVersion(" v1.32.0 "));
        assertEquals("1.32.0", Updater.normVersion("  1.32.0"));
        assertEquals("1.32.0", Updater.normVersion("V1.32.0"));
        assertEquals("1.32.0", Updater.normVersion("v1.32.0+build.5"));
    }

    @Test
    public void versiCocok_toleranSpasiDanHurufV() {
        assertTrue(Updater.versiCocok(" v1.32.0 ", "1.32.0"));
        assertTrue(Updater.versiCocok("v1.32.0", "1.32.0"));
        assertTrue(Updater.versiCocok("1.32.0+build.5", "v1.32.0"));
    }

    @Test
    public void extractTag_ambilTagNameDariJson() {
        String body = "{\"tag_name\":\"v1.37.1\",\"name\":\"1.37.1\"}";
        assertEquals("v1.37.1", Updater.extractTag(body));
    }

    @Test
    public void persenUnduhanAmbilAngkaPersen() {
        assertEquals(34, Updater.persenUnduhan("Unduh binary 12 MB/35 MB (34%)"));
        assertEquals(100, Updater.persenUnduhan("Unduh web-vault 35 MB/35 MB (100%)"));
        assertEquals(0, Updater.persenUnduhan("Unduh x (0%)"));
        assertEquals(-1, Updater.persenUnduhan("Unduh binary 12 MB..."));
        assertEquals(-1, Updater.persenUnduhan("Bekerja\u2026"));
        assertEquals(-1, Updater.persenUnduhan(""));
        assertEquals(-1, Updater.persenUnduhan(null));
        assertEquals(-1, Updater.persenUnduhan("Unduh x (120%)"));
    }

    @Test
    public void parseBinaryVersion_ambilXyzDariOutputVersion() {
        assertEquals("1.37.3", Updater.parseBinaryVersion("vaultwarden 1.37.3"));
        assertEquals("1.37.3", Updater.parseBinaryVersion("1.37.3"));
        assertEquals("1.37.3", Updater.parseBinaryVersion("vaultwarden 1.37.3 (abc123)"));
        assertNull(Updater.parseBinaryVersion("?"));
        assertNull(Updater.parseBinaryVersion(""));
        assertNull(Updater.parseBinaryVersion(null));
        // Audit 3524: sufiks prerelease kini ikut terbawa
        // (menggantikan keputusan Audit 801 membuangnya) agar
        // gerbang lantai tak meloloskan beta di lantai sebagai
        // final; banding numerik tetap mengabaikan sufiks.
        assertEquals("1.37.3-beta", Updater.parseBinaryVersion("vaultwarden 1.37.3-beta"));
        assertEquals("1.37.3-rc.1", Updater.parseBinaryVersion("1.37.3-rc.1 (abc123)"));
    }

    @Test
    public void parseBinaryVersion_memoKonsistenTanpaRegexUlang() {
        assertEquals("1.37.3", Updater.parseBinaryVersion("vaultwarden 1.37.3"));
        assertEquals("1.37.3", Updater.parseBinaryVersion("vaultwarden 1.37.3"));
        assertNull(Updater.parseBinaryVersion("tanpa-angka-di-sini"));
        assertNull(Updater.parseBinaryVersion("tanpa-angka-di-sini"));
        assertEquals("1.37.3", Updater.parseBinaryVersion("vaultwarden 1.37.3"));
    }

    @Test
    public void parseBinaryVersion_memoAmanAntarThread() throws Exception {

        final String a = "vaultwarden 1.2.3";
        final String b = "vaultwarden 4.5.6";
        final java.util.concurrent.atomic.AtomicBoolean gagal =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.CountDownLatch mulai =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService ex =
                java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.List<java.util.concurrent.Future<?>> tugas =
                new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final int awal = i;
            tugas.add(ex.submit(() -> {
                try {
                    mulai.await();
                    for (int n = 0; n < 5000 && !gagal.get(); n++) {
                        boolean pakaiA = (awal + n) % 2 == 0;
                        String harap = pakaiA ? "1.2.3" : "4.5.6";
                        if (!harap.equals(Updater.parseBinaryVersion(pakaiA ? a : b))) {
                            gagal.set(true);
                            return;
                        }
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    gagal.set(true);
                }
            }));
        }
        mulai.countDown();
        for (java.util.concurrent.Future<?> f : tugas) {
            f.get(15, java.util.concurrent.TimeUnit.SECONDS);
        }
        ex.shutdownNow();
        assertFalse(gagal.get());
    }

    @Test
    public void parseBinaryVersion_noiseLinkerBukanVersi() {
        assertNull(Updater.parseBinaryVersion(
                "WARNING: linker: vaultwarden-armeabi-v7a: unsupported flags DT_FLAGS_1=0x8000001"));
    }

    @Test
    public void saranKoneksi_timeoutMenyebutGithubDanHotspot() {
        Exception e = new java.net.SocketTimeoutException(
                "failed to connect to github.com/20.205.243.166 (port 443) after 20000ms");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("GitHub"));
        assertTrue(saran.contains("hotspot"));
    }

    @Test
    public void saranKoneksi_dnsGagalMenyebutDns() {
        Exception e = new java.net.UnknownHostException("Unable to resolve host");
        assertTrue(Updater.saranKoneksi(e).contains("DNS"));
    }

    @Test
    public void saranKoneksi_nullTetapAdaSaran() {
        assertTrue(Updater.saranKoneksi(null).contains("github.com"));
    }

    @Test
    public void saranKoneksi_diskPenuhMenyebutPenyimpanan() {
        // Audit 1646: ENOSPC harus menyarankan mengosongkan
        // penyimpanan, bukan cek internet.
        Exception e = new java.io.IOException(
                "write failed: ENOSPC (No space left on device)");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Penyimpanan"));
        assertTrue(saran.contains("penuh"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_pesanStorageKurangAplikasiDikenali() {
        // Audit 1656: pesan ruang habis buatan aplikasi sendiri
        // (cek-ruang backup/unduh/restore Telegram) harus
        // menghasilkan saran penyimpanan juga.
        Exception e = new java.io.IOException(
                "Storage kurang untuk backup (butuh 10 MB, sisa 1 MB)"
                        + " - kosongkan penyimpanan atau hapus backup"
                        + " lama lalu ulangi.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Penyimpanan"));
        assertTrue(saran.contains("penuh"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_konfigurasiBotBukanInternet() {
        // Audit 1664: galat konfigurasi bot obatnya pengaturan.
        Exception e = new java.io.IOException(
                "Bot token / chat ID belum diisi.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Pengaturan"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_prasyaratRestoreBukanStart() {
        // Audit 1665: inti pesan menyuruh Stop manual; saran
        // tidak boleh menyuruh tekan Start.
        Exception e = new java.io.IOException(
                "Server masih berjalan - restore dibatalkan agar"
                        + " database tidak korup. Stop manual lalu ulangi.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("pesan di atas"));
        assertFalse(saran.contains("Start"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_shaTidakCocokBukanInternet() {
        // Audit 1666: checksum gagal = penghentian keamanan.
        Exception e = new java.io.IOException(
                "Checksum SHA-256 tidak cocok; update dibatalkan.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("SHA-256"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_sisaPenyimpananWebVaultDikenali() {
        // Audit 1667: frasa "Sisa penyimpanan tinggal…" di
        // update web-vault juga saran penyimpanan.
        Exception e = new java.io.IOException(
                "Sisa penyimpanan tinggal 10 MB - butuh minimal"
                        + " 150 MB untuk update web-vault.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Penyimpanan"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_backupTerlaluBesarSisiBackupBukanRestore() {
        // Audit 1682: produsen backup (uploadTelegram) tidak
        // boleh tertangkap cabang prasyarat restore.
        Exception e = new java.io.IOException(
                "File backup terlalu besar untuk Telegram"
                        + " (>48 MB). Ambil manual via Settings.");
        String saran = Updater.saranKoneksi(e);
        assertFalse(saran.contains("ulangi restore"));
    }

    @Test
    public void saranKoneksi_sedangBerjalanPrasyaratJuga() {
        // Audit 1684: redaksi "sedang berjalan" ikut tertangkap.
        Exception e = new java.io.IOException(
                "Tugas backup/restore lain sedang berjalan,"
                        + " coba lagi sebentar.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("pesan di atas"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_belumAdaBackupBukanInternet() {
        // Audit 1685: obatnya backup pertama, bukan internet.
        Exception e = new java.io.IOException(
                "Belum ada backup terkirim dari app ini.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Jalankan backup dulu"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_passwordBackupSalahBukanInternet() {
        // Audit 1686: saran pendamping pesan terbungkus
        // decryptFile.
        Exception e = new java.io.IOException(
                "Password backup salah atau berkas backup rusak"
                        + " - periksa password backup di pengaturan,"
                        + " lalu ulangi restore.");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("password backup"));
        assertFalse(saran.contains("internet"));
    }

    @Test
    public void saranKoneksi_keadaanLokalBukanInternet() {
        // Audit 1687: contoh dua produsen berlawanan arah.
        String s1 = Updater.saranKoneksi(new java.io.IOException(
                "Database belum siap 30 dtk setelah Start"
                        + " - backup otomatis dilewati."));
        assertTrue(s1.contains("bukan di jaringan"));
        assertFalse(s1.contains("internet"));
        assertFalse(s1.contains("Start"));
        String s2 = Updater.saranKoneksi(new java.io.IOException(
                "Checkpoint WAL gagal - restore dibatalkan."));
        assertTrue(s2.contains("bukan di jaringan"));
    }

    @Test
    public void saranKoneksi_kodeTelegramBukanGitHub() {
        // Audit 1695a: kode HTTP Telegram divonis soal Telegram.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Backup gagal ke semua chat (2/2): Telegram"
                        + " HTTP 403: bot was blocked by the user"));
        assertTrue(s.contains("Telegram menolak"));
        assertFalse(s.contains("GitHub"));
        String s429 = Updater.saranKoneksi(new java.io.IOException(
                "Telegram HTTP 429: Too Many Requests"));
        assertTrue(s429.contains("Telegram membatasi"));
    }

    @Test
    public void saranKoneksi_angkaDinamisTakMenabrakKode() {
        // Audit 1695b: hitungan byte memuat "404" sebagai
        // substring - tak boleh divonis belum-terbit/rate-limit.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Unduhan terputus di 14040412 dari 20000000 byte"));
        assertFalse(s.contains("belum tersedia"));
        assertFalse(s.contains("GitHub membatasi"));
        // Kode GitHub asli tetap tertangkap sebagai frasa.
        String g = Updater.saranKoneksi(new java.io.IOException(
                "HTTP 403"));
        assertTrue(g.contains("GitHub membatasi"));
    }

    @Test
    public void saranKoneksi_belumTerbitTertangkap404() {
        // Audit 1696: frasa shaDariRilis sekelas belum tersedia.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari"
                        + " release (aset belum terbit di rilis)."
                        + " Update dibatalkan demi keamanan."));
        assertTrue(s.contains("belum tersedia di rilis"));
        assertFalse(s.contains("internet"));
    }

    @Test
    public void saranKoneksi_checksum401PermanenBukanRateLimit() {
        // Audit 3716: pesan produksi checksum 401 (frasa lama
        // memuat rate-limit) tak boleh divonis tunggu 15 menit.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari release"
                        + " karena gangguan jaringan/rate-limit (HTTP 401)"
                        + " - coba lagi nanti. Update dibatalkan demi"
                        + " keamanan."));
        assertTrue(s.contains("permanen"));
        assertFalse(s.contains("15 menit"));
        assertFalse(s.contains("membatasi sementara"));
        assertTrue(Updater.mengandungSaran(s));
        // Audit 3716: 403 tetap rate-limit sesaat.
        String g = Updater.saranKoneksi(new java.io.IOException(
                "karena gangguan jaringan/rate-limit (HTTP 403)"));
        assertTrue(g.contains("GitHub membatasi"));
    }

    @Test
    public void saranKoneksi_ruangTakTerukurBukanDiskPenuh() {
        // Audit 3719: gerbang ekstrak fail-closed saat ruang
        // tak terbaca; sarannya bukan hapus berkas.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Sisa penyimpanan tak bisa diukur untuk ekstrak"
                        + " web-vault - update dibatalkan, coba lagi"
                        + " nanti."));
        assertTrue(s.contains("tak terbaca"));
        assertTrue(Updater.mengandungSaran(s));
    }

    @Test
    public void mengandungSaran_mengenaliSemuaKeluargaSaran() {
        // Audit 1683: hasil render dikenali; pesan mentah tidak.
        String render = Updater.pesanGalatUnduh("Unduh binary",
                new java.io.IOException(
                        "Sisa penyimpanan tinggal 1 MB"));
        assertTrue(Updater.mengandungSaran(render));
        assertTrue(Updater.mengandungSaran(Updater.saranKoneksi(
                new java.io.IOException("Telegram HTTP 403: blocked"))));
        assertTrue(Updater.mengandungSaran(Updater.saranKoneksi(
                new java.io.IOException("HTTP 404"))));
        assertFalse(Updater.mengandungSaran(
                "Telegram HTTP 403: bot was blocked by the user"));
        assertFalse(Updater.mengandungSaran(null));
        assertFalse(Updater.mengandungSaran(""));
    }

    @Test
    public void bolehCobaLagiUnduh_gagalChecksumSesaatBolehLagi() {
        // Audit 2854: pesan produksi persis dari shaDariRilis.
        assertTrue(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari release"
                        + " karena gangguan jaringan/rate-limit - coba lagi"
                        + " nanti. Update dibatalkan demi keamanan.")));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari release"
                        + " (aset belum terbit di rilis)."
                        + " Update dibatalkan demi keamanan.")));
    }

    @Test
    public void bolehCobaLagiUnduh_galatPermanenAudit3525() {
        // Audit 3525: 401/403/429 tak di-retry; 5xx tetap boleh.
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 401).")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 403).")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 429).")));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Server returned HTTP response code: 429")));
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 503).")));
        assertTrue(Updater.gagalBatasUnzip(
                "Ukuran unzip melebihi batas 314572800 byte."));
        assertTrue(Updater.gagalBatasUnzip("Terlalu banyak entri zip (9999)."));
        assertFalse(Updater.gagalBatasUnzip("No space left on device"));
    }

    @Test
    public void checksumRateLimitTanpaCobaLagiAudit3604() {
        // Audit 3604: pesan produksi checksum 403/429 memuat
        // kode HTTP sehingga loop unduh gagal-cepat.
        assertTrue(Updater.checksumTanpaCobaLagi(401));
        assertTrue(Updater.checksumTanpaCobaLagi(403));
        assertTrue(Updater.checksumTanpaCobaLagi(429));
        assertFalse(Updater.checksumTanpaCobaLagi(503));
        assertFalse(Updater.checksumTanpaCobaLagi(404));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari release"
                        + " karena gangguan jaringan/rate-limit (HTTP 429)"
                        + " - coba lagi nanti. Update dibatalkan demi keamanan.")));
    }

    @Test
    public void bolehCobaLagiUnduh_angkaByteBukanKode404() {
        // Audit 1699: hitungan byte yang memuat "404" bukan
        // kode HTTP 404 - unduhan terputus tetap boleh lanjut.
        assertTrue(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Unduhan terputus di 1404000 dari 40412345 byte"
                        + " - dilanjutkan dari titik terakhir.")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("HTTP 404")));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Server returned HTTP response code: 404")));
    }

    @Test
    public void saranKoneksi_telegramTimeoutBukanGitHub() {
        // Audit 1702: galat jaringan mentah ke api.telegram.org
        // divonis soal Telegram, bukan GitHub.
        String s = Updater.saranKoneksi(new java.io.IOException(
                "Backup gagal ke semua chat (1/1): failed to connect"
                        + " to api.telegram.org/149.154.167.220:443"));
        assertTrue(s.contains("Telegram"));
        assertFalse(s.contains("GitHub"));
        assertFalse(s.contains("Start"));
    }

    @Test
    public void saranKoneksi_dnsTelegramBukanGitHub() {
        String s = Updater.saranKoneksi(new Exception(
                "Backup gagal ke semua chat (1/1): java.net.UnknownHostException: "
                + "Unable to resolve host \"api.telegram.org\": "
                + "No address associated with hostname"));
        assertTrue(s.contains("api.telegram.org"));
        assertFalse(s.contains("github.com"));
        assertFalse(s.contains("tekan Start"));
    }

    @Test
    public void saranKoneksi_batalStopTertekanTertangkapLokal() {
        String s = Updater.saranKoneksi(
                new Exception(Updater.pesanDibatalkan("binary")));
        assertTrue(s.contains("bukan di jaringan"));
    }

    @Test
    public void saranKoneksi_batalBerakhiranTitikTertangkapLokal() {
        // Audit 1704: produsen batal berakhiran titik divonis
        // lokal; pesan SHA Audit 1696 tetap ke cabang 404.
        String s1 = Updater.saranKoneksi(new java.io.IOException(
                "Unduhan binary melebihi batas ukuran 134217728"
                        + " byte - unduhan dibatalkan."));
        assertTrue(s1.contains("bukan di jaringan"));
        String s2 = Updater.saranKoneksi(new java.io.IOException(
                "Verifikasi SHA-256 tidak bisa diambil dari"
                        + " release (aset belum terbit di rilis)."
                        + " Update dibatalkan demi keamanan."));
        assertTrue(s2.contains("belum tersedia di rilis"));
    }

    @Test
    public void pesanGalatUnduh_memuatAksiDanSaran() {
        Exception e = new java.net.SocketTimeoutException("failed to connect");
        String pesan = Updater.pesanGalatUnduh("Unduh binary", e);
        assertTrue(pesan.contains("Unduh binary gagal"));
        assertTrue(pesan.contains("hotspot"));
    }

    @Test
    public void pesanGalatUnduh_webVaultMemuatAksiDanSaran() {
        Exception e = new java.net.SocketTimeoutException(
                "failed to connect to github.com/20.205.243.166 (port 443) after 20000ms");
        String pesan = Updater.pesanGalatUnduh("Unduh web-vault", e);
        assertTrue(pesan.contains("Unduh web-vault gagal"));
        assertTrue(pesan.contains("GitHub"));
    }

    @Test
    public void expectedHexEquals_cocokAbaikanCaseDanSpasi() {
        String hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertTrue(Updater.expectedHexEquals(hex, hex));
        assertTrue(Updater.expectedHexEquals(hex, hex.toUpperCase(java.util.Locale.US)));
        assertTrue(Updater.expectedHexEquals("  " + hex + "  ", hex));
    }

    @Test
    public void expectedHexEquals_bedaAtauNullTidakCocok() {
        String hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String beda = "ff23456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertTrue(!Updater.expectedHexEquals(hex, beda));
        assertTrue(!Updater.expectedHexEquals(hex, null));
        assertTrue(!Updater.expectedHexEquals(null, hex));
        assertTrue(!Updater.expectedHexEquals(null, null));
    }

    @Test
    public void saranKoneksi_dnsHijackKeIpLokalMenyebutPortal() {
        Exception e = new java.net.ConnectException(
                "failed to connect to github.com/192.168.100.1 (port 443) after 20000ms:"
                        + " isConnected failed: ECONNREFUSED (Connection refused)");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("IP lokal"));
        assertTrue(saran.contains("hotspot"));
    }

    @Test
    public void isDnsHijackKeIpLokal_mendeteksiIpPrivatSetelahSlash() {
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/192.168.100.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/10.0.0.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/20.205.243.166 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/127.0.0.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/100.64.0.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(null));
    }

    @Test
    public void isDnsHijackKeIpLokal_tolakFalsePositivePublik() {
        // Audit 3152: "/172.2" dan "/100." dulu terlalu
        // lebar - 172.2.x dan 100.200.x itu publik.
        // Batas rentang: 172.16-172.31 privat, 172.32
        // publik; CGNAT 100.64-100.127, sisanya publik.
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/172.2.3.4 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/172.200.1.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/172.32.1.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/172.31.255.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/172.20.1.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/100.200.1.2 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/100.63.1.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(!Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/100.128.1.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
        assertTrue(Updater.isDnsHijackKeIpLokal(
                "failed to connect to github.com/100.127.255.1 (port 443)".toLowerCase(
                        java.util.Locale.US)));
    }

    private static java.net.HttpURLConnection koneksiPalsu(final String contentRange)
            throws Exception {
        return new java.net.HttpURLConnection(
                new java.net.URL("https://contoh.invalid/f")) {
            @Override
            public void connect() {
            }

            @Override
            public void disconnect() {
            }

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public String getHeaderField(String name) {
                return "Content-Range".equalsIgnoreCase(name) ? contentRange : null;
            }
        };
    }

    @Test
    public void rangeCocok_hanyaTerimaAwalSesuaiParsial() throws Exception {
        assertTrue(Updater.rangeCocok(koneksiPalsu("bytes 1024-2047/4096"), 1024));
        assertFalse(Updater.rangeCocok(koneksiPalsu("bytes 0-1023/4096"), 1024));
        assertFalse(Updater.rangeCocok(koneksiPalsu(null), 1024));
        assertFalse(Updater.rangeCocok(koneksiPalsu("bytes */4096"), 1024));
        assertFalse(Updater.rangeCocok(koneksiPalsu("items 1024-2047/4096"), 1024));
        assertTrue(Updater.rangeCocok(koneksiPalsu(null), 0));
    }

    private static java.io.File berkasElf(byte em0, byte em1, int total) throws Exception {
        java.io.File f = java.io.File.createTempFile("elfuji", ".bin");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            byte[] h = new byte[total];
            h[0] = 0x7F;
            h[1] = 'E';
            h[2] = 'L';
            h[3] = 'F';
            h[4] = 1;
            h[5] = 1;

            if (total > 16) {
                h[16] = 3;
            }
            if (total > 17) {
                h[17] = 0;
            }
            if (total >= 20) {
                h[18] = em0;
                h[19] = em1;
            }
            o.write(h);
        }
        return f;
    }

    @Test
    public void binaryUtuh_pinMenentukan() throws Exception {
        // Audit 3451 (FLAG #17 - SAPU KONTRAK): pin
        // null/kosong dulu MENGUNCI true ("belum ada pin")
        // sehingga binary tanpa pin lolos hanya bermodal
        // ELF + smoke test --version. Kontrak baru: pin
        // kosong berarti BELUM TERVERIFIKASI -> false;
        // berkas tanpa pin wajib lewat binarySiapDipakai
        // (verifikasi ulang terhadap hash rilis), bukan
        // lewat predikat ini. Baris pin-cocok / pin-salah
        // / berkas-hilang tak berubah.
        java.io.File bin = java.io.File.createTempFile("binuji", ".bin");
        java.io.File lain = java.io.File.createTempFile("binuji2", ".bin");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(bin)) {
            o.write("isi-binary-uji".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(lain)) {
            o.write("isi-lain-sama-sekali".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try {
            assertTrue(Updater.binaryUtuh(bin, Updater.sha256Hex(bin)));
            assertFalse(Updater.binaryUtuh(bin, ""));
            assertFalse(Updater.binaryUtuh(bin, null));
            assertFalse(Updater.binaryUtuh(bin, Updater.sha256Hex(lain)));
            assertFalse(Updater.binaryUtuh(new java.io.File("/tidak/ada/bin"), ""));
            assertFalse(Updater.binaryUtuh(null, ""));
        } finally {
            bin.delete();
            lain.delete();
        }
    }

    @Test
    public void shimPerluCekBerkala_semingguSekali() {
        // Audit 3718: pin permanen dicek ulang berkala.
        long kini = 100L * 24L * 3600L * 1000L;
        assertTrue(Updater.shimPerluCekBerkala(0, kini));
        assertTrue(Updater.shimPerluCekBerkala(-1, kini));
        assertFalse(Updater.shimPerluCekBerkala(kini, kini));
        assertFalse(Updater.shimPerluCekBerkala(
                kini - Updater.JEDA_CEK_SHIM_MS + 1, kini));
        assertTrue(Updater.shimPerluCekBerkala(
                kini - Updater.JEDA_CEK_SHIM_MS, kini));
        assertFalse(Updater.shimPerluCekBerkala(kini + 1000, kini));
    }

    @Test
    public void shimUtuh_hashTersimpanMenentukan() throws Exception {
        java.io.File shim = berkasElf((byte) 40, (byte) 0, 2048);
        java.io.File lain = berkasElf((byte) 40, (byte) 0, 4096);
        java.io.File pendek = berkasElf((byte) 40, (byte) 0, 20);
        try {
            String sha = Updater.sha256Hex(shim);
            assertTrue(Updater.shimUtuh(shim, sha));
            assertTrue(Updater.shimUtuh(shim, ""));
            assertTrue(Updater.shimUtuh(shim, null));
            assertFalse(Updater.shimUtuh(shim, Updater.sha256Hex(lain)));
            assertFalse(Updater.shimUtuh(pendek, Updater.sha256Hex(pendek)));
            assertFalse(Updater.shimUtuh(null, sha));
            // Audit 3651: gerbang eksekusi menolak pin
            // kosong walau shimUtuh meloloskannya.
            assertTrue(Updater.shimBolehEksekusi(shim, sha));
            assertFalse(Updater.shimBolehEksekusi(shim, ""));
            assertFalse(Updater.shimBolehEksekusi(shim, null));
            assertFalse(Updater.shimBolehEksekusi(shim,
                    Updater.sha256Hex(lain)));
            assertFalse(Updater.shimBolehEksekusi(null, sha));
        } finally {
            shim.delete();
            lain.delete();
            pendek.delete();
        }
    }

    @Test
    public void isElf_hanyaArm32Bit() throws Exception {
        java.io.File arm = berkasElf((byte) 40, (byte) 0, 20);
        java.io.File x86 = berkasElf((byte) 62, (byte) 0, 20);
        java.io.File pendek = berkasElf((byte) 40, (byte) 0, 10);
        java.io.File acak = java.io.File.createTempFile("bukanelf", ".bin");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(acak)) {
            o.write("MZpaijo".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
        try {
            assertTrue(Updater.isElf(arm));
            assertFalse(Updater.isElf(x86));
            assertFalse(Updater.isElf(pendek));
            assertFalse(Updater.isElf(acak));
            assertFalse(Updater.isElf(new java.io.File("/tidak/ada/elf.bin")));
        } finally {
            arm.delete();
            x86.delete();
            pendek.delete();
            acak.delete();
        }
    }

    @Test
    public void gagalBaruSaja_batasiHantamanApi() {
        assertFalse(Updater.gagalBaruSaja(1000, 0, 60_000));
        assertTrue(Updater.gagalBaruSaja(1000, 1000, 60_000));
        assertTrue(Updater.gagalBaruSaja(1000 + 59_999, 1000, 60_000));
        assertFalse(Updater.gagalBaruSaja(1000 + 60_000, 1000, 60_000));
        assertFalse(Updater.gagalBaruSaja(500, 1000, 60_000));
    }

    @Test
    public void perluResetResume_416Atau200DenganParsialMintaUlangDariNol() {
        assertTrue(Updater.perluResetResume(416, 1024));
        assertTrue(Updater.perluResetResume(200, 1024));
        assertTrue(!Updater.perluResetResume(206, 1024));
        assertTrue(!Updater.perluResetResume(200, 0));
        assertTrue(!Updater.perluResetResume(416, 0));
        assertTrue(!Updater.perluResetResume(500, 1024));
    }

    @Test
    public void pesanGalatUnduh_zipKorupMenyebutFileDihapusDanAmanDiulang() {
        Exception e = new java.util.zip.ZipException("invalid stored block lengths");
        String pesan = Updater.pesanGalatUnduh("Unduh web-vault", e);
        assertTrue(pesan.contains("zip korup"));
        assertTrue(pesan.contains("aman diulang"));
    }

    @Test
    public void assetUrl_memakaiSlashAntaraVersiDanNama() {
        String bin = Updater.binaryAssetUrl("1.37.3", "armeabi-v7a");
        assertEquals("https://github.com/tasirin1/tasirin-vaultwarden-host"
                + "/releases/download/v1.37.3/vaultwarden-armeabi-v7a", bin);
        String shim = Updater.shimAssetUrl("1.37.3");
        assertEquals("https://github.com/tasirin1/tasirin-vaultwarden-host"
                + "/releases/download/v1.37.3/" + KernelCompat.SHIM_ASSET, shim);
    }

    @Test
    public void assetUrl_awalanVTakGanda() {
        String bin = Updater.binaryAssetUrl("v1.37.3", "armeabi-v7a");
        assertTrue(bin.endsWith("/v1.37.3/vaultwarden-armeabi-v7a"));
        assertTrue(!bin.contains("vv"));
        String shim = Updater.shimAssetUrl("V1.37.3");
        assertTrue(!shim.contains("vv") && !shim.contains("vV"));
        assertTrue(Updater.binaryAssetUrl("   ", "armeabi-v7a").contains("/latest/download/"));
        assertTrue(Updater.shimAssetUrl(" v ").contains("/latest/download/"));
    }

    @Test
    public void assetUrl_tanpaVersiPakaiLatestDownload() {
        assertTrue(Updater.binaryAssetUrl(null, "armeabi-v7a").contains("/latest/download/"));
        assertTrue(Updater.shimAssetUrl("").contains("/latest/download/"));
        // Audit 3612: shim otomatis dari target soak.
        assertEquals("1.37.0", Updater.shimVersiUnduh(true, "1.37.0", "1.38.0"));
        assertEquals("1.38.0", Updater.shimVersiUnduh(false, "1.37.0", "1.38.0"));
        assertEquals(null, Updater.shimVersiUnduh(true, null, null));
        // Audit 3650: verifikasi shim otomatis beracuan
        // target soak; tanpa target ditunda (null), bukan
        // latest belum-soak. Manual tetap latest.
        assertEquals("1.37.0", Updater.shimVersiVerifikasi(
                true, "1.37.0", "1.38.0"));
        assertEquals(null, Updater.shimVersiVerifikasi(
                true, null, "1.38.0"));
        assertEquals(null, Updater.shimVersiVerifikasi(
                true, "  ", "1.38.0"));
        assertEquals("1.38.0", Updater.shimVersiVerifikasi(
                false, "1.37.0", "1.38.0"));
    }

    @Test
    public void saranKoneksi_belumTersediaMenyebutRilis() {
        Exception e = new java.io.IOException(
                "Shim getrandom belum tersedia di rilis v1.37.3 (build CI ~6 jam). Coba lagi nanti.");
        assertTrue(Updater.saranKoneksi(e).contains("belum tersedia"));
    }

    @Test
    public void extractTag_abaikanLiteralDiDalamBody() {
        String body = "{\"body\":\"tolong abaikan \\\"tag_name\\\":\\\"v0.0.0\\\" sampah\","
                + "\"tag_name\":\"v1.37.1\"}";
        assertEquals("v1.37.1", Updater.extractTag(body));
    }

    @Test
    public void reportDownload_jepitPersenNolSampaiSeratus() {
        // Audit 990: templat diteruskan pemanggil; uji memakai
        // templat Indonesia yang sama dengan resource values-in.
        String tmplTotal = "Unduh %1$s %2$s/%3$s (%4$d%%)";
        String tmplTanpa = "Unduh %1$s %2$s...";
        Updater.reportDownload("binary", 104, 100, tmplTotal, tmplTanpa);
        assertEquals(100, Updater.persenUnduhan(Updater.downloadStatus()));
        Updater.reportDownload("binary", -5, 100, tmplTotal, tmplTanpa);
        assertEquals(0, Updater.persenUnduhan(Updater.downloadStatus()));
        Updater.reportDownload("binary", 34, 100, tmplTotal, tmplTanpa);
        assertEquals(34, Updater.persenUnduhan(Updater.downloadStatus()));
        assertTrue(Updater.downloadStatus().startsWith("Unduh binary "));
        assertTrue(Updater.downloadStatus().endsWith("(34%)"));
    }

    @Test
    public void extractTag_tanpaTagNameMengembalikanNull() {
        assertNull(Updater.extractTag("{\"name\":\"x\"}"));
        assertNull(Updater.extractTag(""));
        assertNull(Updater.extractTag(null));
    }

    @Test
    public void pindaiTag_satuPintuUntukRilisTunggalDanDaftar() {

        String body = "{\"tag_name\": 123, \"r\": {\"tag_name\": \"v1.2.3\"}}";
        assertEquals("v1.2.3", Updater.extractTag(body));
        assertEquals(1, Updater.parseDaftarTag(body, 5).size());
        assertEquals("v1.2.3", Updater.parseDaftarTag(body, 5).get(0));
    }

    @Test
    public void shimValid_terimaShimRilis2712Byte() throws Exception {

        assertTrue(KernelCompat.SHIM_MIN_BYTES <= 2712);
        java.io.File elf = buatBerkasElf(2712);
        try {
            assertTrue(Updater.shimValid(elf));
        } finally {
            elf.delete();
        }
    }

    @Test
    public void shimValid_tolakBukanElfDanTerlaluKecil() throws Exception {
        java.io.File bukanElf = buatBerkasBukanElf(2712);
        try {
            assertFalse(Updater.shimValid(bukanElf));
        } finally {
            bukanElf.delete();
        }
        java.io.File kecil = buatBerkasElf(512);
        try {
            assertFalse(Updater.shimValid(kecil));
        } finally {
            kecil.delete();
        }
    }

    @Test
    public void amanEntriZip_tolakTraversalTanpaCanonical() {
        assertTrue(Updater.amanEntriZip("index.html"));
        assertTrue(Updater.amanEntriZip("js/app.js"));
        assertFalse(Updater.amanEntriZip("../evil.sh"));
        assertFalse(Updater.amanEntriZip("js/../../evil.sh"));
        assertFalse(Updater.amanEntriZip("/etc/passwd"));
        assertFalse(Updater.amanEntriZip("C:evil"));
        assertFalse(Updater.amanEntriZip(""));
        assertFalse(Updater.amanEntriZip(null));

        assertFalse(Updater.amanEntriZip("."));
        assertFalse(Updater.amanEntriZip("./file.txt"));
        assertFalse(Updater.amanEntriZip("dir/./file.txt"));
        assertFalse(Updater.amanEntriZip("js/app\u0000.js"));
        assertFalse(Updater.amanEntriZip("js/app\u001F.js"));
    }

    @Test
    public void bolehCobaLagiUnduh_batasWaktuBolehLanjut() {
        // Audit 2985: batas waktu boleh coba lagi (parsial
        // disimpan untuk dilanjutkan); batas ukuran tidak.
        assertTrue(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Unduhan binary melebihi batas waktu 20 menit"
                        + " - dihentikan.")));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                "Unduhan binary melebihi batas ukuran 134217728"
                        + " byte - unduhan dibatalkan.")));
    }

    @Test
    public void bolehCobaLagiUnduh_parsialDiulangDariNol() {
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("File parsial rusak (kurang 10 byte) - unduh ulang dari nol.")));
    }

    @Test
    public void bolehCobaLagiUnduh_hanyaGalatJaringan() {
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("failed to connect to github.com")));
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.net.SocketTimeoutException("timed out")));
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 500).")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 404).")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Build Android v1.2 belum tersedia.")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException((String) null)));
    }

    @Test
    public void panjangKonten_bacaHeaderLong() throws Exception {
        java.net.HttpURLConnection c = new java.net.HttpURLConnection(
                new java.net.URL("http://127.0.0.1/")) {
            @Override public void connect() { }
            @Override public void disconnect() { }
            @Override public boolean usingProxy() { return false; }
            @Override public String getHeaderField(String n) {
                return "Content-Length".equalsIgnoreCase(n) ? "3221225472" : null;
            }
        };
        assertEquals(3221225472L, Updater.panjangKonten(c));
    }

    @Test
    public void panjangKonten_tanpaHeaderPakaiInt() throws Exception {
        java.net.HttpURLConnection c = new java.net.HttpURLConnection(
                new java.net.URL("http://127.0.0.1/")) {
            @Override public void connect() { }
            @Override public void disconnect() { }
            @Override public boolean usingProxy() { return false; }
        };
        assertEquals(-1, c.getContentLength());
        assertEquals(-1L, Updater.panjangKonten(c));
    }

    private static java.io.File buatBerkasElf(int ukuran) throws Exception {
        java.io.File f = java.io.File.createTempFile("shim", ".so");
        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
        try {

            byte[] kepala = new byte[ukuran];
            kepala[0] = 0x7F;
            kepala[1] = (byte) 'E';
            kepala[2] = (byte) 'L';
            kepala[3] = (byte) 'F';
            if (ukuran > 5) {
                kepala[5] = 1;
            }
            if (ukuran > 16) {
                kepala[16] = 3;
            }
            if (ukuran > 18) {
                kepala[18] = 40;
            }
            o.write(kepala);
        } finally {
            o.close();
        }
        return f;
    }

    private static java.io.File buatBerkasBukanElf(int ukuran) throws Exception {
        java.io.File f = java.io.File.createTempFile("shim", ".so");
        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
        try {
            o.write("<html>bukan elf</html>".getBytes("UTF-8"));
            for (int i = 24; i < ukuran; i++) {
                o.write(0);
            }
        } finally {
            o.close();
        }
        return f;
    }

    @Test
    public void bandingVersi_terurutNumerik() {
        assertTrue(Updater.bandingVersi("1.37.3", "1.37.3") == 0);
        assertTrue(Updater.bandingVersi("1.37", "1.37.0") == 0);
        assertTrue(Updater.bandingVersi("1.9", "1.10") < 0);
        assertTrue(Updater.bandingVersi("1.38", "1.37.9") > 0);
        assertTrue(Updater.bandingVersi("v1.37.1", "1.37.1") == 0);
        assertTrue(Updater.bandingVersi("2.0", "1.99.99") > 0);
    }

    @Test
    public void angkaAwalan_tahanSufiks() {
        assertEquals(37, Updater.angkaAwalan("37"));
        assertEquals(37, Updater.angkaAwalan("37-beta"));
        assertEquals(3, Updater.angkaAwalan(" 3a "));
        assertEquals(-1, Updater.angkaAwalan("beta"));
        assertEquals(-1, Updater.angkaAwalan(""));
        assertEquals(-1, Updater.angkaAwalan(null));
    }

    @Test
    public void versiCocok_toleranFormat() {
        assertTrue(Updater.versiCocok("1.37.3", "1.37.3"));
        assertTrue(Updater.versiCocok("v1.37.3", "1.37.3"));
        // Audit 3645: prerelease tak cocok dengan final.
        assertFalse(Updater.versiCocok("1.37.3-beta", "1.37.3"));
        assertTrue(Updater.versiCocok("1.37.3-beta", "1.37.3-beta"));
        assertTrue(Updater.versiCocok("1.37", "1.37.0"));
        assertFalse(Updater.versiCocok("1.37.3", "1.37.4"));
        assertFalse(Updater.versiCocok(null, "1.37.3"));
        assertFalse(Updater.versiCocok("1.37.3", null));
        assertFalse(Updater.versiCocok("", "1.37.3"));
    }

    @Test
    public void wvBedaVersiServer_hanyaDariPenanda() {

        assertTrue(Updater.wvBedaVersiServer("1.32.0", "1.33.0"));
        assertFalse(Updater.wvBedaVersiServer("1.32.0", "v1.32.0"));
        assertFalse(Updater.wvBedaVersiServer("1.32", "1.32.0"));

        assertFalse(Updater.wvBedaVersiServer(null, "1.32.0"));
        assertFalse(Updater.wvBedaVersiServer("", "1.32.0"));
        assertFalse(Updater.wvBedaVersiServer("   ", "1.32.0"));

        assertFalse(Updater.wvBedaVersiServer("1.32.0", null));
        assertFalse(Updater.wvBedaVersiServer("1.32.0", ""));
    }

    @Test
    public void bandingVersi_sufiksDiabaikan() {
        assertTrue(Updater.bandingVersi("1.37.3-beta", "1.37.3") == 0);
        assertTrue(Updater.bandingVersi("1.37.3", "1.37.3-beta") == 0);
        // Audit 3524: sufiks prerelease bertitik tak boleh
        // terhitung segmen versi (rc.1 bukan segmen keempat).
        assertTrue(Updater.bandingVersi("v1.33.0-rc.1", "1.33.0") == 0);
        assertTrue(Updater.bandingVersi("1.37.3-rc.2.1", "1.37.3") == 0);
        assertTrue(Updater.bandingVersi("1.33.1-beta", "1.33.0") > 0);
    }

    @Test
    public void versiSamaPersis_ketatSufiks() {
        // Audit 794: keputusan pin memakai kesetaraan ketat — prerelease
        // TIDAK sama dengan stabilnya, dua arah.
        assertTrue(Updater.versiSamaPersis("1.37.3", "1.37.3"));
        assertTrue(Updater.versiSamaPersis("v1.37.3", "1.37.3"));
        assertTrue(Updater.versiSamaPersis("1.37.3-beta", "1.37.3-beta"));
        assertTrue(Updater.versiSamaPersis("1.37.3-beta", "1.37.3-BETA"));
        assertFalse(Updater.versiSamaPersis("1.37.3-beta", "1.37.3"));
        assertFalse(Updater.versiSamaPersis("1.37.3", "1.37.3-beta"));
        assertFalse(Updater.versiSamaPersis("1.37.3-rc", "1.37.3-beta"));
        assertFalse(Updater.versiSamaPersis("1.37.4", "1.37.3"));
        assertFalse(Updater.versiSamaPersis(null, "1.37.3"));
        assertFalse(Updater.versiSamaPersis("1.37.3", null));
        assertFalse(Updater.versiSamaPersis("", "1.37.3"));
        // Audit 800: metadata build diabaikan semver — bukan pembeda.
        assertTrue(Updater.versiSamaPersis("1.37.3+build5", "1.37.3"));
        assertTrue(Updater.versiSamaPersis("1.37.3", "1.37.3+build5"));
        assertTrue(Updater.versiSamaPersis("1.37.3-beta+build5", "1.37.3-beta"));
        assertFalse(Updater.versiSamaPersis("1.37.3-beta", "1.37.3+build5"));
    }

    @Test
    public void versiMelebihiAtauPersis_ambangSamaKiniKetat() {
        assertTrue(Updater.versiMelebihiAtauPersis("1.37.4", "1.37.3"));
        assertTrue(Updater.versiMelebihiAtauPersis("1.37.4", "1.37.3-beta"));
        assertTrue(Updater.versiMelebihiAtauPersis("1.37.3", "1.37.3"));
        // Sama angka tetapi beda sufiks TIDAK lagi dianggap memenuhi.
        assertFalse(Updater.versiMelebihiAtauPersis("1.37.3", "1.37.3-beta"));
        assertFalse(Updater.versiMelebihiAtauPersis("1.37.3-beta", "1.37.3"));
        assertFalse(Updater.versiMelebihiAtauPersis("1.37.2", "1.37.3"));
        assertFalse(Updater.versiMelebihiAtauPersis(null, "1.37.3"));
        // Audit 800: metadata build tidak mengubah penilaian ambang.
        assertTrue(Updater.versiMelebihiAtauPersis("1.37.3", "1.37.3+build5"));
        assertTrue(Updater.versiMelebihiAtauPersis("1.37.3+build5", "1.37.3"));
    }

    @Test
    public void ruangKosongCukupBatasBinaryAudit3412() {
        // Audit 3412: perilaku Audit 3377 — 0 byte terukur ditolak,
        // -1 (gagal ukur, StatFs gagal) lolos ke log Audit 2855.
        long batas = 50L * 1024 * 1024;
        assertFalse(Updater.ruangKosongCukup(0, batas));
        assertFalse(Updater.ruangKosongCukup(batas - 1, batas));
        assertTrue(Updater.ruangKosongCukup(batas, batas));
        assertTrue(Updater.ruangKosongCukup(batas + 1, batas));
        assertTrue(Updater.ruangKosongCukup(-1, batas));
        assertTrue(Updater.ruangKosongCukup(Long.MAX_VALUE, batas));
    }

    @Test
    public void ruangKosongCukupBatasWebVaultAudit3412() {
        // Audit 3412: kembaran web-vault (150 MB) memakai predikat
        // yang sama — batasnya saja yang berbeda.
        long batas = 150L * 1024 * 1024;
        assertFalse(Updater.ruangKosongCukup(0, batas));
        assertFalse(Updater.ruangKosongCukup(batas - 1, batas));
        assertTrue(Updater.ruangKosongCukup(batas, batas));
        assertTrue(Updater.ruangKosongCukup(batas + 1, batas));
        assertTrue(Updater.ruangKosongCukup(-1, batas));
        assertTrue(Updater.ruangKosongCukup(Long.MAX_VALUE, batas));
    }

    @Test
    public void targetPasangOtomatisAudit3529() {
        // Audit 3529: target soak dipakai apa adanya.
        org.junit.Assert.assertEquals("1.37.5",
                Updater.targetPasangOtomatis(" 1.37.5 "));
        assertNull(Updater.targetPasangOtomatis(""));
        assertNull(Updater.targetPasangOtomatis(null));
    }

    @Test
    public void bolehLanjutUnduhOtomatisAudit3528() {
        // Audit 3528: penjaga terpasang + metered = berhenti;
        // tanpa penjaga (unduh manual) selalu boleh.
        assertFalse(Updater.bolehLanjutUnduhOtomatis(true, false));
        assertTrue(Updater.bolehLanjutUnduhOtomatis(true, true));
        assertTrue(Updater.bolehLanjutUnduhOtomatis(false, false));
    }

    @Test
    public void reservasiRuangUnduhAudit3642() throws Exception {
        // Audit 3642: sisa reservasi menyusut seiring tmp
        // pemiliknya tumbuh; menyusutnya berkas (reset
        // resume) tak menaikkan sisa di atas awal.
        assertEquals(100L, Updater.sisaReservasiUnduh(100, 0, 0));
        assertEquals(10L, Updater.sisaReservasiUnduh(100, 0, 90));
        assertEquals(0L, Updater.sisaReservasiUnduh(100, 0, 150));
        assertEquals(40L, Updater.sisaReservasiUnduh(40, 60, 10));
        // Audit 3642: kebutuhan sendiri + reservasi lain
        // wajib muat bersama.
        assertFalse(Updater.ruangUnduhCukupDenganReservasi(
                160, 150, 100));
        assertTrue(Updater.ruangUnduhCukupDenganReservasi(
                160, 150, 10));
        assertTrue(Updater.ruangUnduhCukupDenganReservasi(
                -1, 150, 100));
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("reservasi").toFile();
        java.io.File tmpA = new java.io.File(dir, "a.tmp");
        java.io.File tmpB = new java.io.File(dir, "b.tmp");
        try {
            // Audit 3642: unduhan pertama lolos dan
            // mereservasi; kedua yang bersama melebihi
            // ruang bebas ditolak di gerbang.
            assertTrue(Updater.cobaReservasiRuangUnduh(
                    tmpA, 160, 100));
            assertFalse(Updater.cobaReservasiRuangUnduh(
                    tmpB, 160, 150));
            // Audit 3642: sesudah tmp pertama tumbuh 90
            // byte, sisanya 10 dan unduhan kedua muat.
            java.nio.file.Files.write(tmpA.toPath(),
                    new byte[90]);
            assertTrue(Updater.cobaReservasiRuangUnduh(
                    tmpB, 160, 150));
        } finally {
            Updater.lepasReservasiRuangUnduh(tmpA);
            Updater.lepasReservasiRuangUnduh(tmpB);
            Updater.deleteRecursive(dir);
        }
    }

    @Test
    public void ruangUnduhCukupAudit3523() {
        // Audit 3523: kebutuhan nyata aset wajib muat sisa
        // ruang; tak terukur/tak diketahui lolos gerbang awal.
        assertFalse(Updater.ruangUnduhCukup(60L * 1024 * 1024, 100L * 1024 * 1024));
        assertTrue(Updater.ruangUnduhCukup(100L * 1024 * 1024, 100L * 1024 * 1024));
        assertTrue(Updater.ruangUnduhCukup(-1, 100L * 1024 * 1024));
        assertTrue(Updater.ruangUnduhCukup(0, -1));
        assertEquals(40L, Updater.kebutuhanUnduh(206, 40L, 60L));
        assertEquals(40L, Updater.kebutuhanUnduh(200, 100L, 60L));
        assertEquals(-1L, Updater.kebutuhanUnduh(200, -1L, 0L));
        // Audit 3571: ukuran tak diketahui dinilai terhadap
        // Audit 3571: sisa batas maksimum label.
        assertEquals(128L * 1024 * 1024,
                Updater.kebutuhanUnduh(200, -1L, 0L,
                        Updater.BATAS_UNDUH_BINARY));
        assertEquals(128L * 1024 * 1024 - 60L,
                Updater.kebutuhanUnduh(206, -1L, 60L,
                        Updater.BATAS_UNDUH_BINARY));
        assertEquals(40L, Updater.kebutuhanUnduh(200, 100L, 60L,
                Updater.BATAS_UNDUH_BINARY));
        assertEquals(-1L, Updater.kebutuhanUnduh(200, -1L, 0L, 0L));
        // Audit 3697: CL diketahui lebih kecil dari resume
        // pada 200 = kebutuhan 0 (tmp dipotong), bukan
        // tak-diketahui yang dinilai sisa batas maksimum.
        assertEquals(0L, Updater.kebutuhanUnduh(200, 10L, 60L));
        assertEquals(0L, Updater.kebutuhanUnduh(200, 10L, 60L,
                Updater.BATAS_UNDUH_BINARY));
        assertEquals(0L, Updater.kebutuhanUnduh(200, 0L, 60L,
                Updater.BATAS_UNDUH_BINARY));
        assertFalse(Updater.ruangUnduhCukup(60L * 1024 * 1024,
                Updater.kebutuhanUnduh(200, -1L, 0L,
                        Updater.BATAS_UNDUH_BINARY)));
        // Audit 3571: total ekstrak tak diketahui = batas
        // Audit 3571: unzip maksimum.
        assertEquals(Util.BATAS_UNZIP_WEBVAULT,
                Updater.kebutuhanEkstrakWv(-1L, 5L));
        // Audit 3719: overhead blok/inode per entri.
        assertEquals(350L + 2L * 4096L,
                Updater.kebutuhanEkstrakWv(350L, 2L));
        assertEquals(350L, Updater.kebutuhanEkstrakWv(350L, 0L));
        // Audit 3719: aliran melebihi deklarasi ditolak.
        assertFalse(Updater.ekstrakMelebihiDeklarasi(350L, 350L));
        assertFalse(Updater.ekstrakMelebihiDeklarasi(
                350L + 64L * 1024L, 350L));
        assertTrue(Updater.ekstrakMelebihiDeklarasi(
                350L + 64L * 1024L + 1L, 350L));
        assertFalse(Updater.ekstrakMelebihiDeklarasi(
                999999999L, -1L));
        // Audit 3523: header Content-Length mentah diurai
        // aman API 21; rusak/absen = -1.
        assertEquals(104857600L,
                Updater.uraiContentLength("104857600"));
        assertEquals(42L, Updater.uraiContentLength(" 42 "));
        assertEquals(0L, Updater.uraiContentLength("0"));
        assertEquals(-1L, Updater.uraiContentLength(null));
        assertEquals(-1L, Updater.uraiContentLength(""));
        assertEquals(-1L, Updater.uraiContentLength("abc"));
        assertEquals(-1L, Updater.uraiContentLength("-5"));
        assertEquals(-1L, Updater.uraiContentLength("12.5"));
    }

    @Test
    public void catatRuangTakTerukurAudit3453() {
        // Audit 3453 (Audit 3469): log Audit 3425 di
        // kedua gerbang web-vault (dan cermin Audit 2855
        // di gerbang binary) dulu tak terkunci tes sama
        // sekali - yang teruji hanya predikat
        // ruangKosongCukup (Audit 3412), yang memang
        // sengaja meloloskan -1. Seam ini mengunci
        // EMISI lognya: free < 0 -> catat + true
        // (logVersion naik, cermin catatLogNaikkanVersi);
        // free >= 0 -> diam + false (logVersion tetap).
        // Teks lognya satu konstanta untuk ketiga
        // gerbang, jadi penghapusan / perubahan teks di
        // satu gerbang ketahuan di sini. Predikat
        // ruangKosongCukup TETAP seperti Audit 3412.
        assertEquals("[app] Cek ruang storage dilewati:"
                        + " sisa ruang tak bisa diukur (StatFs gagal).",
                Updater.PESAN_RUANG_TAK_TERUKUR);
        long sebelum = ServerService.logVersion();
        assertTrue(Updater.catatRuangTakTerukur(-1));
        assertTrue(Updater.catatRuangTakTerukur(Long.MIN_VALUE));
        assertTrue(ServerService.logVersion() > sebelum);
        long tengah = ServerService.logVersion();
        assertFalse(Updater.catatRuangTakTerukur(0));
        assertFalse(Updater.catatRuangTakTerukur(150L * 1024 * 1024));
        assertFalse(Updater.catatRuangTakTerukur(Long.MAX_VALUE));
        assertEquals(tengah, ServerService.logVersion());
    }

    @Test
    public void wvBolehAnggapTerbaruFlagTakTerbacaAudit3413() {
        // Audit 3413: perilaku Audit 3376 — installed == latest TAPI
        // versi di disk tak terbaca -> penanda tak boleh dipercaya,
        // kedua gerbang "sudah terbaru" dilewati (update tetap dicek).
        assertTrue(Updater.wvBolehAnggapTerbaru(true, "1.37.3", "1.37.3", false));
        assertFalse(Updater.wvBolehAnggapTerbaru(true, "1.37.3", "1.37.3", true));
        assertFalse(Updater.wvBolehAnggapTerbaru(true, "1.37.4", "1.37.3", true));
    }

    @Test
    public void wvBolehAnggapTerbaruSyaratDasarAudit3413() {
        // Audit 3413: syarat dasar gerbang yang diekstrak — tanpa
        // folder / tanpa latest / tanpa penanda, jawaban selalu
        // "tidak boleh anggap terbaru" walau flag tak-terbaca false.
        assertFalse(Updater.wvBolehAnggapTerbaru(false, "1.37.3", "1.37.3", false));
        assertFalse(Updater.wvBolehAnggapTerbaru(true, "1.37.3", null, false));
        assertFalse(Updater.wvBolehAnggapTerbaru(true, "", "1.37.3", false));
        // Audit 3628: installed kosong + payload ada = versi
        // disk tak terbaca; SHA zip lama tak boleh memvonis
        // terbaru melewati sidik payload yang berubah.
        assertFalse(Updater.wvBolehAnggapTerbaru(true, "", "1.37.3", true));
        assertFalse(Updater.wvBolehAnggapTerbaru(true, null, "1.37.3", false));
        // Audit 3413: perbandingan versi BUKAN tugas predikat ini
        // Audit 3413: (tugas versiSamaPersis / versiMelebihiAtauPersis
        // Audit 3413: di gerbang): installed lebih lama tetap lolos
        // Audit 3413: cek kepercayaan.
        assertTrue(Updater.wvBolehAnggapTerbaru(true, "1.37.2", "1.37.3", false));
    }

    @Test
    public void bandingVersi_titikEkorDanTengah() {

        assertTrue(Updater.bandingVersi("1.37.", "1.37") == 0);
        assertTrue(Updater.bandingVersi("1.37.", "1.37.0") == 0);
        assertTrue(Updater.bandingVersi("1..2", "1.37.1") < 0);
        assertTrue(Updater.bandingVersi("...", "1.37.1") < 0);
        assertTrue(Updater.bandingVersi(".1", "1.37.1") < 0);
        assertTrue(Updater.bandingVersi("1.37.0.", "1.37") == 0);
        // Audit 979: segmen tak-angka di tengah memangkas seperti
        // di ekor — tidak lagi runtuh menjadi 0.0.0.
        assertTrue(Updater.bandingVersi("1..2", "1") == 0);
        assertTrue(Updater.bandingVersi("1.2.x.4", "1.2") == 0);
        assertTrue(Updater.bandingVersi("1.2.x.4", "1.2.1") < 0);
        assertTrue(Updater.bandingVersi("1.2.x.4", "1.1.9") > 0);
    }

    @Test
    public void bandingVersi_takDikenalDianggapTertua() {
        assertTrue(Updater.bandingVersi(null, "1.37.1") < 0);
        assertTrue(Updater.bandingVersi("", "1.37.1") < 0);
        assertTrue(Updater.bandingVersi("rusak", "1.37.1") < 0);
    }

    @Test
    public void binaryBerubah_markerDuluFallbackLama() {
        assertTrue(Updater.binaryBerubah("Update v1.37.1 terpasang. [bin-updated]"));
        assertTrue(Updater.binaryBerubah("Update v1.37.1 terpasang."));
        assertFalse(Updater.binaryBerubah("Sudah versi terbaru: v1.37.1"));
        assertFalse(Updater.binaryBerubah("Binary rilis terbaru terpasang (v1.0 belum tersedia di repo)."));
        assertFalse(Updater.binaryBerubah(null));
        assertFalse(Updater.binaryBerubah(""));
    }

    @Test
    public void galatJamSertifikat_kenalNotValidUntilDiCause() {
        Exception inti = new javax.security.cert.CertificateException(
                "Could not validate certificate: Certificate not valid until"
                        + " Tue Nov 11 22:14:09 GMT+07:00 2025"
                        + " (compared to Thu Jan 01 07:00:24 GMT+07:00 2015)");
        Exception bungkus = new javax.net.ssl.SSLHandshakeException("Handshake failed");
        bungkus.initCause(inti);
        assertTrue(Updater.galatJamSertifikat(bungkus));
    }

    @Test
    public void galatJamSertifikat_tolakGalatLain() {
        assertFalse(Updater.galatJamSertifikat(
                new java.net.SocketTimeoutException("failed to connect")));
        assertFalse(Updater.galatJamSertifikat(null));
    }

    @Test
    public void saranKoneksi_jamSalahSebutTanggalOtomatis() {
        Exception e = new javax.net.ssl.SSLHandshakeException(
                "Certificate not valid until Tue Nov 11 2025 (compared to Thu Jan 01 2015)");
        String saran = Updater.saranKoneksi(e);
        assertTrue(saran.contains("Tanggal & jam STB"));
        assertTrue(saran.contains("otomatis"));
    }

    @Test
    public void pesanUjiAsapGagal_legacyTanpaShimSebutShim() {
        String pesan = Updater.pesanUjiAsapGagal("3.14.29", false, "armv7l");
        assertTrue(pesan.contains("gagal uji jalan"));
        assertTrue(pesan.contains("shim"));
    }

    @Test
    public void pesanUjiAsapGagal_legacyDenganShimSingkat() {
        String pesan = Updater.pesanUjiAsapGagal("3.14.29", true, "armv7l");
        assertTrue(pesan.contains("gagal uji jalan"));
        assertFalse(pesan.contains("shim"));
    }

    @Test
    public void pesanUjiAsapGagal_modernTakSebutShim() {
        assertFalse(Updater.pesanUjiAsapGagal("4.4.126", false, "armv7l").contains("shim"));
        assertFalse(Updater.pesanUjiAsapGagal(null, false, "armv7l").contains("shim"));
        assertFalse(Updater.pesanUjiAsapGagal("", true, "armv7l").contains("shim"));
    }

    @Test
    public void pesanUjiAsapGagal_nonArmDiagnosisArsitektur() {
        String pesan = Updater.pesanUjiAsapGagal("3.14.29", false, "x86_64");
        assertTrue(pesan.contains("gagal uji jalan"));
        assertTrue(pesan.contains("x86_64"));
        assertTrue(pesan.contains("armeabi-v7a"));
    }

    @Test
    public void ambilNilaiJson_hanyaKunciTingkatAtas() {
        // Audit 2940: kunci bersarang tak lagi menang
        // atas kunci tingkat atas; string NILAI yang
        // menyamai nama kunci juga bukan kunci.
        org.junit.Assert.assertEquals("1.32.0", Updater.ambilNilaiJson(
                "{\"meta\":{\"version\":\"0.1\"},\"version\":\"1.32.0\"}",
                "version"));
        org.junit.Assert.assertEquals("1.32.0", Updater.ambilNilaiJson(
                "{\"a\":\"version\",\"version\":\"1.32.0\"}", "version"));
        org.junit.Assert.assertEquals("1.32.0", Updater.ambilNilaiJson(
                "{\"version\": \"1.32.0\"}", "version"));
        org.junit.Assert.assertNull(Updater.ambilNilaiJson(
                "{\"meta\":{\"version\":\"0.1\"}}", "version"));
        org.junit.Assert.assertNull(Updater.ambilNilaiJson(
                "{\"lain\":\"x\"}", "version"));
    }

    @Test
    public void readWvVersion_bacaNormalDanTolakJumbo() throws Exception {
        java.io.File kecil = java.io.File.createTempFile("vw-ver-", ".json");
        try {
            java.nio.file.Files.write(kecil.toPath(),
                    "{\"version\": \"1.32.0\"}".getBytes("UTF-8"));
            assertEquals("1.32.0", Updater.readWvVersion(kecil));
        } finally {
            kecil.delete();
        }
        java.io.File jumbo = java.io.File.createTempFile("vw-ver-big-", ".json");
        try {
            byte[] isi = new byte[Updater.BATAS_WV_VERSION + 1024];
            java.util.Arrays.fill(isi, (byte) 'x');
            java.nio.file.Files.write(jumbo.toPath(), isi);
            assertNull(Updater.readWvVersion(jumbo));
        } finally {
            jumbo.delete();
        }
        assertNull(Updater.readWvVersion(null));
        assertNull(Updater.readWvVersion(new java.io.File("/tmp/vw-tidak-ada-xyz.json")));
    }

    @Test
    public void normalisasiPinVersi_kupasBuildMetadata() {
        assertEquals("1.32.0", Updater.normalisasiPinVersi("1.32.0+build5"));
        assertEquals("1.32.0", Updater.normalisasiPinVersi("v1.32.0+build.1"));
        assertEquals("1.32.0", Updater.normalisasiPinVersi("1.32.0"));
        assertNull(Updater.normalisasiPinVersi("1.32+aneh!"));
    }

    @Test
    public void normalisasiPinVersi_validDanInvalid() {
        assertEquals("1.32.0", Updater.normalisasiPinVersi("1.32.0"));
        assertEquals("1.32.0", Updater.normalisasiPinVersi("v1.32.0"));
        assertEquals("1.32.0", Updater.normalisasiPinVersi("  V1.32.0  "));
        assertNull(Updater.normalisasiPinVersi("1.32"));
        assertEquals("1.37.3-beta", Updater.normalisasiPinVersi("1.37.3-beta"));
        assertNull(Updater.normalisasiPinVersi("terbaru"));
        assertNull(Updater.normalisasiPinVersi("1.32.x"));
        assertNull(Updater.normalisasiPinVersi("abc"));
        assertNull(Updater.normalisasiPinVersi("1"));
        assertNull(Updater.normalisasiPinVersi(""));
        assertNull(Updater.normalisasiPinVersi(null));
    }

    @Test
    public void saranStabilPrerelease_sarankanStabil() {
        assertEquals("; rilis repo ini stabil - coba v1.37.3",
                Updater.saranStabilPrerelease("1.37.3-beta"));
        assertEquals("", Updater.saranStabilPrerelease("1.37.3"));
        assertEquals("", Updater.saranStabilPrerelease("v1.32.0"));
        assertEquals("", Updater.saranStabilPrerelease("terbaru"));
        assertEquals("", Updater.saranStabilPrerelease(null));
    }

    @Test
    public void parseDaftarTag_ambilSemuaTag() {
        String body = "[{\"tag_name\":\"v1.37.3\"},{\"tag_name\":\"v1.32.0\"}]";
        java.util.List<String> d = Updater.parseDaftarTag(body, 10);
        assertEquals(2, d.size());
        assertEquals("v1.37.3", d.get(0));
        assertEquals("v1.32.0", d.get(1));
    }

    @Test
    public void parseDaftarTag_batasiMaksDanTolakNull() {
        String body = "[{\"tag_name\":\"v1.3\"},{\"tag_name\":\"v1.2\"}]";
        assertEquals(1, Updater.parseDaftarTag(body, 1).size());
        assertTrue(Updater.parseDaftarTag(null, 5).isEmpty());
        assertTrue(Updater.parseDaftarTag(body, 0).isEmpty());
        assertTrue(Updater.parseDaftarTag("[]", 5).isEmpty());
    }

    @Test
    public void pilihTarget_kuncianMenangAtasTerbaru() {
        assertEquals("1.32.0", Updater.pilihTarget("1.32.0", "1.37.3"));
        assertEquals("1.37.3", Updater.pilihTarget(null, "1.37.3"));
        assertEquals("1.37.3", Updater.pilihTarget("", "1.37.3"));
        assertNull(Updater.pilihTarget("", null));
    }

    @Test
    public void normVersion_kupasHurufVBesarJuga() {
        assertEquals("1.37.3", Updater.normVersion("v1.37.3"));
        assertEquals("1.37.3", Updater.normVersion("V1.37.3"));
        assertEquals("1.37.3", Updater.normVersion("1.37.3"));
        assertNull(Updater.normVersion(null));
        assertTrue(Updater.versiCocok("V1.37.3", "v1.37.3"));
    }

    @Test
    public void namaTmpUnduh_pisahkanPerVersiAgarByteTakTercampur() {

        assertEquals("vaultwarden-armeabi-v7a.1.37.3.tmp",
                Updater.namaTmpUnduh("vaultwarden-armeabi-v7a", "1.37.3"));
        assertEquals("vaultwarden-armeabi-v7a.1.38.0.tmp",
                Updater.namaTmpUnduh("vaultwarden-armeabi-v7a", "v1.38.0"));
        assertFalse(Updater.namaTmpUnduh("bin", "1.37.3")
                .equals(Updater.namaTmpUnduh("bin", "1.38.0")));

        assertEquals("web-vault.zip.terbaru.tmp",
                Updater.namaTmpUnduh("web-vault.zip", null));
        assertEquals("web-vault.zip.terbaru.tmp",
                Updater.namaTmpUnduh("web-vault.zip", "  "));
    }

    @Test
    public void stagingWebVault_unikDanDikenaliSapu() {
        java.io.File data = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-data");
        java.io.File a = Updater.stagingWebVault(data);
        java.io.File b = Updater.stagingWebVault(data);
        assertFalse(a.getAbsolutePath().equals(b.getAbsolutePath()));
        assertTrue(Updater.sisaStagingWebVault(a.getName()));
        assertTrue(Updater.sisaStagingWebVault("web-vault.new"));
        assertFalse(Updater.sisaStagingWebVault("web-vault.newbie"));
        assertFalse(Updater.sisaStagingWebVault("web-vault"));
        assertFalse(Updater.sisaStagingWebVault(null));
    }

    @Test
    public void stagingAktif_lindungiDariSapuLaluLepas() {
        java.io.File data = new java.io.File(
                System.getProperty("java.io.tmpdir"), "vw-data");
        java.io.File a = Updater.stagingWebVault(data);
        assertFalse(Updater.stagingAktif(a.getName()));
        Updater.tandaiStagingAktif(a);
        assertTrue(Updater.stagingAktif(a.getName()));
        Updater.lepasStagingAktif(a);
        assertFalse(Updater.stagingAktif(a.getName()));
        assertFalse(Updater.stagingAktif(null));
    }

    @Test
    public void pindaiChecksumDukungBsd() {
        String hex = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        assertEquals(hex, Updater.pindaiHexChecksum(hex + "  web-vault.zip"));
        assertEquals(hex, Updater.pindaiHexChecksum("SHA256 (web-vault.zip) = " + hex));
        assertNull(Updater.pindaiHexChecksum("SHA256 (web-vault.zip) = bukanhex"));
        assertNull(Updater.pindaiHexChecksum(null));
        assertNull(Updater.pindaiHexChecksum(""));
    }

    @Test
    public void pindaiChecksumDukungTanpaSpasi() {
        String hex = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        assertEquals(hex, Updater.pindaiHexChecksum("SHA256(web-vault.zip)=" + hex));
        assertEquals(hex, Updater.pindaiHexChecksum(hex + "=web-vault.zip"));
        assertNull(Updater.pindaiHexChecksum("SHA256(web-vault.zip)=bukanhex"));
        assertNull(Updater.pindaiHexChecksum("="));
    }

    @Test
    public void pindaiHexDariBaris_lewatiBarisSampah() {
        String hex = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        assertNull(Updater.pindaiHexDariBaris(null, null));
        assertNull(Updater.pindaiHexDariBaris(java.util.Collections.<String>emptyList(), "web-vault.zip"));
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList("", "# komentar", "bukanhex"), null));
        assertEquals(hex, Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                "# komentar", "SHA256 (lama.zip) = bukanhex", hex + "  baru.zip"), null));
    }

    @Test
    public void namaAssetDariUrl_kupasVersiDanSha256() {
        assertEquals("web-vault.zip", Updater.namaAssetDariUrl(
                "https://github.com/x/y/releases/download/v1.2.3/web-vault.zip"));
        assertEquals("vaultwarden-armeabi-v7a", Updater.namaAssetDariUrl(
                "https://github.com/x/y/releases/download/v1.2.3/vaultwarden-armeabi-v7a.sha256"));
        assertEquals("web-vault.zip", Updater.namaAssetDariUrl(
                "https://example.com/a/web-vault.zip?foo=1#bar"));
        assertEquals("", Updater.namaAssetDariUrl(null));
        assertEquals("", Updater.namaAssetDariUrl(""));
    }

    @Test
    public void pindaiHexDariBaris_utamakanNamaAsset() {
        String hexLama = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String hexBaru = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        java.util.List<String> baris = java.util.Arrays.asList(
                hexLama + "  vaultwarden-armeabi-v7a", hexBaru + "  web-vault.zip");
        assertEquals(hexBaru, Updater.pindaiHexDariBaris(baris, "web-vault.zip"));
        assertEquals(hexLama, Updater.pindaiHexDariBaris(baris, "vaultwarden-armeabi-v7a"));

        assertNull(Updater.pindaiHexDariBaris(baris, null));
        assertEquals(hexBaru, Updater.pindaiHexDariBaris(
                java.util.Arrays.asList("tanpa nama", hexBaru), null));
    }

    @Test
    public void pindaiHexDariBaris_namaAssetBercabangDitolak() {
        String hexLama = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String hexBaru = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        java.util.List<String> bercabang = java.util.Arrays.asList(
                hexLama + "  web-vault.zip", hexBaru + "  web-vault.zip");
        assertNull(Updater.pindaiHexDariBaris(bercabang, "web-vault.zip"));
        java.util.List<String> sepakat = java.util.Arrays.asList(
                hexBaru + "  web-vault.zip", hexBaru + "  WEB-VAULT.ZIP");
        assertEquals(hexBaru, Updater.pindaiHexDariBaris(sepakat, "web-vault.zip"));
    }

    @Test
    public void pindaiHexDariBaris_labelWajibPersisAudit3722() {
        String hex = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String hexLain = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        // Audit 3722: substring nama aset tak lagi cocok.
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                hex + "  web-vault.zip.bak"), "web-vault.zip"));
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                hex + "  xweb-vault.zip"), "web-vault.zip"));
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                "SHA256 (web-vault.zip.sha256) = " + hex),
                "web-vault.zip"));
        // Audit 3722: berkas salah label (satu hex
        // Audit 3722: berlabel aset lain) tak diterima.
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                hex + "  vaultwarden-armeabi-v7a"), "web-vault.zip"));
        // Audit 3722: hex telanjang tanpa label diterima.
        assertEquals(hex, Updater.pindaiHexDariBaris(
                java.util.Arrays.asList(hex), "web-vault.zip"));
        // Audit 3722: telanjang + berlabel aset lain =
        // Audit 3722: berkas berlabel tanpa target, ditolak.
        assertNull(Updater.pindaiHexDariBaris(java.util.Arrays.asList(
                hex, hexLain + "  lain.zip"), "web-vault.zip"));
        // Audit 3722: format sah CI/BSD/jalur cocok persis.
        assertEquals(hex, Updater.pindaiHexDariBaris(
                java.util.Arrays.asList(hex + "  *web-vault.zip"),
                "web-vault.zip"));
        assertEquals(hex, Updater.pindaiHexDariBaris(
                java.util.Arrays.asList(hex + "  ./web-vault.zip"),
                "web-vault.zip"));
        assertEquals(hex, Updater.pindaiHexDariBaris(
                java.util.Arrays.asList(
                        "SHA256 (web-vault.zip) = " + hex),
                "web-vault.zip"));
    }

    @Test
    public void namaLabelChecksum_bsdLinearAntiRedosAudit3785() {
        String hex = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        assertEquals("web-vault.zip", Updater.namaLabelChecksum(
                "SHA256 (web-vault.zip) = " + hex));
        assertEquals("web-vault.zip", Updater.namaLabelChecksum(
                "sha256  (  web-vault.zip  )  = " + hex));
        assertEquals("web-vault.zip", Updater.namaLabelChecksum(
                "SHA256(web-vault.zip)=" + hex));
        StringBuilder jahat = new StringBuilder("SHA256 (");
        for (int i = 0; i < 100000; i++) {
            jahat.append(' ');
        }
        assertEquals("", Updater.namaLabelChecksum(jahat.toString()));
        StringBuilder jahat2 = new StringBuilder("SHA256((");
        for (int i = 0; i < 100000; i++) {
            jahat2.append(' ');
        }
        assertEquals("", Updater.namaLabelChecksum(jahat2.toString()));
        assertNull(Updater.pindaiHexDariBaris(
                java.util.Arrays.asList(jahat.toString(), hex + "  lain.zip"),
                "web-vault.zip"));
        StringBuilder panjang = new StringBuilder("SHA256 (");
        for (int i = 0; i < 600; i++) {
            panjang.append('a');
        }
        panjang.append(") = ").append(hex);
        assertEquals("", Updater.namaLabelChecksum(panjang.toString()));
        assertEquals("", Updater.namaLabelChecksum("SHA256 (   ) = " + hex));
        assertEquals("", Updater.namaLabelChecksum("SHA256 (web-vault.zip) " + hex));
    }

    @Test
    public void bolehCobaLagiUnduh_checksumCampuranDiulangDariNol() {
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Checksum SHA-256 tidak cocok; update dibatalkan.")));
        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("File parsial rusak (kurang 10 byte) - unduh ulang dari nol.")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan gagal (HTTP 404).")));
    }

    @Test
    public void bolehCobaLagiUnduh_badanTerputusDilanjutkan() {

        assertTrue(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Unduhan terputus di 12000 dari 20000 byte"
                        + " - dilanjutkan dari titik terakhir.")));
        assertFalse(Updater.bolehCobaLagiUnduh(
                new java.io.IOException("Verifikasi SHA-256 tidak bisa diambil dari release"
                        + " (jaringan/rate-limit atau asset belum terbit)")));
    }

    @Test
    public void badanTerpotong_hanyaBilaPanjangDiketahui() {
        assertFalse(Updater.badanTerpotong(20000, 20000));
        assertTrue(Updater.badanTerpotong(12000, 20000));
        assertTrue(Updater.badanTerpotong(20001, 20000));
        assertFalse(Updater.badanTerpotong(12000, -1));
        assertFalse(Updater.badanTerpotong(0, 0));
    }

    @Test
    public void batasUnduhUntukLabelDikenal() {
        assertTrue(Updater.batasUnduhUntuk("binary") == Updater.BATAS_UNDUH_BINARY);
        assertTrue(Updater.batasUnduhUntuk("shim") == Updater.BATAS_UNDUH_SHIM);
        assertTrue(Updater.batasUnduhUntuk("web vault") == Updater.BATAS_UNDUH_WEBVAULT);
        assertTrue(Updater.batasUnduhUntuk("lain") == 0);
        assertTrue(Updater.batasUnduhUntuk(null) == 0);
        assertTrue(Updater.unduhanMelebihiBatas(101, 100));
        assertFalse(Updater.unduhanMelebihiBatas(100, 100));
        assertFalse(Updater.unduhanMelebihiBatas(10_000, 0));
        assertFalse(Updater.bolehCobaLagiUnduh(new java.io.IOException(
                Updater.pesanMelebihiBatas("binary", Updater.BATAS_UNDUH_BINARY))));
    }

    @Test
    public void dalamJedaCek_hematRequestSaatJaringanGangguan() {
        long sekarang = 1_000_000_000L;
        assertFalse(Updater.dalamJedaCek(0, sekarang));
        assertTrue(Updater.dalamJedaCek(sekarang - 1000, sekarang));
        assertTrue(Updater.dalamJedaCek(sekarang - Updater.JEDA_CEK_GANGGUAN_MS + 1, sekarang));
        assertFalse(Updater.dalamJedaCek(sekarang - Updater.JEDA_CEK_GANGGUAN_MS, sekarang));

        // Audit 3322: jam mundur - dulu False (jeda lolos, cek
        // Audit 3322: langsung diulang); kini True (fail-closed).
        assertTrue(Updater.dalamJedaCek(sekarang + 60_000, sekarang));
        assertFalse(Updater.dalamJedaCek(
                sekarang + Updater.JEDA_CEK_GANGGUAN_MS + 1, sekarang));
    }

    @Test
    public void shaDariRilis_tolakHttpPolosTanpaJaringan() {
        final String[] simpan = {null};
        Updater.ShaTarget target = Updater.shaDariRilis(null, 100, 100,
                "Verifikasi SHA-256 tidak bisa diambil dari release", simpan);
        try {
            target.ambil("http://127.0.0.1:1/vaultwarden.sha256");
            org.junit.Assert.fail("checksum via http polos wajib ditolak");
        } catch (java.io.IOException e) {

            assertTrue(e.getMessage().contains("demi keamanan"));
        }
        assertNull(simpan[0]);
    }

    @Test
    public void cabangSudahTerbaruKetigaAudit3399_takPernahTercapai() {
        // Audit 3399: cabang 3 tryUpdateVersi dihapus karena tak
        // pernah tercapai - bila predikatnya true, cabang 2
        // (unduhBolehDilewati) sudah memutuskan lebih dulu dengan
        // predikat identik. Tes ini mengunci implikasi itu untuk
        // matriks versi, agar perubahan predikat di masa depan
        // yang membuat keduanya divergen langsung ketahuan.
        String latest = "1.37.3";
        String[] berkas = {"1.38.0", "1.37.3", "1.37.2", "", null};
        String[] jalan = {"1.38.0", "1.37.3", "1.36.0", "", null};
        for (String rb : berkas) {
            for (String rj : jalan) {
                if (Updater.versiMelebihiAtauPersis(rb, latest)) {
                    assertTrue("realBerkas=" + rb + " realJalan=" + rj,
                            Updater.unduhBolehDilewati(false, false, rb, rj, latest));
                }
            }
        }
        // Audit 3399: bila berkas kosong, predikat cabang 3 false.
        assertFalse(Updater.versiMelebihiAtauPersis("", latest));
        assertFalse(Updater.versiMelebihiAtauPersis(null, latest));
    }

    @Test
    public void unduhDilewatiBilaBerkasSudahTerbaru() {
        assertTrue(Updater.unduhBolehDilewati(false, false, "1.37.3", "1.36.0", "1.37.3"));
        assertTrue(Updater.unduhBolehDilewati(false, false, "1.38.0", "1.37.3", "1.37.3"));
        // Audit 3715: berkas disk hilang/tak terbaca tak
        // lagi tertutup versi berjalan yang sama/lebih baru.
        assertFalse(Updater.unduhBolehDilewati(false, false, null, "1.37.3", "1.37.3"));
        assertFalse(Updater.unduhBolehDilewati(false, false, "", "1.38.0", "1.37.3"));
        assertFalse(Updater.unduhBolehDilewati(false, false, "1.37.2", "1.38.0", "1.37.3"));
        // Audit 799 (lanjutan 794): target pin prerelease TIDAK dilewati
        // oleh berkas stabil seangkanya — komposisi keputusannya terkunci.
        assertFalse(Updater.unduhBolehDilewati(false, false, "1.37.3", "1.36.0", "1.37.3-beta"));
        assertFalse(Updater.unduhBolehDilewati(false, false, null, "1.37.3", "1.37.3-beta"));
        assertTrue(Updater.unduhBolehDilewati(false, false, "1.37.3-beta", null, "1.37.3-beta"));
    }

    @Test
    public void penandaVersiTerbaruAudit3387() {
        // Audit 3387: binary terpasang lebih baru dari latest -
        // penanda tetap versi NYATA, bukan mundur ke latest.
        assertEquals("1.37.6", Updater.penandaVersiTerbaru(null, "1.37.6", "1.37.5"));
        assertEquals("1.37.6", Updater.penandaVersiTerbaru("1.37.6", "1.37.4", "1.37.5"));
        assertEquals("1.37.6", Updater.penandaVersiTerbaru("", "1.37.6", "1.37.5"));
        // Audit 3387: sama dengan latest - penanda latest, pesan lama utuh.
        assertEquals("1.37.5", Updater.penandaVersiTerbaru(null, "1.37.5", "1.37.5"));
        assertEquals("1.37.5", Updater.penandaVersiTerbaru("1.37.5", "1.37.4", "1.37.5"));
        // Audit 3387: lebih lama - penanda latest, alur update normal tak tersentuh.
        assertEquals("1.37.5", Updater.penandaVersiTerbaru(null, "1.37.4", "1.37.5"));
        assertEquals("1.37.5", Updater.penandaVersiTerbaru("1.37.4", "1.37.4", "1.37.5"));
        // Audit 3387: tak ada versi terpasang - penanda latest.
        assertEquals("1.37.5", Updater.penandaVersiTerbaru(null, null, "1.37.5"));
    }

    @Test
    public void webVaultOtomatis_hanyaMajuKecualiTerkunci() {
        // Audit 788: tanpa pin, jalur otomatis tak pernah mundur — penanda
        // lebih baru dari target (latest upstream mundur) tidak memicu unduh.
        assertTrue(Updater.webVaultOtomatisPerluUpdate("1.34.0", "1.35.0", false));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.35.0", "1.35.0", false));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("v1.35.0", "1.35.0", false));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.35.0", "1.34.0", false));
        assertTrue(Updater.webVaultOtomatisPerluUpdate(null, "1.35.0", false));
        assertTrue(Updater.webVaultOtomatisPerluUpdate("", "1.35.0", false));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.34.0", null, false));
        // Terkunci (pin): selisih apa pun ke arah pin dikejar, termasuk turun.
        assertTrue(Updater.webVaultOtomatisPerluUpdate("1.35.0", "1.34.0", true));
        assertTrue(Updater.webVaultOtomatisPerluUpdate("1.34.0", "1.35.0", true));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.35.0", "1.35.0", true));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.35.0", null, true));
        // Audit 799 (lanjutan 794): selisih sufiks pun selisih — pin beta
        // dikejar dari terpasang stabil seangkanya, dan sebaliknya.
        assertTrue(Updater.webVaultOtomatisPerluUpdate("1.35.0", "1.35.0-beta", true));
        assertTrue(Updater.webVaultOtomatisPerluUpdate("1.35.0-beta", "1.35.0", true));
        assertFalse(Updater.webVaultOtomatisPerluUpdate("1.35.0-beta", "1.35.0-beta", true));
    }

    @Test
    public void unduhJalanBilaBerkasTertinggal() {
        assertFalse(Updater.unduhBolehDilewati(false, false, "1.36.0", "1.36.0", "1.37.3"));
        assertFalse(Updater.unduhBolehDilewati(false, false, null, null, "1.37.3"));
        assertFalse(Updater.unduhBolehDilewati(false, false, "1.37.3", "1.37.3", null));
        assertFalse(Updater.unduhBolehDilewati(false, false, "1.37.3", "1.37.3", ""));
    }

    @Test
    public void unduhTetapJalanBilaPatchBasi() {
        assertFalse(Updater.unduhBolehDilewati(false, true, "1.37.3", "1.37.3", "1.37.3"));
        assertFalse(Updater.unduhBolehDilewati(true, true, "1.32.0", "1.32.0", "1.32.0"));
    }

    @Test
    public void unduhPaksaDilewatiHanyaBilaBerkasCocok() {
        assertTrue(Updater.unduhBolehDilewati(true, false, "1.32.0", "1.37.3", "1.32.0"));
        assertTrue(Updater.unduhBolehDilewati(true, false, "v1.32.0", null, "1.32.0"));
        assertFalse(Updater.unduhBolehDilewati(true, false, "1.37.3", "1.37.3", "1.32.0"));
        assertFalse(Updater.unduhBolehDilewati(true, false, null, "1.32.0", "1.32.0"));
        // Audit 799 (lanjutan 794): cabang paksa pun ketat sufiks.
        assertFalse(Updater.unduhBolehDilewati(true, false, "1.32.0", null, "1.32.0-beta"));
        assertTrue(Updater.unduhBolehDilewati(true, false, "1.32.0-beta", null, "1.32.0-beta"));
    }

    @Test
    public void versiWebVaultRapiAudit3400() {
        // Audit 3400: "" diperlakukan sebagai "Terbaru" (null),
        // Audit 3400: bukan versi eksplisit - eksplisit = rapi != null.
        assertNull(Updater.versiWebVaultRapi(null));
        assertNull(Updater.versiWebVaultRapi(""));
        assertEquals("1.37.3", Updater.versiWebVaultRapi("1.37.3"));
        assertEquals("1.33.0", Updater.versiWebVaultRapi("v1.33.0"));
        assertEquals("1.33.0", Updater.versiWebVaultRapi(" V1.33.0 "));
        assertNull(Updater.versiWebVaultRapi("  "));
    }

    @Test
    public void capWvHanyaTagVaultwarden() {
        // Audit 3717: cap mengikuti versi nyata staging;
        // latest null tak lagi menghasilkan cap null.
        assertEquals("1.37.5",
                Updater.versiWvUntukCap(null, false, "1.37.5"));
        assertEquals("1.37.3",
                Updater.versiWvUntukCap("1.37.4", false, "1.37.3"));
        assertEquals("1.37.3",
                Updater.versiWvUntukCap("1.37.4", true, "v1.37.3"));
        assertEquals("1.37.4",
                Updater.versiWvUntukCap("1.37.4", false, null));
        assertNull(Updater.versiWvUntukCap(null, false, null));
        assertNull(Updater.versiWvUntukCap("1.37.4", true, null));
    }

    @Test
    public void mengandungAbaikanHuruf_tanpaAlokasiCocok() {
        assertTrue(Updater.mengandungAbaikanHuruf(
                "SHA256 (Web-Vault.ZIP) = abc123", "web-vault.zip"));
        assertTrue(Updater.mengandungAbaikanHuruf("abc", "abc"));
        assertFalse(Updater.mengandungAbaikanHuruf("abc", "abcd"));
        assertFalse(Updater.mengandungAbaikanHuruf("abc", ""));
        assertFalse(Updater.mengandungAbaikanHuruf(null, "x"));
        assertFalse(Updater.mengandungAbaikanHuruf("x", null));
    }

    @Test
    public void kuncianDuaBagianDitolak() {

        assertNull(Updater.normalisasiPinVersi("1.32"));
        assertNull(Updater.normalisasiPinVersi("v1.32"));
        assertEquals("1.32.0", Updater.normalisasiPinVersi("1.32.0"));
    }

    @Test
    public void fallbackBinaryBerlaku_hanyaVersiSamaDanDalamJeda() {
        long kini = 1_000_000_000L;
        assertTrue(Updater.fallbackBinaryBerlaku("1.34.3", "1.34.3", kini - 1000, kini));
        assertTrue(Updater.fallbackBinaryBerlaku("1.34.3", "v1.34.3", kini - 1000, kini));
        assertFalse(Updater.fallbackBinaryBerlaku("1.34.4", "1.34.3", kini - 1000, kini));
        assertFalse(Updater.fallbackBinaryBerlaku("1.34.3", "", kini - 1000, kini));
        assertFalse(Updater.fallbackBinaryBerlaku(null, "1.34.3", kini - 1000, kini));
        assertFalse(Updater.fallbackBinaryBerlaku("1.34.3", "1.34.3",
                kini - Updater.WV_FALLBACK_TUNDA_MS - 1, kini));
        assertFalse(Updater.fallbackBinaryBerlaku("1.34.3", "1.34.3", 0, kini));
        // Audit 2984: stempel masa depan kini berlaku.
        assertTrue(Updater.fallbackBinaryBerlaku("1.34.3", "1.34.3",
                kini + 1000, kini));
    }

    @Test
    public void fallbackTercatatUntuk_tanpaBatasUmur() {

        assertTrue(Updater.fallbackTercatatUntuk("1.34.3", "1.34.3"));
        assertTrue(Updater.fallbackTercatatUntuk("1.34.3", "v1.34.3"));
        assertFalse(Updater.fallbackTercatatUntuk("1.34.4", "1.34.3"));
        assertFalse(Updater.fallbackTercatatUntuk("1.34.3", ""));
        assertFalse(Updater.fallbackTercatatUntuk("1.34.3", null));
        assertFalse(Updater.fallbackTercatatUntuk(null, "1.34.3"));
        assertFalse(Updater.fallbackTercatatUntuk("", "1.34.3"));
    }

    @Test
    public void binaryFallbackUrl_menunjukAssetAbiIni() {
        String u = Updater.binaryFallbackUrl();
        assertTrue(u.contains("/releases/latest/download/"));
        assertTrue(u.endsWith("/vaultwarden-" + ServerService.ABI));
        // Audit 2941: host + repo dipaku literal - dulu
        // perubahan host lolos karena uji hanya memeriksa
        // struktur dan membandingkan produksi dengan
        // produksi.
        assertEquals("https://github.com/tasirin1/tasirin-vaultwarden-host"
                + "/releases/latest/download/vaultwarden-" + ServerService.ABI, u);
    }

    @Test
    public void urlAwalUnduhBinary_pakaiFallbackSaatPenandaBerlaku() {
        String aset = Updater.binaryAssetUrl("1.34.3", ServerService.ABI);
        assertEquals(aset, Updater.urlAwalUnduhBinary(false, aset));

        assertEquals(Updater.binaryFallbackUrl(),
                Updater.urlAwalUnduhBinary(true, aset));
    }

    @Test
    public void pesanDibatalkan_tidakMemicuUlangAtauHapusParsial() {

        java.io.IOException e = new java.io.IOException(
                Updater.pesanDibatalkan("binary"));
        assertTrue(Updater.galatDibatalkan(e));
        assertFalse(Updater.bolehCobaLagiUnduh(e));
        assertFalse(Updater.galatDibatalkan(new java.io.IOException("timeout")));

        assertFalse(Updater.galatDibatalkan(new java.io.IOException(
                "Checksum SHA-256 tidak cocok setelah 2 percobaan; update"
                        + " dibatalkan (aset rilis mungkin korup).")));
    }

    @Test
    public void dibatalkan_amanUntukCallbackNullDanRusak() {
        assertFalse(Updater.dibatalkan(null));
        assertFalse(Updater.dibatalkan(() -> false));
        assertTrue(Updater.dibatalkan(() -> true));
        assertFalse(Updater.dibatalkan(() -> {
            throw new IllegalStateException("callback rusak");
        }));
    }

    @Test
    public void statusUnduhanBaruKosongSetelahUnduhanTerakhir() {
        Updater.statusMesin = "";
        Updater.statusWebVault = "";
        Updater.mulaiUnduhan("binary");
        Updater.mulaiUnduhan("web vault");
        Updater.reportDownload("binary", 1, 2,
                "Unduh %1$s %2$s/%3$s (%4$d%%)", "Unduh %1$s %2$s...");
        Updater.reportDownload("web vault", 1, 2,
                "Unduh %1$s %2$s/%3$s (%4$d%%)", "Unduh %1$s %2$s...");
        assertFalse("progres unduhan harus tampil", Updater.downloadStatus().isEmpty());
        // Audit 1517: jenis yang selesai lebih dulu dibersihkan
        // sendiri; jenis lain yang masih berjalan tetap tampil.
        Updater.selesaiUnduhan("binary");
        assertEquals("", Updater.statusMesin);
        assertFalse(Updater.statusWebVault.isEmpty());
        assertFalse(Updater.downloadStatus().isEmpty());
        Updater.selesaiUnduhan("web vault");
        assertEquals("", Updater.downloadStatus());

        Updater.selesaiUnduhan("web vault");
        // Jalur bersarang binary -> shim berbagi kelompok mesin:
        // shim selesai tak menghapus status selama binary aktif.
        Updater.mulaiUnduhan("binary");
        Updater.mulaiUnduhan("shim");
        Updater.reportDownload("shim", 5, 10,
                "Unduh %1$s %2$s/%3$s (%4$d%%)", "Unduh %1$s %2$s...");
        Updater.selesaiUnduhan("shim");
        assertFalse(Updater.downloadStatus().isEmpty());
        Updater.selesaiUnduhan("binary");
        assertEquals("", Updater.downloadStatus());
    }

    @Test
    public void statusUnduhanPisahPerJenis() {
        // Audit 1474: progres binary dan web-vault yang berjalan
        // bersamaan tak lagi saling menimpa.
        Updater.statusMesin = "";
        Updater.statusWebVault = "";
        String tmplTotal = "Unduh %1$s %2$s/%3$s (%4$d%%)";
        String tmplTanpa = "Unduh %1$s %2$s...";
        Updater.reportDownload("binary", 1, 4, tmplTotal, tmplTanpa);
        Updater.reportDownload("web vault", 3, 4, tmplTotal, tmplTanpa);
        assertTrue(Updater.statusMesin.startsWith("Unduh binary "));
        assertTrue(Updater.statusWebVault.startsWith("Unduh web vault "));
        String gab = Updater.downloadStatus();
        assertTrue(gab.contains("Unduh binary "));
        assertTrue(gab.contains("Unduh web vault "));
        Updater.reportDownload("shim", 2, 4, tmplTotal, tmplTanpa);
        assertTrue(Updater.statusMesin.startsWith("Unduh shim "));
        assertTrue(Updater.statusWebVault.startsWith("Unduh web vault "));
        Updater.statusMesin = "";
        Updater.statusWebVault = "";
    }

    @Test
    public void pecahBarisChecksumBatasDanCr() {
        java.util.List<String> crlf = Updater.pecahBarisChecksum("abc\r\ndef\r\n");
        assertEquals(3, crlf.size());
        assertEquals("abc", crlf.get(0));
        assertEquals("def", crlf.get(1));
        assertEquals("", crlf.get(2));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append('x');
        }
        assertEquals(200, Updater.pecahBarisChecksum(sb.toString()).size());

        StringBuilder panjang = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            panjang.append('y');
        }
        assertEquals(4096,
                Updater.pecahBarisChecksum(panjang.toString()).get(0).length());

        assertEquals(1, Updater.pecahBarisChecksum("").size());
        assertTrue(Updater.pecahBarisChecksum(null).isEmpty());
    }

    @Test
    public void kunciPasangGlobal_salingMengunciAntarThread()
            throws Exception {
        // Audit 1541: kunci pasang global yang dipakai jalur
        // unduhan kini juga dikunci jalur manual lewat
        // pasang/lepasKunciGlobal — buktikan saling eksklusif
        // antar thread dan reentrant di thread yang sama.
        // Audit 1556: pasangKunciGlobal menerima teks tunggu.
        final java.util.concurrent.atomic.AtomicBoolean dapat =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.CountDownLatch mulai =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch selesai =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pelaksana =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        Updater.pasangKunciGlobal("menunggu uji");
        pelaksana.execute(() -> {
            mulai.countDown();
            Updater.pasangKunciGlobal("menunggu uji");
            dapat.set(true);
            Updater.lepasKunciGlobal();
            selesai.countDown();
        });
        assertTrue(mulai.await(5, java.util.concurrent.TimeUnit.SECONDS));
        // Audit 2814: dulu Thread.sleep(300) - kini tunggu
        // sinyal parkir yang deterministik (statusMesin
        // hanya diisi penunggu) dengan tenggat.
        long tenggat1 = System.currentTimeMillis() + 5000;
        while (!"menunggu uji".equals(Updater.statusMesin)
                && System.currentTimeMillis() < tenggat1) {
            Thread.sleep(20);
        }
        assertEquals("menunggu uji", Updater.statusMesin);
        assertFalse(dapat.get());
        // Reentrant: thread yang sama boleh mengunci lagi.
        Updater.pasangKunciGlobal("menunggu uji");
        Updater.lepasKunciGlobal();
        Updater.lepasKunciGlobal();
        assertTrue(selesai.await(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(dapat.get());
        pelaksana.shutdownNow();
    }

    @Test
    public void kunciPasangGlobal_teksTungguDibersihkanSesudahDapat()
            throws Exception {
        // Audit 1573: penunggu yang memperoleh kunci
        // membersihkan teks tunggunya sendiri; teks tak
        // boleh basi sesudah ia lepas.
        final java.util.concurrent.CountDownLatch selesai =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pelaksana =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        Updater.pasangKunciGlobal("menunggu uji");
        pelaksana.execute(() -> {
            Updater.pasangKunciGlobal("menunggu uji");
            Updater.lepasKunciGlobal();
            selesai.countDown();
        });
        // Audit 2814: pola sama - tunggu sinyal parkir,
        // bukan tidur buta 300 mdtk.
        long tenggat2 = System.currentTimeMillis() + 5000;
        while (!"menunggu uji".equals(Updater.statusMesin)
                && System.currentTimeMillis() < tenggat2) {
            Thread.sleep(20);
        }
        assertEquals("menunggu uji", Updater.statusMesin);
        Updater.lepasKunciGlobal();
        assertTrue(selesai.await(5,
                java.util.concurrent.TimeUnit.SECONDS));
        assertEquals("", Updater.statusMesin);
        pelaksana.shutdownNow();
    }

    @Test
    public void binaryUtuhTersidik_hashPenuhYangMenentukan() throws Exception {
        // Audit 2786: berkas diganti isi lain berukuran
        // sama + mtime disamakan TIDAK lagi lolos -
        // keputusan kini selalu dari SHA-256 penuh.
        // Audit 3451 (FLAG #17 - SAPU KONTRAK): pin
        // kosong dulu MENGUNCI true di sini juga; kini
        // false (belum terverifikasi) - lihat
        // binaryUtuh_pinMenentukan.
        java.io.File bin = java.io.File.createTempFile("binuji", ".bin");
        try {
            byte[] isiA = "isi-binary-uji-aaaa".getBytes(
                    java.nio.charset.StandardCharsets.UTF_8);
            byte[] isiB = "isi-binary-uji-bbbb".getBytes(
                    java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(isiA.length, isiB.length);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(bin)) {
                o.write(isiA);
            }
            String pin = Updater.sha256Hex(bin);
            long mtime = bin.lastModified();
            assertTrue(Updater.binaryUtuhTersidik(null, bin, pin));
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(bin)) {
                o.write(isiB);
            }
            bin.setLastModified(mtime);
            assertFalse(Updater.binaryUtuhTersidik(null, bin, pin));
            assertFalse(Updater.binaryUtuhTersidik(null, bin, ""));
            assertFalse(Updater.binaryUtuhTersidik(null, bin, null));
        } finally {
            bin.delete();
        }
    }

    @Test
    public void putusVerifikasiTanpaPinAudit3451() throws Exception {
        // Audit 3451: putus verifikasi binary tanpa pin -
        // hash rilis vs hash berkas. COCOK lolos (banding
        // tak peduli huruf besar/kecil + spasi, seperti
        // expectedHexEquals); beda / hash berkas tak
        // terbaca = TAK_COCOK (fail-closed); hash rilis
        // null/kosong = TAK_TERJANGKAU (offline) - bukan
        // lolos diam-diam, melainkan cabang eksplisit
        // yang dicatat pin sementara + diverifikasi ulang.
        java.io.File bin = java.io.File.createTempFile("binuji", ".bin");
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(bin)) {
                o.write("isi-binary-uji".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
            }
            String sha = Updater.sha256Hex(bin);
            assertEquals(Updater.VERIF_TANPA_PIN_COCOK,
                    Updater.putusVerifikasiTanpaPin(sha, sha));
            assertEquals(Updater.VERIF_TANPA_PIN_COCOK,
                    Updater.putusVerifikasiTanpaPin(
                            "  " + sha.toUpperCase(java.util.Locale.US) + "  ", sha));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_COCOK,
                    Updater.putusVerifikasiTanpaPin(
                            "0000000000000000000000000000000000000000000000000000000000000000",
                            sha));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_COCOK,
                    Updater.putusVerifikasiTanpaPin(sha, null));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_COCOK,
                    Updater.putusVerifikasiTanpaPin(sha, ""));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_TERJANGKAU,
                    Updater.putusVerifikasiTanpaPin(null, sha));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_TERJANGKAU,
                    Updater.putusVerifikasiTanpaPin("", sha));
            assertEquals(Updater.VERIF_TANPA_PIN_TAK_TERJANGKAU,
                    Updater.putusVerifikasiTanpaPin(null, null));
        } finally {
            bin.delete();
        }
    }

    @Test
    public void putusVerifikasiPinSementaraAudit3657() {
        // Audit 3657: cocok satu kandidat = permanen.
        org.junit.Assert.assertEquals(
                Updater.VERIF_TANPA_PIN_COCOK,
                Updater.putusVerifikasiPinSementara(true, true));
        org.junit.Assert.assertEquals(
                Updater.VERIF_TANPA_PIN_COCOK,
                Updater.putusVerifikasiPinSementara(true, false));
        // Audit 3657: versi karangan tak punya rilis, tapi
        // hash kandidat lain (latest) terjangkau dan tak
        // cocok = tolak, bukan tunda selamanya.
        org.junit.Assert.assertEquals(
                Updater.VERIF_TANPA_PIN_TAK_COCOK,
                Updater.putusVerifikasiPinSementara(false, true));
        // Audit 3657: offline murni tetap tunda.
        org.junit.Assert.assertEquals(
                Updater.VERIF_TANPA_PIN_TAK_TERJANGKAU,
                Updater.putusVerifikasiPinSementara(false, false));
    }

    @Test
    public void bolehFallbackLatestAudit3659() {
        // Audit 3659: hanya jalur otomatis tanpa pin yang
        // boleh fallback latest; eksplisit dan pin tidak.
        assertTrue(Updater.bolehFallbackLatest(false, false));
        assertFalse(Updater.bolehFallbackLatest(true, false));
        assertFalse(Updater.bolehFallbackLatest(false, true));
        assertFalse(Updater.bolehFallbackLatest(true, true));
    }

    @Test
    public void bolehPinSementaraTanpaPinAudit3558() {
        // Audit 3558: offline murni boleh pin sementara.
        assertTrue(Updater.bolehPinSementaraTanpaPin(false));
        // Audit 3558: ada hash rilis terjangkau tapi tak
        // Audit 3558: cocok semua = tolak, bukan pin sementara.
        assertFalse(Updater.bolehPinSementaraTanpaPin(true));
    }

    @Test
    public void wvUnduhDiBawahLantaiAudit3486() {
        // Audit 3486: versi staging terbukti di bawah lantai
        // Audit 3486: ditolak walau target diminta aman.
        assertTrue(Updater.wvUnduhDiBawahLantai("1.32.0", "1.37.5"));
        assertTrue(Updater.wvUnduhDiBawahLantai("1.30.1", null));
        // Audit 3486: staging aman menang atas target basi.
        assertFalse(Updater.wvUnduhDiBawahLantai("1.33.0", "1.32.0"));
        assertFalse(Updater.wvUnduhDiBawahLantai("1.37.5", "1.37.5"));
        // Audit 3486: staging tak terbaca jatuh ke target.
        assertTrue(Updater.wvUnduhDiBawahLantai(null, "1.32.7"));
        assertTrue(Updater.wvUnduhDiBawahLantai("", "1.32.7"));
        assertFalse(Updater.wvUnduhDiBawahLantai(null, "1.37.5"));
        // Audit 3486: keduanya tak terbaca tak terbukti.
        assertFalse(Updater.wvUnduhDiBawahLantai(null, null));
        assertFalse(Updater.wvUnduhDiBawahLantai("", ""));
    }

    @Test
    public void unduhNyataDowngradeAudit3570() {
        // Audit 3570: isi aset lebih lama dari terpasang
        // ditolak jalur non-eksplisit tanpa pin.
        assertTrue(Updater.unduhNyataDowngrade(
                "1.36.0", "1.37.0", "1.38.0", false, false));
        assertFalse(Updater.unduhNyataDowngrade(
                "1.38.0", "1.37.0", "1.38.0", false, false));
        assertFalse(Updater.unduhNyataDowngrade(
                "1.37.0", "1.37.0", "1.38.0", false, false));
        // Audit 3655: eksplisit/pin hanya boleh downgrade
        // ke versi yang diminta persis - isi mislabel di
        // bawah (atau di antara) versi diminta ditolak.
        assertTrue(Updater.unduhNyataDowngrade(
                "1.35.0", "1.37.0", "1.36.0", false, true));
        assertTrue(Updater.unduhNyataDowngrade(
                "1.35.0", "1.37.0", "1.36.0", true, false));
        assertTrue(Updater.unduhNyataDowngrade(
                "1.36.0", "1.37.0", "1.35.0", true, false));
        assertTrue(Updater.unduhNyataDowngrade(
                "1.36.0-beta", "1.37.0", "1.36.0", false, true));
        // Audit 3570: eksplisit/pin tetap boleh downgrade
        // ke versi pilihannya sendiri.
        assertFalse(Updater.unduhNyataDowngrade(
                "1.36.0", "1.37.0", "1.36.0", true, false));
        assertFalse(Updater.unduhNyataDowngrade(
                "1.36.0", "1.37.0", "1.36.0", false, true));
        assertFalse(Updater.unduhNyataDowngrade(
                null, "1.37.0", "1.38.0", false, false));
    }

    @Test
    public void catatanMislabelAudit3644() {
        String sha = "0123456789abcdef0123456789abcdef"
                + "0123456789abcdef0123456789abcdef";
        String catatan = Updater.catatanMislabel(
                "1.37.6", "1.37.5", sha);
        // Audit 3644: catatan cocok hanya untuk target +
        // terpasang yang sama persis.
        assertTrue(Updater.catatanMislabelCocok(
                catatan, "1.37.6", "1.37.5"));
        assertTrue(Updater.catatanMislabelCocok(
                catatan, "v1.37.6", "1.37.5"));
        assertFalse(Updater.catatanMislabelCocok(
                catatan, "1.37.7", "1.37.5"));
        assertFalse(Updater.catatanMislabelCocok(
                catatan, "1.37.6", "1.37.4"));
        assertFalse(Updater.catatanMislabelCocok(
                null, "1.37.6", "1.37.5"));
        assertFalse(Updater.catatanMislabelCocok(
                "rusak", "1.37.6", "1.37.5"));
        assertEquals(sha, Updater.shaCatatanMislabel(catatan));
        assertEquals("", Updater.shaCatatanMislabel(null));
        assertEquals("", Updater.catatanMislabel(
                null, "1.37.5", sha));
        // Audit 3644: nyata di bawah target = mislabel;
        // sama/lebih baru bukan.
        assertTrue(Updater.nyataTakMencapaiTarget(
                "1.37.5", "1.37.6"));
        assertFalse(Updater.nyataTakMencapaiTarget(
                "1.37.6", "1.37.6"));
        assertFalse(Updater.nyataTakMencapaiTarget(
                "1.37.7", "1.37.6"));
        assertFalse(Updater.nyataTakMencapaiTarget(
                null, "1.37.6"));
        // Audit 3644: sama dengan terpasang di bawah
        // target ditolak jalur otomatis; eksplisit/pin
        // dan mencapai target tetap jalan.
        assertTrue(Updater.unduhNyataSamaTerpasang(
                "1.37.5", "1.37.5", "1.37.6", false, false));
        assertFalse(Updater.unduhNyataSamaTerpasang(
                "1.37.5", "1.37.5", "1.37.6", true, false));
        assertFalse(Updater.unduhNyataSamaTerpasang(
                "1.37.5", "1.37.5", "1.37.6", false, true));
        assertFalse(Updater.unduhNyataSamaTerpasang(
                "1.37.6", "1.37.6", "1.37.6", false, false));
        assertFalse(Updater.unduhNyataSamaTerpasang(
                "1.37.5", "1.37.4", "1.37.6", false, false));
    }

    @Test
    public void versiStagingWvTerbacaAudit3569() {
        // Audit 3569: versi nyata terbaca lolos gerbang.
        assertTrue(Updater.versiStagingWvTerbaca("1.37.5"));
        // Audit 3569: hilang/rusak = null/kosong, ditolak.
        assertFalse(Updater.versiStagingWvTerbaca(null));
        assertFalse(Updater.versiStagingWvTerbaca(""));
        assertFalse(Updater.versiStagingWvTerbaca("  "));
        // Audit 3646: format/rentang tak wajar ditolak -
        // 999.0.0 tak lagi mengunci update berikutnya.
        assertFalse(Updater.versiStagingWvTerbaca("999.0.0"));
        assertFalse(Updater.versiStagingWvTerbaca("99.0.0"));
        assertFalse(Updater.versiStagingWvTerbaca("0.9.9"));
        assertFalse(Updater.versiStagingWvTerbaca("1.1000.0"));
        assertFalse(Updater.versiStagingWvTerbaca("1.37"));
        assertFalse(Updater.versiStagingWvTerbaca("rusak"));
        assertTrue(Updater.versiStagingWvTerbaca("2.0.0"));
        assertTrue(Updater.versiStagingWvTerbaca("1.37.5-beta"));
        // Audit 3646: staging melebihi target ditolak;
        // sama/di bawah/fallback lebih lama bukan urusan
        // gerbang ini.
        assertTrue(Updater.stagingWvMelebihiTarget(
                "999.0.0", "1.37.5"));
        assertTrue(Updater.stagingWvMelebihiTarget(
                "1.37.6", "1.37.5"));
        assertFalse(Updater.stagingWvMelebihiTarget(
                "1.37.5", "1.37.5"));
        assertFalse(Updater.stagingWvMelebihiTarget(
                "1.37.4", "1.37.5"));
        assertFalse(Updater.stagingWvMelebihiTarget(
                "1.37.6", null));
        assertFalse(Updater.stagingWvMelebihiTarget(
                null, "1.37.5"));
    }

    @Test
    public void prereleaseSenilaiAudit3645() {
        // Audit 3645: beta mengganti final senilai =
        // downgrade; final mengganti beta = kenaikan.
        assertTrue(Updater.fallbackDowngrade(
                "1.37.5-beta", "1.37.5"));
        assertFalse(Updater.fallbackDowngrade(
                "1.37.5", "1.37.5-beta"));
        assertFalse(Updater.fallbackDowngrade(
                "1.37.5-beta", "1.37.5-beta"));
        assertTrue(Updater.fallbackDowngrade(
                "1.37.5-rc", "1.37.5-beta"));
        assertTrue(Updater.unduhNyataDowngrade(
                "1.37.5-beta", "1.37.5", "1.37.6", false, false));
        assertFalse(Updater.unduhNyataDowngrade(
                "1.37.5", "1.37.5-beta", "1.37.6", false, false));
        // Audit 3645: beta terpasang ditawari final.
        assertTrue(Updater.versiPerluNaik(
                "1.37.5-beta", "1.37.5"));
        assertFalse(Updater.versiPerluNaik(
                "1.37.5", "1.37.5-beta"));
        assertFalse(Updater.versiPerluNaik(
                "1.37.5", "1.37.5"));
        assertTrue(Updater.versiPerluNaik(
                "1.37.4", "1.37.5"));
        assertFalse(Updater.versiPerluNaik(null, "1.37.5"));
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                "1.37.5-beta", "1.37.5", false));
        assertFalse(Updater.webVaultOtomatisPerluUpdate(
                "1.37.5", "1.37.5-beta", false));
        // Audit 3645: nyata beta tak mencapai target
        // final; peringatan downgrade bot ikut ketat.
        assertTrue(Updater.nyataTakMencapaiTarget(
                "1.37.5-beta", "1.37.5"));
        assertFalse(Updater.nyataTakMencapaiTarget(
                "1.37.5", "1.37.5-beta"));
        assertTrue(Updater.versiDowngrade(
                "1.37.5", "1.37.5-beta"));
        assertFalse(Updater.versiDowngrade(
                "1.37.5-beta", "1.37.5"));
        // Audit 3645: perbaikan payload final tak turun
        // ke target beta senilai.
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "1.37.5", "1.37.5-beta", false, true));
    }

    @Test
    public void antiDowngradeTanpaTerpasangAudit3647() {
        // Audit 3647: tanpa versi terpasang terbukti di
        // disk, aset sah tak ditolak anti-downgrade -
        // penanda pref saja bukan acuan.
        assertFalse(Updater.unduhNyataDowngrade(
                "1.37.5", null, "1.37.6", false, false));
        assertFalse(Updater.unduhNyataDowngrade(
                "1.37.5", "", "1.37.6", false, false));
        assertFalse(Updater.unduhNyataSamaTerpasang(
                "1.37.5", null, "1.37.6", false, false));
        // Audit 3647: acuan web-vault hanya versi disk
        // payload yang ada.
        assertEquals("1.37.6",
                Updater.acuanTerpasangWv(true, "1.37.6"));
        assertEquals("", Updater.acuanTerpasangWv(
                false, "1.37.6"));
        assertEquals("", Updater.acuanTerpasangWv(true, null));
        assertEquals("", Updater.acuanTerpasangWv(false, null));
    }

    @Test
    public void fallbackDowngradeAudit3487() {
        // Audit 3487: versi nyata fallback lebih lama dari
        // Audit 3487: terpasang = downgrade, wajib ditolak.
        assertTrue(Updater.fallbackDowngrade("1.37.3", "1.37.4"));
        assertTrue(Updater.fallbackDowngrade("1.33.0", "1.37.4"));
        // Audit 3487: sama/lebih baru bukan downgrade.
        assertFalse(Updater.fallbackDowngrade("1.37.4", "1.37.4"));
        assertFalse(Updater.fallbackDowngrade("1.37.5", "1.37.4"));
        // Audit 3487: tak terbaca tak terbukti downgrade.
        assertFalse(Updater.fallbackDowngrade(null, "1.37.4"));
        assertFalse(Updater.fallbackDowngrade("1.37.3", null));
        assertFalse(Updater.fallbackDowngrade("", ""));
    }

    @Test
    public void payloadWvBerubahAudit3488() {
        String sidik = "0123456789abcdef0123456789abcdef"
                + "0123456789abcdef0123456789abcdef";
        // Audit 3488: sidik sama = payload utuh.
        assertFalse(Updater.payloadWvBerubah(sidik, sidik));
        // Audit 3488: sidik beda/hilang = berubah, unduh ulang.
        assertTrue(Updater.payloadWvBerubah(sidik,
                "ffffffffffffffffffffffffffffffff"
                        + "ffffffffffffffffffffffffffffffff"));
        assertTrue(Updater.payloadWvBerubah(sidik, null));
        assertTrue(Updater.payloadWvBerubah(sidik, ""));
        // Audit 3568: belum ada garis dasar pada payload
        // yang ada = belum terverifikasi, wajib unduh ulang
        // terverifikasi (bukan diberkati apa adanya).
        assertTrue(Updater.payloadWvBerubah("", sidik));
        assertTrue(Updater.payloadWvBerubah(null, null));
    }

    @Test
    public void dataDirWvTervalidasiAudit3649() throws Exception {
        // Audit 3649: folder aman dipakai apa adanya
        // (dirapikan), folder tak aman/kosong jatuh ke
        // bawaan yang sama dengan pemasang.
        assertEquals("/storage/emulated/0/vaultwarden",
                Updater.dataDirWvTervalidasi(
                        "  /storage/emulated/0/vaultwarden  "));
        String bawaan = ServerService.dataDirBawaanSegar();
        assertEquals(bawaan,
                Updater.dataDirWvTervalidasi("/system/vaultwarden"));
        assertEquals(bawaan, Updater.dataDirWvTervalidasi(""));
        assertEquals(bawaan, Updater.dataDirWvTervalidasi(null));
        assertEquals(bawaan,
                Updater.dataDirWvTervalidasi("relatif/vaultwarden"));
        // Audit 3723: symlink induk ke folder terlarang
        // jatuh ke bawaan (kanonis tak aman). Target
        // /proc ada di host CI maupun Android - /system
        // tak ada di host, symlink menggantungnya tak
        // terkanonisasi dan uji salah vonis.
        java.io.File induk = java.io.File.createTempFile(
                "wvlink", "");
        induk.delete();
        induk.mkdirs();
        try {
            java.nio.file.Path tautan = new java.io.File(
                    induk, "data").toPath();
            java.nio.file.Files.createSymbolicLink(tautan,
                    new java.io.File("/proc").toPath());
            assertEquals(bawaan, Updater.dataDirWvTervalidasi(
                    tautan.toString() + "/vaultwarden"));
        } finally {
            new java.io.File(induk, "data").delete();
            induk.delete();
        }
    }

    @Test
    public void sidikMelebihiBatasAudit3641() {
        // Audit 3641: tepat di batas masih lolos.
        // Audit 3648: batas per berkas kini 300 MB selaras
        // unzip - aset tunggal 70 MB sah tersidik.
        assertFalse(Updater.sidikMelebihiBatas(20000, 20000,
                300L * 1024 * 1024, 300L * 1024 * 1024));
        assertFalse(Updater.sidikMelebihiBatas(1, 1,
                70L * 1024 * 1024, 70L * 1024 * 1024));
        // Audit 3641: direktori kosong berlebih ditolak
        // walau berkas dan byte kecil.
        assertTrue(Updater.sidikMelebihiBatas(2, 20001, 0, 0));
        assertTrue(Updater.sidikMelebihiBatas(20001, 0, 0, 0));
        assertTrue(Updater.sidikMelebihiBatas(1, 1,
                300L * 1024 * 1024 + 1, 0));
        assertTrue(Updater.sidikMelebihiBatas(1, 1, 0,
                300L * 1024 * 1024 + 1));
        assertFalse(Updater.sidikMelebihiBatas(3, 2, 10, 30));
    }

    @Test
    public void wvPayloadBolehSajiAudit3627() throws Exception {
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("wv-saji").toFile();
        try {
            java.io.File aset = new java.io.File(dir, "assets");
            assertTrue(aset.mkdirs());
            java.nio.file.Files.write(new java.io.File(dir, "index.html")
                    .toPath(), "<html/>".getBytes(StandardCharsets.UTF_8));
            java.io.File ver = new java.io.File(dir, "vw-version.json");
            java.nio.file.Files.write(ver.toPath(),
                    "{\"version\": \"1.37.3\"}"
                            .getBytes(StandardCharsets.UTF_8));
            java.io.File js = new java.io.File(aset, "app.js");
            java.nio.file.Files.write(js.toPath(),
                    "asli".getBytes(StandardCharsets.UTF_8));
            String sidik = Updater.sidikPayloadWv(dir);
            assertTrue(Updater.wvPayloadBolehSaji(dir, sidik));
            assertFalse(Updater.wvPayloadBolehSaji(dir, ""));
            assertFalse(Updater.wvPayloadBolehSaji(dir, null));
            java.nio.file.Files.write(js.toPath(),
                    "diubah".getBytes(StandardCharsets.UTF_8));
            assertFalse(Updater.wvPayloadBolehSaji(dir, sidik));
            java.nio.file.Files.write(js.toPath(),
                    "asli".getBytes(StandardCharsets.UTF_8));
            assertTrue(ver.delete());
            assertFalse(Updater.wvPayloadBolehSaji(dir, sidik));
        } finally {
            Updater.deleteRecursive(dir);
        }
    }

    @Test
    public void sidikPayloadSeluruhPohonAudit3568() throws Exception {
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("wv-sidik").toFile();
        try {
            java.io.File aset = new java.io.File(dir, "assets");
            assertTrue(aset.mkdirs());
            java.nio.file.Files.write(new java.io.File(dir, "index.html")
                    .toPath(), "<html/>".getBytes(StandardCharsets.UTF_8));
            java.nio.file.Files.write(
                    new java.io.File(dir, "vw-version.json").toPath(),
                    "{}".getBytes(StandardCharsets.UTF_8));
            java.io.File js = new java.io.File(aset, "app.js");
            java.nio.file.Files.write(js.toPath(),
                    "asli".getBytes(StandardCharsets.UTF_8));
            String sidik = Updater.sidikPayloadWv(dir);
            assertTrue(sidik != null && sidik.length() == 64);
            // Audit 3568: mengubah aset JS mengubah sidik.
            java.nio.file.Files.write(js.toPath(),
                    "diubah".getBytes(StandardCharsets.UTF_8));
            assertFalse(sidik.equals(Updater.sidikPayloadWv(dir)));
            // Audit 3568: berkas tambahan pun mengubah sidik.
            java.nio.file.Files.write(js.toPath(),
                    "asli".getBytes(StandardCharsets.UTF_8));
            assertEquals(sidik, Updater.sidikPayloadWv(dir));
            java.nio.file.Files.write(new java.io.File(aset, "baru.css")
                    .toPath(), "x".getBytes(StandardCharsets.UTF_8));
            assertFalse(sidik.equals(Updater.sidikPayloadWv(dir)));
            // Audit 3699: direktori kosong ikut mengubah
            // sidik, dan menghapusnya memulihkan sidik.
            assertTrue(new java.io.File(aset, "baru.css").delete());
            assertEquals(sidik, Updater.sidikPayloadWv(dir));
            java.io.File kosong = new java.io.File(dir, "kosong");
            assertTrue(kosong.mkdirs());
            assertFalse(sidik.equals(Updater.sidikPayloadWv(dir)));
            assertTrue(kosong.delete());
            assertEquals(sidik, Updater.sidikPayloadWv(dir));
            // Audit 3699: izin eksekusi berkas ikut disidik.
            boolean xSemula = js.canExecute();
            assertTrue(js.setExecutable(!xSemula));
            assertFalse(sidik.equals(Updater.sidikPayloadWv(dir)));
            assertTrue(js.setExecutable(xSemula));
            assertEquals(sidik, Updater.sidikPayloadWv(dir));
        } finally {
            Updater.deleteRecursive(dir);
        }
    }

    @Test
    public void webVaultOtomatisPayloadBerubahAudit3568() {
        // Audit 3568: versi sama, payload berubah = unduh ulang.
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                "1.35.0", "1.35.0", false, true));
        assertFalse(Updater.webVaultOtomatisPerluUpdate(
                "1.35.0", "1.35.0", false, false));
        // Audit 3643: di atas target pun diperbaiki (ke
        // versi terpasang), bukan dibiarkan berubah.
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                "1.36.0", "1.35.0", false, true));
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                "1.36.0", "1.35.0", true, true));
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                "1.35.0", null, false, true));
        assertFalse(Updater.webVaultOtomatisPerluUpdate(
                null, null, false, true));
        assertTrue(Updater.webVaultOtomatisPerluUpdate(
                null, "1.35.0", false, true));
    }

    @Test
    public void targetPerbaikanWvAudit3643() {
        // Audit 3643: berubah + di atas target = versi
        // terpasang; target tak terbaca pun terpasang.
        assertEquals("1.38.0", Updater.targetPerbaikanWv(
                "1.38.0", "1.37.5", false, true));
        assertEquals("1.38.0", Updater.targetPerbaikanWv(
                "v1.38.0", null, false, true));
        // Audit 3643: sama/di bawah target tetap target.
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "1.37.5", "1.37.5", false, true));
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "1.37.4", "1.37.5", false, true));
        // Audit 3643: pin dan payload utuh tak digeser.
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "1.38.0", "1.37.5", true, true));
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "1.38.0", "1.37.5", false, false));
        // Audit 3643: terpasang tak berformat sah tak
        // dijadikan target unduhan.
        assertEquals("1.37.5", Updater.targetPerbaikanWv(
                "rusak", "1.37.5", false, true));
        assertNull(Updater.targetPerbaikanWv(
                null, null, false, true));
        // Audit 3658: versi tanaman jauh di atas target
        // tak dijadikan target perbaikan; lompatan satu
        // mayor yang sah tetap diperbaiki ke versinya.
        assertEquals("1.37.6", Updater.targetPerbaikanWv(
                "9.9.9", "1.37.6", false, true));
        assertEquals("2.0.0", Updater.targetPerbaikanWv(
                "2.0.0", "1.37.6", false, true));
    }

    @Test
    public void acuanWvTepercayaAudit3658() {
        // Audit 3658: payload berubah - acuan penanda
        // pref, bukan versi disk tanaman.
        assertEquals("1.37.5",
                Updater.acuanTerpasangWvTepercaya(
                        true, "1.37.5", "9.9.9", true));
        assertEquals("",
                Updater.acuanTerpasangWvTepercaya(
                        true, "", "9.9.9", true));
        assertEquals("",
                Updater.acuanTerpasangWvTepercaya(
                        true, "rusak", "9.9.9", true));
        // Audit 3658: payload utuh - versi disk seperti
        // dulu; tanpa payload tak ada acuan.
        assertEquals("1.37.6",
                Updater.acuanTerpasangWvTepercaya(
                        true, "1.37.5", "1.37.6", false));
        assertEquals("",
                Updater.acuanTerpasangWvTepercaya(
                        false, "1.37.5", "1.37.6", true));
        // Audit 3658: masuk akal terhadap target.
        assertFalse(Updater.versiWvMasukAkalTerhadap(
                "9.9.9", "1.37.6"));
        assertTrue(Updater.versiWvMasukAkalTerhadap(
                "2.0.0", "1.37.6"));
        assertTrue(Updater.versiWvMasukAkalTerhadap(
                "1.38.0", "1.37.6"));
        assertTrue(Updater.versiWvMasukAkalTerhadap(
                "9.9.9", null));
    }

    @Test
    public void pesanMismatchKanalAudit3480() {
        // Audit 3480: mismatch kanal kedua terbukti
        // dibedakan dari tak terjangkau - pesan lemparan
        // shaDariRilis memuat penanda HASH_API_TAK_COCOK.
        assertTrue(Updater.pesanMismatchKanal(
                Updater.HASH_API_TAK_COCOK + " dengan hash .sha256 aset"));
        assertFalse(Updater.pesanMismatchKanal(
                "Verifikasi SHA-256 tidak bisa diambil dari release"));
        assertFalse(Updater.pesanMismatchKanal(null));
    }

    @Test
    public void versiKandidatTanpaPinAudit3479() {
        // Audit 3479: kandidat versi verifikasi tanpa
        // pin tanpa mengeksekusi binary - urutan
        // otoritatif tercatat-sidik, penanda, latest;
        // kosong/null dibuang, duplikat dilipat.
        assertEquals(java.util.Arrays.asList("1.37.3", "1.37.4"),
                Updater.versiKandidatTanpaPin("1.37.3", "1.37.4", "1.37.4"));
        assertEquals(java.util.Arrays.asList("1.37.4"),
                Updater.versiKandidatTanpaPin("", null, " 1.37.4 "));
        assertEquals(java.util.Collections.emptyList(),
                Updater.versiKandidatTanpaPin(null, "", "  "));
    }

    @Test
    public void detectVersionAudit3468() throws Exception {
        // Audit 3468: smoke test --version adalah
        // satu-satunya penjamin binary tanpa pin SHA -
        // sebelumnya 0 tes (grep detectVersion di
        // app/src/test = 0). Binary palsu = skrip shell
        // (cermin pola tes binaryUtuh yang memakai
        // berkas temp): keluaran versi benar -> versi
        // terdeteksi; keluaran sampah / tak bisa jalan /
        // tak bisa dieksekusi -> null (binary korup
        // ditolak, bukan lolos).
        java.io.File benar = berkasSkripVersi(
                "#!/bin/sh\necho 'vaultwarden 1.37.3'\n");
        java.io.File sampah = berkasSkripVersi(
                "#!/bin/sh\necho 'bukan versi sama sekali'\n");
        java.io.File gagal = berkasSkripVersi(
                "#!/bin/sh\nexit 3\n");
        // Audit 3661: mencetak versi lalu crash - versi
        // tak boleh dinilai sah.
        java.io.File crash = berkasSkripVersi(
                "#!/bin/sh\necho 'vaultwarden 1.37.3'\nexit 139\n");
        java.io.File takExe = java.io.File.createTempFile("binuji", ".bin");
        try {
            assertEquals("1.37.3", Updater.detectVersion(null, benar));
            assertNull(Updater.detectVersion(null, sampah));
            assertNull(Updater.detectVersion(null, gagal));
            assertNull(Updater.detectVersion(null, crash));
            assertNull(Updater.detectVersion(null, takExe));
            assertNull(Updater.detectVersion(null, null));
            assertNull(Updater.detectVersion(null,
                    new java.io.File("/tidak/ada/bin")));
        } finally {
            benar.delete();
            sampah.delete();
            gagal.delete();
            crash.delete();
            takExe.delete();
        }
    }

    private static java.io.File berkasSkripVersi(String isi) throws Exception {
        java.io.File f = java.io.File.createTempFile("binuji", ".sh");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            o.write(isi.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        f.setExecutable(true);
        return f;
    }

    @Test
    public void tagDanUrlApiRilisAudit3452() {
        // Audit 3452: tag rilis dibaca dari segmen /vX/
        // URL aset; URL tanpa versi (jalur latest) tak
        // punya tag -> ujung API latest. Ujung tags
        // dipakai shaRilisViaApi sebagai kanal kedua.
        assertEquals("v1.37.3", Updater.tagDariUrlAset(
                "https://github.com/tasirin1/tasirin-vaultwarden-host"
                        + "/releases/download/v1.37.3/vaultwarden-armeabi-v7a"));
        assertEquals("v1.37.3-beta.1", Updater.tagDariUrlAset(
                "https://github.com/tasirin1/tasirin-vaultwarden-host"
                        + "/releases/download/v1.37.3-beta.1/web-vault.zip"));
        assertNull(Updater.tagDariUrlAset(
                "https://github.com/tasirin1/tasirin-vaultwarden-host"
                        + "/releases/latest/download/vaultwarden-armeabi-v7a"));
        assertNull(Updater.tagDariUrlAset(null));
        assertEquals("https://api.github.com/repos/tasirin1/tasirin-vaultwarden-host"
                        + "/releases/tags/v1.37.3",
                Updater.urlApiRilis(
                        "https://github.com/tasirin1/tasirin-vaultwarden-host"
                                + "/releases/download/v1.37.3/vaultwarden-armeabi-v7a"));
        // Audit 3698: URL latest tanpa versi tak dinilai
        // lewat ujung latest yang bisa bergeser di tengah
        // verifikasi - kanal kedua dilewati, bukan mismatch.
        assertNull(Updater.urlApiRilis(
                "https://github.com/tasirin1/tasirin-vaultwarden-host"
                        + "/releases/latest/download/vaultwarden-armeabi-v7a"));
        assertNull(Updater.urlApiRilis(null));
    }

    @Test
    public void urlApiAsetDariRilisJsonAudit3452() {
        // Audit 3452: URL API aset .sha256 diambil dari
        // larik "assets" JSON rilis - nama aset yang
        // disebut di badan rilis ("body") diabaikan, dan
        // "url" uploader (sesudah "name") tak tertukar
        // dengan "url" API aset (sebelum "name").
        String json = "{\"tag_name\":\"v1.37.3\","
                + "\"body\":\"Catatan: \\\"name\\\":\\\"vaultwarden-1.37.3.sha256\\\""
                + " disebut di badan rilis.\","
                + "\"assets\":["
                + "{\"url\":\"https://api.github.com/repos/tasirin1/"
                + "tasirin-vaultwarden-host/releases/assets/111\","
                + "\"id\":111,\"name\":\"vaultwarden-1.37.3.sha256\","
                + "\"label\":\"\",\"state\":\"uploaded\","
                + "\"content_type\":\"text/plain\",\"size\":100,"
                + "\"download_count\":1,"
                + "\"browser_download_url\":\"https://github.com/x/"
                + "vaultwarden-1.37.3.sha256\","
                + "\"uploader\":{\"login\":\"tasirin1\","
                + "\"url\":\"https://api.github.com/users/1\"}},"
                + "{\"url\":\"https://api.github.com/repos/tasirin1/"
                + "tasirin-vaultwarden-host/releases/assets/222\","
                + "\"id\":222,\"name\":\"vaultwarden-armeabi-v7a\","
                + "\"label\":\"\",\"state\":\"uploaded\","
                + "\"content_type\":\"application/octet-stream\",\"size\":1000,"
                + "\"download_count\":2,"
                + "\"browser_download_url\":\"https://github.com/x/"
                + "vaultwarden-armeabi-v7a\","
                + "\"uploader\":{\"login\":\"tasirin1\","
                + "\"url\":\"https://api.github.com/users/1\"}}]}";
        assertEquals("https://api.github.com/repos/tasirin1/"
                        + "tasirin-vaultwarden-host/releases/assets/111",
                Updater.urlApiAsetDariRilisJson(json, "vaultwarden-1.37.3.sha256"));
        assertEquals("https://api.github.com/repos/tasirin1/"
                        + "tasirin-vaultwarden-host/releases/assets/222",
                Updater.urlApiAsetDariRilisJson(json, "vaultwarden-armeabi-v7a"));
        assertNull(Updater.urlApiAsetDariRilisJson(json, "tak-ada.zip.sha256"));
        assertNull(Updater.urlApiAsetDariRilisJson(json, ""));
        assertNull(Updater.urlApiAsetDariRilisJson(json, null));
        assertNull(Updater.urlApiAsetDariRilisJson(null,
                "vaultwarden-1.37.3.sha256"));
        assertNull(Updater.urlApiAsetDariRilisJson("{\"tag_name\":\"v1.0.0\"}",
                "vaultwarden-1.37.3.sha256"));
    }

    @Test
    public void urlApiAsetTerikatObjekDanTagAudit3721() {
        // Audit 3721: url objek SEBELUMNYA tak boleh
        // dipinjam objek target yang tak punya url.
        String pinjam = "{\"assets\":["
                + "{\"url\":\"https://api.github.com/repos/tasirin1/"
                + "tasirin-vaultwarden-host/releases/assets/999\","
                + "\"name\":\"lain.sha256\"},"
                + "{\"name\":\"a.sha256\"}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(pinjam, "a.sha256"));
        // Audit 3721: nama ganda = ambigu, ditolak.
        String ganda = "{\"assets\":["
                + "{\"url\":\"https://api.github.com/repos/tasirin1/"
                + "tasirin-vaultwarden-host/releases/assets/111\","
                + "\"name\":\"a.sha256\"},"
                + "{\"url\":\"https://api.github.com/repos/tasirin1/"
                + "tasirin-vaultwarden-host/releases/assets/222\","
                + "\"name\":\"a.sha256\"}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(ganda, "a.sha256"));
        // Audit 3721: browser_download_url rilis lama
        // Audit 3721: ditolak saat tag diketahui.
        String lama = "{\"assets\":[{\"url\":\"https://api.github.com/"
                + "repos/tasirin1/tasirin-vaultwarden-host/releases/"
                + "assets/111\",\"name\":\"a.sha256\","
                + "\"browser_download_url\":\"https://github.com/"
                + "tasirin1/tasirin-vaultwarden-host/releases/download/"
                + "v1.0.0/a.sha256\"}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(
                lama, "a.sha256", "v1.37.3"));
        assertTrue(Updater.urlApiAsetDariRilisJson(
                lama, "a.sha256", "v1.0.0") != null);
        // Audit 3721: url bersarang uploader tak dihitung.
        String sarang = "{\"assets\":[{\"name\":\"a.sha256\","
                + "\"uploader\":{\"url\":\"https://api.github.com/"
                + "repos/tasirin1/tasirin-vaultwarden-host/releases/"
                + "assets/111\"}}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(sarang, "a.sha256"));
    }

    @Test
    public void sentinelShaRilisShimAudit3700() {
        // Audit 3700: aset belum terbit dibedakan dari
        // offline (null) dan mismatch kanal.
        assertEquals(Updater.SHA_SHIM_BELUM_TERBIT,
                Updater.sentinelShaRilisShim(
                        "Verifikasi SHA-256 tidak bisa diambil"
                                + " (aset belum terbit di rilis)."));
        assertEquals(Updater.SHA_MISMATCH_KANAL,
                Updater.sentinelShaRilisShim(
                        Updater.HASH_API_TAK_COCOK + " x"));
        assertNull(Updater.sentinelShaRilisShim(
                "gangguan jaringan/rate-limit"));
        assertNull(Updater.sentinelShaRilisShim(null));
        // Audit 3700: jeda cek yang dipakai shim sama
        // dengan binary (15 menit).
        long kini = 1_700_000_000_000L;
        assertTrue(Updater.dalamJedaCek(kini - 60_000L, kini));
        assertFalse(Updater.dalamJedaCek(
                kini - Updater.JEDA_CEK_GANGGUAN_MS, kini));
    }

    @Test
    public void cacheTerbitMasihSegarAudit3701() {
        // Audit 3701: hasil terbaca segar selamanya
        // (waktu terbit tak berubah), kegagalan hanya
        // 15 menit.
        assertTrue(Updater.cacheTerbitMasihSegar(
                1_700_000_000_000L, 1000L, Long.MAX_VALUE / 2));
        assertTrue(Updater.cacheTerbitMasihSegar(
                -1L, 1000L, 1000L + 60_000L));
        assertFalse(Updater.cacheTerbitMasihSegar(-1L, 1000L,
                1000L + Updater.CACHE_TERBIT_GAGAL_MS));
        assertFalse(Updater.cacheTerbitMasihSegar(-1L, 0L, 1000L));
        assertFalse(Updater.cacheTerbitMasihSegar(-1L, 2000L, 1000L));
    }

    @Test
    public void deleteRecursiveDalamAudit3703() throws Exception {
        // Audit 3703: pohon bersarang sangat dalam
        // terhapus iteratif tanpa StackOverflowError.
        java.io.File dir = java.nio.file.Files
                .createTempDirectory("wv-dalam").toFile();
        StringBuilder jalur = new StringBuilder();
        for (int i = 0; i < 1200; i++) {
            jalur.append("a/");
        }
        java.io.File dalam = new java.io.File(dir, jalur.toString());
        assertTrue(dalam.mkdirs());
        java.nio.file.Files.write(
                new java.io.File(dalam, "index.html").toPath(),
                "x".getBytes(StandardCharsets.UTF_8));
        Updater.deleteRecursive(dir);
        assertFalse(dir.exists());
    }

    @Test
    public void hashDuaKanalCocokAudit3452() {
        // Audit 3452: hash API vs hash aset - sama
        // (tak peduli huruf/spasi) -> cocok; beda /
        // salah satu kosong -> tak cocok. Null API
        // (kanal tak terjangkau) dinilai tak cocok di
        // seam ini; pemanggil membedakannya lewat
        // null (lewati + catat) vs beda (tolak).
        String hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertTrue(Updater.hashDuaKanalCocok(hex, hex));
        assertTrue(Updater.hashDuaKanalCocok(
                "  " + hex.toUpperCase(java.util.Locale.US) + "  ", hex));
        assertFalse(Updater.hashDuaKanalCocok(
                "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                hex));
        assertFalse(Updater.hashDuaKanalCocok(null, hex));
        assertFalse(Updater.hashDuaKanalCocok(hex, null));
        assertFalse(Updater.hashDuaKanalCocok("", hex));
        assertFalse(Updater.hashDuaKanalCocok(hex, "   "));
    }

    @Test
    public void unduhanLewatBatasWaktu_batasTotal() {
        assertFalse(Updater.unduhanLewatBatasWaktu(1000, 2000, 5000));
        assertTrue(Updater.unduhanLewatBatasWaktu(1000, 7000, 5000));
        assertFalse(Updater.unduhanLewatBatasWaktu(0, 999999, 5000));
        assertFalse(Updater.unduhanLewatBatasWaktu(1000, 7000, 0));
    }

    @Test
    public void lewatiEntriZipWv_terhitungBatasDekompresi()
            throws Exception {
        // Audit 3720: entri dilewati diinflasi terhitung.
        java.io.ByteArrayOutputStream bos =
                new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zos =
                new java.util.zip.ZipOutputStream(bos)) {
            zos.putNextEntry(new java.util.zip.ZipEntry("../jahat"));
            zos.write(new byte[5000]);
            zos.closeEntry();
        }
        byte[] buf = new byte[1024];
        try (java.util.zip.ZipInputStream zis =
                new java.util.zip.ZipInputStream(
                        new java.io.ByteArrayInputStream(
                                bos.toByteArray()))) {
            zis.getNextEntry();
            assertEquals(5100L, Updater.lewatiEntriZipWv(
                    zis, buf, 100L, 1));
        }
        try (java.util.zip.ZipInputStream zis =
                new java.util.zip.ZipInputStream(
                        new java.io.ByteArrayInputStream(
                                bos.toByteArray()))) {
            zis.getNextEntry();
            try {
                Updater.lewatiEntriZipWv(zis, buf,
                        Util.BATAS_UNZIP_WEBVAULT - 100L, 1);
                org.junit.Assert.fail("batas dekompresi lolos");
            } catch (java.io.IOException e) {
                assertTrue(e.getMessage().contains(
                        "Ukuran unzip melebihi batas"));
            }
        }
    }

    @Test
    public void totalUkuranEntriZip_jumlahkanEntriAman() throws Exception {
        // Audit 1645: total = jumlah ukuran terdeklarasi
        // entri berkas yang lolos saringan nama; entri
        // direktori dan entri berbahaya tak dihitung.
        java.io.File f = java.io.File.createTempFile("wvzip", ".zip");
        try {
            try (java.util.zip.ZipOutputStream zos =
                    new java.util.zip.ZipOutputStream(
                            new java.io.FileOutputStream(f))) {
                zos.putNextEntry(new java.util.zip.ZipEntry("dir/"));
                zos.closeEntry();
                zos.putNextEntry(new java.util.zip.ZipEntry("dir/a.txt"));
                zos.write(new byte[100]);
                zos.closeEntry();
                zos.putNextEntry(new java.util.zip.ZipEntry("b.txt"));
                zos.write(new byte[250]);
                zos.closeEntry();
                zos.putNextEntry(new java.util.zip.ZipEntry("../jahat.txt"));
                zos.write(new byte[999]);
                zos.closeEntry();
            }
            long[] jumlah = {0};
            assertTrue(Updater.totalUkuranEntriZip(f, jumlah) == 350L);
            // Audit 3719: direktori + 2 berkas aman dihitung,
            // entri berbahaya tidak.
            assertTrue(jumlah[0] == 3L);
            assertTrue(Updater.totalUkuranEntriZip(
                    new java.io.File(f.getParent(), "tidak-ada.zip"),
                    null) == -1L);
        } finally {
            f.delete();
        }
    }

    @Test
    public void urlApiAsetBentukKetatAudit3557() {
        // Audit 3557: hanya URL repos/<owner>/<repo>/releases/
        // Audit 3557: assets/<id numerik> yang diterima; bentuk
        // Audit 3557: longgar/rekayasa berulang ditolak (null).
        String sah = "{\"assets\":[{\"url\":\"https://api.github.com/"
                + "repos/tasirin1/tasirin-vaultwarden-host/releases/"
                + "assets/111\",\"name\":\"a.sha256\"}]}";
        assertEquals("https://api.github.com/repos/tasirin1/"
                        + "tasirin-vaultwarden-host/releases/assets/111",
                Updater.urlApiAsetDariRilisJson(sah, "a.sha256"));
        String longgar = "{\"assets\":[{\"url\":\"https://api.github.com/"
                + "x/y/releases/assets/abc\",\"name\":\"a.sha256\"}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(longgar, "a.sha256"));
        // Audit 3606: owner/repo lain ditolak walau bentuk sah.
        String asing = "{\"assets\":[{\"url\":\"https://api.github.com/"
                + "repos/penyerang/repo/releases/assets/123\","
                + "\"name\":\"a.sha256\"}]}";
        assertNull(Updater.urlApiAsetDariRilisJson(asing, "a.sha256"));
        // Audit 3704: kapitalisasi owner/repo beda tetap
        // sah; owner/repo lain terdeteksi pola tak cocok
        // (rename), bukan tak terjangkau diam-diam.
        String kapital = "{\"assets\":[{\"url\":\"https://api.github.com/"
                + "repos/Tasirin1/Tasirin-Vaultwarden-Host/releases/"
                + "assets/111\",\"name\":\"a.sha256\"}]}";
        assertTrue(Updater.urlApiAsetDariRilisJson(
                kapital, "a.sha256") != null);
        assertFalse(Updater.urlApiAsetPolaTakCocok(
                kapital, "a.sha256"));
        assertTrue(Updater.urlApiAsetPolaTakCocok(
                asing, "a.sha256"));
        assertFalse(Updater.urlApiAsetPolaTakCocok(
                sah, "a.sha256"));
        assertFalse(Updater.urlApiAsetPolaTakCocok(
                sah, "tak-ada.sha256"));
        assertFalse(Updater.urlApiAsetPolaTakCocok(null, "a.sha256"));
        StringBuilder jahat = new StringBuilder("{\"assets\":[{\"url\":\""
                + "https://api.github.com/");
        for (int i = 0; i < 2000; i++) {
            jahat.append("/releases/assets/");
        }
        jahat.append("\",\"name\":\"a.sha256\"}]}");
        assertNull(Updater.urlApiAsetDariRilisJson(
                jahat.toString(), "a.sha256"));
    }

    @Test
    public void rentang206SahHanyaRentangPenuhDariAwalDiminta() {
        assertTrue(Updater.rentang206Sah(
                "bytes 0-4095/4096", 0, 4096));
        assertTrue(Updater.rentang206Sah(
                "bytes 1024-4095/4096", 1024, 3072));
        assertFalse(Updater.rentang206Sah(null, 0, 4096));
        assertFalse(Updater.rentang206Sah(
                "bytes 1024-4095/4096", 0, 3072));
        assertFalse(Updater.rentang206Sah(
                "bytes 0-1023/4096", 0, 1024));
        assertFalse(Updater.rentang206Sah(
                "bytes 0-4095/4096", 0, 1024));
    }

    @Test
    public void cacheVersiBasiTerbatas() {
        long kini = 100L * 24L * 3600L * 1000L;
        assertTrue(Updater.cacheVersiMasihLayak("1.37.3",
                kini - Updater.BATAS_BASI_VERSI_MS, kini));
        assertFalse(Updater.cacheVersiMasihLayak("1.37.3",
                kini - Updater.BATAS_BASI_VERSI_MS - 1, kini));
        assertFalse(Updater.cacheVersiMasihLayak(null, kini, kini));
        assertFalse(Updater.cacheVersiMasihLayak("", kini, kini));
    }

    @Test
    public void sidikWvGagalBerjeda() {
        long kini = 100_000_000L;
        assertFalse(Updater.sidikWvGagalDalamJeda(0, kini));
        assertTrue(Updater.sidikWvGagalDalamJeda(kini - 1000, kini));
        assertFalse(Updater.sidikWvGagalDalamJeda(
                kini - Updater.JEDA_SIDIK_WV_GAGAL_MS, kini));
        assertFalse(Updater.sidikWvGagalDalamJeda(
                kini + Updater.JEDA_SIDIK_WV_GAGAL_MS + 1, kini));
    }

    @Test
    public void stempelMasaDepanJauhTakMengunciShimDanFallback() {
        long kini = 100_000_000L;
        assertTrue(Updater.shimPerluCekBerkala(
                kini + Updater.JEDA_CEK_SHIM_MS + 1, kini));
        assertFalse(Updater.fallbackBinaryBerlaku("1.34.3", "1.34.3",
                kini + Updater.WV_FALLBACK_TUNDA_MS + 1, kini));
    }
}
