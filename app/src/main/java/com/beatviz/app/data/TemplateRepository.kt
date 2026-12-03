package com.beatviz.app.data

import android.content.Context
import android.net.Uri
import com.beatviz.app.model.KFont
import com.beatviz.app.model.KImage
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.Template
import com.beatviz.app.model.TemplateJson
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * ব্যবহারকারীর টেমপ্লেট সংরক্ষণ ও আদান-প্রদান।
 *
 * .bvt ফাইল = ZIP:
 *   template.json        — টেমপ্লেট
 *   assets/<name>        — টেমপ্লেটে ব্যবহৃত ছবি (প্রপার্টি মান "asset:<name>")
 */
class TemplateRepository(private val ctx: Context) {
    private val tplDir = File(ctx.filesDir, "templates").apply { mkdirs() }
    private val assetDir = File(ctx.filesDir, "assets").apply { mkdirs() }

    fun loadUserTemplates(): List<Template> =
        (tplDir.listFiles { f -> f.extension == "json" } ?: emptyArray())
            .sortedBy { it.lastModified() }
            .mapNotNull { runCatching { TemplateJson.fromJson(it.readText()) }.getOrNull() }

    fun save(t: Template) {
        File(tplDir, "${t.id}.json").writeText(TemplateJson.toJson(t.copy(builtin = false)))
    }

    fun delete(id: String) {
        File(tplDir, "$id.json").delete()
    }

    /** ছবি অ্যাপের নিজস্ব ফোল্ডারে কপি করে (মূল ফাইল সরে গেলেও টেমপ্লেট ঠিক থাকবে)। */
    fun importImage(uri: Uri): String {
        val out = File(assetDir, UUID.randomUUID().toString() + ".img")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        return out.absolutePath
    }

    fun exportTo(t: Template, uri: Uri) {
        val used = LinkedHashMap<String, String>() // abs path -> entry name
        val layers = t.layers.map { layer ->
            val specs = LayerSpecs.specs[layer.type].orEmpty().filter { it.kind is KImage || it.kind is KFont }
            var props = layer.props
            for (sp in specs) {
                val path = layer.props[sp.key] ?: continue
                if (path.isEmpty() || !File(path).exists()) continue
                val name = used.getOrPut(path) { "${used.size}_${File(path).name}" }
                props = props + (sp.key to "asset:$name")
            }
            layer.copy(props = props)
        }
        val json = TemplateJson.toJson(t.copy(layers = layers, builtin = false))
        ctx.contentResolver.openOutputStream(uri)!!.use { os ->
            ZipOutputStream(os).use { zip ->
                zip.putNextEntry(ZipEntry("template.json"))
                zip.write(json.toByteArray())
                zip.closeEntry()
                for ((path, name) in used) {
                    zip.putNextEntry(ZipEntry("assets/$name"))
                    File(path).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** ইম্পোর্টারের জন্য: বাইট অ্যাপের নিজস্ব ফোল্ডারে লিখে পাথ ফেরত দেয়। */
    fun writeAsset(bytes: ByteArray): String {
        val out = File(assetDir, UUID.randomUUID().toString() + ".img")
        out.writeBytes(bytes)
        return out.absolutePath
    }

    /**
     * নেটিভ টেমপ্লেট (template.json + assets) ইম্পোর্ট; নতুন আইডি দিয়ে সংরক্ষণ করে ফেরত দেয়।
     * [files] = ফাইলের নাম (শুধু leaf) → বাইট। প্রপার্টি মান "asset:<নাম>" হলে ফাইলটি অ্যাপের ফোল্ডারে বসে।
     */
    fun importNative(json: String, files: Map<String, ByteArray>): Template {
        val parsed = TemplateJson.fromJson(json)
        val newId = UUID.randomUUID().toString()
        val written = HashMap<String, String>()
        val layers = parsed.layers.map { layer ->
            val props = layer.props.mapValues { (_, v) ->
                if (v.startsWith("asset:")) {
                    val name = File(v.removePrefix("asset:")).name
                    written.getOrPut(name) {
                        val out = File(assetDir, "${newId}_$name")
                        out.writeBytes(files[name] ?: ByteArray(0))
                        out.absolutePath
                    }
                } else v
            }
            layer.copy(props = props)
        }
        val t = parsed.copy(id = newId, layers = layers, builtin = false)
        save(t)
        return t
    }
}
