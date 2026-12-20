package com.pureplayer.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Utility to extract `.zip` archives (e.g., zipped subtitle packs) safely against Zip Slip.
 */
object PurePlayerUnzipper {

    suspend fun unzip(zipFile: File, targetDir: File): List<File> = withContext(Dispatchers.IO) {
        if (!targetDir.exists()) targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalPath
        val extracted = mutableListOf<File>()

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            val buffer = ByteArray(8192)
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget + File.separator)) {
                    throw SecurityException("Zip entry outside target dir: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var count = zis.read(buffer)
                        while (count != -1) {
                            fos.write(buffer, 0, count)
                            count = zis.read(buffer)
                        }
                    }
                    extracted.add(outFile)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        extracted
    }
}
