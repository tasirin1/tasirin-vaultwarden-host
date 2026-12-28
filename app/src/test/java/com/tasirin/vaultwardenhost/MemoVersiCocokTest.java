package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// Audit 1478: memo kecocokan versi dua tahap yang disatukan dari
// MainActivity + SettingsActivity.
public class MemoVersiCocokTest {

    @Test
    public void tahapDasarDanMemoKonsisten() {
        MemoVersiCocok m = new MemoVersiCocok();
        assertTrue(m.cocokTahap1("1.37.5", "v1.37.5"));
        assertTrue(m.cocokTahap1("1.37.5", "v1.37.5"));
        assertFalse(m.cocokTahap1("1.37.5", "1.37.6"));
        assertFalse(m.cocokTahap1("1.37.5", "1.37.6"));
        assertFalse(m.cocokTahap1(null, "1.37.5"));
        assertFalse(m.cocokTahap1(null, "1.37.5"));
    }

    @Test
    public void amanUtasBersamaanAudit3713() throws Exception {
        // Audit 3713: dua utas bergantian pasangan kunci
        // berbeda - hasil tiap pemanggil wajib milik
        // pasangannya sendiri, tak tertukar memo utas lain.
        final MemoVersiCocok m = new MemoVersiCocok();
        final java.util.concurrent.atomic.AtomicReference<Throwable> galat =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread[] utas = new Thread[4];
        for (int t = 0; t < utas.length; t++) {
            final boolean cocok = t % 2 == 0;
            utas[t] = new Thread(() -> {
                try {
                    for (int i = 0; i < 2000; i++) {
                        boolean hasil = cocok
                                ? m.cocokTahap1("1.37.5", "v1.37.5")
                                : m.cocokTahap1("1.37.5", "1.37.6");
                        if (hasil != cocok) {
                            throw new AssertionError(
                                    "hasil tertukar: " + hasil);
                        }
                        boolean hasil2 = cocok
                                ? m.cocokTahap2("1.37.5", "1.37.6")
                                : m.cocokTahap2("1.37.5", "v1.37.5");
                        if (hasil2 == cocok) {
                            throw new AssertionError(
                                    "hasil2 tertukar: " + hasil2);
                        }
                    }
                } catch (Throwable e) {
                    galat.compareAndSet(null, e);
                }
            });
        }
        for (Thread u : utas) {
            u.start();
        }
        for (Thread u : utas) {
            u.join();
        }
        if (galat.get() != null) {
            throw new AssertionError(galat.get());
        }
    }

    @Test
    public void pendNullTidakNpe() {
        // Audit 2805: pend null dinormalkan "", tak meledak.
        MemoVersiCocok m = new MemoVersiCocok();
        assertFalse(m.cocokTahap1("1.32.0", null));
        assertFalse(m.cocokTahap1("1.32.0", null));
        assertFalse(m.cocokTahap2(null, null));
        assertFalse(m.cocokTahap2(null, null));
    }

    @Test
    public void duaTahapTidakSalingBocor() {
        MemoVersiCocok m = new MemoVersiCocok();
        assertFalse(m.cocokTahap1("1.0.0", "2.0.0"));
        assertTrue(m.cocokTahap2("1.0.0", "1.0.0"));
        assertTrue(m.cocokTahap2("1.0.0", "1.0.0"));
        assertFalse(m.cocokTahap2("1.0.0", "2.0.0"));
        assertFalse(m.cocokTahap1("1.0.0", "2.0.0"));
    }
}
