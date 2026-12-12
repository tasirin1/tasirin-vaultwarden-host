#!/usr/bin/env bash

set -euo pipefail
# Audit 3625: semua pemeriksaan di skrip ini
# berorientasi byte (pola token/header ASCII, kupasan
# byte Unicode) - locale UTF-8 membuat gawk/grep
# mode multibyte jauh lebih lambat (terukur lokal
# 50,7 dtk vs 12,5 dtk) dan regex rentang byte bisa
# fatal. Paksa locale C agar cepat + deterministik.
export LC_ALL=C
gagal=0

if [ "${GITHUB_ACTIONS:-}" = "true" ]; then ANO_ERR="::error::"; else ANO_ERR=""; fi
gagal_msg() { echo "${ANO_ERR}GAGAL: $*"; gagal=1; }

if [ "$(git rev-parse --is-inside-work-tree 2>/dev/null)" != "true" ] || ! git ls-files >/dev/null 2>&1; then
  gagal_msg "git tak bisa dipakai di sini - cek berbasis git (biner terlarang, pola rahasia) tak berjalan, hasil tak bisa dipercaya; jalankan dari clone git yang sehat"
fi

# Audit 2001: pindah ke akar repo - semua
# pemeriksaan memakai jalur relatif akar; lari
# dari subdirektori dulu buta akar dan memicu
# alarm palsu berkas wajib hilang.
# Audit 2028: akar diambil dari LOKASI SKRIP
# ini (induk folder scripts/), bukan dari repo
# tempat berdiri - repo git lain yang bersarang
# di dalam repo ini dulu merebut pemeriksaan.
SUMBER2001="$(readlink -f "${BASH_SOURCE[0]}" 2>/dev/null || python3 -c 'import os,sys;print(os.path.realpath(sys.argv[1]))' "${BASH_SOURCE[0]}" 2>/dev/null || printf '%s' "${BASH_SOURCE[0]}")"
AKAR2001="$(cd "$(dirname "$SUMBER2001")/.." 2>/dev/null && pwd)"
if [ -n "$AKAR2001" ]; then
  cd "$AKAR2001" || gagal_msg "gagal pindah ke akar repo"
fi

if rg --version >/dev/null 2>&1; then ADA_RG=1; else ADA_RG=0; fi

# Audit 3340: tanpa --follow (rg) dan -r (bukan -R,
# grep) - symlink di res/ tak diikuti ke luar repo;
# cek hanya perlu isi repo, dan tautan tanaman yang
# menunjuk XML berisi pola .9 dulu membuat cek gagal
# dengan pesan menyesatkan.
if [ "$ADA_RG" = 1 ] && rg --pcre2 -n '' app/src/main/res >/dev/null 2>&1; then

  TEMUAN="$(rg -n --pcre2 -g '*.xml' '(?<![0-9])\.-?[0-9]' app/src/main/res 2>/dev/null || true)"
  if [ -n "$TEMUAN" ]; then
    gagal_msg "path vektor tanpa nol depan (pakai 0.9 bukan .9)";
  fi
elif grep -R -P '' . >/dev/null 2>&1; then
  TEMUAN="$(grep -r -n -P --include='*.xml' '(?<![0-9])\.-?[0-9]' app/src/main/res 2>/dev/null || true)"
  if [ -n "$TEMUAN" ]; then
    gagal_msg "path vektor tanpa nol depan (pakai 0.9 bukan .9)";
  fi
else
  # Audit 2932: cabang cadangan diselaraskan - dulu tanpa
  # --include, berkas biner di res/ ikut terpindai dan bisa
  # gagal-palsu oleh byte .9 di dalamnya.
  TEMUAN="$(grep -r -E -n --include='*.xml' '(^|[^0-9])\.-?[0-9]' app/src/main/res 2>/dev/null || true)"
  if [ -n "$TEMUAN" ]; then
    gagal_msg "path vektor tanpa nol depan (pakai 0.9 bukan .9)";
  fi
fi

# Audit 2911: angka KEDUA tanpa nol depan di dalam nilai
# pathData - "M10.9.5" terbaca 10.9 lalu .5, dan titik
# keduanya didahului digit sehingga pola di atas (yang
# menuntut bukan-digit sebelum titik) tak melihatnya.
# Dibatasi ke baris pathData: pola yang sama di teks biasa
# adalah versi/IP yang sah (mis. 1.32.0, 127.0.0.1).
TEMUAN_GANDA="$(grep -r -E -n --include='*.xml' 'pathData' app/src/main/res 2>/dev/null | grep -E '[0-9]\.[0-9]+\.[0-9]' || true)"
if [ -n "$TEMUAN_GANDA" ]; then
  gagal_msg "path vektor tanpa nol depan (angka kedua sesudah titik, mis. 10.9.5 - pakai 0.5)";
fi

struktur_judul() {
  # Audit 2931: baris di dalam pagar kode ``` bukan
  # judul - komentar # di blok kode dulu terhitung dan
  # membuat struktur antar-terjemahan "beda" palsu.
  awk '/^```/ { f = !f; next } !f && /^#{1,6} / { n = 0; while (substr($0, n + 1, 1) == "#") n++; printf "%d,", n }' "$1" 2>/dev/null
}
for r in README.md README.id.md README.ru.md; do
  if [ ! -f "$r" ]; then gagal_msg "berkas wajib hilang: $r"; fi
done
a=$(struktur_judul README.md || true)
b=$(struktur_judul README.id.md || true)
c=$(struktur_judul README.ru.md || true)
if [ "$a" != "$b" ]; then gagal_msg "struktur judul README.md ($a) != README.id.md ($b)"; fi
if [ "$a" != "$c" ]; then gagal_msg "struktur judul README.md ($a) != README.ru.md ($c)"; fi
# Audit 2914: struktur judul sama belum berarti isi
# sejajar - badan seksi bisa terhapus/drift total.
# Ketiga README terjemahan dipertahankan sejajar
# baris-demi-baris, jadi ukuran badan per seksi
# dibandingkan: selisih > 3 baris antar-terjemahan
# pada seksi yang sama = drift, gerbang gagal.
ukuran_seksi() {
  awk '/^```/ { f = !f; next } !f && /^#{1,6} / { if (n) printf "%d ", c; c = 0; n = 1; next } { c++ } END { if (n) printf "%d ", c }' "$1" 2>/dev/null
}
ua="$(ukuran_seksi README.md || true)"; ub="$(ukuran_seksi README.id.md || true)"; uc="$(ukuran_seksi README.ru.md || true)"
read -ra A_UK <<< "$ua"; read -ra B_UK <<< "$ub"; read -ra C_UK <<< "$uc"
if [ "${#A_UK[@]}" -eq "${#B_UK[@]}" ] && [ "${#A_UK[@]}" -eq "${#C_UK[@]}" ]; then
  for i in "${!A_UK[@]}"; do
    for pasangan in "B_UK" "C_UK"; do
      eval "lain=\${${pasangan}[$i]}"
      selisih=$(( A_UK[i] > lain ? A_UK[i] - lain : lain - A_UK[i] ))
      if [ "$selisih" -gt 3 ]; then
        gagal_msg "isi README tak sejajar: seksi ke-$((i + 1)) README.md ${A_UK[i]} baris vs ${pasangan} ${lain} baris - sinkronkan ketiga terjemahan"
      fi
    done
  done
