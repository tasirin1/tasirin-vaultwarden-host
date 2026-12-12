package com.tasirin.vaultwardenhost;

import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DialogAmanTest {

    @Test
    public void tampilDanTutupAmanUntukNull() {
        assertNull(DialogAman.tampil(null, null));
        DialogAman.tutup(null);
    }

    @Test
    public void flagDialogAmanSecureAudit3737() {
        // Audit 3737: dialog wajib FLAG_SECURE sendiri -
        // flag activity tak diwarisi window dialog.
        org.junit.Assert.assertEquals(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                DialogAman.flagDialogAman());
    }

    @Test
    public void entriBasiAudit3554() {
        // Audit 3554: dialog tak tampil atau activity hilang =
        // Audit 3554: entri basi yang wajib disapu.
        org.junit.Assert.assertTrue(DialogAman.entriBasi(false, true));
        org.junit.Assert.assertTrue(DialogAman.entriBasi(true, false));
        org.junit.Assert.assertTrue(DialogAman.entriBasi(false, false));
        org.junit.Assert.assertFalse(DialogAman.entriBasi(true, true));
    }
}
