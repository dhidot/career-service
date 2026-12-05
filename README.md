# Career Service

`career-service` adalah service inti CareerTrack: menyimpan dan mengelola **lamaran kerja** milik setiap user, beserta tahapan prosesnya (MVP P5) dan catatan, dan nanti kalender serta CV (P6). Arah produknya ada di dokumen *CareerTrack — Arah Produk* (`Portfolio/docs/careertrack-arah-produk.md`).

## Teknologi

- Java 21, Spring Boot 4.0.7, Maven Wrapper
- Spring Security **OAuth2 Resource Server** (verifikasi JWT lewat JWKS Auth)
- Spring Data JPA, PostgreSQL 16, Flyway
- JUnit 5, Testcontainers

## Keamanan

Semua endpoint `/api/career/**` membutuhkan **access token dari Auth Service** (ADR 0001 di repo `auth-service`):

| Aturan | Detail |
|---|---|
| Tanda tangan | Hanya **RS256**, dengan kunci dari JWKS Auth (`AUTH_JWKS_URI`). Kunci di-cache dan di-refresh otomatis saat muncul `kid` baru. Token HS256 dan `alg: none` ditolak. |
| Claim | `iss = careertrack-auth`, `aud` memuat `careertrack-api`, `type = ACCESS`, `sub` harus UUID, `exp` belum lewat (toleransi 30 detik) |
| Kepemilikan data | Pemilik selalu diambil dari `sub` token, **tidak pernah** dari body atau path. Data milik user lain diperlakukan seperti tidak ada. |
| Path lain | Ditolak, kecuali `/actuator/health` |

Gateway juga memeriksa token dan daftar pencabutan (ADR 0001 tahap E). Service ini memeriksa ulang sendiri, supaya tetap aman kalau suatu saat bisa diakses tanpa lewat gateway.

## Konfigurasi

Port default **8083**.

| Variable | Wajib | Keterangan |
|---|---|---|
| `DB_URL` | Tidak | Default `jdbc:postgresql://localhost:15433/career_db` |
| `DB_USERNAME`, `DB_PASSWORD` | Ya | User database |
| `R2_ENDPOINT`, `R2_BUCKET`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | Tidak | Penyimpanan CV. Isi keempatnya, atau kosongkan semua (fitur CV mati). |
| `AUTH_JWKS_URI` | Ya di server | Default `http://localhost:8081/.well-known/jwks.json`. Di Docker: `http://auth:8081/.well-known/jwks.json` |

## Menjalankan secara lokal

1. Pastikan Postgres lokal (dari Compose Auth, port `15433`) jalan, lalu buat database sekali saja:
   ```bash
   docker exec careertrack-auth-local-postgres-1 sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "create database career_db;"'
   ```
2. Pastikan Auth Service versi RS256 jalan di `8081` (endpoint `/.well-known/jwks.json` harus tersedia).
3. Jalankan:
   ```bash
   export DB_USERNAME=<user-postgres> DB_PASSWORD=<password-postgres>
   ./mvnw spring-boot:run
   ```
4. Cek: `curl http://localhost:8083/actuator/health` harus membalas `200`.

## Endpoint