fi

# Audit 3256: kelas Slack diperluas r/s (refresh/session) -
# [abprs]. Bentuk enterprise SENGAJA tanpa alternatif sendiri:
# ia tertangkap lewat awalan xoxp di dalamnya, dan
# alternatif harfiahnya memicu vonis bungkus pada skrip ini
# (bungkus mengupas titik/garis-miring sehingga rantai itu
# menyambung jadi satu ekor kelas aksara - terbukti lokal).
# Komentar ini SENGAJA tak menulis awalan token secara harfiah
# dengan strip di belakangnya (lihat kenaHeader di bawah).
# Audit 3458: empat format kunci API modern ikut
# ditangkap - sebelumnya lolos gerbang lokal dan baru
# ketahuan gitleaks CI sesudah push (saat secret sudah
# masuk histori remote): kunci Google, kunci OpenAI
# lawas, token npm, PAT GitLab. Hitungan persis
# meniru aturan gitleaks (bukan {n,} - kuncinya
# memang sepanjang itu); regex tak berjangkar, jadi
# ekor yang lebih panjang tetap tertangkap 35/48/
# 36/20 pertamanya. Dua penyesuaian bentuk supaya
# baris pola ini sendiri tak menyambung jadi kunci
# palsu di fase bungkus (terbukti lokal): kelas
# Google dan GitLab dieja POSIX [[:alnum:]] -
# titik-dua hasil kupasannya memutus rantai tepat
# sesudah awalan (ejaan rentang yang sama maknanya
# di Java - Java tak mengenal kelas POSIX - dan
# baris pola di sana aman lewat tanda kutip
# penutupnya), dan awalan OpenAI berpenjaga batas
# kata di kedua sisi - pasangan huruf itu muncul di
# Audit 3556: empat format lain ikut ditangkap -
# kunci Anthropic, kunci Stripe live/test, token
# Hugging Face, token PyPI; sebelumnya lolos rc=0
# (terbukti klon scratch) dan baru ketahuan gitleaks
# sesudah masuk histori remote. Kelas aksara dieja
# POSIX di tempat yang sama alasannya dengan di atas.
# tengah kata biasa (ekor kata berakhiran sk yang
# diikuti tanda minus dan angka di gerbang
# verifikasi-patch, diikuti 48 aksara hasil kupasan,
# dulu ikut tertangkap tanpa penjaga).
# Audit 3624: format kunci modern lain (OpenAI proj,
# OpenRouter, Groq, xAI, SendGrid, DigitalOcean,
# Supabase, Stripe webhook) ikut tertangkap.
# Audit 3626: ekor SendGrid ditoleransi 41-43 aksara
# dan fase bungkus menangkap bentuk terbelahnya lewat
# kenaSendGrid di bawah - titiknya dikupas perataan
# sehingga pola SG\. tak pernah cocok di blob.
POLA_TOKEN='gh[pousr]_[A-Za-z0-9_:-]{30,}|github_pat_[A-Za-z0-9_]{40,}|AKIA[0-9A-Z]{16}|xox[abprs]-[0-9A-Za-z-]{10,}|[0-9]{8,10}:AA[A-Za-z0-9_-]{30,}|AIza[[:alnum:]_-]{35}|([^A-Za-z0-9_]|^)sk-[A-Za-z0-9]{48}([^A-Za-z0-9_]|$)|npm_[A-Za-z0-9]{36}|glpat-[[:alnum:]_-]{20}|sk-ant-(api03-[[:alnum:]_-]{40,}|[[:alnum:]_-]{80,})|(sk|rk)_(live|test)_[A-Za-z0-9]{24,}|hf_[A-Za-z0-9]{30,}|pypi-[[:alnum:]_-]{40,}|(^|[^[:alnum:]_-])sk-proj-[[:alnum:]_-]{48}([^[:alnum:]_-]|$)|sk-or-v1-[[:xdigit:]]{64}|gsk_[[:alnum:]]{52}|xai-[[:alnum:]]{48}|(^|[^[:alnum:]_-])SG\.[[:alnum:]_-]{22}\.[[:alnum:]_-]{41,43}([^[:alnum:]_-]|$)|dop_v1_[[:xdigit:]]{64}|sbp_[[:xdigit:]]{40}|whsec_[[:alnum:]]{32}'
POLA_RAHASIA="^[[:space:]]*-----BEGIN [A-Za-z0-9[:blank:]]*PRIVATE KEY-----|$POLA_TOKEN"
# Audit 3640: mawk 1.3.4 panic mengompilasi grup
# penangkap sesudah interval {n} - alternatif
# berbatas POLA_TOKEN membunuh fase bungkus
# diam-diam di awk=mawk (|| true menelan rc, gerbang
# tetap LOLOS). Varian awk: batas grup-jangkar
# diganti kelas telanjang dan blob diberi bantalan
# spasi di kedua ujung (kenaPola) sehingga semantik
# ^/$ persis sama. POLA_TOKEN sendiri tak berubah
# (git grep + verifikasi-patch membacanya apa adanya).
POLA_TOKEN_AWK="$POLA_TOKEN"
POLA_TOKEN_AWK=${POLA_TOKEN_AWK//'([^A-Za-z0-9_]|^)'/'[^A-Za-z0-9_]'}
POLA_TOKEN_AWK=${POLA_TOKEN_AWK//'([^A-Za-z0-9_]|$)'/'[^A-Za-z0-9_]'}
POLA_TOKEN_AWK=${POLA_TOKEN_AWK//'(^|[^[:alnum:]_-])'/'[^[:alnum:]_-]'}
POLA_TOKEN_AWK=${POLA_TOKEN_AWK//'([^[:alnum:]_-]|$)'/'[^[:alnum:]_-]'}
case "$POLA_TOKEN_AWK" in
  *'|$)'*|*'|^)'*|*'(^|'*)
    gagal_msg "POLA_TOKEN memuat bentuk batas yang tak portabel ke mawk - perbarui penurunan POLA_TOKEN_AWK (Audit 3640)" ;;
esac
# Audit 1505: pola bungkus juga menoleransi sisipan di TENGAH
# frasa (PRIVATE ... KEY), bukan hanya di antara BEGIN dan
# frasa — belahan di tengah frasa dulu lolos.
# Audit 1529: toleransi yang sama sesudah KEY — sisipan di
# antara KEY dan '-----' (satu baris 'xyz' di antaranya)
# dulu mematahkan pola walau badan base64-nya utuh.
# Audit 1544: celah header ikut menoleransi '-' dan
# '_' — baris '-----' persis (yang dipertahankan
# Audit 1528 untuk penutup header) justru bisa
# duduk sebagai sela di antara BEGIN dan PRIVATE
# KEY, dan kata sela bergaris bawah ('jeda_sesaat')
# mematahkan celah alfanumerik murni.
# Audit 1554: dua celah DALAM label (BEGIN..PRIVATE
# dan PRIVATE..KEY) kini hanya menoleransi strip
# sebagai RANGKAIAN ('--' ke atas), bukan strip
# tunggal — pelebaran 1544 membuat label contoh
# berstrip pada dokumen jinak ('-----BEGIN
# CONTOH-PRIVATE-KEY-----') cocok sebagai header
# sungguhan bila berkas yang sama memuat hash heks
# 40 aksara (positif palsu). Sela rangkaian strip
# ('-----', '-- jeda') tetap tertangkap; sela kata
# berstrip tunggal di dalam label kini lolos
# (diterima — label asli tak pernah berstrip).
# Audit 2892: celah pola kandidat header dulu {0,200}/
# {0,40} sementara pola bungkus {0,400} - tak sejajar,
# dan sela 450 aksara lolos dari keduanya (TERBUKTI
# scratch). Pemeriksaan header kini memakai
# hitungan posisi antar penanda (fungsi kenaHeader
# di awk bawah) bercelah sampai 600 aksara -
# menaikkan celah pada pola
# regex terbukti meledakkan waktu gerbang (71 menit
# berbanding ±9 detik) karena pola berulang besar
# diuji ke setiap jendela setiap berkas.
RAHASIA="$( { git -c core.quotepath=false grep --cached -I -l -E -- "$POLA_RAHASIA" 2>/dev/null; git -c core.quotepath=false grep -I -l -E -- "$POLA_RAHASIA" 2>/dev/null; git -c core.quotepath=false grep -I -l -E "$POLA_RAHASIA" HEAD 2>/dev/null | sed 's/^HEAD://'; } | awk '
{
  nama = $0
  if (nama ~ /^".*"$/ && length(nama) >= 2) {
    inti = substr(nama, 2, length(nama) - 2)
    hasil = ""; i = 1
    while (i <= length(inti)) {
      c = substr(inti, i, 1)
      if (c == "\\" && i < length(inti)) {
        d = substr(inti, i + 1, 1)
        if (d == "n") { hasil = hasil "\n"; i += 2 }
        else if (d == "t") { hasil = hasil "\t"; i += 2 }
        else if (d == "r") { hasil = hasil "\r"; i += 2 }
        else if (d == "\\") { hasil = hasil "\\"; i += 2 }
        else if (d == "\"") { hasil = hasil "\""; i += 2 }
        else if (d ~ /[0-7]/ && substr(inti, i + 2, 1) ~ /[0-7]/ && substr(inti, i + 3, 1) ~ /[0-7]/) { hasil = hasil sprintf("%c", (index("01234567", d) - 1) * 64 + (index("01234567", substr(inti, i + 2, 1)) - 1) * 8 + (index("01234567", substr(inti, i + 3, 1)) - 1)); i += 4 }
        else { hasil = hasil d; i += 2 }
      } else { hasil = hasil c; i += 1 }
    }
    nama = hasil
  }
  if (nama == "-") nama = "./-"
  gsub(/\\/, "\\\\", nama); gsub(/\n/, "\\n", nama)
  print nama
}' | sort -u || true)"
# Audit 2002: header kunci TUNGGAL (tanpa badan
# base64) di berkas biner terlacak dulu lolos
# semua fase: pola rahasia menuntut badan, fase
# bungkus menuntut ekor base64, dan git grep -I
# melewatkan biner. Grep header-saja dengan -a
# (indeks + pohon kerja) menutupnya.
# Audit 2049: kandidat kini juga dari berkas
# TAK TERLACAK (dulu hanya git grep = terlacak).
# Audit 2050: seluruh daftar kandidat dialirkan
# dengan pemisah NUL (-z/-Z + sort -z) ke berkas
# sementara - nama ber-newline tak lagi terbelah
# (variabel bash tak bisa memuat NUL).
# Audit 2066: TMPDIR rusak jangan membunuh
# skrip dengan pesan mentah mktemp - vonis
# rancangan + keluar 1.
KANDIDAT_HDR_BERKAS="$(mktemp 2>/dev/null)" || { echo "${ANO_ERR}GAGAL: berkas sementara tak bisa dibuat - periksa TMPDIR (fase header tak berjalan, hasil tak bisa dipercaya)"; exit 1; }
# Audit 2065: bersihkan artefak sementara juga
# saat skrip dibunuh sinyal di tengah jalan.
trap 'rm -f "$KANDIDAT_HDR_BERKAS"' EXIT
# Audit 2912: kandidat header kini juga dari HEAD -
# berkas ter-commit lalu terhapus (git rm) hanya hidup
# di HEAD; tanpa sumber ini header binernya lolos.
# Audit 2892: pola kandidat cukup "-----BEGIN" -
# vonis header diputus cek NUL di bawah + tahap
# bungkus; pola celah lebar di grep terbukti lambat.
{ git -c core.quotepath=false grep --cached -a -l -z -E -- "-----BEGIN" 2>/dev/null; git -c core.quotepath=false grep -a -l -z -E -- "-----BEGIN" 2>/dev/null; git -c core.quotepath=false grep -a -l -z -E -e "-----BEGIN" HEAD 2>/dev/null | sed -z 's/^HEAD://'; git -c core.quotepath=false ls-files --others --exclude-standard -z 2>/dev/null | sed -z 's/^-$/.\//' | xargs -0 -r grep -a -l -Z -E -- "-----BEGIN" -- 2>/dev/null; git -c core.quotepath=false ls-files --others --ignored --exclude-standard -z 2>/dev/null | grep -z -v -E '__pycache__/[^/]*\.pyc$' | sed -z 's/^-$/.\//' | xargs -0 -r grep -a -l -Z -E -- "-----BEGIN" -- 2>/dev/null; } | sort -z -u > "$KANDIDAT_HDR_BERKAS" || true
RAHASIA_HDR=""
# Audit 2030: jendela uji NUL diperlebar ke
# 16 MB (8000 byte dulu melewatkan NUL pertama
# yang duduk lebih jauh). Audit 2031: kandidat
# dari indeks diuji dari ISI INDEKS juga, bukan
# hanya pohon kerja. Audit 2032: od hilang /
# keluarannya kosong = kandidat dianggap biner
# (gagal-terbuka terkendali, bukan mati diam).
biner_atau_tak_teruji() {
  # Audit 3625: NUL dicari awk RS=NUL dengan sentinel
  # di kedua ujung (od -tx1 mengembang ~4x dan jadi
  # fase termahal kedua). Sentinel awal NUL + akhir
  # 'x': n>=3 = ada NUL sungguhan; n==2 dan total 1
  # = masukan kosong (tetap dianggap biner, 2032).
  hasil_nul="$({ printf '\0'; head -c 16777216; printf 'x'; } 2>/dev/null | awk 'BEGIN { RS = "\0" } { n++; total += length($0); if (n >= 3) exit } END { print n + 0, total + 0 }' || true)"
  case "$hasil_nul" in
    "2 1"|3*|4*|5*|6*|7*|8*|9*) return 0 ;;
    "2 "*) return 1 ;;
    *) return 0 ;;
  esac
}
while IFS= read -r -d '' f_hdr; do
  [ -n "$f_hdr" ] || continue
  kena_hdr=0
  if [ -f "$f_hdr" ] && biner_atau_tak_teruji < "$f_hdr"; then
    kena_hdr=1
  fi
  if [ "$kena_hdr" = 0 ] && git show ":$f_hdr" 2>/dev/null | biner_atau_tak_teruji; then
    kena_hdr=1
  fi
  # Audit 2912: isi di HEAD ikut diuji - kandidat dari
  # HEAD bisa tak punya wujud di indeks/pohon kerja.
  if [ "$kena_hdr" = 0 ] && git show "HEAD:$f_hdr" 2>/dev/null | biner_atau_tak_teruji; then
    kena_hdr=1
  fi
  if [ "$kena_hdr" = 1 ]; then
    RAHASIA_HDR="$(printf '%s\n%s' "$RAHASIA_HDR" "$f_hdr")"
  fi
