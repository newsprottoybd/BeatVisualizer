package com.beatviz.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.beatviz.app.audio.AudioAnalyzer
import com.beatviz.app.audio.AudioFeatures
import com.beatviz.app.audio.AudioPlayer
import com.beatviz.app.audio.FrameData
import com.beatviz.app.data.BuiltinTemplates
import com.beatviz.app.data.LayerLibrary
import com.beatviz.app.data.LibraryEntry
import com.beatviz.app.data.TemplateImporter
import com.beatviz.app.data.TemplateRepository
import com.beatviz.app.model.FxAnim
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Template
import com.beatviz.app.model.f
import com.beatviz.app.render.ImageCache
import com.beatviz.app.audio.FeatureCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Screen { HOME, PLAYER, EDITOR }

class MainVM(app: Application) : AndroidViewModel(app) {
    private val repo = TemplateRepository(app)
    val player = AudioPlayer(app)
    val images = ImageCache(viewModelScope)
    private val prefs = app.getSharedPreferences("beatviz", Context.MODE_PRIVATE)
    private val library = LayerLibrary(app)
    private val featureCache = FeatureCache(app)
    private var analyzeJob: Job? = null

    /** বিল্ট-ইন টেমপ্লেট; প্রথমটি অ্যাপের ডিফল্ট ("ভয়েস নোট কার্ড")। */
    val builtins: List<Template> = BuiltinTemplates.load(app)

    var screen by mutableStateOf(Screen.HOME)
    var userTemplates by mutableStateOf(repo.loadUserTemplates())
        private set

    /** ব্যবহারকারী যে টেমপ্লেটকে ডিফল্ট করেছেন তার আইডি (না করলে প্রথম বিল্ট-ইন)। */
    var defaultId by mutableStateOf(prefs.getString("default_template", null) ?: builtins.first().id)
        private set

    /** ডিফল্ট টেমপ্লেট — অ্যাপ খুললে এটিই প্রথমে দেখায়/এডিটরে খোলে। */
    val defaultTemplate: Template
        get() = (userTemplates + builtins).firstOrNull { it.id == defaultId } ?: builtins.first()

    /** সেভ করা (ব্যবহারকারীর) লেয়ার — যেকোনো টেমপ্লেটে আবার বসানো যায়। */
    var userLayers by mutableStateOf(library.loadUser())
        private set

    /** লাইব্রেরির সব এন্ট্রি: Music Visualizer – Dot + ১৭টি বিল্ট-ইন ভিজ্যুয়ালাইজার + ব্যবহারকারীর সেভ করা ভিজ্যুয়ালাইজার। */
    val libraryEntries: List<LibraryEntry>
        get() = LayerLibrary.visualizers() + userLayers

    /** বর্তমানে প্লে/এডিট হওয়া টেমপ্লেট (কপি; মূল টেমপ্লেট অক্ষত থাকে যতক্ষণ না সেভ করা হয়)। */
    var working by mutableStateOf(defaultTemplate)
        private set
    var selectedLayerId by mutableStateOf<String?>(null)

    var features by mutableStateOf<AudioFeatures?>(null)
        private set
    var analyzing by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var musicName by mutableStateOf<String?>(null)
        private set
    private var musicUri: Uri? = null
    var message by mutableStateOf<String?>(null)

    // ------------------------------------------------------------ অডিও
    /** গান লোড হয়ে চালানোর উপযোগী (বিশ্লেষণ শেষ না হলেও)। */
    var audioReady by mutableStateOf(false)
        private set

