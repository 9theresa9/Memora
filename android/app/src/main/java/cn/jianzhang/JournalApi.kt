package cn.jianzhang

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpCookie
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

class ApiError(
    val status: Int,
    override val message: String,
    val uncertain: Boolean = false,
    val frozen: Draft? = null
) : IOException(message)

private const val JSON = "application/json"
private const val MIB = 1024 * 1024
private val imageTypes = setOf("image/jpeg", "image/png", "image/heic", "image/heif")
private val draftKinds = setOf("entry", "fragment", "topic")
private val segment = Regex("[a-zA-Z0-9_-]{1,128}")
private fun safe(id: String) = id.takeIf(segment::matches) ?: throw ApiError(400, "记录标识无效。")

// Loading an invalid response after an accepted write must enter the same reconciliation
// path as a transport error. Do not expose response fragments in exceptions.
private inline fun <T> mapped(wrote: Boolean = false, block: () -> T): T = try {
    block()
} catch (_: JSONException) {
    throw ApiError(0, "服务器返回的记录格式无效，请重新核对。", wrote)
}

private fun JSONObject.text(key: String): String = if (isNull(key)) "" else getString(key)
internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONObject.objects(key: String) = optJSONArray(key)?.objects().orEmpty()
private fun JSONObject.version(key: String): Int {
    val value = getLong(key)
    if (value !in 0L..Int.MAX_VALUE.toLong()) throw ApiError(0, "版本号超出范围，请核对记录。")
    return value.toInt()
}

internal fun JSONObject.record(kind: String): Record {
    val row = optJSONObject(kind) ?: this
    val precision = row.text("precision").ifEmpty { "UNKNOWN" }
    val digits = when (precision) { "DAY" -> 10; "MONTH" -> 7; "YEAR" -> 4; else -> 0 }
    val ids = row.optJSONArray("entryIds")
    return Record(
        kind = kind, id = row.text("id"), title = row.text("title"),
        body = row.text(when (kind) { "stage" -> "summary"; "topic" -> "description"; else -> "body" }),
        feelings = row.text("feelings"), stage = row.text("stageId"),
        date = if (row.has("date")) row.text("date") else row.text("occurredOn").take(digits),
        precision = precision, category = row.text("category").ifEmpty { "DAILY" },
        mood = row.text("mood"), place = row.text("place"), tags = row.text("tags"),
        star = row.optBoolean("highlight"), start = row.text("startYear"), end = row.text("endYear"),
        ongoing = row.optBoolean("ongoing"), version = if (row.has("version")) row.version("version") else 0,
        deleted = row.optBoolean("deleted"), converted = row.text("convertedEntryId"),
        photos = objects("photos").map { it.getString("id") },
        removed = objects("removedPhotos").map { it.getString("id") },
        links = if (kind != "topic") emptyList() else if (ids != null) List(ids.length()) { ids.getString(it) }
            else objects("entries").map { it.getString("entryId") },
        notes = objects("reflections").map { Note(it.getString("body"), it.getString("createdAt"), it.getString("id")) }
    )
}

private fun JSONObject.draft(): Draft {
    val attempt = optJSONObject("attempt")
    val target = text("targetId")
    val record = getJSONObject("form").record(getString("kind")).copy(
        id = target, version = if (target.isEmpty()) 0 else version("targetVersion")
    )
    return Draft(
        record = record, id = getString("id"), key = getString("submissionKey"),
        revision = version("revision"), status = getJSONObject("target").getString("status"),
        expires = getString("expiresAt").take(10), hadFiles = attempt?.getBoolean("hadFiles") ?: false,
        uncertain = attempt?.getBoolean("uncertain") ?: false
    )
}

