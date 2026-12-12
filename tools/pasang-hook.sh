#!/bin/sh

set -e
HOOK_DIR=$(git rev-parse --git-path hooks 2>/dev/null) || {
    echo "GAGAL: jalankan skrip ini dari dalam repo git (git rev-parse gagal)." >&2
    exit 1
}
HOOK="$HOOK_DIR/pre-push"
mkdir -p "$HOOK_DIR"
# Audit 3780: berkas sementara via mktemp (nama
# dapat-ditebak .baru-$$ bisa ditanami symlink yang
# diikuti cat > heredoc).
sementara=$(mktemp "$HOOK_DIR/.pre-push.baru.XXXXXX") || {
    echo "GAGAL: berkas sementara hook tak bisa dibuat di $HOOK_DIR" >&2
    exit 1
}
trap 'rm -f "$sementara"' EXIT
# Audit 3782: hook lama bukan berkas reguler/symlink
# (FIFO/direktori/device) ditolak di muka - FIFO dulu
# menggantung cat > selamanya dan direktori
# meninggalkan sisa .baru; trap di atas membersihkan
# sementara pada semua jalur keluar.
if [ -e "$HOOK" ] && [ ! -f "$HOOK" ] && [ ! -L "$HOOK" ]; then
    echo "GAGAL: $HOOK bukan berkas reguler (FIFO/direktori/device); hook tidak diubah." >&2
    exit 1
fi
cat > "$sementara" <<'HOOK'
#!/bin/sh
# Audit 3781: integritas badan hook (baris pertama,
# sebelum apa pun) - penanda akhir wajib ada; hook
# terpotong dulu lolos self-test/push. Pola dirakit
# terpisah agar pemeriksa ini sendiri tak cocok.
if [ -f "$0" ]; then
    pola3781='penanda-akhir-hook-378'
    pola3781="${pola3781}1"
    ada3781=0
    while IFS= read -r baris3781 || [ -n "$baris3781" ]; do
        case "$baris3781" in
            *"$pola3781"*) ada3781=1 ;;
        esac
    done < "$0"
    if [ "$ada3781" != 1 ]; then
        echo "GAGAL: hook pre-push terpotong (penanda akhir hilang) - pasang ulang: sh tools/pasang-hook.sh" >&2
        exit 1
    fi
