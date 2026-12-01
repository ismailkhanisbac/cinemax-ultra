package com.cinemax.ultra

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class Item(val id: String, val title: String, val year: String, val desc: String,
                val lang: String, val provider: String, val poster: String) {
    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("year", year)
        .put("desc", desc).put("lang", lang).put("provider", provider).put("poster", poster)
    companion object {
        fun from(o: JSONObject) = Item(o.getString("id"), o.optString("title"), o.optString("year"),
            o.optString("desc"), o.optString("lang"), o.optString("provider"), o.optString("poster"))
    }
}

/** A playable source. ok=true only after the live checker confirmed the URL answers with video data. */
data class Src(val url: String, val label: String, val ok: Boolean, val note: String)

data class Episode(val name: String, val url: String, val secs: Int, val height: String)

/** Plugin interface: add a provider by implementing this and adding it to Catalog.providers. */
interface Provider {
    val name: String
    suspend fun search(text: String, filter: String, page: Int): List<Item>
    suspend fun item(id: String): Item?
    suspend fun sources(item: Item): List<Src>
    suspend fun episodes(item: Item): List<Episode> = emptyList()
}

val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

val VIDEO_EXT = Regex("\\.(mp4|m4v|webm|mkv|m3u8|mpd|ogv)(\\?.*)?$", RegexOption.IGNORE_CASE)

fun httpGet(url: String): String =
    http.newCall(Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body!!.string()
    }

object Mem {
    private val m = ConcurrentHashMap<String, Item>()
    fun put(i: Item) { m[i.id] = i }
    fun get(id: String): Item? = m[id]
}

object Checker {
    suspend fun check(url: String, label: String): Src = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://") && !url.startsWith("http://"))
            return@withContext Src(url, label, false, "Not an http(s) URL")
        try {
            val req = Request.Builder().url(url).header("Range", "bytes=0-1023").build()
            http.newCall(req).execute().use { r ->
                val ct = r.header("Content-Type").orEmpty().lowercase()
                val codeOk = r.code == 200 || r.code == 206
                val videoLike = ct.startsWith("video/") || ct.contains("mpegurl") ||
                    ct.contains("dash+xml") || ct.contains("octet-stream") || VIDEO_EXT.containsMatchIn(url)
                when {
                    !codeOk -> Src(url, label, false, "HTTP ${r.code} (expired or restricted)")
                    !videoLike -> Src(url, label, false, "Not a video ($ct)")
                    else -> Src(url, label, true, "Source reachable · " + ct.ifEmpty { "unknown type" })
                }
            }
        } catch (e: IOException) {
            Src(url, label, false, "Unreachable: ${e.message}")
        }
    }
}

object Archive : Provider {
    override val name = "Internet Archive"
    private fun JSONObject.s(k: String): String {
        val v = opt(k)
        return when {
            v == null || v == JSONObject.NULL -> ""
            v is JSONArray -> if (v.length() > 0) v.optString(0) else ""
            else -> v.toString()
        }
    }
    private fun toItem(id: String, o: JSONObject) = Item(
        id, o.s("title").ifEmpty { id }, o.s("year").ifEmpty { o.s("date").take(4) },
        o.s("description").replace(Regex("<[^>]*>"), " ").trim().take(600),
        o.s("language"), name, "https://archive.org/services/img/$id")

    override suspend fun search(text: String, filter: String, page: Int): List<Item> = withContext(Dispatchers.IO) {
        val t = text.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        val q = buildString {
            append("mediatype:movies AND collection:feature_films")
            if (filter.isNotEmpty()) append(" AND ").append(filter)
            if (t.isNotEmpty()) append(" AND (").append(t).append(")")
        }
        val u = HttpUrl.Builder().scheme("https").host("archive.org").addPathSegment("advancedsearch.php")
            .addQueryParameter("q", q).addQueryParameter("rows", "30")
            .addQueryParameter("page", page.toString()).addQueryParameter("output", "json")
        listOf("identifier", "title", "year", "description", "language").forEach { u.addQueryParameter("fl[]", it) }
        u.addQueryParameter("sort[]", "downloads desc")
        val docs = JSONObject(httpGet(u.build().toString())).getJSONObject("response").getJSONArray("docs")
        (0 until docs.length()).map { val d = docs.getJSONObject(it); toItem(d.s("identifier"), d) }
    }

