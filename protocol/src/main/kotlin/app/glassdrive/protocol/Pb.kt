package app.glassdrive.protocol

import java.io.ByteArrayOutputStream

/** Tiny protobuf writer/reader, enough for the handful of messages the handshake needs. */
object Pb {
    class Writer {
        private val out = ByteArrayOutputStream()

        private fun varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        fun uint(field: Int, value: Long) = apply { varint((field shl 3).toLong()); varint(value) }
        fun bool(field: Int, value: Boolean) = uint(field, if (value) 1 else 0)
        fun bytes(field: Int, value: ByteArray) = apply {
            varint(((field shl 3) or 2).toLong()); varint(value.size.toLong()); out.write(value)
        }
        fun str(field: Int, value: String) = bytes(field, value.toByteArray())
        fun msg(field: Int, value: Writer) = bytes(field, value.toByteArray())
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Field(val number: Int, val wireType: Int, val varint: Long, val bytes: ByteArray?) {
        val string get() = bytes?.toString(Charsets.UTF_8)
    }

    fun parse(data: ByteArray): List<Field> {
        val fields = ArrayList<Field>()
        var i = 0
        fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                require(i < data.size) { "truncated varint" }
                val b = data[i++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 64) { "varint too long" }
            }
        }
        while (i < data.size) {
            val key = readVarint()
            val number = (key ushr 3).toInt()
            when (val wt = (key and 7).toInt()) {
                0 -> fields += Field(number, wt, readVarint(), null)
                1 -> { require(i + 8 <= data.size); fields += Field(number, wt, 0, data.copyOfRange(i, i + 8)); i += 8 }
                2 -> {
                    val len = readVarint().toInt()
                    require(len >= 0 && i + len <= data.size) { "bad length" }
                    fields += Field(number, wt, 0, data.copyOfRange(i, i + len)); i += len
                }
                5 -> { require(i + 4 <= data.size); fields += Field(number, wt, 0, data.copyOfRange(i, i + 4)); i += 4 }
                else -> throw IllegalArgumentException("wire type $wt")
            }
        }
        return fields
    }

    fun List<Field>.str(number: Int) = firstOrNull { it.number == number }?.string
    fun List<Field>.uint(number: Int) = firstOrNull { it.number == number }?.varint

    /** Human-readable dump of an unknown message, nested messages guessed. */
    fun dump(data: ByteArray, indent: String = ""): String = buildString {
        val fields = runCatching { parse(data) }.getOrNull() ?: return "$indent<${data.size} bytes>\n"
        for (f in fields) {
            when {
                f.wireType == 0 -> append("$indent${f.number}: ${f.varint}\n")
                f.bytes == null -> {}
                f.wireType == 2 && f.bytes.isNotEmpty() && f.bytes.all { it in 32..126 } ->
                    append("$indent${f.number}: \"${f.string}\"\n")
                f.wireType == 2 && runCatching { parse(f.bytes) }.isSuccess && f.bytes.isNotEmpty() ->
                    append("$indent${f.number} {\n").append(dump(f.bytes, "$indent  ")).append("$indent}\n")
                else -> append("$indent${f.number}: <${f.bytes.size} bytes>\n")
            }
        }
    }
}
