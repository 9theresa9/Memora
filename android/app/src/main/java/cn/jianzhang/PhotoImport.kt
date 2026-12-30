package cn.jianzhang

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

private const val MAX_BYTES = 8 * 1024 * 1024

private class PhotoProblem(val reason: String) : Exception()

// A provider can return an unknown length. Never read an unbounded stream or trust its file name.
private fun readPhoto(resolver: ContentResolver, uri: Uri): Upload {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw PhotoProblem("照片来源不可用。")
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32768)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) throw PhotoProblem("照片读取中断。")
            if (output.size() + n > MAX_BYTES) throw PhotoProblem("单张照片不能超过 8 MiB。")
            output.write(buffer, 0, n)
        }
        output.toByteArray()
    } ?: throw PhotoProblem("没有读取照片的权限。")
    return prepareOriginal(bytes)
}

// The decoded image is only used for display. Upload preserves the provider's original bytes.
internal fun prepareOriginal(bytes: ByteArray): Upload {
    if (bytes.size !in 1..MAX_BYTES) throw PhotoProblem("单张照片不能超过 8 MiB。")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val type = when (bounds.outMimeType) {
        "image/png" -> "image/png"
        "image/jpeg" -> "image/jpeg"
        "image/heif", "image/heic" -> heifType(bytes)
        else -> throw PhotoProblem("请选择本机可读取的 JPEG、PNG 或静态 HEIC、HEIF。")
    }
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w !in 1..10000 || h !in 1..10000 || w.toLong() * h > 20_000_000) {
        throw PhotoProblem("照片单边不能超过 10,000 像素，且总像素不超过 2,000 万。")
    }
    return Upload(bytes, type)
}

private fun heifType(bytes: ByteArray): String {
    fun reject(): Nothing = throw PhotoProblem("仅支持静态 HEIC 或 HEIF 原片。")
    if (bytes.size < 16 || String(bytes, 4, 4, Charsets.US_ASCII) != "ftyp") reject()
    val end = ByteBuffer.wrap(bytes).int
    if (end !in 16..minOf(bytes.size, 4096) || end % 4 != 0) reject()
    val brands = (8 until end step 4).filterNot { it == 12 }
        .map { String(bytes, it, 4, Charsets.US_ASCII) }
    if (brands.any { it in setOf("avif", "avis", "hevc", "hevx", "hevm", "hevs", "msf1") }) reject()
    if (brands.none { it in setOf("mif1", "heic", "heix", "heim", "heis") }) reject()
    return if (brands.first() == "mif1") "image/heif" else "image/heic"
}

@Composable
internal fun rememberPhotoImport(j: Journal, draft: Draft): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val slots = 6 - draft.record.photos.size - j.pending.size
    // This value binds a returning activity result to its originating editor across rotation.
    // No URI, credential, photo bytes or draft text enter saved instance state.
    var launched by rememberSaveable { mutableStateOf<String?>(null) }

    fun receive(uris: List<Uri>) {
        val id = launched ?: return
        launched = null
        fun active() = j.online && j.form.id == id && j.screen.name == "edit" && !j.needsCheck
        if (!active() || uris.isEmpty()) return
        if (uris.size > slots) {
            j.message("本次还能添加 $slots 张，请重新选择。原有选择已保留。")
            return
        }
        j.picking(true)
        // Enter the try/finally now. Even an immediate rotation must release the editor lock.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val files = withContext(Dispatchers.IO) { uris.map { readPhoto(resolver, it) } }
                if (active()) j.addFiles(files)
            } catch (cancelled: CancellationException) {
                if (active()) j.message("原片读取中断，本次未加入新照片，请重新选择。")
                throw cancelled
            } catch (error: Exception) {
                val reason = (error as? PhotoProblem)?.reason ?: "读取照片失败，请检查权限。"
                if (active()) j.message(reason + "本次未加入新照片，之前选好的照片仍保留。")
            } finally {
                if (j.form.id == id) j.picking(false)
            }
        }
    }
    val one = rememberLauncherForActivityResult(PickVisualMedia()) { receive(listOfNotNull(it)) }
    val many = rememberLauncherForActivityResult(PickMultipleVisualMedia(maxOf(2, slots))) { receive(it) }
    return {
        if (slots > 0 && !j.picking && !j.busy) {
            launched = draft.id
            try {
                val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                if (slots == 1) one.launch(request) else many.launch(request)
            } catch (_: Exception) {
                launched = null
                j.message("当前设备没有可用的照片选择器。")
            }
        }
    }
}

@Composable
internal fun Attachments(j: Journal, d: Draft, pick: (() -> Unit)?) {
    val saved = d.record.photos
    val used = saved.size + j.pending.size
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("照片  $used / 6", color = Ink)
        if (saved.isNotEmpty()) Caption("已保存 ${saved.size} 张，可在详情页移除或恢复。")
        if (j.sample) {
            Caption("体验账号只用合成风景，轻触可选中或取消。")
            repeat(2) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { col ->
                        val n = row * 3 + col
                        val key = n.toString()
                        val chosen = key in j.pending
                        val existing = key in saved
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .toggleable(value = chosen || existing, role = Role.Checkbox,
                                    enabled = !existing && (chosen || used < 6) && !j.busy,
                                    onValueChange = { j.select(key) }),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val frame = Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(10.dp))
                            Landscape(n, if (chosen) frame.border(3.dp, Brass, RoundedCornerShape(10.dp)) else frame)
                            val prefix = if (chosen) "✓ " else if (existing) "已有 " else ""
                            Caption(prefix + photoNames[n])
                        }
                    }
                }
            }
        } else if (pick != null) {
            Caption("支持 JPEG、PNG、静态 HEIC 或 HEIF。单张最多 8 MiB、2,000 万像素。原片可能包含拍摄位置。")
            OutlinedButton(onClick = pick, enabled = used < 6 && !j.picking && !j.busy) {
                Text(if (j.picking) "正在读取原片…" else "从照片图库选择")
            }
            j.pending.forEachIndexed { i, id ->
                val file = j.uploads[id] ?: return@forEachIndexed
                key(id) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
                            value = withContext(Dispatchers.IO) {
                                BitmapFactory.decodeByteArray(file.data, 0, file.data.size,
                                    BitmapFactory.Options().apply { inSampleSize = 16 })
                            }
                        }
                        bitmap?.let {
                            Image(it.asImageBitmap(), "待上传照片 ${i + 1}",
                                Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        }
                        Text("${file.ext.uppercase()} · ${file.data.size / 1024} KiB", Modifier.weight(1f), color = Ink)
                        TextButton(enabled = !j.busy && !j.picking, onClick = { j.select(id) }) { Text("取消选择") }
                    }
                }
            }
        }
        if (j.pending.isNotEmpty()) {
            TextButton(onClick = { j.clearSelection() }, enabled = !j.picking && !j.busy) { Text("取消全部选择") }
        }
    }
}
