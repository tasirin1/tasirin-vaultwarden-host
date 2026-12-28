package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoUpdateTest {



    @Test
    public void perluKabarRestartManualAudit3493() {
        // Audit 3493: terpasang + jalan + auto-restart mati.
        assertTrue(AutoUpdate.perluKabarRestartManual(true, true, false));
        assertFalse(AutoUpdate.perluKabarRestartManual(true, true, true));
        assertFalse(AutoUpdate.perluKabarRestartManual(true, false, false));
        assertFalse(AutoUpdate.perluKabarRestartManual(false, true, false));
    }

    @Test
    public void pemicuCekBerkalaDstAudit3709() {
        // Audit 3709: menyeberangi spring-forward DST,
        // pemicu berikutnya tetap 01.00 lokal (selang 23
        // jam), bukan fase 24 jam ms yang bergeser ke
        // 02.00 lokal.
        java.util.TimeZone ny =
                java.util.TimeZone.getTimeZone("America/New_York");
        java.util.Calendar c = java.util.Calendar.getInstance(ny);
        c.set(2026, java.util.Calendar.MARCH, 7, 2, 0, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long kini = c.getTimeInMillis();
        long pemicu = AutoUpdate.pemicuCekBerkalaBerikut(kini, ny);
        java.util.Calendar p = java.util.Calendar.getInstance(ny);
        p.setTimeInMillis(pemicu);
        org.junit.Assert.assertEquals(8,
                p.get(java.util.Calendar.DAY_OF_MONTH));
        org.junit.Assert.assertEquals(1,
                p.get(java.util.Calendar.HOUR_OF_DAY));
        org.junit.Assert.assertEquals(23L * 3600_000L, pemicu - kini);
        // Audit 3709: jendela alarm berbatas dini hari.
        assertTrue(AutoUpdate.JENDELA_ALARM_CEK_MS > 0);
        assertTrue(AutoUpdate.JENDELA_ALARM_CEK_MS
                <= 2L * 3600_000L);
    }

    @Test
    public void jaringanTanpaKuotaLayakAudit3708() {
        // Audit 3708: hanya internet tervalidasi non-VPN
        // non-metered yang layak unduh otomatis.
        assertTrue(AutoUpdate.jaringanTanpaKuotaLayak(
                true, true, false, false));
        // Audit 3708: captive portal/tanpa uplink.
        assertFalse(AutoUpdate.jaringanTanpaKuotaLayak(
                true, false, false, false));
        assertFalse(AutoUpdate.jaringanTanpaKuotaLayak(
                false, false, false, false));
        assertFalse(AutoUpdate.jaringanTanpaKuotaLayak(
                true, true, true, false));
        assertFalse(AutoUpdate.jaringanTanpaKuotaLayak(
                true, true, false, true));
    }

    @Test
    public void restartTertundaAudit3707() {
        // Audit 3707: penanda versi jalan yang sama masih
        // perlu dicoba lagi; versi berubah = sudah restart
        // manual, penanda basi.
        assertTrue(AutoUpdate.restartTertundaMasihPerlu(
                "1.37.4", "1.37.4", true, true));
        assertFalse(AutoUpdate.restartTertundaMasihPerlu(
                "1.37.4", "1.37.5", true, true));
        assertTrue(AutoUpdate.restartTertundaMasihPerlu(
                "", "1.37.5", true, true));
        assertFalse(AutoUpdate.restartTertundaMasihPerlu(
                null, "1.37.4", true, true));
        assertFalse(AutoUpdate.restartTertundaMasihPerlu(
                "1.37.4", "1.37.4", false, true));
        assertFalse(AutoUpdate.restartTertundaMasihPerlu(
                "1.37.4", "1.37.4", true, false));
        // Audit 3707: tanpa pemasangan baru pun penanda
        // tertunda memicu restart putaran berikut.
        assertTrue(AutoUpdate.perluRestartUpdate(
                false, "1.37.4", "1.37.4", true, true));
        assertTrue(AutoUpdate.perluRestartUpdate(
                true, null, "1.37.4", true, true));
        assertFalse(AutoUpdate.perluRestartUpdate(
                false, null, "1.37.4", true, true));
        assertFalse(AutoUpdate.perluRestartUpdate(
                true, null, "1.37.4", false, true));
    }

    @Test
    public void perluHashPayloadWvAudit3706() {
        // Audit 3706: target + penanda kosong = hash sia-sia.
        assertFalse(AutoUpdate.perluHashPayloadWv(null, null, "", true));
        assertFalse(AutoUpdate.perluHashPayloadWv("", "", null, true));
        // Audit 3706: target terbaca atau penanda ada =
        // hasil hash bisa memicu perbaikan/unduhan.
        assertTrue(AutoUpdate.perluHashPayloadWv("1.37.5", null, "", true));
        assertTrue(AutoUpdate.perluHashPayloadWv(null, "1.37.5", "", true));
        assertTrue(AutoUpdate.perluHashPayloadWv(null, null, "1.37.5", true));
        // Audit 3706: backoff aktif = unduhan tak jalan,
        // hash dilewati walau target terbaca.
        assertFalse(AutoUpdate.perluHashPayloadWv("1.37.5", "1.37.4", "", false));
    }

    @Test
    public void jangkarSoakAudit3492() {
        long jam = 3600_000L;
        // Audit 3492: lompatan +23 jam tak boleh rebase.
        long selisih = AutoUpdate.selisihJangkarSoak(
                1_000_000L + 23 * jam, 1_000_000L, 5_000L, 5_000L);
        org.junit.Assert.assertEquals(23 * jam, selisih);
        assertFalse(AutoUpdate.jangkarSoakBolehRebase(selisih));
        // Audit 3492: konsisten kecil / jangkar tak sah boleh.
        assertTrue(AutoUpdate.jangkarSoakBolehRebase(60_000L));
        assertTrue(AutoUpdate.jangkarSoakBolehRebase(-60_000L));
        assertTrue(AutoUpdate.jangkarSoakBolehRebase(Long.MIN_VALUE));
        assertFalse(AutoUpdate.jangkarSoakBolehRebase(6 * 60_000L));
        // Audit 3492: jangkar tak sah selisihnya penanda.
        org.junit.Assert.assertEquals(Long.MIN_VALUE,
                AutoUpdate.selisihJangkarSoak(9, 0, 0, 9));
        org.junit.Assert.assertEquals(Long.MIN_VALUE,
                AutoUpdate.selisihJangkarSoak(9, 100, 999, 5));
        // Audit 3492: koreksi stabil 48 jam nyata matang,
        // Audit 3492: sebelumnya / selisih berubah belum.
        assertTrue(AutoUpdate.koreksiSoakMatang(23 * jam, 23 * jam,
                10_000L, 10_000L + AutoUpdate.SOAK_UPDATE_MS));
        assertFalse(AutoUpdate.koreksiSoakMatang(23 * jam, 23 * jam,
                10_000L, 10_000L + AutoUpdate.SOAK_UPDATE_MS - 1));
        assertFalse(AutoUpdate.koreksiSoakMatang(30 * jam, 23 * jam,
                10_000L, 10_000L + AutoUpdate.SOAK_UPDATE_MS));
        assertFalse(AutoUpdate.koreksiSoakMatang(23 * jam, 23 * jam,
                0L, AutoUpdate.SOAK_UPDATE_MS));
    }

    @Test
    public void batasWakelockCekAudit3491() {
        // Audit 3491: wakelock cukup untuk unduhan
        // Audit 3491: bermenit-menit tapi tetap berbatas.
        // Audit 3611: batas atas naik ke 150 menit mengikuti
        // anggaran unduh sah terburuk (binary + web-vault).
        // Audit 3652: shim ikut dihitung - batas atas kini
        // 210 menit (180 unduhan + checksum/probe/ekstrak).
        assertTrue(AutoUpdate.BATAS_WAKELOCK_CEK_MS >= 30L * 60 * 1000);
        assertTrue(AutoUpdate.BATAS_WAKELOCK_CEK_MS <= 210L * 60 * 1000);
    }

    @Test
    public void cekBerkalaAktifAudit3490() {
        // Audit 3490: alarm hidup bila salah satu sakelar
        // Audit 3490: menyala, mati hanya bila keduanya mati.
        assertTrue(AutoUpdate.cekBerkalaAktif(true, false));
        assertTrue(AutoUpdate.cekBerkalaAktif(false, true));
        assertTrue(AutoUpdate.cekBerkalaAktif(true, true));
        assertFalse(AutoUpdate.cekBerkalaAktif(false, false));
    }

    @Test
    public void pemicuCekBerkalaBerikutAudit3561() {
        // Audit 3561: fase tetap 01.00 - sebelum 01.00
        // pemicunya hari ini, sesudahnya besok; penjadwalan
        // ulang berulang tak pernah menggeser jatuh tempo.
        java.util.TimeZone utc = java.util.TimeZone.getTimeZone("UTC");
        java.util.Calendar c = java.util.Calendar.getInstance(utc);
        c.set(2026, java.util.Calendar.DECEMBER, 11, 0, 59, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long sebelum = c.getTimeInMillis();
        long pemicu = AutoUpdate.pemicuCekBerkalaBerikut(sebelum, utc);
        org.junit.Assert.assertEquals(60_000L, pemicu - sebelum);
        // Audit 3561: tepat 01.00 dan sesudahnya -> besok.
        org.junit.Assert.assertEquals(pemicu + 86_400_000L,
                AutoUpdate.pemicuCekBerkalaBerikut(pemicu, utc));
        org.junit.Assert.assertEquals(pemicu + 86_400_000L,
                AutoUpdate.pemicuCekBerkalaBerikut(
                        pemicu + 3_600_000L, utc));
        // Audit 3561: dipanggil berkali-kali hasil sama.
        org.junit.Assert.assertEquals(pemicu,
                AutoUpdate.pemicuCekBerkalaBerikut(sebelum - 3_600_000L, utc));
    }

    @Test
    public void kiniSoak_jagaLompatanJam() {
        // Audit 3041: tanpa jangkar -> jam dinding apa adanya.
        org.junit.Assert.assertEquals(5000,
                AutoUpdate.kiniSoak(5000, 0, 0, 999));
        long wallJ = 1_700_000_000_000L;
        // Audit 3041: jam dinding melompat +30 hari sesudah
        // jangkar; taksiran monotonik (+1 jam) yang menang.
        org.junit.Assert.assertEquals(wallJ + 3600000L,
                AutoUpdate.kiniSoak(wallJ + 30L * 24 * 3600000,
                        wallJ, 10000, 10000 + 3600000));
        // Audit 3041: jam dinding mundur -> nilai terkecil
        // (fail-closed, soak tertunda bukan terlewati).
        org.junit.Assert.assertEquals(wallJ - 3600000L,
                AutoUpdate.kiniSoak(wallJ - 3600000L,
                        wallJ, 10000, 10000 + 3600000));
        // Audit 3041: elapsed ter-reset (reboot) -> jam dinding.
        // Audit 3653: jam mundur sesudah reboot tetap
        // fail-closed memakai jam dinding yang lebih kecil.
        org.junit.Assert.assertEquals(777,
                AutoUpdate.kiniSoak(777, wallJ, 99999, 5));
        // Audit 3653: jam dimajukan 3 hari + reboot tak
        // mengalahkan soak - kini dibatasi jangkar+uptime.
        org.junit.Assert.assertEquals(wallJ + 5,
                AutoUpdate.kiniSoak(wallJ + 3L * 24 * 3600000,
                        wallJ, 99999, 5));
        assertFalse(AutoUpdate.soakTerlewati(wallJ,
                AutoUpdate.kiniSoak(wallJ + 3L * 24 * 3600000,
                        wallJ, 99999, 5)));
        // Audit 3653: rebase menulis nilai terbatas, bukan
        // jam melompat; tanpa jangkar lama jam apa adanya.
        org.junit.Assert.assertEquals(wallJ + 5,
                AutoUpdate.nilaiRebaseJangkarSoak(
                        wallJ + 3L * 24 * 3600000, wallJ, wallJ + 5));
        org.junit.Assert.assertEquals(5000,
                AutoUpdate.nilaiRebaseJangkarSoak(5000, 0, 5000));
    }

    @Test
    public void soakTerlewatiBatas48Jam() {
        // Audit 2792: batas soak + gagal-baca lolos.
        long terbit = 1_700_000_000_000L;
        org.junit.Assert.assertFalse(AutoUpdate.soakTerlewati(
                terbit, terbit + 47L * 3600 * 1000));
        org.junit.Assert.assertTrue(AutoUpdate.soakTerlewati(
                terbit, terbit + 48L * 3600 * 1000));
        org.junit.Assert.assertTrue(AutoUpdate.soakTerlewati(
                terbit, terbit + 72L * 3600 * 1000));
        // Audit 3610: tak terbaca = belum terlewati.
        org.junit.Assert.assertFalse(AutoUpdate.soakTerlewati(
                -1, terbit));
    }

    @Test
    public void pesanSoakDitundaAudit3696() {
        // Audit 3696: tak terbaca bukan "belum 48 jam";
        // pin prerelease dapat saran versi stabil.
        String takTerbaca = AutoUpdate.pesanSoakDitunda(
                "web-vault", "1.37.5-beta", -1L);
        org.junit.Assert.assertTrue(
                takTerbaca.contains("tak terbaca"));
        org.junit.Assert.assertTrue(
                takTerbaca.contains("coba v1.37.5"));
        org.junit.Assert.assertFalse(
                takTerbaca.contains("belum berumur 48 jam"));
        String belumMatang = AutoUpdate.pesanSoakDitunda(
                "binary", "1.37.5", 1_700_000_000_000L);
        org.junit.Assert.assertTrue(
                belumMatang.contains("belum berumur 48 jam"));
        // Audit 3696: fail-closed tak berubah.
        org.junit.Assert.assertFalse(
                AutoUpdate.soakTerlewati(-1L, Long.MAX_VALUE / 2));
    }

    @Test
    public void soakDilewatiPerbaikanPayloadAudit3656() {
        // Audit 3656: payload berubah + target versi sama
        // dengan terpasang = perbaikan, soak dilewati.
        org.junit.Assert.assertTrue(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, "1.37.6", "1.37.6"));
        org.junit.Assert.assertTrue(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, "v1.37.6", "1.37.6"));
        // Audit 3656: payload utuh tetap soak; target rilis
        // segar versi lain tetap soak walau payload berubah.
        org.junit.Assert.assertFalse(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        false, "1.37.6", "1.37.6"));
        org.junit.Assert.assertFalse(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, "1.37.5", "1.37.6"));
        org.junit.Assert.assertFalse(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, "1.37.6-beta", "1.37.6"));
        org.junit.Assert.assertFalse(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, null, "1.37.6"));
        org.junit.Assert.assertFalse(
                AutoUpdate.soakDilewatiPerbaikanPayload(
                        true, "1.37.6", null));
    }

    @Test
    public void cekBerkalaAktifMengikutiSakelar() {
        // Audit 2858: alarm cek harian hanya hidup bila
        // salah satu auto-update menyala.
        org.junit.Assert.assertTrue(AutoUpdate.cekBerkalaAktif(true, false));
        org.junit.Assert.assertTrue(AutoUpdate.cekBerkalaAktif(false, true));
        org.junit.Assert.assertTrue(AutoUpdate.cekBerkalaAktif(true, true));
        org.junit.Assert.assertFalse(AutoUpdate.cekBerkalaAktif(false, false));
    }

    @Test
    public void notifikasiBisaTampilAudit3527() {
        // Audit 3527: kanal mati (importance 0) / aplikasi
        // mati / izin ditolak = tak tampil; tak terbaca lolos.
        assertTrue(AutoUpdate.notifikasiBisaTampil(true, true, 3));
        assertTrue(AutoUpdate.notifikasiBisaTampil(true, true, -1));
        assertFalse(AutoUpdate.notifikasiBisaTampil(true, true, 0));
        assertFalse(AutoUpdate.notifikasiBisaTampil(true, false, 3));
        assertFalse(AutoUpdate.notifikasiBisaTampil(false, true, 3));
    }

    @Test
    public void batasWakelockCekAudit3611() {
        // Audit 3611: menutup anggaran unduh sah terburuk.
        org.junit.Assert.assertTrue(
                AutoUpdate.BATAS_WAKELOCK_CEK_MS >= 130L * 60 * 1000);
        // Audit 3652: binary + shim + web-vault masing-
        // masing 3x20 menit = 180 menit wajib tertutup.
        org.junit.Assert.assertTrue(
                AutoUpdate.BATAS_WAKELOCK_CEK_MS > 180L * 60 * 1000);
    }

    @Test
    public void penundaanMeteredAudit3605() {
        // Audit 3605: pesan produksi penjaga tanpa-kuota.
        org.junit.Assert.assertTrue(AutoUpdate.penundaanMetered(
                "Unduhan otomatis binary ditunda: jaringan berubah metered"
                        + " (kuota) - dilanjutkan saat tanpa kuota."));
        org.junit.Assert.assertFalse(AutoUpdate.penundaanMetered(
                "Unduhan gagal (HTTP 503)."));
        org.junit.Assert.assertFalse(AutoUpdate.penundaanMetered(null));
    }

    @org.junit.Test
    public void hasilUpdateTertunda_kenaliTigaBentukProduksi() {
        // Audit 2862.
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Cek pembaruan tertunda (jaringan GitHub terganggu); binary"
                        + " rilis sebelumnya tetap dipakai."));
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Cek pembaruan terganggu jaringan; binary rilis sebelumnya"
                        + " tetap dipakai."));
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Build Android v1.37.5 belum tersedia; binary rilis"
                        + " sebelumnya tetap dipakai."));
        assertFalse(AutoUpdate.hasilUpdateTertunda("Sudah versi terbaru."));
        assertFalse(AutoUpdate.hasilUpdateTertunda(null));
    }

    @Test
    public void hasilUpdateTertunda_kenaliBentukWebVault() {
        // Audit 3149: tiga bentuk web-vault yang sama
        // dengan binary - dulu tak dikenali.
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Cek web vault tertunda (jaringan GitHub terganggu);"
                        + " versi terpasang tetap dipakai."));
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Cek web vault terganggu jaringan; versi terpasang tetap"
                        + " dipakai (dicek ulang nanti)."));
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Web vault v1.37.5 belum tersedia; versi terpasang"
                        + " tetap dipakai (dicek ulang saat aplikasi dibuka lagi)."));
        assertFalse(AutoUpdate.hasilUpdateTertunda(
                "Web vault sudah versi terbaru: v1.37.5"));
        // Audit 3526: dua bentuk latest tak terbaca.
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Web vault v1.37.5 terpasang; cek versi terbaru gagal"
                        + " (koneksi/rate-limit). Coba lagi nanti."));
        assertTrue(AutoUpdate.hasilUpdateTertunda(
                "Web vault terpasang (versi tak dikenal); cek versi"
                        + " terbaru gagal (koneksi/rate-limit)."
                        + " Coba lagi nanti agar hemat kuota."));
    }

    @Test
    public void lewatiBilaBaruGagal() {
        long sekarang = 10_000_000L;
        assertTrue(AutoUpdate.bolehLewatiCobaLagi(sekarang - 1000, sekarang));
    }

    @Test
    public void cobaLagiBilaJedaTerlampaui() {
        long sekarang = 10_000_000L;
        assertFalse(AutoUpdate.bolehLewatiCobaLagi(
                sekarang - ServerService.TUNDA_ULANG_UNDUH_MS - 1, sekarang));
    }

    @Test
    public void lewatiBilaBaruGagalWalauTanpaCache() {
        long sekarang = 10_000_000L;
        // Audit 2863: tanpa cache pun backoff berlaku.
        assertTrue(AutoUpdate.bolehLewatiCobaLagi(sekarang - 1000, sekarang));
        assertFalse(AutoUpdate.bolehLewatiCobaLagi(0, sekarang));
    }

    @Test
    public void tawarkanBaruSekaliPerVersi() {
        assertTrue(AutoUpdate.tawarkanBaru("", "1.37.4"));
        assertFalse(AutoUpdate.tawarkanBaru("1.37.4", "1.37.4"));
        assertFalse(AutoUpdate.tawarkanBaru("v1.37.4", "1.37.4"));
        assertTrue(AutoUpdate.tawarkanBaru("1.37.3", "1.37.4"));
    }

    @Test
    public void catatPenandaPengumumanSesudahDicobaTanpaGerbangNotifikasi() {
        assertTrue(AutoUpdate.catatPenandaPengumuman("", "1.37.4", true));
        assertTrue(AutoUpdate.catatPenandaPengumuman("1.37.3", "1.37.4", true));
        assertFalse(AutoUpdate.catatPenandaPengumuman("1.37.4", "1.37.4", true));
        assertFalse(AutoUpdate.catatPenandaPengumuman("v1.37.4", "1.37.4", true));
        assertFalse(AutoUpdate.catatPenandaPengumuman("", "1.37.4", false));
    }

    @Test
    public void tetapCobaBilaBelumPernahGagal() {
        // Audit 2863: tanda tangan menyusut (syarat cache
        // >= 1 MB dibuang) - belum pernah gagal berarti
        // stempel 0, dan lewati-coba-lagi selalu false.
        assertFalse(AutoUpdate.bolehLewatiCobaLagi(0, 10_000_000L));
    }

    @Test
    public void pendingUpdateBasiBilaTerpasangSudahMencapaiTarget() {
        assertTrue(AutoUpdate.pendingUpdateBasi("1.37.5", "1.37.5"));
        assertTrue(AutoUpdate.pendingUpdateBasi("1.37.6", "1.37.5"));
        assertFalse(AutoUpdate.pendingUpdateBasi("1.37.4", "1.37.5"));
        assertFalse(AutoUpdate.pendingUpdateBasi("1.37.5-beta", "1.37.5"));
        assertFalse(AutoUpdate.pendingUpdateBasi(null, "1.37.5"));
        assertFalse(AutoUpdate.pendingUpdateBasi("1.37.5", null));
    }
}
