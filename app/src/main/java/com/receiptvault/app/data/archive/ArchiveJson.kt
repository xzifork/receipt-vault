package com.receiptvault.app.data.archive

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.PushbackInputStream
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Writes and strictly reads manifest.json and receipts.json with the platform's streaming `android.util.JsonWriter` /
 * `JsonReader`. No new library.
 *
 * Reading is strict: every key is required, every value has exactly its type (`peek()` before every value, so a quoted
 * number is never accepted as a number), unknown and duplicate keys are refused, only whitespace may follow the
 * value, and UTF-8 is decoded with malformed input reported, never replaced. `skipValue()` is never used on archive
 * input. Any violation throws [ArchiveRefusedException] with [RestoreRefusal.DAMAGED] (or, for the manifest's
 * identity and version, [RestoreRefusal.NOT_BACKUP] and [RestoreRefusal.NEWER]).
 *
 * I/O errors of the underlying stream are not caught here; [ArchiveReader] classifies them.
 */
object ArchiveJson {

    private const val INDENT = "  "

    /** A JSON tree deeper than this is refused (a stack of `[` cannot exhaust the stack). */
    private const val MAX_DEPTH = 32

    private val INTEGER = Regex("-?(0|[1-9][0-9]*)")

    // ---- Writing ----

    /** Writes [manifest] to [out] (UTF-8, two-space indent) and flushes; [out] is not closed. */
    fun writeManifest(out: OutputStream, manifest: ArchiveManifest) {
        val json = jsonWriter(out)
        json.beginObject()
        json.name(ArchiveFormat.KEY_FORMAT).value(ArchiveFormat.FORMAT_ID)
        json.name(ArchiveFormat.KEY_FORMAT_VERSION).value(manifest.formatVersion.toLong())
        json.name(ArchiveFormat.KEY_EXPORTED_AT)
            .value(TimeCodec.format(manifest.exportedAt.epochMillis, manifest.exportedAt.offsetMinutes))
        json.name(ArchiveFormat.KEY_APP_VERSION_NAME).value(manifest.appVersionName)
        json.name(ArchiveFormat.KEY_APP_VERSION_CODE).value(manifest.appVersionCode)
        json.name(ArchiveFormat.KEY_RECEIPT_COUNT).value(manifest.receiptCount.toLong())
        json.name(ArchiveFormat.KEY_TRASHED_RECEIPT_COUNT).value(manifest.trashedReceiptCount.toLong())
        json.name(ArchiveFormat.KEY_PAGE_COUNT).value(manifest.pageCount.toLong())
        json.name(ArchiveFormat.KEY_IMAGE_BYTES).value(manifest.imageBytes)
        json.endObject()
        json.flush()
        out.write('\n'.code)
        out.flush()
    }

    /**
     * Streams [receipts] to [out] (UTF-8, two-space indent) and flushes; [out] is not closed. Every receipt must be
     * writable ([isWritable]); the exporter leaves out any that is not.
     */
    fun writeReceipts(out: OutputStream, receipts: Iterable<ArchiveReceipt>) {
        val json = jsonWriter(out)
        json.beginObject()
        json.name(ArchiveFormat.KEY_RECEIPTS)
        json.beginArray()
        for (receipt in receipts) writeReceipt(json, receipt)
        json.endArray()
        json.endObject()
        json.flush()
        out.write('\n'.code)
        out.flush()
    }

