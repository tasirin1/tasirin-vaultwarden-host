package com.tasirin.vaultwardenhost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PinCrypto {

    public static final int MAX_GAGAL = 5;

    // Audit 3548: batas atas panjang PIN yang diverifikasi.
    // Pasang PIN baru maks 64 aksara; 256 memberi ruang PIN
    // legasi sambil menolak tempelan raksasa yang dulu memicu
    // salinan berlipat + PBKDF2 dan OOM yang melewati lockout.
    static final int MAKS_PANJANG_PIN_VERIFIKASI = 256;

    static boolean panjangPinVerifikasiValid(int panjang) {
        return panjang > 0 && panjang <= MAKS_PANJANG_PIN_VERIFIKASI;
    }
    public static final long KUNCI_MS = 5 * 60_000;

    // Audit 1467: kunci bertingkat — tiap MAX_GAGAL kegagalan
    // tambahan menggandakan durasi kunci, dibatasi di sini.
    // Lockout datar lama memberi ±1.440 tebakan/hari selamanya;
    // ruang PIN 4 digit (10.000) habis dalam ±7 hari.
    public static final long KUNCI_MAKS_MS = 24L * 3600L * 1000L;

    public static long durasiKunciMs(int gagalSesudah) {
        if (gagalSesudah < MAX_GAGAL) {
            return 0;
        }
        int tingkat = (gagalSesudah - MAX_GAGAL) / MAX_GAGAL;
        long d = KUNCI_MS;
        for (int i = 0; i < tingkat && d < KUNCI_MAKS_MS; i++) {
            d = Math.min(d * 2, KUNCI_MAKS_MS);
        }
        return d;
    }

    private static final String PREFIX = "PBKDF2$";

    static final String PREFIX_BUNGKUS = "PBKDF2W$";

    private static final int ITERATIONS = 600_000;

    static final int ITERASI_LEGASI = 100_000;

    private static final class Acak {
        static final java.security.SecureRandom ISI = new java.security.SecureRandom();
    }

    private static volatile Boolean pabrikAda = null;

    static final int ITERASI_MINIMAL = 10_000;

    static final int MAKS_VERIFIKASI = 1_000_000;

    static final int HEKS_MAKSIMAL = 128;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;

    private PinCrypto() {
    }

    public static String hash(String pin) {
        if (pin == null) {
            pin = "";
        }
        byte[] salt = new byte[SALT_BYTES];
        Acak.ISI.nextBytes(salt);
        int iter = iterasiStandar();
        byte[] dk = derive(pin, salt, iter);
        return PREFIX + iter + "$" + hex(salt) + "$" + hex(dk);
    }

    // Audit 2801: varian char[] - pemanggil bisa
    // menolkan PIN-nya sesudah pakai; String tak bisa.
    public static String hash(char[] pin) {
        if (pin == null) {
            pin = new char[0];
        }
        byte[] salt = new byte[SALT_BYTES];
        Acak.ISI.nextBytes(salt);
        int iter = iterasiStandar();
        byte[] dk = deriveChars(pin, salt, iter);
        return PREFIX + iter + "$" + hex(salt) + "$" + hex(dk);
    }

    public static boolean isNewFormat(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    public static boolean perluMigrasi(String stored) {
        return stored != null && !stored.isEmpty()
                && !isNewFormat(stored) && !isFormatBungkus(stored);
    }

    static String bungkusLegasi(String stored) {
        String dalam = Util.rendahAscii(stored == null ? "" : stored.trim());
        if (!hashLegasiValidTernormalisasi(dalam)) {
            return null;
        }
        byte[] salt = new byte[SALT_BYTES];
        Acak.ISI.nextBytes(salt);
        int iter = iterasiStandar();
        byte[] dk = derive(dalam, salt, iter);
        return PREFIX_BUNGKUS + iter + "$" + hex(salt) + "$" + hex(dk);
    }

    private static boolean hashLegasiValidTernormalisasi(String l) {
        if (l == null || l.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = l.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    static boolean isFormatBungkus(String stored) {
        return stored != null && stored.startsWith(PREFIX_BUNGKUS);
    }

    public static boolean perluUpgradeHash(String stored) {
        if (stored == null || stored.isEmpty()) {
            return false;
        }
        if (isFormatBungkus(stored)) {
            return true;
        }
        if (!isNewFormat(stored)) {
            return true;
        }
        try {
            String[] parts = Util.pecahPin(stored);
            if (parts == null || parts.length != 4) {
                return true;
            }
            int iter = Integer.parseInt(parts[1]);

            byte[] salt = unhex(parts[2]);
            byte[] want = unhex(parts[3]);
            if (salt == null || want == null || salt.length != 16 || want.length != 32) {
                return true;
            }
            return iter < iterasiStandar();
        } catch (Exception e) {
            return true;
        }
    }

    public static boolean verify(String stored, String pin) {

        if (stored == null || stored.length() > 512) {
            return false;
        }

        if (stored.isEmpty() || pin == null
                || !panjangPinVerifikasiValid(pin.length())) {
            return false;
        }
        try {
            if (isNewFormat(stored)) {
                String[] parts = Util.pecahPin(stored);
                if (parts == null || parts.length != 4) {
                    return false;
                }
                return verifikasiPbkdf2(parts, pin);
            }
            if (isFormatBungkus(stored)) {
                String[] parts = Util.pecahPin(stored);
                if (parts == null || parts.length != 4) {
                    return false;
                }
                return verifikasiPbkdf2(parts, sha256(pin));
            }

            // Audit 2767: format mentah SHA-256(pin) tak lagi
            // diterima. Migrasi paksa PinGate.paksaMigrasiLegasi
            // membungkusnya sebelum verify di semua jalur
            // aplikasi; nilai mentah yang sampai di sini berarti
            // prefs diubah di luar aplikasi - gagal tertutup.
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    // Audit 2801: varian char[] dari verify - jalur
    // format baru murni char[] sampai PBKDF2; jalur
    // bungkus/legasi sesaat mematerialkan String untuk
    // sha256 (jembatan migrasi, pola Audit 2767).
    public static boolean verify(String stored, char[] pin) {
        if (stored == null || stored.length() > 512) {
            return false;
        }
        if (stored.isEmpty() || pin == null
                || !panjangPinVerifikasiValid(pin.length)) {
            return false;
        }
        try {
            if (isNewFormat(stored)) {
                String[] parts = Util.pecahPin(stored);
                if (parts == null || parts.length != 4) {
                    return false;
                }
                return verifikasiPbkdf2Chars(parts, pin);
            }
            String pinStr = new String(pin);
            if (isFormatBungkus(stored)) {
                String[] parts = Util.pecahPin(stored);
                if (parts == null || parts.length != 4) {
                    return false;
                }
                return verifikasiPbkdf2(parts, sha256(pinStr));
            }
            // Audit 2767: format mentah ditolak, sama seperti
            // varian String di atas.
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean verifikasiPbkdf2Chars(String[] parts, char[] input) {
        int iter;
        try {
            iter = Integer.parseInt(parts[1]);
        } catch (Exception e) {
            return false;
        }
        if (iter < ITERASI_MINIMAL || iter > MAKS_VERIFIKASI) {
            return false;
        }
        if (parts[2].length() > HEKS_MAKSIMAL || parts[3].length() > HEKS_MAKSIMAL) {
            return false;
        }
        byte[] salt = unhex(parts[2]);
        byte[] want = unhex(parts[3]);
        if (salt == null || want == null || salt.length != 16
                || want.length != 32) {
            return false;
        }
        byte[] got = deriveChars(input, salt, iter);
        if (MessageDigest.isEqual(got, want)) {
            return true;
        }
        if (semuaAscii(input)) {
            return false;
        }
        byte[] cadangan = deriveCadanganChars(input, salt, iter);
        return cadangan != null && MessageDigest.isEqual(cadangan, want);
    }

    private static boolean verifikasiPbkdf2(String[] parts, String input) {
        int iter;
        try {
            iter = Integer.parseInt(parts[1]);
        } catch (Exception e) {
            return false;
        }

        if (iter < ITERASI_MINIMAL || iter > MAKS_VERIFIKASI) {
            return false;
        }

        if (parts[2].length() > HEKS_MAKSIMAL || parts[3].length() > HEKS_MAKSIMAL) {
            return false;
        }
        byte[] salt = unhex(parts[2]);
        byte[] want = unhex(parts[3]);

        if (salt == null || want == null || salt.length != 16
                || want.length != 32) {
            return false;
        }
        byte[] got = derive(input, salt, iter);
        if (MessageDigest.isEqual(got, want)) {
            return true;
        }
        if (semuaAscii(input)) {
            return false;
        }
        byte[] cadangan = deriveCadangan(input, salt, iter);
        return cadangan != null && MessageDigest.isEqual(cadangan, want);
    }

    static boolean semuaAscii(String s) {
        if (s == null) {
            return true;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    static boolean semuaAscii(char[] s) {
        if (s == null) {
            return true;
        }
        for (int i = 0; i < s.length; i++) {
            if (s[i] > 0x7F) {
                return false;
            }
        }
        return true;
    }

    public static long sisaKunciMs(int gagal, long terkunciSampai, long sekarang) {
        if (gagal < MAX_GAGAL) {
            return 0;
        }
        if (terkunciSampai <= 0) {
            return durasiKunciMs(gagal);
        }
        if (sekarang >= terkunciSampai) {
            return 0;
        }
        return Math.min(terkunciSampai - sekarang, durasiKunciMs(gagal));
    }

    // Audit 3669: gagal mencapai ambang tetapi kedua
    // stempel kunci hilang/rusak (terbaca 0) - sisa kunci
    // konstan selamanya tanpa hitung mundur bergerak.
    public static boolean stempelKunciHilang(int gagal,
            long terkunciSampai, long terkunciElapsed) {
        return gagal >= MAX_GAGAL && terkunciSampai <= 0
                && terkunciElapsed <= 0;
    }

    public static long kunciBerikutnyaMs(int gagalSesudah, long sekarang) {
        if (gagalSesudah < MAX_GAGAL) {
            return 0;
        }
        return sekarang + durasiKunciMs(gagalSesudah);
    }

    public static long sisaKunciElapsed(long terkunciElapsed, long sekarangElapsed,
            int gagal) {
        long sisa = terkunciElapsed - sekarangElapsed;
        // Audit 1467: plafon kepercayaan stempel elapsed naik ke
        // KUNCI_MAKS_MS agar kunci bertingkat tetap dipercaya;
        // stempel warisan boot lain yang lebih jauh dari itu
        // tetap dianggap sampah.
        // Audit 1644: plafonnya durasi tingkat kunci yang
        // berjalan, bukan 24 jam datar — dalam satu boot sisa
        // tak mungkin melebihi durasi tingkat yang menulis
        // stempelnya, jadi selisih yang lebih besar pasti
        // warisan boot sebelumnya (elapsed mulai lagi dari ~0
        // sesudah reboot) dan tak boleh dipercaya.
        if (sisa <= 0 || sisa > durasiKunciMs(gagal)) {
            return 0;
        }
        return sisa;
    }

    public static boolean stempelElapsedBasi(long terkunciElapsed, long sekarangElapsed,
            int gagal) {
        return terkunciElapsed > 0
                && terkunciElapsed - sekarangElapsed > durasiKunciMs(gagal);
    }

    // Audit 1514: cadangan sesudah reboot dengan sisa wall
    // habis kini memakai durasi bertingkat menurut jumlah
    // gagal, bukan KUNCI_MS datar — jalur ini satu-satunya
    // yang terlewat dari eskalasi Audit 1467, jadi penyerang
    // bertingkat tinggi yang memicu reboot + jam maju hanya
    // menerima 5 menit, bukan tingkatnya sendiri.
    // Audit 1532: konsekuensi yang SADAR DITERIMA — bila
    // sisaWall sudah 0 (kunci sungguh kedaluwarsa) tetapi
    // perangkat reboot sebelum ada verifikasi sukses, kunci
    // dipersenjatai ulang sebesar durasi penuh tingkatnya
    // (plafon 24 jam). Cabang ini tak bisa membedakan
    // "kedaluwarsa sungguhan" dari "jam dimajukan penyerang"
    // dari data yang ada; potongan apa pun di jalur ini
    // adalah potongan juga bagi serangan jam, jadi arah
    // fail-closed dipertahankan dan biayanya — pengguna sah
    // yang menunggu penuh lalu reboot menunggu satu tingkat
    // lagi — diterima.
    public static long sisaKunciSesudahReboot(int gagal, long sisaWall) {
        return sisaWall > 0 ? sisaWall : durasiKunciMs(gagal);
    }

    public static long kunciElapsedBerikutnyaMs(int gagalSesudah, long sekarangElapsed) {
        if (gagalSesudah < MAX_GAGAL) {
            return 0;
        }
        return sekarangElapsed + durasiKunciMs(gagalSesudah);
    }

    static boolean pabrikHilangPermanen(Throwable t) {
        return t instanceof java.security.NoSuchAlgorithmException;
    }

    static boolean pabrikTersedia() {
        Boolean c = pabrikAda;
        if (c != null) {
            return c.booleanValue();
        }
        boolean ada;
        try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            ada = true;
        } catch (Exception e) {
            if (!pabrikHilangPermanen(e)) {

                return false;
            }
            ada = false;
        }
        pabrikAda = ada ? Boolean.TRUE : Boolean.FALSE;
        return ada;
    }

    static int iterasiStandar(boolean pabrik) {
        return pabrik ? ITERATIONS : ITERASI_LEGASI;
    }

    static int iterasiStandar() {
        return iterasiStandar(pabrikTersedia());
    }

    private static byte[] derive(String pin, byte[] salt, int iter) {

        char[] chars = pin == null ? new char[0] : pin.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iter, HASH_BITS);
        try {
            if (pabrikTersedia()) {
                try {
                    SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                    return f.generateSecret(spec).getEncoded();
                } catch (Exception e) {

                    if (pabrikHilangPermanen(e)) {
                        pabrikAda = Boolean.FALSE;
                    }
                }
            }

            return pbkdf2Manual(pin, salt, iter);
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(chars, '\0');
        }
    }

    static byte[] byteRendah(String pin) {
        if (pin == null) {
            return new byte[0];
        }
        byte[] hasil = new byte[pin.length()];
        for (int i = 0; i < pin.length(); i++) {
            hasil[i] = (byte) pin.charAt(i);
        }
        return hasil;
    }

    // Audit 2801: derive dari char[] - PBEKeySpec
    // menyalin array-nya sendiri, jadi array pemanggil
    // tak diubah di sini (pemanggil yang menolkan).
    // Jalur manual tanpa pabrik sesaat mematerialkan
    // String, sama seperti jalur legasi.
    private static byte[] deriveChars(char[] pin, byte[] salt, int iter) {
        if (pin == null) {
            pin = new char[0];
        }
        PBEKeySpec spec = new PBEKeySpec(pin, salt, iter, HASH_BITS);
        try {
            if (pabrikTersedia()) {
                try {
                    SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                    return f.generateSecret(spec).getEncoded();
                } catch (Exception e) {
                    if (pabrikHilangPermanen(e)) {
                        pabrikAda = Boolean.FALSE;
                    }
                }
            }
            return pbkdf2Manual(new String(pin), salt, iter);
        } finally {
            spec.clearPassword();
        }
    }

    static byte[] deriveCadanganChars(char[] pin, byte[] salt, int iter) {
        if (pabrikTersedia()) {
            return pbkdf2Manual(new String(pin), salt, iter);
        }
        return pbkdf2ManualByte(byteRendahChars(pin), salt, iter);
    }

    static byte[] byteRendahChars(char[] pin) {
        if (pin == null) {
            return new byte[0];
        }
        byte[] hasil = new byte[pin.length];
        for (int i = 0; i < pin.length; i++) {
            hasil[i] = (byte) pin[i];
        }
        return hasil;
    }

    static byte[] deriveCadangan(String pin, byte[] salt, int iter) {
        if (pabrikTersedia()) {
            return pbkdf2Manual(pin, salt, iter);
        }
        return pbkdf2ManualByte(byteRendah(pin), salt, iter);
    }

    static byte[] pbkdf2Manual(String pin, byte[] salt, int iter) {
        byte[] sandi = pin == null
                ? new byte[0] : pin.getBytes(StandardCharsets.UTF_8);
        return pbkdf2ManualByte(sandi, salt, iter);
    }

    static byte[] pbkdf2ManualByte(byte[] sandi, byte[] salt, int iter) {
        if (iter < 1) {
            throw new IllegalStateException("PBKDF2 tidak tersedia");
        }
        if (sandi == null) {
            sandi = new byte[0];
        }
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(sandi, "HmacSHA256"));
            byte[] blok = new byte[salt.length + 4];
            System.arraycopy(salt, 0, blok, 0, salt.length);
            blok[salt.length + 3] = 1;

            byte[] u = mac.doFinal(blok);
            byte[] hasil = u.clone();
            byte[] keluar = new byte[u.length];
            for (int i = 1; i < iter; i++) {
                mac.update(u, 0, u.length);
                mac.doFinal(keluar, 0);
                for (int j = 0; j < hasil.length; j++) {
                    hasil[j] ^= keluar[j];
                }
                byte[] ganti = u;
                u = keluar;
                keluar = ganti;
            }
            return hasil;
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 tidak tersedia", e);
        } finally {
            java.util.Arrays.fill(sandi, (byte) 0);
        }
    }

    static String sha256(String pin) {
        try {

            java.security.MessageDigest md = Util.mdSha256();
            return hex(md.digest(pin.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }

    static String hex(byte[] data) {
        return Util.heks(data);
    }

    private static byte[] unhex(String s) {
        if (s == null || (s.length() & 1) != 0 || s.isEmpty()) {
            return null;
        }
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
