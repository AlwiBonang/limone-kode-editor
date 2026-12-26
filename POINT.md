# POINT: catatan kerja

## Aturan untuk agen AI (wajib)
1. Baca file ini, `PRD.md`, dan `DESIGN.md` sebelum mengerjakan apa pun.
2. Setelah tiap pengerjaan: perbarui daftar tahap, "Langkah berikutnya", dan tambah entri di Log.
3. Centang hanya yang sudah terbukti (build lolos atau sudah dicoba di HP). Selain itu tulis "belum diuji".
4. Jangan hapus entri log lama.
5. Setiap perubahan dan setiap rencana selalu dicatat di `POINT.md`, termasuk rencana yang belum dikerjakan.
6. Setelah tugas selesai, kirim ZIP seluruh file proyek ke pengguna.

## Info proyek
- Repo: https://github.com/AlwiBonang/limone-kode-editor (branch `main`)
- Paket: `id.limone`
- Pengguna bekerja dari Termux; build di GitHub Actions; hasil build ke Releases
- Balas pengguna dalam bahasa Indonesia
- Sumber editor: https://github.com/Rosemoe/sora-editor

## Status tahap
- [x] T0 Bootstrap Node native (terbukti di HP)
- [x] T1 Proyek aplikasi dari sora-editor + workflow APK ke Releases (APK terpasang dan jalan di HP)
- [ ] T2 Top bar, drawer, activity bar, codicon, Explorer
- [x] T3 Editor: tab, simpan, grammar semua bahasa
- [x] T4 Terminal + pemasangan bootstrap
- [ ] T5 LSP + popup completion ala VS Code
- [ ] T6 Impor tema ikon
- [ ] T7 Search dan Git
- [ ] T8 Settings dan perapian

## Langkah berikutnya
0. (2026-12-26) Build APK, lalu uji: Settings, Tema warna, Font, impor tema/ikon/font, tombol pintasan, tambah server. Perbaiki bila build gagal.
1. T5a (sudah ditulis, belum di-build, belum diuji): build APK, buka file `.ts`/`.tsx`, setujui pemasangan server, uji completion (ketik `console.`) dan garis error (`const a: number = "x"`), pindah dan tutup tab, ganti workspace.
1b. T5b (sudah ditulis, belum di-build, belum diuji): `Completion.kt` (cache saran) dan `CompletionPopup.kt` (popup ala VS Code). Uji di HP: ketik `console.` lalu `lo` (huruf berikutnya harus instan), `const x = Ma` (saran setelah `=`), pilih saran auto import (mis. `useSta` di file React: baris import harus ditambahkan), panel dokumentasi, popup saat keyboard terbuka. T5c (rencana): HTML/CSS/JSON, Tailwind, Emmet. T5d (rencana): semantic highlighting, hover, signature help, rename, format, Outline, Settings server.
2a. `pkg`/`apt install` memakai repo resmi Termux (paket dibuat untuk com.termux), jangan dipakai di Limone; perlu repo sendiri atau paket tambahan dimasukkan ke bootstrap (belum diputuskan).
2. Uji tab yang belum dilaporkan: kursor dan undo tetap saat pindah tab, tutup tab (Simpan/Buang/Batal), rename/delete file yang terbuka.

## Belum pasti
- Posisi activity bar: pengguna menyebut "sebelah kanan", foto acuan menunjukkan di kiri. Dipakai kiri sampai pengguna memutuskan lain.