    private fun writeReceipt(json: JsonWriter, receipt: ArchiveReceipt) {
        json.beginObject()
        json.name(ArchiveFormat.KEY_UUID).value(receipt.uuid)
        json.name(ArchiveFormat.KEY_SOURCE).value(receipt.source)
        json.name(ArchiveFormat.KEY_CAPTURED_AT)
            .value(TimeCodec.format(receipt.capturedAtMillis, receipt.capturedOffsetMinutes))
        json.name(ArchiveFormat.KEY_ADDED_AT).value(TimeCodec.formatUtc(receipt.addedAtMillis))
        json.name(ArchiveFormat.KEY_UPDATED_AT).value(TimeCodec.formatUtc(receipt.updatedAtMillis))
        json.name(ArchiveFormat.KEY_DELETED_AT)
        if (receipt.deletedAtMillis == null) json.nullValue() else json.value(TimeCodec.formatUtc(receipt.deletedAtMillis))
        json.name(ArchiveFormat.KEY_NOTE)
        if (receipt.note == null) json.nullValue() else json.value(receipt.note)
        for ((key, value) in receipt.values.byKey()) {
            json.name(key)
            if (value == null) json.nullValue() else json.value(value)
        }
        json.name(ArchiveFormat.KEY_PAGES)
        json.beginArray()
        receipt.pages.forEachIndexed { position, page ->
            json.beginObject()
            json.name(ArchiveFormat.KEY_PAGE_ID).value(page.id)
            json.name(ArchiveFormat.KEY_PAGE_FILE).value(ArchiveFormat.pageEntryName(receipt.uuid, position, page.extension))
            json.name(ArchiveFormat.KEY_PAGE_BYTES).value(page.bytes)
            json.name(ArchiveFormat.KEY_PAGE_SHA256).value(page.sha256)
            json.endObject()
        }
        json.endArray()
        json.endObject()
    }

    /** The values of a receipt in the order of [ArchiveFormat.VALUE_KEYS]. */
    private fun ReceiptValues.byKey(): List<Pair<String, String?>> = ArchiveFormat.VALUE_KEYS.zip(
        listOf(manualMerchant, manualDate, manualTotal, manualSign, manualCurrency, assumedCurrency),
    )

    /**
     * Whether [receipt] can be written so that restore accepts it: a canonical uuid, a known source, times the format
     * can hold, a note that is valid UTF-16 (no lone surrogate, which UTF-8 cannot encode), and pages with canonical,
     * unique ids, known extensions, a size above zero and a SHA-256. Its values are not checked, because an invalid one
     * must never leave out the whole receipt: the exporter takes them from [exportedValues].
     */
    fun isWritable(receipt: ArchiveReceipt): Boolean =
        ReceiptFiles.isCanonicalUuid(receipt.uuid) &&
            receipt.source in ReceiptSource.ALL &&
            TimeCodec.canFormat(receipt.capturedAtMillis, receipt.capturedOffsetMinutes) &&
            TimeCodec.canFormat(receipt.addedAtMillis, 0) &&
            TimeCodec.canFormat(receipt.updatedAtMillis, 0) &&
            (receipt.deletedAtMillis == null || TimeCodec.canFormat(receipt.deletedAtMillis, 0)) &&
            (receipt.note == null || isWellFormedUtf16(receipt.note)) &&
            receipt.pages.map { it.id }.toSet().size == receipt.pages.size &&
            receipt.pages.all { ReceiptFiles.isCanonicalUuid(it.id) && it.bytes > 0 && ArchiveFormat.isSha256Hex(it.sha256) }

