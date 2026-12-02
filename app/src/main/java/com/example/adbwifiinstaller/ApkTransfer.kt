package com.example.adbwifiinstaller

import java.io.InputStream
import java.io.OutputStream

internal object ApkTransfer {
    private const val CHUNK_SIZE = 4096

    fun send(input: InputStream, output: OutputStream, size: Long, onProgress: (Long) -> Unit) {
        val buffer = ByteArray(CHUNK_SIZE)
        var sent = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            check(sent + count <= size) { "Kích thước tệp APK đã thay đổi." }
            output.write(buffer, 0, count)
            sent += count
            onProgress(sent)
        }
        check(sent == size) { "Tệp APK không đầy đủ: đã đọc $sent/$size byte." }
    }

    fun readResult(input: InputStream): String {
        val result = input.bufferedReader().readLine()
            ?: error("Tivi không trả về kết quả truyền APK.")
        check(result.startsWith("Success", ignoreCase = true)) { "Lỗi truyền dữ liệu: $result" }
        return result
    }
}