## Log
### 2026-12-24
- Membuat workflow bootstrap (termux-packages `f15be4af`, aarch64, nodejs-lts, npm, git; hasil ke Release `bootstrap`). Belum terbukti berhasil.
- Keputusan pengguna: server LSP tidak dimatikan saat menganggur.
- Menambah kebutuhan: server LSP baru menyala saat dipakai, dan server tambahan berbasis npm (contoh intelephense).
- Pengguna menyetujui rancangan halaman Settings; ditambah preview dan impor tema/font, dengan gambar acuan di `docs/referensi/`.
- Pengguna menyetujui rancangan layar editor (`docs/referensi/editor.png`); ikon file mengikuti tema di Settings; tombol pintasan bisa diatur.
- Keputusan pengguna: tema bawaan Dark+, font bawaan JetBrains Mono, warna sintaks harus sama dengan VS Code (semantic highlighting wajib).
- Menambah aturan geser Explorer (vertikal dan mendatar, tanpa menutup drawer).
- Pengguna mengonfirmasi perilaku geser Explorer lewat video contoh.
- Pengguna menyetujui rancangan Explorer (`docs/referensi/explorer-limone.png`).
- Menambah `.github/workflows/lanjut.yml`: menjalankan ulang bootstrap otomatis bila kena batas waktu (kode 137), maksimal 5 kegagalan. Belum diuji.
- Run bootstrap pertama gagal: checksum `libcairo` tidak cocok, lalu "Simpan kemajuan" panic sehingga hasil tidak tersimpan. Penyebab cairo ikut: subpaket git-gitk/git-gui (tk). Subpaket itu dan git-svn dibuang, dan penyimpanan diganti memakai `docker cp`. Belum diuji.\n- Kompilasi bootstrap berhasil di GitHub (sekitar 2 jam 55 menit), tetapi zip gagal dipindah keluar container (Permission denied) dan tidak tersimpan. Workflow diperbaiki: zip diambil dengan `docker cp`, unggah dilakukan sebelum penyimpanan cache. Belum diuji.
- T1: menulis proyek `app/` (editor sora 0.24.7 dari Maven, pemasang bootstrap, tombol Uji Node) dan `apk.yml` (Release `apk`). Belum di-build.
- Membuat `PRD.md`, `DESIGN.md`, `POINT.md`; menambahkan codicon.ttf dan foto acuan.
- `codicon.ttf` tidak ada di ZIP tahap 1 padahal dimuat MainActivity (akan crash saat dibuka). Ditambahkan memakai file kiriman pengguna (663 glyph); glyph menu U+EB94 sudah diperiksa. Belum di-build.
- Uji di HP (tangkapan layar pengguna): bootstrap terpasang, node v24.24.0, npm 12.2.3, git 2.98.0, android arm64, kode keluar 0. Skrip second-stage menampilkan `line 290: [: =: unary operator expected` tetapi tetap melapor berhasil; belum diselidiki.
- Aturan baru dari pengguna: setiap perubahan dan rencana selalu dicatat di `POINT.md`.
- Aturan baru dari pengguna: setelah tugas selesai, kirim ZIP seluruh file. ZIP `limone-tahap1_1.zip` belum memuat `codicon.ttf` dan catatan hasil uji; keduanya digabungkan ke ZIP kiriman.
- T2 bagian inti (belum di-build, belum diuji): drawer, activity bar, `Explorer.kt` (tree di folder home aplikasi, geser dua arah, New File/Folder, Rename, Delete dengan konfirmasi), buka file UTF-8 maks 1 MB, simpan otomatis saat ganti file atau keluar (sementara, sampai T3).
- T2 lanjutan (`Explorer.kt`; belum di-build, belum diuji): urutkan (nama/tipe/ukuran/terakhir diubah), tampil/sembunyikan file tersembunyi, tutup semua folder, cari nama file/folder (lewati `node_modules` dan `.git`, maks 200), Copy/Cut/Paste tanpa menimpa. Diperiksa tipe dengan kotlinc 2.2.20 + android.jar API 23 + stub sora-editor (API baru disesuaikan di salinan sementara); ini bukan pengganti build.
- Pengguna melaporkan hasil T2 lanjutan (urutkan, cari, Copy/Cut/Paste): "udah berhasil semua".
- Akses penyimpanan HP dan pemilih Workspace (home aplikasi atau folder di penyimpanan, diingat). Belum di-build, belum diuji.
- Masukan pengguna: tidak mau memilih ulang folder tiap pindah dari home. Ditambahkan daftar 8 folder penyimpanan terakhir di pemilih Workspace. Belum di-build, belum diuji.
- Pengguna melaporkan uji di HP berhasil: akses penyimpanan HP dan pemilih Workspace beserta daftar folder terakhir.
- Pengguna memutuskan tab dan simpan dikerjakan sebelum sisa T2.
- T3 sebagian (`MainActivity.kt`; belum di-build, belum diuji): banyak tab, penanda belum disimpan, tombol simpan, konfirmasi saat menutup tab. Simpan otomatis saat ganti file dihapus; saat keluar aplikasi masih menyimpan semua.
- Tangkapan layar pengguna: versi tab sudah jalan di HP (dua tab terbuka). Butir uji lain belum dilaporkan.
- Pengguna menanyakan undo. Ditambahkan baris tombol di atas keyboard: Undo, Redo, Tab, panah, simbol (belum di-build, belum diuji). Esc dan pengaturan tombol belum ada.
- Pengguna melaporkan baris tombol (undo dan lainnya) jalan di HP: "Sip jalan".
- T2 navigasi (belum di-build, belum diuji): Recent Files (maks 6), breadcrumb (ketuk untuk menampilkan file di Explorer), titik penanda belum disimpan di Explorer.
- Pengguna melaporkan uji T2 navigasi (Recent Files, breadcrumb, titik belum disimpan di Explorer) berhasil.
- Menambah buka cepat (tombol kaca pembesar di top bar dan Ctrl+P) serta Favorit (tekan lama file/folder). Belum di-build, belum diperiksa tipe (tidak ada kotlinc), belum diuji.
- Pengguna melaporkan buka cepat dan Favorit berhasil di HP.
- Menambah ikon per jenis file, tampil/sembunyi ukuran dan tanggal, Compact Folders. Belum di-build, belum diuji.
- Pengguna melaporkan ikon per jenis file, ukuran/tanggal, dan Compact Folders sudah diuji dan aman.
- Menambah mode tampilan Explorer lewat menu opsi: Tree (bawaan), Compact (pohon dengan baris rapat), List (satu folder per layar), Grid (kotak 3 kolom); pilihan diingat. Diperiksa tipe (kotlinc 2.2.20 + android.jar API 23, penyesuaian API hanya di salinan sementara). Belum di-build, belum diuji.
- Pengguna melaporkan mode tampilan Tree/Compact/List/Grid sudah di-build dan aman.
- Menambah menu tekan lama Buka, Buka di Tab Baru (sama dengan Buka karena tiap file sudah jadi tab), Buka dengan (`FileShare.kt`, hanya baca), Properties (ada Salin path), Reveal in Storage (hanya penyimpanan HP; bila gagal path disalin), serta geser activity bar untuk menutup drawer. Cek tipe `Explorer.kt`, `FileShare.kt`, dan potongan geser lolos; `MainActivity.kt` utuh tidak diperiksa. Belum di-build, belum diuji.
- Pengguna melaporkan Limone tidak muncul di daftar "Buka dengan". Ditambahkan intent-filter VIEW/EDIT, `Incoming.kt`, dan `singleTask`: file asli dipakai bila path-nya bisa ditulis, selain itu disalin ke home/Diterima. `Incoming.kt` lolos cek tipe; `MainActivity.kt` tidak bisa diperiksa penuh (tidak ada sora-editor). Belum di-build, belum diuji.
- Pengguna melaporkan Limone muncul di "Buka dengan" dan sudah berhasil jalan.
- T3 warna sintaks: `Syntax.kt`, grammar dan tema Dark+ dari VS Code 1.151.1 di `assets/textmate` (HTML, CSS, JS, JSX, TS, TSX, JSON, JSONC, Markdown), dependensi language-textmate dan oniguruma-native 0.24.7; latar #0B0C0F. Semantic highlighting menyusul di T5. `Syntax.kt` lolos cek tipe terhadap sumber sora-editor. Pemuatan grammar belum diuji saat jalan; belum di-build.
- Pengguna melaporkan T3 warna sintaks sudah dites dan aman. T3 dicentang; uji tutup tab dan rename/delete file terbuka belum dilaporkan khusus.
- T4 bagian 1 (belum di-build, belum diuji): `Terminal.kt` satu sesi bash, baris tombol, tombol terminal menggantikan "Uji Node". terminal-emulator + terminal-view Termux v0.118.3 (Apache 2.0) disalin ke `app/` (bukan modul `terminal/` seperti di DESIGN), dibangun dengan ndkBuild, hanya arm64-v8a. Sesi tidak dijaga foreground service, bisa dimatikan Android saat di latar belakang. Kode Kotlin/Java diperiksa tipe; build native dan resource belum diuji.
- Uji di HP (tangkapan layar): terminal T4 jalan, tetapi muncul `Permission denied` untuk `/data/data/com.termux` dari `etc/profile.d/init-termux-properties.sh`. Bootstrap diperiksa: biner memakai id.limone, skrip termux-tools masih com.termux. `Bootstrap.kt` kini mengganti path itu di skrip sebelum sesi dibuat.
- Pengguna melaporkan terminal setelah perbaikan path sudah aman.
- T4 banyak sesi (`Terminal.kt`; belum di-build, belum diperiksa tipe, belum diuji): tab `bash 1`, `bash 2`, dst. di header, tombol sesi baru, tutup sesi (konfirmasi bila masih berjalan), mulai ulang sesi aktif.
- Uji di HP (tangkapan layar): versi banyak sesi terpasang (tab `bash 1` dan tombolnya tampil); butir uji sesi belum dilaporkan. `apt install clang` gagal karena paket repo Termux menunjuk com.termux (lihat 2a); kebutuhan clang belum diputuskan.
- Menambah ganti nama sesi terminal (tekan lama tab). Belum di-build, belum diperiksa tipe, belum diuji.
- Pengguna melaporkan versi ganti nama sesi terminal sudah diuji dan aman. T4 dicentang. Berikutnya T5, dipecah jadi T5a sampai T5d. Uji tab (butir 2) belum dilaporkan.
- T5a ditulis: `Lsp.kt`, editor-lsp 0.24.7 + lsp4j 1.0.0, server dipasang dengan `npm install -g typescript@5 typescript-language-server`. Satu proses server per workspace, ditahan hidup oleh dokumen penjaga. API dicocokkan dengan membaca sumber sora-editor 0.24.7; TIDAK diperiksa tipe (tidak ada kotlinc/Android SDK) dan belum di-build.

