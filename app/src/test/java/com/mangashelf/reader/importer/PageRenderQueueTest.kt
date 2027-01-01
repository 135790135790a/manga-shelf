package com.mangashelf.reader.importer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PageRenderQueueTest {

    @Test
    fun 乱序完成时仍按原顺序生成连续页号() = runBlocking {
        val dir = Files.createTempDirectory("mangashelf-render-order").toFile()
        try {
            val out = PageRenderQueue.render(5, dir, onProgress = { _, _ -> }) { index, target ->
                // 前面的页故意慢，让后面的先完成。
                Thread.sleep((5 - index) * 15L)
                target.writeBytes(byteArrayOf(index.toByte()))
                RenderedPage(
                    originName = "src-$index.png",
                    sizeBytes = (index + 1).toLong(),
                    modifiedAt = index * 10L
                )
            }

            assertEquals(
                listOf("page_001.jpg", "page_002.jpg", "page_003.jpg", "page_004.jpg", "page_005.jpg"),
                out.map { it.relPath }
            )
            assertEquals((0..4).map { "src-$it.png" }, out.map { it.originName })
            assertEquals((0..4).map { it * 10L }, out.map { it.modifiedAt })
            for (index in 0..4) {
                assertEquals(index.toByte(), File(dir, "page_00${index + 1}.jpg").readBytes().single())
            }
            assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith(".pending_") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun 坏页或异常被跳过且后续页顺延编号() = runBlocking {
        val dir = Files.createTempDirectory("mangashelf-render-skip").toFile()
        try {
            val out = PageRenderQueue.render(5, dir, onProgress = { _, _ -> }) { index, target ->
                when (index) {
                    1 -> null
                    2 -> throw IllegalStateException("broken page")
                    else -> {
                        target.writeBytes(byteArrayOf((index + 100).toByte()))
                        RenderedPage(
                            originName = "src-$index.png",
                            sizeBytes = 100L + index,
                            modifiedAt = index.toLong()
                        )
                    }
                }
            }

            assertEquals(listOf("page_001.jpg", "page_002.jpg", "page_003.jpg"), out.map { it.relPath })
            assertEquals(listOf("src-0.png", "src-3.png", "src-4.png"), out.map { it.originName })
            // 成功页是原索引 0/3/4，重排后页号连续，但字节内容仍来自对应原页。
            assertEquals(listOf(0, 3, 4).map { (it + 100).toByte().toInt() },
                out.map { File(dir, it.relPath).readBytes().single().toInt() })
            assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith(".pending_") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun 并发有上限且确实同时运行两路() = runBlocking {
        val dir = Files.createTempDirectory("mangashelf-render-parallel").toFile()
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val twoStarted = CountDownLatch(2)
        try {
            val out = PageRenderQueue.render(4, dir, onProgress = { _, _ -> }) { index, target ->
                val nowActive = active.incrementAndGet()
                peak.accumulateAndGet(nowActive) { a, b -> maxOf(a, b) }
                twoStarted.countDown()
                twoStarted.await(2, TimeUnit.SECONDS)
                Thread.sleep(10L)
                active.decrementAndGet()
                target.writeBytes(byteArrayOf(index.toByte()))
                RenderedPage(originName = "src-$index.png", sizeBytes = 1L, modifiedAt = 0L)
            }

            assertEquals(4, out.size)
            assertEquals(PageRenderQueue.MAX_PARALLEL_PAGES, peak.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun 空输入返回空表且不创建文件() = runBlocking {
        val dir = File(Files.createTempDirectory("mangashelf-render-empty").toFile(), "dest")
        try {
            val out = PageRenderQueue.render(0, dir, onProgress = { _, _ -> }) { _, _ ->
                error("不应被调用")
            }
            assertTrue(out.isEmpty())
        } finally {
            dir.parentFile?.deleteRecursively()
        }
    }
}