done < "$KANDIDAT_HDR_BERKAS"
rm -f "$KANDIDAT_HDR_BERKAS"
if [ -n "$RAHASIA_HDR" ]; then
  RAHASIA="$(printf '%s\n%s\n' "$RAHASIA" "$RAHASIA_HDR" | sed '/^$/d' | sort -u || true)"
fi
# Audit 1458: satu lintasan untuk dua cabang — entri bertanda t:
# (terlacak) / u: (tak terlacak/terabaikan); berkas u: juga diuji
# pola per-baris di lintasan yang sama (dulu loop terpisah
# memindai berkas tak terlacak dua kali).
  # Audit 1505/1506: komentar yang menyela belahan mematahkan
  # kedua pola bungkus (header maupun token).
  # Audit 1526: yang dibuang hanya AKSARA '#' itu sendiri,
  # BUKAN isi sesudahnya — cara lama ('s/#.*//') menelan
  # potongan rahasia yang duduk sesudah '#' di baris yang
  # sama (regresi: bentuk "warna #fff token: <paruh>" dan
  # "# x -----BEGIN ..." lolos, padahal tertangkap sebelum
  # Audit 1505). Kata komentar yang tersisa adalah pengisi
  # alfanumerik yang ditoleransi kedua pola.
  # Audit 1528: baris tanda-baca murni (tanpa alfanumerik)
  # dibuang sebelum perataan — menyela belahan dengan
  # '***' atau '...' dulu mematahkan kedua pola. Baris
  # '-----' persis DIPERTAHANKAN: itu penutup header
  # kunci, bukan hiasan. (Baris komentar '//' TIDAK
  # dibuang: isinya diperiksa — lihat Audit 1567.)
  # Audit 1543: sela CAMPURAN (kata + simbol) ikut
  # ditangani — aksara pemutus '!', ';', '*', '.'
  # dibuang dari semua baris (tak satu pun anggota
  # charset token/header/badan base64); ':' yang diikuti
  # spasi dinetralkan kecuali pada baris berbentuk token
  # (komentar '# catatan: penting' dulu mematahkannya).
  # Audit 1547: penanda komentar blok TIDAK lagi membuang
  # barisnya — cara 1543 menelan baris PEMBAWA rahasia
  # ('* -----BEGIN ...' sebagai bullet/komentar blok
  # lolos). Kini hanya penandanya yang dikupas (pola
  # Audit 1526 untuk '#'): isi baris tetap diperiksa.
  # Audit 1553: himpunan aksara buang diperluas ke sela
  # campuran yang terprobe lolos: ',' '/' '<' '>' '|'
  # '\' dan apostrof (lewat escape oktal "\047" karena
  # program awk berbalut petik tunggal) — komentar HTML
  # '<!-- jeda -->', sela 'dan/atau', '# don't dulu',
  # dan '|'/'\' sebaris kini ikut menyatu. Kelasnya
  # pada dasarnya terbuka; ini himpunan yang realistis.
  # Audit 1552: pengecualian penetralan ':' diganti —
  # dulu baris berbentuk token dikecualikan utuh, jadi
  # belahan PERSIS di ':'+spasi lolos (titik duanya ikut
  # dinetralkan karena barisnya tak memuat token utuh).
  # Kini ':' yang didahului DIGIT (ciri titik dua token)
  # dilindungi per aksara lewat SUBSEP sebelum
  # penetralan, lalu dipulihkan — titik dua prosa
  # (didahului huruf) tetap dinetralkan.
  # Audit 1560: perlindungan diganti kontekstual — cara
  # 1552 melindungi ':' sesudah DIGIT APA PUN di SEMUA baris,
  # jadi baris sela prosa berisi jam/versi ('# selesai
  # 12: 30', '# versi 2: final') ikut dilindungi dan titik
  # duanya mendarat di blob di antara paruh rahasia,
  # mematahkan kedua pola (REGRESI, terprobe rc=0). Kini
  # yang dilindungi hanya ':' yang didahului >=5 digit
  # beruntun (bentuk titik dua token itu sendiri) — titik
  # dua jam (2 digit) dan versi (1 digit) tetap dinetralkan.
  # Audit 1565: perlindungan 1560 masih lebih sempit
  # daripada penetralan dalam dua bentuk — (a) titik dua
  # token di AWAL baris kedua dengan digitnya terbelah
  # (ekor digit baris sebelumnya + kepala digit baris ini
  # harus dijumlahkan; dilacak lewat 'ekordgt'), dan
  # (b) titik dua diikuti TAB (perlindungan hanya
  # mencocokkan spasi persis, penetralan [[:space:]]).
  # Keduanya kini dicakup: kelas penetralan yang sama
  # dipakai perlindungan, plus aturan lintas-baris itu.
  # Audit 1566: byte SUBSEP (\034) yang SUDAH ada di
  # berkas sumber dibuang lebih dulu sebelum perlindungan
  # menandai apa pun — langkah pulih lama menulis ulang
  # SEMUA byte itu menjadi ':', sehingga byte bawaan bisa
  # "menempa" titik dua token dari ketiadaan (positif
  # palsu) atau menelan belahan di baris sela (lolos).
  # Sesudah pembuangan ini, satu-satunya SUBSEP di blob
  # adalah tanda perlindungan sendiri.
  # Audit 1567: pemeriksaan buang-baris '//' yang dulu
  # ada di program awk ini MATI sejak Audit 1553 ('/'
  # dibuang sebagai aksara lebih dulu, jadi pola
  # '^//'-nya tak pernah bisa cocok) — kini dihapus
  # tuntas. Perilaku yang berlaku dan SENGAJA: baris
  # '//' tidak dibuang; garis miringnya dikupas sebagai
  # tanda baca dan isinya ikut diperiksa (header di baris
  # '// -----BEGIN ...' tertangkap). Terkunci skenario
  # uji 1567.
  # Audit 1584: ekordgt diukur pada salinan baris yang
  # ekor whitespace-nya (spasi/tab/CR) sudah dibuang —
  # whitespace itu dibuang dari blob oleh perataan,
  # jadi baris berkas CRLF tetap dihitung berakhir
  # digit.
  # Audit 1585: baris yang seluruh isinya digit
  # MENAMBAHKAN ekordgt lama (deret digit token bisa
  # terbelah lebih dari dua baris), bukan menimpanya.
  # Audit 1586: baris yang dibuang (kosong/tanda-baca
  # murni) TIDAK menyentuh ekordgt — baris itu
  # transparan di blob, jadi rantai digit
  # lintas-barisnya utuh.
