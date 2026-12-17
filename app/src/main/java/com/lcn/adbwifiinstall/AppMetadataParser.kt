package com.lcn.adbwifiinstall

/**
 * Giải mã tối giản AndroidManifest.xml dạng nhị phân và resources.arsc để lấy
 * tên hiển thị thật (label) và đường dẫn icon của ứng dụng trên máy nhận.
 * Thuần Kotlin (đọc byte LE), không phụ thuộc Android API ngoài dữ liệu đã tải.
 */
object AppMetadataParser {

    sealed interface TypedValue {
        data class Str(val value: String) : TypedValue
        data class Ref(val resId: Int) : TypedValue
    }

    data class XmlElement(val name: String, val attrs: Map<String, TypedValue>)

    private fun u16(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or ((data[off + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or ((data[off + 1].toInt() and 0xFF) shl 8) or
            ((data[off + 2].toInt() and 0xFF) shl 16) or ((data[off + 3].toInt() and 0xFF) shl 24)

    fun parseStringPool(data: ByteArray, base: Int): Pair<List<String>, Int> {
        val headerSize = u16(data, base + 2)
        val size = u32(data, base + 4)
        val stringCount = u32(data, base + 8)
        val flags = u32(data, base + 16)
        val stringsStart = u32(data, base + 20)
        val utf8 = flags and 0x100 != 0
        val strings = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val rel = u32(data, base + headerSize + 4 * i)
            var p = base + stringsStart + rel
            if (utf8) {
                fun readLen(pos: Int): Pair<Int, Int> {
                    val first = data[pos].toInt() and 0xFF
                    return if (first and 0x80 != 0) {
                        ((first and 0x7F) shl 8 or (data[pos + 1].toInt() and 0xFF)) to (pos + 2)
                    } else {
                        first to (pos + 1)
                    }
                }
                val afterChars = readLen(p).second
                val (byteLen, start) = readLen(afterChars)
                strings.add(String(data, start, byteLen, Charsets.UTF_8))
            } else {
                var charLen = u16(data, p)
                p += 2
                if (charLen and 0x8000 != 0) {
                    charLen = ((charLen and 0x7FFF) shl 16) or u16(data, p)
                    p += 2
                }
                strings.add(String(data, p, charLen * 2, Charsets.UTF_16LE))
            }
        }
        return strings to size
    }

    /** Mọi start-element trong binary XML, kèm attr đã giải mã kiểu string/reference. */
    fun parseXmlElements(data: ByteArray): List<XmlElement> {
        if (data.size < 8) return emptyList()
        val elements = mutableListOf<XmlElement>()
        var pool: List<String>? = null
        var pos = u16(data, 2)
        while (pos + 8 <= data.size) {
            val type = u16(data, pos)
            val size = u32(data, pos + 4)
            if (size <= 0) break
            when (type) {
                0x0001 -> pool = parseStringPool(data, pos).first
                0x0102 -> {
                    val strings = pool
                    if (strings != null && pos + 36 <= data.size) {
                        val nameIdx = u32(data, pos + 20)
                        val elementName = strings.getOrNull(nameIdx) ?: ""
                        val attrStart = u16(data, pos + 24)
                        val attrSize = u16(data, pos + 26)
                        val attrCount = u16(data, pos + 28)
                        val attrsBase = pos + 16 + attrStart
                        val attrs = mutableMapOf<String, TypedValue>()
                        for (i in 0 until attrCount) {
                            val a = attrsBase + i * attrSize
                            if (a + 20 > data.size) break
                            val aNameIdx = u32(data, a + 4)
                            val aRaw = u32(data, a + 8)
                            val dataType = data[a + 15].toInt() and 0xFF
                            val dataVal = u32(data, a + 16)
                            val aName = strings.getOrNull(aNameIdx) ?: continue
                            val typed: TypedValue? = when (dataType) {
                                0x03 -> strings.getOrNull(dataVal)?.let { TypedValue.Str(it) }
                                0x01 -> TypedValue.Ref(dataVal)
                                else -> null
                            }
                            val value = typed ?: if (aRaw != -1) strings.getOrNull(aRaw)?.let { TypedValue.Str(it) } else null
                            if (value != null) attrs[aName] = value
                        }
                        elements.add(XmlElement(elementName, attrs))
                    }
                }
            }
            pos += size
        }
        return elements
    }

    /**
     * Lấy các giá trị chuỗi của những resource-id chỉ định trong resources.arsc.
     * Trả về map resId -> danh sách giá trị (khử trùng, giữ thứ tự xuất hiện theo config).
     */
    fun parseArscStrings(data: ByteArray, wantedIds: Set<Int>): Map<Int, List<String>> {
        val results = wantedIds.associateWith { mutableListOf<String>() }
        if (data.size < 12 || wantedIds.isEmpty()) return results.mapValues { it.value.toList() }
        var globalPool: List<String>? = null
        var pos = u16(data, 2)
        // Nhóm theo (packageId shl 8 | typeId) -> các entryIndex cần lấy, để duyệt nhanh.
        val targets = mutableMapOf<Int, MutableSet<Int>>()
        for (id in wantedIds) {
            targets.getOrPut(id ushr 16) { mutableSetOf() }.add(id and 0xFFFF)
        }
        while (pos + 8 <= data.size) {
            val type = u16(data, pos)
            val headerSize = u16(data, pos + 2)
            val size = u32(data, pos + 4)
            if (size <= 0) break
            when (type) {
                0x0001 -> globalPool = parseStringPool(data, pos).first
                0x0200 -> { // RES_TABLE_PACKAGE_TYPE
                    val packageId = u32(data, pos + 8)
                    val typeIdOffset = if (headerSize >= 292) u32(data, pos + 284) else 0
                    var spos = pos + headerSize
                    val packageEnd = pos + size
                    while (spos + 8 <= packageEnd && spos + 8 <= data.size) {
                        val stype = u16(data, spos)
                        val sheaderSize = u16(data, spos + 2)
                        val ssize = u32(data, spos + 4)
                        if (ssize <= 0) break
                        if (stype == 0x0201) { // RES_TABLE_TYPE_TYPE
                            val typeId = (data[spos + 8].toInt() and 0xFF) + typeIdOffset
                            val wantedIndices = targets[(packageId shl 8) or typeId] ?: targets[packageId shl 8 or typeId]
                            if (wantedIndices != null) {
                                val entryCount = u32(data, spos + 12)
                                val entriesStart = u32(data, spos + 16)
                                val strings = globalPool
                                for (idx in wantedIndices) {
                                    if (idx < 0 || idx >= entryCount) continue
                                    val eoff = u32(data, spos + sheaderSize + 4 * idx)
                                    if (eoff == -1) continue
                                    val epos = spos + entriesStart + eoff
                                    if (epos + 16 > data.size) continue
                                    val eflags = u16(data, epos + 2)
                                    if (eflags and 0x0001 != 0) continue // complex (bag) — bỏ qua
                                    val vpos = epos + 8
                                    val dtype = data[vpos + 3].toInt() and 0xFF
                                    val dval = u32(data, vpos + 4)
                                    if (dtype == 0x03 && strings != null) {
                                        val value = strings.getOrNull(dval)
                                        val resId = (packageId shl 24) or (typeId shl 16) or idx
                                        val list = results[resId]
                                        if (value != null && list != null && value !in list) list.add(value)
                                    }
                                }
                            }
                        }
                        spos += ssize
                    }
                }
            }
            pos += size
        }
        return results.mapValues { it.value.toList() }
    }
}
