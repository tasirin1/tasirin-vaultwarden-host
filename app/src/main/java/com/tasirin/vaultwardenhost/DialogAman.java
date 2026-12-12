package com.tasirin.vaultwardenhost;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.WindowManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

final class DialogAman {

    private DialogAman() {
    }

    private static final class Pasangan {
        final WeakReference<Activity> activity;
        final Dialog dialog;

        Pasangan(Activity activity, Dialog dialog) {
            this.activity = new WeakReference<>(activity);
            this.dialog = dialog;
        }
    }

    private static final List<Pasangan> DAFTAR = new ArrayList<>();

    static <T extends Dialog> T tampil(Activity a, T d) {
        if (a == null || d == null) {
            return d;
        }
        if (a.isFinishing() || a.isDestroyed()) {
            return d;
        }
        synchronized (DAFTAR) {
            sapu();
            DAFTAR.add(new Pasangan(a, d));
        }
        // Audit 3737: FLAG_SECURE per-window - window dialog
        // tak mewarisi flag activity, jadi dialog sandi
        // impor/ganti PIN dulu bisa tertangkap screenshot
        // atau thumbnail recents. Pasang sebelum show.
        try {
            if (d.getWindow() != null) {
                d.getWindow().addFlags(flagDialogAman());
            }
        } catch (Exception ignored) {
        }
        try {
            d.show();
        } catch (Exception e) {
            synchronized (DAFTAR) {
                for (int i = DAFTAR.size() - 1; i >= 0; i--) {
                    if (DAFTAR.get(i).dialog == d) {
                        DAFTAR.remove(i);
                    }
                }
            }
            return d;
        }
        pasangPelepasOtomatis(d);
        // Audit 3554: dialog yang sudah tutup sebelum pelepas
        // otomatis terpasang (detach menang balapan) tak akan
        // pernah menerima onViewDetachedFromWindow, jadi
        // entrinya basi menahan dialog->activity. Sapu sekarang.
        if (entriBasi(d.isShowing(), true)) {
            synchronized (DAFTAR) {
                for (int i = DAFTAR.size() - 1; i >= 0; i--) {
                    if (DAFTAR.get(i).dialog == d) {
                        DAFTAR.remove(i);
                    }
                }
            }
        }
        return d;
    }

    // Audit 3737: flag window wajib tiap dialog lewat
    // helper ini, sama dengan keempat activity.
    static int flagDialogAman() {
        return WindowManager.LayoutParams.FLAG_SECURE;
    }

    // Audit 3554: entri basi bila dialog tak lagi tampil atau
    // activity pemilik sudah terkumpul GC.
    static boolean entriBasi(boolean dialogTampil, boolean activityAda) {
        return !dialogTampil || !activityAda;
    }

    private static void pasangPelepasOtomatis(final Dialog d) {
        try {
            if (d.getWindow() == null) {
                return;
            }
            final View dekor = d.getWindow().getDecorView();
            if (dekor == null) {
                return;
            }
            dekor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    synchronized (DAFTAR) {
                        for (int i = DAFTAR.size() - 1; i >= 0; i--) {
                            if (DAFTAR.get(i).dialog == d) {
                                DAFTAR.remove(i);
                            }
                        }
                    }
                }
            });
        } catch (Exception ignored) {
        }
    }

    static void tutup(Activity a) {
        if (a == null) {
            return;
        }
        synchronized (DAFTAR) {
            for (int i = DAFTAR.size() - 1; i >= 0; i--) {
                Pasangan p = DAFTAR.get(i);
                Activity pemilik = p.activity.get();
                if (pemilik == null) {
                    DAFTAR.remove(i);
                } else if (pemilik == a) {
                    DAFTAR.remove(i);
                    tutupDiam(p.dialog);
                }
            }
        }
    }

    private static void sapu() {
        for (int i = DAFTAR.size() - 1; i >= 0; i--) {
            Pasangan p = DAFTAR.get(i);
            if (entriBasi(p.dialog.isShowing(), p.activity.get() != null)) {
                DAFTAR.remove(i);
            }
        }
    }

    private static void tutupDiam(Dialog d) {
        try {
            if (d.isShowing()) {
                d.dismiss();
            }
        } catch (Exception ignored) {
        }
    }
}
