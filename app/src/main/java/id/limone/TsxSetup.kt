package id.limone

import java.io.File

/**
 * Yang dibutuhkan supaya tag dan atribut TSX disarankan: @types/react dan "jsx" di tsconfig.
 * Sengaja tanpa API Android.
 */
object TsxSetup {
    /** [folder] = folder proyek tempat memasang. */
    class Plan(val folder: File, val needsTypes: Boolean, val needsConfig: Boolean, val configLacksJsx: Boolean)

    private const val CONFIG = "{\n  \"compilerOptions\": {\n    \"jsx\": \"react-jsx\",\n    \"strict\": true\n  }\n}\n"

    fun inspect(file: File, workspace: File): Plan {
        val parent = file.absoluteFile.parentFile ?: workspace
        val inside = parent.path == workspace.path || parent.path.startsWith(workspace.path + "/")
        val chain = generateSequence(parent) { if (inside && it.path != workspace.path) it.parentFile else null }.toList()
        val folder = chain.firstOrNull { File(it, "package.json").isFile || File(it, "tsconfig.json").isFile } ?: parent

        // Modul dan tsconfig dicari ke atas, sama seperti cara TypeScript mencarinya
        val types = generateSequence(folder) { it.parentFile }
            .any { File(it, "node_modules/@types/react/index.d.ts").isFile }
        val configFolder = generateSequence(parent) { it.parentFile }.firstOrNull { File(it, "tsconfig.json").isFile }
        // Proyek Vite menaruh "jsx" di tsconfig.app.json, atau mewarisinya lewat "extends"
        val lacksJsx = configFolder != null && configFolder.listFiles().orEmpty()
            .filter { it.name.startsWith("tsconfig") && it.name.endsWith(".json") }
            .none { config -> runCatching { config.readText() }.getOrDefault("").let { "\"jsx\"" in it || "\"extends\"" in it } }
        return Plan(folder, !types, configFolder == null, lacksJsx)
    }

    /** Tidak pernah menimpa tsconfig yang sudah ada. */
    fun writeConfig(folder: File) {
        val config = File(folder, "tsconfig.json")
        if (!config.exists()) config.writeText(CONFIG)
    }
}
