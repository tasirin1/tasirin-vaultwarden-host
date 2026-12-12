package com.tasirin.vaultwardenhost;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

public final class PinGate {

    static final String KEY_GAGAL = "pin_gagal";
    static final String KEY_KUNCI_SAMPAI = "pin_kunci_sampai";

    static final String KEY_KUNCI_ELAPSED = "pin_kunci_elapsed";

    public static final String KEY_PIN_HASH = "pin_hash";
    public static final String KEY_PIN_ON = "pin_on";

    // Audit 3733: penanda intent verifikasi PIN lama -
    // PinActivity tak boleh auto-OK hanya karena grace
    // terbuka lagi di tengah layar.
    static final String EXTRA_VERIFIKASI_LAMA =
            "verifikasi_pin_lama";

    private PinGate() {
    }

    public static final long PIN_GRACE_MS = 30_000;
    private static volatile boolean bukaBersama = false;
    private static volatile long bukaBersamaAt = 0;

    private static final Object KUNCI_BERSAMA = new Object();

    public static final Object KUNCI_PERCOBAAN = new Object();

    public static boolean dalamGraceBersama() {
        synchronized (KUNCI_BERSAMA) {
            long delta = SystemClock.elapsedRealtime() - bukaBersamaAt;
            return bukaBersama && delta >= 0 && delta < PIN_GRACE_MS;
        }
    }

    // Audit 1478: dulu tersalin persis di MainActivity dan
    // SettingsActivity; kini satu-satunya di sini.
    public static void catatPinDibuka() {
        if (!dalamGraceBersama()) {
            bukaKunciBersama();
        }
    }

    public static void bukaKunciBersama() {
        synchronized (KUNCI_BERSAMA) {
            bukaBersama = true;
            bukaBersamaAt = SystemClock.elapsedRealtime();
        }
    }

    public static void kunciBersama() {
        synchronized (KUNCI_BERSAMA) {
            bukaBersama = false;
            bukaBersamaAt = 0;
        }
    }

    static final int KUNCI_MATI = 0;
    static final int KUNCI_GRACE = 1;
    static final int KUNCI_RUSAK = 2;
    static final int KUNCI_BUKA = 3;

    static int putusKunci(boolean pinOn, boolean dalamGrace, String pinHash) {
        if (!pinOn) {
            return KUNCI_MATI;
        }
        if (dalamGrace) {
            return KUNCI_GRACE;
        }
        if (pinHash == null || pinHash.isEmpty()) {
            return KUNCI_RUSAK;
        }
        return KUNCI_BUKA;
    }

    static boolean wajibLayarPin(int putus) {
        return putus == KUNCI_BUKA || putus == KUNCI_RUSAK;
    }

    // Audit 3447: ubah PIN (matikan/ganti) tak boleh
    // bersandar pada grace saja - grace hanya menunda
    // layar PIN masuk, bukan bukti pemilik memegang PIN
    // lama. PIN yang masih aktif hanya boleh diubah bila
    // PIN lama sudah diverifikasi di alur ini; PIN yang
    // memang mati tak punya PIN lama untuk diverifikasi.
    // Audit 3496: otorisasi PIN lama sekali pakai hanya
    // berlaku sebentar sesudah verifikasi; tanpa batas ini
    // otorisasi yang yatim (aksi tertunda/dialog hilang
    // karena rotasi) hidup selama sesi Settings dan salin
    // token/matikan PIN berikutnya lolos tanpa PIN lama.
    static final long TTL_OTORISASI_PIN_LAMA_MS = 120_000;

    static boolean otorisasiPinLamaBerlaku(boolean terverifikasi,
            long padaElapsedMs, long kiniElapsedMs) {
        return terverifikasi && padaElapsedMs > 0
                && kiniElapsedMs >= padaElapsedMs
                && kiniElapsedMs - padaElapsedMs
                        < TTL_OTORISASI_PIN_LAMA_MS;
    }

    static boolean bolehUbahPinTanpaLama(boolean pinOn, boolean dalamGrace,
            boolean sudahVerifikasiLama) {
        if (!pinOn) {
            return true;
        }
        return sudahVerifikasiLama;
    }