### 2026-12-25
- T5a dilaporkan pengguna sudah memunculkan autocomplete, tetapi agak telat. Dugaan sebab (dari membaca kode, belum diukur): sora meminta ulang seluruh daftar ke server di tiap huruf.
- T5b ditulis. `CompletionCache` mengganti `CompletionEvent` bawaan: satu permintaan per kata, huruf berikutnya disaring di HP; diminta ulang untuk kata baru, setelah karakter pemicu, atau bila daftar `isIncomplete`. Tanpa huruf, saran hanya muncul setelah `. " ' ` / @ < #`.
- Perbaikan dari sumber sora 0.24.7: awalan kata dihitung memakai karakter pemicu server, sehingga setelah `=` dan sejenisnya saran bisa tersaring habis. Sekarang panjang awalan dihitung per item dari range textEdit atau kata.
- `CompletionPopup`: ikon codicon symbol-*, sorotan #6CB6FF, sumber di kanan, panel dokumentasi (`completionItem/resolve`), auto import diterapkan dari hasil resolve.
- Dependensi baru: kotlinx-coroutines-android 1.11.0. API dicocokkan dengan membaca sumber sora-editor; TIDAK diperiksa tipe dan belum di-build.
- Belum dikerjakan dari DESIGN.md: preselect, commitCharacters, Ctrl+Space, panel dokumentasi di samping pada layar lebar, kotak warna Tailwind.
- T5b berhasil di-build dan popup muncul di HP (tangkapan layar pengguna). Keluhan: popup terlalu besar, panel bawah kosong besar, baris ketiga terpotong.
- Diperbaiki: lebar maks. 300dp mengikuti kursor, baris 28dp, teks lebih kecil, tinggi panel mengikuti isi (disembunyikan bila hanya mengulang label atau tidak muat), daftar selalu kelipatan baris. Belum di-build, belum diuji.
- Keluhan: setelah memilih saran lalu menghapus huruf satu per satu, popup tidak muncul lagi. Sebab (dari sumber sora): saat menghapus, saran hanya diperbarui bila popup sedang terbuka. `CompletionPopup` sekarang membuka lagi 100 ms setelah satu huruf dihapus. Belum di-build, belum diuji. Apakah ukuran popup baru sudah pas: belum dilaporkan.
- Keluhan: popup info (hover) TypeScript terlalu besar dan menutupi kode saat mengetik. `LspPopups.kt`: popup info dan bantuan parameter maks. 260x96dp, teks 11,5sp; popup info hanya muncul setelah ketuk atau tekan lama. Belum di-build, belum diperiksa tipe, belum diuji.
- Permintaan pengguna (gambar acuan): tampilan autocomplete diubah. `CompletionPopup.kt`: selebar area teks, baris 22dp, maks. 6 baris, huruf cocok biru tebal, detail dan tombol info hanya di baris terpilih, panel dokumentasi muncul lewat tombol info. Belum di-build, belum diperiksa tipe, belum diuji.
- Permintaan pengguna (gambar acuan): petunjuk parameter dibuat seperti acuan. `LspPopups.kt` `HintSignatureLayout`: teks abu-abu tanpa kotak di atas baris kursor, parameter aktif tebal putih, tanpa dokumentasi. Belum di-build, belum diperiksa tipe, belum diuji.
- Permintaan pengguna (video acuan): popup autocomplete ikut bergerak saat kode digeser, pindah ke atas baris kursor bila ruang bawah sempit, tertutup bila baris kursor keluar layar, maks. 8 baris; editor tidak lagi digulir otomatis untuk memberi ruang. `CompletionPopup.kt`. Belum di-build, belum diperiksa tipe, belum diuji.
- Uji di HP (tangkapan layar): petunjuk parameter masih popup besar bawaan sora. Sebab (dari sumber sora 0.24.7): `attachEditor` dipanggil lagi setelah server tersambung dan membuat jendela baru, sehingga layout buatan sendiri hilang. Diperbaiki di `Lsp.kt` (`decorate`), teks petunjuk 12,5sp, popup saran di atas baris memberi ruang untuk petunjuk. Belum di-build, belum diuji.
- Permintaan pengguna (gambar acuan): petunjuk parameter dan popup saran tidak boleh tumpang tindih. Bila saran di bawah baris, petunjuk tepat di atas baris; bila saran di atas baris, saran menempel di baris dan petunjuk di atasnya. Belum di-build, belum diuji.
- T5c sebagian: HTML, CSS, SCSS, LESS, JSON (vscode-langservers-extracted 4.10.0) dan Emmet (2.8.1, hanya HTML dan file gaya) di `Lsp.kt`; server dinyalakan per jenis file saat pertama dibuka. `Completion.kt`: `:` menjadi pemicu di CSS. Kelima kombinasi server dan bahasa diuji di komputer dengan Node; bagian Android belum di-build, belum diperiksa tipe, belum diuji. Tailwind dan Emmet untuk JSX/TSX belum dikerjakan.
- Uji di HP (tangkapan layar): T5c memunculkan saran Emmet `div`, tetapi popup tetap tampil di atas Explorer. Diperbaiki: popup ditutup dan fokus/keyboard dilepas saat drawer atau terminal dibuka. Belum di-build, belum diuji.
- Emmet untuk JSX/TSX ditambahkan. `Completion.kt`: cache saran disimpan per server (Emmet diminta ulang tiap huruf, TypeScript tidak) dan resolve dikirim ke server asal item. Emmet JSX/TSX diuji dengan Node; bagian Android belum di-build, belum diuji. Tailwind belum: server 0.16.0 jalan di komputer dengan proyek v4, tetapi satu permintaan mengembalikan 23.632 item (perlu disaring) dan belum diuji di Android.
- Keluhan: di `.tsx` saran sintaks TSX belum muncul. Diuji di komputer (typescript-language-server, meniru cwd aplikasi): tanpa `@types/react`, atribut JSX tidak disarankan; tag seperti `<div` baru muncul bila ada `@types/react` 19 dan `tsconfig.json` berisi `"jsx": "react-jsx"`. Kode aplikasi belum diubah. Menunggu uji pengguna. Rencana (belum disetujui): Limone menawarkan menyiapkan keduanya saat membuka `.tsx`.
- Pengguna melaporkan saran TSX sudah jalan ("sip jalan") setelah penyiapan tipe React dan `tsconfig.json`.
- Usulan urutan berikutnya (belum disetujui): (1) Limone menawarkan penyiapan TSX otomatis, (2) Tailwind (sisa T5c), (3) T5d: semantic highlighting, hover, signature help, rename, format, Outline, Settings server.
- Disetujui pengguna ("Gas") dan ditulis: penyiapan TSX otomatis (`TsxSetup.kt`, `Lsp.kt` `offerTsx`). Saat `.tsx` dibuka tanpa `@types/react` atau `tsconfig.json`, Limone bertanya lalu menyiapkan; tsconfig yang ada tidak ditimpa. `TsxSetup.kt` diuji di komputer (kotlinc 2.2.20 + npm). `Lsp.kt` TIDAK diperiksa tipe; belum di-build, belum diuji di HP.
- Pengguna melaporkan penyiapan TSX otomatis sudah diuji: "Aman". Berikutnya Tailwind (sisa T5c).
- Tailwind ditulis (sisa T5c): `@tailwindcss/language-server@0.16.0` lewat `assets/tailwind-proxy.js` (saring di Node, maks. 150 saran, diagnostik Tailwind dibuang), `ClassContext.kt`, `Completion.kt`, `Lsp.kt`. Hanya aktif bila `node_modules/tailwindcss` ada. Perantara diuji di komputer dengan platform disamarkan `android` (Tailwind 4.3.0): jawaban dari 5,3 MB menjadi 1–48 KB. `ClassContext.kt` diuji dengan kotlinc. `Lsp.kt` dan `Completion.kt` TIDAK diperiksa tipe; belum di-build, belum diuji di HP.
- Keluhan: saran Tailwind aman tetapi lama munculnya. Diperbaiki: daftar kelas disimpan untuk semua `className` dan disiapkan saat file dibuka (`tailwind-proxy.js`); di daftar kelas hanya server Tailwind yang ditanya (`Completion.kt`). Perantara diuji di komputer (8–36 ms setelah daftar siap). `Completion.kt` belum diperiksa tipe; belum di-build, belum diuji di HP.
- Build "Percepat saran Tailwind" lolos di GitHub Actions (dicek lewat API). Pengguna melaporkan ada error saat dicoba (rinciannya belum diketahui).
- Permintaan pengguna: log error saat aplikasi crash, bisa disalin. Ditulis `CrashLog.kt` (handler crash Java/Kotlin, layar di proses `:crash`, tombol Salin; crash native dan ANR dibaca saat dibuka lagi di Android 11+) dan manifest. Diperiksa tipe (kotlinc 2.2.20 + android.jar 33, stub MainActivity). Belum di-build, belum diuji.
- Keluhan: saran Tailwind terus muncul walau tidak mengetik (boleh muncul saat `className` baru dibuat). Spasi tidak lagi memunculkan daftar (`ClassContext.kt`). Belum di-build, belum diuji.
- Pengguna minta lanjut tahap berikutnya. T5d mulai: tombol Format dokumen (ikon wand) di bar atas (`MainActivity.kt`), memakai formatter LSP. Belum diperiksa tipe, belum di-build, belum diuji.
- Pengguna minta lanjut ("Gas"). T5d: Rename symbol ditulis (`Rename.kt`, `Lsp.kt` `rename`, `MainActivity.kt` `renameSymbol`; tombol ikon edit di sebelah Redo). Semua tab disimpan sebelum rename; bila lebih dari satu file minta konfirmasi. Belum diperiksa tipe (tidak ada kotlinc/Android SDK), belum di-build, belum diuji. Error dari uji Tailwind belum diketahui rinciannya. Sisa T5d: semantic highlighting, hover/signature (cek ulang), Outline, Settings server.
- Pengguna menanyakan beda tampilan dengan `docs/referensi`, lalu minta dirapikan. Ditulis: lencana jenis file (`FileBadge.kt`), garis ungu tab aktif, breadcrumb, status bar (terminal, undo, redo, rename pindah ke sini), tombol pintasan 2 baris + Esc, garis blok dimatikan, kartu Workspace dan kolom cari membulat. Belum diperiksa tipe, belum di-build, belum diuji. Belum sama dengan acuan: tombol header Explorer, tombol cari/format/simpan di bar atas, Outline, nama simbol dan ikon folder di breadcrumb, Settings.
- Log crash dari HP (Limone 0.1.36, Android 12): NPE `TextView.checkForRelayout` di `HintSignatureLayout.renderSignatures`. Diperbaiki di `LspPopups.kt` dengan memberi LayoutParams ke TextView petunjuk. Belum di-build, belum diuji.
- Pengguna: "Sip lanjut" (hasil uji per fitur belum dirinci). T5d: Outline ditulis (`Outline.kt`, `Lsp.kt` `symbols`, `MainActivity.kt`), di atas Recent Files. Belum diperiksa tipe, belum di-build, belum diuji. Sisa T5d: semantic highlighting, hover (cek ulang), Settings server.
- 2026-12-25: pengguna melaporkan semua perubahan hari ini (Rename, perapian tampilan, perbaikan crash petunjuk parameter, Outline) sudah diuji dan berjalan normal. Berikutnya: semantic highlighting; perlu sumber sora-editor 0.24.7.
- Pengguna mengirim sumber sora-editor 0.24.7. Semantic highlighting ditulis (`SemanticColors.kt`, `Lsp.kt`): span TextMate dipecah dan diberi warna Dark+ lewat `SpanColorResolver` (StylePatch belum digambar sora 0.24.7; `semanticTokensFull` di RequestManager belum diteruskan, jadi server dipanggil langsung). API dicocokkan dengan sumber; belum diperiksa tipe, belum di-build, belum diuji. `semanticTokenColors` dari tema impor belum ada.
- Uji warna semantik gagal: setelah beberapa saat semua teks putih. Penyebab dari sumber sora: span TextMate jenis `NoExtSpanImpl` melempar exception pada `setSpanExt`, sehingga kunci baris `LockedSpans` tidak dilepas. Diperbaiki di `SemanticColors.kt`. Belum di-build, belum diuji.
- Pengguna: "Gas lanjut" (hasil uji warna semantik t5d-8 belum dilaporkan). T5d: Settings > Language Server ditulis (`ServerSettings.kt`): aktif/nonaktif, warna semantik aktif/nonaktif, mulai ulang. Belum ada: tambah server sendiri. Belum diperiksa tipe, belum di-build, belum diuji. Sisa T5d: hover (cek ulang), tambah server sendiri.
- Pengguna menanyakan kenapa Settings tidak sesuai `pengaturan.png`, lalu minta dikerjakan. Tahap 1: `SettingsPage.kt` (menggantikan `ServerSettings.kt`, harus terhapus juga di repo): halaman penuh, ukuran font, tab size, word wrap, simpan otomatis, format saat simpan, LSP, warna semantik, status/pasang server, Tentang. Belum: font, tombol pintasan, tema warna, tema ikon, Terminal, tambah server. Belum diperiksa tipe, belum di-build, belum diuji.
- Pengguna meminta semua tampilan sama persis dengan `docs/referensi`. Ronde ini (editor dan Explorer): tombol bar atas dihapus (Simpan, Format, Rename, Undo, Redo jadi menu saat tab aktif diketuk), status bar, breadcrumb, gutter, font tombol pintasan, header Explorer, baris Outline/Recent. Belum: popup autocomplete, menu konteks, opsi tampilan, breadcrumb folder, preview tema/font, sisa baris Settings, ukuran dan jarak belum diukur. Belum diperiksa tipe, belum di-build, belum diuji.
- Build t5d-11 gagal di `:app:compileReleaseKotlin` (`Explorer.kt`: `typeface` dipakai pada `LinearLayout`). Diperbaiki, tinggi baris juga dibetulkan. Belum di-build ulang.
- Pengguna: "Selanjutnya" (hasil build t5d-12 belum dilaporkan). Kartu Terminal di Settings ditulis (ukuran font, tombol tambahan). Belum di-build, belum diuji.
- Pengguna: t5d-13 "Sudah" (lolos build dan terpasang). Ditulis: Settings > Font (JetBrains Mono, monospace sistem, impor .ttf/.otf) dan Tombol pintasan (teks, jumlah baris, sembunyikan, bawaan). Belum di-build, belum diuji. Berikutnya: menu tekan-lama Explorer.
- Pengguna: t5d-14 "Sudah". Menu tekan-lama Explorer dibuat seperti acuan (ikon codicon, garis kelompok, Pin ke Favorit). Belum di-build, belum diuji; bentuk ikon perlu dicek di HP.
- Build gagal di `MainActivity.kt`: urutan argumen `SettingsPage` salah. Diperbaiki dengan argumen bernama. Belum di-build ulang.
- Build t5d-16 jalan (tangkapan layar pengguna). Dialog masih abu-abu bawaan. Ditulis: tema dialog gelap (`styles.xml`, `dialog_bg.xml`) dan panel Opsi Tampilan Explorer sesuai acuan. Belum di-build, belum diuji.
- Pengguna menegur: panel Opsi Tampilan tidak sama dengan referensi. Ditulis ulang sesuai `explorer.png` (dua kelompok, nama dan urutan sama, Show File Icons, ukuran dan tanggal terpisah). Urutkan/aksi pindah ke tombol titik tiga. Belum di-build, belum diuji.

