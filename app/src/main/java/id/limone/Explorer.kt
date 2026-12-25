package id.limone

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Environment
import android.provider.DocumentsContract
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.nio.file.CopyOption
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Pohon file. beforeChange menyimpan editor, afterChange menyesuaikan file yang terbuka. */
class Explorer(
    private val activity: Activity,
    private val home: File,
    private val icons: Typeface,
    private val open: (File) -> Unit,
    private val beforeChange: () -> Boolean,
    private val afterChange: () -> Unit,
    private val unsaved: () -> List<File>
) : LinearLayout(activity) {

    private val prefs = activity.getSharedPreferences("explorer", Context.MODE_PRIVATE)
    private var root = home
    val workspaceDir: File get() = root
    private val workspace by lazy { text("", 13f) }

    private val expanded = mutableSetOf<String>()
    private var selected: String? = null
    private var clip: File? = null
    private var cut = false
    private var order = 0
    private var showHidden = true
    private var showSize = prefs.getBoolean("size", false)
    private var showDate = prefs.getBoolean("date", false)
    private var showIcons = prefs.getBoolean("icons", true)
    private val showInfo get() = showSize || showDate
    private var compact = prefs.getBoolean("compact", true)
    private var mode = prefs.getInt("mode", TREE).coerceIn(TREE, GRID)
    // Folder yang sedang ditampilkan pada mode List dan Grid
    private var folder = home
    private val flat get() = mode == LIST || mode == GRID
    private val target get() = if (flat) folder else root
    private var query = ""
    private var searchId = 0
    private val tree = LinearLayout(activity).apply { orientation = VERTICAL }
    private val recentList = LinearLayout(activity).apply { orientation = VERTICAL }
    private var showRecent = false
    private val favoriteList = LinearLayout(activity).apply { orientation = VERTICAL }
    private var showFavorites = false
    private var changed = emptyList<String>()

    init {
        orientation = VERTICAL
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("Explorer", 17f).apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), 0, dp(6), 0)
            }, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
            addView(icon("\uEAB4"), LayoutParams(dp(20), MATCH_PARENT))
            addView(View(activity), LayoutParams(0, 1, 1f))
            addView(button("\uEA60") {
                AlertDialog.Builder(activity).setItems(arrayOf("File baru", "Folder baru")) { _, which ->
                    create(target, which == 1)
                }.show()
            })
            addView(button("\uEB37") { refresh() })
            addView(button("\uEB86") { options() })
            addView(button("\uEA7C") { more() })
        }
        header.setPadding(0, 0, dp(5), 0)
        addView(header, LayoutParams(MATCH_PARENT, dp(50)))
        workspace.setOnClickListener { chooseWorkspace() }
        workspace.setSingleLine(true)
        val card = pill("#1E2227", 8).apply {
            addView(icon("\uEA83"), LayoutParams(dp(36), MATCH_PARENT))
            addView(workspace, LayoutParams(0, MATCH_PARENT, 1f))
            addView(icon("\uEAB4"), LayoutParams(dp(36), MATCH_PARENT))
            setOnClickListener { chooseWorkspace() }
        }
        addView(card, spaced())
        val search = EditText(activity).apply {
            hint = "Cari file... (Ctrl+P)"
            background = null
            textSize = 14f
            setTextColor(Color.parseColor("#E6E8EE"))
            setHintTextColor(Color.parseColor("#8A8F9C"))
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s.toString().trim()
                    refresh()
                }
            })
        }
        val field = pill("#303238", 19).apply {
            addView(icon("\uEA6D"), LayoutParams(dp(36), MATCH_PARENT))
            addView(search, LayoutParams(0, MATCH_PARENT, 1f))
        }
        addView(field, spaced())
        // Geser mendatar dan tegak; baris selebar isi terpanjang
        val wide = HorizontalScrollView(activity).apply {
            isFillViewport = true
            addView(tree)
        }
        addView(ScrollView(activity).apply { addView(wide) }, LayoutParams(MATCH_PARENT, 0, 1f))
        // Favorit dibatasi tingginya supaya pohon file tidak tergusur
        addView(object : ScrollView(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(dp(180), View.MeasureSpec.AT_MOST))
            }
        }.apply { addView(favoriteList) }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(recentList, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // Folder terakhir dipakai lagi bila masih bisa dibaca
        val last = prefs.getString("root", null)?.let(::File)
        use(if (last != null && (last == home || allowed()) && last.listFiles() != null) last else home)
    }

    private fun allowed() =
        activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun use(dir: File) {
        root = dir
        folder = dir
        if (dir != home) remember(dir)
        expanded.clear()
        selected = null
        prefs.edit().putString("root", dir.path).apply()
        workspace.text = "Workspace: " + (if (dir == home) "Home aplikasi" else dir.name)
        refresh()
    }

    /** Folder penyimpanan yang pernah dibuka, terbaru di depan. */
    private fun recent() = prefs.getString("recent", "").orEmpty()
        .split('\n').filter { it.isNotEmpty() }.map(::File)

    private fun remember(dir: File) {
        val list = (listOf(dir) + recent()).map { it.path }.distinct().take(8)
        prefs.edit().putString("recent", list.joinToString("\n")).apply()
    }

    private fun chooseWorkspace() {
        val folders = recent()
        val items = listOf("Home aplikasi") +
            folders.map { it.path.removePrefix(Environment.getExternalStorageDirectory().path + "/") } +
            "Pilih folder lain..."
        AlertDialog.Builder(activity).setTitle("Buka workspace")
            .setItems(items.toTypedArray()) { _, i ->
                if (i == 0) use(home)
                else if (i > folders.size) openStorage()
                else folders[i - 1].let {
                    if (allowed() && it.listFiles() != null) use(it) else toast("Folder tidak bisa dibuka")
                }
            }.show()
    }

    /** Meminta izin bila belum ada; dipanggil lagi oleh activity setelah diizinkan. */
    fun openStorage() {
        if (!allowed()) {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), STORAGE_REQUEST)
            return
        }
        browse(Environment.getExternalStorageDirectory())
    }

    private fun browse(dir: File) {
        val top = Environment.getExternalStorageDirectory()
        val folders = dir.listFiles()?.filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) }
            ?.sortedBy { it.name.lowercase() } ?: return toast("Tidak bisa membaca ${dir.name}")
        val up = if (dir == top) emptyList() else listOf("..")
        AlertDialog.Builder(activity).setTitle(dir.path)
            .setItems((up + folders.map { it.name + "/" }).toTypedArray()) { _, i ->
                browse(if (i < up.size) dir.parentFile!! else folders[i - up.size])
            }
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buka folder ini") { _, _ -> use(dir) }
            .show()
    }

    /** File yang pernah dibuka, terbaru di depan. */
    private fun recentFiles() = prefs.getString("files", "").orEmpty()
        .split('\n').filter { it.isNotEmpty() }.map(::File)

    fun addRecent(file: File) {
        val list = (listOf(file) + recentFiles()).map { it.path }.distinct().take(6)
        prefs.edit().putString("files", list.joinToString("\n")).apply()
        renderRecent()
    }

    private fun renderRecent() {
        recentList.removeAllViews()
        recentList.addView(section("\uEA82", "Recent Files", showRecent).apply {
            setOnClickListener {
                showRecent = !showRecent
                renderRecent()
            }
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (!showRecent) return
        val files = recentFiles().filter { it.isFile }
        if (files.isEmpty()) recentList.addView(text("Belum ada", 13f))
        files.forEach { file ->
            val label = file.name + "  \u00B7  " + file.parentFile?.name
            recentList.addView(text(label, 14f).apply {
                isSingleLine = true
                setOnClickListener { open(file) }
            }, LayoutParams(MATCH_PARENT, dp(32)))
        }
    }

    private fun favorites() = prefs.getString("favorites", "").orEmpty()
        .split('\n').filter { it.isNotEmpty() }

    private fun saveFavorites(list: List<String>) {
        prefs.edit().putString("favorites", list.distinct().joinToString("\n")).apply()
    }

    private fun toggleFavorite(file: File) {
        val list = favorites()
        saveFavorites(if (file.path in list) list - file.path else list + file.path)
        showFavorites = true
        renderFavorites()
    }

    /** Favorit ikut pindah saat file atau folder induknya diganti nama atau dipindah. */
    private fun moveFavorites(from: File, to: File) = saveFavorites(favorites().map {
        if (it == from.path || it.startsWith(from.path + File.separator)) to.path + it.removePrefix(from.path) else it
    })

    private fun renderFavorites() {
        favoriteList.removeAllViews()
        if (favorites().isEmpty()) return
        favoriteList.addView(section("\uEB59", "Favorit", showFavorites).apply {
            setOnClickListener {
                showFavorites = !showFavorites
                renderFavorites()
            }
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (!showFavorites) return
        val files = favorites().map(::File).filter { it.exists() }
        if (files.isEmpty()) favoriteList.addView(text("Tekan lama file atau folder untuk menambah", 13f))
        files.forEach { file ->
            val suffix = if (file.isDirectory) "/" else ""
            favoriteList.addView(text(file.name + suffix + "  \u00B7  " + file.parentFile?.name, 14f).apply {
                isSingleLine = true
                setOnClickListener {
                    if (!file.isDirectory) open(file)
                    else if (file.path.startsWith(root.path + File.separator)) {
                        expanded.add(file.path)
                        reveal(file)
                        if (flat) {
                            folder = file
                            refresh()
                        }
                    } else use(file)
                }
                setOnLongClickListener { toggleFavorite(file); true }
            }, LayoutParams(MATCH_PARENT, dp(32)))
        }
    }

    /** Ctrl+P: cari file di workspace dengan mengetik sebagian huruf namanya. */
    fun quickOpen() {
        val input = EditText(activity).apply {
            hint = "Ketik nama file..."
            isSingleLine = true
        }
        val names = ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1)
        val shown = mutableListOf<File>()
        var all = emptyList<File>()
        var scanning = true
        val status = text("Memindai...", 12f).apply { setTextColor(Color.parseColor("#8A8F9C")) }
        val list = ListView(activity).apply { adapter = names }
        val box = LinearLayout(activity).apply {
            orientation = VERTICAL
            addView(input)
            addView(status)
            addView(list, LayoutParams(MATCH_PARENT, dp(300)))
        }
        val dialog = AlertDialog.Builder(activity).setView(box).create()
        val base = root
        fun label(file: File) =
            if (file.path.startsWith(base.path + File.separator)) file.relativeTo(base).path else file.path
        fun filter() {
            val q = input.text.toString().trim()
            // Tanpa ketikan: file terakhir dibuka. Urutan: nama memuat, path memuat, huruf berurutan
            val found = if (q.isEmpty()) recentFiles().filter { it.isFile } else all.mapNotNull { file ->
                val path = label(file)
                val score = when {
                    file.name.startsWith(q, true) -> 0
                    file.name.contains(q, true) -> 1
                    path.contains(q, true) -> 2
                    inOrder(q, path) -> 3
                    else -> return@mapNotNull null
                }
                Triple(score, path.length, file)
            }.sortedWith(compareBy<Triple<Int, Int, File>> { it.first }.thenBy { it.second }).take(50).map { it.third }
            shown.clear()
            shown.addAll(found)
            names.clear()
            names.addAll(found.map(::label))
            status.text = if (scanning) "Memindai..." else if (found.isNotEmpty()) "" else if (q.isEmpty()) "Belum ada file terakhir" else "Tidak ditemukan"
        }
        fun pick(i: Int) {
            val file = shown.getOrNull(i) ?: return
            dialog.dismiss()
            open(file)
        }
        list.setOnItemClickListener { _, _, i, _ -> pick(i) }
        input.setOnEditorActionListener { _, _, _ -> pick(0); true }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = filter()
        })
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
        filter()
        val hidden = showHidden
        thread {
            val found = base.walkTopDown()
                .onEnter { it == base || (it.name != "node_modules" && it.name != ".git" && !isLink(it) && (hidden || !it.name.startsWith("."))) }
                .takeWhile { dialog.isShowing }
                .filter { it.isFile && (hidden || !it.name.startsWith(".")) }
                .take(5000)
                .toList()
            activity.runOnUiThread {
                all = found
                scanning = false
                filter()
            }
        }
    }

    private fun inOrder(query: String, path: String): Boolean {
        var i = 0
        for (c in path) if (i < query.length && c.equals(query[i], ignoreCase = true)) i++
        return i == query.length
    }

    /** Membuka folder induk dan memilih file di pohon, bila ada di workspace ini. */
    fun reveal(file: File) {
        if (file.path.startsWith(root.path + File.separator)) {
            selected = file.path
            folder = file.parentFile ?: root
            var parent = file.parentFile
            while (parent != null && parent != root) {
                expanded.add(parent.path)
                parent = parent.parentFile
            }
        }
        refresh()
    }

    fun refresh() {
        searchId++
        changed = unsaved().map { it.path }
        renderFavorites()
        renderRecent()
        tree.removeAllViews()
        if (query.isNotEmpty()) return search(searchId, query)
        if (!flat) {
            addChildren(root, 0)
            if (tree.childCount == 0) tree.addView(text("Folder kosong", 13f))
            return
        }
        // Folder yang dihapus, dipindah, atau di luar workspace: kembali ke induk terdekat
        while (folder != root && (!folder.isDirectory || !folder.path.startsWith(root.path + File.separator))) {
            folder = folder.parentFile ?: root
        }
        showFolder()
    }

    private fun showFolder() {
        if (folder != root) {
            tree.addView(text("\u2190  " + folder.relativeTo(root).path, 14f).apply {
                isSingleLine = true
                setOnClickListener {
                    selected = folder.path
                    folder = folder.parentFile ?: root
                    refresh()
                }
            }, LayoutParams(MATCH_PARENT, dp(36)))
        }
        val files = visible(folder) ?: return toast("Tidak bisa membaca ${folder.name}")
        if (files.isEmpty()) tree.addView(text("Folder kosong", 13f))
        if (mode == LIST) {
            files.forEach { tree.addView(row(it, 0, false, it.name), LayoutParams(MATCH_PARENT, dp(36))) }
        } else {
            files.chunked(3).forEach { group ->
                val line = LinearLayout(activity)
                group.forEach { line.addView(tile(it), LayoutParams(dp(84), WRAP_CONTENT)) }
                tree.addView(line)
            }
        }
    }

    private fun visible(dir: File) =
        dir.listFiles()?.let { all -> sort(all.filter { showHidden || !it.name.startsWith(".") }) }

    private fun tile(file: File) = LinearLayout(activity).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
        if (file.path == selected) setBackgroundColor(Color.parseColor("#1D3053"))
        val themed = Appearance.iconView(activity, file.name, file.isDirectory, size = 30)
        if (themed != null) {
            addView(themed, LayoutParams(dp(40), dp(32)))
        } else if (file.isDirectory) {
            addView(View(activity).apply { setBackgroundResource(R.drawable.ic_folder) }, LayoutParams(dp(40), dp(32)))
        } else {
            addView(icon(fileGlyph(file)).apply { textSize = 28f }, LayoutParams(dp(40), dp(32)))
        }
        // Titik di depan nama: ada perubahan belum disimpan
        val dot = if (isChanged(file)) "\u25CF " else ""
        addView(text(dot + file.name, 12f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(4), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (showInfo) {
            addView(text(info(file).replace("  \u00B7  ", "\n"), 10f).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, 0, 0, 0)
                setTextColor(Color.parseColor("#8A8F9C"))
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setOnClickListener { tap(file) }
        setOnLongClickListener { menu(file); true }
    }

    private fun tap(file: File) {
        selected = file.path
        if (!file.isDirectory) open(file)
        else if (flat) folder = file
        else if (!expanded.remove(file.path)) expanded.add(file.path)
        refresh()
    }

    private fun isChanged(file: File) =
        file.path in changed || changed.any { it.startsWith(file.path + File.separator) }

    private fun addChildren(dir: File, depth: Int) {
        val files = visible(dir) ?: return toast("Tidak bisa membaca ${dir.name}")
        files.forEach { file ->
            // Compact Folders: folder yang isinya hanya satu folder digabung jadi satu baris
            val chain = mutableListOf(file)
            while (compact && chain.last().isDirectory && !isLink(chain.last())) {
                val only = chain.last().listFiles()?.filter { showHidden || !it.name.startsWith(".") }?.singleOrNull()
                if (only == null || !only.isDirectory || isLink(only)) break
                chain.add(only)
            }
            val last = chain.last()
            val isOpen = last.path in expanded
            // Induk ikut ditandai terbuka, supaya tetap terbuka bila gabungannya pecah
            if (isOpen) chain.forEach { expanded.add(it.path) }
            tree.addView(row(last, depth, isOpen, chain.joinToString("/") { it.name }), LayoutParams(MATCH_PARENT, dp(if (mode == COMPACT) 26 else 34)))
            if (last.isDirectory && isOpen) addChildren(last, depth + 1)
        }
    }

    private fun sort(files: List<File>): List<File> {
        val byName = compareBy<File> { it.name.lowercase() }
        val chosen = when (order) {
            1 -> compareBy<File> { it.extension.lowercase() }.then(byName)
            2 -> compareByDescending<File> { it.length() }.then(byName)
            3 -> compareByDescending<File> { it.lastModified() }.then(byName)
            else -> byName
        }
        return files.sortedWith(compareBy<File> { !it.isDirectory }.then(chosen))
    }

    /** Cari nama di latar belakang; node_modules dan .git dilewati, maksimal 200 hasil. */
    private fun search(id: Int, text: String) {
        val hidden = showHidden
        thread {
            val found = root.walkTopDown()
                .onEnter { it == root || (it.name != "node_modules" && it.name != ".git" && !isLink(it) && (hidden || !it.name.startsWith("."))) }
                .takeWhile { id == searchId }
                .filter { it != root && it.name.contains(text, ignoreCase = true) && (hidden || !it.name.startsWith(".")) }
                .take(200)
                .toList()
            activity.runOnUiThread {
                if (id != searchId) return@runOnUiThread
                tree.removeAllViews()
                if (found.isEmpty()) tree.addView(text("Tidak ditemukan", 13f))
                found.forEach { tree.addView(result(it), LayoutParams(MATCH_PARENT, dp(36))) }
            }
        }
    }

    private fun result(file: File) = text(file.relativeTo(root).path + if (file.isDirectory) "/" else "", 14f).apply {
        setSingleLine(true)
        setOnClickListener {
            selected = file.path
            if (file.isDirectory) toast("Kosongkan pencarian untuk melihat folder di pohon") else open(file)
            var parent: File? = if (file.isDirectory) file else file.parentFile
            while (parent != null && parent != root) {
                expanded.add(parent.path)
                parent = parent.parentFile
            }
        }
        setOnLongClickListener { menu(file); true }
    }

    /** Panel "Opsi Tampilan": isi, urutan, dan nama sama dengan docs/referensi/explorer.png. */
    private fun options() {
        val dialog = AlertDialog.Builder(activity).create()
        val list = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
        }
        list.addView(text("Opsi Tampilan", 15f).apply {
            setTextColor(Color.parseColor("#A8C7FA"))
            typeface = Typeface.DEFAULT_BOLD
        }, LayoutParams(MATCH_PARENT, dp(38)))
        fun group() = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1B202B"))
                cornerRadius = dp(8).toFloat()
            }
            list.addView(this, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        fun LinearLayout.item(glyph: String, name: String, active: Boolean, box: Boolean, change: () -> Unit) {
            val line = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (active && !box) background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2B4A8B"))
                    cornerRadius = dp(6).toFloat()
                }
                addView(icon(glyph), LayoutParams(dp(36), MATCH_PARENT))
                addView(text(name, 13f), LayoutParams(0, MATCH_PARENT, 1f))
                val mark = icon(if (active) "\uEAB2" else "")
                if (box) mark.background = GradientDrawable().apply {
                    cornerRadius = dp(3).toFloat()
                    if (active) setColor(Color.parseColor("#4A72F5"))
                    else setStroke(dp(1), Color.parseColor("#9AA0AC"))
                }
                addView(mark, LayoutParams(dp(17), dp(17)).apply { setMargins(dp(8), 0, dp(8), 0) })
                setOnClickListener {
                    dialog.dismiss()
                    change()
                    prefs.edit().putBoolean("size", showSize).putBoolean("date", showDate)
                        .putBoolean("icons", showIcons).putBoolean("compact", compact).putInt("mode", mode).apply()
                    // Folder yang sedang dipilih tetap terlihat saat ganti tampilan
                    val current = selected?.let(::File)
                    if (current != null && current.exists()) reveal(current) else refresh()
                }
            }
            addView(line, LayoutParams(MATCH_PARENT, dp(36)))
        }
        fun LinearLayout.view(glyph: String, name: String, value: String) =
            MODES.indexOf(value).let { i -> item(glyph, name, mode == i, false) { mode = i } }
        group().apply {
            view("\uEB17", "List (Default)", "List")
            view("\uEAE6", "Grid", "Grid")
            view("\uEB84", "Compact (Rapat)", "Compact")
            view("\uEB86", "Tree (Bertingkat)", "Tree")
        }
        group().apply {
            item("\uEB86", "Show File Icons", showIcons, true) { showIcons = !showIcons }
            item("\uEAF0", "Show Hidden Files", showHidden, true) { showHidden = !showHidden }
            item("\uEB15", "Compact Folders", compact, true) { compact = !compact }
            item("\uEA7B", "Show File Size", showSize, true) { showSize = !showSize }
            item("\uEAB0", "Show Modified Date", showDate, true) { showDate = !showDate }
        }
        present(dialog, list)
    }

    /** Tombol titik tiga: urutan dan aksi folder, yang tidak ada di panel Opsi Tampilan. */
    private fun more() {
        val names = listOf("Nama", "Tipe", "Ukuran", "Terakhir diubah").mapIndexed { i, name ->
            (if (order == i) "\u2713 " else "") + "Urutkan: " + name
        }
        val items = names + "Tutup semua folder" + (if (flat) "Paste di folder ini" else "Paste di folder utama")
        AlertDialog.Builder(activity).setItems(items.toTypedArray()) { _, i ->
            when (i) {
                in 0..3 -> order = i
                4 -> {
                    expanded.clear()
                    folder = root
                }
                else -> paste(target)
            }
            refresh()
        }.show()
    }

    private fun present(dialog: AlertDialog, content: View) {
        dialog.setView(ScrollView(activity).apply { addView(content) })
        dialog.show()
        dialog.window?.setLayout(dp(260), WRAP_CONTENT)
    }

    private fun row(file: File, depth: Int, isOpen: Boolean, name: String) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8 + 16 * depth), 0, dp(12), 0)
        if (file.path == selected) background = InsetDrawable(GradientDrawable().apply {
            setColor(Color.parseColor("#1D3053"))
            cornerRadius = dp(8).toFloat()
        }, dp(6), 0, dp(6), 0)
        setPadding(dp(8 + 16 * depth), 0, dp(12), 0)
        val chevron = if (!file.isDirectory || flat) "" else if (isOpen) "\uEAB4" else "\uEAB6"
        addView(icon(chevron), LayoutParams(dp(22), MATCH_PARENT))
        val themed = if (showIcons) Appearance.iconView(activity, file.name, file.isDirectory, isOpen) else null
        if (!showIcons) {
            // Ikon disembunyikan lewat Opsi Tampilan
        } else if (themed != null) {
            addView(themed, LayoutParams(dp(22), MATCH_PARENT))
        } else if (file.isDirectory) {
            addView(View(activity).apply { setBackgroundResource(R.drawable.ic_folder) }, LayoutParams(dp(19), dp(15)))
        } else {
            val badge = FileBadge.of(file)
            val mark = if (badge == null) icon(fileGlyph(file)) else text(badge.first, 11f).apply {
                setTextColor(badge.second)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 0)
            }
            addView(mark, LayoutParams(dp(24), MATCH_PARENT))
        }
        addView(text(name, if (mode == COMPACT) 12f else 14f).apply { isSingleLine = true }, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        if (showInfo) {
            addView(text(info(file), 11f).apply {
                isSingleLine = true
                setTextColor(Color.parseColor("#8A8F9C"))
            }, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        // Titik: file belum disimpan, atau folder yang berisi file seperti itu
        if (isChanged(file)) {
            addView(icon("\uEA71").apply { textSize = 10f; setTextColor(Color.parseColor("#ABCDF9")) }, LayoutParams(dp(20), MATCH_PARENT))
        }
        setOnClickListener { tap(file) }
        setOnLongClickListener { menu(file); true }
    }

    private fun fileGlyph(file: File) = when (file.extension.lowercase()) {
        "kt", "kts", "java", "js", "mjs", "ts", "tsx", "jsx", "php", "py", "c", "cpp", "h", "rs", "go",
        "sh", "html", "xml", "css", "scss" -> "\uEAE9"
        "json" -> "\uEB0F"
        "md" -> "\uEB1D"
        "png", "jpg", "jpeg", "gif", "webp", "svg", "mp3", "mp4" -> "\uEAEA"
        "zip", "tar", "gz", "xz", "7z", "rar", "jar", "apk" -> "\uEAEF"
        "so", "bin", "dex", "class", "ttf", "otf" -> "\uEAE8"
        else -> "\uEA7B"
    }

    private fun info(file: File): String {
        return listOfNotNull(
            if (showSize && !file.isDirectory) Formatter.formatShortFileSize(activity, file.length()) else null,
            if (showDate) date(file) else null
        ).joinToString("  \u00B7  ")
    }

    private fun date(file: File) =
        SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault()).format(Date(file.lastModified()))

    private fun menu(file: File) {
        val items = mutableListOf("Rename", "Copy", "Cut", "Delete")
        items.add(if (file.path in favorites()) "Lepas dari Favorit" else "Pin ke Favorit")
        if (file.isDirectory) {
            items.addAll(0, listOf("New File", "New Folder"))
            if (clip != null) items.add("Paste")
        } else {
            items.addAll(0, listOf("Buka", "Buka di Tab Baru", "Buka dengan..."))
        }
        if (inStorage(file)) items.add("Reveal in Storage")
        items.add("Properties")
        showMenu(items) { choice ->
                when (choice) {
                    "Buka", "Buka di Tab Baru" -> {
                        selected = file.path
                        open(file)
                        refresh()
                    }
                    "Buka dengan..." -> openWith(file)
                    "Reveal in Storage" -> revealInStorage(file)
                    "Properties" -> properties(file)
                    "New File" -> create(file, false)
                    "New Folder" -> create(file, true)
                    "Rename" -> rename(file)
                    "Delete" -> confirmDelete(file)
                    "Copy", "Cut" -> {
                        clip = file
                        cut = choice == "Cut"
                        toast("Tekan lama folder tujuan lalu Paste, atau pakai menu opsi")
                    }
                    "Paste" -> paste(file)
                    "Pin ke Favorit", "Lepas dari Favorit" -> toggleFavorite(file)
                }
        }
    }

    /** Menu konteks seperti di docs/referensi/explorer.png: ikon, teks, dan garis antar kelompok. */
    private fun showMenu(items: List<String>, choose: (String) -> Unit) {
        val dialog = AlertDialog.Builder(activity).create()
        val list = LinearLayout(activity).apply {
            orientation = VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        var last = 0
        items.forEach { name ->
            val (glyph, group) = when (name) {
                "Buka" -> "\uEA94" to 1
                "Buka di Tab Baru" -> "\uEA60" to 1
                "Buka dengan..." -> "\uEB14" to 1
                "New File" -> "\uEA7F" to 2
                "New Folder" -> "\uEA80" to 2
                "Rename" -> "\uEA73" to 3
                "Copy" -> "\uEBCC" to 3
                "Cut" -> "\u2702" to 3
                "Paste" -> "\uEAC0" to 3
                "Delete" -> "\uEA81" to 4
                "Reveal in Storage" -> "\uEAF7" to 5
                "Properties" -> "\uEA74" to 6
                else -> "\uEA6A" to 5
            }
            if (last != 0 && group != last) list.addView(View(activity).apply {
                setBackgroundColor(Color.parseColor("#2A2F3A"))
            }, LayoutParams(MATCH_PARENT, 1).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
            last = group
            list.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(12), 0)
                addView(icon(glyph), LayoutParams(dp(36), MATCH_PARENT))
                addView(text(name, 14f), LayoutParams(0, MATCH_PARENT, 1f))
                setOnClickListener {
                    dialog.dismiss()
                    choose(name)
                }
            }, LayoutParams(MATCH_PARENT, dp(38)))
        }
        present(dialog, list)
    }

    private fun openWith(file: File) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileShare.uri(activity, file), FileShare.mime(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Isi yang belum disimpan tidak ikut terbaca aplikasi lain
        if (file in unsaved()) toast("Yang dibuka versi terakhir disimpan")
        runCatching { activity.startActivity(Intent.createChooser(intent, "Buka dengan")) }
            .onFailure { toast("Tidak ada aplikasi yang bisa membuka") }
    }

    private fun inStorage(file: File): Boolean {
        val top = Environment.getExternalStorageDirectory().path
        return file.path == top || file.path.startsWith(top + File.separator)
    }

    /** Membuka folder di pengelola file HP; bila tidak didukung, path disalin. */
    private fun revealInStorage(file: File) {
        val dir = if (file.isDirectory) file else file.parentFile ?: return
        val relative = dir.path.removePrefix(Environment.getExternalStorageDirectory().path).trimStart('/')
        val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$relative")
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        runCatching { activity.startActivity(intent) }.onFailure { copyPath(file) }
    }

    private fun copyPath(file: File) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("path", file.path))
        toast("Path disalin")
    }

    private fun properties(file: File) {
        val kind = if (isLink(file)) "Symlink" else if (file.isDirectory) "Folder" else "File"
        fun message(size: String) =
            "Jenis: $kind\nUkuran: $size\nDiubah: ${date(file)}\nLokasi: ${file.path}"
        val folder = file.isDirectory && !isLink(file)
        val dialog = AlertDialog.Builder(activity).setTitle(file.name)
            .setMessage(message(if (folder) "Menghitung..." else Formatter.formatFileSize(activity, file.length())))
            .setNeutralButton("Salin path") { _, _ -> copyPath(file) }
            .setPositiveButton("Tutup", null)
            .show()
        if (!folder) return
        // Ukuran folder dihitung di latar belakang; symlink tidak diikuti
        thread {
            var total = 0L
            var count = 0
            file.walkTopDown()
                .onEnter { it == file || !isLink(it) }
                .takeWhile { dialog.isShowing }
                .filter { it.isFile && !isLink(it) }
                .forEach {
                    total += it.length()
                    count++
                }
            activity.runOnUiThread {
                dialog.setMessage(message(Formatter.formatFileSize(activity, total) + " ($count file)"))
            }
        }
    }

    private fun create(dir: File, folder: Boolean) = ask(if (folder) "New Folder" else "New File", "") { name ->
        val target = File(dir, name)
        val ok = !target.exists() && runCatching { if (folder) target.mkdir() else target.createNewFile() }.getOrDefault(false)
        if (!ok) toast("Gagal membuat $name")
        expanded.add(dir.path)
        refresh()
    }

    private fun rename(file: File) = ask("Rename", file.name) { name ->
        val target = File(file.parentFile, name)
        if (!beforeChange()) return@ask
        // renameTo menimpa file yang sudah ada, jadi diperiksa dulu
        if (target.exists() || !file.renameTo(target)) toast("Gagal mengganti nama") else moveFavorites(file, target)
        afterChange()
        refresh()
    }

    private fun paste(dir: File) {
        val source = clip ?: return toast("Belum ada yang disalin")
        val move = cut
        if (!Files.exists(source.toPath(), LinkOption.NOFOLLOW_LINKS)) return toast("Sumber sudah tidak ada")
        if (!isLink(source) && source.isDirectory &&
            (dir.canonicalPath + File.separator).startsWith(source.canonicalPath + File.separator)
        ) return toast("Folder tidak bisa ditempel ke dalam dirinya sendiri")
        if (move && source.parentFile == dir) return
        // Tidak pernah menimpa: nama yang bentrok diberi akhiran
        var target = File(dir, source.name)
        var n = 1
        while (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            val ext = if (source.isDirectory || source.name.lastIndexOf('.') <= 0) "" else "." + source.extension
            target = File(dir, source.name.removeSuffix(ext) + " (${n++})" + ext)
        }
        if (!beforeChange()) return
        if (move) clip = null
        thread {
            val ok = runCatching {
                if (!move) copy(source, target)
                else if (!source.renameTo(target)) {
                    // Beda penyimpanan: salin dulu, sumber dihapus hanya bila salinan lengkap
                    copy(source, target)
                    check(delete(source)) { "Sumber tidak terhapus" }
                }
            }.isSuccess
            activity.runOnUiThread {
                if (!ok) toast("Gagal menempel ${source.name}") else if (move) moveFavorites(source, target)
                expanded.add(dir.path)
                afterChange()
                refresh()
            }
        }
    }

    /** Symlink disalin sebagai tautan, tidak diikuti. */
    private fun copy(source: File, target: File) {
        // Atribut (termasuk izin eksekusi) hanya dipertahankan di home; /sdcard tidak mendukungnya
        val options = mutableListOf<CopyOption>(LinkOption.NOFOLLOW_LINKS)
        if (target.path.startsWith(home.path + File.separator)) options.add(StandardCopyOption.COPY_ATTRIBUTES)
        Files.copy(source.toPath(), target.toPath(), *options.toTypedArray())
        if (!isLink(source) && source.isDirectory) {
            val children = source.listFiles() ?: error("Tidak bisa membaca ${source.name}")
            children.forEach { copy(it, File(target, it.name)) }
        }
    }

    private fun isLink(file: File) = Files.isSymbolicLink(file.toPath())

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(activity).setTitle("Hapus ${file.name}?")
            .setMessage("Tindakan ini tidak bisa dibatalkan.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Delete") { _, _ ->
                if (!delete(file)) toast("Sebagian gagal dihapus")
                afterChange()
                refresh()
            }.show()
    }

    /** Symlink dihapus sebagai tautan saja, isi tujuannya tidak disentuh. */
    private fun delete(file: File): Boolean {
        if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory) {
            file.listFiles()?.forEach { delete(it) }
        }
        return file.delete()
    }

    private fun ask(title: String, initial: String, done: (String) -> Unit) {
        val input = EditText(activity).apply {
            setText(initial)
            isSingleLine = true
        }
        AlertDialog.Builder(activity).setTitle(title).setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty() || name == "." || name == ".." || '/' in name) toast("Nama tidak sah") else done(name)
            }.show()
    }

    private fun text(value: String, size: Float) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor("#E6E8EE"))
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
    }

    /** Baris bagian bawah: garis pemisah, ikon, judul, dan panah. */
    fun section(glyph: String, title: String, open: Boolean) = LinearLayout(activity).apply {
        orientation = VERTICAL
        addView(View(activity).apply { setBackgroundColor(Color.parseColor("#242833")) }, LayoutParams(MATCH_PARENT, 1))
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(glyph), LayoutParams(dp(40), MATCH_PARENT))
            addView(text(title, 14f), LayoutParams(0, MATCH_PARENT, 1f))
            addView(icon(if (open) "\uEAB4" else "\uEAB6"), LayoutParams(dp(40), MATCH_PARENT))
        }, LayoutParams(MATCH_PARENT, dp(43)))
    }

    private fun pill(color: String, radius: Int) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun spaced() = LayoutParams(MATCH_PARENT, dp(38)).apply { setMargins(dp(10), 0, dp(10), dp(8)) }

    private fun icon(glyph: String) = text(glyph, 16f).apply {
        typeface = icons
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, 0)
    }

    private fun button(glyph: String, action: () -> Unit) = icon(glyph).apply {
        textSize = 20f
        layoutParams = LayoutParams(dp(32), MATCH_PARENT)
        setOnClickListener { action() }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val STORAGE_REQUEST = 1
        private const val TREE = 0
        private const val COMPACT = 1
        private const val LIST = 2
        private const val GRID = 3
        private val MODES = arrayOf("Tree", "Compact", "List", "Grid")
    }
}