    // Audit 3447 (tindak lanjut): salin token admin/bot
    // tak boleh bersandar pada grace saja - alasan yang
    // sama seperti ubah PIN: grace hanya menunda layar
    // PIN masuk, bukan bukti pemilik memegang PIN lama.
    // Tombol salin di SettingsActivity menyalin getText()
    // apa adanya (teks asli walau field termasking), jadi
    // dalam grace penyerang bisa menyalin token admin
    // TANPA menyentuh PIN sama sekali - separuh rantai
    // D1 yang sama. PIN yang masih aktif hanya boleh
    // menyalin token bila PIN lama sudah diverifikasi di
    // alur ini; PIN yang memang mati tak punya PIN lama
    // untuk diverifikasi.
    static boolean bolehSalinTokenTanpaPin(boolean pinOn, boolean dalamGrace,
            boolean sudahVerifikasiLama) {
        if (!pinOn) {
            return true;
        }
        return sudahVerifikasiLama;
    }

    // Audit 3481: tampil/ganti isi field rahasia
    // (token admin/bot, sandi backup, database URL)
    // model ancaman yang sama dengan salin token -
    // grace saja tak cukup; sesi Settings ini wajib
    // sudah membuka rahasia lewat verifikasi PIN lama.
    // PIN mati tak punya PIN lama untuk diverifikasi
    // (alur pasang PIN pertama tetap jalan).
    static boolean bolehAksesRahasiaTanpaPin(boolean pinOn,
            boolean dalamGrace, boolean sesiTerbuka) {
        if (!pinOn) {
            return true;
        }
        return sesiTerbuka;
    }

    // Audit 1620: maybeShowPinLock MainActivity dan
    // SettingsActivity tadinya salinan identik — kini satu di
    // sini; pemanggil menyimpan hasil balik ke benderanya.
    // Audit 3732: galat cek layar PIN = layar dianggap
    // perlu (fail-closed), cermin segel konten.
    static boolean perluLayarPinSaatGalat() {
        return true;
    }

    static boolean tampilkanBilaPerlu(android.app.Activity a, int reqPin,
            boolean sedangJalan) {
        return tampilkanBilaPerlu(a, reqPin, sedangJalan, false);
    }

    static boolean tampilkanBilaPerlu(android.app.Activity a, int reqPin,
            boolean sedangJalan, boolean verifikasiLama) {
        boolean perlu;
        try {
            perlu = perlukanLayarPin(a);
        } catch (Exception e) {
            // Audit 3732: maybeShowPinLock pemanggil tak
            // membungkus panggilan ini - galat cek dulu
            // menjadi crash, inkonsisten dengan segel
            // fail-closed situs seanggil.
            perlu = perluLayarPinSaatGalat();
        }
        if (!perlu || sedangJalan) {
            return sedangJalan;
        }
        try {
            android.content.Intent niat =
                    new android.content.Intent(a, PinActivity.class);
            if (verifikasiLama) {
                niat.putExtra(EXTRA_VERIFIKASI_LAMA, true);
            }
            a.startActivityForResult(niat, reqPin);
            return true;
        } catch (Exception e) {
            a.finish();
            return false;
        }
    }

    public static boolean perlukanLayarPin(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(
                ServerService.PREFS, Context.MODE_PRIVATE);
        int putus = putusKunci(TgBackup.amanBoolean(sp, KEY_PIN_ON, false),
                dalamGraceBersama(), TgBackup.amanString(sp, KEY_PIN_HASH, ""));
        if (putus == KUNCI_MATI) {

            kunciBersama();
        } else if (putus == KUNCI_RUSAK) {

            ServerService.catatLog("[app] PIN rusak (hash hilang/rusak): akses"
                    + " ditolak - siapkan ulang PIN.");
        }
        return wajibLayarPin(putus);
    }