### 2026-12-26
- Permintaan pengguna: tampilan dan fungsi Settings, pemilihan font, pemilihan tema, dan lainnya dibuat persis seperti `docs/referensi`. Ditulis:
  - Settings (`SettingsPage.kt`, `Ui.kt`) dengan ukuran diukur dari `pengaturan.png`; halaman Tema warna dan Font dengan preview, Terapkan/Batal, impor (`preview-tema-font.png`); tema bawaan Darcula, Solarized Dark, Quiet Light (`assets/themes`, ditulis tangan, bukan salinan file VS Code).
  - Tema ikon file: impor `.vsix`/`.zip`, SVG (AndroidSVG 1.4), PNG, font/WOFF (`IconThemes.kt`, `Appearance.kt`).
  - Tombol pintasan: tambah, hapus, seret, 1/2 baris, teks/tombol/perintah (`Shortcuts.kt`).
  - Language server: status Aktif/Siap/Belum terpasang, menu titik tiga, Intelephense, tambah server sendiri (`Servers.kt`, `Lsp.kt`). Warna semantik pindah ke menu TypeScript.
  - Halaman Tentang. Ukuran editor dan Explorer disesuaikan dengan `editor.png` dan `explorer-limone.png`; breadcrumb: folder induk, file, simbol.
  - `apk.yml` mengunduh Ubuntu Mono saat build.