    /**
     * গান বাছাইয়ের সঙ্গে সঙ্গে প্লেয়ারে লোড হয়ে ব্যবহারযোগ্য হয় (▶ চালু)। ভিজ্যুয়ালের জন্য বিশ্লেষণ ব্যাকগ্রাউন্ডে চলে
     * (আগের গানের ক্যাশ থাকলে সঙ্গে সঙ্গে শেষ), শেষ হলেই ভিজ্যুয়াল তালে নাচতে শুরু করে।
     */
    fun pickMusic(uri: Uri, displayName: String? = null) {
        analyzeJob?.cancel()
        player.pause()
        features = null
        audioReady = false
        analyzing = true
        progress = 0f
        musicName = displayName ?: queryName(uri)
        musicUri = uri
        analyzeJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { player.load(uri) }
                audioReady = true
                player.play() // নির্বাচনের সঙ্গে সঙ্গে চালু; ভিজ্যুয়ালের বিশ্লেষণ ব্যাকগ্রাউন্ডে চলে
                val cached = withContext(Dispatchers.IO) { featureCache.load(uri) }
                if (cached != null) {
                    features = cached
                } else {
                    val fresh = AudioAnalyzer.analyze(getApplication(), uri) { progress = it }
                    features = fresh
                    withContext(Dispatchers.IO) { featureCache.save(uri, fresh) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = if (audioReady) "ভিজ্যুয়াল বিশ্লেষণ করা যায়নি (গান চালানো যাবে): ${e.message}"
                else "গান লোড করা যায়নি: ${e.message}"
            } finally {
                analyzing = false
            }
        }
    }

    // ------------------------------------------------------------ ভিডিও এক্সপোর্ট (গ্যালারিতে MP4)
    /** এক্সপোর্ট চলছে? (চলাকালীন UI-তে প্রগ্রেস স্ক্রিন দেখায়) */
    var exporting by mutableStateOf(false)
        private set
    var exportProgress by mutableFloatStateOf(0f)
        private set
    private var exportJob: Job? = null

