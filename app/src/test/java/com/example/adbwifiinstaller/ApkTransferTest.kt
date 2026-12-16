package com.example.adbwifiinstaller

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class ApkTransferTest {
    @Test
    fun sendsLargeFileInSmallChunks() {
        val data = ByteArray(150_000) { it.toByte() }
        val received = ByteArrayOutputStream()
        var largestWrite = 0
        val output = object : OutputStream() {
            override fun write(value: Int) = received.write(value)
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                largestWrite = maxOf(largestWrite, length)
                received.write(bytes, offset, length)
            }
        }
        var progress = 0L
        ApkTransfer.send(ByteArrayInputStream(data), output, data.size.toLong()) { progress = it }
        assertArrayEquals(data, received.toByteArray())
        assertEquals(4096, largestWrite)
        assertEquals(data.size.toLong(), progress)
    }

    @Test
    fun rejectsIncorrectFileSize() {
        assertThrows(IllegalStateException::class.java) {
            ApkTransfer.send(ByteArrayInputStream(ByteArray(12)), ByteArrayOutputStream(), 13) {}
        }
        assertThrows(IllegalStateException::class.java) {
            ApkTransfer.send(ByteArrayInputStream(ByteArray(12)), ByteArrayOutputStream(), 11) {}
        }
    }

    @Test
    fun readsSuccessWithoutWaitingForStreamClose() {
        val bytes = "Success: streamed 12 bytes\n".toByteArray()
        val input = object : InputStream() {
            var position = 0
            override fun read(): Int {
                check(position < bytes.size) { "Do not wait for EOF" }
                return bytes[position++].toInt() and 0xff
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                check(position < bytes.size) { "Do not wait for EOF" }
                val count = minOf(length, bytes.size - position)
                bytes.copyInto(buffer, offset, position, position + count)
                position += count
                return count
            }
        }
        assertEquals("Success: streamed 12 bytes", ApkTransfer.readResult(input))
    }

    @Test
    fun readShellOutputReturnsDataCollectedBeforeStreamClosedException() {
        // libadb ném IOException("Stream closed.") khi peer đóng stream
        // ngay sau packet cuối: output đã đọc phải được giữ nguyên.
        val data = "Success: created install session [1234567]\n".toByteArray()
        val input = object : InputStream() {
            var sent = false
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (!sent) {
                    sent = true
                    data.copyInto(b, off)
                    return data.size
                }
                throw java.io.IOException("Stream closed.")
            }
        }
        val output = ApkTransfer.readShellOutput(input)
        assertEquals("Success: created install session [1234567]\n", output)
        assertEquals("1234567", ApkTransfer.extractInstallSessionId(output))
    }

    @Test
    fun readShellOutputRethrowsInterruptAsIOException() {
        val input = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                throw java.io.IOException(InterruptedException("timeout"))
            }
        }
        val e = assertThrows(java.io.IOException::class.java) { ApkTransfer.readShellOutput(input) }
        assertTrue(e.cause is InterruptedException)
    }

    @Test
    fun extractInstallSessionIdFindsIdOnLaterLineAndRejectsErrors() {
        assertEquals(
            "42",
            ApkTransfer.extractInstallSessionId("Warning: something\nSuccess: created install session [42]\n")
        )
        assertNull(ApkTransfer.extractInstallSessionId("Error: failed to create session: No space left on device"))
        assertNull(ApkTransfer.extractInstallSessionId(""))
    }

    @Test
    fun rejectsErrorResponse() {
        assertThrows(IllegalStateException::class.java) {
            ApkTransfer.readResult(ByteArrayInputStream("Failure [INSTALL_FAILED]\n".toByteArray()))
        }
    }
}
