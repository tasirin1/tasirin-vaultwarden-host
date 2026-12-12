

#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <sys/random.h>
#include <sys/syscall.h>
#include <sys/mman.h>
#include <sys/wait.h>

extern ssize_t getrandom(void *buf, size_t buflen, unsigned int flags);

#ifndef SYS_getrandom
#if defined(__x86_64__)
#define SYS_getrandom 318
#elif defined(__aarch64__)
#define SYS_getrandom 278
#elif defined(__arm__)
#define SYS_getrandom 384
#elif defined(__i386__)
#define SYS_getrandom 355
#else
#error "SYS_getrandom tak dikenal di arch ini"
#endif
#endif

static unsigned long cek(const char *nama, unsigned char *b) {
    unsigned long x = 0;
    for (int i = 0; i < 32; i++) {
        x += b[i];
    }
    printf("%s checksum=%lu\n", nama, x);
    return x;
}

static int semua_byte_sama(unsigned char *b) {
    for (int i = 1; i < 32; i++) {
        if (b[i] != b[0]) {
            return 0;
        }
    }
    return 1;
}

int main(void) {
    unsigned char b[32];
    unsigned char c[32];
    errno = 0;
    ssize_t tolak = getrandom(b, sizeof b, 0xFFFFu);
    if (tolak != -1 || errno != EINVAL) {
        printf("GAGAL flags tak dikenal harus EINVAL (ret=%zd errno=%d)\n",
               tolak, errno);
        return 1;
    }
    errno = 0;
    long tolak2 = syscall(SYS_getrandom, c, sizeof c, 0xFFFFu);
    if (tolak2 != -1 || errno != EINVAL) {
        printf("GAGAL syscall flags tak dikenal harus EINVAL (ret=%ld errno=%d)\n",
               tolak2, errno);
        return 1;
    }
    /* Audit 1730: buffer NULL dengan panjang > 0 mengikuti
     * kontrak kernel: EFAULT (kedua pintu masuk). */
    errno = 0;
    ssize_t nullb = getrandom(NULL, 16, 0);
    if (nullb != -1 || errno != EFAULT) {
        printf("GAGAL buffer NULL harus EFAULT (ret=%zd errno=%d)\n",
               nullb, errno);
        return 1;
    }
    errno = 0;
    long nullb2 = syscall(SYS_getrandom, NULL, 16, 0);
    if (nullb2 != -1 || errno != EFAULT) {
        printf("GAGAL syscall buffer NULL harus EFAULT (ret=%ld errno=%d)\n",
               nullb2, errno);
        return 1;
    }
    /* Panjang 0 dengan buffer NULL tetap sah: 0. */
    errno = 0;
    ssize_t nolnull = getrandom(NULL, 0, 0);
    if (nolnull != 0) {
        printf("GAGAL buffer NULL panjang 0 harus 0 (ret=%zd errno=%d)\n",
               nolnull, errno);
        return 1;
    }
    /* Audit 1747: gabungan flags tak dikenal + buffer NULL -
     * flags diperiksa lebih dulu, jadi vonisnya EINVAL di
     * kedua pintu (identik kernel). */
    errno = 0;
    ssize_t gab = getrandom(NULL, 16, 0xFFFFu);
    if (gab != -1 || errno != EINVAL) {
        printf("GAGAL flags+NULL harus EINVAL (ret=%zd errno=%d)\n",
               gab, errno);
        return 1;
    }
    errno = 0;
    long gab2 = syscall(SYS_getrandom, NULL, 16, 0xFFFFu);
    if (gab2 != -1 || errno != EINVAL) {
        printf("GAGAL syscall flags+NULL harus EINVAL (ret=%ld errno=%d)\n",
               gab2, errno);
        return 1;
    }
    /* Audit 1747: panjang 0 + NULL lewat pintu syscall juga 0. */
    errno = 0;
    long nolnull2 = syscall(SYS_getrandom, NULL, 0, 0);
    if (nolnull2 != 0) {
        printf("GAGAL syscall buffer NULL panjang 0 harus 0 (ret=%ld errno=%d)\n",
               nolnull2, errno);
        return 1;
    }
    /* Audit 1746/1747: buffer yang berakhir di halaman
     * terlarang - hasil parsial sejumlah byte halaman sah,
     * bukan kegagalan total (kedua pintu). Audit 1755:
     * prasyarat yang gagal menggagalkan uji dengan lantang,
     * bukan melewatkan kasus ini senyap. */
    long hlm = sysconf(_SC_PAGESIZE);
    if (hlm <= 0) {
        printf("GAGAL prasyarat ukuran halaman tak terbaca\n");
        return 1;
    }
    char *peta = mmap(NULL, (size_t) hlm * 2, PROT_READ | PROT_WRITE,
                      MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (peta == MAP_FAILED) {
        printf("GAGAL prasyarat mmap untuk kasus parsial\n");
        return 1;
    }
    if (mprotect(peta + hlm, (size_t) hlm, PROT_NONE) != 0) {
        printf("GAGAL prasyarat mprotect untuk kasus parsial\n");
        return 1;
    }
    errno = 0;
    ssize_t pars = getrandom(peta, (size_t) hlm * 2, 0);
    if (pars != (ssize_t) hlm) {
        printf("GAGAL hasil parsial harus %ld (ret=%zd errno=%d)\n",
               hlm, pars, errno);
        return 1;
    }
    errno = 0;
    long pars2 = syscall(SYS_getrandom, peta, (size_t) hlm * 2, 0);
    if (pars2 != hlm) {
        printf("GAGAL syscall hasil parsial harus %ld (ret=%ld errno=%d)\n",
               hlm, pars2, errno);
        return 1;
    }
    munmap(peta, (size_t) hlm * 2);
    unsigned char r[32];
    ssize_t nr = getrandom(r, sizeof r, 0x0002u);
    if (nr != 32) {
        printf("GAGAL getrandom GRND_RANDOM n=%zd\n", nr);
        return 1;
    }
    unsigned char nb[32];
    ssize_t nnb = getrandom(nb, sizeof nb, 0x0001u);
    if (nnb != 32) {
        printf("GAGAL getrandom GRND_NONBLOCK n=%zd errno=%d\n", nnb, errno);
        return 1;
    }
    errno = 0;
    ssize_t nrn = getrandom(nb, sizeof nb, 0x0002u | 0x0001u);
    if (nrn != 32 && !(nrn == -1 && errno == EAGAIN)) {
        printf("GAGAL getrandom GRND_RANDOM|GRND_NONBLOCK n=%zd errno=%d\n",
               nrn, errno);
        return 1;
    }
    ssize_t nin = getrandom(nb, sizeof nb, 0x0004u);
    if (nin != 32) {
        printf("GAGAL getrandom GRND_INSECURE n=%zd errno=%d\n", nin, errno);
        return 1;
    }
    errno = 0;
    ssize_t nri = getrandom(nb, sizeof nb, 0x0002u | 0x0004u);
    if (nri != -1 || errno != EINVAL) {
        printf("GAGAL getrandom RANDOM|INSECURE harus EINVAL (ret=%zd errno=%d)\n",
               nri, errno);
        return 1;
    }
    errno = 0;
    long nris = syscall(SYS_getrandom, nb, sizeof nb, 0x0002u | 0x0004u);
    if (nris != -1 || errno != EINVAL) {
        printf("GAGAL syscall RANDOM|INSECURE harus EINVAL (ret=%ld errno=%d)\n",
               nris, errno);
        return 1;
    }
    ssize_t n = getrandom(b, sizeof b, 0);
    if (n != 32) {
        printf("GAGAL getrandom n=%zd\n", n);
        return 1;
    }
    long m = syscall(SYS_getrandom, c, sizeof c, 0);
    if (m != 32) {
        printf("GAGAL syscall(SYS_getrandom) m=%ld\n", m);
        return 1;
    }
    unsigned long x = cek("getrandom", b);
    unsigned long y = cek("syscall", c);
    printf("OK n=%zd m=%ld\n", n, m);

    if (x == 0 || y == 0) {
        printf("GAGAL: entropi nol\n");
        return 1;
    }
    if (memcmp(b, c, sizeof b) == 0) {
        printf("GAGAL: dua jalur acak identik\n");
        return 1;
    }
    if (semua_byte_sama(b) || semua_byte_sama(c)) {
        printf("GAGAL: buffer semua-byte-sama\n");
        return 1;
    }

    /* Audit 3726: anak hasil fork wajib bisa getrandom
     * (handler atfork memasang ulang mutex shim). */
    {
        pid_t anak = fork();
        if (anak == 0) {
            unsigned char ab[32];
            ssize_t an = getrandom(ab, sizeof ab, 0x0002u);
            _exit(an == 32 ? 0 : 2);
        }
        int status_anak = 0;
        if (anak < 0 || waitpid(anak, &status_anak, 0) != anak
                || !WIFEXITED(status_anak)
                || WEXITSTATUS(status_anak) != 0) {
            printf("GAGAL getrandom di anak fork (status=%d)\n",
                   status_anak);
            return 1;
        }
    }
    long pid = syscall(SYS_getpid, 0, 0, 0, 0, 0, 0);
    if (pid <= 0 || pid != (long) getpid()) {
        printf("GAGAL pass-through SYS_getpid (%ld vs %ld)\n",
               pid, (long) getpid());
        return 1;
    }
    errno = 0;
    long tutup = syscall(SYS_close, -1, 0, 0, 0, 0, 0);
    if (tutup != -1 || errno != EBADF) {
        printf("GAGAL pass-through SYS_close (ret=%ld errno=%d)\n", tutup, errno);
        return 1;
    }
    static const char pesan[] = "pass-through\n";
    long tulis = syscall(SYS_write, 1, pesan, sizeof pesan - 1, 0, 0, 0);
    if (tulis != (long) (sizeof pesan - 1)) {
        printf("GAGAL pass-through SYS_write (ret=%ld)\n", tulis);
        return 1;
    }
    /* Audit 2188: clamp INT_MAX (Audit 1746) wajib
     * teruji: permintaan INT_MAX + 4096 atas mmap
     * sebesar itu harus menghasilkan tepat INT_MAX
     * (kernel asli juga membatasi ke INT_MAX). */
    {
        size_t panjang = (size_t) 2147483647 + 4096;
        unsigned char *besar = mmap(NULL, panjang,
            PROT_READ | PROT_WRITE,
            MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (besar == MAP_FAILED) {
            printf("GAGAL prasyarat mmap untuk kasus clamp\n");
            return 1;
        }
        errno = 0;
        ssize_t hasil = getrandom(besar, panjang, 0);
        if (hasil != (ssize_t) 2147483647) {
            printf("GAGAL clamp INT_MAX (ret=%zd errno=%d)\n",
                   hasil, errno);
            return 1;
        }
        munmap(besar, panjang);
    }
    return 0;
}
