# Dashboard dari data asli (P5)

**Tanggal:** 30 November 2026
**Branch:** `feat/dashboard`

---

## Jadi, sebenarnya ini ngapain?

Halaman Overview di web selama ini menampilkan **data contoh** ("Demo data"). Endpoint baru `GET /api/career/dashboard` memberi angka sungguhan dari lamaran user, dalam satu request:

| Bagian | Isi | Definisi |
|---|---|---|
| **Pipeline** | Jumlah per status (7, urut) | Lamaran **aktif** saja (arsip tidak ikut) |
| **Active** | Total lamaran aktif | |
| **In progress** | Applied + In process | Aktif |
| **Offers** | Offer | Aktif |
| **Applied in 7 days** | Lamaran yang dikirim 7 hari terakhir (hari ini termasuk) | Status bukan Wishlist. Tanggal = `appliedAt` kalau diisi, kalau tidak hari lamaran dibuat (UTC). |
| **Response rate** | Berapa persen lamaran yang dikirim mendapat respons | Lihat di bawah |
| **Upcoming** | Tahap terjadwal 14 hari ke depan: 5 terdekat + total | Hanya tahap yang belum selesai (Not started / In progress) dari lamaran aktif |
| **Recent activity** | 6 kejadian terakhir di semua lamaran | Dari riwayat, lengkap dengan nama perusahaan |

### Response rate: definisinya harus jelas
- **Dikirim** = status Applied, In process, Offer, Accepted, atau Rejected, **termasuk yang diarsip** (lamaran lama tetap dihitung).
- **Direspons** = dikirim, dikurangi yang masih Applied. Rejected dihitung sebagai respons, karena perusahaan memang menjawab.
- **Tidak dihitung:** Wishlist (belum pernah dikirim) dan Withdrawn (kamu sendiri yang mengakhiri).
- Kalau belum ada yang dikirim, `rate` bernilai `null`, dan web menampilkan "—", bukan "0%" yang menyesatkan.

---

## Keputusan teknis

### 1. Jumlah query tetap
Halaman ini memakai **6 query**, berapa pun jumlah lamarannya:

| Query | Untuk |
|---|---|
| Hitung lamaran aktif per status (`GROUP BY`) | pipeline + angka utama |
| Hitung semua lamaran per status | response rate |
| Hitung lamaran dikirim sejak 7 hari lalu | applied in 7 days |
| Tahap terjadwal (join tahap + lamaran, `LIMIT 5`) | agenda |
| Jumlah tahap terjadwal | "+2 more" |
| Kejadian terakhir (join riwayat + lamaran, `LIMIT 6`) | aktivitas |

Ada test yang membuktikannya: statistik Hibernate menunjukkan jumlah statement yang sama untuk 2 dan 12 lamaran.

### 2. Index baru (V4)
Query agenda dan aktivitas mencari di **semua** lamaran milik user, bukan per lamaran. Karena itu ditambah dua index:
- `application_steps (owner_user_id, scheduled_at)`, partial `WHERE scheduled_at IS NOT NULL`, karena tahap tanpa jadwal tidak pernah dicari di sini,
- `application_events (owner_user_id, occurred_at DESC)`.

Migrasi ini hanya **menambah** index, jadi image lama tetap bisa start (rollback aman, sesuai aturan dari PR tahapan).

### 3. Proyeksi langsung ke DTO
Query agenda dan aktivitas memakai `select new ...DashboardResponse$UpcomingStep(...)`. Hibernate langsung mengisi record respons dari hasil join, tanpa memuat entity lengkap.

### 4. Kepemilikan
Setiap query memfilter `owner_user_id` di **kedua** sisi join (tahap/riwayat **dan** lamaran).

### Batasan yang disadari
"7 hari terakhir" dihitung dalam UTC. Untuk user di WIB, batas harinya bergeser 7 jam. Ini bisa diperbaiki nanti dengan mengirim zona waktu dari browser.

---

## Verifikasi

### Test: **70/70** (sebelumnya 60, +10)
- User baru: semua nol, `rate` null, agenda dan aktivitas kosong.
- Pipeline + angka utama hanya dari lamaran aktif; arsip dan lamaran user lain tidak ikut.
- Response rate: 4 dikirim (termasuk 1 arsip), 2 direspons → 0.5; Wishlist dan Withdrawn tidak dihitung.
- Applied 7 hari: tanggal applied 3 dan 6 hari lalu terhitung, 10 hari lalu tidak; tanpa tanggal memakai hari dibuat; Wishlist tidak dihitung.
- Agenda: urut waktu; tahap lewat, lebih dari 14 hari, sudah lulus, tanpa jadwal, milik lamaran arsip, dan milik user lain **tidak** muncul.
- Agenda maksimal 5, total tetap dilaporkan (7).
- Aktivitas: terbaru dulu, lintas lamaran, nama perusahaan ikut, milik user lain tidak muncul; maksimal 6.
- Jumlah query sama untuk 2 dan 12 lamaran.
- Tanpa token → 401.

### Cek balik
| Mutasi | Test yang gagal |
|---|---|
| Response rate hanya dari lamaran aktif | `responseRateCountsSentApplicationsIncludingArchived` |
| Agenda ikut menampilkan lamaran arsip | `upcomingShowsTheNextScheduledOpenStepsOfActiveApplications` |
