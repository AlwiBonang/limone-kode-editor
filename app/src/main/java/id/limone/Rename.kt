package id.limone

import io.github.rosemoe.sora.text.Content
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import java.io.File
import java.net.URI

/** Mengolah jawaban rename dari server bahasa. */
object Rename {
    fun changes(edit: WorkspaceEdit): Map<File, List<TextEdit>> {
        val result = LinkedHashMap<File, MutableList<TextEdit>>()
        fun add(uri: String, items: List<Any?>) {
            val list = result.getOrPut(File(URI(uri))) { mutableListOf() }
            // Jenis isi daftar berbeda antarversi lsp4j
            items.forEach { item ->
                ((item as? Either<*, *>)?.left ?: item).let { if (it is TextEdit) list.add(it) }
            }
        }
        edit.changes?.forEach { (uri, items) -> add(uri, items) }
        edit.documentChanges?.forEach { change ->
            if (change.isLeft) add(change.left.textDocument.uri, change.left.edits)
        }
        return result.filterValues { it.isNotEmpty() }
    }

    /** Diterapkan dari belakang supaya posisi yang di depan tidak bergeser. */
    fun apply(content: Content, edits: List<TextEdit>) {
        content.beginBatchEdit()
        try {
            edits.sortedWith(
                compareByDescending<TextEdit> { it.range.start.line }.thenByDescending { it.range.start.character }
            ).forEach {
                content.replace(
                    it.range.start.line, it.range.start.character,
                    it.range.end.line, it.range.end.character, it.newText
                )
            }
        } finally {
            content.endBatchEdit()
        }
    }
}
