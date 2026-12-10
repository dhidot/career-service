# Penjaga server: email kalau ada yang rusak

**Tanggal:** 9 Desember 2026
**Branch:** `ops/monitoring`

Sebelumnya, kalau server bermasalah, tidak ada yang memberi tahu. Masalah baru ketahuan saat ada yang mencoba memakai aplikasi. Contohnya insiden 4 Desember: deploy career gagal, dan baru ketahuan dari error 503.

Sekarang ada skrip `careertrack-watchdog` yang berjalan setiap 5 menit dan mengirim email kalau ada masalah.

## Yang dicek

- **Container:** keenam container (auth, caddy, career, gateway, notification, postgres) harus jalan dan tidak "unhealthy".
- **Health:** auth, gateway, dan career harus menjawab 200.
- **Dari internet:** `/api/auth/me` harus menjawab 401. Jawaban ini membuktikan Caddy, HTTPS, gateway, dan auth semuanya hidup.
- **Sertifikat HTTPS:** harus masih berlaku lebih dari 14 hari. Kalau kurang, berarti Caddy gagal memperbaruinya.
- **Disk:** maksimal 85% terpakai.
- **RAM:** minimal 150 MiB tersedia, dan tidak ada proses yang dimatikan karena RAM habis.
- **Backup:** backup terakhir harus berhasil, dan umurnya tidak lebih dari 26 jam.
- **Deploy:** tidak ada deploy yang di-rollback (file `*-failed-digest`).

## Kapan email dikirim

- Masalah harus terlihat di **dua pengecekan berturut-turut** (sekitar 10 menit). Saat deploy, container memang restart sebentar, dan itu tidak dianggap masalah.
- Satu email saat masalah mulai, email pengingat setiap 6 jam selama masalahnya masih ada, dan satu email "Server normal lagi" saat semua pengecekan lolos.

## Teknis

- Setiap masalah punya **kunci tetap**, misalnya `memory` atau `container-career`. Pengecekan dibandingkan berdasarkan kunci, bukan teks pesan. Teks pesan bisa berubah (contoh: "RAM tinggal 120 MiB", lalu "118 MiB"), tapi masalahnya tetap dianggap sama.
- Email dikirim dengan `curl` ke SMTP SES, memakai kredensial yang sama dengan notification-service. Password ditulis ke file sementara (izin 600) yang langsung dihapus. Password tidak pernah muncul di daftar proses (`ps`).
- Alamat email penerima hanya disimpan di server (`/etc/careertrack-alert.env`), tidak di repo.
- Setelah server restart, systemd lupa kapan backup terakhir berjalan. Karena itu, pengecekan backup baru mengeluh kalau server sudah hidup lebih dari 26 jam tanpa backup.
- Kalau email gagal terkirim, masalahnya tidak ditandai "sudah dilaporkan". Pengecekan berikutnya akan mencoba mengirim lagi.

## Batasan

Kalau servernya mati total, skrip ini ikut mati dan tidak bisa mengirim email. Untuk kasus itu dipakai pengecekan dari luar (UptimeRobot, gratis), yang dipasang terpisah.

## Verifikasi

`test/run-tests.sh` (23 tes) dijalankan di container Ubuntu 24.04, dengan tiruan docker, curl, systemctl, dan journalctl:

- kondisi normal tidak mengirim email;
- satu kali gagal tidak mengirim email; dua kali berturut-turut mengirim alert;
- tidak ada email ulang sebelum 6 jam, ada pengingat setelah 6 jam;
- masalah baru mengirim email baru;
- email "normal lagi" terkirim, lalu tidak ada email lagi;
- angka RAM yang berubah tetap dianggap masalah yang sama;
- backup gagal, backup kedaluwarsa, deploy gagal, dan RAM habis (OOM) semuanya terdeteksi;
- `--test` mengirim email tes;
- password tidak pernah ada di command line, dan file kredensial berizin 600;
- pengaturan email yang kosong dicatat di log.
