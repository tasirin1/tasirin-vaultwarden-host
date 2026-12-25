# Panduan pengelolaan repo (untuk AI)

> ⚠ **ATURAN NO. 1 — DILARANG KERAS BUILD DI LOKAL.**
> AI yang mengelola repo ini **tidak boleh** menjalankan `./gradlew`,
> `gradle`, `apktool`, `javac`/`kotlinc`, emulator, `adb install`, atau
> perintah build/test/lint Android apa pun di mesin lokal — tanpa kecuali,
> bahkan "cuma cek sebentar" atau "cuma unit test". Build lokal butuh
> SDK/NDK/Rust/toolchain khusus dan hasilnya **tidak mewakili release**.
> Satu-satunya cara build, test, lint, dan rilis: **push ke `main`**,
> lalu workflow GitHub Actions yang mengerjakan semuanya.
> Verifikasi lokal yang diizinkan hanya yang tanpa toolchain Android:
> membaca kode, `grep`/`rg`, `git diff`/`git log`, parse XML polos, serta
> menjalankan `python3 tools/verifikasi-patch.py` dan
> `bash scripts/cek-cepat.sh` (keduanya dirancang tanpa toolchain; wajib
> lolos sebelum push agar hemat menit CI).
> Pelanggaran aturan ini = pengerjaan dianggap gagal.

