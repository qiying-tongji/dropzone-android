// 回归缓存被系统删除和缓存路径被文件占用时的行为。
package com.bitocean.dropzone.ai

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelCacheDirectoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun recreatesDirectoryAfterSystemCleanup() {
        val cache = File(temporary.root, "cache/local_models")
        ModelCacheDirectory.prepare(cache)
        assertTrue(cache.delete())
        assertEquals(cache.absolutePath, ModelCacheDirectory.prepare(cache))
        assertTrue(cache.isDirectory)
        assertTrue(cache.listFiles()!!.isEmpty())
    }

    @Test fun refusesFileWithoutOverwritingIt() {
        val cache = temporary.newFile("local_models").apply { writeText("keep") }
        assertThrows(IllegalStateException::class.java) { ModelCacheDirectory.prepare(cache) }
        assertEquals("keep", cache.readText())
    }

    @Test fun insufficientStorageStopsBeforeNativeInitialization() {
        val cache = temporary.newFolder("small-cache")
        val failure = assertThrows(IllegalStateException::class.java) {
            ModelCacheDirectory.prepare(cache, Long.MAX_VALUE)
        }
        assertTrue(failure.message!!.contains("存储空间不足"))
        assertTrue(cache.listFiles()!!.isEmpty())
    }
}
