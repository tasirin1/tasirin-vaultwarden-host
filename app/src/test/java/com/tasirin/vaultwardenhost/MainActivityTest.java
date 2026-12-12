package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MainActivityTest {

    @Test
    public void perluMintaIzinNotif_hanyaApi33BelumDanSekali() {
        assertTrue(MainActivity.perluMintaIzinNotif(33, false, false));
        assertTrue(MainActivity.perluMintaIzinNotif(34, false, false));
        assertFalse(MainActivity.perluMintaIzinNotif(32, false, false));
        assertFalse(MainActivity.perluMintaIzinNotif(28, false, false));
        assertFalse(MainActivity.perluMintaIzinNotif(34, true, false));
        assertFalse(MainActivity.perluMintaIzinNotif(34, false, true));
    }

    @Test
    public void indeksTakPekaAscii() {
        assertEquals(4, MainActivity.indeksTakPekaRentang("tls ERROR sini", 0, 14, "error"));
        assertEquals(-1, MainActivity.indeksTakPekaRentang("log bersih", 0, 10, "error"));
        assertEquals(-1, MainActivity.indeksTakPekaRentang("ab", 0, 2, "abc"));
        assertEquals(-1, MainActivity.indeksTakPekaRentang("tls error", 0, 4, "error"));
    }

    @Test
    public void muatKataRentangHormatiBatasRentang() {
        String teks = "baris bersih\ntls ERROR gagal\nawas deprecated\n";
        String[] galat = {"error", "gagal"};
        assertTrue(MainActivity.muatKataRentang(teks, 13, 27, galat));
        assertFalse(MainActivity.muatKataRentang(teks, 0, 12, galat));
        assertTrue(MainActivity.muatKataRentang("tls error", 0, 9, galat));
        assertFalse(MainActivity.muatKataRentang("log bersih", 0, 10, galat));
    }

    private static String ulang(char c, int n) {
        char[] a = new char[n];
        java.util.Arrays.fill(a, c);
        return new String(a);
    }

    @Test
    public void pratinjauLogTakMemotongBaris() {

        String kecil = "a\nbb\nccc\n";
        assertEquals(kecil.length(),
                MainActivity.ujungBarisUtuh(kecil, 0, 8192, kecil.length()));

        String banyak = "baris-1\nbaris-2\nbaris-3\n";
        assertEquals(8, MainActivity.ujungBarisUtuh(banyak, 0, 9, banyak.length()));
        assertEquals(8, MainActivity.ujungBarisUtuh(banyak, 0, 7, banyak.length()));

        String raksasa = ulang('x', 9000) + "\nbaris\n";
        assertEquals(-1, MainActivity.ujungBarisUtuh(raksasa, 0, 8192, raksasa.length()));

        assertEquals(9001,
                MainActivity.awalBarisSetelah(raksasa, 8193, raksasa.length()));

        assertEquals(9000, MainActivity.awalBarisSetelah(ulang('x', 9000), 8193, 9000));

        assertEquals(0, MainActivity.awalBarisSetelah("", 0, 0));
        assertEquals(0, MainActivity.awalBarisSetelah(null, 0, 0));
        assertEquals(3, MainActivity.awalBarisSetelah("ab\ncd\n", -5, 6));
        assertEquals(3, MainActivity.awalBarisSetelah("ab\ncd\n", 0, 3));

        // Audit 1476: awal baris yang memuat posisi (putar balik
        // ekor baris yang tampil terpotong).
        assertEquals(3, MainActivity.awalBarisSebelum("ab\ncdef\n", 6));
        assertEquals(3, MainActivity.awalBarisSebelum("ab\ncdef\n", 7));
        assertEquals(0, MainActivity.awalBarisSebelum("abcdef", 4));
        assertEquals(0, MainActivity.awalBarisSebelum("abcdef", 0));
        assertEquals(0, MainActivity.awalBarisSebelum(null, 5));
        assertEquals(6, MainActivity.awalBarisSebelum("ab\ncd\n", 6));

        // Audit 1511: ekor = segmen sesudah '\n' terakhir delta,
        // bukan seluruh delta; delta tanpa '\n' menyambung ekor.
        assertEquals(13, MainActivity.ekorSesudahTempel(0,
                "baris A\nbaris B\nbaris C-belum"));
        assertEquals(4, MainActivity.ekorSesudahTempel(0, "ab\ncdef"));
        assertEquals(9, MainActivity.ekorSesudahTempel(5, "ghij"));
        assertEquals(0, MainActivity.ekorSesudahTempel(0, "abc\n"));
        assertEquals(7, MainActivity.ekorSesudahTempel(7, ""));
        assertEquals(7, MainActivity.ekorSesudahTempel(7, null));

        // Audit 1539: delta yang menyambung ekor parsial tak
        // menambah baris untuk segmen pertamanya.
        assertEquals(12, MainActivity.barisSesudahTempel(10, 0, "a\nb\n"));
        assertEquals(12, MainActivity.barisSesudahTempel(10, 0, "a\nb"));
        assertEquals(10, MainActivity.barisSesudahTempel(10, 3, "sambungan\n"));
        assertEquals(11, MainActivity.barisSesudahTempel(10, 3,
                "sambungan\nbaru\n"));
        assertEquals(10, MainActivity.barisSesudahTempel(10, 3, "sambungan"));
        assertEquals(11, MainActivity.barisSesudahTempel(10, 3,
                "sambungan\nparsial"));
        assertEquals(10, MainActivity.barisSesudahTempel(10, 0, ""));

        // Audit 1557: ekor parsial sesudah potong dihitung
        // dari sisa tampilan, bukan nilai sebelum potong.
        assertEquals(3, MainActivity.ekorSesudahPotong("abc"));
        assertEquals(0, MainActivity.ekorSesudahPotong("abc\n"));
        assertEquals(3, MainActivity.ekorSesudahPotong("ab\ncde"));
        assertEquals(0, MainActivity.ekorSesudahPotong(""));
        assertEquals(0, MainActivity.ekorSesudahPotong("\n"));
        assertEquals(5, MainActivity.ekorSesudahPotong("x\ny\nzzzzz"));
    }

    @Test
    public void pinMenahanKontenHanyaSaatPinWajib() {
        assertTrue(MainActivity.pinMenahanKonten(true, false, false));
        assertTrue(MainActivity.pinMenahanKonten(false, true, false));
        assertFalse(MainActivity.pinMenahanKonten(false, true, true));
        assertFalse(MainActivity.pinMenahanKonten(false, false, false));
    }

    @Test
    public void startGugurPerluDicatat_hanyaFinishBukanRotasi() {
        // Audit 3357: Back (finishing) dicatat sebagai start
        // tertunda - rotasi menghancurkan activity tanpa finish
        // dan retry-nya sudah ditangani startTertundaDariPutaran
        // di onResume; mencatat di sana membuat dua jalur start
        // jalan bersamaan (startSusulanTertunda di onCreate +
        // saveAndStart di onResume).
        assertTrue(MainActivity.startGugurPerluDicatat(true));
        assertFalse(MainActivity.startGugurPerluDicatat(false));
    }

    @Test
    public void startSusulanPerluJalan_penandaTanpaSyaratAutoStart() {
        // Audit 3357: susulan jalan bila penanda terpasang dan
        // server belum jalan - auto-start SENGAJA bukan syarat
        // (default mati; gerbang lama menghapus diam-diam penanda
        // pengguna auto-start mati). Server yang sudah jalan
        // membatalkan susulan (Audit 1026).
        assertTrue(MainActivity.startSusulanPerluJalan(true, false));
        assertFalse(MainActivity.startSusulanPerluJalan(true, true));
        assertFalse(MainActivity.startSusulanPerluJalan(false, false));
        assertFalse(MainActivity.startSusulanPerluJalan(false, true));
    }

    @Test
    public void samarkanDeltaBerandaAudit3668() {
        // Audit 3668: kelanjutan berisiko berisi fragmen
        // rahasia plus pemicu lain tetap tertopeng utuh.
        assertEquals("***", MainActivity.samarkanDeltaBeranda(
                "x7Qk9m2fR4vL8wN1p 192.168.1.1", true, false));
        assertEquals("***", MainActivity.samarkanDeltaBeranda(
                "x7Qk9m2fR4vL8wN1p password=<redacted>", true, false));
        // Audit 3668: Baris baru sesudah newline tampil/disamarkan normal.
        assertEquals("***\nbaris bersih",
                MainActivity.samarkanDeltaBeranda(
                        "ekorRahasia\nbaris bersih", true, false));
        assertEquals("***\ntoken: ***",
                MainActivity.samarkanDeltaBeranda(
                        "ekorRahasia\ntoken: abc123", true, false));
        // Audit 3668: Tanpa bendera berisiko: perilaku lama.
        assertEquals("baris bersih",
                MainActivity.samarkanDeltaBeranda(
                        "baris bersih", false, false));
        assertEquals("token: ***",
                MainActivity.samarkanDeltaBeranda(
                        "token: abc123", false, false));
        // Audit 3668: Ekor yang sudah disiram tersamar tak ditopeng ulang.
        assertEquals("token: ***",
                MainActivity.samarkanDeltaBeranda(
                        "token: abc123", true, true));
        assertEquals("", MainActivity.samarkanDeltaBeranda(
                "", true, false));
    }

    @Test
    public void retryRotasiPerluJalanAudit3388() {
        // Audit 3388: retry rotasi di onResume memakai gerbang
        // yang sama dengan onCreate - server yang sudah jalan
        // membatalkan retry supaya tak ada dialog "Port dipakai"
        // palsu; penanda mati tak retry apa pun keadaan server.
        assertTrue(MainActivity.retryRotasiPerluJalan(true, false));
        assertFalse(MainActivity.retryRotasiPerluJalan(true, true));
        assertFalse(MainActivity.retryRotasiPerluJalan(false, false));
        assertFalse(MainActivity.retryRotasiPerluJalan(false, true));
    }

    @Test
    public void deltaLogBolehDipakaiAudit3499() {
        assertTrue(MainActivity.deltaLogBolehDipakai(3, 3, 1000, 900, 32768));
        assertTrue(MainActivity.deltaLogBolehDipakai(3, 3, 900, 900, 32768));
        // Audit 3499: generasi berubah, delta bergeser ditolak.
        assertFalse(MainActivity.deltaLogBolehDipakai(4, 3, 1000, 900, 32768));
        assertFalse(MainActivity.deltaLogBolehDipakai(0, -1, 1000, 0, 32768));
        assertFalse(MainActivity.deltaLogBolehDipakai(3, 3, 800, 900, 32768));
        assertFalse(MainActivity.deltaLogBolehDipakai(3, 3, 40000, 900, 32768));
    }

    @Test
    public void aksiAwalBolehJalanAudit3503() {
        // Audit 3503: PIN aktif di luar grace menahan aksi awal.
        assertFalse(MainActivity.aksiAwalBolehJalan(false, true, false));
        assertFalse(MainActivity.aksiAwalBolehJalan(true, true, true));
        assertTrue(MainActivity.aksiAwalBolehJalan(false, false, false));
        assertTrue(MainActivity.aksiAwalBolehJalan(false, true, true));
    }

    @Test
    public void tahanKontenSaatGalatCekPinAudit3547() {
        // Audit 3547: galat cek PIN fail-closed menahan konten,
        // Audit 3547: berlawanan perilaku lama yang fail-open.
        assertTrue(MainActivity.tahanKontenSaatGalatCekPin());
        assertFalse(MainActivity.aksiAwalBolehJalan(false, true, false));
        assertTrue(MainActivity.aksiAwalBolehJalan(false, false, false));
    }
}