# Audit 1595/1625: SATU proses awk untuk semua berkas (dulu
# awk+tr+grep per berkas: 3 proses x jumlah berkas, program
# awk di-parse ulang tiap berkas). Program per barisnya sama
# persis dengan program lama (kini berbentuk fungsi proses());
# blob tiap berkas dirangkai di dalam awk lalu dicocokkan ke
# POLA_BUNGKUS sekali per berkas. Daftar berkas diteruskan
# sebagai argumen awk dari array bash aliran -z yang sama,
# jadi nama berkas ber-newline tetap utuh (Audit 1454).
# Audit 1626: pengukuran ekordgt hanya membayar salinan ekort
# bila baris memuat digit — baris tanpa digit pasti berakhir
# ekordgt 0 di kedua cabang lama, jadi pintasannya setara.
# Audit 2912: entri h: = berkas yang ada di HEAD tapi
# terhapus dari indeks (git rm) - isinya hanya hidup di
# blob HEAD dan diwujudkan dari sana di loop bawah.
# Audit 3691: entri h: diperluas ke SEMUA berkas yang
# isi indeksnya berbeda dari HEAD (modifikasi/tipe/
# rename/copy ter-stage, bukan hanya hapus): header
# atau token terbelah-whitespace yang hanya hidup di
# HEAD dulu lolos fase bungkus bila perbaikannya sudah
# ter-stage, padahal commit berisi rahasia itu ikut
# ter-push bersama commit perbaikannya. Daftar diambil
# dari diff mentah ter-stage terhadap HEAD (jalur LAMA
# untuk rename/copy); berkas baru ter-stage (A) tak
# punya blob HEAD dan dilewati. Di checkout bersih CI
# daftar ini kosong, jadi tak ada biaya tambahan.
mapfile -d '' ENTRI_BUNGKUS < <({ git -c core.quotepath=false ls-files -z | sed -z 's/^/t:/'; git -c core.quotepath=false ls-files --others --exclude-standard -z | sed -z 's/^/u:/'; git -c core.quotepath=false ls-files --others --ignored --exclude-standard -z | sed -z 's/^/u:/'; git -c core.quotepath=false diff --cached --raw -z -M -C HEAD 2>/dev/null | awk 'BEGIN { RS = "\0"; sisa3691 = 0 } { if (sisa3691 == 0) { if ($0 == "") next; n3691 = split($0, kolom3691, " "); status3691 = kolom3691[n3691]; sisa3691 = (status3691 ~ /^[RC]/) ? 2 : 1; pertama3691 = 1; next } if (pertama3691 && status3691 !~ /^A/) printf "h:%s%c", $0, 0; pertama3691 = 0; sisa3691-- }'; } | sort -zu)
DAFTAR_BUNGKUS=()
# Audit 1886: berkas terlacak yang hanya ada di indeks
# (terhapus dari pohon kerja) diwujudkan dari indeks ke
# berkas sementara agar fase bungkus tetap meratakannya;
# nama tampil dipetakan kembali sesudah awk berjalan.
TMPBUNGKUS="$(mktemp -d 2>/dev/null)" || { echo "${ANO_ERR}GAGAL: direktori sementara tak bisa dibuat - periksa TMPDIR (fase bungkus tak berjalan, hasil tak bisa dipercaya)"; exit 1; }
trap 'rm -f "$KANDIDAT_HDR_BERKAS"; rm -rf "$TMPBUNGKUS"' EXIT
PETA_TMP1886=()
PETA_ASAL1886=()
# Audit 2510: keadaan "pohon kerja berbeda dari indeks"
# dulu dibayar per berkas (satu git diff --quiet untuk
# tiap berkas terlacak yang ada); kini satu panggilan
# git diff --name-only untuk seluruh pohon, dimuat ke
# peta asosiatif. Bila git diff-nya sendiri gagal, semua
# berkas dianggap berbeda (arah aman lama: wujudkan).
declare -A PETA_BERBEDA_INDEKS=()
INDEKS_TAK_TERBACA=""
if git -c core.quotepath=false diff --name-only -z > "$TMPBUNGKUS/berbeda-indeks" 2>/dev/null; then
  while IFS= read -r -d '' nama_berbeda2510; do
    PETA_BERBEDA_INDEKS["$nama_berbeda2510"]=1
  done < "$TMPBUNGKUS/berbeda-indeks"
