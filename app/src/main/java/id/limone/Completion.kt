package id.limone

import android.util.Log
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.completion.CompletionItem
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.lsp.client.languageserver.requestmanager.RequestManager
import io.github.rosemoe.sora.lsp.editor.LspEditor
import io.github.rosemoe.sora.lsp.editor.LspEventManager
import io.github.rosemoe.sora.lsp.editor.LspProject
import io.github.rosemoe.sora.lsp.editor.completion.LspCompletionItem
import io.github.rosemoe.sora.lsp.events.AsyncEventListener
import io.github.rosemoe.sora.lsp.events.EventContext
import io.github.rosemoe.sora.lsp.events.EventType
import io.github.rosemoe.sora.lsp.events.completion.CompletionEvent
import io.github.rosemoe.sora.lsp.events.completion.completion
import io.github.rosemoe.sora.lsp.events.getByClass
import io.github.rosemoe.sora.lsp.utils.createCompletionParams
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.future.await
import org.eclipse.lsp4j.CompletionContext
import org.eclipse.lsp4j.CompletionItemTag
import org.eclipse.lsp4j.CompletionTriggerKind
import org.eclipse.lsp4j.Position
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import org.eclipse.lsp4j.CompletionItem as LspItem

/**
 * Pengganti CompletionEvent bawaan sora: server ditanya sekali per kata, huruf berikutnya disaring
 * di HP (seperti VS Code). Penyaringan dan pengurutan tetap dikerjakan LspLanguage.
 */
class CompletionCache : AsyncEventListener() {
    override val eventName = EventType.completion

    private class Reply(val items: List<LspItem>, val incomplete: Boolean)

    /** Jawaban satu server. Disimpan per server: Emmet harus ditanya tiap huruf, TypeScript tidak. */
    private class Slot(
        val server: RequestManager,
        /** Kolom yang dipakai textEdit saat ini. */
        var column: Int,
        val reply: CompletableFuture<Reply>
    ) {
        val created = System.currentTimeMillis()

        fun usable(): Boolean {
            if (!reply.isDone) return System.currentTimeMillis() - created < 8_000
            if (reply.isCompletedExceptionally) return false
            val value = reply.getNow(null) ?: return false
            // Daftar kosong bisa berarti proyek masih dimuat; daftar tidak lengkap harus diminta ulang
            return !value.incomplete && value.items.isNotEmpty()
        }
    }

    private class Entry(
        val uri: String,
        val line: Int,
        val start: Int,
        /** Teks baris di depan kata; berubah berarti konteksnya lain. */
        val head: String
    ) {
        val slots = ArrayList<Slot>()
    }

    /** Server asal tiap item, supaya resolve (auto import) dikirim ke server yang benar. */
    private val owners = Collections.synchronizedMap(IdentityHashMap<LspItem, RequestManager>())

    fun ownerOf(item: LspItem): RequestManager? = owners[item]

    @Volatile
    private var entry: Entry? = null

    @Volatile
    private var line = -1

    @Volatile
    private var column = 0

    @Volatile
    private var wordLength = 0

    /** Gantikan pendengar bawaan. Dipanggil sebelum dokumen pertama dibuat. */
    fun install(project: LspProject) {
        project.init()
        project.eventEmitter.removeListener(CompletionEvent::class.java)
        project.eventEmitter.addListener(this)
    }

    fun clear() {
        entry = null
        owners.clear()
    }

    /** Perubahan di luar kata yang sedang diketik membuat hasil lama tidak berlaku. */
    fun onEdit(event: ContentChangeEvent) {
        val current = entry ?: return
        if (event.action == ContentChangeEvent.ACTION_SET_NEW_TEXT ||
            event.changeStart.line != current.line || event.changeEnd.line != current.line ||
            event.changeStart.column < current.start
        ) entry = null
    }

    /** Panjang awalan satu item: mengikuti range textEdit bila ada, selain itu panjang kata. */
    fun prefixFor(item: LspItem): Int {
        val edit = item.textEdit
        val start = when {
            edit == null -> null
            edit.isLeft -> edit.left.range.start
            else -> edit.right.insert.start
        }
        return if (start != null && start.line == line && start.character <= column) column - start.character else wordLength
    }

