#!/usr/bin/env python3
"""Pembangkit daftar Audit -> commit (Audit 2836).

Memetakan tiap nomor `Audit NNNN` yang hidup di pohon
(app/, tools/, scripts/, .github/) ke commit tertua
yang menambahkannya, dari SATU lintasan
`git log -p --pickaxe-regex -S 'Audit [0-9]+'`
(riwayat dibaca terbaru -> tertua; entri terakhir
yang menimpa satu nomor adalah penambah tertuanya).
Jalankan ulang berkas ini untuk menyegarkan
tools/daftar-audit.txt; berkas hasil di-commit apa
adanya. Nomor yang tak ditemukan di riwayat (kerja
belum ter-commit / hitungan pickaxe netral) dicatat
terpisah di akhir daftar, bukan ditebak.
"""

import os
import re
import subprocess
import sys

AKAR = os.path.dirname(os.path.dirname(
    os.path.abspath(__file__)))
POLA = re.compile(r"Audit\s+(\d{3,})")
LINGKUP = ["app", "tools", "scripts", ".github"]


def nomor_hari_ini():
    hasil = {}
    for dasar in LINGKUP:
        for akar, dirs, berkas in os.walk(
                os.path.join(AKAR, dasar)):
            # Audit 3779: lingkup disamakan dengan
            # jalan_repo gerbang (build/.gradle/.git/
            # __pycache__ dipangkas) - nomor sisa build
            # lokal dulu masuk daftar sebagai ekstra.
            dirs[:] = [d for d in dirs if d not in (
                "build", ".gradle", ".git",
                "__pycache__")]
            for nama in berkas:
                path = os.path.join(akar, nama)
                # Audit 3779: hanya berkas reguler -
                # FIFO/device di lingkup dulu membuat
                # open().read() blokir selamanya.
                if not os.path.isfile(path):
                    continue
                rel = os.path.relpath(path, AKAR)
                if rel == os.path.join(
                        "tools", "daftar-audit.txt"):
                    continue
                try:
                    with open(path, "rb") as fb:
                        if b"\0" in fb.read(8192):
                            continue
                    with open(path, encoding="utf-8",
                              errors="replace") as f:
                        isi = f.read()
                except OSError:
                    continue
                for m in POLA.finditer(isi):
                    hasil.setdefault(m.group(1), set()).add(rel)
    return hasil


def peta_commit():
    peta = {}
    # Audit 3776: daftar itu sendiri dikecualikan
    # dari peta (commit regenerasi menulis "Audit
    # NNNN" spasi-tunggal sehingga nomor netral-
    # pickaxe/spasi-ganda/tab akhirnya diatribusikan
    # ke commit regenerasi, bukan penambahnya), dan
    # pola pickaxe disamakan dengan POLA (\s+).
    proc = subprocess.Popen(
        ["git", "-C", AKAR, "log", "-p", "--pickaxe-regex",
         "-S", "Audit[[:space:]]+[0-9]+",
         "--format=KOMIT%x09%H%x09%s", "--"] + LINGKUP
        + [":(exclude)tools/daftar-audit.txt"],
        stdout=subprocess.PIPE, text=True,
        encoding="utf-8", errors="replace")
    sha = ""
    subjek = ""
    for baris in proc.stdout:
        if baris.startswith("KOMIT\t"):
            _t, sha, subjek = baris.rstrip("\n").split(
                "\t", 2)
            continue
        if baris.startswith("+") and not baris.startswith(
                "+++"):
            for m in POLA.finditer(baris):
                peta[m.group(1)] = (sha, subjek)
    # Audit 3778: kegagalan git log tak boleh
    # menghasilkan daftar menyusut ber-rc 0.
    if proc.wait() != 0:
        return None
    return peta


def main():
    # Audit 3778: gagal tertutup - direktori lingkup
    # hilang, git/HEAD tak terbaca, atau peta commit
    # gagal = rc 1 dan daftar lama tak disentuh
    # (dulu rc 0 dengan daftar menyusut/header sha
    # kosong di salinan non-git).
    hilang = [d for d in LINGKUP
              if not os.path.isdir(os.path.join(AKAR, d))]
    if hilang:
        print("GAGAL: direktori lingkup hilang: %s"
              % ", ".join(hilang), file=sys.stderr)
        return 1
    dangkal = subprocess.run(
        ["git", "-C", AKAR, "rev-parse",
         "--is-shallow-repository"],
        capture_output=True, text=True)
    if dangkal.stdout.strip() == "true":
        print("GAGAL: klon dangkal - atribusi tak lengkap, "
              "daftar tidak ditulis", file=sys.stderr)
        return 1
    hasil_kepala = subprocess.run(
        ["git", "-C", AKAR, "rev-parse", "HEAD"],
        capture_output=True, text=True)
    kepala = hasil_kepala.stdout.strip()
    if hasil_kepala.returncode != 0 or not kepala:
        print("GAGAL: HEAD tak terbaca (bukan repo git "
              "sehat?) - daftar tidak ditulis",
              file=sys.stderr)
        return 1
    hari_ini = nomor_hari_ini()
    peta = peta_commit()
    if peta is None:
        print("GAGAL: git log pickaxe gagal - daftar "
              "tidak ditulis", file=sys.stderr)
        return 1
    keluar = []
    keluar.append("# Daftar Audit -> commit (Audit 2836)")
    keluar.append("# Dibangkitkan tools/daftar-audit.py "
                  "pada %s - jalankan ulang skrip itu "
                  "untuk menyegarkan." % kepala[:12])
    keluar.append("# Catatan: nomor bisa bermakna ganda - "
                  "rangkaian internal lama dan nomor issue "
                  "GitHub tumpang tindih; yang dicatat di "
                  "sini selalu penambah TERTUA di riwayat.")
    keluar.append("# Format: nomor | commit penambah "
                  "tertua | rujukan issue di subjek | "
                  "subjek | jumlah berkas memuat nomor "
                  "itu hari ini.")
    tak_terlacak = []
    for nomor in sorted(hari_ini, key=int):
        berkas = len(hari_ini[nomor])
        if nomor in peta:
            sha, subjek = peta[nomor]
            rujuk = re.search(r"#(\d+)", subjek)
            keluar.append(
                "Audit %s | %s | %s | %s | %d"
                % (nomor, sha[:12],
                   ("#" + rujuk.group(1)) if rujuk else "-",
                   subjek, berkas))
        else:
            tak_terlacak.append(nomor)
    keluar.append("")
    keluar.append("# Tak terlacak di riwayat (kerja "
                  "belum ter-commit / netral pickaxe): "
                  + (", ".join("Audit " + n
                               for n in tak_terlacak)
                     if tak_terlacak else "-"))
    tujuan = os.path.join(AKAR, "tools", "daftar-audit.txt")
    # Audit 3778: tulis atomik lewat berkas sementara
    # + rename - crash di tengah tak meninggalkan
    # daftar terpotong.
    sementara = tujuan + ".baru-%d" % os.getpid()
    try:
        with open(sementara, "w", encoding="utf-8") as f:
            f.write("\n".join(keluar) + "\n")
        os.replace(sementara, tujuan)
    except OSError:
        try:
            os.unlink(sementara)
        except OSError:
            pass
        raise
    print("tertulis %s: %d nomor, %d tak terlacak"
          % (tujuan, len(hari_ini), len(tak_terlacak)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