- Pemeriksaan: logika murni (JSON, tema, impor, tema ikon, WOFF, pintasan, server) diuji di JVM; `Ui.kt`, `Appearance.kt`, `SettingsPage.kt` diperiksa tipe dengan stub Android. `MainActivity.kt`, `Lsp.kt`, `Explorer.kt`, `Syntax.kt`, `SemanticColors.kt`, `Outline.kt` hanya dibaca ulang. BELUM di-build, belum diuji di HP.
- Belum: warna pasangan kurung di editor (di preview sudah ada); tema impor hanya mewarnai area editor, bukan panel aplikasi; popup autocomplete tidak diubah (mengikuti permintaan terakhir pengguna).
- Video pengguna (build t5d-19 lolos dan jalan): halaman Tema warna dan Font berkedip saat memilih. Sebab: halaman dibangun ulang dan jarak baris preview dipasang lewat `post`. Diperbaiki di `SettingsPage.kt`: preview dan centang diubah di tempat (juga Tema ikon). Cek tipe dengan stub lolos; belum di-build, belum diuji.
- 2026-12-26: pengguna melaporkan warna sintaks sempat muncul lalu semua teks putih (`main.js`). Tetap putih dengan warna semantik nonaktif dan dengan Autocomplete LSP dimatikan. Penyebab belum ditemukan. Ditambahkan diagnosa sementara (`Diagnosis.kt`): ketuk "Ln, Col" di baris status, lalu Salin. Belum diperiksa tipe, belum di-build, belum diuji. Hapus setelah penyebab ketemu.