    /** [text] with every unpaired surrogate replaced by U+FFFD (the replacement character); unchanged otherwise. */
    fun replaceLoneSurrogates(text: String): String {
        if (isWellFormedUtf16(text)) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                out.append(c).append(text[i + 1])
                i += 2
                continue
            }
            out.append(if (Character.isSurrogate(c)) '\uFFFD' else c)
            i++
        }
        return out.toString()
    }

    /** True when [text] has no unpaired surrogate. */
    fun isWellFormedUtf16(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return false
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return false
            i++
        }
        return true
    }

    private fun jsonWriter(out: OutputStream): JsonWriter {
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return JsonWriter(OutputStreamWriter(out, encoder)).apply { setIndent(INDENT) }
    }

    // ---- Reading: manifest.json ----

    /**
     * Parses [bytes] (the whole manifest, at most [ArchiveFormat.MANIFEST_MAX_BYTES]). First into name/value pairs,
     * then checks `format` and `format_version`, and only then the other fields, so a newer manifest with new fields is
     * reported as [RestoreRefusal.NEWER], never as damaged.
     */
    fun readManifest(bytes: ByteArray): ArchiveManifest {
        val pairs = try {
            val json = jsonReader(ByteArrayInputStream(bytes))
            val value = readAny(json, 0)
            requireEnd(json)
            value as? JsonValue.Obj ?: throw damaged("manifest.json is not an object")
        } catch (e: ArchiveRefusedException) {
            throw e
        } catch (e: IOException) {
            throw damaged("manifest.json is not valid JSON", e)
        } catch (e: IllegalStateException) {
            throw damaged("manifest.json is not valid JSON", e)
        } catch (e: NumberFormatException) {
            throw damaged("manifest.json is not valid JSON", e)
        }
        val format = pairs.single(ArchiveFormat.KEY_FORMAT)
        if (format !is JsonValue.Str || format.value != ArchiveFormat.FORMAT_ID) {
            throw ArchiveRefusedException(RestoreRefusal.NOT_BACKUP, "manifest.json has no Receipt Vault format id")
        }
        val versionValue = pairs.single(ArchiveFormat.KEY_FORMAT_VERSION)
            ?: throw damaged("format_version is missing")
        val version = (versionValue as? JsonValue.Num)?.literal?.let(::integerOrNull)
            ?: throw damaged("format_version is not an integer")
        if (version > ArchiveFormat.CURRENT_VERSION) {
            throw ArchiveRefusedException(RestoreRefusal.NEWER, "format_version $version is newer than ${ArchiveFormat.CURRENT_VERSION}")
        }
        if (version < 1) throw damaged("format_version $version is invalid")
        if (pairs.duplicates.isNotEmpty()) throw damaged("Duplicate keys in manifest.json: ${pairs.duplicates}")
        val unknown = pairs.entries.map { it.first } - ArchiveFormat.MANIFEST_KEYS.toSet()
        if (unknown.isNotEmpty()) throw damaged("Unknown keys in manifest.json: $unknown")
        val exportedAt = TimeCodec.parse(pairs.string(ArchiveFormat.KEY_EXPORTED_AT))
            ?: throw damaged("exported_at is not a valid time")
        return ArchiveManifest(
            formatVersion = version.toInt(),
            exportedAt = exportedAt,
            appVersionName = pairs.string(ArchiveFormat.KEY_APP_VERSION_NAME),
            appVersionCode = pairs.long(ArchiveFormat.KEY_APP_VERSION_CODE),
            receiptCount = pairs.count(ArchiveFormat.KEY_RECEIPT_COUNT),
            trashedReceiptCount = pairs.count(ArchiveFormat.KEY_TRASHED_RECEIPT_COUNT),
            pageCount = pairs.count(ArchiveFormat.KEY_PAGE_COUNT),
            imageBytes = pairs.long(ArchiveFormat.KEY_IMAGE_BYTES).also { if (it < 0) throw damaged("image_bytes < 0") },
        )
    }

    private sealed interface JsonValue {
        data class Str(val value: String) : JsonValue
        data class Num(val literal: String) : JsonValue
        data class Bool(val value: Boolean) : JsonValue
        data object Null : JsonValue
        data class Arr(val items: List<JsonValue>) : JsonValue
        class Obj(val entries: List<Pair<String, JsonValue>>, val duplicates: Set<String>) : JsonValue {
            fun single(key: String): JsonValue? = entries.firstOrNull { it.first == key }?.second

            fun string(key: String): String =
                (single(key) as? JsonValue.Str)?.value ?: throw damaged("$key is missing or not a string")

            fun long(key: String): Long =
                (single(key) as? JsonValue.Num)?.literal?.let(::integerOrNull)
                    ?: throw damaged("$key is missing or not an integer")

            fun count(key: String): Int {
                val value = long(key)
                if (value < 0 || value > Int.MAX_VALUE) throw damaged("$key is out of range")
                return value.toInt()
            }
        }
    }

    /** Any JSON value as a tree, bounded in depth; never skips anything. */
    private fun readAny(json: JsonReader, depth: Int): JsonValue {
        if (depth > MAX_DEPTH) throw damaged("JSON nested too deeply")
        return when (json.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                json.beginObject()
                val entries = mutableListOf<Pair<String, JsonValue>>()
                val seen = HashSet<String>()
                val duplicates = LinkedHashSet<String>()
                while (json.hasNext()) {
                    val name = json.nextName()
                    if (!seen.add(name)) duplicates += name
                    entries += name to readAny(json, depth + 1)
                }
                json.endObject()
                JsonValue.Obj(entries, duplicates)
            }
            JsonToken.BEGIN_ARRAY -> {
                json.beginArray()
                val items = mutableListOf<JsonValue>()
                while (json.hasNext()) items += readAny(json, depth + 1)
                json.endArray()
                JsonValue.Arr(items)
            }
            JsonToken.STRING -> JsonValue.Str(json.nextString())
            JsonToken.NUMBER -> JsonValue.Num(json.nextString())
            JsonToken.BOOLEAN -> JsonValue.Bool(json.nextBoolean())
            JsonToken.NULL -> {
                json.nextNull()
                JsonValue.Null
            }
            else -> throw damaged("Unexpected JSON token")
        }
    }

    // ---- Reading: receipts.json ----

    /**
     * Parses receipts.json from [input] (already capped by the caller) and checks every index rule that concerns it:
     * required keys, exact types, canonical and unique uuids, known sources, valid times, page ids canonical and unique
     * within their receipt, page `file` names exactly `receipts/<uuid>/<position + 1>.<ext>` with a known extension,
     * `bytes` > 0 and `sha256` as 64 lowercase hex digits; and every value in its stored form. [version] is the
     * manifest's `format_version`: a receipt has exactly the keys of that version.
     */
    fun readReceipts(input: InputStream, version: Int): List<ArchiveReceipt> = try {
        val json = jsonReader(input)
        json.expect(JsonToken.BEGIN_OBJECT)
        json.beginObject()
        var receipts: List<ArchiveReceipt>? = null
        while (json.hasNext()) {
            val name = json.nextName()
            if (name != ArchiveFormat.KEY_RECEIPTS) throw damaged("Unknown key in receipts.json: $name")
            if (receipts != null) throw damaged("Duplicate key in receipts.json: $name")
            receipts = readReceiptArray(json, ArchiveFormat.receiptKeys(version))
        }
        json.endObject()
        requireEnd(json)
        receipts ?: throw damaged("receipts.json has no receipts")
    } catch (e: ArchiveRefusedException) {
        throw e
    } catch (e: CharacterCodingException) {
        throw damaged("receipts.json is not valid UTF-8", e)
    } catch (e: IOException) {
        // Malformed JSON, an early end, or a ZIP error inside the entry. The source's own read errors never get here:
        // ArchiveReader carries them as unchecked exceptions.
        throw damaged("receipts.json is not valid JSON", e)
    } catch (e: IllegalStateException) {
        throw damaged("receipts.json is not valid JSON", e)
    } catch (e: NumberFormatException) {
        throw damaged("receipts.json is not valid JSON", e)
    }

    private fun readReceiptArray(json: JsonReader, keys: List<String>): List<ArchiveReceipt> {
        json.expect(JsonToken.BEGIN_ARRAY)
        json.beginArray()
        val receipts = mutableListOf<ArchiveReceipt>()
        val uuids = HashSet<String>()
        while (json.hasNext()) {
            val receipt = readReceipt(json, keys)
            if (!uuids.add(receipt.uuid)) throw damaged("Duplicate receipt uuid ${receipt.uuid}")
            receipts += receipt
        }
        json.endArray()
        return receipts
    }

    private fun readReceipt(json: JsonReader, keys: List<String>): ArchiveReceipt {
        json.expect(JsonToken.BEGIN_OBJECT)
        json.beginObject()
        val seen = HashSet<String>()
        var uuid: String? = null
        var source: String? = null
        var capturedAt: TimeCodec.ParsedTime? = null
        var addedAt: Long? = null
        var updatedAt: Long? = null
        var deletedAt: Long? = null
        var note: String? = null
        val values = HashMap<String, String?>()
        var rawPages: List<RawPage>? = null
        while (json.hasNext()) {
            val name = json.nextName()
            if (!seen.add(name)) throw damaged("Duplicate key in a receipt: $name")
            if (name !in keys) throw damaged("Unknown key in a receipt: $name")
            when (name) {
                ArchiveFormat.KEY_UUID -> uuid = json.string()
                ArchiveFormat.KEY_SOURCE -> source = json.string()
                ArchiveFormat.KEY_CAPTURED_AT -> capturedAt = json.time()
                ArchiveFormat.KEY_ADDED_AT -> addedAt = json.time().epochMillis
                ArchiveFormat.KEY_UPDATED_AT -> updatedAt = json.time().epochMillis
                ArchiveFormat.KEY_DELETED_AT -> deletedAt = json.nullOr { json.time().epochMillis }
                ArchiveFormat.KEY_NOTE -> note = json.nullOr { json.string() }
                ArchiveFormat.KEY_PAGES -> rawPages = readPages(json)
                else -> values[name] = json.nullOr { json.string() }
            }
        }
        json.endObject()
        val missing = keys - seen
        if (missing.isNotEmpty()) throw damaged("Missing keys in a receipt: $missing")
        val receiptUuid = uuid!!
        if (!ReceiptFiles.isCanonicalUuid(receiptUuid)) throw damaged("Not a canonical receipt uuid: '$receiptUuid'")
        if (source !in ReceiptSource.ALL) throw damaged("Unknown source '$source' of receipt $receiptUuid")
        val pages = rawPages!!.mapIndexed { position, raw -> raw.toPage(receiptUuid, position) }
        if (pages.map { it.id }.toSet().size != pages.size) throw damaged("Duplicate page id in receipt $receiptUuid")
        return ArchiveReceipt(
            uuid = receiptUuid,
            source = source!!,
            capturedAtMillis = capturedAt!!.epochMillis,
            capturedOffsetMinutes = capturedAt.offsetMinutes,
            addedAtMillis = addedAt!!,
            updatedAtMillis = updatedAt!!,
            deletedAtMillis = deletedAt,
            note = note,
            values = values.toReceiptValues(receiptUuid),
            pages = pages,
        )
    }

    /** The values read by key; refuses the file when one is not in its stored form, before anything is added. */
    private fun Map<String, String?>.toReceiptValues(receiptUuid: String): ReceiptValues {
        val values = ReceiptValues(
            manualMerchant = get(ArchiveFormat.KEY_MANUAL_MERCHANT),
            manualDate = get(ArchiveFormat.KEY_MANUAL_DATE),
            manualTotal = get(ArchiveFormat.KEY_MANUAL_TOTAL),
            manualSign = get(ArchiveFormat.KEY_MANUAL_SIGN),
            manualCurrency = get(ArchiveFormat.KEY_MANUAL_CURRENCY),
            assumedCurrency = get(ArchiveFormat.KEY_ASSUMED_CURRENCY),
        )
        if (exportedValues(values) != values) throw damaged("Invalid value in receipt $receiptUuid")
        return values
    }

    private class RawPage(val id: String, val file: String, val bytes: Long, val sha256: String) {
        fun toPage(receiptUuid: String, position: Int): ArchivePage {
            if (!ReceiptFiles.isCanonicalUuid(id)) throw damaged("Not a canonical page id: '$id'")
            val prefix = "${ArchiveFormat.IMAGES_PREFIX}$receiptUuid/${position + 1}."
            if (!file.startsWith(prefix)) throw damaged("Unexpected page file '$file'")
            val extension = file.substring(prefix.length)
            if (extension !in ReceiptFiles.KNOWN_EXTENSIONS) throw damaged("Unknown page extension in '$file'")
            if (bytes <= 0) throw damaged("Page size must be above zero: '$file'")
            if (!ArchiveFormat.isSha256Hex(sha256)) throw damaged("Not a SHA-256: '$file'")
            return ArchivePage(id = id, extension = extension, bytes = bytes, sha256 = sha256)
        }
    }

    private fun readPages(json: JsonReader): List<RawPage> {
        json.expect(JsonToken.BEGIN_ARRAY)
        json.beginArray()
        val pages = mutableListOf<RawPage>()
        while (json.hasNext()) {
            json.expect(JsonToken.BEGIN_OBJECT)
            json.beginObject()
            val seen = HashSet<String>()
            var id: String? = null
            var file: String? = null
            var bytes: Long? = null
            var sha256: String? = null
            while (json.hasNext()) {
                val name = json.nextName()
                if (!seen.add(name)) throw damaged("Duplicate key in a page: $name")
                when (name) {
                    ArchiveFormat.KEY_PAGE_ID -> id = json.string()
                    ArchiveFormat.KEY_PAGE_FILE -> file = json.string()
                    ArchiveFormat.KEY_PAGE_BYTES -> bytes = json.integer()
                    ArchiveFormat.KEY_PAGE_SHA256 -> sha256 = json.string()
                    else -> throw damaged("Unknown key in a page: $name")
                }
            }
            json.endObject()
            val missing = ArchiveFormat.PAGE_KEYS - seen
            if (missing.isNotEmpty()) throw damaged("Missing keys in a page: $missing")
            pages += RawPage(id!!, file!!, bytes!!, sha256!!)
        }
        json.endArray()
        return pages
    }

    // ---- Shared reading helpers ----

    /**
     * A strict reader over [input]: UTF-8 with malformed input reported, and no byte order mark (which
     * `android.util.JsonReader` would otherwise skip silently).
     */
    private fun jsonReader(input: InputStream): JsonReader {
        val pushback = PushbackInputStream(input, BOM.size)
        val head = ByteArray(BOM.size)
        var filled = 0
        while (filled < head.size) {
            val n = pushback.read(head, filled, head.size - filled)
            if (n < 0) break
            filled += n
        }
        if (filled == BOM.size && head.contentEquals(BOM)) throw damaged("JSON starts with a byte order mark")
        if (filled > 0) pushback.unread(head, 0, filled)
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return JsonReader(InputStreamReader(pushback, decoder)).apply { isLenient = false }
    }

    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    /** Only whitespace may follow the top-level value. */
    private fun requireEnd(json: JsonReader) {
        if (json.peek() != JsonToken.END_DOCUMENT) throw damaged("Content after the JSON value")
    }

    private fun JsonReader.expect(token: JsonToken) {
        val actual = peek()
        if (actual != token) throw damaged("Expected $token, found $actual")
    }

    private fun JsonReader.string(): String {
        expect(JsonToken.STRING)
        return nextString()
    }

    /** An unquoted integer literal (never `1.0`, `1e3`, `01` or a quoted number) that fits a Long. */
    private fun JsonReader.integer(): Long {
        expect(JsonToken.NUMBER)
        val literal = nextString()
        return integerOrNull(literal) ?: throw damaged("Not an integer: $literal")
    }

    private fun JsonReader.time(): TimeCodec.ParsedTime {
        val text = string()
        return TimeCodec.parse(text) ?: throw damaged("Not a valid time: '$text'")
    }

    private inline fun <T> JsonReader.nullOr(read: () -> T): T? =
        if (peek() == JsonToken.NULL) {
            nextNull()
            null
        } else {
            read()
        }

    private fun integerOrNull(literal: String): Long? =
        if (INTEGER.matches(literal)) literal.toLongOrNull() else null

    private fun damaged(message: String, cause: Throwable? = null) =
        ArchiveRefusedException(RestoreRefusal.DAMAGED, message, cause)
}
