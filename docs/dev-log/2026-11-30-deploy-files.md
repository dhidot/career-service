# File deploy career-service ke EC2

**Tanggal:** 30 November 2026
**Branch:** `chore/deploy-files`
**Status:** Siap dipasang di server (langkah ada di runbook privat, bagian 6D).

---

## Jadi, sebenarnya ini ngapain?

Supaya career-service bisa jalan di server production **dengan cara yang sama** seperti gateway dan Auth:
- berjalan sebagai container,
- otomatis ter-update setiap ada merge ke `main`,
- kalau versi baru rusak, server otomatis kembali ke versi sebelumnya.

Ada empat file yang disimpan di repo (bukan diketik manual di server):

| File | Dipasang di server sebagai | Isi |
|---|---|---|
| `deploy/compose.career.yaml` | `/home/ubuntu/careertrack/compose.career.yaml` | Definisi container |
| `deploy/careertrack-deploy-career` | `/usr/local/sbin/careertrack-deploy-career` | Skrip CD |
| `deploy/systemd/careertrack-career-deploy.service` | `/etc/systemd/system/` | Unit yang menjalankan skrip |
| `deploy/systemd/careertrack-career-deploy.timer` | `/etc/systemd/system/` | Jadwal cek setiap 2 menit |

Kenapa disimpan di repo:
1. **Ter-review lewat PR**, ada riwayat perubahannya.
2. Terminal Session Manager sering memotong teks panjang yang ditempel. Dengan file di repo, server cukup mengunduhnya lewat `curl`.
3. URL unduhan **dikunci ke satu commit**, bukan `main`, jadi yang terpasang persis versi yang sudah di-review.

---

## Isi `compose.career.yaml`, dan alasannya

| Pengaturan | Alasan |
|---|---|
| Image publik dari GHCR, lalu diganti ke **digest** oleh skrip | Versi pasti, bukan tag yang bisa berubah |
| **Tanpa port publik**, hanya `127.0.0.1:18083` | Untuk health check skrip deploy. User masuk lewat Caddy → gateway, karena **hanya gateway yang mengecek daftar pencabutan** (logout langsung berlaku). |
| Jaringan `database` + `backend` | Bisa menjangkau Postgres (jaringan internal) dan dijangkau gateway |
| User DB `career_app` | Bukan superuser, hanya pemilik `career_db`. Tidak bisa membuka `auth_db`. |
| `CAREER_DB_PASSWORD` wajib (`:?`) | Compose menolak jalan kalau password belum diset |
| `-Xmx192m`, SerialGC, `mem_limit: 512m` | Server tinggal ±790 MiB RAM tersedia |
| `no-new-privileges`, `cap_drop: ALL` | Sama dengan Auth: container tidak bisa menaikkan hak aksesnya |

### Pengukuran memori (30 Nov)
| Cara ukur | Hasil |
|---|---|
| Image production di laptop ARM (emulasi amd64) | 413 MiB. **Menyesatkan**, karena sebagian besar adalah overhead emulasi (Rosetta menerjemahkan kode JIT). |
| Jar yang sama secara native, opsi JVM sama | **293 MB RSS**. Heap baru terpakai 67 dari 192 MB. |
| Perkiraan terburuk (heap penuh) | ±420 MB |

Karena itu `mem_limit` dinaikkan dari rencana awal 448m menjadi **512m**. Itu plafon, bukan memori yang dipesan.

---

## Skrip CD: salinan skrip gateway + mode instalasi pertama

Logika skrip gateway sudah terbukti jalan, jadi disalin dengan perubahan minimal:
- Lock file yang **sama** (`/var/lib/careertrack-deploy/deploy.lock`), sehingga deploy career dan gateway tidak pernah berjalan bersamaan.
- Image wajib digest dari repo career-service.
- Readiness harus UP **3 kali berturut-turut** dalam 180 detik.
- Kalau gagal → rollback otomatis ke digest sebelumnya, dan digest yang gagal dicatat supaya tidak dicoba lagi.
- Transaksi yang terputus (misalnya server reboot di tengah deploy) dipulihkan di run berikutnya.

**Tambahan:** skrip gateway mengasumsikan container sudah ada. Career belum pernah jalan, jadi ditambahkan **mode instalasi pertama**: kalau container belum ada, skrip langsung memasang digest terbaru. Kalau gagal, container dibiarkan supaya log-nya bisa dibaca, dan digest-nya dicatat sebagai gagal.

### Diuji dengan `docker`/`curl` palsu
| Skenario | Hasil |
|---|---|
| Instalasi pertama | SUCCESS, compose berisi digest |
| Dijalankan lagi tanpa image baru | NO CHANGE |
| Update ke digest yang tidak sehat | FAILED → ROLLBACK OK, digest dicatat gagal, tidak ada transaksi tertinggal |
| Digest gagal yang sama muncul lagi | SKIP |
| Digest perbaikan | SUCCESS |

`docker compose config` juga divalidasi dengan file stub: penggabungan dengan `compose.yaml` dan `compose.auth.yaml` valid, dan tanpa `CAREER_DB_PASSWORD` compose langsung menolak.

---

## Tambahan: menunggu kunci, bukan langsung berhenti

Saat deploy pertama di server, run manual dua kali berhenti dengan `SKIP: deployment lain sedang berjalan`. Journal menunjukkan timer gateway mulai **pada detik yang sama** dan memegang kunci bersama sekitar 2 detik untuk cek `NO CHANGE`. Karena semua timer berulang setiap ±2 menit, timer yang langsung menyerah bisa terus berpapasan dengan timer lain.

Skrip career sekarang **menunggu** kunci dilepas (cek setiap 2 detik, maksimal 10 menit) sebelum menyerah. Dites: pemegang kunci menahan 5 detik, skrip menunggu sekitar 6 detik lalu lanjut normal. Skrip gateway tidak diubah.
