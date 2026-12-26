package id.limone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/** Semua pilihan yang disimpan di HP. */
object Prefs {
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun flag(context: Context, key: String, default: Boolean = false) = prefs(context).getBoolean(key, default)
    fun number(context: Context, key: String, default: Int) = prefs(context).getInt(key, default)
    fun set(context: Context, key: String, value: Boolean) = prefs(context).edit().putBoolean(key, value).apply()
    fun text(context: Context, key: String, default: String) = prefs(context).getString(key, default) ?: default
    fun set(context: Context, key: String, value: String) = prefs(context).edit().putString(key, value).apply()
    fun set(context: Context, key: String, value: Int) = prefs(context).edit().putInt(key, value).apply()

    fun shortcuts(context: Context): List<Shortcut> {
        val saved = text(context, "shortcuts", "")
        if (saved.isNotEmpty()) return Shortcut.decode(saved)
        // Pilihan versi lama: label dipisah spasi
        val old = text(context, "keys", "")
        if (old.isEmpty()) return Shortcut.DEFAULTS
        return old.split(Regex("\\s+")).filter { it.isNotEmpty() }.map(Shortcut.Companion::of)
    }

    fun keyRows(context: Context) = number(context, "keyRows", 2).coerceIn(0, 2)
}

/** Halaman Settings dan turunannya, mengikuti docs/referensi/pengaturan.png dan preview-tema-font.png. */
class SettingsPage(
    private val activity: Activity,
    icons: Typeface,
    private val lsp: Lsp,
    /** Menerapkan font, ukuran, tab size, word wrap, dan tombol pintasan. */
    private val applyEditor: () -> Unit,
    private val applyTheme: () -> Unit,
    private val iconsChanged: () -> Unit,
    private val restart: () -> Unit,
    private val install: (String) -> Unit,
    /** Membuka pemilih file sistem. */
    private val pick: ((Uri) -> Unit) -> Unit
) : LinearLayout(activity) {
    private class Screen(val title: String, val render: (LinearLayout) -> Unit, val search: Boolean = false)

    private val ui = Ui(activity, icons)
    private val heading = ui.text("", 19f).apply { typeface = Typeface.DEFAULT_BOLD }
    private val searchBox: LinearLayout
    private val search = EditText(activity)
    private val body = LinearLayout(activity).apply {
        orientation = VERTICAL
        setPadding(0, 0, 0, ui.dp(24))
    }
    private val scroll = ScrollView(activity).apply { addView(body) }
    private val stack = mutableListOf<Screen>()

    init {
        orientation = VERTICAL
        setBackgroundColor(ui.color(Ui.BG))
        isClickable = true
        visibility = View.GONE
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.icon("\uEA9B", 20f, Ui.FG).apply {
                contentDescription = "Kembali"
                setOnClickListener { back() }
            }, LayoutParams(ui.dp(48), ui.dp(55)))
            addView(heading, LayoutParams(0, WRAP_CONTENT, 1f))
        })
        search.apply {
            hint = "Cari pengaturan"
            textSize = 14f
            isSingleLine = true
            background = null
            setPadding(0, 0, 0, 0)
            setTextColor(ui.color(Ui.FG))
            setHintTextColor(ui.color(Ui.MUTED))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = render()
            })
        }
        searchBox = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.round(Ui.INPUT, 20)
            addView(ui.icon("\uEA6D"), LayoutParams(ui.dp(48), ui.dp(40)))
            addView(search, LayoutParams(0, ui.dp(40), 1f))
        }
        addView(searchBox, LayoutParams(MATCH_PARENT, ui.dp(40)).apply { setMargins(ui.dp(16), 0, ui.dp(16), 0) })
        addView(scroll, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    fun open() {
        visibility = View.VISIBLE
        stack.clear()
        search.setText("")
        push(Screen("Settings", ::main, search = true))
    }

    /** Kembali satu halaman; false bila Settings memang tidak terbuka. */
    fun back(): Boolean {
        if (visibility != View.VISIBLE) return false
        if (stack.size <= 1) {
            visibility = View.GONE
            return true
        }
        stack.removeAt(stack.lastIndex)
        render()
        scroll.scrollTo(0, 0)
        return true
    }

    private fun push(screen: Screen) {
        stack.add(screen)
        render()
        scroll.scrollTo(0, 0)
    }

    fun render() {
        val screen = stack.lastOrNull() ?: return
        heading.text = screen.title
        searchBox.visibility = if (screen.search) View.VISIBLE else View.GONE
        body.removeAllViews()
        screen.render(body)
    }

    // ---- Halaman utama ----

    private class Item(val name: String, val view: View)

    private fun item(name: String, detail: String? = null, control: View? = null, click: (() -> Unit)? = null) =
        Item(name, ui.row(name, detail, control, click))

    private fun section(into: LinearLayout, title: String, items: List<Item>) {
        val query = search.text.toString().trim()
        val shown = items.filter { it.name.contains(query, true) || title.contains(query, true) }
        if (shown.isEmpty()) return
        into.addView(ui.title(title))
        into.addView(ui.card(shown.map { it.view }))
    }

    private fun flag(key: String, default: Boolean, changed: () -> Unit = {}) =
        ui.toggle(Prefs.flag(activity, key, default)) {
            Prefs.set(activity, key, it)
            changed()
        }

    private fun main(into: LinearLayout) {
        val keys = if (Prefs.keyRows(activity) == 0) "Disembunyikan" else "${Prefs.shortcuts(activity).size} tombol"
        section(into, "Editor", listOf(
            item("Ukuran font", control = ui.stepper(Prefs.number(activity, "fontSize", 14), 8, 32) {
                Prefs.set(activity, "fontSize", it)
                applyEditor()
            }),
            item("Font", control = ui.value(Appearance.fontName(activity))) { fontScreen() },
            item("Tab size", control = ui.value("${Prefs.number(activity, "tabSize", 4)}")) { chooseTab() },
            item("Word wrap", control = flag("wordWrap", false, applyEditor)),
            item("Garis indentasi", control = flag("indentGuides", false, applyEditor)),
            item("Simpan otomatis", control = flag("autoSave", false)),
            item("Format saat simpan", control = flag("formatOnSave", false)),
            item("Tombol pintasan", control = ui.value(keys)) { push(Screen("Tombol pintasan", ::keys)) }
        ))
        section(into, "Tampilan", listOf(
            item("Tema warna", control = ui.value(Appearance.themeName(activity))) { themeScreen() },
            item("Tema ikon file", control = ui.value(Appearance.iconThemeName(activity))) { iconScreen() },
            item("Impor tema ikon", "File .vsix atau .zip", ui.value("")) { importIcons() }
        ))
        val servers = lsp.servers().map { server ->
            val control = if (server.installed) ui.icon("\uEA7C").apply {
                minimumWidth = ui.dp(32)
                minimumHeight = ui.dp(40)
                contentDescription = "Menu ${server.name}"
                setOnClickListener { serverMenu(server) }
            } else ui.button("Pasang", true, 71) { install(server.name) }
            val status = when {
                server.active -> "Aktif"
                server.installed -> "Siap"
                else -> "Belum terpasang"
            }
            item(server.name, status, control)
        }
        section(into, "Language server", listOf(item("Autocomplete LSP", control = flag("lsp", true) {
            restart()
            post { render() }
        })) + servers + Item("Tambah server", ui.link("Tambah server", null) { push(Screen("Tambah server", ::addServer)) }))
        section(into, "Terminal", listOf(
            item("Ukuran font", control = ui.stepper(Prefs.number(activity, "termFont", 12), 8, 28) {
                Prefs.set(activity, "termFont", it)
            }),
            item("Tombol tambahan", control = flag("termKeys", true))
        ))
        section(into, "Tentang", listOf(item("Versi, lisensi, atribusi", control = ui.value("")) {
            push(Screen("Tentang", ::about))
        }))
    }

    /** Dialog pilihan bergaya kartu gelap. */
    private fun choices(title: String, items: List<String>, choose: (Int) -> Unit) {
        AlertDialog.Builder(activity).setTitle(title)
            .setItems(items.toTypedArray()) { _, i -> choose(i) }.show()
    }

    private fun chooseTab() {
        val sizes = listOf(2, 4, 8)
        val now = Prefs.number(activity, "tabSize", 4)
        choices("Tab size", sizes.map { if (it == now) "$it  \u2713" else "$it" }) {
            Prefs.set(activity, "tabSize", sizes[it])
            applyEditor()
            render()
        }
    }

    // ---- Tema warna dan font: preview, lalu Terapkan atau Batal ----

    private fun themeData(id: String) = runCatching { ThemeData.parse(Appearance.themeText(activity, id)) }
        .getOrElse { Appearance.theme(activity) }

    private fun themeScreen() {
        var selected = Appearance.themeId(activity)
        push(Screen("Tema warna", { into ->
            val face = Appearance.font(activity)
            val show = preview(into)
            show(themeData(selected), face)
            into.addView(ui.title("Pilihan"))
            choiceList(into, Appearance.themes(activity), selected,
                face = { Typeface.DEFAULT },
                dots = { runCatching { themeData(it).dots() }.getOrDefault(emptyList()) },
                removable = { it.startsWith("user:") },
                remove = {
                    Appearance.deleteTheme(activity, it)
                    if (selected == it) selected = "darkplus"
                    applyTheme()
                    render()
                }
            ) {
                selected = it
                show(themeData(it), face)
            }
            into.addView(ui.title("Impor"))
            into.addView(ui.card(listOf(ui.link("Impor tema VS Code", "File .vsix atau .json") {
                importFile("Mengimpor tema...", { file, name -> Appearance.importTheme(activity, file, name) }) {
                    selected = it.first()
                    render()
                }
            })))
            actions(into) {
                Prefs.set(activity, "theme", selected)
                Appearance.forgetTheme()
                applyTheme()
                true
            }
        }))
    }

    private fun fontScreen() {
        var selected = Appearance.fontId(activity)
        push(Screen("Font", { into ->
            val theme = Appearance.theme(activity)
            val show = preview(into)
            show(theme, Appearance.font(activity, selected))
            into.addView(ui.title("Pilihan"))
            choiceList(into, Appearance.fonts(activity), selected,
                face = { Appearance.font(activity, it) },
                dots = { emptyList() },
                removable = { it.startsWith("file:") },
                remove = {
                    Appearance.deleteFont(activity, it)
                    if (selected == it) selected = "jetbrains"
                    applyEditor()
                    render()
                }
            ) {
                selected = it
                show(theme, Appearance.font(activity, it))
            }
            into.addView(ui.title("Impor"))
            into.addView(ui.card(listOf(ui.link("Impor font", "File .ttf atau .otf") {
                importFile("Mengimpor font...", { file, name -> Appearance.importFont(activity, file, name) }) {
                    selected = it
                    render()
                }
            })))
            actions(into) {
                Prefs.set(activity, "fontId", selected)
                applyEditor()
                true
            }
        }))
    }

    /**
     * Daftar pilihan: nama, titik warna, dan centang. Memilih hanya mengubah sorotan baris, halaman tidak
     * dibangun ulang supaya tidak berkedip. Tekan lama untuk menghapus hasil impor.
     */
    private fun choiceList(
        into: LinearLayout, choices: List<Appearance.Choice>, initial: String,
        face: (String) -> Typeface, dots: (String) -> List<String>,
        removable: (String) -> Boolean, remove: (String) -> Unit, choose: (String) -> Unit
    ) {
        val marks = mutableListOf<(String) -> Unit>()
        into.addView(ui.card(choices.map { choice ->
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(46)
                setPadding(ui.dp(14), 0, ui.dp(10), 0)
            }
            row.addView(ui.text(choice.name).apply { typeface = face(choice.id) }, LayoutParams(0, WRAP_CONTENT, 1f))
            dots(choice.id).forEach { dot ->
                row.addView(View(activity).apply {
                    background = ui.round("#000000", 7).apply { setColor(ThemeData.argb(dot)) }
                }, LayoutParams(ui.dp(14), ui.dp(14)).apply { marginStart = ui.dp(5) })
            }
            val check = ui.icon("", 18f, Ui.ACCENT)
            row.addView(check, LayoutParams(ui.dp(24), ui.dp(24)))
            val mark = { id: String ->
                val chosen = id == choice.id
                row.setBackgroundColor(ui.color(if (chosen) Ui.SELECTED else Ui.CARD))
                check.text = if (chosen) "\uEAB2" else ""
            }
            mark(initial)
            marks.add(mark)
            row.setOnClickListener {
                marks.forEach { it(choice.id) }
                choose(choice.id)
            }
            if (removable(choice.id)) row.setOnLongClickListener {
                AlertDialog.Builder(activity).setTitle("Hapus ${choice.name}?")
                    .setPositiveButton("Hapus") { _, _ -> remove(choice.id) }
                    .setNegativeButton("Batal", null).show()
                true
            }
            row
        }))
    }

    private fun actions(into: LinearLayout, commit: () -> Boolean) {
        into.addView(LinearLayout(activity).apply {
            gravity = Gravity.END
            setPadding(0, ui.dp(18), ui.dp(14), 0)
            addView(ui.button("Batal", false, 58) { back() })
            addView(ui.button("Terapkan", true, 81) {
                if (commit()) back()
            }.apply { (layoutParams as LayoutParams).marginStart = ui.dp(10) })
        })
    }

    /** Memasang kotak preview dan mengembalikan fungsi untuk mengganti isinya di tempat. */
    private fun preview(into: LinearLayout): (ThemeData, Typeface) -> Unit {
        val view = ui.text("", 13f).apply {
            gravity = Gravity.START
            minHeight = ui.dp(185)
            setPadding(ui.dp(15), ui.dp(15), ui.dp(15), ui.dp(15))
        }
        into.addView(ui.title("Preview"))
        into.addView(view, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(ui.dp(12), 0, ui.dp(12), 0) })
        return { theme, face ->
            view.typeface = face
            // Jarak baris 22dp seperti acuan; dipasang langsung supaya tidak melompat setelah tampil
            view.setLineSpacing(ui.dp(22) - view.paint.getFontMetrics(null), 1f)
            view.background = ui.round("#000000", 12).apply {
                setColor(ThemeData.argb(theme.background))
                setStroke(ui.dp(1), ui.color(Ui.LINE))
            }
            view.text = sample(theme)
        }
    }

    private fun sample(theme: ThemeData): CharSequence {
        val code = SpannableStringBuilder()
        fun add(text: String, color: String) {
            val start = code.length
            code.append(text)
            code.setSpan(ForegroundColorSpan(ThemeData.argb(color)), start, code.length, 0)
        }
        val plain = theme.foreground
        val keyword = theme.tokenOr("keyword.control", "keyword")
        val punctuation = theme.tokenOr("punctuation.definition.tag")
        val tag = theme.tokenOr("entity.name.tag")
        // Warna pasangan kurung bawaan VS Code
        val outer = if (theme.dark) "#FFD700" else "#0431FA"
        val inner = if (theme.dark) "#DA70D6" else "#319331"
        add("export ", keyword)
        add("function ", theme.tokenOr("storage.type.function", "storage.type", "storage"))
        add("App", theme.tokenOr("entity.name.function"))
        add("() {", outer)
        add("\n  return ", keyword)
        add("(", inner)
        add("\n    <", punctuation)
        add("h1 ", tag)
        add("className", theme.tokenOr("entity.other.attribute-name"))
        add("=", theme.tokenOr("keyword.operator.assignment", "keyword.operator"))
        add("\"text-xl\"", theme.tokenOr("string"))
        add(">", punctuation)
        add("\n      Limone 0O 1lI => !=", plain)
        add("\n    </", punctuation)
        add("h1", tag)
        add(">", punctuation)
        add("\n  )", inner)
        add("\n}", outer)
        return code
    }

    // ---- Impor file ----

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private fun displayName(uri: Uri): String {
        val name = runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        return (name ?: uri.lastPathSegment ?: "impor").substringAfterLast('/')
    }

    /** Menyalin file pilihan ke cache lalu memprosesnya di belakang. */
    private fun <T> importFile(busy: String, work: (File, String) -> T, done: (T) -> Unit) = pick { uri ->
        toast(busy)
        thread {
            val result = runCatching {
                val name = displayName(uri)
                val temp = File(activity.cacheDir, "impor.tmp")
                activity.contentResolver.openInputStream(uri)!!.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= 60L * 1024 * 1024) { "File terlalu besar" }
                            output.write(buffer, 0, n)
                        }
                    }
                }
                try {
                    work(temp, name)
                } finally {
                    temp.delete()
                }
            }
            activity.runOnUiThread {
                result.onSuccess(done).onFailure { toast("Gagal impor: ${it.message}") }
            }
        }
    }

    // ---- Tema ikon file ----

    private fun importIcons() = importFile("Mengimpor tema ikon...", { file, name ->
        Appearance.importIcons(activity, file, name)
    }) {
        Prefs.set(activity, "iconTheme", it)
        iconsChanged()
        toast("Tema ikon $it dipakai")
        render()
    }

    private fun iconScreen() {
        var selected = Appearance.iconThemeId(activity)
        push(Screen("Tema ikon file", { into ->
            val samples = listOf("src" to true, "App.tsx" to false, "index.html" to false, "package.json" to false)
            val slots = samples.map { LinearLayout(activity).apply { gravity = Gravity.CENTER } }
            fun show() = samples.forEachIndexed { index, (name, directory) ->
                slots[index].removeAllViews()
                slots[index].addView(
                    Appearance.iconView(activity, name, directory, themeId = selected) ?: defaultIcon(name, directory)
                )
            }
            show()
            into.addView(ui.title("Preview"))
            into.addView(ui.card(samples.mapIndexed { index, (name, _) ->
                LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(14), 0, ui.dp(14), 0)
                    addView(slots[index], LayoutParams(ui.dp(22), ui.dp(34)))
                    addView(ui.text(name).apply { setPadding(ui.dp(8), 0, 0, 0) })
                }
            }))
            into.addView(ui.title("Pilihan"))
            choiceList(into, Appearance.iconThemes(activity), selected,
                face = { Typeface.DEFAULT },
                dots = { emptyList() },
                removable = { it.isNotEmpty() },
                remove = {
                    Appearance.deleteIcons(activity, it)
                    if (selected == it) selected = ""
                    iconsChanged()
                    render()
                }
            ) {
                selected = it
                show()
            }
            into.addView(ui.title("Impor"))
            into.addView(ui.card(listOf(ui.link("Impor tema ikon", "File .vsix atau .zip") {
                importFile("Mengimpor tema ikon...", { file, name -> Appearance.importIcons(activity, file, name) }) {
                    selected = it
                    render()
                }
            })))
            actions(into) {
                Prefs.set(activity, "iconTheme", selected)
                iconsChanged()
                true
            }
        }))
    }

    private fun defaultIcon(name: String, directory: Boolean): View {
        if (directory) return LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            addView(View(activity).apply { setBackgroundResource(R.drawable.ic_folder) }, LayoutParams(ui.dp(19), ui.dp(15)))
        }
        val badge = FileBadge.of(File(name)) ?: return ui.icon("\uEA7B")
        return ui.text(badge.first, 11f).apply {
            setTextColor(badge.second)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
    }

    // ---- Tombol pintasan ----

    private fun saveKeys(list: List<Shortcut>) {
        Prefs.set(activity, "shortcuts", Shortcut.encode(list))
        applyEditor()
        render()
    }

    private fun keys(into: LinearLayout) {
        val rows = Prefs.keyRows(activity)
        val list = Prefs.shortcuts(activity)
        into.addView(ui.title("Tampilan"))
        into.addView(ui.card(listOfNotNull(
            ui.row("Tampilkan tombol", control = ui.toggle(rows > 0) {
                Prefs.set(activity, "keyRows", if (it) 2 else 0)
                applyEditor()
                post { render() }
            }),
            if (rows == 0) null else ui.row("Jumlah baris", control = ui.stepper(rows, 1, 2) {
                Prefs.set(activity, "keyRows", it)
                applyEditor()
            })
        )))
        into.addView(ui.title("Tombol (seret \u2261 untuk mengurutkan)"))
        val views = list.mapIndexed { index, key ->
            val handle = ui.icon("\uEB04", 16f).apply { contentDescription = "Geser ${key.label}" }
            val remove = ui.icon("\uEA76").apply {
                contentDescription = "Hapus ${key.label}"
                setOnClickListener { saveKeys(list.filterIndexed { i, _ -> i != index }) }
            }
            LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(handle, LayoutParams(ui.dp(44), ui.dp(46)))
                addView(ui.text(key.label).apply { typeface = Appearance.font(activity) }, LayoutParams(ui.dp(64), WRAP_CONTENT))
                addView(ui.text("${key.type}: ${key.value}", 12f, Ui.MUTED), LayoutParams(0, WRAP_CONTENT, 1f))
                addView(remove, LayoutParams(ui.dp(44), ui.dp(46)))
                setOnClickListener { editKey(list, index) }
                drag(handle, this, list, index)
            }
        }
        into.addView(ui.card(views + ui.link("Tambah tombol", null) { editKey(list, -1) }))
        into.addView(ui.title("Lainnya"))
        into.addView(ui.card(listOf(ui.row("Kembalikan bawaan") {
            Prefs.set(activity, "keyRows", 2)
            saveKeys(Shortcut.DEFAULTS)
        })))
    }

    /** Baris ikut jari saat ditarik; urutan disimpan ketika dilepas. */
    private fun drag(handle: View, row: View, list: List<Shortcut>, index: Int) {
        var start = 0f
        handle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    start = event.rawY
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    row.alpha = 0.7f
                }
                MotionEvent.ACTION_MOVE -> row.translationY = event.rawY - start
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val moved = Math.round((event.rawY - start) / (row.height + ui.dp(1)))
                    row.alpha = 1f
                    row.translationY = 0f
                    val target = (index + moved).coerceIn(0, list.lastIndex)
                    if (event.actionMasked == MotionEvent.ACTION_UP && target != index) {
                        saveKeys(list.toMutableList().apply { add(target, removeAt(index)) })
                    }
                }
            }
            true
        }
    }

    private fun field(hint: String, value: String) = EditText(activity).apply {
        this.hint = hint
        setText(value)
        isSingleLine = true
        textSize = 14f
        setTextColor(ui.color(Ui.FG))
        setHintTextColor(ui.color(Ui.MUTED))
    }

    private fun editKey(list: List<Shortcut>, index: Int) {
        val old = list.getOrNull(index)
        fun save(key: Shortcut) =
            saveKeys(if (old == null) list + key else list.mapIndexed { i, it -> if (i == index) key else it })
        choices("Jenis aksi", listOf("Sisipkan teks", "Tombol", "Perintah")) { type ->
            when (type) {
                0 -> {
                    val text = field("Teks, mis. () atau =>", old?.takeIf { it.type == Shortcut.TEXT }?.value ?: "")
                    val label = field("Label (boleh kosong)", old?.label ?: "")
                    val box = LinearLayout(activity).apply {
                        orientation = VERTICAL
                        setPadding(ui.dp(20), 0, ui.dp(20), 0)
                        addView(text)
                        addView(label)
                    }
                    AlertDialog.Builder(activity).setTitle("Sisipkan teks").setView(box)
                        .setPositiveButton("Simpan") { _, _ ->
                            val value = text.text.toString()
                            if (value.isNotEmpty()) {
                                save(Shortcut(label.text.toString().trim().ifEmpty { value }, Shortcut.TEXT, value))
                            }
                        }
                        .setNegativeButton("Batal", null).show()
                }
                1 -> choices("Tombol", Shortcut.KEYS) { i ->
                    val name = Shortcut.KEYS[i]
                    val label = mapOf("Kiri" to "\u2190", "Kanan" to "\u2192", "Atas" to "\u2191", "Bawah" to "\u2193")[name] ?: name
                    save(Shortcut(label, Shortcut.KEY, name))
                }
                else -> choices("Perintah", Shortcut.COMMANDS) { i ->
                    save(Shortcut(Shortcut.COMMANDS[i], Shortcut.COMMAND, Shortcut.COMMANDS[i]))
                }
            }
        }
    }

    // ---- Language server ----

    private fun serverMenu(server: Lsp.Server) {
        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "Mulai ulang server" to { restart() },
            "Perbarui" to { install(server.name) }
        )
        if (server.name == "TypeScript") {
            val on = Prefs.flag(activity, "semantic", true)
            actions.add("Warna semantik: ${if (on) "aktif" else "nonaktif"}" to {
                Prefs.set(activity, "semantic", !on)
                restart()
            })
        }
        if (server.custom) actions.add("Hapus dari daftar" to {
            lsp.removeServer(server.name)
            restart()
        })
        choices(server.name, actions.map { it.first }) {
            actions[it].second()
            render()
        }
    }

    private fun addServer(into: LinearLayout) {
        val name = field("Nama, mis. Vue", "")
        val npm = field("Paket npm, mis. @vue/language-server", "")
        val command = field("Perintah, mis. vue-language-server", "")
        val args = field("Argumen", "--stdio")
        val extensions = field("Ekstensi file, mis. vue (pisahkan koma)", "")
        val id = field("languageId, mis. vue", "")
        val fields = listOf(
            "Nama" to name, "Paket npm" to npm, "Perintah" to command, "Argumen" to args,
            "Ekstensi" to extensions, "languageId" to id
        )
        fields.forEach { (title, input) ->
            into.addView(ui.title(title))
            into.addView(ui.card(listOf(LinearLayout(activity).apply {
                setPadding(ui.dp(10), 0, ui.dp(10), 0)
                addView(input, LayoutParams(MATCH_PARENT, ui.dp(46)))
            })))
        }
        actions(into) {
            val spec = ServerSpec(
                name.text.toString().trim(), npm.text.toString().trim(), command.text.toString().trim(),
                args.text.toString().trim(),
                extensions.text.toString().lowercase().split(',', ' ').map { it.trim().removePrefix(".") }.filter { it.isNotEmpty() },
                id.text.toString().trim()
            )
            val problem = lsp.addServer(spec)
            // Isian salah: halaman tetap terbuka
            if (problem != null) toast(problem) else restart()
            problem == null
        }
    }

    // ---- Tentang ----

    private fun about(into: LinearLayout) {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        into.addView(ui.title("Versi"))
        into.addView(ui.card(listOf(ui.row("Limone Kode Editor", "Versi $version"))))
        into.addView(ui.title("Lisensi dan atribusi"))
        into.addView(ui.card(listOf(
            "sora-editor" to "LGPL 2.1", "Terminal Termux" to "Apache 2.0", "Codicons, Microsoft" to "CC BY 4.0",
            "JetBrains Mono" to "OFL 1.1", "Ubuntu Mono" to "Ubuntu Font Licence 1.0",
            "Grammar dan tema Dark+ dari VS Code" to "MIT", "Eclipse LSP4J" to "EPL 2.0",
            "AndroidSVG" to "Apache 2.0"
        ).map { (name, license) -> ui.row(name, license) }))
    }
}
