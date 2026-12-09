package com.personal.voiceanswer

import android.content.Context
import android.content.res.AssetManager
import java.io.File

/**
 * Vosk needs the model as real files, so the bundled model is copied from the APK's assets
 * into internal storage once per language (and again after an app update).
 */
object ModelManager {

    private fun dir(c: Context, l: Lang) = File(c.filesDir, "models/${l.code}")
    private fun marker(c: Context, l: Lang) = File(dir(c, l), ".ready")

    private fun stamp(c: Context): String {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        return "${pi.lastUpdateTime}"
    }

    fun isBundled(c: Context, l: Lang): Boolean =
        !c.assets.list("models/${l.code}").isNullOrEmpty()

    fun isReady(c: Context, l: Lang): Boolean =
        marker(c, l).let { it.exists() && it.readText() == stamp(c) }

    /** Returns the unpacked model directory, unpacking first if needed. Blocking; call off the main thread. */
    @Synchronized
    fun ensure(c: Context, l: Lang): File {
        val d = dir(c, l)
        if (isReady(c, l)) return d
        if (!isBundled(c, l)) throw IllegalStateException("No ${l.label} model bundled in this APK")
        EventLog.add(c, "Unpacking ${l.label} speech model…")
        d.deleteRecursively()
        copyAssetDir(c.assets, "models/${l.code}", d)
        marker(c, l).writeText(stamp(c))
        // Free space taken by other languages' models
        Lang.entries.filter { it != l }.forEach { dir(c, it).deleteRecursively() }
        EventLog.add(c, "${l.label} model ready")
        return d
    }

    private fun copyAssetDir(am: AssetManager, path: String, dest: File) {
        val children = am.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            am.open(path).use { input -> dest.outputStream().use { input.copyTo(it, 64 * 1024) } }
            return
        }
        dest.mkdirs()
        for (child in children) copyAssetDir(am, "$path/$child", File(dest, child))
    }

    private val vocabCache = HashMap<Lang, Set<String>>()

    /** Loads the model's word list (graph/words.txt) if present. Null means "cannot check". */
    @Synchronized
    private fun vocabulary(c: Context, l: Lang): Set<String>? {
        vocabCache[l]?.let { return it }
        val f = File(ensure(c, l), "graph/words.txt")
        if (!f.exists()) return null
        val words = HashSet<String>(200_000)
        f.forEachLine { line -> line.substringBefore(' ').takeIf { it.isNotEmpty() }?.let(words::add) }
        vocabCache[l] = words
        return words
    }

    /** Words in [phrase] the recognizer cannot produce. Empty list = phrase is usable. */
    fun missingWords(c: Context, l: Lang, phrase: String): List<String> {
        val vocab = vocabulary(c, l) ?: return emptyList()
        return normalizePhrase(phrase).split(' ').filter { it.isNotEmpty() && it !in vocab }
    }
}