private fun Record.fields(): JSONObject = JSONObject().apply {
    val r = this@fields
    if (r.kind == "entry" || r.kind == "fragment") {
        val normalized = when (r.precision) {
            "DAY" -> r.date
            "MONTH" -> r.date.take(7) + "-01"
            "YEAR" -> r.date.take(4) + "-01-01"
            else -> ""
        }
        put("body", r.body).put("precision", r.precision)
        put("occurredOn", if (normalized.isEmpty() || normalized.length > 10) JSONObject.NULL else normalized)
    }
    when (r.kind) {
        "entry" -> {
            put("title", r.title).put("feelings", r.feelings).put("stageId", r.stage)
            put("category", r.category).put("mood", r.mood).put("place", r.place)
            put("tags", r.tags).put("highlight", r.star)
        }
        "stage" -> {
            put("title", r.title).put("summary", r.body).put("ongoing", r.ongoing)
            put("startYear", r.start.toIntOrNull() ?: JSONObject.NULL)
            put("endYear", r.end.toIntOrNull()?.takeUnless { r.ongoing } ?: JSONObject.NULL)
        }
        "topic" -> put("title", r.title).put("description", r.body).put("entryIds", JSONArray(r.links))
        "convert" -> put("stageId", r.stage).put("title", r.title).put("feelings", r.feelings)
        "note" -> put("body", r.body)
        "fragment" -> Unit
        else -> throw ApiError(400, "未知记录类型。")
    }
}

private fun Draft.payload(): JSONObject {
    val fields = record.fields()
    if (record.kind != "topic") fields.put("date", record.date)
    fun envelope() = JSONObject().put("submissionKey", key).put("form", fields)
        .put("targetId", record.id.ifEmpty { null } ?: JSONObject.NULL)
        .put("targetVersion", if (record.id.isEmpty()) JSONObject.NULL else record.version)
    val attempt = if (uncertain || hadFiles) {
        envelope().put("uncertain", uncertain).put("hadFiles", hadFiles)
    } else JSONObject.NULL
    return envelope().put("kind", record.kind).put("revision", revision).put("attempt", attempt)
}

// Keep the original image byte arrays. Never assemble a second in-memory copy of a 48 MiB upload.
private class Payload(val type: String, val parts: List<ByteArray>) {
    constructor(value: JSONObject) : this(JSON, listOf(value.toString().toByteArray()))
    val size = parts.sumOf { it.size }
}

private fun multipart(fields: JSONObject, files: List<Upload>): Payload {
    if (files.size > 6 || files.any { it.data.size !in 1..8*MIB || it.mime !in imageTypes }) {
        throw ApiError(400, "请选择最多六张有效原片，每张不超过 8 MiB。")
    }
    val boundary = "JZ-" + uuid()
    val parts = mutableListOf<ByteArray>()
    fun text(value: String) { parts.add(value.toByteArray()) }
    for (key in fields.keys()) {
        text("--$boundary\r\nContent-Disposition: form-data; name=\"$key\"\r\n\r\n${fields.text(key)}\r\n")
    }
    files.forEachIndexed { i, file ->
        text("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"photo$i.${file.ext}\"\r\n")
        text("Content-Type: ${file.mime}\r\n\r\n")
        parts.add(file.data)
        text("\r\n")
    }
    text("--$boundary--\r\n")
    val body = Payload("multipart/form-data; boundary=$boundary", parts)
    if (body.size > 50*MIB) throw ApiError(413, "上传总量超过限制。")
    return body
}

private fun InputStream.bounded(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val chunk = ByteArray(16 * 1024)
    while (true) {
        val n = read(chunk)
        if (n < 0) return result.toByteArray()
        if (result.size() + n > limit) throw IOException("Response exceeds limit")
        result.write(chunk, 0, n)
    }
}

/**
 * One client per login. Run blocking calls on Dispatchers.IO. No shared CookieHandler,
 * URL cache, manual redirect, TLS override, credential persistence or application-level retries.
 */
class JournalApi(address: String) : Closeable {
    private val base = try {
        val origin = URI(address.trim())
        require(origin.scheme.equals("https", true) && !origin.host.isNullOrBlank())
        require(origin.userInfo == null && origin.query == null && origin.fragment == null)
        require(origin.rawPath == "" || origin.rawPath == "/")
        require(origin.port == -1 || origin.port in 1..65535)
        origin
    } catch (_: Exception) { throw ApiError(400, "请填写可信服务器的 HTTPS 根地址。") }