    override suspend fun doHandleAsync(context: EventContext) {
        val editor = context.get<LspEditor>("lsp-editor")
        val position = context.getByClass<CharPosition>() ?: return
        val text = editor.editor?.text ?: return
        if (position.line >= text.lineCount) return
        val source = text.getLine(position.line).toString()
        if (position.column > source.length) return

        var start = position.column
        while (start > 0 && isWord(source[start - 1])) start--
        val length = position.column - start
        val uri = editor.uri.path
        // Seperti VS Code: tanpa huruf, saran hanya muncul setelah karakter pemicu
        val before = if (start > 0) source[start - 1] else ' '
        // Di CSS, ':' juga pemicu supaya nilai properti langsung muncul
        val css = uri.substringAfterLast('.').lowercase() in STYLES
        // Di daftar kelas Tailwind, "-" dan ":" juga memunculkan saran, dan angka boleh di depan
        val classes = ClassContext.matches(source.substring(0, position.column))
        if (length == 0 && before !in TRIGGERS && !(css && before == ':') &&
            !(classes && before in ClassContext.TRIGGERS)
        ) return
        if (!classes && length > 0 && source[start].isDigit()) return

        val head = source.substring(0, start)
        // Di daftar kelas hanya Tailwind yang ditanya, supaya tidak menunggu TypeScript
        val all = editor.requestManagers
        val servers = all.filter { classes && isTailwind(it) }.ifEmpty { all }
        val used = synchronized(this) {
            val current = entry?.takeIf { it.uri == uri && it.line == position.line && it.head == head }
                ?: Entry(uri, position.line, start, head).also { entry = it }
            servers.map { server ->
                current.slots.firstOrNull { it.server === server && it.usable() }
                    ?: Slot(server, position.column, request(editor, server, position, length, before)).also { slot ->
                        current.slots.removeAll { it.server === server }
                        current.slots.add(slot)
                    }
            }
        }

        val items = ArrayList<LspItem>()
        val from = IdentityHashMap<LspItem, RequestManager>()
        for (slot in used) {
            val reply = try {
                // Salinan future: pembatalan satu ketikan tidak membatalkan permintaan yang dipakai bersama
                slot.reply.thenApply { it }.await()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Satu server gagal tidak menghilangkan saran server lain
                Log.w("Completion", "Permintaan completion gagal", error)
                continue
            }
            synchronized(slot) {
                val shift = position.column - slot.column
                if (shift != 0) reply.items.forEach { moveEnd(it, position.line, shift) }
                slot.column = position.column
            }
            reply.items.forEach { from[it] = slot.server }
            items.addAll(reply.items)
        }
        line = position.line
        column = position.column
        wordLength = length
        val best = Suggest.top(
            items,
            text = { it.filterText ?: it.label },
            prefix = { source.substring((position.column - prefixFor(it)).coerceIn(0, position.column), position.column) },
            sort = { it.sortText ?: it.label }
        )
        // Hanya asal item yang ditampilkan yang disimpan, supaya memori tidak terus bertambah
        synchronized(owners) {
            if (owners.size > 60) owners.clear()
            best.forEach { item -> from[item]?.let { owners[item] = it } }
        }
        context.put("completion-items", best)
    }

    private fun isTailwind(server: RequestManager): Boolean {
        val triggers = server.capabilities?.completionProvider?.triggerCharacters ?: return false
        return "-" in triggers && "[" in triggers
    }

    private fun request(
        editor: LspEditor, server: RequestManager, position: CharPosition, length: Int, before: Char
    ): CompletableFuture<Reply> {
        // TypeScript menolak pemicu yang tidak didaftarkannya, jadi "-" dan spasi dikirim sebagai Invoked
        val triggered = length == 0 && (before in TRIGGERS || before == ':')
        val params = editor.uri.createCompletionParams(Position(position.line, position.column), CompletionContext())
        params.context = if (triggered) {
            CompletionContext(CompletionTriggerKind.TriggerCharacter, before.toString())
        } else {
            CompletionContext(CompletionTriggerKind.Invoked)
        }
        val future = server.completion(params)
            ?: return CompletableFuture.completedFuture(Reply(emptyList(), true))
        return future.thenApply { result ->
            when {
                result == null -> Reply(emptyList(), true)
                result.isLeft -> Reply(result.left, false)
                else -> Reply(result.right.items, result.right.isIncomplete)
            }
        }
    }

    /** textEdit dibuat untuk posisi kursor saat diminta; ujungnya digeser ke kursor sekarang. */
    private fun moveEnd(item: LspItem, line: Int, shift: Int) {
        val edit = item.textEdit ?: return
        val ranges = if (edit.isLeft) listOf(edit.left.range) else listOf(edit.right.insert, edit.right.replace)
        // Insert dan replace bisa berbagi objek Position, jadi selalu diganti, bukan diubah
        ranges.forEach { range ->
            if (range.end.line == line) range.end = Position(line, (range.end.character + shift).coerceAtLeast(0))
        }
    }

    override fun onException(context: EventContext, exception: Exception) {
        if (exception is CancellationException) throw exception
        entry = null
        Log.w("Completion", "Permintaan completion gagal", exception)
    }

    private fun isWord(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'

    private companion object {
        val STYLES = setOf("css", "scss", "less")
        const val TRIGGERS = ".\"'`/@<#"
    }
}

/**
 * Item ringan untuk daftar saran. LspCompletionItem (yang membuat ikon dan mengurai warna)
 * baru dibuat saat item dipilih.
 */
class LimoneItem(
    val source: LspItem,
    private val events: LspEventManager,
    prefix: Int
) : CompletionItem(source.label) {
    init {
        prefixLength = prefix
        kind = source.kind?.let { wanted -> CompletionItemKind.entries.firstOrNull { it.name == wanted.name } }
            ?: CompletionItemKind.Text
        sortText = source.sortText
        filterText = source.filterText
        desc = source.labelDetails?.description ?: source.detail ?: ""
        deprecated = source.tags?.contains(CompletionItemTag.Deprecated) == true
    }

    override fun performCompletion(editor: CodeEditor, text: Content, position: CharPosition) {
        LspCompletionItem(source, events, prefixLength).performCompletion(editor, text, position)
    }

    override fun performCompletion(editor: CodeEditor, text: Content, line: Int, column: Int) = Unit
}
