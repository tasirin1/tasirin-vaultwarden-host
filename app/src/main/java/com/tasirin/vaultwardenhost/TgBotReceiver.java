package com.tasirin.vaultwardenhost;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

public class TgBotReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TgBot.ACTION_POLL.equals(intent.getAction())) {
            return;
        }

        try {
            if (!TgBackup.rahasiaAlarmCocok(context, intent)) {
                try {
                    TgBot.schedule(context);
                } catch (Exception ignored) {
                }
                return;
            }
        } catch (Exception ignored) {
            return;
        }

        // Audit 3670: chat kosong tak boleh memutus rantai
        // alarm sebelum penjaga Audit 3590 tercapai - coba-
        // ulang hapus pesan ber-PIN tertunda tetap jalan
        // selama token ada, dan token kosong dengan entri
        // tertunda tetap sampai pollOnce agar peringatannya
        // tercatat. jadwalUlangPoll/pollOnce sendiri yang
        // memutuskan rantai lanjut atau berhenti.
        if (!perluPoll(context)) {
            return;
        }

        // Audit 2842: pasang rantai alarm poll
        // berikutnya sebelum poll ini berjalan.
        TgBot.jadwalUlangPoll(context);

        final PendingResult pr;
        try {
            pr = goAsync();
        } catch (Exception e) {
            return;
        }
        final PowerManager.WakeLock wl = acquire(context);
        Runnable tugas = () -> {
            try {
                TgBot.pollOnce(context);
            } finally {
                selesaikan(pr, wl);
            }
        };

        if (!TgBot.cobaJalankanBg(tugas)) {
            boolean jalan = false;
            try {
                Thread t = new Thread(tugas, "vw-tgbot");
                t.setDaemon(true);
                t.start();
                jalan = true;
            } catch (Exception ignored) {
            }
            if (!jalan) {

                selesaikan(pr, wl);
                ServerService.catatLog("[tg] Poll dilewati: thread bot gagal dibuat.");
            }
        }
    }

    private static void selesaikan(PendingResult pr, PowerManager.WakeLock wl) {
        try {
            pr.finish();
        } finally {
            if (wl != null && wl.isHeld()) {
                wl.release();
            }
        }
    }

    static boolean konfigBotSiap(String token, String chat) {
        String t = Util.amanTrim(token);
        String c = Util.amanTrim(chat);
        return t != null && !t.isEmpty() && c != null && !c.isEmpty();
    }

    // Audit 3670: poll perlu jalan bila konfig siap, atau
    // masih ada hapus tertunda yang bisa dicoba (token ada,
    // chat kosong), atau entri tertunda dengan token kosong
    // (sekali jalan untuk peringatan token kosong).
    static boolean receiverPerluPoll(String token, String chat,
            boolean adaTertunda) {
        return konfigBotSiap(token, chat)
                || TgBot.hapusTertundaTetapDicoba(token, chat, adaTertunda)
                || adaTertunda;
    }

    private static boolean perluPoll(Context context) {
        try {
            android.content.SharedPreferences sp = context.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            String token = TgBackup.amanString(sp, TgBackup.KEY_TG_TOKEN, "");
            String chat = TgBackup.amanString(sp, TgBackup.KEY_TG_CHAT, "");
            return receiverPerluPoll(token, chat,
                    TgBot.adaHapusTertunda(context));
        } catch (Exception e) {
            return false;
        }
    }

    private static PowerManager.WakeLock acquire(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "vaultwarden:tgbot");

            // Audit 2810: 90 detik cukup untuk satu siklus
            // poll (long-poll 50 dtk + timeout baca 65 dtk +
            // proses update) - dulu 10 menit menahan
            // perangkat bangun jauh sesudah poll tersangkut.
            wl.acquire(90L * 1000L);
            return wl;
        } catch (Exception e) {
            return null;
        }
    }
}
