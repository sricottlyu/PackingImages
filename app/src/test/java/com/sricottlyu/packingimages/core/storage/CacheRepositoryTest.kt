package com.sricottlyu.packingimages.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CacheRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun listsOnlyPdfFilesSortedNewestFirstAndComputesTotalSize() {
        val pdfDir = tempFolder.newFolder("pdfs")
        val oldPdf = File(pdfDir, "old.pdf").apply {
            writeBytes(ByteArray(100))
            setLastModified(10_000L)
        }
        val newPdf = File(pdfDir, "new.pdf").apply {
            writeBytes(ByteArray(250))
            setLastModified(50_000L)
        }
        File(pdfDir, "unfinished.pdf.tmp").apply {
            writeBytes(ByteArray(999))
            setLastModified(60_000L)
        }

        val repo = CacheRepository(pdfDir)
        val items = repo.listCachedPdfs()

        assertEquals(listOf(newPdf.name, oldPdf.name), items.map { it.name })
        assertEquals(350L, repo.totalSizeBytes())
    }

    @Test
    fun deletesSelectedFilesAndClearsAll() {
        val pdfDir = tempFolder.newFolder("pdfs")
        val f1 = File(pdfDir, "a.pdf").apply { writeBytes(ByteArray(64)) }
        val f2 = File(pdfDir, "b.pdf").apply { writeBytes(ByteArray(128)) }

        val repo = CacheRepository(pdfDir)
        repo.deleteFiles(setOf(f1.absolutePath))

        assertFalse(f1.exists())
        assertTrue(f2.exists())

        repo.clearAll()
        assertTrue(repo.listCachedPdfs().isEmpty())
    }

    @Test
    fun cleansExpiredPdfsOlderThan7DaysAndOrphanedTmpOlderThan1Hour() {
        val pdfDir = tempFolder.newFolder("pdfs")
        val now = 1_000_000_000L
        val oneHour = 3_600_000L
        val oneDay = 86_400_000L

        val freshPdf = File(pdfDir, "fresh.pdf").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 2 * oneDay)
        }
        val expiredPdf = File(pdfDir, "expired.pdf").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 8 * oneDay)
        }
        val recentTmp = File(pdfDir, "recent.pdf.tmp").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 10 * 60_000L)
        }
        val staleTmp = File(pdfDir, "stale.pdf.tmp").apply {
            writeBytes(ByteArray(50))
            setLastModified(now - 2 * oneHour)
        }

        val repo = CacheRepository(pdfDir, clockMillis = { now })

        // 关闭 7 天清理时：仅清理超过 1 小时的残留 .tmp
        repo.cleanExpired(autoClean7Days = false)
        assertFalse(staleTmp.exists())
        assertTrue(recentTmp.exists())
        assertTrue(expiredPdf.exists())
        assertTrue(freshPdf.exists())

        // 开启 7 天清理时：清理超过 7 天的旧 PDF，保留近期 PDF
        repo.cleanExpired(autoClean7Days = true)
        assertFalse(expiredPdf.exists())
        assertTrue(freshPdf.exists())
    }

    @Test
    fun listsNestedVersionedPdfsAlongsideLegacyFlatPdfsAndCleansEmptyVersionDirs() {
        val pdfDir = tempFolder.newFolder("pdfs_nested")
        val siblingDir = tempFolder.newFolder("pdfs_other")
        val siblingFile = File(siblingDir, "secret.pdf").apply {
            writeBytes(ByteArray(30))
        }

        val legacyFlat = File(pdfDir, "legacy.pdf").apply {
            writeBytes(ByteArray(100))
            setLastModified(10_000L)
        }
        val versionDir = File(pdfDir, "ver-uuid-1").apply { mkdirs() }
        val nestedPdf = File(versionDir, "homework.pdf").apply {
            writeBytes(ByteArray(220))
            setLastModified(50_000L)
        }
        val expiredVersionDir = File(pdfDir, "ver-uuid-expired").apply { mkdirs() }
        val expiredNestedPdf = File(expiredVersionDir, "old_hw.pdf").apply {
            writeBytes(ByteArray(80))
            setLastModified(1_000L)
        }

        val repo = CacheRepository(pdfDir, clockMillis = { 1_000_000_000L })
        val items = repo.listCachedPdfs()
        assertEquals(
            listOf(nestedPdf.name, legacyFlat.name, expiredNestedPdf.name),
            items.map { it.name }
        )
        assertEquals(400L, repo.totalSizeBytes())

        // 兄弟目录同前缀路径必须被拒绝删除
        val siblingDeleted = repo.deleteFiles(setOf(siblingFile.absolutePath))
        assertEquals(0, siblingDeleted)
        assertTrue(siblingFile.exists())

        // 删除嵌套版本目录内的 PDF 后，空的版本目录也应被一并清理
        val deleted = repo.deleteFiles(setOf(nestedPdf.absolutePath))
        assertEquals(1, deleted)
        assertFalse(nestedPdf.exists())
        assertFalse(versionDir.exists())
        assertTrue(legacyFlat.exists())

        // 7 天自动清理应清除过期嵌套 PDF 及其空版本目录，同时保留未过期文件
        legacyFlat.setLastModified(1_000_000_000L - 86_400_000L)
        val cleaned = repo.cleanExpired(autoClean7Days = true)
        assertEquals(1, cleaned)
        assertFalse(expiredNestedPdf.exists())
        assertFalse(expiredVersionDir.exists())
        assertTrue(legacyFlat.exists())
    }
}
