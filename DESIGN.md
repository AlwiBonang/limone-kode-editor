# DESIGN: Limone Kode Editor

## 1. Prinsip
Perilaku mengikuti VS Code, tata letak mengikuti `docs/referensi/explorer.png`. Satu set ikon UI (codicon), tanpa emoji.

## 2. Warna (tema gelap bawaan, diambil dari foto acuan)
| Token | Hex |
|---|---|
| bg.editor | #0B0C0F |
| bg.activityBar | #0C0E13 |
| bg.panel | #11141D |
| bg.card / menu | #15191F |
| bg.workspace | #1E2227 |
| bg.input | #303238 |
| bg.activityActive | #162643 |
| bg.rowSelected | #1D3053 |
| accent.check | #746EF2 |
| accent.dot | #ABCDF9 |
| icon.folder | #FDB626 |
| fg.primary | #E6E8EE |
| fg.muted | #9AA0AC |

Font: kode memakai JetBrains Mono, UI memakai font sistem.

## 3. Tata letak
```
+--------------------------------------+
| [menu]  main.py .   index.html       |  top bar 48dp
+--------------------------------------+
| 1 <!DOCTYPE html>                    |
|            editor                    |
+--------------------------------------+
| error 0  warning 0                   |
| Tab Esc < > { } ...                  |
+--------------------------------------+

Drawer terbuka:
+------+---------------------------+---+
|Files | Explorer v    + R sort :  |   |
|Search| Workspace: Storage      v |ed.|
|Git   | [ Cari file...          ] |   |
|      | > Documents               |   |
|      | ------------------------- |   |
|      | Outline                 > |   |
|Sett. | Recent Files            > |   |
+------+---------------------------+---+
```
- Activity bar 64dp, ikon 26dp, label 11sp. Item aktif: kotak bg.activityActive bersudut 8dp.
- Panel: lebar layar dikurangi activity bar dan 56dp.
- Baris tree 36dp, indentasi 16dp per tingkat.
- Activity bar berada di **kiri drawer**, mengikuti foto. Sisinya disimpan dalam satu konstanta agar mudah dipindah ke kanan.

Acuan wajib rancangan Explorer Limone: `docs/referensi/explorer-limone.png` (folder bawaan berupa ikon terisi warna icon.folder). `explorer.png` tetap acuan fitur dan menu.

### Geser di Explorer
- Tree bisa digeser atas-bawah dan kanan-kiri; nama tidak dipotong. Header, workspace, pencarian, Outline, Recent Files, dan activity bar tetap di tempat.
- Perilaku sudah dikonfirmasi pengguna lewat video contoh: hanya isi tree yang bergeser; folder yang sedang dimuat menampilkan indikator kecil di tempat chevron.
- Semua baris bergeser bersama; sorotan baris selebar isi terpanjang.
- Geser mendatar di dalam tree tidak menutup drawer. Drawer ditutup dengan ketuk area di luarnya, geser dari activity bar, atau tombol kembali.

## 4. Ikon UI: codicon
File: `app/src/main/assets/fonts/codicon.ttf` (Microsoft, CC BY 4.0; cantumkan atribusi di halaman Tentang). Muat sekali dengan `Typeface.createFromAsset`, gambar lewat satu komponen `Codicon`.

| Pemakaian | Glyph | Kode |
|---|---|---|
| Hamburger | menu | EB94 |
| Files / Search / Git | files / search / source-control | EAF0 / EA6D / EA68 |
| Settings | settings-gear | EB51 |
| New file / folder | new-file / new-folder | EA7F / EA80 |
| Refresh / urutkan / tampilan / lainnya | refresh / list-tree / layout / ellipsis | EB37 / EB86 / EBEB / EA7C |
| Chevron kanan / bawah | chevron-right / chevron-down | EAB6 / EAB4 |
| Folder / terbuka / file | folder / folder-opened / symbol-file | EA83 / EAF7 / EA7B |
| Buka / tab baru | go-to-file / split-horizontal | EA94 / EB56 |
| Rename / copy / cut / paste | edit / copy / tidak ada, pakai ikon gunting vektor sendiri / clippy | EA73 / EBCC / - / EAC0 |
| Delete / favorit / properties | trash / star-empty / info | EA81 / EA6A / EA74 |
| Terminal / simpan / jalankan | terminal / save / play | EA85 / EB4B / EB2C |
| Error / warning / belum disimpan | error / warning / circle-filled | EA87 / EA6C / EA71 |