    override suspend fun item(id: String): Item? = withContext(Dispatchers.IO) {
        val m = JSONObject(httpGet("https://archive.org/metadata/${Uri.encode(id)}")).optJSONObject("metadata")
        if (m == null) null else toItem(id, m)
    }

    override suspend fun sources(item: Item): List<Src> = withContext(Dispatchers.IO) {
        val files = JSONObject(httpGet("https://archive.org/metadata/${Uri.encode(item.id)}")).optJSONArray("files") ?: JSONArray()
        val cands = (0 until files.length()).map { files.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".mp4", true) }
            .sortedByDescending { it.optString("size").toLongOrNull() ?: 0L }.take(4)
        cands.map { f ->
            val n = f.optString("name")
            val mb = (f.optString("size").toLongOrNull() ?: 0L) / 1_048_576
            val h = f.optString("height")
            val label = (if (h.isNotEmpty()) "${h}p · " else "") + n.substringAfterLast('/') + " · $mb MB"
            async { Checker.check("https://archive.org/download/${item.id}/" + Uri.encode(n, "/"), label) }
        }.awaitAll()
    }

    /** Heuristic: an item holding 2+ distinct playable videos (one h.264 mp4 per original file) is treated as a series. */
    override suspend fun episodes(item: Item): List<Episode> = withContext(Dispatchers.IO) {
        val files = JSONObject(httpGet("https://archive.org/metadata/${Uri.encode(item.id)}")).optJSONArray("files") ?: JSONArray()
        val mp4 = (0 until files.length()).map { files.getJSONObject(it) }.filter { it.optString("name").endsWith(".mp4", true) }
        val groups = mp4.groupBy { f -> f.optString("original").ifEmpty { f.optString("name") } }
        if (groups.size < 2) return@withContext emptyList()
        groups.values.map { g -> g.maxByOrNull { it.optString("size").toLongOrNull() ?: 0L }!! }
            .sortedBy { it.optString("name") }
            .map { f -> Episode(f.optString("name").substringAfterLast('/').removeSuffix(".mp4"),
                "https://archive.org/download/${item.id}/" + Uri.encode(f.optString("name"), "/"),
                f.optString("length").toDoubleOrNull()?.toInt() ?: 0, f.optString("height")) }
    }
}

