@file:OptIn(kotlin.ExperimentalUnsignedTypes::class, kotlin.contracts.ExperimentalContracts::class)
package org.folio.score.importer

import alphaTab.*
import alphaTab.collections.DoubleList
import alphaTab.core.ecmaScript.Uint8Array
import alphaTab.importer.ScoreLoader
import alphaTab.rendering.ScoreRenderer
import android.content.Context
import android.graphics.*
import java.io.File

/** A structured-score adapter. Imported originals are retained; generated pages share the
 * PDF/image reader's stable annotation and turn model. No private GP parser is maintained. */
object GpConverter {
    private var initialized = false
    @JvmStatic fun initialize(context: Context) {
        if (!initialized) {
            val view = AlphaTabView(context, null)
            view.api.destroy()
            initialized = true
        }
    }
    data class Result(val pages: Int, val title: String, val artist: String, val tempo: Int)
    @JvmStatic @Synchronized fun convert(source: File, directory: File): Result {
        check(initialized) { "排谱引擎尚未初始化" }
        val settings = Settings()
        settings.core.engine = "android"
        settings.core.enableLazyLoading = false
        settings.core.useWorkers = false
        settings.display.barCountPerPartial = 1.0
        settings.display.barsPerRow = 4.0
        settings.display.scale = 1.0
        val score = ScoreLoader.loadScoreFromBytes(Uint8Array(source.readBytes().asUByteArray()), settings)
        require(score.masterBars.length <= 3000) { "此结构化乐谱超过 3000 小节" }
        val renderer = ScoreRenderer(settings)
        renderer.width = 1000.0
        var page = Bitmap.createBitmap(1100, 1556, Bitmap.Config.ARGB_8888)
        var canvas = Canvas(page)
        canvas.drawColor(Color.WHITE)
        var y = 50f
        var count = 0
        var failure: Throwable? = null
        fun savePage() {
            if (y <= 50f) return
            require(count < 500) { "生成页数超过 500 页" }
            ScoreImporter.pageFile(directory, count++).outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 96, it) }
            canvas.drawColor(Color.WHITE)
            y = 50f
        }
        renderer.error.on { failure = it }
        renderer.partialRenderFinished.on { part ->
            val image = part.renderResult as? Bitmap
            if (image != null) {
                val scale = minOf(1000f / image.width, 1456f / image.height)
                val height = image.height * scale
                if (y + height > 1506) savePage()
                canvas.drawBitmap(image, null, RectF(50f, y, 50f + image.width * scale, y + height), Paint(Paint.FILTER_BITMAP_FLAG))
                y += height
                image.recycle()
            }
        }
        try {
            val tracks = DoubleList()
            for (track in score.tracks) tracks.push(track.index)
            renderer.renderScore(score, tracks)
            failure?.let { throw it }
            savePage()
            require(count > 0) { "未能生成乐谱页面" }
            return Result(count, score.title, score.artist, score.tempo.toInt())
        } finally {
            page.recycle()
            renderer.destroy()
        }
    }
}
