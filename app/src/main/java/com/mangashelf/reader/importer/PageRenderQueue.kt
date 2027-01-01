package com.mangashelf.reader.importer

import com.mangashelf.reader.data.PageSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** 一张已经写到临时文件、但还没排定最终页号的图片。 */
internal data class RenderedPage(
    val originName: String,
    val sizeBytes: Long,
    val modifiedAt: Long
)

/**
 * 有界并发地加载/规范化/写盘，再按原始顺序分配连续的 `page_001.jpg` 文件名。
 *
 * 之前逐页串行：每页都要跨 SAF 读三次流再解码、压 JPEG，慢的设备上后台五分钟只
 * 能处理几张。这里同时只跑 [MAX_PARALLEL_PAGES] 路（每路解码峰值数十 MB，
 * 不做无界并发，避免拿提速换 OOM）。
 *
 * 结果与串行路径逐项一致：仍按 `ordered` 的顺序编号，乱序完成的页不会颠倒；
 * 坏图返回 null 并跳过，后面的页自动顺延编号。取消会尽快结束并交给调用方清理目录。
 */
internal object PageRenderQueue {

    /** 2 路：比串行快，同时最多约两份 1800px 解码缓冲，低于原来的 OOM 风险上限。 */
    const val MAX_PARALLEL_PAGES = 2

    suspend fun render(
        total: Int,
        destDir: File,
        onProgress: (done: Int, total: Int) -> Unit,
        convert: (index: Int, target: File) -> RenderedPage?
    ): List<PageSource> {
        if (total <= 0) return emptyList()
        destDir.mkdirs()
        val results = arrayOfNulls<RenderedPage>(total)
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        val progressLock = Any()

        coroutineScope {
            repeat(minOf(MAX_PARALLEL_PAGES, total)) {
                launch(Dispatchers.IO) {
                    while (true) {
                        yield()
                        val index = next.getAndIncrement()
                        if (index >= total) break
                        val target = tempFile(destDir, index)
                        val rendered = try {
                            convert(index, target)
                        } catch (ce: CancellationException) {
                            runCatching { target.delete() }
                            throw ce
                        } catch (_: Throwable) {
                            null
                        }
                        if (rendered == null || !target.isFile) {
                            runCatching { target.delete() }
                        } else {
                            results[index] = rendered
                        }
                        // 回调里会更新 Compose 状态和通知；串行化，避免后完成的先报、进度回退。
                        synchronized(progressLock) {
                            onProgress(done.incrementAndGet(), total)
                        }
                    }
                }
            }
        }

        val out = ArrayList<PageSource>(total)
        for (index in 0 until total) {
            val rendered = results[index] ?: continue
            val temp = tempFile(destDir, index)
            if (!temp.isFile) continue
            val relPath = PageFileNaming.of(out.size)
            val finalFile = File(destDir, relPath)
            if (temp.renameTo(finalFile)) {
                out.add(
                    PageSource(
                        relPath = relPath,
                        originName = rendered.originName,
                        sizeBytes = rendered.sizeBytes,
                        modifiedAt = rendered.modifiedAt
                    )
                )
            } else {
                runCatching { temp.delete() }
            }
        }
        return out
    }

    private fun tempFile(destDir: File, index: Int): File = File(destDir, ".pending_$index.jpg")
}