- 2026-12-26: penyebab teks putih ditemukan dari hasil diagnosa (semua span warna id 255 = warna dasar) dan sumber sora 0.24.7: `Syntax.setup` memasang tema sebelum `GrammarRegistry` dibuat, sehingga grammar tidak pernah menerima tema saat aplikasi dibuka dari nol. Diperbaiki di `Syntax.kt`. Belum di-build, belum diuji. `Diagnosis.kt` dihapus setelah perbaikan terbukti.
- 2026-12-26: hasil diagnosa setelah t5d-22 menunjukkan warna sintaks sudah benar (perbaikan terbukti di HP). `Diagnosis.kt` dan tombolnya dihapus (belum di-build).
- 2026-12-26: permintaan pengguna: tema berlaku untuk seluruh aplikasi, bukan editor saja. Ditambahkan `Skin.kt` (warna panel, drawer, tab, status bar, Settings, popup diturunkan dari tema; berlaku setelah aplikasi dibuka ulang supaya sesi terminal tidak mati). Belum ikut: dialog/menu bawaan Android, isi terminal. Belum diperiksa tipe, belum di-build, belum diuji.
- 2026-12-26: popup autocomplete memakai warna editorSuggestWidget dari tema (`Skin.kt`). Belum di-build, belum diuji.
- 2026-12-26: keluhan autocomplete lambat dan berat; permintaan maksimal 6 saran. Tahap 1: `Suggest.kt` memilih 6 saran sebelum item dibuat, `Completion.kt` hanya menyimpan asal item yang ditampilkan, `CompletionPopup.kt` resolve hanya saat info dibuka atau saran dipilih. Belum di-build, belum diperiksa tipe, belum diuji. Tahap 2 (rencana): tampil bertahap per server, tunda warna semantik saat mengetik.
- 2026-12-26: permintaan pengguna: garis indentasi yang bisa diaktifkan di Settings. Ditambahkan `LimoneEditor.kt` (digambar sendiri di atas CodeEditor), saklar "Garis indentasi" (bawaan mati). Belum di-build, belum diperiksa tipe, belum diuji.
- 2026-12-26: uji di HP: garis indentasi salah posisi (bergeser saat scroll, jarak 3 kolom). Diperbaiki di `LimoneEditor.kt` (canvas digeser sebesar offset seperti renderer sora; lebar tingkat dari kenaikan indentasi tersering). Belum di-build, belum diuji.
- 2026-12-26: permintaan pengguna: garis blok aktif disorot seperti Squircle. Ditambahkan di `LimoneEditor.kt` (berdasarkan indentasi dan posisi kursor). Belum di-build, belum diuji.
- 2026-12-26: hasil format tidak mengikuti Tab size. Sebab: editor-lsp 0.24.7 mengunci `FormattingOptions.tabSize` = 4. Diperbaiki di `Lsp.kt` dan `MainActivity.kt`. Belum di-build, belum diuji.
- 2026-12-26: keluhan tab tertutup setelah keluar atau update aplikasi. Ditambahkan simpan dan pulihkan sesi (tab, tab aktif, posisi kursor) di `MainActivity.kt`. Belum di-build, belum diuji.
- 2026-12-26: permintaan pengguna: garis indentasi disamakan dengan Squircle (warna dan tebal di `LimoneEditor.kt`). Belum di-build, belum diuji.