else
  INDEKS_TAK_TERBACA=1
fi
for entri in "${ENTRI_BUNGKUS[@]}"; do
  f=${entri#?:}
  if [ -f "$f" ]; then
    # Audit 2097: nama persis '-' dibaca grep/awk
    # sebagai stdin - serahkan sebagai ./-
    if [ "$f" = "-" ]; then
      DAFTAR_BUNGKUS+=("./-")
    else
      DAFTAR_BUNGKUS+=("$f")
    fi
  fi
  # Audit 1891: isi ter-stage yang berbeda dari pohon
  # kerja (diganti jinak sesudah stage, atau berkasnya
  # hilang) ikut diwujudkan dari indeks.
  if [ "${entri%%:*}" = "t" ] && { [ ! -f "$f" ] || [ -n "$INDEKS_TAK_TERBACA" ] || [ -n "${PETA_BERBEDA_INDEKS[$f]:-}" ]; }; then
    wujud1886="$TMPBUNGKUS/${#PETA_TMP1886[@]}"
    if git show ":$f" > "$wujud1886" 2>/dev/null; then
      DAFTAR_BUNGKUS+=("$wujud1886")
      PETA_TMP1886+=("$wujud1886")
      PETA_ASAL1886+=("$f")
    else
      rm -f "$wujud1886"
    fi
  fi
  # Audit 2912: entri h: diwujudkan dari blob HEAD
  # (mekanisme sama seperti wujud indeks Audit 1886).
  if [ "${entri%%:*}" = "h" ]; then
    wujud2912="$TMPBUNGKUS/${#PETA_TMP1886[@]}"
    if git show "HEAD:$f" > "$wujud2912" 2>/dev/null; then
      DAFTAR_BUNGKUS+=("$wujud2912")
      PETA_TMP1886+=("$wujud2912")
      PETA_ASAL1886+=("$f")
    else
      rm -f "$wujud2912"
    fi
  fi
done
# Audit 3640: probe pola di awk setempat - contoh
# dirakit dari potongan (skrip memindai dirinya
# sendiri) dan wajib kena; pola yang panic/buta di
# awk ini menggagalkan gerbang terang, bukan hijau.
if ! awk -v POLA="$POLA_TOKEN_AWK" 'BEGIN {
  sk = "sk-"; for (i = 0; i < 48; i++) sk = sk "A"
  pj = "sk-proj-"; for (i = 0; i < 48; i++) pj = pj "A"
  sg = "SG."; for (i = 0; i < 22; i++) sg = sg "A"; sg = sg "."
  for (i = 0; i < 41; i++) sg = sg "A"
  ok = ((" " sk " ") ~ POLA) && ((" " pj " ") ~ POLA) \
    && ((" " sg " ") ~ POLA) && !((" teks jinak biasa ") ~ POLA)
  exit(ok ? 0 : 1)
}'; then
  gagal_msg "pola token tak terkompilasi/buta di awk setempat - fase bungkus tak bisa dipercaya (Audit 3640)"