/** Metadata provider (posters, overviews). Never plays anything itself: sources() only returns a verified Archive copy with the SAME title, if one exists. */
object Tmdb : Provider {
    override val name = "TMDB"
    private val key = BuildConfig.TMDB_KEY
    private fun get(url: HttpUrl.Builder): String {
        if (key.isEmpty()) throw IOException("TMDB key not set in this build")
        val rb = Request.Builder()
        if (key.length > 40) rb.header("Authorization", "Bearer $key") else url.addQueryParameter("api_key", key)
        http.newCall(rb.url(url.build()).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("TMDB HTTP ${r.code}")
            return r.body!!.string()
        }
    }
    private fun base() = HttpUrl.Builder().scheme("https").host("api.themoviedb.org").addPathSegment("3")
    data class Extras(val trailer: String?, val where: List<String>, val link: String?, val region: String)
    private fun parse(id: String): Pair<String, String>? {
        if (!id.startsWith("tmdb:")) return null
        val p = id.removePrefix("tmdb:").split(":")
        return if (p.size == 2) Pair(p[0], p[1]) else Pair("movie", p[0])
    }
    private fun toItem(o: JSONObject, forced: String? = null): Item {
        val type = forced ?: o.optString("media_type").ifEmpty { "movie" }
        val pp = o.optString("poster_path")
        val title = o.optString("title").ifEmpty { o.optString("name") }
        val date = o.optString("release_date").ifEmpty { o.optString("first_air_date") }
        return Item("tmdb:$type:" + o.optInt("id"), title, date.take(4),
            o.optString("overview"), o.optString("original_language"), name,
            if (pp.isNotEmpty() && pp != "null") "https://image.tmdb.org/t/p/w342$pp" else "")
    }
    override suspend fun search(text: String, filter: String, page: Int): List<Item> = withContext(Dispatchers.IO) {
        val u = base()
        if (text.isBlank()) u.addPathSegment("trending").addPathSegment("all").addPathSegment("week")
        else u.addPathSegment("search").addPathSegment("multi").addQueryParameter("query", text)
        u.addQueryParameter("page", page.toString())
        val res = JSONObject(get(u)).getJSONArray("results")
        (0 until res.length()).map { res.getJSONObject(it) }
            .filter { it.optString("media_type") == "movie" || it.optString("media_type") == "tv" }
            .map { toItem(it) }
    }
    override suspend fun item(id: String): Item? = withContext(Dispatchers.IO) {
        val (type, num) = parse(id) ?: return@withContext null
        toItem(JSONObject(get(base().addPathSegment(type).addPathSegment(num))), type)
    }
    suspend fun extras(item: Item): Extras = withContext(Dispatchers.IO) {
        val (type, num) = parse(item.id) ?: return@withContext Extras(null, emptyList(), null, "")
        var trailer: String? = null
        try {
            val r = JSONObject(get(base().addPathSegment(type).addPathSegment(num).addPathSegment("videos"))).getJSONArray("results")
            val l = (0 until r.length()).map { r.getJSONObject(it) }.filter { it.optString("site") == "YouTube" }
            trailer = (l.firstOrNull { it.optString("type") == "Trailer" } ?: l.firstOrNull())?.optString("key")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { }
        var names = emptyList<String>()
        var link: String? = null
        var region = ""
        try {
            val res = JSONObject(get(base().addPathSegment(type).addPathSegment(num).addPathSegment("watch").addPathSegment("providers"))).getJSONObject("results")
            for (cc in listOf(java.util.Locale.getDefault().country, "IN", "US")) {
                val c = res.optJSONObject(cc) ?: continue
                val fl = c.optJSONArray("flatrate") ?: JSONArray()
                val n = (0 until fl.length()).map { fl.getJSONObject(it).optString("provider_name") }
                if (n.isNotEmpty()) { names = n; link = c.optString("link"); region = cc; break }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { }
        Extras(trailer, names, link, region)
    }
    override suspend fun sources(item: Item): List<Src> {
        val n = { t: String -> t.lowercase().replace(Regex("[^a-z0-9]"), "") }
        val hit = Archive.search(item.title, "", 1).firstOrNull { n(it.title) == n(item.title) } ?: return emptyList()
        return Archive.sources(hit)
    }
}

object Catalog {
    private val all get() = providers + Tmdb
    suspend fun episodes(item: Item): List<Episode> = all.first { it.name == item.provider }.episodes(item)
    val providers: List<Provider> = listOf(Archive)

    suspend fun search(text: String, filter: String, page: Int = 1): List<Item> {
        val out = mutableListOf<Item>(); var last: Exception? = null
        for (p in (if (filter == "tmdb") listOf<Provider>(Tmdb) else providers)) try { out += p.search(text, if (filter == "tmdb") "" else filter, page) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { last = e }
        if (out.isEmpty() && last != null) throw last
        out.forEach { Mem.put(it) }
        return out
    }
    suspend fun item(id: String): Item? {
        Mem.get(id)?.let { return it }
        for (p in all) { val i = p.item(id); if (i != null) { Mem.put(i); return i } }
        return null
    }
    suspend fun sources(item: Item): List<Src> = all.first { it.name == item.provider }.sources(item)
}

object Store {
    private lateinit var sp: SharedPreferences
    fun init(c: Context) { if (!::sp.isInitialized) sp = c.getSharedPreferences("cx", Context.MODE_PRIVATE) }
    private fun load(k: String): MutableList<Item> {
        val a = JSONArray(sp.getString(k, "[]") ?: "[]")
        return MutableList(a.length()) { Item.from(a.getJSONObject(it)) }
    }
    private fun put(k: String, l: List<Item>) { sp.edit().putString(k, JSONArray(l.map { it.json() }).toString()).apply() }
    fun favs() = load("fav")
    fun isFav(id: String) = favs().any { it.id == id }
    fun toggleFav(i: Item): Boolean {
        val l = favs(); val had = l.removeAll { it.id == i.id }
        if (!had) l.add(0, i)
        put("fav", l); return !had
    }
    fun history() = load("hist")
    fun addHistory(i: Item) { val l = history(); l.removeAll { it.id == i.id }; l.add(0, i); put("hist", l.take(40)) }
    fun pos(id: String) = sp.getLong("pos_$id", 0L)
    fun setPos(id: String, v: Long) { sp.edit().putLong("pos_$id", v).apply() }
    fun audio(id: String) = sp.getString("aud_$id", "").orEmpty()
    fun setAudio(id: String, v: String) { sp.edit().putString("aud_$id", v).apply() }
}