    public static long sisaKunciMs(Context ctx, long sekarang) {

        if (ctx == null) {
            return PinCrypto.KUNCI_MS;
        }
        SharedPreferences sp = ctx.getSharedPreferences(
                ServerService.PREFS, Context.MODE_PRIVATE);
        int gagal = TgBackup.amanInt(sp, KEY_GAGAL, 0);
        long sampaiWall = TgBackup.amanLong(sp, KEY_KUNCI_SAMPAI, 0);
        long sisaWall = PinCrypto.sisaKunciMs(gagal,
                sampaiWall, sekarang);
        long elapsedKini = SystemClock.elapsedRealtime();
        long sampaiElapsed = TgBackup.amanLong(sp, KEY_KUNCI_ELAPSED, 0);
        // Audit 3669: kedua stempel hilang/rusak sementara
        // gagal >= ambang - tanpa rebase sisa kunci konstan
        // dan pemilik sah terkunci selamanya. Pasang ulang
        // stempel sebesar durasi tingkatnya (commit agar
        // hitung mundur sungguh bergerak lintas proses);
        // hanya bila stempel masih persis yang dibaca tadi.
        if (PinCrypto.stempelKunciHilang(gagal, sampaiWall,
                sampaiElapsed)) {
            long sisaBaru = PinCrypto.durasiKunciMs(gagal);
            synchronized (KUNCI_PERCOBAAN) {
                if (TgBackup.amanLong(sp, KEY_KUNCI_SAMPAI, 0) <= 0
                        && TgBackup.amanLong(sp, KEY_KUNCI_ELAPSED, 0) <= 0
                        && TgBackup.amanInt(sp, KEY_GAGAL, 0) >= PinCrypto.MAX_GAGAL) {
                    try {
                        sp.edit().putLong(KEY_KUNCI_SAMPAI,
                                        sekarang + sisaBaru)
                                .putLong(KEY_KUNCI_ELAPSED,
                                        elapsedKini + sisaBaru)
                                .commit();
                    } catch (Exception ignored) {
                    }
                }
            }
            return sisaBaru;
        }
        if (gagal >= PinCrypto.MAX_GAGAL
                && PinCrypto.stempelElapsedBasi(sampaiElapsed, elapsedKini, gagal)) {
            long sisaBaru = PinCrypto.sisaKunciSesudahReboot(gagal, sisaWall);
            // Audit 1657: penulisan ulang ini efek samping sebuah
            // pembacaan, dan pemanggil advisori berjalan di luar
            // KUNCI_PERCOBAAN — apply() advisori bisa mendarat
            // sesudah commit catatHasil yang bersamaan dan menimpa
            // stempel segarnya (kunci menyusut ke sisa lama). Di
            // bawah kunci yang sama dengan para penulis, dan hanya
            // bila stempel masih persis yang dibaca tadi.
            synchronized (KUNCI_PERCOBAAN) {
                if (TgBackup.amanLong(sp, KEY_KUNCI_ELAPSED, 0) == sampaiElapsed) {
                    try {
                        sp.edit().putLong(KEY_KUNCI_SAMPAI, sekarang + sisaBaru)
                                .putLong(KEY_KUNCI_ELAPSED, elapsedKini + sisaBaru)
                                .apply();
                    } catch (Exception ignored) {
                    }
                }
            }
            return sisaBaru;
        }
        long sisaElapsed = PinCrypto.sisaKunciElapsed(sampaiElapsed, elapsedKini, gagal);
        return Math.max(sisaWall, sisaElapsed);
    }

    @SuppressLint("ApplySharedPref")
    // Audit 2803: penghitung gagal dipagari - +1 pada
    // Integer.MAX_VALUE dulu meluap ke negatif dan lockout
    // hilang. Plafon 10_000 jauh di atas tingkat durasi
    // kunci tertinggi, jadi perilaku normal tak berubah.
    static int gagalBerikutnya(int gagalKini) {
        return gagalKini >= 10_000 ? 10_000 : gagalKini + 1;
    }

    // Audit 2936: komposisi catatan hasil dipisah
    // murni agar bisa diuji perilaku - null berarti
    // cocok (semua cap dibersihkan); selain itu
    // {gagalBaru, kunciSampaiMs, kunciElapsedMs} yang
    // dihitung dari hitungan gagal BARU, bukan lama.
    static long[] catatanHasilBaru(int gagalKini,
            boolean cocok, long sekarang, long elapsedKini) {
        if (cocok) {
            return null;
        }
        int gagal = gagalBerikutnya(gagalKini);
        return new long[]{gagal,
                PinCrypto.kunciBerikutnyaMs(gagal, sekarang),
                PinCrypto.kunciElapsedBerikutnyaMs(
                        gagal, elapsedKini)};
    }

    // Audit 3039: commit() disengaja - catatan hasil
    // PIN + cap lockout wajib sinkron (lihat Audit
    // 1362 di badan metode); apply() yang tertunda
    // bisa menghilangkan hitungan gagal sebelum
    // tercatat dan lockout terlewat.
    // Audit 3552: return commit() lockout/migrasi dulu diabaikan
    // - disk penuh membuat hitungan gagal hanya di memori dan
    // proses mati memberi jatah tebakan segar tanpa jejak.
    // Kegagalan kini dicatat ke log aplikasi.
    static boolean commitGagalPerluCatatan(boolean commitBerhasil) {
        return !commitBerhasil;
    }

