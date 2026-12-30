package cn.jianzhang

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream

/** Only the disposable Spring/H2 instance forwarded with adb reverse. */
class ApiTest {
    private val endpoint = "https://localhost:18443"

    private fun login(suffix: String) = JournalApi(endpoint).also {
        val name = "ios-sample-$suffix"
        assertEquals(name, it.login(name, "synthetic-only-$name"))
    }

    private fun status(expected: Int, action: () -> Unit) {
        try {
            action()
            fail("Expected HTTP $expected")
        } catch (error: ApiError) {
            assertEquals(expected, error.status)
        }
    }

    @Test fun rejectUnsafeOriginsBeforeNetwork() {
        listOf("http://localhost:18443", "https://user@localhost", "$endpoint/other",
            "$endpoint?key=example", "$endpoint#login").forEach { status(400) { JournalApi(it) } }
    }

    @Test fun roundTrip() {
        val fixture = InstrumentationRegistry.getInstrumentation().context.assets.open("photo-roundtrip.json")
        val sample = fixture.bufferedReader().use { JSONObject(it.readText()) }
        val originals = sample.getJSONArray("originalsBase64")
        val encoded = List(originals.length()) { originals.getString(it) }.sorted()
        assertEquals("files", sample.getString("multipartField"))
        assertEquals(sample.getInt("expectedCount"), encoded.size)
        val mime = sample.getString("mime")
        val files = encoded.map {
            val bytes = Base64.getDecoder().decode(it)
            val upload = prepareOriginal(bytes)
            assertEquals(mime, upload.mime)
            assertArrayEquals(bytes, upload.data)
            upload
        }
        val body = sample.getString("fragmentBody")
        println("Shared contract: ${sample.getString("caseID")}")

        val a = login("a")
        val b = login("b")
        try {
            fun read(id: String) = requireNotNull(a.load().find(id))
            fun checkPhotos(record: Record) {
                val received = record.photos.map { id ->
                    val original = a.photo(record.kind, id, full = true, download = true)
                    assertEquals(mime, original.mime)
                    assertTrue(a.photo(record.kind, id, full = false).data.isNotEmpty())
                    Base64.getEncoder().encodeToString(original.data)
                }
                assertEquals(encoded, received.sorted())
            }
            val stage = a.save(Draft(Record("stage", title = "Android 联调", ongoing = true)))
            a.save(Draft(Record("note", id = stage, body = "章节感悟")), parent = "stage")
            assertEquals("章节感悟", read(stage).notes.first().text)
            val entry = Record("entry", title = "初夏", body = "原文", stage = stage, date = "2026-06", precision = "MONTH")
            val draft = a.saveDraft(Draft(entry))
            assertEquals(1, draft.revision)
            assertEquals(entry.date, a.recover(draft).record.date)
            val id = a.save(draft, files)
            val first = read(id)
            assertEquals(entry.body, first.body)
            assertEquals(entry.date, first.date)
            assertTrue(a.review(2026) > 0)
            assertFalse(a.load().drafts.any { it.id == draft.id })
            checkPhotos(first)
            assertNull(b.load().find(id))
            status(404) { b.photo("entry", first.photos.first(), full = true) }
            status(409) { a.change("trash", first.copy(version = first.version + 1)) }
            a.change("star", first.copy(star = true))
            assertTrue(read(id).star)
            a.change("remove", read(id), first.photos.first())
            val reduced = read(id)
            assertEquals(files.size - 1, reduced.photos.size)
            a.change("restorePhoto", reduced, reduced.removed.single())
            checkPhotos(read(id))
            a.save(Draft(Record("note", id = id, body = "后来")))
            assertEquals("后来", read(id).notes.first().text)
            assertEquals(entry.body, read(id).body)

            val fragmentId = a.save(Draft(Record("fragment", body = body)), files)
            val source = read(fragmentId)
            checkPhotos(source)
            a.save(Draft(Record("convert", id = fragmentId, stage = stage, version = source.version)))
            val converted = read(fragmentId)
            checkPhotos(converted)
            a.change("trash", converted)
            val trashed = read(fragmentId)
            assertTrue(trashed.deleted)
            val linked = read(converted.converted)
            assertEquals(body, linked.body)
            checkPhotos(linked)
            a.change("restore", trashed)
            val retained = read(fragmentId)
            assertEquals(linked.id, retained.converted)
            checkPhotos(retained)
            checkPhotos(read(linked.id))

            val topic = a.save(Draft(Record("topic", title = "随记", links = listOf(linked.id, id))))
            a.change("trash", read(id))
            assertEquals(listOf(linked.id, id), read(topic).links)
            a.change("restore", read(id))
            assertFalse(read(id).deleted)
            val frozen = a.saveDraft(Draft(Record("fragment", body = body), hadFiles = true, uncertain = true))
            val pending = a.recover(frozen)
            assertTrue(pending.hadFiles && pending.uncertain)
            status(409) { a.save(pending) }
            status(409) { a.saveDraft(pending.copy(hadFiles = false, uncertain = false)) }
            a.discard(pending)

            val before = a.load().exports.size
            val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            val output = File.createTempFile("local-export-", ".zip", cache)
            val names = mutableSetOf<String>()
            try {
                val bytes = output.outputStream().use { a.export(it) }
                assertEquals(output.length(), bytes)
                ZipInputStream(output.inputStream()).use { zip ->
                    while (true) {
                        val member = zip.nextEntry ?: break
                        names.add(member.name)
                        if (member.name == "manifest.json") {
                            val manifest = JSONObject(String(zip.readBytes(), Charsets.UTF_8))
                            assertEquals("jianzhang-life-archive", manifest.getString("format"))
                        }
                        zip.closeEntry()
                    }
                }
            } finally {
                output.delete()
            }
            assertTrue("manifest.json" in names)
            assertTrue("entries/$id.json" in names)
            assertTrue(names.any { it.startsWith("photos/$id/") && it.endsWith(".png") })
            assertEquals(before + 1, a.load().exports.size)
            assertTrue(a.load().events.isNotEmpty())
            login("a").use { second ->
                val other = second.load().sessions.single { it.current }
                assertFalse(a.revoke(other.handle))
                status(401) { second.verify() }
            }
            assertFalse(a.revoke(""))
            a.logout()
            status(401) { a.verify() }
            b.verify()
            b.logout()
        } finally {
            a.close()
            b.close()
        }
    }
}
