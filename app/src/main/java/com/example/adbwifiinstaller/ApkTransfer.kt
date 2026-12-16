package com.example.adbwifiinstaller

import java.io.IOException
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

    /**
     * Đọc hết output của một shell stream. IOException "Stream closed" của
     * libadb khi peer đóng stream ngay sau packet cuối được coi là EOF nếu
     * đã đọc được dữ liệu; InterruptedException (timeout) vẫn ném tiếp.
     */
    fun readShellOutput(input: InputStream): String {
        val sb = StringBuilder()
        val buffer = ByteArray(8192)
        while (true) {
            val count = try {
                input.read(buffer)
            } catch (e: IOException) {
                if (e.cause is InterruptedException) throw e
                break
            }
            if (count < 0) break
            if (count > 0) sb.append(String(buffer, 0, count, Charsets.UTF_8))
        }
        return sb.toString()
    }

    /** Tìm "[1234567]" trong output của pm/cmd install-create, ở bất kỳ dòng nào. */
    fun extractInstallSessionId(output: String): String? =
        Regex("\\[(\\d+)\\]").find(output)?.groupValues?.get(1)

    fun readResult(input: InputStream): String {
        val result = input.bufferedReader().readLine()
            ?: error("Tivi không trả về kết quả truyền APK.")
        check(result.startsWith("Success", ignoreCase = true)) { "Lỗi truyền dữ liệu: $result" }
        return result
    }
}
