# CI: jar dibangun sekali, Docker tidak mengunduh Maven lagi

**Tanggal:** 30 November 2026
**Branch:** `ci/build-jar-once`

---

## Jadi, sebenarnya ini ngapain?

Setelah PR dashboard (#5) di-merge, job `publish` gagal:

```
wget: Failed to fetch https://repo.maven.apache.org/.../apache-maven-3.9.16-bin.tar.gz
```

Ini bukan masalah kode: job test sebelumnya lulus. Masalahnya ada di cara image dibangun:

| Langkah lama | Unduhan dari Maven Central |
|---|---|
| Job test (`setup-java` dengan cache) | Maven + dependency, **di-cache** antar run |
| Job publish → `Dockerfile` multi-stage menjalankan `./mvnw package` **di dalam Docker** | Maven + **semua** dependency **lagi**, tanpa cache (runner baru, cache mount Docker kosong) |

Maven Central kadang menolak runner GitHub (429 Too Many Requests; kemarin juga terjadi di CI gateway). Semakin banyak unduhan, semakin besar peluang ditolak. Dan begitu ditolak, image baru tidak bisa dipublikasikan.

**Dampak ke production: tidak ada.** Timer CD hanya men-deploy kalau tag `:production` berubah. Karena publish gagal, server tetap memakai versi sebelumnya yang sehat. Perbaikan sementaranya cukup "Re-run failed jobs".

## Perbaikan

1. Job `publish` memasang Java **dengan cache Maven** (sama seperti job test), lalu membangun jar **sekali**: `./mvnw package` → `target/app.jar`.
2. Image dibangun dari **`Dockerfile.ci`**, yang hanya berisi runtime JRE dan langsung menyalin jar tersebut. Docker tidak menjalankan Maven sama sekali.
3. `.dockerignore` (pola daftar-putih) sekarang mengizinkan `target/app.jar`.
4. `Dockerfile` multi-stage yang lama **tetap ada**, untuk membangun image di tempat lain tanpa langkah CI.

Isi image tetap sama: JRE 21, user non-root 10001, `MaxRAMPercentage=70`, `ExitOnOutOfMemoryError`, port 8083.

## Verifikasi
- Jar dibangun lokal, lalu image dari `Dockerfile.ci` dibangun untuk `linux/amd64` dan dijalankan terhadap Postgres lokal → **readiness UP**.
- Workflow `publish` hanya berjalan di `main`, jadi bukti akhirnya adalah run setelah PR ini di-merge: log `publish` tidak lagi berisi `wget ... apache-maven`, dan image `:production` terbit.

## Berikutnya
api-gateway dan auth-service memakai pola multi-stage yang sama, dan CI gateway sudah pernah kena 429. Perbaikan yang sama bisa diterapkan di sana.