fi
if BUNGKUS="$(awk -v POLA="$POLA_TOKEN_AWK" '
function celahBersih(s, n,   i) {
  # Audit 2892: isi celah wajib kelas aksara pola
  # header lama [A-Za-z0-9_-] - tanpa ini urutan
  # penanda yang kebetulan berdekatan di teks biasa
  # (komentar/pola di skrip ini sendiri) ikut kena.
  for (i = 1; i <= n; i++) {
    if (substr(s, i, 1) !~ /[A-Za-z0-9_-]/) return 0
  }
  return 1
}
function celahUnit(s, n,   i, c) {
  # Audit 2892: celah 1-2 pola lama berbentuk unit
  # ([A-Za-z0-9_]|--+) - tanda minus WAJIB beruntun
  # minimal dua; minus tunggal di tengah celah membuat
  # pola lama tak cocok. Tanpa aturan ini dokumen contoh
  # header teredaksi (Audit 1554: 'CONTOH-' ber-minus
  # tunggal) ikut terflag - terbukti di suite.
  for (i = 1; i <= n; i++) {
    c = substr(s, i, 1)
    if (c ~ /[A-Za-z0-9_]/) continue
    if (c == "-" && (substr(s, i - 1, 1) == "-" || substr(s, i + 1, 1) == "-")) continue
    return 0
  }
  return 1
}
function kenaHeader(b,   sisa, p, s2, q, s3, r, s4, t, ekor, i, c) {
  # Audit 2892: header kunci dicari dengan hitungan
  # posisi antar penanda, TANPA regex bercelah besar
  # (regex bercelah lebar diuji per jendela terbukti
  # lambat). Urutannya: penanda awal, celah bersih
  # <= 600, kata tengah pertama, celah bersih, kata
  # tengah kedua, celah bersih, lima tanda minus,
  # lalu >= 16 aksara base64 - setara pola header
  # lama pada blob hasil proses(). Komentar ini
  # SENGAJA tak menulis urutan penandanya secara
  # harfiah: teksnya sendiri pernah memicu vonis
  # pola rahasia pada berkas ini (terbukti lokal).
  sisa = b
  while ((p = index(sisa, "-----BEGIN")) > 0) {
    s2 = substr(sisa, p + 10)
    while ((q = index(s2, "PRIVATE")) > 0 && q <= 601) {
      if (celahUnit(s2, q - 1)) {
        s3 = substr(s2, q + 7)
        while ((r = index(s3, "KEY")) > 0 && r <= 601) {
          if (celahUnit(s3, r - 1)) {
            s4 = substr(s3, r + 3)
            t = index(s4, "-----")
            if (t > 0 && t <= 601 && celahBersih(s4, t - 1)) {
              ekor = substr(s4, t + 5)
              i = 0
              while (i < length(ekor)) {
                c = substr(ekor, i + 1, 1)
                if (c ~ /[A-Za-z0-9+\/=]/) i++; else break
              }
              if (i >= 16) return 1
            }
          }
          s3 = substr(s3, r + 3)
        }
      }
      s2 = substr(s2, q + 7)
    }
    sisa = substr(sisa, p + 10)
  }
  return 0
}
function kenaSendGrid(b,   sisa, p, ekor, i, c, d, u, l) {
  # Audit 3626: kunci SendGrid terbelah dua baris tak
  # pernah cocok pola SG\. di blob karena perataan
  # mengupas kedua titiknya - yang tersisa "SG" +
  # 63-65 aksara [A-Za-z0-9_-] beruntun (22 + ekor
  # 41-43). Bentuk tanpa titik itu dinilai di sini
  # dengan penjaga campuran aksara kunci acak pada
  # 63 aksara pertama (>=2 digit, >=10 huruf besar,
  # 10-35 huruf kecil - prosa/kode yang menyambung di
  # blob huruf kecilnya mendominasi jauh di atas itu)
  # agar teks biasa berawalan SG tak ikut tervonis.
  sisa = b
  while ((p = index(sisa, "SG")) > 0) {
    ekor = substr(sisa, p + 2)
    d = 0; u = 0; l = 0
    for (i = 1; i <= 63; i++) {
      c = substr(ekor, i, 1)
      if (c ~ /[0-9]/) d++
      else if (c ~ /[A-Z]/) u++
      else if (c ~ /[a-z]/) l++
      else if (c != "_" && c != "-") break
    }
    if (i > 63 && d >= 2 && u >= 10 && l >= 10 && l <= 35) return 1
    sisa = substr(sisa, p + 2)
  }
  return 0
}
function kenaPola(b) {
  if ((" " b " ") ~ POLA) return 1
  if (kenaSendGrid(b)) return 1
  return kenaHeader(b)
}
function proses(line,   awal, hd, sp, pos, s, ekort, hx, hv, ox, ov) {
  $0 = line
  if (index($0, "\0")) gsub(/\0/, "")
  # Audit 1885: dekode escape heksa \xHH dan oktal \NNN
  # (bentuk $'...' dan printf) ke aksara aslinya sebelum
  # kupasan lain - token ter-encode tersambung kembali.
  # Nilai byte dihitung dari indeks heksa (portabel
  # mawk/gawk, tanpa strtonum).
  while (index($0, "\\x") && match($0, /\\x[0-9a-fA-F][0-9a-fA-F]/)) {
    hx = substr($0, RSTART + 2, 2)
    hv = (index("0123456789abcdef", tolower(substr(hx, 1, 1))) - 1) * 16 + (index("0123456789abcdef", tolower(substr(hx, 2, 1))) - 1)
    $0 = substr($0, 1, RSTART - 1) sprintf("%c", hv) substr($0, RSTART + 4)
  }
  while (index($0, "\\") && match($0, /\\[0-7][0-7][0-7]/)) {
    ox = substr($0, RSTART + 1, 3)
    ov = (substr(ox, 1, 1) + 0) * 64 + (substr(ox, 2, 1) + 0) * 8 + (substr(ox, 3, 1) + 0)
    $0 = substr($0, 1, RSTART - 1) sprintf("%c", ov) substr($0, RSTART + 4)
  }
  # Audit 1890: escape unicode \uXXXX - nilai di
  # bawah 0x80 (semua aksara token) didekode persis;
  # di atasnya %c memotong ke byte rendah, yang untuk
  # keluarga spasi/tak-terlihat jatuh ke kelas yang
  # ikut terlarut perataan (atau memutus rantai).
  while (index($0, "\\u") && match($0, /\\u[0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F]/)) {
    ux = substr($0, RSTART + 2, 4)
    uv = (index("0123456789abcdef", tolower(substr(ux, 1, 1))) - 1) * 4096 + (index("0123456789abcdef", tolower(substr(ux, 2, 1))) - 1) * 256 + (index("0123456789abcdef", tolower(substr(ux, 3, 1))) - 1) * 16 + (index("0123456789abcdef", tolower(substr(ux, 4, 1))) - 1)
    $0 = substr($0, 1, RSTART - 1) sprintf("%c", uv) substr($0, RSTART + 6)
  }
  # Audit 1924: escape unicode modal \U + 8 digit -
  # nilai aksara token di bawah 0x80 persis, di atasnya
  # terpotong byte rendah seperti \u (1889).
  while (index($0, "\\U") && match($0, /\\U[0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F][0-9a-fA-F]/)) {
    wx = substr($0, RSTART + 2, 8)
    wv = 0
    for (wi = 1; wi <= 8; wi++) wv = wv * 16 + (index("0123456789abcdef", tolower(substr(wx, wi, 1))) - 1)
    $0 = substr($0, 1, RSTART - 1) sprintf("%c", wv) substr($0, RSTART + 10)
  }
  # Audit 1889: oktal dua digit ($'\72' = ':') juga
  # didekode - gelung 3 digit di atas sudah menghabiskan
  # bentuk panjangnya lebih dulu.
  while (index($0, "\\") && match($0, /\\[0-7][0-7]/)) {
    ox = substr($0, RSTART + 1, 2)
    ov = (substr(ox, 1, 1) + 0) * 8 + (substr(ox, 2, 1) + 0)
    $0 = substr($0, 1, RSTART - 1) sprintf("%c", ov) substr($0, RSTART + 3)
  }
  # Audit 3625: penjaga index() + gsub gabungan -
  # dulu belasan gsub per baris (154 ribu baris).
  # Kelas gabungan setara himpunan gsub lama
  # (SUBSEP \034 termasuk rentang \016-\037);
  # urutan \[tnr] tetap sebelum backslash dikupas.
  if (index($0, "/") || index($0, "*")) { sub(/^[[:space:]]*\/\*/, ""); sub(/^[[:space:]]*\*+/, ""); sub(/\*\/[[:space:]]*$/, "") }
  if (index($0, "\\")) gsub(/\\[tnr]/, "")
  gsub(/[!#;*.,\/<>|\\\047\001-\010\016-\037\177@=+%&~$^?{}\[\]]/, "")
  # Audit 1882: aksara tak terlihat (ZWSP/ZWNJ/ZWJ/word
  # joiner/soft hyphen) yang menyela token ikut dikupas.
  # Audit 1883: keluarga spasi Unicode lain (en/em/
  # thin/narrow/hair/ideografis) ikut dikupas.
  # Audit 2891: NEL (U+0085), kontrol bidi (U+202A-202E),
  # dan isolate (U+2066-2069) yang menyela token ikut dikupas.
  if ($0 ~ "[\302-\357]") { while (gsub("\357\273\277|\302\240|\342\200\203|\342\200\213|\342\200\214|\342\200\215|\342\201\240|\302\255|\342\200\200|\342\200\201|\342\200\202|\342\200\204|\342\200\205|\342\200\206|\342\200\207|\342\200\210|\342\200\211|\342\200\212|\342\200\250|\342\200\251|\342\200\257|\342\201\237|\343\200\200|\302\205|\342\200\252|\342\200\253|\342\200\254|\342\200\255|\342\200\256|\342\201\246|\342\201\247|\342\201\250|\342\201\251", "")) {} }
  if (ekordgt > 0) {
    awal = $0; sub(/^[[:space:]]*/, "", awal); hd = 0
    if (match(awal, /^[0-9]+/)) hd = RLENGTH
    if (ekordgt + hd >= 5 && substr(awal, hd + 1, 1) == ":" && substr(awal, hd + 2, 1) ~ /[[:space:]]/) {
      sp = length($0) - length(awal); pos = sp + hd + 1
      $0 = substr($0, 1, pos - 1) SUBSEP substr($0, pos + 2)
    }
  }
  if (index($0, ":") || index($0, SUBSEP)) {
    while (match($0, /[0-9][0-9][0-9][0-9][0-9]:[[:space:]]/)) {
      $0 = substr($0, 1, RSTART + 4) SUBSEP substr($0, RSTART + 7)
    }
    gsub(/:[[:space:]]/, " "); gsub(SUBSEP, ":")
  }
  if ($0 !~ /[A-Za-z0-9]/) { s = $0; gsub(/[[:space:]\r]/, "", s); if (s != "-----") { return "" } }
  if ($0 ~ /[0-9]/) {
    ekort = $0; sub(/[ \t\r\013\014]+$/, "", ekort)
    if (ekort ~ /^[0-9]+$/) { ekordgt = ekordgt + length(ekort) }
    else { ekordgt = 0; if (match(ekort, /[0-9]+$/)) ekordgt = RLENGTH }
  } else { ekordgt = 0 }
  gsub(/[ \t\r\013\014\012]/, "", $0)
  # Audit 2891: pemisah petik/kurung/backtick yang
  # DIAPIT dua aksara token dilucuti, agar token yang
  # dibelah satu aksara itu menyambung lagi. Pemisah
  # yang tak diapit (rakitan string berpetik di kode
  # uji) dibiarkan - fixture token yang memang dirakit
  # dari potongan tidak ikut tertangkap.
  while ($0 ~ /["()`]/ && match($0, /[A-Za-z0-9]["()`][A-Za-z0-9]/)) {
    $0 = substr($0, 1, RSTART) substr($0, RSTART + 2)
  }
  return $0
}
BEGIN {
  for (i = 1; i < ARGC; i++) {
    f = ARGV[i]
    blob = ""; ekordgt = 0; kena = 0; npot = 0; panjang = 0; delete potongan
    while ((getline baris < f) > 0) {
      hasil_proses = proses(baris)
      potongan[++npot] = hasil_proses; panjang += length(hasil_proses)
      if (panjang > 65536) {
        blob = ""
        for (j = 1; j <= npot; j++) blob = blob potongan[j]
        if (kenaPola(blob)) kena = 1
        blob = substr(blob, length(blob) - 8191)
        delete potongan; potongan[1] = blob; npot = 1; panjang = length(blob)
      }
      # Audit 1967: jendela geser - akumulasi blob
      # utuh kuadratik di mawk (berkas 8 MB = menit).
      # Rentang kecocokan pola bungkus pendek (awalan
      # digit + ':' + ekor token, jauh di bawah
      # 8192), jadi ekor 8192 aksara terakhir cukup
      # memuatnya; kecocokan diperiksa sebelum
      # pemangkasan dan sekali di akhir berkas.
      # Audit 3625: pemeriksaan dibatch per 65536
      # aksara (dulu per baris sesudah 8192, jadi blob
      # 8 KB diuji regex ratusan ribu kali) dan
      # potongan ditampung array, baru digabung saat
      # pemeriksaan - tumpang-tindih ekor 8192 tetap
      # menjamin kecocokan lintas pangkasan tertangkap.
    }
    close(f)
    blob = ""
    for (j = 1; j <= npot; j++) blob = blob potongan[j]
    if (kena || kenaPola(blob)) { nama2130 = f; gsub(/\\/, "\\\\", nama2130); gsub(/\n/, "\\n", nama2130); print nama2130 }
  }
  exit
}' "${DAFTAR_BUNGKUS[@]}")"; then
  RC_BUNGKUS=0
else
  RC_BUNGKUS=$?
fi
if [ "$RC_BUNGKUS" -ne 0 ]; then
  gagal_msg "fase bungkus awk gagal (rc=$RC_BUNGKUS) - deteksi token/header terbelah tak berjalan, hasil tak bisa dipercaya (Audit 3640)"
fi
# Audit 1892/1893: pemetaan nama tampil TANPA sed -
# pencocokan string persis bash, jadi aksara '&'
# (pengembang sisi pengganti) dan '|' (delimiter)
# di nama berkas tak merusak nama maupun skrip.
if [ -n "$BUNGKUS" ]; then
  BUNGKUS_PETA=""
  while IFS= read -r baris1886; do
    tampil1886="$baris1886"
    for i1886 in "${!PETA_TMP1886[@]}"; do
      if [ "$baris1886" = "${PETA_TMP1886[$i1886]}" ]; then
        tampil1886="${PETA_ASAL1886[$i1886]}"
        break
      fi
    done
    BUNGKUS_PETA="${BUNGKUS_PETA:+$BUNGKUS_PETA$'\n'}$tampil1886"
  done <<< "$BUNGKUS"
  BUNGKUS="$BUNGKUS_PETA"
fi
rm -rf "$TMPBUNGKUS"
for entri in "${ENTRI_BUNGKUS[@]}"; do
  f=${entri#?:}
  # Audit 2097: grep atas nama persis '-' membaca
  # stdin (menggantung/menelan) - pakai ./-
  sasaran2097="$f"
  if [ "$f" = "-" ]; then sasaran2097="./-"; fi
  if [ "${entri%%:*}" = "u" ] && [ -f "$f" ] && grep -q -E -- "$POLA_RAHASIA" "$sasaran2097" 2>/dev/null; then
    tampil2130="${sasaran2097//\\/\\\\}"
    tampil2130="${tampil2130//$'\n'/\\n}"
    BUNGKUS="$(printf '%s\n%s\n' "$BUNGKUS" "$tampil2130")"
  fi
done
RAHASIA="$(printf '%s\n%s\n' "$RAHASIA" "$BUNGKUS" | sed '/^$/d' | sort -u || true)"
if [ -n "$RAHASIA" ]; then
  gagal_msg "isi berkas memuat pola rahasia (private key/token): $(printf '%s' "$RAHASIA" | tr '\n' ' ')"
fi
# Audit 2927: nama berkas ikut diperiksa - token yang
# hanya hidup sebagai nama berkas dulu lolos semua
# fase karena semua fase memindai isi.
NAMA_RAHASIA="$( { git -c core.quotepath=false ls-files 2>/dev/null; git -c core.quotepath=false ls-files --others --exclude-standard 2>/dev/null; git -c core.quotepath=false ls-files --others --ignored --exclude-standard 2>/dev/null; } | sort -u | grep -E -- "$POLA_TOKEN" || true)"
if [ -n "$NAMA_RAHASIA" ]; then
  gagal_msg "nama berkas memuat pola rahasia/token: $(printf '%s' "$NAMA_RAHASIA" | tr '\n' ' ')"
fi
exit $gagal