    private data class Csrf(val header: String, val token: String)
    @Volatile private var account = ""
    @Volatile private var cookie = ""
    @Volatile private var csrf: Csrf? = null
    @Volatile private var closed = false

    override fun close() {
        closed = true
        index=DigestIndex()
        cookie = ""
        csrf = null
        account = ""
    }

    private fun active() {
        if (closed) throw ApiError(401, "会话已结束，请重新登录。")
    }

    private fun refreshCsrf() = mapped {
        val value = get("/api/csrf")
        val name = value.getString("headerName")
        val token = value.getString("token")
        if (!name.matches(Regex("[Xx]-[a-zA-Z0-9-]+")) || name.equals("X-Archive-Account",true) ||
            token.isEmpty() || token.any { it !in '!'..'~' }) throw ApiError(0, "服务器校验信息无效。")
        csrf = Csrf(name, token)
    }

    private fun <T> request(
        path: String, payload: Payload? = null, accept: String = JSON,
        decode: (Int, String, InputStream) -> T
    ): T {
        active()
        val post = payload != null
        if (post && path != "/login") {
            verify()
            if (csrf == null) refreshCsrf()
        }
        // Paths are constructed locally. Only validated IDs may appear in dynamic segments.
        val uri = base.resolve(path)
        if (uri.scheme != base.scheme || uri.rawAuthority != base.rawAuthority || !path.startsWith("/")) {
            throw ApiError(400, "服务器地址无效。")
        }
        val conn = uri.toURL().openConnection() as HttpsURLConnection
        var submitted = false
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 45000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("Cache-Control", "no-store")
            if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
            if (payload != null) {
                val check = csrf ?: throw ApiError(403, "需要重新验证会话。")
                conn.setRequestProperty(check.header, check.token)
                if (path != "/login") conn.setRequestProperty("X-Archive-Account", account)
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", payload.type)
                conn.setFixedLengthStreamingMode(payload.size)
                active()
                submitted = true
                conn.outputStream.use { out -> payload.parts.forEach { out.write(it) } }
            }
            val status = conn.responseCode
            active()
            // The contract uses one host-only Secure JSESSIONID. Never reuse it for another origin.
            conn.headerFields.forEach { (name, headers) ->
                if (name.equals("Set-Cookie", true)) for (raw in headers) {
                    for (item in HttpCookie.parse(raw)) {
                        if (item.name == "JSESSIONID") {
                            cookie = if (item.hasExpired() || item.value.isNullOrEmpty()) ""
                                else if (item.secure && item.value.all { it in '!'..'~' && it != ';' }) "JSESSIONID=${item.value}"
                                else throw ApiError(0, "服务器未返回安全会话。", submitted)
                        }
                    }
                }
            }
            if (status !in 200..299) {
                if (status == 403) csrf = null
                val detail = runCatching {
                    conn.errorStream?.use { JSONObject(String(it.bounded(16384), Charsets.UTF_8)).text("message") }
                }.getOrNull()
                val message = when (status) {
                    401 -> if (path == "/login") "账号或密码不正确。" else "登录已失效，请重新登录。"
                    403 -> "请求校验失败，请重新验证会话。"
                    409 -> "记录已变更，请核对最新版本。"
                    in 300..399 -> "已阻止服务器重定向。"
                    else -> detail?.take(160)?.ifBlank { null } ?: "请求未完成（$status）。"
                }
                throw ApiError(status, message, submitted && (status >= 500 || status in 300..399 || status == 408))
            }
            val type = conn.contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
            val result = conn.inputStream.use { decode(status, type, it) }
            active()
            return result
        } catch (e: ApiError) {
            throw e
        } catch (_: Exception) {
            throw ApiError(0, if (submitted) "结果未确认，请先读取服务器状态。" else "无法读取记录，请检查连接和证书。", submitted)
        } finally {
            conn.disconnect()
            if (closed) close()
        }
    }

    private fun json(path: String, payload: Payload? = null, array: Boolean = false): Any =
        request(path, payload) { status, type, input ->
            if (status == 204) JSONObject() else {
                if (type != JSON) throw IOException("Unexpected response")
                decodeMobile(input.bounded(32 * MIB),array)
            }
        }

    private fun get(path: String) = json(path) as JSONObject
    private fun array(path: String) = (json(path, array = true) as JSONArray).objects()
    private fun post(path: String, fields: JSONObject = JSONObject()) = json(path, Payload(fields)) as JSONObject

    @Synchronized fun verify() {
        active()
        if (account.isBlank() || get("/api/session").text("username") != account) {
            throw ApiError(401, "登录账号已变化。")
        }
    }

    @Synchronized fun login(user: String, password: String): String {
        active()
        if (account.isNotEmpty()) throw ApiError(400, "请先退出当前账号。")
        cookie = ""
        refreshCsrf()
        val name = user.trim()
        fun encode(s: String) = URLEncoder.encode(s, "UTF-8")
        val body = "username=${encode(name)}&password=${encode(password)}".toByteArray()
        val result = json("/login", Payload("application/x-www-form-urlencoded;charset=UTF-8", listOf(body))) as JSONObject
        if (name.isBlank() || result.text("username") != name || cookie.isEmpty()) throw ApiError(401, "登录身份不一致。")
        account = name
        refreshCsrf()
        verify()
        return name
    }

    @Synchronized fun logout() {
        try { post("/logout") } finally { close() }
    }

    @Synchronized fun revoke(handle: String): Boolean = mapped(wrote = true) {
        val route = if (handle.isEmpty()) "revoke-others" else "${safe(handle)}/revoke"
        val loggedOut = post("/api/security/sessions/$route").getBoolean("loggedOut")
        if (loggedOut) close()
        loggedOut
    }

    private val mobile=Mobile { json(it.path,it.body?.let { fields -> Payload(fields) },it.list) }
    private fun pages(path:String)=mobile.pages(path)
    @Volatile private var index=DigestIndex()
    @Synchronized internal fun updateIndex():DigestIndex = mapped {
        verify()
        val next=mobile.sync(index)
        verify()
        index=next
        next
    }
    @Synchronized internal fun saveRecall(id:java.util.UUID,key:java.util.UUID,revision:Int,rows:List<RecallRow>,confirmed:Boolean) =
        mapped(wrote=true){mobile.saveRecall(id,key,revision,rows,confirmed)}
    @Synchronized fun suggestions(filter:Filters)=mapped { mobile.suggestions(filter) }
    @Synchronized internal fun folio(year:Int)=mapped { mobile.review(year) }

    @Synchronized fun load(): Shelf = mapped {
        verify()
        val home = mobile.home()
        val cards=mobile.cards()
        val records = mutableListOf<Record>()
        for (stage in home.getJSONArray("stages").objects()) {
            records += get("/api/stages/${safe(stage.getString("id"))}").record("stage")
        }
        for (trash in listOf(false, true)) {
            records += pages("/api/entries?trash=$trash").map { it.record("entry") }
            records += mobile.fragments(trash)
        }
        for (topic in array("/api/topics")) {
            records += get("/api/topics/${safe(topic.getString("id"))}").record("topic")
        }
        val drafts = array("/api/drafts").filter { it.text("kind") in draftKinds }.mapNotNull { summary ->
            val value = get("/api/drafts/" + safe(summary.getString("id")))
            if (value.text("kind")==summary.text("kind")) value.draft() else null
        }
        val sessions = get("/api/security/sessions").getJSONArray("items").objects().map {
            LoginSession(it.getString("handle"), it.getBoolean("current"),
                "建立 ${it.text("createdAt")}\n最近 ${it.text("lastSeenAt")}")
        }
        val names = mapOf(
            "LOGIN" to "登录", "LOGIN_THROTTLED" to "登录限流", "LOGOUT" to "退出",
            "SESSION_REVOKED" to "撤销会话", "OTHER_SESSIONS_REVOKED" to "撤销其他会话",
            "EXPORT_GENERATED" to "生成个人导出"
        )
        val events = pages("/api/security/events").map {
            val name = names[it.text("type")] ?: it.text("type")
            val result = if (it.text("result") == "SUCCESS") "成功" else "失败"
            "$name · $result\n${it.text("occurredAt")}"
        }
        val (status,bytes)=mobile.capacity()
        val backup=status.getJSONObject("systemBackup")
        val summary = if (backup.text("status") == "UNCONFIGURED") "自动与异地备份未配置，恢复未验证。"
            else "系统备份 · ${backup.text("status")} · ${backup.text("verification")}"
        val exports = pages("/api/backups/history").map {
            "已生成 · ${it.getLong("bytes")} 字节\n${it.text("generatedAt")}"
        }
        val target = home.optJSONObject("latestReflection")?.text("targetPath").orEmpty()
        val latest = records.firstOrNull { it.id.isNotEmpty() && target.contains(it.id) }?.id.orEmpty()
        verify()
        Shelf(records = records, drafts = drafts, sessions = sessions, events = events,
            exports = exports, backup = summary, latest = latest,photoBytes=bytes,
            anniversaries=home.objects("anniversaries").map{it.text("id")}.distinct().take(3),
            previews=records.filter{it.kind=="entry" && !it.deleted && cards[it.id]?.first==it.version}
                .associate{it.id to cards.getValue(it.id).second})
    }

    @Synchronized fun review(year:Int)=folio(year).total

    @Synchronized fun saveDraft(d: Draft): Draft {
        if (d.record.kind !in draftKinds) throw ApiError(400, "此类记录不能暂存。")
        val response = post("/api/drafts/${safe(d.id)}", d.payload())
        val saved = try { response.draft() } catch (_: Exception) {
            throw ApiError(0, "请重新核对草稿。", true, d)
        }
        if (saved.id != d.id || saved.key != d.key || saved.revision != d.revision + 1 ||
            saved.record.kind != d.record.kind || saved.record.id != d.record.id ||
            (d.record.id.isNotEmpty() && saved.record.version != d.record.version) ||
            saved.hadFiles != d.hadFiles || saved.uncertain != d.uncertain
        ) throw ApiError(409, "请重新核对草稿版本。", true, d)
        return saved
    }

    @Synchronized fun recover(d: Draft): Draft = mapped {
        val restored = post("/api/drafts/${safe(d.id)}/recover", JSONObject().put("revision", d.revision)).draft()
        if (restored.id != d.id || restored.key != d.key || restored.revision != d.revision ||
            (d.uncertain && !restored.uncertain) || (d.hadFiles && !restored.hadFiles)
        ) throw ApiError(409, "草稿已变化，请重新读取。")
        restored
    }

    @Synchronized fun discard(d: Draft) {
        post("/api/drafts/${safe(d.id)}/discard", JSONObject().put("revision", d.revision))
    }

    @Synchronized fun save(d: Draft, files: List<Upload> = emptyList(), parent: String = "entry"): String {
        val r = d.record
        if (d.uncertain || d.hadFiles || d.status !in setOf("CURRENT", "NEW")) {
            throw ApiError(409, "请先核对原提交，不能直接重试。", d.uncertain, d)
        }
        val kind = when (r.kind) {
            "convert" -> "fragment"
            "note" -> parent
            else -> r.kind
        }
        if (kind !in setOf("entry", "stage", "topic", "fragment")) throw ApiError(400, "未知记录类型。")
        val group = if (kind == "entry") "entries" else kind + "s"
        val suffix = when (r.kind) {
            "convert" -> "/${safe(r.id)}/convert"
            "note" -> "/${safe(r.id)}/reflections"
            else -> if (r.id.isBlank()) "" else "/${safe(r.id)}"
        }
        val fields = r.fields().put("submissionKey", d.key)
        if (r.kind != "note") fields.put("version", r.version)
        val usesMultipart = r.kind == "entry" || r.kind == "fragment"
        if (files.isNotEmpty() && (!usesMultipart || r.photos.size + files.size > 6)) {
            throw ApiError(400, "无法添加这些照片，请检查可用数量。")
        }
        val body = if (usesMultipart) multipart(fields, files) else Payload(fields)

        // A process death between sending the first byte and receiving the result must never
        // turn a photo upload into a text-only retry. Save and validate the marker first.
        val checkpoint = if (files.isEmpty()) null else {
            val frozen = d.copy(uncertain = true, hadFiles = true)
            try { saveDraft(frozen) } catch (e: ApiError) {
                if (e.uncertain) throw ApiError(e.status, "带图草稿状态待核对，尚未上传原图。", true, frozen)
                throw e
            }
        }
        val id = try {
            val response = json("/api/$group$suffix", body) as JSONObject
            response.optJSONObject(kind)?.text("id")?.takeIf(segment::matches)
                ?: throw ApiError(0, "保存结果待核对。", true)
        } catch (e: ApiError) {
            if (checkpoint != null) {
                throw ApiError(e.status, "请核对带图提交和草稿，不能仅按文字重试。", true, checkpoint)
            }
            if (!e.uncertain) throw e
            val frozen = d.copy(uncertain = true)
            val saved = if (r.kind in draftKinds && !closed) {
                runCatching { saveDraft(frozen) }.getOrDefault(frozen)
            } else frozen
            throw ApiError(e.status, e.message, true, saved)
        }
        // A confirmed write must not become a retry just because draft cleanup failed.
        val previous = checkpoint ?: d
        if (previous.revision > 0) runCatching { discard(previous) }
        return id
    }

    @Synchronized fun change(op: String, r: Record, key: String = "", dedicated:Boolean=false) {
        if (op == "star" && r.kind == "entry" && r.id.isNotEmpty()) {
            if(dedicated) mapped(wrote=true){mobile.highlight(r)} else save(Draft(record = r))
            return
        }
        val group = when (r.kind) {
            "entry" -> "entries"
            "fragment" -> "fragments"
            else -> throw ApiError(400, "请选择经历或片段。")
        }
        val suffix = when (op) {
            "trash", "restore" -> op
            "remove" -> "photos/${safe(key)}/remove"
            "restorePhoto" -> "photos/${safe(key)}/restore"
            else -> throw ApiError(400, "未知操作。")
        }
        post("/api/$group/${safe(r.id)}/$suffix", JSONObject().put("version", r.version))
    }

    @Synchronized fun photo(kind: String, id: String, full: Boolean, download: Boolean = false): Upload {
        val route = if (kind == "fragment") "/api/fragments/photos/" else "/media/"
        val path = "$route${safe(id)}?thumbnail=${!full}&download=$download"
        return request(path, accept = "image/*") { _, type, input ->
            if (type !in imageTypes) throw ApiError(0, "照片类型无效。")
            val bytes = input.bounded(8 * MIB)
            if (bytes.isEmpty()) throw ApiError(0, "照片为空。")
            Upload(bytes, type)
        }
    }

    /** Stream into the caller's selected destination. A history entry alone never proves success. */
    @Synchronized fun export(out: OutputStream): Long =
        request("/api/export", Payload(JSONObject()), "application/zip, application/json") { _, type, input ->
            if (type !in setOf("application/zip", "application/x-zip-compressed")) {
                throw ApiError(0, "导出格式错误，未保存。", true)
            }
            // ExportService writes a ZIP with no comment. Require a complete end record even on
            // chunked HTTP responses where a server-side stream error can follow the 200 status.
            val first = java.io.DataInputStream(input)
            if (first.readInt() != 0x504b0304) throw IOException("Not a ZIP")
            out.write(byteArrayOf(80, 75, 3, 4))
            var bytes = 4L
            val buffer = ByteArray(32 * 1024)
            val tail = ByteArray(22)
            while (true) {
                active()
                val n = input.read(buffer)
                if (n < 0) break
                val count = minOf(n, tail.size)
                if (count < tail.size) tail.copyInto(tail, 0, count)
                buffer.copyInto(tail, tail.size - count, n - count, n)
                out.write(buffer, 0, n)
                bytes += n
            }
            if (!tail.copyOfRange(0, 4).contentEquals(byteArrayOf(80, 75, 5, 6))) {
                throw ApiError(0, "ZIP 文件不完整，不能作为备份。", true)
            }
            out.flush()
            bytes
        }
}
