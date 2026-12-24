# PRD: Limone Kode Editor

Dokumen kebutuhan produk. Cara membangunnya ada di `DESIGN.md`, status pengerjaan di `POINT.md`.

## 1. Ringkasan
Editor kode Android bergaya VS Code untuk pengembangan web di HP, dengan Node.js dan npm native di terminal bawaan.

- Nama: Limone Kode Editor
- Paket: `id.limone` (tertanam di bootstrap, jangan diubah)
- Basis editor: sora-editor (LGPL 2.1)
- Perangkat: ARM64, Android 8.0 ke atas (minSdk 26), targetSdk 28
- Distribusi: APK dari GitHub Releases, bukan Play Store
- Bahasa antarmuka: Indonesia; istilah editor (Explorer, Rename, dsb.) tetap Inggris seperti di foto acuan

## 2. Bahasa yang didukung
HTML, CSS, JavaScript, JSX, TypeScript, TSX (React), Tailwind CSS, JSON, Markdown.

## 3. Kebutuhan fungsional

### F1. Kerangka aplikasi
- Top bar: hamburger di kiri, lalu tab file (titik menandai belum disimpan).
- Hamburger membuka drawer berisi activity bar vertikal dan panel.
- Activity bar bagian atas: **Files, Search, Git** saja. Bagian bawah: **Settings**.
- Status bar editor: jumlah error dan warning.
- Baris tombol bantu di atas keyboard: Tab, Esc, panah, `< > { } ( ) / = " '`, undo, redo, simpan.

### F2. Explorer
Acuan: `docs/referensi/explorer.png`.
- Header "Explorer" dengan New, Refresh, urutkan, opsi tampilan, menu lainnya.
- Pemilih Workspace, kotak "Cari file atau folder... (Ctrl+P)".
- Tree bertingkat dengan expand/collapse; nama file tampil penuh (geser horizontal bila perlu).
- Titik penanda pada item yang berubah.
- Menu tekan lama: Buka, Buka di Tab Baru, Buka dengan, New File, New Folder, Rename, Copy, Cut, Paste, Delete, Pin ke Favorit, Reveal in Storage, Properties.
- Opsi tampilan: List, Grid, Compact, Tree (bawaan); Show File Icons, Show Hidden Files, Compact Folders, Show File Size, Show Modified Date.
- Urut dan filter: nama, tipe, ukuran, terakhir diubah.
- Breadcrumb, Favorit, bagian lipat Outline dan Recent Files.
- Delete selalu minta konfirmasi.

### F3. Editor
Banyak tab, highlight, auto indent, pasangan kurung, lipat blok, cari dan ganti, undo/redo, zoom cubit, word wrap, simpan otomatis (bisa dimatikan).

Tema sintaks bawaan Dark+, font bawaan JetBrains Mono. Warna sintaks harus sama dengan VS Code.

### F4. IntelliSense (LSP), meniru VS Code
Completion, dokumentasi item, signature help, hover, diagnostik, auto import, snippet, Emmet, go to definition, rename, format, quick fix. Rinciannya di `DESIGN.md` bagian 6.

### F4a. Hemat RAM dan bahasa tambahan
- Language server menyala saat editor kode pertama kali dipakai, lalu tetap hidup selama workspace terbuka.
- Settings > Language Server: aktif/nonaktif, mulai ulang, dan tambah server sendiri berbasis Node/npm (nama, paket, perintah, argumen, ekstensi file).
- Contoh bahasa tambahan: PHP lewat `intelephense` (`intelephense --stdio`).

### F7a. Tema dan font
Preview sebelum diterapkan, impor tema warna VS Code, dan impor font. Halaman Settings harus sesuai `docs/referensi/pengaturan.png`.

### F3a. Tombol pintasan
Baris tombol di atas keyboard bisa diatur di Settings: tambah, hapus, urutkan, jumlah baris, sembunyikan, kembalikan bawaan.

### F5. Terminal
Native dari bootstrap `id.limone`: bash, node, npm, git. Banyak sesi, baris tombol tambahan.

### F6. Search dan Git
- Search: cari teks di seluruh workspace, regex, peka huruf, ganti.
- Git: daftar perubahan, diff, stage, commit, pull, push, ganti branch.

### F7. Settings
Tema ikon file (impor), tema warna, ukuran dan jenis font, tab size, word wrap, simpan otomatis, format saat simpan, pasang/perbarui language server.

## 4. Di luar cakupan versi pertama
Panel Extensions dan marketplace, debugger, Python LSP, HP non-ARM64.

## 5. Kriteria selesai
1. `node -v` dan `npm -v` jalan di terminal aplikasi.
2. Proyek Vite + React + TS + Tailwind bisa dibuat, dipasang, dan dijalankan.
3. Di file `.tsx`: completion TypeScript dan class Tailwind muncul, auto import menambah baris `import`.
4. Explorer sesuai foto acuan dan menu tekan lamanya berfungsi.
5. Tema ikon hasil impor tampil di tree dan tab.

## 6. Risiko
- Bootstrap belum terbukti berhasil dikompilasi.
- `/sdcard` tidak mendukung symlink dan eksekusi, sehingga `npm install` di sana bermasalah. Proyek npm sebaiknya di folder home aplikasi.
- Beberapa language server berbarengan memakan RAM; server dibiarkan hidup, jadi hanya jalankan yang bahasanya dipakai.
- Binary native dari paket npm (Tailwind, Rollup, esbuild) perlu diuji di Android.
- "Persis VS Code" berarti perilaku dan tata letaknya ditiru; di layar sempit ada penyesuaian.
