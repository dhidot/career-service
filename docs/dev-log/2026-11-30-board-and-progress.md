# Board Kanban + ringkasan tahapan di daftar (P5)

**Tanggal:** 30 November 2026
**Branch:** `feat/board-and-progress`

---

## Jadi, sebenarnya ini ngapain?

Dua hal untuk tampilan Kanban di web:

1. **`GET /api/career/applications/board`**: satu request mengembalikan papan lengkap.
   - Ada **7 kolom**, satu per status, dengan urutan tetap: Wishlist → Applied → In process → Offer → Accepted → Rejected → Withdrawn.
   - Setiap kolom berisi **jumlah total** dan **kartu terbaru** (default 50, maksimal 100).
   - Lamaran yang diarsip tidak ikut.
2. **Ringkasan tahapan di setiap kartu** (juga di endpoint daftar), supaya kartu bisa menampilkan "HR interview · 1/3" tanpa membuka detail:
   ```json
   "progress": { "kind": "ACTIVE", "stepName": "HR interview", "stepIndex": 1, "done": 1, "total": 3 }
   ```
   | `kind` | Arti | Warna di web |
   |---|---|---|
   | `ACTIVE` | Ada tahap yang sedang berjalan | biru |
   | `NEXT` | Belum ada yang berjalan; ini tahap berikutnya | biru |
   | `STOPPED` | Ada tahap gagal; berhenti di sini | merah |
   | `COMPLETE` | Semua tahap lolos/dilewati | hijau |
   | `null` | Belum ada tahap | (tidak ditampilkan) |

Memindahkan kartu antar kolom **tidak butuh endpoint baru**: itu sama dengan `PATCH /status` dengan `version` dari kartu.

---

## Keputusan teknis dan alasannya

### 1. Tidak ada N+1 query
Cara yang naif adalah memuat tahapan per kartu: 50 kartu berarti 50 query tambahan, dan board makin lambat seiring makin banyak lamaran. Yang dipakai sekarang:

| Query | Jumlah |
|---|---|
| Hitung total per status (`GROUP BY status`) | 1 |
| Kartu terbaru per status yang tidak kosong | ≤ 7 |
| **Semua** tahapan untuk semua kartu (`WHERE application_id IN (...)`) | 1 |

Totalnya maksimal sekitar 9 query, **berapa pun jumlah kartunya**. Endpoint daftar juga memakai cara yang sama (1 query tahapan untuk 1 halaman).

Ini **dibuktikan dengan test**: statistik Hibernate menghitung jumlah statement SQL. Board dengan 3 kartu dan board dengan 15 kartu harus memakai jumlah query yang sama. Saat kode diubah ke pola N+1, test itu gagal (7 vs 19 query).

### 2. Aturan ringkasan sama persis dengan tracker web
`StepProgress.of()` di Java mengikuti aturan yang sama dengan `stepProgress()` di frontend: tahap gagal pertama menghentikan tracking, lalu tahap berjalan paling awal, lalu tahap belum dimulai pertama, lalu selesai. `StepProgressTest` memakai kasus yang sama dengan test frontend, supaya kedua sisi tidak berbeda pendapat.

Kenapa tidak cukup di frontend saja? Untuk halaman daftar dan board, frontend tidak punya data tahapan. Mengirim semua tahapan setiap kartu hanya untuk satu kalimat ringkasan itu boros.

### 3. Jumlah kartu per kolom dibatasi, total tetap dilaporkan
Kalau user punya 300 lamaran berstatus Applied, board tidak memuat semuanya. Kolom menampilkan 50 kartu terbaru dan "50 dari 300", sementara daftar lengkapnya tetap ada di tampilan List.

---

## Verifikasi

### Test: **60/60** (sebelumnya 47, +13)
- `StepProgressTest` (6): aturan ringkasan, kasus yang sama dengan frontend.
- `BoardIntegrationTest` (7):
  - Urutan 7 kolom; lamaran arsip dan milik user lain tidak ikut.
  - Kartu membawa ringkasan ACTIVE/STOPPED/null dengan nama dan hitungan yang benar.
  - Endpoint daftar juga membawa ringkasan.
  - `perColumn` membatasi kartu, `total` tetap jumlah sebenarnya; 0 dan 101 → 400.
  - Memindahkan kartu = `PATCH /status` dengan versi dari kartu.
  - **Jumlah query tidak bertambah seiring jumlah kartu.**
  - Tanpa token → 401.

### Cek balik
| Mutasi | Test yang gagal |
|---|---|
| Tahapan dimuat per kartu (N+1) | `queryCountDoesNotGrowWithTheNumberOfCards` (7 vs 19 query) |

## Berikutnya
Halaman Kanban di frontend: drag kartu antar kolom untuk ganti status.