| Method | Path | Keterangan |
|---|---|---|
| GET | `/api/career/applications?archived=&status=&q=&page=&size=` | Lamaran milik sendiri, aktivitas terbaru dulu. `q` mencari di nama perusahaan/posisi (tidak peka huruf besar-kecil; `%` dan `_` dianggap karakter biasa). `size` maksimal 100. |
| GET | `/api/career/applications/board?perColumn=50` | Kanban: 7 kolom status (urut), masing-masing `total` + kartu terbaru (maks `perColumn`, 1–100). Tanpa lamaran arsip. |
| POST | `/api/career/applications` | Buat lamaran. `status` default `WISHLIST`. `templateId` opsional: langsung menyalin tahap dari template. Pemilik **selalu** dari token. |
| GET | `/api/career/applications/{id}` | Detail |
| PUT | `/api/career/applications/{id}` | Ganti semua field yang bisa diedit. Wajib `version`. |
| PATCH | `/api/career/applications/{id}/status` | Ubah status utama. Wajib `version`. Status apa pun boleh diikuti status apa pun. |
| POST | `/api/career/applications/{id}/archive` | `{"version":n,"archived":true|false}` |
| GET | `/api/career/applications/{id}/timeline` | Riwayat (terbaru dulu): `CREATED`, `UPDATED`, `STATUS_CHANGED`, `ARCHIVED`, `UNARCHIVED`, plus event tahapan |
| GET | `/api/career/applications/{id}/steps` | Tahapan custom, urut sesuai `position` |
| POST | `/api/career/applications/{id}/steps` | Tambah tahap di akhir. `state` default `PENDING`. Maksimal 30 per lamaran. |
| PUT | `/api/career/applications/{id}/steps/{stepId}` | Ganti field tahap (`name`, `state`, `scheduledAt`, `location`, `note`). Wajib `version`. |
| DELETE | `/api/career/applications/{id}/steps/{stepId}?version=n` | Hapus tahap |
| PUT | `/api/career/applications/{id}/steps/order` | `{"stepIds":[...]}` berisi **semua** tahap dalam urutan baru. Daftar yang tidak lengkap atau basi dibalas 409. |
| GET | `/api/career/applications/{id}/notes` | Catatan, terbaru dulu |
| POST | `/api/career/applications/{id}/notes` | `{"body":"..."}`. Teks biasa, maksimal 5.000 karakter. Maksimal 100 per lamaran. |
| PUT | `/api/career/applications/{id}/notes/{noteId}` | Ganti isi. Wajib `version`. |
| DELETE | `/api/career/applications/{id}/notes/{noteId}?version=n` | Hapus catatan (permanen) |
| GET | `/api/career/step-templates` | Template tahapan milik sendiri, urut nama |
| POST | `/api/career/step-templates` | `{"name":"...","stepNames":["..."]}`. 1–30 tahap, maksimal 20 template. Nama harus unik (huruf besar-kecil dianggap sama). |
| PUT | `/api/career/step-templates/{id}` | Ganti nama dan semua tahap. Wajib `version`. |
| DELETE | `/api/career/step-templates/{id}?version=n` | Hapus template. Lamaran tidak berubah. |
| POST | `/api/career/applications/{id}/steps/from-template` | `{"templateId":"..."}`. Menyalin tahap template ke akhir daftar, semua atau tidak sama sekali. |
| GET | `/api/career/dashboard` | Angka halaman Overview: pipeline per status (aktif), aktif / sedang berjalan / offer, dikirim 7 hari terakhir, response rate, agenda 14 hari ke depan (5 teratas + total), 6 aktivitas terakhir |
| GET | `/api/career/calendar?from=&until=` | Tahap berjadwal dari lamaran aktif, paling awal dulu. Waktu format ISO (UTC). `from` ikut, `until` tidak. Rentang maksimal 45 hari, isi maksimal 500 (`truncated` memberi tahu kalau terpotong). |
| GET | `/api/career/cv` | Data CV milik sendiri, atau `null` |
| PUT | `/api/career/cv/file` | Unggah CV, mengganti yang lama. Body: PDF (`application/pdf`), maksimal 2 MB. Header `X-File-Name` opsional (percent-encoded). 5 kali per hari. |
| GET | `/api/career/cv/file` | Unduh CV. 20 kali per hari. |
| DELETE | `/api/career/cv?id=` | Hapus CV. `id` harus CV yang terakhir dilihat (kalau tidak, 409). |
| GET | `/api/career/cv/draft` | Draf CV builder milik sendiri (`content`, `revision`, `updatedAt`), atau `null` |
| PUT | `/api/career/cv/draft` | Simpan draf. Body: `{"revision": n, "content": {...}}`. `revision` = 0 untuk simpan pertama, lalu nomor terakhir yang diterima. Nomor basi dibalas 409. Maksimal 64 KB, 2.000 kali per hari. |
| GET | `/actuator/health` | Publik (liveness/readiness) |