## 5. Tema ikon file dan folder
Ikon tree terpisah dari ikon UI.
- Settings > Tema Ikon > Impor, menerima `.vsix` atau `.zip` berisi ekstensi VS Code.
- Baca `package.json` > `contributes.iconThemes`, lalu JSON temanya: `iconDefinitions`, `fileExtensions`, `fileNames`, `folderNames`, `folderNamesExpanded`, `languageIds`.
- Prioritas pencocokan: nama file, lalu ekstensi terpanjang, lalu bahasa, lalu ikon default.
- Ikon SVG dirender dengan AndroidSVG lalu disimpan di cache.
- Ikon berbasis font (contoh: Seti) biasanya WOFF, yang tidak dibaca Android; ubah ke TTF saat impor.
- Ekstrak ke penyimpanan internal; tolak entri zip yang keluar dari folder tujuan.
- Tanpa tema impor: codicon dengan warna icon.folder.

## 5a. Halaman Settings, tema warna, dan font
Acuan wajib (ikuti tata letak, warna, dan urutannya): `docs/referensi/pengaturan.png` dan `docs/referensi/preview-tema-font.png`. Status server dan daftar tema di gambar hanya contoh.

- Tema dan font dipilih di halaman tersendiri dengan preview kode. Memilih hanya mengubah preview; Terapkan menyimpan, Batal membuang.
- Impor tema VS Code: `.json` atau `.vsix`/`.zip` (`contributes.themes`). `tokenColors` untuk sintaks, `colors` untuk UI; dukung `include` dan komentar di JSON. Warna yang tidak ada memakai bawaan.
- Impor font: `.ttf` atau `.otf`, disalin ke penyimpanan internal; file yang gagal dimuat ditolak.

## 5b. Layar editor dan tombol pintasan
Acuan wajib: `docs/referensi/editor.png`.
- Ikon file di Explorer, tab, dan breadcrumb mengikuti Tema ikon file di Settings; jenis yang tidak ada memakai ikon file default tema. Ikon menu, tombol, dan completion tetap codicon.
- Settings > Editor > Tombol pintasan: tampil/sembunyi, tambah, hapus, ubah urutan (seret), jumlah baris (1 atau 2), dan kembalikan bawaan.
- Tiap tombol berisi label dan aksi: sisipkan teks (boleh berpasangan, mis. `()` dengan kursor di tengah), tombol (Tab, Esc, panah), atau perintah (undo, redo, simpan, cari, format).
- Bawaan: Tab Esc kiri kanan atas bawah { } < > ( ) / = " '

## 5c. Warna sintaks (wajib sama dengan VS Code)
- Tema bawaan: **Dark+** dari repo VS Code (`dark_vs.json` + `dark_plus.json`, MIT). Tampilan aplikasi (latar, panel) tetap memakai tabel bagian 2.
- Font bawaan: **JetBrains Mono** (OFL).
- Grammar TextMate diambil dari repo VS Code, dijalankan dengan Oniguruma native (`oniguruma-native`).
- Semantic highlighting LSP wajib: `editor-lsp` sudah punya permintaan `semanticTokens`, penerapan warnanya belum ada dan harus dibuat (termasuk `semanticTokenColors` dan pemetaan scope bawaan VS Code). Diterapkan di atas warna TextMate.
- Pewarnaan pasangan kurung: #FFD700, #DA70D6, #179FFF.
- Uji: file yang sama di VS Code dan aplikasi dengan tema sama, bandingkan per token (HTML, CSS, JS, JSX, TS, TSX).
- `docs/referensi/*.png` adalah acuan tata letak; untuk warna sintaks, VS Code yang menjadi acuan.

