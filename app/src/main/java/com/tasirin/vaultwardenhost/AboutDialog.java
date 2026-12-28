package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;

final class AboutDialog {

    private static WeakReference<Dialog> tampilTerakhir;

    private AboutDialog() {
    }

    static String rangkaianVersi(String versiApp, String bin, String wv) {
        String versi = versiApp == null || versiApp.isEmpty() ? "?" : versiApp;
        StringBuilder infoVersi = new StringBuilder(versi);
        if (bin != null) {
            infoVersi.append(" \u00b7 binary v").append(bin);
        }
        if (wv != null) {
            infoVersi.append(" \u00b7 vault v").append(wv);
        }
        return infoVersi.toString();
    }

    @SuppressLint("InflateParams")
    // Audit 2807: tersinkron - cek-lalu-tampil atas
    // tampilTerakhir statik dulu bisa balapan jadi dialog
    // ganda di pemanggil beda thread.
    static synchronized void tampil(Activity a) {
        if (a == null || a.isFinishing() || a.isDestroyed()) {
            return;
        }
        Dialog sebelumnya = tampilTerakhir == null
                ? null : tampilTerakhir.get();
        if (sebelumnya != null && sebelumnya.isShowing()) {
            return;
        }
        SharedPreferences sp = a.getSharedPreferences(ServerService.PREFS,
                Activity.MODE_PRIVATE);
        String dataDir = TgBackup.amanString(sp, ServerService.KEY_DATA_DIR,
                ServerService.dataDirBawaanSegar());
        if (TextUtils.isEmpty(dataDir)) {
            dataDir = ServerService.dataDirBawaanSegar();
        }
        int build = 0;
        try {
            build = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
        } catch (Exception ignored) {
        }
        String versiApp = Updater.appVersionName(a);
        // Audit 1608: versi binary/web-vault dibaca dari disk —
        // kini diisi belakangan dari latar; dialog tampil segera
        // dengan versi aplikasi saja agar klik Tentang tak
        // membayar baca berkas sinkron di UI thread.
        StringBuilder infoVersi = new StringBuilder(
                rangkaianVersi(versiApp, null, null));
        LayoutInflater pompa = LayoutInflater.from(a);
        View lihat = pompa.inflate(R.layout.dialog_about, null);
        TextView versiView = (TextView) lihat.findViewById(R.id.about_version);
        versiView.setText(a.getString(R.string.about_version, infoVersi.toString()));
        LinearLayout baris = (LinearLayout) lihat.findViewById(R.id.about_rows);
        String[] ikon = a.getResources().getStringArray(R.array.about_icons);
        String[] teks = a.getResources().getStringArray(R.array.about_rows);
        float kepadatan = a.getResources().getDisplayMetrics().density;
        int jarak = (int) (10 * kepadatan + 0.5f);
        int atas = (int) (6 * kepadatan + 0.5f);
        for (int i = 0; i < ikon.length && i < teks.length; i++) {
            LinearLayout sel = new LinearLayout(a);
            sel.setOrientation(LinearLayout.HORIZONTAL);
            sel.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                lp.topMargin = atas;
            }
            TextView ikonView = new TextView(a);
            ikonView.setText(ikon[i]);
            ikonView.setTextSize(16);
            // Audit 984: padding relatif arah agar celah selalu di
            // sisi end (menghadap teks) — setPadding absolut membuat
            // celah ikon-teks salah sisi di locale RTL.
            ikonView.setPaddingRelative(0, 0, jarak, 0);
            TextView teksView = new TextView(a);
            teksView.setText(teks[i]);
            teksView.setTextSize(13.5f);
            teksView.setTextColor(a.getResources().getColor(R.color.text_secondary));
            sel.addView(ikonView);
            sel.addView(teksView, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            baris.addView(sel, lp);
        }
        int targetSdk = 28;
        int minSdk = 21;
        try {
            android.content.pm.ApplicationInfo ai = a.getPackageManager()
                    .getApplicationInfo(a.getPackageName(), 0);
            targetSdk = ai.targetSdkVersion;
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                minSdk = ai.minSdkVersion;
            }
        } catch (Exception ignored) {
        }
        TextView kaki = (TextView) lihat.findViewById(R.id.about_footer);
        kaki.setText(a.getString(R.string.about_tech, minSdk, targetSdk, build));

        ScrollView gulir = (ScrollView) lihat.findViewById(R.id.about_scroll);
        int lebarLayar = a.getResources().getDisplayMetrics().widthPixels;
        int lebar = Math.min((int) (560 * kepadatan + 0.5f),
                lebarLayar - (int) (48 * kepadatan + 0.5f));
        int lebarIsi = (lebar > 0 ? lebar : lebarLayar)
                - (int) (40 * kepadatan + 0.5f);
        baris.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, lebarIsi),
                        View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int tinggiMaks = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.40f);
        if (gulir != null && tinggiMaks > 0
                && baris.getMeasuredHeight() > tinggiMaks) {
            android.view.ViewGroup.LayoutParams lp = gulir.getLayoutParams();
            lp.height = tinggiMaks;
            gulir.setLayoutParams(lp);
        }
        lihat.findViewById(R.id.btn_about_github).setOnClickListener(v -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://github.com/tasirin1/tasirin-vaultwarden-host")));
            } catch (Exception ignored) {
            }
        });
        Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(lihat);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(
                    android.R.color.transparent);
            if (lebar > 0) {
                int tinggiLayar = a.getResources()
                        .getDisplayMetrics().heightPixels;
                int tinggiMaksJendela = (int) (tinggiLayar * 0.92f);
                lihat.measure(View.MeasureSpec.makeMeasureSpec(lebar,
                                View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,
                                View.MeasureSpec.UNSPECIFIED));
                int tinggi = lihat.getMeasuredHeight() > tinggiMaksJendela
                        && tinggiMaksJendela > 0
                        ? tinggiMaksJendela
                        : WindowManager.LayoutParams.WRAP_CONTENT;
                dialog.getWindow().setLayout(lebar, tinggi);
            }
        }
        View tombolUpdate = lihat.findViewById(R.id.btn_about_update);
        if (a instanceof SettingsActivity) {

            tombolUpdate.setOnClickListener(v -> {
                dialog.dismiss();
                ((SettingsActivity) a).fokuskanTombolUpdate();
            });
        } else {
            tombolUpdate.setOnClickListener(v -> {
                dialog.dismiss();
                try {
                    a.startActivity(new Intent(a, SettingsActivity.class));
                } catch (Exception ignored) {
                }
            });
        }
        tampilTerakhir = new WeakReference<>(dialog);
        DialogAman.tampil(a, dialog);
        lihat.findViewById(R.id.btn_about_ok).setOnClickListener(v -> dialog.dismiss());
        final String dataDirFinal = dataDir;
        Util.jalankanBg(() -> {
            String bin = Updater.currentServerVersion(a);
            String wv = Updater.readWvVersion(
                    new File(dataDirFinal, "web-vault/vw-version.json"));
            if (bin == null && wv == null) {
                return;
            }
            String teksVersi = a.getString(R.string.about_version,
                    rangkaianVersi(versiApp, bin, wv));
            versiView.post(() -> {
                // Audit 2807: dialog yang sudah ditutup tak
                // perlu (dan tak boleh) diperbarui teksnya.
                if (!a.isFinishing() && !a.isDestroyed()
                        && dialog.isShowing()) {
                    versiView.setText(teksVersi);
                }
            });
        });
    }
}