    /** বর্তমান টেমপ্লেট + গান থেকে MP4 বানিয়ে গ্যালারিতে (Movies/BeatVisualizer) সেভ করে। */
    fun exportVideo() {
        if (exporting) return
        val uri = musicUri
        val feats = features
        if (uri == null || !audioReady) { message = "আগে হোম থেকে গান বাছাই করুন — ভিডিও গানের সাথে তৈরি হয়"; return }
        if (feats == null) { message = "ভিজ্যুয়াল প্রস্তুত হচ্ছে — শেষ হলে (${(progress * 100).toInt()}%) আবার চেষ্টা করুন"; return }
        player.pause()
        val t = LayerSpecs.migrate(working)
        exporting = true
        exportProgress = 0f
        exportJob = viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.Default) {
                    com.beatviz.app.export.VideoExporter.export(getApplication(), t, feats, uri, images) { exportProgress = it }
                }
                message = "✅ ভিডিও গ্যালারিতে সেভ হয়েছে (Movies/BeatVisualizer/${r.name})"
            } catch (e: CancellationException) {
                message = "ভিডিও এক্সপোর্ট বাতিল হয়েছে"
                throw e
            } catch (e: Throwable) {
                message = "ভিডিও এক্সপোর্ট ব্যর্থ: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                exporting = false
            }
        }
    }

    fun cancelExport() { exportJob?.cancel() }

    // গান না থাকলে স্থির ডেমো ফ্রেম (ঘড়ি চলে না)
    private val demoBase = FrameData.demo()
    var demoMs by mutableLongStateOf(0L)
        private set
    private var lastNs = 0L

    /** প্রতি ফ্রেমে ডাকা হয়; গান নেই আর হোমে নেই — তখনই ডেমো ঘড়ি চলে। */
    fun tickDemo() {
        // অ্যানিমেশন শুধু গানের সাথে চলে: গান না থাকলে (বা থামানো থাকলে) ঘড়ি এগোয় না, সব স্থির থাকে
        lastNs = 0L
    }

    /** প্রতি ফ্রেমে ডাকা হয় (draw ফেজে)। গান না থাকলে ডেমো ফ্রেম দেয়। */
    private val zeroBands = FloatArray(AudioAnalyzer.NB)

    fun frame(): FrameData {
        // গান লোড হয়েছে কিন্তু বিশ্লেষণ চলছে: সময় এগোয় (অ্যানিমেশন চলে), বার/রিঅ্যাকশন শূন্য
        if (features == null && audioReady) {
            return FrameData(player.positionMs, player.durationMs, zeroBands, 0f, 0f, 0f, 0f, 0f)
        }
        val f = features ?: return FrameData(
            demoBase.timeMs + demoMs, demoBase.durationMs, demoBase.bands,
            demoBase.level, demoBase.bass, demoBase.mid, demoBase.treble, demoBase.beat,
        )
        return f.frameAt(player.positionMs).let {
            if (player.durationMs > 0 && it.durationMs != player.durationMs)
                FrameData(it.timeMs, player.durationMs, it.bands, it.level, it.bass, it.mid, it.treble, it.beat, it.feats)
            else it
        }
    }

    private fun queryName(uri: Uri): String? =
        getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        }

    // ------------------------------------------------------------ টেমপ্লেট
    fun open(t: Template, screen: Screen) {
        working = LayerSpecs.migrate(t)
        selectedLayerId = null
        this.screen = screen
    }

    fun saveWorking(name: String) {
        val base = working
        val t = if (base.builtin) base.copy(id = UUID.randomUUID().toString(), name = name, builtin = false)
        else base.copy(name = name)
        repo.save(t)
        working = t
        userTemplates = repo.loadUserTemplates()
        message = "\"$name\" সেভ হয়েছে"
    }

    fun deleteTemplate(t: Template) {
        repo.delete(t.id)
        userTemplates = repo.loadUserTemplates()
        if (t.id == defaultId) {
            defaultId = builtins.first().id
            prefs.edit().remove("default_template").apply()
        }
    }

    fun setDefault(t: Template) {
        defaultId = t.id
        prefs.edit().putString("default_template", t.id).apply()
        message = "\"${t.name}\" এখন ডিফল্ট টেমপ্লেট"
    }

    // ------------------------------------------------------------ লেয়ার লাইব্রেরি
    /** নির্বাচিত ভিজ্যুয়ালাইজার লেয়ারটি (প্রপার্টি, অ্যানিমেশন, রিঅ্যাকশনসহ) লাইব্রেরিতে সেভ করে। */
    fun saveLayerToLibrary(layerId: String) {
        val t = working
        val l = t.layers.firstOrNull { it.id == layerId } ?: return
        if (!LayerSpecs.isLibraryType(LayerSpecs.migrate(l).type)) {
            message = "লাইব্রেরিতে শুধু ভিজ্যুয়ালাইজার/ইফেক্ট লেয়ার সেভ করা যায় (ছবি, লেখা, শেপ নয়)"
            return
        }
        library.save(LibraryEntry(UUID.randomUUID().toString(), l.name, t.width / t.height.toFloat(), LayerSpecs.migrate(l), LayerLibrary.VIZ_GROUP))
        userLayers = library.loadUser()
        message = "\"${l.name}\" লাইব্রেরিতে সেভ হয়েছে"
    }

    fun deleteLibraryEntry(e: LibraryEntry) {
        if (e.builtin) return
        library.delete(e.id)
        userLayers = library.loadUser()
    }

    /** লাইব্রেরির লেয়ার বর্তমান টেমপ্লেটের ওপরে নতুন লেয়ার হিসেবে বসায় (ক্যানভাস অনুপাত অনুযায়ী খাপ খাইয়ে)। */
    fun addFromLibrary(e: LibraryEntry) {
        val t = working
        val l = adaptLayer(LayerSpecs.migrate(e.layer), e.aspect, t.width / t.height.toFloat()).copy(id = UUID.randomUUID().toString())
        working = t.copy(layers = t.layers + l)
        selectedLayerId = l.id
        message = "\"${l.name}\" যোগ হয়েছে"
    }

    /**
     * লেয়ারকে এক অনুপাতের ক্যানভাস থেকে অন্য অনুপাতে খাপ খাওয়ায়: এক-সমান স্কেলে (গোল শেপ গোলই থাকে, ক্যানভাসের
     * বাইরে যায় না); ফুল-স্ক্রিন লেয়ার পুরো ক্যানভাস ঢেকে থাকে; টেক্সটের আকারও একই স্কেলে বদলায়।
     */
    private fun adaptLayer(l: Layer, oldCa: Float, newCa: Float): Layer {
        if (kotlin.math.abs(oldCa - newCa) < 0.001f) return l
        if (l.w >= 0.98f && l.h >= 0.98f) return l
        val s = minOf(newCa / oldCa, 1f)
        var nl = l.copy(w = l.w * oldCa * s / newCa, h = l.h * s)
        if (l.type == LayerType.TEXT || l.type == LayerType.TIME_TEXT) {
            nl = nl.copy(props = nl.props + ("size" to (l.f("size") * s).toString()))
        }
        return nl
    }

    /** একাধিক ফাইল/প্যাকেজ (ZIP, .bvt, PSD, Lottie, SVG, ছবি, ফন্ট…) থেকে টেমপ্লেট ইম্পোর্ট। */
    fun importTemplate(uris: List<Uri>) {
        viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { TemplateImporter(getApplication(), repo).import(uris) }
                userTemplates = repo.loadUserTemplates()
                message = r.summary
            } catch (e: Exception) {
                message = "ইম্পোর্ট ব্যর্থ: ${e.message}"
            }
        }
    }

    fun exportTemplate(t: Template, uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { repo.exportTo(t, uri) }
                message = "ডাউনলোড হয়েছে — ফাইলটি ডিভাইসে সেভ হয়েছে"
            } catch (e: Exception) {
                message = "ডাউনলোড ব্যর্থ: ${e.message}"
            }
        }
    }

    // ------------------------------------------------------------ লেয়ার এডিট
    fun updateLayer(id: String, f: (Layer) -> Layer) {
        working = working.copy(layers = working.layers.map { if (it.id == id) f(it) else it })
    }

    fun setProp(id: String, key: String, value: String) =
        updateLayer(id) { it.copy(props = it.props + (key to value)) }

    // ---- শেপ/ছবির ভেতরের ও বর্ডারের অ্যানিমেশন (প্রতি লেয়ারে স্বাধীন তালিকা) ----
    fun addInnerAnim(id: String, a: FxAnim) = updateLayer(id) { it.copy(innerAnims = it.innerAnims + a) }
    fun addBorderAnim(id: String, a: FxAnim) = updateLayer(id) { it.copy(borderAnims = it.borderAnims + a) }

    fun updateInnerAnim(id: String, index: Int, f: (FxAnim) -> FxAnim) = updateLayer(id) { l ->
        l.copy(innerAnims = l.innerAnims.mapIndexed { i, a -> if (i == index) f(a) else a })
    }

    fun updateBorderAnim(id: String, index: Int, f: (FxAnim) -> FxAnim) = updateLayer(id) { l ->
        l.copy(borderAnims = l.borderAnims.mapIndexed { i, a -> if (i == index) f(a) else a })
    }

    fun removeInnerAnim(id: String, index: Int) = updateLayer(id) { l ->
        l.copy(innerAnims = l.innerAnims.filterIndexed { i, _ -> i != index })
    }

    fun removeBorderAnim(id: String, index: Int) = updateLayer(id) { l ->
        l.copy(borderAnims = l.borderAnims.filterIndexed { i, _ -> i != index })
    }

    /** "＋ লেয়ার" মেনুর "[কপি] ভয়েস কার্ড · VN": ডিফল্ট টেমপ্লেটের ওই লেয়ারটি হুবহু বর্তমান টেমপ্লেটে বসায়। */
    fun addVoiceCardLayer() {
        val src = com.beatviz.app.data.DefaultTemplate.voiceCardLayer(getApplication())
        if (src == null) {
            message = "ভয়েস কার্ড লেয়ার পাওয়া যায়নি"
            return
        }
        val t = working
        val l = adaptLayer(src, 1280f / 720f, t.width / t.height.toFloat())
        working = t.copy(layers = t.layers + l)
        selectedLayerId = l.id
        message = "\"${l.name}\" যোগ হয়েছে"
    }

    fun addLayer(type: LayerType) {
        val l = LayerSpecs.newLayer(type)
        working = working.copy(layers = working.layers + l)
        selectedLayerId = l.id
    }

    /** ক্যানভাসে থাকা ভিজ্যুয়ালাইজার লেয়ারে অন্য প্রিসেট বসায় (পরে আবার বদলানো/এডিট করা যায়)। */
    fun applyVisualizerPreset(id: String, p: LayerSpecs.VizPreset) = updateLayer(id) { LayerSpecs.applyPreset(it, p) }

    fun deleteLayer(id: String) {
        working = working.copy(layers = working.layers.filterNot { it.id == id })
        if (selectedLayerId == id) selectedLayerId = null
    }

    fun duplicateLayer(id: String) {
        val idx = working.layers.indexOfFirst { it.id == id }
        if (idx < 0) return
        val src = working.layers[idx]
        val copy = src.copy(id = UUID.randomUUID().toString(), name = src.name + " (কপি)", x = src.x + 0.03f, y = src.y + 0.03f)
        working = working.copy(layers = working.layers.toMutableList().apply { add(idx + 1, copy) })
        selectedLayerId = copy.id
    }

    /** delta=+1 → ওপরে (পরে আঁকা হয়), -1 → নিচে। */
    fun moveLayer(id: String, delta: Int) {
        val list = working.layers.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list[i] = list[j].also { list[j] = list[i] }
        working = working.copy(layers = list)
    }

    fun importImageFor(layerId: String, key: String, uri: Uri) {
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) { repo.importImage(uri) }
                setProp(layerId, key, path)
            } catch (e: Exception) {
                message = "ছবি লোড ব্যর্থ: ${e.message}"
            }
        }
    }

    private fun imageSize(path: String): Pair<Int, Int> {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, o)
        return o.outWidth to o.outHeight
    }

    /** গ্যালারি থেকে নতুন ছবি নতুন লেয়ার হিসেবে যোগ করে (ছবির নিজস্ব অনুপাত বজায় রেখে, মাঝখানে)। */
    fun addImageLayer(uri: Uri) {
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) { repo.importImage(uri) }
                val (iw, ih) = withContext(Dispatchers.IO) { imageSize(path) }
                val t = working
                val ca = t.width.toFloat() / t.height
                val ia = if (iw > 0 && ih > 0) iw.toFloat() / ih else 1f
                var w = 0.5f
                var h = w * ca / ia
                if (h > 0.8f) { h = 0.8f; w = h * ia / ca }
                val l = LayerSpecs.newLayer(LayerType.IMAGE).copy(
                    name = "ছবি", w = w, h = h, props = mapOf("src" to path, "fit" to "crop"),
                )
                working = working.copy(layers = working.layers + l)
                selectedLayerId = l.id
            } catch (e: Exception) {
                message = "ছবি লোড ব্যর্থ: ${e.message}"
            }
        }
    }

    /** গ্যালারির ছবি ব্যাকগ্রাউন্ডে বসায়: ফুল-ক্যানভাস ছবি-লেয়ার থাকলে সেটি বদলায়, নইলে সবার নিচে নতুন যোগ করে। */
    fun setBackgroundImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val path = withContext(Dispatchers.IO) { repo.importImage(uri) }
                val layers = working.layers
                val idx = layers.indexOfFirst { it.type == LayerType.IMAGE && it.w >= 0.98f && it.h >= 0.98f }
                    .takeIf { it >= 0 } ?: layers.indexOfFirst { it.type == LayerType.IMAGE }
                if (idx >= 0) {
                    val id = layers[idx].id
                    updateLayer(id) { it.copy(props = it.props + ("src" to path)) }
                    selectedLayerId = id
                } else {
                    val l = LayerSpecs.newLayer(LayerType.IMAGE).copy(
                        name = "ব্যাকগ্রাউন্ড", props = mapOf("src" to path, "fit" to "crop"),
                    )
                    working = working.copy(layers = listOf(l) + layers)
                    selectedLayerId = l.id
                }
            } catch (e: Exception) {
                message = "ছবি লোড ব্যর্থ: ${e.message}"
            }
        }
    }

    fun addShape(shape: String) {
        val t = working
        val l = LayerSpecs.newShapeLayer(shape, t.width, t.height)
        working = t.copy(layers = t.layers + l)
        selectedLayerId = l.id
    }

    /**
     * ক্যানভাসের অনুপাত বদলায়। লেয়ারগুলো এক-সমান স্কেলে খাপ খাওয়ানো হয় (গোল শেপ গোলই থাকে,
     * নতুন ক্যানভাসের বাইরে যায় না); ফুল-স্ক্রিন লেয়ার (ব্যাকগ্রাউন্ড, ইফেক্ট) পুরো ক্যানভাস ঢেকে থাকে।
     */
    fun setCanvasRatio(w: Int, h: Int) {
        val t = working
        if (t.width == w && t.height == h) return
        val oldCa = t.width.toFloat() / t.height
        val newCa = w.toFloat() / h
        val layers = t.layers.map { adaptLayer(it, oldCa, newCa) }
        working = t.copy(width = w, height = h, layers = layers)
    }

    override fun onCleared() {
        player.release()
    }
}
