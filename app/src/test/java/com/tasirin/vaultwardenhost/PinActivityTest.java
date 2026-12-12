package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PinActivityTest {

    @Test
    @Test
    public void autoOkGraceAudit3733() {
        // Audit 3733: grace tak mengauto-OK verifikasi
        // PIN lama; layar buka biasa dan PIN mati tetap.
        assertTrue(PinActivity.autoOkGrace(true, true, false));
        assertFalse(PinActivity.autoOkGrace(true, true, true));
        assertFalse(PinActivity.autoOkGrace(true, false, false));
        assertFalse(PinActivity.autoOkGrace(true, false, true));
        assertTrue(PinActivity.autoOkGrace(false, false, true));
        assertTrue(PinActivity.autoOkGrace(false, true, true));
    }

    @Test
    public void teksSisaKunciCeilingMenit() {
        assertEquals("Locked, try again in 1 minute.", PinActivity.teksSisaKunci(1));
        assertEquals("Locked, try again in 1 minute.", PinActivity.teksSisaKunci(60000));
        assertEquals("Locked, try again in 2 minutes.", PinActivity.teksSisaKunci(60001));
        assertEquals("Locked, try again in 5 minutes.", PinActivity.teksSisaKunci(300000));
    }

    @Test
    public void teksSisaKunciNolTetapSatuMenit() {
        assertEquals("Locked, try again in 1 minute.", PinActivity.teksSisaKunci(0));
    }

    @Test
    public void menitSisaKunciCeiling() {
        assertEquals(1, PinActivity.menitSisaKunci(0));
        assertEquals(1, PinActivity.menitSisaKunci(1));
        assertEquals(1, PinActivity.menitSisaKunci(60000));
        assertEquals(2, PinActivity.menitSisaKunci(60001));
        assertEquals(5, PinActivity.menitSisaKunci(300000));
    }
}
