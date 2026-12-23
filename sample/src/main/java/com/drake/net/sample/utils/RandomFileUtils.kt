package com.drake.net.sample.utils

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

object RandomFileUtils {

    fun createRandomFile(file: File, size: Long, unit: FileSizeUnit): Boolean {
        if (size <= 0 || size > Long.MAX_VALUE / unit.length()) return false
        val fileLength = unit.getBytes(size)
        if (file.isFile && file.length() == fileLength) return false
        return try {
            RandomAccessFile(file, "rw").use {
                if (it.length() != 0L) it.setLength(0)
                it.setLength(fileLength)
            }
            true
        } catch (_: IOException) {
            false
        }
    }

    enum class FileSizeUnit {
        KB, MB, GB;

        fun getBytes(size: Long): Long {
            return size * length()
        }

        fun length(): Long {
            return when (this) {
                KB -> 1024
                MB -> 1024 * 1024
                GB -> 1024 * 1024 * 1024
            }
        }
    }
}