Baca file ini **SEBELUM** mengubah, memperbaiki, atau mengelola repository ini.
Panduan lengkap untuk pengguna ada di `README.md` (Inggris, default),
`README.id.md` (Indonesia), dan `README.ru.md` (Rusia) — jaga ketiganya
sinkron dengan fitur terbaru.
Riwayat perubahan dicatat di `CHANGELOG.md` (update manual per commit penting).
**Memori terpusat:** repo ini terhubung ke repo memori pusat `tasirin1/memori-agents-ai` (privat — https://github.com/tasirin1/memori-agents-ai), sumber kebenaran antar-sesi semua repo Tasirin. Awal sesi: `git pull --ff-only` di clone lokal repo memori (path menyesuaikan mesin; di mesin Muse: `~/workspace/memori-agents-ai`), lalu baca `SOUL.md` + `tasirin-vaultwarden-host.md` di sana, plus `git status --short` + `git log --oneline -5` di repo ini. Akhir sesi: update `tasirin-vaultwarden-host.md`, jalankan `python3 scripts/check_memory.py` di repo memori, lalu commit + push (`memory: tasirin-vaultwarden-host - <ringkasan>`). `AGENTS.md` ini mengatur pekerjaan di repo ini; aturan lintas repo versi kanoniknya di `SOUL.md` repo memori.

## Struktur repository

```
.
├── .github/workflows/build-apk.yml     # CI (~30 mnt, didominasi suite uji-diri): verifikasi → resolve versi → build APK → upload APK
├── .github/workflows/build-binary.yml  # CI berat (~15 mnt): verifikasi → resolve versi → build binary+shim+web-vault → rilis
├── .github/workflows/ (lainnya)        # codeql.yml, gitleaks.yml (pindai), cek-wajib.yml (gerbang untuk semua PR), labeler.yml + label-audit.yml (label), stale.yml (tutup tak aktif), auto-merge.yml (Dependabot non-Gradle)
├── .github/actions/resolve-vw/         # action komposit penentu versi Vaultwarden (dipakai kedua build)
├── tools/verifikasi-patch.py            # Verifikator patch murni-Python (boleh jalan lokal, tanpa toolchain)
├── tools/uji-verifikasi.py              # Uji-diri gerbang: definisi skenario verifikasi-patch pada salinan buang (CI menjalankan paruhnya, lihat dua baris berikut)
├── tools/uji-verifikasi-1.py            # Paruh awal skenario uji-verifikasi.py (titik masuk yang benar-benar dijalankan job verifikasi CI)
├── tools/uji-verifikasi-2.py            # Paruh akhir skenario uji-verifikasi.py (job CI paralel; definisi skenario tetap di berkas utama)
├── tools/uji_bersama.py                 # Helper bersama uji-diri (clone scratch, suntikan, penolong skenario)
├── tools/uji-cek-cepat.py               # Uji-diri cek-cepat: definisi skenario pola rahasia (termasuk token terbelah) & vektor pada salinan buang (CI menjalankan paruhnya -1/-2)
├── tools/uji-cek-cepat-1.py             # Paruh awal skenario uji-cek-cepat.py (Audit 2559: titik masuk yang benar-benar dijalankan job verifikasi-cek)
├── tools/uji-cek-cepat-2.py             # Paruh akhir skenario uji-cek-cepat.py (Audit 2557: job CI paralel; definisi skenario tetap di berkas utama)
├── tools/bekas-hapusan.txt              # Daftar nama metode yang dihapus (jangan dipakai lagi, lihat aturan #15)
├── tools/pasang-hook.sh                 # Pasang pre-push hook (verifikasi-patch + cek cepat)
├── scripts/cek-cepat.sh                 # Cek cepat pra-push (vektor 0.x, README, pola rahasia)
├── config/detekt/                       # Konfigurasi + baseline detekt (gerbang CI; cakupan skrip .kts + sumber Kotlin bila ada)
├── AGENTS.md                         # Panduan pengelolaan ini
├── CHANGELOG.md                      # Riwayat perubahan per rilis (update manual)
├── shim/getrandom_shim.c             # shim getrandom LD_PRELOAD untuk STB kernel lama
├── app/build.gradle.kts              # Kotlin DSL: targetSdk 28, minSdk 21, versionCode menit-epoch UTC, R8, signing via -P
├── app/proguard-rules.pro            # Aturan R8 minimal (Java murni, tanpa refleksi sendiri)
├── app/src/main/
│   ├── AndroidManifest.xml           # permission, activity/service/receiver, TV (touchscreen opsional)
│   ├── assets/certs/github-chain.pem # trust anchor TLS GitHub untuk Android 5/6 (TLS lama)
│   ├── res/layout/ (+layout-land untuk activity_pin) # activity_main.xml (ringkas, satu layout portrait+landscape) + activity_settings.xml + activity_log.xml + activity_pin.xml + dialog_about.xml + main_card_*.xml
│   ├── res/drawable/                 # bg_hero, bg_btn_*, bg_info_box, chip status, item_focus_bg
│   ├── res/values/ (+in, night, sw600dp, sw600dp-land, sw480dp-land) # warna (sinkron terang/gelap), gaya, string, dimensi
│   └── java/com/tasirin/vaultwardenhost/
│       ├── MainActivity.java         # layar awal ringkas: brand kecil, info versi, status, Start/Stop, log realtime, titik tiga
│       ├── SettingsActivity.java     # semua pengaturan (folder, port, PIN, Telegram, pemeliharaan), dibuka via titik tiga
│       ├── ServerService.java        # inti: start/stop proses, health+restart, log, TLS
│       ├── Updater.java              # cek versi GitHub, unduh binary/web-vault + SHA-256 (kuncian wajib x.y.z)
│       ├── TgBot.java / TgBackup.java / TgBotReceiver.java  # remote & backup Telegram
│       ├── AutoUpdate.java           # cek update berkala + notifikasi versi baru
│       ├── KernelCompat.java         # deteksi kernel lama + pasang shim getrandom via LD_PRELOAD
│       ├── PinCrypto.java / PinGate.java  # PIN PBKDF2+salt (format PBKDF2$...) + lockout brute-force
│       ├── TlsCert.java / HttpsCompat.java                  # sertifikat self-signed + trust anchor Android 5/6
│       ├── LogActivity.java / LogExport.java  # log realtime layar penuh (cari/simpan/bagikan)
│       ├── AboutDialog.java / DialogAman.java  # dialog Tentang + register dialog aman-bocor
│       ├── PinActivity.java          # layar kunci PIN (dibuka via PinGate)
│       ├── Util.java                 # logika murni + helper satu pintu (handler, watchdog proses, tanggal, redirect)
│       ├── StoragePerm.java          # izin storage runtime (All files opsional, tak diminta)
│       ├── BootReceiver.java / AlarmReceiver.java           # auto-start boot & jadwal backup
│       ├── MemoVersiCocok.java       # pencocokan versi murni (dipakai Updater; diuji MemoVersiCocokTest)
│       └── FileShareProvider.java    # content provider (install cert / restore file)
├── app/src/test/                     # 25 kelas test JVM (junit4): Updater, ServerService,
                                      # TgBot, TgBackup, PinCrypto, PinGate, KernelCompat, Util,
                                      # TlsCert, StoragePerm, LogActivity, FileShareProvider,
                                      # SettingsActivity, PinActivity, AlarmReceiver,
                                      # BootReceiver, AutoUpdate, HttpsCompat, MainActivity,
                                      # AboutDialog, DialogAman, LogExport, TgBotReceiver,
                                      # MemoVersiCocok, RahasiaKripto
                                      # — jalan di CI
└── gradle wrapper                    # HANYA dipakai CI; AI dilarang menjalankannya (lihat Aturan No. 1)
```

## Arsitektur ringkas

- **MainActivity** (layar awal) hanya membaca pengaturan dari
  `SharedPreferences` (`vw_prefs`), menampilkan status + log realtime, dan
  memanggil `ServerService.start/stop`. Tidak ada input pengaturan di sini.
- **SettingsActivity** (titik tiga ⋮ → Settings) pemilik semua input
  pengaturan: menyimpan ke `vw_prefs` saat diubah. Status buka PIN dibagi
  lewat `catatPinDibuka` + `PinGate.dalamGraceBersama()` agar tidak diminta
  dua kali.
- **ServerService.startServer()** (di worker thread):
  1. `ensureBinary()`: pakai (a) binary update terbaru di
     cache internal (`KEY_UPDATE_VERSION`), (b) binary user di folder data
     (disalin ke internal), (c) unduh dari release. Tak ada fallback aset:
     binary tidak pernah dibundel di APK.
  2. `ProcessBuilder` dengan env `DATA_FOLDER`, `ROCKET_ADDRESS/PORT/WORKERS`,
     `ADMIN_TOKEN`, `WEB_VAULT_ENABLED/FOLDER`, `ROCKET_TLS`, `RUST_LOG`, `DOMAIN`.
  3. `healthTick` → `checkHealthOnce()` (GET `/alive`); restart backoff
     `{2,5,10,20,40}s` maks 5×.
- **Updater**: `latestVersion()` (cache 15 mnt, fallback saat rate-limit/TLS),
  `tryUpdate()`/`downloadBinary()` (verifikasi SHA-256), `updateWebVault()`
  (butuh ≥150 MB sisa storage, penanda `KEY_WV_FROM` agar tidak unduh ulang).
  Semua jalur unduh memakai versi target (`versiTargetBinary()`/
  `versiTargetWebVault()` = kuncian `bin_pin_version`/`wv_pin_version` bila
  diisi, else terbaru); varian eksplisit `tryUpdateVersi()`/
  `downloadBinaryVersi()`/`updateWebVaultVersi()` selalu pasang versi
  diminta termasuk downgrade, dan versi terkunci tak fallback diam-diam
  ke latest bila asset-nya 404.
- **Satu pintu (jangan duplikat)**: `Util.postTunda`/`batalkanTunda`
  (handler utama), `Util.pasangWatchdogProses` (watchdog `--version`
  ServerService + Updater), `Util.jalankanPin` (hash/verifikasi PIN, pool
  sendiri agar tak mengantre di belakang unduhan/backup),
  `ServerService.waitForOrKill` (tunggu proses),
  `TgBackup.bacaStempelThrottle`/`simpanPasanganStempelThrottle`/
  `simpanTigaStempelThrottle` (throttle AlarmReceiver + BootReceiver;
  `simpanStempelThrottle` sudah dihapus - jangan dibuat ulang). Duplikat yang dihapus dicatat di
  `tools/bekas-hapusan.txt` (lihat aturan #15).
- **Kunci SharedPreferences** (`vw_prefs`): `data_dir`, `port`, `https` (selalu true, HTTPS-only),
  `wizard_selesai` (UI lokal, tak diimpor),
  `admin_token`, `auto_start`, `update_version`, `auto_update_binary`,
  `auto_update_webvault`, `auto_restart_update`, `tg_token`, `tg_chat`,
  `tg_auto` (jadwal + saat Start, selalu full), `tg_pass`, `pin_hash`, `pin_on`,
  `wv_from_version`, `tg_notified_version`,
  `sec_buka_server`/`sec_buka_keamanan`/`sec_buka_rawat`/`sec_buka_telegram`/`sec_buka_log`
  (keadaan buka-tutup seksi Settings, UI lokal),
  `bin_patch_rev` (revisi patch binary; paksa unduh ulang bila CI perbaiki
  binary tanpa ganti versi Vaultwarden),
  `bin_pin_version`/`wv_pin_version` (kuncian versi binary/web-vault pilihan
  user; kosong = ikuti terbaru; ikut export/import config).

## Aturan pengembangan

1. **DILARANG build/test/lint di lokal — SELALU via GitHub Actions.**
   Larangan mencakup `./gradlew` (perintah apa pun: `assemble*`, `lint*`,
   `test*`), `apktool`, `adb`, emulator, dan instalasi SDK/NDK di mesin
   kerja. Alur wajib: edit → `git commit` → `git push origin main`
   (lihat "Verifikasi setelah build"). Jangan memantau build dengan
   `gh run watch` kecuali pengguna eksplisit menyuruh memantau.
   Tidak ada pengecualian. Dilarang menginstal apa pun yang berat di mesin
   lokal (SDK Android/cmdline-tools, emulator/system-image, NDK, dan sejenisnya)
   — jangan unduh ratusan MB–GB ke mesin kerja untuk alasan apa pun, termasuk
   "cuma SDK saja" atau "cuma emulator".
2. **Bahasa**: identifier dan commit memakai **Bahasa Indonesia**; berkas kode
  dipelihara **tanpa komentar/docstring** (code only — hemat token; penjelasan
  keputusan ditulis di commit, `CHANGELOG.md`, atau README);
  bahasa default aplikasi (resource string + teks UI) dan README memakai
  **Inggris** (`README.md` default, `README.id.md` Indonesia, `README.ru.md`
  Rusia); log diagnostik dan pesan bot Telegram tetap Indonesia.
3. **Gaya commit**: `feat:` / `fix:` / `docs:` / `chore:` / `perf:` + deskripsi
   singkat (contoh di `git log`). Satu commit satu tujuan logis. Tiap push
   melewati gerbang **Verifikasi Patch** dulu (~1 menit, tanpa SDK;
   temuan ditulis sebagai annotations di tab Files) baru build APK;
   push kode aplikasi
   otomatis memicu build APK (~30 menit, didominasi suite uji-diri; + manual via Run workflow); build
   binary berat (~15 menit) hanya jalan bila `shim/`/`build-binary.yml` berubah
   atau jadwal bulanan menemukan versi upstream baru — jadi gabungkan perubahan
   kecil dalam satu commit (commit dokumen `*.md` saja dilewati CI).
4. **Jangan menaikkan `targetSdk` ≥ 29** tanpa solusi eksekusi binary:
   Android 10+ memblokir `execve` dari app home untuk targetSdk ≥ 29 (W^X).
5. **Jangan menambah ABI lain** — repo ini sengaja `armeabi-v7a` saja
   (STB 32-bit). Menambah arm64 membuat APK/binary membengkak dan menambah
   waktu build.
6. **Jangan membundel binary/web-vault ke APK, dan jangan commit
   binary/APK/shim/zip ke repo** — inti desain: APK tetap kecil (~0,33 MB,
   aset rilis terakhir 333.785 byte di v1.37.5, terverifikasi 2026-11-24);
   binary & web-vault diunduh dari release dan diverifikasi SHA-256.
7. **Jaga kompatibilitas Android 5 (API 21)**: hindari API di atas 21 tanpa
   fallback — jebakan yang sudah terbukti merah di lint `NewApi`:
   `List.sort` itu API 24, untuk minSdk 21 pakai `java.util.Collections.sort`
   (pelajaran Maraton-178); jangan `NetworkOnMainThreadException` (semua
   tugas jaringan di thread), UI harus bisa dinavigasi **D-pad** (setiap
   kontrol berfokus: `nextFocusUp/Down`, background `@drawable/item_focus_bg`).
8. **UI 2 mode**: layar sentuh HP dan remote TV — ukuran tombol cukup besar,
   tidak memakai gesture yang butuh sentuhan presisi. Layar awal
   (`MainActivity`) wajib tetap ringkas (status, Start/Stop, log realtime,
   titik tiga); kontrol baru selalu masuk `SettingsActivity`.
9. **Versi app jangan diubah manual** — `app/build.gradle.kts` memakai waktu
   build UTC (`versionName yyyy.MM.dd`, `versionCode` menit-epoch UTC);
   konsisten dengan CI. Menit-epoch monotonik dan unik per menit agar dua push
   dalam jam yang sama tetap beda versionCode (sideload versi sama diabaikan).
10. **Format path vektor harus `0.x`** — tulis `0.9`/`-0.9`, bukan `.9`/`-.9`
    (lint `InvalidVectorPath` menggagalkan build + crash di sebagian HP).
11. **Jangan mengubah workflow CI atau asset release manual** — rilis hanya
    lewat workflow; jangan edit asset release lewat web/UI manual.
12. **Resource yatim terdeteksi otomatis di CI** — `UnusedResources`/`UnusedIds`/`UnusedQuantity`/`MissingQuantity` dipasang sebagai error lint (`app/build.gradle.kts`): push yang menyisakan drawable/warna/string/gaya/id/plurals tak terpakai langsung gagal build. Alias gaya lintas-aplikasi yang disengaja wajib `tools:ignore="UnusedResources"`.
13. **Setiap selesai perbaikan langsung commit; pola push mengikuti jenis
    kerja** — jangan menumpuk perubahan di working tree: tiap selesai satu
    tujuan logis langsung `git add` → `git commit`. Push-nya: (a) perbaikan
    tunggal/laporan langsung pengguna → langsung `git push origin main`;
    (b) maraton audit (aturan #17) → commit ditahan lokal dan di-push
    SEKALI di akhir maraton, karena tiap push memicu CI penuh (~30 menit)
    dan menaikkan versionCode — pola ini yang berjalan sejak Maraton-172
    atas praktik yang disetujui owner. Pengecualian hanya bila pengguna
    eksplisit meminta pola lain.
14. **Jangan pantau build kecuali disuruh** — setelah `push`, JANGAN
    menjalankan `gh run watch`, `gh run view`, atau `gh release view`
    kecuali pengguna eksplisit menyuruh memantau/memverifikasi. Push saja,
    lalu selesai dan laporkan. Ini menghemat waktu polling CI (~15 menit)
    dan token. Pantau hanya bila kalimat pengguna memuat kata pantau/
    monitor/cek build/tunggu/verifikasi rilis. Pengecualian: selama
    perintah loop owner aktif (audit → perbaiki → pantau → audit …),
    langkah "pantau" di dalam loop itu berlaku untuk push loop tersebut;
    di luar loop, aturan ini yang menang.
15. **Metode yang dihapus wajib dicatat, namanya tak boleh dipakai lagi** —
    tiap menghapus metode, tambahkan namanya ke `tools/bekas-hapusan.txt`;
    jangan pernah membuat metode baru dengan nama yang ada di daftar itu
    (verifikasi-patch menggagalkan push yang memanggilnya — pelajaran
    audit-45: `batalTunda` yang diciptakan ulang menabrak nama yang dibuang
    audit-38). Pengecualian: nama yang masih didefinisikan di berkas lain
    (pindah, bukan hapus) dilarang masuk daftar. Mengubah SIGNATUR metode
    sambil mempertahankan namanya BUKAN penghapusan — tak masuk daftar
    (diterapkan pada perbaikan 2877). Nama NON-metode dicatat berjenis
    (Audit 2915): `field:<nama>`/`konstanta:<nama>` untuk field/konstanta
    Java, `python:<nama>` untuk fungsi tools/*.py — gerbang menegakkan
    definisi + rujukan tiap jenis; nama polos tetap berarti metode saja.
16. **Kerja lokal = bash + perkakas standar yang benar-benar ada** —
    pekerjaan lokal dikerjakan lewat bash dengan perkakas standar
    (`grep`, `sed`, `find`, `awk`, `sort`, `diff`), `python3` untuk
    skrip/probe/verifikasi, serta `git` + `gh` untuk repo dan GitHub.
    `rg`, `jq`, `file`, `lsof`, `strace` memang terinstal dan boleh dipakai
    bila pas, tetapi JANGAN mengandalkan `fd`, `fzf`, `bat`, `eza`,
    `htop`, `ltrace`, atau `gdb` — semuanya TIDAK terinstal di mesin kerja
    (terverifikasi 2026-11-24). Ragu soal ketersediaan: cek dulu dengan
    `command -v`. Tetap patuhi aturan No. 1: program toolchain Android
    (`gradle`, `javac`/`kotlinc`, `apktool`, emulator, `adb install`)
    dilarang dipakai walau terinstal.

17. **Mode perbaiki = maraton** — perintah "perbaiki/fix/lanjutkan" atas temuan
    audit dikerjakan sampai habis: satu temuan satu perbaikan akar masalah, tiap
    perbaikan selesai langsung commit lokal, lalu push SEKALI di akhir maraton
    (aturan #13b), tidak berhenti di tengah, tidak menumpuk perubahan di
    working tree. Bila build gagal (dilaporkan owner atau terlihat saat
    memantau dalam loop), perbaiki itu dulu sebelum lanjut ke temuan
    berikutnya. Perilaku yang diubah wajib menyapu uji/skenario lama yang
    mengunci perilaku sebelumnya untuk keluarga perintah yang sama, di
    commit yang sama (pelajaran 2867 vs skenario 1902).
18. **Audit menyeluruh = sub-agen paralel + verifikasi mandiri** — pecah jadi
    2–5 sub-agen per area (mis. shim/binary, UI-Kotlin, workflow-verifikasi,
    izin/manifest), lalu verifikasi sendiri tiap klaim berat langsung ke kode
    (`rg`/`sed`) sebelum masuk laporan atau patch — klaim sub-agen bukan fakta
    sampai terbukti. Temuan wajib memuat `file:baris` + kenapa berbahaya +
    skenario pemicu + level bahaya (Kritikal/Tinggi/Sedang/Rendah).
19. **Setiap temuan audit dicatat sebagai issue dulu** — hasil audit (mode
    baca-saja) TIDAK langsung diperbaiki: tiap temuan yang lolos verifikasi
    dibuatkan satu issue GitHub (`gh issue create`, satu issue = satu temuan)
    berisi `file:baris`, kenapa berbahaya, skenario pemicu, level, dan ronde
    audit. Perintah "perbaiki/lanjut" mengambil antrean dari issue terbuka
    (level terberat dulu, lalu nomor tertua); commit menyebut `Closes #N` dan
    issue ditutup setelah perbaikan di-push (temuan yang digugurkan ditutup
    dengan alasan). Bila Issues dimatikan/`gh` tak ada, catat daftar bernomor
    di file memori repo. Versi kanonik: `SOUL.md` memori agen.

## Alur build & rilis (CI terpisah: binary vs APK)

Dua workflow terpisah agar perbaikan aplikasi tak membangun ulang binary
(~15 menit) dan sebaliknya. Keduanya boleh jalan paralel (`vw-binary` vs
`vw-apk`); unggahan ke rilis yang sama idempoten (aset lama ditimpa
`--clobber`, coba ulang hanya untuk galat sementara). Cache cargo dipakai
ulang antar run binary.

**Gerbang bersama: job `verifikasi` (~1 mnt, tanpa SDK)** — ada di dalam
**kedua** workflow build sebagai job pertama, sehingga build apa pun yang
terpicu selalu melewatinya lebih dulu; selain itu workflow terpisah
`cek-wajib.yml` menjalankan job bernama `Cek patch yang berubah` untuk
**semua** `pull_request` tanpa saringan path (termasuk PR dokumen) dan
menjadi pelapor utama check wajib itu di PR — job verifikasi
`build-binary.yml` bernama `Cek patch yang berubah (build-binary)` sejak
Audit 2636 (ia hanya menjalankan 2 dari 4 langkah gerbang, jadi tidak
boleh memakai nama check wajib) dan menjalankan cek asli pada
path-nya, sedangkan job verifikasi `build-apk.yml` bernama
`Cek patch yang berubah (build-apk)` sejak Audit 2526 karena
langkah-langkahnya dilewati di PR (Audit 2522) sehingga tidak boleh
melaporkan nama check wajib. Di `build-apk.yml`
ia berjalan untuk `push`/`pull_request` yang menyentuh daftar-putih path
pembentuk APK (Audit 817) dan `workflow_dispatch`; di `build-binary.yml`
untuk `push`/`pull_request` yang menyentuh `build-binary.yml`/`shim/**`,
jadwal bulanan, dan manual. Pada `pull_request`, langkah signing/publish/
upload artifact dilewati — yang berjalan gerbang + lint + unit test — dan
proteksi branch `main` mewajibkan check `Cek patch yang berubah` hijau
sebelum PR bisa digabungkan (termasuk auto-merge Dependabot). Isinya:

1. `python3 tools/verifikasi-patch.py --rentang "<before>...<sha>"`
   (murni-Python: acuan yatim, XML, aturan repo, hapusan salah, paritas
   resource, locale tanpa Locale, cakupan uji, acuan metode di `AGENTS.md`).
2. `bash scripts/cek-cepat.sh` (vektor `0.x`, README, pola rahasia — cek layout/ID kini milik verifikasi-patch, Audit 831).
3. `python3 tools/uji-verifikasi-1.py` + `python3 tools/uji-verifikasi-2.py`
   (uji-diri gerbang pada salinan buang:
   fail-keras tanpa PyYAML, sumber lokal daftar hapus pada mode lokal dan
   `--semua <jalur>`, kedua `strings.xml` kosong — hanya di `cek-wajib.yml`
   dan job verifikasi `build-apk.yml`, bukan di `build-binary.yml`;
   berkas utama `uji-verifikasi.py` sendiri tak lagi dijalankan CI —
   ia hanya memuat definisi skenario bersama, sama seperti
   `uji-cek-cepat.py` di bawah).
   `python3 tools/uji-cek-cepat-1.py` berjalan di tempat yang sama
   (paruh awal skenario `tools/uji-cek-cepat.py`), disusul
   `python3 tools/uji-cek-cepat-2.py` (paruh akhirnya, Audit 2557/2559);
   berkas utama `uji-cek-cepat.py` sendiri tak lagi dijalankan CI —
   ia hanya memuat definisi skenario bersama. Di `build-apk.yml`
   kedua paruh itu berjalan sebagai dua job paralel
   (`verifikasi-cek` dan `verifikasi-cek-2`).

Tiap temuan ditulis sebagai **annotations GitHub** (`::error`/`::warning`
dengan file+baris) sehingga bug/kode sampah/celah keamanan terlihat di tab
Files, bukan tenggelam di log. Bila job ini GAGAL, **job build di run itu
tidak dijalankan** — commitnya sudah terlanjur masuk `main` (push tidak
ditolak), jadi perbaiki dengan commit susulan atau revert.

**A. `build-binary.yml` (berat, ~15 mnt)** — `push` yang menyentuh
`build-binary.yml`/`shim/**` saja, `schedule` sebulan sekali tiap tanggal 1
(cek versi upstream; skip bila binary/web-vault untuk tag tersebut sudah ada),
dan `workflow_dispatch`:

1. **resolve** — ambil `tag` release terbaru `dani-garcia/vaultwarden`.
2. **build-binary** — satu job untuk binary + shim agar NDK (~500 MB) cukup
   diunduh sekali (tanpa JDK: Rust tak membutuhkannya; toolchain Rust cukup
   versi pinned via rustup minimal): clone source Vaultwarden, terapkan
   **patch DNS Android** (nonaktifkan `hickory`/`ndk-context` di
   `vaultwarden/src/http_client.rs` — anchor
   `impl CustomDnsResolver { fn new()`), cross-compile `armeabi-v7a`
   (NDK 25, target `armv7-linux-androideabi`), strip, kompilasi
   `shim/getrandom_shim.c` (API 21, armv7, detik) + uji interposisi
   `LD_PRELOAD` di host, upload kedua artifact.
   Shim ini dipakai app (via `LD_PRELOAD`) agar binary terbaru tetap jalan
   di kernel STB lama (getrandom/EINVAL).
3. **publish-binary** — terbitkan 6 asset non-APK (binary+shim+web-vault
   beserta `.sha256`); web-vault selalu diunduh ulang dari **Docker digest
   resmi** (`vaultwarden/web-vault@sha256:...` dari
   `docker/DockerSettings.yaml`) dan diverifikasi — zip yang sudah ada di
   rilis hanya dipakai kembali bila uji zip + digest tertanamnya cocok,
   selain itu dibangun ulang dari Docker.

**B. `build-apk.yml` (~30 mnt, didominasi suite uji-diri)** — `push` ke `main` yang menyentuh
daftar-putih path pembentuk APK (`app/**`, Gradle akar + wrapper, gerbang
`tools/verifikasi-patch.py` + `tools/uji-verifikasi.py` +
`scripts/cek-cepat.sh`, workflow ini sendiri, dan action `resolve-vw`),
`pull_request` dengan saringan yang sama (tanpa signing/publish), +
`workflow_dispatch` manual. Perubahan di luar daftar itu (dokumen, `shim/`,
workflow lain, labeler) tidak membangun APK; check wajib PR tetap
dilaporkan `cek-wajib.yml` yang berjalan untuk semua PR.
Sengaja tanpa `workflow_run`: rilis binary bulanan tak ikut membangun APK
(APK hanya dibangun bila kodenya berubah, agar `versionCode` tak churn sia-sia):

1. **resolve** — ambil `tag` release terbaru `dani-garcia/vaultwarden`.
2. **build-apk** — tulis `app/src/main/assets/vw_version.txt`,
   `lintDebug` + `testDebugUnitTest` + detekt (aturan bawaan, 0 temuan;
   konfigurasi `config/detekt/`), lalu `assembleRelease`
   (APK debug tidak pernah di-assemble di CI)
   (wajib signed: build gagal keras bila satu saja dari 4 secret signing
   kosong — APK release tidak boleh terbit unsigned), cek ukuran APK,
   upload asset APK + berkas `.sha256`-nya.

Release GitHub bernama `v<versi-vaultwarden>` berisi 8 asset: APK signed
+ `.sha256` (dari workflow APK), `vaultwarden-armeabi-v7a` + `.sha256`,
`libgetrandom-shim-armeabi-v7a.so` + `.sha256` (shim `LD_PRELOAD` untuk STB
kernel lama, dibangun dari `shim/`), `web-vault.zip` + `.sha256` (6 terakhir
dari workflow binary).
**Jangan edit asset release secara manual** — selalu lewat workflow.

## Secrets yang dibutuhkan (Settings → Secrets and variables → Actions)

| Secret               | Fungsi                              |
|----------------------|-------------------------------------|
| `KEYSTORE_BASE64`    | File `keystore.jks` di-encode base64 |
| `KEYSTORE_PASSWORD`  | Password keystore                   |
| `KEY_ALIAS`          | Alias kunci signing                 |
| `KEY_PASSWORD`       | Password kunci alias                |

**Jangan pernah commit keystore atau password** (`.gitignore` sudah mengecualikan
`keystore.jks`). Bila keystore hilang, APK rilis lama tidak bisa di-update
seamless (beda signature) — backup keystore di tempat aman.
Langkah *Verify APK contents* di `build-apk.yml` memaku `SIDIK_SERT` (SHA-256
sertifikat rilis) dan menolak APK yang ditandatangani kunci lain; bila keystore
sengaja dibuat ulang, perbarui konstanta itu di commit yang sama.

## Yang sering membingungkan AI

- **Build lokal dilarang total** — bila tergoda menjalankan `./gradlew`
  "hanya untuk memastikan", jangan. Kepastiannya didapat dari `gh run watch`
  setelah push. Lihat Aturan No. 1.
- **`targetSdk 28` bukan kelalaian** — Android 10+ memblokir eksekusi binary
  dari app home untuk targetSdk ≥ 29 (perilaku W^X). Lihat aturan #4.
- **APK tidak memuat binary server** — `assets/bin/` diisi CI saat build;
  di repo hanya `assets/certs/` dan (saat CI) `vw_version.txt`. Jangan commit
  binary (puluhan MB) ke repo.
- **Layar awal vs Settings** — `MainActivity` (ringkas) hanya membaca prefs;
  semua input pengaturan ada di `SettingsActivity`. Jangan menambah kontrol
  ke layar awal.
- **Patch Android (`http_client.rs`)** rapuh terhadap perubahan upstream —
  workflow menambal DNS (`CustomDnsResolver::new()` → DNS sistem, tanpa
  `ndk-context`/JavaVM) dan TLS verifier (reqwest memakai
  `rustls-platform-verifier` yang wajib init dari JavaVM; binary standalone
  diganti verifier webpki + bundel root Mozilla via `tls_certs_only`). Saat
  Vaultwarden mengubah file ini, workflow gagal di langkah patch (anchor
  `impl CustomDnsResolver { fn new()` / rantai `Client::builder()`): sesuaikan
  polanya; bila `ndk-context`/platform-verifier sudah tidak dipakai, patch
  terkait bisa dihapus.
- **Gagal di job "Cek patch yang berubah" = baca annotations dulu** —
  buka tab Files pada run tersebut; tiap temuan (bug, kode sampah, celah
  keamanan, nama terlarang `bekas-hapusan.txt`) menempel di baris kode yang
  tepat. Log hanya ringkasan. Jalankan `python3 tools/verifikasi-patch.py`
  di lokal untuk reproduksi persis sebelum memperbaiki.
- **Arah vonis skenario gensuite** (`tools/uji-verifikasi.py`, suntikan ke
  sink `tag_mentah` di action resolve-vw): semantik Audit 931 — perintah
  yang MENGURAS stdin membuat `cat` penulis kehabisan stdin sehingga
  gerbang GAGAL (rc≠0); perintah yang tak menguras → gerbang lolos (rc=0).
  Jadi skenario untuk perintah penguras memasang `rc != 0`, yang tak
  menguras `rc == 0`. Verifikasi arah tiap skenario baru lewat repro jalur
  workflow (mekanisme suntikan yang sama), BUKAN hanya probe in-process
  `_menguras_stdin` — pelajaran Maraton-188: 23 skenario terpasang terbalik
  dan CI putaran pertama merah walau model gerbangnya benar.
- **Edit Java lewat skrip buta kompilasi lokal** — gerbang lokal tidak
  mengompilasi Java, jadi kesalahan sintaksis hanya tertangkap CI. Sesudah
  mengedit `.java` dengan skrip: grep penanda komentar asing
  (`grep -rn '^\s*#' app/src --include=*.java` harus kosong — pelajaran
  koreksi `5d20378d`: komentar `#` ala Python bocor dari skrip perbaikan),
  dan saat menambah uji, tiru gaya import/kualifikasi yang sudah dipakai
  berkas uji itu (pelajaran Maraton-185: `TgBackupTest` memakai
  `StandardCharsets` serba kualifikasi-penuh).
- **Suite lokal mati "Operation not permitted"** — `uji-verifikasi.py` /
  `uji-cek-cepat.py` bisa mati di tengah karena clone scratch gagal
  checkout (`unable to write file`, RC=1) dengan **0 baris GAGAL**: itu
  gangguan mesin, BUKAN vonis atas kode. Vonis wajib membaca pesan gagal
  aktual, bukan kode keluar. Bila ini menghalangi push maraton, keputusan
  push-vs-ulang milik owner.
- **Unit test**: 25 kelas (`Updater`, `ServerService`, `TgBot`, `TgBackup`,
  `PinCrypto`, `PinGate`, `KernelCompat`, `Util`, `TlsCert`, `StoragePerm`,
  `LogActivity`, `FileShareProvider`, `SettingsActivity`, `PinActivity`,
  `AlarmReceiver`, `BootReceiver`, `AutoUpdate`, `HttpsCompat`, `MainActivity`,
  `MemoVersiCocok`, `RahasiaKripto`,
  `AboutDialog`, `DialogAman`, `LogExport`, `TgBotReceiver`)
  menguji logika murni; tambahkan test untuk logika murni baru (versi, path,
  parse, crypto) — jangan test yang butuh Android runtime/network. Test hanya
  jalan di CI, bukan lokal.

## Pemetaan fitur → file

- **Pengaturan baru (checkbox/input)** → kartu esensial: Folder, Port, dan aksi cepat
  ada di `main_card_server.xml`; Admin Token dan PIN ada di
  `main_card_security.xml`; sisanya di
  `main_card_*.xml` yang sesuai, di dalam seksi buka-tutup Settings
  (`sec_buka_*`; `activity_settings.xml` hanya kerangka + hero; lengkapi `nextFocusUp/Down`) +
  `SettingsActivity.java` (field, `setChecked`, listener, simpan ke prefs) +
  konstanta `KEY_*` di `ServerService.java`. Layar awal (`MainActivity.java` +
  `activity_main.xml`, satu layout untuk kedua orientasi) tetap ringkas:
  brand kecil, info versi, banner status full-width, Start full-width sticky,
  log realtime, titik tiga (tanpa tombol buka-log; simpan .txt ada di layar log penuh `LogActivity`).
- **Percantik tampilan (tanpa logika)** → `colors.xml` (+ `values-night`,
  wajib sinkron) + `styles.xml` + `drawable/bg_*` + string baru di
  `strings.xml` (default Inggris; padanan Indonesia di `values-in/strings.xml`);
  jangan ubah ID/`nextFocusUp/Down` di layout.
- **Perilaku server (start/stop/env/health)** → `ServerService.java`.
- **Update/unduhan (versi, URL, checksum)** → `Updater.java` (URL asset di-host
  repo ini; versi diambil dari `dani-garcia/vaultwarden`; STB kernel lama
  otomatis memakai shim getrandom via `KernelCompat.java` + `LD_PRELOAD`).
- **Telegram bot/backup** → `TgBot.java`, `TgBackup.java`.
- **UI log** → `LogActivity.java` + `activity_log.xml`.

## Verifikasi setelah build

```bash
gh run view <run-id> --json status,conclusion
gh release view v<versi> --json assets -q '.assets[].name'
```

Jangan menjalankan `gh run watch` kecuali pengguna eksplisit menyuruh
memantau (aturan #14: push-andai saja, hemat token/polling).
Pastikan conclusion `success` dan release punya 8 asset. Bila job
"Verifikasi Patch" merah, perbaikannya berdasar annotations di tab Files
(lihat bullet di atas), bukan tebak-tebakan. Ini satu-satunya
cara verifikasi yang sah (tidak ada verifikasi lokal). Verifikasi **favicon
vault** manual di perangkat: buka web vault → Vault → item ber-URL → cek log
tidak ada panic (`android context was not initialized` /
  `Expect rustls-platform-verifier to be initialized`) / `500` pada
`/icons/...`. Bila muncul, patch DNS di workflow perlu disesuaikan.