## 6. IntelliSense

### Language server (dipasang lewat npm di perangkat)
| Bahasa | Paket |
|---|---|
| JS, JSX, TS, TSX | typescript, typescript-language-server |
| HTML, CSS, JSON | vscode-langservers-extracted |
| Tailwind | @tailwindcss/language-server |
| Emmet | @olrtg/emmet-language-server |

Server dijalankan dengan `ProcessBuilder` (stdio), disambungkan lewat `CustomConnectProvider` milik modul `editor-lsp`. Satu file bisa dilayani beberapa server (TSX: TypeScript + Tailwind + Emmet); hasilnya digabung dan diurutkan.

### Siklus hidup server
- Nyala saat pengguna mulai mengetik atau meminta completion/hover di file yang cocok, bukan saat aplikasi dibuka.
- Hanya server untuk bahasa file aktif.
- Setelah menyala, server tetap hidup. Tidak dimatikan karena menganggur, pindah file, atau aplikasi ke latar belakang.
- Berhenti hanya saat workspace ditutup atau diganti, pengguna mematikannya di Settings, atau aplikasi ditutup.
- Android bisa mematikan proses saat RAM menipis; deteksi dan nyalakan lagi saat dibutuhkan (kirim `didOpen` untuk file terbuka), dengan batas percobaan.

### Server tambahan
Daftar server disimpan sebagai data (perintah, argumen, ekstensi, languageId), bukan ditulis mati di kode. Server bawaan memakai format yang sama. Highlight bahasa baru butuh grammar TextMate tersendiri.

### Popup completion
Ganti `CompletionLayout` dan `EditorCompletionAdapter` bawaan (`setLayout`, `setAdapter`).

```
+------------------------------------------+
| [method] useState      (alias) from react|
| [var]    useStyles                       |
+------------------------------------------+
| function useState<S>(...)                |  detail + dokumentasi
+------------------------------------------+
```
- Ikon kiri: codicon `symbol-*` sesuai `CompletionItemKind`, berwarna seperti VS Code. Item warna Tailwind menampilkan kotak warnanya.
- Huruf yang cocok disorot; pencocokan fuzzy; urut berdasar skor lalu `sortText`; hormati `preselect` dan `filterText`.
- Muncul saat mengetik dan pada trigger character; Ctrl+Space memaksa muncul.
- Enter/Tab atau ketuk untuk menerima; Esc menutup; panah memindah pilihan.
- Panel dokumentasi (`completionItem/resolve`) di bawah daftar; di layar lebar di samping.
- Terapkan `textEdit`, `additionalTextEdits` (auto import), snippet dengan tab stop, dan `commitCharacters`.
- Respons basi dibatalkan bila teks sudah berubah.

### Lainnya
Signature help, hover, diagnostik bergaris gelombang, go to definition, references, rename, format, code action. Sebagian sudah ada di `editor-lsp`; periksa dulu sebelum menulis ulang. Outline memakai `textDocument/documentSymbol`.

## 7. Arsitektur
```
app/         UI: shell, drawer, explorer, tab, search, git, settings
terminal/    terminal-emulator + terminal-view Termux (periksa lisensinya), pemasang bootstrap
icontheme/   parser dan perender tema ikon
lsp/         pengelola server, penggabung hasil, popup completion
editor*/     modul sora-editor, sebisa mungkin tidak diubah
```
- Bahasa: Kotlin, View + XML.
- Grammar TextMate tambahan: CSS, TypeScript, TSX, JSON (dari repo VS Code, MIT).
- Akses file: izin penyimpanan biasa (targetSdk 28).
- Bootstrap: unduh `bootstrap-aarch64.zip` dari Release tag `bootstrap`, ekstrak ke `/data/data/id.limone/files/usr`, buat symlink dari `SYMLINKS.txt`, set izin eksekusi.
- Git dijalankan lewat binary `git` dari bootstrap.