fi
# Audit 3783: penanda self-test bukan lagi $1 -
# nama remote "--self-test" sah bagi git dan dulu
# melewati seluruh hook. Kini variabel lingkungan
# khusus + tanpa argumen (git selalu memberi dua
# argumen ke pre-push).
if [ "${PASANG_HOOK_SELF_TEST:-}" = "1" ] && [ $# -eq 0 ]; then
    exit 0
fi
# Audit 3784: hook asing lama yang dicadangkan
# installer dirantai - dijalankan lebih dulu dengan
# argumen + stdin yang sama; gagalnya menggagalkan
# push. Stdin ditampung sekali agar rantai dan
# pemeriksaan ini membaca baris ref yang sama.
masukan3784=$(mktemp) || exit 1
trap 'rm -f "$masukan3784"' EXIT
cat > "$masukan3784"
rantai3784="$(dirname "$0")/pre-push.rantai"
if [ -f "$rantai3784" ]; then
    nama3784=$(cat "$rantai3784")
    case "$nama3784" in
        */*|"") ;;
        *)
            if [ -x "$(dirname "$0")/$nama3784" ]; then
                "$(dirname "$0")/$nama3784" "$@" < "$masukan3784" || exit $?
            fi
            ;;
    esac
fi
rentang_semua=""
perlu_fallback=0
sha_cek=""
while read -r ref_lokal sha_lokal ref_remote sha_remote; do
    # Audit 2928: sha_lokal nol semua = penghapusan
    # branch - tak ada konten baru; membentuk rentang
    # ke sha nol hanya memicu fallback tak terkait.
    case "$sha_lokal" in
        ""|0000000000000000000000000000000000000000) continue ;;
    esac
    sha_cek="$sha_cek $sha_lokal"
    case "$sha_remote" in
        ""|0000000000000000000000000000000000000000)
            # Audit 3030: ref BARU (branch/tag yang belum
            # ada di remote) - dulu dilewati diam-diam
            # sehingga push campuran (ref lama + ref
            # baru) tak pernah memindai isi ref baru.
            # Rentangnya kini dibentuk dari titik temu
            # dengan origin/main; ref yang menunjuk
            # commit yang sudah di main tak menambah
            # rentang (jalurnya sudah terverifikasi);
            # tanpa titik temu, fallback ikut jalan.
            dasar=$(git merge-base origin/main "$sha_lokal" 2>/dev/null) || dasar=""
            if [ -n "$dasar" ] && [ "$dasar" != "$sha_lokal" ]; then
                rentang_semua="$rentang_semua $dasar..$sha_lokal"
            elif [ -z "$dasar" ]; then
                perlu_fallback=1
            fi
            ;;
        *) rentang_semua="$rentang_semua $sha_remote..$sha_lokal" ;;
    esac
done < "$masukan3784"
if [ -n "$rentang_semua" ]; then
    for rentang in $rentang_semua; do
        if ! python3 tools/verifikasi-patch.py --rentang "$rentang"; then exit 1; fi
    done
    if [ "$perlu_fallback" = 1 ]; then
        if ! python3 tools/verifikasi-patch.py; then exit 1; fi
    fi
else
    if ! python3 tools/verifikasi-patch.py; then exit 1; fi
fi
# Audit 2965: cek-cepat tanpa argumen hanya memindai
# HEAD + pohon kerja tempat berdiri - commit di ref
# bukan-HEAD yang ikut di-push tak pernah ia lihat.
# Tiap ujung ref bukan-HEAD kini dipindai juga, di
# worktree sementara pada commit itu (memakai
# cek-cepat versi ref itu sendiri).
kepala=$(git rev-parse HEAD 2>/dev/null) || kepala=""
sudah=""
for sha in $sha_cek; do
    if [ "$sha" = "$kepala" ]; then continue; fi
    case " $sudah " in *" $sha "*) continue ;; esac
    sudah="$sudah $sha"
    tmp_w=$(mktemp -d) || exit 1
    if ! git worktree add -q --detach "$tmp_w/w" "$sha"; then
        rm -rf "$tmp_w"
        exit 1
    fi
    if ! (cd "$tmp_w/w" && bash scripts/cek-cepat.sh); then
        git worktree remove --force "$tmp_w/w" 2>/dev/null
        rm -rf "$tmp_w"
        exit 1
    fi
    git worktree remove --force "$tmp_w/w" 2>/dev/null
    rm -rf "$tmp_w"
done
rm -f "$masukan3784"
exec bash scripts/cek-cepat.sh
# penanda-akhir-hook-3781
HOOK
rantai3784=""
identik3784=0
if [ -f "$HOOK" ] && cmp -s "$sementara" "$HOOK"; then
    identik3784=1
fi
if [ -f "$HOOK" ] && ! cmp -s "$sementara" "$HOOK"; then
    cadang="$HOOK.bak"
    n=1
    # Audit 3780: cadangan symlink menggantung pun
    # dilewati - cp -p mengikutinya menulis keluar.
    while [ -e "$cadang" ] || [ -L "$cadang" ]; do
        cadang="$HOOK.bak.$n"
        n=$((n + 1))
    done
    if ! cp -p "$HOOK" "$cadang"; then
        echo "GAGAL: hook lama tak bisa dicadangkan ke $cadang; hook tidak diubah." >&2
        rm -f "$sementara"
        exit 1
    fi
    rantai3784=$(basename "$cadang")
    echo "Hook pre-push lama dicadangkan dan dirantai (tetap dijalankan sebelum hook ini): $cadang"
fi
# Audit 3780: pasang via mv atomik - symlink hook
# lama digantikan dirinya sendiri, target di luar
# repo (hook bersama) tak ditimpa dan symlink
# menggantung tak menciptakan berkas luar. Direktori
# ditolak eksplisit (mv berkas ke direktori justru
# memindahkannya ke dalam).
if [ -d "$HOOK" ] && [ ! -L "$HOOK" ]; then
    echo "GAGAL: $HOOK adalah direktori; hook tidak diubah." >&2
    exit 1
fi
if [ -L "$HOOK" ]; then
    echo "Hook pre-push lama berupa symlink; symlink diganti berkas biasa (target tak diubah)."
fi
# Audit 3781: badan sementara wajib utuh sebelum
# dipasang (penanda akhir yang sama).
if ! grep -q 'penanda-akhir-hook-3781' "$sementara"; then
    echo "GAGAL: badan hook sementara terpotong; hook tidak diubah." >&2
    exit 1
fi
chmod +x "$sementara"
mv -f "$sementara" "$HOOK"
# Audit 3784: catat rantai; pemasangan ulang hook
# identik mempertahankan rantai lama, pemasangan
# segar tanpa hook asing membersihkannya.
if [ -n "$rantai3784" ]; then
    rm -f "$HOOK.rantai"
    printf '%s\n' "$rantai3784" > "$HOOK.rantai"
elif [ "$identik3784" != 1 ]; then
    rm -f "$HOOK.rantai"
fi
if PASANG_HOOK_SELF_TEST=1 "$HOOK" 2>/dev/null; then
    echo "Kait pre-push terpasang dan terbukti bisa dieksekusi: $HOOK"
else
    # Audit 3781: noexec terdeteksi wajib rc bukan
    # nol - otomasi yang memeriksa rc dulu mengira
    # hook terpasang padahal git mengabaikannya.
    echo "PERINGATAN: perintah $HOOK ditolak kernel (penyimpanan noexec?) — kait" >&2
    echo "  git diabaikan di sini walau bit +x ada. Cadangan: job Verifikasi Patch" >&2
    echo "  di kedua workflow CI tetap memeriksa tiap push; atau jalankan manual" >&2
    echo "  sebelum commit: python3 tools/verifikasi-patch.py" >&2
    exit 1
fi