    private static void commitDenganCatatan(
            android.content.SharedPreferences.Editor editor,
            String konteks) {
        boolean berhasil;
        try {
            berhasil = editor.commit();
        } catch (Exception e) {
            berhasil = false;
        }
        if (commitGagalPerluCatatan(berhasil)) {
            ServerService.catatLog("[app] Commit " + konteks
                    + " gagal disimpan (disk penuh?); catatan"
                    + " hanya ada di memori proses ini.");
        }
    }

    @SuppressLint("ApplySharedPref")
    public static void catatHasil(Context ctx, boolean cocok, long sekarang) {
        if (ctx == null) {
            return;
        }
        // Audit 1362: pencatatan SENGAJA selalu sinkron di utas pemanggil.
        // Jalur async lama (executor antrean terbatas) bisa menolak atau
        // menunda tugas, sehingga percobaan gagal dari UI bisa hilang
        // sebelum tercatat dan hitungan kunci terlewat; commit kecil ini
        // cukup murah untuk utas utama layar PIN.
        // Audit 2613: badan disinkronkan pada KUNCI_PERCOBAAN itu
        // sendiri (bukan monitor kelas) supaya klaim Audit 1657 -
        // penulis advisori dan penulis hasil berbagi kunci yang
        // sama - benar secara struktur, bukan hanya konvensi
        // pemanggil. Pemanggil yang sudah memegang kunci ini aman:
        // synchronized Java reentrant.
        synchronized (KUNCI_PERCOBAAN) {
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            long[] hasil = catatanHasilBaru(
                    TgBackup.amanInt(sp, KEY_GAGAL, 0), cocok,
                    sekarang, SystemClock.elapsedRealtime());
            if (hasil == null) {

                commitDenganCatatan(sp.edit().remove(KEY_GAGAL)
                        .remove(KEY_KUNCI_SAMPAI)
                        .remove(KEY_KUNCI_ELAPSED),
                        "bersihkan lockout PIN");
                return;
            }

            commitDenganCatatan(sp.edit()
                    .putInt(KEY_GAGAL, (int) hasil[0])
                    .putLong(KEY_KUNCI_SAMPAI, hasil[1])
                    .putLong(KEY_KUNCI_ELAPSED, hasil[2]),
                    "lockout PIN");
        }
    }

    public static void kuatkanHashDini(Context ctx) {
        try {
            if (ctx == null) {
                return;
            }
            SharedPreferences sp = ctx.getSharedPreferences(
                    ServerService.PREFS, Context.MODE_PRIVATE);
            String simpan = TgBackup.amanString(sp, KEY_PIN_HASH, "");
            if (!PinCrypto.perluMigrasi(simpan)) {
                return;
            }
            String bungkus = PinCrypto.bungkusLegasi(simpan);
            if (bungkus == null) {
                return;
            }

            synchronized (KUNCI_PERCOBAAN) {
                String kini = TgBackup.amanString(sp, KEY_PIN_HASH, "");
                if (!simpan.equals(kini)) {
                    return;
                }
                if (!PinCrypto.perluMigrasi(kini)) {
                    return;
                }
                sp.edit().putString(KEY_PIN_HASH, bungkus).apply();
            }
        } catch (Exception ignored) {
            ServerService.catatLog("[app] Penguatan hash PIN gagal: " + ignored);
        }
    }

    // Audit 2767: migrasi paksa SINKRON di titik verifikasi.
    // kuatkanHashDini berjalan async dan bisa tak sempat jalan
    // (proses mati sebelum antrean jalan) sehingga hash mentah
    // bertahan selamanya; di sini pemanggil - yang sudah
    // memegang KUNCI_PERCOBAAN - membungkusnya lebih dulu
    // sebelum verify dipanggil, jadi verify tak pernah lagi
    // berhadapan dengan format mentah di jalur aplikasi.
    // Nilai balik = nilai tersimpan yang siap diverifikasi.
    @SuppressLint("ApplySharedPref")
    public static String paksaMigrasiLegasi(Context ctx,
            SharedPreferences sp, String simpan) {
        if (ctx == null || sp == null
                || !PinCrypto.perluMigrasi(simpan)) {
            return simpan;
        }
        String bungkus = PinCrypto.bungkusLegasi(simpan);
        if (bungkus == null) {
            return simpan;
        }
        commitDenganCatatan(sp.edit().putString(KEY_PIN_HASH, bungkus),
                "migrasi paksa hash PIN");
        return bungkus;
    }
}