Setiap item daftar dan kartu board membawa `progress` (atau `null` kalau belum ada tahap): `kind` (`ACTIVE` = ada tahap berjalan, `NEXT` = menunggu tahap berikutnya, `STOPPED` = ada tahap gagal, `COMPLETE` = semua selesai), `stepName`, `stepIndex`, `done`, `total`. Aturannya sama dengan tracker di web. Ringkasan untuk satu halaman dimuat dengan **satu query**.

State tahap: `PENDING`, `IN_PROGRESS`, `PASSED`, `FAILED`, `SKIPPED`. Tahapan **tidak pernah** mengubah status utama lamaran, dan tidak menaikkan `version` lamaran (hanya `updatedAt`). Riwayat mencatat `STEP_ADDED`, `STEP_UPDATED`, `STEP_STATE_CHANGED`, `STEP_REMOVED`, `STEPS_REORDERED` dengan nama tahap saat kejadian.

Catatan tidak menulis ke riwayat, tidak mengubah status utama, dan tidak menaikkan `version` lamaran (hanya `updatedAt`).

Aturan umum:
- Lamaran milik user lain dibalas **404**, sama seperti yang tidak ada.
- `version` yang sudah basi (diubah dari tab atau device lain) dibalas **409**.
- Perubahan yang tidak mengubah apa pun tidak membuat event dan tidak menaikkan versi.
- Perubahan dan event-nya tersimpan dalam **satu transaksi** (catatan tidak punya event).
- Input tidak valid dibalas **400**, dengan `data` berisi field yang salah.

Format respons sama dengan Auth Service: `{"code": "200", "message": "...", "data": ...}`.

## Deploy

File untuk server production ada di [`deploy/`](deploy/): `compose.career.yaml` (tanpa port publik, hanya `127.0.0.1:18083` untuk health check), skrip CD `careertrack-deploy-career` (digest, readiness 3x, rollback otomatis, mode instalasi pertama), dan unit systemd timer. Server mengunduhnya dengan URL yang dikunci ke satu commit. career-service **harus** di belakang gateway, karena hanya gateway yang menerapkan daftar pencabutan token.

Backup database ada di [`deploy/backup/`](deploy/backup/): `careertrack-backup-db` (setiap hari 18.30 UTC lewat timer systemd: dump `auth_db`, `career_db`, dan daftar role tanpa password, dicek bisa dibaca, lalu diunggah ke bucket S3 privat) dan `careertrack-restore-check` (dijalankan manual: memulihkan backup terbaru ke database sementara, menghitung baris tiap tabel, lalu menghapusnya). Server hanya boleh menambah file ke bucket, tidak boleh menghapus. Bucket menyimpan versi lama dan menghapus backup setelah 30 hari.

## Testing

```bash
./mvnw test
```

Integration test menjalankan Postgres lewat Testcontainers (Docker harus aktif) dan **server JWKS sungguhan** di dalam proses test (`TestAuthServer`). Jalur verifikasi token yang dites sama dengan production: ambil JWKS lewat HTTP, cocokkan `kid`, verifikasi RS256.

## CI/CD

`.github/workflows/career-image.yml`:
- **Pull request ke `main`:** test.
- **Push ke `main`** atau **Run workflow** di `main`: test, lalu publish image `linux/amd64` ke `ghcr.io/dhidot/career-service` dengan tag `sha-<commit>` dan `production`.

Belum di-deploy ke EC2. Deploy menunggu: gateway tahap E, pembuatan `career_db` di server, dan keputusan ukuran server (lihat dev-log).
