package com.tasirin.vaultwardenhost;

import java.io.File;
import java.io.IOException;

public final class Util {

    // Audit 1624: gelung baca-terbatas tadinya ditulis dua kali
    // (TgBackup.bacaTerbatas, SettingsActivity.readCapped) —
    // kini satu di sini.
    static byte[] bacaTerbatas(java.io.InputStream in, long batas, String pesan)
            throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(8192);
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > batas) {
                throw new IOException(pesan);
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    // Audit 1622: pencocok kunci ASCII pada posisi tertentu
    // tadinya ditulis tiga kali (LogActivity x2, ServerService)
    // — kini satu di sini.
    static boolean cocokAsciiPada(String teks, int pos, String kunci) {
        int m = kunci.length();
        if (pos + m > teks.length()) {
            return false;
        }
        for (int j = 0; j < m; j++) {
            if (!samaHurufAscii(teks.charAt(pos + j), kunci.charAt(j))) {
                return false;
            }
        }
        return true;
    }

    // Audit 1621: appendUiLog kedua activity tadinya salinan
    // (salinan Settings kehilangan penjaga null) — kini satu di
    // sini; mengembalikan stempel segar terakhir yang baru.
    static long catatLogTerjadwal(String line, long terakhir,
            android.os.Handler ui, Runnable segarkan) {
        if (line == null) {
            return terakhir;
        }
        ServerService.catatLog(line);
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - terakhir > 500) {
            ui.post(segarkan);
            return now;
        }
        return terakhir;
    }

    public static final long BATAS_UNZIP_WEBVAULT = 300L * 1024 * 1024;

    public static final long BATAS_UNZIP_RESTORE = 200L * 1024 * 1024;

    public static final int BATAS_JUMLAH_ENTRI = 20000;

    private Util() {
    }

    private static final java.util.concurrent.RejectedExecutionHandler TOLAK_BERLOG =
            penanganAntreanPenuh("Util");

    public static java.util.concurrent.RejectedExecutionHandler penanganAntreanPenuh(
            final String tag) {
        final String t = tag == null ? "Util" : tag;
        return new java.util.concurrent.RejectedExecutionHandler() {
            @Override public void rejectedExecution(Runnable r,
                    java.util.concurrent.ThreadPoolExecutor e) {
                try {
                    android.util.Log.w(t, "Antrean penuh, tugas baru ditolak");
                } catch (Exception ignored) {
                }
                throw new java.util.concurrent.RejectedExecutionException(
                        t + ": antrean penuh");
            }
        };
    }

    private static java.util.concurrent.ExecutorService buatPool(
            int ukuran, int antrean, final String nama) {
        java.util.concurrent.ThreadPoolExecutor p =
                new java.util.concurrent.ThreadPoolExecutor(ukuran, ukuran, 60L,
                        java.util.concurrent.TimeUnit.SECONDS,
                        new java.util.concurrent.LinkedBlockingQueue<Runnable>(antrean),
                        r -> {
                            Thread t = new Thread(r, nama);
                            t.setDaemon(true);
                            return t;
                        }, TOLAK_BERLOG);
        p.allowCoreThreadTimeOut(true);
        return p;
    }

    private static final java.util.concurrent.ExecutorService BG_RINGAN =
            buatPool(3, 32, "vw-ui-bg");

    private static final java.util.concurrent.ExecutorService BG_LAMA =
            buatPool(2, 16, "vw-bg-lama");

    private static final java.util.concurrent.ExecutorService BG_PIN =
            buatPool(1, 8, "vw-pin");

    private static final java.util.concurrent.ExecutorService BG_CEK =
            buatPool(1, 4, "vw-cek");

    public static boolean jalankanLama(Runnable r) {
        if (r == null) {
            return false;
        }
        try {
            BG_LAMA.execute(r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean jalankanCek(Runnable r) {
        if (r == null) {
            return false;
        }
        try {
            BG_CEK.execute(r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean jalankanPin(Runnable r) {
        if (r == null) {
            return false;
        }
        try {
            BG_PIN.execute(r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static java.util.concurrent.Future<?> kirimPin(Runnable r) {
        if (r == null) {
            return null;
        }
        try {
            return BG_PIN.submit(r);
        } catch (Exception e) {
            return null;
        }
    }

    public static java.security.MessageDigest mdSha256() throws Exception {
        return java.security.MessageDigest.getInstance("SHA-256");
    }

    static final char[] HEKS = "0123456789abcdef".toCharArray();

    static String hex12(long v) {
        char[] o = new char[12];
        for (int i = 11; i >= 0; i--) {
            o[i] = HEKS[(int) (v & 15)];
            v >>>= 4;
        }
        return new String(o);
    }

    static String heks(byte[] data) {
        if (data == null) {
            return "";
        }
        char[] o = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            o[i * 2] = HEKS[v >>> 4];
            o[i * 2 + 1] = HEKS[v & 15];
        }
        return new String(o);
    }

    public static String rendahAscii(String s) {
        if (s == null) {
            return "";
        }
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                char[] o = s.toCharArray();
                o[i] = (char) (c + 32);
                for (int j = i + 1; j < n; j++) {
                    char d = o[j];
                    if (d >= 'A' && d <= 'Z') {
                        o[j] = (char) (d + 32);
                    }
                }
                return new String(o);
            }
        }
        return s;
    }

    static boolean numerik4Plus(String s) {
        if (s == null || s.length() < 4) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static boolean pinKataValid(String s) {
        if (s == null || s.length() < 4) {
            return false;
        }
        boolean digit = false;
        boolean simbol = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ') {
                return false;
            }
            if (c >= '0' && c <= '9') {
                digit = true;
            } else if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                simbol = true;
            }
        }
        return digit || simbol;
    }

    // Audit 2799: pola PIN lemah yang paling umum ditebak -
    // struktural, tanpa daftar hafalan: semua aksara sama
    // (0000/1111), urutan digit naik/turun selangkah penuh
    // (1234/4321/98765), dan blok separuh berulang persis
    // (1212/123123). Hanya untuk PASANG PIN baru.
    static boolean pinLemah(String s) {
        if (s == null || s.length() < 4) {
            return false;
        }
        boolean sama = true;
        boolean naik = true;
        boolean turun = true;
        boolean digitSemua = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != s.charAt(0)) {
                sama = false;
            }
            if (c < '0' || c > '9') {
                digitSemua = false;
            }
            if (i > 0) {
                int selisih = c - s.charAt(i - 1);
                if (selisih != 1) {
                    naik = false;
                }
                if (selisih != -1) {
                    turun = false;
                }
            }
        }
        if (sama) {
            return true;
        }
        if (digitSemua && (naik || turun)) {
            return true;
        }
        // Audit 3546: pengulangan periode pendek apa pun
        // (121212 periode 2, abcabcabc periode 3) dan urutan
        // huruf/rangkaian naik-turun berurutan (abcd, abcd1234,
        // dcba4321) dulu lolos. Periode dicek semua p <= separuh;
        // rangkaian = potongan maksimal berselisih tetap +1/-1,
        // lemah bila seluruh PIN terdiri dari rangkaian >= 3.
        for (int p = 1; p <= s.length() / 2; p++) {
            boolean ulang = true;
            for (int i = p; i < s.length(); i++) {
                if (s.charAt(i) != s.charAt(i - p)) {
                    ulang = false;
                    break;
                }
            }
            if (ulang) {
                return true;
            }
        }
        return rangkaianBerurutanLemah(s, 1)
                || rangkaianBerurutanLemah(s, -1);
    }

    // Audit 3546: seluruh string terpotong menjadi rangkaian
    // berselisih tetap (naik +1 / turun -1) yang masing-masing
    // panjangnya >= 3, mis. abcd1234 = abcd + 1234.
    static boolean rangkaianBerurutanLemah(String s, int selisih) {
        int panjangRangkaian = 1;
        for (int i = 1; i < s.length(); i++) {
            if (s.charAt(i) - s.charAt(i - 1) == selisih) {
                panjangRangkaian++;
            } else {
                if (panjangRangkaian < 3) {
                    return false;
                }
                panjangRangkaian = 1;
            }
        }
        return panjangRangkaian >= 3;
    }

    // Audit 2799: aturan PASANG PIN baru - sama seperti
    // pinKataValid (yang dipakai jalur bot) ditambah batas
    // atas 64 aksara dan penolakan pola lemah pinLemah.
    // Hanya untuk memasang/mengganti PIN; verifikasi PIN
    // lama tidak memakai ini agar PIN yang terpasang
    // sebelum aturan ada tetap bisa membuka.
    static boolean pinBaruValid(String s) {
        return pinKataValid(s) && s.length() <= 64 && !pinLemah(s);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, ThreadLocal<java.text.SimpleDateFormat>> FMT_CACHE =
            new java.util.concurrent.ConcurrentHashMap<String, ThreadLocal<java.text.SimpleDateFormat>>();

    public static String formatTanggal(String pola, java.util.Date t) {
        if (pola == null || t == null) {
            return "";
        }
        try {
            ThreadLocal<java.text.SimpleDateFormat> tl = FMT_CACHE.get(pola);
            if (tl == null) {
                final String pe = pola;
                ThreadLocal<java.text.SimpleDateFormat> buat =
                        new ThreadLocal<java.text.SimpleDateFormat>() {
                    @Override protected java.text.SimpleDateFormat initialValue() {
                        return new java.text.SimpleDateFormat(pe, java.util.Locale.US);
                    }
                };
                ThreadLocal<java.text.SimpleDateFormat> menang =
                        FMT_CACHE.putIfAbsent(pola, buat);
                tl = menang != null ? menang : buat;
            }
            return tl.get().format(t);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static final ThreadLocal<java.text.SimpleDateFormat> FMT_STB_ID =
            new ThreadLocal<java.text.SimpleDateFormat>() {
                @Override protected java.text.SimpleDateFormat initialValue() {
                    return new java.text.SimpleDateFormat("d MMM yyyy HH:mm",
                            new java.util.Locale("id", "ID"));
                }
            };

    public static String tanggalStb(long kiniMs) {
        try {
            return FMT_STB_ID.get().format(new java.util.Date(kiniMs));
        } catch (Exception ignored) {
            return String.valueOf(kiniMs);
        }
    }

    public static String formatTanggalSekarang(String pola) {
        try {
            return formatTanggal(pola, new java.util.Date());
        } catch (Exception ignored) {
            return "";
        }
    }

    private static volatile android.os.Handler HANDLER_UTAMA = null;

    private static final Object KUNCI_HANDLER = new Object();

    private static android.os.Handler handlerUtama() {
        try {
            android.os.Looper looper = android.os.Looper.getMainLooper();
            if (looper == null) {
                return null;
            }
            android.os.Handler h = HANDLER_UTAMA;
            if (h == null || h.getLooper() != looper) {
                synchronized (KUNCI_HANDLER) {
                    h = HANDLER_UTAMA;
                    if (h == null || h.getLooper() != looper) {
                        h = new android.os.Handler(looper);
                        HANDLER_UTAMA = h;
                    }
                }
            }
            return h;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean postTunda(Runnable r, long tundaMs) {
        if (r == null) {
            return false;
        }
        try {
            android.os.Handler h = handlerUtama();
            if (h == null) {
                return false;
            }
            return h.postDelayed(r, tundaMs);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void postUtama(Runnable r) {
        if (r == null) {
            return;
        }
        try {
            android.os.Handler h = handlerUtama();
            if (h == null) {
                return;
            }
            h.post(r);
        } catch (Exception ignored) {
        }
    }

    public static boolean batalkanTunda(Runnable r) {
        if (r == null) {
            return false;
        }
        try {

            android.os.Handler h = handlerUtama();
            if (h == null) {
                return false;
            }
            h.removeCallbacks(r);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static final long JEDA_ESKALASI_WATCHDOG_MS = 2000L;

    static String ringkasUrlTanpaQuery(String url) {
        if (url == null) {
            return "null";
        }
        int potong = url.length();
        int q = url.indexOf('?');
        if (q >= 0) {
            potong = Math.min(potong, q);
        }
        int f = url.indexOf('#');
        if (f >= 0) {
            potong = Math.min(potong, f);
        }
        return url.substring(0, potong);
    }

    // Audit 2986: batas probe --version bersama -
    // dulu literal 10000 terpisah di dua berkas dan
    // terlalu ketat untuk STB lambat sesudah reboot.
    public static final long BATAS_PROBE_VERSI_MS = 30_000;

    public static Thread pasangWatchdogProses(final Process proc,
            final java.util.concurrent.atomic.AtomicBoolean selesai,
            final long timeoutMs, final String nama) {
        Thread w = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Thread.sleep(Math.max(0, timeoutMs));
                } catch (InterruptedException e) {
                    return;
                }
                try {
                    if ((selesai == null || !selesai.get()) && proc != null) {
                        proc.destroy();
                        // Audit 2615: eskalasi paksa bila proses
                        // mengabaikan destroy() - pola yang sama
                        // dengan ServerService.matikanProsesTegas.
                        try {
                            Thread.sleep(JEDA_ESKALASI_WATCHDOG_MS);
                        } catch (InterruptedException e) {
                            return;
                        }
                        if (selesai == null || !selesai.get()) {
                            if (android.os.Build.VERSION.SDK_INT
                                    >= android.os.Build.VERSION_CODES.O) {
                                proc.destroyForcibly();
                            } else {
                                proc.destroy();
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        }, nama == null || nama.isEmpty() ? "vw-watchdog" : nama);
        try {
            w.setDaemon(true);
            w.start();
        } catch (Exception e) {
            android.util.Log.w("Util", "Watchdog proses gagal dimulai: " + e);
        }
        return w;
    }

    public static String[] pecahPin(String s) {
        if (s == null) {
            return null;
        }
        int a = s.indexOf('$');
        if (a < 0) {
            return null;
        }
        int b = s.indexOf('$', a + 1);
        if (b < 0) {
            return null;
        }
        int c = s.indexOf('$', b + 1);
        if (c < 0 || s.indexOf('$', c + 1) >= 0) {
            return null;
        }
        String[] out = new String[4];
        out[0] = s.substring(0, a);
        out[1] = s.substring(a + 1, b);
        out[2] = s.substring(b + 1, c);
        out[3] = s.substring(c + 1);
        return out;
    }

    public static boolean mengandungAbaikanHuruf(String hay, String needle) {
        if (hay == null || needle == null || needle.isEmpty() || hay.length() < needle.length()) {
            return false;
        }

        boolean ascii = true;
        for (int k = 0; k < needle.length(); k++) {
            if (needle.charAt(k) >= 128) {
                ascii = false;
                break;
            }
        }
        if (ascii) {
            return cocokAscii(hay, needle);
        }
        int n = hay.length() - needle.length();
        for (int i = 0; i <= n; i++) {
            if (hay.regionMatches(true, i, needle, 0, needle.length())) {
                return true;
            }
        }
        return false;
    }

    public static boolean cocokAscii(String hay, String needle) {
        if (hay == null || needle == null) {
            return false;
        }
        int n = hay.length() - needle.length();
        for (int i = 0; i <= n; i++) {
            int j = 0;
            while (j < needle.length() && samaHurufAscii(hay.charAt(i + j), needle.charAt(j))) {
                j++;
            }
            if (j >= needle.length()) {
                return true;
            }
        }
        return false;
    }

    static boolean samaHurufAscii(char a, char b) {
        if (a == b) {
            return true;
        }
        if (a >= 'A' && a <= 'Z') {
            a = (char) (a + 32);
        }
        if (b >= 'A' && b <= 'Z') {
            b = (char) (b + 32);
        }
        return a == b;
    }

    public static boolean jalankanBg(Runnable r) {
        if (r == null) {
            return false;
        }
        try {
            BG_RINGAN.execute(r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean angkaBulat(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        int i = 0;
        char depan = s.charAt(0);
        if (depan == '+' || depan == '-') {
            i = 1;
        }
        if (i >= s.length()) {
            return false;
        }
        for (; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    static boolean semuaDigit(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public static String amanTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static volatile boolean peringatanUsernameSudah = false;

    public static boolean cocokChat(String config, long id, String username) {
        // Audit 3759: id chat 0 tak pernah ada di Telegram -
        // config impor tg_chat=0 tak boleh cocok dengan update
        // cacat tanpa chat.id (id bawaan 0 di jalur mana pun).
        if (config == null || id == 0) {
            return false;
        }
        String c = config.trim();
        if (c.isEmpty()) {
            return false;
        }

        if (c.startsWith("+")) {
            // Audit 3620: awalan + hanya sah untuk id positif
            // digit murni - bentuk mustahil ditolak seperti
            // chatTunggalValid.
            String sisa = c.substring(1).trim();
            if (!semuaDigit(sisa)) {
                return false;
            }
            c = sisa;
        }

        if (c.length() > 1 && c.startsWith("0")) {
            return false;
        }

        if (angkaBulat(c)) {
            try {
                return id == Long.parseLong(c);
            } catch (NumberFormatException ignored) {
            }
        }
        String norm = c.startsWith("@") ? c.substring(1) : c;
        if (norm.isEmpty() || username == null) {
            return false;
        }

        if (semuaDigit(norm)) {

            if (norm.length() > 19) {
                return false;
            }
            try {
                if (norm.length() > 1 && norm.startsWith("0")) {
                    return false;
                }
                return id == Long.parseLong(norm);
            } catch (NumberFormatException e) {
                return false;
            }
        }

        if (!peringatanUsernameSudah) {
            peringatanUsernameSudah = true;
            try {
                android.util.Log.w("Util", "[tg] Chat bot memakai username (@"
                        + norm + "), bukan ID numerik. Username bisa diklaim"
                        + " ulang orang lain — ganti ke ID numerik di pengaturan.");
            } catch (Throwable ignored) {
            }
        }

        String u = username.trim();
        if (u.startsWith("@") && u.length() > 1) {
            u = u.substring(1);
        }
        return norm.equalsIgnoreCase(u);
    }

    public static final int MAKS_CHAT_TUJUAN = 5;

    public static final int BATAS_ENTRI_CHAT = 32;

    public static java.util.List<String> pecahDaftarChat(String config) {
        java.util.List<String> hasil = new java.util.ArrayList<String>();
        if (config == null) {
            return hasil;
        }

        java.util.Set<String> terlihat = new java.util.HashSet<String>();
        int n = config.length();
        int awal = -1;
        for (int i = 0; i <= n; i++) {
            char c = i < n ? config.charAt(i) : ',';
            boolean pisah = c == ',' || c == ';' || c == '\n' || c == '\r'
                    || c == '\t' || c == ' ';
            if (pisah) {
                if (awal >= 0) {
                    String potong = config.substring(awal, i).trim();
                    if (!potong.isEmpty() && terlihat.add(potong)) {
                        hasil.add(potong);
                        if (hasil.size() >= BATAS_ENTRI_CHAT) {
                            break;
                        }
                    }
                    awal = -1;
                }
            } else if (awal < 0) {
                awal = i;
            }
        }
        return hasil;
    }

    public static boolean cocokChatBanyak(String config, long id, String username) {
        java.util.List<String> daftar = pecahDaftarChat(config);
        for (int i = 0; i < daftar.size(); i++) {
            if (cocokChat(daftar.get(i), id, username)) {
                return true;
            }
        }
        return false;
    }

    // Audit 3392: migrasi grup -> supergroup mengubah id chat -
    // Telegram mengirim migrate_to_chat_id di grup lama (chat = id
    // lama) dan migrate_from_chat_id di supergroup baru (chat = id
    // baru); tanpa pemetaan ini bot bisu selamanya sesudah migrasi.
    static long idMigrasiKe(org.json.JSONObject msg) {
        if (msg == null) {
            return 0;
        }
        long ke = msg.optLong("migrate_to_chat_id", 0);
        if (ke != 0) {
            return ke;
        }
        if (msg.optLong("migrate_from_chat_id", 0) != 0) {
            org.json.JSONObject c = msg.optJSONObject("chat");
            return c == null ? 0 : c.optLong("id", 0);
        }
        return 0;
    }

    // Audit 3392: pasangan idMigrasiKe - id lama yang ditinggalkan.
    static long idMigrasiDari(org.json.JSONObject msg) {
        if (msg == null) {
            return 0;
        }
        if (msg.optLong("migrate_to_chat_id", 0) != 0) {
            org.json.JSONObject c = msg.optJSONObject("chat");
            return c == null ? 0 : c.optLong("id", 0);
        }
        return msg.optLong("migrate_from_chat_id", 0);
    }

    // Audit 3392: ganti satu entri id di daftar chat (koma/titik-koma/
    // spasi/baris-baru) dengan id baru; entri lain utuh, username tak
    // tersentuh, duplikat hasil ganti dibuang.
    static String gantiIdChat(String config, long lama, long baru) {
        if (config == null || config.isEmpty()
                || lama == 0 || baru == 0 || lama == baru) {
            return config;
        }
        // Audit 3545: ganti token di tempat pada teks asli -
        // membangun ulang dari pecahDaftarChat membuang entri
        // ke-33+ (batas 32) dan duplikat diam-diam pada konfig
        // impor/rusak. Pemisah dan entri lain utuh persis.
        boolean baruSudahAda = false;
        for (String entri : pecahDaftarChat(config)) {
            if (cocokChat(entri, baru, "")) {
                baruSudahAda = true;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        boolean ganti = false;
        int n = config.length();
        int awal = -1;
        for (int i = 0; i <= n; i++) {
            char c = i < n ? config.charAt(i) : ',';
            boolean pisah = c == ',' || c == ';' || c == '\n' || c == '\r'
                    || c == '\t' || c == ' ';
            if (pisah) {
                if (awal >= 0) {
                    String potong = config.substring(awal, i);
                    if (cocokChat(potong, lama, "")) {
                        if (!baruSudahAda) {
                            sb.append(baru);
                            baruSudahAda = true;
                        }
                        ganti = true;
                    } else {
                        sb.append(potong);
                    }
                    awal = -1;
                }
                if (i < n) {
                    sb.append(c);
                }
            } else if (awal < 0) {
                awal = i;
            }
        }
        return ganti ? sb.toString() : config;
    }

    static int bandingDigit(String a, String b) {
        for (int i = 0; i < a.length() && i < b.length(); i++) {
            char x = a.charAt(i);
            char y = b.charAt(i);
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        if (a.length() == b.length()) {
            return 0;
        }
        return a.length() < b.length() ? -1 : 1;
    }

    // Audit 2831: nomor telepon Indonesia format
    // internasional (62 + 9..13 digit) lolos sebagai chat
    // ID padahal pasti "chat not found" di API Telegram.
    public static boolean miripNomorTelepon(String entri) {
        if (entri == null) {
            return false;
        }
        String t = entri.trim();
        if (t.startsWith("+")) {
            t = t.substring(1);
        }
        if (t.length() < 11 || t.length() > 15 || !t.startsWith("62")) {
            return false;
        }
        return semuaDigit(t);
    }

    public static boolean chatTunggalValid(String entri) {
        if (entri == null) {
            return false;
        }
        String t = entri.trim();
        if (t.isEmpty() || t.length() > 64) {
            return false;
        }
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c <= ' ' || c == 127) {
                return false;
            }
        }
        // Audit 3545: "+-123" bukan ID maupun username sah.
        if (t.startsWith("+-") || t.startsWith("-+")) {
            return false;
        }
        String isi = t;
        if (isi.startsWith("+")) {
            // Audit 3758: awalan + hanya sah untuk id digit
            // positif - "+@username"/"+username" lolos validasi
            // dulu tapi tak pernah cocok di cocokChat.
            if (!semuaDigit(isi.substring(1))) {
                return false;
            }
            isi = isi.substring(1);
        }
        if (isi.isEmpty()) {
            return false;
        }

        boolean negatif = isi.startsWith("-");
        String angka = negatif ? isi.substring(1) : isi;
        if (!angka.isEmpty() && semuaDigit(angka)) {
            // Audit 3545: id 0/-0 tak pernah ada di Telegram.
            if ("0".equals(angka)) {
                return false;
            }
            if (angka.length() > 19) {
                return false;
            }
            if (angka.length() > 1 && angka.startsWith("0")) {
                return false;
            }

            if (angka.length() == 19) {
                String batas = negatif ? "9223372036854775808"
                        : "9223372036854775807";
                if (bandingDigit(angka, batas) > 0) {
                    return false;
                }
            }
            return true;
        }
        String nama = isi.startsWith("@") ? isi.substring(1) : isi;
        if (nama.isEmpty() || semuaDigit(nama) || nama.length() < 5
                || nama.length() > 32) {
            return false;
        }
        // Audit 3545: username Telegram wajib diawali huruf.
        char awalNama = nama.charAt(0);
        if (!((awalNama >= 'A' && awalNama <= 'Z')
                || (awalNama >= 'a' && awalNama <= 'z'))) {
            return false;
        }
        for (int i = 0; i < nama.length(); i++) {
            char c = nama.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    public static boolean daftarPerluAnggapGrup(String config) {
        java.util.List<String> daftar = pecahDaftarChat(config);
        for (int i = 0; i < daftar.size(); i++) {
            if (chatPerluAnggapGrup(daftar.get(i))) {
                return true;
            }
        }
        return false;
    }

    public static boolean chatAdalahGrup(String config) {
        if (config == null) {
            return false;
        }
        String c = config.trim();
        if (c.isEmpty() || c.startsWith("@")) {
            return false;
        }
        if (c.startsWith("+")) {
            // Audit 3758: "+-123" bukan grup - awalan + hanya
            // untuk id digit positif, sama seperti cocokChat.
            String sisa = c.substring(1).trim();
            if (!semuaDigit(sisa)) {
                return false;
            }
            c = sisa;
        }

        if (!angkaBulat(c)) {
            return false;
        }
        try {
            return Long.parseLong(c) < 0;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public static boolean chatPerluAnggapGrup(String config) {
        if (chatAdalahGrup(config)) {
            return true;
        }
        if (config == null) {
            return false;
        }
        String c = config.trim();
        if (c.isEmpty()) {
            return false;
        }
        if (c.startsWith("+")) {
            // Audit 3758: "+-123"/"+@username" tak sah sebagai
            // id positif - perlakukan seperti username (anggap
            // grup, fail-closed), bukan id negatif/positif.
            String sisa = c.substring(1).trim();
            if (!semuaDigit(sisa)) {
                return true;
            }
            c = sisa;
        }
        String norm = c.startsWith("@") ? c.substring(1) : c;
        if (norm.isEmpty()) {
            return false;
        }

        if (!angkaBulat(norm)) {
            return true;
        }
        try {
            return Long.parseLong(norm) < 0;
        } catch (NumberFormatException ignored) {

            return true;
        }
    }

    public static boolean pesanSegar(long dateMs, long sekarang, long basiMs) {

        if (dateMs <= 0) {
            return false;
        }
        if (dateMs > sekarang + Math.max(0, basiMs)) {
            return false;
        }
        if (dateMs > sekarang) {
            return true;
        }
        return sekarang - dateMs <= basiMs;
    }

    public static boolean bolehIkutiRedirect(String asal, String lokasi) {
        if (lokasi == null || lokasi.isEmpty()) {
            return false;
        }
        String l = lokasi.trim();
        if (l.startsWith("//")) {

            return hostSama(asal, l.substring(2));
        }
        if (l.startsWith("/")) {
            return true;
        }
        int kol = l.indexOf(':');
        if (kol < 0) {
            return true;
        }
        return "https".equals(rendahAscii(l.substring(0, kol)));
    }

    public static boolean hostGithubAman(String host) {
        if (host == null) {
            return false;
        }

        String kupas = kupasHostPort(host.trim());
        if (kupas == null || kupas.isEmpty()) {
            return false;
        }
        String h = rendahAscii(normalisasiHost(kupas));
        if (h.isEmpty()) {
            return false;
        }
        if (h.equals("github.com") || h.equals("api.github.com")
                || h.equals("codeload.github.com")
                || h.equals("objects.githubusercontent.com")
                || h.equals("release-assets.githubusercontent.com")) {
            return true;
        }

        if (h.startsWith("github-production-release-asset-")
                && h.endsWith(".githubusercontent.com")) {
            return true;
        }
        return false;
    }

    public static boolean hostTelegramAman(String host) {
        if (host == null) {
            return false;
        }
        String kupas = kupasHostPort(host.trim());
        if (kupas == null || kupas.isEmpty()) {
            return false;
        }
        String h = rendahAscii(normalisasiHost(kupas));
        if (h.isEmpty()) {
            return false;
        }
        if (h.equals("telegram.org") || h.endsWith(".telegram.org")) {
            return true;
        }
        return h.equals("cdn-telegram.org") || h.endsWith(".cdn-telegram.org");
    }

    public static boolean bolehIkutiRedirectTelegram(String asal, String lokasi) {
        return bolehIkutiRedirectHost(asal, lokasi, true);
    }

    public static boolean bolehIkutiRedirectGithub(String asal, String lokasi) {
        return bolehIkutiRedirectHost(asal, lokasi, false);
    }

    private static boolean bolehIkutiRedirectHost(String asal, String lokasi, boolean telegram) {
        if (!bolehIkutiRedirect(asal, lokasi)) {
            return false;
        }
        if (lokasi == null) {
            return false;
        }
        String l = lokasi.trim();

        if (l.startsWith("/")) {
            return true;
        }
        int kol = l.indexOf(':');
        try {
            if (kol < 0) {
                String gabung = sambungRedirect(asal, l);
                String host = new java.net.URL(gabung).getHost();
                return telegram ? hostTelegramAman(host) : hostGithubAman(host);
            }
            if (!"https".equals(rendahAscii(l.substring(0, kol)))) {
                return false;
            }
            String host = new java.net.URL(l).getHost();
            return telegram ? hostTelegramAman(host) : hostGithubAman(host);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean hostSama(String asal, String sisa) {
        if (asal == null || sisa == null || sisa.isEmpty()) {
            return false;
        }
        try {
            String hostAsal = new java.net.URL(asal.trim()).getHost();
            if (hostAsal == null || hostAsal.isEmpty()) {
                return false;
            }
            int ujung = sisa.length();
            for (int i = 0; i < sisa.length(); i++) {
                char c = sisa.charAt(i);
                if (c == '/' || c == '?' || c == '#') {
                    ujung = i;
                    break;
                }
            }
            String host = kupasHostPort(sisa.substring(0, ujung));
            return host != null && !host.isEmpty()
                    && host.equalsIgnoreCase(normalisasiHost(hostAsal));
        } catch (Exception e) {
            return false;
        }
    }

    static String kupasHostPort(String hostPort) {
        if (hostPort == null || hostPort.isEmpty()) {
            return null;
        }
        if (hostPort.charAt(0) == '[') {
            int tutup = hostPort.indexOf(']');
            if (tutup < 0) {
                return null;
            }
            String ekor = hostPort.substring(tutup + 1);
            if (!ekor.isEmpty() && !(ekor.charAt(0) == ':' && semuaDigit(ekor.substring(1)))) {
                return null;
            }
            String dalam = hostPort.substring(1, tutup);
            return dalam.isEmpty() ? null : dalam;
        }
        int titikDua = 0;
        for (int i = 0; i < hostPort.length(); i++) {
            if (hostPort.charAt(i) == ':') {
                titikDua++;
            }
        }
        if (titikDua > 1) {
            return hostPort;
        }
        if (titikDua == 1) {
            int i = hostPort.indexOf(':');
            String h = hostPort.substring(0, i);
            String port = hostPort.substring(i + 1);

            if (h.isEmpty() || port.isEmpty() || !semuaDigit(port)) {
                return null;
            }
            return h;
        }
        return hostPort;
    }

    static String normalisasiHost(String host) {
        if (host == null) {
            return "";
        }
        String h = host.trim();
        if (h.length() >= 2 && h.charAt(0) == '['
                && h.charAt(h.length() - 1) == ']') {
            return h.substring(1, h.length() - 1);
        }
        return h;
    }

    public static String sambungRedirect(String dasar, String lokasi) {
        if (lokasi == null) {
            return dasar;
        }
        String l = lokasi.trim();
        if (l.regionMatches(true, 0, "https://", 0, 8)) {
            return l;
        }

        if (l.regionMatches(true, 0, "http://", 0, 7)) {
            return dasar;
        }
        if (l.startsWith("//")) {

            try {
                java.net.URL u = new java.net.URL(dasar);
                return u.getProtocol() + ":" + l;
            } catch (Exception e) {
                return dasar;
            }
        }
        if (l.startsWith("/")) {
            try {
                java.net.URL u = new java.net.URL(dasar);
                return u.getProtocol() + "://" + u.getHost()
                        + (u.getPort() < 0 ? "" : ":" + u.getPort()) + l;
            } catch (Exception e) {

                return dasar;
            }
        }
        try {
            return new java.net.URL(new java.net.URL(dasar), l).toString();
        } catch (Exception e) {
            return dasar;
        }
    }

    public static boolean bolehHapusFile(File cacheDir, File filesDir, File target) {
        if (target == null) {
            return false;
        }
        try {
            String kanon = target.getCanonicalPath();
            if (cacheDir != null) {
                String c = cacheDir.getCanonicalPath();
                if (kanon.startsWith(c + File.separator)) {
                    return true;
                }
            }
            if (filesDir != null) {
                String f = filesDir.getCanonicalPath();
                if (kanon.startsWith(f + File.separator)) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    public static long tambahUkuranUnzip(long total, long tambah, long batas,
            int jumlah, int batasJumlah) throws IOException {
        if (jumlah > batasJumlah) {
            throw new IOException("Terlalu banyak entri zip (" + jumlah + ").");
        }
        long t = Math.max(0, tambah);
        if (total > Long.MAX_VALUE - t) {
            throw new IOException("Ukuran unzip melebihi batas " + batas + " byte.");
        }
        long hasil = total + t;
        if (hasil > batas) {
            throw new IOException("Ukuran unzip melebihi batas " + batas + " byte.");
        }
        return hasil;
    }
}
