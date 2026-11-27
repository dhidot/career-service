# Career Service

`career-service` adalah service inti CareerTrack: menyimpan dan mengelola **lamaran kerja** milik setiap user, beserta tahapan prosesnya (MVP P5) dan nanti catatan, kalender, serta CV (P6). Arah produknya ada di dokumen *CareerTrack — Arah Produk* (`Portfolio/docs/careertrack-arah-produk.md`).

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
| GET | `/api/career/applications?archived=false&page=0&size=20` | Lamaran milik sendiri, aktivitas terbaru dulu. `size` maksimal 100. |
| GET | `/actuator/health` | Publik (liveness/readiness) |

Format respons sama dengan Auth Service: `{"code": "200", "message": "...", "data": ...}`.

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
