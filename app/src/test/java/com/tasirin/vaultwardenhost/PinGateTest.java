package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PinGateTest {

    @Test
    public void catatanHasilBaru_cocokBerartiBersihkan() {
        assertNull(PinGate.catatanHasilBaru(3, true, 1000L, 500L));
    }

    @Test
    public void catatanHasilBaru_gagalDariHitunganBaru() {
        long[] h = PinGate.catatanHasilBaru(0, false, 10_000L, 2_000L);
        assertEquals(1L, h[0]);
        assertEquals(PinCrypto.kunciBerikutnyaMs(1, 10_000L), h[1]);
        assertEquals(PinCrypto.kunciElapsedBerikutnyaMs(1, 2_000L), h[2]);
    }

    @Test
    public void catatanHasilBaru_plafonGagalDijaga() {
        long[] h = PinGate.catatanHasilBaru(10_000, false, 0L, 0L);
        assertEquals(10_000L, h[0]);
    }

    @Test
    public void catatHasilKonteksNullAman() {
        PinGate.catatHasil(null, true, 0L);
        PinGate.catatHasil(null, false, 0L);
    }

    @Test
    public void pinMatiTidakMembukaLayar() {
        assertEquals(PinGate.KUNCI_MATI,
                PinGate.putusKunci(false, false, "pbkdf2"));

        assertEquals(PinGate.KUNCI_MATI,
                PinGate.putusKunci(false, true, ""));
    }

    @Test
    public void graceMencegahPinUlang() {
        assertEquals(PinGate.KUNCI_GRACE,
                PinGate.putusKunci(true, true, "pbkdf2"));

        assertEquals(PinGate.KUNCI_GRACE,
                PinGate.putusKunci(true, true, null));
    }

    @Test
    public void hashHilangMemaksaPerbaikan() {
        assertEquals(PinGate.KUNCI_RUSAK, PinGate.putusKunci(true, false, null));
        assertEquals(PinGate.KUNCI_RUSAK, PinGate.putusKunci(true, false, ""));

        assertTrue(PinGate.wajibLayarPin(PinGate.KUNCI_RUSAK));
    }

    @Test
    public void wajibLayarPin_hanyaSaatTerkunci() {
        assertTrue(PinGate.wajibLayarPin(PinGate.KUNCI_BUKA));
        assertTrue(PinGate.wajibLayarPin(PinGate.KUNCI_RUSAK));
        assertFalse(PinGate.wajibLayarPin(PinGate.KUNCI_MATI));
        assertFalse(PinGate.wajibLayarPin(PinGate.KUNCI_GRACE));
    }

    @Test
    public void gagalBerikutnyaTerpagar() {
        // Audit 2803: plafon 10_000, tak pernah meluap.
        org.junit.Assert.assertEquals(1, PinGate.gagalBerikutnya(0));
        org.junit.Assert.assertEquals(10_000,
                PinGate.gagalBerikutnya(9_999));
        org.junit.Assert.assertEquals(10_000,
                PinGate.gagalBerikutnya(10_000));
        org.junit.Assert.assertEquals(10_000,
                PinGate.gagalBerikutnya(Integer.MAX_VALUE));
    }

    @Test
    public void pinAktifTanpaGraceMembukaLayar() {
        assertEquals(PinGate.KUNCI_BUKA,
                PinGate.putusKunci(true, false, "pbkdf2"));
    }

    @Test
    public void bolehUbahPinTanpaLamaAudit3447() {
        // Audit 3447: grace saja tak pernah cukup -
        // pemegang HP dalam 30 detik sesudah buka tetap
        // wajib memasukkan PIN lama untuk matikan/ganti.
        assertFalse(PinGate.bolehUbahPinTanpaLama(true, true, false));
        assertFalse(PinGate.bolehUbahPinTanpaLama(true, false, false));
        assertTrue(PinGate.bolehUbahPinTanpaLama(true, true, true));
        assertTrue(PinGate.bolehUbahPinTanpaLama(true, false, true));
        // Audit 3447: PIN memang mati - tak ada PIN
        // lama untuk diverifikasi.
        assertTrue(PinGate.bolehUbahPinTanpaLama(false, true, false));
        assertTrue(PinGate.bolehUbahPinTanpaLama(false, false, false));
        // Audit 3665: OK dialog ganti PIN sesudah TTL
        // otorisasi habis - grace PIN masuk saja tak
        // meloloskan, walau dialognya tampil sah dulu.
        assertFalse(PinGate.bolehUbahPinTanpaLama(true, true,
                PinGate.otorisasiPinLamaBerlaku(true, 1000L,
                        1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS)));
        assertTrue(PinGate.bolehUbahPinTanpaLama(true, true,
                PinGate.otorisasiPinLamaBerlaku(true, 1000L,
                        1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS - 1)));
    }

    @Test
    public void bolehSalinTokenTanpaPinAudit3447() {
        // Audit 3447 (tindak lanjut): tabel kebenaran
        // yang sama seperti ubah PIN - grace saja tak
        // pernah cukup untuk menyalin token admin/bot;
        // tombol salin menyalin getText() apa adanya,
        // jadi tanpa gerbang ini token bocor dalam grace.
        assertFalse(PinGate.bolehSalinTokenTanpaPin(true, true, false));
        assertFalse(PinGate.bolehSalinTokenTanpaPin(true, false, false));
        assertTrue(PinGate.bolehSalinTokenTanpaPin(true, true, true));
        assertTrue(PinGate.bolehSalinTokenTanpaPin(true, false, true));
        // Audit 3447 (tindak lanjut): PIN memang mati -
        // tak ada PIN lama untuk diverifikasi.
        assertTrue(PinGate.bolehSalinTokenTanpaPin(false, true, false));
        assertTrue(PinGate.bolehSalinTokenTanpaPin(false, false, false));
    }

    @Test
    public void bolehAksesRahasiaTanpaPinAudit3481() {
        // Audit 3481: tampil/ganti field rahasia tak
        // boleh bersandar grace; PIN aktif wajib sesi
        // terbuka lewat PIN lama, PIN mati bebas.
        assertFalse(PinGate.bolehAksesRahasiaTanpaPin(true, true, false));
        assertFalse(PinGate.bolehAksesRahasiaTanpaPin(true, false, false));
        assertTrue(PinGate.bolehAksesRahasiaTanpaPin(true, true, true));
        assertTrue(PinGate.bolehAksesRahasiaTanpaPin(false, false, false));
        // Audit 3667: aksi destruktif memakai sesi yang
        // sama - grace saja tak meloloskan, sesi PIN
        // lama dalam TTL meloloskan, PIN mati bebas.
        assertFalse(PinGate.bolehAksesRahasiaTanpaPin(true, true,
                PinGate.otorisasiPinLamaBerlaku(true, 1000L,
                        1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS)));
        assertTrue(PinGate.bolehAksesRahasiaTanpaPin(true, true,
                PinGate.otorisasiPinLamaBerlaku(true, 1000L,
                        1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS - 1)));
    }
    @org.junit.Test
    public void otorisasiPinLamaBerlakuAudit3496() {
        org.junit.Assert.assertTrue(
                PinGate.otorisasiPinLamaBerlaku(true, 1000L, 1000L));
        org.junit.Assert.assertTrue(PinGate.otorisasiPinLamaBerlaku(
                true, 1000L, 1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS - 1));
        org.junit.Assert.assertFalse(PinGate.otorisasiPinLamaBerlaku(
                true, 1000L, 1000L + PinGate.TTL_OTORISASI_PIN_LAMA_MS));
        org.junit.Assert.assertFalse(
                PinGate.otorisasiPinLamaBerlaku(false, 1000L, 1000L));
        org.junit.Assert.assertFalse(
                PinGate.otorisasiPinLamaBerlaku(true, 0L, 1000L));
        org.junit.Assert.assertFalse(
                PinGate.otorisasiPinLamaBerlaku(true, 2000L, 1000L));
    }

    @Test
    @Test
    public void perluLayarPinSaatGalatAudit3732() {
        // Audit 3732: galat cek = layar PIN dianggap perlu.
        assertTrue(PinGate.perluLayarPinSaatGalat());
    }

    @Test
    public void commitGagalPerluCatatanAudit3552() {
        // Audit 3552: commit() gagal wajib dicatat, berhasil
        // Audit 3552: tak perlu catatan.
        assertTrue(PinGate.commitGagalPerluCatatan(false));
        assertFalse(PinGate.commitGagalPerluCatatan(true));
    }
}
