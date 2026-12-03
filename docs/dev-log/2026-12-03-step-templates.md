# Template tahapan (backend)

**Tanggal:** 3 Desember 2026
**Branch:** `feat/step-templates`
**Status:** 88 test lulus. Belum di-deploy. Halaman website menyusul di PR terpisah.

## Apa yang dibuat

User bisa menyimpan urutan tahap, misalnya "Psikotes, HR, User", lalu memakainya lagi.

| Method | Path | Fungsi |
|---|---|---|
| GET, POST | `/api/career/step-templates` | Lihat atau buat template |
| PUT, DELETE | `/api/career/step-templates/{id}` | Ubah atau hapus template |
| POST | `/api/career/applications/{id}/steps/from-template` | Pakai di lamaran yang sudah ada |
| POST | `/api/career/applications` dengan `templateId` | Pakai saat membuat lamaran |

Migrasi `V6` menambah tabel `step_templates` dan `step_template_items`.

## Keputusan

- **Tahap disalin.** Mengubah atau menghapus template tidak mengubah lamaran.
- **Semua atau tidak sama sekali.** Kalau hasilnya lebih dari 30 tahap, tidak ada tahap yang ditambahkan.
- **Template yang tidak ada:** lamaran baru tidak jadi dibuat.
- **Batas:** 20 template per user, 1 sampai 30 tahap per template.
- **Nama unik per user.** "Bank" dan "bank" dianggap sama.
- **Hanya nama tahap yang disimpan.** Jadwal, tempat, dan catatan berbeda di tiap lamaran.
- **Kunci per user saat menulis.** Batas dan nama unik tetap berlaku untuk permintaan bersamaan.

## Bug yang ditemukan test

Template baru tersimpan sebagai versi 1, tetapi respons menyebut versi 0. Perubahan pertama jadi ditolak (409).

Penyebabnya `save()`. ID template sudah diisi dan versinya bertipe `long`, jadi Spring memakai `merge`. Untuk data dengan daftar di dalamnya, `merge` menaikkan versi. Perbaikannya memakai `persist`.

## Deploy

Deploy backend ini sebelum website. Migrasi hanya menambah tabel, jadi image lama tetap bisa berjalan. Gateway tidak berubah.
