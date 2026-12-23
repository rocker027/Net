package com.drake.net.sample.utils

import com.drake.net.sample.utils.RandomFileUtils.FileSizeUnit
import com.drake.net.sample.utils.RandomFileUtils.createRandomFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.File

class RandomFileUtilsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun buildsTheEntireUploadAndReusesItWithoutRewriting() {
        val file = File(directory.root, "uploadFile.apk")
        assertTrue(createRandomFile(file, 30, FileSizeUnit.MB))
        assertEquals(30L * 1024 * 1024, file.length())
        val expected = ByteArray(64 * 1024)
        val buffer = ByteArray(expected.size)
        DataInputStream(file.inputStream()).use { input ->
            repeat(30 * 1024 * 1024 / buffer.size) {
                input.readFully(buffer)
                assertArrayEquals(expected, buffer)
            }
            assertEquals(-1, input.read())
        }
        assertFalse(createRandomFile(file, 30, FileSizeUnit.MB))
    }

    @Test fun onlyReusesFilesOfTheRequestedSize() {
        val file = directory.newFile()
        file.writeBytes(ByteArray(1024) { 42 })
        assertFalse(createRandomFile(file, 1, FileSizeUnit.KB))
        assertEquals(42, file.inputStream().use { it.read() })
        assertTrue(createRandomFile(file, 2, FileSizeUnit.KB))
        assertArrayEquals(ByteArray(2048), file.readBytes())
        file.writeBytes(ByteArray(4096) { 1 })
        assertTrue(createRandomFile(file, 1, FileSizeUnit.KB))
        assertArrayEquals(ByteArray(1024), file.readBytes())
    }

    @Test fun invalidSizesDoNotDamageTheExistingFile() {
        val file = directory.newFile()
        file.writeText("fixture")
        for (size in listOf(-1L, Long.MAX_VALUE, 0L)) {
            assertFalse(createRandomFile(file, size, FileSizeUnit.GB))
            assertEquals("fixture", file.readText())
        }
        assertFalse(createRandomFile(directory.root, 1, FileSizeUnit.KB))
    }
}
